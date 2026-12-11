#!/usr/bin/env bash
# M17/17F-role — 조사 전용 읽기 역할을 **운영자가 치는** 자리(계약 D-9). 이 저장소에서 **소유자
# 접속을 쓰는 유일한 census 경로**이고, 조사 질의는 이 길로 오지 않는다(`run-readonly.sh` 는 역할
# 접속뿐이다).
#
#     bash tools/census/apply-readonly-role.sh            # 지금 자세만 보고한다(쓰지 않는다)
#     bash tools/census/apply-readonly-role.sh --apply    # 커밋된 역할 SQL 을 친다
#
# **보내는 것은 한 파일이다.** 경로는 이 스크립트의 상수(`tools/census/readonly-role.sql`)이고
# 인자·환경으로 바꿀 수 없다 — 임의 SQL 을 소유자 접속으로 흘릴 수 있는 자리를 만들지 않는다.
# 보내는 바이트는 worktree 가 아니라 **커밋된 blob** 이다(`tools/census/committed-blob.sh`).
#
# **명시 플래그 없이는 쓰지 않는다.** 인자가 없으면 지금 자세를 재서 보고하고 끝난다. 그 보고는
# `run-readonly.sh` 가 매 접속에 쓰는 **같은 질의**(`tools/census/readonly-role-posture.sql`)를
# **역할 접속**으로 보낸 것이다 — 소유자의 눈으로 재면 「세션 주체가 그 역할이다」가 애초에 거짓이라
# 아무것도 재지 못한다.
#
# **적용 뒤 확인 출력은 둘이다**: 역할의 자세와, **접속 규칙에서 역할의 비밀번호·기한을 검사하지 않는 항목 수**.
# 뒤의 것은 D-3 의 전제다 — 비밀번호를 두지 않는 선택이 서려면 망에서 그 역할로 들어오는 길이 없어야
# 한다. **「무인증」을 열거하지 않는다**: `VALID UNTIL` 은 **그 역할의** 비밀번호 계열 인증에서만
# 검사되므로, `ident`·`cert`·`gss` 처럼 역할의 비밀번호를 묻지 않는 방식은 `trust` 가 아니면서도 기한을
# 보지 않는다(`ldap`·`pam`·`radius` 는 비밀번호를 묻되 **역할의 것이 아니다** — 역시 센다).
# 그래서 세는 것은 **loopback 밖에서 오고, 역할의 비밀번호·유효 기한을 검사하지 않으며, 거절도 아닌**
# 줄이다. loopback
# 판정은 주소와 **넷마스크를 함께** 본다. 그 값은 운영 클러스터에서 아직 아무도 읽지 않았고 이 걸음이
# 처음 읽는다. 0 이 아니거나 읽지 못하면 **0 이 아닌 코드로 끝난다**(이 스크립트는 접속 규칙을 고치지
# 않는다 — 운영자 판단이다).
#
# 종료 코드: 0 · 2 = 보내기 전 거절(인자·blob — 접속 0 회) · 3 = 환경을 읽지 못했다 ·
# 4 = **적용 뒤 자세를 재지 못했다**(접속이 거절된다) · 6 = 적용이 실패했다(역할 SQL 은 한 트랜잭션이라
# 아무것도 남지 않는다) · 7 = 적용은 섰는데 **적용 뒤 자세가 어긋난다** · 8 = 적용은 섰는데 **접속 규칙의
# 전제가 서지 않는다**(역할의 비밀번호·기한을 검사하지 않는 줄이 있거나 그 규칙을 읽지 못했다) ·
# 9 = **역할이 걷기 밖의 것을 가리키고 있어 아무것도 치지 않았다**(가드 — 소유 객체·행 보안 정책 등).
# 플래그 없는 보고 모드는
# **언제나 0** 이고, 재지 못한 것과 어긋난 것을 **문면으로** 가른다. 그 밖의 코드는 git 쪽 실패다
# (예: 128 — `pipefail` 아래에서 blob 흘리기가 실패하면 그 코드가 올라온다 · fail-closed).
set -euo pipefail

_census_speaker="apply-readonly-role"

# 보내는 파일도, 접속 주체도 **상수**다(D-9).
_census_role="bidvector_readonly"
_census_role_sql="tools/census/readonly-role.sql"
_census_posture_sql="tools/census/readonly-role-posture.sql"
_census_arg_cap=120000

_census_write=0
case "${1-}" in
  "") : ;;
  --apply) _census_write=1 ;;
  *)
    echo "${_census_speaker}: '${1}' 은 받지 않는다. 쓰는 인자는 '--apply' 하나뿐이고, 보내는 파일(${_census_role_sql})은 이 스크립트의 상수다" >&2
    exit 2 ;;
esac
if [ "$#" -gt 1 ]; then
  echo "${_census_speaker}: 인자가 둘 이상이다 — 보내는 파일은 상수이고 경로를 받지 않는다" >&2
  exit 2
fi

_census_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

# **git 을 부르기 전에** 환경을 닫는다(`GIT_*`·`COMPOSE_*` 를 접두로 비운다).
# shellcheck source=/dev/null
. "${_census_root}/tools/prod-env.sh"
# shellcheck source=/dev/null
. "${_census_root}/tools/census/committed-blob.sh"

_census_head="$(_census_head_commit "$_census_root")" || exit 2
echo "${_census_speaker}: ${_census_head} 의 ${_census_role_sql} 을 고정했다" >&2
_census_blob_ready "$_census_root" "$_census_head" "$_census_role_sql" "$_census_arg_cap" || exit 2
_census_blob_ready "$_census_root" "$_census_head" "$_census_posture_sql" "$_census_arg_cap" || exit 2

if [ -z "${BIDVECTOR_PROD_PROJECT:-}" ]; then
  echo "${_census_speaker}: compose 파일에서 프로젝트 이름을 읽지 못했다 — 접속하지 않았다" >&2
  exit 3
fi
_census_container="${BIDVECTOR_PROD_PROJECT}-postgres-1"

if _census_state="$(docker inspect -f '{{.State.Running}}' "$_census_container" 2>&1)"; then
  if [ "$_census_state" != true ]; then
    echo "${_census_speaker}: ${_census_container} 가 돌고 있지 않다(State.Running=${_census_state}) — 접속하지 않았다" >&2
    exit 3
  fi
else
  echo "${_census_speaker}: ${_census_container} 조회 실패 — docker 가 낸 말: ${_census_state}" >&2
  exit 3
fi

# 소유자 접속 — 이 저장소에서 유일하다. DB 사용자·DB 이름은 **컨테이너 자신의 환경변수**로 컨테이너
# 안에서만 읽힌다(접속 문자열·비밀번호가 이 셸·로그·저장소에 0).
_census_as_owner() { # stdin 의 바이트를 소유자 psql 에 흘린다
  docker exec -i "$_census_container" \
    sh -c 'psql -X -U "$POSTGRES_USER" -d "$POSTGRES_DB" -q -v ON_ERROR_STOP=1 -At -F "|" -c "$(cat)"'
}

# 역할 접속 — 자세 점검 전용이고 `run-readonly.sh` 와 **같은 주체·같은 질의**다.
_census_as_role() {
  docker exec -i "$_census_container" \
    sh -c 'psql -X -U bidvector_readonly -d "$POSTGRES_DB" -q -v ON_ERROR_STOP=1 -At -F "|" -c "$(cat)"'
}

# 보고하고 **셋을 가른다**: 0 잰 결과가 ok · 4 재지 못했다(접속이 거절된다) · 7 쟀는데 어긋났다.
# 자세가 어긋날 때 psql 은 0 을 내므로 종료 코드만 보면 「ok」와 구별되지 않는다 — 요약 줄을 함께 읽는다.
# 앞 판은 그 둘을 한 코드로 접었고, 머리말이 적은 `4` 를 내는 길이 아예 없었다(cr r1 M-4).
_census_posture_report() { # <머리말>
  local posture rc summary
  set +e
  posture="$( { printf '\n'; _census_blob_bytes "$_census_root" "$_census_head" "$_census_posture_sql"; } | _census_as_role 2>&1 )"
  rc=$?
  set -e
  echo "${_census_speaker}: ${1}"
  printf '%s\n' "$posture" | sed 's/^/  /'
  summary="$(printf '%s\n' "$posture" | head -n1)"
  [ "$rc" -eq 0 ] && [ "${summary#posture|}" != "$summary" ] || return 4
  [ "${summary#posture|ok|}" != "$summary" ] || return 7
}

if [ "$_census_write" -eq 0 ]; then
  echo "${_census_speaker}: 쓰지 않는다 — 지금 자세만 보고한다(치려면 --apply)" >&2
  # `_census_posture_report` 는 제 안에서 `set -e` 를 되돌리므로 호출자의 `set +e` 로는 감싸지지
  # 않는다 — `||` 목록 안의 명령은 errexit 가 보지 않는다.
  _census_report_rc=0
  _census_posture_report "지금 자세(역할 ${_census_role})" || _census_report_rc=$?
  case "$_census_report_rc" in
    0) echo "${_census_speaker}: 자세가 맞다 — 칠 것이 없다(그래도 --apply 는 수렴이라 안전하다)" >&2 ;;
    4) echo "${_census_speaker}: 자세를 **재지 못했다** — 역할이 아직 없거나 접속이 거절된다. 세우려면 --apply" >&2 ;;
    *) echo "${_census_speaker}: 역할은 있는데 **자세가 어긋났다**(위 항목 줄을 본다). 다시 치려면 --apply" >&2 ;;
  esac
  exit 0
fi

# **적용** — 커밋된 blob 을 그대로 흘린다. 역할 SQL 이 한 트랜잭션이라 중간에 서면 아무것도 남지 않는다.
set +e
_census_apply_out="$( { printf '\n'; _census_blob_bytes "$_census_root" "$_census_head" "$_census_role_sql"; } | _census_as_owner 2>&1 )"
_census_apply_rc=$?
set -e
if [ "$_census_apply_rc" -ne 0 ]; then
  # **그 가드는 고유 코드로 낸다.** 그 갈래는 「전제가 깨졌다」가 아니라 「사람이 봐야 한다」이고,
  # 처방이 다르다(되돌린 뒤에 다시 친다). 표지는 역할 SQL 의 `RAISE` 문면과 이 파일 사이의 약속이고,
  # 하네스가 그 쌍을 잰다. **문면은 술어를 따라간다** — 술어가 「소유」를 세지 않고 **걷기 밖의 것**을
  # 여집합으로 세므로(정책도 그 안이다) 이 줄도 그 범위로 말한다(cr r5 L-19).
  if printf '%s\n' "$_census_apply_out" | command grep -q 'readonly-role-guard'; then
    echo "${_census_speaker}: **역할이 걷기 밖의 것을 가리키고 있다**(소유 객체 · 행 보안 정책 등) — 아무것도 걷지 않았고 아무것도 치지 않았다(한 트랜잭션이다). 소유권이나 정책을 누가 두었는지 사람이 본다. psql 이 낸 말:" >&2
    printf '%s\n' "$_census_apply_out" | sed 's/^/  /' >&2
    exit 9
  fi
  echo "${_census_speaker}: 적용이 실패했다 — 한 트랜잭션이라 아무것도 남지 않았다. psql 이 낸 말:" >&2
  printf '%s\n' "$_census_apply_out" | sed 's/^/  /' >&2
  exit 6
fi
echo "${_census_speaker}: ${_census_head} 의 ${_census_role_sql} 을 쳤다"

# 확인 ① 역할의 자세.
_census_posture_rc=0
_census_posture_report "적용 뒤 자세(역할 ${_census_role})" || _census_posture_rc=$?

# 확인 ② 접속 규칙에서 **비밀번호를 묻지 않는** 항목 수(D-3 의 전제).
#
# 「무인증」을 열거하지 않고 **비밀번호를 묻는 방식의 양성 목록**으로 닫는다 — 열거는 다음에 생기는
# 방식을 놓치고, 그것이 이 파일의 ② 가 멤버십에서 이미 피한 함정이다. loopback 판정은 주소와
# 넷마스크를 함께 본다: 마스크가 `/8` 보다 성기면(`127.0.0.1/0` 같은 줄) 그 줄은 전 주소 범위를
# 받으므로 loopback 이 아니다. IP 꼴이 아닌 주소(`all`·`samehost`·`samenet`·호스트 이름)는
# **loopback 이 아닌 쪽**으로 센다 — 보수적으로 틀린다.
#
# **이 질의도 `set +e` 안이다.** 앞 판은 이 한 줄만 밖에 두어, psql 이 서면 errexit 가 스크립트를
# 그 자리에서 끝냈다 — 적용한 뒤인데 종료 코드가 「접속 0 회」를 뜻하는 2 로 나왔다(cr r1 M-1).
set +e
_census_hba="$(printf '%s\n' "SELECT 'hba|' || pg_catalog.count(*) FILTER (
         WHERE r.type <> 'local'
           AND r.auth_method NOT IN ('scram-sha-256', 'md5', 'password', 'reject')
           AND NOT CASE
                 WHEN r.address ~ '^[0-9]{1,3}(\.[0-9]{1,3}){3}\$' AND r.netmask ~ '^[0-9]{1,3}(\.[0-9]{1,3}){3}\$'
                   THEN (r.netmask::inet & '255.0.0.0'::inet) = '255.0.0.0'::inet
                        AND (r.address::inet & r.netmask::inet) <<= '127.0.0.0/8'::inet
                 WHEN r.address ~ '^[0-9a-fA-F:]*:[0-9a-fA-F:]*\$' AND r.netmask ~ '^[0-9a-fA-F:]*:[0-9a-fA-F:]*\$'
                   THEN r.netmask::inet = 'ffff:ffff:ffff:ffff:ffff:ffff:ffff:ffff'::inet
                        AND (r.address::inet & r.netmask::inet) = '::1'::inet
                 ELSE false
               END
       )::text || '|' || pg_catalog.count(*) FILTER (WHERE r.error IS NOT NULL)::text
  FROM pg_catalog.pg_hba_file_rules r" | _census_as_owner 2>&1)"
_census_hba_rc=$?
set -e
[ "$_census_hba_rc" -eq 0 ] || _census_hba="hba|읽지 못했다(${_census_hba_rc})|${_census_hba}"
echo "${_census_speaker}: 접속 규칙 — ${_census_hba}  (hba|<역할의 비밀번호·기한을 검사하지 않는 항목 수>|<읽지 못한 줄 수>)"

_census_hba_ok=0
if [ "$_census_hba" = 'hba|0|0' ]; then
  echo "${_census_speaker}: 역할의 비밀번호·기한을 검사하지 않는 줄 0 · 읽지 못한 줄 0 — 비밀번호 없는 역할의 망 경로가 닫혀 있다(D-3 의 전제가 선다)"
else
  _census_hba_ok=8
  echo "${_census_speaker}: **접속 규칙의 전제가 서지 않는다** — 역할의 비밀번호·기한을 검사하지 않는 줄이 있거나 그 규칙을 읽지 못했다. 비밀번호 없는 역할이 망에서 들어올 수 있다. 이 스크립트는 접속 규칙을 고치지 않는다(운영자 판단이다)" >&2
fi

# 셋을 **다 내놓은 뒤에** 코드를 고른다 — 먼저 서면 뒤의 확인이 운영자에게 닿지 않는다.
case "${_census_posture_rc}:${_census_hba_ok}" in
  0:0) exit 0 ;;
  4:*)
    echo "${_census_speaker}: 적용은 섰는데 **적용 뒤 자세를 재지 못했다** — 위 보고를 사람이 본다" >&2
    exit 4 ;;
  7:*)
    echo "${_census_speaker}: 적용은 섰는데 **적용 뒤 자세가 어긋난다** — 위 보고를 사람이 본다" >&2
    exit 7 ;;
  *) exit 8 ;;
esac
