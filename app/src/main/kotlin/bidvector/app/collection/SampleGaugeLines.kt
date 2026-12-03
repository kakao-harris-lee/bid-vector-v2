package bidvector.app.collection

import bidvector.workflow.evaluation.DivisionAxis
import bidvector.workflow.evaluation.EligibleRate
import bidvector.workflow.evaluation.SampleExclusionReason
import bidvector.workflow.evaluation.SampleGateThreshold
import bidvector.workflow.evaluation.SampleGaugeCounts

/**
 * 계기판이 내는 줄들(M16/16B D-3) — **사람이 읽는 표**([thresholdLine]·[weekLines]·[divisionLines])와
 * **기계가 읽는 한 줄**([gaugeFinishedLine])이다. 실리는 것은 계수와 닫힌 열거값뿐이다: 계정도 공고
 * 식별자도 원문도 이 타입들이 나르지 않으므로 여기서 새는 값은 구조적으로 없다.
 *
 * 마지막 줄의 **칸 집합을 test 가 등식으로 잠근다** — 17K(미실행 경보)가 그 줄을 읽는다. 칸 이름은
 * 열거에서 돌려 짓는다: 새 사유·새 대분류가 생기면 소진 `when` 이 컴파일로 자리를 가리키고 줄에는
 * 자동으로 칸이 하나 더 선다(`snapshotFinishedLine` 과 같은 처방).
 */
/**
 * 계기판의 종료 코드(M16/16B D-4) — **둘뿐이다.** 잠글 상태가 없어 `ALREADY_RUNNING`·`UNLOCKABLE` 이
 * 서지 않고, 멈출 예산이 없어 `INCOMPLETE` 도 서지 않는다. 형제 갈래의 열거를 빌려 쓰면 쓰지 않는 값
 * 셋이 래퍼의 번역 표에 남고, 그 자리가 곧 「경보가 거꾸로 우는」 통로다 — 래퍼의 `case` 와 이 열거의
 * **집합 등식**을 `tools/prod-guards-check.sh` 가 잰다.
 *
 * `COMPLETE` 는 **쟀다**이고 관문 미달도 그 값이다 — 통과 여부는 코드가 아니라
 * [SampleGaugeCounts.gateEstimatedPass] 칸이다(unit 이 「통과」를 실패로 읽지 않게).
 */
enum class SampleGaugeExitCode(
    val value: Int,
) {
    COMPLETE(0),
    FAILED(1),
}

internal fun thresholdLine(threshold: SampleGateThreshold): String =
    "sample-gauge threshold minWindowRows=${threshold.minWindowRows} minWindowCount=${threshold.minWindowCount}"

internal fun weekLines(counts: SampleGaugeCounts): List<String> =
    counts.weekSizes.entries
        .sortedBy { it.key.label }
        .map { (week, size) -> "sample-gauge week ${week.label} eligible=$size" }

internal fun divisionLines(counts: SampleGaugeCounts): List<String> =
    DivisionAxis.entries.map { axis ->
        "sample-gauge division ${divisionField(axis)} notices=${counts.divisionNotices[axis] ?: 0} " +
            "coded=${counts.divisionWithCategoryCode[axis] ?: 0}"
    }

internal fun gaugeFinishedLine(counts: SampleGaugeCounts): String =
    "sample-gauge finished promotedRows=${counts.promotedRows} " +
        "noticeAbsent=${counts.noticeAbsent} openingVanished=${counts.openingVanished} " +
        "judged=${counts.judged} eligible=${counts.eligible} eligibleRate=${rateField(counts.eligibleRate)} " +
        exclusionFields(counts) + " " +
        divisionFields(counts) + " " +
        "openingWeeks=${counts.weekSizes.size} openingWeekLargest=${counts.largestWeek} " +
        "openingWeekQualifying=${counts.qualifyingWeeks} " +
        "gateMinWindowRows=${counts.threshold.minWindowRows} " +
        "gateMinWindowCount=${counts.threshold.minWindowCount} " +
        "gateRemaining=${counts.gateRemaining} gateEstimatedPass=${counts.gateEstimatedPass}"

/** 사유별 수 — 0 인 사유도 칸으로 선다(닫힌 열거라 칸이 사라지면 그것이 신호다). */
private fun exclusionFields(counts: SampleGaugeCounts): String =
    SampleExclusionReason.entries.joinToString(" ") { reason ->
        "${exclusionField(reason)}=${counts.excluded[reason] ?: 0}"
    }

private fun divisionFields(counts: SampleGaugeCounts): String =
    DivisionAxis.entries.joinToString(" ") { axis ->
        "divisionNotices${divisionField(axis)}=${counts.divisionNotices[axis] ?: 0} " +
            "divisionCoded${divisionField(axis)}=${counts.divisionWithCategoryCode[axis] ?: 0}"
    }

/**
 * 분모가 0 이면 **`unmeasurable`** 이다 — 0 이나 1 로 적으면 「표본이 하나도 없다」와 「전부
 * 떨어졌다」가 같은 수가 된다.
 */
private fun rateField(rate: EligibleRate): String =
    when (rate) {
        is EligibleRate.Measured -> rate.rate.fraction.toPlainString()
        EligibleRate.Unmeasurable -> "unmeasurable"
    }

/** 소진 `when` — 새 사유를 더하면 컴파일이 여기를 가리킨다. */
private fun exclusionField(reason: SampleExclusionReason): String =
    when (reason) {
        SampleExclusionReason.RANK_ONE_RATE_MISSING -> "excludedRankOneRateMissing"
        SampleExclusionReason.RESERVE_PRICE_COUNT_MISMATCH -> "excludedReservePriceCountMismatch"
        SampleExclusionReason.RESERVE_PRICE_SEQUENCE_INVALID -> "excludedReservePriceSequenceInvalid"
        SampleExclusionReason.RESERVE_PRICE_MISSING -> "excludedReservePriceMissing"
        SampleExclusionReason.DRAW_NUMBERS_OUT_OF_RANGE -> "excludedDrawNumbersOutOfRange"
        SampleExclusionReason.BASE_AMOUNT_MISSING -> "excludedBaseAmountMissing"
        SampleExclusionReason.OPENING_DATE_MISSING -> "excludedOpeningDateMissing"
        SampleExclusionReason.CANDIDATE_VANISHED -> "excludedCandidateVanished"
    }

/** 소진 `when` — [exclusionField] 와 같은 사유. */
private fun divisionField(axis: DivisionAxis): String =
    when (axis) {
        DivisionAxis.GOODS -> "Goods"
        DivisionAxis.SERVICE -> "Service"
        DivisionAxis.CONSTRUCTION -> "Construction"
        DivisionAxis.FOREIGN -> "Foreign"
        DivisionAxis.UNKNOWN -> "Unknown"
    }
