#!/usr/bin/env bash
# M17/17I — runbook §19.7 ⓑ 의 **요건 행 처분**을 한 번에 돈다(17I 앞 이미지로 되돌리기 전의 필수 선행).
#
#     ./tools/prod-requirement-disposal.sh --confirm-delete-requirements \
#         --env-file <운영 env> --state-dir <디렉터리> [--project <이름>]
#
# **왜 스크립트인가**(수정 라운드 4 · Codex r3 high ②③). 앞 판은 이 절차를 runbook 의 붙여넣는
# 토막으로 적었고, 그 꼴에 두 구멍이 있었다.
#
# ② **대상 식별** — 토막은 `docker compose … config` 를 **호출자 셸에서** 돌려 프로젝트·DB 를 읽었다.
#    그 셸에 `COMPOSE_PROJECT_NAME`(compose 파일의 `name:` 을 이긴다) 이나 `DOCKER_CONTEXT`·
#    `currentContext` 가 살아 있으면 해석은 **성공하고** 다른 프로젝트·다른 데몬의 DB 를 가리킨다 —
#    그리고 그 DB 에는 지울 표가 있을 수 있다. 여기서는 `tools/prod-env.sh` 가 그 환경을 비우고
#    프로젝트를 `-p` 로 못박으며, `_prod_release_context` 가 **반입 기록의 태그**(`<state>/current`)·
#    manifest 이미지·반입 트리의 커밋·해석된 이름 == 잠금을 잡은 이름을 모두 대조한다. 어느 하나라도
#    서지 않으면 **질의 전에** 끝난다(3).
#
# ③ **재기동 차단** — 토막의 `flock -n … true` 는 확인한 **그 순간**만 잠그고 바로 놓는다. 확인과
#    `DELETE` 사이에 run 이 시작되면 지우는 사이에 다시 적힌다. 여기서는 `_prod_stack_locks` 가
#    잠금 둘을 **이 스크립트가 끝날 때까지 쥔다**(수집 래퍼 넷이 쥐는 그 자리다 — 타이머 run 이든
#    손 실행이든 같은 자리에서 미룬다). 처분 뒤 **이미지 전환까지**는 잠금으로 덮을 수 없으므로
#    (§7 이 같은 잠금을 다시 잡는다) 그 구간은 **유지보수 표식**이 덮는다: 이 스크립트가
#    `<state>/requirement-collection.halt` 를 남기고, **요건** 수집 래퍼는 그 표식이 있으면 돌지
#    않는다(그 표식을 읽는 자리는 그 래퍼 하나다 — 형제 셋은 이 스크립트가 **잠금을 쥐고 있는
#    동안**만 같은 잠금에서 미룬다).
#    표식을 걷는 것은 §19.7 의 마지막 걸음이다.
#
# 조달청 호출 0 · 마이그레이션 0. 지우는 것은 **이 갈래가 적은 두 표**뿐이고(V13 의 헤더와 그 행 —
# 행은 `ON DELETE CASCADE` 로 함께 지워진다) 그 밖의 어떤 표도 만지지 않는다.
#
# 종료 코드: **0** 처분 완료(두 표 0) · **3** 전제 실패(식별 실패 · 확인 플래그 없음 · 환경) ·
# **4 미뤘다**(잠금 경합 — 도는 run 이 있다) · **5** 지웠는데 0 이 아니다(표식을 남기고 멈춘다).
#
# **3 은 두 갈래다**(cr r5 R5-1): 질의 **전에** 끝난 거절은 표식이 없고(아무것도 막지 않는다), 수를
# 읽지 못한 두 거절은 표식 **뒤**라 `requirement-collection.halt` 를 남긴다 — 아무것도 지우지 않았어도
# 그 뒤 요건 수집 래퍼는 3 으로 선다. 걷는 법은 어느 쪽이든 §19.7 ⓑ 의 마지막 걸음이고, 거절 문면이
# 표식을 남겼는지 말한다.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"
# shellcheck source=tools/prod-env.sh
. "$REPO_ROOT/tools/prod-env.sh"

_die() { echo "prod-requirement-disposal: $1" >&2; exit "${2:-3}"; }

CONFIRMED=""
_prod_collection_args "$@" || _die "$_PROD_ARG_ERR" 3
ENVF="$_PROD_ARG_ENVF"
STATE="$_PROD_ARG_STATE"
PROJECT="$_PROD_ARG_PROJECT"
set -- "${_PROD_ARG_REST[@]+"${_PROD_ARG_REST[@]}"}"
while [ "$#" -gt 0 ]; do
  case "$1" in
    # **지우는 일에는 명시한 확인이 있어야 한다** — 이 스크립트는 되돌릴 수 없는 `DELETE` 를 돈다.
    --confirm-delete-requirements) CONFIRMED=1; shift ;;
    *) _die "알 수 없는 인자: $1" 3 ;;
  esac
done
_usage="사용법: $0 --confirm-delete-requirements --env-file <운영 env> --state-dir <dir> [--project <이름>]"
[ -n "$CONFIRMED" ] || _die "확인 플래그가 없다 — ${_usage}" 3
[ -n "$ENVF" ] && [ -n "$STATE" ] || _die "$_usage" 3
[ -r "$ENVF" ] || _die "env 파일을 읽지 못했다: $ENVF" 3
_prod_compose_version_ok || _die "$_PROD_COMPOSE_VER_ERR" 3

# **잠금 둘을 수집 래퍼와 같은 순서로** — 이 스크립트가 끝날 때까지 쥔다(위 ③).
_prod_stack_locks "$STATE" "$PROJECT" || _die "$_PROD_LOCK_ERR" "$_PROD_LOCK_EXIT"
PROJ_FOR_LOCK="$_PROD_LOCK_PROJECT"

# **대상 식별** — 반입 기록의 태그·manifest·트리·compose 표면·해석된 이름·일회 컨테이너 잔존(위 ②).
_prod_release_context "$STATE" "$PROJECT" "$ENVF" "$PROJ_FOR_LOCK" || _die "$_PROD_RELEASE_ERR" 3
REL="$_PROD_RELEASE_REL"
PROJ="$_PROD_RELEASE_PROJECT"
COMPOSE=("${_PROD_RELEASE_COMPOSE[@]}")
PGUSER_="$_PROD_RELEASE_PGUSER"
PGDB_="$_PROD_RELEASE_PGDB"
APP_JDBC="$_PROD_RELEASE_APP_JDBC"
# 해석에서 DB 사용자·이름이 비면 **질의하지 않는다**(비면 `psql` 이 로컬 기본 접속으로 가서 다른 DB
# 를 지울 수 있었다 — 그 자리가 앞 판의 `BIDVECTOR_DB_URL` 이었다).
for _v in "$PGUSER_" "$PGDB_"; do
  [ -n "$_v" ] && [ "$_v" != null ] \
    || _die "해석된 compose 에서 DB 사용자·이름을 읽지 못했다 — 대상을 식별하지 못했다. 처분하지 않았다" 3
done
unset _v

# **지울 DB 가 수집 앱이 쓰는 DB 인가**(라운드 5 · Codex r4 high ②). 앞 판은 해석된 postgres 의
# `POSTGRES_DB` 만 보고 지웠다 — 운영 env 가 반입 뒤 달라져 app 이 **다른 DB** 에 붙어 있으면, 이
# 스크립트는 그 다른 DB 의 요건을 지우고 「두 표가 0」을 보고한다(지워야 할 요건은 그대로 남는다).
# 술어는 반입 가드와 같다: **URL 전체**를 본다(DB 이름만 비교하면 호스트가 다른 서버여도·질의
# 매개변수로 스키마를 바꿔도 통과한다). 기대 형태는 운영자가 고를 수 있는 것이 아니다 — 질의는
# 이 compose 의 postgres 컨테이너에 `docker exec` 로 가므로, app 도 같은 서비스·같은 DB·매개변수
# 없이 붙어야 둘이 같은 자리를 본다.
WANT_JDBC="jdbc:postgresql://postgres:5432/${PGDB_}"
if [ "$APP_JDBC" != "$WANT_JDBC" ]; then
  # 자격이 실릴 수 있는 두 자리를 **둘 다** 가린다(질의 매개변수 · `//사용자:암호@호스트`) — 이
  # 문면은 운영자가 티켓·채팅에 그대로 복붙하는 자리다.
  _shown="${APP_JDBC%%\?*}"; [ "$_shown" = "$APP_JDBC" ] || _shown="${_shown}?<매개변수 생략>"
  case "$_shown" in *@*) _shown="jdbc:postgresql://<자격 생략>@${_shown#*@}" ;; esac
  _die "app 이 붙는 DB 가 지울 대상과 다르다(${_shown} ≠ ${WANT_JDBC}) — 다른 DB 의 요건을 지울 수 있다. 처분하지 않았다(질의 0 회)" 3
fi

# **질의할 컨테이너는 이름이 아니라 해석된 ID 다**(같은 라운드·같은 finding). `${PROJ}-postgres-1` 은
# compose 의 작명 **관례**일 뿐이라 `container_name`·배수 기동에서 어긋나고, 어긋난 이름으로 가는
# `docker exec` 는 「없는 컨테이너」가 아니라 **다른 컨테이너**에 닿을 수 있다. 못박은 프로젝트의
# postgres 서비스에서 ID 를 받아 그 ID 로 질의·삭제한다(반입 가드가 같은 자리에서 같은 값을 쓴다).
PG_CID="$("${COMPOSE[@]}" ps -q postgres 2>/dev/null || true)"
[ -n "$PG_CID" ] \
  || _die "프로젝트 ${PROJ} 의 postgres 컨테이너를 찾지 못했다(멈춰 있거나 다른 프로젝트다) — 처분하지 않았다(질의 0 회)" 3

HALT_MARK="$STATE/requirement-collection.halt"
# **표식을 질의보다 먼저 남긴다** — 중간에 죽어도 다음 run 이 서지 않는다(죽은 자리가 가장 위험한
# 상태다: 헤더는 지워졌고 이미지는 아직 17I 판이다).
printf '%s\n' "요건 수집 처분 중(prod-requirement-disposal · release ${REL}) — runbook §19.7 ⓑ 가 이 표식을 걷는다" \
  > "$HALT_MARK" || _die "유지보수 표식을 남기지 못했다: ${HALT_MARK}" 3

_psql_counts() {
  docker exec -i "$PG_CID" psql -U "$PGUSER_" -d "$PGDB_" -At \
    -c "SELECT 'header', count(*) FROM notice_requirement UNION ALL SELECT 'row', count(*) FROM notice_requirement_row"
}

# **읽지 못한 것을 0 으로 접지 않는다**(같은 라운드에 가드 술어에서 고친 그 부류). 응답은 두 줄이고
# 각 줄은 `<표>|<수>` 다 — 그 꼴이 아니면 수를 **모르는** 것이고, 모르는 상태에서 지우거나 「0 이
# 됐다」고 말하지 않는다. `psql` 이 조용히 끝나는 세계(컨테이너가 없다·권한이 없다)가 바로 이 자리다.
_counts_shaped() { # <응답>
  [ "$(printf '%s\n' "$1" | grep -cE '^(header|row)\|[0-9]+$' || true)" = 2 ] \
    && [ "$(printf '%s\n' "$1" | grep -c '' || true)" = 2 ]
}

echo "prod-requirement-disposal: release ${REL} · 프로젝트 ${PROJ} · DB ${PGDB_} · 표식 ${HALT_MARK}"
BEFORE="$(_psql_counts)" || _die "지우기 전의 수를 읽지 못했다 — 처분하지 않았다. 표식(${HALT_MARK})을 남겼다" 3
_counts_shaped "$BEFORE" \
  || _die "지우기 전의 수가 두 표의 꼴이 아니다 — 수를 모르는 채로 지우지 않는다. 표식(${HALT_MARK})을 남겼다. 받은 것: $(printf '%s' "$BEFORE" | tr '\n' ' ')" 3
echo "prod-requirement-disposal: 지우기 전 — ${BEFORE//$'\n'/ · }"

# 헤더를 지우면 행은 `ON DELETE CASCADE` 로 함께 지워진다(V13).
DELETED="$(docker exec -i "$PG_CID" psql -U "$PGUSER_" -d "$PGDB_" -At \
  -c 'DELETE FROM notice_requirement')" || _die "헤더 삭제가 실패했다 — 표식을 남긴다" 5
echo "prod-requirement-disposal: 삭제 — ${DELETED}"

AFTER="$(_psql_counts)" || _die "지운 뒤의 수를 읽지 못했다 — 표식을 남긴다" 5
_counts_shaped "$AFTER" \
  || _die "지운 뒤의 수가 두 표의 꼴이 아니다 — 0 이 됐다고 말할 수 없다. 표식(${HALT_MARK})을 남겼다" 5
echo "prod-requirement-disposal: 지운 뒤 — ${AFTER//$'\n'/ · }"
# **두 표가 모두 0** 일 때만 다음으로 간다. 0 이 아니면 되돌리지 않고 보고한다(표식은 남는다).
if printf '%s\n' "$AFTER" | grep -qvE '\|0$'; then
  _die "지운 뒤에도 0 이 아닌 표가 있다 — 이미지를 되돌리지 않는다. 표식(${HALT_MARK})을 남겼다" 5
fi

cat <<REPORT
prod-requirement-disposal: 두 표가 0 이다 — 이미지 되돌림(runbook §7)으로 갈 수 있다.
  남은 걸음 둘(runbook §19.7 ⓑ):
   · §7 의 이미지 되돌림 — 이 표식이 있는 동안 **요건** 수집 래퍼는 돌지 않는다(타이머 run 도 손
     실행도). 형제 갈래 셋은 이 표식을 읽지 않는다 — 그들을 막는 것은 잠금이고, 그것은 이 스크립트가
     끝나는 순간 풀린다.
   · 되돌림이 끝나면 표식을 걷는다: rm ${HALT_MARK}
REPORT
