-- =============================================================================
-- M17/17E — 탈퇴(계정 닫기)와 파기 레인의 DB 경계.
--
-- 두 단계다(계약 D-17E-1): **요청이 닫고**(`closed_at` — 앱 역할), **일회성 소유자 레인이
-- 지운다**. 출하 프로세스에는 파기 능력이 빈으로 없고, 이 파일이 그 분담을 권한과 트리거로
-- 못박는다.
--
-- 이 파일이 여는 것은 셋이다.
--   ① `account.closed_at` — NULL 에서 값으로 **한 번만** 간다(D-17E-3).
--   ② 앱 역할의 열 단위 UPDATE 둘 — 비밀 문구 변경(D-17E-8)과 닫기.
--   ③ 입찰 이력 셋의 DELETE 를 **표 소유자에게만** 연다(D-17E-2).
-- =============================================================================

-- **첫 문장은 잠금 대기의 상한이다**(V18·V19 의 관례). 이 파일은 기존 표 넷을 건드린다 —
-- `account` 에 열을 더하고 트리거를 걸며, 입찰 이력 셋의 트리거를 바꿔 단다. `ALTER TABLE` ·
-- `CREATE TRIGGER` 의 `ACCESS EXCLUSIVE` 는 그 표에 열린 트랜잭션 뒤에 줄을 서고 **그 뒤의 평범한
-- 읽기까지 같은 큐에 선다**. 기본 `lock_timeout` 은 0 이고 Flyway 는 걸지 않으므로 그 대기는
-- 무한하다 — 기동 부수효과이니 곧 기동 정지다. 상한을 두면 같은 상황이 **실패**가 되고, 되돌리기
-- 어려운 경로에서 「정지」보다 싼 모양이 된다. `SET LOCAL` 이라 이 트랜잭션에만 걸린다.
SET LOCAL lock_timeout = '5s';

-- ① 닫힌 시각. NULL 이면 살아 있는 계정이다.
--
-- **별도 상태 열을 두지 않는다** — 「닫혔다」는 이 열이 NULL 이 아니라는 것이고, 파기까지의
-- 창도 이 시각에서 센다. 상태 열을 따로 두면 둘이 어긋나는 상태가 표현 가능해진다.
ALTER TABLE account ADD COLUMN closed_at TIMESTAMPTZ;

-- =============================================================================
-- ② 닫기의 단방향성 — 열 단위 GRANT 만으로는 되돌림이 열린다(D-17E-3).
--
-- `GRANT UPDATE (closed_at)` 는 「이 열을 쓸 수 있다」이지 「NULL 에서 값으로만」이 아니다.
-- 그 권한만 있으면 닫힌 계정을 **다시 열 수 있고**, 닫힌 시각을 미래로 밀어 파기 창을
-- 무한히 늦출 수도 있다. 그 둘을 표 층에서 막는다(V18 의 마스킹 표지와 같은 꼴).
--
-- **비소유자의 `updated_at` 은 트리거가 찍는다.** 앱 역할에 그 열의 UPDATE 권한을 주지
-- 않는 V20 의 경계를 지키면서도 자격 변경 시각이 멈추지 않게 하는 자리다 — 열 권한은
-- UPDATE 문이 **이름을 적은** 열에만 걸리므로, BEFORE 트리거의 대입은 그 권한과 무관하다
-- (V18 이 비소유자 INSERT 의 `inserted_at` 을 같은 방식으로 찍는다). 그래서 요청 경로는
-- 시각을 **고를 수 없고**, 고르지 않아도 시각이 남는다.
-- =============================================================================
CREATE FUNCTION account_closure_guard() RETURNS trigger AS $closure$
BEGIN
    IF OLD.closed_at IS NOT NULL AND NEW.closed_at IS DISTINCT FROM OLD.closed_at THEN
        RAISE EXCEPTION '%.% 의 닫힌 시각은 NULL에서 값으로 한 번만 간다', TG_TABLE_SCHEMA, TG_TABLE_NAME
            USING ERRCODE = 'P0001';
    END IF;

    IF NOT pg_has_role(current_user, (SELECT relowner FROM pg_class WHERE oid = TG_RELID), 'USAGE') THEN
        NEW.updated_at := now();

        -- 비소유자는 닫는 시각도 고르지 못한다 — 미래로 밀어 파기 창을 늦추는 길을 막는다.
        IF NEW.closed_at IS NOT NULL AND OLD.closed_at IS NULL THEN
            NEW.closed_at := now();
        END IF;
    END IF;

    RETURN NEW;
END;
$closure$ LANGUAGE plpgsql;

CREATE TRIGGER account_closure_guard
    BEFORE UPDATE ON account
    FOR EACH ROW EXECUTE FUNCTION account_closure_guard();

-- =============================================================================
-- ③ 앱 역할의 열 단위 UPDATE 둘.
--
-- **`updated_at` 은 주지 않는다** — 위 트리거가 찍으므로 권한이 필요 없고, 주면 요청 경로가
-- 그 열을 임의로 쓸 수 있게 된다(계약의 괄호보다 좁다).
--
-- `passphrase_hash` 가 열리는 것이 이 slice 가 여는 가장 큰 권한이다. **그 권한만으로는
-- 계정을 가져갈 수 없다**: 쓰기가 「지금 저장된 해시가 검증 때 읽은 그 해시일 때만」이라는
-- 행 조건 아래 돌기 때문이다(`AccountCredentialChangePort`). 즉 세션을 탈취해도 **현재 비밀
-- 문구를 모르면** 바꾸지 못한다. 운영자 경로(`AccountProvisioning.replaceHash`)는 그 조건이
-- 없고, 그래서 그쪽은 여전히 소유자 연결 전용이다.
-- =============================================================================
GRANT UPDATE (passphrase_hash, closed_at) ON account TO bidvector_app;

-- =============================================================================
-- ④ 입찰 이력 셋의 DELETE 를 표 소유자에게만 연다(D-17E-2).
--
-- 이 셋은 V21 이 `reject_mutation()` 으로 **UPDATE·DELETE 를 모두** 막았다. 탈퇴 파기는 그
-- 행들을 지워야 하므로(D-17E-6) 그 금지에 예외가 하나 필요하다. 예외의 모양은 **역할 이름
-- 거부 목록이 아니라 카탈로그 소유자 질의**다(V18 선례) — 역할 이름을 적으면 새 역할이 생길
-- 때마다 목록이 낡고, 소유자 질의는 「누가 소유자인가」를 DB 에 묻는다.
--
-- **GRANT 는 넓히지 않는다.** 앱 역할에는 이 세 표의 DELETE 권한이 없으므로 이 트리거가
-- 열어 준 길도 앱 역할에게는 닫혀 있다 — 겹이 둘이고, 파기 레인만 둘 다 지난다.
--
-- UPDATE 는 **여전히 누구에게도** 열리지 않는다(소유자에게도). 그 축은 이 slice 가 건드리지
-- 않는다.
--
-- 트리거 이름은 그대로 둔다(V18 과 같은 선택) — 이 표들의 계약은 여전히 「추가 전용」이고,
-- 바뀐 것은 그 계약의 예외 하나다. 바뀐 사실은 이름이 아니라 **트리거 → 함수 등재**와 거동
-- test 가 나른다.
-- =============================================================================
CREATE FUNCTION reject_mutation_except_owner_delete() RETURNS trigger AS $erasure$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF pg_has_role(current_user, (SELECT relowner FROM pg_class WHERE oid = TG_RELID), 'USAGE') THEN
            RETURN OLD;
        END IF;
        RAISE EXCEPTION '%.% 의 DELETE는 표 소유자만 한다 — 탈퇴 파기 레인의 자리다', TG_TABLE_SCHEMA, TG_TABLE_NAME
            USING ERRCODE = 'P0001';
    END IF;

    RAISE EXCEPTION '%.% 는 append-only다 — UPDATE를 허용하지 않는다', TG_TABLE_SCHEMA, TG_TABLE_NAME
        USING ERRCODE = 'P0001';
END;
$erasure$ LANGUAGE plpgsql;

DROP TRIGGER bid_case_transition_append_only ON bid_case_transition;
CREATE TRIGGER bid_case_transition_append_only
    BEFORE UPDATE OR DELETE ON bid_case_transition
    FOR EACH ROW EXECUTE FUNCTION reject_mutation_except_owner_delete();

DROP TRIGGER bid_draft_append_only ON bid_draft;
CREATE TRIGGER bid_draft_append_only
    BEFORE UPDATE OR DELETE ON bid_draft
    FOR EACH ROW EXECUTE FUNCTION reject_mutation_except_owner_delete();

DROP TRIGGER bid_record_append_only ON bid_record;
CREATE TRIGGER bid_record_append_only
    BEFORE UPDATE OR DELETE ON bid_record
    FOR EACH ROW EXECUTE FUNCTION reject_mutation_except_owner_delete();
