package bidvector.app.http

import bidvector.adapters.strategy.InvalidStoredStrategyException
import bidvector.strategy.StrategyViolation
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.ResponseEntity
import org.yaml.snakeyaml.constructor.DuplicateKeyException

/**
 * 우회 (6) 폐쇄 — D-6A1-8(수작성 단일 출처) · D-6A1-20(대조 깊이). 경로 이름만 보지 않고
 * **상태 코드 + 응답 JSON top-level 키 집합**을 `Set.equals`로 완전 일치 대조한다(부분
 * 포함이 아니다 — 여분 필드가 생겨도 실패). 추가로 **스키마 자신이 평탄함을 단언**한다
 * (D-6A1-20 ⓑ — 지금 컨트롤러 DTO가 평탄하다는 사실을 이 test가 잠근다).
 *
 * **D-6A1-38 시정 — 「이런 형태는 중첩이다」 차단 목록을 「이런 평탄한 형태만 허용한다」
 * 허용 목록으로 뒤집는다.** D-6A1-30 은 차단 목록에 배열 축 하나(`items.type == "object"`)만
 * 더했다. verifier 실측: 정적 다섯 형태 중 배열의 `$ref`·속성의 직접 `$ref`·배열의 배열·
 * `additionalProperties` **넷**이 여전히 GREEN 이었고, 런타임은 `values.none { it is Map }`이
 * 재귀가 아니라 **깊이 2 이상**(`List<List<Map>>`)이 GREEN 이었다 — 이 slice 안에서
 * F-3 → D-6A1-29 와 같은 축의 **세 번째 재발**(차단 목록에는 종점이 없다).
 *
 * [isFlatPropertyDefinition]은 이제 **스칼라 타입** 또는 **아이템이 스칼라인 배열**만
 * 허용하고 그 밖(`$ref`·`oneOf`·`allOf`·`anyOf`·`additionalProperties`·`type` 없음·
 * `type: object`·배열의 배열)은 전부 실패로 판정한다 — `type` 키 자체가 없으면 곧바로
 * 실패하므로 합성 어휘를 열거할 필요가 없다. [containsNestedObject]는 재귀로 바꿔 임의
 * 깊이의 `Map`을 잡는다.
 *
 * **D-6A1-44 시정 — 순회 루트를 `components.schemas` 고정에서 문서 전체로 넓힌다.**
 * D-6A1-38 은 [isFlatPropertyDefinition] 술어 자체는 제대로 뒤집었지만, 그 술어를
 * **어디에 적용하는가**가 `components.schemas`만 훑는 것으로 고정돼 있었다. verifier
 * 실측(MUT-D6): `paths`의 **인라인 응답 스키마**에 중첩 object·object 배열을 심어도
 * `components.schemas` 밖이라는 이유만으로 전건 `check`가 초록이었다 — 게이트가 방금
 * 닫았다고 선언한 바로 그 형태였다. **처방은 위치를 하나씩 늘리는 것(`paths...schema`를
 * 손으로 추가하는 것)이 아니다** — 그것은 이 slice가 이미 세 번 겪은 「위치 술어에는
 * 종점이 없다」병의 재발이다. 대신 [collectPropertyDefiningSchemas]가 **문서 트리
 * 전체를 재귀로 훑어 `properties` 키를 가진 모든 Map**을 스키마 정의로 수집한다 —
 * OpenAPI/JSON Schema에서 "이 자리는 속성 정의를 가진 객체 스키마다"를 가르는 유일한
 * 구조적 표지는 `properties` 키의 존재뿐이고, 그 키가 `components.schemas` 아래 있든
 * `paths...content...schema` 아래 있든 배열 `items` 아래 있든 무관하다. 문서는
 * 유한하므로 전체 재귀에는 다음 칸이 없다(`paths 의 인라인 응답 스키마에 심은 위반도
 * 순회가 잡는다` test가 위치 자체의 폐쇄를 합성 spec으로 고정한다).
 *
 * 새 라이브러리(swagger-parser 등)를 들이지 않는다 — 계약이 얕아 SnakeYAML(이미 app의
 * test 의존)로 raw Map 순회만으로 충분하다(preflight 조사·재사용 우선).
 *
 * **D-6A3-20 — 평가 dry-run endpoint(`/api/evaluation-dry-runs`) 전용 대조는
 * `OpenApiDryRunContractTest`로 분리했다**(sizeGate, v2-지침서 §5 파일당 500줄 —
 * `PredictionContractTest`→`PredictionAdditiveContractTest` 선례와 같은 관심사 경계).
 * YAML 로딩·스키마 조회 헬퍼는 `OpenApiSpecSupport.kt`를 공유한다.
 */
@Suppress("UNCHECKED_CAST")
@SpringBootTest(
    classes = [HttpTestApplication::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        PROP_THROW_EXCEPTION_IF_NO_HANDLER_FOUND,
        PROP_NO_STATIC_RESOURCE_MAPPINGS,
        PROP_NO_MANAGEMENT_SERVER,
    ],
)
class OpenApiContractTest : HttpIntegrationTestBase() {
    @Autowired
    private lateinit var strategyRepository: TestStrategyRepository

    @BeforeEach
    fun resetFixture() {
        strategyRepository.strategy = freshStrategy()
        strategyRepository.loadFailure = null
    }

    private val spec: Map<String, Any?> by lazy { loadOpenApiSpec() }

    /**
     * 문서 전체(D-6A1-44)에서 속성을 정의하는 스키마를 전부 찾아 [isFlatPropertyDefinition]이
     * **허용하지 않는** 속성(스키마 자신 말고)을 모은다.
     */
    private fun collectNonFlatProperties(): List<String> =
        collectPropertyDefiningSchemas(spec, "spec").flatMap { (location, schemaBody) ->
            val properties = schemaBody["properties"] as Map<String, Any?>
            properties
                .filterNot { (_, definition) -> isFlatPropertyDefinition(definition as Map<String, Any?>) }
                .map { (propertyName, _) -> "$location.properties.$propertyName" }
        }

    /**
     * **M15/15A — 이 경로는 계정 전용이다.** V28 뒤 자격 헤더 경로(계정을 내지 않는다)는 401 이라
     * 세션으로 두드린다. 이 test 가 재는 축(문서 ↔ 응답 등식)은 그대로다.
     */
    private val session by lazy { SessionTestClient(restTemplate, ::url).signIn() }

    private fun authorizedHeaders(): HttpHeaders = session.headers()

    @Test
    fun `D-6A1-20 ⓑ — 계약의 모든 속성 정의가 평탄한 형태(허용 목록)만 쓴다`() {
        collectNonFlatProperties() shouldBe emptyList()
    }

    /**
     * **406 은 본문이 없다 — 문서 전체**(D-6A2b-29 · Codex r1 ⑧).
     *
     * 실제 응답은 `ResponseEntity<Void>` 라 본문이 없고 그 사실은 `ProductionHttpSurfaceTest` 가
     * 전수로 잰다. 그런데 문서는 세 자리에서 `ErrorBody` 를 **약속**하고 있었고, 생성된
     * TypeScript 도 그 거짓을 물려받았다 — 클라이언트는 받지 못하는 본문을 기대하게 된다.
     *
     * 열거가 아니라 **집합 등식**이다(본문을 선언한 406 이 하나도 없다) — 새 operation 이 같은
     * 거짓을 더하면 붉는다. 모집단의 비어 있지 않음을 **함께** 요구한다: 문서에서 406 이 전부
     * 사라지면 위 등식은 공허하게 참이 된다.
     */
    @Test
    fun `D-6A2b-29 — 문서의 어떤 406 도 본문을 선언하지 않는다`() {
        val declared = operationsDeclaring("406")

        declared.shouldNotBeEmpty()
        declared.filter { (_, response) -> response["content"] != null }.map { it.first } shouldBe emptyList()
    }

    /** `<메서드> <경로>` 와 그 응답 정의 — 상태 코드 하나를 선언한 operation 전부. */
    private fun operationsDeclaring(status: String): List<Pair<String, Map<String, Any?>>> =
        (spec["paths"] as Map<String, Any?>).flatMap { (path, methods) ->
            (methods as Map<String, Any?>).entries.mapNotNull { (method, operation) ->
                val responses = (operation as? Map<String, Any?>)?.get("responses") as? Map<String, Any?>
                (responses?.get(status) as? Map<String, Any?>)?.let { "$method $path" to it }
            }
        }

    /**
     * 양성 대조 — [isFlatPropertyDefinition]을 실제 YAML 파싱을 거치지 않고 직접 재서,
     * verifier가 고안한 다섯 우회 형태(MUT-D2~D5) 전부와 양성 대조(스칼라·스칼라 배열·
     * `type: object` 직접)를 고정한다. 실 스펙 파일을 건드리지 않고 술어 자체를 잠근다.
     */
    @Test
    fun `평탄 속성 허용 목록 술어는 다섯 우회 형태를 전부 거부하고 평탄 형태만 통과시킨다`() {
        isFlatPropertyDefinition(mapOf("type" to "string")) shouldBe true
        isFlatPropertyDefinition(mapOf("type" to "integer", "format" to "int64")) shouldBe true
        isFlatPropertyDefinition(mapOf("type" to "array", "items" to mapOf("type" to "string"))) shouldBe true

        // MUT-D-P0(양성) — 직접 object.
        isFlatPropertyDefinition(mapOf("type" to "object")) shouldBe false
        // MUT-D3 — 속성이 직접 `$ref`(object 스키마를 가리킨다).
        isFlatPropertyDefinition(mapOf("\$ref" to "#/components/schemas/Nested")) shouldBe false
        // MUT-D2 — `type: array` + `items: {$ref → object}`.
        isFlatPropertyDefinition(
            mapOf("type" to "array", "items" to mapOf("\$ref" to "#/components/schemas/Nested")),
        ) shouldBe false
        // D-6A1-30 이 이미 닫은 형태 — `type: array` + `items: {type: object}`.
        isFlatPropertyDefinition(
            mapOf("type" to "array", "items" to mapOf("type" to "object")),
        ) shouldBe false
        // MUT-D4 — 배열의 배열의 object.
        isFlatPropertyDefinition(
            mapOf(
                "type" to "array",
                "items" to mapOf("type" to "array", "items" to mapOf("type" to "object")),
            ),
        ) shouldBe false
        // MUT-D5 — `additionalProperties`(자유형 map, `type` 키 없이).
        isFlatPropertyDefinition(mapOf("additionalProperties" to mapOf("type" to "string"))) shouldBe false
        // additionalProperties가 `type: object`와 함께 오는 경우도 잡는다.
        isFlatPropertyDefinition(
            mapOf("type" to "object", "additionalProperties" to mapOf("type" to "string")),
        ) shouldBe false
    }

    /** 양성 대조 — [containsNestedObject]가 재귀로 임의 깊이의 object를 잡는지(MUT-R2). */
    @Test
    fun `평탄 응답 값 술어는 임의 깊이의 object 를 재귀로 잡는다`() {
        containsNestedObject("문자열") shouldBe false
        containsNestedObject(listOf("문자열", "다른 문자열")) shouldBe false
        containsNestedObject(mapOf("k" to "v")) shouldBe true
        containsNestedObject(listOf(mapOf("k" to "v"))) shouldBe true
        // MUT-R2 — 깊이 2: List<List<Map>>.
        containsNestedObject(listOf(listOf(mapOf("k" to "v")))) shouldBe true
        // 깊이 3도 잡는다 — 종점을 열거하지 않는 재귀임을 확인.
        containsNestedObject(listOf(listOf(listOf(mapOf("k" to "v"))))) shouldBe true
    }

    /**
     * D-6A1-44 닫힘 판정 — `paths`의 **인라인 응답 스키마**(`components.schemas` 밖)에
     * ① 깊이 2 object 속성 ② 깊이 2 object 배열 속성 ③ `$ref` 속성을 심어도
     * [collectNonFlatProperties]가 셋 다 잡는지를 **합성 spec**으로 잠근다. 실 `openapi.yaml`은
     * 오늘 위반이 없어(파일을 고쳐도 통과하므로) 위치 폐쇄 자체는 합성 spec 없이는 고정할 수
     * 없다(verifier MUT-D6 재현).
     *
     * **D-7C4C-6 이 심는 깊이를 한 칸 내렸다.** 앞 판은 깊이 1 로 심었는데 그 모양이 이제
     * 정당해져(`awaiting` 짝) 심은 것이 위반이 아니게 됐다 — 그러면 이 test 는 초록이지만
     * **아무 위치도 재지 않는다**. 재는 대상은 모양이 아니라 **순회가 거기까지 가는가**이므로,
     * 모양만 여전히 위반인 것으로 바꾼다.
     */
    @Test
    fun `paths 의 인라인 응답 스키마에 심은 위반도 순회가 잡는다`() {
        // 아래에서 위로 조립한다 — 한 표현식으로 쓰면 들여쓰기가 깊어져 줄 길이 한도를 넘는다.
        val innerScalar = mapOf("type" to "string")
        // **깊이 2 로 심는다**(D-7C4C-6): 깊이 1 은 이제 정당한 모양이라 그것으로는 위치 폐쇄를
        // 잴 수 없다 — 심은 것이 위반이 아니면 이 test 는 순회가 거기까지 가는지를 묻지 못한다.
        val depthOne = mapOf("type" to "object", "properties" to mapOf("deep" to innerScalar))
        val nestedObjectProperty = mapOf("type" to "object", "properties" to mapOf("inner" to depthOne))
        val objectItems = mapOf("type" to "object", "properties" to mapOf("inner" to depthOne))
        val arrayOfObjectProperty = mapOf("type" to "array", "items" to objectItems)
        val refProperty = mapOf("\$ref" to "#/components/schemas/Nested")
        val inlineResponseSchema =
            mapOf(
                "type" to "object",
                "properties" to
                    mapOf(
                        "nestedObject" to nestedObjectProperty,
                        "arrayOfObject" to arrayOfObjectProperty,
                        "refProperty" to refProperty,
                    ),
            )
        val content = mapOf("application/json" to mapOf("schema" to inlineResponseSchema))
        val responses = mapOf("200" to mapOf("content" to content))
        val getOperation = mapOf("responses" to responses)
        val syntheticSpec: Map<String, Any?> =
            mapOf(
                "paths" to mapOf("/probe" to mapOf("get" to getOperation)),
                "components" to mapOf("schemas" to emptyMap<String, Any?>()),
            )

        val violations =
            collectPropertyDefiningSchemas(syntheticSpec, "spec").flatMap { (location, schemaBody) ->
                val properties = schemaBody["properties"] as Map<String, Any?>
                properties
                    .filterNot { (_, definition) -> isFlatPropertyDefinition(definition as Map<String, Any?>) }
                    .map { (propertyName, _) -> "$location.properties.$propertyName" }
            }

        violations.any { it.contains("nestedObject") } shouldBe true
        violations.any { it.contains("arrayOfObject") } shouldBe true
        violations.any { it.contains("refProperty") } shouldBe true
    }

    @Test
    fun `200 응답의 최상위 키 집합이 계약과 완전히 일치한다`() {
        val response =
            restTemplate.exchange(
                url("/api/strategy"),
                HttpMethod.GET,
                HttpEntity<Void>(authorizedHeaders()),
                Map::class.java,
            ) as ResponseEntity<Map<String, Any?>>

        response.statusCode.value() shouldBe 200
        (response.body?.keys ?: emptySet()) shouldBe spec.propertyKeys("StrategyReadResponse")
        // D-6A1-20 ⓑ — 문서(위 test)뿐 아니라 **실제 응답값**도 평탄한지 잰다(배열 축 포함).
        response.body?.values?.none(::containsNestedObject) shouldBe true
    }

    @Test
    fun `401 응답의 최상위 키 집합이 계약과 완전히 일치한다`() {
        val response =
            restTemplate.getForEntity(url("/api/strategy"), Map::class.java) as ResponseEntity<Map<String, Any?>>

        response.statusCode.value() shouldBe 401
        (response.body?.keys ?: emptySet()) shouldBe spec.propertyKeys("ErrorBody")
    }

    @Test
    fun `미매핑 경로의 404 응답도 ErrorBody 계약과 일치한다`() {
        val response =
            restTemplate.exchange(
                url("/does-not-exist"),
                HttpMethod.GET,
                HttpEntity<Void>(authorizedHeaders()),
                Map::class.java,
            ) as ResponseEntity<Map<String, Any?>>

        response.statusCode.value() shouldBe 404
        (response.body?.keys ?: emptySet()) shouldBe spec.propertyKeys("ErrorBody")
    }

    /**
     * D-6A1-32 — 계약(`responses.500`)에 적힌 상태를 실제로 대조한다. 500을
     * `RequestAuditFilterTest`가 code/message만 개별 확인하면 계약 대조 경로에는 없다
     * (D-6A1-8 단일 출처의 구멍). `InvalidStoredStrategyException` 전용 분기를 때려
     * `ErrorMapping`의 매핑표 두 번째 분기(기본 분기가 아니다)를 실제로 지난다.
     */
    @Test
    fun `500 응답(저장된 전략 무효)도 ErrorBody 계약과 일치한다`() {
        strategyRepository.loadFailure = {
            InvalidStoredStrategyException(listOf(StrategyViolation.CandidateLimitNotPositive))
        }

        val response =
            restTemplate.exchange(
                url("/api/strategy"),
                HttpMethod.GET,
                HttpEntity<Void>(authorizedHeaders()),
                Map::class.java,
            ) as ResponseEntity<Map<String, Any?>>

        response.statusCode.value() shouldBe 500
        (response.body?.keys ?: emptySet()) shouldBe spec.propertyKeys("ErrorBody")
        response.body?.get("code") shouldBe ErrorCode.INVALID_STORED_STRATEGY
    }

    @Test
    fun `nullable 필드는 값이 없을 때도 키 자체는 남아 null로 응답한다`() {
        // freshStrategy()는 예산 한계를 설정하지 않는다(StrategyDraft 기본값) — nullable
        // 필드가 실제로 null을 낸다.
        val response =
            restTemplate.exchange(
                url("/api/strategy"),
                HttpMethod.GET,
                HttpEntity<Void>(authorizedHeaders()),
                Map::class.java,
            ) as ResponseEntity<Map<String, Any?>>

        response.body?.containsKey("minBudgetWon") shouldBe true
        response.body?.get("minBudgetWon") shouldBe null
    }

    /**
     * code-review r3 Q3 — **로더가 중복 키를 거부한다**(계약 D-7D-6). 양성 대조다: 실제 계약
     * 문서가 아니라 **합성 문서**로 재서, 「거부한다」가 문서의 현재 상태와 무관하게 성립함을
     * 보인다. 이 가드가 없으면 뒤 값이 조용히 이기고, 선언을 **더하는** 변이가 초록이 된다
     * (수정 r2 의 M27 이 그랬다).
     */
    @Test
    fun `로더는 중복 키를 거부한다 — 뒤 값이 조용히 이기지 않는다`() {
        val duplicated =
            """
            paths:
              /a:
                get:
                  security: []
                  security:
                    - operatorCredential: []
            """.trimIndent()
        val single =
            """
            paths:
              /a:
                get:
                  security:
                    - operatorCredential: []
            """.trimIndent()

        shouldThrow<DuplicateKeyException> { parseOpenApiSpec(duplicated) }
        // 중복만 뺀 같은 모양은 그대로 읽힌다 — 거부가 구문이나 들여쓰기 탓이 아니다.
        parseOpenApiSpec(single) shouldNotBe null
    }

    /**
     * 실제 계약 문서에 중복 키가 **없다**(위 가드가 그것을 지킨다). 이 단언이 붉으면 문서를
     * 고치라는 뜻이고, 위 양성 대조와 함께 보면 「가드가 산다」와 「문서가 통과한다」가 갈린다.
     */
    @Test
    fun `계약 문서 자체가 중복 키 없이 읽힌다`() {
        spec.keys.isNotEmpty() shouldBe true
    }
}

/**
 * D-6A1-44 — 문서 트리 전체를 재귀로 훑어 **속성을 정의하는 스키마**(`properties` 키를
 * 가진 Map)를 위치 무관하게 전부 찾는다. `components.schemas` 아래든 `paths...schema`
 * 아래든 배열 `items` 아래든, OpenAPI/JSON Schema에서 그 구조적 표지는 `properties`
 * 키의 존재뿐이다 — 위치를 손으로 나열하지 않고(위치 술어는 종점이 없다) **재귀 하나로**
 * 문서가 유한하다는 사실을 그대로 이용한다. `location`은 디버깅용 경로 문자열이다.
 */
@Suppress("UNCHECKED_CAST")
private fun collectPropertyDefiningSchemas(
    node: Any?,
    location: String,
): List<Pair<String, Map<String, Any?>>> {
    val found = mutableListOf<Pair<String, Map<String, Any?>>>()
    when (node) {
        is Map<*, *> -> {
            val map = node as Map<String, Any?>
            if (map["properties"] is Map<*, *>) {
                found += location to map
            }
            map.forEach { (key, value) -> found += collectPropertyDefiningSchemas(value, "$location.$key") }
        }

        is List<*> -> {
            node.forEachIndexed { index, item ->
                found += collectPropertyDefiningSchemas(item, "$location[$index]")
            }
        }

        else -> {}
    }
    return found
}

/** D-6A1-38 이 허용하는 스칼라 타입 — 그 밖은 전부 [isFlatPropertyDefinition]이 거부한다. */
private val SCALAR_PROPERTY_TYPES = setOf("string", "integer", "number", "boolean")

/** OpenAPI/JSON Schema 합성·참조 어휘 — 하나라도 있으면 그 정의는 평탄하지 않다. */
private val NON_FLAT_KEYS = setOf("\$ref", "oneOf", "allOf", "anyOf", "additionalProperties")

/**
 * D-7C4C-6 — **깊이 1 object 가 가질 수 있는 키 전부**(허용 목록). `nullable`(두 모양을 받는
 * 속성)과 아직 모르는 어휘(`patternProperties` 등)는 여기 없으므로 기본 거부 쪽에 떨어진다.
 */
private val DEPTH_ONE_OBJECT_KEYS = setOf("type", "properties", "required", "description")

/**
 * r1 CR M-1 · v L-1 — 깊이 1 object 를 **나르는 배열 래퍼**가 가질 수 있는 키 전부(허용 목록).
 * object 쪽만 닫으면 같은 object 를 `nullable: true` 배열로 감싸 「null 이거나 짝 배열」인 두 모양
 * 속성이 통과한다(옛 술어는 거부했으므로 이 확장이 새로 연 자리였다).
 *
 * **스칼라 배열 래퍼에는 걸지 않는다** — 그 관용은 D-6A1-38 부터 있었고 계약이 스칼라 층을 범위 밖에
 * 두었다(D-7C4C-6). 그래서 `nullable` 스칼라 배열은 통과하고 `nullable` object 배열은 거부된다.
 */
private val DEPTH_ONE_ARRAY_KEYS = setOf("type", "items", "description")

/**
 * D-6A1-38(스칼라 축) + **D-7C4C-6(깊이 1 object 축)** — 허용 목록으로 뒤집은 평탄 속성 판정.
 *
 * 깊이 1 을 연 이유는 `awaiting` 짝(`[{item, prerequisite}]`)이다 — 스칼라 배열 둘로 내면 짝이
 * **자리로만** 묶여 한쪽이 길어지는 응답이 표현 가능해진다(D-7C4C-1 이 그 선택지를 기각했다).
 *
 * **깊이가 열거가 아니라 호출 그래프로 닫힌다**: object 층([isDepthOneObject])이 스칼라 층
 * ([isScalarOrScalarArray])만 부르고 자기를 다시 부르지 않아 깊이 2 는 **표현할 함수가 없다**
 * (깊이를 세는 인자였다면 1 을 2 로 고치는 한 글자로 열린다). 안쪽 object 는
 * [collectPropertyDefiningSchemas]가 스키마로 따로 수집하므로 같은 위반이 두 자리에서 잡힌다.
 *
 * **이 보장은 타입이 정직한 스키마에서 성립한다**(r1 v L-2 — 문장의 과대를 좁힌다). 스칼라 층은
 * 모르는 키를 무시하므로, 깊이 1 object 의 속성이 `{type: string, properties: …}` 처럼 **스칼라라고
 * 선언하면서 object 를 품으면** 그 안쪽은 이 술어의 판정 밖이다. 계약이 스칼라 쪽 술어를 범위 밖에
 * 두었고(D-7C4C-6) 그 관용은 D-6A1-38 부터 있던 것이다 — 이 slice 가 연 자리가 아니며 알려진 제한에
 * 있다. 닫으려면 스칼라 층에도 키 허용 목록을 걸어야 하고 그때 기존 계약의 서술 키들이 함께 붉는다.
 */
internal fun isFlatPropertyDefinition(definition: Map<String, Any?>): Boolean =
    isScalarOrScalarArray(definition) || isDepthOneObjectDefinition(definition)

/**
 * D-6A1-38 — 스칼라이거나 아이템이 스칼라인 배열. `$ref`·`oneOf`·`allOf`·`anyOf`·
 * `additionalProperties`가 있거나 `type` 자체가 없거나 `type: object`이거나 배열의 아이템이
 * 다시 배열·object·참조이면 `false` — 새로 생기는 합성 어휘를 열거할 필요가 없다(차단 목록에는
 * 종점이 없지만 허용 목록은 종점이 있다).
 */
private fun isScalarOrScalarArray(definition: Map<String, Any?>): Boolean {
    if (NON_FLAT_KEYS.any(definition::containsKey)) return false
    return when (definition["type"]) {
        in SCALAR_PROPERTY_TYPES -> true
        "array" -> isScalarArrayItems(definition["items"])
        else -> false
    }
}

@Suppress("UNCHECKED_CAST")
private fun isScalarArrayItems(items: Any?): Boolean {
    val itemsDefinition = items as? Map<String, Any?>
    return itemsDefinition != null &&
        NON_FLAT_KEYS.none(itemsDefinition::containsKey) &&
        itemsDefinition["type"] in SCALAR_PROPERTY_TYPES
}

/** D-7C4C-6 — 깊이 1 object 자신이거나 그 object 를 아이템으로 갖는 배열. */
private fun isDepthOneObjectDefinition(definition: Map<String, Any?>): Boolean =
    when (definition["type"]) {
        "object" -> isDepthOneObject(definition)
        "array" -> DEPTH_ONE_ARRAY_KEYS.containsAll(definition.keys) && isDepthOneObject(definition["items"])
        else -> false
    }

/**
 * 속성이 **전부 스칼라 또는 스칼라 배열**인 object — 키 집합도 [DEPTH_ONE_OBJECT_KEYS] 안이어야
 * 한다. 빈 `properties` 는 거부다: 키 없는 object 는 클라이언트에 아무 계약도 주지 않는다.
 */
@Suppress("UNCHECKED_CAST")
private fun isDepthOneObject(candidate: Any?): Boolean {
    val schema = candidate as? Map<String, Any?> ?: return false
    val properties = schema["properties"] as? Map<String, Any?>
    return schema["type"] == "object" &&
        DEPTH_ONE_OBJECT_KEYS.containsAll(schema.keys) &&
        properties != null &&
        properties.isNotEmpty() &&
        properties.values.all { it is Map<*, *> && isScalarOrScalarArray(it as Map<String, Any?>) }
}
