package bidvector.workflow.bidding

import bidvector.bidding.BidCaseId
import bidvector.bidding.BidCommand
import bidvector.bidding.BidCommandTag
import bidvector.bidding.BidKind
import bidvector.bidding.BidState
import bidvector.bidding.BidStateTag
import bidvector.bidding.NextCheckpoint
import bidvector.bidding.NoticeKey
import bidvector.bidding.RejectionReason
import bidvector.bidding.SkipReason
import bidvector.bidding.TransitionOutcome
import bidvector.bidding.tag
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.NoticeRound
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * 담기 취소 축(M18/18E) — **빼기는 자기 명령이고 되살림은 담기의 문 안에서 일어난다**(계약 갱신 ①
 * D-12). 그래서 이 파일의 단언은 둘로 갈린다: 빼기는 `command` 로, 되살림은 `open` 으로 잰다.
 *
 * 실 DB 축(경합 · 어휘 CHECK)은 `adapters` 쪽이 따로 잰다 — 여기는 fake 라 「use case 가 무엇을
 * 거는가」까지만 증명한다.
 */
class BidCaseRemovalTest {
    private val now = Instant.parse("2026-12-10T04:00:00Z")
    private val mine = AccountId(1L)
    private val notice = NoticeKey("R00TEST0000001", NoticeRound.of("000"))
    private val future = now.plusSeconds(1800)
    private val remindAt = now.plusSeconds(3600)

    private fun flow(
        store: FakeBidCaseStore,
        deadline: Instant? = future,
    ) = bidCaseWorkflow(store, now, deadline)

    private fun remove(
        store: FakeBidCaseStore,
        caseId: BidCaseId,
    ) = flow(store).command(mine, caseId, BidCommand.RemoveFromBidBox, BidActor.User(mine))

    /**
     * 꼬리표마다 대표값 하나 — **룩업표**다(`BidCaseRow.PAYLOAD_FREE` 와 같은 모양). 소진 `when` 으로
     * 적으면 분기 수가 복잡도 상한을 넘고, 표에 빠진 꼬리표는 아래 전수 test 가 **그 자리에서
     * 터뜨린다**(`BidStateTag.entries` 를 돌며 조회하므로 빠뜨림이 조용할 수 없다). `bidding` 모듈의
     * 같은 목록을 빌리지 못하는 이유는 그것이 그 모듈의 test source set 에 있어서다.
     */
    private val stateInstances: Map<BidStateTag, BidState> =
        mapOf(
            BidStateTag.WATCHING to BidState.Watching,
            BidStateTag.DEFERRED to BidState.Deferred(remindAt),
            BidStateTag.PRICE_RECEIVED to BidState.PriceReceived,
            BidStateTag.BID_PLANNED to BidState.BidPlanned,
            BidStateTag.BID_RECORDED to BidState.BidRecorded,
            BidStateTag.AWAITING_OPENING to BidState.AwaitingOpening(now.plusSeconds(7_200)),
            BidStateTag.OPENED_PROVISIONAL_FIRST to BidState.OpenedProvisionalFirst,
            BidStateTag.OPENED_OUT_OF_RANK to BidState.OpenedOutOfRank,
            BidStateTag.UNDER_QUALIFICATION_REVIEW to BidState.UnderQualificationReview(now.plusSeconds(86_400)),
            BidStateTag.WON to BidState.Won,
            BidStateTag.LOST to BidState.Lost,
            BidStateTag.FAILED_OR_REBID to BidState.FailedOrRebid,
            BidStateTag.SKIPPED to BidState.Skipped(SkipReason("면허 불일치")),
            BidStateTag.REMOVED_FROM_BID_BOX to BidState.RemovedFromBidBox,
            BidStateTag.DEADLINE_PASSED_UNRECORDED to BidState.DeadlinePassedUnrecorded,
        )

    private fun instanceOf(tag: BidStateTag) = requireNotNull(stateInstances[tag]) { "대표값이 없는 꼬리표다: $tag" }

    // --- 빼기 -----------------------------------------------------------------

    /** D-3 — 사유를 묻지 않으므로 타임라인의 사유 칸이 **빈다**(건너뜀과 가르는 자리다). */
    @Test
    fun `담기만 한 건을 빼면 입찰함 밖이 되고 타임라인에 사유 없는 한 줄이 남는다`() {
        val store = FakeBidCaseStore()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.Watching, deadlineAt = future)

        remove(store, case.id).shouldBeInstanceOf<BidCommandResult.Processed>()
        store.stateOf(case.id) shouldBe BidState.RemovedFromBidBox

        val line = flow(store).timeline(mine, case.id)!!.single()
        line.command shouldBe BidCommandTag.REMOVE_FROM_BID_BOX.name
        line.fromState shouldBe BidStateTag.WATCHING
        line.toState shouldBe BidStateTag.REMOVED_FROM_BID_BOX
        line.reason shouldBe null
        line.retroactive shouldBe false
    }

    /** D-13 — 뺀 건에는 다음 확인 시점이 서지 않는다(입찰함 밖이라 그 마감은 이 사람의 할 일이 아니다). */
    @Test
    fun `뺀 건의 다음 확인 시점은 없음이다`() {
        val store = FakeBidCaseStore()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.RemovedFromBidBox, deadlineAt = future)

        flow(store).read(mine, case.id)!!.nextCheckpoint shouldBe NextCheckpoint.None
    }

    /** D-11 — 초안을 가진 건은 빠지지 않는다. 거부는 **금지 전이**이고 주체 거부가 아니다. */
    @Test
    fun `초안을 가진 건은 빼지 못한다`() {
        val store = FakeBidCaseStore()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.BidPlanned, deadlineAt = future)

        val outcome = remove(store, case.id).shouldBeInstanceOf<BidCommandResult.Processed>().outcome
        outcome.shouldBeInstanceOf<TransitionOutcome.Rejected>().reason shouldBe RejectionReason.InvalidTransition
        store.stateOf(case.id) shouldBe BidState.BidPlanned
    }

    /** 우회 13 — 빼기는 멱등이 아니다(담기만 멱등이다). 둘째 요청은 그 행이 없어 거부된다. */
    @Test
    fun `빼기를 두 번 보내면 둘째는 거부된다`() {
        val store = FakeBidCaseStore()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.Watching, deadlineAt = future)

        remove(store, case.id)
        val second = remove(store, case.id).shouldBeInstanceOf<BidCommandResult.Processed>().outcome
        second.shouldBeInstanceOf<TransitionOutcome.Rejected>().reason shouldBe RejectionReason.InvalidTransition
    }

    // --- 되살림 — 담기의 문 안에서(D-12) ----------------------------------------

    @Test
    fun `뺀 건을 다시 담으면 같은 건이 관심으로 되살아난다`() {
        val store = FakeBidCaseStore()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.Watching, deadlineAt = future)
        remove(store, case.id)

        val opened = flow(store).open(mine, notice, BidKind.REAL)

        opened.view.case.id shouldBe case.id
        opened.view.case.state shouldBe BidState.Watching
        // 행을 새로 만든 것이 아니므로 「새로 담았다」가 아니다 — HTTP 는 200 이다.
        opened.created shouldBe false
        store.countOf(mine) shouldBe 1
        flow(store).timeline(mine, case.id)!!.map { it.command } shouldBe
            listOf(BidCommandTag.REMOVE_FROM_BID_BOX.name, BidCommandTag.RESTORE_TO_BID_BOX.name)
    }

    /**
     * **겹친 담기의 패자는 다시 읽어 한 번 더 묻는다**(계약 갱신 ② D-27 ① — 재지 않은 분기의 증인).
     *
     * 이중체의 끼임 자리(`interleaveBeforeApply`)는 판만 올리고 상태를 바꾸지 않으므로, 다시 읽은
     * 값이 **여전히 뺀 건**이라 재시도가 실제로 일을 한다. 그래서 재시도 분기를 지우면 응답이
     * 「뺀 건」으로 갈리고 이 단언이 붉는다 — 앞 판은 그 분기를 지워도 전건이 초록이었다.
     */
    @Test
    fun `되살림이 판 충돌을 만나면 다시 읽어 한 번 더 묻는다`() {
        val store = FakeBidCaseStore()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.RemovedFromBidBox, deadlineAt = future)
        store.interleaveBeforeApply = true

        val opened = flow(store).open(mine, notice, BidKind.REAL)

        opened.view.case.state shouldBe BidState.Watching
        // 전이는 **한 줄**이다 — 끼임이 판만 올렸으므로 되살림이 두 번 쓰이지 않는다.
        flow(store).timeline(mine, case.id)!!.map { it.command } shouldBe
            listOf(BidCommandTag.RESTORE_TO_BID_BOX.name)
    }

    /**
     * **일반 명령의 문은 되살림을 받지 않는다**(계약 갱신 ② D-26).
     *
     * 되살리는 **함수**는 파일 밖에서 보이지 않지만 되살리는 **명령**과 건에 명령을 거는 일반 문은
     * 둘 다 공개다 — 그래서 담기의 문을 지나지 않는 되살림을 세 줄로 지을 수 있었다(형제 controller
     * 의 본문에서 명령 이름 하나만 바꾼 꼴). 일반 문이 그 명령을 **금지 전이**로 거절하면 되살림이
     * 저장에 닿는 길이 담기의 문 하나가 된다. 새 오류 어휘를 만들지 않는다 — 형제와 같은 사유다.
     *
     * 소유 경계보다 **뒤**에 서는 것도 함께 잰다(남의 건·없는 건은 여전히 건 부재로 떨어진다) —
     * 앞에 두면 존재 여부가 상태 코드로 샌다.
     */
    @Test
    fun `일반 문으로 되살림을 걸면 거절되고 아무것도 쓰이지 않는다`() {
        val store = FakeBidCaseStore()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.RemovedFromBidBox, deadlineAt = future)

        val outcome =
            flow(store)
                .command(mine, case.id, BidCommand.RestoreToBidBox, BidActor.User(mine))
                .shouldBeInstanceOf<BidCommandResult.Processed>()
                .outcome

        outcome.shouldBeInstanceOf<TransitionOutcome.Rejected>().reason shouldBe RejectionReason.InvalidTransition
        store.stateOf(case.id) shouldBe BidState.RemovedFromBidBox
        flow(store).timeline(mine, case.id) shouldBe emptyList()
    }

    /** 같은 명령이 **없는 건**에는 건 부재로 떨어진다 — 거절이 소유 경계보다 뒤에 선다. */
    @Test
    fun `일반 문의 되살림 거절은 소유 경계보다 뒤에 선다`() {
        val store = FakeBidCaseStore()
        val theirs = store.seed(AccountId(2L), notice, BidKind.REAL, BidState.RemovedFromBidBox)

        flow(store).command(mine, theirs.id, BidCommand.RestoreToBidBox, BidActor.User(mine)) shouldBe
            BidCommandResult.CaseNotFound
    }

    /**
     * D-11 — 「나중에」에서 빼면 리마인드 시각이 사라지고, 되살아나도 「관심」이다. 되찾을 값이
     * 없다(타임라인은 꼬리표만 싣는다) — 마감 되돌림이 이미 받아들인 것과 같은 손실이다.
     */
    @Test
    fun `나중에 둔 건을 빼면 리마인드가 사라지고 되살아나면 관심이다`() {
        val store = FakeBidCaseStore()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.Deferred(remindAt), deadlineAt = future)

        remove(store, case.id)
        store.stateOf(case.id) shouldBe BidState.RemovedFromBidBox

        val reopened = flow(store).open(mine, notice, BidKind.REAL)
        reopened.view.case.state shouldBe BidState.Watching
    }

    /**
     * 우회 3 — 되살림으로 건너뛴 건·마감 지난 건을 되돌리는 길이 생기지 않는다. use case 는 상태를
     * **묻지 않고** 되살림을 걸고 전이표가 거부하므로, 「어느 상태에서 되살아나는가」의 정본이 표
     * 하나다. 그 성질을 **꼬리표 전수**로 잰다.
     */
    @Test
    fun `다시 담아도 그대로다 — 뺀 건만 되살아난다`() {
        for (tag in BidStateTag.entries) {
            val store = FakeBidCaseStore()
            val seeded = store.seed(mine, notice, BidKind.REAL, instanceOf(tag), deadlineAt = future)

            val opened = flow(store).open(mine, notice, BidKind.REAL)

            val expected = if (tag == BidStateTag.REMOVED_FROM_BID_BOX) BidStateTag.WATCHING else tag
            opened.view.case.id shouldBe seeded.id
            opened.created shouldBe false
            opened.view.case.state.tag shouldBe expected
            store.stateOf(seeded.id).tag shouldBe expected
        }
    }

    /**
     * D-12 의 **순서** — 되살림이 마감 판정보다 먼저다. 그래서 마감이 지난 공고를 다시 담으면 한
     * 응답에서 「마감 지남」이 나온다(새로 담을 때와 같다). 뒤에 두면 되살린 건이 그 요청에서는
     * 「관심」으로 보이고 다음 읽기에서야 마감 지남이 되어, 같은 요청 쌍이 두 답을 준다.
     */
    @Test
    fun `마감이 지난 공고를 다시 담으면 한 응답에서 마감 지남이다`() {
        val store = FakeBidCaseStore()
        store.seed(mine, notice, BidKind.REAL, BidState.RemovedFromBidBox)
        val past = now.minusSeconds(60)

        val opened = flow(store, deadline = past).open(mine, notice, BidKind.REAL)

        opened.view.case.state shouldBe BidState.DeadlinePassedUnrecorded
        opened.created shouldBe false
    }

    /**
     * 우회 6 — 시스템 명령이 뺀 건을 움직이지 않는다. 마감 판정은 뺀 건에도 **시도되지만**
     * `(뺀 건, 마감 지남 판정)` 행이 표에 없어 거부되고 아무것도 쓰이지 않는다. 위 test 와 짝이다:
     * **되살림이 있을 때만** 그 건이 마감 판정을 받는다.
     */
    @Test
    fun `마감 정산은 뺀 건을 움직이지 않는다`() {
        val store = FakeBidCaseStore()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.RemovedFromBidBox)
        val past = now.minusSeconds(60)

        flow(store, deadline = past).read(mine, case.id)!!.case.state shouldBe BidState.RemovedFromBidBox
        store.stateOf(case.id) shouldBe BidState.RemovedFromBidBox
        flow(store, deadline = past).timeline(mine, case.id) shouldBe emptyList()
    }

    // --- 기본 읽기(D-13 ①) ------------------------------------------------------

    /**
     * D-13 ① — 상태를 고르지 않은 목록은 **입찰함 안의 건만** 낸다. 그대로 두면 「뺐다」가 화면의
     * 탭 하나에 달린다. 우회 12 의 반대쪽도 함께 잰다: 상태를 **명시로 고른** 읽기는 뺀 건을 그대로
     * 낸다(자기 기록이다).
     */
    @Test
    fun `기본 목록은 뺀 건을 내지 않고 상태를 명시로 고르면 낸다`() {
        val store = FakeBidCaseStore()
        val kept = store.seed(mine, notice, BidKind.REAL, BidState.Watching, deadlineAt = future)
        val other = NoticeKey("R00TEST0000002", NoticeRound.of("000"))
        val removed = store.seed(mine, other, BidKind.REAL, BidState.RemovedFromBidBox, deadlineAt = future)

        flow(store).list(mine, BidKind.REAL, null).map { it.case.id } shouldBe listOf(kept.id)
        flow(store).list(mine, BidKind.REAL, BidStateTag.REMOVED_FROM_BID_BOX).map { it.case.id } shouldBe
            listOf(removed.id)
    }

    /** D-13 ① — 건 하나의 읽기와 타임라인은 뺀 건을 그대로 낸다(기본 목록만 좁힌다). */
    @Test
    fun `뺀 건도 건 하나로는 읽히고 타임라인도 보인다`() {
        val store = FakeBidCaseStore()
        val case = store.seed(mine, notice, BidKind.REAL, BidState.Watching, deadlineAt = future)
        remove(store, case.id)

        flow(store).read(mine, case.id)!!.case.state shouldBe BidState.RemovedFromBidBox
        flow(store).timeline(mine, case.id)!!.size shouldBe 1
    }
}
