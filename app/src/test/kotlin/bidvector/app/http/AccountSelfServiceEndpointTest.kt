package bidvector.app.http

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity

private const val SESSION_PATH = "/api/session"
private val PASSPHRASE_PATH = "${AccountScopedRoutes.ACCOUNT}${AccountScopedRoutes.ACCOUNT_PASSPHRASE}"
private val WITHDRAWAL_PATH = "${AccountScopedRoutes.ACCOUNT}${AccountScopedRoutes.ACCOUNT_WITHDRAWAL}"
private const val NEW_PASSPHRASE = "replacement-passphrase-value"

/**
 * 계정 보안 **자기 관리**의 HTTP 층 측정(M17/17E) — 자격을 바꾸는 둘이다.
 *
 * 세션을 **세우는** 축(`BrowserSessionAuthenticationTest`)과 파일을 나눈 이유는 주제다: 그쪽은
 * 쿠키·CSRF·허용 목록이 인증을 어떻게 만드는가를 재고, 이쪽은 **이미 인증된 주체가 자기 자격에
 * 무엇을 할 수 있는가**를 잰다. 재확인이 실제로 쓰기를 막는다는 단언이 이 파일의 축이다(우회 ⑤).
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
class AccountSelfServiceEndpointTest : HttpIntegrationTestBase() {
    @Autowired
    private lateinit var access: InMemoryBrowserAccessTransaction

    private lateinit var session: SessionTestClient

    @BeforeEach
    fun resetState() {
        access.reset()
        session = SessionTestClient(restTemplate, ::url).signIn()
    }

    @Test
    fun `비밀 문구 변경은 204 와 쿠키 삭제를 내고 새 값으로만 로그인된다`() {
        expectSessionEnded(changePassphrase(TEST_PASSPHRASE, NEW_PASSPHRASE))

        // 옛 값으로는 서지 않고 **새 값으로만** 선다 — 교체가 실제로 자격을 옮겼다.
        signInWith(TEST_PASSPHRASE).statusCode.value() shouldBe 401
        signInWith(NEW_PASSPHRASE).statusCode.value() shouldBe 201
    }

    /**
     * 우회 ⑤ — **세션만으로는 자격을 바꾸지 못한다.** 403 이고 401 이 아닌 것은 세션이 멀쩡하기
     * 때문이다(401 로 내면 화면이 「로그아웃됐다」로 읽는다).
     */
    @Test
    fun `현재 값이 틀리면 403 이고 자격도 세션도 그대로다 — 우회 ⑤`() {
        changePassphrase("wrong-passphrase-value", NEW_PASSPHRASE).statusCode.value() shouldBe 403

        session.get(SESSION_PATH).statusCode.value() shouldBe 200
        signInWith(TEST_PASSPHRASE).statusCode.value() shouldBe 201
    }

    @Test
    fun `새 값이 정책 밖이면 400 이다`() {
        changePassphrase(TEST_PASSPHRASE, "short").statusCode.value() shouldBe 400
    }

    @Test
    fun `비밀 문구 변경도 CSRF 헤더를 요구한다`() {
        // CSRF 를 **싣지 않는** 쓰기 — `sendWithoutCsrf` 가 쿠키만 보낸다.
        session
            .postWithoutCsrf(
                PASSPHRASE_PATH,
                """{"currentPassphrase":"$TEST_PASSPHRASE","newPassphrase":"$NEW_PASSPHRASE"}""",
            ).statusCode
            .value() shouldBe 401
    }

    @Test
    fun `탈퇴 요청은 204 와 쿠키 삭제를 내고 그 뒤로는 로그인도 서지 않는다`() {
        expectSessionEnded(withdraw(TEST_PASSPHRASE))

        // 닫힌 계정은 **없는 것으로** 읽히므로 같은 자격으로도 서지 않는다.
        signInWith(TEST_PASSPHRASE).statusCode.value() shouldBe 401
    }

    @Test
    fun `현재 값이 틀리면 탈퇴하지 않는다 — 세션만 훔친 쪽이 계정을 파기시킬 수 없다`() {
        withdraw("wrong-passphrase-value").statusCode.value() shouldBe 403

        signInWith(TEST_PASSPHRASE).statusCode.value() shouldBe 201
    }

    /** 계정 범위 뿌리라 자격 헤더 주체는 닿지 않는다 — 전체 세션 종료와 같은 경계다. */
    @Test
    fun `자격 헤더로는 자격 변경도 탈퇴도 닿지 않는다`() {
        val headers =
            HttpHeaders().apply {
                contentType = MediaType.APPLICATION_JSON
                set(OperatorCredentialAuthenticator.CREDENTIAL_HEADER, TEST_CREDENTIAL)
                set(BrowserSessionAuthenticator.CSRF_HEADER, "any-stamp")
            }

        post(PASSPHRASE_PATH, headers, """{"currentPassphrase":"a","newPassphrase":"b"}""")
            .statusCode
            .value() shouldBe 401
        post(WITHDRAWAL_PATH, headers, """{"passphrase":"a"}""").statusCode.value() shouldBe 401
    }

    /**
     * 세션이 끝난 응답의 **한 모양** — 204 · 쿠키 삭제 · 그 쿠키가 다시 통하지 않는다. 셋이
     * 같이 서야 「끝났다」이고, 조작마다 사본을 두면 한쪽만 고쳐지는 날 그 셋이 갈린다.
     */
    private fun expectSessionEnded(response: ResponseEntity<String>) {
        response.statusCode.value() shouldBe 204
        response.headers.getFirst(HttpHeaders.SET_COOKIE)?.shouldContain("Max-Age=0")
        session.get(SESSION_PATH).statusCode.value() shouldBe 401
    }

    private fun changePassphrase(
        current: String,
        replacement: String,
    ): ResponseEntity<String> =
        session.post(PASSPHRASE_PATH, """{"currentPassphrase":"$current","newPassphrase":"$replacement"}""")

    private fun withdraw(passphrase: String): ResponseEntity<String> =
        session.post(WITHDRAWAL_PATH, """{"passphrase":"$passphrase"}""")

    /** 로그인 자체를 다시 두드린다 — 자격이 바뀌었는지는 **로그인이 서는가**로만 잰다. */
    private fun signInWith(passphrase: String): ResponseEntity<String> =
        restTemplate.exchange(
            url(SESSION_PATH),
            HttpMethod.POST,
            HttpEntity(
                """{"loginName":"$TEST_LOGIN","passphrase":"$passphrase"}""",
                HttpHeaders().apply { contentType = MediaType.APPLICATION_JSON },
            ),
            String::class.java,
        )

    private fun post(
        path: String,
        headers: HttpHeaders,
        body: String,
    ): ResponseEntity<String> =
        restTemplate.exchange(
            url(path),
            HttpMethod.POST,
            HttpEntity(body, headers),
            String::class.java,
        )
}
