package bidvector.app.http

import bidvector.workflow.access.BrowserSessionKey
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import jakarta.servlet.http.HttpServletRequest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping

private const val SESSION_PATH = "/api/session"

/** 경로는 **선언에서 받는다** — 문자열을 여기 다시 적으면 controller 와 갈린다(M17/17E). */
private val REVOKE_ALL_PATH =
    "${AccountScopedRoutes.ACCOUNT}${AccountScopedRoutes.ACCOUNT_SESSIONS_REVOKE_ALL}"

/**
 * 7D 우회 ①②③⑤⑦⑨ 의 **HTTP 층** 측정 — 쿠키·CSRF 헤더·허용 목록·응답 노출. 세션 판정 자체는
 * 실 use case 가 하고(이중체는 저장 경계뿐) 만료·잠금의 시간 축은
 * `BrowserAccessWorkflowTest` 가 잰다.
 */
@SpringBootTest(
    classes = [HttpTestApplication::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        PROP_THROW_EXCEPTION_IF_NO_HANDLER_FOUND,
        PROP_NO_STATIC_RESOURCE_MAPPINGS,
        PROP_NO_MANAGEMENT_SERVER,
    ],
)
class BrowserSessionAuthenticationTest : HttpIntegrationTestBase() {
    @Autowired
    private lateinit var access: InMemoryBrowserAccessTransaction

    @Autowired
    private lateinit var handlerMapping: RequestMappingHandlerMapping

    @BeforeEach
    fun resetState() {
        access.reset()
    }

    @Test
    fun `로그인은 쿠키를 HttpOnly·Secure·SameSite Strict·Path 로 내고 CSRF 값을 본문으로 준다`() {
        val response = signIn()

        response.statusCode.value() shouldBe 201
        val setCookie = response.headers.getFirst(HttpHeaders.SET_COOKIE) ?: ""
        setCookie shouldContain "${SessionCookieWriter.HOST_PREFIXED_NAME}="
        setCookie shouldContain "HttpOnly"
        setCookie shouldContain "Secure"
        setCookie shouldContain "SameSite=Strict"
        setCookie shouldContain "Path=/"
        setCookie shouldContain "Max-Age=${TEST_ACCESS_POLICY.absoluteWindow.seconds}"
        // `__Host-` 접두의 전제 — `Domain` 이 **없어야** 브라우저가 그 이름을 받는다.
        setCookie shouldNotContain "Domain="
        (response.body?.get("csrf") as? String)?.isNotBlank() shouldBe true
        response.body?.keys shouldBe setOf("csrf", "expiresAt")
    }

    /**
     * code-review r2 M-3 — **쿠키 그림자**. 형제 서브도메인을 쥔 공격자가 같은 이름의 쿠키를
     * 심으면 브라우저는 둘을 함께 보내고, 앞 판은 이름 → 쿠키 맵으로 접어 **마지막 값이**
     * 이겼다(순서는 브라우저가 정한다). 둘 이상이면 거부한다 — 최악이 「로그인으로 돌아감」이다.
     */
    @Test
    fun `같은 이름의 쿠키가 둘이면 거부한다 — 그림자 쿠키는 조용한 탈취가 아니라 401 이다`() {
        val session = sessionFrom(signIn().headers.getFirst(HttpHeaders.SET_COOKIE))
        val name = SessionCookieWriter.HOST_PREFIXED_NAME
        // 유효 쿠키를 **뒤에** 두는 순서가 결정적이다 — 「마지막 값이 이긴다」면 이 요청은
        // 200 이고(앞 판이 그랬다), fail-closed 면 401 이다. 두 순서를 다 잰다.
        val forgedFirst =
            HttpHeaders().apply {
                set(HttpHeaders.COOKIE, "$name=forged-shadow-cookie-value; $name=${session.cookie}")
            }
        val validFirst =
            HttpHeaders().apply {
                set(HttpHeaders.COOKIE, "$name=${session.cookie}; $name=forged-shadow-cookie-value")
            }

        exchange("/api/strategy", HttpMethod.GET, headers = forgedFirst).statusCode.value() shouldBe 401
        exchange("/api/strategy", HttpMethod.GET, headers = validFirst).statusCode.value() shouldBe 401
        // 그림자가 섞이지 않은 같은 쿠키는 그대로 통한다 — 거부가 쿠키 자체 탓이 아니다.
        exchange("/api/strategy", HttpMethod.GET, headers = cookieOnly(session)).statusCode.value() shouldBe 200
    }

    /**
     * 접두는 `Secure` 와 한 몸이다 — 로컬 http 개발(`cookie-secure=false`)에서 접두 이름을 쓰면
     * 브라우저가 그 쿠키를 버린다. 그래서 그 실행에서만 평문 이름이고, **두 이름이 섞이지 않는다**
     * (쓰는 쪽과 읽는 쪽이 같은 객체의 같은 값을 본다).
     */
    @Test
    fun `로컬 http 설정에서는 접두 없는 이름이고 Secure 도 붙지 않는다`() {
        val local = SessionCookieWriter(secure = false, absoluteWindow = TEST_ACCESS_POLICY.absoluteWindow)

        local.name shouldBe SessionCookieWriter.PLAIN_NAME
        val issued = local.issued(BrowserSessionKey("local-http-test-session-value"))
        issued shouldContain "${SessionCookieWriter.PLAIN_NAME}="
        issued shouldNotContain "Secure"
        issued shouldNotContain "Domain="
    }

    @Test
    fun `우회 ① — 쿠키 없이 상태를 바꾸는 요청은 401 이다`() {
        val response = exchange(SESSION_PATH, HttpMethod.DELETE, headers = HttpHeaders())

        response.statusCode.value() shouldBe 401
        response.body?.get("code") shouldBe ErrorCode.UNAUTHENTICATED
    }

    @Test
    fun `우회 ② — 쿠키는 있고 CSRF 헤더가 없거나 틀리면 거부한다`() {
        val session = signInSession()

        missing(session).statusCode.value() shouldBe 401
        wrongStamp(session).statusCode.value() shouldBe 401
        signOut(session).statusCode.value() shouldBe 204
    }

    @Test
    fun `우회 ② — 읽기 메서드는 CSRF 를 요구하지 않는다(면제 집합이 그 셋이다)`() {
        val session = signInSession()

        exchange(SESSION_PATH, HttpMethod.GET, headers = cookieOnly(session)).statusCode.value() shouldBe 200
        BrowserSessionAuthenticator.CSRF_EXEMPT_METHODS shouldBe setOf("GET", "HEAD", "OPTIONS")
    }

    /**
     * CSRF 요구가 **세션 endpoint 하나에만** 걸린 것이 아니라는 사실 — 필터 한 등록이 전 경로를
     * 판정하므로 기존 쓰기 endpoint 도 같은 요구를 받는다. CSRF 를 실은 쪽은 **401 이 아니다**로만
     * 단언한다(그 뒤 상태 코드는 편집 도메인의 일이고 이 test 의 축이 아니다).
     */
    @Test
    fun `우회 ② — 쿠키만으로는 기존 쓰기 endpoint 도 부를 수 없다`() {
        val session = signInSession()
        val path = "/api/strategy/edit-sessions"
        val body = """{"field":"unknown-field-token"}"""

        val withoutStamp = exchange(path, HttpMethod.POST, headers = jsonWith(cookieOnly(session)), body = body)
        val withStamp = exchange(path, HttpMethod.POST, headers = jsonWith(cookieAndStamp(session)), body = body)

        withoutStamp.statusCode.value() shouldBe 401
        withStamp.statusCode.value() shouldNotBe 401
    }

    @Test
    fun `우회 ③ — 로그아웃한 쿠키는 다시 통하지 않는다`() {
        val session = signInSession()
        signOut(session).statusCode.value() shouldBe 204

        exchange(SESSION_PATH, HttpMethod.GET, headers = cookieOnly(session)).statusCode.value() shouldBe 401
    }

    /**
     * M17/17E — 전체 세션 종료는 **현재 세션도 끊는다**(계약 D-17E-9). 그래서 응답이 로그아웃과
     * 같은 모양이다: 204 와 쿠키 삭제, 그리고 그 쿠키가 다시 통하지 않는다.
     *
     * 계정이 둘일 때 **남의 세션이 남는가**는 이 자리가 아니라 `BrowserAccessWorkflowTest` 가
     * 잰다 — 이 조립의 계정이 하나라서 여기서는 「남는다」를 공허하게 통과시킬 수 있다.
     */
    @Test
    fun `전체 세션 종료는 204 와 쿠키 삭제를 내고 그 쿠키는 다시 통하지 않는다`() {
        val session = signInSession()

        val response = revokeAllSessions(session)

        response.statusCode.value() shouldBe 204
        response.headers.getFirst(HttpHeaders.SET_COOKIE)?.shouldContain("Max-Age=0")
        exchange(SESSION_PATH, HttpMethod.GET, headers = cookieOnly(session)).statusCode.value() shouldBe 401
    }

    @Test
    fun `전체 세션 종료도 CSRF 헤더를 요구한다`() {
        val session = signInSession()

        exchange(REVOKE_ALL_PATH, HttpMethod.POST, headers = cookieOnly(session)).statusCode.value() shouldBe 401
    }

    /**
     * `/api/account` 는 계정 범위 뿌리다(`AccountScopedRoutes.ROOTS`) — 자격 헤더 주체는 계정 행이
     * 없으므로 401 이다. 「인증됐다」와 「계정 주체다」가 다른 물음이라는 15A 의 경계이고, 그 경계
     * 없이는 고칠 계정이 없는 요청이 「내 계정」을 고치러 들어온다.
     */
    @Test
    fun `전체 세션 종료는 운영자 자격 헤더로는 닿지 않는다`() {
        val headers =
            HttpHeaders().apply {
                set(OperatorCredentialAuthenticator.CREDENTIAL_HEADER, TEST_CREDENTIAL)
                set(BrowserSessionAuthenticator.CSRF_HEADER, "any-stamp")
            }

        exchange(REVOKE_ALL_PATH, HttpMethod.POST, headers = headers).statusCode.value() shouldBe 401
    }

    @Test
    fun `우회 ⑤ — 로그인은 새 쿠키를 내고 앞 쿠키는 죽는다(세션 고정)`() {
        val first = signInSession()
        val second = signInSession()

        first.cookie shouldNotBe second.cookie
        exchange(SESSION_PATH, HttpMethod.GET, headers = cookieOnly(first)).statusCode.value() shouldBe 401
        exchange(SESSION_PATH, HttpMethod.GET, headers = cookieOnly(second)).statusCode.value() shouldBe 200
    }

    @Test
    fun `비밀 문구가 틀리면 401 이고 쿠키를 내지 않는다`() {
        val refused = signIn(passphrase = "wrong-passphrase-value")

        refused.statusCode.value() shouldBe 401
        refused.body?.get("code") shouldBe ErrorCode.UNAUTHENTICATED
        refused.headers.getFirst(HttpHeaders.SET_COOKIE) shouldBe null
    }

    /**
     * M15/15B — **둘이 됐다.** 열린 가입(`POST /api/accounts`)이 더해졌고, 그 자리는 계정 생성
     * 하나만 연다(그 뒤의 모든 요청은 다시 이 필터를 지난다).
     *
     * M17/17M — **셋이 됐다.** 공개 신선도 투영(`GET /api/public/data-freshness`)이 더해졌고,
     * 그것이 이 저장소의 **첫 무인증 200** 이다 — 아래 두 축이 그 차이를 든다.
     * 등식이라 넷째가 조용히 들어오지 못한다.
     */
    @Test
    fun `우회 ⑦ — 무인증 허용 목록은 로그인·가입·공개 투영 셋이다(집합 등식)`() {
        // **두 상태를 다 잠근다**(Codex r1 ①). 켜짐만 재면 「언제나 켜져 있다」는 회귀가 조용하고,
        // 꺼짐만 재면 켜는 길이 사라진 회귀가 조용하다. 꺼짐이 **기본값**이라는 것은 아래 셋째
        // 단언이 든다 — 인자 없이 만든 필터가 공개 경로를 열지 않는다.
        RequestAuthenticationFilter.openRoutes(publicFreshnessEnabled = true) shouldBe
            setOf("POST $SESSION_PATH", "POST $ACCOUNTS_PATH", "GET ${PublicRoutes.DATA_FRESHNESS}")
        RequestAuthenticationFilter.openRoutes(publicFreshnessEnabled = false) shouldBe
            setOf("POST $SESSION_PATH", "POST $ACCOUNTS_PATH")
        RequestAuthenticationFilter(listOf(DenyEverything)).configuredOpenRoutes shouldBe
            RequestAuthenticationFilter.openRoutes(publicFreshnessEnabled = false)
    }

    @Test
    fun `우회 ⑦ — 등록된 모든 매핑이 무자격 요청을 거부한다(로그인만 예외, 기계 전수)`() {
        val routes =
            handlerMapping.handlerMethods.entries
                .flatMap { (info, _) ->
                    val declared = info.methodsCondition.methods.map { it.name }
                    val methods = declared.ifEmpty { listOf("GET") }
                    val paths =
                        info.pathPatternsCondition
                            ?.patterns
                            .orEmpty()
                            .map { it.patternString.replace(PATH_VARIABLE_PATTERN, "auth-probe") }
                    paths.flatMap { path -> methods.map { method -> method to path } }
                }.toSet()

        routes.shouldNotBeEmpty()
        val statuses =
            routes.associateWith { (method, path) ->
                exchange(path, HttpMethod.valueOf(method), headers = HttpHeaders(), body = "{}").statusCode.value()
            }

        // M17/17M — **축을 둘로 가른다**(계약 D-12). 앞 판은 「401 이 아닌 것」 하나만 봤고 그때
        // 그 집합의 뜻은 「허용 목록이 여는 것은 **경로**이고 인증 없는 **성공**이 아니다」였다
        // (둘 다 본문 검증 400 에 걸렸다). 공개 투영이 그 논증을 깬다 — 그것은 **실제로 200** 이다.
        // 한 집합만 늘리면 그 논증이 사라지고, 뒤에 누가 쓰기 경로를 무인증 200 으로 열어도
        // 같은 집합 안이라 조용하다. 그래서 **무인증 200** 과 **그 밖의 비-401** 을 따로 센다.
        // 이 조립도 속성을 주지 않아 **꺼짐**이다(Codex r1 ①) — 무인증 200 이 하나도 없다.
        // 비어 있는 등식은 공허하지 않다: 켜진 조립에서 그 집합이 공개 경로 하나라는 것을
        // `PublicDataFreshnessEndpointTest` 가, 꺼짐·켜짐의 차이를 위 집합 등식 test 가 든다.
        statuses.filterValues { it == 200 }.keys shouldBe emptySet()
        statuses.filterValues { it != 401 && it != 200 }.keys shouldBe
            setOf("POST" to SESSION_PATH, "POST" to ACCOUNTS_PATH)
    }

    /**
     * 허용 목록은 `(메서드, requestURI)` **정확 일치**다. 그 비교가 열리는 방향은 하나뿐이다 —
     * 「컨테이너가 정규화한 뒤의 경로가 로그인과 같다」인데, 그때 그 요청은 **실제로 로그인
     * 경로로 라우팅되는 요청**이라 허용 목록이 제 일을 한 것이다. 위험한 방향(허용 목록을
     * 흉내 낸 표기로 **다른** endpoint 에 무인증으로 닿기)은 정확 일치라 성립하지 않는다 —
     * 정규화하면 비교 대상이 그 다른 경로가 되어 목록 밖이고, 정규화하지 않으면 문자열이
     * 다르다. 양쪽 다 401 이다.
     */
    @Test
    fun `우회 ⑦ — 허용 목록을 흉내 낸 표기로 다른 endpoint 에 닿지 못한다`() {
        val probes =
            listOf(
                "/api/session/../strategy",
                "/api/session/strategy",
                "/api/session/",
                "/API/session",
                "/api/session;a=b",
            )

        val statuses =
            probes.associateWith { path ->
                exchange(path, HttpMethod.POST, headers = jsonHeaders(), body = loginBody()).statusCode.value()
            }

        statuses.filterValues { it == 200 || it == 201 } shouldBe emptyMap()
    }

    @Test
    fun `우회 ⑨ — 응답 어디에도 비밀 문구·세션 쿠키 값이 실리지 않는다`() {
        val raw =
            restTemplate.exchange(
                url(SESSION_PATH),
                HttpMethod.POST,
                HttpEntity(loginBody(), jsonHeaders()),
                String::class.java,
            )
        val session = sessionFrom(raw.headers.getFirst(HttpHeaders.SET_COOKIE))

        (raw.body ?: "") shouldNotContainValue TEST_PASSPHRASE
        (raw.body ?: "") shouldNotContainValue session.cookie
        // CSRF 값은 세션 값에서 **유도**된 것이라 본문에 있는 것이 계약이다 — 그 값으로 쿠키를
        // 되돌릴 수 없다는 사실이 이 노출을 허용한다(단방향).
        (raw.body ?: "") shouldContain "csrf"
    }

    @Test
    fun `로그인 CSRF — form content type 은 415 로 떨어진다(교차 사이트 form 이 닿지 못한다)`() {
        val formHeaders = HttpHeaders().apply { contentType = MediaType.APPLICATION_FORM_URLENCODED }
        val response =
            exchange(SESSION_PATH, HttpMethod.POST, headers = formHeaders, body = "loginName=x&passphrase=y")

        response.statusCode.value() shouldBe 415
        response.body?.get("code") shouldBe ErrorCode.UNSUPPORTED_MEDIA_TYPE
    }

    @Test
    fun `기존 운영자 자격 헤더 경로는 그대로 통한다 — 무회귀`() {
        val headers = HttpHeaders().apply { set(OperatorCredentialAuthenticator.CREDENTIAL_HEADER, TEST_CREDENTIAL) }

        // **자격 헤더로 닿는** 경로로 잰다(M15/15A) — 전략은 V28 이후 계정 전용이라 이 축에서
        // 401 이고(그 사실은 계정 경계 test 가 따로 잰다), 여기서 재려는 것은 「자격 헤더 경로가
        // 세션 도입 뒤에도 그대로 통한다」이지 전략 경로 자체가 아니다.
        statusOf("/api/notices", headers) shouldBe 200
        // 그 경로에는 브라우저 세션이 없다 — 「지금 내 세션」은 404 다(401 이 아니다: 인증은 지났다).
        val absent = exchange(SESSION_PATH, HttpMethod.GET, headers = headers)
        absent.statusCode.value() shouldBe 404
        // 없는 것은 경로가 아니라 **자원**이다(code-review r2 L-3) — 문구가 그것을 말한다.
        absent.body?.get("message") shouldBe "브라우저 세션이 없다"
    }

    @Test
    fun `세션 쿠키로도 기존 endpoint 를 읽을 수 있다 — 두 경로가 한 등록에서 판정된다`() {
        val session = signInSession()

        exchange("/api/strategy", HttpMethod.GET, headers = cookieOnly(session)).statusCode.value() shouldBe 200
    }

    @Test
    fun `저장되는 것은 쿠키 값의 해시뿐이다 — 우회 ⑧ 의 층 하나`() {
        val session = signInSession()

        access.sessions.storedKeys.shouldNotBeEmpty()
        access.sessions.storedKeys.contains(session.cookie) shouldBe false
    }

    // --- 호출 헬퍼 -------------------------------------------------------------

    private fun signIn(passphrase: String = TEST_PASSPHRASE): ResponseEntity<Map<String, Any?>> =
        exchange(SESSION_PATH, HttpMethod.POST, headers = jsonHeaders(), body = loginBody(passphrase))

    private fun signInSession(): SessionHandle {
        val response = signIn()
        response.statusCode.value() shouldBe 201
        return sessionFrom(response.headers.getFirst(HttpHeaders.SET_COOKIE), response.body?.get("csrf") as? String)
    }

    private fun signOut(session: SessionHandle): ResponseEntity<Map<String, Any?>> =
        exchange(SESSION_PATH, HttpMethod.DELETE, headers = cookieAndStamp(session))

    private fun revokeAllSessions(session: SessionHandle): ResponseEntity<Map<String, Any?>> =
        exchange(REVOKE_ALL_PATH, HttpMethod.POST, headers = cookieAndStamp(session))

    private fun missing(session: SessionHandle): ResponseEntity<Map<String, Any?>> =
        exchange(SESSION_PATH, HttpMethod.DELETE, headers = cookieOnly(session))

    private fun wrongStamp(session: SessionHandle): ResponseEntity<Map<String, Any?>> =
        exchange(
            SESSION_PATH,
            HttpMethod.DELETE,
            headers =
                cookieOnly(session).apply {
                    set(BrowserSessionAuthenticator.CSRF_HEADER, "not-this-session-stamp")
                },
        )

    private fun loginBody(passphrase: String = TEST_PASSPHRASE): String =
        """{"loginName":"$TEST_LOGIN","passphrase":"$passphrase"}"""

    private fun jsonHeaders(): HttpHeaders = HttpHeaders().apply { contentType = MediaType.APPLICATION_JSON }

    private fun jsonWith(headers: HttpHeaders): HttpHeaders =
        HttpHeaders().apply {
            putAll(headers)
            contentType = MediaType.APPLICATION_JSON
        }

    private fun cookieOnly(session: SessionHandle): HttpHeaders =
        HttpHeaders().apply { set(HttpHeaders.COOKIE, "${SessionCookieWriter.HOST_PREFIXED_NAME}=${session.cookie}") }

    private fun cookieAndStamp(session: SessionHandle): HttpHeaders =
        cookieOnly(session).apply { set(BrowserSessionAuthenticator.CSRF_HEADER, session.stamp) }

    /**
     * 상태 코드만 보는 GET — `/api/notices` 의 본문은 JSON **배열**이라 위 [exchange] 의 `Map`
     * 역직렬화로는 읽히지 않는다(실측: `RestClientException`). 자격 헤더 축의 무회귀는 본문이
     * 아니라 「닿는가」가 축이므로 상태 코드만 본다.
     */
    private fun statusOf(
        path: String,
        headers: HttpHeaders,
    ): Int =
        restTemplate
            .exchange(url(path), HttpMethod.GET, HttpEntity<Void>(headers), String::class.java)
            .statusCode
            .value()

    @Suppress("UNCHECKED_CAST")
    private fun exchange(
        path: String,
        method: HttpMethod,
        headers: HttpHeaders,
        body: String? = null,
    ): ResponseEntity<Map<String, Any?>> =
        restTemplate.exchange(
            url(path),
            method,
            HttpEntity(body, headers),
            Map::class.java,
        ) as ResponseEntity<Map<String, Any?>>

    private fun sessionFrom(
        setCookie: String?,
        stamp: String? = null,
    ): SessionHandle {
        val raw = requireNotNull(setCookie) { "Set-Cookie 가 없다" }
        val value = raw.substringAfter("${SessionCookieWriter.HOST_PREFIXED_NAME}=").substringBefore(";")
        return SessionHandle(value, stamp ?: "")
    }

    private infix fun String.shouldNotContainValue(value: String) {
        contains(value) shouldBe false
    }

    /** test 가 들고 다니는 세션 — 쿠키 값과 CSRF 값. */
    private class SessionHandle(
        val cookie: String,
        val stamp: String,
    )
}

/**
 * 기본값 단언 전용 이중체 — 늘 거부한다. 이 test 가 재는 것은 **열리는 집합의 기본값**이고
 * 인증 경로의 거동이 아니다(필터는 인증 경로가 비면 조립을 거부하므로 하나는 있어야 한다).
 */
private object DenyEverything : RequestAuthenticator {
    override fun authenticate(request: HttpServletRequest): AuthenticationResult = AuthenticationResult.Denied
}
