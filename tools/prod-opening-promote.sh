#!/usr/bin/env bash
# M16/16A — 운영 스택에서 **개찰 결과 승격 일회 러너**를 한 번 돌린다(runbook §15).
#
#     ./tools/prod-opening-promote.sh --env-file <운영 env> --state-dir <디렉터리> \
#         --run-state-root <host 절대 경로> --first-week <YYYY-Www> --maturity-lag <일> \
#         --promote-mem <크기> --heap <크기> [--project <이름>]
#
# 승격은 **이미 적재된 원문을 canonical `opening_result` 로 올린다** — 조달청을 부르지 않고(서비스 키
# env 를 요구하지 않는다) 원문·시도 원장에 쓰지 않는다. 실행 상태 디렉터리를 **읽고**(확정 표본과 시도
# 원장) 그 잠금 안에서만 돈다. 모양은 `tools/prod-opening-collection.sh` 와 같다 — 같은 compose 파일 셋 ·
# 같은 잠금 둘 · manifest 이미지 ID · 반입 트리 · 설정 통로 · 잔존·이름 충돌 · 신호 trap · 실행 상태
# 술어(`tools/prod-env.sh`).
#
# **수집 래퍼와 다른 것은 넷이다.**
#
# ① **주 디렉터리를 만들지 않는다 — 읽는다.** 없으면 전제 실패다(수집이 먼저다). 그래서 이 래퍼가
#    운영자의 root 아래에 새 자리를 만드는 길이 없다.
#
# ② **주를 고르는 기준이 「승격까지 끝났는가」다.** 수집 래퍼는 완결 표식(`<주>.complete`)으로 자기
#    진도를 적고, 이 래퍼는 **둘째 표식**(`<주>.promoted`)으로 자기 진도를 적는다. 고르는 것은 「성숙한
#    주 가운데 승격 표식이 없는 가장 이른 주」다. 그 결과:
#    - 수집이 아직 그 주를 돌고 있으면(완결 표식 없음) **매일 같은 주를 다시 승격한다** — 그날 받은
#      만큼 canonical 에 올리고, 이미 올라간 행은 `skippedUnchanged` 다(멱등).
#    - 수집이 그 주를 끝낸 날에도 **그 주를 한 번 더** 승격한다(마지막 날의 행이 있다). 그 run 이 0 으로
#      끝나면 승격 표식이 서고 다음 run 은 다음 주로 간다.
#    **시계를 쓰지 않는 사유**: 「오늘 수집이 만진 주」를 표식의 mtime 으로 고르면 승격 타이머를 한 번
#    놓친 날에 그 주의 마지막 승격이 영구히 빠진다(수집은 이미 다음 주로 갔다). 두 표식의 **차집합**은
#    그 구멍이 없고 스스로 따라잡는다.
#
# ③ **메모리를 이 한 호출에만 덮는다.** 승격의 읽기 어댑터는 **확정 표본의 적격 행**을 공고별 지도에
#    올린다(M16/16A 계약 갱신 ① — 그 전에는 **보존 창 안의 전부**였고, 주기 운영에서 하루 약 12 만
#    행씩 늘어 host 메모리를 몇 주 안에 넘었다). 한정이 질의로 내려간 뒤로 그 축은 **주 하나 크기**로
#    묶인다 — 16A 예행 실측: 표본 4,191 공고에서 GC 뒤 최대 사용 힙 **1,310 MB**(표본 24,000 에서는
#    6,971 MB — 거의 선형이다). 운영 app 서비스의 `mem_limit` 은 2 GiB 이고 일회 컨테이너가 그것을
#    물려받으므로(16A0 실측) 주 하나도 그 한도 **안에서는 서지 않는다**: 한도 2 GiB 의 기본 힙은
#    512 MiB 이고 그 아래에서 주 하나가 `OutOfMemoryError` 다(실측). 그래서 **그 호출에만** host 셸
#    env 로 한도를 올린다(16A0 선례 — 셸 env 가 compose 의 `--env-file` 보간을 이긴다).
#
# ④ **`-XX:+ExitOnOutOfMemoryError` 를 주지 않는다**(16A 예행 실측). 그 플래그가 켜진 JVM 은 OOM 에서
#    **종료 코드 3** 으로 죽고, 3 은 러너의 `ALREADY_RUNNING` 자리다 — 아래 번역이 그것을 `5`(「남이
#    디렉터리를 쥐었다」)로 바꿔 **진단을 정확히 틀리게** 만든다. 플래그가 없으면 OOM 이 러너의 실패
#    경로를 지나 `1`(FAILED)로 오고, 그 값은 경보 대상이며 문면이 사유를 말한다.
#
# ⑤ **재승격 갈래가 있다**(M16/16A2 · verifier F-1). 낙찰 목록 갈래(`tools/prod-award-collection.sh`)는
#    개찰 완결 표식이 선 **뒤에** 그 주를 걷으므로, 그 원문이 적재되는 시각에는 관련 공고일 주가 이미
#    `.promoted` 다 — 평시 갈래는 마감한 주를 다시 읽지 않아 **낙찰 원문이 canonical 에 한 행도 올라가지
#    않았다**(모의로 재현: 개찰 캠페인 속도 세 판에서 전부 0). `--repromote` 가 그 주들을 **한 번 더**
#    올리는 갈래를 고른다.
#    - 고르는 것은 「`<주>.promoted` 가 있고 `<주>.award-promoted` 가 **없으며** 그 주를 덮는 낙찰 주
#      `W..W+k` 의 `award-list/<X>.complete` 가 **전부** 선 가장 이른 주」다. k 는 `--award-cover-weeks`
#      이고 하한·기본이 5 다(16A 성숙 실측: 용역 p95 **29 일** ≈ 4.14 주 — 그보다 작은 k 는 늦게
#      개찰된 공고의 낙찰 칸을 조용히 빠뜨린다).
#    - **평시 갈래는 낙찰 갈래의 상태를 읽지 않는다.** 표본 시계를 낙찰 계정에 묶지 않는 것이 그 결정이고
#      (낙찰 쪽이 막혀도 개찰 승격은 선다), 아래 `award-list` 를 보는 자리는 **재승격 선택 함수 안에만**
#      있다(가드가 그 둘을 함께 잰다 — 평시 선택이 낙찰 표식 네 상태에서 같은 답을 내는가).
#    - **주마다 한 번이다**(반복 재방문을 두지 않는다). 그 뒤에 확정된 낙찰자는 놓친다 —
#      `OPEN-16A2-AWARD-WINNER-MATURITY` 가 그 사실을 든다.
#    - 러너·종료 코드·잠금·메모리 상한·argv 는 평시와 **같다**(사본을 두지 않는다). 갈리는 것은 주 선택과
#      세우는 표식 하나다. **별 timer 로 15:30 KST** 에 돈다(runbook §16.9 — 낙찰 수집의 최악 종료
#      15:05 뒤이고 아침 사슬·백업과 겹치지 않는다).
#
# 종료 코드 — 수집 래퍼의 표와 같다(`8` 은 없다 — 이 갈래는 원천을 부르지 않으므로 차단이 서지 않는다).
#
#   0 `COMPLETE` — 승격이 끝났다. 그 주가 **수집까지 완결**이면 이 run 이 승격 표식을 세운다
#   1 `FAILED` — 러너 예외·기동 거부. **cgroup 밖 OOM 도 여기 온다**(위 ④)
#   2 `INCOMPLETE` — 확정 표본이 없다(`SAMPLE_NOT_CONFIRMED` — 쓰기 0). 수집이 먼저다. 정상 결말
#   3 이 스크립트의 전제 실패
#   4 **미뤘다**(잠금 경합 — 수집이 아직 돌고 있으면 여기로 온다. 설계된 정상)
#   5 러너 `ALREADY_RUNNING`(옛 3) — 래퍼를 거치지 않은 실행이 그 디렉터리를 쥐었다
#   6 러너 `UNLOCKABLE`(옛 4) — 자물쇠를 걸 수 없다
#   7 **모르는 코드** — 러너의 다섯 밖(`137` 이면 cgroup OOM 이 가장 흔하다 → `--promote-mem` 를 올린다)
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"
# shellcheck source=tools/prod-env.sh
. "$REPO_ROOT/tools/prod-env.sh"

_die() { echo "prod-opening-promote: $1" >&2; exit "${2:-3}"; }
_need() { [ "$#" -ge 2 ] || _die "$1 에 값이 없다 — 플래그 뒤에 값을 둔다" 3; }

OPENING_RUN_STATE_IN_CONTAINER=/var/lib/bidvector-run-state
OPENING_BRANCH_DIR=opening
OPENING_FIRST_ALLOWED_MONDAY=2026-10-05
OPENING_MATURITY_LAG_MIN=14
OPENING_WEEK_SCAN_MAX=520
# **재승격이 읽는 낙찰 갈래의 자리**(M16/16A2) — 이름은 `tools/prod-env.sh` 의 갈래 배열에 등재돼 있다.
# 이 래퍼는 그 아래에 아무것도 만들지 않고 **표식을 읽기만** 한다.
OPENING_AWARD_BRANCH_DIR=award-list
# 덮는 낙찰 주 수의 하한·기본(머리말 ⑤) — 16A 성숙 실측(용역 p95 29 일)에서 온다.
OPENING_AWARD_COVER_MIN=5
# **상한**(verifier r2 R2-4) — 큰 k 는 「더 안전」이 아니다. 재승격은 `W..W+k` 가 **전부** 완결인 뒤에만
# 돌므로 k 가 커질수록 **아무것도 올리지 않는 날이 길어지고**, 그 무작동은 매일 `exit 0` 이라 경보가
# 울지 않는다(문면만 사유를 말한다). 더 센 쪽도 있다: 승격의 읽기는 **보존 창** 안의 원문만 보므로
# (`inserted_at >= ?`) 재승격이 그 창보다 늦게 오면 그 주의 낙찰 원문이 **영구히** 빠진다. 26 주는
# 보존 창(1년 = 약 52 주)의 절반이고 그 절반이 수집 지연의 여유다.
OPENING_AWARD_COVER_MAX=26
# host 여력 문턱의 여유분(16A0 선례) — 문턱은 상수가 아니라 **이 run 이 요구하는 한도의 함수**다.
# 이 host 의 기록된 사고가 「earlyoom 이 java 를 먼저 죽인다」이고 전역 규율이 그 사유로 있다.
OPENING_HOST_HEADROOM_MB=2048
OPENING_HOST_SWAPFREE_MIN_MB=2000

ENVF="" STATE="" PROJECT="" RUN_STATE_ROOT=""
FIRST_WEEK="" MATURITY_LAG="" PROMOTE_MEM="" HEAP=""
REPROMOTE=no AWARD_COVER_WEEKS="" AWARD_COVER_GIVEN=no
while [ "$#" -gt 0 ]; do
  case "$1" in
    --env-file) _need "$@"; ENVF="$2"; shift 2 ;;
    --state-dir) _need "$@"; STATE="$2"; shift 2 ;;
    --project) _need "$@"; PROJECT="$2"; shift 2 ;;
    --run-state-root) _need "$@"; RUN_STATE_ROOT="$2"; shift 2 ;;
    --first-week) _need "$@"; FIRST_WEEK="$2"; shift 2 ;;
    --maturity-lag) _need "$@"; MATURITY_LAG="$2"; shift 2 ;;
    --promote-mem) _need "$@"; PROMOTE_MEM="$2"; shift 2 ;;
    --heap) _need "$@"; HEAP="$2"; shift 2 ;;
    # **값 없는 플래그다**(수집 래퍼의 `--detail-prefilter` 와 같은 사유) — 「켜는 값」과 「끄는 값」 두
    # 꼴이 생기면 unit 문면에서 둘이 섞인다. 이 플래그가 없는 호출은 평시 갈래이고 argv 가 앞 판과 같다.
    --repromote) REPROMOTE=yes; shift ;;
    --award-cover-weeks) _need "$@"; AWARD_COVER_GIVEN=yes; AWARD_COVER_WEEKS="$2"; shift 2 ;;
    *) _die "알 수 없는 인자: $1" 3 ;;
  esac
done
_usage="사용법: $0 --env-file <운영 env> --state-dir <dir> --run-state-root <host 절대 경로> --first-week <YYYY-Www> --maturity-lag <일> --promote-mem <크기> --heap <크기> [--project <이름>] [--repromote [--award-cover-weeks <주>]]"
[ -n "$ENVF" ] && [ -n "$STATE" ] && [ -n "$RUN_STATE_ROOT" ] && [ -n "$FIRST_WEEK" ] \
  && [ -n "$MATURITY_LAG" ] && [ -n "$PROMOTE_MEM" ] && [ -n "$HEAP" ] || _die "$_usage" 3

# `<수>g`·`<수>m` 을 MB 로 — host 문턱을 상수로 두지 않기 위해서다(16A0 선례와 같은 사유).
# **두 값의 꼴을 같은 자리에서 묶는다**: 한쪽만 묶으면 다른 쪽의 오타가 JVM 의 불투명한 기동 실패가 된다.
_mem_mb() {
  local v="$1"
  case "$v" in
    *g | *G) [[ "${v%[gG]}" =~ ^[1-9][0-9]{0,3}$ ]] || return 1; echo $(( ${v%[gG]} * 1024 )) ;;
    *m | *M) [[ "${v%[mM]}" =~ ^[1-9][0-9]{0,6}$ ]] || return 1; echo "${v%[mM]}" ;;
    *) return 1 ;;
  esac
}
PROMOTE_MEM_MB="$(_mem_mb "$PROMOTE_MEM")" \
  || _die "--promote-mem 의 꼴을 모른다(<수>g 또는 <수>m): ${PROMOTE_MEM}" 3
HEAP_MB="$(_mem_mb "$HEAP")" || _die "--heap 의 꼴을 모른다(<수>g 또는 <수>m): ${HEAP}" 3
# **한도는 힙보다 커야 한다**(16A0 실측): `-Xmx` 를 올려도 cgroup 이 그 한도에서 **커널 SIGKILL** 로
# 죽이며 그것은 Java `OutOfMemoryError` 가 아니라 137 이다(위 머리말 ④ 와 다른 축이다).
# 값은 힙 + JVM 부대 비용(메타스페이스·코드 캐시·GC·스택·네이티브 버퍼)이다.
[ "$PROMOTE_MEM_MB" -gt "$HEAP_MB" ] \
  || _die "--promote-mem(${PROMOTE_MEM} = ${PROMOTE_MEM_MB}MB) 가 --heap(${HEAP} = ${HEAP_MB}MB) 보다 크지 않다 — cgroup 한도가 힙보다 작거나 같으면 JVM 이 OutOfMemoryError 가 아니라 커널 SIGKILL(137)로 죽고 그 종료는 러너의 어느 코드도 아니다(runbook §15)" 3

[[ "$MATURITY_LAG" =~ ^[0-9]{1,3}$ ]] || _die "--maturity-lag 는 정수(일)다: ${MATURITY_LAG}" 3
[ "$MATURITY_LAG" -ge "$OPENING_MATURITY_LAG_MIN" ] \
  || _die "--maturity-lag 가 하한보다 작다(${MATURITY_LAG} < ${OPENING_MATURITY_LAG_MIN}) — 수집 래퍼와 **같은 하한**이어야 두 래퍼가 같은 주를 본다(runbook §15)" 3
[ -r "$ENVF" ] || _die "운영 env 파일을 읽지 못했다: $ENVF" 3

# ── 재승격 인자(M16/16A2) ─────────────────────────────────────────────────────
# **덮는 주 수는 재승격 갈래에서만 뜻이 있다.** 평시 호출에 그 값이 실리면 두 문면이 조용히 갈리므로
# (unit 을 베낀 운영자가 `--repromote` 만 지우는 꼴) **거절**한다.
if [ "$REPROMOTE" = no ] && [ "$AWARD_COVER_GIVEN" = yes ]; then
  _die "--award-cover-weeks 는 --repromote 를 준 호출에서만 뜻이 있다 — 평시 승격은 낙찰 갈래의 상태를 읽지 않는다(표본 시계를 그쪽에 묶지 않는 결정이다). 둘을 함께 주거나 둘 다 빼라(runbook §16.9)" 3
fi
if [ "$REPROMOTE" = yes ]; then
  # **기본값은 「주지 않았을 때」만 선다** — 빈 값으로 준 호출은 아래 모양 검사가 끊는다(`:-` 로 두면
  # `--award-cover-weeks ''` 가 조용히 하한으로 떨어져 unit 문면의 빈 칸이 드러나지 않는다).
  if [ "$AWARD_COVER_GIVEN" = no ]; then AWARD_COVER_WEEKS="$OPENING_AWARD_COVER_MIN"; fi
  [[ "$AWARD_COVER_WEEKS" =~ ^[0-9]{1,2}$ ]] \
    || _die "--award-cover-weeks 는 정수(주)다: ${AWARD_COVER_WEEKS}" 3
  [ "$AWARD_COVER_WEEKS" -ge "$OPENING_AWARD_COVER_MIN" ] \
    || _die "--award-cover-weeks 가 하한보다 작다(${AWARD_COVER_WEEKS} < ${OPENING_AWARD_COVER_MIN}) — 16A 성숙 실측에서 용역의 개찰 지연 p95 가 29 일(약 4.14 주)이다. 그보다 작은 k 는 늦게 개찰된 공고의 낙찰 칸을 **조용히** 빠뜨린다(그 결측은 계수에 드러나지 않는다)" 3
  # **상한도 있다**(R2-4) — 위 상수의 주석이 사유다. 큰 값은 「더 안전」이 아니라 **무작동**이다.
  [ "$AWARD_COVER_WEEKS" -le "$OPENING_AWARD_COVER_MAX" ] \
    || _die "--award-cover-weeks 가 상한보다 크다(${AWARD_COVER_WEEKS} > ${OPENING_AWARD_COVER_MAX}) — 재승격은 덮는 주가 **전부** 완결인 뒤에만 돌므로 큰 k 는 매일 'exit 0 · 아직 미완이다' 로 끝나는 **조용한 무작동**이고, 승격의 읽기가 보존 창 안의 원문만 보므로 그 창을 넘기면 그 주의 낙찰 원문이 영구히 빠진다. 처방 값은 5 다(runbook §16.9)" 3
fi

# ── 주 표기와 날짜 — 수집 래퍼와 **같은 유도**다 ──────────────────────────────
# 1월 4일이 언제나 ISO 1주라는 성질 + 왕복 검증(`%G-W%V`). 사유는 수집 래퍼의 같은 절에 있다.
_week_shape_ok() { [[ "$1" =~ ^[0-9]{4}-W(0[1-9]|[1-4][0-9]|5[0-3])$ ]]; }

_week_monday() {
  local week="$1" year="${1%%-W*}" num="${1##*-W}" jan4 w1 mon
  jan4="$(TZ=Asia/Seoul date -d "${year}-01-04" +%F 2>/dev/null)" || return 0
  [ -n "$jan4" ] || return 0
  w1="$(TZ=Asia/Seoul date -d "${jan4} -$(( $(TZ=Asia/Seoul date -d "$jan4" +%u) - 1 )) days" +%F 2>/dev/null)" || return 0
  mon="$(TZ=Asia/Seoul date -d "${w1} +$(( (10#${num} - 1) * 7 )) days" +%F 2>/dev/null)" || return 0
  [ "$(TZ=Asia/Seoul date -d "$mon" '+%G-W%V' 2>/dev/null)" = "$week" ] || return 0
  printf '%s' "$mon"
}

_week_next() {
  local mon
  mon="$(_week_monday "$1")"
  [ -n "$mon" ] || return 1
  TZ=Asia/Seoul date -d "${mon} +7 days" '+%G-W%V'
}

_week_shape_ok "$FIRST_WEEK" || _die "--first-week 는 ISO 주 표기다(예: 2026-W41): ${FIRST_WEEK}" 3
FIRST_MONDAY="$(_week_monday "$FIRST_WEEK")"
[ -n "$FIRST_MONDAY" ] || _die "--first-week 가 그 해에 없는 주다(${FIRST_WEEK})" 3
[[ "$FIRST_MONDAY" > "$OPENING_FIRST_ALLOWED_MONDAY" || "$FIRST_MONDAY" = "$OPENING_FIRST_ALLOWED_MONDAY" ]] \
  || _die "--first-week 가 6G 창과 겹친다(${FIRST_WEEK} 월요일 ${FIRST_MONDAY} < ${OPENING_FIRST_ALLOWED_MONDAY}) — 수집 래퍼와 같은 거부다(OPEN-16A-6G-WINDOW-TOPUP)" 3

TODAY="$(TZ=Asia/Seoul date +%F)" || _die "오늘(KST)을 읽지 못했다" 3

# ── 실행 상태 자리 ────────────────────────────────────────────────────────────
_PROD_RUN_STATE_LEAF_LABEL="주 디렉터리"
_PROD_RUN_STATE_RUNBOOK_SETUP="runbook §15.1"
_PROD_RUN_STATE_RUNBOOK_ARG="runbook §15 ①"
# 갈래 이름 배열과 이 거부는 `tools/prod-env.sh` 가 한 벌로 갖는다(사본 둘을 두지 않는다) — 원문과
# **실경로** 두 겹으로 본다(vr r1 F3: `…/opening/.` 과 심링크가 원문 basename 을 통과했다).
# **순서가 뜻을 갖는다**(cr r2 A-R2-5): 실경로를 푸는 것은 앞 줄 하나이고, 갈래 거부는 그것을 **받는다** —
# 두 번 풀면 그 사이에 심링크가 바뀌는 창이 생긴다.
_prod_run_state_root_ok "$RUN_STATE_ROOT" || _die "$_PROD_RUN_STATE_ERR" 3
_prod_run_state_root_not_branch "$RUN_STATE_ROOT" "$_PROD_RUN_STATE_ABS" || _die "$_PROD_RUN_STATE_ERR" 3

OPENING_BRANCH_ABS="${_PROD_RUN_STATE_ABS}/${OPENING_BRANCH_DIR}"
_week_complete_marker() { printf '%s/%s.complete' "$OPENING_BRANCH_ABS" "$1"; }
_week_promoted_marker() { printf '%s/%s.promoted' "$OPENING_BRANCH_ABS" "$1"; }
# **재승격의 표식 둘**(M16/16A2) — 셋째 접미(`.award-promoted`)는 이 갈래의 진도이고, 낙찰 완결 표식은
# **남의 갈래**에서 읽기만 한다. `award-list` 를 입에 담는 자리는 이 두 줄과 아래 선택 함수 **안**뿐이다
# (가드가 그 전칭을 함수 본문 추출로 잰다 — 평시 갈래가 낙찰 상태를 읽지 않는다는 뜻이다).
_award_promoted_marker() { printf '%s/%s.award-promoted' "$OPENING_BRANCH_ABS" "$1"; }
_award_complete_marker() { printf '%s/%s/%s.complete' "$_PROD_RUN_STATE_ABS" "$OPENING_AWARD_BRANCH_DIR" "$1"; }

# 재승격의 주 선택 — 「평시가 마감했고 이 갈래가 아직 올리지 않았으며 덮는 낙찰 주가 전부 완결인 가장
# 이른 주」. 고를 주가 없으면 **exit 0 · 러너 호출 0 회**다(이 함수는 잠금·release 문맥 **앞**에서 돈다).
_repromote_select_week() {
  local week="$FIRST_WEEK" scanned=0 mon cover missing last
  while [ "$scanned" -lt "$OPENING_WEEK_SCAN_MAX" ]; do
    scanned=$(( scanned + 1 ))
    mon="$(_week_monday "$week")"
    [ -n "$mon" ] || _die "주 표기에서 월요일을 구하지 못했다: ${week}" 3
    # **평시를 앞서지 않는다** — 주는 시간 순이고 평시 표식은 앞가지이므로 여기서 멈추면 뒤의 주도 전부
    # 미마감이다.
    if [ ! -e "$(_week_promoted_marker "$week")" ]; then
      echo "opening-promote: 재승격할 주가 없다 — 평시 승격이 아직 주 ${week} 를 마감하지 않았다(그 주의 .promoted 표식이 없다). 아무것도 쓰지 않았다"
      exit 0
    fi
    if [ -e "$(_award_promoted_marker "$week")" ]; then
      week="$(_week_next "$week")" || _die "다음 주 표기를 구하지 못했다(${week} 뒤)" 3
      continue
    fi
    # 덮는 낙찰 주 `W..W+k` 가 전부 완결인가 — 하나라도 미완이면 고르지 않는다(덜 덮은 채 한 번만 올리면
    # 늦게 개찰된 공고의 낙찰 칸이 영구히 빠진다).
    missing=""
    cover="$week"
    last="$week"
    for _ in $(seq 0 "$AWARD_COVER_WEEKS"); do
      if [ ! -e "$(_award_complete_marker "$cover")" ]; then missing="$cover"; break; fi
      last="$cover"
      cover="$(_week_next "$cover")" || _die "다음 주 표기를 구하지 못했다(${cover} 뒤)" 3
    done
    if [ -n "$missing" ]; then
      echo "opening-promote: 재승격할 주가 없다 — 주 ${week} 를 덮는 낙찰 주 가운데 ${missing} 가 아직 미완이다(k=${AWARD_COVER_WEEKS} · 그 주의 낙찰 완결 표식이 없다). 낙찰 수집이 그 주에 닿으면 선다. 아무것도 쓰지 않았다"
      exit 0
    fi
    SELECTED="$week"
    echo "opening-promote: **재승격** 주 ${SELECTED} — 덮는 낙찰 주 ${week}..${last} 가 전부 완결이다(k=${AWARD_COVER_WEEKS}). 이 주의 낙찰 원문을 canonical 로 올린다(평시 마감 뒤 한 번이다)"
    return 0
  done
  _die "주를 ${OPENING_WEEK_SCAN_MAX} 개 훑고도 고르지 못했다(시작 ${FIRST_WEEK}) — 재승격 표식이 손으로 쌓였는지 본다(${OPENING_BRANCH_ABS})" 3
}

# ── 주 선택 ───────────────────────────────────────────────────────────────────
# 재승격 갈래는 **다른 술어**로 고른다(머리말 ⑤). 평시 갈래의 줄은 아래 `else` 안에 **그대로** 있다 —
# 이 분기는 그 줄들을 감싸기만 하고 한 글자도 바꾸지 않는다.
if [ "$REPROMOTE" = yes ]; then
  _repromote_select_week
else
# ── 평시 — 성숙한 주 가운데 **승격 표식이 없는** 가장 이른 주 ──────────────────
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
    echo "opening-promote: 승격할 주가 없다 — 승격 표식이 없는 가장 이른 주 ${WEEK}(일요일 ${_sun})의 성숙 기준일은 ${_ripe} 이고 오늘은 ${TODAY} 다(L=${MATURITY_LAG}). 아무것도 쓰지 않았다"
    exit 0
  fi
  if [ -e "$(_week_promoted_marker "$WEEK")" ]; then
    WEEK="$(_week_next "$WEEK")" || _die "다음 주 표기를 구하지 못했다(${WEEK} 뒤)" 3
    continue
  fi
  SELECTED="$WEEK"
  break
done
[ -n "$SELECTED" ] \
  || _die "주를 ${OPENING_WEEK_SCAN_MAX} 개 훑고도 고르지 못했다(시작 ${FIRST_WEEK}) — 승격 표식이 손으로 쌓였는지 본다(${OPENING_BRANCH_ABS})" 3
unset _mon _sun _ripe _scanned
fi

_prod_jvm_env_log_free || _die "${_PROD_HTTPCLIENT_LOG_ERR}(runbook §15)" 3
_prod_compose_version_ok || _die "$_PROD_COMPOSE_VER_ERR" 3

_deferred_or_precondition() { [ -n "${_PROD_LOCK_BUSY:-}" ] && echo 4 || echo 3; }
PROJ_FOR_LOCK="${PROJECT:-$BIDVECTOR_PROD_PROJECT}"
_prod_project_lock "$PROJ_FOR_LOCK" || _die "$_PROD_LOCK_ERR" "$(_deferred_or_precondition)"
_prod_lock "$STATE/.lock" "이 상태 디렉터리" || _die "$_PROD_LOCK_ERR" "$(_deferred_or_precondition)"

rel="$(cat "$STATE/current" 2>/dev/null || true)"
[ -n "$rel" ] || _die "반입 기록이 없다($STATE/current) — 반입 전에는 승격할 스택이 없다" 3
_prod_valid_tag "$rel" \
  || _die "반입 기록이 release 태그 모양이 아니다($STATE/current) — 손상됐다. 반입 기록을 먼저 본다" 3

pending="$(cat "$STATE/pending" 2>/dev/null || true)"
if [ -n "$pending" ] && [ "$pending" != "$rel" ]; then
  _die "끝나지 않은 반입이 있다(pending=${pending} · current=${rel}) — 먼저 되돌리거나 반입을 마친다" 3
fi

MAN="$STATE/releases/${rel}.manifest"
[ -r "$MAN" ] || _die "release manifest 가 없다: ${rel}(${MAN}) — 반입 기록과 release 기록이 어긋났다" 3
_prod_images_match "$MAN" "$rel" || _die "${_PROD_IMAGE_ERR} — 승격하지 않는다" 3
_prod_git_sha_match "$MAN" || _die "${_PROD_GIT_SHA_ERR} — 승격하지 않는다" 3

COMPOSE=("${BIDVECTOR_PROD_COMPOSE[@]}" --env-file "$ENVF")
[ -z "$PROJECT" ] || COMPOSE+=(-p "$PROJECT")
export BIDVECTOR_RELEASE_TAG="$rel"

# **검사한 것 == 도는 것**(16A0 cr N-6). 승격은 `BIDVECTOR_APP_MEM_LIMIT` 를 더해 돌므로, 그 env 를
# 함께 준 해석에서도 **설정 표면이 같은지** 본다. 그 변수는 `mem_limit` 만 건드리고 app 의 env 키
# 집합을 바꾸지 않는다 — 그 사실을 단언하는 자리가 이 둘째 해석이다.
cfg="$("${COMPOSE[@]}" config --format json 2>/dev/null)" || _die "운영 compose 를 해석하지 못했다" 3
_prod_config_surface_ok "$cfg" || _die "${_PROD_SURFACE_ERR} — 승격하지 않는다" 3
cfg_run="$(BIDVECTOR_APP_MEM_LIMIT="$PROMOTE_MEM" "${COMPOSE[@]}" config --format json 2>/dev/null)" \
  || _die "메모리 한도를 덮은 운영 compose 를 해석하지 못했다" 3
_prod_config_surface_ok "$cfg_run" \
  || _die "${_PROD_SURFACE_ERR} — 메모리 한도를 덮은 해석에서 설정 표면이 달라졌다(그 env 는 mem_limit 만 건드려야 한다). 승격하지 않는다" 3
PROJ="$(printf '%s' "$cfg" | jq -r .name)"
[ -n "$PROJ" ] && [ "$PROJ" != null ] || _die "해석된 compose 프로젝트 이름을 읽지 못했다" 3
[ "$PROJ" = "$PROJ_FOR_LOCK" ] \
  || _die "해석된 프로젝트 이름이 잠금을 잡은 이름과 다르다: ${PROJ} ≠ ${PROJ_FOR_LOCK}" 3

_prod_oneoff_residue "$PROJ" || _die "${_PROD_ONEOFF_ERR}" 3

ONEOFF_NAME="${PROJ}-app-run-opening-promote"
clash="$(docker ps -aq --filter "name=^${ONEOFF_NAME}$" 2>/dev/null)" \
  || _die "일회 컨테이너 이름 충돌을 세지 못했다(docker ps 실패) — 판정 불가" 3
[ -z "$clash" ] \
  || _die "일회 컨테이너 이름 ${ONEOFF_NAME} 를 이미 다른 컨테이너가 쓰고 있다 — 'docker ps -a --filter name=^${ONEOFF_NAME}\$' 로 보고 치운 뒤 다시" 3

# **host 여력은 마지막 전제다 — 자리를 잡은 뒤에 잰다**(16A0 선례의 사유: 문턱이 그 한도의 함수다).
#
# **읽는 자리를 인자로 뺀다**(vr r1 F2). 앞 판은 `/proc/meminfo` 를 축어로 읽어 **가드가 host 상태에 따라
# 붉었다** — 다른 레인의 빌드가 메모리를 쓰는 동안 acceptance 가 `3`(또는 판정 불가 `2`)을 냈고, 그
# 술어의 **거절 갈래를 재는 단언도 없었다**(문턱을 0 으로 바꾸는 변이가 초록이었다). 게이트가 host 에
# 따라 답을 바꾸는 것은 게이트 결함이다. 기본값은 그대로 `/proc/meminfo` 이고 운영 거동은 바뀌지 않는다.
BIDVECTOR_MEMINFO="${BIDVECTOR_MEMINFO:-/proc/meminfo}"
[ -r "$BIDVECTOR_MEMINFO" ] \
  || _die "메모리 정보를 읽지 못했다: ${BIDVECTOR_MEMINFO} — host 여력을 판정할 수 없다" 3
_avail_mb="$(awk '/^MemAvailable:/ {print int($2/1024)}' "$BIDVECTOR_MEMINFO")"
_swapfree_mb="$(awk '/^SwapFree:/ {print int($2/1024)}' "$BIDVECTOR_MEMINFO")"
_floor_mb=$(( PROMOTE_MEM_MB + OPENING_HOST_HEADROOM_MB ))
[ "${_avail_mb:-0}" -ge "$_floor_mb" ] \
  || _die "available 메모리가 ${_floor_mb}MB 미만이다(${_avail_mb}MB) — 이 run 은 컨테이너 한도 ${PROMOTE_MEM} 를 쓴다. 이 host 는 earlyoom 이 java 를 먼저 죽인 기록이 있다. 기다린 뒤 다시(runbook §15.9)" 3
[ "${_swapfree_mb:-0}" -ge "$OPENING_HOST_SWAPFREE_MIN_MB" ] \
  || _die "swap 여유가 ${OPENING_HOST_SWAPFREE_MIN_MB}MB 미만이다(${_swapfree_mb}MB) — 기다린 뒤 다시(runbook §15.9)" 3
unset _avail_mb _swapfree_mb _floor_mb

# **만들지 않는다 — 수집이 먼저다.** 이 거절이 「이 래퍼는 운영자의 root 아래에 자리를 만들지 않는다」의
# 전칭을 세운다.
#
# **자리가 잠금 뒤인 사유**(측정으로 정했다): 수집 래퍼는 주 디렉터리를 **마지막 전제**로 만든다. 이
# 검사가 잠금 앞에 있으면 「수집이 잠금을 쥐었고 아직 그 자리를 만들지 않은」 창에서 이 래퍼가 `3`
# (고쳐야 한다 · 경보)으로 끝난다 — 사실은 `4`(기다리면 풀린다 · 경보 아님)인 꼴이다. 잠금을 쥔 뒤로
# 옮기면 수집이 도는 동안은 언제나 미룸이고, 이 검사가 보는 자리는 그 사이에 움직이지 않는다.
WEEK_DIR_RAW="${OPENING_BRANCH_ABS}/${SELECTED}"
[ -d "$WEEK_DIR_RAW" ] \
  || _die "주 디렉터리가 없다: ${WEEK_DIR_RAW} — 승격은 수집이 남긴 실행 상태를 읽는다. 그 주의 수집을 먼저 돌린다(runbook §15.2). **만들지 않는다**: 빈 디렉터리를 만들면 러너가 확정 표본 부재로 끝나고 그 결말이 「수집이 아직 안 돌았다」와 구별되지 않는다" 3

# **이미 있는 자리의 모양만 잰다** — 위 `-d` 가 존재를 이미 요구했으므로 `mkdir -p` 는 아무것도 만들지
# 않는다. 재는 것은 심링크·모드·gid 등식·실경로이고, 그 값(`_PROD_RUN_STATE_DIR`)이 `-v` 에 실린다.
_prod_run_state_prepare "$OPENING_BRANCH_DIR" "$SELECTED" || _die "$_PROD_RUN_STATE_ERR" 3
RUN_STATE_DIR="$_PROD_RUN_STATE_DIR"

# 계약 개정·보존 창 해석의 기준일 — **오늘(KST)** 이다. 과거 날짜를 주면 보존 창이 옛 시대로 해소돼
# 승격 대상 창이 좁아진다(그 비대칭은 runbook 알려진 제한이다). 인자로 받지 않는 사유가 그것이다.
REFERENCE_DATE="$TODAY"
COMPLETE_MARKER="$(_week_complete_marker "$SELECTED")"
_week_collected=no
# **`if` 로 쓴다 — `[ … ] && x=y` 가 아니다.** `set -e` 아래에서 그 꼴은 조건이 거짓인 순간 compound 의
# 종료 코드가 1 이 되어 **스크립트가 그 자리에서 조용히 죽는다**(표식이 없는 날이 매일의 정상인데 바로
# 그날 죽는다 — 가장 흔한 경로가 가장 조용히 깨지는 꼴이다).
if [ -e "$COMPLETE_MARKER" ]; then _week_collected=yes; fi

# **기본이 아닌 meminfo 는 요약 줄에 남긴다**(cr r2 B-R2-1). 그 자리는 운영자 셸의 env 이고(unit 은 주지
# 않는다) 거동 무변경이지만, **안전 문턱 하나가 셸 env 로 바뀌는** 통로다 — 가짜 파일로 여력을 잰 run 이
# journald 에 아무 흔적을 남기지 않으면 나중에 그 run 의 판정을 되짚을 수 없다. 기본값일 때는 적지 않는다
# (매 run 의 줄에 상수 한 칸을 늘리지 않는다). 플래그로 바꾸지 않는 사유는 계약 갱신 ③ 이 적었다.
_meminfo_note=""
[ "$BIDVECTOR_MEMINFO" = /proc/meminfo ] || _meminfo_note=" · meminfo ${BIDVECTOR_MEMINFO}(기본이 아니다)"
echo "opening-promote: release ${rel} · 프로젝트 ${PROJ} · 주 ${SELECTED}(수집 완결 ${_week_collected}) · 기준일 ${REFERENCE_DATE} · 한도 ${PROMOTE_MEM} · 힙 ${HEAP} · 실행 상태 ${RUN_STATE_DIR}${_meminfo_note}"

_promote_on_signal() {
  local sig="$1"
  trap - TERM INT HUP
  docker rm -f "$ONEOFF_NAME" >/dev/null 2>&1 || true
  echo "opening-promote: ${sig} 로 끝났다 — 이 run 의 일회 컨테이너 ${ONEOFF_NAME} 를 치웠다. **canonical 쓰기가 일어났을 수 있다**(승격은 묶음마다 쓴다) — 다음 run 이 이어서 올리고 이미 올라간 행은 skippedUnchanged 다" >&2
  kill -s "$sig" $$
}
trap '_promote_on_signal TERM' TERM
trap '_promote_on_signal INT' INT
trap '_promote_on_signal HUP' HUP

# `BIDVECTOR_APP_MEM_LIMIT` — **이 한 호출에만** 한도를 올린다(머리말 ③). host 셸 env 가 compose 의
# `--env-file` 보간을 이기므로 release 태그를 넘기는 그 자리에 한 칸 더 둔다.
# **서비스 키 env 를 주지 않는다** — 승격은 조달청을 부르지 않는다(수집 래퍼와 다른 점).
# `-XX:+ExitOnOutOfMemoryError` 를 주지 않는 사유는 머리말 ④ 다.
# `-T` — 의사 TTY 를 주지 않는다(cr r2 A-R2-2). 이 래퍼는 러너 출력을 **판독하지 않으므로** 수집
# 래퍼의 앵커 사유가 그대로 서지는 않지만, 같은 꼴의 일회 run 이고 비대화 러너에 맞는 플래그다 —
# 두 래퍼가 다른 꼴이면 「검사한 것 == 도는 것」을 레인마다 따로 따져야 한다.
set +e
BIDVECTOR_APP_MEM_LIMIT="$PROMOTE_MEM" \
  "${COMPOSE[@]}" run --rm -T --no-deps --pull never --name "$ONEOFF_NAME" \
  -v "${RUN_STATE_DIR}:${OPENING_RUN_STATE_IN_CONTAINER}" \
  -e SPRING_MAIN_WEB_APPLICATION_TYPE=none \
  -e "JDK_JAVA_OPTIONS=-Xmx${HEAP}" \
  app \
  --bidvector.opening-promote.mode=once \
  --bidvector.opening-promote.run-state-dir="$OPENING_RUN_STATE_IN_CONTAINER" \
  --bidvector.opening-promote.reference-date="$REFERENCE_DATE"
rc=$?
set -e
trap - TERM INT HUP

# **가지는 한 줄씩이다** — 사유는 수집 래퍼의 같은 절에 있다(가드의 종료 코드 등식이 가지 수의 분모를
# `case` 본문의 줄 수로 센다). 통과 갈래는 `exit "$rc"` 로 내 번역 값(5·6·7)과 러너 값(0~4)이 문면에서도
# 갈린다.
# 재승격이 끝난 주의 표식 — **주마다 한 번**이고 그 뜻은 「덮는 낙찰 주가 전부 완결인 상태에서 한 번
# 더 올렸다」다. 그 뒤에 확정된 낙찰자는 놓친다(`OPEN-16A2-AWARD-WINNER-MATURITY`).
_repromote_mark_done() {
  local marker
  marker="$(_award_promoted_marker "$SELECTED")"
  ( umask 077 && : > "$marker" ) \
    || _die "재승격 표식을 세우지 못했다: ${marker} — 다음 run 이 같은 주를 다시 재승격한다(멱등하므로 해는 없다). 갈래 디렉터리의 소유·권한을 본다(runbook §15.1)" 3
  echo "opening-promote: 주 ${SELECTED} 의 재승격이 끝났다 — 재승격 표식을 세웠다(${marker}). 다음 run 은 다음 주로 간다"
}

_promote_mark_promoted() {
  if [ "$REPROMOTE" = yes ]; then _repromote_mark_done; return 0; fi
  local marker
  # **승격 표식은 「수집 완결 + 승격 0」 둘이 함께 선 뒤에만 선다.** 수집이 아직 그 주를 돌고 있으면
  # 내일 더 올릴 행이 있으므로 표식을 세우지 않는다 — 그러면 다음 run 이 같은 주를 다시 승격하고,
  # 이미 올라간 행은 `skippedUnchanged` 다(멱등).
  if [ "$_week_collected" != yes ]; then
    echo "opening-promote: 주 ${SELECTED} 의 승격이 끝났다 — 수집이 아직 그 주를 돌고 있으므로(완결 표식 없음) 표식을 세우지 않는다. 다음 run 이 같은 주를 다시 승격한다(이미 올라간 행은 skippedUnchanged)"
    return 0
  fi
  marker="$(_week_promoted_marker "$SELECTED")"
  ( umask 077 && : > "$marker" ) \
    || _die "승격 표식을 세우지 못했다: ${marker} — 다음 run 이 같은 주를 다시 승격한다(멱등하므로 해는 없다). 갈래 디렉터리의 소유·권한을 본다(runbook §15.1)" 3
  echo "opening-promote: 주 ${SELECTED} 는 수집까지 완결이고 승격이 끝났다 — 승격 표식을 세웠다(${marker}). 다음 run 은 다음 주로 간다"
}

_promote_report_incomplete() {
  echo "opening-promote: 러너가 INCOMPLETE 로 끝났다 — 확정 표본이 없다(SAMPLE_NOT_CONFIRMED). **쓰기 0** 이고 순서의 문제다: 그 주의 수집이 표본을 확정하기 전이다(틀 걷기에서 멈춘 날이 그 꼴이다). 다음 run 이 다시 본다"
}

_promote_report_already_running() {
  echo "opening-promote: 러너가 ALREADY_RUNNING 으로 끝났다 — 다른 프로세스가 실행 상태 디렉터리(${RUN_STATE_DIR})를 쥐고 있다. 쓰기 0. **래퍼의 잠금 둘을 지난 뒤**라 그 프로세스는 이 래퍼를 거치지 않은 실행이다(수집 래퍼를 거친 실행은 프로젝트 잠금에서 4 로 먼저 미룬다). 래퍼의 전제 실패(3)와 겹치지 않게 **5** 로 낸다" >&2
}

_promote_report_unlockable() {
  echo "opening-promote: 러너가 UNLOCKABLE 로 끝났다 — 자물쇠를 **걸 수 없다**. 쓰기 0. 기다려도 풀리지 않는다 — 주 디렉터리의 경로·권한을 고친다(runbook §15 ①). 래퍼의 미룸(4)과 겹치지 않게 **6** 으로 낸다" >&2
}

_promote_report_unknown() {
  echo "opening-promote: 러너가 예상 밖의 종료 코드 ${1} 를 냈다 — 래퍼가 5·6 을 쓰므로 그대로 통과시키지 않는다. docker run 자신의 실패(125·126·127) · 일회 컨테이너가 신호로 죽어 돌아온 128+n 이 여기 온다. **137 이면 cgroup OOM 이 가장 흔하다** — '--promote-mem' 를 올린다(힙보다 커야 한다). **canonical 쓰기가 일어났을 수 있다**(승격은 묶음마다 쓴다). **7** 로 낸다(SuccessExitStatus 밖이라 경보가 운다 — runbook §15 의 표)" >&2
}

case "$rc" in
  0) _promote_mark_promoted; exit "$rc" ;;
  1) exit "$rc" ;;
  2) _promote_report_incomplete; exit "$rc" ;;
  3) _promote_report_already_running; exit 5 ;;
  4) _promote_report_unlockable; exit 6 ;;
  *) _promote_report_unknown "$rc"; exit 7 ;;
esac
