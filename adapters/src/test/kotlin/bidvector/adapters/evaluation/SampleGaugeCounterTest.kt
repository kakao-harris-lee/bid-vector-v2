package bidvector.adapters.evaluation

import bidvector.adapters.persistence.ELIGIBLE_RESERVE_PRICE_ROWS
import bidvector.adapters.persistence.eligibleOpeningResult
import bidvector.adapters.persistence.minimalNoticeCollected
import bidvector.adapters.persistence.noticeObservation
import bidvector.adapters.persistence.reservePriceRows
import bidvector.procurement.BusinessDivision
import bidvector.procurement.Notice
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.NoticeReader
import bidvector.procurement.OpeningResult
import bidvector.procurement.OpeningResultReader
import bidvector.sharedkernel.NoticeRound
import bidvector.workflow.evaluation.DivisionAxis
import bidvector.workflow.evaluation.OpeningWeek
import bidvector.workflow.evaluation.SampleExclusionReason
import bidvector.workflow.evaluation.SampleGateThreshold
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private val NOW: Instant = Instant.parse("2026-11-20T00:00:00Z")
private val GATE = SampleGateThreshold(minWindowRows = 483, minWindowCount = 3, windowDays = 7, embargoDays = 7)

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
                        shortRows to opening(reserveRows = ELIGIBLE_RESERVE_PRICE_ROWS - 1),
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

    /**
     * 이력 규칙이 **지나는 경로**를 잠근다(vr r2 R1) — 행이 누산기를 지나며 가장 이른 개찰일이 잡히고,
     * 그 값 하나가 후보 창 수를 정한다. 가장 이른 날을 **가운데**로 흘리므로 최소를 「첫 값」·「마지막
     * 값」·최대값 어느 것으로 바꿔도 두 단언이 함께 붉는다(앞 판은 이력 test 가 전부 값을 손으로
     * 넣어, 누산기를 `.max()` 로 바꾼 변이가 계기판 test 전부에서 초록이었다).
     */
    @Test
    fun `가장 이른 개찰일은 흘린 행에서 잡히고 후보 창 수를 정한다`() {
        val middle = idOf("GAUGE-FLOW-W46")
        val earliest = idOf("GAUGE-FLOW-W44")
        val latest = idOf("GAUGE-FLOW-W47")
        val keys = listOf(middle, earliest, latest)

        val counts =
            count(
                keys = keys,
                notices = keys.associateWith { notice() },
                openings =
                    mapOf(
                        middle to opening(actualOpeningAt = Instant.parse("2026-11-09T01:00:00Z")),
                        earliest to opening(actualOpeningAt = Instant.parse("2026-10-26T01:00:00Z")),
                        latest to opening(actualOpeningAt = Instant.parse("2026-11-16T01:00:00Z")),
                    ),
            )

        counts.earliestOpenedOn shouldBe LocalDate.of(2026, 10, 26)
        counts.weekSizes.size shouldBe 3
        // 가장 이른 주는 embargo 를 넘지 못해 후보가 아니다 — 최소가 다른 날로 가면 이 수가 0 이 된다.
        counts.candidateWeeks shouldBe 2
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
        return Notice.collected(
            minimalNoticeCollected(
                id,
                noticeObservation(id, NOW),
                categoryCode = categoryCode,
                baseAmountWon = baseAmountWon,
                division = division,
            ),
        )
    }

    private fun opening(
        actualOpeningAt: Instant = Instant.parse("2026-11-02T01:00:00Z"),
        reserveRows: Int = ELIGIBLE_RESERVE_PRICE_ROWS,
    ): OpeningResult {
        val observedAt = NOW.minusSeconds(1)
        return eligibleOpeningResult(
            idOf("GAUGE-NOTICE-000"),
            observedAt,
            actualOpeningAt,
            reservePriceRows(observedAt, reserveRows),
        )
    }
}
