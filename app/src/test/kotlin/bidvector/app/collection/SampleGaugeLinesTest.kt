package bidvector.app.collection

import bidvector.workflow.evaluation.DivisionAxis
import bidvector.workflow.evaluation.OpeningWeek
import bidvector.workflow.evaluation.SampleExclusionReason
import bidvector.workflow.evaluation.SampleGateThreshold
import bidvector.workflow.evaluation.SampleGaugeCounts
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalDate

/**
 * 17K 가 읽는 **칸 집합**이다 — 한 문자열로 두는 것은 꼴 때문이 아니라 **한 자리**이기 때문이다(칸이
 * 서른을 넘어 인자 목록으로 두면 그 목록 자체가 읽히지 않는다).
 */
private val EXPECTED_FIELDS =
    (
        "promotedRows noticeAbsent openingVanished judged eligible eligibleRate " +
            "excludedRankOneRateMissing excludedReservePriceCountMismatch " +
            "excludedReservePriceSequenceInvalid excludedReservePriceMissing " +
            "excludedDrawNumbersOutOfRange excludedBaseAmountMissing " +
            "excludedOpeningDateMissing excludedCandidateVanished " +
            "divisionNoticesGoods divisionCodedGoods divisionNoticesService divisionCodedService " +
            "divisionNoticesConstruction divisionCodedConstruction " +
            "divisionNoticesForeign divisionCodedForeign divisionNoticesUnknown divisionCodedUnknown " +
            "openingWeeks openingWeekCandidates openingWeekLargest openingWeekQualifying " +
            "gateMinWindowRows gateMinWindowCount gateRemaining gateEstimatedPass"
    ).split(" ").toSet()

/**
 * M16/16B D-3 — 계기판 마지막 줄의 **칸↔계수 배선**과 **칸 집합**을 잠근다. 그 줄이 계수들의 유일한
 * 기계 판독 자리이고 17K(미실행 경보)가 뒤에 읽는다.
 *
 * 값을 **서로 겹치지 않는 수**로 준다 — 그래야 두 계수를 서로 바꾼 변이도, 칸을 리터럴로 바꾼
 * 변이도 붉어진다(형제 러너의 같은 판단: 전 계수가 0 인 fixture 로는 리터럴 `0` 변이가 초록이었다).
 */
class SampleGaugeLinesTest {
    private val week1 = OpeningWeek.of(LocalDate.of(2026, 11, 2))
    private val week2 = OpeningWeek.of(LocalDate.of(2026, 11, 16))
    private val week3 = OpeningWeek.of(LocalDate.of(2026, 11, 23))

    private fun distinctCounts(): SampleGaugeCounts =
        SampleGaugeCounts(
            promotedRows = 28,
            noticeAbsent = 2,
            openingVanished = 3,
            eligible = 5,
            excluded =
                mapOf(
                    SampleExclusionReason.RANK_ONE_RATE_MISSING to 7,
                    SampleExclusionReason.BASE_AMOUNT_MISSING to 11,
                ),
            weekSizes = mapOf(week1 to 13, week2 to 9, week3 to 21),
            divisionNotices = mapOf(DivisionAxis.CONSTRUCTION to 19, DivisionAxis.SERVICE to 4),
            divisionWithCategoryCode = mapOf(DivisionAxis.SERVICE to 1),
            // **첫 주는 후보가 아니다**(vr r2 R3) — 가장 이른 개찰일이 그 주 안이라 embargo 를 넘지
            // 못한다. 그래서 창 넷의 칸이 서로 다른 수다(창 3 · 후보 2 · 최대 21 · 문턱 넘은 후보 1).
            // 앞 판은 모든 주가 후보라 창 수와 후보 수가 같은 값이었고, 그 둘을 바꿔 쓴 변이가 초록이었다.
            earliestOpenedOn = LocalDate.of(2026, 11, 2),
            threshold = SampleGateThreshold(minWindowRows = 15, minWindowCount = 2, windowDays = 7, embargoDays = 7),
        )

    @Test
    fun `계수마다 다른 수를 주면 줄의 칸이 그 수를 그대로 싣는다`() {
        gaugeFinishedLine(distinctCounts()) shouldBe
            "sample-gauge finished promotedRows=28 noticeAbsent=2 openingVanished=3 judged=23 " +
            "eligible=5 eligibleRate=0.2174 " +
            "excludedRankOneRateMissing=7 excludedReservePriceCountMismatch=0 " +
            "excludedReservePriceSequenceInvalid=0 excludedReservePriceMissing=0 " +
            "excludedDrawNumbersOutOfRange=0 excludedBaseAmountMissing=11 " +
            "excludedOpeningDateMissing=0 excludedCandidateVanished=0 " +
            "divisionNoticesGoods=0 divisionCodedGoods=0 divisionNoticesService=4 divisionCodedService=1 " +
            "divisionNoticesConstruction=19 divisionCodedConstruction=0 " +
            "divisionNoticesForeign=0 divisionCodedForeign=0 " +
            "divisionNoticesUnknown=0 divisionCodedUnknown=0 " +
            "openingWeeks=3 openingWeekCandidates=2 openingWeekLargest=21 openingWeekQualifying=1 " +
            "gateMinWindowRows=15 gateMinWindowCount=2 gateRemaining=6 gateEstimatedPass=false"
    }

    /** 17K 가 읽는 **칸 집합**이다 — 칸이 사라지거나 이름이 바뀌면 이 등식이 먼저 붉어진다. */
    @Test
    fun `마지막 줄의 칸 집합은 닫힌 열거다`() {
        val fields =
            gaugeFinishedLine(distinctCounts())
                .removePrefix("sample-gauge finished ")
                .split(" ")
                .map { it.substringBefore('=') }

        fields.toSet().size shouldBe fields.size
        fields.toSet() shouldBe EXPECTED_FIELDS
    }

    /**
     * **척도가 고정이다**(cr L-2). `Rate` 는 생성에서 `stripTrailingZeros()` 를 걸어 1/2 을 `0.5`,
     * 전부 통과를 `1` 로 만든다 — 그 꼴이 나가면 17K 가 기대하는 자리 수가 날마다 바뀐다. 후행 0 이
     * 생기는 두 사례를 여기서 잠근다(5/23 사례만으로는 그 경로를 비껴간다).
     */
    @Test
    fun `통과율 칸은 늘 소수 네 자리다 — 후행 0 이 깎이지 않는다`() {
        rateFieldOf(eligible = 1, excludedCount = 1) shouldBe "0.5000"
        rateFieldOf(eligible = 3, excludedCount = 0) shouldBe "1.0000"
        rateFieldOf(eligible = 0, excludedCount = 4) shouldBe "0.0000"
    }

    private fun rateFieldOf(
        eligible: Int,
        excludedCount: Int,
    ): String {
        val counts =
            SampleGaugeCounts(
                promotedRows = eligible + excludedCount,
                noticeAbsent = 0,
                openingVanished = 0,
                eligible = eligible,
                excluded =
                    if (excludedCount ==
                        0
                    ) {
                        emptyMap()
                    } else {
                        mapOf(SampleExclusionReason.RANK_ONE_RATE_MISSING to excludedCount)
                    },
                weekSizes = if (eligible == 0) emptyMap() else mapOf(week1 to eligible),
                divisionNotices = emptyMap(),
                divisionWithCategoryCode = emptyMap(),
                earliestOpenedOn = if (eligible == 0) null else LocalDate.of(2026, 10, 1),
                threshold =
                    SampleGateThreshold(minWindowRows = 483, minWindowCount = 3, windowDays = 7, embargoDays = 7),
            )
        return gaugeFinishedLine(counts).substringAfter(" eligibleRate=").substringBefore(" ")
    }

    /** 분모가 0 이면 수를 지어내지 않는다 — 0 으로 적으면 「표본 없음」과 「전부 탈락」이 같은 값이다. */
    @Test
    fun `표본이 하나도 없으면 통과율 칸은 unmeasurable 이다`() {
        val empty =
            SampleGaugeCounts(
                promotedRows = 0,
                noticeAbsent = 0,
                openingVanished = 0,
                eligible = 0,
                excluded = emptyMap(),
                weekSizes = emptyMap(),
                divisionNotices = emptyMap(),
                divisionWithCategoryCode = emptyMap(),
                earliestOpenedOn = null,
                threshold =
                    SampleGateThreshold(minWindowRows = 483, minWindowCount = 3, windowDays = 7, embargoDays = 7),
            )

        val line = gaugeFinishedLine(empty)

        (" eligibleRate=unmeasurable " in line) shouldBe true
        (" gateRemaining=1449 " in line) shouldBe true
        line.endsWith(" gateEstimatedPass=false") shouldBe true
    }

    @Test
    fun `사람이 읽는 표는 문턱·창·대분류 순이다`() {
        val counts = distinctCounts()

        thresholdLine(counts.threshold) shouldBe "sample-gauge threshold minWindowRows=15 minWindowCount=2"
        // **한쪽은 리터럴이다**(cr L-5) — 산출물을 기대값으로 쓰면 표기 변이가 이 줄에서 보이지 않는다.
        weekLines(counts) shouldBe
            listOf(
                "sample-gauge week 2026-W45 eligible=13",
                "sample-gauge week 2026-W47 eligible=9",
                "sample-gauge week 2026-W48 eligible=21",
            )
        divisionLines(counts) shouldBe
            listOf(
                "sample-gauge division Goods notices=0 coded=0",
                "sample-gauge division Service notices=4 coded=1",
                "sample-gauge division Construction notices=19 coded=0",
                "sample-gauge division Foreign notices=0 coded=0",
                "sample-gauge division Unknown notices=0 coded=0",
            )
    }
}
