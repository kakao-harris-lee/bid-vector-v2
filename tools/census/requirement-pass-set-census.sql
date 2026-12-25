-- M19/19E-0 — 요건 수집 후보 선정을 고치기 전의 **착수 실측**.
--
-- 무엇을 재는가: ① 모집단 둘(평가 · 수집)의 지금 수 ② 최근 이레 날마다의 유입과 마감
-- ③ 요건이 적힌 시각에서 마감까지의 구간 ④ 계정마다의 전략 축 근사 통과 수와 그 합집합.
-- 내는 것은 절 표지 · 닫힌 어휘 · 날 · 서수 · 수 · 기준 시각뿐이다 — 공고번호 · 공고명 ·
-- 기관명 · 계정 키 · 낱말 · 낱말의 수와 길이 · 절의 수 · 어느 축이 절이 됐는지는 한 칸도
-- 내지 않는다. 전략의 칸은 값으로 비교만 하고 형 변환하지 않는다(오류 문면에 행의 값이
-- 실리는 길을 만들지 않는다).
--
-- `notice.created_at` 이 「처음 수집된 시각」이라는 전제는 저장 어댑터에서 확인했다 — 공고의
-- 삽입문이 그 칸을 열거하지 않고(서버 기본값), 갱신문도 요건 헤더의 upsert 도 그 칸을 다시
-- 쓰지 않는다. 재수집은 관측을 덧붙일 뿐 그 칸을 움직이지 않는다.
--
-- 알려진 근사(계약이 적은 대로):
--   * 시계가 DB 의 `now()` 다(출하는 주입된 시계).
--   * 상태 글자와 창 일수를 리터럴로 옮겼다(등식 test 가 잠근다).
--   * 상태와 유효 차수는 지금 값이다 — 유입으로 센 뒤 취소된 공고는 그 날의 유입에서 빠진다.
--   * 전략은 지금 행이다 — 지난 이레 동안 전략이 바뀌었으면 그 전의 통과 집합은 이 수가 아니다.
--   * 「접기가 갈릴 수 있는 글자」의 판정이 **DB 의 `lower()`** 에 기댄다(출하는 JVM 의 것). 그 함수는
--     collation 의 것이라 `C`·`POSIX` 에서는 비-ASCII 를 한 글자도 내리지 않고, 그러면 출하가 「내릴 수
--     없다」고 본 낱말을 질의가 절로 세워 근사가 **출하보다 좁아진다**(절이 늘면 통과가 준다). 그 방향을
--     읽는 사람이 가를 수 있도록 `A.fold_probe` 를 함께 낸다 — **그 줄이 0 인 읽기의 E 절은 쓰지 않는다.**
--   * 오후 평가 시각은 timer 값의 사본이다. 「아침에 적힌 요건을 평가가 한 번도 읽지 못한다」는 읽기는
--     **요건 수집이 아침 평가 뒤 · 오후 평가 앞에 하루 한 번 돈다**는 전제 위에서만 선다 — 손 실행이 낀
--     날과 수집 시각이 바뀐 뒤에는 서지 않는다.
--   * 요건 헤더는 `DataAbsent` 저장에서 **지워진다**(자식 행도 함께) — 지워진 뒤 다시 적히면 그 헤더의
--     적힌 시각은 두 번째 쓰기의 시각이다.
--   * 평가가 건너뛰는 계정을 가리지 못한다 — 전략 행이 있으면 근사 수를 낸다. 빈 낱말은
--     도메인의 수집 단계를 따라 걷어내지만, 그런 행은 출하에서 읽기 자체가 서지 못한다.
BEGIN READ ONLY;

SET LOCAL statement_timeout = '180s';
SET LOCAL idle_in_transaction_session_timeout = '60s';

WITH
asof AS (SELECT now() AS at),

win AS (SELECT interval '30 days' AS span),

-- 접기 — 낱말과 칸에 **같은 식**을 걸어 대칭으로 비교한다(`CandidatePrefilterSql` 의 쌍).
fold AS (SELECT 'ABCDEFGHIJKLMNOPQRSTUVWXYZ' AS uppers, 'abcdefghijklmnopqrstuvwxyz' AS lowers),

-- 깎기의 공백 어휘 — `V14__notice_title.sql` 의 글자 집합과 같다(= Kotlin `Char.isWhitespace`).
ws AS (
    SELECT E'\u0009\u000A\u000B\u000C\u000D'
        || E'\u001C\u001D\u001E\u001F'
        || E'\u0020\u00A0\u1680'
        || E'\u2000\u2001\u2002\u2003\u2004\u2005\u2006\u2007\u2008\u2009\u200A'
        || E'\u2028\u2029\u202F\u205F\u3000' AS chars
),

-- 날은 `Asia/Seoul` 의 달력 날이다 — 앞의 온전한 일곱 날과, 기준 시각의 날(부분).
days AS (
    SELECT to_char(d.lo AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD') AS label, d.lo, d.hi
    FROM asof,
         LATERAL (
             SELECT (date_trunc('day', asof.at AT TIME ZONE 'Asia/Seoul')
                     - make_interval(days => g.n)) AT TIME ZONE 'Asia/Seoul' AS lo,
                    (date_trunc('day', asof.at AT TIME ZONE 'Asia/Seoul')
                     - make_interval(days => g.n - 1)) AT TIME ZONE 'Asia/Seoul' AS hi
             FROM generate_series(1, 7) AS g(n)
         ) AS d
    UNION ALL
    SELECT '오늘(부분)',
           date_trunc('day', asof.at AT TIME ZONE 'Asia/Seoul') AT TIME ZONE 'Asia/Seoul',
           asof.at
    FROM asof
),

dayspan AS (SELECT min(lo) AS lo, max(hi) AS hi FROM days),

-- 상태와 유효 차수 — 모집단 둘이 함께 지는 성질이다(`CandidateSql.OPEN_CANDIDATE_PREDICATE`).
-- 유효 차수 부분질의의 모집단은 `notice` 전체이고 상태·마감 조건이 없다(조건을 걸면 가장 높은
-- 차수가 취소일 때 낮은 차수가 되살아난다).
tracked AS (
    SELECT n.notice_number, n.notice_round, n.created_at, n.deadline_at,
           n.notice_title, n.business_category_label, n.business_category_code,
           n.business_division, n.service_division, n.main_construction_type,
           n.demand_agency_name, n.notice_agency_name,
           octet_length(coalesce(n.business_category_code, ''))
               <> length(coalesce(n.business_category_code, '')) AS code_non_ascii
    FROM notice n
    WHERE n.status IN ('Open', 'Renoticed')
      AND NOT EXISTS (
          SELECT 1 FROM notice higher
          WHERE higher.notice_number = n.notice_number
            AND higher.notice_round > n.notice_round
      )
),

-- 전략 축이 묻는 범위 — 평가 모집단과, 날 절이 세는 사건을 가진 공고.
scoped AS (
    SELECT t.*
    FROM tracked t, asof, win, dayspan d
    WHERE t.deadline_at > asof.at
       OR (t.created_at >= d.lo AND t.created_at < d.hi)
       OR (t.deadline_at >= d.lo AND t.deadline_at < d.hi)
       OR (t.deadline_at - win.span >= d.lo AND t.deadline_at - win.span < d.hi)
),

-- 칸 전수를 접어 세로로 편다 — 칸 이름은 `CandidatePrefilterSql.columnOf` 의 것이다.
field AS (
    SELECT sc.notice_number, sc.notice_round, f.col,
           translate(coalesce(f.val, ''), fo.uppers, fo.lowers) AS folded
    FROM scoped sc, fold fo,
         LATERAL (VALUES
             ('notice_title', sc.notice_title),
             ('business_category_label', sc.business_category_label),
             ('business_category_code', sc.business_category_code),
             ('business_division', sc.business_division),
             ('service_division', sc.service_division),
             ('main_construction_type', sc.main_construction_type),
             ('demand_agency_name', sc.demand_agency_name),
             ('notice_agency_name', sc.notice_agency_name)
         ) AS f(col, val)
),

-- 축마다 뒤지는 칸 — `clauseFor` 의 `*_SOURCES` 셋.
axis_source(axis, col) AS (
    VALUES ('cat', 'business_division'), ('cat', 'service_division'),
           ('cat', 'business_category_code'), ('cat', 'main_construction_type'),
           ('kw', 'notice_title'), ('kw', 'business_category_label'),
           ('kw', 'main_construction_type'),
           ('reg', 'notice_title'), ('reg', 'business_category_label'),
           ('reg', 'main_construction_type'), ('reg', 'demand_agency_name'),
           ('reg', 'notice_agency_name')
),

-- 계정은 서수로만 낸다(계정 키의 오름차순). 감시 규칙이 하나도 없는 전략은 통과 0 이다 —
-- 다섯 축이 모두 비고 예산 한계 둘이 없는 행이 그 꼴이다(`WatchRules.isEmpty`).
strat AS (
    SELECT s.account_id,
           row_number() OVER (ORDER BY s.account_id) AS ord,
           (cardinality(s.focus_categories) = 0
            AND cardinality(s.focus_region_terms) = 0
            AND cardinality(s.exclude_region_terms) = 0
            AND cardinality(s.required_keyword_terms) = 0
            AND cardinality(s.exclude_keyword_terms) = 0
            AND s.min_budget_won IS NULL
            AND s.max_budget_won IS NULL) AS admits_nothing
    FROM operator_strategy s
),

-- 내려 볼 축 셋. 제외 축 둘은 방향이 뒤집혀 내려가지 않고, 예산 한계 둘은 칸 비교로
-- 갈음되지 않는다.
axis_raw AS (
    SELECT s.account_id, a.axis, a.terms
    FROM operator_strategy s,
         LATERAL (VALUES
             ('cat', s.focus_categories),
             ('kw', s.required_keyword_terms),
             ('reg', s.focus_region_terms)
         ) AS a(axis, terms)
),

-- 낱말은 도메인이 비교하는 값 그대로다 — 관심 업종 축만 깎는다(`categoryMatches` 가 비교 전에
-- 깎는다). 빈 낱말은 수집 단계가 걷어낸다.
axis_term AS (
    SELECT r.account_id, r.axis,
           CASE WHEN r.axis = 'cat' THEN btrim(u.term, ws.chars) ELSE u.term END AS term,
           translate(CASE WHEN r.axis = 'cat' THEN btrim(u.term, ws.chars) ELSE u.term END,
                     fo.uppers, fo.lowers) AS folded_term
    FROM axis_raw r, ws, fold fo, unnest(r.terms) AS u(term)
    WHERE btrim(u.term, ws.chars) <> ''
),

-- 낱말이 있고 **전부** 내릴 수 있는 꼴일 때만 절이 선다 — 하나라도 아니면 그 축은 도메인이
-- 혼자 본다(낱말만 빼면 OR 에서 항이 사라져 좁아진다).
axis_clause AS (
    SELECT t.account_id, t.axis,
           bool_and(t.term <> ''
                    AND position(' ' IN t.term) = 0
                    AND lower(t.term) = t.folded_term) AS pushable
    FROM axis_term t
    GROUP BY t.account_id, t.axis
),

-- 절 하나가 맞은 (계정 · 축 · 공고) — 절 안의 (낱말 × 칸)이 OR 라는 것이 이 조인이다.
-- 둘째 가지는 업무구분 코드 칸이 든 절의 처분이다: 그 칸에 비-ASCII 가 있으면 묻지 않고
-- 남긴다(복원이 글자 전수 소문자화를 더 걸어 질의가 덜 접을 수 있는 유일한 칸).
--
-- (계정 × 공고)마다 조건부 부분질의를 돌리지 않고 **집합으로** 맞댄다 — 운영 단면에서 그 꼴은
-- 모집단의 제곱에 비례해 질의 시간 상한에 닿는다.
clause_hit AS (
    SELECT ac.account_id, ac.axis, fl.notice_number, fl.notice_round
    FROM axis_clause ac
    JOIN axis_term t ON t.account_id = ac.account_id AND t.axis = ac.axis
    JOIN axis_source asrc ON asrc.axis = ac.axis
    JOIN field fl ON fl.col = asrc.col AND position(t.folded_term IN fl.folded) > 0
    WHERE ac.pushable
    UNION
    SELECT ac.account_id, ac.axis, sc.notice_number, sc.notice_round
    FROM axis_clause ac, scoped sc
    WHERE ac.pushable AND ac.axis = 'cat' AND sc.code_non_ascii
),

-- 절은 AND — 맞은 절의 수가 선 절의 수와 같을 때 통과다(맞은 절은 선 절의 부분집합이므로
-- 등식이 「전부 맞았다」와 같은 물음이다). 절이 하나도 없으면 0 = 0 이라 전건이 통과한다.
clause_need AS (
    SELECT ac.account_id, count(*) AS needs
    FROM axis_clause ac
    WHERE ac.pushable
    GROUP BY ac.account_id
),

clause_met AS (
    SELECT ch.account_id, ch.notice_number, ch.notice_round, count(*) AS hits
    FROM clause_hit ch
    GROUP BY ch.account_id, ch.notice_number, ch.notice_round
),

passing AS (
    SELECT st.ord, sc.notice_number, sc.notice_round,
           (sc.deadline_at > asof.at) AS in_eval,
           (sc.deadline_at > asof.at AND sc.deadline_at <= asof.at + win.span) AS in_collect,
           EXISTS (
               SELECT 1 FROM notice_requirement r
               WHERE r.notice_number = sc.notice_number AND r.notice_round = sc.notice_round
           ) AS stored
    FROM strat st
    CROSS JOIN scoped sc
    CROSS JOIN asof
    CROSS JOIN win
    LEFT JOIN clause_need cn ON cn.account_id = st.account_id
    LEFT JOIN clause_met cm ON cm.account_id = st.account_id
                           AND cm.notice_number = sc.notice_number
                           AND cm.notice_round = sc.notice_round
    WHERE NOT st.admits_nothing
      AND coalesce(cn.needs, 0) = coalesce(cm.hits, 0)
),

-- 합집합은 합이 아니다 — 같은 공고가 여러 계정에 통과해도 한 번만 센다.
pass_row AS (
    SELECT 'ord.' || p.ord::text AS subj, p.notice_number, p.notice_round,
           p.in_eval, p.in_collect, p.stored
    FROM passing p
    UNION ALL
    SELECT DISTINCT 'union', p.notice_number, p.notice_round, p.in_eval, p.in_collect, p.stored
    FROM passing p
),

-- 통과가 0 인 서수도 줄이 나와야 한다 — 「0 이다」와 「세지 않았다」를 수로 가른다.
subject AS (
    SELECT 'ord.' || st.ord::text AS subj FROM strat st
    UNION ALL
    SELECT 'union'
),

-- 날마다 세는 사건 셋(K-3) — ㉠ 새로 수집 · ㉡ 창으로 미끄러져 듦 · ㉢ 마감.
event AS (
    SELECT t.notice_number, t.notice_round, e.kind, e.at
    FROM tracked t, win,
         LATERAL (VALUES
             ('arrived', CASE WHEN t.deadline_at > t.created_at
                               AND t.deadline_at <= t.created_at + win.span
                              THEN t.created_at END),
             ('slid', CASE WHEN t.deadline_at > t.created_at + win.span
                           THEN t.deadline_at - win.span END),
             ('closed', CASE WHEN t.deadline_at > t.created_at THEN t.deadline_at END)
         ) AS e(kind, at)
    WHERE e.at IS NOT NULL
),

event_day AS (
    SELECT e.notice_number, e.notice_round, e.kind, d.label
    FROM event e JOIN days d ON e.at >= d.lo AND e.at < d.hi
),

pass_event AS (
    SELECT pr.subj, ed.kind, ed.label
    FROM pass_row pr
    JOIN event_day ed
      ON ed.notice_number = pr.notice_number AND ed.notice_round = pr.notice_round
),

-- 요건 헤더 전수 — 공고 행에 이어 붙지 않는 헤더도 모집단이다(V13 은 공고 FK 를 두지 않는다).
hdr AS (
    SELECT r.created_at AS written_at, n.deadline_at, (n.notice_number IS NULL) AS no_notice
    FROM notice_requirement r
    LEFT JOIN notice n
      ON n.notice_number = r.notice_number AND n.notice_round = r.notice_round
),

-- 구간은 아래 끝을 품지 않고 위 끝을 품는다. 「적힌 날의 오후 평가 시각 전에 마감」은 아침에
-- 적힌 요건을 평가가 한 번도 읽지 못하는 갈래다.
hdr_bucket AS (
    SELECT to_char(h.written_at AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD') AS written_day,
           (h.written_at >= d.lo AND h.written_at < d.hi) AS in_span,
           (NOT h.no_notice AND h.deadline_at IS NOT NULL
            AND h.deadline_at < ((date_trunc('day', h.written_at AT TIME ZONE 'Asia/Seoul')
                                  + interval '13 hours 35 minutes') AT TIME ZONE 'Asia/Seoul')
           ) AS before_afternoon,
           CASE
               WHEN h.no_notice THEN '6_공고행없음'
               WHEN h.deadline_at IS NULL THEN '5_마감미정'
               WHEN h.deadline_at <= h.written_at THEN '0_적힐때이미마감'
               WHEN h.deadline_at <= h.written_at + interval '24 hours' THEN '1_24시간안'
               WHEN h.deadline_at <= h.written_at + interval '3 days' THEN '2_1~3일'
               WHEN h.deadline_at <= h.written_at + interval '7 days' THEN '3_3~7일'
               ELSE '4_그뒤'
           END AS bucket
    FROM hdr h, dayspan d
)

SELECT 'A.asof' AS k,
       to_char((SELECT at FROM asof) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI') AS v,
       '질의 실행 시각(KST)' AS w
UNION ALL
SELECT 'A.window_days',
       (SELECT extract(day FROM span)::bigint FROM win)::text,
       '수집 창의 일수 — 리터럴로 옮긴 값'
UNION ALL
-- 접기 판정이 기대는 것 — 이 줄이 0 이면 비-ASCII 가 든 낱말의 축이 출하보다 좁게 선다.
SELECT 'A.fold_probe',
       (CASE WHEN lower(E'\u00C9\u212A') = E'\u00E9k' THEN 1 ELSE 0 END)::text,
       'DB 의 소문자화가 비-ASCII 를 내리는가(1 · 0) — 0 이면 E 절을 쓰지 않는다'
UNION ALL
SELECT 'B.eval_pop',
       (SELECT count(*) FROM tracked t, asof WHERE t.deadline_at > asof.at)::text,
       '평가 모집단 — 창의 상한이 없는 열린 후보'
UNION ALL
SELECT 'B.collect_pop',
       (SELECT count(*) FROM tracked t, asof, win
        WHERE t.deadline_at > asof.at AND t.deadline_at <= asof.at + win.span)::text,
       '수집 모집단 — 평가 모집단에 창의 상한을 더한 것'
UNION ALL
SELECT 'B.strategy_accounts', (SELECT count(*) FROM operator_strategy)::text,
       '전략 행이 있는 계정 수'
UNION ALL
-- 분석 예산이 든 계정의 평가 run 은 좁히지 않고 훑는다 — 마침 줄의 후보 수가 전건이다.
SELECT 'B.budget_run_accounts',
       (SELECT count(*) FROM operator_strategy WHERE candidate_limit IS NOT NULL)::text,
       '분석 예산이 든 전략 행의 수 — 0 이 아니면 E 절을 평가 마침 줄과 나란히 읽지 않는다'
UNION ALL
SELECT 'B.header_rows', (SELECT count(*) FROM notice_requirement)::text,
       '저장된 요건 헤더 전수'
UNION ALL
SELECT 'C.' || k.kind || '.' || d.label,
       count(ed.notice_number)::text,
       '날마다의 유입과 마감 — 통과 집합으로 좁히지 않은 수'
FROM (VALUES ('arrived'), ('slid'), ('closed')) AS k(kind)
CROSS JOIN days d
LEFT JOIN event_day ed ON ed.kind = k.kind AND ed.label = d.label
GROUP BY k.kind, d.label
UNION ALL
SELECT 'D.bucket.all.' || hb.bucket, count(*)::text,
       '요건이 적힌 시각에서 마감까지 — 헤더 전수'
FROM hdr_bucket hb
GROUP BY hb.bucket
UNION ALL
SELECT 'D.bucket.' || hb.written_day || '.' || hb.bucket, count(*)::text,
       '요건이 적힌 시각에서 마감까지 — 적힌 날마다(최근 이레와 오늘)'
FROM hdr_bucket hb
WHERE hb.in_span
GROUP BY hb.written_day, hb.bucket
UNION ALL
SELECT 'D.before_afternoon_eval',
       (SELECT count(*) FROM hdr_bucket hb WHERE hb.before_afternoon)::text,
       '적힌 날의 오후 평가 시각 전에 마감된 헤더 수 — 적힐 때 이미 마감된 것도 센다(첫 구간과 겹친다)'
UNION ALL
SELECT 'E.' || s.subj || '.' || m.metric,
       count(*) FILTER (
           WHERE CASE m.metric
                     WHEN 'eval_pass' THEN pr.in_eval
                     WHEN 'collect_pass' THEN pr.in_collect
                     WHEN 'collect_stored' THEN pr.in_collect AND pr.stored
                     ELSE pr.in_collect AND NOT pr.stored
                 END
       )::text,
       '전략 축의 근사 통과 수 — 서수와 합집합'
FROM subject s
CROSS JOIN (VALUES ('eval_pass'), ('collect_pass'), ('collect_stored'),
                   ('collect_remaining')) AS m(metric)
LEFT JOIN pass_row pr ON pr.subj = s.subj
GROUP BY s.subj, m.metric
UNION ALL
SELECT 'E.' || s.subj || '.' || m.metric || '.' || d.label,
       count(pe.subj)::text,
       '통과 집합으로 좁힌 날마다의 유입과 마감 — 그 날의 사건 기준이라 지금 모집단 밖인 공고도 든다'
FROM subject s
CROSS JOIN (VALUES ('inflow'), ('closed')) AS m(metric)
CROSS JOIN days d
LEFT JOIN pass_event pe
       ON pe.subj = s.subj
      AND pe.label = d.label
      AND ((m.metric = 'inflow' AND pe.kind <> 'closed')
           OR (m.metric = 'closed' AND pe.kind = 'closed'))
GROUP BY s.subj, m.metric, d.label
ORDER BY 1;

COMMIT;
