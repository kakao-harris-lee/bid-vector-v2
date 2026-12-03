-- M17/17B — 운영 DB 의 **서버 인코딩** 한 줄(읽기 전용 · 쓰기 0).
--
-- 후보 질의의 업무구분 코드 칸 가드는 `octet_length(칸) <> length(칸)` 로 비-ASCII 를 가려내고,
-- 그 등식은 **UTF-8 에서만** 그 뜻이다. 단일바이트 인코딩(`SQL_ASCII`·`LATIN1`)이면 두 수가 늘 같아
-- 가드가 한 번도 발화하지 않고, 그러면 그 칸에서 「도메인 통과 ⟹ 질의 통과」가 깨진다(계약 E-13).
--
-- test DB 는 UTF8 이고 `JdbcCandidatePrefilterEqualityTest` 가 그것을 단언한다. 이 질의는 **운영 DB
-- 쪽의 같은 전제**를 운영자 걸음으로 확인하는 자리다(runbook §14.5 ④-b). 식별 정보 0 · 행 하나.
BEGIN READ ONLY;
SET LOCAL statement_timeout = '10s';
SHOW server_encoding;
COMMIT;
