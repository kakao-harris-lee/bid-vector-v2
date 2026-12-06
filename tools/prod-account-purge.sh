#!/usr/bin/env bash
# M17/17E — 운영 스택에서 **탈퇴 파기 일회 러너**를 한 번 돌린다(runbook §4.5).
#
#     ./tools/prod-account-purge.sh --env-file <운영 env> --state-dir <디렉터리> \
#         --owner-credential-file <0400 파일> --owner-username <표 소유자> [--project <이름>]
#
# 모양은 `tools/prod-sample-gauge.sh` 와 같다 — 같은 compose 파일 셋 · 같은 잠금 둘 · manifest 이미지
# ID · 반입 트리 == 그 release 의 커밋 · 설정 통로 · 잔존·이름 충돌 · 신호 trap · host 여력(전부
# `tools/prod-env.sh` 의 공유 술어다. 사본을 두지 않는다).
#
# **다른 것은 둘이다.**
#
# ① **소유자 자격으로 돈다.** 파기는 런타임 풀을 지나지 않는다 — 앱 역할에는 계정 소유 표의 DELETE
#    권한이 없고(V33 은 GRANT 를 넓히지 않았다) 입찰 이력 셋은 트리거가 표 소유자만 통과시킨다.
#    그래서 이 래퍼만 `bidvector.persistence.{username,credential}` 을 덮는다. 자격 **값**은
#    `-e NAME` 으로 이름만 싣고 값은 이 셸의 환경에서 읽는다 — argv·프로세스 표·`set -x` 어디에도
#    값이 없다(runbook §12 의 규약 그대로).
#
# ② **되돌릴 수 없는 삭제를 한다.** 다른 일회 러너는 틀리면 다시 돌리면 되지만 이 러너가 지운 행은
#    백업 복원 말고는 돌아오지 않는다. 그래서 전제 하나가 더 있다 — **지우려는 DB 가 이 스택이
#    가리키는 그 DB 인가**(`_prod_app_db_matches`). 아니면 한 행도 지우기 전에 선다.
#
# 종료 코드 — 러너 셋(0·1·2)과 이 래퍼의 셋(3·4·7)이 **겹치지 않는다**(가드가 등식으로 잰다).
#
#   0 `COMPLETE` — 창이 지난 계정 전수를 지웠다. **대상이 0 이어도 0 이다**
#   1 `FAILED` — 러너 예외 · 기동 거부. **그 run 에서 커밋된 계정은 완결이다**(계정마다 한 트랜잭션)
#   2 `INCOMPLETE` — 계정 하나 이상이 실패했거나 FK 순환으로 아무것도 지우지 못했다. 그 계정은
#     다음 run 이 다시 집는다(부분 파기가 커밋되지 않는다)
#   3 이 스크립트의 전제 실패 — **한 행도 지우지 않았다**
#   4 **미뤘다**(잠금 경합 — 수집·승격·반입이 도는 동안은 여기로 온다. 설계된 정상)
#   7 **모르는 코드** — 러너의 셋 밖(`docker run` 자신의 실패 125·126·127 · 신호로 죽어 돌아온
#     128+n · cgroup OOM 137). **그때까지 커밋된 계정은 완결이고 나머지는 다음 run 이 집는다**
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"
# shellcheck source=tools/prod-env.sh
. "$REPO_ROOT/tools/prod-env.sh"

_die() { echo "prod-account-purge: $1" >&2; exit "${2:-3}"; }
_need() { [ "$#" -ge 2 ] || _die "$1 에 값이 없다 — 플래그 뒤에 값을 둔다" 3; }

# host 여력 문턱 — 일회 컨테이너는 app 서비스의 한도를 그대로 물려받는다(계기판 래퍼와 같은 사유).
PURGE_HOST_APP_MEM_MB=2048
PURGE_HOST_HEADROOM_MB=2048
PURGE_HOST_SWAPFREE_MIN_MB=2000

# **플래그가 공유 술어보다 둘 많다** — 소유자 자격은 운영 env 에 없다(그 파일의 키 집합은 등식으로
# 잠겨 있고, 앱 역할 자격을 담는 자리다). 그래서 이 래퍼만 제 고리를 돈다(승격 래퍼와 같은 선택).
ENVF="" STATE="" PROJECT="" OWNER_CRED_FILE="" OWNER_USER=""
while [ "$#" -gt 0 ]; do
  case "$1" in
    --env-file) _need "$@"; ENVF="$2"; shift 2 ;;
    --state-dir) _need "$@"; STATE="$2"; shift 2 ;;
    --project) _need "$@"; PROJECT="$2"; shift 2 ;;
    --owner-credential-file) _need "$@"; OWNER_CRED_FILE="$2"; shift 2 ;;
    --owner-username) _need "$@"; OWNER_USER="$2"; shift 2 ;;
    *) _die "알 수 없는 인자: $1" 3 ;;
  esac
done
[ -n "$ENVF" ] && [ -n "$STATE" ] && [ -n "$OWNER_CRED_FILE" ] && [ -n "$OWNER_USER" ] \
  || _die "사용법: $0 --env-file <운영 env> --state-dir <디렉터리> --owner-credential-file <파일> --owner-username <표 소유자> [--project <이름>]" 3
[ -r "$ENVF" ] || _die "운영 env 파일을 읽지 못했다: $ENVF" 3
[ -r "$OWNER_CRED_FILE" ] || _die "소유자 자격 파일을 읽지 못했다: $OWNER_CRED_FILE" 3

# **값은 변수로만 산다** — 읽어서 export 하고 `-e NAME` 으로 이름만 싣는다. 이 줄 뒤로 값이
# argv 에도 로그에도 나오지 않는다(`set -x` 를 켜도 대입 우변은 명령 치환 결과라 값이 찍히지 않게
# 파일에서 바로 읽는다).
BIDVECTOR_PERSISTENCE_CREDENTIAL="$(cat "$OWNER_CRED_FILE")"
[ -n "$BIDVECTOR_PERSISTENCE_CREDENTIAL" ] || _die "소유자 자격 파일이 비어 있다: $OWNER_CRED_FILE" 3
export BIDVECTOR_PERSISTENCE_CREDENTIAL

_prod_jvm_env_log_free || _die "${_PROD_HTTPCLIENT_LOG_ERR}(runbook §4.5)" 3
_prod_compose_version_ok || _die "$_PROD_COMPOSE_VER_ERR" 3

# 잠금 둘과 **미룸(4) ↔ 전제 실패(3) 의 갈림**도 공유 술어가 진다.
_prod_stack_locks "$STATE" "$PROJECT" || _die "$_PROD_LOCK_ERR" "$_PROD_LOCK_EXIT"
PROJ_FOR_LOCK="$_PROD_LOCK_PROJECT"

# release 전제 묶음 — 반입 기록 · 끝나지 않은 반입 · manifest · 이미지 ID · **반입 트리 == 그
# release 의 커밋** · compose 해석과 설정 표면 · 프로젝트 이름 일치 · 일회 컨테이너 잔존.
_prod_release_context "$STATE" "$PROJECT" "$ENVF" "$PROJ_FOR_LOCK" || _die "$_PROD_RELEASE_ERR" 3
rel="$_PROD_RELEASE_REL"
COMPOSE=("${_PROD_RELEASE_COMPOSE[@]}")
PROJ="$_PROD_RELEASE_PROJECT"

# ── 지울 DB == 이 스택이 가리키는 DB 인가 ─────────────────────────────────────
# **되돌릴 수 없는 삭제 앞의 마지막 전제다.** 운영 env 가 반입 뒤 달라져 app 이 **다른 DB** 에 붙어
# 있으면, 소유자 자격을 쥔 이 러너는 그 다른 DB 의 계정 행을 지우고 「다 지웠다」고 보고한다.
#
# 술어와 가림은 `tools/prod-env.sh` 한 자리다 — 17I 가 두 자리에 사본으로 두었던 것을 이 slice 가
# 뽑았고(code-review 17I R6-1), 이 래퍼가 셋째 사용처다. 사본을 짓지 않는다.
_prod_app_db_matches "$_PROD_RELEASE_APP_JDBC" "$_PROD_RELEASE_PGDB" \
  || _die "app 이 붙는 DB 가 지울 대상과 다르다(${_PROD_APP_DB_SHOWN} ≠ ${_PROD_APP_DB_WANT}) — 다른 DB 의 계정 행을 지울 수 있다. 지우지 않았다(질의 0 회)" 3

ONEOFF_NAME="${PROJ}-app-run-account-purge"
_prod_oneoff_name_free "$ONEOFF_NAME" || _die "$_PROD_ONEOFF_NAME_ERR" 3

# **host 여력은 마지막 전제다 — 자리를 잡은 뒤에 잰다**(계기판 래퍼와 같은 사유).
_prod_host_headroom "$(( PURGE_HOST_APP_MEM_MB + PURGE_HOST_HEADROOM_MB ))" "$PURGE_HOST_SWAPFREE_MIN_MB" \
  || _die "${_PROD_HEADROOM_ERR}(runbook §4.5)" 3

echo "account-purge: release ${rel} · 프로젝트 ${PROJ} · 소유자 ${OWNER_USER} · 되돌릴 수 없는 삭제"

_purge_on_signal() {
  local sig="$1"
  trap - TERM INT HUP
  docker rm -f "$ONEOFF_NAME" >/dev/null 2>&1 || true
  echo "account-purge: ${sig} 로 끝났다 — 이 run 의 일회 컨테이너 ${ONEOFF_NAME} 를 치웠다. **계정마다 한 트랜잭션**이라 그때까지 커밋된 계정은 완결이고, 돌다 만 계정은 롤백됐다. 다음 run 이 나머지를 집는다" >&2
  kill -s "$sig" $$
}
trap '_purge_on_signal TERM' TERM
trap '_purge_on_signal INT' INT
trap '_purge_on_signal HUP' HUP

# **자격 이름만 싣는다** — 값은 이 셸의 환경에서 읽힌다(`-e NAME` 꼴). 사용자 이름은 자격이
# 아니므로 인자로 둔다(runbook §12 의 가름 그대로). `-T` — 비대화 러너.
set +e
"${COMPOSE[@]}" run --rm -T --no-deps --pull never --name "$ONEOFF_NAME" \
  -e SPRING_MAIN_WEB_APPLICATION_TYPE=none \
  -e BIDVECTOR_PERSISTENCE_CREDENTIAL \
  app \
  --bidvector.purge.mode=once \
  --bidvector.persistence.username="$OWNER_USER"
rc=$?
set -e
trap - TERM INT HUP

# **가지는 한 줄씩이다** — 가드의 종료 코드 등식이 가지 수의 분모를 `case` 본문의 줄 수로 센다.
# 통과 갈래는 `exit "$rc"` 로 내 번역 값(7)과 러너 값(0·1·2)이 문면에서도 갈린다.
_purge_report_failed() {
  echo "account-purge: 러너가 FAILED 로 끝났다 — 결말 줄의 원인 코드를 본다. **계정마다 한 트랜잭션**이라 반쯤 지워진 계정은 없다. 원인을 본 뒤 다시 돌린다" >&2
}

_purge_report_incomplete() {
  echo "account-purge: 러너가 INCOMPLETE 로 끝났다 — 마침 줄의 'failed' 수(계정 실패) 또는 'cause=cyclic'(FK 순환으로 한 행도 못 지웠다)을 본다. 남은 계정은 다음 run 이 집는다 — 0 으로 접지 않는 이유가 그것이다" >&2
}

_purge_report_unknown() {
  echo "account-purge: 러너가 예상 밖의 종료 코드 ${1} 를 냈다 — 파기는 0·1·2 만 낸다. 'docker run' 자신의 실패(125·126·127) · 일회 컨테이너가 신호로 죽어 돌아온 128+n · cgroup OOM(137)이 여기 온다. 그때까지 커밋된 계정은 완결이다. **7** 로 낸다(SuccessExitStatus 밖이라 경보가 운다 — runbook §4.5 의 표)" >&2
}

case "$rc" in
  0) exit "$rc" ;;
  1) _purge_report_failed; exit "$rc" ;;
  2) _purge_report_incomplete; exit "$rc" ;;
  *) _purge_report_unknown "$rc"; exit 7 ;;
esac
