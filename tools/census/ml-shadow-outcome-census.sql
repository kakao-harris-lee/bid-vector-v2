-- chore/census-eval-overlap — **ML shadow 기록의 결말**(계약 D-2). 재는 것 넷:
--
--   ㉠ 전체 행 수 · run 수 · 가장 이른 기록과 가장 늦은 기록의 시각(§A).
--   ㉡ **결말 × 사유별 수**(§B) — run 마침 줄은 서빙이 측정 불가로 답한 것까지만 말하고 사유의
--      내역은 줄에 없다. 그 내역이 이 절이다.
--   ㉢ 최근 **이레**의 날짜 × 결말별 수(§C).
--   ㉣ **업무구분 × 결말별 수**(§D) — 기록의 공고 키로 공고 표에 이어 붙인다. 이어 붙지 않는 행은
--      따로 센다(`E.not_joined`).
--
-- 쓰기 0. 조달청 호출 0. **식별 정보 0** — 공고번호 · 공고명 · 기관명 · 상호 · 계정 id 는 한 칸도
-- 결과에 나오지 않는다. 내보내는 것은 수와 시각, 그리고 닫힌 어휘(결말 · 사유 · 업무구분)뿐이다.
-- `run_id` 와 `correlation_id` 도 **수만** 내고 값은 내지 않는다.
--
-- ── 근사라고 아는 자리 ────────────────────────────────────────────────────────
--
--   * **시계가 DB 의 `now()` 다**(읽기 통로가 인자를 받지 않는다). §C 의 「최근 이레」는 그 시각에서
--     거꾸로 센 구간이고 run 의 주입 시계와 몇 초 다르다 — 구간의 끝에 걸친 행이 그 차이로 갈릴 수
--     있다. 날 라벨은 `created_at` 을 KST 로 본 것이고 그 칸은 **DB 가 찍는다**(V31 — 앱 역할은 그
--     열을 지정할 수 없다).
--   * **결말·사유 어휘를 이 파일이 열거하지 않는다.** 값은 `GROUP BY` 로 꺼낼 뿐이다 — 어휘의 정본은
--     V31 의 CHECK 이고 Kotlin 매퍼와의 등식은 `JdbcMlShadowRecordStoreTest` 가 잰다. 열거하면
--     어휘가 느는 날 이 파일이 조용히 낡는다.
--   * **업무구분은 공고 행의 저장 꼴 그대로다.** 복원이 그 라벨을 도메인 어휘로 바꾸지만 이 질의는
--     문자열을 그대로 묶는다 — 어휘 밖 값이 있으면 그 칸이 그대로 나온다(닫힌 어휘로 서는지는 복원
--     경로가 진다).
--   * **이어 붙지 않는 행은 「공고가 없다」이지 「예측이 틀렸다」가 아니다.** V31 은 공고 FK 를 일부러
--     뺐다 — 공고는 보존 기한에 파기되고 이 기록은 그 뒤에도 「그때 무엇을 예측했는가」로 남는다.
--   * **계정 K 개가 같은 공고를 평가하면 행도 K 개다**(V31 머리말 — 가격 경로는 계정과 무관하다).
--     이 질의는 그 중복을 접지 않는다: 여기 수는 **기록 행의 수**이고, 접는 술어는 읽는 쪽의 결정이다.
--
-- 출력은 `|` 로 가른 줄이고 첫 칸이 절 표지다. 산출물 문서의 수는 이 출력 그대로이고 손으로 옮겨
-- 적지 않는다.
BEGIN READ ONLY;

SET LOCAL statement_timeout = '180s';
SET LOCAL idle_in_transaction_session_timeout = '60s';

WITH
-- 이 트랜잭션의 기준 시각 하나(READ ONLY 라 `now()` 는 트랜잭션 시작 시각으로 고정이다).
asof AS (SELECT now() AS at),

-- 기록 한 행마다 **집계에 쓰는 칸만** 든다. 공고는 바깥 조인이고 이어 붙었는지를 칸 하나가 든다.
rec AS MATERIALIZED (
  SELECT s.run_id, s.outcome, s.reason, s.created_at,
         n.business_division,
         (n.notice_number IS NOT NULL) AS notice_joined
    FROM ml_shadow_prediction s
    LEFT JOIN notice n
      ON n.notice_number = s.notice_number AND n.notice_round = s.notice_round
)

-- ── A. 전수와 run — ㉠ ────────────────────────────────────────────────────────
SELECT 'A.asof' AS k,
       to_char((SELECT at FROM asof) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI:SS') AS v,
       '질의 실행 시각(KST) — §C 의 창이 여기서 거꾸로 선다' AS w
UNION ALL SELECT 'A.rows', count(*)::text, 'shadow 기록 행 전수' FROM rec
UNION ALL SELECT 'A.runs', count(DISTINCT run_id)::text, '서로 다른 run 수(값은 내지 않는다)' FROM rec
UNION ALL SELECT 'A.first_recorded',
                 coalesce(to_char(min(created_at) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI'), '(없음)'),
                 '가장 이른 기록(KST)' FROM rec
UNION ALL SELECT 'A.last_recorded',
                 coalesce(to_char(max(created_at) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI'), '(없음)'),
                 '가장 늦은 기록(KST)' FROM rec

-- ── B. 결말 × 사유 — ㉡ ───────────────────────────────────────────────────────
UNION ALL SELECT 'B.outcome_reason.' || outcome || '.' || coalesce(reason, '(없음)'), count(*)::text,
                 '결말 × 사유별 수 — 사유가 없는 결말은 `(없음)` 으로 묶인다(V31 의 짝 CHECK)'
            FROM rec GROUP BY outcome, reason

-- ── C. 최근 이레의 날짜 × 결말 — ㉢ ───────────────────────────────────────────
UNION ALL SELECT 'C.day_outcome.' || to_char(created_at AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD')
                   || '.' || outcome,
                 count(*)::text,
                 '최근 이레의 날(KST) × 결말별 수 — 창 밖의 행은 이 절에 들지 않는다'
            FROM rec WHERE created_at >= (SELECT at FROM asof) - interval '7 days'
           GROUP BY 1

-- ── D. 업무구분 × 결말 — ㉣ ───────────────────────────────────────────────────
UNION ALL SELECT 'D.division_outcome.' || coalesce(business_division, '(없음)') || '.' || outcome,
                 count(*)::text,
                 '공고 표에 이어 붙은 행의 업무구분 × 결말별 수(업무구분이 빈 공고는 `(없음)`)'
            FROM rec WHERE notice_joined GROUP BY 1

-- ── E. 이어 붙지 않는 행 — ㉣ 의 나머지 ───────────────────────────────────────
UNION ALL SELECT 'E.not_joined', count(*)::text,
                 '공고 표에 이어 붙지 않는 기록 행 — §D 의 모집단 밖이다(공고가 파기됐거나 없다)'
            FROM rec WHERE NOT notice_joined
ORDER BY 1;

COMMIT;
