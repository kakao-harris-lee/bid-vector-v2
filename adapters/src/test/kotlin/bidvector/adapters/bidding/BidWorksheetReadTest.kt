package bidvector.adapters.bidding

import bidvector.bidding.BidAmountOrigin
import bidvector.bidding.BidCaseId
import bidvector.bidding.BidCommand
import bidvector.bidding.BidKind
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.Currency
import bidvector.sharedkernel.VatTreatment
import bidvector.workflow.bidding.BidActor
import bidvector.workflow.bidding.BidCommandResult
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test

/**
 * 담아 둔 초안·적어 둔 기록의 **되읽기**(M17/17D ②) — 지금까지 둘은 쓰기 전용이었다.
 *
 * 축 넷.
 *  ① **마지막 제시를 읽는다** — 초안은 추가 전용이라 한 건에 행이 여럿이고, 제출 폼이 다시 채울 것은
 *    마지막이다. 첫 행을 읽는 구현이 초록으로 지나지 않게 **둘을 쌓고** 잰다.
 *  ② **값이 basis 와 함께 온다** — 금액만 복원하고 통화·과세·출처를 잃으면 화면이 그 수를 해석할
 *    근거가 없다(R-BASIS-06).
 *  ③ **남의 건은 `null`** — 포트가 계정을 서명으로 받고, 없는 건과 남의 건이 같은 답이다.
 *  ④ **없으면 `null`** — 건은 있는데 아직 담지 않은 갈래가 예외가 아니다(업무 흐름의 정상 상태다).
 */
class BidWorksheetReadTest : BidCaseDbFixture() {
    private val reader get() = JdbcBidWorksheetRead(dataSource())

    @Test
    fun `초안 되읽기는 마지막 제시를 basis 와 함께 낸다`() {
        val (mine, caseId) = openCase("a")

        workflow()
            .draft(mine, caseId, amount(1_000_000L), now, BidActor.User(mine))
            .shouldBeInstanceOf<BidCommandResult.Processed>()
        workflow()
            .draft(mine, caseId, amount(2_500_000L), now, BidActor.User(mine))
            .shouldBeInstanceOf<BidCommandResult.Processed>()

        val draft = requireNotNull(reader.latestDraft(mine, caseId))

        draft.amount.won shouldBe 2_500_000L
        draft.amount.currency shouldBe Currency.KRW
        draft.amount.vatTreatment shouldBe VatTreatment.INCLUSIVE
        draft.amount.origin shouldBe BidAmountOrigin.OperatorEntered
        // 공고 스냅샷은 **서버가 뜬 판 번호**다 — 요청이 실어 온 값이 아니다.
        draft.snapshot.noticeRevisionNumber shouldBe 1L
    }

    @Test
    fun `기록 되읽기는 제출 진술과 확인 시각을 함께 낸다`() {
        val (mine, caseId) = openCase("b")
        draftThenRecord(mine, caseId)

        val entry = requireNotNull(reader.record(mine, caseId))

        entry.submission.amount.currency shouldBe Currency.KRW
        entry.retroactive shouldBe false
    }

    @Test
    fun `남의 건의 초안과 기록은 id 를 알아도 읽히지 않는다`() {
        val (mine, caseId) = openCase("c")
        val other = account("worksheet-d")
        draftThenRecord(mine, caseId)

        reader.latestDraft(other, caseId) shouldBe null
        reader.record(other, caseId) shouldBe null
    }

    @Test
    fun `아직 담지 않은 건의 초안과 기록은 없다`() {
        val (mine, caseId) = openCase("e")

        reader.latestDraft(mine, caseId) shouldBe null
        reader.record(mine, caseId) shouldBe null
    }

    /**
     * 건 하나를 연다. **접미사가 격리다** — 네 test 가 한 DB 를 공유하므로 계정과 공고를 함께
     * 가르지 않으면 한 test 가 다른 test 의 행을 읽고, 그때 「마지막 제시」 단언이 남의 행을 센다.
     *
     * **계정 id 와 건 id 를 같은 수로 자라게 두지 않는다**(vr r1 F-2). 둘이 같으면 되읽기 질의의
     * 바인드 자리를 교환해도(`account_id = caseId AND case_id = account`) 같은 행이 잡혀, 남의 건을
     * 읽는 길이 열려도 이 test 들이 초록이다(실측 변이 M16). 메우는 계정 하나를 먼저 지어 두 수열을
     * 벌리고, **벌어졌다는 사실을 단언한다** — 단언이 없으면 fixture 가 다시 붙어도 조용하다.
     * 교환을 붉히는 것은 격리 단언이 아니라 **①② 의 양성 단언**이다(교환하면 내 건도 `null` 이 된다).
     */
    private fun openCase(suffix: String): Pair<AccountId, BidCaseId> {
        account("worksheet-$suffix-filler")
        val mine = account("worksheet-$suffix")
        val key = notice("ws-$suffix")
        seedNotice(key, deadline = now.plusSeconds(86_400))
        val caseId =
            workflow()
                .open(mine, key, BidKind.REAL)
                .view.case.id
        withClue("계정 id 와 건 id 가 같은 수면 바인드 자리 교환이 이 test 들에 보이지 않는다") {
            mine.value shouldNotBe caseId.value
        }
        return mine to caseId
    }

    /** 담고 적은 **뒤**가 출발선인 test 둘의 공통 걸음 — 되읽기가 읽을 것을 만든다. */
    private fun draftThenRecord(
        mine: AccountId,
        caseId: BidCaseId,
    ) {
        workflow().draft(mine, caseId, amount(1_000_000L), now, BidActor.User(mine))
        workflow()
            .command(mine, caseId, BidCommand.RecordBid(submission(), evidenceRetainUntil = null), BidActor.User(mine))
            .shouldBeInstanceOf<BidCommandResult.Processed>()
    }
}
