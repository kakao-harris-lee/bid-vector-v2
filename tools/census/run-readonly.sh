#!/usr/bin/env bash
# M17/17F — 운영 DB 를 **읽기 전용으로** 묻는 얇은 통로. 질의는 인자로 받은 `.sql` 하나가 갖고,
# 이 파일은 그 질의를 **어디로 보낼지**만 정한다(17F scope D-1).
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
# **가드가 질의를 실제로 막는다**(runbook §14.5 ④ 가 산 자리 — `|| { …; false; }` 는 `$?` 만
# 세우고 다음 줄이 그대로 돌았다). 여기서는 `set -e` 와 `if … then … fi` 둘 다 쓴다.
#
# 쓰기는 질의 쪽이 `BEGIN READ ONLY` 로 막는다 — 이 스크립트는 그 선언을 대신하지 않는다
# (두 자리에 같은 규율을 두면 한쪽만 고쳐지는 날이 온다). `.sql` 이 그 선언을 갖는지는
# 아래 전건 검사가 본다.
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

# 질의가 **읽기 전용 트랜잭션을 스스로 선언하는지** 본다. 선언이 없는 파일은 보내지 않는다 —
# 이 통로로 쓰기가 나가는 길을 전건에서 끊는다.
if ! command grep -qiE '^[[:space:]]*BEGIN[[:space:]]+READ[[:space:]]+ONLY[[:space:]]*;' "$sql"; then
  echo "run-readonly: ${sql} 이 'BEGIN READ ONLY;' 로 시작하지 않는다 — 보내지 않았다" >&2
  exit 2
fi

_census_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
# shellcheck source=/dev/null
. "${_census_root}/tools/prod-env.sh"

if [ -z "${BIDVECTOR_PROD_PROJECT:-}" ]; then
  echo "run-readonly: compose 파일에서 프로젝트 이름을 읽지 못했다 — 질의하지 않았다" >&2
  exit 3
fi

_census_container="${BIDVECTOR_PROD_PROJECT}-postgres-1"
if [ "$(docker inspect -f '{{.State.Running}}' "$_census_container" 2>/dev/null || echo false)" != true ]; then
  echo "run-readonly: ${_census_container} 가 돌고 있지 않다 — 질의하지 않았다" >&2
  exit 3
fi

# `-q` 는 `BEGIN`·`SET`·`COMMIT` 의 명령 태그를 지운다(표만 남는다). `-At -F '|'` 는
# 칸 구분이 파이프인 평문 — 산출물이 markdown 표 줄이라 그대로 쓴다.
docker exec -i "$_census_container" \
  sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -q -v ON_ERROR_STOP=1 -At -F "|"' < "$sql"
