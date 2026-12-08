#!/usr/bin/env bash
# M17/17F — 운영 DB 를 **읽기 전용으로** 묻는 얇은 통로. 질의는 저장소에 **커밋된 blob** 하나가 갖고,
# 이 파일은 그 바이트를 **누구로, 어디로, 어떤 길로** 보낼지를 정한다(17F scope D-1 · 계약 갱신 ① ·
# 17F-role D-8 · D-9).
#
# ── 하드 경계: 접속 주체 (17F-role) ──────────────────────────────────────────────────────
#
# **접속 주체는 `bidvector_readonly` 하나다.** 그 역할은 쓰기 권한이 없고 자격 재료 열을 읽지 못하며,
# 서버에서 프로그램·파일에 닿거나 서버 설정을 남길 수 없다(`tools/census/readonly-role.sql` 이 세운다).
# 이름은 **이 파일의 상수**이고 인자·환경으로 바꿀 수 없다 — `docker exec` 가 호출자의 환경을 컨테이너
# 안으로 옮기지 않으므로 `PGUSER` 같은 변수도 psql 에 닿지 않는다. 인자는 **정확히 하나**(질의 경로)만
# 받는다.
#
# **역할이 없거나 느슨해졌을 때 옛 경로(소유자 접속)로 물러서지 않는다.** 접속할 때마다 역할의 자세를
# 재고(`tools/census/readonly-role-posture.sql` — 역시 커밋된 blob), 어긋나면 **조사 질의를 보내지
# 않는다**. 점검과 질의는 다른 접속이다 — 그 사이에 자세를 바꿀 수 있는 것은 소유자뿐이고 그 주체는
# 이 통로의 경계 밖이다.
#
# 앞 판은 컨테이너의 **소유자(슈퍼유저)** 로 접속했고, 그 위의 읽기 전용 기본값은 질의가 되돌릴 수 있는
# 그물이었다 — 조사 질의를 커밋할 수 있는 저자가 쓰고 · 서버에서 프로그램을 돌리고 · 서버 설정을 남길
# 수 있었다(17F 실측, `OPEN-17F-READONLY-ROLE`). 아래 겹 ①②는 그 판에서 그대로 가져온다.
#
# ── 겹은 둘이고 둘 다 구조다 ─────────────────────────────────────────────────
#
#   ① **메타명령 해석기를 지나지 않는 길로 보낸다.** 질의를 psql 의 스크립트 입력으로 먹이지 않고
#      `-c "<내용>"` 한 문자열로 보내되, **앞에 개행 하나를 붙인다**. psql 은 `-c` 문자열의 **첫
#      바이트**로 「단일 메타명령인가」를 가르므로, 개행이 먼저 오면 그 길이 닫힌다 — 실측: 첫
#      바이트가 `\` 인 파일은 개행 접두 없이는 셸이 돌았고(`\!`) 붙이면 서버 구문 오류다.
#      **다른 문장과 섞인** 메타명령은 개행 없이도 서버 구문 오류였다(`\i`·`\ir`·`\set`·`\watch`·
#      `\gexec`·`\g |cmd`·`\o |cmd`·`\copy`). `-X` 로 `~/.psqlrc` 도 읽지 않는다.
#   ② **worktree 를 아예 읽지 않는다.** 인자는 **저장소 루트 상대 경로 문자열**이고, 보내는 바이트는
#      커밋된 blob 이다. 검사와 전송이 **같은 객체**에서 나오므로 「검사한 파일과 보낸 파일이 다르다」가
#      구성상 불가능하다. 그 술어는 `tools/census/committed-blob.sh` 가 들고(소비자가 둘이라 한 자리에
#      둔다), 그 파일의 머리말이 이 겹이 닫은 다섯 꼴과 `--no-replace-objects` 의 사유를 적는다.
#
# 그 위에 **그물 하나**: 접속을 `PGOPTIONS='-c default_transaction_read_only=on'` 으로 열어 모든
# 트랜잭션이 읽기 전용으로 시작한다. 역할 권한이 하드 경계이고 이 값은 그 앞의 그물이다 — 질의가
# 되돌릴 수 있는 값이라 그것만으로는 아무것도 서지 않는다.
#
# **「커밋됨」은 리뷰가 아니다.** 로컬 커밋 한 번이면 임의 질의가 탄다 — 겹 ②가 주는 것은 「무엇이
# 나갔는지 사후에 안다」와 「미커밋 수정은 타지 않는다」까지다. 악의로 쓴 질의를 막는 것은 **역할
# 권한**이고(위), 통로 스크립트 자신을 고쳐 커밋하는 저자는 리뷰가 본다.
#
# **`GIT_*` 를 git 호출 전에 비운다.** `git -C <트리>` 는 `GIT_DIR` 을 이기지 못한다 — 그 변수 하나면
# 이 술어가 **다른 저장소**를 읽는다. 그래서 `tools/prod-env.sh` 를 **git 호출보다 앞에서** source
# 한다(사본을 만들지 않는다).
#
# **어휘 거절 겹은 없다.** 금지 낱말 열거는 줄바꿈·줄 중간·다른 철자·식별자 이스케이프·문자열 이어
# 붙이기로 전부 열렸고 정상 질의의 열 이름·주석·문자열을 거절하는 오탐을 냈다.
#
# 왜 이 통로인가 — runbook §14.5 ④ · §15.10 이 쓰는 자리(운영 compose 의 postgres 컨테이너 안
# psql)이되 **운영 env 파일을 아예 열지 않는다**: 프로젝트 이름은 `tools/prod-env.sh` 가 compose
# 파일의 `name:` 에서 뽑고, DB 이름은 **컨테이너 자신의 환경변수**로 컨테이너 안에서만 읽힌다. 접속
# 사용자는 이 파일의 상수다(위) — 자격값은 이 셸·로그·저장소 어디에도 없고, 역할에 비밀번호가 없다.
#
# 종료 코드: 2 = 보내기 전 거절(접속 0 회 — 인자·경로·blob, **그리고 `tools/prod-env.sh` 가 템플릿을
# 읽지 못해 서는 자리**: 그 조각이 `return 2` 를 내고 errexit 가 그대로 끝낸다. 「접속 0 회」는 그 세계에서도
# 참이다) · 3 = 환경을 읽지 못했다(프로젝트 이름·컨테이너) · 4 = 자세를 재지 못했다(역할 부재·접속 거절 —
# **조사 질의 접속 0 회**) · 5 = 자세가 어긋났다(점검 접속은 섰고 **조사 질의를 보내지 않았다**) ·
# **git 쪽 실패는 git 의 코드**(예: 128 — `pipefail` 아래에서 blob 흘리기가 실패하면 psql 이 0 을 내도
# 그 코드가 올라온다 · fail-closed) · 그 밖은 psql 의 코드.
#
# 사용 — 인자는 **저장소 루트 상대 경로** 하나이고 그 경로가 `HEAD` 에 커밋돼 있어야 한다(cwd 무관):
#   bash tools/census/run-readonly.sh tools/census/policy-pack-census.sql
#   bash tools/census/run-readonly.sh tools/census/sample-window-coverage.sql
set -euo pipefail

_census_speaker="run-readonly"

# 접속 주체와 자세 점검 질의는 **상수**다(D-9 · D-8).
_census_role="bidvector_readonly"
_census_posture_sql="tools/census/readonly-role-posture.sql"
_census_role_sql="tools/census/readonly-role.sql"
_census_apply="bash tools/census/apply-readonly-role.sh --apply"
# 한 인자에 실리는 바이트의 상한(커널 한계 131072 아래로 여유를 둔다 — 출하 질의 둘은 그 1/4 아래다).
_census_arg_cap=120000

if [ "$#" -ne 1 ]; then
  echo "${_census_speaker}: 인자는 저장소 루트 상대 경로 **하나**다(예: tools/census/policy-pack-census.sql). 접속 주체는 이 스크립트의 상수이고 인자로 바꿀 수 없다" >&2
  exit 2
fi
sql="$1"

_census_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

# **git 을 부르기 전에** 환경을 닫는다(`GIT_*`·`COMPOSE_*` 를 접두로 비운다).
# shellcheck source=/dev/null
. "${_census_root}/tools/prod-env.sh"
# shellcheck source=/dev/null
. "${_census_root}/tools/census/committed-blob.sh"

_census_reject_path "$sql" || exit 2

# ② `HEAD` 를 **한 번** 풀어 그 객체 이름으로 아래 검사와 전송을 모두 돈다.
_census_head="$(_census_head_commit "$_census_root")" || exit 2

# 이 줄은 **고정 사실**만 말한다 — 종류·모드·크기 검사와 컨테이너 확인·자세 점검은 아래에 있으므로,
# 거절된 실행(부재 경로·상한 초과·컨테이너 부재·자세 어긋남)도 이 줄을 남긴다. 「보낸다」로 적으면
# 실행 기록이 보내지 않은 것을 보냈다고 말한다(17F verifier r5 L-1). 무엇이 실제로 나갔는지는 뒤의
# 거절 줄 부재로 읽는다.
echo "${_census_speaker}: ${_census_head} 의 ${sql} 을 고정했다" >&2

_census_blob_ready "$_census_root" "$_census_head" "$sql" "$_census_arg_cap" || exit 2
# 관문 자신도 **커밋된 blob** 이다 — worktree 의 미커밋 수정으로 느슨해질 수 있는 관문은 관문이 아니다.
_census_blob_ready "$_census_root" "$_census_head" "$_census_posture_sql" "$_census_arg_cap" || exit 2

if [ -z "${BIDVECTOR_PROD_PROJECT:-}" ]; then
  echo "${_census_speaker}: compose 파일에서 프로젝트 이름을 읽지 못했다 — 질의하지 않았다" >&2
  exit 3
fi

# 접속 대상은 이 스크립트의 인자가 아니다 — 운영 compose 의 postgres 컨테이너 하나다.
_census_container="${BIDVECTOR_PROD_PROJECT}-postgres-1"

# `docker inspect` 의 **종료 코드와 출력을 가른다** — 권한 오류·데몬 부재·오타를 「돌고 있지
# 않다」로 뭉개지 않는다.
if _census_state="$(docker inspect -f '{{.State.Running}}' "$_census_container" 2>&1)"; then
  if [ "$_census_state" != true ]; then
    echo "${_census_speaker}: ${_census_container} 가 돌고 있지 않다(State.Running=${_census_state}) — 질의하지 않았다" >&2
    exit 3
  fi
else
  echo "${_census_speaker}: ${_census_container} 조회 실패 — docker 가 낸 말: ${_census_state}" >&2
  exit 3
fi

# 커밋된 blob 을 **그대로** 흘린다. 앞의 `printf '\n'` 이 겹 ①의 첫 바이트 자리를 차지한다.
# `$(cat)` 는 컨테이너 안에서 평가되므로 질의가 **이 셸의 argv 에 실리지 않는다**(컨테이너 안
# `psql` 의 argv 에는 실린다 — 커밋된 공개 문면이고 자격값은 거기에도 없다).
# `pipefail` 아래에서 git 쪽 실패가 파이프라인을 세운다.
_census_send() { # <보낼 경로>
  {
    printf '\n'
    _census_blob_bytes "$_census_root" "$_census_head" "$1"
  } | docker exec -i -e PGOPTIONS='-c default_transaction_read_only=on' "$_census_container" \
        sh -c 'psql -X -U bidvector_readonly -d "$POSTGRES_DB" -q -v ON_ERROR_STOP=1 -At -F "|" -c "$(cat)"'
}

# ── 관문: 접속할 때마다 자세를 잰다 ──────────────────────────────────────────────────────
_census_stderr="$(mktemp)" || exit 3
trap 'rm -f "$_census_stderr"' EXIT
set +e
_census_posture="$(_census_send "$_census_posture_sql" 2>"$_census_stderr")"
_census_posture_rc=$?
set -e

_census_summary="$(printf '%s\n' "$_census_posture" | head -n1)"
if [ "$_census_posture_rc" -ne 0 ] || [ "${_census_summary#posture|}" = "$_census_summary" ]; then
  echo "${_census_speaker}: 역할 ${_census_role} 의 자세를 재지 못했다 — 조사 질의를 보내지 않았다. 역할이 없거나 접속이 거절된다면 운영자가 '${_census_apply}' 로 세운다. psql 이 낸 말: $(cat "$_census_stderr")" >&2
  exit 4
fi

if [ "${_census_summary#posture|bad|}" != "$_census_summary" ]; then
  echo "${_census_speaker}: 역할 ${_census_role} 의 자세가 어긋났다 — 조사 질의를 보내지 않았다(옛 소유자 경로로 물러서지 않는다). 어긋난 항목:" >&2
  printf '%s\n' "$_census_posture" | sed -n 's/^bad|/  /p' >&2
  echo "${_census_speaker}: 처방 — 운영자가 '${_census_apply}' 로 다시 친다" >&2
  exit 5
fi

# `posture|ok|<읽히지 않는 표 수>|<세션 주체>` — 세션 주체는 **서버가 말한 값**이다(이 파일의 상수를
# 되읊지 않는다). 둘이 갈리는 세계는 자세 점검의 `session-subject` 항목이 이미 잡는다.
_census_unreadable="$(printf '%s' "$_census_summary" | cut -d'|' -f3)"
_census_subject="$(printf '%s' "$_census_summary" | cut -d'|' -f4)"
echo "${_census_speaker}: 자세 ok — 세션 주체 ${_census_subject} · 읽히지 않는 표 ${_census_unreadable}" >&2
if [ "${_census_unreadable:-0}" -gt 0 ]; then
  echo "${_census_speaker}: public 에 읽히지 않는 표가 ${_census_unreadable} 개 있다(그 역할의 부여 뒤에 생긴 표다) — 그 표를 읽는 질의는 권한 거절로 선다. 처방: 운영자가 '${_census_apply}' 로 다시 친다" >&2
fi

if [ "$sql" = "$_census_role_sql" ]; then
  echo "${_census_speaker}: ${sql} 은 소유자가 치는 파일이다 — 이 통로의 역할 접속으로는 서지 않는다(그대로 보낸다: DB 가 거절한다)" >&2
fi

_census_send "$sql"
