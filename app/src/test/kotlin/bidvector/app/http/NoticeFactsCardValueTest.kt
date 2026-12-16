package bidvector.app.http

import bidvector.procurement.NoticeFacts
import bidvector.procurement.NoticeFactsObservation
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
/** 표본의 값 — 칸마다 **서로 다르다**. 두 칸이 뒤바뀌어도 단언이 붉게 하는 것이 이 다름의 몫이다. */

/**
 * **응답의 사실 칸은 값으로 재진다**(M18/18D D-40 · verifier H-1).
 *
 * 공고에서 카드까지의 마지막 구간을 재는 test 가 **키 집합만** 견주고 있었다 — 주소를 비우고 현장
 * 지역을 현장설명 장소로 바꾸고 일시를 비워도 그 묶음이 초록이었다. 값 slice 의 「그 값이 wire 에
 * 닿는가」 축이 마지막 한 칸에서 비어 있었던 것이다.
 *
 * 기대값은 **표본에서** 온다 — 응답을 짓는 코드에서 되가져오면 그 코드가 틀려도 참인 단언이 된다.
 * 칸마다 값이 달라서 **두 칸이 뒤바뀌기만 해도** 붉는다.
 *
 * 제안 카드 쪽의 같은 구간은 `SuggestionEndpointTest` 가 HTTP 본문에서 같은 여섯 칸을 값으로 잰다
 * (그 카드는 이 응답에 위임하므로 두 자리가 함께 선다).
 */
class NoticeFactsCardValueTest {
    @Test
    fun `관측된 공고의 사실 여섯 칸이 값 그대로 카드에 실린다`() {
        val notice = NoticeFactsSample.notice("FACTS-VALUE-1", NoticeFactsSample.observedFacts)
        val card = NoticeSummaryResponse.from(notice)

        card.constructionSiteRegion shouldBe NoticeFactsSample.REGION
        card.awardMethodName shouldBe NoticeFactsSample.AWARD_METHOD
        card.briefingAt shouldBe NoticeFactsSample.BRIEFING_AT.toString()
        card.briefingPlace shouldBe NoticeFactsSample.PLACE
        card.noticeDetailUrl shouldBe NoticeFactsSample.URL
        card.noticeFactsState shouldBe NoticeFactsObservation.OBSERVED.name
    }

    /** 「아직 관측되지 않음」인 공고에서는 다섯 칸이 비고 갈래 칸이 **그 값**을 싣는다(D-10). */
    @Test
    fun `관측되지 않은 공고는 다섯 칸이 비고 갈래 칸이 그 값을 싣는다`() {
        val card = NoticeSummaryResponse.from(NoticeFactsSample.notice("FACTS-VALUE-2", NoticeFacts()))

        card.constructionSiteRegion.shouldBeNull()
        card.awardMethodName.shouldBeNull()
        card.briefingAt.shouldBeNull()
        card.briefingPlace.shouldBeNull()
        card.noticeDetailUrl.shouldBeNull()
        card.noticeFactsState shouldBe NoticeFactsObservation.NOT_OBSERVED.name
    }
}
