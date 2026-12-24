-- chore/census-eval-overlap — **평가 모집단 ∩ 저장된 요건**(계약 D-1). 재는 것 넷:
--
--   ㉠ **평가가 훑는 모집단의 수**(§B) — 열린 후보. 출하 술어(`CandidateSql.OPEN_CANDIDATE_PREDICATE`)의
--      성질 셋을 형제 질의가 옮겨 적은 꼴 그대로 쓴다: 입찰 가능 상태 집합 · 마감 반개구간 ·
--      **수집된** 최고 차수.
--   ㉡ **그 가운데 요건 헤더가 저장된 수와, 그 가운데 요건 행이 하나 이상인 수**(§C). 헤더의 상태도
--      함께 가른다 — 「헤더는 있는데 행이 0」의 두 까닭이 그 상태와 빈 수집이다.
--   ㉢ **저장된 요건 헤더 전체**를 마감까지 남은 시간과 수집한 날로 가른 수(§D·§E). 모집단이 헤더
--      전수이고 후보인지 묻지 않는다.
--   ㉣ **㉠ 의 모집단을 같은 구간으로** 가른 수(§D) — ㉡ 을 그 바탕에 대어 읽으려는 것이다.
--
-- 구간 식은 **한 자리**에만 있다: 두 모집단을 `pop` 표지로 묶어(`timed`) 같은 `CASE` 를 지난다.
-- 사본을 두면 한쪽만 고친 날 두 수가 서로 다른 자를 쓴다.
--
-- 쓰기 0. 조달청 호출 0. **식별 정보 0** — 공고번호 · 공고명 · 기관명 · 상호 · 계정은 한 칸도 결과에
-- 나오지 않는다. 내보내는 것은 수와 기준 시각, 그리고 닫힌 어휘(헤더 상태 · 구간 이름)뿐이다.
--
-- ── 근사라고 아는 자리 ────────────────────────────────────────────────────────
--
--   * **시계가 둘이다.** 출하는 **주입된 시계**를 쓰고 이 질의는 DB 의 `now()` 를 쓴다(읽기 통로가
--     인자를 받지 않는다). 그 둘은 몇 초 다르다 — 마감이 기준 시각과 **정확히 같은** 행이 그 사이에
--     사는 축이고, 형제 질의 `requirement-candidate-census.sql` 와 같은 처분으로 이 질의는 그 축을
--     재지 않는다(그 자리는 실 DB test 가 주입 시계로 잰다).
--   * **상태 글자를 리터럴로 옮겼다.** 출하는 상태 집합을 도메인 술어(`isBiddable`)에서 기계 산출해
--     바인드한다 — 형제 질의 `effective-round-cancel-census.sql` · `candidate-scope-census.sql` 와
--     같은 자리 · 같은 꼴이고, 그 집합이 갈리는 날을 이 질의의 parity test 가 집합 등식으로 잡는다.
--   * **차수 비교가 문자열 비교다.** 근거는 형제 질의와 같다 — `V1__schema.sql` 의
--     `CHECK (notice_round ~ '^[0-9]{3}$')` 와 패딩하지 않는 `sharedkernel.NoticeRound` 다(고정 폭이면
--     사전순이 수치순이다).
--   * **평가의 계정별 후보 수는 재지 않는다**(계약 D-4). 전략 사전 거르기 커널을 SQL 로 옮기지
--     않으므로 ㉡ 은 「훑는 모집단」과의 겹침이고 **계정별 후보와의 겹침이 아니다**.
--   * **요건 헤더에는 공고 FK 가 없다**(V13 머리말 — 이 저장소는 위성 표에서 공고 FK 를 쓰지 않는다).
--     그래서 헤더가 있고 공고 행이 없는 세계가 가능하고 그 행의 마감은 이 질의가 모른다 — §D 의
--     `6_공고행없음` 칸이 그 자리다.
--   * **요건 행 수는 수집 결과이지 판정이 아니다.** 행이 하나 이상이어도 그 판정이 요건 부재
--     기준선과 **같거나 불확실**할 수 있다 — 행이 전부 판독 불가면 판정은 불확실이고(판정 커널의
--     수집 갈래), 기준선과 같은지는 이 질의의 범위 밖이다(계약 「알려진 제한」).
--
-- 출력은 `|` 로 가른 줄이고 첫 칸이 절 표지다. 산출물 문서의 수는 이 출력 그대로이고 손으로 옮겨
-- 적지 않는다.
BEGIN READ ONLY;

SET LOCAL statement_timeout = '180s';
SET LOCAL idle_in_transaction_session_timeout = '60s';

WITH
-- 이 트랜잭션의 기준 시각 하나(READ ONLY 라 `now()` 는 트랜잭션 시작 시각으로 고정이다).
asof AS (SELECT now() AS at),

-- 출하 술어의 성질 둘 — 입찰 가능 상태 집합과 마감 반개구간.
cand AS MATERIALIZED (
  SELECT n.notice_number, n.notice_round, n.deadline_at
    FROM notice n
   WHERE n.status IN ('Open', 'Renoticed')
     AND n.deadline_at > (SELECT at FROM asof)
),

-- 셋째 성질 — 유효 차수. 모집단이 `notice` **전체**이고 상태·마감 조건이 없다(조건을 걸면 가장 높은
-- 차수가 취소·종료일 때 낮은 차수가 되살아난다).
top_all AS MATERIALIZED (
  SELECT notice_number, max(notice_round) AS top_round FROM notice GROUP BY notice_number
),
scanned AS MATERIALIZED (
  SELECT c.notice_number, c.notice_round, c.deadline_at
    FROM cand c
    JOIN top_all ta ON ta.notice_number = c.notice_number
   WHERE c.notice_round = ta.top_round
),

-- 저장된 요건 헤더 **전수**(㉢ 의 모집단). 공고 행은 없을 수 있으므로 바깥 조인이다.
hdr AS MATERIALIZED (
  SELECT r.notice_number, r.notice_round, r.status, r.created_at,
         n.deadline_at,
         (n.notice_number IS NOT NULL) AS notice_present
    FROM notice_requirement r
    LEFT JOIN notice n
      ON n.notice_number = r.notice_number AND n.notice_round = r.notice_round
),
hdr_rows AS MATERIALIZED (
  SELECT w.notice_number, w.notice_round, count(*) AS row_count
    FROM notice_requirement_row w
   GROUP BY w.notice_number, w.notice_round
),

-- 겹침 — 모집단의 행마다 헤더 유무 · 헤더 상태 · 요건 행 수를 붙인다.
overlap AS MATERIALIZED (
  SELECT h.status AS header_status,
         (h.notice_number IS NOT NULL) AS header_present,
         coalesce(x.row_count, 0) AS row_count
    FROM scanned s
    LEFT JOIN hdr h ON h.notice_number = s.notice_number AND h.notice_round = s.notice_round
    LEFT JOIN hdr_rows x ON x.notice_number = s.notice_number AND x.notice_round = s.notice_round
),

-- 두 모집단을 한 자리로 — 아래 구간 식이 **하나**다.
timed AS MATERIALIZED (
  SELECT 'hdr' AS pop, h.deadline_at, h.notice_present FROM hdr h
  UNION ALL
  SELECT 'scan' AS pop, s.deadline_at, true FROM scanned s
),
bucketed AS MATERIALIZED (
  SELECT pop,
         CASE WHEN NOT notice_present THEN '6_공고행없음'
              WHEN deadline_at IS NULL THEN '5_마감미정'
              WHEN deadline_at <= (SELECT at FROM asof) THEN '0_이미마감'
              WHEN deadline_at < (SELECT at FROM asof) + interval '24 hours' THEN '1_24시간안'
              WHEN deadline_at < (SELECT at FROM asof) + interval '3 days' THEN '2_1~3일'
              WHEN deadline_at < (SELECT at FROM asof) + interval '7 days' THEN '3_3~7일'
              ELSE '4_그뒤' END AS bucket
    FROM timed
)

-- ── A. 기준 시각과 전수 ───────────────────────────────────────────────────────
SELECT 'A.asof' AS k,
       to_char((SELECT at FROM asof) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI:SS') AS v,
       '질의 실행 시각(KST) — 구간의 기준이다' AS w
UNION ALL SELECT 'A.notice_rows', count(*)::text, '공고×차수 행 전수' FROM notice

-- ── B. 두 모집단의 크기 ───────────────────────────────────────────────────────
UNION ALL SELECT 'B.scanned', count(*)::text,
                 '평가가 훑는 모집단 — 출하 술어의 성질 셋(상태 · 반개구간 마감 · 수집된 최고 차수)'
            FROM scanned
UNION ALL SELECT 'B.header_rows', count(*)::text,
                 '저장된 요건 헤더 전수 — 후보인지 묻지 않는다(§D 의 `hdr` 모집단)'
            FROM hdr

-- ── C. 겹침 — ㉡ ──────────────────────────────────────────────────────────────
UNION ALL SELECT 'C.scanned_with_header', count(*)::text,
                 '모집단 가운데 요건 헤더가 저장된 행(수집 · 실패 둘 다)'
            FROM overlap WHERE header_present
UNION ALL SELECT 'C.scanned_with_rows', count(*)::text,
                 '그 가운데 요건 행이 **하나 이상**인 행(행이 있어도 판정이 기준선과 같거나 불확실할 수 있다)'
            FROM overlap WHERE header_present AND row_count > 0
UNION ALL SELECT 'C.scanned_without_header', count(*)::text,
                 '모집단 가운데 헤더가 없는 행 — 요건 수집이 아직 닿지 않았다'
            FROM overlap WHERE NOT header_present
UNION ALL SELECT 'C.scanned_header_status.' || header_status, count(*)::text,
                 '모집단 가운데 헤더의 상태별 수(닫힌 어휘)'
            FROM overlap WHERE header_present GROUP BY header_status

-- ── D. 마감까지 남은 시간 구간 — ㉢ · ㉣ 이 **같은 식**을 지난다 ──────────────
UNION ALL SELECT 'D.bucket.' || pop || '.' || bucket, count(*)::text,
                 '`hdr` 은 저장된 헤더 전수, `scan` 은 평가 모집단 — 같은 구간 식이다'
            FROM bucketed GROUP BY pop, bucket

-- ── E. 요건 헤더를 적은 날 — ㉢ ───────────────────────────────────────────────
UNION ALL SELECT 'E.header_day.' || to_char(created_at AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD'),
                 count(*)::text,
                 '요건 헤더가 적힌 날(KST)별 수 — 합은 B.header_rows 와 같다'
            FROM hdr GROUP BY 1
ORDER BY 1;

COMMIT;
