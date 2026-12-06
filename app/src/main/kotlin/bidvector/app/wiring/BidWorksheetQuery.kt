package bidvector.app.wiring

import bidvector.bidding.BidCaseId
import bidvector.bidding.BidDraft
import bidvector.bidding.BidKind
import bidvector.bidding.BidRecordEntry
import bidvector.bidding.occupiesBidCapacity
import bidvector.bidding.tag
import bidvector.sharedkernel.AccountId
import bidvector.workflow.bidding.BidCaseWorkflow
import bidvector.workflow.bidding.BidWorksheetReadPort

/**
 * 워크시트가 재접속 뒤 읽는 것들(M17/17D ② · ④) — 제한 층(controller)은 포트를 직접 받지 못하므로
 * (`app.http.denied-types`) 이 자리를 지난다(`NotificationInboxQuery`·`StrategyQuery` 관례).
 *
 * 앞의 둘은 SELECT 뿐이고, 건수 제안은 **입찰함 목록과 같은 use case** 를 지난다 — 그 use case 는
 * 읽는 길에 **시스템 마감 판정**을 적용한다(계약 D-7B-4 결정 ⑦ 이 GET 에 허락한 그 판정이고,
 * 적용하지 않으면 같은 화면의 두 GET 이 다른 사실을 보인다).
 *
 * 세 메서드 전부 **주체를 첫 인자로** 받는다(15A). 세션에서 계정을 꺼낼 길이 이 class 에 없다.
 */
class BidWorksheetQuery(
    private val worksheet: BidWorksheetReadPort,
    private val bidCases: BidCaseWorkflow,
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
     * 「진행 중 투찰 건수」의 **서버 제안값**(리뷰 §7.5) — **입찰함 목록과 같은 use case** 를 센다
     * (codex r4 M1). 건 저장소를 바로 세던 판에서는 마감이 막 지난 건에서 목록과 답이 갈렸다:
     * 목록 GET 은 **시스템 마감 판정을 적용한 뒤** 세는데 이 계수는 저장된 상태를 그대로 셌다.
     * 워크시트는 두 GET 을 **병렬로** 시작하므로 같은 화면이 「입찰함에서는 마감, 선언값에서는
     * 진행 중」을 함께 보였다.
     *
     * 분류는 도메인이 든다([occupiesBidCapacity] 의 소진 `when`) — 이 자리가 자기 상태 목록을 들지
     * 않는 것이 요점이다. **실투찰만 센다** — 페이퍼 건은 연습이고 여력을 차지하지 않는다(§6.1 의
     * 규율이 계수에도 걸린다).
     *
     * 목록 use case 는 공고 표시 칸까지 조립하므로 계수에는 과한 일을 한다. 그래도 그 자리를 쓴다 —
     * 기준이 둘이 되는 비용이 질의 하나보다 크고, 같은 화면이 이미 그 목록 GET 을 부른다.
     */
    fun activeBidSuggestion(account: AccountId): Int =
        bidCases
            .list(account, BidKind.REAL, state = null)
            .count { it.case.state.tag.occupiesBidCapacity }
}
