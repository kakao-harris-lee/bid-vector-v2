#!/usr/bin/env bash
# M17/17F — 운영 DB 를 **읽기 전용으로** 묻는 얇은 통로. 질의는 인자로 받은 `.sql` 하나가 갖고,
# 이 파일은 그 질의를 **어디로, 어떤 길로** 보낼지를 정한다(17F scope D-1 · 계약 갱신 ①).
#
# ── 이 통로가 막는 것과 막지 않는 것 (계약 갱신 ①) ─────────────────────────────
#
# 막는 것: **저장소에 커밋된 조사 질의가 실수로 쓰는 일**과 **커밋되지 않은 임의 파일이 이 통로를
# 타는 일**. 막지 않는 것: **악의로 쓴 질의를 저장소에 커밋할 수 있는 저자** — 그 저자는 이 파일도
# 고칠 수 있고, 접속이 슈퍼유저인 한 서버 쪽 설정(`ALTER SYSTEM` · GUC 되돌림)은 질의 문면의
# 열거로 닫히지 않는다(r2 실측). 그 경계의 하드 처방은 쓰기 권한이 없는 로그인 role 이고 그것을
# 만드는 일은 운영 DB 쓰기라 이 slice 밖이다(`OPEN-17F-READONLY-ROLE`).
#
# ── 겹은 둘이고 둘 다 구조다 ─────────────────────────────────────────────────
#
#   ① **메타명령 해석기를 지나지 않는 길로 보낸다.** 파일을 psql 의 스크립트 입력으로 먹이지 않고
#      `-c "<파일 내용>"` 한 문자열로 보낸다. 그러면 `\!`·`\g |cmd`·`\o |cmd`·`\copy` 부류가
#      psql 에게 닿지 않고 **서버 구문 오류**가 된다(버릴 컨테이너 실측: 넷 다
#      `syntax error at or near "\"` · 셸 실행 0). `-X` 로 `~/.psqlrc` 도 읽지 않는다.
#      앞 판은 이 자리를 「줄 머리의 백슬래시」 정규식으로 막으려 했고, psql 이 `;` 뒤·줄 중간의
#      메타명령도 읽기 때문에 그 술어는 서식 변이로 열렸다.
#   ② **받는 파일을 저장소에 커밋된 그대로의 것으로 한정한다.** 추적되지 않은 파일 · 추적되지만
#      HEAD 와 다른 파일 · 저장소 밖 경로 · 심링크는 **접속 전에** 거절한다. 그래서 「부주의한
#      `.sql`」이 리뷰를 지나지 않고 운영에 닿는 길이 **경로 수준에서** 닫힌다 — 질의 문면을
#      읽어 판정하지 않으므로 서식 변이가 없다.
#
# 그 위에 **그물 하나**를 남긴다: 접속을 `PGOPTIONS='-c default_transaction_read_only=on'` 으로
# 열어 모든 트랜잭션이 읽기 전용으로 시작한다. 커밋된 조사 질의가 실수로 쓰는 것을 DB 가 거절한다.
# 이것은 슈퍼유저 접속에서 질의가 **되돌릴 수 있는** 값이므로(실측) 경계가 아니라 그물이다.
#
# **어휘 거절 겹은 걷었다.** 금지 낱말 열거는 닫히지 않고(줄바꿈 · 줄 중간 · 다른 철자 · U& 식별자 ·
# 문자열 이어 붙이기로 전부 열렸다) 정상 질의의 열 이름·주석·문자열을 거절하는 오탐을 냈다.
#
# 왜 이 통로인가 — runbook §14.5 ④ · §15.10 이 쓰는 자리(운영 compose 의 postgres 컨테이너 안
# psql)이되 **운영 env 파일을 아예 열지 않는다**: 프로젝트 이름은 `tools/prod-env.sh` 가 compose
# 파일의 `name:` 에서 뽑고, DB 사용자·DB 이름은 **컨테이너 자신의 환경변수**로 컨테이너 안에서만
# 읽힌다(접속 문자열·비밀번호가 이 셸·로그·저장소에 0).
#
# **가드가 질의를 실제로 막는다**(runbook §14.5 ④ 가 산 자리) — `set -e` 와 `if … then … fi` 둘 다.
#
# 종료 코드: 2 = 전건 거절(접속하지 않았다) · 3 = 환경을 읽지 못했다 · 그 밖은 psql 의 코드.
#
# 사용(파일은 **커밋돼 있어야 한다**):
#   bash tools/census/run-readonly.sh tools/census/policy-pack-census.sql
#   bash tools/census/run-readonly.sh tools/census/sample-window-coverage.sql
set -euo pipefail

sql="${1:-}"
if [ -z "$sql" ]; then
  echo "run-readonly: 읽을 .sql 경로를 하나 줘라(예: tools/census/policy-pack-census.sql)" >&2
  exit 2
fi
if [ -L "$sql" ]; then
  echo "run-readonly: ${sql} 은 심링크다 — 가리키는 곳이 저장소 밖일 수 있어 보내지 않았다" >&2
  exit 2
fi
if [ ! -f "$sql" ] || [ ! -r "$sql" ]; then
  echo "run-readonly: ${sql} 을 읽을 수 없다(일반 파일이 아니거나 권한 없음) — 보내지 않았다" >&2
  exit 2
fi

_census_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

# ② 저장소에 **추적되고 HEAD 와 바이트로 같은** 파일만 보낸다.
#    `ls-files --error-unmatch` 는 미추적 파일과 저장소 밖 경로를 함께 거절한다(후자는 pathspec
#    오류). `diff --quiet HEAD` 는 스테이징된 변경까지 본다(working tree ↔ HEAD 비교).
if ! git -C "$_census_root" ls-files --error-unmatch -- "$sql" >/dev/null 2>&1; then
  echo "run-readonly: ${sql} 이 이 저장소에 추적된 파일이 아니다(또는 저장소 밖이다) — 보내지 않았다" >&2
  exit 2
fi
if ! git -C "$_census_root" diff --quiet HEAD -- "$sql"; then
  echo "run-readonly: ${sql} 이 HEAD 와 다르다(커밋되지 않은 편집) — 보내지 않았다" >&2
  exit 2
fi

# shellcheck source=/dev/null
. "${_census_root}/tools/prod-env.sh"

if [ -z "${BIDVECTOR_PROD_PROJECT:-}" ]; then
  echo "run-readonly: compose 파일에서 프로젝트 이름을 읽지 못했다 — 질의하지 않았다" >&2
  exit 3
fi

# 접속 대상은 이 스크립트의 인자가 아니다 — 운영 compose 의 postgres 컨테이너 하나다.
# 환경변수로 덮어쓸 수 있게 두면 이 통로가 아무 DB 로나 향한다(그 축을 열지 않는다).
_census_container="${BIDVECTOR_PROD_PROJECT}-postgres-1"

# `docker inspect` 의 **종료 코드와 출력을 가른다** — 권한 오류·데몬 부재·오타를 「돌고 있지
# 않다」로 뭉개지 않는다.
if _census_state="$(docker inspect -f '{{.State.Running}}' "$_census_container" 2>&1)"; then
  if [ "$_census_state" != true ]; then
    echo "run-readonly: ${_census_container} 가 돌고 있지 않다(State.Running=${_census_state}) — 질의하지 않았다" >&2
    exit 3
  fi
else
  echo "run-readonly: ${_census_container} 조회 실패 — docker 가 낸 말: ${_census_state}" >&2
  exit 3
fi

# ① 파일 내용을 **한 문자열**로 보낸다. `$(cat)` 는 컨테이너 안에서 stdin 을 받으므로 파일 내용이
# 이 셸의 argv 에 실리지 않는다. 여러 문장은 `-c` 에서도 각 결과를 순서대로 낸다(실측 — 출력 꼴이
# 스크립트 입력 방식과 같다). `-q` 는 명령 태그를, `-At -F '|'` 는 칸 구분이 파이프인 평문을 낸다.
docker exec -i -e PGOPTIONS='-c default_transaction_read_only=on' "$_census_container" \
  sh -c 'psql -X -U "$POSTGRES_USER" -d "$POSTGRES_DB" -q -v ON_ERROR_STOP=1 -At -F "|" -c "$(cat)"' < "$sql"
