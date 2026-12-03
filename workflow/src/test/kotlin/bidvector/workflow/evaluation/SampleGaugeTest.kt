package bidvector.workflow.evaluation

import bidvector.procurement.BusinessCategory
import bidvector.procurement.BusinessDivision
import bidvector.procurement.CategoryCode
import bidvector.procurement.CategoryLabel
import bidvector.procurement.Notice
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceEndpoint
import bidvector.sharedkernel.BaseAmount
import bidvector.sharedkernel.BaseAmountProvenance
import bidvector.sharedkernel.Currency
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.Provenance
import bidvector.sharedkernel.Rate
import bidvector.sharedkernel.VatTreatment
import bidvector.workflow.prediction.CompetitionSample
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

private val OBSERVED_AT: Instant = Instant.parse("2026-11-02T00:00:00Z")
private val GATE = SampleGateThreshold(minWindowRows = 483, minWindowCount = 3)

/**
 * 계기판의 순수 계수(M16/16B D-2 ⓐ~ⓕ) — port 를 읽지 않는 값 함수라 fake 도 mock 도 없다.
 *
 * 창의 축은 **개찰 주**다(계약 갱신 ①) — `CompetitionSample.openedOn`(자격 판정이 KST 로
 * 접은 날짜)의 ISO 주이고, 관문의 `min_window_rows` 가 걸리는 그 축이다.
 */
class SampleGaugeTest {
    @Test
    fun `승격 행 수는 세 갈래의 합이다 — 조용히 사라지는 행이 없다`() {
        val counts =
            tally(
                SampleGaugeObservation.NoticeAbsent,
                SampleGaugeObservation.NoticeAbsent,
                SampleGaugeObservation.OpeningVanished,
                eligible(LocalDate.of(2026, 11, 2)),
                excluded(SampleExclusionReason.BASE_AMOUNT_MISSING),
            )

        counts.promotedRows shouldBe 5
        counts.noticeAbsent shouldBe 2
        counts.openingVanished shouldBe 1
        counts.judged shouldBe 2
        counts.eligible shouldBe 1
        counts.excluded shouldBe mapOf(SampleExclusionReason.BASE_AMOUNT_MISSING to 1)
    }

    @Test
    fun `항등식이 깨진 계수는 지을 수 없다`() {
        shouldThrow<IllegalArgumentException> {
            SampleGaugeCounts(
                promotedRows = 9,
                noticeAbsent = 0,
                openingVanished = 0,
                eligible = 1,
                excluded = emptyMap(),
                weekSizes = emptyMap(),
                divisionNotices = emptyMap(),
                divisionWithCategoryCode = emptyMap(),
                threshold = GATE,
            )
        }
    }

    @Test
    fun `창 크기는 자격을 통과한 표본의 개찰 주별 수다`() {
        val monday = LocalDate.of(2026, 11, 2)
        val sameWeekSunday = LocalDate.of(2026, 11, 8)
        val nextWeek = LocalDate.of(2026, 11, 9)

        val counts =
            tally(
                eligible(monday),
                eligible(sameWeekSunday),
                eligible(nextWeek),
                // 자격 탈락 행은 어느 창에도 실리지 않는다 — 관문이 세는 것은 채점 가능한 행이다.
                excluded(SampleExclusionReason.OPENING_DATE_MISSING),
            )

        counts.weekSizes shouldBe
            mapOf(
                OpeningWeek.of(monday) to 2,
                OpeningWeek.of(nextWeek) to 1,
            )
        counts.largestWeek shouldBe 2
    }

    /** ISO 주는 **주 기준 연도**를 쓴다 — 달력 연도로 적으면 연말 주가 두 자리로 갈린다. */
    @Test
    fun `주 표기는 ISO 주 기준 연도다 — 2027-01-01 은 2026-W53 이다`() {
        OpeningWeek.of(LocalDate.of(2027, 1, 1)).label shouldBe "2026-W53"
        OpeningWeek.of(LocalDate.of(2027, 1, 4)).label shouldBe "2027-W01"
        OpeningWeek.of(LocalDate.of(2026, 11, 2)).label shouldBe "2026-W45"
    }

    @Test
    fun `남은 수는 가장 큰 창 셋의 부족분 합이다`() {
        weeksOf(500, 490, 400).gateRemaining shouldBe 83
        weeksOf(500, 490, 483).gateRemaining shouldBe 0
        // 창이 둘뿐이면 셋째 창은 0 에서 시작한다 — 「창을 더 모아야 한다」가 수로 보인다.
        weeksOf(500, 490).gateRemaining shouldBe 483
        weeksOf().gateRemaining shouldBe 483 * 3
        // 문턱을 넘은 창이 넷이어도 셋만 센다 — 남은 수는 음수가 되지 않는다.
        weeksOf(600, 590, 580, 570).gateRemaining shouldBe 0
    }

    @Test
    fun `추정 통과는 문턱을 넘은 창이 최소 창 수에 닿는 것과 같다`() {
        listOf(
            weeksOf(),
            weeksOf(483),
            weeksOf(483, 483),
            weeksOf(483, 483, 483),
            weeksOf(482, 483, 484, 485),
            weeksOf(1, 2, 3, 1000, 1000, 1000),
        ).forEach { counts ->
            counts.gateEstimatedPass shouldBe (counts.qualifyingWeeks >= counts.threshold.minWindowCount)
            counts.gateEstimatedPass shouldBe (counts.gateRemaining == 0)
        }
    }

    @Test
    fun `통과율은 분모가 0 이면 값이 없다 — 지어내지 않는다`() {
        tally(SampleGaugeObservation.NoticeAbsent).eligibleRate shouldBe EligibleRate.Unmeasurable
        tally().eligibleRate shouldBe EligibleRate.Unmeasurable
    }

    @Test
    fun `통과율은 통과 수 나누기 판정 수다`() {
        val counts =
            tally(
                eligible(LocalDate.of(2026, 11, 2)),
                eligible(LocalDate.of(2026, 11, 3)),
                eligible(LocalDate.of(2026, 11, 4)),
                excluded(SampleExclusionReason.RESERVE_PRICE_COUNT_MISMATCH),
                // 공고가 없는 행은 **판정 수의 분모가 아니다** — 자격을 재지 못한 행이다.
                SampleGaugeObservation.NoticeAbsent,
            )

        counts.eligibleRate shouldBe EligibleRate.Measured(Rate.ofFraction(BigDecimal("0.7500")))
    }

    @Test
    fun `업종 코드 채움률은 대분류별로 갈라 센다`() {
        val counts =
            tally(
                eligible(LocalDate.of(2026, 11, 2), BusinessDivision.CONSTRUCTION, categoryCode = null),
                excluded(SampleExclusionReason.BASE_AMOUNT_MISSING, BusinessDivision.CONSTRUCTION, categoryCode = null),
                eligible(LocalDate.of(2026, 11, 2), BusinessDivision.SERVICE, categoryCode = "A01"),
                eligible(LocalDate.of(2026, 11, 2), BusinessDivision.SERVICE, categoryCode = null),
                eligible(LocalDate.of(2026, 11, 2), division = null, categoryCode = "B02"),
            )

        counts.divisionNotices shouldBe
            mapOf(
                DivisionAxis.CONSTRUCTION to 2,
                DivisionAxis.SERVICE to 2,
                DivisionAxis.UNKNOWN to 1,
            )
        counts.divisionWithCategoryCode shouldBe
            mapOf(
                DivisionAxis.SERVICE to 1,
                DivisionAxis.UNKNOWN to 1,
            )
    }

    /** D-5 — 보유는 **축의 수**에 묶인다. 행이 두 배가 되어도 누산기가 든 항목 수는 같다. */
    @Test
    fun `행 수가 두 배가 되어도 보유 항목 수는 같다`() {
        val single = repeated(times = 1)
        val double = repeated(times = 2)

        double.promotedRows shouldBe single.promotedRows * 2
        retained(double) shouldBe retained(single)
    }

    @Test
    fun `문턱은 양수 둘이어야 한다`() {
        shouldThrow<IllegalArgumentException> { SampleGateThreshold(minWindowRows = 0, minWindowCount = 3) }
        shouldThrow<IllegalArgumentException> { SampleGateThreshold(minWindowRows = 483, minWindowCount = 0) }
    }

    private fun retained(counts: SampleGaugeCounts): Int =
        counts.weekSizes.size + counts.excluded.size + counts.divisionNotices.size +
            counts.divisionWithCategoryCode.size

    private fun repeated(times: Int): SampleGaugeCounts {
        val observations =
            (1..times).flatMap {
                listOf(
                    eligible(LocalDate.of(2026, 11, 2), BusinessDivision.CONSTRUCTION, categoryCode = "A01"),
                    eligible(LocalDate.of(2026, 11, 9), BusinessDivision.SERVICE, categoryCode = null),
                    excluded(SampleExclusionReason.DRAW_NUMBERS_OUT_OF_RANGE, BusinessDivision.SERVICE),
                    SampleGaugeObservation.NoticeAbsent,
                )
            }
        return tally(*observations.toTypedArray())
    }

    private fun tally(vararg observations: SampleGaugeObservation): SampleGaugeCounts {
        val tally = SampleGaugeTally(GATE)
        observations.forEach(tally::add)
        return tally.snapshot()
    }

    /** 창 크기만 보는 계수 — 자격 통과 표본을 그 주에 필요한 수만큼 쌓는 대신 값으로 짓는다. */
    private fun weeksOf(vararg sizes: Int): SampleGaugeCounts {
        val firstMonday = LocalDate.of(2026, 1, 5)
        val weeks =
            sizes.mapIndexed { index, size ->
                OpeningWeek.of(firstMonday.plusWeeks(index.toLong())) to size
            }
        val eligible = sizes.sum()
        return SampleGaugeCounts(
            promotedRows = eligible,
            noticeAbsent = 0,
            openingVanished = 0,
            eligible = eligible,
            excluded = emptyMap(),
            weekSizes = weeks.toMap(),
            divisionNotices = emptyMap(),
            divisionWithCategoryCode = emptyMap(),
            threshold = GATE,
        )
    }

    private fun eligible(
        openedOn: LocalDate,
        division: BusinessDivision? = BusinessDivision.CONSTRUCTION,
        categoryCode: String? = "A01",
    ): SampleGaugeObservation =
        SampleGaugeObservation.Judged(
            notice = testNotice(division, categoryCode),
            outcome = SampleEligibilityOutcome.Eligible(testSample(openedOn)),
        )

    private fun excluded(
        reason: SampleExclusionReason,
        division: BusinessDivision? = BusinessDivision.CONSTRUCTION,
        categoryCode: String? = "A01",
    ): SampleGaugeObservation =
        SampleGaugeObservation.Judged(
            notice = testNotice(division, categoryCode),
            outcome = SampleEligibilityOutcome.Excluded(reason),
        )

    private fun testSample(openedOn: LocalDate): CompetitionSample =
        CompetitionSample(
            observedBidRate = Rate.ofFraction(BigDecimal("0.9200")),
            baseAmount =
                BaseAmount(
                    1_000_000_000L,
                    Currency.KRW,
                    VatTreatment.INCLUSIVE,
                    Provenance.Published(NoticeRound.of("000")),
                ),
            baseAmountProvenanceLabel = BaseAmountProvenance.Clean,
            openedOn = openedOn,
        )

    private fun testNotice(
        division: BusinessDivision?,
        categoryCode: String?,
    ): Notice {
        val id = NoticeId(NoticeNumber.of("GAUGE-0001"), NoticeRound.of("000"))
        val observation =
            RawNoticeObservation.of(
                mapOf(RawKey("bidNtceNo") to id.number.value, RawKey("bidNtceOrd") to id.round.value),
                SourceEndpoint.NOTICE_LIST,
                OBSERVED_AT,
            )
        return Notice.collected(
            NoticeCollected(
                id = id,
                businessCategory = categoryCode?.let { BusinessCategory(CategoryCode.of(it), CategoryLabel("공사")) },
                businessDivision = division,
                baseAmount = null,
                estimatedAmount = null,
                allocatedBudget = null,
                floorRate = null,
                deadlineAt = null,
                openingScheduledAt = null,
                raw = observation,
            ),
        )
    }
}
