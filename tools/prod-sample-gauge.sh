#!/usr/bin/env bash
# M16/16B — 운영 스택에서 **표본 충족 계기판 일회 러너**를 한 번 돌린다(runbook §16).
#
#     ./tools/prod-sample-gauge.sh --env-file <운영 env> --state-dir <디렉터리> [--project <이름>]
#
# 계기판은 canonical `notice`·`opening_result` 를 **읽기만** 한다 — 쓰기 0 · 마이그레이션 0 · 조달청
# 호출 0(서비스 키 env 를 요구하지 않는다) · 실행 상태 디렉터리 0(수집 원장을 읽을 이유가 없다).
# 모양은 `tools/prod-opening-promote.sh` 와 같다 — 같은 compose 파일 셋 · 같은 잠금 둘 · manifest
# 이미지 ID · 반입 트리 == 그 release 의 커밋 · 설정 통로 · 잔존·이름 충돌 · 신호 trap · host 여력
# (`tools/prod-env.sh` 의 공유 술어). **빠진 것 셋**: 주 선택·실행 상태 두 층·메모리 덮기(계기판은
# 행을 흘려 세므로 힙을 올리지 않는다).
#
# **관문 문턱은 반입 트리에서 읽는다.** 러너는 사본 상수를 갖지 않고, 이 래퍼가 M8 채점이 쓰는 그
# 정책 파일을 일회 컨테이너에 `:ro` 로 걸어 경로만 넘긴다. **그 파일 이름도 짓지 않는다** — 엔진이
# 출하하는 판(`SHIPPED_STRATEGY_BACKTEST_POLICY_VERSION`)을 읽어 유도한다. 판이 올라가는 날
# (v2 → v3) 이 래퍼가 따라 움직이고, 못 읽으면 전제 실패로 선다(사본이 낡는 자리를 만들지 않는다).
# 반입 트리가 release 를 만든 커밋 그대로임은 `_prod_git_sha_match` 가 단언하므로, 걸리는 바이트는
# 출하된 그 정책이다.
#
# 종료 코드 — 승격 래퍼의 표에서 러너가 낼 수 없는 값을 뺀 것이다(계기판은 잠글 상태가 없어
# `ALREADY_RUNNING`·`UNLOCKABLE` 이 서지 않고, 멈출 예산이 없어 `INCOMPLETE` 도 서지 않는다).
#
#   0 `COMPLETE` — **쟀다**. 관문 미달도 0 이다 — 통과 여부는 코드가 아니라 결말 줄의
#     `gateEstimatedPass` 칸이다(unit 이 「통과」를 실패로 읽지 않게)
#   1 `FAILED` — 러너 예외 · **문턱을 읽지 못했다**(fail-closed) · 기동 거부
#   3 이 스크립트의 전제 실패
#   4 **미뤘다**(잠금 경합 — 수집·승격·반입이 도는 동안은 여기로 온다. 설계된 정상)
#   7 **모르는 코드** — 러너의 둘 밖(`docker run` 자신의 실패 125·126·127 · 신호로 죽어 돌아온
#     128+n · cgroup OOM 137). **쓰기 0 이므로 되돌릴 것은 없다**
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"
# shellcheck source=tools/prod-env.sh
. "$REPO_ROOT/tools/prod-env.sh"

_die() { echo "prod-sample-gauge: $1" >&2; exit "${2:-3}"; }
_need() { [ "$#" -ge 2 ] || _die "$1 에 값이 없다 — 플래그 뒤에 값을 둔다" 3; }

GAUGE_POLICY_IN_CONTAINER=/policy/strategy-backtest.yaml
GAUGE_POLICY_SHIPPED_SOURCE=ml-engine/src/ml_engine/evaluation/backtest/policy.py
# 키 커서가 한 번에 받는 행 수 — 환경 값이라 래퍼가 갖는다(러너 쪽에는 기본값이 없다). 커서가 서는
# 조건의 절반이고 나머지 절반(`autoCommit=false`)은 어댑터가 함께 둔다.
GAUGE_FETCH_SIZE=1000
# host 여력 문턱 — 일회 컨테이너는 app 서비스의 한도를 **그대로 물려받는다**(16A0 실측, 승격 래퍼
# 머리말 ③). 그 한도에 earlyoom 여유분을 더한 것이 문턱이고, 이 host 는 java 를 먼저 죽인 기록이 있다.
GAUGE_HOST_APP_MEM_MB=2048
GAUGE_HOST_HEADROOM_MB=2048
GAUGE_HOST_SWAPFREE_MIN_MB=2000

ENVF="" STATE="" PROJECT=""
while [ "$#" -gt 0 ]; do
  case "$1" in
    --env-file) _need "$@"; ENVF="$2"; shift 2 ;;
    --state-dir) _need "$@"; STATE="$2"; shift 2 ;;
    --project) _need "$@"; PROJECT="$2"; shift 2 ;;
    *) _die "알 수 없는 인자: $1" 3 ;;
  esac
done
_usage="사용법: $0 --env-file <운영 env> --state-dir <디렉터리> [--project <이름>]"
[ -n "$ENVF" ] && [ -n "$STATE" ] || _die "$_usage" 3
[ -r "$ENVF" ] || _die "운영 env 파일을 읽지 못했다: $ENVF" 3

# ── 문턱의 원천 — 엔진이 출하하는 판에서 **유도한다** ────────────────────────────
POLICY_SRC="${BIDVECTOR_PROD_REPO_ROOT}/${GAUGE_POLICY_SHIPPED_SOURCE}"
[ -r "$POLICY_SRC" ] \
  || _die "출하 백테스트 정책 판을 읽을 자리가 없다: ${GAUGE_POLICY_SHIPPED_SOURCE} — 반입 트리가 온전한지 본다" 3
# **이름을 정확히 묶는다**(변이 실측 M7): 뒤에 글자를 더한 이름(`…_HISTORY`)도 받던 앞 판은 그 상수가
# 먼저 오는 날 **다른 판을 읽었고**, 이름을 바꾼 변이에서도 조용히 통과했다. 이름 바로 뒤는 형 주석의
# `:` 여야 한다 — 그 한 글자가 「같은 상수인가」를 판정한다.
POLICY_VERSION="$(sed -n 's/^SHIPPED_STRATEGY_BACKTEST_POLICY_VERSION[[:space:]]*:[^=]*=[[:space:]]*"\([^"]*\)".*/\1/p' "$POLICY_SRC" | head -n1)"
[ -n "$POLICY_VERSION" ] \
  || _die "출하 백테스트 정책 판을 ${GAUGE_POLICY_SHIPPED_SOURCE} 에서 읽지 못했다 — 그 상수의 꼴이 바뀌었다. 사본을 적는 대신 이 유도를 고친다" 3
POLICY_FILE="${BIDVECTOR_PROD_REPO_ROOT}/ml-engine/policy/${POLICY_VERSION}.yaml"
[ -r "$POLICY_FILE" ] \
  || _die "출하 판 ${POLICY_VERSION} 의 정책 파일을 읽지 못했다(ml-engine/policy/${POLICY_VERSION}.yaml) — 판과 파일이 어긋났다" 3

_prod_jvm_env_log_free || _die "${_PROD_HTTPCLIENT_LOG_ERR}(runbook §16)" 3
_prod_compose_version_ok || _die "$_PROD_COMPOSE_VER_ERR" 3

_deferred_or_precondition() { [ -n "${_PROD_LOCK_BUSY:-}" ] && echo 4 || echo 3; }
PROJ_FOR_LOCK="${PROJECT:-$BIDVECTOR_PROD_PROJECT}"
_prod_project_lock "$PROJ_FOR_LOCK" || _die "$_PROD_LOCK_ERR" "$(_deferred_or_precondition)"
_prod_lock "$STATE/.lock" "이 상태 디렉터리" || _die "$_PROD_LOCK_ERR" "$(_deferred_or_precondition)"

rel="$(cat "$STATE/current" 2>/dev/null || true)"
[ -n "$rel" ] || _die "반입 기록이 없다($STATE/current) — 반입 전에는 잴 스택이 없다" 3
_prod_valid_tag "$rel" \
  || _die "반입 기록이 release 태그 모양이 아니다($STATE/current) — 손상됐다. 반입 기록을 먼저 본다" 3

pending="$(cat "$STATE/pending" 2>/dev/null || true)"
if [ -n "$pending" ] && [ "$pending" != "$rel" ]; then
  _die "끝나지 않은 반입이 있다(pending=${pending} · current=${rel}) — 먼저 되돌리거나 반입을 마친다" 3
fi

MAN="$STATE/releases/${rel}.manifest"
[ -r "$MAN" ] || _die "release manifest 가 없다: ${rel}(${MAN}) — 반입 기록과 release 기록이 어긋났다" 3
_prod_images_match "$MAN" "$rel" || _die "${_PROD_IMAGE_ERR} — 재지 않는다" 3
# 이 단언이 「걸리는 정책 바이트 == 출하된 그 정책」의 근거다 — 트리가 release 의 커밋이 아니면 거부한다.
_prod_git_sha_match "$MAN" || _die "${_PROD_GIT_SHA_ERR} — 재지 않는다" 3

COMPOSE=("${BIDVECTOR_PROD_COMPOSE[@]}" --env-file "$ENVF")
[ -z "$PROJECT" ] || COMPOSE+=(-p "$PROJECT")
export BIDVECTOR_RELEASE_TAG="$rel"

cfg="$("${COMPOSE[@]}" config --format json 2>/dev/null)" || _die "운영 compose 를 해석하지 못했다" 3
_prod_config_surface_ok "$cfg" || _die "${_PROD_SURFACE_ERR} — 재지 않는다" 3
PROJ="$(printf '%s' "$cfg" | jq -r .name)"
[ -n "$PROJ" ] && [ "$PROJ" != null ] || _die "해석된 compose 프로젝트 이름을 읽지 못했다" 3
[ "$PROJ" = "$PROJ_FOR_LOCK" ] \
  || _die "해석된 프로젝트 이름이 잠금을 잡은 이름과 다르다: ${PROJ} ≠ ${PROJ_FOR_LOCK}" 3

_prod_oneoff_residue "$PROJ" || _die "${_PROD_ONEOFF_ERR}" 3

ONEOFF_NAME="${PROJ}-app-run-sample-gauge"
clash="$(docker ps -aq --filter "name=^${ONEOFF_NAME}$" 2>/dev/null)" \
  || _die "일회 컨테이너 이름 충돌을 세지 못했다(docker ps 실패) — 판정 불가" 3
[ -z "$clash" ] \
  || _die "일회 컨테이너 이름 ${ONEOFF_NAME} 를 이미 다른 컨테이너가 쓰고 있다 — 'docker ps -a --filter name=^${ONEOFF_NAME}\$' 로 보고 치운 뒤 다시" 3

# **host 여력은 마지막 전제다 — 자리를 잡은 뒤에 잰다**(승격 래퍼와 같은 사유). 읽는 자리를 인자로
# 빼는 것도 같은 사유다(가드가 거절 갈래를 재려면 host 상태에 기대지 않아야 한다).
BIDVECTOR_MEMINFO="${BIDVECTOR_MEMINFO:-/proc/meminfo}"
[ -r "$BIDVECTOR_MEMINFO" ] \
  || _die "메모리 정보를 읽지 못했다: ${BIDVECTOR_MEMINFO} — host 여력을 판정할 수 없다" 3
_avail_mb="$(awk '/^MemAvailable:/ {print int($2/1024)}' "$BIDVECTOR_MEMINFO")"
_swapfree_mb="$(awk '/^SwapFree:/ {print int($2/1024)}' "$BIDVECTOR_MEMINFO")"
_floor_mb=$(( GAUGE_HOST_APP_MEM_MB + GAUGE_HOST_HEADROOM_MB ))
[ "${_avail_mb:-0}" -ge "$_floor_mb" ] \
  || _die "available 메모리가 ${_floor_mb}MB 미만이다(${_avail_mb}MB) — 이 host 는 earlyoom 이 java 를 먼저 죽인 기록이 있다. 기다린 뒤 다시(runbook §16)" 3
[ "${_swapfree_mb:-0}" -ge "$GAUGE_HOST_SWAPFREE_MIN_MB" ] \
  || _die "swap 여유가 ${GAUGE_HOST_SWAPFREE_MIN_MB}MB 미만이다(${_swapfree_mb}MB) — 기다린 뒤 다시(runbook §16)" 3
unset _avail_mb _swapfree_mb _floor_mb

_meminfo_note=""
[ "$BIDVECTOR_MEMINFO" = /proc/meminfo ] || _meminfo_note=" · meminfo ${BIDVECTOR_MEMINFO}(기본이 아니다)"
echo "sample-gauge: release ${rel} · 프로젝트 ${PROJ} · 문턱 ${POLICY_VERSION} · 쓰기 0${_meminfo_note}"

_gauge_on_signal() {
  local sig="$1"
  trap - TERM INT HUP
  docker rm -f "$ONEOFF_NAME" >/dev/null 2>&1 || true
  echo "sample-gauge: ${sig} 로 끝났다 — 이 run 의 일회 컨테이너 ${ONEOFF_NAME} 를 치웠다. **쓰기 0** 이므로 되돌릴 것이 없다. 다음 run 이 처음부터 다시 센다" >&2
  kill -s "$sig" $$
}
trap '_gauge_on_signal TERM' TERM
trap '_gauge_on_signal INT' INT
trap '_gauge_on_signal HUP' HUP

# **서비스 키 env 를 주지 않는다** — 계기판은 조달청을 부르지 않는다. 메모리 한도도 덮지 않는다
# (행을 흘려 세므로 app 서비스의 한도 그대로 돈다). `-T` — 의사 TTY 를 주지 않는다(비대화 러너).
# 정책 파일은 `:ro` 다 — 러너가 그 바이트를 고칠 길을 주지 않는다.
set +e
"${COMPOSE[@]}" run --rm -T --no-deps --pull never --name "$ONEOFF_NAME" \
  -v "${POLICY_FILE}:${GAUGE_POLICY_IN_CONTAINER}:ro" \
  -e SPRING_MAIN_WEB_APPLICATION_TYPE=none \
  app \
  --bidvector.sample-gauge.mode=once \
  --bidvector.sample-gauge.backtest-policy-file="$GAUGE_POLICY_IN_CONTAINER" \
  --bidvector.sample-gauge.fetch-size="$GAUGE_FETCH_SIZE"
rc=$?
set -e
trap - TERM INT HUP

# **가지는 한 줄씩이다** — 가드의 종료 코드 등식이 가지 수의 분모를 `case` 본문의 줄 수로 센다.
# 통과 갈래는 `exit "$rc"` 로 내 번역 값(7)과 러너 값(0·1)이 문면에서도 갈린다.
_gauge_report_failed() {
  echo "sample-gauge: 러너가 FAILED 로 끝났다 — 결말 줄의 사유 토큰을 본다. **쓰기 0** 이다. 'GATE_POLICY_*' 면 문턱을 읽지 못한 것이고(마운트 또는 정책 판), 그 밖은 저장소 예외다" >&2
}

_gauge_report_unknown() {
  echo "sample-gauge: 러너가 예상 밖의 종료 코드 ${1} 를 냈다 — 계기판은 0·1 만 낸다. 'docker run' 자신의 실패(125·126·127) · 일회 컨테이너가 신호로 죽어 돌아온 128+n · cgroup OOM(137)이 여기 온다. **쓰기 0** 이므로 되돌릴 것은 없다. **7** 로 낸다(SuccessExitStatus 밖이라 경보가 운다 — runbook §16 의 표)" >&2
}

case "$rc" in
  0) exit "$rc" ;;
  1) _gauge_report_failed; exit "$rc" ;;
  *) _gauge_report_unknown "$rc"; exit 7 ;;
esac
