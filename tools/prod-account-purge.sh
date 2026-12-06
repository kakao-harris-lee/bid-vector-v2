#!/usr/bin/env bash
# M17/17E — 운영 스택에서 **탈퇴 파기 일회 러너**를 한 번 돌린다(runbook §4.5).
#
#     ./tools/prod-account-purge.sh --env-file <운영 env> --state-dir <디렉터리> \
#         --owner-credential-file <0400 파일> --owner-username <표 소유자> \
#         [--project <이름>] [--max-accounts <N>]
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
#    백업 복원 말고는 돌아오지 않는다. 그래서 전제가 둘 더 있다 — **지우려는 DB 가 이 스택이
#    가리키는 그 DB 인가**(`_prod_app_db_matches`)와 **돌고 있는 app 이 실제로 붙은 DB 인가**
#    (해석값이 아니라 컨테이너 실측 — 둘이 함께 바뀌는 길을 닫는다). 아니면 한 행도 지우기 전에 선다.
#
# 종료 코드 — 러너 넷(0·1·2·5)과 이 래퍼의 셋(3·4·7)이 **겹치지 않는다**(가드가 등식으로 잰다).
#
#   0 `COMPLETE` — 창이 지난 계정 전수를 지웠다. **대상이 0 이어도 0 이다**
#   1 `FAILED` — 러너 예외 · 기동 거부. **그 run 에서 커밋된 계정은 완결이다**(계정마다 한 트랜잭션)
#   2 `INCOMPLETE` — 계정 하나 이상이 실패했거나 FK 순환으로 아무것도 지우지 못했다. 그 계정은
#     다음 run 이 다시 집는다(부분 파기가 커밋되지 않는다)
#   3 이 스크립트의 전제 실패 — **한 행도 지우지 않았다**
#   4 **미뤘다**(잠금 경합 — 수집·승격·반입이 도는 동안은 여기로 온다. 설계된 정상)
#   5 `REFUSED_TOO_MANY` — **제동**. 창이 지난 대상이 상한을 넘어 **한 행도 지우지 않았다**.
#     운영자가 수를 확인한 뒤 `--max-accounts <N>` 으로 그 run 에 한해 올린다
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
ENVF="" STATE="" PROJECT="" OWNER_CRED_FILE="" OWNER_USER="" MAX_ACCOUNTS=""
while [ "$#" -gt 0 ]; do
  case "$1" in
    --env-file) _need "$@"; ENVF="$2"; shift 2 ;;
    --state-dir) _need "$@"; STATE="$2"; shift 2 ;;
    --project) _need "$@"; PROJECT="$2"; shift 2 ;;
    --owner-credential-file) _need "$@"; OWNER_CRED_FILE="$2"; shift 2 ;;
    --owner-username) _need "$@"; OWNER_USER="$2"; shift 2 ;;
    --max-accounts) _need "$@"; MAX_ACCOUNTS="$2"; shift 2 ;;
    *) _die "알 수 없는 인자: $1" 3 ;;
  esac
done
[ -n "$ENVF" ] && [ -n "$STATE" ] && [ -n "$OWNER_CRED_FILE" ] && [ -n "$OWNER_USER" ] \
  || _die "사용법: $0 --env-file <운영 env> --state-dir <디렉터리> --owner-credential-file <파일> --owner-username <표 소유자> [--project <이름>] [--max-accounts <N>]" 3
[ -r "$ENVF" ] || _die "운영 env 파일을 읽지 못했다: $ENVF" 3
[ -r "$OWNER_CRED_FILE" ] || _die "소유자 자격 파일을 읽지 못했다: $OWNER_CRED_FILE" 3
# **모양을 여기서 거른다** — 러너까지 가서 바인딩 실패로 죽으면 그 run 은 `1`(러너 예외)이 되고,
# 운영자가 보는 것은 「파기가 터졌다」다. 인자 실수는 전제 실패(3)여야 한다.
case "${MAX_ACCOUNTS:-1}" in
  ''|*[!0-9]*|0) _die "--max-accounts 는 1 이상의 정수여야 한다: $MAX_ACCOUNTS" 3 ;;
esac
# **자릿수에도 상한을 둔다**(cr r2 LOW). 위 셋은 `99999999999999` 를 통과시키고, 그 값은 러너의
# `Int` 바인딩에서 죽어 `1`(러너 예외)이 된다 — 바로 위 주석이 배제한다고 적은 그 결말이다.
[ "${#MAX_ACCOUNTS}" -le 9 ] || _die "--max-accounts 가 너무 크다(자릿수 ${#MAX_ACCOUNTS}): $MAX_ACCOUNTS" 3

# 자격 파일의 권한은 **0400** 이다(runbook §4.5 가 그렇게 적고 설치가 그렇게 둔다). 넓으면
# 거절한다 — 반입 사용자 말고 누구든 읽을 수 있는 자격으로 되돌릴 수 없는 삭제를 돌리지 않는다.
cred_mode="$(stat -c '%a' "$OWNER_CRED_FILE" 2>/dev/null || true)"
[ "$cred_mode" = "400" ] || _die "소유자 자격 파일 권한이 0400 이 아니다(${cred_mode:-판정 불가}): $OWNER_CRED_FILE" 3

# **값은 변수로만 산다** — 읽어서 export 하고 `-e NAME` 으로 이름만 싣는다.
#
# 읽기와 빈 값 검사를 **추적이 꺼진 범위**에 함께 가둔다(code-review r1 MEDIUM · Codex r1 high).
# 앞 판은 `VAR="$(cat …)"` 였고 그 줄 위 주석이 「`set -x` 를 켜도 값이 찍히지 않는다」고 단언했는데,
# bash 의 xtrace 는 대입을 **확장된 값으로** 찍는다(`+ VAR=<값>`). 다음 줄의 `[ -n "$VAR" ]` 도
# 확장된 인자를 찍는다. 운영자가 디버그로 `-x` 를 한 번 켜면 표 소유자 자격이 stderr·journal 에
# 축어로 남는 자리였다. `local -` 가 `set +x` 를 이 함수 안에만 살게 한다(`prod-env.sh` 의 해석
# 구간과 같은 수법).
#
# `read` 는 끝 줄바꿈이 없는 파일에서 1 을 내므로 그 종료 코드로 판정하지 않는다 — 판정은 **값이
# 비었는가** 하나다.
_purge_read_credential() { # <자격 파일>
  local -
  set +x
  IFS= read -r BIDVECTOR_PERSISTENCE_CREDENTIAL < "$1" || true
  [ -n "$BIDVECTOR_PERSISTENCE_CREDENTIAL" ] || return 1
  export BIDVECTOR_PERSISTENCE_CREDENTIAL
}
_purge_read_credential "$OWNER_CRED_FILE" || _die "소유자 자격 파일이 비어 있다: $OWNER_CRED_FILE" 3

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

# ── 그리고 **돌고 있는 app** 이 실제로 붙은 DB 인가 ───────────────────────────
# 위 대조만으로는 닫히지 않는다(Codex r1 blocker): 비교하는 두 값이 **같은 `compose config`**
# 에서 나오므로, 운영 env 의 DB 이름과 app 의 JDBC URL 이 **함께** 바뀌면 둘은 여전히 같다. 그때
# 실행 중인 app 은 **옛 DB** 를 쓰고 이 러너는 **새 DB** 의 계정 행을 지운다.
#
# 그래서 해석값이 아니라 **지금 돌고 있는 컨테이너의 설정**을 실측해 같은 술어에 건다. env 를
# 반입 뒤에 통째로 바꿔도 돌고 있는 컨테이너의 값은 바뀌지 않으므로 어긋남이 드러난다.
#
# **변수 하나만 꺼낸다** — 전체 env 덤프는 다른 자격을 함께 끌고 온다. 거르기를 서식 안에서
# 끝내므로 셸 변수에 그 하나만 담긴다(값에 `=` 가 들어 있어도 보존된다 — `?currentSchema=…`
# 가 그 꼴이고, 그 축이 이 대조의 핵심이다).
#
# **판정 불가는 「같다」가 아니다**: 컨테이너가 없거나(스택이 내려가 있다) 둘 이상이거나 조회가
# 실패하거나 값이 비면 전부 전제 실패(3)다 — 되돌릴 수 없는 삭제 앞에서는 모르는 것을 통과로
# 접지 않는다.
_purge_running_app_jdbc() { # <컨테이너 id> → `_PURGE_RUNNING_JDBC`
  local -
  set +x
  local cid="$1" out
  out="$(docker inspect --type container -f "$_PURGE_ENV_TEMPLATE" "$cid" 2>/dev/null)" || return 2
  [ "$(printf '%s' "$out" | command grep -c .)" = 1 ] || return 3
  _PURGE_RUNNING_JDBC="$(printf '%s' "$out" | command grep . | head -n1)"
  # **대조와 고정도 이 안에서 한다**(cr r2 LOW · verifier r2 N-2). 밖에 두면 추적을 켠 세계에서
  # `+ _prod_app_db_matches <URL 전문>` 과 `+ BIDVECTOR_PERSISTENCE_JDBCURL=<URL 전문>` 이 찍힌다 —
  # 그 URL 에 자격이 실릴 수 있다는 것이 이 대조가 존재하는 이유 그 자체다(문면 가림은 xtrace
  # 아래에서 무력하다). 판정과 고정이 한 자리에 있으므로 「검증한 값만 러너에 간다」도 그대로다.
  _prod_app_db_matches "$_PURGE_RUNNING_JDBC" "$_PROD_RELEASE_PGDB" || return 4
  BIDVECTOR_PERSISTENCE_JDBCURL="$_PURGE_RUNNING_JDBC"
  export BIDVECTOR_PERSISTENCE_JDBCURL
  return 0
}
# 서식은 `.Config.Env` 를 돌며 **이름이 같은 항목 하나**의 값만 낸다. `index … 1` 로 끝내면 값
# 안의 첫 `=` 에서 잘린다 — `join (slice …) "="` 가 그것을 되돌린다.
_PURGE_ENV_TEMPLATE='{{range .Config.Env}}{{if eq (index (split . "=") 0) "BIDVECTOR_PERSISTENCE_JDBCURL"}}{{join (slice (split . "=") 1) "="}}{{println}}{{end}}{{end}}'

APP_CID="$("${COMPOSE[@]}" ps -q app 2>/dev/null || true)"
[ -n "$APP_CID" ] || _die "실행 중인 app 컨테이너가 없다 — 지울 DB 를 실측할 수 없다. 지우지 않았다(질의 0 회)" 3
[ "$(printf '%s\n' "$APP_CID" | command grep -c .)" = 1 ] \
  || _die "app 컨테이너가 둘 이상이다 — 어느 연결이 참인지 판정할 수 없다. 지우지 않았다(질의 0 회)" 3
# 갈래를 **종료 코드로** 가른다 — 둘 다 전제 실패(3)지만 운영자가 읽는 사유가 다르다.
_purge_running_app_jdbc "$APP_CID" || case "$?" in
  4) _die "돌고 있는 app 이 붙은 DB 가 지울 대상과 다르다(${_PROD_APP_DB_SHOWN} ≠ ${_PROD_APP_DB_WANT}) — 반입 뒤 설정이 바뀌어 **다른 DB** 의 계정 행을 지울 수 있다. 지우지 않았다(질의 0 회)" 3 ;;
  *) _die "돌고 있는 app 의 연결 설정을 읽지 못했다(컨테이너 ${APP_CID}) — 판정 불가라 지우지 않았다(질의 0 회)" 3 ;;
esac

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
RUNNER_ARGS=(--bidvector.purge.mode=once)
# **상한은 준 때만 싣는다** — 주지 않으면 러너가 정책 값을 쓴다(기본이 두 자리에 있지 않다).
[ -z "$MAX_ACCOUNTS" ] || RUNNER_ARGS+=(--bidvector.purge.max-accounts="$MAX_ACCOUNTS")
RUNNER_ARGS+=(--bidvector.persistence.username="$OWNER_USER")

"${COMPOSE[@]}" run --rm -T --no-deps --pull never --name "$ONEOFF_NAME" \
  -e SPRING_MAIN_WEB_APPLICATION_TYPE=none \
  -e BIDVECTOR_PERSISTENCE_CREDENTIAL \
  -e BIDVECTOR_PERSISTENCE_JDBCURL \
  app \
  "${RUNNER_ARGS[@]}"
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

_purge_report_refused_too_many() {
  echo "account-purge: **제동이 섰다** — 창이 지난 대상이 상한을 넘어 **한 행도 지우지 않았다**. 닫힌 계정 수를 먼저 확인한다(runbook §4.5 의 질의). 수가 맞으면 '--max-accounts <N>' 으로 그 run 에 한해 올린다 — 기본값을 바꾸지 않는다" >&2
}

_purge_report_unknown() {
  echo "account-purge: 러너가 예상 밖의 종료 코드 ${1} 를 냈다 — 파기는 0·1·2·5 만 낸다. 'docker run' 자신의 실패(125·126·127) · 일회 컨테이너가 신호로 죽어 돌아온 128+n · cgroup OOM(137)이 여기 온다. 그때까지 커밋된 계정은 완결이다. **7** 로 낸다(SuccessExitStatus 밖이라 경보가 운다 — runbook §4.5 의 표)" >&2
}

case "$rc" in
  0) exit "$rc" ;;
  1) _purge_report_failed; exit "$rc" ;;
  2) _purge_report_incomplete; exit "$rc" ;;
  5) _purge_report_refused_too_many; exit "$rc" ;;
  *) _purge_report_unknown "$rc"; exit 7 ;;
esac
