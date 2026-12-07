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
-- 출력은 **한 줄 요약이 먼저**다.
--   · 맞으면  `posture|ok|<읽히지 않는 표 수>|<세션 주체>`  한 줄뿐이다.
--   · 어긋나면 `posture|bad|<어긋난 항목 수>` 뒤에 항목마다 `bad|<항목>|<자세한 값>` 이 붙는다.
-- 요약 줄이 **끝까지 돈 실행에서만** 나오므로, 잘린 출력은 통과로 읽히지 않는다.
WITH me AS (
  SELECT r.oid AS rid, r.rolsuper, r.rolcreatedb, r.rolcreaterole, r.rolreplication,
         r.rolbypassrls, r.rolvaliduntil
    FROM pg_catalog.pg_roles r
   WHERE r.rolname = session_user
), rels AS (
  SELECT c.oid AS cid
    FROM pg_catalog.pg_class c
    JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
   WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p', 'v', 'm')
), unreadable AS (
  -- 표 단위 SELECT 와 **열 단위 SELECT** 를 함께 본다 — 열 단위로 부여된 표는 표 단위 술어에서
  -- 거짓이라, 그 술어만 쓰면 보류 열을 가진 표가 늘 「읽히지 않는다」로 세어진다.
  SELECT pg_catalog.count(*) AS n FROM rels
   WHERE NOT pg_catalog.has_any_column_privilege(cid, 'SELECT')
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
  -- 표 단위와 **열 단위**를 둘 다 본다. 열 하나에 준 UPDATE 는 표 단위 술어에서 보이지 않는다.
  SELECT 'write-privileges', pg_catalog.count(*)::text
    FROM rels
   WHERE pg_catalog.has_table_privilege(cid, 'INSERT,UPDATE,DELETE,TRUNCATE,REFERENCES,TRIGGER')
      OR pg_catalog.has_any_column_privilege(cid, 'INSERT,UPDATE,REFERENCES')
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
