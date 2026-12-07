#!/usr/bin/env bash
# M17/17F-role — 조사 통로가 **쓰기 권한이 없는 역할로만** 운영 DB 에 닿는가를 잰다(계약 D-10 ⓑ).
#
#     ./tools/census/readonly-role-check.sh
#
# **운영에 닿지 않는다.** 이 검사는 `docker/compose.yaml` 이 핀한 postgres 이미지로 **버릴 컨테이너**
# 하나를 띄우고, PATH 앞의 가짜 `docker` 가 운영 컨테이너 이름을 그 버릴 이름으로 **바꿔친다**. 그래서
# `tools/census/run-readonly.sh` 와 `tools/census/apply-readonly-role.sh` 는 **고쳐지지 않은 채** 돌고,
# 그 둘이 부르는 docker 는 운영 데몬의 운영 컨테이너에 한 번도 닿지 않는다. 가짜는 바꿔치기가 서지
# 않으면(이름이 그대로 남으면) 스스로 exit 97 로 선다 — 이 검사가 조용히 운영을 치는 길을 닫는다.
#
# **접속 전과 질의 전을 가른다.** 버릴 컨테이너를 `log_connections=on`·`log_statement=all` 로 띄워
# 그 로그에서 ① 인증된 접속 수 ② 조사 질의가 실제로 서버에 닿은 수를 **따로** 센다. 거절이 「접속하기
# 전」인지 「접속은 했고 질의 전」인지가 그 두 수로 갈린다 — 종료 코드만으로는 갈리지 않는다.
#
# **변이는 바꿔치우기다.** 자세 항목마다 소유자 접속으로 그 항목 **하나만** 뒤집고(더하지 않는다),
# 통로가 그 항목의 이름을 사유로 대며 질의를 보내지 않는지 본 뒤 되돌린다. 되돌린 자리에서 양성
# 대조(통과)가 다시 서지 않으면 그 변이의 측정은 의미가 없으므로 매번 함께 잰다.
#
# 고정물의 스키마는 **최소 표본**이다(소유자 표 · 자격 열을 가진 표 둘 · 뷰). 실 마이그레이션 스키마
# 위의 분류 등식은 Kotlin 쪽이 잰다(계약 D-10 ⓐ) — 여기서 재는 것은 **통로의 거동**이다.
#
# 종료 코드: 0 전부 통과 · 1 하나라도 어긋남 · 2 전제 실패(도구·이미지 핀·컨테이너 — 판정 불가).
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$REPO_ROOT"

_die() { echo "readonly-role-check: $1" >&2; exit "${2:-1}"; }

for t in docker sed git mktemp; do
  command -v "$t" >/dev/null 2>&1 || _die "$t 가 필요하다" 2
done
REAL_DOCKER="$(command -v docker)"

PASS=0 FAIL=0
_ok() { PASS=$((PASS + 1)); echo "  ok   — $1"; }
_bad() { FAIL=$((FAIL + 1)); echo "  BAD  — $1" >&2; }

# ── 전제 ① 이미지 핀은 `docker/compose.yaml` 이 든다(사본을 적지 않는다) ─────────────────
IMAGE="$(sed -n 's/^[[:space:]]*image:[[:space:]]*\(postgres:[^[:space:]]*\)[[:space:]]*$/\1/p' docker/compose.yaml)"
[ -n "$IMAGE" ] || _die "docker/compose.yaml 에서 postgres 이미지 줄을 읽지 못했다" 2
[ "$(printf '%s\n' "$IMAGE" | grep -c '')" -eq 1 ] || _die "postgres 이미지 줄이 하나가 아니다: $IMAGE" 2
case "$IMAGE" in
  *@sha256:*) : ;;
  *) _die "postgres 이미지 핀에 digest 가 없다: $IMAGE" 2 ;;
esac

# ── 전제 ② 운영 이름을 읽되 **거기에 닿지 않는다** ────────────────────────────────────────
# shellcheck source=tools/prod-env.sh
. "$REPO_ROOT/tools/prod-env.sh"
[ -n "${BIDVECTOR_PROD_PROJECT:-}" ] || _die "compose 에서 프로젝트 이름을 읽지 못했다" 2
PROD_TARGET="${BIDVECTOR_PROD_PROJECT}-postgres-1"

T="$(mktemp -d)" || _die "임시 디렉터리를 만들지 못했다" 2
THROWAWAY="bv-readonly-role-check-$$"
SHIM_LOG="$T/docker-calls.log"

_cleanup() {
  "$REAL_DOCKER" rm -f -v "$THROWAWAY" >/dev/null 2>&1 || true
  rm -rf "$T"
}
trap _cleanup EXIT

mkdir -p "$T/bin"
cat > "$T/bin/docker" <<SHIM
#!/usr/bin/env bash
# 운영 컨테이너 이름을 버릴 이름으로 **바꿔친다**. 바꿔치지 못한 채 운영 이름이 남으면 **선다**.
set -uo pipefail
args=()
for a in "\$@"; do
  if [ "\$a" = "${PROD_TARGET}" ]; then args+=("${THROWAWAY}"); else args+=("\$a"); fi
done
for a in "\${args[@]}"; do
  case "\$a" in
    *${BIDVECTOR_PROD_PROJECT}*)
      echo "readonly-role-check shim: 운영 이름이 인자에 남았다(\$a) — 실 docker 를 부르지 않는다" >&2
      exit 97 ;;
  esac
done
printf '%s\n' "\${args[*]}" >> "${SHIM_LOG}"
exec "${REAL_DOCKER}" "\${args[@]}"
SHIM
chmod 0755 "$T/bin/docker"

# ── 버릴 컨테이너 ────────────────────────────────────────────────────────────────────────
"$REAL_DOCKER" run -d --name "$THROWAWAY" \
  -e POSTGRES_USER=bv_owner -e POSTGRES_PASSWORD=readonly_role_check_only -e POSTGRES_DB=bv_check \
  "$IMAGE" -c log_connections=on -c log_statement=all >/dev/null \
  || _die "버릴 컨테이너를 띄우지 못했다" 2

_owner() { "$REAL_DOCKER" exec -i "$THROWAWAY" psql -X -U bv_owner -d bv_check -q -At -v ON_ERROR_STOP=1 -c "$1"; }

_ready=0
for _ in $(seq 1 90); do
  if _owner 'SELECT 1' >/dev/null 2>&1; then _ready=1; break; fi
  sleep 1
done
[ "$_ready" -eq 1 ] || _die "버릴 컨테이너의 postgres 가 뜨지 않았다" 2

# 최소 표본 — 자격 열을 가진 표 둘(역할 SQL 의 보류 목록이 가리키는 이름)·소유자 표·뷰.
_owner "$(cat <<'FIXTURE'
CREATE ROLE bidvector_app NOLOGIN;
CREATE TABLE account (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  login_name TEXT NOT NULL UNIQUE,
  passphrase_hash TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL
);
CREATE TABLE browser_session (
  session_digest TEXT PRIMARY KEY,
  account_id BIGINT NOT NULL REFERENCES account (id),
  csrf_digest TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE notice (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  notice_number TEXT NOT NULL
);
CREATE VIEW notice_open AS SELECT id, notice_number FROM notice;
GRANT SELECT ON account TO bidvector_app;
INSERT INTO account (login_name, passphrase_hash, created_at) VALUES ('fixture', 'hash-value', now());
INSERT INTO browser_session (session_digest, account_id, csrf_digest, created_at)
  VALUES ('session-value', 1, 'csrf-value', now());
INSERT INTO notice (notice_number) VALUES ('N-1');
FIXTURE
)" >/dev/null || _die "고정물 스키마를 만들지 못했다" 2

# ── 로그 계수 — 접속 전/질의 전을 가르는 두 수 ───────────────────────────────────────────
# `log_connections` 의 인증 줄과 `log_statement` 의 조사 질의 줄을 **따로** 센다.
_authorized() { "$REAL_DOCKER" logs "$THROWAWAY" 2>&1 | grep -c 'connection authorized: user=bidvector_readonly' || true; }
_census_queries() { "$REAL_DOCKER" logs "$THROWAWAY" 2>&1 | grep -c 'SHOW server_encoding' || true; }

CENSUS_SQL=tools/census/server-encoding.sql
ROLE_SQL=tools/census/readonly-role.sql
TUNNEL=tools/census/run-readonly.sh
APPLY=tools/census/apply-readonly-role.sh

# 통로·적용 스크립트는 **가짜 docker 아래에서** 돈다. 호출 기록이 남으므로 바꿔치기가 섰는지 사후에 본다.
_tunnel() { PATH="$T/bin:$PATH" bash "$TUNNEL" "$@" > "$T/out" 2> "$T/err"; }
_apply() { PATH="$T/bin:$PATH" bash "$APPLY" "$@" > "$T/out" 2> "$T/err"; }
# 환경을 **자식 셸에만** 실린 채로 돌린다 — 함수에 접두 대입을 쓰면 그 값이 이 셸에 남는다.
_tunnel_with_env() { # <KEY=VALUE…> -- <인자…>
  local assignments=()
  while [ "$1" != -- ]; do assignments+=("$1"); shift; done
  shift
  ( export "${assignments[@]}"; _tunnel "$@" )
}
_apply_with_env() { # <KEY=VALUE…> -- <인자…>
  local assignments=()
  while [ "$1" != -- ]; do assignments+=("$1"); shift; done
  shift
  ( export "${assignments[@]}"; _apply "$@" )
}
_rc() { set +e; "$@"; local rc=$?; set -e; printf '%s' "$rc"; }
_err_has() { grep -q -- "$1" "$T/err"; }

echo "== 1. 역할이 없을 때 — 접속 전에 선다 =="
_a0="$(_authorized)" _q0="$(_census_queries)"
rc="$(_rc _tunnel "$CENSUS_SQL")"
[ "$rc" = 4 ] && _ok "역할 없음 → 종료 코드 4" || _bad "역할 없음 → 종료 코드 4 여야 하는데 $rc"
[ "$(_census_queries)" = "$_q0" ] && _ok "역할 없음 → 조사 질의 0 회" || _bad "역할 없음인데 조사 질의가 서버에 닿았다"
_err_has 'bidvector_readonly' && _ok "거절 문면이 역할 이름을 댄다" || _bad "거절 문면이 역할 이름을 대지 않는다"

echo "== 2. 적용 스크립트 — 플래그 없이는 쓰지 않는다 =="
rc="$(_rc _apply)"
[ "$rc" = 0 ] && _ok "플래그 없는 실행 → 종료 코드 0" || _bad "플래그 없는 실행 → 0 이어야 하는데 $rc"
[ "$(_owner "SELECT count(*) FROM pg_catalog.pg_roles WHERE rolname = 'bidvector_readonly'")" = 0 ] \
  && _ok "플래그 없는 실행 뒤에도 역할이 없다(쓰지 않았다)" || _bad "플래그 없는 실행이 역할을 만들었다"

echo "== 3. 적용 — 커밋된 그 파일 하나를 보낸다 =="
rc="$(_rc _apply --apply)"
[ "$rc" = 0 ] && _ok "--apply → 종료 코드 0" || { _bad "--apply → 0 이어야 하는데 $rc"; cat "$T/err" >&2; }
[ "$(_owner "SELECT count(*) FROM pg_catalog.pg_roles WHERE rolname = 'bidvector_readonly'")" = 1 ] \
  && _ok "역할이 섰다" || _bad "역할이 서지 않았다"
grep -q 'hba' "$T/out" "$T/err" && _ok "확인 출력이 접속 규칙의 수를 낸다" || _bad "확인 출력에 접속 규칙의 수가 없다"

echo "== 4. 맞는 역할 — 질의가 통과한다 =="
_q0="$(_census_queries)"
rc="$(_rc _tunnel "$CENSUS_SQL")"
[ "$rc" = 0 ] && _ok "자세가 맞으면 종료 코드 0" || { _bad "자세가 맞는데 $rc"; cat "$T/err" >&2; }
grep -q 'UTF8' "$T/out" && _ok "질의 결과가 나왔다" || _bad "질의 결과가 나오지 않았다"
[ "$(_census_queries)" -gt "$_q0" ] && _ok "조사 질의가 서버에 닿았다" || _bad "조사 질의가 서버에 닿지 않았다"

echo "== 5. 자세 변이 — 항목 하나씩 바꿔치운다 =="
_mutate() { # <이름> <변이 SQL> <되돌림 SQL> <기대 사유 항목>
  local label="$1" apply_sql="$2" revert_sql="$3" item="$4" q0 rc
  _owner "$apply_sql" >/dev/null
  q0="$(_census_queries)"
  rc="$(_rc _tunnel "$CENSUS_SQL")"
  if [ "$rc" = 5 ]; then _ok "$label → 종료 코드 5(질의 전 거절)"; else _bad "$label → 5 여야 하는데 $rc"; fi
  if _err_has "$item"; then _ok "$label → 사유가 '$item'"; else _bad "$label → 사유에 '$item' 이 없다"; fi
  if [ "$(_census_queries)" = "$q0" ]; then _ok "$label → 조사 질의 0 회"; else _bad "$label → 조사 질의가 닿았다"; fi
  _owner "$revert_sql" >/dev/null
  rc="$(_rc _tunnel "$CENSUS_SQL")"
  if [ "$rc" = 0 ]; then _ok "$label 되돌림 → 다시 통과(양성 대조)"; else _bad "$label 되돌림 뒤에도 $rc"; fi
}

_mutate "권한 속성" \
  "ALTER ROLE bidvector_readonly CREATEDB" \
  "ALTER ROLE bidvector_readonly NOCREATEDB" "privilege-attributes"
_mutate "유효 기한" \
  "ALTER ROLE bidvector_readonly VALID UNTIL 'infinity'" \
  "ALTER ROLE bidvector_readonly VALID UNTIL '2000-01-01'" "valid-until"
_mutate "멤버십" \
  "GRANT bidvector_app TO bidvector_readonly" \
  "REVOKE bidvector_app FROM bidvector_readonly" "memberships"
_mutate "역할 설정" \
  "ALTER ROLE bidvector_readonly SET search_path = pg_temp" \
  "ALTER ROLE bidvector_readonly RESET ALL" "role-settings"
_mutate "표 쓰기 권한" \
  "GRANT INSERT ON notice TO bidvector_readonly" \
  "REVOKE INSERT ON notice FROM bidvector_readonly" "write-privileges"
_mutate "열 단위 쓰기 권한" \
  "GRANT UPDATE (notice_number) ON notice TO bidvector_readonly" \
  "REVOKE UPDATE (notice_number) ON notice FROM bidvector_readonly" "write-privileges"
_mutate "large object 생성 실행권" \
  "GRANT EXECUTE ON FUNCTION pg_catalog.lo_create(oid) TO PUBLIC" \
  "REVOKE EXECUTE ON FUNCTION pg_catalog.lo_create(oid) FROM PUBLIC" "large-object-execute"
# 세션 주체 — 역할 설정으로 **다른 주체가 된 채** 접속하는 자리다(항목 셋이 함께 울고 그중 이것을 본다).
_mutate "세션 주체" \
  "ALTER ROLE bidvector_readonly INHERIT; GRANT bidvector_app TO bidvector_readonly; ALTER ROLE bidvector_readonly SET role = bidvector_app" \
  "ALTER ROLE bidvector_readonly RESET ALL; REVOKE bidvector_app FROM bidvector_readonly; ALTER ROLE bidvector_readonly NOINHERIT" \
  "session-subject"

echo "== 6. 읽히지 않는 표 — 수와 처방을 말하고 질의는 통과한다 =="
_owner "CREATE TABLE arrived_later (id int)" >/dev/null
rc="$(_rc _tunnel "$CENSUS_SQL")"
[ "$rc" = 0 ] && _ok "읽히지 않는 표가 있어도 질의는 통과한다" || _bad "읽히지 않는 표에 $rc 로 섰다"
# 경고 줄은 「읽히지 않는 표**가** N 개 있다」이고, 자세 ok 줄은 「읽히지 않는 표 0」이다 — 뒤의 줄이
# 늘 있으므로 앞 꼴로 가른다(앞 판은 두 줄을 같은 문자열로 찾아 음성 대조가 공허했다).
_err_has '읽히지 않는 표가' && _ok "읽히지 않는 표의 수를 말한다" || _bad "읽히지 않는 표를 말하지 않는다"
_err_has "$APPLY" && _ok "처방(다시 치기)을 말한다" || _bad "처방을 말하지 않는다"
_apply --apply >/dev/null 2>&1
rc="$(_rc _tunnel "$CENSUS_SQL")"
if [ "$rc" = 0 ] && ! _err_has '읽히지 않는 표가'; then
  _ok "다시 친 뒤 그 말이 사라진다"
else
  _bad "다시 쳤는데 읽히지 않는 표가 남았다(종료 코드 $rc)"
fi
_owner "DROP TABLE arrived_later" >/dev/null
_apply --apply >/dev/null 2>&1

echo "== 7. 사용자 이름을 바꾸려는 인자·환경 =="
rc="$(_rc _tunnel_with_env PGUSER=bv_owner PGDATABASE=postgres -- "$CENSUS_SQL")"
[ "$rc" = 0 ] && _ok "PG* 환경을 줘도 통과한다" || _bad "PG* 환경에 $rc"
_err_has 'bidvector_readonly' && _ok "그 실행의 세션 주체는 여전히 역할이다" || _bad "세션 주체가 역할이 아니다"
_a0="$(_authorized)"
rc="$(_rc _tunnel "$CENSUS_SQL" bv_owner)"
[ "$rc" = 2 ] && _ok "둘째 인자 → 종료 코드 2(보내기 전 거절)" || _bad "둘째 인자 → 2 여야 하는데 $rc"
[ "$(_authorized)" = "$_a0" ] && _ok "둘째 인자 → 접속 0 회" || _bad "둘째 인자인데 접속했다"

echo "== 8. 통로로 역할 SQL 을 보내면 DB 가 거절한다 =="
rc="$(_rc _tunnel "$ROLE_SQL")"
[ "$rc" != 0 ] && _ok "역할 SQL 은 통로로 서지 않는다(종료 코드 $rc)" || _bad "통로가 역할 SQL 을 세웠다"
[ "$(_owner "SELECT rolvaliduntil::date::text FROM pg_catalog.pg_roles WHERE rolname='bidvector_readonly'")" = "2000-01-01" ] \
  && _ok "역할 자세가 그대로다" || _bad "통로로 보낸 역할 SQL 이 자세를 바꿨다"

echo "== 9. 적용 스크립트는 다른 경로를 받지 않는다 =="
_a0="$(_authorized)"
rc="$(_rc _apply --apply "$CENSUS_SQL")"
[ "$rc" = 2 ] && _ok "경로 인자 → 종료 코드 2" || _bad "경로 인자 → 2 여야 하는데 $rc"
rc="$(_rc _apply_with_env BIDVECTOR_CENSUS_ROLE_SQL="$CENSUS_SQL" -- --apply)"
[ "$rc" = 0 ] && _ok "경로를 주려는 환경변수는 듣지 않는다" || _bad "경로 환경변수에 $rc"

echo "== 10. 수렴 — 역할이 스스로 바꾼 것을 다시 치기가 지운다 =="
_owner "ALTER ROLE bidvector_readonly PASSWORD 'self-set'; ALTER ROLE bidvector_readonly SET statement_timeout = '1s'" >/dev/null
_apply --apply >/dev/null 2>&1
[ "$(_owner "SELECT count(*) FROM pg_catalog.pg_db_role_setting WHERE setrole = 'bidvector_readonly'::regrole")" = 0 ] \
  && _ok "다시 치기가 역할 설정을 지운다" || _bad "역할 설정이 남았다"
rc="$(_rc _tunnel "$CENSUS_SQL")"
[ "$rc" = 0 ] && _ok "다시 친 뒤 통로가 선다" || _bad "다시 친 뒤 $rc"

echo "== 11. 가짜 docker 가 실제로 섰다 =="
grep -q "$THROWAWAY" "$SHIM_LOG" && _ok "통로·적용의 docker 호출이 버릴 컨테이너로 갔다" || _bad "가짜 docker 호출 기록이 없다"
grep -q "$BIDVECTOR_PROD_PROJECT" "$SHIM_LOG" && _bad "운영 이름이 실 docker 로 나갔다" || _ok "운영 이름은 한 번도 실 docker 로 나가지 않았다"

echo ""
echo "readonly-role-check: ok=${PASS} bad=${FAIL}"
[ "$FAIL" -eq 0 ] || exit 1
