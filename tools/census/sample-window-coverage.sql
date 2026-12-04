-- M17/17F — **표본 창과 축 채움률**(17F scope D-6 이 16B 와 나눈 「질의 바닥」).
--
-- 17F 의 칸 표가 아니라 그 **밑에 깔리는 수**다: 표본이 어느 창에서 왔는가, 칸을 나누는 축
-- (업무구분 · 공고유형 · 낙찰방법명)이 얼마나 채워져 있는가. 16B(표본 충족 계기판)가 쓸 수가
-- 여기 있다 — 16B 는 이 파일을 다시 쓰고 `policy-pack-census.sql` 을 베끼지 않는다.
--
-- 쓰기 0. 조달청 호출 0. 계정 표(사용자 · 전략 · 입찰함) 0 — 이 파일이 읽는 표는
-- `notice` · `raw_observation` · `collection_run` 셋뿐이다.
--
-- 출력은 markdown 표 줄이다(`|` 구분). 수를 손으로 옮겨 적지 않기 위해서다 — 산출물 문서의
-- 표는 이 출력 그대로다.
BEGIN READ ONLY;

-- 운영 타이머(공고 수집 07:10 · 13:10, 개찰 수집 00:30, 승격 05:30, 평가 07:35)를 긴 질의가
-- 막지 않게 한다. 넘으면 **답을 내지 않고 죽는다** — 조용히 일부만 세는 것보다 낫다.
SET LOCAL statement_timeout = '180s';
SET LOCAL idle_in_transaction_session_timeout = '60s';

-- ── 창 가르기 ────────────────────────────────────────────────────────────────
-- 「운영 수집 창」의 시작은 **손으로 고른 날짜가 아니라** 공고 목록 수집 회계의 첫 run 이다
-- (`collection_run.started_at`, `source_endpoint = 'NOTICE_LIST'`). 그 전에 들어온 공고 행은
-- 운영 주기가 넣은 것이 아니다(M6/6G 표본 이관분) — 17F scope D-5 가 섞지 말라고 한 그 구분이다.

SELECT '### 창과 표본 크기';
SELECT '';

WITH
-- **스냅숏 상한**(vr r3 R3-3) — 형제 파일과 **같은 커밋된 값**이다. 2026-12-02 00:30 부터 개찰
-- 캠페인의 선행 공고 목록 갈래가 과거 주의 공고를 넣기 시작했고, 공고 행 하나에서 그 갈래와 일일
-- 수집을 가를 칸이 스키마에 없다. 16B 가 이 파일을 다시 쓸 때 **상한을 올리는 것은 결정**이고
-- 그 결정은 `OPEN-17F-NOTICE-RUN-PROVENANCE` 가 든다.
bound AS (
  SELECT timestamptz '2026-12-02 00:00:00+09' AS at
),
oper AS (
  SELECT min(started_at) AS from_at FROM collection_run WHERE source_endpoint = 'NOTICE_LIST'
),
n AS (
  -- 창은 **세 값**이다(cr r1 L-1) — 공고 목록 수집 회계가 없으면 `created_at >= NULL` 이 NULL 이
  -- 되어 전부 조용히 「창 이전」으로 접힌다. 그 경우를 자기 칸으로 낸다.
  SELECT notice.*,
         CASE WHEN (SELECT from_at FROM oper) IS NULL              THEN '(판정 불가)'
              WHEN notice.created_at >= (SELECT at FROM bound)     THEN '상한 뒤(갈래 미구분)'
              WHEN notice.created_at >= (SELECT from_at FROM oper) THEN '운영 수집'
              ELSE '창 이전' END AS win
    FROM notice
)
SELECT line FROM (
  SELECT 0 AS ord, 0 AS sub, '| 항목 | 값 |' AS line
  UNION ALL SELECT 0, 1, '|---|---|'
  UNION ALL SELECT 0, 2, format('| 질의 실행 시각(KST · 이 줄만 실행마다 바뀐다) | %s |', to_char(now() AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI:SS'))
  UNION ALL SELECT 0, 3, format('| 운영 수집 창 시작(KST) | %s |',
                                coalesce(to_char((SELECT from_at FROM oper) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI:SS'), '(공고 목록 수집 회계 없음)'))
  -- **세는 단위는 공고×차수 행**이다(cr r1 H-2) — `notice` 의 PK 가 (공고번호, 차수)이고
  -- 차수가 다른 행은 별개 행이다. 형제 파일의 칸 표도 같은 단위를 쓴다.
  UNION ALL SELECT 0, 40, format('| 공고×차수 행 수(전체 = 아래 세 갈래의 합) | %s |', (SELECT count(*) FROM n))
  UNION ALL SELECT 0, 41, format('| 서로 다른 공고번호 수(**상한 안** — 형제 파일의 칸 표와 같은 모집단) | %s |',
                                 (SELECT count(DISTINCT notice_number) FROM n WHERE win <> '상한 뒤(갈래 미구분)'))
  UNION ALL SELECT 0, 50, format('| 공고×차수 행 수(운영 수집 창) | %s |', (SELECT count(*) FROM n WHERE win = '운영 수집'))
  UNION ALL SELECT 0, 60, format('| 공고×차수 행 수(창 이전 = 6G 표본 이관분) | %s |', (SELECT count(*) FROM n WHERE win = '창 이전'))
  UNION ALL SELECT 0, 61, format('| 공고×차수 행 수(창 판정 불가) | %s |', (SELECT count(*) FROM n WHERE win = '(판정 불가)'))
  UNION ALL SELECT 0, 62, format('| 세는 모집단의 상한(KST · 커밋된 값) | %s |',
                                 to_char((SELECT at FROM bound) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI:SS'))
  UNION ALL SELECT 0, 63, format('| 공고×차수 행 수(**상한 뒤 — 일일 수집과 개찰 캠페인 선행 목록이 섞인다**) | %s |',
                                 (SELECT count(*) FROM n WHERE win = '상한 뒤(갈래 미구분)'))
  UNION ALL SELECT 0, 70, format('| 운영 창 길이(일 · 첫 run~상한) | %s |',
                                round(extract(epoch FROM ((SELECT at FROM bound) - (SELECT from_at FROM oper))) / 86400.0, 2))
  UNION ALL SELECT 0, 80, format('| 운영 창 행 수의 주 환산(창이 한 주보다 짧으면 외삽이다) | %s |',
                                round((SELECT count(*) FROM n WHERE win = '운영 수집')
                                      / nullif(extract(epoch FROM ((SELECT at FROM bound) - (SELECT from_at FROM oper))) / 604800.0, 0), 1))
  ORDER BY ord, sub
) t;

SELECT '';
SELECT '### 창 × 업무구분';
SELECT '';

-- **상한이 묶는 것은 행 수뿐이다 — 행의 「소속」은 묶이지 않는다**(vr r5 L-2). 이 표가 줄을 가르는
-- 축(`service_division` · 업종 코드 · 용역구분 · `main_construction_type`)은 `notice` 의 **제자리
-- 갱신** 칸이고 갱신 시각이 불변 칸으로 적히지 않는다. 그래서 창별 행 **총수**는 다시 돌려도 같지만
-- 그 행이 **어느 업무구분 줄에 드는가**와 세 채움 칸은 움직일 수 있다 — 산출물 문서의 이 표에도 같은
-- 말이 선언으로 붙어 있다.
WITH
-- **스냅숏 상한**(vr r3 R3-3) — 형제 파일과 **같은 커밋된 값**이다. 2026-12-02 00:30 부터 개찰
-- 캠페인의 선행 공고 목록 갈래가 과거 주의 공고를 넣기 시작했고, 공고 행 하나에서 그 갈래와 일일
-- 수집을 가를 칸이 스키마에 없다. 16B 가 이 파일을 다시 쓸 때 **상한을 올리는 것은 결정**이고
-- 그 결정은 `OPEN-17F-NOTICE-RUN-PROVENANCE` 가 든다.
bound AS (
  SELECT timestamptz '2026-12-02 00:00:00+09' AS at
),
oper AS (
  SELECT min(started_at) AS from_at FROM collection_run WHERE source_endpoint = 'NOTICE_LIST'
),
n AS (
  SELECT notice.*,
         CASE WHEN (SELECT from_at FROM oper) IS NULL              THEN '(판정 불가)'
              WHEN notice.created_at >= (SELECT at FROM bound)     THEN '상한 뒤(갈래 미구분)'
              WHEN notice.created_at >= (SELECT from_at FROM oper) THEN '운영 수집'
              ELSE '창 이전' END AS win
    FROM notice
),
g AS (
  SELECT win,
         business_division AS div,
         count(*) AS cnt,
         count(*) FILTER (WHERE business_category_code IS NOT NULL) AS cat,
         count(*) FILTER (WHERE service_division IS NOT NULL) AS svc,
         count(*) FILTER (WHERE main_construction_type IS NOT NULL) AS cns
    FROM n WHERE win <> '상한 뒤(갈래 미구분)' GROUP BY 1, 2
)
SELECT line FROM (
  SELECT 0 AS ord, '' AS k1, '' AS k2, '| 창 | 업무구분 | 공고×차수 행 수 | 업종 코드 있음 | 용역구분 있음 | 주공종 있음 |' AS line
  UNION ALL SELECT 1, '', '', '|---|---|---:|---:|---:|---:|'
  UNION ALL
  SELECT 2, win, div,
         format('| %s | %s | %s | %s (%s%%) | %s (%s%%) | %s (%s%%) |',
                win, div, cnt,
                cat, round(100.0 * cat / cnt, 1),
                svc, round(100.0 * svc / cnt, 1),
                cns, round(100.0 * cns / cnt, 1))
    FROM g
  ORDER BY ord, k1, k2
) t;

SELECT '';
SELECT '### 칸을 나누는 축의 원문 채움률 (공고 목록 원문, 공고마다 가장 늦은 걷기)';
SELECT '';

-- 「가장 늦은 걷기」의 규칙은 출하 어댑터(`JdbcAwardMethodSource` 의 `LatestWalk.winsOver`)와
-- 같다: 늦은 `observed_at` 이 이기고, 같으면 **먼저 적재된** 행, 그래도 같으면 작은 관측 키다.
-- 어댑터는 번호·차수를 도메인 규칙으로 접은 뒤 맞대고 이 질의는 원문 그대로 맞댄다 —
-- 그 차이가 이 스냅숏에서 0 인지는 `policy-pack-census.sql` 의 항등식 줄이 잰다.
WITH bound AS (
  SELECT timestamptz '2026-12-02 00:00:00+09' AS at
),
lw AS MATERIALIZED (
  SELECT DISTINCT ON (r.payload_fields ->> 'bidNtceNo', r.payload_fields ->> 'bidNtceOrd')
         r.payload_fields ->> 'bidNtceNo'  AS no,
         r.payload_fields ->> 'bidNtceOrd' AS ord,
         r.payload_fields                  AS pf
    FROM raw_observation r
   WHERE r.source_endpoint = 'NOTICE_LIST'
     AND r.payload_fields ->> 'bidNtceNo' IS NOT NULL
     AND r.observed_at < (SELECT at FROM bound)
   ORDER BY r.payload_fields ->> 'bidNtceNo', r.payload_fields ->> 'bidNtceOrd',
            r.observed_at DESC, r.inserted_at ASC, r.observation_key ASC
),
k AS (
  SELECT v.key,
         count(*) FILTER (WHERE lw.pf ? v.key)                                AS present,
         count(*) FILTER (WHERE btrim(coalesce(lw.pf ->> v.key, '')) <> '')   AS nonblank,
         count(*)                                                            AS total
         -- 비율의 분모는 **키가 있는 행**이다. 업무 대분류마다 응답 항목이 다르므로(공사에만
         -- `mainCnsttyNm`, 용역에만 `srvceDivNm`) 전체를 분모로 쓰면 「그 업무에서 얼마나
         -- 채워지는가」가 아니라 「전체에서 그 업무가 얼마인가」가 섞여 나온다.
    FROM lw,
         LATERAL (VALUES ('sucsfbidMthdNm'), ('sucsfbidMthdCd'), ('prearngPrceDcsnMthdNm'),
                         ('srvceDivNm'), ('mainCnsttyNm'), ('pubPrcrmntClsfcNo'),
                         ('presmptPrce'), ('sucsfbidLwltRate'), ('bdgtAmt'), ('asignBdgtAmt'),
                         ('cnstrtnAbltyEvlAmtList'), ('bidClseDt'), ('opengDt')) AS v(key)
   GROUP BY v.key
)
SELECT line FROM (
  SELECT 0 AS ord, '' AS k1, '| 원문 키 | 전체 행(공고×차수) | 키 있음 | 값 비어 있지 않음 | 키 있는 행 중 비공백 |' AS line
  UNION ALL SELECT 1, '', '|---|---:|---:|---:|---:|'
  UNION ALL
  SELECT 2, key, format('| `%s` | %s | %s | %s | %s%% |', key, total, present, nonblank,
                        round(100.0 * nonblank / nullif(present, 0), 1))
    FROM k
  ORDER BY ord, k1
) t;

SELECT '';
SELECT '### 공고 목록 수집 run — 조회일 패턴 (갈래를 가를 칸이 없다는 근거)';
SELECT '';

-- **공고 행에 run 식별자가 없고 `collection_run` 에 갈래 열이 없다.** 그래서 공고를 갈래에 붙이지
-- 못한다. run 쪽에서는 두 패턴이 보인다 — 일일 수집은 조회일이 run 날짜와 인접하고, 개찰 캠페인의
-- 선행 목록은 과거 주를 조회한다. 이 표는 **라벨을 지어내지 않고** 그 두 축을 그대로 낸다.
WITH bound AS (SELECT timestamptz '2026-12-02 00:00:00+09' AS at)
SELECT line FROM (
  SELECT 0 AS ord, '' AS k, '| run 날짜(KST) | run 수 | 조회일 최소 | 조회일 최대 | 상한 안인가 |' AS line
  UNION ALL SELECT 1, '', '|---|---:|---|---|---|'
  UNION ALL
  SELECT 2, to_char(started_at AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD'),
         format('| %s | %s | %s | %s | %s |',
                to_char(started_at AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD'), count(*),
                min(reference_date)::text, max(reference_date)::text,
                CASE WHEN max(started_at) < (SELECT at FROM bound) THEN '예' ELSE '**아니오**' END)
    FROM collection_run WHERE source_endpoint = 'NOTICE_LIST'
   GROUP BY to_char(started_at AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD')
  ORDER BY ord, k
) t;

COMMIT;
