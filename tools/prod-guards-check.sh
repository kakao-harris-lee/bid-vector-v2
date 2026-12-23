#!/usr/bin/env bash
# M9/prod-tools — 운영 스크립트 **가드 술어의 거동 검사**: 반입 트리 ↔ manifest 묶기(7F 장부 v r2 L-1)와
# 일회 컨테이너 잔존·신호 경로 정리(L-2).
#
#     ./tools/prod-guards-check.sh
#
# **실제 docker 와 운영 host 에 닿지 않는다.** PATH 앞에 가짜 `docker`·`git` 을 두고 상태 디렉터리·
# 운영 env 파일·manifest 를 `mktemp -d` 아래 fixture 로 만든다 — 컨테이너를 하나도 만들지 않고
# 세 스크립트의 거절·통과와 trap 의 **삭제 대상**을 잰다. 각 술어마다 양성 대조(통과해야 하는 입력)와
# 음성 대조(거절해야 하는 입력)를 둘 다 돌린다.
#
# 가짜 쪽이 **거꾸로 단언하는 것 셋**(술어가 조용히 헐거워지는 축을 변이 없이도 잡는다):
#   · 가짜 git 은 `GIT_*` 가 보이면 exit 99 — 술어는 그 환경을 비운 채 git 을 불러야 한다(cr M-1).
#   · 가짜 git 은 `-C` 가 없거나 기대 루트가 아니면 exit 98 — 술어는 cwd 에 기대지 않는다(v L-2).
#   · 가짜 docker `ps` 는 `-a` 가 없으면 **멈춘 행을 숨긴다** — 잔존 술어는 멈춘 것까지 세야 한다(v L-1).
#
# 잠금만은 가짜가 없다 — 세 스크립트가 **고정 절대 경로**(`tools/prod-env.sh` 의
# `BIDVECTOR_PROD_LOCK_DIR`)를 쓰는 것이 설계이기 때문이다(환경변수에서 오면 두 셸이 서로 다른 파일을
# 잠근다). 그래서 이 검사는 **그 자리를 만들지 않는다**(cr M-2 — 만들면 검사를 돌린 uid 가 디렉터리
# 소유자가 되고 그 뒤 운영 스크립트 셋이 전부 멈춘다). 자리가 없으면 exit 2(판정 불가)다. 자리가 있으면
# **검사 전용 프로젝트 이름**의 잠금 파일만 만들고 끝에 지운다 — 운영 프로젝트의 잠금 파일은 건드리지 않는다.
#
# 신호 경로의 한계: systemd 는 cgroup 전체에 TERM 을 보내므로 compose 도 함께 죽고 trap 이 바로 돈다.
# 여기서는 `setsid` + 그룹 kill 로 같은 모양을 흉내낸다(그룹 번호는 `$!` 가 아니라 `ps -o pgid=` 로 읽는다 —
# `setsid` 가 fork 하면 `$!` 는 남의 그룹일 수 있다). 그룹 kill 이 안 되는 환경이면 가짜 run 이 끝난 뒤
# trap 이 도는데, **무엇을 지우는가**는 같은 값으로 잰다.
#
# 종료 코드: 0 전부 통과 · 1 하나라도 어긋남 · 2 전제 실패(도구·fixture·잠금 자리 — 판정 불가).
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

_die() { echo "prod-guards-check: $1" >&2; exit "${2:-1}"; }

for t in jq git flock mktemp setsid ps sed awk docker python3; do
  command -v "$t" >/dev/null 2>&1 || _die "$t 가 필요하다" 2
done
# 가짜 `docker` 를 PATH 앞에 꽂기 **전에** 진짜 자리를 잡아 둔다 — 채널 env 해석만은 그것으로
# 넘긴다(M15/15Q 수정 라운드 1: 소비자와 같은 해석기로 재야 우회 줄의 거절이 측정이 된다).
REAL_DOCKER="$(command -v docker)"
# 아래에서 `$T/bin` 을 PATH 앞에 꽂으므로 **그 전에** 진짜 `flock` 의 자리를 잡아 둔다(가짜 flock 이
# 평소에는 이것으로 exec 한다 — 변이를 켜지 않은 동안 검사가 진짜 잠금으로 돈다).
REAL_FLOCK="$(command -v flock)"
# **M17/17J** — 가짜 `readlink`·`stat` 의 평상 경로. 둘 다 **변수가 비어 있으면 진짜로 exec** 하므로
# 앞 1000 여 단언의 모집단이 바뀌지 않는다(가짜 `flock` 과 같은 꼴).
REAL_READLINK="$(command -v readlink)"
REAL_STAT="$(command -v stat)"
REAL_DATE="$(command -v date)"


# shellcheck source=tools/prod-env.sh
. "$REPO_ROOT/tools/prod-env.sh"

PASS=0 FAIL=0
_ok()  { PASS=$((PASS + 1)); echo "  ok   — $1"; }
_bad() { FAIL=$((FAIL + 1)); echo "  BAD  — $1" >&2; }

# <자리> — 없으면 **만들지 않고** 판정 불가로 끝난다(cr M-2).
_require_lock_dir() {
  [ -d "$1" ] || _die "잠금 자리가 없다: $1 — 이 검사는 운영 자리를 만들지 않는다(만들면 그 uid 가 소유자가 되어 반입·되돌림·훑기가 전부 멈춘다). 'sudo install -d -m 0755 -o \$(id -un) -g \$(id -gn) $1' 뒤에 다시(판정 불가)" 2
}

T="$(mktemp -d)" || _die "임시 디렉터리를 만들지 못했다" 2
PROJ="bv-guards-check-$$"
# **저장소 안에 만드는 fixture 는 trap 이 지운다**(M15/15V D-15V-9, cr L-4). 평상 흐름의 `rm -rf` 만
# 두면 중간의 Ctrl-C·`_die` 에서 저장소에 미추적 디렉터리가 남고, clean-tree 게이트는 in_scope 경로만
# 보므로 그 자리는 잡히지 않는다. 이름은 한 자리에 둔다(만드는 곳과 지우는 곳이 갈리지 않게).
REPO_LINK_TARGET="$REPO_ROOT/reports/.m15v-link-target"
_cleanup() {
  rm -rf "$T"
  rm -rf "${REPO_LINK_TARGET:?}"
  rm -f "${BIDVECTOR_PROD_LOCK_DIR}/prod.${PROJ}.lock" "${BIDVECTOR_PROD_LOCK_DIR}/prod.${PROJ}-probe.lock"
  # **M17/17J — 공유 잠금 파일은 지우지 않는다**(cr r2 M-5). 앞 판은 그 자리를 check-then-act 로
  # 지웠다: `flock … true` 는 잠금을 **잡고 바로 놓으므로**, 그 뒤 `rm -f` 까지의 창에 진짜
  # `prod-backup.sh`·`prod-restore-check.sh` 가 그 inode 를 잠그면 **쥐어진 파일을 지운다** — 다음
  # run 은 새 inode 를 잠그고 지나가고 둘이 동시에 돈다. 그것이 `tools/prod-env.sh` 가 잠금 자리의
  # 소유·권한 술어를 둔 사유로 적은 바로 그 우회이고, 이 slice 가 닫으려던 상호 배제다.
  # 지금은 이 검사의 **모든** 잠금이 `$T/lock`(위 가짜 트리)으로 가므로 `rm -rf "$T"` 하나가 전부를
  # 치운다 — 공유 자리에 남는 것은 운영 래퍼들이 만드는 파일뿐이고 그것이 정상이다(tmpfs · 0 바이트 ·
  # 재부팅에 사라진다 · 운영 프로젝트 잠금 파일과 같은 취급).
}
trap _cleanup EXIT

# **자리 점검은 이 한 줄이고, 자기 검사도 같은 줄을 지난다.** 함수만 따로 시험하면 이 호출이 빠지는
# 변이가 초록이 된다(v r2 F-2) — 그래서 검사 전용 변수로 **자리만 바꿔** 자식으로 다시 돌리고, 그
# 경우에는 잠금을 잡지 않고 끝낸다. 운영 스크립트의 잠금 자리는 여전히 환경에서 오지 않는다(이 변수는
# 이 검사 파일 안에만 있다).
_require_lock_dir "${BV_GUARDS_SELFTEST_LOCK_DIR:-$BIDVECTOR_PROD_LOCK_DIR}"
if [ -n "${BV_GUARDS_SELFTEST_LOCK_DIR:-}" ]; then
  echo "prod-guards-check: 잠금 자리 점검만 하고 끝낸다(자기 검사) — ${BV_GUARDS_SELFTEST_LOCK_DIR}"
  exit 0
fi
# 잠금 자리의 **양성 대조** — 운영 스크립트와 같은 술어로 먼저 잡아 본다(검사 전용 이름으로 잡고 바로 놓는다).
_prod_project_lock "${PROJ}-probe" || _die "${_PROD_LOCK_ERR} — 이 검사의 전제다(판정 불가)" 2
_prod_unlock_all
rm -f "${BIDVECTOR_PROD_LOCK_DIR}/prod.${PROJ}-probe.lock"

# ── fixture ────────────────────────────────────────────────────────────────────
REL=rel-guardcheck
PREV=rel-guardprev
REL_SHA=1111111111111111111111111111111111111111
PREV_SHA=2222222222222222222222222222222222222222
OTHER_SHA=3333333333333333333333333333333333333333

mkdir -p "$T/bin" "$T/state/releases" "$T/env"

_manifest() { # <release> <git_sha>
  local rel="$1" sha="$2" svc
  {
    echo "release=${rel}"
    echo "git_sha=${sha}"
    echo "created_kst=2026-11-05T00:00:00+0900"
    echo "provenance=source-tag:guards-check"
    echo "vuln=pass"
    for svc in "${BIDVECTOR_PROD_SERVICES[@]}"; do
      printf 'image.%s=sha256:%s\n' "$svc" "$(printf '%s%s' "$rel" "$svc" | sha256sum | cut -d' ' -f1)"
    done
    # 두 release 가 **같은** 마이그레이션 집합이어야 되돌림이 트리 축까지 간다(마이그레이션 축은
    # 이 slice 가 바꾸지 않는다 — 다르면 그쪽이 먼저 exit 3 으로 멈춘다).
    echo "migration=V1__init.sql"
  } > "$T/state/releases/${rel}.manifest"
}
_manifest "$REL" "$REL_SHA"
_manifest "$PREV" "$PREV_SHA"
printf '%s\n' "$REL" > "$T/state/current"
printf '%s\n' "$PREV" > "$T/state/previous"

# 운영 env 파일 — 키 집합은 템플릿이 단일 출처다(여기서 베껴 적지 않는다). 값은 자리값 하나.
awk -F= '/^[A-Z][A-Z0-9_]*=/ { print ($1 == "BIDVECTOR_RELEASE_TAG" ? $1 "=" : $1 "=x") }' \
  docker/prod.env.template > "$T/env/prod.env"
chmod 600 "$T/env/prod.env"
[ -s "$T/env/prod.env" ] || _die "운영 env fixture 가 비었다(템플릿을 읽지 못했다) — 판정 불가" 2

# 해석된 compose fixture — 서비스 env 키 집합도 `tools/prod-env.sh` 의 배열이 단일 출처다.
_cfg_json() { # <프로젝트 이름>
  local proj="$1" entry svc key prev=""
  printf '{"name":"%s","services":{' "$proj"
  for entry in $(printf '%s\n' "${BIDVECTOR_PROD_SERVICE_ENV_KEYS[@]}" | sort); do
    svc="${entry%%.*}"; key="${entry#*.}"
    if [ "$svc" != "$prev" ]; then
      [ -z "$prev" ] || printf '}},'
      printf '"%s":{"environment":{' "$svc"
      prev="$svc"
    else
      printf ','
    fi
    # 값 꼴을 보는 술어가 있는 키는 그 꼴로 채운다 — 그 밖은 `x` 다(키 집합만 보는 축).
    # 꼴 술어가 늘면 이 case 도 늘어야 한다: 안 늘리면 **모든 fixture 가 그 술어에서 붉어** 다른
    # 축의 판정이 그 아래 가려진다(16E 수정 r1 에서 shadow 켜기 단언을 더하며 실제로 그랬다).
    case "$key" in
      JAVA_TOOL_OPTIONS)            printf '"%s":"-XX:MaxRAMPercentage=75"' "$key" ;;
      BIDVECTOR_ML_SHADOW_ENABLED)  printf '"%s":"true"' "$key" ;;
      # 요건 행 처분이 「app 이 붙는 DB == 지울 DB」를 **URL 전체**로 대조한다(M17/17I 라운드 5 ·
      # Codex r4 high ②). 기대 형태는 `jdbc:postgresql://postgres:5432/<POSTGRES_DB>` 이고 이
      # fixture 의 `POSTGRES_DB` 는 위 기본값 `x` 다 — 둘을 **같은 자리에서** 짓는다.
      BIDVECTOR_PERSISTENCE_JDBCURL) printf '"%s":"jdbc:postgresql://postgres:5432/x"' "$key" ;;
      # M17/17M — 공개 신선도 켜기 리터럴. **위 주석이 예고한 그대로** 16E 의 사고가 되풀이됐다:
      # 꼴 술어를 `prod-env.sh` 에 더하면서 이 case 를 늘리지 않아, `_prod_config_surface_ok` 를
      # 지나는 **모든** 양성 대조가 그 술어에서 먼저 죽고(exit 3) 그 아래 축들이 BAD 다섯으로
      # 가려졌다(실측: 반입 두 줄 · 훑기 셋). 그래서 이 값은 **운영 조립의 계약 값**을 따라간다 —
      # 2026-12-07 켜기 PR 이 `prod-env.sh` 의 단언과 이 줄을 **함께** 옮겼다. 둘이 갈리면 이 파일의
      # 모든 양성 대조가 그 축에서 먼저 죽으므로, 어긋남은 다음 run 에서 바로 드러난다.
      BIDVECTOR_PUBLICFRESHNESS_ENABLED) printf '"%s":"true"' "$key" ;;
      *)                            printf '"%s":"x"' "$key" ;;
    esac
  done
  printf '}}}}'
}
_cfg_json "$PROJ" > "$T/cfg.json"
_cfg_json "${PROJ}-elsewhere" > "$T/cfg-othername.json"
# **운영 env 통로로 금지 JVM 옵션이 들어온 꼴**(M17/17I 수정 라운드 3 · Codex r2 high). 이 키는 해석된
# compose 가 운영 env 파일에서 받아 나르고, 그 값이 허용 형태가 아니면 **어느 래퍼도 돌지 않아야**
# 한다. 변종을 `jq` 로 지어 그 축만 바꾼다(다른 축은 `cfg.json` 그대로 — 판정이 섞이지 않는다).
jq '.services.app.environment.JAVA_TOOL_OPTIONS = "-XX:MaxRAMPercentage=75 -Djdk.httpclient.HttpClient.log=all"' \
  "$T/cfg.json" > "$T/cfg-jvmopt.json" || _die "JVM 옵션 변종 fixture 를 짓지 못했다 — 판정 불가" 2
# **해석된 compose 가 나르는 값에 표지를 박은 변종**(M17/17I 수정 라운드 3 · Codex r2 high). 운영
# env 파일이 준 값은 `config` 출력에 **치환된 채** 들어오고, 그 변수 할당은 xtrace 아래에서 값 전체를
# 찍는다. 표지는 그 누출을 **보이게** 만드는 자리값이다(자격이 아니다).
jq '.services.app.environment.OPERATOR_CREDENTIAL_VALUE = "cfg-xtrace-probe-marker"' \
  "$T/cfg.json" > "$T/cfg-marker.json" || _die "표지 cfg 변종을 짓지 못했다 — 판정 불가" 2
grep -q 'cfg-xtrace-probe-marker' "$T/cfg-marker.json" \
  || _die "표지 cfg 변종에 표지가 없다(치환 0 회) — 판정 불가" 2
[ "$(jq -r '.services.app.environment.JAVA_TOOL_OPTIONS' "$T/cfg-jvmopt.json")" \
  != "$(jq -r '.services.app.environment.JAVA_TOOL_OPTIONS' "$T/cfg.json")" ] \
  || _die "JVM 옵션 변종이 원본과 같다(치환 0 회) — 판정 불가" 2
# **app 이 다른 DB 에 붙은 변종**(M17/17I 라운드 5 · Codex r4 high ②). 운영 env 가 반입 뒤 달라져
# app 과 postgres 의 DB 가 갈린 꼴이다 — 그 세계에서 요건 행 처분은 **질의 0 회**로 끝나야 한다.
jq '.services.app.environment.BIDVECTOR_PERSISTENCE_JDBCURL = "jdbc:postgresql://postgres:5432/app_live"' \
  "$T/cfg.json" > "$T/cfg-otherdb.json" || _die "다른 DB 변종 fixture 를 짓지 못했다 — 판정 불가" 2
[ "$(jq -r '.services.app.environment.BIDVECTOR_PERSISTENCE_JDBCURL' "$T/cfg-otherdb.json")" \
  != "$(jq -r '.services.app.environment.BIDVECTOR_PERSISTENCE_JDBCURL' "$T/cfg.json")" ] \
  || _die "다른 DB 변종이 원본과 같다(치환 0 회) — 판정 불가" 2
# **두 값이 함께 움직인 변종**(M17/17E 수정 라운드 1 · Codex r1 blocker). 운영 env 가 반입 뒤 바뀌면서
# `POSTGRES_DB` 와 app 의 JDBC URL 이 **함께** 옮겨 간 꼴이다 — 해석된 둘만 보면 여전히 같으므로
# `_prod_app_db_matches` 는 통과한다. 이 세계에서 **돌고 있는** app 은 옛 DB 를 쓰고, 그 어긋남을
# 보는 것은 컨테이너 실측뿐이다.
jq '.services.app.environment.BIDVECTOR_PERSISTENCE_JDBCURL = "jdbc:postgresql://postgres:5432/app_live"
    | .services.postgres.environment.POSTGRES_DB = "app_live"' \
  "$T/cfg.json" > "$T/cfg-bothdb.json" || _die "두 값 변종 fixture 를 짓지 못했다 — 판정 불가" 2
[ "$(jq -r '.services.app.environment.BIDVECTOR_PERSISTENCE_JDBCURL' "$T/cfg-bothdb.json")" \
  = "jdbc:postgresql://postgres:5432/$(jq -r '.services.postgres.environment.POSTGRES_DB' "$T/cfg-bothdb.json")" ] \
  || _die "두 값 변종이 서로 어긋난다 — 그러면 앞 대조에서 먼저 걸려 이 축을 못 잰다. 판정 불가" 2

# **질의 매개변수에 자격이 실린 변종**(vr r6 L-r6-1). 거절 문면은 운영자가 티켓·채팅에 그대로
# 복붙하는 자리라, 그 자리에서 URL 을 축어로 실으면 거기서 샌다. 표식은 **합성 값**이고 운영 어디에도
# 없다 — 이 파일이 짓고 이 파일이 지운다.
RD_CRED_PROBE=rq-guard-cred-probe-0000
jq --arg u "jdbc:postgresql://postgres:5432/app_live?password=${RD_CRED_PROBE}" \
   '.services.app.environment.BIDVECTOR_PERSISTENCE_JDBCURL = $u' \
  "$T/cfg.json" > "$T/cfg-otherdb-cred.json" || _die "자격 변종 fixture 를 짓지 못했다 — 판정 불가" 2
grep -q "$RD_CRED_PROBE" "$T/cfg-otherdb-cred.json" \
  || _die "자격 변종에 표식이 없다(치환 0 회) — 판정 불가" 2
# **authority 에 자격이 실린 변종**(M17/17E · code-review 17I R6-7 — 그 축은 가림이 코드에 있었고
# **측정이 없었다**). `?` 가 **없어야** 이 변종이 그 축을 잰다: `?` 가 있으면 앞의 가림이 먼저 잘라
# 내어 authority 가림을 지우는 변이에서도 초록이 된다.
RD_AUTH_PROBE=rq-guard-auth-probe-0000
jq --arg u "jdbc:postgresql://app:${RD_AUTH_PROBE}@postgres:5432/app_live" \
   '.services.app.environment.BIDVECTOR_PERSISTENCE_JDBCURL = $u' \
  "$T/cfg.json" > "$T/cfg-otherdb-auth.json" || _die "authority 변종 fixture 를 짓지 못했다 — 판정 불가" 2
grep -q "$RD_AUTH_PROBE" "$T/cfg-otherdb-auth.json" \
  || _die "authority 변종에 표식이 없다(치환 0 회) — 판정 불가" 2
case "$(jq -r '.services.app.environment.BIDVECTOR_PERSISTENCE_JDBCURL' "$T/cfg-otherdb-auth.json")" in
  *\?*) _die "authority 변종에 '?' 가 섞였다 — 그러면 매개변수 가림이 먼저 잘라 이 축을 못 잰다. 판정 불가" 2 ;;
esac
jq -e . "$T/cfg.json" >/dev/null || _die "compose config fixture 가 JSON 이 아니다 — 판정 불가" 2

# ── 가짜 docker · git ──────────────────────────────────────────────────────────
cat > "$T/bin/docker" <<'SHIM'
#!/usr/bin/env bash
# 가짜 docker — argv 를 기록하고 fixture 로 답한다(tools/prod-guards-check.sh 전용).
printf 'docker %s\n' "$*" >> "${SHIM_LOG:-/dev/null}"
# **argv 를 한 항목에 한 줄로도 적는다**(vr r2 G1). 위 줄은 `$*` 라 항목을 공백으로 이어 붙이므로
# 「한 항목 안의 공백」과 「항목 경계」를 가르지 못한다 — 그 줄로 세운 `-e` 값 단언은 **접두 일치**이고,
# 값 뒤에 다른 JVM 옵션이 붙는 꼴(`-Xmx3g -XX:…`·`-Xmx3g -D…`)이 조용히 통과했다(실측). 이 자리는
# 경계를 보존해 **값 전체 등식**을 세운다. 위 줄은 그대로 둔다(그 줄에 `$` 앵커 단언이 있다).
if [ -n "${SHIM_ARGV_LOG:-}" ]; then
  { printf '== call ==\n'; printf '%s\n' "$@"; } >> "$SHIM_ARGV_LOG"
fi
# **메모리 한도 덮기가 「그 호출에만」인가**(M16/16A · vr r1 F6) — 그 env 가 **설정된 채로** 불린 호출만
# 따로 적는다. argv 줄은 건드리지 않는다(그 줄에는 `$` 앵커 단언이 있다).
[ -z "${BIDVECTOR_APP_MEM_LIMIT:-}" ] || printf 'docker-memlimit-set %s\n' "$*" >> "${SHIM_LOG:-/dev/null}"
ORIG=("$@")
# **M17/17J** — 읽기 점검의 두 걸음. `docker exec`(운영 컨테이너 퇴화 갈래)와 `docker run --entrypoint
# pg_restore`(버릴 컨테이너 갈래) **둘이 같은 답**을 쓰므로 한 함수에 둔다.
# 실측 근거: `--list` 는 TOC 만 읽어 데이터 구간의 절삭을 보지 못하고, `-f /dev/null` 은 끝까지 읽어
# 한 바이트 모자란 덤프까지 잡는다. 그래서 음성 대조도 둘이다.
shim_pg_restore() {
  shim_list=0
  for a in "$@"; do case "$a" in --list) shim_list=1 ;; esac; done
  # **stderr 를 낸다**(verifier r3 L-a). 앞 판의 가짜는 stderr 에 한 줄도 쓰지 않아 래퍼가 그것을
  # **보존하는지**(cr r2 L-4) 재는 자리가 없었다 — 두 리다이렉션을 `/dev/null` 로 되돌린 변이가
  # 초록이었다. 비어 있으면 앞 판 그대로 아무것도 쓰지 않는다.
  [ -z "${SHIM_PG_RESTORE_ERR:-}" ] || printf '%s\n' "$SHIM_PG_RESTORE_ERR" >&2
  if [ "$shim_list" = 1 ]; then
    [ -z "${SHIM_PG_RESTORE_RC:-}" ] || exit "${SHIM_PG_RESTORE_RC}"
    [ -n "${SHIM_PG_RESTORE_EMPTY:-}" ] || printf ';\n; Archive created at 2026-12-02\n215; TABLE DATA public account bidvector\n'
  else
    [ -z "${SHIM_PG_RESTORE_FULL_RC:-}" ] || exit "${SHIM_PG_RESTORE_FULL_RC}"
  fi
}
if [ "${1:-}" = compose ]; then
  shift
  sub="" ffile=""
  while [ "$#" -gt 0 ]; do
    case "$1" in
      -f) ffile="${2:-}"; shift 2 ;;
      -p|--env-file|--profile|--project-name) shift 2 ;;
      -*) shift ;;
      *) sub="$1"; shift; break ;;
    esac
  done
  case "$sub" in
    version)
      # **처분이 사전 검사의 창에서 끝나는 꼴**(M17/17I 라운드 5 · Codex r4 high ①). 수집 래퍼의
      # 유지보수 표식 검사가 **잠금 뒤**에 있어야 이 순서가 막힌다 — 이 조회는 잠금 **앞**의 마지막
      # docker 호출이므로, 여기서 표식을 남기면 「검사 통과 → 처분 완료 → 잠금 획득」 순서가 된다.
      # 비어 있으면 앞 판 그대로다.
      [ -z "${SHIM_HALT_MARK_ON_VERSION:-}" ] || : > "${SHIM_HALT_MARK_ON_VERSION}"
      printf 'v%s\n' "${SHIM_COMPOSE_VER:-2.29.0}" ;;
    ps)
      # **M17/17J** — 백업 래퍼는 `compose ps -q postgres` 로, 복원 점검은 `compose ps -aq postgres` 로
      # 운영 postgres 를 찾는다. 비어 있으면 **앞 판 그대로**(출력 0)이고 호출자는 「찾지 못했다」로 끝난다.
      #
      # `SHIM_COMPOSE_PS_ALL_ONLY` — **멈춘 컨테이너**를 흉내 낸다(§8.1 의 B 갈래). `-a` 가 없는 조회에는
      # 답하지 않으므로, `-q` 로 묻는 호출자는 빈 값을 받고 `-aq` 로 묻는 호출자만 찾는다. 이것이
      # 「`ps -q` 는 멈춘 것을 숨긴다」를 **거꾸로 단언**하는 자리다.
      shim_ps_all=0
      for a in "$@"; do case "$a" in -a|-aq|-qa|--all) shim_ps_all=1 ;; esac; done
      if [ -z "${SHIM_COMPOSE_PS_ALL_ONLY:-}" ] || [ "$shim_ps_all" = 1 ]; then
        [ -z "${SHIM_COMPOSE_PS_ID:-}" ] || printf '%s\n' "$SHIM_COMPOSE_PS_ID"
      fi ;;
    config)
      # **둘째 env 파일의 해석만은 진짜 compose 에 맡긴다**(M15/15Q 수정 라운드 1, v H-1 · M15/15U 부터
      # 래퍼 둘이 같은 술어를 쓴다 — 가르는 글자는 stub 의 프로젝트 이름이다). 래퍼는 그 파일의
      # 키 집합을 **소비자와 같은 해석기**로 뽑는데, 그 해석을 여기서 흉내 내면 단언이 재는 것은
      # compose 가 아니라 **이 가짜의 셋째 문법**이 된다 — 우회 줄이 거절되는지는 그러면 영영 미측정이다.
      # 그 호출은 stub 파일 하나를 읽는 client-side 렌더링이라 운영 스택·데몬에 닿지 않는다.
      # 진짜 자리는 환경에서 읽는다 — 래퍼가 평소 env 로 부르므로 그대로 건너온다(cr N-1 로
      # `env -i` 가 걷히면서 파일 우회도 함께 사라졌다).
      if [ -n "$ffile" ] && grep -q 'bidvector-second-env-check' "$ffile" 2>/dev/null; then
        [ -n "${SHIM_REAL_DOCKER:-}" ] || { echo "SHIM: 진짜 docker 자리를 찾지 못했다" >&2; exit 97; }
        # 신호 경로 단언용 — 해석이 도는 **창**을 연다(cr N-2).
        [ -z "${SHIM_CONFIG_SLEEP:-}" ] || sleep "$SHIM_CONFIG_SLEEP"
        exec "$SHIM_REAL_DOCKER" "${ORIG[@]}"
      fi
      [ -n "${SHIM_CONFIG_FILE:-}" ] && [ -r "${SHIM_CONFIG_FILE:-}" ] || exit 1
      cat "$SHIM_CONFIG_FILE" ;;
    run)
      # `run --help` — **플래그 지원 질의**(M15/15Q). relay 래퍼는 `--env-from-file` 을 판 번호가
      # 아니라 도구에게 직접 묻는다. `SHIM_NO_ENV_FROM_FILE` 이 그 음성 대조다(모르는 판 흉내).
      case " $* " in
        *" --help "*)
          # `SHIM_EMPTY_RUN_HELP` — 도움말을 **한 줄도** 못 받는 경우(cr L-6). 「플래그가 없다」와
          # 고칠 자리가 다르므로 래퍼가 다른 문면을 내야 한다.
          [ -z "${SHIM_EMPTY_RUN_HELP:-}" ] || exit 0
          [ -n "${SHIM_NO_ENV_FROM_FILE:-}" ] \
            || printf '      --env-from-file stringArray   Set environment variables from file\n'
          exit 0 ;;
      esac
      # **한 호출이 러너를 여러 번 부른다**(M16/16A1b) — 선행 공고 목록과 개찰 수집이 쌍으로 돌고,
      # 완결된 주 뒤에는 다음 주의 쌍이 또 돈다. 그래서 답을 **호출 차례별로** 줄 자리를 둔다:
      #   `SHIM_RUN_RC_SEQ`      공백 구분 종료 코드 — n 번째 run 이 n 번째 값, 목록을 넘으면 마지막 값
      #   `SHIM_RUN_STDOUT_DIR`  그 안의 파일 `<n>` 이 있으면 n 번째 run 의 stdout
      #   `SHIM_RUN_LEDGER_SEQ`  n 번째 run 이 **붙인 디렉터리의 시도 원장**에 더할 PENDING 줄 수
      # 셋 다 없으면 `SHIM_RUN_RC`·`SHIM_RUN_STDOUT` 그대로다(앞 판의 모든 단언이 그대로 선다).
      # 차례는 파일로 센다 — 가짜는 호출마다 **새 프로세스**라 변수로는 셀 수 없다.
      shim_n=1
      if [ -n "${SHIM_RUN_SEQ_FILE:-}" ]; then
        shim_n="$(( $(cat "$SHIM_RUN_SEQ_FILE" 2>/dev/null || echo 0) + 1 ))"
        printf '%s\n' "$shim_n" > "$SHIM_RUN_SEQ_FILE"
      fi
      shim_nth() { # <공백 구분 목록> <차례> → 그 값(목록을 넘으면 마지막 값)
        local want="$2" last="" v
        for v in $1; do
          last="$v"
          want=$(( want - 1 ))
          [ "$want" -le 0 ] && break
        done
        printf '%s' "$last"
      }
      shim_rc="${SHIM_RUN_RC:-0}"
      [ -z "${SHIM_RUN_RC_SEQ:-}" ] || shim_rc="$(shim_nth "$SHIM_RUN_RC_SEQ" "$shim_n")"
      # `SHIM_RUN_STDOUT` — 러너가 **줄을 내는** 경우(M16/16A). 개찰 수집 래퍼는 멈춤 줄에서 차단을
      # 읽어 다른 코드로 내므로, 그 줄 없이는 그 갈래를 잴 수 없다. 비어 있으면 앞 판 그대로다.
      if [ -n "${SHIM_RUN_STDOUT_DIR:-}" ] && [ -r "${SHIM_RUN_STDOUT_DIR}/${shim_n}" ]; then
        cat "${SHIM_RUN_STDOUT_DIR}/${shim_n}"
      else
        [ -z "${SHIM_RUN_STDOUT:-}" ] || printf '%s\n' "$SHIM_RUN_STDOUT"
      fi
      # **원장을 흉내 낸다** — 래퍼는 하루 몫을 그 줄 수로 센다(M16/16A1b D-3). 붙임의 원천을 argv 에서
      # 찾아 그 디렉터리에 적는다(래퍼가 읽는 자리와 **같은 파일**이다).
      if [ -n "${SHIM_RUN_LEDGER_SEQ:-}" ]; then
        shim_add="$(shim_nth "$SHIM_RUN_LEDGER_SEQ" "$shim_n")"
        shim_src=""
        shim_prev=""
        for a in "${ORIG[@]}"; do
          [ "$shim_prev" = -v ] && { shim_src="${a%%:*}"; break; }
          shim_prev="$a"
        done
        case "${shim_add:-}" in [1-9]*) ;; *) shim_add=0 ;; esac
        if [ -n "$shim_src" ] && [ -d "$shim_src" ] && [ "$shim_add" -gt 0 ]; then
          # 시각은 **한 번** 읽는다 — 줄마다 `date` 를 부르면 수천 줄 fixture 에서 가드가 분 단위로 느려진다.
          shim_at="$(date -u +%Y-%m-%dT%H:%M:%S.000000000Z)"
          shim_i=0
          while [ "$shim_i" -lt "$shim_add" ]; do
            printf '{"at":"%s","axis":"NOTICE_LIST","notice_key_hash":null,"outcome":null,"kind":"PENDING","walk":null}\n' \
              "$shim_at"
            shim_i=$(( shim_i + 1 ))
          done >> "${shim_src}/attempts.jsonl"
          # **찢어진 끝 줄**(M16/16A1b vr F-6) — append 도중에 죽은 흔적. 래퍼는 그 줄을 **한 호출 더**
          # 세야 한다(러너의 `tornLines` 와 같은 방향). 개행을 붙이지 않는다.
          case " ${SHIM_RUN_LEDGER_TORN:-} " in
            *" $shim_n "*) printf '{"at":"%s","axis":"NOTICE_LIST","notice_key' "$shim_at" >> "${shim_src}/attempts.jsonl" ;;
          esac
        fi
      fi
      [ -z "${SHIM_RUN_MARKER:-}" ] || : > "$SHIM_RUN_MARKER"
      [ -z "${SHIM_RUN_SLEEP:-}" ] || sleep "$SHIM_RUN_SLEEP"
      exit "$shim_rc" ;;
  esac
  exit 0
fi
case "${1:-}" in
  image) # image inspect bidvector/<svc>:<tag> --format {{.Id}}
    ref="${3:-}"; svc="${ref#bidvector/}"; tag="${svc#*:}"; svc="${svc%%:*}"
    if [ "${SHIM_IMAGE_IDS_OK:-1}" = 1 ]; then
      id="$(sed -n "s/^image\.${svc}=//p" "${SHIM_STATE:-/dev/null}/releases/${tag}.manifest" 2>/dev/null)"
    else
      id="sha256:deadbeef"
    fi
    [ -n "$id" ] || exit 1
    printf '%s\n' "$id" ;;
  ps)
    [ "${SHIM_PS_RC:-0}" = 0 ] || exit "${SHIM_PS_RC}"
    all=0 projf="" namef="" lblf=""
    for a in "$@"; do
      case "$a" in
        -a|-aq|-qa|--all) all=1 ;;
        label=com.docker.compose.project=*) projf="${a#label=com.docker.compose.project=}" ;;
        label=bidvector.rehearsal=*) lblf="${a#label=bidvector.rehearsal=}" ;;
        name=*) namef="${a#name=}" ;;
      esac
    done
    # **M17/17J** — 리허설 라벨 조회(복원 점검의 치움이 대상을 **라벨로** 고른다). 비어 있으면 출력 0 이고
    # 치움은 지울 것이 없다 — `rm` 에 빈 인자를 넘기지 않는지가 그 갈래로 잰다.
    if [ -n "$lblf" ]; then
      [ -z "${SHIM_PS_LABEL_HIT:-}" ] || printf '%s\n' "$SHIM_PS_LABEL_HIT"
      exit 0
    fi
    if [ -n "$namef" ]; then
      # 전역 이름 조회(`--filter name=^<이름>$`) — 프로젝트 라벨과 무관하다. **여기서도 `-a` 를 본다**:
      # 멈춘 동명 컨테이너도 이름을 쥐고 있어 `run` 이 「name already in use」로 죽는다.
      # `SHIM_PS_NAME_ONLY` — 그 조각을 담은 이름 조회에만 답한다(M16/16A1b vr F-4). 전역 hit 로는
      # **먼저 서는 검사**가 늘 걸려 뒤 검사를 지우는 변이가 초록이다. 비어 있으면 앞 판 그대로다.
      if [ -n "${SHIM_PS_NAME_HIT:-}" ] \
         && { [ -z "${SHIM_PS_NAME_ONLY:-}" ] || case "$namef" in *"$SHIM_PS_NAME_ONLY"*) true ;; *) false ;; esac; } \
         && { [ "$all" = 1 ] || [ "${SHIM_PS_NAME_STATE:-running}" = running ]; }; then
        printf '%s\n' "$SHIM_PS_NAME_HIT"
      fi
      exit 0
    fi
    # fixture 행: <프로젝트>|<이름>|<oneoff 라벨>|<상태>. **`-a` 가 없으면 running 만 보인다** —
    # 실제 `docker ps` 와 같다(그래서 「멈춘 것까지 센다」가 이 가짜로 잠긴다).
    [ -z "${SHIM_PS_FILE:-}" ] || while IFS='|' read -r p n o s; do
      [ -n "$p" ] || continue
      [ "$p" = "$projf" ] || continue
      [ "$all" = 1 ] || [ "${s:-running}" = running ] || continue
      printf '%s|%s\n' "$n" "$o"
    done < "$SHIM_PS_FILE" ;;
  info)
    # **M17/17J** — 복원 점검이 복원본이 들어갈 자리(docker 데이터 root)를 **docker 에게 직접** 묻는다.
    # 비어 있으면 **앞 판 그대로**(출력 0)이고 그 스크립트는 「판정할 수 없다」로 전제 실패다.
    [ -z "${SHIM_DOCKER_ROOT:-}" ] || printf '%s\n' "$SHIM_DOCKER_ROOT" ;;
  inspect)
    # **M17/17J** — 두 갈래다. ⓐ `--type container` 없는 `inspect -f '{{.State.Running}}'` 는
    # `db-backup.sh` 의 것이고 ⓑ `--type container` 가 붙은 것은 복원 점검의 것이다(이름의 존재와
    # 라벨·이미지 참조를 묻는다). 가르는 축을 **플래그**로 둔 사유: 두 소비자가 쓰는 꼴이 실제로 그렇고,
    # 서식 문자열만 보면 한쪽에 새 서식이 들어오는 날 다른 쪽 가짜가 답한다.
    # 변수가 전부 비어 있으면 **앞 판 그대로**(출력 없이 0)다.
    shim_typed=0 shim_fmt="" shim_prev=""
    for a in "$@"; do
      case "$a" in --type) shim_typed=1 ;; esac
      if [ "$shim_prev" = -f ] && [ -z "$shim_fmt" ]; then shim_fmt="$a"; fi
      shim_prev="$a"
    done
    if [ "$shim_typed" = 1 ]; then
      # 이름이 없으면 진짜 docker 는 비-0 이다 — 그 갈래를 흉내 낸다(복원 점검의 C·D 가 거기서 갈린다).
      # **코드를 서식마다 따로 둔다**: 한 변수로 묶으면 「postgres 를 못 찾았다」와 「사본 이름이 비었다」가
      # 같은 스위치가 되어 네 갈래와 치움을 **동시에** 못 세운다.
      case "$shim_fmt" in
        *Config.Image*)
          [ -z "${SHIM_IMAGE_INSPECT_RC:-}" ] || exit "${SHIM_IMAGE_INSPECT_RC}"
          printf '%s\n' "${SHIM_INSPECT_IMAGE:-}" ;;
        *bidvector.rehearsal*)
          [ -z "${SHIM_LABEL_INSPECT_RC:-}" ] || exit "${SHIM_LABEL_INSPECT_RC}"
          printf '%s\n' "${SHIM_INSPECT_LABEL:-}" ;;
        # **M17/17J r2(cr L-2)** — 라벨 **맵**. 진짜 docker 는 라벨이 하나도 없으면 `null` 을 낸다.
        # `SHIM_LABELS_RC` 로 「있는데 라벨을 읽지 못했다」(= 남의 것일 수 있다) 갈래를 만든다.
        *Config.Labels*)
          [ -z "${SHIM_LABELS_RC:-}" ] || exit "${SHIM_LABELS_RC}"
          if [ -n "${SHIM_INSPECT_LABEL:-}" ]; then
            printf '{"bidvector.rehearsal":"%s"}\n' "${SHIM_INSPECT_LABEL}"
          else
            printf '%s\n' "${SHIM_LABELS_JSON:-null}"
          fi ;;
        # **M17/17J** — 사본이 **지금 도는가**(code-review r1 H-1 의 축). 비어 있으면 앞 판 그대로다.
        *State.Running*) printf '%s\n' "${SHIM_COPY_RUNNING:-}" ;;
        # **M17/17E 수정 라운드 1** — 탈퇴 파기 래퍼가 **돌고 있는 app 의 연결 설정**을 묻는 자리.
        # 진짜 서식은 `.Config.Env` 를 돌며 이름 하나만 거르므로 가짜도 **그 하나만** 낸다 —
        # 다른 변수를 함께 내면 「전체 env 덤프를 하지 않는다」 단언이 가짜의 관대함 위에서
        # 초록이 된다. `SHIM_APP_ENV_RC` 는 조회 자체가 실패하는 세계(판정 불가)이고
        # `SHIM_APP_ENV_DUP` 는 값이 둘로 나오는 세계다.
        *Config.Env*)
          [ -z "${SHIM_APP_ENV_RC:-}" ] || exit "${SHIM_APP_ENV_RC}"
          [ -z "${SHIM_APP_ENV_JDBC:-}" ] || printf '%s\n' "${SHIM_APP_ENV_JDBC}"
          [ -z "${SHIM_APP_ENV_DUP:-}" ] || printf '%s\n' "${SHIM_APP_ENV_DUP}" ;;
        *) [ -z "${SHIM_TYPED_INSPECT_RC:-}" ] || exit "${SHIM_TYPED_INSPECT_RC}" ;;
      esac
    else
      [ -z "${SHIM_PG_RUNNING:-}" ] || printf '%s\n' "$SHIM_PG_RUNNING"
    fi ;;
  exec)
    # **M17/17J** — `tools/db-backup.sh` 와 백업 래퍼의 읽기 점검이 컨테이너 안에서 부르는 것들.
    # `SHIM_PG_OK` 가 비어 있으면 **앞 판 그대로**(출력 없이 0)이고, 그 상태의 `db-backup.sh` 는
    # manifest 조립에서 `exit 1` 로 끝난다(래퍼의 `1 → 5` 번역을 그 갈래로 잰다).
    [ -n "${SHIM_PG_OK:-}" ] || exit 0
    shim_prog="" shim_version=0
    for a in "$@"; do
      case "$a" in
        --version) shim_version=1 ;;
        printenv|psql|pg_dumpall|pg_dump|pg_restore) [ -n "$shim_prog" ] || shim_prog="$a" ;;
      esac
    done
    case "$shim_prog" in
      printenv)
        shim_var="" shim_prev=""
        for a in "$@"; do
          if [ "$shim_prev" = printenv ]; then shim_var="$a"; break; fi
          shim_prev="$a"
        done
        case "$shim_var" in
          POSTGRES_USER) printf '%s\n' "${SHIM_PG_USER:-bidvector}" ;;
          POSTGRES_DB)   printf '%s\n' "${SHIM_PG_DB:-bidvector}" ;;
        esac ;;
      psql)
        # 질의마다 **고유한 앵커**로 가른다(앵커가 겹치는 둘은 좁은 쪽을 먼저 둔다 — 권한 행렬이
        # 역할 목록보다 앞이다).
        shim_sql="" shim_prev=""
        for a in "$@"; do
          if [ "$shim_prev" = -c ]; then shim_sql="$a"; break; fi
          shim_prev="$a"
        done
        case "$shim_sql" in
          *"to_regclass('public.flyway_schema_history')"*) printf 't\n' ;;
          *"from information_schema.tables"*) printf '%s\n' ${SHIM_PG_TABLES:-account notice} ;;
          *rowSetSha256*) printf '{"rows":3,"topVersion":"31","rowSetSha256":"aa"}\n' ;;
          *maxBucketRows*)
            # 표마다 `rows`·`contentDigest`·`buckets`·`maxBucketRows`. 행 수는 **인자로 움직인다** —
            # 래퍼의 「직전 정기 벌 대비 감소」 단언이 그 값을 쓴다.
            shim_rows="${SHIM_PG_ROWS:-1000}" shim_body="" shim_sep=""
            for a in ${SHIM_PG_TABLES:-account notice}; do
              shim_body="${shim_body}${shim_sep}\"${a}\":{\"rows\":\"${shim_rows}\",\"contentDigest\":\"d-${a}\",\"buckets\":\"1\",\"maxBucketRows\":\"${shim_rows}\"}"
              shim_sep=","
            done
            printf '{%s}\n' "$shim_body" ;;
          # **M17/17I 라운드 4** — 요건 행 처분(`prod-requirement-disposal.sh`)이 쓰는 셋. 삭제가
          # 상태를 남기므로 표식 파일로 전·후를 가른다(없으면 지운 뒤에도 전과 같은 수를 낸다 —
          # 그 꼴이 「0 이 아니면 멈춘다」의 음성 대조다).
          *"FROM notice_requirement UNION ALL"*)
            if [ -n "${SHIM_RQ_DELETED_MARK:-}" ] && [ -e "${SHIM_RQ_DELETED_MARK}" ]; then
              # `SHIM_RQ_AFTER_ONE_LINE` — **지운 뒤 응답이 한 줄**인 세계(vr r5 L-r5-2). 부분 응답은
              # `header|0` 만 와도 「두 표가 0」처럼 읽히므로, 꼴 검사가 없으면 0 이 아닌 표를 두고
              # 이미지를 되돌리는 길이 열린다. 비어 있으면 앞 판 그대로 두 줄이다.
              if [ -n "${SHIM_RQ_AFTER_ONE_LINE:-}" ]; then printf 'header|0\n'; else printf 'header|0\nrow|0\n'; fi
            else
              printf 'header|%s\nrow|%s\n' "${SHIM_RQ_HEADER_COUNT:-2}" "${SHIM_RQ_ROW_COUNT:-4}"
            fi ;;
          *"DELETE FROM notice_requirement"*)
            [ -z "${SHIM_RQ_DELETED_MARK:-}" ] || : > "${SHIM_RQ_DELETED_MARK}"
            printf 'DELETE %s\n' "${SHIM_RQ_HEADER_COUNT:-2}" ;;
          *information_schema.columns*)  printf '{}\n' ;;
          *pg_sequences*)                printf '{}\n' ;;
          *has_table_privilege*)         printf '{}\n' ;;
          *securityDefiner*)             printf '{}\n' ;;
          *pg_get_triggerdef*)           printf '{}\n' ;;
          *pg_get_constraintdef*)        printf '{}\n' ;;
          *pg_encoding_to_char*)         printf '{"owner":"bidvector","encoding":"UTF8","collate":"C","ctype":"C"}\n' ;;
          *"from pg_roles where rolname not like"*) printf '{}\n' ;;
          *) printf '{}\n' ;;
        esac ;;
      pg_dumpall) printf 'CREATE ROLE bidvector;\n' ;;
      pg_dump)
        if [ "$shim_version" = 1 ]; then printf 'pg_dump (PostgreSQL) 16.4\n'
        else printf 'PGDMP-fake-custom-archive\n'; fi ;;
      pg_restore) shim_pg_restore "$@" ;;
    esac ;;
  run)
    # **M17/17J** — 버릴 컨테이너. 읽기 점검이 `--entrypoint pg_restore` 로 돌고, `db-restore.sh` 는
    # 사본 postgres 를 띄운다. 앞엣것만 답하고 그 밖은 **앞 판 그대로**(출력 없이 0)다.
    shim_ep="" shim_prev=""
    for a in "$@"; do
      if [ "$shim_prev" = --entrypoint ]; then shim_ep="$a"; break; fi
      shim_prev="$a"
    done
    [ "$shim_ep" != pg_restore ] || shim_pg_restore "$@" ;;
  # **M17/17J r2(cr L-3)** — `rm` 이 실패하는 갈래. 비어 있으면 앞 판 그대로 0 이다.
  rm) [ -z "${SHIM_RM_RC:-}" ] || exit "${SHIM_RM_RC}" ;;
  *) exit 0 ;;
esac
exit 0
SHIM
cat > "$T/bin/git" <<'SHIM'
#!/usr/bin/env bash
# 가짜 git — 반입 트리의 HEAD·더티만 흉내낸다(tools/prod-guards-check.sh 전용).
printf 'git %s\n' "$*" >> "${SHIM_LOG:-/dev/null}"
# **거꾸로 단언 하나**: 술어는 `GIT_*` 를 비운 채 git 을 불러야 한다. `GIT_DIR` 하나면 `-C` 를 이기고
# 다른 저장소의 HEAD·더티가 나온다(cr M-1 실측).
while IFS='=' read -r _k _; do
  case "$_k" in
    GIT_*) printf 'SHIM: %s 가 보인다 — 술어가 GIT_* 를 비우지 않았다\n' "$_k" >&2; exit 99 ;;
  esac
done < <(env)
# **거꾸로 단언 둘**: `-C <기대 루트>` 가 있어야 한다(cwd 에 기대지 않는다).
if [ "${1:-}" = -C ]; then
  if [ -n "${SHIM_GIT_EXPECT_C:-}" ] && [ "${2:-}" != "$SHIM_GIT_EXPECT_C" ]; then
    printf 'SHIM: git -C 가 기대 루트가 아니다(%s ≠ %s)\n' "${2:-}" "$SHIM_GIT_EXPECT_C" >&2
    exit 98
  fi
  shift 2
elif [ -n "${SHIM_GIT_EXPECT_C:-}" ]; then
  printf 'SHIM: git 에 -C 가 없다 — cwd 에 기댄다\n' >&2
  exit 98
fi
case "${1:-}" in
  rev-parse)
    [ -n "${SHIM_GIT_HEAD:-}" ] || exit 128
    printf '%s\n' "$SHIM_GIT_HEAD" ;;
  status)
    [ "${SHIM_GIT_STATUS_RC:-0}" = 0 ] || exit "${SHIM_GIT_STATUS_RC}"
    [ -z "${SHIM_GIT_DIRTY:-}" ] || printf '%s\n' "$SHIM_GIT_DIRTY" ;;
  *) exit 0 ;;
esac
exit 0
SHIM
# **가짜 `flock`** — `SHIM_FLOCK_RC` 가 있을 때만 그 코드로 끝난다(v F1 의 회귀 단언용). 없으면 진짜
# flock 으로 exec 하므로 나머지 단언은 실제 잠금으로 돈다(가짜가 켜져 있지 않다는 증인은 아래
# 신호 경로 둘이다 — 그 갈래는 잠금을 실제로 잡아야 끝까지 간다).
cat > "$T/bin/flock" <<'SHIM'
#!/bin/sh
[ -z "${SHIM_FLOCK_RC:-}" ] || exit "${SHIM_FLOCK_RC}"
exec "$SHIM_REAL_FLOCK" "$@"
SHIM
# **가짜 `readlink`**(M17/17J · verifier r1 M-3) — 「검사 뒤에 대상이 바뀌었다」(TOCTOU)를 **거동으로**
# 흉내 낸다. `SHIM_READLINK_FLIP` 가 비어 있으면 진짜로 exec 한다. 켜면 그 글자로 **끝나는** 인자의
# 호출을 세고 `SHIM_READLINK_FLIP_AFTER` 번째 **뒤부터** 다른 경로를 낸다 — 그러면 삭제 술어의 둘째
# 패스(`rm` 직전 재단언)에서 실경로 등식이 깨지고, 그 층이 **없으면** 지워진다.
cat > "$T/bin/readlink" <<'SHIM'
#!/bin/sh
if [ -n "${SHIM_READLINK_FLIP:-}" ]; then
  for a in "$@"; do
    case "$a" in
      *"$SHIM_READLINK_FLIP")
        n=$(( $(cat "${SHIM_READLINK_COUNT:-/dev/null}" 2>/dev/null || echo 0) + 1 ))
        [ -z "${SHIM_READLINK_COUNT:-}" ] || printf '%s\n' "$n" > "$SHIM_READLINK_COUNT"
        if [ "$n" -gt "${SHIM_READLINK_FLIP_AFTER:-1}" ]; then
          printf '%s\n' "/tmp/bv-17j-flipped-elsewhere"
          exit 0
        fi
        ;;
    esac
  done
fi
exec "$SHIM_REAL_READLINK" "$@"
SHIM
# **가짜 `stat`**(M17/17J · verifier r1 M-6) — 보관 디렉터리 **소유자 단언**의 증인. 그 경로의 `%u`
# 질의에만 다른 uid 를 내고 나머지는 진짜로 exec 한다(잠금 자리·env 파일 권한 술어가 전부 `stat` 를
# 쓰므로 통째로 가짜를 두면 모집단이 무너진다).
# **가짜 `date`**(M17/17J · verifier r2 H-1) — staging 이름의 `STAMP` 를 고정한다.
# 앞 판의 「같은 초에 다시 돌면 충돌한다」 단언 셋은 **두 run 이 같은 초에 떨어진다는 가정**에 걸려
# 있었고, 이 host 에서 40 회 중 7 회(17.5 %) 초를 넘겼다 — 가드 15 회 중 3 회가 그 넷으로 붉었고
# **CI job 이 그 가드를 그대로 돌린다**. 더 나쁜 것은 측정을 가린 것이다: 변이 N8(경합을 무시하고
# 지운다)이 그 넷 덕에 「붉게」 보였고 고유 붉음은 0 이었다.
# `SHIM_DATE_FIXED` 가 비어 있으면 **진짜로 exec** 한다(앞 모집단 무변경). 켜면 `+%Y%m%dT%H%M%S`
# **그 꼴의 질의에만** 답한다 — 가짜 docker 의 원장 시각(`-u +%Y-%m-%dT…`)은 그 꼴이 아니라 지나간다.
cat > "$T/bin/date" <<'SHIM'
#!/bin/sh
if [ -n "${SHIM_DATE_FIXED:-}" ]; then
  for a in "$@"; do
    case "$a" in
      '+%Y%m%dT%H%M%S') printf '%s\n' "$SHIM_DATE_FIXED"; exit 0 ;;
    esac
  done
fi
exec "$SHIM_REAL_DATE" "$@"
SHIM
cat > "$T/bin/stat" <<'SHIM'
#!/bin/sh
if [ -n "${SHIM_STAT_UID_FOR:-}" ] && [ "${1:-}" = -c ] && [ "${2:-}" = '%u' ] \
   && [ "${3:-}" = "$SHIM_STAT_UID_FOR" ]; then
  printf '%s\n' "${SHIM_STAT_UID:-999777}"
  exit 0
fi
exec "$SHIM_REAL_STAT" "$@"
SHIM
chmod +x "$T/bin/docker" "$T/bin/git" "$T/bin/flock" "$T/bin/readlink" "$T/bin/stat" "$T/bin/date"
export PATH="$T/bin:$PATH"
export SHIM_REAL_FLOCK="$REAL_FLOCK" SHIM_FLOCK_RC="" SHIM_REAL_DOCKER="$REAL_DOCKER"
export SHIM_REAL_READLINK="$REAL_READLINK" SHIM_REAL_STAT="$REAL_STAT" SHIM_REAL_DATE="$REAL_DATE"
export SHIM_DATE_FIXED=""
export SHIM_READLINK_FLIP="" SHIM_READLINK_FLIP_AFTER="" SHIM_READLINK_COUNT=""
export SHIM_STAT_UID_FOR="" SHIM_STAT_UID=""

SHIM_LOG="$T/shim.log"
# 항목 경계를 보존한 argv 기록(vr r2 G1) — `-e` 값의 **전체 등식**이 사는 자리다.
SHIM_ARGV_LOG="$T/shim-argv.log"
export SHIM_ARGV_LOG
export SHIM_LOG SHIM_STATE="$T/state" SHIM_GIT_EXPECT_C="$REPO_ROOT"
export SHIM_GIT_HEAD="$REL_SHA" SHIM_GIT_DIRTY="" SHIM_GIT_STATUS_RC=0
export SHIM_PS_FILE="" SHIM_PS_RC=0 SHIM_PS_NAME_HIT="" SHIM_CONFIG_FILE="" SHIM_IMAGE_IDS_OK=1
export SHIM_RUN_MARKER="" SHIM_RUN_SLEEP="" SHIM_RUN_RC=0 SHIM_NO_ENV_FROM_FILE="" SHIM_EMPTY_RUN_HELP="" SHIM_CONFIG_SLEEP=""
export SHIM_RUN_STDOUT=""
# 호출 차례별 답(M16/16A1b) — 비어 있으면 위 둘이 모든 호출에 쓰인다. 차례는 **파일**로 센다.
SHIM_RUN_SEQ_FILE="$T/shim-run-seq"
export SHIM_RUN_SEQ_FILE SHIM_RUN_RC_SEQ="" SHIM_RUN_STDOUT_DIR="" SHIM_RUN_LEDGER_SEQ=""
export SHIM_RUN_LEDGER_TORN="" SHIM_PS_NAME_ONLY=""
# **M17/17J — 백업·복원 점검의 자리**. 전부 빈 값이 **앞 판 그대로**다(`compose ps` 출력 0 ·
# `inspect` 출력 0 · `exec` 출력 없이 0). 그 기본값이 앞 1000 여 단언의 모집단을 바꾸지 않는다.
export SHIM_COMPOSE_PS_ID="" SHIM_PG_RUNNING="" SHIM_PG_OK="" SHIM_PG_USER="" SHIM_PG_DB=""
export SHIM_PG_TABLES="" SHIM_PG_ROWS="" SHIM_PG_RESTORE_RC="" SHIM_PG_RESTORE_EMPTY=""
export SHIM_PG_RESTORE_FULL_RC=""
export SHIM_TYPED_INSPECT_RC="" SHIM_INSPECT_IMAGE="" SHIM_INSPECT_LABEL=""
export SHIM_LABELS_RC="" SHIM_LABELS_JSON="" SHIM_RM_RC="" SHIM_PG_RESTORE_ERR=""
export SHIM_IMAGE_INSPECT_RC="" SHIM_LABEL_INSPECT_RC="" SHIM_PS_LABEL_HIT="" SHIM_COMPOSE_PS_ALL_ONLY=""
export SHIM_DOCKER_ROOT="" SHIM_COPY_RUNNING=""
# **M17/17E** — 탈퇴 파기 래퍼의 「돌고 있는 app 의 연결」 자리. 전부 빈 값이 앞 판 그대로다.
export SHIM_APP_ENV_JDBC="" SHIM_APP_ENV_DUP="" SHIM_APP_ENV_RC=""
# `_run` 과 `: > "$SHIM_LOG"` 자리마다 차례도 되감는다 — 그 둘을 한 함수로 묶는다.
_shim_seq_reset() { : > "$SHIM_RUN_SEQ_FILE"; }
_shim_seq_reset

# ── 공통 단언 ──────────────────────────────────────────────────────────────────
RUN_RC=0
_run() { # <명령…>
  : > "$SHIM_LOG"
  _shim_seq_reset
  RUN_RC=0
  "$@" > "$T/out" 2> "$T/err" || RUN_RC=$?
}
_expect_rc() { # <기대> <이름>
  if [ "$RUN_RC" = "$1" ]; then _ok "$2 (exit ${RUN_RC})"
  else _bad "$2 — exit ${RUN_RC} ≠ $1 · 마지막 줄: $(tail -n1 "$T/err" 2>/dev/null)"; fi
}
# **문면 일치는 `grep` 이 파일을 직접 읽는다**(M17/17I r4 · Codex r3 medium). 앞 판은
# `cat "$T/out" "$T/err" | grep -q` 였고 `grep -q` 는 **일치 즉시** 끝나므로 `cat` 이 SIGPIPE(141)로
# 죽는다 — `set -o pipefail` 아래에서 그 141 이 파이프의 상태가 되어 **일치했는데 「없다」로 읽혔다**
# (실측: 400KB 문면의 **앞**에 표식 하나 → `PIPESTATUS=141 0` · 비누출 단언 PASS = 실제 누출이
# 초록이었다. 표식이 **뒤**에 있으면 `cat` 이 끝까지 써서 발화하지 않는다 — 그 비대칭이 이 결함을
# 조용하게 만든다). 파이프를 없애면 종료 코드가 **셋으로** 갈린다: 0 있다 · 1 없다 · 그 밖 판정 불가.
# 읽기 실패를 「없다」로 접지 않는 것이 요점이다.
_text_found() { # <정규식> [문면 파일…] — 기본은 마지막 _run 의 둘
  local pattern="$1"
  shift
  if [ "$#" -eq 0 ]; then set -- "$T/out" "$T/err"; fi
  grep -qE -- "$pattern" "$@"
}
_expect_text() { # <정규식> <이름>
  local rc=0
  _text_found "$1" || rc=$?
  case "$rc" in
    0) _ok "$2" ;;
    1) _bad "$2 — 문면에 /$1/ 가 없다" ;;
    *) _bad "$2 — 판정 불가: 문면 파일을 읽지 못했다(grep rc ${rc})" ;;
  esac
}
_expect_no_text() { # <정규식> <이름>
  local rc=0
  _text_found "$1" || rc=$?
  case "$rc" in
    0) _bad "$2 — 문면에 /$1/ 가 있다" ;;
    1) _ok "$2" ;;
    *) _bad "$2 — 판정 불가: 문면 파일을 읽지 못했다(grep rc ${rc})" ;;
  esac
}
_expect_log() { # <정규식> <이름>
  if grep -qE -- "$1" "$SHIM_LOG"; then _ok "$2"; else _bad "$2 — 가짜 docker 가 /$1/ 를 받지 않았다"; fi
}
_expect_no_log() { # <정규식> <이름>
  if grep -qE -- "$1" "$SHIM_LOG"; then _bad "$2 — 가짜 docker 가 /$1/ 를 받았다"; else _ok "$2"; fi
}

echo "== 검사 자신의 전제 — 운영 잠금 자리를 만들지 않는다"
# **호출 경로로 잰다**(함수 직접 호출이 아니라 스크립트 실행) — 그래야 호출 줄이 빠지는 변이가 잡힌다.
BV_GUARDS_SELFTEST_LOCK_DIR="$T/no-such-lock-dir" _run ./tools/prod-guards-check.sh
_expect_rc 2 "잠금 자리가 없으면 판정 불가로 끝난다"
_expect_text '운영 자리를 만들지 않는다' "문면이 사유와 고치는 명령을 보인다"
_expect_no_text '잠금 자리 점검만 하고 끝낸다' "자리 점검을 건너뛰고 끝나지 않는다"
if [ -e "$T/no-such-lock-dir" ]; then _bad "그 자리를 만들었다"; else _ok "그 자리를 만들지 않았다"; fi

echo "== 검사 자신의 전제 — 비누출 단언이 긴 문면에서도 선다 (M17/17I r4, Codex r3 medium)"
# 네 꼴을 **같은 술어**(`_text_found`)로 재고 문면 파일은 따로 쓴다(마지막 `_run` 의 둘을 건드리지
# 않는다). ⓐ 와 ⓑ 가 앞 판에서 **갈렸다** — ⓐ 만 거짓 음성이었다.
_SELF_MARK='GUARD-SELFTEST-LEAK-MARK'
_self_filler() { head -c 400000 /dev/zero | tr '\0' 'x'; }
_self_rc() { # <정규식> <파일> → 술어의 종료 코드를 그대로
  local rc=0
  _text_found "$1" "$2" || rc=$?
  printf '%s' "$rc"
}
{ printf '%s\n' "$_SELF_MARK"; _self_filler; } > "$T/self-out"
if [ "$(_self_rc "$_SELF_MARK" "$T/self-out")" = 0 ]; then
  _ok "ⓐ 긴 문면 **앞**의 표식을 찾는다(앞 판은 pipefail 의 141 을 「없다」로 읽어 누출을 통과시켰다)"
else
  _bad "ⓐ 긴 문면 앞의 표식을 놓친다 — 비누출 단언이 실제 누출을 통과시킨다"
fi
{ _self_filler; printf '\n%s\n' "$_SELF_MARK"; } > "$T/self-out"
if [ "$(_self_rc "$_SELF_MARK" "$T/self-out")" = 0 ]; then
  _ok "ⓑ 긴 문면 **뒤**의 표식을 찾는다"
else
  _bad "ⓑ 긴 문면 뒤의 표식을 놓친다"
fi
# ⓒ 통제군 — 「언제나 있다」로 접히지 않는다(ⓐⓑ 가 공허하지 않다는 증인).
_self_filler > "$T/self-out"
if [ "$(_self_rc "$_SELF_MARK" "$T/self-out")" = 1 ]; then
  _ok "ⓒ 표식이 없는 같은 길이의 문면에서는 1 을 낸다 — 위 둘이 공허하지 않다"
else
  _bad "ⓒ 표식 없는 문면에서도 찾았다고 한다 — 위 두 단언이 공허하다"
fi
# ⓓ 문면을 읽지 못하면 **판정 불가**다 — 「없다」로 접으면 비누출 단언이 조용히 초록이 된다.
rm -f "$T/self-out"
if [ "$(_self_rc "$_SELF_MARK" "$T/self-out")" -ge 2 ]; then
  _ok "ⓓ 문면 파일이 없으면 2 이상을 낸다 — 읽기 실패를 「없다」로 접지 않는다"
else
  _bad "ⓓ 문면 파일이 없는데 「없다」로 접었다"
fi

echo "== 코드의 살아 있는 백틱 — 인용 상태를 따라가는 스캐너 (M15/15V r2, vr M-a · cr L-2)"
# 큰따옴표 안의 백틱 짝은 **명령 치환**이다. r1 이 더한 네 문면이 그 꼴이었고, 실측으로 **가짜 `sudo` 가
# 두 번 실행됐고** 그 단어가 출력에서 사라졌다. `bash -n` 은 백틱 안을 파싱 시점에 보지 않아 rc 0 이다.
#
# r1 의 래칫은 모집단이 **열거**였다 — 호출 이름(`_ok|_bad|_die|_expect_*`) 뒤에 공백 + 큰따옴표. 그래서
# 실측된 미탐이 셋이었다(전부 가짜 `sudo` 가 실제로 실행되고 GREEN): `_expect_text '…' "… 설명 …"` 의
# **둘째** 인자(그 꼴이 가드에 97 줄) · 래퍼의 `echo "collection: …"`(비주석 6 줄) · `|| _die \` 다음 줄의
# 문면. 분류를 더 정교하게 하는 처방은 그 분류가 다시 열거라 같은 자리를 다시 연다.
#
# 그래서 **구성**으로 바꾼다: 두 스크립트의 **모든 줄**을 셸 인용 상태를 따라가며 훑고, 살아 있는 백틱
# (단일 인용 밖 · 주석 밖 · 탈출 아님)이 **0** 인지 본다. `$( )` 치환은 이 저장소의 의도된 관용구라
# (모집단에 22 줄) 금지하지 않는다 — 사고 경로인 백틱만 닫는다.
#
# **받는 꼴을 정하고 나머지는 정지시킨다.** 상태는 줄을 넘어 이어진다(이 파일의 awk 프로그램과
# `"$(printf … \` 꼴이 여러 줄에 걸친다). 줄 끝에서 인용이 닫히지 않은 채 **파일이 끝나면** STOP 이고,
# heredoc 의 꼴이 `<<'DELIM'`·`<<DELIM` 가 아니어도 STOP 이다 — 조용히 빠지는 가지를 두지 않는다.
# 인용 heredoc 본문은 **그 자체로 셸 프로그램**이라(이 파일의 heredoc 은 실행되는 가짜를 만든다) 새
# 상태로 따로 훑는다. 비인용 heredoc 본문은 백틱이 인용과 무관하게 살아 있으므로 글자로 본다.
#
# **비공허는 줄 수가 아니라 대조로 잰다**(cr L-2: r1 의 문턱은 `-ge 1` 인데 실값이 216 이었다 — 추출이
# 99.5% 무너져도 초록이다). 스캐너를 **양성 probe**(미탐 셋을 그대로 심은 fixture)와 **음성 probe**
# (오탐 셋: 줄 끝 주석 · 단일 인용 · awk 프로그램 안 · `${0##*/}` · 여러 줄 연속)에 돌려 둘 다 잰다.
cat > "$T/backtick-scan.awk" <<'BTSCAN'
BEGIN { SQ = "'"; DQ = "\""; BT = sprintf("%c", 96); sp = 0; bsp = 0; hd = ""; hdraw = 0 }
function ctx(st, n) { return n > 0 ? st[n] : "B" }
function hit(ln, why) { mark = mark FILENAME ":" ln why " " }
function walk(s, st, sp, ln,    i, c, n, cx, esc, prev, rest) {
  esc = 0; prev = ""; n = length(s)
  for (i = 1; i <= n; i++) {
    c = substr(s, i, 1); cx = ctx(st, sp)
    if (esc)                    { esc = 0; prev = c; continue }
    if (c == "\\" && cx != "S") { esc = 1; prev = c; continue }
    if (cx == "S")              { if (c == SQ) sp--; prev = c; continue }
    if (c == BT)                { live++; hit(ln, ""); prev = c; continue }
    if ((cx == "B" || cx == "C") && c == "#" && (i == 1 || prev == " " || prev == "\t" \
        || prev == ";" || prev == "&" || prev == "|" || prev == "(")) return sp
    if (c == SQ && cx != "D")   { st[++sp] = "S"; prev = c; continue }
    if (c == "$" && substr(s, i + 1, 1) == "(") { st[++sp] = "C"; i++; prev = "("; continue }
    if (c == DQ)                { if (cx == "D") sp--; else st[++sp] = "D"; prev = c; continue }
    if (c == ")" && cx == "C")  { sp--; prev = c; continue }
    if (c == "<" && substr(s, i + 1, 1) == "<" && (cx == "B" || cx == "C")) {
      rest = substr(s, i + 2)
      if (rest ~ /^[<(]/) { i += 2; prev = "<"; continue }
      if (match(rest, /^-?'[A-Za-z_][A-Za-z0-9_]*'/)) {
        hd = substr(rest, RSTART, RLENGTH); sub(/^-?'/, "", hd); sub(/'$/, "", hd); hdraw = 0
      } else if (match(rest, /^-?[A-Za-z_][A-Za-z0-9_]*/)) {
        hd = substr(rest, RSTART, RLENGTH); sub(/^-?/, "", hd); hdraw = 1
      } else { stop++; hit(ln, "(heredoc 꼴)"); prev = "<"; continue }
      i += 1 + RLENGTH; prev = SQ; continue
    }
    prev = c
  }
  return sp
}
hd != "" {
  t = $0; sub(/^[[:space:]]+/, "", t)
  if (t == hd) {
    if (bsp > 0) { stop++; hit(FNR, "(heredoc 본문 인용 미닫힘)") }
    hd = ""; bsp = 0; next
  }
  scanned++
  if (hdraw) { if (index($0, BT) > 0) { live++; hit(FNR, "(비인용 heredoc)") } ; next }
  # SKIPHD — 인용 heredoc 본문을 **데이터로** 건너뛴다. `tools/*.sh` 의 heredoc 은 실행되는
  # 가짜를 만들므로 셸로 훑는 쪽이 맞지만, ④ 등재본의 heredoc 은 SQL 데이터다(cr L-1).
  if (SKIPHD) next
  bsp = walk($0, bst, bsp, FNR)
  next
}
{ scanned++; sp = walk($0, st, sp, FNR) }
END {
  if (sp > 0)   { stop++; hit("EOF", "(인용 미닫힘)") }
  if (hd != "") { stop++; hit("EOF", "(heredoc 미닫힘)") }
  printf "SCANNED %d\n", scanned
  if (live > 0) printf "LIVE %d %s\n", live, mark
  if (stop > 0) printf "STOP %d %s\n", stop, mark
}
BTSCAN
# **새 래퍼 셋도 모집단이다**(vr r1 F5). 앞 판은 둘뿐이라 `tools/prod-opening-*.sh` 와 뽑은 술어가 사는
# `tools/prod-env.sh` 가 **스캔 밖**이었다 — evidence 가 「큰따옴표 안 백틱 0 … 가드가 그 축을 따로
# 잰다」로 적은 문장이 그 부분에서 거짓이었다(값 자체는 참이었다: 떼어 돌린 스캐너가 LIVE 0 을 냈다).
# 이 slice 가 그 세 파일을 만들거나 만졌으므로 모집단에 든다.
BACKTICK_FILES=(
  tools/prod-collection.sh
  tools/prod-guards-check.sh
  tools/prod-env.sh
  tools/prod-opening-collection.sh
  tools/prod-opening-promote.sh
  tools/prod-award-collection.sh
  tools/prod-requirement-collection.sh
  # 라운드 4 의 신설 — 이 자리에 넣지 않으면 그 스크립트는 **훑이지 않는다**(모집단은 열거다).
  # 아래 둘은 17K 가 더했다 — **수 등식은 병합에서 손으로 맞춰야 한다**(열거는 합집합으로 자동 병합
  # 되지만 그 수는 한쪽 값이 이긴다. 그 어긋남을 가드가 잡았다).
  tools/prod-requirement-disposal.sh
  tools/prod-sample-gauge.sh
  tools/prod-backup.sh
  tools/prod-restore-check.sh
  tools/prod-run-watch.sh
  tools/prod-alert-telegram.sh
  tools/prod-account-purge.sh
  # M16/16F-2 의 신설 — 열거에 넣지 않으면 그 스크립트는 **훑이지 않고도 초록**이다.
  tools/prod-snapshot-extract.sh
)
# **실값을 주석에 베껴 적지 않는다**(승인 전 묶음 — cr L-3·L-4 · vr L-3). 이 slice 에서 손으로 적은
# 수가 세 라운드 연속 어긋났다(507↔508 · 212↔216 · 2805↔2809). 게이트가 실값을 **찍으므로** 주석의
# 사본은 낡을 자리밖에 되지 않는다 — 하한만 남긴다. 하한이 하는 일은 「모집단이 무너졌다」 하나이고,
# 스캐너의 **기능**은 아래 양성·음성 probe 가 따로 받는다.
BACKTICK_FLOOR=2500
_bt_scan() { # <파일…> — 파일마다 새 상태로
  local _f
  for _f in "$@"; do awk -f "$T/backtick-scan.awk" "$_f" || true; done
}
_bt_num() { printf '%s\n' "$2" | awk -v k="$1" '$1 == k { s += $2 } END { print s + 0 }'; }
_bt_where() { printf '%s\n' "$2" | awk -v k="$1" '$1 == k { for (i = 3; i <= NF; i++) print $i }' \
  | LC_ALL=C sort -u | tr '\n' ' '; }
# 양성 probe — 미탐 셋을 그대로 심는다. 백틱은 **런타임에 끼운다**: 이 파일에 축어로 적으면 스캐너가
# 자기 fixture 를 집어 영원히 붉다(그 꼴을 예외로 빼면 그 예외가 구멍이다).
BT_CH="$(printf '\140')"   # 8진 140 = 백틱. `printf %c 96` 은 인자의 첫 글자(9)를 낸다 — 양성 대조가 그 실수를 잡았다.
{ printf '%s\n' "_expect_text 'p' \"설명 ${BT_CH}sudo -n true${BT_CH} 끝\""
  printf '%s\n' "echo \"collection: ${BT_CH}sudo -n true${BT_CH} 거절\""
  printf '%s\n' '[ -n "$x" ] \'
  printf '%s\n' '  || _die \'
  printf '%s\n' "    \"root 에 ${BT_CH}sudo -n true${BT_CH} setgid 가 없다\" 3"
} > "$T/bt-probe-live.sh"
# 음성 probe — 오탐 꼴 다섯. 여기는 **축어**로 적는다(이 블록 자신이 그 꼴들을 담고도 0 이어야 한다는
# 진술이고, 가드를 훑을 때 이 본문도 같은 스캐너를 지난다).
cat > "$T/bt-probe-dead.sh" <<'BTDEAD'
_die "실행 상태 root 를 읽지 못했다" 3  # `stat` 실패
x='literal `backtick` in single quotes'
y="$(awk '/^```$/ {inb = 1} inb {print}' f)"
z="${0##*/}"
w="$(printf '%s\n' 'a' \
  'b' | sort)"
BTDEAD
bt_live_probe="$(_bt_scan "$T/bt-probe-live.sh")"
bt_dead_probe="$(_bt_scan "$T/bt-probe-dead.sh")"
bt_pos="$(_bt_num LIVE "$bt_live_probe")"
bt_neg="$(( $(_bt_num LIVE "$bt_dead_probe") + $(_bt_num STOP "$bt_dead_probe") ))"
if [ "$bt_pos" -ge 3 ] && [ "$bt_neg" = 0 ]; then
  _ok "백틱 스캐너의 양성·음성 대조가 선다 — 미탐 셋을 심은 probe 에서 ${bt_pos} 자를 집고(둘째 인자·echo 문면·연속 줄), 오탐 꼴 다섯(줄 끝 주석·단일 인용·awk 프로그램 안·매개변수 확장·여러 줄 연속)에서 0 이다"
else
  _bad "백틱 스캐너의 대조가 어긋났다 — 양성 ${bt_pos} 자(3 이상이어야) · 음성 ${bt_neg}(0 이어야). 스캐너가 죽었으면 아래 「0 이다」는 공허하다"
fi
bt_out="$(_bt_scan "${BACKTICK_FILES[@]}")"
bt_scanned="$(_bt_num SCANNED "$bt_out")"
if [ "${#BACKTICK_FILES[@]}" = 15 ] && [ "$bt_scanned" -ge "$BACKTICK_FLOOR" ]; then
  _ok "백틱 스캐너의 모집단이 열다섯 in_scope 스크립트의 ${bt_scanned} 줄이다(하한 ${BACKTICK_FLOOR}) — 주석·문면 자리만이 아니라 **모든 줄**이다"
else
  _bad "백틱 스캐너의 모집단이 무너졌다 — 파일 ${#BACKTICK_FILES[@]} 개(15 이어야) · 훑은 줄 ${bt_scanned}(하한 ${BACKTICK_FLOOR}). 파일을 빼거나 크게 줄였으면 열거와 하한을 함께 고친다"
fi
bt_live="$(_bt_num LIVE "$bt_out")"
bt_stop="$(_bt_num STOP "$bt_out")"
if [ "$bt_live" = 0 ] && [ "$bt_stop" = 0 ]; then
  _ok "두 스크립트에 살아 있는 백틱이 0 이다(단일 인용·주석·탈출 밖의 백틱은 명령 치환이다 — 문면을 짜는 자리가 명령을 돌리는 자리가 된다)"
else
  _bad "살아 있는 백틱 ${bt_live} 자 · 스캐너가 받지 않는 꼴 ${bt_stop} 군데: $(_bt_where LIVE "$bt_out")$(_bt_where STOP "$bt_out")— 셸이 그 백틱을 **실행하는 자리면** 걷거나 탈출한다(걷는 쪽이 읽기에 낫다). **인용 heredoc 본문의 백틱이 데이터라면 처방이 다르다**(vr L-2 = cr L-1): 본문은 셸 프로그램으로 훑으므로 fixture·문서의 리터럴 백틱이 여기서 붉는다 — 걷지 말고 그 자리를 **단일 인용으로 감싼다**. STOP 은 인용이 파일 끝까지 닫히지 않았거나 heredoc 꼴이 받는 둘(인용·비인용 DELIM) 밖이라는 뜻이다"
fi
unset bt_out bt_live bt_stop bt_scanned bt_pos bt_neg bt_live_probe bt_dead_probe BT_CH BACKTICK_FLOOR

echo "== prod-env.sh(M15/15R · S-8) — 데몬 선택 축 셋을 닫는다"
# `COMPOSE_*`·`GIT_*` 는 접두로 비우면서 `DOCKER_HOST`·`DOCKER_CONTEXT` 는 남아 있었다. 그 둘은 세 래퍼의
# **모든 docker 호출**이 어느 데몬을 보는지를 환경 문자열 하나로 바꾼다 — §13.4 ①~⑤ 는 운영자 셸에서
# 손으로 미는 절차이고, 그 셸이 다른 context 를 쥐고 있을 수 있다. 오늘도 fail-closed 이긴 하다
# (남의 데몬에서는 이미지 등식이 `exit 3` 에서 선다) — 그 거절이 **데몬을 잘못 골랐다**는 이야기를
# 하지 않는 것이 비용이다.
#
# **`DOCKER_CONFIG`·`HOME` 은 건드리지 않는다**(cr N-1 이 되살린 자리 — 떨어뜨리면 compose 가 사용자
# 플러그인으로 깔린 host 에서 매 run 이 「통째로 버렸다」로 끝난다). 그래서 이 단언의 **음성 대조는
# 같은 줄 안에 있다**: `DOCKER_CONFIG` 가 살아남는지를 함께 본다(접두로 비우는 처방이면 여기서 선다).
#
# **셋째 축**(v F6): 두 변수를 비워도 `DOCKER_CONFIG` 아래 `config.json` 의 `currentContext` 가 남는다
# (`docker context use` 가 쓰는 자리). 그래서 `DOCKER_CONTEXT` 는 **비우는 것이 아니라 내장 `default` 로
# 못박는다** — 그 변수가 `currentContext` 를 이기므로 플러그인 탐색 축을 건드리지 않고 닫힌다.
# 여기서 `default` **값까지** 단언한다: 그냥 비우는 앞 판으로 되돌리면 `exit 12` 에서 선다.
RUN_RC=0
(
  export DOCKER_HOST=tcp://127.0.0.1:1 DOCKER_CONTEXT=elsewhere DOCKER_CONFIG="$T/dockercfg"
  # shellcheck source=tools/prod-env.sh
  . "$REPO_ROOT/tools/prod-env.sh"
  [ -z "${DOCKER_HOST:-}" ] || exit 11
  [ "${DOCKER_CONTEXT:-}" = default ] || exit 12
  [ "${DOCKER_CONFIG:-}" = "$T/dockercfg" ] || exit 13
) > "$T/out" 2> "$T/err" || RUN_RC=$?
_expect_rc 0 "source 뒤 DOCKER_HOST 는 비고 DOCKER_CONTEXT 는 default 로 못박히고 DOCKER_CONFIG 는 남는다(11 안 비움 · 12 못박기 없음 · 13 과잉)"

echo "== prod-env.sh JVM 옵션 술어 — 처방과 같은 폭인가 (cr r4 R4-3)"
# **두 열로 잰다** — 받는 꼴과 거절하는 꼴을 **같은 표에서** 본다. 한 열만 있으면 「전부 받는다」나
# 「전부 거절한다」가 통과한다(앞 판은 `0`·`00`·`100.5` 를 받았고, 거절 문면은 처방 등식을 주장했다).
_jvm_ok_cases=(
  '-XX:MaxRAMPercentage=70'
  '-XX:MaxRAMPercentage=100'
  '-XX:MaxRAMPercentage=100.0'
  '-XX:MaxRAMPercentage=12.5'
)
_jvm_bad_cases=(
  '-XX:MaxRAMPercentage=0'
  '-XX:MaxRAMPercentage=00'
  '-XX:MaxRAMPercentage=100.5'
  '-XX:MaxRAMPercentage=007'
  '-XX:MaxRAMPercentage=70 -Djdk.httpclient.HttpClient.log=all'
  '-Xmx3g -XX:MaxRAMPercentage=70'
  ''
)
_jvm_ok_hits=0 _jvm_bad_hits=0
for _c in "${_jvm_ok_cases[@]}"; do
  if _prod_jvm_options_ok "$_c"; then _jvm_ok_hits=$((_jvm_ok_hits + 1)); else _bad "JVM 옵션 술어 — 처방 꼴을 거절한다: ${_c}"; fi
done
for _c in "${_jvm_bad_cases[@]}"; do
  if _prod_jvm_options_ok "$_c"; then _bad "JVM 옵션 술어 — 처방 밖을 받는다: ${_c:-(빈 값)}"; else _jvm_bad_hits=$((_jvm_bad_hits + 1)); fi
done
unset _c
[ "$_jvm_ok_hits" = "${#_jvm_ok_cases[@]}" ] && [ "$_jvm_bad_hits" = "${#_jvm_bad_cases[@]}" ] \
  && _ok "JVM 옵션 술어 — 처방 꼴 ${_jvm_ok_hits} 개를 받고 처방 밖 ${_jvm_bad_hits} 개를 거절한다(두 열이 다 비지 않았다)" \
  || _bad "JVM 옵션 술어 — 두 열의 계수가 맞지 않는다(받음 ${_jvm_ok_hits}/${#_jvm_ok_cases[@]} · 거절 ${_jvm_bad_hits}/${#_jvm_bad_cases[@]})"
unset _jvm_ok_hits _jvm_bad_hits _jvm_ok_cases _jvm_bad_cases

echo "== prod-env.sh 공개 신선도 켜기 리터럴 — 네 경우를 양방향으로 (M17/17M 켜기)"
# 운영 조립에서 그 경로가 **열려 있다**가 이 켜기의 전부이고, 해석된 compose 가 그 사실을 나르는
# 자리는 이 키 하나다. 끄는 길이 운영 env 가 아니라 **PR** 이므로(17M D-1) 그 PR 이 지나는 게이트는
# 이 단언뿐이다 — 그만큼 한 열로는 모자란다. 참일 때 통과하는 것만 재면 **값을 아예 보지 않는 판**이
# 같은 초록을 낸다(앞 JVM 축에서 실제로 그랬다: 호출부 0 인 함수가 머리말만으로 「묶었다」였다).
#
# **네 경우를 같은 자리에서** 센다 — 참 · 꺼짐 값 · 빈 값 · 키 부재. 마지막 둘은 **다른 축이 잡는다**:
# 빈 값은 값 단언이, 키 부재는 그보다 **앞에 선 키 집합 등식**이 잡는다. 어느 축이 잡는지까지
# 문면으로 고정한다 — 「선다」만 재면 두 축 가운데 하나가 사라져도 남은 쪽이 그 자리를 덮어 조용하다.
_predicate_pubfresh() { # <cfg 파일> — 공유 술어를 그 입력으로 직접 돌린다
  RUN_RC=0
  # 형제 helper(`_run`·`_predicate_git`)와 같은 꼴로 로그를 비운다 — 이 블록은 가짜 docker 단언을
  # 쓰지 않지만, 비우지 않으면 뒤에 그런 단언이 붙는 날 **앞 블록이 남긴 로그**를 읽는다.
  : > "$SHIM_LOG"
  ( _prod_config_surface_ok "$(cat "$1")" || { printf '%s\n' "$_PROD_SURFACE_ERR" >&2; exit 1; } ) \
    > "$T/out" 2> "$T/err" || RUN_RC=$?
}
# **바꿔치운다**(더하지 않는다) — 그 축만 옮긴 변종을 짓고 **실제로 바뀌었는지** 먼저 본다.
# 치환이 0 회면 변종은 원본이고, 그 위의 「거절한다」는 재지 않은 것과 같은 값이다.
#
# 대조는 **파일 바이트가 아니라 그 키의 값**이다(형제 변종들과 같은 꼴). `jq` 는 받은 JSON 을 다시
# 찍으므로 fixture 의 조밀한 꼴과 바이트로 **언제나** 달라진다 — 파일을 비교하면 식이 엉뚱한 자리를
# 가리켜 값이 그대로여도 「바뀌었다」가 되어 그 단언이 공허해진다.
#
# 변종 경로를 **값으로 돌려주지 않는다**: `$(…)` 안의 `_die` 는 서브셸만 끝내고 검사는 그대로
# 이어진다(전제 실패가 조용히 통과가 된다). 고정 자리에 짓고 호출자가 그 자리를 읽는다.
PF_ENV='.services.app.environment.BIDVECTOR_PUBLICFRESHNESS_ENABLED'
PF_VARIANT="$T/cfg-pubfresh.json"
_pubfresh_value() { # <cfg 파일> — 그 키의 값(키가 없으면 표식 — 빈 값과 가른다)
  jq -r "${PF_ENV} // \"(키 없음)\"" "$1"
}
_pubfresh_variant() { # <jq 식> — $PF_VARIANT 에 변종을 짓는다
  local got want
  jq "$1" "$T/cfg.json" > "$PF_VARIANT" \
    || _die "공개 신선도 변종 fixture 를 짓지 못했다 — 판정 불가" 2
  # **읽기 실패를 「바뀌었다」로 접지 않는다**: `[ "$(…)" != "$(…)" ]` 꼴에서는 `jq` 가 죽어도 빈
  # 문자열이 될 뿐이고, 피연산자 자리라 `set -e` 가 발화하지 않는다 — 변종 쪽만 못 읽어도
  # 「달라졌다」가 참이 되어 치환 0 회 가드가 **공허하게 통과**한다. 먼저 **대입**으로 받는다:
  # `var=$(cmd)` 의 종료 코드는 그 명령의 것이므로 읽기 실패가 여기서 멈춘다. 「비어 있지 않음」으로
  # 가르지 않는 사유는 **빈 값이 재는 경우 가운데 하나**라서다(빈 문자열은 정당한 입력이다).
  got="$(_pubfresh_value "$PF_VARIANT")" \
    || _die "공개 신선도 변종에서 그 키를 읽지 못했다 — 판정 불가" 2
  want="$(_pubfresh_value "$T/cfg.json")" \
    || _die "공개 신선도 원본에서 그 키를 읽지 못했다 — 판정 불가" 2
  [ "$got" != "$want" ] \
    || _die "공개 신선도 변종의 그 키 값이 원본과 같다(치환 0 회) — 판정 불가" 2
}
_predicate_pubfresh "$T/cfg.json"
_expect_rc 0 "양성 — 켜기 리터럴이 계약 값이면 통과한다(그 값은 이 파일의 fixture case 와 prod-env.sh 의 단언이 함께 쥔다)"
_pubfresh_variant "${PF_ENV} = \"false\""
_predicate_pubfresh "$PF_VARIANT"
_expect_rc 1 "음성 — 꺼짐 값이면 거절한다(끄는 길은 운영 env 가 아니라 그 줄을 되돌리는 PR 이다)"
_expect_text '공개 신선도 켜기 리터럴' "음성 — 꺼짐 값이 선 자리가 그 축이다"
_pubfresh_variant "${PF_ENV} = \"\""
_predicate_pubfresh "$PF_VARIANT"
_expect_rc 1 "음성 — 빈 값이면 거절한다(빈 값은 기동을 막지 않는 조용한 꺼짐이다)"
_expect_text '공개 신선도 켜기 리터럴' "음성 — 빈 값이 선 자리도 같은 축이다"
_pubfresh_variant "del(${PF_ENV})"
_predicate_pubfresh "$PF_VARIANT"
_expect_rc 1 "음성 — 키가 통째로 없으면 거절한다(없음을 통과로 읽지 않는다)"
_expect_text '빠짐\[app\.BIDVECTOR_PUBLICFRESHNESS_ENABLED' "음성 — 키 부재는 앞에 선 키 집합 등식이 잡는다(그 문면이 빠진 키를 든다)"

echo "== 운영 compose 가 그 켜기 값을 정하는가 (M17/17M 켜기 · vr r2 N-1)"
# **열려 있던 축은 이것 하나다.** 운영 조립은 compose 를 `BIDVECTOR_PROD_COMPOSE_FILES` 의 순서로
# 싣고 **가운데 `docker/compose.local-tls.yaml` 이 같은 키를 참으로 둔다**. 그래서 운영 compose 에서
# 그 줄을 **지우면** 해석값이 그 참으로 남아 — 실 compose 를 해석하는 걸음도, 운영 env 키 등식도,
# 위 fixture 축도 전부 **초록**이다(실측). 닫는 것은 앱의 기본값이 아니라 운영 compose 의 **명시적
# 거짓**이므로, 「지우면 기본값(꺼짐)으로 돌아간다」고 믿고 줄을 지우는 끄기 시도에서 경로는 열린 채
# 남는다. 그 믿음은 이 파일의 주석이 막지 못한다 — 구조가 막아야 한다.
#
# **「키 이름이 있는가」로는 모자랐다**(vr r2 N-1): `KEY: !reset null` 은 키를 든 채 값을 내려놓아
# 삭제와 **같은 상태**를 다른 꼴로 만든다. 꼴을 하나씩 막으면 다음 꼴에서 다시 열리므로 **받는 꼴
# 하나만** 받는다 — 그 키는 `services.app.environment` 매핑에 **직접** 있고, 그 값은 **태그 없는
# 문자열 스칼라**여야 한다. 그러면 뒤 파일의 스칼라가 앞 파일을 덮으므로 「이 파일이 값을 정한다」가
# 선다. 거절되는 꼴: 태그(`!reset`·`!override`·`!!str`) · 병합 키로 들어온 값 · 별칭 · `null`·`~`·빈
# 값 · 따옴표 없는 불리언 · 컬렉션 · 다른 서비스 · 목록 꼴 environment.
#
# 판정은 **노드 층**에서 한다. 앞 판은 태그를 흡수하는 로더 위에 서 있어 이 축을 **볼 수 없었다** —
# 값을 푼 뒤의 자료에는 태그도 별칭도 남지 않는다. `yaml.compose` 는 태그와 꼴이 보이는 그 층을 준다.
#
# **값 등식은 여기서 재지 않는다.** 그 축은 `tools/prod-proxy-sites-check.sh` 가 매 PR 에서 **실
# compose 를 해석해** 같은 술어(`_prod_config_surface_ok`)로 이미 잰다 — 사본을 두지 않는다. 여기서
# 재는 것은 그 해석이 **볼 수 없는 것**, 곧 이 파일이 그 값을 정하는가뿐이다.
#
# **위 블록의 「키 부재」 경우와는 다른 축이다.** 그쪽은 **해석된** config 에서 키가 사라진 상태이고,
# 이 꼴들은 해석값을 바꾸지 않는다 — 두 경우는 서로 대응하지 않는다.
#
# 파서가 없으면 **exit 2 로 멈춘다**: 재지 못한 것은 통과가 아니다(예약 감시 워크플로 검사와 같은
# 규율 — 그 걸음도 같은 job 에서 같은 파서를 쓴다).
PF_KEY=BIDVECTOR_PUBLICFRESHNESS_ENABLED
PF_PROD_COMPOSE=docker/compose.prod.yaml
PF_OVERLAY_COMPOSE=docker/compose.local-tls.yaml
_pf_compose_literal() { # <compose 파일> <키> — 그 값(받는 꼴일 때만). 3 파서 없음 · 4 키 부재 · 5 구조 · 6 열기 실패 · 7 꼴 · 8 YAML 거부
  python3 -I - "$1" "$2" <<'PY'
import sys

try:
    import yaml
except ImportError:
    sys.exit(3)

PATH = sys.argv[1]
KEY = sys.argv[2]
STR_TAG = "tag:yaml.org,2002:str"

try:
    handle = open(PATH, encoding="utf-8")
except OSError:
    sys.exit(6)
try:
    with handle:
        root = yaml.compose(handle, Loader=yaml.SafeLoader)
except (yaml.YAMLError, UnicodeDecodeError):
    # 디코딩 실패도 「파서가 그 파일을 거부했다」와 같은 자리다 — 안 가르면 traceback 과 rc 1 로
    # 빠져나가 셸의 `*)` 가지가 엉뚱한 사유를 찍는다(cr r1 LOW).
    sys.exit(8)


def direct_children(node, name):
    # **직접** 있는 키만 본다. `compose` 는 병합 키(`<<:`)를 풀지 않으므로 그것으로 들어온 값은
    # 여기서 보이지 않는다 — 그 꼴이 거절되는 것은 열거가 아니라 이 층의 성질이다.
    #
    # **첫 일치가 아니라 전부 모은다**(cr r1 LOW). 같은 이름이 둘이면 「첫 항목」을 보는 술어는 값을
    # **정하는 쪽**을 보지 않는다 — 실측: `K: "true"` 뒤에 `K: !reset null` 을 두면 앞 판이 초록이고
    # 순서를 뒤집으면 붉었다. 그 꼴은 `docker compose config` 도 거부하지만(중복 매핑 키) 그 거부를
    # 전제로 삼지 않고 **여기서 센다** — 이 저장소에는 「병합이 키를 두 번 넣는」 이력이 있다.
    return [
        value_node
        for key_node, value_node in node.value
        if isinstance(key_node, yaml.ScalarNode)
        and key_node.tag == STR_TAG
        and key_node.value == name
    ]


cursor = root
for name in ("services", "app", "environment"):
    if not isinstance(cursor, yaml.MappingNode):
        sys.exit(5)
    found = direct_children(cursor, name)
    if len(found) != 1:
        sys.exit(5)
    cursor = found[0]
if not isinstance(cursor, yaml.MappingNode):
    sys.exit(5)

found = direct_children(cursor, KEY)
if not found:
    sys.exit(4)
if len(found) != 1:
    sys.exit(7)
target = found[0]
if not isinstance(target, yaml.ScalarNode) or target.tag != STR_TAG:
    sys.exit(7)

# **태그를 쓴 자리는 거절한다.** 노드의 태그만 보면 `!!str` 은 암묵 해석과 구별되지 않는다 —
# 이벤트 층에서 「태그를 썼는가」를 따로 거둬 그 자리의 바이트 위치로 맞댄다. 두 층은 같은 스캐너에서
# 나오므로 그 위치가 구성상 일치한다.
try:
    handle = open(PATH, encoding="utf-8")
except OSError:
    sys.exit(6)
try:
    with handle:
        tagged = {
            event.start_mark.index
            for event in yaml.parse(handle)
            if isinstance(event, yaml.ScalarEvent) and event.tag is not None
        }
except (yaml.YAMLError, UnicodeDecodeError):
    sys.exit(8)
if target.start_mark.index in tagged:
    sys.exit(7)

# **별칭으로 온 값도 거절한다.** 별칭은 앵커와 **같은 노드 객체**로 합성되므로, 그 노드가 문서에서
# 두 번 이상 자식으로 나타나면 **값이 이 자리에만 매여 있지 않다**는 뜻이다 — 앵커가 여기 있든 저기
# 있든 같다(계수가 세는 것은 「이 노드가 공유됐다」이고 「값이 딴 데서 왔다」가 아니다). 받는 꼴은
# 이 자리에만 있는 스칼라 하나다. 컨테이너는 한 번만 펼쳐 순환에서도 멈춘다.
seen = 0
visited = set()
stack = [root]
while stack:
    node = stack.pop()
    if id(node) in visited:
        continue
    visited.add(id(node))
    children = []
    if isinstance(node, yaml.MappingNode):
        for key_node, value_node in node.value:
            children.append(key_node)
            children.append(value_node)
    elif isinstance(node, yaml.SequenceNode):
        children.extend(node.value)
    for child in children:
        if child is target:
            seen += 1
        stack.append(child)
if seen != 1:
    sys.exit(7)

sys.stdout.write(target.value)
PY
}
pf_rc=0
_pf_compose_literal "$PF_PROD_COMPOSE" "$PF_KEY" > /dev/null || pf_rc=$?
case "$pf_rc" in
  0) _ok "운영 compose 가 그 켜기 값을 정한다(app 환경 매핑에 그 키가 직접 있고 값이 태그 없는 문자열 스칼라다 — 값 자체는 여기서 보지 않는다)" ;;
  4) _bad "운영 compose 의 app 환경에 그 켜기 키가 **직접** 없다 — **지워도 닫히지 않는다**: ${PF_OVERLAY_COMPOSE} 가 같은 키를 두고 운영 조립이 그 파일도 싣는다(BIDVECTOR_PROD_COMPOSE_FILES). 해석값은 그대로 남아 실 compose 를 보는 걸음도 초록이다. 닫을 때는 줄을 지우지 말고 값을 'false' 로 **바꾼다**(병합 키로 들어온 값도 여기서는 「직접」이 아니다)" ;;
  7) _bad "운영 compose 가 그 키를 들지만 **값을 정하지 않는다** — 받는 꼴은 태그 없는 문자열 스칼라 하나다. 태그(!reset·!override·!!str)·**값 자리의** 별칭·null·~·빈 값·따옴표 없는 불리언·컬렉션, 그리고 **app 환경에 같은 키가 둘 이상**인 꼴이 전부 이 자리에서 선다. 그런 꼴은 줄을 지운 것과 **같은 상태**이고(해석값은 ${PF_OVERLAY_COMPOSE} 의 값이 남는다) 실 compose 를 보는 걸음에는 보이지 않는다" ;;
  3) _die "PyYAML 이 없다 — 운영 compose 를 구조로 읽을 수 없다(판정 불가). 러너에 python3 -c 'import yaml' 이 서는지 보고, 없으면 그 자리에 설치 걸음을 둔다" 2 ;;
  5) _die "운영 compose 의 구조가 기대와 다르다 — services.app.environment 를 매핑으로 하나씩 따라가지 못했다(목록 꼴 environment · 그 경로 걸음에 **같은 키가 둘 이상**인 꼴 포함). 파일은 읽었고 YAML 로도 읽혔다(판정 불가)" 2 ;;
  6) _die "운영 compose 파일을 열지 못했다: ${PF_PROD_COMPOSE} — 경로와 권한을 본다(판정 불가)" 2 ;;
  8) _die "운영 compose 를 YAML 로 읽지 못했다 — 파서가 그 파일을 거부했다(YAML 꼴이 아니거나 UTF-8 로 디코딩되지 않는다 · 판정 불가)" 2 ;;
  *) _die "운영 compose 의 그 키를 읽지 못했다(rc ${pf_rc}) — 판정 불가" 2 ;;
esac
# **합성 입력으로 꼴 축을 함께 센다.** 실 파일로는 만들 수 없는 꼴이 있고(그 파일을 고치면 운영
# 조립이 바뀐다) 그 가운데 **같은 키가 둘**은 앞 판에서 초록이었다(실측 — 첫 일치만 봤다). 받는 꼴
# 하나와 그 변형을 같은 자리에서 돌려 **양성 대조와 거절을 두 열로** 둔다.
_pf_case() { # <이름> <YAML> <기대 rc>
  local rc=0
  printf '%s' "$2" > "$T/pf-case.yaml"
  _pf_compose_literal "$T/pf-case.yaml" "$PF_KEY" > /dev/null || rc=$?
  [ "$rc" = "$3" ] && _ok "합성 입력 — $1(rc ${rc})" \
    || _bad "합성 입력 — $1: rc ${rc} ≠ $3"
}
# 틀은 한 자리에 두고 **바뀌는 자리만 인자로** 받는다 — 호출마다 YAML 리터럴을 되풀이하면 셸 중복
# 래칫의 창에 걸리고, 틀이 갈리는 날 어느 호출이 무엇을 재는지도 흐려진다.
_pf_value_case() { # <이름> <값 자리 텍스트> <기대 rc>
  _pf_case "$1" "services:
  app:
    environment:
      ${PF_KEY}: $2
" "$3"
}
_pf_dup_case() { # <이름> <둘째 항목의 값 자리> <기대 rc> — 같은 키를 두 번 두고 둘째만 바꾼다
  _pf_case "$1" "services:
  app:
    environment:
      ${PF_KEY}: \"true\"
      ${PF_KEY}: $2
" "$3"
}
# **거절 꼴마다 다른 술어가 선다**(cr r2 MEDIUM). 앞 판의 호출 넷은 「같은 키가 둘」 축만 재서, 태그·
# 별칭·불리언 축에는 **매 run 에 서는 단언이 하나도 없었다** — 그 축을 확인한 것은 일회 변이표였고
# 그것은 세션과 함께 죽는다. 아래 넷은 술어를 **하나씩** 가른다: 따옴표 없는 불리언은 **노드 태그**
# 검사가, `!!str` 은 **이벤트 층** 태그 검사가(노드 태그만 보면 `!!str` 은 암묵 해석과 구별되지 않아
# 조용하다), 값 자리의 별칭은 **공유 계수**가 잡는다. `!reset null` 은 두 태그 축 어느 쪽에서도 선다.
_pf_value_case '받는 꼴(따옴표 친 문자열 스칼라) — 양성 대조' '"true"' 0
_pf_value_case '태그 — !reset null' '!reset null' 7
_pf_value_case '태그 — !!str(이벤트 층 축)' '!!str "true"' 7
_pf_value_case '따옴표 없는 불리언(노드 태그 축)' 'true' 7
_pf_case '값 자리의 스칼라 별칭(공유 계수 축)' "x-pf: &pf \"true\"
services:
  app:
    environment:
      ${PF_KEY}: *pf
" 7
_pf_dup_case 'app 환경에 같은 키가 둘 — 뒤가 값을 내려놓는다' '!reset null' 7
_pf_dup_case 'app 환경에 같은 키가 둘 — 둘 다 받는 꼴' '"true"' 7
_pf_case '경로 걸음에 같은 키가 둘(services)' "services:
  app:
    environment:
      ${PF_KEY}: \"true\"
services:
  app:
    environment:
      ${PF_KEY}: \"true\"
" 5
unset PF_ENV PF_VARIANT PF_KEY PF_PROD_COMPOSE PF_OVERLAY_COMPOSE pf_rc
unset -f _pubfresh_value _pubfresh_variant _predicate_pubfresh _pf_compose_literal _pf_case _pf_value_case _pf_dup_case

echo "== L-1 술어 — 반입 트리 ↔ manifest git_sha"
MAN="$T/state/releases/${REL}.manifest"
MAN_ARG="$MAN"
_predicate_git() { # <HEAD> <dirty> [추가 export…] — manifest 는 $MAN_ARG
  RUN_RC=0
  : > "$SHIM_LOG"
  ( export SHIM_GIT_HEAD="$1" SHIM_GIT_DIRTY="$2"
    shift 2
    [ "$#" -eq 0 ] || export "$@"
    _prod_git_sha_match "$MAN_ARG" || { printf '%s\n' "$_PROD_GIT_SHA_ERR" >&2; exit 1; }
  ) > "$T/out" 2> "$T/err" || RUN_RC=$?
}
_predicate_git "$REL_SHA" ""
_expect_rc 0 "양성 — HEAD == git_sha · 추적 파일 깨끗이면 통과"
_predicate_git "$OTHER_SHA" ""
_expect_rc 1 "음성 — 다른 커밋의 트리는 거절"
_expect_text "checkout ${REL_SHA}" "음성 — 문면이 필요한 checkout 커밋을 보인다"
_predicate_git "$REL_SHA" " M tools/prod-env.sh"
_expect_rc 1 "음성 — 추적 파일이 더러우면 거절(커밋 등식만으로는 트리가 같지 않다)"
_expect_text '커밋되지 않은 변경이 1개' "음성 — 더티 계수를 문면에 보인다"
MAN_ARG="$T/nogitsha.manifest"
printf 'release=x\n' > "$MAN_ARG"
_predicate_git "$REL_SHA" ""
_expect_rc 1 "음성 — manifest 에 git_sha 가 없으면 거절(없음을 통과로 읽지 않는다)"
MAN_ARG="$MAN"
_predicate_git "" ""
_expect_rc 1 "음성 — HEAD 를 읽지 못하면 거절(git 부재를 통과로 읽지 않는다)"
# **GIT_* 축** — 소스 **뒤에** 들어온 값도 술어를 이기지 못해야 한다. 가짜 git 이 그 환경을 보면
# exit 99 로 거절하므로, 통과(exit 0)가 곧 「술어가 비웠다」의 실측이다.
_predicate_git "$REL_SHA" "" GIT_DIR="$T/elsewhere.git" GIT_WORK_TREE="$T" GIT_INDEX_FILE="$T/idx"
_expect_rc 0 "양성 — GIT_DIR·GIT_WORK_TREE·GIT_INDEX_FILE 이 있어도 트리 묶기가 산다"

echo "== L-2 술어 — 일회 컨테이너 잔존"
_predicate_oneoff() { # <ps fixture 내용> <ps rc>
  printf '%s' "$1" > "$T/ps"
  RUN_RC=0
  : > "$SHIM_LOG"
  ( export SHIM_PS_FILE="$T/ps" SHIM_PS_RC="$2"
    _prod_oneoff_residue "$PROJ" || { printf '%s\n' "$_PROD_ONEOFF_ERR" >&2; exit 1; }
  ) > "$T/out" 2> "$T/err" || RUN_RC=$?
}
_predicate_oneoff "" 0
_expect_rc 0 "양성 — 잔존이 없으면 통과"
_predicate_oneoff "${PROJ}|${PROJ}-app-1|False|running
" 0
_expect_rc 0 "양성 — 떠 있는 서비스 컨테이너는 잔존이 아니다"
_predicate_oneoff "${PROJ}|${PROJ}-operator-once|True|running
" 0
_expect_rc 1 "음성 — oneoff 라벨 축으로 잡는다(이름이 규칙 밖이어도)"
_expect_text "${PROJ}-operator-once" "음성 — 문면이 치울 이름을 보인다"
_predicate_oneoff "${PROJ}|${PROJ}-app-run-9f2c||running
" 0
_expect_rc 1 "음성 — 이름 축으로 잡는다(라벨이 비어도)"
# **멈춘 잔존** — 신호·KILL 로 남는 컨테이너는 Exited 다. 가짜 ps 는 `-a` 가 없으면 이 행을 숨긴다.
_predicate_oneoff "${PROJ}|${PROJ}-app-run-dead|True|exited
" 0
_expect_rc 1 "음성 — **멈춘** 일회 컨테이너도 센다(docker ps -a)"
_expect_text "${PROJ}-app-run-dead" "음성 — 멈춘 것의 이름을 보인다"
_predicate_oneoff "other-proj|other-proj-app-run-zzz|True|running
" 0
_expect_rc 0 "양성 — 남의 프로젝트 일회 컨테이너는 세지 않는다"
_predicate_oneoff "" 1
_expect_rc 1 "음성 — 조회가 실패하면 「잔존 0」으로 읽지 않는다"

echo "== 반입(prod-deploy.sh) — 트리 축이 preflight 에 서 있는가"
DEPLOY_ARGS=(--env-file "$T/env/prod.env" --state-dir "$T/state" --release "$REL" --project "$PROJ")
export SHIM_CONFIG_FILE=""   # 트리 축을 지나면 다음 단계(compose 해석)에서 멈춘다
SHIM_GIT_HEAD="$OTHER_SHA" _run ./tools/prod-deploy.sh "${DEPLOY_ARGS[@]}"
_expect_rc 1 "다른 커밋의 트리에서는 반입하지 않는다"
_expect_text '반입 트리가 이 release 를 만든 커밋이 아니다' "거절 사유가 트리 축이다"
_expect_no_log ' config ' "거절이 compose 해석 앞에서 끝난다"
SHIM_GIT_HEAD="$REL_SHA" SHIM_GIT_DIRTY=" M docker/compose.prod.yaml" _run ./tools/prod-deploy.sh "${DEPLOY_ARGS[@]}"
_expect_rc 1 "커밋은 같지만 더러운 트리에서는 반입하지 않는다"
SHIM_GIT_HEAD="$REL_SHA" _run ./tools/prod-deploy.sh "${DEPLOY_ARGS[@]}"
_expect_text '반입 트리: HEAD == manifest git_sha' "양성 — 같은 커밋·깨끗한 트리는 통과한다"
_expect_text '운영 compose 를 해석하지 못했다' "양성 — 통과 뒤 다음 preflight 단계에 닿는다"
# `GIT_*` 가 **소스 시점부터** 있는 경우 — `tools/prod-env.sh` 의 unset 루프가 그 자리다.
SHIM_GIT_HEAD="$REL_SHA" GIT_DIR="$T/elsewhere.git" GIT_WORK_TREE="$T" _run ./tools/prod-deploy.sh "${DEPLOY_ARGS[@]}"
_expect_text '반입 트리: HEAD == manifest git_sha' "양성 — 환경에 GIT_* 가 있어도 반입의 트리 축이 산다"

echo "== 막는 집합과 보고하는 집합(M16/16E 수정 r1) — 기록 축의 장애가 반입 수용을 막지 않는가"
# 이 절의 하중: 「기록 축만 붉을 때 `current`·`pending` 이 옮겨지는가」. 그 갈림은 `prod-env.sh` 의
# 술어 하나가 들고 반입·헬스가 **같은 함수**를 지나므로, 여기서 그 술어를 fixture 로 전수 재고
# 반입 쪽은 **계획 줄의 argv** 로 잰다(apply 경로는 실 compose·curl 을 요구해 이 하네스 밖이다).
_ps_json() { # <"서비스:상태:건강" …> → compose ps --format json 꼴
  local first=1 e svc state health
  printf '['
  for e in "$@"; do
    IFS=: read -r svc state health <<< "$e"
    [ "$first" = 1 ] || printf ','
    first=0
    printf '{"Service":"%s","State":"%s","Health":"%s"}' "$svc" "$state" "$health"
  done
  printf ']'
}
_verdict() { # <ps 항목…>
  RUN_RC=0
  : > "$T/out"; : > "$T/err"
  ( _prod_health_verdict "$(_ps_json "$@")" || { printf '%s' "$_PROD_HEALTH_ERRS" >&2; exit 1; }
    printf '%s' "$_PROD_HEALTH_REPORT" ) > "$T/out" 2> "$T/err" || RUN_RC=$?
}
ALL_UP=(app:running:healthy postgres:running:healthy proxy:running:healthy web:running:healthy ml-serving:running:healthy)
_verdict "${ALL_UP[@]}"
_expect_rc 0 "양성 — 다섯이 healthy 면 통과"
_expect_no_text '.' "양성 — 그때 보고 줄도 없다"
# **기록 축의 두 갈래 — 둘 다 막지 않는다.**
_verdict app:running:healthy postgres:running:healthy proxy:running:healthy web:running:healthy ml-serving:running:starting
_expect_rc 0 "기록 축이 (healthy) 가 아니어도 **막지 않는다**"
_expect_text '기록 축 ml-serving 가 \(healthy\) 가 아니다' "그 사실을 보고 줄로 말한다"
_verdict app:running:healthy postgres:running:healthy proxy:running:healthy web:running:healthy
_expect_rc 0 "기록 축이 아예 떠 있지 않아도 **막지 않는다**"
_expect_text '기록 축 ml-serving 가 떠 있지 않다' "그 사실을 보고 줄로 말한다"
# **사용자 경로는 이 PR 전과 같이 막는다** — 넷을 각각 센다(한 서비스만 재면 나머지 셋이 미측정이다).
for _svc in app postgres proxy web; do
  _verdict $(printf '%s:running:%s ' "$_svc" starting; for s in app postgres proxy web; do [ "$s" = "$_svc" ] || printf '%s:running:healthy ' "$s"; done; printf 'ml-serving:running:healthy')
  _expect_rc 1 "음성 — 사용자 경로 ${_svc} 가 (healthy) 가 아니면 막는다"
  _expect_text "사용자 경로 서비스 ${_svc} 가 \\(healthy\\) 가 아니다" "음성 — 문면이 그 서비스를 짚는다(${_svc})"
  _verdict $(for s in app postgres proxy web; do [ "$s" = "$_svc" ] || printf '%s:running:healthy ' "$s"; done; printf 'ml-serving:running:healthy')
  _expect_rc 1 "음성 — 사용자 경로 ${_svc} 가 떠 있지 않으면 막는다"
done
# **알 수 없는 서비스는 막는 축이다** — 기록 축의 장애가 아니라 구성 사고다.
_verdict "${ALL_UP[@]}" broker:running:healthy
_expect_rc 1 "음성 — 집합 밖 서비스가 떠 있으면 막는다"
_expect_text '알 수 없는 서비스가 떠 있다: broker' "음성 — 문면이 그 이름을 짚는다"
# **두 배열이 서로 겹치지 않고 ml-serving 의 자리가 바뀌지 않았는가** — 단일 출처의 등식.
_bs=" ${BIDVECTOR_PROD_BLOCKING_SERVICES[*]} "
_rs=" ${BIDVECTOR_PROD_REPORTING_SERVICES[*]} "
case "$_bs" in *" ml-serving "*) _bad "ml-serving 이 막는 집합에 있다" ;; *) _ok "ml-serving 은 막는 집합 밖이다" ;; esac
case "$_rs" in *" ml-serving "*) _ok "ml-serving 은 보고 집합 안이다" ;; *) _bad "ml-serving 이 보고 집합에 없다" ;; esac
[ "$_bs" = " app postgres proxy web " ] \
  && _ok "막는 집합이 이 PR 전의 집합 그대로다(app postgres proxy web)" \
  || _bad "막는 집합이 바뀌었다: [${_bs}]"

echo "== 반입의 계획 줄 — 기다리는 집합이 argv 로 갈려 있는가"
# dry-run 이 계획까지 가면 그 줄의 **argv** 를 읽을 수 있다. 그 자리에 닿으려면 fixture 가 공유
# `cfg.json` 보다 넓어야 한다(proxy publish · postgres 볼륨) — **공유 fixture 를 넓히지 않고** 이
# 검사 전용 사본을 만든다(다른 절의 판정이 이 확장에 기대지 않게).
jq '.services.proxy.ports = [{"host_ip":"127.0.0.1","published":"29443","target":29443}]
    | .services.app.environment.BIDVECTOR_PERSISTENCE_JDBCURL = "jdbc:postgresql://postgres:5432/x"
    | .services.postgres.volumes = [{"type":"volume","source":"pgdata"}]
    | .volumes = {"pgdata":{"name":"bidvector-v2-prod_pgdata"}}' "$T/cfg.json" > "$T/cfg-deploy.json" \
  || _die "반입 계획 fixture 를 만들지 못했다 — 판정 불가" 2
SHIM_CONFIG_FILE="$T/cfg-deploy.json" SHIM_GIT_HEAD="$REL_SHA" \
  _run ./tools/prod-deploy.sh "${DEPLOY_ARGS[@]}" --accept-missing-data
_expect_text 'up -d --wait --wait-timeout [0-9]+ app postgres proxy web' "막는 집합이 기다리는 호출의 argv 다"
_expect_text 'up -d ml-serving +#' "기록 축은 기다리지 않는 별도 줄이다"
_expect_no_text 'up -d --wait --wait-timeout [0-9]+$' "기다리는 호출이 서비스 목록 없이 불리지 않는다(앞 판의 꼴)"
export SHIM_CONFIG_FILE=""

echo "== 되돌림(prod-rollback.sh) — 되돌릴 release 의 트리를 요구하는가"
ROLLBACK_ARGS=(--env-file "$T/env/prod.env" --state-dir "$T/state" --project "$PROJ")
SHIM_GIT_HEAD="$REL_SHA" _run ./tools/prod-rollback.sh "${ROLLBACK_ARGS[@]}"
_expect_rc 2 "새 release 의 트리에서는 되돌리지 않는다"
_expect_text "checkout ${PREV_SHA}" "문면이 되돌릴 release 의 커밋을 보인다(스크립트가 checkout 하지 않는다)"
_expect_text "되돌릴 release 는 ${PREV}" "문면이 되돌릴 release 를 보인다"
_expect_no_text '== preflight' "거절이 반입 호출 앞에서 끝난다"
SHIM_GIT_HEAD="$PREV_SHA" _run ./tools/prod-rollback.sh "${ROLLBACK_ARGS[@]}"
_expect_text "되돌릴 트리: HEAD == ${PREV} 의 git_sha" "양성 — 그 release 의 트리면 통과한다"
_expect_text "== preflight — release ${PREV}" "양성 — 반입으로 넘어가고 그쪽 트리 축도 통과한다"

echo "== 주기 러너(prod-notification-sweep.sh) — 트리·프로젝트·잔존·이름·trap"
SWEEP_ARGS=(--env-file "$T/env/prod.env" --state-dir "$T/state" --project "$PROJ")
export SHIM_CONFIG_FILE="$T/cfg.json" SHIM_GIT_HEAD="$REL_SHA" SHIM_GIT_DIRTY=""
SHIM_GIT_HEAD="$OTHER_SHA" _run ./tools/prod-notification-sweep.sh "${SWEEP_ARGS[@]}"
_expect_rc 3 "다른 커밋의 트리에서는 훑지 않는다"
_expect_no_log ' run ' "거절이 일회 컨테이너 앞에서 끝난다"
# 해석된 프로젝트 ≠ 잠금을 잡은 프로젝트 — 잠금과 잔존·일회 이름이 다른 자리를 보게 된다.
SHIM_CONFIG_FILE="$T/cfg-othername.json" _run ./tools/prod-notification-sweep.sh "${SWEEP_ARGS[@]}"
_expect_rc 3 "해석된 프로젝트 이름이 잠금과 다르면 훑지 않는다"
_expect_no_log 'docker ps' "그 거절이 잔존 조회 앞에서 끝난다"
printf '%s|%s-app-run-abc|True|exited\nother-proj|other-proj-app-run-zzz|True|running\n' "$PROJ" "$PROJ" > "$T/ps-residue"
SHIM_PS_FILE="$T/ps-residue" _run ./tools/prod-notification-sweep.sh "${SWEEP_ARGS[@]}"
_expect_rc 3 "지난 run 의 (멈춘) 일회 컨테이너가 남아 있으면 훑지 않는다"
_expect_text "${PROJ}-app-run-abc" "거절 문면이 남은 이름을 보인다"
_expect_no_log ' run ' "거절이 일회 컨테이너 앞에서 끝난다(잔존 축)"
printf '%s|%s-app-1|False|running\nother-proj|other-proj-app-run-zzz|True|running\n' "$PROJ" "$PROJ" > "$T/ps-clean"
export SHIM_PS_FILE="$T/ps-clean"
# 이름 공간은 **전역**이다 — 같은 이름이 이 프로젝트 밖에 있으면 `run` 의 rc 가 러너의 「1 예외」와 섞인다.
SHIM_PS_NAME_HIT="deadbeefcafe" _run ./tools/prod-notification-sweep.sh "${SWEEP_ARGS[@]}"
_expect_rc 3 "일회 컨테이너 이름이 전역에서 이미 쓰이면 훑지 않는다"
_expect_no_log ' run ' "그 거절이 compose run 앞에서 끝난다"
# **멈춘** 동명 컨테이너도 이름을 쥔다 — 그래서 충돌 조회는 `-aq` 여야 한다(v r2 F-3).
SHIM_PS_NAME_HIT="deadbeefcafe" SHIM_PS_NAME_STATE=exited _run ./tools/prod-notification-sweep.sh "${SWEEP_ARGS[@]}"
_expect_rc 3 "**멈춘** 동명 컨테이너가 있어도 훑지 않는다(docker ps -aq)"
_expect_no_log ' run ' "그 거절도 compose run 앞에서 끝난다"
_run ./tools/prod-notification-sweep.sh "${SWEEP_ARGS[@]}"
_expect_rc 0 "양성 — 잔존 0 · 같은 커밋 · 같은 프로젝트면 훑는다"
_expect_log "run .*--rm .*--pull never .*--name ${PROJ}-app-run-sweep" "일회 컨테이너 이름을 고정해 띄운다"
# M15/15Q cr H-1 — **값 없는 플래그**는 전제 실패(3)다. 앞 판은 `shift 2` 가 `set -e` 아래에서 스크립트를
# **1 로, 아무 말 없이** 죽였고 그 `1` 은 러너의 「예외」와 같은 값이라 경보가 틀린 이야기를 했다.
# 도달 경로는 runbook 의 `ExecStart=` 자신이다(자리표시자를 바꾸지 않고 **지운** 운영자).
_run ./tools/prod-notification-sweep.sh --env-file
_expect_rc 3 "훑기 — 값 없는 플래그는 전제 실패(3)다 — 러너의 1 과 섞이지 않는다"
_expect_text '값이 없다' "훑기 — 그 거절이 문면을 남긴다(앞 판은 조용히 죽었다)"

# M15/15M(cr H-1) — **미룸은 4, 전제 실패는 3.** 둘이 같은 코드면 §9.5 의 실패 경보가 반입·되돌림·손
# 실행 때마다 진짜 사건과 같은 문면으로 울린다. 위 양성 대조(`_expect_rc 0`)가 **잠금이 비어 있을 때**
# 를 이미 쟀으므로, 아래 둘은 「잡혀 있을 때만 4」를 가른다. 위의 `_expect_rc 3` 들이 음성 대조다 —
# 전제 실패는 여전히 3 이다.
_hold_lock() { # <잠금 파일> — 이 검사 셸이 쥐고, 호출자가 `_release_lock` 으로 놓는다
  exec {HOLD_FD}>>"$1" || _die "경합 대조의 잠금 파일을 열지 못했다: $1 — 판정 불가" 2
  flock -n "$HOLD_FD" || _die "경합 대조의 잠금을 잡지 못했다: $1(남이 쥐고 있다) — 판정 불가" 2
}
_release_lock() { eval "exec ${HOLD_FD}>&-" 2>/dev/null || true; }

_hold_lock "${BIDVECTOR_PROD_LOCK_DIR}/prod.${PROJ}.lock"
_run ./tools/prod-notification-sweep.sh "${SWEEP_ARGS[@]}"
_expect_rc 4 "프로젝트 잠금이 잡혀 있으면 **미룬다**(4) — 전제 실패(3)가 아니다"
_expect_no_log ' run ' "미룸이 일회 컨테이너 앞에서 끝난다"
_release_lock

_hold_lock "$T/state/.lock"
_run ./tools/prod-notification-sweep.sh "${SWEEP_ARGS[@]}"
_expect_rc 4 "상태 디렉터리 잠금이 잡혀 있어도 **미룬다**(4)"
_expect_no_log ' run ' "그 미룸도 일회 컨테이너 앞에서 끝난다"
_release_lock
# 공유 잠금 **파일은 지우지 않는다**(cr N-5) — 놓은 직후 남이 잡으면 그 inode 를 지워 상호배제가
# 깨지는 좁은 창이 있다. `_prod_project_lock` 이 보는 것은 **디렉터리**의 소유자·권한이므로 검사
# 전용 이름의 파일이 남아도 무해하다(끝의 `_cleanup` 이 정리한다).

# **음성 대조 — 「경합일 때만 4」의 반대쪽**(cr N-1 · v F1). 양성만 재면
# `_PROD_LOCK_BUSY=1` 을 함수 진입부에 놓는 변이가 통째로 초록이다(실측: 라운드 1 에서 65/65).
# 위의 `_expect_rc 3` 들은 잠금 경로에 들어가지도 않으므로 그 축을 가르지 못한다.
#
# ⓐ **잠금 파일을 열지 못한다** — 상태 디렉터리는 이 검사가 소유하므로 안전하게 쓰기를 막는다.
# 기존 `.lock` 이 있으면 append 가 열리므로 **먼저 지우고** 디렉터리를 r-x 로 바꾼다(그래야 생성이
# 막힌다). 읽기는 열려 있어 `current`·manifest 는 그대로 읽힌다.
rm -f "$T/state/.lock"
chmod 500 "$T/state"
_run ./tools/prod-notification-sweep.sh "${SWEEP_ARGS[@]}"
_expect_rc 3 "잠금 **파일을 열지 못하면** 전제 실패(3)다 — 미룸(4)이 아니다"
chmod 700 "$T/state"

# ⓑ **경합이 아닌 `flock` 실패** — 0 이 아닌 종료를 전부 경합으로 보면 `SuccessExitStatus=4` 가
# 그 실패를 영구히 삼킨다. 가짜 flock 으로 **다섯 꼴**을 민다. 둘(65·127)만 재던 앞 판은
# 「65·127 이 아니면 busy」 같은 **열거형 회귀**가 초록이었다(v R2-3 실측) — 그래서 옛 기본 경합 코드
# `1`, 사용법·`-E` 미지원의 `64`, 그리고 **앞 판이 경합 코드로 쓰던 `70`** 을 더한다. 마지막 하나가
# 중요하다: 코드를 sysexits 밖으로 옮긴 뒤에도 옛 값이 busy 로 서면 그 이사가 헛되다.
#
# **`137`(=128+9, 신호로 죽음)은 위쪽을 닫는다**(v R3-3). 대조 값이 전부 `≤127` 이면 「`rc ≥ 128` 이면
# busy」 같은 회귀가 초록이다 — 경합 코드(200)가 그 범위 안이라 공허한 대조가 아니다.
for frc in 1 64 65 70 127 137; do
  SHIM_FLOCK_RC="$frc" _run ./tools/prod-notification-sweep.sh "${SWEEP_ARGS[@]}"
  _expect_rc 3 "flock 종료 ${frc} 는 전제 실패(3) — 경합으로 접지 않는다"
done

# ⓒ **`_prod_project_lock` 의 이른 return 갈래** — 잠금 **자리**의 소유자·권한이 어긋난 경우다. 그 갈래는
# `_prod_lock` 을 부르기도 전에 돌아서므로 위 ⓐ·ⓑ 로는 가를 수 없다. 실측: `_PROD_LOCK_BUSY=1` 을
# 그 함수 진입부에 놓는 변이가 ⓐ·ⓑ 를 포함한 68 건을 **그대로 초록**으로 통과한다.
#
# 운영 자리(`/run/lock/bidvector-v2`)는 **건드리지 않는다**(이 파일의 머리말 — 모드를 잠깐 바꾸는 것도
# 같은 자리를 쓰는 반입·되돌림과 겹친다). 대신 **술어를 직접 몰아** 버릴 자리에서 잰다: 호출 경로의
# 종료 코드 매핑(`_deferred_or_precondition`)은 ⓐ·ⓑ 와 위 경합 둘이 이미 잠갔으므로, 여기서 닫을 것은
# 「이 갈래에서 busy 가 서지 않는다」 하나다.
_probe_lock_dir() { # <자리> → 0 획득 · 8 거절인데 busy 가 섰다 · 9 거절이고 busy 가 아니다
  (
    BIDVECTOR_PROD_LOCK_DIR="$1"
    _prod_project_lock "${PROJ}-probe2" >/dev/null 2>&1 && exit 0
    [ -n "${_PROD_LOCK_BUSY:-}" ] && exit 8
    exit 9
  )
}
mkdir -p "$T/lockdir-ok" "$T/lockdir-gw"
chmod 755 "$T/lockdir-ok"
chmod 775 "$T/lockdir-gw"   # group 쓰기 — 잠금 파일을 지워 우회할 수 있는 자리다
RUN_RC=0; _probe_lock_dir "$T/lockdir-ok" || RUN_RC=$?
_expect_rc 0 "양성 — 소유·권한이 맞는 자리에서는 잠금을 잡는다(술어가 전부 거절하지 않는다)"
RUN_RC=0; _probe_lock_dir "$T/lockdir-gw" || RUN_RC=$?
_expect_rc 9 "잠금 **자리**의 group 쓰기가 열려 있으면 거절하고 **미룸이 아니다**(busy 가 서지 않는다)"

# 신호 경로 — trap 이 **자기 일회 컨테이너만** 치운다.
# 스크립트·인자·일회 이름은 전역으로 받는다(M15/15Q 에서 러너 셋이 같은 갈래를 쓴다 — 배열을 인자로
# 넘기지 않고 호출 전에 세운다). 호출 직전에 셋을 세운다(cr L-5: 정의 앞에도 두면 뒤의 같은 대입에
# 곧바로 덮여, 함수가 정의 시점에 묶는 것처럼 읽힌다).
_signal_case() { # <신호> <기대 종료 코드>
  local sig="$1" want="$2" pid pg i n oneoff="${PROJ}-app-run-${SIG_ONEOFF_SUFFIX}"
  : > "$SHIM_LOG"
  rm -f "$T/marker"
  RUN_RC=0
  SHIM_RUN_MARKER="$T/marker" SHIM_RUN_SLEEP=20 \
    setsid "$SIG_SCRIPT" "${SIG_ARGS[@]}" > "$T/out" 2> "$T/err" &
  pid=$!
  for i in $(seq 1 200); do [ -e "$T/marker" ] && break; sleep 0.1; done
  [ -e "$T/marker" ] || { kill -9 "$pid" 2>/dev/null || true; _die "가짜 일회 컨테이너가 시작되지 않았다 — 판정 불가" 2; }
  # **`$!` 를 그룹 번호로 쓰지 않는다** — `setsid` 가 fork 하면 그 번호는 남의 그룹일 수 있다(공유 호스트).
  pg="$(ps -o pgid= -p "$pid" 2>/dev/null | tr -d ' ')"
  [ -n "$pg" ] || { kill -9 "$pid" 2>/dev/null || true; _die "프로세스 그룹을 읽지 못했다 — 판정 불가" 2; }
  kill -s "$sig" -"$pg" 2>/dev/null || kill -s "$sig" "$pid"
  # `wait` 의 stderr 를 버린다 — 신호로 죽은 배경 작업의 셸 알림(`… Hangup …`)이 검사 출력에 섞이면
  # CI 로그에서 그것이 결함처럼 보인다. 판정은 아래 `RUN_RC` 와 단언이 한다.
  wait "$pid" 2>/dev/null || RUN_RC=$?
  _expect_rc "$want" "${SIG_ONEOFF_SUFFIX} ${sig} 으로 끝나면 그 신호로 죽는다(128+n — 종료 코드를 꾸미지 않는다)"
  _expect_text "일회 컨테이너 ${oneoff} 를 치웠다" "${SIG_ONEOFF_SUFFIX} ${sig} — trap 이 치운 것을 문면에 보인다"
  _expect_log "docker rm -f ${oneoff}\$" "${SIG_ONEOFF_SUFFIX} ${sig} — trap 이 자기 컨테이너 이름 하나만 지운다"
  _expect_no_log 'rm .*other-proj' "${SIG_ONEOFF_SUFFIX} ${sig} — trap 이 남의 컨테이너를 지우지 않는다"
  _expect_no_log 'rm .*(--filter|\*)' "${SIG_ONEOFF_SUFFIX} ${sig} — trap 이 접두·필터로 지우지 않는다"
  n="$(grep -cE '^docker rm ' "$SHIM_LOG" || true)"
  if [ "$n" = 1 ]; then _ok "${SIG_ONEOFF_SUFFIX} ${sig} — 삭제 호출이 하나다 (${n})"; else _bad "${SIG_ONEOFF_SUFFIX} ${sig} — 삭제 호출이 ${n} 개다"; fi
}
SIG_SCRIPT=./tools/prod-notification-sweep.sh
SIG_ONEOFF_SUFFIX=sweep
SIG_ARGS=("${SWEEP_ARGS[@]}")
_signal_case TERM 143
_signal_case HUP 129

echo "== 평가 커밋 러너(prod-evaluation-commit.sh) — 훑기와 같은 전제 + run 당 여력 인자"
# M15/15Q. 훑기가 받는 단언을 **같은 모양으로** 받는다 — 트리 축 · 프로젝트 이름 · 잔존 · 이름 충돌 ·
# 미룸(4) ↔ 전제 실패(3) · 금지 JVM 옵션. 더해지는 축은 **여력 인자**(기본값을 지어내지 않는다)와
# **run 당 계정 상한에 플래그를 열지 않는다**(M15/15B·15H 의 회전 계약).
EVAL_ARGS=(--env-file "$T/env/prod.env" --state-dir "$T/state" --current-active-bids 7 --project "$PROJ")
SHIM_GIT_HEAD="$OTHER_SHA" _run ./tools/prod-evaluation-commit.sh "${EVAL_ARGS[@]}"
_expect_rc 3 "평가 — 다른 커밋의 트리에서는 돌지 않는다"
_expect_no_log ' run ' "평가 — 그 거절이 일회 컨테이너 앞에서 끝난다"
SHIM_CONFIG_FILE="$T/cfg-othername.json" _run ./tools/prod-evaluation-commit.sh "${EVAL_ARGS[@]}"
_expect_rc 3 "평가 — 해석된 프로젝트 이름이 잠금과 다르면 돌지 않는다"
_expect_no_log 'docker ps' "평가 — 그 거절이 잔존 조회 앞에서 끝난다"
SHIM_PS_FILE="$T/ps-residue" _run ./tools/prod-evaluation-commit.sh "${EVAL_ARGS[@]}"
_expect_rc 3 "평가 — 지난 run 의 (멈춘) 일회 컨테이너가 남아 있으면 돌지 않는다"
_expect_text "${PROJ}-app-run-abc" "평가 — 거절 문면이 남은 이름을 보인다"
SHIM_PS_NAME_HIT="deadbeefcafe" _run ./tools/prod-evaluation-commit.sh "${EVAL_ARGS[@]}"
_expect_rc 3 "평가 — 일회 컨테이너 이름이 전역에서 이미 쓰이면 돌지 않는다"
_expect_no_log ' run ' "평가 — 그 거절이 compose run 앞에서 끝난다"
# cr L-2 — **멈춘** 동명 컨테이너도 이름을 쥔다. 훑기·relay 에만 있던 갈래를 여기도 둔다
# (이 slice 의 주장이 「훑기와 **같은 모양**」이라 그 집합에서 하나가 비면 안 된다).
SHIM_PS_NAME_HIT="deadbeefcafe" SHIM_PS_NAME_STATE=exited _run ./tools/prod-evaluation-commit.sh "${EVAL_ARGS[@]}"
_expect_rc 3 "평가 — **멈춘** 동명 컨테이너가 있어도 돌지 않는다(docker ps -aq)"
_expect_no_log ' run ' "평가 — 그 거절도 compose run 앞에서 끝난다"
# cr H-1 — 값 없는 플래그는 전제 실패(3)다(러너의 「계정 전수를 못 읽었다」와 같은 1 이 되지 않는다).
_run ./tools/prod-evaluation-commit.sh --current-active-bids
_expect_rc 3 "평가 — 값 없는 플래그는 전제 실패(3)다"
_expect_text '값이 없다' "평가 — 그 거절이 문면을 남긴다"
_run ./tools/prod-evaluation-commit.sh --env-file "$T/env/prod.env" --state-dir "$T/state" --project "$PROJ"
_expect_rc 3 "평가 — --current-active-bids 가 없으면 돌지 않는다(여력을 0 으로 지어내지 않는다)"
_expect_no_log ' run ' "평가 — 그 거절이 compose run 앞에서 끝난다(여력 축)"
_run ./tools/prod-evaluation-commit.sh --env-file "$T/env/prod.env" --state-dir "$T/state" --current-active-bids -1 --project "$PROJ"
_expect_rc 3 "평가 — --current-active-bids 가 0 이상의 정수가 아니면 돌지 않는다"
JAVA_TOOL_OPTIONS='-Djdk.httpclient.HttpClient.log=all' _run ./tools/prod-evaluation-commit.sh "${EVAL_ARGS[@]}"
_expect_rc 3 "평가 — JAVA_TOOL_OPTIONS 에 JDK HttpClient 내부 로그 속성이 있으면 돌지 않는다"
_expect_text 'jdk\.httpclient\.HttpClient\.log' "평가 — 문면이 지워야 할 속성 이름을 보인다"
_expect_no_log ' run ' "평가 — 그 거절이 compose run 앞에서 끝난다(JVM 옵션 축)"
_run ./tools/prod-evaluation-commit.sh "${EVAL_ARGS[@]}"
_expect_rc 0 "평가 — 양성: 잔존 0 · 같은 커밋 · 같은 프로젝트면 돈다"
_expect_log "run .*--rm .*--pull never .*--name ${PROJ}-app-run-evaluation" "평가 — 자기 일회 컨테이너 이름을 고정해 띄운다"
_expect_log "--env-file $T/env/prod.env" "평가 — 운영 env 파일이 compose 에 간다"
_expect_log "--bidvector.evaluation.mode=once" "평가 — 러너 스위치를 준다"
_expect_log "--bidvector.evaluation.commit.current-active-bids=7" "평가 — 여력 값을 그대로 넘긴다"
_expect_log "-e SPRING_MAIN_WEB_APPLICATION_TYPE=none" "평가 — 러너 run 은 HTTP 표면을 끈다"
_expect_no_log 'max-accounts-per-run|max-consecutive-account-failures' \
  "평가 — run 당 계정 상한·멈춤 줄에 플래그를 열지 않는다(출하 기본값 그대로 — M15/15B·15H 의 회전 계약)"

_hold_lock "${BIDVECTOR_PROD_LOCK_DIR}/prod.${PROJ}.lock"
_run ./tools/prod-evaluation-commit.sh "${EVAL_ARGS[@]}"
_expect_rc 4 "평가 — 프로젝트 잠금이 잡혀 있으면 **미룬다**(4) — 전제 실패(3)가 아니다"
_expect_no_log ' run ' "평가 — 그 미룸이 일회 컨테이너 앞에서 끝난다"
_release_lock
_hold_lock "$T/state/.lock"
_run ./tools/prod-evaluation-commit.sh "${EVAL_ARGS[@]}"
_expect_rc 4 "평가 — 상태 디렉터리 잠금이 잡혀 있어도 **미룬다**(4)"
_release_lock
rm -f "$T/state/.lock"
chmod 500 "$T/state"
_run ./tools/prod-evaluation-commit.sh "${EVAL_ARGS[@]}"
_expect_rc 3 "평가 — 잠금 **파일을 열지 못하면** 전제 실패(3)다"
chmod 700 "$T/state"
for frc in 1 64 65 70 127 137; do
  SHIM_FLOCK_RC="$frc" _run ./tools/prod-evaluation-commit.sh "${EVAL_ARGS[@]}"
  _expect_rc 3 "평가 — flock 종료 ${frc} 는 전제 실패(3) — 경합으로 접지 않는다"
done

echo "== relay 러너(prod-notification-relay.sh) — 훑기와 같은 전제 + 채널 env · 금지 JVM 옵션 · 코드 옮김"
RELAYENV="$T/env/relay.env"
_relay_env() { # [추가 줄…] — §13.2 의 필수 셋 + 인자. **값은 전부 자리값**이다(자격이 아니다).
  { printf 'BIDVECTOR_NOTIFICATION_TELEGRAM_BOT_CREDENTIAL=fixture\n'
    printf 'BIDVECTOR_NOTIFICATION_TELEGRAM_CHAT_ID=fixture\n'
    printf 'BIDVECTOR_NOTIFICATION_SITE_BASE_URL=https://example.invalid\n'
    [ "$#" -eq 0 ] || printf '%s\n' "$@"
  } > "$RELAYENV"
  chmod 600 "$RELAYENV"
}
_relay_env
RELAY_ARGS=(--env-file "$T/env/prod.env" --relay-env-file "$RELAYENV" --state-dir "$T/state" --owner op-fixture --project "$PROJ")
SHIM_GIT_HEAD="$OTHER_SHA" _run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 3 "relay — 다른 커밋의 트리에서는 보내지 않는다"
_expect_no_log ' run --rm' "relay — 그 거절이 일회 컨테이너 앞에서 끝난다"
SHIM_CONFIG_FILE="$T/cfg-othername.json" _run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 3 "relay — 해석된 프로젝트 이름이 잠금과 다르면 보내지 않는다"
_expect_no_log 'docker ps' "relay — 그 거절이 잔존 조회 앞에서 끝난다"
SHIM_PS_FILE="$T/ps-residue" _run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 3 "relay — 지난 run 의 (멈춘) 일회 컨테이너가 남아 있으면 보내지 않는다"
_expect_text "${PROJ}-app-run-abc" "relay — 거절 문면이 남은 이름을 보인다"
SHIM_PS_NAME_HIT="deadbeefcafe" _run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 3 "relay — 일회 컨테이너 이름이 전역에서 이미 쓰이면 보내지 않는다"
SHIM_PS_NAME_HIT="deadbeefcafe" SHIM_PS_NAME_STATE=exited _run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 3 "relay — **멈춘** 동명 컨테이너가 있어도 보내지 않는다(docker ps -aq)"

# ── 둘째 env 파일 축 — 이 러너가 훑기에 더하는 자리 ─────────────────────────────
_run ./tools/prod-notification-relay.sh --env-file "$T/env/prod.env" --state-dir "$T/state" --owner op-fixture --project "$PROJ"
_expect_rc 3 "relay — --relay-env-file 이 없으면 보내지 않는다"
_run ./tools/prod-notification-relay.sh --env-file "$T/env/prod.env" --relay-env-file "$RELAYENV" --state-dir "$T/state" --project "$PROJ"
_expect_rc 3 "relay — --owner 가 없으면 보내지 않는다(기본값 없는 키를 지어내지 않는다)"
# cr H-1 — 값 없는 플래그는 전제 실패(3)다(러너의 `FAILED`(1)와 같은 값이 되지 않는다).
_run ./tools/prod-notification-relay.sh --owner
_expect_rc 3 "relay — 값 없는 플래그는 전제 실패(3)다"
_expect_text '값이 없다' "relay — 그 거절이 문면을 남긴다(앞 판은 조용히 1 로 죽었다)"
_run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}" --environment development
_expect_rc 3 "relay — 운영 스택에서 받는 환경은 production·staging 둘뿐이다"
_run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}" --claim-limit 0
_expect_rc 3 "relay — claim-limit 0 은 거절한다(러너가 1 미만을 기동 실패로 본다)"
printf 'BIDVECTOR_NOTIFICATION_TELEGRAM_CHAT_ID=fixture\n' > "$RELAYENV"
_run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 3 "relay — 채널 env 에 필수 키가 없으면 보내지 않는다"
_expect_text 'bot-credential' "relay — 문면이 빠진 속성 이름을 보인다"
_expect_no_log ' run --rm' "relay — 그 거절이 compose run 앞에서 끝난다(필수 키 축)"
# **덮어쓰기 축** — `--env-from-file` 은 서비스가 선언한 env 를 **이긴다**(실측). §13.2 밖의 이름 하나가
# 반입 가드를 거치지 않고 compose 가 준 값을 바꾸는 자리라, 키 집합을 등식으로 닫는다.
_relay_env 'JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=50'
_run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 3 "relay — 채널 env 에 §13.2 밖의 키가 있으면 보내지 않는다(컨테이너 env 를 덮는 자리다)"
_expect_text 'JAVA_TOOL_OPTIONS' "relay — 문면이 지워야 할 키 이름을 보인다"
_expect_no_log ' run --rm' "relay — 그 거절이 compose run 앞에서 끝난다(키 집합 축)"
_relay_env 'BIDVECTOR_PERSISTENCE_JDBCURL=jdbc:postgresql://elsewhere/x'
_run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 3 "relay — DB 자격 통로 이름도 같은 등식이 막는다(열거가 아니라 집합이다)"
_relay_env 'BIDVECTOR_NOTIFICATION_TELEGRAM_ROUTE_KEY=-Djdk.internal.httpclient.debug=true'
_run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 3 "relay — 허용된 키의 **값**에 숨은 JDK HttpClient 로그 속성도 막는다"
_expect_text 'jdk\.internal\.httpclient\.debug' "relay — 문면이 그 속성 이름을 보인다"
_relay_env 'this line is not KEY=value'
_run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 3 "relay — 채널 env 에 'KEY=값' 도 주석도 아닌 줄이 있으면 보내지 않는다"
_expect_no_text 'this line is not' "relay — 그 문면이 줄 내용을 옮기지 않는다(이 파일은 자격을 담는다)"

# ── v H-1 — **소비자의 해석기가 보는 키**로 재는가 ──────────────────────────────
# compose 의 dotenv 해석기는 **따옴표로 닫힌 값 뒤의 둘째 대입을 새 변수로** 읽는다. 앞 판의 술어는
# 줄마다 첫 `KEY=` 만 sed 로 뽑아 아래 넷을 전부 통과시켰고, 컨테이너에는 DB 자격 통로·
# `SPRING_APPLICATION_JSON`·`JAVA_TOOL_OPTIONS` 가 들어갔다(verifier 실측). 지금은 키 집합을
# **compose 자신에게** 묻는다 — 이 가짜 docker 는 그 호출만 진짜로 넘긴다(위 shim 의 `config` 갈래).
# 그래서 아래 넷은 「우리 문법이 막는다」가 아니라 **「소비자가 보는 키가 허용 집합 밖이다」**를 잰다.
_relay_bypass() { # <이름> <덧붙일 줄>
  _relay_env "$2"
  _run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
  _expect_rc 3 "relay — 우회 ${1}: 따옴표 뒤 둘째 대입도 키 집합이 본다"
  _expect_no_log ' run --rm' "relay — 우회 ${1}: 그 거절이 compose run 앞에서 끝난다"
}
_relay_bypass '쌍따옴표+공백' 'BIDVECTOR_NOTIFICATION_TELEGRAM_ROUTEKEY="rk" BIDVECTOR_PERSISTENCE_JDBCURL=jdbc:evil'
_relay_bypass '홑따옴표' "BIDVECTOR_NOTIFICATION_TELEGRAM_ROUTEKEY='rk' BIDVECTOR_PERSISTENCE_JDBCURL=jdbc:evil"
_relay_bypass '공백 없음' 'BIDVECTOR_NOTIFICATION_TELEGRAM_ROUTEKEY="rk"SPRING_APPLICATION_JSON={}'
_relay_bypass 'JVM 통로' 'BIDVECTOR_NOTIFICATION_TELEGRAM_ROUTEKEY="rk" JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=9'
_expect_text 'JAVA_TOOL_OPTIONS' "relay — 우회 JVM 통로: 문면이 그 키 이름을 보인다"

# ── M15/15R(S-7) — 거절 문면의 「키 이름」은 **자격 파일의 바이트에서 만들어진다** ─────
# 위 등식이 보는 키는 compose 의 dotenv 해석기가 그 파일에서 만들어 낸 이름이고, 그 해석기는 따옴표로
# 닫힌 값 뒤의 둘째 대입을 **새 변수로** 읽는다(v H-1). 그래서 운영자의 편집 사고가 자격 조각을 키
# **이름**으로 만들 수 있고, 전수로 찍으면 그것이 journal 로 간다(지우기 어려운 자리다). 이름 꼴
# (`^[A-Z][A-Z0-9_]*$`)만 찍고 나머지는 **개수로만** 말한다 — 거절 자체는 그대로 `exit 3` 이다.
# 이름 꼴인 조각은 여전히 찍힌다(등재된 제한) — 이름을 전부 가리면 운영자가 무엇을 지울지 모른다.
_relay_env 'BIDVECTOR_NOTIFICATION_TELEGRAM_ROUTEKEY="rk" fixtureOddKey=x'
_run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 3 "relay — 이름 꼴이 아닌 stray 키도 거절한다(개수로 세어 말한다)"
_expect_no_text 'fixtureOddKey' "relay — 그 키 **문자열**은 어느 출력에도 없다(자격 조각이 이름이 되는 자리다)"
# 뒤 글자까지 묶는다(cr L-2) — `1` 까지만 보면 10·11·100 도 접두 일치로 통과해 「뽑은 수를 고정한다」가 깨진다.
_expect_text '이름 꼴이 아닌 키 1 개' "relay — 대신 개수를 말한다(0 이면 공허한 단언이 된다)"
_expect_no_log ' run --rm' "relay — 그 거절이 compose run 앞에서 끝난다(stray 꼴 축)"

# ── v L-1 — compose 가 파일을 **통째로 버리는** 입력 ────────────────────────────
# 그대로 두면 러너가 `RefusedMissingChannelConfig`(1)로 끝나 진단이 엉뚱한 곳을 가리킨다. 키가 0 인데
# 내용 줄이 있으면 **그 사실을 말하고** 멈춘다 — 「필수 키가 없다」와 고칠 자리가 다르다.
_relay_dropped() { # <이름> <덧붙일 줄>
  _relay_env "$2"
  _run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
  _expect_rc 3 "relay — 버려짐 ${1}: compose 가 파일을 통째로 버리면 보내지 않는다"
  _expect_text '통째로 버렸다' "relay — 버려짐 ${1}: 문면이 「필수 키가 없다」가 아니라 그 사실을 말한다"
}
_relay_dropped '안 닫힌 따옴표' 'BIDVECTOR_NOTIFICATION_TELEGRAM_ROUTEKEY="v'
_relay_dropped '값 뒤 !!' 'BIDVECTOR_NOTIFICATION_TELEGRAM_ROUTEKEY="v" !!x'
# `${VAR:?…}` 도 compose 가 파일을 버리게 하는 꼴이지만, 이제는 **그 앞의 좁히는 전제**(값에 `$` 를
# 쓰지 않는다, v L-3)가 먼저 끊는다 — 아래 「보간 축」 단언이 그 자리를 잰다. 같은 입력을 두 문면으로
# 기대하지 않는다.

# ── v L-2 — 검사한 파일과 **컨테이너가 받는 파일**이 같은가 ─────────────────────
# stub YAML 에 경로를 따옴표 없이 넣으면 경로의 ` #' 이 YAML 주석이 되어 `config` 가 **다른 파일**을
# 읽는다. 그러면 우회 줄을 담은 파일이 깨끗한 이웃으로 검사되고 `--env-from-file` 로는 그 파일이 간다.
RELAY_HASH_ENV="$T/env/relay.env #x"
{ printf 'BIDVECTOR_NOTIFICATION_TELEGRAM_BOT_CREDENTIAL=fixture\n'
  printf 'BIDVECTOR_NOTIFICATION_TELEGRAM_CHAT_ID=fixture\n'
  printf 'BIDVECTOR_NOTIFICATION_SITE_BASE_URL=https://example.invalid\n'
  printf 'BIDVECTOR_PERSISTENCE_JDBCURL=jdbc:evil\n'; } > "$RELAY_HASH_ENV"
chmod 600 "$RELAY_HASH_ENV"
_relay_env   # 이웃의 깨끗한 relay.env — 따옴표가 없으면 이쪽이 읽힌다
_run ./tools/prod-notification-relay.sh --env-file "$T/env/prod.env" --relay-env-file "$RELAY_HASH_ENV" --state-dir "$T/state" --owner op-fixture --project "$PROJ"
_expect_rc 3 "relay — 경로에 ' #' 이 있어도 **그 파일**을 검사한다(이웃의 깨끗한 파일이 아니라)"
_expect_text 'BIDVECTOR_PERSISTENCE_JDBCURL' "relay — 그 파일의 우회 키를 문면이 보인다"

# ── v M-1 — 경로의 `$` 는 compose 가 stub 의 **값**에서 보간한다 ────────────────
# JSON 인용은 YAML 파싱만 닫고 보간은 닫지 않는다. 그래서 `…/${NOPE:-relay.env}` 는 `config` 가
# **이웃**을 읽고 `--env-from-file` 은 **그 파일**을 읽게 만든다 — L-2 와 같은 계열의 다른 통로다.
RELAY_DOLLAR_ENV="$T/env/\${NOPE:-relay.env}"
{ printf 'BIDVECTOR_NOTIFICATION_TELEGRAM_BOT_CREDENTIAL=fixture\n'
  printf 'BIDVECTOR_NOTIFICATION_TELEGRAM_CHAT_ID=fixture\n'
  printf 'BIDVECTOR_NOTIFICATION_SITE_BASE_URL=https://example.invalid\n'
  printf 'BIDVECTOR_PERSISTENCE_JDBCURL=jdbc:evil\n'; } > "$RELAY_DOLLAR_ENV"
chmod 600 "$RELAY_DOLLAR_ENV"
_relay_env   # 이웃의 깨끗한 relay.env — 보간이 열려 있으면 이쪽이 읽힌다
_run ./tools/prod-notification-relay.sh --env-file "$T/env/prod.env" --relay-env-file "$RELAY_DOLLAR_ENV" --state-dir "$T/state" --owner op-fixture --project "$PROJ"
_expect_rc 3 "relay — 경로에 '\$' 가 있으면 보내지 않는다(검사한 파일과 받는 파일이 갈린다)"
_expect_text '경로에' "relay — 그 거절이 **경로** 축의 것이다(값 축이 아니라)"
_expect_no_log ' run --rm' "relay — 그 거절이 compose run 앞에서 끝난다(경로 보간 축)"

# ── v L-3 — 두 해석기의 `${VAR}` 조회 집합이 다르다 ─────────────────────────────
# `config` 는 래퍼 프로세스의 env 로, `run --env-from-file` 은 컨테이너에 주는 env 로 푼다. 그래서
# `…=${HOME:?x}` 는 `config` 를 통과하고 run 에서는 파일이 **통째로** 버려진다. 좁히는 전제로 닫는다.
_relay_env 'BIDVECTOR_NOTIFICATION_TELEGRAM_ROUTEKEY=${HOME:?x}'
_run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 3 "relay — 값의 \${VAR} 는 거절한다(두 통로가 서로 다른 env 로 푼다)"
_expect_text "'\\\$' 가 있다" "relay — 그 거절이 **보간 축**의 것이다(「통째로 버렸다」가 아니다)"
_expect_no_log ' run --rm' "relay — 그 거절이 compose run 앞에서 끝난다(보간 축)"
# **`env -i` 만으로는 닫히지 않는 한 칸** — `config` 에 남긴 유일한 이름이 `PATH` 라 `${PATH:?x}` 는
# 좁힌 env 에서도 **통과한다**(실측: rc 0 · 키 3). 그 한 칸을 닫는 것이 위의 좁히는 전제이고,
# 이 입력이 그 전제를 **단독으로** 잰다(앞의 `${HOME:?x}` 는 두 기제가 겹쳐 가르지 못한다).
_relay_env 'BIDVECTOR_NOTIFICATION_TELEGRAM_ROUTEKEY=${PATH:?x}'
_run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 3 "relay — \${PATH:?…} 도 거절한다(좁힌 env 가 못 보는 한 칸)"
_expect_no_log ' run --rm' "relay — 그 거절도 compose run 앞에서 끝난다"

# ── cr R-2 — 재는 경로와 넘기는 경로가 **같은가**(심볼릭 링크로 가른다) ──────────
# 둘 다 같은 문자열이면 이 축은 미측정이다. 링크를 주면 원문과 해석된 경로가 **다른 글자**가 된다.
_relay_env
ln -sfn "$RELAYENV" "$T/env/relay-link.env"
_run ./tools/prod-notification-relay.sh --env-file "$T/env/prod.env" --relay-env-file "$T/env/relay-link.env" --state-dir "$T/state" --owner op-fixture --project "$PROJ"
_expect_rc 0 "relay — 링크로 준 채널 env 도 돈다"
_expect_log "--env-from-file $(readlink -f "$RELAYENV")" "relay — 컨테이너에 **해석된** 경로를 넘긴다(재는 것과 같은 파일)"
_expect_no_log "--env-from-file $T/env/relay-link.env" "relay — 원문 경로를 그대로 넘기지 않는다"

# ── cr R-1 — 도구 어긋남은 compose 거절과 **다른 코드**로 돌아온다 ───────────────
# `mktemp` 축이 그 갈래를 단독으로 잰다(`jq` 는 위 문턱이 먼저 잡아 가르지 못한다).
_relay_env
TMPDIR="$T/no-such-tmpdir" _run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 3 "relay — 임시 자리를 만들지 못하면 멈춘다"
_expect_text '도구.*가 어긋났다' "relay — 그 문면이 **도구**를 가리킨다"
_expect_no_text '통째로 버렸다' "relay — 도구 어긋남을 「채널 env 가 깨졌다」로 읽지 않는다"

# ── cr N-2 — 해석 **도중에** 신호를 받아도 stub 임시 자리를 남기지 않는다 ────────
# `RETURN` trap 은 함수가 스스로 끝날 때만 돈다 — 신호에는 돌지 않는다. 그래서 신호 trap 을 해석
# 앞에 걸었고, 여기서 **그 창 안에서** TERM 을 보내 남는 것이 없음을 센다. 가짜 docker 가
# `SHIM_CONFIG_SLEEP` 으로 창을 연다(그 갈래는 진짜 compose 로 넘어가기 직전이다).
_relay_env
mkdir -p "$T/stubtmp"
rm -rf "${T:?}/stubtmp/"*
RUN_RC=0
: > "$SHIM_LOG"
TMPDIR="$T/stubtmp" SHIM_CONFIG_SLEEP=10 \
  setsid ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}" > "$T/out" 2> "$T/err" &
stub_pid=$!
for i in $(seq 1 200); do [ -n "$(ls -A "$T/stubtmp" 2>/dev/null)" ] && break; sleep 0.1; done
if [ -z "$(ls -A "$T/stubtmp" 2>/dev/null)" ]; then
  kill -9 "$stub_pid" 2>/dev/null || true
  _bad "stub 임시 자리가 만들어지지 않았다 — 신호 갈래를 잴 수 없다"
else
  _ok "stub 임시 자리가 해석 중에 실제로 있다(이 단언이 공허하지 않다)"
  stub_pg="$(ps -o pgid= -p "$stub_pid" 2>/dev/null | tr -d ' ')"
  kill -s TERM -"${stub_pg:-$stub_pid}" 2>/dev/null || kill -s TERM "$stub_pid" 2>/dev/null || true
  wait "$stub_pid" 2>/dev/null || RUN_RC=$?
  _expect_rc 143 "relay — 해석 중 TERM 이면 그 신호로 죽는다(128+15)"
  if [ -z "$(ls -A "$T/stubtmp" 2>/dev/null)" ]; then
    _ok "relay — 해석 중 TERM 이어도 stub 임시 자리를 남기지 않는다"
  else
    _bad "relay — 해석 중 TERM 이 stub 임시 자리를 남겼다: $(ls -A "$T/stubtmp" | tr '\n' ' ')"
  fi
fi
# **정상 경로도 치운다** — 신호 갈래만 재면 「끝까지 돈 run 이 자리를 쌓는다」가 열린 채다(실측:
# 이 단언이 없으면 호출 직후의 정리를 걷는 변이가 **초록**이다). 양성 run 뒤에 자리가 비어야 한다.
rm -rf "${T:?}/stubtmp/"*
TMPDIR="$T/stubtmp" _run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 0 "relay — 양성: 임시 자리를 따로 줘도 돈다"
if [ -z "$(ls -A "$T/stubtmp" 2>/dev/null)" ]; then
  _ok "relay — 끝까지 돈 run 도 stub 임시 자리를 남기지 않는다"
else
  _bad "relay — 끝까지 돈 run 이 stub 임시 자리를 남겼다: $(ls -A "$T/stubtmp" | tr '\n' ' ')"
fi
rm -rf "${T:?}/stubtmp"

# ── cr R-1 — 도구가 깨진 것을 「채널 env 가 깨졌다」로 읽지 않는다 ───────────────
mkdir -p "$T/badbin"
printf '#!/bin/sh\nexit 127\n' > "$T/badbin/jq"
chmod +x "$T/badbin/jq"
_relay_env
PATH="$T/badbin:$PATH" _run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 3 "relay — jq 가 깨지면 멈춘다"
# **제 문면을 잰다**(cr N-5) — 「jq 문턱」과 「해석 뒤 도구 어긋남」은 고칠 자리가 같아 보이지만
# 서는 자리가 다르다. 문턱이 먼저 잡는다는 것을 그 글자로 못박는다.
_expect_text '가장 단순한 JSON' "relay — 그 문면이 **jq 문턱**의 것이다(해석 뒤 갈래가 아니라)"
_expect_no_text '도구.*가 어긋났다' "relay — 문턱이 먼저 잡으므로 해석 뒤 문면이 나오지 않는다"
_expect_no_text '통째로 버렸다' "relay — 깨진 도구를 「채널 env 가 깨졌다」로 읽지 않는다"

# ── cr H-2 — 이 파일은 **부르는 사용자**가 읽는다. other 에 열리면 거절한다 ──────
_relay_env
chmod 644 "$RELAYENV"
_run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 3 "relay — 채널 env 가 other 에 열려 있으면 보내지 않는다(이 파일은 봇 자격을 담는다)"
_expect_no_log ' run --rm' "relay — 그 거절이 compose run 앞에서 끝난다(권한 축)"
_relay_env
JAVA_TOOL_OPTIONS='-Djdk.internal.httpclient.debug=' _run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 3 "relay — JAVA_TOOL_OPTIONS 의 로그 속성은 **빈 값이어도** 거절이다(존재만 본다)"
_expect_no_log ' run --rm' "relay — 그 거절이 compose run 앞에서 끝난다(JVM 옵션 축)"
SHIM_NO_ENV_FROM_FILE=1 _run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 3 "relay — compose 가 run --env-from-file 을 모르면 보내지 않는다(채널 env 가 컨테이너에 닿지 않는다)"
_expect_no_log ' run --rm' "relay — 그 거절이 compose run 앞에서 끝난다(플래그 지원 축)"
# cr L-6 — **빈 도움말은 따로 말한다.** 「플래그가 없다」와 「도움말을 못 받았다」는 고칠 자리가 다르다.
SHIM_EMPTY_RUN_HELP=1 _run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 3 "relay — run --help 이 빈 출력이어도 멈춘다"
_expect_text '아무것도 내지 않았다' "relay — 빈 출력은 「플래그를 모른다」와 **다른 문면**이다"

_run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 0 "relay — 양성: 잔존 0 · 같은 커밋 · 같은 프로젝트 · 채널 env 가 §13.2 면 보낸다"
_expect_log "run .*--rm .*--pull never .*--name ${PROJ}-app-run-relay" "relay — 자기 일회 컨테이너 이름을 고정해 띄운다"
_expect_log "--env-from-file $RELAYENV" "relay — 둘째 env 파일이 **일회 컨테이너까지** 간다(§13.3)"
_expect_log "--env-file $T/env/prod.env" "relay — 스택 env 파일은 그대로 compose 에 간다(파일이 둘이다)"
_expect_log "--bidvector.relay.mode=once" "relay — 러너 스위치를 준다"
_expect_log "--bidvector.relay.environment=production" "relay — 기본 환경은 production 이다"
_expect_log "--bidvector.relay.owner=op-fixture" "relay — owner 를 그대로 넘긴다"
_expect_log "--bidvector.relay.channel=telegram" "relay — 채널은 telegram 으로 고정이다"
_expect_log "--bidvector.relay.claim-limit=50" "relay — claim-limit 기본은 50 이다(§13.3)"
_expect_log "-e SPRING_MAIN_WEB_APPLICATION_TYPE=none" "relay — 러너 run 은 HTTP 표면을 끈다"
# cr L-3 — `_expect_no_log ' run --rm'` 은 훑기·평가의 `' run '` 보다 **느슨하다**(첫 플래그가 다른
# `run` 이 생기면 지나간다). 느슨해진 사유는 플래그 지원 질의(`run --help`) 하나뿐이므로 그 **수**를
# 세어 원래 세기를 되찾는다: 양성 run 에서 ` run ` 이 든 줄은 **정확히 둘**(질의 하나 + 진짜 run 하나).
relay_run_n="$(grep -cE '^docker .* run ' "$SHIM_LOG" || true)"
if [ "$relay_run_n" = 2 ]; then
  _ok "relay — 양성 run 에서 ' run ' 줄은 둘이다(도움말 질의 하나 + 일회 컨테이너 하나)"
else
  _bad "relay — ' run ' 줄이 ${relay_run_n} 개다(둘이어야 한다 — 거절 갈래의 ' run --rm' 단언이 그만큼 느슨해진다)"
fi
_run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}" --environment staging --claim-limit 1
_expect_rc 0 "relay — §13.4 의 단계 실행(staging · claim-limit 1)이 선다"
_expect_log "--bidvector.relay.environment=staging" "relay — staging 을 그대로 넘긴다"
_expect_log "--bidvector.relay.claim-limit=1" "relay — 첫 실발송의 상한 1 을 그대로 넘긴다"

# **러너의 다섯과 래퍼의 둘이 겹치지 않는가**(M15/15Q). 러너 3(`LEASE_BUSY` — 기다리면 풀린다)과
# 래퍼 3(전제 실패 — 고쳐야 한다), 러너 4(`ENV_SUPPRESSED` — 고쳐야 한다)와 래퍼 4(미룸 — 기다리면
# 풀린다)는 **뜻이 정확히 반대**다. 겹치면 §9.5 의 경보가 거꾸로 운다.
#
# **M15/15R(S-3) — 통과를 열거로 닫는다.** 앞 판의 `*) exit "$rc"` 는 **모르는 코드를 그대로 흘렸고**,
# 래퍼가 이미 쓰는 `5`·`6` 이 러너의 다음 코드 자리였다. 러너에 여섯째가 `5` 로 들어오는 날 창 셋이
# 한꺼번에 조용해진다 — `10-defer.conf` 가 그 값을 깨끗한 종료로 만들어 `OnFailure` 가 안 걸리고,
# 래퍼는 아무 줄도 남기지 않으며, §13.4 의 미룸 계수는 그 문면이 없어 0 이다. 이제 러너의 다섯만
# 이름으로 받고 **그 밖은 `7`**(`SuccessExitStatus=4 5` 밖 — 경보가 운다)로 낸다.
# **거동은 대표 구간으로, 가지의 꼴은 구조로 닫는다**(v G3). 0..255 전수 스윕을 재 보았더니 전건이
# **16.6 초 → 94.2 초**(+78 초 · 5.7 배)였다 — 매 PR 과 매 로컬 반복에 붙는 값이라 받지 않았다. 대신 둘로
# 나눈다: ⓐ 여기서 **대표 구간**(러너의 다섯 · 래퍼 자신의 셋 · `docker` CLI 실패 125·126·127 · 신호
# 128·137·143 · 상한 255)을 재고, ⓑ 아래 「가지 전수 == 인식 수」를 **빈 줄이 아닌 모든 줄**로 세어
# 어떤 꼴의 가지가 더해지거나 라벨 꼴이 바뀌어도 붉게 한다(그 둘이 스윕이 덮던 공간을 비용 없이 덮는다 —
# 라벨이 파싱되는 꼴은 집합 등식과 교집합 단언이 다시 받는다).
_relay_env
for _rc_pair in "0 0" "1 1" "2 2" "3 5" "4 6" "5 7" "6 7" "7 7" "9 7" \
                "125 7" "126 7" "127 7" "128 7" "137 7" "143 7" "255 7"; do
  _rc_in="${_rc_pair%% *}" _rc_want="${_rc_pair##* }"
  SHIM_RUN_RC="$_rc_in" _run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
  _expect_rc "$_rc_want" "relay — 러너 종료 ${_rc_in} → 래퍼 ${_rc_want}"
done
unset _rc_pair _rc_in _rc_want
SHIM_RUN_RC=3 _run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_text 'LEASE_BUSY' "relay — 그 줄이 옮긴 코드의 원래 이름을 보인다"
# M15/15R(D-15R-8 ③) — 임대는 **owner 별이 아니다**(`PostgresAdvisoryLockLease` 의 키는 소비자 종류
# 단위다). 「같은 owner 의 relay 가 쥐고 있다」로 적으면 운영자가 다른 owner 로 다시 쳐서 풀릴 것처럼
# 읽고, 실제로는 그 run 도 같은 자물쇠에서 선다.
_expect_no_text '같은 owner' "relay — LEASE_BUSY 문면이 임대를 owner 별이라고 말하지 않는다"
SHIM_RUN_RC=4 _run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_text 'ENV_SUPPRESSED' "relay — 그 줄이 옮긴 코드의 원래 이름을 보인다"
SHIM_RUN_RC=137 _run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_text '예상 밖의 종료 코드 137' "relay — 모르는 코드는 **원래 값을 문면에 담아** 7 로 난다"

# **등식 — 러너의 값 집합 == 래퍼 `case` 가 이름으로 받는 집합**(M15/15R, S-3). 위 거동 단언은 오늘의
# 사상을 잠그고, 이 등식은 **러너 쪽이 늘어나는 날**을 잡는다. 러너에 여섯째가 들어오면 그 값이
# 래퍼의 열거 밖이 되어 여기서 선다(운영에서는 그 run 이 `7` 로 끝나 경보가 운다 — 조용한 통과가 없다).
#
# **뽑은 수를 함께 고정한다**(이 slice 의 경계 문장): 열거의 꼴이 바뀌어(`LEASE_BUSY(value = 3)` 따위)
# 추출이 비면 「집합이 같다」가 공허하게 참이 되므로, **항목 수 == 해석된 값 수**를 먼저 센다.
# **M15/15U — 래퍼가 둘이 됐다**(relay · 수집). 술어를 사본으로 두지 않고 **라벨·열거 이름·두 경로를
# 인자로 받는 함수 하나**로 둔다(v2-지침서 §5 중복 금지와 같은 사유: 사본 둘은 한쪽만 고쳐지는 날이 온다).
# 단언 **수**는 래퍼마다 넷으로 그대로다 — relay 쪽 계수는 앞 판과 같다.
_exit_code_equation_check() { # <라벨> <enum 이름> <KT 경로> <래퍼 경로>
  local label="$1" enum="$2" kt="$3" sh="$4"
  local body rex_entry_n rex_args rex_vals rex_val_n rex_set _a _v
  local case_body case_branch_n case_known_n wrap_set wrap_n xlat_set xlat_clash
  # **자리를 못 읽으면 판정 불가로 선다**(cr M-2) — 열거가 옮겨졌는데 추출이 조용히 비면 아래 등식이
  # 공허하게 참이 된다. 이 파일의 관례대로 전제 실패는 `exit 2` 다.
  [ -r "$kt" ] || _die "${enum} 의 자리를 읽지 못했다: ${kt}(열거가 옮겨졌다 — 등식을 고친다) · 판정 불가" 2
  [ -r "$sh" ] || _die "${label} 래퍼를 읽지 못했다: ${sh} · 판정 불가" 2
  body="$(awk -v e="enum class ${enum}(" 'index($0, e) == 1 {inb = 1; next} inb && /^}/ {exit} inb {print}' "$kt")"
  # **항목 수와 값 추출은 서로 다른 술어로 센다**(v F3). 앞 판은 둘 다 **같은 정규식**이라 꼴이 다른 항목이
  # 분자·분모에서 **함께** 빠졌고, `NEW_CODE(5), // 주석` 한 줄이 등식을 공허하게 참으로 만들었다(실측).
  # 이제 분모는 「식별자로 시작해 여는 괄호가 오는 줄」이라는 **느슨한** 술어이고, 분자는 값을 실제로
  # 해석한 수다 — 꼴이 바뀌면 분모만 늘어 여기서 선다.
  rex_entry_n="$(printf '%s\n' "$body" | grep -cE '^[[:space:]]*[A-Z][A-Za-z0-9_]*\(' || true)"
  rex_args="$(printf '%s\n' "$body" | sed -nE 's/^    [A-Z][A-Z0-9_]*\((.+)\),$/\1/p' || true)"
  rex_vals=""
  while IFS= read -r _a; do
    [ -n "$_a" ] || continue
    case "$_a" in
      *[!0-9]*) _v="$(sed -nE "s/^private const val ${_a} = ([0-9]+)\$/\1/p" "$kt" | head -n1 || true)" ;;
      *) _v="$_a" ;;
    esac
    [ -n "$_v" ] || continue
    rex_vals="${rex_vals}${_v}"$'\n'
  done <<REXEOF
${rex_args}
REXEOF
  rex_val_n="$(printf '%s' "$rex_vals" | grep -c '' || true)"
  rex_set="$(printf '%s' "$rex_vals" | sort -u | tr '\n' ' ' || true)"
  # 래퍼 쪽도 같은 모양으로 **가지 수**(느슨)와 **인식한 가지 수**(엄격 — 숫자 라벨 또는 `*`)를 가른다.
  # 앞 판은 숫자 라벨만 추출해 `"8")`·`12[5-7])` 같은 가지가 추출 **밖**이라 조용히 통과했고, 라운드 1 의
  # 느슨한 쪽도 **꼴 열거**(`[^[:space:]()]+\)`)여서 공백 낀 대안(`125 | 126)`)과 여는 괄호 꼴(`(125)`)을
  # 놓쳤다(v G3 실측). 이제 느슨한 쪽은 **빈 줄이 아닌 줄 전부**다 — 가지가 어떤 꼴로 쓰이든, 본문이 여러
  # 줄로 늘어나든 분모가 늘어 선다(그 오탐은 기대를 함께 고치라는 뜻이고, 줄 집합 등식과 같은 래칫이다).
  case_body="$(awk '/^case "\$rc" in$/ {inb = 1; next} inb && /^esac$/ {exit} inb {print}' "$sh")"
  case_branch_n="$(printf '%s\n' "$case_body" | grep -cE '[^[:space:]]' || true)"
  case_known_n="$(printf '%s\n' "$case_body" | grep -cE '^  ([0-9|]+|\*)\)' || true)"
  wrap_set="$(printf '%s\n' "$case_body" | sed -nE 's/^  ([0-9|]+)\).*/\1/p' | tr '|' '\n' | grep -v '^$' | sort -u | tr '\n' ' ' || true)"
  wrap_n="$(printf '%s\n' "$case_body" | sed -nE 's/^  ([0-9|]+)\).*/\1/p' | tr '|' '\n' | grep -v '^$' | grep -c '' || true)"
  # **래퍼가 번역해서 내는 값**(가지 본문의 `exit <정수>` — 통과 갈래는 `exit "$rc"` 라 여기 안 든다).
  xlat_set="$(printf '%s\n' "$case_body" | grep -oE 'exit [0-9]+' | awk '{print $2}' | sort -u || true)"
  if [ "$rex_entry_n" -ge 1 ] && [ "$rex_entry_n" = "$rex_val_n" ]; then
    _ok "${enum} 의 항목 ${rex_entry_n} 개가 모두 값으로 해석된다(꼴이 바뀌면 분모만 늘어 선다)"
  else
    _bad "${enum} 항목 ${rex_entry_n} 개 중 ${rex_val_n} 개만 값으로 해석됐다 — 열거의 꼴이 바뀌었다(추출을 고친다)"
  fi
  if [ "$case_branch_n" -ge 1 ] && [ "$case_branch_n" = "$case_known_n" ]; then
    _ok "${label} — 래퍼 case 의 가지 ${case_branch_n} 개를 모두 인식했다(인식 못 하는 꼴의 가지가 없다)"
  else
    _bad "${label} — 래퍼 case 의 가지 ${case_branch_n} 개 중 ${case_known_n} 개만 인식했다 — 숫자도 '*' 도 아닌 라벨이 있다(그 가지는 아래 등식 밖이다)"
  fi
  if [ "$wrap_n" -ge 1 ] && [ "$wrap_n" = "$rex_val_n" ] && [ "$wrap_set" = "$rex_set" ]; then
    _ok "${label} — 러너의 종료 코드 집합 == 래퍼 case 가 이름으로 받는 집합 (${rex_set})"
  else
    _bad "${label} — 러너 {${rex_set}}(${rex_val_n}) ≠ 래퍼 case {${wrap_set}}(${wrap_n}) — 러너에 값을 더했으면 래퍼의 case 와 runbook 의 표를 함께 고친다"
  fi
  # **번역 값 ∩ 러너 값 = ∅**(cr M-3). 위 등식은 「집합이 같다」만 보므로, 러너에 `5` 가 생긴 날 래퍼에
  # `5) … exit 5` 를 더하면 **둘 다 초록**인데 그 순간 러너의 `5` 와 래퍼가 옮겨 내는 `5` 가 다시 한 수로
  # 만난다 — 이 축이 없앤 바로 그 꼴이다. 오늘 그것을 막는 것은 산문 한 줄뿐이었다.
  xlat_clash="$(printf '%s\n' "$xlat_set" | grep -v '^$' | sort -u | comm -12 - <(printf '%s' "$rex_vals" | grep -v '^$' | sort -u) | tr '\n' ' ' || true)"
  if [ -n "${xlat_set//[[:space:]]/}" ] && [ -z "${xlat_clash// /}" ]; then
    _ok "${label} — 래퍼가 번역해 내는 값 {$(printf '%s' "$xlat_set" | tr '\n' ' ')} 와 러너 값 {${rex_set}} 의 교집합이 비었다"
  else
    _bad "${label} — 래퍼의 번역 값과 러너 값이 겹친다: {${xlat_clash}} — 뜻이 다른 둘이 같은 수로 만나면 경보가 거꾸로 운다(번역 값을 러너 밖으로 옮긴다)"
  fi
}
_exit_code_equation_check relay RelayExitCode \
  app/src/main/kotlin/bidvector/app/relay/RelayLines.kt tools/prod-notification-relay.sh

_hold_lock "${BIDVECTOR_PROD_LOCK_DIR}/prod.${PROJ}.lock"
_run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 4 "relay — 프로젝트 잠금이 잡혀 있으면 **미룬다**(4) — 전제 실패(3)가 아니다"
_expect_no_log ' run --rm' "relay — 그 미룸이 일회 컨테이너 앞에서 끝난다"
_release_lock
_hold_lock "$T/state/.lock"
_run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 4 "relay — 상태 디렉터리 잠금이 잡혀 있어도 **미룬다**(4)"
_release_lock
rm -f "$T/state/.lock"
chmod 500 "$T/state"
_run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
_expect_rc 3 "relay — 잠금 **파일을 열지 못하면** 전제 실패(3)다"
chmod 700 "$T/state"
for frc in 1 64 65 70 127 137; do
  SHIM_FLOCK_RC="$frc" _run ./tools/prod-notification-relay.sh "${RELAY_ARGS[@]}"
  _expect_rc 3 "relay — flock 종료 ${frc} 는 전제 실패(3) — 경합으로 접지 않는다"
done

echo "== 수집 러너(prod-collection.sh) — 훑기와 같은 전제 + 창·상한 인자 · 서비스 키 env · 실행 상태 붙임"
# M15/15U. 러너 셋이 받는 단언을 **같은 모양으로** 받고(트리 축 · 프로젝트 이름 · 잔존 · 이름 충돌 ·
# 미룸(4) ↔ 전제 실패(3) · 금지 JVM 옵션 · 신호 trap), 더해지는 축은 넷이다 —
#   ① **창·상한 인자**(기본값을 지어내지 않는다 · 모양 검사 · 인자 주입 거절)
#   ② **서비스 키 env**(둘째 env 파일 — 키 집합을 `bidvector.koneps.service-key` 가 받는 이름으로 닫는다)
#   ③ **실행 상태 host 붙임**(`run -v` — `_prod_config_surface_ok` 는 `config` 출력을 보므로 이 자리를
#      **보지 못한다**. 그래서 붙임의 원천을 래퍼가 지은 한 경로로 묶는 것이 이 단언들의 일이다)
#   ④ **러너 다섯과 래퍼 둘의 겹침 옮김**(relay 와 같은 축, 다른 수)
#
# 단언은 문면 grep 이 아니라 **가짜 docker 가 받은 argv** 로 잰다 — 창·상한·업종·붙임·env 파일이 실제
# 호출에 실렸는가.
KONEPSENV="$T/env/koneps.env"
_koneps_env() { # [추가 줄…] — 서비스 키 한 키. **값은 자리값이다**(자격이 아니다).
  { printf 'BIDVECTOR_KONEPS_SERVICE_KEY=fixture\n'
    [ "$#" -eq 0 ] || printf '%s\n' "$@"
  } > "$KONEPSENV"
  chmod 600 "$KONEPSENV"
}
_koneps_env
# 실행 상태 root — **저장소 밖**이고 group 쓰기가 열려 있다(컨테이너의 uid/gid 10001 이 그 group 으로
# 쓴다 — runbook §14 ①). **gid 의 *값* 등식은 여기서 재지 못한다**: 이 검사를 돌리는 계정은 gid 10001 로
# `chgrp` 할 수 없다(등재된 제한 — 그 등식은 §14 ① 의 운영자 확인이다). 그러나 **setgid 의 유무는
# 잰다**(M15/15U r1) — 그 비트가 group 을 달 디렉터리로 잇는 자리이고 권한이 필요 없다.
# root 는 `2700` 이다(**2770 이 아니다**): 컨테이너는 host 쪽 조상을 지나지 않으므로(이 라운드의 busybox
# 실측) 조상에 group 쓰기를 열면 같은 group 의 다른 계정에게 달 디렉터리 바꿔치기를 허락하는 것뿐이다.
RSROOT="$T/runstate"
install -d -m 2700 "$RSROOT" || _die "실행 상태 root fixture 를 만들지 못했다 — 판정 불가" 2
# **달·창은 KST 로 짓는다**(우회 6) — host 의 TZ 에 기대지 않는다. 자정 경계의 한 초에서 이 계산과
# 래퍼의 계산이 갈릴 수 있다(등재된 제한 — 그때는 조용히 지나가지 않고 붉다).
KST_MONTH="$(TZ=Asia/Seoul date +%Y-%m)"
KST_TODAY="$(TZ=Asia/Seoul date +%F)"
KST_BACK1="$(TZ=Asia/Seoul date -d "$KST_TODAY -1 day" +%F)"
COL_MONTH_DIR="$RSROOT/notice-list/$KST_MONTH"
# 컨테이너 안 경로는 **고정**이다(D-15U-4) — 인자에서 오지 않는다.
COL_IN_CONTAINER=/var/lib/bidvector-run-state
COL_BASE=(--env-file "$T/env/prod.env" --koneps-env-file "$KONEPSENV" --state-dir "$T/state" --project "$PROJ")
COL_ARGS=("${COL_BASE[@]}" --run-state-root "$RSROOT" --days-back 1 \
  --categories construction,service --calls-per-day 50 --calls-total 50)
COL_FIXED=("${COL_BASE[@]}" --run-state-root "$RSROOT" --from 2026-11-01 --to 2026-11-20 \
  --categories construction --calls-per-day 7 --calls-total 9)

# ── 훑기와 같은 전제 ────────────────────────────────────────────────────────────
export SHIM_CONFIG_FILE="$T/cfg.json" SHIM_GIT_HEAD="$REL_SHA" SHIM_GIT_DIRTY=""
export SHIM_PS_FILE="$T/ps-clean" SHIM_PS_NAME_HIT="" SHIM_PS_NAME_STATE=running
SHIM_GIT_HEAD="$OTHER_SHA" _run ./tools/prod-collection.sh "${COL_ARGS[@]}"
_expect_rc 3 "수집 — 다른 커밋의 트리에서는 수집하지 않는다"
_expect_no_log ' run --rm' "수집 — 그 거절이 일회 컨테이너 앞에서 끝난다"
SHIM_CONFIG_FILE="$T/cfg-othername.json" _run ./tools/prod-collection.sh "${COL_ARGS[@]}"
_expect_rc 3 "수집 — 해석된 프로젝트 이름이 잠금과 다르면 수집하지 않는다"
_expect_no_log 'docker ps' "수집 — 그 거절이 잔존 조회 앞에서 끝난다"
SHIM_PS_FILE="$T/ps-residue" _run ./tools/prod-collection.sh "${COL_ARGS[@]}"
_expect_rc 3 "수집 — 지난 run 의 (멈춘) 일회 컨테이너가 남아 있으면 수집하지 않는다"
_expect_text "${PROJ}-app-run-abc" "수집 — 거절 문면이 남은 이름을 보인다"
SHIM_PS_NAME_HIT="deadbeefcafe" _run ./tools/prod-collection.sh "${COL_ARGS[@]}"
_expect_rc 3 "수집 — 일회 컨테이너 이름이 전역에서 이미 쓰이면 수집하지 않는다"
SHIM_PS_NAME_HIT="deadbeefcafe" SHIM_PS_NAME_STATE=exited _run ./tools/prod-collection.sh "${COL_ARGS[@]}"
_expect_rc 3 "수집 — **멈춘** 동명 컨테이너가 있어도 수집하지 않는다(docker ps -aq)"
# cr H-1 선례 — 값 없는 플래그는 전제 실패(3)다(러너의 `FAILED`(1)와 같은 값이 되지 않는다).
_run ./tools/prod-collection.sh --days-back
_expect_rc 3 "수집 — 값 없는 플래그는 전제 실패(3)다"
_expect_text '값이 없다' "수집 — 그 거절이 문면을 남긴다"
_run ./tools/prod-collection.sh --what-is-this 1
_expect_rc 3 "수집 — 알 수 없는 인자는 전제 실패(3)다"
JAVA_TOOL_OPTIONS='-Djdk.httpclient.HttpClient.log=all' _run ./tools/prod-collection.sh "${COL_ARGS[@]}"
_expect_rc 3 "수집 — JAVA_TOOL_OPTIONS 에 JDK HttpClient 내부 로그 속성이 있으면 수집하지 않는다"
_expect_text 'jdk\.httpclient\.HttpClient\.log' "수집 — 문면이 지워야 할 속성 이름을 보인다"
_expect_no_log ' run --rm' "수집 — 그 거절이 compose run 앞에서 끝난다(JVM 옵션 축)"

# ── ① 창·상한·업종 인자 — 기본값을 지어내지 않는다 ─────────────────────────────
_col_reject() { # <이름> <인자…> — 전제 실패(3)이고 일회 컨테이너를 띄우지 않는다
  local name="$1"; shift
  _run ./tools/prod-collection.sh "$@"
  _expect_rc 3 "수집 — 인자 ${name}: 거절한다"
  _expect_no_log ' run --rm' "수집 — 인자 ${name}: 그 거절이 compose run 앞에서 끝난다"
}
_col_reject '창 없음' "${COL_BASE[@]}" --run-state-root "$RSROOT" \
  --categories construction --calls-per-day 7 --calls-total 9
_col_reject '--from 만' "${COL_BASE[@]}" --run-state-root "$RSROOT" --from 2026-11-01 \
  --categories construction --calls-per-day 7 --calls-total 9
_col_reject '--to 만' "${COL_BASE[@]}" --run-state-root "$RSROOT" --to 2026-11-20 \
  --categories construction --calls-per-day 7 --calls-total 9
_col_reject '--days-back + --from' "${COL_FIXED[@]}" --days-back 1
_col_reject '--days-back 0' "${COL_BASE[@]}" --run-state-root "$RSROOT" --days-back 0 \
  --categories construction --calls-per-day 7 --calls-total 9
_col_reject '--days-back -1' "${COL_BASE[@]}" --run-state-root "$RSROOT" --days-back -1 \
  --categories construction --calls-per-day 7 --calls-total 9
_col_reject '--days-back 031' "${COL_BASE[@]}" --run-state-root "$RSROOT" --days-back 031 \
  --categories construction --calls-per-day 7 --calls-total 9
_col_reject '--days-back 공백' "${COL_BASE[@]}" --run-state-root "$RSROOT" --days-back ' ' \
  --categories construction --calls-per-day 7 --calls-total 9
_col_reject '--from 2026-13-40' "${COL_BASE[@]}" --run-state-root "$RSROOT" \
  --from 2026-13-40 --to 2026-11-20 --categories construction --calls-per-day 7 --calls-total 9
_col_reject '--to 날짜 꼴 아님' "${COL_BASE[@]}" --run-state-root "$RSROOT" \
  --from 2026-11-01 --to 20261120 --categories construction --calls-per-day 7 --calls-total 9
_col_reject '--calls-per-day 0' "${COL_BASE[@]}" --run-state-root "$RSROOT" --days-back 1 \
  --categories construction --calls-per-day 0 --calls-total 9
_col_reject '--calls-per-day 정수 아님' "${COL_BASE[@]}" --run-state-root "$RSROOT" --days-back 1 \
  --categories construction --calls-per-day 7x --calls-total 9
_col_reject '--calls-total 없음' "${COL_BASE[@]}" --run-state-root "$RSROOT" --days-back 1 \
  --categories construction --calls-per-day 7
_col_reject '--categories 없음' "${COL_BASE[@]}" --run-state-root "$RSROOT" --days-back 1 \
  --calls-per-day 7 --calls-total 9
_col_reject '--run-state-root 없음' "${COL_BASE[@]}" --days-back 1 \
  --categories construction --calls-per-day 7 --calls-total 9
# **인자 주입**(우회 5) — 업종 값에 러너 플래그를 끼운다. 러너 인자는 배열로 넘어가므로 낱말 쪼개짐이
# 일어나지 않지만, 그 사실에 기대지 않고 **값의 모양**으로도 끊는다(겹 둘).
_col_reject '업종 값 주입' "${COL_BASE[@]}" --run-state-root "$RSROOT" --days-back 1 \
  --categories 'construction --bidvector.collection.calls-total=999999' --calls-per-day 7 --calls-total 9
_col_reject '업종 대문자' "${COL_BASE[@]}" --run-state-root "$RSROOT" --days-back 1 \
  --categories CONSTRUCTION --calls-per-day 7 --calls-total 9
_col_reject '업종 빈 칸' "${COL_BASE[@]}" --run-state-root "$RSROOT" --days-back 1 \
  --categories 'construction,' --calls-per-day 7 --calls-total 9

# ── ③ 실행 상태 root — 붙임의 원천을 묶는다 ────────────────────────────────────
_col_root_reject() { # <이름> <root>
  local name="$1" root="$2"
  _col_reject "실행 상태 root ${name}" "${COL_BASE[@]}" --run-state-root "$root" --days-back 1 \
    --categories construction --calls-per-day 7 --calls-total 9
}
_col_root_reject '상대 경로' runstate
_col_root_reject '없는 경로' "$T/no-such-runstate"
_col_root_reject '파일' "$T/env/prod.env"
# **저장소 안** — 실험 입력은 커밋되지 않는다(러너도 거부하지만 래퍼가 **먼저** 끊는다: 러너의 거부는
# 종료 1 이라 「예외」와 같은 값이다).
_col_root_reject '저장소 안' "$REPO_ROOT/reports"
# **심링크로 저장소 안** — 이름만 대조하면 지나간다(`readlink -f` 로 푼 경로를 본다).
ln -sfn "$REPO_ROOT/reports" "$T/rs-link"
_col_root_reject '심링크로 저장소 안' "$T/rs-link"
# **붙임 문법** — root 에 ':' 가 있으면 `run -v` 의 둘째 붙임·옵션(':ro' 뒤집기)을 만들 수 있다.
install -d -m 2770 "$T/rs:colon" || _die "콜론 fixture 를 만들지 못했다 — 판정 불가" 2
_col_root_reject "콜론이 든 경로" "$T/rs:colon"
# **실경로의 ':'** (M15/15U r1, cr low) — 인자 가지와 다른 자리다. 타깃에 ':' 가 든 심링크로만 닿는다.
ln -sfn "$T/rs:colon" "$T/rs-colon-link"
_col_root_reject "심링크 타깃에 콜론" "$T/rs-colon-link"
# **심링크된 저장소 경로로 래퍼를 부른다**(M15/15U r1, cr medium) — `REPO_ROOT` 는 `pwd` 가 심링크를
# 유지하는 **논리** 경로이고 비교 대상은 `readlink -f` 로 해석된 경로다. 둘을 그대로 맞대면 저장소
# **안**을 가리키는 root 가 통과한다(실측: 논리 비교 MISSED · 실경로 비교 CAUGHT). 그래서 래퍼는
# 논리·실경로 **양쪽**에 비교를 걸고, 이 단언이 그 겹을 잰다.
# **가짜 git 의 기대 루트를 그 호출에 맞춰 준다** — 안 그러면 `git -C` 가 어긋나(exit 98) run 이 **다른
# 사유로** 3 이 되고 이 단언이 공허하게 참이 된다(실측: 그 상태에서 실경로 비교를 걷는 변이가 GREEN).
# 문면 단언이 축을 못박는 자리다.
ln -sfn "$REPO_ROOT" "$T/repolink"
: > "$SHIM_LOG"; RUN_RC=0
SHIM_GIT_EXPECT_C="$T/repolink" "$T/repolink/tools/prod-collection.sh" "${COL_BASE[@]}" \
  --run-state-root "$REPO_ROOT/reports" --days-back 1 --categories construction \
  --calls-per-day 7 --calls-total 9 > "$T/out" 2> "$T/err" || RUN_RC=$?
_expect_rc 3 "수집 — 심링크된 저장소 경로로 불러도 저장소 안을 거절한다(논리 ↔ 실경로 비대칭)"
_expect_text '저장소 안이다' "수집 — 그 거절이 **저장소 포함 축**의 것이다(git 축이 아니다 — 공허한 3 을 가른다)"
_expect_no_log ' run --rm' "수집 — 그 거절이 compose run 앞에서 끝난다(저장소 포함 축)"

# ── ③-b 실행 상태 디렉터리 — **두 층**의 모양 (M15/15U r1) ─────────────────────
# `mkdir -p -m <mode>` 의 `-m` 은 **마지막 디렉터리에만** 적용되고 중간 디렉터리는 **호출자 umask** 로
# 만들어진다(실측: umask 0022 → 2755 · 0077 → 2700 · **0000 → 2777**). 마지막 꼴이 이 축의 사고다 —
# `notice-list` 에 other 쓰기가 열리면 다른 host 계정이 달 디렉터리를 **바꿔칠 수 있고** 그 순간 호출
# 상한 회계가 0 에서 다시 선다. 그래서 래퍼가 두 층을 각각 명시적으로 만들고 **층마다 다른 술어**를 본다.
#
# **모드가 층마다 다른 사유는 실측이다**(이 라운드에서 버릴 busybox 컨테이너로 쟀다): 컨테이너는 host 쪽
# **조상을 지나지 않는다** — bind 붙임은 데몬(root)이 경로를 풀고 컨테이너 안에서는 붙임 자리부터 권한이
# 재어진다. 조상이 2700 이어도 uid 가 다르고 **gid 만 같은** 컨테이너가 잎에 썼고(양성), 잎이 2700 이면
# 같은 호출이 실패했다(음성). 그래서 group 쓰기가 필요한 자리는 **잎 하나**이고 조상은 `2700` 이다.
#
# 이 fixture 가 앞 판의 혼선을 고친 자리다 — 앞 판의 양성 대조는 `notice-list` 를 **0700 으로 남긴 채**
# `_expect_rc 0` 을 단언했고(setgid 도 없었다), 그래서 「운영에서 거부될 상태」를 수집한다고 고정했다.
# **setgid 를 지우려면 `g-s` 가 필요하다**(이 라운드 실측) — `install -d -m 0700` 도 `chmod 0700` 도
# 디렉터리의 set-group-ID 를 **지우지 않는다**(둘 다 2700 이 나왔다). 그래서 음성 fixture 는 `chmod g-s`
# 를 쓴다. 그 사실 자체가 운영자에게 유리하다 — 권한을 고치러 `chmod 2700` 을 다시 쳐도 비트가 살아 있다.
_col_run_state_reject() { # <이름> <갈래 mode> <달 mode> [갈래에 더 걸 chmod]
  local name="$1" pm="$2" lm="$3" extra="${4:-}"
  rm -rf "${RSROOT:?}/notice-list"
  install -d -m "$pm" "$RSROOT/notice-list"
  [ -z "$extra" ] || chmod "$extra" "$RSROOT/notice-list"
  install -d -m "$lm" "$COL_MONTH_DIR"
  _run ./tools/prod-collection.sh "${COL_ARGS[@]}"
  _expect_rc 3 "수집 — 실행 상태 ${name}: 수집하지 않는다"
  _expect_no_log ' run --rm' "수집 — 실행 상태 ${name}: 그 거절이 compose run 앞에서 끝난다"
}
_col_run_state_reject '갈래에 setgid 가 없다' 2700 2770 g-s
_expect_text '갈래 디렉터리에 setgid 가 없다' "수집 — 그 문면이 setgid 축의 것이다(group 을 잇는 비트다)"
# **그 처방의 `sudo` 가 문면에 실제로 남는가**(M15/15V r1, cr H-1) — 앞 판은 그 단어를 큰따옴표 안
# 백틱에 담아 **명령 치환으로 실행**하고 출력에서는 지웠다(`** 가 필요하다**`). 비구성원 소유자에게
# `sudo` 없는 `chmod` 는 아무것도 고치지 못하므로 그 단어가 이 문장의 전부다.
# **단일 인용의 명령(`'sudo chmod …'`)이 아니라 그 사유 절을 본다** — 백틱을 되살리는 변이에서 명령
# 쪽은 살아 있고 **사유 절의 그 단어만** 사라졌다(실측: `sudo` 로만 보면 그 변이가 이 단언을 통과한다).
# **탈출한 꼴(`` \`sudo\` ``)도 이 단언을 붉힌다 — 의도다**(M15/15V r2, vr L-b). 처방은 둘(탈출·걷기)
# 가운데 **걷기**로 정했고(읽기에 낫다 — cr 가 그 선택을 되짚었다) 이 문면 단언은 그 결정을 문자열로
# 고정한다. 탈출로 돌아가려면 이 기대도 함께 바꾸는 것이 맞다(fail-closed — 조용히 둘 다 받으면
# 「어느 꼴이 이 저장소의 꼴인가」가 코드에서 사라진다).
_expect_text '\*\*sudo 가 필요하다\*\*' "수집 — setgid 처방의 **사유 절**에 sudo 라는 단어가 남아 있다(백틱 치환으로 사라지지 않았다)"
_col_run_state_reject '갈래에 group 쓰기가 열렸다' 2770 2770
_expect_text '달 디렉터리를 \*\*바꿔칠 수 있고\*\*' "수집 — 그 문면이 바꿔치기 사고를 가리킨다"
_expect_text 'setgid 를 함께 되세우려면 sudo' "수집 — group 쓰기 처방에도 **sudo 라는 단어**가 남아 있다"
# **rc 만 보던 셋에 문면을 붙인다**(M15/15V D-15V-8, cr L-5) — 같은 args 의 양성이 바로 뒤에 있어 오늘은
# 다른 축의 3 을 받을 길이 좁지만, 이 라운드에 스스로 겪은 공허함(`SHIM_GIT_EXPECT_C`)이 그 꼴이었다.
_col_run_state_reject '갈래가 other 에 열렸다' 2707 2770
_expect_text '갈래 디렉터리가 other 에 열려 있다' "수집 — 그 문면이 조상 other 축의 것이다"
_col_run_state_reject '달에 group 쓰기가 닫혔다' 2700 2750
_expect_text '달 디렉터리에 group 읽기·쓰기·탐색이 열려 있지 않다' "수집 — 그 문면이 잎 group 축의 것이다"
_col_run_state_reject '달이 other 에 열렸다' 2700 2777
_expect_text '달 디렉터리가 other 에 열려 있다' "수집 — 그 문면이 잎 other 축의 것이다"

# ── D-15V-1 — **root 도 술어 안이다**(cr M-1 · vr L-h) ─────────────────────────
# 앞 판은 root 에 대해 mode 를 한 번도 읽지 않았고, `RSROOT` fixture 가 언제나 `install -d -m 2700`
# (setgid 있음)이라 **그 축의 음성이 한 꼴도 없었다**. root 에 setgid 가 없으면 두 층의 group 이 래퍼의
# gid 로 박히고 컨테이너가 원장에 쓰지 못한다(실측: 버릴 컨테이너로 `쓰기 실패` · 러너 종료 1).
# **그 꼴의 rc 3 을 지금 내는 것은 조상 setgid 술어다**(M15/15V r1, vr L-2) — `-m` 을 걷은 뒤로는 조상이
# `700` 으로 생기기 때문이다. 그래서 아래 셋은 **문면 단언이 축을 못박는다**(rc 만 보면 다른 축의 3 을
# 받아 공허해지는 자리다 — verifier 가 그것을 실측했다).
_col_root_mode_reject() { # <이름> <root 에 걸 chmod> <기대 문면>
  local name="$1" mode="$2" want="$3"
  rm -rf "${RSROOT:?}/notice-list"
  chmod "$mode" "$RSROOT"
  _run ./tools/prod-collection.sh "${COL_ARGS[@]}"
  _expect_rc 3 "수집 — 실행 상태 root ${name}: 수집하지 않는다"
  _expect_text "$want" "수집 — 실행 상태 root ${name}: 그 문면이 그 축의 것이다"
  _expect_no_log ' run --rm' "수집 — 실행 상태 root ${name}: 그 거절이 compose run 앞에서 끝난다"
  chmod 2700 "$RSROOT"
}
_col_root_mode_reject 'setgid 없음' g-s '실행 상태 root 에 setgid 가 없다'
_col_root_mode_reject 'group 쓰기 열림' 2770 '실행 상태 root 에 group 쓰기가 열려 있다'
_col_root_mode_reject 'other 쓰기 열림' 2702 '실행 상태 root 에 other 쓰기가 열려 있다'

# ── D-15V-3 — **group 등식**(비트가 아니라 결과를 잰다) ────────────────────────
# 비트 술어는 「앞으로 만들 자리」만 묶으므로 **이미 있는 자리의 group 이 틀린 경우**를 보지 못한다 —
# 그것이 cr M-1 의 귀결이다. fixture 는 **호출자가 속한 보조 group** 으로 세운다(비구성원은 `chgrp` 를
# 치지 못하므로 임의 gid 는 쓸 수 없다. `chgrp` 는 **디렉터리**의 setgid 를 지우지 않으므로 — 이 라운드
# 실측 — 비트는 멀쩡한 채 gid 만 틀린 자리가 선다: 축이 섞이지 않는다).
# 보조 group 이 없는 계정에서는 이 꼴을 세울 수 없다 — 그때는 **통과로 적지 않고 판정 불가로 선다**.
COL_ALT_GID=""
for _g in $(id -G); do [ "$_g" != "$(id -g)" ] && { COL_ALT_GID="$_g"; break; }; done
[ -n "$COL_ALT_GID" ] \
  || _die "gid 불일치 fixture 를 세울 보조 group 이 없다(id -G 가 primary 하나뿐이다) — 이 축을 재지 못하므로 판정 불가다. 그 계정에 보조 group 을 하나 둔다" 2
_col_gid_reject() { # <이름> <어느 층> <기대 문면>
  local name="$1" which="$2" want="$3"
  rm -rf "${RSROOT:?}/notice-list"
  install -d -m 2700 "$RSROOT/notice-list"
  install -d -m 2770 "$COL_MONTH_DIR"
  chgrp "$COL_ALT_GID" "$which"
  _run ./tools/prod-collection.sh "${COL_ARGS[@]}"
  _expect_rc 3 "수집 — gid 불일치 ${name}: 수집하지 않는다"
  _expect_text "$want" "수집 — gid 불일치 ${name}: 그 문면이 group 등식 축의 것이다"
  _expect_no_log ' run --rm' "수집 — gid 불일치 ${name}: 그 거절이 compose run 앞에서 끝난다"
}
_col_gid_reject '조상' "$RSROOT/notice-list" '갈래 디렉터리의 group 이 실행 상태 root 의 group 과 다르다'
_col_gid_reject '잎' "$COL_MONTH_DIR" '달 디렉터리의 group 이 실행 상태 root 의 group 과 다르다'
# **양성 — 두 층의 gid 가 root 와 같으면 돈다**(위 둘이 공허하지 않음의 반대쪽).
rm -rf "${RSROOT:?}/notice-list"
_run ./tools/prod-collection.sh "${COL_ARGS[@]}"
_expect_rc 0 "양성 — 두 층을 래퍼가 만들면 gid 가 root 와 같다(등식이 전부 거절하는 술어가 아니다)"
if [ "$(stat -c '%g' "$COL_MONTH_DIR")" = "$(stat -c '%g' "$RSROOT")" ]; then
  _ok "수집 — 래퍼가 만든 달 디렉터리의 gid 가 root 의 gid 와 같다(커널 상속)"
else
  _bad "수집 — 래퍼가 만든 달 디렉터리의 gid 가 root 와 다르다($(stat -c '%g' "$COL_MONTH_DIR") ≠ $(stat -c '%g' "$RSROOT"))"
fi
# **기준값이 `id -g` 가 아니라 root 의 gid 임을 가른다**(M15/15V r1, vr M-2). 위 fixture 의 root gid 는
# 호출자의 primary gid 와 **같아서** 그 둘을 가르지 못했다 — `RUN_STATE_ROOT_GID="$(id -g)"` 변이가
# GREEN 이었고, 「커널 상속」 양성도 그 구성에서는 상속 없이 참이다(cr M-1 축이 CI 에서 안 보이는 구성).
# root 를 **보조 group** 으로 세우면 두 층이 그 gid 를 물려받고, 기준값을 `id -g` 로 바꾸는 변이는
# 불일치로 선다. 권한은 필요 없고 `chgrp` 는 디렉터리의 setgid 를 지우지 않는다(실측).
rm -rf "${RSROOT:?}/notice-list"
chgrp "$COL_ALT_GID" "$RSROOT"
_run ./tools/prod-collection.sh "${COL_ARGS[@]}"
_expect_rc 0 "양성 — root 의 gid 가 호출자 primary 와 다를 때도 수집한다(기준값은 root 의 gid 다)"
_col_alt_leaf="$(stat -c '%g' "$COL_MONTH_DIR" 2>/dev/null || true)"
if [ "$_col_alt_leaf" = "$COL_ALT_GID" ]; then
  _ok "수집 — 두 층이 root 의 보조 group(${COL_ALT_GID})을 물려받았다 — 「id -g」 로는 설명되지 않는 값이다"
else
  _bad "수집 — 달 디렉터리의 gid 가 ${_col_alt_leaf:-?} 로 root 의 ${COL_ALT_GID} 와 다르다(커널 상속이 서지 않았다)"
fi
unset _col_alt_leaf
chgrp "$(id -g)" "$RSROOT"
rm -rf "${RSROOT:?}/notice-list"
# **양성** — 두 층이 각각 2700·2770 이면 돈다(위 다섯이 공허하지 않음의 반대쪽).
rm -rf "${RSROOT:?}/notice-list"
install -d -m 2700 "$RSROOT/notice-list"
install -d -m 2770 "$COL_MONTH_DIR"
_run ./tools/prod-collection.sh "${COL_ARGS[@]}"
_expect_rc 0 "양성 — 갈래 2700 · 달 2770 이면 수집한다(위 다섯이 mode 축의 것이다)"

# **umask 에 기대지 않는다** — 래퍼가 처음 만드는 경우를 두 방향의 umask 로 잰다. `0000` 은 other 쓰기가
# 열리는 쪽이고 `0077` 은 group 이 닫히는 쪽이다. 둘 다에서 두 층의 모양이 같아야 한다.
for _um in 0000 0077 0022; do
  rm -rf "${RSROOT:?}/notice-list"
  : > "$SHIM_LOG"; RUN_RC=0
  ( umask "$_um"; ./tools/prod-collection.sh "${COL_ARGS[@]}" ) > "$T/out" 2> "$T/err" || RUN_RC=$?
  _expect_rc 0 "수집 — umask ${_um} 에서도 수집한다(래퍼가 두 층을 직접 만든다)"
  _pm="$(stat -c '%a' "$RSROOT/notice-list" 2>/dev/null || true)"
  _lm="$(stat -c '%a' "$COL_MONTH_DIR" 2>/dev/null || true)"
  if [ "$_pm" = 2700 ] && [ "$_lm" = 2770 ]; then
    _ok "수집 — umask ${_um} 에서 갈래 2700 · 달 2770 이다(umask 가 모드를 정하지 않는다)"
  else
    _bad "수집 — umask ${_um} 에서 갈래 ${_pm:-?} · 달 ${_lm:-?} 다(2700 · 2770 이어야 한다 — '-m' 이 중간 디렉터리에 안 먹는 자리다)"
  fi
done
unset _um _pm _lm

# **거절·미룬 run 은 자리를 남기지 않는다**(M15/15U r1, cr medium) — 디렉터리 생성이 전제 검사 **뒤**로
# 갔다는 측정이다. 앞 판은 첫 거절 run 이 이미 `notice-list/<달>` 을 만들어, 뒤의 fixture 가 「새로
# 만드는 것」이 아니라 「기존 자리의 mode 를 바꾸는 것」이 됐다(그 혼선이 양성 대조를 공허하게 만들었다).
_col_no_residue() { # <이름> <기대 종료 코드> <명령 앞에 붙일 env…>
  local name="$1" want="$2"; shift 2
  rm -rf "${RSROOT:?}/notice-list"
  : > "$SHIM_LOG"; RUN_RC=0
  env "$@" ./tools/prod-collection.sh "${COL_ARGS[@]}" > "$T/out" 2> "$T/err" || RUN_RC=$?
  _expect_rc "$want" "수집 — 자리 남김 ${name}: 종료 ${want}"
  if [ -z "$(ls -A "$RSROOT" 2>/dev/null)" ]; then
    _ok "수집 — 자리 남김 ${name}: root 아래에 아무것도 남기지 않았다"
  else
    _bad "수집 — 자리 남김 ${name}: root 아래에 $(ls -A "$RSROOT" | tr '\n' ' ')를 남겼다"
  fi
}
_col_no_residue '다른 커밋의 트리(3)' 3 SHIM_GIT_HEAD="$OTHER_SHA"
_hold_lock "${BIDVECTOR_PROD_LOCK_DIR}/prod.${PROJ}.lock"
_col_no_residue '프로젝트 잠금 경합(4)' 4
_release_lock
# **표본을 넷으로 늘린다**(M15/15V D-15V-7, cr L-1) — 절 제목이 전칭인데 표본이 둘뿐이던 자리다.
# **둘의 거절 자리가 다르다**(M15/15V r1, cr L-3 — 앞 판 주석은 둘을 「생성보다 앞에 서는 마지막 전제」로
# 묶어 적었고 그것은 거짓이다): 이름 충돌만 **생성 바로 앞**이고, `docker ps` 조회 실패는 그보다 앞인
# **잔존 검사**에서 끊긴다(가짜 docker 의 `ps` 분기 첫 줄이 `SHIM_PS_RC` 를 보므로 `name=` 분기에 닿지
# 않는다 — verifier 실측). 그래서 D-15V-7 을 되돌리는 변이를 단독으로 받는 것은 **첫 줄 하나**다.
# 그 사실을 문면 단언으로 코드에 적는다(rc 만 보는 음성은 축을 못박아야 한다는 교훈을 자기가 더한
# 자리에도 적용한다).
_col_no_residue '일회 이름이 전역에서 쓰임(3)' 3 SHIM_PS_NAME_HIT=deadbeefcafe
_expect_text '이미 다른 컨테이너가 쓰고 있다' "수집 — 그 표본이 **이름 충돌** 축에서 끊긴다(생성 바로 앞)"
_col_no_residue 'docker ps 조회 실패(3)' 3 SHIM_PS_RC=7
_expect_text '잔존을 세지 못했다' "수집 — 그 표본은 **잔존** 축에서 끊긴다(이름 충돌 축이 아니다)"
rm -rf "${RSROOT:?}/notice-list"

# **만든 뒤 실경로를 다시 본다**(M15/15U r1, vr M1) — 인자 검사는 **root** 의 실경로만 본다. root 는
# 저장소 **밖**인데 `notice-list` 가 저장소 **안**을 가리키는 심링크면, 붙는 자리가 저장소 안이 된다
# (실측: rc 0 · 달 디렉터리가 저장소 안에 생기고 그 자리가 붙었다). 러너 쪽 같은 가드는 컨테이너 경로가
# 고정이라 이 배치에서 **아무것도 보지 못하므로** 래퍼의 재검사가 유일한 겹이다.
# 타깃의 mode 는 **2700** 으로 둔다 — 그래야 mode 술어를 지나 경계 술어까지 닿는다(0755 로 두면
# other 축이 먼저 받아 이 단언이 다른 축을 재게 된다).
_col_dir_link_reject() { # <이름> <심링크 자리> <타깃> — 호출 전에 fixture 를 세워 둔다
  local name="$1" link="$2" target="$3"
  install -d -m 2700 "$target"
  ln -sfn "$target" "$link"
  _run ./tools/prod-collection.sh "${COL_ARGS[@]}"
  _expect_rc 3 "수집 — 심링크 ${name}: 수집하지 않는다"
  _expect_no_log ' run --rm' "수집 — 심링크 ${name}: 그 거절이 compose run 앞에서 끝난다"
}
# **갈래가 저장소 안을 가리킨다** — root 는 밖인데 붙는 자리가 저장소 안이 되는 바로 그 배치다.
rm -rf "${RSROOT:?}/notice-list"
_col_dir_link_reject '갈래가 저장소 안을 가리킨다' "$RSROOT/notice-list" "$REPO_LINK_TARGET"
_expect_text '심링크다' "수집 — 그 문면이 심링크 축의 것이다(mode 축이 아니다)"
# **root 밖을 가리키는 심링크도 거절한다** — 저장소 안이 아니어도 붙임의 원천이 root 밖으로 나간다
# (「붙이는 원천은 root 아래 래퍼가 지은 한 경로뿐」이라는 (2b) 의 주장이 그 자리다).
rm -rf "${RSROOT:?}/notice-list"
_col_dir_link_reject '갈래가 root 밖을 가리킨다' "$RSROOT/notice-list" "$T/outside-root"
_expect_text '심링크다' "수집 — root 밖을 가리키는 심링크도 같은 축으로 끊는다"
# **달 디렉터리 자신이 심링크인 꼴** — 갈래는 멀쩡하고 잎만 바꿔 끼운 자리다.
rm -rf "${RSROOT:?}/notice-list"
install -d -m 2700 "$RSROOT/notice-list"
_col_dir_link_reject '달 디렉터리가 저장소 안을 가리킨다' "$COL_MONTH_DIR" "$REPO_LINK_TARGET"
# **잎 꼴에도 문면을 못박는다**(M15/15V D-15V-8, vr L-e · cr L-5). 앞 판은 이 꼴의 `rc 3` 을 **심링크
# 술어가 아니라 `lstat` 이 내는 777 의 mode 축**이 받고 있었고(vr V6b: 잎의 심링크 거절 둘만 지우면
# GREEN), 그래서 (2b) 의 「세 꼴 문면이 심링크 축」은 둘만 참이었다.
_expect_text '달 디렉터리 가 심링크다' "수집 — 잎 꼴도 **심링크 축**이 받는다(mode 축이 아니다)"
rm -rf "${RSROOT:?}/notice-list"

# ── ② 서비스 키 env — 키 집합을 닫는다 ─────────────────────────────────────────
# 술어는 relay 와 **같은 것**이다(`tools/prod-env.sh` 의 둘째 env 파일 검사) — 사본 둘을 두지 않는다.
# 허용 이름은 손 목록이 아니라 `bidvector.koneps.service-key` 에서 Spring 의 두 사상으로 도출된다.
_col_env_reject() { # <이름> <덧붙일 줄…>
  local name="$1"; shift
  _koneps_env "$@"
  _run ./tools/prod-collection.sh "${COL_ARGS[@]}"
  _expect_rc 3 "수집 — 서비스 키 env ${name}: 거절한다"
  _expect_no_log ' run --rm' "수집 — 서비스 키 env ${name}: 그 거절이 compose run 앞에서 끝난다"
}
_col_env_reject 'JVM 통로 키' 'JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=50'
_expect_text 'JAVA_TOOL_OPTIONS' "수집 — 문면이 지워야 할 키 이름을 보인다"
_col_env_reject 'DB 자격 통로 키' 'BIDVECTOR_PERSISTENCE_JDBCURL=jdbc:postgresql://elsewhere/x'
_expect_text 'BIDVECTOR_PERSISTENCE_JDBCURL' "수집 — 문면이 그 키 이름을 보인다"
# **값은 어느 출력에도 없다** — 이 파일은 서비스 키를 담는다(위 파일에 그 자리값이 실제로 있다).
_expect_no_text 'fixture' "수집 — 거절 문면이 서비스 키 env 의 **값**을 옮기지 않는다"
_col_env_reject '따옴표 뒤 둘째 대입' 'BIDVECTOR_KONEPS_SERVICEKEY="k" BIDVECTOR_PERSISTENCE_JDBCURL=jdbc:evil'
_col_env_reject '값의 ${VAR}' 'BIDVECTOR_KONEPS_SERVICEKEY=${PATH:?x}'
_col_env_reject '안 닫힌 따옴표' 'BIDVECTOR_KONEPS_SERVICEKEY="v'
_expect_text '통째로 버렸다' "수집 — 그 문면이 「필수 키가 없다」가 아니라 버려짐을 말한다"
_col_env_reject '값에 숨은 JDK 로그 속성' 'BIDVECTOR_KONEPS_SERVICEKEY=-Djdk.internal.httpclient.debug=true'
_expect_text 'jdk\.internal\.httpclient\.debug' "수집 — 문면이 그 속성 이름을 보인다"
# **키 집합 밖** — `base-url` 은 compose 축이다(이 파일의 키가 아니다).
printf 'BIDVECTOR_KONEPS_BASE_URL=https://example.invalid\n' > "$KONEPSENV"
chmod 600 "$KONEPSENV"
_run ./tools/prod-collection.sh "${COL_ARGS[@]}"
_expect_rc 3 "수집 — 서비스 키 env 에 허용 집합 밖의 키가 있으면 수집하지 않는다(base-url 은 compose 축이다)"
# **필수 키 부재** — 서비스 키가 없으면 러너가 기동 실패(1)로 끝난다. 래퍼가 3 으로 먼저 가른다.
printf '# 주석만 있고 키가 없다\n' > "$KONEPSENV"
chmod 600 "$KONEPSENV"
_run ./tools/prod-collection.sh "${COL_ARGS[@]}"
_expect_rc 3 "수집 — 서비스 키 env 에 필수 키가 없으면 수집하지 않는다"
_expect_text 'service-key' "수집 — 문면이 빠진 속성 이름을 보인다"
_koneps_env
chmod 644 "$KONEPSENV"
_run ./tools/prod-collection.sh "${COL_ARGS[@]}"
_expect_rc 3 "수집 — 서비스 키 env 가 other 에 열려 있으면 수집하지 않는다(이 파일은 서비스 키를 담는다)"
_koneps_env
_col_reject '--koneps-env-file 없음' --env-file "$T/env/prod.env" --state-dir "$T/state" \
  --project "$PROJ" --run-state-root "$RSROOT" --days-back 1 \
  --categories construction --calls-per-day 7 --calls-total 9
# **재는 경로와 넘기는 경로가 같은가**(M15/15U r1, vr L1 J) — 둘 다 같은 문자열이면 이 축은 미측정이다.
# 링크를 주면 원문과 해석된 경로가 **다른 글자**가 된다(relay 의 cr R-2 와 같은 축, 다른 파일).
_koneps_env
rm -rf "${RSROOT:?}/notice-list"
ln -sfn "$KONEPSENV" "$T/env/koneps-link.env"
_run ./tools/prod-collection.sh --env-file "$T/env/prod.env" --koneps-env-file "$T/env/koneps-link.env" \
  --state-dir "$T/state" --project "$PROJ" --run-state-root "$RSROOT" --days-back 1 \
  --categories construction --calls-per-day 7 --calls-total 9
_expect_rc 0 "수집 — 링크로 준 서비스 키 env 도 돈다"
_expect_log "--env-from-file $(readlink -f "$KONEPSENV")" "수집 — 컨테이너에 **해석된** 경로를 넘긴다(재는 것과 같은 파일)"
_expect_no_log "--env-from-file $T/env/koneps-link.env" "수집 — 원문 경로를 그대로 넘기지 않는다"
rm -rf "${RSROOT:?}/notice-list"

# ── 양성 — argv 로 잰다 ────────────────────────────────────────────────────────
_koneps_env
_run ./tools/prod-collection.sh "${COL_ARGS[@]}"
_expect_rc 0 "수집 — 양성: 잔존 0 · 같은 커밋 · 같은 프로젝트 · 서비스 키 env 가 허용 집합이면 수집한다"
_expect_log "run .*--rm .*--pull never .*--name ${PROJ}-app-run-collection" "수집 — 자기 일회 컨테이너 이름을 고정해 띄운다"
_expect_log " -v ${COL_MONTH_DIR}:${COL_IN_CONTAINER}" "수집 — 붙임은 달 디렉터리 하나 → 고정된 컨테이너 경로다"
_expect_log "--env-from-file ${KONEPSENV}" "수집 — 서비스 키 env 가 **일회 컨테이너까지** 간다"
_expect_log "--env-file $T/env/prod.env" "수집 — 스택 env 파일은 그대로 compose 에 간다(파일이 둘이다)"
_expect_log "-e SPRING_MAIN_WEB_APPLICATION_TYPE=none" "수집 — 러너 run 은 HTTP 표면을 끈다"
_expect_log "--bidvector.collection.mode=once" "수집 — 러너 스위치를 준다"
_expect_log "--bidvector.collection.from=${KST_BACK1}" "수집 — --days-back 1 의 from 은 어제(KST)다"
_expect_log "--bidvector.collection.to=${KST_TODAY}" "수집 — --days-back 1 의 to 는 오늘(KST)다"
_expect_log "--bidvector.collection.categories=construction,service" "수집 — 업종을 그대로 넘긴다"
_expect_log "--bidvector.collection.calls-per-day=50" "수집 — 일 상한을 그대로 넘긴다"
_expect_log "--bidvector.collection.calls-total=50" "수집 — 총 상한을 그대로 넘긴다"
_expect_log "--bidvector.collection.run-state-dir=${COL_IN_CONTAINER}" "수집 — 러너가 받는 실행 상태 경로는 **고정된 컨테이너 경로**다(host 경로가 아니다)"
# **달 디렉터리는 래퍼가 `date` 로 짓는다 — 인자에서 오지 않는다.** root 밖에는 아무것도 만들지 않는다.
if [ -d "$COL_MONTH_DIR" ]; then _ok "수집 — 달 디렉터리를 root 아래에 만든다(${KST_MONTH})"; else _bad "수집 — 달 디렉터리를 만들지 않았다: $COL_MONTH_DIR"; fi
if [ "$(ls -A "$RSROOT")" = notice-list ]; then _ok "수집 — root 아래에 만든 것은 notice-list 하나다"; else _bad "수집 — root 아래에 다른 것이 생겼다: $(ls -A "$RSROOT" | tr '\n' ' ')"; fi
if [ ! -e "$T/notice-list" ] && [ ! -e "$T/state/notice-list" ]; then _ok "수집 — root 밖에는 아무것도 만들지 않았다"; else _bad "수집 — root 밖에 디렉터리를 만들었다"; fi
# cr L-3 선례 — `' run --rm'` 은 `' run '` 보다 느슨하다(첫 플래그가 다른 `run` 이 생기면 지나간다).
# 느슨해진 사유는 플래그 지원 질의(`run --help`) 하나뿐이므로 그 **수**를 세어 원래 세기를 되찾는다.
col_run_n="$(grep -cE '^docker .* run ' "$SHIM_LOG" || true)"
if [ "$col_run_n" = 2 ]; then
  _ok "수집 — 양성 run 에서 ' run ' 줄은 둘이다(도움말 질의 하나 + 일회 컨테이너 하나)"
else
  _bad "수집 — ' run ' 줄이 ${col_run_n} 개다(둘이어야 한다 — 거절 갈래의 ' run --rm' 단언이 그만큼 느슨해진다)"
fi
# **붙임은 하나다** — 둘째 `-v` 가 생기면 여기서 선다(「인자가 붙임을 실을 수 없다」의 계수 축).
col_mount_n="$(grep -oE ' -v [^ ]+' "$SHIM_LOG" | grep -c '' || true)"
if [ "$col_mount_n" = 1 ]; then _ok "수집 — 붙임은 정확히 하나다 (${col_mount_n})"; else _bad "수집 — 붙임이 ${col_mount_n} 개다(하나여야 한다)"; fi
# **`--from/--to` 갈래** — 창 계산 축이 아니라 인자 축이다(자정 경계와 무관하다).
_run ./tools/prod-collection.sh "${COL_FIXED[@]}"
_expect_rc 0 "수집 — 양성: --from/--to 갈래도 돈다(첫 적재·메우기)"
_expect_log "--bidvector.collection.from=2026-11-01" "수집 — --from 을 그대로 넘긴다"
_expect_log "--bidvector.collection.to=2026-11-20" "수집 — --to 를 그대로 넘긴다"
_expect_log "--bidvector.collection.categories=construction" "수집 — 업종 하나도 그대로 넘긴다"
_expect_no_log "days-back" "수집 — 래퍼의 인자 이름이 러너에 새지 않는다"
# **달을 넘는 창의 달 디렉터리는 `to` 의 달이다**(M15/15U r1, vr L1 E) — 앞 판의 fixture 둘은 `from` 과
# `to` 가 **같은 달**이라 `${FROM%-*}` 로 바꾸는 변이가 GREEN 이었다. 창을 달 둘에 걸쳐 가른다.
rm -rf "${RSROOT:?}/notice-list"
_run ./tools/prod-collection.sh "${COL_BASE[@]}" --run-state-root "$RSROOT" \
  --from 2026-09-15 --to 2026-10-14 --categories construction --calls-per-day 7 --calls-total 9
_expect_rc 0 "수집 — 양성: 달을 넘는 --from/--to 창도 돈다"
_expect_log " -v ${RSROOT}/notice-list/2026-10:" "수집 — 달을 넘는 창의 달 디렉터리는 **to** 의 달이다(from 이 아니다)"
_expect_no_log " -v ${RSROOT}/notice-list/2026-09:" "수집 — from 의 달을 쓰지 않는다"
rm -rf "${RSROOT:?}/notice-list"
# **KST 축 — 24시간 판별한다**(M15/15V D-15V-10, vr L-c). 앞 판은 `Pacific/Kiritimati`(UTC+14) 하나만
# 썼는데 그 구역은 KST 보다 5시간 앞이라 **KST 19:00~23:59 에만** 날짜가 다르다 — 그 밖 시각의 CI 에서는
# `TZ=Asia/Seoul` 제거 변이가 초록이었다. 반대 방향 구역(`Etc/GMT+12` = UTC-12, KST 보다 21시간 뒤라
# **KST 00:00~20:59 에** 날짜가 다르다)을 함께 써서 두 창의 합집합이 하루를 덮게 한다.
for _tz in Pacific/Kiritimati Etc/GMT+12; do
  rm -rf "${RSROOT:?}/notice-list"
  : > "$SHIM_LOG"; RUN_RC=0
  TZ="$_tz" ./tools/prod-collection.sh "${COL_ARGS[@]}" > "$T/out" 2> "$T/err" || RUN_RC=$?
  _expect_rc 0 "수집 — host TZ 가 ${_tz} 여도 돈다"
  _expect_log "--bidvector.collection.to=${KST_TODAY}" "수집 — ${_tz} 에서도 창의 to 는 **KST** 의 오늘이다"
  _expect_log " -v ${RSROOT}/notice-list/${KST_MONTH}:" "수집 — ${_tz} 에서도 달 디렉터리를 **KST** 로 짓는다"
done
unset _tz
# **그 합집합이 하루를 덮는다는 것을 이 자리에서 센다** — 두 구역 가운데 **적어도 하나**가 지금 KST 와
# 다른 날짜여야 위 단언이 공허하지 않다(둘 다 같은 날짜인 시각이 있으면 그 시각의 CI 에서 변이가 초록이다).
_kst_now="$(TZ=Asia/Seoul date +%F)"
_kir="$(TZ=Pacific/Kiritimati date +%F)"
_gmt12="$(TZ=Etc/GMT+12 date +%F)"
if [ "$_kir" != "$_kst_now" ] || [ "$_gmt12" != "$_kst_now" ]; then
  _ok "수집 — 두 구역 가운데 적어도 하나가 지금 KST 와 다른 날짜다(KST ${_kst_now} · UTC+14 ${_kir} · UTC-12 ${_gmt12}) — 위 단언이 지금 시각에 판별력이 있다"
else
  _bad "수집 — 두 구역 모두 KST 와 같은 날짜다(${_kst_now}) — 지금 시각에는 KST 축 단언이 공허하다(구역 선택을 고친다)"
fi
unset _kst_now _kir _gmt12
# **붙임의 원천은 실경로다**(M15/15V D-15V-8, vr V14 · cr L-2). 앞 판의 그 단언은 `COL_MONTH_DIR` 와
# **글자까지 같아** 아무것도 재지 않았다(fixture 에 심링크 성분이 없고 두 층의 심링크는 전부 거절된다).
# **root 자신은 거절되지 않는 유일한 층**이므로 거기서 잰다 — root 를 심링크로 주고 `-v` 에 실린 값이
# 해석된 경로인지 본다.
rm -rf "${RSROOT:?}/notice-list"
ln -sfn "$RSROOT" "$T/rs-root-link"
: > "$SHIM_LOG"; RUN_RC=0
./tools/prod-collection.sh "${COL_BASE[@]}" --run-state-root "$T/rs-root-link" --days-back 1 \
  --categories construction --calls-per-day 7 --calls-total 9 > "$T/out" 2> "$T/err" || RUN_RC=$?
_expect_rc 0 "수집 — root 를 심링크로 줘도 돈다(두 층과 달리 root 는 받는다)"
_expect_log " -v ${RSROOT}/notice-list/${KST_MONTH}:${COL_IN_CONTAINER}" "수집 — 붙임의 원천은 **해석된** 경로다(심링크 원문이 아니다)"
_expect_no_log " -v $T/rs-root-link/" "수집 — 심링크 원문을 붙임의 원천으로 쓰지 않는다"
rm -rf "${RSROOT:?}/notice-list"
# **러너의 술어를 셸에 사본으로 두지 않는다**(과잉 금지) — 31일 넘는 창·미래는 러너가 기동 실패로
# 드러낸다. 래퍼는 그것을 다시 검사하지 않으므로 **통과**해야 한다.
_run ./tools/prod-collection.sh "${COL_BASE[@]}" --run-state-root "$RSROOT" \
  --from 2026-01-01 --to 2026-11-20 --categories construction --calls-per-day 7 --calls-total 9
_expect_rc 0 "수집 — 31일 넘는 창은 래퍼가 막지 않는다(러너의 술어를 셸에 베껴 적지 않는다)"
_expect_log "--bidvector.collection.from=2026-01-01" "수집 — 그 창을 그대로 러너에 넘긴다"

# ── ④ 종료 코드 — 러너 다섯과 래퍼 둘이 겹치지 않게 옮겼다 ────────────────────
# 러너 `3`(`ALREADY_RUNNING` — 기다리면 풀린다)과 래퍼 `3`(전제 실패 — 고쳐야 한다), 러너
# `4`(`UNLOCKABLE` — 기다려도 안 풀린다)와 래퍼 `4`(미룸 — 기다리면 풀린다)는 **뜻이 정확히 반대**다.
# 거동은 대표 구간으로, 가지의 꼴은 아래 등식이 구조로 닫는다(v G3 와 같은 교환).
for _rc_pair in "0 0" "1 1" "2 2" "3 5" "4 6" "5 7" "6 7" "7 7" "9 7" \
                "125 7" "126 7" "127 7" "128 7" "137 7" "143 7" "255 7"; do
  _rc_in="${_rc_pair%% *}" _rc_want="${_rc_pair##* }"
  SHIM_RUN_RC="$_rc_in" _run ./tools/prod-collection.sh "${COL_ARGS[@]}"
  _expect_rc "$_rc_want" "수집 — 러너 종료 ${_rc_in} → 래퍼 ${_rc_want}"
done
unset _rc_pair _rc_in _rc_want
SHIM_RUN_RC=3 _run ./tools/prod-collection.sh "${COL_ARGS[@]}"
_expect_text 'ALREADY_RUNNING' "수집 — 그 줄이 옮긴 코드의 원래 이름을 보인다"
SHIM_RUN_RC=4 _run ./tools/prod-collection.sh "${COL_ARGS[@]}"
_expect_text 'UNLOCKABLE' "수집 — 그 줄이 옮긴 코드의 원래 이름을 보인다"
SHIM_RUN_RC=137 _run ./tools/prod-collection.sh "${COL_ARGS[@]}"
_expect_text '예상 밖의 종료 코드 137' "수집 — 모르는 코드는 **원래 값을 문면에 담아** 7 로 난다"
_exit_code_equation_check 수집 CollectionExitCode \
  app/src/main/kotlin/bidvector/app/collection/CollectionLines.kt tools/prod-collection.sh

# ── 잠금 — 미룸(4) ↔ 전제 실패(3) ──────────────────────────────────────────────
_hold_lock "${BIDVECTOR_PROD_LOCK_DIR}/prod.${PROJ}.lock"
_run ./tools/prod-collection.sh "${COL_ARGS[@]}"
_expect_rc 4 "수집 — 프로젝트 잠금이 잡혀 있으면 **미룬다**(4) — 전제 실패(3)가 아니다"
_expect_no_log ' run --rm' "수집 — 그 미룸이 일회 컨테이너 앞에서 끝난다"
_release_lock
_hold_lock "$T/state/.lock"
_run ./tools/prod-collection.sh "${COL_ARGS[@]}"
_expect_rc 4 "수집 — 상태 디렉터리 잠금이 잡혀 있어도 **미룬다**(4)"
_release_lock
rm -f "$T/state/.lock"
chmod 500 "$T/state"
_run ./tools/prod-collection.sh "${COL_ARGS[@]}"
_expect_rc 3 "수집 — 잠금 **파일을 열지 못하면** 전제 실패(3)다"
chmod 700 "$T/state"
for frc in 1 64 65 70 127 137; do
  SHIM_FLOCK_RC="$frc" _run ./tools/prod-collection.sh "${COL_ARGS[@]}"
  _expect_rc 3 "수집 — flock 종료 ${frc} 는 전제 실패(3) — 경합으로 접지 않는다"
done
rm -rf "${RSROOT:?}/notice-list"

# 신호 경로 — 러너 셋이 **각자의** 일회 컨테이너만 치운다. **HUP 도 건다**(cr L-1): §9.2 가 끊긴
# ssh 세션·`KillSignal=` 을 바꾼 unit 에 돌리는 갈래이고, trap 이 어긋나면 **운영 DB 자격을 받은 일회
# 컨테이너가 남는** 바로 그 경로다. 훑기에만 있던 것을 셋 모두에 둔다.
SIG_SCRIPT=./tools/prod-evaluation-commit.sh
SIG_ONEOFF_SUFFIX=evaluation
SIG_ARGS=("${EVAL_ARGS[@]}")
_signal_case TERM 143
_signal_case HUP 129
SIG_SCRIPT=./tools/prod-notification-relay.sh
SIG_ONEOFF_SUFFIX=relay
SIG_ARGS=("${RELAY_ARGS[@]}")
_signal_case TERM 143
_signal_case HUP 129
# M15/15U — 넷째 러너. 같은 갈래를 받는다: `TimeoutStartSec` 상한에 걸려 죽은 run 이 **운영 DB 자격과
# 서비스 키를 받은 일회 컨테이너**를 남기지 않아야 한다(이 러너는 그 둘을 함께 쥔다).
_koneps_env
SIG_SCRIPT=./tools/prod-collection.sh
SIG_ONEOFF_SUFFIX=collection
SIG_ARGS=("${COL_ARGS[@]}")
_signal_case TERM 143
_signal_case HUP 129
rm -rf "${RSROOT:?}/notice-list"

echo "== 개찰 수집·승격 러너(prod-opening-collection.sh · prod-opening-promote.sh) — 주 선택 · 주 디렉터리 · 완결 표식 · 차단 → 8 · 메모리 덮기"
# M16/16A. 수집 래퍼 셋이 받는 단언을 **같은 모양으로** 받고(트리 축 · 프로젝트 이름 · 잔존 · 이름 충돌 ·
# 미룸(4) ↔ 전제 실패(3) · 금지 JVM 옵션 · 신호 trap · 종료 코드 등식), 더해지는 축은 여섯이다 —
#   ① **주 선택**(성숙 · 완결 표식 · 시작 주 · 6G 겹침 거부 · L 하한 · 주 표기 꼴)
#   ② **주 디렉터리**(15V 술어를 공유 자리에서 재사용 — 두 층의 모드·umask 무관)
#   ③ **러너 인자가 주 표기 하나에서 유도된다**(창·seed·디렉터리가 어긋날 자리가 없다)
#   ④ **완결 표식이 `COMPLETE` 에서만 선다**
#   ⑤ **차단(401·403) → 8**(러너의 종료 코드는 쿼터와 차단을 가르지 않는다)
#   ⑥ **승격의 메모리 덮기가 그 호출에만 걸린다** · 주 디렉터리를 **만들지 않는다**
#
# **root 는 공고 갈래와 공유한다**(D-16A-3 갱신 ③) — 상한 회계가 디렉터리의 시도 원장에서만 seed 되므로
# 섞이지 않는다. 그래서 fixture 의 root 도 위 수집 절과 **같은 `$RSROOT`** 이고, 아래 한 단언이 두 갈래
# 디렉터리가 그 아래 공존하는 것을 잰다.
OP_FIRST_WEEK=2026-W41
# 그 주의 월~일 — 래퍼가 주 표기 하나에서 유도하는 값이고, 이 검사도 **같은 값을 따로** 적어 둔다
# (래퍼의 계산을 다시 부르면 그 계산이 틀린 날 둘이 함께 틀린다).
OP_W41_FROM=2026-10-05
OP_W41_TO=2026-10-11
OP_W42=2026-W42
OP_W42_FROM=2026-10-12
OP_W42_TO=2026-10-18
# L 은 하한 그대로 쓴다 — 그러면 「하한 −1 은 거절」이 바로 옆에서 선다.
OP_L=14
# 2099 년의 주는 **언제까지나** 성숙하지 않다(시간은 한 방향으로만 간다) — 그 갈래의 fixture 다.
OP_FUTURE_WEEK=2099-W01
OP_BRANCH="$RSROOT/opening"
OP_IN_CONTAINER=/var/lib/bidvector-run-state
OP_NOTICE_BRANCH="$RSROOT/opening-notice-list"
# 선행 창 = 주의 월~일에 **앞뒤 3 일**(M16/16A1b 갱신 ① — 개찰 틀은 공고일시 축이고 공고 목록은
# 등록일시 축이다). 래퍼의 계산을 다시 부르지 않고 같은 값을 따로 적어 둔다.
OP_W41_NOTICE_FROM=2026-10-02
OP_W41_NOTICE_TO=2026-10-14
OP_W42_NOTICE_FROM=2026-10-09
OP_W42_NOTICE_TO=2026-10-21
# **마감은 인자다**(M16/16A1b) — 처방 값 05:00(승격 05:30 앞). 아래 `BIDVECTOR_OPENING_NOW` 가 그 판정의
# 「지금」을 **주입**하므로 이 가드는 호출된 시각에 답을 바꾸지 않는다(vr r1 F2 가 끊은 그 의존이다).
OP_DEADLINE=05:00
# **선행 상한과 마감도 base 에 둔다** — 이 절의 인자 목록이 스물이 넘고, 그 전부에 세 인자를 손으로
# 적으면 한 자리가 빠지는 날이 온다(그 빠짐은 「사용법」 거절로 와서 재려던 축을 가린다). 값을 재는
# 자리는 그 뒤에 같은 플래그를 **다시** 주면 되고(마지막이 이긴다), 「없을 때 거절한다」는 base 를 쓰지
# 않는 목록으로 따로 잰다.
OP_COL_BASE=(--env-file "$T/env/prod.env" --koneps-env-file "$KONEPSENV" --state-dir "$T/state" --project "$PROJ" \
  --deadline "$OP_DEADLINE" --notice-calls-per-day 1000 --notice-calls-total 2000)
OP_COL_ARGS=("${OP_COL_BASE[@]}" --run-state-root "$RSROOT" --first-week "$OP_FIRST_WEEK" \
  --maturity-lag "$OP_L" --sample-size 12000 --categories construction,service \
  --calls-per-day 4000 --calls-total 40000)
# 거르기를 **켠** 호출 — 꺼진 호출(`OP_COL_ARGS`)과 argv 가 갈리는 것이 D-1 의 측정이다.
OP_COL_PF_ARGS=("${OP_COL_ARGS[@]}" --detail-prefilter)
# 「지금」의 주입 — KST 오늘의 그 시각이다(마감도 **같은 날**의 그 시각이라는 것이 D-6 의 결정이다).
_op_now_at() { TZ=Asia/Seoul date -d "${KST_TODAY} $1" +%s; }
OP_NOW_0030="$(_op_now_at 00:30)"
# 경계 둘 — 꺼진 호출의 남은 몫은 4000 호출이고 호출당 2 초이므로 8000 초가 든다: 마감 05:00 에서
# 02:46:40 이 그 경계다. 켠 호출은 선행 1000 을 더해 10000 초이므로 경계가 02:13:20 으로 **앞선다** —
# 그 한 쌍이 「선행 몫이 판정에 든다」를 잰다.
OP_NOW_0240="$(_op_now_at 02:40)"
OP_NOW_0250="$(_op_now_at 02:50)"
OP_NOW_2350="$(_op_now_at 23:50)"
# **경과 시간 축**(cr r1 HIGH · vr r1 F-1) — 마감 05:00 까지 **40 초**만 남은 자리.
# 하루 상한 15 · 원장 열 `5 10` 이면 첫 주가 30 초(통과 · **10 초** 여유)를 요구하고 5 호출을 쓴다 →
# 둘째 주는 20 초를 요구하고 그 주가 예산을 닫는다. 그래서 **아무 시간도 쓰지 않으면 개찰 run 이 정확히
# 둘**이다(성숙한 주 수에 기대지 않는 수 — 날이 가도 같다). 첫 주가 **21 초**를 쓰면 남은 19 초 < 20 이라
# 둘째 주가 서지 못해 **하나**다. 시계를 다시 읽지 않는 판에서는 그 21 초가 보이지 않는다.
#
# **여유를 벌린 사유**(cr r2 L-1): 앞 판은 음성 쪽 여유가 7 초였고, 이 host 는 Gradle 전건이 함께 도는
# 자리라 그 구간(잠금 둘 · compose 해석 · manifest · `docker ps` 둘 · 러너 run · 원장 판독)이 밀리면
# **거짓 빨강**이 난다. 여유는 한 수가 아니라 **검문소마다** 다르다 — 허용 경과 = (마감까지 초) −
# 2 × (그 주를 시작할 때 남은 몫)이고, 음성 쪽(`sleep 0` · 기대 2 회)은 **두 검문소를 다** 지나야 서므로
# 이 케이스의 구속은 **첫 주의 10 초**다(둘째 주는 20 초다 — 앞 판 주석의 「20 초」는 그 둘째만 센 수였다,
# cr r3 N-3). **스위트 전체의 구속은 이 케이스가 아니다** — 아래 「남은 몫 0 + 마감 경과」 케이스의 첫
# 검문소 여유가 **6 초**(10 − 2×2)로 더 좁다. 양성 쪽은 반대 방향이라(부하는 경과를 늘릴 뿐이다) 얇아도
# 안전하다 — 요구는 「경과 > 20」이고 주는 것은 21 이다.
OP_NOW_ELAPSED="$(_op_now_at 04:59:20)"
OP_ELAPSED_SLEEP=21
# **host 여력을 주입한다**(vr r1 F2). 앞 판은 승격 호출이 실제 `/proc/meminfo` 를 읽어 **가드가 host
# 상태에 따라 붉었다**(다른 레인의 빌드가 메모리를 쓰는 동안 acceptance 가 3·2 를 냈다). 넉넉한 가짜를
# 기본으로 깔고, **거절 갈래는 모자란 가짜로 따로** 잰다.
OP_MEMINFO_OK="$T/meminfo-ok"
OP_MEMINFO_LOWMEM="$T/meminfo-lowmem"
OP_MEMINFO_LOWSWAP="$T/meminfo-lowswap"
# **여유분 자체를 재는 값**(변이 실측): 위 둘은 문턱의 **방향**만 재어 `여유분 = 0` 변이가 초록이었다.
# 5120MB 는 한도 4096 **보다 크고** 문턱 6144 **보다 작다** — 그 한 점이 「여유 2048 이 실제로 더해진다」를
# 재고, 여유분을 줄이는 변이에서 붉는다.
OP_MEMINFO_TIGHT="$T/meminfo-tight"
# 꼴은 `/proc/meminfo` 의 그 두 줄이다(값은 지어낸 것). 넉넉 = 한도 4g + 여유 2g 를 크게 넘는다.
printf 'MemAvailable:   33554432 kB\nSwapFree:       16777216 kB\n' > "$OP_MEMINFO_OK"
# **모자란 쪽의 값은 두 문턱 사이다** — 3072MB 는 `--promote-mem 4g`(문턱 6144)에는 모자라고
# `512m`(문턱 2560)에는 넉넉하다. 그 한 값이 아래 음성과 「문턱이 한도의 함수」 양성을 **둘 다** 든다.
printf 'MemAvailable:    3145728 kB\nSwapFree:       16777216 kB\n' > "$OP_MEMINFO_LOWMEM"
# swap 쪽도 **문턱 미만이지만 0 이 아닌** 값이다 — `최소 = 0` 변이에서 붉는다.
printf 'MemAvailable:   33554432 kB\nSwapFree:        1048576 kB\n' > "$OP_MEMINFO_LOWSWAP"
printf 'MemAvailable:    5242880 kB\nSwapFree:       16777216 kB\n' > "$OP_MEMINFO_TIGHT"
export BIDVECTOR_MEMINFO="$OP_MEMINFO_OK"
export BIDVECTOR_OPENING_NOW="$OP_NOW_0030"
OP_PROM_BASE=(--env-file "$T/env/prod.env" --state-dir "$T/state" --project "$PROJ")
# 힙은 **한 자리**에서 온다 — `-e` 값 등식의 기대가 같은 값을 쓰므로(vr r2 G1) 손으로 두 번 적지 않는다.
OP_PROM_HEAP=3g
OP_PROM_ARGS=("${OP_PROM_BASE[@]}" --run-state-root "$RSROOT" --first-week "$OP_FIRST_WEEK" \
  --maturity-lag "$OP_L" --promote-mem 4g --heap "$OP_PROM_HEAP")

_op_reset() { rm -rf "${OP_BRANCH:?}" "${OP_NOTICE_BRANCH:?}"; }
_koneps_env
export SHIM_CONFIG_FILE="$T/cfg.json" SHIM_GIT_HEAD="$REL_SHA" SHIM_GIT_DIRTY=""
export SHIM_PS_FILE="$T/ps-clean" SHIM_PS_NAME_HIT="" SHIM_PS_NAME_STATE=running
export SHIM_RUN_RC=0 SHIM_RUN_STDOUT=""

# ── 수집 래퍼가 받는 **같은 전제** ─────────────────────────────────────────────
_op_reset
SHIM_GIT_HEAD="$OTHER_SHA" _run ./tools/prod-opening-collection.sh "${OP_COL_ARGS[@]}"
_expect_rc 3 "개찰수집 — 다른 커밋의 트리에서는 수집하지 않는다"
_expect_no_log ' run --rm' "개찰수집 — 그 거절이 일회 컨테이너 앞에서 끝난다"
SHIM_CONFIG_FILE="$T/cfg-othername.json" _run ./tools/prod-opening-collection.sh "${OP_COL_ARGS[@]}"
_expect_rc 3 "개찰수집 — 해석된 프로젝트 이름이 잠금과 다르면 수집하지 않는다"
SHIM_PS_FILE="$T/ps-residue" _run ./tools/prod-opening-collection.sh "${OP_COL_ARGS[@]}"
_expect_rc 3 "개찰수집 — 지난 run 의 일회 컨테이너가 남아 있으면 수집하지 않는다"
SHIM_PS_NAME_HIT="deadbeefcafe" _run ./tools/prod-opening-collection.sh "${OP_COL_ARGS[@]}"
_expect_rc 3 "개찰수집 — 일회 컨테이너 이름이 전역에서 이미 쓰이면 수집하지 않는다"
_run ./tools/prod-opening-collection.sh --first-week
_expect_rc 3 "개찰수집 — 값 없는 플래그는 전제 실패(3)다"
_run ./tools/prod-opening-collection.sh --what-is-this 1
_expect_rc 3 "개찰수집 — 알 수 없는 인자는 전제 실패(3)다"
JAVA_TOOL_OPTIONS='-Djdk.httpclient.HttpClient.log=all' _run ./tools/prod-opening-collection.sh "${OP_COL_ARGS[@]}"
_expect_rc 3 "개찰수집 — JAVA_TOOL_OPTIONS 에 JDK HttpClient 내부 로그 속성이 있으면 수집하지 않는다"
_expect_no_log ' run --rm' "개찰수집 — 그 거절이 compose run 앞에서 끝난다(JVM 옵션 축)"
_run ./tools/prod-opening-promote.sh --what-is-this 1
_expect_rc 3 "개찰승격 — 알 수 없는 인자는 전제 실패(3)다"
JAVA_TOOL_OPTIONS='-Djdk.httpclient.HttpClient.log=all' _run ./tools/prod-opening-promote.sh "${OP_PROM_ARGS[@]}"
_expect_rc 3 "개찰승격 — JAVA_TOOL_OPTIONS 에 JDK HttpClient 내부 로그 속성이 있으면 승격하지 않는다"

# ── ① 주 선택 ──────────────────────────────────────────────────────────────────
_op_reject() { # <스크립트> <라벨> <인자…>
  local script="$1" name="$2"; shift 2
  _run "$script" "$@"
  _expect_rc 3 "$(basename "$script") — 인자 ${name}: 거절한다"
  _expect_no_log ' run --rm' "$(basename "$script") — 인자 ${name}: 그 거절이 compose run 앞에서 끝난다"
}
# **6G 창 겹침** — W40 의 월요일(2026-09-28)이 허용 하한(2026-10-05)보다 이르다.
_op_reject ./tools/prod-opening-collection.sh '6G 창과 겹치는 시작 주' \
  "${OP_COL_BASE[@]}" --run-state-root "$RSROOT" --first-week 2026-W40 --maturity-lag "$OP_L" \
  --sample-size 12000 --categories construction --calls-per-day 4000 --calls-total 40000
_expect_text '6G 창과 겹친다' "개찰수집 — 그 문면이 6G 겹침 축의 것이다"
_op_reject ./tools/prod-opening-promote.sh '6G 창과 겹치는 시작 주' \
  "${OP_PROM_BASE[@]}" --run-state-root "$RSROOT" --first-week 2026-W40 --maturity-lag "$OP_L" \
  --promote-mem 4g --heap 3g
_expect_text '6G 창과 겹친다' "개찰승격 — 같은 거부를 같은 축으로 한다"
# **L 하한** — 13 은 거절, 14 는 통과(바로 옆에서 양성 대조가 선다).
_op_reject ./tools/prod-opening-collection.sh 'L 하한 미달(13)' \
  "${OP_COL_BASE[@]}" --run-state-root "$RSROOT" --first-week "$OP_FIRST_WEEK" --maturity-lag 13 \
  --sample-size 12000 --categories construction --calls-per-day 4000 --calls-total 40000
_expect_text 'maturity-lag 가 하한보다 작다' "개찰수집 — 그 문면이 L 하한 축의 것이다"
_op_reject ./tools/prod-opening-promote.sh 'L 하한 미달(13)' \
  "${OP_PROM_BASE[@]}" --run-state-root "$RSROOT" --first-week "$OP_FIRST_WEEK" --maturity-lag 13 \
  --promote-mem 4g --heap 3g
# **주 표기의 꼴** — 네 꼴을 전부 받는다(열거가 아니라 모양 + 왕복 검증이다).
for _w in 2026-W00 2026-W54 26-W41 2026-41 2026-W4; do
  _op_reject ./tools/prod-opening-collection.sh "주 표기 ${_w}" \
    "${OP_COL_BASE[@]}" --run-state-root "$RSROOT" --first-week "$_w" --maturity-lag "$OP_L" \
    --sample-size 12000 --categories construction --calls-per-day 4000 --calls-total 40000
done
unset _w
# **그 해에 없는 주** — 2027 년은 52 주뿐이다(2026 은 1월 1일이 목요일이라 **53 주가 있다** — 측정으로
# 고친 자리다). 왕복 검증이 그 값을 잡는다: 꼴 정규식은 `W53` 을 통과시키므로 이 단언이 재는 것은
# **왕복** 하나다. 양성 대조는 바로 위 2026-W41 의 통과이고, `2026-W53` 이 거절되지 **않는다**는 것이
# 이 술어가 달력을 실제로 읽는다는 증거다(아래에서 함께 잰다).
_op_reject ./tools/prod-opening-collection.sh '그 해에 없는 주(2027-W53)' \
  "${OP_COL_BASE[@]}" --run-state-root "$RSROOT" --first-week 2027-W53 --maturity-lag "$OP_L" \
  --sample-size 12000 --categories construction --calls-per-day 4000 --calls-total 40000
_expect_text '그 해에 없는 주다' "개찰수집 — 왕복 검증이 그 값을 잡는다(꼴 정규식은 통과시킨다)"
# **오탐 대조** — 53 주가 **있는** 해의 `W53` 은 거절되지 않는다(그 주는 아직 성숙하지 않아 exit 0 이다).
# 이것이 없으면 위 거절이 「`W53` 을 꼴로 금지했다」와 구별되지 않는다.
_run ./tools/prod-opening-collection.sh "${OP_COL_BASE[@]}" --run-state-root "$RSROOT" \
  --first-week 2026-W53 --maturity-lag "$OP_L" --sample-size 12000 \
  --categories construction --calls-per-day 4000 --calls-total 40000
_expect_rc 0 "개찰수집 — 53 주가 있는 해의 W53 은 거절하지 않는다(2026-01-01 이 목요일이다 — 술어가 달력을 읽는다)"
_expect_no_text '그 해에 없는 주다' "개찰수집 — 그 값에 왕복 거절 문면이 붙지 않는다"
# **상한·표본 크기의 꼴** — 공고 갈래와 같은 술어다.
for _bad_n in 0 -1 031 ' ' x; do
  _op_reject ./tools/prod-opening-collection.sh "--sample-size ${_bad_n}" \
    "${OP_COL_BASE[@]}" --run-state-root "$RSROOT" --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L" \
    --sample-size "$_bad_n" --categories construction --calls-per-day 4000 --calls-total 40000
done
unset _bad_n
_op_reject ./tools/prod-opening-collection.sh '업종 값 주입' \
  "${OP_COL_BASE[@]}" --run-state-root "$RSROOT" --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L" \
  --sample-size 12000 --categories 'construction --bidvector.x=y' --calls-per-day 4000 --calls-total 40000
# **갈래 디렉터리를 root 로 대는 꼴**(설계 검토 ⓕ 의 남은 한 자리) — 세 갈래 이름 전부.
for _b in notice-list opening award-list; do
  install -d -m 2700 "$RSROOT/$_b" 2>/dev/null || true
  _op_reject ./tools/prod-opening-collection.sh "root 가 갈래 디렉터리(${_b})" \
    "${OP_COL_BASE[@]}" --run-state-root "$RSROOT/$_b" --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L" \
    --sample-size 12000 --categories construction --calls-per-day 4000 --calls-total 40000
  _expect_text '갈래 디렉터리를 가리킨다' "개찰수집 — root 가 갈래(${_b})면 그 축의 문면을 낸다"
  _op_reject ./tools/prod-opening-promote.sh "root 가 갈래 디렉터리(${_b})" \
    "${OP_PROM_BASE[@]}" --run-state-root "$RSROOT/$_b" --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L" \
    --promote-mem 4g --heap 3g
done
unset _b
# **우회 두 꼴**(vr r1 F3) — 원 인자의 basename 만 보던 앞 판은 둘을 통과시켰다: `…/opening/.` 의
# basename 은 `.` 이고, 심링크의 basename 은 링크 이름이다. 판정이 **실경로에서도** 서는지 잰다.
ln -sfn "$RSROOT/opening" "$RSROOT/op-alias"
for _case in "$RSROOT/opening/." "$RSROOT/op-alias"; do
  install -d -m 2700 "$RSROOT/opening" 2>/dev/null || true
  _op_reject ./tools/prod-opening-collection.sh "root 가 갈래 우회 꼴(${_case#"$RSROOT"/})" \
    "${OP_COL_BASE[@]}" --run-state-root "$_case" --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L" \
    --sample-size 12000 --categories construction --calls-per-day 4000 --calls-total 40000
  _expect_text '갈래 디렉터리를 가리킨다' "개찰수집 — 우회 꼴(${_case#"$RSROOT"/})도 그 축의 문면을 낸다"
  _op_reject ./tools/prod-opening-promote.sh "root 가 갈래 우회 꼴(${_case#"$RSROOT"/})" \
    "${OP_PROM_BASE[@]}" --run-state-root "$_case" --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L" \
    --promote-mem 4g --heap 3g
done
unset _case
rm -f "$RSROOT/op-alias"
# **오탐 대조** — 갈래 이름이 아닌 자리는 그대로 통과한다(그 거부가 「모든 root 를 막는 술어」가 아니다).
# 아래 양성 run 들이 그 자리를 쓰므로 여기서는 자리만 치운다.
rm -rf "${RSROOT:?}/notice-list" "${RSROOT:?}/award-list"
_op_reset

# **성숙한 주가 없으면 exit 0 의 한 줄이다** — 실패가 아니고 호출도 0 이다.
_run ./tools/prod-opening-collection.sh "${OP_COL_BASE[@]}" --run-state-root "$RSROOT" \
  --first-week "$OP_FUTURE_WEEK" --maturity-lag "$OP_L" --sample-size 12000 \
  --categories construction --calls-per-day 4000 --calls-total 40000
_expect_rc 0 "개찰수집 — 성숙한 주가 없으면 **exit 0** 이다(실패가 아니다)"
_expect_text '성숙한 주가 없다' "개찰수집 — 그 결말이 사유를 한 줄로 말한다"
_expect_no_log ' run --rm' "개찰수집 — 성숙한 주가 없으면 호출 0 이다"
if [ -z "$(ls -A "$RSROOT" 2>/dev/null)" ]; then
  _ok "개찰수집 — 성숙한 주가 없는 run 은 root 아래에 자리를 남기지 않는다"
else
  _bad "개찰수집 — 성숙한 주가 없는 run 이 $(ls -A "$RSROOT" | tr '\n' ' ')를 남겼다"
fi
_run ./tools/prod-opening-promote.sh "${OP_PROM_BASE[@]}" --run-state-root "$RSROOT" \
  --first-week "$OP_FUTURE_WEEK" --maturity-lag "$OP_L" --promote-mem 4g --heap 3g
_expect_rc 0 "개찰승격 — 승격할 주가 없으면 **exit 0** 이다"
_expect_text '승격할 주가 없다' "개찰승격 — 그 결말이 사유를 한 줄로 말한다"
_expect_no_log ' run --rm' "개찰승격 — 승격할 주가 없으면 호출 0 이다"

# ── 성숙 경계 — **일 단위**로 잰다(vr r1 F4-a) ─────────────────────────────────
# 앞 판의 성숙 축은 「먼 미래 주 / 충분히 지난 주」뿐이라 **경계를 재지 않았다** — 기준을 일요일이 아니라
# **월요일**+L 로 바꾸는 변이(실효 L 이 6 일 짧아져 하한 14 가 사실상 8 이 된다)가 초록이었다.
#
# 한 주를 고정하고 **L 을 두 점**으로 움직인다. 시작 주의 일요일을 `S` 라 할 때
#   L = (오늘 − S)      → 성숙 기준일 == 오늘   → **고른다**
#   L = (오늘 − S) + 1  → 성숙 기준일 == 오늘+1 → **고르지 않는다**(exit 0)
# 둘째 점이 변이를 잡는다: 월요일 기준이면 기준일이 6 일 빨라져 **고르게** 된다. 두 L 은 오늘에서
# 유도하므로 날이 가도 같은 경계를 재고(값만 커진다) 하한 14 보다 크다.
OP_W41_SUNDAY=2026-10-11
OP_L_EXACT="$(( ( $(TZ=Asia/Seoul date -d "$KST_TODAY" +%s) - $(TZ=Asia/Seoul date -d "$OP_W41_SUNDAY" +%s) ) / 86400 ))"
OP_L_NOTYET=$(( OP_L_EXACT + 1 ))
if [ "$OP_L_EXACT" -ge "$OP_L" ]; then
  _ok "개찰수집 — 성숙 경계 fixture 의 두 L(${OP_L_EXACT}·${OP_L_NOTYET})이 하한 ${OP_L} 보다 크다(그 거부가 이 축을 가리지 않는다)"
else
  _bad "개찰수집 — 성숙 경계 fixture 의 L(${OP_L_EXACT})이 하한 ${OP_L} 미만이다 — 시작 주를 더 이른 주로 바꾼다(그러지 않으면 이 축이 하한 거부에 가린다)"
fi
_op_reset
_run ./tools/prod-opening-collection.sh "${OP_COL_BASE[@]}" --run-state-root "$RSROOT" \
  --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L_EXACT" --sample-size 12000 \
  --categories construction --calls-per-day 4000 --calls-total 40000
_expect_rc 0 "개찰수집 — 성숙 기준일 == 오늘이면 **고른다**(일요일 + L 의 경계 안쪽)"
_expect_log "bidvector.opening-collection.from=${OP_W41_FROM}" "개찰수집 — 그 경계에서 고른 주가 시작 주다"
_op_reset
_run ./tools/prod-opening-collection.sh "${OP_COL_BASE[@]}" --run-state-root "$RSROOT" \
  --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L_NOTYET" --sample-size 12000 \
  --categories construction --calls-per-day 4000 --calls-total 40000
_expect_rc 0 "개찰수집 — 성숙 기준일 == 오늘+1 이면 **고르지 않는다**(exit 0)"
_expect_text '성숙한 주가 없다' "개찰수집 — 하루 차이로 그 결말이 갈린다 — 기준을 **일요일**이 아니라 월요일로 바꾸는 변이가 여기서 붉는다"
_expect_no_log ' run --rm' "개찰수집 — 그 결말에서 호출 0"
_op_reset

# ── ②③ 주 디렉터리와 러너 인자 — 주 표기 하나에서 유도된다 ────────────────────
_op_reset
_run ./tools/prod-opening-collection.sh "${OP_COL_ARGS[@]}"
_expect_rc 0 "개찰수집 — 성숙하고 미완결인 가장 이른 주를 고른다"
_expect_text "주 ${OP_FIRST_WEEK}" "개찰수집 — 고른 주를 문면에 보인다"
_expect_log "bidvector.opening-collection.mode=once" "개찰수집 — 러너를 일회 모드로 켠다"
_expect_log "bidvector.opening-collection.from=${OP_W41_FROM}" "개찰수집 — 창의 시작이 그 주의 **월요일**이다"
_expect_log "bidvector.opening-collection.to=${OP_W41_TO}" "개찰수집 — 창의 끝이 그 주의 **일요일**이다"
_expect_log "bidvector.opening-collection.sampling-seed=opening-week-${OP_FIRST_WEEK}" "개찰수집 — seed 가 주 표기에서 유도된다(인자가 아니다)"
_expect_log 'bidvector.opening-collection.sample-size=12000' "개찰수집 — 표본 크기를 그대로 넘긴다"
_expect_log 'bidvector.opening-collection.calls-per-day=4000' "개찰수집 — 하루 상한을 그대로 넘긴다"
_expect_log 'bidvector.opening-collection.calls-total=40000' "개찰수집 — 총 상한을 그대로 넘긴다"
_expect_log "bidvector.opening-collection.categories=construction,service" "개찰수집 — 업종을 그대로 넘긴다"
_expect_log "bidvector.opening-collection.run-state-dir=${OP_IN_CONTAINER}" "개찰수집 — 컨테이너 안 경로는 **고정**이다(인자에서 오지 않는다)"
_expect_log "-v ${RSROOT}/opening/${OP_FIRST_WEEK}:${OP_IN_CONTAINER}" "개찰수집 — 붙임의 원천이 래퍼가 지은 주 디렉터리다"
_expect_log "--name ${PROJ}-app-run-opening-collection" "개찰수집 — 일회 컨테이너 이름이 이 갈래의 것이다"
_expect_log '--env-from-file ' "개찰수집 — 서비스 키는 그 통로 하나로만 간다"
# 일회 컨테이너는 **운영 DB 자격**을 받으므로 HTTP·management 표면을 끈다 — 형제 셋이 가드로 못박은
# 성질인데 개찰 둘에는 그 판이 없었다(cr r1 A-L3: 거동 결함이 아니라 **덮개 구멍** — 다음 편집이 그 줄을
# 지워도 아무 판도 붉지 않았다).
_expect_log '-e SPRING_MAIN_WEB_APPLICATION_TYPE=none' "개찰수집 — 러너 run 은 HTTP 표면을 끈다"
# **붙임은 하나다** — 둘째 `-v` 가 생기면 여기서 선다.
_op_mounts="$(grep -oE ' -v [^ ]+' "$SHIM_LOG" | grep -c '' || true)"
if [ "$_op_mounts" = 1 ]; then
  _ok "개찰수집 — 붙임(-v)이 하나다 (${_op_mounts})"
else
  _bad "개찰수집 — 붙임(-v)이 ${_op_mounts} 개다(원천이 한 경로여야 한다)"
fi
unset _op_mounts
# 두 층의 모드 — 15V 술어를 공유 자리에서 재사용한다(공고 갈래와 **같은 수**여야 한다).
_op_pm="$(stat -c '%a' "$OP_BRANCH" 2>/dev/null || true)"
_op_lm="$(stat -c '%a' "$OP_BRANCH/$OP_FIRST_WEEK" 2>/dev/null || true)"
if [ "$_op_pm" = 2700 ] && [ "$_op_lm" = 2770 ]; then
  _ok "개찰수집 — 갈래 2700 · 주 2770 이다(공고 갈래와 같은 술어·같은 수)"
else
  _bad "개찰수집 — 갈래 ${_op_pm:-?} · 주 ${_op_lm:-?} 다(2700 · 2770 이어야 한다)"
fi
unset _op_pm _op_lm
# **umask 에 기대지 않는다** — 래퍼가 처음 만드는 경우를 두 방향으로 잰다.
for _um in 0000 0077 0022; do
  _op_reset
  : > "$SHIM_LOG"; RUN_RC=0
  ( umask "$_um"; ./tools/prod-opening-collection.sh "${OP_COL_ARGS[@]}" ) > "$T/out" 2> "$T/err" || RUN_RC=$?
  _expect_rc 0 "개찰수집 — umask ${_um} 에서도 수집한다"
  _pm="$(stat -c '%a' "$OP_BRANCH" 2>/dev/null || true)"
  _lm="$(stat -c '%a' "$OP_BRANCH/$OP_FIRST_WEEK" 2>/dev/null || true)"
  if [ "$_pm" = 2700 ] && [ "$_lm" = 2770 ]; then
    _ok "개찰수집 — umask ${_um} 에서 갈래 2700 · 주 2770 이다(umask 가 모드를 정하지 않는다)"
  else
    _bad "개찰수집 — umask ${_um} 에서 갈래 ${_pm:-?} · 주 ${_lm:-?} 다"
  fi
done
unset _um _pm _lm

# ── gid 등식 — 공유 술어가 개찰 갈래에서도 선다(라벨까지) ──────────────────────
# 완료 기준 1 의 「15V 술어 재사용 — **운영 gid 구성 포함**」. 공고 갈래가 같은 축을 이미 재지만 그것은
# **같은 코드의 다른 호출**이고, 이 갈래가 재는 것은 ⓐ 그 호출이 실제로 걸리는가 ⓑ **라벨이 갈래마다
# 다른가**다. ⓑ 가 없으면 공유 술어가 라벨을 받지 않고 한 갈래의 문면을 둘에 쓰는 변이가 초록이다 —
# 그러면 개찰 갈래의 처방이 운영자에게 엉뚱한 자리(달 디렉터리)를 가리킨다.
_op_gid_reject() { # <이름> <어느 층> <기대 문면>
  local name="$1" which="$2" want="$3"
  _op_reset
  install -d -m 2700 "$OP_BRANCH"
  install -d -m 2770 "$OP_BRANCH/$OP_FIRST_WEEK"
  chgrp "$COL_ALT_GID" "$which"
  _run ./tools/prod-opening-collection.sh "${OP_COL_ARGS[@]}"
  _expect_rc 3 "개찰수집 — gid 불일치 ${name}: 수집하지 않는다"
  _expect_text "$want" "개찰수집 — gid 불일치 ${name}: 그 문면이 group 등식 축의 것이다"
  _expect_no_log ' run --rm' "개찰수집 — gid 불일치 ${name}: 그 거절이 compose run 앞에서 끝난다"
}
_op_gid_reject '조상' "$OP_BRANCH" '갈래 디렉터리의 group 이 실행 상태 root 의 group 과 다르다'
_op_gid_reject '잎' "$OP_BRANCH/$OP_FIRST_WEEK" '주 디렉터리의 group 이 실행 상태 root 의 group 과 다르다'
_expect_no_text '달 디렉터리의 group' "개찰수집 — 잎 문면이 **이 갈래의 라벨**을 쓴다(공고 갈래의 「달」이 아니다)"
# **기준값이 `id -g` 가 아니라 root 의 gid 임을 가른다**(공고 갈래의 같은 축과 같은 사유) — root 를 보조
# group 으로 세우면 두 층이 그 gid 를 물려받고, 기준값을 `id -g` 로 바꾸는 변이는 불일치로 선다.
_op_reset
chgrp "$COL_ALT_GID" "$RSROOT"
_run ./tools/prod-opening-collection.sh "${OP_COL_ARGS[@]}"
_expect_rc 0 "개찰수집 — root 의 gid 가 호출자 primary 와 다를 때도 수집한다(기준값은 root 의 gid 다)"
_op_alt_leaf="$(stat -c '%g' "$OP_BRANCH/$OP_FIRST_WEEK" 2>/dev/null || true)"
if [ "$_op_alt_leaf" = "$COL_ALT_GID" ]; then
  _ok "개찰수집 — 두 층이 root 의 보조 group(${COL_ALT_GID})을 물려받았다 — 「id -g」 로는 설명되지 않는 값이다"
else
  _bad "개찰수집 — 주 디렉터리의 gid 가 ${_op_alt_leaf:-?} 로 root 의 ${COL_ALT_GID} 와 다르다(커널 상속이 서지 않았다)"
fi
unset _op_alt_leaf
chgrp "$(id -g)" "$RSROOT"
_op_reset

# 거절·미룬 run 은 자리를 남기지 않는다 — 공고 갈래와 같은 전칭이다.
_op_no_residue() { # <이름> <기대 종료 코드> <env…>
  local name="$1" want="$2"; shift 2
  _op_reset
  : > "$SHIM_LOG"; RUN_RC=0
  env "$@" ./tools/prod-opening-collection.sh "${OP_COL_ARGS[@]}" > "$T/out" 2> "$T/err" || RUN_RC=$?
  _expect_rc "$want" "개찰수집 — 자리 남김 ${name}: 종료 ${want}"
  if [ -z "$(ls -A "$RSROOT" 2>/dev/null)" ]; then
    _ok "개찰수집 — 자리 남김 ${name}: root 아래에 아무것도 남기지 않았다"
  else
    _bad "개찰수집 — 자리 남김 ${name}: root 아래에 $(ls -A "$RSROOT" | tr '\n' ' ')를 남겼다"
  fi
}
_op_no_residue '다른 커밋의 트리(3)' 3 SHIM_GIT_HEAD="$OTHER_SHA"
_hold_lock "${BIDVECTOR_PROD_LOCK_DIR}/prod.${PROJ}.lock"
_op_no_residue '프로젝트 잠금 경합(4)' 4
_release_lock
_op_no_residue '일회 이름이 전역에서 쓰임(3)' 3 SHIM_PS_NAME_HIT=deadbeefcafe

# **완결 표식이 있으면 다음 주로 간다** — 창·seed·디렉터리가 **함께** 움직인다.
_op_reset
install -d -m 2700 "$OP_BRANCH"
( umask 077 && : > "$OP_BRANCH/${OP_FIRST_WEEK}.complete" )
_run ./tools/prod-opening-collection.sh "${OP_COL_ARGS[@]}"
_expect_rc 0 "개찰수집 — 완결 표식이 있는 주는 건너뛴다"
_expect_log "bidvector.opening-collection.from=${OP_W42_FROM}" "개찰수집 — 건너뛴 뒤 창의 시작이 **다음 주**의 월요일이다"
_expect_log "bidvector.opening-collection.to=${OP_W42_TO}" "개찰수집 — 건너뛴 뒤 창의 끝이 다음 주의 일요일이다"
_expect_log "bidvector.opening-collection.sampling-seed=opening-week-${OP_W42}" "개찰수집 — seed 도 함께 다음 주의 것이 된다"
_expect_log "-v ${RSROOT}/opening/${OP_W42}:${OP_IN_CONTAINER}" "개찰수집 — 디렉터리도 함께 다음 주의 것이 된다"
if [ ! -e "$OP_BRANCH/${OP_FIRST_WEEK}" ]; then
  _ok "개찰수집 — 건너뛴 주의 디렉터리는 만들지 않는다"
else
  _bad "개찰수집 — 건너뛴 주의 디렉터리를 만들었다(${OP_BRANCH}/${OP_FIRST_WEEK})"
fi

# **root 를 공고 갈래와 공유한다** — 두 갈래 디렉터리가 그 아래 공존하고 서로를 건드리지 않는다.
_op_reset
rm -rf "${RSROOT:?}/notice-list"
_run ./tools/prod-collection.sh "${COL_ARGS[@]}"
_expect_rc 0 "root 공유 — 공고 갈래가 같은 root 아래에서 돈다"
_run ./tools/prod-opening-collection.sh "${OP_COL_ARGS[@]}"
_expect_rc 0 "root 공유 — 개찰 갈래가 **같은 root** 아래에서 돈다"
if [ -d "$RSROOT/notice-list/$KST_MONTH" ] && [ -d "$OP_BRANCH/$OP_FIRST_WEEK" ]; then
  _ok "root 공유 — 두 갈래의 자리가 같은 root 아래 공존한다(상한 회계는 디렉터리의 시도 원장에서 seed 되므로 섞이지 않는다)"
else
  _bad "root 공유 — 두 자리가 공존하지 않는다($(ls -A "$RSROOT" | tr '\n' ' '))"
fi
rm -rf "${RSROOT:?}/notice-list"

# ── ④ 완결 표식은 `COMPLETE` 뒤에만 선다 ───────────────────────────────────────
_op_marker_case() { # <러너 종료 코드> <기대 래퍼 코드> <표식이 서야 하는가 yes|no> [SHIM_RUN_STDOUT]
  local rrc="$1" want="$2" expect="$3" out="${4:-}"
  _op_reset
  : > "$SHIM_LOG"; RUN_RC=0
  SHIM_RUN_RC="$rrc" SHIM_RUN_STDOUT="$out" ./tools/prod-opening-collection.sh "${OP_COL_ARGS[@]}" \
    > "$T/out" 2> "$T/err" || RUN_RC=$?
  _expect_rc "$want" "개찰수집 — 러너 종료 ${rrc} → 래퍼 ${want}"
  if [ "$expect" = yes ] && [ -e "$OP_BRANCH/${OP_FIRST_WEEK}.complete" ]; then
    _ok "개찰수집 — 러너 ${rrc}: 완결 표식이 선다"
  elif [ "$expect" = no ] && [ ! -e "$OP_BRANCH/${OP_FIRST_WEEK}.complete" ]; then
    _ok "개찰수집 — 러너 ${rrc}: 완결 표식이 **서지 않는다**"
  else
    _bad "개찰수집 — 러너 ${rrc}: 표식 기대 ${expect} 인데 실제는 $([ -e "$OP_BRANCH/${OP_FIRST_WEEK}.complete" ] && echo 있음 || echo 없음)"
  fi
}
_op_marker_case 0 0 yes
_op_marker_case 1 1 no
_op_marker_case 2 2 no
_op_marker_case 3 5 no
_op_marker_case 4 6 no
_op_marker_case 137 7 no
_op_marker_case 143 7 no
_op_marker_case 125 7 no

# ── ⑤ 차단(401·403) → 8 · 총 상한 소진 → 9 ────────────────────────────────────
# 러너의 종료 코드는 쿼터·예산·차단을 **가르지 않는다**(셋 다 2) — 가를 수 있는 자리는 멈춤 줄이다.
#
# **대조 줄에 실제 접두를 붙인다**(vr r1 F1). 러너는 그 줄을 `logger.info` 로 내고 이 저장소에는 logback
# 설정도 `logging.pattern` 도 없어 **Spring Boot 기본 콘솔 패턴**이 앞에 붙는다 — 앞 판의 대조는 접두
# **없는** 줄만 넣었고, 그래서 줄 머리 앵커(`^`)로 쓰인 래퍼의 판독이 **운영에서 한 줄도 맞추지 못하는데**
# 가드는 초록이었다. 아래 `OP_LOG_PREFIX` 는 실측한 꼴이고 값은 지어낸 것이다(식별 값을 싣지 않는다).
OP_LOG_PREFIX='2026-11-29T00:31:02.117Z  INFO 1 --- [           main] b.a.collection.OpeningCollectionRunner   : '
# **그 전제(기본 패턴)를 잰다** — logback 설정이나 `logging.pattern` 이 생기면 접두 꼴이 바뀌므로 위
# 상수를 다시 재야 한다. 그때 조용히 지나가지 않게 여기서 선다.
# **두 계수는 `command grep` 으로 센다**(cr r2 A-R2-4). 지적의 전제(「이 환경의 `grep` 은 셸 함수라
# 파일 트리에서 0 을 낸다」)는 **이 스크립트에는 거짓**이다 — 실측: 자식 프로세스에서 `type -t grep` 은
# `file` 이고 `BASH_FUNC_grep` 는 환경에 **0** 건이며 `command -v grep` 은 `/usr/bin/grep`(GNU grep)이다.
# 그래도 `command` 를 붙인다: 함수가 `export -f` 되거나 이 파일이 source 되면 같은 줄의 **뜻이 바뀌고**,
# 래퍼 쪽 판독은 이미 그 규율을 쓴다. 술어가 셸 환경에 의존하지 않는 쪽이 싸다.
op_logback_n="$(find . -path ./bid-vector -prune -o \( -name 'logback*.xml' -o -name 'logback*.groovy' \) -print 2>/dev/null | command grep -cv '/build/' || true)"
# 둘째 계수는 **중첩 꼴도 본다** — 양성 대조를 만들다 찾았다: `logging.pattern.console` 을 YAML 의
# 중첩으로 적으면 파일에 그 점 꼴이 **한 번도 나타나지 않아** 앞 판의 패턴이 0 을 내고 전제가 거짓으로
# 「선다」. `pattern:` 키 줄도 함께 센다(오늘 이 저장소의 그 값은 0 이고, 다른 뜻의 `pattern:` 키는
# 없다 — 생기면 전제 검사가 **시끄러운 쪽**으로 틀린다: 접두를 다시 재라는 말이라 그 방향이 맞다).
op_logpattern_n="$(command grep -rlE 'logging\.pattern|^[[:space:]]*pattern:' --include='*.yml' --include='*.yaml' --include='*.properties' app/src/main docker 2>/dev/null | command grep -c '' || true)"
if [ "$op_logback_n" = 0 ] && [ "$op_logpattern_n" = 0 ]; then
  _ok "개찰수집 — 러너 줄의 접두가 **Spring Boot 기본 패턴**이라는 전제가 선다(logback 설정 0 · logging.pattern 0) — 그 둘이 생기면 아래 대조 줄의 접두를 다시 재야 한다"
else
  _bad "개찰수집 — logback 설정 ${op_logback_n} · logging.pattern ${op_logpattern_n} 개가 생겼다 — 러너 줄의 접두 꼴이 바뀌었을 수 있다. OP_LOG_PREFIX 를 실측해 다시 적는다(래퍼의 판독 앵커가 그 꼴에 걸려 있다)"
fi
unset op_logback_n op_logpattern_n

OP_HALT_BLOCKED='opening-collection halted budgetLimit=none truncation=AccessBlocked notAttempted=3 partialNotice=false'
OP_HALT_QUOTA='opening-collection halted budgetLimit=none truncation=QuotaExhausted notAttempted=3 partialNotice=false'
OP_HALT_DAILY='opening-collection halted budgetLimit=DAILY truncation=none notAttempted=3 partialNotice=false'
OP_HALT_TOTAL='opening-collection halted budgetLimit=TOTAL truncation=none notAttempted=3 partialNotice=false'

# **접두가 붙은 꼴이 양성 대조의 정본이다** — 운영 출력이 그 꼴이다. 줄 머리 앵커로 되돌리는 변이는
# 여기서 붉는다(앞 판에서는 그 변이가 초록이었다).
_op_marker_case 2 8 no "${OP_LOG_PREFIX}${OP_HALT_BLOCKED}"
_expect_text '차단' "개찰수집 — 접두가 붙은 차단 줄: 그 문면이 차단 축의 것이다"
_op_marker_case 2 9 no "${OP_LOG_PREFIX}${OP_HALT_TOTAL}"
_expect_text '총 상한 소진' "개찰수집 — 접두가 붙은 총 상한 줄: 그 문면이 영구 정지 축의 것이다"
# **접두 없는 꼴도 받는다** — 패턴이 바뀌어 접두가 사라지는 날에도 판독이 서야 한다.
_op_marker_case 2 8 no "$OP_HALT_BLOCKED"
_op_marker_case 2 9 no "$OP_HALT_TOTAL"
# **음성 대조 셋** — 쿼터·하루 상한은 같은 2 인데 8·9 가 아니다(그 줄의 **어휘**가 가른다는 측정이다).
_op_marker_case 2 2 no "${OP_LOG_PREFIX}${OP_HALT_QUOTA}"
_op_marker_case 2 2 no "${OP_LOG_PREFIX}${OP_HALT_DAILY}"
_op_marker_case 2 2 no "$OP_HALT_QUOTA"
# **앵커가 맨 부분 문자열이 아니라는 것을 거동으로 잰다**(vr r2 G2). 앞 판은 그 꼴을 **래퍼 소스의 문면
# 등식**으로만 봤고, 앵커를 「어디든」으로 바꾸는 변이는 거동 단언에서 초록이었다. 아래 둘은 그 어휘를
# **메시지 가운데**에 싣는다(앞에 `: ` 도 줄 머리도 없다) — 멈춤 줄이 아니라 지난 시도의 사유를
# **언급**하는 줄이고, 판독이 맨 부분 문자열이면 차단·총 상한으로 **오판**해 8·9 를 낸다.
_op_marker_case 2 2 no "${OP_LOG_PREFIX}retry context from previous attempt reported ${OP_HALT_TOTAL} earlier"
_op_marker_case 2 2 no "${OP_LOG_PREFIX}retry context from previous attempt reported ${OP_HALT_BLOCKED} earlier"
# **마침 줄에 그 어휘가 섞여도 0 은 0 이다** — 판독이 `halted` 줄에만 걸린다(메시지 경계 앵커이지
# 맨 부분 문자열이 아니다). 접두를 붙여 둔다.
_op_marker_case 0 0 yes "${OP_LOG_PREFIX}opening-collection finished frame=1 truncation=AccessBlocked budgetLimit=TOTAL exit=0"

# **ANSI 가 낀 꼴은 맞추지 못한다 — 그것이 `-T` 를 넣은 사유다**(cr r2 A-R2-2). Spring 의 기본 패턴은
# 메시지 경계를 `%clr(:){faint}` 로 싣는다(실측: `spring-boot` jar 의 `logback/defaults.xml`) — ANSI 가
# 켜지면 구분자 바이트가 이스케이프로 싸여 `: ` 가 메시지 앞에 서지 않고 판독이 **한 줄도** 맞추지 못한다.
# 아래 둘은 **그 사실의 기록**이다: 이 꼴이 오면 차단도 총 상한도 2 로 흐른다. 래퍼는 그 입력(TTY)을
# `-T` 로 없앴고 그 플래그가 실리는지는 바로 아래에서 argv 로 잰다. 이스케이프의 **꼴**만 쓰고 바이트를
# 단언하지 않는다 — 이 둘이 8·9 로 바뀌면 앵커가 ANSI 를 견디게 된 것이고, 그때 이 기록을 고친다.
OP_LOG_PREFIX_ANSI="$(printf '2026-11-29T00:31:02.117Z \033[32m INFO\033[0;39m 1 \033[2m---\033[0;39m [           main] \033[36mb.a.collection.OpeningCollectionRunner\033[0;39m  \033[2m:\033[0;39m ')"
_op_marker_case 2 2 no "${OP_LOG_PREFIX_ANSI}${OP_HALT_BLOCKED}"
_op_marker_case 2 2 no "${OP_LOG_PREFIX_ANSI}${OP_HALT_TOTAL}"
# **`-T` 가 실리는가** — 위 창의 입력을 없애는 자리다. argv 로 잰다(양성 run 을 먼저 돌린다).
_op_marker_case 0 0 yes
_expect_log 'run --rm -T --no-deps' "개찰수집 — 일회 run 이 의사 TTY 를 주지 않는다(-T) — ANSI 가 판독 앵커를 깨는 입력을 없앤 자리다"

# **문면 의존을 등식으로 잠근다** — 래퍼가 읽는 어휘가 **러너 소스에 있는가**. 러너가 그 문면을 바꾸면
# 여기서 선다(래퍼의 판독이 조용히 공허해지는 길을 닫는다).
OP_LINES_KT=app/src/main/kotlin/bidvector/app/collection/OpeningCollectionLines.kt
OP_CAUSE_KT=procurement/src/main/kotlin/bidvector/procurement/Accounting.kt
[ -r "$OP_LINES_KT" ] && [ -r "$OP_CAUSE_KT" ] \
  || _die "개찰 러너의 줄·사유 자리를 읽지 못했다(${OP_LINES_KT} · ${OP_CAUSE_KT}) — 판정 불가" 2
OP_BUDGET_KT=procurement/src/main/kotlin/bidvector/procurement/CollectionCallLedger.kt
[ -r "$OP_BUDGET_KT" ] || _die "예산 한도 열거의 자리를 읽지 못했다(${OP_BUDGET_KT}) — 판정 불가" 2
_op_vocab_ok=1
grep -qF '"opening-collection halted ' "$OP_LINES_KT" || _op_vocab_ok=0
grep -qF 'truncation=${halt.truncationCause' "$OP_LINES_KT" || _op_vocab_ok=0
grep -qF 'budgetLimit=${halt.budgetLimit' "$OP_LINES_KT" || _op_vocab_ok=0
grep -qE '^[[:space:]]*data object AccessBlocked' "$OP_CAUSE_KT" || _op_vocab_ok=0
# `BudgetLimit` 의 **TOTAL 항목**이 그 열거에 있는가 — 래퍼가 그 글자로 영구 정지를 가른다.
grep -qE '^enum class BudgetLimit \{ *DAILY, *TOTAL *\}' "$OP_BUDGET_KT" || _op_vocab_ok=0
# 래퍼 쪽은 **합성과 인자**를 따로 본다 — 판독이 한 함수(`_opening_halted_with`)로 묶여 있고 사유는
# 인자로 온다. 합성만 보면 인자를 바꿔치우는 편집이 지나고, 인자만 보면 합성을 푸는 편집이 지난다.
grep -qF 'opening-collection halted .*${1}' tools/prod-opening-collection.sh || _op_vocab_ok=0
grep -qF "_opening_halted_with 'truncation=AccessBlocked'" tools/prod-opening-collection.sh || _op_vocab_ok=0
grep -qF "_opening_halted_with 'budgetLimit=TOTAL'" tools/prod-opening-collection.sh || _op_vocab_ok=0
# **앵커가 줄 머리 하나가 아니다** — 메시지 경계(`(^|: )`)로 걸려 있는가. 이것이 F1 의 되돌림을 문면에서도 잡는다.
grep -qF "_OPENING_MSG_ANCHOR='(^|: )'" tools/prod-opening-collection.sh || _op_vocab_ok=0
if [ "$_op_vocab_ok" = 1 ]; then
  _ok "개찰수집 — 래퍼가 읽는 어휘 여섯이 러너 소스에 있다(멈춤 줄의 머리 · truncation 칸 · budgetLimit 칸 · data object AccessBlocked · enum BudgetLimit{DAILY,TOTAL}) + 판독 앵커가 **메시지 경계**다 — 러너가 문면을 바꾸거나 앵커가 줄 머리로 되돌아가면 여기서 선다"
else
  _bad "개찰수집 — 래퍼의 차단 판독 어휘가 러너 소스와 어긋났다 — 그 판독은 조용히 공허해진다(래퍼의 grep 과 러너의 줄을 함께 고친다)"
fi
unset _op_vocab_ok

# ── 종료 코드 등식 — 러너 다섯과 래퍼의 번역이 겹치지 않는가 ───────────────────
_exit_code_equation_check 개찰수집 CollectionExitCode \
  app/src/main/kotlin/bidvector/app/collection/CollectionLines.kt tools/prod-opening-collection.sh
_exit_code_equation_check 개찰승격 CollectionExitCode \
  app/src/main/kotlin/bidvector/app/collection/CollectionLines.kt tools/prod-opening-promote.sh

# M17/17E — 탈퇴 파기. 러너 쪽 열거가 **제 파일에 산다**(`AccountPurgeExitCode`) — 다른 러너들이
# `*Lines.kt` 에 두는 것과 자리가 다를 뿐, 등식이 읽는 꼴은 같다.
_exit_code_equation_check 탈퇴파기 AccountPurgeExitCode \
  app/src/main/kotlin/bidvector/app/retention/AccountPurgeRunner.kt tools/prod-account-purge.sh

# ── 잠금 — 미룸(4) ↔ 전제 실패(3) ──────────────────────────────────────────────
_op_reset
# 승격의 미룸은 **수집이 그 자리를 만든 뒤**가 실제 꼴이다(수집이 잠금을 쥐고 도는 동안 승격 타이머가
# 발화한다). 그 자리를 세워 두고 재는 것이 그 꼴이고, 「자리가 없는데 잠금도 잡혔다」는 아래에서 따로 잰다.
install -d -m 2700 "$OP_BRANCH"; install -d -m 2770 "$OP_BRANCH/$OP_FIRST_WEEK"
_hold_lock "${BIDVECTOR_PROD_LOCK_DIR}/prod.${PROJ}.lock"
_run ./tools/prod-opening-collection.sh "${OP_COL_ARGS[@]}"
_expect_rc 4 "개찰수집 — 프로젝트 잠금이 잡혀 있으면 **미룬다**(4)"
_run ./tools/prod-opening-promote.sh "${OP_PROM_ARGS[@]}"
_expect_rc 4 "개찰승격 — 프로젝트 잠금이 잡혀 있으면 **미룬다**(4) — 수집이 도는 동안이 그 꼴이다"
_expect_no_log ' run --rm' "개찰승격 — 그 미룸이 일회 컨테이너 앞에서 끝난다"
_op_reset
_run ./tools/prod-opening-promote.sh "${OP_PROM_ARGS[@]}"
_expect_rc 4 "개찰승격 — 주 디렉터리가 **없고** 잠금도 잡혔으면 미룸(4)이 먼저다 — 수집이 그 자리를 만드는 중인 창이 그 꼴이고, 그것을 3(경보)으로 내면 매일 아침 거짓 경보가 온다"
install -d -m 2700 "$OP_BRANCH"; install -d -m 2770 "$OP_BRANCH/$OP_FIRST_WEEK"
_release_lock
_hold_lock "$T/state/.lock"
_run ./tools/prod-opening-collection.sh "${OP_COL_ARGS[@]}"
_expect_rc 4 "개찰수집 — 상태 디렉터리 잠금이 잡혀 있어도 **미룬다**(4)"
_release_lock
rm -f "$T/state/.lock"

# ── ⑥ 승격 — 주 디렉터리를 만들지 않는다 · 메모리 덮기는 그 호출에만 ──────────
_op_reset
_run ./tools/prod-opening-promote.sh "${OP_PROM_ARGS[@]}"
_expect_rc 3 "개찰승격 — 주 디렉터리가 없으면 전제 실패(3)다(수집이 먼저다)"
_expect_text '주 디렉터리가 없다' "개찰승격 — 그 문면이 순서를 말한다"
_expect_no_log ' run --rm' "개찰승격 — 그 거절이 compose run 앞에서 끝난다"
if [ -z "$(ls -A "$RSROOT" 2>/dev/null)" ]; then
  _ok "개찰승격 — 주 디렉터리가 없는 run 은 **만들지 않는다**(root 아래에 아무것도 남기지 않았다)"
else
  _bad "개찰승격 — 주 디렉터리가 없는 run 이 $(ls -A "$RSROOT" | tr '\n' ' ')를 만들었다"
fi
# 메모리 인자의 꼴 — 한도가 힙보다 커야 한다.
install -d -m 2700 "$OP_BRANCH"; install -d -m 2770 "$OP_BRANCH/$OP_FIRST_WEEK"
_op_reject ./tools/prod-opening-promote.sh '한도 ≤ 힙' \
  "${OP_PROM_BASE[@]}" --run-state-root "$RSROOT" --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L" \
  --promote-mem 3g --heap 3g
_expect_text '보다 크지 않다' "개찰승격 — 그 문면이 cgroup SIGKILL(137) 축을 말한다"
# 마지막 값은 **`-D` 조각을 힙 자리에 끼운 꼴**이다(cr r2 A-R2-6) — 그 글자가 들어오면 `_mem_mb` 가
# **run 앞에서** 끊는다는 양성이고, `-e` 값 등식의 음성(「통로에 `-D` 가 없다」)이 공허하지 않은 사유다.
for _m in 3 3gb x 0g '1g -Djdk.httpclient.HttpClient.log=all'; do
  _op_reject ./tools/prod-opening-promote.sh "--promote-mem ${_m}" \
    "${OP_PROM_BASE[@]}" --run-state-root "$RSROOT" --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L" \
    --promote-mem "$_m" --heap 1g
  _op_reject ./tools/prod-opening-promote.sh "--heap ${_m}" \
    "${OP_PROM_BASE[@]}" --run-state-root "$RSROOT" --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L" \
    --promote-mem 4g --heap "$_m"
done
unset _m
# 양성 — 주 디렉터리가 있으면 돈다. 그리고 **그 호출에만** 한도가 실린다.
_run ./tools/prod-opening-promote.sh "${OP_PROM_ARGS[@]}"
_expect_rc 0 "개찰승격 — 주 디렉터리가 있으면 승격한다"
_expect_log 'bidvector.opening-promote.mode=once' "개찰승격 — 러너를 일회 모드로 켠다"
_expect_log "bidvector.opening-promote.run-state-dir=${OP_IN_CONTAINER}" "개찰승격 — 컨테이너 안 경로는 **고정**이다"
_expect_log "-v ${RSROOT}/opening/${OP_FIRST_WEEK}:${OP_IN_CONTAINER}" "개찰승격 — 수집이 남긴 그 주 디렉터리를 붙인다"
_expect_log '-Xmx3g' "개찰승격 — 힙을 그 호출에 싣는다"
_expect_no_log 'ExitOnOutOfMemoryError' "개찰승격 — ExitOnOutOfMemoryError 를 **주지 않는다**(실측: OOM 이 종료 3 으로 나와 ALREADY_RUNNING 자리와 겹친다)"
_expect_no_log '--env-from-file' "개찰승격 — 서비스 키 env 를 주지 않는다(조달청을 부르지 않는다)"
_expect_log "--name ${PROJ}-app-run-opening-promote" "개찰승격 — 일회 컨테이너 이름이 이 갈래의 것이다"
_expect_log '-e SPRING_MAIN_WEB_APPLICATION_TYPE=none' "개찰승격 — 러너 run 은 HTTP 표면을 끈다(cr r1 A-L3)"
# **한도는 env 로 간다 — argv 가 아니다.** 그래서 가짜 docker 의 argv 에는 없어야 하고, 래퍼는 그 env 를
# 준 해석에서도 설정 표면이 같은지 **한 번 더** 본다(검사한 것 == 도는 것).
_expect_no_log 'BIDVECTOR_APP_MEM_LIMIT' "개찰승격 — 한도가 argv 에 실리지 않는다(compose 보간 통로다)"
_op_cfg_n="$(grep -cE '^docker compose .* config ' "$SHIM_LOG" || true)"
if [ "$_op_cfg_n" -ge 2 ]; then
  _ok "개찰승격 — compose 해석이 둘 이상이다 (${_op_cfg_n}) — 한도를 덮은 해석에서도 설정 표면을 본다"
else
  _bad "개찰승격 — compose 해석이 ${_op_cfg_n} 개다(한도를 덮은 해석의 표면 검사가 없다)"
fi
unset _op_cfg_n
# **덮기가 「그 호출에만」임을 잰다**(vr r1 F6). 앞 판은 「해석 둘」만 세어, 덮기를 **전역 export** 로
# 올리는 변이가 초록이었다(그러면 첫 해석도 덮인 env 로 돌아 「검사한 것 == 도는 것」이 공허해진다).
# 기대: 그 env 가 설정된 채로 불린 호출이 **정확히 둘** — 한도를 덮은 둘째 `config` 하나와 일회 `run`
# 하나. 전역 export 변이에서는 첫 `config` 가 더해져 셋이 되고 `config` 쪽이 둘이 된다.
_op_ml_total="$(grep -cE '^docker-memlimit-set ' "$SHIM_LOG" || true)"
_op_ml_cfg="$(grep -E '^docker-memlimit-set ' "$SHIM_LOG" | grep -cE ' config ' || true)"
_op_ml_run="$(grep -E '^docker-memlimit-set ' "$SHIM_LOG" | grep -cE ' run --rm ' || true)"
if [ "$_op_ml_total" = 2 ] && [ "$_op_ml_cfg" = 1 ] && [ "$_op_ml_run" = 1 ]; then
  _ok "개찰승격 — 메모리 한도 덮기가 **그 두 호출에만** 걸린다(설정된 채 불린 호출 2 = 덮은 해석 1 + 일회 run 1) — 전역 export 로 올리는 변이가 여기서 붉는다"
else
  _bad "개찰승격 — 한도 덮기가 샜다: 설정된 채 불린 호출 ${_op_ml_total}(config ${_op_ml_cfg} · run ${_op_ml_run}) — 기대는 2(1·1)다. 전역 export 면 첫 해석도 덮여 「검사한 것 == 도는 것」이 공허해진다"
fi
unset _op_ml_total _op_ml_cfg _op_ml_run

# ── host 여력 — 거절 갈래를 잰다(vr r1 F2) ─────────────────────────────────────
# 앞 판에는 이 축의 단언이 **한 줄도 없었다**(문면 0건) — 문턱을 0 으로 바꾸는 변이가 초록이었다.
# 양성은 위 run 들이 이미 든다(넉넉한 가짜로 돈다). 아래가 음성 셋이다.
_op_reset
install -d -m 2700 "$OP_BRANCH"; install -d -m 2770 "$OP_BRANCH/$OP_FIRST_WEEK"
_op_mem_reject() { # <이름> <가짜 meminfo> <기대 문면>
  local name="$1" file="$2" want="$3"
  : > "$SHIM_LOG"; RUN_RC=0
  BIDVECTOR_MEMINFO="$file" ./tools/prod-opening-promote.sh "${OP_PROM_ARGS[@]}" > "$T/out" 2> "$T/err" || RUN_RC=$?
  _expect_rc 3 "개찰승격 — host 여력 ${name}: 전제 실패(3)"
  _expect_text "$want" "개찰승격 — host 여력 ${name}: 그 문면이 그 축의 것이다"
  _expect_no_log ' run --rm' "개찰승격 — host 여력 ${name}: 그 거절이 compose run 앞에서 끝난다"
}
_op_mem_reject 'available 부족' "$OP_MEMINFO_LOWMEM" 'available 메모리가'
_op_mem_reject 'swap 여유 부족' "$OP_MEMINFO_LOWSWAP" 'swap 여유가'
_op_mem_reject '읽을 수 없는 자리' "$T/meminfo-nonexistent" '메모리 정보를 읽지 못했다'
# **여유분이 실제로 더해진다** — available(5120) > 한도(4096) 인데 문턱(6144)에 못 미쳐 거절이다.
# 여유분을 줄이는 변이는 이 한 점에서만 붉는다(위 둘은 방향만 재므로 초록이었다 — 변이로 쟀다).
_op_mem_reject '한도보다는 크고 여유 포함 문턱보다는 작다' "$OP_MEMINFO_TIGHT" 'available 메모리가'
# **문턱이 한도의 함수임을 잰다** — 같은 가짜에서 한도를 키우면 거절로 바뀐다(상수가 아니다).
: > "$SHIM_LOG"; RUN_RC=0
BIDVECTOR_MEMINFO="$OP_MEMINFO_LOWMEM" ./tools/prod-opening-promote.sh "${OP_PROM_BASE[@]}" \
  --run-state-root "$RSROOT" --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L" \
  --promote-mem 512m --heap 256m > "$T/out" 2> "$T/err" || RUN_RC=$?
_expect_rc 0 "개찰승격 — 같은 가짜(available 3072MB)에서 한도를 512m 로 낮추면 **통과**한다 — 문턱이 상수가 아니라 그 한도의 함수다(4g 에서는 바로 위가 거절이다)"
_op_reset
install -d -m 2700 "$OP_BRANCH"; install -d -m 2770 "$OP_BRANCH/$OP_FIRST_WEEK"

# ── 일회 run 의 `-e` **키 집합** 등식(cr r1 B-M1) ──────────────────────────────
# `_prod_config_surface_ok` 는 `docker compose config` 출력만 보고 `run -e` 는 그 밖이다 — 그래서
# 승격이 연 `JDK_JAVA_OPTIONS` 통로는 **어느 키 집합 등식에도 보이지 않았다.** 오늘은 값의 꼴이
# `_mem_mb` 로 묶여 `-D` 를 끼울 글자가 없지만(가드가 그 거절을 전건으로 잰다) 닫힘이 **국소적이고
# 열거**다. `-v` 를 계수로 잰 그 자리와 같은 꼴로 **집합**을 못박는다 — 새 `-e` 가 생기면 여기서 선다.
# **자기 run 을 먼저 돌린다** — 앞 절의 로그를 읽으면 그 절이 쓴 인자를 재게 된다(실측: 앞 절의 마지막
# run 은 `--heap 256m` 이라 아래 힙 단언이 엉뚱한 값을 찾았다).
_op_reset
install -d -m 2700 "$OP_BRANCH"; install -d -m 2770 "$OP_BRANCH/$OP_FIRST_WEEK"
: > "$SHIM_ARGV_LOG"
_run ./tools/prod-opening-promote.sh "${OP_PROM_ARGS[@]}"
_expect_rc 0 "개찰승격 — -e 키 집합을 재기 전 양성 run 이 선다"

_op_run_env_keys() { # <SHIM_LOG 에서 일회 run 줄의 `-e` 키 집합>
  grep -E '^docker compose .* run --rm ' "$SHIM_LOG" \
    | tr ' ' '\n' | grep -A1 -x -- '-e' | grep -v -x -- '-e' | grep -v '^--$' \
    | sed 's/=.*//' | LC_ALL=C sort -u | tr '\n' ' '
}
_op_run_env_set_check() { # <라벨> <기대 키 집합(정렬·공백 구분)>
  local label="$1" want="$2" got
  got="$(_op_run_env_keys)"
  if [ "$got" = "$want" ]; then
    _ok "${label} — 일회 run 의 -e 키 집합이 기대와 **정확히** 같다(${got}) — 새 통로가 생기면 여기서 선다"
  else
    _bad "${label} — 일회 run 의 -e 키 집합이 다르다: 받은 것 [${got}] · 기대 [${want}]. 새 -e 는 compose config 출력 밖이라 표면 등식이 보지 못한다 — 그 키가 무엇을 여는지 보고 이 기대를 갱신한다"
  fi
}
_op_run_env_set_check 개찰승격 'JDK_JAVA_OPTIONS SPRING_MAIN_WEB_APPLICATION_TYPE '

# **값도 집합 등식이다**(vr r2 G1 · cr r2 A-R2-6). 앞 판의 두 단언은 `$*` 줄을 읽어
# ⓐ `-e JDK_JAVA_OPTIONS=-Xmx3g` **접두 일치**(뒤에 무엇이 붙어도 맞는다)와 ⓑ `[^ ]*-D` **공백 앞까지**
# 만 보는 음성이었다 — 그래서 `-Xmx3g -XX:MaxRAMPercentage=90` 과 `-Xmx3g -Djdk.httpclient…` 가 **둘 다
# 초록**이었다(실측). 값은 한 argv 항목이므로 항목 경계를 보존한 기록에서 **전체**를 꺼내 집합으로 잰다.
# **다중 바이트 구분자는 `tr` 로 잇지 않는다**(vr r3 H3) — `tr` 의 치환은 바이트 단위라 `·`(0xC2 0xB7)의
# **첫 바이트만** 쓰고 깨진 UTF-8 을 낸다. 그러면 `grep` 이 가드 로그를 binary 로 보아 그 줄을 숨긴다
# (실측: `-a` 없이는 BAD 줄이 보이지 않았다). `awk` 의 `ORS` 는 바이트를 온전히 쓴다.
_op_join_us() { printf '%s' "$1" | awk 'BEGIN { ORS = "·" } { print }'; }
_op_run_env_values() { # 일회 run 호출들이 실은 `-e` 값의 전체 집합(한 줄에 한 값)
  awk 'BEGIN { RS = "== call ==\n" }
    {
      n = split($0, L, "\n"); isrun = 0
      for (i = 1; i <= n; i++) if (L[i] == "run") isrun = 1
      if (!isrun) next
      for (i = 1; i < n; i++) if (L[i] == "-e") print L[i + 1]
    }' "$SHIM_ARGV_LOG" | LC_ALL=C sort -u
}
_op_run_env_value_check() { # <라벨> <기대 값 집합(줄 단위·정렬)>
  local label="$1" want="$2" got
  got="$(_op_run_env_values)"
  if [ "$got" = "$want" ]; then
    _ok "${label} — 일회 run 의 -e **값** 집합이 기대와 정확히 같다($(_op_join_us "$got")) — 값 뒤에 조각이 붙는 꼴이 여기서 선다(접두 일치가 아니다)"
  else
    _bad "${label} — 일회 run 의 -e 값 집합이 다르다: 받은 것 [$(_op_join_us "$got")] · 기대 [$(_op_join_us "$want")]. JVM 옵션 통로에 조각이 붙으면(-D 한 개가 요청 URL 을 stderr 로 찍고 서비스 키는 질의 문자열에 실린다) 여기서 선다"
  fi
}
_op_run_env_value_check 개찰승격 "$(printf 'JDK_JAVA_OPTIONS=-Xmx%s\nSPRING_MAIN_WEB_APPLICATION_TYPE=none' "$OP_PROM_HEAP")"

# **수집 쪽에도 같은 두 등식**(cr r2 B-R2-2). 앞 판은 이 호출 자리가 **승격 하나**였다 — 그런데 서비스
# 키를 컨테이너까지 넘기는 쪽은 **수집**이고, 그쪽 일회 run 에 `-e JDK_JAVA_OPTIONS=-Djdk.httpclient…`
# 한 조각이 들어오면 JDK 가 요청 URL 을 stderr 로 찍어 서비스 키가 질의 문자열에 실린다.
# `_prod_jvm_env_log_free`(래퍼 **프로세스**의 env)도 `_prod_config_surface_ok`(`config` **출력**)도
# `run -e` 를 보지 못하므로, 둘 중 위험이 큰 쪽이 비어 있었다.
: > "$SHIM_ARGV_LOG"
_op_marker_case 0 0 yes
_op_run_env_set_check 개찰수집 'SPRING_MAIN_WEB_APPLICATION_TYPE '
_op_run_env_value_check 개찰수집 'SPRING_MAIN_WEB_APPLICATION_TYPE=none'

# **승격 표식은 「수집 완결 + 러너 0」 둘이 함께 선 뒤에만 선다.**
_op_promoted_case() { # <러너 종료 코드> <기대 래퍼 코드> <완결 표식 yes|no> <승격 표식 기대 yes|no>
  local rrc="$1" want="$2" complete="$3" expect="$4"
  _op_reset
  install -d -m 2700 "$OP_BRANCH"; install -d -m 2770 "$OP_BRANCH/$OP_FIRST_WEEK"
  if [ "$complete" = yes ]; then ( umask 077 && : > "$OP_BRANCH/${OP_FIRST_WEEK}.complete" ); fi
  : > "$SHIM_LOG"; RUN_RC=0
  SHIM_RUN_RC="$rrc" ./tools/prod-opening-promote.sh "${OP_PROM_ARGS[@]}" > "$T/out" 2> "$T/err" || RUN_RC=$?
  _expect_rc "$want" "개찰승격 — 러너 종료 ${rrc}(수집 완결 ${complete}) → 래퍼 ${want}"
  if [ "$expect" = yes ] && [ -e "$OP_BRANCH/${OP_FIRST_WEEK}.promoted" ]; then
    _ok "개찰승격 — 러너 ${rrc}·완결 ${complete}: 승격 표식이 선다"
  elif [ "$expect" = no ] && [ ! -e "$OP_BRANCH/${OP_FIRST_WEEK}.promoted" ]; then
    _ok "개찰승격 — 러너 ${rrc}·완결 ${complete}: 승격 표식이 **서지 않는다**"
  else
    _bad "개찰승격 — 러너 ${rrc}·완결 ${complete}: 표식 기대 ${expect} 인데 실제는 $([ -e "$OP_BRANCH/${OP_FIRST_WEEK}.promoted" ] && echo 있음 || echo 없음)"
  fi
}
_op_promoted_case 0 0 yes yes
# **기본이 아닌 meminfo 는 요약 줄에 흔적을 남긴다**(cr r2 B-R2-1) — 안전 문턱 하나가 셸 env 로 바뀌는
# 통로이고, 흔적이 없으면 그 run 의 판정을 journal 로 되짚을 수 없다. 이 가드의 모든 run 은 가짜
# meminfo 를 쓰므로 **그 자리가 양성**이다. 반대 갈래(기본값이면 적지 않는다)는 여기서 재지 않는다 —
# 재려면 실제 `/proc/meminfo` 를 읽어야 하고 그러면 가드가 다시 host 메모리에 기대게 된다(vr r1 F2 가
# 끊은 의존이다). 그 갈래가 잃는 것은 매 run 의 상수 한 칸이다.
_expect_text "meminfo ${OP_MEMINFO_OK}\(기본이 아니다\)" "개찰승격 — 기본이 아닌 meminfo 를 쓴 run 은 요약 줄에 그 경로를 남긴다"
# **승격의 일회 run 도 의사 TTY 를 주지 않는다**(cr r2 A-R2-2) — 이 래퍼는 출력을 판독하지 않지만 두
# 래퍼가 같은 꼴이어야 「검사한 것 == 도는 것」을 레인마다 따로 따지지 않는다.
_expect_log 'run --rm -T --no-deps' "개찰승격 — 일회 run 이 의사 TTY 를 주지 않는다(-T)"
# **수집이 아직 그 주를 돌고 있으면 세우지 않는다** — 내일 더 올릴 행이 있다.
_op_promoted_case 0 0 no no
_op_promoted_case 2 2 yes no
_op_promoted_case 1 1 yes no
_op_promoted_case 3 5 yes no
_op_promoted_case 4 6 yes no
_op_promoted_case 137 7 yes no
# **완결 판독이 「고른 주」의 것인가**(vr r1 F4-g) — 앞 판의 표식 사례는 전부 **첫 주**에서만 돌아,
# 판독을 `--first-week` 의 표식으로 바꾸는 변이가 초록이었다. 그 꼴의 결과는 「W41 완결 · W42 수집 중」에서
# W42 에 `.promoted` 가 서서 **W42 의 남은 승격이 영구히 빠지는** 것이다(위협 모델의 「반쪽 승격」).
#
# fixture: 첫 주는 완결 + 승격 끝(둘 다 표식) · **둘째 주는 수집 중**(자리만 있고 완결 표식 없음).
# 고르는 것은 둘째 주이고, 그 주는 완결이 아니므로 `.promoted` 가 **서지 않아야** 한다.
_op_reset
install -d -m 2700 "$OP_BRANCH"
install -d -m 2770 "$OP_BRANCH/$OP_FIRST_WEEK" "$OP_BRANCH/$OP_W42"
( umask 077 && : > "$OP_BRANCH/${OP_FIRST_WEEK}.complete" && : > "$OP_BRANCH/${OP_FIRST_WEEK}.promoted" )
: > "$SHIM_LOG"; RUN_RC=0
SHIM_RUN_RC=0 ./tools/prod-opening-promote.sh "${OP_PROM_ARGS[@]}" > "$T/out" 2> "$T/err" || RUN_RC=$?
_expect_rc 0 "개찰승격 — 첫 주가 끝났으면 둘째 주를 승격한다"
_expect_log "-v ${RSROOT}/opening/${OP_W42}:${OP_IN_CONTAINER}" "개찰승격 — 붙임이 **둘째 주**의 자리다"
if [ ! -e "$OP_BRANCH/${OP_W42}.promoted" ]; then
  _ok "개찰승격 — 둘째 주가 **수집 중**이므로 승격 표식이 서지 않는다 — 완결 판독이 「고른 주」의 것이다(첫 주 표식으로 바꾸는 변이가 여기서 붉는다)"
else
  _bad "개찰승격 — 둘째 주에 승격 표식이 섰다 — 완결 판독이 **첫 주**의 표식을 보고 있다. 그 꼴은 그 주의 남은 승격을 영구히 빠뜨린다(반쪽 승격)"
fi
_expect_text '수집이 아직 그 주를 돌고 있으므로' "개찰승격 — 그 문면이 「고른 주가 미완결」이라고 말한다"
_op_reset

# **승격 표식이 있으면 다음 주로 간다** — 그리고 그 주의 디렉터리가 없으면 전제 실패다(수집이 먼저다).
_op_reset
install -d -m 2700 "$OP_BRANCH"; install -d -m 2770 "$OP_BRANCH/$OP_FIRST_WEEK"
( umask 077 && : > "$OP_BRANCH/${OP_FIRST_WEEK}.promoted" )
_run ./tools/prod-opening-promote.sh "${OP_PROM_ARGS[@]}"
_expect_rc 3 "개찰승격 — 승격 표식이 있는 주는 건너뛰고 다음 주를 본다(그 자리가 없으면 3)"
_expect_text "${OP_W42}" "개찰승격 — 그 문면이 **다음 주**를 가리킨다"
install -d -m 2770 "$OP_BRANCH/$OP_W42"
_run ./tools/prod-opening-promote.sh "${OP_PROM_ARGS[@]}"
_expect_rc 0 "개찰승격 — 다음 주의 자리가 있으면 그 주를 승격한다"
_expect_log "-v ${RSROOT}/opening/${OP_W42}:${OP_IN_CONTAINER}" "개찰승격 — 붙임이 그 다음 주의 자리다"

echo "== 개찰 수집 — 상세 전 거르기 활성화(16A1b): 선행 공고 목록 · 여러 주 순회 · 절대 마감"
# M16/16A1b. 더해지는 축은 넷이다 —
#   D-1 **거르기는 인자로 켠다**. 꺼진 호출은 앞 판과 **argv 로 같다**(일회 run 의 argv 항목열 등식).
#   D-2 **켜진 호출은 그 주의 공고 목록을 먼저 받는다** — 새 갈래 · 주 잎 · 앞뒤 3 일 창 · 완결 표식 ·
#       선행이 완결되지 않으면 **개찰 run 0 회**(ⓐ).
#   D-3 **한 호출이 여러 주를 돈다** — 하루 몫을 시도 원장으로 재어 다음 주에 **넘긴다**(ⓒ) ·
#       원장을 읽지 못하면 한 주로 끝낸다(fail-closed).
#   ⓓ  **시간 상한은 주를 시작하기 전에** 선다 — 마감이 지난 뒤 뜬 실행은 호출 0 · 미룸 4.
#
# **argv 전체를 항목 단위로 맞댄다**(vr r3 H1 의 처방). `-e` 키·값 집합만 재던 앞 판은 같은 통로의 다른
# 철자(`--env`·`--env=`)와 둘째 `--env-from-file` 을 보지 못했다(실측 m4·m5·m7). 항목열 등식은 통로의
# 철자·개수·자리를 한 번에 닫고, **여러 run 이 도는 순회에서는 집합이 아니라 순서열**이어야 한다.
_op_run_argv_seq() { # `== call ==` 블록 가운데 **일회 run** 인 것만, 블록마다 한 줄(항목을 `\x1f` 로 이어)
  # `run --help`(플래그 지원 질의)도 `run` 항목을 담으므로 **빼야 한다** — 그 호출은 argv 가 셋이고
  # 러너를 부르지 않는다. 가르는 것은 `--help` 항목의 유무다.
  awk 'BEGIN { RS = "== call ==\n"; OFS = "" }
    {
      n = split($0, L, "\n"); isrun = 0; ishelp = 0
      for (i = 1; i <= n; i++) {
        if (L[i] == "run") isrun = 1
        if (L[i] == "--help") ishelp = 1
      }
      if (!isrun || ishelp) next
      out = ""
      for (i = 1; i < n; i++) if (L[i] != "") out = out (out == "" ? "" : "\x1f") L[i]
      print out
    }' "$SHIM_ARGV_LOG"
}
# 일회 run 의 **앞머리** — compose 파일 셋·프로젝트 이름·운영 env 는 `tools/prod-env.sh` 의 배열이
# 단일 출처다(여기서 베껴 적지 않는다). `docker` 는 argv[0] 이라 기록에 없고, 호출자가 `--project` 를
# 주므로 그 뒤에 `-p` 가 하나 더 붙는다. 이 앞머리까지 등식에 넣는 것이 H1 의 처방이다 —
# compose 파일 셋·프로젝트·env 파일이 바뀌는 편집도 한 자리에서 선다.
_op_run_argv_head() {
  local a
  for a in "${BIDVECTOR_PROD_COMPOSE[@]:1}" --env-file "$T/env/prod.env" -p "$PROJ"; do
    printf '%s\037' "$a"
  done
}
_op_argv_seq_check() { # <라벨> <기대 순서열(한 줄에 한 run · 항목은 \x1f)>
  local label="$1" want="$2" got
  got="$(_op_run_argv_seq)"
  if [ "$got" = "$want" ]; then
    _ok "${label} — 일회 run 의 argv **항목열**이 기대와 정확히 같다($(printf '%s' "$got" | grep -c '') 개 호출) — 통로의 철자·개수·자리가 한 자리에서 닫힌다"
  else
    # 항목 경계를 **보이게** 잇는다 — 공백으로 이으면 한 항목 안의 공백과 경계가 같아 보이고(`--pull never`
    # ↔ `--pull`·`never`) 틀린 기대를 눈으로 찾을 수 없다. `paste` 로 이어 다중 바이트가 깨지지 않게 한다.
    _bad "${label} — 일회 run 의 argv 항목열이 다르다. 받은 것:$(printf '\n%s' "$(printf '%s' "$got" | tr '\037' '|')")$(printf '\n기대:\n%s' "$(printf '%s' "$want" | tr '\037' '|')")"
  fi
}
# 기대 항목열을 **한 자리에서** 짓는다 — 손으로 두 번 적지 않는다(값이 갈리는 날이 온다).
_op_expect_opening_run() { # <주> <from> <to> <calls-per-day> <거르기 on|off>
  local week="$1" from="$2" to="$3" cpd="$4" pf="$5"
  _op_run_argv_head
  printf 'run\037--rm\037-T\037--no-deps\037--pull\037never\037--name\037%s-app-run-opening-collection' "$PROJ"
  printf '\037-v\037%s/opening/%s:%s' "$RSROOT" "$week" "$OP_IN_CONTAINER"
  printf '\037--env-from-file\037%s' "$KONEPSENV_REAL"
  printf '\037-e\037SPRING_MAIN_WEB_APPLICATION_TYPE=none\037app'
  printf '\037--bidvector.opening-collection.mode=once'
  printf '\037--bidvector.opening-collection.from=%s' "$from"
  printf '\037--bidvector.opening-collection.to=%s' "$to"
  printf '\037--bidvector.opening-collection.categories=construction,service'
  printf '\037--bidvector.opening-collection.sampling-seed=opening-week-%s' "$week"
  printf '\037--bidvector.opening-collection.sample-size=12000'
  printf '\037--bidvector.opening-collection.calls-per-day=%s' "$cpd"
  printf '\037--bidvector.opening-collection.calls-total=40000'
  printf '\037--bidvector.opening-collection.run-state-dir=%s' "$OP_IN_CONTAINER"
  [ "$pf" = off ] || printf '\037--bidvector.opening-collection.detail-prefilter=true'
  printf '\n'
}
_op_expect_notice_run() { # <주> <from> <to> <notice-calls-per-day>
  local week="$1" from="$2" to="$3" cpd="$4"
  _op_run_argv_head
  printf 'run\037--rm\037-T\037--no-deps\037--pull\037never\037--name\037%s-app-run-opening-notice-list' "$PROJ"
  printf '\037-v\037%s/opening-notice-list/%s:%s' "$RSROOT" "$week" "$OP_IN_CONTAINER"
  printf '\037--env-from-file\037%s' "$KONEPSENV_REAL"
  printf '\037-e\037SPRING_MAIN_WEB_APPLICATION_TYPE=none\037app'
  printf '\037--bidvector.collection.mode=once'
  printf '\037--bidvector.collection.from=%s' "$from"
  printf '\037--bidvector.collection.to=%s' "$to"
  printf '\037--bidvector.collection.categories=construction,service'
  printf '\037--bidvector.collection.calls-per-day=%s' "$cpd"
  printf '\037--bidvector.collection.calls-total=2000'
  printf '\037--bidvector.collection.run-state-dir=%s' "$OP_IN_CONTAINER"
  printf '\n'
}
# 래퍼가 넘기는 서비스 키 env 경로는 **해석된 실경로**다(`_prod_second_env_ok` 의 규율) — 기대도 그것을 쓴다.
KONEPSENV_REAL="$(readlink -f "$KONEPSENV")"

# ── D-1 꺼진 호출은 앞 판과 argv 로 같다 ───────────────────────────────────────
_op_reset
: > "$SHIM_ARGV_LOG"
_run ./tools/prod-opening-collection.sh "${OP_COL_ARGS[@]}"
_expect_rc 0 "개찰수집 — 거르기를 켜지 않은 호출은 그대로 돈다"
_op_argv_seq_check '개찰수집(거르기 꺼짐)' "$(_op_expect_opening_run "$OP_FIRST_WEEK" "$OP_W41_FROM" "$OP_W41_TO" 4000 off)"
_expect_no_log 'detail-prefilter' "개찰수집 — 꺼진 호출은 켜는 인자를 **싣지 않는다**(=false 도 아니다 — argv 가 앞 판과 같다)"
_expect_no_log 'bidvector.collection.mode=once' "개찰수집 — 꺼진 호출은 선행 공고 목록을 **부르지 않는다**"
# **주입한 「지금」은 요약 줄에 흔적을 남긴다**(승격 래퍼의 `BIDVECTOR_MEMINFO` 와 같은 축 · cr r2 B-R2-1).
# 그 env 는 운영 unit 이 주지 않고 호출자의 프로세스 env 로만 들어오지만, **마감 판정 하나가 셸 env 로
# 바뀌는** 통로다 — 가짜 시계로 시간을 잰 run 이 journald 에 아무 흔적을 남기지 않으면 나중에 그 run 의
# 판정을 되짚을 수 없다. 이 가드의 모든 run 이 그것을 주입하므로 **그 자리가 양성**이다. 반대 갈래
# (기본값이면 적지 않는다)는 재지 않는다 — 재려면 실제 시계로 돌아야 하고 그러면 가드가 호출된 시각에
# 답을 바꾼다(vr r1 F2 가 끊은 그 의존이다). 그 갈래가 잃는 것은 매 run 의 상수 한 칸이다.
_expect_text "지금 ${OP_NOW_0030}\(주입됨\)" "개찰수집 — 주입한 「지금」을 쓴 run 은 요약 줄에 그 값을 남긴다"
if [ ! -e "$OP_NOTICE_BRANCH" ]; then
  _ok "개찰수집 — 꺼진 호출은 선행 갈래 디렉터리를 만들지 않는다"
else
  _bad "개찰수집 — 꺼진 호출이 선행 갈래 디렉터리를 만들었다(${OP_NOTICE_BRANCH})"
fi

# ── D-2 켜진 호출 — 선행이 **먼저** 돈다 ──────────────────────────────────────
_op_reset
: > "$SHIM_ARGV_LOG"
_run ./tools/prod-opening-collection.sh "${OP_COL_PF_ARGS[@]}"
_expect_rc 0 "개찰수집 — 거르기를 켠 호출이 돈다"
_op_argv_seq_check '개찰수집(거르기 켜짐)' "$(
  _op_expect_notice_run "$OP_FIRST_WEEK" "$OP_W41_NOTICE_FROM" "$OP_W41_NOTICE_TO" 1000
  _op_expect_opening_run "$OP_FIRST_WEEK" "$OP_W41_FROM" "$OP_W41_TO" 4000 on
)" # 순서가 뜻을 갖는다 — 선행이 **첫** 호출이다
_op_nm="$(stat -c '%a' "$OP_NOTICE_BRANCH" 2>/dev/null || true)"
_op_nlm="$(stat -c '%a' "$OP_NOTICE_BRANCH/$OP_FIRST_WEEK" 2>/dev/null || true)"
if [ "$_op_nm" = 2700 ] && [ "$_op_nlm" = 2770 ]; then
  _ok "개찰수집 — 선행 갈래 2700 · 선행 주 2770 이다(공유 술어를 그대로 쓴다)"
else
  _bad "개찰수집 — 선행 갈래 ${_op_nm:-?} · 선행 주 ${_op_nlm:-?} 다(2700 · 2770 이어야 한다)"
fi
unset _op_nm _op_nlm
if [ -e "$OP_NOTICE_BRANCH/${OP_FIRST_WEEK}.complete" ]; then
  _ok "개찰수집 — 선행이 COMPLETE 로 끝나면 선행 완결 표식이 선다"
else
  _bad "개찰수집 — 선행 완결 표식이 서지 않았다(${OP_NOTICE_BRANCH}/${OP_FIRST_WEEK}.complete)"
fi
# **표식이 있으면 선행을 다시 받지 않는다** — 그 주의 공고 목록은 한 번이면 된다.
: > "$SHIM_ARGV_LOG"
rm -f "$OP_BRANCH/${OP_FIRST_WEEK}.complete"
_run ./tools/prod-opening-collection.sh "${OP_COL_PF_ARGS[@]}"
_expect_rc 0 "개찰수집 — 선행 표식이 있는 주도 개찰 수집은 이어 돈다"
_op_argv_seq_check '개찰수집(선행 표식 있음)' "$(_op_expect_opening_run "$OP_FIRST_WEEK" "$OP_W41_FROM" "$OP_W41_TO" 4000 on)"

# **ⓐ 선행이 완결되지 않으면 개찰을 돌지 않는다** — 거르기는 fail-open 이라 조용히 「거르지 않는 수집」이
# 되면 한도를 그대로 태운다. 그 조용함을 막는 자리다.
_op_prelude_case() { # <선행 러너 rc> <기대 래퍼 rc> [선행 stdout]
  local nrc="$1" want="$2" out="${3:-}"
  _op_reset
  : > "$SHIM_LOG"; : > "$SHIM_ARGV_LOG"; _shim_seq_reset; RUN_RC=0
  SHIM_RUN_RC_SEQ="$nrc 0" SHIM_RUN_STDOUT="$out" \
    ./tools/prod-opening-collection.sh "${OP_COL_PF_ARGS[@]}" > "$T/out" 2> "$T/err" || RUN_RC=$?
  _expect_rc "$want" "개찰수집 — 선행 러너 ${nrc} → 래퍼 ${want}"
  # **선행 단계의 요약 줄도 주입 흔적을 싣는다**(vr F-5) — 선행에서 끝난 run 은 개찰 요약 줄에 닿지 않는다.
  _expect_text "지금 ${OP_NOW_0030}\(주입됨\)" "개찰수집 — 선행 ${nrc}: 선행 요약 줄이 주입한 「지금」을 남긴다"
  _expect_no_log 'bidvector.opening-collection.mode=once' "개찰수집 — 선행 ${nrc}: 개찰 run 호출 0 회(ⓐ)"
  if [ ! -e "$OP_NOTICE_BRANCH/${OP_FIRST_WEEK}.complete" ]; then
    _ok "개찰수집 — 선행 ${nrc}: 선행 완결 표식이 **서지 않는다**"
  else
    _bad "개찰수집 — 선행 ${nrc}: 선행 완결 표식이 섰다(COMPLETE 가 아닌데 섰다)"
  fi
  if [ ! -e "$OP_BRANCH/${OP_FIRST_WEEK}.complete" ]; then
    _ok "개찰수집 — 선행 ${nrc}: 개찰 완결 표식도 서지 않는다"
  else
    _bad "개찰수집 — 선행 ${nrc}: 개찰 완결 표식이 섰다"
  fi
}
_op_prelude_case 1 1
_op_prelude_case 2 2
_op_prelude_case 3 5
_op_prelude_case 4 6
_op_prelude_case 125 7
# **선행의 차단·총 상한도 가른다** — 선행이 앞에 서면서 그 둘이 「매일의 정상 결말(2)」에 숨는 길이
# 새로 생겼다(앞 판은 개찰 run 이 401·403 을 받아 8 을 냈다). 공고 갈래의 멈춤 줄 어휘는 **다른 꼴**이다
# (`collection halted cause=<TruncationCause>`) — 아래 등식이 그 어휘를 러너 소스와 맞댄다.
OP_NOTICE_HALT_BLOCKED='collection halted cause=AccessBlocked date=2026-10-05 source=construction notAttempted=13'
OP_NOTICE_HALT_TOTAL='collection halted cause=BudgetExhausted(limit=TOTAL) date=2026-10-05 source=construction notAttempted=13'
OP_NOTICE_HALT_DAILY='collection halted cause=BudgetExhausted(limit=DAILY) date=2026-10-05 source=construction notAttempted=13'
_op_prelude_case 2 8 "${OP_LOG_PREFIX}${OP_NOTICE_HALT_BLOCKED}"
_op_prelude_case 2 9 "${OP_LOG_PREFIX}${OP_NOTICE_HALT_TOTAL}"
_op_prelude_case 2 2 "${OP_LOG_PREFIX}${OP_NOTICE_HALT_DAILY}"
# 접두 없는 꼴도 받는다(패턴이 바뀌는 날) · 메시지 **가운데**의 어휘는 맞추지 않는다(맨 부분 문자열 금지).
_op_prelude_case 2 8 "$OP_NOTICE_HALT_BLOCKED"
_op_prelude_case 2 2 "${OP_LOG_PREFIX}retry context from previous attempt reported ${OP_NOTICE_HALT_TOTAL} earlier"
# **선행 창의 미래 금지** — 일+3 이 오늘을 넘으면 러너가 기동 거부(1)로 끝나므로 래퍼가 **앞에서** 끊는다.
# L 하한 14 가 그것을 막지만(일+3 ≤ 일+14 ≤ 오늘) 그 전칭을 래퍼가 단언으로 들고 있는지를 잰다:
# L 을 하한 그대로(14) 둔 채 성숙 경계의 주(기준일 == 오늘)를 고르면 일+3 은 오늘보다 **11 일 이르다**.
_op_reset
: > "$SHIM_ARGV_LOG"
_run ./tools/prod-opening-collection.sh "${OP_COL_BASE[@]}" --run-state-root "$RSROOT" \
  --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L_EXACT" --sample-size 12000 \
  --categories construction,service --calls-per-day 4000 --calls-total 40000 \
  --notice-calls-per-day 1000 --notice-calls-total 2000 --detail-prefilter
_expect_rc 0 "개찰수집 — 성숙 경계의 주에서도 선행 창의 끝이 오늘을 넘지 않는다(L 하한이 그 전칭을 든다)"
_expect_log "bidvector.collection.to=${OP_W41_NOTICE_TO}" "개찰수집 — 선행 창의 끝이 일요일+3 이다"
_expect_log "bidvector.collection.from=${OP_W41_NOTICE_FROM}" "개찰수집 — 선행 창의 시작이 월요일−3 이다"

# **ⓕ 선행 갈래를 root 로 대는 꼴** — 갈래 이름 배열에 그 이름이 들었는가.
install -d -m 2700 "$OP_NOTICE_BRANCH" 2>/dev/null || true
_op_reject ./tools/prod-opening-collection.sh 'root 가 선행 갈래 디렉터리' \
  "${OP_COL_BASE[@]}" --run-state-root "$OP_NOTICE_BRANCH" --first-week "$OP_FIRST_WEEK" \
  --maturity-lag "$OP_L" --sample-size 12000 --categories construction --calls-per-day 4000 \
  --calls-total 40000 --notice-calls-per-day 1000 --notice-calls-total 2000
_expect_text '갈래 디렉터리를 가리킨다' "개찰수집 — root 가 선행 갈래면 그 축의 문면을 낸다(배열에 그 이름이 들었다)"
_op_reject ./tools/prod-opening-promote.sh 'root 가 선행 갈래 디렉터리' \
  "${OP_PROM_BASE[@]}" --run-state-root "$OP_NOTICE_BRANCH" --first-week "$OP_FIRST_WEEK" \
  --maturity-lag "$OP_L" --promote-mem 4g --heap 3g
_op_reset

# ── 선행 상한 인자의 꼴 — 개찰 상한과 같은 술어다 ─────────────────────────────
for _bad_n in 0 -1 031 ' ' x; do
  _op_reject ./tools/prod-opening-collection.sh "--notice-calls-per-day ${_bad_n}" \
    "${OP_COL_BASE[@]}" --run-state-root "$RSROOT" --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L" \
    --sample-size 12000 --categories construction --calls-per-day 4000 --calls-total 40000 \
    --notice-calls-per-day "$_bad_n" --notice-calls-total 2000
  _op_reject ./tools/prod-opening-collection.sh "--notice-calls-total ${_bad_n}" \
    "${OP_COL_BASE[@]}" --run-state-root "$RSROOT" --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L" \
    --sample-size 12000 --categories construction --calls-per-day 4000 --calls-total 40000 \
    --notice-calls-per-day 1000 --notice-calls-total "$_bad_n"
done
unset _bad_n
# 선행 상한 인자·마감이 **없으면** 전제 실패다 — **거르기를 켠 호출에서만**이다(cr r1 M-3). 꺼진 호출은
# 그 셋 없이 서야 한다(바로 위 「base unit 인자열」이 그 양성이다). 기본값을 지어내지 않는 규율은 켠
# 호출에서 그대로다 — 선행 상한을 지어내면 승인 범위 밖의 호출이 조용히 선다.
# 이 셋은 base 를 쓰지 않고 적는다 — base 가 그 값을 담으므로 base 로는 「없다」를 만들 수 없다.
OP_NOARG_BASE=(--env-file "$T/env/prod.env" --koneps-env-file "$KONEPSENV" --state-dir "$T/state" --project "$PROJ")
OP_NOARG_REST=(--run-state-root "$RSROOT" --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L" \
  --sample-size 12000 --categories construction --calls-per-day 4000 --calls-total 40000 --detail-prefilter)
_op_reject ./tools/prod-opening-collection.sh '켠 호출에 선행 상한 둘이 없다' \
  "${OP_NOARG_BASE[@]}" "${OP_NOARG_REST[@]}" --deadline "$OP_DEADLINE"
_op_reject ./tools/prod-opening-collection.sh '켠 호출에 선행 하루 상한만 없다' \
  "${OP_NOARG_BASE[@]}" "${OP_NOARG_REST[@]}" --deadline "$OP_DEADLINE" --notice-calls-total 2000
# **셋을 각각 잰다**(vr r2 F-3) — 「둘 다 없음」과 「하루만 없음」만 재면 **누적만 빠진** 갈래가 사각이다.
# 그 값이 빠지면 선행 러너가 빈 상한으로 기동 실패(1)하고 래퍼가 1 을 내 경보가 운다(조용하지 않다).
_op_reject ./tools/prod-opening-collection.sh '켠 호출에 선행 누적 상한만 없다' \
  "${OP_NOARG_BASE[@]}" "${OP_NOARG_REST[@]}" --deadline "$OP_DEADLINE" --notice-calls-per-day 1000
_op_reject ./tools/prod-opening-collection.sh '켠 호출에 마감이 없다' \
  "${OP_NOARG_BASE[@]}" "${OP_NOARG_REST[@]}" --notice-calls-per-day 1000 --notice-calls-total 2000

# ── ⓓ 시간 상한 — 주를 **시작하기 전에** 선다 ─────────────────────────────────
# 마감 꼴과 상한.
# **켠 호출로 잰다** — 꺼진 호출에서 빈 마감은 「마감 없음」이라 거절이 아니다(cr r1 M-3).
for _bad_d in 25:00 5:00 0500 x 05:60 ''; do
  _op_reject ./tools/prod-opening-collection.sh "--deadline ${_bad_d:-(빈 값)}" \
    "${OP_COL_PF_ARGS[@]}" --deadline "$_bad_d"
done
unset _bad_d
# **아침 사슬보다 늦은 마감은 받지 않는다** — 그 값이 들어오면 순회가 07:10 을 넘어 잠금을 쥔다.
_op_reject ./tools/prod-opening-collection.sh '아침 사슬보다 늦은 마감(08:00)' \
  "${OP_COL_PF_ARGS[@]}" --deadline 08:00
_expect_text '아침 사슬보다 늦다' "개찰수집 — 그 거절 문면이 아침 사슬 축의 것이다"
# **오탐 대조** — 사슬 바로 앞(06:59)은 받는다(그 거부가 「모든 늦은 값」을 막는 술어가 아니다).
_op_reset
_run ./tools/prod-opening-collection.sh "${OP_COL_ARGS[@]}" --deadline 06:59
_expect_no_text '아침 사슬보다 늦다' "개찰수집 — 사슬 바로 앞의 마감은 거절하지 않는다(상한이 열거가 아니라 비교다)"
_op_reset
# **마감이 지난 뒤 뜬 실행은 호출 0 · 미룸 4**(D-6 의 결정: 마감은 그 실행이 뜬 KST 날짜의 그 시각이다).
_op_time_case() { # <주입한 지금> <라벨> <인자 배열 이름> <기대 rc> <개찰 run 이 있어야 하는가 yes|no>
  local now="$1" label="$2" arrname="$3" want="$4" expect_run="$5"
  _op_reset
  : > "$SHIM_LOG"; : > "$SHIM_ARGV_LOG"; _shim_seq_reset; RUN_RC=0
  local -n _args="$arrname"
  BIDVECTOR_OPENING_NOW="$now" ./tools/prod-opening-collection.sh "${_args[@]}" \
    > "$T/out" 2> "$T/err" || RUN_RC=$?
  _expect_rc "$want" "개찰수집 — 시간 ${label}: 래퍼 ${want}"
  if [ "$expect_run" = no ]; then
    _expect_no_log ' run --rm' "개찰수집 — 시간 ${label}: 호출 0 회(판정이 주를 **시작하기 전**이다)"
    if [ -z "$(ls -A "$RSROOT" 2>/dev/null)" ]; then
      _ok "개찰수집 — 시간 ${label}: root 아래에 자리를 남기지 않았다"
    else
      _bad "개찰수집 — 시간 ${label}: root 아래에 $(ls -A "$RSROOT" | tr '\n' ' ')를 남겼다"
    fi
  else
    _expect_log 'bidvector.opening-collection.mode=once' "개찰수집 — 시간 ${label}: 그 주를 돈다"
  fi
}
_op_time_case "$OP_NOW_2350" '마감이 이미 지났다(23:50 · 마감은 그 날의 05:00)' OP_COL_PF_ARGS 4 no
_expect_text '마감' "개찰수집 — 그 결말의 문면이 마감 축의 것이다"
# **주입 「지금」의 흔적이 이 결말에도 남는다**(vr F-5) — 미룸 4 는 주입된 시계가 **직접 만든** 결말이다.
# 그 흔적이 개찰 요약 줄에만 있으면, 그 줄을 내지 못하고 끝난 run 의 판정을 journald 로 되짚을 수 없다.
_expect_text "지금 ${OP_NOW_2350}\(주입됨\)" "개찰수집 — 미룸 4 로 끝난 run 도 주입한 「지금」을 남긴다"
# **경계 둘** — 꺼진 호출은 02:40 에 돌고 02:50 에 미룬다(남은 4000 × 2 초 = 8000 초 → 경계 02:46:40).
_op_time_case "$OP_NOW_0240" '경계 안쪽(02:40 · 거르기 꺼짐)' OP_COL_ARGS 0 yes
_op_time_case "$OP_NOW_0250" '경계 바깥(02:50 · 거르기 꺼짐)' OP_COL_ARGS 4 no
# **켠 호출은 선행 몫 1000 이 더해져 경계가 앞선다**(10000 초 → 02:13:20) — 같은 02:40 에서 미룬다.
# 이 한 쌍이 「선행 몫이 판정에 든다」를 잰다(그 항을 빼는 변이가 여기서 붉는다).
_op_time_case "$OP_NOW_0240" '경계 바깥(02:40 · 거르기 켜짐 — 선행 몫이 더해진다)' OP_COL_PF_ARGS 4 no

# **base unit 의 인자열이 그대로 선다**(cr M-3 재현) — 반입이 트리를 이 release 로 옮긴 뒤 운영자가
# unit 을 바꾸기 **전에** 타이머가 발화하는 창이 있다. 새 인자 셋이 **무조건** 필수면 그 run 은 `exit 3`
# (사용법)이고, 그것은 D-1 의 「꺼진 호출은 지금과 같다」를 깬다. 그래서 선행 상한 둘과 마감은
# **거르기를 켠 호출에서만** 필수이고, 꺼진 호출에서 마감이 없으면 시간 판정이 없다(앞 판 거동).
_op_reset
: > "$SHIM_ARGV_LOG"
_run ./tools/prod-opening-collection.sh --env-file "$T/env/prod.env" --koneps-env-file "$KONEPSENV" \
  --state-dir "$T/state" --project "$PROJ" --run-state-root "$RSROOT" \
  --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L" --sample-size 12000 \
  --categories construction,service --calls-per-day 4000 --calls-total 40000
_expect_rc 0 "개찰수집 — base unit 의 인자열(새 인자 셋 없음)이 그대로 선다 — 반입과 unit 교체 사이의 창"
_op_argv_seq_check '개찰수집(base unit 인자열)' "$(_op_expect_opening_run "$OP_FIRST_WEEK" "$OP_W41_FROM" "$OP_W41_TO" 4000 off)"
_expect_no_log 'bidvector.collection.mode=once' "개찰수집 — 그 호출은 선행도 돌지 않는다"
# **원장이 읽히는 갈래도 잰다**(vr r2 F-1). 가짜 러너는 기본으로 원장을 쓰지 않으므로 위 단언은
# 「원장 못 읽음 → 한 주로 끝」 갈래에서만 서고, **그 갈래가 차이를 가린다**: 원장이 읽히면 앞 판은
# 한 주로 끝나는데 새 래퍼는 주가 `COMPLETE` 될 때마다 다음 성숙 주로 가고 **마감이 없어 시간 판정도
# 없다**. 순회는 **마감과 함께만** 서야 한다(그래야 「순회에는 언제나 시간 상한이 있다」가 구성이다).
_op_reset
: > "$SHIM_LOG"; : > "$SHIM_ARGV_LOG"; _shim_seq_reset; RUN_RC=0
SHIM_RUN_RC=0 SHIM_RUN_LEDGER_SEQ="100" ./tools/prod-opening-collection.sh \
  --env-file "$T/env/prod.env" --koneps-env-file "$KONEPSENV" --state-dir "$T/state" --project "$PROJ" \
  --run-state-root "$RSROOT" --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L" --sample-size 12000 \
  --categories construction,service --calls-per-day 4000 --calls-total 40000 > "$T/out" 2> "$T/err" || RUN_RC=$?
_expect_rc 0 "개찰수집 — base unit 인자열 · 원장이 읽힌다: exit 0"
_op_argv_seq_check '개찰수집(base unit 인자열 · 원장이 읽힌다)' "$(_op_expect_opening_run "$OP_FIRST_WEEK" "$OP_W41_FROM" "$OP_W41_TO" 4000 off)"
_expect_text '마감이 없어' "개찰수집 — 그 결말이 「마감이 없어 한 주로 끝낸다」고 말한다"
# **마감을 주면 꺼진 호출도 순회한다** — 마감이 순회의 전제이고, 그 전제를 준 호출은 시간 판정 아래에서
# 돈다. 이것이 의도임을 여기서 잠근다(둘째 주가 서는 것을 항목열로 잰다).
_op_reset
: > "$SHIM_LOG"; : > "$SHIM_ARGV_LOG"; _shim_seq_reset; RUN_RC=0
BIDVECTOR_OPENING_NOW="$OP_NOW_0030" SHIM_RUN_RC=0 SHIM_RUN_LEDGER_SEQ="2000 2000" \
  ./tools/prod-opening-collection.sh --env-file "$T/env/prod.env" --koneps-env-file "$KONEPSENV" \
  --state-dir "$T/state" --project "$PROJ" --deadline "$OP_DEADLINE" --run-state-root "$RSROOT" \
  --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L" --sample-size 12000 \
  --categories construction,service --calls-per-day 4000 --calls-total 40000 > "$T/out" 2> "$T/err" || RUN_RC=$?
_expect_rc 0 "개찰수집 — 꺼진 호출 + 마감: exit 0"
_op_argv_seq_check '개찰수집(꺼진 호출 + 마감 — 순회한다)' "$(
  _op_expect_opening_run "$OP_FIRST_WEEK" "$OP_W41_FROM" "$OP_W41_TO" 4000 off
  _op_expect_opening_run "$OP_W42" "$OP_W42_FROM" "$OP_W42_TO" 2000 off
)"
# 마감이 없으면 **시간 판정이 없다** — 마감이 지난 시각을 주입해도 돈다(앞 판 거동).
_op_reset
: > "$SHIM_LOG"; _shim_seq_reset; RUN_RC=0
BIDVECTOR_OPENING_NOW="$OP_NOW_2350" ./tools/prod-opening-collection.sh --env-file "$T/env/prod.env" \
  --koneps-env-file "$KONEPSENV" --state-dir "$T/state" --project "$PROJ" --run-state-root "$RSROOT" \
  --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L" --sample-size 12000 \
  --categories construction,service --calls-per-day 4000 --calls-total 40000 > "$T/out" 2> "$T/err" || RUN_RC=$?
_expect_rc 0 "개찰수집 — 마감 인자가 없으면 시간 판정이 없다(마감이 지난 시각을 주어도 돈다)"
_expect_log 'bidvector.opening-collection.mode=once' "개찰수집 — 그 호출은 그 주를 돈다"
_op_reset

# **경과 시간이 판정에 든다**(cr HIGH · vr F-1) — 판정이 「출발할 때 여유가 있었는가」가 아니라
# 「**지금** 여유가 있는가」여야 한다. 「지금」이 프로세스 시작 시각에 고정이면 남은 몫이 주마다 줄기만
# 하므로 **첫 주가 통과한 판정은 뒤의 어느 주에서도 통과한다** — 네 시간이 흘러도 래퍼는 출발 시각을
# 본다. 아래 한 쌍이 그 축이다: 같은 자리·같은 몫에서 **첫 주가 쓴 시간만** 다르다.
_op_elapsed_case() { # <첫 run 이 쓰는 초> <기대 개찰 run 수> <라벨>
  local sleep_s="$1" want_runs="$2" label="$3" got
  _op_reset
  : > "$SHIM_LOG"; : > "$SHIM_ARGV_LOG"; _shim_seq_reset; RUN_RC=0
  BIDVECTOR_OPENING_NOW="$OP_NOW_ELAPSED" SHIM_RUN_RC=0 SHIM_RUN_SLEEP="$sleep_s" SHIM_RUN_LEDGER_SEQ="5 10" \
    ./tools/prod-opening-collection.sh "${OP_COL_BASE[@]}" --run-state-root "$RSROOT" \
    --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L" --sample-size 12000 \
    --categories construction,service --calls-per-day 15 --calls-total 40000 \
    > "$T/out" 2> "$T/err" || RUN_RC=$?
  _expect_rc 0 "개찰수집 — 경과 ${label}: exit 0"
  got="$(command grep -c 'bidvector.opening-collection.mode=once' "$SHIM_LOG" || true)"
  if [ "$got" = "$want_runs" ]; then
    _ok "개찰수집 — 경과 ${label}: 개찰 run ${got} 회(기대 ${want_runs})"
  else
    _bad "개찰수집 — 경과 ${label}: 개찰 run ${got} 회인데 기대는 ${want_runs} 다 — 첫 주가 쓴 시간이 둘째 주 판정에 **들지 않는다**(「지금」이 출발 시각에 고정이면 남은 몫이 줄기만 해 판정이 늘 다시 통과한다)"
  fi
}
# 음성 — 아무 시간도 쓰지 않으면 둘째 주가 선다(남은 몫 9 × 2 초 = 18 ≤ 30).
_op_elapsed_case 0 2 '0 초(둘째 주가 선다 — 예산이 거기서 닫힌다)'
# 양성 — 첫 주가 13 초를 쓰면 둘째 주가 서지 못한다(available 17 < 필요 18).
_op_elapsed_case "$OP_ELAPSED_SLEEP" 1 "${OP_ELAPSED_SLEEP} 초(둘째 주가 서지 못한다)"
_op_reset

# **남은 몫이 0 이면 시간 판정이 마감 갈래로 가지 않는다**(cr r2 L-2) — 순서가 「시간 → 예산」이라
# `need = 0` 일 때도 시간 판정이 먼저 서고, 마감이 이미 지났으면 **음수가 든 문면**이 나온다
# (「마감까지 -N 분 남았는데 남은 몫 0 호출은 약 0 분이 든다」). `exit 0` 이라 해는 없지만 운영자가
# 읽는 줄이고 §15.9 의 분류가 「하루 몫」이 아니라 「마감」으로 간다.
# 자리: 마감 10 초 전에서 하루 상한 2 를 모두 쓰고(원장 `2`) 첫 주가 15 초를 써 마감을 넘긴다.
_op_reset
: > "$SHIM_LOG"; : > "$SHIM_ARGV_LOG"; _shim_seq_reset; RUN_RC=0
BIDVECTOR_OPENING_NOW="$(_op_now_at 04:59:50)" SHIM_RUN_RC=0 SHIM_RUN_SLEEP=15 SHIM_RUN_LEDGER_SEQ="2" \
  ./tools/prod-opening-collection.sh "${OP_COL_BASE[@]}" --run-state-root "$RSROOT" \
  --first-week "$OP_FIRST_WEEK" --maturity-lag "$OP_L" --sample-size 12000 \
  --categories construction,service --calls-per-day 2 --calls-total 40000 \
  > "$T/out" 2> "$T/err" || RUN_RC=$?
_expect_rc 0 "개찰수집 — 남은 몫 0 + 마감 경과: exit 0"
_expect_text '하루 몫이' "개찰수집 — 남은 몫 0 이면 **하루 몫** 갈래로 끝낸다(마감 갈래가 아니다)"
_expect_no_text '까지 -[0-9]' "개찰수집 — 그 문면에 **음수 분**이 없다"
_op_reset

# ── D-3 여러 주 순회 — 상한 넘기기와 fail-closed ───────────────────────────────
# **원장을 읽지 못하면 한 주로 끝낸다.** 가짜 러너는 원장을 쓰지 않으므로 이 갈래가 기본이다.
_op_reset
: > "$SHIM_ARGV_LOG"
_shim_seq_reset
: > "$SHIM_LOG"; RUN_RC=0
SHIM_RUN_RC=0 ./tools/prod-opening-collection.sh "${OP_COL_ARGS[@]}" > "$T/out" 2> "$T/err" || RUN_RC=$?
_expect_rc 0 "개찰수집 — 원장을 읽지 못하면 그 주로 끝낸다(exit 0)"
_op_argv_seq_check '개찰수집(원장 없음 — 한 주)' "$(_op_expect_opening_run "$OP_FIRST_WEEK" "$OP_W41_FROM" "$OP_W41_TO" 4000 off)"
_expect_text '원장' "개찰수집 — 그 결말이 사유를 한 줄로 말한다(다음 주로 가지 않은 이유)"
if [ -e "$OP_BRANCH/${OP_FIRST_WEEK}.complete" ] && [ ! -e "$OP_BRANCH/${OP_W42}.complete" ]; then
  _ok "개찰수집 — 원장을 못 읽은 run 은 첫 주의 표식만 세운다(둘째 주로 가지 않았다)"
else
  _bad "개찰수집 — 원장을 못 읽었는데 표식이 $(ls -A "$OP_BRANCH" | tr '\n' ' ') 다"
fi
# **원장이 있으면 다음 주로 간다 — 그리고 둘째 주의 하루 몫이 첫 주 사용분만큼 줄어 있다**(ⓒ).
# 첫 주: 선행 100 · 개찰 3000 → 둘째 주의 인자는 선행 900 · 개찰 1000 이다.
_op_reset
: > "$SHIM_ARGV_LOG"
_shim_seq_reset
: > "$SHIM_LOG"; RUN_RC=0
SHIM_RUN_RC=0 SHIM_RUN_LEDGER_SEQ="100 3000 900 1000" \
  ./tools/prod-opening-collection.sh "${OP_COL_PF_ARGS[@]}" > "$T/out" 2> "$T/err" || RUN_RC=$?
_expect_rc 0 "개찰수집 — 한 호출이 여러 주를 돈다(상한이 닫을 때까지)"
_op_argv_seq_check '개찰수집(여러 주 · 상한 넘기기)' "$(
  _op_expect_notice_run "$OP_FIRST_WEEK" "$OP_W41_NOTICE_FROM" "$OP_W41_NOTICE_TO" 1000
  _op_expect_opening_run "$OP_FIRST_WEEK" "$OP_W41_FROM" "$OP_W41_TO" 4000 on
  _op_expect_notice_run "$OP_W42" "$OP_W42_NOTICE_FROM" "$OP_W42_NOTICE_TO" 900
  _op_expect_opening_run "$OP_W42" "$OP_W42_FROM" "$OP_W42_TO" 1000 on
)"
if [ -e "$OP_BRANCH/${OP_FIRST_WEEK}.complete" ] && [ -e "$OP_BRANCH/${OP_W42}.complete" ]; then
  _ok "개찰수집 — 순회가 도는 주마다 완결 표식을 세운다"
else
  _bad "개찰수집 — 순회의 표식이 $(ls -A "$OP_BRANCH" | tr '\n' ' ') 다(두 주 모두 서야 한다)"
fi
# **순회 중의 `2` 는 그 자리에서 끝난다** — 쿼터는 키 단위라 다음 주도 즉시 멈춘다.
_op_reset
: > "$SHIM_ARGV_LOG"
_shim_seq_reset
: > "$SHIM_LOG"; RUN_RC=0
SHIM_RUN_RC_SEQ="0 0 0 2" SHIM_RUN_LEDGER_SEQ="100 3000 100 100" \
  ./tools/prod-opening-collection.sh "${OP_COL_PF_ARGS[@]}" > "$T/out" 2> "$T/err" || RUN_RC=$?
_expect_rc 2 "개찰수집 — 둘째 주가 상한·쿼터로 멈추면 그 자리에서 끝낸다(2)"
if [ -e "$OP_BRANCH/${OP_FIRST_WEEK}.complete" ] && [ ! -e "$OP_BRANCH/${OP_W42}.complete" ]; then
  _ok "개찰수집 — 멈춘 주의 표식은 서지 않고 앞 주의 표식은 남는다"
else
  _bad "개찰수집 — 멈춘 뒤의 표식이 $(ls -A "$OP_BRANCH" | tr '\n' ' ') 다"
fi
# **남은 몫이 0 이면 다음 주를 시작하지 않는다** — 첫 주가 하루 상한을 다 썼다(러너는 상한 0 을 기동
# 실패로 보고 래퍼의 정규식도 1 이상만 받는다 — 0 을 넘기는 변이가 여기서 붉는다).
_op_reset
: > "$SHIM_ARGV_LOG"
_shim_seq_reset
: > "$SHIM_LOG"; RUN_RC=0
SHIM_RUN_RC=0 SHIM_RUN_LEDGER_SEQ="1000 4000" \
  ./tools/prod-opening-collection.sh "${OP_COL_PF_ARGS[@]}" > "$T/out" 2> "$T/err" || RUN_RC=$?
_expect_rc 0 "개찰수집 — 하루 몫을 다 쓰면 다음 주를 시작하지 않는다(exit 0)"
_op_argv_seq_check '개찰수집(남은 몫 0)' "$(
  _op_expect_notice_run "$OP_FIRST_WEEK" "$OP_W41_NOTICE_FROM" "$OP_W41_NOTICE_TO" 1000
  _op_expect_opening_run "$OP_FIRST_WEEK" "$OP_W41_FROM" "$OP_W41_TO" 4000 on
)"
# **둘째 주 앞에서 시간 여유가 없으면 둘째 주를 시작하지 않는다 — 그래도 exit 0 이다**(ⓓ).
#
# 「지금」이 주입돼 고정이면 남은 몫은 주마다 **줄기만** 하므로 첫 주가 통과한 판정은 둘째 주에서 다시
# 통과한다 — 그 축만으로는 이 갈래를 잴 수 없다. 가르는 것은 **선행 몫**이다: 첫 주는 선행 표식이 있어
# 그 몫이 판정에 들지 않고(4000 → 8000 초 → 02:40 통과), 둘째 주는 표식이 없어 선행 1000 이 더해진다
# (3999+1000 → 9998 초 → 02:40 에서 05:26 → 미룸). 판정이 「돌 단계의 몫」을 보는 것이 그 차이다.
_op_reset
install -d -m 2700 "$OP_NOTICE_BRANCH"
( umask 077 && : > "$OP_NOTICE_BRANCH/${OP_FIRST_WEEK}.complete" )
: > "$SHIM_ARGV_LOG"
_shim_seq_reset
: > "$SHIM_LOG"; RUN_RC=0
BIDVECTOR_OPENING_NOW="$OP_NOW_0240" SHIM_RUN_RC=0 SHIM_RUN_LEDGER_SEQ="1" \
  ./tools/prod-opening-collection.sh "${OP_COL_PF_ARGS[@]}" > "$T/out" 2> "$T/err" || RUN_RC=$?
_expect_rc 0 "개찰수집 — 앞 주를 받은 뒤 시간이 모자라면 **exit 0** 이다(미룸 4 가 아니다 — 일은 했다)"
_op_argv_seq_check '개찰수집(둘째 주 앞에서 시간 부족)' "$(_op_expect_opening_run "$OP_FIRST_WEEK" "$OP_W41_FROM" "$OP_W41_TO" 4000 on)"
_expect_text "다음 주 ${OP_W42}" "개찰수집 — 그 문면이 멈춘 자리와 다음 주기로 넘긴 주를 말한다"
_op_reset

# **두 예산을 갈라 잰다**(vr F-2) — 앞 판의 열 하나(`100 3000 900 1000`)는 둘째 주 뒤에 **두 예산을
# 동시에** 0 으로 만들어, 한 예산의 누적 제거(W2·W2b)와 한 정지절 제거(W17·W18)가 서로 가렸다. 아래
# 두 열은 **한 예산만** 닫는다 — 그래서 각 변이가 자기 자리에서 붉는다.
#
# ⓐ 개찰 몫만 닫힌다: 개찰 2000·2000(누적 4000 = 상한) · 선행 1·1(누적 2 — 멀다).
_op_budget_case() { # <라벨> <원장 열> <기대 항목열>
  local label="$1" seq="$2" want="$3"
  _op_reset
  : > "$SHIM_LOG"; : > "$SHIM_ARGV_LOG"; _shim_seq_reset; RUN_RC=0
  SHIM_RUN_RC=0 SHIM_RUN_LEDGER_SEQ="$seq" \
    ./tools/prod-opening-collection.sh "${OP_COL_PF_ARGS[@]}" > "$T/out" 2> "$T/err" || RUN_RC=$?
  _expect_rc 0 "개찰수집 — 예산 가름 ${label}: exit 0"
  _op_argv_seq_check "개찰수집(예산 가름 ${label})" "$want"
}
_op_budget_case '개찰 몫만 닫힌다' "1 2000 1 2000" "$(
  _op_expect_notice_run "$OP_FIRST_WEEK" "$OP_W41_NOTICE_FROM" "$OP_W41_NOTICE_TO" 1000
  _op_expect_opening_run "$OP_FIRST_WEEK" "$OP_W41_FROM" "$OP_W41_TO" 4000 on
  _op_expect_notice_run "$OP_W42" "$OP_W42_NOTICE_FROM" "$OP_W42_NOTICE_TO" 999
  _op_expect_opening_run "$OP_W42" "$OP_W42_FROM" "$OP_W42_TO" 2000 on
)"
# ⓑ 선행 몫만 닫힌다: 선행 500·500(누적 1000 = 상한) · 개찰 1·1(누적 2 — 멀다).
_op_budget_case '선행 몫만 닫힌다' "500 1 500 1" "$(
  _op_expect_notice_run "$OP_FIRST_WEEK" "$OP_W41_NOTICE_FROM" "$OP_W41_NOTICE_TO" 1000
  _op_expect_opening_run "$OP_FIRST_WEEK" "$OP_W41_FROM" "$OP_W41_TO" 4000 on
  _op_expect_notice_run "$OP_W42" "$OP_W42_NOTICE_FROM" "$OP_W42_NOTICE_TO" 500
  _op_expect_opening_run "$OP_W42" "$OP_W42_FROM" "$OP_W42_TO" 3999 on
)"

# **찢어진 끝 줄은 한 호출 더 센다**(vr F-6) — `fromjson?` 가 그 줄을 흘리므로 보정이 없으면 **덜**
# 센다. 상한은 덜 세는 쪽이 아니라 **더 세는 쪽**으로 틀려야 한다(러너의 `tornLines` 와 같은 방향).
# 첫 주가 온전한 줄 하나 + 찢어진 조각 하나를 남기면 둘째 주의 몫은 4000−2 다(보정이 없으면 4000−1).
#
# **단언은 항목열이어야 한다** — 「어딘가에 `=3998` 이 있다」로 재면 보정이 없는 판에서도 순회가 더 돌아
# 셋째 주에서 같은 수를 낸다(실측: 그 꼴로는 변이가 초록이었다). 자리에 묶어 재고, 선행 몫이 둘째 주에서
# 닫히게 해 순회를 **둘째 주에서 끝낸다**.
_op_reset
: > "$SHIM_LOG"; : > "$SHIM_ARGV_LOG"; _shim_seq_reset; RUN_RC=0
SHIM_RUN_RC=0 SHIM_RUN_LEDGER_SEQ="1 1 999 1" SHIM_RUN_LEDGER_TORN="2" \
  ./tools/prod-opening-collection.sh "${OP_COL_PF_ARGS[@]}" > "$T/out" 2> "$T/err" || RUN_RC=$?
_expect_rc 0 "개찰수집 — 찢어진 끝 줄: exit 0"
_op_argv_seq_check '개찰수집(찢어진 끝 줄 — 둘째 주의 몫이 4000−2)' "$(
  _op_expect_notice_run "$OP_FIRST_WEEK" "$OP_W41_NOTICE_FROM" "$OP_W41_NOTICE_TO" 1000
  _op_expect_opening_run "$OP_FIRST_WEEK" "$OP_W41_FROM" "$OP_W41_TO" 4000 on
  _op_expect_notice_run "$OP_W42" "$OP_W42_NOTICE_FROM" "$OP_W42_NOTICE_TO" 999
  _op_expect_opening_run "$OP_W42" "$OP_W42_FROM" "$OP_W42_TO" 3998 on
)"
_op_reset

# **선행 이름 충돌 검사가 선다**(vr F-4) — 이름 조회를 **그 이름에만** 답하게 해 앞 검사에 가리지 않는다.
_op_reset
: > "$SHIM_LOG"; RUN_RC=0
SHIM_PS_NAME_HIT=deadbeefcafe SHIM_PS_NAME_ONLY=opening-notice-list \
  ./tools/prod-opening-collection.sh "${OP_COL_PF_ARGS[@]}" > "$T/out" 2> "$T/err" || RUN_RC=$?
_expect_rc 3 "개찰수집 — **선행** 일회 이름이 전역에서 이미 쓰이면 수집하지 않는다(개찰 이름은 비어 있다)"
_expect_text 'opening-notice-list' "개찰수집 — 그 거절 문면이 **선행** 이름을 가리킨다"
_expect_no_log ' run --rm' "개찰수집 — 그 거절이 compose run 앞에서 끝난다"
_op_reset

# **순회 종료 조건은 「그 주에 선행이 필요한가」를 본다**(cr LOW) — 선행 몫이 0 이어도 다음 주의 선행
# 표식이 이미 있으면 그 주는 선행 호출이 필요 없다. 그 주를 받지 않고 멈추면 받을 수 있었던 한 주를 잃는다.
_op_reset
install -d -m 2700 "$OP_NOTICE_BRANCH"
( umask 077 && : > "$OP_NOTICE_BRANCH/${OP_W42}.complete" )
: > "$SHIM_LOG"; : > "$SHIM_ARGV_LOG"; _shim_seq_reset; RUN_RC=0
SHIM_RUN_RC=0 SHIM_RUN_LEDGER_SEQ="1000 1 1" \
  ./tools/prod-opening-collection.sh "${OP_COL_PF_ARGS[@]}" > "$T/out" 2> "$T/err" || RUN_RC=$?
_expect_rc 0 "개찰수집 — 선행 몫 0: exit 0"
_op_argv_seq_check '개찰수집(선행 몫 0 · 다음 주는 선행이 끝나 있다)' "$(
  _op_expect_notice_run "$OP_FIRST_WEEK" "$OP_W41_NOTICE_FROM" "$OP_W41_NOTICE_TO" 1000
  _op_expect_opening_run "$OP_FIRST_WEEK" "$OP_W41_FROM" "$OP_W41_TO" 4000 on
  _op_expect_opening_run "$OP_W42" "$OP_W42_FROM" "$OP_W42_TO" 3999 on
)"
_op_reset

# ── 승격 — 여러 주가 한 날 완결될 때 **가장 이른 미승격 주**부터 고른다(기존 거동의 측정) ─────
# 승격 래퍼는 이 slice 에서 **고치지 않는다**(계약 갱신 ①) — D-3 의 「승격도 모든 주」를 거둔 대신,
# 그 하루 지연이 **순서를 잃지 않는다**는 것을 여기서 잰다. 둘이 한 날 완결돼도 승격은 W41 → W42 다.
_op_reset
install -d -m 2700 "$OP_BRANCH"
install -d -m 2770 "$OP_BRANCH/$OP_FIRST_WEEK" "$OP_BRANCH/$OP_W42"
( umask 077 && : > "$OP_BRANCH/${OP_FIRST_WEEK}.complete" && : > "$OP_BRANCH/${OP_W42}.complete" )
: > "$SHIM_LOG"; RUN_RC=0
SHIM_RUN_RC=0 ./tools/prod-opening-promote.sh "${OP_PROM_ARGS[@]}" > "$T/out" 2> "$T/err" || RUN_RC=$?
_expect_rc 0 "개찰승격 — 두 주가 한 날 완결돼도 승격한다"
_expect_log "-v ${RSROOT}/opening/${OP_FIRST_WEEK}:${OP_IN_CONTAINER}" "개찰승격 — **가장 이른** 미승격 주(W41)를 먼저 고른다"
_expect_no_log "-v ${RSROOT}/opening/${OP_W42}:${OP_IN_CONTAINER}" "개찰승격 — 한 호출은 한 주만 돈다(하루 지연은 수용한 값이다)"
: > "$SHIM_LOG"; RUN_RC=0
SHIM_RUN_RC=0 ./tools/prod-opening-promote.sh "${OP_PROM_ARGS[@]}" > "$T/out" 2> "$T/err" || RUN_RC=$?
_expect_rc 0 "개찰승격 — 다음 호출이 둘째 주를 승격한다"
_expect_log "-v ${RSROOT}/opening/${OP_W42}:${OP_IN_CONTAINER}" "개찰승격 — 그 주가 W42 다(순서를 잃지 않는다 — 하루 늦을 뿐이다)"
_op_reset

# ── 선행의 멈춤 어휘가 **공고 러너 소스에 있다** ───────────────────────────────
# 개찰 쪽과 같은 규율(문면 의존을 등식으로 잠근다) — 공고 갈래의 멈춤 줄은 꼴이 **다르다**.
OP_NOTICE_LINES_KT=app/src/main/kotlin/bidvector/app/collection/CollectionLines.kt
[ -r "$OP_NOTICE_LINES_KT" ] || _die "공고 러너의 줄 자리를 읽지 못했다(${OP_NOTICE_LINES_KT}) — 판정 불가" 2
_op_nvocab_ok=1
grep -qF '"collection halted cause=' "$OP_NOTICE_LINES_KT" || _op_nvocab_ok=0
grep -qE '^[[:space:]]*data class BudgetExhausted' procurement/src/main/kotlin/bidvector/procurement/Accounting.kt || _op_nvocab_ok=0
grep -qE '^[[:space:]]*val limit: BudgetLimit,' procurement/src/main/kotlin/bidvector/procurement/Accounting.kt || _op_nvocab_ok=0
grep -qF "_notice_halted_with 'cause=AccessBlocked'" tools/prod-opening-collection.sh || _op_nvocab_ok=0
# 총 상한은 `BudgetExhausted(limit=TOTAL)` 이고 하루 상한은 `(limit=DAILY)` 다 — 괄호를 `.` 로 받아
# 탈출 문자를 문면에서 없앤다(이 등식이 축어 비교이므로 그쪽이 읽기도, 맞추기도 쉽다).
grep -qF "_notice_halted_with 'cause=BudgetExhausted.limit=TOTAL.'" tools/prod-opening-collection.sh || _op_nvocab_ok=0
grep -qF "_NOTICE_HALT_LINE_HEAD='collection halted '" tools/prod-opening-collection.sh || _op_nvocab_ok=0
if [ "$_op_nvocab_ok" = 1 ]; then
  _ok "개찰수집 — 선행의 차단·총 상한 판독 어휘가 **공고 러너 소스**에 있다(멈춤 줄의 머리 · data class BudgetExhausted(limit) · 래퍼의 두 인자) — 공고 러너가 문면을 바꾸면 여기서 선다"
else
  _bad "개찰수집 — 선행의 멈춤 판독 어휘가 공고 러너 소스와 어긋났다 — 그 판독은 조용히 공허해지고 차단이 「매일의 정상 결말」에 숨는다"
fi
unset _op_nvocab_ok

# ── 신호 — 각자의 일회 컨테이너만 치운다 ───────────────────────────────────────
_op_reset
install -d -m 2700 "$OP_BRANCH"; install -d -m 2770 "$OP_BRANCH/$OP_FIRST_WEEK"
SIG_SCRIPT=./tools/prod-opening-collection.sh
SIG_ONEOFF_SUFFIX=opening-collection
SIG_ARGS=("${OP_COL_ARGS[@]}")
_signal_case TERM 143
_signal_case HUP 129
# **거르기를 켠 호출의 첫 단계는 선행이다**(M16/16A1b) — 그 단계에서 신호를 받으면 trap 이 치우는 것은
# **선행의** 일회 컨테이너 하나다(개찰 쪽 이름을 함께 지우면 돌지도 않은 컨테이너에 `rm` 을 친다).
_op_reset
install -d -m 2700 "$OP_BRANCH"; install -d -m 2770 "$OP_BRANCH/$OP_FIRST_WEEK"
SIG_ONEOFF_SUFFIX=opening-notice-list
SIG_ARGS=("${OP_COL_PF_ARGS[@]}")
_signal_case TERM 143
_signal_case HUP 129
_op_reset
install -d -m 2700 "$OP_BRANCH"; install -d -m 2770 "$OP_BRANCH/$OP_FIRST_WEEK"
SIG_SCRIPT=./tools/prod-opening-promote.sh
SIG_ONEOFF_SUFFIX=opening-promote
SIG_ARGS=("${OP_PROM_ARGS[@]}")
_signal_case TERM 143
_signal_case HUP 129
_op_reset
rm -rf "${RSROOT:?}/notice-list"
unset SHIM_RUN_STDOUT
export SHIM_RUN_STDOUT=""

echo "== 낙찰 수집 래퍼(prod-award-collection.sh) — 주 선택은 개찰 표식이 정한다 · argv 등식 · 차단 → 8"
# M16/16A2. 앞 세 수집 래퍼가 받는 단언을 **같은 모양으로** 받고(트리 축 · 프로젝트 이름 · 잔존 ·
# 이름 충돌 · 미룸(4) ↔ 전제 실패(3) · 금지 JVM 옵션 · 신호 trap · 주 디렉터리 두 층), 더해지는 축은
# 여섯이다 —
#   ① **주 선택이 개찰 갈래의 완결 표식을 읽는다**(D-2) — 그 표식이 없으면 호출 0 · exit 0
#   ② **창이 주 표기 하나에서 유도된다** — `from`/`to` 가 그 주의 월~일이고 **개찰일** 축이다
#   ③ **일회 run 의 argv 항목열 등식**(D-6) — 값이 wire 에 닿는가 · 호출 0 회 대조
#   ④ **완결 표식이 `COMPLETE` 에서만 선다** · 건너뛴 주의 디렉터리를 만들지 않는다
#   ⑤ **차단 → 8 · 총 상한 → 9**(러너의 종료 코드는 셋을 가르지 않는다) · 어휘가 러너 소스와 등식
#   ⑥ **개찰 갈래 자리에 쓰지 않는다** — 그 갈래를 읽기만 한다
AW_FIRST_WEEK=2026-W41
# 그 주의 월~일 — 래퍼가 주 표기 하나에서 유도하는 값이고, 이 검사도 **같은 값을 따로** 적어 둔다
# (래퍼의 계산을 다시 부르면 그 계산이 틀린 날 둘이 함께 틀린다).
AW_W41_FROM=2026-10-05
AW_W41_TO=2026-10-11
AW_W42=2026-W42
AW_W42_FROM=2026-10-12
AW_W42_TO=2026-10-18
AW_BRANCH="$RSROOT/award-list"
AW_OPENING_BRANCH="$RSROOT/opening"
AW_IN_CONTAINER=/var/lib/bidvector-run-state
# 상한 둘은 **처방 값**이다(scope.md D-3 — operation 이 개찰 갈래와 겹치지 않아 따로 받는다).
AW_BASE=(--categories construction,service --calls-per-day 800 --calls-total 8000 \
  --env-file "$T/env/prod.env" --koneps-env-file "$KONEPSENV" --state-dir "$T/state" --project "$PROJ")
AW_ARGS=("${AW_BASE[@]}" --run-state-root "$RSROOT" --first-week "$AW_FIRST_WEEK")

_aw_reset() { rm -rf "${AW_BRANCH:?}" "${AW_OPENING_BRANCH:?}"; }
# 개찰 갈래가 그 주를 끝낸 상태를 만든다 — **이 래퍼가 세우지 않는 표식**이라 fixture 가 세운다.
# 모드는 운영의 그 자리와 같다(갈래 `2700` · 표식은 umask 077).
# **표식에 표지 바이트를 넣는다**(변이 실측 m8). 운영의 그 표식은 빈 파일이고 래퍼는 `-e` 만 보므로
# 거동이 달라지지 않는다. 빈 파일로 두면 아래 ⑥ 의 대조가 **덮어쓰기를 보지 못한다** — 이 래퍼가 그
# 표식을 `: >` 로 다시 쓰는 변이가 이름 목록을 바꾸지 않아 **초록이었다**(실측). 크기가 그 축을 든다.
_aw_opening_done() { # <주…>
  local w
  install -d -m 2700 "$AW_OPENING_BRANCH"
  for w in "$@"; do ( umask 077 && printf 'x' > "$AW_OPENING_BRANCH/${w}.complete" ); done
}
# 개찰 갈래 자리의 지문 — 이름·종류·크기다. 이름만 세면 덮어쓰기가 빠지고, 내용을 읽으면 표식이
# 자격을 담지 않는데도 읽는 자리가 생긴다. 크기가 「`: >` 로 다시 썼는가」를 든다.
_aw_opening_digest() {
  ( cd "$AW_OPENING_BRANCH" && find . -printf '%p %y %s\n' | LC_ALL=C sort | tr '\n' '|' )
}
_aw_reject() { # <라벨> <인자…>
  local name="$1"; shift
  _run ./tools/prod-award-collection.sh "$@"
  _expect_rc 3 "낙찰수집 — 인자 ${name}: 거절한다"
  _expect_no_log ' run --rm' "낙찰수집 — 인자 ${name}: 그 거절이 compose run 앞에서 끝난다"
}

# ── 수집 래퍼가 받는 **같은 전제** ─────────────────────────────────────────────
_aw_reset
_aw_opening_done "$AW_FIRST_WEEK"
SHIM_GIT_HEAD="$OTHER_SHA" _run ./tools/prod-award-collection.sh "${AW_ARGS[@]}"
_expect_rc 3 "낙찰수집 — 다른 커밋의 트리에서는 수집하지 않는다"
_expect_no_log ' run --rm' "낙찰수집 — 그 거절이 일회 컨테이너 앞에서 끝난다"
SHIM_CONFIG_FILE="$T/cfg-othername.json" _run ./tools/prod-award-collection.sh "${AW_ARGS[@]}"
_expect_rc 3 "낙찰수집 — 해석된 프로젝트 이름이 잠금과 다르면 수집하지 않는다"
SHIM_PS_FILE="$T/ps-residue" _run ./tools/prod-award-collection.sh "${AW_ARGS[@]}"
_expect_rc 3 "낙찰수집 — 지난 run 의 일회 컨테이너가 남아 있으면 수집하지 않는다"
SHIM_PS_NAME_HIT="deadbeefcafe" _run ./tools/prod-award-collection.sh "${AW_ARGS[@]}"
_expect_rc 3 "낙찰수집 — 일회 컨테이너 이름이 전역에서 이미 쓰이면 수집하지 않는다"
_run ./tools/prod-award-collection.sh --first-week
_expect_rc 3 "낙찰수집 — 값 없는 플래그는 전제 실패(3)다"
_run ./tools/prod-award-collection.sh --what-is-this 1
_expect_rc 3 "낙찰수집 — 알 수 없는 인자는 전제 실패(3)다"
_run ./tools/prod-award-collection.sh "${AW_BASE[@]}" --run-state-root "$RSROOT"
_expect_rc 3 "낙찰수집 — 시작 주가 없으면 사용법으로 끝낸다"
JAVA_TOOL_OPTIONS='-Djdk.httpclient.HttpClient.log=all' _run ./tools/prod-award-collection.sh "${AW_ARGS[@]}"
_expect_rc 3 "낙찰수집 — JAVA_TOOL_OPTIONS 에 JDK HttpClient 내부 로그 속성이 있으면 수집하지 않는다"
_expect_no_log ' run --rm' "낙찰수집 — 그 거절이 compose run 앞에서 끝난다(JVM 옵션 축)"
_hold_lock "${BIDVECTOR_PROD_LOCK_DIR}/prod.${PROJ}.lock"
_run ./tools/prod-award-collection.sh "${AW_ARGS[@]}"
_expect_rc 4 "낙찰수집 — 프로젝트 잠금이 잡혀 있으면 **미룬다**(4) — 전제 실패(3)가 아니다"
_expect_no_log ' run --rm' "낙찰수집 — 그 미룸이 일회 컨테이너 앞에서 끝난다"
_release_lock
_hold_lock "$T/state/.lock"
_run ./tools/prod-award-collection.sh "${AW_ARGS[@]}"
_expect_rc 4 "낙찰수집 — 상태 디렉터리 잠금이 잡혀 있으면 **미룬다**(4)"
_release_lock

# ── 인자의 모양 ────────────────────────────────────────────────────────────────
for _w in 2026-W00 2026-W54 2026W41 26-W41 2026-w41 ''; do
  _aw_reject "주 표기 ${_w:-(빈 값)}" "${AW_BASE[@]}" --run-state-root "$RSROOT" --first-week "$_w"
done
unset _w
# 그 해에 없는 주 — 2027 년은 52 주다(왕복 검증이 그것을 잡는다).
_aw_reject '그 해에 없는 주(2027-W53)' "${AW_BASE[@]}" --run-state-root "$RSROOT" --first-week 2027-W53
# **개찰 갈래가 받지 않는 주** — W40 의 월요일(2026-09-28)이 허용 하한(2026-10-05)보다 이르다.
# 그 주를 받으면 표식이 영원히 서지 않아 래퍼가 매일 호출 0 으로 exit 0 한다(조용한 무작동).
_aw_reject '개찰 갈래 하한보다 이른 시작 주' "${AW_BASE[@]}" --run-state-root "$RSROOT" --first-week 2026-W40
_aw_reject '업종 값 주입' --run-state-root "$RSROOT" --first-week "$AW_FIRST_WEEK" \
  --categories 'construction;id' --calls-per-day 800 --calls-total 8000 \
  --env-file "$T/env/prod.env" --koneps-env-file "$KONEPSENV" --state-dir "$T/state" --project "$PROJ"
for _bad_n in 0 007 -1 '1 2' x; do
  _aw_reject "--calls-per-day ${_bad_n}" --run-state-root "$RSROOT" --first-week "$AW_FIRST_WEEK" \
    --categories construction --calls-per-day "$_bad_n" --calls-total 8000 \
    --env-file "$T/env/prod.env" --koneps-env-file "$KONEPSENV" --state-dir "$T/state" --project "$PROJ"
  _aw_reject "--calls-total ${_bad_n}" --run-state-root "$RSROOT" --first-week "$AW_FIRST_WEEK" \
    --categories construction --calls-per-day 800 --calls-total "$_bad_n" \
    --env-file "$T/env/prod.env" --koneps-env-file "$KONEPSENV" --state-dir "$T/state" --project "$PROJ"
done
unset _bad_n
# **하루 상한의 천장**(cr r1 M-1) — 포털 한도를 넘는 값은 거절이다. 경계를 **두 점**으로 잰다.
_aw_reject '--calls-per-day 1001(천장 +1)' --run-state-root "$RSROOT" --first-week "$AW_FIRST_WEEK" \
  --categories construction --calls-per-day 1001 --calls-total 8000 \
  --env-file "$T/env/prod.env" --koneps-env-file "$KONEPSENV" --state-dir "$T/state" --project "$PROJ"
_aw_reject '--calls-per-day 9999999(모양만 맞는 큰 값)' --run-state-root "$RSROOT" --first-week "$AW_FIRST_WEEK" \
  --categories construction --calls-per-day 9999999 --calls-total 9999999 \
  --env-file "$T/env/prod.env" --koneps-env-file "$KONEPSENV" --state-dir "$T/state" --project "$PROJ"
_aw_reset
_aw_opening_done "$AW_FIRST_WEEK"
_run ./tools/prod-award-collection.sh --run-state-root "$RSROOT" --first-week "$AW_FIRST_WEEK" \
  --categories construction,service --calls-per-day 1000 --calls-total 8000 \
  --env-file "$T/env/prod.env" --koneps-env-file "$KONEPSENV" --state-dir "$T/state" --project "$PROJ"
_expect_rc 0 "낙찰수집 — 천장 그 값(1000)은 **받는다**(경계가 열린 쪽이다)"
_expect_log 'bidvector.award-collection.calls-per-day=1000' "낙찰수집 — 그 값이 러너에 닿는다"
# **부등식**(cr r1 M-2) — 총 상한이 하루보다 작으면 첫 run 부터 영구 정지(9)다. 같은 값은 **받는다**
# (하루 몫을 실제로 다 쓰는 날에만 TOTAL 이 서고, 이 갈래의 한 주는 바닥 호출이 14 다).
_aw_reject '--calls-total 799 < --calls-per-day 800' --run-state-root "$RSROOT" --first-week "$AW_FIRST_WEEK" \
  --categories construction --calls-per-day 800 --calls-total 799 \
  --env-file "$T/env/prod.env" --koneps-env-file "$KONEPSENV" --state-dir "$T/state" --project "$PROJ"
_aw_reset
_aw_opening_done "$AW_FIRST_WEEK"
_run ./tools/prod-award-collection.sh --run-state-root "$RSROOT" --first-week "$AW_FIRST_WEEK" \
  --categories construction,service --calls-per-day 800 --calls-total 800 \
  --env-file "$T/env/prod.env" --koneps-env-file "$KONEPSENV" --state-dir "$T/state" --project "$PROJ"
_expect_rc 0 "낙찰수집 — 두 상한이 같은 값은 받는다(부등식은 >= 다 — 경계가 열린 쪽이다)"
# **root 가 갈래 디렉터리 자신이면 거부한다** — 한 층 밀린 자리가 생기면 표식이 없어 캠페인이 시작
# 주부터 다시 걷는다. 두 갈래 이름 **모두** 그 거부에 든다(배열이 단일 출처다).
for _b in award-list opening notice-list opening-notice-list; do
  install -d -m 2700 "$RSROOT/$_b"
  _aw_reject "root 가 갈래 디렉터리(${_b})" "${AW_BASE[@]}" --run-state-root "$RSROOT/$_b" \
    --first-week "$AW_FIRST_WEEK"
  rm -rf "${RSROOT:?}/${_b:?}"
done
unset _b

# ── ① 주 선택은 개찰 갈래의 완결 표식이 정한다 ────────────────────────────────
# **표식이 없으면 호출 0 · exit 0 이다** — 실패가 아니다(그 갈래는 한 주를 4~6 일에 걸쳐 받는다).
_aw_reset
_run ./tools/prod-award-collection.sh "${AW_ARGS[@]}"
_expect_rc 0 "낙찰수집 — 개찰 갈래의 완결 표식이 없으면 **exit 0** 이다(실패가 아니다)"
_expect_text '받을 주가 없다' "낙찰수집 — 그 결말이 사유를 한 줄로 말한다"
_expect_text "주 ${AW_FIRST_WEEK} 를 끝내지 않았다" "낙찰수집 — 기다리는 주를 문면에 보인다"
_expect_no_log ' run --rm' "낙찰수집 — 받을 주가 없으면 호출 0 이다"
if [ -z "$(ls -A "$RSROOT" 2>/dev/null)" ]; then
  _ok "낙찰수집 — 받을 주가 없는 run 은 root 아래에 자리를 남기지 않는다"
else
  _bad "낙찰수집 — 받을 주가 없는 run 이 $(ls -A "$RSROOT" | tr '\n' ' ')를 남겼다"
fi
# **개찰 갈래 디렉터리가 있어도 그 주의 표식이 없으면 받지 않는다** — 디렉터리의 유무가 아니라
# 표식이 판정이다(그 갈래가 주를 **시작**만 한 상태가 그 꼴이다).
_aw_reset
install -d -m 2700 "$AW_OPENING_BRANCH"
install -d -m 2770 "$AW_OPENING_BRANCH/$AW_FIRST_WEEK"
_run ./tools/prod-award-collection.sh "${AW_ARGS[@]}"
_expect_rc 0 "낙찰수집 — 개찰 주 디렉터리만 있고 표식이 없으면 받지 않는다(exit 0)"
_expect_no_log ' run --rm' "낙찰수집 — 그 결말에서 호출 0"

# ── ②③ 창과 argv — 주 표기 하나에서 유도된다 ─────────────────────────────────
# 기대 항목열을 **한 자리에서** 짓는다 — 손으로 두 번 적지 않는다(값이 갈리는 날이 온다).
# 앞머리(compose 파일 셋·프로젝트·운영 env)는 `_op_run_argv_head` 가 단일 출처다.
_aw_expect_run() { # <주> <from> <to>
  local week="$1" from="$2" to="$3"
  _op_run_argv_head
  printf 'run\037--rm\037-T\037--no-deps\037--pull\037never\037--name\037%s-app-run-award-collection' "$PROJ"
  printf '\037-v\037%s/award-list/%s:%s' "$RSROOT" "$week" "$AW_IN_CONTAINER"
  printf '\037--env-from-file\037%s' "$KONEPSENV_REAL"
  printf '\037-e\037SPRING_MAIN_WEB_APPLICATION_TYPE=none\037app'
  printf '\037--bidvector.award-collection.mode=once'
  printf '\037--bidvector.award-collection.from=%s' "$from"
  printf '\037--bidvector.award-collection.to=%s' "$to"
  printf '\037--bidvector.award-collection.categories=construction,service'
  printf '\037--bidvector.award-collection.calls-per-day=800'
  printf '\037--bidvector.award-collection.calls-total=8000'
  printf '\037--bidvector.award-collection.run-state-dir=%s' "$AW_IN_CONTAINER"
  printf '\n'
}
_aw_reset
_aw_opening_done "$AW_FIRST_WEEK"
: > "$SHIM_ARGV_LOG"
_run ./tools/prod-award-collection.sh "${AW_ARGS[@]}"
_expect_rc 0 "낙찰수집 — 개찰 갈래가 끝낸 가장 이른 주를 받는다"
_expect_text "주 ${AW_FIRST_WEEK}" "낙찰수집 — 고른 주를 문면에 보인다"
_expect_text '개찰일' "낙찰수집 — 창이 **개찰일** 축임을 문면에 보인다(개찰 갈래의 주는 공고일 축이다)"
_op_argv_seq_check '낙찰수집' "$(_aw_expect_run "$AW_FIRST_WEEK" "$AW_W41_FROM" "$AW_W41_TO")"
# **한 호출이 한 주만 받는다**(D-2) — 표식이 둘 있어도 run 은 하나다.
_aw_reset
_aw_opening_done "$AW_FIRST_WEEK" "$AW_W42"
: > "$SHIM_ARGV_LOG"
_run ./tools/prod-award-collection.sh "${AW_ARGS[@]}"
_expect_rc 0 "낙찰수집 — 개찰 표식이 둘이어도 돈다"
_op_argv_seq_check '낙찰수집(개찰 표식 둘)' "$(_aw_expect_run "$AW_FIRST_WEEK" "$AW_W41_FROM" "$AW_W41_TO")"
if [ ! -e "$AW_BRANCH/$AW_W42" ]; then
  _ok "낙찰수집 — 한 호출은 한 주만 받는다(다음 주의 디렉터리를 만들지 않는다)"
else
  _bad "낙찰수집 — 한 호출이 다음 주의 디렉터리까지 만들었다(${AW_BRANCH}/${AW_W42})"
fi
# **이 갈래의 표식이 있는 주는 건너뛴다** — 창·디렉터리가 **함께** 다음 주로 움직인다.
_aw_reset
_aw_opening_done "$AW_FIRST_WEEK" "$AW_W42"
install -d -m 2700 "$AW_BRANCH"
( umask 077 && : > "$AW_BRANCH/${AW_FIRST_WEEK}.complete" )
: > "$SHIM_ARGV_LOG"
_run ./tools/prod-award-collection.sh "${AW_ARGS[@]}"
_expect_rc 0 "낙찰수집 — 이 갈래의 완결 표식이 있는 주는 건너뛴다"
_op_argv_seq_check '낙찰수집(건너뛴 뒤)' "$(_aw_expect_run "$AW_W42" "$AW_W42_FROM" "$AW_W42_TO")"
if [ ! -e "$AW_BRANCH/$AW_FIRST_WEEK" ]; then
  _ok "낙찰수집 — 건너뛴 주의 디렉터리는 만들지 않는다"
else
  _bad "낙찰수집 — 건너뛴 주의 디렉터리를 만들었다(${AW_BRANCH}/${AW_FIRST_WEEK})"
fi
# **이 갈래가 앞서지 않는다** — 자기 표식이 있고 개찰 표식이 **없는** 다음 주에서 멈춘다.
_aw_reset
_aw_opening_done "$AW_FIRST_WEEK"
install -d -m 2700 "$AW_BRANCH"
( umask 077 && : > "$AW_BRANCH/${AW_FIRST_WEEK}.complete" )
_run ./tools/prod-award-collection.sh "${AW_ARGS[@]}"
_expect_rc 0 "낙찰수집 — 받은 주의 다음 주에 개찰 표식이 없으면 멈춘다(exit 0)"
_expect_text "주 ${AW_W42} 를 끝내지 않았다" "낙찰수집 — 기다리는 주가 **다음** 주다(개찰 갈래를 앞서지 않는다)"
_expect_no_log ' run --rm' "낙찰수집 — 그 결말에서 호출 0"

# ── 주 디렉터리 두 층 — 공유 술어를 그대로 쓴다 ───────────────────────────────
_aw_reset
_aw_opening_done "$AW_FIRST_WEEK"
_run ./tools/prod-award-collection.sh "${AW_ARGS[@]}"
_expect_rc 0 "낙찰수집 — 주 디렉터리를 지어 돈다"
_aw_bm="$(stat -c '%a' "$AW_BRANCH" 2>/dev/null || true)"
_aw_lm="$(stat -c '%a' "$AW_BRANCH/$AW_FIRST_WEEK" 2>/dev/null || true)"
if [ "$_aw_bm" = 2700 ] && [ "$_aw_lm" = 2770 ]; then
  _ok "낙찰수집 — 갈래 2700 · 주 2770 이다(공유 술어를 그대로 쓴다)"
else
  _bad "낙찰수집 — 갈래 ${_aw_bm:-?} · 주 ${_aw_lm:-?} 다(2700 · 2770 이어야 한다)"
fi
unset _aw_bm _aw_lm

# ── ⑥ 개찰 갈래 자리에 쓰지 않는다 — 읽기만 한다 ──────────────────────────────
# 그 갈래 자리의 **지문이 run 앞뒤로 같은가**. 이 래퍼가 그쪽에 표식·디렉터리를 만들거나 **있는 표식을
# 다시 쓰면** 개찰 캠페인의 진도가 조용히 바뀐다(표식 하나가 그 갈래의 한 주를 건너뛰게 한다).
# 지문이 이름이 아니라 이름·종류·**크기**인 사유는 변이 실측이다 — 덮어쓰기는 이름을 바꾸지 않는다.
_aw_reset
_aw_opening_done "$AW_FIRST_WEEK" "$AW_W42"
_aw_before="$(_aw_opening_digest)"
_run ./tools/prod-award-collection.sh "${AW_ARGS[@]}"
_expect_rc 0 "낙찰수집 — 개찰 자리 대조 run 이 돈다"
_aw_after="$(_aw_opening_digest)"
if [ -n "$_aw_before" ] && [ "$_aw_before" = "$_aw_after" ]; then
  _ok "낙찰수집 — 개찰 갈래 자리의 지문이 run 앞뒤로 같다(${_aw_after}) — 읽기만 한다"
else
  _bad "낙찰수집 — 개찰 갈래 자리가 바뀌었다(앞 ${_aw_before}/ 뒤 ${_aw_after})"
fi
unset _aw_before _aw_after

# ── ④ 완결 표식은 `COMPLETE` 뒤에만 선다 ──────────────────────────────────────
_aw_marker_case() { # <러너 종료 코드> <기대 래퍼 코드> <표식이 서야 하는가 yes|no> [SHIM_RUN_STDOUT]
  local rrc="$1" want="$2" expect="$3" out="${4:-}"
  _aw_reset
  _aw_opening_done "$AW_FIRST_WEEK"
  : > "$SHIM_LOG"; _shim_seq_reset; RUN_RC=0
  SHIM_RUN_RC="$rrc" SHIM_RUN_STDOUT="$out" ./tools/prod-award-collection.sh "${AW_ARGS[@]}" \
    > "$T/out" 2> "$T/err" || RUN_RC=$?
  _expect_rc "$want" "낙찰수집 — 러너 종료 ${rrc} → 래퍼 ${want}"
  if [ "$expect" = yes ] && [ -e "$AW_BRANCH/${AW_FIRST_WEEK}.complete" ]; then
    _ok "낙찰수집 — 러너 ${rrc}: 완결 표식이 선다"
  elif [ "$expect" = no ] && [ ! -e "$AW_BRANCH/${AW_FIRST_WEEK}.complete" ]; then
    _ok "낙찰수집 — 러너 ${rrc}: 완결 표식이 **서지 않는다**"
  else
    _bad "낙찰수집 — 러너 ${rrc}: 표식 기대 ${expect} 인데 실제는 $([ -e "$AW_BRANCH/${AW_FIRST_WEEK}.complete" ] && echo 있음 || echo 없음)"
  fi
}
_aw_marker_case 0 0 yes
_aw_marker_case 1 1 no
_aw_marker_case 2 2 no
_aw_marker_case 3 5 no
_aw_marker_case 4 6 no
_aw_marker_case 137 7 no
_aw_marker_case 143 7 no
_aw_marker_case 125 7 no

# ── ⑤ 차단 → 8 · 총 상한 → 9 ─────────────────────────────────────────────────
# 러너의 종료 코드는 쿼터·예산·차단을 **가르지 않는다**(셋 다 2 다 — `awardExitCodeOf` 는 `halted` 의
# 유무만 본다). 가를 수 있는 자리는 멈춤 줄이고, **이 갈래의 어휘는 개찰 갈래와 다르다**: 멈춤 줄이
# `truncationCodeOf` 의 닫힌 어휘 토큰을 적는다(`ACCESS_BLOCKED`), 개찰 갈래는 타입 이름(`AccessBlocked`).
#
# **대조 줄에 실제 접두를 붙인다** — 러너는 그 줄을 `logger.info` 로 내고 이 저장소에는 logback 설정도
# `logging.pattern` 도 없어 Spring Boot 기본 콘솔 패턴이 앞에 붙는다. 줄 머리 앵커(`^`)로 쓰면 운영에서
# 한 줄도 맞추지 못하는데 가드는 초록이 된다(16A 의 vr r1 F1 이 실측한 결함류). 값은 지어낸 것이다.
AW_LOG_PREFIX='2026-12-03T06:31:02.117Z  INFO 1 --- [           main] b.a.collection.AwardCollectionRunner     : '
AW_HALT_BLOCKED='award-collection halted budgetLimit=none truncation=ACCESS_BLOCKED notAttemptedSlots=6'
AW_HALT_TOTAL='award-collection halted budgetLimit=TOTAL truncation=none notAttemptedSlots=4'
AW_HALT_DAILY='award-collection halted budgetLimit=DAILY truncation=none notAttemptedSlots=2'
AW_HALT_QUOTA='award-collection halted budgetLimit=none truncation=QUOTA_EXHAUSTED notAttemptedSlots=2'
_aw_halt_case() { # <멈춤 줄> <기대 래퍼 코드> <라벨>
  _aw_marker_case 2 "$2" no "${AW_LOG_PREFIX}${1}"
  _expect_text "$3" "낙찰수집 — ${3}: 문면이 그 사유를 말한다"
}
_aw_halt_case "$AW_HALT_BLOCKED" 8 '차단'
_aw_halt_case "$AW_HALT_TOTAL" 9 '총 상한 소진'
# 둘은 **정상 결말**이다 — 다음 run 이 같은 주를 다시 돈다.
_aw_marker_case 2 2 no "${AW_LOG_PREFIX}${AW_HALT_DAILY}"
_aw_marker_case 2 2 no "${AW_LOG_PREFIX}${AW_HALT_QUOTA}"
# **접두가 없는 꼴도 받는다**(패턴이 바뀌는 날) — 앵커는 줄 머리이거나 접두의 ': ' 뒤다.
_aw_marker_case 2 8 no "$AW_HALT_BLOCKED"
# ── 음성 대조 — 어휘가 **멈춤 줄이 아닌 자리**에 있으면 열리지 않는다 ─────────
# ⓐ 마침 줄에 같은 토큰이 섞여도 그 줄은 `halted` 를 담지 않는다.
_aw_marker_case 2 2 no "${AW_LOG_PREFIX}award-collection finished slots=14 received=0 stored=0 duplicates=0 dropped=0 unfinishedSlots=14 halted=false exit=2 truncation=ACCESS_BLOCKED"
# ⓑ 메시지 경계 밖(줄 가운데)에 멈춤 줄 꼴이 있으면 맞지 않는다 — 맨 부분 문자열로 열지 않았다는 측정.
_aw_marker_case 2 2 no "some other logger said award-collection halted truncation=ACCESS_BLOCKED"
# ⓒ **다른 갈래의 멈춤 줄을 읽지 않는다** — 개찰 갈래의 어휘(타입 이름)로는 열리지 않는다.
_aw_marker_case 2 2 no "${AW_LOG_PREFIX}opening-collection halted budgetLimit=none truncation=AccessBlocked notAttemptedSamples=3"
# ⓓ 하루 상한은 총 상한과 **갈린다**(위 양성과 한 토큰만 다르다).
_aw_marker_case 2 2 no "${AW_LOG_PREFIX}award-collection halted budgetLimit=DAILY truncation=none notAttemptedSlots=4"

# ── 어휘 등식 — 래퍼의 판독과 러너·커널 소스가 같은 문면을 쓰는가 ─────────────
# 러너가 그 문면을 바꾸면 판독은 조용히 공허해지고 차단이 「정상 결말」에 숨는다. 그 자리를 여기서 센다.
_aw_vocab_ok=1
command grep -qF 'award-collection halted budgetLimit=' \
  app/src/main/kotlin/bidvector/app/collection/AwardCollectionRunner.kt || _aw_vocab_ok=0
command grep -qF 'truncation=' \
  app/src/main/kotlin/bidvector/app/collection/AwardCollectionRunner.kt || _aw_vocab_ok=0
command grep -qF 'TruncationCause.AccessBlocked -> "ACCESS_BLOCKED"' \
  procurement/src/main/kotlin/bidvector/procurement/CollectionAttemptLedger.kt || _aw_vocab_ok=0
command grep -qF 'enum class BudgetLimit { DAILY, TOTAL }' \
  procurement/src/main/kotlin/bidvector/procurement/CollectionCallLedger.kt || _aw_vocab_ok=0
command grep -qF "_award_halted_with 'truncation=ACCESS_BLOCKED'" tools/prod-award-collection.sh || _aw_vocab_ok=0
command grep -qF "_award_halted_with 'budgetLimit=TOTAL'" tools/prod-award-collection.sh || _aw_vocab_ok=0
command grep -qF "_AWARD_MSG_ANCHOR='(^|: )'" tools/prod-award-collection.sh || _aw_vocab_ok=0
if [ "$_aw_vocab_ok" = 1 ]; then
  _ok "낙찰수집 — 멈춤 판독의 어휘가 러너·커널 소스와 같다(멈춤 줄 머리 · 절단 칸 · ACCESS_BLOCKED · BudgetLimit.TOTAL · 메시지 경계 앵커)"
else
  _bad "낙찰수집 — 멈춤 판독 어휘가 소스와 어긋났다 — 그 판독은 조용히 공허해지고 차단이 「정상 결말」에 숨는다"
fi
unset _aw_vocab_ok
# **하한은 두 래퍼에서 같은 값이어야 한다** — 이 갈래의 시작 주는 개찰 갈래가 받는 주여야 하고, 그
# 하한이 갈리면 이 래퍼가 영원히 기다리는 주를 시작 주로 받을 수 있다(조용한 무작동).
_aw_lo="$(command sed -n 's/^AWARD_FIRST_ALLOWED_MONDAY=//p' tools/prod-award-collection.sh 2>/dev/null || true)"
_aw_op_lo="$(command sed -n 's/^OPENING_FIRST_ALLOWED_MONDAY=//p' tools/prod-opening-collection.sh 2>/dev/null || true)"
if [ -n "$_aw_lo" ] && [ "$_aw_lo" = "$_aw_op_lo" ]; then
  _ok "낙찰수집 — 시작 주 하한이 개찰 갈래와 같은 값이다(${_aw_lo}) — 둘이 갈리면 영원히 기다리는 주를 받을 수 있다"
else
  _bad "낙찰수집 — 시작 주 하한이 갈렸다(낙찰 '${_aw_lo}' · 개찰 '${_aw_op_lo}') — 둘 다 비어 있지 않고 같아야 한다"
fi
unset _aw_lo _aw_op_lo

# ── 신호 — 자기 일회 컨테이너만 치운다 ────────────────────────────────────────
_aw_reset
_aw_opening_done "$AW_FIRST_WEEK"
install -d -m 2700 "$AW_BRANCH"; install -d -m 2770 "$AW_BRANCH/$AW_FIRST_WEEK"
SIG_SCRIPT=./tools/prod-award-collection.sh
SIG_ONEOFF_SUFFIX=award-collection
SIG_ARGS=("${AW_ARGS[@]}")
_signal_case TERM 143
_signal_case HUP 129
_aw_reset
unset SHIM_RUN_STDOUT
export SHIM_RUN_STDOUT=""

echo "== 요건 수집 래퍼(prod-requirement-collection.sh) — 달 자리 · argv 등식 · 마침 줄 판독 (M17/17I)"
# M17/17I D-8. 앞 수집 래퍼 셋이 받는 단언을 **같은 모양으로** 받고(트리 축 · 프로젝트 이름 · 잔존 ·
# 이름 충돌 · 미룸(4) ↔ 전제 실패(3) · 금지 JVM 옵션 · 신호 trap · 달 디렉터리 두 층), 더해지는 축은
# 넷이다 —
#   ① **상한 셋에 기본값이 없다** — 셋 중 하나라도 없으면 사용법으로 끝낸다(승인 범위 밖의 실 호출을
#      래퍼가 메우지 않는다) · 0 도 받지 않는다(꺼짐은 `mode` 와 타이머가 한다)
#   ② **argv 항목열 등식** — 상한 셋·마감 창·달 붙임·`mode=once` 가 wire 에 닿는가 · 호출 0 회 대조
#   ③ **마침 줄을 래퍼가 읽어 다시 낸다** — 그 줄의 계수가 **대응률 측정**이고(저장소에 실 응답 표본이
#      0 이다) 줄이 없으면 그 사실을 말한다(조용히 넘기면 「측정했다」가 거짓이 된다)
#   ④ **자리가 달마다 선다** — 날마다 갈면 하루 몫 회계가 날마다 0 에서 다시 서고, 하나로 고정하면
#      누적 상한에 닿는 날 조용한 무작동이 된다
#   ⑤ **갈래 등록부 ↔ 래퍼 상수 집합 등식**(수정 라운드 1) — 등록부에 없는 갈래는 `--run-state-root`
#      오지정을 **아무 층도 막지 않는다**. 둘 중 하나만 늘면 붉는다(기계 산출 · 양쪽에서)
#   ⑥ **xtrace 누출 0**(같은 라운드) — 둘째 env 파일의 해석은 치환된 JSON 에 서비스 키를 싣는다.
#      `bash -x` 로 띄워 **그 값이 추적에 0 회** 나오는지 재고, 추적이 실제로 돌았다는 양성 대조를 붙인다
RQ_IN_CONTAINER=/var/lib/bidvector-run-state
RQ_BRANCH="$RSROOT/requirement-fill"
# 이 검사가 도는 달 — 래퍼와 **같은 KST 오늘**에서 따로 산출한다(래퍼의 계산을 다시 부르면 그 계산이
# 틀린 날 둘이 함께 틀린다. 값을 축어로 적으면 다음 달에 붉는다).
RQ_MONTH="$(TZ=Asia/Seoul date +%Y-%m)"
# 상한 셋은 **처방 값**이다(runbook §19.4 · 하루 300 은 포털 한도의 30% 이고 후보는 마감 창 전부다 —
# 「568 을 두 날에」가 아니다, Codex r1 medium 보정).
RQ_BASE=(--calls-per-day 300 --calls-total 9300 --deadline-window-days 30 \
  --env-file "$T/env/prod.env" --koneps-env-file "$KONEPSENV" --state-dir "$T/state" --project "$PROJ")
RQ_ARGS=("${RQ_BASE[@]}" --run-state-root "$RSROOT")
RQ_SCRIPT=./tools/prod-requirement-collection.sh
# 러너가 내는 마침 줄 — **접두를 붙인다**(러너는 `logger.info` 로 내고 Spring Boot 기본 콘솔 패턴이
# 앞에 붙는다. 줄 머리 앵커로 읽으면 운영에서 한 줄도 못 맞추는데 가드는 초록이다 — 16A vr r1 F1).
RQ_LOG_PREFIX='2026-12-04T23:11:02.117Z  INFO 1 --- [           main] b.a.c.RequirementCollectionRunner        : '
RQ_FINISH='requirement-collection finished candidates=31 pages=1 alreadyStored=4 skipped=0 fetched=27 unavailable=0 collected=27 parsedRows=52 unparsableRows=3 unrepresentable=0 mismatched=0 halted=NONE budgetExhausted=false exit=0'

_rq_reset() { rm -rf "${RQ_BRANCH:?}"; }
_rq_reject() { # <라벨> <인자…>
  local name="$1"; shift
  _run "$RQ_SCRIPT" "$@"
  _expect_rc 3 "요건수집 — 인자 ${name}: 거절한다"
  _expect_no_log ' run --rm' "요건수집 — 인자 ${name}: 그 거절이 compose run 앞에서 끝난다"
}

# ── 수집 래퍼가 받는 **같은 전제** ─────────────────────────────────────────────
_rq_reset
SHIM_GIT_HEAD="$OTHER_SHA" _run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_rc 3 "요건수집 — 다른 커밋의 트리에서는 수집하지 않는다"
_expect_no_log ' run --rm' "요건수집 — 그 거절이 일회 컨테이너 앞에서 끝난다"
SHIM_CONFIG_FILE="$T/cfg-othername.json" _run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_rc 3 "요건수집 — 해석된 프로젝트 이름이 잠금과 다르면 수집하지 않는다"
# **운영 env 통로의 JVM 옵션**(수정 라운드 3 · Codex r2 high) — 앞 판은 호출자 셸과 둘째 env 파일만
# 봤고, 컨테이너가 실제로 받는 통로(해석된 compose)의 **값**은 아무도 보지 않았다.
_rq_reset
SHIM_CONFIG_FILE="$T/cfg-jvmopt.json" _run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_rc 3 "요건수집 — 해석된 compose 의 JVM 옵션이 허용 형태가 아니면 수집하지 않는다"
# **사유를 문면으로 고정한다** — rc 3 은 전제 실패 전부의 값이라 그것만으로는 「이 축에서 섰다」가
# 서지 않는다(다른 전제가 먼저 끊어도 3 이다).
_expect_text '해석된 compose 의 app JVM 옵션이 허용 형태가 아니다' "요건수집 — 선 자리가 그 축이다"
_expect_no_log ' run --rm' "요건수집 — 그 거절도 일회 컨테이너 앞에서 끝난다(호출 0)"
_expect_no_text 'jdk.httpclient' "요건수집 — 거절 문면이 그 값을 옮기지 않는다"
# **형제 넷이 같은 자리에서 함께 얻는다**(공유 술어 — 사본을 두지 않았다). 수집 래퍼로 대조한다.
_rq_reset
SHIM_CONFIG_FILE="$T/cfg-jvmopt.json" _run ./tools/prod-collection.sh "${COL_ARGS[@]}"
_expect_rc 3 "공고수집 — 같은 검사가 형제 래퍼에도 선다(공유 자리 하나)"
_expect_text '해석된 compose 의 app JVM 옵션이 허용 형태가 아니다' "공고수집 — 선 자리도 그 축이다"
SHIM_PS_FILE="$T/ps-residue" _run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_rc 3 "요건수집 — 지난 run 의 일회 컨테이너가 남아 있으면 수집하지 않는다"
SHIM_PS_NAME_HIT="deadbeefcafe" _run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_rc 3 "요건수집 — 일회 컨테이너 이름이 전역에서 이미 쓰이면 수집하지 않는다"
JAVA_TOOL_OPTIONS='-Djdk.httpclient.HttpClient.log=all' _run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_rc 3 "요건수집 — JAVA_TOOL_OPTIONS 에 JDK HttpClient 내부 로그 속성이 있으면 수집하지 않는다"
_expect_no_log ' run --rm' "요건수집 — 그 거절이 compose run 앞에서 끝난다(JVM 옵션 축)"
_hold_lock "${BIDVECTOR_PROD_LOCK_DIR}/prod.${PROJ}.lock"
_run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_rc 4 "요건수집 — 프로젝트 잠금이 잡혀 있으면 **미룬다**(4) — 전제 실패(3)가 아니다"
_expect_no_log ' run --rm' "요건수집 — 그 미룸이 일회 컨테이너 앞에서 끝난다"
_release_lock
_hold_lock "$T/state/.lock"
_run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_rc 4 "요건수집 — 상태 디렉터리 잠금이 잡혀 있으면 **미룬다**(4)"
_release_lock

# ── ① 상한 셋에 기본값이 없다 ─────────────────────────────────────────────────
_rq_reject '값 없는 플래그(--calls-per-day)' --calls-per-day
_rq_reject '값 없는 공유 플래그(--run-state-root)' --run-state-root
_rq_reject '알 수 없는 인자' --what-is-this 1
_rq_reject '하루 상한 결손' --calls-total 9300 --deadline-window-days 30 \
  --env-file "$T/env/prod.env" --koneps-env-file "$KONEPSENV" --state-dir "$T/state" --project "$PROJ" \
  --run-state-root "$RSROOT"
_rq_reject '누적 상한 결손' --calls-per-day 300 --deadline-window-days 30 \
  --env-file "$T/env/prod.env" --koneps-env-file "$KONEPSENV" --state-dir "$T/state" --project "$PROJ" \
  --run-state-root "$RSROOT"
_rq_reject '마감 창 결손' --calls-per-day 300 --calls-total 9300 \
  --env-file "$T/env/prod.env" --koneps-env-file "$KONEPSENV" --state-dir "$T/state" --project "$PROJ" \
  --run-state-root "$RSROOT"
_rq_reject '실행 상태 root 결손' "${RQ_BASE[@]}"
for _bad_n in 0 007 -1 '1 2' x 12345678; do
  _rq_reject "하루 상한 ${_bad_n:-(빈 값)}" --calls-per-day "$_bad_n" --calls-total 9300 \
    --deadline-window-days 30 --run-state-root "$RSROOT" --env-file "$T/env/prod.env" \
    --koneps-env-file "$KONEPSENV" --state-dir "$T/state" --project "$PROJ"
done
unset _bad_n
# **누적이 하루보다 작으면 거절한다** — 예산 소진은 총 상한을 먼저 보므로 그 꼴은 매 run 이 즉시
# 미완으로 끝난다(조용한 무작동).
_rq_reject '누적 < 하루' --calls-per-day 300 --calls-total 299 --deadline-window-days 30 \
  --run-state-root "$RSROOT" --env-file "$T/env/prod.env" --koneps-env-file "$KONEPSENV" \
  --state-dir "$T/state" --project "$PROJ"
for _bad_w in 0 -7 x 1000; do
  _rq_reject "마감 창 ${_bad_w}" --calls-per-day 300 --calls-total 9300 --deadline-window-days "$_bad_w" \
    --run-state-root "$RSROOT" --env-file "$T/env/prod.env" --koneps-env-file "$KONEPSENV" \
    --state-dir "$T/state" --project "$PROJ"
done
unset _bad_w

# ── ② argv 항목열 등식 — 값이 wire 에 닿는가 ─────────────────────────────────
# 기대 항목열을 **한 자리에서** 짓는다(손으로 두 번 적지 않는다). 앞머리는 `_op_run_argv_head` 가
# 단일 출처다.
_rq_expect_run() { # <달>
  _op_run_argv_head
  printf 'run\037--rm\037-T\037--no-deps\037--pull\037never\037--name\037%s-app-run-requirement-collection' "$PROJ"
  printf '\037-v\037%s/requirement-fill/%s:%s' "$RSROOT" "$1" "$RQ_IN_CONTAINER"
  printf '\037--env-from-file\037%s' "$KONEPSENV_REAL"
  printf '\037-e\037SPRING_MAIN_WEB_APPLICATION_TYPE=none\037app'
  printf '\037--bidvector.requirement-collection.mode=once'
  printf '\037--bidvector.requirement-collection.calls-per-day=300'
  printf '\037--bidvector.requirement-collection.calls-total=9300'
  printf '\037--bidvector.requirement-collection.deadline-window-days=30'
  # **쪽 크기는 운영자 플래그가 아니라 래퍼의 상수**다 — 기본값이 없는 속성이라 빠지면 러너가
  # 바인딩에서 죽는다(vr r1 F-1 · Codex r1 blocker). 그 등식은 Kotlin test 가 러너의 필수 키
  # 집합과 대조하고, 여기서는 **argv 항목열의 자리**를 잠근다.
  printf '\037--bidvector.requirement-collection.page-size=100'
  printf '\037--bidvector.requirement-collection.run-state-dir=%s' "$RQ_IN_CONTAINER"
  # **붙인 달을 값으로 넘긴다**(라운드 4 · Codex r3 high) — 컨테이너 경로가 고정이라 붙은 달이
  # 경로에서 보이지 않는다. 러너가 기동 날짜의 달과 대조해 갈리면 기동을 거부한다. 기대값이
  # `$1` 인 것이 요점이다: **붙임의 달과 같은 값**이어야 한다(다른 달을 넘기면 이 항목열이 붉는다).
  printf '\037--bidvector.requirement-collection.accounting-period=%s' "$1"
  printf '\n'
}
_rq_reset
: > "$SHIM_ARGV_LOG"
_run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_rc 0 "요건수집 — 전제가 서면 돈다"
_expect_text "마감 창 30일" "요건수집 — 창을 문면에 보인다"
_expect_text "상한 300/일 9300/누적" "요건수집 — 상한 둘을 문면에 보인다"
_op_argv_seq_check '요건수집' "$(_rq_expect_run "$RQ_MONTH")"

# ── ⑤ 갈래 등록부 ↔ 래퍼 상수 **집합 등식** ──────────────────────────────────
# 양쪽을 **기계로** 뽑는다(손 목록이면 등록부만 늘려도 초록이다). 래퍼 쪽은 상수 선언 줄에서,
# 등록부 쪽은 `tools/prod-env.sh` 가 내는 배열에서 — 이 파일이 그 배열을 source 로 갖는다.
# **대상은 글롭이다**(M16/16F-2 cr N-3). 앞 판은 수집 래퍼 **넷**을 손으로 열거했는데 그 상수를
# 선언하는 래퍼는 이미 여섯이고(승격 · 추출), 다음에 **새 갈래**를 쓰는 래퍼가 그 목록 밖이면
# 등식이 조용히 통과한다 — 열거는 세지 않은 꼴을 연다.
_rq_wrapper_branches="$(
  sed -n 's/^[A-Z_]*BRANCH_DIR=\([a-z0-9-]*\)$/\1/p' tools/prod-*.sh | sort -u
)"
_rq_registry_branches="$(printf '%s\n' "${BIDVECTOR_RUN_STATE_BRANCH_DIRS[@]}" | sort -u)"
# **하한은 「추출이 비지 않았다」의 뜻만 진다**(cr r2 N-8). 앞 판은 `-lt 5` 라 **오늘의 갈래 수**를
# 하한에 박아 두었다 — 갈래가 넷으로 줄는 날 추출은 멀쩡한데 이 줄이 「추출이 비었다」로 붉는다.
# 수는 집합 등식이 든다(양쪽을 기계로 뽑아 `comm -3` 가 빈 출력인가) — 하한이 셀 일이 아니다.
_rq_branch_count="$(printf '%s\n' "$_rq_wrapper_branches" | sed '/^$/d' | wc -l | tr -d ' ')"
_rq_registry_count="$(printf '%s\n' "$_rq_registry_branches" | sed '/^$/d' | wc -l | tr -d ' ')"
if [ "$_rq_branch_count" -eq 0 ] || [ "$_rq_registry_count" -eq 0 ]; then
  _bad "요건수집 — 갈래 상수 추출이 비었다(래퍼 ${_rq_branch_count} · 등록부 ${_rq_registry_count}) — 등식이 공허하다"
elif [ -z "$(comm -3 <(printf '%s\n' "$_rq_registry_branches") <(printf '%s\n' "$_rq_wrapper_branches"))" ]; then
  _ok "요건수집 — 갈래 등록부와 래퍼 상수 집합이 같다(래퍼 ${_rq_branch_count} · 등록부 ${_rq_registry_count})"
else
  _bad "요건수집 — 갈래 집합이 어긋난다: 등록부 {$(printf '%s ' $_rq_registry_branches)} ↔ 래퍼 {$(printf '%s ' $_rq_wrapper_branches)}"
fi
_rq_reset
_run "$RQ_SCRIPT" "${RQ_BASE[@]}" --run-state-root "$RQ_BRANCH"
_expect_rc 3 "요건수집 — root 가 **이 갈래 디렉터리**를 가리키면 거절한다(등록부에 올라 있다)"
_expect_no_log ' run --rm' "요건수집 — 그 거절이 compose run 앞에서 끝난다"

# ── ⑥ xtrace 누출 0 — 비밀값이 든 해석이 추적에 찍히지 않는다 ────────────────
# 값을 **이 블록 전용 표식**으로 바꿔 쓴다(다른 단언의 `fixture` 와 섞이지 않게). 추적을 켜는 것은
# `bash -x` 이고, 래퍼는 자기 맨 위에서 추적을 끄지 않는다 — 끄면 이 측정이 공허해지고 운영자의
# 진단도 함께 사라진다. 끊는 자리는 **값을 만지는 공유 함수 하나**다(`tools/prod-env.sh`).
printf 'BIDVECTOR_KONEPS_SERVICE_KEY=xtrace-probe-marker\n' > "$KONEPSENV"
chmod 600 "$KONEPSENV"
_rq_reset
_run bash -x "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_rc 0 "요건수집 — 추적을 켠 채로도 돈다"
_expect_text '\+ *_prod_second_env_ok' "요건수집 — 추적이 실제로 돌았다(양성 대조 — 그 구간에 닿았다)"
_expect_no_text 'xtrace-probe-marker' "요건수집 — 둘째 env 의 값이 추적에 0 회 나온다"
# **해석된 compose 가 나르는 값도 추적에 오지 않는다**(수정 라운드 3 · Codex r2 high). 앞 판은 둘째
# env 파일의 해석 구간만 가렸고, 같은 run 이 **운영 compose 전체**를 변수에 담는 자리는 추적이 켜진
# 채였다 — 그 JSON 에는 DB 비밀값·운영자 자격이 치환돼 있다.
_rq_reset
SHIM_CONFIG_FILE="$T/cfg-marker.json" _run bash -x "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_rc 0 "요건수집 — 표지를 실은 compose 로도 돈다(추적 켬)"
_expect_text '\+ *_prod_resolved_project' "요건수집 — 추적이 그 구간 **앞까지** 왔다(양성 대조)"
_expect_no_text 'cfg-xtrace-probe-marker' "요건수집 — 해석된 compose 의 값이 추적에 0 회 나온다"
# **음성 대조** — 같은 표지가 그 구간을 가리지 않으면 보인다. 가림 없이 같은 할당을 돌려 표지가
# 추적에 **실제로 나오는** 것을 쟀다(그 측정은 evidence 에 있다 — 여기서 가림을 끌 길은 두지 않는다).
_koneps_env

# ── ③ 마침 줄 판독 — 그 계수가 이 갈래의 측정이다 ────────────────────────────
# **단언의 앵커는 래퍼가 내는 줄이다**(변이 실측). 계수 문자열만 찾으면 **가짜 docker 의 stdout**
# (러너의 그 줄 자신)이 `tee` 로 같은 자리에 흐르므로, 래퍼가 다시 내지 않아도 초록이다 — 판독을
# 떼어 낸 변이가 그 꼴에서 **네 단언 중 하나만** 붉혔다. 앵커를 `requirement-collection: 계수 —`
# 로 바꾸면 그 줄은 래퍼만 낼 수 있다(러너의 어휘에 없다).
RQ_COUNT_ANCHOR='requirement-collection: 계수 —'
_rq_reset
SHIM_RUN_STDOUT="${RQ_LOG_PREFIX}${RQ_FINISH}" _run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_rc 0 "요건수집 — 마침 줄이 있는 run 이 돈다"
_expect_text "${RQ_COUNT_ANCHOR}.*unparsableRows=3" "요건수집 — 래퍼가 마침 줄의 계수를 **다시 낸다**(그 줄이 대응률 측정이다)"
_expect_text "${RQ_COUNT_ANCHOR}.*parsedRows=52" "요건수집 — 대응한 행 수도 같은 줄에서 보인다"
_expect_text '비를 \*\*읽는다\*\*' "요건수집 — 그 비를 읽으라는 걸음을 문면이 가리킨다"
# **영구 실패가 쌓이는 칸은 `unparsableRows` 가 아니다**(cr r1 low) — 두 필드 혼재·순번 충돌은
# `unrepresentable`, 다른 공고의 응답은 `mismatched` 로 선다. 문면이 그 둘을 가리키는지 잰다.
_expect_text 'unrepresentable·mismatched 도 같은 줄에서' "요건수집 — 영구 실패 둘을 가리키는 걸음도 문면에 있다"
_expect_text "${RQ_COUNT_ANCHOR}.*mismatched=0" "요건수집 — 다른 공고의 응답 수도 같은 줄에서 보인다"
_expect_text "${RQ_COUNT_ANCHOR}.*halted=NONE" "요건수집 — 멈춤 사유가 같은 줄에서 보인다(없으면 NONE)"
# **거절 사유를 가르는 걸음**(Codex r2 high) — 셋이 같은 토큰이면 운영자가 「기다린다」와 「자격을
# 고친다」를 가를 수 없다. 문면이 그 토큰 표를 가리키는지 잰다.
_expect_text '_ACCESS_BLOCKED·_NOT_RETRYABLE 은 활용 신청의 자격을 고친다' "요건수집 — 기다려도 풀리지 않는 거절을 문면이 가른다"
# **음성 대조** — 마침 줄이 없으면 「계수를 냈다」가 서지 않고, 그 사실을 말한다.
_rq_reset
SHIM_RUN_STDOUT="${RQ_LOG_PREFIX}requirement-collection start callsPerRun=300" _run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_rc 0 "요건수집 — 마침 줄이 없어도 러너의 코드를 그대로 낸다"
_expect_text '마침 줄을 찾지 못했다' "요건수집 — 줄이 없으면 그 사실을 말한다(조용히 넘기지 않는다)"
_expect_no_text "$RQ_COUNT_ANCHOR" "요건수집 — 없는 계수를 지어내지 않는다"
# **미완(2)에서도 계수를 낸다** — 예산이 떨어진 run 의 계수가 다음 상한을 정한다.
_rq_reset
SHIM_RUN_RC=2 SHIM_RUN_STDOUT="${RQ_LOG_PREFIX}${RQ_FINISH}" _run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_rc 2 "요건수집 — 러너 2 는 그대로 2 다"
_expect_text "${RQ_COUNT_ANCHOR}.*unparsableRows=3" "요건수집 — 미완 run 에서도 계수를 낸다"
_expect_text '다음 run 이 집는다' "요건수집 — 미완의 뜻을 문면이 말한다"
unset SHIM_RUN_STDOUT
export SHIM_RUN_STDOUT=""

# **한 run 의 불일치가 문턱 이상이면 1 이다**(vr r3 R3-1) — 2 는 `SuccessExitStatus=2 4` 안이라
# 경보가 울지 않는다. 그 run 은 **끝까지 걸었으므로** 멈춤이 없고(`halted=NONE`) 마침 줄이 있다 —
# 그래서 이 표본은 멈춤 토큰이 아니라 **계수**로 그 상태를 말한다. FAILED 갈래도 계수를 내야 판독이
# 선다. 표본의 꼴이 바뀌어 치환이 0 회가 되면 그 사실이 먼저 붉는다(치환 공허 검사).
_rq_reset
RQ_FINISH_MISMATCH="${RQ_FINISH/mismatched=0/mismatched=3}"
RQ_FINISH_MISMATCH="${RQ_FINISH_MISMATCH/exit=0/exit=1}"
if [ "$RQ_FINISH_MISMATCH" = "$RQ_FINISH" ]; then
  _bad "요건수집 — 불일치 마침 줄 표본을 만들지 못했다(치환이 0 회 — 줄의 꼴이 바뀌었다)"
fi
case "$RQ_FINISH_MISMATCH" in
  *"halted=NONE"*) : ;;
  *) _bad "요건수집 — 불일치 표본이 멈춘 run 이다(문턱 판정은 멈춤과 무관해야 한다)" ;;
esac
SHIM_RUN_RC=1 SHIM_RUN_STDOUT="${RQ_LOG_PREFIX}${RQ_FINISH_MISMATCH}" _run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_rc 1 "요건수집 — 한 run 의 불일치가 문턱 이상이면 1 이다(경보가 운다)"
_expect_text "${RQ_COUNT_ANCHOR}.*mismatched=3" "요건수집 — FAILED 갈래도 계수를 낸다(그 run 은 후보를 걸었다)"
_expect_text 'mismatched 가 문턱 이상인 run' "요건수집 — 1 의 두 사유를 문면이 가른다"
_expect_text 'halted 는 NONE 일 수 있다' "요건수집 — 문턱 판정이 멈춤과 무관하다고 문면이 말한다"
unset SHIM_RUN_STDOUT RQ_FINISH_MISMATCH
export SHIM_RUN_STDOUT=""

# ── ④ 종료 코드 — 러너 다섯과 래퍼 둘이 겹치지 않게 옮겼다 ──────────────────
for _rc_pair in "0 0" "1 1" "2 2" "3 5" "4 6" "5 7" "125 7" "127 7" "137 7" "143 7" "255 7"; do
  _rc_in="${_rc_pair%% *}" _rc_want="${_rc_pair##* }"
  _rq_reset
  SHIM_RUN_RC="$_rc_in" _run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
  _expect_rc "$_rc_want" "요건수집 — 러너 종료 ${_rc_in} → 래퍼 ${_rc_want}"
done
unset _rc_pair _rc_in _rc_want
_rq_reset
SHIM_RUN_RC=3 _run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_text 'ALREADY_RUNNING' "요건수집 — 그 줄이 옮긴 코드의 원래 이름을 보인다"
_rq_reset
SHIM_RUN_RC=4 _run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_text 'UNLOCKABLE' "요건수집 — 그 줄이 옮긴 코드의 원래 이름을 보인다"
_rq_reset
SHIM_RUN_RC=137 _run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_text '예상 밖의 종료 코드 137' "요건수집 — 모르는 코드는 **원래 값을 문면에 담아** 7 로 난다"
_exit_code_equation_check 요건수집 CollectionExitCode \
  app/src/main/kotlin/bidvector/app/collection/CollectionLines.kt tools/prod-requirement-collection.sh

# ── ④ 달 디렉터리 두 층 · 자리가 달마다 선다 ─────────────────────────────────
_rq_reset
_run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_rc 0 "요건수집 — 달 디렉터리를 지어 돈다"
_rq_bm="$(stat -c '%a' "$RQ_BRANCH" 2>/dev/null || true)"
_rq_lm="$(stat -c '%a' "$RQ_BRANCH/$RQ_MONTH" 2>/dev/null || true)"
if [ "$_rq_bm" = 2700 ] && [ "$_rq_lm" = 2770 ]; then
  _ok "요건수집 — 갈래 2700 · 달 2770 이다(공유 술어를 그대로 쓴다)"
else
  _bad "요건수집 — 갈래 ${_rq_bm:-?} · 달 ${_rq_lm:-?} 다(2700 · 2770 이어야 한다)"
fi
unset _rq_bm _rq_lm
# **같은 달의 두 run 은 같은 자리를 쓴다** — 날마다 갈리면 하루 몫 회계가 날마다 0 에서 다시 선다.
# 자리의 **집합**으로 잰다(이름 하나를 보면 날짜 꼴로 바뀐 변이를 놓친다).
: > "$SHIM_ARGV_LOG"
_run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_rq_leaves="$(find "$RQ_BRANCH" -mindepth 1 -maxdepth 1 -type d -printf '%f\n' 2>/dev/null | LC_ALL=C sort | tr '\n' ' ' || true)"
if [ "$_rq_leaves" = "${RQ_MONTH} " ]; then
  _ok "요건수집 — 두 run 뒤에도 자리가 그 달 하나다(${_rq_leaves}) — 날마다 갈리지 않는다"
else
  _bad "요건수집 — 자리 집합이 {${RQ_MONTH}} 가 아니다: {${_rq_leaves}} — 날짜 꼴이면 하루 몫 회계가 날마다 0 에서 다시 선다"
fi
unset _rq_leaves

# ── ⑦ 유지보수 표식 — 처분·되돌림이 도는 동안은 돌지 않는다 (라운드 4 · Codex r3 high ③) ───
_rq_reset
RQ_HALT_MARK="$T/state/requirement-collection.halt"
: > "$RQ_HALT_MARK"
_run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_rc 3 "요건수집 — 유지보수 표식이 있으면 돌지 않는다"
_expect_text 'runbook §19.7' "요건수집 — 그 거절이 표식을 걷는 자리를 가리킨다"
_expect_no_log ' run --rm' "요건수집 — 그 거절이 compose run 앞에서 끝난다(호출 0)"
rm -f "$RQ_HALT_MARK"
# **음성 대조** — 표식을 걷으면 같은 인자로 다시 돈다(「언제나 거절」이 아니다).
_rq_reset
_run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_rc 0 "요건수집 — 표식을 걷으면 같은 인자로 다시 돈다"

# ── ⑦b 그 검사는 **잠금을 쥔 채** 한다 (라운드 5 · Codex r4 high ①) ───────────
# 창은 「검사 → 잠금」 사이다: 래퍼가 표식 없음을 보고 지나간 **직후** 처분이 잠금→표식→삭제→종료를
# 마치면, 그 뒤 잠금을 잡은 래퍼가 그대로 돌아 **처분 직후에 행을 다시 적는다**. 가짜 compose 의 버전
# 조회(잠금 앞의 마지막 docker 호출)가 그 순간 표식을 남겨 이 순서를 **결정적으로** 재현한다 —
# 검사가 잠금 뒤면 창이 0 이라 래퍼가 선다.
_rq_reset
rm -f "$RQ_HALT_MARK"
SHIM_HALT_MARK_ON_VERSION="$RQ_HALT_MARK" _run "$RQ_SCRIPT" "${RQ_ARGS[@]}"
_expect_rc 3 "요건수집 — 사전 검사 도중에 처분이 끝나도 돌지 않는다(표식 검사가 잠금 뒤다)"
_expect_text 'runbook §19.7' "요건수집 — 그 거절도 표식을 걷는 자리를 가리킨다"
_expect_no_log ' run --rm' "요건수집 — 그 순서에서도 compose run 이 0 회다"
rm -f "$RQ_HALT_MARK"
_rq_reset

# ── 신호 — 자기 일회 컨테이너만 치운다 ────────────────────────────────────────
_rq_reset
SIG_SCRIPT="$RQ_SCRIPT"
SIG_ONEOFF_SUFFIX=requirement-collection
SIG_ARGS=("${RQ_ARGS[@]}")
_signal_case TERM 143
_signal_case HUP 129
_rq_reset

echo "== 요건 행 처분(prod-requirement-disposal.sh) — 대상 식별 · 잠금 유지 · 0 확인 (M17/17I 라운드 4)"
# runbook §19.7 ⓑ 의 붙여넣는 토막이 지던 두 구멍을 **스크립트로** 옮겼기에 fixture 가 선다
# (Codex r3 high ②③): 토막에는 fixture 를 걸 자리가 없었다.
RD_SCRIPT=./tools/prod-requirement-disposal.sh
RD_ARGS=(--confirm-delete-requirements --env-file "$T/env/prod.env" --state-dir "$T/state" --project "$PROJ")
RD_DELETED_MARK="$T/rq-deleted"
_rd_reset() { rm -f "$RD_DELETED_MARK" "$T/state/requirement-collection.halt"; }

# ⓐ 전제가 서면 돈다 — 지우고 **0 을 확인**한다. `SHIM_COMPOSE_PS_ID` 는 **해석된 컨테이너 ID** 다
# (라운드 5 · Codex r4 high ②: 질의는 작명 관례가 아니라 그 ID 로 간다).
_rd_reset
SHIM_COMPOSE_PS_ID=pgfake SHIM_PG_OK=1 SHIM_RQ_DELETED_MARK="$RD_DELETED_MARK" _run "$RD_SCRIPT" "${RD_ARGS[@]}"
_expect_rc 0 "요건처분 — 전제가 서면 지우고 0 을 확인한다"
_expect_text 'header\|2 · row\|4' "요건처분 — 지우기 전의 수 둘을 낸다"
_expect_text 'DELETE 2' "요건처분 — 헤더 삭제의 결과를 낸다"
_expect_text 'header\|0 · row\|0' "요건처분 — 지운 뒤의 두 표가 0 이다(행은 CASCADE 로 함께 지워졌다)"
_expect_log 'psql -U .* -d .* -At -c DELETE FROM notice_requirement' "요건처분 — 해석된 사용자·DB 로 그 한 표만 지운다"
_expect_log 'docker exec -i pgfake psql' "요건처분 — 질의가 **해석된 컨테이너 ID** 로 간다(작명 관례가 아니다)"
_expect_no_log "docker exec -i ${PROJ}-postgres-1" "요건처분 — 이름으로 짐작한 컨테이너에 가지 않는다"
_expect_text "$T/state/requirement-collection.halt" "요건처분 — 유지보수 표식의 자리를 문면에 보인다"
[ -e "$T/state/requirement-collection.halt" ] \
  && _ok "요건처분 — 표식을 남긴다(이미지 전환 구간을 덮는다 — 걷는 것은 runbook 의 마지막 걸음)" \
  || _bad "요건처분 — 표식을 남기지 않았다 — 처분과 이미지 전환 사이에 run 이 설 수 있다"

# ⓑ **0 이 아니면 멈춘다**(음성 대조 — 삭제가 실물로 돌지 않은 세계). 표식은 남는다.
_rd_reset
SHIM_COMPOSE_PS_ID=pgfake SHIM_PG_OK=1 _run "$RD_SCRIPT" "${RD_ARGS[@]}"
_expect_rc 5 "요건처분 — 지운 뒤에도 0 이 아니면 멈춘다(이미지를 되돌리지 않는다)"
_expect_text '0 이 아닌 표가 있다' "요건처분 — 그 사유를 말한다"
[ -e "$T/state/requirement-collection.halt" ] \
  && _ok "요건처분 — 멈춘 자리에서도 표식이 남는다(가장 위험한 상태에서 run 이 서지 않는다)" \
  || _bad "요건처분 — 멈췄는데 표식이 없다"

# ⓕ **응답을 읽지 못하면 지우지 않는다** — `psql` 이 조용히 끝나는 세계(같은 라운드에 가드 술어에서
# 고친 그 부류: 읽기 실패를 0 으로 접지 않는다). 삭제 **앞에서** 선다.
_rd_reset
SHIM_COMPOSE_PS_ID=pgfake _run "$RD_SCRIPT" "${RD_ARGS[@]}"
_expect_rc 3 "요건처분 — 지우기 전의 수를 읽지 못하면 지우지 않는다"
_expect_text '두 표의 꼴이 아니다' "요건처분 — 그 사유가 「수를 모른다」다(0 이 아니다)"
# 앵커는 **거절 문면의 것**이다 — 머리말 보고 줄에도 표식 경로가 있어 `표식` 하나로는 공허하다.
_expect_text '수를 모르는 채로 지우지 않는다. 표식' "요건처분 — 그 거절이 **표식을 남겼음**을 말한다(아무것도 지우지 않았어도 래퍼가 선다)"
_expect_no_log 'DELETE FROM notice_requirement' "요건처분 — 그 거절이 삭제 앞에서 끝난다"

# ⓕ2 **지운 뒤 응답이 한 줄**이면 「0 이 됐다」고 말하지 않는다(vr r5 L-r5-2). 부분 응답은 `header|0`
# 만으로도 0 처럼 읽히므로, 꼴 검사가 없으면 **0 이 아닌 행을 두고** 이미지를 되돌리는 길이 열린다.
_rd_reset
SHIM_COMPOSE_PS_ID=pgfake SHIM_PG_OK=1 SHIM_RQ_DELETED_MARK="$RD_DELETED_MARK" SHIM_RQ_AFTER_ONE_LINE=1 \
  _run "$RD_SCRIPT" "${RD_ARGS[@]}"
_expect_rc 5 "요건처분 — 지운 뒤 응답이 한 줄이면 0 이 됐다고 말하지 않는다"
_expect_text '0 이 됐다고 말할 수 없다' "요건처분 — 그 사유가 「꼴이 아니다」다"
[ -e "$T/state/requirement-collection.halt" ] \
  && _ok "요건처분 — 그 멈춤에서도 표식이 남는다" \
  || _bad "요건처분 — 한 줄 응답에서 멈췄는데 표식이 없다"

# ⓖ **postgres 컨테이너를 찾지 못하면 질의하지 않는다** — 이름으로 짐작하던 앞 판은 그 세계에서도
# `docker exec` 를 불렀다(그 호출이 **다른** 컨테이너에 닿을 수 있다).
_rd_reset
SHIM_COMPOSE_PS_ID="" _run "$RD_SCRIPT" "${RD_ARGS[@]}"
_expect_rc 3 "요건처분 — postgres 컨테이너를 찾지 못하면 처분하지 않는다"
_expect_no_log ' psql ' "요건처분 — 그 거절이 psql 앞에서 끝난다"

# ⓗ **app 이 붙는 DB 가 지울 대상과 다르면 질의 0 회**(라운드 5 · Codex r4 high ②). 운영 env 가 반입
# 뒤 달라진 세계다 — 지우면 **다른 DB** 의 요건이 지워지고 이 DB 의 요건은 그대로 남는다.
_rd_reset
SHIM_COMPOSE_PS_ID=pgfake SHIM_CONFIG_FILE="$T/cfg-otherdb.json" _run "$RD_SCRIPT" "${RD_ARGS[@]}"
_expect_rc 3 "요건처분 — app 이 붙는 DB 가 지울 대상과 다르면 처분하지 않는다"
_expect_text '다른 DB 의 요건을 지울 수 있다' "요건처분 — 그 사유를 말한다"
_expect_no_log ' psql ' "요건처분 — 그 거절이 psql 앞에서 끝난다(질의 0 회)"

# ⓗ2 **그 거절 문면이 질의 매개변수를 가린다**(vr r6 L-r6-1 — 가림은 코드에 있었고 **측정이 없었다**:
# 가림을 지우는 변이에서 가드가 초록이었다). 자격이 실릴 수 있는 자리는 둘이고(`?` 뒤 · `@` 앞),
# 여기서 재는 것은 앞의 하나다.
_rd_reset
SHIM_COMPOSE_PS_ID=pgfake SHIM_CONFIG_FILE="$T/cfg-otherdb-cred.json" _run "$RD_SCRIPT" "${RD_ARGS[@]}"
_expect_rc 3 "요건처분 — 질의 매개변수가 붙은 URL 도 대조에서 걸린다"
_expect_text '<매개변수 생략>' "요건처분 — 그 문면이 질의 매개변수를 **가린 자리**로 바꾼다"
_expect_no_text "$RD_CRED_PROBE" "요건처분 — 가린 자리의 값이 문면에 축어로 나오지 않는다"
_expect_no_log ' psql ' "요건처분 — 그 거절도 psql 앞에서 끝난다(질의 0 회)"

# ⓗ3 **그 거절 문면이 authority 의 자격도 가린다**(M17/17E · 17I R6-7 의 미측정 축). 위가 `?` 뒤를
# 쟀다면 여기는 `//사용자:암호@호스트` 쪽이다 — `?` 가 없는 URL 이라 앞의 가림이 아무것도 자르지
# 않고, authority 가림을 지우면 표식이 문면에 축어로 나온다.
_rd_reset
SHIM_COMPOSE_PS_ID=pgfake SHIM_CONFIG_FILE="$T/cfg-otherdb-auth.json" _run "$RD_SCRIPT" "${RD_ARGS[@]}"
_expect_rc 3 "요건처분 — authority 에 자격이 실린 URL 도 대조에서 걸린다"
_expect_text '<자격 생략>' "요건처분 — 그 문면이 authority 를 **가린 자리**로 바꾼다"
_expect_no_text "$RD_AUTH_PROBE" "요건처분 — authority 의 값이 문면에 축어로 나오지 않는다"
_expect_no_log ' psql ' "요건처분 — 그 거절도 psql 앞에서 끝난다(질의 0 회)"

# ⓒ **대상 식별이 실패하면 질의 전에 끝난다** — 셋을 각각 잰다(Codex r3 high ②).
_rd_reset
SHIM_CONFIG_FILE="$T/cfg-othername.json" _run "$RD_SCRIPT" "${RD_ARGS[@]}"
_expect_rc 3 "요건처분 — 해석된 프로젝트 이름이 잠금과 다르면 처분하지 않는다"
_expect_no_log ' psql ' "요건처분 — 그 거절이 psql 앞에서 끝난다"
_rd_reset
_rd_saved_current="$(cat "$T/state/current")"
: > "$T/state/current"
_run "$RD_SCRIPT" "${RD_ARGS[@]}"
_expect_rc 3 "요건처분 — 반입 기록이 비면 처분하지 않는다(릴리즈 태그를 읽지 못했다)"
_expect_no_log ' psql ' "요건처분 — 그 거절도 psql 앞에서 끝난다"
printf '%s\n' "$_rd_saved_current" > "$T/state/current"
unset _rd_saved_current
_rd_reset
SHIM_GIT_HEAD="$OTHER_SHA" _run "$RD_SCRIPT" "${RD_ARGS[@]}"
_expect_rc 3 "요건처분 — 다른 커밋의 트리에서는 처분하지 않는다"
_expect_no_log ' psql ' "요건처분 — 그 거절도 psql 앞에서 끝난다"

# ⓓ **확인 플래그가 없으면 지우지 않는다.**
_rd_reset
_run "$RD_SCRIPT" --env-file "$T/env/prod.env" --state-dir "$T/state" --project "$PROJ"
_expect_rc 3 "요건처분 — 확인 플래그가 없으면 처분하지 않는다"
_expect_no_log ' psql ' "요건처분 — 그 거절이 psql 앞에서 끝난다"

# ⓔ **도는 run 이 있으면 미룬다**(4) — 잠금이 처분과 수집을 가른다(Codex r3 high ③의 짝).
_rd_reset
_hold_lock "${BIDVECTOR_PROD_LOCK_DIR}/prod.${PROJ}.lock"
_run "$RD_SCRIPT" "${RD_ARGS[@]}"
_expect_rc 4 "요건처분 — 프로젝트 잠금이 잡혀 있으면 **미룬다**(4)"
_expect_no_log ' psql ' "요건처분 — 그 미룸이 psql 앞에서 끝난다"
_release_lock
_rd_reset

echo "== 탈퇴 파기(prod-account-purge.sh) — 지울 DB 실측 · 자격 비노출 · 제동 (M17/17E 수정 라운드 1)"
# **r1 까지 이 래퍼의 거동을 재는 경우가 0 이었다**(verifier r1 F-5): 가드가 보던 것은 종료 코드
# 등식과 백틱 모집단뿐이라, 「지울 DB 대조」 호출을 통째로 지워도 초록이었다. 여기서 재는 축은 넷이다 —
#   ① **지울 DB 가 돌고 있는 app 의 DB 인가**(해석값이 아니라 컨테이너 실측 · 판정 불가 갈래 전수)
#   ② **자격이 추적에도 나오지 않는가**(xtrace 를 실제로 켜고 합성 표식을 찾는다 · 양성 대조 포함)
#   ③ **자격 파일 권한**
#   ④ **제동 코드 5 와 상한 인자**
# 거절은 전부 **컨테이너 실행 전**이어야 한다 — 그 사실을 `run --rm` 의 부재로 센다.
AP_SCRIPT=./tools/prod-account-purge.sh
AP_CRED="$T/owner.credential"
AP_CRED_LOOSE="$T/owner-loose.credential"
# 합성 자격 표식 — 운영 어디에도 없다. 이 파일이 짓고 이 파일이 지운다.
AP_CRED_PROBE=ap-guard-owner-cred-probe-0000
# URL 의 authority 에 실린 자격 — 소유자 자격과 **다른 축**이다(verifier r2 N-2). 합성 값이다.
AP_URL_PROBE=ap-guard-url-cred-probe-0000
AP_OWNER=ap_guard_owner_role
printf '%s\n' "$AP_CRED_PROBE" > "$AP_CRED"
chmod 400 "$AP_CRED"
printf '%s\n' "$AP_CRED_PROBE" > "$AP_CRED_LOOSE"
chmod 644 "$AP_CRED_LOOSE"
AP_ARGS=(--env-file "$T/env/prod.env" --state-dir "$T/state" --project "$PROJ"
  --owner-credential-file "$AP_CRED" --owner-username "$AP_OWNER")
# fixture 의 기대 URL — `POSTGRES_DB` 기본값(`x`)에서 **유도한다**(손으로 적지 않는다).
AP_LIVE_JDBC="jdbc:postgresql://postgres:5432/$(jq -r '.services.postgres.environment.POSTGRES_DB' "$T/cfg.json")"

# ⓐ 전제가 서면 **일회 컨테이너를 띄운다** — 자격은 **이름만** 실린다.
SHIM_COMPOSE_PS_ID=appfake SHIM_APP_ENV_JDBC="$AP_LIVE_JDBC" _run "$AP_SCRIPT" "${AP_ARGS[@]}"
_expect_rc 0 "탈퇴파기 — 전제가 서면 돈다"
_expect_log 'run --rm' "탈퇴파기 — 일회 컨테이너를 띄운다"
_expect_log '\-e BIDVECTOR_PERSISTENCE_CREDENTIAL' "탈퇴파기 — 자격은 **이름만** 싣는다"
_expect_log '\-e BIDVECTOR_PERSISTENCE_JDBCURL' "탈퇴파기 — 검증한 대상을 러너에 **고정**한다"
_expect_no_log "$AP_CRED_PROBE" "탈퇴파기 — 자격 **값**이 argv 에 없다"
_expect_log 'bidvector.purge.mode=once' "탈퇴파기 — 러너를 켠다"
_expect_no_log 'max-accounts' "탈퇴파기 — 상한을 주지 않으면 그 인자를 싣지 않는다(기본은 러너의 정책 값)"

# ⓑ **돌고 있는 app 이 다른 DB** — 해석값은 멀쩡한데 컨테이너가 옛 DB 를 쓰는 세계다.
SHIM_COMPOSE_PS_ID=appfake SHIM_APP_ENV_JDBC='jdbc:postgresql://postgres:5432/app_live' \
  _run "$AP_SCRIPT" "${AP_ARGS[@]}"
_expect_rc 3 "탈퇴파기 — 돌고 있는 app 이 다른 DB 면 지우지 않는다"
_expect_text '돌고 있는 app 이 붙은 DB' "탈퇴파기 — 그 사유를 말한다"
_expect_no_log 'run --rm' "탈퇴파기 — 그 거절이 **컨테이너 실행 전**에 끝난다"

# ⓒ **env 의 두 값이 함께 바뀐 세계**(Codex r1 blocker 의 바로 그 꼴). 해석된 둘끼리는 여전히 같아
# 앞 대조가 통과하고, 어긋남을 보는 것은 **컨테이너 실측**뿐이다. 이 경우가 없으면 그 blocker 의
# 처방이 측정 밖이다.
SHIM_COMPOSE_PS_ID=appfake SHIM_CONFIG_FILE="$T/cfg-bothdb.json" SHIM_APP_ENV_JDBC="$AP_LIVE_JDBC" \
  _run "$AP_SCRIPT" "${AP_ARGS[@]}"
_expect_rc 3 "탈퇴파기 — env 의 DB 이름과 JDBC 가 **함께** 바뀌어도 걸린다"
_expect_text '돌고 있는 app 이 붙은 DB' "탈퇴파기 — 그 사유가 **실측 대조**의 것이다"
_expect_no_log 'run --rm' "탈퇴파기 — 그 거절도 컨테이너 실행 전에 끝난다"

# ⓒ2 **해석값 대조는 따로 선다**(변이로 드러난 자리). 위 ⓑⓒ 는 **실측 대조**가 지므로 그 하나만
# 남겨도 초록이다 — 둘을 가르는 세계는 「해석된 설정은 다른 DB 를 가리키는데 돌고 있는 app 은
# 아직 옳은 DB 에 있다」이고, 그때 거절하는 것은 해석값 대조뿐이다. 다음 기동이 app 을 다른 DB 로
# 옮길 설정 위에서 되돌릴 수 없는 삭제를 돌리지 않는다.
SHIM_COMPOSE_PS_ID=appfake SHIM_CONFIG_FILE="$T/cfg-otherdb.json" SHIM_APP_ENV_JDBC="$AP_LIVE_JDBC" \
  _run "$AP_SCRIPT" "${AP_ARGS[@]}"
_expect_rc 3 "탈퇴파기 — 해석된 설정이 다른 DB 를 가리키면 지우지 않는다(돌고 있는 app 이 옳아도)"
_expect_text 'app 이 붙는 DB 가 지울 대상과 다르다' "탈퇴파기 — 그 사유가 **해석값 대조**의 것이다"
_expect_no_log 'run --rm' "탈퇴파기 — 그 거절도 컨테이너 실행 전에 끝난다"

# ⓓ~ⓕ **판정 불가는 「같다」가 아니다** — 셋을 각각 잰다.
SHIM_COMPOSE_PS_ID="" _run "$AP_SCRIPT" "${AP_ARGS[@]}"
_expect_rc 3 "탈퇴파기 — 실행 중인 app 컨테이너가 없으면 지우지 않는다"
_expect_text '실행 중인 app 컨테이너가 없다' "탈퇴파기 — 그 사유를 말한다"
_expect_no_log 'run --rm' "탈퇴파기 — 그 거절이 컨테이너 실행 전에 끝난다"

SHIM_COMPOSE_PS_ID="$(printf 'appfake\nappfake2')" SHIM_APP_ENV_JDBC="$AP_LIVE_JDBC" \
  _run "$AP_SCRIPT" "${AP_ARGS[@]}"
_expect_rc 3 "탈퇴파기 — app 컨테이너가 둘이면 판정 불가로 선다"
_expect_no_log 'run --rm' "탈퇴파기 — 그 거절이 컨테이너 실행 전에 끝난다"

SHIM_COMPOSE_PS_ID=appfake SHIM_APP_ENV_RC=1 _run "$AP_SCRIPT" "${AP_ARGS[@]}"
_expect_rc 3 "탈퇴파기 — 컨테이너 설정을 읽지 못하면 판정 불가로 선다"
_expect_no_log 'run --rm' "탈퇴파기 — 그 거절이 컨테이너 실행 전에 끝난다"

SHIM_COMPOSE_PS_ID=appfake SHIM_APP_ENV_JDBC="" _run "$AP_SCRIPT" "${AP_ARGS[@]}"
_expect_rc 3 "탈퇴파기 — 그 변수가 비어 있으면 판정 불가로 선다(빈 값을 「같다」로 접지 않는다)"
_expect_no_log 'run --rm' "탈퇴파기 — 그 거절이 컨테이너 실행 전에 끝난다"

SHIM_COMPOSE_PS_ID=appfake SHIM_APP_ENV_JDBC="$AP_LIVE_JDBC" SHIM_APP_ENV_DUP="$AP_LIVE_JDBC" \
  _run "$AP_SCRIPT" "${AP_ARGS[@]}"
_expect_rc 3 "탈퇴파기 — 그 변수가 둘로 나오면 판정 불가로 선다"
_expect_no_log 'run --rm' "탈퇴파기 — 그 거절이 컨테이너 실행 전에 끝난다"

# ⓖ **자격 파일 권한** — runbook 이 `0400` 으로 적고 설치가 그렇게 둔다. 넓으면 거절이다.
SHIM_COMPOSE_PS_ID=appfake SHIM_APP_ENV_JDBC="$AP_LIVE_JDBC" \
  _run "$AP_SCRIPT" --env-file "$T/env/prod.env" --state-dir "$T/state" --project "$PROJ" \
  --owner-credential-file "$AP_CRED_LOOSE" --owner-username "$AP_OWNER"
_expect_rc 3 "탈퇴파기 — 자격 파일 권한이 0400 이 아니면 지우지 않는다"
_expect_no_log 'run --rm' "탈퇴파기 — 그 거절이 컨테이너 실행 전에 끝난다"

# ⓗ **추적을 켜도 자격 값이 나오지 않는다**(code-review r1 MEDIUM · Codex r1 high). 앞 판은
# `VAR="$(cat …)"` 였고 bash 의 xtrace 는 대입을 **확장된 값으로** 찍는다.
#
# **양성 대조가 같은 run 에 있다**: 자격이 아닌 값(소유자 이름)은 추적에 **보여야** 한다 — 안 보이면
# 이 단언은 「추적이 아예 안 켜졌다」와 구별되지 않는다.
SHIM_COMPOSE_PS_ID=appfake SHIM_APP_ENV_JDBC="$AP_LIVE_JDBC" \
  _run bash -x "$AP_SCRIPT" "${AP_ARGS[@]}"
_expect_rc 0 "탈퇴파기(xtrace) — 추적을 켜도 그대로 돈다"
_expect_text "$AP_OWNER" "탈퇴파기(xtrace) — **추적이 실제로 켜졌다**(자격 아닌 값은 보인다)"
_expect_no_text "$AP_CRED_PROBE" "탈퇴파기(xtrace) — 자격 **값**이 추적에 나오지 않는다"

# ⓘ **상한 인자** — 주면 러너에 실리고, 모양이 틀리면 전제 실패(3)다. 러너까지 가서 바인딩으로
# 죽으면 그 run 은 `1`(러너 예외)이 되어 운영자가 「파기가 터졌다」로 읽는다.
SHIM_COMPOSE_PS_ID=appfake SHIM_APP_ENV_JDBC="$AP_LIVE_JDBC" \
  _run "$AP_SCRIPT" "${AP_ARGS[@]}" --max-accounts 9
_expect_rc 0 "탈퇴파기 — 상한을 주면 그대로 돈다"
_expect_log 'bidvector.purge.max-accounts=9' "탈퇴파기 — 그 값이 러너 인자로 실린다"

SHIM_COMPOSE_PS_ID=appfake SHIM_APP_ENV_JDBC="$AP_LIVE_JDBC" \
  _run "$AP_SCRIPT" "${AP_ARGS[@]}" --max-accounts 0
_expect_rc 3 "탈퇴파기 — 상한 0 은 전제 실패다(러너 예외로 흘리지 않는다)"
_expect_no_log 'run --rm' "탈퇴파기 — 그 거절이 컨테이너 실행 전에 끝난다"

SHIM_COMPOSE_PS_ID=appfake SHIM_APP_ENV_JDBC="$AP_LIVE_JDBC" \
  _run "$AP_SCRIPT" "${AP_ARGS[@]}" --max-accounts many
_expect_rc 3 "탈퇴파기 — 상한이 정수가 아니면 전제 실패다"
_expect_no_log 'run --rm' "탈퇴파기 — 그 거절이 컨테이너 실행 전에 끝난다"

# ⓘ2 **자릿수 상한**(cr r2 LOW) — 「비었나 · 숫자 아닌가 · 0 인가」 셋은 `99999999999999` 를
# 통과시키고 그 값은 러너의 `Int` 바인딩에서 죽어 **1**(러너 예외)이 된다. 인자 실수는 전제 실패여야
# 한다 — 운영자가 보는 것이 「파기가 터졌다」면 안 된다.
SHIM_COMPOSE_PS_ID=appfake SHIM_APP_ENV_JDBC="$AP_LIVE_JDBC" \
  _run "$AP_SCRIPT" "${AP_ARGS[@]}" --max-accounts 99999999999999
_expect_rc 3 "탈퇴파기 — 상한이 Int 범위를 넘으면 전제 실패다(러너 예외로 흘리지 않는다)"
_expect_no_log 'run --rm' "탈퇴파기 — 그 거절도 컨테이너 실행 전에 끝난다"

# ⓗ2 **거부 경로의 xtrace 에도 URL 의 자격이 나오지 않는다**(verifier r2 N-2). 문면 가림
# (`<자격 생략>`)은 추적 아래에서 무력하다 — 대조 호출과 고정 대입이 추적 꺼진 범위 **안**에
# 있어야 닫힌다. 돌고 있는 app 의 URL 에 자격이 실린 세계로 잰다(그 값은 기대 꼴과 달라 거부로 간다).
SHIM_COMPOSE_PS_ID=appfake SHIM_APP_ENV_JDBC="jdbc:postgresql://app:${AP_URL_PROBE}@postgres:5432/app_live" \
  _run bash -x "$AP_SCRIPT" "${AP_ARGS[@]}"
_expect_rc 3 "탈퇴파기(xtrace) — 자격이 실린 URL 의 거부도 전제 실패다"
_expect_text "$AP_OWNER" "탈퇴파기(xtrace · 거부) — **추적이 실제로 켜졌다**(자격 아닌 값은 보인다)"
_expect_text '<자격 생략>' "탈퇴파기(xtrace · 거부) — 거절 문면이 authority 를 가린 자리로 바꾼다"
_expect_no_text "$AP_URL_PROBE" "탈퇴파기(xtrace · 거부) — URL 에 실린 자격이 추적에도 나오지 않는다"
_expect_no_log 'run --rm' "탈퇴파기(xtrace · 거부) — 그 거절이 컨테이너 실행 전에 끝난다"

# ⓙ **제동 코드** — 러너가 `5` 를 내면 래퍼는 그 값을 그대로 내고 처치를 말한다(번역하지 않는다).
SHIM_COMPOSE_PS_ID=appfake SHIM_APP_ENV_JDBC="$AP_LIVE_JDBC" SHIM_RUN_RC=5 \
  _run "$AP_SCRIPT" "${AP_ARGS[@]}"
_expect_rc 5 "탈퇴파기 — 러너의 제동 코드를 그대로 낸다"
_expect_text 'max-accounts' "탈퇴파기 — 그 문면이 처치(상한을 그 run 에 한해 올린다)를 말한다"

# ⓚ **러너의 코드 밖은 7 로 번역한다** — 제동 코드를 더해도 그 번역이 그대로 선다.
SHIM_COMPOSE_PS_ID=appfake SHIM_APP_ENV_JDBC="$AP_LIVE_JDBC" SHIM_RUN_RC=137 \
  _run "$AP_SCRIPT" "${AP_ARGS[@]}"
_expect_rc 7 "탈퇴파기 — 러너의 셋 밖은 7 로 낸다"

echo "== 재승격 갈래(prod-opening-promote.sh --repromote) — 낙찰 표식이 고른다 · 평시 무변경 (M16/16A2 F-1)"
# verifier F-1 의 처방 ⓒ. 재는 축은 다섯이다 —
#   ① **평시 갈래가 낙찰 상태를 읽지 않는다** — 낙찰 표식 네 상태에서 평시 선택과 argv 가 **같다**
#   ② 인자 — `--award-cover-weeks` 는 `--repromote` 없이는 거절 · k 하한
#   ③ **F-1 회귀 방어** — 낙찰 표식이 선 뒤 재승격이 그 공고주를 고른다
#   ④ 덮는 낙찰 주 하나라도 미완이면 고르지 않는다(호출 0) · 재승격 뒤 다시 고르지 않는다
#   ⑤ **구조** — `award-list` 를 파일 시스템에서 보는 호출이 재승격 선택 함수 **안에만** 있다
RP_SCRIPT=./tools/prod-opening-promote.sh
RP_K=5
# 재승격이 쓰는 표식 셋. `.promoted` 는 평시가, `.complete` 는 낙찰 수집이 세운다 — 여기서는 fixture 다.
_rp_promoted() { ( umask 077 && : > "$OP_BRANCH/${1}.promoted" ); }
_rp_award_done() { # <주…> — 낙찰 갈래의 완결 표식
  local w
  install -d -m 2700 "$AW_BRANCH"
  for w in "$@"; do ( umask 077 && printf 'x' > "$AW_BRANCH/${w}.complete" ); done
}
# 주 라벨을 k+1 개 — 래퍼의 계산을 다시 부르지 않고 **같은 값을 따로** 적어 둔다.
RP_COVER=(2026-W41 2026-W42 2026-W43 2026-W44 2026-W45 2026-W46)
# 평시 갈래가 고를 주가 서도록 그 주의 디렉터리와 완결 표식을 둔다(승격은 디렉터리를 만들지 않는다).
_rp_reset() {
  rm -rf "${OP_BRANCH:?}" "${AW_BRANCH:?}"
  install -d -m 2700 "$OP_BRANCH"
  install -d -m 2770 "$OP_BRANCH/$OP_FIRST_WEEK"
  ( umask 077 && : > "$OP_BRANCH/${OP_FIRST_WEEK}.complete" )
}
RP_ARGS=("${OP_PROM_BASE[@]}" --run-state-root "$RSROOT" --first-week "$OP_FIRST_WEEK" \
  --maturity-lag "$OP_L" --promote-mem 4g --heap "$OP_PROM_HEAP")
RP_RE_ARGS=("${RP_ARGS[@]}" --repromote --award-cover-weeks "$RP_K")
# 기대 argv — **평시와 재승격이 같은 항목열이다**(갈리는 것은 주 선택과 표식뿐이다).
_rp_expect_run() { # <주>
  _op_run_argv_head
  printf 'run\037--rm\037-T\037--no-deps\037--pull\037never\037--name\037%s-app-run-opening-promote' "$PROJ"
  printf '\037-v\037%s/opening/%s:%s' "$RSROOT" "$1" "$OP_IN_CONTAINER"
  printf '\037-e\037SPRING_MAIN_WEB_APPLICATION_TYPE=none'
  printf '\037-e\037JDK_JAVA_OPTIONS=-Xmx%s\037app' "$OP_PROM_HEAP"
  printf '\037--bidvector.opening-promote.mode=once'
  printf '\037--bidvector.opening-promote.run-state-dir=%s' "$OP_IN_CONTAINER"
  printf '\037--bidvector.opening-promote.reference-date=%s' "$KST_TODAY"
  printf '\n'
}

# ── ① 평시 갈래가 낙찰 상태를 읽지 않는다 ─────────────────────────────────────
# 낙찰 표식을 **네 상태**로 두고 평시 run 의 argv 항목열이 **모두 같은지** 본다. 평시 선택이 낙찰
# 상태를 조금이라도 읽으면 넷 가운데 하나가 갈린다.
# **상태마다 셋을 함께 본다**(verifier r2 R2-1): argv 항목열 · **평시 표식이 섰는가** · 재승격 표식이
# 서지 않았는가. 앞 판은 표식을 **넷째 상태 뒤 한 번만** 봤고, 그래서 평시가 낙찰 경로를 직접 읽어
# **표식 세우기를 미루는** 변이(r2m1)가 초록이었다 — 계약이 금지한 「표본 시계를 낙찰에 묶는다」 그
# 자체다. 열거를 늘리지 않고 **행동으로** 닫는다.
_rp_plain_argv() { # <라벨>
  : > "$SHIM_ARGV_LOG"
  rm -f "$OP_BRANCH/${OP_FIRST_WEEK}.promoted" "$OP_BRANCH/${OP_FIRST_WEEK}.award-promoted"
  _run "$RP_SCRIPT" "${RP_ARGS[@]}"
  _expect_rc 0 "재승격 — 평시 run 이 돈다(${1})"
  _op_argv_seq_check "평시 승격(${1})" "$(_rp_expect_run "$OP_FIRST_WEEK")"
  if [ -e "$OP_BRANCH/${OP_FIRST_WEEK}.promoted" ]; then
    _ok "평시 승격(${1}) — **평시 표식이 선다**(낙찰 상태가 진도를 미루지 못한다)"
  else
    _bad "평시 승격(${1}) — 평시 표식이 서지 않았다 — 낙찰 갈래의 상태가 표본 시계를 묶었다"
  fi
  if [ ! -e "$OP_BRANCH/${OP_FIRST_WEEK}.award-promoted" ]; then
    _ok "평시 승격(${1}) — 재승격 표식은 서지 않는다"
  else
    _bad "평시 승격(${1}) — 평시 run 이 재승격 표식을 세웠다(갈래가 섞였다)"
  fi
}
_rp_reset; _rp_plain_argv '낙찰 자리 없음'
_rp_reset; install -d -m 2700 "$AW_BRANCH"; _rp_plain_argv '낙찰 갈래 디렉터리만'
_rp_reset; _rp_award_done "$OP_FIRST_WEEK"; _rp_plain_argv '낙찰 표식 하나'
_rp_reset; _rp_award_done "${RP_COVER[@]}"; _rp_plain_argv '낙찰 표식 전부'
# ── ② 인자 ────────────────────────────────────────────────────────────────────
_rp_reject() { # <라벨> <인자…>
  local name="$1"; shift
  _run "$RP_SCRIPT" "$@"
  _expect_rc 3 "재승격 — 인자 ${name}: 거절한다"
  _expect_no_log ' run --rm' "재승격 — 인자 ${name}: 그 거절이 compose run 앞에서 끝난다"
}
_rp_reset
_rp_reject '--award-cover-weeks 를 --repromote 없이' "${RP_ARGS[@]}" --award-cover-weeks 5
for _bad_k in 0 1 4 abc ''; do
  _rp_reject "--award-cover-weeks ${_bad_k:-(빈 값)}" "${RP_ARGS[@]}" --repromote --award-cover-weeks "$_bad_k"
done
unset _bad_k
# **k 는 두 끝이 다 있다**(verifier r2 R2-4) — 큰 값은 「더 안전」이 아니라 **조용한 무작동**이고,
# 승격의 읽기가 보존 창 안의 원문만 보므로 그 창을 넘기면 그 주가 영구히 빠진다. 경계를 **네 점**으로
# 잰다: 하한 −1(위에서 4 를 거절) · 하한(아래 ③ 이 통과를 든다) · 상한 · 상한 +1.
_rp_reject '--award-cover-weeks 27(상한 +1)' "${RP_ARGS[@]}" --repromote --award-cover-weeks 27
_rp_reject '--award-cover-weeks 99' "${RP_ARGS[@]}" --repromote --award-cover-weeks 99
_rp_reset; _rp_award_done "${RP_COVER[@]}"; _rp_promoted "$OP_FIRST_WEEK"
_run "$RP_SCRIPT" "${RP_ARGS[@]}" --repromote --award-cover-weeks 26
_expect_rc 0 "재승격 — 상한 그 값(26)은 **받는다**(경계가 열린 쪽이다)"
_expect_text '아직 미완이다' "재승격 — k 26 에서는 덮는 주가 모자라 그 사유로 멈춘다"
# `--repromote` 만 주면 k 는 기본값(하한)이다 — 아래 ③ 이 그 갈래로 돈다.

# ── ③ F-1 회귀 방어 — 낙찰 표식이 선 뒤 재승격이 그 공고주를 고른다 ──────────
_rp_reset
_rp_promoted "$OP_FIRST_WEEK"
_rp_award_done "${RP_COVER[@]}"
: > "$SHIM_ARGV_LOG"
_run "$RP_SCRIPT" "${RP_RE_ARGS[@]}"
_expect_rc 0 "재승격 — 평시가 마감하고 덮는 낙찰 주가 전부 완결이면 **그 주를 고른다**(F-1 회귀 방어)"
_expect_text "\*\*재승격\*\* 주 ${OP_FIRST_WEEK}" "재승격 — 고른 주와 갈래를 문면에 보인다"
_op_argv_seq_check '재승격' "$(_rp_expect_run "$OP_FIRST_WEEK")"
if [ -e "$OP_BRANCH/${OP_FIRST_WEEK}.award-promoted" ]; then
  _ok "재승격 — COMPLETE 뒤에 재승격 표식이 선다"
else
  _bad "재승격 — 재승격 표식이 서지 않았다"
fi
# **기본 k 로도 같은 답이다**(인자를 생략한 호출).
_rp_reset; _rp_promoted "$OP_FIRST_WEEK"; _rp_award_done "${RP_COVER[@]}"
_run "$RP_SCRIPT" "${RP_ARGS[@]}" --repromote
_expect_rc 0 "재승격 — k 를 생략하면 하한이 기본값이다"
_expect_text "\*\*재승격\*\* 주 ${OP_FIRST_WEEK}" "재승격 — 기본 k 에서도 그 주를 고른다"

# ── ④ 멈추는 자리 둘 ──────────────────────────────────────────────────────────
# ⓐ 평시가 아직 마감하지 않았다 → exit 0 · 호출 0
_rp_reset; _rp_award_done "${RP_COVER[@]}"
_run "$RP_SCRIPT" "${RP_RE_ARGS[@]}"
_expect_rc 0 "재승격 — 평시 표식이 없으면 **exit 0**(평시를 앞서지 않는다)"
_expect_text '평시 승격이 아직 주' "재승격 — 그 결말이 사유를 말한다"
_expect_no_log ' run --rm' "재승격 — 그 결말에서 호출 0"
# ⓑ 덮는 낙찰 주 **하나**가 미완이다 → exit 0 · 호출 0 (마지막 주만 뺀다 — 경계)
_rp_reset; _rp_promoted "$OP_FIRST_WEEK"
_rp_award_done "${RP_COVER[@]:0:5}"
_run "$RP_SCRIPT" "${RP_RE_ARGS[@]}"
_expect_rc 0 "재승격 — 덮는 낙찰 주 하나가 미완이면 고르지 않는다(마지막 주 ${RP_COVER[5]})"
_expect_text "${RP_COVER[5]} 가 아직 미완이다" "재승격 — 미완인 주를 문면에 보인다(k 경계)"
_expect_no_log ' run --rm' "재승격 — 그 결말에서 호출 0"
# ⓒ 재승격 표식이 있으면 다시 고르지 않는다 — 다음 주로 가고 그 주는 미마감이다
_rp_reset; _rp_promoted "$OP_FIRST_WEEK"; _rp_award_done "${RP_COVER[@]}"
( umask 077 && : > "$OP_BRANCH/${OP_FIRST_WEEK}.award-promoted" )
_run "$RP_SCRIPT" "${RP_RE_ARGS[@]}"
_expect_rc 0 "재승격 — 재승격 표식이 있는 주는 다시 고르지 않는다"
_expect_text "평시 승격이 아직 주 ${OP_W42}" "재승격 — 건너뛴 뒤 **다음** 주를 본다"
_expect_no_log ' run --rm' "재승격 — 그 결말에서 호출 0"

# ── ⑥ 종료 코드 × 재승격 표식 — 표식은 `COMPLETE` 뒤에만 선다 ────────────────
# verifier r2 R2-2: 현 코드는 옳지만 그 사실이 **고정돼 있지 않았다**(러너 1 뒤에도 표식을 세우는
# 변이가 초록이었다). 그 표식이 서면 그 주는 **영구히** 재승격되지 않는다 — 낙찰 원문이 조용히 빠진다.
# 수집 래퍼의 `_aw_marker_case` 와 같은 꼴로 표를 잰다.
#
# **평시 표식을 건드리지 않는 것도 함께 본다**(cr r2 LOW) — fixture 의 `.promoted` 에 표지 바이트를
# 넣고 크기가 보존되는지 센다.
#
# **이 단언이 보는 것은 삭제와 「크기가 바뀌는」 덮어쓰기까지다**(16A2 verifier r3 R3-2 정정). 앞 판
# 주석의 「같은 크기 덮어쓰기까지 보려면 크기가 1 이어야 한다」는 **틀렸다** — 크기 1 도 같은 크기의
# 다른 내용을 가르지 못한다(1 바이트를 다른 1 바이트로 덮는 변이가 초록이다, r3 실측 v6). 내용까지
# 보려면 다이제스트나 mtime 을 함께 재야 하고 그것은 거동 변경이다. 실해가 없는 이유는 평시 갈래가
# 그 표식을 `-e` 로만 보기 때문이다 — 내용을 읽는 날에는 이 단언을 먼저 세워야 한다.
_rp_marker_case() { # <러너 종료 코드> <기대 래퍼 코드> <재승격 표식이 서야 하는가 yes|no>
  local rrc="$1" want="$2" expect="$3" stamp
  _rp_reset
  ( umask 077 && printf 'p' > "$OP_BRANCH/${OP_FIRST_WEEK}.promoted" )
  _rp_award_done "${RP_COVER[@]}"
  stamp="$(stat -c '%s' "$OP_BRANCH/${OP_FIRST_WEEK}.promoted")"
  : > "$SHIM_LOG"; _shim_seq_reset; RUN_RC=0
  SHIM_RUN_RC="$rrc" "$RP_SCRIPT" "${RP_RE_ARGS[@]}" > "$T/out" 2> "$T/err" || RUN_RC=$?
  _expect_rc "$want" "재승격 — 러너 종료 ${rrc} → 래퍼 ${want}"
  if [ "$expect" = yes ] && [ -e "$OP_BRANCH/${OP_FIRST_WEEK}.award-promoted" ]; then
    _ok "재승격 — 러너 ${rrc}: 재승격 표식이 선다"
  elif [ "$expect" = no ] && [ ! -e "$OP_BRANCH/${OP_FIRST_WEEK}.award-promoted" ]; then
    _ok "재승격 — 러너 ${rrc}: 재승격 표식이 **서지 않는다**(그 표식이 서면 그 주는 영구히 빠진다)"
  else
    _bad "재승격 — 러너 ${rrc}: 표식 기대 ${expect} 인데 실제는 $([ -e "$OP_BRANCH/${OP_FIRST_WEEK}.award-promoted" ] && echo 있음 || echo 없음)"
  fi
  if [ "$(stat -c '%s' "$OP_BRANCH/${OP_FIRST_WEEK}.promoted" 2>/dev/null || echo x)" = "$stamp" ]; then
    _ok "재승격 — 러너 ${rrc}: **평시 표식을 건드리지 않는다**(표지 바이트가 그대로다)"
  else
    _bad "재승격 — 러너 ${rrc}: 평시 표식이 바뀌었다(크기 ${stamp} → $(stat -c '%s' "$OP_BRANCH/${OP_FIRST_WEEK}.promoted" 2>/dev/null || echo 없음)) — 두 갈래의 진도가 섞인다"
  fi
}
_rp_marker_case 0 0 yes
_rp_marker_case 1 1 no
_rp_marker_case 2 2 no
_rp_marker_case 3 5 no
_rp_marker_case 4 6 no
_rp_marker_case 137 7 no

# ── ⑤ 구조 — `award-list` 를 보는 호출이 재승격 선택 함수 안에만 있다 ─────────
# 좌표가 아니라 **이름**으로 자른다(함수 머리부터 첫 번째 닫는 `}` 까지). 그 밖에서 낙찰 표식 경로를
# 짓는 호출이 있으면 평시 갈래가 그 상태를 읽을 수 있다는 뜻이다.
# **호출 이름이 아니라 토큰으로 센다**(verifier r2 R2-1). 앞 판은 `_award_complete_marker "` 문자열의
# 수를 맞댔고, 그래서 평시가 `${_PROD_RUN_STATE_ABS}/${OPENING_AWARD_BRANCH_DIR}/…` 를 **직접** 조립해
# 읽는 변이를 보지 못했다. 재는 어휘를 `award-list`·`OPENING_AWARD_BRANCH_DIR` 두 토큰으로 넓히면 그
# 경로를 짓는 **모든** 꼴이 든다 — 함수 이름을 쓰든 문자열을 이어 붙이든.
#
# **셋을 빼고 센다**: 상수 선언 한 줄 · 그 상수를 쓰는 표식 함수 한 줄 · 인자 어휘(`--award-cover-weeks`)
# 와 변수 이름(`AWARD_COVER_*`)은 경로를 짓지 않는다. 그래서 모집단은 **주석이 아닌 줄 가운데 두 토큰을
# 담은 것**이고, 허용 자리는 그 둘과 재승격 선택 함수 본문뿐이다.
rp_fn="$(awk '/^_repromote_select_week\(\) \{$/ {inb=1} inb {print} inb && /^\}$/ {exit}' "$RP_SCRIPT")"
rp_fn_n="$(printf '%s\n' "$rp_fn" | command grep -c '')"
# 두 토큰을 담은 **비주석** 줄 전수(선언·표식 함수 둘은 허용 자리라 뺀다).
# **허용 자리는 둘뿐이다** — 상수 선언과 그 상수를 쓰는 표식 함수. 그 둘을 뺀 **나머지가 0** 이어야
# 한다.
#
# **정본은 행동 대조이고 이 토큰 술어는 보조다**(16A2 verifier r3 R3-1 정정). 앞 판 주석·커밋 문면의
# 「경로를 짓는 꼴이 이름 호출이든 문자열 이어 붙이기든 전부 든다」는 **사실이 아니다** — r3 실측에서
# 문자열 이어 붙이기·변수 경유 호출·우회 함수 셋이 이 술어를 **초록으로** 지났다. 그 셋을 잡는 것은
# 아래 **네 상태 행동 대조**(낙찰 표식의 네 꼴 각각에서 평시 표식이 서고 재승격 표식은 서지 않는다)이고,
# r3 의 변이 넷이 전부 그쪽에서 붉었다. 이 술어가 더하는 것은 **가장 값싼 꼴 하나**(평시가 그 경로를
# 직접 조립한다)를 변이 이름까지 가리켜 붉히는 것이다.
#
# **공허함을 어휘의 전체 수로 막는다**: 허용 밖이 0 인 것은 「어휘가 아무것도 안 맞춘다」와 구별되지
# 않으므로, **허용 포함 전체 수가 2 이상**인지도 함께 센다(토큰 둘이 실제로 이 파일에 있다는 뜻이다).
# 그 셈은 **주석 줄까지** 세므로(오늘 다섯 가운데 셋이 주석) 코드 줄에서 토큰이 다 사라진 판도 이 조건을
# 지난다(r3 변이 v8) — 비공허 조건을 비주석 줄 수로 옮기는 것은 술어 변경이라 별 slice 다.
# 변이 r2m1(평시가 그 경로를 직접 조립해 읽는다)이 허용 밖을 1 로 올려 붉는다.
rp_tok_all="$(command grep -cE 'award-list|OPENING_AWARD_BRANCH_DIR' "$RP_SCRIPT" || true)"
rp_tok_out="$(command grep -nE 'award-list|OPENING_AWARD_BRANCH_DIR' "$RP_SCRIPT" \
  | command grep -vE ':[[:space:]]*#' \
  | command grep -vE '^[0-9]+:OPENING_AWARD_BRANCH_DIR=' \
  | command grep -vE '^[0-9]+:_award_complete_marker\(\) \{' \
  | command grep -c '' || true)"
# 이름 축도 함께 든다 — 표식 함수를 **부르는** 자리가 전부 재승격 선택 함수 안인가.
rp_call_all="$(command grep -c '_award_complete_marker "' "$RP_SCRIPT" || true)"
rp_call_in="$(printf '%s\n' "$rp_fn" | command grep -c '_award_complete_marker "' || true)"
if [ "$rp_fn_n" -ge 20 ] && [ "$rp_tok_all" -ge 2 ] && [ "$rp_tok_out" -eq 0 ] \
  && [ "$rp_call_all" -ge 1 ] && [ "$rp_call_all" = "$rp_call_in" ]; then
  _ok "재승격 — 낙찰 자리 경로를 **짓는** 줄이 허용 자리 둘(상수 선언 · 표식 함수) 밖에 **0** 개다(어휘 전체 ${rp_tok_all} 줄이라 공허하지 않다) · 그 표식을 **부르는** ${rp_call_all} 자리가 전부 재승격 선택 함수(${rp_fn_n} 줄) 안이다 — 평시 갈래가 낙찰 상태를 읽는 자리가 0 이다"
else
  _bad "재승격 — 낙찰 자리 판독이 평시 갈래로 새어 나왔다(어휘 전체 ${rp_tok_all} · 허용 밖 ${rp_tok_out} · 호출 ${rp_call_all} 가운데 함수 안 ${rp_call_in} · 함수 ${rp_fn_n} 줄) — 평시가 낙찰 상태를 읽으면 표본 시계가 낙찰 계정에 묶인다"
fi
unset rp_fn rp_fn_n rp_tok_all rp_tok_out rp_call_all rp_call_in
_rp_reset
rm -rf "${AW_BRANCH:?}"
echo "== M16/16B 표본 계기판 래퍼(prod-sample-gauge.sh) — 문턱 유도 · 쓰기 0 · 종료 코드 둘"
# 형제 러너 래퍼가 받는 **같은 전제**(트리 축 · 프로젝트 이름 · 잔존 · 이름 충돌 · 미룸(4) ↔ 전제
# 실패(3) · 금지 JVM 옵션 · host 여력 · 신호 trap · 종료 코드 등식)를 같은 모양으로 받고, 더해지는
# 축은 셋이다 —
#   ① **문턱 파일을 유도한다**: 엔진이 출하하는 판에서 경로를 짓고 `:ro` 로 건다. 이 검사는 그 판을
#      **다른 추출**로 따로 구해 argv 와 대조하고, 그 파일 안의 `version:` 과도 대조한다(사본이 두
#      자리에 생기는 것을 막는 축이다 — 셋이 함께 움직여야 초록이다).
#   ② **빼는 것**: 실행 상태 마운트 · 메모리 덮기 · 힙 · 서비스 키 env 가 **없다**(계기판은 흘려
#      세고 조달청을 부르지 않는다). compose 해석도 **하나**다(덮은 둘째 해석이 없다).
#   ③ **종료 코드가 둘**이다 — 러너 열거가 `COMPLETE`·`FAILED` 뿐이고 그 밖은 래퍼가 7 로 옮긴다.
GAUGE_ARGS=(--env-file "$T/env/prod.env" --state-dir "$T/state" --project "$PROJ")
GAUGE_POLICY_MOUNT=/policy/strategy-backtest.yaml
# **다른 추출**로 구한 출하 판 — 래퍼는 `sed` 로 캡처하고 여기서는 awk 로 따낸다(같은 표현을 다시
# 쓰면 그 표현이 틀린 날 둘이 함께 틀린다).
# 이름 뒤의 `:` 까지 묶는다 — 래퍼와 **같은 엄격함**이어야 「이름을 바꾼 변이」가 양쪽에서 선다
# (앞 판은 접두만 보아 `…_RENAMED` 를 통과시켰고 그 변이가 **GREEN** 이었다 — 실측 M7).
GAUGE_VER="$(awk -F'"' '/^SHIPPED_STRATEGY_BACKTEST_POLICY_VERSION[[:space:]]*:/ {print $2; exit}' \
  ml-engine/src/ml_engine/evaluation/backtest/policy.py)"
[ -n "$GAUGE_VER" ] || _die "출하 백테스트 정책 판을 읽지 못했다 — 계기판 절의 전제 실패(판정 불가)" 2
GAUGE_POLICY_SRC="ml-engine/policy/${GAUGE_VER}.yaml"
[ -r "$GAUGE_POLICY_SRC" ] || _die "출하 판 ${GAUGE_VER} 의 정책 파일이 없다: ${GAUGE_POLICY_SRC}(판정 불가)" 2
# 파일 **안의** 판과도 대조한다 — 상수와 파일 이름만 맞고 내용이 다른 판이면 계기판이 다른 문턱을 읽는다.
GAUGE_FILE_VER="$(sed -n 's/^version:[[:space:]]*//p' "$GAUGE_POLICY_SRC" | head -n1)"
if [ "$GAUGE_FILE_VER" = "$GAUGE_VER" ]; then
  _ok "계기판 — 엔진 상수의 출하 판(${GAUGE_VER})과 그 정책 파일 안의 version 이 같다"
else
  _bad "계기판 — 엔진 상수 ${GAUGE_VER} ≠ 정책 파일의 version ${GAUGE_FILE_VER} — 계기판이 다른 문턱을 읽는다"
fi

export SHIM_CONFIG_FILE="$T/cfg.json" SHIM_GIT_HEAD="$REL_SHA" SHIM_GIT_DIRTY=""
export SHIM_PS_FILE="$T/ps-clean" SHIM_PS_NAME_HIT="" SHIM_PS_NAME_STATE=running
export SHIM_RUN_RC=0
export BIDVECTOR_MEMINFO="$OP_MEMINFO_OK"

# ── 형제가 받는 같은 전제 ──────────────────────────────────────────────────────
SHIM_GIT_HEAD="$OTHER_SHA" _run ./tools/prod-sample-gauge.sh "${GAUGE_ARGS[@]}"
_expect_rc 3 "계기판 — 다른 커밋의 트리에서는 재지 않는다(걸리는 정책 바이트가 그 release 의 것이 아니다)"
_expect_no_log ' run --rm' "계기판 — 그 거절이 일회 컨테이너 앞에서 끝난다"
SHIM_CONFIG_FILE="$T/cfg-othername.json" _run ./tools/prod-sample-gauge.sh "${GAUGE_ARGS[@]}"
_expect_rc 3 "계기판 — 해석된 프로젝트 이름이 잠금과 다르면 재지 않는다"
SHIM_PS_FILE="$T/ps-residue" _run ./tools/prod-sample-gauge.sh "${GAUGE_ARGS[@]}"
_expect_rc 3 "계기판 — 지난 run 의 일회 컨테이너가 남아 있으면 재지 않는다"
SHIM_PS_NAME_HIT="deadbeefcafe" _run ./tools/prod-sample-gauge.sh "${GAUGE_ARGS[@]}"
_expect_rc 3 "계기판 — 일회 컨테이너 이름이 전역에서 이미 쓰이면 재지 않는다"
_run ./tools/prod-sample-gauge.sh --env-file
_expect_rc 3 "계기판 — 값 없는 플래그는 전제 실패(3)다"
_run ./tools/prod-sample-gauge.sh --what-is-this 1
_expect_rc 3 "계기판 — 알 수 없는 인자는 전제 실패(3)다"
_run ./tools/prod-sample-gauge.sh "${GAUGE_ARGS[@]}" --run-state-root "$RSROOT"
_expect_rc 3 "계기판 — 실행 상태 root 는 **받지 않는다**(잠글 상태도 읽을 원장도 없다)"
_run ./tools/prod-sample-gauge.sh --env-file "$T/env/prod.env"
_expect_rc 3 "계기판 — 상태 디렉터리가 없으면 전제 실패(3)다(반입 기록을 읽을 자리다)"
JAVA_TOOL_OPTIONS='-Djdk.httpclient.HttpClient.log=all' _run ./tools/prod-sample-gauge.sh "${GAUGE_ARGS[@]}"
_expect_rc 3 "계기판 — JAVA_TOOL_OPTIONS 에 JDK HttpClient 내부 로그 속성이 있으면 재지 않는다"
_expect_no_log ' run --rm' "계기판 — 그 거절이 compose run 앞에서 끝난다(JVM 옵션 축)"

# ── 잠금 — 미룸(4) ↔ 전제 실패(3) ──────────────────────────────────────────────
_hold_lock "${BIDVECTOR_PROD_LOCK_DIR}/prod.${PROJ}.lock"
_run ./tools/prod-sample-gauge.sh "${GAUGE_ARGS[@]}"
_expect_rc 4 "계기판 — 프로젝트 잠금이 잡혀 있으면 **미룬다**(4) — 수집·승격·반입이 도는 동안이 그 꼴이다"
_expect_no_log ' run --rm' "계기판 — 그 미룸이 일회 컨테이너 앞에서 끝난다"
_release_lock
_hold_lock "$T/state/.lock"
_run ./tools/prod-sample-gauge.sh "${GAUGE_ARGS[@]}"
_expect_rc 4 "계기판 — 상태 디렉터리 잠금이 잡혀 있어도 **미룬다**(4)"
_release_lock
rm -f "$T/state/.lock"

# ── host 여력 — 거절 갈래를 가짜 meminfo 로 잰다 ───────────────────────────────
BIDVECTOR_MEMINFO="$OP_MEMINFO_LOWMEM" _run ./tools/prod-sample-gauge.sh "${GAUGE_ARGS[@]}"
_expect_rc 3 "계기판 — available 이 문턱 미만이면 재지 않는다(earlyoom 이 java 를 먼저 죽인다)"
_expect_no_log ' run --rm' "계기판 — 그 거절이 일회 컨테이너 앞에서 끝난다(여력 축)"
BIDVECTOR_MEMINFO="$OP_MEMINFO_LOWSWAP" _run ./tools/prod-sample-gauge.sh "${GAUGE_ARGS[@]}"
_expect_rc 3 "계기판 — swap 여유가 문턱 미만이면 재지 않는다"
BIDVECTOR_MEMINFO="$T/no-such-meminfo" _run ./tools/prod-sample-gauge.sh "${GAUGE_ARGS[@]}"
_expect_rc 3 "계기판 — 메모리 정보를 읽지 못하면 판정하지 않고 거절한다"

# ── ① 문턱 유도 · ② 빼는 것 — 양성 ────────────────────────────────────────────
BIDVECTOR_MEMINFO="$OP_MEMINFO_OK" _run ./tools/prod-sample-gauge.sh "${GAUGE_ARGS[@]}"
_expect_rc 0 "계기판 — 전제가 서면 잰다"
_expect_text '쓰기 0' "계기판 — 요약 줄이 쓰기 0 을 말한다"
_expect_text "문턱 ${GAUGE_VER}" "계기판 — 요약 줄이 **유도한** 출하 판을 말한다"
_expect_log "-v ${REPO_ROOT}/${GAUGE_POLICY_SRC}:${GAUGE_POLICY_MOUNT}:ro" "계기판 — 반입 트리의 그 정책 파일을 읽기 전용으로 건다"
_expect_log 'bidvector.sample-gauge.mode=once' "계기판 — 러너를 일회 모드로 켠다"
_expect_log "bidvector.sample-gauge.backtest-policy-file=${GAUGE_POLICY_MOUNT}" "계기판 — 러너에 넘기는 경로는 컨테이너 안의 그 자리다"
_expect_log 'bidvector.sample-gauge.fetch-size=[1-9][0-9]*' "계기판 — 커서 크기를 넘긴다(0 은 전 행을 당긴다는 뜻이다)"
_expect_log "--name ${PROJ}-app-run-sample-gauge" "계기판 — 일회 컨테이너 이름이 이 갈래의 것이다"
_expect_log ' --pull never' "계기판 — 이미지를 끌어오지 않는다"
_expect_log '-e SPRING_MAIN_WEB_APPLICATION_TYPE=none' "계기판 — 러너 run 은 HTTP 표면을 끈다"
_expect_no_log '--env-from-file' "계기판 — 서비스 키 env 를 주지 않는다(조달청을 부르지 않는다)"
_expect_no_log 'BIDVECTOR_APP_MEM_LIMIT' "계기판 — 메모리 한도를 덮지 않는다(행을 흘려 센다)"
_expect_no_log 'Xmx' "계기판 — 힙을 올리지 않는다"
_expect_no_log 'bidvector-run-state' "계기판 — 실행 상태 디렉터리를 붙이지 않는다"
_expect_no_log 'docker-memlimit-set' "계기판 — 한도 env 가 설정된 채로 불린 호출이 없다"
_gauge_cfg_n="$(grep -cE '^docker compose .* config ' "$SHIM_LOG" || true)"
if [ "$_gauge_cfg_n" = 1 ]; then
  _ok "계기판 — compose 해석이 하나다 (${_gauge_cfg_n}) — 덮은 둘째 해석이 없다"
else
  _bad "계기판 — compose 해석이 ${_gauge_cfg_n} 개다(계기판은 덮는 env 가 없어 하나여야 한다)"
fi
unset _gauge_cfg_n

# ── ③ 종료 코드 — 러너 둘과 래퍼의 번역 ───────────────────────────────────────
_exit_code_equation_check 표본계기판 SampleGaugeExitCode \
  app/src/main/kotlin/bidvector/app/collection/SampleGaugeExitCode.kt tools/prod-sample-gauge.sh
SHIM_RUN_RC=1 _run ./tools/prod-sample-gauge.sh "${GAUGE_ARGS[@]}"
_expect_rc 1 "계기판 — 러너의 FAILED(1)를 그대로 낸다"
_expect_text 'GATE_POLICY' "계기판 — 그 문면이 문턱 읽기 실패 축을 가리킨다"
for _grc in 2 3 4 125 137; do
  SHIM_RUN_RC="$_grc" _run ./tools/prod-sample-gauge.sh "${GAUGE_ARGS[@]}"
  _expect_rc 7 "계기판 — 러너의 둘 밖인 ${_grc} 는 모르는 코드(7)다"
  _expect_text '쓰기 0' "계기판 — 모르는 코드 ${_grc} 의 문면도 되돌릴 것이 없다고 말한다"
done
unset _grc
SHIM_RUN_RC=0

# ── 신호 trap — 자기 컨테이너 하나만 치운다 ───────────────────────────────────
SIG_SCRIPT=./tools/prod-sample-gauge.sh
SIG_ONEOFF_SUFFIX=sample-gauge
SIG_ARGS=("${GAUGE_ARGS[@]}")
_signal_case TERM 143
_signal_case HUP 129

echo "== M16/16F-2 운영 추출 래퍼(prod-snapshot-extract.sh) — 모집단 · 전수 술어 · 표식 · 출력 자리 · 종료 코드 다섯"
# M16/16F-2. 승격 래퍼가 받는 **같은 전제**(트리 축 · 프로젝트 이름 · 잔존 · 이름 충돌 · 미룸(4) ↔
# 전제 실패(3) · 금지 JVM 옵션 · host 여력 · 메모리 짝 · 신호 trap · 종료 코드 등식)를 같은 모양으로
# 받고, 더해지는 축은 넷이다 —
#   ① **모집단**: 첫 주부터 오늘(KST)이 든 주까지 걸으며 주마다 한 줄을 찍고, 고르는 것은 가장 이른
#      「완결 ∧ 전수 ∧ 미추출」 **하나**다(그 뒤의 같은 조건은 `pending`). 오늘 뒤의 주는 걷지 않는다.
#      주 · 디렉터리 · 스냅숏 id 를 고르는 **인자가 없다**(F-4 — 운영자가 경로를 고를 자리를 두지 않는다).
#   ② **전수 술어**: 층이 하나 이상이고 모든 층에서 `available == taken`. 표집으로 돌아간 주는 빠지고,
#      **판정할 수 없는 기록은 건너뛰지 않고 전제 거절**이다(조용히 건너뛰면 모집단이 말없이 줄어든다).
#   ③ **표식**: 러너가 0 으로 끝난 뒤에만 서고, 표식만 있고 manifest 가 없으면 전제 거절이다.
#   ④ **출력 자리**: 뿌리를 **만들지 않고**(`-d` 아니면 거절) 그 아래 두 층을 실행 상태 쪽과 **같은
#      술어**로 만든다 — 사본이 아니라 뿌리만 바꾼 두 번째 호출이다.
#
# **주는 오늘(KST)에서 거꾸로 센다.** 상수로 두면 그 주가 과거로 밀릴수록 걷는 주가 늘어 계수 단언이
# 시간과 함께 낡는다 — 여기서는 걷는 주가 **언제나 일곱**이고 상태별 수도 고정이다. 주의 월요일은
# 래퍼의 유도(1월 4일 + 주 번호 + `%G-W%V` 왕복)를 다시 부르지 않고 **다른 길**(`%u` 되돌리기)로 구한다.
# **날짜를 이 절에서 다시 읽는다**(cr M-2). fixture 의 주는 파일 앞쪽에서 한 번 잰 `KST_TODAY` 에서
# 유도되는데 래퍼는 **실행 시점에** `date` 를 직접 읽는다 — 전건 가드가 그 사이 KST 자정을 넘기면
# (특히 일→월) 래퍼의 오늘이 한 주 전진해 `EX_WFUT` 가 걷기 안으로 들어오고 요약 수도 어긋난다.
# 창을 이 절의 수십 초로 줄이고, 절 끝에서 그 날짜가 그대로인지 다시 재서 달라졌으면 이 파일의
# 관례대로 **판정 불가(2)** 로 낸다 — 거짓 BAD 와 진짜 결함을 가르는 자리가 그것이다.
EX_TODAY="$(TZ=Asia/Seoul date +%F)"
[ -n "$EX_TODAY" ] || _die "추출 절의 오늘(KST)을 읽지 못했다 — 판정 불가" 2
_ex_week_at() { TZ=Asia/Seoul date -d "${EX_TODAY} $1 days" '+%G-W%V'; }
_ex_monday_of() { TZ=Asia/Seoul date -d "$1 -$(( $(TZ=Asia/Seoul date -d "$1" +%u) - 1 )) days" +%F; }
EX_WA="$(_ex_week_at -42)"    # 완결 ∧ 전수 ∧ **뽑음**
EX_WB="$(_ex_week_at -35)"    # 완결인데 **표집** — 모집단에서 뺀다
EX_WC="$(_ex_week_at -28)"    # 고를 주
EX_WD="$(_ex_week_at -21)"    # 같은 조건인데 더 늦다 — `pending`
EX_WE="$(_ex_week_at -14)"    # 완결 표식이 없다
EX_WNOW="$(_ex_week_at -0)"   # 오늘이 든 주 — 표의 **마지막 줄**이다
EX_WFUT="$(_ex_week_at +7)"   # **오늘 뒤** — 표식이 있어도 걷지 않는다
EX_WC_FROM="$(_ex_monday_of "$(TZ=Asia/Seoul date -d "${EX_TODAY} -28 days" +%F)")"
EX_WC_TO="$(TZ=Asia/Seoul date -d "${EX_WC_FROM} +6 days" +%F)"
EX_RSROOT="$T/ex-runstate"
EX_OUTROOT="$T/ex-out"
EX_RS_BRANCH="$EX_RSROOT/opening"
EX_OUT_BRANCH="$EX_OUTROOT/opening"
# 컨테이너 안의 두 자리는 **상수**다(인자에서 오지 않는다).
EX_IN_CONTAINER=/var/lib/bidvector-run-state
EX_OUT_IN_CONTAINER=/var/lib/bidvector-snapshots
EX_HEAP=3g
EX_BASE=(--env-file "$T/env/prod.env" --state-dir "$T/state" --project "$PROJ")
EX_ARGS=("${EX_BASE[@]}" --run-state-root "$EX_RSROOT" --output-root "$EX_OUTROOT" \
  --first-week "$EX_WA" --extract-mem 4g --heap "$EX_HEAP")

_ex_reset() {
  rm -rf "${EX_RSROOT:?}" "${EX_OUTROOT:?}"
  install -d -m 2700 "$EX_RSROOT" "$EX_OUTROOT" \
    || _die "추출 래퍼 fixture 의 뿌리를 만들지 못했다 — 판정 불가" 2
  install -d -m 2700 "$EX_RS_BRANCH" "$EX_OUT_BRANCH"
}
_ex_week_dir() { install -d -m 2770 "$EX_RS_BRANCH/$1"; }
_ex_complete() { ( umask 077 && : > "$EX_RS_BRANCH/$1.complete" ); }
_ex_scope() { printf '%s\n' "$2" > "$EX_RS_BRANCH/$1/sample-scope.json"; }
# **전수의 꼴은 운영의 꼴이다** — `requested` 는 12,000 인데 확정은 3,167 이다(운영 여섯 주가 그랬다).
# 전수 여부를 말하는 것은 그 수가 아니라 층마다의 `available == taken` 이고, 이 fixture 가 「요청 수와
# 확정 수가 같아야 전수」로 읽는 술어를 붉게 만든다.
_ex_scope_census() {
  _ex_scope "$1" "{\"from\":\"${EX_WC_FROM}\",\"to\":\"${EX_WC_TO}\",\"divisions\":[\"CONSTRUCTION\",\"SERVICE\"],\"requested\":12000,\"strata\":[{\"division\":\"CONSTRUCTION\",\"week\":\"$1\",\"target\":12000,\"available\":1905,\"taken\":1905},{\"division\":\"SERVICE\",\"week\":\"$1\",\"target\":12000,\"available\":1262,\"taken\":1262}]}"
}
# **표집** — 한 층만 어긋난다(다른 층은 전수다). 「어느 한 층이라도」를 「모든 층이」로 바꾸는 변이가
# 여기서 붉는다.
_ex_scope_sampled() {
  _ex_scope "$1" "{\"from\":\"${EX_WC_FROM}\",\"to\":\"${EX_WC_TO}\",\"divisions\":[\"CONSTRUCTION\",\"SERVICE\"],\"requested\":12000,\"strata\":[{\"division\":\"CONSTRUCTION\",\"week\":\"$1\",\"target\":12000,\"available\":1905,\"taken\":1905},{\"division\":\"SERVICE\",\"week\":\"$1\",\"target\":12000,\"available\":9000,\"taken\":5000}]}"
}
# 러너가 쓰는 **셋을 다** 세운다 — 표식과 짝을 이루는 것이 그 셋이다(cr L-6).
_ex_extracted() {
  install -d -m 2770 "$EX_OUT_BRANCH/$1"
  : > "$EX_OUT_BRANCH/$1/rows.jsonl"
  : > "$EX_OUT_BRANCH/$1/manifest.json"
  : > "$EX_OUT_BRANCH/$1/sample-list.tsv"
  ( umask 077 && : > "$EX_OUT_BRANCH/$1.extracted" )
}
_ex_ready_week() { _ex_week_dir "$1"; _ex_scope_census "$1"; _ex_complete "$1"; }
# 표준 모집단 — 걸은 주 7(뽑음 1 · 뺌 1 · 남음 2 · 미완결 3) + 오늘 뒤의 표식 하나.
_ex_fixture() {
  _ex_reset
  _ex_ready_week "$EX_WA"; _ex_extracted "$EX_WA"
  _ex_week_dir "$EX_WB"; _ex_scope_sampled "$EX_WB"; _ex_complete "$EX_WB"
  _ex_ready_week "$EX_WC"
  _ex_ready_week "$EX_WD"
  # **진행 중인 주의 실제 모양**(vr M-1): 수집의 첫 run 이 확정 목록과 **범위 기록을 함께** 굳히고
  # (`SampleListFile.confirm`) 완결 표식은 `COMPLETE` 뒤에만 선다 — 그래서 운영에서 도는 주는 언제나
  # 「범위 기록 있음(전수) · 완결 표식 없음」이다. 앞 판의 fixture 는 주 디렉터리만 있어, 완결 판정을
  # 「표식 **또는** 범위 기록」으로 넓히는 변이가 초록이었다(그 변이는 덜 끝난 주를 뽑고 표식을 세워
  # 다시는 뽑히지 않게 만든다).
  _ex_week_dir "$EX_WE"; _ex_scope_census "$EX_WE"
  _ex_extracted "$EX_WFUT"
}

export SHIM_CONFIG_FILE="$T/cfg.json" SHIM_GIT_HEAD="$REL_SHA" SHIM_GIT_DIRTY=""
export SHIM_PS_FILE="$T/ps-clean" SHIM_PS_NAME_HIT="" SHIM_PS_NAME_STATE=running SHIM_PS_NAME_ONLY=""
export SHIM_RUN_RC=0 SHIM_RUN_RC_SEQ="" SHIM_RUN_STDOUT="" SHIM_RUN_STDOUT_DIR="" SHIM_RUN_LEDGER_SEQ=""
export BIDVECTOR_MEMINFO="$OP_MEMINFO_OK"

# ── 형제가 받는 같은 전제 ──────────────────────────────────────────────────────
_ex_fixture
SHIM_GIT_HEAD="$OTHER_SHA" _run ./tools/prod-snapshot-extract.sh "${EX_ARGS[@]}"
_expect_rc 3 "스냅숏추출 — 다른 커밋의 트리에서는 뽑지 않는다(반입된 release 와 다른 이미지로 도는 자리다)"
_expect_no_log ' run --rm' "스냅숏추출 — 그 거절이 일회 컨테이너 앞에서 끝난다"
SHIM_CONFIG_FILE="$T/cfg-othername.json" _run ./tools/prod-snapshot-extract.sh "${EX_ARGS[@]}"
_expect_rc 3 "스냅숏추출 — 해석된 프로젝트 이름이 잠금과 다르면 뽑지 않는다"
SHIM_PS_FILE="$T/ps-residue" _run ./tools/prod-snapshot-extract.sh "${EX_ARGS[@]}"
_expect_rc 3 "스냅숏추출 — 지난 run 의 일회 컨테이너가 남아 있으면 뽑지 않는다"
SHIM_PS_NAME_HIT="deadbeefcafe" _run ./tools/prod-snapshot-extract.sh "${EX_ARGS[@]}"
_expect_rc 3 "스냅숏추출 — 일회 컨테이너 이름이 전역에서 이미 쓰이면 뽑지 않는다"
_run ./tools/prod-snapshot-extract.sh --output-root
_expect_rc 3 "스냅숏추출 — 값 없는 플래그는 전제 실패(3)다"
_run ./tools/prod-snapshot-extract.sh "${EX_BASE[@]}" --run-state-root "$EX_RSROOT" \
  --first-week "$EX_WA" --extract-mem 4g --heap "$EX_HEAP"
_expect_rc 3 "스냅숏추출 — 출력 뿌리가 없으면 전제 실패(3)다(기본값을 지어내지 않는다)"
JAVA_TOOL_OPTIONS='-Djdk.httpclient.HttpClient.log=all' _run ./tools/prod-snapshot-extract.sh "${EX_ARGS[@]}"
_expect_rc 3 "스냅숏추출 — JAVA_TOOL_OPTIONS 에 JDK HttpClient 내부 로그 속성이 있으면 뽑지 않는다"
_expect_no_log ' run --rm' "스냅숏추출 — 그 거절이 compose run 앞에서 끝난다(JVM 옵션 축)"

_ex_reject() { # <라벨> <인자…>
  local name="$1"; shift
  _run ./tools/prod-snapshot-extract.sh "$@"
  _expect_rc 3 "스냅숏추출 — ${name}: 거절한다"
  _expect_no_log ' run --rm' "스냅숏추출 — ${name}: 그 거절이 compose run 앞에서 끝난다"
}

# ── ① 주 · 경로를 고르려는 인자가 **없다**(우회 4) ────────────────────────────
for _exa in --week --output-dir --snapshot-id --koneps-env-file --maturity-lag; do
  _ex_reject "주·경로를 고르려는 인자 ${_exa}" "${EX_ARGS[@]}" "$_exa" "$EX_WC"
done
unset _exa
_expect_text '알 수 없는 인자' "스냅숏추출 — 그 문면이 「모르는 인자」라고 말한다"
_expect_text '래퍼가 모집단에서 정한다' "스냅숏추출 — 그 문면이 어느 주인지는 래퍼가 정한다고 말한다"

# ── 시작 주(우회 11) · 메모리 짝(우회 10) ─────────────────────────────────────
_ex_reject '6G 창과 겹치는 시작 주' "${EX_BASE[@]}" --run-state-root "$EX_RSROOT" \
  --output-root "$EX_OUTROOT" --first-week 2026-W40 --extract-mem 4g --heap "$EX_HEAP"
_expect_text '6G 창과 겹친다' "스냅숏추출 — 그 문면이 6G 겹침 축의 것이다(다른 캠페인의 표집 표본이다)"
for _exw in 2026-W00 2026-W54 26-W41 2026-41 2026-W4; do
  _ex_reject "주 표기 ${_exw}" "${EX_BASE[@]}" --run-state-root "$EX_RSROOT" \
    --output-root "$EX_OUTROOT" --first-week "$_exw" --extract-mem 4g --heap "$EX_HEAP"
done
unset _exw
_ex_reject '그 해에 없는 주(2027-W53)' "${EX_BASE[@]}" --run-state-root "$EX_RSROOT" \
  --output-root "$EX_OUTROOT" --first-week 2027-W53 --extract-mem 4g --heap "$EX_HEAP"
_expect_text '그 해에 없는 주다' "스냅숏추출 — 왕복 검증이 그 값을 잡는다(꼴 정규식은 통과시킨다)"
_ex_reject '한도 ≤ 힙' "${EX_BASE[@]}" --run-state-root "$EX_RSROOT" \
  --output-root "$EX_OUTROOT" --first-week "$EX_WA" --extract-mem 3g --heap 3g
_expect_text '보다 크지 않다' "스냅숏추출 — 그 문면이 cgroup SIGKILL(137) 축을 말한다"
for _exm in 3 3gb x 0g '1g -Djdk.httpclient.HttpClient.log=all'; do
  _ex_reject "--extract-mem ${_exm}" "${EX_BASE[@]}" --run-state-root "$EX_RSROOT" \
    --output-root "$EX_OUTROOT" --first-week "$EX_WA" --extract-mem "$_exm" --heap 1g
  _ex_reject "--heap ${_exm}" "${EX_BASE[@]}" --run-state-root "$EX_RSROOT" \
    --output-root "$EX_OUTROOT" --first-week "$EX_WA" --extract-mem 4g --heap "$_exm"
done
unset _exm

# ── ④ 출력 자리(우회 6) — 뿌리를 만들지 않는다 ────────────────────────────────
_ex_fixture
rm -rf "${EX_OUTROOT:?}"
_ex_reject '출력 뿌리가 없다' "${EX_BASE[@]}" --run-state-root "$EX_RSROOT" \
  --output-root "$EX_OUTROOT" --first-week "$EX_WA" --extract-mem 4g --heap "$EX_HEAP"
_expect_text '만들지 않는다' "스냅숏추출 — 그 문면이 「만들지 않는다」를 말한다"
if [ ! -e "$EX_OUTROOT" ]; then
  _ok "스냅숏추출 — 출력 뿌리가 없는 run 은 그 자리를 **만들지 않았다**"
else
  _bad "스냅숏추출 — 출력 뿌리가 없는 run 이 그 자리를 만들었다"
fi
# 뿌리가 **디렉터리가 아닌** 것을 가리키는 심링크 — `-d` 가 거짓이다.
: > "$T/ex-not-a-dir"
ln -s "$T/ex-not-a-dir" "$EX_OUTROOT"
_ex_reject '출력 뿌리가 디렉터리가 아니다(심링크 → 파일)' "${EX_BASE[@]}" --run-state-root "$EX_RSROOT" \
  --output-root "$EX_OUTROOT" --first-week "$EX_WA" --extract-mem 4g --heap "$EX_HEAP"
rm -f "$EX_OUTROOT"
# 뿌리가 **저장소 안**을 가리키는 심링크 — 실험 입력은 커밋되지 않는다.
install -d -m 2700 "$REPO_LINK_TARGET"
ln -s "$REPO_LINK_TARGET" "$EX_OUTROOT"
_ex_reject '출력 뿌리의 실경로가 저장소 안이다' "${EX_BASE[@]}" --run-state-root "$EX_RSROOT" \
  --output-root "$EX_OUTROOT" --first-week "$EX_WA" --extract-mem 4g --heap "$EX_HEAP"
_expect_text '저장소 안이다' "스냅숏추출 — 그 문면이 저장소 포함 축의 것이다"
_expect_text '출력 root' "스냅숏추출 — 그 거절이 **어느 뿌리**의 것인지 말한다(실행 상태 쪽이 아니다)"
rm -f "$EX_OUTROOT"
# 출력 **갈래**가 심링크 — 붙임의 원천이 한 링크로 옮겨진다.
_ex_fixture
rm -rf "${EX_OUT_BRANCH:?}"
ln -s "$T/ex-elsewhere" "$EX_OUT_BRANCH"
install -d -m 2700 "$T/ex-elsewhere"
_ex_reject '출력 갈래가 심링크다' "${EX_ARGS[@]}"
_expect_text '심링크다' "스냅숏추출 — 그 문면이 심링크 축의 것이다"
rm -f "$EX_OUT_BRANCH"; rm -rf "$T/ex-elsewhere"
# 두 뿌리가 **같은 자리** — 스냅숏이 원장 위에 쌓이고 표식 둘이 한 갈래에서 만난다.
_ex_fixture
_ex_reject '실행 상태 뿌리와 출력 뿌리가 같다' "${EX_BASE[@]}" --run-state-root "$EX_RSROOT" \
  --output-root "$EX_RSROOT" --first-week "$EX_WA" --extract-mem 4g --heap "$EX_HEAP"
_expect_text '같은 자리다' "스냅숏추출 — 그 문면이 두 뿌리가 겹쳤다고 말한다"

# ── ② 전수 술어(우회 1 · 2 · 3) ───────────────────────────────────────────────
# **판정할 수 없는 기록은 건너뛰지 않는다** — 조용히 건너뛰면 모집단이 말없이 줄고 그 결손은 판정
# 보고의 어느 수에도 드러나지 않는다. 다섯 꼴을 전부 민다.
_ex_scope_reject() { # <라벨> <그 주의 기록 본문|REMOVE>
  _ex_fixture
  if [ "$2" = REMOVE ]; then rm -f "$EX_RS_BRANCH/$EX_WC/sample-scope.json"; else _ex_scope "$EX_WC" "$2"; fi
  _run ./tools/prod-snapshot-extract.sh "${EX_ARGS[@]}"
  _expect_rc 3 "스냅숏추출 — 전수 판정 불가 ${1}: 전제 실패(3)다(건너뛰지 않는다)"
  _expect_text "$EX_WC" "스냅숏추출 — 전수 판정 불가 ${1}: 그 문면이 어느 주인지 말한다"
  _expect_no_log ' run --rm' "스냅숏추출 — 전수 판정 불가 ${1}: 그 거절이 compose run 앞에서 끝난다"
}
_ex_scope_reject '기록이 없다' REMOVE
_ex_scope_reject '깨진 JSON' '{"strata": ['
_ex_scope_reject '객체가 아니다' '[]'
_ex_scope_reject '층 키가 없다' '{"requested":12000}'
_ex_scope_reject '층이 0 개다' '{"requested":12000,"strata":[]}'
_ex_scope_reject '수가 문자열이다' '{"requested":12000,"strata":[{"division":"CONSTRUCTION","available":"1905","taken":"1905"}]}'
_ex_scope_reject '한 칸이 없다' '{"requested":12000,"strata":[{"division":"CONSTRUCTION","available":1905}]}'

# ── ③ 표식은 있는데 **산출물 셋이 다 서 있지 않다**(우회 5 · cr L-6) ──────────
# 러너는 `rows.jsonl` → `manifest.json` → `sample-list.tsv` 를 그 순서로 쓴다. manifest 하나만 보면
# **마지막 파일에서 죽은 디렉터리**가 통과하는데, 그 파일은 판독이 manifest 해시를 대조하는 바로 그
# 바이트라 채점이 거기서 선다. 그래서 셋 각각을 따로 민다 — 세 꼴이 다 붉어야 「셋을 본다」가 선다.
# **기대 목록을 인자로 받는다**(cr L-2(r2)). 앞 판은 `${2#ALL}` 이라 `ALL` 갈래에서 패턴이 `없는 것: `
# 로 줄어 **셋 가운데 무엇이 들어 있든** 통과했다 — 그 갈래의 요점이 「셋이 다 빠졌다」인데 그것을
# 세지 않았다. 이제 순서까지 함께 잠근다(`_week_outputs_missing` 이 `EXTRACT_OUTPUT_NAMES` 순서로 잇는다).
_ex_output_reject() { # <라벨> <지울 산출물|ALL> <기대하는 「없는 것」 목록>
  _ex_fixture
  if [ "$2" = ALL ]; then rm -rf "${EX_OUT_BRANCH:?}/${EX_WA:?}"; else rm -f "${EX_OUT_BRANCH:?}/${EX_WA:?}/$2"; fi
  _run ./tools/prod-snapshot-extract.sh "${EX_ARGS[@]}"
  _expect_rc 3 "스냅숏추출 — 표식↔산출물 ${1}: 전제 실패(3)다(표식만으로 「뽑았다」를 읽지 않는다)"
  _expect_text '산출물 셋이 다 서 있지 않다' "스냅숏추출 — 표식↔산출물 ${1}: 그 문면이 어긋난 자리를 말한다"
  _expect_text "없는 것: ${3}\)" "스냅숏추출 — 표식↔산출물 ${1}: 그 문면이 **무엇이 없는지** 이름으로 말한다(${3})"
  _expect_no_log ' run --rm' "스냅숏추출 — 표식↔산출물 ${1}: 그 거절이 compose run 앞에서 끝난다"
}
_ex_output_reject '주 디렉터리가 통째로 없다' ALL 'rows.jsonl manifest.json sample-list.tsv' 
_ex_output_reject 'rows.jsonl 만 없다' rows.jsonl rows.jsonl
_ex_output_reject 'manifest.json 만 없다' manifest.json manifest.json
# **마지막 파일**이 이 지적의 자리다 — 앞 판(manifest 하나만 보는 술어)에서 이 꼴이 초록이었다.
_ex_output_reject 'sample-list.tsv 만 없다' sample-list.tsv sample-list.tsv

# ── 어긋남이 **둘**일 때 — 표를 끝까지 찍고 한 번에 끊는다(vr M-4) ────────────
# 위 어긋남 fixture 는 전부 **하나짜리**이고 rc · 문면 · 호출 0 만 본다. 그래서 「첫 어긋남에서 곧바로
# 끊는」 변이도 「판정 불가 칸을 세지 않는」 변이도 초록이었다 — 계약 갱신 ⑦ 과 runbook §21.4 의
# 「요약은 표 안에서 닫힌다」 · §21.5 의 「undecidable 이 둘 이상」이 게이트 **밖**이었다는 뜻이다.
# 어긋남 둘을 **서로 다른 꼴로** 심어(산출물 · 전수 판정) 그 전부를 한 run 에서 잰다.
_ex_fixture
rm -f "${EX_OUT_BRANCH:?}/${EX_WA:?}/sample-list.tsv"
_ex_scope "$EX_WD" '{"requested":12000,"strata":[]}'
_run ./tools/prod-snapshot-extract.sh "${EX_ARGS[@]}"
_expect_rc 3 "스냅숏추출 — 어긋남 둘: 전제 실패(3)다"
_expect_text '산출물 셋이 다 서 있지 않다' "스냅숏추출 — 어긋남 둘: **첫** 어긋남의 문면이 머리에 선다"
_expect_text '층이 0 개다' "스냅숏추출 — 어긋남 둘: **둘째** 어긋남의 문면도 난다(첫 자리에서 끊지 않는다)"
_expect_text '어긋난 자리가 2 군데다' "스냅숏추출 — 어긋남 둘: 어긋난 **자리**의 수를 센다"
_expect_text "population week=${EX_WA} state=undecidable" "스냅숏추출 — 어긋남 둘: 산출물이 어긋난 주가 표에 undecidable 로 선다"
_expect_text "population week=${EX_WD} state=undecidable" "스냅숏추출 — 어긋남 둘: 전수를 판정할 수 없는 주도 같은 상태로 선다"
_expect_text "population week=${EX_WC} state=selected" "스냅숏추출 — 어긋남 둘: 첫 어긋남 **뒤**의 주에도 줄이 난다"
_expect_text "population week=${EX_WNOW} state=not-complete" "스냅숏추출 — 어긋남 둘: **표를 끝까지** 찍는다(오늘이 든 주의 줄이 난다)"
_expect_text '모집단 — 걸은 주 7 · 뽑음 0 · 뺌 1 · 남음 1 · 미완결 3 · 판정 불가 2' "스냅숏추출 — 어긋남 둘: 끊긴 run 의 요약도 표 안에서 닫힌다(0+1+1+3+2=7 — 판정 불가가 0 이 아닌 run 이다)"
_expect_no_log ' run --rm' "스냅숏추출 — 어긋남 둘: 뽑기를 시작하지 않는다(러너 호출 0)"
if [ ! -e "$EX_OUT_BRANCH/${EX_WC}.extracted" ]; then
  _ok "스냅숏추출 — 어긋남 둘: 고를 주의 표식이 서지 않는다(표에 selected 가 찍혀도 뽑지 않았다)"
else
  _bad "스냅숏추출 — 어긋남 둘: 끊긴 run 이 표식을 세웠다"
fi

# ── `jq` 문턱 — 도구가 깨진 것을 「그 기록이 깨졌다」로 읽지 않는다(cr M-1) ────
# **가짜 `jq` 는 이 절에서만 PATH 앞에 꽂는다**(`$T/bin` 의 가짜들과 달리 평상 경로를 건드리지 않는다).
install -d "$T/ex-brokenjq"
printf '#!/bin/sh\nexit 1\n' > "$T/ex-brokenjq/jq"
chmod +x "$T/ex-brokenjq/jq"
_ex_fixture
PATH="$T/ex-brokenjq:$PATH" _run ./tools/prod-snapshot-extract.sh "${EX_ARGS[@]}"
_expect_rc 3 "스냅숏추출 — jq 가 깨졌으면 전제 실패(3)다"
_expect_text '도구가 깨졌다' "스냅숏추출 — 그 문면이 **도구** 축의 것이다(그 주의 기록이 깨졌다고 말하지 않는다)"
_expect_no_text '표본 범위 기록을 전수인지 판정할 수 없다' "스냅숏추출 — jq 가 깨졌을 때 **기록 축의 문면이 나오지 않는다** — 운영자가 멀쩡한 sample-scope.json 을 들여다보게 만들지 않는다"
_expect_no_text 'population week=' "스냅숏추출 — 그 문턱이 **모집단 걷기보다 앞**이다(표가 한 줄도 나오지 않는다)"
_expect_no_log ' run --rm' "스냅숏추출 — 그 거절이 compose run 앞에서 끝난다(jq 축)"
# **`jq` 가 아예 없는 갈래** — 그 축을 재려면 PATH 에서 `jq` 만 빼야 한다. 필요한 명령만 심볼릭 링크로
# 모은 자리를 짓고(가짜 docker·git 등이 사는 `$T/bin` 은 그대로 앞에 둔다) 그 PATH 로 한 번 돌린다.
install -d "$T/ex-nojq"
# **이 목록은 「`jq` 문턱까지 가는 길」이 쓰는 바이너리다**(cr N-2(r2)) — 래퍼의 source 경로와 인자
# 파싱이 쓰는 것(`dirname`·`sed`·`head`·`grep`·`tr`)에 여유를 더했다. 가짜 `date`·`readlink`·`stat` 은
# 앞의 `$T/bin` 이 덮고 절대 경로로 exec 한다. 그 길이 바이너리를 하나 더 쓰게 되면 이 단언이 **다른**
# 사유로 붉는다(문면까지 재므로 거짓 초록은 아니다) — 그때 이 줄에 그 이름을 더한다.
for _exc in bash sh env dirname basename cat sed awk tr sort comm head tail cut wc printf id ls rm mkdir install chmod mktemp seq grep expr; do
  _exp="$(command -v "$_exc" 2>/dev/null)" || continue
  ln -sf "$_exp" "$T/ex-nojq/$_exc"
done
unset _exc _exp
_ex_fixture
PATH="$T/bin:$T/ex-nojq" _run ./tools/prod-snapshot-extract.sh "${EX_ARGS[@]}"
_expect_rc 3 "스냅숏추출 — jq 가 PATH 에 없으면 전제 실패(3)다"
_expect_text 'jq 가 필요하다' "스냅숏추출 — 그 문면이 **없다** 축의 것이다(깨졌다와 다른 자리를 가리킨다)"
_expect_no_text 'population week=' "스냅숏추출 — 그 거절도 모집단 걷기보다 앞이다"

# ── `--first-week` 보다 이른 완결 주 — 모집단이 말없이 줄지 않는다(vr M-3) ────
# 하한 상수가 캠페인 첫 주의 월요일과 같아서, 받아들여지는 값 가운데 첫 주가 아닌 것은 전부 앞 주를
# 빠뜨린다. 빠진 주는 표에 **줄이 아예 나지 않으므로** 증인이 운영자의 입력부터 시작하는 꼴이 된다.
_ex_fixture
_run ./tools/prod-snapshot-extract.sh "${EX_BASE[@]}" --run-state-root "$EX_RSROOT" \
  --output-root "$EX_OUTROOT" --first-week "$EX_WC" --extract-mem 4g --heap "$EX_HEAP"
_expect_rc 3 "스냅숏추출 — --first-week 보다 이른 완결 주가 있으면 전제 실패(3)다(그 인자는 모집단을 고르는 인자가 아니다)"
_expect_text "이른 완결 주가 있다: ${EX_WA} ${EX_WB}" "스냅숏추출 — 그 문면이 빠질 뻔한 주를 **전부** 든다"
_expect_no_log ' run --rm' "스냅숏추출 — 그 거절이 compose run 앞에서 끝난다(이른 완결 주 축)"
# **양성** — 첫 주부터 걸으면 그 거절이 서지 않는다(같은 fixture · 인자 하나만 다르다).
_ex_fixture
_run ./tools/prod-snapshot-extract.sh "${EX_ARGS[@]}"
_expect_rc 0 "스냅숏추출 — 캠페인의 첫 주부터 걸으면 그 거절이 서지 않는다"
_expect_no_text '이른 완결 주가 있다' "스냅숏추출 — 그 run 에는 이른 완결 주 문면이 없다(음성 대조)"
# **하한보다 이른 완결 주는 세지 않는다** — 6G 창의 주는 애초에 모집단 밖이다.
_ex_fixture
_ex_week_dir 2026-W39; _ex_scope_census 2026-W39; _ex_complete 2026-W39
_run ./tools/prod-snapshot-extract.sh "${EX_ARGS[@]}"
_expect_rc 0 "스냅숏추출 — 하한(6G 창)보다 이른 완결 주는 모집단 밖이라 거절을 세우지 않는다"
_expect_no_text '이른 완결 주가 있다' "스냅숏추출 — 그 주는 문면에 들지 않는다"

# ── 두 뿌리가 **이름만 다른 같은 자리**다(vr L-3) ─────────────────────────────
# 같은 리터럴 둘만 재면 `[ "$RUN_STATE_ROOT" != "$OUTPUT_ROOT" ]` 처럼 **원문**을 비교하는 변이가
# 초록이다 — 심링크로 이름을 달리 붙인 같은 자리가 그 변이를 지나간다.
_ex_fixture
ln -sfn "$EX_RSROOT" "$T/ex-same-place"
_ex_reject '두 뿌리가 심링크로 이름만 다른 같은 자리다' "${EX_BASE[@]}" --run-state-root "$EX_RSROOT" \
  --output-root "$T/ex-same-place" --first-week "$EX_WA" --extract-mem 4g --heap "$EX_HEAP"
_expect_text '같은 자리다' "스냅숏추출 — 그 비교가 **실경로**로 선다(원문 비교 변이가 여기서 붉는다)"
rm -f "$T/ex-same-place"

# ── `--first-week` 가 하한과 **같은 값**일 때 통과한다(vr L-4) ────────────────
# runbook 과 등재본이 든 실제 값이 `2026-W41`(= 하한의 그 주)이다. 하한 비교에서 `=` 가지를 지우는
# 변이는 그 운영 줄을 `exit 3` 으로 막는데, fixture 의 시작 주가 늘 하한보다 뒤라 아무 단언도 붉지 않았다.
_ex_reset
_run ./tools/prod-snapshot-extract.sh "${EX_BASE[@]}" --run-state-root "$EX_RSROOT" \
  --output-root "$EX_OUTROOT" --first-week 2026-W41 --extract-mem 4g --heap "$EX_HEAP"
_expect_rc 0 "스냅숏추출 — 하한과 **같은 값**의 시작 주(2026-W41 · runbook 의 그 값)는 통과한다"
_expect_no_text '6G 창과 겹친다' "스냅숏추출 — 그 값에 6G 거절이 붙지 않는다(하한 비교의 「=」 가지)"

# ── 파일 이름 상수 ↔ Kotlin(cr L-5) ───────────────────────────────────────────
# 종료 코드는 집합 등식으로 묶었는데 이 이름들은 산문 대조뿐이었다. Kotlin 쪽이 바뀌면 래퍼는 모든
# 완결 주를 「전수 판정 불가」로 끊는다(fail-closed · 시끄럽다) — 그래도 사유는 끝까지 틀린 자리를
# 가리킨다. **추출이 비면 판정 불가**(2)로 선다(등식이 공허하게 참이 되지 않게).
# **자리를 먼저 본다**(vr L-9). `set -euo pipefail` 아래에서 `sed <없는 파일> | head` 의 대입은 pipefail
# 로 실패해 스크립트가 **문면 없이** 그 자리에서 끝난다(종료는 판정 불가와 같은 2 라 조용하다). 파일이
# 옮겨졌다는 사실은 정규식이 빗나간 것과 **다른 처방**이므로 문면을 갈라 둔다.
EX_KT_SCOPE_SRC=adapters/src/main/kotlin/bidvector/adapters/snapshot/SampleListFile.kt
EX_KT_OUT_SRC=app/src/main/kotlin/bidvector/app/collection/SnapshotExtractionRunner.kt
for _exf in "$EX_KT_SCOPE_SRC" "$EX_KT_OUT_SRC" tools/prod-snapshot-extract.sh; do
  [ -r "$_exf" ] || _die "이름 등식의 자리를 읽지 못했다: ${_exf}(옮겨졌거나 지워졌다 — 등식을 고친다) · 판정 불가" 2
done
unset _exf
EX_KT_SCOPE="$(sed -n 's/^internal const val SAMPLE_SCOPE_NAME = "\([^"]*\)".*/\1/p' \
  "$EX_KT_SCOPE_SRC" | head -n1)"
EX_SH_SCOPE="$(sed -n 's/^EXTRACT_SCOPE_NAME=\(.*\)$/\1/p' tools/prod-snapshot-extract.sh | head -n1)"
[ -n "$EX_KT_SCOPE" ] && [ -n "$EX_SH_SCOPE" ] \
  || _die "표본 범위 기록 이름의 추출이 비었다(Kotlin '${EX_KT_SCOPE}' · 래퍼 '${EX_SH_SCOPE}') — 등식이 공허하다. 판정 불가" 2
if [ "$EX_KT_SCOPE" = "$EX_SH_SCOPE" ]; then
  _ok "스냅숏추출 — 표본 범위 기록 이름이 Kotlin 상수와 같다(${EX_SH_SCOPE})"
else
  _bad "스냅숏추출 — 표본 범위 기록 이름이 어긋난다: Kotlin ${EX_KT_SCOPE} ≠ 래퍼 ${EX_SH_SCOPE} — 래퍼가 모든 완결 주를 「전수 판정 불가」로 끊는다"
fi
EX_KT_OUT="$(sed -n 's/.*directory\.resolve("\([^"]*\)").*/\1/p' \
  "$EX_KT_OUT_SRC" | LC_ALL=C sort -u | tr '\n' ' ')"
EX_SH_OUT="$(sed -n 's/^EXTRACT_OUTPUT_NAMES=(\(.*\))$/\1/p' tools/prod-snapshot-extract.sh \
  | tr ' ' '\n' | sed '/^$/d' | LC_ALL=C sort -u | tr '\n' ' ')"
[ -n "${EX_KT_OUT// /}" ] && [ -n "${EX_SH_OUT// /}" ] \
  || _die "산출물 이름의 추출이 비었다(Kotlin [${EX_KT_OUT}] · 래퍼 [${EX_SH_OUT}]) — 등식이 공허하다. 판정 불가" 2
if [ "$EX_KT_OUT" = "$EX_SH_OUT" ]; then
  _ok "스냅숏추출 — 산출물 셋의 이름이 러너가 쓰는 이름과 같다(${EX_SH_OUT})"
else
  _bad "스냅숏추출 — 산출물 이름이 어긋난다: 러너 [${EX_KT_OUT}] ≠ 래퍼 [${EX_SH_OUT}] — 래퍼가 멀쩡한 주를 「산출물이 없다」로 끊는다"
fi
unset EX_KT_SCOPE EX_SH_SCOPE EX_KT_OUT EX_SH_OUT EX_KT_SCOPE_SRC EX_KT_OUT_SRC

# ── 잠금 — 미룸(4) ↔ 전제 실패(3)(우회 7) ─────────────────────────────────────
_ex_fixture
_hold_lock "${BIDVECTOR_PROD_LOCK_DIR}/prod.${PROJ}.lock"
_run ./tools/prod-snapshot-extract.sh "${EX_ARGS[@]}"
_expect_rc 4 "스냅숏추출 — 프로젝트 잠금이 잡혀 있으면 **미룬다**(4) — 수집·승격·반입이 도는 동안이 그 꼴이다"
_expect_no_log ' run --rm' "스냅숏추출 — 그 미룸이 일회 컨테이너 앞에서 끝난다"
_release_lock
_hold_lock "$T/state/.lock"
_run ./tools/prod-snapshot-extract.sh "${EX_ARGS[@]}"
_expect_rc 4 "스냅숏추출 — 상태 디렉터리 잠금이 잡혀 있어도 **미룬다**(4)"
_release_lock
rm -f "$T/state/.lock"

# ── host 여력(우회 10) — 거절 갈래를 가짜 meminfo 로 잰다 ──────────────────────
_ex_mem_reject() { # <이름> <가짜 meminfo> <기대 문면>
  _ex_fixture
  : > "$SHIM_LOG"; RUN_RC=0
  BIDVECTOR_MEMINFO="$2" ./tools/prod-snapshot-extract.sh "${EX_ARGS[@]}" > "$T/out" 2> "$T/err" || RUN_RC=$?
  _expect_rc 3 "스냅숏추출 — host 여력 ${1}: 전제 실패(3)"
  _expect_text "$3" "스냅숏추출 — host 여력 ${1}: 그 문면이 그 축의 것이다"
  _expect_no_log ' run --rm' "스냅숏추출 — host 여력 ${1}: 그 거절이 compose run 앞에서 끝난다"
}
_ex_mem_reject 'available 부족' "$OP_MEMINFO_LOWMEM" 'available 메모리가'
_ex_mem_reject 'swap 여유 부족' "$OP_MEMINFO_LOWSWAP" 'swap 여유가'
_ex_mem_reject '읽을 수 없는 자리' "$T/meminfo-nonexistent" '메모리 정보를 읽지 못했다'
# **여유분이 실제로 더해진다** — available(5120) > 한도(4096) 인데 문턱(6144)에 못 미쳐 거절이다.
_ex_mem_reject '한도보다는 크고 여유 포함 문턱보다는 작다' "$OP_MEMINFO_TIGHT" 'available 메모리가'
# **문턱이 한도의 함수임을 잰다** — 같은 가짜에서 한도를 낮추면 통과로 바뀐다(상수가 아니다).
_ex_fixture
: > "$SHIM_LOG"; RUN_RC=0
BIDVECTOR_MEMINFO="$OP_MEMINFO_LOWMEM" ./tools/prod-snapshot-extract.sh "${EX_BASE[@]}" \
  --run-state-root "$EX_RSROOT" --output-root "$EX_OUTROOT" --first-week "$EX_WA" \
  --extract-mem 512m --heap 256m > "$T/out" 2> "$T/err" || RUN_RC=$?
_expect_rc 0 "스냅숏추출 — 같은 가짜(available 3072MB)에서 한도를 512m 로 낮추면 **통과**한다 — 문턱이 상수가 아니라 그 한도의 함수다"

# ── ① 모집단 표와 양성 argv(우회 13 · 14) ─────────────────────────────────────
_ex_fixture
: > "$SHIM_ARGV_LOG"
_run ./tools/prod-snapshot-extract.sh "${EX_ARGS[@]}"
_expect_rc 0 "스냅숏추출 — 전제가 서면 모집단의 가장 이른 미추출 주를 뽑는다"
_expect_text "population week=${EX_WA} state=extracted" "스냅숏추출 — 모집단 표: 뽑은 주는 extracted 다"
_expect_text "population week=${EX_WB} state=excluded-sampled" "스냅숏추출 — 모집단 표: **표집**으로 돌아간 주는 빠진다(그 사실이 줄로 난다)"
_expect_text "population week=${EX_WC} state=selected" "스냅숏추출 — 모집단 표: 고른 주는 가장 이른 「완결 ∧ 전수 ∧ 미추출」 이다"
_expect_text "population week=${EX_WD} state=pending" "스냅숏추출 — 모집단 표: 같은 조건의 뒤 주는 pending 이다(한 번의 실행은 주 하나다)"
_expect_text "population week=${EX_WE} state=not-complete" "스냅숏추출 — 모집단 표: 완결 표식이 없는 주는 모집단이 아니다"
_expect_no_text "week=${EX_WFUT}" "스냅숏추출 — **오늘 뒤의 주는 걷지 않는다** — 그 자리에 표식이 있어도 줄이 나지 않는다(시계가 틀렸거나 손으로 세운 표식이다)"
_expect_text '모집단 — 걸은 주 7 · 뽑음 1 · 뺌 1 · 남음 2 · 미완결 3 · 판정 불가 0' "스냅숏추출 — 요약 줄이 모집단의 수를 센다(판정 보고가 쓰는 증인이다) — 상태 여섯의 수를 더하면 걸은 주다(1+1+2+3+0=7)"
_expect_log 'bidvector.snapshot-extract.mode=once' "스냅숏추출 — 러너를 일회 모드로 켠다"
_expect_log "bidvector.snapshot-extract.from=${EX_WC_FROM}" "스냅숏추출 — 범위의 시작이 **그 주의 월요일**이다"
_expect_log "bidvector.snapshot-extract.to=${EX_WC_TO}" "스냅숏추출 — 범위의 끝이 그 주의 일요일이다"
_expect_log "bidvector.snapshot-extract.snapshot-id=opening-week-${EX_WC}" "스냅숏추출 — 스냅숏 id 를 주 표기에서 짓는다(인자가 아니다)"
_expect_log "bidvector.snapshot-extract.run-state-dir=${EX_IN_CONTAINER}" "스냅숏추출 — 컨테이너 안 실행 상태 경로는 **고정**이다"
_expect_log "bidvector.snapshot-extract.output-dir=${EX_OUT_IN_CONTAINER}" "스냅숏추출 — 컨테이너 안 출력 경로도 **고정**이다"
_expect_log "--name ${PROJ}-app-run-snapshot-extract" "스냅숏추출 — 일회 컨테이너 이름이 이 갈래의 것이다"
_expect_log 'run --rm -T --no-deps' "스냅숏추출 — 일회 run 이 의사 TTY 를 주지 않는다(-T)"
_expect_log ' --pull never' "스냅숏추출 — 이미지를 끌어오지 않는다"
_expect_log '-e SPRING_MAIN_WEB_APPLICATION_TYPE=none' "스냅숏추출 — 러너 run 은 HTTP 표면을 끈다"
_expect_log "-Xmx${EX_HEAP}" "스냅숏추출 — 힙을 그 호출에 싣는다"
_expect_no_log 'ExitOnOutOfMemoryError' "스냅숏추출 — ExitOnOutOfMemoryError 를 **주지 않는다**(그 종료 3 이 ALREADY_RUNNING 자리와 겹친다)"
_expect_no_log '--env-from-file' "스냅숏추출 — 서비스 키 env 를 주지 않는다(조달청을 부르지 않는다)"
_expect_no_log 'BIDVECTOR_APP_MEM_LIMIT' "스냅숏추출 — 한도가 argv 에 실리지 않는다(compose 보간 통로다)"
_ex_cfg_n="$(grep -cE '^docker compose .* config ' "$SHIM_LOG" || true)"
if [ "$_ex_cfg_n" -ge 2 ]; then
  _ok "스냅숏추출 — compose 해석이 둘 이상이다 (${_ex_cfg_n}) — 한도를 덮은 해석에서도 설정 표면을 본다"
else
  _bad "스냅숏추출 — compose 해석이 ${_ex_cfg_n} 개다(한도를 덮은 해석의 표면 검사가 없다)"
fi
unset _ex_cfg_n
_ex_ml_total="$(grep -cE '^docker-memlimit-set ' "$SHIM_LOG" || true)"
_ex_ml_cfg="$(grep -E '^docker-memlimit-set ' "$SHIM_LOG" | grep -cE ' config ' || true)"
_ex_ml_run="$(grep -E '^docker-memlimit-set ' "$SHIM_LOG" | grep -cE ' run --rm ' || true)"
if [ "$_ex_ml_total" = 2 ] && [ "$_ex_ml_cfg" = 1 ] && [ "$_ex_ml_run" = 1 ]; then
  _ok "스냅숏추출 — 메모리 한도 덮기가 **그 두 호출에만** 걸린다(설정된 채 불린 호출 2 = 덮은 해석 1 + 일회 run 1)"
else
  _bad "스냅숏추출 — 한도 덮기가 샜다: 설정된 채 불린 호출 ${_ex_ml_total}(config ${_ex_ml_cfg} · run ${_ex_ml_run}) — 기대는 2(1·1)다"
fi
unset _ex_ml_total _ex_ml_cfg _ex_ml_run
# **붙임 둘의 host 쪽을 항목 경계까지** 잰다(`$*` 줄은 항목 안의 공백과 경계를 가르지 못한다).
# 재는 것은 「그 주의 잎인가」다 — 갈래로 붙이는 변이·남의 주를 붙이는 변이가 여기서 붉는다.
_ex_run_volume_values() {
  awk 'BEGIN { RS = "== call ==\n" }
    {
      n = split($0, L, "\n"); isrun = 0
      for (i = 1; i <= n; i++) if (L[i] == "run") isrun = 1
      if (!isrun) next
      for (i = 1; i < n; i++) if (L[i] == "-v") print L[i + 1]
    }' "$SHIM_ARGV_LOG" | LC_ALL=C sort -u
}
_ex_v_want="$(printf '%s\n%s\n' "${EX_RSROOT}/opening/${EX_WC}:${EX_IN_CONTAINER}" \
  "${EX_OUTROOT}/opening/${EX_WC}:${EX_OUT_IN_CONTAINER}" | LC_ALL=C sort)"
_ex_v_got="$(_ex_run_volume_values)"
if [ "$_ex_v_got" = "$_ex_v_want" ]; then
  _ok "스냅숏추출 — 일회 run 의 -v 값 집합이 기대와 정확히 같다($(_op_join_us "$_ex_v_got")) — 두 붙임의 host 쪽이 **그 주의 잎**이다"
else
  _bad "스냅숏추출 — 일회 run 의 -v 값 집합이 다르다: 받은 것 [$(_op_join_us "$_ex_v_got")] · 기대 [$(_op_join_us "$_ex_v_want")]"
fi
unset _ex_v_want _ex_v_got
_op_run_env_set_check 스냅숏추출 'JDK_JAVA_OPTIONS SPRING_MAIN_WEB_APPLICATION_TYPE '
_op_run_env_value_check 스냅숏추출 "$(printf 'JDK_JAVA_OPTIONS=-Xmx%s\nSPRING_MAIN_WEB_APPLICATION_TYPE=none' "$EX_HEAP")"

# ── 뽑을 주가 없다(우회 12) — 러너를 부르지 않고 0 ────────────────────────────
_ex_fixture
_ex_extracted "$EX_WC"; _ex_extracted "$EX_WD"
_run ./tools/prod-snapshot-extract.sh "${EX_ARGS[@]}"
_expect_rc 0 "스냅숏추출 — 모집단의 주를 다 뽑았으면 **exit 0** 이다"
_expect_text '뽑을 주가 없다' "스냅숏추출 — 그 결말이 사유를 한 줄로 말한다"
_expect_text '모집단 — 걸은 주 7 · 뽑음 3 · 뺌 1 · 남음 0 · 미완결 3 · 판정 불가 0' "스냅숏추출 — 그 run 의 요약 줄이 「다 뽑았다」를 수로 말한다(3+1+0+3+0=7)"
_expect_no_log ' run --rm' "스냅숏추출 — 뽑을 주가 없으면 호출 0 이다"
_ex_reset
_run ./tools/prod-snapshot-extract.sh "${EX_ARGS[@]}"
_expect_rc 0 "스냅숏추출 — 완결된 주가 하나도 없어도 **exit 0** 이다(수집이 먼저다)"
_expect_no_log ' run --rm' "스냅숏추출 — 그 결말도 호출 0 이다"

# ── 실행 상태의 주 디렉터리는 만들지 않는다 ───────────────────────────────────
_ex_fixture
rm -rf "${EX_RS_BRANCH:?}/${EX_WC:?}"
_run ./tools/prod-snapshot-extract.sh "${EX_ARGS[@]}"
_expect_rc 3 "스냅숏추출 — 고른 주의 실행 상태 디렉터리가 없으면 전제 실패(3)다"
_expect_no_log ' run --rm' "스냅숏추출 — 그 거절이 compose run 앞에서 끝난다(주 디렉터리 축)"
if [ ! -e "$EX_RS_BRANCH/$EX_WC" ]; then
  _ok "스냅숏추출 — 그 run 은 실행 상태의 주 디렉터리를 **만들지 않았다**"
else
  _bad "스냅숏추출 — 그 run 이 실행 상태의 주 디렉터리를 만들었다"
fi

# ── 종료 코드 — 러너 다섯과 래퍼의 번역(우회 8) ───────────────────────────────
_exit_code_equation_check 스냅숏추출 CollectionExitCode \
  app/src/main/kotlin/bidvector/app/collection/CollectionLines.kt tools/prod-snapshot-extract.sh
_ex_rc_case() { # <러너 종료 코드> <기대 래퍼 코드> <표식 기대 yes|no>
  local rrc="$1" want="$2" expect="$3"
  _ex_fixture
  : > "$SHIM_LOG"; RUN_RC=0
  SHIM_RUN_RC="$rrc" ./tools/prod-snapshot-extract.sh "${EX_ARGS[@]}" > "$T/out" 2> "$T/err" || RUN_RC=$?
  _expect_rc "$want" "스냅숏추출 — 러너 종료 ${rrc} → 래퍼 ${want}"
  if [ "$expect" = yes ] && [ -e "$EX_OUT_BRANCH/${EX_WC}.extracted" ]; then
    _ok "스냅숏추출 — 러너 ${rrc}: 추출 표식이 선다"
  elif [ "$expect" = no ] && [ ! -e "$EX_OUT_BRANCH/${EX_WC}.extracted" ]; then
    _ok "스냅숏추출 — 러너 ${rrc}: 추출 표식이 **서지 않는다**(0 이 아닌 결말에서는 세우지 않는다)"
  else
    _bad "스냅숏추출 — 러너 ${rrc}: 표식 기대 ${expect} 인데 실제는 $([ -e "$EX_OUT_BRANCH/${EX_WC}.extracted" ] && echo 있음 || echo 없음)"
  fi
}
_ex_rc_case 0 0 yes
_expect_text "주 ${EX_WC} 의 추출이 끝났다" "스냅숏추출 — 0 으로 끝난 run 이 그 주를 뽑았다고 말한다"
_ex_rc_case 1 1 no
_ex_rc_case 2 2 no
_ex_rc_case 3 5 no
_expect_text 'ALREADY_RUNNING' "스냅숏추출 — 그 줄이 옮긴 코드의 원래 이름을 보인다"
_ex_rc_case 4 6 no
_expect_text 'UNLOCKABLE' "스냅숏추출 — 그 줄이 옮긴 코드의 원래 이름을 보인다"
for _exrc in 125 126 127 137 143; do
  _ex_rc_case "$_exrc" 7 no
  _expect_text "예상 밖의 종료 코드 ${_exrc}" "스냅숏추출 — 모르는 코드는 **원래 값을 문면에 담아** 7 로 난다"
done
unset _exrc
SHIM_RUN_RC=0

# ── 신호 trap — 자기 컨테이너 하나만 치운다(우회 9) ───────────────────────────
_ex_fixture
SIG_SCRIPT=./tools/prod-snapshot-extract.sh
SIG_ONEOFF_SUFFIX=snapshot-extract
SIG_ARGS=("${EX_ARGS[@]}")
_signal_case TERM 143
if [ ! -e "$EX_OUT_BRANCH/${EX_WC}.extracted" ]; then
  _ok "스냅숏추출 — TERM 으로 끊긴 run 은 추출 표식을 세우지 않는다(다음 run 이 그 주를 다시 뽑는다)"
else
  _bad "스냅숏추출 — TERM 으로 끊긴 run 이 추출 표식을 세웠다 — 반쯤 쓴 산출물이 「뽑았다」로 읽힌다"
fi
# **HUP 뒤에도 표식이 서지 않는다**(vr M-2). 이 래퍼는 **손 실행**이라(runbook §21.2 · §21.6) 터미널이
# 끊길 때 오는 HUP 이 가장 그럴듯한 신호다. 앞 판은 TERM 뒤에만 표식 부재를 보아, **HUP trap 만**
# 표식을 세우는 변이가 초록이었다.
_ex_fixture
_signal_case HUP 129
if [ ! -e "$EX_OUT_BRANCH/${EX_WC}.extracted" ]; then
  _ok "스냅숏추출 — HUP 으로 끊긴 run 은 추출 표식을 세우지 않는다(손 실행에서 가장 그럴듯한 신호다)"
else
  _bad "스냅숏추출 — HUP 으로 끊긴 run 이 추출 표식을 세웠다 — 반쯤 쓴 산출물이 「뽑았다」로 읽힌다"
fi
# **INT 도 거동으로 잰다 — 다만 공용 `_signal_case` 로는 못 잰다**(vr L-6 · cr N-3(r2)).
#   ⓐ 비대화 셸이 `&` 로 띄운 명령은 SIGINT 를 `SIG_IGN` 으로 물려받고, bash 는 들어올 때 무시였던
#      신호를 trap 으로 되돌리지 못한다 — 앞 라운드가 거동을 재지 못한 사유다.
#   ⓑ 작업 제어(`set -m`)를 켜면 그 무시가 붙지 않는다(검증 레인이 `/proc/<pid>/status` 의 `SigIgn`
#      으로 쟀다). **그런데 그 순간** `&` 자식이 프로세스 그룹 리더가 되어 `setsid` 가 fork 하고,
#      `_signal_case` 가 쥔 `$!` 는 **곧 끝나는 setsid** 의 pid 가 된다 — `ps -o pgid= -p <죽은 pid>` 가
#      `pipefail` 로 실패해 **가드 자신이 그 자리에서 죽는다**(실측: 전건이 거기서 exit 1 · 탐침으로 재현).
# 그래서 이 한 신호만 **`setsid` 없이** 띄운다 — 작업 제어가 이미 새 그룹을 주므로 `$!` 가 곧 그
# 그룹이다(탐침: pgid == pid · `TRAPPED-INT` · rc 130). 공용 함수는 한 글자도 건드리지 않는다
# (형제 열두 자리의 모집단 불변). 운영의 손 실행에서 Ctrl-C 가 바로 이 자리다.
_ex_int_case() {
  local pid i n rc oneoff="${PROJ}-app-run-snapshot-extract"
  rm -f "$T/marker"
  : > "$SHIM_LOG"
  set -m
  SHIM_RUN_MARKER="$T/marker" SHIM_RUN_SLEEP=20 \
    ./tools/prod-snapshot-extract.sh "${EX_ARGS[@]}" > "$T/out" 2> "$T/err" &
  pid=$!
  set +m
  for i in $(seq 1 200); do [ -e "$T/marker" ] && break; sleep 0.1; done
  [ -e "$T/marker" ] || { kill -9 "$pid" 2>/dev/null || true; _die "INT 측정의 가짜 일회 컨테이너가 시작되지 않았다 — 판정 불가" 2; }
  kill -s INT -"$pid" 2>/dev/null || kill -s INT "$pid"
  RUN_RC=0
  wait "$pid" 2>/dev/null || RUN_RC=$?
  _expect_rc 130 "스냅숏추출 — INT 로 끝나면 그 신호로 죽는다(128+2 — 종료 코드를 꾸미지 않는다)"
  _expect_text "일회 컨테이너 ${oneoff} 를 치웠다" "스냅숏추출 — INT: trap 이 치운 것을 문면에 보인다"
  _expect_log "docker rm -f ${oneoff}\$" "스냅숏추출 — INT: trap 이 자기 컨테이너 이름 하나만 지운다"
  _expect_no_log 'rm .*(--filter|\*)' "스냅숏추출 — INT: trap 이 접두·필터로 지우지 않는다"
  n="$(grep -cE '^docker rm ' "$SHIM_LOG" || true)"
  if [ "$n" = 1 ]; then
    _ok "스냅숏추출 — INT: 삭제 호출이 하나다 (${n})"
  else
    _bad "스냅숏추출 — INT: 삭제 호출이 ${n} 개다"
  fi
  rc=0
  return "$rc"
}
_ex_fixture
_ex_int_case
if [ ! -e "$EX_OUT_BRANCH/${EX_WC}.extracted" ]; then
  _ok "스냅숏추출 — INT 로 끊긴 run 은 추출 표식을 세우지 않는다(Ctrl-C 가 손 실행의 그 자리다)"
else
  _bad "스냅숏추출 — INT 로 끊긴 run 이 추출 표식을 세웠다 — 반쯤 쓴 산출물이 「뽑았다」로 읽힌다"
fi

# 거동 축 **셋이 다 섰으니** 이 등식이 받는 것은 뒤에서 **덮는 줄**이다(vr L-6) — 셋 뒤에
# `trap '' INT` 한 줄을 더하면 위 세 거동 단언은 그대로 초록인데 운영에서는 그 신호가 무시된다.
# 그래서 `trap '<무엇이든>' <신호>` 꼴을 **전부** 뽑아 신호마다 **정확히 한 줄**인지 본다(앞 판은
# 핸들러 이름을 정규식에 박아 빈 핸들러 줄을 보지 못했다). 본문이 `$sig` 로 갈리는 꼴(cr N-3(r2))은
# 이제 **거동 셋**이 각각 표식 부재를 단언하므로 그쪽에서 선다.
_ex_traps="$(sed -n "s/^trap '\([^']*\)' \([A-Z]*\)\$/\2 \1/p" \
  tools/prod-snapshot-extract.sh | LC_ALL=C sort)"
_ex_traps_want="$(printf 'HUP _extract_on_signal HUP\nINT _extract_on_signal INT\nTERM _extract_on_signal TERM\n' | LC_ALL=C sort)"
if [ -n "$_ex_traps" ] && [ "$_ex_traps" = "$_ex_traps_want" ]; then
  _ok "스냅숏추출 — 신호 셋(TERM · INT · HUP)의 trap 줄이 **신호마다 정확히 하나**이고 셋이 한 함수로 간다 — 뒤에서 덮는 줄이 생기면 여기서 선다"
else
  _bad "스냅숏추출 — 신호 trap 줄 집합이 기대와 다르다: 받은 것 [$(printf '%s' "$_ex_traps" | tr '\n' '/')] · 기대 [$(printf '%s' "$_ex_traps_want" | tr '\n' '/')] — 덮어쓰는 줄이 있거나 한 신호가 다른 자리로 간다"
fi
unset _ex_traps _ex_traps_want
_ex_reset

# **절 끝에서 날짜를 다시 잰다**(cr M-2) — 이 절이 KST 자정을 걸쳤으면 위 fixture 의 주와 래퍼가 읽은
# 오늘이 갈려 거짓 BAD 가 난다. **여기서 끊지는 않는다**(cr L-3(r2)): 이 파일의 `_die` 는 `exit` 이라
# 그러면 뒤 절 약 1,700 단언이 한 번도 돌지 않고, 막는 것(거짓 BAD 둘)보다 가리는 것(뒤 절의 진짜
# 회귀)이 크다. 표식만 남기고 **파일 끝에서** 판정 불가로 낸다.
EX_MIDNIGHT_CROSSED=""
if [ "$(TZ=Asia/Seoul date +%F)" != "$EX_TODAY" ]; then
  EX_MIDNIGHT_CROSSED="$(TZ=Asia/Seoul date +%F)"
  echo "prod-guards-check: 추출 절이 KST 자정을 걸쳤다(${EX_TODAY} → ${EX_MIDNIGHT_CROSSED}) — 그 절의 판정은 **무효**다. 뒤 절은 계속 돌리고 끝에서 판정 불가로 낸다" >&2
fi

echo "== M17/17J 정기 백업 래퍼 — 인자 · 전제 · 종료 코드 · 뜬 것 읽기 · 보관 정리"
# 이 절이 재는 것은 **지우는 코드**가 중심이다. 보관 정리의 실측은 전부 `$T` 아래 **가짜 벌**로 하고
# 운영 보관 디렉터리(`/var/lib/bidvector-v2/backups`)에는 읽기도 쓰기도 없다(가짜 docker 와 같은 격리).
# ── 가짜 트리 둘 — 가드의 **공유 잠금**을 자기 자리로 보낸다(vr r2 M-3 · cr r2 M-5) ─────
# 앞 판은 백업 래퍼의 보관 정리와 복원 점검이 **이 host 의 진짜 `/run/lock/bidvector-v2/
# prod.restore-check.lock`** 을 잡았다. 이 host 는 운영 host 이기도 하다 — 그래서
#   ⓐ 그 잠금을 쥔 채 가드를 돌리면 **1224 / 33** 이었고(검사가 운영 상태에 결합),
#   ⓑ 가드가 도는 동안 운영자의 복원 점검이 `2`(미룸)를 받고, 타이머가 깔린 뒤에는 06:40 run 의
#      정리가 조용히 건너뛰어졌다(무경보),
#   ⓒ `_cleanup` 이 그 **공유 파일을 지우려** 하면서 check-then-act 창이 생겼다.
# 셋이 한 뿌리다: **고정 이름을 공유한다.**
#
# `tools/prod-env.sh` 의 `BIDVECTOR_PROD_LOCK_DIR` 는 **조건 없는 대입**이라 환경으로 덮을 수 없고,
# 그 파일은 이 slice 에서 **무접촉이 계약**이다(D-7 · diff 0). 그래서 고치지 않고 **가짜 트리**를 쓴다:
# `prod-env.sh` 만 **사본**이고 그 **한 줄**(잠금 자리)이 `$T/lock` 을 가리킨다. 나머지는 저장소
# 파일을 가리키는 **심링크**라 바이트 동일이 자명하다(`REPO_ROOT` 는 `cd`+`pwd` 의 논리 경로라
# 심링크 아래에서도 가짜 트리를 가리킨다 — 실측).
#
# **지우는 것은 `$T` 하나다** — 그래서 ⓒ 의 창이 구조적으로 사라진다.
# **불변식**(code-review r3 ⓐ): 이 검사가 **진짜** 잠금 자리(`/run/lock/bidvector-v2/`)에 만드는
# 파일은 **PID 로 고유한 자기 것뿐**이고(`prod.<프로젝트>-<pid>.lock` 꼴 · `_prod_project_lock` 이
# 만든다) **공유 고정 이름은 하나도 만들지 않는다**. 백업·복원 점검이 쓰는 배제 잠금처럼 고정 이름을
# 쓰는 자리는 전부 아래 `GUARD_LOCK_DIR` 로 간다. 새 잠금을 더하는 사람은 그 둘 가운데 어느 쪽인지
# 먼저 정해야 한다 — 「고정 이름 하나쯤」이 앞 판의 결함이었다(그 판은 공유 이름 둘을 run 마다 남겼다).
# **그 불변식을 단언으로 세우지 않는다**: 그 자리의 `bv-guards-check-*` 를 세면 **동시에 도는 다른
# 가드 run 의 자기 파일**이 걸린다(verifier r3 실측 — 다섯 다 살아 있는 run 의 것이었다). 계수로는
# 「남이 남긴 것」과 「남이 지금 쓰는 것」이 갈리지 않으므로 그 단언은 거짓 양성을 낸다.
GUARD_LOCK_DIR="$T/lock"
install -d -m 0700 "$GUARD_LOCK_DIR" || _die "가드 전용 잠금 자리를 만들지 못했다 — 판정 불가" 2
_mk_fake_tree() { # <트리 경로> <심링크로 둘 tools 파일…>
  local tree="$1" f
  shift
  install -d -m 0755 "$tree/tools" "$tree/docker" || _die "가짜 트리를 만들지 못했다: ${tree}(판정 불가)" 2
  for f in "$@"; do
    ln -sfn "$REPO_ROOT/tools/$f" "$tree/tools/$f" || _die "가짜 트리에 ${f} 를 걸지 못했다 — 판정 불가" 2
  done
  for f in prod.env.template compose.yaml compose.local-tls.yaml compose.prod.yaml; do
    ln -sfn "$REPO_ROOT/docker/$f" "$tree/docker/$f" || _die "가짜 트리에 docker/${f} 를 걸지 못했다 — 판정 불가" 2
  done
  # **사본은 `prod-env.sh` 하나이고 바뀐 줄도 하나다.**
  # **리다이렉션 앞에 그 자리를 비운다**(code-review r3 L-3). 지금 두 call site 는 `prod-env.sh` 를
  # `$@` 에 넣지 않으므로 그 경로에 심링크가 걸리지 않는다 — 그러나 누가 그 이름을 `$@` 에 더하는 날
  # 심링크가 **먼저** 걸리고 `>` 가 그 링크를 따라가 **저장소의 `tools/prod-env.sh` 를 덮어쓴다**.
  # 뒤의 `diff` 등식은 그때 0 줄을 보고 판정 불가로 서지만 그것은 **이미 덮어쓴 뒤**다. 이 slice 의
  # 계약은 그 파일 diff 0(D-7)이고, 가드는 CI 와 여러 레인에서 수시로 돈다.
  rm -f "$tree/tools/prod-env.sh"
  sed "s|^BIDVECTOR_PROD_LOCK_DIR=.*|BIDVECTOR_PROD_LOCK_DIR=${GUARD_LOCK_DIR}|" \
    "$REPO_ROOT/tools/prod-env.sh" > "$tree/tools/prod-env.sh" \
    || _die "가짜 트리의 prod-env.sh 사본을 만들지 못했다 — 판정 불가" 2
  local changed
  changed="$(diff "$REPO_ROOT/tools/prod-env.sh" "$tree/tools/prod-env.sh" | command grep -c '^[<>]' || true)"
  [ "$changed" = 2 ] \
    || _die "가짜 트리의 prod-env.sh 사본이 저장소 파일과 **한 줄만** 다르지 않다(diff 줄 ${changed} · 2 이어야) — 그러면 이 트리에서 잰 것이 저장소 거동이 아니다(판정 불가)" 2
  command grep -qxF "BIDVECTOR_PROD_LOCK_DIR=${GUARD_LOCK_DIR}" "$tree/tools/prod-env.sh" \
    || _die "가짜 트리의 잠금 자리 치환이 먹지 않았다: ${tree}(판정 불가)" 2
}
_mk_fake_tree "$T/bk-tree" prod-backup.sh db-backup.sh
_mk_fake_tree "$T/rc-tree" prod-restore-check.sh
# **가짜 `db-restore.sh` 는 트리의 일부다.** 복원 점검은 `./tools/db-restore.sh` 를 **경로로** 부르고
# 저장소의 그 파일은 이 slice 에서 무접촉이므로, 종료 코드 표와 판정 줄 읽기를 실행으로 재려면 그
# 자리에 가짜가 있어야 한다. 트리의 나머지는 심링크이고 이것만 실제 파일이다.
cat > "$T/rc-tree/tools/db-restore.sh" <<'FAKEDR'
#!/usr/bin/env bash
# 가짜 db-restore — 종료 코드와 **끝 줄**을 환경이 정한다(prod-guards-check 전용).
[ -z "${FAKE_DR_OUT:-}" ] || printf '%s\n' "$FAKE_DR_OUT"
[ -z "${FAKE_DR_LAST:-}" ] || printf '%s\n' "$FAKE_DR_LAST"
exit "${FAKE_DR_RC:-0}"
FAKEDR
chmod +x "$T/rc-tree/tools/db-restore.sh"
BK_SH="$T/bk-tree/tools/prod-backup.sh"
RC_SH="$T/rc-tree/tools/prod-restore-check.sh"

echo "== release(prod-release.sh) — 캐시 없이 짓는가 · 실패한 뒤 트리를 되돌리는 길을 말하는가 (2026-12-18)"
_mk_fake_tree "$T/release-tree" prod-release.sh
# release 는 상태 잠금을 잡지 않으므로 prod-env.sh 도 잠금 자리를 바꾼 사본 대신 진짜 파일을 가리킨다.
ln -sfn "$REPO_ROOT/tools/prod-env.sh" "$T/release-tree/tools/prod-env.sh"
# 정책 파일은 진짜를 읽되 **allowlist 는 고정 fixture 로 가린다**(cr LOW) — preflight 가 「가장 이른 만료 14 일」을
# 오늘 날짜로 재므로, 진짜 allowlist 에 등재가 들어오고 만료가 다가오는 날 이 절이 이 코드와 무관하게 붉는다.
install -d -m 0755 "$T/release-tree/config/quality" "$T/release-bin"
ln -sfn "$REPO_ROOT/config/quality/vuln-policy.properties" "$T/release-tree/config/quality/vuln-policy.properties"
printf '# 등재 0 — release 거동 검사의 고정 fixture\n' > "$T/release-tree/config/quality/vuln-allowlist.properties"
cat > "$T/release-bin/docker" <<'FAKERELEASEDOCKER'
#!/usr/bin/env bash
printf 'docker %s\n' "$*" >> "${SHIM_LOG:?}"
if [ "${1:-}" = image ] && [ "${2:-}" = inspect ]; then
  case " $* " in
    *" --format "*) printf 'sha256:%s\n' "$(printf '%s' "${3:-}" | sha256sum | cut -d' ' -f1)" ;;
    # 「그 참조가 있는가」는 **그 run 이 정한 태그 하나**만 있다고 답한다 — 기본은 아무것도 없다.
    # `--source-tag` 갈래는 원본 넷이 **있고** release 태그 넷이 **없어야** 전제를 지난다.
    *) case "${3:-}" in
         *":${FAKE_RELEASE_PRESENT_TAG:-__none__}") exit 0 ;;
         *) exit 1 ;;
       esac ;;
  esac
fi
# 빌드 실패와 거두기 실패의 손잡이(2026-12-22 사고가 만든 두 갈래) · 빌드 중 신호로 끊김.
if [ "${1:-}" = compose ]; then
  case " $* " in
    *" build "*)
      if [ "${FAKE_RELEASE_SIGNAL_AT:-}" = build ]; then . "${FAKE_SIGNAL_LIB:?}"; _fake_signal_release; fi
      exit "${FAKE_RELEASE_COMPOSE_BUILD_RC:-0}" ;;
  esac
fi
if [ "${1:-}" = builder ] && [ "${2:-}" = prune ]; then exit "${FAKE_RELEASE_PRUNE_RC:-0}"; fi
exit 0
FAKERELEASEDOCKER
cat > "$T/release-bin/git" <<'FAKERELEASEGIT'
#!/usr/bin/env bash
printf 'git %s\n' "$*" >> "${SHIM_LOG:?}"
case "${1:-}" in
  status) ;;
  rev-parse) [ -n "${SHIM_GIT_HEAD:-}" ] || exit 128; printf '%s\n' "$SHIM_GIT_HEAD" ;;
  ls-tree) printf 'V1__init.sql\n' ;;
  *) exit 99 ;;
esac
exit 0
FAKERELEASEGIT
for f in gradlew tools/image-hygiene-check.sh tools/vuln-scan-check.sh tools/prod-env-keys-check.sh; do
  cat > "$T/release-tree/$f" <<'FAKERELEASEGATE'
#!/usr/bin/env bash
case "${0##*/}" in
  gradlew) rc="${FAKE_RELEASE_GRADLEW_RC:-0}" ;;
  image-hygiene-check.sh) rc="${FAKE_RELEASE_HYGIENE_RC:-0}" ;;
  vuln-scan-check.sh) rc="${FAKE_RELEASE_VULN_RC:-0}" ;;
  prod-env-keys-check.sh) rc="${FAKE_RELEASE_ENV_KEYS_RC:-0}" ;;
  *) exit 99 ;;
esac
# 게이트 중 신호로 끊김 — 위생 게이트 자리 하나로 족하다(그 뒤 자리는 같은 trap 을 지난다).
if [ "${FAKE_RELEASE_SIGNAL_AT:-}" = gate ] && [ "${0##*/}" = image-hygiene-check.sh ]; then
  . "${FAKE_SIGNAL_LIB:?}"; _fake_signal_release
fi
exit "$rc"
FAKERELEASEGATE
done
chmod +x "$T/release-bin/docker" "$T/release-bin/git" "$T/release-tree/gradlew" \
  "$T/release-tree/tools/image-hygiene-check.sh" "$T/release-tree/tools/vuln-scan-check.sh" \
  "$T/release-tree/tools/prod-env-keys-check.sh"
# ── 디스크 여력 가드의 가짜 `df` 와 고정 mountinfo (2026-12-22 사고) ───────────────
# 이 장비의 **진짜** `/mnt/c` 여유는 문턱 아래다(2026-12-23 에 4.4GB). 그러나 `df` 도 가짜라 fixture 를
# 받지 못한 실행이 **거절로 끝나지는 않는다** — 가짜가 성한 값을 내므로 조용히 통과한다(실측: 아래
# `_release_run` 에서 `BIDVECTOR_MOUNTINFO` 를 걷은 변이가 어긋남 5 였고 그 가운데 넷은 볼륨 이름을
# 글자로 든 단언이었다). 그래서 「이 절의 모든 실행이 고정 mountinfo 를 받는다」를 지는 것은 거절이
# 아니라 절 끝의 **df 호출 대상 집합 등식**이다(그 변이에서 그 집합이 `/mnt/c` 로 나왔다).
RELEASE_DF_LOG="$T/release-df.log"
RELEASE_DF_REJECT_LOG="$T/release-df-reject.log"
: > "$RELEASE_DF_LOG"
: > "$RELEASE_DF_REJECT_LOG"
cat > "$T/release-bin/df" <<'FAKERELEASEDF'
#!/usr/bin/env bash
# 가짜 df — **argv 의 꼴부터 본다**(vr F-3). 단위 플래그가 바뀌면 여유가 1024 배로 읽혀 가드가
# 사실상 꺼지는데, 마지막 인자만 보던 앞 판에서는 `-Pm` → `-Pk` 변이가 초록이었다.
if [ "$#" -ne 3 ] || [ "$1" != -Pm ] || [ "$2" != -- ]; then
  printf 'df-rejected %s\n' "$*" >> "${SHIM_LOG:?}"
  printf '%s\n' "$*" >> "${RELEASE_DF_REJECT_LOG:?}"
  echo "fake df: '-Pm -- <마운트>' 가 아닌 argv 는 받지 않는다: $*" >&2
  exit 64
fi
_t="$3"
# 그 호출을 run 별 로그와 **누적** 로그 둘에 적는다(run 별 로그는 `_run` 이 되감으므로 절 전체의
# 대상 집합은 누적 로그에만 남는다).
printf 'df %s\n' "$_t" >> "${SHIM_LOG:?}"
printf '%s\n' "$_t" >> "${RELEASE_DF_LOG:?}"
[ "${FAKE_DF_RC:-0}" = 0 ] || exit "$FAKE_DF_RC"
_a="${FAKE_DF_AVAIL:-999999}"
case " ${FAKE_DF_LOW_TARGETS:-} " in *" $_t "*) _a="${FAKE_DF_LOW:-0}" ;; esac
# Used 를 **큰 값**으로 둔다(이 장비의 실제 출력 꼴 그대로). 여유를 앞에서 넷째 칸으로 읽는 판은
# 볼륨 이름에 공백이 있을 때 이 값을 여유로 읽어 문턱을 넘기므로, 그 어긋남이 조용히 통과한다
# (vr F-6 실측: 여유 100MB 가 77777MB 로 읽혔다).
printf '%s\n' "Filesystem 1048576-blocks Used Available Capacity Mounted on" \
  "${FAKE_DF_SOURCE:-fake} 975645 964535 ${_a} 99% ${_t}"
FAKERELEASEDF
chmod +x "$T/release-bin/df"
# 가짜 docker 와 가짜 게이트가 함께 쓰는 한 함수 — **`source` 로 읽는다.** 별도 프로세스로 부르면
# `$PPID` 가 조부모가 되어 엉뚱한 것을 죽인다.
# 자리는 **PATH 밖**이다(cr R-5) — `$T/release-bin` 은 가짜 **명령**이 사는 자리이고, `source` 전용
# 파일을 거기 섞으면 다음 저자가 실행 권한을 붙일 틈이 남는다.
install -d -m 0755 "$T/release-lib" || _die "가짜 함수 자리를 만들지 못했다 — 판정 불가" 2
FAKE_SIGNAL_LIB="$T/release-lib/_fake-signal.sh"
cat > "$FAKE_SIGNAL_LIB" <<'FAKESIGNAL'
_fake_signal_release() {
  # **부모가 정말 그 스크립트일 때만 보낸다** — 아니면 하네스 자신을 죽인다. `/proc/<pid>/cmdline`
  # 은 NUL 로 이어져 있어 첫 토막(`argv[0]` = `bash`)만 읽으면 어떤 부모와도 어긋난다(실측).
  local cl
  cl="$(tr '\0' ' ' < "/proc/$PPID/cmdline" 2>/dev/null || true)"
  case "$cl" in
    # **보냈다는 것을 실행 로그에 적는다**(cr R-3). 아래 `exit 9` 탈출구로 빠져도 끊긴 실행의 나머지
    # 단언(0 아닌 종료 코드 · 태그 거둠 · 거두기 수 · 차례)이 **전부 같은 답**을 내므로, 신호 전달
    # 여부를 가르는 것은 이 줄뿐이다. `kill` **앞**에 적는다 — 뒤에 적으면 부모가 먼저 끝나 경합한다.
    *prod-release.sh*) printf 'signal TERM %s\n' "$PPID" >> "${SHIM_LOG:?}"; kill -TERM "$PPID" ;;
    *) echo "fake: 부모가 prod-release.sh 가 아니다 — 신호를 보내지 않는다: [${cl}]" >&2; exit 9 ;;
  esac
}
FAKESIGNAL
# mountinfo fixture — 마운트 경로는 이 장비에 **없는** 이름이다(실제 볼륨이 판정에 들어오면 바로 보인다).
# 음성 표본 둘: 같은 장비의 `aname=drivers` 9p(드라이브가 아니다) · 9p 가 아닌 뿌리.
# 줄의 꼴은 이 장비의 `/mnt/c` 줄 그대로이고 마운트 경로만 fixture 전용 이름이다(2026-12-23 실측).
RELEASE_MI_TWO="$T/release-mountinfo-two"
cat > "$RELEASE_MI_TWO" <<'FAKEMOUNTINFO'
25 1 8:32 / / rw,relatime - ext4 /dev/sdc rw,discard,errors=remount-ro,data=ordered
129 80 0:67 / /mnt/fixc rw,noatime - 9p C:\134 rw,aname=drvfs;path=C:\;uid=1000;gid=1000;symlinkroot=/mnt/,cache=5,access=client,msize=65536,trans=fd,rfd=6,wfd=6
130 80 0:68 / /mnt/fixd rw,noatime - 9p D:\134 rw,aname=drvfs;path=D:\;uid=1000;gid=1000;symlinkroot=/mnt/,cache=5,access=client,msize=65536,trans=fd,rfd=6,wfd=6
131 80 0:69 / /usr/lib/wsl/drivers ro,nosuid,nodev,noatime - 9p drivers ro,dirsync,aname=drivers;symlinkroot=/mnt/,mmap,access=client,msize=65536,trans=fd,rfd=5,wfd=5
FAKEMOUNTINFO
# 드라이브 마운트 0 인 fixture — 위에서 `aname=drvfs` 줄 둘만 뺀다. 남는 것은 9p 가 아닌 뿌리와
# **`aname=drivers` 9p** 라, 이 fixture 가 0 을 내는 것이 곧 「그 9p 를 드라이브로 세지 않는다」다.
RELEASE_MI_NONE="$T/release-mountinfo-none"
command grep -v 'aname=drvfs' "$RELEASE_MI_TWO" > "$RELEASE_MI_NONE" \
  || _die "드라이브 0 fixture 를 만들지 못했다 — 판정 불가" 2
RELEASE_MI_MISSING="$T/no-such-mountinfo"
# **파서의 표본 셋**(vr F-9 — 아래 셋을 재는 단언이 없어 파서를 무르게 하는 변이 넷이 초록이었다).
# ① 선택 필드(`shared:N` · `master:N`)를 든 드라이브 줄은 **센다** — 구분자 자리를 고정하는 판은
# 이 줄에서 `shared:1` 을 fstype 으로 읽고 떨군다. ② `aname=drvfs2` 는 세지 않는다(토큰 등식이지
# 부분 문자열이 아니다). ③ fstype 이 `9p` 가 아닌데 그 옵션을 든 줄도 세지 않는다.
RELEASE_MI_SAMPLES="$T/release-mountinfo-samples"
cat > "$RELEASE_MI_SAMPLES" <<'FAKEMOUNTINFOSAMPLES'
25 1 8:32 / / rw,relatime - ext4 /dev/sdc rw,discard,errors=remount-ro,data=ordered
140 80 0:70 / /mnt/fixopt rw,noatime shared:1 master:2 - 9p E:\134 rw,aname=drvfs;path=E:\;uid=1000;gid=1000;symlinkroot=/mnt/,cache=5,access=client,msize=65536,trans=fd,rfd=6,wfd=6
141 80 0:71 / /mnt/fixsub rw,noatime - 9p F:\134 rw,aname=drvfs2;path=F:\;uid=1000;gid=1000;symlinkroot=/mnt/,cache=5
142 80 0:72 / /mnt/fixext rw,noatime - ext4 /dev/sdd rw,aname=drvfs;data=ordered
FAKEMOUNTINFOSAMPLES
# 읽은 줄이 0 인 둘 — 빈 파일과 **디렉터리**. `-r` 은 둘 다 지나고, 프로세스 치환은 awk 의 종료
# 코드를 버린다 — 앞 판은 그래서 둘 다 「마운트 0」으로 읽고 빌드로 넘어갔다(vr F-5 · cr M-1).
RELEASE_MI_EMPTY="$T/release-mountinfo-empty"
: > "$RELEASE_MI_EMPTY"
RELEASE_MI_DIR="$T/release-mountinfo-dir"
install -d -m 0755 "$RELEASE_MI_DIR" || _die "디렉터리 mountinfo fixture 를 만들지 못했다 — 판정 불가" 2
RELEASE_SH="$T/release-tree/tools/prod-release.sh"
RELEASE_TAG=rel-release-new
RELEASE_CURRENT=rel-release-current
RELEASE_HEAD="$OTHER_SHA"
RELEASE_STATE="$T/release-state"
RELEASE_ARGS=(--tag "$RELEASE_TAG" --state-dir "$RELEASE_STATE" --env-file "$T/env/prod.env" --accept-no-vuln-scan)
_release_fixture() { # <current release|-> <그 manifest 의 git_sha|->
  rm -rf "${RELEASE_STATE:?}"
  install -d -m 0755 "$RELEASE_STATE/releases"
  if [ "$1" != - ]; then
    printf '%s\n' "$1" > "$RELEASE_STATE/current"
    printf 'release=%s\ngit_sha=%s\n' "$1" "$2" > "$RELEASE_STATE/releases/$1.manifest"
  fi
}
# ── stderr 가 죽은 실행 (vr R1 · R2) ──────────────────────────────────────────────
# 터미널이 닫히거나 파이프의 읽는 쪽이 사라진 실행에서는 **쓰기 자체가 실패한다.** 두 꼴은 실패하는
# 방식이 달라 각각 다른 자리를 잠근다 — 둘 다 배경 프로세스도 sleep 도 없이 **순차적으로** 만든다.
#   full  — `/dev/full` 은 ENOSPC 로 거절한다(신호가 없다). `echo` 가 비영을 돌려주므로 `set -e` 아래의
#           trap 은 거기서 끊기고, `_on_exit` 의 `set +e` 가 그것을 연다. 종료 코드까지 갈린다(실측:
#           끊긴 trap 은 원래 코드 대신 1 을 낸다).
#   epipe — 읽는 쪽이 **없는** FIFO 다. 같은 셸에서 `3<>` 로 읽는 쪽을 쥔 채 stderr 를 열고 그 fd 를
#           닫으면 읽는 쪽이 사라진다 — 경합이 없다(`3<>` 는 막히지 않는다). 쓰기가 SIGPIPE 를 받으므로
#           `_on_exit` 의 `trap '' PIPE` 만이 trap 을 끝까지 돌게 한다.
#
# **두 꼴 다 「쓰기가 정말 거절되는가」를 쓰기로 확인해 실행 로그에 적는다**(양성 대조 · vr R2-2 · R2-1).
# 뒤 확인은 할 수 없다 — 읽는 쪽이 없는 FIFO 를 쓰기로 **여는** 것은 EPIPE 가 아니라 **막힘**이다
# (그래서 `3<>` 가 필요하다). 대조가 없으면 재지정이 조용히 성한 stderr 가 된 판(`/dev/full` 이
# `/dev/null` 로 바뀌거나 `mkfifo` 가 실패해 보통 파일이 된 판)과 구별되지 않는다.
#
# **처분을 세우는 그 토막 자신도 단언이 문다**(vr R3-1 · cr r3 MEDIUM · 계약 갱신 3). 래퍼가
# `trap "" PIPE` **앞**에서 처분을 **관측해** 실행 로그에 적고(그 자리의 `trap -p PIPE` 는 기본이면
# 빈 출력, 무시면 그 줄을 낸다 — 실측), FIFO run 둘이 그 줄을 단언한다. 이 관측이 없으면 처방을
# 걷는 변이가 **두 환경 모두 조용하다** — 나머지 단언은 무시 환경에서도 같은 값을 내기 때문이다.
#
# **FIFO 꼴은 띄우는 자리가 SIGPIPE 의 처분을 기본으로 세운다**(vr R2-1 · 계약 갱신 3). bash 는
# **시작할 때 이미 무시된 신호를 `trap - PIPE` 로 되돌리지 못한다**(실측: `SigIgn` 에 PIPE 비트가
# 남는다 · `env --default-signal=PIPE` 로는 0 이 된다). SIGPIPE 를 무시한 채 하네스를 띄운 환경
# (CI 러너가 그랬다)에서는 그래서 이 run 이 다른 종료 코드로 끝났고, 그 환경에서는 `trap '' PIPE` 를
# 걷은 변이도 그 한 단언만 붉어 **잠금이 느슨해진다**. 처분을 여기서 세우면 두 환경이 같아진다.
RELEASE_WRAP=()
RELEASE_WRAP_FULL=(bash -c 'set -e
  exec 2>/dev/full
  if printf "probe\n" >&2; then printf "full-probe-wrote\n" >> "${SHIM_LOG:?}"
  else printf "full-probe-failed\n" >> "${SHIM_LOG:?}"; fi
  exec "$@"' _)
RELEASE_WRAP_EPIPE=(env --default-signal=PIPE bash -c 'set -e
  rm -f "$1"; mkfifo "$1"; [ -p "$1" ]
  exec 3<>"$1"; exec 2>"$1"; exec 3>&-
  if [ -z "$(trap -p PIPE)" ]; then printf "epipe-disposition-default\n" >> "${SHIM_LOG:?}"; fi
  trap "" PIPE
  if printf "probe\n" >&2; then printf "epipe-probe-wrote\n" >> "${SHIM_LOG:?}"
  else printf "epipe-probe-failed\n" >> "${SHIM_LOG:?}"; fi
  trap - PIPE
  shift; exec "$@"' _ "$T/release-epipe.fifo")
_release_run_deadstderr() { # <full|epipe> <release 인자…>
  local mode="$1"
  shift
  case "$mode" in
    full) RELEASE_WRAP=("${RELEASE_WRAP_FULL[@]}") ;;
    epipe) RELEASE_WRAP=("${RELEASE_WRAP_EPIPE[@]}") ;;
    *) _die "죽은 stderr 의 꼴을 모른다: ${mode}" 2 ;;
  esac
  _release_run "$@"
  # **되돌리는 자리가 함수 안이다** — 호출부에 맡기면 한 run 을 빠뜨려도 조용하다(그 run 의 문면
  # 단언이 빈 `$T/err` 를 읽어 붉지만, 문면 단언이 없는 run 이면 그조차 없다).
  RELEASE_WRAP=()
}
_release_run() {
  PATH="$T/release-bin:$PATH" SHIM_GIT_HEAD="$RELEASE_HEAD" \
  BIDVECTOR_MOUNTINFO="${BIDVECTOR_MOUNTINFO:-$RELEASE_MI_TWO}" RELEASE_DF_LOG="$RELEASE_DF_LOG" \
  RELEASE_DF_REJECT_LOG="$RELEASE_DF_REJECT_LOG" FAKE_SIGNAL_LIB="$FAKE_SIGNAL_LIB" \
  FAKE_DF_AVAIL="${FAKE_DF_AVAIL:-999999}" FAKE_DF_LOW="${FAKE_DF_LOW:-0}" \
  FAKE_DF_RC="${FAKE_DF_RC:-0}" FAKE_DF_SOURCE="${FAKE_DF_SOURCE:-fake}" \
  FAKE_RELEASE_SIGNAL_AT="${FAKE_RELEASE_SIGNAL_AT:-}" \
  FAKE_DF_LOW_TARGETS="${FAKE_DF_LOW_TARGETS:-}" FAKE_RELEASE_PRESENT_TAG="${FAKE_RELEASE_PRESENT_TAG:-__none__}" \
  FAKE_RELEASE_COMPOSE_BUILD_RC="${FAKE_RELEASE_COMPOSE_BUILD_RC:-0}" FAKE_RELEASE_PRUNE_RC="${FAKE_RELEASE_PRUNE_RC:-0}" \
  FAKE_RELEASE_HYGIENE_RC="${FAKE_RELEASE_HYGIENE_RC:-0}" FAKE_RELEASE_VULN_RC="${FAKE_RELEASE_VULN_RC:-0}" \
  FAKE_RELEASE_ENV_KEYS_RC="${FAKE_RELEASE_ENV_KEYS_RC:-0}" FAKE_RELEASE_GRADLEW_RC="${FAKE_RELEASE_GRADLEW_RC:-0}" \
    _run "${RELEASE_WRAP[@]}" "$RELEASE_SH" "${RELEASE_ARGS[@]}" "$@"
}
# 이 run 의 거두기 호출 수. 「없음」과 「못 셌음」이 같은 값이 되지 않게 `n+0` 으로 낸다.
_release_prune_n() { awk '/^docker builder prune / {n++} END {print n+0}' "$SHIM_LOG"; }
_release_first_line() { awk -v re="$1" '$0 ~ re {print NR; exit}' "$SHIM_LOG"; }
_release_last_line() { awk -v re="$1" '$0 ~ re {n = NR} END {print n+0}' "$SHIM_LOG"; }
_release_expect_prune_n() { # <기대 수> <이름>
  local got
  got="$(_release_prune_n)"
  if [ "$got" = "$1" ]; then _ok "$2 (거두기 ${got} 회)"; else _bad "$2 — 거두기가 ${got} 회다($1 이어야)"; fi
}
# **금지 열거가 아니라 등식이다**(vr F-2 · cr L-1). 앞 판의 `--all| -a( |$)` 는 `-af` 처럼 묶인 꼴과
# `--force --filter until=24h` 를 놓쳤고(둘 다 초록이었다), 열거를 늘리는 쪽은 다음 꼴에서 다시 열린다.
# D-2 가 요구하는 것은 「그 글자 그대로」이므로 **그 run 의 거두기 줄 전부가 한 글자까지 같은가**를 본다.
# 1 줄 이상을 함께 요구해 공허하게 참이 되지 않게 한다.
_release_expect_prune_verbatim() { # <이름>
  local n other
  n="$(_release_prune_n)"
  other="$(awk '/^docker builder prune / && $0 != "docker builder prune --force" {n++} END {print n+0}' "$SHIM_LOG")"
  if [ "$n" -ge 1 ] && [ "$other" = 0 ]; then
    _ok "$1 (거두기 ${n} 줄이 전부 'docker builder prune --force' 와 글자가 같다)"
  else
    _bad "$1 — 거두기 ${n} 줄 가운데 ${other} 줄이 그 글자와 다르다(1 줄 이상이고 전부 같아야)"
  fi
}
_release_expect_prune_after_rm() { # <이름> — 태그가 사라져야 그 층이 거둘 수 있는 것이 된다
  local rm_last prune_last
  rm_last="$(_release_last_line '^docker image rm ')"
  prune_last="$(_release_last_line '^docker builder prune ')"
  if [ "$rm_last" -gt 0 ] && [ "$prune_last" -gt "$rm_last" ]; then
    _ok "$1 — 마지막 거두기가 **마지막 태그 거둠 뒤**다(로그 줄 ${rm_last} < ${prune_last})"
  else
    _bad "$1 — 마지막 거두기가 태그 거둠보다 앞이거나 없다(마지막 image rm ${rm_last} · 마지막 거두기 ${prune_last})"
  fi
}
_release_expect_advice() { # <현행 release 의 git_sha>
  _expect_text "현행 release 는 ${RELEASE_CURRENT} 이다" "release — 실패 안내가 현행 release 이름을 보인다"
  _expect_text "이 트리\(HEAD ${RELEASE_HEAD:0:12}\)는 .*주기 러너가 전제 실패" "release — 실패 안내가 HEAD 와 주기 러너 전제 실패를 보인다"
  _expect_text "git checkout --detach $1" "release — 실패 안내가 현행 release 의 40자 커밋으로 되돌리는 명령을 보인다"
  # 위 셋은 stdout 과 stderr 를 함께 읽는다 — 안내가 stdout 으로 새는 판은 여기서 잡는다(cr MEDIUM).
  if command grep -qE 'prod-release: 현행 release 는|git checkout --detach' "$T/out"; then
    _bad "release — 실패 안내가 stdout 으로 샜다(stderr 로만 가야 한다)"
  else
    _ok "release — 실패 안내는 stderr 로만 간다(stdout 에 0)"
  fi
}
_release_expect_no_advice() {
  _expect_no_text 'prod-release: 현행 release 는' "release — 이 갈래는 트리 되돌림 안내를 내지 않는다"
}

_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
_release_run --apply
_expect_rc 0 "release apply 성공 — 종료 코드 0"
_expect_log 'compose .* build --no-cache ' "release apply — compose 빌드가 --no-cache 를 싣는다"
release_build_without_cache="$(awk '/compose .* build / && $0 !~ / build --no-cache / {n++} END {print n+0}' "$SHIM_LOG")"
if [ "$release_build_without_cache" = 0 ]; then
  _ok "release apply — --no-cache 없는 compose 빌드 호출이 0 이다"
else
  _bad "release apply — --no-cache 없는 compose 빌드 호출이 ${release_build_without_cache} 개다"
fi
_release_expect_no_advice
# 성공한 release 의 태그는 남는다(vr M-1) — 합친 EXIT trap 이 끝에서 태그를 거두는 판은 여기서 붉다.
_expect_no_text '거뒀다' "release apply 성공 — 「태그를 거뒀다」 문면이 없다"
_expect_no_log '^docker image rm ' "release apply 성공 — docker image rm 호출이 0 이다"

_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
_release_run
_expect_rc 0 "release dry-run 성공 — 종료 코드 0"
if command grep -qE '\[계획\].* build --no-cache app web proxy ml-serving$' "$T/out"; then
  _ok "release dry-run — 계획 줄이 build --no-cache 를 싣는다"
else
  _bad "release dry-run — 계획 줄에 build --no-cache 가 없다"
fi
_release_expect_no_advice

_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
FAKE_RELEASE_HYGIENE_RC=1 _release_run --apply
_expect_rc 1 "release 게이트 실패 — 위생 스텁의 종료 코드 1 을 그대로 낸다"
release_tag_message="prod-release: 실패(exit 1) — 이 실행이 붙인 release 태그 ${RELEASE_TAG} 를 거뒀다. 원인을 고친 뒤 **같은 태그로 다시** 돌릴 수 있다"
if command grep -qF -- "$release_tag_message" "$T/err"; then
  _ok "release 게이트 실패 — 「태그를 거뒀다」 기존 문면을 한 글자도 바꾸지 않는다"
else
  _bad "release 게이트 실패 — 기존 태그 정리 문면이 없거나 달라졌다"
fi
_expect_log "^docker image rm bidvector/app:${RELEASE_TAG}\$" "release 게이트 실패 — 이 실행이 붙인 태그를 거둔다(위 성공 갈래의 0 이 공허하지 않다)"
_release_expect_advice "$PREV_SHA"

_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
rm -f "$RELEASE_STATE/releases/$RELEASE_CURRENT.manifest"
FAKE_RELEASE_HYGIENE_RC=1 _release_run --apply
_expect_rc 1 "release 게이트 실패 + 현행 release 의 manifest 없음 — 종료 코드 1 을 유지한다"
_release_expect_no_advice

_release_fixture "$RELEASE_CURRENT" notasha
FAKE_RELEASE_HYGIENE_RC=1 _release_run --apply
_expect_rc 1 "release 게이트 실패 + manifest 의 git_sha 가 40 자 커밋이 아님 — 종료 코드 1 을 유지한다"
_release_expect_no_advice
_expect_no_text 'git checkout --detach' "release — 읽지 못한 커밋으로는 되돌림 명령을 보이지 않는다"

_release_fixture - -
FAKE_RELEASE_HYGIENE_RC=1 _release_run --apply
_expect_rc 1 "release 게이트 실패 + current 없음 — 종료 코드 1 을 유지한다"
_release_expect_no_advice

_release_fixture "$RELEASE_CURRENT" "$RELEASE_HEAD"
FAKE_RELEASE_HYGIENE_RC=1 _release_run --apply
_expect_rc 1 "release 게이트 실패 + current 커밋 == HEAD — 종료 코드 1 을 유지한다"
_release_expect_no_advice

_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
printf 'release=%s\ngit_sha=%s\n' "$RELEASE_TAG" "$RELEASE_HEAD" > "$RELEASE_STATE/releases/$RELEASE_TAG.manifest"
_release_run
_expect_rc 1 "release dry-run 의 중복 manifest 실패 — 종료 코드 1"
_release_expect_advice "$PREV_SHA"

# ── 지은 뒤 거둔다 · 짓기 전에 그 볼륨의 여유를 본다 (2026-12-22 22:05 사고) ───────
# 그날 release 가 이미지 넷을 다 지은 직후 가상 디스크가 놓인 Windows 볼륨이 가득 차 WSL 이 통째로
# 끊겼고 운영이 47 분 섰다. 캐시 없는 빌드 한 번이 빌드 캐시에 2.76GB 를 쓰고 그 가운데 이미지가
# 참조하지 않는 2.33GB 가 남는데, 이 장비의 자동 정리는 가상 디스크 크기(1TB)에서 문턱이 나와 돈 적이
# 없다(쌓인 것 57.4GB). 두 거동을 **호출의 수와 차례**로 잰다 — 문면이 아니다.
_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
_release_run --apply
_expect_rc 0 "release apply 성공(거두기 포함) — 종료 코드 0"
_release_expect_prune_n 1 "release apply 성공 — 빌드 캐시를 **한 번** 거둔다"
release_b="$(_release_first_line '^docker compose .* build ')"
release_p="$(_release_first_line '^docker builder prune ')"
release_f="$(_release_first_line '^docker image inspect .* --format ')"
if [ -n "$release_b" ] && [ -n "$release_p" ] && [ -n "$release_f" ] \
   && [ "$release_b" -lt "$release_p" ] && [ "$release_p" -lt "$release_f" ]; then
  _ok "release apply 성공 — 거두기가 compose 빌드 **뒤** · manifest 의 image inspect --format **앞**이다(로그 줄 ${release_b} < ${release_p} < ${release_f})"
else
  _bad "release apply 성공 — 거두기의 자리가 틀렸다(compose 빌드 ${release_b:-없음} · 거두기 ${release_p:-없음} · manifest inspect ${release_f:-없음})"
fi
# **거두는 범위를 글자로 닫는다.** `--all` 은 이미지가 참조하는 층까지 거두고, `system`·`image`·`volume`
# prune 은 release 가 방금 만든 것과 운영 컨테이너의 볼륨에 닿는다 — 어느 것도 이 slice 의 처방이 아니다.
_release_expect_prune_verbatim "release apply 성공 — 거두기가 D-2 의 글자 그대로다(플래그가 붙거나 바뀌면 붉다)"
_expect_no_log '^docker (system|image|volume|network|container) prune' "release apply 성공 — 거두는 것이 빌드 캐시뿐이다(이미지·볼륨·시스템 정리를 부르지 않는다)"

_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
_release_run
_expect_rc 0 "release dry-run(거두기 계획 포함) — 종료 코드 0"
_release_expect_prune_n 0 "release dry-run — 계획만 찍고 거두지 않는다"
release_plan_b="$(awk '/^  \[계획\] BIDVECTOR_RELEASE_TAG=.* build --no-cache /{print NR; exit}' "$T/out")"
release_plan_p="$(awk '/^  \[계획\] docker builder prune --force$/{print NR; exit}' "$T/out")"
if [ -n "$release_plan_b" ] && [ -n "$release_plan_p" ] && [ "$release_plan_p" = "$((release_plan_b + 1))" ]; then
  _ok "release dry-run — 거두는 명령이 빌드 줄 **바로 뒤**에 축어로 선다(계획 줄 ${release_plan_b} → ${release_plan_p})"
else
  _bad "release dry-run — 계획에 'docker builder prune --force' 가 빌드 줄 바로 뒤로 서지 않았다(빌드 ${release_plan_b:-없음} · 거두기 ${release_plan_p:-없음})"
fi

_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
FAKE_RELEASE_HYGIENE_RC=1 _release_run --apply
_expect_rc 1 "release 게이트 실패(거두기 포함) — 종료 코드 1"
_release_expect_prune_n 2 "release 게이트 실패 — 빌드 직후 한 번 · 태그를 거둔 뒤 한 번"
_release_expect_prune_after_rm "release 게이트 실패"
_release_expect_prune_verbatim "release 게이트 실패 — 거두기 둘 다 D-2 의 글자 그대로다"

_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
FAKE_RELEASE_COMPOSE_BUILD_RC=7 _release_run --apply
_expect_rc 7 "release 빌드 실패 — compose 빌드의 종료 코드를 그대로 낸다"
_expect_text "실패\(exit 7\) — 이 실행이 붙인 release 태그 ${RELEASE_TAG} 를 거뒀다" "release 빌드 실패 — 태그를 거두는 기존 거동이 그대로다"
_release_expect_prune_n 1 "release 빌드 실패 — 쓴 것이 있으므로 한 번 거둔다"
_release_expect_prune_after_rm "release 빌드 실패"

# **bootJar 실패는 거두지 않는다**(cr L-3 · vr F-8 — 그 주장을 재는 run 이 없어 표시를 `./gradlew`
# 앞으로 옮기는 변이가 초록이었다). `:app:bootJar` 은 빌드 캐시에 쓰지 않는다.
_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
FAKE_RELEASE_GRADLEW_RC=1 _release_run --apply
_expect_rc 1 "release bootJar 실패 — gradlew 스텁의 종료 코드 1 을 그대로 낸다"
_release_expect_prune_n 0 "release bootJar 실패 — 빌드 캐시에 쓴 것이 없으므로 거두지 않는다"
_expect_no_log 'compose .* build ' "release bootJar 실패 — compose 빌드에 닿지 않았다(위 0 이 공허하지 않다)"

# ── 신호로 끊긴 실행도 거둔다 (vr F-1) ───────────────────────────────────────────
# 앞 판의 trap 술어는 종료 코드였는데, bash 가 **자기만** TERM 을 받으면 EXIT trap 의 `$?` 가 0 이다
# (실측: 그 자리에서 `TRAP rc=0` · 셸은 143 으로 끝난다). 그래서 끊긴 release 가 거두지 않았다 —
# 빌드 중 끊김 0 회 · 게이트 중 끊김 1 회. 지금 술어는 **표시**이므로 종료 코드와 무관하다.
#
# 신호는 가짜가 `/proc/$PPID/cmdline` 으로 **부모가 그 스크립트인지 확인한 뒤**에만 보낸다 — 아니면
# 하네스 자신을 죽인다. 긴 sleep 도 남는 프로세스도 없고(실측: 잔존 0) 값이 결정적이라 CI 에서도 같다.
# 종료 코드 자체는 이 slice 가 고치지 않기로 등재한 것(계약 갱신 절)이라 **0 이 아님만** 잰다.
_release_expect_signalled_rc() { # <이름>
  if [ "$RUN_RC" -ne 0 ]; then
    _ok "$1 — 끊긴 실행이 0 이 아닌 종료 코드로 끝났다(관측 ${RUN_RC} · 그 값 자체는 계약이 등재만 한 것이다)"
  else
    _bad "$1 — 끊긴 실행이 0 으로 끝났다(신호 run 이면 가짜가 보내지 못했거나 부모 확인이 어긋났다)"
  fi
}
_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
FAKE_RELEASE_SIGNAL_AT=build _release_run --apply
_release_expect_signalled_rc "release 빌드 중 끊김"
_expect_log '^signal TERM [0-9]+$' "release 빌드 중 끊김 — 가짜가 신호를 **실제로 보냈다**(부모 확인 탈출구로 빠지면 나머지 단언이 전부 같은 답을 낸다)"
_expect_text "이 실행이 붙인 release 태그 ${RELEASE_TAG} 를 거뒀다" "release 빌드 중 끊김 — 태그를 거둔다"
_release_expect_prune_n 1 "release 빌드 중 끊김 — 빌드를 시작했으므로 한 번 거둔다(종료 코드가 0 이어도)"
_release_expect_prune_after_rm "release 빌드 중 끊김"

_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
FAKE_RELEASE_SIGNAL_AT=gate _release_run --apply
_release_expect_signalled_rc "release 게이트 중 끊김"
_expect_log '^signal TERM [0-9]+$' "release 게이트 중 끊김 — 가짜가 신호를 **실제로 보냈다**"
_release_expect_prune_n 2 "release 게이트 중 끊김 — 빌드 직후 한 번 · 태그를 거둔 뒤 한 번"
_release_expect_prune_after_rm "release 게이트 중 끊김"
if [ ! -e "$RELEASE_STATE/releases/$RELEASE_TAG.manifest" ]; then
  _ok "release 게이트 중 끊김 — manifest 가 없다(태그만 남는 막다른 상태를 trap 이 거둔 그 갈래다)"
else
  _bad "release 게이트 중 끊김 — manifest 가 놓였다"
fi

_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
FAKE_RELEASE_PRUNE_RC=1 _release_run --apply
_expect_rc 0 "release 거두기 실패 — release 의 판정과 종료 코드를 바꾸지 않는다"
if command grep -qF 'prod-release: 빌드 캐시를 거두지 못했다' "$T/err"; then
  _ok "release 거두기 실패 — 경고가 stderr 로 간다"
else
  _bad "release 거두기 실패 — stderr 에 그 경고가 없다"
fi
_expect_text 'docker builder prune --force' "release 거두기 실패 — 손으로 칠 명령을 보인다"
if [ -r "$RELEASE_STATE/releases/$RELEASE_TAG.manifest" ]; then
  _ok "release 거두기 실패 — manifest 는 그대로 놓인다(거두기는 release 의 산출물이 아니다)"
else
  _bad "release 거두기 실패 — manifest 가 놓이지 않았다"
fi
_expect_no_log '^docker image rm ' "release 거두기 실패 — 그 실패가 태그를 거두게 하지 않는다"

# ── stderr 가 죽은 실행 (vr R1 · R2) ──────────────────────────────────────────────
# 이 네 run 의 `$T/err` 는 **비어 있다**(재지정이 `_run` 의 것을 덮는다) — 그래서 판정은 종료 코드 ·
# manifest · 실행 로그로만 한다.
#
# **거두기 함수의 실패 삼킴**(vr R1). `docker … || echo … >&2` 에서 `echo` 는 AND-OR 목록의 **마지막
# 명령**이라 errexit 의 면제 대상이 아니다 — 그것이 실패하면 함수 끝의 `return 0` 에 닿기 전에 셸이
# 끊긴다. 앞 판은 그래서 거두기 실패 + 죽은 stderr 가 **exit 1 · 태그 넷 거둠 · manifest 없음**이었다
# (D-2 의 「거두기의 실패는 release 의 판정을 바꾸지 않는다」 위반).
_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
FAKE_RELEASE_PRUNE_RC=1 _release_run_deadstderr full --apply
_expect_log '^full-probe-failed$' "release 거두기 실패 + 죽은 stderr — stderr 쓰기가 정말 거절된다(양성 대조 — 재지정이 조용히 성한 자리가 된 판과 가른다)"
_expect_rc 0 "release 거두기 실패 + 죽은 stderr — 경고 줄을 쓰지 못해도 release 의 판정을 바꾸지 않는다"
_release_expect_prune_n 1 "release 거두기 실패 + 죽은 stderr — 거두기를 한 번 불렀다(위 0 이 「부르지 않았다」가 아니다)"
_expect_no_log '^docker image rm ' "release 거두기 실패 + 죽은 stderr — 태그를 거두지 않는다(실패로 끝나지 않았다)"
if [ -r "$RELEASE_STATE/releases/$RELEASE_TAG.manifest" ]; then
  _ok "release 거두기 실패 + 죽은 stderr — manifest 가 놓인다"
else
  _bad "release 거두기 실패 + 죽은 stderr — manifest 가 놓이지 않았다"
fi

# **trap 은 자기 안의 쓰기 실패에 끊기지 않는다**(vr R2). 거두기 **앞**의 「태그를 거뒀다」 안내가
# 쓰기에 실패하면 앞 판의 trap 은 거기서 끝나 거두기가 돌지 않았다(빌드 중 0 · 게이트 중 1). 종료
# 코드도 갈린다 — 끊긴 trap 은 원래 코드 대신 1 을 낸다.
_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
FAKE_RELEASE_COMPOSE_BUILD_RC=7 _release_run_deadstderr full --apply
_expect_log '^full-probe-failed$' "release 빌드 실패 + 죽은 stderr — stderr 쓰기가 정말 거절된다"
_expect_rc 7 "release 빌드 실패 + 죽은 stderr — compose 빌드의 종료 코드를 그대로 낸다(trap 이 끊기면 1 이 된다)"
_release_expect_prune_n 1 "release 빌드 실패 + 죽은 stderr — 쓴 것이 있으므로 한 번 거둔다"
_release_expect_prune_after_rm "release 빌드 실패 + 죽은 stderr"

_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
FAKE_RELEASE_HYGIENE_RC=1 _release_run_deadstderr full --apply
_expect_log '^full-probe-failed$' "release 게이트 실패 + 죽은 stderr — stderr 쓰기가 정말 거절된다"
_expect_rc 1 "release 게이트 실패 + 죽은 stderr — 게이트의 종료 코드 1 을 그대로 낸다"
_release_expect_prune_n 2 "release 게이트 실패 + 죽은 stderr — 빌드 직후 한 번 · 태그를 거둔 뒤 한 번"
_release_expect_prune_after_rm "release 게이트 실패 + 죽은 stderr"

# **읽는 쪽이 없는 FIFO** — 위 둘과 달리 쓰기가 **신호**로 거절된다(SIGPIPE). trap 의 `trap '' PIPE`
# 만이 이 갈래를 끝까지 돌게 한다(`set +e` 는 EPIPE 를 돌려받은 뒤의 일이고, 신호는 그 앞에서 셸을
# 죽인다). 빌드 실패는 첫 stderr 쓰기가 trap 안이라 고친 뒤 **빌드의 종료 코드로** 끝나고(고치기 전에는
# 141 이었다 — 실측), 게이트 실패는 `_die` 의 안내가 trap **앞**이라 셸이 거기서 SIGPIPE 로 죽는다.
# **끊긴 실행의 종료 코드 값 자체는 등식으로 박지 않는다**(계약 갱신 3 — 계약이 등재만 한 값이다).
# 그 자리의 잠금은 거두기 수와 차례이고, 빌드 자리의 「빌드의 종료 코드」는 끊김이 아니라 **통과**의
# 단언이라 등식 그대로 둔다(PIPE 무시를 걷는 변이는 그 자리를 141 로 만들어 붉는다).
_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
FAKE_RELEASE_COMPOSE_BUILD_RC=7 _release_run_deadstderr epipe --apply
_expect_log '^epipe-disposition-default$' "release 빌드 실패 + FIFO — 아이가 SIGPIPE 를 **기본 처분**으로 받는다(띄우는 자리가 세운 것을 관측한다)"
_expect_log '^epipe-probe-failed$' "release 빌드 실패 + 읽는 쪽 없는 FIFO — stderr 쓰기가 정말 거절된다(양성 대조 — 보통 파일이 된 판과 가른다)"
_expect_rc 7 "release 빌드 실패 + SIGPIPE — compose 빌드의 종료 코드를 그대로 낸다(trap 이 신호로 끊기면 141 이다)"
_release_expect_prune_n 1 "release 빌드 실패 + SIGPIPE — trap 이 PIPE 를 무시하고 끝까지 돌아 한 번 거둔다"
_release_expect_prune_after_rm "release 빌드 실패 + SIGPIPE"

_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
FAKE_RELEASE_HYGIENE_RC=1 _release_run_deadstderr epipe --apply
_expect_log '^epipe-disposition-default$' "release 게이트 실패 + FIFO — 아이가 SIGPIPE 를 **기본 처분**으로 받는다(그 처분이 무시면 이 run 은 다른 뜻이 된다)"
_expect_log '^epipe-probe-failed$' "release 게이트 실패 + 읽는 쪽 없는 FIFO — stderr 쓰기가 정말 거절된다"
_release_expect_signalled_rc "release 게이트 실패 + SIGPIPE — trap **앞**의 안내에서 셸이 죽는다"
_release_expect_prune_n 2 "release 게이트 실패 + SIGPIPE — 빌드 직후 한 번 · 태그를 거둔 뒤 한 번(trap 은 끝까지 돈다)"

_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
FAKE_RELEASE_PRESENT_TAG=rel-release-src _release_run --apply --source-tag rel-release-src
_expect_rc 0 "release --source-tag apply — 종료 코드 0"
_expect_log "^docker tag bidvector/app:rel-release-src bidvector/app:${RELEASE_TAG}$" "release --source-tag apply — 원본 태그를 더한다(이 갈래가 실제로 돌았다 — 위아래 0 들이 공허하지 않다)"
_release_expect_prune_n 0 "release --source-tag apply — 짓지 않았으므로 거두지 않는다"
_expect_no_log '^df ' "release --source-tag apply — 디스크 여력을 보지 않는다(짓지 않는다)"

# **`--source-tag` 의 게이트 실패도 거두지 않는다**(vr R3 — 이 run 이 없어 trap 의 표시를
# `RELEASE_TAGGED` 로 바꾸는 변이가 초록이었다). 태그를 붙였으니 trap 이 그것을 거두지만, 빌드 캐시에
# 쓴 것은 없으므로 거두기는 0 이다. 두 표시가 **다른 집합**이라는 것을 재는 유일한 자리다.
_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
FAKE_RELEASE_PRESENT_TAG=rel-release-src FAKE_RELEASE_HYGIENE_RC=1 _release_run --apply --source-tag rel-release-src
_expect_rc 1 "release --source-tag 게이트 실패 — 종료 코드 1"
_expect_text "위생 게이트 실패: bidvector/app:${RELEASE_TAG}" "release --source-tag 게이트 실패 — 그 run 이 게이트에 **실제로 닿았다**(아래 0 이 공허하지 않다)"
_expect_log "^docker image rm bidvector/app:${RELEASE_TAG}\$" "release --source-tag 게이트 실패 — 붙인 태그는 거둔다(태그 표시는 1 이다)"
_release_expect_prune_n 0 "release --source-tag 게이트 실패 — 빌드 캐시에 쓴 것이 없으므로 거두지 않는다(빌드 표시는 0 이다)"

# ── 짓기 전의 여력 가드 — 경계를 **글자로** 든다 ─────────────────────────────────
_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
FAKE_DF_AVAIL=12288 _release_run --apply
_expect_rc 0 "release 디스크 가드 — 여유 12288MB 는 통과한다(경계의 위쪽)"
_expect_text 'Windows 볼륨 /mnt/fixc · 여유 12288MB · 문턱 12288MB' "release 디스크 가드 — 통과도 볼륨 · 여유 · 문턱을 한 줄로 찍는다"
_expect_text 'Windows 볼륨 /mnt/fixd · 여유 12288MB · 문턱 12288MB' "release 디스크 가드 — 붙어 있는 볼륨 **각각**을 찍는다"

_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
FAKE_DF_AVAIL=12287 _release_run --apply
_expect_rc 1 "release 디스크 가드 — 여유 12287MB 는 거절한다(경계의 아래쪽)"
_expect_text '여유가 12287MB 로 문턱 12288MB 아래다' "release 디스크 가드 — 거절 사유가 잰 값과 문턱을 든다"
# **거절은 아무것도 바꾸기 전**이다 — 네 축으로 잰다.
_expect_no_log 'compose .* build ' "release 디스크 가드 — 거절한 run 은 compose 빌드를 부르지 않는다"
_expect_no_log '^docker tag ' "release 디스크 가드 — 거절한 run 은 태그를 붙이지 않는다"
_release_expect_prune_n 0 "release 디스크 가드 — 거절한 run 은 거둘 것이 없다"
if [ ! -e "$RELEASE_STATE/releases/$RELEASE_TAG.manifest" ]; then
  _ok "release 디스크 가드 — 거절한 run 은 manifest 를 놓지 않는다"
else
  _bad "release 디스크 가드 — 거절한 run 이 manifest 를 놓았다"
fi
_expect_no_text '거뒀다' "release 디스크 가드 — 거절한 run 은 거둘 태그가 없다(태그 앞에서 섰다)"

_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
FAKE_DF_AVAIL=12287 _release_run
_expect_rc 1 "release 디스크 가드 — dry-run 도 같은 판정을 낸다(계획을 찍고 넘어가지 않는다)"
_expect_no_text 'dry-run OK' "release 디스크 가드 — 거절한 dry-run 은 OK 를 찍지 않는다"

_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
FAKE_DF_LOW_TARGETS=/mnt/fixd FAKE_DF_LOW=1 _release_run --apply
_expect_rc 1 "release 디스크 가드 — 붙어 있는 볼륨 둘 가운데 하나만 낮아도 멈춘다"
_expect_text '/mnt/fixd 의 여유가 1MB' "release 디스크 가드 — 멈춘 사유가 **그 볼륨**을 이름으로 든다"
_expect_no_text '/mnt/fixc 의 여유가' "release 디스크 가드 — 성한 볼륨을 사유로 들지 않는다"

# **공백 든 볼륨 이름**(vr F-6). 실제 `df -Pm` 은 source 이름의 공백을 그대로 찍어 열을 민다 — 여유를
# 앞에서 넷째 칸으로 읽으면 Used(여기서는 964535)를 여유로 읽어 문턱을 넘긴다. 낮은 여유가 **거절**되는
# 것으로 잰다(통과를 재면 그 변이가 같은 답을 낸다).
_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
FAKE_DF_SOURCE='my share' FAKE_DF_AVAIL=100 _release_run --apply
_expect_rc 1 "release 디스크 가드 — 볼륨 이름에 공백이 있어도 여유를 바르게 읽어 거절한다"
_expect_text '여유가 100MB 로 문턱 12288MB 아래다' "release 디스크 가드 — 그 거절이 **여유** 칸의 값을 든다(Used 를 읽는 판은 통과한다)"
_expect_no_log 'compose .* build ' "release 디스크 가드 — 그 거절도 빌드 앞에서 끝난다"

_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
FAKE_DF_AVAIL=- _release_run --apply
_expect_rc 2 "release 디스크 가드 — 여유를 수로 읽지 못하면 판정 불가(2)다"
_expect_no_log 'compose .* build ' "release 디스크 가드 — 그 판정 불가도 빌드 앞에서 끝난다"

# **`df` 가 비영으로 끝나는 갈래**(vr F-9 — 이것이 없어 `|| true` 를 걷는 변이가 초록이었다).
_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
FAKE_DF_RC=1 _release_run --apply
_expect_rc 2 "release 디스크 가드 — df 가 비영으로 끝나면 판정 불가(2)다"
_expect_log '^df /mnt/fixc$' "release 디스크 가드 — 그 갈래도 df 를 실제로 불렀다(위 2 가 다른 사유가 아니다)"
_expect_no_log 'compose .* build ' "release 디스크 가드 — 그 판정 불가도 빌드 앞에서 끝난다"

_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
BIDVECTOR_MOUNTINFO="$RELEASE_MI_MISSING" _release_run --apply
_expect_rc 2 "release 디스크 가드 — 마운트 정보를 읽지 못하면 판정 불가(2)다"
_expect_text '마운트 정보를 읽지 못했다' "release 디스크 가드 — 그 사유를 읽는 파일과 함께 말한다"
_expect_no_log '^df ' "release 디스크 가드 — 읽지 못한 마운트 정보로는 df 를 부르지 않는다"

# **읽은 줄 0 은 「그런 마운트가 없다」가 아니다**(vr F-5 · cr M-1). `-r` 은 빈 파일도 디렉터리도
# 지나므로, 읽은 줄을 세지 않으면 둘 다 「마운트 0 — 건너뛴다」가 되어 가드가 말없이 꺼진다.
_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
BIDVECTOR_MOUNTINFO="$RELEASE_MI_EMPTY" _release_run --apply
_expect_rc 2 "release 디스크 가드 — 빈 mountinfo 는 판정 불가(2)다(「마운트 0」으로 건너뛰지 않는다)"
_expect_no_text 'Windows 볼륨 마운트 0' "release 디스크 가드 — 빈 파일을 「그런 마운트가 없다」로 읽지 않는다"
_expect_no_log 'compose .* build ' "release 디스크 가드 — 그 판정 불가도 빌드 앞에서 끝난다"

_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
BIDVECTOR_MOUNTINFO="$RELEASE_MI_DIR" _release_run --apply
_expect_rc 2 "release 디스크 가드 — mountinfo 자리가 디렉터리면 판정 불가(2)다"
_expect_no_text 'Windows 볼륨 마운트 0' "release 디스크 가드 — 디렉터리를 「그런 마운트가 없다」로 읽지 않는다"
_expect_no_log 'compose .* build ' "release 디스크 가드 — 그 판정 불가도 빌드 앞에서 끝난다"

# **파서 표본 셋**(vr F-9). 선택 필드를 든 드라이브 줄은 **센다** · `aname=drvfs2` 와 9p 가 아닌 줄은
# 세지 않는다. 판정은 df 를 **어느 경로에 불렀는가**로 — 문면이 아니다.
_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
BIDVECTOR_MOUNTINFO="$RELEASE_MI_SAMPLES" _release_run --apply
_expect_rc 0 "release 디스크 가드 — 표본 fixture 의 드라이브 하나로 통과한다"
_expect_log '^df /mnt/fixopt$' "release 디스크 가드 — 선택 필드(shared:N · master:N)를 든 드라이브 줄을 **센다**(구분자 자리를 고정하는 판은 떨군다)"
_expect_no_log '^df /mnt/fixsub$' "release 디스크 가드 — aname=drvfs2 는 세지 않는다(토큰 등식이지 부분 문자열이 아니다)"
_expect_no_log '^df /mnt/fixext$' "release 디스크 가드 — fstype 이 9p 가 아니면 그 옵션을 들어도 세지 않는다"

_release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
BIDVECTOR_MOUNTINFO="$RELEASE_MI_NONE" _release_run --apply
_expect_rc 0 "release 디스크 가드 — 드라이브 마운트가 0 이면 멈추지 않는다"
_expect_text 'Windows 볼륨 마운트 0' "release 디스크 가드 — 9p 라도 aname=drivers 는 드라이브로 세지 않는다(그 줄만 남은 fixture 가 0 을 내고 한 줄로 말한다)"
_expect_no_log '^df ' "release 디스크 가드 — 그 갈래는 df 를 부르지 않는다"
_expect_log 'compose .* build --no-cache ' "release 디스크 가드 — 그 갈래는 빌드까지 간다(건너뜀이 멈춤이 아니다)"

# ── 가드가 들여온 도구가 **아예 없는** 갈래 (vr R4) ───────────────────────────────
# 도구 전수에서 `awk`·`df` 를 빼는 변이가 초록이었다. 그 축을 재려면 PATH 에서 그 하나만 빼야 한다 —
# 스냅숏추출 절의 「`jq` 가 아예 없는 갈래」와 같은 틀이다. 가짜 `df` 가 `$T/release-bin` 에 살므로
# 가짜 `docker`·`git`·`df` 도 **이 자리에서 골라** 링크한다(앞에 `release-bin` 을 두면 `df` 가 돌아온다).
# 목록은 「도구 전수까지 가는 길」이 쓰는 바이너리다(`prod-env.sh` 의 source 와 인자 파싱 — `readlink`
# 도 그 source 시점 최상위에서 돈다, cr N-2). 그 길이 하나를 더 쓰게 되면 이 단언이 **다른** 사유로
# 붉는다 — 문면까지 재므로 거짓 초록은 아니다.
_release_mk_toolpath() { # <뺄 도구> → 그 도구만 없는 PATH 디렉터리
  local skip="$1" d="$T/release-tools-no-$1" t p
  install -d -m 0755 "$d" || _die "도구 PATH fixture 를 만들지 못했다: ${d} — 판정 불가" 2
  for t in docker git df; do [ "$t" = "$skip" ] || ln -sf "$T/release-bin/$t" "$d/$t"; done
  for t in bash sh env dirname basename cat sed awk tr sort comm head tail cut wc printf grep jq date readlink; do
    [ "$t" = "$skip" ] || { p="$(command -v "$t" 2>/dev/null)" || continue; ln -sf "$p" "$d/$t"; }
  done
  printf '%s\n' "$d"
}
for _rel_missing in awk df; do
  _release_fixture "$RELEASE_CURRENT" "$PREV_SHA"
  PATH="$(_release_mk_toolpath "$_rel_missing")" BIDVECTOR_MOUNTINFO="$RELEASE_MI_TWO" \
    _run "$RELEASE_SH" "${RELEASE_ARGS[@]}" --apply
  _expect_rc 2 "release 도구 전수 — ${_rel_missing} 가 PATH 에 없으면 판정 불가(2)다"
  _expect_text "^prod-release: ${_rel_missing} 가 필요하다\$" "release 도구 전수 — 그 문면이 **없는 도구의 이름**을 든다(목록에서 빠지면 뒤의 가드가 다른 문면으로 닫는다)"
  _expect_no_log 'compose .* build ' "release 도구 전수 — ${_rel_missing} 가 없으면 빌드 앞에서 끝난다"
done
unset _rel_missing

# **이 절의 df 호출 대상이 fixture 볼륨뿐인가** — 하나라도 실제 마운트가 들어오면 이 장비의 여유가
# 판정에 들어와 위 단언들이 **다른 사유로** 참·거짓이 된다.
release_df_targets="$(LC_ALL=C sort -u "$RELEASE_DF_LOG" | tr '\n' ' ')"
if [ "$release_df_targets" = "/mnt/fixc /mnt/fixd /mnt/fixopt " ]; then
  _ok "release — 이 절의 df 호출 대상이 fixture 볼륨 셋뿐이다(이 장비의 실제 볼륨은 판정에 들어오지 않았다)"
else
  _bad "release — df 호출 대상 집합이 {${release_df_targets}} 다(fixture 셋이어야) — 실제 마운트가 판정에 들어왔다"
fi
# **가짜 df 가 거절한 호출이 있었는가.** 0 이어야 한다 — 하나라도 있으면 스크립트가 `-Pm -- <마운트>`
# 가 아닌 꼴로 부른 것이고, 그 run 의 판정은 여유가 아니라 argv 때문에 갈린 것이다. 위 집합 등식이
# 이 계수의 **양성 대조**다(거절만 했다면 집합이 비었을 것이다).
release_df_rejected="$(command grep -c '' "$RELEASE_DF_REJECT_LOG" || true)"
if [ "$release_df_rejected" = 0 ]; then
  _ok "release — 가짜 df 가 거절한 호출이 0 이다(스크립트가 단위 플래그를 바꾸면 여기서 선다)"
else
  _bad "release — 가짜 df 가 ${release_df_rejected} 번 argv 를 거절했다: $(head -n1 "$RELEASE_DF_REJECT_LOG")"
fi

# **가짜 git 의 기대 루트는 그 트리다** — 래퍼가 `git -C "$BIDVECTOR_PROD_REPO_ROOT"` 를 부르고 그
# 값이 가짜 트리이므로, 기대 루트를 맞추지 않으면 그 호출이 exit 98 로 끝나 단언이 **다른 사유로**
# 참이 된다(「거꾸로 단언 둘」의 설계 그대로다).
export SHIM_GIT_EXPECT_C="$T/bk-tree"
if [ -n "$(command ls -A "$GUARD_LOCK_DIR" 2>/dev/null)" ]; then
  _bad "가드 전용 잠금 자리가 처음부터 비어 있지 않다 — 앞 run 의 잔존이다"
else
  _ok "가드의 잠금은 **자기 임시 자리**로 간다(${GUARD_LOCK_DIR}) — 이 host 의 공유 /run/lock 자리의 고정 이름을 잡지 않는다(vr r2 M-3)"
fi
BK_ARCHIVE="$T/state/backups"
install -d -m 0755 "$BK_ARCHIVE" || _die "보관 fixture 를 만들지 못했다 — 판정 불가" 2
BK_INDEX="$BK_ARCHIVE/index"
BK_PRE_A="20261130T101744-pre-${PREV}"
BK_PRE_B="20261201T165058-pre-${REL}"
# 한 벌의 모양 — `db-backup.sh` 의 산출물 셋과 **행 수를 담은 manifest**. 행 수·표 수는 인자다
# (「직전 정기 벌 대비 감소」 단언이 그 둘을 움직인다).
_bk_bundle() { # <이름> <행 수> <표 수(1|2)>
  local d="$BK_ARCHIVE/$1" rows="$2" n="$3" body="" sep="" t
  install -d -m 0755 "$d" || _die "벌 fixture 를 만들지 못했다: $1 — 판정 불가" 2
  : > "$d/roles.sql"
  printf 'PGDMP-fake-custom-archive\n' > "$d/db.dump"
  for t in account notice; do
    [ "$n" = 2 ] || [ "$t" = account ] || continue
    body="${body}${sep}\"${t}\":{\"rows\":\"${rows}\",\"contentDigest\":\"x-${t}\"}"
    sep=","
  done
  printf '{"schema":"bidvector-db-backup/1","measurements":{"tables":{%s}}}\n' "$body" > "$d/manifest.json"
}
# 보관 디렉터리를 **처음 상태**로 되돌린다 — 벌마다 다른 집합이 필요하므로 매 단언 앞에서 부른다.
_bk_reset() { # <추가 인자 없음> — 반입 백업 둘과 index 둘만 남는다
  rm -rf "${BK_ARCHIVE:?}"
  install -d -m 0755 "$BK_ARCHIVE" || _die "보관 fixture 를 되돌리지 못했다 — 판정 불가" 2
  _bk_bundle "$BK_PRE_A" 1000 2
  _bk_bundle "$BK_PRE_B" 1000 2
  { printf '%s %s\n' "$PREV" "$BK_ARCHIVE/$BK_PRE_A"
    printf '%s %s\n' "$REL" "$BK_ARCHIVE/$BK_PRE_B"; } > "$BK_INDEX"
}
# `-A` 다 — staging 자리의 이름이 `.` 로 시작하므로 `ls -1` 로는 **보이지 않는다**(그 자리가 지워졌는지
# 묻는 단언이 그래서 공허해진다 — 실측).
_bk_names() { ls -1A "$BK_ARCHIVE" 2>/dev/null | LC_ALL=C sort | tr '\n' ' '; }
# **계수는 NUL 열거 + 개행 거절이다.** `ls -1A | grep -c` 는 개행 든 이름을 **두 줄로 쪼개** 세므로
# (실측: 정기 벌 셋 + 개행 이름 하나에서 5) 「후보를 부풀리지 않는다」 단언이 가드 쪽 결함으로 붉었다.
# 이 계수는 래퍼의 함수를 부르지 않는 **독립 구현**이고, 둘이 같은 답을 내는지는 아래 등식 **둘**이
# 잰다 — staging 자리 수와 **정기 벌 수**(code-review r2 M-4: 앞 판은 이 주석이 등식 둘을 말하는데
# 정기 벌 쪽이 **없었다**. 래퍼의 `_bk_sched_count` 가 0 을 내도 가드는 조용했다).
_BK_GUARD_NL='
'
_bk_count_re() { # <정규식>
  local re="$1" b n=0
  while IFS= read -r -d '' b; do
    # **리터럴 개행을 변수로 든다.** `$(printf '\n')` 은 명령 치환이 끝 개행을 걷어 **빈 문자열**이고,
    # `*""*` 는 **모든 이름에 맞아** 계수가 늘 0 이었다(실측 — 이 라운드에서 잡았다).
    case "$b" in *"$_BK_GUARD_NL"*) continue ;; esac
    if [[ "$b" =~ $re ]]; then n=$(( n + 1 )); fi
  done < <(find "$BK_ARCHIVE" -mindepth 1 -maxdepth 1 -printf '%f\0' 2>/dev/null || true)
  printf '%s' "$n"
}
_bk_sched_n() { _bk_count_re '^[0-9]{8}T[0-9]{6}-scheduled$'; }
_bk_reset
BK_BASE=(--env-file "$T/env/prod.env" --state-dir "$T/state" --project "$PROJ" --backup-dir "$BK_ARCHIVE")
BK_VALS=(--keep 3 --min-free-mb 1 --max-row-drop-pct 5)
BK_ARGS=("${BK_BASE[@]}" "${BK_VALS[@]}")
# 전제를 다 지난 성공 호출의 환경 — postgres 가 **도는 중**이고 컨테이너 안 도구가 답한다.
# `SHIM_INSPECT_IMAGE` — 읽기 점검이 **버릴 컨테이너**에서 돌게 한다(운영 postgres 컨테이너의
# `.Config.Image`). 비우면 운영 컨테이너로 퇴화하는 갈래이고, 그 갈래도 아래에서 따로 잰다.
_bk_live() { SHIM_COMPOSE_PS_ID=pgfake SHIM_PG_RUNNING=true SHIM_PG_OK=1 \
             SHIM_INSPECT_IMAGE="${BK_LIVE_IMAGE-postgres:16.4@sha256:feedface}" "$@"; }
_bk_staging_n() { _bk_count_re '^\.[0-9]{8}T[0-9]{6}-scheduled\.partial$'; }

# ── 인자 — 기본값을 지어내지 않는다(전부 3 · 덤프 앞에서 끝난다) ────────────────
# `docker exec` 가 **0 회**인 것이 「뜨지 않았다」의 실행 층 진술이다(`db-backup.sh` 의 모든 DB 접촉이
# 그 호출이다). 문면이 아니라 가짜의 로그로 센다.
_bk_reject() { # <이름> <인자…>
  local name="$1"; shift
  _run "$BK_SH" "$@"
  _expect_rc 3 "백업 — ${name}: 거절한다"
  _expect_no_log 'docker exec' "백업 — ${name}: 그 거절이 덤프 앞에서 끝난다"
}
# **값의 꼴 거절은 전제를 다 지난 환경에서 잰다**(변이 M14 가 그 구멍을 드러냈다). 전제가 어긋난
# 환경에서 재면 「postgres 컨테이너를 찾지 못했다」가 **같은 3** 을 내므로, 값 검사를 걷는 변이가
# 초록이다(실측: `--keep` 의 정규식을 `^[0-9]{1,3}$` 로 넓힌 변이가 BAD 0 이었다). 그래서
# ⓐ `_bk_live` 로 돌려 **남는 거절 축이 값 하나**가 되게 하고 ⓑ 문면을 그 값에 못박는다.
_bk_reject_val() { # <이름> <문면 정규식> <인자…>
  local name="$1" re="$2"; shift 2
  _bk_live _run "$BK_SH" "$@"
  _expect_rc 3 "백업 — ${name}: 거절한다(전제를 다 지난 환경 — 남는 축이 값 하나다)"
  _expect_text "$re" "백업 — ${name}: 그 거절이 **그 값**의 것이다(공허한 3 을 가른다)"
  _expect_no_log 'docker exec' "백업 — ${name}: 그 거절이 덤프 앞에서 끝난다"
}
_bk_reject_val '--keep 없음' '사용법' "${BK_BASE[@]}" --min-free-mb 1 --max-row-drop-pct 5
_bk_reject_val '--keep 0(전부 지우는 값)' '\-\-keep 은 1 이상' "${BK_BASE[@]}" --keep 0 --min-free-mb 1 --max-row-drop-pct 5
_bk_reject_val '--keep 03(앞 0)' '\-\-keep 은 1 이상' "${BK_BASE[@]}" --keep 03 --min-free-mb 1 --max-row-drop-pct 5
_bk_reject_val '--keep 정수 아님' '\-\-keep 은 1 이상' "${BK_BASE[@]}" --keep 3x --min-free-mb 1 --max-row-drop-pct 5
_bk_reject_val '--keep 1000(상한 밖)' '\-\-keep 은 1 이상' "${BK_BASE[@]}" --keep 1000 --min-free-mb 1 --max-row-drop-pct 5
_bk_reject_val '--min-free-mb 없음' '사용법' "${BK_BASE[@]}" --keep 3 --max-row-drop-pct 5
_bk_reject_val '--min-free-mb 0' '\-\-min-free-mb 는 1 이상' "${BK_BASE[@]}" --keep 3 --min-free-mb 0 --max-row-drop-pct 5
_bk_reject_val '--min-free-mb 정수 아님' '\-\-min-free-mb 는 1 이상' "${BK_BASE[@]}" --keep 3 --min-free-mb 10m --max-row-drop-pct 5
_bk_reject_val '--max-row-drop-pct 없음' '사용법' "${BK_BASE[@]}" --keep 3 --min-free-mb 1
_bk_reject_val '--max-row-drop-pct 101' '\-\-max-row-drop-pct 는 0 이상' "${BK_BASE[@]}" --keep 3 --min-free-mb 1 --max-row-drop-pct 101
_bk_reject_val '--max-row-drop-pct 음수' '\-\-max-row-drop-pct 는 0 이상' "${BK_BASE[@]}" --keep 3 --min-free-mb 1 --max-row-drop-pct -1
_bk_reject_val '--env-file 없음' '사용법' --state-dir "$T/state" --project "$PROJ" --backup-dir "$BK_ARCHIVE" "${BK_VALS[@]}"
_bk_reject_val '--state-dir 없음' '사용법' --env-file "$T/env/prod.env" --project "$PROJ" --backup-dir "$BK_ARCHIVE" "${BK_VALS[@]}"
_bk_reject_val '--backup-dir 없음' '사용법' --env-file "$T/env/prod.env" --state-dir "$T/state" --project "$PROJ" "${BK_VALS[@]}"
# **양성 대조** — 같은 환경에서 **성한 값**은 통과한다. 이것이 없으면 위 열 넷은 「무엇을 줘도 3」과
# 구별되지 않는다.
_bk_reset
_bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 0 "백업 — 값 축의 **양성 대조**: 같은 환경에서 성한 값 셋은 통과한다(위 거절들이 '무엇을 줘도 3' 이 아니다)"
_run "$BK_SH" --keep
_expect_rc 3 "백업 — 값 없는 플래그는 전제 실패(3)다"
_expect_text '값이 없다' "백업 — 그 거절이 문면을 남긴다"
_run "$BK_SH" --what-is-this 1
_expect_rc 3 "백업 — 알 수 없는 인자는 전제 실패(3)다"

# ── `--backup-dir` — 가장 센 표면(백업을 쓸 자리이자 **정리가 지울 자리**) ──────
_bk_dir_reject() { # <이름> <문면 정규식> <경로>
  _bk_reject_val "보관 디렉터리 ${1}" "$2" "${BK_BASE[@]:0:6}" --backup-dir "$3" "${BK_VALS[@]}"
}
_bk_dir_reject '상대 경로' '절대 경로다' backups
_bk_dir_reject '없는 경로' '만들지 않는다' "$T/no-such-archive"
_bk_dir_reject '파일' '만들지 않는다' "$T/env/prod.env"
ln -sfn "$BK_ARCHIVE" "$T/archive-link"
_bk_dir_reject '심링크' '심링크가 있다' "$T/archive-link"
# **꼴 셋 전부**(verifier r1 M-2). 끝 슬래시 하나로 `[ ! -L ]` 이 뚫렸던 자리이고, `/./` 와 **부모
# 성분** 링크도 같은 구멍이었다. 지금 술어는 「문법 정규형 == 실경로」라 셋이 한 자리에서 닫힌다.
_bk_dir_reject '심링크 + 끝 슬래시' '심링크가 있다' "$T/archive-link/"
_bk_dir_reject '심링크 + /./' '심링크가 있다' "$T/archive-link/./"
install -d -m 0755 "$T/plinkstate/backups" || _die "부모 링크 fixture 를 만들지 못했다 — 판정 불가" 2
printf 'rel-x %s\n' "$T/plinkstate/backups/x" > "$T/plinkstate/backups/index"
ln -sfn "$T/plinkstate" "$T/plinkstate-link"
_bk_dir_reject '부모 성분이 심링크' '심링크가 있다' "$T/plinkstate-link/backups"
# **빈 `index` 는 받지 않는다**(verifier r1 L-3 P12 — 빈 index 하나를 둔 아무 디렉터리에서 그곳의
# 정기 이름 벌을 지웠다).
install -d -m 0755 "$T/archive-emptyidx" || _die "빈 index fixture 를 만들지 못했다 — 판정 불가" 2
: > "$T/archive-emptyidx/index"
_bk_dir_reject 'index 가 비어 있다' 'index 가 비어 있다' "$T/archive-emptyidx"
# **`--backup-dir` 와 `--state-dir` 가 서로를 안다**(cr r1 L-8). 어긋나면 index 대조 ⑤ 가 그 자리에서
# 공허해진다. 이 fixture 는 그 앞의 모든 경화(절대 경로·심링크·소유자·모드·비지 않은 index)를 지난다 —
# 그래서 이 단언이 **그 등식 하나**를 잰다.
install -d -m 0755 "$T/otherstate/backups" || _die "state 어긋남 fixture 를 만들지 못했다 — 판정 불가" 2
printf 'rel-y %s\n' "$T/otherstate/backups/y" > "$T/otherstate/backups/index"
_bk_dir_reject '--state-dir 의 backups 가 아니다' 'backups 자리가 아니다' "$T/otherstate/backups"
install -d -m 0775 "$T/archive-gw" || _die "group 쓰기 fixture 를 만들지 못했다 — 판정 불가" 2
: > "$T/archive-gw/index"
_bk_dir_reject 'group 쓰기가 열림' '쓰기가 열려 있다' "$T/archive-gw"
install -d -m 0757 "$T/archive-ow" || _die "other 쓰기 fixture 를 만들지 못했다 — 판정 불가" 2
: > "$T/archive-ow/index"
_bk_dir_reject 'other 쓰기가 열림' '쓰기가 열려 있다' "$T/archive-ow"
install -d -m 0755 "$T/archive-noindex" || _die "index 부재 fixture 를 만들지 못했다 — 판정 불가" 2
_bk_dir_reject 'index 가 없다(정리가 반입 백업을 가릴 수 없다)' 'index 파일이 없다' "$T/archive-noindex"
install -d -m 0755 "$T/archive-idxdir" || _die "index 디렉터리 fixture 를 만들지 못했다 — 판정 불가" 2
install -d -m 0755 "$T/archive-idxdir/index" || _die "index 디렉터리 fixture 를 만들지 못했다 — 판정 불가" 2
_bk_dir_reject 'index 가 파일이 아니다' 'index 파일이 없다' "$T/archive-idxdir"

# ── 전제 — 기존 다섯 래퍼와 **같은 것** ────────────────────────────────────────
export SHIM_CONFIG_FILE="$T/cfg.json" SHIM_GIT_HEAD="$REL_SHA" SHIM_GIT_DIRTY=""
SHIM_GIT_HEAD="$OTHER_SHA" _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 3 "백업 — 다른 커밋의 트리에서는 뜨지 않는다(compose 배선이 그 트리에서 읽힌다)"
_expect_no_log 'docker exec' "백업 — 그 거절이 덤프 앞에서 끝난다(트리 축)"
SHIM_GIT_DIRTY=' M tools/prod-backup.sh' _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 3 "백업 — 반입 트리가 더티면 뜨지 않는다"
SHIM_CONFIG_FILE="$T/cfg-othername.json" _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 3 "백업 — 해석된 프로젝트 이름이 잠금을 잡은 이름과 다르면 뜨지 않는다"
_expect_no_log 'docker exec' "백업 — 그 거절이 덤프 앞에서 끝난다(프로젝트 이름 축)"
printf 'rel-나쁜 태그\n' > "$T/state/current"
_bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 3 "백업 — 반입 기록이 release 태그 모양이 아니면 뜨지 않는다"
printf '%s\n' "$REL" > "$T/state/current"
printf '%s\n' "$PREV" > "$T/state/pending"
_bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 3 "백업 — 끝나지 않은 반입이 있으면 뜨지 않는다(그 반입이 직전에 자기 백업을 떴다)"
rm -f "$T/state/pending"
mv "$T/state/releases/${REL}.manifest" "$T/state/releases/${REL}.manifest.hidden"
_bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 3 "백업 — release manifest 가 없으면 뜨지 않는다(트리 등식을 세울 수 없다)"
mv "$T/state/releases/${REL}.manifest.hidden" "$T/state/releases/${REL}.manifest"
SHIM_COMPOSE_PS_ID="" SHIM_PG_RUNNING=true SHIM_PG_OK=1 _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 3 "백업 — 운영 postgres 컨테이너를 찾지 못하면 뜨지 않는다"
_expect_no_log 'docker exec' "백업 — 그 거절이 덤프 앞에서 끝난다(컨테이너 축)"
# 잠금 — 미룸(4) ↔ 전제 실패(3). 가르는 값은 문면이 아니라 `_PROD_LOCK_BUSY` 다.
SHIM_FLOCK_RC="$_PROD_LOCK_BUSY_CODE" _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 4 "백업 — 잠금 경합은 미룸(4)이다(기존 다섯 래퍼와 같은 값)"
_expect_no_log 'docker exec' "백업 — 미룬 run 은 덤프를 뜨지 않는다"
SHIM_FLOCK_RC=1 _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 3 "백업 — 잠금 **자리**가 어긋난 것은 전제 실패(3)다(경보가 운다)"
SHIM_FLOCK_RC=""
# 여유 공간 하한 — **뜨기 전에** 선다. 덤프가 0 바이트도 쓰이지 않는다.
_bk_live _run "$BK_SH" "${BK_BASE[@]}" --keep 3 --min-free-mb 99999999 --max-row-drop-pct 5
_expect_rc 3 "백업 — 여유 공간이 하한에 못 미치면 뜨지 않는다(디스크를 채워 운영 DB 를 멈추는 백업은 백업이 아니다)"
_expect_no_log 'docker exec' "백업 — 그 거절이 덤프 **앞**에서 끝난다(여유 공간 축)"

# ── 과잉을 넣지 않았다는 증인 — app 스택 축의 전제 셋은 **없다** ────────────────
# 설계 검토 (3) 의 세 행이다. 그 전제가 어긋날 때마다 **백업이 없는 날**이 되는데, 셋 다 postgres
# 덤프에 닿지 않는다. 누가 그 가드를 더하면 아래 셋이 붉어지고 설계 문서와 함께 고치게 된다(래칫).
_bk_reset
SHIM_IMAGE_IDS_OK=0 _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 0 "백업 — app 이미지 넷의 ID 가 manifest 와 달라도 뜬다(postgres 는 그 집합에 없다)"
_bk_reset
SHIM_PS_FILE="$T/ps-residue" _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 0 "백업 — 지난 run 의 일회 컨테이너가 남아 있어도 뜬다(이 래퍼는 일회 컨테이너를 만들지 않는다)"
export SHIM_PS_FILE="$T/ps-clean"
_bk_reset
JAVA_TOOL_OPTIONS='-Djdk.httpclient.HttpClient.log=all' _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 0 "백업 — JVM 로그 속성이 지정돼 있어도 뜬다(JVM 을 띄우지 않고 바깥 호출이 0 이다)"

# ── 종료 코드 — `db-backup.sh` 의 셋과 이 래퍼의 둘이 겹치지 않게 옮겼다 ────────
_bk_reset
SHIM_COMPOSE_PS_ID=pgfake SHIM_PG_RUNNING="" _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 7 "백업 — db-backup 의 대상 오류(3)를 **7** 로 낸다(래퍼의 전제 실패 3 과 겹치지 않는다)"
_expect_text 'db-backup' "백업 — 그 문면이 어느 스크립트의 코드였는지 말한다"
_bk_reset
SHIM_COMPOSE_PS_ID=pgfake SHIM_PG_RUNNING=true SHIM_PG_OK="" _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 5 "백업 — db-backup 의 측정·덤프 실패(1)를 **5** 로 낸다"
_expect_log 'docker exec' "백업 — 그 갈래는 덤프를 **시도했다**(계수가 공허하지 않다)"
# **코드 등식**(선례: 러너 다섯 ↔ 래퍼 case). `db-backup.sh` 가 낼 수 있는 값 집합과 래퍼 `case` 가
# 이름으로 받는 집합이 같고, 래퍼가 **번역해 내는** 값은 그 집합과 교집합이 0 이어야 한다. 더해지면
# 둘 중 하나가 깨진다 — 열거를 손으로 맞추는 대신 양쪽을 **추출**해 견준다.
bk_src=tools/prod-backup.sh
# **추출이 읽을 것이 없으면 판정 불가로 선다** — `$( )` 안의 실패는 `set -e` 아래에서 게이트를 요약 줄도
# 없이 죽인다(이 저장소가 거듭 밟은 「초록인데 조용하다」의 반대쪽 꼴: 붉지도 않고 침묵한다).
for _e in "$bk_src" tools/db-backup.sh; do
  [ -r "$_e" ] || _die "종료 코드 등식의 원천을 읽지 못했다: ${_e} — 판정 불가" 2
done
unset _e
dbb_codes="$(sed -n 's/.*_die "[^"]*" \([0-9]\+\).*/\1/p' tools/db-backup.sh | LC_ALL=C sort -u | tr '\n' ' ' || true)"
bk_case="$(sed -n '/^_bk_translate()/,/^}/p' "$bk_src" \
  | sed -n 's/^[[:space:]]*\([0-9]\+\))[[:space:]].*/\1/p' | LC_ALL=C sort -u | tr '\n' ' ' || true)"
bk_out="$(sed -n '/^_bk_translate()/,/^}/p' "$bk_src" \
  | sed -n 's/.*_die "[^"]*" \([0-9]\+\).*/\1/p' | LC_ALL=C sort -u | tr '\n' ' ' || true)"
bk_overlap="$(LC_ALL=C comm -12 <(printf '%s\n' $dbb_codes | LC_ALL=C sort -u) \
  <(printf '%s\n' $bk_out | LC_ALL=C sort -u) | tr '\n' ' ')"
if [ -n "$dbb_codes" ] && [ "$dbb_codes" = "$bk_case" ] && [ -z "${bk_overlap// /}" ]; then
  _ok "백업 — db-backup 의 코드 집합 {${dbb_codes}} == 래퍼 case 가 이름으로 받는 집합 {${bk_case}} · 번역해 내는 값 {${bk_out}} 과 교집합 0"
else
  _bad "백업 — 종료 코드 등식이 깨졌다. db-backup {${dbb_codes}} · 래퍼 case {${bk_case}} · 번역 출력 {${bk_out}} · 겹침 {${bk_overlap}} — db-backup.sh 에 코드를 더했으면 래퍼의 case 와 runbook §8 의 표를 함께 고친다"
fi

# ── 뜬 것이 읽히는가 · 행 수 비교 — 둘 다 **정리 앞**에서 선다 ─────────────────
# **`--keep 1` 로 잰다**(변이 M5 가 그 구멍을 드러냈다). `--keep 3` 에 벌 둘이면 정리가 돌아도
# **지울 것이 없어** 「정리를 앞으로 옮긴」 변이가 초록이었다(실측 BAD 0). 벌 둘 + `--keep 1` 이면
# 정리가 한 번이라도 돌면 한 벌이 사라진다 — 계수가 그것을 받는다.
BK_FAIL_ARGS=("${BK_BASE[@]}" --keep 1 --min-free-mb 1 --max-row-drop-pct 5)
_bk_reset
_bk_bundle 20261201T064000-scheduled 1000 2
_bk_bundle 20261130T064000-scheduled 1000 2
SHIM_PG_RESTORE_RC=1 _bk_live _run "$BK_SH" "${BK_FAIL_ARGS[@]}"
_expect_rc 9 "백업 — 뜬 덤프의 TOC 가 읽히지 않으면 **9** 다(끝까지 쓰이지 않은 덤프를 「백업이 있다」로 세지 않는다)"
# **어느 이미지로 돌았는지까지 잰다**(code-review r2 L-5). 앞 판의 정규식은 이미지 자리를 보지
# 않아 **다른 이미지를 박는 변이가 초록**이었다. 그 축은 load-bearing 이다 — 옛 major 의
# `pg_restore` 는 새 아카이브를 못 읽어 **성한 덤프에 rc 1** 을 내고 래퍼는 그것을 `9`(손상)로 낸다.
_expect_log "docker run .*--entrypoint pg_restore ${BK_LIVE_IMAGE-postgres:16.4@sha256:feedface} --list" "백업 — 읽기 점검이 **버릴 컨테이너**에서 **운영 컨테이너의 참조 그대로** 돌았다(운영 postgres cgroup 밖 — cr r1 M-5 · 이미지 축 cr r2 L-5)"
_expect_no_log 'docker exec .*pg_restore' "백업 — 읽기 점검이 운영 컨테이너 안에서 돌지 않았다"
if [ "$(_bk_sched_n)" = 2 ]; then
  _ok "백업 — 읽기 점검이 어긋난 run 은 정기 이름의 벌을 남기지 않고(staging 뿐) **보관 정리를 돌리지 않았다**(--keep 1 인데 옛 벌 둘이 그대로다)"
else
  _bad "백업 — 읽기 점검이 어긋났는데 정기 벌이 $(_bk_sched_n) 개다(2 이어야) — staging 이름이 정기 꼴로 옮겨졌거나 정리가 돌았다: $(_bk_names)"
fi
_bk_reset
_bk_bundle 20261201T064000-scheduled 1000 2
SHIM_PG_RESTORE_EMPTY=1 _bk_live _run "$BK_SH" "${BK_FAIL_ARGS[@]}"
_expect_rc 9 "백업 — 읽기 점검의 TOC 가 한 줄도 나오지 않으면 **9** 다(exit 0 이어도 센다)"
# **둘째 걸음** — TOC 는 읽히는데 데이터 구간이 잘린 덤프. `--list` 만으로는 보이지 않는 부류다(실측).
_bk_reset
_bk_bundle 20261201T064000-scheduled 1000 2
_bk_bundle 20261130T064000-scheduled 1000 2
SHIM_PG_RESTORE_FULL_RC=1 _bk_live _run "$BK_SH" "${BK_FAIL_ARGS[@]}"
_expect_rc 9 "백업 — TOC 는 읽히는데 **끝까지** 읽히지 않으면 9 다(데이터 구간의 절삭은 --list 가 보지 못한다)"
_expect_log "docker run .*--entrypoint pg_restore ${BK_LIVE_IMAGE-postgres:16.4@sha256:feedface} -f /dev/null" "백업 — 전수 읽기 걸음도 **그 참조 그대로** 버릴 컨테이너에서 돌았다"
if [ "$(_bk_sched_n)" = 2 ]; then
  _ok "백업 — 전수 읽기가 어긋난 run 도 정기 이름의 벌을 남기지 않고 **보관 정리를 돌리지 않았다**"
else
  _bad "백업 — 전수 읽기가 어긋났는데 정기 벌이 $(_bk_sched_n) 개다(2 이어야): $(_bk_names)"
fi
_bk_reset
_bk_bundle 20261201T064000-scheduled 1000 2
_bk_bundle 20261130T064000-scheduled 1000 2
SHIM_PG_ROWS=500 _bk_live _run "$BK_SH" "${BK_FAIL_ARGS[@]}"
_expect_rc 10 "백업 — 행 수가 직전 정기 벌보다 문턱 넘게 줄면 **10** 이다(표가 통째로 사라지는 사고를 조용히 넘기지 않는다)"
# **의심 벌은 정기 이름을 갖지 않는다**(verifier r1 L-5 · L-3 P7). `mv` 가 모든 점검 뒤로 내려갔으므로
# 서는 run 의 벌은 staging 이름 그대로다 — 보관 계수에도, 정리 후보에도, **다음 run 의 비교 기준**에도
# 들지 않는다. 앞 판은 그 벌이 정기 이름이라 `--prune-only --keep 1` 이 성한 벌을 지우고 의심 벌을
# 남겼다.
if [ "$(_bk_sched_n)" = 2 ] && [ "$(_bk_staging_n)" = 1 ]; then
  _ok "백업 — 행 수 경보가 선 run 은 그 벌을 **staging 이름으로** 남기고(정기 2 · staging 1) 보관 정리를 돌리지 않았다(--keep 1 인데 옛 둘이 그대로다)"
else
  _bad "백업 — 행 수 경보 뒤 정기 $(_bk_sched_n)(2 이어야) · staging $(_bk_staging_n)(1 이어야): $(_bk_names)"
fi
_bk_reset
_bk_bundle 20261201T064000-scheduled 1000 2
_bk_bundle 20261130T064000-scheduled 1000 2
SHIM_PG_TABLES=account _bk_live _run "$BK_SH" "${BK_FAIL_ARGS[@]}"
_expect_rc 10 "백업 — 표 **수**가 줄면 문턱과 무관하게 10 이다"
if [ "$(_bk_sched_n)" = 2 ] && [ "$(_bk_staging_n)" = 1 ]; then
  _ok "백업 — 표 수 경보가 선 run 도 그 벌을 staging 이름으로 남기고 보관 정리를 돌리지 않았다"
else
  _bad "백업 — 표 수 경보 뒤 정기 $(_bk_sched_n)(2 이어야) · staging $(_bk_staging_n)(1 이어야): $(_bk_names)"
fi
# **`--max-row-drop-pct 100` 은 행 축을 끈다** — runbook §8.7 의 그 문장을 코드로 세운다.
_bk_reset
_bk_bundle 20261201T064000-scheduled 1000 2
SHIM_PG_ROWS=500 _bk_live _run "$BK_SH" "${BK_BASE[@]}" --keep 3 --min-free-mb 1 --max-row-drop-pct 100
_expect_rc 0 "백업 — --max-row-drop-pct 100 은 **행 축을 끈다**(같은 50% 감소가 문턱 5 에서는 10 이었다)"
# **표 수 축에는 문턱이 없다** — pct 100 으로도 선다.
_bk_reset
_bk_bundle 20261201T064000-scheduled 1000 2
SHIM_PG_TABLES=account _bk_live _run "$BK_SH" "${BK_BASE[@]}" --keep 3 --min-free-mb 1 --max-row-drop-pct 100
_expect_rc 10 "백업 — 표 수 축에는 문턱이 없다(pct 100 으로 행 축을 꺼도 표가 줄면 10 이다)"
_bk_reset
_bk_bundle 20261201T064000-scheduled 1000 2
SHIM_PG_ROWS=970 _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 0 "백업 — 문턱 안의 감소(3% < 5%)는 성공이다(정상 감소로 매일 울지 않는다)"
# 직전 정기 벌이 **없는 첫 run** — 비교할 것이 없고 그것이 실패가 아니다.
_bk_reset
_bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 0 "백업 — 직전 정기 벌이 없는 첫 run 은 비교를 건너뛰고 성공한다"
_expect_text '직전 정기 벌' "백업 — 그 사실이 표지 줄에 남는다(조용히 건너뛰지 않는다)"
if [ "$(_bk_sched_n)" = 1 ]; then
  _ok "백업 — 성공한 run 이 정기 이름의 벌 하나를 남긴다"
else
  _bad "백업 — 성공한 run 뒤 정기 벌이 $(_bk_sched_n) 개다(1 이어야): $(_bk_names)"
fi
if ls -1A "$BK_ARCHIVE" | LC_ALL=C grep -q 'partial'; then
  _bad "백업 — 성공한 run 이 staging 자리를 남겼다: $(_bk_names)"
else
  _ok "백업 — 성공한 run 이 staging 자리를 남기지 않는다(정기 이름으로 옮겼다)"
fi

# **`--keep 1` 에서도 이 run 의 새 벌은 남는다** — 「방금 만든 벌은 후보가 아니다」(④)의 측정이다.
#
# 앞 판은 옛 벌의 이름을 **새 벌보다 뒤**(2027 년)로 두어, 그 제외가 「이름순 마지막」이 아니라
# **경로 등식**임을 보였다. 이 라운드에 그 입력이 **닿을 수 없게** 됐다(verifier r2 low 5): 비교 기준
# 선택이 `STAMP` 보다 뒤인 정기 이름을 `10` 으로 거절하고, 그 걸음은 정리보다 앞이다. 그래서 그
# 변주를 여기서 지우고 **그 거절 자체**를 따로 잰다(위 「지금보다 뒤인」 단언 쌍).
# **잃은 것을 적어 둔다**: 두 술어(경로 등식 · 이름순 마지막)가 이제 닿을 수 있는 모든 입력에서
# 같은 답을 내므로, 「이름순으로 바꿔치운」 변이는 이 가드를 통과한다. 그 축은 `--prune-only` 쪽에
# 남는다 — 거기서는 비교 걸음이 돌지 않아 미래 이름이 **후보**이고, 그것이 운영자의 처방이다.
_bk_reset
_bk_bundle 20261129T064000-scheduled 1000 2
_bk_bundle 20261130T064000-scheduled 1000 2
SHIM_DATE_FIXED=20261202T150000 _bk_live _run "$BK_SH" "${BK_BASE[@]}" --keep 1 --min-free-mb 1 --max-row-drop-pct 100
_expect_rc 0 "백업 — --keep 1 로도 돈다(옛 정기 벌을 전부 지운다)"
bk_left="$(_bk_names)"
case "$bk_left" in
  *20261129T064000-scheduled*|*20261130T064000-scheduled*)
    _bad "백업 — --keep 1 인데 옛 정기 벌이 남았다: ${bk_left}" ;;
  *) if [ "$(_bk_sched_n)" = 1 ] && [ -d "$BK_ARCHIVE/20261202T150000-scheduled" ]; then
       _ok "백업 — --keep 1 에서 옛 정기 벌 둘이 사라지고 **이 run 의 새 벌**만 남았다(④ — 방금 만든 벌은 후보가 아니다)"
     else
       _bad "백업 — --keep 1 뒤 정기 벌이 $(_bk_sched_n) 개다(1 이어야 · 새 벌 20261202T150000-scheduled 가 남아야): ${bk_left}"
     fi ;;
esac
# **미래 이름은 `--prune-only` 에서 후보다** — 정기 run 이 거절하는 그 벌을 운영자가 치우는 길이다
# (verifier r2 low 5 의 처방 축: 「영구히 자리를 차지한다」가 되지 않는다).
_bk_reset
_bk_bundle 20261129T064000-scheduled 1000 2
_bk_bundle 20991231T000000-scheduled 1000 2
_run "$BK_SH" "${BK_BASE[@]}" --keep 1 --min-free-mb 1 --max-row-drop-pct 5 --prune-only
_expect_rc 0 "백업 정리 — --prune-only 는 비교 걸음을 돌지 않으므로 미래 이름도 **후보**다"
if [ "$(_bk_sched_n)" = 1 ] && [ ! -e "$BK_ARCHIVE/20261129T064000-scheduled" ]; then
  _ok "백업 정리 — 미래 이름 벌은 사전식 마지막이라 **남고** 옛 벌이 지워진다 — 운영자는 그것을 손으로 걷는다(§8.7 알려진 제한)"
else
  _bad "백업 정리 — 미래 이름 fixture 의 정리 결과가 기대와 다르다: $(_bk_names)"
fi

# ── 보관 정리 — 「지울 대상」 술어. **가장 위험한 코드**다 ──────────────────────
# `--prune-only` 로 **그 술어만** 돌린다(백업을 뜨지 않는다 — `docker exec` 0 회가 그 진술이다).
_bk_prune() { # <이름> <keep> → RUN_RC 와 보관 내용
  local name="$1" keep="$2"
  _run "$BK_SH" "${BK_BASE[@]}" --keep "$keep" --min-free-mb 1 --max-row-drop-pct 5 --prune-only
}
_bk_reset
_bk_bundle 20261127T064000-scheduled 1000 2
_bk_bundle 20261128T064000-scheduled 1000 2
_bk_bundle 20261129T064000-scheduled 1000 2
_bk_bundle 20261130T064000-scheduled 1000 2
_bk_bundle 20261201T064000-scheduled 1000 2
_bk_prune '최근 N 벌' 3
_expect_rc 0 "백업 정리 — 최근 세 벌을 남기고 돈다"
_expect_no_log 'docker exec' "백업 정리 — --prune-only 는 덤프를 뜨지 않는다"
bk_left="$(_bk_names)"
case "$bk_left" in
  *20261127T064000-scheduled*|*20261128T064000-scheduled*)
    _bad "백업 정리 — 옛 두 벌이 남았다: ${bk_left}" ;;
  *) case "$bk_left" in
       *20261129T064000-scheduled*20261130T064000-scheduled*20261201T064000-scheduled*)
         case "$bk_left" in
           *"$BK_PRE_A"*"$BK_PRE_B"*)
             _ok "백업 정리 — 옛 정기 벌 둘만 사라지고 최근 셋과 **반입 백업 둘**이 남았다" ;;
           *) _bad "백업 정리 — 반입 백업이 사라졌다(되돌림의 원천이다): ${bk_left}" ;;
         esac ;;
       *) _bad "백업 정리 — 최근 셋이 남지 않았다: ${bk_left}" ;;
     esac ;;
esac
# 벌이 keep 보다 적으면 아무것도 지우지 않는다.
_bk_reset
_bk_bundle 20261201T064000-scheduled 1000 2
_bk_prune 'keep 보다 적다' 3
_expect_rc 0 "백업 정리 — 벌이 keep 보다 적으면 아무것도 지우지 않고 성공한다"
if [ "$(_bk_sched_n)" = 1 ]; then _ok "백업 정리 — 그 한 벌이 남았다"
else _bad "백업 정리 — 그 한 벌이 사라졌다: $(_bk_names)"; fi
# **거절 경로** — 후보 가운데 하나라도 어긋나면 **아무것도** 지우지 않는다(11).
_bk_prune_reject() { # <이름> <keep> <남아 있어야 하는 이름…>
  local name="$1" keep="$2" before after n
  shift 2
  before="$(_bk_names)"
  _bk_prune "$name" "$keep"
  after="$(_bk_names)"
  _expect_rc 11 "백업 정리 — ${name}: 거절한다(11)"
  if [ "$before" = "$after" ]; then
    _ok "백업 정리 — ${name}: **아무것도 지우지 않았다**(목록이 그대로다)"
  else
    _bad "백업 정리 — ${name}: 무언가 지웠다. 전[${before}] 후[${after}]"
  fi
  for n in "$@"; do
    case "$after" in *"$n"*) ;; *) _bad "백업 정리 — ${name}: ${n} 가 사라졌다"; return ;; esac
  done
}
# ⓐ 정기 꼴 이름인데 `index` 에 등재돼 있다 — 손으로 만든 반입 백업일 수 있다.
_bk_reset
_bk_bundle 20261126T064000-scheduled 1000 2
_bk_bundle 20261129T064000-scheduled 1000 2
_bk_bundle 20261130T064000-scheduled 1000 2
_bk_bundle 20261201T064000-scheduled 1000 2
printf '%s %s\n' rel-handmade "$BK_ARCHIVE/20261126T064000-scheduled" >> "$BK_INDEX"
_bk_prune_reject 'index 에 등재된 정기 꼴 이름이 후보에 든다' 3 20261126T064000-scheduled "$BK_PRE_A"
# ⓑ 후보가 심링크다 — 링크를 지우는 것으로 끝나지 않을 수 있고, 가리키는 자리가 보관 밖이다.
_bk_reset
install -d -m 0755 "$T/outside-bundle" || _die "심링크 fixture 를 만들지 못했다 — 판정 불가" 2
: > "$T/outside-bundle/keep-me"
ln -sfn "$T/outside-bundle" "$BK_ARCHIVE/20261126T064000-scheduled"
_bk_bundle 20261129T064000-scheduled 1000 2
_bk_bundle 20261130T064000-scheduled 1000 2
_bk_bundle 20261201T064000-scheduled 1000 2
_bk_prune_reject '후보가 심링크다' 3 20261126T064000-scheduled
# **이 층의 증인은 문면뿐이다**(변이 M3 — `[ ! -L ]` 를 걷어도 실경로 등식이 같은 입력을 받아 **결과가
# 같다**: 겹 둘이고 둘 다 거절한다). 결과로는 가를 수 없으므로 거절 사유가 **심링크 축**임을 문면으로
# 못박는다 — 그 층을 걷는 편집은 사유가 「실경로가 직계 자식이 아니다」로 바뀌어 여기서 선다.
_expect_text '심링크다' "백업 정리 — 그 거절 사유가 **심링크 축**의 것이다(실경로 등식으로 밀려 내려가지 않았다)"
if [ -e "$T/outside-bundle/keep-me" ]; then
  _ok "백업 정리 — 심링크가 가리킨 보관 **밖** 자리의 파일이 그대로 있다"
else
  _bad "백업 정리 — 심링크를 따라가 보관 밖을 지웠다"
fi
rm -f "$BK_ARCHIVE/20261126T064000-scheduled"
# ⓒ 후보가 디렉터리가 아니다(정기 꼴 이름의 **파일**).
_bk_reset
: > "$BK_ARCHIVE/20261126T064000-scheduled"
_bk_bundle 20261129T064000-scheduled 1000 2
_bk_bundle 20261130T064000-scheduled 1000 2
_bk_bundle 20261201T064000-scheduled 1000 2
_bk_prune_reject '후보가 디렉터리가 아니다' 3 20261126T064000-scheduled
# ⓓ `index` 에 경로 칸이 없는 줄이 있다 — 그 줄이 가리키는 벌을 알 수 없다.
_bk_reset
_bk_bundle 20261126T064000-scheduled 1000 2
_bk_bundle 20261129T064000-scheduled 1000 2
_bk_bundle 20261130T064000-scheduled 1000 2
_bk_bundle 20261201T064000-scheduled 1000 2
printf 'rel-no-path\n' >> "$BK_INDEX"
_bk_prune_reject 'index 에 경로 칸이 없는 줄이 있다' 3 20261126T064000-scheduled
# ⓔ 정기 꼴이 **아닌** 이름과 staging 자리는 후보가 아니다 — 지우지도, 멈추지도 않는다.
_bk_reset
install -d -m 0755 "$BK_ARCHIVE/.20261126T064000-scheduled.partial" \
  || _die "staging fixture 를 만들지 못했다 — 판정 불가" 2
install -d -m 0755 "$BK_ARCHIVE/20261126-scheduled" || _die "꼴 밖 fixture 를 만들지 못했다 — 판정 불가" 2
install -d -m 0755 "$BK_ARCHIVE/20261126T064000-scheduled-old" || _die "꼴 밖 fixture 를 만들지 못했다 — 판정 불가" 2
install -d -m 0755 "$BK_ARCHIVE/tmp-20261126T064000-scheduled" || _die "꼴 밖 fixture 를 만들지 못했다 — 판정 불가" 2
_bk_bundle 20261129T064000-scheduled 1000 2
_bk_bundle 20261130T064000-scheduled 1000 2
_bk_bundle 20261201T064000-scheduled 1000 2
_bk_prune '꼴 밖 이름은 후보가 아니다' 2
_expect_rc 0 "백업 정리 — 정기 꼴이 아닌 이름과 staging 자리는 후보가 아니다(멈추지 않는다)"
bk_left="$(_bk_names)"
bk_missing=""
for n in .20261126T064000-scheduled.partial 20261126-scheduled 20261126T064000-scheduled-old \
         tmp-20261126T064000-scheduled "$BK_PRE_A" "$BK_PRE_B"; do
  case "$bk_left" in *"$n"*) ;; *) bk_missing="${bk_missing}${n} " ;; esac
done
if [ -z "${bk_missing// /}" ] && [ "$(_bk_sched_n)" = 2 ]; then
  _ok "백업 정리 — 꼴 밖 이름 넷과 반입 백업 둘이 그대로이고 정기 벌만 둘로 줄었다"
else
  _bad "백업 정리 — 꼴 밖 이름을 지웠거나 정기 계수가 어긋났다. 사라진 것[${bk_missing}] · 정기 $(_bk_sched_n)(2 이어야) · 목록[${bk_left}]"
fi
# ⓕ **빈 변수·`/`·상위 경로** — 술어의 마지막 겹을 함수로 직접 잰다. 래퍼를 source 해서 부를 수 없으므로
# (그 파일은 전제 검사를 먼저 돌린다) 셸 test 로 그 세 입력에서 거절되는지를 **같은 정규식**으로 본다.
BK_SCHED_RE="$(sed -n 's/^BK_SCHEDULED_RE=.\(\^.*\$\).$/\1/p' "$bk_src" || true)"
if [ -n "$BK_SCHED_RE" ]; then
  bk_re_bad=""
  for n in '' / .. . 'a/b' 20261126-scheduled '20261126T064000-scheduled ' \
           'x20261126T064000-scheduled' '20261126T064000-scheduledx' \
           '.20261126T064000-scheduled.partial' "$BK_PRE_A"; do
    if [[ "$n" =~ $BK_SCHED_RE ]]; then bk_re_bad="${bk_re_bad}[${n}] "; fi
  done
  if [ -z "${bk_re_bad// /}" ] && [[ 20261126T064000-scheduled =~ $BK_SCHED_RE ]]; then
    _ok "백업 정리 — 래퍼의 정기 꼴 정규식이 빈 값·/·..·경로·접두·접미·공백·staging·반입 이름 열을 전부 거절하고 정기 이름만 받는다(앵커 둘)"
  else
    _bad "백업 정리 — 정기 꼴 정규식이 받아서는 안 되는 값을 받았다: ${bk_re_bad:-(없음)} · 정기 이름 자체는 $([[ 20261126T064000-scheduled =~ $BK_SCHED_RE ]] && echo 받는다 || echo '받지 않는다')"
  fi
else
  _bad "백업 정리 — 래퍼에서 정기 꼴 정규식(BK_SCHEDULED_RE)을 뽑지 못했다 — 이름이 바뀌었으면 이 추출도 함께 고친다(판정 없이 지나가지 않는다)"
fi
# **`rm` 직전의 둘째 겹이 코드에 있는가.** 지우는 줄과 술어 호출이 **같은 루프의 이웃**이어야 한다 —
# 한 패스로 줄이는 변이가 이 등식에서 선다(문자열 술어이고, 그 축을 재는 다른 길이 없다).
bk_rm_n="$(command grep -cE '^[[:space:]]*rm -rf -- "\$target"$' "$bk_src" || true)"
bk_guard_n="$(command grep -cE '_bk_prunable ' "$bk_src" || true)"
if [ "$bk_rm_n" = 1 ] && [ "$bk_guard_n" -ge 2 ]; then
  _ok "백업 정리 — 지우는 줄이 **하나**이고 술어 호출이 ${bk_guard_n} 자리다(검사 패스 + rm 직전 둘째 겹)"
else
  _bad "백업 정리 — 지우는 줄 ${bk_rm_n}(1 이어야) · 술어 호출 ${bk_guard_n}(2 이상이어야). 지우는 자리를 늘리거나 rm 직전 단언을 걷으면 TOCTOU 창이 열린다"
fi

# ── **건너뜀 갈래의 동작 증인** — 가드가 진짜 `flock` 으로 배제 잠금을 쥔다 ─────
# verifier r2 M-1 · code-review r2 M-2. 앞 판은 이 갈래를 **문면으로만** 쟀다(소스에 그 줄이 있다).
# 그래서 ① 정기 run 이 진짜로 `0` 으로 서는지 ② 표지 줄에 표식이 뜨는지 ③ 옛 벌이 **살아남는지**
# ④ `--prune-only` 가 새 코드로 서는지가 **한 번도 실행되지 않았다** — 변이 N1·N5·N8 이 그래서
# 조용했다. 여기서는 가드가 **자기 셸**에서 그 파일을 쥐고(진짜 `flock` · 가드 전용 잠금 자리)
# 아래 run 들이 그 경합을 만나게 한다.
[ -r "$REPO_ROOT/tools/prod-backup.sh" ] || _die "백업 래퍼를 읽을 수 없다 — 판정 불가" 2
BK_EXCL_NAME="$(command grep -m1 '^BK_RESTORE_CHECK_LOCK_NAME=' "$REPO_ROOT/tools/prod-backup.sh" | cut -d= -f2 || true)"
case "$BK_EXCL_NAME" in
  prod.*.lock) : ;;
  *) _die "배제 잠금 이름을 래퍼에서 뽑지 못했다(${BK_EXCL_NAME:-빈 값}) — 그러면 아래 측정이 **다른 파일**을 쥔다(판정 불가)" 2 ;;
esac
BK_EXCL="${GUARD_LOCK_DIR}/${BK_EXCL_NAME}"
exec {bk_excl_fd}>"$BK_EXCL" || _die "배제 잠금 파일을 열지 못했다 — 판정 불가" 2
"$REAL_FLOCK" -n "$bk_excl_fd" \
  || _die "가드가 배제 잠금을 쥐지 못했다(${BK_EXCL}) — 건너뜀 갈래를 **실행으로** 잴 수 없다(판정 불가)" 2
# ① **정기 run** — 백업은 서고 정리만 건너뛴다. 팀장 결정: 이 갈래는 `0` 이다(다음 run 이 갚는다).
_bk_reset
_bk_bundle 20261127T064000-scheduled 1000 2
_bk_bundle 20261128T064000-scheduled 1000 2
_bk_bundle 20261129T064000-scheduled 1000 2
SHIM_DATE_FIXED=20261202T120000 _bk_live _run "$BK_SH" "${BK_BASE[@]}" --keep 1 --min-free-mb 1 --max-row-drop-pct 5
_expect_rc 0 "백업 — 복원 점검이 쥐고 있으면 **백업은 서고 정리만** 건너뛴다(0)"
_expect_text '정리 건너뜀' "백업 — 그 건너뜀이 표지 줄에 뜬다(조용하지 않다)"
_expect_text '복원 점검이 돌고 있다' "백업 — 표지 줄이 **사유**까지 말한다"
bk_skip_left="$(_bk_names)"
case "$bk_skip_left" in
  *20261127T064000-scheduled*20261128T064000-scheduled*20261129T064000-scheduled*)
    _ok "백업 — 건너뛴 run 은 --keep 1 이어도 옛 정기 벌 셋을 **그대로 남긴다**(지움 0)" ;;
  *) _bad "백업 — 건너뛴 run 이 벌을 지웠다(지우지 않아야): ${bk_skip_left}" ;;
esac
# **정기 벌 계수의 등식**(cr r2 M-4) — 래퍼가 표지 줄에 적은 수와 가드의 독립 계수가 같은가.
# 이 run 은 세 벌을 남기고 새 벌 하나를 더했으므로 넷이다. 가드의 계수를 **기대값으로 쓰지 않는다**:
# 세 수를 맞댄다(래퍼의 말 · 가드의 계수 · 이 fixture 가 만든 수).
bk_say_n="$(cat "$T/out" | sed -n 's/.*보관 \([0-9][0-9]*\) 벌.*/\1/p' | head -n1)"
if [ "${bk_say_n:-없음}" = "$(_bk_sched_n)" ] && [ "${bk_say_n:-없음}" = 4 ]; then
  _ok "백업 — 표지 줄의 **정기 벌 수**가 가드의 독립 계수와 같고 fixture 가 만든 수와도 같다(${bk_say_n})"
else
  _bad "백업 — 정기 벌 수가 어긋난다: 래퍼의 말 ${bk_say_n:-없음} · 가드의 계수 $(_bk_sched_n) · fixture 4"
fi
unset bk_say_n
# ② **`--prune-only`** — 이 갈래의 유일한 일을 못 했으므로 `0` 이 아니다(새 코드 `2`).
_bk_prune '경합 아래 --prune-only' 1
_expect_rc 2 "백업 정리 — --prune-only 가 한 줄도 못 돌리면 **미룸(2)** 이다(0 이 아니다)"
_expect_text '미뤘다' "백업 정리 — 그 거절이 미룸 축의 것이다"
_expect_no_text '보관 정리만 돌았다' "백업 정리 — 미룬 run 은 「돌았다」고 말하지 않는다"
bk_skip_left="$(_bk_names)"
case "$bk_skip_left" in
  *20261127T064000-scheduled*20261128T064000-scheduled*20261129T064000-scheduled*)
    _ok "백업 정리 — 미룬 run 도 벌을 **한 벌도** 지우지 않았다" ;;
  *) _bad "백업 정리 — 미룬 run 이 벌을 지웠다: ${bk_skip_left}" ;;
esac
# ③ **음성 대조** — 잠금을 놓으면 **같은 입력**이 지운다. 위 둘이 「잠금 때문」임을 이 한 쌍이 센다
# (놓은 뒤에도 그대로였다면 위 둘은 다른 사유로 참이다 — 변이 N8 이 노리던 자리다).
exec {bk_excl_fd}>&-
if [ -n "$(command ls -A "$GUARD_LOCK_DIR" 2>/dev/null)" ]; then
  _ok "배제 잠금 파일은 **남는다** — 운영 래퍼도 지우지 않는다(inode 가 갈리면 상호 배제가 깨진다)"
else
  _bad "배제 잠금 파일이 사라졌다 — 누가 공유 자리를 지웠다"
fi
_bk_prune '잠금을 놓은 뒤 --prune-only' 1
_expect_rc 0 "백업 정리 — 잠금을 놓으면 **같은 입력**이 선다(음성 대조)"
if [ "$(_bk_sched_n)" = 1 ]; then
  _ok "백업 정리 — 그 run 은 **지웠다**(위 둘의 0 지움이 잠금 때문임을 이 쌍이 센다)"
else
  _bad "백업 정리 — 잠금을 놓았는데도 정기 벌이 $(_bk_sched_n) 개다(1 이어야): $(_bk_names)"
fi
unset bk_skip_left

# ── **버릴 컨테이너가 뜨지 않은 것은 덤프의 상태가 아니다** ─────────────────────
# code-review r2 M-6 · L-4. 125(기동 거부) · 126(실행 불가) · 127(없음)은 아카이브를 **한 바이트도
# 읽지 않고** 돌아온다. 앞 판은 그 셋을 `9`(뜬 것이 읽히지 않는다)로 번역해 **성한 백업을 깨진 것으로**
# 불렀다 — 처방도 거꾸로 간다(덤프를 의심하는데 고칠 것은 이미지·런타임이다).
for bk_start_rc in 125 126 127; do
  _bk_reset
  _bk_bundle 20261201T064000-scheduled 1000 2
  SHIM_DATE_FIXED=20261202T130000 SHIM_PG_RESTORE_RC="$bk_start_rc" _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
  _expect_rc 3 "백업 — 버릴 컨테이너가 뜨지 않으면(종료 ${bk_start_rc}) **3** 이다(9 가 아니다)"
  _expect_text '뜨지 않았다' "백업 — 그 거절이 **기동** 축의 것이다(종료 ${bk_start_rc})"
  _expect_text '덤프의 상태가 아니다' "백업 — 그 거절이 덤프를 의심하지 않는다고 말한다(종료 ${bk_start_rc})"
  _expect_no_text '손상됐' "백업 — 기동 실패를 **손상**으로 부르지 않는다(종료 ${bk_start_rc})"
done
unset bk_start_rc
# **전수 읽기 걸음에도 같은 가름이 있다**(verifier r3 M-b). 앞 판의 루프는 `--list` 걸음만 움직여,
# 둘째 걸음의 `_bk_read_guard` 를 **지운** 변이(M4)가 초록이었다. 같은 셋을 그 걸음에서 다시 잰다 —
# `--list` 는 성하고 전수 읽기만 기동에 실패하는 꼴이다.
for bk_start_rc in 125 126 127; do
  _bk_reset
  _bk_bundle 20261201T064000-scheduled 1000 2
  SHIM_DATE_FIXED=20261202T133000 SHIM_PG_RESTORE_FULL_RC="$bk_start_rc" _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
  _expect_rc 3 "백업 — **전수 읽기** 걸음의 도구가 뜨지 않으면(종료 ${bk_start_rc}) 3 이다(9 가 아니다)"
  _expect_text 'pg_restore -f /dev/null' "백업 — 그 거절이 **둘째 걸음**의 것이다(첫 걸음과 가른다)"
  _expect_no_text '손상됐' "백업 — 그 기동 실패를 손상으로 부르지 않는다(종료 ${bk_start_rc})"
done
unset bk_start_rc
# **그 셋 밖의 종료는 그대로 `9`** — 음성 대조다(위 셋이 「기동 축」임을 이 쌍이 센다).
_bk_reset
_bk_bundle 20261201T064000-scheduled 1000 2
SHIM_DATE_FIXED=20261202T131000 SHIM_PG_RESTORE_RC=1 _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 9 "백업 — 기동은 됐고 읽기가 어긋나면 **9** 다(음성 대조)"
_expect_no_text '뜨지 않았다' "백업 — 그 거절은 기동 축이 아니다"
# **보존한 stderr 이 문면에 실린다**(verifier r3 L-a). 앞 판은 그 축이 무증인이었다 — 가짜가 stderr 에
# 한 줄도 쓰지 않아서, 두 리다이렉션을 `/dev/null` 로 되돌린 변이(M1)가 초록이었다. 이제 가짜가
# 고유한 문자열을 stderr 로 내고, 두 걸음 **각각**에서 그것이 래퍼의 문면에 실리는지 잰다.
_bk_reset
_bk_bundle 20261201T064000-scheduled 1000 2
SHIM_DATE_FIXED=20261202T134000 SHIM_PG_RESTORE_ERR='bk-stderr-anchor-list' SHIM_PG_RESTORE_RC=1 \
  _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 9 "백업 — 첫 걸음이 어긋나면 9 다(stderr 축의 틀)"
_expect_text 'bk-stderr-anchor-list' "백업 — **첫 걸음의 stderr** 이 문면에 실린다(사유를 지우지 않는다)"
_bk_reset
_bk_bundle 20261201T064000-scheduled 1000 2
SHIM_DATE_FIXED=20261202T134100 SHIM_PG_RESTORE_ERR='bk-stderr-anchor-full' SHIM_PG_RESTORE_FULL_RC=1 \
  _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 9 "백업 — 전수 읽기가 어긋나면 9 다(stderr 축의 틀)"
_expect_text 'bk-stderr-anchor-full' "백업 — **둘째 걸음의 stderr** 이 문면에 실린다(두 자리를 따로 센다)"
# **음성 대조** — 성공 run 은 그 앵커를 문면에 담지 않는다(위 둘이 실패 문면의 것임을 센다).
_bk_reset
_bk_bundle 20261201T064000-scheduled 1000 2
SHIM_DATE_FIXED=20261202T134200 SHIM_PG_RESTORE_ERR='bk-stderr-anchor-ok' _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 0 "백업 — stderr 이 있어도 종료가 0 이면 선다(경고를 실패로 읽지 않는다)"
_expect_no_text 'bk-stderr-anchor-ok' "백업 — 성공 run 의 표지 줄은 그 stderr 을 담지 않는다(음성 대조)"

# **라벨과 상한이 `docker run` 인자에 실제로 실린다** — 문면이 아니라 가짜의 로그로 센다.
_bk_reset
_bk_bundle 20261201T064000-scheduled 1000 2
SHIM_DATE_FIXED=20261202T132000 _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 0 "백업 — 라벨·상한을 실은 읽기 점검이 선다"
_expect_log 'docker run .*--label bidvector.readcheck=' "백업 — 버릴 컨테이너에 **라벨**이 붙는다(잔존을 찾을 수 있다)"
_expect_log 'docker run .*--memory 1g' "백업 — 버릴 컨테이너에 **메모리 상한**이 붙는다"
_expect_log 'docker run .*--cpus 2' "백업 — 버릴 컨테이너에 **CPU 상한**이 붙는다"

# ── **비교 기준은 지우는 술어와 같은 모양을 본다** ──────────────────────────────
# verifier r2 low 5 · low 6. 기준이 심링크면 보관 밖이 측정을 쥐고, 지우는 쪽은 심링크를 거절하므로
# 그 자리가 영원히 남는다. 기준 이름이 **미래**면 그것이 영원한 기준이 되고 보관 자리 하나를 영구히 쓴다.
_bk_reset
_bk_bundle 20261201T064000-scheduled 1000 2
ln -sfn "$BK_ARCHIVE/20261201T064000-scheduled" "$BK_ARCHIVE/20261202T064000-scheduled" \
  || _die "심링크 fixture 를 만들지 못했다 — 판정 불가" 2
SHIM_DATE_FIXED=20261202T140000 _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 10 "백업 — 정기 이름의 **심링크**가 보관에 있으면 선다(비교 기준이 보관 밖을 가리킨다)"
_expect_text '심링크' "백업 — 그 거절이 심링크 축의 것이다"
if [ -L "$BK_ARCHIVE/20261202T064000-scheduled" ]; then
  _ok "백업 — 그 run 은 심링크를 **지우지 않았다**(사람이 본다)"
else
  _bad "백업 — 그 run 이 심링크를 지웠다"
fi
rm -f "$BK_ARCHIVE/20261202T064000-scheduled"
_bk_bundle 20991231T000000-scheduled 1000 2
SHIM_DATE_FIXED=20261202T141000 _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 10 "백업 — **지금보다 뒤인** 정기 이름이 있으면 선다(영원한 기준이 되지 않게)"
_expect_text '지금보다 뒤인' "백업 — 그 거절이 미래 이름 축의 것이다"
if [ -d "$BK_ARCHIVE/20991231T000000-scheduled" ]; then
  _ok "백업 — 그 run 은 미래 이름 벌을 **지우지 않았다**(사람이 판단한다)"
else
  _bad "백업 — 그 run 이 미래 이름 벌을 지웠다"
fi
# **음성 대조** — 미래 이름을 걷으면 **같은 입력**이 선다(위 둘이 이름·모양 축임을 센다).
rm -rf "${BK_ARCHIVE:?}/20991231T000000-scheduled"
SHIM_DATE_FIXED=20261202T142000 _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 0 "백업 — 그 둘을 걷으면 같은 입력이 선다(음성 대조)"

# ── **이름 공간이 갈렸다** — `--project` 로 배제 잠금을 겹칠 수 없다 ────────────
# verifier r2 low 10. 겹 둘: ⓐ `.excl` 의 **점**은 compose 프로젝트 이름에 올 수 없으므로 적법한
# 값으로는 같은 파일이 나오지 않고, ⓑ 적법하지 않은 값이 들어오는 창(프로젝트 잠금이 `config` 의
# 이름 검사보다 앞이다)은 래퍼의 **유도 경로 등식**이 받는다. 둘 다 여기서 실행으로 잰다.
case "$BK_EXCL_NAME" in
  prod.*[!a-z0-9_.-]*.lock) _bad "배제 잠금 이름에 쓰지 못할 글자가 있다: ${BK_EXCL_NAME}" ;;
  prod.*.*.lock) _ok "배제 잠금 이름의 가운데 토막에 **점**이 있다 — compose 프로젝트 이름은 점을 받지 않으므로 _prod_project_lock <프로젝트> 가 이 파일을 만들 수 없다(구성상 가름)" ;;
  *) _bad "배제 잠금 이름이 점으로 갈린 꼴이 아니다: ${BK_EXCL_NAME} — 그러면 --project 로 겹칠 수 있다" ;;
esac
bk_excl_proj="${BK_EXCL_NAME#prod.}"
bk_excl_proj="${bk_excl_proj%.lock}"
_run "$BK_SH" "${BK_BASE[@]}" --keep 3 --min-free-mb 1 --max-row-drop-pct 5 --prune-only --project "$bk_excl_proj"
_expect_rc 3 "백업 — --project 가 배제 잠금과 **같은 파일**을 가리키면 거절한다(유도 경로 등식)"
_expect_text '같은 파일' "백업 — 그 거절이 경로 등식 축의 것이다"
_expect_no_log 'docker exec' "백업 — 그 거절이 덤프 앞에서 끝난다"
unset bk_excl_proj

# ── verifier r1 이 요구한 **거동** 증인들 ──────────────────────────────────────
# **M-3 — 「rm 직전 재단언」의 증인을 글자 수에서 거동으로.** 앞 판은 `_bk_prunable ` 출현 수 ≥ 2 와
# rm 줄 수 = 1 만 셌고, 그래서 둘째 호출을 `: _bk_prunable …` 로 **무력화한 변이가 초록**이었다
# (주석으로 옮겨도 계수는 같다). 이제 가짜 `readlink` 가 **둘째 호출에서 다른 실경로**를 내게 해
# 「검사 뒤에 대상이 바뀌었다」를 만들고, 그 층이 있으면 `12` 로 서며 **지운 수가 0** 인지를 본다.
_bk_reset
_bk_bundle 20261126T064000-scheduled 1000 2
_bk_bundle 20261129T064000-scheduled 1000 2
_bk_bundle 20261130T064000-scheduled 1000 2
_bk_bundle 20261201T064000-scheduled 1000 2
bk_before="$(_bk_names)"
# **양성 대조 먼저** — 같은 입력에서 변이 없이 돌면 한 벌이 지워진다(아래 측정이 「무엇을 줘도 12」가 아니다).
_bk_prune 'TOCTOU 양성 대조(뒤집지 않는다)' 3
_expect_rc 0 "백업 정리 — TOCTOU 양성 대조: 뒤집지 않으면 한 벌을 지우고 성공한다"
if [ "$(_bk_sched_n)" = 3 ]; then
  _ok "백업 정리 — 그 양성 대조에서 정기 벌이 넷 → 셋이 됐다(측정이 살아 있다)"
else
  _bad "백업 정리 — 양성 대조 뒤 정기 벌이 $(_bk_sched_n) 개다(3 이어야): $(_bk_names)"
fi
_bk_reset
_bk_bundle 20261126T064000-scheduled 1000 2
_bk_bundle 20261129T064000-scheduled 1000 2
_bk_bundle 20261130T064000-scheduled 1000 2
_bk_bundle 20261201T064000-scheduled 1000 2
bk_before="$(_bk_names)"
: > "$T/rl-count"
SHIM_READLINK_FLIP=-scheduled SHIM_READLINK_FLIP_AFTER=1 SHIM_READLINK_COUNT="$T/rl-count" \
  _bk_prune 'TOCTOU — 검사 뒤에 실경로가 바뀐다' 3
_expect_rc 12 "백업 정리 — 검사 뒤에 대상이 바뀌면 **12** 다(11 과 가른다 — 11 은 「아무것도 지우지 않았다」)"
_expect_text '지운 것 0 개' "백업 정리 — 그 문면이 지운 수를 낸다(여기서는 0)"
if [ "$bk_before" = "$(_bk_names)" ]; then
  _ok "백업 정리 — rm **직전** 재단언이 거동으로 막았다(목록이 그대로다 · 그 층을 걷으면 한 벌이 사라진다)"
else
  _bad "백업 정리 — rm 직전 재단언이 막지 못했다. 전[${bk_before}] 후[$(_bk_names)]"
fi

# **L-1 — 개행 든 이름이 「하나라도 어긋나면 아무것도 지우지 않는다」를 깨지 않는다.** 앞 판은
# `-printf '%f\n'` 이 그 이름을 두 항목으로 쪼개 후보를 부풀렸고 **진짜 벌 1 개를 지운 뒤 11** 로 섰다.
_bk_reset
_bk_bundle 20261127T064000-scheduled 1000 2
_bk_bundle 20261128T064000-scheduled 1000 2
_bk_bundle 20261129T064000-scheduled 1000 2
install -d -m 0755 "$BK_ARCHIVE/$(printf '20261130T064000-scheduled\n20261127T064000-scheduled')" \
  || _die "개행 이름 fixture 를 만들지 못했다 — 판정 불가" 2
bk_before="$(_bk_names)"
_bk_prune '개행 든 이름' 3
_expect_rc 0 "백업 정리 — 개행 든 이름은 후보가 아니다(멈추지도, 지우지도 않는다)"
if [ "$bk_before" = "$(_bk_names)" ] && [ "$(_bk_sched_n)" = 3 ]; then
  _ok "백업 정리 — 정기 벌 셋이 그대로이고(--keep 3) 개행 든 이름도 남았다 — NUL 열거가 후보를 부풀리지 않는다"
else
  _bad "백업 정리 — 개행 든 이름이 후보를 부풀렸다. 정기 $(_bk_sched_n)(3 이어야) · 전[${bk_before}] 후[$(_bk_names)]"
fi

# **M-6 — 보관 디렉터리 소유자 단언의 증인.** 앞 판은 그 단언을 `true` 로 바꾼 변이가 초록이었다.
# 가짜 `stat` 이 **그 경로의 `%u` 질의에만** 다른 uid 를 낸다(나머지 `stat` 호출은 진짜로 간다).
_bk_reset
SHIM_STAT_UID_FOR="$BK_ARCHIVE" SHIM_STAT_UID=999777 _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 3 "백업 — 보관 디렉터리의 소유자가 내가 아니면 거절한다(가짜 stat 이 그 경로에만 다른 uid 를 낸다)"
_expect_text '소유자가 내가 아니다' "백업 — 그 거절이 **소유자 축**의 것이다(공허한 3 을 가른다)"
_expect_no_log 'docker exec' "백업 — 그 거절이 덤프 앞에서 끝난다(소유자 축)"

# **M-1 — 직전 벌의 측정을 못 읽으면 운다.** 앞 판은 비교를 **조용히 끄고** 끝 줄에 「첫 run」이라고
# 거짓으로 적었다(실측 P5·P4: 행 50 % 감소에서 exit 0). 셋 다 같은 방향(10)으로 간다.
_bk_reset
# 이름은 **과거**다 — 미래 이름은 이 라운드부터 그 앞 걸음에서 다른 사유(`지금보다 뒤인`)로 서므로
# 이 축(「측정을 못 읽는다」)을 가린다(verifier r2 low 5 의 파급).
install -d -m 0755 "$BK_ARCHIVE/20261130T064000-scheduled" || _die "빈 벌 fixture 실패 — 판정 불가" 2
SHIM_DATE_FIXED=20261202T160000 SHIM_PG_ROWS=500 _bk_live _run "$BK_SH" "${BK_FAIL_ARGS[@]}"
_expect_rc 10 "백업 — **manifest 가 한 번도 없던 빈 디렉터리**가 직전 벌로 잡히면 10 이다(앞 판은 그것이 이후 모든 run 의 비교를 껐다)"
_expect_text '그 측정을 읽지 못했다' "백업 — 그 거절이 비교 기준 축의 것이다"
_expect_no_text '첫 run' "백업 — 「첫 run」이라고 거짓으로 적지 않는다"
_bk_reset
_bk_bundle 20261201T064000-scheduled 1000 2
rm -f "$BK_ARCHIVE/20261201T064000-scheduled/manifest.json"
SHIM_PG_ROWS=500 _bk_live _run "$BK_SH" "${BK_FAIL_ARGS[@]}"
_expect_rc 10 "백업 — 직전 벌의 manifest 가 **없으면** 10 이다(부재와 손상이 같은 방향으로 간다)"
_bk_reset
_bk_bundle 20261201T064000-scheduled 1000 2
printf '{"schema":"bidvector-db-backup/1","measurements":{}}\n' > "$BK_ARCHIVE/20261201T064000-scheduled/manifest.json"
SHIM_PG_ROWS=500 _bk_live _run "$BK_SH" "${BK_FAIL_ARGS[@]}"
_expect_rc 10 "백업 — 직전 벌의 measurements.tables **부재**도 판정 불가(10)다(앞 판은 0 표·0 행으로 읽어 통과했다)"
# **진짜 첫 run 만 조용하다** — 정기 벌이 0 개일 때.
_bk_reset
_bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 0 "백업 — 정기 벌이 0 개인 **진짜 첫 run** 은 비교를 건너뛰고 성공한다"
_expect_text '진짜 첫 run' "백업 — 그 사실이 표지 줄에 남는다"

# **cr M-4 — staging 자리가 표지 줄에 드러난다.** 실패가 남긴 자리는 ① 보관 계수에서 빠지고 ② 정리의
# 후보도 아니고 ③ 다음 run 을 막지도 않는다 — 곧 조용한 디스크 누출이고 끝에서 기다리는 것이
# `--min-free-mb` 거절이다. 표지 줄이 그 수를 말한다.
# **시각을 고정한다 — 이 넷은 벽시계에 걸려 있었다**(verifier r2 H-1). 앞 판은 「앞 run 과 다음 run 이
# 같은 초에 떨어진다」를 가정했고 17.5 % 가 초를 넘겨 **CI 게이트가 흔들렸다**. 가짜 `date` 로 `STAMP`
# 를 박으면 셋째 run 의 기대값이 입력으로 정해진다.
BK_FIXED_STAMP=20261202T090000
_bk_reset
_bk_bundle 20261201T064000-scheduled 1000 2
SHIM_DATE_FIXED="$BK_FIXED_STAMP" SHIM_PG_RESTORE_FULL_RC=1 _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 9 "백업 — 전수 읽기가 어긋나면 9 다(staging 자리를 남긴다)"
if [ "$(_bk_staging_n)" = 1 ] && [ -d "$BK_ARCHIVE/.${BK_FIXED_STAMP}-scheduled.partial" ]; then
  _ok "백업 — 그 run 이 **고정한 시각의** staging 자리 하나를 남겼다(이름이 입력으로 정해진다)"
else
  _bad "백업 — 전수 읽기 실패 뒤 staging 자리가 $(_bk_staging_n) 개다(1 이어야 · 이름 .${BK_FIXED_STAMP}-scheduled.partial): $(_bk_names)"
fi
# **같은 `STAMP` 의 재실행은 「이미 있다」로 선다** — 덮어쓰지 않는다. 시각이 **입력**이라 결정적이다.
SHIM_DATE_FIXED="$BK_FIXED_STAMP" _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 3 "백업 — 같은 STAMP 로 다시 돌면 staging 자리 충돌로 선다(덮어쓰지 않는다)"
_expect_text 'staging 자리가 이미 있다' "백업 — 그 거절이 staging 충돌 축의 것이다"
# **정기 이름 충돌도 같은 자리에서 잰다** — staging 을 치우고 정기 벌만 그 이름으로 두면 둘째 단언이 선다.
rm -rf "${BK_ARCHIVE:?}/.${BK_FIXED_STAMP}-scheduled.partial"
_bk_bundle "${BK_FIXED_STAMP}-scheduled" 1000 2
SHIM_DATE_FIXED="$BK_FIXED_STAMP" _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 3 "백업 — 그 STAMP 의 **정기 벌**이 이미 있으면 선다(시계가 뒤로 감긴 자리)"
_expect_text '정기 벌이 이미 있다' "백업 — 그 거절이 정기 이름 충돌 축의 것이다"
# 잔존을 옛 시각 이름으로 두고 **다른 STAMP** 로 돌린다 — 표지 줄이 남은 staging 자리 수를 말한다.
_bk_reset
_bk_bundle 20261201T064000-scheduled 1000 2
install -d -m 0755 "$BK_ARCHIVE/.20261130T000000-scheduled.partial" \
  || _die "staging 잔존 fixture 를 만들지 못했다 — 판정 불가" 2
SHIM_DATE_FIXED="$BK_FIXED_STAMP" _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 0 "백업 — 옛 staging 잔존이 있어도 다음 run 은 선다(이름이 다르다)"
_expect_text 'staging 자리 1 개' "백업 — 표지 줄이 **남은 staging 자리 수**를 말한다(cr r1 M-4 — 조용한 디스크 누출을 드러낸다)"

# **cr M-5 의 퇴화 갈래** — 운영 컨테이너의 이미지 참조를 읽지 못하면 운영 컨테이너 안에서 읽고
# **그 사실을 표지 줄이 말한다**(거기서 멈추면 백업이 없는 날이 된다).
_bk_reset
BK_LIVE_IMAGE="" _bk_live _run "$BK_SH" "${BK_ARGS[@]}"
_expect_rc 0 "백업 — 이미지 참조를 읽지 못해도 뜬다(운영 컨테이너로 퇴화 — 멈추면 백업이 없는 날이다)"
_expect_log "docker exec -i ${PGC_FAKE-pgfake} pg_restore" "백업 — 그 갈래는 **그 컨테이너 id 로** 운영 컨테이너 안에서 읽는다(cr r2 L-5)"
_expect_text '퇴화' "백업 — 표지 줄이 그 자리를 말한다(runbook §8.7 알려진 제한)"

# **L-9 — `index` 대조의 꼴 증인.** 세 꼴 가운데 **둘째(`${BACKUP_DIR%/}/<이름>`)는 심링크 경화 뒤
# 도달할 수 없다**(인자와 실경로가 끝 슬래시 말고는 갈릴 수 없다) — 그래서 **걷었다**. 남은 둘을 잰다:
# ⓐ `index` 가 적은 글자 그대로 ⓑ 그 경로의 **실경로**(심링크를 지나 같은 벌을 가리키는 등재).
_bk_reset
_bk_bundle 20261126T064000-scheduled 1000 2
_bk_bundle 20261129T064000-scheduled 1000 2
_bk_bundle 20261130T064000-scheduled 1000 2
_bk_bundle 20261201T064000-scheduled 1000 2
ln -sfn "$BK_ARCHIVE" "$T/idx-link"
printf 'rel-viaLink %s\n' "$T/idx-link/20261126T064000-scheduled" >> "$BK_INDEX"
_bk_prune_reject 'index 가 **심링크를 지나** 그 벌을 등재했다' 3 20261126T064000-scheduled
_expect_text 'index 에 등재돼' "백업 정리 — 그 거절이 index 축의 것이다(실경로 꼴 — L-9 의 무증인 하나를 닫는다)"
rm -f "$T/idx-link"

# **M-6 — 종료 코드 번역의 단사성과 runbook 표 등식.** 앞 판의 등식은 「db-backup 집합과 교집합 0」만
# 봤고, 그래서 `2` 의 번역을 `6` → `5`(측정 실패와 **같은 수**)로 바꾼 변이가 초록이었다.
bk_src=tools/prod-backup.sh
bk_out_n="$(sed -n '/^_bk_translate()/,/^}/p' "$bk_src" | sed -n 's/.*_die "[^"]*" \([0-9]\+\).*/\1/p' | command grep -c '' || true)"
bk_out_u="$(sed -n '/^_bk_translate()/,/^}/p' "$bk_src" | sed -n 's/.*_die "[^"]*" \([0-9]\+\).*/\1/p' | LC_ALL=C sort -u | command grep -c '' || true)"
if [ "$bk_out_n" -ge 4 ] && [ "$bk_out_n" = "$bk_out_u" ]; then
  _ok "백업 — 번역해 내는 값이 서로 **다르다**(${bk_out_n} 가지 · 중복 0) — 뜻이 다른 둘이 같은 수로 만나지 않는다"
else
  _bad "백업 — 번역 출력에 중복이 있다(${bk_out_n} 개 중 서로 다른 것 ${bk_out_u}) — 뜻이 다른 둘이 같은 수로 만난다(경보가 엉뚱한 자리를 가리킨다)"
fi
# **복원 점검과 보관 정리가 같은 파일을 잠근다**(cr r1 M-1 의 처방). `tools/prod-env.sh` 가 무접촉이라
# 상수를 그쪽으로 뽑지 않았으므로, **두 리터럴이 같은 파일을 가리키는지**를 여기서 잰다.
bk_lockname="$(sed -n 's/^BK_RESTORE_CHECK_LOCK_NAME=\(.*\)$/\1/p' tools/prod-backup.sh || true)"
rc_lockproj="$(sed -n 's/^RC_LOCK_PROJ=\(.*\)$/\1/p' tools/prod-restore-check.sh || true)"
if [ -n "$bk_lockname" ] && [ -n "$rc_lockproj" ] && [ "$bk_lockname" = "prod.${rc_lockproj}.lock" ]; then
  _ok "복원 점검과 보관 정리가 **같은 잠금 파일**을 가리킨다(${bk_lockname}) — 읽는 중인 벌을 정리가 지우는 길이 그 등식에 달렸다"
else
  _bad "두 잠금 리터럴이 같은 파일을 가리키지 않는다 — 백업 쪽[${bk_lockname:-?}] · 복원 점검 쪽[prod.${rc_lockproj:-?}.lock]. 한쪽만 고치면 서로 배제가 조용히 사라진다"
fi
unset bk_lockname rc_lockproj
_bk_reset

echo "== M17/17J 복원 점검 스크립트 — 이미지 참조 네 갈래 · 사본 격리 · 치움"
# §8.1 의 일곱 줄을 스크립트로 옮긴 자리다(D-6). 산문 안에서는 가드가 **줄 문자열 등식**만 잡았고,
# 그 블록은 네 라운드 동안 셸 의미론에서 매번 새 구멍을 냈다. 여기서는 **가짜 `docker` 앞에서 실행**한다.
RC_BUNDLE="$BK_ARCHIVE/$BK_PRE_B"
RC_ARGS=(--backup-dir "$RC_BUNDLE" --project "$PROJ")
RC_PIN='postgres:16.4@sha256:1111111111111111111111111111111111111111111111111111111111111111'
RC_PIN2='postgres:16.4@sha256:2222222222222222222222222222222222222222222222222222222222222222'
# compose 의 postgres 핀을 담은 config fixture 셋(C·D·보간 꼴).
jq --arg i "$RC_PIN2" '.services.postgres.image = $i' "$T/cfg.json" > "$T/cfg-pg.json" \
  || _die "복원 점검 cfg fixture 를 만들지 못했다 — 판정 불가" 2
jq '.services.postgres.image = "postgres:16.4"' "$T/cfg.json" > "$T/cfg-pg-tag.json" \
  || _die "복원 점검 cfg fixture 를 만들지 못했다 — 판정 불가" 2
jq --arg i '${PG_IMAGE:-postgres:16.4@sha256:3333333333333333333333333333333333333333333333333333333333333333}' \
  '.services.postgres.image = $i' "$T/cfg.json" > "$T/cfg-pg-interp.json" \
  || _die "복원 점검 cfg fixture 를 만들지 못했다 — 판정 불가" 2
jq '.services.postgres.image = "postgres:16.4@sha256:"' "$T/cfg.json" > "$T/cfg-pg-empty.json" \
  || _die "복원 점검 cfg fixture 를 만들지 못했다 — 판정 불가" 2
# 사본 이름이 **비어 있는** 평상 환경(치움이 지울 것이 없다) — 라벨 조회가 비-0 이다.
# **환경 변수 접두는 함수 호출에도 그 호출 동안만 산다**(bash 비-POSIX 모드 — 실측). 그래서 호출마다
# `RC_*` 를 접두로 주면 다음 호출로 새지 않는다.
# `${RC_LABEL_RC-1}` — **`:-` 가 아니다.** 「라벨 조회가 **성공**한다(그 이름의 컨테이너가 있다)」는
# 빈 값으로 표현되므로, `:-` 를 쓰면 그 갈래가 조용히 기본값 1 로 접혀 두 단언이 공허해진다(실측).
# **r2(cr L-2)**: 라벨 조회 앞에 **존재** 조회가 생겼다. 그 둘은 「그 이름의 컨테이너가 있는가」라는
# 같은 사실을 묻으므로 **같은 스위치**를 쓴다 — 그러지 않으면 앞 call site 들의 뜻이 조용히 갈린다.
_rc_run() { SHIM_TYPED_INSPECT_RC="${RC_LABEL_RC-1}" \
            SHIM_LABEL_INSPECT_RC="${RC_LABEL_RC-1}" SHIM_INSPECT_LABEL="${RC_LABEL:-}" \
            SHIM_COMPOSE_PS_ID="${RC_PS_ID-pgfake}" SHIM_COMPOSE_PS_ALL_ONLY="${RC_PS_ALL_ONLY:-}" \
            SHIM_INSPECT_IMAGE="${RC_IMAGE:-}" SHIM_IMAGE_INSPECT_RC="${RC_IMAGE_RC:-}" \
            SHIM_CONFIG_FILE="${RC_CFG:-$T/cfg-pg.json}" SHIM_DOCKER_ROOT="${RC_DOCKER_ROOT-$T}" \
            _run "$RC_SH" "${RC_ARGS[@]}"; }
# A — 운영 postgres 가 **도는 중**. 그 컨테이너의 참조를 쓴다.
RC_IMAGE="$RC_PIN" RC_PS_ALL_ONLY="" _rc_run
_expect_text "$RC_PIN" "복원 점검 A(도는 중) — 운영 컨테이너의 digest 핀을 고른다"
_expect_text '복원 점검을 시작한다' "복원 점검 A — 복원 줄까지 갔다(db-restore 를 불렀다)"
# B — **멈춤**. `ps -q` 는 숨기고 `ps -aq` 만 본다 — 그 비대칭이 §8.1 의 B 갈래다.
RC_IMAGE="$RC_PIN" RC_PS_ALL_ONLY=1 _rc_run
_expect_text "$RC_PIN" "복원 점검 B(멈춤) — ps -aq 로 멈춘 컨테이너까지 보고 같은 핀을 고른다"
_expect_no_text "$RC_PIN2" "복원 점검 B — compose 쪽으로 퇴화하지 않았다(컨테이너 참조가 이긴다)"
# C — 컨테이너가 **아예 없다**. 반입 트리의 compose 핀을 **구조로** 읽는다.
RC_PS_ID="" RC_CFG="$T/cfg-pg.json" _rc_run
_expect_text "$RC_PIN2" "복원 점검 C(컨테이너 없음) — 반입 트리 compose 의 postgres digest 핀을 읽는다"
_expect_log 'docker compose .*config' "복원 점검 C — 그 값을 구조(config --format json)로 읽었다"
# C' — 17G L-3: 운영 컨테이너의 참조가 **태그뿐**이면 D 로 바로 가지 않고 compose 핀으로 퇴화한다.
RC_IMAGE='postgres:16.4' RC_CFG="$T/cfg-pg.json" _rc_run
_expect_text "$RC_PIN2" "복원 점검 — 컨테이너 참조가 태그뿐이면 compose 핀으로 퇴화한다(17G L-3)"
# D — 둘 다 없다. **복원을 시작하지 않는다.**
_rc_d() { # <이름> — exit 3 이고 복원 줄이 돌지 않았다
  _expect_rc 3 "복원 점검 D(${1}) — 복원을 시작하지 않는다"
  _expect_no_text '복원 점검을 시작한다' "복원 점검 D(${1}) — db-restore 를 부르지 않았다"
  _expect_no_log 'docker run' "복원 점검 D(${1}) — 컨테이너를 만들지 않았다"
}
RC_PS_ID="" RC_CFG="$T/cfg-pg-tag.json" _rc_run
_rc_d '태그만'
RC_PS_ID="" RC_CFG="$T/cfg.json" _rc_run
_rc_d 'compose 에 postgres image 가 없다'
RC_PS_ID="" RC_CFG="$T/cfg-pg-empty.json" _rc_run
_rc_d '빈 digest(@sha256: 뒤가 없다)'
RC_PS_ID="" RC_CFG="$T/cfg-pg-interp.json" _rc_run
_rc_d '보간 꼴 — 문자 그대로의 ${…}'
_expect_text '보간' "복원 점검 D(보간 꼴) — 문면이 그 사유를 가리킨다(17G L-1)"
RC_IMAGE="" RC_IMAGE_RC=1 RC_PS_ID=pgfake RC_CFG="$T/cfg-pg-tag.json" _rc_run
_rc_d '컨테이너 조회가 실패하고 compose 핀도 없다'
# 사본 격리 — 그 이름을 **남의 컨테이너**가 쥐고 있으면 손대지 않는다.
RC_IMAGE="$RC_PIN" RC_LABEL_RC="" RC_LABEL="" _rc_run
_expect_rc 9 "복원 점검 — 사본 이름에 리허설 라벨이 **없는** 컨테이너가 있으면 손대지 않는다(9)"
_expect_no_log 'docker rm' "복원 점검 — 그 갈래는 아무것도 지우지 않는다"
_expect_no_log 'docker inspect .*Config.Image' "복원 점검 — 그 거절이 이미지 조회 앞에서 끝난다"
# 라벨이 **있으면** 조건부로 치운다(앞 시도가 실패로 멈춘 자리).
RC_IMAGE="$RC_PIN" RC_LABEL_RC="" RC_LABEL='restore-check-20261201T000000-1' _rc_run
_expect_log 'docker rm -f -v bv-restore-check' "복원 점검 — 리허설 라벨이 **있는** 잔존은 치우고 이어 간다"
_expect_text "$RC_PIN" "복원 점검 — 치운 뒤 같은 핀으로 복원을 시작한다"
# **있는데 라벨을 읽지 못했다** — 남의 것일 수 있으므로 `9` 다(code-review r2 L-2). 앞 판은 라벨
# 템플릿의 터짐(`.Config.Labels` 가 `null` 인 컨테이너)을 「그 이름이 비었다」로 읽고 **지나갔다**.
RC_IMAGE="$RC_PIN" RC_LABEL_RC="" SHIM_LABELS_RC=1 _rc_run
_expect_rc 9 "복원 점검 — 이름을 쥔 컨테이너가 **있는데 라벨을 읽지 못하면** 9 다(지나가지 않는다)"
_expect_text '라벨을 읽지 못했다' "복원 점검 — 그 거절이 **라벨 조회 실패** 축의 것이다"
_expect_no_log 'docker rm' "복원 점검 — 그 갈래는 아무것도 지우지 않는다"
# **다른 라벨만 있는 객체**(verifier r3 M-a). 앞 판의 가짜는 라벨 없는 컨테이너를 `null` 로만 냈고
# 진짜 「남의 컨테이너」는 대개 **다른 키가 든 객체**다(compose 라벨 등). 그 갈래는 **파괴 경로**다 —
# 결측 기본값을 빈 문자열이 아닌 값으로 바꾼 변이(M5)가 1313/0 **초록**이면서 같은 입력에서
# `docker rm -f -v` 를 **한 번 치고 진행**했다. 두 꼴(다른 키만 · 빈 객체)을 함께 잰다.
for rc_lbl_json in '{"com.docker.compose.project":"someone"}' '{}' '{"a":"1","b":"2"}'; do
  RC_IMAGE="$RC_PIN" RC_LABEL_RC="" SHIM_LABELS_JSON="$rc_lbl_json" _rc_run
  _expect_rc 9 "복원 점검 — 라벨 객체에 **리허설 키가 없으면** 9 다(남의 것이다 · ${rc_lbl_json})"
  _expect_no_log 'docker rm' "복원 점검 — 그 갈래는 **아무것도 지우지 않는다**(${rc_lbl_json})"
  _expect_text '리허설 라벨이 없는' "복원 점검 — 그 거절이 라벨 **부재** 축의 것이다(${rc_lbl_json})"
done
unset rc_lbl_json
# **음성 대조** — 같은 자리에 리허설 키가 **있으면** 치우고 진행한다(위 셋이 「키 부재」 축임을 센다).
RC_IMAGE="$RC_PIN" RC_LABEL_RC="" SHIM_LABELS_JSON='{"a":"1","bidvector.rehearsal":"restore-check-20261201T000000-1"}' _rc_run
_expect_log 'docker rm -f -v bv-restore-check' "복원 점검 — 같은 객체에 리허설 키가 **있으면** 치운다(음성 대조)"
# **치우려 했는데 실패하고 아직 있다** — 그때만 선다(code-review r2 L-3).
RC_IMAGE="$RC_PIN" RC_LABEL_RC="" RC_LABEL='restore-check-20261201T000000-1' SHIM_RM_RC=1 _rc_run
_expect_rc 3 "복원 점검 — 잔존을 치우지 못하고 **아직 있으면** 3 이다"
_expect_text '아직 있다' "복원 점검 — 그 문면이 「이미 치워진 것을 치우라」가 아니다"
# 끝 치움은 **라벨로** 고른다 — 이름이 아니다.
RC_IMAGE="$RC_PIN" SHIM_PS_LABEL_HIT=cafed00d _rc_run
_expect_log 'docker ps .*label=bidvector.rehearsal=' "복원 점검 — 끝 치움이 대상을 라벨로 고른다(남의 동명 컨테이너를 지우지 않는다)"

# ── verifier r1 M-4 — 복원 점검의 종료 코드 표를 **실행으로** 잠근다 ──────────────
# 앞 판의 단언은 「db-restore 를 불렀다」에서 멈췄고, 그 뒤의 0/4/5/6/7/8/10 을 **하나도 실행하지
# 않았다** — 그래서 복원 실패의 번역을 `0` 으로 바꾼 변이와 판정 줄 앵커를 느슨하게 한 변이가 둘 다
# 초록이었다. 이 스크립트는 「17K 가 문면을 파싱하지 않아도 되게 코드로 가른다」고 적는데 정작 그
# 코드가 무증인이었다.
#
# 복원 점검은 `./tools/db-restore.sh` 를 **경로로** 부른다(저장소의 그 파일은 이 slice 에서 무접촉이다).
# 그래서 **가짜 트리**를 쓴다 — 위 `_mk_fake_tree` 가 지은 `$T/rc-tree` 다. 그 트리의 `tools/*` 와
# `docker/*` 는 저장소 파일을 가리키는 **심링크**이고(바이트 동일이 자명하다), 실제 파일은 둘뿐이다:
# 잠금 자리 한 줄만 바꾼 `prod-env.sh` **사본**과 **가짜 `db-restore.sh`**. 잠금 자리가 가드 전용이라
# **run 전용 잠금 이름 치환은 더 이상 없다**(그 치환은 공유 고정 파일을 쓰던 앞 판의 처방이었다).
# **`cp` 를 쓰지 않는다** — `cp` 는 심링크를 **따라가 저장소 파일을 덮어쓴다**(앞 판이 그 꼴이었다 —
# 수정 라운드 2 에 잡았다. 사본을 만드는 리다이렉션 앞에 `rm -f` 를 두는 것이 같은 축의 겹이다).
# 판정 줄은 **저장소의 `db-restore.sh` 에서 뽑는다** — 손으로 적으면 그 파일의 문면이 바뀌는 날
# 단언이 조용히 거짓이 된다. 변수 자리는 그럴듯한 값으로 채운다.
DR_LINE_OK="$(sed -n 's/.*echo "db-restore: \$DATABASE \(복원 완료 — 측정 ${MEASUREMENTS}가지 전부 일치\)".*/db-restore: restore_check \1/p' tools/db-restore.sh | head -n1 | sed 's/\${MEASUREMENTS}/10/')"
DR_LINE_NA="$(sed -n 's/.*echo "db-restore: \$DATABASE \(복원 완료 — 측정 ${MEASUREMENTS}가지 일치\. 표 내용 지문은 재지 않았다\).*/db-restore: restore_check \1 — 생략/p' tools/db-restore.sh | head -n1 | sed 's/\${MEASUREMENTS}/10/')"
if [ -n "$DR_LINE_OK" ] && [ -n "$DR_LINE_NA" ]; then
  _ok "복원 점검 — 판정 줄 둘을 db-restore.sh 에서 뽑았다(손으로 적지 않는다)"
else
  _bad "복원 점검 — 판정 줄을 db-restore.sh 에서 뽑지 못했다(일치[${DR_LINE_OK}] · 비교 불가[${DR_LINE_NA}]) — 그 파일의 문면이 바뀌었으면 이 추출과 래퍼의 두 가지를 함께 고친다"
fi
# **cr r1 O-3 — 두 문면의 교집합이 0 이다.** 래퍼는 끝 줄에서 「전부 일치」를 먼저 찾는다. 비교 불가
# 쪽 문면에 그 글자가 한 번 들어오는 날 **첫 분기가 이겨 `0`** 이 되고, 재지 않은 축이 「성하다」로
# 읽힌다. 실제 두 문면으로 잰다 — 앵커 둘을 래퍼에서 뽑아 양쪽에 교차로 맞댄다.
# **추출의 줄 수를 먼저 단언한다**(code-review r2 L-6). 이 추출은 `case` 의 **1·2 번째 가지**를
# 집는다 — 가지가 셋이 되거나 순서가 바뀌면 조용히 **다른 쌍**을 잰다. 닫으려던 것은 「앵커가 두
# 문면을 가른다」이고 「1·2 번째가 그렇다」가 아니므로, 쌍의 **수**를 그 자리에서 잠근다.
RC_ANCHOR_ALL="$(sed -n 's/^  \*"\(.*\)"\*)$/\1/p' tools/prod-restore-check.sh || true)"
RC_ANCHOR_N="$(printf '%s\n' "$RC_ANCHOR_ALL" | command grep -c . || true)"
if [ "$RC_ANCHOR_N" = 2 ]; then
  _ok "복원 점검 — 판정 앵커 가지가 **정확히 둘**이다(아래 교차 대조가 그 둘을 잰다)"
else
  _bad "복원 점검 — 판정 앵커 가지가 ${RC_ANCHOR_N} 개다(2 이어야) — 위치로 집는 아래 대조가 **다른 쌍**을 잰다"
fi
RC_ANCHOR_OK="$(printf '%s\n' "$RC_ANCHOR_ALL" | sed -n 1p)"
RC_ANCHOR_NA="$(printf '%s\n' "$RC_ANCHOR_ALL" | sed -n 2p)"
if [ -n "$RC_ANCHOR_OK" ] && [ -n "$RC_ANCHOR_NA" ] \
   && case "$DR_LINE_OK" in *"$RC_ANCHOR_OK"*) true ;; *) false ;; esac \
   && case "$DR_LINE_OK" in *"$RC_ANCHOR_NA"*) false ;; *) true ;; esac \
   && case "$DR_LINE_NA" in *"$RC_ANCHOR_NA"*) true ;; *) false ;; esac \
   && case "$DR_LINE_NA" in *"$RC_ANCHOR_OK"*) false ;; *) true ;; esac; then
  _ok "복원 점검 — 판정 앵커 둘의 교집합이 0 이다(각 문면이 자기 앵커에만 맞는다 · cr r1 O-3) — 「전부」가 비교 불가 문면에 들어오는 날 여기서 선다"
else
  _bad "복원 점검 — 판정 앵커가 두 문면을 가르지 못한다(일치 앵커[${RC_ANCHOR_OK:-?}] · 비교 불가 앵커[${RC_ANCHOR_NA:-?}]) — 한 문면이 둘 다에 맞으면 **첫 분기가 이겨** 재지 않은 축이 「성하다」로 읽힌다"
fi
# 가짜 트리에서 돌리는 환경 — 사본 이름은 비었고(라벨 조회 비-0) 이미지는 digest 핀이다.
_rct_run() { # <FAKE_DR_RC> <FAKE_DR_LAST>
  FAKE_DR_RC="$1" FAKE_DR_LAST="$2" FAKE_DR_OUT="db-restore: (가짜) 복원 중" \
  SHIM_TYPED_INSPECT_RC=1 \
  SHIM_LABEL_INSPECT_RC=1 SHIM_COMPOSE_PS_ID=pgfake SHIM_INSPECT_IMAGE="$RC_PIN" \
  SHIM_DOCKER_ROOT="$T" SHIM_CONFIG_FILE="$T/cfg-pg.json" \
    _run "$RC_SH" "${RC_ARGS[@]}"
}
_rct_case() { # <이름> <FAKE_DR_RC> <FAKE_DR_LAST> <기대 코드>
  _rct_run "$2" "$3"
  _expect_rc "$4" "복원 점검 — ${1}: 코드 ${4} 로 낸다(실행으로 잰다)"
}
_rct_case 'db-restore 0 + 「전부 일치」'        0 "$DR_LINE_OK" 0
_rct_case 'db-restore 0 + 「재지 않았다」'      0 "$DR_LINE_NA" 4
_rct_case 'db-restore 0 + 모르는 끝 줄'        0 'db-restore: 무슨 말인지 모른다' 10
_rct_case 'db-restore 1(복원 실패·등식 어긋남)' 1 '' 5
_rct_case 'db-restore 2(도구 부재)'            2 '' 6
_rct_case 'db-restore 3(대상 오류)'            3 '' 7
_rct_case 'db-restore 4(비교 불가를 직접 냄)'   4 '' 4
_rct_case 'db-restore 9(규약 밖)'              9 '' 8
# **도는 사본은 지우지 않는다**(code-review r1 H-1 — 차단이었다). 라벨이 있고 `.State.Running` 이
# `true` 인 갈래. 앞 판의 가짜는 **멈춘 사본만** 흉내 냈으므로 이 축이 미측정이었다.
FAKE_DR_RC=0 FAKE_DR_LAST="$DR_LINE_OK" \
SHIM_LABEL_INSPECT_RC="" SHIM_INSPECT_LABEL='restore-check-20261201T000000-1' SHIM_COPY_RUNNING=true \
SHIM_COMPOSE_PS_ID=pgfake SHIM_INSPECT_IMAGE="$RC_PIN" SHIM_DOCKER_ROOT="$T" SHIM_CONFIG_FILE="$T/cfg-pg.json" \
  _run "$RC_SH" "${RC_ARGS[@]}"
_expect_rc 11 "복원 점검 — 사본 이름의 리허설 컨테이너가 **지금 돌고 있으면** 11 이다(지우지 않는다)"
_expect_no_log 'docker rm' "복원 점검 — 그 갈래는 **아무것도 지우지 않는다**(지우면 그쪽이 성한 백업에 거짓 「복원 실패」를 낸다)"
_expect_no_text '복원 점검을 시작한다' "복원 점검 — 그 거절이 복원 앞에서 끝난다(도는 사본 축)"
# **멈춘 사본은 치운다** — 같은 라벨 갈래에서 `.State.Running` 만 다르다(음성 대조의 짝).
FAKE_DR_RC=0 FAKE_DR_LAST="$DR_LINE_OK" \
SHIM_LABEL_INSPECT_RC="" SHIM_INSPECT_LABEL='restore-check-20261201T000000-1' SHIM_COPY_RUNNING=false \
SHIM_COMPOSE_PS_ID=pgfake SHIM_INSPECT_IMAGE="$RC_PIN" SHIM_DOCKER_ROOT="$T" SHIM_CONFIG_FILE="$T/cfg-pg.json" \
  _run "$RC_SH" "${RC_ARGS[@]}"
_expect_rc 0 "복원 점검 — **멈춘** 리허설 사본은 치우고 이어 간다(라벨 값이 아니라 존재로 가른다)"
_expect_log 'docker rm -f -v bv-restore-check' "복원 점검 — 그 갈래는 이름으로 치운다(라벨을 확인한 뒤)"
# **잠금은 잔존 치움보다 앞이다**(verifier r2 L-2 — 변이 N5 가 초록이었다). 치울 **대상이 있는**
# 환경에서 잠금이 바쁘면, 그 run 은 `2` 로 미루고 **아무것도 지우지 않아야** 한다. 자리가 뒤면 남의
# run 이 쓰는 사본을 먼저 지운 뒤에 미룬다 — 그쪽이 성한 백업에 거짓 「복원 실패」를 낸다.
FAKE_DR_RC=0 FAKE_DR_LAST="$DR_LINE_OK" SHIM_FLOCK_RC="$_PROD_LOCK_BUSY_CODE" \
SHIM_LABEL_INSPECT_RC="" SHIM_INSPECT_LABEL='restore-check-20261201T000000-1' SHIM_COPY_RUNNING=false \
SHIM_COMPOSE_PS_ID=pgfake SHIM_INSPECT_IMAGE="$RC_PIN" SHIM_DOCKER_ROOT="$T" SHIM_CONFIG_FILE="$T/cfg-pg.json" \
  _run "$RC_SH" "${RC_ARGS[@]}"
_expect_rc 2 "복원 점검 — 치울 잔존이 **있어도** 잠금이 바쁘면 먼저 미룬다(2)"
_expect_no_log 'docker rm' "복원 점검 — 미룬 run 은 **남의 사본을 지우지 않는다**(잠금이 치움보다 앞이다 — vr r2 L-2)"
_expect_no_log 'docker inspect' "복원 점검 — 그 미룸이 **조회 앞에서** 끝난다(자리가 잠금 뒤면 조회가 로그에 남는다)"
# **잠금 경합은 미룸(2)이다** — 복원 점검끼리, 그리고 보관 정리와 서로 배제한다(cr r1 H-1·M-1 의 뿌리).
FAKE_DR_RC=0 FAKE_DR_LAST="$DR_LINE_OK" SHIM_FLOCK_RC="$_PROD_LOCK_BUSY_CODE" \
SHIM_LABEL_INSPECT_RC=1 SHIM_COMPOSE_PS_ID=pgfake SHIM_INSPECT_IMAGE="$RC_PIN" \
SHIM_DOCKER_ROOT="$T" SHIM_CONFIG_FILE="$T/cfg-pg.json" \
  _run "$RC_SH" "${RC_ARGS[@]}"
_expect_rc 2 "복원 점검 — 잠금 경합은 **미룸(2)** 이다(다른 복원 점검이나 보관 정리가 돈다)"
_expect_no_text '복원 점검을 시작한다' "복원 점검 — 미룬 run 은 복원을 시작하지 않는다"
FAKE_DR_RC=0 FAKE_DR_LAST="$DR_LINE_OK" SHIM_FLOCK_RC=1 \
SHIM_LABEL_INSPECT_RC=1 SHIM_COMPOSE_PS_ID=pgfake SHIM_INSPECT_IMAGE="$RC_PIN" \
SHIM_DOCKER_ROOT="$T" SHIM_CONFIG_FILE="$T/cfg-pg.json" \
  _run "$RC_SH" "${RC_ARGS[@]}"
_expect_rc 3 "복원 점검 — 잠금 **자리**가 어긋난 것은 전제 실패(3)다(미룸과 가른다)"
# **잘린 digest 는 D 다**(cr r1 L-5). 앞 판의 `*@sha256:?*` 는 한 글자도 받아, `docker run` 의
# 「대상 컨테이너를 만들지 못했다」(그 스크립트의 1 → 래퍼의 5)라는 **원인을 가리키지 않는 문면**으로
# 끝났다. 이제 64 자 hex 를 요구한다.
jq '.services.postgres.image = "postgres:16.4@sha256:abc123"' "$T/cfg.json" > "$T/cfg-pg-short.json" \
  || _die "잘린 digest fixture 를 만들지 못했다 — 판정 불가" 2
RC_PS_ID="" RC_CFG="$T/cfg-pg-short.json" _rc_run
_rc_d '잘린 digest(64 자가 아니다)'
unset DR_LINE_OK DR_LINE_NA RC_ANCHOR_OK RC_ANCHOR_NA RC_ANCHOR_ALL RC_ANCHOR_N
_run "$RC_SH" --backup-dir "$T/no-such-bundle"
_expect_rc 3 "복원 점검 — 백업 디렉터리가 없으면 거절한다"
_run "$RC_SH" --backup-dir
_expect_rc 3 "복원 점검 — 값 없는 플래그는 전제 실패(3)다"
_run "$RC_SH" --what-is-this 1
_expect_rc 3 "복원 점검 — 알 수 없는 인자는 전제 실패(3)다"
# 여유 공간 — 복원본은 덤프의 여러 배다. 희소 파일로 큰 덤프를 흉내 낸다(디스크를 쓰지 않는다).
install -d -m 0755 "$T/big-bundle" || _die "큰 덤프 fixture 를 만들지 못했다 — 판정 불가" 2
: > "$T/big-bundle/roles.sql"
printf '{"schema":"bidvector-db-backup/1","measurements":{"tables":{}}}\n' > "$T/big-bundle/manifest.json"
truncate -s 400G "$T/big-bundle/db.dump" || _die "희소 파일을 만들지 못했다 — 판정 불가" 2
RC_ARGS_SAVE=("${RC_ARGS[@]}")
RC_ARGS=(--backup-dir "$T/big-bundle" --project "$PROJ")
RC_IMAGE="$RC_PIN" _rc_run
_expect_rc 3 "복원 점검 — 복원본이 들어갈 여유가 없으면 시작하지 않는다(복원본은 덤프의 여러 배다)"
_expect_text '여유가 없다' "복원 점검 — 그 거절이 **여유 공간 축**의 것이다(공허한 3 을 가른다)"
_expect_no_text '복원 점검을 시작한다' "복원 점검 — 그 거절이 복원 앞에서 끝난다(여유 공간 축)"
_expect_no_log 'docker run' "복원 점검 — 그 거절이 컨테이너 생성 앞에서 끝난다"
RC_ARGS=("${RC_ARGS_SAVE[@]}")
rm -f "$T/big-bundle/db.dump"
# **여유를 재는 자리를 docker 에게 묻는다** — 그 값을 읽지 못하면 판정 불가다(경로를 지어내면 데이터
# root 를 옮긴 host 에서 조용히 다른 파일 시스템을 잰다).
RC_IMAGE="$RC_PIN" RC_DOCKER_ROOT="" _rc_run
_expect_rc 3 "복원 점검 — docker 데이터 root 를 읽지 못하면 시작하지 않는다"
_expect_no_text '복원 점검을 시작한다' "복원 점검 — 그 거절이 복원 앞에서 끝난다(데이터 root 축)"
unset RC_IMAGE RC_IMAGE_RC RC_PS_ID RC_PS_ALL_ONLY RC_CFG RC_LABEL RC_LABEL_RC RC_DOCKER_ROOT RC_ARGS_SAVE
export SHIM_CONFIG_FILE="$T/cfg.json" SHIM_PS_LABEL_HIT=""
unset bk_left bk_missing bk_src dbb_codes bk_case bk_out bk_overlap bk_rm_n bk_guard_n BK_SCHED_RE bk_re_bad BK_FAIL_ARGS

echo "== runbook — ExecStopPost 가 조건 없이 돌지 않는가"
# 문서에는 구조 술어가 없다 — 이 단언은 **텍스트 술어**다(unit 예시가 있는 층이 문서뿐이다). 조건 없는
# `ExecStopPost=…docker rm -f <고정 이름>` 은 수동 run 이 도는 중에 타이머가 발화하면(그 run 은 잠금에서
# exit 3) **남의 컨테이너**를 지운다.
#
# **글자 하나가 아니라 조건식 전문을 잠근다**(v r2 F-1): 조항 넷(성공 건너뜀 · `exit 3` 건너뜀 ·
# **`exit 4` 건너뜀** · 그 뒤의 `docker rm -f <…-app-run-sweep>`)과 **`$$` 형태**까지 본다.
# `SERVICE_RESULT` 글자만 보던 앞 판은 「`|| [ "$$EXIT_STATUS" = 3 ]` 삭제」와
# 「`${SERVICE_RESULT}`(systemd 가 미리 빈 값으로 펼친다)」가 둘 다 초록이었다 — exit 3 조항은
# v M-1 시나리오를 막는 바로 그 조항이다. **`4` 조항은 M15/15M 이 더했다**: 미룸은 자기 일회
# 컨테이너를 띄우지도 않으므로(위 `_expect_no_log ' run '`) 지울 것이 없고, 조건이 없으면 그때도
# 돌아 **남의 컨테이너**를 지운다(exit 3 조항과 같은 사유).
#
# **M15/15Q — 러너가 셋이 됐다**(훑기·평가 커밋·relay). 이름 하나를 박던 꼬리를 `-app-run-<이름>` 으로
# 넓히고 **개수 등식은 그대로** 둔다 — 새 unit 이 조건 없는 줄을 들고 들어오면 그 등식이 깨진다.
# 러너 이름 집합도 함께 센다(꼬리를 `.*` 로 열면 아무 이름이나 통과해 등식이 공허해진다).
RB=docs/runbook/m7-7f-production.md

# ── M17/17J — runbook 을 읽는 단언 둘(여기부터 `RB` 가 있다) ───────────────────
# runbook §8.7 표의 코드 집합 == 이 래퍼가 낼 수 있는 코드 집합.
#
# **추출을 절 경계로 묶는다**(M17/17K). 앞 판의 범위는 `/^#### 종료 코드$/,/^#### 활성화/` 였고,
# 그것은 **문서에 그 소제목이 하나뿐**이라는 전제에 기대고 있었다 — §9.6 이 같은 소제목을 들고
# 들어오자 그 범위가 **둘째 자리에서 다시 열려 끝 `#### 활성화` 가 없어 문서 끝까지** 갔고, 뒤 절들의
# 표에서 코드를 주워 집합이 어긋났다(실측: 표에 `1` 이 생겼다 — 그 수는 §8.7 표에 없다).
# 꼴을 더 열거하는 처방(`종료 코드$` 를 `종료 코드` 로 넓히기 따위)은 같은 자리를 다시 연다.
# **그 절의 몸통을 먼저 잘라** 그 안에서 표를 읽는다 — 다음 `### ` 또는 `## ` 가 경계다.
# 머리말은 **축어 접두**로 찾는다(정규식이 아니다 — `awk` 의 `~` 에 `\.` 를 넘기면 경고가 나고 그
# 점이 아무 글자나 받는다). 끝 경계는 다음 `## `·`### ` 머리말이다.
_rb_section() { # <절 머리말의 축어 접두> [<runbook 파일 — 기본 $RB>] — 그 절의 몸통만
  # **파일을 인자로 받는다**(M17/17E) — 탈퇴 파기 절은 보존 runbook 에 산다. 사본 helper 를
  # 두지 않고 기본값만 `$RB` 로 두어 기존 호출자는 그대로다.
  awk -v pat="$1" '
    index($0, pat) == 1 { inb = 1; next }
    inb && /^#{2,3} / { inb = 0 }
    inb' "${2:-$RB}"
}
_rb_code_table() { # <절 머리말의 축어 접두> [<runbook 파일>] — 그 절의 「종료 코드」 표가 든 코드 집합
  _rb_section "$1" "${2:-$RB}" | sed -n '/^#### 종료 코드/,/^#### /p' \
    | sed -n 's/^| `\([0-9]*\)` |.*/\1/p' | LC_ALL=C sort -u | tr '\n' ' '
}
bk_src=tools/prod-backup.sh
bk_tbl="$(_rb_code_table '### 8.7 ' || true)"
# **`4` 의 출처는 `_die` 리터럴이 아니다** — 잠금 갈래가 `_deferred_or_precondition` 의 `echo` 로 낸다.
# 그 함수의 수까지 모아야 집합이 닫힌다(이 등식이 그 사실을 잡았다).
bk_code="$(printf '0\n'
  sed -n 's/.*_die "[^"]*" \([0-9]\+\).*/\1/p' "$bk_src"
  sed -n '/^_deferred_or_precondition()/s/[^0-9]/ /gp' "$bk_src" | tr ' ' '\n')"
bk_code="$(printf '%s\n' "$bk_code" | command grep -v '^$' | LC_ALL=C sort -u | tr '\n' ' ')"
if [ -n "$bk_tbl" ] && [ "$bk_tbl" = "$bk_code" ]; then
  _ok "백업 — runbook §8.7 표의 코드 집합이 래퍼가 낼 수 있는 집합과 같다(${bk_code})"
else
  _bad "백업 — runbook §8.7 표의 코드 집합과 래퍼의 집합이 다르다: 표[${bk_tbl}] · 래퍼[${bk_code}] — 코드를 더했으면 표를 함께 고친다"
fi
unset bk_src bk_tbl bk_code bk_out_n bk_out_u bk_before

# ── M17/17E — 탈퇴 파기 래퍼의 세 갈래 등식 ───────────────────────────────────
# 러너 ↔ 래퍼 `case` 는 위 `_exit_code_equation_check` 가 이미 잰다. 여기서 재는 것은 **runbook 표**다.
# 절이 보존 runbook 에 살아서 `_rb_code_table` 에 파일을 넘긴다(그 helper 는 이 라운드에 인자를 받게
# 됐고 기본값은 `$RB` 그대로다).
#
# 래퍼가 낼 수 있는 집합 = 정상 종료 `0` + `_die … N` 리터럴 + `case` 가지의 `exit N` +
# **잠금 갈래가 내는 값**. 마지막이 `_die "$_PROD_LOCK_ERR" "$_PROD_LOCK_EXIT"` 라 리터럴이 아니다 —
# 그 변수를 **정하는 공유 술어**(`_prod_stack_locks`)의 수까지 모아야 집합이 닫힌다(백업 래퍼가
# 같은 자리에서 배운 것이다).
ap_rb=docs/runbook/m6-6b3-retention.md
ap_src=tools/prod-account-purge.sh
ap_tbl="$(_rb_code_table '### 4.5 ' "$ap_rb" || true)"
ap_case="$(awk '/^case "\$rc" in$/ {inb = 1; next} inb && /^esac$/ {exit} inb' "$ap_src")"
ap_code="$(printf '0\n'
  sed -n 's/.*_die "[^"]*" \([0-9]\+\).*/\1/p' "$ap_src"
  # **그대로 흘려보내는 값**(`exit "$rc"`)은 가지 라벨이 곧 그 집합이다 — 러너 값을 손으로 적지 않는다.
  printf '%s\n' "$ap_case" | sed -nE 's/^  ([0-9|]+)\).*/\1/p' | tr '|' '\n'
  printf '%s\n' "$ap_case" | command grep -oE 'exit [0-9]+' | awk '{print $2}'
  sed -n '/^_prod_stack_locks()/,/^}/s/.*_PROD_LOCK_EXIT=\([0-9]\+\).*/\1/p' tools/prod-env.sh)"
ap_code="$(printf '%s\n' "$ap_code" | command grep -v '^$' | LC_ALL=C sort -u | tr '\n' ' ')"
if [ -n "$ap_tbl" ] && [ "$ap_tbl" = "$ap_code" ]; then
  _ok "탈퇴 파기 — runbook §4.5 표의 코드 집합이 래퍼가 낼 수 있는 집합과 같다(${ap_code})"
else
  _bad "탈퇴 파기 — runbook §4.5 표의 코드 집합과 래퍼의 집합이 다르다: 표[${ap_tbl}] · 래퍼[${ap_code}] — 코드를 더했으면 표를 함께 고친다"
fi
unset ap_rb ap_src ap_tbl ap_code ap_case

# **M17/17E 수정 라운드 1 — 파기 unit 의 문면**(Codex r1 high ②). 그 unit 은 **인스턴스가 아닌데**
# `ExecStart` 가 `%i` 를 썼고, systemd 는 그 자리를 **빈 문자열**로 확장한다 — 그대로 설치하면 래퍼가
# 사용법(3)으로 매일 선다. `User=` 도 없어 root 로 돌고, 그러면 `_prod_project_lock` 이 잠금 디렉터리
# 소유자와 UID 가 달라 거절한다. 둘 다 **설치해 봐야** 드러나는 꼴이라 문면에서 잰다.
#
# 모집단은 그 절의 `.service` 블록 하나다 — `%n`(OnFailure 의 unit 이름)은 인스턴스 지정자가 아니므로
# 보지 않는다.
ap_unit="$(awk '/^# \/etc\/systemd\/system\/bidvector-account-purge\.service$/ {inb = 1}
                inb && /^```$/ {exit}
                inb {print}' docs/runbook/m6-6b3-retention.md)"
if [ -z "$ap_unit" ]; then
  _die "파기 unit 블록을 읽지 못했다(절이 옮겨졌다 — 추출을 고친다) · 판정 불가" 2
fi
ap_exec="$(printf '%s\n' "$ap_unit" | awk '/^ExecStart=/ {inb = 1} inb {print} inb && !/\\$/ {exit}')"
case "$ap_exec" in
  *%i*|*%I*) _bad "탈퇴 파기 — unit 의 ExecStart 가 인스턴스 지정자를 쓴다 — 이 unit 은 인스턴스가 아니라 그 자리가 **빈 문자열**이 된다" ;;
  *) _ok "탈퇴 파기 — unit 의 ExecStart 에 인스턴스 지정자가 없다(리터럴 인자다)" ;;
esac
printf '%s\n' "$ap_unit" | grep -qE '^User=[a-z_][a-z0-9_-]*$' \
  && _ok "탈퇴 파기 — unit 이 실행 사용자를 적는다(root 로 돌면 잠금 소유자와 UID 가 다르다)" \
  || _bad "탈퇴 파기 — unit 에 User= 가 없다 — 시스템 service 는 root 로 돌고 잠금이 매일 거절한다"
printf '%s\n' "$ap_unit" | grep -qE '^TimeoutStartSec=' \
  && _ok "탈퇴 파기 — unit 에 전체 실행 시간 상한이 있다(공유 잠금 보유 시간을 제한한다)" \
  || _bad "탈퇴 파기 — unit 에 TimeoutStartSec= 가 없다 — 한 계정의 경합이 수집·백업·반입을 함께 민다"
printf '%s\n' "$ap_unit" | grep -qE -- '--owner-username [A-Za-z_][A-Za-z0-9_]*$' \
  && _ok "탈퇴 파기 — unit 이 소유자 이름을 **리터럴로** 넘긴다" \
  || _bad "탈퇴 파기 — unit 의 --owner-username 뒤가 리터럴이 아니다 — 확장 결과가 비면 래퍼가 사용법(3)으로 선다"
unset ap_unit ap_exec

# **§8.1(복원 점검) 표에도 같은 등식을 세운다**(code-review r2 L-10). 이 라운드가 그 래퍼에 코드
# **둘**(`2`·`11`)을 더하고 `9` 의 뜻을 넓혔다 — §8.7 쪽은 등식이 있어 다음에 더하는 사람이 표를
# 함께 고치게 되는데 §8.1 쪽은 **손 갱신**이라 조용히 낡는다. 그 표를 「정본」이라고 그 래퍼의
# 주석이 두 번 적으므로, 낡은 정본은 아무것도 아닌 것보다 나쁘다.
# 래퍼의 집합: `_die … N` 리터럴 + `_rc_translate` 의 `exit N` + 정상 종료 `0`.
rc_src=tools/prod-restore-check.sh
rc_tbl="$(sed -n '/^\*\*종료 코드\*\*/,/^#### /p' "$RB" \
  | sed -n 's/^| `\([0-9]*\)`.*/\1/p' | LC_ALL=C sort -u | tr '\n' ' ' || true)"
# `5` · `6` · `7` 은 **한 행에 셋**이 들어 있다 — 그 꼴까지 뽑는다(아니면 등식이 그 셋을 잃는다).
# **첫 칸만 집는다** — `.*` 는 탐욕적이라 `|` 를 넘어 설명 칸까지 삼키고, 그 안의 `` `1` `` ·
# `` `2` `` 가 표의 집합에 섞인다(이 등식이 세워진 첫 run 에 그렇게 붉었다). `[^|]*` 로 칸을 가둔다.
rc_tbl_multi="$(sed -n '/^\*\*종료 코드\*\*/,/^#### /p' "$RB" \
  | sed -n 's/^| \(`[0-9]*` · [^|]*\) |.*/\1/p' | tr -cd '0-9\n' | tr '\n' ' ' || true)"
rc_tbl="$(printf '%s\n' $rc_tbl $(printf '%s\n' "$rc_tbl_multi" | command grep -o '[0-9]') \
  | command grep -v '^$' | LC_ALL=C sort -u | tr '\n' ' ')"
rc_code="$(printf '0\n'
  sed -n 's/.*_die "[^"]*" \([0-9]\+\).*/\1/p' "$rc_src"
  sed -n '/^_rc_translate()/,/^}/s/.*exit \([0-9]\+\).*/\1/p' "$rc_src")"
rc_code="$(printf '%s\n' "$rc_code" | command grep -v '^$' | LC_ALL=C sort -u | tr '\n' ' ')"
if [ -n "$rc_tbl" ] && [ "$rc_tbl" = "$rc_code" ]; then
  _ok "복원 점검 — runbook §8.1 표의 코드 집합이 래퍼가 낼 수 있는 집합과 같다(${rc_code} · cr r2 L-10)"
else
  _bad "복원 점검 — runbook §8.1 표의 코드 집합과 래퍼의 집합이 다르다: 표[${rc_tbl}] · 래퍼[${rc_code}] — 코드를 더했으면 표를 함께 고친다"
fi
unset rc_src rc_tbl rc_tbl_multi rc_code

# **M-5 — 경보 drop-in 의 `(unit, OnFailure)` 쌍 집합 등식.** 백업 `20-alert.conf` 의 `OnFailure=` 를
# 다른 값으로 바꾼 변이가 초록이었다. 그 줄이 없으면 `3`·`4`·`5`~`12` 가 **전부 조용해진다**.
# 모집단은 **`20-alert.conf` 블록 전수**다 — 기존 여섯도 같은 빈칸이었으므로 한 자리에서 함께 래칫한다
# (그 여섯 unit 을 고치는 것은 이 slice 밖이고, 이 단언은 그 문면을 **고정**할 뿐이다).
#
# **M17/17K — 쌍이 열둘이 됐다.** 인증서 감시는 지금까지 이 집합 **밖**이었고(§4.5 「외부 발송이
# 없어 실패해도 울지 않는다」) 그 갈래의 조용한 실패는 **인증서 만료 = 전면 중단**이다. 운영 경보는
# 사용자 알림 발송이 아니라는 §9.5 의 가름을 그 갈래에도 적용한다(새 자격 0 · 통로 그대로).
# 감시 unit 자신도 든다 — 감시가 실패하면 **어느 갈래도 보이지 않는다**(그 침묵이 가장 비싸다).
ONFAIL_WANT_SET="$(printf '%s\n' \
  'bidvector-award-collection|bidvector-alert@%n.service' \
  'bidvector-backup|bidvector-alert@%n.service' \
  'bidvector-cert-check|bidvector-alert@%n.service' \
  'bidvector-collection|bidvector-alert@%n.service' \
  'bidvector-evaluation-commit|bidvector-alert@%n.service' \
  'bidvector-notification-relay|bidvector-alert@%n.service' \
  'bidvector-notification-sweep|bidvector-alert@%n.service' \
  'bidvector-opening-collection|bidvector-alert@%n.service' \
  'bidvector-opening-promote|bidvector-alert@%n.service' \
  'bidvector-opening-repromote|bidvector-alert@%n.service' \
  'bidvector-requirement-collection|bidvector-alert@%n.service' \
  'bidvector-run-watch|bidvector-alert@%n.service' \
  'bidvector-sample-gauge|bidvector-alert@%n.service' | LC_ALL=C sort)"
onfail_pairs="$(awk '
  /^# \/etc\/systemd\/system\/[a-z-]+\.service\.d\/20-alert\.conf$/ {
    unit = $2; sub(/^\/etc\/systemd\/system\//, "", unit); sub(/\.service\.d.*$/, "", unit)
    inb = 1; next
  }
  inb && /^```$/ { inb = 0; next }
  inb && /^[[:space:]]*OnFailure[[:space:]]*=/ {
    line = $0; sub(/^[^=]*=[[:space:]]*/, "", line); sub(/[[:space:]]*$/, "", line)
    print unit "|" line
  }' "$RB" | LC_ALL=C sort || true)"
if [ "$onfail_pairs" = "$ONFAIL_WANT_SET" ]; then
  _ok "경보 drop-in 의 (unit, OnFailure) 쌍 집합이 기대와 정확히 같다($(printf '%s\n' "$onfail_pairs" | command grep -c '') 쌍 — **인증서 감시·감시 자신 포함**. 그 줄이 없으면 그 갈래의 모든 비-0 이 조용해진다)"
else
  _bad "경보 drop-in 의 쌍 집합이 기대와 다르다 — 받은 것: [$(printf '%s' "$onfail_pairs" | tr '\n' ';')] · 기대: [$(printf '%s' "$ONFAIL_WANT_SET" | tr '\n' ';')]"
fi
unset ONFAIL_WANT_SET onfail_pairs
# **제외 코드는 그 래퍼의 코드 지도에서 온다**(cr r1 M-3). 형제 래퍼는 `3`=전제 실패 · `4`=미룸이라
# 그 둘을 뺀다. **감시는 지도가 다르다** — `2`=미룸(자기 배제 잠금 경합) · `3`=전제 실패 ·
# `4`=발송 실패 · `5`=상태 파일 쓰기 실패. 빼야 하는 것은 `2`·`3` 이고, `2` 를 빼지 않으면 미룬 쪽이
# **살아 있는 남의 일회 컨테이너**를 지운다. 꼴을 둘로 가른다 — 한 정규식에 코드 둘을 다 넣으면
# 어느 unit 이 어느 지도를 쓰는지 보이지 않고, 틀린 조건을 축어로 잠그게 된다.
ESP_HEAD='^ExecStopPost=-/bin/sh -c .\[ "\$\$SERVICE_RESULT" = success \] \|\| '
ESP_TAIL_SIB='\[ "\$\$EXIT_STATUS" = 3 \] \|\| \[ "\$\$EXIT_STATUS" = 4 \] \|\| .*docker rm -f [^ ]*-app-run-(sweep|evaluation|relay|collection|opening-collection|opening-notice-list|opening-promote|sample-gauge|award-collection|requirement-collection)'
ESP_TAIL_WATCH='\[ "\$\$EXIT_STATUS" = 2 \] \|\| \[ "\$\$EXIT_STATUS" = 3 \] \|\| .*docker rm -f [^ ]*-app-run-freshness-report'
esp_n="$(grep -cE '^ExecStopPost=' "$RB" || true)"
esp_sib="$(grep -cE "${ESP_HEAD}${ESP_TAIL_SIB}" "$RB" || true)"
esp_watch="$(grep -cE "${ESP_HEAD}${ESP_TAIL_WATCH}" "$RB" || true)"
if [ "$esp_sib" -ge 1 ] && [ "$esp_watch" -ge 1 ] && [ "$esp_n" = "$(( esp_sib + esp_watch ))" ]; then
  _ok "runbook 의 ExecStopPost ${esp_n} 줄이 두 지도로 나뉘어 모두 조건식 전문과 같다(형제 ${esp_sib} 줄 = 성공·3·4 건너뜀 · 감시 ${esp_watch} 줄 = 성공·2·3 건너뜀 · \$\$ 형태)"
else
  _bad "runbook 의 ExecStopPost ${esp_n} 줄이 두 지도의 합(형제 ${esp_sib} + 감시 ${esp_watch})과 다르다 — 조항이 빠지거나 \$\$ 형태가 아니면 남의 run 을 지우는 길이 다시 열린다"
fi
# **러너 셋이 각자의 이름을 지운다** — 한 unit 의 줄이 남의 일회 컨테이너 이름을 들면 그 unit 의 실패가
# 남의 run 을 지운다. 이름 집합의 크기로 센다(같은 이름 셋이면 1 이다).
# **추출을 `^ExecStopPost=` 줄에 묶는다**(cr L-4): 문서 전체에서 긁으면 §9.4 의 **산문** 줄
# (`docker rm -f <프로젝트>-app-run-sweep`)도 집어, unit 의 그 줄을 지우고 산문만 남겨도 집합 등식이
# 초록이었다. 이제 세는 모집단은 `esp_n` 이 세는 바로 그 줄들이다.
# **접미는 하이픈을 담는다**(M16/16A) — `[a-z]+` 였던 추출은 `opening-collection` 에서 `opening` 만
# 집어, 개찰 갈래 두 unit 이 **같은 이름 하나**로 보였다(그 꼴이면 둘 중 하나의 줄을 지워도 집합이
# 그대로다). 접미 어휘를 `[a-z-]+` 로 넓혀 둘을 가른다.
esp_names="$(grep -E '^ExecStopPost=' "$RB" | grep -oE 'docker rm -f [^ ]*-app-run-[a-z-]+' | sed 's/.*-app-run-//' | sort -u | tr '\n' ' ')"
# **일곱째가 생겼다**(M16/16A1b) — 개찰 수집 unit 이 띄우는 일회 컨테이너가 둘이다(선행 공고 목록과
# 개찰 수집). 선행 쪽도 **서비스 키를 받은** 컨테이너라 신호로 끝난 run 이 그것을 남기면 다음 run 이
# 잔존에서 선다 — 그 unit 의 `ExecStopPost` 가 둘을 각각 지운다.
#
# **여덟째는 계기판이고 아홉째는 낙찰 수집이다**(M16/16B · M16/16A2) — 계기판은 읽기 전용 갈래이고
# 쓰기 0 이지만, 신호로 끝난 run 이 그 컨테이너를 남기면 **운영 DB 자격을 받은** 컨테이너가 떠 있고
# 다음 run 이 잔존에서 선다(그 축은 쓰기 여부와 무관하다).
# **열째는 미실행 감시의 자료 축이다**(M17/17K) — 감시는 읽기 전용이고 운영 잠금을 처음부터 쥐지
# 않지만, 신호로 끝난 run 이 그 일회 컨테이너를 남기면 **운영 DB 자격을 받은** 컨테이너가 떠 있고
# 다른 래퍼의 잔존 술어가 다음 run 을 세운다. 감시가 감시를 막는 꼴이라 더 비싸다.
if [ "$esp_names" = "award-collection collection evaluation freshness-report opening-collection opening-notice-list opening-promote relay requirement-collection sample-gauge sweep " ]; then
  _ok "runbook 의 ExecStopPost 가 일회 이름 열을 **서로 다르게** 지운다(${esp_names})"
else
  _bad "runbook 의 ExecStopPost 가 지우는 이름 집합이 {award-collection, collection, evaluation, freshness-report, opening-collection, opening-notice-list, opening-promote, relay, requirement-collection, sample-gauge, sweep} 가 아니다: ${esp_names}"
fi

# M15/15M(cr H-1) — **`SuccessExitStatus=4` 가 drop-in 에 있어야** 미룸이 `OnFailure` 를 끌지 않는다.
# 스크립트 쪽만 고치면 종료 코드는 갈렸는데 systemd 는 여전히 둘 다 실패로 보고, 경보는 그대로 울린다
# (거동이 갈리는 자리가 둘이다 — 한쪽만 고친 판이 조용히 통과하지 않게 여기서 함께 본다).
#
# **자리까지 묻는다**(cr N-4 · N-2): 그 줄은 `10-defer.conf` 블록 안에 있어야 한다. 경보 drop-in
# (`20-alert.conf`)에 있으면 경보를 끄는 `rm` 한 줄이 **미룸 의미까지** 되돌린다 — 그 host 에서는
# 반입과 겹친 미룸이 다시 unit failed 로 찍힌다. `ExecStopPost` 단언과 같은 모양으로 **개수 등식**을
# 건다(문서 어디에 있어도 초록이던 앞 판의 느슨함을 없앤다). 숫자 경계는 `14`·`40` 을 배제한다.
#
# **M15/15Q — drop-in 이 셋이 됐다.** 블록 이름을 하나 박던 자리를 `*/10-defer.conf` 전수로 넓히고
# 개수 등식은 그대로 둔다. awk 는 그 주석 줄에서 켜지고 닫는 울타리에서 **꺼진다**(`exit` 가 아니다 —
# 블록이 여럿이라 첫 블록에서 멈추면 나머지가 안 보이고, 그 느슨함이 「어디에 있어도 초록」을 되살린다).
defer_block="$(awk '/^# \/etc\/systemd\/system\/[a-z-]+\.service\.d\/10-defer\.conf$/ {inb = 1; next} inb && /^```$/ {inb = 0; next} inb {print}' "$RB")"
ses_total="$(grep -cE '^SuccessExitStatus=' "$RB" || true)"
ses_in="$(printf '%s\n' "$defer_block" | grep -cE '^SuccessExitStatus=([^#]*[^0-9])?4([^0-9]|$)' || true)"
if [ "$ses_total" -ge 1 ] && [ "$ses_total" = "$ses_in" ]; then
  _ok "runbook 의 SuccessExitStatus ${ses_total} 줄이 모두 10-defer.conf 블록 안에서 4 를 뺀다"
else
  _bad "SuccessExitStatus 줄 ${ses_total} 중 10-defer.conf 블록 안의 4 는 ${ses_in} 이다 — 자리가 경보 drop-in 이면 경보를 끄는 rm 이 미룸 의미까지 되돌린다"
fi
# **relay 의 drop-in 은 `5` 도 빼야 한다**(M15/15Q). 러너의 `LEASE_BUSY` 를 옮긴 코드이고 「기다리면
# 풀린다」라 미룸과 같은 갈래다 — 빼지 않으면 임대가 겹칠 때마다 경보가 한 통 온다. 반대로 `6`
# (`ENV_SUPPRESSED`, 옛 4)은 **빼면 안 된다**: 기다려도 풀리지 않는 설정 오류다. 둘을 함께 센다.
# **relay unit 이 평가 커밋 뒤에 선다**(cr M-3). 타이머 셋이 `Persistent=true` 라 창을 놓친 뒤 부팅하면
# systemd 가 밀린 run 들을 거의 동시에 띄우고, 잠금 둘은 **직렬화는 하지만 순서를 정하지 않는다** —
# relay 가 먼저 잡으면 그 catch-up run 은 평가 커밋의 행 없이 돌고 끝난다. 그 한 줄이 그 순서를 세운다.
# **M15/15U — 사슬이 넷이 됐다**(수집 → 훑기 → 평가 커밋 → relay). 한 unit 의 줄만 세던 앞 판을
# **`(unit, After 값)` 쌍 집합 등식**으로 넓힌다 — 줄이 빠지든 남의 unit 으로 옮겨지든 값이 바뀌든 붉다.
# 평가 커밋이 수집 뒤에 서면 그 run 이 **그 주기의 공고를 보고** 판정한다(relay 의 `After=` 와 같은 뜻).
# relay 에 수집 간선을 다시 걸지 않는다 — systemd 의 순서는 그래프이고 relay → 평가 커밋 → 수집 경로가
# 이미 서 있다(간선을 겹쳐 걸면 사슬이 늘 때마다 모든 unit 을 고쳐야 한다).
AFTER_WANT_SET="$(printf '%s\n' \
  'bidvector-evaluation-commit|bidvector-collection.service' \
  'bidvector-notification-relay|bidvector-evaluation-commit.service' \
  'bidvector-notification-sweep|bidvector-collection.service' | sort)"
after_pairs="$(awk '
  /^# \/etc\/systemd\/system\/[a-z@-]+\.service$/ {
    unit = $2; sub(/^\/etc\/systemd\/system\//, "", unit); sub(/\.service$/, "", unit)
    inb = 1; next
  }
  inb && /^```$/ { inb = 0; next }
  inb && /^[[:space:]]*After[[:space:]]*=/ {
    line = $0; sub(/^[^=]*=[[:space:]]*/, "", line); sub(/[[:space:]]*$/, "", line)
    print unit "|" line
  }' "$RB" | sort || true)"
# ── M15/15U r1(vr L3) — **타이머 시각과 시작 상한도 게이트 입력이다** ───────────
# 앞 판은 이 값들이 문서층에만 있어 `07:10`→`07:45` · `TimeoutStartSec=15m`→`45m` 변이가 **GREEN** 이었다.
# 그 둘은 거동이다: 시각은 사슬의 순서(수집 → 훑기 07:30 → 평가 07:35 → relay 07:40)를 정하고, 상한은
# 「잠금을 쥔 채 매달리는 run 을 끊는 자리」다(§9.2). 두 쌍 집합을 고정 집합과 등식으로 묶는다 —
# 무엇이 더해지든 빠지든 값이 바뀌든 붉다. 새 unit 이 정당하면 기대 집합을 **함께** 고친다(래칫).
#
# **시각은 집합 등식에 더해 순서까지 본다** — 집합만 보면 수집과 훑기의 분을 **맞바꾼** 변이가 통과한다.
ONCAL_WANT_SET="$(printf '%s\n' \
  'bidvector-award-collection|*-*-* 14:30 Asia/Seoul' \
  'bidvector-backup|*-*-* 06:40 Asia/Seoul' \
  'bidvector-cert-check|*-*-* 09:00 Asia/Seoul' \
  'bidvector-collection|*-*-* 07:10 Asia/Seoul' \
  'bidvector-collection|*-*-* 13:10 Asia/Seoul' \
  'bidvector-evaluation-commit|*-*-* 07:35 Asia/Seoul' \
  'bidvector-evaluation-commit|*-*-* 13:35 Asia/Seoul' \
  'bidvector-notification-relay|*-*-* 07:40 Asia/Seoul' \
  'bidvector-notification-relay|*-*-* 13:40 Asia/Seoul' \
  'bidvector-notification-sweep|*-*-* 07:30 Asia/Seoul' \
  'bidvector-notification-sweep|*-*-* 13:30 Asia/Seoul' \
  'bidvector-opening-collection|*-*-* 00:30 Asia/Seoul' \
  'bidvector-opening-promote|*-*-* 05:30 Asia/Seoul' \
  'bidvector-opening-repromote|*-*-* 15:30 Asia/Seoul' \
  'bidvector-requirement-collection|*-*-* 08:10 Asia/Seoul' \
  'bidvector-run-watch|*-*-* 10:00 Asia/Seoul' \
  'bidvector-run-watch|*-*-* 17:00 Asia/Seoul' \
  'bidvector-sample-gauge|*-*-* 06:10 Asia/Seoul' | sort)"
oncal_pairs="$(awk '
  /^# \/etc\/systemd\/system\/[a-z@-]+\.timer$/ {
    unit = $2; sub(/^\/etc\/systemd\/system\//, "", unit); sub(/\.timer$/, "", unit)
    inb = 1; next
  }
  inb && /^```$/ { inb = 0; next }
  inb && /^[[:space:]]*OnCalendar[[:space:]]*=/ {
    line = $0; sub(/^[^=]*=[[:space:]]*/, "", line); sub(/[[:space:]]*$/, "", line)
    print unit "|" line
  }' "$RB" | sort || true)"
if [ "$oncal_pairs" = "$ONCAL_WANT_SET" ]; then
  _ok "runbook 의 타이머 시각 쌍 집합이 기대와 정확히 같다(수집 07:10·13:10 이 사슬의 머리다 · 인증서 감시 09:00)"
else
  _bad "타이머 OnCalendar 쌍이 기대와 다르다 — 받은 것: [$(printf '%s' "$oncal_pairs" | tr '\n' ';')] · 기대: [$(printf '%s' "$ONCAL_WANT_SET" | tr '\n' ';')]"
fi
# **순서** — 수집의 두 시각이 훑기·평가 커밋·relay 의 같은 창보다 앞이어야 그 주기의 평가가 그 run 의
# 공고를 본다. 분을 맞바꾼 변이는 집합 등식을 통과하므로 여기서 받는다.
oncal_order_bad=0
for _slot in 07 13; do
  _col_min="$(printf '%s\n' "$oncal_pairs" | sed -nE "s/^bidvector-collection\|\*-\*-\* ${_slot}:([0-9]{2}) .*/\1/p" | head -n1)"
  for _u in bidvector-notification-sweep bidvector-evaluation-commit bidvector-notification-relay; do
    _other="$(printf '%s\n' "$oncal_pairs" | sed -nE "s/^${_u}\|\*-\*-\* ${_slot}:([0-9]{2}) .*/\1/p" | head -n1)"
    [ -n "$_col_min" ] && [ -n "$_other" ] && [ "$((10#$_col_min))" -lt "$((10#$_other))" ] || oncal_order_bad=$((oncal_order_bad + 1))
  done
done
if [ "$oncal_order_bad" -eq 0 ]; then
  _ok "runbook 의 수집 시각이 두 창 모두에서 훑기·평가 커밋·relay 보다 앞이다(사슬의 머리)"
else
  _bad "수집 시각이 뒤 러너보다 앞이 아닌 쌍이 ${oncal_order_bad} 개다 — 그 주기의 평가는 이 run 의 공고를 보지 못한다"
fi
# **시작 상한** — 공고 수집 사슬의 네 unit 은 같은 값이고, 그 값은 수집 창(07:10)과 훑기(07:30) 사이
# 20 분보다 작아야 그 주기의 사슬이 굶지 않는다. 값 집합과 그 부등식을 함께 본다.
# 요건 적재(`bidvector-requirement-collection`)는 **그 사슬 밖**이다 — 아침 사슬이 끝난 뒤 혼자 돌고
# (08:10) 뒤에 매달린 unit 이 없다. 그래서 상한이 사슬의 20 분이 아니라 **승인 상한을 다 쓰는 run 이
# 끝날 수 있는 값**(60m · 최악 종료 09:10 < 오후 사슬의 머리 13:10 — 근거는 runbook §19.4 의 같은
# 줄)이다. 20m 이면 상한 안의 호출이 남았는데 unit 이 먼저 잘려, 운영자는 **미완도 보지 못한
# 상태**로 다음 날을 맞는다(§19.6 의 판독식이 그 run 의 마침 줄에 기대고 있다).
# `bidvector-alert@` 는 경보 unit 이고 값이 다르다(2m — 경보가 매달려 자리를 쥐지 않게 한다, §9.5).
# 그 줄도 이 등식에 들어온다 — 모집단을 「unit 블록 전수」로 두는 쪽이 새 unit 을 놓치지 않는다.
TSS_WANT_SET="$(printf '%s\n' \
  'bidvector-alert@|2m' \
  'bidvector-award-collection|35m' \
  'bidvector-backup|20m' \
  'bidvector-collection|15m' 'bidvector-evaluation-commit|15m' \
  'bidvector-notification-relay|15m' 'bidvector-notification-sweep|15m' \
  'bidvector-opening-collection|3h' 'bidvector-opening-promote|1h' \
  'bidvector-opening-repromote|1h' \
  'bidvector-requirement-collection|60m' \
  'bidvector-run-watch|10m' \
  'bidvector-sample-gauge|20m' | sort)"
tss_pairs="$(awk '
  /^# \/etc\/systemd\/system\/[a-z@-]+\.service$/ {
    unit = $2; sub(/^\/etc\/systemd\/system\//, "", unit); sub(/\.service$/, "", unit)
    inb = 1; next
  }
  inb && /^```$/ { inb = 0; next }
  inb && /^[[:space:]]*TimeoutStartSec[[:space:]]*=/ {
    line = $0; sub(/^[^=]*=[[:space:]]*/, "", line); sub(/[[:space:]]*$/, "", line)
    print unit "|" line
  }' "$RB" | sort || true)"
if [ "$tss_pairs" = "$TSS_WANT_SET" ]; then
  _ok "runbook 의 TimeoutStartSec 쌍 집합이 기대와 정확히 같다(러너 넷은 15m — 수집 창의 20 분 안이다 · 경보는 2m)"
else
  _bad "TimeoutStartSec 쌍이 기대와 다르다 — 받은 것: [$(printf '%s' "$tss_pairs" | tr '\n' ';')] · 기대: [$(printf '%s' "$TSS_WANT_SET" | tr '\n' ';')]"
fi
# **부등식을 코드로 세운다**(M15/15V D-15V-8, vr L-d). 위 주석과 §14.3 이 「그 상한은 수집 창과 훑기 사이
# 간격보다 작아야 그 주기의 사슬이 굶지 않는다」고 주장하는데 **그 부등식이 코드에 없었다** — 기대 집합을
# 함께 고치는 변이(vr V12c: 수집을 25m 로)가 GREEN 이었다. 집합 등식은 「오늘의 값」을 묶고, 이 부등식은
# **왜 그 값인가**를 묶는다(두 수를 함께 올리는 변경이 그 사슬을 굶기면 여기서 선다).
# 간격은 위 `oncal_pairs` 에서 **수집과 바로 뒤 러너(훑기)** 의 분 차로 산출한다 — 손으로 적지 않는다.
tss_ineq_bad=0 tss_min_gap=""
# <systemd 시간 문자열> → 분(정수). **받는 꼴을 먼저 가르고 나머지는 빈 값**이다(그 빈 값을 아래
# `_bad` 가 받아 판정 없이 지나가지 않는다). 앞 판은 접미사만 보고 바로 산술에 넣어 `1min30s`(「value too
# great for base」)·`0.5h`(「invalid arithmetic operator」)에서 **게이트가 요약 줄도 없이 죽었다**(실측) —
# 이 slice 가 앞 라운드에 고친 바로 그 침묵 꼴이 한 자리 남아 있었다. systemd 는 그 둘을 받으므로
# 도달 경로가 있다.
_tss_minutes() {
  # **열거가 아니라 구성**(M15/15V r2, cr M-2). r1 의 거름망은 이물 글자(`*[!0-9smh]*`)와 단위 없음
  # (`*[0-9]`)만 보아 **단위 글자가 둘인 꼴**을 통과시켰다: `2m30s` 는 `$(( 2m30 / 60 ))` 에서 대입이
  # 실패해 `set -e` 가 게이트를 **요약 줄도 없이** 죽이고, `1h30m` 은 `1h30` 을 내 뒤의 `[ -lt ]` 가
  # stderr 로 운다. systemd 는 둘 다 받으므로 도달 경로는 `1min30s` 와 같다(이 slice 에서 같은 침묵
  # 꼴이 세 번째다). 받는 꼴을 **하나의 정규식**으로 적고 나머지는 빈 값으로 보내 `_bad` 가 받는다 —
  # 새 꼴이 들어와도 통과하지 않는다. 이 파일은 bash 전용이라 `[[ =~ ]]` 를 쓴다.
  [[ $1 =~ ^[0-9]+[smh]$ ]] || { printf ''; return 0; }
  case "$1" in
    *m) printf '%s' "${1%m}" ;;
    *s) printf '%s' "$(( ${1%s} / 60 ))" ;;
    *h) printf '%s' "$(( ${1%h} * 60 ))" ;;
  esac
}
for _slot in 07 13; do
  _c="$(printf '%s\n' "$oncal_pairs" | sed -nE "s/^bidvector-collection\|\*-\*-\* ${_slot}:([0-9]{2}) .*/\1/p" | head -n1)"
  _s="$(printf '%s\n' "$oncal_pairs" | sed -nE "s/^bidvector-notification-sweep\|\*-\*-\* ${_slot}:([0-9]{2}) .*/\1/p" | head -n1)"
  if [ -z "$_c" ] || [ -z "$_s" ]; then
    tss_ineq_bad=$((tss_ineq_bad + 1))
    continue
  fi
  _gap=$(( 10#$_s - 10#$_c ))
  if [ -z "$tss_min_gap" ] || [ "$_gap" -lt "$tss_min_gap" ]; then tss_min_gap="$_gap"; fi
done
_tss_col="$(_tss_minutes "$(printf '%s\n' "$tss_pairs" | sed -nE 's/^bidvector-collection\|(.*)$/\1/p' | head -n1)")"
if [ -z "$tss_min_gap" ] || [ -z "$_tss_col" ] || [ "$tss_ineq_bad" -ne 0 ]; then
  _bad "수집의 TimeoutStartSec 부등식을 재지 못했다(간격 ${tss_min_gap:-?} · 상한 ${_tss_col:-?} · 못 읽은 창 ${tss_ineq_bad}) — 꼴이 바뀌었으면 추출을 고친다(판정 없이 지나가지 않는다)"
elif [ "$_tss_col" -lt "$tss_min_gap" ]; then
  _ok "수집의 TimeoutStartSec(${_tss_col}분) < 수집→훑기 최소 간격(${tss_min_gap}분) — 상한에 걸린 run 이 그 주기의 사슬을 굶기지 않는다"
else
  _bad "수집의 TimeoutStartSec(${_tss_col}분) ≥ 수집→훑기 최소 간격(${tss_min_gap}분) — 상한까지 매달린 run 이 훑기·평가·relay 의 그 주기를 모두 미루게 한다(상한을 줄이거나 OnCalendar 간격을 넓힌다)"
fi
unset _slot _c _s _gap _tss_col
unset _slot _u _col_min _other

# **M17/17J — 백업 시각의 부등식 둘도 코드로 세운다.** 위와 같은 사유다: 집합 등식은 「오늘의 값」을
# 묶고 부등식은 **왜 그 값인가**를 묶는다(두 수를 함께 올리는 변경이 그 사슬을 깨면 여기서 선다).
#   ⓐ 백업의 시작은 **개찰 승격의 최악 종료**(그 시각 + 그 상한) 뒤여야 한다 — 승격이 잠금을 쥔 채
#      돌고 있으면 백업은 미루고, 그 갈래의 미룸은 **그날 백업이 없는 날**이다(§8.7 · `10-defer.conf`
#      를 두지 않은 사유).
#   ⓑ 백업의 상한은 **백업 → 공고 수집 아침 창**의 간격 안이어야 한다 — 상한까지 매달린 run 이
#      아침 사슬의 머리를 굶기지 않는다.
# 수는 전부 위 두 추출(`oncal_pairs`·`tss_pairs`)에서 나온다 — 손으로 적지 않는다.
_hhmm_min() { # <HH:MM> → 자정부터의 분. 받는 꼴이 아니면 **빈 값**이고 아래 `_bad` 가 그것을 받는다.
  [[ $1 =~ ^([0-9]{2}):([0-9]{2})$ ]] || { printf ''; return 0; }
  printf '%s' "$(( 10#${BASH_REMATCH[1]} * 60 + 10#${BASH_REMATCH[2]} ))"
}
_oncal_at() { # <unit> <차례(1 부터)> → 그 unit 의 n 번째 OnCalendar 시각(HH:MM)
  printf '%s\n' "$oncal_pairs" | sed -nE "s/^${1}\|\*-\*-\* ([0-9]{2}:[0-9]{2}) .*/\1/p" | sed -n "${2}p"
}
_tss_of() { # <unit> → 그 unit 의 TimeoutStartSec(분)
  _tss_minutes "$(printf '%s\n' "$tss_pairs" | sed -nE "s/^${1}\|(.*)\$/\1/p" | head -n1)"
}
bk_at="$(_hhmm_min "$(_oncal_at bidvector-backup 1)")"
bk_lim="$(_tss_of bidvector-backup)"
prom_at="$(_hhmm_min "$(_oncal_at bidvector-opening-promote 1)")"
prom_lim="$(_tss_of bidvector-opening-promote)"
col_am="$(_hhmm_min "$(_oncal_at bidvector-collection 1)")"
if [ -z "$bk_at" ] || [ -z "$bk_lim" ] || [ -z "$prom_at" ] || [ -z "$prom_lim" ] || [ -z "$col_am" ]; then
  _bad "백업 시각의 부등식을 재지 못했다(백업 ${bk_at:-?}분·상한 ${bk_lim:-?} · 승격 ${prom_at:-?}분·상한 ${prom_lim:-?} · 수집 아침 ${col_am:-?}분) — 꼴이 바뀌었으면 추출을 고친다(판정 없이 지나가지 않는다)"
else
  if [ "$bk_at" -ge "$(( prom_at + prom_lim ))" ]; then
    _ok "백업 시각(${bk_at}분)이 개찰 승격의 최악 종료(${prom_at}+${prom_lim}분) 뒤다 — 승격이 잠금을 쥔 창에서 백업이 미뤄지는 길을 **시각이** 막는다"
  else
    _bad "백업 시각(${bk_at}분)이 개찰 승격의 최악 종료(${prom_at}+${prom_lim}분) 안이다 — 그 창의 백업은 잠금 경합으로 미루고 그 미룸은 **그날 백업이 없는 날**이다(§8.7). 시각을 뒤로 옮기거나 승격의 상한을 줄인다"
  fi
  if [ "$(( bk_at + bk_lim ))" -le "$col_am" ]; then
    _ok "백업의 최악 종료(${bk_at}+${bk_lim}분) ≤ 공고 수집 아침 창(${col_am}분) — 상한까지 매달린 백업이 아침 사슬의 머리를 굶기지 않는다"
  else
    _bad "백업의 최악 종료(${bk_at}+${bk_lim}분) > 공고 수집 아침 창(${col_am}분) — 상한까지 매달린 백업이 그 주기의 수집·훑기·평가·relay 를 모두 미루게 한다"
  fi
fi
unset bk_at bk_lim prom_at prom_lim col_am

if [ "$after_pairs" = "$AFTER_WANT_SET" ]; then
  _ok "runbook 의 unit 순서 간선 집합이 기대와 정확히 같다(수집 → 훑기 · 수집 → 평가 커밋 · 평가 커밋 → relay)"
else
  _bad "unit 의 After= 쌍이 기대와 다르다 — 받은 것: [$(printf '%s' "$after_pairs" | tr '\n' ';')] · 기대: [$(printf '%s' "$AFTER_WANT_SET" | tr '\n' ';')] — Persistent=true 의 catch-up 에서 순서가 뒤집힌다"
fi
# **제외 목록을 「값 집합 등식」으로 본다**(M15/15R, sec N-2). 앞 판은 「`5` 를 빼는 줄이 1 · `6` 을 빼는
# 줄이 0」만 봤고, 그래서 `SuccessExitStatus=4 5 7` 로 바꾼 변이가 **GREEN** 이었다 — 그 순간 `7`(모르는
# 코드)이 깨끗한 종료가 되어 S-3 이 닫은 창 셋이 **한 층 위에서** 그대로 다시 열린다(경보 없음 · unit 은
# 「Deactivated successfully」 · §13.4 의 계수는 `7` 을 세지 않는다). 이제 drop-in 마다 **unit 이름과 값
# 집합의 쌍**을 모아 고정 집합과 등식으로 묶는다 — 무엇이 더해지든 빠지든 붉다.
# **M15/15U — 수집 drop-in 은 `4` 만 뺀다.** 러너의 `ALREADY_RUNNING` 을 옮긴 `5` 는 **빼지 않는다**:
# 래퍼의 잠금 둘 아래에서 그 코드가 서는 경로는 **래퍼를 거치지 않은 실행**(손으로 띄운 `java -jar`·
# 컨테이너)이 같은 실행 상태 디렉터리를 쥔 경우뿐이고, 그것은 설계된 정상이 아니라 사람이 알아야 하는
# 어긋남이다(래퍼를 거친 손 실행은 프로젝트 잠금에서 `4` 로 먼저 미룬다 — 위 잠금 단언이 그 축이다).
# relay 의 `5`(`LEASE_BUSY`)와 다른 판단이고, 그 차이의 사유는 runbook §14 가 적는다.
SES_WANT_SET="$(printf '%s\n' \
  'bidvector-award-collection|2 4' \
  'bidvector-collection|4' \
  'bidvector-evaluation-commit|4' \
  'bidvector-notification-relay|4 5' \
  'bidvector-notification-sweep|4' \
  'bidvector-opening-collection|2 4' \
  'bidvector-opening-promote|2 4' \
  'bidvector-opening-repromote|2 4' \
  'bidvector-requirement-collection|2 4' \
  'bidvector-sample-gauge|4' | sort)"
ses_pairs="$(awk '
  /^# \/etc\/systemd\/system\/[a-z-]+\.service\.d\/10-defer\.conf$/ {
    unit = $2; sub(/^\/etc\/systemd\/system\//, "", unit); sub(/\.service\.d\/10-defer\.conf$/, "", unit)
    inb = 1; next
  }
  inb && /^```$/ { inb = 0; next }
  inb && /^[[:space:]]*SuccessExitStatus[[:space:]]*=/ {
    # **꼬리 `#` 를 지우지 않는다**(sec R-1). systemd 는 **줄 머리** `#`·`;` 만 주석으로 보므로
    # (`systemd.syntax`: "lines starting with # or ; are ignored") 꼬리 주석은 **값의 일부**다 —
    # `SuccessExitStatus=4 5 # 7 도 뺀다` 에서 systemd 는 `7` 을 받아 깨끗한 종료로 만든다
    # (`systemd-analyze verify` 실측: `#`·`도`·`뺀다` 만 버리고 `7` 에 대해서는 말이 없다).
    # 앞 판은 그 꼬리를 지워 값을 `4 5` 로 읽었고 그래서 **술어와 소비자가 다른 것을 보았다.**
    line = $0; sub(/^[^=]*=[[:space:]]*/, "", line)
    n = split(line, v, /[[:space:]]+/); out = ""
    for (i = 1; i <= n; i++) if (v[i] != "") out = (out == "" ? v[i] : out " " v[i])
    print unit "|" out
  }' "$RB" | sort || true)"
if [ "$ses_pairs" = "$SES_WANT_SET" ]; then
  _ok "여섯 drop-in 의 SuccessExitStatus 값 집합이 기대와 정확히 같다(relay 는 4 5 · 공고 갈래 셋은 4 · **개찰 갈래 둘은 2 4** — 그 갈래는 한 주를 4~6 일에 받으므로 2 가 매일의 정상 결말이고, 차단은 2 가 아니라 8 이라 경보가 운다. 수집의 5·6·7 과 relay 의 6·7 은 빼지 않는다)"
else
  _bad "drop-in 의 SuccessExitStatus 쌍이 기대와 다르다 — 받은 것: [$(printf '%s' "$ses_pairs" | tr '\n' ';')] · 기대: [$(printf '%s' "$SES_WANT_SET" | tr '\n' ';')]"
fi

# ── M15/15R — 활성화 절차가 **가장 먼저 치는 두 줄** ────────────────────────────
# S-1·S-2 는 §13.4 ① 을 밟기 전의 §13.2 블록이고, 하나는 자격 둘을 담은 디렉터리의 권한을 되돌리고
# 다른 하나는 이미 채운 `relay.env` 를 말없이 0 바이트로 만든다. 둘 다 텍스트 술어다(unit·설치 명령이
# 있는 층이 문서뿐이다 — 이 파일 머리말의 경계) — 그래서 술어마다 **뽑은 수를 고정**해, 줄이 사라지거나
# 꼴이 바뀌어 아무것도 못 집는 경우가 초록이 되지 않게 한다.
#
# **S-1** — GNU `install -d` 는 **이미 있는 디렉터리에도** `-m` 을 적용하고 `-o` 가 없으면 소유자는
# 그대로라, §13.2 의 `-m 755` 한 줄이 §1 ③ 의 `0700` 을 조용히 되돌렸다. 그 디렉터리에는 `prod.env` 와
# `relay.env` 가 함께 있다 — 파일은 `0600` 이라 내용이 바로 새지는 않지만, 「같은 host 의 다른 계정은
# 들어가지도 못한다」 겹과 편집기 부산물(umask 022 의 `relay.env~` 는 `0644` 다)의 여유를 잃는다.
# **꼴을 열거하지 않고 「정확한 줄 집합」으로 본다**(v F1). 앞 판은 `install -d` 라는 **한 꼴**을 찾아
# `-m 700` 글자를 셌고, 그래서 같은 사고의 **정직한 다른 꼴** 셋이 통과했다(실측, coreutils 9.4 — 기존
# 0700 디렉터리에 `install -m 755 -d` → 755 · `install -dm755` → 755 · `chmod 755` → 755. 셋 다 GREEN 이었다).
# 꼴을 더 열거하면 다음 꼴에서 다시 열리므로, **그 디렉터리를 만지는 줄 전부를 모아 고정 집합과 등식**으로
# 묶는다 — 플래그 순서를 바꾸든 묶음 플래그를 쓰든 `chmod`·`chown`·`mkdir` 로 바꾸든 집합이 달라져 붉다.
# 모으는 범위: `install`·`mkdir`·`chmod`·`chown` 이 **디렉터리 자체를 인자 토큰으로** 받는 줄
# (`…/relay.env` 처럼 그 아래 파일을 받는 줄은 이 집합이 아니다 — 아래 S-2 가 본다).
# 새 줄이 정당하면 기대 집합을 **함께** 고친다(그것이 이 등식의 래칫이다).
# **수집도 열거를 쓰지 않는다**(M15/15R 라운드 2 — v G1·G2 · cr M-4). 라운드 1 은 **판정**을 집합 등식으로
# 바꿨지만 **수집**이 아직 꼴 열거였다: 동사 목록(`install|mkdir|chmod|chown`) · 경로 뒤 글자
# (`[[:space:]`]|$`) · 펜스 꼴(`^``` `). 그래서 끝 슬래시(`/etc/bidvector-v2/`) · 따옴표 경로
# (`"…"`) · **들여쓴 목록 안 코드 블록**(§1 ③ 의 블록 — 이 문서에 그런 펜스가 여덟 있다)이 모이지 않아
# GREEN 이었다(전부 실측). 분류를 더 정교하게 하는 처방은 그 분류가 다시 열거라 같은 자리를 다시 연다.
#
# 그래서 수집 기준을 **「그 경로를 입에 담은 코드 블록 줄 전부」**로 바꾼다 — 동사·끝 글자·변수 대입을
# 가리지 않는다. 기대 집합은 스크립트 안 리터럴이 아니라 **별도 파일**에 두고(선례:
# `config/quality/leak-pattern-baseline.txt`) 그 파일과 **정확히 같은지**를 본다.
DIR_EXPECT=config/quality/runbook-prod-path-lines.txt
RELAYENV_EXPECT=config/quality/runbook-relay-env-lines.txt
KONEPSENV_EXPECT=config/quality/runbook-koneps-env-lines.txt
for _e in "$DIR_EXPECT" "$RELAYENV_EXPECT" "$KONEPSENV_EXPECT"; do
  [ -r "$_e" ] || _die "기대 집합 파일을 읽지 못했다: ${_e}(옮겨졌거나 지워졌다) · 판정 불가" 2
done
unset _e
# 펜스를 `^[[:space:]]*` 로 센다 — 들여쓴 블록을 보지 않으면 그 안의 BAD 줄이 축어로 들어와도 조용하다.
_rb_code_lines() { awk '/^[[:space:]]*```/{inb = !inb; next} inb' "$RB"; }
_rb_norm() { sed 's/^[[:space:]]*//; s/[[:space:]]\+/ /g; s/[[:space:]]*$//'; }
# **콜레이션을 명령 단위로 못박는다**(cr M-5 · v H3). 라운드 1 의 술어는 기대와 실측을 **같은 프로세스의
# 같은 `sort`** 로 만들어 로캘과 무관했는데, 기대를 파일로 옮기면서 **한쪽 순서가 동결**되고 받는 쪽만
# 주변 로캘을 따랐다 — 둘이 갈리면 `comm` 은 경고를 stderr 로만 내고 **조용히 틀린 답**을 낸다
# (실측: `LC_ALL=en_US.utf8` 로 전건을 돌리면 같은 줄 스물셋이 「사라진 줄」과 「새로 생긴 줄」 양쪽에
# 동시에 서며 **거짓으로** 붉었다 — exit 1 · 268 중 2 어긋남). 파일 전체에 `export LC_ALL=C` 를 걸면 이
# 파일의 다른 `comm`·`sort` 조합 순서까지 바뀌므로 **비교하는 자리에만** 건다(래퍼의 `LC_ALL=C grep` 과
# 같은 모양). 양쪽을 다 핀하므로 **기대 파일의 줄 순서는 더 이상 저자 몫이 아니다** — 내용이 맞으면 초록.
_rb_sort() { LC_ALL=C sort; }
_rb_expect() { grep '^| ' "$1" | sed 's/^| //' | _rb_sort || true; }
_rb_set_check() { # <이름> <받은 집합> <기대 집합> <진단 꼬리>
  local name="$1" got="$2" want="$3" tail="$4" missing extra
  missing="$(LC_ALL=C comm -23 <(printf '%s\n' "$want") <(printf '%s\n' "$got") | tr '\n' '|' || true)"
  extra="$(LC_ALL=C comm -13 <(printf '%s\n' "$want") <(printf '%s\n' "$got") | tr '\n' '|' || true)"
  if [ -n "$got" ] && [ -z "$missing" ] && [ -z "$extra" ]; then
    _ok "${name} — 코드 블록의 그 줄 $(printf '%s' "$got" | grep -c '' || true) 개가 기대 집합과 **정확히** 같다"
  else
    _bad "${name} — 줄 집합이 기대와 다르다. 사라진 줄: [${missing}] · 새로 생긴 줄: [${extra}] — runbook 의 그 줄을 바꿨다면 ${tail} 도 함께 바꾼다(바뀐 줄은 리뷰가 본다)"
  fi
}
# **수집이 백틱 펜스만 본다 — 그 전제를 고정한다**(v H1). 틸드 펜스(`~~~`)도 렌더링되는 코드 블록이라
# 그 안의 BAD 줄은 수집 밖이다(실측: GREEN). 이 문서는 백틱만 쓰므로 **틸드가 0 임을 단언**해 두면
# 그 꼴이 들어오는 날 붉어진다(수집을 넓히는 쪽은 산문 오탐을 키운다 — 제한 7 의 비용). 네 칸 들여쓰기
# 코드 블록은 산문 들여쓰기와 구별할 수 없어 제한에 등재한다.
tilde_fences="$(grep -cE '^[[:space:]]*~~~' "$RB" || true)"
if [ "$tilde_fences" = 0 ]; then
  _ok "runbook 에 틸드 펜스가 없다(수집이 백틱 펜스만 보는 전제 — 생기면 그 안이 수집 밖이라 여기서 선다)"
else
  _bad "runbook 에 틸드 펜스가 ${tilde_fences} 줄 생겼다 — 그 블록의 줄은 경로 수집 밖이다(펜스 인식을 넓히거나 백틱으로 바꾼다)"
fi
# **`/var/tmp/bidvector` 를 수집 필터에 더한다**(M15/15V r1, cr L-1). 앞 판의 필터는 §14.5 ③④ 가 만든
# 새 sink 다섯 줄 가운데 **한 줄만** 집었고(그 줄이 `/etc/bidvector-v2` 를 담아서 들어왔다) 나머지 넷은
# 래칫 밖이었다 — 둘째 `/var/tmp` sink 를 더하는 줄은 집합 등식도 전용 단언도 보지 못했다.
# 이제 집합 등식이 그 축까지 들고, 전용 단언(`col_log_*`)은 **순서** 전담으로 남는다.
dir_lines="$(_rb_code_lines | grep -E '/etc/bidvector-v2|/var/lib/bidvector-v2|/var/tmp/bidvector' | _rb_norm | _rb_sort || true)"
_rb_set_check "자격·상태 디렉터리 경로" "$dir_lines" "$(_rb_expect "$DIR_EXPECT")" "$DIR_EXPECT"
# **S-2** — `install … /dev/null` 은 **이미 채운 파일을 0 바이트로** 만든다(출력 없음 · rc 0). 도달
# 경로가 가깝다: §13.3 이 「root 전용으로 조이면 매 run 이 `exit 3`」을 가리키며 §13.2 의 꼴을 지목하므로,
# 권한을 고치러 그 블록을 다시 친 운영자가 방금 넣은 자격과 chat id 를 함께 날린다. 그 사고는 **경보까지
# 끈다** — 빈 파일 → relay `exit 3` → `OnFailure` → 경보가 **같은 빈 파일**을 읽고 `exit 2`.
# 그래서 가드(`test -e`)와 `install` 은 **같은 줄**에 둔다(줄을 쪼개면 이 술어가 가드를 못 본다).
# **여기도 「정확한 줄 집합」이다**(v F2). 앞 판은 `test -e` 라는 **글자의 존재**를 셌고, 그래서 가드를
# `&&` 로 **뒤집은** 줄이 통과했다 — 그 꼴은 「있을 때만 비운다」라서 채운 파일을 실제로 0 바이트로
# 만든다(실측). `;` 로 잇기 · 다른 파일(`prod.env`)을 보는 가드 · 권한 줄 자리에 `cp /dev/null` 추가도
# 전부 GREEN 이었다. 연산자·경로·절단 수단을 하나씩 열거하는 대신 **relay.env 에 쓰는 줄 전부**를 모아
# 고정 집합과 등식으로 묶는다(읽기·편집기 줄은 쓰기 어휘가 없어 모이지 않는다 — `sudo -e` 가 그렇다).
# 같은 처방을 자격 **파일** 축에도 쓴다. 라운드 1 의 동사 목록(`install|cp|tee|truncate|chown|chmod|dd`)은
# `sed -i`·`rm -f`·`mv`·`ex` 로 같은 파일을 비우는 줄을 통과시켰다(실측) — **`sed -i` 는 이 문서의 집안
# 관용구**라(§9.5 ① 이 그 꼴이다) 다음 저자가 고를 확률이 낮지 않았다. 이제 동사를 보지 않는다.
relayenv_lines="$(_rb_code_lines | grep 'relay\.env' | _rb_norm | _rb_sort || true)"
_rb_set_check "자격 파일(relay.env) 언급" "$relayenv_lines" "$(_rb_expect "$RELAYENV_EXPECT")" "$RELAYENV_EXPECT"
# **M15/15U — 자격 파일이 둘이 됐다.** `koneps.env` 는 조달청 서비스 키를 담고, §14 가 그 파일을 입에
# 담는다. S-2 의 사고 부류(이미 채운 자격 파일을 `install … /dev/null` 이 **말없이 0 바이트로** 만든다)는
# 파일 이름과 무관하므로 같은 처방을 이 축에도 둔다 — 동사를 보지 않고 **그 파일을 입에 담은 코드 블록 줄
# 전부**를 고정 집합과 묶는다. 이 파일이 비면 수집 run 이 기동 실패(1)로 끝난다.
# ── M15/15V(D-15V-5) — §14.5 ③ 의 로그 파일은 **0600 으로 먼저 만든 뒤** `tee` 가 쓴다 ─────
# 그 파일은 래퍼의 stderr 와 러너 출력 전부를 담고 `/var/tmp` 는 재부팅에도 남는다. 평소 umask(0022)가
# 만드는 `0644` 로 두지 않는 유일한 길은 **`tee` 보다 앞선 `install -m 600`** 이다(`tee` 는 있는 파일의
# mode 를 바꾸지 않는다 — 실측: 먼저 만들면 600 유지 · 안 만들면 644). 그래서 **순서**가 거동이다.
# 자리 이름은 하나로 두고(등재 줄 목록의 수집 필터 밖이라 그 래칫이 따라가지 않는다) 여기서 직접 센다.
# ── M15/15V r1(vr M-1 · cr L-2) — §14.5 ④ 의 전제 가드를 **돌려서** 잰다 ───────
# 앞 판은 줄 **존재**를 셋으로만 셌고(`if` 1 · `docker exec` 1 · `else` 1), 그래서 **막으려던 바로 그
# 회귀**가 지나갔다(실측: `docker exec` 를 `fi` 뒤로 옮겨도 · `PGUSER_`·`PGDB_` 조건을 지워도 GREEN).
# 정본 Phase 2.5 (1) 의 「문자열 술어 → 실행 층」으로 옮긴다: runbook 에서 그 토막을 **축어로 뽑아**
# 가짜 `docker` 앞에서 돌리고 **`docker exec` 가 불린 횟수**를 센다.
#
# ── M15/15V r2(vr H-1 · cr H-2) — **실행하는 것의 범위를 구성으로 묶는다** ─────
# r1 의 추출은 `_rb_code_lines`(펜스 경계를 버린 전 코드 줄)에서 첫 `^fi$` 까지였고, 그 토막을 이 host 의
# 평소 PATH·cwd 에서 돌렸다. 종단자가 한 글자 달라지면(`fi  # 주석` · `fi;` · 들여쓴 `fi`) 그 꼴이
# 스트림에서 **사라져** 추출이 문서 끝까지 간다 — 정적 실측: 세 꼴 모두 **62 줄**이고 그 안에
# `sudo -e /etc/bidvector-v2/prod.env` · `./tools/prod-health.sh --env-file …` · `shred -u …` ·
# `sudo systemctl enable --now …` 가 든다. r1 의 비공허 단언은 그 꼴을 **받는다**(62 ≥ 10 · psql 줄은
# 문서에 하나뿐이라 1). **하한은 상한이 아니다.** 품질 게이트가 운영 타이머를 켜고 운영 자격 파일을
# 편집기로 여는 길이므로 네 층으로 묶는다.
#  ⓐ 추출을 **시작 표지가 든 펜스 안**으로 묶는다(펜스를 이 awk 가 직접 센다). 종단자를 보지 못한 채
#     그 펜스가 닫히면 **아무것도 내지 않는다** → 0 줄 → `_bad`. 줄 수 **상한**과 「마지막 줄이 fi」도
#     함께 단언한다(하한만으로는 넓어진 꼴이 지나간다 — 그것이 이 지적이다).
#  ⓑ 실행은 추출이 검증된 **`_ok` 가지 안에서만** 한다(r1 은 판정과 무관하게 무조건 돌았다).
#  ⓒ 실행은 `env -i` + **열거한 이름만 든 전용 PATH**(`$T/qbin`) · stdin `/dev/null` · cwd `$T/qrun`
#     (저장소 밖이라 `./tools/*` 가 해석되지 않는다)에서 한다.
#  ⓓ 위험 이름은 **가짜를 두고 호출 0 회를 센다**. 「PATH 에 없음」 대신 이 쪽을 고른 이유: 없음은 그
#     순간의 PATH 만 말하고 호출을 **막지는 못하는데**(절대 경로·`command -p` 로 부르면 그만이다 —
#     실측으로 둘 다 격리 안에서 돌았다) 가짜는 넓어진 토막이 그 이름을 실제로 부를 때 **아무것도
#     하지 않으면서** 같은 계수로 그 사실을 보고한다. 그 계수가 공허하지 않다는 것은 **양성 대조**로
#     잰다(가짜를 직접 부르는 probe → 다섯 회 기록 · 그 가짜 shred·rm 이 지나간 파일이 그대로 남음).
#     「없음」은 열거 **밖** 이름으로 따로 잰다 — 그 단언이 재는 것은 **PATH 축 하나**이고, 절대 경로·
#     `command -p` 축은 아래 ⓔ 의 `bash -r` 가 받는다(vr M-1 = cr M-1).
#
# 가짜 `docker` 의 `config` 는 `$SHIM_CONFIG_FILE` 을 그대로 내므로 운영 env 파일을 열지 않는다
# (블록의 `--env-file` 경로는 가짜가 읽지 않는다 — 운영 자원 접촉 0).
#
# 일곱 cfg fixture — ④ 의 **여섯 조건을 하나씩** 받는다(M15/15V r2, cr M-1 · vr L-a). r1 은 둘
# (이름 빈 값 · 사용자 null)뿐이어서 나머지 넷을 지운 변이가 GREEN 이었다. 꼴은 `jq` 로 만든다
# (앞 판의 `sed` 치환은 값 모양이 바뀌는 날 조용히 아무것도 바꾸지 않는다).
jq -e '.services.postgres.environment | has("POSTGRES_USER") and has("POSTGRES_DB")' "$T/cfg.json" \
  >/dev/null || _die "compose config fixture 에 postgres 자격 키가 없다 — ④ fixture 를 만들 수 없다(판정 불가)" 2
_q_fixture() { # <꼬리> <jq 식>
  jq -c "$2" "$T/cfg.json" > "$T/cfg-q-$1.json" \
    || _die "④ cfg fixture 를 만들지 못했다: $1 — 판정 불가" 2
}
_q_fixture ok        '.'
_q_fixture noname    '.name = ""'
_q_fixture namenull  '.name = "null"'
_q_fixture useremp   '.services.postgres.environment.POSTGRES_USER = ""'
_q_fixture usernull  'del(.services.postgres.environment.POSTGRES_USER)'
_q_fixture dbemp     '.services.postgres.environment.POSTGRES_DB = ""'
_q_fixture dbnull    'del(.services.postgres.environment.POSTGRES_DB)'
# ⓒ 격리 실행 환경 — 열거한 이름만 든 PATH, 빈 환경, 저장소 밖 cwd.
# **열거에서 `bash` 와 `grep` 을 뺐다**(계약 갱신 ⑥ · 리뷰 r4 M-1). `bash` 가 PATH 에 있으면
# restricted 셸이 그 이름으로 부른 자식이 **제한 없는** 셸이다(rbash 의 고전적 탈출 — 실측으로
# 격리 밖 쓰기가 됐다). 가짜 `docker` 는 shebang 을 `$QBASH` **절대 경로**로 박아 그 이름 없이
# 돈다(가드가 만든 신뢰 스크립트이므로 제한 밖에서 도는 것이 맞다 — 그리고 `-r` 는 애초에 자식에게
# 물려지지 않는다, 제한 14). `grep` 은 가짜의 둘째 env 분기 하나에만 쓰이고 ④ 는 그 분기를 타지
# 않는다(없으면 127 로 그 `&&` 가 거짓이 되어 같은 자리로 떨어진다 — 아래 계수로 확인한다).
# **`cat` 은 못 뺀다** — 가짜가 cfg fixture 를 그것으로 낸다(builtin 으로 바꾸면 공유 shim 이
# 갈라진다). 등재본 등식이 실행되는 글자를 고정하므로 그 남은 읽기 도구의 사정거리는 **리뷰된
# 그 한 장**이다.
Q_REAL_TOOLS=(cat jq)                                 # 가짜 docker 가 cfg fixture 를 내는 데 쓰는 것
Q_DANGER_TOOLS=(sudo systemctl journalctl shred rm)   # 넓어진 토막이 부르는 이름 — 가짜로 둔다
Q_UNLISTED_TOOLS=(sed awk paste bc)                   # 열거 밖 — 해석되지 않아야 한다
mkdir -p "$T/qbin" "$T/qrun"
for _t in "${Q_REAL_TOOLS[@]}"; do
  _p="$(command -v "$_t" || true)"
  [ -n "$_p" ] || _die "격리 PATH 에 넣을 ${_t} 를 찾지 못했다 — 판정 불가" 2
  ln -sf "$_p" "$T/qbin/$_t"
done
QBASH="$(command -v bash)"
[ -n "$QBASH" ] || _die "bash 자리를 찾지 못했다 — 판정 불가" 2
# **토막이 정한 `SHIM_*` 가 가짜에 닿지 않게 한다**(마지막 묶음 — vr M-1). 가짜 `docker` 는
# `>> "${SHIM_LOG}"`(append · 내용은 argv) · `: > "$SHIM_RUN_MARKER"`(truncate) · `cat "$SHIM_CONFIG_FILE"`
# (read)를 하고, 토막은 **대입 접두**로 그 값을 정할 수 있다(`-r` 는 `SHIM_LOG=… docker` 를 막지
# 않는다 — PATH·SHELL 따위만 막는다). 리뷰가 그 꼴로 격리 밖 append 와 0 바이트 truncate 를
# 실측했다. 위험 이름 가짜 다섯도 같은 꼴이었다.
#
# 변수마다 거르는 대신 **자리를 하나로 묶는다**: 진짜 가짜는 `$T/qreal/` (PATH 밖)에 두고, PATH 에
# 놓는 것은 **`env -i` 로 들어가 가드가 정한 값만 물려 그것을 부르는 얇은 래퍼**다. 그러면 토막이
# 무엇을 대입해도 래퍼의 `env -i` 가 **전부 버린다** — 한 자리에서 부류가 닫히고 `SHIM_*` 열거가
# 필요 없다. 현재 cfg fixture 자리는 **파일**로 넘긴다(환경이 아니라서 토막이 못 바꾼다).
mkdir -p "$T/qreal"
sed "1s|.*|#!${QBASH}|" "$T/bin/docker" > "$T/qreal/docker"
chmod +x "$T/qreal/docker"
head -n1 "$T/qreal/docker" | grep -qxF "#!${QBASH}" \
  || _die "가짜 docker 의 shebang 을 절대 경로로 박지 못했다 — 전용 PATH 에서 bash 를 뺄 수 없다(판정 불가)" 2
Q_CFG_CURRENT="$T/q-cfg-current"
printf '%s\n' "$T/cfg-q-ok.json" > "$Q_CFG_CURRENT"
QENV="$(command -v env)"
[ -n "$QENV" ] || _die "env 자리를 찾지 못했다 — 판정 불가" 2
# `env` 도 **절대 경로**로 부른다 — 래퍼는 전용 PATH 를 물려받아 돌므로 그 이름이 거기 없다
# (첫 판은 `exec env: not found` 로 가짜가 아예 안 돌았고 측정이 0 이 됐다).
{ printf '#!%s\n' "$QBASH"
  printf '%s\n' '# 얇은 래퍼 — 토막이 정한 환경을 전부 버리고 가드가 박은 값만 물려 진짜 가짜를 부른다.'
  printf 'exec %s -i "PATH=%s" "SHIM_LOG=%s" "SHIM_CONFIG_FILE=$(<%s)" %s "$@"\n' \
    "$QENV" "$T/qbin" "$SHIM_LOG" "$Q_CFG_CURRENT" "$T/qreal/docker"
} > "$T/qbin/docker"
chmod +x "$T/qbin/docker"
for _t in "${Q_DANGER_TOOLS[@]}"; do
  # shebang 은 절대 경로로(전용 PATH 에 `bash` 가 없으므로 `/usr/bin/env bash` 는 127 로 죽고
  # **가짜가 기록을 남기지 못한다** — 양성 대조가 그 실수를 잡았다: 기록 0 회), 기록 자리는
  # **축어로 박는다**(`${SHIM_LOG}` 를 읽으면 토막이 대입 접두로 그 자리를 옮긴다 — vr M-1).
  { printf '#!%s\n' "$QBASH"
    printf '%s\n' '# 위험 이름의 가짜 — argv 만 적고 **아무것도 하지 않는다**(prod-guards-check 전용).'
    printf 'printf %s "${0##*/}" "$*" >> %s\n' "'%s %s\\n'" "'$SHIM_LOG'"
    printf 'exit 0\n'
  } > "$T/qbin/$_t"
  chmod +x "$T/qbin/$_t"
done
unset _t _p
Q_DANGER_RE="$(printf '%s|' "${Q_DANGER_TOOLS[@]}")"; Q_DANGER_RE="${Q_DANGER_RE%|}"
q_danger_n=0
q_danger_hit=""
q_denied=""
_q_run() { # <돌릴 스크립트> <cfg fixture> → q_exec_n 세우고 위험 호출을 q_danger_n 에 누적
  : > "$SHIM_LOG"
  printf '%s\n' "$2" > "$Q_CFG_CURRENT"   # 래퍼가 **파일에서** 읽는다(환경이 아니라 토막이 못 바꾼다)
  ( cd "$T/qrun" && env -i "PATH=$T/qbin" \
      "$QBASH" -r "$1" ) > "$T/qout" 2> "$T/qerr" < /dev/null || true
  q_exec_n="$(grep -cE '^docker exec ' "$SHIM_LOG" || true)"
  q_danger_n=$(( q_danger_n + $(grep -cE "^(${Q_DANGER_RE}) " "$SHIM_LOG" || true) ))
  q_danger_hit="${q_danger_hit}$(grep -E "^(${Q_DANGER_RE}) " "$SHIM_LOG" | tr '\n' ';' || true)"
  # **왜 못 돌았는지를 그 자리에서 집는다**(cr L-2) — 앞 판은 `q_ok_n` 이 0 이면 「질의가 if 안에
  # 있는지 확인한다」로 **구조**를 짚었다. 격리 PATH 의 열거가 가짜 docker 의 필요와 어긋나거나
  # `-r` 이 토막의 한 줄을 막아도 같은 문면이 났다 — 다음 사람이 엉뚱한 자리를 본다.
  q_denied="${q_denied}$(grep -oE '(command not found|restricted)' "$T/qerr" | LC_ALL=C sort -u | tr '\n' ',' || true)"
}
q_bin_got="$(ls -1 "$T/qbin" | LC_ALL=C sort | tr '\n' ' ' || true)"
q_bin_want="$(printf '%s\n' docker "${Q_REAL_TOOLS[@]}" "${Q_DANGER_TOOLS[@]}" | LC_ALL=C sort | tr '\n' ' ')"
if [ "$q_bin_got" = "$q_bin_want" ]; then
  _ok "④ 격리 PATH 가 열거한 이름 그대로다(${q_bin_want}) — 그 디렉터리 하나가 PATH 전부다"
else
  _bad "④ 격리 PATH 의 이름 집합이 열거와 다르다: 받은 [${q_bin_got}] · 기대 [${q_bin_want}] — 이름을 더하거나 뺐으면 열거도 함께 바꾼다(그 집합이 토막이 쓸 수 있는 도구 전부다)"
fi
q_unlisted="$(env -i "PATH=$T/qbin" "$QBASH" -c 'for _u in "$@"; do command -v "$_u" || true; done' _ \
  "${Q_UNLISTED_TOOLS[@]}" < /dev/null | tr '\n' ' ' || true)"
if [ -z "${q_unlisted// /}" ]; then
  _ok "열거 밖 이름 ${#Q_UNLISTED_TOOLS[@]} 개(${Q_UNLISTED_TOOLS[*]})가 **그 PATH 로는** 해석되지 않는다 — 절대 경로와 command -p 는 별개이고(그래서 위험 이름은 가짜로 세고, 실행은 bash -r 로 한다) 이 단언이 재는 것은 PATH 축 하나다"
else
  _bad "열거 밖 이름이 그 PATH 로 해석된다: ${q_unlisted}— PATH 가 새지 않는지 본다(격리가 열리면 아래 「호출 0」이 아무것도 뜻하지 않는다)"
fi
# **양성 대조** — 가짜가 살아 있고 계수가 움직인다는 것을 먼저 잰다. 이것이 없으면 아래 「호출 0」은
# 「아무도 부르지 않았다」와 「계수가 죽었다」를 구별하지 못한다(이 저장소가 거듭 밟은 꼴이다).
: > "$T/qrun/probe-target"
cat > "$T/qprobe.sh" <<'QPROBE'
sudo -n true
systemctl is-active bidvector-collection.timer
journalctl -u bidvector-collection -n 1
shred -u probe-target
rm -f probe-target
QPROBE
_q_run "$T/qprobe.sh" "$T/cfg-q-ok.json"
if [ "$q_danger_n" = "${#Q_DANGER_TOOLS[@]}" ] && [ -e "$T/qrun/probe-target" ]; then
  _ok "위험 이름 가짜가 산다 — 양성 대조에서 ${q_danger_n} 회 기록되고, 그 가짜 shred·rm 이 지나간 파일은 **그대로 있다**(계수가 살아 있고 가짜는 아무것도 하지 않는다)"
else
  _bad "위험 이름 가짜의 양성 대조가 어긋났다 — 기록 ${q_danger_n} 회(${#Q_DANGER_TOOLS[@]} 이어야) · probe 대상 파일 잔존 $([ -e "$T/qrun/probe-target" ] && echo 있음 || echo 없음). 계수가 죽었으면 아래 「호출 0」은 공허하다"
fi
q_danger_n=0
q_danger_hit=""
# **`bash -r` 양성 대조** — restricted 가 실제로 켜져 있고 그 일곱 축을 거절하는지 먼저 잰다. 이것이
# 없으면 「`-r` 로 돌린다」는 선언일 뿐이다(플래그가 조용히 먹지 않는 판·꼴이 있을 수 있고, 그러면
# 아래 측정은 r2 의 격리와 똑같은 것을 재면서 더 센 말을 하게 된다). 대상은 전부 무해하다 —
# 쓰기는 `$T/qrun` 아래, 읽기는 `/dev/null`, 소켓은 localhost.
cat > "$T/qrestricted.sh" <<'QREST'
/usr/bin/true
command -p true
printf x > rbw-redirect
exec 3> rbw-exec
cd /
. /dev/null
exec 9<>/dev/tcp/127.0.0.1/22
QREST
_q_run "$T/qrestricted.sh" "$T/cfg-q-ok.json"
q_rest_n="$(grep -cE 'restricted' "$T/qerr" || true)"
q_rest_files="$(ls -A "$T/qrun" | grep -c '^rbw-' || true)"
if [ "$q_rest_n" -ge 7 ] && [ "$q_rest_files" = 0 ]; then
  _ok "bash -r 가 켜져 있고 일곱 축을 거절한다(restricted 줄 ${q_rest_n}) — 절대 경로 명령 · command -p · 출력 리다이렉션 · exec 리다이렉션 · cd · source · /dev/tcp. 그 probe 가 만들려던 파일 **0 개**(격리 PATH 만으로는 일곱 다 돌았다 — 그것이 이 층을 더한 사유다)"
else
  _bad "bash -r 양성 대조가 어긋났다 — restricted 줄 ${q_rest_n}(7 이상이어야) · probe 가 남긴 파일 ${q_rest_files} 개(0 이어야). 플래그가 먹지 않으면 절대 경로·command -p·리다이렉션 축이 열린 채다: $(head -c 200 "$T/qerr" | tr '\n' ' ' || true)"
fi
q_denied=""
# **`SHIM_*` 양성 probe**(마지막 묶음 — vr M-1). 토막이 대입 접두로 가짜의 기록 자리·절단 자리를
# 정할 수 있었다(실측: 임의 경로 append · 임의 경로 0 바이트). 얇은 래퍼의 `env -i` 가 그것을
# 버리는지 **세 축으로** 잰다 — ① 토막이 고른 자리에 아무것도 생기지 않음 ② 미리 넣어 둔 바이트가
# 보존됨 ③ **가드가 박은 자리에는 두 줄이 들어옴**(가짜가 실제로 돌았다는 비공허 — 이것이 없으면
# 「안 생겼다」는 「아무것도 안 돌았다」와 같은 값이다).
printf 'keep-me\n' > "$T/qrun/keep-me"
cat > "$T/qshimvar.sh" <<'QSHIMVAR'
SHIM_LOG=esc-shimlog docker version
SHIM_RUN_MARKER=keep-me docker compose run x
QSHIMVAR
_q_run "$T/qshimvar.sh" "$T/cfg-q-ok.json"
q_shimvar_log="$(grep -c '^docker ' "$SHIM_LOG" || true)"
q_shimvar_keep="$(cat "$T/qrun/keep-me" 2>/dev/null || true)"
if [ ! -e "$T/qrun/esc-shimlog" ] && [ "$q_shimvar_keep" = keep-me ] && [ "$q_shimvar_log" = 2 ]; then
  _ok "토막이 정한 SHIM_* 가 가짜에 닿지 않는다 — 토막이 고른 기록 자리는 **생기지 않았고**, 절단 자리의 바이트는 **보존됐고**, 가드가 박은 자리에는 docker 줄 ${q_shimvar_log} 개가 들어왔다(가짜가 실제로 돌았다)"
else
  _bad "토막이 정한 SHIM_* 가 가짜에 닿는다 — 토막이 고른 기록 자리 $([ -e "$T/qrun/esc-shimlog" ] && echo 있음 || echo 없음) · 절단 자리 내용 [${q_shimvar_keep}](keep-me 이어야) · 가드 자리의 docker 줄 ${q_shimvar_log}(2 이어야). 래퍼의 env -i 가 토막의 대입을 버리지 못하면 임의 경로 append·0 바이트 truncate 가 된다"
fi
q_danger_n=0
q_danger_hit=""
q_denied=""
# ── 계약 갱신 ⑥ — 「뽑아서 실행」에서 **「등재본과 같음을 보고, 등재본을 실행」**으로 ─────────
# 같은 축의 지적이 세 번 돌았다(범위 상한 없음 → 격리가 PATH 만 막음 → 꼴 검사가 대입 접두·단일
# `&`·조립 경로에서 열리고 **자기 실패에서 통과**). 세 번 다 처방이 **열거**였다 — 임의의 셸 문면을
# 실행하면서 「해로운 꼴」을 세는 한 그 집합은 닫히지 않는다(리뷰가 게이트 GREEN 인 채 격리 밖 쓰기를
# 실측했다: `X=1 bash -c …` 대입 접두 · 단일 `&` · 조립 경로의 `jq` 읽기 · 등재된 `bash` 가 `-r` 를
# 벗긴다).
#
# 구성으로 닫는다. **실행되는 글자를 리뷰된 한 장으로 고정한다** — 「무엇이 실행될 수 있는가」가
# 검사기의 사정거리가 아니라 **저장소의 그 파일**이 된다.
#  ㉮ runbook §14.5 ④ 의 그 펜스 **본문 전체**를 뽑아 등재본과 **바이트로** 견준다(`cmp`). 다르면
#     `_bad` 이고 **아무것도 실행하지 않는다**. runbook 의 ④ 를 고치는 사람은 등재본을 함께 고치고
#     그 diff 가 리뷰를 지난다(등재 줄 래칫과 같은 규율).
#  ㉯ 돌리는 것은 추출본이 아니라 **등재본**이다. 그 안에서 측정 토막(`CFG=` ~ 닫는 `fi`)을 잘라
#     쓴다 — 자르는 원천이 저장소의 파일이므로 종단자·상한 검사는 **비공허 확인**으로 남는다.
#  ㉰ 실행 전 꼴 검사는 **걷었다**. 그 층은 발견을 출력하고 빈 출력을 통과로 읽어 **검사기의 모든
#     내부 실패가 통과**였고(awk 가 깨지거나 heredoc 종단자가 어긋나면 삼킨다), 세 층 가운데 혼자
#     양성 대조가 없었다. 등식이 그 층의 일을 **더 좁게** 한다.
#  ㉱ 깊이 방어는 남긴다 — `env -i` · 전용 PATH · `bash -r` · stdin `/dev/null` · 저장소 밖 cwd ·
#     위험 이름 가짜와 그 양성 대조 · `-r` 양성 probe.
STEP4_EXPECT=config/quality/runbook-collection-step4-block.txt
[ -r "$STEP4_EXPECT" ] || _die "④ 등재본을 읽지 못했다: ${STEP4_EXPECT}(옮겨졌거나 지워졌다) · 판정 불가" 2
q_fence="$T/q-fence.txt"
# 시작 표지가 **든 그 펜스**의 본문을 바이트 그대로. 다른 펜스는 모으고 버린다(섞일 길이 없다).
awk '
  /^[[:space:]]*```/ {
    if (infence) {
      if (hit) { for (i = 1; i <= n; i++) print buf[i]; exit }
      infence = 0; n = 0; hit = 0
    } else { infence = 1; n = 0; hit = 0 }
    next
  }
  infence { buf[++n] = $0; if ($0 ~ /^CFG="\$\(docker compose/) hit = 1 }
' "$RB" > "$q_fence"
q_fence_n="$(grep -c '' "$q_fence" || true)"
q_marker_n="$(grep -c '^CFG="\$(docker compose' "$RB" || true)"
q_expect_psql="$(grep -cE '^docker exec -i "\$\{P\}-postgres-1" psql ' "$STEP4_EXPECT" || true)"
q_cmp_rc=0
cmp -s "$q_fence" "$STEP4_EXPECT" || q_cmp_rc=$?
# **등재본이 심링크면 받지 않는다**(vr L-a). 등식 뒤에 같은 이름을 **두 번** 읽으므로(`cmp` ·
# 자르는 awk) 대상이 저장소 밖이면 그 사이에 바뀔 수 있다 — `stat` 이 기본 `lstat` 인 것과 같은
# 부류의 자리다(이 slice 가 15U 에서 한 번 밟았다).
q_expect_link=no
[ ! -L "$STEP4_EXPECT" ] || q_expect_link=yes
# 비공허: 등식이 「둘 다 비었다」로 참이 되지 않게 한다. 표지가 문서에 하나라는 것은 추출이 **그**
# 펜스라는 진술이고, psql 줄 하나는 등재본이 측정 대상을 담는다는 진술이다.
if [ "$q_cmp_rc" = 0 ] && [ "$q_fence_n" -ge 20 ] && [ "$q_marker_n" = 1 ] && [ "$q_expect_psql" = 1 ] \
   && [ "$q_expect_link" = no ]; then
  _ok "runbook §14.5 ④ 펜스 본문이 등재본과 **바이트로 같다**(${q_fence_n} 줄 · 시작 표지 문서에 1 회 · 등재본의 psql 줄 1 · 등재본은 심링크가 아니다) — 아래에서 돌리는 것은 그 등재본이다"
else
  _bad "④ 펜스 본문과 등재본이 다르다(cmp rc ${q_cmp_rc} · 펜스 ${q_fence_n} 줄 · 표지 ${q_marker_n} 회 · 등재본 psql ${q_expect_psql} 줄 · 심링크 ${q_expect_link}) — **아무것도 실행하지 않았다**. runbook §14.5 ④ 를 고쳤으면 ${STEP4_EXPECT} 를 **같은 커밋에서** 맞춘다(그 diff 가 리뷰를 지난다). **그 줄이 경로 래칫에도 들면 맞출 파일이 셋이다** — 오늘 그런 줄은 CFG= 줄과 _pages 줄 둘이고 셋째는 ${DIR_EXPECT} 다. 차이: $(diff "$STEP4_EXPECT" "$q_fence" 2>/dev/null | head -c 300 | tr '\n' '~' || true)"
fi
# ㉯ 돌릴 토막은 **등재본에서** 자른다.
q_block="$T/q-block.sh"
awk '
  !collecting && /^CFG="\$\(docker compose/ { collecting = 1 }
  collecting && !closed { buf[++n] = $0 }
  collecting && !closed && /^fi$/ { closed = 1 }
  END { if (closed) for (i = 1; i <= n; i++) print buf[i] }
' "$STEP4_EXPECT" > "$q_block"
q_block_n="$(grep -c '' "$q_block" || true)"
q_block_exec="$(grep -cE '^docker exec -i "\$\{P\}-postgres-1" psql ' "$q_block" || true)"
q_block_last="$(tail -n1 "$q_block" 2>/dev/null || true)"
# 사유별 문면(vr L-1 · r4 L-b 정정) — 하한 미달을 「종단자」로 부르지 않고, 0 줄에 안쪽 `fi` 사유가
# 함께 붙지 않게 사유를 **배타적으로** 짠다.
q_why=""
if [ "$q_block_n" = 0 ]; then
  q_why="닫는 fi 를 보지 못해 아무것도 자르지 못했다(0 줄) — 등재본에 시작 표지나 닫는 fi 가 없다"
else
  [ "$q_block_n" -ge 10 ] || q_why="${q_why}자른 토막이 하한보다 짧다(${q_block_n} 줄 — 안쪽 fi 에서 먼저 끊겼을 수 있다) · "
  [ "$q_block_n" -le 40 ] || q_why="${q_why}상한 40 줄을 넘었다(${q_block_n} 줄) · "
  [ "$q_block_exec" = 1 ] || q_why="${q_why}psql 호출 줄이 ${q_block_exec} 개다(1 이어야) · "
  [ "$q_block_last" = fi ] || q_why="${q_why}마지막 줄이 닫는 fi 가 아니다([${q_block_last}]) · "
  q_why="${q_why%· }"
fi
# **실행 원천이 등재본이라는 것의 상주 증인**(cr L-2). 정상 상태에서 두 파일은 바이트로 같으므로
# 자르는 원천을 runbook 쪽으로 되돌리는 변이는 **결과가 같아 GREEN** 이다 — 설계의 중심 진술에
# 증인이 없었다. 둘을 둔다: ① 자른 줄이 전부 등재본에 있는가(두 파일이 다른 판에서 선다)
# ② **가드 자신의 그 한 줄이 등재본을 읽는가**(문자열 술어임을 안다 — 그러나 이 축을 재는 다른
# 길이 없고, 원천을 바꾸는 편집은 정확히 그 줄을 지난다).
q_cut_extra="$(LC_ALL=C comm -23 <(LC_ALL=C sort -u "$q_block") <(LC_ALL=C sort -u "$STEP4_EXPECT") | tr '\n' '~' || true)"
q_src_n="$(grep -cxF "' \"\$STEP4_EXPECT\" > \"\$q_block\"" "${BASH_SOURCE[0]}" || true)"
if [ -z "$q_cut_extra" ] && [ "$q_src_n" = 1 ]; then
  _ok "자른 토막의 원천이 등재본이다 — 자른 줄 가운데 등재본에 없는 것이 0 이고, 자르는 그 한 줄이 등재본을 읽는다(원천을 runbook 쪽으로 되돌리는 편집은 그 줄을 지난다)"
else
  _bad "자른 토막의 원천이 등재본인지 서지 않는다 — 등재본에 없는 줄 [${q_cut_extra}] · 자르는 줄의 원천 인자 계수 ${q_src_n}(1 이어야). 실행되는 글자는 **등재본**이어야 한다(계약 갱신 ⑥)"
fi
# **등재본의 실행 구간에 살아 있는 백틱 0**(cr L-1). 이 파일은 이제 **실행되는 셸 스크립트**인데
# `BACKTICK_FILES` 밖이다. 그대로 더하면 `SQL` heredoc 본문의 SQL 주석 백틱이 오탐으로 붉으므로,
# 자른 토막을 **인용 heredoc 본문을 데이터로 건너뛰는 모드**로 훑는다(bash 가 그 파일에 하는 일과
# 같다). 실행 구간의 다른 줄에 살아 있는 백틱이 들어오면 여기서 선다.
q_bt_block="$(awk -v SKIPHD=1 -f "$T/backtick-scan.awk" "$q_block" | grep -E '^(LIVE|STOP) ' | tr '\n' '~' || true)"
if [ -z "$q_bt_block" ]; then
  _ok "등재본의 실행 구간에 살아 있는 백틱이 0 이다(인용 heredoc 본문은 데이터로 건너뛴다 — 그 안의 SQL 주석 백틱은 셸이 보지 않는다)"
else
  _bad "등재본의 실행 구간에 살아 있는 백틱이 있다: ${q_bt_block}— 그 자리는 격리 안에서 **실행된다**. 걷는다"
fi
if [ "$q_cmp_rc" = 0 ] && [ -z "$q_why" ]; then
  _ok "등재본에서 측정 토막을 잘랐다(${q_block_n} 줄 · 상한 40 · psql 호출 한 줄 · 마지막 줄이 닫는 fi) — 아래 측정이 공허하지 않다"
  # ㉯ 실행은 여기서만 — 바이트 등식과 비공허를 **둘 다** 지났을 때다.
  _q_run "$q_block" "$T/cfg-q-ok.json";       q_ok_n="$q_exec_n"
  _q_run "$q_block" "$T/cfg-q-noname.json";   q_noname_n="$q_exec_n"
  _q_run "$q_block" "$T/cfg-q-namenull.json"; q_namenull_n="$q_exec_n"
  _q_run "$q_block" "$T/cfg-q-useremp.json";  q_useremp_n="$q_exec_n"
  _q_run "$q_block" "$T/cfg-q-usernull.json"; q_usernull_n="$q_exec_n"
  _q_run "$q_block" "$T/cfg-q-dbemp.json";    q_dbemp_n="$q_exec_n"
  _q_run "$q_block" "$T/cfg-q-dbnull.json";   q_dbnull_n="$q_exec_n"
  q_blocked="${q_noname_n}${q_namenull_n}${q_useremp_n}${q_usernull_n}${q_dbemp_n}${q_dbnull_n}"
  if [ "$q_ok_n" = 1 ] && [ "$q_blocked" = 000000 ]; then
    _ok "④ 토막을 일곱 꼴로 돌려 쟀다 — 정상 psql 1 회 · 여섯 결손 꼴(이름 빈 값·이름 null·사용자 빈 값·사용자 null·DB 빈 값·DB null) 모두 0 회"
  else
    _bad "④ 토막이 결손 값에서 질의를 막지 못한다 — 정상 ${q_ok_n}(1 이어야) · 이름 빈 값 ${q_noname_n} · 이름 null ${q_namenull_n} · 사용자 빈 값 ${q_useremp_n} · 사용자 null ${q_usernull_n} · DB 빈 값 ${q_dbemp_n} · DB null ${q_dbnull_n}(여섯 다 0 이어야). 질의가 'if …; then' **안**에 있고 세 값 모두 -n 과 != null 로 보는지 확인한다${q_denied:+ ── 다만 격리가 거절한 흔적이 있다(${q_denied}): 구조가 아니라 **PATH 열거**(${q_bin_want}) 또는 bash -r 가 토막의 한 줄을 막은 것이다. 그 줄은 다음 stderr 가 가리킨다: $(head -c 200 "$T/qerr" | tr '\n' ' ' || true)}"
  fi
  # 위험 이름 호출 0 — 깊이 방어가 실제로 아무것도 부르지 않았다는 **실행 층** 진술.
  if [ "$q_danger_n" = 0 ]; then
    _ok "④ 토막을 일곱 꼴로 돌리는 동안 위험 이름 호출 0 회(${Q_DANGER_TOOLS[*]})"
  else
    _bad "④ 토막 실행이 위험 이름을 ${q_danger_n} 회 불렀다: ${q_danger_hit}— 등재본에 그 이름을 부르는 줄이 들어왔다(그 줄은 리뷰를 지났어야 한다). 가짜가 받아 **아무 일도 일어나지 않았다**"
  fi
else
  _bad "④ 측정 토막을 쓸 수 없어 **실행하지 않았다** — ${q_why:-등재본이 펜스와 다르다(위 등식 참조)}"
fi
COL_LOG=/var/tmp/bidvector-collection-step3.log
col_log_lines="$(_rb_code_lines | grep -F "$COL_LOG" | _rb_norm || true)"
# 꼬리의 `&& \` 를 받는다(vr L-5 가 `install` 실패를 보게 하려고 그 줄을 `&&` 로 이었다) — 앵커는
# 명령과 **정확한 경로**에 그대로 둔다.
# **주석 줄은 어느 계수도 세지 않는다**(M15/15V r2, cr L-5 — r1 은 제거 계수만 고쳐 비대칭이 남았다:
# `tee` 는 앵커가 없어 주석 달린 `# ./tools/… | tee …` 도 셌다). 한 번 걷어 네 자리가 같은 모집단을
# 본다. `_rb_norm` 이 줄 머리 공백을 걷으므로 첫 글자가 `#` 인지만 보면 된다.
col_log_code="$(printf '%s\n' "$col_log_lines" | grep -v '^#' || true)"
col_log_install_n="$(printf '%s\n' "$col_log_code" | grep -cE "^install -m 600 /dev/null ${COL_LOG}( &&.*)?\$" || true)"
col_log_tee_n="$(printf '%s\n' "$col_log_code" | grep -cF "| tee ${COL_LOG}" || true)"
# **주석 줄은 세지 않는다**(M15/15V r1, vr L-4) — 앞 판은 그 줄 앞에 `# ` 를 붙여도 초록이었다(실측).
# `_rb_norm` 이 줄 머리 공백을 걷으므로 첫 글자가 `#` 인지만 보면 된다.
col_log_rm_n="$(printf '%s\n' "$col_log_code" | grep -cE "(shred -u|rm -f) ${COL_LOG}" || true)"
# 순서: `install` 줄이 `tee` 줄보다 **앞**이어야 한다. 수집 순서가 문서 순서다.
# `|| true` — 무매치(`grep` exit 1)가 `set -e` 아래에서 **게이트를 죽이지 않게** 한다. 죽은 게이트는
# 판정이 아니라 침묵이다(이 라운드의 변이가 그 꼴을 드러냈다 — exit 1 · BAD 0 · 요약 줄 없음).
col_log_install_at="$(printf '%s\n' "$col_log_code" | grep -nE "^install -m 600 /dev/null ${COL_LOG}( &&.*)?\$" | head -n1 | cut -d: -f1 || true)"
col_log_tee_at="$(printf '%s\n' "$col_log_code" | grep -nF "| tee ${COL_LOG}" | head -n1 | cut -d: -f1 || true)"
if [ "$col_log_install_n" = 1 ] && [ "$col_log_tee_n" = 1 ] && [ "$col_log_rm_n" -ge 1 ] \
   && [ -n "$col_log_install_at" ] && [ -n "$col_log_tee_at" ] && [ "$col_log_install_at" -lt "$col_log_tee_at" ]; then
  _ok "runbook 의 ③ 로그 파일은 0600 으로 먼저 만들고(install 1 줄 · tee 보다 앞) 지우는 줄이 있다(${col_log_rm_n})"
else
  _bad "③ 로그 파일의 모양·순서가 어긋났다 — install ${col_log_install_n} 줄(자리 ${col_log_install_at:-?}) · tee ${col_log_tee_n} 줄(자리 ${col_log_tee_at:-?}) · 제거 ${col_log_rm_n} 줄. 먼저 만들지 않으면 평소 umask 에서 0644 로 생기고 tee 는 그 mode 를 바꾸지 않는다"
fi
konepsenv_lines="$(_rb_code_lines | grep 'koneps\.env' | _rb_norm | _rb_sort || true)"
_rb_set_check "자격 파일(koneps.env) 언급" "$konepsenv_lines" "$(_rb_expect "$KONEPSENV_EXPECT")" "$KONEPSENV_EXPECT"

# ── M15/15R(S-4 · S-9) — 경보 unit 의 자격 통로와 core dump ──────────────────────
# §13.3 은 relay unit 에서 `EnvironmentFile=` 을 **일부러 걷으면서** 사유로 `/proc/<pid>/environ` 축을
# 든다. 그런데 **같은 자격을 읽는 경보 unit** 이 그 통로를 그대로 썼고, 그것을 받아들인 사유는
# 「오늘은 relay 와 같은 배선을 쓰는 쪽을 골랐다」였다 — 15Q 에서 그 전제가 사라졌다. 비용은 0 이다:
# 파일이 `deploy:deploy 0600` 이고 경보가 `User=deploy` 라 스크립트가 직접 읽으며, 파일 갈래를 환경
# 갈래보다 **먼저** 본다. 파일 부재도 여전히 스크립트의 `exit 2` 한 창구로 모인다.
#
# **줄 머리 지시만 센다** — 산문·주석의 `EnvironmentFile=` 언급은 걸리지 않아야 한다(§13.3 은 「쓰지
# 않는다」는 판단을 그 글자로 적는다). 아래 둘째 계수가 그 **오탐 대조**다: 파일에 그 글자가 여럿
# 있는데도 첫째 계수가 0 이어야 앵커가 실제로 가르고 있다는 뜻이다.
# **systemd 가 받는 꼴을 전부 앵커에 넣는다**(v F5). 앞 판은 `^EnvironmentFile=` 라 **등호 앞뒤 공백**과
# **줄 머리 공백**을 놓쳤고(systemd 는 둘 다 받는다) 그 꼴로 되살린 변이가 GREEN 이었다. 주석(`#`·`;`)
# 으로 시작하는 줄은 지시가 아니므로 뺀다 — 그것이 산문 오탐 대조와 같은 자리다.
# **같은 통로를 여는 둘째 지시도 본다**(cr L-4): `Environment=` 로 그 두 키를 직접 실으면 막은 축
# (`/proc/<pid>/environ`)이 그대로 다시 열린다.
ENVF_DIRECTIVE='^[[:space:]]*EnvironmentFile[[:space:]]*='
envf_relay="$(grep -cE "${ENVF_DIRECTIVE}[^=]*relay\.env" "$RB" || true)"
envf_mentions="$(grep -cE 'EnvironmentFile' "$RB" || true)"
envkey_inline="$(grep -cE '^[[:space:]]*Environment[[:space:]]*=.*BIDVECTOR_NOTIFICATION_TELEGRAM_(BOT_CREDENTIAL|CHAT_ID)' "$RB" || true)"
if [ "$envf_relay" = 0 ] && [ "$envkey_inline" = 0 ] && [ "$envf_mentions" -ge 1 ]; then
  _ok "runbook 의 어떤 EnvironmentFile·Environment 지시도 자격을 환경에 올리지 않는다(산문 언급 ${envf_mentions} 건은 세지 않는다)"
else
  _bad "자격을 환경에 올리는 지시가 있다 — EnvironmentFile→relay.env ${envf_relay} 줄 · Environment= 로 그 키 ${envkey_inline} 줄(둘 다 0 이어야 한다 · 문서의 그 글자 전체는 ${envf_mentions} 건)"
fi
# **core dump** — 봇 자격은 경보 스크립트의 셸 변수와 `curl` 의 메모리에 요청이 끝날 때까지 살아 있고,
# 덤프가 남으면 그 값이 디스크로 간다. 15P 가 세운 「이 파일에는 파일로 쓰는 자리가 없다」 정적 술어는
# 스크립트의 구문을 보지 **커널이 쓰는 파일**을 보지 않는다. 등재된 hardening 묶음과 달리 이 지시는
# 경보 unit 하나에만 넣어도 세 unit 의 모양이 어긋나지 않는다.
# **섹션까지 본다**(v F4). 앞 판은 블록 전체에서 `^LimitCORE=0$` 을 셌고, 그래서 그 줄을 `[Unit]` 밑으로
# **옮긴** 변이가 GREEN 이었다(systemd 는 `[Unit]` 의 그 키를 무시한다). 뒤에 `LimitCORE=infinity` 를 더해
# **마지막 값**으로 뒤집는 변이도 GREEN 이었다. 이제 `[Service]` 구간으로 자른 뒤 **그 구간의 LimitCORE
# 지시 전부**를 모아 「한 줄이고 값이 0」을 본다 — 옮기면 구간 밖이라 0 이 되고, 덮어쓰면 2 가 된다.
alert_block="$(awk '/^# \/etc\/systemd\/system\/bidvector-alert@\.service$/ {inb = 1; next} inb && /^```$/ {exit} inb {print}' "$RB" || true)"
alert_service="$(printf '%s\n' "$alert_block" | awk '/^\[Service\]$/ {ins = 1; next} ins && /^\[/ {exit} ins {print}' || true)"
# **값은 줄 끝까지가 값이다**(sec R-1 과 같은 사유) — 첫 토막만 떼면 `LimitCORE=0 # 메모` 를 `0` 으로
# 읽는데, systemd 는 그 값을 통째로 파싱해 **실패하고 지시를 무시한다**(그러면 rlimit 가 안 선다).
limitcore_vals="$(printf '%s\n' "$alert_service" | sed -nE 's/^[[:space:]]*LimitCORE[[:space:]]*=[[:space:]]*(.*)$/\1/p' | sed 's/[[:space:]]*$//' | tr '\n' ';' || true)"
if [ "$limitcore_vals" = "0;" ]; then
  _ok "경보 unit 의 [Service] 구간에 LimitCORE 지시가 하나이고 값이 정확히 0 이다(옮기면 0 줄 · 덮어쓰면 둘 · 꼬리 주석이 붙으면 값이 달라져 선다)"
else
  _bad "경보 unit [Service] 구간의 LimitCORE 값 열이 {0} 가 아니다: {${limitcore_vals}} — [Unit] 로 옮겼거나 뒤에서 덮어썼거나 꼬리 주석이 붙었거나 줄이 없다"
fi
# **§9.5 의 「깔린 unit 맞추기」 토막이 기대는 앵커 둘을 템플릿과 묶는다**(cr L-10). 그 토막은
# `^User=deploy$` 뒤에 줄을 넣고 `grep -qx 'LimitCORE=0'` 로 멱등을 판정하는데, 템플릿이 그 두 꼴을
# 유지하는지 보는 단언이 없었다 — 템플릿에서 `User=deploy` 를 옮기거나 `LimitCORE = 0` 으로 적으면
# 게이트는 초록인데 운영자 토막이 아무것도 넣지 않거나 둘째 줄을 넣는다(④ 의 `show` 가 드러내긴 한다).
alert_user_n="$(printf '%s\n' "$alert_service" | grep -cE '^User=deploy$' || true)"
alert_lc_verbatim="$(printf '%s\n' "$alert_service" | grep -cE '^LimitCORE=0$' || true)"
if [ "$alert_user_n" = 1 ] && [ "$alert_lc_verbatim" = 1 ]; then
  _ok "§9.5 토막이 기대는 두 앵커가 템플릿에 축어로 있다(User=deploy 1 줄 · LimitCORE=0 1 줄)"
else
  _bad "§9.5 토막의 앵커가 템플릿과 어긋났다 — '^User=deploy\$' ${alert_user_n} 줄 · 축어 'LimitCORE=0' ${alert_lc_verbatim} 줄(둘 다 1 이어야 한다. 템플릿을 바꿨으면 그 토막의 sed 앵커도 함께 바꾼다)"
fi

# ── M15/15R(S-10) — `ExecStopPost` 가 지우는 이름의 **접두**가 운영 compose 의 `name:` 인가 ─────
# 위 `esp_names` 는 꼬리(`sweep`·`evaluation`·`relay`)만 세고 접두는 보지 않았다. `--project` 를
# 기본값과 다르게 쓰는 host 에서는 KILL 로 끝난 run 의 뒤처리가 **아무것도 지우지 않고**, 운영 DB
# 자격을 받은 일회 컨테이너가 남는다(다음 주기의 잔존 검사가 `exit 3` 으로 크게 말하므로 조용하지는
# 않다). 접두의 정본은 `docker/compose.prod.yaml` 의 `name:` 이고, 그 값은 `tools/prod-env.sh` 가
# 이미 거기서 읽는다 — 여기서 베껴 적지 않는다(§9.2 의 경고가 그 교환을 문면으로 적는다).
esp_prefixes="$(grep -E '^ExecStopPost=' "$RB" | grep -oE 'docker rm -f [^ ]*-app-run-[a-z]+' \
  | sed 's/^docker rm -f //; s/-app-run-[a-z]*$//' | sort -u | tr '\n' ' ' || true)"
if [ "$esp_prefixes" = "${BIDVECTOR_PROD_PROJECT} " ]; then
  _ok "runbook 의 ExecStopPost 가 지우는 이름의 접두가 운영 compose 의 name: 하나다(${BIDVECTOR_PROD_PROJECT})"
else
  _bad "ExecStopPost 가 지우는 이름의 접두 집합이 {${BIDVECTOR_PROD_PROJECT}} 가 아니다: {${esp_prefixes}} — 프로젝트 이름이 다르면 그 줄도 함께 바꾼다(§9.2)"
fi

# ── M17/17C — 신선도 정책의 처방 대조는 **이 층이 아니다**(수정 r1 · vr F2·F3) ─────────
#
# 앞 판은 여기서 두 등식을 글자로 쟀다: ⓐ 정책의 허용 지연 == `--days-back`(**축이 다른 두 값**이라
# 거짓 등식이었다 — 창은 한 run 이 다시 덮는 폭이고 문턱은 주기에서 온다) ⓑ `--categories` ↔
# `BusinessDivision.*` 원문 grep(표기 하나로 열린다 — 상수로 빼거나 다른 이름으로 적으면 조용히
# 초록이다). 둘 다 **정책 객체를 보지 않는 층**이었다.
#
# 그 대조는 `CollectionFreshnessPrescriptionTest`(`:app:test`)로 옮겼다. 그 test 는 이 문서를 선언
# 입력으로 읽고 정책 **개정 항목 전수**의 규칙 표를 처방에서 유도한 표와 맞댄다 — 처방 줄의 인자를
# 지우거나 옮기면 유도가 달라져 붉고, 둘째 개정 항목에 느슨한 규칙을 넣으면 그 항목에서 붉다.
# 그래서 이 자리에 같은 등식을 **두 벌로 두지 않는다**(한쪽만 고치는 날이 온다). 운영 처방 쪽의
# 모양(ExecStart·OnCalendar·env 키)은 위 블록들이 계속 본다.
# ── M17/17K — 미실행 감시(`tools/prod-run-watch.sh`) ──────────────────────────
# 이 절이 재는 것은 **감시의 거동**이다(문면 등식은 위 쌍 집합 넷이 진다). 재료는 둘이다 —
# ⓐ **가짜 `systemctl`**: systemd 는 역사를 갖지 않으므로 감시의 입력은 「마지막 run 한 번」이다.
#    그 표를 손에 쥐면 「미룸 사흘」·「따라잡기 한 번」·「깔리지 않음」을 각각 세울 수 있다.
# ⓑ **가짜 `systemd-analyze`**: 달력 계산은 systemd 의 몫이고 우리가 잴 것이 아니다. 발화 시각을
#    표로 주면 **문턱의 조립**(2×간격 + 상한 + 감시 간격)만 남아, 그 수를 두 열로 비교할 수 있다.
#    진짜 도구에 기대면 러너에 그것이 없는 날 이 단언이 **판정 불가로 CI 를 세운다**(그 의존을 두지 않는다).
echo "== 미실행 감시(prod-run-watch.sh) — 문턱 유도 · 장부 · 전이 발송"

# **종료 코드 표 등식** — §9.6 의 표 == 이 스크립트가 낼 수 있는 집합(§8.7 과 같은 처방).
rw_src=tools/prod-run-watch.sh
rw_tbl="$(_rb_code_table '### 9.6 ' || true)"
rw_code="$(printf '0\n'; sed -n 's/.*_die "[^"]*" \([0-9]\+\).*/\1/p' "$rw_src" | LC_ALL=C sort -u)"
rw_code="$(printf '%s\n' "$rw_code" | command grep -v '^$' | LC_ALL=C sort -u | tr '\n' ' ')"
if [ -n "$rw_tbl" ] && [ "$rw_tbl" = "$rw_code" ]; then
  _ok "미실행 감시 — runbook §9.6 표의 코드 집합이 스크립트가 낼 수 있는 집합과 같다(${rw_code})"
else
  _bad "미실행 감시 — §9.6 표의 코드 집합과 스크립트의 집합이 다르다: 표[${rw_tbl}] · 스크립트[${rw_code}] — 코드를 더했으면 표를 함께 고친다"
fi

# **등재본 ↔ runbook 타이머 블록 집합 등식.** 감시 대상의 기준은 등재본이고(스크립트에 unit 이름
# 리터럴이 없다) runbook 은 그 unit 을 **깔라고 적는 자리**다. 한쪽만 늘면 새 갈래가 감시 밖이거나
# 깔리지 않은 갈래를 영원히 `UNKNOWN` 으로 센다.
RW_UNITS_FILE=config/quality/run-watch-units.txt
rw_want="$(sed -n '/^[[:space:]]*#/d; /^[[:space:]]*$/d; s/[[:space:]]*$//; p' "$RW_UNITS_FILE" | LC_ALL=C sort -u)"
rw_rb_units="$(sed -n 's|^# /etc/systemd/system/\([a-z@-]*\)\.timer$|\1|p' "$RB" | LC_ALL=C sort -u)"
rw_missing="$(LC_ALL=C comm -13 <(printf '%s\n' "$rw_want") <(printf '%s\n' "$rw_rb_units") | tr '\n' ' ' || true)"
rw_extra="$(LC_ALL=C comm -23 <(printf '%s\n' "$rw_want") <(printf '%s\n' "$rw_rb_units") | tr '\n' ' ' || true)"
if [ -n "$rw_want" ] && [ -z "$rw_missing" ] && [ -z "$rw_extra" ]; then
  _ok "감시 대상 등재본이 runbook 의 타이머 블록 집합과 정확히 같다($(printf '%s\n' "$rw_want" | command grep -c '') 갈래 — 등재본이 감시의 기준이고 스크립트에 unit 이름 리터럴이 없다)"
else
  _bad "등재본과 runbook 타이머 블록이 어긋났다 — runbook 에만: [${rw_missing}] · 등재본에만: [${rw_extra}]. 새 주기 타이머는 runbook 블록 · ${RW_UNITS_FILE} · 위 쌍 집합 넷을 **같은 커밋에서** 움직인다"
fi

# ── M17/17M — host 밖 맥박 수신(`tools/pulse-check.sh`) ───────────────────────
# **종료 코드 표 등식** — §9.7 의 표 == 밖의 감시 술어가 낼 수 있는 집합(§9.6·§8.7 과 같은 처방).
# 자리가 바로 위 블록 뒤인 사유: 같은 추출기(`_rb_code_table`)와 같은 꼴을 쓰고, §9.6 과 §9.7 은
# **같은 축의 감시 둘**이다(host 안 · host 밖).
#
# 이 slice 가 그 표류를 **이미 한 번 보여 줬다**: §9.7 의 다른 수(가드 경우 수)가 수정 라운드에서
# 늘었는데 문면은 열아홉에 남아 있었다. 등식이 없는 표는 조용히 낡고, 운영자는 낡은 표에서 처방을
# 고른다. 거동은 `tools/pulse-check-guard.sh` 가 fixture 로 잰다(여기는 **문면 등식**만 본다).
# **표가 맞대는 것은 「운영자가 보는 코드」**이고 그것은 **한 걸음**(`pulse-run.sh`)의 종료 코드다.
# 그러므로 집합은 세 자리의 합이다(verifier r3 M3 — 앞 판은 술어 하나만 봐서, 인증서 축이 내는
# 코드 둘이 표에 없는데도 등식이 초록이었다):
#   ⓐ 술어 `pulse-check.sh` 의 `_die <표지> "<사유>" <코드>` — 신선도·도달·설정 축
#   ⓑ 인증서 `prod-cert-check.sh` 의 `_die "<사유>" <코드>` — 한 걸음이 **그대로 낸다**
#   ⓒ 한 걸음 자신이 직접 내는 리터럴 `exit <코드>`(주소 꼴 거절)
# 성공 코드 0 은 어느 쪽에도 리터럴로 서지 않으므로 §8.7·§9.6 과 같이 집합에 넣는다.
pc_src=tools/pulse-check.sh
pc_tbl="$(_rb_code_table '### 9.7 ' || true)"
pc_code="$(printf '0\n'
  sed -n 's/.*_die [A-Z_0-9]\+ "[^"]*" \([0-9]\+\).*/\1/p' "$pc_src"
  sed -n 's/.*_die "[^"]*" \([0-9]\+\).*/\1/p' tools/prod-cert-check.sh
  sed -n 's/^[[:space:]]*exit \([0-9]\+\)[[:space:]]*$/\1/p' tools/pulse-run.sh)"
pc_code="$(printf '%s\n' "$pc_code" | command grep -v '^$' | LC_ALL=C sort -u | tr '\n' ' ')"
if [ -n "$pc_tbl" ] && [ "$pc_tbl" = "$pc_code" ]; then
  _ok "밖의 맥박 감시 — runbook §9.7 표의 코드 집합이 **한 걸음이 낼 수 있는** 집합과 같다(${pc_code} — 술어·인증서·한 걸음 셋의 합)"
else
  _bad "밖의 맥박 감시 — §9.7 표의 코드 집합과 한 걸음이 낼 수 있는 집합이 다르다: 표[${pc_tbl}] · 한 걸음[${pc_code}] — 코드를 더했으면 표를 함께 고친다(운영자는 그 표에서 처방을 고른다)"
fi

# ── 가짜 트리와 가짜 도구 ─────────────────────────────────────────────────────
_mk_fake_tree "$T/rw-tree" prod-run-watch.sh prod-backup.sh
RW_SH="$T/rw-tree/tools/prod-run-watch.sh"
install -d -m 0755 "$T/rw-tree/config/quality" "$T/rw-bin" "$T/rw-backups" \
  || _die "감시 fixture 자리를 만들지 못했다 — 판정 불가" 2
# **가짜 등재본**은 이 트리의 fixture 다(저장소의 것은 위 집합 등식이 본다) — 갈래 넷으로 줄여
# 「깔림 · 안 깔림 · 등재본 밖」 셋을 한 run 에서 세운다.
cat > "$T/rw-tree/config/quality/run-watch-units.txt" <<'RWUNITS'
# 가짜 등재본(prod-guards-check 전용)
bidvector-backup
bidvector-collection
bidvector-notification-sweep
bidvector-run-watch
RWUNITS
# **가짜 발송기** — 실제 발송 0 을 **구조로** 진다(이 트리에는 진짜 발송기가 없다). 받은 인자를
# 그대로 적어, 「세 칸만 보낸다」와 「전이 때만 보낸다」를 **호출 계수**로 잴 수 있게 한다.
cat > "$T/rw-tree/tools/prod-alert-telegram.sh" <<'RWALERT'
#!/usr/bin/env bash
{ printf '== send ==\n'; printf '%s\n' "$@"; } >> "${RW_ALERT_LOG:-/dev/null}"
exit "${RW_ALERT_RC:-0}"
RWALERT
chmod +x "$T/rw-tree/tools/prod-alert-telegram.sh"
# 가짜 `systemctl` — 표 하나가 「마지막 run」 전부다. 꼴: `<unit>|<속성>|<값>`.
cat > "$T/rw-bin/systemctl" <<'RWSYSCTL'
#!/usr/bin/env bash
# 가짜 systemctl(prod-guards-check 전용) — 조회만 받는다. 표에 없는 속성은 **빈 줄**이다
# (진짜 `show -P` 와 같은 꼴 — 그 자리에서 감시가 UNKNOWN 으로 가는지가 단언이다).
printf 'systemctl %s\n' "$*" >> "${RW_SYSCTL_LOG:-/dev/null}"
case "$1" in
  list-unit-files) cat "${RW_LIST_FILE:-/dev/null}" 2>/dev/null; exit 0 ;;
  show) ;;
  *) echo "가짜 systemctl: 조회만 받는다: $*" >&2; exit 97 ;;
esac
shift
prop="" unit=""
while [ "$#" -gt 0 ]; do
  case "$1" in
    -P | -p) prop="$2"; shift 2 ;;
    --timestamp=*) shift ;;
    --) shift ;;
    *) unit="$1"; shift ;;
  esac
done
case "$prop" in
  TimersCalendar)
    # **spec 이 여럿이면 묶음도 여럿이다**(진짜 `show -p` 와 같은 꼴) — 한 묶음만 내면 감시의 여럿
    # spec 경로가 가드에서 **아예 돌지 않고**, 그 경로의 결함은 운영에서만 드러난다.
    spec="$(awk -F'|' -v u="$unit" -v p=OnCalendar '$1 == u && $2 == p { print $3 }' "${RW_TABLE:-/dev/null}")"
    [ -z "$spec" ] && printf 'TimersCalendar={ }\n' && exit 0
    printf 'TimersCalendar='
    printf '%s\n' "$spec" | while IFS= read -r one; do
      [ -n "$one" ] || continue
      printf '{ OnCalendar=%s ; next_elapse=n/a } ' "$one"
    done
    printf '\n'; exit 0 ;;
esac
awk -F'|' -v u="$unit" -v p="$prop" '$1 == u && $2 == p { v = $3 } END { print v }' \
  "${RW_TABLE:-/dev/null}"
RWSYSCTL
chmod +x "$T/rw-bin/systemctl"
# 가짜 `systemd-analyze` — 달력·시간 계산은 systemd 의 몫이라 **표로 준다**. `calendar` 는 그 spec 의
# 발화 시각들을, `timespan` 은 μs 를 낸다. 모르는 값은 진짜와 같이 **비-0** 으로 끝낸다.
cat > "$T/rw-bin/systemd-analyze" <<'RWANALYZE'
#!/usr/bin/env bash
sub="$1"; shift
while [ "$#" -gt 0 ]; do
  case "$1" in --iterations=* | --) shift ;; *) break ;; esac
done
arg="${1:-}"
case "$sub" in
  calendar)
    out="$(awk -F'|' -v s="$arg" '$1 == "CAL" && $2 == s { print $3 }' "${RW_CAL_TABLE:-/dev/null}")"
    [ -n "$out" ] || exit 1
    printf '  Original form: %s\n' "$arg"
    # 진짜 도구의 꼴이 **둘**이다(실측 · systemd 255): 지역 시간이 UTC 와 다르면 `(in UTC):` 줄이
    # 함께 나오고, host 가 UTC 면 그 줄이 **없고** `Next elapse:`·`Iteration #N:` 줄이 축어로
    # `UTC` 로 끝난다. `RW_CAL_UTC_HOST` 가 그 둘째 꼴을 세운다 — 한 꼴만 재면 러너의 시간대가
    # 바뀌는 날 문턱 유도가 **빈손이 되어 모든 갈래가 영영 UNKNOWN** 이다.
    n=0
    printf '%s\n' "$out" | tr ',' '\n' | while IFS= read -r t; do
      [ -n "$t" ] || continue
      n=$((n + 1))
      if [ "$n" = 1 ]; then printf '    Next elapse: %s\n' "$t"
      else printf '   Iteration #%s: %s\n' "$n" "$t"; fi
      [ -n "${RW_CAL_UTC_HOST:-}" ] || printf '       (in UTC): %s\n' "$t"
    done
    exit 0 ;;
  timespan)
    us="$(awk -F'|' -v s="$arg" '$1 == "TS" && $2 == s { print $3 }' "${RW_CAL_TABLE:-/dev/null}")"
    [ -n "$us" ] || exit 1
    printf 'Original: %s\n      μs: %s\n' "$arg" "$us"
    exit 0 ;;
esac
echo "가짜 systemd-analyze: 모르는 하위 명령 ${sub}" >&2
exit 97
RWANALYZE
chmod +x "$T/rw-bin/systemd-analyze"

# ── fixture — 시각은 **지금**에서 유도한다(고정 날짜를 적으면 내일 거짓이 된다) ──
RW_TABLE="$T/rw-table"
RW_CAL_TABLE="$T/rw-cal-table"
RW_LIST_FILE="$T/rw-list"
RW_STATE_FILE="$T/state/run-watch.state"
RW_ALERT_LOG="$T/rw-alert.log"
RW_SYSCTL_LOG="$T/rw-sysctl.log"
export RW_TABLE RW_CAL_TABLE RW_LIST_FILE RW_ALERT_LOG
rw_now="$(date +%s)"
# 발화 시각 넷 — 간격이 일정한 갈래(12 시간)와 감시 자신(7 시간). `date -u -d` 가 읽는 꼴로 준다.
_rw_cal_line() { # <첫 발화 epoch> <간격 분> <횟수>
  local t="$1" step="$2" n="$3" i out=""
  for i in $(seq 1 "$n"); do
    out="${out}${out:+,}$(date -u -d "@${t}" '+%Y-%m-%d %H:%M:%S UTC')"
    t=$(( t + step * 60 ))
  done
  printf '%s' "$out"
}
RW_GAP_UNIT=720
RW_GAP_SELF=420
RW_TSS_MIN=15
# 주간 spec — 같은 iteration 수(4)에 **다른 주기**다. 이 둘을 한 타이머에 얹으면 합집합의 뒤쪽이
# 주간 spec 끼리의 이웃만 남는다(아래 「spec 이 여럿인 타이머」 블록).
RW_GAP_WEEKLY=10080
RW_WEEKLY_OFFSET=60
# 끊지 않은 합집합의 최댓값 — 일일 spec 의 마지막 발화(3 번째 간격 뒤)와 주간 spec 의 둘째 발화 사이다.
RW_UNCUT_MAX=$(( RW_GAP_WEEKLY + RW_WEEKLY_OFFSET - RW_GAP_UNIT * 3 ))
{
  printf 'CAL|SPEC-UNIT|%s\n' "$(_rw_cal_line "$rw_now" "$RW_GAP_UNIT" 4)"
  printf 'CAL|SPEC-WEEKLY|%s\n' "$(_rw_cal_line "$(( rw_now + RW_WEEKLY_OFFSET * 60 ))" "$RW_GAP_WEEKLY" 4)"
  printf 'CAL|SPEC-SELF|%s\n' "$(_rw_cal_line "$rw_now" "$RW_GAP_SELF" 4)"
  printf 'TS|%sm|%s\n' "$RW_TSS_MIN" "$(( RW_TSS_MIN * 60000000 ))"
} > "$RW_CAL_TABLE"
# 문턱 둘째 열 — 가드가 **같은 재료로 따로 조립**한다. 스크립트가 찍는 수와 이것이 같아야 한다.
RW_THRESHOLD_WANT=$(( RW_GAP_UNIT * 2 + RW_TSS_MIN + RW_GAP_SELF ))
RW_THRESHOLD_NO_TSS=$(( RW_GAP_UNIT * 2 + RW_GAP_SELF ))
# 감시 타이머의 발화 간격을 못 얻는 판 — 그 항이 **0** 이어야 한다(fail-closed · 문턱이 좁아진다).
RW_THRESHOLD_NO_SELF=$(( RW_GAP_UNIT * 2 + RW_TSS_MIN ))
# 평상 등재 목록 — 이름을 **한 자리**에만 둔다(두 자리에 적으면 갈래를 더하는 날 한쪽만 바뀐다).
_rw_list_baseline() {
  printf '%s.timer enabled enabled\n' bidvector-backup bidvector-collection bidvector-run-watch > "$RW_LIST_FILE"
}
_rw_list_baseline
_rw_table() { # <마지막 실행 epoch|-> <ExecMainStatus> <ActiveState> — 수집 갈래의 마지막 run
  local succ="$1" st="$2" active="$3"
  {
    printf 'bidvector-collection.timer|LoadState|loaded\n'
    printf 'bidvector-collection.service|LoadState|loaded\n'
    printf 'bidvector-collection.timer|OnCalendar|SPEC-UNIT\n'
    printf 'bidvector-collection.service|TimeoutStartUSec|%sm\n' "$RW_TSS_MIN"
    printf 'bidvector-collection.service|ExecMainStatus|%s\n' "$st"
    printf 'bidvector-collection.service|ActiveState|%s\n' "$active"
    [ "$succ" = - ] || printf 'bidvector-collection.service|ExecMainExitTimestamp|@%s\n' "$succ"
    [ "$succ" = - ] || printf 'bidvector-collection.service|ExecMainStartTimestamp|@%s\n' "$(( succ - 60 ))"
    printf 'bidvector-backup.timer|LoadState|loaded\n'
    printf 'bidvector-backup.service|LoadState|loaded\n'
    printf 'bidvector-backup.timer|OnCalendar|SPEC-UNIT\n'
    printf 'bidvector-backup.service|ExecMainStatus|0\n'
    printf 'bidvector-backup.service|ActiveState|inactive\n'
    printf 'bidvector-backup.service|ExecMainExitTimestamp|@%s\n' "$(( rw_now - 60 ))"
    printf 'bidvector-backup.service|ExecStart|{ path=/x/tools/prod-backup.sh ; argv[]=/x/tools/prod-backup.sh --keep 14 }\n'
    printf 'bidvector-run-watch.timer|LoadState|loaded\n'
    printf 'bidvector-run-watch.service|LoadState|loaded\n'
    printf 'bidvector-run-watch.timer|OnCalendar|SPEC-SELF\n'
    printf 'bidvector-run-watch.service|ExecMainStatus|0\n'
    printf 'bidvector-run-watch.service|ActiveState|inactive\n'
    printf 'bidvector-run-watch.service|ExecMainExitTimestamp|@%s\n' "$(( rw_now - 60 ))"
  } > "$RW_TABLE"
  # 표와 **등재 목록을 함께** 되돌린다 — 둘 중 하나만 되돌리면 한 블록에서 더한 갈래가 뒤의 모든
  # 단언으로 새고(목록에는 있는데 표에는 없는 갈래 = UNHANDLED) 발송 계수가 두 사실을 섞는다.
  _rw_list_baseline
}
# 개찰·낙찰 수집을 **깔린 것**으로 더한다 — 평상 표에는 없다(없는 쪽이 기본인 것은 전이 계수를
# 좁히기 위해서다). 표와 목록 **양쪽**에 더하므로, 되돌리는 것도 양쪽을 되돌리는
# `_rw_table` 하나다(그래서 블록 지역이다).
_rw_table_branches() {
  local u
  for u in bidvector-opening-collection bidvector-award-collection; do
    {
      printf '%s.timer|LoadState|loaded\n' "$u"
      printf '%s.service|LoadState|loaded\n' "$u"
      printf '%s.timer|OnCalendar|SPEC-UNIT\n' "$u"
      printf '%s.service|ExecMainStatus|0\n' "$u"
      printf '%s.service|ActiveState|inactive\n' "$u"
      printf '%s.service|ExecMainExitTimestamp|@%s\n' "$u" "$(( rw_now - 60 ))"
    } >> "$RW_TABLE"
    printf '%s.timer enabled enabled\n' "$u" >> "$RW_LIST_FILE"
  done
}
RW_ARGS=(--env-file "$T/env/prod.env" --state-dir "$T/state" --backup-dir "$T/rw-backups" --project "$PROJ")
_rw_run() { # <추가 인자…> — 발송 기록을 비우고 한 번 돌린다
  : > "$RW_ALERT_LOG"
  : > "$RW_SYSCTL_LOG"
  PATH="$T/rw-bin:$PATH" SHIM_GIT_EXPECT_C="$T/rw-tree" _run "$RW_SH" "${RW_ARGS[@]}" "$@"
}
# 평상 자료 한 줄 — 러너의 계약된 출력. 조회일은 **오늘**에서 만든다(고정 날짜는 내일 거짓이다).
# 가짜 러너의 출력 — **실제와 같은 모양**이다: Spring 로거의 접두를 달고, 갈래마다 한 줄,
# 끝에 완결 표식. 접두를 붙이는 것이 요점이다(줄머리 앵커로 읽던 판은 운영에서 아무 줄도 읽지
# 못한다 — 그 자리를 이 가짜가 든다). 인자는 **덮인 조회일**이고 비면 오늘이다.
_rw_log_prefix='2026-12-05T10:00:00.123+09:00  INFO 1 --- [           main] b.a.c.FreshnessReportRunner    : '
# **날짜 fixture 는 KST 로 만든다**(cr r1 H-1) — 감시의 `_lag_days` 는 운영 host 의 시간대(KST)로
# 오늘을 센다. 가드가 러너의 지역 시간으로 날짜를 만들면 UTC 러너의 15:00~24:00 구간에서 두 「오늘」
# 이 하루 어긋나 **같은 fixture 가 하루의 3 분의 1 만 붉다** — 가장 나쁜 꼴의 깜빡임(「다시 돌리면
# 초록」)이다. 두 자리를 같은 시간대로 묶는다.
_rw_kst_today() { TZ=Asia/Seoul date '+%Y-%m-%d'; }
_rw_fresh_line() {
  local covered="${1:-$(_rw_kst_today)}" opening="${2:-NOT_JUDGED}" notjudged=none
  [ "$opening" != NOT_JUDGED ] || notjudged=MATURITY_CAMPAIGN
  printf '%sfreshness-report NOTICE_LIST coveredThrough=%s verdict=%s notJudged=none\n' \
    "$_rw_log_prefix" "$covered" "$(_rw_notice_verdict "$covered")"
  printf '%sfreshness-report OPENING_RESULT_LIST coveredThrough=2026-11-20 verdict=%s notJudged=%s\n' \
    "$_rw_log_prefix" "$opening" "$notjudged"
  printf '%sfreshness-report-complete branches=2' "$_rw_log_prefix"
}
# 17C 의 커널과 같은 규칙(일일 갈래 허용 지연 1 일) — 가짜가 **판정을 지어내지 않게** 날짜에서 민다.
_rw_notice_verdict() {
  local covered="$1" lag
  lag=$(( ( $(TZ=Asia/Seoul date -d "$(_rw_kst_today) 00:00:00" +%s) - $(TZ=Asia/Seoul date -d "${covered} 00:00:00" +%s) ) / 86400 ))
  [ "$lag" -le 1 ] && printf FRESH || printf STALE
}
# 문턱(1 일)보다 뒤처진 덮임을 만드는 날짜 — 수를 적지 않고 날짜로 민다(시간대는 위와 같은 사유로 KST).
_rw_stale_date() { TZ=Asia/Seoul date -d '3 days ago' '+%Y-%m-%d'; }
_rw_run_fresh() { # [덮인 조회일] [개찰 갈래 판정] — 평상 자료 축으로 한 번
  SHIM_CONFIG_FILE="$T/cfg.json" SHIM_GIT_HEAD="$REL_SHA" \
    SHIM_RUN_STDOUT="$(_rw_fresh_line "${1:-}" "${2:-}")" _rw_run
}
# **잠금을 쥔 홀더는 배경이고 감시는 전경이다.** 부분 셸 안에서 `_run` 을 돌리면 그것이 세운
# 종료 코드가 그 셸과 함께 죽어, 뒤의 `_expect_rc` 가 **앞 run 의 수**를 읽는다(조용히 초록인 꼴).
# 홀더는 자기 수명을 스스로 묶는다 — 표식 파일이 사라지거나 60 초가 지나면 끝난다(고아를 남기지 않는다).
RW_HOLDER=""
_rw_hold() { # <잠금 파일> — 획득을 **표식 파일로 확인**한다(획득 못 한 홀더 옆의 단언은 공허하다)
  local lock="$1" i=0
  rm -f "$T/rw-held"
  ( "$REAL_FLOCK" -n 9 || exit 9
    : > "$T/rw-held"
    local j=0
    while [ -e "$T/rw-held" ] && [ "$j" -lt 600 ]; do j=$((j + 1)); sleep 0.1; done
  ) 9> "$lock" &
  RW_HOLDER=$!
  while [ ! -e "$T/rw-held" ] && [ "$i" -lt 200 ]; do i=$((i + 1)); sleep 0.05; done
  [ -e "$T/rw-held" ]
}
_rw_unhold() { rm -f "$T/rw-held"; wait "$RW_HOLDER" 2>/dev/null || true; RW_HOLDER=""; }
# `SuccessExitStatus` 를 표에 더한다 — **liveness 집합의 입력**이다(없으면 빈 줄이고 집합은 {0} 이다).
_rw_ses() { printf '%s.service|SuccessExitStatus|%s\n' "$1" "$2" >> "$RW_TABLE"; }
_rw_seed_state() { # <수집 상태> <백업 상태> [수집 공백] [수집 마지막실행] — 전이 계수를 한 갈래로 좁힌다
  {
    printf '# bidvector run-watch state v1\n'
    printf 'watchedAt %s\n' "$rw_now"
    printf 'branch bidvector-collection %s %s %s\n' "$1" "${4:-$rw_now}" "${3:--}"
    printf 'branch bidvector-backup %s %s -\n' "$2" "$rw_now"
    printf 'branch bidvector-notification-sweep UNKNOWN - -\n'
    printf 'branch bidvector-run-watch OK %s -\n' "$rw_now"
  } > "$RW_STATE_FILE"
}
_rw_sends() { command grep -c '^== send ==' "$RW_ALERT_LOG" 2>/dev/null || true; }
_rw_expect_sends() { # <기대 수> <이름>
  local got; got="$(_rw_sends)"
  if [ "$got" = "$1" ]; then _ok "$2 (발송 ${got} 통)"
  else _bad "$2 — 발송 ${got} 통 ≠ $1 통"; fi
}

# ── 전제 ──────────────────────────────────────────────────────────────────────
_rw_table "$(( rw_now - 100 * 60 ))" 0 inactive
rm -f "$RW_STATE_FILE"
_rw_run --what-is-this 1
_expect_rc 3 "모르는 인자는 전제 실패다(감시는 조용히 적은 일만 하지 않는다)"
_rw_run --state-dir
_expect_rc 3 "값 없는 플래그도 전제 실패다"
PATH="$T/rw-bin:$PATH" SHIM_GIT_EXPECT_C="$T/rw-tree" _run "$RW_SH" --env-file "$T/env/prod.env" --backup-dir "$T/rw-backups"
_expect_rc 3 "상태 디렉터리 인자가 없으면 돌지 않는다(장부 자리를 짐작하지 않는다)"
_rw_run --state-dir "$T/rw-nonexistent"
_expect_rc 3 "상태 디렉터리가 없으면 **만들지 않고** 선다(자리를 잘못 대면 장부가 0 에서 다시 선다)"

# ── 첫 평가 · 문턱 유도 두 열 ─────────────────────────────────────────────────
rm -f "$RW_STATE_FILE"
_rw_run_fresh
_expect_rc 0 "양성 — 장부가 **없는 첫 run** 에서도 systemd 가 아는 것만으로 판정이 선다(부재는 손상이 아니다)"
_expect_text "bidvector-collection OK .*문턱=${RW_THRESHOLD_WANT}분" "문턱이 **유도된 수**와 같다(2 × 타이머 최대 간격 ${RW_GAP_UNIT} + 상한 ${RW_TSS_MIN} + 감시 간격 ${RW_GAP_SELF} = ${RW_THRESHOLD_WANT}분) — 손으로 적은 상수가 아니다"
_expect_text 'bidvector-notification-sweep UNKNOWN' "등재본에 있는데 **깔리지 않은** 갈래는 UNKNOWN 이다(깔리지 않은 갈래는 영영 돌지 않는다)"
_rw_expect_sends 1 "첫 평가의 비정상 하나만 울린다(OK 인 갈래는 울리지 않는다 — 상태 파일을 지워 조용해지는 길이 없다)"
_expect_text 'run-watch: 평가 4' "등재본 ∪ 깔린 것 넷을 평가했다"
if command grep -qx -- '--missed-run' "$RW_ALERT_LOG" \
  && command grep -qx -- 'bidvector-notification-sweep' "$RW_ALERT_LOG" \
  && command grep -qx -- '--last-success' "$RW_ALERT_LOG" \
  && command grep -qx -- '--gap-days' "$RW_ALERT_LOG"; then
  _ok "발송기에 넘기는 것은 **유형과 세 칸**이다(--missed-run · 갈래 · --last-success · --gap-days) — 문면 인자가 없다"
else
  _bad "발송 argv 가 계약된 꼴이 아니다: [$(tr '\n' ' ' < "$RW_ALERT_LOG")] — 문면을 호출자가 만들면 §9.5 의 규칙이 호출자마다 다시 지켜야 하는 약속이 된다"
fi
if ! command grep -qE -- '^--(text|message|body)$' "$RW_ALERT_LOG"; then
  _ok "음성 대조 — 발송 argv 에 문면 칸(--text·--message·--body)이 **없다**"
else
  _bad "발송 argv 에 문면 칸이 있다 — 그 자리가 생기면 host 이름·journal 줄이 들어가는 길이 열린다"
fi
rw_state_mode="$(stat -c '%a' "$RW_STATE_FILE" 2>/dev/null || true)"
if [ "$rw_state_mode" = 600 ]; then
  _ok "상태 파일이 0600 으로 선다(장부는 운영 상태이고 같은 host 의 다른 계정이 읽을 자리가 아니다)"
else
  _bad "상태 파일의 권한이 ${rw_state_mode} 다(600 이어야) — 원자적 바꿔쓰기가 mode 를 잃지 않는지 함께 본다"
fi

# **상한이 없는 unit** — 셋째 항만 사라지고 나머지는 그대로다(0 으로 더한다).
rw_keep="$(cat "$RW_TABLE")"
printf '%s\n' "$rw_keep" | command grep -v 'bidvector-collection.service|TimeoutStartUSec' > "$RW_TABLE"
rm -f "$RW_STATE_FILE"
_rw_run_fresh
_expect_text "bidvector-collection OK .*문턱=${RW_THRESHOLD_NO_TSS}분" "상한이 없는 unit 의 문턱은 그 항만 빠진다(${RW_THRESHOLD_NO_TSS}분) — 없는 값을 짐작하지 않는다"
printf '%s\n' "$rw_keep" > "$RW_TABLE"
# **host 가 UTC 인 꼴** — `(in UTC):` 줄이 없다. 같은 문턱이 나와야 한다(그 줄만 읽던 앞 판은 여기서
# 빈손이 되어 **모든 갈래가 영영 UNKNOWN** 이었다 — 러너의 시간대 하나로 감시가 꺼지는 꼴이다).
rm -f "$RW_STATE_FILE"
RW_CAL_UTC_HOST=1 _rw_run_fresh
_expect_text "bidvector-collection OK .*문턱=${RW_THRESHOLD_WANT}분" "달력 출력의 **둘째 꼴**(host 가 UTC — in UTC 줄이 없다)에서도 같은 문턱이 선다"

# **spec 이 여럿인 타이머**(cr r1 M-2) — 깔린 열둘 가운데 감시 자신이 그 꼴이다(10:00 · 17:00). 지금
# 깔린 여럿 spec 은 **주기가 같아** 부풀지 않지만, 주기가 다른 spec 이 섞이면 합집합의 뒤쪽에 **느린
# spec 끼리의 이웃**만 남아 최댓값이 참값의 몇 배가 되고 문턱이 그만큼 느슨해진다(fail-open — 결과는
# 침묵이다). 모의가 spec 하나만 되비추던 앞 판에서는 이 경로가 **아예 돌지 않았다**.
_rw_table "$rw_now" 0 inactive
printf 'bidvector-collection.timer|OnCalendar|SPEC-WEEKLY\n' >> "$RW_TABLE"
rw_spec_n="$(PATH="$T/rw-bin:$PATH" systemctl show -p TimersCalendar -- bidvector-collection.timer \
  | command grep -o 'OnCalendar=' | command grep -c . || true)"
if [ "${rw_spec_n:-0}" = 2 ]; then
  _ok "모의가 spec 둘을 되비춘다(OnCalendar 묶음 ${rw_spec_n} 개) — 여럿 spec 경로가 실제로 돈다(공허하지 않다)"
else
  _bad "모의가 spec 하나만 되비춘다(묶음 ${rw_spec_n:-0} 개) — 여럿 spec 경로가 아예 돌지 않고 그 결함은 운영에서만 드러난다"
fi
rm -f "$RW_STATE_FILE"
_rw_run_fresh
_expect_text "bidvector-collection OK .*문턱=${RW_THRESHOLD_WANT}분" "주기가 다른 spec 이 섞여도 문턱은 **참 간격**(${RW_GAP_UNIT}분)에서 선다 — 끊지 않으면 ${RW_UNCUT_MAX}분이 최댓값이 되어 문턱이 몇 배로 느슨해진다"

# ── 장부 — 「미룸 사흘」과 「성공 한 번」을 가른다 ─────────────────────────────
# 마지막 run 이 **미룸**(4)이고 장부에 앞의 성공이 있으면, 나이는 **그 성공**에서 센다.
rw_old=$(( rw_now - (RW_THRESHOLD_WANT + 120) * 60 ))
_rw_table "$rw_old" 4 inactive
cat > "$RW_STATE_FILE" <<RWSTATE
# bidvector run-watch state v1
watchedAt ${rw_now}
branch bidvector-collection OK ${rw_old} -
branch bidvector-backup OK ${rw_now} -
branch bidvector-notification-sweep UNKNOWN - -
branch bidvector-run-watch OK ${rw_now} -
RWSTATE
_rw_run_fresh
_expect_text 'bidvector-collection STALE' "마지막 run 이 **미룸**이면 장부의 앞 성공에서 나이를 센다 — 미룸은 성공이 아니다(그 구별이 「미룸 사흘」을 미실행으로 세우는 자리다)"
_rw_expect_sends 1 "OK → STALE 전이에서 한 통 울린다"
# **같은 상태가 이어지면 조용하다** — 시각·공백 수가 변해도 울지 않는다(되풀이 경보는 무시를 가르친다).
_rw_run_fresh
_expect_text 'bidvector-collection STALE' "그 다음 창에서도 판정은 그대로다"
_rw_expect_sends 0 "지속 중에는 **한 통도** 울리지 않는다(전이 때만 보낸다)"
# 회복도 한 통이다.
_rw_table "$(( rw_now - 100 * 60 ))" 0 inactive
_rw_run_fresh
_expect_text 'bidvector-collection OK' "따라잡기 run 이 0 으로 끝나면 OK 로 돌아온다"
if command grep -qx -- '--recovered' "$RW_ALERT_LOG"; then
  _ok "회복은 **다른 유형**으로 한 통 간다(--recovered) — 받는 사람이 경보와 회복을 가른다"
else
  _bad "회복 전이가 --recovered 로 가지 않았다: [$(tr '\n' ' ' < "$RW_ALERT_LOG")]"
fi
# **도는 중인 긴 run** 을 미실행으로 읽지 않는다 — 유예는 시작 + 상한이다.
_rw_table "$rw_old" 0 activating
printf 'bidvector-collection.service|ExecMainStartTimestamp|@%s\n' "$(( rw_now - 60 ))" >> "$RW_TABLE"
_rw_run_fresh
_expect_text 'bidvector-collection OK .*도는 중이다' "도는 중인 run 은 유예 안에서 OK 다(긴 run 을 미실행으로 읽지 않는다)"
printf 'bidvector-collection.service|ExecMainStartTimestamp|@%s\n' "$(( rw_now - (RW_TSS_MIN + 5) * 60 ))" >> "$RW_TABLE"
_rw_run_fresh
_expect_text 'bidvector-collection STALE .*유예' "유예를 넘겨 매달린 run 은 STALE 이다(상한이 없는 unit 에서는 그 주기가 유예다)"

# ── 상태 파일 — **손상**은 `UNKNOWN` 이고 **부재**는 첫 run 이다 ──────────────
# 그 가름이 이 자리의 값이다. 부재를 손상으로 보면 **첫 run 이 모든 갈래를 울리고** 참말은 둘째 run
# 에서야 나온다(앞 판이 그랬다 — 이 단언이 그 모순을 잡았다). 「지우면 조용해진다」는 어느 쪽에서도
# 성립하지 않는다 — 아래 둘째 묶음이 그 음성 대조다.
_rw_table "$(( rw_now - 100 * 60 ))" 0 inactive
for rw_case in '머리말' '모르는 줄' 'branch 꼴'; do
  case "$rw_case" in
    머리말) printf '# bidvector run-watch state v999\nwatchedAt %s\n' "$rw_now" > "$RW_STATE_FILE" ;;
    '모르는 줄') printf '# bidvector run-watch state v1\nwatchedAt %s\nhealthy yes\n' "$rw_now" > "$RW_STATE_FILE" ;;
    'branch 꼴') printf '# bidvector run-watch state v1\nwatchedAt %s\nbranch bidvector-collection HEALTHY - -\n' "$rw_now" > "$RW_STATE_FILE" ;;
  esac
  _rw_run_fresh
  _expect_text 'bidvector-collection UNKNOWN .*장부가 손상' "상태 파일 손상(${rw_case}) — 모든 갈래가 UNKNOWN 이다(손으로 고쳐 조용해지는 길이 없다 · healthy 라고 적어도 그 어휘를 읽지 않는다)"
done
# **지워도 조용해지지 않는다** — 장부를 지운 자리에서 마지막 run 이 **미룸**이면 UNKNOWN 으로,
# **오래된 성공**이면 STALE 로 운다. 조용한 경우는 「방금 성공했다」뿐이고 그것은 참말이다.
_rw_table "$rw_old" 4 inactive
rm -f "$RW_STATE_FILE"
_rw_run_fresh
_expect_text 'bidvector-collection UNKNOWN .*마지막 실행을 모른다' "장부를 지운 자리에서 마지막 run 이 미룸이면 **여전히 운다**(UNKNOWN — 미룸은 성공이 아니다)"
_rw_table "$rw_old" 0 inactive
rm -f "$RW_STATE_FILE"
_rw_run_fresh
_expect_text 'bidvector-collection STALE' "장부를 지운 자리에서도 마지막 실행이 문턱을 넘겼으면 **여전히 운다**(STALE)"

# ── 자료 축 — 축 A 를 **가리지 않는다** ──────────────────────────────────────
_rw_table "$(( rw_now - 100 * 60 ))" 0 inactive
rm -f "$RW_STATE_FILE"
_rw_run_fresh "$(_rw_stale_date)"
_expect_text 'bidvector-collection GAP .*덮인 조회일이' "**자료 축은 독립 축이다** — 마지막 실행이 신선해도 덮인 조회일이 17C 의 문턱을 넘겼으면 운다(그 판정은 17C 의 커널이 내리고 이 셸은 문턱을 다시 세우지 않는다)"
_expect_text 'bidvector-collection GAP .*뒤처짐=3' "발송 본문의 수 칸은 **덮인 조회일의 뒤처짐**이다(표시용 · 판정은 위 줄이 이미 했다)"
_expect_no_text '받지 않은 날이' "문면이 「받지 않은 날의 수」를 말하지 않는다 — 그 수는 저장소에 없다(덮임은 끊기지 않은 연속 성공 구간의 끝이다)"
_expect_no_text '전 업종' "문면이 **전 업종 수집 확인을 함의하지 않는다**(덮임의 바는 슬롯 계수이고 업종 집합이 아니다 · OPEN-17C-COVERAGE-SLOT-COUNT-NOT-SET)"
_expect_log "run .*--rm .*--pull never .*--name ${PROJ}-app-run-freshness-report" "자료 축은 계약된 이름의 **읽기 전용 일회 러너**가 진다(셸에 SQL 이 0 줄이다 — 정의를 둘로 만들지 않는다)"
rm -f "$RW_STATE_FILE"
SHIM_CONFIG_FILE="$T/cfg.json" SHIM_GIT_HEAD="$REL_SHA" SHIM_RUN_RC=7 _rw_run
_expect_text 'bidvector-collection UNKNOWN .*자료 축' "러너가 비-0 이면 **자료 갈래만** UNKNOWN 이다"
_expect_text 'bidvector-backup OK' "그 run 에서도 축 A 는 그대로 판정된다(자료를 못 읽은 것이 「돌지 않았다」를 가리지 않는다)"
rm -f "$RW_STATE_FILE"
SHIM_CONFIG_FILE="$T/cfg.json" SHIM_GIT_HEAD="$REL_SHA" \
  SHIM_RUN_STDOUT="${_rw_log_prefix}freshness-report NOTICE_LIST coveredThrough=none verdict=HEALTHY notJudged=none
${_rw_log_prefix}freshness-report-complete branches=1" _rw_run
_expect_text 'bidvector-collection UNKNOWN .*자료 축의 줄' "모르는 판정 어휘는 UNKNOWN 이다(러너의 꼴이 바뀌면 조용히 초록이 되지 않는다)"

# ── 완결 표식 — 끊긴 출력을 초록으로 읽지 않는다 ─────────────────────────────
rm -f "$RW_STATE_FILE"
SHIM_CONFIG_FILE="$T/cfg.json" SHIM_GIT_HEAD="$REL_SHA" \
  SHIM_RUN_STDOUT="${_rw_log_prefix}freshness-report NOTICE_LIST coveredThrough=$(_rw_kst_today) verdict=FRESH notJudged=none" _rw_run
_expect_text 'bidvector-collection UNKNOWN .*완결 표식 없이' "표식 없이 끝난 보고는 **읽지 않는다** — 끊김과 완결이 같은 모양이면 침묵이 초록이 된다(그 한 줄은 그 자체로는 FRESH 다)"
rm -f "$RW_STATE_FILE"
SHIM_CONFIG_FILE="$T/cfg.json" SHIM_GIT_HEAD="$REL_SHA" \
  SHIM_RUN_STDOUT="${_rw_log_prefix}freshness-report NOTICE_LIST coveredThrough=$(_rw_kst_today) verdict=FRESH notJudged=none
${_rw_log_prefix}freshness-report-complete branches=2" _rw_run
_expect_text 'bidvector-collection UNKNOWN .*줄 수가 표식과 다르다' "표식의 수와 받은 줄 수가 다르면 **읽지 않는다**(한 갈래가 빠진 보고를 그 갈래만 모르는 채 통과시키지 않는다)"

# ── 두 층의 분담 — 날짜로 재지 않는 갈래의 미실행은 **축 A** 가 진다 ─────────
# 개찰 결과 갈래는 17C 에서 `NOT_JUDGED`(성숙 지연 캠페인)다. 그 갈래의 덮인 조회일은 **구조적으로**
# 과거이고 그것이 정상이다 — 자료 축이 그것을 낡음이라 말하면 건강한 캠페인이 영구히 운다.
_rw_table "$(( rw_now - 60 ))" 0 inactive
_rw_table_branches  # 개찰·낙찰 수집을 깔린 것으로 더한다(이 블록 안에서만)
_rw_seed_state OK OK
_rw_run_fresh
_expect_text 'bidvector-opening-collection OK .*날짜로 재지 않는다' "개찰 갈래의 **몇 달 과거인 덮임**이 경보를 만들지 않는다 — 그 갈래는 날짜 축이 아니고, 미실행은 이 unit 축이 진다"
_expect_no_text 'bidvector-opening-collection GAP' "그 갈래에는 자료 축 낡음이 서지 않는다"
_expect_text 'bidvector-award-collection OK' "**낙찰 수집에는 자료 축이 없다** — 17C 의 갈래는 둘이므로 그 갈래의 줄을 기다리지 않는다(기다리면 매 창 UNKNOWN 으로 거짓 경보가 되풀이된다)"
_expect_no_text 'bidvector-award-collection UNKNOWN' "없는 갈래의 줄을 **받지 못했다고 말하지 않는다**"
# **음성 대조** — 같은 자리에서 그 갈래가 일일 문턱으로 재지면 그때는 운다. 위 둘이 「그 갈래에는
# 아무 일도 일어나지 않는다」의 산출이 아님을 이 한 줄이 보인다.
_rw_seed_state OK OK
_rw_run_fresh "$(_rw_kst_today)" STALE
_expect_text 'bidvector-opening-collection GAP .*덮인 조회일이' "같은 배선에서 그 갈래의 판정이 STALE 로 오면 **그때는 운다**(위 침묵이 공허하지 않다)"
_rw_table "$(( rw_now - 100 * 60 ))" 0 inactive
# **반입과 겹친 창은 건너뛴다** — 울지 않고 앞 상태를 그대로 둔다.
# 장부를 미리 세워 **전이 계수를 수집 갈래 하나로** 좁힌다(장부가 없으면 깔리지 않은 갈래도 함께
# 울어 계수가 두 사실을 섞는다 — 그 수로는 음성 대조가 서지 않는다).
_rw_seed_state OK OK
_rw_run_fresh "$(_rw_stale_date)"
_rw_expect_sends 1 "겹치지 않은 창에서는 공백이 울린다 — **한 통**이다(아래 음성 대조의 통제군)"
if _rw_hold "$GUARD_LOCK_DIR/prod.${PROJ}.lock"; then
  _rw_run_fresh "$(_rw_stale_date)"
  _expect_rc 0 "운영 잠금이 잡혀 있어도 감시는 **끝까지 평가한다**(그 잠금은 감시의 전제가 아니다)"
  _expect_text 'bidvector-collection .*건너뛴다' "그 창의 자료 축은 **건너뛴다**(반입 중에 「자료를 못 읽었다」로 우는 것은 되풀이 경보를 가르치는 쪽이다)"
  _expect_text 'bidvector-backup OK' "건너뛴 창에서도 축 A 는 판정된다"
  _expect_no_log ' run ' "건너뛴 창에서는 일회 컨테이너를 띄우지 않는다"
  _expect_text 'bidvector-collection GAP .*앞 창의 자료 축 판정' "**재지 않은 축으로 회복을 알리지 않는다** — 앞 창의 GAP 을 그대로 들고 간다(축 A 만 보고 OK 로 내려가면 「회복됐다」가 한 통 간다)"
  _rw_expect_sends 0 "앞 창과 같은 상태라 **울지 않는다**(위 통제군은 같은 자료에서 한 통을 보냈다)"
  _rw_unhold
else
  _bad "운영 잠금 양성 대조를 세우지 못했다 — 홀더가 잠금을 잡지 못했다(그 갈래의 단언이 공허하다)"
  _rw_unhold
fi
# **감시끼리는 배제한다** — 그 미룸은 `2` 이고 `10-defer.conf` 가 없으므로 운다.
if _rw_hold "$GUARD_LOCK_DIR/prod.run-watch.excl.lock"; then
  _rw_run_fresh
  _expect_rc 2 "다른 감시 run 이 돌고 있으면 **미룸(2)** 으로 끝난다(쥔 채 끝나지 않는 감시가 감시를 영구히 침묵시키는 쪽을 택하지 않는다)"
  _rw_expect_sends 0 "그 창에서는 발송기를 부르지 않는다(판정을 하지 않았다)"
  _rw_unhold
else
  _bad "배제 잠금 양성 대조를 세우지 못했다 — 홀더가 잠금을 잡지 못했다(그 단언이 공허하다)"
  _rw_unhold
fi

# ── liveness 집합 — 「일을 했는가」가 아니라 **「돌았는가」**를 센다(cr r1 B-1) ───
# `SuccessExitStatus` 는 실패에서 **빼는** 목록이 아니라 성공에 **더하는** 목록이고, 그 안에는 설계된
# 무작업(개찰 수집·개찰 승격·낙찰 수집의 `2` = INCOMPLETE — runbook 이 「매일의 정상 결말」로 적는다)
# 과 **미룸**이 섞여 있다. `0` 만 세면 그 갈래 셋이 **건강할 때** STALE 로 울고, 영구히 우는 경보는
# 꺼진다. 그래서 장부는 ({0} ∪ SuccessExitStatus) − 미룸 으로 전진한다.
_rw_table "$rw_now" 2 inactive
_rw_ses bidvector-collection "2 4"
_rw_seed_state OK OK - "$rw_old"
_rw_run_fresh
_expect_text 'bidvector-collection OK 마지막실행' "설계된 무작업(2)으로 끝난 run 도 **돌았다** — 성공 집합에 든 그 코드가 장부를 전진시킨다(앞 성공이 문턱보다 오래됐어도 OK 다)"
_rw_expect_sends 0 "그 갈래는 건강하므로 **한 통도 가지 않는다**(거짓 미실행 경보가 서지 않는다)"
# **음성 대조** — 같은 fixture 에서 미룸 코드면 여전히 운다. 없으면 위 둘은 「무엇이든 조용하다」의 산출이다.
_rw_table "$rw_now" 4 inactive
_rw_ses bidvector-collection "2 4"
_rw_seed_state OK OK - "$rw_old"
_rw_run_fresh
_expect_text 'bidvector-collection STALE 마지막실행' "미룸(4)은 장부를 전진시키지 않는다 — 「미룸이 사흘 이어짐」 탐지가 그대로 선다(음성 대조)"
_rw_table "$rw_now" 5 inactive
_rw_ses bidvector-collection "4 5"
_rw_seed_state OK OK - "$rw_old"
_rw_run_fresh
_expect_text 'bidvector-collection STALE 마지막실행' "relay 의 5(러너 LEASE_BUSY)도 미룸이라 전진하지 않는다 — 다른 갈래의 5(ALREADY_RUNNING)는 애초에 성공 집합 밖이라 전역으로 빼도 per-unit 과 같다"
# 미룸 코드의 정본은 **이 파일 밖**이다 — 한쪽만 움직이면 건강한 무작업이 거짓 STALE 이 되거나 미룸이
# 성공으로 센다. `4` 는 공유 잠금 술어의 경합 코드이고 `5` 는 relay 러너의 LEASE_BUSY(§13.2 표)다.
if command grep -qE '_PROD_LOCK_EXIT=4' "$REPO_ROOT/tools/prod-env.sh" \
  && command grep -qE '^DEFER_EXIT_CODES="4 5"$' "$rw_src" \
  && command grep -qE 'SuccessExitStatus=4 5' "$RB"; then
  _ok "미룸 코드의 정본이 셋 다 제자리다(공유 술어의 경합 코드 · 감시의 집합 · relay drop-in) — 감시가 그 둘을 같은 집합으로 든다"
else
  _bad "미룸 코드와 그 정본이 어긋났다 — 공유 술어의 경합 코드 · 감시의 집합 · relay 의 drop-in 가운데 하나만 움직였다"
fi

# ── 미래 시각의 장부는 버린다(verifier M-1) ──────────────────────────────────
# 장부가 단조라, 앞으로 튄 시계에서 끝난 run 하나가 값을 미래에 고정하면 나이가 음수가 되어 문턱을
# **영영 넘지 않는다** — 그 갈래는 시계가 그 시각을 지날 때까지 침묵한다(설계 §2.3 #3 은 미래면
# UNKNOWN 이라 적었고 구현은 꼴만 봤다). 재현 값은 verifier 가 쓴 2100-01-01 이다.
_rw_table "$rw_now" 4 inactive
_rw_ses bidvector-collection "2 4"
_rw_seed_state OK OK - 4102444800
_rw_run_fresh
_expect_text 'bidvector-collection UNKNOWN .*미래' "미래 시각의 장부는 그 갈래를 영구히 OK 로 만들지 않는다 — 그 창은 UNKNOWN 으로 운다"
if command grep -qE '^branch bidvector-collection UNKNOWN - ' "$RW_STATE_FILE"; then
  _ok "그 run 이 미래 값을 **장부에서 버린다**(마지막 실행 칸이 빈 표식이다) — 다음 run 이 systemd 의 결말에서 다시 세운다(자기 치유)"
else
  _bad "미래 값이 장부에 남았다 — 시계가 그 시각을 지날 때까지 그 갈래가 침묵한다: $(command grep -F 'branch bidvector-collection' "$RW_STATE_FILE" | head -n1)"
fi

# ── 한 번도 받지 않은 갈래는 조용할 수 없다(verifier M-2 ⓐ) ─────────────────
# `NEVER_COLLECTED` 는 「성공 수집이 아직 없다」다. 그 가지의 `verdict=UNKNOWN` 을 지운 변이가 앞
# 판의 가드에서 **살아남았다** — 축 A 가 초록이면 자료가 0 인 갈래가 조용해지는 자리다.
_rw_table "$rw_now" 0 inactive
_rw_seed_state OK OK
SHIM_CONFIG_FILE="$T/cfg.json" SHIM_GIT_HEAD="$REL_SHA" \
  SHIM_RUN_STDOUT="${_rw_log_prefix}freshness-report NOTICE_LIST coveredThrough=none verdict=NEVER_COLLECTED notJudged=none
${_rw_log_prefix}freshness-report OPENING_RESULT_LIST coveredThrough=2026-11-20 verdict=NOT_JUDGED notJudged=MATURITY_CAMPAIGN
${_rw_log_prefix}freshness-report-complete branches=2" _rw_run
_expect_text 'bidvector-collection UNKNOWN .*성공 수집이 아직 없다' "한 번도 받지 않은 갈래는 **UNKNOWN 으로 운다**(축 A 가 초록이어도 자료가 0 이면 조용할 수 없다)"
_rw_expect_sends 1 "그 전이로 한 통 간다"

# ── 감시 간격을 못 얻으면 그 항은 0 이다(verifier M-2 ⓑ) ────────────────────
# 문턱의 셋째 항은 **감시 지연**이고, 감시 타이머의 간격을 못 얻으면 **0**(fail-closed — 문턱이
# 좁아진다)이다. 큰 수로 바꾼 변이가 앞 판에서 살아남았다 — 그 판에서는 문턱이 부풀어 **전 갈래가
# 침묵**한다. 값이 만드는 거동(문턱 수와 감시 자기 갈래의 판정) 둘로 잠근다.
rw_keep="$(cat "$RW_TABLE")"
printf '%s\n' "$rw_keep" | command grep -v 'bidvector-run-watch.timer|OnCalendar' > "$RW_TABLE"
rm -f "$RW_STATE_FILE"
_rw_run_fresh
_expect_text "bidvector-collection OK .*문턱=${RW_THRESHOLD_NO_SELF}분" "감시 간격을 못 얻으면 셋째 항이 0 이다(${RW_THRESHOLD_NO_SELF}분 = 2 × ${RW_GAP_UNIT} + ${RW_TSS_MIN}) — 큰 수로 부풀면 전 갈래가 침묵한다"
_expect_text 'bidvector-run-watch UNKNOWN .*발화 간격을 재지 못했다' "그 사실은 감시 자기 갈래가 UNKNOWN 으로 따로 말한다(문턱만 좁히고 침묵하지 않는다)"
printf '%s\n' "$rw_keep" > "$RW_TABLE"

# ── 보관 벌 수 축을 재지 못하면 말한다(verifier L-3) ────────────────────────
# `--keep` 을 unit 의 `ExecStart` 에서 못 읽으면 앞 판은 그 축을 **조용히 껐다**. 「재지 못했다」는
# 「낡았다」가 아니므로 `UNKNOWN` 이고, 그 가름을 두 열로 잰다(양성 대조는 바로 아래 보관 블록의
# 「벌이 --keep 를 넘으면 운다」다).
_rw_table "$(( rw_now - 100 * 60 ))" 0 inactive
rw_keep="$(cat "$RW_TABLE")"
printf '%s\n' "$rw_keep" | command grep -v 'bidvector-backup.service|ExecStart' > "$RW_TABLE"
: > "$T/rw-backups/.20261204T064000-scheduled.partial"
_rw_seed_state OK OK
_rw_run_fresh
_expect_text 'bidvector-backup UNKNOWN .*--keep 을 읽지 못했다' "보관 벌 수 축을 재지 못하면 **UNKNOWN 으로 말한다**(조용히 꺼지지 않는다 · fail-closed)"
# 한 축을 못 재는 것과 **남은 자리**는 무관하다 — 조기 반환이 이미 센 수를 버리면 「갈래는 울지만
# 자리 수는 사라지는」 반쪽 경보가 된다(cr r2 L-1).
_expect_text 'bidvector-backup UNKNOWN .*--keep 을 읽지 못했다.*staging 자리 1 개' "축을 못 재도 남은 staging 자리는 함께 말한다"
rm -f "$T/rw-backups/.20261204T064000-scheduled.partial"
printf '%s\n' "$rw_keep" > "$RW_TABLE"

# ── 계획만 보는 run 은 전이를 소비하지 않는다(레인 발견 S-1) ─────────────────
# `--dry-run` 경로에 단언이 **하나도 없었다**(전수 grep — 감시 쪽 일치 0). runbook 은 손 실행에 그
# 꼴을 권하므로, 그 run 이 장부를 전진시키면 운영자가 한 번 들여다본 대가로 그 갈래의 미실행 경보가
# 사라진다. 발송 실패(cr H-2)와 같은 부류이고 같은 자리다.
rm -rf "$T/rw-backups"; install -d -m 0755 "$T/rw-backups" \
  || _die "보관 fixture 를 다시 만들지 못했다 — 판정 불가" 2
_rw_table "$rw_old" 0 inactive
_rw_seed_state OK OK - "$rw_old"
rw_args_keep=("${RW_ARGS[@]}")
RW_ARGS+=(--dry-run)
_rw_run_fresh
_expect_rc 0 "계획만 보는 run 은 0 으로 끝난다"
_rw_expect_sends 0 "그 창은 **한 통도 보내지 않는다**(발송기를 부르지 않는다)"
_expect_text 'run-watch: 보내지 않았다' "무엇을 보내려 했는지는 journal 에 말한다"
RW_ARGS=("${rw_args_keep[@]}")
_rw_run_fresh
_rw_expect_sends 1 "다음 **진짜** 창이 같은 전이를 보낸다 — 계획 run 이 경보를 삼키지 않는다(장부에 앞 판정이 남았다)"

# ── systemd 가 준 미래 결말도 결말이 아니다(cr r2 M-1 · vr R2-M1) ────────────
# 미래 검사가 **장부에만** 걸려 있으면 앞으로 튄 시계에서 끝난 run 의 마침 시각이 장부에 박히고,
# 다음 창은 그 장부를 미래로 보아 울고 장부를 비우고, 그 다음 창은 다시 `OK`(회복)다 — 주기 2 로
# **창마다 한 통**이 가는 진동이다. 받지 않으면 두 창이 같은 판정이라 전이가 없다. verifier 가
# 재현한 두 꼴(먼 미래 · 여섯 시간 뒤)을 창 둘씩 센다.
for rw_case in 86400 21600; do
  rm -f "$RW_STATE_FILE"
  _rw_table "$(( rw_now + rw_case ))" 0 inactive
  _rw_run_fresh
  _expect_text 'bidvector-collection UNKNOWN .*마지막 실행을 모른다' "미래 결말은 받지 않는다(+${rw_case}초) — 첫 창이 **모른다**로 선다"
  if command grep -qE '^branch bidvector-collection UNKNOWN - ' "$RW_STATE_FILE"; then
    _ok "그 창의 장부도 빈 표식이다(+${rw_case}초) — 다음 창이 그 값을 미래로 읽어 울 자리가 없다"
  else
    _bad "미래 결말이 장부에 박혔다(+${rw_case}초): $(command grep -F 'branch bidvector-collection' "$RW_STATE_FILE" | head -n1)"
  fi
  _rw_run_fresh
  _rw_expect_sends 0 "다음 창은 **조용하다**(+${rw_case}초) — OK ↔ UNKNOWN 진동이 서지 않는다"
done

# ── 성공 집합을 못 읽으면 liveness 는 {0} 이다(vr R2-L2) ─────────────────────
# 기본값이 `2` 를 품으면 그 코드를 성공 집합에 두지 않은 unit 의 `2` 까지 「돌았다」가 되어 장부가
# 전진한다 — 그 갈래의 미실행 경보가 사라진다(침묵 쪽으로 틀린다). `SuccessExitStatus` 행이 없는
# 판에서 재는 fail-closed 꼴이다.
_rw_table "$rw_now" 2 inactive
_rw_seed_state OK OK - "$rw_old"
_rw_run_fresh
_expect_text 'bidvector-collection STALE 마지막실행' "성공 집합을 못 읽으면 liveness 는 {0} 이다 — 집합 밖의 2 는 장부를 전진시키지 않는다"
_rw_expect_sends 1 "그 전이로 한 통 간다"

# ── 파일 축은 이미 비정상인 판정을 덮지 않는다(vr R2-L3) ─────────────────────
# `UNKNOWN`(재지 못했다)을 `STALE`(낡았다)로 덮으면 「돌지 않는다」가 「파일이 낡았다」로 가려진다.
# 그 규율을 세운 커밋이 그것을 잠그지 않아 변이가 살아남았다. 두 사실을 **함께** 말하는지 본다.
rm -rf "$T/rw-backups"; install -d -m 0755 "$T/rw-backups" \
  || _die "보관 fixture 를 다시 만들지 못했다 — 판정 불가" 2
: > "$T/rw-backups/.20261204T064000-scheduled.partial"
_rw_table "$rw_now" 0 inactive
_rw_seed_state OK OK
sed -i 's/^branch bidvector-backup OK .*/branch bidvector-backup OK 4102444800 -/' "$RW_STATE_FILE"
_rw_run_fresh
_expect_text 'bidvector-backup UNKNOWN .*staging 자리' "파일 축은 UNKNOWN 을 STALE 로 덮지 않는다 — 재지 못한 사실과 남은 자리를 함께 말한다"
rm -rf "$T/rw-backups"; install -d -m 0755 "$T/rw-backups" \
  || _die "보관 fixture 를 다시 만들지 못했다 — 판정 불가" 2

# ── 손상 장부에서는 앞 줄의 값도 쓰지 않는다(vr R2-L4) ───────────────────────
# 손상 줄 **앞**까지 파싱된 값이 남으면 먼저 적힌 갈래만 장부를 이어받는 반쪽 상태가 된다(갈래마다
# 임의로 다른 처우다). 마침 시각이 없는 꼴로 둬 **장부 값만** 보이게 하고 잰다.
_rw_table - 4 inactive
{
  printf '# bidvector run-watch state v1\n'
  printf 'watchedAt %s\n' "$rw_now"
  printf 'branch bidvector-collection STALE %s 4\n' "$rw_old"
  printf '이 줄은 모르는 줄이다\n'
} > "$RW_STATE_FILE"
_rw_run_fresh
_expect_text 'bidvector-collection UNKNOWN 마지막실행=unknown' "손상 장부에서는 **앞 줄의 값도 쓰지 않는다**(먼저 적힌 갈래만 이어받는 반쪽 상태가 없다)"

# ── 미래 시작 시각은 유예를 늘 참으로 만들지 않는다(vr r3 M-1) ──────────────
# `exit_ts` 쪽만 잠겨 있었고 `start_ts` 거름 줄을 지운 변이가 살아남았다. 그 줄이 없으면 앞으로 튄
# 시계로 시작한 `activating` run 은 실제 시계가 그 시각을 지날 때까지 **「도는 중이다」로 조용하다**
# — 매달린 run 이 유예 안에 있는 것으로 보인다. 지금 거동은 시작 시각을 **읽지 못한 것으로** 보고
# 울린다(fail-closed). 사유 문면이 「넘겼다」로 찍히는 자리는 후속으로 등재했다(cr r3 L-4).
_rw_table "$(( rw_now + 86400 ))" 0 activating
_rw_seed_state OK OK
_rw_run_fresh
_expect_text 'bidvector-collection STALE .*도는 중인데 유예' "미래 시작 시각은 유예를 늘 참으로 만들지 않는다 — 매달린 run 이 조용해지지 않는다"
_rw_expect_sends 1 "그 전이로 한 통 간다"

# ── 손상은 꼴이 틀린 branch 줄에서도 앞 값을 버린다(vr r3 L-1) ───────────────
# 앞 라운드의 단언은 `_state_forget` 호출 넷 가운데 「모르는 줄」 하나만 쟀고, 「branch 줄의 꼴이
# 아니다」 경로의 변이가 살아남았다. 그 경로는 **앞 줄이 이미 파싱된 뒤**에 서므로 반쪽 상태가 실제로
# 생기는 자리다 — 먼저 적힌 갈래만 장부를 이어받는다. 마침 시각이 없는 꼴로 둬 장부 값만 보이게 한다.
_rw_table - 4 inactive
{
  printf '# bidvector run-watch state v1\n'
  printf 'watchedAt %s\n' "$rw_now"
  printf 'branch bidvector-collection STALE %s 4\n' "$rw_old"
  printf 'branch bidvector-backup OK %s\n' "$rw_now"
} > "$RW_STATE_FILE"
_rw_run_fresh
_expect_text 'bidvector-collection UNKNOWN 마지막실행=unknown' "꼴이 틀린 branch 줄에서도 **앞 줄의 값을 버린다**(먼저 적힌 갈래만 이어받는 반쪽 상태가 없다)"
# `_expect_text` 는 ERE 다 — 괄호를 그대로 두면 **군(group)** 이 되어 같은 문면이 없는 패턴이 된다.
_expect_text '장부가 손상됐다\(branch 줄의 꼴이 아니다\)' "손상 사유를 그 꼴로 말한다"

# ── 축 A 의 이름은 한 어휘다(cr r2 M-2) ─────────────────────────────────────
# `2`(설계된 무작업)가 장부를 전진시키므로 「마지막 성공」은 거짓말이다 — 받는 사람이 journal 의 판정
# 줄과 본문을 다른 뜻으로 읽는다. 보내는 쪽 셋에 옛 어휘가 **하나도 없는지** 세고, wire 플래그는
# 그대로인지 함께 본다(이름만 고치고 계약을 깨면 경보 하네스가 붉어진다 — 그 쪽은 본문 전문 등식).
rw_vocab_src=("$REPO_ROOT/tools/prod-run-watch.sh" "$REPO_ROOT/tools/prod-alert-telegram.sh" \
  "$REPO_ROOT/tools/prod-alert-check.sh")
rw_vocab_old="$(command grep -h -o -e '마지막성공' -e '마지막 성공' "${rw_vocab_src[@]}" | command grep -c '' || true)"
rw_vocab_new="$(command grep -h -o -e '마지막실행' -e '마지막 실행' "${rw_vocab_src[@]}" | command grep -c '' || true)"
if [ "$rw_vocab_old" = 0 ] && [ "$rw_vocab_new" -ge 10 ]; then
  _ok "축 A 의 이름 — 보내는 쪽 셋에 옛 어휘가 0 자리이고 새 어휘가 $rw_vocab_new 자리다(journal·본문·사유가 한 뜻)"
else
  _bad "축 A 의 이름이 갈렸다 — 옛 어휘 $rw_vocab_old 자리 · 새 어휘 $rw_vocab_new 자리(기대: 0 · 10 이상)"
fi
if command grep -q -- '--last-success' "$REPO_ROOT/tools/prod-run-watch.sh"; then
  _ok "wire 플래그는 그대로다 — 어휘를 옮기면서 경보 스크립트와의 계약을 깨지 않았다"
else
  _bad "감시가 경보를 부르는 플래그 이름이 사라졌다(--last-success)"
fi

# ── 백업 갈래 — 17J 가 넘긴 축 둘(§8.7) ──────────────────────────────────────
# 이름 꼴은 `tools/prod-backup.sh` 에서 읽는다(사본을 두면 꼴을 바꾸는 날 감시가 fail-open 이다).
_rw_table "$(( rw_now - 100 * 60 ))" 0 inactive
_rw_seed_state OK OK
rm -rf "$T/rw-backups"; install -d -m 0755 "$T/rw-backups" || _die "보관 fixture 를 다시 만들지 못했다 — 판정 불가" 2
for rw_i in $(seq 1 15); do
  install -d -m 0755 "$T/rw-backups/$(printf '202612%02dT064000-scheduled' "$rw_i")" \
    || _die "보관 fixture 를 만들지 못했다 — 판정 불가" 2
done
_rw_run_fresh
_expect_text 'bidvector-backup STALE .*--keep' "보관 벌이 --keep 를 넘으면 운다 — 보관 정리가 건너뛰어진 run 은 **0 으로 끝나** 아무것도 울리지 않는다(그 수는 unit 의 ExecStart 에서 읽는다)"
rm -rf "$T/rw-backups"; install -d -m 0755 "$T/rw-backups" || _die "보관 fixture 를 다시 만들지 못했다 — 판정 불가" 2
install -d -m 0755 "$T/rw-backups/.20261204T064000-scheduled.partial" || _die "staging fixture 를 만들지 못했다 — 판정 불가" 2
_rw_seed_state OK OK
_rw_run_fresh
_expect_text 'bidvector-backup STALE .*staging' "치우지 않은 staging 자리가 상태를 올린다(그날의 실패는 OnFailure 가 울렸지만 **쌓이는 것**은 아무도 말하지 않는다)"
_rw_expect_sends 1 "그 전이로 한 통 간다"
_rw_run_fresh
_rw_expect_sends 0 "원인이 남는 동안은 조용하다(전이 규칙이 되풀이를 막는다 — 매일 우는 쪽을 택하지 않는다)"

# ── 등재본 밖의 타이머 · 발송 실패 ───────────────────────────────────────────
printf '%s.timer enabled enabled\n' bidvector-backup bidvector-collection bidvector-run-watch bidvector-brand-new > "$RW_LIST_FILE"
rm -f "$RW_STATE_FILE"
_rw_run_fresh
_expect_text 'bidvector-brand-new' "깔렸는데 등재본에 없는 타이머도 **감시하고 말한다**(등재본만 보면 새 갈래가 안 보인다)"
_rw_list_baseline
rm -f "$RW_STATE_FILE"
RW_ALERT_RC=1 _rw_run_fresh
_expect_rc 4 "보내야 했는데 보내지 못하면 **4** 다(통로가 죽은 것은 조용할 수 없다 — journal 이 정본이다)"
_expect_text 'run-watch: 평가' "그 run 도 **끝까지 평가한다**(한 통을 못 보낸 것이 나머지 갈래의 평가를 멈추지 않는다)"
# **첫 창(장부 없음)에서 못 보낸 전이도 다음 창이 보낸다**(verifier r1 H-2 의 재현 꼴). 장부가 있는
# 창 둘은 아래에서 재지만, 첫 창은 앞 판정이 `미평가` 라 **다른 줄**이 진다 — 판정 어휘만 장부에
# 쓰는 `case` 다. `미평가` 가 실리면 다음 run 의 장부 읽기가 그 줄을 모르는 줄로 보아 **장부 전체를
# 손상**으로 판정하고 전 갈래가 `UNKNOWN` 으로 운다(한 번의 5xx 가 되풀이 경보가 된다).
rw_fail1="$(_rw_sends)"
if [ "${rw_fail1:-0}" -gt 0 ]; then
  _ok "첫 창이 보낼 전이를 실제로 가졌다(시도 ${rw_fail1} 통) — 아래 재발송 비교가 공허하지 않다"
else
  _bad "첫 창에 보낼 전이가 0 이다 — 재발송을 잴 자리가 없다(fixture 가 비었다)"
fi
rw_bad_v="$(awk '$1 == "branch" && $3 !~ /^(OK|STALE|GAP|UNKNOWN)$/ {n++} END {print n+0}' "$RW_STATE_FILE")"
if [ "$rw_bad_v" = 0 ]; then
  _ok "못 보낸 첫 창은 장부에 **판정 어휘만** 남긴다(미평가가 실리면 다음 run 이 장부를 손상으로 보고 전 갈래가 운다)"
else
  _bad "장부에 판정 어휘 밖의 줄이 ${rw_bad_v} 개다: $(awk '$1 == "branch" && $3 !~ /^(OK|STALE|GAP|UNKNOWN)$/ {print; exit}' "$RW_STATE_FILE")"
fi
rw_eval_n="$(sed -n 's/.*run-watch: 평가 \([0-9][0-9]*\) .*/\1/p' "$T/out" | tail -n1)"
rw_state_n="$(awk '$1 == "branch" {n++} END {print n+0}' "$RW_STATE_FILE")"
if [ "$(( ${rw_eval_n:-0} - rw_state_n ))" = "$rw_fail1" ]; then
  _ok "장부에서 빠진 갈래 수가 못 보낸 수와 같다(평가 ${rw_eval_n} − 장부 ${rw_state_n} = ${rw_fail1}) — 못 보낸 갈래만 앞 판정에 머문다"
else
  _bad "평가 ${rw_eval_n} − 장부 ${rw_state_n} 이 못 보낸 ${rw_fail1} 과 다르다 — 보낸 갈래를 빼먹거나 못 보낸 갈래를 전진시켰다"
fi
_rw_run_fresh
_expect_rc 0 "통로가 살아난 다음 창은 0 이다"
_rw_expect_sends "$rw_fail1" "첫 창에서 못 보낸 전이를 **다음 창이 같은 수로 다시 보낸다**(장부가 없던 창의 실패도 경보를 삼키지 않는다)"

# **발송에 실패한 갈래는 다음 창에 다시 보낸다**(cr r1 H-2). 새 판정을 장부에 쓰면 다음 창에
# `prev == verdict` 라 전이가 없고, 한 번의 429·5xx·일시적 DNS 실패가 그 갈래의 미실행 경보를
# **영구히 삼킨다**(멈춘 갈래는 상태가 더 바뀌지 않는다). 창 둘을 이어 **발송 계수**로 잰다.
# 백업 파일 축을 **평상으로 되돌린다** — 앞 블록이 남긴 staging 자리가 그 갈래를 STALE 로 만들어
# 발송 계수가 두 사실을 섞는다(이 블록이 세는 것은 수집 갈래의 전이 **하나**다).
rm -rf "$T/rw-backups"; install -d -m 0755 "$T/rw-backups"   || _die "보관 fixture 를 다시 만들지 못했다 — 판정 불가" 2
_rw_table "$rw_old" 0 inactive
_rw_seed_state OK OK - "$rw_old"
RW_ALERT_RC=1 _rw_run_fresh
_expect_rc 4 "통로가 죽은 창은 4 로 끝난다(그 창의 전이 하나를 보내지 못했다)"
_rw_expect_sends 1 "그 창은 한 통을 **시도했다**(발송기가 비-0 으로 끝났다)"
_expect_text 'run-watch: 보내지 못했다' "못 보낸 사실을 journal 에 남긴다(자격·통로의 자리는 §13.2)"
_rw_run_fresh
_expect_rc 0 "통로가 살아난 다음 창은 0 이다"
_rw_expect_sends 1 "다음 창이 **같은 전이를 다시 보낸다** — 발송 실패가 경보를 삼키지 않는다(앞 판정이 장부에 남아 전이가 살아 있다)"

# ── 감시가 이름으로 부르는 갈래는 등재본 안이다(cr r1 M-1) ───────────────────
# 감시 대상의 **열거**는 등재본이 지지만 **역할 연결**은 리터럴이다 — 자기 갈래 · 자료 갈래 둘(17C 의
# `CollectionBranch` 와의 대응) · 백업 파일 축. 운영자가 그 넷 가운데 하나를 rename 하면 등재본과
# runbook 을 같이 고쳐도 **그 축이 조용히 빠진다**(감시는 돌고 그 갈래만 안 본다). 그래서 멤버십을
# 구조로 닫는다. 경로 꼴(`/etc/bidvector-v2/...`)은 unit 이름이 아니므로 앞 글자로 가른다.
rw_lit="$(sed 's/#.*//' "$rw_src" | command grep -ohE '(^|[^/A-Za-z-])bidvector-[a-z-]+' \
  | sed 's/.*\(bidvector-\)/\1/' | sort -u)"
rw_lit_n="$(printf '%s\n' "$rw_lit" | command grep -c . || true)"
rw_lit_extra="$(comm -23 <(printf '%s\n' "$rw_lit") \
  <(sed -n '/^[[:space:]]*#/d; /^[[:space:]]*$/d; s/[[:space:]]*$//; p' config/quality/run-watch-units.txt | sort -u))"
if [ "${rw_lit_n:-0}" -ge 4 ] && [ -z "$rw_lit_extra" ]; then
  _ok "감시가 이름으로 부르는 갈래 ${rw_lit_n} 개가 전부 등재본 안이다(뽑은 수를 함께 센다 — 0 개를 뽑고 초록인 판을 막는다)"
else
  _bad "감시의 unit 이름 리터럴이 등재본 밖이다(뽑은 수 ${rw_lit_n:-0} · 밖: $(printf '%s' "$rw_lit_extra" | tr '\n' ' ')) — rename 이 한쪽만 움직이면 그 축이 조용히 빠진다"
fi

# ── 쓰기 0 · 운영 host 무접촉의 구조 ─────────────────────────────────────────
if ! command grep -qE '(psql|docker exec|pg_dump|INSERT|UPDATE|DELETE)' "$rw_src"; then
  _ok "감시에 쓰기·질의 어휘가 없다(psql·docker exec·pg_dump·INSERT·UPDATE·DELETE) — 자료 축은 러너 하나가 지고 그 러너는 읽기 전용이다"
else
  _bad "감시에 쓰기·질의 어휘가 있다 — 셸이 직접 질의하면 「성공 수집」의 정의가 둘이 되고 그 등식은 CI 에서 잴 수 없다"
fi
if ! command grep -qE 'sudo|systemctl (start|stop|restart|enable|disable)' "$rw_src"; then
  _ok "감시가 unit 을 움직이지 않는다(sudo·start·stop·enable 없음) — 조회만 한다"
else
  _bad "감시가 unit 을 움직이는 어휘를 들었다 — 감시는 고치지 않는다(고치는 것은 사람이다)"
fi
unset rw_src rw_tbl rw_code RW_UNITS_FILE rw_want rw_rb_units rw_missing rw_extra \
  RW_SH RW_TABLE RW_CAL_TABLE RW_LIST_FILE RW_STATE_FILE RW_ALERT_LOG RW_SYSCTL_LOG \
  rw_now RW_GAP_UNIT RW_GAP_SELF RW_TSS_MIN RW_THRESHOLD_WANT RW_THRESHOLD_NO_TSS \
  rw_keep rw_old rw_case rw_state_mode rw_i RW_ARGS RW_HOLDER RW_CAL_UTC_HOST \
  RW_GAP_WEEKLY RW_WEEKLY_OFFSET RW_UNCUT_MAX rw_spec_n rw_lit rw_lit_n rw_lit_extra \
  RW_THRESHOLD_NO_SELF rw_args_keep rw_fail1 rw_bad_v rw_eval_n rw_state_n rw_vocab_src rw_vocab_old rw_vocab_new

# 이 블록들이 쓴 임시값을 걷는다(cr L-8 — 같은 파일의 다른 임시값과 같은 관례).
unset DIR_EXPECT RELAYENV_EXPECT KONEPSENV_EXPECT dir_lines relayenv_lines konepsenv_lines \
  COL_LOG col_log_lines col_log_code col_log_install_n col_log_tee_n col_log_rm_n col_log_install_at col_log_tee_at \
  q_block q_block_n q_block_exec q_block_last q_ok_n q_noname_n q_namenull_n q_useremp_n \
  q_usernull_n q_dbemp_n q_dbnull_n q_blocked q_exec_n q_danger_n q_danger_hit q_bin_got \
  q_bin_want q_unlisted Q_REAL_TOOLS Q_DANGER_TOOLS Q_UNLISTED_TOOLS Q_DANGER_RE QBASH \
  q_denied q_why q_rest_n q_rest_files STEP4_EXPECT q_fence q_fence_n q_marker_n \
  Q_CFG_CURRENT QENV q_shimvar_log q_shimvar_keep q_src_n q_cut_extra q_bt_block q_expect_link \
  q_expect_psql q_cmp_rc \
  ENVF_DIRECTIVE envf_relay envf_mentions \
  envkey_inline alert_block alert_service limitcore_vals alert_user_n alert_lc_verbatim \
  esp_prefixes ESP_HEAD ESP_TAIL_SIB ESP_TAIL_WATCH esp_sib esp_watch \
  SES_WANT_SET ses_pairs AFTER_WANT_SET after_pairs \
  ONCAL_WANT_SET oncal_pairs oncal_order_bad TSS_WANT_SET tss_pairs tss_ineq_bad tss_min_gap

echo "prod-guards-check: 통과 ${PASS} · 어긋남 ${FAIL}"
# **미뤄 둔 판정 불가**(M16/16F-2 cr L-3(r2)) — 추출 절이 KST 자정을 걸쳤으면 그 절의 어긋남은 거짓일
# 수 있고 진짜 결함과 가를 수 없다. 뒤 절을 다 돌린 **뒤** 여기서 낸다(어긋남 0 이어도 낸다 — 그 run 의
# 추출 절은 판정이 아니다).
[ -z "${EX_MIDNIGHT_CROSSED:-}" ] \
  || _die "추출 절이 KST 자정을 걸쳤다(${EX_TODAY} → ${EX_MIDNIGHT_CROSSED}) — 그 절의 판정은 무효다(위 계수에 그 절의 거짓 어긋남이 섞였을 수 있다). 다시 돌린다(판정 불가)" 2
[ "$FAIL" -eq 0 ] || exit 1
