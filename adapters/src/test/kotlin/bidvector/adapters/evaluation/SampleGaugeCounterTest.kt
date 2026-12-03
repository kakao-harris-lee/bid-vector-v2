package bidvector.adapters.evaluation

import bidvector.procurement.BusinessCategory
import bidvector.procurement.BusinessDivision
import bidvector.procurement.CategoryCode
import bidvector.procurement.CategoryLabel
import bidvector.procurement.DrawNumberObservation
import bidvector.procurement.Notice
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.NoticeReader
import bidvector.procurement.OpeningRankOneBid
import bidvector.procurement.OpeningRankOneOutcome
import bidvector.procurement.OpeningReservePriceRow
import bidvector.procurement.OpeningResult
import bidvector.procurement.OpeningResultReader
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.ReservePriceCandidateAmount
import bidvector.procurement.ResolvedBaseAmount
import bidvector.procurement.SourceEndpoint
import bidvector.sharedkernel.Currency
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.Provenance
import bidvector.sharedkernel.Rate
import bidvector.sharedkernel.VatTreatment
import bidvector.workflow.evaluation.DivisionAxis
import bidvector.workflow.evaluation.OpeningWeek
import bidvector.workflow.evaluation.SampleExclusionReason
import bidvector.workflow.evaluation.SampleGateThreshold
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private val NOW: Instant = Instant.parse("2026-11-20T00:00:00Z")
private val GATE = SampleGateThreshold(minWindowRows = 483, minWindowCount = 3)
private const val EXPECTED_RESERVE_ROWS = 15

/**
 * [SampleGaugeCounter] — 승격 행마다 **표본 자격 규칙 자신**을 부르는지, 복원이 비는 두 갈래를
 * 각자 칸에 세는지, 창의 축이 KST 로 접은 개찰일인지를 잰다.
 *
 * fake port 와 값만 쓴다(mock framework 0) — 이 클래스는 SQL 을 갖지 않고 키 스캔은
 * [JdbcPromotedOpeningKeys] 의 몫이다.
 */
class SampleGaugeCounterTest {
    @Test
    fun `자격을 통과한 행은 개찰 주에 실린다`() {
        val id = idOf("GAUGE-ELIGIBLE-001")

        val counts = count(keys = listOf(id), notices = mapOf(id to notice()), openings = mapOf(id to opening()))

        counts.promotedRows shouldBe 1
        counts.eligible shouldBe 1
        counts.excluded shouldBe emptyMap()
        counts.weekSizes shouldBe mapOf(OpeningWeek.of(LocalDate.of(2026, 11, 2)) to 1)
    }

    /** 개찰 시각은 UTC 로 일요일인데 KST 로는 월요일이다 — 창이 한 주 뒤여야 한다(D-4B7-7 의 그 접기). */
    @Test
    fun `개찰 주는 KST 로 접은 날짜의 ISO 주다`() {
        val id = idOf("GAUGE-KST-001")
        val sundayInUtc = Instant.parse("2026-11-08T15:30:00Z")

        val counts =
            count(
                keys = listOf(id),
                notices = mapOf(id to notice()),
                openings = mapOf(id to opening(actualOpeningAt = sundayInUtc)),
            )

        counts.weekSizes shouldBe mapOf(OpeningWeek.of(LocalDate.of(2026, 11, 9)) to 1)
    }

    @Test
    fun `공고 상세가 없는 승격 행은 자기 칸에 센다`() {
        val id = idOf("GAUGE-NO-NOTICE-001")

        val counts = count(keys = listOf(id), notices = emptyMap(), openings = mapOf(id to opening()))

        counts.promotedRows shouldBe 1
        counts.noticeAbsent shouldBe 1
        counts.judged shouldBe 0
    }

    @Test
    fun `스캔 뒤 사라진 개찰 행은 공고 없음과 다른 칸이다`() {
        val id = idOf("GAUGE-VANISHED-001")

        val counts = count(keys = listOf(id), notices = mapOf(id to notice()), openings = emptyMap())

        counts.openingVanished shouldBe 1
        counts.noticeAbsent shouldBe 0
    }

    @Test
    fun `자격 탈락은 사유별로 센다 — 규칙을 다시 쓰지 않는다`() {
        val shortRows = idOf("GAUGE-SHORT-ROWS-001")
        val noBaseAmount = idOf("GAUGE-NO-BASE-001")

        val counts =
            count(
                keys = listOf(shortRows, noBaseAmount),
                notices =
                    mapOf(
                        shortRows to notice(),
                        noBaseAmount to notice(baseAmountWon = null),
                    ),
                openings =
                    mapOf(
                        shortRows to opening(reserveRows = EXPECTED_RESERVE_ROWS - 1),
                        noBaseAmount to opening(),
                    ),
            )

        counts.eligible shouldBe 0
        counts.excluded shouldBe
            mapOf(
                SampleExclusionReason.RESERVE_PRICE_COUNT_MISMATCH to 1,
                SampleExclusionReason.BASE_AMOUNT_MISSING to 1,
            )
    }

    @Test
    fun `업종 코드 채움은 복원한 공고의 칸에서 읽는다`() {
        val coded = idOf("GAUGE-CODED-001")
        val blank = idOf("GAUGE-BLANK-001")

        val counts =
            count(
                keys = listOf(coded, blank),
                notices =
                    mapOf(
                        coded to notice(division = BusinessDivision.SERVICE, categoryCode = "A01"),
                        blank to notice(division = BusinessDivision.CONSTRUCTION, categoryCode = null),
                    ),
                openings = mapOf(coded to opening(), blank to opening()),
            )

        counts.divisionNotices shouldBe mapOf(DivisionAxis.SERVICE to 1, DivisionAxis.CONSTRUCTION to 1)
        counts.divisionWithCategoryCode shouldBe mapOf(DivisionAxis.SERVICE to 1)
    }

    private fun count(
        keys: List<NoticeId>,
        notices: Map<NoticeId, Notice>,
        openings: Map<NoticeId, OpeningResult>,
    ) = SampleGaugeCounter(
        keys = PromotedOpeningKeys { action -> keys.forEach(action) },
        notices = NoticeReader { id -> notices[id] },
        openings = OpeningResultReader { id -> openings[id] },
        clock = Clock.fixed(NOW, ZoneOffset.UTC),
    ).count(GATE)

    private fun idOf(number: String): NoticeId = NoticeId(NoticeNumber.of(number), NoticeRound.of("000"))

    private fun notice(
        division: BusinessDivision? = BusinessDivision.CONSTRUCTION,
        categoryCode: String? = "A01",
        baseAmountWon: Long? = 1_000_000_000L,
    ): Notice {
        val id = idOf("GAUGE-NOTICE-000")
        val observation =
            RawNoticeObservation.of(
                mapOf(RawKey("bidNtceNo") to id.number.value, RawKey("bidNtceOrd") to id.round.value),
                SourceEndpoint.NOTICE_LIST,
                NOW,
            )
        return Notice.collected(
            NoticeCollected(
                id = id,
                businessCategory = categoryCode?.let { BusinessCategory(CategoryCode.of(it), CategoryLabel("공사")) },
                businessDivision = division,
                baseAmount =
                    baseAmountWon?.let {
                        ResolvedBaseAmount.Direct.of(
                            it,
                            Currency.KRW,
                            VatTreatment.INCLUSIVE,
                            Provenance.Published(id.round),
                        )
                    },
                estimatedAmount = null,
                allocatedBudget = null,
                floorRate = null,
                deadlineAt = null,
                openingScheduledAt = null,
                raw = observation,
            ),
        )
    }

    private fun opening(
        actualOpeningAt: Instant = Instant.parse("2026-11-02T01:00:00Z"),
        reserveRows: Int = EXPECTED_RESERVE_ROWS,
    ): OpeningResult {
        val observedAt = NOW.minusSeconds(1)
        return OpeningResult(
            noticeId = idOf("GAUGE-NOTICE-000"),
            winningRate = Rate.ofFraction(BigDecimal("0.9200")),
            derivedBaseAmount = null,
            observedAt = observedAt,
            actualOpeningAt = actualOpeningAt,
            reservePrices =
                (1..reserveRows).map { n ->
                    OpeningReservePriceRow(
                        sequenceNumber = n.toString().padStart(3, '0'),
                        baseReservePrice = ReservePriceCandidateAmount(900_000_000L + n, Currency.KRW),
                        isDrawn = false,
                        observedAt = observedAt,
                    )
                },
            openingRankOne =
                OpeningRankOneOutcome.Determined(
                    OpeningRankOneBid("표본업체", null, Rate.ofFraction(BigDecimal("0.9200"))),
                    observedAt,
                ),
            drawNumbers = DrawNumberObservation.Verified(setOf(1, 5, 9, 14), observedAt),
        )
    }
}
