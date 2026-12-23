#!/usr/bin/env bash
# M7/7F 본편 — **release 만들기**: 운영 이미지 넷에 release 태그를 붙이고 게이트를 돌리고 manifest 를
# 남긴다(D-7F2-2). 기본은 dry-run 이다 — `--apply` 가 없으면 태그도 manifest 도 만들지 않는다.
#
#     ./tools/prod-release.sh --tag <release> --state-dir <디렉터리> --env-file <운영 env>
#                             [--source-tag <기존 태그>] [--accept-no-vuln-scan] [--apply]
#
# 운영 host 가 개발 host 와 같은 기계라(D-7F2-1 Q-1) 레지스트리·이미지 운반이 없다. 그래서 「반입
# 묶음」은 tar 가 아니라 **태그 + manifest** 다: manifest 가 이미지 ID 를 적고, 반입·되돌림이
# 그 ID 와 현재 태그를 대조한다(누가 태그를 옮겼으면 멈춘다).
#
# 이미지의 출처는 둘 중 하나다:
#   ⓐ 기본(빌드): 이 checkout 의 HEAD 에서 `:app:bootJar` → 운영 compose 의 `build` 정의로 넷을 굽는다
#      (빌드 정의는 compose 한 자리 — 7F-local cr M-5). **무거운 빌드**다 — 호스트 직렬 규칙을 따른다.
#   ⓑ `--source-tag <태그>`: 이미 있는 이미지에 release 태그를 **더한다**(원래 태그를 옮기지 않는다).
#      리허설용이다 — 그 이미지가 어느 커밋에서 왔는지를 이 스크립트는 증명하지 못하므로 manifest 에
#      `provenance=source-tag:<태그>` 로 적는다.
#
# 게이트: 이미지 위생(`tools/image-hygiene-check.sh`)은 언제나 돈다. 취약점(`tools/vuln-scan-check.sh`)은
# trivy 가 있어야 한다 — 없으면 판정 불가로 멈추고, `--accept-no-vuln-scan` 일 때만 계속하며 manifest 에
# `vuln=not-run` 을 적는다(반입 preflight 가 그 줄을 경고로 보인다). allowlist 만료가 14일 안이면 멈춘다
# (7F-local vr F-5 — 만료가 오면 네 스캔이 모두 붉다).
# 디스크: 빌드 갈래는 **짓기 전에** 붙어 있는 Windows 볼륨(9p · `aname=drvfs`)의 여유를 재고 문턱
# 아래면 아무것도 바꾸기 전에 멈춘다(2026-12-22 에 그 볼륨이 차서 WSL 이 통째로 끊겼다 — 운영 47분
# 정지). 읽는 자리는 `BIDVECTOR_MOUNTINFO`(기본 `/proc/self/mountinfo`)이고 멈추면 할 일은 그 볼륨을
# **Windows 쪽에서** 비우는 것이다(runbook §2). 지은 뒤에는 `docker builder prune --force` 로 죽은 빌드
# 캐시를 거둔다 — 거두기의 실패는 release 의 판정과 종료 코드를 바꾸지 않는다.
# 실패하면 현행 release 의 커밋과 HEAD 가 다를 때만 되돌리는 명령을 stderr 로 안내한다.
# 주기 러너의 전제 실패를 막을 `git checkout --detach <현행 release 의 git_sha>` 를 보인다.
# 트리는 운영자가 옮기며, 이 안내의 실패는 원래 종료 코드를 바꾸지 않는다.
# 종료 코드: 0 · 1 게이트·검증 실패 · 2 사용법·도구·판정 불가.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"
# shellcheck source=tools/prod-env.sh
. "$REPO_ROOT/tools/prod-env.sh"

SERVICES=("${BIDVECTOR_PROD_SERVICES[@]}")
# 서비스 → (위생 정책 · 취약점 kind). CI container job 의 S-22a~b3 · vuln-scan 워크플로의 S-22d~e3 와 같은 대응이다.
declare -A HYGIENE_POLICY=(
  [app]=config/quality/image-hygiene-policy-app.properties
  [web]=config/quality/image-hygiene-policy-web.properties
  [proxy]=config/quality/image-hygiene-policy-proxy.properties
  [ml-serving]=config/quality/image-hygiene-policy.properties
)
declare -A VULN_KIND=([app]=app [web]=web [proxy]=proxy [ml-serving]=ml-serving)
VULN_POLICY=config/quality/vuln-policy.properties
ALLOWLIST_MIN_DAYS=14
# 끊긴 자리 약 4GB + 캐시 없는 빌드 한 번의 쓰기 2.76GB 의 **두 배** + 같은 장비의 다른 쓰기 몫 2GB —
# `4096 + 2 × 2826 + 2048 = 11796MB` 이고 그것을 **12GiB 로 올린 값**이 아래다(합이 아니다, cr L-4).
# 두 배인 까닭은 WSL 안의 쓰기와 그 볼륨이 줄어드는 양의 관계를 확인하지 못했기 때문이다 — WSL 안에서
# **지울 때도** 그 볼륨이 줄었다(2026-12-23: 51GB 를 지우는 동안 여유가 1.35GB 더 줄었다).
DISK_FLOOR_MB=12288
MIGRATION_DIR=adapters/src/main/resources/db/migration
# 이 스크립트는 반입·되돌림의 상태 잠금을 **잡지 않는다** — 쓰는 것이 `releases/<태그>.manifest`
# 하나뿐이고 그 이름은 실행마다 다르며 `mv` 로 원자적으로 놓인다(같은 태그의 중복은 preflight 가
# 막는다). 잠금을 넓히면 반입 중에 다음 release 를 만들 수 없게 되는데 그럴 이유가 없다(CR r3 L-7).

_die() { echo "prod-release: $1" >&2; exit "${2:-1}"; }
_plan() { echo "  [계획] $*"; }

# 캐시 없는 빌드 한 번이 빌드 캐시에 레코드 47 개 · 2.76GB 를 쓰고 그 가운데 이미지가 참조하지 않는
# 2.33GB 가 다시 쓰이지 않은 채 남는다(2026-12-21·22 두 번 같은 값 — 가장 큰 것은 proxy 의 `go build`
# 단계 1.62GB). 그것을 거두는 docker 의 자동 정리는 문턱이 가상 디스크 크기(1TB)에서 나와 이 장비에서는
# 돈 적이 없고 57.4GB · 1208 레코드가 쌓여 있었다.
# **`--all` 을 붙이지 않는다** — 이미지가 참조하는 층은 남긴다(2026-12-23 이 장비에서 이 명령을 돌린 뒤
# 남은 3.38GB 가 전부 공유 층이었고 이미지 목록은 그대로였다).
# 부르는 자리가 둘(빌드 성공 직후 · 실패 trap 의 태그 거둠 뒤)이라 함수다.
# **실패를 삼키는 자리는 사슬의 끝이다**(cr R-1 · vr R1). 앞 판은 함수 끝에 `return 0` 를 두었는데 그
# 자리에 **닿지 않았다** — `A || B` 에서 `B` 는 AND-OR 목록의 **마지막 명령**이라 errexit 의 면제 대상이
# 아니고, 안내 줄의 `echo` 가 실패하면(닫힌 fd · ENOSPC · EPIPE) 거기서 함수가 끊긴다. 그러면 본문
# 자리에서는 `set -e` 가 release 를 **거두기 실패 때문에** 멈추고(D-2 위반 — 실측: exit 1 · 태그 넷
# 거둠 · manifest 없음), trap 자리에서는 trap 이 끊겨 `return "$rc"` 와 트리 복원 안내에 닿지 못했다.
_prune_build_cache() {
  docker builder prune --force \
    || echo "prod-release: 빌드 캐시를 거두지 못했다 — release 의 판정과 종료 코드는 그대로다. 손으로: docker builder prune --force" >&2 \
    || true
}

_advise_tree_restore() {
  local current manifest release_sha head
  [ -n "${STATE:-}" ] && [ -r "$STATE/current" ] || return 0
  current="$(cat "$STATE/current" 2>/dev/null)" || return 0
  [ -n "$current" ] || return 0
  manifest="$STATE/releases/$current.manifest"
  [ -r "$manifest" ] || return 0
  release_sha="$(sed -n 's/^git_sha=//p' "$manifest" 2>/dev/null)" || return 0
  [[ "$release_sha" =~ ^[0-9a-f]{40}$ ]] || return 0
  head="$(git rev-parse HEAD 2>/dev/null)" || return 0
  [ "$release_sha" != "$head" ] || return 0
  echo "prod-release: 현행 release 는 ${current} 이다." >&2
  echo "prod-release: 이 트리(HEAD ${head:0:12})는 그 release 를 만든 커밋이 아니다 — 이대로 두면 주기 러너가 전제 실패로 선다." >&2
  echo "prod-release: 고친 release 를 바로 다시 만들거나 곧 반입할 것이 아니면 되돌린다:" >&2
  echo "  git checkout --detach ${release_sha}" >&2
}
_on_exit() {
  local rc=$?
  # **trap 은 자기 안의 쓰기 실패에 끊기지 않는다**(vr R2). 터미널이 닫히거나 파이프의 읽는 쪽이
  # 사라진 실행에서는 아래 안내 줄이 쓰기에 실패하는데, 그 줄이 거두기 **앞**이라 거두기가 돌지
  # 않았다(실측: 빌드 중 0 · 게이트 중 1 · 종료 코드도 원래 값 대신 1). 둘이 필요하다 — `set +e` 는
  # ENOSPC·EPIPE 를 **돌려받은 뒤**를 열고, `trap '' PIPE` 는 그 앞에서 셸을 죽이는 SIGPIPE 를 막는다.
  # 아래의 기존 `|| true` 들과 겹쳐도 달라지는 것이 없다(그 자리들은 이미 실패를 삼킨다).
  set +e
  trap '' PIPE
  if [ "$RELEASE_TAGGED" -eq 1 ]; then
    local svc
    for svc in "${SERVICES[@]}"; do docker image rm "bidvector/${svc}:${TAG}" >/dev/null 2>&1 || true; done
    echo "prod-release: 실패(exit ${rc}) — 이 실행이 붙인 release 태그 ${TAG} 를 거뒀다. 원인을 고친 뒤 **같은 태그로 다시** 돌릴 수 있다" >&2
  fi
  # **태그를 거둔 뒤**라야 그 이미지의 층이 「쓰이지 않는 것」이 되어 함께 거둬진다. 짓지 않은 실행
  # (`--source-tag` · dry-run · preflight 에서 멈춘 것)은 거둘 것이 없으므로 표시가 0 이다.
  #
  # **술어는 종료 코드가 아니라 표시다**(vr F-1). 앞 판은 `rc -ne 0` 를 함께 보았는데, bash 가 **자기만**
  # TERM 을 받으면 이 자리의 `$?` 가 0 이라(실측) 신호로 끊긴 release 가 거두지 않았다 — 빌드 중 끊김
  # 0 회 · 게이트 중 끊김 1 회. 표시는 manifest 를 놓기 직전 `RELEASE_TAGGED` 와 함께 내려가므로,
  # 끝맺은 실행에서는 여기가 돌지 않고 호출 수(성공 1 · 게이트 실패 2 · 빌드 실패 1)도 그대로다.
  if [ "$BUILD_STARTED" -eq 1 ]; then _prune_build_cache; fi
  if [ "$rc" -ne 0 ]; then _advise_tree_restore || true; fi
  return "$rc"
}

TAG="" STATE="" ENVF="" SOURCE_TAG="" ACCEPT_NO_VULN=0 APPLY=0
while [ "$#" -gt 0 ]; do
  case "$1" in
    --tag) TAG="${2:-}"; shift 2 ;;
    --state-dir) STATE="${2:-}"; shift 2 ;;
    --env-file) ENVF="${2:-}"; shift 2 ;;
    --source-tag) SOURCE_TAG="${2:-}"; shift 2 ;;
    --accept-no-vuln-scan) ACCEPT_NO_VULN=1; shift ;;
    --apply) APPLY=1; shift ;;
    *) _die "알 수 없는 인자: $1" 2 ;;
  esac
done
[ -n "$TAG" ] && [ -n "$STATE" ] && [ -n "$ENVF" ] || _die "사용법: $0 --tag <release> --state-dir <dir> --env-file <운영 env> [--source-tag <tag>] [--accept-no-vuln-scan] [--apply]" 2
[[ "$TAG" =~ ^[a-z0-9][a-z0-9._-]{0,62}$ ]] || _die "release 태그 형식이 아니다(소문자·숫자·._-)" 2
[ "$TAG" != "local" ] || _die "release 태그로 local 을 쓰지 않는다 — 개발 레인의 재생 태그다" 2
RELEASE_TAGGED=0
BUILD_STARTED=0
trap _on_exit EXIT
# `awk`·`df` 는 아래 디스크 여력 가드가 들여온 의존이다(cr M-1). `awk` 가 없으면 마운트 목록이 비고,
# 그것을 「WSL 이 아니거나 볼륨이 붙어 있지 않다」로 읽으면 47 분 정지를 막으려고 세운 가드가 도구
# 하나 때문에 말없이 사라진다 — 「마운트 0」은 정상 갈래라 로그만 보고는 구별되지 않는다.
for t in docker git jq awk df; do command -v "$t" >/dev/null 2>&1 || _die "$t 가 필요하다" 2; done

echo "== preflight"
# 같은 release 태그를 다시 쓰지 않는다 — manifest 와 이미지가 갈라진다.
[ ! -e "$STATE/releases/$TAG.manifest" ] || _die "release $TAG 의 manifest 가 이미 있다 — 새 태그를 쓴다" 1
for svc in "${SERVICES[@]}"; do
  if docker image inspect "bidvector/${svc}:${TAG}" >/dev/null 2>&1; then
    _die "bidvector/${svc}:${TAG} 가 이미 있다 — release 태그는 덮지 않는다" 1
  fi
done
./tools/prod-env-keys-check.sh --env-file "$ENVF" >/dev/null || _die "운영 env 파일 키 집합이 템플릿과 다르다" 1
# `--untracked-files=no` — **추적되지 않는 파일은 세지 않는다.** 그래서 manifest 의 `git_sha` 는
# 「이 커밋에서 만들었다」일 뿐 이미지 내용을 다 설명하지는 않는다: 추적되지 않는 파일도 빌드
# 컨텍스트에 들어간다(각 이미지의 `.dockerignore` 가 좁히지만 그 자체가 설명은 아니다, CR L-10).
# 재현 가능한 provenance 가 필요하면 깨끗한 clone 에서 release 를 만든다(runbook §2).
dirty="$(git status --porcelain --untracked-files=no)"
[ -z "$dirty" ] || _die "추적 파일에 커밋되지 않은 변경이 있다 — release 는 커밋 하나에서 만든다" 1
GIT_SHA="$(git rev-parse HEAD)"

# allowlist 만료 근접(vr F-5).
#
# **정본 게이트와 같은 파일을 같은 방식으로 읽는다**(v M-2). 앞 판은 경로를 하드코딩하고 `^allow\|`
# 정규식으로 읽었는데, `tools/vuln-scan-check.sh` 는 경로를 정책 키에서 읽고 **앞 공백·CR 을 지운 뒤**
# 판정한다. 그래서 앞에 공백 두 칸을 둔 등재는 게이트에는 유효하고 이 검사에는 보이지 않았다
# (2026-10-31 실측: 게이트 1 · 이 검사 0 · 만료 7일짜리가 그대로 통과).
_policy_one() { # <키 정규식> — 정확히 한 줄이어야 한다
  local v n
  v="$(sed -n "s/^$1=//p" "$VULN_POLICY")"
  n="$(printf '%s' "$v" | grep -c '' || true)"
  [ "$n" = 1 ] || _die "취약점 정책의 $1 키가 ${n} 줄이다(판정 불가)" 2
  printf '%s' "$v"
}
[ -r "$VULN_POLICY" ] || _die "취약점 정책을 읽지 못했다: ${VULN_POLICY}" 2
ALLOWLIST="$(_policy_one 'allowlist\.file')"
# 부재를 「등재 0」으로 읽지 않는다 — 정본 게이트와 같은 술어다(CR L-1). 이 자리는 프로세스 치환이라
# `pipefail` 이 닿지 않아, 파일이 사라지거나 이름이 바뀌면 조용히 「등재 0」이 됐다.
[ -r "$ALLOWLIST" ] || _die "allowlist 파일을 읽지 못했다: ${ALLOWLIST}(정책이 가리키는 파일은 실재해야 한다 — 부재를 '등재 0'으로 읽지 않는다)" 2

today_epoch="$(date +%s)"
soonest="" allow_n=0 parsed_n=0
while IFS= read -r line; do
  [ -n "$line" ] || continue
  allow_n=$((allow_n + 1))
  case "$line" in allow\|*) ;; *) _die "allowlist 행이 'allow|<kind>|<ID>|<패키지>=<만료일> <사유>' 형태가 아니다: '${line}'" 2 ;; esac
  exp="$(printf '%s' "$line" | sed -n 's/^allow|[^=]*=\([0-9][0-9-]*\).*/\1/p')"
  [ -n "$exp" ] || _die "allowlist 행에서 만료일을 읽지 못했다: '${line}'" 2
  e="$(date -d "$exp" +%s)" || _die "allowlist 만료일을 해석하지 못했다: '${exp}'" 2
  parsed_n=$((parsed_n + 1))
  if [ -z "$soonest" ] || [ "$e" -lt "$soonest" ]; then soonest="$e"; fi
done < <(sed -e 's/\r$//' -e 's/^[[:space:]]*//' "$ALLOWLIST" | grep -v '^#' | grep -v '^$' || true)
# 읽은 수와 판독한 수가 같아야 한다 — 한 줄이라도 새면 「가장 이른 만료」가 거짓이 된다.
[ "$allow_n" = "$parsed_n" ] || _die "allowlist 등재 ${allow_n} 중 ${parsed_n} 만 판독했다(판정 불가)" 2
if [ -n "$soonest" ]; then
  left=$(( (soonest - today_epoch) / 86400 ))
  [ "$left" -ge "$ALLOWLIST_MIN_DAYS" ] || _die "취약점 allowlist 의 가장 이른 만료가 ${left}일 뒤다(< ${ALLOWLIST_MIN_DAYS}) — 만료 처리 먼저(runbook §8.5)" 1
  echo "  allowlist 등재 ${allow_n} · 가장 이른 만료까지 ${left}일"
else
  # 등재가 0 이면 만료가 임박할 수 없다 — 그래도 **한 줄을 남긴다.** 말이 없으면 「검사가 통과했다」와
  # 「검사가 돌 입력이 없었다」가 같은 그림이 되고, 뒤의 것은 allowlist 를 전부 치운 날 조용히 시작된다
  # (실제로 그랬다: 등재 8 → 0 이 되며 이 자리가 말을 멈췄다).
  echo "  allowlist 등재 0 — 만료 검사를 건너뛴다(검사할 입력이 없다)"
fi

VULN_RUN=1
if ! command -v trivy >/dev/null 2>&1; then
  [ "$ACCEPT_NO_VULN" -eq 1 ] || _die "trivy 가 없다 — 취약점 게이트를 돌릴 수 없다(설치하거나, 리허설이면 --accept-no-vuln-scan)" 2
  VULN_RUN=0
  echo "  경고: 취약점 게이트를 돌리지 않는다(--accept-no-vuln-scan) — manifest 에 vuln=not-run"
fi
mapfile -t MIGRATIONS < <(git ls-tree --name-only "HEAD:${MIGRATION_DIR}" | grep -E '^V[0-9]+__.*\.sql$' | sort -V)
[ "${#MIGRATIONS[@]}" -gt 0 ] || _die "마이그레이션 목록이 비었다 — 경로가 틀렸다(판정 불가)" 2
echo "  커밋 ${GIT_SHA:0:12} · 마이그레이션 ${#MIGRATIONS[@]}개 · 출처 $([ -n "$SOURCE_TAG" ] && echo "source-tag:${SOURCE_TAG}" || echo build)"

# 가상 디스크가 놓인 볼륨의 여유 — **빌드 갈래만**이고 무거운 쓰기 **앞**이다(dry-run 도 같은 판정을
# 낸다: 그 판정이 「지금 지어도 되는가」의 답이다).
#
# 그 볼륨의 여유는 WSL 안에서 보이지 않으므로 **붙어 있는 Windows 볼륨 마운트**의 여유로 대신 잰다.
# 판정은 **줄 전체 정규식이 아니라 필드**로 한다 — mountinfo 는 구분자 `-` 뒤 첫 필드가 fstype 이고
# 셋째가 super 옵션이다. 토큰 등식이라 같은 장비의 `aname=drivers` 9p(드라이브가 아니라 WSL 드라이버
# 마운트다)는 세지 않는다. 읽는 자리가 인자가 아니라 환경인 것은 `BIDVECTOR_MEMINFO` 와 같은 까닭이다 —
# 가드의 거절 갈래를 재려면 판정이 그 장비의 상태에 기대지 않아야 한다.
if [ -z "$SOURCE_TAG" ]; then
  MOUNTINFO="${BIDVECTOR_MOUNTINFO:-/proc/self/mountinfo}"
  [ -r "$MOUNTINFO" ] || _die "마운트 정보를 읽지 못했다: ${MOUNTINFO} — 가상 디스크가 놓인 볼륨의 여유를 판정할 수 없다" 2
  # **읽지 못한 것과 없는 것을 가른다**(vr F-5 · cr M-1). 앞 판은 `mapfile … < <(awk …)` 였는데 프로세스
  # 치환은 `pipefail` 이 닿지 않아 awk 의 실패를 버렸다 — `-r` 을 지나는 빈 파일과 **디렉터리**가 둘 다
  # 「마운트 0 — 건너뛴다」가 되어 가드가 말없이 꺼졌다(이 스크립트가 allowlist 자리에서 같은 함정을
  # 이미 겪고 주석으로 적어 둔 그 꼴이다). 그래서 변수로 받아 종료 코드를 보고, **읽은 줄 0** 은 awk 가
  # `3` 으로 따로 알린다. 「그런 마운트가 0 이면 건너뛴다」는 줄을 읽고도 없을 때만이다.
  mi_rc=0
  WIN_MOUNTS_RAW="$(awk '
    { sep = 0
      for (i = 7; i <= NF; i++) if ($i == "-") { sep = i; break }
      if (sep == 0 || sep + 3 > NF) next
      if ($(sep + 1) != "9p") next
      n = split($(sep + 3), o, /[,;]/)
      for (j = 1; j <= n; j++) if (o[j] == "aname=drvfs") { print $5; next }
    }
    END { if (NR == 0) exit 3 }' "$MOUNTINFO")" || mi_rc=$?
  case "$mi_rc" in
    0) ;;
    3) _die "마운트 정보에서 읽은 줄이 0 이다: ${MOUNTINFO}(비었거나 파일이 아니다) — 판정 불가" 2 ;;
    *) _die "마운트 정보를 읽지 못했다: ${MOUNTINFO}(awk exit ${mi_rc}) — 판정 불가" 2 ;;
  esac
  WIN_MOUNTS=()
  if [ -n "$WIN_MOUNTS_RAW" ]; then mapfile -t WIN_MOUNTS <<< "$WIN_MOUNTS_RAW"; fi
  if [ "${#WIN_MOUNTS[@]}" -eq 0 ]; then
    echo "  Windows 볼륨 마운트 0 — 디스크 여력 검사를 건너뛴다(WSL 이 아니거나 볼륨이 붙어 있지 않다)"
  else
    for m in "${WIN_MOUNTS[@]}"; do
      # **여유는 끝에서 셋째 칸이다**(vr F-6). `-P` 는 줄을 접지 않을 뿐 **볼륨 이름의 공백까지 없애지는
      # 않는다** — `my share` 같은 이름이면 앞에서 넷째 칸이 Used 이고, 그 값이 문턱을 넘겨 가드가
      # 조용히 통과했다(실측: 여유 100MB 가 77777MB 로 읽혔다). 끝에서 세는 쪽은 마운트 경로에 공백이
      # 없을 때 성립하고, 공백 든 경로는 `df` 자체가 실패해 아래 수 검사가 판정 불가로 닫는다.
      free_mb="$(df -Pm -- "$m" 2>/dev/null | awk 'NR == 2 { print $(NF - 2) }' || true)"
      [[ "$free_mb" =~ ^[0-9]+$ ]] || _die "${m} 의 여유 용량을 수로 읽지 못했다('${free_mb}') — 판정 불가" 2
      # **문면은 잰 볼륨이 가상 디스크를 담았다고 단언하지 않는다**(cr M-2). 이 가드는 붙어 있는 볼륨
      # 각각을 **대신** 잴 뿐이고, 어느 것이 가상 디스크의 것인지 알지 못한다 — 드라이브가 둘 이상인
      # 구성에서 상관없는 드라이브를 비우러 가게 만들지 않는다.
      [ "$free_mb" -ge "$DISK_FLOOR_MB" ] \
        || _die "${m} 의 여유가 ${free_mb}MB 로 문턱 ${DISK_FLOOR_MB}MB 아래다 — 가상 디스크가 놓인 볼륨이 차면 WSL 이 통째로 끊긴다(2026-12-22). 이 볼륨이 그것이면 **Windows 쪽에서** 비운 뒤 다시 · 아니면 runbook §2" 1
      echo "  Windows 볼륨 ${m} · 여유 ${free_mb}MB · 문턱 ${DISK_FLOOR_MB}MB"
    done
  fi
fi

if [ -n "$SOURCE_TAG" ]; then
  for svc in "${SERVICES[@]}"; do
    docker image inspect "bidvector/${svc}:${SOURCE_TAG}" >/dev/null 2>&1 || _die "원본 이미지가 없다: bidvector/${svc}:${SOURCE_TAG}" 2
  done
fi

if [ "$APPLY" -eq 0 ]; then
  echo "== dry-run — 바꾸는 것 0"
  if [ -n "$SOURCE_TAG" ]; then
    for svc in "${SERVICES[@]}"; do _plan "docker tag bidvector/${svc}:${SOURCE_TAG} bidvector/${svc}:${TAG}"; done
  else
    _plan "./gradlew --no-daemon :app:bootJar"
    _plan "BIDVECTOR_RELEASE_TAG=${TAG} ${BIDVECTOR_PROD_COMPOSE[*]} --env-file <운영 env> build --no-cache ${SERVICES[*]}"
    _plan "docker builder prune --force"
  fi
  for svc in "${SERVICES[@]}"; do _plan "위생 게이트 bidvector/${svc}:${TAG}"; done
  # `A && for …` 가 아니라 `if`다 — 이 꼴이 블록의 마지막 명령이 되면 `set -e` 아래에서 dry-run 이
  # 조용히 exit 1 이 된다(CR L-5).
  if [ "$VULN_RUN" -eq 1 ]; then
    for svc in "${SERVICES[@]}"; do _plan "취약점 게이트 bidvector/${svc}:${TAG}"; done
  fi
  _plan "manifest → ${STATE}/releases/${TAG}.manifest"
  echo "prod-release: dry-run OK — --apply 로 실행한다"
  exit 0
fi

# 태그를 붙인 뒤 게이트가 실패하면 **태그만 남고 manifest 가 없는 막다른 상태**가 됐다. preflight 의
# 「이미 있다」가 같은 태그의 재시도를 막는데, runbook 의 태그 규칙은 커밋당 결정적이라 같은 커밋에서
# 원인을 고친 뒤 쓸 이름이 없었다(CR M-3). 이 실행이 붙인 태그는 이 실행이 거둔다.

echo "== 이미지"
if [ -n "$SOURCE_TAG" ]; then
  for svc in "${SERVICES[@]}"; do docker tag "bidvector/${svc}:${SOURCE_TAG}" "bidvector/${svc}:${TAG}"; done
  RELEASE_TAGGED=1
else
  # 빌드가 끝나야 태그가 생긴다 — 그 전에 표시를 올리면 아무 태그도 없는데 「거뒀다」가 찍힌다(CR r2 L-6).
  ./gradlew --no-daemon :app:bootJar
  RELEASE_TAGGED=1
  # M16/16E(D-1) — `--profile ml` 을 걷었다. ml-serving 이 기본 기동이 되며 그 플래그가 아무것도
  # 켜지 않게 됐고(빌드 대상은 `${SERVICES[@]}` 가 이름으로 든다), 남겨 두면 위 dry-run 이 운영자에게
  # 실재하지 않는 프로필을 계획으로 찍는다.
  # 2026-12-18: 러너는 캐시 없이 짓고 release 는 캐시의 낡은 OS 꾸러미 layer 를 꺼내, 같은 커밋의
  # 스캔이 초록인데 release 게이트가 붉었다 — 캐시 없이 짓는 값은 이 장비에서 70 초 남짓이다(실측).
  # 빌드가 **시작되면** 거둘 것이 생긴다 — 그 명령이 실패로 끝나도, 신호로 끊겨도 그렇다. 그래서
  # 표시는 앞에 선다(`:app:bootJar` 은 빌드 캐시에 쓰지 않으므로 그 실패는 여기에 닿지 않는다 —
  # 하네스의 bootJar 실패 run 이 거두기 0 으로 그것을 잠근다). 내리는 자리는 manifest 직전이다.
  BUILD_STARTED=1
  BIDVECTOR_RELEASE_TAG="$TAG" "${BIDVECTOR_PROD_COMPOSE[@]}" --env-file "$ENVF" build --no-cache "${SERVICES[@]}"
  _prune_build_cache
fi

echo "== 게이트"
for svc in "${SERVICES[@]}"; do
  ./tools/image-hygiene-check.sh "bidvector/${svc}:${TAG}" "${HYGIENE_POLICY[$svc]}" >/dev/null \
    || _die "위생 게이트 실패: bidvector/${svc}:${TAG}" 1
  echo "  위생 ${svc}: OK"
  if [ "$VULN_RUN" -eq 1 ]; then
    ./tools/vuln-scan-check.sh "bidvector/${svc}:${TAG}" "${VULN_KIND[$svc]}" config/quality/vuln-policy.properties >/dev/null \
      || _die "취약점 게이트 실패: bidvector/${svc}:${TAG}" 1
    echo "  취약점 ${svc}: OK"
  fi
done

mkdir -p "$STATE/releases"
tmp="$STATE/releases/.${TAG}.manifest.tmp"
{
  echo "release=${TAG}"
  echo "git_sha=${GIT_SHA}"
  echo "created_kst=$(TZ=Asia/Seoul date '+%Y-%m-%dT%H:%M:%S%z')"
  echo "provenance=$([ -n "$SOURCE_TAG" ] && echo "source-tag:${SOURCE_TAG}" || echo build)"
  echo "vuln=$([ "$VULN_RUN" -eq 1 ] && echo pass || echo not-run)"
  for svc in "${SERVICES[@]}"; do
    echo "image.${svc}=$(docker image inspect "bidvector/${svc}:${TAG}" --format '{{.Id}}')"
  done
  for m in "${MIGRATIONS[@]}"; do echo "migration=${m}"; done
} > "$tmp"
# **먼저 내리고 옮긴다.** 반대 순서면 `mv` 와 `RELEASE_TAGGED=0` 사이에서 죽었을 때 manifest 는
# 있는데 태그는 trap 이 거둔 상태가 되고, 그 뒤 반입은 「ID 가 manifest 와 다르다」로, release 재시도는
# 「manifest 가 이미 있다」로 둘 다 막힌다(CR r2 L-6).
RELEASE_TAGGED=0
# 같은 자리에서 **빌드 표시도 내린다** — 여기를 지난 실행은 끝맺은 것이고, 지은 뒤 거두는 일은
# 위에서 이미 한 번 했다. 내리지 않으면 trap 이 같은 실행에서 한 번 더 거둔다(성공 1 → 2).
BUILD_STARTED=0
mv "$tmp" "$STATE/releases/${TAG}.manifest"
echo "prod-release: OK — ${STATE}/releases/${TAG}.manifest"
