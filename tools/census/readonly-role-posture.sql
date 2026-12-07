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
-- **권한 항목은 ACL 전수다.** 그 역할을 수혜자로 둔 항목은 전부 public 스키마의 표(또는 그 열)에 대한
-- SELECT 여야 한다. 역할 SQL 이 **걷는** 범위(public 의 관계·함수와 그 스키마·그 DB)보다 이 술어가
-- **넓다** — 다른 스키마·카탈로그·다른 DB·기본 권한의 손 부여는 걷히지 않고 여기서 서고, 그 부여를 낼
-- 수 있는 것은 소유자뿐이다(경계 밖). 그 가름은 runbook §20 이 함께 적는다.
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
), acl_items AS (
  -- **열거가 아니라 전수다.** 앞 판은 「public 의 표·뷰에 SELECT 밖의 권한 0」이었고, 그 술어는 시퀀스 ·
  -- 스키마 · DB · 함수 · 다른 스키마의 관계 · 기본 권한을 하나도 보지 못했다(17F-role 리뷰 라운드 1 에서
  -- 그 여섯 자리가 전부 `ok` 로 지나갔다). 지금은 그 역할을 **수혜자로 둔 권한 항목 전수**를 센다.
  SELECT 'relation'::text AS kind, c.oid AS relid, x.grantee, x.privilege_type AS priv
    FROM pg_catalog.pg_class c, LATERAL pg_catalog.aclexplode(c.relacl) x
  UNION ALL
  SELECT 'column', a.attrelid, x.grantee, x.privilege_type
    FROM pg_catalog.pg_attribute a, LATERAL pg_catalog.aclexplode(a.attacl) x
  UNION ALL
  SELECT 'schema', NULL, x.grantee, x.privilege_type
    FROM pg_catalog.pg_namespace s, LATERAL pg_catalog.aclexplode(s.nspacl) x
  UNION ALL
  SELECT 'routine', NULL, x.grantee, x.privilege_type
    FROM pg_catalog.pg_proc p, LATERAL pg_catalog.aclexplode(p.proacl) x
  UNION ALL
  SELECT 'database', NULL, x.grantee, x.privilege_type
    FROM pg_catalog.pg_database d, LATERAL pg_catalog.aclexplode(d.datacl) x
  UNION ALL
  SELECT 'default', NULL, x.grantee, x.privilege_type
    FROM pg_catalog.pg_default_acl da, LATERAL pg_catalog.aclexplode(da.defaclacl) x
), beyond AS (
  -- 허용은 **하나뿐**이다: public 스키마의 **표**(또는 그 열)에 대한 SELECT. 그 밖의 항목이 하나라도
  -- 있으면 어긋남이다 — 다음에 생기는 권한 종류를 열거가 놓치는 길을 닫는다.
  SELECT i.kind, i.priv
    FROM acl_items i, me
   WHERE i.grantee = me.rid
     AND NOT (i.priv = 'SELECT' AND i.kind IN ('relation', 'column')
              AND i.relid IN (SELECT cid FROM granted_tables))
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
  SELECT 'acl-beyond-select',
         pg_catalog.count(*)::text || ' ' ||
         pg_catalog.string_agg(DISTINCT kind || '/' || priv, ',')
    FROM beyond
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
