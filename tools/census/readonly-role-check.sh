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
[ "$(printf '%s\n' "$IMAGE" | command grep -c '')" -eq 1 ] || _die "postgres 이미지 줄이 하나가 아니다: $IMAGE" 2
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
SHIM_REFUSALS="$T/docker-refusals.log"

_cleanup() {
  "$REAL_DOCKER" rm -f -v "$THROWAWAY" >/dev/null 2>&1 || true
  rm -rf "$T"
}
trap _cleanup EXIT

mkdir -p "$T/bin"
cat > "$T/bin/docker" <<SHIM
#!/usr/bin/env bash
# 운영 컨테이너 이름을 버릴 이름으로 **바꿔친다**. 바꿔치지 못한 채 운영 이름이 남으면 **선다**.
#
# **적는 것이 가드보다 앞이다.** 가드 뒤에 적으면 「운영 이름이 실 docker 로 나갔다」가 구성상 로그에
# 나타날 수 없어 그 단언이 영원히 초록이 된다(cr r1 L-3). 지금은 **보내려던 argv** 를 먼저 적고,
# 거절한 호출은 거절 줄을 따로 남긴다 — 둘 다 셀 수 있다.
set -uo pipefail
args=()
for a in "\$@"; do
  if [ "\$a" = "${PROD_TARGET}" ]; then args+=("${THROWAWAY}"); else args+=("\$a"); fi
done
printf '%s\n' "\${args[*]}" >> "${SHIM_LOG}"
for a in "\${args[@]}"; do
  case "\$a" in
    *${BIDVECTOR_PROD_PROJECT}*)
      echo "readonly-role-check shim: 운영 이름이 인자에 남았다(\$a) — 실 docker 를 부르지 않는다" >&2
      printf 'REFUSED %s\n' "\${args[*]}" >> "${SHIM_REFUSALS}"
      exit 97 ;;
  esac
done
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
CREATE SCHEMA elsewhere;
CREATE TABLE elsewhere.t (id int);
GRANT SELECT ON account TO bidvector_app;
INSERT INTO account (login_name, passphrase_hash, created_at) VALUES ('fixture', 'hash-value', now());
INSERT INTO browser_session (session_digest, account_id, csrf_digest, created_at)
  VALUES ('session-value', 1, 'csrf-value', now());
INSERT INTO notice (notice_number) VALUES ('N-1');
FIXTURE
)" >/dev/null || _die "고정물 스키마를 만들지 못했다" 2

# ── 로그 계수 — 접속 전/질의 전을 가르는 두 수 ───────────────────────────────────────────
# `log_connections` 의 인증 줄과 `log_statement` 의 조사 질의 줄을 **따로** 센다.
_authorized() { "$REAL_DOCKER" logs "$THROWAWAY" 2>&1 | command grep -c 'connection authorized: user=bidvector_readonly' || true; }
_census_queries() { "$REAL_DOCKER" logs "$THROWAWAY" 2>&1 | command grep -c 'SHOW server_encoding' || true; }
# 역할이 없으면 세션이 **서지 못한다**. `connection authorized` 는 이 판에서도 찍히므로(trust 인증이
# 역할 조회보다 앞이다 — 실측) 그 계수로는 「섰는가」를 가를 수 없다. 서지 못한 사실은 이 줄이 든다.
_role_absent() { "$REAL_DOCKER" logs "$THROWAWAY" 2>&1 | command grep -c 'role "bidvector_readonly" does not exist' || true; }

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
_err_has() { command grep -q -- "$1" "$T/err"; }

FOOTPRINT_SQL=tools/census/readonly-role-footprint.sql
_footprint() { # <출력 파일>
  local out="$1" rc
  set +e
  "$REAL_DOCKER" exec -i "$THROWAWAY" psql -X -U bv_owner -d bv_check -q -At -v ON_ERROR_STOP=1 \
    -c "$(cat "$FOOTPRINT_SQL")" > "$out" 2> "$out.err"
  rc=$?
  set -e
  # **빈 출력·오류를 통과로 접지 않는다** — 질의가 서면 두 빈 파일이 「같다」로 나온다.
  if [ "$rc" -ne 0 ] || ! command grep -q '^role|' "$out"; then
    _bad "발자국 질의가 서지 않았다(rc=$rc · $(head -c 200 "$out.err"))"
    return 1
  fi
  return 0
}



# 접속 규칙 줄을 버릴 컨테이너의 파일에 **더하고 걷는다**. `pg_hba_file_rules` 는 호출마다 파일을 다시
# 읽으므로 reload 가 필요 없다(실측).
_hba_push() { "$REAL_DOCKER" exec "$THROWAWAY" bash -c "printf '%s\n' \"$1\" >> /var/lib/postgresql/data/pg_hba.conf"; }
_hba_pop() { "$REAL_DOCKER" exec "$THROWAWAY" bash -c "sed -i '\$d' /var/lib/postgresql/data/pg_hba.conf"; }

# 소유자로 **다른 DB** 에 치는 자리 — ACL 은 DB 를 가리지 않고 공유 카탈로그에 매달린다.
_owner_db() { "$REAL_DOCKER" exec -i "$THROWAWAY" psql -X -U bv_owner -d "$1" -q -At -v ON_ERROR_STOP=1 -c "$2"; }

# 역할이 **그 역할 자신으로** 치는 자리(자기 설정·자기 비밀번호는 역할 자신이 걸 수 있다).
_as_role() { "$REAL_DOCKER" exec -i "$THROWAWAY" psql -X -U bidvector_readonly -d bv_check -q -At -v ON_ERROR_STOP=1 -c "$1"; }

echo "== 1. 역할이 없을 때 — 조사 질의 전에 선다 =="
_f0="$(_role_absent)" _q0="$(_census_queries)"
rc="$(_rc _tunnel "$CENSUS_SQL")"
[ "$rc" = 4 ] && _ok "역할 없음 → 종료 코드 4" || _bad "역할 없음 → 종료 코드 4 여야 하는데 $rc"
[ "$(_role_absent)" -gt "$_f0" ] && _ok "역할 없음 → 서버가 세션을 세우지 못했다(거절의 사유가 역할 부재다)" || _bad "역할 부재의 사유 줄이 늘지 않았다"
[ "$(_census_queries)" = "$_q0" ] && _ok "역할 없음 → 조사 질의 0 회" || _bad "역할 없음인데 조사 질의가 서버에 닿았다"
_err_has 'bidvector_readonly' && _ok "거절 문면이 역할 이름을 댄다" || _bad "거절 문면이 역할 이름을 대지 않는다"

echo "== 2. 적용 스크립트 — 플래그 없이는 쓰지 않는다 =="
rc="$(_rc _apply)"
[ "$rc" = 0 ] && _ok "플래그 없는 실행 → 종료 코드 0" || _bad "플래그 없는 실행 → 0 이어야 하는데 $rc"
[ "$(_owner "SELECT count(*) FROM pg_catalog.pg_roles WHERE rolname = 'bidvector_readonly'")" = 0 ] \
  && _ok "플래그 없는 실행 뒤에도 역할이 없다(쓰지 않았다)" || _bad "플래그 없는 실행이 역할을 만들었다"
_err_has '재지 못했다' && _ok "재지 못한 것을 어긋남과 다른 문면으로 말한다" || _bad "재지 못함의 문면이 없다"

echo "== 3. 적용 — 커밋된 그 파일 하나를 보낸다 =="
rc="$(_rc _apply --apply)"
[ "$rc" = 0 ] && _ok "--apply → 종료 코드 0" || { _bad "--apply → 0 이어야 하는데 $rc"; cat "$T/err" >&2; }
[ "$(_owner "SELECT count(*) FROM pg_catalog.pg_roles WHERE rolname = 'bidvector_readonly'")" = 1 ] \
  && _ok "역할이 섰다" || _bad "역할이 서지 않았다"
command grep -q 'hba|0|0' "$T/out" && _ok "확인 출력이 접속 규칙의 수를 낸다(이 컨테이너는 0|0)" || _bad "확인 출력에 접속 규칙의 수가 없다"
# **발자국의 기준은 여기서 뜬다** — 「처음 친 직후」가 계약의 등식이 말하는 자리이고, 이 run 에서
# 컨테이너가 깨끗한 유일한 시점이다. 뒤에서 뜨면 앞 절이 남긴 것이 기준에 섞여 등식이 공허해진다
# (실측: 설정 범위 고리를 걷은 변이에서 그 공허한 등식이 초록이었다).
_footprint "$T/fp-first" && _ok "발자국 기준을 떴다($(command grep -c '' "$T/fp-first") 줄)" || true

echo "== 4. 맞는 역할 — 질의가 통과한다 =="
_q0="$(_census_queries)"
rc="$(_rc _tunnel "$CENSUS_SQL")"
[ "$rc" = 0 ] && _ok "자세가 맞으면 종료 코드 0" || { _bad "자세가 맞는데 $rc"; cat "$T/err" >&2; }
command grep -q 'UTF8' "$T/out" && _ok "질의 결과가 나왔다" || _bad "질의 결과가 나오지 않았다"
[ "$(_census_queries)" -gt "$_q0" ] && _ok "조사 질의가 서버에 닿았다" || _bad "조사 질의가 서버에 닿지 않았다"

# 보고 모드의 세 문면 가운데 **「자세가 맞다」** 를 여기서 한 번 탄다(§2 는 「재지 못했다」를 탔다).
rc="$(_rc _apply)"
[ "$rc" = 0 ] && _err_has '자세가 맞다' && _ok "보고 모드 — 자세가 맞으면 그 문면이 나온다" || _bad "보고 모드의 「자세가 맞다」 문면이 없다(rc=$rc)"

echo "== 5. 자세 변이 — 항목 하나씩 바꿔치운다 =="
# 「질의 전 거절」은 **점검 접속이 실제로 섰다**까지 단언한다(종료 코드 5 만으로는 접속 전과 갈리지
# 않는다 — 머리말이 로그의 두 수로 가른다고 적은 그 자리다).
_mutate() { # <이름> <변이 SQL> <되돌림 SQL> <기대 사유 항목>
  local label="$1" apply_sql="$2" revert_sql="$3" item="$4" q0 a0 rc
  _owner "$apply_sql" >/dev/null
  q0="$(_census_queries)" a0="$(_authorized)"
  rc="$(_rc _tunnel "$CENSUS_SQL")"
  if [ "$rc" = 5 ]; then _ok "$label → 종료 코드 5(질의 전 거절)"; else _bad "$label → 5 여야 하는데 $rc"; fi
  if _err_has "$item"; then _ok "$label → 사유가 '$item'"; else _bad "$label → 사유에 '$item' 이 없다"; fi
  if [ "$(_authorized)" -gt "$a0" ]; then _ok "$label → 점검 접속은 섰다"; else _bad "$label → 점검 접속이 서지 않았다(접속 전 거절이다)"; fi
  if [ "$(_census_queries)" = "$q0" ]; then _ok "$label → 조사 질의 0 회"; else _bad "$label → 조사 질의가 닿았다"; fi
  _owner "$revert_sql" >/dev/null
  rc="$(_rc _tunnel "$CENSUS_SQL")"
  if [ "$rc" = 0 ]; then _ok "$label 되돌림 → 다시 통과(양성 대조)"; else _bad "$label 되돌림 뒤에도 $rc"; fi
}

_mutate "권한 속성" \
  "ALTER ROLE bidvector_readonly CREATEDB" \
  "ALTER ROLE bidvector_readonly NOCREATEDB" "privilege-attributes"
# 보고 모드의 셋째 문면 — **역할은 있는데 어긋났다**. 변이를 다시 세우고 플래그 없이 친다.
_owner "ALTER ROLE bidvector_readonly CREATEDB" >/dev/null
rc="$(_rc _apply)"
[ "$rc" = 0 ] && _err_has '자세가 어긋났다' && _ok "보고 모드 — 역할이 있고 어긋나면 그 문면이 나온다" || _bad "보고 모드의 「어긋났다」 문면이 없다(rc=$rc)"
_owner "ALTER ROLE bidvector_readonly NOCREATEDB" >/dev/null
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
  "REVOKE INSERT ON notice FROM bidvector_readonly" "acl-beyond-select"
_mutate "열 단위 쓰기 권한" \
  "GRANT UPDATE (notice_number) ON notice TO bidvector_readonly" \
  "REVOKE UPDATE (notice_number) ON notice FROM bidvector_readonly" "acl-beyond-select"
_mutate "large object 생성 실행권" \
  "GRANT EXECUTE ON FUNCTION pg_catalog.lo_create(oid) TO PUBLIC" \
  "REVOKE EXECUTE ON FUNCTION pg_catalog.lo_create(oid) FROM PUBLIC" "large-object-execute"
# 세션 주체 — 역할 설정으로 **다른 주체가 된 채** 접속하는 자리다(항목 셋이 함께 울고 그중 이것을 본다).
_mutate "세션 주체" \
  "ALTER ROLE bidvector_readonly INHERIT; GRANT bidvector_app TO bidvector_readonly; ALTER ROLE bidvector_readonly SET role = bidvector_app" \
  "ALTER ROLE bidvector_readonly RESET ALL; REVOKE bidvector_app FROM bidvector_readonly; ALTER ROLE bidvector_readonly NOINHERIT" \
  "session-subject"

echo "== 5b. 권한 항목은 열거가 아니라 ACL 전수다 =="
# 앞 판의 술어는 「public 의 표·뷰에 SELECT 밖의 권한 0」이라 시퀀스·스키마·DB·다른 스키마·카탈로그를
# 보지 못했다(verifier r1 M-1 · cr r1 M-5). 다섯을 하나씩 바꿔치운다.
_mutate "시퀀스 USAGE" \
  "GRANT USAGE ON SEQUENCE notice_id_seq TO bidvector_readonly" \
  "REVOKE ALL ON SEQUENCE notice_id_seq FROM bidvector_readonly" "acl-beyond-tables"
_mutate "스키마 CREATE" \
  "GRANT CREATE ON SCHEMA public TO bidvector_readonly" \
  "REVOKE ALL ON SCHEMA public FROM bidvector_readonly" "acl-beyond-tables"
_mutate "DB CREATE" \
  "GRANT CREATE ON DATABASE bv_check TO bidvector_readonly" \
  "REVOKE ALL ON DATABASE bv_check FROM bidvector_readonly" "acl-beyond-tables"
_mutate "다른 스키마 표 INSERT" \
  "GRANT INSERT ON elsewhere.t TO bidvector_readonly" \
  "REVOKE ALL ON elsewhere.t FROM bidvector_readonly" "acl-beyond-tables"
_mutate "카탈로그 표 SELECT" \
  "GRANT SELECT ON pg_catalog.pg_authid TO bidvector_readonly" \
  "REVOKE ALL ON pg_catalog.pg_authid FROM bidvector_readonly" "acl-beyond-tables"

# **여섯 카탈로그를 합친 열거도 열거다**(팀장 측정, 라운드 2 보강). 아래 넷은 그 합집합 **밖**의 ACL
# 자리이고, 앞 판은 넷 다 `ok` 로 지나갔다. 구조 원천은 `pg_shdepend` 다 — 어떤 객체의 ACL 이 한 역할을
# 들면 종류와 DB 를 가리지 않고 그 행이 선다.
_mutate "서버 설정 매개변수" \
  "GRANT ALTER SYSTEM ON PARAMETER work_mem TO bidvector_readonly" \
  "REVOKE ALL ON PARAMETER work_mem FROM bidvector_readonly" "acl-beyond-tables"
_mutate "large object" \
  "SELECT lo_create(424242); GRANT UPDATE ON LARGE OBJECT 424242 TO bidvector_readonly" \
  "REVOKE ALL ON LARGE OBJECT 424242 FROM bidvector_readonly; SELECT lo_unlink(424242)" "acl-beyond-tables"
_mutate "테이블스페이스 CREATE" \
  "GRANT CREATE ON TABLESPACE pg_default TO bidvector_readonly" \
  "REVOKE ALL ON TABLESPACE pg_default FROM bidvector_readonly" "acl-beyond-tables"

# ⓓ **다른 DB** 의 부여 — `_mutate` 의 소유자 접속은 이 DB 뿐이라 따로 친다.
_q0="$(_census_queries)"
_owner_db postgres "GRANT CREATE ON SCHEMA public TO bidvector_readonly" >/dev/null
rc="$(_rc _tunnel "$CENSUS_SQL")"
[ "$rc" = 5 ] && _ok "다른 DB 의 스키마 CREATE → 종료 코드 5" || _bad "다른 DB 의 스키마 CREATE → 5 여야 하는데 $rc"
_err_has 'acl-beyond-tables' && _ok "다른 DB 의 스키마 CREATE → 사유가 'acl-beyond-tables'" || _bad "다른 DB 의 부여를 사유로 대지 않는다"
[ "$(_census_queries)" = "$_q0" ] && _ok "다른 DB 의 스키마 CREATE → 조사 질의 0 회" || _bad "조사 질의가 닿았다"
_owner_db postgres "REVOKE ALL ON SCHEMA public FROM bidvector_readonly" >/dev/null
rc="$(_rc _tunnel "$CENSUS_SQL")"
[ "$rc" = 0 ] && _ok "다른 DB 의 스키마 CREATE 되돌림 → 다시 통과(양성 대조)" || _bad "되돌림 뒤에도 $rc"

echo "== 5e. 유효 권한 축 — 그 역할이 결국 무엇을 할 수 있는가 =="
# 구조 원천은 「누가 **이 역할 앞으로** 부여를 냈는가」를 본다. 그래서 **모든 역할 앞으로 난 부여**와
# 그 역할이 **소유한** 객체를 싣지 않는다 — verifier 재현에서 아래 아홉이 전부 `posture|ok` 였고 역할이
# 실제로 썼다(계약 갱신 ④). 두 축은 서로를 대체하지 못한다.
_mutate "모든 역할 앞의 TRUNCATE" \
  "GRANT TRUNCATE ON notice TO PUBLIC" \
  "REVOKE TRUNCATE ON notice FROM PUBLIC" "relation-write"
_mutate "모든 역할 앞의 INSERT" \
  "GRANT INSERT ON notice TO PUBLIC" \
  "REVOKE INSERT ON notice FROM PUBLIC" "relation-write"
_mutate "모든 역할 앞의 열 UPDATE" \
  "GRANT UPDATE (notice_number) ON notice TO PUBLIC" \
  "REVOKE UPDATE (notice_number) ON notice FROM PUBLIC" "relation-write"
_mutate "모든 역할 앞의 시퀀스 사용" \
  "GRANT USAGE ON SEQUENCE notice_id_seq TO PUBLIC" \
  "REVOKE USAGE ON SEQUENCE notice_id_seq FROM PUBLIC" "sequence-use"
_mutate "모든 역할 앞의 스키마 생성" \
  "GRANT CREATE ON SCHEMA public TO PUBLIC" \
  "REVOKE CREATE ON SCHEMA public FROM PUBLIC" "schema-create"
_mutate "모든 역할 앞의 DB 생성" \
  "GRANT CREATE ON DATABASE bv_check TO PUBLIC" \
  "REVOKE CREATE ON DATABASE bv_check FROM PUBLIC" "database-create"
_mutate "모든 역할 앞의 매개변수 SET" \
  "GRANT SET ON PARAMETER log_statement TO PUBLIC" \
  "REVOKE SET ON PARAMETER log_statement FROM PUBLIC" "parameter-all-roles"
_mutate "정의자 권한 쓰기 함수" \
  "CREATE FUNCTION public.definer_probe() RETURNS int LANGUAGE sql SECURITY DEFINER AS 'SELECT 1'" \
  "DROP FUNCTION public.definer_probe()" "definer-function"
_mutate "역할이 소유한 스키마" \
  "CREATE SCHEMA owned_by_role AUTHORIZATION bidvector_readonly" \
  "DROP SCHEMA owned_by_role" "owned-object"
# 그 역할 앞의 부여가 **없는데도** 보류 열이 읽히는 길 — 모든 역할 앞의 표 읽기 부여다.
_mutate "모든 역할 앞의 자격 표 읽기" \
  "GRANT SELECT ON account TO PUBLIC" \
  "REVOKE SELECT ON account FROM PUBLIC" "column-read-without-grant"
# **시스템 스키마 안의 관계**는 두 축의 모집단 밖이라, 가장 날카로운 꼴 하나를 그 표에 대해 직접 잰다 —
# 역할 카탈로그의 검증자 표를 모든 역할이 읽게 한 판은 경계 ⓓ 에 바로 닿는다(cr r3 L-14).
_mutate "모든 역할 앞의 역할 카탈로그 읽기" \
  "GRANT SELECT ON pg_catalog.pg_authid TO PUBLIC" \
  "REVOKE SELECT ON pg_catalog.pg_authid FROM PUBLIC" "credential-catalog-read"

echo "== 5c. 다시 치기가 걷는 범위와 자세만 세우는 범위를 가른다 =="
# 역할 SQL 이 걷는 것은 **public 의 표·그 밖의 관계·함수와 그 스키마·그 DB** 에 그 역할 앞으로 난
# 부여까지다. 다른 스키마의 손 부여와 카탈로그의 손 부여는 **걷지 않고 자세가 세운다** — 그런 부여를
# 낼 수 있는 것은 소유자뿐이고 경계 밖이다(계약 갱신 ③ D-8).
_clears() { # <이름> <변이 SQL> <되돌림 SQL> <다시 치면 걷히는가: yes|no>
  local label="$1" apply_sql="$2" revert_sql="$3" expect="$4" apply_rc rc
  _owner "$apply_sql" >/dev/null
  # **적용의 종료 코드를 센다** — 걷히지 않는 두 경우에서 그 값(7 = 적용 뒤 자세가 어긋난다)이
  # 「다시 쳐도 남는다」의 가장 직접적인 증거다. 앞 판은 그 값을 다음 줄에서 덮어썼다(cr r2 L-8).
  apply_rc="$(_rc _apply --apply)"
  rc="$(_rc _tunnel "$CENSUS_SQL")"
  if [ "$expect" = yes ]; then
    if [ "$apply_rc" = 0 ]; then _ok "$label → 적용이 0 으로 끝난다"; else _bad "$label → 적용이 0 이어야 하는데 $apply_rc"; fi
    if [ "$rc" = 0 ]; then _ok "$label → 다시 치기가 걷는다"; else _bad "$label → 다시 쳤는데 $rc"; fi
  else
    if [ "$apply_rc" = 7 ]; then _ok "$label → 적용이 7 로 끝난다(쳤는데 자세가 어긋난 채다)"; else _bad "$label → 적용이 7 이어야 하는데 $apply_rc"; fi
    if [ "$rc" = 5 ]; then _ok "$label → 다시 쳐도 남는다(자세가 세운다 · 소유자만 낼 수 있는 부여다)"; else _bad "$label → 5 여야 하는데 $rc"; fi
  fi
  _owner "$revert_sql" >/dev/null
  rc="$(_rc _apply --apply)"
  [ "$rc" = 0 ] || _bad "$label 되돌림 뒤 적용이 $rc"
}
_clears "시퀀스 USAGE" \
  "GRANT USAGE ON SEQUENCE notice_id_seq TO bidvector_readonly" \
  "REVOKE ALL ON SEQUENCE notice_id_seq FROM bidvector_readonly" yes
_clears "스키마 CREATE" \
  "GRANT CREATE ON SCHEMA public TO bidvector_readonly" \
  "REVOKE ALL ON SCHEMA public FROM bidvector_readonly" yes
_clears "DB CREATE" \
  "GRANT CREATE ON DATABASE bv_check TO bidvector_readonly" \
  "REVOKE ALL ON DATABASE bv_check FROM bidvector_readonly" yes
_clears "다른 스키마 표 INSERT" \
  "GRANT INSERT ON elsewhere.t TO bidvector_readonly" \
  "REVOKE ALL ON elsewhere.t FROM bidvector_readonly" yes
_clears "카탈로그 표 SELECT" \
  "GRANT SELECT ON pg_catalog.pg_authid TO bidvector_readonly" \
  "REVOKE ALL ON pg_catalog.pg_authid FROM bidvector_readonly" yes
_clears "테이블스페이스 CREATE" \
  "GRANT CREATE ON TABLESPACE pg_default TO bidvector_readonly" \
  "REVOKE ALL ON TABLESPACE pg_default FROM bidvector_readonly" yes
# 역할이 **스스로** 남기는 기본 권한 — 소유자 대행이 아니라 그 역할의 접속으로 친다(재는 대상이
# 「역할이 할 수 있는 일」이다). 조사 질의 하나로 통로를 영구히 세울 수 있던 자리다.
_as_role "ALTER DEFAULT PRIVILEGES GRANT SELECT ON TABLES TO bidvector_app" >/dev/null
rc="$(_rc _tunnel "$CENSUS_SQL")"
[ "$rc" = 5 ] && _ok "역할 자신의 기본 권한 → 통로가 선다" || _bad "역할 자신의 기본 권한 → 5 여야 하는데 $rc"
apply_rc="$(_rc _apply --apply)"
rc="$(_rc _tunnel "$CENSUS_SQL")"
[ "$apply_rc" = 0 ] && _ok "역할 자신의 기본 권한 → 적용이 0 으로 끝난다" || _bad "역할 자신의 기본 권한 → 적용이 $apply_rc"
[ "$rc" = 0 ] && _ok "역할 자신의 기본 권한 → 다시 치기가 걷는다" || _bad "역할 자신의 기본 권한 → 다시 쳤는데 $rc"

# **걷지 않는 쪽은 다른 DB 뿐이다** — 그 DB 에 닿는 것은 이 SQL 의 일이 아니고(통로도 닿지 않는다),
# 자세가 세운다. `_clears` 의 소유자 접속은 이 DB 뿐이라 따로 친다.
_owner_db postgres "GRANT CREATE ON SCHEMA public TO bidvector_readonly" >/dev/null
apply_rc="$(_rc _apply --apply)"
rc="$(_rc _tunnel "$CENSUS_SQL")"
[ "$apply_rc" = 7 ] && _ok "다른 DB 의 부여 → 적용이 7 로 끝난다" || _bad "다른 DB 의 부여 → 적용이 7 이어야 하는데 $apply_rc"
[ "$rc" = 5 ] && _ok "다른 DB 의 부여 → 다시 쳐도 남는다(자세가 세운다)" || _bad "다른 DB 의 부여 → 5 여야 하는데 $rc"
_owner_db postgres "REVOKE ALL ON SCHEMA public FROM bidvector_readonly" >/dev/null
apply_rc="$(_rc _apply --apply)"
[ "$apply_rc" = 0 ] || _bad "다른 DB 되돌림 뒤 적용이 $apply_rc"

echo "== 5d. 뷰는 읽기 범위 밖이다 =="
# 뷰는 **뷰 소유자의 권한으로** 돌아 통짜 부여가 보류 열을 다시 연다(cr r1 M-6). 부여 대상은 표뿐이다.
_owner "CREATE VIEW credential_peek AS SELECT passphrase_hash FROM account" >/dev/null
rc="$(_rc _apply --apply)"
[ "$rc" = 0 ] && _ok "뷰가 있어도 적용은 선다" || _bad "뷰가 있는데 적용이 $rc"
[ "$(_owner "SELECT pg_catalog.has_any_column_privilege('bidvector_readonly', 'public.credential_peek', 'SELECT')::text")" = false ] \
  && _ok "그 뷰는 역할에게 읽히지 않는다" || _bad "뷰가 읽힌다 — 보류 열이 그 길로 열렸다"
rc="$(_rc _tunnel "$CENSUS_SQL")"
[ "$rc" = 0 ] && _ok "뷰는 「읽히지 않는 표」 계수에도 들지 않는다(자세 ok)" || _bad "뷰 때문에 통로가 $rc"
_owner "DROP VIEW credential_peek" >/dev/null
_apply --apply > "$T/out" 2> "$T/err" || _bad "뷰를 지운 뒤 적용이 실패했다"

echo "== 6. 읽히지 않는 표 — 수와 처방을 말하고 질의는 통과한다 =="
_owner "CREATE TABLE arrived_later (id int)" >/dev/null
rc="$(_rc _tunnel "$CENSUS_SQL")"
[ "$rc" = 0 ] && _ok "읽히지 않는 표가 있어도 질의는 통과한다" || _bad "읽히지 않는 표에 $rc 로 섰다"
# 경고 줄은 「읽히지 않는 표**가** N 개 있다」이고, 자세 ok 줄은 「읽히지 않는 표 0」이다 — 뒤의 줄이
# 늘 있으므로 앞 꼴로 가른다(앞 판은 두 줄을 같은 문자열로 찾아 음성 대조가 공허했다).
_err_has '읽히지 않는 표가' && _ok "읽히지 않는 표의 수를 말한다" || _bad "읽히지 않는 표를 말하지 않는다"
_err_has "$APPLY" && _ok "처방(다시 치기)을 말한다" || _bad "처방을 말하지 않는다"
rc="$(_rc _apply --apply)"
[ "$rc" = 0 ] || _bad "다시 치기가 $rc 로 끝났다"
rc="$(_rc _tunnel "$CENSUS_SQL")"
if [ "$rc" = 0 ] && ! _err_has '읽히지 않는 표가'; then
  _ok "다시 친 뒤 그 말이 사라진다"
else
  _bad "다시 쳤는데 읽히지 않는 표가 남았다(종료 코드 $rc)"
fi
_owner "DROP TABLE arrived_later" >/dev/null
rc="$(_rc _apply --apply)"
[ "$rc" = 0 ] || _bad "표를 지운 뒤 적용이 $rc"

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
[ "$(_authorized)" = "$_a0" ] && _ok "경로 인자 → 접속 0 회" || _bad "경로 인자인데 접속했다"
# 환경 축의 음성 대조는 **보낸 것이 역할 SQL 임을 함께 센다**(cr r1 M-2): 그 환경을 듣는 판에서는
# 조사 질의가 소유자 접속으로 서서 질의 계수가 는다. `rc = 0` 하나만 보면 변이를 심어도 초록이다.
_q0="$(_census_queries)"
rc="$(_rc _apply_with_env BIDVECTOR_CENSUS_ROLE_SQL="$CENSUS_SQL" -- --apply)"
if [ "$rc" = 0 ] && [ "$(_census_queries)" = "$_q0" ]; then
  _ok "경로를 주려는 환경변수는 듣지 않는다(보낸 것은 역할 SQL 이다)"
else
  _bad "경로 환경변수에 rc=$rc · 조사 질의 계수가 움직였다"
fi

echo "== 10. 수렴 — 역할이 스스로 바꾼 것을 다시 치기가 지운다 =="
# 역할이 **자기 자신으로** 건다(소유자가 대신 걸면 역할이 할 수 있는 일을 재는 것이 아니다).
_as_role "ALTER ROLE bidvector_readonly PASSWORD 'self-set'" >/dev/null
_as_role "ALTER ROLE bidvector_readonly SET statement_timeout = '1s'" >/dev/null
_as_role "ALTER ROLE bidvector_readonly IN DATABASE bv_check SET search_path = pg_temp" >/dev/null
[ "$(_owner "SELECT count(*) FROM pg_catalog.pg_db_role_setting WHERE setrole = 'bidvector_readonly'::regrole AND setdatabase <> 0")" = 1 ] \
  && _ok "역할이 DB 한정 설정을 걸 수 있다(변이가 실제로 섰다)" || _bad "DB 한정 설정 변이가 서지 않았다"
rc="$(_rc _apply --apply)"
[ "$rc" = 0 ] || _bad "다시 치기가 $rc 로 끝났다"
[ "$(_owner "SELECT count(*) FROM pg_catalog.pg_db_role_setting WHERE setrole = 'bidvector_readonly'::regrole")" = 0 ] \
  && _ok "다시 치기가 역할 설정을 **범위와 무관하게** 지운다" || _bad "역할 설정이 남았다(DB 한정 포함)"
[ "$(_owner "SELECT (rolpassword IS NULL)::text FROM pg_catalog.pg_authid WHERE rolname = 'bidvector_readonly'")" = true ] \
  && _ok "다시 치기가 역할이 스스로 단 비밀번호를 지운다" || _bad "비밀번호가 남았다"
rc="$(_rc _tunnel "$CENSUS_SQL")"
[ "$rc" = 0 ] && _ok "다시 친 뒤 통로가 선다" || _bad "다시 친 뒤 $rc"

echo "== 11. 망 경로의 전제 — 비밀번호를 묻지 않는 접속 규칙을 센다 =="
# 세는 것은 「무인증」 열거가 아니라 **loopback 밖에서 오고 비밀번호를 묻지 않는(거절도 아닌)** 줄이다.
# `VALID UNTIL` 은 비밀번호 계열 인증에서만 검사되므로, `ident`·`cert` 같은 줄은 기한도 비밀번호도 보지
# 않는다(cr r1 M-3). loopback 판정은 주소와 **넷마스크를 함께** 본다(verifier r1 M-2).
# 종료 코드 8 로 가는 길은 **둘**이다(센 줄이 있다 · 읽지 못한 줄이 있다). 코드 하나로는 그 둘이
# 갈리지 않아, `127.0.0.1/0` 이 꼴 오류로 집혀도 초록이 된다(cr r2 L-9). 그래서 꼴마다 **수 쌍**을
# 못박는다 — 기대 쌍이 `hba|0|0` 이면 종료 코드도 0 이어야 한다.
_hba_case() { # <줄> <기대 수 쌍: hba|<센 줄>|<읽지 못한 줄>>
  local line="$1" pair="$2" rc want=8
  [ "$pair" = 'hba|0|0' ] && want=0
  _hba_push "$line"
  rc="$(_rc _apply --apply)"
  if [ "$rc" = "$want" ]; then _ok "접속 규칙 '$line' → 종료 코드 $want"; else _bad "'$line' → $want 여야 하는데 $rc"; fi
  if command grep -q -- "$pair" "$T/out"; then _ok "접속 규칙 '$line' → 수 쌍 $pair"; else _bad "'$line' → 수 쌍이 $pair 가 아니다"; fi
  _hba_pop
}
_hba_case "host all all 127.0.0.0/8 trust" 'hba|0|0'
_hba_case "host all all 127.0.0.1/32 trust" 'hba|0|0'
_hba_case "host all all 127.0.0.1/0 trust" 'hba|1|0'
_hba_case "host all all 10.0.0.0/8 trust" 'hba|1|0'
_hba_case "host all all all trust" 'hba|1|0'
_hba_case "host all all samehost trust" 'hba|1|0'
_hba_case "host all all samenet trust" 'hba|1|0'
_hba_case "host all all some.host.example trust" 'hba|1|0'
# 16진 글자로만 된 호스트 이름 — IPv6 가지가 `:` 를 요구하지 않으면 캐스트에서 질의가 선다(cr r2 L-13).
_hba_case "host all all cafe trust" 'hba|1|0'
_hba_case "host all all ::1/128 trust" 'hba|0|0'
_hba_case "host all all ::/0 trust" 'hba|1|0'
_hba_case "host all all 10.0.0.0/8 ident" 'hba|1|0'
_hba_case "host all all 10.0.0.0/8 scram-sha-256" 'hba|0|0'
_hba_case "host all all 10.0.0.0/8 reject" 'hba|0|0'
# 읽지 못한 줄도 같은 쪽이다 — `cert` 는 `host` 줄에서 형식 오류이고 그 줄은 판정 불가다.
_hba_case "host all all 10.0.0.0/8 cert" 'hba|0|1'
rc="$(_rc _apply --apply)"
[ "$rc" = 0 ] && _ok "줄을 걷으면 다시 0 으로 끝난다(양성 대조)" || _bad "걷은 뒤에도 $rc"

echo "== 12. 가짜 docker 가 실제로 섰다 =="
command grep -q "$THROWAWAY" "$SHIM_LOG" && _ok "통로·적용의 docker 호출이 버릴 컨테이너로 갔다" || _bad "가짜 docker 호출 기록이 없다"
# 가짜는 **보내려던 argv 를 가드보다 먼저** 적는다 — 그래서 이 단언은 붉어질 수 있다.
if command grep -q "$BIDVECTOR_PROD_PROJECT" "$SHIM_LOG"; then
  _bad "운영 이름이 든 호출이 있었다"
else
  _ok "운영 이름이 든 호출은 한 번도 없었다(가드보다 먼저 적는 로그에서 센다)"
fi
[ ! -s "$SHIM_REFUSALS" ] && _ok "가짜 docker 의 거절 0 회(바꿔치기가 매번 섰다)" || _bad "가짜 docker 가 거절한 호출이 있다"

echo "== 13. 발자국 등식 — 수렴은 목록이 아니라 등식이다 =="
# 「역할이 스스로 바꿀 수 있는 것」의 목록은 세 라운드 연속으로 깨졌다(비밀번호 · 설정 · DB 를 지정한
# 설정 · 자기 기본 권한). 그래서 수렴을 **등식**으로 잰다(계약 갱신 ⑤): 다시 친 직후의 발자국은,
# 그 사이에 역할이 무엇을 했든 처음 친 직후의 것과 **바이트로 같다**.
# 앞 절들이 남긴 것을 먼저 걷는다 — 이 절이 재는 것은 **다시 치기부터의 수렴**이다(기준은 §3 에서 떴다).
_apply --apply > "$T/out" 2> "$T/err" || _bad "발자국 등식을 재기 전 적용이 실패했다"
# 역할이 **그 역할 자신으로** 남길 수 있는 것을 한꺼번에 친다.
for s in \
  "ALTER ROLE bidvector_readonly PASSWORD 'self-set'" \
  "ALTER ROLE bidvector_readonly SET statement_timeout = '1s'" \
  "ALTER ROLE bidvector_readonly IN DATABASE bv_check SET search_path = pg_temp" \
  "ALTER DEFAULT PRIVILEGES GRANT SELECT ON TABLES TO bidvector_app" \
  "ALTER DEFAULT PRIVILEGES REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC" \
  "ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT ON SEQUENCES TO bidvector_app"; do
  if _as_role "$s" >/dev/null 2>&1; then _ok "역할이 스스로 남긴다: ${s%% *} …"; else _bad "역할이 남기지 못했다(변이가 서지 않았다): $s"; fi
done

# **거절돼야 하는 시도들** — 이 목록이 초록이면 위 여섯이 「할 수 있는 것의 전부」라는 주장이 선다.
# 표 생성은 **스키마를 한정해서** 친다. 앞 묶음이 그 역할의 `search_path` 를 `pg_temp` 로 바꿔 두므로,
# 한정하지 않은 `CREATE TABLE` 은 **임시 표**가 되어 선다(계약의 「남는 것」이고 거절이 아니다 — 실측:
# 그 한 줄 때문에 이 목록이 거짓으로 붉었다).
for s in \
  "CREATE TABLE public.census_probe_t (id int)" \
  "CREATE SCHEMA census_probe_s" \
  "CREATE DATABASE census_probe_d" \
  "COMMENT ON TABLE notice IS 'probe'" \
  "GRANT SELECT ON notice TO bidvector_readonly" \
  "ALTER ROLE bidvector_readonly RENAME TO census_probe_role" \
  "ALTER ROLE bidvector_readonly CONNECTION LIMIT 10" \
  "ALTER ROLE bidvector_app SET statement_timeout = '1s'" \
  "SELECT lo_create(991199)"; do
  if _as_role "$s" >/dev/null 2>&1; then _bad "거절돼야 하는데 섰다: $s"; else _ok "거절된다: ${s%% *} ${s#* }"; fi
done

_footprint "$T/fp-dirty" && {
  if cmp -s "$T/fp-first" "$T/fp-dirty"; then
    _bad "역할이 남긴 것이 발자국에 보이지 않는다 — 등식이 공허하다"
  else
    _ok "역할이 남긴 것이 발자국을 바꿨다(음성 대조)"
  fi
} || true

apply_rc="$(_rc _apply --apply)"
[ "$apply_rc" = 0 ] && _ok "다시 치기가 0 으로 끝난다" || _bad "다시 치기가 $apply_rc"
_footprint "$T/fp-after" && {
  if cmp -s "$T/fp-first" "$T/fp-after"; then
    _ok "발자국이 처음 친 직후와 **바이트로 같다**(수렴 등식)"
  else
    _bad "발자국이 달라졌다 — 수렴이 서지 않는다"
    diff "$T/fp-first" "$T/fp-after" >&2 || true
  fi
} || true

echo "== 14. 소유 객체 가드 — 다시 치기가 남의 객체를 지우지 않는다 =="
# **고정물을 세우는 줄도 `set -e` 로 끝나지 않게 한다**(cr r1 LOW). 앞 경우의 정리가 돌지 않아 이미
# 있으면 이 줄이 실패하고, 그러면 종말 줄 없이 끝난다 — BAD 로 세우고 계속 간다.
probe_make_rc="$(_rc _owner "CREATE TABLE guard_probe (id int); ALTER TABLE guard_probe OWNER TO bidvector_readonly; INSERT INTO guard_probe VALUES (7)")"
[ "$probe_make_rc" = 0 ] || _bad "가드 탐침을 세우지 못했다(rc ${probe_make_rc}) — 앞 run 의 정리가 남았는가"
apply_rc="$(_rc _apply --apply)"
[ "$apply_rc" = 9 ] && _ok "역할이 객체를 소유하면 적용이 9 로 선다" || _bad "소유 객체 가드 → 9 여야 하는데 $apply_rc"
_err_has 'readonly-role-guard' && _ok "가드가 사유를 말한다" || _bad "가드의 사유 문면이 없다"
[ "$(_owner "SELECT count(*) FROM guard_probe")" = 1 ] && _ok "그 표와 행이 그대로다" || _bad "가드가 섰는데 표·행이 사라졌다"
# **정리 줄이 `set -e` 로 끝나지 않게 한다** — 가드를 걷은 변이에서는 표가 이미 지워져 있어 이 줄이
# 실패하고, 그러면 종말 줄 없이 끝난다(verifier r4 L-2). 실패도 BAD 줄로 세운다.
_rc _owner "ALTER TABLE IF EXISTS guard_probe OWNER TO bv_owner" >/dev/null
# **지우기 전에 탐침이 아직 있는지를 잰다**(cr r5 L-20). `DROP … IF EXISTS` 는 대상이 있든 없든 0 으로
# 끝나므로 그 종료 코드만 보는 단언은 **닿을 수 없는 가지**를 들고 있었다 — 가드를 걷은 변이에서
# 그 자리가 **초록**이었다(실측: 탐침은 이미 지워져 있었고 psql 이 skipping 을 알렸다).
# **측정 줄은 `|| true` 로 받고 정리는 단락 평가 밖에 둔다**(cr r1 LOW). `var="$(cmd)"` 는 단순 명령이라
# `set -e` 아래에서 그대로 죽는다 — `_owner` 는 버릴 컨테이너의 psql 이고 그것이 죽으면 종말 줄이
# 사라진다. 측정이 비면 빈 값이 `_bad` 문면에 `[]` 로 보인다. 그리고 **DROP 을 `&&` 뒤에 두지 않는다**:
# 거기 두면 측정이 거짓인 판에서 정리가 건너뛰어져 다음 경우가 「이미 있다」로 죽는다.
probe_left="$(_owner "SELECT (to_regclass('guard_probe') IS NOT NULL)::text" || true)"
probe_drop_rc="$(_rc _owner "DROP TABLE IF EXISTS guard_probe")"
if [ "$probe_left" = true ] && [ "$probe_drop_rc" = 0 ]; then
  _ok "치우기 전 탐침이 아직 있었고(가드가 실제로 막았다) 치웠다"
else
  _bad "치우기 전 탐침 존재=[${probe_left}] · DROP rc ${probe_drop_rc} — 가드가 서지 않아 이미 지워졌는가(그 뒤 DROP IF EXISTS 는 있든 없든 0 이다)"
fi
apply_rc="$(_rc _apply --apply)"
[ "$apply_rc" = 0 ] && _ok "소유권을 되돌리면 적용이 다시 선다(양성 대조)" || _bad "되돌림 뒤 적용이 $apply_rc"

echo "== 14b. 가드는 소유를 열거하지 않고 여집합으로 선다 =="
# 통째로 걷는 그 명령은 소유 객체만이 아니라 **그 역할만 겨냥한 행 보안 정책**도 지운다(verifier r4 M-1).
# 가드는 「소유」를 세지 않고 **부여 항목과 그 역할 자신의 기본 권한 행이 아닌 것**을 센다.
# **행 수가 아니라 겨냥한 역할 집합을 본다**(cr r5 L-21). 그 걷기가 **그 역할만** 겨냥한 정책에서는
# 정책을 지우지만, **다른 역할과 함께** 겨냥한 정책에서는 `polroles` 에서 그 역할만 **뺀다** — 행은
# 남아 계수가 여전히 1 이라 앞 판의 단언은 그 손상을 보지 못했다(실측: 가드를 걷은 변이에서 초록).
# **표지는 둘이다**(cr r1 LOW): 정책 행이 없는 것과, 행은 있는데 겨냥한 역할이 조인에서 비는 것
# (`polroles` 가 `{0}` = `PUBLIC` 인 꼴)은 **다른 상태**다. 한 표지로 접으면 「정책이 있는데 없다」로
# 읽힌다 — 두 시험 경우는 역할을 명시해 오늘 닿지 않지만 표지를 가른다.
_policy_roles() { # 그 정책이 겨냥한 역할 이름(정렬·쉼표) 또는 두 표지 가운데 하나
  _owner "SELECT CASE WHEN NOT EXISTS (SELECT 1 FROM pg_catalog.pg_policy WHERE polname = 'guard_policy') THEN '(정책 없음)' ELSE coalesce((SELECT string_agg(r.rolname, ',' ORDER BY r.rolname) FROM pg_catalog.pg_policy p CROSS JOIN LATERAL unnest(p.polroles) AS u(oid) JOIN pg_catalog.pg_roles r ON r.oid = u.oid WHERE p.polname = 'guard_policy'), '(겨냥 역할 없음)') END" || true
}
_policy_case() { # <이름> <정책 SQL> <기대 역할 집합>
  local label="$1" policy_sql="$2" want="$3" apply_rc roles policy_left policy_make_rc policy_drop_rc
  policy_make_rc="$(_rc _owner "$policy_sql")"
  [ "$policy_make_rc" = 0 ] || _bad "$label → 정책을 세우지 못했다(rc ${policy_make_rc}) — 앞 경우의 정리가 돌지 않았는가"
  apply_rc="$(_rc _apply --apply)"
  if [ "$apply_rc" = 9 ]; then _ok "$label → 적용이 9 로 선다"; else _bad "$label → 9 여야 하는데 $apply_rc"; fi
  roles="$(_policy_roles)"
  if [ "$roles" = "$want" ]; then
    _ok "$label → 정책이 겨냥한 역할 집합이 그대로다([${roles}])"
  else
    _bad "$label → 겨냥한 역할 집합이 [${roles}] 다(기대 [${want}]) — 다시 치기가 남의 제한을 걷었다"
  fi
  # 여기도 지우기 **전에** 존재를 본다(위 탐침과 같은 사유 — `IF EXISTS` 는 없어도 0 이다).
  policy_left="$(_owner "SELECT (count(*) > 0)::text FROM pg_catalog.pg_policy WHERE polname = 'guard_policy'" || true)"
  policy_drop_rc="$(_rc _owner "DROP POLICY IF EXISTS guard_policy ON notice")"
  if [ "$policy_left" = true ] && [ "$policy_drop_rc" = 0 ]; then
    _ok "$label → 치우기 전 정책이 아직 있었고 치웠다"
  else
    _bad "$label → 치우기 전 정책 존재=[${policy_left}] · DROP rc ${policy_drop_rc} — 가드가 서지 않아 이미 지워졌는가"
  fi
  apply_rc="$(_rc _apply --apply)"
  [ "$apply_rc" = 0 ] && _ok "$label 되돌림 → 적용이 다시 선다(양성 대조)" || _bad "$label 되돌림 뒤 적용이 $apply_rc"
}
_policy_case "그 역할만 겨냥한 정책" \
  "CREATE POLICY guard_policy ON notice FOR SELECT TO bidvector_readonly USING (true)" "bidvector_readonly"
_policy_case "그 역할과 다른 역할을 함께 겨냥한 정책" \
  "CREATE POLICY guard_policy ON notice FOR SELECT TO bidvector_readonly, bidvector_app USING (true)" "bidvector_app,bidvector_readonly"

echo ""
echo "readonly-role-check: ok=${PASS} bad=${FAIL}"
[ "$FAIL" -eq 0 ] || exit 1
