#!/usr/bin/env bash
# M17/17F — 운영 DB 를 **읽기 전용으로** 묻는 얇은 통로. 질의는 저장소에 **커밋된 blob** 하나가 갖고,
# 이 파일은 그 바이트를 **어디로, 어떤 길로** 보낼지를 정한다(17F scope D-1 · 계약 갱신 ①).
#
# ── 이 통로가 주는 것과 주지 않는 것 (계약 갱신 ① · r3 정정) ────────────────────
#
# 주는 것: ⓐ 보낸 질의가 **로컬 이력에 남는다** — 무엇이 나갔는지 사후에 안다(푸시하지 않은 커밋은
# `reset`·`gc` 로 사라지므로 「로컬」이다). ⓑ 추적되지 않은 임시 파일과 worktree 의 **미커밋 수정은
# 타지 않는다**(보내는 바이트가 worktree 에서 오지 않는다). ⓒ 커밋된 조사 질의가 실수로 쓰는 것을
# DB 가 거절한다(아래 그물).
#
# ⓐ 가 **보이지 않게 깨지는 자리 하나**를 닫았다 — `git cat-file` 은 replace ref 를 따르므로
# `refs/replace/<sha>` 가 있으면 이력에 없는 객체가 나갈 수 있다(실측). git 호출마다
# `--no-replace-objects` 를 준다. 그 환경변수(`GIT_NO_REPLACE_OBJECTS`)는 `tools/prod-env.sh` 가
# `GIT_*` 접두로 **비우므로** 플래그로 줘야 한다.
#
# **「커밋됨」은 리뷰가 아니다.** 로컬 커밋 한 번이면 임의 질의가 탄다 — 이 겹은 리뷰를 대신하지
# 않는다. 「리뷰를 지났다」까지 원하면 원천을 `HEAD` 가 아니라 병합된 원격 ref 로 고정해야 하고,
# 그것은 이 slice 가 하지 않은 선택이다(팀장 결정 — 원천은 `HEAD` 로 두고 문면을 낮춘다).
#
# 주지 않는 것: **악의로 쓴 질의를 저장소에 커밋할 수 있는 저자**를 막는 일. 그 저자는 이 파일도
# 고칠 수 있고, 접속이 슈퍼유저인 한 서버 쪽 설정(`ALTER SYSTEM` · 트랜잭션 읽기 전용 GUC 되돌림)은
# 질의 문면으로 닫히지 않는다(실측). 하드 경계는 쓰기 권한이 없는 로그인 role 이고 그것을 만드는 일은
# 운영 DB 쓰기라 이 slice 밖이다(`OPEN-17F-READONLY-ROLE`).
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
#      `git cat-file blob HEAD:<경로>` 의 출력이다. 검사와 전송이 **같은 객체**에서 나오므로
#      「검사한 파일과 보낸 파일이 다르다」가 구성상 불가능하다. 앞 판은 `git diff --quiet HEAD` 로
#      worktree 를 보고 리다이렉트로 worktree 를 **다시** 읽어, 다섯 꼴로 열렸다(실측):
#      호출자 cwd 와 저장소 루트의 해석 차 · `assume-unchanged` · `skip-worktree` · 로컬 clean
#      필터 · 두 읽기 사이의 바꿔치우기. `cat-file blob` 은 index 비트도 filter 도 보지 않는다.
#      **`HEAD` 는 한 번만 푼다** — 종류·모드·크기·바이트를 네 번 따로 `HEAD:` 로 물으면 그 사이에
#      HEAD 가 움직일 수 있고(공유 worktree 의 동시 커밋), 그것이 방금 걷어낸 「두 읽기」와 같은 꼴이다.
#      풀어 둔 커밋 이름을 stderr 에 한 줄 적어 **무엇이 나갔는지 실행 기록에 남긴다**.
#
# 그 위에 **그물 하나**: 접속을 `PGOPTIONS='-c default_transaction_read_only=on'` 으로 열어 모든
# 트랜잭션이 읽기 전용으로 시작한다. 슈퍼유저 접속에서 질의가 되돌릴 수 있는 값이므로 경계가 아니라
# 그물이다.
#
# **`GIT_*` 를 git 호출 전에 비운다.** `git -C <트리>` 는 `GIT_DIR` 을 이기지 못한다 — 그 변수 하나면
# 이 술어가 **다른 저장소**를 읽는다(이 저장소가 `tools/prod-env.sh` 에 이미 적어 둔 위험이고, 그
# 파일이 `GIT_*` 를 접두로 비운다). 그래서 그것을 **git 호출보다 앞에서** source 한다 — 사본을 만들지
# 않는다.
#
# **어휘 거절 겹은 없다.** 금지 낱말 열거는 줄바꿈·줄 중간·다른 철자·식별자 이스케이프·문자열 이어
# 붙이기로 전부 열렸고 정상 질의의 열 이름·주석·문자열을 거절하는 오탐을 냈다.
#
# 왜 이 통로인가 — runbook §14.5 ④ · §15.10 이 쓰는 자리(운영 compose 의 postgres 컨테이너 안
# psql)이되 **운영 env 파일을 아예 열지 않는다**: 프로젝트 이름은 `tools/prod-env.sh` 가 compose
# 파일의 `name:` 에서 뽑고, DB 사용자·DB 이름은 **컨테이너 자신의 환경변수**로 컨테이너 안에서만
# 읽힌다(접속 문자열·비밀번호가 이 셸·로그·저장소에 0).
#
# 종료 코드: 2 = 전건 거절(접속하지 않았다) · 3 = 환경을 읽지 못했다 · **git 쪽 실패는 git 의 코드**
# (예: 128 — `pipefail` 아래에서 `cat-file blob` 이 실패하면 psql 이 0 을 내도 그 코드가 올라온다 ·
# fail-closed) · 그 밖은 psql 의 코드.
#
# 알려진 제한 하나 — 경로 거절 술어가 `..` 를 **담은** 모든 이름을 막으므로 `a..b.sql` 같은 정상
# 이름도 거절된다. 보수적으로 틀린 쪽이고 `tools/census/` 에 해당이 없어 그대로 둔다.
#
# 사용 — 인자는 **저장소 루트 상대 경로**이고 그 경로가 `HEAD` 에 커밋돼 있어야 한다(cwd 무관):
#   bash tools/census/run-readonly.sh tools/census/policy-pack-census.sql
#   bash tools/census/run-readonly.sh tools/census/sample-window-coverage.sql
set -euo pipefail

sql="${1:-}"
if [ -z "$sql" ]; then
  echo "run-readonly: 저장소 루트 상대 경로를 하나 줘라(예: tools/census/policy-pack-census.sql)" >&2
  exit 2
fi

# 경로를 **리터럴로** 만든다 — `HEAD:<경로>` 에 rev 문법이 섞이면 다른 객체를 읽는다
# (`HEAD:a:b` · `HEAD~1:…` · `:./…`). 절대 경로 · `..` 성분 · `:` · 앞의 `-`·`.` 을 거절한다.
case "$sql" in
  /* | -* | .*)
    echo "run-readonly: ${sql} — 인자는 저장소 루트 상대 경로여야 한다(절대 경로·'-'·'.' 로 시작 불가)" >&2
    exit 2 ;;
  *:* | *..*)
    echo "run-readonly: ${sql} — 경로에 ':' 또는 '..' 가 있다(rev 문법 주입) — 보내지 않았다" >&2
    exit 2 ;;
esac
if [ "$sql" != "${sql%$'\n'*}" ]; then
  echo "run-readonly: 경로에 개행이 있다 — 보내지 않았다" >&2
  exit 2
fi

_census_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

# **git 을 부르기 전에** 환경을 닫는다(`GIT_*`·`COMPOSE_*` 를 접두로 비운다).
# shellcheck source=/dev/null
. "${_census_root}/tools/prod-env.sh"

# ② `HEAD` 를 **한 번** 풀어 그 객체 이름으로 아래 검사와 전송을 모두 돈다.
if ! _census_head="$(git -C "$_census_root" --no-replace-objects rev-parse --verify HEAD^{commit} 2>/dev/null)"; then
  echo "run-readonly: HEAD 를 풀지 못했다(커밋이 없는 저장소인가) — 질의하지 않았다" >&2
  exit 2
fi
# 이 줄은 **고정 사실**만 말한다 — 종류·모드·크기 검사와 컨테이너 확인은 아래에 있으므로, 거절된
# 실행(부재 경로·상한 초과·컨테이너 부재)도 이 줄을 남긴다. 「보낸다」로 적으면 실행 기록이 보내지
# 않은 것을 보냈다고 말한다(17F verifier r5 L-1). 무엇이 실제로 나갔는지는 뒤의 거절 줄 부재로 읽는다.
echo "run-readonly: ${_census_head} 의 ${sql} 을 고정했다" >&2

#    보낼 객체가 **일반 파일 blob** 인지 본다. 트리·부재·submodule 은 `cat-file -t` 가 가르고,
#    커밋된 심링크(모드 120000)는 blob 이지만 내용이 대상 경로라 `ls-tree` 의 모드로 가른다.
if ! _census_type="$(git -C "$_census_root" --no-replace-objects cat-file -t "${_census_head}:${sql}" 2>/dev/null)"; then
  echo "run-readonly: ${_census_head}:${sql} 이 없다 — 저장소 루트 상대 경로이고 커밋돼 있어야 한다" >&2
  exit 2
fi
if [ "$_census_type" != blob ]; then
  echo "run-readonly: ${_census_head}:${sql} 이 blob 이 아니다(${_census_type}) — 보내지 않았다" >&2
  exit 2
fi
_census_mode="$(git -C "$_census_root" --no-replace-objects ls-tree "$_census_head" -- "$sql" | cut -d' ' -f1)"
case "$_census_mode" in
  100644 | 100755) : ;;
  *)
    echo "run-readonly: ${_census_head}:${sql} 의 모드가 일반 파일이 아니다(${_census_mode:-없음}) — 보내지 않았다" >&2
    exit 2 ;;
esac

# ① 로 보내는 바이트는 `-c` **인자 하나**가 된다. 리눅스의 단일 인자 상한은
# `MAX_ARG_STRLEN` = 32 × 페이지 = 131,072 바이트다. 넘으면 psql 이 `Argument list too long` 으로
# 크게 실패하는데 그 말이 원인을 말하지 않으므로, **접속 전에** 재서 원인을 말하며 거절한다.
# 여유를 두어 120,000 바이트에서 끊는다(출하 질의 둘은 그 1/4 아래다).
_census_size="$(git -C "$_census_root" --no-replace-objects cat-file -s "${_census_head}:${sql}")"
if [ "$_census_size" -ge 120000 ]; then
  echo "run-readonly: ${_census_head}:${sql} 이 ${_census_size} 바이트다 — 한 인자로 보낼 수 있는 상한(120000, 커널 한계 131072)을 넘어 보내지 않았다. 질의를 쪼개라" >&2
  exit 2
fi

if [ -z "${BIDVECTOR_PROD_PROJECT:-}" ]; then
  echo "run-readonly: compose 파일에서 프로젝트 이름을 읽지 못했다 — 질의하지 않았다" >&2
  exit 3
fi

# 접속 대상은 이 스크립트의 인자가 아니다 — 운영 compose 의 postgres 컨테이너 하나다.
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

# 커밋된 blob 을 **그대로** 흘린다. 앞의 `printf '\n'` 이 겹 ①의 첫 바이트 자리를 차지한다.
# `$(cat)` 는 컨테이너 안에서 평가되므로 질의가 **이 셸의 argv 에 실리지 않는다**(컨테이너 안
# `psql` 의 argv 에는 실린다 — 커밋된 공개 문면이고 자격값은 거기에도 없다).
# `pipefail` 아래에서 git 쪽 실패가 파이프라인을 세운다.
{
  printf '\n'
  git -C "$_census_root" --no-replace-objects cat-file blob "${_census_head}:${sql}"
} | docker exec -i -e PGOPTIONS='-c default_transaction_read_only=on' "$_census_container" \
      sh -c 'psql -X -U "$POSTGRES_USER" -d "$POSTGRES_DB" -q -v ON_ERROR_STOP=1 -At -F "|" -c "$(cat)"'
