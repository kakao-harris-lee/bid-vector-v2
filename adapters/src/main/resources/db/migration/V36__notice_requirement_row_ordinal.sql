-- M19/19A D-4 · D-5 — 요건 행의 키를 **저장이 매긴 자리 번호**로 바꾸고, 주력분야 한 칸을 더한다.
--
-- 번호는 D-6A1-12 의 정의를 따른다(「PR 시점 main 최대 번호보다 크고, 병행 레인이 선점 통보한 번호를
-- 피한다」) — 착수 시점 main(`8e06120e6`)의 최대는 V35 이고 선점 통보는 없다. PR 직전에 그 정의대로
-- 재확인한다.
--
-- =============================================================================
-- 왜 이 마이그레이션이 필요한가
--
-- V13 의 행 키는 (공고번호, 차수, `serial_no`) 다 — **제한순번 하나가 행의 이름**이다. 2026-12-18 의
-- 실 응답이 그 전제를 두 곳에서 깼다. ⓐ 한 항목이 면허제한명과 허용업종목록을 **함께** 싣는다 — 그
-- 둘은 출처가 다른 요건 행 둘이고 순번이 같다. ⓑ 서로 다른 제한그룹에 **같은 순번**이 온다. 두 꼴 다
-- 한 이름에 행이 둘이라 앞 판은 그 공고를 「수집 실패」로 적었고, 적힌 실패 헤더 때문에 그 공고는
-- 다음 run 의 후보에서도 빠졌다.
--
-- **그룹과 출처를 키에 넣지 않는다**: `Unparsable` 행은 그 둘이 NULL 이고(V13 의 CHECK 둘) NULL 은 키
-- 열이 될 수 없다. 그래서 키 열은 **저장이 매기는 자리 번호**다 — 그 공고의 요건 목록에서의 자리
-- (1 부터)이고 도메인 타입에는 없다. 읽기가 `ORDER BY row_ordinal` 이라 **저장한 차례가 그대로
-- 돌아온다**. `serial_no` 는 열로 남는다(그 행이 가리키는 상류 순번은 여전히 사실이다).
--
-- `main_fields` 는 주력분야(`indstrytyMfrcFldList`, P-19 · 운영자 답 2026-12-18)다 — 받은 글자 한 칸을
-- 그대로 적고 판정은 읽지 않는다. `kind` 와 짝짓는 CHECK 를 두지 않는 이유는 **두 종류가 다 갖기**
-- 때문이다: 읽지 못한 행도 그 원문 항목에 있던 값을 싣는다(이름 파싱의 성패와 무관한 칸이다).
--
-- ── 옛 행의 처분 ──────────────────────────────────────────────────────────────
--
-- 이 표에 **운영 행은 없다**(요건 수집이 돈 적이 없다). 그래도 개발 DB 와 test 고정물을 위해 채운다 —
-- `row_number() OVER (PARTITION BY 공고번호, 차수 ORDER BY serial_no)` 다. 앞 판의 키가 (공고번호,
-- 차수, 순번)이었으므로 그 정렬은 공고마다 **유일**하고, 채움 뒤 자리 번호는 공고마다 1 부터 빈틈이
-- 없다. `UPDATE` 는 이 한 문장뿐이고 이 표에는 트리거가 없다(V13 이 만들지 않았다).
--
-- **차례도 바뀌지 않는다.** 앞 판의 읽기가 이미 `ORDER BY serial_no` 였으므로(`RequirementSql` 의 그
-- 질의) 이 채움은 **이미 든 행이 돌아오던 차례를 그대로 자리 번호로 굳힌다** — 옛 행의 반환 차례에
-- 거동 변화가 0 이다. 새로 적히는 행부터 차례가 「저장이 준 순서」로 바뀐다.
--
-- ── CHECK — 선례의 문자 클래스 그대로 ─────────────────────────────────────────
--
-- `main_fields` 의 공백류 문자 클래스는 V14·V17·V34 의 **그 클래스**다. `<> ''` 가 아닌 이유는 그
-- 파일들의 주석이 적는다: DB CHECK 과 Kotlin 쪽 공백 판정(`String.trim()`)이 **같은 입력 집합**에 같은
-- 답을 내야 하고, `<> ''` 는 그 부분집합만 막아(U+00A0·U+3000 등을 통과시켜) 「저장은 non-null 인데
-- 복원은 부재」인 비대칭을 만든다. `row_ordinal` 의 CHECK 는 하한 하나다.
--
-- ── 잠금과 스캔의 실제 비용 ───────────────────────────────────────────────────
--
-- `ALTER TABLE` 의 `ACCESS EXCLUSIVE` 는 그 표에 열린 트랜잭션 뒤에 줄을 서고 **그 뒤의 평범한 읽기까지
-- 같은 큐에 선다**. 기본 `lock_timeout` 은 0 이고 Flyway 는 걸지 않으므로 그 대기는 무한하다 —
-- 마이그레이션이 기동의 부수효과이니 곧 기동 정지다. 아래 상한은 **잠금을 얻기까지의 대기**에만 걸리고
-- 얻은 뒤 쥐는 시간(NOT NULL 검증 스캔 · 새 기본 키의 인덱스 빌드)에는 걸리지 않는다 — 그 비용은 행
-- 수에 비례하고 이 표의 운영 행 수는 0 이다. `SET LOCAL` 이라 이 트랜잭션에만 걸린다.
--
-- ── 되돌림 ───────────────────────────────────────────────────────────────────
--
-- **스키마를 넘는다**(rollback.md 가 세는 질의와 순서를 든다). 앞 판의 코드는 `row_ordinal` 없이
-- INSERT 하므로 새 스키마에서 요건을 **적지 못한다**(NOT NULL). 스키마까지 되돌리려면 넓힌 키로만
-- 담기는 공고(한 (공고번호, 차수)에 같은 `serial_no` 가 둘 이상인 공고)의 요건을 먼저 지운다 — 헤더를
-- 지우면 `ON DELETE CASCADE`(V13)가 자식 행을 함께 지우고 그 공고는 다시 후보가 된다. 되돌리는 쪽은
-- **새 V 파일**이 기본 키를 (공고번호, 차수, `serial_no`)로 되돌리고 두 열을 떨군다(파일 삭제로
-- 되돌리지 않는다 — 6F-4·6A-3 규율).
-- =============================================================================

SET LOCAL lock_timeout = '5s';

ALTER TABLE notice_requirement_row
    ADD COLUMN row_ordinal INTEGER,
    ADD COLUMN main_fields TEXT
        CHECK (main_fields IS NULL
            OR main_fields ~ '[^\u0009-\u000D\u001C-\u001F\u0020\u00A0\u1680\u2000-\u200A\u2028\u2029\u202F\u205F\u3000]');

UPDATE notice_requirement_row AS target
SET row_ordinal = numbered.ordinal
FROM (
    SELECT
        notice_number,
        notice_round,
        serial_no,
        row_number() OVER (
            PARTITION BY notice_number, notice_round
            ORDER BY serial_no
        ) AS ordinal
    FROM notice_requirement_row
) AS numbered
WHERE target.notice_number = numbered.notice_number
  AND target.notice_round = numbered.notice_round
  AND target.serial_no = numbered.serial_no;

ALTER TABLE notice_requirement_row
    ALTER COLUMN row_ordinal SET NOT NULL,
    ADD CHECK (row_ordinal >= 1);

-- 이름을 추측하지 않고 **PostgreSQL 이 지은 이름**을 그대로 쓴다(V13 의 기본 키는 무명이었다).
-- `IF EXISTS` 를 붙이지 않는 사유는 V24·V35 와 같다 — 추측이 틀렸다면 그 자리에서 실패해야 한다.
ALTER TABLE notice_requirement_row DROP CONSTRAINT notice_requirement_row_pkey;

ALTER TABLE notice_requirement_row
    ADD PRIMARY KEY (notice_number, notice_round, row_ordinal);

-- GRANT 는 V13 의 **표 단위**(행: SELECT·INSERT·DELETE)라 새 열이 그대로 덮인다 — 열 단위 GRANT 가
-- 아니므로 더할 문장이 없다.
