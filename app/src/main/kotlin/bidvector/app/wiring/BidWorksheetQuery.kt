package bidvector.app.wiring

import bidvector.bidding.BidCaseId
import bidvector.bidding.BidDraft
import bidvector.bidding.BidKind
import bidvector.bidding.BidRecordEntry
import bidvector.bidding.occupiesBidCapacity
import bidvector.bidding.tag
import bidvector.sharedkernel.AccountId
import bidvector.workflow.bidding.BidCaseStorePort
import bidvector.workflow.bidding.BidWorksheetReadPort

/**
 * 워크시트가 재접속 뒤 읽는 것들(M17/17D ② · ④) — **읽기 전용 조회기**다. 제한 층(controller)은
 * 포트를 직접 받지 못하므로(`app.http.denied-types`) 이 자리를 지난다(`NotificationInboxQuery`·
 * `StrategyQuery` 관례).
 *
 * 세 메서드 전부 **주체를 첫 인자로** 받는다(15A). 세션에서 계정을 꺼낼 길이 이 class 에 없다.
 */
class BidWorksheetQuery(
    private val worksheet: BidWorksheetReadPort,
    private val cases: BidCaseStorePort,
) {
    fun latestDraft(
        account: AccountId,
        caseId: BidCaseId,
    ): BidDraft? = worksheet.latestDraft(account, caseId)

    fun record(
        account: AccountId,
        caseId: BidCaseId,
    ): BidRecordEntry? = worksheet.record(account, caseId)

    /**
     * 「진행 중 투찰 건수」의 **서버 제안값**(리뷰 §7.5) — 분류는 도메인이 든다
     * ([occupiesBidCapacity] 의 소진 `when`). 이 자리가 자기 상태 목록을 들지 않는 것이 요점이다:
     * 들면 상태가 늘 때 두 자리가 어긋난다.
     *
     * **실투찰만 센다.** 페이퍼 건은 연습이고 여력을 차지하지 않는다 — 같은 목록에 섞지 않는
     * §6.1 의 규율이 계수에도 걸린다.
     */
    fun activeBidSuggestion(account: AccountId): Int =
        cases
            .list(account, BidKind.REAL, state = null)
            .count { it.state.tag.occupiesBidCapacity }
}
