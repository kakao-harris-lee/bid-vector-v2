package bidvector.app.http

import bidvector.procurement.BusinessDivision
import bidvector.procurement.CollectionBranch
import bidvector.workflow.evaluation.UnjudgedQualificationAxis
import bidvector.workflow.freshness.AwardMethodScope
import bidvector.workflow.freshness.CollectionFreshnessVerdict
import bidvector.workflow.freshness.JudgedQualificationAxis
import bidvector.workflow.freshness.NotificationEvaluationAbsence
import bidvector.workflow.suggestion.SUGGESTION_UNJUDGED_AXES
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.lang.reflect.Modifier

/** operation 의 좌표 — **구현 상수에서 받는다**(리터럴을 쓰면 등식을 세우지 않고 말만 한다). */
private val DATA_FRESHNESS_PATH = AccountScopedRoutes.DATA_FRESHNESS

/**
 * 신선도 operation 의 **계약 대조**(M17/17C) — 키 집합 · 닫힌 어휘 · 보안 선언 · 상태 코드.
 *
 * `OpenApiContractTest` 가 문서 전체의 성질(평탄 · 중복 키)을 재고, 이 class 는 operation 하나를
 * 잰다(`OpenApiMyBidResultContractTest` 선례). 실제 왕복은 `DataFreshnessEndpointTest` 가 잰다.
 *
 * 어휘는 **구현 열거에서** 받는다 — test 안에 손으로 쓴 집합과 맞대면 생산자의 글자를 바꾸는
 * 변이가 문서도 test 도 그대로인 채 wire 만 바꾼다(선례의 변이 F).
 */
@Suppress("UNCHECKED_CAST")
class OpenApiDataFreshnessContractTest {
    private val spec: Map<String, Any?> by lazy { loadOpenApiSpec() }

    private fun declaredFieldNames(type: Class<*>): Set<String> =
        type.declaredFields
            .filterNot { it.isSynthetic || Modifier.isStatic(it.modifiers) }
            .map { it.name }
            .toSet()

    private fun operation(): Map<String, Any?> {
        val paths = spec["paths"] as Map<String, Any?>
        val path = paths[DATA_FRESHNESS_PATH] as? Map<String, Any?>
        return requireNotNull(path) { "$DATA_FRESHNESS_PATH operation 이 계약에 없다" }["get"] as Map<String, Any?>
    }

    private fun propertiesOf(schema: Map<String, Any?>): Map<String, Any?> = schema["properties"] as Map<String, Any?>

    private fun branchItemSchema(): Map<String, Any?> =
        (propertiesOf(spec.schema("DataFreshness"))["branches"] as Map<String, Any?>)["items"] as Map<String, Any?>

    private fun enumOf(
        properties: Map<String, Any?>,
        key: String,
    ): Set<String> {
        val definition = requireNotNull(properties[key] as? Map<String, Any?>) { "계약에 $key 가 없다" }
        val values = requireNotNull(definition["enum"] as? List<String>) { "$key 가 enum 이 아니다" }
        return values.toSet()
    }

    private fun itemEnumOf(
        properties: Map<String, Any?>,
        key: String,
    ): Set<String> {
        val definition = requireNotNull(properties[key] as? Map<String, Any?>) { "계약에 $key 가 없다" }
        val items = requireNotNull(definition["items"] as? Map<String, Any?>) { "$key 가 배열이 아니다" }
        val values = requireNotNull(items["enum"] as? List<String>) { "$key 의 아이템이 enum 이 아니다" }
        return values.toSet()
    }

    @Test
    fun `최상위 키가 Kotlin DTO 와 같고 전부 required 다`() {
        val keys = declaredFieldNames(DataFreshnessResponse::class.java)

        keys shouldBe spec.propertyKeys("DataFreshness")
        keys shouldBe spec.requiredKeys("DataFreshness")
    }

    /**
     * 갈래 한 줄의 키는 DTO 와 같고 **required 는 둘**이다 — 날짜 둘은 `NEVER_COLLECTED` 에서
     * 비므로 required 에 들 수 없다. 둘을 required 로 올리는 변경은 그 상태를 표현 불가로 만든다.
     */
    @Test
    fun `갈래 한 줄의 키가 DTO 와 같고 날짜 둘은 required 밖이다`() {
        val item = branchItemSchema()

        propertiesOf(item).keys shouldBe declaredFieldNames(BranchFreshnessResponse::class.java)
        (item["required"] as List<String>).toSet() shouldBe setOf("branch", "verdict")
    }

    @Test
    fun `닫힌 어휘 여섯이 구현 열거와 같다`() {
        val top = propertiesOf(spec.schema("DataFreshness"))
        val branch = propertiesOf(branchItemSchema())

        enumOf(branch, "branch") shouldBe CollectionBranch.entries.map { it.name }.toSet()
        enumOf(branch, "verdict") shouldBe CollectionFreshnessVerdict.entries.map { it.name }.toSet()
        enumOf(top, "notificationEvaluationUnavailableReason") shouldBe
            NotificationEvaluationAbsence.entries.map { it.name }.toSet()
        enumOf(top, "awardMethodScope") shouldBe AwardMethodScope.entries.map { it.name }.toSet()
        itemEnumOf(top, "supportedBusinessDivisions") shouldBe BusinessDivision.entries.map { it.name }.toSet()
        itemEnumOf(top, "judgedQualificationAxes") shouldBe JudgedQualificationAxis.entries.map { it.name }.toSet()
    }

    /**
     * 미판정 축의 어휘는 **제안 목록과 같은 원천**이다(사본이 아니다) — 한쪽만 늘면 두 화면이
     * 다른 집합을 말하고, 운영자는 어느 쪽이 맞는지 알 수 없다.
     */
    @Test
    fun `미판정 축 어휘가 제안 목록과 같은 원천에서 온다`() {
        val declared = itemEnumOf(propertiesOf(spec.schema("DataFreshness")), "unjudgedQualificationAxes")

        declared shouldBe SUGGESTION_UNJUDGED_AXES.map { it.name }.toSet()
        declared shouldBe UnjudgedQualificationAxis.entries.map { it.name }.toSet()
    }

    @Test
    fun `세션 보안과 상태 코드 넷을 선언한다`() {
        val security = operation()["security"] as List<Map<String, Any?>>

        security.single().keys shouldBe setOf("browserSession")
        (operation()["responses"] as Map<String, Any?>).keys.sorted() shouldContainExactly
            listOf("200", "401", "406", "500")
    }

    /** 질의 인자가 **없다** — 있으면 「계정마다 같은 응답」이 인자에 따라 갈라질 자리가 생긴다. */
    @Test
    fun `질의 인자를 선언하지 않는다`() {
        operation()["parameters"] shouldBe null
    }
}
