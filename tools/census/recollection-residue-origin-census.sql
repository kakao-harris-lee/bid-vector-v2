-- chore/census-residue-origin-20261225 — **재수집 뒤에 남은 행은 언제 들어왔고 언제 걸렸는가**
-- (계약 D-1 ~ D-5) · 날짜 축 둘(ⓗ · ⓘ)은 chore/census-residue-registered-20261226 (계약 D-1 ~ D-8)
-- 이 더한 것이고 **그 행들이 재수집이 물은 날들 안에 있었는가**를 묻는다. 모집단은 형제 질의
-- `recollection-residue-census.sql` 의 둘을 옮겨 적은 것이다:
--
--   ㉠ 열린 후보 가운데 **가장 늦은 원문의 공고 종류가 취소공고**인 행(형제의 §R5 `cancel_open`).
--   ㉡ **유효 차수의 열린 후보** 가운데 공고 사실이 관측되지 않은 행(형제의 §R7 `unobserved`).
--
-- 재는 것은 모집단마다 같은 열이다 — ⓐ 행 수 · ⓑ 공고 행이 이 DB 에 처음 선 달 · ⓒ 가장 이른 ·
-- 가장 늦은 걷기의 달(원문이 붙지 않는 행은 따로 센다) · ⓓ 원문 수의 꼴 · ⓔ 가장 늦은 걷기가
-- 12-18 반입보다 뒤인가 · ⓕ 공고 행이 바로 그 마지막 걷기에서 왔는가 · ⓖ 업무구분별 · 상태별 수 ·
-- ⓗ **등록일시** · ⓘ **입찰공고일시** · ⓙ 승자 원문이 **등재분 투영 그대로**인 행의 수. ⓗ · ⓘ 는
-- 축마다 네 가지를 낸다 — 값 없음 · 꼴이 다름 · 재수집이 물은 날들과의 자리 · 날마다의 수.
--
-- **ⓙ 는 ⓗ 의 「값 없음」을 읽는 데 든다.** 원문 글자가 없는 관측에는 적재가 등재분 투영을 대신 싣고
-- (출하 `JdbcRawObservationStore.append` 의 `sourceText ?: payloadFields`), 그런 행에는 미등재 키가
-- **구조상** 있을 수 없다. 그래서 ⓗ 의 「값 없음」은 **갈래 넷**이 든 수다:
--
--   ㉮ 승자 원문이 **붙지 않은** 행(ⓒ 의 `c_without_raw` 가 그 수를 따로 낸다).
--   ㉯ 승자 원문이 **등재분 투영 그대로**인 행(ⓙ).
--   ㉰ 승자 원문이 **JSON 객체로 판독되지 않는** 행(이 질의에 자기 줄이 없다 — 아래).
--   ㉱ **응답에 그 키가 없었거나 비어 있던** 행.
--
-- 앞의 셋은 서로 겹치지 않고 모두 「값 없음」 안에 들므로, 읽는 식은 뺄셈 하나다 —
-- **`값 없음` − `c_without_raw` − `j_raw_is_projection` = ㉰ + ㉱**. ㉰ 는 형제 질의의
-- `R5.pop_unreadable` 로 읽는다(같은 거르기 · 같은 승자 규칙으로 **후보 전체**에서 세고, 이 질의의 두
-- 모집단은 그 후보의 부분집합이라 거기서 0 이면 여기서도 0 이다). 그 읽기와 이 읽기 **사이에 새 걷기가
-- 끼면** 승자가 달라질 수 있으므로 ⓔ 를 함께 본다 — 전부 「반입 앞 또는 같음」이면 그 경계 뒤의 걷기가
-- 없었다는 뜻이고, 하나라도 「반입 뒤」면 ㉰ 는 닫히지 않았다고 적는다. **이 식은 ⓗ 에만 선다** — ⓘ 의
-- 키는 등재돼 있어 투영에도 실리므로 ㉯ 가 그 축의 「값 없음」을 가르지 못한다.
--
-- **ⓗ · ⓘ 가 답하려는 물음은 하나다** — 남은 행이 그 재수집이 **물은 날들 안에** 있었는가. 밖이면 그
-- 날들만 좁게 다시 걷는 길이 열리고, 안이면 같은 축의 재수집이 그 날을 물었는데도 그 행을 다시 받지
-- 못한 것이다. **그 물음의 축은 게시일이 아니라 등록일시다** — 공고 목록 걷기는 조달청에 **하루씩**
-- 묻고(`KonepsOpenApiNoticeSource` 가 그날의 00:00 ~ 23:59 를 `inqryDiv=1` 로 묻는다), 이 서비스에서
-- 그 조회 축의 `1` 이 등록일시다. 근거 셋을 함께 든다 — `docs/runbook/m7-7f-production.md` §15
-- 「공고 목록은 **등록일시** 축이라(입찰공고정보서비스는 `1` 등록일시·`2` 공고번호)」 ·
-- `reports/evidence/m3/3h2/commands.md` 의 「`getBidPblancListInfoCnstwk`, 조회구분 1 등록일시」(공고
-- 목록 오퍼레이션에 **바로** 닿는 자리다) · `reports/evidence/m3/3a/policy-values.md` 「1:등록일시 ,
-- 2.입찰공고번호」(그 인용은 자격 원문 서브콜 절의 표이고 「이 서비스에서는 두 값뿐」을 거쳐 이어진다).
-- 게시일(ⓘ)은 **함께** 낸다 — 운영자에게 올린 선택지의 문면이 그 말이었다.
--
-- 두 축의 값은 **승자 원문의 원문 글자**에서 읽는다 — ⓕ 와 취소 판정이 쓰는 그 승자이고, 등재분
-- 투영에서 읽지 않는다. 그 투영은 **계약이 등재한 키만** 담는데(`ObservationPayloadCodec.encode`)
-- 등록일시(`rgstDt`)는 출하의 필드 계약 어디에도 행이 없다. 입찰공고일시(`bidNtceDt`)는 등재돼
-- 있지만(`FieldConcept.NOTICE_POSTED_AT`) 두 축을 섞어 읽지 않으려고 **같은 한 자리**에서 읽는다.
--
-- **까닭을 판정하지 않는다.** 다음 걸음(창을 달리 잡은 재수집 · 다른 까닭의 조사 · 그대로 두기)이
-- 갈리는 자리에 **수를 놓을** 뿐이다.
--
-- 쓰기 0. 조달청 호출 0. **식별 정보 0** — 공고번호 · 공고명 · 기관명 · 관측 키는 한 칸도 나오지
-- 않는다. 내보내는 것은 수 · 달(`YYYY-MM`) · **날**(`YYYY-MM-DD`, ⓗ · ⓘ) · 경계 시각 · 재수집이 물은
-- 날들의 두 끝 · 기준 시각과 닫힌 어휘(모집단 이름 · 꼴 이름 · 업무구분 라벨 · 상태 글자 · 창과의
-- 자리 · 값 없음 · 꼴이 다름)뿐이다. **날까지 내는 까닭**은 다음 걸음(좁은 재수집)의 단위가 날이고
-- 달만으로는 어느 날을 걸을지 서지 않기 때문이다 — 날은 공고를 가리키는 값이 아니다(하루에 서는
-- 공고가 수천이다). 시 · 분 · 초는 내지 않는다.
--
-- ── 근사라고 아는 자리(D-4) ───────────────────────────────────────────────────
--
--   * **시계가 DB 의 `now()` 다** — 읽기 통로가 인자를 받지 않는다. 출하의 주입 시계와 몇 초 다르고,
--     마감이 기준 시각과 **정확히 같은** 행이 그 사이에 산다. 형제 질의와 같은 처분으로 그 축은 재지
--     않는다.
--   * **상태 글자와 취소 값을 리터럴로 옮겼다** — 출하는 상태 집합을 도메인 술어(`isBiddable`)에서
--     기계 산출해 바인드하고, 취소 라벨은 `NoticeKind.CANCELLED` 가 든다. 상태 집합이 갈리는 날은 이
--     질의의 test 가 **집합 등식**으로, 취소 라벨이 갈리는 날은 **그 라벨로 심은 표본**이 잡는다.
--   * **ⓖ 의 두 어휘는 닫히는 방식이 다르다** — `business_division` 은 스키마의 CHECK
--     (`V17__notice_business_division.sql`)가 네 라벨로 닫지만, `notice.status` 의 CHECK 는 빈 글자만
--     막는다. 그 칸이 출력에서 닫히는 것은 **이 질의의 `IN` 거르기** 때문이다(그 거르기를 지난 행만
--     나므로 자유 글이 출력에 닿는 길이 없다).
--   * **ⓔ 의 경계가 리터럴이다** — `milestone-18.md` 가 적은 2026-12-18 반입 시각(KST 03:52, 분 단위
--     기록)이다. 경계 둘레에서 갈리지 않는 폭은 그 분이 아니라 **걷기 하나의 길이**다 — 관측 시각이
--     걷기를 시작할 때의 시계라서(아래) 경계 직전에 시작해 경계를 넘겨 쓴 걷기가 「반입 앞 또는 같음」
--     으로 떨어진다. 그날 **재수집 전체**가 05:45 ~ 05:57 로 12 분이었고(창 둘을 걸었다) 걷기
--     하나는 그보다 짧다 — 그 수는 폭이 아니라 그 위쪽이다. 이 줄은 **판정이 아니라 가름**이다:
--     경계 뒤의 걷기는 사실 칸이 생긴 코드가 쓴 걷기이고, 그날의 재수집(05:45 ~ 05:57)과 그 뒤의 정기
--     걷기를 함께 든다. 질의는 그 경계를 출력에 함께 낸다.
--   * **`created_at` 은 게시일이 아니라 그 행이 이 DB 에 처음 선 때다**(공고 표에는 게시 일시 칸이
--     없다 — ⓘ 가 내는 게시일은 공고 표가 아니라 **원문 글자**에서 읽은 값이고, 같은 행을 ⓑ 와는
--     다른 축으로 센다). 공고 행의 쓰기는 그 칸을 **열거하지 않는다** — 삽입의 열 목록(`Sql.INSERT_NOTICE`)에
--     없어 서버 기본값(`V1__schema.sql` 의 `DEFAULT now()`)이 찍고, 갱신(`Sql.UPDATE_NOTICE`)도 그 칸을
--     적지 않으며, 갱신마다 도는 트리거(`notice_revision_bump`)가 쓰는 시각 칸은 `updated_at` 하나다.
--     그래서 ⓑ 는 **다시 걷혀도 뒤로 밀리지 않는다**.
--   * **관측 시각(`observed_at`)은 그 걷기를 시작할 때 읽은 시계다** — 물은 창의 날짜도, 쪽을 받은
--     때도 아니다. 한 걷기가 시계를 한 번만 읽어 쪽 전체에 같은 값을 싣고(`KonepsWalkContext
--     .observedAt` 의 「한 걷기는 한 관측이다」), 저장이 견디는 정밀도로 자른다(`walkNameOf`).
--   * **ⓓ 가 세는 것은 원문 행의 수다** — 「걸린 횟수」보다 좁은 말이다. 관측 키가 관측 시각과 원문
--     글자를 **함께** 재료로 들므로(`ObservationKeyDerivation`) 같은 내용을 다시 받아도 행이 하나 더
--     서고, 한 걷기 안에서 같은 차수가 **내용이 다른 두 항목**으로 오면 그 한 걷기가 행 둘을 남긴다.
--     다만 세는 것은 **마스킹 전 행**뿐이라(아래 거르기) 마스킹된 걷기는 이 수에 들지 않는다.
--   * **거르기는 형제의 것 그대로다** — 후보 모집단 · 유효 차수 · 승자 규칙 · 마스킹 전 행 · 본문을
--     고른 행에만 붙이는 것. 취소 값은 앞뒤 **스페이스**를 걷고 라벨과 맞댄다(출하
--     `noticeKindObservationOf` 의 `String.trim()` 은 그보다 넓은 유니코드 공백류를 걷으므로 이 질의는
--     그만큼 좁다). 차수 비교는 문자열 비교다(`V1__schema.sql` 의 세 자리 CHECK 와 패딩하지 않는
--     `NoticeRound` — 고정 폭이면 사전순이 수치순이다). 그 거르기가 **버린 것**(판독되지 않은 원문 ·
--     미마스킹 원문이 없는 후보)은 형제 질의가 센다 — 0 이 아니면 ㉠ 의 수는 하한이다.
--   * **달은 서울 시각으로 가른다.** 값이 없는 달은 줄이 없다(0 줄을 지어내지 않는다) — 0 이어도
--     언제나 나는 줄은 모집단 행 수(ⓐ) · 「원문이 붙지 않는 행」 · ⓗ · ⓘ 의 「값 없음」과 「꼴이
--     다름」(모집단마다 · 축마다) · ⓙ 다. 그 밖의 어휘는 값이 있을 때만 줄이 난다.
--   * **두 모집단은 겹칠 수 있다** — 수집된 최고 차수이면서 가장 늦은 원문이 취소공고이고 관측 표지가
--     거짓인 행은 양쪽에 각각 한 번 든다(중복도 누락도 아니다 — 축마다 두 번 세어진다). 그래서
--     **ⓐ 둘을 더하지 않는다**: 그 합은 서로 다른 행의 수가 아니다.
--   * **ⓗ 의 축이 걷기의 축이라는 것은 문서 문면의 읽기다** — 등록일시를 읽는 출하 코드가 없어 이
--     저장소가 그것을 잰 적이 없다. 질의는 **저장된 값을 낼 뿐**이고 「창 안이면 그 걷기가 받았어야
--     한다」를 판정하지 않는다.
--   * **운영 원문에 `rgstDt` 가 차는지는 이 질의를 쓸 때 재지 않았다** — 이 저장소의 `fixtures/` 에 그 키가 없다.
--     (첫 읽기인 2026-12-26 11:31 에는 두 모집단의 모든 행에 그 값이 19 자 꼴로 찼다 — `milestone-18.md`
--     「남은 행의 등록일」. 그 읽기 한 번의 말이고, 다음 읽기에도 그렇다는 뜻이 아니다.)
--     하네스에는 있다(`CanonicalizeBlankValuesTest` 의 「실수집이 낸 형태 …」 test 가 그 키를 19 자
--     값으로 싣는다) — 실제 응답을 옮긴 것인지는 확인하지 않았다. 그래서 「값 없음」이 축마다 따로
--     나고, ⓗ 의 그 수는 **위 머리말의 뺄셈**으로 읽는다(ⓒ 의 「원문이 붙지 않는 행」과 ⓙ 를 빼고, 남는
--     것에서 ㉰ 를 형제 질의로 가른 뒤에야 「응답에 없었다」가 선다).
--   * **읽는 것은 승자 원문 하나다** — 같은 차수의 앞선 원문이 다른 값을 실었는지는 보지 않는다.
--   * **`창의 끝날` 은 날만으로 갈리지 않는 자리다** — 그날의 재수집은 05:45 ~ 05:57 에 돌았고 그 뒤에
--     등록된 것은 그 걷기에 있을 수 없는데, 질의가 내는 것은 날까지다. 그래서 그 날을 창 안으로 접지
--     않고 **따로** 센다. 창의 두 끝은 리터럴이고 출력에 함께 난다.
--   * **날은 앞 열 자이고 시각대를 바꾸지 않는다** — 값이 원천의 지역 시각(서울)이고 걷기가 묻는 단위가
--     그 지역 날이다. 꼴은 19 자(출하의 고정 폭 해석과 같은 자리 구분자)이고 숫자는 **ASCII 만** 든다.
--     꼴이 맞아도 앞 열 자가 달력의 날이 아니면 「꼴이 다름」이다. **「공백뿐」은 스페이스만 걷는다**
--     (`btrim` 의 기본 집합 — 위 취소 값 문단과 같은 좁음이고, 탭·줄바꿈·전각 공백만 든 값은 「값
--     없음」이 아니라 「꼴이 다름」으로 떨어진다).
--   * **ⓙ 는 승자 원문 하나의 성질이고 축에 매이지 않는다** — 판독되는 JSON 끼리의 `jsonb` 등식이라
--     키 차례와 공백을 타지 않는다. 승자 원문이 없거나(㉮) 판독되지 않는(㉰) 행은 **들지 않는다** —
--     그 둘은 위 뺄셈에서 따로 빠지는 갈래이고, ⓙ 가 0 이라는 것이 그 행들이 없다는 뜻은 아니다.
--     투영과 **우연히 같은** 원문 글자도 같은 수에 드는데, 그런 글자의 키 집합은 등재 키의 부분집합이라
--     미등재 키가 있을 수 없고(그래서 읽는 결론이 달라지지 않는다) — ⓙ 가 세는 것은 「투영으로 쓰였다」
--     보다 넓은 **「미등재 키가 실릴 수 없음이 보이는 행」**이다.
--
-- 출력은 `|` 로 가른 줄이고 첫 칸이 절 표지다. 산출물 문서의 수는 이 출력 그대로이고 손으로 옮겨
-- 적지 않는다.
--
-- 돌리는 법(운영은 **팀장**이 돈다):
--   bash tools/census/run-readonly.sh tools/census/recollection-residue-origin-census.sql

BEGIN READ ONLY;

SET LOCAL statement_timeout = '180s';
SET LOCAL idle_in_transaction_session_timeout = '60s';

WITH
-- 이 트랜잭션의 기준 시각 하나(READ ONLY 라 `now()` 는 트랜잭션 시작 시각으로 고정이다).
asof AS (SELECT now() AS at),

-- ⓔ 의 경계 하나 — 리터럴이고(위 머리말) 출력에도 그대로 난다.
import_at AS (SELECT timestamptz '2026-12-18 03:52:00+09' AS at),

-- 모집단 이름 둘 — 글자를 **한 자리에만** 둔다(아래 `pops` 와 `pop` 이 같은 값을 쓴다).
pop_names AS (SELECT 'cancel_open' AS cancel, 'unobserved' AS stale),
pops AS (SELECT cancel AS pop FROM pop_names UNION ALL SELECT stale FROM pop_names),

cand AS MATERIALIZED (
  SELECT n.notice_number, n.notice_round, n.created_at, n.business_division, n.status,
         n.observation_key AS row_key, n.notice_facts_observed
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
-- 승자 규칙 — 후보의 차수마다 **가장 늦은 원문 하나**(형제 질의와 같은 정렬).
p1 AS MATERIALIZED (
  SELECT DISTINCT ON (u.no, u.ord)
         u.no, u.ord, u.observation_key,
         (c.row_key = u.observation_key) AS row_from_latest_walk
    FROM raw_list u
    JOIN cand_flagged c ON c.notice_number = u.no AND c.notice_round = u.ord
   ORDER BY u.no, u.ord, u.observed_at DESC, u.inserted_at ASC, u.observation_key ASC
),
-- 걷기의 수와 양 끝 — 같은 거르기(공고 목록 갈래 · 마스킹 전)의 행만 센다.
walks AS MATERIALIZED (
  SELECT u.no, u.ord, count(*) AS walk_count,
         min(u.observed_at) AS first_walk, max(u.observed_at) AS last_walk
    FROM raw_list u
    JOIN cand_flagged c ON c.notice_number = u.no AND c.notice_round = u.ord
   GROUP BY u.no, u.ord
),
p1_doc AS MATERIALIZED (
  SELECT p.no, p.ord,
         CASE WHEN pg_input_is_valid(r.payload, 'jsonb') THEN r.payload::jsonb END AS doc
    FROM p1 p
    JOIN raw_observation r USING (observation_key)
),
-- ⓙ 가 쓰는 한 자리 — 승자 원문 글자가 **그 관측의 등재분 투영 그대로**인가(위 머리말). `CASE` 로
-- 판독되는 것만 비교한다: `AND` 는 차례를 보장하지 않아 판독되지 않는 글자에서 형변환이 선다. 판독되지
-- 않으면 NULL 이고 아래 `FILTER` 가 그 행을 세지 않는다.
p1_projection AS MATERIALIZED (
  SELECT p.no, p.ord,
         CASE WHEN pg_input_is_valid(r.payload, 'jsonb')
              THEN r.payload::jsonb = r.payload_fields END AS raw_is_projection
    FROM p1 p
    JOIN raw_observation r USING (observation_key)
),

cancel_open AS MATERIALIZED (
  SELECT d.no, d.ord
    FROM p1_doc d
   WHERE jsonb_typeof(d.doc) = 'object'
     AND btrim(d.doc ->> 'ntceKindNm') = '취소공고'
),
unobserved AS MATERIALIZED (
  SELECT e.notice_number AS no, e.notice_round AS ord
    FROM eff e
   WHERE NOT e.notice_facts_observed
),
pop AS MATERIALIZED (
  SELECT (SELECT cancel FROM pop_names) AS pop, c.no, c.ord FROM cancel_open c
  UNION ALL
  SELECT (SELECT stale FROM pop_names), s.no, s.ord FROM unobserved s
),

-- ⓗ · ⓘ 가 쓰는 창의 두 끝 — 리터럴이고(위 머리말) 출력에도 그대로 난다. 끝날을 창 안으로 접지
-- 않는 까닭은 그날의 재수집이 아침에 돌아 그 뒤에 등록된 것이 그 걷기에 있을 수 없기 때문이다.
walk_window AS (SELECT date '2026-11-18' AS opens, date '2026-12-18' AS last_day),

-- 축 이름과 **원문 키**도 한 자리에만 둔다(`pop_names` 와 같은 규율). 이 키는 승자 원문의 원문
-- 글자에서 읽는 이름이고 등재분 투영의 칸 이름이 아니다 — 등록일시는 그 투영에 아예 없다.
date_axes AS (
  SELECT 'h_registered_at' AS axis, 'rgstDt' AS raw_key
  UNION ALL SELECT 'i_posted_at', 'bidNtceDt'
),

-- 모집단 × 축의 행 **전수** — 승자 원문이 없는 행도 든다(그 행은 아래에서 「값 없음」이 된다).
-- 읽는 자리는 `p1_doc` 하나다(ⓕ 와 취소 판정이 쓰는 그 승자의 원문 글자).
dated AS MATERIALIZED (
  SELECT g.pop, x.axis,
         CASE WHEN jsonb_typeof(d.doc) = 'object' THEN d.doc ->> x.raw_key END AS raw_value
    FROM pop g
    CROSS JOIN date_axes x
    LEFT JOIN p1_doc d ON d.no = g.no AND d.ord = g.ord
),

-- 가르는 식도 **한 자리**다 — 값 없음 · 꼴이 다름 · 날을 모집단마다 적으면 한쪽만 고친 날이 온다.
-- 숫자 자리에 `\d` 를 쓰지 않는 것은 그 집합이 로캘을 타서 ASCII 밖의 숫자를 함께 받기 때문이다.
judged AS MATERIALIZED (
  SELECT t.pop, t.axis,
         (t.raw_value IS NULL OR btrim(t.raw_value) = '') AS absent,
         CASE WHEN t.raw_value ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}$'
                   AND pg_input_is_valid(left(t.raw_value, 10), 'date')
              THEN (left(t.raw_value, 10))::date END AS day
    FROM dated t
),

-- 재는 일곱의 식은 **한 자리**다 — 모집단마다 적으면 한쪽만 고친 날 두 수가 서로 다른 자를 쓴다.
-- 원문이 하나도 붙지 않은 행에서는 ⓒ ~ ⓕ 가 NULL 이고, 그 행은 아래에서 **따로** 센다(NULL 을
-- 어느 어휘로도 접지 않는다 — 접으면 「원문이 없다」가 「경계 앞이다」로 읽힌다).
measured AS MATERIALIZED (
  SELECT g.pop,
         to_char(c.created_at AT TIME ZONE 'Asia/Seoul', 'YYYY-MM') AS created_month,
         to_char(w.first_walk AT TIME ZONE 'Asia/Seoul', 'YYYY-MM') AS first_walk_month,
         to_char(w.last_walk  AT TIME ZONE 'Asia/Seoul', 'YYYY-MM') AS last_walk_month,
         CASE WHEN w.walk_count IS NULL THEN NULL
              WHEN w.walk_count = 1  THEN '1회'
              WHEN w.walk_count <= 3 THEN '2~3회'
              ELSE '4회 이상' END AS walk_shape,
         CASE WHEN w.last_walk IS NULL THEN NULL
              WHEN w.last_walk > (SELECT at FROM import_at) THEN '반입 뒤'
              ELSE '반입 앞 또는 같음' END AS walk_vs_import,
         CASE WHEN p.row_from_latest_walk IS NULL THEN NULL
              WHEN p.row_from_latest_walk THEN '그 걷기에서'
              ELSE '다른 걷기에서' END AS row_origin,
         coalesce(c.business_division, '(없음)') AS division,
         c.status,
         (w.walk_count IS NULL) AS without_raw
    FROM pop g
    JOIN cand_flagged c ON c.notice_number = g.no AND c.notice_round = g.ord
    LEFT JOIN walks w ON w.no = g.no AND w.ord = g.ord
    LEFT JOIN p1 p     ON p.no = g.no AND p.ord = g.ord
)

-- ── 기준 시각과 경계 ──────────────────────────────────────────────────────────
SELECT 'R.asof' AS k,
       to_char((SELECT at FROM asof) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI:SS') AS v,
       '질의 실행 시각(KST)' AS w
UNION ALL SELECT 'R.import_boundary',
                 to_char((SELECT at FROM import_at) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI'),
                 'ⓔ 가 가르는 경계(KST) — 2026-12-18 반입 시각이고 근사다(머리말)'

-- ── ⓐ 모집단 행 수 — 0 이어도 언제나 난다 ─────────────────────────────────────
UNION ALL SELECT s.pop || '.a_rows', count(m.pop)::text,
                 '모집단 행 수 — 형제 질의의 `R5.cancel_open` · `R7.facts_unobserved` 와 같다'
            FROM pops s LEFT JOIN measured m ON m.pop = s.pop GROUP BY s.pop

-- ── ⓑ 처음 들어온 달 ──────────────────────────────────────────────────────────
UNION ALL SELECT pop || '.b_created_month.' || created_month, count(*)::text,
                 '공고 행이 이 DB 에 처음 선 달(KST) — 게시일이 아니고, 다시 걷혀도 뒤로 밀리지 않는다'
            FROM measured GROUP BY 1

-- ── ⓒ 걷기의 양 끝과, 원문이 붙지 않는 행 ─────────────────────────────────────
UNION ALL SELECT pop || '.c_first_walk_month.' || first_walk_month, count(*)::text,
                 '그 차수에 붙은 공고 목록 원문(마스킹 전) 가운데 가장 이른 걷기의 달(KST)'
            FROM measured WHERE first_walk_month IS NOT NULL GROUP BY 1
UNION ALL SELECT pop || '.c_last_walk_month.' || last_walk_month, count(*)::text,
                 '같은 원문 가운데 가장 늦은 걷기의 달(KST)'
            FROM measured WHERE last_walk_month IS NOT NULL GROUP BY 1
UNION ALL SELECT s.pop || '.c_without_raw', (count(m.pop) FILTER (WHERE m.without_raw))::text,
                 '그 거르기의 원문이 하나도 붙지 않은 행 — ⓒ ~ ⓕ 가 그 행을 보지 못한다(0 이어도 난다)'
            FROM pops s LEFT JOIN measured m ON m.pop = s.pop GROUP BY s.pop

-- ── ⓓ 원문 수의 꼴 ────────────────────────────────────────────────────────────
UNION ALL SELECT pop || '.d_walk_shape.' || walk_shape, count(*)::text,
                 '그 차수에 붙은 원문 수의 꼴 — 걸린 횟수가 아니라 원문 행의 수다(머리말)'
            FROM measured WHERE walk_shape IS NOT NULL GROUP BY 1

-- ── ⓔ 가장 늦은 걷기와 반입 경계 ──────────────────────────────────────────────
UNION ALL SELECT pop || '.e_last_walk_vs_import.' || walk_vs_import, count(*)::text,
                 '가장 늦은 걷기가 `R.import_boundary` 보다 뒤인가 — 판정이 아니라 가름이다'
            FROM measured WHERE walk_vs_import IS NOT NULL GROUP BY 1

-- ── ⓕ 공고 행이 선 걷기 ───────────────────────────────────────────────────────
UNION ALL SELECT pop || '.f_row_from_latest_walk.' || row_origin, count(*)::text,
                 '공고 행의 관측 키가 가장 늦은 원문의 것과 같은가 — ⓔ 와 함께 읽는다'
            FROM measured WHERE row_origin IS NOT NULL GROUP BY 1

-- ── ⓖ 업무구분과 상태 ─────────────────────────────────────────────────────────
UNION ALL SELECT pop || '.g_division.' || division, count(*)::text,
                 '업무구분 라벨별 수(닫힌 어휘 — 칸이 비면 `(없음)`)'
            FROM measured GROUP BY 1
UNION ALL SELECT pop || '.g_status.' || status, count(*)::text,
                 '상태 글자별 수(닫힌 어휘 — 모집단의 상태 집합은 위 리터럴이다)'
            FROM measured GROUP BY 1

-- ── 재수집이 물은 날들의 두 끝 ────────────────────────────────────────────────
UNION ALL SELECT 'R.walk_window_opens',
                 to_char((SELECT opens FROM walk_window), 'YYYY-MM-DD'),
                 'ⓗ · ⓘ 가 가르는 날들의 첫날(KST) — 리터럴이고 근사다(머리말)'
UNION ALL SELECT 'R.walk_window_last_day',
                 to_char((SELECT last_day FROM walk_window), 'YYYY-MM-DD'),
                 '같은 날들의 끝날 — 그날의 재수집이 아침에 돌아 따로 센다(머리말)'

-- ── ⓗ · ⓘ 값 없음과 꼴이 다름 — 모집단마다 · 축마다 0 이어도 난다 ───────────────
UNION ALL SELECT s.pop || '.' || x.axis || '.값 없음',
                 (count(j.pop) FILTER (WHERE j.absent))::text,
                 '승자 원문이 없다 · 원문 글자가 JSON 객체가 아니다 · 키가 없다 · JSON null · 공백뿐(0 이어도 난다)'
            FROM pops s CROSS JOIN date_axes x
            LEFT JOIN judged j ON j.pop = s.pop AND j.axis = x.axis GROUP BY 1
UNION ALL SELECT s.pop || '.' || x.axis || '.꼴이 다름',
                 (count(j.pop) FILTER (WHERE NOT j.absent AND j.day IS NULL))::text,
                 '값은 있는데 19 자 꼴이 아니거나 앞 열 자가 달력의 날이 아니다(0 이어도 난다)'
            FROM pops s CROSS JOIN date_axes x
            LEFT JOIN judged j ON j.pop = s.pop AND j.axis = x.axis GROUP BY 1

-- ── ⓗ · ⓘ 창과의 자리와 날마다의 수 — 값이 있는 행만 ───────────────────────────
UNION ALL SELECT j.pop || '.' || j.axis || '_window.' ||
                 CASE WHEN j.day <  (SELECT opens    FROM walk_window) THEN '창 앞'
                      WHEN j.day <  (SELECT last_day FROM walk_window) THEN '창 안'
                      WHEN j.day =  (SELECT last_day FROM walk_window) THEN '창의 끝날'
                      ELSE '창 뒤' END,
                 count(*)::text,
                 '그 날이 재수집이 물은 날들의 어디인가 — 판정이 아니라 가름이다(머리말)'
            FROM judged j WHERE j.day IS NOT NULL GROUP BY 1
UNION ALL SELECT j.pop || '.' || j.axis || '_day.' || to_char(j.day, 'YYYY-MM-DD'),
                 count(*)::text,
                 '그 날의 행 수 — 다음 걸음의 단위가 날이다(시 · 분 · 초는 내지 않는다)'
            FROM judged j WHERE j.day IS NOT NULL GROUP BY 1

-- ── ⓙ 승자 원문이 등재분 투영 그대로인 행 — 0 이어도 언제나 난다 ───────────────
UNION ALL SELECT s.pop || '.j_raw_is_projection',
                 (count(g.pop) FILTER (WHERE q.raw_is_projection))::text,
                 '승자 원문 글자가 그 관측의 등재분 투영과 같은 행 — 미등재 키가 실릴 수 없는 행이다(0 이어도 난다)'
            FROM pops s
            LEFT JOIN pop g ON g.pop = s.pop
            LEFT JOIN p1_projection q ON q.no = g.no AND q.ord = g.ord GROUP BY s.pop
ORDER BY 1;

COMMIT;
