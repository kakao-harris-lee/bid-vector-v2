#!/usr/bin/env bash
# M16/16A — 운영 스택에서 **개찰결과 수집 일회 러너**를 한 번 돌린다(runbook §15).
#
#     ./tools/prod-opening-collection.sh --env-file <운영 env> --koneps-env-file <서비스 키 env> \
#         --state-dir <디렉터리> --run-state-root <host 절대 경로> \
#         --first-week <YYYY-Www> --maturity-lag <일> --sample-size <N> \
#         --categories <소문자,쉼표> --calls-per-day <N> --calls-total <N> \
#         --notice-calls-per-day <N> --notice-calls-total <N> --deadline <HH:MM KST> \
#         [--detail-prefilter] [--project <이름>]
#
# **M16/16A1b 가 더한 것은 셋이다**(runbook §15 · 16A1 이 거르기를 꺼진 채 넣었다).
#
# ⓐ **거르기는 인자로 켠다**(D-1). `--detail-prefilter` 가 러너의 `detail-prefilter` 키를 켠다.
#    기본은 꺼짐이고 **꺼진 호출은 앞 판과 argv 로 같다** — 플래그를 `=false` 로 싣지도 않고 아래 선행
#    단계를 돌지도 않는다(가드가 일회 run 의 argv 를 **항목열 등식**으로 잰다).
#
# ⓑ **켜진 호출은 그 주의 공고 목록을 먼저 받는다**(D-2). 거르기는 공고 목록 **원문**의 낙찰방법명을
#    읽는데 운영에는 수집을 켠 날 뒤의 것만 있다. 그래서 이 래퍼가 **둘째 `run`** 으로 공고 목록 러너를
#    그 주의 창으로 한 번 돌린다. 공고 래퍼(`tools/prod-collection.sh`)를 자식으로 부르지 않는 사유 둘:
#    그 래퍼의 잎이 **달 층**이라 공고 갈래의 상한 회계를 먹고(설계 검토 ⓕ), 자식이 새 fd 로 잠금을
#    잡으면 이 래퍼가 쥔 잠금과 경합해 **미룸(4)** 으로 끝난다(실측). 자리는 갈래 상수 하나
#    (`opening-notice-list/<주>`)이고 표식도 그 갈래 안이다.
#    **창은 주의 월~일에 앞뒤 3 일을 더한다** — 개찰 틀은 **공고일시** 축으로 걷고(`inqryDiv=2`) 공고
#    목록은 **등록일시** 축이다(입찰공고정보서비스는 1 등록일시·2 공고번호). 두 축이 어긋나 빠지는 공고는
#    「목록 행 없음」으로 **거르지 않을** 뿐이라(fail-open) 편향이 아니라 절감 손실이다.
#    **선행이 `COMPLETE` 로 끝나지 않으면 개찰 수집을 돌지 않는다** — 거르기가 fail-open 이라 반쪽
#    목록 위에서 돌면 조용히 「거르지 않는 수집」이 되어 한도를 그대로 태운다. 그 조용함을 막는다.
#
# ⓒ **한 호출이 여러 주를 돈다**(D-3). 한 주가 `COMPLETE` 면 표식을 세우고 **같은 호출 안에서** 다음
#    성숙 주로 간다. 하루 호출 상한은 **호출 전체**에 걸린다 — 러너의 예산은 그 디렉터리의 시도 원장에서
#    seed 되므로 주마다 새로 서고, 그대로 두면 한도가 주 수만큼 늘어난다. 그래서 래퍼가 **쓴 몫을 재어
#    남은 몫을 다음 주에 넘긴다**. 재는 자리는 `<주 디렉터리>/attempts.jsonl` 의 `kind=PENDING` 줄이고
#    (그것이 러너의 `AttemptHistory.spend` 가 세는 것이다), **읽지 못하면 다음 주를 시작하지 않는다**
#    (fail-closed — 오늘의 거동으로 되돌아간다. 운영 컨테이너가 그 파일에 주는 모드는 미측정이다).
#    멈추는 사유는 이렇다: 성숙한 주 없음(0) · 하루 상한·쿼터(2) · 차단·총 상한(8·9) · **시간 상한** ·
#    남은 몫 0 · 시도 원장을 못 읽음 · **마감이 없어** 한 주만. 수를 적지 않는 것은 사유가 라운드마다
#    늘기 때문이다 — 적힌 수는 늘어난 사유를 가린다. 시간 상한은 **절대 마감**(`--deadline`, KST)이고
#    판정은 주를 **시작하기 전**이다 —
#    마감은 **그 실행이 뜬 KST 날짜**의 그 시각이고 이미 지났으면 호출 0 으로 **미룬다(4)**.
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
# **선행 공고 목록의 자리**(M16/16A1b D-2) — 공고 갈래의 `notice-list/<달>` 과 **다른 갈래**다. 같은
# 자리를 쓰면 선행 호출이 그 달의 일·누적 상한 회계를 먹고, 주기 공고 수집이 그만큼 굶는다. 이것도
# **상수**이고 인자가 아니다(운영자가 고를 자리를 두지 않는 것이 거부를 구조로 만든다).
OPENING_NOTICE_BRANCH_DIR=opening-notice-list
# 선행 창의 여유 — 개찰 틀의 **공고일시** 축과 공고 목록의 **등록일시** 축이 어긋나는 몫이다(머리말 ⓑ).
# 값은 실측이 아니라 선택이고, 첫 켠 주에서 「목록 행 없음으로 넘긴 수」를 재어 다시 본다(runbook §15.5).
OPENING_NOTICE_WINDOW_SLACK_DAYS=3

# **6G 창과 겹치는 주를 받지 않는다**(D-16A-8 이 풀릴 때까지). 6G 는 공고일 2026-06-11 ~ 2026-10-01 을
# 이미 표본으로 걷었고 그 표본은 다른 실행 상태 디렉터리에 확정돼 있다. 같은 공고를 두 캠페인이 나눠
# 가진 모양은 승격의 걷기 선택(D-6G-68)을 먼저 설계해야 성립한다 — 그 설계가 `OPEN-16A-6G-WINDOW-TOPUP`
# 이다. 그동안 **그 창의 끝보다 이른 주는 거부**한다. 상수와 사유가 한 자리에 있다.
OPENING_FIRST_ALLOWED_MONDAY=2026-10-05

# **성숙 지연의 하한**(D-16A-3 ⓓ). 16A 착수 실측: L≤14 에서 최종 틀의 88.4% 만 못 박히고 느린 층(용역)은
# p90 이 23 일이다 — 그보다 작은 값은 「덜 성숙한 주를 굳힌다」가 측정으로 선다. 처방 값은 28 이다.
OPENING_MATURITY_LAG_MIN=14

# **마감의 상한**(D-3 · 설계 검토 ⓓ) — 아침 사슬은 공고 수집 07:10 에서 시작한다. 그보다 늦은 마감을
# 받으면 순회가 그 사슬 앞에서 스스로 그만두지 않고 **운영 잠금을 쥔 채** 넘어간다(그러면 공고 수집·
# 평가 커밋이 exit 4 로 조용히 미뤄진다 — 경보가 없는 그 꼴이 D-16A-5 가 막으려던 것이다).
OPENING_DEADLINE_LATEST=07:00
# **호출당 초의 하한**(6G 실측: 개찰완료 매일 1,004 호출 · 벽시계 72~88 분 → 약 1.3 초/호출. 전송은
# 0.06~0.28 초이고 **간격**이 지배한다). 2 는 그 위의 여유이고, 시간 판정이 **덜 재는 쪽으로** 틀리지
# 않게 하는 값이다 — 이 수를 낮추면 순회가 아침 사슬에 더 가까이 간다.
OPENING_SEC_PER_CALL=2

ENVF="" KONEPSENVF="" STATE="" PROJECT="" RUN_STATE_ROOT=""
FIRST_WEEK="" MATURITY_LAG="" SAMPLE_SIZE="" CATEGORIES="" CALLS_PER_DAY="" CALLS_TOTAL=""
NOTICE_CALLS_PER_DAY="" NOTICE_CALLS_TOTAL="" DEADLINE="" PREFILTER=no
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
    --notice-calls-per-day) _need "$@"; NOTICE_CALLS_PER_DAY="$2"; shift 2 ;;
    --notice-calls-total) _need "$@"; NOTICE_CALLS_TOTAL="$2"; shift 2 ;;
    --deadline) _need "$@"; DEADLINE="$2"; shift 2 ;;
    # **값 없는 플래그다** — `=false` 를 받지 않는 사유는 머리말 ⓐ 다(꺼진 호출의 argv 가 앞 판과 같아야
    # 하고, 「켜는 값」과 「끄는 값」 두 꼴이 생기면 unit 문면에서 둘이 섞인다).
    --detail-prefilter) PREFILTER=yes; shift ;;
    *) _die "알 수 없는 인자: $1" 3 ;;
  esac
done
_usage="사용법: $0 --env-file <운영 env> --koneps-env-file <서비스 키 env> --state-dir <dir> --run-state-root <host 절대 경로> --first-week <YYYY-Www> --maturity-lag <일> --sample-size <N> --categories <소문자,쉼표> --calls-per-day <N> --calls-total <N> --notice-calls-per-day <N> --notice-calls-total <N> --deadline <HH:MM> [--detail-prefilter] [--project <이름>]"
[ -n "$ENVF" ] && [ -n "$KONEPSENVF" ] && [ -n "$STATE" ] && [ -n "$RUN_STATE_ROOT" ] \
  && [ -n "$FIRST_WEEK" ] && [ -n "$MATURITY_LAG" ] && [ -n "$SAMPLE_SIZE" ] \
  && [ -n "$CATEGORIES" ] && [ -n "$CALLS_PER_DAY" ] && [ -n "$CALLS_TOTAL" ] \
  || _die "$_usage" 3
# **새 인자 셋은 「거르기를 켠 호출」에서만 필수다**(cr r1 M-3). 무조건 필수로 두면 **반입과 unit 교체
# 사이의 창**에서 깔려 있는 옛 `ExecStart`(16A 판 — 그 셋이 없다)가 `exit 3`(사용법)으로 선다. 타이머는
# 이미 켜져 있으므로 그 창은 실재하고, 그 결말은 D-1 의 「꺼진 호출은 지금과 같다」를 깬다(재현했다).
# 꺼진 호출에서 마감이 없으면 **시간 판정이 없다** — 앞 판 그대로다. 켠 호출에서는 셋이 그대로 필수다
# (그 자리에서 기본값을 지어내지 않는다 — 선행 상한을 지어내면 승인 범위 밖의 호출이 조용히 선다).
if [ "$PREFILTER" = yes ]; then
  [ -n "$NOTICE_CALLS_PER_DAY" ] && [ -n "$NOTICE_CALLS_TOTAL" ] && [ -n "$DEADLINE" ] \
    || _die "--detail-prefilter 를 준 호출에는 --notice-calls-per-day·--notice-calls-total·--deadline 이 **필수**다(선행 공고 목록 단계와 순회의 마감이 그 값에서 온다 — 기본값을 지어내지 않는다). ${_usage}" 3
fi

# ── 인자의 모양 ────────────────────────────────────────────────────────────────
# **업종은 소문자와 쉼표뿐이다**(인자 주입 거절) — 표에 없는 업종 이름은 러너가 기동 실패로 말한다.
[[ "$CATEGORIES" =~ ^[a-z]+(,[a-z]+)*$ ]] \
  || _die "--categories 는 소문자 업종 이름을 쉼표로 이은 것이다(공백·대문자·빈 칸 없이): ${CATEGORIES}" 3
# 선행 상한 둘은 **주어졌을 때만** 꼴을 본다(꺼진 호출에서는 없는 것이 정상이다).
for _n in "$CALLS_PER_DAY" "$CALLS_TOTAL" "$SAMPLE_SIZE" ${NOTICE_CALLS_PER_DAY:+"$NOTICE_CALLS_PER_DAY"} ${NOTICE_CALLS_TOTAL:+"$NOTICE_CALLS_TOTAL"}; do
  [[ "$_n" =~ ^[1-9][0-9]{0,6}$ ]] \
    || _die "--calls-per-day·--calls-total·--sample-size·--notice-calls-per-day·--notice-calls-total 는 1 이상의 정수다(앞 0·공백·음수를 받지 않는다): ${_n}" 3
done
unset _n

# ── 마감 — 꼴과 상한 ──────────────────────────────────────────────────────────
# 꼴은 24 시간 `HH:MM` 이다(한 자리 시·`HHMM`·분 60 을 받지 않는다 — 운영자가 읽는 수와 `date` 가 읽는
# 수가 갈리는 자리를 두지 않는다).
if [ -n "$DEADLINE" ]; then
[[ "$DEADLINE" =~ ^([01][0-9]|2[0-3]):[0-5][0-9]$ ]] \
  || _die "--deadline 은 24 시간 HH:MM 이다(KST): ${DEADLINE}" 3
# **아침 사슬보다 늦은 마감은 받지 않는다** — 사유는 위 `OPENING_DEADLINE_LATEST` 의 주석이다.
[[ "$DEADLINE" < "$OPENING_DEADLINE_LATEST" ]] \
  || _die "--deadline 이 아침 사슬보다 늦다(${DEADLINE} ≥ ${OPENING_DEADLINE_LATEST}) — 이 래퍼는 운영 잠금을 쥔 채 돌고, 07:10 의 공고 수집과 07:35 의 평가 커밋은 그 잠금에서 **조용히** exit 4 로 미뤄진다(경보가 없다). 처방 값은 05:00 이다(승격 05:30 앞 — runbook §15)" 3
fi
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

# ── 마감과 「지금」 ───────────────────────────────────────────────────────────
# **마감은 그 실행이 뜬 KST 날짜의 그 시각이다**(D-3 의 결정 — 자정을 넘는 판정을 명시로 정한다).
# 23:50 에 뜬 실행의 마감은 **그날** 05:00 이고 이미 지났으므로 호출 0 으로 미룬다(4) — 「다음 날
# 05:00」으로 읽으면 그 실행이 아침 사슬을 **지나** 다섯 시간을 돈다.
DEADLINE_EPOCH=""
if [ -n "$DEADLINE" ]; then
  DEADLINE_EPOCH="$(TZ=Asia/Seoul date -d "${TODAY} ${DEADLINE}" +%s 2>/dev/null)" \
    || _die "마감 시각을 해석하지 못했다(${TODAY} ${DEADLINE})" 3
  [ -n "$DEADLINE_EPOCH" ] || _die "마감 시각을 해석하지 못했다(${TODAY} ${DEADLINE})" 3
fi
# **「지금」을 주입할 수 있다** — 사유와 처분은 `BIDVECTOR_MEMINFO`(승격 래퍼)와 같은 축이다: 게이트가
# host 의 시각에 따라 답을 바꾸면 그것은 게이트 결함이므로 가드가 이 값을 고정한다(vr r1 F2). 운영
# unit 은 주지 않고(기본은 실제 시계) 들어오는 길은 호출자의 프로세스 env 뿐이며, 기본이 아닌 값은
# 아래 요약 줄에 남는다.
_now_note=""
[ -z "${BIDVECTOR_OPENING_NOW:-}" ] || _now_note=" · 지금 ${BIDVECTOR_OPENING_NOW}(주입됨)"
OPENING_NOW_BASE="${BIDVECTOR_OPENING_NOW:-$(date +%s)}"
[[ "$OPENING_NOW_BASE" =~ ^[0-9]{1,19}$ ]] \
  || _die "BIDVECTOR_OPENING_NOW 가 epoch 초가 아니다: ${OPENING_NOW_BASE}" 3
# **「지금」은 기준점 + 경과다 — 판정마다 다시 읽는다**(cr r1 HIGH · vr r1 F-1).
#
# 앞 판은 이 값을 **한 번** 채우고 순회의 모든 판정이 그것을 읽었다. 남은 몫은 주마다 **줄기만** 하므로
# `기준 + 남은×초` 는 단조 감소하고, **첫 주가 통과한 판정은 뒤의 어느 주에서도 통과했다** — 네 시간이
# 흘러도 래퍼는 출발 시각을 보았다. 재는 것이 「다음 주를 시작할 여유가 있는가」(계약 D-3 · 설계 검토 ⓓ)가
# 아니라 「**출발할 때** 여유가 있었는가」였고, 추정은 이미 쓴 시간만큼 **덜 재는 쪽**으로 틀렸다.
#
# 경과는 `SECONDS`(셸 시작부터의 초)에서 온다. 기준점을 잡은 순간의 `SECONDS` 를 함께 적어 **그 뒤의
# 경과만** 더한다 — 그러지 않으면 전제 검사에 쓴 시간이 두 번 세어진다. 주입이 없으면 기준점이 실제
# 시계이므로 결과는 `date +%s` 를 매번 읽는 것과 같고, 주입이 있으면 그 값이 **기준점**으로만 쓰인다
# (가짜 러너는 즉시 돌아와 `SECONDS≈0` 이라 앞 판의 단언들이 그대로 선다).
OPENING_NOW_BASE_SECONDS="$SECONDS"
_opening_now() { printf '%s' "$(( OPENING_NOW_BASE + SECONDS - OPENING_NOW_BASE_SECONDS ))"; }

# **남은 몫은 호출 전체에 걸린다** — 순회가 주마다 쓴 몫을 여기서 누적해 깎는다(D-3 ⓒ).
OPENING_SPENT_TODAY=0
NOTICE_SPENT_TODAY=0
OPENING_REMAIN="$CALLS_PER_DAY"
NOTICE_REMAIN="$NOTICE_CALLS_PER_DAY"
# 원장을 한 번이라도 읽지 못하면 **다음 주를 시작하지 않는다**(fail-closed — 오늘의 거동이다).
LEDGER_READABLE=yes
LEDGER_ERR=""

# ── 하루 몫의 회계 — 러너의 예산은 **디렉터리마다** 새로 선다 ──────────────────
# 그래서 래퍼가 쓴 몫을 재어 남은 몫을 다음 주에 넘긴다(D-3 ⓒ). 재는 것은 시도 원장의
# `kind=PENDING` 줄이고 **그것이 러너의 `AttemptHistory.spend` 가 세는 것**이다(결말 줄까지 세면 한
# 호출이 두 번 계상된다). 하루의 경계는 KST 자정이고 러너도 같은 구역으로 센다.
OPENING_LEDGER_NAME=attempts.jsonl
_OPENING_DAY_START="$(date -u -d "@$(TZ=Asia/Seoul date -d "${TODAY} 00:00" +%s)" +%Y-%m-%dT%H:%M:%S 2>/dev/null)" \
  || _die "하루의 경계를 구하지 못했다(${TODAY} 00:00 KST)" 3

# <원장 파일> → 오늘치 `PENDING` 줄 수. **읽지 못하면 1 을 돌려준다**(빈 수가 아니다 — 「못 읽었다」와
# 「0 이다」는 다른 사실이고, 앞엣것은 순회를 멈춘다).
_opening_pending_today() {
  local f="$1" n
  [ -r "$f" ] || return 1
  # 줄은 `{"at":"<ISO UTC>",…,"kind":"PENDING",…}` 다. 시각은 **앞 19 자**(`YYYY-MM-DDTHH:MM:SS`)만
  # 맞댄다 — 두 쪽 모두 UTC `Z` 꼴이고 소수부의 자릿수가 줄마다 다르다(파싱을 흉내 내지 않는다).
  n="$(jq -Rs --arg since "$_OPENING_DAY_START" '
        [ split("\n")[] | select(length > 0) | (fromjson? // empty)
          | select(.kind == "PENDING") | select(((.at // "")[0:19]) >= $since) ] | length' "$f" 2>/dev/null)" \
    || return 1
  [[ "$n" =~ ^[0-9]+$ ]] || return 1
  # **찢어진 끝 줄은 더 세는 쪽으로** — 러너가 같은 방향으로 틀리게 센다(그 호출은 나갔을 수 있고,
  # 상한은 덜 세는 쪽이 아니라 더 세는 쪽으로 틀려야 한다). `fromjson?` 는 그 줄을 흘린다.
  case "$(tail -c1 "$f" 2>/dev/null | od -An -tx1 | tr -d ' \n')" in
    0a | '') ;;
    *) n=$(( n + 1 )) ;;
  esac
  printf '%s' "$n"
}

# ── 시간 여유 — 주를 **시작하기 전에** 잰다 ───────────────────────────────────
# 판정식: `지금 + (남은 선행 몫 + 남은 개찰 몫) × 호출당 초 ≤ 마감`. 「남은 몫」은 러너가 **쓸 수 있는
# 상한**이므로 다음 주의 틀 크기를 짐작하지 않는다(틀은 걷기 전에 모른다). 판정이 주를 시작한 **뒤**에
# 서면 그 주가 마감을 넘겨 도는 길이 열린다(설계 검토 ⓓ).
_opening_time_left_for_week() { # <주> → 0 이면 시작해도 된다 · 1 이면 여유 없음(`_OPENING_TIME_ERR`)
  # **마감이 없으면 판정이 없다**(cr r1 M-3) — 꺼진 호출의 앞 판 거동이다. 켠 호출에서는 인자 검사가
  # 마감을 이미 요구했으므로 이 갈래로 오지 않는다.
  [ -n "$DEADLINE_EPOCH" ] || return 0
  local budget=$(( OPENING_REMAIN ))
  # **`if` 로 쓴다 — `A && B` 가 아니다.** `set -e` 아래에서 그 꼴은 조건이 거짓인 순간 compound 의
  # 종료 코드가 1 이 되어 이 함수가 **거기서** 1 을 돌려준다(= 「여유 없음」). 선행이 이미 끝난 주마다
  # 조용히 미루는 꼴이고, 가장 흔한 경로가 가장 조용히 깨진다(승격 래퍼의 같은 주석과 같은 함정이다).
  if _notice_stage_due "$1"; then budget=$(( budget + NOTICE_REMAIN )); fi
  local need=$(( budget * OPENING_SEC_PER_CALL ))
  # **요구가 0 이면 시간은 묻지 않는다**(cr r2 L-2). 남은 몫이 0 인 주는 호출을 내지 않으므로 마감과
  # 무관하고, 그대로 두면 마감이 지난 자리에서 `finish = now > 마감` 이라 **마감 갈래**로 가서
  # 「마감까지 **-N 분** 남았는데 남은 몫 0 호출은 약 0 분이 든다」는 줄을 낸다 — 운영자가 읽는 줄이고
  # §15.9 의 분류가 「하루 몫」이 아니라 「마감」으로 간다. 그 주는 바로 뒤의 예산 판정이 받는다.
  [ "$need" -gt 0 ] || return 0
  local now
  now="$(_opening_now)"
  local finish=$(( now + need ))
  if [ "$finish" -le "$DEADLINE_EPOCH" ]; then
    return 0
  fi
  _OPENING_TIME_ERR="마감(${TODAY} ${DEADLINE} KST)까지 $(( (DEADLINE_EPOCH - now) / 60 )) 분 남았는데 남은 몫 ${budget} 호출은 약 $(( need / 60 )) 분이 든다(호출당 ${OPENING_SEC_PER_CALL} 초 — 6G 실측 1.3 초의 여유분). 이 래퍼는 운영 잠금을 쥔 채 돌므로 마감을 넘기면 아침 사슬(07:10)이 조용히 미뤄진다"
  return 1
}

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
# 선행 단계의 자리와 표식 — **다른 갈래**다(머리말 ⓑ). 표식의 뜻은 개찰 쪽과 같다: 「래퍼가 러너의
# `COMPLETE` 를 보았다」. 손으로 만든 표식은 그 주의 선행을 건너뛰게 하지만 그 자리는 `2700` 이라
# 래퍼 소유자의 행위이고, 그 결과는 거르기 끝 줄(사유별 수가 틀 크기에 못 미친다)에 드러난다.
OPENING_NOTICE_BRANCH_ABS="${_PROD_RUN_STATE_ABS}/${OPENING_NOTICE_BRANCH_DIR}"
_notice_complete_marker() { printf '%s/%s.complete' "$OPENING_NOTICE_BRANCH_ABS" "$1"; }

# 다음 순회가 훑기 시작할 자리 — 완결한 주의 **다음 주**다(지난 주를 다시 훑지 않는다).
SCAN_FROM="$FIRST_WEEK"
SELECTED="" FROM="" TO="" NOTICE_FROM="" NOTICE_TO="" SAMPLING_SEED="" RIPE_NONE=""

# 성숙했고 아직 완결되지 않은 가장 이른 주를 고른다. 없으면 1 과 `RIPE_NONE` 에 한 줄.
_select_week() {
  local week="$SCAN_FROM" scanned=0 mon sun ripe
  SELECTED="" RIPE_NONE=""
  while [ "$scanned" -lt "$OPENING_WEEK_SCAN_MAX" ]; do
    scanned=$(( scanned + 1 ))
    mon="$(_week_monday "$week")"
    [ -n "$mon" ] || _die "주 표기에서 월요일을 구하지 못했다: ${week}" 3
    sun="$(TZ=Asia/Seoul date -d "${mon} +6 days" +%F)" || _die "주의 일요일을 구하지 못했다: ${week}" 3
    ripe="$(TZ=Asia/Seoul date -d "${sun} +${MATURITY_LAG} days" +%F)" || _die "성숙 기준일을 구하지 못했다: ${week}" 3
    if [[ "$ripe" > "$TODAY" ]]; then
      # **성숙한 주가 없다는 것은 exit 0 의 한 줄이다**(D-16A-7) — 실패가 아니다. 주는 시간 순이므로
      # 여기서 멈추면 뒤의 주는 전부 더 이르지 않다.
      RIPE_NONE="성숙한 주가 없다 — 가장 이른 미완결 주 ${week}(일요일 ${sun})의 성숙 기준일은 ${ripe} 이고 오늘은 ${TODAY} 다(L=${MATURITY_LAG})"
      return 1
    fi
    if [ -e "$(_week_complete_marker "$week")" ]; then
      week="$(_week_next "$week")" || _die "다음 주 표기를 구하지 못했다(${week} 뒤)" 3
      continue
    fi
    SELECTED="$week"
    FROM="$mon"
    TO="$sun"
    # **선행 창은 앞뒤로 넓다**(머리말 ⓑ — 등록일시 축과 공고일시 축이 어긋난다). 끝이 오늘을 넘으면
    # 공고 목록 러너가 미래 금지로 기동 거부(1)하고 그 값은 러너의 「예외」와 섞인다 — **여기서** 끊는다.
    # L 하한 14 가 그 전칭을 들지만(일+3 ≤ 일+14 ≤ 오늘) 전칭을 사실로 두지 않고 값으로 잰다.
    NOTICE_FROM="$(TZ=Asia/Seoul date -d "${mon} -${OPENING_NOTICE_WINDOW_SLACK_DAYS} days" +%F)" \
      || _die "선행 창의 시작을 구하지 못했다: ${week}" 3
    NOTICE_TO="$(TZ=Asia/Seoul date -d "${sun} +${OPENING_NOTICE_WINDOW_SLACK_DAYS} days" +%F)" \
      || _die "선행 창의 끝을 구하지 못했다: ${week}" 3
    if [[ "$NOTICE_TO" > "$TODAY" ]]; then
      _die "선행 창의 끝이 미래다(${NOTICE_TO} > ${TODAY}) — 공고 목록 러너가 미래 창을 기동 거부(1)로 끝내고 그 값은 러너의 「예외」와 섞인다. --maturity-lag 는 ${OPENING_NOTICE_WINDOW_SLACK_DAYS} 일보다 커야 하고 하한 ${OPENING_MATURITY_LAG_MIN} 이 그것을 이미 요구한다 — 이 거절에 닿았다면 그 하한이 바뀐 것이다" 3
    fi
    # **seed 는 주 표기에서 유도한 고정 문자열이다** — 인자로 받지 않는다(결과를 보기 전에 정해지는
    # 값이고, 주마다 달라야 한다). 같은 주를 다시 돌리면 같은 seed 이므로 표본이 흔들리지 않는다.
    SAMPLING_SEED="opening-week-${SELECTED}"
    return 0
  done
  _die "주를 ${OPENING_WEEK_SCAN_MAX} 개 훑고도 고르지 못했다(시작 ${FIRST_WEEK}) — 완결 표식이 손으로 쌓였는지 본다(${OPENING_BRANCH_ABS})" 3
}

# 그 주의 선행 단계를 **돌아야 하는가** — 거르기가 켜졌고 그 주의 선행 표식이 없을 때다. 시간 판정이
# 이것을 보는 이유: 돌지 않는 단계의 몫을 더하면 판정이 **덜 재는 쪽이 아니라 더 재는 쪽**으로 틀려
# 받을 수 있는 주를 미룬다(하루치 한도를 공짜로 잃는다).
_notice_stage_due() { [ "$PREFILTER" = yes ] && [ ! -e "$(_notice_complete_marker "$1")" ]; }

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
# 선행 단계의 일회 컨테이너 — **다른 이름**이다. 두 이름을 **둘 다** 앞에서 본다: 이름이 전역에서
# 이미 쓰이면 `run` 이 「name already in use」로 죽고 그 종료 코드는 러너의 어느 값도 아니다(→ 7).
NOTICE_ONEOFF_NAME="${PROJ}-app-run-opening-notice-list"
_opening_name_free() { # <이름>
  local name="$1" clash
  clash="$(docker ps -aq --filter "name=^${name}$" 2>/dev/null)" \
    || _die "일회 컨테이너 이름 충돌을 세지 못했다(docker ps 실패) — 판정 불가" 3
  [ -z "$clash" ] \
    || _die "일회 컨테이너 이름 ${name} 를 이미 다른 컨테이너가 쓰고 있다(이 프로젝트 밖일 수 있다) — 'docker ps -a --filter name=^${name}\$' 로 보고 치운 뒤 다시" 3
}
_opening_name_free "$ONEOFF_NAME"
if [ "$PREFILTER" = yes ]; then _opening_name_free "$NOTICE_ONEOFF_NAME"; fi

# **러너의 줄을 읽어야 차단을 가른다**(머리말의 `8`). 그 파일은 계수·날짜·열거값만 담는다(러너의 줄이
# 원문·식별자를 싣지 않는 것이 입력 타입의 성질이다) — 그래도 `0600` 으로 만들고 끝나면 지운다.
#
# **단계마다 비운다**(M16/16A1b) — 한 호출이 러너를 여러 번 부르므로 그러지 않으면 둘째 주의 판독이
# 첫 주의 멈춤 줄을 본다(그 꼴은 끝난 주의 차단을 다음 주의 결말로 옮긴다).
_opening_cleanup() { rm -f "${RUN_LOG:-}" 2>/dev/null || true; }
RUN_LOG="$(mktemp -t prod-opening-collection.XXXXXX)" \
  || _die "러너 출력을 받을 임시 파일을 만들지 못했다" 3
# **`EXIT` trap 으로 구조로 닫는다**(cr r1 A-L6). 앞 판은 열거된 `case` 가지에서만 치웠다 — 지금 경로는
# 전부 덮였지만 그 전칭이 **열거**였다: `mktemp` 와 `case` 사이에 `_die` 한 줄이 생기면 `0600` 파일이
# `/tmp` 에 남는다. 자리가 `mktemp` 바로 뒤라 **아래 `chmod` 가 실패하는 갈래까지** 덮는다.
trap _opening_cleanup EXIT
chmod 600 "$RUN_LOG" || _die "임시 파일의 권한을 좁히지 못했다: ${RUN_LOG}" 3
# **지우는 것은 지금 도는 단계의 컨테이너 하나다**(M16/16A1b) — 두 이름을 다 지우면 돌지도 않은
# 컨테이너에 `rm` 을 치고, 그 꼴은 「trap 이 자기 컨테이너 이름 하나만 지운다」는 전칭을 깬다.
# 아직 어느 단계도 돌지 않았으면 지울 것이 없다.
STAGE_ONEOFF=""
_opening_on_signal() {
  local sig="$1"
  trap - TERM INT HUP
  if [ -n "$STAGE_ONEOFF" ]; then
    docker rm -f "$STAGE_ONEOFF" >/dev/null 2>&1 || true
    echo "opening-collection: ${sig} 로 끝났다 — 이 run 의 일회 컨테이너 ${STAGE_ONEOFF} 를 치웠다. 끊긴 라운드는 다음 run 이 원장에서 닫는다(InterruptedRoundCloser)" >&2
  else
    echo "opening-collection: ${sig} 로 끝났다 — 아직 러너를 부르지 않았으므로 치울 일회 컨테이너가 없다" >&2
  fi
  _opening_cleanup
  kill -s "$sig" $$
}
trap '_opening_on_signal TERM' TERM
trap '_opening_on_signal INT' INT
trap '_opening_on_signal HUP' HUP

# ── 멈춤 줄 판독 — 두 단계의 어휘가 **다르다** ─────────────────────────────────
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

# **선행 단계의 멈춤 줄은 꼴이 다르다**(M16/16A1b) — 공고 갈래의 러너는 `collection halted cause=<사유>`
# 를 내고 사유는 `TruncationCause` **자신**이다(`AccessBlocked` · `BudgetExhausted(limit=TOTAL)`).
# 그 둘을 가르지 않으면 **선행이 앞에 서면서** 차단과 총 상한이 「매일의 정상 결말(2)」에 숨는다 —
# 앞 판은 개찰 run 이 401·403 을 직접 받아 8 을 냈으므로, 순서를 바꾼 이 slice 가 그 길을 새로 열었다.
_NOTICE_HALT_LINE_HEAD='collection halted '
_notice_halted_with() {
  command grep -qE "${_OPENING_MSG_ANCHOR}${_NOTICE_HALT_LINE_HEAD}${1}" "$RUN_LOG"
}
_notice_access_blocked() { _notice_halted_with 'cause=AccessBlocked'; }
# 괄호를 `.` 로 받는다 — 탈출 문자를 문면에서 없애고(가드의 축어 등식이 그 문면을 맞댄다) 하루 상한
# (`cause=BudgetExhausted(limit=DAILY)`)과는 그대로 갈린다.
_notice_total_budget_exhausted() { _notice_halted_with 'cause=BudgetExhausted.limit=TOTAL.'; }

# ── 단계 — 두 걸음이 **같은 번역**을 지난다 ────────────────────────────────────
# 번역이 한 자리인 사유: 래퍼가 내는 값(5·6·7·8·9)과 러너가 내는 값(0~4)의 교집합이 비어야 하고 그
# 등식을 `tools/prod-guards-check.sh` 가 `case` 본문 하나에서 읽는다. 두 자리에 쓰면 그 등식이 한쪽만
# 본다(그 사각은 게이트가 잡지 못한다).
STAGE=opening          # notice | opening
STAGE_LABEL=개찰수집
rc=0
WEEKS_DONE=0

_stage_access_blocked() {
  case "$STAGE" in
    notice) _notice_access_blocked ;;
    *) _opening_access_blocked ;;
  esac
}
_stage_total_budget_exhausted() {
  case "$STAGE" in
    notice) _notice_total_budget_exhausted ;;
    *) _opening_total_budget_exhausted ;;
  esac
}

# **표식은 `COMPLETE` 뒤에만 선다.** 이 함수가 그 전칭의 유일한 자리이고 부르는 자리는 `0)` 하나다.
# `umask 077` 로 만들어 group·other 에 열지 않는다(갈래 디렉터리의 모드와 같은 축).
_stage_mark_complete() {
  local marker
  case "$STAGE" in
    notice) marker="$(_notice_complete_marker "$SELECTED")" ;;
    *) marker="$(_week_complete_marker "$SELECTED")" ;;
  esac
  ( umask 077 && : > "$marker" ) \
    || { _opening_cleanup; _die "완결 표식을 세우지 못했다: ${marker} — 다음 run 이 같은 주를 다시 돈다(표본은 못 박혀 있고 끝난 축은 건너뛰므로 틀 걷기 호출만 든다). 갈래 디렉터리의 소유·권한을 본다(runbook §15.1)" 3; }
  case "$STAGE" in
    notice) echo "opening-collection: 주 ${SELECTED} 의 공고 목록을 다 받았다(COMPLETE · 창 ${NOTICE_FROM}~${NOTICE_TO}) — 선행 표식을 세웠다(${marker}). 이 주의 선행은 다시 돌지 않는다" ;;
    *) echo "opening-collection: 주 ${SELECTED} 를 다 받았다(COMPLETE) — 완결 표식을 세웠다(${marker}). 같은 호출이 다음 성숙 주로 간다" ;;
  esac
}

_stage_exit_total_exhausted() {
  echo "opening-collection: ${STAGE_LABEL} 러너가 INCOMPLETE 로 끝났고 멈춤 사유가 **총 상한 소진**(TOTAL)이다 — 하루 상한과 달리 날이 바뀌어도 풀리지 않는다. 그 디렉터리의 누적 호출이 총 상한에 닿았고 다음 run 의 예산은 **같은 원장에서 seed** 되므로 매 run 이 즉시 멈춘다(주가 끝나지도, 다음 주로 가지도 않는다). 그 주의 틀이 처방보다 크거나 상한이 작다 — runbook §15.9 가 처방을 든다. 래퍼가 **9** 로 낸다(그 값만 경보 대상이다)" >&2
  _opening_cleanup
  exit 9
}

_stage_exit_blocked() {
  echo "opening-collection: ${STAGE_LABEL} 러너가 INCOMPLETE 로 끝났고 멈춤 사유가 **차단**(401·403)이다 — 쿼터 소진과 달리 날이 바뀌어도 풀리지 않는다. 서비스 키의 등록·자격을 본다(runbook §15.9). 래퍼가 **8** 로 낸다(그 값만 경보 대상이다 — 러너의 2 는 매일의 정상 결말이라 SuccessExitStatus 안에 있다)" >&2
  _opening_cleanup
  exit 8
}

# `2)` 가지의 앞 절반 — 차단·총 상한이면 **여기서** 나간다(그 둘은 돌아오지 않는다).
_stage_blocked_or_total() {
  if _stage_access_blocked; then _stage_exit_blocked; fi
  if _stage_total_budget_exhausted; then _stage_exit_total_exhausted; fi
}

_stage_report_incomplete() {
  case "$STAGE" in
    notice)
      # **선행이 완결되지 않으면 개찰을 돌지 않는다**(머리말 ⓑ) — 반쪽 목록 위에서 거르면 fail-open 이
      # 조용히 「거르지 않는 수집」을 만들어 하루 한도를 그대로 태운다.
      echo "opening-collection: 선행 공고 목록이 INCOMPLETE 로 끝났다 — 예산·쿼터로 그 창을 다 읽지 못했다. **개찰 수집을 돌지 않았다**(호출 0): 반쪽 목록 위에서 거르면 방법명이 없는 공고를 전부 상세로 부르므로 켠 뜻이 사라지고 한도만 탄다. 다음 run 이 그 창을 이어 읽는다(공고 목록은 notice 에 멱등이다). 매일 이 결말이면 --notice-calls-per-day·--notice-calls-total 을 본다(runbook §15.9)" ;;
    *)
      echo "opening-collection: 러너가 INCOMPLETE 로 끝났다 — 예산·쿼터로 그날 몫을 다 썼다. **매일의 정상 결말**이고 다음 run 이 같은 주를 이어 돈다(끝난 축은 다시 부르지 않는다)" ;;
  esac
  _opening_cleanup
}

_stage_report_already_running() {
  echo "opening-collection: ${STAGE_LABEL} 러너가 ALREADY_RUNNING 으로 끝났다 — 다른 프로세스가 실행 상태 디렉터리(${RUN_STATE_DIR})를 쥐고 있다. 호출 0. **래퍼의 잠금 둘을 지난 뒤**라 그 프로세스는 이 래퍼를 거치지 않은 실행이다(손으로 띄운 러너·컨테이너·승격 러너) — 그것을 찾는다. 래퍼의 전제 실패(3)와 겹치지 않게 **5** 로 낸다" >&2
  _opening_cleanup
}

_stage_report_unlockable() {
  echo "opening-collection: ${STAGE_LABEL} 러너가 UNLOCKABLE 로 끝났다 — 자물쇠를 **걸 수 없다**. 호출 0. 기다려도 풀리지 않는다 — 그 디렉터리의 경로·권한을 고친다(runbook §15 ①). 래퍼의 미룸(4)과 겹치지 않게 **6** 으로 낸다" >&2
  _opening_cleanup
}

_stage_report_failed() {
  echo "opening-collection: ${STAGE_LABEL} 러너가 FAILED(1)로 끝났다 — 예외이거나 기동 거부다(설정 미설정 · 범위 위반 · 미지 업종). 한 주의 **첫** 개찰 run 이 슬롯 절단으로 내는 1 은 자기 치유다(runbook §15.9)" >&2
  _opening_cleanup
}

_stage_report_unknown() {
  echo "opening-collection: ${STAGE_LABEL} 러너가 예상 밖의 종료 코드 ${1} 를 냈다 — 래퍼가 5·6·8·9 를 쓰므로 그대로 통과시키지 않는다. docker run 자신의 실패(125·126·127) · **일회 컨테이너가** 신호로 죽어 돌아온 128+n(137·143 — TimeoutStartSec 에 걸린 run 이 그 꼴이다) · 러너에 새로 생긴 코드가 여기 온다. **7** 로 낸다(SuccessExitStatus 밖이라 경보가 운다 — runbook §15 의 표)" >&2
  _opening_cleanup
}

# **가지는 한 줄씩이다** — `tools/prod-guards-check.sh` 의 종료 코드 등식이 `case` 본문의 **빈 줄이 아닌
# 줄 수**를 가지 수의 분모로 쓴다(여러 줄짜리 가지는 그 분모만 늘려 붉는다). 그래서 가지가 하는 일은
# 함수로 두고, 통과 갈래는 `exit "$rc"` 로 낸다 — 번역 값(5·6·7·8·9)과 러너 값(0~4)이 **문면에서도**
# 갈려 그 교집합 단언이 공허해지지 않는다.
#
# **`0)` 은 나가지 않는다**(M16/16A1b) — 표식을 세우고 **돌아온다**: 선행 뒤에는 개찰이 오고, 개찰 뒤에는
# 다음 성숙 주가 온다. 나가는 자리는 순회가 멈추는 곳이고 그 사유를 각각 한 줄로 적는다.
_dispatch_runner_exit() {
case "$rc" in
  0) _stage_mark_complete ;;
  1) _stage_report_failed; exit "$rc" ;;
  2) _stage_blocked_or_total; _stage_report_incomplete; exit "$rc" ;;
  3) _stage_report_already_running; exit 5 ;;
  4) _stage_report_unlockable; exit 6 ;;
  *) _stage_report_unknown "$rc"; exit 7 ;;
esac
}

# ── 쓴 몫을 잰다 — 못 읽으면 순회를 멈춘다(fail-closed) ───────────────────────
_opening_take_spend() { # <원장이 있는 디렉터리> <notice|opening>
  local spent
  if ! spent="$(_opening_pending_today "${1}/${OPENING_LEDGER_NAME}")"; then
    LEDGER_READABLE=no
    LEDGER_ERR="시도 원장을 읽지 못했다(${1}/${OPENING_LEDGER_NAME}) — 하루 몫을 잴 수 없다"
    return 0
  fi
  # **누적한다** — 하루 상한은 **호출 전체**에 걸린다(D-3 ⓒ). 주마다 `상한 − 그 주의 몫` 으로 다시
  # 세면 남은 몫이 주마다 되감겨 한도가 주 수만큼 늘어난다(그것이 이 넘기기가 막으려는 바로 그 꼴이다).
  # 각 주의 수는 **그 디렉터리의 오늘치**이므로 오늘 앞선 run 이 쓴 몫도 그 안에 든다.
  case "$2" in
    notice)
      NOTICE_SPENT_TODAY=$(( NOTICE_SPENT_TODAY + spent ))
      NOTICE_REMAIN=$(( NOTICE_CALLS_PER_DAY - NOTICE_SPENT_TODAY )) ;;
    *)
      OPENING_SPENT_TODAY=$(( OPENING_SPENT_TODAY + spent ))
      OPENING_REMAIN=$(( CALLS_PER_DAY - OPENING_SPENT_TODAY )) ;;
  esac
}

# ── 한 걸음 — 선행 공고 목록 ──────────────────────────────────────────────────
# `-v` 로 붙이는 원천은 **선행 갈래**의 그 주 자리다(개찰 자리와 섞지 않는다 — 섞으면 한 원장이 두
# 예산을 담고 러너의 범위 대조가 둘을 한 캠페인으로 본다).
_run_notice_stage() {
  STAGE=notice
  STAGE_LABEL="선행 공고 목록"
  STAGE_ONEOFF="$NOTICE_ONEOFF_NAME"
  _PROD_RUN_STATE_LEAF_LABEL="선행 주 디렉터리"
  _prod_run_state_prepare "$OPENING_NOTICE_BRANCH_DIR" "$SELECTED" || _die "$_PROD_RUN_STATE_ERR" 3
  RUN_STATE_DIR="$_PROD_RUN_STATE_DIR"
  _PROD_RUN_STATE_LEAF_LABEL="주 디렉터리"
  echo "opening-collection: 선행 공고 목록 — 주 ${SELECTED}(등록일시 창 ${NOTICE_FROM}~${NOTICE_TO} · 공고일 ${FROM}~${TO} 에 앞뒤 ${OPENING_NOTICE_WINDOW_SLACK_DAYS} 일) · 상한 ${NOTICE_REMAIN}/일 ${NOTICE_CALLS_TOTAL}/누적 · 실행 상태 ${RUN_STATE_DIR}${_now_note}"
  : > "$RUN_LOG"
  set +e
  "${COMPOSE[@]}" run --rm -T --no-deps --pull never --name "$NOTICE_ONEOFF_NAME" \
    -v "${RUN_STATE_DIR}:${OPENING_RUN_STATE_IN_CONTAINER}" \
    --env-from-file "$KONEPS_ABS" \
    -e SPRING_MAIN_WEB_APPLICATION_TYPE=none \
    app \
    --bidvector.collection.mode=once \
    --bidvector.collection.from="$NOTICE_FROM" \
    --bidvector.collection.to="$NOTICE_TO" \
    --bidvector.collection.categories="$CATEGORIES" \
    --bidvector.collection.calls-per-day="$NOTICE_REMAIN" \
    --bidvector.collection.calls-total="$NOTICE_CALLS_TOTAL" \
    --bidvector.collection.run-state-dir="$OPENING_RUN_STATE_IN_CONTAINER" 2>&1 | tee "$RUN_LOG"
  rc="${PIPESTATUS[0]}"
  set -e
  _dispatch_runner_exit
  _opening_take_spend "$RUN_STATE_DIR" notice
}

# ── 한 걸음 — 개찰 수집 ───────────────────────────────────────────────────────
# `-v` — 실행 상태 디렉터리를 host 에서 붙이는 **그 단계의 유일한 자리**. 원천은 래퍼가 지은 주 디렉터리,
# 대상은 고정 경로다. `--env-from-file` — 서비스 키를 컨테이너까지 넘기는 유일한 통로다.
# `bidvector.koneps.base-url`·`opening.*` 는 **주지 않는다** — 출하 기본값이 정본이고 되돌림은 그
# 속성 하나다(두 자리가 생기면 되돌림이 어느 자리를 고쳐야 하는지가 갈린다).
#
# `-T` — **의사 TTY 를 주지 않는다**(cr r2 A-R2-2). 위 `rc` 판독은 `$RUN_LOG` 의 멈춤 줄을 메시지
# 경계 앵커로 찾는데, Spring 의 기본 콘솔 패턴은 그 경계를 `%clr(:){faint}` 로 싣는다(실측:
# `spring-boot` jar 의 `logback/defaults.xml`). ANSI 가 켜지면 구분자 바이트가 이스케이프로 싸여
# `: ` 가 메시지 앞에 서지 않고 **판독이 한 줄도 맞추지 못한다** — `^` 앵커가 운영에서 조용했던 것과
# 같은 부류의 창이다. ANSI 판정 기본값은 `DETECT`(이 저장소에 끄는 설정이 없다)이고 TTY 가 그 입력이다.
# systemd 경로에는 TTY 가 없어 오늘도 맞지만, **손 실행 경로**는 운영자 터미널이라 붙는다. 그 입력을
# 아예 없애 「검사한 것 == 도는 것」을 두 경로에서 같게 만든다(`RUN_LOG` 의 `\r` 도 함께 사라진다).
#
# **거르기를 켜는 인자는 켜졌을 때만 실린다** — 꺼진 호출의 argv 가 앞 판과 **같아야** 한다(D-1).
# 그래서 배열로 짓는다(`=false` 를 싣는 길을 두지 않는다).
_run_opening_stage() {
  STAGE=opening
  STAGE_LABEL=개찰수집
  STAGE_ONEOFF="$ONEOFF_NAME"
  _prod_run_state_prepare "$OPENING_BRANCH_DIR" "$SELECTED" || _die "$_PROD_RUN_STATE_ERR" 3
  RUN_STATE_DIR="$_PROD_RUN_STATE_DIR"
  local prefilter_arg=()
  [ "$PREFILTER" = no ] || prefilter_arg=(--bidvector.opening-collection.detail-prefilter=true)
  echo "opening-collection: release ${rel} · 프로젝트 ${PROJ} · 주 ${SELECTED}(공고일 ${FROM}~${TO}) · 업종 ${CATEGORIES} · 표본 ${SAMPLE_SIZE} · seed ${SAMPLING_SEED} · 상한 ${OPENING_REMAIN}/일 ${CALLS_TOTAL}/누적 · 거르기 ${PREFILTER} · 마감 ${DEADLINE:+${TODAY} }${DEADLINE:-(없음 — 시간 판정 없음)}${DEADLINE:+ KST} · 실행 상태 ${RUN_STATE_DIR}${_now_note}"
  : > "$RUN_LOG"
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
    --bidvector.opening-collection.calls-per-day="$OPENING_REMAIN" \
    --bidvector.opening-collection.calls-total="$CALLS_TOTAL" \
    --bidvector.opening-collection.run-state-dir="$OPENING_RUN_STATE_IN_CONTAINER" \
    "${prefilter_arg[@]+"${prefilter_arg[@]}"}" 2>&1 | tee "$RUN_LOG"
  rc="${PIPESTATUS[0]}"
  set -e
  _dispatch_runner_exit
  _opening_take_spend "$RUN_STATE_DIR" opening
}

# ── 순회 — 상한이 닫을 때까지 ─────────────────────────────────────────────────
# 멈추는 사유: 성숙한 주 없음 · 시간 여유 없음 · **마감이 없어** 한 주만 · 시도 원장을 못 읽음 ·
# 남은 몫 0 · 러너가 0 이 아닌 값
# (그 자리는 `_dispatch_runner_exit` 이 나간다). **주마다 두 걸음**이고 선행은 표식이 없을 때만 돈다.
while :; do
  if ! _select_week; then
    if [ "$WEEKS_DONE" = 0 ]; then
      echo "opening-collection: ${RIPE_NONE}. 아무것도 부르지 않았다"
    else
      echo "opening-collection: ${RIPE_NONE}. 이 호출에서 ${WEEKS_DONE} 개 주를 받았다"
    fi
    _opening_cleanup
    exit 0
  fi
  # **주를 시작하기 전에** 잰다(설계 검토 ⓓ). 첫 주에서 걸리면 **미룸(4)** 이고(마감이 지난 뒤 뜬
  # 실행이 그 꼴이다 — 낮의 사슬과 잠금으로 부딪치는 것보다 하루치 한도를 잃는 쪽을 고른다), 둘째 주
  # 이후에서 걸리면 **exit 0** 이다(앞 주들을 받았으니 일은 했다).
  if ! _opening_time_left_for_week "$SELECTED"; then
    if [ "$WEEKS_DONE" = 0 ]; then
      echo "opening-collection: 시간 여유가 없어 **미룬다**(4) — ${_OPENING_TIME_ERR}. 아무것도 부르지 않았다. 다음 주기(KST 자정 뒤)가 이어 돈다${_now_note}" >&2
      _opening_cleanup
      exit 4
    fi
    echo "opening-collection: ${WEEKS_DONE} 개 주를 받고 멈춘다 — ${_OPENING_TIME_ERR}. 다음 주 ${SELECTED} 는 다음 주기가 받는다${_now_note}"
    _opening_cleanup
    exit 0
  fi
  # **남은 몫이 그 주를 받기에 모자라면 멈춘다** — 판정을 주 선택 **뒤로** 옮겼다(cr r1 LOW). 앞 판은
  # 루프 끝에서 「선행 몫 0」만 보고 멈췄는데, **다음 주의 선행 표식이 이미 있으면** 그 주는 선행 호출이
  # 필요 없다 — 그 자리에서 멈추면 받을 수 있었던 한 주를 잃는다. 「그 주에 선행이 필요한가」를 보는
  # 술어가 이미 있으므로 여기서 그것을 쓴다(시간 판정과 같은 술어·같은 자리).
  if [ "$OPENING_REMAIN" -le 0 ] || { _notice_stage_due "$SELECTED" && [ "$NOTICE_REMAIN" -le 0 ]; }; then
    echo "opening-collection: ${WEEKS_DONE} 개 주를 받고 멈춘다 — 하루 몫이 다음 주 ${SELECTED} 를 받기에 모자라다(남은 개찰 ${OPENING_REMAIN} · 남은 선행 ${NOTICE_REMAIN}). 다음 주기(KST 자정 뒤)가 이어 돈다"
    _opening_cleanup
    exit 0
  fi
  if _notice_stage_due "$SELECTED"; then _run_notice_stage; fi
  _run_opening_stage
  WEEKS_DONE=$(( WEEKS_DONE + 1 ))
  # 다음 순회는 **이 주의 다음 주**부터 훑는다(표식이 섰으므로 다시 훑어도 같은 답이지만, 훑는 수를
  # 주 수만큼 늘리지 않는다).
  SCAN_FROM="$(_week_next "$SELECTED")" || _die "다음 주 표기를 구하지 못했다(${SELECTED} 뒤)" 3
  # **순회는 마감과 함께만 선다**(vr r2 F-1). 마감이 없으면 시간 판정이 없고, 그 상태로 주를 이어 돌면
  # 래퍼가 **시간 상한 없이** 운영 잠금을 쥔 채 아침 사슬까지 갈 수 있다. 그래서 마감을 순회의 전제로
  # 둔다 — 그러면 「순회에는 언제나 시간 상한이 있다」가 열거가 아니라 **구성**으로 선다.
  #
  # 이 전제가 **꺼진 호출의 앞 판 거동을 되돌려 준다**(D-1): 깔려 있는 16A 판 `ExecStart` 에는 마감이
  # 없으므로 그 호출은 한 주로 끝난다 — 반입과 unit 교체 사이의 창에서 argv 도, 주 수도 앞 판과 같다.
  # 마감을 준 호출은 거르기를 껐더라도 순회한다(마감이 그 호출의 시간 상한을 선언한 것이다).
  if [ -z "$DEADLINE" ]; then
    echo "opening-collection: 주 ${SELECTED} 를 받고 끝낸다 — **마감이 없어** 다음 주로 가지 않는다(순회는 --deadline 과 함께만 선다: 시간 상한 없이 주를 이어 돌면 아침 사슬까지 잠금을 쥘 수 있다). 다음 주기가 다음 주를 받는다"
    _opening_cleanup
    exit 0
  fi
  if [ "$LEDGER_READABLE" != yes ]; then
    echo "opening-collection: ${WEEKS_DONE} 개 주를 받고 멈춘다 — ${LEDGER_ERR}. 하루 몫을 넘기지 못하면 다음 주가 그 상한을 **새로** 받아 하루 한도가 주 수만큼 늘어난다. 그래서 다음 주를 시작하지 않는다(앞 판과 같은 거동이다). 주 디렉터리의 소유·권한과 컨테이너가 그 파일에 주는 모드를 본다(runbook §15.5 ③)" >&2
    _opening_cleanup
    exit 0
  fi
done
