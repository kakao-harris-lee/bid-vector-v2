package bidvector.adapters.persistence

import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * S-5 축 7(트리거) — `CleanMigrationTest`(sizeGate 500줄, v2-지침서.md §5)에서 분리한 파일.
 * D-3D-6 여덟 축 중 트리거 하나만 다룬다(다른 일곱 축은 `CleanMigrationTest`).
 */
class CleanMigrationTriggerTest : PersistenceTestSupport() {
    /**
     * (표, 트리거 이름) 쌍 — PostgreSQL 은 트리거
     * 이름을 표마다 독립으로 유일화한다 — 예전 `Set<String>`(전역 DISTINCT 이름)은 신설
     * 표가 **기존 표의 트리거 이름을 재사용**하면(예: `edit_session` 에 `guard_notice_status`
     * 라는 이름의 새 트리거) 이름 집합이 안 변해 놓쳤다(D-6B1-3 이 금지한 「session_version
     * 을 건드리는 트리거」가 바로 이 형태로 숨을 수 있었다).
     */
    private data class TriggerSpec(
        val table: String,
        val name: String,
    )

    // F-5로 3개 신설(opening_result 2·qualification_text 1), N-2 뒤 status 축 1개 추가.
    private val expectedTriggers =
        setOf(
            TriggerSpec("notice", "guard_notice_base_amount"),
            TriggerSpec("notice", "guard_notice_estimated_amount"),
            TriggerSpec("notice", "guard_notice_allocated_budget"),
            TriggerSpec("notice", "guard_notice_floor_rate"),
            TriggerSpec("notice", "guard_notice_status"),
            TriggerSpec("notice", "notice_revision_bump_trigger"),
            TriggerSpec("notice", "notice_audit_insert_trigger"),
            TriggerSpec("account", "account_closure_guard"),
            TriggerSpec("raw_observation", "raw_observation_append_only"),
            TriggerSpec("notice_audit", "notice_audit_append_only"),
            // M7/7B — append-only 셋(V21). `bid_case` 에는 트리거가 없다 —
            // 그 표는 전이가 상태를 바꾸므로 UPDATE 가 정당하고, 대신 열 단위 GRANT 가
            // 바꿀 수 있는 열을 여덟으로 좁힌다.
            TriggerSpec("bid_case_transition", "bid_case_transition_append_only"),
            TriggerSpec("bid_draft", "bid_draft_append_only"),
            TriggerSpec("bid_record", "bid_record_append_only"),
            TriggerSpec("opening_result", "guard_opening_result_winning_rate"),
            TriggerSpec("opening_result", "guard_opening_result_derived_base_amount"),
            TriggerSpec("qualification_text", "guard_qualification_text_raw_text"),
            // 층 C 부모 fact 슬롯 가드(추가만, 스키마 스냅샷 래칫 예외).
            TriggerSpec("opening_result", "guard_opening_result_final_award_amount"),
            TriggerSpec("opening_result", "guard_opening_result_final_award_company_name"),
            TriggerSpec("opening_result", "guard_opening_result_participant_count"),
            TriggerSpec("opening_result", "guard_opening_result_progress_division"),
            TriggerSpec("opening_result", "guard_opening_result_planned_price"),
            TriggerSpec("opening_result", "guard_opening_result_opening_base_amount"),
            TriggerSpec("opening_result", "guard_opening_result_total_reserve_price_candidate_count"),
            TriggerSpec("opening_result", "guard_opening_result_actual_opening_at"),
            // 층 B 자식 표 가드.
            TriggerSpec("opening_reserve_price", "guard_opening_reserve_price_base_reserve_price"),
            TriggerSpec("opening_reserve_price", "guard_opening_reserve_price_is_drawn"),
            TriggerSpec("opening_reserve_price", "guard_opening_reserve_price_draw_count"),
            // 개찰완료 축 부모 슬롯 가드(추가만, 스키마 스냅샷 래칫 예외 D-3F-6).
            TriggerSpec("opening_result", "guard_opening_result_opening_rank_one"),
            TriggerSpec("opening_result", "guard_opening_result_draw_numbers"),
            // M9/ops-migrations(OPS-05, V26) — 종단 사유 관문. 「새로 종단에 닿는 INSERT·UPDATE 는
            // 사유를 요구하고, 적힌 사유는 바꿀 수 없다」를 이 트리거가 진다(CHECK 로는 기존
            // 종단 행 때문에 「종단이면 사유가 있다」를 적을 수 없다 — V26 머리말).
            TriggerSpec("outbox", "outbox_terminal_reason_required"),
            // M9/ops-migrations(OPS-10, V27) — 릴리스 관문 둘. 「새 행은 식별자를 요구하고 적힌
            // 식별자는 **한 번만 적는다**(지우기·바꿔치기 둘 다 거부)」가 여기 산다(CHECK 로는 기존
            // 행 때문에 NOT NULL 을 못 적는다).
            TriggerSpec("outbox", "outbox_release_sha_required"),
            TriggerSpec("collection_run", "collection_run_release_sha_required"),
            // (D-6B1-8, 등재) — `edit_session`(V8__edit_session.sql)은 트리거가
            // 0개다. session_version 은 애플리케이션이 싣고 DB 는 전제조건으로만 검사한다
            // (D-6B1-3) — 트리거로 값을 정하면 그 전제조건 자체가 무의미해진다. `edit_session`
            // 을 대상으로 하는 행이 이 목록에 하나도 없다는 것 자체가 그 부재의 등재다.
            // M16/16C(V31) — shadow 기록은 **UPDATE 만** 거부한다. 이름이 `%append_only` 가
            // **아닌 것이 의도**다: DELETE 는 열려 있어야 한다(보존 1년 파기가 그 경로다). 그래서
            // 위 「append-only 트리거」 두 부가 축의 `LIKE '%append_only'` 모집단에 들지 않고,
            // 「UPDATE 만 거부한다」의 거동 증인은 `JdbcMlShadowRecordStoreTest`(소유자 UPDATE 거부)와
            // `RetentionSweepTest`(기한 지난 행이 실제로 사라진다) 둘이다.
            TriggerSpec("ml_shadow_prediction", "ml_shadow_prediction_no_update"),
            // M17/17D(V32) — 같은 꼴이다: **UPDATE 만** 거부하고 DELETE 는 열어 둔다(보존 파기와
            // 탈퇴 파기가 그 경로다). 거동 증인은 `JdbcEvaluationSnapshotStoreTest`(소유자 UPDATE
            // 거부)와 `RetentionSweepTest`(기한 지난 행이 실제로 사라진다) 둘이다.
            TriggerSpec("evaluation_snapshot", "evaluation_snapshot_no_update"),
        )

    @Test
    fun `축7 트리거 목록이 (표, 이름) 쌍으로 기대와 같다`() {
        val actual = mutableSetOf<TriggerSpec>()
        dataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                statement
                    .executeQuery(
                        "SELECT DISTINCT event_object_table, trigger_name FROM information_schema.triggers " +
                            "WHERE trigger_schema = 'public'",
                    ).use { rs ->
                        while (rs.next()) {
                            actual += TriggerSpec(rs.getString("event_object_table"), rs.getString("trigger_name"))
                        }
                    }
            }
        }
        actual shouldContainExactlyInAnyOrder expectedTriggers
    }

    /**
     * **M6/6B-3 P-1 — append-only 트리거가 부르는 함수를 등재한다.** 이름만 재는 위 test 는
     * 이 slice 가 `raw_observation_append_only` 의 **몸통을 바꾼 것**(V18: DELETE 는 여전히
     * 거부, 마스킹 UPDATE 하나만 허용)을 보지 못한다 — 같은 이름이 다른 함수를 가리켜도
     * 집합이 그대로다. 함수 이름을 쌍으로 두면 그 교체가 장부에 **보인다**.
     *
     * 대상을 둘로 좁힌 이유: 이 slice 가 계약을 바꾼 트리거가 그 둘(그중 하나)이다. 나머지
     * 26 개의 함수 등재는 이 slice 가 만지지 않는 축이라 더하지 않는다(가드 인자 축은 아래
     * test 가 이미 그 26 개 가운데 값 가드 전부를 다른 방식으로 잠근다).
     */
    private val expectedAppendOnlyFunctions =
        mapOf(
            TriggerSpec("account", "account_closure_guard") to "account_closure_guard",
            TriggerSpec("raw_observation", "raw_observation_append_only") to "reject_mutation_except_masking",
            TriggerSpec("notice_audit", "notice_audit_append_only") to "reject_mutation",
            // M7/7B — append-only 셋(V21). `bid_case` 에는 트리거가 없다 —
            // 그 표는 전이가 상태를 바꾸므로 UPDATE 가 정당하고, 대신 열 단위 GRANT 가
            // 바꿀 수 있는 열을 여덟으로 좁힌다.
            TriggerSpec("bid_case_transition", "bid_case_transition_append_only") to
                "reject_mutation_except_owner_delete",
            TriggerSpec("bid_draft", "bid_draft_append_only") to "reject_mutation_except_owner_delete",
            TriggerSpec("bid_record", "bid_record_append_only") to "reject_mutation_except_owner_delete",
        )

    /**
     * **이벤트 집합도 등재한다**(수정 라운드 1). V18 이 `raw_observation` 의 트리거에 INSERT 를
     * 더했다 — 표지(`pii_masked_at`)를 적재가 미리 찍지 못하게 하는 관문이 그 이벤트에만 산다
     * (vr F-4). 이름·함수만 재면 그 관문이 **이벤트에서 빠지는 변경**이 장부 밖이고, 빠지면
     * 표지를 찍은 행이 조용히 들어와 영원히 마스킹되지 않는다.
     */
    private val expectedAppendOnlyEvents =
        mapOf(
            TriggerSpec("raw_observation", "raw_observation_append_only") to setOf("INSERT", "UPDATE", "DELETE"),
            TriggerSpec("notice_audit", "notice_audit_append_only") to setOf("UPDATE", "DELETE"),
            // M7/7B — append-only 셋(V21). `bid_case` 에는 트리거가 없다 —
            // 그 표는 전이가 상태를 바꾸므로 UPDATE 가 정당하고, 대신 열 단위 GRANT 가
            // 바꿀 수 있는 열을 여덟으로 좁힌다.
            TriggerSpec("bid_case_transition", "bid_case_transition_append_only") to setOf("UPDATE", "DELETE"),
            TriggerSpec("bid_draft", "bid_draft_append_only") to setOf("UPDATE", "DELETE"),
            TriggerSpec("bid_record", "bid_record_append_only") to setOf("UPDATE", "DELETE"),
        )

    @Test
    fun `축7 부가 — append-only 트리거의 이벤트 집합이 등재와 같다`() {
        val actual = mutableMapOf<TriggerSpec, MutableSet<String>>()
        dataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                statement
                    .executeQuery(
                        "SELECT event_object_table, trigger_name, event_manipulation " +
                            "FROM information_schema.triggers " +
                            "WHERE trigger_schema = 'public' AND trigger_name LIKE '%append_only'",
                    ).use { rs ->
                        while (rs.next()) {
                            val spec = TriggerSpec(rs.getString(1), rs.getString(2))
                            actual.getOrPut(spec) { mutableSetOf() } += rs.getString(3)
                        }
                    }
            }
        }
        actual shouldBe expectedAppendOnlyEvents
    }

    @Test
    fun `축7 부가 — append-only 트리거가 부르는 함수가 등재와 같다`() {
        val actual = mutableMapOf<TriggerSpec, String>()
        dataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                statement
                    .executeQuery(
                        "SELECT c.relname AS table_name, t.tgname, p.proname FROM pg_trigger t " +
                            "JOIN pg_class c ON c.oid = t.tgrelid " +
                            "JOIN pg_proc p ON p.oid = t.tgfoid " +
                            "WHERE NOT t.tgisinternal AND t.tgname LIKE '%_append_only'",
                    ).use { rs ->
                        while (rs.next()) {
                            actual[TriggerSpec(rs.getString("table_name"), rs.getString("tgname"))] =
                                rs.getString("proname")
                        }
                    }
            }
        }
        actual shouldBe expectedAppendOnlyFunctions
    }

    // P-1 — 동반 컬럼 목록이 트리거 정의(함수 인자) 한 자리에 있다.
    // 값 컬럼마다 그 축의 라벨 짝(통화·과세·provenance detail·origin 등) 전부가 여기 있어야
    // 한다 — 새 라벨 컬럼을 추가하고 이 목록에 넣는 것을 잊으면 이 test가 잡는다.
    private val expectedGuardArguments =
        mapOf(
            "guard_notice_base_amount" to
                listOf(
                    "base_amount_won",
                    "base_amount_provenance",
                    "base_amount_currency",
                    "base_amount_vat",
                    "base_amount_provenance_detail",
                ),
            "guard_notice_estimated_amount" to
                listOf(
                    "estimated_amount_won",
                    "estimated_amount_provenance",
                    "estimated_amount_currency",
                    "estimated_amount_vat",
                    "estimated_amount_provenance_detail",
                    "estimated_amount_source_key",
                ),
            "guard_notice_allocated_budget" to
                listOf("allocated_budget_won", "allocated_budget_provenance", "allocated_budget_provenance_detail"),
            "guard_notice_floor_rate" to
                listOf("floor_rate_fraction", "floor_rate_origin_kind", "floor_rate_origin_detail"),
            "guard_notice_status" to listOf("status"),
            // N-2 뒤 — V4(흡수본)가 넓힌 opening_result 가드 인자도 이 게이트가 본다.
            "guard_opening_result_final_award_amount" to
                listOf(
                    "final_award_amount_won",
                    "final_award_amount_currency",
                    "final_award_amount_provenance",
                    "final_award_amount_provenance_detail",
                ),
            "guard_opening_result_final_award_company_name" to listOf("final_award_company_name"),
            "guard_opening_result_participant_count" to listOf("participant_count"),
            "guard_opening_result_progress_division" to listOf("progress_division"),
            "guard_opening_result_planned_price" to
                listOf(
                    "planned_price_won",
                    "planned_price_currency",
                    "planned_price_provenance",
                    "planned_price_provenance_detail",
                ),
            "guard_opening_result_opening_base_amount" to
                listOf(
                    "opening_base_amount_won",
                    "opening_base_amount_currency",
                    "opening_base_amount_vat",
                    "opening_base_amount_provenance",
                    "opening_base_amount_provenance_detail",
                ),
            "guard_opening_result_total_reserve_price_candidate_count" to
                listOf("total_reserve_price_candidate_count"),
            "guard_opening_result_actual_opening_at" to listOf("actual_opening_at"),
            // 개찰완료 축 부모 슬롯(추가만). F-2 뒤 축별 관측 시각도 이
            // 트리거 인자에 실린다(F-1 뒤 축 단위 UPSERT 와 같은 자리, Sql.kt).
            "guard_opening_result_opening_rank_one" to
                listOf(
                    "opening_rank_one_kind",
                    "opening_rank_one_duplicate_count",
                    "opening_rank_one_bidder_name",
                    "opening_rank_one_bid_amount_won",
                    "opening_rank_one_bid_amount_currency",
                    "opening_rank_one_bid_rate_fraction",
                    "opening_rank_one_observed_at",
                ),
            "guard_opening_result_draw_numbers" to
                listOf(
                    "draw_numbers_kind",
                    "draw_numbers",
                    "draw_numbers_observed_at",
                    "draw_numbers_valid_range_max",
                ),
        )

    @Test
    fun `축7 부가 — 가드 트리거 인자(동반 컬럼)가 값 컬럼마다 라벨 짝을 전부 담는다`() {
        val actual = mutableMapOf<String, List<String>>()
        dataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                statement
                    .executeQuery(
                        "SELECT tgname, pg_get_triggerdef(oid) AS def FROM pg_trigger " +
                            "WHERE tgrelid = ANY(ARRAY['notice'::regclass, 'opening_result'::regclass]) " +
                            "AND NOT tgisinternal " +
                            "AND tgname IN (${expectedGuardArguments.keys.joinToString(",") { "'$it'" }})",
                    ).use { rs ->
                        while (rs.next()) {
                            val name = rs.getString("tgname")
                            val def = rs.getString("def")
                            val args = Regex("'([^']*)'").findAll(def).map { it.groupValues[1] }.toList()
                            actual[name] = args
                        }
                    }
            }
        }
        actual shouldBe expectedGuardArguments
    }
}
