#!/usr/bin/env bash
# M16/16A2 — 운영 스택에서 **낙찰 목록 수집 일회 러너**를 한 번 돌린다(runbook §16).
#
#     ./tools/prod-award-collection.sh --first-week <YYYY-Www> --categories <소문자,쉼표> \
#         --calls-per-day <N> --calls-total <N> --run-state-root <host 절대 경로> \
#         --env-file <운영 env> --koneps-env-file <서비스 키 env> --state-dir <디렉터리> \
#         [--project <이름>]
#
# 러너 자체(무엇을 걷는가 · 창 상한 60일 · 미완 슬롯 · 종료 코드 · 승격과의 관계)의 정본은
# `docs/runbook/m9-award-collection.md` 이고, 운영 스택에서 그것을 거는 법은 앞 두 수집 래퍼와 **같은
# 모양**이다 — 같은 compose 파일 셋 · 같은 env 파일 둘 · release 태그는 `<state>/current` 에서 ·
# `--pull never` · 잠금 둘 · manifest 이미지 ID · 반입 트리 == 그 release 의 커밋 · 설정 통로 · 일회
# 컨테이너 잔존·이름 충돌 · 신호 trap · 금지 JVM 옵션 · 값 없는 플래그 = 3 · 실행 상태 두 층.
# 그 술어는 **전부 `tools/prod-env.sh` 가 한 벌로 갖는다**(16A2 D-1 — 사본을 셋으로 늘리지 않는다).
# **반입이 막는 것을 이 러너만 통과시키는 길을 만들지 않는다.**
#
# **앞 두 갈래와 다른 것은 셋이다.**
#
# ① **성숙을 이 갈래가 세지 않는다 — 개찰 갈래의 완결 표식을 읽는다**(D-2). 낙찰자는 개찰 뒤에 나므로
#    「언제부터 받아도 되는가」에 이 갈래가 자기 수를 지어낼 자리를 두지 않는다. 받는 주는
#    **`<root>/opening/<주>.complete` 가 있고 `<root>/award-list/<주>.complete` 가 없는 가장 이른 주**다.
#    그 표식은 개찰 갈래가 「그 주 일요일 + 성숙 지연 L(하한 14 · 처방 28) ≤ 오늘」을 지난 뒤에만 세우고,
#    실제로는 한 주를 4~6 일에 걸쳐 받으므로 더 늦게 선다. 표식을 **세우지는 않는다** — 읽기만 한다.
#
#    **앞서 걸을 이유가 없다**는 것이 이 선택의 둘째 근거다: canonical 의 낙찰 칸을 채우는 것은 개찰
#    **승격** 러너이고(이 갈래는 원문만 적재한다) 그 승격의 범위는 개찰 갈래 디렉터리의 **확정 표본**이다.
#    그 갈래가 끝내지 않은 주의 낙찰 원문은 적재만 되고 canonical 로 올라가지 않는다.
#
#    **두 축의 뜻이 다르다.** 개찰 갈래의 주는 **공고일** 축이고(그 틀은 `inqryDiv=2` 로 걷는다) 이
#    갈래의 창은 **개찰일** 축이다(낙찰 목록의 `inqryDiv` 가 개찰일시다). 같은 주 라벨이 두 축에서 다른
#    공고 집합을 가리키므로, 표식에서 읽는 것은 「그 주가 성숙했고 개찰 갈래가 끝냈다」는 **시각**뿐이다.
#    덮임은 그래서 **수렴**한다: 공고일 주 W 의 공고는 개찰일 주 W..W+4 에 흩어지고 그 주들의 표식이
#    차례로 서면서 이 갈래가 따라 걷는다 — 한 공고의 낙찰 원문이 **여러 주에 걸쳐** 들어온다.
#
# ② **한 호출이 한 주만 받는다**(D-2). 개찰 갈래가 한 주를 4~6 일에 걸쳐 받으므로 새 표식은 닷새에
#    하나쯤 서고, 정상 상태에서 받을 주가 **0 또는 1** 이다. 그래서 순회·마감·하루 몫 넘기기를 두지
#    않는다 — 그 셋이 하는 일이 없는 자리에서 셋을 베끼면 중복만 늘어난다. **시간 상한은 하루 몫
#    자신이 든다**: 하루 상한 × 호출당 약 2 초가 이 run 의 상한이고, 처방 값 800 에서 27 분이다
#    (타이머 06:30 → 아침 사슬 07:10 의 40 분 안이다 — runbook §16.3 이 그 산술을 적는다).
#    설치 직후의 밀린 주는 하루 한 주씩 빠진다.
#
# ③ **쿼터가 이 갈래를 묶지 않는다.** 포털 한도는 키 × operation × 일 1,000 건이고 이 갈래의 두
#    operation(`getScsbidListSttus{Cnstwk,Servc}`)은 개찰·공고 갈래의 것과 **겹치지 않는다**. 한 주의
#    바닥 호출은 `7 × 업종 수`(업종 둘이면 14) + 쪽 수만큼 더이므로, 처방 상한은 쪽 수에 큰 여유를
#    둔 값이다. 그래서 `INCOMPLETE(2)` 는 **매일의 정상 결말이 아니다** — 그 값이 상주하면 §16.8 을 본다
#    (그래도 `SuccessExitStatus` 에 두는 이유는 그 절이 적는다: 이 갈래의 2 는 「같은 주를 다시 돌린다」다).
#
# 종료 코드 — 앞 두 래퍼의 번역을 **같은 값·같은 뜻**으로 쓴다.
#
#   0 `COMPLETE` — 그 주의 모든 슬롯이 원천이 말한 만큼 받았다. **이 run 이 완결 표식을 세운다**
#   1 `FAILED` — 러너 예외·기동 거부(설정 미설정 · 창 위반 · 미지 업종)
#   2 `INCOMPLETE` — 멈췄거나(예산·쿼터) 끝내지 못한 슬롯이 있다. 다음 run 이 **같은 주**를 다시 돈다
#   3 이 스크립트의 전제 실패
#   4 **미뤘다**(잠금 경합 — 설계된 정상)
#   5 러너 `ALREADY_RUNNING` — 래퍼를 거치지 않은 실행이 그 디렉터리를 쥐었다
#   6 러너 `UNLOCKABLE` — 자물쇠를 걸 수 없다. 경로·권한을 고친다
#   7 **모르는 코드** — 러너의 다섯 밖
#   8 **원천이 차단했다**(401·403) — 자격·등록이 바뀌어야 풀린다. **경보**
#   9 **총 상한을 소진했다**(`budgetLimit=TOTAL`) — 날이 바뀌어도 풀리지 않는 **영구 정지**. **경보**
#
# **`8`·`9` 가 있는 사유**: `awardExitCodeOf` 는 멈춤의 **사유를 보지 않는다**(`halted` 의 유무만 본다) —
# 쿼터 소진과 차단과 예산 소진이 모두 `2` 다. 경보는 종료 코드로만 갈라지므로 그 겹침은 차단을 숨긴다.
# 가를 수 있는 자리는 러너의 멈춤 줄 하나이고, **이 갈래의 어휘는 개찰 갈래와 다르다** —
# 멈춤 줄이 `truncationCodeOf` 의 **닫힌 어휘 토큰**(`truncation=ACCESS_BLOCKED`)을 적고 개찰 갈래는
# 타입 단순 이름(`truncation=AccessBlocked`)을 적는다. 그 어휘가 러너 소스에 있다는 것은
# `tools/prod-guards-check.sh` 가 등식으로 잰다 — 러너가 그 문면을 바꾸면 가드가 붉다.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"
# shellcheck source=tools/prod-env.sh
. "$REPO_ROOT/tools/prod-env.sh"

_die() { echo "prod-award-collection: $1" >&2; exit "${2:-3}"; }

# 값 없는 플래그는 전제 실패(3)다 — 사유는 `tools/prod-collection.sh` 의 같은 자리에 있다.
_need() { [ "$#" -ge 2 ] || _die "$1 에 값이 없다 — 플래그 뒤에 값을 둔다" 3; }

# **컨테이너 안 실행 상태 경로는 고정이다** — 인자에서 오지 않는다(앞 두 갈래와 같은 사유·같은 값).
AWARD_RUN_STATE_IN_CONTAINER=/var/lib/bidvector-run-state
# 실행 상태 root 아래 **이 갈래의 자리**. 공고 목록 갈래는 `notice-list/<달>`, 개찰결과 갈래는
# `opening/<주>` 다. **root 를 공유해도 상한 회계는 섞이지 않는다**: 예산은 `seededBudget` 이 **그
# 디렉터리의 시도 원장**에서만 seed 한다. 그래서 갈래를 가르는 것은 **이 상수**이고 인자가 아니다 —
# 운영자가 고를 수 있는 자리를 두지 않는 것이 거부를 등식이 아니라 **구조**로 만든다. 두 이름은
# `tools/prod-env.sh` 의 갈래 배열에 이미 등재돼 있다(그 배열이 단일 출처다).
AWARD_BRANCH_DIR=award-list
# **읽기만 하는 자리** — 개찰 갈래의 완결 표식이 여기 있다(머리말 ①). 이 래퍼는 그 아래에 아무것도
# 만들지 않고 아무것도 쓰지 않는다.
AWARD_OPENING_BRANCH_DIR=opening
# **개찰 갈래가 받지 않는 주는 영원히 표식이 서지 않는다.** 그 주를 시작 주로 주면 이 래퍼가 매일
# 「개찰 갈래가 아직 끝내지 않았다」로 exit 0 하며 **조용히 아무것도 받지 않는다**. 값은 개찰 갈래의
# 허용 하한과 같아야 하고(6G 창 겹침 거부가 그 값을 정했다) 그 등식을 가드가 두 파일에서 잰다.
AWARD_FIRST_ALLOWED_MONDAY=2026-10-05
# **훑기에 상한을 둔다** — 표식이 잘못 쌓인 상태(손으로 만든 미래 주의 표식)에서 이 훑기가 끝나지 않는
# 길을 열지 않는다. 10 년이면 어느 운영 배치보다 길고, 닿는 것 자체가 전제 실패다.
AWARD_WEEK_SCAN_MAX=520

FIRST_WEEK="" CATEGORIES="" CALLS_PER_DAY="" CALLS_TOTAL=""
RUN_STATE_ROOT="" ENVF="" KONEPSENVF="" STATE="" PROJECT=""
while [ "$#" -gt 0 ]; do
  case "$1" in
    --first-week) _need "$@"; FIRST_WEEK="$2"; shift 2 ;;
    --categories) _need "$@"; CATEGORIES="$2"; shift 2 ;;
    --calls-per-day) _need "$@"; CALLS_PER_DAY="$2"; shift 2 ;;
    --calls-total) _need "$@"; CALLS_TOTAL="$2"; shift 2 ;;
    --run-state-root) _need "$@"; RUN_STATE_ROOT="$2"; shift 2 ;;
    --env-file) _need "$@"; ENVF="$2"; shift 2 ;;
    --koneps-env-file) _need "$@"; KONEPSENVF="$2"; shift 2 ;;
    --state-dir) _need "$@"; STATE="$2"; shift 2 ;;
    --project) _need "$@"; PROJECT="$2"; shift 2 ;;
    *) _die "알 수 없는 인자: $1" 3 ;;
  esac
done
_usage="사용법: $0 --first-week <YYYY-Www> --categories <소문자,쉼표> --calls-per-day <N> --calls-total <N> --run-state-root <host 절대 경로> --env-file <운영 env> --koneps-env-file <서비스 키 env> --state-dir <dir> [--project <이름>]"
[ -n "$FIRST_WEEK" ] && [ -n "$CATEGORIES" ] && [ -n "$CALLS_PER_DAY" ] && [ -n "$CALLS_TOTAL" ] \
  && [ -n "$RUN_STATE_ROOT" ] && [ -n "$ENVF" ] && [ -n "$KONEPSENVF" ] && [ -n "$STATE" ] \
  || _die "$_usage" 3

# ── 인자의 모양 ────────────────────────────────────────────────────────────────
# **업종은 소문자와 쉼표뿐이다**(인자 주입 거절) — 표에 없는 업종 이름은 러너가 기동 실패로 말한다.
[[ "$CATEGORIES" =~ ^[a-z]+(,[a-z]+)*$ ]] \
  || _die "--categories 는 소문자 업종 이름을 쉼표로 이은 것이다(공백·대문자·빈 칸 없이): ${CATEGORIES}" 3
for _n in "$CALLS_PER_DAY" "$CALLS_TOTAL"; do
  [[ "$_n" =~ ^[1-9][0-9]{0,6}$ ]] \
    || _die "--calls-per-day·--calls-total 는 1 이상의 정수다(앞 0·공백·음수를 받지 않는다): ${_n}" 3
done
unset _n
[ -r "$ENVF" ] || _die "운영 env 파일을 읽지 못했다: $ENVF" 3

# ── 주 표기와 날짜 ────────────────────────────────────────────────────────────
# **ISO 주 표기에서 월·일을 유도한다.** `date` 는 ISO 주를 직접 읽지 못하므로 1월 4일이 **언제나 ISO
# 1주**라는 성질을 쓴다. 그 뒤 **왕복으로 검증한다**(`%G-W%V` 가 입력과 같은가) — 해마다 다른 주 수
# (52·53)를 열거하지 않고 닫는 길이다. 못 구하면 **빈 값**을 내고 rc 는 0 이다(호출자의 `set -e` 가
# 「없는 주」를 예외로 바꾸지 않게 한다 — 그 판정은 호출자가 문면으로 한다).
_week_monday() { # <YYYY-Www> → 그 주의 월요일 YYYY-MM-DD · 없는 주면 빈 값
  local label="$1" year num jan4 w1mon mon
  [[ "$label" =~ ^[0-9]{4}-W(0[1-9]|[1-4][0-9]|5[0-3])$ ]] || return 0
  year="${label%%-W*}"
  num="${label##*-W}"
  jan4="${year}-01-04"
  w1mon="$(TZ=Asia/Seoul date -d "${jan4} -$(( $(TZ=Asia/Seoul date -d "$jan4" +%u) - 1 )) days" +%F 2>/dev/null)" || return 0
  mon="$(TZ=Asia/Seoul date -d "${w1mon} +$(( (10#${num} - 1) * 7 )) days" +%F 2>/dev/null)" || return 0
  if [ "$(TZ=Asia/Seoul date -d "$mon" '+%G-W%V' 2>/dev/null)" = "$label" ]; then printf '%s' "$mon"; fi
  return 0
}

_week_after() { # <YYYY-Www> → 그 다음 주의 표기
  local mon
  mon="$(_week_monday "$1")"
  [ -n "$mon" ] || return 1
  TZ=Asia/Seoul date -d "${mon} +7 days" '+%G-W%V'
}

FIRST_MONDAY="$(_week_monday "$FIRST_WEEK")"
[ -n "$FIRST_MONDAY" ] \
  || _die "--first-week 는 그 해에 있는 ISO 주 표기다(예: 2026-W41): ${FIRST_WEEK} — 해마다 주 수가 52 또는 53 이다" 3
# **개찰 갈래가 받지 않는 주를 시작 주로 받지 않는다**(위 상수의 주석).
[[ "$FIRST_MONDAY" > "$AWARD_FIRST_ALLOWED_MONDAY" || "$FIRST_MONDAY" = "$AWARD_FIRST_ALLOWED_MONDAY" ]] \
  || _die "--first-week 가 개찰 갈래의 허용 하한보다 이르다(${FIRST_WEEK} 월요일 ${FIRST_MONDAY} < ${AWARD_FIRST_ALLOWED_MONDAY}) — 개찰 갈래가 그보다 이른 주를 받지 않으므로 그 주의 완결 표식은 **영원히 서지 않고** 이 래퍼는 매일 호출 0 으로 exit 0 한다(조용히 아무것도 받지 않는다). 개찰 갈래와 **같은 시작 주**를 준다(runbook §16.2)" 3

# ── 실행 상태 자리 — 술어는 `tools/prod-env.sh` 가 한 벌로 갖는다 ──────────────
_PROD_RUN_STATE_LEAF_LABEL="주 디렉터리"
_PROD_RUN_STATE_RUNBOOK_SETUP="runbook §16.1"
_PROD_RUN_STATE_RUNBOOK_ARG="runbook §16 ①"
# 원문과 **실경로** 두 겹으로 본다. **순서가 뜻을 갖는다**: 실경로를 푸는 것은 앞 줄 하나이고 갈래
# 거부는 그것을 **받는다** — 두 번 풀면 그 사이에 심링크가 바뀌는 창이 생긴다.
_prod_run_state_root_ok "$RUN_STATE_ROOT" || _die "$_PROD_RUN_STATE_ERR" 3
_prod_run_state_root_not_branch "$RUN_STATE_ROOT" "$_PROD_RUN_STATE_ABS" || _die "$_PROD_RUN_STATE_ERR" 3

# ── 서비스 키 env — 앞 두 갈래와 **같은 술어·같은 속성 목록** ──────────────────
BIDVECTOR_SECOND_ENV_REQUIRED_PROPS=(bidvector.koneps.service-key)
BIDVECTOR_SECOND_ENV_OPTIONAL_PROPS=()
_prod_stub_trap_install
_prod_second_env_ok "$KONEPSENVF" "서비스 키 env" "§16.1" || _die "$_PROD_SECOND_ENV_ERR" 3
KONEPS_ABS="$_PROD_SECOND_ENV_ABS"
_prod_jvm_env_log_free || _die "${_PROD_HTTPCLIENT_LOG_ERR}(runbook §16)" 3
_prod_httpclient_log_free_file "$KONEPS_ABS" || _die "$_PROD_HTTPCLIENT_LOG_ERR" 3
_prod_compose_version_ok || _die "$_PROD_COMPOSE_VER_ERR" 3

# **경합은 `4`, 전제 실패는 `3`** — 가르는 값은 문면이 아니라 `_PROD_LOCK_BUSY` 다.
_lock_rc() { [ -n "${_PROD_LOCK_BUSY:-}" ] && echo 4 || echo 3; }
PROJ_FOR_LOCK="${PROJECT:-$BIDVECTOR_PROD_PROJECT}"
_prod_project_lock "$PROJ_FOR_LOCK" || _die "$_PROD_LOCK_ERR" "$(_lock_rc)"
_prod_lock "$STATE/.lock" "이 상태 디렉터리" || _die "$_PROD_LOCK_ERR" "$(_lock_rc)"
# ── release 문맥 — 반입 기록 · manifest · 트리 · compose 표면 · 잔존 ──────────
# **이 블록은 PR #230 이 `tools/prod-env.sh` 로 뽑고 있는 자리다**(그 PR 이 머지되면 여기는
# `_prod_release_context` 한 줄이 된다 — base main 에는 그 함수가 없어 지금은 앞 두 래퍼와 같은 꼴로
# 적는다. 알려진 제한에 등재했다). 술어 자신(태그 꼴 · 이미지 ID · git_sha · 표면 · 잔존)은 전부
# 공유 자리에서 온다 — 여기 있는 것은 그 호출 순서뿐이다.
REL="$(cat "$STATE/current" 2>/dev/null || true)"
[ -n "$REL" ] || _die "반입 기록이 없다($STATE/current) — 반입 전에는 수집할 스택이 없다" 3
_prod_valid_tag "$REL" \
  || _die "반입 기록이 release 태그 모양이 아니다($STATE/current) — 손상됐다. 반입 기록을 먼저 본다" 3
_pending="$(cat "$STATE/pending" 2>/dev/null || true)"
if [ -n "$_pending" ] && [ "$_pending" != "$REL" ]; then
  _die "끝나지 않은 반입이 있다(pending=${_pending} · current=${REL}) — 먼저 되돌리거나 반입을 마친다(runbook 「되돌림 — 반입이 실패했을 때」)" 3
fi
unset _pending
_MAN="$STATE/releases/${REL}.manifest"
[ -r "$_MAN" ] || _die "release manifest 가 없다: ${REL}(${_MAN}) — 반입 기록과 release 기록이 어긋났다" 3
_prod_images_match "$_MAN" "$REL" || _die "${_PROD_IMAGE_ERR} — 수집하지 않는다" 3
_prod_git_sha_match "$_MAN" || _die "${_PROD_GIT_SHA_ERR} — 수집하지 않는다" 3
COMPOSE=("${BIDVECTOR_PROD_COMPOSE[@]}" --env-file "$ENVF")
[ -z "$PROJECT" ] || COMPOSE+=(-p "$PROJECT")
export BIDVECTOR_RELEASE_TAG="$REL"
_cfg="$("${COMPOSE[@]}" config --format json 2>/dev/null)" || _die "운영 compose 를 해석하지 못했다" 3
_prod_config_surface_ok "$_cfg" || _die "${_PROD_SURFACE_ERR} — 수집하지 않는다" 3
PROJ="$(printf '%s' "$_cfg" | jq -r .name)"
unset _cfg
[ -n "$PROJ" ] && [ "$PROJ" != null ] || _die "해석된 compose 프로젝트 이름을 읽지 못했다" 3
[ "$PROJ" = "$PROJ_FOR_LOCK" ] \
  || _die "해석된 프로젝트 이름이 잠금을 잡은 이름과 다르다: ${PROJ} ≠ ${PROJ_FOR_LOCK} — 잠금과 잔존·일회 컨테이너 이름이 다른 자리를 본다" 3
_prod_oneoff_residue "$PROJ" || _die "${_PROD_ONEOFF_ERR}" 3

ONEOFF_NAME="${PROJ}-app-run-award-collection"
# 이름이 전역에서 이미 쓰이면 `run` 이 「name already in use」로 죽고 그 종료 코드는 러너의 어느 값도
# 아니다(→ 7). 앞에서 센다.
_oneoff_clash="$(docker ps -aq --filter "name=^${ONEOFF_NAME}$" 2>/dev/null)" \
  || _die "일회 컨테이너 이름 충돌을 세지 못했다(docker ps 실패) — 판정 불가" 3
[ -z "$_oneoff_clash" ] \
  || _die "일회 컨테이너 이름 ${ONEOFF_NAME} 를 이미 다른 컨테이너가 쓰고 있다(이 프로젝트 밖일 수 있다) — 'docker ps -a --filter name=^${ONEOFF_NAME}\$' 로 보고 치운 뒤 다시" 3
unset _oneoff_clash

# ── 주 선택 — 개찰 갈래가 끝냈고 이 갈래가 아직 받지 않은 가장 이른 주 ────────
# 완결 표식은 **주 디렉터리 밖**, 갈래 디렉터리 안이다. 그 자리의 mode 는 `2700`(group·other 쓰기 없음)
# 이라 표식은 **래퍼 소유자만** 쓸 수 있고 일회 컨테이너(gid 공유)는 쓸 수 없다 — 러너가 자기 완결을
# 선언하는 길이 없다는 뜻이고, 그래서 표식은 「래퍼가 러너의 `COMPLETE` 를 보았다」만 뜻한다.
AWARD_BRANCH_ABS="${_PROD_RUN_STATE_ABS}/${AWARD_BRANCH_DIR}"
OPENING_BRANCH_ABS="${_PROD_RUN_STATE_ABS}/${AWARD_OPENING_BRANCH_DIR}"
_award_marker() { printf '%s/%s.complete' "$AWARD_BRANCH_ABS" "$1"; }
_opening_marker() { printf '%s/%s.complete' "$OPENING_BRANCH_ABS" "$1"; }

SELECTED="" FROM="" TO="" WAITING_ON=""

# 개찰 갈래는 **가장 이른 미완결 주**를 고르므로 그 표식 집합은 언제나 **앞가지**다. 그래서 「표식이
# 없는 첫 주」에서 멈추는 것이 이 갈래의 덮임도 앞가지로 유지한다(건너뛴 주가 뒤에 남지 않는다).
_select_week() { # 0 이면 `SELECTED`·`FROM`·`TO` · 1 이면 `WAITING_ON`
  local week="$FIRST_WEEK" scanned=0 mon
  while [ "$scanned" -lt "$AWARD_WEEK_SCAN_MAX" ]; do
    scanned=$(( scanned + 1 ))
    mon="$(_week_monday "$week")"
    [ -n "$mon" ] || _die "주 표기에서 월요일을 구하지 못했다: ${week}" 3
    if [ -e "$(_award_marker "$week")" ]; then
      week="$(_week_after "$week")" || _die "다음 주 표기를 구하지 못했다(${week} 뒤)" 3
      continue
    fi
    if [ ! -e "$(_opening_marker "$week")" ]; then
      WAITING_ON="$week"
      return 1
    fi
    SELECTED="$week"
    FROM="$mon"
    TO="$(TZ=Asia/Seoul date -d "${mon} +6 days" +%F)" || _die "주의 일요일을 구하지 못했다: ${week}" 3
    return 0
  done
  _die "주를 ${AWARD_WEEK_SCAN_MAX} 개 훑고도 고르지 못했다(시작 ${FIRST_WEEK}) — 완결 표식이 손으로 쌓였는지 본다(${AWARD_BRANCH_ABS})" 3
}

# **받을 주가 없는 것은 exit 0 의 한 줄이다** — 실패가 아니고 호출도 0 이다. 자리도 만들지 않는다
# (아래 `_prod_run_state_prepare` 가 선택 **뒤**에 있는 것이 그 전칭의 유일한 자리다).
if ! _select_week; then
  echo "award-collection: 받을 주가 없다 — 개찰 갈래가 아직 주 ${WAITING_ON} 를 끝내지 않았다(완결 표식 $(_opening_marker "$WAITING_ON") 가 없다). 그 갈래는 한 주를 4~6 일에 걸쳐 받는다. 아무것도 부르지 않았다"
  exit 0
fi

# ── 러너의 줄을 받을 자리 — 멈춤 줄을 읽어야 차단을 가른다 ────────────────────
# 그 파일은 계수·날짜·업종 이름·열거값만 담는다(러너의 줄이 공고 식별자도 상호도 싣지 않는 것이 입력
# 타입의 성질이다) — 그래도 `0600` 으로 만들고 끝나면 지운다. **`EXIT` trap 으로 구조로 닫는다**:
# 열거된 `case` 가지에서만 치우면 `mktemp` 와 그 가지 사이에 `_die` 한 줄이 생기는 날 `/tmp` 에 남는다.
RUN_LOG="$(mktemp -t prod-award-collection.XXXXXX)" \
  || _die "러너 출력을 받을 임시 파일을 만들지 못했다" 3
_award_cleanup() { rm -f "${RUN_LOG:-}" 2>/dev/null || true; }
trap _award_cleanup EXIT
chmod 600 "$RUN_LOG" || _die "임시 파일의 권한을 좁히지 못했다: ${RUN_LOG}" 3

# 신호로 끝나면 **이 run 의 일회 컨테이너 하나**를 치운다(접두·필터로 지우지 않는다 — 남의 컨테이너를
# 지우는 길이다). 아직 러너를 부르지 않았으면 치울 것이 없다.
STARTED_ONEOFF=""
_award_on_signal() {
  local sig="$1"
  trap - TERM INT HUP
  if [ -n "$STARTED_ONEOFF" ]; then
    docker rm -f "$STARTED_ONEOFF" >/dev/null 2>&1 || true
    echo "award-collection: ${sig} 로 끝났다 — 이 run 의 일회 컨테이너 ${STARTED_ONEOFF} 를 치웠다. 끊긴 라운드는 다음 run 이 원장에서 닫는다(InterruptedRoundCloser)" >&2
  else
    echo "award-collection: ${sig} 로 끝났다 — 아직 러너를 부르지 않았으므로 치울 일회 컨테이너가 없다" >&2
  fi
  _award_cleanup
  kill -s "$sig" $$
}
trap '_award_on_signal TERM' TERM
trap '_award_on_signal INT' INT
trap '_award_on_signal HUP' HUP

# ── 멈춤 줄 판독 ──────────────────────────────────────────────────────────────
# **멈춤 줄은 접두가 붙어서 온다.** 러너는 그 줄을 `CollectionLog { logger.info(it) }` 로 내고 이
# 저장소에는 logback 설정도 `logging.pattern` 도 없어 **Spring Boot 기본 콘솔 패턴**이 앞에 붙는다:
#
#     <ISO 시각>  INFO <pid> --- [<스레드>] <로거>  : award-collection halted budgetLimit=…
#
# 그래서 앵커를 **메시지 경계**에 건다(줄 머리이거나 접두의 `: ` 뒤다). 접두가 없는 꼴(패턴이 바뀌는
# 날)도 그대로 받는다. 맨 부분 문자열로 열지 않는 이유는 음성 대조를 살리기 위해서다 — 마침 줄에 같은
# 어휘가 섞여도 그 줄은 `halted` 를 담지 않으므로 맞지 않는다(가드가 그 꼴을 잰다).
_AWARD_MSG_ANCHOR='(^|: )'
# 멈춤 사유는 **예산이거나 원천의 거절**이고 한 run 에 한 줄이다(`AwardCollectionHalt` 가 둘을 함께
# 싣지 못한다 — 그 타입의 `init` 가 배타를 요구한다).
_award_halted_with() { # <멈춤 칸 정규식>
  command grep -qE "${_AWARD_MSG_ANCHOR}award-collection halted .*${1}" "$RUN_LOG"
}
# 어휘는 `truncationCodeOf` 의 **닫힌 어휘 토큰**이다(개찰 갈래의 타입 이름과 다르다 — 머리말).
_award_access_blocked() { _award_halted_with 'truncation=ACCESS_BLOCKED'; }
# **총 상한 소진은 영구 정지다.** `--calls-total` 은 그 디렉터리 생애의 누적이고 다음 run 의 예산은
# **같은 원장에서 seed** 되므로, 한 번 닿으면 매 run 이 즉시 멈춰 `2` 로 끝난다 — 주가 끝나지도, 다음
# 주로 가지도 않는다. 어휘는 `BudgetLimit` 열거의 `TOTAL` 이고 하루 상한(`DAILY`)과 **갈린다**.
_award_total_budget_exhausted() { _award_halted_with 'budgetLimit=TOTAL'; }

# ── 결말을 적는 자리 — 가지는 한 줄씩이다 ─────────────────────────────────────
# 가지가 하는 일을 함수로 두는 이유는 번역 값(5·6·7·8·9)과 러너 값(0~4)이 **문면에서도** 갈려
# 그 교집합 단언이 공허해지지 않게 하는 것이다(통과 갈래는 `exit "$rc"` 로 낸다).
#
# **표식은 `COMPLETE` 뒤에만 선다.** 이 함수가 그 전칭의 유일한 자리이고 부르는 자리는 `0)` 하나다.
_mark_week_complete() {
  local marker
  marker="$(_award_marker "$SELECTED")"
  ( umask 077 && : > "$marker" ) \
    || _die "완결 표식을 세우지 못했다: ${marker} — 다음 run 이 같은 주를 다시 돈다(원문 적재는 멱등이라 잃는 것은 호출뿐이다). 갈래 디렉터리의 소유·권한을 본다(runbook §16.1)" 3
  echo "award-collection: 주 ${SELECTED} 를 다 받았다(COMPLETE · 개찰일 창 ${FROM}~${TO}) — 완결 표식을 세웠다(${marker}). 다음 주기가 다음 주를 받는다"
}

_report_blocked() {
  echo "award-collection: 러너가 INCOMPLETE 로 끝났고 멈춤 사유가 **차단**(401·403)이다 — 쿼터 소진과 달리 날이 바뀌어도 풀리지 않는다. 서비스 키의 **낙찰정보서비스** 등록·자격을 본다(runbook §16.8). 래퍼가 **8** 로 낸다(그 값만 경보 대상이다)" >&2
  exit 8
}

_report_total_exhausted() {
  echo "award-collection: 러너가 INCOMPLETE 로 끝났고 멈춤 사유가 **총 상한 소진**(TOTAL)이다 — 하루 상한과 달리 날이 바뀌어도 풀리지 않는다. 그 주 디렉터리의 누적 호출이 총 상한에 닿았고 다음 run 의 예산은 **같은 원장에서 seed** 되므로 매 run 이 즉시 멈춘다(주가 끝나지도, 다음 주로 가지도 않는다). runbook §16.8 이 처방을 든다. 래퍼가 **9** 로 낸다(그 값만 경보 대상이다)" >&2
  exit 9
}

# `2)` 가지의 앞 절반 — 차단·총 상한이면 **여기서** 나간다(그 둘은 돌아오지 않는다).
_blocked_or_total() {
  if _award_access_blocked; then _report_blocked; fi
  if _award_total_budget_exhausted; then _report_total_exhausted; fi
}

_report_incomplete() {
  echo "award-collection: 러너가 INCOMPLETE 로 끝났다 — 멈췄거나(예산·쿼터) 끝내지 못한 슬롯이 있다. 다음 run 이 **같은 주**를 다시 돈다(이 갈래에는 슬롯 단위 이어 돌기가 없다 — 창을 넘기면 그 개찰일의 낙찰 원문이 영영 빠진다). 같은 주에서 이 결말이 되돌이면 runbook §16.8 이 사유를 가른다" >&2
}

_report_failed() {
  echo "award-collection: 러너가 FAILED(1)로 끝났다 — 예외이거나 기동 거부다(설정 미설정 · 창 위반 · 미지 업종 · 실행 상태 디렉터리 부재). runbook §16.8 이 사유를 가른다" >&2
}

_report_already_running() {
  echo "award-collection: 러너가 ALREADY_RUNNING 으로 끝났다 — 다른 프로세스가 실행 상태 디렉터리(${RUN_STATE_DIR})를 쥐고 있다. 호출 0. **래퍼의 잠금 둘을 지난 뒤**라 그 프로세스는 이 래퍼를 거치지 않은 실행이다(손으로 띄운 러너·컨테이너) — 그것을 찾는다. 래퍼의 전제 실패(3)와 겹치지 않게 **5** 로 낸다" >&2
}

_report_unlockable() {
  echo "award-collection: 러너가 UNLOCKABLE 로 끝났다 — 자물쇠를 **걸 수 없다**. 호출 0. 기다려도 풀리지 않는다 — 그 디렉터리의 경로·권한을 고친다(runbook §16 ①). 래퍼의 미룸(4)과 겹치지 않게 **6** 으로 낸다" >&2
}

_report_unknown() {
  echo "award-collection: 러너가 예상 밖의 종료 코드 ${1} 를 냈다 — 래퍼가 5·6·8·9 를 쓰므로 그대로 통과시키지 않는다. docker run 자신의 실패(125·126·127) · **일회 컨테이너가** 신호로 죽어 돌아온 128+n(137·143 — TimeoutStartSec 에 걸린 run 이 그 꼴이다) · 러너에 새로 생긴 코드가 여기 온다. **7** 로 낸다(SuccessExitStatus 밖이라 경보가 운다 — runbook §16.4)" >&2
}

# ── 한 걸음 — 낙찰 목록 수집 ──────────────────────────────────────────────────
# `-v` — 실행 상태 디렉터리를 host 에서 붙이는 **유일한 자리**. 원천은 래퍼가 지은 주 디렉터리,
# 대상은 고정 경로다. `--env-from-file` — 서비스 키를 컨테이너까지 넘기는 유일한 통로다.
# `bidvector.koneps.award.*` 는 **주지 않는다** — 출하 기본값이 정본이고 되돌림은 그 속성 하나다
# (두 자리가 생기면 되돌림이 어느 자리를 고쳐야 하는지가 갈린다). 릴리스 식별자도 주지 않는다 —
# `docker/compose.yaml` 이 `BIDVECTOR_RELEASE_SHA` 로 넘기고 그것이 모드와 무관한 요건이다.
#
# `-T` — **의사 TTY 를 주지 않는다**. 위 멈춤 줄 판독은 메시지 경계 앵커로 찾는데, Spring 의 기본 콘솔
# 패턴은 그 경계를 `%clr(:){faint}` 로 싣는다. ANSI 가 켜지면 구분자 바이트가 이스케이프로 싸여 `: ` 가
# 메시지 앞에 서지 않고 **판독이 한 줄도 맞추지 못한다**. ANSI 판정 기본값은 `DETECT` 이고 TTY 가 그
# 입력이다 — systemd 경로에는 TTY 가 없어 오늘도 맞지만 **손 실행 경로**는 운영자 터미널이라 붙는다.
# 그 입력을 아예 없애 「검사한 것 == 도는 것」을 두 경로에서 같게 만든다(`RUN_LOG` 의 `\r` 도 사라진다).
_prod_run_state_prepare "$AWARD_BRANCH_DIR" "$SELECTED" || _die "$_PROD_RUN_STATE_ERR" 3
RUN_STATE_DIR="$_PROD_RUN_STATE_DIR"
STARTED_ONEOFF="$ONEOFF_NAME"
echo "award-collection: release ${REL} · 프로젝트 ${PROJ} · 주 ${SELECTED}(**개찰일** 창 ${FROM}~${TO}) · 업종 ${CATEGORIES} · 상한 ${CALLS_PER_DAY}/일 ${CALLS_TOTAL}/누적 · 실행 상태 ${RUN_STATE_DIR}"
rc=0
set +e
"${COMPOSE[@]}" run --rm -T --no-deps --pull never --name "$ONEOFF_NAME" \
  -v "${RUN_STATE_DIR}:${AWARD_RUN_STATE_IN_CONTAINER}" \
  --env-from-file "$KONEPS_ABS" \
  -e SPRING_MAIN_WEB_APPLICATION_TYPE=none \
  app \
  --bidvector.award-collection.mode=once \
  --bidvector.award-collection.from="$FROM" \
  --bidvector.award-collection.to="$TO" \
  --bidvector.award-collection.categories="$CATEGORIES" \
  --bidvector.award-collection.calls-per-day="$CALLS_PER_DAY" \
  --bidvector.award-collection.calls-total="$CALLS_TOTAL" \
  --bidvector.award-collection.run-state-dir="$AWARD_RUN_STATE_IN_CONTAINER" 2>&1 | tee "$RUN_LOG"
rc="${PIPESTATUS[0]}"
set -e

case "$rc" in
  0) _mark_week_complete ;;
  1) _report_failed; exit "$rc" ;;
  2) _blocked_or_total; _report_incomplete; exit "$rc" ;;
  3) _report_already_running; exit 5 ;;
  4) _report_unlockable; exit 6 ;;
  *) _report_unknown "$rc"; exit 7 ;;
esac
exit 0
