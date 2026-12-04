package bidvector.adapters.evaluationsnapshot

import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.workflow.evaluation.SnapshotDropReason
import bidvector.workflow.evaluation.SnapshotDropStage
import bidvector.workflow.evaluation.SnapshotFloorGrounds
import bidvector.workflow.evaluation.SnapshotLicenseVerdict
import bidvector.workflow.evaluation.SnapshotMlState
import bidvector.workflow.evaluation.SnapshotOutcome
import bidvector.workflow.evaluation.SnapshotUncertainReason
import bidvector.workflow.evaluation.SnapshotVerdict
import bidvector.workflow.evaluation.SnapshotVerdictReason
import bidvector.workflow.evaluation.SnapshotWatchRule
import bidvector.workflow.evaluation.SnapshotWatchUndeterminable
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * **어휘 등식**(M17/17D) — V32 의 CHECK 가 든 낱말 집합과 도메인 열거의 `name` 집합이 같다.
 *
 * 이 등식이 닫는 것은 **한쪽만 늘리는 편집**이다. 가지를 늘리면 투영의 소진 `when` 이 컴파일을
 * 멈추고, SQL 어휘를 늘리지 않으면 그 값의 적재가 거부되며(그래서 「저장되지 않았다」로 조용히
 * 내려간다), 이 등식을 갱신하지 않으면 집합이 어긋나 붉는다. 세 겹이 서로를 잡는다.
 *
 * **목록을 test 에 베껴 적지 않는다** — 베끼면 DB 의 어휘가 줄어도 이 등식이 그것을 보지 못한다.
 * 어휘는 `pg_constraint` 의 정의 문면에서 뽑고, 기댓값은 열거의 `entries` 에서 뽑는다.
 *
 * **고르는 술어는 「그 제약이 참조하는 열이 정확히 하나이고 그 열이 대상」이다**(V31 의 같은 축이
 * 겪은 오염의 처방 — 짝 CHECK 는 두 열을 함께 들어 어휘를 서로 오염시킨다).
 */
class EvaluationSnapshotVocabularyTest : PersistenceTestSupport() {
    @Test
    fun `평가 축 어휘가 도메인 열거와 같다`() {
        vocabularyOf("outcome") shouldContainExactlyInAnyOrder SnapshotOutcome.entries.map { it.name }
        vocabularyOf("verdict") shouldContainExactlyInAnyOrder SnapshotVerdict.entries.map { it.name }
        vocabularyOf("drop_reason") shouldContainExactlyInAnyOrder SnapshotDropReason.entries.map { it.name }
        vocabularyOf("watch_undeterminable") shouldContainExactlyInAnyOrder
            SnapshotWatchUndeterminable.entries.map { it.name }
    }

    /**
     * 사다리 단계의 도메인 타입은 sealed 지만 **저장 어휘는 열거**다([SnapshotDropStage]) — 그래서
     * 이 등식도 다른 열한 축과 같은 모양이고 반사(reflection)를 쓰지 않는다.
     *
     * 처음 판은 `sealedSubclasses` 로 하위 타입을 훑었다. 그 길은 `kotlin-reflect` 를 adapters 의
     * test classpath 에 들여야 했고(`-Werror` 가 경고를 실패로 올렸다), 더 중요하게는 **저장 어휘가
     * 도메인 타입 이름이라는 설계**를 전제했다 — 그 전제를 바꿨으므로 이 자리도 바뀐다. 단계가 늘
     * 때 막는 것은 이 test 가 아니라 투영의 **소진 `when`** 이다(더 이른 자리다).
     */
    @Test
    fun `사다리 단계 어휘가 저장 열거 전수와 같다`() {
        vocabularyOf("drop_stage") shouldContainExactlyInAnyOrder SnapshotDropStage.entries.map { it.name }
    }

    /**
     * 배열 열 둘 — 어휘는 `<@ ARRAY[…]` 의 **담김** 술어로 적혀 있다. 길이 상한은 **없다**
     * (D-17D-12): 상한을 두면 규칙이 늘어난 날 평가가 받아들인 행을 표가 거부하고, 그 거부가
     * 「이번 평가는 저장되지 않았다」로 조용히 내려간다.
     */
    @Test
    fun `배열 축 어휘가 도메인 열거와 같고 길이 상한이 없다`() {
        vocabularyOf("verdict_reasons") shouldContainExactlyInAnyOrder SnapshotVerdictReason.entries.map { it.name }
        vocabularyOf("failed_watch_rules") shouldContainExactlyInAnyOrder SnapshotWatchRule.entries.map { it.name }

        constraintDefinitionOf("failed_watch_rules").contains("array_length") shouldBe false
        constraintDefinitionOf("verdict_reasons").contains("array_length") shouldBe false
    }

    @Test
    fun `자격 축과 하한 축과 ML 축의 어휘가 도메인 열거와 같다`() {
        vocabularyOf("license_verdict") shouldContainExactlyInAnyOrder SnapshotLicenseVerdict.entries.map { it.name }
        vocabularyOf("license_uncertain_reason") shouldContainExactlyInAnyOrder
            SnapshotUncertainReason.entries.map { it.name }
        vocabularyOf("floor_rate_grounds") shouldContainExactlyInAnyOrder SnapshotFloorGrounds.entries.map { it.name }
        vocabularyOf("ml_state") shouldContainExactlyInAnyOrder SnapshotMlState.entries.map { it.name }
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

    /** 자격 요건 출처 필드 — 조달청 필드 이름 둘이고 도메인 열거가 아니다(수집 계약의 낱말이다). */
    @Test
    fun `자격 요건 출처 필드 어휘가 둘이다`() {
        vocabularyOf("license_requirement_source_fields") shouldContainExactlyInAnyOrder
            listOf("LcnsLmtNm", "PermsnIndstrytyList")
    }

    private fun vocabularyOf(
        column: String,
        table: String = "evaluation_snapshot",
    ): List<String> = QUOTED_LITERAL.findAll(constraintDefinitionOf(column, table)).map { it.groupValues[1] }.toList()

    /**
     * 그 열 **하나만** 참조하는 CHECK 의 정의 문면. 하나만 잡히는지도 단언한다 — 둘이 잡히면 어느
     * 것을 읽었는지가 순서에 달리고, 0 이면 제약을 지우는 편집이 초록으로 지난다.
     */
    private fun constraintDefinitionOf(
        column: String,
        table: String = "evaluation_snapshot",
    ): String {
        val definitions = mutableListOf<String>()
        dataSource().connection.use { connection ->
            connection
                .prepareStatement(
                    "SELECT pg_get_constraintdef(c.oid) FROM pg_constraint c " +
                        "JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = c.conkey[1] " +
                        "WHERE c.conrelid = ?::regclass AND c.contype = 'c' " +
                        "AND cardinality(c.conkey) = 1 AND a.attname = ?",
                ).use { statement ->
                    statement.setString(1, table)
                    statement.setString(2, column)
                    statement.executeQuery().use { rows ->
                        while (rows.next()) definitions += rows.getString(1)
                    }
                }
        }
        definitions.size shouldBe 1
        return definitions.single()
    }

    private companion object {
        /** `'VALUE'::text` 꼴에서 낱말만 뽑는다 — 캐스트 표기는 Postgres 가 붙인다. */
        private val QUOTED_LITERAL = Regex("'([^']+)'")
    }
}
