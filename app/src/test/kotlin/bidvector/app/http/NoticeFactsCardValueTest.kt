package bidvector.app.http

import bidvector.app.TEST_NOTICE_URL_HOSTS
import bidvector.procurement.AwardMethodName
import bidvector.procurement.BriefingPlace
import bidvector.procurement.ConstructionSiteRegion
import bidvector.procurement.Notice
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeDetailUrl
import bidvector.procurement.NoticeFacts
import bidvector.procurement.NoticeFactsObservation
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.NoticeTitle
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceEndpoint
import bidvector.sharedkernel.NoticeRound
import io.kotest.assertions.withClue
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant

/** 표본의 값 — 칸마다 **서로 다르다**. 두 칸이 뒤바뀌어도 단언이 붉게 하는 것이 이 다름의 몫이다. */
internal object NoticeFactsSample {
    const val REGION = "강원특별자치도 평창군"
    const val AWARD_METHOD = "적격심사제-추정가격 2억원 미만인 용역"
    const val PLACE = "평창군청 별관 2층 소회의실"
    val BRIEFING_AT: Instant = Instant.parse("2026-12-18T01:30:00Z")
    val URL = "https://${TEST_NOTICE_URL_HOSTS.values.single()}/link/PNPE027_01/single/?bidPbancNo=FACTS-VALUE"

    /**
     * 사실 칸의 **이름을 한 자리에서** 든다(M18/18D 화면 걸음 · 계약 D-16 ⓑ).
     *
     * 두 카드의 값 단언이 **이 집합에서 키를 받아** 돌고, 각 단언은 자기 기대값 표의 키가 이 집합과
     * 같은지를 먼저 본다. 그래서 칸이 느는 날 **값 단언 없이 지나가지 못한다** — 표에 키를 더하지
     * 않으면 그 등식이 붉고, 더하면 그 값을 적어야 한다.
     *
     * **고의로 손 목록이다**(같은 파일의 표본 값, 그리고 제안 카드의 키 전수와 같은 사유): 구현과
     * 같은 출처에서 뽑으면 칸이 바뀌어도 늘 초록이다.
     */
    val FACT_FIELDS =
        setOf(
            "constructionSiteRegion",
            "awardMethodName",
            "briefingAt",
            "briefingPlace",
            "noticeDetailUrl",
            "noticeFactsState",
        )

    /**
     * 공고 요약 카드의 **사실이 아닌 키 전수** — 고의로 손 목록이다(위 [FACT_FIELDS] 와 같은 사유).
     *
     * **한 자리에 둔다**(계약 D-24 · 중복 래칫 `app` 축): 제안 카드의 키 전수가 이 목록 + 사실 칸 +
     * 그 카드만의 셋으로 **짜이므로**, 두 끝점 test 에 같은 열두 줄이 서지 않는다. 처음에 호출부에
     * 손으로 적었더니 그 축이 127 에서 128 로 늘었다.
     */
    val SUMMARY_NOT_FACT_KEYS =
        setOf(
            "noticeNumber",
            "noticeRound",
            "status",
            "title",
            "demandAgencyName",
            "noticeAgencyName",
            "baseAmountWon",
            "baseAmountCurrency",
            "baseAmountBasis",
            "baseAmountVatTreatment",
            "baseAmountProvenance",
            "deadlineAt",
        )

    /** 관측된 표본의 **칸 이름 → 응답에 실릴 값**. 키 집합이 위와 같은지는 쓰는 자리가 단언한다. */
    val observedFactsBody: Map<String, Any?> =
        mapOf(
            "constructionSiteRegion" to REGION,
            "awardMethodName" to AWARD_METHOD,
            "briefingAt" to BRIEFING_AT.toString(),
            "briefingPlace" to PLACE,
            "noticeDetailUrl" to URL,
            "noticeFactsState" to NoticeFactsObservation.OBSERVED.name,
        )

    val observedFacts =
        NoticeFacts(
            constructionSiteRegion = ConstructionSiteRegion.of(REGION),
            awardMethodName = AwardMethodName.of(AWARD_METHOD),
            briefingAt = BRIEFING_AT,
            briefingPlace = BriefingPlace.of(PLACE),
            noticeDetailUrl = NoticeDetailUrl.restore(URL, TEST_NOTICE_URL_HOSTS),
            observation = NoticeFactsObservation.OBSERVED,
        )

    /**
     * **두 카드가 나눠 쓰는 값 단언의 몸**(계약 D-16 ⓑ · 중복 래칫 app 축).
     *
     * 앞 판은 이 여덟 줄이 두 끝점 test 에 **축어로 둘** 있었다 — 래칫의 그 축이 127 에서 128 로
     * 늘었고, 한도를 올리는 대신 짝을 한 자리로 옮긴다(한쪽만 고치면 짝이 남는다).
     *
     * **단언의 뜻은 그대로다**: 카드마다 **자기 HTTP 본문**을 받아 자기 자리에서 잰다 — 이 함수가
     * 본문을 가져오지 않고 **받는다**. 그래서 두 끝점이 같은 응답을 쓰게 되는 접힘이 없다.
     *
     * 키 집합 등식이 **먼저** 선다 — 칸이 느는 날 표에 키를 더하지 않으면 여기서 붉고, 더하면
     * 그 값을 적어야 한다.
     */
    fun assertFactsIn(
        card: Map<String, Any?>,
        notFacts: Set<String>,
    ) {
        withClue("기대값 표의 키가 사실 칸의 집합과 다르다 — 칸이 늘었으면 값도 적는다") {
            observedFactsBody.keys shouldBe FACT_FIELDS
        }
        // **등식이 응답을 읽는다**(계약 D-24 · verifier F3 · cr C-5). 앞 판은 test 상수 둘을 견줘
        // **항등식**이었다 — 응답에 칸이 늘어도 둘 다 그대로라 아무 말을 하지 않았다. 이제 **그
        // 카드의 본문이 실제로 낸 키**에서 「사실이 아닌 키」를 빼 사실 칸의 집합과 견준다.
        //
        // 응답에 칸이 느는 날 그 키는 **둘 중 하나로 분류돼야** 지나간다 — 사실 칸이면 위 표가
        // 함께 붉고(값을 적어야 한다), 아니면 호출부의 손 목록에 적어야 한다. 어느 쪽도 하지
        // 않으면 이 등식이 붉는다.
        withClue("응답의 키에서 사실 아닌 키를 뺀 것이 사실 칸의 집합과 다르다") {
            card.keys - notFacts shouldBe FACT_FIELDS
        }
        for ((field, value) in observedFactsBody) {
            withClue(field) { card[field] shouldBe value }
        }
    }

    fun notice(
        number: String,
        facts: NoticeFacts,
        deadlineAt: Instant? = null,
    ): Notice {
        val id = NoticeId(NoticeNumber.of(number), NoticeRound.of("000"))
        val observation =
            RawNoticeObservation.of(
                mapOf(RawKey("bidNtceNo") to id.number.value, RawKey("bidNtceOrd") to id.round.value),
                SourceEndpoint.NOTICE_LIST,
                Instant.parse("2026-12-01T00:00:00Z"),
            )
        return Notice.collected(
            NoticeCollected(
                id = id,
                businessCategory = null,
                baseAmount = null,
                estimatedAmount = null,
                allocatedBudget = null,
                floorRate = null,
                deadlineAt = deadlineAt,
                openingScheduledAt = null,
                raw = observation,
                title = NoticeTitle.of("도로 포장 공사"),
                facts = facts,
            ),
        )
    }
}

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
