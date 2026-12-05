#!/usr/bin/env bash
# M17/17I — 운영 스택에서 **면허 요건 수집 일회 러너**를 한 번 돌린다(runbook §19).
#
#     ./tools/prod-requirement-collection.sh --calls-per-day <N> --calls-total <N> \
#         --deadline-window-days <N> --run-state-root <host 절대 경로> \
#         --env-file <운영 env> --koneps-env-file <서비스 키 env> --state-dir <디렉터리> \
#         [--project <이름>]
#
# 러너 자체(무엇을 채우는가 · 후보 · 종료 코드 · 마침 줄의 계수)의 정본은
# `docs/runbook/m7-7f-production.md` §19 다. 이 스크립트가 더하는 것은 **운영 스택에서 그것을 거는
# 법**뿐이고, 모양은 앞 수집 래퍼 셋과 **같다** — 같은 compose 파일 셋 · 같은 env 파일 둘 · release
# 태그는 `<state>/current` 에서 · `--pull never` · 잠금 둘 · manifest 이미지 ID · 반입 트리 == 그
# release 의 커밋 · 설정 통로 · 일회 컨테이너 잔존·이름 충돌 · 신호 trap · 금지 JVM 옵션 · 값 없는
# 플래그 = 3 · 실행 상태 두 층. 그 술어는 **전부 `tools/prod-env.sh` 가 한 벌로 갖는다**(16A2 D-1 —
# 사본을 넷으로 늘리지 않는다). **반입이 막는 것을 이 러너만 통과시키는 길을 만들지 않는다.**
#
# **앞 셋과 다른 것은 셋이다.**
#
# ①a **붙인 달을 러너에 넘긴다** — 컨테이너 안의 경로는 고정이라 붙은 달이 경로에서 보이지 않는다.
#    달 경계의 자정이 이 선택과 JVM 기동 사이에 지나면 러너는 지난 달 원장에서 오늘치 0 을 읽어
#    승인 상한을 하루에 두 번 연다(라운드 4 · Codex r3 high). 그래서 `--…accounting-period` 로 넘기고
#    러너가 기동 날짜의 달과 대조해 **갈리면 기동을 거부**한다(그 run 은 호출 0 · 다음 주기가 새 달로).
# ① **실행 상태 자리가 달 디렉터리다**(`requirement-fill/<YYYY-MM>` — 공고 목록 갈래의 `notice-list/
#    <YYYY-MM>` 와 **같은 꼴**이다). 주 축이 없는 갈래라 주 디렉터리를 쓸 자리가 없고, 자리를 **하나로**
#    고정하면 `--calls-total` 이 영구 상한이 되어 그 수에 닿는 날 래퍼가 매일 호출 0 으로 끝난다(조용한
#    무작동 — 형제 래퍼가 경고하는 그 꼴이다). 달마다 회계가 새로 서고 하루 몫은 원장이 든다.
#
# ② **마침 줄을 래퍼가 읽어 다시 낸다**. 그 줄의 `parsedRows`·`unparsableRows` 가 **대응률 측정**이고
#    (설계 검토 — 저장소에 실 응답 표본이 0 이라 착수 시점에 그 비를 알 수 없다) 첫 실 run 이 곧 그
#    측정이다. 비가 높으면 **멈춘다** — 그 판독은 runbook §19.6 의 걸음이다(코드가 자동으로 멈추지
#    않는다: 어느 비율이 「높다」인지는 첫 표본을 보고 사람이 정한다).
#
# ③ **첫 실 run 전에 사전 확인이 선다**(runbook §19.5). 이 갈래가 부르는 오퍼레이션은
#    `getBidPblancListInfoLicenseLimit02` 이고 2026-11-03 개편 뒤 **응답 필드가 바뀌었는지는 실 호출
#    없이는 모른다**(capability map `OPEN-M9-PORTAL-02-SPLIT-OPERATIONS`). 그 확인을 거치지 않고 상한을
#    크게 주면 바뀐 응답을 상한만큼 받아 전부 `unparsable` 로 적는다.
#
# 종료 코드: 러너의 것을 그대로 돌려준다(0 완료 · 1 실패 · 2 미완) · **3** 이 스크립트의 전제 실패 ·
# **4 미뤘다**(잠금 경합 — 설계된 정상) · **5** 러너의 ALREADY_RUNNING · **6** 러너의 UNLOCKABLE ·
# **7** 예상 밖. 신호(TERM·INT·HUP)로 끝나면 그 신호로 죽는다(128+n) — 그 경로에서 이 run 의 일회
# 컨테이너는 trap 이 치운다.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"
# shellcheck source=tools/prod-env.sh
. "$REPO_ROOT/tools/prod-env.sh"

# 실행 상태 디렉터리의 컨테이너 안 경로 — 고정이고 호스트 경로는 래퍼가 붙인다.
REQUIREMENT_RUN_STATE_IN_CONTAINER=/var/lib/bidvector-run-state
# 갈래 디렉터리 — 그 안의 자리는 **달**이다(위 ①).
REQUIREMENT_BRANCH_DIR=requirement-fill
# 후보 쪽 크기 — **운영자 플래그가 아니다.** 러너의 그 속성은 기본값이 없어서(상한 셋과 같은 규율)
# 넘기지 않으면 바인딩이 실패하고 매 run 이 `1` 로 끝난다. 값은 검색 계약의 쪽 상한과 같고, 조절할
# 축이 아니라 여기 상수로 둔다 — 러너 쪽 필수 키 집합과 이 argv 의 등식은 Kotlin test 가 잰다.
REQUIREMENT_PAGE_SIZE=100

_die() { echo "prod-requirement-collection: $1" >&2; exit "${2:-3}"; }

# **값 없는 플래그는 전제 실패(3)다** — `$# == 1` 인데 `shift 2` 를 하면 `set -e` 아래에서 스크립트가
# **1 로, 아무 말 없이** 죽고 그 `1` 은 러너의 「실패」와 같은 값이다.
_need() { [ "$#" -ge 2 ] || _die "$1 에 값이 없다 — 플래그 뒤에 값을 둔다" 3; }

# **공유 플래그 다섯은 `tools/prod-env.sh` 가 집는다**(수집 래퍼 넷이 같은 다섯을 받는다). 이 돌기가
# 보는 것은 이 갈래의 상한 셋뿐이고, 그 둘의 `case` 는 겹치지 않는다.
CALLS_PER_DAY="" CALLS_TOTAL="" WINDOW_DAYS=""
_prod_collection_args "$@" || _die "$_PROD_ARG_ERR" 3
RUN_STATE_ROOT="$_PROD_ARG_RUN_STATE_ROOT"
ENVF="$_PROD_ARG_ENVF"
KONEPSENVF="$_PROD_ARG_KONEPSENVF"
STATE="$_PROD_ARG_STATE"
PROJECT="$_PROD_ARG_PROJECT"
set -- "${_PROD_ARG_REST[@]+"${_PROD_ARG_REST[@]}"}"
while [ "$#" -gt 0 ]; do
  case "$1" in
    --calls-per-day) _need "$@"; CALLS_PER_DAY="$2"; shift 2 ;;
    --calls-total) _need "$@"; CALLS_TOTAL="$2"; shift 2 ;;
    --deadline-window-days) _need "$@"; WINDOW_DAYS="$2"; shift 2 ;;
    *) _die "알 수 없는 인자: $1" 3 ;;
  esac
done
_usage="사용법: $0 --calls-per-day <N> --calls-total <N> --deadline-window-days <N> --run-state-root <host 절대 경로> --env-file <운영 env> --koneps-env-file <서비스 키 env> --state-dir <dir> [--project <이름>]"
[ -n "$CALLS_PER_DAY" ] && [ -n "$CALLS_TOTAL" ] && [ -n "$WINDOW_DAYS" ] \
  && [ -n "$RUN_STATE_ROOT" ] && [ -n "$ENVF" ] && [ -n "$KONEPSENVF" ] && [ -n "$STATE" ] \
  || _die "$_usage" 3

# **상한에 기본값을 지어내지 않는다**(설정 쪽도 같다 — `RequirementCollectionProperties`). 미설정이
# 기동 실패인 값을 래퍼가 메우면 승인 범위 밖의 실 호출이 조용히 가능해진다.
for _n in "$CALLS_PER_DAY" "$CALLS_TOTAL"; do
  [[ "$_n" =~ ^[1-9][0-9]{0,6}$ ]] \
    || _die "--calls-per-day·--calls-total 는 1 이상의 정수다(앞 0·공백·음수·0 을 받지 않는다 — 꺼짐은 설정과 타이머로 한다): ${_n}" 3
done
unset _n
[ "$CALLS_TOTAL" -ge "$CALLS_PER_DAY" ] \
  || _die "--calls-total 이 --calls-per-day 보다 작다(${CALLS_TOTAL} < ${CALLS_PER_DAY}) — 누적 상한이 하루 상한을 덮지 못한다" 3
[[ "$WINDOW_DAYS" =~ ^[1-9][0-9]{0,2}$ ]] \
  || _die "--deadline-window-days 는 1 이상의 정수다: ${WINDOW_DAYS}" 3
[ -r "$ENVF" ] || _die "env 파일을 읽지 못했다: $ENVF" 3

# ── 실행 상태 자리 — 술어는 `tools/prod-env.sh` 가 한 벌로 갖는다 ──────────────
_PROD_RUN_STATE_LEAF_LABEL="달 디렉터리"
_PROD_RUN_STATE_RUNBOOK_SETUP="runbook §19.1"
_PROD_RUN_STATE_RUNBOOK_ARG="runbook §19 ①"
# 원문과 **실경로** 두 겹으로 본다. **순서가 뜻을 갖는다**: 실경로를 푸는 것은 앞 줄 하나이고 갈래
# 거부는 그것을 **받는다** — 두 번 풀면 그 사이에 심링크가 바뀌는 창이 생긴다.
_prod_run_state_root_ok "$RUN_STATE_ROOT" || _die "$_PROD_RUN_STATE_ERR" 3
_prod_run_state_root_not_branch "$RUN_STATE_ROOT" "$_PROD_RUN_STATE_ABS" || _die "$_PROD_RUN_STATE_ERR" 3

# ── 서비스 키 env — 앞 셋과 **같은 술어·같은 속성 목록** ──────────────────────
BIDVECTOR_SECOND_ENV_REQUIRED_PROPS=(bidvector.koneps.service-key)
BIDVECTOR_SECOND_ENV_OPTIONAL_PROPS=()
_prod_stub_trap_install
_prod_second_env_ok "$KONEPSENVF" "서비스 키 env" "§19.1" || _die "$_PROD_SECOND_ENV_ERR" 3
KONEPS_ABS="$_PROD_SECOND_ENV_ABS"
_prod_jvm_env_log_free || _die "${_PROD_HTTPCLIENT_LOG_ERR}(runbook §19)" 3
_prod_httpclient_log_free_file "$KONEPS_ABS" || _die "$_PROD_HTTPCLIENT_LOG_ERR" 3
_prod_compose_version_ok || _die "$_PROD_COMPOSE_VER_ERR" 3

# **잠금 둘을 같은 순서로** — 술어도 경합(4) ↔ 전제 실패(3)의 갈림도 `tools/prod-env.sh` 가 든다
# (M16/16B 가 뽑은 자리다 — 래퍼마다 그 갈림을 다시 적지 않는다).
_prod_stack_locks "$STATE" "$PROJECT" || _die "$_PROD_LOCK_ERR" "$_PROD_LOCK_EXIT"
PROJ_FOR_LOCK="$_PROD_LOCK_PROJECT"

# ── 유지보수 표식 — 처분·되돌림이 도는 동안은 돌지 않는다 ────────────────────
# `tools/prod-requirement-disposal.sh` 가 남기고 runbook §19.7 ⓑ 의 마지막 걸음이 걷는다. 잠금은
# 처분 **스크립트가 도는 동안**만 덮으므로, 처분과 이미지 전환 사이의 구간은 이 표식이 덮는다
# (라운드 4 · Codex r3 high ③). 타이머 run 이든 손 실행이든 이 래퍼를 지나면 여기서 선다.
#
# **이 자리가 잠금 뒤인 것이 술어의 일부다**(라운드 5 · Codex r4 high ① = vr r5 L-r5-1). 검사가
# 잠금 **앞**이면 그 사이가 창이다: 래퍼가 표식 없음을 보고 지나간 직후 처분이 잠금→표식→삭제를
# 마치면, 뒤이어 잠금을 잡은 이 run 이 그대로 돌아 **처분 직후에 행을 다시 적는다**(처분의 잠금은
# 그 스크립트가 끝나는 순간 풀린다). 잠금을 쥔 채 읽으면 처분은 이 run 과 겹칠 수 없고, 겹치지
# 않는 처분은 **이 검사 전에** 표식을 남긴 것이므로 여기서 걸린다.
REQUIREMENT_HALT_MARK="$STATE/requirement-collection.halt"
[ ! -e "$REQUIREMENT_HALT_MARK" ] \
  || _die "유지보수 표식이 있다(${REQUIREMENT_HALT_MARK}) — 요건 행 처분이나 이미지 되돌림이 도는 중이거나, 끝나고 표식을 걷지 않았다. 걷는 법은 runbook §19.7 ⓑ 의 마지막 걸음이다" 3

# ── release 문맥 — 반입 기록 · manifest · 트리 · compose 표면 · 잔존 ──────────
# **한 줄이다**(PR #230 이 그 블록을 `tools/prod-env.sh` 로 뽑았다).
_prod_release_context "$STATE" "$PROJECT" "$ENVF" "$PROJ_FOR_LOCK" || _die "$_PROD_RELEASE_ERR" 3
REL="$_PROD_RELEASE_REL"
PROJ="$_PROD_RELEASE_PROJECT"
COMPOSE=("${_PROD_RELEASE_COMPOSE[@]}")

# 이름이 **전역에서** 이미 쓰이면 `run` 이 러너의 어느 코드도 아닌 값으로 죽는다 — 앞에서 센다
# (잔존 술어와 다른 축이고, 둘 다 `tools/prod-env.sh` 가 든다).
ONEOFF_NAME="${PROJ}-app-run-requirement-collection"
_prod_oneoff_name_free "$ONEOFF_NAME" || _die "$_PROD_ONEOFF_NAME_ERR" 3

RUN_LOG="$(mktemp -t prod-requirement-collection.XXXXXX)" \
  || _die "러너 출력을 받을 임시 파일을 만들지 못했다" 3
_requirement_cleanup() { rm -f "${RUN_LOG:-}" 2>/dev/null || true; }
trap _requirement_cleanup EXIT
chmod 600 "$RUN_LOG" || _die "임시 파일의 권한을 좁히지 못했다: ${RUN_LOG}" 3

# 신호로 끝나면 **이 run 의 일회 컨테이너 하나**를 치운다(접두·필터로 지우지 않는다).
_requirement_on_signal() {
  local sig="$1"
  trap - TERM INT HUP
  docker rm -f "$ONEOFF_NAME" >/dev/null 2>&1 || true
  _requirement_cleanup
  echo "requirement-collection: ${sig} 로 끝났다 — 이 run 의 일회 컨테이너 ${ONEOFF_NAME} 를 치웠다" >&2
  kill -s "$sig" $$
}
trap '_requirement_on_signal TERM' TERM
trap '_requirement_on_signal INT' INT
trap '_requirement_on_signal HUP' HUP

# 달 문자열은 **KST 의 오늘**에서 온다 — 한 run 은 그 한 값을 끝까지 쓴다(자정에 걸쳐도 회계가
# 갈리지 않는다).
REQUIREMENT_MONTH="$(TZ=Asia/Seoul date +%Y-%m)" || _die "오늘(KST)을 읽지 못했다" 3
_prod_run_state_prepare "$REQUIREMENT_BRANCH_DIR" "$REQUIREMENT_MONTH" || _die "$_PROD_RUN_STATE_ERR" 3
RUN_STATE_DIR="$_PROD_RUN_STATE_DIR"

# **마침 줄을 다시 낸다**(위 ②) — 그 줄이 이 갈래의 측정이다. 줄을 못 찾으면 그 사실을 말한다
# (러너가 줄을 바꿨거나 기동 전에 죽었다 — 조용히 넘기면 「측정했다」가 거짓이 된다).
_report_counts() {
  local line
  line="$(grep -o 'requirement-collection finished .*' "$RUN_LOG" | tail -1 || true)"
  if [ -n "$line" ]; then
    echo "requirement-collection: 계수 — ${line}"
    echo "requirement-collection: unparsableRows 의 비를 **읽는다**(runbook §19.6) — 높으면 다음 run 을 걸지 않고 멈춘다"
    # **대량 실패가 쌓이는 칸이 둘이다**(cr r1 low). 두 요건 칸이 한 행에 함께 오거나 같은 순번이 두
    # 그룹에 오면 그 공고는 `unrepresentable` 로 서고, 응답이 다른 공고의 것이면 `mismatched` 로
    # 선다. `unrepresentable` 은 재실행이 같은 응답을 받으므로 영구이고, `mismatched` 는 **그 공고만
    # 건너뛴 채** 다음 run 의 후보로 남아 매 run 호출 하나를 태운다(vr r2 R2-1 · vr r3 R3-1 — 앞 판
    # 둘은 그 자리에서 갈래를 세웠다). **한 run 에서 그 수가 문턱 이상이면** 러너가 1 로 나 경보가
    # 운다(순회는 끝까지 걷는다 — 뒤 후보가 굶지 않는다).
    echo "requirement-collection: unrepresentable·mismatched 도 같은 줄에서 읽는다(runbook §19.6) — unrepresentable 은 0 이 아니면 보고하고, mismatched 는 그 공고를 §19.2 로 확인한다"
    # **멈춤 토큰이 사유를 싣는다**(Codex r2 high) — `SOURCE_REJECTED_QUOTA_EXHAUSTED` 는 기다리면
    # 풀리고, `_ACCESS_BLOCKED`·`_NOT_RETRYABLE` 은 포털의 활용 신청·키·IP 를 고쳐야 풀린다. 뒤 둘은
    # 기다리는 동안 매일 같은 자리에서 끝난다.
    echo "requirement-collection: halted= 뒤의 사유를 읽는다(runbook §19.6 의 토큰 표) — _QUOTA_EXHAUSTED 는 기다리고, _ACCESS_BLOCKED·_NOT_RETRYABLE 은 활용 신청의 자격을 고친다(기다려도 풀리지 않는다)"
  else
    echo "requirement-collection: 마침 줄을 찾지 못했다 — 러너가 기동 전에 죽었거나 줄의 꼴이 바뀌었다(runbook §19.6)" >&2
  fi
}

_report_failed() {
  echo "requirement-collection: 러너가 FAILED(1)로 끝났다 — **마침 줄이 있으면 그 run 의 mismatched 가 문턱 이상인 run**(응답이 요청한 공고의 것이 아닌 일이 한 run 에 여럿 — 오퍼레이션이 요청 키를 무시한다 → runbook §19.2 의 사전 확인. 멈춤이 아니므로 halted 는 NONE 일 수 있다)이고, 없으면 예외이거나 기동 거부다(설정 미설정 · 상한 값 · 쪽 크기 · 실행 상태 디렉터리 부재). runbook §19.6 이 사유를 가른다" >&2
}

_report_incomplete() {
  echo "requirement-collection: 러너가 INCOMPLETE(2)로 끝났다 — 이 run 이 후보 전부를 끝내지 못했다(예산 소진 · 답하지 못한 호출 · 저장할 수 없던 응답 · 다른 공고의 응답이 문턱 아래 · 멈춤). **어느 쪽인지는 계수가 말한다**(runbook §19.6 의 판독식) — 「다음 run 이 집는다」가 참인 것은 unavailable·budgetExhausted 쪽이다" >&2
}

_report_already_running() {
  echo "requirement-collection: 러너가 ALREADY_RUNNING 으로 끝났다 — 다른 프로세스가 실행 상태 디렉터리(${RUN_STATE_DIR})를 쥐고 있다. 호출 0. **래퍼의 잠금 둘을 지난 뒤**라 그 프로세스는 이 래퍼를 거치지 않은 실행이다(손으로 띄운 러너·컨테이너) — 그것을 찾는다. 래퍼의 전제 실패(3)와 겹치지 않게 **5** 로 낸다" >&2
}

_report_unlockable() {
  echo "requirement-collection: 러너가 UNLOCKABLE 로 끝났다 — 자물쇠를 **걸 수 없다**. 호출 0. 기다려도 풀리지 않는다 — 그 디렉터리의 경로·권한을 고친다(runbook §19 ①). 래퍼의 미룸(4)과 겹치지 않게 **6** 으로 낸다" >&2
}

_report_unknown() {
  echo "requirement-collection: 러너가 예상 밖의 종료 코드 ${1} 를 냈다 — 래퍼가 5·6 을 쓰므로 그대로 통과시키지 않는다. docker run 자신의 실패(125·126·127) · **일회 컨테이너가** 신호로 죽어 돌아온 128+n · 러너에 새로 생긴 코드가 여기 온다. **7** 로 낸다(SuccessExitStatus 밖이라 경보가 운다 — runbook §19.4)" >&2
}

echo "requirement-collection: release ${REL} · 프로젝트 ${PROJ} · 마감 창 ${WINDOW_DAYS}일 · 상한 ${CALLS_PER_DAY}/일 ${CALLS_TOTAL}/누적 · 실행 상태 ${RUN_STATE_DIR}"

# `-v` — 실행 상태 디렉터리를 host 에서 붙이는 **유일한 자리**. `--env-from-file` — 서비스 키를
# 컨테이너까지 넘기는 유일한 통로다. `SPRING_MAIN_WEB_APPLICATION_TYPE=none` — 러너를 켤 때 HTTP
# 표면을 끈다.
rc=0
set +e
"${COMPOSE[@]}" run --rm -T --no-deps --pull never --name "$ONEOFF_NAME" \
  -v "${RUN_STATE_DIR}:${REQUIREMENT_RUN_STATE_IN_CONTAINER}" \
  --env-from-file "$KONEPS_ABS" \
  -e SPRING_MAIN_WEB_APPLICATION_TYPE=none \
  app \
  --bidvector.requirement-collection.mode=once \
  --bidvector.requirement-collection.calls-per-day="$CALLS_PER_DAY" \
  --bidvector.requirement-collection.calls-total="$CALLS_TOTAL" \
  --bidvector.requirement-collection.deadline-window-days="$WINDOW_DAYS" \
  --bidvector.requirement-collection.page-size="$REQUIREMENT_PAGE_SIZE" \
  --bidvector.requirement-collection.run-state-dir="$REQUIREMENT_RUN_STATE_IN_CONTAINER" \
  --bidvector.requirement-collection.accounting-period="$REQUIREMENT_MONTH" 2>&1 | tee "$RUN_LOG"
rc="${PIPESTATUS[0]}"
set -e

case "$rc" in
  0) _report_counts ;;
  1) _report_counts; _report_failed; exit "$rc" ;;
  2) _report_counts; _report_incomplete; exit "$rc" ;;
  3) _report_already_running; exit 5 ;;
  4) _report_unlockable; exit 6 ;;
  *) _report_unknown "$rc"; exit 7 ;;
esac
exit 0
