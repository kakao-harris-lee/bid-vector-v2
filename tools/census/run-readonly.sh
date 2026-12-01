#!/usr/bin/env bash
# M17/17F — 운영 DB 를 **읽기 전용으로** 묻는 얇은 통로. 질의는 인자로 받은 `.sql` 하나가 갖고,
# 이 파일은 그 질의를 **어디로, 어떤 세션 속성으로** 보낼지를 정한다(17F scope D-1).
#
# 왜 이 꼴인가 — runbook §14.5 ④ · §15.10 이 쓰는 통로와 같은 자리(운영 compose 의 postgres
# 컨테이너 안 psql)이되, **운영 env 파일을 아예 열지 않는다**:
#
#   - 프로젝트 이름: `tools/prod-env.sh` 가 **compose 파일의 `name:`** 에서 뽑는다
#     (`BIDVECTOR_PROD_PROJECT`). 저장소 안의 값이라 env 파일이 필요 없고, 리터럴로 박는 것도
#     아니라 compose 가 이름을 바꾸는 날 이 스크립트가 따라간다.
#   - DB 사용자·DB 이름: **컨테이너 안에서** 그 컨테이너 자신의 환경변수로 읽는다. 두 값이 이
#     셸·이 로그·이 저장소 어디에도 들어오지 않는다(접속 문자열·비밀번호 0).
#
# **쓰기 차단은 문자열이 아니라 세션 속성이다**(cr r1 H-4 · vr r1 F-3). 앞 판은 `.sql` 안에
# `BEGIN READ ONLY;` 줄이 **있는가**만 봤고, 그 술어는 네 꼴을 그대로 통과시켰다(실측):
# BEGIN 앞의 DML · COMMIT 뒤의 DML · `\!` 셸 실행 · `SET SESSION CHARACTERISTICS … READ WRITE`.
# CLAUDE.md 하네스 절의 「게이트 술어는 문자열이 아니라 구조로 닫는다」에 걸리는 자리였다.
#
# 이제 세 겹이고, **첫 겹이 본체**다.
#
#   ① 접속 자체를 읽기 전용으로 연다 — `PGOPTIONS='-c default_transaction_read_only=on'`.
#      파일 내용과 무관하게 **모든** 트랜잭션이 읽기 전용으로 시작한다. 위 네 꼴 가운데 셋
#      (BEGIN 앞·COMMIT 뒤의 DML · 명시적 READ WRITE 트랜잭션)이 여기서 DB 에 거절된다.
#   ② 세션 기본값을 **되돌리는 줄**을 거절한다 — 접속 계정이 컨테이너의 `POSTGRES_USER`
#      (슈퍼유저)라 `SET` 으로 ①을 끌 수 있다. 끄는 줄은 리뷰에 보이는 줄이고, 여기서 끊는다.
#   ③ psql 메타명령(`\` 로 시작하는 줄)을 거절한다 — `\!` 는 컨테이너 안에서 셸을 돌리므로
#      SQL 읽기 전용성과 무관하게 열려 있던 구멍이다. `\copy` 도 같은 줄에서 막힌다.
#
# **남는 구멍을 숨기지 않는다.** ①은 USERSET GUC 라 슈퍼유저 접속에서 원리상 되돌릴 수 있고
# (버릴 컨테이너 실측: ②를 건너뛰면 `SET` 한 줄로 꺼지고 그 뒤 DELETE 가 선다), ②·②′·③ 은
# 열거라서 **그 목록 밖의 표면은 열려 있다**. 하드 경계는 **읽기 전용 role 로 접속하는 것**인데
# 그 role 을 만드는 일 자체가 운영 DB 쓰기라 이 slice 의 out_of_scope 다. 더 근본적으로,
# `docker exec` 를 부를 수 있는 사람은 이 스크립트를 거치지 않고도 같은 컨테이너에 들어간다 —
# 이 게이트가 막는 것은 **부주의한 `.sql`** 이지 권한을 가진 사람이 아니다. 알려진 제한으로
# 산출물 문서에 적는다.
#
# `BEGIN READ ONLY;` 선언 검사는 **위생 검사로 남긴다**(④). 방어의 근거가 아니다.
#
# **가드가 질의를 실제로 막는다**(runbook §14.5 ④ 가 산 자리 — `|| { …; false; }` 는 `$?` 만
# 세우고 다음 줄이 그대로 돌았다). 여기서는 `set -e` 와 `if … then … fi` 둘 다 쓴다.
#
# 사용:
#   bash tools/census/run-readonly.sh tools/census/policy-pack-census.sql
#   bash tools/census/run-readonly.sh tools/census/sample-window-coverage.sql
set -euo pipefail

sql="${1:-}"
if [ -z "$sql" ] || [ ! -r "$sql" ]; then
  echo "run-readonly: 읽을 .sql 경로를 하나 줘라(예: tools/census/policy-pack-census.sql)" >&2
  exit 2
fi

# ② 세션의 읽기 전용 기본값에 **닿는** 어휘. 주석 안에 있어도 거절한다 — 이 검사는 「이 파일이
#    그런 줄을 담고 있는가」이지 「그 줄이 실행되는가」가 아니다(후자를 텍스트로 판정하려면
#    SQL 파서가 필요하고, 그것이 앞 판이 틀린 자리다).
#
#    **이 겹은 열거다.** GUC 에 닿는 표면 넷(`SET`/`RESET` 의 이름 · 트랜잭션 특성 구문 ·
#    `set_config()` · 서버 쪽에서 문자열을 실행하는 `DO`)을 이름으로 막는다. 이름을 런타임에
#    조립하는 꼴은 **닫히지 않는다**(실측 — 알려진 제한). 그래서 ①이 본체이고 이것은 둘째 겹이다.
if command grep -qiE '(default_transaction_read_only|SESSION[[:space:]]+CHARACTERISTICS|READ[[:space:]]+WRITE|set_config|^[[:space:]]*DO[[:space:]])' -- "$sql"; then
  echo "run-readonly: ${sql} 에 세션 읽기 전용에 닿는 어휘가 있다 — 보내지 않았다" >&2
  exit 2
fi

# ②′ **읽기 전용 트랜잭션이 막지 않는 서버 쪽 부수효과**. 실측으로 찾은 자리는
#     `COPY … TO PROGRAM` 이다 — 표에 쓰지 않으므로 ①이 통과시키는데 컨테이너 안에서 셸을
#     돌린다(버릴 컨테이너에서 파일이 실제로 생겼다). 같은 부류(대용량 객체 · 서버 파일 함수 ·
#     dblink · 확장 설치)를 함께 막는다. 이 census 는 그 가운데 어느 것도 쓰지 않는다.
if command grep -qiE '(^|[^[:alnum:]_])(COPY|PROGRAM|lo_import|lo_export|pg_read_file|pg_read_binary_file|pg_ls_dir|pg_file_write|dblink|CREATE[[:space:]]+EXTENSION)([^[:alnum:]_]|$)' -- "$sql"; then
  echo "run-readonly: ${sql} 에 서버 쪽 부수효과 표면(COPY·서버 파일·dblink 류)이 있다 — 보내지 않았다" >&2
  exit 2
fi

# ③ psql 메타명령. `\!` 는 컨테이너 안 셸 실행이고 `\copy` 는 클라이언트 쪽 쓰기다.
if command grep -qE '^[[:space:]]*\\' -- "$sql"; then
  echo "run-readonly: ${sql} 에 psql 메타명령 줄(\\…)이 있다 — 보내지 않았다" >&2
  exit 2
fi

# ④ 위생 검사 — 질의가 읽기 전용 트랜잭션을 스스로 선언하는가. **방어의 근거가 아니다**(위 주석).
if ! command grep -qiE '^[[:space:]]*BEGIN[[:space:]]+READ[[:space:]]+ONLY[[:space:]]*;' -- "$sql"; then
  echo "run-readonly: ${sql} 에 'BEGIN READ ONLY;' 선언이 없다 — 보내지 않았다" >&2
  exit 2
fi

_census_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
# shellcheck source=/dev/null
. "${_census_root}/tools/prod-env.sh"

if [ -z "${BIDVECTOR_PROD_PROJECT:-}" ]; then
  echo "run-readonly: compose 파일에서 프로젝트 이름을 읽지 못했다 — 질의하지 않았다" >&2
  exit 3
fi

# 접속 대상은 이 스크립트의 인자가 아니다 — 운영 compose 의 postgres 컨테이너 하나다.
# 환경변수로 덮어쓸 수 있게 두면 이 통로가 아무 DB 로나 향한다(그 축을 열지 않는다).
_census_container="${BIDVECTOR_PROD_PROJECT}-postgres-1"

# `docker inspect` 의 **종료 코드와 출력을 가른다**(cr r1 L-2) — 앞 판은 권한 오류·데몬 부재·
# 오타를 전부 「돌고 있지 않다」로 보고했다.
if _census_state="$(docker inspect -f '{{.State.Running}}' "$_census_container" 2>&1)"; then
  if [ "$_census_state" != true ]; then
    echo "run-readonly: ${_census_container} 가 돌고 있지 않다(State.Running=${_census_state}) — 질의하지 않았다" >&2
    exit 3
  fi
else
  echo "run-readonly: ${_census_container} 조회 실패 — docker 가 낸 말: ${_census_state}" >&2
  exit 3
fi

# ① 세션을 읽기 전용으로 연다. `-q` 는 `BEGIN`·`SET`·`COMMIT` 의 명령 태그를 지우고
# `-At -F '|'` 는 칸 구분이 파이프인 평문이다 — 산출물이 markdown 표 줄이라 그대로 쓴다.
docker exec -i -e PGOPTIONS='-c default_transaction_read_only=on' "$_census_container" \
  sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -q -v ON_ERROR_STOP=1 -At -F "|"' < "$sql"
