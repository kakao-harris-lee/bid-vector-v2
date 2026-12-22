-- M19/19B — **요건 수집 후보의 앞 수와 뒤 수**(19B scope D-10). 재는 것 넷:
--
--   ㉠ **지금 조건의 후보** — 마감 구간 하나뿐인 모집단(§B `before`). 상태 조건도 차수 조건도
--      없고 **구간의 양 끝을 포함한다**(검색 계약의 술어가 `deadline_at >= ?` 와 `<= ?` 다).
--   ㉡ **좁힌 뒤의 후보** — 출하 술어(`CandidateSql.OPEN_CANDIDATE_PREDICATE` 의 성질 셋)에
--      마감 상한을 더한 것(§B `after`).
--   ㉢ **빠진 수의 분해**와 잔차(§C) — 상태 때문 · 낡은 차수 때문 · 둘 다 · 하한의 한 점. 넷은
--      서로 겹치지 않고 `before − after` 를 덮으므로 `C.residual` 이 **0 이어야 한다**. 0 이
--      아니면 이 질의의 분해가 틀린 것이고 ㉠㉡ 의 수도 믿지 않는다.
--   ㉣ **좁힌 뒤 가운데 요건 헤더가 이미 있는 수와 남은 수**(§D) — 타이머가 돈 뒤 날을 두고 다시
--      세면 창 전체의 진도가 이 둘로 선다(「며칠」의 답은 아니다 — 남은 수의 설명 칸이 사유를 든다).
--
-- 쓰기 0. 조달청 호출 0. **식별 정보 0** — 공고번호 · 공고명 · 기관명은 한 칸도 결과에 나오지
-- 않는다. 내보내는 것은 수와 기준 시각뿐이다.
--
-- ── 근사라고 아는 자리 ────────────────────────────────────────────────────────
--
--   * **시계가 둘이다.** 출하는 **주입된 시계**를 쓰고(run 의 생성 시각 하나) 이 질의는 DB 의
--     `now()` 를 쓴다(읽기 통로가 인자를 받지 않는다). 그 둘은 몇 초 다르다 — 차수를 읽는 데는
--     뜻이 없고, 그래서 「하한의 한 점」 계수는 이 질의에서 **늘 0 에 가깝다**(그 축을 재는
--     자리는 실 DB test 다).
--   * **상태 글자를 리터럴로 옮겼다.** 출하는 상태 집합을 도메인 술어(`isBiddable`)에서 기계
--     산출해 바인드한다 — 형제 질의 `effective-round-cancel-census.sql` ·
--     `candidate-scope-census.sql` 와 같은 자리 · 같은 꼴이고, 그 집합이 갈리는 날을
--     `RequirementCandidateCensusParityTest` 의 상태 집합 등식이 잡는다.
--   * **창 일수가 리터럴이다.** 운영 래퍼가 받는 `--deadline-window-days` 와 같아야 하고, 그
--     등식도 같은 test 가 잰다(운영 argv 의 정본은 `config/quality/runbook-prod-path-lines.txt`).
--   * **뒤 수는 평가 후보 수가 아니다.** 평가 쪽에는 마감 **상한이 없고**(창 30일이 여기만 있다)
--     전략 사전 거르기가 그쪽에만 있다. 두 수를 맞대지 않는다.
--
-- 차수 비교가 문자열 비교로 서는 근거는 형제 질의와 같다 — `V1__schema.sql` 의
-- `CHECK (notice_round ~ '^[0-9]{3}$')` 와 패딩하지 않는 `sharedkernel.NoticeRound` 다(고정 폭이면
-- 사전순이 수치순이다).
--
-- 출력은 `|` 로 가른 줄이고 첫 칸이 절 표지다. 산출물 문서의 수는 이 출력 그대로이고 손으로 옮겨
-- 적지 않는다.
BEGIN READ ONLY;

SET LOCAL statement_timeout = '180s';
SET LOCAL idle_in_transaction_session_timeout = '60s';

WITH
-- 이 트랜잭션의 기준 시각 하나(READ ONLY 라 `now()` 는 트랜잭션 시작 시각으로 고정이다).
asof AS (SELECT now() AS at),

-- 창의 두 끝. 하한은 기준 시각이고 상한은 창 일수를 더한 자리다 — 이 질의의 `before` 는 **양 끝을
-- 포함하고**(지금 조건 그대로), `after` 는 하한을 반개구간으로 좁힌다(출하 술어의 성질).
win AS (SELECT (SELECT at FROM asof) AS lo, (SELECT at FROM asof) + interval '30 days' AS hi),

-- ㉠ 지금 조건 — 마감 구간 하나뿐이다.
before_rows AS MATERIALIZED (
  SELECT n.notice_number, n.notice_round, n.status, n.deadline_at
    FROM notice n
   WHERE n.deadline_at >= (SELECT lo FROM win)
     AND n.deadline_at <= (SELECT hi FROM win)
),

-- 유효 차수 — 모집단이 `notice` **전체**이고 상태·마감 조건이 없다(그것이 요점이다: 조건을 걸면
-- 가장 높은 차수가 취소·종료일 때 낮은 차수가 되살아난다).
top_all AS MATERIALIZED (
  SELECT notice_number, max(notice_round) AS top_round FROM notice GROUP BY notice_number
),

-- 성질 셋을 **행마다 따로** 든다 — 아래 분해가 그 세 칸의 논리곱으로만 선다.
flagged AS MATERIALIZED (
  SELECT b.notice_number,
         (b.status IN ('Open', 'Renoticed'))        AS status_ok,
         (b.notice_round = ta.top_round)            AS round_ok,
         (b.deadline_at > (SELECT lo FROM win))     AS lower_ok,
         b.notice_round
    FROM before_rows b
    JOIN top_all ta ON ta.notice_number = b.notice_number
),
after_rows AS MATERIALIZED (
  SELECT notice_number, notice_round FROM flagged WHERE status_ok AND round_ok AND lower_ok
)

-- ── A. 기준 시각과 창 ─────────────────────────────────────────────────────────
SELECT 'A.asof' AS k,
       to_char((SELECT at FROM asof) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI:SS') AS v,
       '질의 실행 시각(KST) — 창의 하한이다' AS w
UNION ALL SELECT 'A.window_days',
                 (extract(epoch FROM ((SELECT hi FROM win) - (SELECT lo FROM win))) / 86400)::bigint::text,
                 '창 일수 — 운영 래퍼의 --deadline-window-days 와 같아야 한다'

-- ── B. 앞 수와 뒤 수 ──────────────────────────────────────────────────────────
UNION ALL SELECT 'B.before', count(*)::text,
                 '지금 조건의 후보 행 — 마감 구간의 **양 끝 포함**, 상태·차수 조건 없음'
            FROM before_rows
UNION ALL SELECT 'B.after', count(*)::text,
                 '좁힌 뒤의 후보 행 — 출하 술어(상태·반개구간 하한·유효 차수) + 마감 상한'
            FROM after_rows

-- ── C. 빠진 수의 분해 — 넷은 겹치지 않고 B.before − B.after 를 덮는다 ─────────
-- 「하한의 한 점」이 먼저다: 그 행은 다른 성질을 함께 어겨도 이 칸으로 센다(그래야 넷이 분할이다).
UNION ALL SELECT 'C.dropped_status_only', count(*)::text,
                 '입찰할 수 없는 상태 때문에만 빠진 행'
            FROM flagged WHERE lower_ok AND NOT status_ok AND round_ok
UNION ALL SELECT 'C.dropped_stale_round_only', count(*)::text,
                 '낡은 차수 때문에만 빠진 행 — 그 번호의 더 높은 차수가 수집돼 있다'
            FROM flagged WHERE lower_ok AND status_ok AND NOT round_ok
UNION ALL SELECT 'C.dropped_both', count(*)::text,
                 '상태와 낡은 차수 **둘 다**'
            FROM flagged WHERE lower_ok AND NOT status_ok AND NOT round_ok
UNION ALL SELECT 'C.dropped_lower_bound_point', count(*)::text,
                 '마감이 기준 시각과 **정확히 같은** 행 — 지금 조건은 담고 출하 술어는 뺀다(반개구간)'
            FROM flagged WHERE NOT lower_ok
UNION ALL SELECT 'C.residual',
                 ((SELECT count(*) FROM before_rows)
                  - (SELECT count(*) FROM after_rows)
                  - (SELECT count(*) FROM flagged WHERE lower_ok AND NOT status_ok AND round_ok)
                  - (SELECT count(*) FROM flagged WHERE lower_ok AND status_ok AND NOT round_ok)
                  - (SELECT count(*) FROM flagged WHERE lower_ok AND NOT status_ok AND NOT round_ok)
                  - (SELECT count(*) FROM flagged WHERE NOT lower_ok))::text,
                 '**0 이어야 한다** — 0 이 아니면 분해가 틀렸고 위 수도 믿지 않는다'

-- ── D. 좁힌 뒤의 남은 몫 ──────────────────────────────────────────────────────
UNION ALL SELECT 'D.after_stored', count(*)::text,
                 '좁힌 뒤 가운데 요건 헤더가 **이미 있는** 행(수집·실패 둘 다) — 호출을 쓰지 않는다'
            FROM after_rows a
           WHERE EXISTS (SELECT 1 FROM notice_requirement r
                          WHERE r.notice_number = a.notice_number AND r.notice_round = a.notice_round)
UNION ALL SELECT 'D.after_remaining', count(*)::text,
                 '좁힌 뒤 가운데 아직 비어 있는 행 — 하루 몫으로 나눈 값은 유입을 뺀 수라 「며칠」의 답이 아니다'
            FROM after_rows a
           WHERE NOT EXISTS (SELECT 1 FROM notice_requirement r
                              WHERE r.notice_number = a.notice_number AND r.notice_round = a.notice_round)
ORDER BY 1;

COMMIT;
