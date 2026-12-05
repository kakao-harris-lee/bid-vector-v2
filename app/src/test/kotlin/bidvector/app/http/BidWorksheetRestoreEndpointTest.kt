package bidvector.app.http

import bidvector.bidding.BidStateTag
import bidvector.bidding.occupiesBidCapacity
import bidvector.workflow.event.CorrelationId
import io.kotest.assertions.withClue
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

/**
 * **되살림 다섯의 HTTP 거동**(M17/17D ① ② ③ ④) — 세션으로 실제로 부른다.
 *
 * 이 자리가 재는 것은 「운반 층이 사실을 어떤 상태 코드·본문으로 옮기는가」다. 실 질의의 계정
 * 술어는 실 PostgreSQL 쪽(`BidWorksheetReadTest`·`JdbcEvaluationSnapshotStoreTest`)이 따로 잰다 —
 * 이 조립의 이중체는 계정 필터를 스스로 지므로 **주체가 전달되는가**까지만 선다.
 *
 * 축 다섯.
 *  ① **평가 전에는 404** 이고 그 코드가 경로 부재·공고 부재와 **다르다**(운영자가 할 일이 다르다).
 *  ② **적은 평가가 되읽힌다** — 같은 키로 GET 한 본문이 POST 가 낸 본문과 **적재 결과 둘만** 다르다.
 *  ③ **요청 본문이 스냅샷을 지어낼 수 없다**(우회 5) — 스냅샷 어휘를 담은 본문을 보내도 적힌
 *    스냅샷이 깨끗한 본문의 것과 같다.
 *  ④ **초안·기록이 되읽힌다** — POST 로 담고 GET 으로 읽는 한 바퀴.
 *  ⑤ **제안값은 서버가 센다** — 담기만 한 건은 여력을 차지하지 않고, 초안을 담으면 차지한다.
 *  ⑥ **실투찰만 센다** — 페이퍼 건의 초안은 같은 걸음에서도 그 수를 늘리지 않는다.
 *  ⑦ **적힌 행이 요청 문맥의 값을 든다** — 평가 시각은 문맥의 시계, 판 번호는 포트가 낸 수다
 *    (둘 다 wire 에 닿지 않아 ② 의 등식이 지나가지 못하는 축이다).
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
class BidWorksheetRestoreEndpointTest : HttpIntegrationTestBase() {
    @Autowired
    private lateinit var access: InMemoryBrowserAccessTransaction

    @Autowired
    private lateinit var notices: MutableNoticeByIdPort

    @Autowired
    private lateinit var judgements: MutableLicenseJudgementPort

    @Autowired
    private lateinit var strategyRepository: TestStrategyRepository

    @Autowired
    private lateinit var snapshots: InMemoryEvaluationSnapshotStore

    /**
     * 알림함 이중체 — `record()` 호출마다 한 줄 쌓이므로 **평가가 몇 번 돌았는지**를 센다. 응답만
     * 보면 둘째 평가가 돌고 결과를 버린 판과 가르지 못한다(그 응답은 적힌 행에서 조립되니 같다).
     */
    @Autowired
    private lateinit var inbox: InMemoryNotificationInbox

    @Autowired
    private lateinit var deadlines: MovableNoticeDeadlines

    @Autowired
    private lateinit var clock: FixedClock

    private lateinit var session: SessionTestClient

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

    @Test
    fun `평가하지 않은 공고의 되살림은 404 이고 코드가 공고 부재와 다르다`() {
        val response = session.get(restorePath("17D-REST-1"))

        response.statusCode.value() shouldBe NOT_FOUND
        response.body.orEmpty() shouldContain ErrorCode.EVALUATION_SNAPSHOT_NOT_FOUND
        response.body.orEmpty() shouldNotContain ErrorCode.NOTICE_NOT_FOUND
    }

    @Test
    fun `적은 평가는 같은 키로 되읽히고 적재 결과 둘만 다르다`() {
        val live = evaluate("BP-1")

        val restored = session.get(restorePath("BP-1"))

        restored.statusCode.value() shouldBe OK
        // **본문 전수 등식**이다 — 칸 이름을 적으면 새 칸이 이 자리를 지나지 않는다. 적재 결과
        // 군(`snapshotRecordState`·`snapshotNotRecordedReason`)만 떼고 비교한다: 그 둘은 이
        // **요청**의 사실이고 복원 응답에서는 늘 「적혔다」다.
        withoutSnapshotFields(restored.body.orEmpty()) shouldBe withoutSnapshotFields(live)
        restored.body.orEmpty() shouldContain """"snapshotRecordState":"RECORDED""""
    }

    /**
     * 우회 5 — **요청이 스냅샷 값을 실어 와 「그때 이랬다」를 지어낼 수 없다.** 본문은 `JsonNode`
     * 라 알려진 키 밖은 **거부되지 않고 무시된다**(걸음 2 실측, D-17D-19) — 그래서 방어는
     * 「400 을 낸다」가 아니라 **「그 값이 스냅샷에 닿는 길이 없다」**다. 그 사실을 거동으로 잰다:
     * 스냅샷 어휘를 담은 본문과 깨끗한 본문이 **같은 스냅샷**을 남긴다.
     */
    @Test
    fun `요청 본문에 스냅샷 어휘를 실어도 적힌 스냅샷이 달라지지 않는다`() {
        val clean = evaluate("BP-CLEAN")
        val forged =
            evaluate(
                "BP-FORGED",
                extra =
                    ""","verdict":"BID","outcome":"REACHED","evaluatedAt":"1999-01-01T00:00:00Z"""" +
                        ""","baseAmountWon":999999999,"publishedFloorRateFraction":"0.10000"""" +
                        ""","licenseVerdict":"ELIGIBLE","snapshotRecordState":"NOT_RECORDED"""",
            )

        // 두 요청이 다른 것은 **공고 번호와 상관 ID** 둘이다(후자는 요청마다 서버가 새로 짓는다).
        // 그 둘을 맞추면 남는 차이는 **본문이 만든 차이**뿐이다 — 하나라도 있으면 이 등식이 깨진다.
        withoutCorrelationId(forged.replace("BP-FORGED", "BP-CLEAN")) shouldBe withoutCorrelationId(clean)
        // 등식이 공허하지 않다 — 비교 대상이 실제로 평가 응답이다.
        clean shouldContain "\"outcome\":\"REACHED\""
    }

    /**
     * **상관 ID 는 서버가 짓는다 — 본문이 정하지 못한다**(R-2 · vr r1 F-11). 이 사실 위에
     * `AlreadyStored` → `RECORDED` 의 전제가 서 있다: 같은 키·**다른 본문**이면 그 행은 이번 평가가
     * 아니므로 「적혔다」가 거짓이 된다. 오늘 그 상태는 **도달 불가**이고(키의 한쪽을 요청이 정할
     * 길이 없다) 이 자리가 그 전제가 깨지는 순간을 알린다.
     *
     * ③ 의 등식은 이 축을 **보지 못한다** — 비교가 상관 ID 칸을 양쪽에서 지우기 때문이다.
     *
     * **알려진 제한(vr r2-F3)**: 이 술어는 키 이름 `correlationId` 한 낱말에 걸려 있다. 상관 ID 를
     * **다른 이름이나 헤더로** 싣게 되는 변경은 여기서 울리지 않는다. 그 변경은 요청 어휘를 넓히는
     * 자리(계약 파일 `openapi/`)를 지나야 하고 거기서 걸러야 한다 — 오늘은 그런 자리가 없다(알려진
     * 키 밖은 무시되고 헤더로 상관 ID 를 받는 경로가 0 이다).
     */
    @Test
    fun `요청 본문이 실은 상관 ID 가 응답에 나오지 않는다`() {
        val body = evaluate("BP-FORGED-CORR", extra = ""","correlationId":"forged-corr-17d"""")

        body shouldNotContain "forged-corr-17d"
        withClue("응답에 그 칸 자체가 없으면 이 단언은 공허하다") { body shouldContain "\"correlationId\"" }
    }

    @Test
    fun `담아 둔 초안과 적어 둔 기록이 되읽힌다`() {
        val caseId = openCase("17D-REST-DRAFT")
        session
            .post(
                "${AccountScopedRoutes.BID_CASES}/$caseId/draft",
                """{"amountWon":980000000,"vatTreatment":"INCLUSIVE","presentedAt":"2026-12-01T00:00:00Z"}""",
            ).statusCode
            .value() shouldBe OK

        val draft = session.get("${AccountScopedRoutes.BID_CASES}/$caseId/draft")

        draft.statusCode.value() shouldBe OK
        draft.body.orEmpty() shouldContain """"amountWon":980000000"""
        draft.body.orEmpty() shouldContain """"amountVatTreatment":"INCLUSIVE""""
        // 공고 스냅샷은 **서버가 뜬 것**이다 — 요청에 그 자리가 없고 응답이 그 사실을 들고 온다.
        draft.body.orEmpty() shouldContain """"snapshotNoticeRevision":1"""

        session
            .post(
                "${AccountScopedRoutes.BID_CASES}/$caseId/record",
                """{"amountWon":975000000,"vatTreatment":"EXCLUSIVE","submittedAt":"2026-12-01T01:00:00Z",""" +
                    """"drawNumbers":[3,11],"memo":"현장 확인 완료"}""",
            ).statusCode
            .value() shouldBe OK

        val record = session.get("${AccountScopedRoutes.BID_CASES}/$caseId/record")

        record.statusCode.value() shouldBe OK
        record.body.orEmpty() shouldContain """"amountWon":975000000"""
        record.body.orEmpty() shouldContain """"drawNumbers":[3,11]"""
        record.body.orEmpty() shouldContain """"memo":"현장 확인 완료""""
    }

    /** 아직 담지 않은 자리와 없는 건이 **같은 404** 다 — 존재 여부가 새지 않는다. */
    @Test
    fun `초안을 담지 않은 건과 없는 건이 같은 404 다`() {
        val caseId = openCase("17D-REST-EMPTY")

        val notDrafted = session.get("${AccountScopedRoutes.BID_CASES}/$caseId/draft")
        val noSuchCase = session.get("${AccountScopedRoutes.BID_CASES}/999999/draft")

        notDrafted.statusCode.value() shouldBe NOT_FOUND
        noSuchCase.statusCode.value() shouldBe NOT_FOUND
        // **상관 ID 는 요청마다 다르다** — 그 칸을 뺀 나머지가 같아야 「존재 여부가 새지 않는다」다.
        // 뺀 자리를 정규식으로 두면 그 칸이 사라져도 이 단언이 조용히 지나므로, 칸이 있다는 것을
        // 먼저 센다(두 본문 모두 자기 상관 ID 를 싣는다).
        for (body in listOf(notDrafted, noSuchCase)) {
            body.body.orEmpty() shouldContain "\"correlationId\""
        }
        withoutCorrelationId(notDrafted.body.orEmpty()) shouldBe withoutCorrelationId(noSuchCase.body.orEmpty())
    }

    /**
     * **증분으로 잰다.** 이 조립의 건 저장소는 Spring 문맥과 함께 형제 test 들이 공유하고, 그들이
     * 같은 계정에 실투찰 건을 남긴다 — 절대값을 적으면 이 test 가 남의 건을 세고 형제의 실행 순서에
     * 따라 답이 바뀐다(처음 판이 `0` 을 기대했고 실측은 `1` 이었다). 증분은 그 전건과 무관하다.
     */
    @Test
    fun `진행 중 투찰 건수는 초안을 담은 뒤에 늘어난다`() {
        // **열기 전**을 먼저 재 둔다 — 그래야 「담기만 한 건은 수를 늘리지 않는다」가 단언이 된다.
        val beforeOpen = suggestion()
        val caseId = openCase("17D-REST-COUNT")

        withClue("담기만 한 건은 **투찰 결정 전**이라 여력을 차지하지 않는다") {
            suggestion() shouldBe beforeOpen
        }

        session.post(
            "${AccountScopedRoutes.BID_CASES}/$caseId/draft",
            """{"amountWon":1000000,"vatTreatment":"INCLUSIVE","presentedAt":"2026-12-01T00:00:00Z"}""",
        )

        suggestion() shouldBe beforeOpen + 1
    }

    /**
     * **제안값과 입찰함 목록은 같은 기준으로 센다**(codex r4 M1). 목록 GET 은 **마감 판정을 먼저
     * 적용한 뒤** 상태를 세는데(`BidCaseWorkflow.list`), 제안값이 저장된 상태를 바로 세면 마감이 막
     * 지난 건 하나에서 둘이 갈린다 — 워크시트는 두 GET 을 **병렬로** 시작하므로 같은 화면이 「입찰함
     * 에서는 마감, 선언값에서는 진행 중」을 함께 보인다.
     *
     * **순서가 측정이다.** 마감을 옮긴 뒤 제안값을 **먼저** 묻는다 — 목록을 먼저 물으면 그 호출이
     * 판정을 적용해 버려서 저장된 상태를 바로 세는 판도 초록이 된다(그 순서로는 결함이 보이지 않는다).
     */
    @Test
    fun `제안값은 입찰함 목록과 같은 기준으로 센다 — 마감 판정 뒤의 수다`() {
        draftOn(openCase("17D-REST-DEADLINE"))
        val occupyingBefore = occupyingInList()
        withClue("비공허 — 여력을 차지하는 건이 없으면 이 test 가 아무것도 재지 않는다") {
            occupyingBefore shouldBeGreaterThan 0
        }
        withClue("양성 대조 — 마감 전에는 두 수가 같다") { suggestion() shouldBe occupyingBefore }

        deadlines.set(clock.now().minusSeconds(1))

        val suggestedAfter = suggestion()
        val occupyingAfter = occupyingInList()
        withClue("마감 판정이 실제로 건을 옮겼다 — 이 비교가 공허하지 않다") {
            occupyingAfter shouldBeLessThan occupyingBefore
        }
        withClue("제안값이 목록과 다른 기준으로 센다") { suggestedAfter shouldBe occupyingAfter }
    }

    /**
     * **실투찰만 센다**(vr r1 F-3). 페이퍼 건은 연습이고 여력을 차지하지 않는다 — §6.1 이 두 종류를
     * 같은 목록에 섞지 않는 규율이 계수에도 걸린다. 이 단언이 없던 판에서는 계수에 PAPER 를 더하는
     * 변이(M7b)가 초록이었고, 그러면 섞인 수가 **미리 채운 칸을 통해 선언으로 나가** `CAPACITY_HOLD`
     * 판정이 움직인다.
     *
     * **양성 대조를 같은 test 에 둔다** — 같은 걸음이 실투찰 건에서는 수를 늘린다는 사실 없이는
     * 「늘지 않았다」가 「초안 담기가 실패했다」와 구별되지 않는다.
     */
    @Test
    fun `페이퍼 건의 초안은 진행 중 투찰 건수를 늘리지 않는다`() {
        val before = suggestion()

        draftOn(openCase("17D-REST-PAPER", bidKind = "PAPER"))
        withClue("페이퍼 건이 여력을 차지했다") { suggestion() shouldBe before }

        draftOn(openCase("17D-REST-PAPER-CONTROL"))
        withClue("양성 대조 — 같은 걸음이 실투찰 건에서는 수를 늘린다") { suggestion() shouldBe before + 1 }
    }

    /**
     * **얼린 평가 시각이 시계에서 온다**(vr r1 F-4). 변이 M11(`Instant.EPOCH`)은 거동 0 이라
     * 초록이었다 — 복원 정렬이 `id DESC` 로 같은 답을 내므로 **데이터 축만** 미측정으로 남았다.
     * 문맥의 시계 bean 과 적힌 칸을 맞댄다: 묶음이 읽은 값이든 컨트롤러가 넘긴 값이든 어느 쪽이
     * 어긋나도 이 한 바퀴가 붉는다(리터럴을 베껴 적지 않으므로 시계를 옮기면 함께 움직인다).
     */
    @Test
    fun `적힌 행이 문맥의 시계 값과 공고의 판 번호를 든다`() {
        notices.revisionNumber = 9L
        evaluate("17D-REST-CLOCK")
        val stored = snapshots.onlyStored()

        withClue("평가 시각이 문맥의 시계 값이 아니다") { stored.evaluatedAt shouldBe clock.now() }
        withClue("얼린 판 번호가 포트가 낸 수가 아니다") { stored.noticeRevisionNumber shouldBe 9L }
    }

    @Test
    fun `공고 단건 조회는 키로 하나를 내고 없으면 404 다`() {
        val missing = session.get("${SingleNoticeController.PATH}?noticeNumber=17D-NONE&noticeRound=000")
        notices.notice = bidPriceNotice(floorRate = publishedFloorRate("0.87745"))
        val found = session.get("${SingleNoticeController.PATH}?noticeNumber=BP-1&noticeRound=000")

        missing.statusCode.value() shouldBe NOT_FOUND
        missing.body.orEmpty() shouldContain ErrorCode.NOTICE_NOT_FOUND
        found.statusCode.value() shouldBe OK
        found.body.orEmpty() shouldContain """"noticeNumber":"BP-1""""
    }

    /** 질의가 깨진 되살림·단건 조회는 **400** 이다(500 이 아니다) — 같은 읽기 규율을 둘이 쓴다. */
    @Test
    fun `질의 매개변수가 없거나 어긋나면 400 이다`() {
        session.get(AccountScopedRoutes.BID_PRICE_REQUESTS).statusCode.value() shouldBe BAD_REQUEST
        session.get(restorePath("BP-1", round = "0")).statusCode.value() shouldBe BAD_REQUEST
        session.get(SingleNoticeController.PATH).statusCode.value() shouldBe BAD_REQUEST
    }

    /**
     * **R3 — 같은 요청 키의 둘째 평가는 적재되지 않고 첫 결과가 그대로 나간다**(codex r3).
     *
     * 응답만 유실된 요청을 운영자가 다시 보내는 자리다. 재는 것 셋: 행이 하나 · **같은
     * `correlationId`**(둘째 응답이 그때 적힌 그 평가라는 증인) · 그 응답이 복원과 같은 꼴이다.
     * 행 수만 세면 「둘째 평가가 돌고 결과만 버린 판」과 가르지 못한다 — 상관 ID 가 그것을 가른다.
     */
    @Test
    fun `같은 요청 키의 둘째 평가는 적재하지 않고 첫 결과를 그대로 낸다`() {
        val key = nextEvaluationRequestKey()

        val first = evaluate("17D-R3-SAME", requestKey = key)
        val second = evaluate("17D-R3-SAME", requestKey = key)

        withClue("같은 요청이 두 행을 만들었다") { snapshots.storedCount() shouldBe 1 }
        withClue("둘째 요청이 평가를 다시 돌렸다 — 알림함이 한 번 더 움직인다") {
            inbox.records.size shouldBe 1
        }
        val landed = snapshots.onlyStored().correlationId.value
        withClue("첫 응답이 적힌 그 평가가 아니다") { first shouldContain landed }
        withClue("둘째 응답이 첫 결과가 아니다 — 평가가 다시 돌았다") { second shouldContain landed }
    }

    /**
     * **요청 키 없이 보낸 평가는 받는다 — 멱등만 서지 않는다**(운영자 결정 2026-12-05 H4).
     *
     * 필수로 두면 배포 순간 열려 있던 탭의 옛 번들이 첫 평가 요청에서 400 을 받고, 그 운영자는
     * 자기가 무엇을 잘못했는지 알 수 없다. 그래서 키 없는 요청을 **앞 판 거동으로** 받는다:
     * 매번 평가하고 매번 적힌다. 두 응답의 상관 ID 가 **다른 것**이 「다시 평가했다」의 증인이다
     * (행 수만 세면 「한 번 평가하고 두 번 적은 판」과 가르지 못한다).
     */
    @Test
    fun `요청 키 없이 보낸 평가는 200 이고 매번 새로 적힌다`() {
        val first = evaluate("17D-H4-NOKEY", requestKey = null)
        val second = evaluate("17D-H4-NOKEY", requestKey = null)

        withClue("키 없는 둘째 요청이 멱등으로 접혔다") { snapshots.storedCount() shouldBe 2 }
        val firstCorrelation = requireNotNull(CORRELATION_ID.find(first)?.groupValues?.get(1))
        val secondCorrelation = requireNotNull(CORRELATION_ID.find(second)?.groupValues?.get(1))
        withClue("둘째 응답이 첫 결과를 되냈다 — 키가 없는데 멱등이 섰다") {
            secondCorrelation shouldNotBe firstCorrelation
        }
    }

    /**
     * **쓰기 **직전**에 남의 행이 도착하면 적힌 그 행으로 수렴한다**(verifier r4-F3).
     *
     * 직렬 재시도는 쓰기 **전**의 되읽기에서 갈리므로 컨트롤러의 수렴 경로를 **한 번도 지나지
     * 않는다** — 그 경로를 끄는 변이가 초록이었다(verifier S4: `AlreadyStored` 가지를 늘 거짓으로).
     * 계약은 그 경우 둘째 응답이 **적힌 그 판정**을 든다고 주장한다(두 탭이 같은 요청에 대해 다른
     * 상관 ID 를 보지 않는다). 그 주장을 여기서 잠근다.
     */
    @Test
    fun `쓰기 직전에 같은 키의 행이 도착하면 적힌 그 행으로 수렴한다`() {
        val arriving = CorrelationId("17d-r4-arriving-correlation")
        snapshots.arriveDuringNextWrite(arriving)

        val body = evaluate("17D-R4-RACE")

        withClue("행이 둘이다 — 수렴이 아니라 각자 적혔다") { snapshots.storedCount() shouldBe 1 }
        withClue("자기 평가 결과를 냈다 — 적힌 행으로 수렴하지 않았다") { body shouldContain arriving.value }
        withClue("음성 대조 — 적힌 행이 그 상관 ID 를 든다(단언이 공허하지 않다)") {
            snapshots.onlyStored().correlationId shouldBe arriving
        }
    }

    /**
     * **같은 키로 다른 인자를 보내면 400 이다**(codex r3 R3). 요청 키는 논리적 요청 **하나**의
     * 이름이고 유일 제약의 범위는 계정이다 — 키를 재사용해 다른 공고를 물으면 그것은 재시도가
     * 아니다. 그 요청에 **앞 공고의 판정**을 답으로 주면 운영자는 지금 공고의 판정으로 읽는다.
     */
    @Test
    fun `같은 요청 키로 다른 공고를 물으면 400 이고 앞 공고의 판정을 주지 않는다`() {
        val key = nextEvaluationRequestKey()
        val first = evaluate("17D-R3-REUSE-A", requestKey = key)
        notices.notice =
            bidPriceNotice(
                id = bidPriceNoticeId("17D-R3-REUSE-B"),
                floorRate = publishedFloorRate("0.87745"),
            )

        val response =
            session.post(
                AccountScopedRoutes.BID_PRICE_REQUESTS,
                """
                {"requestKey":"$key","noticeNumber":"17D-R3-REUSE-B",
                 "noticeRound":"000","currentActiveBids":0}
                """.trimIndent(),
            )

        response.statusCode.value() shouldBe BAD_REQUEST
        response.body.orEmpty() shouldContain ErrorCode.INVALID_REQUEST
        withClue("거부한 요청이 앞 공고의 판정을 실었다") {
            response.body.orEmpty() shouldNotContain snapshots.onlyStored().correlationId.value
        }
        withClue("첫 평가는 그대로 서 있다") { first shouldContain "17D-R3-REUSE-A" }
        withClue("거부가 행을 만들었다") { snapshots.storedCount() shouldBe 1 }
    }

    /**
     * 평가 한 번. **공고를 이 자리에서 심는다** — 이중체는 요청의 공고 id 로 답하므로, 한 번 심어
     * 둔 공고로 다른 키를 평가하면 404 다(처음 판이 그렇게 실패했다).
     */
    private fun evaluate(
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

    /** 입찰함 목록이 **판정을 적용한 뒤** 낸 상태들 가운데 여력을 차지하는 건의 수. */
    private fun occupyingInList(): Int {
        val response = session.get("${AccountScopedRoutes.BID_CASES}?kind=REAL")
        check(response.statusCode.value() == OK) { "목록 조회 실패: ${response.statusCode}" }
        return STATE_IN_LIST
            .findAll(response.body.orEmpty())
            .count { BidStateTag.valueOf(it.groupValues[1]).occupiesBidCapacity }
    }

    private fun suggestion(): Int {
        val response = session.get(BidPriceRestoreController.ACTIVE_BIDS_SUGGESTION)
        check(response.statusCode.value() == OK) { "제안값 조회 실패: ${response.statusCode}" }
        return requireNotNull(SUGGESTED.find(response.body.orEmpty())?.groupValues?.get(1)) {
            "응답에 suggestedActiveBids 가 없다: ${response.body}"
        }.toInt()
    }

    private fun openCase(
        noticeNumber: String,
        bidKind: String = "REAL",
    ): Long {
        val response =
            session.post(
                AccountScopedRoutes.BID_CASES,
                """{"noticeNumber":"$noticeNumber","noticeRound":"000","bidKind":"$bidKind"}""",
            )
        return requireNotNull(CASE_ID.find(response.body.orEmpty())?.groupValues?.get(1)) {
            "응답에 caseId 가 없다: ${response.body}"
        }.toLong()
    }

    /** 담은 건에 초안 하나 — 「투찰 결정」이 여력을 차지하게 만드는 걸음이다. */
    private fun draftOn(caseId: Long) {
        val response =
            session.post(
                "${AccountScopedRoutes.BID_CASES}/$caseId/draft",
                """{"amountWon":1000000,"vatTreatment":"INCLUSIVE","presentedAt":"2026-12-01T00:00:00Z"}""",
            )
        check(response.statusCode.value() == OK) { "초안 담기 실패: ${response.statusCode} ${response.body}" }
    }

    private fun restorePath(
        noticeNumber: String,
        round: String = "000",
    ): String = "${AccountScopedRoutes.BID_PRICE_REQUESTS}?noticeNumber=$noticeNumber&noticeRound=$round"

    private fun withoutCorrelationId(body: String): String = body.replace(CORRELATION_ID, "")

    /** 적재 결과 군을 **정규식으로** 떼어 낸다 — 칸 이름을 열거하지 않으므로 새 칸이 그대로 남는다. */
    private fun withoutSnapshotFields(body: String): String = body.replace(SNAPSHOT_FIELDS, "")

    private companion object {
        const val OK = 200
        const val BAD_REQUEST = 400
        const val NOT_FOUND = 404
        val CASE_ID = Regex("\"caseId\"\\s*:\\s*(\\d+)")
        val SUGGESTED = Regex("\"suggestedActiveBids\"\\s*:\\s*(\\d+)")
        val STATE_IN_LIST = Regex("\"state\"\\s*:\\s*\"([A-Z_]+)\"")
        val SNAPSHOT_FIELDS = Regex(",?\"snapshot(RecordState|NotRecordedReason)\":(\"[A-Z_]+\"|null)")
        // 두 쓰임을 한 정규식이 든다 — 지우기(`replace`)와 값 뽑기(`groupValues[1]`).
        val CORRELATION_ID = Regex(",?\"correlationId\":\"([^\"]*)\"")
    }
}
