package bidvector.adapters.bidding

import bidvector.bidding.BidCommand
import bidvector.bidding.BidKind
import bidvector.bidding.BidStateTag
import bidvector.bidding.tag
import bidvector.workflow.bidding.BidActor
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * **출하 필터를 실 DB 위에서 잰다**(계약 갱신 ② D-24).
 *
 * 기본 목록에서 뺀 건을 거르는 것은 `BiddingSql.SELECT_CASES` 의 `AND state <> ALL (?::text[])` 한
 * 절과 `JdbcBidCaseStore.list` 의 그 배열 바인딩이다. 이 축을 재던 test 둘은 **둘 다 이중체**였고
 * (`FakeBidCaseStore` · `InMemoryBidCaseStore`) 두 이중체가 같은 필터를 Kotlin 으로 다시 구현한다 —
 * 그래서 **절과 바인딩을 함께 걷는 변이가 전건 초록으로 살아남았다**(바인딩 수가 맞아 JDBC 오류도
 * 없다). 그 사이 실 DB 로 `list(state = null)` 을 부르는 test 는 넷 있었지만 어느 것도 **뺀 건이 든
 * 트리**를 만들지 않아, 비지 않은 배열이 바인딩되는 것까지만 실측되고 **그 배열이 행을 거르는지**는
 * 한 번도 단언되지 않았다.
 *
 * 그래서 이 파일은 이중체를 쓰지 않는다 — `BidCaseDbFixture.workflow()` 의 출하 조립
 * (`JdbcBidCaseStore`)으로만 잰다.
 */
class BidCaseRemovalPersistenceTest : BidCaseDbFixture() {
    @Test
    fun `기본 읽기는 뺀 건을 내지 않고 상태를 명시로 고르면 낸다 — 실 DB`() {
        val mine = account("rm-persist")
        val kept = notice("rm-kept")
        val removed = notice("rm-removed")
        seedNotice(kept, now.plusSeconds(HOUR))
        seedNotice(removed, now.plusSeconds(HOUR))
        val cases = workflow()
        val keptId =
            cases
                .open(mine, kept, BidKind.REAL)
                .view.case.id
        val removedId =
            cases
                .open(mine, removed, BidKind.REAL)
                .view.case.id

        cases.command(mine, removedId, BidCommand.RemoveFromBidBox, BidActor.User(mine))
        val removedState =
            cases
                .read(mine, removedId)!!
                .case.state.tag
        removedState shouldBe BidStateTag.REMOVED_FROM_BID_BOX

        // ① 기본 읽기 — 그 건이 **없다**. 양성 대조로 남은 건이 **있다**를 함께 본다(필터가 전부를
        //    지우는 꼴과 가른다).
        val byDefault = cases.list(mine, BidKind.REAL, null).map { it.case.id }
        byDefault shouldNotContain removedId
        byDefault shouldContain keptId

        // ② 상태를 명시로 고른 읽기 — 그 건이 **있다**(자기 기록이다). 제외 집합이 비어 그 절이
        //    전 행에 참이 되는 자리다.
        cases.list(mine, BidKind.REAL, BidStateTag.REMOVED_FROM_BID_BOX).map { it.case.id } shouldBe
            listOf(removedId)

        // ③ 건 하나의 읽기와 타임라인도 그대로 낸다 — 좁히는 것은 기본 목록 하나다.
        val timeline = cases.timeline(mine, removedId)!!
        timeline.map { it.command } shouldContain "REMOVE_FROM_BID_BOX"
    }

    private companion object {
        const val HOUR = 3_600L
    }
}
