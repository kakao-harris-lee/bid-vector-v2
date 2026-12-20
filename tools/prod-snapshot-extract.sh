#!/usr/bin/env bash
# M16/16F-2 — 운영 스택에서 **주 캠페인 스냅숏 추출 일회 러너**를 한 번 돌린다(runbook §21).
#
#     ./tools/prod-snapshot-extract.sh --env-file <운영 env> --state-dir <디렉터리> \
#         --run-state-root <host 절대 경로> --output-root <host 절대 경로> \
#         --first-week <YYYY-Www> --extract-mem <크기> --heap <크기> [--project <이름>]
#
# 추출은 **개찰 축 원문(`raw_observation`)과 공고 목록 갈래의 canonical `notice` 를 이어** 채점이 받는
# 스냅숏 세 바이트(`rows.jsonl` · `manifest.json` · `sample-list.tsv`)를 저장소 밖에 쓴다 —
# **승격 산출(`opening_result`)을 읽지 않는다**(vr L-1 이 고친 자리다: 앞 문장은 「승격이 전제다」로
# 읽혔다). 예비가격 상세·개찰완료·기초금액·A값은 이 갈래가 canonical 승격을 하지 않아 **원문에만**
# 있고, 업무 대분류·낙찰하한율·마감일시는 **공고 쪽에만** 있다 — `JdbcSnapshotSource` 의 머리 KDoc 이
# 그 둘을 적는다. 조달청을 부르지 않고(서비스 키 env 를 요구하지 않는다) DB 에 쓰지 않는다. 실행 상태 디렉터리는 **읽기 전용이 아니다**: 자물쇠를
# 잡고, 원장이 장부보다 앞서 있으면 `state.json` 을 재동기한다. 모양은 `tools/prod-opening-promote.sh`
# 와 같다 — 같은 compose 파일 셋 · 같은 잠금 둘 · manifest 이미지 ID · 반입 트리 · 설정 통로 ·
# 잔존·이름 충돌 · 신호 trap · 메모리 덮기 · 실행 상태 술어(`tools/prod-env.sh`).
#
# **승격 래퍼와 다른 것은 넷이다.**
#
# ① **한 번의 실행은 주 하나를 뽑고, 어느 주인가는 래퍼가 정한다.** 주 · 디렉터리 · 스냅숏 id 를 받는
#    인자가 **없다**(D-1 · D-2 · 계약 F-4 — 운영자가 경로를 고를 자리를 두지 않는다). 첫 주부터
#    오늘(KST)이 든 주까지 앞으로 걸으며 주마다 상태를 하나로 정해 **줄로 찍고**(그 줄들이 모집단의
#    증인이다 — 판정 보고가 그것을 옮긴다) 「완결 ∧ 전수 ∧ 아직 안 뽑음」인 **가장 이른 주 하나**를
#    뽑는다. 모집단의 주를 다 뽑으려면 「뽑을 주가 없다」가 나올 때까지 다시 건다.
#
# ② **「전수로 확정했다」를 파일에서 읽는다**(D-3 · 계약 F-1 ⑵). 그 주의 표본 범위 기록
#    (`sample-scope.json`)에서 층이 **하나 이상**이고 **모든 층에서 있던 수(`available`) == 뽑은
#    수(`taken`)** 여야 모집단이다. `requested` 는 요청한 표본 크기일 뿐 전수 여부를 말하지 않는다
#    (운영 여섯 주는 전부 12,000 을 요청했고 확정은 3,167 ~ 5,672 였다 — 그래도 그 공고주의 틀 전수다).
#    표집으로 돌아간 주는 넣지 않고 그 사실을 줄로 낸다. 완결 표식이 섰는데 그 기록이 없거나 읽히지
#    않으면 **건너뛰지 않고 전제 거절**이다 — 조용히 건너뛰면 모집단이 말없이 줄고, 그 결손은 판정
#    보고의 어느 수에도 드러나지 않는다.
#
# ③ **쓰는 자리가 둘이다** — 실행 상태 디렉터리(읽고 잠근다)와 **출력 디렉터리**(스냅숏 세 바이트).
#    출력 뿌리는 운영자가 한 번 만드는 자리이고 래퍼는 **만들지 않는다**(`-d` 가 아니면 거절 — 실행
#    상태 뿌리와 같은 사유). 그 아래 갈래와 주 디렉터리는 실행 상태 쪽과 **같은 술어**가 만든다
#    (갈래 2700 · 잎 2770 · gid 등식 · 심링크 거절 두 겹) — 사본을 두지 않고 뿌리만 바꿔 두 번 부른다.
#    그 조합이라야 이미지의 기본 사용자(uid/gid 10001)가 `--user` 없이 그 자리에 쓴다.
#
# ④ **뽑았다는 표식은 러너의 성공을 본 래퍼만 세운다**(D-5). 주 디렉터리 **밖** · 갈래 디렉터리 안의
#    빈 파일(`<주>.extracted`)이고, 러너가 0 이 아닌 값으로 끝나거나 신호로 끊기면 서지 않는다 —
#    다시 걸면 그 주를 다시 뽑는다(러너가 같은 이름의 파일을 덮어쓴다). **표식은 섰는데 산출물 셋이
#    다 서 있지 않으면 전제 거절**이다: 그 자리는 운영자 소유의 닫힌 디렉터리이고 표식을 손으로 세울
#    수 있으므로, 표식 하나만으로 「뽑았다」를 읽지 않는다. **셋을 다 보는** 사유는 러너가
#    `rows.jsonl` → `manifest.json` → `sample-list.tsv` 를 **그 순서로** 쓰기 때문이다(cr L-6) —
#    마지막 파일에서 죽은 디렉터리는 manifest 만 보면 통과하는데, 그 파일은 **판독이 manifest 해시를
#    대조하는 바로 그 바이트**라 채점이 거기서 선다.
#
# ⑤ **전제 — 완결 표식은 표본 확정이 굳은 뒤에만 선다**(cr L-4). 모집단 걷기는 **잠금 앞**이고 그래도
#    괜찮은 것이 그 순서 덕이다: 수집의 첫 run 이 확정 목록과 표본 범위 기록을 **함께** 굳히고
#    (`SampleListFile.confirm`), 러너가 `COMPLETE` 로 끝난 **뒤에야** 수집 래퍼가 `<주>.complete` 를
#    세운다. 그래서 표식이 선 주의 기록은 더 이상 움직이지 않는다 — 걷기가 읽는 두 값(표식 · 기록)이
#    잠금 없이도 안정이다. 그 순서가 깨지는 날에는 이 래퍼의 걷기도 잠금 안으로 들어가야 한다.
#
# ⑥ **거절은 모아서 한 번에 한다**(cr L-3). 전수 판정 불가 · 표식↔산출물 어긋남 · `--first-week` 보다
#    이른 완결 주는 **표를 끝까지 찍은 뒤** 마지막에 한 번 끊는다(종료 3 · 러너 호출 0). 첫 어긋남에서
#    죽으면 뒤의 어긋남이 다음 라운드로 밀리고, 증인 표가 가장 필요한 순간에 가장 짧다.
#
# `-XX:+ExitOnOutOfMemoryError` 를 주지 않는 사유는 승격 래퍼의 머리말 ④ 와 같다 — 그 플래그가 켜진
# JVM 은 OOM 에서 **종료 3** 으로 죽고 3 은 러너의 `ALREADY_RUNNING` 자리라, 아래 번역이 그것을 `5`
# (「남이 디렉터리를 쥐었다」)로 바꿔 진단을 정확히 틀리게 만든다.
#
# 종료 코드 — 승격 래퍼의 표와 같다(러너의 열거가 같은 `CollectionExitCode` 다).
#
#   0 `COMPLETE` — 뽑았다. 이 run 이 추출 표식을 세운다. **뽑을 주가 없는 run 도 0 이다**(러너 호출 0)
#   1 `FAILED` — 러너 예외·기동 거부 · **확정 표본 부재**(`requireNotNull` 이 실패 경로로 온다).
#     **cgroup 밖 OOM 도 여기 온다**
#   2 `INCOMPLETE` — 러너의 열거에는 있지만 추출 경로에는 내는 자리가 없다. 러너에 그 자리가 생기는
#     날 이 가지가 받는다(열거의 값 다섯을 전부 이름으로 받는 것이 그 대비다)
#   3 이 스크립트의 전제 실패(인자 · 뿌리 · 모집단 판정 · `jq` · 트리 · release manifest · 잔존 ·
#     여력 — runbook §21.3 의 표와 **같은 열거**다). **추출 표식을 세우지 못한 run 도 여기 온다** —
#     그 run 의 산출물 셋은 **섰고** 다음 run 이 그 주를 다시 뽑아 덮어쓴다(멱등)
#   4 **미뤘다**(잠금 경합 — 수집·승격·반입이 도는 동안은 여기로 온다. 설계된 정상)
#   5 러너 `ALREADY_RUNNING`(옛 3) — 래퍼를 거치지 않은 실행이 그 디렉터리를 쥐었다
#   6 러너 `UNLOCKABLE`(옛 4) — 자물쇠를 걸 수 없다
#   7 **모르는 코드** — 러너의 다섯 밖(`137` 이면 cgroup OOM 이 가장 흔하다 → `--extract-mem` 를 올린다)
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"
# shellcheck source=tools/prod-env.sh
. "$REPO_ROOT/tools/prod-env.sh"

_die() { echo "prod-snapshot-extract: $1" >&2; exit "${2:-3}"; }
_say() { echo "prod-snapshot-extract: $1"; }
_need() { [ "$#" -ge 2 ] || _die "$1 에 값이 없다 — 플래그 뒤에 값을 둔다" 3; }

# 컨테이너 **안**의 두 자리는 상수다 — 인자에서 오지 않는다(붙임의 대상이 움직이면 러너의 저장소 밖
# 가드가 보는 자리와 래퍼가 재는 자리가 갈린다).
EXTRACT_RUN_STATE_IN_CONTAINER=/var/lib/bidvector-run-state
EXTRACT_OUTPUT_IN_CONTAINER=/var/lib/bidvector-snapshots
EXTRACT_BRANCH_DIR=opening
# 6G 창(공고일 2026-06-11 ~ 2026-10-01)과 겹치지 않는 첫 월요일 — 수집·승격 래퍼와 **같은 상수**다.
# 6G 는 다른 캠페인의 표집 표본이고 한 모집단으로 읽지 않는다(계약 F-1 · OPEN-16A-6G-WINDOW-TOPUP).
EXTRACT_FIRST_ALLOWED_MONDAY=2026-10-05
EXTRACT_WEEK_SCAN_MAX=520
EXTRACT_SCOPE_NAME=sample-scope.json
# 러너가 **그 순서로** 쓰는 산출물 셋. 표식과 짝을 이루는 것은 이 셋 **전부**다(cr L-6). 이 이름들과
# 위 기록 이름은 Kotlin 쪽 상수·리터럴과 같아야 한다 — 가드가 그 등식을 잰다(cr L-5).
EXTRACT_OUTPUT_NAMES=(rows.jsonl manifest.json sample-list.tsv)
# host 여력 문턱의 여유분 — 문턱은 상수가 아니라 **이 run 이 요구하는 한도의 함수**다(승격과 같은 식).
# 이 host 는 earlyoom 이 java 를 먼저 죽인 기록이 있다.
EXTRACT_HOST_HEADROOM_MB=2048
EXTRACT_HOST_SWAPFREE_MIN_MB=2000

ENVF="" STATE="" PROJECT="" RUN_STATE_ROOT="" OUTPUT_ROOT=""
FIRST_WEEK="" EXTRACT_MEM="" HEAP=""
while [ "$#" -gt 0 ]; do
  case "$1" in
    --env-file) _need "$@"; ENVF="$2"; shift 2 ;;
    --state-dir) _need "$@"; STATE="$2"; shift 2 ;;
    --project) _need "$@"; PROJECT="$2"; shift 2 ;;
    --run-state-root) _need "$@"; RUN_STATE_ROOT="$2"; shift 2 ;;
    --output-root) _need "$@"; OUTPUT_ROOT="$2"; shift 2 ;;
    --first-week) _need "$@"; FIRST_WEEK="$2"; shift 2 ;;
    --extract-mem) _need "$@"; EXTRACT_MEM="$2"; shift 2 ;;
    --heap) _need "$@"; HEAP="$2"; shift 2 ;;
    *) _die "알 수 없는 인자: $1 — 주 · 디렉터리 · 스냅숏 id 를 고르는 인자는 **없다**(어느 주를 뽑는지는 래퍼가 모집단에서 정한다 — 계약 F-4)" 3 ;;
  esac
done
_usage="사용법: $0 --env-file <운영 env> --state-dir <dir> --run-state-root <host 절대 경로> --output-root <host 절대 경로> --first-week <YYYY-Www> --extract-mem <크기> --heap <크기> [--project <이름>]"
[ -n "$ENVF" ] && [ -n "$STATE" ] && [ -n "$RUN_STATE_ROOT" ] && [ -n "$OUTPUT_ROOT" ] \
  && [ -n "$FIRST_WEEK" ] && [ -n "$EXTRACT_MEM" ] && [ -n "$HEAP" ] || _die "$_usage" 3

# 크기 두 값의 꼴과 **한도 > 힙** 은 공유 술어가 진다(`tools/prod-env.sh`).
_prod_mem_pair --extract-mem "$EXTRACT_MEM" "$HEAP" "runbook §21" || _die "$_PROD_MEM_ERR" 3
EXTRACT_MEM_MB="$_PROD_MEM_LIMIT_MB"
# **`jq` 문턱은 모집단 걷기보다 앞이다**(cr M-1). 아래 전수 판정이 `jq` 를 지나는데, 도구가 깨진 것을
# 「그 주의 기록이 깨졌다」로 읽으면 운영자가 **멀쩡한 `sample-scope.json`** 을 들여다본다. 문면을
# 기록 축과 **다르게** 적는 것이 이 문턱이 하는 일이고, 종료는 같은 3 이다. 두 줄의 자리는
# `tools/prod-env.sh` 하나다(둘째 env 술어와 같은 술어를 부른다).
_prod_jq_usable "완결된 주의 표본 범위 기록이 전수인지 판정하는 데 쓴다(runbook §21.5)" "이 래퍼가 읽는 기록의 일이 아니다" \
  || _die "$_PROD_JQ_ERR" 3
[ -r "$ENVF" ] || _die "운영 env 파일을 읽지 못했다: $ENVF" 3

# ── 주 표기와 날짜 — 형제 래퍼와 **같은 유도**다(공유 술어) ────────────────────
_prod_week_shape_ok "$FIRST_WEEK" || _die "--first-week 는 ISO 주 표기다(예: 2026-W41): ${FIRST_WEEK}" 3
FIRST_MONDAY="$(_prod_week_monday "$FIRST_WEEK")"
[ -n "$FIRST_MONDAY" ] || _die "--first-week 가 그 해에 없는 주다(${FIRST_WEEK})" 3
[[ "$FIRST_MONDAY" > "$EXTRACT_FIRST_ALLOWED_MONDAY" || "$FIRST_MONDAY" = "$EXTRACT_FIRST_ALLOWED_MONDAY" ]] \
  || _die "--first-week 가 6G 창과 겹친다(${FIRST_WEEK} 월요일 ${FIRST_MONDAY} < ${EXTRACT_FIRST_ALLOWED_MONDAY}) — 수집·승격 래퍼와 같은 거부다. 6G 는 다른 캠페인의 **표집** 표본이고 두 캠페인을 한 모집단으로 읽는 판정은 OPEN-16A-6G-WINDOW-TOPUP 이 든다(계약 F-1)" 3

TODAY="$(TZ=Asia/Seoul date +%F)" || _die "오늘(KST)을 읽지 못했다" 3
TODAY_WEEK="$(TZ=Asia/Seoul date '+%G-W%V')" || _die "오늘(KST)이 든 주를 읽지 못했다" 3
TODAY_MONDAY="$(_prod_week_monday "$TODAY_WEEK")"
[ -n "$TODAY_MONDAY" ] || _die "오늘(KST ${TODAY})이 든 주의 월요일을 구하지 못했다(${TODAY_WEEK})" 3

# ── 뿌리 둘 — **같은 술어를 뿌리만 바꿔 두 번** 부른다(사본을 두지 않는다) ──────
# 거절 문면이 어느 뿌리의 것인지 말하도록 이름과 플래그를 그때그때 세운다(`tools/prod-env.sh` 의
# 라벨 전역). 네 라벨을 세우는 자리는 아래 두 함수 **뿐**이다 — 바로 뒤에 덮이는 대입을 위에 두면
# 그 값이 기본값처럼 읽힌다(cr N-1).
_PROD_RUN_STATE_RUNBOOK_SETUP="runbook §21.1"
_PROD_RUN_STATE_RUNBOOK_ARG="runbook §21 ①"
_rs_labels() {
  _PROD_RUN_STATE_ROOT_LABEL="실행 상태 root"
  _PROD_RUN_STATE_ROOT_FLAG=--run-state-root
  _PROD_RUN_STATE_BRANCH_LABEL="실행 상태 갈래 디렉터리"
  _PROD_RUN_STATE_LEAF_LABEL="주 디렉터리"
}
_out_labels() {
  _PROD_RUN_STATE_ROOT_LABEL="출력 root"
  _PROD_RUN_STATE_ROOT_FLAG=--output-root
  _PROD_RUN_STATE_BRANCH_LABEL="출력 갈래 디렉터리"
  _PROD_RUN_STATE_LEAF_LABEL="출력 주 디렉터리"
}
# **갈래 거부는 실경로를 앞 술어에서 받는다** — 두 번 풀면 그 사이에 심링크가 바뀌는 창이 생긴다
# (`tools/prod-env.sh` 의 규율 R-2).
_root_ok() { # <뿌리> → `_PROD_RUN_STATE_ABS`
  _prod_run_state_root_ok "$1" || return 1
  _prod_run_state_root_not_branch "$1" "$_PROD_RUN_STATE_ABS" || return 1
  return 0
}
_rs_labels
_root_ok "$RUN_STATE_ROOT" || _die "$_PROD_RUN_STATE_ERR" 3
RS_ABS="$_PROD_RUN_STATE_ABS"
_out_labels
_root_ok "$OUTPUT_ROOT" || _die "$_PROD_RUN_STATE_ERR" 3
OUT_ABS="$_PROD_RUN_STATE_ABS"
# **두 뿌리가 같으면 거절한다.** 같은 자리면 스냅숏 세 바이트가 수집 원장 **옆**에 쌓이고 두 갈래의
# 표식(`.complete`·`.extracted`)이 한 디렉터리에서 만난다 — 그 순간 「뽑았는가」와 「수집이 끝났는가」가
# 같은 자리의 파일 이름으로만 갈리고, 반쯤 쓴 출력이 원장을 가린다.
[ "$RS_ABS" != "$OUT_ABS" ] \
  || _die "실행 상태 뿌리와 출력 뿌리가 같은 자리다(${RS_ABS}) — 스냅숏이 수집 원장 옆에 쌓이고 두 갈래의 표식이 한 디렉터리에서 만난다. 출력 뿌리는 **형제 자리**다(${_PROD_RUN_STATE_RUNBOOK_SETUP})" 3

RS_BRANCH_ABS="${RS_ABS}/${EXTRACT_BRANCH_DIR}"
OUT_BRANCH_ABS="${OUT_ABS}/${EXTRACT_BRANCH_DIR}"
_week_complete_marker() { printf '%s/%s.complete' "$RS_BRANCH_ABS" "$1"; }
_week_scope_file() { printf '%s/%s/%s' "$RS_BRANCH_ABS" "$1" "$EXTRACT_SCOPE_NAME"; }
_week_extracted_marker() { printf '%s/%s.extracted' "$OUT_BRANCH_ABS" "$1"; }
# <주> → 그 주의 출력 디렉터리에서 **빠진 산출물**의 이름들(전부 있으면 빈 출력).
_week_outputs_missing() {
  local week="$1" name missing=""
  for name in "${EXTRACT_OUTPUT_NAMES[@]}"; do
    [ -e "${OUT_BRANCH_ABS}/${week}/${name}" ] || missing="${missing}${missing:+ }${name}"
  done
  printf '%s' "$missing"
}

# <주> → 0 전수 · 1 표집 · 2 판정 불가(+ `_CENSUS_ERR`). 판정은 `jq` 가 한 번에 한다 — 셸로 층을 돌면
# 「키가 없다」와 「수가 아니다」와 「0 이다」가 빈 문자열 하나로 뭉개진다.
_week_census() {
  local week="$1" scope verdict
  _CENSUS_ERR=""
  scope="$(_week_scope_file "$week")"
  if [ ! -r "$scope" ]; then
    _CENSUS_ERR="주 ${week} 는 수집 완결 표식이 섰는데 표본 범위 기록을 읽지 못했다(${scope})"
    return 2
  fi
  verdict="$(jq -r '
      if type != "object" then "bad:객체가 아니다"
      elif (has("strata") | not) then "bad:strata 키가 없다"
      elif (.strata | type) != "array" then "bad:strata 가 배열이 아니다"
      elif (.strata | length) == 0 then "bad:층이 0 개다 — 전수도 표집도 아니다"
      elif ([.strata[] | select((type == "object") and ((.available | type) == "number") and ((.taken | type) == "number"))] | length) != (.strata | length) then "bad:층의 available·taken 이 수가 아니다"
      elif ([.strata[] | select(.available == .taken)] | length) != (.strata | length) then "sampled"
      else "census"
      end' "$scope" 2>/dev/null)" || verdict="bad:JSON 으로 읽히지 않는다"
  case "$verdict" in
    census) return 0 ;;
    sampled) return 1 ;;
    bad:*) _CENSUS_ERR="주 ${week} 의 표본 범위 기록을 전수인지 판정할 수 없다(${scope} — ${verdict#bad:})"; return 2 ;;
    *) _CENSUS_ERR="주 ${week} 의 표본 범위 기록 판정이 비었다(${scope}) — jq 의 답을 받지 못했다"; return 2 ;;
  esac
}

# ── 어긋난 주는 **모아서** 표 뒤에 한 번에 끊는다(cr L-3) ─────────────────────
# 첫 어긋남에서 죽으면 뒤의 어긋남이 다음 라운드로 밀린다 — 증인 표가 가장 필요한 순간에 가장 짧은
# 꼴이다. 첫 문면은 그대로 두고 둘째부터 줄을 이어 붙인다.
_FAULT_N=0
_FAULT_TEXT=""
_fault() {
  _FAULT_N=$(( _FAULT_N + 1 ))
  if [ "$_FAULT_N" = 1 ]; then
    _FAULT_TEXT="$1"
  else
    _FAULT_TEXT="${_FAULT_TEXT}
  · $1"
  fi
}

# **`--first-week` 보다 이른 완결 주가 있으면 멈춘다**(vr M-3). 그 인자는 걷기의 시작점일 뿐 **모집단을
# 고르는 인자가 아니다** — 오타 하나(`2026-W42`)로 앞 주가 빠지면 그 주는 표에 **줄이 아예 나지 않고**,
# 증인이 운영자의 입력부터 시작하는 꼴이 된다. D-3 이 판정 불가 기록을 건너뛰지 않는 것과 같은 사유다.
# 하한(6G 창)보다 이른 주는 애초에 모집단 밖이라 세지 않는다. 글롭은 사전순이고 주 표기는 그 순서가
# 곧 시간 순이다.
_early=""
for _f in "$RS_BRANCH_ABS"/*.complete; do
  [ -e "$_f" ] || continue
  _w="${_f##*/}"
  _w="${_w%.complete}"
  _prod_week_shape_ok "$_w" || continue
  _m="$(_prod_week_monday "$_w")"
  [ -n "$_m" ] || continue
  if [[ "$_m" < "$EXTRACT_FIRST_ALLOWED_MONDAY" ]]; then continue; fi
  if [[ "$_m" < "$FIRST_MONDAY" ]]; then _early="${_early}${_early:+ }${_w}"; fi
done
if [ -n "$_early" ]; then
  _fault "--first-week(${FIRST_WEEK} · 월요일 ${FIRST_MONDAY})보다 이른 완결 주가 있다: ${_early} — 그 주들도 모집단인데 이 run 의 표에는 줄이 나지 않는다. --first-week 는 걷기의 시작점일 뿐 모집단을 고르는 인자가 아니다 — 캠페인의 첫 주로 되돌린다(runbook §21.2)"
fi
unset _f _w _m _early

# ── 모집단 — 첫 주부터 **오늘(KST)이 든 주까지** 걸으며 주마다 상태를 하나로 ────
SELECTED=""
_pop_weeks=0 _pop_extracted=0 _pop_excluded=0 _pop_remaining=0 _pop_notcomplete=0 _pop_undecidable=0
_week="$FIRST_WEEK"
_scanned=0
_reached=no
while [ "$_scanned" -lt "$EXTRACT_WEEK_SCAN_MAX" ]; do
  _scanned=$(( _scanned + 1 ))
  _mon="$(_prod_week_monday "$_week")"
  [ -n "$_mon" ] || _die "주 표기에서 월요일을 구하지 못했다: ${_week}" 3
  # **오늘이 든 주 뒤는 걷지 않는다** — 그 자리에 표식이 있어도(시계가 틀렸거나 손으로 세웠거나)
  # 모집단이 아니다. `[ … ] && break` 로 쓰지 않는다: 조건이 거짓인 순간 `set -e` 아래에서 스크립트가
  # 그 자리에서 조용히 죽는다(가장 흔한 경로가 가장 조용히 깨지는 꼴이다).
  # **닿았다는 사실을 표식으로 남긴다**(cr L-7) — 상한 검사를 `_scanned` 으로 하면 **정확히** 상한인
  # 걸음에서 오늘에 닿은 성공을 실패로 읽는다.
  if [[ "$_mon" > "$TODAY_MONDAY" ]]; then _reached=yes; break; fi
  _pop_weeks=$(( _pop_weeks + 1 ))
  if [ ! -e "$(_week_complete_marker "$_week")" ]; then
    _state=not-complete
    _pop_notcomplete=$(( _pop_notcomplete + 1 ))
  else
    _census=0
    _week_census "$_week" || _census=$?
    if [ "$_census" = 2 ]; then
      _state=undecidable
      _pop_undecidable=$(( _pop_undecidable + 1 ))
      _fault "$_CENSUS_ERR"
    elif [ -e "$(_week_extracted_marker "$_week")" ]; then
      _missing="$(_week_outputs_missing "$_week")"
      if [ -n "$_missing" ]; then
        _state=undecidable
        _pop_undecidable=$(( _pop_undecidable + 1 ))
        _fault "주 ${_week} 에 추출 표식은 있는데 산출물 셋이 다 서 있지 않다(${OUT_BRANCH_ABS}/${_week} — 없는 것: ${_missing}) — 표식만으로 「뽑았다」를 읽지 않는다(그 자리는 운영자 소유의 디렉터리이고 표식을 손으로 세울 수 있다). 반쯤 쓴 주 디렉터리면 그 자리와 표식을 함께 치운 뒤 다시 건다(runbook §21.5)"
      else
        _state=extracted
        _pop_extracted=$(( _pop_extracted + 1 ))
      fi
    elif [ "$_census" = 1 ]; then
      _state=excluded-sampled
      _pop_excluded=$(( _pop_excluded + 1 ))
    else
      _pop_remaining=$(( _pop_remaining + 1 ))
      if [ -z "$SELECTED" ]; then _state=selected; SELECTED="$_week"; else _state=pending; fi
    fi
  fi
  _say "population week=${_week} state=${_state}"
  _week="$(_prod_week_next "$_week")" || _die "다음 주 표기를 구하지 못했다(${_week} 뒤)" 3
done
[ "$_reached" = yes ] \
  || _die "주를 ${EXTRACT_WEEK_SCAN_MAX} 개 훑고도 오늘(${TODAY})에 닿지 못했다(시작 ${FIRST_WEEK}) — 시작 주가 맞는지 본다" 3
# **요약은 표 안에서 닫힌다**(cr L-2) — 상태 여섯의 수를 더하면 걸은 주다. 판정 보고(16F-3)가 표의
# 줄 수와 이 줄을 **덧셈으로** 대조할 수 있어야 증인이 자기 안에서 선다.
_say "모집단 — 걸은 주 ${_pop_weeks} · 뽑음 ${_pop_extracted} · 뺌 ${_pop_excluded} · 남음 ${_pop_remaining} · 미완결 ${_pop_notcomplete} · 판정 불가 ${_pop_undecidable}"
unset _mon _state _census _missing _week _scanned _reached
if [ "$_FAULT_N" -gt 0 ]; then
  _die "${_FAULT_TEXT}
— 어긋난 자리가 ${_FAULT_N} 군데다(위 줄들 — **주의 수가 아니다**: 이른 완결 주는 한 자리가 주를 여럿 담는다). **건너뛰지 않는다**: 판정할 수 없는 주를 조용히 빼면 모집단이 말없이 줄고 그 결손은 판정 보고의 어느 수에도 드러나지 않는다. 표는 끝까지 찍었고 **뽑기는 시작하지 않았다**(러너 호출 0 · 아무것도 쓰지 않았다). 전부 고친 뒤 다시 건다(runbook §21.5)" 3
fi
if [ -z "$SELECTED" ]; then
  _say "뽑을 주가 없다 — 모집단(완결 ∧ 전수)의 주를 다 뽑았거나 아직 완결된 주가 없다. 아무것도 쓰지 않았다"
  exit 0
fi

# ── 러너에 주는 값은 **주 표기 하나에서** 유도한다(D-6) ────────────────────────
WEEK_FROM="$(_prod_week_monday "$SELECTED")"
[ -n "$WEEK_FROM" ] || _die "고른 주의 월요일을 구하지 못했다: ${SELECTED}" 3
WEEK_TO="$(TZ=Asia/Seoul date -d "${WEEK_FROM} +6 days" +%F)" || _die "고른 주의 일요일을 구하지 못했다: ${SELECTED}" 3
SNAPSHOT_ID="opening-week-${SELECTED}"

_prod_jvm_env_log_free || _die "${_PROD_HTTPCLIENT_LOG_ERR}(runbook §21)" 3
_prod_compose_version_ok || _die "$_PROD_COMPOSE_VER_ERR" 3

# 잠금 둘과 **미룸(4) ↔ 전제 실패(3) 의 갈림**도, release 전제 묶음도 공유 술어가 진다.
_prod_stack_locks "$STATE" "$PROJECT" || _die "$_PROD_LOCK_ERR" "$_PROD_LOCK_EXIT"
PROJ_FOR_LOCK="$_PROD_LOCK_PROJECT"
_prod_release_context "$STATE" "$PROJECT" "$ENVF" "$PROJ_FOR_LOCK" || _die "$_PROD_RELEASE_ERR" 3
rel="$_PROD_RELEASE_REL"
COMPOSE=("${_PROD_RELEASE_COMPOSE[@]}")
PROJ="$_PROD_RELEASE_PROJECT"

ONEOFF_NAME="${PROJ}-app-run-snapshot-extract"
_prod_oneoff_name_free "$ONEOFF_NAME" || _die "$_PROD_ONEOFF_NAME_ERR" 3

# **검사한 것 == 도는 것**(16A0 cr N-6). 추출은 `BIDVECTOR_APP_MEM_LIMIT` 를 더해 돌므로, 그 env 를
# 함께 준 해석에서도 **설정 표면이 같은지** 본다 — 그 변수는 `mem_limit` 만 건드리고 app 의 env 키
# 집합을 바꾸지 않는다. 그 사실을 단언하는 자리가 이 둘째 해석이다.
cfg_run="$(BIDVECTOR_APP_MEM_LIMIT="$EXTRACT_MEM" "${COMPOSE[@]}" config --format json 2>/dev/null)" \
  || _die "메모리 한도를 덮은 운영 compose 를 해석하지 못했다" 3
_prod_config_surface_ok "$cfg_run" \
  || _die "${_PROD_SURFACE_ERR} — 메모리 한도를 덮은 해석에서 설정 표면이 달라졌다(그 env 는 mem_limit 만 건드려야 한다). 뽑지 않는다" 3

# **host 여력은 마지막 전제다 — 자리를 잡은 뒤에 잰다**(승격 래퍼와 같은 사유: 문턱이 그 한도의
# 함수다). 읽는 자리(`BIDVECTOR_MEMINFO`)와 두 비교는 공유 술어가 진다.
_prod_host_headroom "$(( EXTRACT_MEM_MB + EXTRACT_HOST_HEADROOM_MB ))" "$EXTRACT_HOST_SWAPFREE_MIN_MB" \
  || _die "${_PROD_HEADROOM_ERR}(runbook §21.5)" 3

# **실행 상태의 주 디렉터리는 만들지 않는다 — 수집·승격이 남긴 것을 읽는다.** 자리가 잠금 뒤인 사유는
# 승격 래퍼의 같은 절과 같다(수집이 그 자리를 만드는 중인 창을 3(경보)이 아니라 4(미룸)로 낸다).
RS_WEEK_DIR_RAW="${RS_BRANCH_ABS}/${SELECTED}"
[ -d "$RS_WEEK_DIR_RAW" ] \
  || _die "실행 상태의 주 디렉터리가 없다: ${RS_WEEK_DIR_RAW} — 추출은 수집이 남긴 확정 표본과 시도 원장을 읽는다. 그 주의 수집을 먼저 돌린다(runbook §15.2). **만들지 않는다**: 빈 자리를 만들면 러너가 표본 부재로 끝나고 그 결말이 「수집이 아직 안 돌았다」와 구별되지 않는다" 3

# **재는 자리와 붙는 자리를 한 값으로 묶는다** — 두 층의 모드·gid·심링크를 다시 보고 그 **실경로**가
# `-v` 에 실린다. 뿌리마다 라벨을 세워 부르고, 앞의 전제 검사가 본 뿌리와 **같은 자리인지** 등식으로
# 확인한다(그 사이에 심링크가 바뀌면 모집단을 읽은 자리와 붙는 자리가 갈린다).
_rs_labels
_prod_run_state_root_ok "$RUN_STATE_ROOT" || _die "$_PROD_RUN_STATE_ERR" 3
[ "$_PROD_RUN_STATE_ABS" = "$RS_ABS" ] \
  || _die "실행 상태 뿌리의 실경로가 전제 검사 뒤에 바뀌었다(${RS_ABS} → ${_PROD_RUN_STATE_ABS}) — 모집단을 읽은 자리와 붙는 자리가 다르다. 뽑지 않는다" 3
_prod_run_state_prepare "$EXTRACT_BRANCH_DIR" "$SELECTED" || _die "$_PROD_RUN_STATE_ERR" 3
RUN_STATE_DIR="$_PROD_RUN_STATE_DIR"
_out_labels
_prod_run_state_root_ok "$OUTPUT_ROOT" || _die "$_PROD_RUN_STATE_ERR" 3
[ "$_PROD_RUN_STATE_ABS" = "$OUT_ABS" ] \
  || _die "출력 뿌리의 실경로가 전제 검사 뒤에 바뀌었다(${OUT_ABS} → ${_PROD_RUN_STATE_ABS}) — 표식을 읽은 자리와 쓰는 자리가 다르다. 뽑지 않는다" 3
_prod_run_state_prepare "$EXTRACT_BRANCH_DIR" "$SELECTED" || _die "$_PROD_RUN_STATE_ERR" 3
OUTPUT_DIR="$_PROD_RUN_STATE_DIR"

# **기본이 아닌 meminfo 는 요약 줄에 남긴다**(승격 래퍼와 같은 사유) — 안전 문턱 하나가 셸 env 로
# 바뀌는 통로이고, 흔적이 없으면 그 run 의 판정을 journal 로 되짚을 수 없다.
_meminfo_note=""
[ "${BIDVECTOR_MEMINFO:-/proc/meminfo}" = /proc/meminfo ] \
  || _meminfo_note=" · meminfo ${BIDVECTOR_MEMINFO}(기본이 아니다)"
_say "release ${rel} · 프로젝트 ${PROJ} · 주 ${SELECTED}(${WEEK_FROM} ~ ${WEEK_TO}) · 스냅숏 ${SNAPSHOT_ID} · 한도 ${EXTRACT_MEM} · 힙 ${HEAP} · 실행 상태 ${RUN_STATE_DIR} · 출력 ${OUTPUT_DIR}${_meminfo_note}"

_extract_on_signal() {
  local sig="$1"
  trap - TERM INT HUP
  docker rm -f "$ONEOFF_NAME" >/dev/null 2>&1 || true
  echo "prod-snapshot-extract: ${sig} 로 끝났다 — 이 run 의 일회 컨테이너 ${ONEOFF_NAME} 를 치웠다. **추출 표식을 세우지 않았다**(canonical 쓰기는 0 이고, 출력 주 디렉터리에는 반쯤 쓴 파일이 남을 수 있다 — 다음 run 이 그 주를 다시 뽑아 덮어쓴다)" >&2
  kill -s "$sig" $$
}
trap '_extract_on_signal TERM' TERM
trap '_extract_on_signal INT' INT
trap '_extract_on_signal HUP' HUP

# `BIDVECTOR_APP_MEM_LIMIT` — **이 한 호출에만** 한도를 올린다(host 셸 env 가 compose 의 `--env-file`
# 보간을 이긴다). **서비스 키 env 를 주지 않는다** — 추출은 조달청을 부르지 않는다. `-T` — 의사 TTY 를
# 주지 않는다(비대화 러너 · 형제 둘과 같은 꼴).
set +e
BIDVECTOR_APP_MEM_LIMIT="$EXTRACT_MEM" \
  "${COMPOSE[@]}" run --rm -T --no-deps --pull never --name "$ONEOFF_NAME" \
  -v "${RUN_STATE_DIR}:${EXTRACT_RUN_STATE_IN_CONTAINER}" \
  -v "${OUTPUT_DIR}:${EXTRACT_OUTPUT_IN_CONTAINER}" \
  -e SPRING_MAIN_WEB_APPLICATION_TYPE=none \
  -e "JDK_JAVA_OPTIONS=-Xmx${HEAP}" \
  app \
  --bidvector.snapshot-extract.mode=once \
  --bidvector.snapshot-extract.from="$WEEK_FROM" \
  --bidvector.snapshot-extract.to="$WEEK_TO" \
  --bidvector.snapshot-extract.snapshot-id="$SNAPSHOT_ID" \
  --bidvector.snapshot-extract.run-state-dir="$EXTRACT_RUN_STATE_IN_CONTAINER" \
  --bidvector.snapshot-extract.output-dir="$EXTRACT_OUTPUT_IN_CONTAINER"
rc=$?
set -e
trap - TERM INT HUP

# **가지는 한 줄씩이다** — 가드의 종료 코드 등식이 가지 수의 분모를 `case` 본문의 줄 수로 세고, 그
# `case` 는 **최상위 한 벌**이다(함수나 루프 안으로 들어가면 추출이 비어 등식이 공허해진다).
_extract_mark_done() {
  local marker
  marker="$(_week_extracted_marker "$SELECTED")"
  ( umask 077 && : > "$marker" ) \
    || _die "추출 표식을 세우지 못했다: ${marker} — 다음 run 이 같은 주를 다시 뽑는다(러너가 같은 이름의 파일을 덮어쓰므로 해는 없다). 출력 갈래 디렉터리의 소유·권한을 본다(runbook §21.1)" 3
  _say "주 ${SELECTED} 의 추출이 끝났다 — 추출 표식을 세웠다(${marker}). 다음 run 은 모집단의 다음 주로 간다"
}

_extract_report_incomplete() {
  echo "prod-snapshot-extract: 러너가 INCOMPLETE 로 끝났다 — 추출 경로에는 그 값을 내는 자리가 **없다**(확정 표본 부재는 실패 경로로 와서 1 이다). 러너에 멈출 예산이 생겼다는 뜻이므로 그 줄을 보고 이 래퍼의 표를 함께 고친다" >&2
}

_extract_report_already_running() {
  echo "prod-snapshot-extract: 러너가 ALREADY_RUNNING 으로 끝났다 — 다른 프로세스가 실행 상태 디렉터리(${RUN_STATE_DIR})를 쥐고 있다. 쓰기 0. **래퍼의 잠금 둘을 지난 뒤**라 그 프로세스는 이 래퍼를 거치지 않은 실행이다. 래퍼의 전제 실패(3)와 겹치지 않게 **5** 로 낸다" >&2
}

_extract_report_unlockable() {
  echo "prod-snapshot-extract: 러너가 UNLOCKABLE 로 끝났다 — 자물쇠를 **걸 수 없다**. 쓰기 0. 기다려도 풀리지 않는다 — 실행 상태 주 디렉터리의 경로·권한을 고친다(runbook §21 ①). 래퍼의 미룸(4)과 겹치지 않게 **6** 으로 낸다" >&2
}

_extract_report_unknown() {
  echo "prod-snapshot-extract: 러너가 예상 밖의 종료 코드 ${1} 를 냈다 — 래퍼가 5·6 을 쓰므로 그대로 통과시키지 않는다. docker run 자신의 실패(125·126·127) · 일회 컨테이너가 신호로 죽어 돌아온 128+n 이 여기 온다. **137 이면 cgroup OOM 이 가장 흔하다** — '--extract-mem' 를 올린다(힙보다 커야 한다. 추출은 표본 밖 공고 키를 전부 모으므로 운영 크기의 실측은 16F-3 이다). 출력 주 디렉터리에 반쯤 쓴 파일이 남을 수 있고 **추출 표식은 서지 않는다**. **7** 로 낸다" >&2
}

case "$rc" in
  0) _extract_mark_done; exit "$rc" ;;
  1) exit "$rc" ;;
  2) _extract_report_incomplete; exit "$rc" ;;
  3) _extract_report_already_running; exit 5 ;;
  4) _extract_report_unlockable; exit 6 ;;
  *) _extract_report_unknown "$rc"; exit 7 ;;
esac
