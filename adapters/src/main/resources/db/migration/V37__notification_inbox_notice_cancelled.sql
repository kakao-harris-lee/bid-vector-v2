-- M19/19D — 알림 종류 어휘에 **공고 취소**를 더한다(D-1 · D-8). `notification_inbox` 의
-- 종류 CHECK **하나만** 다시 선언한다.
--
-- 번호는 D-6A1-12 의 정의를 따른다(「PR 시점 main 최대 번호보다 크고, 병행 레인이 선점 통보한
-- 번호를 피한다」) — 착수 시점 main 최대는 V36(19A)이고 선점 통보는 없다. PR 직전에 그 정의대로
-- 재확인한다.
--
-- =============================================================================
-- 왜 이 마이그레이션이 필요한가
--
-- V23 은 종류 여덟을 한 번에 두며 「나중에 어휘를 늘리는 둘째 마이그레이션을 피한다」를 사유로
-- 적었다(V23 주석 ③). 그 전제가 여기서 깨진다 — 미리 둘 수 **없던** 종류다: 담은 공고의 취소를
-- 알리려면 훑기의 술어에 공고의 상태 축이 있어야 하는데 그 축은 M19/19D 가 처음 세운다
-- (`OPEN-18C-BID-CASE-CANCEL-ALERT` 의 알림 몫). 어휘를 늘리는 길은 CHECK 재선언이고, 그 꼴의
-- 선례는 V24(detail 어휘 넷 → 다섯)다.
--
-- **짝 CHECK 둘은 건드리지 않는다.** 둘 다 「이름을 열거한 종류가 **아니면**」의 꼴이라 새 종류를
-- 이미 받는다:
--   · `notification_inbox_check`(종류 ↔ detail) — 마지막 갈래가
--     `kind NOT IN ('OPENING_COMPLETED','AWARD_DECIDED') AND detail_code IS NULL` 이고, 취소는
--     부가 사실이 없으므로 그 갈래가 맞다.
--   · `notification_inbox_bid_kind_pair_check`(종류 ↔ 투찰 종류) — `PER_NOTICE` 쪽만 이름을
--     열거하고, 취소는 **건마다 서는 알림**(D-2)이라 `NOT IN` 갈래가 받는다.
-- 그 둘이 실제로 새 종류를 받는지는 `NotificationInboxPairConstraintTest` 의 전수 교차가
-- 실 DB 에서 잰다 — 이 주석의 주장이 아니라 그 test 가 근거다.
--
-- **열 · 인덱스 · 권한 · PK 변경은 0 이다**(계약 out_scope). 제약 **개수**도 변하지 않는다 —
-- 같은 이름으로 다시 세우므로 스냅샷 래칫(`CleanMigrationCheckTest` — 이 표는 7)이 그대로다.
--
-- **`DROP CONSTRAINT` 에 `IF EXISTS` 를 붙이지 않는다**(V24 와 같은 사유). 이름 추측이 틀렸다면
-- 그 자리에서 **마이그레이션이 실패해야 한다** — 붙이면 옛 제약이 남은 채 새 제약이 더해지고,
-- 그 상태는 「어휘를 가두는 정의가 둘」이라 어휘 등식 test 가 간접적으로만 잡는다. 실패가 낫다.
--
-- **되돌림은 비대칭이다**(runbook §7 의 「주의」와 같은 꼴). 넓어진 CHECK 만 남는 것은 무해하지만,
-- 이 종류의 **행이 한 줄이라도 생긴 뒤**에 옛 판으로 되돌리면 그 계정의 알림함 목록 질의가
-- `NotificationKind.valueOf` 에서 실패한다. 판정과 절차는 runbook §7 의 그 소절이 싣는다.
-- =============================================================================

-- 잠금 대기의 상한(V18·V19 가 세운 관례, V23·V24 와 같은 사유) — 이 파일이 쥐는 것은 한 표의
-- ACCESS EXCLUSIVE 뿐이고 창이 짧지만, 기본 `lock_timeout` 은 0 이고 migrate 가 기동의
-- 부수효과라 그 대기는 곧 **기동 정지**다. 상한을 두면 「정지」가 아니라 「실패」가 된다.
SET LOCAL lock_timeout = '5s';

ALTER TABLE notification_inbox DROP CONSTRAINT notification_inbox_kind_check;

ALTER TABLE notification_inbox
    ADD CONSTRAINT notification_inbox_kind_check CHECK (
        kind IN (
            'NEW_CANDIDATE',
            'BID_DEADLINE_IMMINENT',
            'BID_DEADLINE_TODAY',
            'DOCUMENT_DEADLINE_IMMINENT',
            'OPENING_COMPLETED',
            'AWARD_DECIDED',
            'NOTICE_REVISED',
            'NOTICE_CANCELLED',
            'BID_PRICE_REQUEST_RECORDED'
        )
    );
