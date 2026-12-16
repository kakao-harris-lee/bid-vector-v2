package bidvector.workflow.bidding

import bidvector.bidding.BidCommand
import bidvector.bidding.BidKind
import bidvector.bidding.BidOutcome
import bidvector.bidding.BidState
import bidvector.bidding.BidStateTag
import bidvector.bidding.NoticeKey
import bidvector.bidding.SkipReason
import bidvector.bidding.TransitionReason
import bidvector.bidding.tag
import bidvector.procurement.NoticeNumber
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.EffectiveFrom
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.PolicyVersion
import bidvector.sharedkernel.Resolution
import bidvector.workflow.notificationinbox.AwardResult
import bidvector.workflow.notificationinbox.BidKindAxis
import bidvector.workflow.notificationinbox.NotificationBidKind
import bidvector.workflow.notificationinbox.NotificationFact
import bidvector.workflow.notificationinbox.NotificationInboxOutcome
import bidvector.workflow.notificationinbox.NotificationInboxPort
import bidvector.workflow.notificationinbox.NotificationInboxRecord
import bidvector.workflow.notificationinbox.axis
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.Period

/**
 * 운영자 기록의 **되비춤**(M7/7C③-b · D-7C3B-7) — 사상의 전수와, 그 사상이 전이 저장 **뒤에만**
 * 일어난다는 사실.
 *
 * 실 DB 위의 중복 억제·경합은 `adapters` 쪽 test 가 따로 잰다(여기는 fake 라 「무엇을 어떤
 * 사실로 부르는가」까지다 — 둘은 다른 축이고 둘 다 필요하다).
 */
class BidCaseNotificationTest {
    private val now = Instant.parse("2026-10-31T04:00:00Z")
    private val mine = AccountId(1L)
    private val notice = NoticeKey("R00TEST0000001", NoticeRound.of("000"))
    private val deadline = now.plusSeconds(1800)

    private fun workflow(
        store: FakeBidCaseStore,
        inbox: NotificationInboxPort,
    ) = BidCaseWorkflow(
        cases = store,
        noticeProjections = { emptyMap() },
        deadlines = { keys -> keys.associateWith { NoticeDeadline(deadline) } },
        snapshots = { _, takenAt ->
            bidvector.bidding.NoticeSnapshot(
                noticeRevisionNumber = 1L,
                takenAt = takenAt,
                deadlineAt = deadline,
                floorRate = null,
                baseAmount = null,
            )
        },
        clock = { now },
        retentionPolicy =
            Resolution.Resolved(
                EvidenceRetentionPolicyData(Period.ofYears(3)),
                PolicyVersion(EffectiveFrom.Initial, "test"),
            ),
        notifications = inbox,
    )

    // --- 사상의 전수 -----------------------------------------------------------

    /**
     * **상태 전수**를 돌아 사실을 내는 상태 집합을 등식으로 고정한다. 상태를 더하면 `when` 이
     * 컴파일을 막고, 사상을 넓히면 이 등식이 붉다 — 두 방향이 모두 닫힌다.
     */
    @Test
    fun `되비추는 상태는 개찰 둘과 확정 셋뿐이다`() {
        val reflected =
            ALL_STATES
                .filter { reflectedNotificationFact(it) != null }
                .map { it.tag }
                .toSet()

        reflected shouldBe
            setOf(
                BidStateTag.OPENED_PROVISIONAL_FIRST,
                BidStateTag.OPENED_OUT_OF_RANK,
                BidStateTag.WON,
                BidStateTag.LOST,
                BidStateTag.FAILED_OR_REBID,
            )
    }

    @Test
    fun `개찰과 확정의 detail 은 상태가 정한다`() {
        reflectedNotificationFact(BidState.OpenedProvisionalFirst) shouldBe
            NotificationFact.OpeningCompleted(provisionallyFirst = true)
        reflectedNotificationFact(BidState.OpenedOutOfRank) shouldBe
            NotificationFact.OpeningCompleted(provisionallyFirst = false)
        reflectedNotificationFact(BidState.Won) shouldBe NotificationFact.AwardDecided(AwardResult.AWARDED)
        reflectedNotificationFact(BidState.Lost) shouldBe NotificationFact.AwardDecided(AwardResult.NOT_AWARDED)
    }

    /**
     * **유찰은 자기 detail 로 선다**(D-M9-1 — 7C③-b 의 알려진 제한이 닫힌 자리).
     *
     * 그때는 detail 어휘에 자리가 없어 둘 중 하나여야 했다: `NOT_AWARDED` 로 접거나(「내가
     * 졌다」와 「아무도 못 땄다」가 한 값이 된다) 알림을 아예 남기지 않거나. V24 가 어휘를 넓혀
     * 셋째 길이 열렸다 — **접지 않고** 적는다.
     */
    @Test
    fun `유찰은 패찰로 접히지 않고 자기 detail 로 선다`() {
        val failed = reflectedNotificationFact(BidState.FailedOrRebid)

        failed shouldBe NotificationFact.AwardDecided(AwardResult.FAILED_OR_REBID)
        failed?.detail shouldNotBe reflectedNotificationFact(BidState.Lost)?.detail
    }

    // --- 전이 ↔ 기록 -----------------------------------------------------------

    @Test
    fun `개찰 결과를 기록하면 그 사실이 내 알림함에 적힌다`() {
        val store = FakeBidCaseStore()
        val inbox = RecordingInbox()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.AwaitingOpening(now.plusSeconds(60)))

        workflow(store, inbox).command(mine, case.id, BidCommand.RecordOpeningFirst, BidActor.User(mine))

        inbox.records.size shouldBe 1
        val record = inbox.records.single()
        record.account.value shouldBe mine.value
        record.notice.number shouldBe NoticeNumber.of(notice.noticeNumber)
        record.notice.round shouldBe notice.noticeRound
        record.fact shouldBe NotificationFact.OpeningCompleted(provisionallyFirst = true)
        record.group.bidKind shouldBe NotificationBidKind.REAL
        record.occurredAt shouldBe now
    }

    /** 정정은 **같은 키의 detail 을 바꾼다** — 두 항목이 되지 않는다(키가 종류 + 공고라서). */
    @Test
    fun `낙찰을 패찰로 정정하면 같은 키에 바뀐 detail 이 적힌다`() {
        val store = FakeBidCaseStore()
        val inbox = RecordingInbox()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.Won)

        workflow(store, inbox).command(
            mine,
            case.id,
            BidCommand.CorrectOutcome(BidOutcome.LOST, TransitionReason("개찰 결과 정정")),
            BidActor.User(mine),
        )

        val record = inbox.records.single()
        record.fact shouldBe NotificationFact.AwardDecided(AwardResult.NOT_AWARDED)
        // 같은 항목이라는 것은 키가 말한다 — 종류와 공고가 앞 기록과 같다.
        record.fact.kind shouldBe NotificationFact.AwardDecided(AwardResult.AWARDED).kind
    }

    /**
     * **페이퍼도 되비춘다 — 그리고 실투찰과 다른 묶음이다**(M9/paper-bid · D-M9P-2).
     *
     * 앞 판은 `asReal()` 로 걸러 **버렸고** 이 자리의 test 가 「서지 않는다」를 잠그고 있었다.
     * 그 주장이 바뀐 것이지 자리가 없어진 것이 아니다 — 가드를 걷으면서 **같은 자리에서 반대
     * 주장을 잰다**. 재는 것 둘: ⓐ 페이퍼 전이가 항목을 남긴다 ⓑ 같은 공고·같은 사실의 두 건이
     * **다른 묶음 키**를 가리킨다(같으면 저장 층에서 다시 덮어쓴다).
     */
    @Test
    fun `페이퍼 건의 결과도 알림함에 서고 실투찰과 다른 묶음이다`() {
        val store = FakeBidCaseStore()
        val inbox = RecordingInbox()
        val paper = store.seed(mine, notice, BidKind.PAPER, BidState.AwaitingOpening(now.plusSeconds(60)))
        val real = store.seed(mine, notice, BidKind.REAL, BidState.AwaitingOpening(now.plusSeconds(60)))
        val flow = workflow(store, inbox)

        flow.command(mine, paper.id, BidCommand.RecordOpeningFirst, BidActor.User(mine)).shouldBeProcessed()
        flow.command(mine, real.id, BidCommand.RecordOpeningFirst, BidActor.User(mine)).shouldBeProcessed()

        store.stateOf(paper.id) shouldBe BidState.OpenedProvisionalFirst
        val groups = inbox.records.map { it.group }
        val facts = inbox.records.map { it.fact }
        groups.map { it.bidKind } shouldBe listOf(NotificationBidKind.PAPER, NotificationBidKind.REAL)
        // 같은 사실이고 같은 공고다 — 갈리는 것은 **키의 축 하나**뿐이다.
        facts.distinct() shouldHaveSize 1
        groups.map { it.notice }.distinct() shouldHaveSize 1
        groups.distinct() shouldHaveSize 2
    }

    /**
     * **두 어휘가 1:1 이다** — 입찰 쪽 종류 전수와 알림함의 **건 축** 어휘 전수가 같은 수의
     * 서로 다른 값으로 대응한다. 사상이 소진 `when` 이라 입찰에 종류가 생기면 컴파일이 막지만,
     * 그때 「아무 값이나 골라 통과시키는」 수정(예: 둘을 같은 값으로)은 컴파일로는 걸리지 않는다 —
     * 그러면 두 연습의 소식이 다시 한 항목으로 합쳐진다.
     */
    @Test
    fun `입찰 종류 전수가 알림함의 건 축 어휘와 1대1 로 대응한다`() {
        val mapped = BidKind.entries.map { it.asNotificationBidKind() }

        mapped.distinct() shouldBe mapped
        mapped shouldContainExactlyInAnyOrder
            NotificationBidKind.entries.filter { it.axis == BidKindAxis.PER_BID_CASE }
        // 건 축의 사상은 `NONE` 을 내지 않는다 — 그 값은 건이 아닌 원천의 것이다.
        mapped.shouldNotContain(NotificationBidKind.NONE)
    }

    @Test
    fun `전이표가 거부한 명령은 알림을 남기지 않는다`() {
        val store = FakeBidCaseStore()
        val inbox = RecordingInbox()
        // 관심 상태에서 개찰 결과를 기록할 수 없다(전이표).
        val case = store.seed(mine, notice, BidKind.REAL, BidState.Watching)

        workflow(store, inbox).command(mine, case.id, BidCommand.RecordOpeningFirst, BidActor.User(mine))

        inbox.records.shouldBeEmpty()
    }

    @Test
    fun `남의 건에 건 명령은 알림을 남기지 않는다`() {
        val store = FakeBidCaseStore()
        val inbox = RecordingInbox()
        val case = store.seed(AccountId(2L), notice, BidKind.REAL, BidState.AwaitingOpening(now.plusSeconds(60)))

        workflow(store, inbox).command(mine, case.id, BidCommand.RecordOpeningFirst, BidActor.User(mine))

        inbox.records.shouldBeEmpty()
    }

    @Test
    fun `저장 경합으로 진 전이는 알림을 남기지 않는다`() {
        val store = FakeBidCaseStore()
        val inbox = RecordingInbox()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.AwaitingOpening(now.plusSeconds(60)))
        store.interleaveBeforeApply = true

        val result = workflow(store, inbox).command(mine, case.id, BidCommand.RecordOpeningFirst, BidActor.User(mine))

        result shouldBe BidCommandResult.VersionConflict
        inbox.records.shouldBeEmpty()
    }

    /**
     * **저장이 건을 찾지 못한 전이도 알림을 남기지 않는다.** 읽기와 저장 사이에 건이 사라진
     * 자리이고, 그 갈래는 이중체 없이는 닿지 않아 **변이가 한 번 초록이었다**(M4) — 그때
     * 「전이가 저장되지 않았는데 적는다」가 아무 test 도 지나지 않고 통과했다.
     */
    @Test
    fun `저장 직전에 건이 사라지면 알림을 남기지 않는다`() {
        val store = FakeBidCaseStore()
        val inbox = RecordingInbox()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.AwaitingOpening(now.plusSeconds(60)))
        store.vanishBeforeApply = true

        val result = workflow(store, inbox).command(mine, case.id, BidCommand.RecordOpeningFirst, BidActor.User(mine))

        result shouldBe BidCommandResult.CaseNotFound
        inbox.records.shouldBeEmpty()
    }

    /**
     * **알림 기록 실패가 원천을 되돌리지 않는다**(D-7C3B-9) — 전이는 남고 응답도 성공이다.
     * 잃은 사실은 포트의 값으로 남고 출하 조립이 그것을 로그 표지로 적는다.
     */
    @Test
    fun `알림 기록이 실패해도 전이는 남는다`() {
        val store = FakeBidCaseStore()
        val inbox = RecordingInbox(outcome = NotificationInboxOutcome.Failed)
        val case = store.seed(mine, notice, BidKind.REAL, BidState.AwaitingOpening(now.plusSeconds(60)))

        val result = workflow(store, inbox).command(mine, case.id, BidCommand.RecordOpeningFirst, BidActor.User(mine))

        result.shouldBeProcessed()
        store.stateOf(case.id) shouldBe BidState.OpenedProvisionalFirst
        inbox.records.size shouldBe 1
    }

    /**
     * **읽기 경로 전수가 잠긴다**(v M-1). 앞 판은 `read()` 하나만 쟀고, 그래서 `list()` 나
     * `timeline()` 에 되비춤을 끼워 넣는 변형이 아무 test 도 지나지 않았다. 세 읽기가 모두
     * 마감 판정을 지나므로(그 판정이 상태를 옮긴다) 모집단은 **읽기 operation 전수**다.
     */
    @Test
    fun `읽기 경로 셋 가운데 어느 것도 알림을 남기지 않는다`() {
        val passed = now.minusSeconds(60)
        listOf<(BidCaseWorkflow, FakeBidCaseStore, bidvector.bidding.BidCaseId) -> Any?>(
            { w, _, id -> w.read(mine, id) },
            { w, _, _ -> w.list(mine, BidKind.REAL, null) },
            { w, _, id -> w.timeline(mine, id) },
        ).forEach { readOperation ->
            val store = FakeBidCaseStore()
            val inbox = RecordingInbox()
            val case = store.seed(mine, notice, BidKind.REAL, BidState.Watching, deadlineAt = passed)

            readOperation(settlingWorkflow(store, inbox, passed), store, case.id)

            // 양성 표지 — 읽기가 실제로 마감 판정을 돌려 상태를 옮겼다(아무 일도 없었던 것이 아니다).
            store.stateOf(case.id) shouldBe BidState.DeadlinePassedUnrecorded
            inbox.records.shouldBeEmpty()
        }
    }

    /** 마감이 지난 공고를 든 조립 — 읽기 셋이 전부 마감 판정을 지난다. */
    private fun settlingWorkflow(
        store: FakeBidCaseStore,
        inbox: NotificationInboxPort,
        deadlineAt: Instant,
    ) = BidCaseWorkflow(
        cases = store,
        noticeProjections = { emptyMap() },
        deadlines = { keys -> keys.associateWith { NoticeDeadline(deadlineAt) } },
        snapshots = { _, _ -> null },
        clock = { now },
        retentionPolicy =
            Resolution.Resolved(
                EvidenceRetentionPolicyData(Period.ofYears(3)),
                PolicyVersion(EffectiveFrom.Initial, "test"),
            ),
        notifications = inbox,
    )

    private fun BidCommandResult.shouldBeProcessed() {
        (this is BidCommandResult.Processed) shouldBe true
    }

    /** 포트의 이중체 — 부른 기록을 그대로 모은다(mock framework 를 쓰지 않는다). */
    private class RecordingInbox(
        private val outcome: NotificationInboxOutcome = NotificationInboxOutcome.Created,
    ) : NotificationInboxPort {
        val records = mutableListOf<NotificationInboxRecord>()

        override fun record(record: NotificationInboxRecord): NotificationInboxOutcome {
            records += record
            return outcome
        }
    }

    private companion object {
        /**
         * 상태 **전수**. 꼬리표 전수와 같은 크기라는 것을 함께 단언해 「새 상태를 여기 빠뜨리는」
         * 길을 막는다 — 빠뜨리면 사상 등식이 모집단을 덜 보고도 초록일 수 있다.
         */
        val ALL_STATES: List<BidState> =
            listOf(
                BidState.Watching,
                BidState.Deferred(Instant.parse("2026-11-01T00:00:00Z")),
                BidState.PriceReceived,
                BidState.BidPlanned,
                BidState.BidRecorded,
                BidState.AwaitingOpening(Instant.parse("2026-11-02T00:00:00Z")),
                BidState.OpenedProvisionalFirst,
                BidState.OpenedOutOfRank,
                BidState.UnderQualificationReview(Instant.parse("2026-11-03T00:00:00Z")),
                BidState.Won,
                BidState.Lost,
                BidState.FailedOrRebid,
                BidState.Skipped(SkipReason("다른 건에 집중")),
                // M18/18E — 되비출 사실이 없다(사용자가 방금 스스로 뺀 것이고 입찰함 밖이다).
                BidState.RemovedFromBidBox,
                BidState.DeadlinePassedUnrecorded,
            )
    }

    @Test
    fun `상태 전수 목록이 꼬리표 전수를 덮는다`() {
        ALL_STATES.map { it.tag }.toSet() shouldBe BidStateTag.entries.toSet()
    }
}
