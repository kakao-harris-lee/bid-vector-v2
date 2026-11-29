#!/usr/bin/env bash
# M6/6B-2 D-1 — 논리 백업 한 벌과 **복원 등식의 재료**(manifest)를 한 번에 뜬다.
#
# 이 스크립트는 **자격증명을 받지 않는다.** 인자는 대상 컨테이너와 출력 디렉터리(와 선택
# 적인 데이터베이스 이름)뿐이고, 모든 DB 접속은 `docker exec` 로 **컨테이너 안에서 유닉스
# 소켓**을 통해 일어난다. 공식 postgres 이미지의 `pg_hba.conf` 는 소켓 줄이 `trust` 이므로
# 암호가 필요 없다 — 값이 호스트 argv(`/proc/<pid>/cmdline`)·환경·로그 어디에도 실리지
# 않는다. 슈퍼유저·DB 이름은 컨테이너 자신의 `POSTGRES_USER`·`POSTGRES_DB` 에서 읽는다.
#
# **`--no-role-passwords` 를 쓴다.** 맨 `pg_dumpall --roles-only` 은 로그인 역할의
# SCRAM 검증자(`PASSWORD 'SCRAM-SHA-256$...'`)를 평문 파일에 적는다 — 2026-10-05 실측으로
# 그 한 줄이 `config/quality/leak-patterns.txt` 참조 스캔에 걸린다. 이 slice 의 위협 모델은
# 「자격 값이 백업 산출물에 없다」를 방어 대상으로 세우므로 검증자를 담지 않는다. 잃는 것은
# 없다: 복원이 필요로 하는 것은 역할의 **존재·속성·소속**이고(그래야 GRANT 가 해소된다),
# `bidvector_app` 은 NOLOGIN 이라 애초에 암호가 없다. 로그인 역할의 암호는 복원 시점에
# 환경이 준다(운영 절차는 runbook §금지·주의).
#
# 산출: `roles.sql`(클러스터 역할) · `db.dump`(pg_dump custom) · `manifest.json`.
# manifest 의 `measurements` 객체가 복원 등식의 양변이다 — `db-restore.sh --compare` 가
# 같은 스크립트로 복원본에서 다시 재어 키 단위로 맞춘다(두 번째 구현이 없다).
#
# **표 내용 지문은 「행 지문들의 지문」이다**(M16/backup-hash). 앞 판은 표 전체를 한 문자열로
# 모아(`string_agg(r::text …)`) 해시했고, PostgreSQL 의 문자열 한도는 1 GB 다 — 운영
# `raw_observation` 이 그 한도를 넘자 **백업 자체가 서지 못했다**(2026-11-29: 반입이 직전 백업에서
# 멈췄다. `Cannot enlarge string buffer containing 1073735384 bytes`). 지금은 행마다 고정 길이
# 지문을 내고 묶음으로 접으므로 한도가 표 바이트의 함수가 아니다(계산은 `_table_digest_select`).
#
# 지문의 **꼴을 manifest 가 이름으로 싣는다**(`digestForms.tableContent`). 옛 백업의 manifest 는
# 그 이름을 싣지 않고, 그 부재가 옛 꼴이라는 뜻이다 — 비교는 양변의 이름이 같을 때만 그 축을
# 등식으로 판정하고 다르면 **「비교 불가」**로 가른다(`db-restore.sh --compare`, 종료 코드 4).
# `schema` 는 `bidvector-db-backup/1` 로 둔다: manifest 의 **모양**은 더하기만 했고(읽는 쪽이
# 모르는 칸을 무시한다), 바뀐 것은 한 측정의 **계산법**이다. 모양 단언을 값 집합으로 벌리면
# 「어느 꼴인가」는 여전히 알 수 없으므로, 그 질문에 답하는 칸을 따로 둔 것이 이 선택이다.
# 표별 칸 이름도 `contentSha256` → `contentDigest` 로 **바꾼다** — 값의 뜻이 바뀌었으므로, 옛
# 이름을 그대로 읽는 소비자는 등식이 어긋나는 것이 아니라 **키가 없어 멈춰야** 한다(fail-closed).
#
# 표 목록·역할 목록·시퀀스 목록은 전부 **카탈로그에서 발견**한다(손 목록 0) — 새 표가
# 생기면 등식이 저절로 그 표를 포함한다.
#
# 종료 코드: 2 도구 부재 · 3 사용법·대상 오류 · 1 측정·덤프 실패.
set -euo pipefail

_die() { echo "db-backup: $1" >&2; exit "${2:-1}"; }

_usage() {
  cat >&2 <<'USAGE'
usage: tools/db-backup.sh <container> <output-dir> [<database>]
  <container>   대상 postgres 컨테이너 이름 또는 ID(동작 중이어야 한다)
  <output-dir>  산출물을 쓸 디렉터리(없으면 만든다, 비어 있어야 한다)
  <database>    생략하면 컨테이너의 POSTGRES_DB
USAGE
  exit 3
}

[ "$#" -ge 2 ] && [ "$#" -le 3 ] || _usage
CONTAINER="$1"
OUT="$2"
DATABASE="${3:-}"

for tool in docker jq sha256sum; do
  command -v "$tool" >/dev/null 2>&1 || _die "$tool 이 필요하다" 2
done

[ "$(docker inspect -f '{{.State.Running}}' "$CONTAINER" 2>/dev/null || echo false)" = "true" ] \
  || _die "컨테이너 '$CONTAINER' 가 동작 중이 아니다" 3

SUPERUSER="$(docker exec "$CONTAINER" printenv POSTGRES_USER)" \
  || _die "컨테이너에 POSTGRES_USER 가 없다 — postgres 컨테이너가 맞는가" 3
[ -n "$DATABASE" ] || DATABASE="$(docker exec "$CONTAINER" printenv POSTGRES_DB)" \
  || _die "컨테이너에 POSTGRES_DB 가 없다 — 데이터베이스 이름을 인자로 준다" 3

mkdir -p "$OUT"
[ -z "$(ls -A "$OUT")" ] || _die "출력 디렉터리 '$OUT' 가 비어 있지 않다" 3

# 컨테이너 안에서만 도는 질의 — 호스트 argv 에 실리는 것은 SQL 뿐이다.
_psql() {
  docker exec -i "$CONTAINER" psql -X -q -t -A -v ON_ERROR_STOP=1 \
    -U "$SUPERUSER" -d "$DATABASE" -c "$1"
}

# 발견한 식별자를 질의 문자열로 되돌리기 전에 모양을 확인한다 — 카탈로그에서 온 이름이지만
# 생성 경로가 바뀌어도 이 스크립트가 임의의 SQL 을 조립하지 않게 한다.
_assert_plain_identifier() {
  case "$1" in
    '' | *[!a-z0-9_]*) _die "식별자 모양이 아니다: '$1'" 1 ;;
  esac
}

# `flyway_schema_history` 는 이 목록에서 뺀다 — 그 표의 정본 측정은 아래 `flywayHistory`
# 이고(행 집합 전체 해시라 내용 해시보다 강하다), 두 자리에서 재면 같은 사실이 두 번
# 들어가 **되돌림 판정이 갈라진다**: forward-fix 뒤 이력은 늘어나는 것이 정상인데
# `tables` 쪽 사본이 그것을 「데이터가 돌아오지 않았다」로 신고했다(2026-10-05 실측).
# 권한 행렬에는 그대로 남는다 — 이력 표의 GRANT 는 6B-1 축9 가 못 박은 사실이다.
Q_TABLES=$(cat <<'SQL'
select table_name from information_schema.tables
 where table_schema = 'public' and table_type = 'BASE TABLE'
   and table_name <> 'flyway_schema_history'
 order by table_name
SQL
)

# Flyway 이력은 **행 집합 전체의 해시**로 잡는다. 복원본의 이 값이 같으면 같은 이력이고,
# 마이그레이션 파일이 같은 checkout 이라면 `validate()` 의 답도 같다(validate 는 이력 행과
# 파일 체크섬만 보는 순수 함수다). 이력 표가 아예 없는 복원(데이터만 복원한 사고)은
# "ABSENT" 로 드러난다. 최대 버전은 `installed_rank` 순서로 집는다 — `version` 은 TEXT 라
# `max()` 가 사전식이라서 '9' > '17' 이 된다.
Q_FLYWAY=$(cat <<'SQL'
select jsonb_build_object(
         'rows', count(*),
         'topVersion', (select version from public.flyway_schema_history
                         order by installed_rank desc limit 1),
         'rowSetSha256', encode(sha256(convert_to(
           coalesce(string_agg(h::text, chr(10) order by h::text), ''), 'UTF8')), 'hex'))
  from public.flyway_schema_history h
SQL
)

# 이력 표의 **존재 여부를 먼저 묻는다.** CASE 안에 넣어 가릴 수 없다 — PostgreSQL 은 쓰이지
# 않는 가지도 파싱하므로 표가 없으면 `to_regclass` 가드가 있어도 문장 전체가 거부된다.
# 데이터만 복원하고 이력 표를 빠뜨린 사고가 이 자리에서 "ABSENT" 로 드러나야 한다.
_flyway_json() {
  if [ "$(_psql "select to_regclass('public.flyway_schema_history') is not null")" != "t" ]; then
    printf '"ABSENT"'
    return 0
  fi
  _psql "$Q_FLYWAY"
}

# 행이 0 인 표에서는 내용 해시가 같아지므로 **열 구조를 따로** 잰다 — 빈 표의 열을 잃은
# 복원이 내용 해시만으로는 드러나지 않는다(forward-fix 의 DROP COLUMN 도 이 축이 본다).
Q_COLUMNS=$(cat <<'SQL'
select coalesce(jsonb_object_agg(table_name, cols), '{}'::jsonb) from (
  select table_name,
         jsonb_agg(jsonb_build_array(column_name, data_type, is_nullable,
                                     coalesce(column_default, ''), is_identity)
                   order by ordinal_position) as cols
    from information_schema.columns
   where table_schema = 'public' and table_name <> 'flyway_schema_history'
   group by table_name) c
SQL
)

# IDENTITY 현재값 — 복원 뒤 다음 INSERT 가 기존 키와 충돌하지 않는지의 축.
Q_SEQUENCES=$(cat <<'SQL'
select coalesce(jsonb_object_agg(sequencename, coalesce(last_value::text, 'unset')), '{}'::jsonb)
  from pg_sequences where schemaname = 'public'
SQL
)

# 역할은 **클러스터** 객체다 — `pg_dump <db>` 가 담지 않는다. 새 클러스터로 복원할 때
# `roles.sql` 을 먼저 넣지 않으면 GRANT 가 전부 실패한다(조사 4.1 ①).
Q_ROLES=$(cat <<'SQL'
select coalesce(jsonb_object_agg(rolname, jsonb_build_object(
         'super', rolsuper, 'inherit', rolinherit, 'createrole', rolcreaterole,
         'createdb', rolcreatedb, 'login', rolcanlogin,
         'replication', rolreplication, 'bypassrls', rolbypassrls)), '{}'::jsonb)
  from pg_roles where rolname not like 'pg\_%'
SQL
)

# 축9 유효 권한 행렬 — `CleanMigrationPrivilegeTest`(6B-1)와 같은 술어다:
# `has_*_privilege` 가 직접 부여·PUBLIC 부여·역할 상속을 모두 해소한다. 역할 목록도 객체
# 목록도 카탈로그에서 발견한다(그 test 의 손 기대 행렬은 clean DB 재현 축이고, 여기서는
# 원본 대 복원본의 **등식**이 판정이다).
#
# 표만이 아니라 **시퀀스와 함수**까지 잰다(2026-10-05 verifier L-2) — V2 가 시퀀스에 USAGE 를
# 주고 `SECURITY DEFINER` 감사 함수에 EXECUTE 를 주므로, 표 GRANT 만 보면 그 둘의 상실이
# 단독으로는 드러나지 않는다. 키에 종류 접두를 붙여 한 역할의 행렬 안에서 섞이지 않게 한다.
Q_PRIVILEGES=$(cat <<'SQL'
select coalesce(jsonb_object_agg(rolname, matrix), '{}'::jsonb) from (
  select r.rolname, jsonb_object_agg(o.key, o.priv) as matrix
    from pg_roles r
    cross join lateral (
      select 'table/' || c.relname as key,
             jsonb_build_object(
               'select',     has_table_privilege(r.oid, c.oid, 'SELECT'),
               'insert',     has_table_privilege(r.oid, c.oid, 'INSERT'),
               'update',     has_table_privilege(r.oid, c.oid, 'UPDATE'),
               'delete',     has_table_privilege(r.oid, c.oid, 'DELETE'),
               'truncate',   has_table_privilege(r.oid, c.oid, 'TRUNCATE'),
               'references', has_table_privilege(r.oid, c.oid, 'REFERENCES'),
               'trigger',    has_table_privilege(r.oid, c.oid, 'TRIGGER')) as priv
        from pg_class c join pg_namespace n on n.oid = c.relnamespace
       where c.relkind = 'r' and n.nspname = 'public'
      union all
      select 'sequence/' || c.relname,
             jsonb_build_object(
               'usage',  has_sequence_privilege(r.oid, c.oid, 'USAGE'),
               'select', has_sequence_privilege(r.oid, c.oid, 'SELECT'),
               'update', has_sequence_privilege(r.oid, c.oid, 'UPDATE'))
        from pg_class c join pg_namespace n on n.oid = c.relnamespace
       where c.relkind = 'S' and n.nspname = 'public'
      union all
      select 'function/' || p.oid::regprocedure::text,
             jsonb_build_object('execute', has_function_privilege(r.oid, p.oid, 'EXECUTE'))
        from pg_proc p join pg_namespace n on n.oid = p.pronamespace
       where n.nspname = 'public'
    ) o
   where r.rolname not like 'pg\_%' and not r.rolsuper
   group by r.rolname) m
SQL
)

# `SECURITY DEFINER` 함수의 **소유자**가 복원에서 바뀌면 감사 삽입이 누구 권한으로 도는지가
# 조용히 달라진다(조사 4.1 ②) — 소유자와 보안 속성을 같이 잰다. 키는 **전 서명**
# (`regprocedure`)이다 — 이름+인자 수로 잡으면 타입만 다른 오버로드가 같은 키를 들어
# `jsonb_object_agg` 가 조용히 뒤엣것만 남긴다(2026-10-05 code-review G-9).
Q_FUNCTIONS=$(cat <<'SQL'
select coalesce(jsonb_object_agg(p.oid::regprocedure::text, jsonb_build_object(
         'owner', pg_get_userbyid(p.proowner), 'securityDefiner', p.prosecdef)), '{}'::jsonb)
  from pg_proc p join pg_namespace n on n.oid = p.pronamespace
 where n.nspname = 'public'
SQL
)

Q_TRIGGERS=$(cat <<'SQL'
select coalesce(jsonb_object_agg(c.relname || '.' || t.tgname, pg_get_triggerdef(t.oid)), '{}'::jsonb)
  from pg_trigger t
  join pg_class c on c.oid = t.tgrelid
  join pg_namespace n on n.oid = c.relnamespace
 where not t.tgisinternal and n.nspname = 'public'
SQL
)

Q_CONSTRAINTS=$(cat <<'SQL'
select coalesce(jsonb_object_agg(conrelid::regclass::text || '.' || conname,
                                 pg_get_constraintdef(oid)), '{}'::jsonb)
  from pg_constraint
 where connamespace = 'public'::regnamespace and conrelid <> 0
SQL
)

# 인코딩·collation 이 다른 클러스터로 복원하면 정렬과 비교가 조용히 달라진다 — 복원 쪽이
# 같은 값으로 데이터베이스를 만들도록 소유자까지 같이 담는다.
Q_DATABASE=$(cat <<'SQL'
select jsonb_build_object('owner', pg_get_userbyid(datdba),
                          'encoding', pg_encoding_to_char(encoding),
                          'collate', datcollate, 'ctype', datctype)
  from pg_database where datname = current_database()
SQL
)

# 표 내용 지문의 **꼴 이름**. 값의 뜻이 바뀌면 이 이름이 바뀐다 — 이름이 같을 때만 비교가 그 축을
# 등식으로 판정하고, `db-restore.sh` 는 **아는 이름만** 받는다(모르는 이름은 판정 불가로 선다).
#
# **이 이름은 계산을 증명하지 않는다.** 이름끼리의 등식은 문자열 비교이므로, 계산만 옛 꼴로 돌려
# 놓고 이름을 그대로 두면 아무 단언도 서지 않는다(2026-11-30 실측: 그 변이에서 리허설 6 절이
# 초록이었다). 계산을 묶는 것은 `tools/db-rehearsal.sh` 6 절의 **골든 벡터**다 — 고정 행들의
# 지문을 그 절이 셸 도구로 따로 접어 등식으로 맞춘다. 이름을 올리는 정당한 변경은 그 골든 값도
# 같은 커밋에서 바꾸게 되어 있고, 이름만 올리거나 계산만 바꾸는 쪽은 둘 중 하나가 붉는다.
TABLE_CONTENT_DIGEST_FORM='sha256-rows-hex2bucket/1'

# **한도 계산.** 묶음 문자열은 행마다 `hex 64 자 + 개행` = 65 바이트다. PostgreSQL 의 문자열
# 한도는 1,073,741,823 바이트이므로 한 묶음은 약 16,519,104 행에서 그 벽에 닿는다. 상한을 그
# 1/4 인 4,000,000 행(260,000,000 바이트 ≈ 한도의 24 %)에 두어 **벽에 부딪치기 전에** 스스로
# 선다. 묶음은 hex 두 자라 256 개이므로 이 상한은 표 전체로 약 10.2 억 행에 해당한다. 상한에
# 닿는 날 할 일은 묶음 키를 한 자 늘리는 것인데(묶음 16 배 · 묶음당 1/16) **그러면 묶음 수가
# 4,096 이 되어 아래 둘째 가지가 즉시 선다** — 그래서 처방은 늘 셋이 한 묶음이다: 묶음 키 한 자 ·
# `TABLE_DIGEST_BUCKETS` 16 배 · 꼴 이름의 판 번호(와 리허설의 골든 값). 바깥 겹은 묶음마다 한
# 줄(≤ 80 바이트)이라 ≤ 20 KB 로 고정이다.
#
# 이 상한은 문자열 한도 앞의 자기 정지일 뿐이다 — **실질 벽은 임시 디스크**다(행마다 64 바이트를
# 실체화하고 묶음 집계가 외부 정렬로 흘린다. 3.15 M 행에서 약 450 MB). 상한에 닿는 규모에서는 그
# 전에 임시 공간이 먼저 모자랄 수 있고, 이 단언은 측정이 **성공한 뒤에** 돌므로 그 실패를 미리
# 막지 못한다(runbook 알려진 제한).
TABLE_DIGEST_BUCKET_ROW_LIMIT=4000000
TABLE_DIGEST_BUCKETS=256

# 표 하나의 측정 질의 — 행 수와 **행 지문들의 지문**.
#   ① 행마다 `sha256(r::text)` 를 hex 로 낸다 — 길이가 64 로 고정된다(한도 계산의 전제).
#   ② 행 지문의 앞 두 자로 256 묶음으로 가르고, 묶음 안의 행 지문을 정렬해 이어 붙여 sha256.
#   ③ `묶음 행수 묶음지문` 줄을 묶음 키 순으로 이어 붙여 sha256 — 그것이 표의 지문이다.
# 정렬이 **집계 안에** 있으므로 행이 어느 순서로 들어와도(물리 배치·병렬 계획) 답이 같다 —
# 2026-11-29 실측: 같은 3,151,982 행 표에서 기본 계획(병렬 4) · `max_parallel_workers_per_gather=0`
# · 아래 `materialized` 꼴 셋이 모두 같은 지문을 냈고, 같은 내용을 역순으로 넣은 두 표도 같았다.
# 묶음 키를 **행 지문에서** 뽑는 것이 그 무관함의 근거다(물리 위치 `ctid` 를 쓰면 깨진다).
#
# 정렬 기준은 DB 의 collation 이 아니라 `"C"` 다 — 같은 내용이 클러스터 설정에 따라 다른 지문을
# 내지 않게 한다(복원 대상은 원본과 같은 collation 으로 만들지만, 지문이 그 가정에 기대지 않는다).
#
# `materialized` 는 행 지문을 **한 번만** 계산하게 한다. 없으면 PostgreSQL 이 CTE 를 펼쳐 같은
# sha256 을 정렬 키와 출력에서 두 번 계산하고, 그 정렬이 행 전체를 들고 가 임시 디스크가 열 배가
# 된다(2026-11-29 실측: 240 MB 대 2.4 GB · 22.7 초 대 36 초).
#
# 전행 참조를 `row(t.*)` 로 쓴다. 수식 없는 `t` 는 PostgreSQL 이 **먼저 열 이름으로** 해소하므로,
# 표에 `t` 라는 열이 생기면 지문이 조용히 **그 한 열의 해시**로 줄어든다(실측: `t` 열을 가진 두 표가
# id 가 달라도 같은 지문). `t.*` 는 수식된 별 표현이라 관계만 가리킬 수 있어 그 가려짐이 구조적으로
# 불가능하다. **지문 값은 바뀌지 않는다** — 2026-11-30 실측으로 한 열·NULL·빈 문자열·TIMESTAMPTZ·
# NUMERIC 표에서 행 텍스트가 바이트 동일이고, 예행 사본 `raw_observation` 3,151,982 행의 지문이
# 같은 값(`fe69b3f0…`)이다. 그래서 꼴 이름을 올리지 않는다.
_table_digest_select() { # <표 이름 — 이미 _assert_plain_identifier 를 지난 것>
  cat <<SQL
select '$1' as name, rows, content, buckets, maxbucket from (
  with rowdig as materialized (
    select encode(sha256(convert_to(row(t.*)::text, 'UTF8')), 'hex') as h from public.$1 t
  ), bucket as (
    select substr(h, 1, 2) as b, count(*) as n,
           encode(sha256(convert_to(string_agg(h, chr(10) order by h collate "C"), 'UTF8')), 'hex') as bh
      from rowdig group by 1
  )
  select coalesce(sum(n), 0)::text as rows,
         coalesce(encode(sha256(convert_to(
           string_agg(b || ' ' || n::text || ' ' || bh, chr(10) order by b collate "C"),
           'UTF8')), 'hex'), 'empty') as content,
         count(*)::text as buckets,
         coalesce(max(n), 0)::text as maxbucket
    from bucket
) d
SQL
}

# 표 목록은 위 질의가 발견한 것을 그대로 쓴다. 묶음 수·최대 묶음 행수는 **상한 단언에만** 쓰고
# manifest 에는 넣지 않는다 — 내용의 함수라 등식에 새 정보를 더하지 않으면서 비교의 첫 어긋남
# 이름을 흔든다(`buckets` 가 `contentDigest` 보다 사전순으로 앞이다).
_tables_json() {
  local tables table body="" sep="" raw over
  tables="$(_psql "$Q_TABLES")"
  while IFS= read -r table; do
    [ -n "$table" ] || continue
    _assert_plain_identifier "$table"
    body="${body}${sep}$(_table_digest_select "$table")"
    sep=" union all "
  done <<EOF
$tables
EOF
  if [ -z "$body" ]; then printf '{}'; return 0; fi
  raw="$(_psql "select coalesce(jsonb_object_agg(name, jsonb_build_object('rows', rows, 'contentDigest', content, 'buckets', buckets, 'maxBucketRows', maxbucket)), '{}'::jsonb) from ( $body ) m")" \
    || _die "표 내용 지문을 재지 못했다" 1
  # 상한 단언 — 묶음이 이미 계산된 뒤이므로 이것은 **벽에 닿기 전의 자기 정지**다(위 한도 계산).
  over="$(printf '%s' "$raw" | jq -r \
      --argjson rowlimit "$TABLE_DIGEST_BUCKET_ROW_LIMIT" \
      --argjson bucketlimit "$TABLE_DIGEST_BUCKETS" '
      to_entries
      | map(select(((.value.maxBucketRows | tonumber) > $rowlimit)
                   or ((.value.buckets | tonumber) > $bucketlimit))
            | "\(.key)(묶음 \(.value.buckets)개 · 최대 묶음 \(.value.maxBucketRows)행)")
      | join(", ")')" \
    || _die "표 내용 지문의 상한을 판정하지 못했다" 1
  [ -z "$over" ] \
    || _die "표 내용 지문의 묶음이 상한을 넘었다: ${over} — 상한은 묶음당 ${TABLE_DIGEST_BUCKET_ROW_LIMIT}행 · 묶음 ${TABLE_DIGEST_BUCKETS}개다. 처방은 셋이 한 묶음이다: _table_digest_select 의 묶음 키를 한 자 늘리고(묶음 16배) TABLE_DIGEST_BUCKETS 를 16배로 올리고 TABLE_CONTENT_DIGEST_FORM 의 판 번호를 올린다 — db-rehearsal.sh 의 같은 이름과 골든 값도 함께. 묶음 키만 늘리면 묶음 수 가지가 바로 다시 선다" 1
  printf '%s' "$raw" | jq -c 'map_values({rows, contentDigest})'
}

# 표 측정은 **먼저 받는다.** `_tables_json` 의 상한 단언은 psql 의 오류가 아니라 이 스크립트가
# 내리는 결정이고, 그 결정이 아래 `--argjson` 자리에서 터지면 사유가 jq 의 「invalid JSON text」
# 로 번역된다(함수 안의 `exit` 는 명령 치환의 서브셸만 끝낸다). 먼저 받으면 덤프 앞에서 서므로
# 반쯤 실패한 산출물도 남지 않는다. 나머지 측정은 실패하면 psql 이 제 사유를 먼저 찍는다.
TABLES_JSON="$(_tables_json)" || _die "표 측정이 섰다 — 위 사유" 1

docker exec "$CONTAINER" pg_dumpall -U "$SUPERUSER" --roles-only --no-role-passwords \
  > "$OUT/roles.sql" || _die "역할 덤프 실패" 1
docker exec "$CONTAINER" pg_dump -U "$SUPERUSER" -d "$DATABASE" --format=custom \
  > "$OUT/db.dump" || _die "스키마·데이터 덤프 실패" 1

jq -n \
  --arg container "$CONTAINER" \
  --arg database "$DATABASE" \
  --arg takenAt "$(date -Is)" \
  --arg dumpVersion "$(docker exec "$CONTAINER" pg_dump --version)" \
  --arg tableContentDigestForm "$TABLE_CONTENT_DIGEST_FORM" \
  --arg rolesSha "$(sha256sum "$OUT/roles.sql" | cut -d' ' -f1)" \
  --arg dumpSha "$(sha256sum "$OUT/db.dump" | cut -d' ' -f1)" \
  --argjson database_props "$(_psql "$Q_DATABASE")" \
  --argjson flywayHistory "$(_flyway_json)" \
  --argjson tables "$TABLES_JSON" \
  --argjson columns "$(_psql "$Q_COLUMNS")" \
  --argjson sequences "$(_psql "$Q_SEQUENCES")" \
  --argjson roles "$(_psql "$Q_ROLES")" \
  --argjson privilegeMatrix "$(_psql "$Q_PRIVILEGES")" \
  --argjson functions "$(_psql "$Q_FUNCTIONS")" \
  --argjson triggers "$(_psql "$Q_TRIGGERS")" \
  --argjson constraints "$(_psql "$Q_CONSTRAINTS")" \
  '{
     schema: "bidvector-db-backup/1",
     digestForms: { tableContent: $tableContentDigestForm },
     source: { container: $container, database: $database, takenAt: $takenAt, dumpVersion: $dumpVersion },
     artifacts: { "roles.sql": { sha256: $rolesSha }, "db.dump": { sha256: $dumpSha } },
     measurements: {
       database: $database_props,
       flywayHistory: $flywayHistory,
       tables: $tables,
       columns: $columns,
       sequences: $sequences,
       roles: $roles,
       privilegeMatrix: $privilegeMatrix,
       functions: $functions,
       triggers: $triggers,
       constraints: $constraints
     }
   }' > "$OUT/manifest.json" || _die "manifest 조립 실패" 1

# 표지 줄만 낸다 — 산출물 전문도, manifest 전문도 찍지 않는다.
jq -r '"db-backup: \(.source.database) — Flyway 이력 "
       + (if (.measurements.flywayHistory | type) == "string" then "ABSENT"
          else "\(.measurements.flywayHistory.rows)행 top \(.measurements.flywayHistory.topVersion)" end)
       + " · 표 \(.measurements.tables | length)"
       + " · 역할 \(.measurements.roles | length)"
       + " · 권한 행렬 \(.measurements.privilegeMatrix | length)역할"' "$OUT/manifest.json"
