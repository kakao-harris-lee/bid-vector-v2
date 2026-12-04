package bidvector.app.http

import bidvector.procurement.CollectionBranch
import bidvector.procurement.CollectionCoverage
import bidvector.workflow.freshness.COLLECTION_FRESHNESS_ZONE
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
import java.time.LocalDate

/**
 * 신선도 operation 의 **HTTP 거동**(M17/17C) — 세션으로 실제로 부른다.
 *
 * 여기서 잠그는 것:
 *  · 계정 없는 인증(자격 헤더 경로)은 **401** 이다 — 계정 범위 뿌리이기 때문이다.
 *  · 성공 수집 기록이 없으면 `NEVER_COLLECTED` 이고 **날짜 칸이 빈다** — 「없다」와 「낡았다」를
 *    같은 값으로 접지 않는다.
 *  · **출하 문턱이 응답에 닿는다**: 같은 조립에서 지연 1 일은 `FRESH` 이고 2 일은 `STALE` 이다
 *    (문턱을 넓히는 변이는 둘째 단언에서, 좁히는 변이는 첫째에서 붉는다).
 *  · 덮인 날짜가 **원값으로** 나간다 — 「며칠 전」 같은 가공은 화면의 일이다.
 *  · 계정이 둘이면 **같은 본문**이다 — 이 표면에 계정 축이 없다는 성질을 등식으로 든다.
 *
 * 문턱 값을 test 가 다시 적지 않는다 — **지연 일수를 옮겨** 판정이 뒤집히는 자리를 잰다. 그러면
 * 정책 값이 바뀌는 날 이 test 가 「새 값이 무엇인가」를 묻지 않고 **거동으로** 붉는다.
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
class DataFreshnessEndpointTest : HttpIntegrationTestBase() {
    @Autowired
    private lateinit var access: InMemoryBrowserAccessTransaction

    @Autowired
    private lateinit var coverage: MovableCollectionCoverage

    @Autowired
    private lateinit var clock: FixedClock

    private lateinit var session: SessionTestClient

    @BeforeEach
    fun signIn() {
        access.reset()
        coverage.clear()
        session = SessionTestClient(restTemplate, ::url).signIn()
    }

    /** 판정 기준일 — **조립의 시계**에서 받는다(KST 달력일). 날짜 상수를 적으면 시계가 밀릴 때 낡는다. */
    private fun today(): LocalDate = LocalDate.ofInstant(clock.now(), COLLECTION_FRESHNESS_ZONE)

    private fun coveredDaysAgo(days: Long) {
        coverage.put(
            CollectionBranch.NOTICE_LIST,
            CollectionCoverage(coveredThrough = today().minusDays(days), lastRunAt = clock.now()),
        )
    }

    private fun body(): String = session.get(AccountScopedRoutes.DATA_FRESHNESS).body.orEmpty()

    /**
     * 계정 없는 인증 **둘** — 자격 헤더 주체와 익명 — 은 같은 401 이다(계정 범위 뿌리이기
     * 때문이다). 본문의 꼴은 `ErrorBody` 계약과 **키 집합**으로 맞댄다. 두 probe 를 한 자리에
     * 두는 이유는 왕복이 같고 기대가 하나이기 때문이다 — 같은 `exchange` 블록을 두 번 적으면
     * 그 사본이 이 패키지의 다른 endpoint test 와 짝을 이룬다(중복 래칫이 그것을 센다).
     */
    @Test
    fun `계정 없는 인증은 401 이고 본문이 ErrorBody 계약이다`() {
        val credential = HttpHeaders().apply { set("X-Operator-Credential", TEST_CREDENTIAL) }

        val presented = probe(credential, String::class.java)
        presented.statusCode.value() shouldBe UNAUTHORIZED
        presented.body.orEmpty() shouldContain "\"code\":\"${ErrorCode.UNAUTHENTICATED}\""

        val anonymous = probe(HttpHeaders(), Map::class.java)
        anonymous.statusCode.value() shouldBe UNAUTHORIZED

        @Suppress("UNCHECKED_CAST")
        val payload = anonymous.body as Map<String, Any?>?
        (payload?.keys ?: emptySet()) shouldBe loadOpenApiSpec().propertyKeys("ErrorBody")
    }

    private fun <T : Any> probe(
        headers: HttpHeaders,
        type: Class<T>,
    ): ResponseEntity<T> =
        restTemplate.exchange(url(AccountScopedRoutes.DATA_FRESHNESS), HttpMethod.GET, HttpEntity<Void>(headers), type)

    /**
     * 수집 기록이 없는 조립 — **전 갈래**가 `NEVER_COLLECTED` 이고 두 날짜 칸이 `null` 이다.
     * 이것이 「조건에 맞는 공고가 없다」와 갈리는 자리다.
     */
    @Test
    fun `성공 수집 기록이 없으면 갈래마다 수집 전이고 날짜 칸이 빈다`() {
        val body = body()

        CollectionBranch.entries.forEach { branch -> body shouldContain "\"branch\":\"${branch.name}\"" }
        body shouldContain "\"coveredThrough\":null"
        body shouldContain "\"lastRunAt\":null"
        body shouldContain "\"verdict\":\"NEVER_COLLECTED\""
    }

    /** 지연 1 일 — 출하 문턱 안이다. 덮인 날짜가 **원값으로** 나가는 것도 같은 자리에서 잰다. */
    @Test
    fun `지연 하루는 최신이고 덮인 날짜가 원값으로 나간다`() {
        coveredDaysAgo(1)

        val body = body()

        body shouldContain
            "\"branch\":\"NOTICE_LIST\",\"coveredThrough\":\"${today().minusDays(1)}\"," +
            "\"lastRunAt\":\"${clock.now()}\",\"verdict\":\"FRESH\""
    }

    /**
     * 지연 2 일 — 출하 문턱 **밖**이다. 앞 test 와 짝이다: 문턱을 2 로 넓히면 이 자리가 붉고,
     * 0 으로 좁히면 앞 자리가 붉는다. 그래서 둘 중 하나만 보는 변이가 없다.
     */
    @Test
    fun `지연 이틀은 지연 판정이다 — 출하 문턱이 응답에 닿는다`() {
        coveredDaysAgo(2)

        body() shouldContain "\"branch\":\"NOTICE_LIST\",\"coveredThrough\":\"${today().minusDays(2)}\"," +
            "\"lastRunAt\":\"${clock.now()}\",\"verdict\":\"STALE\""
    }

    /** 갈래는 서로 섞이지 않는다 — 한쪽만 덮였을 때 다른 쪽이 그 날짜를 쓰지 않는다. */
    @Test
    fun `갈래마다 자기 덮임을 낸다`() {
        coverage.put(
            CollectionBranch.OPENING_RESULT_LIST,
            CollectionCoverage(coveredThrough = today(), lastRunAt = clock.now()),
        )

        val body = body()

        body shouldContain "\"branch\":\"NOTICE_LIST\",\"coveredThrough\":null,\"lastRunAt\":null," +
            "\"verdict\":\"NEVER_COLLECTED\""
        body shouldContain "\"branch\":\"OPENING_RESULT_LIST\",\"coveredThrough\":\"${today()}\""
    }

    /** 지원 범위 네 칸이 **wire 에 닿는다** — 화면이 이 값들을 지어내지 않는다. */
    @Test
    fun `지원 범위와 자격 축이 wire 에 닿는다`() {
        val body = body()

        body shouldContain "\"notificationEvaluationUnavailableReason\":\"RUN_LEDGER_ABSENT\""
        body shouldContain "\"supportedBusinessDivisions\":[\"SERVICE\",\"CONSTRUCTION\"]"
        body shouldContain "\"judgedQualificationAxes\":[\"QUAL_02_LICENSE\"]"
        body shouldContain
            "\"unjudgedQualificationAxes\":[\"QUAL_08_REGION\",\"QUAL_10_PERFORMANCE\"," +
            "\"QUAL_11_CONSTRUCTION_CAPACITY\"]"
        body shouldContain "\"awardMethodScope\":\"PUBLISHED_FLOOR_REQUIRED\""
    }

    /**
     * **계정 축이 없다는 성질을 등식으로 든다.** 갓 가입한 계정과 fixture 계정이 같은 본문을 받는다 —
     * 계정별 칸이 생기는 날 이 단언이 먼저 붉으므로, 그 칸은 계약·화면과 함께 들어온다.
     */
    @Test
    fun `두 계정이 같은 본문을 받는다`() {
        coveredDaysAgo(1)
        val mine = body()

        val fresh = signUpFreshAccount()
        val theirs = freshAccountBody(fresh)

        theirs shouldBe mine
    }

    private fun signUpFreshAccount(): String {
        val headers = HttpHeaders().apply { contentType = MediaType.APPLICATION_JSON }
        val response =
            restTemplate.exchange(
                url(ACCOUNTS_PATH),
                HttpMethod.POST,
                HttpEntity(
                    """{"loginName":"freshness-probe","passphrase":"a-long-enough-passphrase"}""",
                    headers,
                ),
                String::class.java,
            )
        check(response.statusCode.value() == CREATED) { "가입 실패: ${response.statusCode}" }
        val setCookie = requireNotNull(response.headers.getFirst(HttpHeaders.SET_COOKIE)) { "Set-Cookie 가 없다" }
        return setCookie.substringAfter("${SessionCookieWriter.HOST_PREFIXED_NAME}=").substringBefore(";")
    }

    private fun freshAccountBody(cookie: String): String {
        val headers =
            HttpHeaders().apply {
                set(HttpHeaders.COOKIE, "${SessionCookieWriter.HOST_PREFIXED_NAME}=$cookie")
            }
        val response =
            restTemplate.exchange(
                url(AccountScopedRoutes.DATA_FRESHNESS),
                HttpMethod.GET,
                HttpEntity<Void>(headers),
                String::class.java,
            )
        response.statusCode.value() shouldBe OK
        return response.body.orEmpty()
    }

    private companion object {
        const val OK = 200
        const val CREATED = 201
        const val UNAUTHORIZED = 401
    }
}
