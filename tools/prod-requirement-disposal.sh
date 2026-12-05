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
#    `<state>/requirement-collection.halt` 를 남기고, 수집 래퍼는 그 표식이 있으면 돌지 않는다.
#    표식을 걷는 것은 §19.7 의 마지막 걸음이다.
#
# 조달청 호출 0 · 마이그레이션 0. 지우는 것은 **이 갈래가 적은 두 표**뿐이고(V13 의 헤더와 그 행 —
# 행은 `ON DELETE CASCADE` 로 함께 지워진다) 그 밖의 어떤 표도 만지지 않는다.
#
# 종료 코드: **0** 처분 완료(두 표 0) · **3** 전제 실패(식별 실패 · 확인 플래그 없음 · 환경) ·
# **4 미뤘다**(잠금 경합 — 도는 run 이 있다) · **5** 지웠는데 0 이 아니다(표식을 남기고 멈춘다).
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
PGUSER_="$_PROD_RELEASE_PGUSER"
PGDB_="$_PROD_RELEASE_PGDB"
# 해석에서 DB 사용자·이름이 비면 **질의하지 않는다**(비면 `psql` 이 로컬 기본 접속으로 가서 다른 DB
# 를 지울 수 있었다 — 그 자리가 앞 판의 `BIDVECTOR_DB_URL` 이었다).
for _v in "$PGUSER_" "$PGDB_"; do
  [ -n "$_v" ] && [ "$_v" != null ] \
    || _die "해석된 compose 에서 DB 사용자·이름을 읽지 못했다 — 대상을 식별하지 못했다. 처분하지 않았다" 3
done
unset _v

HALT_MARK="$STATE/requirement-collection.halt"
# **표식을 질의보다 먼저 남긴다** — 중간에 죽어도 다음 run 이 서지 않는다(죽은 자리가 가장 위험한
# 상태다: 헤더는 지워졌고 이미지는 아직 17I 판이다).
printf '%s\n' "요건 수집 처분 중(prod-requirement-disposal · release ${REL}) — runbook §19.7 ⓑ 가 이 표식을 걷는다" \
  > "$HALT_MARK" || _die "유지보수 표식을 남기지 못했다: ${HALT_MARK}" 3

_psql_counts() {
  docker exec -i "${PROJ}-postgres-1" psql -U "$PGUSER_" -d "$PGDB_" -At \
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
BEFORE="$(_psql_counts)" || _die "지우기 전의 수를 읽지 못했다 — 처분하지 않았다" 3
_counts_shaped "$BEFORE" \
  || _die "지우기 전의 수가 두 표의 꼴이 아니다 — 수를 모르는 채로 지우지 않는다. 받은 것: $(printf '%s' "$BEFORE" | tr '\n' ' ')" 3
echo "prod-requirement-disposal: 지우기 전 — ${BEFORE//$'\n'/ · }"

# 헤더를 지우면 행은 `ON DELETE CASCADE` 로 함께 지워진다(V13).
DELETED="$(docker exec -i "${PROJ}-postgres-1" psql -U "$PGUSER_" -d "$PGDB_" -At \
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
   · §7 의 이미지 되돌림 — 이 표식이 있는 동안 수집 래퍼는 돌지 않는다(타이머 run 도 손 실행도).
   · 되돌림이 끝나면 표식을 걷는다: rm ${HALT_MARK}
REPORT
