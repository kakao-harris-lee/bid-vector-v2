package bidvector.app.http

import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

/**
 * 평가·되살림 HTTP test 의 **공용 조립**(M17/17D r4). 두 test class 가 같은 문맥·같은 이중체·같은
 * 평가 한 걸음을 쓰므로, 그 조립을 복사하지 않고 여기 한 자리에 둔다 — 복사하면 중복 래칫이 먼저
 * 걸리고, 더 중요하게는 이중체를 비우는 자리(`signIn`)가 두 판으로 갈린다.
 *
 * 자기 축의 보조(되살림 경로 조립 · 제안값 읽기 · 건 담기)는 **각 class 가** 든다.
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
abstract class BidPriceEvaluationHarness : HttpIntegrationTestBase() {
    @Autowired
    protected lateinit var access: InMemoryBrowserAccessTransaction

    @Autowired
    protected lateinit var notices: MutableNoticeByIdPort

    @Autowired
    protected lateinit var judgements: MutableLicenseJudgementPort

    @Autowired
    protected lateinit var strategyRepository: TestStrategyRepository

    @Autowired
    protected lateinit var snapshots: InMemoryEvaluationSnapshotStore

    /**
     * 알림함 이중체 — `record()` 호출마다 한 줄 쌓이므로 **평가가 몇 번 돌았는지**를 센다. 응답만
     * 보면 둘째 평가가 돌고 결과를 버린 판과 가르지 못한다(그 응답은 적힌 행에서 조립되니 같다).
     */
    @Autowired
    protected lateinit var inbox: InMemoryNotificationInbox

    @Autowired
    protected lateinit var deadlines: MovableNoticeDeadlines

    @Autowired
    protected lateinit var clock: FixedClock

    internal lateinit var session: SessionTestClient

    @BeforeEach
    fun signIn() {
        access.reset()
        deadlines.reset()
        snapshots.clear()
        inbox.reset()
        strategyRepository.strategy = bidPriceStrategy()
        strategyRepository.loadFailure = null
        notices.notice = null
        judgements.judgement = licenseJudgementFixture()
        session = SessionTestClient(restTemplate, ::url).signIn()
    }

    /**
     * 평가 한 걸음. **공고를 이 자리에서 심는다** — 이중체는 요청의 공고 id 로 답하므로, 한 번 심어
     * 둔 공고로 다른 키를 평가하면 404 다(처음 판이 그렇게 실패했다).
     */
    protected fun evaluate(
        noticeNumber: String,
        extra: String = "",
        requestKey: String? = nextEvaluationRequestKey(),
    ): String {
        notices.notice =
            bidPriceNotice(
                id = bidPriceNoticeId(noticeNumber),
                floorRate = publishedFloorRate("0.87745"),
            )
        // 키가 `null` 이면 **칸 자체를 보내지 않는다** — H4 가 가르는 것은 칸의 부재이고,
        // `"requestKey":null` 은 여전히 400 이다(`BidPriceRequestEndpointTest` 의 400 목록).
        val keyField = requestKey?.let { """"requestKey":"$it",""" } ?: ""
        val response =
            session.post(
                AccountScopedRoutes.BID_PRICE_REQUESTS,
                """
                {$keyField"noticeNumber":"$noticeNumber",
                 "noticeRound":"000","currentActiveBids":0$extra}
                """.trimIndent(),
            )
        check(response.statusCode.value() == OK) { "평가 실패: ${response.statusCode} ${response.body}" }
        return response.body.orEmpty()
    }

    protected companion object {
        const val OK = 200
        const val BAD_REQUEST = 400
        const val NOT_FOUND = 404

        /** 두 쓰임을 한 정규식이 든다 — 지우기(`replace`)와 값 뽑기(`groupValues[1]`). */
        val CORRELATION_ID = Regex(",?\"correlationId\":\"([^\"]*)\"")
    }
}
