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
-- **검증을 별 문장으로 떼지 않는다**(`NOT VALID` + `VALIDATE CONSTRAINT` 를 쓰지 않는다 — V35 와
-- 같은 사유). 어휘를 **넓히기만** 하므로 기존 값은 전부 새 상위집합의 원소이고 검증은 실패할 수
-- 없다. 떼면 제약의 문면에 `NOT VALID` 가 붙어 어휘 등식 test 와 렌더링 고정점 test 의 입력이
-- 달라진다.
--
-- **되돌림은 비대칭이다**(runbook §7 의 「주의」와 같은 꼴). 넓어진 CHECK 만 남는 것은 무해하지만,
-- 이 종류의 **행이 한 줄이라도 생긴 뒤**에 그 종류를 모르는 코드가 이 스키마 위에서 돌면,
-- **그 행이 결과에 드는 알림함 목록 요청**이 `NotificationKind.valueOf` 에서 실패한다 — 안읽음
-- 배지(계수)와 읽음 처리, 그리고 그 행이 결과에 들지 않는 페이지·필터는 선다. 훑기 · relay ·
-- 보존 · 계정 파기는 이 표의 종류를 읽지 않는다. 판정과 절차는 runbook §7 의 그 소절이 싣는다.
-- =============================================================================

-- **잠금과 스캔의 실제 비용**(V25 ⑥ · V35 와 같은 꼴): `ADD CONSTRAINT … CHECK` 는 이 표의
-- `ACCESS EXCLUSIVE` 를 쥐고 **전 행을 검증 스캔**한다 — 비용은 행 수에 비례하고, 그 동안 이 표의
-- 읽기·쓰기가 전부 막힌다. `notification_inbox` 는 계정 · 공고 · 종류마다 자라는 쪽이다(크기의
-- 근거가 없으므로 「짧다」고 적지 않는다). 아래 상한은 **잠금을 얻기까지만** 묶는다 — 얻은 뒤의
-- 스캔 시간은 묶지 않는다. 상한을 두는 값은, 기본 `lock_timeout` 이 0 이고 migrate 가 기동의
-- 부수효과라 그 대기가 곧 **기동 정지**인 것을 「실패」로 바꾸는 것이다(V18·V19 가 세운 관례).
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
