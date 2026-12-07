-- M17/17F-role — **역할의 발자국**: 그 역할을 가리키는 카탈로그 행 전부(계약 갱신 ⑤).
--
-- 수렴을 「역할이 스스로 바꿀 수 있는 것」의 **목록**으로 정하는 판은 세 라운드 연속으로 깨졌다 —
-- 비밀번호 · 역할 설정 · DB 를 지정한 역할 설정 · 자기 기본 권한이 차례로 나왔고, 넷째가 없다는
-- 보장은 열거로 서지 않는다. 그래서 수렴을 **등식**으로 잰다: 역할 SQL 을 친 직후의 이 출력은,
-- 그 사이에 그 역할이 무엇을 했든, 처음 친 직후의 것과 **바이트로 같다**.
--
-- 재는 자리는 test 다(하네스 · `ReadonlyRoleTest`). 통로는 이 파일을 보내지 않는다 — **소유자
-- 접속**으로만 읽힌다(`pg_authid` 는 그 역할에게 닫혀 있고, 비밀번호의 유무가 발자국의 한 칸이다).
--
-- **빈 출력은 통과가 아니다.** 역할이 있는 한 `role|` 줄이 반드시 하나 나오므로, 읽는 쪽은 그 줄의
-- 존재와 psql 의 종료 코드를 함께 보고 나서 두 출력을 견준다.
SELECT line FROM (
  SELECT 1 AS ord,
         'role|' || r.rolname
           || '|super=' || r.rolsuper::text
           || '|inherit=' || r.rolinherit::text
           || '|createrole=' || r.rolcreaterole::text
           || '|createdb=' || r.rolcreatedb::text
           || '|canlogin=' || r.rolcanlogin::text
           || '|replication=' || r.rolreplication::text
           || '|bypassrls=' || r.rolbypassrls::text
           || '|connlimit=' || r.rolconnlimit::text
           || '|haspassword=' || (r.rolpassword IS NOT NULL)::text
           || '|validuntil=' || COALESCE(r.rolvaliduntil::text, '-') AS line
    FROM pg_catalog.pg_authid r
   WHERE r.rolname = 'bidvector_readonly'
  UNION ALL
  -- 범위를 가리지 않는다 — DB 를 지정한 설정도 같은 표에 선다.
  SELECT 2, 'setting|' || COALESCE(d.datname, '-') || '|' || s.setconfig::text
    FROM pg_catalog.pg_db_role_setting s
    LEFT JOIN pg_catalog.pg_database d ON d.oid = s.setdatabase
   WHERE s.setrole = 'bidvector_readonly'::regrole
  UNION ALL
  SELECT 3, 'member|' || m.roleid::regrole::text || '|' || m.member::regrole::text
             || '|admin=' || m.admin_option::text
    FROM pg_catalog.pg_auth_members m
   WHERE m.member = 'bidvector_readonly'::regrole OR m.roleid = 'bidvector_readonly'::regrole
  UNION ALL
  -- 그 역할에 의존하는 **모든 객체**의 의존 행 — 종류 · 의존 꼴 · 객체. 소유(`o`)와 부여(`a`)가
  -- 여기 함께 들어오고, 기본 권한 행도 소유 꼴로 선다.
  SELECT 4, 'depend|' || s.dbid::text || '|' || s.classid::regclass::text || '|' || s.objid::text
             || '|' || s.objsubid::text || '|' || s.deptype::text
    FROM pg_catalog.pg_shdepend s
   WHERE s.refclassid = 'pg_catalog.pg_authid'::regclass
     AND s.refobjid = 'bidvector_readonly'::regrole
) footprint ORDER BY ord, line;
