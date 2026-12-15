package bidvector.app.http

import bidvector.procurement.Notice
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.NoticeTitle
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.ResolvedBaseAmount
import bidvector.procurement.SourceEndpoint
import bidvector.qualification.LicenseVerdict
import bidvector.qualification.UncertainReason
import bidvector.sharedkernel.Currency
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.Provenance
import bidvector.sharedkernel.Resolution
import bidvector.sharedkernel.VatTreatment
import bidvector.strategy.OperatorStrategy
import bidvector.strategy.STRATEGY_POLICY
import bidvector.strategy.StrategyDraft
import bidvector.strategy.StrategyPolicyData
import bidvector.strategy.StrategyRevision
import bidvector.strategy.StrategyValidation
import bidvector.strategy.validate
import bidvector.workflow.suggestion.SuggestionOrder
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import java.net.URI
import java.time.Instant
import java.time.LocalDate

/**
 * `GET /api/suggestions` 의 HTTP 층 거동 — 카드 형태(평탄·위임)·면허 축 값·신선도 헤더·표시 상한·인증.
 * 감시 게이트는 실 구현(`NoticeWatchSubjectPort`)이라 전략의 감시 조건이 실제로 거른다. 실 DB 의
 * 전 편집 경로 거동은 `SuggestionProductionE2ETest` 가 잰다.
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
class SuggestionEndpointTest : HttpIntegrationTestBase() {
    @Autowired
    private lateinit var candidates: FakeSuggestionCandidates

    @Autowired
    private lateinit var licenseGate: FakeSuggestionLicenseGate

    @Autowired
    private lateinit var strategies: TestStrategyRepository

    private val deadline = Instant.parse("2026-11-01T05:00:00Z")
    private val paving = notice("PAVE-1", "도로 포장 공사")
    private val sewer = notice("SEWER-1", "하수관로 정비")
    private val paving2 = notice("PAVE-2", "보도 포장 보수")

    @BeforeEach
    fun resetFixture() {
        strategies.strategy = keywordStrategy(revision = 4)
        candidates.notices = emptyList()
        licenseGate.verdictFor = { LicenseVerdict.Uncertain(UncertainReason.OperatorLicensesNotDeclared) }
    }

    private fun keywordStrategy(
        revision: Int,
        candidateLimit: Int? = null,
    ): OperatorStrategy {
        val policy = STRATEGY_POLICY.resolve(LocalDate.now()) as Resolution.Resolved<StrategyPolicyData>
        val draft = StrategyDraft(requiredKeywordTerms = listOf("포장"), candidateLimit = candidateLimit)
        return (validate(draft, StrategyRevision(revision), policy) as StrategyValidation.Valid).strategy
    }

    /**
     * 금액을 실은 공고 — **D-23** 이 쓰는 표본이다. 기본 [notice] 는 금액이 없어 금액 정렬의 두
     * 방향이 같은 순서를 내고, 그러면 그 test 가 아무것도 가르지 못한다.
     */
    private fun noticeWorth(
        number: String,
        title: String,
        won: Long,
    ): Notice =
        Notice.collected(
            collectedOf(number, title).copy(
                baseAmount =
                    ResolvedBaseAmount.Direct.of(
                        won,
                        Currency.KRW,
                        VatTreatment.INCLUSIVE,
                        Provenance.Published(NoticeRound.of("000")),
                    ),
            ),
        )

    private fun notice(
        number: String,
        title: String,
    ): Notice = Notice.collected(collectedOf(number, title))

    private fun collectedOf(
        number: String,
        title: String,
    ): NoticeCollected {
        val id = NoticeId(NoticeNumber.of(number), NoticeRound.of("000"))
        val observation =
            RawNoticeObservation.of(
                mapOf(RawKey("bidNtceNo") to id.number.value, RawKey("bidNtceOrd") to id.round.value),
                SourceEndpoint.NOTICE_LIST,
                Instant.parse("2026-09-01T00:00:00Z"),
            )
        return NoticeCollected(
            id = id,
            businessCategory = null,
            baseAmount = null,
            estimatedAmount = null,
            allocatedBudget = null,
            floorRate = null,
            deadlineAt = deadline,
            openingScheduledAt = null,
            raw = observation,
            title = NoticeTitle.of(title),
        )
    }

    /**
     * **M15/15A — 이 경로는 계정 전용이다.** V28 이 전략을 계정 소유로 옮기면서 자격 헤더 경로
     * (계정을 내지 않는다)는 401 이고, 그래서 이 test 는 세션으로 두드린다. 재는 축은 그대로다.
     */
    private val session by lazy { SessionTestClient(restTemplate, ::url).signIn() }

    private fun authorizedHeaders(): HttpHeaders = session.headers()

    private fun get(query: String = ""): ResponseEntity<List<Map<String, Any?>>> =
        restTemplate.exchange(
            URI.create(url("/api/suggestions$query")),
            HttpMethod.GET,
            HttpEntity<Void>(authorizedHeaders()),
            List::class.java,
        ) as ResponseEntity<List<Map<String, Any?>>>

    @Test
    fun `자격증명이 없으면 401 이고 본문은 ErrorBody 다`() {
        val response =
            restTemplate.getForEntity(url("/api/suggestions"), Map::class.java) as ResponseEntity<Map<String, Any?>>

        response.statusCode.value() shouldBe 401
        response.body?.get("code") shouldBe ErrorCode.UNAUTHENTICATED
    }

    private fun getError(query: String): ResponseEntity<Map<String, Any?>> =
        restTemplate.exchange(
            URI.create(url("/api/suggestions$query")),
            HttpMethod.GET,
            HttpEntity<Void>(authorizedHeaders()),
            Map::class.java,
        ) as ResponseEntity<Map<String, Any?>>

    /** **M18/18C D-13** — 모르는 정렬 값을 기본으로 접지 않는다. */
    @Test
    fun `sort 가 어휘 밖이면 400 이고 어느 입력이 틀렸는지 싣지 않는다`() {
        candidates.notices = listOf(paving)

        val response = getError("?sort=BASE_AMOUNT")

        response.statusCode.value() shouldBe 400
        response.body?.get("code") shouldBe ErrorCode.INVALID_REQUEST
        response.body?.get("message").toString() shouldNotContain "sort"
    }

    /** **M18/18C D-13** — 같은 매개변수를 되풀이하면 조용히 합치지 않고 거부한다. */
    @Test
    fun `sort 를 두 번 보내면 400 이다`() {
        candidates.notices = listOf(paving)

        val response = getError("?sort=BASE_AMOUNT_DESC&sort=BASE_AMOUNT_ASC")

        response.statusCode.value() shouldBe 400
        response.body?.get("code") shouldBe ErrorCode.INVALID_REQUEST
    }

    /** 어휘 안 값은 200 이고, 값이 없으면 기본 갈래로 돈다(둘 다 같은 건수를 낸다 — 정렬은 거르지 않는다). */
    @Test
    fun `sort 를 주지 않아도 주어도 200 이고 건수가 같다`() {
        candidates.notices = listOf(paving, sewer)

        val withoutSort = get()
        val withSort = get("?sort=${SuggestionOrder.BASE_AMOUNT_DESC.name}")

        withoutSort.statusCode.value() shouldBe 200
        withSort.statusCode.value() shouldBe 200
        withSort.headers.getFirst(TOTAL_COUNT_HEADER) shouldBe withoutSort.headers.getFirst(TOTAL_COUNT_HEADER)
        withSort.body?.size shouldBe withoutSort.body?.size
    }

    /**
     * **M18/18C D-23** — 읽은 `sort` 가 **use case 까지 닿는가**(값 slice 의 「그 값이 wire 에
     * 닿는가」 축). 앞 판의 끝점 test 는 400 두 갈래와 「건수가 같다」만 단언해서, 컨트롤러가 값을
     * 읽고 검증한 뒤 **늘 기본 순서를 넘기게** 바꿔도 전부 초록이었다(verifier M14) — 이 slice 가
     * 새로 연 표면이 운반 단계에서 조용히 무력해질 수 있었다.
     *
     * 금액이 **다른** 두 건을 세우고 금액 정렬의 두 방향에서 **첫 카드가 갈리는지**를 본다. 두 방향의
     * 첫 카드를 각각 못박고 **서로 다름**까지 단언해, 「어느 방향이든 같은 답」이 우연히 맞는 판을
     * 막는다.
     *
     * **기본 갈래는 이 test 가 재지 않는다**(cr 뒤 vr 장부 — 앞 판의 설명은 잰다고 적었다). 표본
     * 둘에서는 기본 순서(마감 → 번호 → 차수)가 금액 작은 순과 같은 열을 내어 그 축을 가르지
     * 못한다. 기본 갈래가 **다시 정렬되지 않는다**는 것은 use case test 가 원천 순서로 잰다.
     */
    @Test
    fun `sort 가 use case 에 닿는다 — 금액 두 방향의 첫 카드가 갈린다`() {
        val cheap = noticeWorth("PAVE-CHEAP", "도로 포장 공사 소규모", 100_000_000L)
        val dear = noticeWorth("PAVE-DEAR", "도로 포장 공사 대규모", 900_000_000L)
        candidates.notices = listOf(cheap, dear)

        fun firstNumber(query: String): String? =
            get(query).let { response ->
                response.statusCode.value() shouldBe 200
                response.body?.firstOrNull()?.get("noticeNumber") as String?
            }

        val descFirst = firstNumber("?sort=${SuggestionOrder.BASE_AMOUNT_DESC.name}")
        val ascFirst = firstNumber("?sort=${SuggestionOrder.BASE_AMOUNT_ASC.name}")

        descFirst shouldBe dear.id.number.value
        ascFirst shouldBe cheap.id.number.value
        descFirst shouldNotBe ascFirst
    }

    @Test
    fun `감시를 통과한 공고만 평탄한 카드로 내고 신선도 헤더를 싣는다`() {
        candidates.notices = listOf(paving, sewer)

        val response = get()

        response.statusCode.value() shouldBe 200
        response.headers.getFirst(STRATEGY_REVISION_HEADER) shouldBe "4"
        response.headers.getFirst(COMPUTED_AT_HEADER) shouldBe "2026-09-19T00:00:00Z"
        response.headers.getFirst(TOTAL_COUNT_HEADER) shouldBe "1"
        response.headers.getFirst(RESULT_STATE_HEADER) shouldBe "MATCHED"
        val row = response.body?.single() ?: error("본문이 비었다")
        // 위임한 카드 속성이 **최상위**에 평탄하게 나온다 — 요약을 품은 중첩 키가 없다.
        row.keys shouldBe SUGGESTED_NOTICE_KEYS
        // 사실 칸의 집합이 **이 카드의 키 전수 안에** 있다(계약 D-16 ⓑ). 두 목록은 서로 다른
        // 손 목록이고, 이 포함이 둘을 잇는다 — 한쪽에만 칸을 더하면 여기서 붉는다.
        withClue("사실 칸이 이 카드의 키 전수에서 빠졌다") {
            NoticeFactsSample.FACT_FIELDS - row.keys shouldBe emptySet()
        }
        row["noticeNumber"] shouldBe "PAVE-1"
        row["title"] shouldBe "도로 포장 공사"
        row["deadlineAt"] shouldBe deadline.toString()
        row["licenseVerdict"] shouldBe "UNCERTAIN"
        row["licenseUncertainReason"] shouldBe "OPERATOR_LICENSES_NOT_DECLARED"
        // M7/7C ② `D-7C2-11` — 미판정 축이 **셋**이 됐다. 같은 이름의 사본 셋을
        // `workflow.evaluation` 단일 출처로 합치면서 `QUAL_10_PERFORMANCE` 가 들어온다. 이 카드가
        // 그 축을 빠뜨리면 면허만 판정된 제안이 **수행실적까지 판정된 것처럼** 읽힌다. 이 줄이
        // 고의로 손 목록인 이유는 구현과 같은 출처에서 뽑으면 어휘가 바뀌어도 늘 초록이기 때문이다.
        row["unjudgedAxes"] shouldBe
            listOf("QUAL_08_REGION", "QUAL_10_PERFORMANCE", "QUAL_11_CONSTRUCTION_CAPACITY")
    }

    /**
     * **제안 카드도 사실 여섯 칸을 값으로 싣는다**(M18/18D D-40 · verifier H-1). 그 카드는 공고 요약
     * 응답에 위임하므로 이 단언과 `NoticeFactsCardValueTest` 가 **같은 구간의 두 끝**을 잡는다 — 여기는
     * HTTP 본문이고 거기는 매핑 함수다. 기대값은 표본에서 오고 칸마다 다르다(뒤바뀜도 붉는다).
     */
    @Test
    fun `제안 카드가 공고 사실 여섯 칸의 값을 그대로 싣는다`() {
        candidates.notices =
            listOf(
                NoticeFactsSample.notice(
                    "PAVE-FACTS",
                    NoticeFactsSample.observedFacts,
                    deadlineAt = deadline,
                ),
            )

        val card = get().body?.single() ?: error("본문이 비었다")

        val expected = NoticeFactsSample.observedFactsBody
        withClue("기대값 표의 키가 사실 칸의 집합과 다르다 — 칸이 늘었으면 값도 적는다") {
            expected.keys shouldBe NoticeFactsSample.FACT_FIELDS
        }
        for ((field, value) in expected) {
            withClue(field) { card[field] shouldBe value }
        }
    }

    @Test
    fun `면허 충족이면 미결 사유 키는 남고 값은 null 이다`() {
        candidates.notices = listOf(paving)
        licenseGate.verdictFor = { LicenseVerdict.Eligible(emptySet()) }

        val row = get().body?.single() ?: error("본문이 비었다")

        row["licenseVerdict"] shouldBe "ELIGIBLE"
        row.containsKey("licenseUncertainReason") shouldBe true
        row["licenseUncertainReason"] shouldBe null
    }

    @Test
    fun `표시 상한은 전략 값이고 총수 헤더는 자르기 전 건수다`() {
        strategies.strategy = keywordStrategy(revision = 5, candidateLimit = 1)
        candidates.notices = listOf(sewer, paving, paving2)

        val response = get()

        response.body?.map { it["noticeNumber"] } shouldBe listOf("PAVE-1")
        response.headers.getFirst(TOTAL_COUNT_HEADER) shouldBe "2"
    }

    @Test
    fun `저장 뒤 조회는 새 전략으로 계산된다 — 옛 결과가 보이지 않는다`() {
        candidates.notices = listOf(paving, sewer)
        get().body?.map { it["noticeNumber"] } shouldBe listOf("PAVE-1")

        val policy = STRATEGY_POLICY.resolve(LocalDate.now()) as Resolution.Resolved<StrategyPolicyData>
        val sewerDraft = StrategyDraft(requiredKeywordTerms = listOf("하수"))
        strategies.strategy = (validate(sewerDraft, StrategyRevision(6), policy) as StrategyValidation.Valid).strategy

        val after = get()
        after.headers.getFirst(STRATEGY_REVISION_HEADER) shouldBe "6"
        after.body?.map { it["noticeNumber"] } shouldBe listOf("SEWER-1")
    }

    @Test
    fun `빈 결과의 뜻이 헤더로 갈린다`() {
        get().headers.getFirst(RESULT_STATE_HEADER) shouldBe "NO_OPEN_NOTICES"

        candidates.notices = listOf(sewer)
        get().headers.getFirst(RESULT_STATE_HEADER) shouldBe "NO_MATCH"

        strategies.strategy = keywordStrategyWithoutWatch()
        get().headers.getFirst(RESULT_STATE_HEADER) shouldBe "WATCH_NOT_CONFIGURED"
    }

    private fun keywordStrategyWithoutWatch(): OperatorStrategy {
        val policy = STRATEGY_POLICY.resolve(LocalDate.now()) as Resolution.Resolved<StrategyPolicyData>
        return (validate(StrategyDraft(), StrategyRevision(2), policy) as StrategyValidation.Valid).strategy
    }

    /**
     * **M18/18C D-13 — 주장이 바뀌었다.** 앞 판은 「질의를 읽지 않으므로 틀린 이스케이프도 거동을
     * 바꾸지 않는다」였다. 이제 이 경로는 `sort` 하나를 **핸들러 안에서** 읽으므로 그 전제가 깨졌다 —
     * 표본은 그대로 두고 주장을 바꾼다.
     *
     * 갈라지는 자리 둘: **계약 밖 이름**은 여전히 판정 대상이 아니고(200 · 되풀이 거부도 계약이 든
     * 이름만 본다), **읽기 자체가 깨지는 입력**은 전역 폴백(500)이 아니라 요청 거부(400)로 간다.
     * 서블릿 컨테이너가 질의 **전체**를 한 번에 해석하므로 깨진 이스케이프가 계약 밖 이름에 있어도
     * 읽기가 깨진다 — 그래서 `foo=%G1` 이 400 이다(`readDeclaredValues` KDoc).
     */
    @Test
    fun `계약 밖 매개변수는 거동을 바꾸지 않고 틀린 이스케이프는 400 이다`() {
        candidates.notices = listOf(paving)

        get("?candidateLimit=999").body?.size shouldBe 1
        // M15/15A — 제안은 계정 전용 뿌리다. 같은 세션으로 두드려야 자격 축(401)과 섞이지 않는다.
        rawGet(
            port,
            "/api/suggestions?foo=%G1",
            credential = null,
            sessionCookie = session.cookieValue(),
        ).status shouldBe
            400
    }

    /**
     * **cr r1 LOW-2** — 400 을 내는 `@ExceptionHandler` 목록이 [InvalidRequestShape] 의 봉인된 하위
     * 타입 **전부**를 든다.
     *
     * 새 표면이 그 interface 만 잇고 목록에 들지 않으면 [ErrorMapping] 은 400 `INVALID_REQUEST` 를
     * 내는데 Spring 은 fallback 으로 보내 **500** 을 낸다 — 본문의 코드는 `INVALID_REQUEST` 인데
     * 상태 코드가 500 인 조용한 어긋남이다. 18C 가 매핑표를 타입 축으로 옮겨 그 축은 자동으로
     * 자라지만 반대쪽 목록은 손으로만 자라므로, 그 둘의 **집합 등식**을 여기서 잠근다(한쪽은
     * 봉인되어 전수가 공짜다). 이 test 가 제안 목록의 test 에 사는 이유는 그 사각을 **닿을 수 있게
     * 만든 표면이 여기**이기 때문이다.
     *
     * **그 400 처리기 하나만 본다**(cr r2 LOW-c). 앞 판은 처리기 메서드 **전부**의 annotation 값을
     * 합집합으로 모아, 하위 타입을 404 목록으로 **옮기는** 변이에서 초록이었다(리뷰가 실측했다 —
     * 등식은 초록이고 거동만 `400` 대신 `404` 를 냈다). 이름·KDoc 이 「400 처리기 목록」이라 적는데
     * 술어가 「어느 처리기든」이면 그 둘이 다른 것을 말한다. 메서드 하나로 좁히면 셋이 한 뜻이 되고
     * 옮기는 변이도 붉는다.
     */
    @Test
    fun `400 처리기 목록이 InvalidRequestShape 의 봉인된 하위 타입 전부를 든다`() {
        val sealedSubtypes: Set<Class<*>> = InvalidRequestShape::class.sealedSubclasses.map { it.java }.toSet()
        val badRequest =
            GlobalErrorHandler::class.java.methods.single { it.name == BAD_REQUEST_HANDLER }
        val handled: Set<Class<*>> =
            badRequest
                .getAnnotation(ExceptionHandler::class.java)
                .value
                .map { it.java }
                .toSet()

        sealedSubtypes.shouldNotBeEmpty()
        handled.shouldNotBeEmpty()
        (sealedSubtypes - handled) shouldBe emptySet<Class<*>>()
        handled.filter { InvalidRequestShape::class.java.isAssignableFrom(it) }.toSet() shouldBe sealedSubtypes
    }
}

/**
 * 400 `INVALID_REQUEST` 를 내는 처리기 메서드의 이름 — 등식이 **그 하나**만 보게 하는 자리(cr r2 LOW-c).
 * 그 메서드가 사라지거나 이름이 바뀌면 `single` 이 그 자리에서 터진다(합집합으로 흘려보내지 않는다).
 */
private const val BAD_REQUEST_HANDLER = "badRequest"

/**
 * 제안 카드의 키 전수 — 요약 18 + 면허 축 3. **고의로 손 목록**이다(같은 파일의 미판정 축 줄과 같은
 * 사유 — 구현과 같은 출처에서 뽑으면 칸이 바뀌어도 늘 초록이다). M18/18D 가 공고 사실 다섯과 관측
 * 갈래 하나를 더했다.
 */
private val SUGGESTED_NOTICE_KEYS =
    setOf(
        "noticeNumber",
        "noticeRound",
        "status",
        "title",
        "demandAgencyName",
        "noticeAgencyName",
        "baseAmountWon",
        "baseAmountCurrency",
        "baseAmountBasis",
        "baseAmountVatTreatment",
        "baseAmountProvenance",
        "deadlineAt",
        "constructionSiteRegion",
        "awardMethodName",
        "briefingAt",
        "briefingPlace",
        "noticeDetailUrl",
        "noticeFactsState",
        "licenseVerdict",
        "licenseUncertainReason",
        "unjudgedAxes",
    )
