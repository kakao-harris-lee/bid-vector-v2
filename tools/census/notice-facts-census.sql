-- M18/18D — **공고 사실 다섯의 꼴 실측**(18D scope D-15). 재는 것 셋:
--
--   ① **주소 꼴 값의 스킴·권한부 꼴·호스트 분포.** D-13 의 허용 목록(호스트 **정확 일치**)을 지어내지
--      않고 이 분포로 확정한다. 함께 재는 것이 D-13 의 네 축 가운데 **둘**(사용자 정보 · 포트)이 원문에
--      실제로 나타나는가, 그리고 설계 검토 우회 14·15 의 글자(대소문자 · 끝의 점 · 퍼센트 · 역슬래시 ·
--      공백 · 제어 문자)가 나타나는가다 — 나타나면 음성 test 가 그 꼴을 실측 표본으로 받는다.
--   ② **일시 꼴 값의 꼴 버킷.** 현장설명 일시를 시각 열로 받을지(마감·개찰과 같은 규칙) 받은 문자열로
--      나를지를 정한다(D-15). 한 꼴이면 시각 열이고, 두 꼴 이상이면 문자열이다.
--   ③ 그 둘의 **길이**. D-12 의 상한은 문서가 크기를 정한 축에만 두지만, 상한 없이 두는 축의 「알려진
--      제한」에 적는 수가 이 절에서 나온다.
--
-- 쓰기 0. 조달청 호출 0. **식별 정보 0** — 공고번호 · 공고명 · 기관명 · 관측 키는 한 칸도 결과에 나오지
-- 않는다. 내보내는 것은 **수**와, 스킴, 그리고 아래 이름 꼴 관문을 지난 **호스트**뿐이다.
--
-- **주소의 경로·질의·조각은 한 글자도 내지 않는다.** 권한부(`//` 다음 `/?#` 앞까지)만 잘라내고 그
-- 나머지는 버린다 — 경로에 공고번호가 들어 있다(17H 실측). 일시는 **값을 내지 않는다**(버킷의 수만).
--
-- ── 키 이름을 적지 않는다 (18C 와 같은 규율) ───────────────────────────────────
--
-- 「어느 키가 주소/일시를 담는가」를 손으로 적으면 그 목록이 곧 기억이고, 등재 전의 키는 그 목록에
-- 적힐 자격도 없다. 그래서 이 질의는 원문 객체를 펴서(`jsonb_each`) **값의 꼴로** 키를 고른다 —
-- §H 는 「스킴 또는 `//` 로 시작하는 값」, §I 는 「날짜로 시작하는 값」이다. 둘 다 전수가 나오므로
-- 18D 가 고른 키뿐 아니라 **형제 키 전부**가 같은 자리에서 보인다(허용 목록이 그 전부를 덮는지도 읽힌다).
--
-- 이름을 적는 자리는 **둘뿐**이고 둘 다 저장소에서 끌어온다(18C 와 같은 둘):
--
--   * `source_endpoint = 'NOTICE_LIST'` — `bidvector.procurement.SourceEndpoint` 의 어휘.
--     형제 질의 `policy-pack-census.sql`·`effective-round-cancel-census.sql` 이 같은 리터럴을 쓴다.
--   * `payload_fields ->> 'bidNtceNo'` · `'bidNtceOrd'` — `procurement/…/RawObservation.kt` 의
--     `NOTICE_NUMBER_RAW_KEY` · `NOTICE_ROUND_RAW_KEY`(계약에 등재된 식별자 키 둘). 원문을 공고 행에
--     붙이는 데만 쓴다.
--
-- ── 모집단 — P1 하나 (D-15 · 18C D-18 의 교훈) ────────────────────────────────
--
-- **열린 후보의 가장 늦은 공고 목록 걷기 한 행**이다. 18C 의 C0 는 여기에 표류 확인용 둘째 모집단
-- (가장 늦게 걷힌 미마스킹 행 20,000)을 더했고 그 운영 실행이 **문장 시간 상한(180s)에 가까웠다**.
-- 이 질의는 결정이 서는 모집단 하나만 본다 — 둘째 모집단이 답을 바꾸는 축이 없다(허용 목록은 후보가
-- 쓰는 주소로 정해지고, 일시의 꼴도 같은 모집단에서 읽는다).
--
-- 승자 규칙은 출하 어댑터(`JdbcAwardMethodSource.LatestWalk.winsOver`)와 **같다**: 늦은 `observed_at`,
-- 같으면 먼저 적재된 행, 그래도 같으면 작은 관측 키. 다른 규칙을 쓰면 「원문이 말하는 것」과 「코드가
-- 읽는 것」이 갈린다(16A1 계약 갱신 ①).
--
-- 보존 기한을 지난 행은 **반전 마스킹**이 지나가 계약 미등재 키가 지워져 있다
-- (`adapters/…/retention/RawPayloadMasking.kt`) — 다섯 키는 **아직 미등재**이므로 모집단은 반드시
-- **마스킹 전 행**이어야 한다. 가르는 열은 `pii_masked_at` 이고 술어는 출하 어댑터가 쓰는 것과 같은
-- 문면이다(`OpeningResultViewSql.UNMASKED_RAW_PREDICATE`).
--
-- 원문 본문(`payload`)은 **고른 행에만 PK 로 붙인다**(18C D-18 경량화 그대로) — 공고 목록 갈래 전건의
-- 본문을 실체화하지 않는다.
--
-- ── 비지 않음의 증인 (§G) ──────────────────────────────────────────────────────
--
-- §H·§I 의 선택 술어가 틀리면 두 절이 **전부 0** 으로 조용해진다 — 그 침묵과 「그런 값이 없다」가 같은
-- 값이 되지 않도록, §G 가 **술어와 무관한 분모**를 먼저 낸다(모집단 행 수 · 읽은 키-값 쌍 수 · 비어
-- 있지 않은 스칼라 값 수 · 서로 다른 키 수). §G 가 크고 §H·§I 가 0 이면 술어를 고치는 자리다.
--
-- 출력은 `|` 로 가른 줄이고 첫 칸이 절 표지다. 산출물 문서의 수는 이 출력 그대로이고 손으로 옮겨 적지
-- 않는다.
--
-- 돌리는 법(운영은 **팀장**이 돈다):
--   bash tools/census/run-readonly.sh tools/census/notice-facts-census.sql
BEGIN READ ONLY;

SET LOCAL statement_timeout = '180s';
SET LOCAL idle_in_transaction_session_timeout = '60s';

WITH
-- 이 트랜잭션의 기준 시각 하나(READ ONLY 라 `now()` 는 트랜잭션 시작 시각으로 고정이다).
asof AS (SELECT now() AS at),

-- ── 후보 모집단 — **출하 질의와 같은 두 조건** ────────────────────────────────
-- `Sql.OPEN_CANDIDATE_PREDICATE` 의 두 성질을 옮긴다: 입찰 가능 상태 집합은 `isBiddable` 이 내는
-- `{Open, Renoticed}` 이고 마감은 반개구간(`deadline_at > now()`). 출하는 상태 집합을 도메인 술어에서
-- 기계 산출해 바인드하고 시각은 주입 시계를 쓴다 — 이 질의는 통로가 인자를 받지 않으므로 둘을
-- 리터럴·`now()` 로 옮긴 **근사**다(형제 질의 둘과 같은 자리·같은 꼴).
--
-- **유효 차수(18C D-2)를 걸지 않는다.** 이 절이 묻는 것은 「원문이 그 칸을 어떤 꼴로 싣는가」이고
-- 그 답은 차수와 무관하다. 좁히면 분모만 줄어 꼴의 변종을 놓칠 수 있다.
cand AS MATERIALIZED (
  SELECT n.notice_number, n.notice_round
    FROM notice n
   WHERE n.status IN ('Open', 'Renoticed')
     AND n.deadline_at > (SELECT at FROM asof)
),

-- ── 원문 모집단 ───────────────────────────────────────────────────────────────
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
p1 AS MATERIALIZED (
  SELECT DISTINCT ON (u.no, u.ord) u.observation_key
    FROM unmasked u
    JOIN cand c ON c.notice_number = u.no AND c.notice_round = u.ord
   ORDER BY u.no, u.ord, u.observed_at DESC, u.inserted_at ASC, u.observation_key ASC
),
pop AS MATERIALIZED (
  SELECT p.observation_key, r.payload
    FROM p1 p JOIN raw_observation r USING (observation_key)
),
-- **판독 실패를 조용히 접지 않는다.** `payload` 는 TEXT(원문 바이트 그대로)라 JSON 으로 서지 않는 행이
-- 있을 수 있고, 그대로 `::jsonb` 를 걸면 질의 전체가 **한 행 때문에** 선다. 판정은
-- `pg_input_is_valid`(PostgreSQL 16)로 하고 선 행 수를 §G 가 따로 낸다.
pop_doc AS MATERIALIZED (
  SELECT observation_key,
         CASE WHEN pg_input_is_valid(payload, 'jsonb') THEN payload::jsonb END AS doc
    FROM pop
),
pop_obj AS MATERIALIZED (
  SELECT observation_key, doc FROM pop_doc WHERE doc IS NOT NULL AND jsonb_typeof(doc) = 'object'
),
-- 키 하나 · 값 하나. **중첩 값은 텍스트로 꺼내지 않는다**(그 안에 무엇이 들었는지 이 질의가 모른다).
kv AS MATERIALIZED (
  SELECT o.observation_key, e.key AS k,
         jsonb_typeof(e.value) AS vt,
         CASE WHEN jsonb_typeof(e.value) IN ('object', 'array', 'null') THEN NULL
              ELSE e.value #>> '{}' END AS v
    FROM pop_obj o, jsonb_each(o.doc) AS e
),

-- ── §H 의 선택 — **값의 꼴로** 고른다(이름 0) ─────────────────────────────────
-- 두 갈래를 함께 받는다: ⓐ 스킴으로 시작하는 값(`https:` · `mailto:` · `javascript:` 모두) ⓑ 스킴 없이
-- `//` 로 시작하는 권한부(설계 검토 우회 14 의 한 꼴 — 브라우저가 현재 스킴을 물려 쓴다).
url_kv AS MATERIALIZED (
  SELECT observation_key, k, v
    FROM kv
   WHERE v IS NOT NULL
     AND btrim(v) <> ''
     AND (v ~ '^[a-zA-Z][a-zA-Z0-9+.-]*:' OR v ~ '^//')
),
-- 권한부만 잘라낸다. 스킴 뒤 `//` 가 없으면(불투명 스킴 — `mailto:`·`javascript:`) 권한부는 NULL 이고
-- 그 사실 자체가 §H 의 읽을거리다.
url_parts AS MATERIALIZED (
  SELECT k, v,
         lower(substring(v from '^([a-zA-Z][a-zA-Z0-9+.-]*):')) AS scheme,
         CASE WHEN v ~ '^([a-zA-Z][a-zA-Z0-9+.-]*:)?//'
              THEN substring(regexp_replace(v, '^([a-zA-Z][a-zA-Z0-9+.-]*:)?//', '') from '^[^/?#]*')
         END AS authority
    FROM url_kv
),
-- 호스트 = 권한부 − 사용자 정보 − 포트. **마지막 `@` 로 가른다** — RFC 는 사용자 정보에 `@` 를
-- 허용하지 않지만 공격 꼴은 `@` 를 여럿 싣고 브라우저는 **마지막** 것을 경계로 읽는다. 여기서도 그렇게
-- 읽어야 「브라우저가 갈 호스트」를 센다.
url_host AS MATERIALIZED (
  SELECT k, v, scheme, authority,
         regexp_replace(lower(regexp_replace(coalesce(authority, ''), '^.*@', '')), ':[0-9]*$', '') AS host
    FROM url_parts
)

-- ── G. 분모 — 선택 술어와 무관한 수(비지 않음의 증인) ─────────────────────────
SELECT 'G.asof' AS k,
       to_char((SELECT at FROM asof) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI:SS') AS v,
       '질의 실행 시각(KST)' AS w
UNION ALL SELECT 'G.candidates', count(*)::text, '열린 후보 행 = 출하 후보 질의가 내는 행 수' FROM cand
UNION ALL SELECT 'G.raw_notice_list_unmasked', count(*)::text, '마스킹 전 공고 목록 갈래 원문 행' FROM unmasked
UNION ALL SELECT 'G.p1_rows', count(*)::text, '모집단 — 후보마다 가장 늦은 걷기 한 행' FROM p1
UNION ALL SELECT 'G.payload_not_object', count(*)::text,
                 'JSON 객체로 판독되지 않은 행 — §H·§I 의 모집단 밖'
            FROM pop_doc WHERE doc IS NULL OR jsonb_typeof(doc) <> 'object'
UNION ALL SELECT 'G.kv_pairs', count(*)::text, '읽은 키-값 쌍 수' FROM kv
UNION ALL SELECT 'G.kv_nonempty', count(*)::text, '비어 있지 않은 스칼라 값 수'
            FROM kv WHERE v IS NOT NULL AND btrim(v) <> ''
UNION ALL SELECT 'G.key_count', count(DISTINCT k)::text, '원문에 나타난 서로 다른 키 수' FROM kv
UNION ALL SELECT 'G.url_keys', count(DISTINCT k)::text,
                 '주소 꼴 값을 담은 키 수 — **0 이면 §H 의 술어를 고친다**' FROM url_kv
UNION ALL SELECT 'G.url_values', count(*)::text, '주소 꼴 값의 수' FROM url_kv

-- ── H. 주소 — 스킴 · 권한부 꼴 · 호스트. **주소 전문을 내지 않는다** ──────────
UNION ALL SELECT 'H.scheme.' || k || '.' || coalesce(scheme, '(스킴없음)'), count(*)::text,
                 '주소 꼴 값의 스킴 분포 — 주소는 내지 않는다'
            FROM url_host GROUP BY k, scheme
-- 권한부의 **꼴**(값이 아니라 수) — D-13 의 네 축 가운데 둘과 설계 검토 우회 14 의 글자들.
UNION ALL SELECT 'H.authority_shape.' || k, count(*)::text,
                 '권한부없음 ' || count(*) FILTER (WHERE authority IS NULL)::text ||
                 ' · 사용자정보 ' || count(*) FILTER (WHERE authority LIKE '%@%')::text ||
                 ' · 포트 ' || count(*) FILTER (WHERE authority ~ ':[0-9]*$')::text ||
                 ' · 대문자 ' || count(*) FILTER (WHERE authority <> lower(authority))::text ||
                 ' · 퍼센트 ' || count(*) FILTER (WHERE position('%' in authority) > 0)::text ||
                 ' · 끝의점 ' || count(*) FILTER (WHERE host LIKE '%.')::text ||
                 ' · 빈권한부 ' || count(*) FILTER (WHERE authority = '')::text
            FROM url_host GROUP BY k
-- 값 전체의 **글자 꼴**(설계 검토 우회 15) — 서버의 해석기와 브라우저의 해석기가 달리 읽는 글자가
-- 원문에 실제로 오는가. 값은 내지 않는다.
UNION ALL SELECT 'H.value_shape.' || k, count(*)::text,
                 '역슬래시 ' || count(*) FILTER (WHERE v ~ '[\\]')::text ||
                 ' · 공백류 ' || count(*) FILTER (WHERE v ~ '[[:space:]]')::text ||
                 ' · 제어문자 ' || count(*) FILTER (WHERE v ~ '[[:cntrl:]]')::text ||
                 ' · 비ASCII ' || count(*) FILTER (WHERE octet_length(v) <> length(v))::text
            FROM url_host GROUP BY k
-- 호스트 — **이름 꼴 관문을 지난 것만 축어로 낸다.** 관문은 DNS 라벨 문자 집합(소문자·숫자·점·붙임표,
-- 양 끝은 글자나 숫자)이고, 그 밖은 **값을 내지 않고 수만** 센다. 공개 조달 포털의 호스트 이름이라
-- 공고·업체·자연인을 가리키지 않지만, 상류가 그 칸에 다른 것을 실었을 때 그 문자열이 결과에 실리지
-- 않게 하는 자리다.
UNION ALL SELECT 'H.host.' || k || '.' || host, count(*)::text,
                 'D-13 허용 목록의 재료 — **정확 일치**로 쓸 이름'
            FROM url_host
           WHERE host ~ '^[a-z0-9]([a-z0-9.-]{0,60}[a-z0-9])?$'
           GROUP BY k, host
UNION ALL SELECT 'H.host_unsafe_shape.' || k, count(*)::text,
                 '이름 꼴 관문을 통과하지 못한 행 — **값을 내지 않는다**'
            FROM url_host
           WHERE host !~ '^[a-z0-9]([a-z0-9.-]{0,60}[a-z0-9])?$'
           GROUP BY k
UNION ALL SELECT 'H.len.' || k, max(length(v))::text || '/' || min(length(v))::text,
                 '그 키 값의 최대/최소 길이 — D-12 의 「알려진 제한」에 적는 수'
            FROM url_kv GROUP BY k

-- ── I. 일시 — 꼴 버킷. **값을 내지 않는다** ───────────────────────────────────
-- 선택은 「날짜로 시작하는 값」이다(구분자 유무를 함께 받는다). 버킷은 이 저장소가 이미 아는 꼴
-- (`"YYYY-MM-DD HH:MM:SS"` — 마감·개찰·투찰일시의 계약 형식)부터 세고, 그 밖을 **따로** 센다.
-- 「그 밖」이 0 이 아니면 그 키는 한 꼴이 아니고 D-15 가 문자열 쪽으로 간다.
UNION ALL SELECT 'I.dt_shape.' || k, count(*)::text,
                 'YMD_HMS ' || count(*) FILTER (WHERE v ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}$')::text ||
                 ' · YMD_HM ' || count(*) FILTER (WHERE v ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}$')::text ||
                 ' · YMD ' || count(*) FILTER (WHERE v ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$')::text ||
                 ' · BASIC ' || count(*) FILTER (WHERE v ~ '^[0-9]{8}([0-9]{6})?$')::text ||
                 ' · T구분 ' || count(*) FILTER (WHERE v ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}T')::text ||
                 ' · 그밖 ' || count(*) FILTER (
                     WHERE v !~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}( [0-9]{2}:[0-9]{2}(:[0-9]{2})?)?$'
                       AND v !~ '^[0-9]{8}([0-9]{6})?$'
                       AND v !~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}T')::text
            FROM kv
           WHERE v IS NOT NULL AND btrim(v) <> ''
             AND v ~ '^[0-9]{4}[-/.]?[0-9]{2}[-/.]?[0-9]{2}'
           GROUP BY k
UNION ALL SELECT 'I.dt_len.' || k, max(length(v))::text || '/' || min(length(v))::text, '최대/최소 길이'
            FROM kv
           WHERE v IS NOT NULL AND btrim(v) <> ''
             AND v ~ '^[0-9]{4}[-/.]?[0-9]{2}[-/.]?[0-9]{2}'
           GROUP BY k
-- 일시 꼴 값을 담은 키 수 — **0 이면 §I 의 술어를 고친다**(비지 않음의 증인, §G 와 같은 자리).
UNION ALL SELECT 'I.dt_keys', count(DISTINCT k)::text, '일시 꼴 값을 담은 키 수'
            FROM kv
           WHERE v IS NOT NULL AND btrim(v) <> ''
             AND v ~ '^[0-9]{4}[-/.]?[0-9]{2}[-/.]?[0-9]{2}'

ORDER BY 1;

COMMIT;
