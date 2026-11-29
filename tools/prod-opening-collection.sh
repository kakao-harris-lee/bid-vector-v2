#!/usr/bin/env bash
# M16/16A — 운영 스택에서 **개찰결과 수집 일회 러너**를 한 번 돌린다(runbook §15).
#
#     ./tools/prod-opening-collection.sh --env-file <운영 env> --koneps-env-file <서비스 키 env> \
#         --state-dir <디렉터리> --run-state-root <host 절대 경로> \
#         --first-week <YYYY-Www> --maturity-lag <일> --sample-size <N> \
#         --categories <소문자,쉼표> --calls-per-day <N> --calls-total <N> [--project <이름>]
#
# 러너 자체(무엇을 수집하는가 · 표본 확정 · 이어 돌기 · 종료 코드)의 정본은 M6/6G 의 승인 명세이고,
# 운영 스택에서 그것을 거는 법은 `tools/prod-collection.sh` 와 **같은 모양**이다 — 같은 compose 파일 셋 ·
# 같은 env 파일 둘 · release 태그는 `<state>/current` 에서 · `--pull never` · 잠금 둘 · manifest 이미지
# ID · 반입 트리 == 그 release 의 커밋 · 설정 통로 · 일회 컨테이너 잔존·이름 충돌 · 신호 trap · 금지
# JVM 옵션 · 값 없는 플래그 = 3 · 실행 상태 두 층(`tools/prod-env.sh` 의 공유 술어).
# **반입이 막는 것을 이 러너만 통과시키는 길을 만들지 않는다.**
#
# **공고 목록 갈래와 다른 것은 셋이다.**
#
# ① **캠페인이 주 단위다.** 개찰 갈래는 한 실행 상태 디렉터리 = 한 표본틀 범위 = **한 확정 표본**이고
#    (첫 `collect` 가 표본을 못 박는다 — D-6G-39), 범위가 다른 설정은 러너의 대조에서 걸린다(D-6G-50).
#    그래서 「매일 어제치」처럼 창을 미는 운영이 서지 않는다. 이 래퍼는 **ISO 공고주 하나**를 골라 그
#    주의 월~일을 창으로 주고, 디렉터리도 그 주 하나다(D-16A-2). 창·seed·디렉터리 이름이 전부 **주 표기
#    하나에서 유도**되므로 운영자가 셋을 어긋나게 줄 자리가 없다.
#
# ② **주를 고르는 것이 이 래퍼의 일이다**(D-16A-3). 「성숙했고 아직 완결되지 않은 가장 이른 주」다.
#    성숙은 「그 주의 일요일 + 성숙 지연 L ≤ 오늘(KST)」이다 — 표본이 첫 실행에서 못 박히므로 너무
#    이르게 시작하면 **늦게 개찰되는 공고가 틀에서 빠지고 그 층이 과소표집된다**(16A 착수 실측: 느린
#    쪽은 공사가 아니라 **용역**이다 — 용역 p90 23일 · p95 29일 · 공사 p90 5일). 완결은 표식 파일이고,
#    러너가 `COMPLETE` 로 끝난 뒤에만 선다. 표식이 없으면 같은 주를 **이어 돈다**(끝난 축은 예산에서도
#    빼고 부르지도 않는다).
#
# ③ **쿼터로 멈추는 것이 매일의 정상 결말이다.** 포털 한도는 키 × operation × 일 1,000 건이고 개찰완료는
#    업무 공통 **단일 operation** 이라 다섯 축에서 먼저 닫힌다(6G 실측: 매일 1,004 호출 · 처리 공고 약
#    970 · 벽시계 72~88 분). 한 주를 다 받는 데 4~6 일이 든다. 그래서 `INCOMPLETE(2)` 는 경보가 아니다
#    (`SuccessExitStatus=2 4`) — 공고 목록 갈래와 **반대**다. 그 대신 **차단(401·403)은 가른다**(아래).
#
# 종료 코드 — 15U 의 번역을 그대로 쓰고 **여덟째를 더한다**.
#
#   0 `COMPLETE` — 표본 전체를 받았다. **이 run 이 완결 표식을 세운다**
#   1 `FAILED` — 러너 예외·기동 거부. 한 주의 **첫** run 이 슬롯 절단으로 내는 1 은 자기 치유다(§15.9)
#   2 `INCOMPLETE` — 예산·쿼터로 덜 받았다. **매일의 정상 결말**이다(다음 run 이 이어 돈다)
#   3 이 스크립트의 전제 실패
#   4 **미뤘다**(잠금 경합 — 설계된 정상)
#   5 러너 `ALREADY_RUNNING`(옛 3) — 래퍼를 거치지 않은 실행이 그 디렉터리를 쥐었다
#   6 러너 `UNLOCKABLE`(옛 4) — 자물쇠를 걸 수 없다. 경로·권한을 고친다
#   7 **모르는 코드** — 러너의 다섯 밖
#   8 **원천이 차단했다**(401·403) — 자격·등록이 바뀌어야 풀린다. **경보**
#   9 **총 상한을 소진했다**(`budgetLimit=TOTAL`) — 날이 바뀌어도 풀리지 않는 **영구 정지**. **경보**
#
# **`8`·`9` 가 있는 사유**: `openingExitCodeOf` 는 멈춤의 **사유를 보지 않는다** — 쿼터 소진(스스로 풀린다)과
# `AccessBlocked`(사람이 당장 봐야 한다)와 예산 소진이 모두 `2` 다. 경보는 종료 코드로만 갈라지므로
# (§9.5) 그 겹침은 차단을 **매일의 정상 결말에 숨긴다**. 가를 수 있는 자리는 러너의 멈춤 줄 하나이고,
# 그 어휘(`truncation=AccessBlocked`·`budgetLimit=TOTAL`)가 러너 소스에 있다는 것은
# `tools/prod-guards-check.sh` 가 등식으로 잰다 — 러너가 그 문면을 바꾸면 가드가 붉다. **그 줄을 읽는
# 앵커가 실제 출력 꼴에 맞는지도 가드가 잰다**(접두가 붙은 줄을 양성 대조에 넣는다 — vr r1 F1).
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"
# shellcheck source=tools/prod-env.sh
. "$REPO_ROOT/tools/prod-env.sh"

_die() { echo "prod-opening-collection: $1" >&2; exit "${2:-3}"; }

# 값 없는 플래그는 전제 실패(3)다 — 사유는 `tools/prod-collection.sh` 의 같은 자리에 있다.
_need() { [ "$#" -ge 2 ] || _die "$1 에 값이 없다 — 플래그 뒤에 값을 둔다" 3; }

# **컨테이너 안 실행 상태 경로는 고정이다** — 인자에서 오지 않는다(공고 갈래와 같은 사유·같은 값).
OPENING_RUN_STATE_IN_CONTAINER=/var/lib/bidvector-run-state
# 실행 상태 root 아래 **이 갈래의 자리**. 공고 목록 갈래는 `notice-list` 다(`tools/prod-collection.sh`).
# **root 를 공유해도 상한 회계는 섞이지 않는다**(16A 착수 실측): 예산은 `seededBudget` 이 **그 디렉터리의
# 시도 원장**에서만 seed 하므로 `notice-list/<달>` 과 `opening/<주>` 는 서로 다른 예산이다. 섞이는 것은
# 포털 쿼터(키 단위)이고 그것은 경로로 가를 수 없다. 그래서 갈래를 가르는 것은 **이 상수**이고 인자가
# 아니다 — 운영자가 고를 수 있는 자리를 두지 않는 것이 거부를 등식이 아니라 **구조**로 만든다.
OPENING_BRANCH_DIR=opening

# **6G 창과 겹치는 주를 받지 않는다**(D-16A-8 이 풀릴 때까지). 6G 는 공고일 2026-06-11 ~ 2026-10-01 을
# 이미 표본으로 걷었고 그 표본은 다른 실행 상태 디렉터리에 확정돼 있다. 같은 공고를 두 캠페인이 나눠
# 가진 모양은 승격의 걷기 선택(D-6G-68)을 먼저 설계해야 성립한다 — 그 설계가 `OPEN-16A-6G-WINDOW-TOPUP`
# 이다. 그동안 **그 창의 끝보다 이른 주는 거부**한다. 상수와 사유가 한 자리에 있다.
OPENING_FIRST_ALLOWED_MONDAY=2026-10-05

# **성숙 지연의 하한**(D-16A-3 ⓓ). 16A 착수 실측: L≤14 에서 최종 틀의 88.4% 만 못 박히고 느린 층(용역)은
# p90 이 23 일이다 — 그보다 작은 값은 「덜 성숙한 주를 굳힌다」가 측정으로 선다. 처방 값은 28 이다.
OPENING_MATURITY_LAG_MIN=14

ENVF="" KONEPSENVF="" STATE="" PROJECT="" RUN_STATE_ROOT=""
FIRST_WEEK="" MATURITY_LAG="" SAMPLE_SIZE="" CATEGORIES="" CALLS_PER_DAY="" CALLS_TOTAL=""
while [ "$#" -gt 0 ]; do
  case "$1" in
    --env-file) _need "$@"; ENVF="$2"; shift 2 ;;
    --koneps-env-file) _need "$@"; KONEPSENVF="$2"; shift 2 ;;
    --state-dir) _need "$@"; STATE="$2"; shift 2 ;;
    --project) _need "$@"; PROJECT="$2"; shift 2 ;;
    --run-state-root) _need "$@"; RUN_STATE_ROOT="$2"; shift 2 ;;
    --first-week) _need "$@"; FIRST_WEEK="$2"; shift 2 ;;
    --maturity-lag) _need "$@"; MATURITY_LAG="$2"; shift 2 ;;
    --sample-size) _need "$@"; SAMPLE_SIZE="$2"; shift 2 ;;
    --categories) _need "$@"; CATEGORIES="$2"; shift 2 ;;
    --calls-per-day) _need "$@"; CALLS_PER_DAY="$2"; shift 2 ;;
    --calls-total) _need "$@"; CALLS_TOTAL="$2"; shift 2 ;;
    *) _die "알 수 없는 인자: $1" 3 ;;
  esac
done
_usage="사용법: $0 --env-file <운영 env> --koneps-env-file <서비스 키 env> --state-dir <dir> --run-state-root <host 절대 경로> --first-week <YYYY-Www> --maturity-lag <일> --sample-size <N> --categories <소문자,쉼표> --calls-per-day <N> --calls-total <N> [--project <이름>]"
[ -n "$ENVF" ] && [ -n "$KONEPSENVF" ] && [ -n "$STATE" ] && [ -n "$RUN_STATE_ROOT" ] \
  && [ -n "$FIRST_WEEK" ] && [ -n "$MATURITY_LAG" ] && [ -n "$SAMPLE_SIZE" ] \
  && [ -n "$CATEGORIES" ] && [ -n "$CALLS_PER_DAY" ] && [ -n "$CALLS_TOTAL" ] || _die "$_usage" 3

# ── 인자의 모양 ────────────────────────────────────────────────────────────────
# **업종은 소문자와 쉼표뿐이다**(인자 주입 거절) — 표에 없는 업종 이름은 러너가 기동 실패로 말한다.
[[ "$CATEGORIES" =~ ^[a-z]+(,[a-z]+)*$ ]] \
  || _die "--categories 는 소문자 업종 이름을 쉼표로 이은 것이다(공백·대문자·빈 칸 없이): ${CATEGORIES}" 3
for _n in "$CALLS_PER_DAY" "$CALLS_TOTAL" "$SAMPLE_SIZE"; do
  [[ "$_n" =~ ^[1-9][0-9]{0,6}$ ]] \
    || _die "--calls-per-day·--calls-total·--sample-size 는 1 이상의 정수다(앞 0·공백·음수를 받지 않는다): ${_n}" 3
done
unset _n
# **하한은 상한이 아니다** — 큰 값은 받는다(표집기가 「크기 ≥ 틀」을 전수로 접는다, 16A 착수 실측:
# `proportionalAllocation` 의 `if (population <= total) return pools`). 처방은 틀 최댓값의 두 배다.
[[ "$MATURITY_LAG" =~ ^[0-9]{1,3}$ ]] \
  || _die "--maturity-lag 는 정수(일)다: ${MATURITY_LAG}" 3
[ "$MATURITY_LAG" -ge "$OPENING_MATURITY_LAG_MIN" ] \
  || _die "--maturity-lag 가 하한보다 작다(${MATURITY_LAG} < ${OPENING_MATURITY_LAG_MIN}) — 그보다 이르게 시작하면 늦게 개찰되는 공고가 표본틀에서 빠지고 그 층이 과소표집된다(16A 착수 실측: L≤14 에서 최종 틀의 88.4% · 용역 p90 23 일). 처방 값은 28 이다(runbook §15)" 3
[ -r "$ENVF" ] || _die "운영 env 파일을 읽지 못했다: $ENVF" 3

# ── 주 표기와 날짜 ────────────────────────────────────────────────────────────
# **ISO 주 표기에서 월·일을 유도한다.** `date` 는 ISO 주를 직접 읽지 못하므로 1월 4일이 **언제나 ISO
# 1주**라는 성질을 쓴다: 1주의 월요일 = 1월 4일 − (그 날의 ISO 요일 − 1)일, w 주의 월요일 = 거기 +
# (w−1)×7 일. 그 뒤 **왕복으로 검증한다**(`%G-W%V` 가 입력과 같은가) — 해마다 다른 주 수(52·53)를
# 열거하지 않고 닫는 길이다.
_week_shape_ok() { [[ "$1" =~ ^[0-9]{4}-W(0[1-9]|[1-4][0-9]|5[0-3])$ ]]; }

_week_monday() { # <YYYY-Www> → 월요일 YYYY-MM-DD (왕복 실패면 비어 있다)
  local week="$1" year="${1%%-W*}" num="${1##*-W}" jan4 w1 mon
  jan4="$(TZ=Asia/Seoul date -d "${year}-01-04" +%F 2>/dev/null)" || return 0
  [ -n "$jan4" ] || return 0
  w1="$(TZ=Asia/Seoul date -d "${jan4} -$(( $(TZ=Asia/Seoul date -d "$jan4" +%u) - 1 )) days" +%F 2>/dev/null)" || return 0
  mon="$(TZ=Asia/Seoul date -d "${w1} +$(( (10#${num} - 1) * 7 )) days" +%F 2>/dev/null)" || return 0
  [ "$(TZ=Asia/Seoul date -d "$mon" '+%G-W%V' 2>/dev/null)" = "$week" ] || return 0
  printf '%s' "$mon"
}

_week_next() { # <YYYY-Www> → 그 다음 주의 표기
  local mon
  mon="$(_week_monday "$1")"
  [ -n "$mon" ] || return 1
  TZ=Asia/Seoul date -d "${mon} +7 days" '+%G-W%V'
}

_week_shape_ok "$FIRST_WEEK" \
  || _die "--first-week 는 ISO 주 표기다(예: 2026-W41): ${FIRST_WEEK}" 3
FIRST_MONDAY="$(_week_monday "$FIRST_WEEK")"
[ -n "$FIRST_MONDAY" ] \
  || _die "--first-week 가 그 해에 없는 주다(${FIRST_WEEK}) — 해마다 주 수가 52 또는 53 이다" 3
[[ "$FIRST_MONDAY" > "$OPENING_FIRST_ALLOWED_MONDAY" || "$FIRST_MONDAY" = "$OPENING_FIRST_ALLOWED_MONDAY" ]] \
  || _die "--first-week 가 6G 창과 겹친다(${FIRST_WEEK} 월요일 ${FIRST_MONDAY} < ${OPENING_FIRST_ALLOWED_MONDAY}) — 6G 가 공고일 2026-06-11~2026-10-01 을 이미 표본으로 걷었고 그 표본은 다른 실행 상태 디렉터리에 확정돼 있다. 두 캠페인이 한 공고를 나눠 가진 모양은 승격의 걷기 선택을 먼저 설계해야 선다(OPEN-16A-6G-WINDOW-TOPUP)" 3

TODAY="$(TZ=Asia/Seoul date +%F)" || _die "오늘(KST)을 읽지 못했다" 3

# ── 실행 상태 자리 — 술어는 `tools/prod-env.sh` 가 한 벌로 갖는다 ──────────────
_PROD_RUN_STATE_LEAF_LABEL="주 디렉터리"
_PROD_RUN_STATE_RUNBOOK_SETUP="runbook §15.1"
_PROD_RUN_STATE_RUNBOOK_ARG="runbook §15 ①"
# 갈래 이름 배열과 이 거부는 `tools/prod-env.sh` 가 한 벌로 갖는다(사본 둘을 두지 않는다) — 원문과
# **실경로** 두 겹으로 본다(vr r1 F3: `…/opening/.` 과 심링크가 원문 basename 을 통과했다).
# **순서가 뜻을 갖는다**(cr r2 A-R2-5): 실경로를 푸는 것은 앞 줄 하나이고, 갈래 거부는 그것을 **받는다** —
# 두 번 풀면 그 사이에 심링크가 바뀌는 창이 생긴다.
_prod_run_state_root_ok "$RUN_STATE_ROOT" || _die "$_PROD_RUN_STATE_ERR" 3
_prod_run_state_root_not_branch "$RUN_STATE_ROOT" "$_PROD_RUN_STATE_ABS" || _die "$_PROD_RUN_STATE_ERR" 3

# ── 주 선택 — 성숙했고 아직 완결되지 않은 가장 이른 주 ─────────────────────────
# 완결 표식은 **주 디렉터리 밖**, 갈래 디렉터리 안이다. 그 자리의 mode 는 `2700`(group·other 쓰기 없음)
# 이라 표식은 **래퍼 소유자만** 쓸 수 있고 일회 컨테이너(gid 공유)는 쓸 수 없다 — 러너가 자기 완결을
# 선언하는 길이 없다는 뜻이고, 그래서 표식은 「래퍼가 러너의 `COMPLETE` 를 보았다」만 뜻한다.
OPENING_BRANCH_ABS="${_PROD_RUN_STATE_ABS}/${OPENING_BRANCH_DIR}"
_week_complete_marker() { printf '%s/%s.complete' "$OPENING_BRANCH_ABS" "$1"; }

# **순회에 상한을 둔다** — 표식이 잘못 쌓인 상태(운영자가 손으로 만든 미래 주의 표식)에서 이 루프가
# 끝나지 않는 길을 열지 않는다. 10 년이면 어느 운영 배치보다 길고, 닿는 것 자체가 전제 실패다.
OPENING_WEEK_SCAN_MAX=520
WEEK="$FIRST_WEEK"
SELECTED=""
_scanned=0
while [ "$_scanned" -lt "$OPENING_WEEK_SCAN_MAX" ]; do
  _scanned=$(( _scanned + 1 ))
  _mon="$(_week_monday "$WEEK")"
  [ -n "$_mon" ] || _die "주 표기에서 월요일을 구하지 못했다: ${WEEK}" 3
  _sun="$(TZ=Asia/Seoul date -d "${_mon} +6 days" +%F)" || _die "주의 일요일을 구하지 못했다: ${WEEK}" 3
  _ripe="$(TZ=Asia/Seoul date -d "${_sun} +${MATURITY_LAG} days" +%F)" || _die "성숙 기준일을 구하지 못했다: ${WEEK}" 3
  if [[ "$_ripe" > "$TODAY" ]]; then
    # **성숙한 주가 없다는 것은 exit 0 의 한 줄이다**(D-16A-7) — 실패가 아니다. 주는 시간 순이므로
    # 여기서 멈추면 뒤의 주는 전부 더 이르지 않다.
    echo "opening-collection: 성숙한 주가 없다 — 가장 이른 미완결 주 ${WEEK}(일요일 ${_sun})의 성숙 기준일은 ${_ripe} 이고 오늘은 ${TODAY} 다(L=${MATURITY_LAG}). 아무것도 부르지 않았다"
    exit 0
  fi
  if [ -e "$(_week_complete_marker "$WEEK")" ]; then
    WEEK="$(_week_next "$WEEK")" || _die "다음 주 표기를 구하지 못했다(${WEEK} 뒤)" 3
    continue
  fi
  SELECTED="$WEEK"
  FROM="$_mon"
  TO="$_sun"
  break
done
[ -n "$SELECTED" ] \
  || _die "주를 ${OPENING_WEEK_SCAN_MAX} 개 훑고도 고르지 못했다(시작 ${FIRST_WEEK}) — 완결 표식이 손으로 쌓였는지 본다(${OPENING_BRANCH_ABS})" 3
unset _mon _sun _ripe _scanned

# **seed 는 주 표기에서 유도한 고정 문자열이다** — 인자로 받지 않는다(결과를 보기 전에 정해지는 값이고,
# 주마다 달라야 한다). 같은 주를 다시 돌리면 같은 seed 이므로 표본이 흔들리지 않는다.
SAMPLING_SEED="opening-week-${SELECTED}"

# ── 서비스 키 env — 공고 갈래와 **같은 술어·같은 속성 목록** ───────────────────
BIDVECTOR_SECOND_ENV_REQUIRED_PROPS=(bidvector.koneps.service-key)
BIDVECTOR_SECOND_ENV_OPTIONAL_PROPS=()
_prod_stub_trap_install
_prod_second_env_ok "$KONEPSENVF" "서비스 키 env" "§15.1" || _die "$_PROD_SECOND_ENV_ERR" 3
KONEPS_ABS="$_PROD_SECOND_ENV_ABS"

_prod_jvm_env_log_free || _die "${_PROD_HTTPCLIENT_LOG_ERR}(runbook §15)" 3
_prod_httpclient_log_free_file "$KONEPS_ABS" || _die "${_PROD_HTTPCLIENT_LOG_ERR}" 3
_prod_compose_version_ok || _die "$_PROD_COMPOSE_VER_ERR" 3

# **경합은 `4`, 전제 실패는 `3`** — 가르는 값은 문면이 아니라 `_PROD_LOCK_BUSY` 다.
_deferred_or_precondition() { [ -n "${_PROD_LOCK_BUSY:-}" ] && echo 4 || echo 3; }
PROJ_FOR_LOCK="${PROJECT:-$BIDVECTOR_PROD_PROJECT}"
_prod_project_lock "$PROJ_FOR_LOCK" || _die "$_PROD_LOCK_ERR" "$(_deferred_or_precondition)"
_prod_lock "$STATE/.lock" "이 상태 디렉터리" || _die "$_PROD_LOCK_ERR" "$(_deferred_or_precondition)"

rel="$(cat "$STATE/current" 2>/dev/null || true)"
[ -n "$rel" ] || _die "반입 기록이 없다($STATE/current) — 반입 전에는 수집할 스택이 없다" 3
_prod_valid_tag "$rel" \
  || _die "반입 기록이 release 태그 모양이 아니다($STATE/current) — 손상됐다. 반입 기록을 먼저 본다" 3

pending="$(cat "$STATE/pending" 2>/dev/null || true)"
if [ -n "$pending" ] && [ "$pending" != "$rel" ]; then
  _die "끝나지 않은 반입이 있다(pending=${pending} · current=${rel}) — 먼저 되돌리거나 반입을 마친다(runbook 「되돌림 — 반입이 실패했을 때」)" 3
fi

MAN="$STATE/releases/${rel}.manifest"
[ -r "$MAN" ] || _die "release manifest 가 없다: ${rel}(${MAN}) — 반입 기록과 release 기록이 어긋났다" 3
_prod_images_match "$MAN" "$rel" || _die "${_PROD_IMAGE_ERR} — 수집하지 않는다" 3
_prod_git_sha_match "$MAN" || _die "${_PROD_GIT_SHA_ERR} — 수집하지 않는다" 3

COMPOSE=("${BIDVECTOR_PROD_COMPOSE[@]}" --env-file "$ENVF")
[ -z "$PROJECT" ] || COMPOSE+=(-p "$PROJECT")
export BIDVECTOR_RELEASE_TAG="$rel"

cfg="$("${COMPOSE[@]}" config --format json 2>/dev/null)" || _die "운영 compose 를 해석하지 못했다" 3
_prod_config_surface_ok "$cfg" || _die "${_PROD_SURFACE_ERR} — 수집하지 않는다" 3
PROJ="$(printf '%s' "$cfg" | jq -r .name)"
[ -n "$PROJ" ] && [ "$PROJ" != null ] || _die "해석된 compose 프로젝트 이름을 읽지 못했다" 3
[ "$PROJ" = "$PROJ_FOR_LOCK" ] \
  || _die "해석된 프로젝트 이름이 잠금을 잡은 이름과 다르다: ${PROJ} ≠ ${PROJ_FOR_LOCK} — 잠금과 잔존·일회 컨테이너 이름이 다른 자리를 본다" 3

_prod_oneoff_residue "$PROJ" || _die "${_PROD_ONEOFF_ERR}" 3

ONEOFF_NAME="${PROJ}-app-run-opening-collection"
clash="$(docker ps -aq --filter "name=^${ONEOFF_NAME}$" 2>/dev/null)" \
  || _die "일회 컨테이너 이름 충돌을 세지 못했다(docker ps 실패) — 판정 불가" 3
[ -z "$clash" ] \
  || _die "일회 컨테이너 이름 ${ONEOFF_NAME} 를 이미 다른 컨테이너가 쓰고 있다(이 프로젝트 밖일 수 있다) — 'docker ps -a --filter name=^${ONEOFF_NAME}\$' 로 보고 치운 뒤 다시" 3

# **마지막 전제 뒤에 만든다** — 거절되는 run 과 미룬 run 은 운영자의 root 아래에 자리를 남기지 않는다.
_prod_run_state_prepare "$OPENING_BRANCH_DIR" "$SELECTED" || _die "$_PROD_RUN_STATE_ERR" 3
RUN_STATE_DIR="$_PROD_RUN_STATE_DIR"

echo "opening-collection: release ${rel} · 프로젝트 ${PROJ} · 주 ${SELECTED}(공고일 ${FROM}~${TO}) · 업종 ${CATEGORIES} · 표본 ${SAMPLE_SIZE} · seed ${SAMPLING_SEED} · 상한 ${CALLS_PER_DAY}/일 ${CALLS_TOTAL}/누적 · 실행 상태 ${RUN_STATE_DIR}"

# **러너의 줄을 읽어야 차단을 가른다**(머리말의 `8`). 그 파일은 계수·날짜·열거값만 담는다(러너의 줄이
# 원문·식별자를 싣지 않는 것이 입력 타입의 성질이다) — 그래도 `0600` 으로 만들고 끝나면 지운다.
_opening_cleanup() { rm -f "${RUN_LOG:-}" 2>/dev/null || true; }
RUN_LOG="$(mktemp -t prod-opening-collection.XXXXXX)" \
  || _die "러너 출력을 받을 임시 파일을 만들지 못했다" 3
# **`EXIT` trap 으로 구조로 닫는다**(cr r1 A-L6). 앞 판은 열거된 `case` 가지에서만 치웠다 — 지금 경로는
# 전부 덮였지만 그 전칭이 **열거**였다: `mktemp` 와 `case` 사이에 `_die` 한 줄이 생기면 `0600` 파일이
# `/tmp` 에 남는다. 자리가 `mktemp` 바로 뒤라 **아래 `chmod` 가 실패하는 갈래까지** 덮는다.
trap _opening_cleanup EXIT
chmod 600 "$RUN_LOG" || _die "임시 파일의 권한을 좁히지 못했다: ${RUN_LOG}" 3
_opening_on_signal() {
  local sig="$1"
  trap - TERM INT HUP
  docker rm -f "$ONEOFF_NAME" >/dev/null 2>&1 || true
  _opening_cleanup
  echo "opening-collection: ${sig} 로 끝났다 — 이 run 의 일회 컨테이너 ${ONEOFF_NAME} 를 치웠다. 끊긴 라운드는 다음 run 이 원장에서 닫는다(InterruptedRoundCloser)" >&2
  kill -s "$sig" $$
}
trap '_opening_on_signal TERM' TERM
trap '_opening_on_signal INT' INT
trap '_opening_on_signal HUP' HUP

# `-v` — 실행 상태 디렉터리를 host 에서 붙이는 **유일한 자리**. 원천은 래퍼가 지은 주 디렉터리,
# 대상은 고정 경로다. `--env-from-file` — 서비스 키를 컨테이너까지 넘기는 유일한 통로다.
# `bidvector.koneps.base-url`·`opening.*` 는 **주지 않는다** — 출하 기본값이 정본이고 되돌림은 그
# 속성 하나다(두 자리가 생기면 되돌림이 어느 자리를 고쳐야 하는지가 갈린다).
#
# `-T` — **의사 TTY 를 주지 않는다**(cr r2 A-R2-2). 아래 `rc` 판독은 `$RUN_LOG` 의 멈춤 줄을 메시지
# 경계 앵커로 찾는데, Spring 의 기본 콘솔 패턴은 그 경계를 `%clr(:){faint}` 로 싣는다(실측:
# `spring-boot` jar 의 `logback/defaults.xml`). ANSI 가 켜지면 구분자 바이트가 이스케이프로 싸여
# `: ` 가 메시지 앞에 서지 않고 **판독이 한 줄도 맞추지 못한다** — `^` 앵커가 운영에서 조용했던 것과
# 같은 부류의 창이다. ANSI 판정 기본값은 `DETECT`(이 저장소에 끄는 설정이 없다)이고 TTY 가 그 입력이다.
# systemd 경로에는 TTY 가 없어 오늘도 맞지만, **손 실행 경로**는 운영자 터미널이라 붙는다. 그 입력을
# 아예 없애 「검사한 것 == 도는 것」을 두 경로에서 같게 만든다(`RUN_LOG` 의 `\r` 도 함께 사라진다).
set +e
"${COMPOSE[@]}" run --rm -T --no-deps --pull never --name "$ONEOFF_NAME" \
  -v "${RUN_STATE_DIR}:${OPENING_RUN_STATE_IN_CONTAINER}" \
  --env-from-file "$KONEPS_ABS" \
  -e SPRING_MAIN_WEB_APPLICATION_TYPE=none \
  app \
  --bidvector.opening-collection.mode=once \
  --bidvector.opening-collection.from="$FROM" \
  --bidvector.opening-collection.to="$TO" \
  --bidvector.opening-collection.categories="$CATEGORIES" \
  --bidvector.opening-collection.sampling-seed="$SAMPLING_SEED" \
  --bidvector.opening-collection.sample-size="$SAMPLE_SIZE" \
  --bidvector.opening-collection.calls-per-day="$CALLS_PER_DAY" \
  --bidvector.opening-collection.calls-total="$CALLS_TOTAL" \
  --bidvector.opening-collection.run-state-dir="$OPENING_RUN_STATE_IN_CONTAINER" 2>&1 | tee "$RUN_LOG"
rc="${PIPESTATUS[0]}"
set -e
trap - TERM INT HUP

# **가지는 한 줄씩이다** — `tools/prod-guards-check.sh` 의 종료 코드 등식이 `case` 본문의 **빈 줄이 아닌
# 줄 수**를 가지 수의 분모로 쓴다(여러 줄짜리 가지는 그 분모만 늘려 붉는다). 그래서 가지가 하는 일은
# 함수로 두고, 통과 갈래는 `exit "$rc"` 로 낸다 — 번역 값(5·6·7·8)과 러너 값(0~4)이 **문면에서도**
# 갈려 그 교집합 단언이 공허해지지 않는다.
_opening_mark_complete() {
  local marker
  marker="$(_week_complete_marker "$SELECTED")"
  # **표식은 `COMPLETE` 뒤에만 선다.** 이 함수가 그 전칭의 유일한 자리이고 부르는 자리는 `0)` 하나다.
  # `umask 077` 로 만들어 group·other 에 열지 않는다(갈래 디렉터리의 모드와 같은 축).
  ( umask 077 && : > "$marker" ) \
    || { _opening_cleanup; _die "완결 표식을 세우지 못했다: ${marker} — 다음 run 이 같은 주를 다시 돈다(표본은 못 박혀 있고 끝난 축은 건너뛰므로 틀 걷기 호출만 든다). 갈래 디렉터리의 소유·권한을 본다(runbook §15.1)" 3; }
  echo "opening-collection: 주 ${SELECTED} 를 다 받았다(COMPLETE) — 완결 표식을 세웠다(${marker}). 다음 run 은 다음 주로 간다"
  _opening_cleanup
}

# **멈춤 줄은 접두가 붙어서 온다**(vr r1 F1 — 내 결함이었다). 러너는 그 줄을
# `CollectionLog { logger.info(it) }` 로 내고 이 저장소에는 logback 설정도 `logging.pattern` 도 없어
# **Spring Boot 기본 콘솔 패턴**이 앞에 붙는다. 실측한 운영 줄의 꼴:
#
#     <ISO 시각>  INFO <pid> --- [<스레드>] <로거>  : opening-collection halted budgetLimit=…
#
# 그래서 앞 판의 줄 머리 앵커(`^opening-collection halted`)는 **운영에서 한 줄도 맞추지 못했고**, 차단된
# run 이 `2` 로 나가 `SuccessExitStatus=2 4` 안에서 **경보가 영원히 울리지 않았다** — D-16A-7 보강이
# 막으려던 바로 그 꼴이 그대로 남아 있었다.
#
# 앵커를 **메시지 경계**에 건다: 줄 머리이거나 접두의 `: ` 뒤다. 접두가 없는 꼴(패턴이 바뀌는 날)도
# 그대로 받는다. 맨 부분 문자열로 열지 않는 이유는 음성 대조를 살리기 위해서다 — 마침 줄에 같은 어휘가
# 섞여도 그 줄은 `halted` 를 담지 않으므로 맞지 않는다(가드가 그 꼴을 잰다).
_OPENING_MSG_ANCHOR='(^|: )'

# <멈춤 칸 정규식> → 그 사유로 멈춘 줄이 있는가. 멈춤 사유는 **예산이거나 원천의 거절**이고 한 run 에
# 한 줄이다(`OpeningCollectionHalt` 가 둘을 함께 싣지 못한다).
_opening_halted_with() {
  command grep -qE "${_OPENING_MSG_ANCHOR}opening-collection halted .*${1}" "$RUN_LOG"
}

# 어휘는 러너의 `TruncationCause` 열거값이고 `data object` 라 `toString()` 이 안정이다. 가드가 「그 어휘가
# 러너 소스에 있다」를 등식으로 잰다.
_opening_access_blocked() { _opening_halted_with 'truncation=AccessBlocked'; }

# **총 상한 소진은 영구 정지다**(vr r1 F7). `--calls-total` 은 그 디렉터리 생애의 누적이고 다음 run 의
# 예산은 **같은 원장에서 seed** 되므로, 한 번 닿으면 매 run 이 즉시 멈춰 `2` 로 끝난다 — 주가 끝나지도,
# 다음 주로 가지도 않고, `2` 는 정상 결말이라 **경보가 없다.** 사람이 runbook 의 증상 표를 읽어야 보였다.
# 어휘는 `BudgetLimit` 열거의 `TOTAL` 이고 하루 상한(`DAILY`)과 **갈린다** — 그쪽은 매일의 정상이다.
_opening_total_budget_exhausted() { _opening_halted_with 'budgetLimit=TOTAL'; }

_opening_exit_total_exhausted() {
  echo "opening-collection: 러너가 INCOMPLETE 로 끝났고 멈춤 사유가 **총 상한 소진**(budgetLimit=TOTAL)이다 — 하루 상한과 달리 날이 바뀌어도 풀리지 않는다. 이 주 디렉터리의 누적 호출이 --calls-total 에 닿았고 다음 run 의 예산은 **같은 원장에서 seed** 되므로 매 run 이 즉시 멈춘다(주가 끝나지도, 다음 주로 가지도 않는다). 그 주의 틀이 처방보다 크거나 상한이 작다 — runbook §15.9 가 처방을 든다. 래퍼가 **9** 로 낸다(그 값만 경보 대상이다)" >&2
  _opening_cleanup
  exit 9
}

_opening_exit_blocked() {
  echo "opening-collection: 러너가 INCOMPLETE 로 끝났고 멈춤 사유가 **차단**(401·403)이다 — 쿼터 소진과 달리 날이 바뀌어도 풀리지 않는다. 서비스 키의 등록·자격을 본다(runbook §15.9). 래퍼가 **8** 로 낸다(그 값만 경보 대상이다 — 러너의 2 는 매일의 정상 결말이라 SuccessExitStatus 안에 있다)" >&2
  _opening_cleanup
  exit 8
}

_opening_report_incomplete() {
  echo "opening-collection: 러너가 INCOMPLETE 로 끝났다 — 예산·쿼터로 그날 몫을 다 썼다. **매일의 정상 결말**이고 다음 run 이 같은 주를 이어 돈다(끝난 축은 다시 부르지 않는다)"
  _opening_cleanup
}

_opening_report_already_running() {
  echo "opening-collection: 러너가 ALREADY_RUNNING 으로 끝났다 — 다른 프로세스가 실행 상태 디렉터리(${RUN_STATE_DIR})를 쥐고 있다. 호출 0. **래퍼의 잠금 둘을 지난 뒤**라 그 프로세스는 이 래퍼를 거치지 않은 실행이다(손으로 띄운 러너·컨테이너·승격 러너) — 그것을 찾는다. 래퍼의 전제 실패(3)와 겹치지 않게 **5** 로 낸다" >&2
  _opening_cleanup
}

_opening_report_unlockable() {
  echo "opening-collection: 러너가 UNLOCKABLE 로 끝났다 — 자물쇠를 **걸 수 없다**. 호출 0. 기다려도 풀리지 않는다 — 주 디렉터리의 경로·권한을 고친다(runbook §15 ①). 래퍼의 미룸(4)과 겹치지 않게 **6** 으로 낸다" >&2
  _opening_cleanup
}

_opening_report_unknown() {
  echo "opening-collection: 러너가 예상 밖의 종료 코드 ${1} 를 냈다 — 래퍼가 5·6·8·9 를 쓰므로 그대로 통과시키지 않는다. docker run 자신의 실패(125·126·127) · **일회 컨테이너가** 신호로 죽어 돌아온 128+n(137·143 — TimeoutStartSec 에 걸린 run 이 그 꼴이다) · 러너에 새로 생긴 코드가 여기 온다. **7** 로 낸다(SuccessExitStatus 밖이라 경보가 운다 — runbook §15 의 표)" >&2
  _opening_cleanup
}

case "$rc" in
  0) _opening_mark_complete; exit "$rc" ;;
  1) _opening_cleanup; exit "$rc" ;;
  2) if _opening_access_blocked; then _opening_exit_blocked; fi; if _opening_total_budget_exhausted; then _opening_exit_total_exhausted; fi; _opening_report_incomplete; exit "$rc" ;;
  3) _opening_report_already_running; exit 5 ;;
  4) _opening_report_unlockable; exit 6 ;;
  *) _opening_report_unknown "$rc"; exit 7 ;;
esac
