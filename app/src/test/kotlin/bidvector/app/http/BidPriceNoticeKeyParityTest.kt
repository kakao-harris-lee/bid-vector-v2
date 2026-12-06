package bidvector.app.http

import bidvector.adapters.evaluation.InvalidEvaluationRequestException
import bidvector.procurement.NoticeId
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import tools.jackson.databind.json.JsonMapper

/**
 * **본문 경로와 질의 경로가 같은 공고 키를 만든다**(M17/17D ①) — 적는 쪽(POST)과 찾는 쪽(GET)이
 * 다른 규칙으로 키를 읽으면 적은 평가를 찾지 못하는 조합이 생긴다.
 *
 * 등식은 **입력 표**다. 받아들이는 입력은 **같은 `NoticeId`** 로, 거부하는 입력은 **둘 다 거부**로
 * 간다. 한쪽만 재면 한쪽의 정규화를 지우는 편집이 초록으로 지난다.
 *
 * 표에 든 입력은 **정규화가 실제로 일어나는 것들**이다(공백 다듬기 · 전각 숫자 등은
 * `NoticeNumber.ofOrNull` 의 소관이고, 이 등식은 그 함수를 두 경로가 **같이** 지나는지를 잰다).
 */
class BidPriceNoticeKeyParityTest {
    private val mapper = JsonMapper.builder().build()

    @Test
    fun `받아들이는 입력은 두 경로에서 같은 키가 된다`() {
        ACCEPTED.forEach { (number, round) ->
            withClue("$number / $round") {
                fromQuery(number, round) shouldBe fromBody(number, round)
            }
        }
    }

    @Test
    fun `거부하는 입력은 두 경로에서 모두 거부된다`() {
        REJECTED.forEach { (number, round) ->
            withClue("질의 경로가 받아들였다: $number / $round") {
                shouldThrow<InvalidEvaluationRequestException> { fromQuery(number, round) }
            }
            withClue("본문 경로가 받아들였다: $number / $round") {
                shouldThrow<InvalidEvaluationRequestException> { fromBody(number, round) }
            }
        }
    }

    /** 질의 경로에만 있는 거부 — 같은 이름을 두 번 실으면 첫 값을 조용히 고르지 않는다. */
    @Test
    fun `같은 매개변수를 반복하면 거부된다`() {
        val request = MockHttpServletRequest("GET", "/api/bid-price-requests")
        request.addParameter("noticeNumber", "20261201001", "20261201002")
        request.addParameter("noticeRound", "000")

        shouldThrow<InvalidEvaluationRequestException> { parseBidPriceNoticeIdFromQuery(request) }
    }

    /**
     * 질의 **읽기 자체가 깨지는** 입력 — 거부로 옮기되 **원인을 잃지 않는다**(`OpeningResultController`
     * 와 같은 규율). 삼켜 빈 값으로 돌리면 「누락」과 「해석 실패」가 같은 400 이 되어 구별할 수 없다.
     */
    @Test
    fun `질의 읽기가 깨지면 거부로 바꾸되 원인을 잃지 않는다`() {
        val broken = IllegalStateException("질의 해석 실패(서블릿 컨테이너)")
        val request =
            object : MockHttpServletRequest("GET", "/api/bid-price-requests") {
                override fun getParameterValues(name: String): Array<String>? = throw broken
            }

        val rejection = shouldThrow<InvalidEvaluationRequestException> { parseBidPriceNoticeIdFromQuery(request) }

        rejection.cause shouldBe broken
    }

    /** 통제군 — 읽기가 멀쩡하면 같은 경로가 통상 거부로 가고 원인이 없다. */
    @Test
    fun `읽기가 멀쩡하면 통상 거부로 가고 원인이 없다`() {
        val request = MockHttpServletRequest("GET", "/api/bid-price-requests")

        val rejection = shouldThrow<InvalidEvaluationRequestException> { parseBidPriceNoticeIdFromQuery(request) }

        rejection.cause shouldBe null
    }

    private fun fromQuery(
        number: String,
        round: String,
    ): NoticeId {
        val request = MockHttpServletRequest("GET", "/api/bid-price-requests")
        request.addParameter("noticeNumber", number)
        request.addParameter("noticeRound", round)
        return parseBidPriceNoticeIdFromQuery(request)
    }

    private fun fromBody(
        number: String,
        round: String,
    ): NoticeId =
        parseBidPriceNoticeId(
            mapper.readTree(
                mapper.writeValueAsString(mapOf("noticeNumber" to number, "noticeRound" to round)),
            ),
        )

    private companion object {
        val ACCEPTED =
            listOf(
                "20261201001" to "000",
                "20261201001" to "999",
                "  20261201001  " to "000",
                "R26BK-20261201001" to "001",
            )

        val REJECTED =
            listOf(
                "" to "000",
                "   " to "000",
                "20261201001" to "",
                "20261201001" to "0",
                "20261201001" to "0000",
                "20261201001" to "00a",
                "2026\u00001201001" to "000",
            )
    }
}
