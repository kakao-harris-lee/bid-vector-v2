-- M17/17F-role — **역할의 자세를 그 역할의 눈으로 재는 질의**(계약 D-8). 문서가 아니라 이 질의가
-- 접속할 때마다 재고, 어긋나면 통로가 조사 질의를 보내지 않는다.
--
-- 소비자는 둘이다: `run-readonly.sh`(질의 전 관문)와 `apply-readonly-role.sh`(적용 전후 보고).
-- 둘 다 **역할 접속**으로 이 파일의 커밋된 blob 을 보낸다 — 소유자의 눈으로 재면 「세션 주체가 그
-- 역할이다」가 애초에 거짓이라 아무것도 재지 못한다.
--
-- **전부 `pg_catalog.` 로 한정한다.** 역할은 자기 `search_path` 를 바꿔 둘 수 있고(D-7, 막는 길이
-- 없다), 한정하지 않은 이름은 그 설정을 지난다. `session_user`·`current_user`·`COALESCE` 는 스키마를
-- 붙일 수 없는 키워드다.
--
-- 비밀번호의 유무는 그 역할의 눈으로 읽을 수 없다(`pg_authid` 는 닫혀 있고 `pg_roles` 는 가린다).
-- 그래서 「비밀번호가 없다」가 아니라 「`VALID UNTIL` 이 과거다」를 본다 — 망 경로의 무력화가 그 값
-- 하나에 걸려 있고, 그 값은 역할 자신이 바꿀 수 없다.
--
-- **권한 항목은 열거가 아니라 구조 원천이다.** `pg_catalog.pg_shdepend` 는 어떤 객체의 ACL 이 한 역할을
-- 들면 **종류와 DB 를 가리지 않고** 행을 세운다 — 그래서 「다음에 생기는 ACL 자리」를 놓치지 않는다.
-- 허용은 하나뿐이다: 지금 DB 의 `pg_class` 객체이고 그것이 **부여 대상 표**인 행. 그 위에서 권한 종류가
-- SELECT 뿐인지는 `relacl`·`attacl` 이 따로 센다(`pg_shdepend` 가 종류를 싣지 않기 때문이다).
--
-- 역할 SQL 이 **걷는** 범위(public 의 관계·함수와 그 스키마·그 DB)보다 이 술어가 **넓다** — 다른
-- 스키마·카탈로그·다른 DB·기본 권한·서버 설정 매개변수·large object·테이블스페이스의 손 부여는 걷히지
-- 않고 여기서 서고, 그 부여를 낼 수 있는 것은 소유자뿐이다(경계 밖). 그 가름은 runbook §20 이 함께 적는다.
--
-- **그런데 구조 원천 하나로는 모자란다.** 그 원천은 「누가 **이 역할 앞으로** 부여를 냈는가」만 보므로
-- 모든 역할 앞으로 난 부여와 그 역할이 소유한 객체를 싣지 않는다. 그래서 **둘째 축**을 둔다 —
-- `effective-privileges` 는 「그 역할이 결국 무엇을 할 수 있는가」를 `has_*_privilege` 로 잰다(계약
-- 갱신 ④ ⓐ~ⓔ). 두 축은 서로를 대체하지 못하고, 둘 다 있어야 회귀가 닫힌다.
--
-- **보지 못하는 것도 적는다**: 모든 역할 앞으로 난 부여 가운데 그 다섯 축 밖의 것(테이블스페이스 ·
-- large object · 타입 · 언어 등)과 임시 표. 그런 부여를 낼 수 있는 것은 소유자뿐이다.
--
-- 출력은 **한 줄 요약이 먼저**다.
--   · 맞으면  `posture|ok|<읽히지 않는 표 수>|<세션 주체>`  한 줄뿐이다.
--   · 어긋나면 `posture|bad|<어긋난 항목 수>` 뒤에 항목마다 `bad|<항목>|<자세한 값>` 이 붙는다.
-- 요약 줄이 **끝까지 돈 실행에서만** 나오므로, 잘린 출력은 통과로 읽히지 않는다.
WITH me AS (
  SELECT r.oid AS rid, r.rolsuper, r.rolcreatedb, r.rolcreaterole, r.rolreplication,
         r.rolbypassrls, r.rolvaliduntil
    FROM pg_catalog.pg_roles r
   WHERE r.rolname = session_user
), granted_tables AS (
  -- 역할 SQL 이 부여를 도는 모집단과 **같은 relkind 집합**이다(뷰는 그 파일이 빼므로 여기서도 뺀다 —
  -- 둘이 갈리면 읽히지 않는 표의 계수가 영원히 0 이 아니게 된다).
  SELECT c.oid AS cid
    FROM pg_catalog.pg_class c
    JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
   WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p')
), unreadable AS (
  -- 표 단위 SELECT 와 **열 단위 SELECT** 를 함께 본다 — 열 단위로 부여된 표는 표 단위 술어에서
  -- 거짓이라, 그 술어만 쓰면 보류 열을 가진 표가 늘 「읽히지 않는다」로 세어진다.
  SELECT pg_catalog.count(*) AS n FROM granted_tables
   WHERE NOT pg_catalog.has_any_column_privilege(cid, 'SELECT')
), acl_deps AS (
  -- **구조 원천이다.** 앞 판은 카탈로그 여섯(`pg_class`·`pg_attribute`·`pg_namespace`·`pg_proc`·
  -- `pg_database`·`pg_default_acl`)을 합쳐 셌고, 그것도 결국 **열거**라 그 합집합 밖의 ACL 자리를
  -- 보지 못했다 — 서버 설정 매개변수(`GRANT ALTER SYSTEM ON PARAMETER …`, 경계 ⓒ 에 바로 닿는다) ·
  -- large object · 테이블스페이스 · **다른 DB** 의 부여 넷이 전부 `ok` 로 지나갔다(17F-role 라운드 2
  -- 보강 측정). 지금 원천은 `pg_shdepend` 다: 어떤 객체의 ACL 이 한 역할을 들면 **종류와 DB 를 가리지
  -- 않고** `deptype = 'a'` 행이 선다. 공유 카탈로그라 다른 DB 의 것도 보이고, 그 역할의 접속으로 읽힌다.
  SELECT s.dbid, s.classid, s.objid
    FROM pg_catalog.pg_shdepend s, me
   WHERE s.deptype = 'a'
     AND s.refclassid = 'pg_catalog.pg_authid'::regclass
     AND s.refobjid = me.rid
), beyond_tables AS (
  -- 허용은 **하나**다: 지금 DB 의 `pg_class` 객체이고 그것이 **부여 대상 표**다(열 단위 부여도 같은
  -- 행을 쓰고 `objsubid` 만 다르다). 그 밖의 행이 하나라도 있으면 어긋남이다.
  SELECT d.classid::regclass::text AS site
    FROM acl_deps d
   WHERE NOT (d.dbid = (SELECT oid FROM pg_catalog.pg_database WHERE datname = current_database())
              AND d.classid = 'pg_catalog.pg_class'::regclass
              AND d.objid IN (SELECT cid FROM granted_tables))
), beyond_select AS (
  -- `pg_shdepend` 는 **권한 종류를 싣지 않는다**. 그래서 관계·열의 ACL 원천은 허용된 표 위에서
  -- 「종류가 SELECT 뿐인가」를 재는 데만 남긴다.
  SELECT x.privilege_type AS priv
    FROM pg_catalog.pg_class c, LATERAL pg_catalog.aclexplode(c.relacl) x, me
   WHERE c.oid IN (SELECT cid FROM granted_tables)
     AND x.grantee = me.rid AND x.privilege_type <> 'SELECT'
  UNION ALL
  SELECT x.privilege_type
    FROM pg_catalog.pg_attribute a, LATERAL pg_catalog.aclexplode(a.attacl) x, me
   WHERE a.attrelid IN (SELECT cid FROM granted_tables)
     AND x.grantee = me.rid AND x.privilege_type <> 'SELECT'
), own_relations AS (
  -- 시스템 스키마 밖의 관계 전부(`pg_%` 는 카탈로그·toast·그 세션의 임시 스키마를 함께 뺀다).
  SELECT c.oid AS cid, c.relkind, c.relname
    FROM pg_catalog.pg_class c
    JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
   WHERE n.nspname NOT LIKE 'pg\_%' AND n.nspname <> 'information_schema'
), effective(axis, detail) AS (
  -- **둘째 축: 그 역할이 결국 무엇을 할 수 있는가**(계약 갱신 ④). 구조 원천은 「누가 **이 역할
  -- 앞으로** 부여를 냈는가」를 보므로 **모든 역할 앞으로 난 부여**와 **그 역할이 소유한 객체**를 싣지
  -- 않는다 — 그 아홉 가지에서 자세가 맞다고 나왔고 역할이 실제로 썼다(17F-role verifier r2 재현).
  -- `has_*_privilege` 는 모든 역할 경로와 멤버십을 함께 푼다.
  -- **술어를 `CASE` 안에 둔다.** `WHERE relkind = … AND has_…_privilege(…)` 는 평가 순서를 보장하지
  -- 않아, 시퀀스 술어가 인덱스·제약에도 불려 질의가 통째로 선다(실측: `"account_pkey" is not a
  -- sequence`). `CASE` 는 필요한 가지만 평가한다.
  SELECT 'relation-write', relname
    FROM own_relations
   WHERE CASE
           WHEN relkind IN ('r', 'p', 'v', 'm', 'f')
             THEN pg_catalog.has_table_privilege(cid, 'INSERT,UPDATE,DELETE,TRUNCATE,REFERENCES,TRIGGER')
                  OR pg_catalog.has_any_column_privilege(cid, 'INSERT,UPDATE,REFERENCES')
           ELSE false
         END
  UNION ALL
  SELECT 'sequence-use', relname
    FROM own_relations
   WHERE CASE
           WHEN relkind = 'S' THEN pg_catalog.has_sequence_privilege(cid, 'USAGE,UPDATE')
           ELSE false
         END
  UNION ALL
  -- **직접 부여 없이 읽히는 열** — 모든 역할 앞으로 난 읽기 부여가 보류 열을 여는 길이다. 보류 열
  -- 목록을 여기 다시 적지 않는다(사본 0): 「유효 SELECT 가 참인데 그 역할 앞의 표·열 ACL 항목이
  -- 없다」로 잰다.
  SELECT 'column-read-without-grant', r.relname || '.' || a.attname
    FROM own_relations r
    JOIN pg_catalog.pg_class c ON c.oid = r.cid
    JOIN pg_catalog.pg_attribute a ON a.attrelid = r.cid AND a.attnum > 0 AND NOT a.attisdropped,
         me
   WHERE CASE
           WHEN r.relkind IN ('r', 'p', 'v', 'm', 'f')
             THEN pg_catalog.has_column_privilege(r.cid, a.attnum, 'SELECT')
           ELSE false
         END
     AND NOT EXISTS (SELECT FROM pg_catalog.aclexplode(c.relacl) x
                      WHERE x.grantee = me.rid AND x.privilege_type = 'SELECT')
     AND NOT EXISTS (SELECT FROM pg_catalog.aclexplode(a.attacl) x
                      WHERE x.grantee = me.rid AND x.privilege_type = 'SELECT')
  UNION ALL
  SELECT 'schema-create', n.nspname
    FROM pg_catalog.pg_namespace n
   WHERE n.nspname NOT LIKE 'pg\_%' AND n.nspname <> 'information_schema'
     AND pg_catalog.has_schema_privilege(n.oid, 'CREATE')
  UNION ALL
  -- **TEMP 는 세지 않는다** — 임시 표는 계약의 「남는 것」이고 모든 역할의 기본값이라, 넣으면 자세가
  -- 영구히 어긋난다.
  SELECT 'database-create', d.datname
    FROM pg_catalog.pg_database d
   WHERE pg_catalog.has_database_privilege(d.oid, 'CREATE')
  UNION ALL
  SELECT 'definer-function', n.nspname || '.' || p.proname
    FROM pg_catalog.pg_proc p
    JOIN pg_catalog.pg_namespace n ON n.oid = p.pronamespace
   WHERE n.nspname NOT LIKE 'pg\_%' AND n.nspname <> 'information_schema'
     AND p.prosecdef AND p.prorettype <> 'pg_catalog.trigger'::regtype
     AND pg_catalog.has_function_privilege(p.oid, 'EXECUTE')
  UNION ALL
  -- 소유한 객체는 ACL 이 없어도 전권이다 — 구조 원천의 **소유 의존** 행으로 센다.
  SELECT 'owned-object', s.classid::regclass::text
    FROM pg_catalog.pg_shdepend s, me
   WHERE s.deptype = 'o' AND s.refclassid = 'pg_catalog.pg_authid'::regclass AND s.refobjid = me.rid
  UNION ALL
  -- **시스템 스키마 안의 관계는 위 모집단 밖이다**(카탈로그는 모든 역할 읽기가 기본값이라 넣으면 자세가
  -- 영구히 어긋난다). 그 가운데 경계 ⓓ 에 바로 닿는 **자격 재료 표 둘**만 직접 잰다 — 모든 역할 앞으로
  -- 난 읽기 부여든 이 역할 앞의 것이든, 읽히면 어긋남이다(그 둘은 기본값에서 닫혀 있다).
  SELECT 'credential-catalog-read', c.relname
    FROM pg_catalog.pg_class c
   WHERE c.oid IN ('pg_catalog.pg_authid'::regclass, 'pg_catalog.pg_shadow'::regclass)
     AND pg_catalog.has_table_privilege(c.oid, 'SELECT')
  UNION ALL
  SELECT 'parameter-all-roles', pa.parname
    FROM pg_catalog.pg_parameter_acl pa, LATERAL pg_catalog.aclexplode(pa.paracl) x
   WHERE x.grantee = 0
), violation(item, detail) AS (
  SELECT 'session-subject', session_user || '/' || current_user
   WHERE session_user <> 'bidvector_readonly' OR current_user <> 'bidvector_readonly'
  UNION ALL
  SELECT 'privilege-attributes',
         pg_catalog.concat_ws(',', CASE WHEN rolsuper THEN 'super' END,
                                   CASE WHEN rolcreatedb THEN 'createdb' END,
                                   CASE WHEN rolcreaterole THEN 'createrole' END,
                                   CASE WHEN rolreplication THEN 'replication' END,
                                   CASE WHEN rolbypassrls THEN 'bypassrls' END)
    FROM me
   WHERE rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls
  UNION ALL
  SELECT 'valid-until', COALESCE(rolvaliduntil::text, 'none')
    FROM me
   WHERE rolvaliduntil IS NULL OR rolvaliduntil > pg_catalog.now()
  UNION ALL
  SELECT 'memberships', pg_catalog.count(*)::text
    FROM pg_catalog.pg_auth_members m, me
   WHERE m.member = me.rid
  HAVING pg_catalog.count(*) > 0
  UNION ALL
  SELECT 'role-settings', pg_catalog.count(*)::text
    FROM pg_catalog.pg_db_role_setting s, me
   WHERE s.setrole = me.rid
  HAVING pg_catalog.count(*) > 0
  UNION ALL
  SELECT 'acl-beyond-tables',
         pg_catalog.count(*)::text || ' ' || pg_catalog.string_agg(DISTINCT site, ',')
    FROM beyond_tables
  HAVING pg_catalog.count(*) > 0
  UNION ALL
  SELECT 'acl-beyond-select',
         pg_catalog.count(*)::text || ' ' || pg_catalog.string_agg(DISTINCT priv, ',')
    FROM beyond_select
  HAVING pg_catalog.count(*) > 0
  UNION ALL
  SELECT 'effective-privileges',
         pg_catalog.count(*)::text || ' ' || pg_catalog.string_agg(DISTINCT axis, ',')
    FROM effective
  HAVING pg_catalog.count(*) > 0
  UNION ALL
  SELECT 'large-object-execute',
         pg_catalog.concat_ws(',',
           CASE WHEN pg_catalog.has_function_privilege('pg_catalog.lo_create(oid)', 'EXECUTE') THEN 'lo_create' END,
           CASE WHEN pg_catalog.has_function_privilege('pg_catalog.lo_creat(integer)', 'EXECUTE') THEN 'lo_creat' END,
           CASE WHEN pg_catalog.has_function_privilege('pg_catalog.lo_from_bytea(oid,bytea)', 'EXECUTE') THEN 'lo_from_bytea' END)
   WHERE pg_catalog.has_function_privilege('pg_catalog.lo_create(oid)', 'EXECUTE')
      OR pg_catalog.has_function_privilege('pg_catalog.lo_creat(integer)', 'EXECUTE')
      OR pg_catalog.has_function_privilege('pg_catalog.lo_from_bytea(oid,bytea)', 'EXECUTE')
)
SELECT line FROM (
  SELECT 0 AS ord,
         CASE WHEN (SELECT pg_catalog.count(*) FROM violation) = 0
              THEN 'posture|ok|' || (SELECT n FROM unreadable)::text || '|' || session_user
              ELSE 'posture|bad|' || (SELECT pg_catalog.count(*) FROM violation)::text
         END AS line
  UNION ALL
  SELECT 1, 'bad|' || item || '|' || COALESCE(detail, '') FROM violation
) ordered ORDER BY ord, line;
