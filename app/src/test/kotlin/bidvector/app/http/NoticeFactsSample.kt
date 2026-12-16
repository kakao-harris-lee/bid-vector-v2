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
import io.kotest.matchers.shouldBe
import java.time.Instant

/**
 * **두 끝점 test 가 나눠 쓰는 사실 칸 표본**(M18/18D) — `*TestSupport` 관례대로 test 클래스
 * 파일 **밖**에 둔다(후속 묶음 S-2′ · #258 code-review LOW-3). 앞 판은 이 `object` 가
 * `NoticeFactsCardValueTest.kt` 안에 살아, 그 클래스를 지우거나 옮기면 그것을 쓰는 다른 두
 * test(`SuggestionEndpointTest` · `NoticeSearchEndpointTest`)가 함께 깨졌다.
 *
 * 파일 이름이 `…Support` 가 아닌 것은 **detekt 의 `MatchingDeclarationName`** 때문이다 — 최상위
 * 선언이 class·object 하나뿐이면 파일 이름이 그 이름과 같아야 한다(단일 선언이 property 인
 * `NoticeUrlHostsTestSupport.kt` 는 그 규칙에 걸리지 않아 접미를 쓴다). 그 지적의 요점은 접미가
 * 아니라 **test 클래스의 파일 밖에 둔다**는 것이고, 그것은 이 이름으로도 선다.
 *
 * **표본의 값은 칸마다 서로 다르다** — 두 칸이 뒤바뀌어도 단언이 붉게 하는 것이 그 다름의 몫이다.
 */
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
     * 공고 요약 카드의 **키 전수에서 사실 칸을 뺀 것** — 고의로 손 목록이다(위 [FACT_FIELDS] 와 같은 사유).
     *
     * **한 자리에 둔다**(계약 D-24 · 중복 래칫 `app` 축): 제안 카드의 키 전수가 이 목록 + 사실 칸 +
     * 그 카드만의 셋으로 **짜이므로**, 두 끝점 test 에 같은 열두 줄이 서지 않는다. 처음에 호출부에
     * 손으로 적었더니 그 축이 127 에서 128 로 늘었다.
     *
     * 이름이 **실체**를 말한다(후속 묶음 S-2′ · #262 N-9) — 앞 이름(「사실이 아닌 키」)은 이
     * 집합이 「요약 카드의 전수 − 사실 칸」이라는 것을 숨겼다.
     */
    val SUMMARY_KEYS_WITHOUT_FACTS =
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
            // 기대값을 **축어 문자열**로 둔다(후속 묶음 S-3′ · #258 LOW-4) — 응답을 짓는 코드도
            // `observation.name` 이라, 열거에서 받으면 상수 이름이 바뀔 때 두 쪽이 **함께**
            // 움직여 그 칸이 wire 어휘라는 사실을 이 단언이 지키지 못한다.
            "noticeFactsState" to "OBSERVED",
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
     * 두 손 목록이 **겹치지 않는다**(후속 묶음 S-2′ · #262 verifier R2-6). 겹치면 위 두 등식이
     * 서로를 가린다 — 사실 칸을 「사실 아닌 키」에도 적으면 뺄셈 쪽이 그 키를 지워 제안 카드의
     * 전수가 초록으로 지나간다. 한 줄로 그 가능성을 닫는다.
     */
    fun assertKeyListsDisjoint(notFacts: Set<String>) {
        withClue("「사실 아닌 키」와 사실 칸이 겹친다 — 한 키는 한 분류에만 든다") {
            notFacts intersect FACT_FIELDS shouldBe emptySet()
        }
    }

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
        // **전수는 양방향이어야 한다**(후속 묶음 S-2′ · #262 code-review R-6). 위 등식은
        // `notFacts ⊆ card.keys` 를 요구하지 않아 **더해진 키는 잡고 빠진 키는 못 잡는다** —
        // 응답에서 사실 아닌 키(예: 제목)가 사라져도 초록이었다. 제안 카드는 `row.keys shouldBe
        // SUGGESTED_NOTICE_KEYS` 로 양방향을 잡으므로, 요약 카드도 같은 꼴을 여기서 든다.
        withClue("응답의 키 전수가 「사실 아닌 키 + 사실 칸」과 다르다") {
            card.keys shouldBe notFacts + FACT_FIELDS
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
