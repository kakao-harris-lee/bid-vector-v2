package bidvector.app.http

import bidvector.procurement.CollectionBranch
import bidvector.workflow.freshness.CollectionFreshnessVerdict
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.io.File

/** 좌표 — **구현 상수에서 받는다**(리터럴을 쓰면 등식을 세우지 않고 말만 한다). */
private const val SCHEMA = "PublicDataFreshness"
private val PUBLIC_PATH = PublicRoutes.DATA_FRESHNESS

/** 실패 문면의 주체 — 갈래 줄은 깊이 1 객체라 「스키마 의 칸」으로 부를 수 없다. */
private const val BRANCH_SUBJECT = "$SCHEMA 의 branches 원소"

/**
 * 공개 operation 의 **계약 대조**(M17/17M) — 키 집합 · 닫힌 어휘 · **보안 선언이 빈 배열** ·
 * 상태 코드.
 *
 * 인증 표면의 같은 축은 `OpenApiDataFreshnessContractTest` 가 잰다. **두 class 가 따로 있는 것이
 * 계약의 내용이다**(D-10): 한쪽 스키마를 다른 쪽에서 유도하면 인증 표면이 칸을 늘리는 날 공개
 * 범위가 아무 결정도 없이 함께 자라고 **두 test 가 모두 초록**이다.
 *
 * 어휘는 **구현 열거에서** 받는다 — test 안에 손으로 쓴 집합과 맞대면 생산자의 글자를 바꾸는
 * 변이가 문서도 test 도 그대로인 채 wire 만 바꾼다.
 */
class OpenApiPublicDataFreshnessContractTest {
    private val spec: Map<String, Any?> by lazy { loadOpenApiSpec() }

    private fun operation(): Map<String, Any?> = spec.operationOf(PUBLIC_PATH, "get")

    @Suppress("UNCHECKED_CAST")
    private fun responseSchemaRef(
        status: String,
        mediaType: String = "application/json",
    ): String? {
        val response = (operation()["responses"] as? Map<String, Any?>)?.get(status) as? Map<String, Any?>
        val content = response?.get("content") as? Map<String, Any?>
        val schema = (content?.get(mediaType) as? Map<String, Any?>)?.get("schema") as? Map<String, Any?>
        return schema?.get("\$ref") as? String
    }

    private fun branchItem(): Map<String, Any?> = spec.propertyItemsSchema(SCHEMA, "branches")

    /**
     * 최상위는 **칸 하나**다. 인증 표면의 여섯 가운데 다섯이 여기 없다는 것이 투영의 내용이고,
     * DTO 반사와 맞대므로 **코드가 칸을 늘리면 문서가 함께 늘지 않는 한 붉어진다.**
     */
    @Test
    fun `최상위 키가 Kotlin DTO 와 같고 하나뿐이며 required 다`() {
        val keys = declaredFieldNames(PublicDataFreshnessResponse::class.java)

        keys shouldBe setOf("branches")
        keys shouldBe spec.propertyKeys(SCHEMA)
        keys shouldBe spec.requiredKeys(SCHEMA)
    }

    /**
     * 갈래 한 줄의 키는 DTO 와 같고 **둘 다 required** 다 — 공개 투영에는 비는 칸이 없다
     * (날짜를 싣지 않으므로 `NEVER_COLLECTED` 에서도 빌 자리가 없다. 인증 표면은 그 반대로
     * 날짜 둘이 required 밖이다).
     */
    @Test
    fun `갈래 한 줄의 키가 DTO 와 같고 둘 다 required 다`() {
        val item = branchItem()
        val keys = declaredFieldNames(PublicBranchFreshnessResponse::class.java)

        keys shouldBe setOf("branch", "verdict")
        item.itemPropertyKeys(BRANCH_SUBJECT) shouldBe keys
        item.itemRequiredKeys(BRANCH_SUBJECT) shouldBe keys
    }

    @Test
    fun `닫힌 어휘 둘이 구현 열거와 같다`() {
        branchItem().itemPropertyEnum("branch", BRANCH_SUBJECT) shouldBe CollectionBranch.entries.map { it.name }
        branchItem().itemPropertyEnum("verdict", BRANCH_SUBJECT) shouldBe
            CollectionFreshnessVerdict.entries.map { it.name }
    }

    /**
     * **보안 선언이 빈 배열**이고, 그 사실이 구현의 허용 목록과 같은 집합이라는 것은
     * `OpenApiSecurityContractTest` 의 전수 등식이 든다(이 자리는 이 operation 하나의 선언을 본다).
     *
     * 상태 코드는 **401 이 없고 429 가 있다**. 401 의 부재가 「인증이 없다」를 문서에서 말하는
     * 자리이고, 429 는 역프록시가 내지만 **감시자의 술어가 그것을 특별히 다루므로**(한 번은
     * 조용 · 이어지면 경보) 문서에 없으면 그 거동이 어느 계약에도 없다.
     *
     * **질의 인자가 없다** — 있으면 「누구에게나 같은 응답」이 인자에 따라 갈라질 자리가 생긴다.
     */
    @Test
    fun `보안 선언이 비고 상태 코드 넷이며 질의 인자는 없다`() {
        @Suppress("UNCHECKED_CAST")
        val security = operation()["security"] as List<Map<String, Any?>>

        security shouldBe emptyList()
        spec.responseStatusCodes(PUBLIC_PATH, "get").sorted() shouldContainExactly
            listOf("200", "406", "429", "500")
        operation()["parameters"] shouldBe null
    }

    /**
     * **공개 operation 의 200 이 가리키는 것이 공개 스키마다**(code review r1 #4).
     *
     * 앞 판은 `components.schemas` 의 **두 정의가 다르다**만 재고, operation 의 `$ref` 가 그 중
     * 어느 쪽을 가리키는지는 아무 test 도 읽지 않았다. 그래서 그 한 줄을 17C 스키마
     * (`DataFreshness` · 여섯 칸)로 바꿔 끼워도 **네 test 가 전부 초록**이었다 — 문서와 생성
     * TypeScript 가 공개 계약을 인증 표면으로 바꿔 적는데도 조용했다. D-10 이 막겠다고 적은
     * 바로 그 꼴이다(실제 wire 는 `PublicDataFreshnessEndpointTest` 가 닫는다 — 이 축은 문서다).
     *
     * **「17C 가 아니다」가 아니라 등식**이다: 부정형으로 적으면 셋째 스키마로 열린다.
     */
    @Test
    fun `공개 operation 의 200 스키마가 공개 정의를 가리킨다`() {
        responseSchemaRef("200") shouldBe "#/components/schemas/PublicDataFreshness"
    }

    /**
     * **셸이 읽는 등재본이 구현의 열거와 같다**(Codex r1 ②).
     *
     * 밖의 감시자(`tools/pulse-check.sh`)는 응답의 갈래 집합이 **등재본과 같은지** 본다 — 그
     * 등식이 없으면 한 갈래가 응답에서 사라진 판을 통과시킨다(남은 갈래가 조용하면 전체가
     * 조용하다). 셸은 OpenAPI YAML 도 `CollectionBranch` 도 읽을 수 없으므로 등재본이 필요하고,
     * 그 등재본이 **정본의 투영**임을 이 등식이 잠근다. 위의 enum 등식과 합쳐 셋이 한 값이다.
     *
     * 갈래가 늘면 같은 커밋에서 등재본도 늘어야 한다 — 늘지 않으면 이 test 가 붉는다.
     */
    @Test
    fun `공개 갈래 등재본이 CollectionBranch 의 열거와 같다`() {
        val registry =
            File(
                requireNotNull(System.getProperty("bidvector.quality.public-freshness-branches")) {
                    "bidvector.quality.public-freshness-branches 시스템 프로퍼티가 없다"
                },
            ).readLines()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }

        registry shouldContainExactly CollectionBranch.entries.map { it.name }
    }

    /**
     * **두 투영이 같은 스키마를 가리키지 않는다**(D-10 의 문서 쪽). 같은 `$ref` 를 쓰면 인증
     * 표면의 칸 증가가 공개 응답으로 흘러가고 그 변경이 어느 게이트에도 걸리지 않는다.
     */
    @Test
    fun `공개 스키마와 인증 스키마가 서로 다른 정의다`() {
        val publicKeys = spec.propertyKeys(SCHEMA)
        val authenticatedKeys = spec.propertyKeys("DataFreshness")

        publicKeys shouldBe setOf("branches")
        (authenticatedKeys - publicKeys).isEmpty() shouldBe false
    }
}
