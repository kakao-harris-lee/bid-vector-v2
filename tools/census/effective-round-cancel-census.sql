-- M18/18C — **C0 착수 실측**(18C scope D-1). 재는 것 셋:
--
--   ① 열린 후보 가운데 차수가 둘 이상인 공고번호의 수와, **유효 차수만 남겼을 때 줄어드는 행 수**
--      (D-2 의 정의 둘을 **따로** 센다 — 아래 §B 머리말).
--   ② 보존 기한 안의 공고 목록 원문에 **실제로 실려 있는 키의 전수**와 그 등장 수, 그리고 **닫힌
--      어휘인 키에 한해** 값 분포. D-1 ② 의 일곱 부류(공고 종류 · 재공고 여부 · 지역 · 원문 주소 ·
--      현장설명 · 입찰보증금 · 계약·입찰 방식)는 **이 전수에서 고른다** — 이 파일은 그 일곱의 키
--      이름을 적지 않는다(아래 「키 이름을 적지 않는다」).
--   ③ 제목이 `(취소` 로 시작하는 열린 후보의 **수**(②의 공고 종류 값 분포와 맞대는 보조 계수).
--
-- 쓰기 0. 조달청 호출 0. **식별 정보 0** — 공고번호 · 공고명 · 기관명 · 관측 키는 한 칸도 결과에
-- 나오지 않는다. 내보내는 것은 수와, 아래 구조 관문을 통과한 **닫힌 어휘의 값**뿐이다.
--
-- ── 키 이름을 적지 않는다 (D-1 ②) ──────────────────────────────────────────────
--
-- 「어느 키가 실려 있는가」를 손으로 적으면 그 목록이 곧 기억이다. 그래서 §C 는 원문 객체를 펴서
-- (`jsonb_each`) **그 안에 실제로 있는 키를 전수로** 내고, §D 는 그 전수 가운데 **구조 관문**을
-- 통과한 키의 값 분포만 낸다. 이름을 적는 자리는 **둘뿐**이고 둘 다 저장소에서 끌어온다:
--
--   * `source_endpoint = 'NOTICE_LIST'` — `bidvector.procurement.SourceEndpoint` 의 어휘.
--     형제 질의 `policy-pack-census.sql` 이 같은 자리에 같은 리터럴을 쓴다.
--   * `payload_fields ->> 'bidNtceNo'` · `'bidNtceOrd'` — `procurement/…/RawObservation.kt` 의
--     `NOTICE_NUMBER_RAW_KEY` · `NOTICE_ROUND_RAW_KEY`(필드 계약에 등재된 식별자 키 둘). 이 둘은
--     원문을 **공고 행에 붙이는 데만** 쓰이고 §C 의 전수가 그 등장 수를 다시 낸다.
--
-- 승인 문서와의 대조 근거: `reports/evidence/m3/3a/policy-values.md` §1.5(코드·라벨·플래그 키) ·
-- §1.6(봉투 키) · §1.10(첨부 문서 키). 그 표가 **어휘의 정본**이고, 이 질의는 「문서가 든 이름이
-- 저장된 원문에도 있는가」를 수로 답한다. 어느 쪽에도 없는 이름은 18C·18D 가 쓰지 않는다.
--
-- ── 모집단 — 마스킹 전 행만, 공고 목록 갈래만 ──────────────────────────────────
--
-- 보존 기한을 지난 행은 `raw_observation` 의 **반전 마스킹**이 지나가 계약 미등재 키가 지워져 있다
-- (`adapters/…/retention/RawPayloadMasking.kt` — 남김 집합은 계약 레지스트리에서 나오고 그 밖의 키는
-- 원문·투영 **양쪽**에서 사라진다). 그러므로 「키가 실려 있지 않다」와 「지워졌다」를 가르려면 모집단이
-- **마스킹 전 행**이어야 한다. 가르는 열은 `pii_masked_at` 이고 술어는 출하 어댑터가 이미 쓰는 것과
-- **같은 문면**이다(`OpeningResultViewSql.UNMASKED_RAW_PREDICATE`).
--
-- 갈래는 `source_endpoint` 가 가른다 — 개찰·낙찰·예비가격 갈래의 원문과 섞지 않는다.
--
-- 모집단을 **둘**로 가른다(둘 다 행 수를 함께 낸다):
--
--   * **P1 — 열린 후보의 가장 늦은 공고 목록 걷기 한 행.** 18C·18D 의 결정이 서는 모집단이다.
--     승자 규칙은 출하 어댑터(`JdbcAwardMethodSource.LatestWalk.winsOver`)와 **같다**: 늦은
--     `observed_at`, 같으면 먼저 적재된 행, 그래도 같으면 작은 관측 키. 다른 규칙을 쓰면 「원문이
--     말하는 것」과 「코드가 읽는 것」이 갈린다(16A1 계약 갱신 ①).
--   * **P2 — 가장 늦게 걷힌 미마스킹 공고 목록 행 `20000` 건**(상한은 **커밋된 값**이다). 후보 밖
--     행에서 키 집합이 다른가(= 응답 꼴이 최근에 바뀌었나)를 보는 **표류 확인**이다. 상한을 두는
--     이유는 이 절이 행마다 원문 JSON 을 파싱하기 때문이고, 상한을 올리는 것은 결정이다.
--
-- 출력은 `|` 로 가른 줄이고 첫 칸이 절 표지다. 산출물 문서의 수는 이 출력 그대로이고 손으로 옮겨
-- 적지 않는다.
BEGIN READ ONLY;

SET LOCAL statement_timeout = '180s';
SET LOCAL idle_in_transaction_session_timeout = '60s';

WITH
-- 이 트랜잭션의 기준 시각 하나(READ ONLY 라 `now()` 는 트랜잭션 시작 시각으로 고정이다).
asof AS (SELECT now() AS at),

-- ── 후보 모집단 — **출하 질의와 같은 두 조건** ────────────────────────────────
-- `CandidateSql.OPEN_CANDIDATE_PREDICATE` 의 두 성질을 옮긴다: 입찰 가능 상태 집합은 `isBiddable` 이 내는
-- `{Open, Renoticed}` 이고 마감은 반개구간(`deadline_at > now()`). 출하는 상태 집합을 도메인
-- 술어에서 기계 산출해 바인드하고 시각은 주입 시계를 쓴다 — 이 질의는 통로가 인자를 받지 않으므로
-- 둘을 리터럴·`now()` 로 옮긴 **근사**다(형제 질의 `candidate-scope-census.sql` 과 같은 자리·같은 꼴).
cand AS MATERIALIZED (
  SELECT n.notice_number, n.notice_round, n.notice_title, n.deadline_at, n.status
    FROM notice n
   WHERE n.status IN ('Open', 'Renoticed')
     AND n.deadline_at > (SELECT at FROM asof)
),

-- ── 유효 차수의 **정의 둘** ───────────────────────────────────────────────────
--
-- D-2 는 「그 공고번호로 **수집된** 가장 높은 차수」다 — 모집단이 `notice` **전체**이고 후보 집합이
-- 아니다. 그 둘은 **다른 답을 낸다**: 가장 높은 차수가 마감이 지났거나 열림이 아니면, 그 공고번호의
-- 후보 행이 **전부** 떨어진다(= 목록에서 공고 하나가 사라진다). 집합 안 최고 차수로 재면 그 일은
-- 한 번도 일어나지 않는다. 그래서 두 수를 따로 내고, 둘의 차(§B 의 `numbers_emptied`)가 설계
-- 결정의 입력이다.
--
-- 차수 비교가 **문자열 비교로** 서는 근거: `notice_round` 는 `V1__schema.sql` 의
-- `CHECK (notice_round ~ '^[0-9]{3}$')` 로 **고정 폭 세 자리 숫자**이고, 그 형식의 정본인 값 객체
-- (`sharedkernel.NoticeRound`)는 패딩하지 않고 **그 형식만 받는다**(어긋나면 수집이 항목을 떨군다).
-- 고정 폭이면 사전순 = 수치순이라 `max()`·`>` 가 그대로 「더 높은 차수」다.
top_all AS MATERIALIZED (
  SELECT notice_number, max(notice_round) AS top_round FROM notice GROUP BY notice_number
),
top_cand AS MATERIALIZED (
  SELECT notice_number, max(notice_round) AS top_round FROM cand GROUP BY notice_number
),
cand_flagged AS MATERIALIZED (
  SELECT c.*,
         (c.notice_round = ta.top_round) AS is_top_collected,
         (c.notice_round = tc.top_round) AS is_top_candidate
    FROM cand c
    JOIN top_all  ta ON ta.notice_number = c.notice_number
    JOIN top_cand tc ON tc.notice_number = c.notice_number
),
-- 「수집된 최고 차수」가 후보가 아닌 공고번호 — 그 번호는 D-2 아래에서 **목록에서 사라진다**.
numbers_emptied AS MATERIALIZED (
  SELECT notice_number FROM cand_flagged GROUP BY notice_number HAVING count(*) FILTER (WHERE is_top_collected) = 0
),
-- 사라지는 번호의 최고 차수 행이 **왜** 후보가 아닌가 — 상태(닫힌 어휘)와 마감 축으로만 가른다.
emptied_reason AS (
  SELECT n.status,
         CASE WHEN n.deadline_at IS NULL THEN '(마감 미정)'
              WHEN n.deadline_at > (SELECT at FROM asof) THEN '마감 전'
              ELSE '마감 지남' END AS deadline_axis,
         count(*) AS cnt
    FROM numbers_emptied e
    JOIN top_all ta ON ta.notice_number = e.notice_number
    JOIN notice n ON n.notice_number = e.notice_number AND n.notice_round = ta.top_round
   GROUP BY 1, 2
),

-- ── 원문 모집단 둘 ────────────────────────────────────────────────────────────
-- **원문 본문(`payload`)을 이 절에서 끌지 않는다**(D-18). 이 CTE 는 공고 목록 갈래 **전건**을 실체화하고
-- 본문은 행마다 수 KB 다 — 끌면 고르기 전에 전건의 본문이 실체화된다. 그래서 이 절은 **가벼운 칸만**
-- 들고, 본문은 아래 `pop` 이 **고른 행에만** PK 로 붙인다. 첫 판의 운영 실행이 문장 시간 상한(180s)에
-- 가까웠던 자리다.
raw_list AS MATERIALIZED (
  SELECT r.observation_key, r.observed_at, r.inserted_at, r.pii_masked_at,
         r.payload_fields ->> 'bidNtceNo'  AS no,
         r.payload_fields ->> 'bidNtceOrd' AS ord
    FROM raw_observation r
   WHERE r.source_endpoint = 'NOTICE_LIST'
),
unmasked AS MATERIALIZED (
  SELECT * FROM raw_list WHERE pii_masked_at IS NULL
),
-- P1 — 후보마다 가장 늦은 걷기 한 행(승자 규칙은 머리말). 관측 키와 차수 표지만 든다.
p1 AS MATERIALIZED (
  SELECT DISTINCT ON (u.no, u.ord)
         u.observation_key, c.is_top_collected, c.is_top_candidate
    FROM unmasked u
    JOIN cand_flagged c ON c.notice_number = u.no AND c.notice_round = u.ord
   ORDER BY u.no, u.ord, u.observed_at DESC, u.inserted_at ASC, u.observation_key ASC
),
-- P2 — 가장 늦게 걷힌 미마스킹 행의 커밋된 상한.
p2 AS MATERIALIZED (
  SELECT observation_key FROM unmasked ORDER BY observed_at DESC, observation_key ASC LIMIT 20000
),
-- 본문은 **여기서 한 번만** 붙는다 — `raw_observation` 의 PK(`observation_key`)로 고른 행만 읽는다.
pop AS MATERIALIZED (
  SELECT k.pop, k.observation_key, r.payload
    FROM (
      SELECT 'P1' AS pop, observation_key FROM p1
      UNION ALL
      SELECT 'P2' AS pop, observation_key FROM p2
    ) k
    JOIN raw_observation r USING (observation_key)
),
-- **판독 실패를 조용히 접지 않는다.** `payload` 는 TEXT(원문 바이트 그대로)라 JSON 으로 서지 않는
-- 행이 있을 수 있고, 그대로 `::jsonb` 를 걸면 질의 전체가 **한 행 때문에** 선다. 판정은
-- `pg_input_is_valid`(PostgreSQL 16)로 하고 선 행 수를 §F 가 따로 낸다.
pop_doc AS MATERIALIZED (
  SELECT pop, observation_key,
         CASE WHEN pg_input_is_valid(payload, 'jsonb') THEN payload::jsonb END AS doc
    FROM pop
),
pop_obj AS MATERIALIZED (
  SELECT pop, observation_key, doc FROM pop_doc WHERE doc IS NOT NULL AND jsonb_typeof(doc) = 'object'
),
pop_size AS (SELECT pop, count(*) AS rows_cnt FROM pop_obj GROUP BY pop),
-- 키 하나 · 값 하나. **중첩 값은 텍스트로 꺼내지 않는다**(그 안에 무엇이 들었는지 이 질의가 모른다) —
-- 종류만 세고 값은 `NULL` 로 둔다.
kv AS MATERIALIZED (
  SELECT o.pop, o.observation_key, e.key AS k,
         jsonb_typeof(e.value) AS vt,
         CASE WHEN jsonb_typeof(e.value) IN ('object', 'array', 'null') THEN NULL
              ELSE e.value #>> '{}' END AS v
    FROM pop_obj o, jsonb_each(o.doc) AS e
),
key_stats AS MATERIALIZED (
  SELECT pop, k,
         count(*)                                                        AS present,
         count(*) FILTER (WHERE vt = 'null')                             AS json_null,
         count(*) FILTER (WHERE vt IN ('object', 'array'))               AS nested,
         count(*) FILTER (WHERE v IS NOT NULL AND btrim(v) <> '')        AS nonempty,
         coalesce(max(length(v)), 0)                                     AS max_len,
         count(DISTINCT v) FILTER (WHERE v IS NOT NULL AND btrim(v) <> '') AS distinct_nonempty
    FROM kv GROUP BY pop, k
),

-- ── 값의 **꼴**(어떤 모집단 크기에서도 안전하다) ──────────────────────────────
-- 값을 내지 않고 **모양만** 센다. `Y`/`N` 축(재공고 여부 · 각 제한 여부)은 이 절만으로 답이 난다.
value_shape AS (
  SELECT pop, k,
         count(*) FILTER (WHERE v = 'Y')        AS flag_y,
         count(*) FILTER (WHERE v = 'N')        AS flag_n,
         count(*) FILTER (WHERE v ~ '^[0-9]+$') AS numeric_only,
         count(*) FILTER (WHERE v IS NOT NULL AND btrim(v) <> ''
                            AND v NOT IN ('Y', 'N') AND v !~ '^[0-9]+$') AS other_text
    FROM kv GROUP BY pop, k
),

-- ── 값 분포의 **구조 관문**(D-1 ② 「닫힌 어휘에 한해」) ────────────────────────
--
-- 어느 키가 닫힌 어휘인가를 **이름으로 고르지 않는다** — 네 술어의 논리곱으로 고른다. 자유 문장이
-- 들어오는 칸(공고명 · 기관명 · 주소 · 낙찰방법 세부기준)은 넷 가운데 어느 하나에서 떨어진다.
--
--   ① 비어 있지 않은 **서로 다른 값이 12 개 이하**다. 식별자(공고번호 · 관측 키)는 행마다 다르므로
--      이 술어가 먼저 떨군다.
--   ② 값의 **최대 길이가 20 자 이하**다. 상호 · 기관명 · 주소 · 산문은 이 술어가 떨군다.
--   ③ 비어 있지 않은 값을 담은 행이 **50 이상**이다. ①만 두면 **작은 모집단에서 식별자가 통과한다**
--      (후보가 일곱이면 공고번호의 서로 다른 값도 일곱이다 — 버릴 컨테이너 실측에서 그 꼴을 봤다).
--      ①과 ③을 함께 걸면 한 값이 평균 네 행 넘게 반복된다는 뜻이고, 그것이 「닫힌 어휘」의 구조적
--      표지다. 문턱 `50` 은 **커밋된 값**이고, 모집단이 그보다 작으면 이 절은 **아무 값도 내지
--      않는다**(§C2 의 꼴 계수만 남는다 — 그 절은 크기와 무관하게 안전하다).
--   ④ 그 값이 **두 행 이상**에 나온다(`val_ranked` 의 방출 조건). 한 행에만 나온 값은 수만 센 한
--      줄로 접는다 — 우연히 ①~③을 통과한 단발 문자열이 결과에 실리지 않게 한다.
--
-- 모집단은 **P1 하나**다(결정이 서는 모집단). P2 는 키 전수와 꼴까지만 낸다.
closed_keys AS (
  SELECT k FROM key_stats
   WHERE pop = 'P1' AND distinct_nonempty BETWEEN 1 AND 12 AND max_len <= 20 AND nonempty >= 50
),
val_dist AS MATERIALIZED (
  SELECT kv.k, kv.v,
         count(*)                                      AS cnt,
         count(*) FILTER (WHERE p.is_top_collected)     AS top_cnt
    FROM kv
    JOIN p1 p ON p.observation_key = kv.observation_key
   WHERE kv.pop = 'P1'
     AND kv.k IN (SELECT k FROM closed_keys)
     AND kv.v IS NOT NULL AND btrim(kv.v) <> ''
   GROUP BY kv.k, kv.v
),
val_ranked AS (
  SELECT k, v, cnt, top_cnt, row_number() OVER (PARTITION BY k ORDER BY cnt DESC, v ASC) AS rn
    FROM val_dist WHERE cnt >= 2
)

-- ── A. 기준 시각과 모집단 ──────────────────────────────────────────────────────
SELECT 'A.asof' AS k,
       to_char((SELECT at FROM asof) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI:SS') AS v,
       '질의 실행 시각(KST)' AS w
UNION ALL SELECT 'A.notice_rows', count(*)::text, '공고×차수 행 전수' FROM notice
UNION ALL SELECT 'A.notice_numbers', count(DISTINCT notice_number)::text, '' FROM notice
UNION ALL SELECT 'A.candidates', count(*)::text,
                 '18C 앞의 술어(상태·마감만)로 센 후보 행 — 앞 판과의 비교가 이 줄에 달려 있다. 출하가 내는 수는 B.candidates_after 다'
            FROM cand
UNION ALL SELECT 'A.candidate_numbers', count(DISTINCT notice_number)::text, '' FROM cand
UNION ALL SELECT 'A.status.' || status, count(*)::text,
                 count(*) FILTER (WHERE deadline_at > (SELECT at FROM asof))::text || ' 마감 전'
            FROM notice GROUP BY status
UNION ALL SELECT 'A.raw_notice_list_rows', count(*)::text, '공고 목록 갈래 원문 행 전수' FROM raw_list
UNION ALL SELECT 'A.raw_notice_list_masked', count(*)::text,
                 '마스킹이 지난 행 — **모집단 밖**(미등재 키가 지워져 있다)'
            FROM raw_list WHERE pii_masked_at IS NOT NULL
UNION ALL SELECT 'A.raw_notice_list_unmasked', count(*)::text, '' FROM unmasked

-- ── B. 유효 차수(D-1 ① · D-2) ─────────────────────────────────────────────────
UNION ALL SELECT 'B.multi_round_numbers', count(*)::text,
                 '열린 후보 안에서 차수가 둘 이상인 공고번호 수'
            FROM (SELECT notice_number FROM cand GROUP BY notice_number HAVING count(*) > 1) z
UNION ALL SELECT 'B.rounds_per_number.' || lpad(q.c::text, 2, '0'), count(*)::text,
                 '후보 공고번호의 차수 개수 분포(개수 → 그런 번호 수)'
            FROM (SELECT notice_number, count(*) AS c FROM cand GROUP BY notice_number) q
           GROUP BY q.c
UNION ALL SELECT 'B.drop_by_candidate_top', count(*)::text,
                 '**후보 집합 안** 최고 차수만 남겼을 때 줄어드는 후보 행 수'
            FROM cand_flagged WHERE NOT is_top_candidate
UNION ALL SELECT 'B.drop_by_collected_top', count(*)::text,
                 '**수집된** 최고 차수만 남겼을 때 줄어드는 후보 행 수(D-2 의 정의)'
            FROM cand_flagged WHERE NOT is_top_collected
UNION ALL SELECT 'B.numbers_emptied', count(*)::text,
                 'D-2 아래에서 후보 행이 **전부** 떨어지는 공고번호 수 — 목록에서 공고가 사라진다'
            FROM numbers_emptied
UNION ALL SELECT 'B.emptied_reason.' || status || '.' || deadline_axis, cnt::text,
                 '사라지는 번호의 최고 차수 행이 후보가 아닌 사유(상태 × 마감 축)'
            FROM emptied_reason
UNION ALL SELECT 'B.candidates_after', count(*)::text,
                 'D-2 를 적용한 뒤 남는 후보 행 수 = 평가 마침 줄의 scanned 와 같은 뜻(출하 술어의 셋째 성질)'
            FROM cand_flagged WHERE is_top_collected
UNION ALL SELECT 'B.round_distinct', count(DISTINCT notice_round)::text, '`notice` 의 서로 다른 차수 값 수' FROM notice
UNION ALL SELECT 'B.round_max', max(notice_round), '가장 높은 차수 값(세 자리 고정 폭)' FROM notice

-- ── C. 원문 키 전수(D-1 ② 의 바탕) ────────────────────────────────────────────
UNION ALL SELECT 'C.pop_rows.' || pop, rows_cnt::text, '그 모집단에서 **객체로 판독된** 행 수(§C·§D 의 분모)'
            FROM pop_size
UNION ALL SELECT 'C.key_count.' || pop, count(*)::text, '그 모집단의 원문에 나타난 서로 다른 키 수'
            FROM key_stats GROUP BY pop
UNION ALL SELECT 'C.key.' || pop || '.' || k,
                 present::text || '/' || nonempty::text,
                 '실린 행/비어 있지 않은 행 · null ' || json_null::text || ' · 중첩 ' || nested::text ||
                 ' · 서로 다른 값 ' || distinct_nonempty::text || ' · 최대 길이 ' || max_len::text
            FROM key_stats

-- ── C2. 값의 꼴 — 값을 내지 않는다(모집단 크기와 무관하게 안전) ───────────────
UNION ALL SELECT 'C2.shape.' || pop || '.' || k,
                 'Y' || flag_y::text || '/N' || flag_n::text || '/숫자' || numeric_only::text ||
                 '/그 밖' || other_text::text,
                 'Y·N·숫자뿐·그 밖 — 값은 내지 않는다'
            FROM value_shape

-- ── D. 값 분포 — 구조 관문 넷을 통과한 키만(P1) ───────────────────────────────
UNION ALL SELECT 'D.closed_key_count', count(*)::text,
                 '관문(서로 다른 값 ≤ 12 · 최대 길이 ≤ 20 · 비어 있지 않은 행 ≥ 50)을 통과한 키 수'
            FROM closed_keys
UNION ALL SELECT 'D.value.' || k || '.' || lpad(rn::text, 2, '0'), cnt::text,
                 '값 「' || replace(v, '|', '\|') || '」 · 그 가운데 수집된 최고 차수 ' || top_cnt::text
            FROM val_ranked
UNION ALL SELECT 'D.value_singletons.' || k, count(*)::text,
                 '한 행에만 나온 값의 **수**(값은 내지 않는다 — 관문 ④)'
            FROM val_dist WHERE cnt = 1 GROUP BY k

-- ── E. 취소 보조 계수(D-1 ③) ──────────────────────────────────────────────────
-- 제목 문자열은 **판정에 쓰지 않는다**(D-3 — 제목으로 판정하지 않는다). §D 의 공고 종류 값 분포와
-- 맞대는 보조 계수이고, 값이 아니라 수만 낸다.
UNION ALL SELECT 'E.title_cancel_prefix', count(*)::text,
                 '제목이 `(취소` 로 시작하는 열린 후보 행 수'
            FROM cand WHERE notice_title LIKE '(취소%'
UNION ALL SELECT 'E.title_cancel_prefix_top', count(*)::text,
                 '그 가운데 수집된 최고 차수인 행 — D-2 가 **걸러 주지 않는** 취소 후보'
            FROM cand_flagged WHERE notice_title LIKE '(취소%' AND is_top_collected

-- ── F. 한계 확인 ──────────────────────────────────────────────────────────────
UNION ALL SELECT 'F.payload_not_object.' || pop, count(*)::text,
                 'JSON 객체로 판독되지 않은 행 — §C·§D 의 모집단 밖'
            FROM pop_doc WHERE doc IS NULL OR jsonb_typeof(doc) <> 'object' GROUP BY pop
UNION ALL SELECT 'F.candidates_without_unmasked_raw', count(*)::text,
                 '미마스킹 공고 목록 원문이 없는 후보 행 — 키 전수가 이 행을 보지 못한다'
            FROM cand_flagged c
           WHERE NOT EXISTS (SELECT 1 FROM unmasked u WHERE u.no = c.notice_number AND u.ord = c.notice_round)
UNION ALL SELECT 'F.p2_cap', '20000', 'P2 의 커밋된 행 상한 — 올리는 것은 결정이다'
UNION ALL SELECT 'F.p2_oldest_observed',
                 coalesce(to_char(min(observed_at) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI'), '(없음)'),
                 'P2 가 덮은 가장 이른 걷기 시각 — 상한에 닿았는지의 증인'
            FROM unmasked u
           WHERE u.observation_key IN (SELECT observation_key FROM p2)
ORDER BY 1;

-- ── G. 실행 계획 — **D-2 술어를 얹은 후보 질의** (두 꼴) ─────────────────────
-- 출하 문장은 **목록**과 **계수**를 함께 내므로 두 꼴을 각각 본다(cr r1 LOW-5: 앞 판은 목록 꼴만
-- 쟀는데 evidence 가 「운영 실행 계획」을 단수로 적어, 잰 것보다 넓게 말했다). 목록 꼴에는
-- `ORDER BY … LIMIT` 이 있어 조기 종료가 가능하지만 **계수 꼴에는 상한도 정렬도 없다** — 상태·마감을
-- 통과한 행 전부에 상관 `NOT EXISTS` 가 돈다. 그래서 두 꼴의 계획이 같다고 가정하지 않는다.
--
-- G-1. 목록 꼴 — 출하 질의(`CandidateSql.selectOpenCandidates`)의 안쪽 목록 질의와 **같은 모양**이고, 거기에
-- D-2 의 술어를 상관 `NOT EXISTS` 로 얹었다. 그 꼴이 쓰는 색인은 `notice` 의 PK(`notice_number, notice_round`)이고
-- 접두가 공고번호라 번호 하나의 더 높은 차수 조회가 색인 한 번이다. 상한 리터럴은 출하 상한 + 1 의
-- 자리이고(지금 운영 값은 `BIDVECTOR_APP_CANDIDATE_CAP`) 계획을 보려고 하나 둔다.
EXPLAIN
SELECT notice_number, notice_round, deadline_at
  FROM notice n
 WHERE n.status = ANY (ARRAY['Open', 'Renoticed'])
   AND n.deadline_at > now()
   AND NOT EXISTS (
         SELECT 1 FROM notice higher
          WHERE higher.notice_number = n.notice_number
            AND higher.notice_round > n.notice_round
       )
 ORDER BY n.deadline_at ASC, n.notice_number ASC, n.notice_round ASC
 LIMIT 20001;

-- G-2. 계수 꼴 — 같은 문장의 바깥 `count(*)` 부분질의와 같은 모양이다. 상한도 정렬도 없어 조기
-- 종료가 없고, 통과한 행마다 PK 색인 조회가 한 번씩 돈다(C0 의 `A.candidates` 가 그 횟수의 자리).
EXPLAIN
SELECT count(*)
  FROM notice n
 WHERE n.status = ANY (ARRAY['Open', 'Renoticed'])
   AND n.deadline_at > now()
   AND NOT EXISTS (
         SELECT 1 FROM notice higher
          WHERE higher.notice_number = n.notice_number
            AND higher.notice_round > n.notice_round
       );

COMMIT;
