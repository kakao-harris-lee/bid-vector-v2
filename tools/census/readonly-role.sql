-- M17/17F-role — 조사 질의가 운영 DB 에 닿는 **유일한 주체**를 세우는 파일(계약 D-2 ~ D-7).
--
-- 치는 사람은 운영자이고 치는 길은 `tools/census/apply-readonly-role.sh` 하나다. **마이그레이션이
-- 아니다**: 역할은 클러스터 객체이고, 마이그레이션이면 이 걸음이 스키마를 넘어 앞 release 로의
-- 되돌림 창을 닫는다(runbook 「DB 를 넘는 경우」). 표 권한을 **표 전수에 대한 수렴**으로 주므로
-- 마이그레이션마다 부여 줄을 요구하지도 않는다.
--
-- **수렴형이다.** 몇 번을 쳐도 같은 상태에 닿고, 역할이 스스로 바꿔 둘 수 있는 둘(자기 비밀번호 ·
-- 자기 역할 설정 — 이 판의 PostgreSQL 에서 막는 길이 없다)을 지운다. 한 트랜잭션이라 중간에 서면
-- 아무것도 남지 않는다.
--
-- **비밀번호를 두지 않는다**(D-3). 접속은 컨테이너 안의 소켓으로만 서고 그 길은 비밀번호를 묻지
-- 않는다. 망 경로는 비밀번호 없음과 **과거 시각의 유효 기한**으로 닫는다 — 역할이 스스로 비밀번호를
-- 달아도 `VALID UNTIL` 이 과거면 망 접속이 거절된다(17F-role 실측: 기한을 `infinity` 로 푼 대조군은
-- 같은 비밀번호로 들어갔다).
--
-- **내장 `pg_read_all_data` 를 쓰지 않는다**(D-4). 그 멤버십을 준 역할이 `pg_authid`·`pg_shadow` 를
-- 읽었다 — 소유자를 포함한 모든 역할의 비밀번호 검증자가 나온다. 명시 `GRANT SELECT` 로 바꾸자 둘 다
-- 권한 거절이었다.
--
-- **뒤에 생기는 표에 자동 부여(기본 권한)를 쓰지 않는다**(D-5). 자격 재료를 든 새 표가 조용히 읽히는
-- 쪽보다 조사 질의가 권한 거절로 크게 서는 쪽을 고른다 — 반입이 새 표를 들이면 이 파일을 **다시
-- 친다**. 통로가 읽히지 않는 표의 수와 그 처방을 접속할 때마다 말한다.
BEGIN;

-- ① 역할 — 있으면 만들지 않는다(수렴). 속성은 아래 `ALTER` 가 매번 **전부** 못박으므로, 손으로
--    늘어난 속성·멤버십·설정이 다시 치기 한 번에 사라진다.
DO $role$
BEGIN
  IF NOT EXISTS (SELECT FROM pg_catalog.pg_roles WHERE rolname = 'bidvector_readonly') THEN
    CREATE ROLE bidvector_readonly;
  END IF;
END
$role$;

ALTER ROLE bidvector_readonly WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS
  NOINHERIT CONNECTION LIMIT 2 PASSWORD NULL VALID UNTIL '2000-01-01';

-- 역할이 스스로 남긴 설정을 **범위와 무관하게** 지운다(D-7). 뒤 세션의 이름 해석·출력 형식을 조용히
-- 바꾸는 길이고, 막는 길이 없어 **무력화와 탐지**로 간다 — 지우는 것이 무력화, 통로의 자세 점검이 탐지다.
--
-- `RESET ALL` 하나로는 **DB 를 가리지 않는 설정만** 지워진다. 역할 자신이
-- `ALTER ROLE … IN DATABASE <db> SET …` 를 걸 수 있고(이 클러스터의 어느 DB 에든), 그러면 다시 쳐도
-- 자세가 어긋난 채 통로가 영구히 선다(17F-role verifier r1 H-1 재현). 그래서 지금 걸려 있는 범위를
-- **전부 돌아** 지운다 — 이름을 열거하지 않는다.
DO $settings$
DECLARE s record;
BEGIN
  ALTER ROLE bidvector_readonly RESET ALL;
  FOR s IN SELECT d.datname
             FROM pg_catalog.pg_db_role_setting r
             JOIN pg_catalog.pg_database d ON d.oid = r.setdatabase
            WHERE r.setrole = 'bidvector_readonly'::regrole AND r.setdatabase <> 0 LOOP
    EXECUTE format('ALTER ROLE bidvector_readonly IN DATABASE %I RESET ALL', s.datname);
  END LOOP;
END
$settings$;

-- ② 멤버십 0 — 이름을 열거하지 않고 **지금 가진 것을 전부** 걷는다(열거는 다음에 생기는 것을 놓친다).
DO $members$
DECLARE g record;
BEGIN
  FOR g IN SELECT r.rolname
             FROM pg_catalog.pg_auth_members m
             JOIN pg_catalog.pg_roles r ON r.oid = m.roleid
            WHERE m.member = 'bidvector_readonly'::regrole LOOP
    EXECUTE format('REVOKE %I FROM bidvector_readonly', g.rolname);
  END LOOP;
END
$members$;

-- ③ 읽기 범위 — public 의 **표**에서 자격 재료 열을 뺀 것(D-4). **뷰는 들어오지 않는다**(아래).
--
--    보류하는 셋은 「그 값을 읽으면 다른 주체로 행세할 수 있다」는 축이다: 계정의 비밀 문구 해시와
--    세션 표의 digest 둘(세션 식별자 · CSRF). 등재 문면의 「쓰기 권한이 없는 역할」보다 **더 좁다** —
--    자격 재료를 읽으면 그 주체로 앱을 지나 쓸 수 있어 「쓰지 못한다」가 서지 않기 때문이다.
--
--    열이 **없으면 선다**. 보류 목록이 스키마와 어긋난 채 부여가 돌면, 이름이 바뀐 그 열이 조용히
--    전부 읽기로 넘어간다 — 그 날 이 파일이 깨져야 분류를 다시 한다.
--
--    **부여 대상은 표(`r`·`p`)뿐이고 뷰는 들어오지 않는다.** 뷰는 **뷰 소유자의 권한으로** 돌아,
--    통짜 `GRANT SELECT` 를 주면 열 단위로 보류한 바로 그 재료가 그 뷰를 지나 읽힌다. 지금 스키마에
--    뷰는 0 건이고 이것은 잠재 결함을 미리 닫는 쪽이다 — 뷰를 읽게 하는 일은 그 뷰의 열 분류와 함께
--    오는 후속이다(`OPEN-17FROLE-VIEW-READ-SCOPE`).
DO $grants$
DECLARE
  withheld CONSTANT text[][] := ARRAY[
    ['account', 'passphrase_hash'],
    ['browser_session', 'session_digest'],
    ['browser_session', 'csrf_digest']];
  t record; i int; cols text;
BEGIN
  FOR i IN 1 .. array_length(withheld, 1) LOOP
    IF NOT EXISTS (SELECT FROM pg_catalog.pg_attribute a
                    WHERE a.attrelid = to_regclass('public.' || quote_ident(withheld[i][1]))
                      AND a.attname = withheld[i][2] AND NOT a.attisdropped) THEN
      RAISE EXCEPTION '보류 열 %.% 가 없다 — 부여하기 전에 분류를 다시 한다', withheld[i][1], withheld[i][2];
    END IF;
  END LOOP;

  FOR t IN SELECT c.oid, c.relname
             FROM pg_catalog.pg_class c
             JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
            WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p') LOOP
    -- 먼저 걷고 다시 준다 — 손으로 늘어난 쓰기 권한이 다시 치기 한 번에 사라지는 자리다.
    EXECUTE format('REVOKE ALL PRIVILEGES ON TABLE public.%I FROM bidvector_readonly', t.relname);

    SELECT string_agg(quote_ident(a.attname), ', ' ORDER BY a.attnum) INTO cols
      FROM pg_catalog.pg_attribute a
     WHERE a.attrelid = t.oid AND a.attnum > 0 AND NOT a.attisdropped
       AND NOT EXISTS (SELECT FROM generate_subscripts(withheld, 1) s
                        WHERE withheld[s][1] = t.relname AND withheld[s][2] = a.attname);

    IF EXISTS (SELECT FROM generate_subscripts(withheld, 1) s WHERE withheld[s][1] = t.relname) THEN
      -- 열이 **전부** 보류면 `cols` 가 NULL 이고 `GRANT SELECT ()` 는 구문 오류다. fail-closed 이긴
      -- 하나 문면이 원인을 말하지 않으므로, 위 「보류 열이 없으면 선다」와 같은 꼴로 여기서 선다.
      IF cols IS NULL THEN
        RAISE EXCEPTION '표 % 의 열이 전부 보류다 — 그 표는 분류를 다시 해야 한다(읽히는 열이 0 이다)', t.relname;
      END IF;
      EXECUTE format('GRANT SELECT (%s) ON TABLE public.%I TO bidvector_readonly', cols, t.relname);
    ELSE
      EXECUTE format('GRANT SELECT ON TABLE public.%I TO bidvector_readonly', t.relname);
    END IF;
  END LOOP;
END
$grants$;

-- ④ **그 역할 앞으로 난 그 밖의 부여를 걷는다**(계약 갱신 ③ D-8). 앞 판은 표만 걷어, 손으로 들어온
--    시퀀스 `USAGE`(→ `nextval` 이 선다) · 스키마 `CREATE` · DB `CREATE` · 함수 `EXECUTE` 가 **다시
--    치기로도 지워지지 않았다**(17F-role verifier r1 M-1 재현).
--
--    걷는 범위는 **public 의 관계·함수와 그 스키마·그 DB** 다. 그 밖(다른 스키마의 관계 · 카탈로그 ·
--    다른 DB · 그 역할을 겨냥한 기본 권한)은 **걷지 않고 자세 점검이 세운다** — 그런 부여를 낼 수 있는
--    것은 소유자뿐이라 경계 밖이고, 걷으려면 이 파일이 클러스터 전체를 손대야 한다. 그 가름은
--    `tools/census/readonly-role-posture.sql` 의 `acl-beyond-select` 항목과 runbook §20 이 함께 적는다.
--
--    **ACL 이 비어 있는 객체는 건드리지 않는다** — 통짜 `REVOKE … ON ALL …` 은 그 객체의 ACL 을 기본값
--    으로 **펼쳐 적어** 카탈로그를 바꾼다(효력은 같지만 바뀐 줄이 남는다). 그 역할이 수혜자로 든 것만 돈다.
DO $elsewhere$
DECLARE o record;
BEGIN
  FOR o IN SELECT c.relname, c.relkind
             FROM pg_catalog.pg_class c
             JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
            WHERE n.nspname = 'public' AND c.relkind NOT IN ('r', 'p')
              -- **관계 ACL 과 열 ACL 을 둘 다 본다** — 뷰에 열 단위로만 준 SELECT 는 `relacl` 이
              -- 비어 있어 앞 판의 고리가 그 관계를 고르지 않았고, 자세는 서는데 다시 치기가 걷지
              -- 못했다(17F-role verifier r2 L-1).
              AND (EXISTS (SELECT FROM pg_catalog.aclexplode(c.relacl) x
                            WHERE x.grantee = 'bidvector_readonly'::regrole)
                   OR EXISTS (SELECT FROM pg_catalog.pg_attribute a,
                                   LATERAL pg_catalog.aclexplode(a.attacl) x
                               WHERE a.attrelid = c.oid AND a.attnum > 0 AND NOT a.attisdropped
                                 AND x.grantee = 'bidvector_readonly'::regrole)) LOOP
    IF o.relkind = 'S' THEN
      EXECUTE format('REVOKE ALL PRIVILEGES ON SEQUENCE public.%I FROM bidvector_readonly', o.relname);
    ELSE
      EXECUTE format('REVOKE ALL PRIVILEGES ON TABLE public.%I FROM bidvector_readonly', o.relname);
    END IF;
  END LOOP;

  FOR o IN SELECT p.oid::regprocedure AS sig, p.prokind
             FROM pg_catalog.pg_proc p
             JOIN pg_catalog.pg_namespace n ON n.oid = p.pronamespace
            WHERE n.nspname = 'public'
              AND EXISTS (SELECT FROM pg_catalog.aclexplode(p.proacl) x
                           WHERE x.grantee = 'bidvector_readonly'::regrole) LOOP
    IF o.prokind = 'p' THEN
      EXECUTE format('REVOKE ALL PRIVILEGES ON PROCEDURE %s FROM bidvector_readonly', o.sig);
    ELSE
      EXECUTE format('REVOKE ALL PRIVILEGES ON FUNCTION %s FROM bidvector_readonly', o.sig);
    END IF;
  END LOOP;

  IF EXISTS (SELECT FROM pg_catalog.pg_namespace n, LATERAL pg_catalog.aclexplode(n.nspacl) x
              WHERE n.nspname = 'public' AND x.grantee = 'bidvector_readonly'::regrole) THEN
    REVOKE ALL PRIVILEGES ON SCHEMA public FROM bidvector_readonly;
  END IF;

  IF EXISTS (SELECT FROM pg_catalog.pg_database d, LATERAL pg_catalog.aclexplode(d.datacl) x
              WHERE d.datname = current_database() AND x.grantee = 'bidvector_readonly'::regrole) THEN
    EXECUTE format('REVOKE ALL PRIVILEGES ON DATABASE %I FROM bidvector_readonly', current_database());
  END IF;
END
$elsewhere$;

-- ⑤ large object 생성 셋의 PUBLIC 실행권을 걷는다(D-6). 표 권한이 **0 인** 역할이 그 함수로 세션
--    뒤에도 남는 쓰기를 했다(17F-role 실측). 걷는 대상이 PUBLIC 이라 앱 역할에도 걸리고, 전제는
--    **출하 코드가 large object 를 쓰지 않는다**이다(착수 때 다시 재서 0 건).
REVOKE EXECUTE ON FUNCTION pg_catalog.lo_create(oid), pg_catalog.lo_creat(integer),
                           pg_catalog.lo_from_bytea(oid, bytea) FROM PUBLIC;

COMMIT;
