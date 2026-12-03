package bidvector.app.collection

import bidvector.workflow.evaluation.DivisionAxis
import bidvector.workflow.evaluation.ELIGIBLE_RATE_SCALE
import bidvector.workflow.evaluation.EligibleRate
import bidvector.workflow.evaluation.SampleExclusionReason
import bidvector.workflow.evaluation.SampleGateThreshold
import bidvector.workflow.evaluation.SampleGaugeCounts
import java.math.RoundingMode

/**
 * 계기판이 내는 줄들(M16/16B D-3) — **사람이 읽는 표**([thresholdLine]·[weekLines]·[divisionLines])와
 * **기계가 읽는 한 줄**([gaugeFinishedLine])이다. 실리는 것은 계수와 닫힌 열거값뿐이다: 계정도 공고
 * 식별자도 원문도 이 타입들이 나르지 않으므로 여기서 새는 값은 구조적으로 없다.
 *
 * 마지막 줄의 **칸 집합을 test 가 등식으로 잠근다** — 17K(미실행 경보)가 그 줄을 읽는다. 칸 이름은
 * 열거에서 돌려 짓는다: 새 사유·새 대분류가 생기면 소진 `when` 이 컴파일로 자리를 가리키고 줄에는
 * 자동으로 칸이 하나 더 선다(`snapshotFinishedLine` 과 같은 처방).
 */
internal fun thresholdLine(threshold: SampleGateThreshold): String =
    "sample-gauge threshold minWindowRows=${threshold.minWindowRows} minWindowCount=${threshold.minWindowCount}"

/**
 * **`sortedBy` 를 쓰지 않는다.** 그 inline 함수는 비교자 클래스를 하나 낳고 그 클래스의 `SourceFile` 은
 * stdlib 의 것이라 배포물 내용 게이트(`jarContentGate`·`packageOwnershipGate`)가 거부한다 — 「이 모듈의
 * 산출물은 이 모듈이 게이트를 통과한 소스에서만 나온다」가 그 게이트의 뜻이다. [OpeningWeek] 가
 * `Comparable` 이므로 `sorted()` 하나로 족하다(그 함수는 inline 이 아니다).
 */
internal fun weekLines(counts: SampleGaugeCounts): List<String> =
    counts.weekSizes.keys.sorted().map { week ->
        "sample-gauge week ${week.label} eligible=${counts.weekSizes.getValue(week)}"
    }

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
        "openingWeeks=${counts.weekSizes.size} openingWeekCandidates=${counts.candidateWeeks} " +
        "openingWeekLargest=${counts.largestWeek} openingWeekQualifying=${counts.qualifyingWeeks} " +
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
        // **척도를 여기서 고정한다**(cr L-2). `Rate` 는 생성에서 `stripTrailingZeros()` 를 걸어 1/2 을
        // `0.5` 로, 전부 통과를 `1` 로 만든다 — 그 꼴이 나가면 17K 가 기대하는 자리 수가 날마다 바뀐다.
        // `UNNECESSARY` 는 값이 그 척도에 **정확히** 담기지 않으면 던지므로, 척도가 어긋난 날 조용하지 않다.
        is EligibleRate.Measured -> {
            rate.rate.fraction
                .setScale(ELIGIBLE_RATE_SCALE, RoundingMode.UNNECESSARY)
                .toPlainString()
        }

        EligibleRate.Unmeasurable -> {
            "unmeasurable"
        }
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
