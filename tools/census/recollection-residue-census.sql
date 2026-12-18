-- M18 종결 뒤 — **재수집이 남긴 것**을 잰다(완료 조건 5 · 7 · `OPEN-18C-STORED-CANCELLED-ROUNDS` ·
-- `OPEN-18D-STALE-ROWS-WITHOUT-FACTS`). 재는 것 둘:
--
--   ① 열린 후보 가운데 **가장 늦은 원문의 공고 종류가 취소공고인 행** — 몇이고, 유효 차수인가, 사실 칸이
--      생긴 뒤의 공고 목록 쓰기가 닿았는가, 마감이 언제 지나는가(§R5). 형제 질의
--      `effective-round-cancel-census.sql` 의 `D.value.ntceKindNm` 취소 값과 **같은 모집단 · 같은 승자
--      규칙**이고, 그 줄이 수 하나로 접은 것을 축으로 편다.
--   ② **유효 차수의 열린 후보** 가운데 공고 사실이 관측된 행과 아닌 행, 그리고 관측된 행에서 다섯 칸이
--      얼마나 찼는가(§R7).
--
-- 쓰기 0. 조달청 호출 0. **식별 정보 0** — 내보내는 것은 수와 날짜뿐이다(공고번호 · 공고명 · 기관명 ·
-- 관측 키는 한 칸도 나오지 않는다).
--
-- 이름을 적는 자리는 형제 질의와 같은 둘(`source_endpoint = 'NOTICE_LIST'` · 식별자 키 둘)에 **하나가
-- 더 있다**: 공고 종류의 원문 키와 그 취소 값이다. 18C 가 그 키를 필드 계약에 등재했으므로
-- (`procurement/…/CollectionPolicy.kt` 의 `ntceKindNm` · `NoticeKind.CANCELLED` 의 「취소공고」) 이제 그
-- 이름은 기억이 아니라 계약이다. 등재 전에 들어온 원문은 투영(`payload_fields`)에 그 칸이 없어서 본문을
-- 읽는다. 값은 앞뒤 **스페이스**를 걷고 라벨과 맞댄다 — 출하(`noticeKindObservationOf`)의 `String.trim()` 은
-- 그보다 넓은 유니코드 공백류를 걷으므로 이 질의는 그만큼 좁다(18C 의 C0 은 그 키의 서로 다른 값을 넷으로 쟀다 —
-- 그 창에는 공백 변형이 없었다).
--
-- 「재수집이 닿았는가」는 **시각으로 재지 않는다.** 재는 것은 그 행의 관측 표지다 — 표지는 V34 뒤에 공고 목록
-- 갈래의 쓰기가 한 번이라도 서야 참이 되고 그 뒤로 내려가지 않는다. 그 쓰기가 닿은 취소 원문의 행은 상태가
-- 취소로 옮겨 가므로, 「표지가 참인데도 열림으로 남은 취소공고」가 0 이 아니면 그것이 어긋남이다. 기준 시각을
-- 데이터에서 뽑는 길(표지가 참인 행에 붙은 관측의 가장 이른 시각)은 쓰지 않는다 — 그 행이 뒤에 다시 갱신되면
-- 그 시각이 뒤로 밀려 조용히 덜 센다. 걷기 시각은 가장 늦은 것 하나만 날것으로 낸다(§R5 의 끝 줄).
--
-- 후보 모집단 · 유효 차수 · 승자 규칙 · 마스킹 전 행 · 본문을 고른 행에만 붙이는 것은 전부 형제 질의의
-- 것 그대로다(사유는 그 파일의 머리말). 그 거르기가 버린 것도 형제처럼 따로 센다 — 판독되지 않은 원문과
-- 미마스킹 원문이 없는 후보가 0 이 아니면 §R5 의 수는 하한이다.
--
-- 돌리는 법(운영은 **팀장**이 돈다):
--   bash tools/census/run-readonly.sh tools/census/recollection-residue-census.sql

BEGIN READ ONLY;

SET LOCAL statement_timeout = '180s';
SET LOCAL idle_in_transaction_session_timeout = '60s';

WITH
asof AS (SELECT now() AS at),

cand AS MATERIALIZED (
  SELECT n.notice_number, n.notice_round, n.deadline_at, n.business_division,
         n.observation_key AS row_key,
         n.notice_facts_observed, n.construction_site_region, n.award_method_name,
         n.briefing_at, n.briefing_place, n.notice_detail_url
    FROM notice n
   WHERE n.status IN ('Open', 'Renoticed')
     AND n.deadline_at > (SELECT at FROM asof)
),
top_all AS MATERIALIZED (
  SELECT notice_number, max(notice_round) AS top_round FROM notice GROUP BY notice_number
),
cand_flagged AS MATERIALIZED (
  SELECT c.*, (c.notice_round = ta.top_round) AS is_top_collected
    FROM cand c
    JOIN top_all ta ON ta.notice_number = c.notice_number
),
eff AS MATERIALIZED (
  SELECT * FROM cand_flagged WHERE is_top_collected
),

raw_list AS MATERIALIZED (
  SELECT r.observation_key, r.observed_at, r.inserted_at,
         r.payload_fields ->> 'bidNtceNo'  AS no,
         r.payload_fields ->> 'bidNtceOrd' AS ord
    FROM raw_observation r
   WHERE r.source_endpoint = 'NOTICE_LIST'
     AND r.pii_masked_at IS NULL
),
p1 AS MATERIALIZED (
  SELECT DISTINCT ON (u.no, u.ord)
         u.observation_key, u.observed_at,
         c.is_top_collected, c.deadline_at, c.notice_facts_observed,
         (c.row_key = u.observation_key) AS row_from_latest_walk
    FROM raw_list u
    JOIN cand_flagged c ON c.notice_number = u.no AND c.notice_round = u.ord
   ORDER BY u.no, u.ord, u.observed_at DESC, u.inserted_at ASC, u.observation_key ASC
),
p1_doc AS MATERIALIZED (
  SELECT p.observed_at, p.is_top_collected, p.deadline_at, p.row_from_latest_walk, p.notice_facts_observed,
         CASE WHEN pg_input_is_valid(r.payload, 'jsonb') THEN r.payload::jsonb END AS doc
    FROM p1 p
    JOIN raw_observation r USING (observation_key)
),
cancel_open AS MATERIALIZED (
  SELECT d.observed_at, d.is_top_collected, d.deadline_at, d.row_from_latest_walk, d.notice_facts_observed,
         CASE WHEN d.deadline_at <= (SELECT at FROM asof) + interval '7 days'  THEN '07일 안'
              WHEN d.deadline_at <= (SELECT at FROM asof) + interval '30 days' THEN '30일 안'
              ELSE '30일 뒤' END AS deadline_bucket
    FROM p1_doc d
   WHERE jsonb_typeof(d.doc) = 'object'
     AND btrim(d.doc ->> 'ntceKindNm') = '취소공고'
),
unobserved AS MATERIALIZED (
  SELECT e.deadline_at,
         CASE WHEN e.deadline_at <= (SELECT at FROM asof) + interval '7 days'  THEN '07일 안'
              WHEN e.deadline_at <= (SELECT at FROM asof) + interval '30 days' THEN '30일 안'
              ELSE '30일 뒤' END AS deadline_bucket,
         (e.construction_site_region IS NOT NULL OR e.award_method_name IS NOT NULL
          OR e.briefing_at IS NOT NULL OR e.briefing_place IS NOT NULL
          OR e.notice_detail_url IS NOT NULL) AS carries_value
    FROM eff e
   WHERE NOT e.notice_facts_observed
),
filled AS (
  SELECT count(*)                                                       AS observed_rows,
         count(*) FILTER (WHERE construction_site_region IS NOT NULL)   AS region,
         count(*) FILTER (WHERE award_method_name IS NOT NULL)          AS award_method,
         count(*) FILTER (WHERE briefing_at IS NOT NULL)                AS briefing_at,
         count(*) FILTER (WHERE briefing_place IS NOT NULL)             AS briefing_place,
         count(*) FILTER (WHERE notice_detail_url IS NOT NULL)          AS detail_url
    FROM eff
   WHERE notice_facts_observed
)

SELECT 'R.asof' AS k,
       to_char((SELECT at FROM asof) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI:SS') AS v,
       '질의 실행 시각(KST)' AS w

-- ── R5. 열린 후보에 남은 취소공고 ───────────────────────────────────────────────
UNION ALL SELECT 'R5.cancel_open', count(*)::text,
                 '열린 후보 가운데 가장 늦은 원문의 공고 종류가 취소공고인 행'
            FROM cancel_open
UNION ALL SELECT 'R5.cancel_open_top', count(*)::text,
                 '그 가운데 수집된 최고 차수 — 제안 목록과 평가 run 에 실제로 서는 행'
            FROM cancel_open WHERE is_top_collected
UNION ALL SELECT 'R5.cancel_open_facts_observed', count(*)::text,
                 '그 가운데 관측 표지가 참인 행 — 0 이 아니면 V34 뒤의 공고 목록 쓰기가 닿았는데도 열림으로 남았다'
            FROM cancel_open WHERE notice_facts_observed
UNION ALL SELECT 'R5.cancel_open_row_from_latest_walk', count(*)::text,
                 '그 가운데 공고 행이 바로 그 취소 원문에서 선 행 — 같은 관측으로는 상태를 못 바꾼다(상태 가드)'
            FROM cancel_open WHERE row_from_latest_walk
UNION ALL SELECT 'R5.cancel_open_deadline.' || deadline_bucket, count(*)::text,
                 '마감까지 남은 기간 — 그 행은 마감이 지나며 후보에서 빠진다'
            FROM cancel_open GROUP BY deadline_bucket
UNION ALL SELECT 'R5.cancel_open_last_deadline',
                 coalesce(to_char(max(deadline_at) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD'), '(없음)'),
                 '마지막 행의 마감일(KST)'
            FROM cancel_open
UNION ALL SELECT 'R5.cancel_open_latest_walk',
                 coalesce(to_char(max(observed_at) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI'), '(없음)'),
                 '그 행들이 마지막으로 걷힌 시각 가운데 가장 늦은 것(KST)'
            FROM cancel_open
UNION ALL SELECT 'R5.pop_unreadable', count(*)::text,
                 '후보의 가장 늦은 원문 가운데 JSON 객체로 판독되지 않은 행 — 공고 종류를 보지 못했다'
            FROM p1_doc WHERE doc IS NULL OR jsonb_typeof(doc) <> 'object'
UNION ALL SELECT 'R5.candidates_without_unmasked_raw', count(*)::text,
                 '미마스킹 공고 목록 원문이 없는 후보 행 — 이 절이 그 행을 보지 못한다'
            FROM cand_flagged c
           WHERE NOT EXISTS (SELECT 1 FROM raw_list u WHERE u.no = c.notice_number AND u.ord = c.notice_round)

-- ── R7. 유효 차수의 열린 후보와 공고 사실 ───────────────────────────────────────
UNION ALL SELECT 'R7.effective_candidates', count(*)::text,
                 '유효 차수의 열린 후보 행 — 형제 질의의 B.candidates_after 와 같은 뜻'
            FROM eff
UNION ALL SELECT 'R7.facts_observed', (SELECT observed_rows FROM filled)::text,
                 '그 가운데 공고 사실이 관측된 행(관측 표지 참)'
UNION ALL SELECT 'R7.facts_unobserved', count(*)::text,
                 '관측 표지가 거짓인 행 — 공고 목록 갈래의 쓰기가 선 적 없는 옛 행(걷혔으나 가드가 거부한 행도 여기 든다)'
            FROM unobserved
UNION ALL SELECT 'R7.facts_unobserved_carries_value', count(*)::text,
                 '그 가운데 다섯 칸 중 하나라도 찬 행 — 0 이어야 한다(표지 없이 값이 설 길이 없다)'
            FROM unobserved WHERE carries_value
UNION ALL SELECT 'R7.facts_unobserved_deadline.' || deadline_bucket, count(*)::text,
                 '그 옛 행의 마감까지 남은 기간 — 마감이 지나며 후보에서 빠진다'
            FROM unobserved GROUP BY deadline_bucket
UNION ALL SELECT 'R7.facts_unobserved_last_deadline',
                 coalesce(to_char(max(deadline_at) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD'), '(없음)'),
                 '마지막 옛 행의 마감일(KST)'
            FROM unobserved
UNION ALL SELECT 'R7.filled.' || f.name, f.cnt::text,
                 '관측된 유효 후보 가운데 그 칸이 찬 행'
            FROM filled s
           CROSS JOIN LATERAL (VALUES ('construction_site_region', s.region),
                                      ('award_method_name',        s.award_method),
                                      ('briefing_at',              s.briefing_at),
                                      ('briefing_place',           s.briefing_place),
                                      ('notice_detail_url',        s.detail_url)) AS f(name, cnt)
UNION ALL SELECT 'R7.division.' || coalesce(business_division, '(없음)'),
                 count(*) FILTER (WHERE notice_facts_observed)::text || '/' || count(*)::text,
                 '관측된 행/유효 후보 행 · 현장 지역이 찬 행 ' ||
                 count(*) FILTER (WHERE construction_site_region IS NOT NULL)::text
            FROM eff GROUP BY business_division
UNION ALL SELECT 'R7.notice_rows_observed',
                 count(*) FILTER (WHERE notice_facts_observed)::text || '/' || count(*)::text,
                 '공고 행 전수 가운데 관측 표지가 참인 행/전수'
            FROM notice
ORDER BY 1;

COMMIT;
