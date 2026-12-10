-- M18/18E — 담기 취소(계약 갱신 ① D-10 · D-15). `bid_case` 와 `bid_case_transition` 의
-- **어휘 CHECK 넷만** 다시 선언한다: 건의 상태 · 타임라인의 출발 · 도착 · 명령이다.
--
-- 번호는 D-6A1-12 의 정의를 따른다(「PR 시점 main 최대 번호보다 크고, 병행 레인이 선점 통보한
-- 번호를 피한다」) — 착수 시점 main 최대는 V33 이고, 이 브랜치가 쌓인 18D 가 V34 를 썼으며,
-- 병행 레인(18A·18B·18C·18R-1·18R-2·18R-3) 최대는 V33 이고 선점 통보는 없다(18C 는 마이그레이션을
-- 만들지 않는다). PR 직전에 그 정의대로 재확인한다.
--
-- =============================================================================
-- 왜 이 마이그레이션이 필요한가
--
-- 담기만 한 건을 입찰함에서 빼는 자리가 없었다. 나갈 길이 「나중에」(리마인드 시각이 필수)와
-- 「건너뜀」(사유가 필수이고 되돌릴 수 없다) 둘뿐이라, 잘못 눌러 담은 건을 치우려면 사유를 지어
-- 적고 그 공고를 영영 잃었다. 새 상태는 **삭제가 아니다** — 행과 타임라인이 남고, 같은 공고를
-- 다시 담으면 같은 건이 「관심」으로 되살아난다.
--
-- 호출 쪽 어휘(Kotlin `BidStateTag`·`BidCommandTag`)와 이 CHECK 가 **같은 집합**이라는 등식은
-- `BidCaseIntegrityTest` 가 제약 정의(`pg_get_constraintdef`)에서 어휘를 읽어 잰다 — 한쪽만
-- 늘리면 빌드가 붉다(V24 의 선례와 같은 축이고, 그 붉음을 이 slice 가 먼저 실측했다).
--
-- **열 · 유일 · 외래 키 · 색인 · 트리거 · 권한 변경 0 이고 저장된 행을 고치는 문장이 없다.**
-- 전이가 쓰는 열(`state`·`case_version`·`updated_at`)은 V21 의 열 단위 GRANT 에 이미 있고,
-- `deadline_at` 은 그 밖이다 — 되살림이 담을 때의 마감 사본을 고치지 않는다는 뜻이고, 유효 마감은
-- 「공고 행이 있으면 그 값」이라 그 사본이 낡아도 판정은 공고를 본다.
--
-- **손대지 않는 제약과 그 사유**(상태별 필수 칸 · 사유 축을 전수로 확인했다):
--  · `bid_case_deferred_requires_remind`·`_skipped_requires_reason`·`_awaiting_requires_opening`·
--    `_review_requires_due` — 새 상태는 그 네 상태가 아니라 전건 통과한다.
--  · `bid_case_reason_only_when_skipped` — 「건너뜀이 아니면 사유는 NULL」이다. **이미 우리가
--    원하는 것을 진다**: 뺀 건에 사유가 남으면 표가 거부한다(사유를 묻지 않는다는 결정을 표가
--    거드는 자리다).
--  · `bid_case_transition_reason_required` — 사유를 **요구하는** 명령은 그대로 둘(건너뜀 · 결과
--    정정)이다. 새 명령 둘은 그 목록 밖이라 사유를 요구하지 않는다.
--  · `bid_case_transition_actor_pair`·`_retroactive_origin` — 주체 짝과 소급 출처는 무관하다.
--
-- **제약 이름을 유지한다.** 넷 다 무명 열 제약이라 PostgreSQL 이 지은 이름(`<표>_<열>_check`)을
-- 그대로 다시 세운다. 그래서 제약 **개수**를 세는 스냅샷 래칫(`CleanMigrationCheckTest` — 이 두 표는
-- 11 과 10)이 그대로 성립하고, 이름이 바뀌어 어휘 등식 test 의 조회가 빗나가는 일도 없다.
--
-- **`DROP CONSTRAINT` 에 `IF EXISTS` 를 붙이지 않는다**(V24 의 사유 그대로). 이름 추측이 틀렸다면
-- 그 자리에서 마이그레이션이 **실패해야 한다** — 붙이면 옛 제약이 남은 채 새 제약이 더해지고, 그
-- 상태는 「어휘를 가두는 정의가 둘」이라 어휘 등식 test 가 간접적으로만 잡는다.
--
-- **검증을 별 문장으로 떼지 않는다**(`NOT VALID` + `VALIDATE CONSTRAINT` 를 쓰지 않는다). 어휘를
-- **넓히기만** 하므로 기존 값은 전부 새 상위집합의 원소이고 검증은 실패할 수 없다. 떼면 제약의
-- 문면에 `NOT VALID` 가 붙어 어휘 등식 test 와 렌더링 고정점 test 의 입력이 달라진다.
--
-- **잠금과 스캔의 실제 비용**: `ADD CONSTRAINT … CHECK` 는 그 표의 `ACCESS EXCLUSIVE` 를 쥐고
-- **전 행을 검증 스캔**한다 — 비용은 행 수에 비례하고, 그 동안 그 표의 읽기·쓰기가 전부 막힌다.
-- `bid_case_transition` 은 append-only 라 전이마다 자라는 쪽이다(크기의 근거가 없으므로 「짧다」고
-- 적지 않는다). 아래 상한은 **잠금을 얻기까지만** 묶는다 — 얻은 뒤의 스캔 시간은 묶지 않는다.
-- 상한을 두는 값은 그 대기가 곧 **기동 정지**(migrate 가 기동의 부수효과다)인 것을 「실패」로
-- 바꾸는 것이다.
-- =============================================================================

SET LOCAL lock_timeout = '5s';

-- ① 건의 상태 어휘.
ALTER TABLE bid_case DROP CONSTRAINT bid_case_state_check;

ALTER TABLE bid_case
    ADD CONSTRAINT bid_case_state_check CHECK (state IN (
        'WATCHING',
        'DEFERRED',
        'PRICE_RECEIVED',
        'BID_PLANNED',
        'BID_RECORDED',
        'AWAITING_OPENING',
        'OPENED_PROVISIONAL_FIRST',
        'OPENED_OUT_OF_RANK',
        'UNDER_QUALIFICATION_REVIEW',
        'WON',
        'LOST',
        'FAILED_OR_REBID',
        'SKIPPED',
        'REMOVED_FROM_BID_BOX',
        'DEADLINE_PASSED_UNRECORDED'
    ));

-- ② 타임라인의 출발 상태 — 생성 전이만 NULL 이다(그 규칙은 그대로다: 되살림은 **자기 명령**이고
--    여는 명령을 다시 쓰지 않으므로 출발 상태가 있는 `ADD_TO_BID_BOX` 줄이 생기지 않는다).
ALTER TABLE bid_case_transition DROP CONSTRAINT bid_case_transition_from_state_check;

ALTER TABLE bid_case_transition
    ADD CONSTRAINT bid_case_transition_from_state_check CHECK (from_state IN (
        'WATCHING',
        'DEFERRED',
        'PRICE_RECEIVED',
        'BID_PLANNED',
        'BID_RECORDED',
        'AWAITING_OPENING',
        'OPENED_PROVISIONAL_FIRST',
        'OPENED_OUT_OF_RANK',
        'UNDER_QUALIFICATION_REVIEW',
        'WON',
        'LOST',
        'FAILED_OR_REBID',
        'SKIPPED',
        'REMOVED_FROM_BID_BOX',
        'DEADLINE_PASSED_UNRECORDED'
    ));

-- ③ 타임라인의 도착 상태 — 건 표와 **같은 열거**다(타임라인에만 다른 어휘가 들어오면 그 건의
--    타임라인 조회 전체가 깨지고, append-only 라 그 행을 지울 수도 없다).
ALTER TABLE bid_case_transition DROP CONSTRAINT bid_case_transition_to_state_check;

ALTER TABLE bid_case_transition
    ADD CONSTRAINT bid_case_transition_to_state_check CHECK (to_state IN (
        'WATCHING',
        'DEFERRED',
        'PRICE_RECEIVED',
        'BID_PLANNED',
        'BID_RECORDED',
        'AWAITING_OPENING',
        'OPENED_PROVISIONAL_FIRST',
        'OPENED_OUT_OF_RANK',
        'UNDER_QUALIFICATION_REVIEW',
        'WON',
        'LOST',
        'FAILED_OR_REBID',
        'SKIPPED',
        'REMOVED_FROM_BID_BOX',
        'DEADLINE_PASSED_UNRECORDED'
    ));

-- ④ 명령 어휘 — 전이표의 열 키 열여섯 + 여는 명령 하나. 새 둘은 빼기와 되살림이다.
ALTER TABLE bid_case_transition DROP CONSTRAINT bid_case_transition_command_check;

ALTER TABLE bid_case_transition
    ADD CONSTRAINT bid_case_transition_command_check CHECK (command IN (
        'ADD_TO_BID_BOX',
        'DEFER',
        'RESUME',
        'RECEIVE_PRICE_MENU',
        'DRAFT_BID',
        'RECORD_BID',
        'AWAIT_OPENING',
        'RECORD_OPENING_FIRST',
        'RECORD_OPENING_OUT_OF_RANK',
        'ENTER_QUALIFICATION_REVIEW',
        'RECORD_OUTCOME',
        'CORRECT_OUTCOME',
        'SKIP',
        'REMOVE_FROM_BID_BOX',
        'RESTORE_TO_BID_BOX',
        'MARK_DEADLINE_PASSED',
        'REVOKE_DEADLINE_PASSED'
    ));
