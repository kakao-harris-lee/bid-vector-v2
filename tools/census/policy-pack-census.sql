-- M17/17F — **정책 팩 후보의 적용률**(17F scope D-2·D-3·D-4).
--
-- 칸 = 업무구분 × 낙찰방법명 × 공고유형. 칸마다 공고 수, 가격 계산 입력의 충족, 개찰 결과가
-- 붙은 비율을 센다. **첫 정책 팩을 고르지 않는다** — 수만 낸다(scope 의 out_of_scope).
--
-- 쓰기 0. 조달청 호출 0. 계정 표(사용자 · 전략 · 입찰함) 0 — 읽는 표는 `notice` ·
-- `raw_observation` · `opening_result` · `notice_requirement{,_row}` · `notice_audit` ·
-- `collection_run` 이다. 공고 자료는 공개 자료이고, 사업자 축(상호 · 사업자등록번호)은 한 칸도
-- 꺼내지 않는다.
--
-- 창 가르기와 축 채움률은 형제 파일 `sample-window-coverage.sql` 이 갖는다(D-6 — 16B 가 그쪽을
-- 다시 쓴다). 이 파일은 **칸 표**다.
--
-- 출력은 markdown 표 줄이다 — 산출물 문서의 수는 이 출력 그대로이고 손으로 옮겨 적지 않는다.
BEGIN READ ONLY;

SET LOCAL statement_timeout = '180s';
SET LOCAL idle_in_transaction_session_timeout = '60s';

-- =============================================================================
-- ① 메타 · 항등식
-- =============================================================================
SELECT '### 스냅숏 · 칸 수 · 닫힌 항등식';
SELECT '';
WITH oper AS (
  SELECT min(started_at) AS from_at FROM collection_run WHERE source_endpoint = 'NOTICE_LIST'
),
-- 공고마다 **가장 늦은 걷기**의 공고 목록 원문 한 행. 규칙은 출하 어댑터
-- (`JdbcAwardMethodSource` 의 `LatestWalk.winsOver`)와 같다 — 늦은 `observed_at`, 같으면 먼저
-- 적재된 행, 그래도 같으면 작은 관측 키. 다른 규칙을 쓰면 「거른 집합」과 「제외된 집합」이
-- 어긋난다(16A1 계약 갱신 ①).
lw AS MATERIALIZED (
  SELECT DISTINCT ON (r.payload_fields ->> 'bidNtceNo', r.payload_fields ->> 'bidNtceOrd')
         r.payload_fields ->> 'bidNtceNo'  AS no,
         r.payload_fields ->> 'bidNtceOrd' AS ord,
         btrim(coalesce(r.payload_fields ->> 'sucsfbidMthdNm', '')) AS method
    FROM raw_observation r
   WHERE r.source_endpoint = 'NOTICE_LIST'
     AND r.payload_fields ->> 'bidNtceNo' IS NOT NULL
   ORDER BY r.payload_fields ->> 'bidNtceNo', r.payload_fields ->> 'bidNtceOrd',
            r.observed_at DESC, r.inserted_at ASC, r.observation_key ASC
),
cell AS MATERIALIZED (
  SELECT n.notice_number, n.notice_round,
         (n.created_at >= (SELECT from_at FROM oper))              AS in_oper,
         n.business_division                                       AS div,
         -- 방법명이 **없는 것**과 공고 목록 원문 행이 **없는 것**은 다른 사실이다
         -- (`AwardMethodAxis.NoMethodName` 대 행 부재) — 칸 이름을 둘로 가른다.
         CASE WHEN lw.no IS NULL     THEN '(공고 목록 원문 없음)'
              WHEN lw.method = ''    THEN '(방법명 없음)'
              ELSE lw.method END                                   AS method,
         -- 공고유형 = 업무 대분류마다 자기 칸이다(용역 `service_division` · 공사
         -- `main_construction_type`). 두 칸이 동시에 차는 행이 없다는 것은 아래 항등식이 잰다 —
         -- 그래서 `coalesce` 가 두 축을 섞지 않는다.
         coalesce(n.service_division, n.main_construction_type, '(세부 구분 없음)') AS kind,
         (n.base_amount_won IS NOT NULL)      AS has_base,
         (n.estimated_amount_won IS NOT NULL) AS has_est,
         (n.floor_rate_fraction IS NOT NULL)  AS has_floor,
         (n.deadline_at IS NOT NULL)          AS has_deadline,
         (o.notice_number IS NOT NULL)        AS has_open_row,
         -- **「승격됨」은 「상세가 참」이 아니다**(16A 실측) — 승격은 `opening_result` 에 행을
         -- 남기고, 그 행의 값 칸은 비어 있을 수 있다. 그래서 두 열을 따로 센다.
         (o.opening_rank_one_kind IS NOT NULL) AS has_open_rank1,
         (o.planned_price_won IS NOT NULL)     AS has_open_planned
    FROM notice n
    LEFT JOIN lw ON lw.no = n.notice_number AND lw.ord = n.notice_round
    LEFT JOIN opening_result o
           ON o.notice_number = n.notice_number AND o.notice_round = n.notice_round
),
agg AS (
  SELECT div, method, kind,
         count(*)                                   AS cnt,
         count(*) FILTER (WHERE in_oper)            AS cnt_oper,
         count(*) FILTER (WHERE has_est)            AS est,
         count(*) FILTER (WHERE has_floor)          AS floor_,
         count(*) FILTER (WHERE has_base)           AS base_,
         count(*) FILTER (WHERE has_deadline)       AS deadline_,
         count(*) FILTER (WHERE has_open_row)       AS open_row,
         count(*) FILTER (WHERE has_open_rank1)     AS open_rank1
    FROM cell GROUP BY div, method, kind
)
SELECT line FROM (
  SELECT 0 AS ord, 0 AS sub, '| 항목 | 값 |' AS line
  UNION ALL SELECT 0, 1, '|---|---|'
  UNION ALL SELECT 0, 2, format('| 스냅숏 시각(KST) | %s |', to_char(now() AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI:SS'))
  UNION ALL SELECT 0, 3, format('| 전체 공고 수 | %s |', (SELECT count(*) FROM cell))
  UNION ALL SELECT 0, 4, format('| 칸 수 | %s |', (SELECT count(*) FROM agg))
  UNION ALL SELECT 0, 5, format('| 업무구분 수 | %s |', (SELECT count(DISTINCT div) FROM cell))
  UNION ALL SELECT 0, 6, format('| 낙찰방법명 수(「없음」 칸 포함) | %s |', (SELECT count(DISTINCT method) FROM cell))
  UNION ALL SELECT 0, 7, format('| 공고유형 수(「없음」 칸 포함) | %s |', (SELECT count(DISTINCT kind) FROM cell))
  -- scope D-2 가 「그리고 전체에서」로 따로 요구한 둘.
  UNION ALL SELECT 0, 71, format('| 방법명이 비어 있는 공고 | %s |', (SELECT count(*) FROM cell WHERE method = '(방법명 없음)'))
  UNION ALL SELECT 0, 72, format('| 공고유형이 비어 있는 공고(공사 / 용역) | %s / %s |',
                                (SELECT count(*) FROM cell WHERE kind = '(세부 구분 없음)' AND div = '공사'),
                                (SELECT count(*) FROM cell WHERE kind = '(세부 구분 없음)' AND div = '용역'))
  UNION ALL SELECT 0, 73, format('| 공고유형이 비어 있어 한 칸으로 접힌 공사 공고의 비율 | %s%% |',
                                round(100.0 * (SELECT count(*) FROM cell WHERE kind = '(세부 구분 없음)' AND div = '공사')
                                      / nullif((SELECT count(*) FROM cell WHERE div = '공사'), 0), 1))
  -- D-4 닫힌 항등식. **어긋나면 그 차가 여기 수로 드러난다** — 조용히 버리지 않는다.
  UNION ALL SELECT 0, 80, format('| 항등식 ⓐ 칸 합 = 전체 | %s = %s · %s |',
                                (SELECT coalesce(sum(cnt), 0) FROM agg), (SELECT count(*) FROM cell),
                                CASE WHEN (SELECT coalesce(sum(cnt), 0) FROM agg) = (SELECT count(*) FROM cell)
                                     THEN 'OK' ELSE '**어긋남**' END)
  UNION ALL SELECT 0, 81, format('| 항등식 ⓑ 분류 불가(업무구분 없음) | %s · %s |',
                                (SELECT count(*) FROM cell WHERE div IS NULL),
                                CASE WHEN (SELECT count(*) FROM cell WHERE div IS NULL) = 0 THEN 'OK' ELSE '**칸으로 드러남**' END)
  UNION ALL SELECT 0, 82, format('| 항등식 ⓒ 공고 목록 원문이 없는 공고 | %s · %s |',
                                (SELECT count(*) FROM cell WHERE method = '(공고 목록 원문 없음)'),
                                CASE WHEN (SELECT count(*) FROM cell WHERE method = '(공고 목록 원문 없음)') = 0 THEN 'OK' ELSE '**칸으로 드러남**' END)
  UNION ALL SELECT 0, 83, format('| 항등식 ⓓ 용역구분·주공종이 동시에 찬 공고 | %s · %s |',
                                (SELECT count(*) FROM notice WHERE service_division IS NOT NULL AND main_construction_type IS NOT NULL),
                                CASE WHEN (SELECT count(*) FROM notice WHERE service_division IS NOT NULL AND main_construction_type IS NOT NULL) = 0
                                     THEN 'OK — 두 칸의 `coalesce` 가 축을 섞지 않는다' ELSE '**어긋남 — 공고유형 정의를 고쳐야 한다**' END)
  UNION ALL SELECT 0, 84, format('| 항등식 ⓔ 충족 수 ≤ 칸 수(위반 칸) | %s · %s |',
                                (SELECT count(*) FROM agg WHERE est > cnt OR floor_ > cnt OR base_ > cnt
                                                              OR deadline_ > cnt OR open_row > cnt OR open_rank1 > cnt),
                                CASE WHEN (SELECT count(*) FROM agg WHERE est > cnt OR floor_ > cnt OR base_ > cnt
                                                                      OR deadline_ > cnt OR open_row > cnt OR open_rank1 > cnt) = 0
                                     THEN 'OK' ELSE '**어긋남**' END)
  UNION ALL SELECT 0, 85, format('| 항등식 ⓕ 개찰 1순위 ≤ 개찰 행(위반 칸) | %s · %s |',
                                (SELECT count(*) FROM agg WHERE open_rank1 > open_row),
                                CASE WHEN (SELECT count(*) FROM agg WHERE open_rank1 > open_row) = 0
                                     THEN 'OK — 「승격됨」이 「상세가 참」을 넘지 않는다' ELSE '**어긋남**' END)
  ORDER BY ord, sub
) t;

SELECT '';
SELECT '### 칸 표 — 공고 수 상위 30칸';
SELECT '';

WITH oper AS (
  SELECT min(started_at) AS from_at FROM collection_run WHERE source_endpoint = 'NOTICE_LIST'
),
lw AS MATERIALIZED (
  SELECT DISTINCT ON (r.payload_fields ->> 'bidNtceNo', r.payload_fields ->> 'bidNtceOrd')
         r.payload_fields ->> 'bidNtceNo'  AS no,
         r.payload_fields ->> 'bidNtceOrd' AS ord,
         btrim(coalesce(r.payload_fields ->> 'sucsfbidMthdNm', '')) AS method
    FROM raw_observation r
   WHERE r.source_endpoint = 'NOTICE_LIST'
     AND r.payload_fields ->> 'bidNtceNo' IS NOT NULL
   ORDER BY r.payload_fields ->> 'bidNtceNo', r.payload_fields ->> 'bidNtceOrd',
            r.observed_at DESC, r.inserted_at ASC, r.observation_key ASC
),
cell AS MATERIALIZED (
  SELECT (n.created_at >= (SELECT from_at FROM oper)) AS in_oper,
         n.business_division AS div,
         CASE WHEN lw.no IS NULL THEN '(공고 목록 원문 없음)'
              WHEN lw.method = '' THEN '(방법명 없음)' ELSE lw.method END AS method,
         coalesce(n.service_division, n.main_construction_type, '(세부 구분 없음)') AS kind,
         (n.estimated_amount_won IS NOT NULL) AS has_est,
         (n.floor_rate_fraction IS NOT NULL)  AS has_floor,
         (n.base_amount_won IS NOT NULL)      AS has_base,
         (n.deadline_at IS NOT NULL)          AS has_deadline,
         (o.notice_number IS NOT NULL)        AS has_open_row,
         (o.opening_rank_one_kind IS NOT NULL) AS has_open_rank1
    FROM notice n
    LEFT JOIN lw ON lw.no = n.notice_number AND lw.ord = n.notice_round
    LEFT JOIN opening_result o
           ON o.notice_number = n.notice_number AND o.notice_round = n.notice_round
),
agg AS (
  SELECT div, method, kind,
         count(*) AS cnt,
         count(*) FILTER (WHERE in_oper)        AS cnt_oper,
         count(*) FILTER (WHERE has_est)        AS est,
         count(*) FILTER (WHERE has_floor)      AS floor_,
         count(*) FILTER (WHERE has_base)       AS base_,
         count(*) FILTER (WHERE has_deadline)   AS deadline_,
         count(*) FILTER (WHERE has_open_row)   AS open_row,
         count(*) FILTER (WHERE has_open_rank1) AS open_rank1
    FROM cell GROUP BY div, method, kind
),
top30 AS (
  SELECT *, row_number() OVER (ORDER BY cnt DESC, div, method, kind) AS rn FROM agg
)
SELECT line FROM (
  SELECT 0 AS ord, 0 AS rn,
         '| # | 업무구분 | 낙찰방법명 | 공고유형 | 공고 수 | 운영 창 | 추정가격 | 낙찰하한율 | 기초금액 | 마감일시 | 개찰 행 | 개찰 1순위 |' AS line
  UNION ALL SELECT 1, 0, '|---:|---|---|---|---:|---:|---:|---:|---:|---:|---:|---:|'
  UNION ALL
  SELECT 2, rn,
         format('| %s | %s | %s | %s | %s | %s | %s%% | %s%% | %s%% | %s%% | %s%% | %s%% |',
                rn, div,
                -- 라벨에 `|` 가 들어오면 표가 깨진다 — 원문 이름을 바꾸지 않고 표기만 벗긴다.
                replace(method, '|', '\|'), replace(kind, '|', '\|'),
                cnt, cnt_oper,
                round(100.0 * est / cnt, 1), round(100.0 * floor_ / cnt, 1),
                round(100.0 * base_ / cnt, 1), round(100.0 * deadline_ / cnt, 1),
                round(100.0 * open_row / cnt, 1), round(100.0 * open_rank1 / cnt, 1))
    FROM top30 WHERE rn <= 30
  UNION ALL
  SELECT 3, 9999,
         format('| — | 나머지 %s칸 합 | | | %s | %s | %s%% | %s%% | %s%% | %s%% | %s%% | %s%% |',
                count(*), sum(cnt), sum(cnt_oper),
                round(100.0 * sum(est) / nullif(sum(cnt), 0), 1),
                round(100.0 * sum(floor_) / nullif(sum(cnt), 0), 1),
                round(100.0 * sum(base_) / nullif(sum(cnt), 0), 1),
                round(100.0 * sum(deadline_) / nullif(sum(cnt), 0), 1),
                round(100.0 * sum(open_row) / nullif(sum(cnt), 0), 1),
                round(100.0 * sum(open_rank1) / nullif(sum(cnt), 0), 1))
    FROM top30 WHERE rn > 30
  ORDER BY ord, rn
) t;

SELECT '';
SELECT '### 자격 축 — 지금 코드가 판정하는 것과 남기는 것';
SELECT '';

-- 열 정의의 **근거는 코드**다(D-3) — 수는 여기서 세고, 어느 심볼이 그 상태를 만드는지는
-- 산출물 문서의 「열 정의」 절이 이름으로 적는다. 이 질의가 세는 것은 **공고 쪽 입력**이다:
-- 운영자 보유 면허(계정 표)는 읽지 않으므로 `Eligible`/`Ineligible` 까지 가지 않는다.
WITH req AS (
  SELECT n.notice_number, n.notice_round, n.business_division AS div,
         r.status AS req_status,
         (SELECT count(*) FROM notice_requirement_row rr
           WHERE rr.notice_number = n.notice_number AND rr.notice_round = n.notice_round) AS rows_all,
         (SELECT count(*) FROM notice_requirement_row rr
           WHERE rr.notice_number = n.notice_number AND rr.notice_round = n.notice_round
             AND rr.kind = 'PARSED') AS rows_parsed
    FROM notice n
    LEFT JOIN notice_requirement r
           ON r.notice_number = n.notice_number AND r.notice_round = n.notice_round
),
state AS (
  SELECT div,
         CASE WHEN req_status IS NULL       THEN 'DataAbsent — 요건 수집 기록 자체가 없다'
              WHEN req_status = 'FAILED'    THEN 'CollectionFailed — 수집을 시도했고 실패했다'
              WHEN rows_all = 0             THEN 'DataAbsent — 수집했으나 행이 0 이다'
              WHEN rows_parsed = 0          THEN 'RequirementUnparsable — 행은 있으나 전부 파싱 실패다'
              ELSE '공고 쪽 입력 갖춤 — 남은 것은 계정의 보유 면허 선언이다' END AS st,
         count(*) OVER () AS total
    FROM req
)
SELECT line FROM (
  SELECT 0 AS ord, '' AS k, '| 업무구분 | 면허 축(QUAL-01·03)의 공고 쪽 상태 | 공고 수 | 비율 |' AS line
  UNION ALL SELECT 1, '', '|---|---|---:|---:|'
  UNION ALL
  SELECT 2, div || st,
         format('| %s | %s | %s | %s%% |', div, st, count(*), round(100.0 * count(*) / max(total), 1))
    FROM state GROUP BY div, st, total
  ORDER BY ord, k
) t;

SELECT '';

WITH lw AS MATERIALIZED (
  SELECT DISTINCT ON (r.payload_fields ->> 'bidNtceNo', r.payload_fields ->> 'bidNtceOrd')
         r.payload_fields AS pf
    FROM raw_observation r
   WHERE r.source_endpoint = 'NOTICE_LIST'
     AND r.payload_fields ->> 'bidNtceNo' IS NOT NULL
   ORDER BY r.payload_fields ->> 'bidNtceNo', r.payload_fields ->> 'bidNtceOrd',
            r.observed_at DESC, r.inserted_at ASC, r.observation_key ASC
)
SELECT line FROM (
  SELECT 0 AS ord, '| 축 | 원문에 값이 오는가 | 수 |' AS line
  UNION ALL SELECT 1, '|---|---|---:|'
  UNION ALL SELECT 2, format('| 면허 요건(QUAL-01·03) | 요건 상세 관측 행 수 | %s |',
                             (SELECT count(*) FROM raw_observation WHERE source_endpoint = 'LICENSE_LIMIT_DETAIL'))
  UNION ALL SELECT 3, format('| 면허 요건(QUAL-01·03) | 요건 헤더 행 수 / 요건 행 수 | %s / %s |',
                             (SELECT count(*) FROM notice_requirement), (SELECT count(*) FROM notice_requirement_row))
  UNION ALL SELECT 4, format('| 시공능력평가금액(QUAL-11) | 공고 목록 원문의 `cnstrtnAbltyEvlAmtList` 가 비어 있지 않은 공고 | %s |',
                             (SELECT count(*) FROM lw WHERE btrim(coalesce(pf ->> 'cnstrtnAbltyEvlAmtList', '')) <> ''))
  UNION ALL SELECT 5, '| 지역(QUAL-08) | 수집 계약에 지역 제한 필드가 없다 — 관측 0 | 0 |'
  UNION ALL SELECT 6, '| 수행실적(QUAL-10) | 수집 계약에 실적 필드가 없다 — 관측 0 | 0 |'
  ORDER BY ord
) t;

SELECT '';
SELECT '### 정정 · 취소 · 재공고';
SELECT '';

SELECT line FROM (
  SELECT 0 AS ord, '' AS k, '| 항목 | 수 |' AS line
  UNION ALL SELECT 1, '', '|---|---:|'
  UNION ALL SELECT 2, 'a', format('| 공고 상태 `Cancelled` | %s |', (SELECT count(*) FROM notice WHERE status = 'Cancelled'))
  UNION ALL SELECT 2, 'b', format('| 공고 상태 `Renoticed` | %s |', (SELECT count(*) FROM notice WHERE status = 'Renoticed'))
  UNION ALL SELECT 2, 'c', format('| 공고 상태 `Open` | %s |', (SELECT count(*) FROM notice WHERE status = 'Open'))
  UNION ALL SELECT 2, 'd', format('| 공고 상태 그 밖 | %s |', (SELECT count(*) FROM notice WHERE status NOT IN ('Cancelled', 'Renoticed', 'Open')))
  UNION ALL SELECT 2, 'e', format('| `revision > 1` 인 공고 | %s |', (SELECT count(*) FROM notice WHERE revision > 1))
  UNION ALL SELECT 2, 'f', format('| 갱신 감사 행(`notice_audit`) | %s |', (SELECT count(*) FROM notice_audit))
  ORDER BY ord, k
) t;

COMMIT;
