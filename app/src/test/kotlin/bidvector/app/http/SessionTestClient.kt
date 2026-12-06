package bidvector.app.http

import org.springframework.boot.resttestclient.TestRestTemplate
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity

/**
 * 세션 경로로 부르는 test 클라이언트 — 실 로그인(`/api/session`) 뒤 쿠키 · CSRF 를 들고 다닌다.
 * 계정 범위 경로(입찰함)는 세션으로만 닿으므로, 그 경로의 HTTP test 들이 같은 한 벌을 쓴다.
 */
internal class SessionTestClient(
    private val restTemplate: TestRestTemplate,
    private val url: (String) -> String,
) {
    private var cookie: String = ""
    private var stamp: String = ""

    /** 로그인 — 실패하면 그 자리에서 터진다(뒤의 단언이 「로그인 실패」를 다른 실패로 읽지 않게). */
    fun signIn(): SessionTestClient =
        adopt(
            "로그인",
            exchange(
                "/api/session",
                HttpMethod.POST,
                json(HttpHeaders()),
                """{"loginName":"$TEST_LOGIN","passphrase":"$TEST_PASSPHRASE"}""",
            ),
        )

    /**
     * **자기 계정을 스스로 만들어 그 세션을 든다**(M17/17E 수정 라운드 2).
     *
     * 계정을 **닫거나 자격을 바꾸는** test 가 공유 fixture 계정을 쓰면 그 상태가 같은 Spring
     * 컨텍스트를 뒤에 쓰는 class 로 새어 나간다 — r2 의 표적 묶음에서 계약 test 열일곱이 전부
     * 「로그인 실패 401」로 무너진 것이 그 꼴이다. 되돌림으로 때울 수 없다(닫기는 단방향이고,
     * 애초에 공유 상태를 바꾸지 않는 것이 처방이다).
     *
     * 가입 응답은 로그인과 **같은 모양**이다(201 · 쿠키 · `csrf`) — 그래서 뒤처리도 같은 자리다.
     */
    fun signUp(
        login: String,
        passphrase: String,
    ): SessionTestClient =
        adopt(
            "가입",
            exchange(
                ACCOUNTS_PATH,
                HttpMethod.POST,
                json(HttpHeaders()),
                """{"loginName":"$login","passphrase":"$passphrase"}""",
            ),
        )

    private fun adopt(
        what: String,
        response: ResponseEntity<String>,
    ): SessionTestClient {
        check(response.statusCode.value() == CREATED_STATUS) { "$what 실패: ${response.statusCode}" }
        val setCookie = requireNotNull(response.headers.getFirst(HttpHeaders.SET_COOKIE)) { "Set-Cookie 가 없다" }
        cookie = setCookie.substringAfter("${SessionCookieWriter.HOST_PREFIXED_NAME}=").substringBefore(";")
        stamp = requireNotNull(CSRF.find(response.body.orEmpty())?.groupValues?.get(1)) { "$what 응답에 csrf 가 없다" }
        return this
    }

    fun get(path: String): ResponseEntity<String> = exchange(path, HttpMethod.GET, cookieOnly())

    /**
     * **CSRF 를 싣지 않은** 쓰기 — 쿠키만 보낸다. 기본 거부 필터가 상태 변경 메서드에서 CSRF 를
     * 요구한다는 것을 endpoint 쪽에서 재는 자리다([post] 는 늘 실어서 그 축을 가릴 수 없다).
     */
    fun postWithoutCsrf(
        path: String,
        body: String?,
    ): ResponseEntity<String> {
        val headers = cookieOnly()
        return exchange(path, HttpMethod.POST, if (body == null) headers else json(headers), body)
    }

    /** 상태를 바꾸는 요청 — 쿠키 + CSRF. [body] 가 `null` 이면 본문도 Content-Type 도 싣지 않는다. */
    fun post(
        path: String,
        body: String?,
    ): ResponseEntity<String> = send(HttpMethod.POST, path, body)

    /**
     * 아무 메서드 — 상태를 바꾸는 메서드면 CSRF 를 싣는다. [body] 가 `null` 이면 본문도 Content-Type 도 없다.
     * [extra] 는 브라우저가 싣는 헤더(예: `Origin`)를 흉내 내는 자리다(검토 r5 V5-L2).
     */
    fun send(
        method: HttpMethod,
        path: String,
        body: String?,
        extra: Map<String, String> = emptyMap(),
    ): ResponseEntity<String> {
        val headers =
            cookieOnly().apply {
                if (method.name() !in BrowserSessionAuthenticator.CSRF_EXEMPT_METHODS) {
                    set(BrowserSessionAuthenticator.CSRF_HEADER, stamp)
                }
                extra.forEach { (name, value) -> set(name, value) }
            }
        return exchange(path, method, if (body == null) headers else json(headers), body)
    }

    /**
     * 이 세션의 요청 헤더 한 벌(M15/15A) — 쿠키 + CSRF(+ JSON). REST 클라이언트를 직접 부르는
     * test 가 **같은 세션으로** 두드릴 수 있게 하는 자리다. 계정 전용 뿌리가 넷 늘면서 자격
     * 헤더로 두드리던 endpoint test 들이 이 헤더로 옮겨 왔다.
     */
    fun headers(): HttpHeaders = json(cookieOnly()).apply { set(BrowserSessionAuthenticator.CSRF_HEADER, stamp) }

    /**
     * 이 세션의 쿠키 값(M15/15A) — 소켓으로 직접 쓰는 test 가 같은 세션으로 두드리는 자리다
     * ([rawGet] 은 `HttpHeaders` 를 받지 않는다). 헤더 **이름**은 그쪽이 짓는다.
     */
    fun cookieValue(): String = cookie

    private fun cookieOnly(): HttpHeaders =
        HttpHeaders().apply { set(HttpHeaders.COOKIE, "${SessionCookieWriter.HOST_PREFIXED_NAME}=$cookie") }

    private fun json(headers: HttpHeaders): HttpHeaders =
        HttpHeaders().apply {
            putAll(headers)
            contentType = MediaType.APPLICATION_JSON
        }

    private fun exchange(
        path: String,
        method: HttpMethod,
        headers: HttpHeaders,
        body: String? = null,
    ): ResponseEntity<String> = restTemplate.exchange(url(path), method, HttpEntity(body, headers), String::class.java)

    private companion object {
        const val CREATED_STATUS = 201
        val CSRF = Regex("\"csrf\"\\s*:\\s*\"([^\"]+)\"")
    }
}
