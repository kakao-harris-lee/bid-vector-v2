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
private val FIRST_MONDAY: LocalDate = LocalDate.of(2026, 1, 5)
private val GATE = SampleGateThreshold(minWindowRows = 483, minWindowCount = 3, windowDays = 7, embargoDays = 7)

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
                earliestOpenedOn = FIRST_MONDAY,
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

    /**
     * **관문은 이력이 없는 앞 창을 뺀다**(vr F1 · cr M-1). `plan_backtest_windows` 가 창마다
     * `개찰일 < 창 시작 − embargo` 인 행을 요구하고 비면 `NO_HISTORY` 로 그 창을 뺀다. 가장 이른
     * 주들이 자연히 빠진다 — 지금 정책(`7`·`7`)에서는 둘이고, 그 수를 test 가 **박지 않는다**.
     */
    @Test
    fun `이력이 없는 앞 창은 관문 후보가 아니다 — 상수가 아니라 정책이 그 수를 정한다`() {
        val counts = weeksOf(483, 483, 483, 483, 483)

        counts.weekSizes.size shouldBe 5
        // 첫 두 주는 「그 주 시작 − 7 보다 이른 개찰 행」이 없다(가장 이른 개찰일이 첫 주의 월요일이다).
        counts.candidateWeeks shouldBe 3
        counts.windowsWithHistory.keys.map { it.label } shouldBe
            (2..4).map { OpeningWeek.of(FIRST_MONDAY.plusWeeks(it.toLong())).label }
        // embargo 를 0 으로 주면 둘째 주부터 후보다 — 이 수가 정책에서 온다는 증거다.
        weeksOf(483, 483, 483).copy(threshold = GATE.copy(embargoDays = 0)).candidateWeeks shouldBe 2
    }

    /**
     * verifier 실측(ml-engine venv · 출하 정책 v2 · 월요일부터 주당 483행)을 그대로 고정한다:
     * 주 셋 → `selected=1`(창 0·1 이 `NO_HISTORY`) · 주 다섯 → `selected=3`. 살아 있는 parity 가
     * 아니라 **그 측정에서 옮긴 표**다(계기판의 창은 ISO 주 경계, 관문의 창은 데이터 정박이라
     * 같은 입력에서도 두 축이 완전히 겹치지는 않는다 — 알려진 제한 1).
     */
    @Test
    fun `483행 주 셋은 통과가 아니고 다섯이면 통과다 — verifier 실측 고정`() {
        val three = weeksOf(483, 483, 483)
        three.qualifyingWeeks shouldBe 1
        three.gateEstimatedPass shouldBe false
        // 후보 창 하나만 문턱을 넘었으므로 남은 수는 없는 창 둘의 몫이다.
        three.gateRemaining shouldBe 483 * 2

        val five = weeksOf(483, 483, 483, 483, 483)
        five.qualifyingWeeks shouldBe 3
        five.gateEstimatedPass shouldBe true
        five.gateRemaining shouldBe 0
    }

    @Test
    fun `남은 수는 가장 큰 후보 창 셋의 부족분 합이다`() {
        // 앞 둘은 이력이 없어 후보가 아니다 — 뒤 셋만 센다.
        weeksOf(900, 900, 500, 490, 400).gateRemaining shouldBe 83
        weeksOf(900, 900, 500, 490, 483).gateRemaining shouldBe 0
        // 후보가 둘뿐이면 셋째 창은 0 에서 시작한다 — 「창을 더 모아야 한다」가 수로 보인다.
        weeksOf(900, 900, 500, 490).gateRemaining shouldBe 483
        weeksOf().gateRemaining shouldBe 483 * 3
        // 문턱을 넘은 후보가 넷이어도 셋만 센다 — 남은 수는 음수가 되지 않는다.
        weeksOf(900, 900, 600, 590, 580, 570).gateRemaining shouldBe 0
    }

    @Test
    fun `추정 통과는 문턱을 넘은 후보 창이 최소 창 수에 닿는 것과 같다`() {
        listOf(
            weeksOf(),
            weeksOf(483),
            weeksOf(483, 483),
            weeksOf(483, 483, 483),
            weeksOf(482, 483, 484, 485),
            weeksOf(1, 2, 3, 1000, 1000, 1000),
            weeksOf(900, 900, 483, 483, 483),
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
    fun `문턱의 세 칸은 양수여야 하고 embargo 만 0 을 받는다`() {
        shouldThrow<IllegalArgumentException> { GATE.copy(minWindowRows = 0) }
        shouldThrow<IllegalArgumentException> { GATE.copy(minWindowCount = 0) }
        shouldThrow<IllegalArgumentException> { GATE.copy(windowDays = 0) }
        shouldThrow<IllegalArgumentException> { GATE.copy(embargoDays = -1) }
        // embargo 0 은 「금지 기간 없음」이라는 뜻 있는 값이다 — 거부하지 않는다.
        GATE.copy(embargoDays = 0).embargoDays shouldBe 0
    }

    /** 자격 통과가 있는데 가장 이른 개찰일이 없으면(또는 반대면) 계수를 지을 수 없다. */
    @Test
    fun `통과 수와 가장 이른 개찰일은 함께 선다`() {
        shouldThrow<IllegalArgumentException> { weeksOf(483).copy(earliestOpenedOn = null) }
        shouldThrow<IllegalArgumentException> { weeksOf().copy(earliestOpenedOn = FIRST_MONDAY) }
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

    /**
     * 연속한 개찰 주들의 크기만 보는 계수 — 자격 통과 표본을 그 주에 필요한 수만큼 쌓는 대신 값으로
     * 짓는다. `earliestOpenedOn` 은 **첫 주의 월요일**이다(실제 꼴: 캠페인이 그 주부터 쌓인다) —
     * 그래서 관문의 이력 요구가 가장 이른 주들을 자연히 뺀다.
     */
    private fun weeksOf(vararg sizes: Int): SampleGaugeCounts {
        val weeks =
            sizes.mapIndexed { index, size ->
                OpeningWeek.of(FIRST_MONDAY.plusWeeks(index.toLong())) to size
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
            earliestOpenedOn = FIRST_MONDAY.takeIf { eligible > 0 },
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
