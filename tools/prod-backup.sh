#!/usr/bin/env bash
# M17/17J — 운영 스택의 **정기 논리 백업 한 벌**을 뜨고, 뜬 것이 읽히는지 보고, 보관을 닫는다
# (runbook §8). 덤프 자체는 `tools/db-backup.sh` 가 뜬다 — 두 번째 구현을 두지 않는다.
#
#     ./tools/prod-backup.sh --env-file <운영 env> --state-dir <dir> --backup-dir <dir> \
#         --keep <N> --min-free-mb <N> --max-row-drop-pct <N> [--project <이름>] [--prune-only]
#
# **이 래퍼가 닫는 것 둘**: 「백업이 없다」와 「있는 백업을 백업 자신이 지운다」.
# 반입(`tools/prod-deploy.sh`)이 뜨는 백업은 반입이 있을 때만 있고 간격에 상한이 없다 — 17G 실측으로
# 최근 간격이 0.1~61.8 시간이고 그 앞 한 번이 452 시간이었다. 이 래퍼를 host 타이머에 걸면 최악 손실
# 구간이 **그 주기**로 묶인다(`OPEN-17G-NO-BACKUP-TIMER`).
#
# **막지 않는 것**(runbook §8 이 같은 목록을 싣는다):
#   · **같은 디스크**다 — 디스크·host 를 잃으면 백업도 함께 잃는다(17L).
#   · **측정과 덤프의 시점 차** — `db-backup.sh` 는 측정 질의를 먼저 돌리고 그 뒤에 덤프를 뜬다(두
#     트랜잭션이다). 아래 잠금은 **일회 러너**만 배제하므로 상주 app 의 쓰기가 그 사이에 들어올 수 있고,
#     그러면 manifest 의 행 수와 덤프 내용이 몇 행 어긋난다. 이 래퍼는 `db-backup.sh` 의 거동을 바꾸지
#     않는다(계약 D-1).
#   · **미실행** — 타이머가 뜨지 않으면 이 래퍼는 돌지 않고, 돌지 않은 service 는 실패하지 않는다
#     (`OPEN-17G-NO-MISSED-RUN-ALERT` · 받는 자리 M17/17K). 두는 것은 runbook §8 의 「가장 최근 정기
#     백업의 나이」 한 줄뿐이다.
#
# **전제를 기존 다섯 래퍼에서 그대로 베끼지 않았다.** 백업은 **postgres 컨테이너 하나를 읽는 일**이고,
# app 스택을 띄우는 데만 쓰이는 전제를 베끼면 그것이 어긋날 때마다 **백업이 없는 날**이 된다 — 이
# 스크립트의 목적과 정확히 반대다. 그래서 가름 질문이 하나다: **어긋나면 백업이 해롭거나 무가치한가.**
#   넣는 것 — 잠금 둘(반입과 직렬) · `pending` == `current`(반쯤 반입된 스택) · **반입 트리 == 그
#     release 의 커밋**(postgres 컨테이너를 찾는 compose 파일이 그 트리에서 읽힌다 — 다른 커밋의 배선이면
#     다른 프로젝트의 postgres 를 뜰 수 있다) · 해석된 `.name` == 잠금 이름 · compose 판 하한.
#   넣지 않는 것 — `_prod_images_match`(그 넷은 `bidvector/{app,web,proxy,ml-serving}` 이고 **postgres 는
#     그 집합에 없다**. compose 가 digest 로 핀한다) · `_prod_config_surface_ok`(app 컨테이너를 하나도
#     띄우지 않는다) · `_prod_oneoff_residue`(같은 사유 + 러너가 신호로 죽은 날마다 백업이 사라진다) ·
#     `_prod_jvm_env_log_free`(JVM 을 띄우지 않고 바깥 호출이 0 이라 URL 이 없다) · 일회 컨테이너 이름
#     충돌·신호 trap·`ExecStopPost`(일회 컨테이너를 만들지 않는다).
#   그 셋을 넣지 않았다는 것은 `tools/prod-guards-check.sh` 가 **성공으로** 잰다(그 가드를 더하는 변이는
#   그 단언에서 선다).
#
# 종료 코드 — `db-backup.sh` 의 셋(1·2·3)과 이 래퍼의 둘(3·4)이 겹치므로 **옮겼다**. 번역을 하지 않으면
# 뜻이 반대인 둘이 같은 수로 만난다: 래퍼 3(전제를 고쳐야 한다) ↔ db-backup 3(대상이 틀렸다).
#
#   0  한 벌을 뜨고 읽기 점검·행 수 비교·보관 정리까지 끝났다
#   3  **이 래퍼의 전제 실패** — 인자 · 보관 디렉터리 · 반입 트리 · 반입 기록 · 여유 공간 하한
#   4  **미뤘다**(잠금 경합) — **경보를 울린다**(아래)
#   5  `db-backup.sh` 의 `1` — 측정·덤프 실패
#   6  `db-backup.sh` 의 `2` — 도구 부재
#   7  `db-backup.sh` 의 `3` — 사용법·대상 오류(컨테이너가 안 돈다 · 출력 자리가 비어 있지 않다)
#   8  **모르는 코드** — `db-backup.sh` 의 셋 밖
#   9  **뜬 것이 읽히지 않는다** — 그 벌은 staging 자리에 남고 보관 정리는 돌지 않았다
#  10  **표 수·행 수가 직전 정기 벌보다 줄었다** — 그 벌은 남고 보관 정리는 돌지 않았다
#  11  **보관 정리가 거절했다** — 아무것도 지우지 않았다
#
# `1`·`2` 는 이 래퍼가 내지 않는 값이다 — 나오면 셸이 `set -e` 로 죽은 것이고 경보 대상이다.
#
# **미룸(`4`)에 `10-defer.conf` 를 두지 않는다 — 다른 여섯 갈래와 반대 판단이다.** 수집·훑기의 미룸은
# 「다음 주기에 같은 일을 한다」라서 설계된 정상이다. 백업의 주기는 하루 한 번이고 미룬 날은 **그날
# 백업이 없는 날**이다 — 이 slice 가 세우려는 「손실 구간 상한」이 조용히 깨진다. 그래서 운다. 도달
# 경로는 좁다(runbook §8 이 시각의 유도를 적는다): 남는 것은 그 창에 운영자가 손으로 반입하는 경우고,
# 그때는 **반입이 자기 백업을 뜨므로** 데이터가 빠지지 않는다.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"
# shellcheck source=tools/prod-env.sh
. "$REPO_ROOT/tools/prod-env.sh"

_die() { echo "prod-backup: $1" >&2; exit "${2:-3}"; }

# 값 없는 플래그는 전제 실패(3)다 — `$# == 1` 인데 `shift 2` 를 하면 `set -e` 아래에서 스크립트가 **그
# 자리에서 1 로, 아무 말 없이** 죽는다(M15/15Q cr H-1 · 네 래퍼가 같은 가드를 쓴다).
_need() { [ "$#" -ge 2 ] || _die "$1 에 값이 없다 — 플래그 뒤에 값을 둔다" 3; }

# **정기 백업의 이름 꼴 — 한 자리에서 정의한다.** 반입 백업은 `<시각>-pre-<release>` 이므로 이 꼴을 가질
# 수 없고, 보관 정리는 **이 꼴만** 본다(계약 D-2). 앵커 둘(`^`·`$`)이 접두·접미·공백을 막는다.
BK_SCHEDULED_RE='^[0-9]{8}T[0-9]{6}-scheduled$'
# 뜨는 도중의 자리. **정기 꼴이 아니다** — 그래서 실패가 남긴 자리는 지울 대상도, 보관 계수도 아니다
# (반쯤 쓰인 벌이 옛 벌을 밀어내는 길이 구조적으로 없다).
BK_STAGING_PREFIX='.'
BK_STAGING_SUFFIX='-scheduled.partial'

ENVF="" STATE="" BACKUP_DIR="" PROJECT="" KEEP="" MIN_FREE_MB="" MAX_ROW_DROP_PCT="" PRUNE_ONLY=""
while [ "$#" -gt 0 ]; do
  case "$1" in
    --env-file) _need "$@"; ENVF="$2"; shift 2 ;;
    --state-dir) _need "$@"; STATE="$2"; shift 2 ;;
    --backup-dir) _need "$@"; BACKUP_DIR="$2"; shift 2 ;;
    --project) _need "$@"; PROJECT="$2"; shift 2 ;;
    --keep) _need "$@"; KEEP="$2"; shift 2 ;;
    --min-free-mb) _need "$@"; MIN_FREE_MB="$2"; shift 2 ;;
    --max-row-drop-pct) _need "$@"; MAX_ROW_DROP_PCT="$2"; shift 2 ;;
    --prune-only) PRUNE_ONLY=1; shift ;;
    *) _die "알 수 없는 인자: $1" 3 ;;
  esac
done
_usage="사용법: $0 --env-file <운영 env> --state-dir <dir> --backup-dir <dir> --keep <N> --min-free-mb <N> --max-row-drop-pct <N> [--project <이름>] [--prune-only]"
[ -n "$ENVF" ] && [ -n "$STATE" ] && [ -n "$BACKUP_DIR" ] \
  && [ -n "$KEEP" ] && [ -n "$MIN_FREE_MB" ] && [ -n "$MAX_ROW_DROP_PCT" ] || _die "$_usage" 3

# ── 값의 꼴 — **기본값을 지어내지 않는다** ─────────────────────────────────────
# 세 값은 전부 운영자 결정이고(runbook §8 이 유도를 적는다) 미설정이 기동 실패다. `0` 과 앞 0 을 받지
# 않는다: `--keep 0` 은 「전부 지운다」이고, 앞 0 은 운영자가 읽는 수와 다를 수 있다.
[[ "$KEEP" =~ ^[1-9][0-9]{0,2}$ ]] \
  || _die "--keep 은 1 이상 999 이하의 정수다(앞 0·0·공백을 받지 않는다 — 0 은 '전부 지운다'가 되는 값이다): ${KEEP}" 3
[[ "$MIN_FREE_MB" =~ ^[1-9][0-9]{0,7}$ ]] \
  || _die "--min-free-mb 는 1 이상의 정수(MB)다: ${MIN_FREE_MB}" 3
[[ "$MAX_ROW_DROP_PCT" =~ ^(0|[1-9][0-9]?|100)$ ]] \
  || _die "--max-row-drop-pct 는 0 이상 100 이하의 정수다(100 은 행 축을 끄는 값이다 — runbook §8): ${MAX_ROW_DROP_PCT}" 3
[ -r "$ENVF" ] || _die "운영 env 파일을 읽지 못했다: $ENVF" 3
[ -d "$STATE" ] || _die "상태 디렉터리가 없거나 디렉터리가 아니다: $STATE" 3
for _t in jq sha256sum df find; do
  command -v "$_t" >/dev/null 2>&1 || _die "${_t} 가 필요하다" 3
done
unset _t

# ── 보관 디렉터리 — **가장 센 표면**이다(쓸 자리이자 정리가 지울 자리) ─────────
# **만들지 않는다.** 경로를 잘못 대면 보관 회계가 0 에서 다시 서고 운영자는 그것을 알 길이 없다 —
# 자리를 세우는 것은 반입의 첫 백업이거나 운영자의 한 번이다(실행 상태 root 와 같은 규율).
case "$BACKUP_DIR" in
  /*) ;;
  *) _die "--backup-dir 는 절대 경로다(상대 경로는 부른 자리에 따라 다른 자리를 가리킨다): ${BACKUP_DIR}" 3 ;;
esac
# **심링크를 받지 않는다.** 이 자리는 「지울 것」을 열거하는 원천이고, 링크 하나로 그 원천이 남의
# 디렉터리가 된다. `stat` 은 기본이 `lstat` 이라 mode 술어로는 이것을 가를 수 없다(M15/15U 실측).
[ ! -L "$BACKUP_DIR" ] \
  || _die "--backup-dir 가 심링크다(${BACKUP_DIR} → $(readlink "$BACKUP_DIR" 2>/dev/null || echo '?')) — 이 자리는 정리가 지울 것을 열거하는 원천이다. 실제 디렉터리를 준다" 3
[ -d "$BACKUP_DIR" ] \
  || _die "보관 디렉터리가 없거나 디렉터리가 아니다: ${BACKUP_DIR} — 만들지 않는다(경로를 잘못 대면 보관 회계가 0 에서 다시 선다). runbook §8 이 그 자리를 정한다" 3
BACKUP_REAL="$(readlink -f "$BACKUP_DIR" 2>/dev/null || true)"
[ -n "$BACKUP_REAL" ] || _die "보관 디렉터리의 절대 경로를 구하지 못했다: ${BACKUP_DIR}" 3
[ "$BACKUP_REAL" != / ] || _die "보관 디렉터리의 실경로가 / 다 — 받지 않는다" 3
bk_owner="$(stat -c '%u' "$BACKUP_REAL" 2>/dev/null || true)"
bk_mode="$(stat -c '%a' "$BACKUP_REAL" 2>/dev/null || true)"
[ "$bk_owner" = "$(id -u)" ] \
  || _die "보관 디렉터리의 소유자가 내가 아니다(${BACKUP_DIR} uid=${bk_owner:-?} ≠ $(id -u)) — 남의 자리에 백업을 쓰지 않고 남의 자리에서 지우지 않는다. runbook §8" 3
# 마지막 세 자리가 ugo 다. `022` = group/other 쓰기. 그 비트가 열려 있으면 다른 host 계정이 벌을
# **바꿔칠 수 있고**(지운 뒤 심링크를 둔다) 그 순간 정리의 열거가 남의 자리를 가리킨다.
{ [ -n "$bk_mode" ] && [ "$(( 8#${bk_mode: -3} & 8#022 ))" -eq 0 ]; } \
  || _die "보관 디렉터리의 권한을 읽지 못했거나 group/other 쓰기가 열려 있다(${BACKUP_DIR} mode=${bk_mode:-?}) — 그 자리에 쓸 수 있으면 벌을 바꿔칠 수 있다. 'chmod 755' 뒤에 다시(runbook §8)" 3
# **`index` 가 없으면 아무것도 하지 않는다.** 그 파일이 반입 백업(되돌림의 원천)과 정기 벌을 가르는
# 유일한 축이다 — 없으면 정리의 눈이 없고, `index` 없는 보관 디렉터리는 거의 확실히 **틀린 경로**다
# (그런 자리에 수백 MB 를 쓰는 것 자체가 해다). 첫 반입이 그 파일을 만든다(`prod-deploy.sh`).
BK_INDEX="${BACKUP_REAL}/index"
[ -f "$BK_INDEX" ] && [ -r "$BK_INDEX" ] \
  || _die "보관 디렉터리에 읽히는 index 파일이 없다: ${BK_INDEX} — 그 파일이 반입 백업과 정기 벌을 가르는 축이다(없으면 정리가 되돌림의 원천을 가릴 수 없다). 경로가 맞는지 먼저 본다" 3

# ── 잠금 둘 — 기존 다섯 래퍼와 **같은 순서** ───────────────────────────────────
# 경합은 `4`, 전제 실패는 `3`. 가르는 값은 문면이 아니라 `_PROD_LOCK_BUSY` 다.
_deferred_or_precondition() { [ -n "${_PROD_LOCK_BUSY:-}" ] && echo 4 || echo 3; }
_prod_compose_version_ok || _die "$_PROD_COMPOSE_VER_ERR" 3
PROJ_FOR_LOCK="${PROJECT:-$BIDVECTOR_PROD_PROJECT}"
_prod_project_lock "$PROJ_FOR_LOCK" || _die "$_PROD_LOCK_ERR" "$(_deferred_or_precondition)"
_prod_lock "$STATE/.lock" "이 상태 디렉터리" || _die "$_PROD_LOCK_ERR" "$(_deferred_or_precondition)"

# ── 반입 기록과 트리 ───────────────────────────────────────────────────────────
rel="$(cat "$STATE/current" 2>/dev/null || true)"
[ -n "$rel" ] || _die "반입 기록이 없다($STATE/current) — 반입 전에는 백업할 스택이 없다" 3
_prod_valid_tag "$rel" \
  || _die "반입 기록이 release 태그 모양이 아니다($STATE/current) — 손상됐다. 반입 기록을 먼저 본다" 3
pending="$(cat "$STATE/pending" 2>/dev/null || true)"
if [ -n "$pending" ] && [ "$pending" != "$rel" ]; then
  _die "끝나지 않은 반입이 있다(pending=${pending} · current=${rel}) — 무엇이 떠 있는지 모르는 상태다. 그 반입은 **직전에 자기 백업을 떴다**. 먼저 되돌리거나 반입을 마친다(runbook 「되돌림 — 반입이 실패했을 때」)" 3
fi
MAN="$STATE/releases/${rel}.manifest"
[ -r "$MAN" ] || _die "release manifest 가 없다: ${rel}(${MAN}) — 반입 트리 등식을 세울 수 없다" 3
_prod_git_sha_match "$MAN" || _die "${_PROD_GIT_SHA_ERR} — 백업하지 않는다(이 트리의 compose 가 postgres 컨테이너를 찾는 원천이다)" 3

COMPOSE=("${BIDVECTOR_PROD_COMPOSE[@]}" --env-file "$ENVF")
[ -z "$PROJECT" ] || COMPOSE+=(-p "$PROJECT")
export BIDVECTOR_RELEASE_TAG="$rel"
cfg="$("${COMPOSE[@]}" config --format json 2>/dev/null)" || _die "운영 compose 를 해석하지 못했다" 3
PROJ="$(printf '%s' "$cfg" | jq -r .name)"
{ [ -n "$PROJ" ] && [ "$PROJ" != null ]; } || _die "해석된 compose 프로젝트 이름을 읽지 못했다" 3
[ "$PROJ" = "$PROJ_FOR_LOCK" ] \
  || _die "해석된 프로젝트 이름이 잠금을 잡은 이름과 다르다: ${PROJ} ≠ ${PROJ_FOR_LOCK} — 내가 뜨는 컨테이너가 내가 잠근 프로젝트의 것이라는 진술이 서지 않는다" 3

# ── 보관 정리 — 「지울 대상」 술어. **이 파일에서 가장 위험한 코드다** ─────────
# **열거가 아니라 구성이다**: 「지우면 안 되는 것」의 목록은 새 이름 하나로 다시 열린다. 그래서 지워도
# 되는 것의 **모양을 하나로** 정하고 그 모양이 아닌 전부를 거절한다. 여섯 조건이 동시에 참이어야 한다.
_PRUNE_ERR=""
# <대상 basename> <새 벌 절대 경로(없으면 빈 값)> → 0 지워도 된다 · 1 거절(`_PRUNE_ERR`)
_bk_prunable() {
  local base="$1" fresh="$2" target real p ip
  _PRUNE_ERR=""
  # ⓪ 빈 변수·`/`·상위 경로에서 멈추는 겹. 아래 문자 등식이 이미 구조적으로 막지만, **지우는 줄 앞에서
  #    다시 부르는 함수**이므로 그 세 입력을 값으로도 본다.
  [ -n "$BACKUP_REAL" ] || { _PRUNE_ERR="보관 디렉터리 실경로가 빈 값이다"; return 1; }
  case "$BACKUP_REAL" in /?*) ;; *) _PRUNE_ERR="보관 디렉터리 실경로가 절대 경로가 아니다: ${BACKUP_REAL}"; return 1 ;; esac
  [ "$BACKUP_REAL" != / ] || { _PRUNE_ERR="보관 디렉터리 실경로가 / 다"; return 1; }
  [ -n "$base" ] || { _PRUNE_ERR="대상 이름이 빈 값이다"; return 1; }
  # ① **직계 자식의 이름**이다 — 경로 구분자도, `.`·`..` 도 아니다.
  case "$base" in
    */* | . | ..) _PRUNE_ERR="대상 이름이 직계 자식의 이름이 아니다: ${base}"; return 1 ;;
  esac
  # ② **정기 꼴**이다(앵커 둘). 반입 백업은 이 꼴을 가질 수 없고 staging 자리도 아니다.
  [[ "$base" =~ $BK_SCHEDULED_RE ]] \
    || { _PRUNE_ERR="대상이 정기 백업의 이름 꼴이 아니다: ${base}"; return 1; }
  target="${BACKUP_REAL}/${base}"
  case "$target" in
    "${BACKUP_REAL}/"?*) ;;
    *) _PRUNE_ERR="대상이 보관 디렉터리의 아래가 아니다: ${target}"; return 1 ;;
  esac
  # ③ **디렉터리이고 심링크가 아니다.** 링크면 가리키는 자리가 보관 밖일 수 있다.
  [ ! -L "$target" ] \
    || { _PRUNE_ERR="대상이 심링크다(${base} → $(readlink "$target" 2>/dev/null || echo '?')) — 링크는 보관 밖을 가리킬 수 있다"; return 1; }
  [ -d "$target" ] || { _PRUNE_ERR="대상이 디렉터리가 아니다: ${base}"; return 1; }
  real="$(readlink -f "$target" 2>/dev/null || true)"
  [ "$real" = "$target" ] \
    || { _PRUNE_ERR="대상의 실경로가 보관 디렉터리의 직계 자식이 아니다: ${base} → ${real:-?}"; return 1; }
  # ④ **이 run 이 방금 만든 벌이 아니다.** 시계가 뒤로 감겨 이름이 과거여도 경로 등식으로 빠진다.
  if [ -n "$fresh" ] && [ "$target" = "$fresh" ]; then
    _PRUNE_ERR="대상이 이 run 이 방금 만든 벌이다: ${base}"; return 1
  fi
  # ⑤ **`index` 에 등재돼 있지 않다.** 등재된 것은 반입 백업이고 되돌림의 원천이다. 세 꼴로 본다 —
  #    `index` 가 적은 글자 그대로 · 원문 보관 경로 아래 · 그 경로의 실경로.
  while IFS= read -r p; do
    [ -n "$p" ] || continue
    ip="$(readlink -f "$p" 2>/dev/null || printf '%s' "$p")"
    if [ "$p" = "$target" ] || [ "$p" = "${BACKUP_DIR%/}/${base}" ] || [ "$ip" = "$target" ]; then
      _PRUNE_ERR="대상이 index 에 등재돼 있다(반입 백업 — 되돌림의 원천이다): ${base}"
      return 1
    fi
  done <<EOF
${BK_INDEXED_PATHS:-}
EOF
  return 0
}

# ⑥ 「최근 `--keep` 개 밖」은 열거 쪽에서 센다. 이름이 시각이라 **사전식 = 시간순**이다.
# <새 벌 절대 경로(없으면 빈 값)> → 지운 수를 `BK_PRUNED` 에 둔다. 거절은 `exit 11`.
BK_PRUNED=0
_bk_prune() {
  local fresh="$1" base target n=0 keepn=0 cand=()
  # **`index` 가 깨졌으면 돌지 않는다.** 경로 칸이 없는 줄은 「어느 벌인지 모르는 등재」이고, 그 상태의
  # ⑤ 는 눈이 없다(빈 경로는 어느 후보와도 일치하지 않으므로 **보수 쪽이 아니다**).
  local idx_bad
  idx_bad="$(awk 'NF > 0 && NF < 2 { n++ } END { print n + 0 }' "$BK_INDEX" || true)"
  [ "$idx_bad" = 0 ] \
    || _die "index 에 경로 칸이 없는 줄이 ${idx_bad} 개다(${BK_INDEX}) — 그 줄이 가리키는 벌을 알 수 없으므로 **아무것도 지우지 않는다**. 그 줄을 고친 뒤 다시" 11
  BK_INDEXED_PATHS="$(awk 'NF >= 2 { $1 = ""; sub(/^ /, ""); print }' "$BK_INDEX" || true)"
  # 후보 열거 — **직계 자식만**. 정기 꼴이 아닌 이름(반입 백업 · staging 자리 · 운영자의 손 디렉터리)은
  # 여기서 빠지므로 지우지도, 멈추지도 않는다.
  while IFS= read -r base; do
    [ -n "$base" ] || continue
    [[ "$base" =~ $BK_SCHEDULED_RE ]] || continue
    [ -z "$fresh" ] || [ "${BACKUP_REAL}/${base}" != "$fresh" ] || continue
    cand+=("$base")
  done < <(find "$BACKUP_REAL" -mindepth 1 -maxdepth 1 -printf '%f\n' 2>/dev/null | LC_ALL=C sort || true)
  # 남길 수는 `--keep` 이고, 새 벌이 있으면 그것이 한 자리를 쓴다.
  keepn="$KEEP"
  [ -z "$fresh" ] || keepn=$(( KEEP - 1 ))
  [ "$keepn" -ge 0 ] || keepn=0
  n="${#cand[@]}"
  if [ "$n" -le "$keepn" ]; then
    BK_PRUNED=0
    return 0
  fi
  # 지울 것 = 앞쪽(오래된 쪽) `n - keepn` 개.
  local doomed=("${cand[@]:0:$(( n - keepn ))}")
  # **패스 ①** — 전부 검사한다. 하나라도 어긋나면 **아무것도 지우지 않고** 멈춘다.
  for base in "${doomed[@]}"; do
    _bk_prunable "$base" "$fresh" \
      || _die "보관 정리를 거절했다 — ${_PRUNE_ERR}. **아무것도 지우지 않았다**(후보 ${#doomed[@]} 개 가운데 하나라도 어긋나면 멈춘다). 그 자리를 확인한 뒤 다시" 11
  done
  # **패스 ②** — 지운다. 술어를 `rm` **바로 앞에서 다시** 부른다(TOCTOU 창을 좁히고, 검사를 한 패스로
  # 줄이는 변이가 이 둘째 자리에서 선다).
  for base in "${doomed[@]}"; do
    _bk_prunable "$base" "$fresh" \
      || _die "보관 정리를 멈췄다 — 검사 뒤에 대상이 바뀌었다: ${_PRUNE_ERR}. 지운 것 ${BK_PRUNED} 개" 11
    target="${BACKUP_REAL}/${base}"
    rm -rf -- "$target"
    BK_PRUNED=$(( BK_PRUNED + 1 ))
  done
  return 0
}

# ── `--prune-only` — 백업을 뜨지 않고 정리만 ────────────────────────────────────
# 운영 필요다(`--keep` 를 줄인 뒤 즉시 반영). 허락하는 **유일한** 새 거동이 「백업 없이 지우기」이고,
# 그 범위는 위 여섯 조건 밖으로 나가지 않는다 — 잘못 댄 보관 디렉터리에서 최악은 **아무것도 지우지
# 않는다**다. 새 벌이 없으므로 최근 `--keep` 개를 그대로 남긴다.
if [ -n "$PRUNE_ONLY" ]; then
  _bk_prune ""
  echo "prod-backup: 보관 정리만 돌았다(--prune-only) — 지운 정기 벌 ${BK_PRUNED} 개 · 남은 정기 벌 $(find "$BACKUP_REAL" -mindepth 1 -maxdepth 1 -printf '%f\n' 2>/dev/null | LC_ALL=C grep -cE '[0-9]{8}T[0-9]{6}-scheduled$' || true) 개 · 보관 ${BACKUP_DIR}"
  exit 0
fi

# ── 대상 컨테이너 ─────────────────────────────────────────────────────────────
# `ps -q`(도는 것만)로 묻는다 — 멈춘 postgres 는 덤프를 뜰 수 없으므로 여기서 사유를 말하는 쪽이
# `db-backup.sh` 의 「동작 중이 아니다」보다 먼저 선다. **파이프를 물리지 않는다**: `docker … | head` 는
# SIGPIPE 로 docker 를 죽일 수 있고 `pipefail` 아래에서 그 141 이 다른 사유로 읽힌다.
pgc_raw="$("${COMPOSE[@]}" ps -q postgres 2>/dev/null || true)"
PGC="$(printf '%s\n' "$pgc_raw" | sed -n '1p')"
[ -n "$PGC" ] \
  || _die "운영 postgres 컨테이너를 찾지 못했다(프로젝트 ${PROJ} — 멈춰 있거나 없다) — 백업하지 않는다. 'docker compose -p ${PROJ} ps -a postgres' 로 본다" 3

# ── 여유 공간 하한 — **뜨기 전에** 선다 ────────────────────────────────────────
# 디스크를 채워 운영 DB 를 멈추는 백업은 백업이 아니다. `df -P` 는 한 줄로 내므로 긴 장치 이름에서도
# 칸이 밀리지 않는다.
avail_mb="$(df -Pm -- "$BACKUP_REAL" 2>/dev/null | awk 'NR == 2 { print $4 }' || true)"
[[ "$avail_mb" =~ ^[0-9]+$ ]] \
  || _die "보관 디렉터리의 여유 공간을 읽지 못했다(${BACKUP_DIR}) — 판정 불가" 3
[ "$avail_mb" -ge "$MIN_FREE_MB" ] \
  || _die "여유 공간이 하한에 못 미친다(${avail_mb} MB < ${MIN_FREE_MB} MB · ${BACKUP_DIR}) — 뜨지 않는다. 디스크를 채워 운영 DB 를 멈추는 백업은 백업이 아니다(runbook §8)" 3

# ── 뜬다 — staging 이름으로 ────────────────────────────────────────────────────
STAMP="$(TZ=Asia/Seoul date '+%Y%m%dT%H%M%S')" || _die "시각(KST)을 읽지 못했다" 3
STAGE="${BACKUP_REAL}/${BK_STAGING_PREFIX}${STAMP}${BK_STAGING_SUFFIX}"
FINAL="${BACKUP_REAL}/${STAMP}-scheduled"
[ ! -e "$STAGE" ] \
  || _die "staging 자리가 이미 있다: ${STAGE} — 앞 run 이 실패로 남긴 자리이거나 시계가 뒤로 감겼다. 무엇인지 확인한 뒤 치우고 다시(runbook §8)" 3
[ ! -e "$FINAL" ] \
  || _die "그 시각의 정기 벌이 이미 있다: ${FINAL} — 시계가 뒤로 감겼거나 같은 초에 두 번 돌았다" 3

# **번역은 한 자리에서 한다.** `db-backup.sh` 의 코드 집합과 이 `case` 가 이름으로 받는 집합이 같은지,
# 그리고 번역해 내는 값이 그 집합과 겹치지 않는지를 `tools/prod-guards-check.sh` 가 등식으로 잰다 —
# `db-backup.sh` 에 코드를 더하면 여기와 runbook §8 의 표를 함께 고치게 된다.
_bk_translate() { # <db-backup.sh 의 종료 코드>
  case "$1" in
    1) _die "db-backup 이 측정·덤프에 실패했다(그 스크립트의 1) — 위 사유를 본다. staging 자리 ${STAGE} 가 남았고 보관 정리는 돌지 않았다" 5 ;;
    2) _die "db-backup 이 도구 부재로 섰다(그 스크립트의 2) — docker·jq·sha256sum 을 본다" 6 ;;
    3) _die "db-backup 이 대상 오류로 섰다(그 스크립트의 3) — 컨테이너가 동작 중이 아니거나 출력 자리가 비어 있지 않다" 7 ;;
    *) _die "db-backup 이 예상 밖의 종료 코드 $1 을 냈다 — 그 스크립트의 셋(1·2·3) 밖이다. 래퍼가 5·6·7 을 쓰므로 그대로 통과시키지 않는다" 8 ;;
  esac
}
rc=0
./tools/db-backup.sh "$PGC" "$STAGE" >/dev/null || rc=$?
[ "$rc" -eq 0 ] || _bk_translate "$rc"

# ── 뜬 것이 읽히는가 — 그 자리에서 본다(계약 D-4) ──────────────────────────────
# 끝까지 쓰이지 않은 덤프는 「백업이 있다」가 아니다. manifest 의 sha256 은 **덤프를 뜬 뒤에** 재므로
# **잘린 덤프에서도 맞는다** — 아카이브를 실제로 **읽어** 보는 것만이 그 축을 본다. 복원도, 운영 DB
# 쓰기도 아니다. 아카이브를 컨테이너 **안으로 복사하지 않고** stdin 으로 넘긴다(운영 컨테이너의 파일
# 시스템에 쓰지 않는다 — 쓰는 자리는 컨테이너의 `/dev/null` 뿐이다).
#
# **걸음이 둘인 사유는 실측이다**(2026-12-02 · 버릴 사본 컨테이너 · 운영 백업은 읽기만):
#   · `--list` 는 **TOC 만** 읽는다. 404,636,269 바이트 덤프를 100 바이트·100 KB 로 자르면 rc 1 인데
#     **1 MB·200 MB(절반)로 자르면 rc 0 에 TOC 302 줄**이다 — 데이터 구간의 절삭을 보지 못한다.
#     그래서 이 걸음이 하는 일은 **비공허 계수**(목록이 몇 줄 나왔는가)다.
#   · `-f /dev/null` 은 아카이브를 **끝까지 순차로** 읽는다. 같은 덤프에서 1 MB·200 MB·**한 바이트
#     모자란 404,636,268** 전부 rc 1 이고 온전한 덤프는 rc 0 이다(6 초). 절삭을 **어디서든** 잡는 것은
#     이 걸음이다.
# 목록·SQL **내용**은 어느 출력으로도 건너오지 않는다 — 줄 수만 센다.
TOC="$(mktemp)" || _die "읽기 점검의 임시 자리를 만들지 못했다" 3
trap 'rm -f "$TOC"' EXIT
rc=0
docker exec -i "$PGC" pg_restore --list < "${STAGE}/db.dump" > "$TOC" 2>/dev/null || rc=$?
[ "$rc" -eq 0 ] \
  || _die "뜬 덤프의 TOC 가 읽히지 않는다(pg_restore --list 종료 ${rc}) — 끝까지 쓰이지 않았거나 손상됐다. staging 자리 ${STAGE} 를 남겼고 **보관 정리는 돌지 않았다**(새 벌이 깨졌는데 옛 벌을 지우지 않는다)" 9
TOC_N="$(grep -c '' "$TOC" || true)"
[ "$TOC_N" -ge 1 ] \
  || _die "뜬 덤프의 TOC 가 한 줄도 나오지 않았다(종료 0 이었다) — 빈 아카이브다. staging 자리 ${STAGE} 를 남겼고 보관 정리는 돌지 않았다" 9
rm -f "$TOC"
trap - EXIT
rc=0
docker exec -i "$PGC" pg_restore -f /dev/null < "${STAGE}/db.dump" >/dev/null 2>&1 || rc=$?
[ "$rc" -eq 0 ] \
  || _die "뜬 덤프를 끝까지 읽지 못했다(pg_restore -f /dev/null 종료 ${rc}) — 데이터 구간이 잘렸거나 손상됐다(TOC 는 ${TOC_N} 줄로 읽혔다 — 그 걸음만으로는 데이터 절삭이 보이지 않는다). staging 자리 ${STAGE} 를 남겼고 **보관 정리는 돌지 않았다**" 9

# ── 성한 것을 확인했다 — 정기 이름으로 옮긴다 ──────────────────────────────────
# `mv -T` 와 부재 단언 둘 — 대상이 디렉터리로 있으면 맨 `mv` 는 그 **안으로** 옮긴다.
[ ! -e "$FINAL" ] || _die "옮길 자리가 그 사이에 생겼다: ${FINAL}" 3
mv -T "$STAGE" "$FINAL" || _die "성한 벌을 정기 이름으로 옮기지 못했다(${STAGE} → ${FINAL})" 3

# ── 직전 정기 벌과 견준다(계약 D-4) ────────────────────────────────────────────
# 표가 통째로 사라지는 사고를 조용히 넘기지 않는다. **표 수는 문턱이 없다**(줄면 무조건 운다 — 표를
# 지우는 release 가 있으면 운영자가 한 번 보고 다음 run 의 기준이 새 벌이 된다). **행 수는 문턱이
# 있다** — 세션·outbox 정리로 정상 감소가 있다.
new_tables="$(jq -r '(.measurements.tables // {}) | length' "${FINAL}/manifest.json" || true)"
new_rows="$(jq -r '[(.measurements.tables // {}) | .[].rows | tonumber] | add // 0' "${FINAL}/manifest.json" || true)"
{ [[ "$new_tables" =~ ^[0-9]+$ ]] && [[ "$new_rows" =~ ^[0-9]+$ ]]; } \
  || _die "방금 뜬 벌의 manifest 에서 표 수·행 수를 읽지 못했다(${FINAL}) — 판정 불가" 9
PREV_SCHED=""
while IFS= read -r base; do
  [ -n "$base" ] || continue
  [[ "$base" =~ $BK_SCHEDULED_RE ]] || continue
  [ "$base" != "${STAMP}-scheduled" ] || continue
  PREV_SCHED="$base"
done < <(find "$BACKUP_REAL" -mindepth 1 -maxdepth 1 -printf '%f\n' 2>/dev/null | LC_ALL=C sort || true)
cmp_line="직전 정기 벌이 없다 — 비교를 건너뛰었다(첫 run)"
if [ -n "$PREV_SCHED" ] && [ -r "${BACKUP_REAL}/${PREV_SCHED}/manifest.json" ]; then
  old_tables="$(jq -r '(.measurements.tables // {}) | length' "${BACKUP_REAL}/${PREV_SCHED}/manifest.json" || true)"
  old_rows="$(jq -r '[(.measurements.tables // {}) | .[].rows | tonumber] | add // 0' "${BACKUP_REAL}/${PREV_SCHED}/manifest.json" || true)"
  { [[ "$old_tables" =~ ^[0-9]+$ ]] && [[ "$old_rows" =~ ^[0-9]+$ ]]; } \
    || _die "직전 정기 벌(${PREV_SCHED})의 manifest 에서 표 수·행 수를 읽지 못했다 — 판정 불가(보관 정리는 돌지 않았다)" 10
  [ "$new_tables" -ge "$old_tables" ] \
    || _die "표 **수**가 직전 정기 벌보다 줄었다(${new_tables} < ${old_tables} · 직전 ${PREV_SCHED}) — 표가 통째로 사라졌을 수 있다. 그 벌(${FINAL})은 남겼고 보관 정리는 돌지 않았다. 마이그레이션이 표를 지웠다면 그 사실을 확인한다(다음 run 의 기준은 이 벌이므로 한 번만 운다)" 10
  # 정수 산술로 본다 — `new * 100 < old * (100 - pct)` 가 「pct % 넘게 줄었다」다.
  if [ "$old_rows" -gt 0 ] \
     && [ "$(( new_rows * 100 ))" -lt "$(( old_rows * (100 - MAX_ROW_DROP_PCT) ))" ]; then
    _die "행 수가 직전 정기 벌보다 문턱 넘게 줄었다(${new_rows} < ${old_rows} 의 $(( 100 - MAX_ROW_DROP_PCT ))% · 문턱 ${MAX_ROW_DROP_PCT}% · 직전 ${PREV_SCHED}) — 그 벌(${FINAL})은 남겼고 보관 정리는 돌지 않았다. 정상 감소라면 --max-row-drop-pct 를 본다(runbook §8)" 10
  fi
  cmp_line="직전 정기 벌 ${PREV_SCHED} 대비 표 ${old_tables}→${new_tables} · 행 ${old_rows}→${new_rows}(문턱 ${MAX_ROW_DROP_PCT}%)"
fi

# ── 성한 벌을 확인한 **뒤에만** 보관을 닫는다(계약 D-3) ────────────────────────
_bk_prune "$FINAL"

# 표지 줄만 낸다 — 산출물 전문도, manifest 전문도, 목록 내용도 찍지 않는다.
echo "prod-backup: ${STAMP}-scheduled · release ${rel} · 표 ${new_tables} · 행 ${new_rows} · ${cmp_line} · 읽기 점검 TOC ${TOC_N} 줄 + 전수 읽기 통과 · 보관 $(find "$BACKUP_REAL" -mindepth 1 -maxdepth 1 -printf '%f\n' 2>/dev/null | LC_ALL=C grep -cE '[0-9]{8}T[0-9]{6}-scheduled$' || true) 벌(지움 ${BK_PRUNED}) · 여유 ${avail_mb} MB"
