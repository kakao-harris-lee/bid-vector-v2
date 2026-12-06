package bidvector.app.http

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity

/**
 * 투찰가 요청 endpoint 의 HTTP 층 — 상태 코드와 거부 형태. 401 전수는
 * `OperatorAuthenticationTest` 가 기계 전수로 이미 재고(새 매핑도 자동 포함) CSRF 는
 * `BrowserSessionAuthenticationTest` 가 메서드 집합으로 잰다. 여기서 재는 것은 **이 endpoint
 * 고유의 400·404 와 200 의 형태**다.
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
class BidPriceRequestEndpointTest : HttpIntegrationTestBase() {
    @Autowired
    private lateinit var strategyRepository: TestStrategyRepository

    @Autowired
    private lateinit var notices: MutableNoticeByIdPort

    @Autowired
    private lateinit var judgements: MutableLicenseJudgementPort

    /**
     * 알림함 이중체는 **같은 Spring 문맥을 쓰는 다른 class 와 공유한다** — 앞 class 가 같은 공고로
     * 평가를 성공시키면 이 class 의 「새 항목으로 적힌다」가 `RECORDED_UPDATED` 를 받는다(실측:
     * 같은 `BP-1` 을 쓰는 계약 test 가 먼저 도는 순서에서). 그 순서는 보장되지 않으므로 각 test 가
     * 자기 자리에서 비운다.
     */
    @Autowired
    private lateinit var inbox: InMemoryNotificationInbox

    @BeforeEach
    fun resetFixture() {
        inbox.reset()
        strategyRepository.strategy = bidPriceStrategy()
        strategyRepository.loadFailure = null
        notices.notice = null
        judgements.judgement = licenseJudgementFixture()
    }

    /**
     * **M15/15A — 이 경로는 계정 전용이다.** V28 이 전략을 계정 소유로 옮기면서 자격 헤더 경로
     * (계정을 내지 않는다)는 401 이고, 그래서 이 test 는 세션으로 두드린다. 재는 축은 그대로다.
     */
    private val session by lazy { SessionTestClient(restTemplate, ::url).signIn() }

    private fun authorizedHeaders(): HttpHeaders = session.headers()

    private fun post(body: Map<String, Any?>): ResponseEntity<Map<String, Any?>> =
        restTemplate.exchange(
            url("/api/bid-price-requests"),
            HttpMethod.POST,
            HttpEntity(body, authorizedHeaders()),
            Map::class.java,
        ) as ResponseEntity<Map<String, Any?>>

    private fun postRaw(rawBody: String): ResponseEntity<Map<String, Any?>> {
        val headers = authorizedHeaders().apply { contentType = MediaType.APPLICATION_JSON }
        return restTemplate.exchange(
            url("/api/bid-price-requests"),
            HttpMethod.POST,
            HttpEntity(rawBody, headers),
            Map::class.java,
        ) as ResponseEntity<Map<String, Any?>>
    }

    private fun validBody(
        number: String = "BP-1",
        round: String = "000",
        currentActiveBids: Any? = 0,
        requestKey: Any? = nextEvaluationRequestKey(),
    ): Map<String, Any?> =
        mapOf(
            "requestKey" to requestKey,
            "noticeNumber" to number,
            "noticeRound" to round,
            "currentActiveBids" to currentActiveBids,
        )

    @Test
    fun `우회 ① — 자격증명이 없으면 401 이고 본문은 ErrorBody 다`() {
        val response =
            restTemplate.postForEntity(
                url("/api/bid-price-requests"),
                HttpEntity(validBody()),
                Map::class.java,
            ) as ResponseEntity<Map<String, Any?>>

        response.statusCode.value() shouldBe 401
        response.body?.get("code") shouldBe ErrorCode.UNAUTHENTICATED
    }

    @Test
    fun `없는 공고는 404 이고 경로 부재와 다른 코드다`() {
        val response = post(validBody())

        response.statusCode.value() shouldBe 404
        response.body?.get("code") shouldBe ErrorCode.NOTICE_NOT_FOUND
    }

    @Test
    fun `공고가 있으면 200 이고 판정·근거·고지를 낸다`() {
        notices.notice = bidPriceNotice(floorRate = publishedFloorRate("0.87745"))

        val response = post(validBody())

        response.statusCode.value() shouldBe 200
        val body = response.body ?: error("본문이 비었다")
        body["noticeNumber"] shouldBe "BP-1"
        body["noticeRound"] shouldBe "000"
        body["maxActiveBids"] shouldBe 10
        body["currentActiveBids"] shouldBe 0
        body["licenseVerdict"] shouldBe "ELIGIBLE"
        body["licenseValidity"] shouldBe "NOT_VERIFIED"
        body["publishedFloorRateFraction"] shouldBe "0.87745"
        body["floorRateGroundsState"] shouldBe "USABLE"
        body["bidPriceMenuState"] shouldBe "NOT_COMPUTED"
        body["confidenceState"] shouldBe "NOT_AVAILABLE"
        body["floorShortfallState"] shouldBe "NOT_COMPUTED"
        // **M15/15A — 이 경로는 계정 전용이 됐다.** 주체가 세션이고 세션에는 계정이 있으므로 알림함에
        // 적힌다. 앞 판의 「적지 않음 + `NO_ACCOUNT_SUBJECT`」(D-7C3B-9)는 자격 헤더 주체의 갈래였고,
        // 그 주체는 이제 이 경로에 401 이라 여기로 오지 않는다 — 갈래가 사라진 것이 아니라 **입구가
        // 닫혔다**. 사유 칸은 기록된 갈래에 서지 않는다(둘을 함께 읽는 화면을 만들지 않는다).
        body["inboxRecordState"] shouldBe "RECORDED_NEW"
        body["inboxRecordNotRecordedReason"] shouldBe null
    }

    /**
     * **개연 불가 게시 하한율은 wire 에 숫자로 나가지 않는다**(DEC-10 게이트 · D-7C2B-2). 순수
     * 조립 단언(`BidPriceRequestResponseTest`)과 따로 두는 이유는 이 값이 **직렬화를 지나**
     * 화면 근거 칸에 닿기 때문이다 — 칸은 남고(계약 키 집합) 값만 비어 나간다.
     */
    @Test
    fun `개연 불가 게시 하한율은 상태만 나가고 근거 칸은 비어 나간다`() {
        notices.notice = bidPriceNotice(floorRate = publishedFloorRate("1.00000"))

        val response = post(validBody())

        response.statusCode.value() shouldBe 200
        val body = response.body ?: error("본문이 비었다")
        body["floorRateGroundsState"] shouldBe "IMPLAUSIBLE"
        body.containsKey("publishedFloorRateFraction") shouldBe true
        body["publishedFloorRateFraction"] shouldBe null
        body["publishedFloorRateOrigin"] shouldBe "NOTICE_VALUE"
    }

    /**
     * 공고번호는 **정규화해서 찾는다**(`NoticeNumber` 가 그 규칙의 단일 출처) — 소문자·여분
     * 공백 표기로 같은 공고에 닿는다. 정규화를 빼면 같은 공고가 404 가 된다.
     */
    @Test
    fun `공고번호 표기 차이는 정규화가 흡수한다`() {
        notices.notice = bidPriceNotice(bidPriceNoticeId("BP-1"))

        post(validBody(number = "  bp-1  ")).statusCode.value() shouldBe 200
    }

    @Test
    fun `여력 상한이 없는 전략은 409 다 — fail-closed`() {
        strategyRepository.strategy = bidPriceStrategy(maxActiveBids = null)
        notices.notice = bidPriceNotice()

        val response = post(validBody())

        response.statusCode.value() shouldBe 409
        response.body?.get("code") shouldBe ErrorCode.MAX_ACTIVE_BIDS_NOT_CONFIGURED
    }

    @Test
    fun `currentActiveBids 가 음수면 400 이고 공고 조회보다 앞선다`() {
        // 공고를 설정하지 않았다 — 입력 형태가 먼저 거부되므로 404 가 아니라 400 이어야 한다.
        val response = post(validBody(currentActiveBids = -1))

        response.statusCode.value() shouldBe 400
        response.body?.get("code") shouldBe ErrorCode.INVALID_REQUEST
    }

    /**
     * D-6A3-19 와 같은 규율 — Jackson 의 조용한 강제 변환을 쓰지 않는다. 수를 공고번호로,
     * 문자열·소수를 여력 수로 받아들이면 값을 지어내는 것에 가깝다.
     */
    @ParameterizedTest
    @ValueSource(
        strings = [
            // **요청 키 축**(codex r3 R3) — null · 비문자열 · 공백 · 대문자 · 비정규형. **칸의 부재는
            // 이 목록에 없다**(H4): 키 없는 요청은 멱등 없이 **받는다**(200). 그 자리는
            // `BidWorksheetRestoreEndpointTest` 의 「요청 키 없이 보낸 평가」가 잰다.
            """{"requestKey":null,"noticeNumber":"BP-1","noticeRound":"000","currentActiveBids":0}""",
            """{"requestKey":7,"noticeNumber":"BP-1","noticeRound":"000","currentActiveBids":0}""",
            """{"requestKey":"   ","noticeNumber":"BP-1","noticeRound":"000","currentActiveBids":0}""",
            // 대문자 정규형(접지 않고 거부한다) · 자리 수 부족
            """{"requestKey":"3F2504E0-4F89-41D3-9A0C-0305E82C3301",""" + UUID_REJECT_TAIL,
            """{"requestKey":"3f2504e0-4f89-41d3-9a0c-0305e82c33",""" + UUID_REJECT_TAIL,
            """{"noticeRound":"000","currentActiveBids":0}""",
            """{"noticeNumber":null,"noticeRound":"000","currentActiveBids":0}""",
            """{"noticeNumber":123,"noticeRound":"000","currentActiveBids":0}""",
            """{"noticeNumber":"   ","noticeRound":"000","currentActiveBids":0}""",
            """{"noticeNumber":"BP-1","noticeRound":"1","currentActiveBids":0}""",
            """{"noticeNumber":"BP-1","noticeRound":"0001","currentActiveBids":0}""",
            """{"noticeNumber":"BP-1","noticeRound":"00a","currentActiveBids":0}""",
            """{"noticeNumber":"BP-1","noticeRound":"000","currentActiveBids":"0"}""",
            """{"noticeNumber":"BP-1","noticeRound":"000","currentActiveBids":1.7}""",
            """{"noticeNumber":"BP-1","noticeRound":"000"}""",
            """["BP-1","000",0]""",
            """{}""",
            "",
            "not-json",
        ],
    )
    fun `형식에 어긋난 본문은 전부 400 INVALID_REQUEST 다`(rawBody: String) {
        val response = postRaw(rawBody)

        response.statusCode.value() shouldBe 400
        response.body?.get("code") shouldBe ErrorCode.INVALID_REQUEST
    }

    @Test
    fun `제어 문자가 든 공고번호는 400 이다`() {
        val response = postRaw("""{"noticeNumber":"BP\u00001","noticeRound":"000","currentActiveBids":0}""")

        response.statusCode.value() shouldBe 400
        response.body?.get("code") shouldBe ErrorCode.INVALID_REQUEST
    }

    @Test
    fun `길이 상한을 넘는 공고번호는 400 이다`() {
        val long = "B".repeat(MAX_IDENTIFIER_LENGTH + 1)

        post(validBody(number = long)).statusCode.value() shouldBe 400
    }

    /**
     * **주장이 바뀐 자리다**(M17/17D). 같은 경로에 GET 이 생겼다 — 되살림이다. 그래서 「GET 은
     * 매핑되지 않았다」(405)는 더 이상 사실이 아니다. **바뀌지 않은 사실 둘**을 그대로 잰다:
     * 키 없는 GET 은 **400 이고 500 이 아니다** · 매핑이 없는 메서드는 여전히 **405** 다.
     *
     * 뒤 축을 DELETE 로 남기는 이유는 이 test 가 지키던 것이 「GET」이 아니라 **「매핑 밖 메서드가
     * 500 으로 새지 않는다」**였기 때문이다 — 그 축을 잃지 않는다.
     */
    @Test
    fun `키 없는 GET 은 400 이고 매핑 없는 메서드는 405 다`() {
        val keyless = exchangeWithoutBody(HttpMethod.GET)
        val unmapped = exchangeWithoutBody(HttpMethod.DELETE)

        keyless.statusCode.value() shouldBe 400
        keyless.body?.get("code") shouldBe ErrorCode.INVALID_REQUEST
        unmapped.statusCode.value() shouldBe 405
        unmapped.body?.get("code") shouldBe ErrorCode.METHOD_NOT_ALLOWED
    }

    @Suppress("UNCHECKED_CAST")
    private fun exchangeWithoutBody(method: HttpMethod): ResponseEntity<Map<String, Any?>> =
        restTemplate.exchange(
            url("/api/bid-price-requests"),
            method,
            HttpEntity<Void>(authorizedHeaders()),
            Map::class.java,
        ) as ResponseEntity<Map<String, Any?>>
}

/** 요청 키 거부 표본의 **뒤쪽 절반** — 그 꼴만 바꿔 가며 쓰고, 한 줄 한도(120) 안에 들게 가른다. */
private const val UUID_REJECT_TAIL = """"noticeNumber":"BP-1","noticeRound":"000","currentActiveBids":0}"""
