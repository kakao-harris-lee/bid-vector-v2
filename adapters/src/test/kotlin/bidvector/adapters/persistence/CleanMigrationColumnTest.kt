package bidvector.adapters.persistence

import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * S-5 축 2·3·4(컬럼 존재·타입·NOT NULL) — `CleanMigrationTest`(sizeGate 500줄, v2-지침서.md
 * §5)에서 분리한 파일 — `CleanMigrationTriggerTest`(축 7)·`CleanMigrationCheckTest`(축 8)와
 * 같은 이유·같은 전례다(재분리 — outbox·inbox 컬럼이 더해지며 원판이 500줄을
 * 넘었다). D-3D-6 여덟 축 중 컬럼 셋만 다룬다(다른 다섯 축은 `CleanMigrationTest`).
 */
class CleanMigrationColumnTest : PersistenceTestSupport() {
    // sizeGate(함수 50줄)는 본문 있는 선언만 잰다 — 「값을 담을 뿐인 프로퍼티 초기화식」은
    // 그 축이 아니다(size-policy.properties). buildList{} 람다 하나로 몰지 않고 테이블별
    // 평범한 리스트 초기화 + `+` 연결로 나눈 것은 그 예외를 그대로 쓴 것이다(함수 아님).
    private val rawObservationColumns =
        listOf(
            ColumnSpec("raw_observation", "observation_key", "text", false),
            ColumnSpec("raw_observation", "source_endpoint", "text", false),
            // F-7 운영자 결정 — 원문 전체는 TEXT(재직렬화 없이), 등재분 투영은 별도 JSONB.
            ColumnSpec("raw_observation", "payload", "text", false),
            ColumnSpec("raw_observation", "payload_fields", "jsonb", false),
            ColumnSpec("raw_observation", "observed_at", "timestamp with time zone", false),
            ColumnSpec("raw_observation", "release_sha", "text", false),
            ColumnSpec("raw_observation", "inserted_at", "timestamp with time zone", false, true),
            // M6/6B-3 P-1(운영자 결정 A-3) — PII 마스킹 표지. NULL 이 「아직 마스킹 안 됨」이고
            // V18 트리거가 NULL → 값 한 번만 허용한다(값 → 값·값 → NULL 은 거부).
            ColumnSpec("raw_observation", "pii_masked_at", "timestamp with time zone", true),
        )

    private val provenanceAuthorityColumns =
        listOf(
            ColumnSpec("provenance_authority", "provenance", "text", false),
            ColumnSpec("provenance_authority", "authoritative", "boolean", false),
        )

    private val noticeColumns =
        listOf(
            ColumnSpec("notice", "notice_number", "text", false),
            ColumnSpec("notice", "notice_round", "text", false),
            ColumnSpec("notice", "status", "text", false),
            ColumnSpec("notice", "business_category_code", "text", true),
            ColumnSpec("notice", "business_category_label", "text", true),
            ColumnSpec("notice", "base_amount_won", "numeric", true),
            ColumnSpec("notice", "base_amount_currency", "text", true),
            ColumnSpec("notice", "base_amount_vat", "text", true),
            ColumnSpec("notice", "base_amount_provenance", "text", true),
            ColumnSpec("notice", "base_amount_provenance_detail", "text", true),
            ColumnSpec("notice", "estimated_amount_won", "numeric", true),
            ColumnSpec("notice", "estimated_amount_currency", "text", true),
            ColumnSpec("notice", "estimated_amount_vat", "text", true),
            ColumnSpec("notice", "estimated_amount_provenance", "text", true),
            ColumnSpec("notice", "estimated_amount_provenance_detail", "text", true),
            ColumnSpec("notice", "estimated_amount_source_key", "text", true),
            ColumnSpec("notice", "allocated_budget_won", "numeric", true),
            ColumnSpec("notice", "allocated_budget_provenance", "text", true),
            ColumnSpec("notice", "allocated_budget_provenance_detail", "text", true),
            ColumnSpec("notice", "floor_rate_fraction", "numeric", true),
            ColumnSpec("notice", "floor_rate_origin_kind", "text", true),
            ColumnSpec("notice", "floor_rate_origin_detail", "text", true),
            // D-3H-4 — 발주기관 넷(추가만, V7). provenance 컬럼 없음(D-3H-3).
            ColumnSpec("notice", "demand_agency_code", "text", true),
            ColumnSpec("notice", "demand_agency_name", "text", true),
            ColumnSpec("notice", "notice_agency_code", "text", true),
            ColumnSpec("notice", "notice_agency_name", "text", true),
            // D-6F4-1·9 — 감시 키워드 매칭 입력(공고명).
            ColumnSpec("notice", "notice_title", "text", true),
            // D-6F9-3 — 업무구분 새 칸 셋(추가만, V17). 전부 nullable·DEFAULT 없음(기존 행 보존, 재수집이 채운다).
            ColumnSpec("notice", "business_division", "text", true),
            ColumnSpec("notice", "service_division", "text", true),
            ColumnSpec("notice", "main_construction_type", "text", true),
            ColumnSpec("notice", "deadline_at", "timestamp with time zone", true),
            ColumnSpec("notice", "revision", "bigint", false, true),
            ColumnSpec("notice", "observation_key", "text", false),
            ColumnSpec("notice", "created_at", "timestamp with time zone", false, true),
            ColumnSpec("notice", "updated_at", "timestamp with time zone", false, true),
        )

    private val noticeAuditColumns =
        listOf(
            ColumnSpec("notice_audit", "id", "bigint", false),
            ColumnSpec("notice_audit", "notice_number", "text", false),
            ColumnSpec("notice_audit", "notice_round", "text", false),
            ColumnSpec("notice_audit", "revision", "bigint", false),
            ColumnSpec("notice_audit", "observation_key", "text", false),
            ColumnSpec("notice_audit", "reason", "text", false),
            ColumnSpec("notice_audit", "previous_row", "jsonb", false),
            ColumnSpec("notice_audit", "recorded_at", "timestamp with time zone", false, true),
        )

    private val rejectedWriteColumns =
        listOf(
            ColumnSpec("rejected_write", "id", "bigint", false),
            ColumnSpec("rejected_write", "notice_number", "text", false),
            ColumnSpec("rejected_write", "notice_round", "text", false),
            ColumnSpec("rejected_write", "observation_key", "text", false),
            ColumnSpec("rejected_write", "reason", "text", false),
            ColumnSpec("rejected_write", "attempted_value", "jsonb", true),
            ColumnSpec("rejected_write", "recorded_at", "timestamp with time zone", false, true),
        )

    private val openingResultColumns =
        listOf(
            ColumnSpec("opening_result", "notice_number", "text", false),
            ColumnSpec("opening_result", "notice_round", "text", false),
            ColumnSpec("opening_result", "winning_rate_fraction", "numeric", true),
            ColumnSpec("opening_result", "derived_base_amount_won", "numeric", true),
            ColumnSpec("opening_result", "derived_base_amount_currency", "text", true),
            ColumnSpec("opening_result", "derived_base_amount_vat", "text", true),
            ColumnSpec("opening_result", "observed_at", "timestamp with time zone", false),
            ColumnSpec("opening_result", "revision", "bigint", false, true),
            ColumnSpec("opening_result", "observation_key", "text", false),
            ColumnSpec("opening_result", "created_at", "timestamp with time zone", false, true),
            ColumnSpec("opening_result", "updated_at", "timestamp with time zone", false, true),
            // 층 C fact 슬롯(추가만, 스키마 스냅샷 래칫 예외).
            ColumnSpec("opening_result", "final_award_amount_won", "numeric", true),
            ColumnSpec("opening_result", "final_award_amount_currency", "text", true),
            ColumnSpec("opening_result", "final_award_company_name", "text", true),
            ColumnSpec("opening_result", "participant_count", "integer", true),
            ColumnSpec("opening_result", "progress_division", "text", true),
            ColumnSpec("opening_result", "planned_price_won", "numeric", true),
            ColumnSpec("opening_result", "planned_price_currency", "text", true),
            ColumnSpec("opening_result", "opening_base_amount_won", "numeric", true),
            ColumnSpec("opening_result", "opening_base_amount_currency", "text", true),
            ColumnSpec("opening_result", "opening_base_amount_vat", "text", true),
            ColumnSpec("opening_result", "total_reserve_price_candidate_count", "integer", true),
            ColumnSpec("opening_result", "actual_opening_at", "timestamp with time zone", true),
            // H-1 뒤(V5) — provenance 왕복(추가만).
            ColumnSpec("opening_result", "final_award_amount_provenance", "text", true),
            ColumnSpec("opening_result", "final_award_amount_provenance_detail", "text", true),
            ColumnSpec("opening_result", "planned_price_provenance", "text", true),
            ColumnSpec("opening_result", "planned_price_provenance_detail", "text", true),
            ColumnSpec("opening_result", "opening_base_amount_provenance", "text", true),
            ColumnSpec("opening_result", "opening_base_amount_provenance_detail", "text", true),
            // 개찰완료 축 부모 슬롯(추가만, 스키마 스냅샷 래칫 예외 D-3F-6).
            ColumnSpec("opening_result", "opening_rank_one_kind", "text", true),
            ColumnSpec("opening_result", "opening_rank_one_duplicate_count", "integer", true),
            ColumnSpec("opening_result", "opening_rank_one_bidder_name", "text", true),
            ColumnSpec("opening_result", "opening_rank_one_bid_amount_won", "numeric", true),
            ColumnSpec("opening_result", "opening_rank_one_bid_amount_currency", "text", true),
            ColumnSpec("opening_result", "opening_rank_one_bid_rate_fraction", "numeric", true),
            // F-2 뒤 — 축별 관측 시각(OpeningReservePriceRow.observedAt 과 같은 자리).
            ColumnSpec("opening_result", "opening_rank_one_observed_at", "timestamp with time zone", true),
            ColumnSpec("opening_result", "draw_numbers_kind", "text", true),
            ColumnSpec("opening_result", "draw_numbers", "ARRAY", true),
            ColumnSpec("opening_result", "draw_numbers_observed_at", "timestamp with time zone", true),
            ColumnSpec("opening_result", "draw_numbers_valid_range_max", "integer", true),
        )

    // 층 B 자식 표(D-3E-2 (a), 스키마 스냅샷 래칫 예외).
    private val openingReservePriceColumns =
        listOf(
            ColumnSpec("opening_reserve_price", "notice_number", "text", false),
            ColumnSpec("opening_reserve_price", "notice_round", "text", false),
            ColumnSpec("opening_reserve_price", "reserve_price_sequence", "text", false),
            ColumnSpec("opening_reserve_price", "base_reserve_price_won", "numeric", true),
            ColumnSpec("opening_reserve_price", "base_reserve_price_currency", "text", true),
            ColumnSpec("opening_reserve_price", "is_drawn", "boolean", true),
            ColumnSpec("opening_reserve_price", "draw_count", "integer", true),
            ColumnSpec("opening_reserve_price", "observed_at", "timestamp with time zone", false),
            ColumnSpec("opening_reserve_price", "revision", "bigint", false, true),
            ColumnSpec("opening_reserve_price", "observation_key", "text", false),
            ColumnSpec("opening_reserve_price", "created_at", "timestamp with time zone", false, true),
            ColumnSpec("opening_reserve_price", "updated_at", "timestamp with time zone", false, true),
        )

    private val qualificationTextColumns =
        listOf(
            ColumnSpec("qualification_text", "notice_number", "text", false),
            ColumnSpec("qualification_text", "notice_round", "text", false),
            ColumnSpec("qualification_text", "raw_text", "text", false),
            ColumnSpec("qualification_text", "observed_at", "timestamp with time zone", false),
            ColumnSpec("qualification_text", "revision", "bigint", false, true),
            ColumnSpec("qualification_text", "observation_key", "text", false),
            ColumnSpec("qualification_text", "created_at", "timestamp with time zone", false, true),
            ColumnSpec("qualification_text", "updated_at", "timestamp with time zone", false, true),
        )

    private val collectionRunColumns =
        listOf(
            ColumnSpec("collection_run", "id", "bigint", false),
            ColumnSpec("collection_run", "reference_date", "date", false),
            ColumnSpec("collection_run", "source_endpoint", "text", false),
            ColumnSpec("collection_run", "started_at", "timestamp with time zone", false),
            ColumnSpec("collection_run", "finished_at", "timestamp with time zone", false),
            ColumnSpec("collection_run", "received", "integer", false),
            ColumnSpec("collection_run", "normalized", "integer", false),
            ColumnSpec("collection_run", "duplicate", "integer", false),
            ColumnSpec("collection_run", "dropped", "integer", false),
            ColumnSpec("collection_run", "drop_reasons", "jsonb", false),
            ColumnSpec("collection_run", "source_total", "integer", true),
            ColumnSpec("collection_run", "pages_fetched", "integer", false),
            ColumnSpec("collection_run", "truncated", "boolean", false),
            ColumnSpec("collection_run", "unknown_fields", "integer", false),
            ColumnSpec("collection_run", "truncation_cause", "text", true),
            ColumnSpec("collection_run", "quota_exceeded", "integer", false, true),
            ColumnSpec("collection_run", "backoff_skipped", "integer", false, true),
            ColumnSpec("collection_run", "inserted_at", "timestamp with time zone", false, true),
            // M9/ops-migrations(OPS-10, V27) — 이 회계 행을 만든 릴리스(outbox 와 같은 근거).
            ColumnSpec("collection_run", "release_sha", "text", true),
        )

    // outbox·inbox(추가만, D-4C2-2). 어휘·필드는 V6__outbox_inbox.sql 그대로.
    private val outboxColumns =
        listOf(
            ColumnSpec("outbox", "entry_id", "text", false),
            ColumnSpec("outbox", "event_id", "text", false),
            ColumnSpec("outbox", "aggregate_id", "text", false),
            ColumnSpec("outbox", "aggregate_version", "bigint", false),
            ColumnSpec("outbox", "occurred_at", "timestamp with time zone", false),
            ColumnSpec("outbox", "correlation_id", "text", false),
            ColumnSpec("outbox", "causation_id", "text", true),
            ColumnSpec("outbox", "idempotency_key", "text", false),
            ColumnSpec("outbox", "actor_kind", "text", true),
            ColumnSpec("outbox", "actor_detail", "text", true),
            ColumnSpec("outbox", "payload_type", "text", false),
            ColumnSpec("outbox", "payload", "text", false),
            ColumnSpec("outbox", "state", "text", false),
            // M9/ops-migrations(OPS-05, V26) — 종단 사유. 비종단 행과 열 추가 전에 종단한 행은
            // NULL 이다(지어낸 사유로 과거를 채우지 않는다) — NOT NULL 로 두지 못하는 근거.
            ColumnSpec("outbox", "terminal_reason", "text", true),
            ColumnSpec("outbox", "inserted_at", "timestamp with time zone", false, true),
            // M9/ops-migrations(OPS-10, V27) — 이 행을 등록한 릴리스. 열 추가 전 행은 NULL 이고
            // 트리거가 **새** 행의 부재를 거부한다(NOT NULL 로 두지 못하는 근거).
            ColumnSpec("outbox", "release_sha", "text", true),
        )

    private val inboxColumns =
        listOf(
            ColumnSpec("inbox", "idempotency_key", "text", false),
            ColumnSpec("inbox", "processed_at", "timestamp with time zone", false, true),
        )

    // V8__edit_session.sql(추가만, D-6B1-8). state_payload·last_command 는
    // JSON 텍스트(nullable — EXPIRED 는 payload 없음, 세션 시작 직후는 command 없음).
    private val editSessionColumns =
        listOf(
            ColumnSpec("edit_session", "id", "text", false),
            ColumnSpec("edit_session", "operator_id", "text", false),
            ColumnSpec("edit_session", "state", "text", false),
            ColumnSpec("edit_session", "state_payload", "text", true),
            ColumnSpec("edit_session", "expires_at", "timestamp with time zone", false),
            ColumnSpec("edit_session", "session_version", "integer", false),
            ColumnSpec("edit_session", "last_command", "text", true),
            ColumnSpec("edit_session", "created_at", "timestamp with time zone", false, true),
            // M15/15A(V28) — 계정 소유. 세션 id 는 서버가 만드는 UUID 라 PK 는 그대로다.
            ColumnSpec("edit_session", "account_id", "bigint", false),
        )

    // 전략 영속(추가만, D-6F1-1). 두 표가 감시·임계·상한 열 형태를 공유한다
    // (operator_strategy = 싱글턴 현재 값, operator_strategy_revision = 개정 이력). 감시 규칙
    // 다섯 축은 `StrategyDraft`가 항상 `List<String>`(빈 목록이 「규칙 없음」)이라 NOT NULL —
    // 나머지(예산·점수·상한)만 진짜 nullable이다.
    private val operatorStrategyNotNullArrayColumns =
        listOf(
            "focus_categories" to "ARRAY",
            "focus_region_terms" to "ARRAY",
            "exclude_region_terms" to "ARRAY",
            "required_keyword_terms" to "ARRAY",
            "exclude_keyword_terms" to "ARRAY",
        )

    private val operatorStrategyNullableColumns =
        listOf(
            "min_budget_won" to "numeric",
            "min_budget_currency" to "text",
            "min_budget_vat" to "text",
            "min_budget_provenance" to "text",
            "min_budget_provenance_detail" to "text",
            "max_budget_won" to "numeric",
            "max_budget_currency" to "text",
            "max_budget_vat" to "text",
            "max_budget_provenance" to "text",
            "max_budget_provenance_detail" to "text",
            "minimum_match_score" to "numeric",
            "minimum_probability_score" to "numeric",
            "bid_now_threshold" to "numeric",
            "review_threshold" to "numeric",
            "candidate_limit" to "integer",
            // D-6A3-4·D-6A3-14 — 활성 투찰 여력 상한(추가만, V16).
            "max_active_bids" to "integer",
        )

    private fun operatorStrategySharedColumns(table: String): List<ColumnSpec> =
        operatorStrategyNotNullArrayColumns.map { (name, type) -> ColumnSpec(table, name, type, false) } +
            operatorStrategyNullableColumns.map { (name, type) -> ColumnSpec(table, name, type, true) }

    private val operatorStrategyColumns =
        listOf(
            // M15/15A(V28) — 싱글턴 키(`id SMALLINT CHECK (id = 1)`)가 사라지고 계정이 PK 다.
            ColumnSpec("operator_strategy", "account_id", "bigint", false),
            ColumnSpec("operator_strategy", "revision", "integer", false),
            ColumnSpec("operator_strategy", "updated_at", "timestamp with time zone", false, true),
        ) + operatorStrategySharedColumns("operator_strategy")

    private val operatorStrategyRevisionColumns =
        listOf(
            // M15/15A(V28) — 개정 번호는 계정 범위 키의 둘째 열이다.
            ColumnSpec("operator_strategy_revision", "account_id", "bigint", false),
            ColumnSpec("operator_strategy_revision", "revision", "integer", false),
            ColumnSpec("operator_strategy_revision", "applied_at", "timestamp with time zone", false, true),
        ) + operatorStrategySharedColumns("operator_strategy_revision")

    // 프로필 영속(추가만, D-6F6-2·D-6F6-3). V12__operator_profile.sql. 업종·지역
    // 어휘는 전략과 같은 이유로 NOT NULL 배열(빈 목록이 「없음」). `licenses_declared`가
    // `license_names`와 짝을 이뤄 세 상태(미설정=행 없음·NotDeclared·Declared(빈 목록))를
    // 구분한다.
    private val operatorProfileColumns =
        listOf(
            // M7/7D V20(추가만) — 평문 열이 없다: 비밀 문구는 bcrypt 문면, 세션 식별자와 CSRF 는
            // SHA-256 hex 다. **M15/15B V29 — 시각 둘과 실패 계수가 DEFAULT 를 받았다**
            // (`hasDefault=true`). 열린 가입이 적는 열은 `login_name`·`passphrase_hash` 둘뿐이라
            // (V29 의 열 단위 GRANT) 나머지 NOT NULL 열은 DB 가 채워야 그 INSERT 가 선다 —
            // **권한을 넓히지 않으려는 선택**이다. 다섯 열로 넓혔다면 앱이 `created_at` 을 먼
            // 미래로 지정해 보존 cutoff 를 비껴갈 수 있다.
            ColumnSpec("account", "id", "bigint", false),
            ColumnSpec("account", "login_name", "text", false),
            ColumnSpec("account", "passphrase_hash", "text", false),
            ColumnSpec("account", "created_at", "timestamp with time zone", false, true),
            ColumnSpec("account", "updated_at", "timestamp with time zone", false, true),
            ColumnSpec("account", "failed_attempts", "integer", false, true),
            ColumnSpec("account", "locked_until", "timestamp with time zone", true),
            ColumnSpec("browser_session", "session_digest", "text", false),
            ColumnSpec("browser_session", "account_id", "bigint", false),
            ColumnSpec("browser_session", "csrf_digest", "text", false),
            ColumnSpec("browser_session", "created_at", "timestamp with time zone", false, true),
            ColumnSpec("browser_session", "last_used_at", "timestamp with time zone", false),
            ColumnSpec("browser_session", "idle_expires_at", "timestamp with time zone", false),
            ColumnSpec("browser_session", "absolute_expires_at", "timestamp with time zone", false),
            ColumnSpec("browser_session", "revoked_at", "timestamp with time zone", true),
            // M7/7C③ 알림함(추가만). 중복 억제 키 넷은 전부 NOT NULL(PK), `detail_code` 는
            // nullable(detail 을 싣지 않는 종류가 여섯), `created_at` 만 DEFAULT 를 갖는다
            // (보존 cutoff 축 — DB 가 찍는다). `read_at` 이 nullable 인 것이 「안읽음」이다.
            ColumnSpec("notification_inbox", "account_id", "bigint", false),
            ColumnSpec("notification_inbox", "kind", "text", false),
            ColumnSpec("notification_inbox", "notice_number", "text", false),
            ColumnSpec("notification_inbox", "notice_round", "text", false),
            // M9/paper-bid(V25) — 투찰 종류 축. **`hasDefault` 가 `false` 다**: V25 는 기존 행의
            // NOT NULL 을 채우려고 `DEFAULT 'REAL'` 로 열을 더한 뒤 backfill 끝에 그 기본값을
            // 떨어뜨린다. 남겨 두면 `bid_kind` 를 빠뜨린 INSERT 가 조용히 실투찰로 들어가고,
            // 값을 지어내는 것이 코드가 아니라 DDL 이 된다 — 이 칸이 그 회귀를 잡는 자리다.
            ColumnSpec("notification_inbox", "bid_kind", "text", false),
            ColumnSpec("notification_inbox", "detail_code", "text", true),
            ColumnSpec("notification_inbox", "occurred_at", "timestamp with time zone", false),
            ColumnSpec("notification_inbox", "created_at", "timestamp with time zone", false, true),
            ColumnSpec("notification_inbox", "updated_at", "timestamp with time zone", false),
            ColumnSpec("notification_inbox", "read_at", "timestamp with time zone", true),
            // M15/15A(V28) — 싱글턴 키가 사라지고 계정이 PK 다.
            ColumnSpec("operator_profile", "account_id", "bigint", false),
            ColumnSpec("operator_profile", "business_types", "ARRAY", false),
            ColumnSpec("operator_profile", "licenses_declared", "boolean", false),
            ColumnSpec("operator_profile", "license_names", "ARRAY", false),
            ColumnSpec("operator_profile", "region_terms", "ARRAY", false),
            ColumnSpec("operator_profile", "updated_at", "timestamp with time zone", false, true),
            // M16/16C shadow 기록(V31, 추가만). 키 넷 + trace 하나 + 결말은 NOT NULL 이고,
            // **값 칸 전부가 nullable** 이다 — 예측이 오지 않은 결말에서 그 칸이 비는 것이
            // 이 표의 성질이다(V31 의 짝 ② 가 「비-예측이면 전부 NULL」을 강제한다).
            // `created_at` 만 DEFAULT 를 갖는다(보존 cutoff 축 — DB 가 찍고 앱은 INSERT 에
            // 지정할 수 없다). `elapsed_millis` 는 결말과 무관하게 항상 있다.
            ColumnSpec("ml_shadow_prediction", "run_id", "text", false),
            ColumnSpec("ml_shadow_prediction", "account_id", "bigint", false),
            ColumnSpec("ml_shadow_prediction", "notice_number", "text", false),
            ColumnSpec("ml_shadow_prediction", "notice_round", "text", false),
            ColumnSpec("ml_shadow_prediction", "correlation_id", "text", false),
            ColumnSpec("ml_shadow_prediction", "outcome", "text", false),
            ColumnSpec("ml_shadow_prediction", "reason", "text", true),
            ColumnSpec("ml_shadow_prediction", "sample_count", "integer", true),
            ColumnSpec("ml_shadow_prediction", "excluded_total", "integer", true),
            ColumnSpec("ml_shadow_prediction", "rate_conservative", "numeric", true),
            ColumnSpec("ml_shadow_prediction", "rate_base", "numeric", true),
            ColumnSpec("ml_shadow_prediction", "rate_aggressive", "numeric", true),
            ColumnSpec("ml_shadow_prediction", "fitness", "numeric", true),
            ColumnSpec("ml_shadow_prediction", "uncertainty_sample_size", "integer", true),
            ColumnSpec("ml_shadow_prediction", "uncertainty_dispersion", "numeric", true),
            ColumnSpec("ml_shadow_prediction", "uncertainty_estimate_margin", "numeric", true),
            ColumnSpec("ml_shadow_prediction", "uncertainty_interval_source", "text", true),
            ColumnSpec("ml_shadow_prediction", "release_id", "text", true),
            ColumnSpec("ml_shadow_prediction", "release_artifact_checksum", "text", true),
            ColumnSpec("ml_shadow_prediction", "release_feature_schema_version", "text", true),
            ColumnSpec("ml_shadow_prediction", "release_code_version", "text", true),
            ColumnSpec("ml_shadow_prediction", "release_dataset_id", "text", true),
            ColumnSpec("ml_shadow_prediction", "release_kind", "text", true),
            ColumnSpec("ml_shadow_prediction", "elapsed_millis", "bigint", false),
            ColumnSpec("ml_shadow_prediction", "created_at", "timestamp with time zone", false, true),
        )

    // 자격 요건 영속(추가만, D-6F5-4). 헤더(notice_requirement)는 공고당 한 행,
    // 행(notice_requirement_row)은 `RequirementRow`(Parsed·Unparsable) 왕복 — PARSED만
    // group_no·source_field·license_names를 채운다(nullable, UNPARSABLE은 항상 NULL).
    private val noticeRequirementColumns =
        listOf(
            ColumnSpec("notice_requirement", "notice_number", "text", false),
            ColumnSpec("notice_requirement", "notice_round", "text", false),
            ColumnSpec("notice_requirement", "status", "text", false),
            ColumnSpec("notice_requirement", "created_at", "timestamp with time zone", false, true),
            ColumnSpec("notice_requirement", "updated_at", "timestamp with time zone", false, true),
        )

    private val noticeRequirementRowColumns =
        listOf(
            ColumnSpec("notice_requirement_row", "notice_number", "text", false),
            ColumnSpec("notice_requirement_row", "notice_round", "text", false),
            ColumnSpec("notice_requirement_row", "serial_no", "text", false),
            ColumnSpec("notice_requirement_row", "kind", "text", false),
            ColumnSpec("notice_requirement_row", "group_no", "text", true),
            ColumnSpec("notice_requirement_row", "source_field", "text", true),
            ColumnSpec("notice_requirement_row", "license_names", "ARRAY", true),
            ColumnSpec("notice_requirement_row", "created_at", "timestamp with time zone", false, true),
        )

    // 요청 감사(추가만, D-6A1-7). 요청 본문·자격증명 값은 담지 않는다.
    private val apiRequestAuditColumns =
        listOf(
            ColumnSpec("api_request_audit", "id", "bigint", false),
            ColumnSpec("api_request_audit", "occurred_at", "timestamp with time zone", false),
            ColumnSpec("api_request_audit", "subject", "text", false),
            ColumnSpec("api_request_audit", "method", "text", false),
            ColumnSpec("api_request_audit", "path", "text", false),
            ColumnSpec("api_request_audit", "status_code", "integer", false),
            ColumnSpec("api_request_audit", "duration_ms", "bigint", false),
            ColumnSpec("api_request_audit", "correlation_id", "text", false),
        )

    private val expectedColumns =
        rawObservationColumns + provenanceAuthorityColumns + noticeColumns + noticeAuditColumns +
            rejectedWriteColumns + openingResultColumns + qualificationTextColumns + collectionRunColumns +
            openingReservePriceColumns + outboxColumns + inboxColumns + editSessionColumns +
            operatorStrategyColumns + operatorStrategyRevisionColumns + operatorProfileColumns +
            noticeRequirementColumns + noticeRequirementRowColumns + apiRequestAuditColumns +
            bidCaseColumns + businessProfileColumns

    @Test
    fun `축2·3·4 컬럼 존재·타입·NOT NULL 이 기대와 같다`() {
        val actual = mutableListOf<ColumnSpec>()
        dataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                statement
                    .executeQuery(
                        "SELECT table_name, column_name, data_type, is_nullable, column_default " +
                            "FROM information_schema.columns " +
                            "WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history'",
                    ).use { rs ->
                        while (rs.next()) {
                            actual +=
                                ColumnSpec(
                                    rs.getString("table_name"),
                                    rs.getString("column_name"),
                                    rs.getString("data_type"),
                                    rs.getString("is_nullable") == "YES",
                                    rs.getString("column_default") != null,
                                )
                        }
                    }
            }
        }

        actual shouldContainExactlyInAnyOrder expectedColumns
    }

    /** D-3D-5(정수 원) — 금액 `_won` 컬럼은 정확히 `NUMERIC(20,0)`. 20,4로 확대하는 변이를 여기서 잡는다. */
    @Test
    fun `축3 부가 — 금액 won 컬럼은 정확히 NUMERIC(20,0)이다`() {
        val wonColumns =
            listOf(
                "notice.base_amount_won",
                "notice.estimated_amount_won",
                "notice.allocated_budget_won",
                "opening_result.derived_base_amount_won",
                // 층 B·C 신규 won 컬럼(추가만).
                "opening_result.final_award_amount_won",
                "opening_result.planned_price_won",
                "opening_result.opening_base_amount_won",
                "opening_reserve_price.base_reserve_price_won",
                // 개찰완료 축 부모 슬롯(추가만).
                "opening_result.opening_rank_one_bid_amount_won",
                // 전략 예산 한계 둘(추가만, D-6F1-1).
                "operator_strategy.min_budget_won",
                "operator_strategy.max_budget_won",
                "operator_strategy_revision.min_budget_won",
                "operator_strategy_revision.max_budget_won",
            )
        for (qualified in wonColumns) {
            val (table, column) = qualified.split(".")
            val (precision, scale) = numericPrecisionScale(table, column)
            precision shouldBe 20
            scale shouldBe 0
        }
    }

    /** floor_rate_fraction·winning_rate_fraction은 자리수 제약 없는 `NUMERIC`(재선언 없음). */
    @Test
    fun `축3 부가 — rate fraction 컬럼은 정밀도·스케일을 재선언하지 않은 NUMERIC이다`() {
        val fractionColumns =
            listOf(
                "notice.floor_rate_fraction",
                "opening_result.winning_rate_fraction",
                // 개찰완료 축 부모 슬롯(추가만).
                "opening_result.opening_rank_one_bid_rate_fraction",
            )
        for (qualified in fractionColumns) {
            val (table, column) = qualified.split(".")
            val (precision, scale) = numericPrecisionScale(table, column)
            precision shouldBe null
            scale shouldBe null
        }
    }

    private fun numericPrecisionScale(
        table: String,
        column: String,
    ): Pair<Int?, Int?> =
        dataSource().connection.use { connection ->
            connection
                .prepareStatement(
                    "SELECT numeric_precision, numeric_scale FROM information_schema.columns " +
                        "WHERE table_schema='public' AND table_name = ? AND column_name = ?",
                ).use { statement ->
                    statement.setString(1, table)
                    statement.setString(2, column)
                    statement.executeQuery().use { rs ->
                        rs.next()
                        val precision = rs.getInt("numeric_precision").takeUnless { rs.wasNull() }
                        val scale = rs.getInt("numeric_scale").takeUnless { rs.wasNull() }
                        precision to scale
                    }
                }
        }
}
