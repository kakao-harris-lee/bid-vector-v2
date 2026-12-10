package bidvector.bidding

import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * 「진행 중 투찰」 분류(M17/17D ④) — **집합을 양쪽에서 고정한다.**
 *
 * 차지하는 다섯을 열거하는 것만으로는 부족하다: 새 상태가 늘면 기본값이 `false` 인 쪽으로 조용히
 * 들어가고 그 분류가 틀렸을 때 아무것도 붉지 않는다. 그래서 **차지하지 않는 열을 함께 열거**해
 * `entries` 전수가 두 집합의 합집합과 같은지를 잰다 — 상태를 더하면 둘 중 하나에 적어야 하고,
 * 적는 순간 「이 상태가 여력을 차지하는가」를 사람이 판단한 것이 된다.
 *
 * 분류 자체의 소진 `when` 은 컴파일이 지키고, 이 test 는 **그 답이 무엇인지**를 지킨다.
 */
class ActiveBidCapacityTest {
    private val occupying =
        listOf(
            BidStateTag.BID_PLANNED,
            BidStateTag.BID_RECORDED,
            BidStateTag.AWAITING_OPENING,
            BidStateTag.OPENED_PROVISIONAL_FIRST,
            BidStateTag.UNDER_QUALIFICATION_REVIEW,
        )

    private val notOccupying =
        listOf(
            BidStateTag.WATCHING,
            BidStateTag.DEFERRED,
            BidStateTag.PRICE_RECEIVED,
            BidStateTag.OPENED_OUT_OF_RANK,
            BidStateTag.WON,
            BidStateTag.LOST,
            BidStateTag.FAILED_OR_REBID,
            BidStateTag.SKIPPED,
            // M18/18E — 담기를 취소한 건이라 애초에 투찰 결정이 없었다. 그래서 진행 중 건수의
            // 서버 제안값도 뺀 건을 세지 않는다(그 계수가 이 분류를 그대로 쓴다).
            BidStateTag.REMOVED_FROM_BID_BOX,
            BidStateTag.DEADLINE_PASSED_UNRECORDED,
        )

    @Test
    fun `상태 전수가 차지함과 차지하지 않음 둘로 정확히 갈린다`() {
        (occupying + notOccupying) shouldContainExactlyInAnyOrder BidStateTag.entries
    }

    @Test
    fun `투찰에 들어갔고 결과가 확정되지 않은 상태가 여력을 차지한다`() {
        occupying.forEach { it.occupiesBidCapacity shouldBe true }
    }

    @Test
    fun `결정 전과 종료 상태는 여력을 차지하지 않는다`() {
        notOccupying.forEach { it.occupiesBidCapacity shouldBe false }
    }

    /**
     * **입찰함 밖의 상태는 투찰 여력을 차지하지 않는다**(계약 갱신 ② D-29 ②).
     *
     * 기본 읽기(상태를 고르지 않은 건 목록)의 호출자는 **둘**이다 — 목록 표면과 「진행 중 투찰
     * 건수」의 서버 제안값이다. 뒤쪽은 그 목록을 받아 이 분류로 세므로, **입찰함 밖인데 여력을
     * 차지하는** 상태가 생기면 그 건이 목록에서 아예 빠져 목록의 계수와 선언값이 갈린다 —
     * `BidWorksheetQuery.activeBidSuggestion` 의 KDoc 이 「그 자리를 쓰는 이유」로 든 바로 그 결함의
     * 재발이다. 위 두 집합은 그 교차를 보지 못한다(둘 다 분류 자체만 본다).
     *
     * 두 집합이 **비지 않았음**을 함께 재서 공허한 교집합으로 초록이 되는 길을 막는다.
     */
    @Test
    fun `입찰함 밖의 상태는 투찰 여력을 차지하지 않는다`() {
        val occupyingTags = BidStateTag.entries.filter { it.occupiesBidCapacity }.toSet()

        OUT_OF_BID_BOX_STATES.isEmpty() shouldBe false
        occupyingTags.isEmpty() shouldBe false
        (OUT_OF_BID_BOX_STATES intersect occupyingTags) shouldBe emptySet()
    }
}
