package bidvector.adapters.evaluationsnapshot

import bidvector.adapters.persistence.FloorRateOriginCodec
import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.procurement.NoticeStatus
import bidvector.procurement.ProvenanceKind
import bidvector.qualification.LicenseValidity
import bidvector.qualification.RequirementSourceField
import bidvector.workflow.evaluation.SnapshotBaseAmountResolution
import bidvector.workflow.evaluation.SnapshotDropReason
import bidvector.workflow.evaluation.SnapshotDropStage
import bidvector.workflow.evaluation.SnapshotFloorGrounds
import bidvector.workflow.evaluation.SnapshotLicenseVerdict
import bidvector.workflow.evaluation.SnapshotMlState
import bidvector.workflow.evaluation.SnapshotMlUnavailableReason
import bidvector.workflow.evaluation.SnapshotOutcome
import bidvector.workflow.evaluation.SnapshotUncertainReason
import bidvector.workflow.evaluation.SnapshotVerdict
import bidvector.workflow.evaluation.SnapshotVerdictReason
import bidvector.workflow.evaluation.SnapshotWatchRule
import bidvector.workflow.evaluation.SnapshotWatchUndeterminable
import bidvector.workflow.notificationinbox.NotificationInboxOutcome
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * **어휘 등식**(M17/17D) — V32 의 CHECK 가 든 낱말 집합과 도메인 어휘의 이름 집합이 같다.
 *
 * 이 등식이 닫는 것은 **한쪽만 늘리는 편집**이다. 가지를 늘리면 투영의 소진 `when` 이 컴파일을
 * 멈추고, SQL 어휘를 늘리지 않으면 그 값의 적재가 거부되며(그래서 「저장되지 않았다」로 조용히
 * 내려간다), 이 등식을 갱신하지 않으면 집합이 어긋나 붉는다. 세 겹이 서로를 잡는다.
 *
 * **목록을 test 에 베껴 적지 않는다** — 베끼면 DB 의 어휘가 줄어도 이 등식이 그것을 보지 못한다.
 * 어휘는 `pg_constraint` 의 정의 문면에서 뽑고, 기댓값은 열거의 `entries` 에서 뽑는다.
 *
 * **등식의 자리 집합도 베껴 적지 않는다**(vr r1 F-1). 축을 손으로 열거하던 판에서는 어휘 CHECK 를
 * 가진 열 **열아홉 중 열둘**만 등식을 받았고, 나머지 일곱(`notice_status`·`inbox_outcome`·
 * `license_validity`·`base_amount_provenance`·`base_amount_resolution`·`floor_rate_origin_kind`·
 * `ml_unavailable_reason`)의 낱말을 지우는 변이가 전건에서 초록이었다. 그래서 자리 집합은
 * **카탈로그가 정한다**: 어휘 CHECK 를 가진 열이 늘면 [VOCABULARY_SOURCES] 에 등재하지 않고는
 * 초록이 되지 않는다.
 *
 * **고르는 술어는 「그 제약이 참조하는 열이 정확히 하나이고 정의에 빈 문자열 아닌 낱말이 있으며
 * 꼴 술어(`~`)가 아니다」**다(V31 의 같은 축이 겪은 오염의 처방 — 짝 CHECK 는 두 열을 함께 들어
 * 어휘를 서로 오염시키고, `<> ''` 와 `~ '^[0-9]{3}$'` 는 어휘가 아니라 꼴이다).
 *
 * **반사(reflection)를 쓰지 않는다.** sealed 어휘 셋(`NotificationInboxOutcome`·`LicenseValidity`
 * 와 꼴 상수 둘)은 `entries` 가 없어 **값을 들어** 이름을 읽는다 — `kotlin-reflect` 를 adapters 의
 * test classpath 에 들이면 `-Werror` 가 경고를 실패로 올리고, 하위 타입 훑기는 「저장 어휘가 도메인
 * 타입 이름이다」를 전제한다. 가지가 늘 때 막는 것은 이 test 가 아니라 투영의 소진 `when` 이다
 * (더 이른 자리다).
 */
class EvaluationSnapshotVocabularyTest : PersistenceTestSupport() {
    @Test
    fun `어휘 CHECK 를 가진 열 전수가 도메인 어휘와 같다`() {
        val catalog = vocabularyColumns()

        withClue("어휘 열이 0 이면 등식이 공허하다") { catalog.isEmpty() shouldBe false }
        withClue("카탈로그의 어휘 열과 등재한 자리가 같다") {
            catalog shouldContainExactlyInAnyOrder VOCABULARY_SOURCES.keys
        }
        VOCABULARY_SOURCES.forEach { (column, words) ->
            withClue(column) { vocabularyOf(column) shouldContainExactlyInAnyOrder words }
        }
    }

    /**
     * 배열 열의 어휘는 `<@ ARRAY[…]` 의 **담김** 술어로 적혀 있다. 길이 상한은 **없다**(D-17D-12):
     * 상한을 두면 규칙이 늘어난 날 평가가 받아들인 행을 표가 거부하고, 그 거부가 「이번 평가는
     * 저장되지 않았다」로 조용히 내려간다.
     */
    @Test
    fun `닫힌 어휘 배열에 길이 상한이 없다`() {
        constraintDefinitionOf("failed_watch_rules").contains("array_length") shouldBe false
        constraintDefinitionOf("verdict_reasons").contains("array_length") shouldBe false
    }

    /**
     * **같은 열거를 적는 두 표는 같은 낱말을 쓴다** — `ml_unavailable_reason` 은 V31 이 이미 적었고
     * V32 가 둘째다. 두 표가 다른 꼴(한쪽 PascalCase · 한쪽 SCREAMING)을 쓰면 같은 사실이 두 어휘로
     * 갈리고, 뒤에 그 둘을 맞대는 질의가 조용히 0 행을 낸다.
     *
     * **등식이 아니라 포함이다.** V31 의 그 열은 이름이 `reason` 이고 **두 열거를 한 열에 담는다**
     * (미가용 + 측정불가 — 어느 어휘인지는 그 표의 `outcome` 이 정한다). 그래서 재는 것은 「내가
     * 적는 낱말이 전부 저쪽에도 있는가」이고, 저쪽이 더 많은 것은 저쪽의 축이다. 꼴이 갈리면
     * 포함이 깨지므로 이 방향만으로도 어휘 표류를 잡는다.
     */
    @Test
    fun `ML 미가용 사유 어휘가 V31 의 표와 같은 낱말을 쓴다`() {
        val mine = vocabularyOf("ml_unavailable_reason")
        val v31 = vocabularyOf("reason", table = "ml_shadow_prediction")

        withClue("한쪽이 비면 포함이 공허하다") {
            listOf(mine.isEmpty(), v31.isEmpty()) shouldBe listOf(false, false)
        }
        withClue("V32 가 적는 낱말이 V31 의 꼴과 갈렸다") { mine - v31.toSet() shouldBe emptyList() }
    }

    private fun vocabularyOf(
        column: String,
        table: String = "evaluation_snapshot",
    ): List<String> = wordsOf(constraintDefinitionOf(column, table))

    /** 어휘 CHECK 를 가진 열 — **카탈로그가 낸다**(손으로 적은 자리 목록은 열이 늘면 낡는다). */
    private fun vocabularyColumns(table: String = "evaluation_snapshot"): Set<String> =
        singleColumnChecksOf(table).filterValues { definitions -> definitions.any(::isVocabulary) }.keys

    /**
     * 그 열 **하나만** 참조하는 어휘 CHECK 의 정의 문면. 하나만 잡히는지도 단언한다 — 둘이 잡히면
     * 어느 것을 읽었는지가 순서에 달리고, 0 이면 제약을 지우는 편집이 초록으로 지난다.
     */
    private fun constraintDefinitionOf(
        column: String,
        table: String = "evaluation_snapshot",
    ): String {
        val definitions = singleColumnChecksOf(table)[column].orEmpty().filter(::isVocabulary)
        definitions.size shouldBe 1
        return definitions.single()
    }

    private fun singleColumnChecksOf(table: String): Map<String, List<String>> {
        val rows = mutableListOf<Pair<String, String>>()
        dataSource().connection.use { connection ->
            connection
                .prepareStatement(
                    "SELECT a.attname, pg_get_constraintdef(c.oid) FROM pg_constraint c " +
                        "JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = c.conkey[1] " +
                        "WHERE c.conrelid = ?::regclass AND c.contype = 'c' " +
                        "AND cardinality(c.conkey) = 1",
                ).use { statement ->
                    statement.setString(1, table)
                    statement.executeQuery().use { result ->
                        while (result.next()) rows += result.getString(1) to result.getString(2)
                    }
                }
        }
        return rows.groupBy({ it.first }, { it.second })
    }

    private companion object {
        /**
         * `'VALUE'::text` 꼴에서 낱말만 뽑는다 — 캐스트 표기는 Postgres 가 붙인다.
         *
         * **캐스트까지 읽는다.** 캐스트를 빼고 `'([^']+)'` 로 읽던 판은 수 비교를 어휘로 잘못
         * 집었다(실측: `base_amount_won BETWEEN 0 AND 9223372036854775807` 이 정의 문면에서
         * `'0'::numeric`·`'9223372036854775807'::numeric` 으로 나온다 — 그 열이 「등재되지 않은
         * 어휘 열」로 잡혀 붉었다). 이 표의 어휘 열은 전부 `text`·`text[]` 다.
         */
        private val QUOTED_LITERAL = Regex("'([^']+)'::text")

        /** 꼴 술어(`~`·`~~`)가 아니고 빈 문자열 아닌 낱말을 든 CHECK 가 어휘 CHECK 다. */
        private fun isVocabulary(definition: String): Boolean =
            !definition.contains('~') && wordsOf(definition).isNotEmpty()

        private fun wordsOf(definition: String): List<String> =
            QUOTED_LITERAL.findAll(definition).map { it.groupValues[1] }.toList()

        /**
         * 열 ↔ 그 열의 낱말을 내는 도메인 어휘. **열거면 `entries`, sealed·상수면 값을 든다** —
         * 어느 쪽도 낱말을 이 파일에 베껴 적지 않는다.
         */
        private val VOCABULARY_SOURCES: Map<String, List<String>> =
            mapOf(
                "notice_status" to NoticeStatus.entries.map { it.name },
                "inbox_outcome" to
                    listOf(
                        NotificationInboxOutcome.Created,
                        NotificationInboxOutcome.Updated,
                        NotificationInboxOutcome.Failed,
                    ).map { it.javaClass.simpleName },
                "outcome" to SnapshotOutcome.entries.map { it.name },
                "verdict" to SnapshotVerdict.entries.map { it.name },
                "verdict_reasons" to SnapshotVerdictReason.entries.map { it.name },
                "drop_stage" to SnapshotDropStage.entries.map { it.name },
                "drop_reason" to SnapshotDropReason.entries.map { it.name },
                "failed_watch_rules" to SnapshotWatchRule.entries.map { it.name },
                "watch_undeterminable" to SnapshotWatchUndeterminable.entries.map { it.name },
                "license_verdict" to SnapshotLicenseVerdict.entries.map { it.name },
                "license_uncertain_reason" to SnapshotUncertainReason.entries.map { it.name },
                "license_requirement_source_fields" to RequirementSourceField.entries.map { it.name },
                "license_validity" to listOf(LicenseValidity.NotVerified).map { it.javaClass.simpleName },
                "base_amount_provenance" to ProvenanceKind.entries.map { it.name },
                "base_amount_resolution" to SnapshotBaseAmountResolution.entries.map { it.name },
                "floor_rate_origin_kind" to
                    listOf(FloorRateOriginCodec.NOTICE_VALUE_KIND, FloorRateOriginCodec.STATUTORY_TABLE_KIND),
                "floor_rate_grounds" to SnapshotFloorGrounds.entries.map { it.name },
                "ml_state" to SnapshotMlState.entries.map { it.name },
                "ml_unavailable_reason" to SnapshotMlUnavailableReason.entries.map { it.name },
            )
    }
}
