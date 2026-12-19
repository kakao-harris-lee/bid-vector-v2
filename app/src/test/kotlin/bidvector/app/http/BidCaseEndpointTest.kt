package bidvector.app.http

import bidvector.bidding.SkipReason
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import tools.jackson.databind.json.JsonMapper

/**
 * 입찰함 operation 의 **HTTP 거동**(계약 D-7B-3 이 바꾼 것들) — 세션으로 실제로 부른다.
 *
 * - 담기는 새로 담았으면 201, 이미 담긴 건이면 200 이고 같은 건이다(검토 C-M11).
 * - 담은 직후 타임라인에 **생성 전이 한 줄**이 있다 — 이중체가 실 어댑터와 같은 모양이다(검토 C-M7).
 * - `resumeBidCase` 는 **본문 없이** 부른다(결정 ④ — 문서가 정본, 앞 판은 400).
 * - 초안 요청은 `snapshotTakenAt` 을 받지 않는다(결정 ③ — 알려진 키 밖은 400).
 * - 건너뜀 사유가 상한을 넘으면 400 이다(500 이 아니다).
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
class BidCaseEndpointTest : HttpIntegrationTestBase() {
    @Autowired
    private lateinit var access: InMemoryBrowserAccessTransaction

    @Autowired
    private lateinit var deadlines: MovableNoticeDeadlines

    @Autowired
    private lateinit var projections: MovableNoticeProjections

    @Autowired
    private lateinit var clock: FixedClock

    private lateinit var session: SessionTestClient

    /** 두 이중체는 같은 Spring 문맥을 쓰는 다른 test class 와 공유된다 — 바꾼 값을 남기지 않는다. */
    @AfterEach
    fun restoreDoubles() {
        deadlines.reset()
        projections.reset()
    }

    @BeforeEach
    fun signIn() {
        access.reset()
        deadlines.reset()
        projections.reset()
        session = SessionTestClient(restTemplate, ::url).signIn()
    }

    @Test
    fun `새로 담으면 201 이고 다시 담으면 같은 건으로 200 이다`() {
        val first = session.post(AccountScopedRoutes.BID_CASES, openBody("R7B-ENDPOINT-1"))
        val second = session.post(AccountScopedRoutes.BID_CASES, openBody("R7B-ENDPOINT-1"))

        first.statusCode.value() shouldBe CREATED
        second.statusCode.value() shouldBe OK
        idOf(second.body.orEmpty()) shouldBe idOf(first.body.orEmpty())
    }

    @Test
    fun `담은 직후 타임라인에는 생성 전이 한 줄이 있다`() {
        val id = idOf(session.post(AccountScopedRoutes.BID_CASES, openBody("R7B-ENDPOINT-2")).body.orEmpty())

        val timeline = session.get("${AccountScopedRoutes.BID_CASES}/$id/timeline")

        timeline.statusCode.value() shouldBe OK
        COMMAND.findAll(timeline.body.orEmpty()).map { it.groupValues[1] }.toList() shouldBe listOf("ADD_TO_BID_BOX")
    }

    @Test
    fun `나중에 해제는 본문 없이 부른다`() {
        val id = idOf(session.post(AccountScopedRoutes.BID_CASES, openBody("R7B-ENDPOINT-3")).body.orEmpty())
        session.post("${AccountScopedRoutes.BID_CASES}/$id/defer", """{"remindAt":"2099-01-01T00:00:00Z"}""")

        val resumed = session.post("${AccountScopedRoutes.BID_CASES}/$id/resume", null)

        resumed.statusCode.value() shouldBe OK
        resumed.body.orEmpty() shouldContain "\"state\":\"WATCHING\""
    }

    @Test
    fun `초안 요청은 snapshotTakenAt 을 받지 않는다 — 알려진 키 밖은 400`() {
        val id = idOf(session.post(AccountScopedRoutes.BID_CASES, openBody("R7B-ENDPOINT-4")).body.orEmpty())

        val draft =
            session.post(
                "${AccountScopedRoutes.BID_CASES}/$id/draft",
                """{"amountWon":1000000,"vatTreatment":"INCLUSIVE","presentedAt":"2026-10-21T04:00:00Z",""" +
                    """"snapshotTakenAt":"2026-10-21T04:00:00Z"}""",
            )

        draft.statusCode.value() shouldBe BAD_REQUEST
    }

    @Test
    fun `건너뜀 사유가 상한을 넘으면 400 이다`() {
        val id = idOf(session.post(AccountScopedRoutes.BID_CASES, openBody("R7B-ENDPOINT-5")).body.orEmpty())
        val tooLong = "r".repeat(SkipReason.MAX_LENGTH + 1)

        val skipped = session.post("${AccountScopedRoutes.BID_CASES}/$id/skip", """{"reason":"$tooLong"}""")

        skipped.statusCode.value() shouldBe BAD_REQUEST
    }

    // --- 마감 판정의 운반 층(검토 r2 C2-N6) — 이중체의 마감을 test 가 옮긴다 ---------------------------------

    @Test
    fun `마감이 지난 건에는 건너뜀 · 초안이 409 이다`() {
        val id = idOf(session.post(AccountScopedRoutes.BID_CASES, openBody("R7B-ENDPOINT-6")).body.orEmpty())
        deadlines.set(clock.now().minusSeconds(1))

        val skipped = session.post("${AccountScopedRoutes.BID_CASES}/$id/skip", """{"reason":"늦었다"}""")
        skipped.statusCode.value() shouldBe CONFLICT
        session
            .post(
                "${AccountScopedRoutes.BID_CASES}/$id/draft",
                """{"amountWon":1000000,"vatTreatment":"INCLUSIVE","presentedAt":"2026-10-21T04:00:00Z"}""",
            ).statusCode
            .value() shouldBe CONFLICT
    }

    /** 결정 ⑦ — GET 이 시스템 판정을 쓴다(사실 선언). 타임라인에 시스템 주체 한 줄이 남는다. */
    @Test
    fun `마감이 지난 건을 GET 으로 읽으면 시스템 판정이 타임라인에 남는다`() {
        val id = idOf(session.post(AccountScopedRoutes.BID_CASES, openBody("R7B-ENDPOINT-7")).body.orEmpty())
        deadlines.set(clock.now().minusSeconds(1))

        val read = session.get("${AccountScopedRoutes.BID_CASES}/$id").body.orEmpty()
        read shouldContain "\"state\":\"DEADLINE_PASSED_UNRECORDED\""

        commandsOf(session.get("${AccountScopedRoutes.BID_CASES}/$id/timeline").body.orEmpty()) shouldBe
            listOf("ADD_TO_BID_BOX", "MARK_DEADLINE_PASSED")
    }

    /** 결정 ⑤ — 마감이 다시 미래가 되면 다음 GET 이 판정을 거두고 원래 상태로 돌린다. */
    @Test
    fun `마감이 다시 미래가 되면 GET 이 판정을 거둔다`() {
        val id = idOf(session.post(AccountScopedRoutes.BID_CASES, openBody("R7B-ENDPOINT-8")).body.orEmpty())
        deadlines.set(clock.now().minusSeconds(1))
        session.get("${AccountScopedRoutes.BID_CASES}/$id")
        deadlines.set(clock.now().plusSeconds(HOUR))

        session.get("${AccountScopedRoutes.BID_CASES}/$id").body.orEmpty() shouldContain "\"state\":\"WATCHING\""
        commandsOf(session.get("${AccountScopedRoutes.BID_CASES}/$id/timeline").body.orEmpty()) shouldBe
            listOf("ADD_TO_BID_BOX", "MARK_DEADLINE_PASSED", "REVOKE_DEADLINE_PASSED")
    }

    /**
     * 검토 r3 C3-L4 — 공고 행이 사라지면(6B-3 파기) 담을 때 적은 **사본**으로 판정한다(결정 ⑥ 의 「행 없음」 갈래, 운반 층).
     * 담기 → 사본(과거)으로 판정 · 행의 값이 미래로 정정 → 거둠 · 행이 사라짐 → 사본으로 다시 판정.
     */
    @Test
    fun `공고 행이 사라지면 담을 때 적은 사본으로 판정한다`() {
        deadlines.set(clock.now().minusSeconds(1))
        val id = idOf(session.post(AccountScopedRoutes.BID_CASES, openBody("R7B-ENDPOINT-9")).body.orEmpty())
        deadlines.set(clock.now().plusSeconds(HOUR))
        session.get("${AccountScopedRoutes.BID_CASES}/$id").body.orEmpty() shouldContain "\"state\":\"WATCHING\""

        deadlines.rowPresent = false

        session.get("${AccountScopedRoutes.BID_CASES}/$id").body.orEmpty() shouldContain
            "\"state\":\"DEADLINE_PASSED_UNRECORDED\""
        commandsOf(session.get("${AccountScopedRoutes.BID_CASES}/$id/timeline").body.orEmpty()) shouldBe
            listOf("ADD_TO_BID_BOX", "MARK_DEADLINE_PASSED", "REVOKE_DEADLINE_PASSED", "MARK_DEADLINE_PASSED")
    }

    /**
     * M14/14E — **세 사실이 wire 에서 다른 응답이 된다.** 한 test 에서 나란히 재는 이유는 따로
     * 재면 「셋 다 null 을 내는」 구현이 단언을 모두 지나가기 때문이다.
     *
     * ⓐ 행이 있고 칸이 차 있다 → `noticeKnown` 이 참이고 칸 셋에 값이 있다.
     * ⓑ 행은 있고 제목 칸이 비었다 → `noticeKnown` 은 **참**이고 제목만 null 이다.
     * ⓒ 행이 없다 → `noticeKnown` 이 거짓이고 칸 셋이 전부 null 이다.
     */
    @Test
    fun `공고 투영이 행 없음과 칸 빔을 다른 응답으로 가른다`() {
        val id = idOf(session.post(AccountScopedRoutes.BID_CASES, openBody("R14E-ENDPOINT-1")).body.orEmpty())

        val full = session.get("${AccountScopedRoutes.BID_CASES}/$id").body.orEmpty()
        full shouldContain "\"noticeKnown\":true"
        full shouldContain "\"noticeTitle\":\"세종 청사 공조설비 교체\""
        full shouldContain "\"demandAgencyName\":\"행정중심복합도시건설청\""
        full shouldContain "\"noticeAgencyName\":\"조달청\""

        projections.title = null
        val blankTitle = session.get("${AccountScopedRoutes.BID_CASES}/$id").body.orEmpty()
        // 행은 **있다** — 제목만 비었다. 이 줄이 ⓒ 와 같아지면 두 사실이 접힌 것이다.
        blankTitle shouldContain "\"noticeKnown\":true"
        blankTitle shouldContain "\"noticeTitle\":null"
        blankTitle shouldContain "\"demandAgencyName\":\"행정중심복합도시건설청\""

        projections.rowPresent = false
        val missing = session.get("${AccountScopedRoutes.BID_CASES}/$id").body.orEmpty()
        missing shouldContain "\"noticeKnown\":false"
        missing shouldContain "\"noticeTitle\":null"
        missing shouldContain "\"demandAgencyName\":null"
        missing shouldContain "\"noticeAgencyName\":null"
    }

    /**
     * M19/19C — 공고의 두 사실이 wire 에 선다. **「더 높은가」는 서버가 재고** 화면은 차수를 다시
     * 견주지 않는다. 한 test 에서 네 갈래를 나란히 재는 이유는 위 test 와 같다: 따로 재면 「언제나
     * null 을 내는」 구현과 「언제나 값을 내는」 구현이 각자 절반을 지나간다.
     *
     * ⓐ 가장 높은 차수가 제 차수와 **같다** → 새 차수가 아니다(`null`).
     * ⓑ 더 높은 차수가 수집됐다 → **그 차수**가 실린다.
     * ⓒ 상태는 **글자 그대로** 실린다 — 취소도 다른 상태와 같은 칸이고 서버가 접지 않는다.
     * ⓓ 공고 행이 없다 → 둘 다 `null` 이다(「취소 아님」·「새 차수 없음」으로 접히지 않는다).
     */
    @Test
    fun `공고의 저장된 상태와 더 높은 차수가 응답에 실린다`() {
        val id = idOf(session.post(AccountScopedRoutes.BID_CASES, openBody("R19C-ENDPOINT-1")).body.orEmpty())

        val same = session.get("${AccountScopedRoutes.BID_CASES}/$id").body.orEmpty()
        same shouldContain "\"noticeStatus\":\"Open\""
        same shouldContain "\"higherNoticeRound\":null"

        projections.latestRound = "002"
        session.get("${AccountScopedRoutes.BID_CASES}/$id").body.orEmpty() shouldContain
            "\"higherNoticeRound\":\"002\""

        projections.status = "Cancelled"
        session.get("${AccountScopedRoutes.BID_CASES}/$id").body.orEmpty() shouldContain
            "\"noticeStatus\":\"Cancelled\""

        projections.rowPresent = false
        val unknown = session.get("${AccountScopedRoutes.BID_CASES}/$id").body.orEmpty()
        unknown shouldContain "\"noticeStatus\":null"
        unknown shouldContain "\"higherNoticeRound\":null"
    }

    /**
     * 제 차수보다 **낮은** 차수만 더 있는 건 — 비교를 뒤집거나(작다) 「다르면」으로 넓히면 이 줄이
     * 「차수 001 보기」를 내놓는다. 옛 차수로 가는 길은 새 차수가 아니다.
     */
    @Test
    fun `제 차수보다 낮은 차수는 더 높은 차수가 아니다`() {
        val body = openBody("R19C-ENDPOINT-2", "003")
        val id = idOf(session.post(AccountScopedRoutes.BID_CASES, body).body.orEmpty())
        projections.latestRound = "001"

        session.get("${AccountScopedRoutes.BID_CASES}/$id").body.orEmpty() shouldContain
            "\"higherNoticeRound\":null"
    }

    /** 목록과 전이 응답도 같은 칸을 싣는다 — 카드가 전이 직후 제목을 잃지 않는다. */
    @Test
    fun `목록과 전이 응답에도 공고 투영이 실린다`() {
        val id = idOf(session.post(AccountScopedRoutes.BID_CASES, openBody("R14E-ENDPOINT-2")).body.orEmpty())

        session.get("${AccountScopedRoutes.BID_CASES}?kind=REAL").body.orEmpty() shouldContain
            "\"noticeTitle\":\"세종 청사 공조설비 교체\""
        session
            .post("${AccountScopedRoutes.BID_CASES}/$id/defer", """{"remindAt":"2099-01-01T00:00:00Z"}""")
            .body
            .orEmpty() shouldContain "\"noticeTitle\":\"세종 청사 공조설비 교체\""
    }

    // --- 담기 취소(M18/18E) ---------------------------------------------------------------------

    /**
     * D-10 · D-12 — 타임라인이 **세 줄로 대칭으로** 읽힌다: 담음 → 뺌 → 다시 담음. 되살림이 여는
     * 명령을 다시 쓰지 않으므로 `ADD_TO_BID_BOX` 는 **한 번만** 선다(그 어휘가 생성 줄과 전이 줄
     * 둘을 뜻하게 되지 않는다). 다시 담기는 행을 새로 만들지 않으니 **200** 이다.
     */
    @Test
    fun `빼고 다시 담으면 타임라인이 세 줄이고 다시 담기는 200 이다`() {
        val body = openBody("R18E-ENDPOINT-1")
        val id = idOf(session.post(AccountScopedRoutes.BID_CASES, body).body.orEmpty())

        // 본문 없이 부른다 — 사유를 묻지 않으므로 받을 자리가 없다(D-3 · D-16).
        val removed = session.post("${AccountScopedRoutes.BID_CASES}/$id/removal", null)
        removed.statusCode.value() shouldBe OK
        removed.body.orEmpty() shouldContain "\"state\":\"REMOVED_FROM_BID_BOX\""

        val restored = session.post(AccountScopedRoutes.BID_CASES, body)
        restored.statusCode.value() shouldBe OK
        restored.body.orEmpty() shouldContain "\"state\":\"WATCHING\""
        idOf(restored.body.orEmpty()) shouldBe id

        commandsOf(session.get("${AccountScopedRoutes.BID_CASES}/$id/timeline").body.orEmpty()) shouldBe
            listOf("ADD_TO_BID_BOX", "REMOVE_FROM_BID_BOX", "RESTORE_TO_BID_BOX")
    }

    /**
     * D-13 ① — **wire 에서** 기본 목록이 뺀 건을 내지 않고, 상태를 명시로 고르면 낸다. 건 하나로
     * 지목한 읽기도 그대로 낸다(자기 기록을 숨기지 않는다). 전건 목록을 비교하지 않고 **그 건의
     * 식별자**로 재는 이유는 이 문맥의 저장소가 test 사이에 비워지지 않아서다.
     */
    @Test
    fun `기본 목록은 뺀 건을 내지 않고 상태를 고르면 낸다`() {
        val id = idOf(session.post(AccountScopedRoutes.BID_CASES, openBody("R18E-ENDPOINT-2")).body.orEmpty())
        session.post("${AccountScopedRoutes.BID_CASES}/$id/removal", null)

        // **구분자까지 붙여 본다**(계약 갱신 ② D-29 ④) — 응답에서 그 키 뒤는 바로 쉼표다
        // (`BidCaseResponse` 의 첫 칸이고 다음 칸이 공고번호다). 숫자만 보면 식별자가 두 자리로
        // 넘어가는 날 `"caseId":1` 이 `"caseId":12` 에 걸려 **거짓 음성**이 된다.
        session.get("${AccountScopedRoutes.BID_CASES}?kind=REAL").body.orEmpty() shouldNotContain "\"caseId\":$id,"
        session
            .get("${AccountScopedRoutes.BID_CASES}?kind=REAL&state=REMOVED_FROM_BID_BOX")
            .body
            .orEmpty() shouldContain "\"caseId\":$id,"
        session.get("${AccountScopedRoutes.BID_CASES}/$id").body.orEmpty() shouldContain
            "\"state\":\"REMOVED_FROM_BID_BOX\""
    }

    /**
     * D-17(알려진 제한) — 마감이 지나 시스템이 옮긴 건은 뺄 수 없다. 거부는 형제와 같은 409 다.
     *
     * **오류 어휘까지 본다**(계약 갱신 ② D-29 ④) — 상태 코드만 재면 경합이나 시스템 전용 거부로
     * 바뀌어도 초록이다. 이 자리가 재려는 것은 **금지 전이**이고 그 갈래는 코드가 말한다.
     */
    @Test
    fun `마감이 지난 건은 뺄 수 없다`() {
        val id = idOf(session.post(AccountScopedRoutes.BID_CASES, openBody("R18E-ENDPOINT-3")).body.orEmpty())
        deadlines.set(clock.now().minusSeconds(1))

        val refused = session.post("${AccountScopedRoutes.BID_CASES}/$id/removal", null)
        refused.statusCode.value() shouldBe CONFLICT
        refused.body.orEmpty() shouldContain ErrorCode.INVALID_TRANSITION
    }

    /**
     * D-12 · D-26 — **되살림에는 자기 표면이 없다.** 이 자리가 재는 것은 그 **부재**이고, 일반
     * 명령의 문이 그 명령을 거절하는 것은 use case 층의 test 가 잰다(`BidCaseRemovalTest` 의
     * 「일반 문으로 되살림을 걸면 거절되고 아무것도 쓰이지 않는다」) — 여기서는 그 명령을 실어
     * 보낼 매핑이 **없어** 거기까지 닿지 않는다. 둘이 함께 「저장에 닿는 길은 담기의 문 하나」를 든다.
     */
    @Test
    fun `뺀 건을 담기의 문 밖에서 되살리는 길이 없다`() {
        val id = idOf(session.post(AccountScopedRoutes.BID_CASES, openBody("R18E-ENDPOINT-4")).body.orEmpty())
        session.post("${AccountScopedRoutes.BID_CASES}/$id/removal", null)

        // 되살림에는 표면이 없다 — 그 경로는 매핑되지 않는다(404). 형제 표면의 꼴을 흉내 낸 요청이다.
        session.post("${AccountScopedRoutes.BID_CASES}/$id/restoration", null).statusCode.value() shouldBe NOT_FOUND
        session.get("${AccountScopedRoutes.BID_CASES}/$id").body.orEmpty() shouldContain
            "\"state\":\"REMOVED_FROM_BID_BOX\""
        commandsOf(session.get("${AccountScopedRoutes.BID_CASES}/$id/timeline").body.orEmpty()) shouldBe
            listOf("ADD_TO_BID_BOX", "REMOVE_FROM_BID_BOX")
    }

    /**
     * **건의 응답은 칸 전부를 값으로 잰다**(계약 갱신 ⑥ D-40′) — 세 자리에서.
     *
     * 왜: 앞 slice 의 verifier 가 「키가 있다」까지만 재는 자리에서 막혔다. 응답을 짓는 자리에서 칸을
     * 비우거나 두 칸을 뒤바꿔도 키 집합과 어휘를 견주는 계약 test 는 초록이다. 그래서 **뺀 건** ·
     * **다시 담은 건** · 그 대조가 되는 **담겨 있는 건** 셋에서 값을 못박는다. 기대값은 표본(공고
     * 이중체의 값)과 계약의 문면에서 오고 **응답을 짓는 코드에서 되가져오지 않는다**.
     *
     * **칸의 집합을 등식으로 잠근다** — 값으로 적은 칸의 집합이 응답의 칸 집합과 같아야 한다. 칸이
     * 하나 느는 날 값 단언 없이 초록으로 지나가지 못한다.
     *
     * 표본은 칸마다 구별되는 값이라 두 칸이 뒤바뀌어도 붉다(수요기관 ↔ 공고기관 · 번호 ↔ 차수).
     */
    @Test
    fun `뺀 건과 다시 담은 건의 응답은 칸 전부가 값으로 선다`() {
        val deadline = clock.now().plusSeconds(HOUR)
        deadlines.set(deadline)
        val opened = session.post(AccountScopedRoutes.BID_CASES, openBody("R18E-FIELDS-1"))
        val id = idOf(opened.body.orEmpty())

        // ① 담겨 있는 건 — 대조. 다음 확인 시점은 공고 마감이고 밀린 건이 아니다.
        fieldsOf(opened.body.orEmpty()) shouldBe
            caseFields(id, state = "WATCHING", version = 0, checkpointAt = deadline)

        // ② 뺀 건 — 다음 확인 시점은 「없음」의 **이름**이고 시각은 비며 밀린 건이 아니다. 판은 하나 오른다.
        val removed = session.post("${AccountScopedRoutes.BID_CASES}/$id/removal", null)
        fieldsOf(removed.body.orEmpty()) shouldBe
            caseFields(id, state = "REMOVED_FROM_BID_BOX", version = 1, checkpointAt = null)

        // ③ 다시 담은 건 — 같은 건 식별자로 돌아오고 판이 하나 더 오른다. 공고의 칸은 그대로다.
        val restored = session.post(AccountScopedRoutes.BID_CASES, openBody("R18E-FIELDS-1"))
        fieldsOf(restored.body.orEmpty()) shouldBe
            caseFields(id, state = "WATCHING", version = 2, checkpointAt = deadline)

        // ④ **불리언 둘이 서로 다른 값인 표본**(후속 묶음 S-3′ · #259 verifier L-1). 앞의 셋에서는
        //    둘 다 거짓이라 **맞바꿔도 조용했다**. 지난 시각으로 해제하면 다음 확인 시점이 그 시각의
        //    알림이라 **밀림은 참**이고, 대사 후보는 상태가 「투찰 기록됨」일 때만 참이라 **거짓**이다.
        //    (마감을 지나게 하는 길로는 갈리지 않는다 — 그 상태의 확인 시점은 「없음」이고 밀림이
        //    거짓이 된다. 실측으로 확인했다.)
        val remind = clock.now().minusSeconds(1)
        val deferred = session.post("${AccountScopedRoutes.BID_CASES}/$id/defer", """{"remindAt":"$remind"}""")
        fieldsOf(deferred.body.orEmpty()) shouldBe
            caseFields(
                id,
                state = "DEFERRED",
                version = 3,
                checkpointAt = remind,
                checkpointKind = "REMINDER",
                overdue = true,
            )
    }

    /** 응답의 칸을 **전부** 읽는다 — 키 집합이 기대와 같은지를 등식이 본다. */
    private fun fieldsOf(body: String): Map<String, String?> {
        val node = MAPPER.readTree(body)
        return node.propertyNames().associateWith { name ->
            val value = node.get(name)
            if (value.isNull) null else value.asString()
        }
    }

    /**
     * 기대 칸 — 표본과 계약 문면에서 적는다. [checkpointAt] 은 **`nextCheckpointAt` 에 실릴 값**이고
     * (공고 마감일 수도, 해제의 알림 시각일 수도 있다 — 후속 묶음 S-10 · code-review L-4 가 그 이름을
     * 실체로 고쳤다), 그것이 `null` 이고 [checkpointKind] 를 주지 않으면 「다음 확인 시점 없음」이다.
     * 공고 칸 셋은 공고 이중체의 기본값이고 **서로 구별되는 값**이라 뒤바뀌면 붉는다.
     */
    private fun caseFields(
        id: Long,
        state: String,
        version: Int,
        checkpointAt: java.time.Instant?,
        checkpointKind: String? = null,
        overdue: Boolean = false,
    ): Map<String, String?> =
        mapOf(
            "caseId" to id.toString(),
            "noticeNumber" to "R18E-FIELDS-1",
            "noticeRound" to "000",
            "bidKind" to "REAL",
            "state" to state,
            "caseVersion" to version.toString(),
            "nextCheckpointKind" to (checkpointKind ?: if (checkpointAt == null) "NONE" else "DEADLINE"),
            "nextCheckpointAt" to checkpointAt?.toString(),
            "overdue" to overdue.toString(),
            "reconciliationCandidate" to "false",
            "noticeKnown" to "true",
            "noticeTitle" to "세종 청사 공조설비 교체",
            "demandAgencyName" to "행정중심복합도시건설청",
            "noticeAgencyName" to "조달청",
            // M19/19C — 공고의 사실 둘. 이중체의 기본 갈래는 「열림이고 새 차수가 없다」다.
            "noticeStatus" to "Open",
            "higherNoticeRound" to null,
        )

    private fun commandsOf(body: String): List<String> = COMMAND.findAll(body).map { it.groupValues[1] }.toList()

    private fun openBody(
        noticeNumber: String,
        noticeRound: String = "000",
    ): String = """{"noticeNumber":"$noticeNumber","noticeRound":"$noticeRound","bidKind":"REAL"}"""

    private fun idOf(body: String): Long =
        requireNotNull(ID.find(body)?.groupValues?.get(1)) { "응답에 caseId 가 없다: $body" }.toLong()

    private companion object {
        const val OK = 200
        const val CREATED = 201
        const val BAD_REQUEST = 400
        const val NOT_FOUND = 404
        const val CONFLICT = 409
        const val HOUR = 3_600L
        val MAPPER: JsonMapper = JsonMapper.builder().build()
        val ID = Regex("\"caseId\"\\s*:\\s*(\\d+)")
        val COMMAND = Regex("\"command\"\\s*:\\s*\"([A-Z_]+)\"")
    }
}
