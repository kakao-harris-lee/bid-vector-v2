package bidvector.workflow.bidding

import bidvector.bidding.ActorKind
import bidvector.bidding.BID_TRANSITIONS
import bidvector.bidding.BidAmountOrigin
import bidvector.bidding.BidCommand
import bidvector.bidding.BidCommandTag
import bidvector.bidding.BidKind
import bidvector.bidding.BidState
import bidvector.bidding.BidStateTag
import bidvector.bidding.BidSubmission
import bidvector.bidding.CheckpointKind
import bidvector.bidding.EvidenceRef
import bidvector.bidding.NextCheckpoint
import bidvector.bidding.NoticeKey
import bidvector.bidding.RejectionReason
import bidvector.bidding.SubmittedBidAmount
import bidvector.bidding.TransitionEffect
import bidvector.bidding.TransitionKey
import bidvector.bidding.TransitionOutcome
import bidvector.bidding.tag
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.Currency
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.VatTreatment
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

/**
 * use case 축 — **소유 경계**(포트가 주체를 받는다) · 증빙 보관 기한(R-5) · 다음 확인 시점의
 * 응답 반영 · 낙관적 잠금.
 *
 * 실 DB 위의 소유 경계는 `adapters` 쪽 test 가 따로 잰다(여기는 fake 라 「포트가 주체를
 * 받는다」까지만 증명한다 — 그 둘은 다른 축이고 둘 다 필요하다).
 */
class BidCaseWorkflowTest {
    private val now = Instant.parse("2026-10-21T04:00:00Z")
    private val mine = AccountId(1L)
    private val other = AccountId(2L)
    private val notice = NoticeKey("R00TEST0000001", NoticeRound.of("000"))
    private val deadline = now.plusSeconds(1800)

    /** 투영이 함께 나르는 공고 사실 둘(M19/19C)의 평범한 값 — 이 test 가 재는 축은 표시 칸 셋이다. */
    private val openStatus = "Open"

    /**
     * 공고 표시 칸의 이중체(M14/14E) — **키가 없으면 공고 행이 없다**는 포트의 약속을 그대로
     * 쓴다. 호출마다 받은 키 집합을 [calls] 에 쌓아 「목록이 건마다 묻지 않는가」를 잴 수 있게
     * 한다(그 축이 없으면 N+1 이 조용히 들어온다).
     */
    private class RecordingProjections(
        private val rows: Map<NoticeKey, NoticeProjection> = emptyMap(),
    ) : NoticeProjectionQueryPort {
        val calls = mutableListOf<Set<NoticeKey>>()

        override fun projections(notices: Set<NoticeKey>): Map<NoticeKey, NoticeProjection> {
            calls += notices
            return rows.filterKeys(notices::contains)
        }
    }

    /** 조립은 [bidCaseWorkflow] 한 자리다 — 이 파일은 그 자리에 자기 시계·마감만 싣는다. */
    private fun workflow(
        store: FakeBidCaseStore,
        projections: NoticeProjectionQueryPort = RecordingProjections(),
    ) = bidCaseWorkflow(store, now, deadline, projections)

    private fun submission(evidence: EvidenceRef? = null) =
        BidSubmission(
            amount =
                SubmittedBidAmount(
                    won = 1_000_000L,
                    currency = Currency.KRW,
                    vatTreatment = VatTreatment.INCLUSIVE,
                    origin = BidAmountOrigin.OperatorEntered,
                ),
            submittedAt = now,
            drawNumbers = emptyList(),
            evidence = evidence,
            memo = null,
        )

    // --- 마감 판정 되돌림 도착표(D-7B-5 C3-M3) ----------------------------------

    @Test
    fun `되돌림 도착표의 키는 마감 판정을 세우는 상태 전수와 같고 도착은 전이표가 허락한 집합 안이다`() {
        REVOKE_TARGETS.keys shouldBe DEADLINE_JUDGED_STATES
        val revoke =
            requireNotNull(
                BID_TRANSITIONS[
                    TransitionKey(
                        BidStateTag.DEADLINE_PASSED_UNRECORDED,
                        BidCommandTag.REVOKE_DEADLINE_PASSED,
                    ),
                ],
            )
        revoke.allowedTargets.containsAll(REVOKE_TARGETS.values.map { it.tag }) shouldBe true
        // 의도한 항목 — 「나중에」는 리마인드 시각을 잃었으므로 관심으로 돌아간다(D-7B-4 결정 ⑤ 보충).
        REVOKE_TARGETS[BidStateTag.DEFERRED] shouldBe BidState.Watching
    }

    /**
     * **우회 7 의 값 축**(M18/18E 설계 검토) — 되돌림이 초안을 가진 건을 **뺄 수 있는 상태로**
     * 내려놓지 않는다.
     *
     * 전이표는 이것을 막지 않는다: `REVOKE_DEADLINE_PASSED` 의 허락 도착은 마감 전 **넷 전부**이고,
     * `BID_PLANNED → WATCHING` 을 막는 것은 이 대응표의 **값**뿐이다. 그런데 위 test 가 재는 것은
     * 이 표의 **키**다 — 그래서 값 하나를 `BidState.Watching` 으로 바꾸면 초안을 가진 건이 관심으로
     * 내려오고 그 건을 뺄 수 있게 되는데, 지금까지 아무 단언도 그 변화를 보지 못했다.
     *
     * 뺄 수 있는 집합은 **전이표에서 뽑는다**(손으로 적으면 표와 갈린다). 모집단이 비면 공허한
     * 참이 되므로 둘이 비지 않았음을 함께 잰다.
     */
    @Test
    fun `되돌림 도착표의 값 축 — 뺄 수 있는 상태로 돌아가는 항목은 출발도 뺄 수 있는 상태다`() {
        val removable =
            BID_TRANSITIONS.keys
                .filter { it.command == BidCommandTag.REMOVE_FROM_BID_BOX }
                .map { it.from }
                .toSet()
        val landingInRemovable = REVOKE_TARGETS.filterValues { it.tag in removable }.keys

        removable.isEmpty() shouldBe false
        landingInRemovable.isEmpty() shouldBe false
        (landingInRemovable - removable) shouldBe emptySet()
    }

    // --- 소유 경계 -------------------------------------------------------------

    @Test
    fun `남의 건은 읽히지 않는다`() {
        val store = FakeBidCaseStore()
        val case = store.seed(other, notice, BidKind.REAL, BidState.Watching)
        workflow(store).read(mine, case.id) shouldBe null
    }

    @Test
    fun `남의 건에는 전이가 걸리지 않는다 — 건 부재와 같은 답이다`() {
        val store = FakeBidCaseStore()
        val case = store.seed(other, notice, BidKind.REAL, BidState.Watching)
        val result =
            workflow(store).command(
                mine,
                case.id,
                BidCommand.Skip(bidvector.bidding.SkipReason("아님")),
                BidActor.User(mine),
            )
        result shouldBe BidCommandResult.CaseNotFound
        // 남의 건의 상태가 그대로다 — 쓰기가 일어나지 않았다.
        store.stateOf(case.id) shouldBe BidState.Watching
    }

    @Test
    fun `남의 건의 타임라인도 보이지 않는다`() {
        val store = FakeBidCaseStore()
        val case = store.seed(other, notice, BidKind.REAL, BidState.Watching)
        workflow(store).timeline(mine, case.id) shouldBe null
    }

    @Test
    fun `목록은 자기 계정의 그 종류만 낸다`() {
        val store = FakeBidCaseStore()
        store.seed(mine, notice, BidKind.REAL, BidState.Watching)
        store.seed(mine, NoticeKey("R26BK0000002", NoticeRound.of("000")), BidKind.PAPER, BidState.Watching)
        store.seed(other, NoticeKey("R26BK0000003", NoticeRound.of("000")), BidKind.REAL, BidState.Watching)

        val real = workflow(store).list(mine, BidKind.REAL, null)
        real.map { it.case.kind } shouldBe listOf(BidKind.REAL)
        real.single().case.notice shouldBe notice
    }

    // --- 증빙 보관 기한(R-5) ---------------------------------------------------

    @Test
    fun `증빙이 있으면 보관 기한이 제출일 기준 3년이다`() {
        val store = FakeBidCaseStore()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.BidPlanned)
        val result =
            workflow(store).command(
                mine,
                case.id,
                BidCommand.RecordBid(submission(EvidenceRef("doc-1")), evidenceRetainUntil = null),
                BidActor.User(mine),
            )
        result.shouldBeInstanceOf<BidCommandResult.Processed>()
        val outcome = result.outcome
        outcome.shouldBeInstanceOf<TransitionOutcome.Accepted>()
        val effect = outcome.effect
        effect.shouldBeInstanceOf<TransitionEffect.RecordWritten>()
        // 제출 시각 2026-10-21T04:00Z = KST 2026-10-21 13:00 → 2029-10-21
        effect.record.evidenceRetainUntil shouldBe LocalDate.of(2029, 10, 21)
    }

    @Test
    fun `호출부가 보낸 보관 기한은 정책이 덮는다`() {
        val store = FakeBidCaseStore()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.BidPlanned)
        val result =
            workflow(store).command(
                mine,
                case.id,
                BidCommand.RecordBid(
                    submission(EvidenceRef("doc-1")),
                    evidenceRetainUntil = LocalDate.of(2026, 10, 22),
                ),
                BidActor.User(mine),
            )
        result.shouldBeInstanceOf<BidCommandResult.Processed>()
        val outcome = result.outcome
        outcome.shouldBeInstanceOf<TransitionOutcome.Accepted>()
        val effect = outcome.effect
        effect.shouldBeInstanceOf<TransitionEffect.RecordWritten>()
        effect.record.evidenceRetainUntil shouldBe LocalDate.of(2029, 10, 21)
    }

    @Test
    fun `증빙이 없으면 보관 기한도 없다`() {
        val store = FakeBidCaseStore()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.BidPlanned)
        val result =
            workflow(store).command(
                mine,
                case.id,
                BidCommand.RecordBid(submission(), evidenceRetainUntil = LocalDate.of(2030, 1, 1)),
                BidActor.User(mine),
            )
        result.shouldBeInstanceOf<BidCommandResult.Processed>()
        val outcome = result.outcome
        outcome.shouldBeInstanceOf<TransitionOutcome.Accepted>()
        val effect = outcome.effect
        effect.shouldBeInstanceOf<TransitionEffect.RecordWritten>()
        effect.record.evidenceRetainUntil shouldBe null
    }

    // --- 응답이 서버 판정을 싣는다 ---------------------------------------------

    @Test
    fun `다음 확인 시점과 지난 일정 경고를 서버가 실어 보낸다`() {
        val store = FakeBidCaseStore()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.Watching)
        val view = workflow(store).read(mine, case.id)
        requireNotNull(view)
        view.nextCheckpoint shouldBe NextCheckpoint.At(deadline, CheckpointKind.DEADLINE)
        view.overdue shouldBe false
        view.reconciliationCandidate shouldBe false
    }

    @Test
    fun `대사 후보는 투찰 기록됨 실투찰 건에만 선다`() {
        val store = FakeBidCaseStore()
        val real = store.seed(mine, notice, BidKind.REAL, BidState.BidRecorded)
        val paper =
            store.seed(
                mine,
                NoticeKey("R26BK0000009", NoticeRound.of("000")),
                BidKind.PAPER,
                BidState.BidRecorded,
            )
        workflow(store).read(mine, real.id)!!.reconciliationCandidate shouldBe true
        workflow(store).read(mine, paper.id)!!.reconciliationCandidate shouldBe false
    }

    // --- 전이 거부와 경합 -------------------------------------------------------

    @Test
    fun `표에 없는 전이는 거부로 돌아온다`() {
        val store = FakeBidCaseStore()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.Won)
        val result =
            workflow(store).command(
                mine,
                case.id,
                BidCommand.AwaitOpening(now),
                BidActor.User(mine),
            )
        result.shouldBeInstanceOf<BidCommandResult.Processed>()
        val outcome = result.outcome
        outcome.shouldBeInstanceOf<TransitionOutcome.Rejected>()
        outcome.reason shouldBe RejectionReason.InvalidTransition
        outcome.reason.isForbiddenTransition() shouldBe true
    }

    @Test
    fun `시스템 전용 전이는 사용자 주체로 거부된다`() {
        val store = FakeBidCaseStore()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.Watching)
        val result =
            workflow(store).command(
                mine,
                case.id,
                BidCommand.ReceivePriceMenu(bidvector.bidding.PriceMenuRef("menu-1")),
                BidActor.User(mine),
            )
        result.shouldBeInstanceOf<BidCommandResult.Processed>()
        val outcome = result.outcome
        outcome.shouldBeInstanceOf<TransitionOutcome.Rejected>()
        outcome.reason shouldBe RejectionReason.ActorNotPermitted
    }

    @Test
    fun `읽기와 저장 사이에 다른 전이가 끼면 경합으로 떨어진다`() {
        val store = FakeBidCaseStore()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.Watching)
        // 이 use case 는 매번 신선하게 읽으므로, 경합은 **읽은 뒤 저장 전에** 끼어야 재현된다.
        store.interleaveBeforeApply = true
        val result =
            workflow(store).command(
                mine,
                case.id,
                BidCommand.Skip(bidvector.bidding.SkipReason("중복")),
                BidActor.User(mine),
            )
        result shouldBe BidCommandResult.VersionConflict
    }

    @Test
    fun `같은 공고에 두 번 담아도 건은 하나다`() {
        val store = FakeBidCaseStore()
        val first = workflow(store).open(mine, notice, BidKind.REAL)
        val second = workflow(store).open(mine, notice, BidKind.REAL)
        second.view.case.id shouldBe first.view.case.id
        first.created shouldBe true
        second.created shouldBe false
        store.countOf(mine) shouldBe 1
    }

    // --- 공고 읽기 투영(M14/14E) -----------------------------------------------

    /**
     * **두 사실이 다른 값으로 선다.** 행이 없는 것(파기 · 미수집)과 행은 있고 제목 칸이 빈 것을
     * 한 값으로 접으면 화면이 사유를 말할 수 없다 — 알림함이 같은 자리에서 같은 결론에 닿았다.
     *
     * 한 test 에서 **나란히** 잰다: 둘을 따로 재면 「둘 다 `null` 을 내는」 구현이 두 단언을 모두
     * 지나간다.
     */
    @Test
    fun `공고 행 없음과 제목 칸 빔이 다른 값으로 선다`() {
        val titled = NoticeKey("R00TEST0000002", NoticeRound.of("000"))
        val untitled = NoticeKey("R00TEST0000003", NoticeRound.of("000"))
        val store = FakeBidCaseStore()
        val missing = store.seed(mine, notice, BidKind.REAL, BidState.Watching) // 공고 행이 없는 건
        val withTitle = store.seed(mine, titled, BidKind.REAL, BidState.Watching)
        val withoutTitle = store.seed(mine, untitled, BidKind.REAL, BidState.Watching)
        val rows =
            mapOf(
                titled to NoticeProjection("세종시 도로 보수", "세종특별자치시", "조달청", openStatus, "000"),
                untitled to NoticeProjection(null, "행정안전부", null, openStatus, "000"),
            )

        val flow = workflow(store, RecordingProjections(rows))

        // 행이 없다 — 값 자체가 null 이다.
        flow.read(mine, missing.id)?.notice shouldBe null
        // 행이 있고 칸이 차 있다.
        flow.read(mine, withTitle.id)?.notice shouldBe
            NoticeProjection("세종시 도로 보수", "세종특별자치시", "조달청", openStatus, "000")
        // 행은 있고 제목 칸이 비었다 — **값은 있고** 칸만 null 이다.
        val blank = flow.read(mine, withoutTitle.id)?.notice
        requireNotNull(blank)
        blank.title shouldBe null
        blank.demandAgencyName shouldBe "행정안전부"
        blank.noticeAgencyName shouldBe null
    }

    /**
     * 목록은 **키 집합으로 한 번** 묻는다 — 건마다 묻는 구현이면 호출이 건 수만큼이고 각 호출의
     * 키가 하나다. 계수와 **키 집합**을 함께 재야 「한 번 부르고 결과를 버리는」 꼴도 걸린다.
     */
    @Test
    fun `목록은 공고 투영을 건마다 묻지 않고 키 집합으로 한 번 묻는다`() {
        val second = NoticeKey("R00TEST0000004", NoticeRound.of("000"))
        val third = NoticeKey("R00TEST0000005", NoticeRound.of("000"))
        val store = FakeBidCaseStore()
        store.seed(mine, notice, BidKind.REAL, BidState.Watching)
        store.seed(mine, second, BidKind.REAL, BidState.Watching)
        store.seed(mine, third, BidKind.REAL, BidState.Watching)
        val projections =
            RecordingProjections(mapOf(second to NoticeProjection("둘째 공고", null, null, openStatus, "000")))

        val listed = workflow(store, projections).list(mine, BidKind.REAL, null)

        listed.size shouldBe 3
        projections.calls.size shouldBe 1
        projections.calls.single() shouldBe setOf(notice, second, third)
        listed.single { it.case.notice == second }.notice shouldBe
            NoticeProjection("둘째 공고", null, null, openStatus, "000")
        listed.filter { it.notice == null }.map { it.case.notice }.toSet() shouldBe setOf(notice, third)
    }

    /** 담기 응답도 같은 칸을 싣는다 — 담은 직후의 카드가 제목 없이 서지 않는다. */
    @Test
    fun `담기 응답에도 공고 표시 칸이 실린다`() {
        val store = FakeBidCaseStore()
        val projections =
            RecordingProjections(mapOf(notice to NoticeProjection("담은 공고", "수요기관", "공고기관", openStatus, "000")))

        workflow(store, projections).open(mine, notice, BidKind.REAL).view.notice shouldBe
            NoticeProjection("담은 공고", "수요기관", "공고기관", openStatus, "000")
    }

    @Test
    fun `전이가 타임라인 한 줄을 남기고 주체 종류를 적는다`() {
        val store = FakeBidCaseStore()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.Watching)
        workflow(store).command(
            mine,
            case.id,
            BidCommand.Skip(bidvector.bidding.SkipReason("면허 불일치")),
            BidActor.User(mine),
        )
        val entries = workflow(store).timeline(mine, case.id)
        requireNotNull(entries)
        entries.size shouldBe 1
        entries.single().toState shouldBe BidStateTag.SKIPPED
        entries.single().actorKind shouldBe ActorKind.USER
        entries.single().reason shouldBe "면허 불일치"
    }
}
