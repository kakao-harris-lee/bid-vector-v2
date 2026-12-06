package bidvector.app.http

import bidvector.adapters.access.BcryptPassphraseHasher
import bidvector.app.productionApplication
import bidvector.workflow.access.ClearPassphrase
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.postgresql.ds.PGSimpleDataSource
import org.springframework.boot.resttestclient.TestRestTemplate
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMethod
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping

/** M9/OPS-10 — 이 조립이 쓰는 행에 찍히는 릴리스 라벨(test 고정값). */
private const val TEST_RELEASE_LABEL = "production-http-surface-release"

/** 경로 변수 자리에 넣는 고정 값 — 어느 세션도 가리키지 않는다(형식 판정만 본다). */
private const val PATH_VARIABLE_PROBE = "surface-gate-probe"

private val PROBED_METHODS =
    listOf(HttpMethod.GET, HttpMethod.POST, HttpMethod.PUT, HttpMethod.DELETE, HttpMethod.PATCH)

/**
 * Boot 가 스스로 등록하는 오류 경로 — 우리 계약의 표면이 아니다. 메서드 조건이 비어 있어
 * 「선언하지 않은 메서드」 자체가 없고, OpenAPI 에도 적지 않는다. **건너뛰는 이유를 이름으로
 * 남겨** 집합 등식의 한쪽에 세운다(조용히 빠지지 않는다).
 */
private val FRAMEWORK_PATHS = setOf("/error")

/**
 * `OPEN-API-WRONG-METHOD-500` 폐쇄 판정과 문서↔구현 표면 등식(D-6A2b-7·19·20·21).
 *
 * **모집단이 출하 조립이다.** test 전용 조립(`HttpTestApplication`, 스캔 루트가 HTTP 층
 * 하나)에서 매핑을 거두면 — 다른 패키지의 진짜 컨트롤러가 들어와도 보이지 않아 「등록된 모든
 * 매핑」이라는 말이 실제보다 좁아진다. 여기서는 `main()` 과 같은 조립 함수로 뜬 컨텍스트에서
 * 거둔다.
 *
 * **집합 등식이 항진식이 아니다(F-3).** 두드린 경로만 `probed` 에 넣고, 건너뛴 경로는 이유가
 * 붙은 [FRAMEWORK_PATHS] 에만 둔다 — `probed ∪ 건너뜀 == 전체 매핑`. 수집에서 한 갈래가
 * 빠지면(예: 경로 변수 매핑) 이 등식이 곧바로 깨진다.
 */
@Suppress("UNCHECKED_CAST")
class ProductionHttpSurfaceTest {
    companion object {
        private const val TEST_CREDENTIAL_VALUE = "surface-gate-test-fixture-credential"
        private const val PROBE_LOGIN = "surface-gate-probe-account"
        private const val PROBE_PASSPHRASE = "surface-gate-probe-passphrase"
        private const val PROBE_HASH_COST = 10

        private val fixture =
            ProductionApplicationTestSupport(
                databaseName = "bidvector_surface_gate_test",
                credentialValue = TEST_CREDENTIAL_VALUE,
                releaseLabel = TEST_RELEASE_LABEL,
                candidateCap = "1000",
            )

        private val postgres = fixture.postgres
        private lateinit var context: ConfigurableApplicationContext
        private var port: Int = 0

        @JvmStatic
        @BeforeAll
        fun boot() {
            context =
                fixture.boot(
                    builder = productionApplication(),
                    additionalProperties = mapOf("management.server.port" to "0"),
                )
            port = fixture.port
        }

        @JvmStatic
        @AfterAll
        fun shutdown() = fixture.shutdown()
    }

    private val restTemplate: TestRestTemplate = TestRestTemplate()
    private val spec: Map<String, Any?> by lazy { loadOpenApiSpec() }

    private fun url(path: String): String = "http://localhost:$port$path"

    /** 매핑 → 선언된 메서드 집합. 경로 변수는 구체 값으로 치환한다(RestTemplate 이 템플릿으로 읽지 않게). */
    private fun mappings(): Map<String, Set<String>> {
        val handlerMapping = context.getBean(RequestMappingHandlerMapping::class.java)
        val collected = mutableMapOf<String, MutableSet<String>>()
        handlerMapping.handlerMethods.keys.forEach { info ->
            val methods = info.methodsCondition.methods.map(RequestMethod::name)
            info.pathPatternsCondition?.patterns.orEmpty().forEach { pattern ->
                val path = pattern.patternString.replace(PATH_VARIABLE_PATTERN, PATH_VARIABLE_PROBE)
                collected.getOrPut(path) { mutableSetOf() } += methods
            }
        }
        return collected
    }

    /** `@RequestBody` 매개변수를 가진 POST 매핑 — 판정은 핸들러 메서드의 서명이다(경로 목록을 적지 않는다). */
    private fun bodyReadingPostPaths(): Set<String> {
        val handlerMapping = context.getBean(RequestMappingHandlerMapping::class.java)
        return handlerMapping.handlerMethods
            .filter { (info, handler) ->
                RequestMethod.POST in info.methodsCondition.methods &&
                    handler.methodParameters.any { it.hasParameterAnnotation(RequestBody::class.java) }
            }.keys
            .flatMap { info -> info.pathPatternsCondition?.patterns.orEmpty() }
            .map { it.patternString.replace(PATH_VARIABLE_PATTERN, PATH_VARIABLE_PROBE) }
            .toSet()
    }

    private fun headers(
        contentType: MediaType?,
        accept: MediaType? = null,
    ): HttpHeaders =
        HttpHeaders().apply {
            set(OperatorCredentialAuthenticator.CREDENTIAL_HEADER, TEST_CREDENTIAL_VALUE)
            contentType?.let { this.contentType = it }
            accept?.let { this.accept = listOf(it) }
        }

    /** 401 판정 — 「닿았는가」의 유일한 기준이다(그 뒤의 415·400 은 닿은 뒤의 일이다). */
    private val unauthorizedStatus = 401

    /** 세션 축의 자격 — 쿠키 + CSRF(상태를 바꾸는 메서드라 둘 다 필요하다). */
    private fun sessionHeaders(session: ProbeSession): HttpHeaders =
        HttpHeaders().apply {
            set(HttpHeaders.COOKIE, "${SessionCookieWriter.HOST_PREFIXED_NAME}=${session.cookie}")
            set(BrowserSessionAuthenticator.CSRF_HEADER, session.stamp)
        }

    /**
     * 표면 전수를 세션 축으로도 두드리기 위한 실 로그인 — 계정 한 줄을 심고 `/api/session` 을
     * 지난다(7D 의 `ProductionBrowserAccessTest` 와 같은 경로다. 그쪽은 세션 **거동**을 잰다).
     */
    private fun signIn(): ProbeSession {
        seedProbeAccount()
        return logIn()
    }

    /**
     * 심은 계정으로 **세션을 하나 더** 낸다(계정 행은 다시 심지 않는다).
     *
     * 이 자리가 필요해진 이유(M17/17E) — 표면 전수는 「쓰레기 본문으로 두드리면 부작용이 없다」를
     * 전제했다. 경로 변수를 가진 매핑은 없는 id 로 404 가 되고, 본문을 읽는 매핑은 `{}` 로 400 이
     * 되기 때문이다. **입력을 아예 받지 않는 상태 변경**(전체 세션 종료)이 생기면서 그 전제가
     * 깨졌다: 그 매핑을 세션 축으로 두드리면 **두드리는 세션 자신이 폐기된다**. 그러면 그 뒤의
     * 계정 전용 경로가 전부 401 이 되어 「닿지 않는 매핑」으로 잘못 세어진다(실측: 계정 전용
     * 스물둘이 그렇게 셌다).
     *
     * 그래서 전제를 되살리는 대신 **측정을 경로마다 독립**으로 만든다 — 두드림마다 새 세션이다.
     * 탈퇴(17E V33)가 같은 성질의 매핑을 하나 더 더하므로 이 꼴이 그때도 선다.
     */
    private fun logIn(): ProbeSession {
        val headers = HttpHeaders().apply { contentType = MediaType.APPLICATION_JSON }
        val response =
            restTemplate.exchange(
                url("/api/session"),
                HttpMethod.POST,
                HttpEntity("""{"loginName":"$PROBE_LOGIN","passphrase":"$PROBE_PASSPHRASE"}""", headers),
                Map::class.java,
            ) as ResponseEntity<Map<String, Any?>>
        response.statusCode.value() shouldBe 201
        val setCookie = requireNotNull(response.headers.getFirst(HttpHeaders.SET_COOKIE)) { "Set-Cookie 가 없다" }
        return ProbeSession(
            cookie = setCookie.substringAfter("${SessionCookieWriter.HOST_PREFIXED_NAME}=").substringBefore(";"),
            stamp = response.body?.get("csrf") as? String ?: "",
        )
    }

    /** 계정은 **소유자 연결**로 심는다 — 앱 역할에는 `account` INSERT 권한이 없다(V20). */
    private fun seedProbeAccount() {
        val hash = BcryptPassphraseHasher(PROBE_HASH_COST).hash(ClearPassphrase.wrap(PROBE_PASSPHRASE))
        val source = PGSimpleDataSource()
        source.setUrl(postgres.jdbcUrl)
        source.user = postgres.username
        source.password = postgres.password
        source.connection.use { connection ->
            connection.createStatement().use { it.execute("DELETE FROM browser_session") }
            connection.createStatement().use { it.execute("DELETE FROM account") }
            connection
                .prepareStatement(
                    "INSERT INTO account (login_name, passphrase_hash, created_at, updated_at, failed_attempts) " +
                        "VALUES (?, ?, now(), now(), 0)",
                ).use { statement ->
                    statement.setString(1, PROBE_LOGIN)
                    statement.setString(2, hash.encoded)
                    statement.executeUpdate()
                }
        }
    }

    private data class ProbeSession(
        val cookie: String,
        val stamp: String,
    )

    /** 임의 헤더로 두드린다 — 두 인증 축을 같은 코드로 재기 위한 자리. */
    private fun exchangeWith(
        path: String,
        base: HttpHeaders,
        body: String?,
        contentType: MediaType?,
    ): ResponseEntity<Map<String, Any?>> {
        val headers = HttpHeaders().apply { putAll(base) }
        contentType?.let { headers.contentType = it }
        return restTemplate.exchange(
            url(path),
            HttpMethod.POST,
            HttpEntity(body, headers),
            Map::class.java,
        ) as ResponseEntity<Map<String, Any?>>
    }

    /**
     * **M15/15A — 계정 전용 경로는 세션 축으로 두드린다.** V28 이 전략을 계정 소유로 옮기면서
     * 자격 헤더 축은 그 경로들에 401 이고, 그 사실 자체는 위 「교집합 규칙」이 따로 잰다. 응답의
     * **모양**을 재는 test 는 닿는 축의 자격으로 재야 모양을 볼 수 있다.
     */
    private fun sessionExchange(
        path: String,
        method: HttpMethod,
        body: String? = null,
        contentType: MediaType? = null,
    ): ResponseEntity<Map<String, Any?>> {
        val headers = sessionHeaders(signIn())
        contentType?.let { headers.contentType = it }
        return restTemplate.exchange(
            url(path),
            method,
            HttpEntity(body, headers),
            Map::class.java,
        ) as ResponseEntity<Map<String, Any?>>
    }

    private fun exchange(
        path: String,
        method: HttpMethod,
        body: String? = null,
        contentType: MediaType? = null,
        accept: MediaType? = null,
    ): ResponseEntity<Map<String, Any?>> =
        restTemplate.exchange(
            url(path),
            method,
            HttpEntity(body, headers(contentType, accept)),
            Map::class.java,
        ) as ResponseEntity<Map<String, Any?>>

    @Test
    fun `선언하지 않은 메서드는 500 이 아니라 405 다 — 출하 조립의 매핑 전수`() {
        val mappings = mappings()
        mappings.keys.shouldNotBeEmpty()
        // 경로 변수 매핑이 모집단에 실제로 들어 있는지 — MU4(수집에서 그 갈래를 빼는 변이)의 직접 앵커.
        mappings.keys shouldContainAll
            setOf(
                "/api/strategy",
                "/api/strategy/edit-sessions",
                "/api/strategy/edit-sessions/$PATH_VARIABLE_PROBE/confirm",
            )

        val probed = mutableSetOf<String>()
        val statuses = mutableMapOf<String, Int>()
        mappings.forEach { (path, declared) ->
            if (path in FRAMEWORK_PATHS) return@forEach
            val undeclared = PROBED_METHODS.filterNot { it.name() in declared }
            if (undeclared.isEmpty()) return@forEach
            probed += path
            undeclared.forEach { method -> statuses["$method $path"] = exchange(path, method).statusCode.value() }
        }

        // 항진식이 아니다 — 두드린 경로 ∪ 이유가 붙은 제외 == 전체 매핑.
        probed + FRAMEWORK_PATHS shouldBe mappings.keys
        statuses.filterValues { it == 500 } shouldBe emptyMap()
        statuses.filterValues { it != 405 } shouldBe emptyMap()
    }

    @Test
    fun `405 응답 본문은 ErrorBody 이고 Allow 헤더가 함께 온다`() {
        val response =
            restTemplate.exchange(
                url("/api/strategy"),
                HttpMethod.DELETE,
                HttpEntity<Void>(headers(null)),
                Map::class.java,
            ) as ResponseEntity<Map<String, Any?>>

        response.statusCode.value() shouldBe 405
        response.body?.keys shouldBe spec.propertyKeys("ErrorBody")
        response.body?.get("code") shouldBe ErrorCode.METHOD_NOT_ALLOWED
        response.headers.getFirst("Allow") shouldBe "GET"
    }

    @Test
    fun `본문을 받는 매핑은 미지원 미디어 타입·깨진 JSON·누락에 500 을 내지 않는다 — 전수`() {
        val postPaths = mappings().filterValues { "POST" in it }.keys
        postPaths.shouldNotBeEmpty()

        // **모집단을 판정으로 가른다**(M7/7B, 팀장 결정 2026-10-22 (b) 조건 1) — 경로 문자열을 손으로
        // 적지 않는다. 인증 경로가 둘이고(자격 헤더 · 세션) 계정을 내는 것은 세션뿐이라,
        // 어떤 매핑은 자격 헤더로 닿지 않는다. **어느 축이 닿는지는 실제 401 이 말해 준다.**
        // 세션은 **경로마다 새로** 낸다 — 두드림이 부작용을 내는 매핑이 있어서다([logIn] 의 사유).
        signIn()
        val reach = postPaths.associateWith { reachOf(it, logIn()) }

        // 조건 2 — 두 모집단의 **합집합이 POST 매핑 전수**다. 어느 축에도 안 걸리는 매핑이
        // 하나라도 있으면 그것은 커버리지 구멍이고(아무 인증으로도 못 부르는 endpoint),
        // 여기서 즉시 붉다. 이 단언이 조건 3 변이(어느 모집단에도 안 드는 새 POST)의 앵커다.
        val unreachable = reach.filterValues { !it.byCredential && !it.bySession }.keys
        unreachable shouldBe emptySet()

        val credentialAxis = reach.filterValues { it.byCredential }.keys
        val sessionAxis = reach.filterValues { it.bySession }.keys
        (credentialAxis + sessionAxis) shouldBe postPaths

        // 조건 2 — 교집합 규칙. 계정 전용 경로는 **세션 축에만** 있고, 나머지는 둘 다에 있다
        // (세션 주체도 인증된 주체이므로 기존 매핑에 닿는다). 선언(`AccountScopedRoutes`)과
        // 실제 판정이 같은지를 여기서 맞댄다 — 선언만 보면 「왜 401 인가」가 주장이 된다.
        credentialAxis.none(AccountScopedRoutes::covers) shouldBe true
        postPaths.filter(AccountScopedRoutes::covers).toSet() shouldBe (sessionAxis - credentialAxis)

        // 본문 거부의 **모양**은 두 축에서 같아야 한다 — 닿는 축의 자격으로 잰다. 모집단은 **본문을 받는**
        // POST 매핑이다(계약 D-7B-3 결정 ④): 본문 없는 operation(`resumeBidCase`)은 본문을 보지 않으므로
        // 415·400 을 낼 이유가 없다. 문서의 `requestBody` 유무와 매핑의 `@RequestBody` 유무가 같은
        // 집합이라는 것은 `OpenApiRequestBodyContractTest` 가 따로 잰다.
        val bodyPaths = bodyReadingPostPaths()
        bodyPaths.shouldNotBeEmpty()
        postPaths.shouldContainAll(bodyPaths)
        assertBodyRejectionShape(bodyPaths) { path ->
            if (reach.getValue(path).byCredential) headers(null) else sessionHeaders(logIn())
        }
    }

    /** 세 가지 잘못된 본문에 대해 (상태, code) 집합이 매핑마다 같은지 — 축과 무관한 성질이다. */
    private fun assertBodyRejectionShape(
        postPaths: Set<String>,
        headersFor: (String) -> HttpHeaders,
    ) {
        val outcomes = mutableMapOf<String, Pair<Int, Any?>>()
        postPaths.forEach { path ->
            val base = headersFor(path)
            val plainText = exchangeWith(path, base, "not json", MediaType.TEXT_PLAIN)
            val brokenJson = exchangeWith(path, base, "{", MediaType.APPLICATION_JSON)
            val emptyObject = exchangeWith(path, base, "{}", MediaType.APPLICATION_JSON)
            outcomes["415 $path"] = plainText.statusCode.value() to plainText.body?.get("code")
            outcomes["400 $path"] = brokenJson.statusCode.value() to brokenJson.body?.get("code")
            outcomes["누락 $path"] = emptyObject.statusCode.value() to emptyObject.body?.get("code")
        }

        outcomes.filterKeys { it.startsWith("415 ") }.values.toSet() shouldBe
            setOf(415 to ErrorCode.UNSUPPORTED_MEDIA_TYPE)
        outcomes.filterKeys { it.startsWith("400 ") }.values.toSet() shouldBe
            setOf(400 to ErrorCode.INVALID_REQUEST)
        outcomes.filterKeys { it.startsWith("누락 ") }.values.toSet() shouldBe
            setOf(400 to ErrorCode.INVALID_REQUEST)
    }

    /** 한 매핑이 어느 인증 축으로 닿는가 — **401 이 아니면 닿은 것**이다(형식 오류는 닿은 뒤의 일). */
    private fun reachOf(
        path: String,
        session: ProbeSession,
    ): AxisReach =
        AxisReach(
            byCredential =
                exchangeWith(path, headers(null), "{}", MediaType.APPLICATION_JSON)
                    .statusCode
                    .value() != unauthorizedStatus,
            bySession =
                exchangeWith(path, sessionHeaders(session), "{}", MediaType.APPLICATION_JSON)
                    .statusCode
                    .value() != unauthorizedStatus,
        )

    private data class AxisReach(
        val byCredential: Boolean,
        val bySession: Boolean,
    )

    /**
     * D-6A2b-21 — `Accept` 협상 실패 축. 이 앱은 JSON 하나만 낸다: 받아들일 수 없는 타입을
     * 요구하면 406 이고, 500 으로 새지 않는다.
     */
    @Test
    fun `받아들일 수 없는 Accept 는 406 이고 500 이 아니다 — 전수`() {
        val statuses =
            mappings()
                .filterKeys { it !in FRAMEWORK_PATHS }
                .filterValues { "GET" in it }
                .keys
                .associateWith { path ->
                    exchange(path, HttpMethod.GET, accept = MediaType.APPLICATION_PDF).statusCode.value()
                }

        statuses.keys.shouldNotBeEmpty()
        statuses.values.toSet() shouldBe setOf(406)
        // **본문 없음이 계약이다**(D-6A2b-29). 클라이언트가 JSON 을 받지 않겠다고 했으므로
        // `ErrorBody` 를 쓰는 것이 오히려 협상 위반이다 — 「우리 형태의 본문」이 아니라
        // **「어떤 본문도 없다」**를 잠근다.
        val raw =
            restTemplate.exchange(
                url("/api/strategy"),
                HttpMethod.GET,
                HttpEntity<Void>(headers(null, MediaType.APPLICATION_PDF)),
                String::class.java,
            )
        raw.statusCode.value() shouldBe 406
        (raw.body ?: "") shouldBe ""
    }

    /**
     * C-5b — **문서의 (경로, 메서드) 집합 == 출하 조립의 등록 매핑 집합**. 새 컨트롤러가 문서
     * 없이 들어오거나 문서가 없는 경로를 약속하면 이 등식이 깨진다. 수집기는 위 형식 게이트와
     * 같은 것을 쓴다 — 모집단이 하나다.
     */
    @Test
    fun `문서의 경로·메서드 집합이 등록된 매핑 집합과 같다`() {
        val documented =
            (spec["paths"] as Map<String, Any?>)
                .filterKeys { it != UNMATCHED_PATH_TEMPLATE }
                .flatMap { (path, item) ->
                    val concrete = path.replace(PATH_VARIABLE_PATTERN, PATH_VARIABLE_PROBE)
                    (item as Map<String, Any?>).keys.map { method -> "${method.uppercase()} $concrete" }
                }.toSet()

        val registered =
            mappings()
                .filterKeys { it !in FRAMEWORK_PATHS }
                .flatMap { (path, methods) -> methods.map { "$it $path" } }
                .toSet()

        documented shouldBe registered
    }

    @Test
    fun `201 응답의 최상위 키 집합이 계약과 완전히 일치한다`() {
        val response =
            sessionExchange(
                "/api/strategy/edit-sessions",
                HttpMethod.POST,
                """{"field":"CANDIDATE_LIMIT"}""",
                MediaType.APPLICATION_JSON,
            )

        response.statusCode.value() shouldBe 201
        (response.body?.keys ?: emptySet()) shouldBe spec.propertyKeys("EditSessionResponse")
        response.body?.values?.none(::containsNestedObject) shouldBe true
    }

    @Test
    fun `404 응답의 최상위 키 집합이 ErrorBody 계약과 일치한다`() {
        val response = sessionExchange("/api/strategy/edit-sessions/no-such-session", HttpMethod.GET)

        response.statusCode.value() shouldBe 404
        (response.body?.keys ?: emptySet()) shouldBe spec.propertyKeys("ErrorBody")
        response.body?.get("code") shouldBe ErrorCode.SESSION_NOT_FOUND
    }
}

/** 미매핑 경로는 문서화 목적의 템플릿이라 등록 매핑에 대응이 없다(D-6A1-21). */
private const val UNMATCHED_PATH_TEMPLATE = "/{unmatched}"
