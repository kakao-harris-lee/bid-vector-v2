-- M17/17B — **후보 질의를 좁히기 위한 착수 실측**(17B scope 걸음 1 의 1·2·3·6).
--
-- 재는 것: ⓐ 지금 `Sql.SELECT_OPEN_CANDIDATES` 가 내는 행 수와 그 모집단의 꼴(상태 · 마감일 ·
-- 업무구분 · 금액대) ⓑ 감시 게이트가 보는 **칸들의 충족률** ⓒ 계정 전략의 감시 축 **하나하나가**
-- 그 모집단을 얼마나 줄이는가 ⓓ 수집 유입의 기울기(개찰 캠페인의 선행 공고 유입이 이 수에 보탠
-- 몫) ⓔ 질의의 실행 계획(색인 유무).
--
-- 쓰기 0. 조달청 호출 0. **식별 정보 0** — 계정은 `account_id` 순서의 서수로만 나오고, 감시 규칙의
-- **낱말·지역명·상호는 한 칸도 출력하지 않는다**(원소 수와 맞은 건수만 센다). 금액 한계값도 내지
-- 않는다 — 그 축이 거른 건수만 센다.
--
-- ── 이 질의가 하는 것과 **하지 않는 것** ────────────────────────────────────────
--
-- 아래 ⓒ 의 축 술어는 `strategy` 커널(`WatchRules.evaluate` · `AxisOutcome.kt` · `Text.kt` ·
-- `WatchCategories.kt`)과 `adapters.persistence` 의 복원 규칙(`NoticeReconstruction.kt`)을
-- **SQL 로 옮겨 적은 근사**다. **근사라고 적는 것이 이 파일의 계약이다** — 17B 의 D-1 등식(좁힌
-- 결과 ⊆ 옛 결과이고 빠진 행이 전부 전략상 탈락)은 이 질의가 아니라 **도메인 함수 그 자체를 부르는
-- test** 가 보인다(scope D-1 · D-2). 여기 수는 「어느 축이 얼마나 줄이는가」의 **크기 감각**이고,
-- 설계 결정의 입력이지 정확성의 증거가 아니다.
--
-- 옮겨 적으면서 **갈릴 수 있다고 아는 자리**를 그대로 적어 둔다(16A1 계약 갱신 ① 의 선례):
--
--   ① **대소문자 접기가 두 벌이다.** 감시 비교는 `strategy.foldCase` — `'A'..'Z'` **만** 내리는
--      ASCII 접기다(`Locale` 참조가 아키텍처 게이트에 걸려 그렇게 짰다). 그래서 여기서도
--      `lower()` 가 아니라 `translate(…, 'A..Z', 'a..z')` 를 쓴다. `lower()` 는 비-ASCII 도
--      내리므로 **다른 집합**을 낸다.
--   ② **업무구분 코드만 접기가 다르다.** 공고 쪽 `business_category_code` 는 복원이
--      `normalizeCategoryKey`(= `trim` + **`Char::lowercaseChar` 전수**, 유니코드)를 거친 값이고,
--      그 뒤 비교가 ①의 ASCII 접기를 한 번 더 한다. 그래서 이 칸만 `lower(btrim(...))` 로 근사하고
--      나머지 세 칸(대분류 라벨 · 용역구분 · 주공종)은 trim + ASCII 접기다.
--   ③ **「공종」 조각은 `coalesce(라벨, 주공종)` 이 아니다.** 복원이 `business_category_code IS NULL`
--      이면 업무구분 **전체**를 `null` 로 접으므로(`businessCategoryOf`), 코드가 없고 라벨만 있는
--      행에서 라벨은 **쓰이지 않는다**. 반대로 코드가 있고 라벨이 **공백**이면 그 공백이 주공종을
--      **가린 채** 조립에서 빠진다(`?:` 는 `null` 에서만 넘어간다 · `joinNonBlankParts` 가 공백을
--      버린다). 아래 `t_detail`·`detail_joinable` 두 칸이 그 둘을 가른다.
--   ④ **trim 이 한 칸에만 없다.** `NoticeTitle.of`·`MainConstructionType.of`·`ServiceDivision.of`·
--      `AgencyName.of` 는 trim 하지만 `CategoryLabel` 은 **평범한 생성자**라 trim 하지 않는다.
--      공백 문자 집합은 V14·V17 의 CHECK 와 **같은 어휘**를 쓴다(새로 짓지 않는다).
--   ⑤ **예산 축은 `compareKnownVat` 다.** 출처가 `UNDECLARED` 이거나 과세 구분이 서로 다르거나
--      한쪽이 `UNKNOWN` 이면 비교가 **성립하지 않고**(`Fact.Absent`) 그 후보는 통과가 아니라
--      **`Undeterminable`**(역시 탈락)이다. 아래는 그 셋을 따로 센다.
--   ⑥ **축 순서와 three-valued 결합은 흉내 내지 않는다.** 커널은 제외 둘을 먼저 보고 첫 막힘에서
--      멈추므로 **사유**가 순서에 달렸다. 통과 집합은 순서와 무관한 논리곱이라(각 축이 필요조건)
--      아래 `all_axes` 는 그 논리곱만 센다 — 사유별 분해는 세지 않는다.
--
-- 출력은 `|` 로 가른 줄이고 첫 칸이 절 표지다. 산출물 문서의 수는 이 출력 그대로이고 손으로 옮겨
-- 적지 않는다.
BEGIN READ ONLY;

SET LOCAL statement_timeout = '180s';
SET LOCAL idle_in_transaction_session_timeout = '60s';

WITH
-- 이 트랜잭션의 기준 시각 하나(READ ONLY 라 `now()` 는 트랜잭션 시작 시각으로 고정이다).
asof AS (SELECT now() AS at),

-- 출하 질의와 **같은 두 조건**(`Sql.SELECT_OPEN_CANDIDATES`): 입찰 가능 상태 집합은
-- `isBiddable` 이 내는 `{Open, Renoticed}` 이고 마감은 반개구간(`deadline_at > now()`).
cand AS MATERIALIZED (
  SELECT n.notice_number, n.notice_round, n.deadline_at, n.created_at,
         n.business_division, n.service_division, n.main_construction_type,
         n.business_category_code, n.business_category_label,
         n.notice_title, n.demand_agency_name, n.notice_agency_name,
         n.base_amount_won, n.base_amount_vat, n.base_amount_provenance
    FROM notice n
   WHERE n.status IN ('Open', 'Renoticed')
     AND n.deadline_at > (SELECT at FROM asof)
),

-- 복원 규칙대로 **한 번만** 정규화한다(위 ③④). 공백 문자 클래스는 V17 CHECK 와 같은 어휘다.
norm AS MATERIALIZED (
  SELECT c.*,
         nullif(regexp_replace(c.notice_title,
           '^[\u0009-\u000D\u001C-\u001F    -     　]+|[\u0009-\u000D\u001C-\u001F    -     　]+$',
           '', 'g'), '') AS t_title,
         nullif(regexp_replace(c.main_construction_type,
           '^[\u0009-\u000D\u001C-\u001F    -     　]+|[\u0009-\u000D\u001C-\u001F    -     　]+$',
           '', 'g'), '') AS t_mct,
         nullif(regexp_replace(c.service_division,
           '^[\u0009-\u000D\u001C-\u001F    -     　]+|[\u0009-\u000D\u001C-\u001F    -     　]+$',
           '', 'g'), '') AS t_svc,
         nullif(regexp_replace(c.demand_agency_name,
           '^[\u0009-\u000D\u001C-\u001F    -     　]+|[\u0009-\u000D\u001C-\u001F    -     　]+$',
           '', 'g'), '') AS t_dagency,
         nullif(regexp_replace(c.notice_agency_name,
           '^[\u0009-\u000D\u001C-\u001F    -     　]+|[\u0009-\u000D\u001C-\u001F    -     　]+$',
           '', 'g'), '') AS t_nagency,
         -- ③ — 코드가 없으면 라벨은 쓰이지 않는다. 라벨은 trim 하지 않는다(④).
         CASE WHEN c.business_category_code IS NOT NULL THEN c.business_category_label END AS t_label_raw,
         -- ② — 코드 칸만 유니코드 접기(복원이 이미 한 일).
         nullif(lower(regexp_replace(c.business_category_code,
           '^[\u0009-\u000D\u001C-\u001F    -     　]+|[\u0009-\u000D\u001C-\u001F    -     　]+$',
           '', 'g')), '') AS t_code
    FROM cand c
),

-- 감시 커널이 실제로 보는 **세 입력**(`WatchSubject`)의 조립.
asm AS MATERIALIZED (
  SELECT m.*,
         coalesce(m.t_label_raw, m.t_mct) AS t_detail,
         -- 조립에 실제로 실리는 조각(공백은 버려진다 — ③ 둘째 문장)
         nullif(regexp_replace(coalesce(m.t_label_raw, m.t_mct),
           '^[\u0009-\u000D\u001C-\u001F    -     　]+|[\u0009-\u000D\u001C-\u001F    -     　]+$',
           '', 'g'), '') AS detail_probe
    FROM norm m
),
subj AS MATERIALIZED (
  SELECT a.notice_number, a.notice_round, a.deadline_at, a.created_at,
         a.business_division, a.t_svc, a.t_mct, a.t_code, a.t_title, a.t_detail,
         a.t_label_raw, a.t_dagency, a.t_nagency,
         a.business_category_code AS raw_code, a.service_division AS raw_svc,
         a.main_construction_type AS raw_mct,
         a.base_amount_won, a.base_amount_vat, a.base_amount_provenance,
         -- keywordText = 공고명 + 공종
         array_to_string(ARRAY(SELECT p FROM unnest(ARRAY[a.t_title,
                                CASE WHEN a.detail_probe IS NOT NULL THEN a.t_detail END]) AS p
                                WHERE p IS NOT NULL), ' ') AS kw_text,
         -- fullText = 그 둘 + 수요기관명 + 공고기관명
         array_to_string(ARRAY(SELECT p FROM unnest(ARRAY[a.t_title,
                                CASE WHEN a.detail_probe IS NOT NULL THEN a.t_detail END,
                                a.t_dagency, a.t_nagency]) AS p
                                WHERE p IS NOT NULL), ' ') AS full_text,
         -- categories = 네 칸에서 비어 있지 않은 것(assembleWatchCategories)
         ARRAY(SELECT DISTINCT x FROM unnest(ARRAY[a.business_division, a.t_svc, a.t_code, a.t_mct]) AS x
                WHERE x IS NOT NULL AND x <> '') AS cats
    FROM asm a
),

-- 계정 전략 — **서수와 원소 수만** 밖으로 낸다. 낱말은 비교에만 쓰고 출력하지 않는다.
strat AS MATERIALIZED (
  SELECT row_number() OVER (ORDER BY s.account_id) AS acct_no,
         s.revision,
         ARRAY(SELECT translate(regexp_replace(t,
                 '^[\u0009-\u000D\u001C-\u001F    -     　]+|[\u0009-\u000D\u001C-\u001F    -     　]+$',
                 '', 'g'), 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz')
                FROM unnest(s.focus_categories) AS t) AS f_cat,
         -- **가장 순진한 옮겨 적기** — 운영자가 적은 낱말을 칸에 그대로 맞댄다(trim·접기 0).
         -- 「정규화가 어긋나 행이 조용히 빠진다」(scope D-2 · 16A 계약 갱신 ①)가 **몇 행인가**를
         -- 재기 위한 비교군이다. 설계안이 아니다.
         s.focus_categories AS f_cat_raw,
         ARRAY(SELECT translate(t, 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz')
                FROM unnest(s.focus_region_terms) AS t) AS f_reg,
         ARRAY(SELECT translate(t, 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz')
                FROM unnest(s.exclude_region_terms) AS t) AS x_reg,
         ARRAY(SELECT translate(t, 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz')
                FROM unnest(s.required_keyword_terms) AS t) AS r_kw,
         ARRAY(SELECT translate(t, 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz')
                FROM unnest(s.exclude_keyword_terms) AS t) AS x_kw,
         s.min_budget_won, s.min_budget_vat, s.min_budget_provenance,
         s.max_budget_won, s.max_budget_vat, s.max_budget_provenance,
         s.candidate_limit
    FROM operator_strategy s
),

-- 축 하나하나의 판정 — 각 축은 **설정돼 있지 않으면 통과**(`AxisOutcome.NotConfigured`).
pair AS MATERIALIZED (
  SELECT st.acct_no,
         -- 카테고리: 완전일치(trim + 접기 양쪽)
         (cardinality(st.f_cat) = 0
          OR EXISTS (SELECT 1 FROM unnest(sj.cats) AS c
                      WHERE translate(regexp_replace(c,
                              '^[\u0009-\u000D\u001C-\u001F    -     　]+|[\u0009-\u000D\u001C-\u001F    -     　]+$',
                              '', 'g'), 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz')
                            = ANY (st.f_cat))) AS pass_cat,
         -- 지역 포함: fullText 부분문자열
         (cardinality(st.f_reg) = 0
          OR EXISTS (SELECT 1 FROM unnest(st.f_reg) AS t
                      WHERE position(t IN translate(sj.full_text,
                              'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz')) > 0)) AS pass_freg,
         -- 지역 제외: 하나라도 맞으면 탈락
         (cardinality(st.x_reg) = 0
          OR NOT EXISTS (SELECT 1 FROM unnest(st.x_reg) AS t
                          WHERE position(t IN translate(sj.full_text,
                                  'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz')) > 0)) AS pass_xreg,
         -- 필수 키워드: keywordText 부분문자열
         (cardinality(st.r_kw) = 0
          OR EXISTS (SELECT 1 FROM unnest(st.r_kw) AS t
                      WHERE position(t IN translate(sj.kw_text,
                              'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz')) > 0)) AS pass_rkw,
         -- 제외 키워드
         (cardinality(st.x_kw) = 0
          OR NOT EXISTS (SELECT 1 FROM unnest(st.x_kw) AS t
                          WHERE position(t IN translate(sj.kw_text,
                                  'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz')) > 0)) AS pass_xkw,
         -- 예산 축(⑤) — 한계가 둘 다 없으면 통과. 있으면 비교가 **성립해야** 하고 범위 안이어야 한다.
         -- 경계 포함성은 정책 슬롯(`BudgetBoundInclusivity`)이고 기본이 Inclusive 라 `>=`·`<=` 로 근사한다.
         (CASE
            WHEN st.min_budget_won IS NULL AND st.max_budget_won IS NULL THEN true
            WHEN sj.base_amount_won IS NULL THEN false
            WHEN sj.base_amount_provenance IS NULL OR sj.base_amount_provenance = 'UNDECLARED' THEN false
            WHEN sj.base_amount_vat IS NULL OR sj.base_amount_vat = 'UNKNOWN' THEN false
            WHEN st.min_budget_won IS NOT NULL
                 AND (st.min_budget_provenance = 'UNDECLARED' OR st.min_budget_vat <> sj.base_amount_vat
                      OR st.min_budget_vat = 'UNKNOWN') THEN false
            WHEN st.max_budget_won IS NOT NULL
                 AND (st.max_budget_provenance = 'UNDECLARED' OR st.max_budget_vat <> sj.base_amount_vat
                      OR st.max_budget_vat = 'UNKNOWN') THEN false
            ELSE coalesce(sj.base_amount_won >= st.min_budget_won, true)
                 AND coalesce(sj.base_amount_won <= st.max_budget_won, true)
          END) AS pass_budget,
         -- **조각 단위 갈음**(위 `G.terms_with_separator` 의 근거를 실데이터에서 재는 자리).
         -- 조립 텍스트를 만들지 않고 **조각 각각**에 낱말을 맞댄다. 조각 목록은 넉넉히 둔다
         -- (라벨과 주공종을 **둘 다** 본다 — 포함 축에서 넉넉한 쪽은 무해하다, scope D-2).
         -- 구분자를 담은 낱말이 0 이면 아래 둘은 위 `pass_rkw`·`pass_freg` 와 **같아야** 한다.
         (cardinality(st.r_kw) = 0
          OR EXISTS (SELECT 1 FROM unnest(st.r_kw) AS t, unnest(ARRAY[sj.t_title, sj.t_label_raw, sj.t_mct]) AS p
                      WHERE p IS NOT NULL
                        AND position(t IN translate(p, 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz')) > 0))
           AS partwise_rkw,
         (cardinality(st.f_reg) = 0
          OR EXISTS (SELECT 1 FROM unnest(st.f_reg) AS t,
                            unnest(ARRAY[sj.t_title, sj.t_label_raw, sj.t_mct, sj.t_dagency, sj.t_nagency]) AS p
                      WHERE p IS NOT NULL
                        AND position(t IN translate(p, 'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz')) > 0))
           AS partwise_freg,
         -- **넉넉한 쪽으로 증명되는 꼴**(scope D-2 의 「넓게 잡는 것은 무해하다」를 실제로 쓰는 자리).
         -- 도메인이 칸에 하는 일은 셋뿐이다 — 항등 · **양끝 깎기**(trim) · **글자 단위 접기**(길이
         -- 보존). 그러므로 도메인이 비교하는 값 `fold(trim(칸))` 은 언제나 `foldAll(칸)` 의
         -- **부분문자열**이고(깎기는 끝 글자만 없앤다 · 접기는 자리를 지킨다), 「도메인에서 같다」는
         -- 「SQL 에서 부분문자열이다」를 **함의**한다. 그래서 trim 의 공백 어휘도, 접기가 ASCII 냐
         -- 유니코드냐도 SQL 에 옮길 필요가 없다 — **적어도 그만큼 접고**(여기서 `lower` 다음
         -- `translate`) 부분문자열만 보면 된다. 뒤에 정밀 판정(도메인)이 그대로 남으므로 넉넉한
         -- 쪽으로 틀리는 것은 무해하다. 여기서 재는 것은 그 넉넉함이 **얼마나 덜 거르는가**다.
         (cardinality(st.f_cat) = 0
          OR EXISTS (SELECT 1 FROM unnest(st.f_cat) AS t,
                            unnest(ARRAY[sj.business_division, sj.t_svc, sj.t_code, sj.t_mct]) AS c
                      WHERE c IS NOT NULL
                        AND position(t IN translate(lower(c),
                              'ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'abcdefghijklmnopqrstuvwxyz')) > 0))
           AS wider_cat,
         (cardinality(st.f_cat_raw) = 0
          OR EXISTS (SELECT 1 FROM unnest(ARRAY[sj.business_division, sj.raw_svc, sj.raw_code, sj.raw_mct]) AS c
                      WHERE c = ANY (st.f_cat_raw))) AS naive_cat
    FROM strat st CROSS JOIN subj sj
)

-- ── A. 기준 시각과 모집단 ──────────────────────────────────────────────────────
SELECT 'A.asof'   AS k, to_char((SELECT at FROM asof) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI:SS') AS v, '' AS w
UNION ALL SELECT 'A.notice_rows', count(*)::text, '' FROM notice
UNION ALL SELECT 'A.deadline_null', count(*)::text, '' FROM notice WHERE deadline_at IS NULL
UNION ALL SELECT 'A.candidates', count(*)::text, '후보 = 출하 질의가 내는 행 수' FROM cand
UNION ALL SELECT 'A.status.' || status,
                 count(*)::text,
                 count(*) FILTER (WHERE deadline_at > (SELECT at FROM asof))::text || ' 마감 전'
            FROM notice GROUP BY status
UNION ALL SELECT 'A.max_created', to_char(max(created_at) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI'), '' FROM notice

-- ── B. 마감일 분포(후보만) ────────────────────────────────────────────────────
UNION ALL SELECT 'B.deadline_bucket.' || c.label, c.n::text,
                 round(100.0 * c.cum / nullif((SELECT count(*) FROM cand), 0), 1)::text || '% 누적'
  FROM (
    SELECT b.label, b.n, sum(b.n) OVER (ORDER BY b.label) AS cum
      FROM (
        SELECT CASE
                 WHEN deadline_at < (SELECT at FROM asof) + interval '1 day'   THEN '00_1d'
                 WHEN deadline_at < (SELECT at FROM asof) + interval '3 days'  THEN '01_3d'
                 WHEN deadline_at < (SELECT at FROM asof) + interval '7 days'  THEN '02_7d'
                 WHEN deadline_at < (SELECT at FROM asof) + interval '14 days' THEN '03_14d'
                 WHEN deadline_at < (SELECT at FROM asof) + interval '30 days' THEN '04_30d'
                 WHEN deadline_at < (SELECT at FROM asof) + interval '60 days' THEN '05_60d'
                 WHEN deadline_at < (SELECT at FROM asof) + interval '90 days' THEN '06_90d'
                 WHEN deadline_at < (SELECT at FROM asof) + interval '180 days' THEN '07_180d'
                 WHEN deadline_at < (SELECT at FROM asof) + interval '365 days' THEN '08_365d'
                 ELSE '09_over365d' END AS label,
               count(*) AS n
          FROM cand GROUP BY 1
      ) b
  ) c

-- ── C. 업무 구분 축(후보만) ───────────────────────────────────────────────────
UNION ALL SELECT 'C.business_division.' || coalesce(business_division, '(null)'), count(*)::text, '' FROM cand GROUP BY 1
UNION ALL SELECT 'C.service_division_present', count(*)::text, '' FROM subj WHERE t_svc IS NOT NULL
UNION ALL SELECT 'C.main_construction_present', count(*)::text, '' FROM subj WHERE t_mct IS NOT NULL
UNION ALL SELECT 'C.category_code_present', count(*)::text, '' FROM subj WHERE t_code IS NOT NULL
UNION ALL SELECT 'C.cats_empty', count(*)::text, '관심 업종 집합이 빈 후보 — 카테고리 축이 걸리면 전건 탈락'
            FROM subj WHERE cardinality(cats) = 0
UNION ALL SELECT 'C.cats_size.' || cardinality(cats)::text, count(*)::text, '' FROM subj GROUP BY 1
-- 정규화 노출도 — 칸의 저장 꼴이 도메인 정규형과 **이미 다른** 행이 몇인가.
-- ⓐ 업무구분 코드는 복원이 `normalizeCategoryKey`(trim + 유니코드 소문자화)를 거치므로, 저장 꼴이
--   그와 다르면 SQL 의 **정확 일치**는 그 행을 잃는다(`OPEN-4B8-CATEGORY-BACKFILL` 의 노출도).
-- ⓑ 나머지 두 칸은 복원이 trim 하므로, 양끝에 공백이 있는 행에서 같은 일이 생긴다.
UNION ALL SELECT 'C.code_not_normalized', count(*)::text,
                 '코드의 저장 꼴 ≠ 도메인 정규형 — 정확 일치 push-down 이 잃는 행'
            FROM cand WHERE business_category_code IS NOT NULL
              AND business_category_code <> lower(btrim(business_category_code))
UNION ALL SELECT 'C.svc_needs_trim', count(*)::text, ''
            FROM cand WHERE service_division IS NOT NULL AND service_division <> btrim(service_division)
UNION ALL SELECT 'C.mct_needs_trim', count(*)::text, ''
            FROM cand WHERE main_construction_type IS NOT NULL
              AND main_construction_type <> btrim(main_construction_type)
UNION ALL SELECT 'C.title_needs_trim', count(*)::text, ''
            FROM cand WHERE notice_title IS NOT NULL AND notice_title <> btrim(notice_title)

-- ── D. 금액대와 예산 비교 가능성(후보만) ──────────────────────────────────────
UNION ALL SELECT 'D.base_amount.' || CASE
             WHEN base_amount_won IS NULL THEN '00_null'
             WHEN base_amount_won <  50000000 THEN '01_lt50m'
             WHEN base_amount_won < 100000000 THEN '02_lt100m'
             WHEN base_amount_won < 500000000 THEN '03_lt500m'
             WHEN base_amount_won < 1000000000 THEN '04_lt1b'
             WHEN base_amount_won < 5000000000 THEN '05_lt5b'
             ELSE '06_ge5b' END, count(*)::text, '' FROM cand GROUP BY 1
UNION ALL SELECT 'D.base_vat.' || coalesce(base_amount_vat, '(null)'), count(*)::text, '' FROM cand GROUP BY 1
UNION ALL SELECT 'D.base_provenance.' || coalesce(base_amount_provenance, '(null)'), count(*)::text, '' FROM cand GROUP BY 1
UNION ALL SELECT 'D.budget_comparable', count(*)::text, '출처 선언 + 과세 구분 known — 예산 축이 걸릴 때 비교가 성립하는 후보'
            FROM cand WHERE base_amount_won IS NOT NULL
              AND base_amount_provenance IS NOT NULL AND base_amount_provenance <> 'UNDECLARED'
              AND base_amount_vat IS NOT NULL AND base_amount_vat <> 'UNKNOWN'

-- ── E. 감시 칸 충족률(후보만) ─────────────────────────────────────────────────
UNION ALL SELECT 'E.title_present', count(*)::text, '' FROM subj WHERE t_title IS NOT NULL
UNION ALL SELECT 'E.detail_present', count(*)::text, '' FROM subj WHERE t_detail IS NOT NULL
UNION ALL SELECT 'E.kw_text_empty', count(*)::text, '키워드 텍스트가 빈 후보 — 필수 키워드가 걸리면 전건 탈락'
            FROM subj WHERE kw_text = ''
UNION ALL SELECT 'E.full_text_empty', count(*)::text, '' FROM subj WHERE full_text = ''
UNION ALL SELECT 'E.agency_present', count(*)::text, '' FROM asm WHERE t_dagency IS NOT NULL OR t_nagency IS NOT NULL
-- ③ 의 두 함정이 실제로 있는 행 수(없으면 0 이고, 0 도 사실이다)
UNION ALL SELECT 'E.trap_label_without_code', count(*)::text, '라벨만 있고 코드가 없다 — 복원이 라벨을 버린다'
            FROM cand WHERE business_category_code IS NULL AND business_category_label IS NOT NULL
UNION ALL SELECT 'E.trap_blank_label_shadows_mct', count(*)::text, '공백 라벨이 주공종을 가린다'
            FROM asm WHERE t_label_raw IS NOT NULL AND detail_probe IS NULL AND t_mct IS NOT NULL

-- ── F. 수집 유입(후보의 created_at, 최근 14 일) ───────────────────────────────
UNION ALL SELECT 'F.cand_created.' || to_char(created_at AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD'),
                 count(*)::text, '' FROM cand
           WHERE created_at >= (SELECT at FROM asof) - interval '14 days' GROUP BY 1
UNION ALL SELECT 'F.all_created.' || to_char(created_at AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD'),
                 count(*)::text,
                 count(*) FILTER (WHERE deadline_at > (SELECT at FROM asof))::text || ' 후보'
            FROM notice
           WHERE created_at >= (SELECT at FROM asof) - interval '14 days' GROUP BY 1
-- 개찰 캠페인 창(17F 가 적은 시각 이후 적재)의 몫 — 마감이 지난 행은 질의가 이미 거른다
UNION ALL SELECT 'F.campaign_rows', count(*)::text,
                 count(*) FILTER (WHERE deadline_at > (SELECT at FROM asof))::text || ' 후보'
            FROM notice WHERE created_at >= timestamptz '2026-12-02 00:00:00+09'

-- ── G. 계정 전략의 축별 감소량(서수와 수만) ───────────────────────────────────
UNION ALL SELECT 'G.accounts', count(*)::text, '' FROM strat
UNION ALL SELECT 'G.axis_terms.' || acct_no::text,
                 cardinality(f_cat)::text || '/' || cardinality(f_reg)::text || '/' ||
                 cardinality(x_reg)::text || '/' || cardinality(r_kw)::text || '/' || cardinality(x_kw)::text,
                 'focusCat/focusReg/exclReg/reqKw/exclKw · budget=' ||
                 CASE WHEN min_budget_won IS NULL AND max_budget_won IS NULL THEN 'none'
                      ELSE (CASE WHEN min_budget_won IS NULL THEN '-' ELSE 'min' END) || '+' ||
                           (CASE WHEN max_budget_won IS NULL THEN '-' ELSE 'max' END) END ||
                 ' · revision=' || revision::text ||
                 ' · candidateLimit=' || coalesce(candidate_limit::text, '(null)')
            FROM strat
-- **구분자를 담은 낱말이 몇인가.** 조립 텍스트는 조각을 `" "`(U+0020) 하나로 잇고, 조각은
-- 공백을 양끝에서 떼인다. 그러므로 **구분자를 담지 않은 낱말**은 조립 텍스트의 어느 위치에서
-- 맞든 그 맞음이 **조각 하나 안에** 들어 있다(경계를 넘으면 그 낱말이 구분자를 담아야 한다).
-- 그 낱말에 한해 「조립 텍스트에 맞는가」와 「어느 조각에 맞는가」가 **같은 물음**이라, 조립
-- 규칙을 SQL 에 옮기지 않고도 축을 질의로 내릴 수 있다. 구분자를 담은 낱말은 그 갈음이 서지
-- 않으므로 설계가 그 축을 내리지 못한다 — **그 낱말이 몇인지가 설계의 입력**이다.
-- `StrategyValidation` 은 낱말의 공백을 떼지도, 구분자를 금하지도 않는다(비어 있지만 않으면 된다).
UNION ALL SELECT 'G.terms_with_separator.' || acct_no::text,
                 (SELECT count(*) FROM unnest(f_cat) AS t WHERE position(' ' IN t) > 0)::text || '/' ||
                 (SELECT count(*) FROM unnest(f_reg) AS t WHERE position(' ' IN t) > 0)::text || '/' ||
                 (SELECT count(*) FROM unnest(x_reg) AS t WHERE position(' ' IN t) > 0)::text || '/' ||
                 (SELECT count(*) FROM unnest(r_kw) AS t WHERE position(' ' IN t) > 0)::text || '/' ||
                 (SELECT count(*) FROM unnest(x_kw) AS t WHERE position(' ' IN t) > 0)::text,
                 '구분자(U+0020)를 담은 낱말 수(같은 순서) — 0 이면 그 축은 조각 단위로 갈음된다'
            FROM strat
UNION ALL SELECT 'G.axis_pass.' || acct_no::text,
                 count(*) FILTER (WHERE pass_cat)::text || '/' ||
                 count(*) FILTER (WHERE pass_freg)::text || '/' ||
                 count(*) FILTER (WHERE pass_xreg)::text || '/' ||
                 count(*) FILTER (WHERE pass_rkw)::text || '/' ||
                 count(*) FILTER (WHERE pass_xkw)::text || '/' ||
                 count(*) FILTER (WHERE pass_budget)::text,
                 '축 하나만 걸었을 때 남는 후보 수(같은 순서) · 전체 후보 ' || count(*)::text
            FROM pair GROUP BY acct_no
UNION ALL SELECT 'G.partwise_vs_joined.' || acct_no::text,
                 count(*) FILTER (WHERE partwise_rkw)::text || '/' ||
                 count(*) FILTER (WHERE partwise_freg)::text,
                 '조각 단위 갈음(필수 키워드/지역 포함) — 구분자 담은 낱말이 0 이면 G.axis_pass 의 4·2 번째와 같아야 한다'
            FROM pair GROUP BY acct_no
UNION ALL SELECT 'G.wider_cat.' || acct_no::text,
                 count(*) FILTER (WHERE wider_cat)::text,
                 '넉넉한 쪽 카테고리 술어가 남기는 후보 — G.axis_pass 첫째(정확 일치)의 상계여야 한다'
            FROM pair GROUP BY acct_no
UNION ALL SELECT 'G.wider_cat_contains.' || acct_no::text,
                 count(*) FILTER (WHERE pass_cat AND NOT wider_cat)::text,
                 '정확 일치는 통과인데 넉넉한 술어가 떨군 후보 — **0 이어야 한다**(0 이 아니면 함의가 깨졌다)'
            FROM pair GROUP BY acct_no
UNION ALL SELECT 'G.naive_cat_loss.' || acct_no::text,
                 count(*) FILTER (WHERE pass_cat AND NOT naive_cat)::text,
                 '순진한 옮겨 적기가 **조용히 잃는** 후보 수(정확 일치는 통과인데 그 술어는 떨군다)'
            FROM pair GROUP BY acct_no
UNION ALL SELECT 'G.all_axes.' || acct_no::text,
                 count(*) FILTER (WHERE pass_cat AND pass_freg AND pass_xreg
                                    AND pass_rkw AND pass_xkw AND pass_budget)::text,
                 '여섯 축 논리곱 — 감시 통과의 근사(면허 축은 이 질의 밖)'
            FROM pair GROUP BY acct_no
ORDER BY 1;

-- ── H. 실행 계획(색인 유무) ───────────────────────────────────────────────────
-- 출하 질의와 **같은 모양**이다(상한은 `cap + 1` 이라 리터럴 하나를 둔다 — 지금 운영 상한 20000).
EXPLAIN
SELECT notice_number, notice_round, deadline_at
  FROM notice
 WHERE status = ANY (ARRAY['Open', 'Renoticed'])
   AND deadline_at > now()
 ORDER BY deadline_at ASC, notice_number ASC, notice_round ASC
 LIMIT 20001;

COMMIT;
