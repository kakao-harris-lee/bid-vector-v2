-- M17/17F — **정책 팩 후보의 적용률**(17F scope D-2·D-3·D-4).
--
-- 칸 = 업무구분 × 낙찰방법명 × 공고유형. 칸마다 공고×차수 행 수, 가격 계산 입력의 충족, 개찰 결과가
-- 붙은 비율을 센다. **첫 정책 팩을 고르지 않는다** — 수만 낸다(scope 의 out_of_scope).
--
-- 쓰기 0. 조달청 호출 0. 계정 표(사용자 · 전략 · 입찰함) 0 — 읽는 표는 `notice` ·
-- `raw_observation` · `opening_result` · `notice_requirement{,_row}` · `notice_audit` ·
-- `collection_run` 이다. 사업자 축(상호 · 사업자등록번호)은 한 칸도 꺼내지 않는다.
--
-- **한 문이다**(cr r1 M-3). 앞 판은 `oper`·`lw`·`cell`·`agg` 를 두 블록이 각자 들고 있어서, 한쪽의
-- `cell` 정의만 고치면 항등식 블록이 제 표가 아닌 다른 표를 검사하게 됐다. CTE 를 하나만 두면 그
-- 어긋남이 **구조적으로 불가능**하고 모든 절이 같은 스냅숏을 본다.
--
-- 창 가르기와 축 채움률은 형제 파일 `sample-window-coverage.sql` 이 갖는다(D-6 — 16B 가 그쪽을
-- 다시 쓴다). 이 파일은 **칸 표**다.
--
-- 출력은 markdown 표 줄이다 — 산출물 문서의 수는 이 출력 그대로이고 손으로 옮겨 적지 않는다.
BEGIN READ ONLY;

SET LOCAL statement_timeout = '180s';
SET LOCAL idle_in_transaction_session_timeout = '60s';

WITH
-- **스냅숏 상한**(vr r3 R3-3). 운영 DB 는 살아 있고, 2026-12-02 00:30 부터 **개찰 캠페인의 선행
-- 공고 목록 갈래**가 과거 주의 공고를 넣기 시작했다. 그 갈래와 일일 공고 수집을 **공고 행 하나에서
-- 가를 칸이 저장소 스키마에 없다**(아래 한계 확인 절이 그 근거를 수로 낸다) — 그래서 시각 근사로
-- 흉내 내지 않고, 이 질의가 세는 모집단에 **커밋된 상한**을 둔다. 산출물 문서의 수는 이 상한에서
-- 재현된다. 상한을 올리는 것은 그 두 갈래가 섞인 모집단을 세기로 **결정하는 일**이고, 그 결정은
-- 이 slice 밖이다(`OPEN-17F-NOTICE-RUN-PROVENANCE`).
bound AS (
  SELECT timestamptz '2026-12-02 00:00:00+09' AS at
),
oper AS (
  SELECT min(started_at) AS from_at FROM collection_run
   WHERE source_endpoint = 'NOTICE_LIST' AND started_at < (SELECT at FROM bound)
),
-- 공고마다 **가장 늦은 걷기**의 공고 목록 원문 한 행. 규칙은 출하 어댑터
-- (`JdbcAwardMethodSource` 의 `LatestWalk.winsOver`)와 같다 — 늦은 `observed_at`, 같으면 먼저
-- 적재된 행, 그래도 같으면 작은 관측 키. 다른 규칙을 쓰면 「거른 집합」과 「제외된 집합」이
-- 어긋난다(16A1 계약 갱신 ①).
lw AS MATERIALIZED (
  SELECT DISTINCT ON (r.payload_fields ->> 'bidNtceNo', r.payload_fields ->> 'bidNtceOrd')
         r.payload_fields ->> 'bidNtceNo'  AS no,
         r.payload_fields ->> 'bidNtceOrd' AS ord,
         btrim(coalesce(r.payload_fields ->> 'sucsfbidMthdNm', ''))         AS method,
         btrim(coalesce(r.payload_fields ->> 'cnstrtnAbltyEvlAmtList', '')) AS capacity,
         btrim(coalesce(r.payload_fields ->> 'bidClseDt', ''))                AS close_at_text
    FROM raw_observation r
   WHERE r.source_endpoint = 'NOTICE_LIST'
     AND r.payload_fields ->> 'bidNtceNo' IS NOT NULL
     -- **관측 축에도 상한을 건다**(vr r4 R4-1 · cr r4 N-16). 자르는 칸은 `observed_at`(걷기의
     -- 시각)이고 `inserted_at`(적재 시각)이 아니다 — 아래 승자 규칙이 보는 칸과 **같은 칸**이어야
     -- 상한 뒤 관측이 상한 안 공고의 승자를 바꾸지 못한다. 형제 파일도 같은 칸을 쓴다.
     AND r.observed_at < (SELECT at FROM bound)
   ORDER BY r.payload_fields ->> 'bidNtceNo', r.payload_fields ->> 'bidNtceOrd',
            r.observed_at DESC, r.inserted_at ASC, r.observation_key ASC
),
req_rows AS MATERIALIZED (
  -- 공고마다 한 번만 집계한다(cr r1 L-3) — 앞 판은 공고 행마다 상관 서브질의 둘을 돌았다.
  SELECT notice_number, notice_round,
         count(*)                               AS rows_all,
         count(*) FILTER (WHERE kind = 'PARSED') AS rows_parsed
    FROM notice_requirement_row
   WHERE created_at < (SELECT at FROM bound)
   GROUP BY notice_number, notice_round
),
cell AS MATERIALIZED (
  SELECT n.notice_number,
         n.notice_round,
         n.revision,
         n.status,
         -- 창은 **세 값**이다(cr r1 L-1). 공고 목록 수집 회계가 없으면 `created_at >= NULL` 이
         -- NULL 이 되어 전부 조용히 「창 이전」으로 접히던 자리다 — 그 경우를 자기 칸으로 낸다.
         CASE WHEN (SELECT from_at FROM oper) IS NULL              THEN '(판정 불가)'
              WHEN n.created_at >= (SELECT from_at FROM oper)      THEN '운영 수집'
              ELSE '창 이전' END AS win,
         n.business_division AS div,
         -- 방법명이 **없는 것**과 공고 목록 원문 행이 **없는 것**은 다른 사실이다
         -- (`AwardMethodAxis.NoMethodName` 대 행 부재) — 칸 이름을 둘로 가른다.
         CASE WHEN lw.no IS NULL  THEN '(공고 목록 원문 없음)'
              WHEN lw.method = '' THEN '(방법명 없음)'
              ELSE lw.method END AS method,
         -- 공고유형 = 업무 대분류마다 자기 칸이다(용역 `service_division` · 공사
         -- `main_construction_type`). 두 칸이 동시에 차는 행이 0 인 것은 항등식 ⓓ 가 잰다.
         coalesce(n.service_division, n.main_construction_type, '(세부 구분 없음)') AS kind,
         (n.estimated_amount_won IS NOT NULL)  AS has_est,
         (n.floor_rate_fraction IS NOT NULL)   AS has_floor,
         (n.base_amount_won IS NOT NULL)       AS has_base,
         (n.deadline_at IS NOT NULL)           AS has_deadline,
         (o.notice_number IS NOT NULL)         AS has_open_row,
         -- **「승격됨」은 「상세가 참」이 아니다**(16A 실측) — 승격은 `opening_result` 에 행을
         -- 남기고 그 행의 값 칸은 비어 있을 수 있다. 그래서 두 열을 따로 센다.
         (o.opening_rank_one_kind IS NOT NULL) AS has_open_rank1,
         (coalesce(lw.capacity, '') <> '')     AS has_capacity_text,
         (coalesce(lw.close_at_text, '') <> '') AS has_close_at_text,
         n.floor_rate_origin_kind              AS floor_origin,
         r.status                              AS req_status,
         coalesce(rr.rows_all, 0)              AS rows_all,
         coalesce(rr.rows_parsed, 0)           AS rows_parsed
    FROM notice n
    LEFT JOIN lw ON lw.no = n.notice_number AND lw.ord = n.notice_round
    LEFT JOIN opening_result o
           ON o.notice_number = n.notice_number AND o.notice_round = n.notice_round
          AND o.created_at < (SELECT at FROM bound)
    LEFT JOIN notice_requirement r
           ON r.notice_number = n.notice_number AND r.notice_round = n.notice_round
          AND r.created_at < (SELECT at FROM bound)
    LEFT JOIN req_rows rr
           ON rr.notice_number = n.notice_number AND rr.notice_round = n.notice_round
   -- 상한 안만 센다. 상한 뒤 행 수는 메타와 항등식 ⓖ 가 따로 낸다(버리지 않는다).
   WHERE n.created_at < (SELECT at FROM bound)
),
agg AS (
  SELECT div, method, kind,
         count(*)                                AS cnt,
         count(*) FILTER (WHERE win = '운영 수집') AS cnt_oper,
         count(*) FILTER (WHERE has_est)         AS est,
         count(*) FILTER (WHERE has_floor)       AS floor_,
         count(*) FILTER (WHERE has_base)        AS base_,
         count(*) FILTER (WHERE has_deadline)    AS deadline_,
         count(*) FILTER (WHERE has_open_row)    AS open_row,
         count(*) FILTER (WHERE has_open_rank1)  AS open_rank1
    FROM cell GROUP BY div, method, kind
),
-- 운영 창만의 집계. 칸 표 ⓑ 의 % 열은 이 표를 분모로 쓴다 — 합산 표의 % 와 **다른 수**이고,
-- 그 차이가 D-5 가 섞지 말라고 한 두 창의 차이다(vr r1 F-5).
agg_o AS (
  SELECT div, method, kind,
         count(*)                               AS cnt,
         count(*) FILTER (WHERE has_est)        AS est,
         count(*) FILTER (WHERE has_floor)      AS floor_,
         count(*) FILTER (WHERE has_base)       AS base_,
         count(*) FILTER (WHERE has_deadline)   AS deadline_,
         count(*) FILTER (WHERE has_open_row)   AS open_row,
         count(*) FILTER (WHERE has_open_rank1) AS open_rank1
    FROM cell WHERE win = '운영 수집' GROUP BY div, method, kind
),
-- 축마다 「충족 + 미충족 = 전체」를 **두 FILTER 로 따로** 센다(계약 D-4 의 둘째 항등식 ·
-- cr r1 H-1). 보수(補數)를 빼서 만들지 않는다 — 빼서 만들면 술어가 무엇이든 늘 맞는다.
--
-- **오늘의 데이터로는 일곱 축 어느 것도 발화하지 않는다**(cr r2 N-5 · vr r2 R2-2). `has_*` 는 전부
-- `IS NOT NULL` 파생이라 NULL 이 될 수 없고, 「창」 축도 `CASE … ELSE` 가 있어 `win` 이 NULL 이
-- 되지 않으므로 `= '운영 수집'` / `<> '운영 수집'` 쌍이 전체를 덮는다. 이 항등식이 지는 것은
-- **회귀**다 — 어느 축의 술어가 NULL 을 낼 수 있게 바뀌면(예: 창 가르기가 다시 NULL 로 접히면)
-- 그때 발화한다. 비공허의 근거는 「오늘 발화한다」가 아니라 **사본 변이에서 발화한다**는 실측이다.
pair AS (
  SELECT v.axis, v.yes AS yes_cnt, v.no AS no_cnt, (SELECT count(*) FROM cell) AS total
    FROM (
      SELECT '추정가격' AS axis,
             (SELECT count(*) FROM cell WHERE has_est)     AS yes,
             (SELECT count(*) FROM cell WHERE NOT has_est) AS no
      UNION ALL SELECT '낙찰하한율',
             (SELECT count(*) FROM cell WHERE has_floor),      (SELECT count(*) FROM cell WHERE NOT has_floor)
      UNION ALL SELECT '기초금액',
             (SELECT count(*) FROM cell WHERE has_base),       (SELECT count(*) FROM cell WHERE NOT has_base)
      UNION ALL SELECT '마감일시',
             (SELECT count(*) FROM cell WHERE has_deadline),   (SELECT count(*) FROM cell WHERE NOT has_deadline)
      UNION ALL SELECT '개찰 행',
             (SELECT count(*) FROM cell WHERE has_open_row),   (SELECT count(*) FROM cell WHERE NOT has_open_row)
      UNION ALL SELECT '개찰 1순위',
             (SELECT count(*) FROM cell WHERE has_open_rank1), (SELECT count(*) FROM cell WHERE NOT has_open_rank1)
      UNION ALL SELECT '창(운영 / 그 밖)',
             (SELECT count(*) FROM cell WHERE win = '운영 수집'), (SELECT count(*) FROM cell WHERE win <> '운영 수집')
    ) v
),
top_all AS (
  SELECT *, row_number() OVER (ORDER BY cnt DESC, div, method, kind) AS rn FROM agg
),
top_oper AS (
  SELECT *, row_number() OVER (ORDER BY cnt DESC, div, method, kind) AS rn FROM agg_o
),
state AS (
  SELECT div,
         CASE WHEN req_status IS NULL    THEN 'DataAbsent — 요건 수집 기록 자체가 없다'
              WHEN req_status = 'FAILED' THEN 'CollectionFailed — 수집을 시도했고 실패했다'
              WHEN rows_all = 0          THEN 'DataAbsent — 수집했으나 행이 0 이다'
              WHEN rows_parsed = 0       THEN 'RequirementUnparsable — 행은 있으나 전부 파싱 실패다'
              ELSE '공고 쪽 입력 갖춤 — 남은 것은 계정의 보유 면허 선언이다' END AS st,
         -- 분모는 **그 업무구분**이다(cr r1 M-1). 전체를 분모로 쓰면 「공사의 45.7% 가 DataAbsent」가
         -- 아니라 「전 공고의 45.7% 가 공사이면서 DataAbsent」를 뜻하고, 상태가 둘 이상 갈리는 날
         -- 조용히 틀린 뜻이 된다.
         count(*) OVER (PARTITION BY div) AS div_total
    FROM cell
),
-- D-2 ⑤ 의 **하한 근사**(cr r1 H-2) — 정정·재공고는 보통 차수 증가로 들어온다.
rounds AS (
  SELECT win, count(*) AS rows_cnt, count(DISTINCT notice_number) AS numbers_cnt FROM cell GROUP BY win
),
multi AS (
  SELECT win, count(*) AS multi_cnt
    FROM (SELECT win, notice_number FROM cell GROUP BY win, notice_number HAVING count(*) > 1) z
   GROUP BY win
),
revs AS (
  SELECT c.win,
         count(*) FILTER (WHERE c.revision > 1) AS rev_gt1,
         count(*) FILTER (WHERE EXISTS (SELECT 1 FROM notice_audit a
                                         WHERE a.notice_number = c.notice_number
                                           AND a.notice_round = c.notice_round
                                           AND a.recorded_at < (SELECT at FROM bound))) AS audited,
         count(*) FILTER (WHERE c.status = 'Cancelled') AS cancelled,
         count(*) FILTER (WHERE c.status = 'Renoticed') AS renoticed,
         count(*) FILTER (WHERE c.status = 'Open')      AS open_,
         count(*) FILTER (WHERE c.status NOT IN ('Cancelled', 'Renoticed', 'Open')) AS other
    FROM cell c GROUP BY c.win
)
SELECT line FROM (

  -- ── ① 메타 ────────────────────────────────────────────────────────────────
  SELECT 0 AS sec, 0 AS ord, '' AS k, '### 스냅숏 · 세는 단위 · 칸 수' AS line
  UNION ALL SELECT 0, 1, '', ''
  UNION ALL SELECT 0, 2, '', '| 항목 | 값 |'
  UNION ALL SELECT 0, 3, '', '|---|---|'
  UNION ALL SELECT 0, 4, '', format('| 질의 실행 시각(KST · 이 줄만 실행마다 바뀐다) | %s |', to_char(now() AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI:SS'))
  UNION ALL SELECT 0, 41, '', format('| **세는 모집단의 상한(KST · 커밋된 값)** | %s |',
                                    to_char((SELECT at FROM bound) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI:SS'))
  UNION ALL SELECT 0, 42, '', format('| 상한 뒤 `notice` 행 수(이 표에서 세지 않는다) | %s |',
                                    (SELECT count(*) FROM notice WHERE created_at >= (SELECT at FROM bound)))
  -- **세는 단위를 먼저 적는다**(cr r1 H-2) — `notice` 의 PK 는 (공고번호, 차수)이고 차수가 다른
  -- 행은 별개 행이다. 아래 모든 칸의 수와 모든 충족률의 분모가 이 단위다.
  UNION ALL SELECT 0, 50, '', format('| 공고×차수 행 수 — **모든 칸 수와 분모의 단위** | %s |', (SELECT count(*) FROM cell))
  UNION ALL SELECT 0, 60, '', format('| 서로 다른 공고번호 수 | %s |', (SELECT count(DISTINCT notice_number) FROM cell))
  UNION ALL SELECT 0, 70, '', format('| 차수를 둘 이상 가진 공고번호 수 | %s |',
                                    (SELECT count(*) FROM (SELECT notice_number FROM cell GROUP BY notice_number HAVING count(*) > 1) z))
  UNION ALL SELECT 0, 80, '', format('| 칸 수 | %s |', (SELECT count(*) FROM agg))
  UNION ALL SELECT 0, 90, '', format('| 업무구분 수 | %s |', (SELECT count(DISTINCT div) FROM cell))
  UNION ALL SELECT 0, 100, '', format('| 낙찰방법명 수(「없음」 칸 포함) | %s |', (SELECT count(DISTINCT method) FROM cell))
  UNION ALL SELECT 0, 110, '', format('| 공고유형 수(「없음」 칸 포함) | %s |', (SELECT count(DISTINCT kind) FROM cell))
  UNION ALL SELECT 0, 120, '', format('| 방법명이 비어 있는 행 | %s |', (SELECT count(*) FROM cell WHERE method = '(방법명 없음)'))
  UNION ALL SELECT 0, 130, '', format('| 공고유형(주공종·용역구분)이 비어 있는 행 — 공사 / 용역 | %s / %s |',
                                    (SELECT count(*) FROM cell WHERE kind = '(세부 구분 없음)' AND div = '공사'),
                                    (SELECT count(*) FROM cell WHERE kind = '(세부 구분 없음)' AND div = '용역'))
  UNION ALL SELECT 0, 140, '', format('| 주공종이 비어 한 칸으로 접힌 공사 행의 비율 | %s%% |',
                                    round(100.0 * (SELECT count(*) FROM cell WHERE kind = '(세부 구분 없음)' AND div = '공사')
                                          / nullif((SELECT count(*) FROM cell WHERE div = '공사'), 0), 1))

  -- ── ② 항등식 ──────────────────────────────────────────────────────────────
  UNION ALL SELECT 1, 0, '', ''
  UNION ALL SELECT 1, 1, '', '### 닫힌 항등식'
  UNION ALL SELECT 1, 2, '', ''
  UNION ALL SELECT 1, 3, '', '| 항등식 | 잰 값 | 판정 |'
  UNION ALL SELECT 1, 4, '', '|---|---|---|'
  -- ⓐ 우변은 `cell` 의 재탕이 아니라 **`notice` 의 독립 계수**다(cr r1 H-1). 그래야 LEFT JOIN 이
  -- 팬아웃해 「행 수」 라벨이 거짓이 되는 길을 질의가 **스스로** 진다.
  UNION ALL SELECT 1, 5, '', format('| ⓐ 칸 합 + 상한 뒤 = `notice` 행 수(독립 계수) | %s + %s = %s | %s |',
                                    (SELECT coalesce(sum(cnt), 0) FROM agg),
                                    (SELECT count(*) FROM notice WHERE created_at >= (SELECT at FROM bound)),
                                    (SELECT count(*) FROM notice),
                                    CASE WHEN (SELECT coalesce(sum(cnt), 0) FROM agg)
                                            + (SELECT count(*) FROM notice WHERE created_at >= (SELECT at FROM bound))
                                            = (SELECT count(*) FROM notice)
                                         THEN 'OK' ELSE '**어긋남**' END)
  UNION ALL SELECT 1, 6, '', format('| ⓑ 업무구분이 없는 행 | %s | %s |',
                                    (SELECT count(*) FROM cell WHERE div IS NULL),
                                    CASE WHEN (SELECT count(*) FROM cell WHERE div IS NULL) = 0 THEN 'OK' ELSE '**칸으로 드러남**' END)
  UNION ALL SELECT 1, 7, '', format('| ⓒ 공고 목록 원문이 없는 행 | %s | %s |',
                                    (SELECT count(*) FROM cell WHERE method = '(공고 목록 원문 없음)'),
                                    CASE WHEN (SELECT count(*) FROM cell WHERE method = '(공고 목록 원문 없음)') = 0 THEN 'OK' ELSE '**칸으로 드러남**' END)
  UNION ALL SELECT 1, 8, '', format('| ⓓ 용역구분·주공종이 동시에 찬 행 | %s | %s |',
                                    (SELECT count(*) FROM notice WHERE service_division IS NOT NULL AND main_construction_type IS NOT NULL
                                      AND created_at < (SELECT at FROM bound)),
                                    CASE WHEN (SELECT count(*) FROM notice WHERE service_division IS NOT NULL AND main_construction_type IS NOT NULL
                                      AND created_at < (SELECT at FROM bound)) = 0
                                         THEN 'OK' ELSE '**어긋남 — 공고유형 정의를 고쳐야 한다**' END)
  UNION ALL SELECT 1, 9, '', format('| ⓔ 축마다 충족 + 미충족 = 전체 (어긋난 축 / 잰 축) | %s / %s | %s |',
                                    (SELECT count(*) FROM pair WHERE yes_cnt + no_cnt <> total), (SELECT count(*) FROM pair),
                                    CASE WHEN (SELECT count(*) FROM pair WHERE yes_cnt + no_cnt <> total) = 0 THEN 'OK' ELSE '**어긋남**' END)
  UNION ALL SELECT 1, 11, '', format('| ⓖ 세 갈래 합 = `notice` 행 수 (창 이전 + 운영 수집 + 상한 뒤) | %s + %s + %s = %s | %s |',
                                    (SELECT count(*) FROM notice WHERE created_at < (SELECT from_at FROM oper)),
                                    (SELECT count(*) FROM notice WHERE created_at >= (SELECT from_at FROM oper)
                                                                   AND created_at < (SELECT at FROM bound)),
                                    (SELECT count(*) FROM notice WHERE created_at >= (SELECT at FROM bound)),
                                    (SELECT count(*) FROM notice),
                                    CASE WHEN (SELECT count(*) FROM notice WHERE created_at < (SELECT from_at FROM oper))
                                            + (SELECT count(*) FROM notice WHERE created_at >= (SELECT from_at FROM oper)
                                                                             AND created_at < (SELECT at FROM bound))
                                            + (SELECT count(*) FROM notice WHERE created_at >= (SELECT at FROM bound))
                                            = (SELECT count(*) FROM notice)
                                         THEN 'OK' ELSE '**어긋남**' END)
  UNION ALL SELECT 1, 10, '', format('| ⓕ 개찰 행 합 = `opening_result` ⋈ `notice` 독립 계수 | %s = %s | %s |',
                                    (SELECT coalesce(sum(open_row), 0) FROM agg),
                                    (SELECT count(*) FROM opening_result o2 JOIN notice n2 USING (notice_number, notice_round)
                                      WHERE n2.created_at < (SELECT at FROM bound)
                                        AND o2.created_at < (SELECT at FROM bound)),
                                    CASE WHEN (SELECT coalesce(sum(open_row), 0) FROM agg)
                                            = (SELECT count(*) FROM opening_result o2 JOIN notice n2 USING (notice_number, notice_round)
                                                WHERE n2.created_at < (SELECT at FROM bound)
                                                  AND o2.created_at < (SELECT at FROM bound))
                                         THEN 'OK' ELSE '**어긋남**' END)

  -- ── ③ 칸 표(합산) ─────────────────────────────────────────────────────────
  UNION ALL SELECT 2, 0, '', ''
  UNION ALL SELECT 2, 1, '', '### 칸 표 ⓐ — 두 창 합산 기준 상위 30칸'
  UNION ALL SELECT 2, 2, '', ''
  UNION ALL SELECT 2, 3, '',
         '| # | 업무구분 | 낙찰방법명 | 공고유형 | 행 수 | 운영 창 | 추정가격 | 낙찰하한율 | 기초금액 | 마감일시 | 개찰 행 | 개찰 1순위 |'
  UNION ALL SELECT 2, 4, '', '|---:|---|---|---|---:|---:|---:|---:|---:|---:|---:|---:|'
  -- **어느 열이 상한에 묶이고 어느 열이 아닌가**(vr r4 R4-1). 아래 주의 줄은 표 뒤에 온다.
  UNION ALL
  SELECT 2, 5, lpad(rn::text, 4, '0'),
         format('| %s | %s | %s | %s | %s | %s | %s%% | %s%% | %s%% | %s%% | %s%% | %s%% |',
                rn, div, replace(method, '|', '\|'), replace(kind, '|', '\|'), cnt, cnt_oper,
                round(100.0 * est / cnt, 1), round(100.0 * floor_ / cnt, 1),
                round(100.0 * base_ / cnt, 1), round(100.0 * deadline_ / cnt, 1),
                round(100.0 * open_row / cnt, 1), round(100.0 * open_rank1 / cnt, 1))
    FROM top_all WHERE rn <= 30
  UNION ALL
  SELECT 2, 6, 'zzzz',
         format('| — | 나머지 %s칸 합 | | | %s | %s | %s%% | %s%% | %s%% | %s%% | %s%% | %s%% |',
                count(*), sum(cnt), sum(cnt_oper),
                round(100.0 * sum(est) / nullif(sum(cnt), 0), 1), round(100.0 * sum(floor_) / nullif(sum(cnt), 0), 1),
                round(100.0 * sum(base_) / nullif(sum(cnt), 0), 1), round(100.0 * sum(deadline_) / nullif(sum(cnt), 0), 1),
                round(100.0 * sum(open_row) / nullif(sum(cnt), 0), 1), round(100.0 * sum(open_rank1) / nullif(sum(cnt), 0), 1))
    FROM top_all WHERE rn > 30 HAVING count(*) > 0
  UNION ALL SELECT 2, 7, '', ''
  UNION ALL SELECT 2, 8, '', '> **상한에 묶이는 열과 그렇지 않은 열.** 「행 수」·「운영 창」·「개찰 행」은 행이 생긴 시각(`created_at`)으로 묶인다. **「추정가격」·「낙찰하한율」·「기초금액」·「마감일시」·「개찰 1순위」는 묶이지 않는다** — `notice`·`opening_result` 가 그 칸을 **제자리 갱신**하고 갱신 시각을 불변 칸으로 적지 않기 때문이다(`updated_at` 은 가변). 그 다섯 열은 **스냅숏 밖이고 다시 돌리면 움직일 수 있다**(§6).'

  -- ── ④ 칸 표(운영 창) ──────────────────────────────────────────────────────
  UNION ALL SELECT 3, 0, '', ''
  UNION ALL SELECT 3, 1, '', '### 칸 표 ⓑ — 운영 수집 창만으로 매긴 상위 30칸'
  UNION ALL SELECT 3, 2, '', ''
  UNION ALL SELECT 3, 3, '',
         '| # | 업무구분 | 낙찰방법명 | 공고유형 | 운영 창 행 수 | 합산 순위 | 추정가격 | 낙찰하한율 | 기초금액 | 마감일시 | 개찰 행 | 개찰 1순위 |'
  UNION ALL SELECT 3, 4, '', '|---:|---|---|---|---:|---:|---:|---:|---:|---:|---:|---:|'
  UNION ALL
  SELECT 3, 5, lpad(o.rn::text, 4, '0'),
         format('| %s | %s | %s | %s | %s | %s | %s%% | %s%% | %s%% | %s%% | %s%% | %s%% |',
                o.rn, o.div, replace(o.method, '|', '\|'), replace(o.kind, '|', '\|'), o.cnt,
                (SELECT a.rn FROM top_all a
                  WHERE a.div IS NOT DISTINCT FROM o.div
                    AND a.method IS NOT DISTINCT FROM o.method
                    AND a.kind IS NOT DISTINCT FROM o.kind),
                round(100.0 * o.est / o.cnt, 1), round(100.0 * o.floor_ / o.cnt, 1),
                round(100.0 * o.base_ / o.cnt, 1), round(100.0 * o.deadline_ / o.cnt, 1),
                round(100.0 * o.open_row / o.cnt, 1), round(100.0 * o.open_rank1 / o.cnt, 1))
    FROM top_oper o WHERE o.rn <= 30
  UNION ALL
  SELECT 3, 6, 'zzzz',
         format('| — | 운영 창에 행이 있는 칸 %s개 가운데 상위 30 밖 %s칸 합 | | | %s | | | | | | | |',
                (SELECT count(*) FROM top_oper), count(*), sum(cnt))
    FROM top_oper WHERE rn > 30 HAVING count(*) > 0
  UNION ALL SELECT 3, 7, '', ''
  UNION ALL SELECT 3, 8, '', '> 위 표와 같다 — % 열의 값 칸 다섯은 **스냅숏 밖**이다.'

  -- ── ⑤ 자격 축 ─────────────────────────────────────────────────────────────
  UNION ALL SELECT 4, 0, '', ''
  UNION ALL SELECT 4, 1, '', '### 자격 축 — 지금 코드가 판정하는 것과 남기는 것'
  UNION ALL SELECT 4, 2, '', ''
  UNION ALL SELECT 4, 3, '', '| 업무구분 | 면허 축(QUAL-01·03)의 공고 쪽 상태 | 행 수 | **그 업무구분 안에서의** 비율 |'
  UNION ALL SELECT 4, 4, '', '|---|---|---:|---:|'
  UNION ALL
  SELECT 4, 5, div || st, format('| %s | %s | %s | %s%% |', div, st, count(*), round(100.0 * count(*) / max(div_total), 1))
    FROM state GROUP BY div, st

  UNION ALL SELECT 5, 0, '', ''
  UNION ALL SELECT 5, 1, '', '| 축 | 원문에 값이 오는가 | 수 |'
  UNION ALL SELECT 5, 2, '', '|---|---|---:|'
  UNION ALL SELECT 5, 3, '', format('| 면허 요건(QUAL-01·03) | 요건 상세 관측 행 수 — **측정** | %s |',
                                    (SELECT count(*) FROM raw_observation WHERE source_endpoint = 'LICENSE_LIMIT_DETAIL'
                                      AND inserted_at < (SELECT at FROM bound)))
  UNION ALL SELECT 5, 4, '', format('| 면허 요건(QUAL-01·03) | 요건 헤더 행 수 / 요건 행 수 — **측정** | %s / %s |',
                                    (SELECT count(*) FROM notice_requirement WHERE created_at < (SELECT at FROM bound)),
                                    (SELECT count(*) FROM notice_requirement_row WHERE created_at < (SELECT at FROM bound)))
  UNION ALL SELECT 5, 5, '', format('| 시공능력평가금액(QUAL-11) | 가장 늦은 걷기의 원문 `cnstrtnAbltyEvlAmtList` 가 비어 있지 않은 행 — **측정** | %s |',
                                    (SELECT count(*) FROM cell WHERE has_capacity_text))
  -- 아래 둘은 **측정이 아니라 수집 계약을 읽은 결과**다(vr r1 F-6) — 그 개념의 계약 행이 없으므로
  -- 원문 키 자체가 관측에 실리지 않는다. 그래서 수 칸을 비우고 근거를 적는다.
  UNION ALL SELECT 5, 6, '', '| 지역(QUAL-08) | 수집 계약에 지역 제한 필드가 없다 — **측정 아님 · 계약을 읽은 결과** | — |'
  UNION ALL SELECT 5, 7, '', '| 수행실적(QUAL-10) | 수집 계약에 실적 필드가 없다 — **측정 아님 · 계약을 읽은 결과** | — |'

  -- ── ⑥ 정정 · 취소 · 재공고 (창별) ─────────────────────────────────────────
  UNION ALL SELECT 6, 0, '', ''
  UNION ALL SELECT 6, 1, '', '### 정정 · 취소 · 재공고 — 창별'
  UNION ALL SELECT 6, 2, '', ''
  UNION ALL SELECT 6, 3, '', '| 창 | 행 수 | 공고번호 수 | 차수 ≥ 2 인 공고번호 | `Cancelled` | `Renoticed` | `Open` | 그 밖 | `revision > 1` | 감사 행이 있는 행 |'
  UNION ALL SELECT 6, 4, '', '|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|'
  UNION ALL
  SELECT 6, 5, r.win,
         format('| %s | %s | %s | %s | %s | %s | %s | %s | %s | %s |',
                r.win, r.rows_cnt, r.numbers_cnt, coalesce(m.multi_cnt, 0),
                v.cancelled, v.renoticed, v.open_, v.other, v.rev_gt1, v.audited)
    FROM rounds r LEFT JOIN multi m ON m.win = r.win JOIN revs v ON v.win = r.win
  UNION ALL SELECT 6, 6, '', ''
  UNION ALL SELECT 6, 7, '', '> 「행 수」·「공고번호 수」·「차수 ≥ 2」·「감사 행이 있는 행」은 상한에 묶인다. **상태 네 열과 `revision > 1` 은 `notice` 의 제자리 갱신 칸이라 묶이지 않는다 — 스냅숏 밖**이다.'

  -- ── ⑦ 한계 확인 ───────────────────────────────────────────────────────────
  -- 산문이 주장하던 수를 **생성 구간 안에서** 센다(cr r2 N-3) — 다음 스냅숏에서 다시 잴 수 있게.
  UNION ALL SELECT 7, 0, '', ''
  UNION ALL SELECT 7, 1, '', '### 한계 확인 — 「충족」의 뜻과 원천 공백'
  UNION ALL SELECT 7, 2, '', ''
  UNION ALL SELECT 7, 3, '', '| 무엇 | 값 |'
  UNION ALL SELECT 7, 4, '', '|---|---|'
  UNION ALL SELECT 7, 45, '', '> 이 절의 하한율 출처·마감 칸은 `notice` 의 제자리 갱신 칸에서 나온다 — **스냅숏 밖**이다. run 계수 둘은 `started_at` 으로 묶인다.'
  UNION ALL SELECT 7, 5, '', format('| 낙찰하한율이 찬 행의 출처 어휘 수 / 가장 많은 어휘 | %s / %s |',
                                    (SELECT count(DISTINCT floor_origin) FROM cell WHERE has_floor),
                                    coalesce((SELECT floor_origin FROM cell WHERE has_floor
                                               GROUP BY floor_origin ORDER BY count(*) DESC LIMIT 1), '(없음)'))
  -- **갈래를 가를 칸이 없다는 근거**(vr r3 R3-3) — 공고 행에 run 식별자가 없고 `collection_run` 에
  -- 갈래 열이 없다. 그래서 run 쪽에서만 두 패턴이 보인다: 일일 수집 run 은 조회일이 run 날짜와
  -- 인접하고, 개찰 캠페인의 선행 목록 run 은 과거 주를 조회한다. **상한 안에는 뒤 갈래의 run 이 없다.**
  UNION ALL SELECT 7, 61, '', format('| 공고 목록 수집 run — 상한 안 / 상한 뒤 | %s / %s |',
                                    (SELECT count(*) FROM collection_run WHERE source_endpoint = 'NOTICE_LIST'
                                      AND started_at < (SELECT at FROM bound)),
                                    (SELECT count(*) FROM collection_run WHERE source_endpoint = 'NOTICE_LIST'
                                      AND started_at >= (SELECT at FROM bound)))
  UNION ALL SELECT 7, 62, '', format('| 그 run 의 조회일이 run 날짜보다 7일 이상 과거인 수 — 상한 안 / 상한 뒤 | %s / %s |',
                                    (SELECT count(*) FROM collection_run WHERE source_endpoint = 'NOTICE_LIST'
                                      AND started_at < (SELECT at FROM bound)
                                      AND reference_date < (started_at AT TIME ZONE 'Asia/Seoul')::date - 7),
                                    (SELECT count(*) FROM collection_run WHERE source_endpoint = 'NOTICE_LIST'
                                      AND started_at >= (SELECT at FROM bound)
                                      AND reference_date < (started_at AT TIME ZONE 'Asia/Seoul')::date - 7))
  UNION ALL SELECT 7, 6, '', format('| 마감일시가 빈 행 — 그 가운데 원문도 빈 행 / 원문은 있는 행 | %s — %s / %s |',
                                    (SELECT count(*) FROM cell WHERE NOT has_deadline),
                                    (SELECT count(*) FROM cell WHERE NOT has_deadline AND NOT has_close_at_text),
                                    (SELECT count(*) FROM cell WHERE NOT has_deadline AND has_close_at_text))

) t ORDER BY sec, ord, k;

COMMIT;
