package bidvector.adapters.bidding

import bidvector.bidding.BidAmountOrigin
import bidvector.bidding.BidCommand
import bidvector.bidding.BidKind
import bidvector.sharedkernel.Currency
import bidvector.sharedkernel.VatTreatment
import bidvector.workflow.bidding.BidActor
import bidvector.workflow.bidding.BidCommandResult
import io.kotest.matchers.shouldBe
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
        val mine = account("worksheet-a")
        val key = notice("ws-1")
        seedNotice(key, deadline = now.plusSeconds(86_400))
        val opened = workflow().open(mine, key, BidKind.REAL)
        val caseId = opened.view.case.id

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
        val mine = account("worksheet-b")
        val key = notice("ws-2")
        seedNotice(key, deadline = now.plusSeconds(86_400))
        val opened = workflow().open(mine, key, BidKind.REAL)
        val caseId = opened.view.case.id
        workflow().draft(mine, caseId, amount(1_000_000L), now, BidActor.User(mine))
        workflow()
            .command(mine, caseId, BidCommand.RecordBid(submission(), evidenceRetainUntil = null), BidActor.User(mine))
            .shouldBeInstanceOf<BidCommandResult.Processed>()

        val entry = requireNotNull(reader.record(mine, caseId))

        entry.submission.amount.currency shouldBe Currency.KRW
        entry.retroactive shouldBe false
    }

    @Test
    fun `남의 건의 초안과 기록은 id 를 알아도 읽히지 않는다`() {
        val mine = account("worksheet-c")
        val other = account("worksheet-d")
        val key = notice("ws-3")
        seedNotice(key, deadline = now.plusSeconds(86_400))
        val opened = workflow().open(mine, key, BidKind.REAL)
        val caseId = opened.view.case.id
        workflow().draft(mine, caseId, amount(1_000_000L), now, BidActor.User(mine))
        workflow().command(
            mine,
            caseId,
            BidCommand.RecordBid(submission(), evidenceRetainUntil = null),
            BidActor.User(mine),
        )

        reader.latestDraft(other, caseId) shouldBe null
        reader.record(other, caseId) shouldBe null
    }

    @Test
    fun `아직 담지 않은 건의 초안과 기록은 없다`() {
        val mine = account("worksheet-e")
        val key = notice("ws-4")
        seedNotice(key, deadline = now.plusSeconds(86_400))
        val opened = workflow().open(mine, key, BidKind.REAL)

        reader.latestDraft(mine, opened.view.case.id) shouldBe null
        reader.record(mine, opened.view.case.id) shouldBe null
    }
}
