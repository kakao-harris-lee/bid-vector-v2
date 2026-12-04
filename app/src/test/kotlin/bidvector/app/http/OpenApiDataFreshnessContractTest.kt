package bidvector.app.http

import bidvector.procurement.BusinessDivision
import bidvector.procurement.CollectionBranch
import bidvector.workflow.evaluation.UnjudgedQualificationAxis
import bidvector.workflow.freshness.AwardMethodScope
import bidvector.workflow.freshness.CollectionFreshnessVerdict
import bidvector.workflow.freshness.FreshnessJudgementAbsence
import bidvector.workflow.freshness.JudgedQualificationAxis
import bidvector.workflow.freshness.NotificationEvaluationAbsence
import bidvector.workflow.suggestion.SUGGESTION_UNJUDGED_AXES
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** operation 과 스키마의 좌표 — **구현 상수에서 받는다**(리터럴을 쓰면 등식을 세우지 않고 말만 한다). */
private const val SCHEMA = "DataFreshness"
private val DATA_FRESHNESS_PATH = AccountScopedRoutes.DATA_FRESHNESS

/** 실패 문면의 주체 — 갈래 줄은 깊이 1 객체라 「스키마 의 칸」으로 부를 수 없다. */
private const val BRANCH_SUBJECT = "$SCHEMA 의 branches 원소"

/**
 * 신선도 operation 의 **계약 대조**(M17/17C) — 키 집합 · 닫힌 어휘 · 보안 선언 · 상태 코드.
 *
 * `OpenApiContractTest` 가 문서 전체의 성질(평탄 · 중복 키)을 재고, 이 class 는 operation 하나를
 * 잰다(`OpenApiMyBidResultContractTest` 선례). 실제 왕복은 `DataFreshnessEndpointTest` 가 잰다.
 *
 * 어휘는 **구현 열거에서** 받는다 — test 안에 손으로 쓴 집합과 맞대면 생산자의 글자를 바꾸는
 * 변이가 문서도 test 도 그대로인 채 wire 만 바꾼다(선례의 변이 F).
 *
 * 읽기는 **`OpenApiSpecSupport` 의 공용 헬퍼**로 간다. 앞 판은 어휘 읽기·경로 탐색·필드 반사를
 * 이 파일에 `private` 로 다시 적었고, 그 사본이 같은 패키지의 다른 계약 test 와 짝을 이뤄 중복
 * 래칫이 올랐다(실측: 블록 넷). 공용 자리로 옮기면 그 짝이 사라지고 **fail-closed 성질도 한
 * 자리에서 온다** — 선언이 없거나 비면 던지므로 집합 등식이 공허하게 초록이 되지 않는다.
 */
class OpenApiDataFreshnessContractTest {
    private val spec: Map<String, Any?> by lazy { loadOpenApiSpec() }

    private fun operation(): Map<String, Any?> = spec.operationOf(DATA_FRESHNESS_PATH, "get")

    private fun branchItem(): Map<String, Any?> = spec.propertyItemsSchema(SCHEMA, "branches")

    @Test
    fun `최상위 키가 Kotlin DTO 와 같고 전부 required 다`() {
        val keys = declaredFieldNames(DataFreshnessResponse::class.java)

        keys shouldBe spec.propertyKeys(SCHEMA)
        keys shouldBe spec.requiredKeys(SCHEMA)
    }

    /**
     * 갈래 한 줄의 키는 DTO 와 같고 **required 는 둘**이다 — 날짜 둘은 `NEVER_COLLECTED` 에서
     * 비므로 required 에 들 수 없다. 둘을 required 로 올리는 변경은 그 상태를 표현 불가로 만든다.
     */
    @Test
    fun `갈래 한 줄의 키가 DTO 와 같고 날짜 둘은 required 밖이다`() {
        val item = branchItem()

        @Suppress("UNCHECKED_CAST")
        val properties = item["properties"] as Map<String, Any?>

        @Suppress("UNCHECKED_CAST")
        val required = (item["required"] as List<String>).toSet()

        properties.keys shouldBe declaredFieldNames(BranchFreshnessResponse::class.java)
        required shouldBe setOf("branch", "verdict")
    }

    /**
     * 판정하지 않는 갈래의 **사유 어휘**(수정 r1) — `null` 을 함께 싣는다. 선언과 실제로 나가는
     * 값이 함께 서야 한다: 사유는 `NOT_JUDGED` 가 아닌 줄에서 `null` 로 나간다.
     */
    @Test
    fun `판정 부재 사유 어휘가 구현 열거와 같고 null 을 함께 싣는다`() {
        val item = branchItem()

        @Suppress("UNCHECKED_CAST")
        val properties = item["properties"] as Map<String, Any?>

        @Suppress("UNCHECKED_CAST")
        val definition = properties["notJudgedReason"] as Map<String, Any?>

        @Suppress("UNCHECKED_CAST")
        val declared = definition["enum"] as List<String?>
        definition["nullable"] shouldBe true
        declared.filterNotNull() shouldBe FreshnessJudgementAbsence.entries.map { it.name }
        declared.any { it == null } shouldBe true
    }

    @Test
    fun `닫힌 어휘 여섯이 구현 열거와 같다`() {
        branchItem().itemPropertyEnum("branch", BRANCH_SUBJECT) shouldBe CollectionBranch.entries.map { it.name }
        branchItem().itemPropertyEnum("verdict", BRANCH_SUBJECT) shouldBe
            CollectionFreshnessVerdict.entries.map { it.name }
        spec.propertyEnum(SCHEMA, "notificationEvaluationUnavailableReason") shouldBe
            NotificationEvaluationAbsence.entries.map { it.name }
        spec.propertyEnum(SCHEMA, "awardMethodScope") shouldBe AwardMethodScope.entries.map { it.name }
        spec.propertyItemEnum(SCHEMA, "supportedBusinessDivisions") shouldBe
            BusinessDivision.entries.map { it.name }
        spec.propertyItemEnum(SCHEMA, "judgedQualificationAxes") shouldBe
            JudgedQualificationAxis.entries.map { it.name }
    }

    /**
     * 미판정 축의 어휘는 **제안 목록과 같은 원천**이다(사본이 아니다) — 한쪽만 늘면 두 화면이
     * 다른 집합을 말하고, 운영자는 어느 쪽이 맞는지 알 수 없다.
     */
    @Test
    fun `미판정 축 어휘가 제안 목록과 같은 원천에서 온다`() {
        val declared = spec.propertyItemEnum(SCHEMA, "unjudgedQualificationAxes").toSet()

        declared shouldBe SUGGESTION_UNJUDGED_AXES.map { it.name }.toSet()
        declared shouldBe UnjudgedQualificationAxis.entries.map { it.name }.toSet()
    }

    /**
     * 세션 보안 하나 · 상태 코드 넷 · **질의 인자 없음**. 인자가 있으면 「계정마다 같은 응답」이
     * 인자에 따라 갈라질 자리가 생긴다 — 그래서 그 부재를 선언으로 잠근다.
     */
    @Test
    fun `세션 보안과 상태 코드 넷을 선언하고 질의 인자는 없다`() {
        @Suppress("UNCHECKED_CAST")
        val security = operation()["security"] as List<Map<String, Any?>>

        security.single().keys shouldBe setOf("browserSession")
        spec.responseStatusCodes(DATA_FRESHNESS_PATH, "get").sorted() shouldContainExactly
            listOf("200", "401", "406", "500")
        operation()["parameters"] shouldBe null
    }
}
