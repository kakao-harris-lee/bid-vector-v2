package bidvector.workflow.evaluation

import bidvector.decision.BidNowReason
import bidvector.decision.PublishedFloorTrust
import bidvector.decision.ReviewReason
import bidvector.decision.SkipReason
import bidvector.decision.Verdict
import bidvector.qualification.LicenseVerdict
import bidvector.qualification.UncertainReason
import bidvector.strategy.WatchRuleId
import bidvector.strategy.WatchUndeterminableReason
import bidvector.workflow.notificationinbox.NotificationInboxOutcome

/*
 * **얼린 평가의 축 어휘**(M17/17D, 계약 D-17D-1 개정) — 스냅샷이 적는 축의 열거와, 도메인 값에서
 * 그 열거로 가는 **소진 `when`** 들.
 *
 * 왜 `app.http` 가 아니라 여기인가: 스냅샷을 쓰고 읽는 것은 `adapters` 이고 그 모듈은 `app` 을 볼
 * 수 없다(의존 방향). 어휘를 `app` 에 두면 DB 에 들어가는 값이 **타입 없는 문자열**이 되고, 그러면
 * 「그때 그 판정이었다」를 적는 칸이 어느 어휘를 쓰는지 아무도 강제하지 않는다.
 *
 * **열거 이름이 wire 토큰과 같다.** 같게 둔 것은 우연이 아니라 `app` 의 응답 조립이 `name` 을 그대로
 * 싣게 하려는 것이다 — 세 번째 어휘(DB 토큰)가 생기지 않는다. 그 등식은
 * `EvaluationSnapshotVocabularyTest` 가 `app` 의 표시 열거와 대조해 잰다.
 *
 * **왜 도메인 sealed 를 그대로 싣지 않는가**: [CandidateEvaluation] · [Verdict] ·
 * `PublishedFloorTrust.Trusted` 의 생성자가 `internal` 이라 저장소가 **읽을 수는 있어도 되살릴 수
 * 없고**, `LicenseVerdict.Ineligible(missingByGroup)` 은 되살리려면 그룹마다 빈 면허 집합을 지어내야
 * 한다(그 행은 「그 그룹에 모자란 면허가 없다」고 거짓말한다). 그래서 **투영을 얼린다** — 투영이
 * 잃는 것은 응답이 이미 잃는 것과 같다(계약 D-17D-1 「그룹↔면허 짝」).
 */

/** 판정에 이르렀는가 — [CandidateEvaluation] 두 갈래. */
enum class SnapshotOutcome {
    REACHED,
    NOT_REACHED,
}

/** 판정 — `decision.Verdict` 세 갈래. 이르지 못한 평가에는 없다. */
enum class SnapshotVerdict {
    BID_NOW,
    REVIEW,
    SKIP,
}

/** 판정 사유 — `BidNowReason` ∪ `ReviewReason` ∪ `SkipReason` 의 합집합 어휘다. */
enum class SnapshotVerdictReason {
    PRIORITY_ABOVE_BID_NOW_THRESHOLD,
    FORCE_BID_OVERRIDE,
    PRIORITY_IN_REVIEW_BAND,
    ML_UNAVAILABLE,
    CAPACITY_HOLD,
    LOW_PRIORITY,
}

/** 어디서 멈췄는가의 **사유** — [EvaluationDropReason] 열하나. 단계는 [EvaluationStage] 가 든다. */
enum class SnapshotDropReason {
    NOTICE_NOT_BIDDABLE,
    WATCH_GATE_NOT_CONFIGURED,
    WATCH_GATE_REJECTED,
    WATCH_GATE_UNDETERMINABLE,
    WATCH_SUBJECT_UNAVAILABLE,
    LICENSE_INELIGIBLE,
    ACTION_THRESHOLDS_NOT_CONFIGURED,
    ANALYSIS_BUDGET_EXHAUSTED,
    SIMILARITY_PROJECTION_NOT_READY,
    BELOW_MINIMUM_MATCH_SCORE,
    BELOW_MINIMUM_PROBABILITY_SCORE,
}

/** 걸린 감시 규칙 — `strategy.WatchRuleId` 일곱. **사용자 작명이 아니다**(계약 D-17D-12). */
enum class SnapshotWatchRule {
    FOCUS_CATEGORY,
    FOCUS_REGION,
    EXCLUDE_REGION,
    REQUIRED_KEYWORD,
    EXCLUDE_KEYWORD,
    MIN_BUDGET,
    MAX_BUDGET,
}

/**
 * 감시 축 판정 불가의 **축 수준** 사유 — 안쪽 `ReasonCode`(과세 불일치·provenance 미선언)는
 * 응답에 칸이 없고 스냅샷에도 없다(응답이 잃는 것과 같은 것을 잃는다).
 */
enum class SnapshotWatchUndeterminable {
    BASE_AMOUNT_ABSENT,
    BUDGET_NOT_COMPARABLE,
}

/** 면허 자격 판정 — `Uncertain ≠ Ineligible`(U-5)이 이 열거에서도 유지된다. */
enum class SnapshotLicenseVerdict {
    ELIGIBLE,
    INELIGIBLE,
    UNCERTAIN,
}

/** 면허 판정 미결 사유 — `qualification.UncertainReason` 다섯. */
enum class SnapshotUncertainReason {
    REQUIREMENT_DATA_ABSENT,
    REQUIREMENT_UNPARSABLE,
    OPERATOR_LICENSES_NOT_DECLARED,
    COLLECTION_FAILED,
    PERMITTED_INDUSTRY_COMBINATION_RULE_UNDECIDED,
}

/** 게시 하한율이 근거로 설 수 있는가 — DEC-10 게이트 판정 넷과 하나씩 맞물린다. */
enum class SnapshotFloorGrounds {
    USABLE,
    ABSENT,
    IMPLAUSIBLE,
    ORIGIN_NOT_PUBLISHED,
}

/** ML 단계에서 무엇이 일어났는가 — 「이르지 못했다」와 「미가용」은 다른 사실이다. */
enum class SnapshotMlState {
    ANALYZED,
    UNAVAILABLE,
    SIMILARITY_PROJECTION_NOT_READY,
    NOT_REACHED,
}

/** 알림함 기록의 처분 — `null`(계정 주체 없음)은 이 열거 밖이고 사유 칸이 말한다. */
enum class SnapshotInboxRecord {
    RECORDED_NEW,
    RECORDED_UPDATED,
    NOT_RECORDED,
}

internal fun snapshotOutcomeOf(evaluation: CandidateEvaluation): SnapshotOutcome =
    when (evaluation) {
        is CandidateEvaluation.Reached -> SnapshotOutcome.REACHED
        is CandidateEvaluation.NotReached -> SnapshotOutcome.NOT_REACHED
    }

internal fun snapshotVerdictOf(evaluation: CandidateEvaluation): SnapshotVerdict? =
    when (evaluation) {
        is CandidateEvaluation.NotReached -> null
        is CandidateEvaluation.Reached ->
            when (evaluation.verdict) {
                is Verdict.BidNow -> SnapshotVerdict.BID_NOW
                is Verdict.Review -> SnapshotVerdict.REVIEW
                is Verdict.Skip -> SnapshotVerdict.SKIP
            }
    }

internal fun snapshotVerdictReasonsOf(evaluation: CandidateEvaluation): List<SnapshotVerdictReason> =
    when (evaluation) {
        is CandidateEvaluation.NotReached -> emptyList()
        is CandidateEvaluation.Reached ->
            when (val verdict = evaluation.verdict) {
                is Verdict.BidNow -> verdict.reasons.map(::bidNowReasonTag)
                is Verdict.Review -> verdict.reasons.map(::reviewReasonTag)
                is Verdict.Skip -> listOf(skipReasonTag(verdict.reason))
            }
    }

private fun bidNowReasonTag(reason: BidNowReason): SnapshotVerdictReason =
    when (reason) {
        is BidNowReason.PriorityAboveBidNowThreshold -> SnapshotVerdictReason.PRIORITY_ABOVE_BID_NOW_THRESHOLD
        is BidNowReason.ForceBidOverride -> SnapshotVerdictReason.FORCE_BID_OVERRIDE
    }

private fun reviewReasonTag(reason: ReviewReason): SnapshotVerdictReason =
    when (reason) {
        is ReviewReason.PriorityInReviewBand -> SnapshotVerdictReason.PRIORITY_IN_REVIEW_BAND
        is ReviewReason.MlUnavailable -> SnapshotVerdictReason.ML_UNAVAILABLE
    }

private fun skipReasonTag(reason: SkipReason): SnapshotVerdictReason =
    when (reason) {
        SkipReason.CapacityHold -> SnapshotVerdictReason.CAPACITY_HOLD
        SkipReason.LowPriority -> SnapshotVerdictReason.LOW_PRIORITY
    }

internal fun snapshotDropReasonOf(reason: EvaluationDropReason): SnapshotDropReason =
    when (reason) {
        is EvaluationDropReason.NoticeNotBiddable -> SnapshotDropReason.NOTICE_NOT_BIDDABLE
        is EvaluationDropReason.WatchGateNotConfigured -> SnapshotDropReason.WATCH_GATE_NOT_CONFIGURED
        is EvaluationDropReason.WatchGateRejected -> SnapshotDropReason.WATCH_GATE_REJECTED
        is EvaluationDropReason.WatchGateUndeterminable -> SnapshotDropReason.WATCH_GATE_UNDETERMINABLE
        EvaluationDropReason.WatchSubjectUnavailable -> SnapshotDropReason.WATCH_SUBJECT_UNAVAILABLE
        is EvaluationDropReason.LicenseIneligible -> SnapshotDropReason.LICENSE_INELIGIBLE
        EvaluationDropReason.ActionThresholdsNotConfigured -> SnapshotDropReason.ACTION_THRESHOLDS_NOT_CONFIGURED
        EvaluationDropReason.AnalysisBudgetExhausted -> SnapshotDropReason.ANALYSIS_BUDGET_EXHAUSTED
        EvaluationDropReason.SimilarityProjectionNotReady -> SnapshotDropReason.SIMILARITY_PROJECTION_NOT_READY
        is EvaluationDropReason.BelowMinimumMatchScore -> SnapshotDropReason.BELOW_MINIMUM_MATCH_SCORE
        is EvaluationDropReason.BelowMinimumProbabilityScore -> SnapshotDropReason.BELOW_MINIMUM_PROBABILITY_SCORE
    }

internal fun snapshotWatchRuleTag(rule: WatchRuleId): SnapshotWatchRule =
    when (rule) {
        WatchRuleId.FocusCategory -> SnapshotWatchRule.FOCUS_CATEGORY
        WatchRuleId.FocusRegion -> SnapshotWatchRule.FOCUS_REGION
        WatchRuleId.ExcludeRegion -> SnapshotWatchRule.EXCLUDE_REGION
        WatchRuleId.RequiredKeyword -> SnapshotWatchRule.REQUIRED_KEYWORD
        WatchRuleId.ExcludeKeyword -> SnapshotWatchRule.EXCLUDE_KEYWORD
        WatchRuleId.MinBudget -> SnapshotWatchRule.MIN_BUDGET
        WatchRuleId.MaxBudget -> SnapshotWatchRule.MAX_BUDGET
    }

internal fun snapshotWatchUndeterminableOf(reason: WatchUndeterminableReason): SnapshotWatchUndeterminable =
    when (reason) {
        is WatchUndeterminableReason.BaseAmountAbsent -> SnapshotWatchUndeterminable.BASE_AMOUNT_ABSENT
        is WatchUndeterminableReason.BudgetNotComparable -> SnapshotWatchUndeterminable.BUDGET_NOT_COMPARABLE
    }

internal fun snapshotLicenseVerdictOf(verdict: LicenseVerdict): SnapshotLicenseVerdict =
    when (verdict) {
        is LicenseVerdict.Eligible -> SnapshotLicenseVerdict.ELIGIBLE
        is LicenseVerdict.Ineligible -> SnapshotLicenseVerdict.INELIGIBLE
        is LicenseVerdict.Uncertain -> SnapshotLicenseVerdict.UNCERTAIN
    }

internal fun snapshotUncertainReasonOf(reason: UncertainReason): SnapshotUncertainReason =
    when (reason) {
        UncertainReason.RequirementDataAbsent -> SnapshotUncertainReason.REQUIREMENT_DATA_ABSENT
        UncertainReason.RequirementUnparsable -> SnapshotUncertainReason.REQUIREMENT_UNPARSABLE
        UncertainReason.OperatorLicensesNotDeclared -> SnapshotUncertainReason.OPERATOR_LICENSES_NOT_DECLARED
        UncertainReason.CollectionFailed -> SnapshotUncertainReason.COLLECTION_FAILED
        UncertainReason.PermittedIndustryCombinationRuleUndecided ->
            SnapshotUncertainReason.PERMITTED_INDUSTRY_COMBINATION_RULE_UNDECIDED
    }

internal fun snapshotFloorGroundsOf(trust: PublishedFloorTrust): SnapshotFloorGrounds =
    when (trust) {
        is PublishedFloorTrust.Trusted -> SnapshotFloorGrounds.USABLE
        PublishedFloorTrust.Absent -> SnapshotFloorGrounds.ABSENT
        is PublishedFloorTrust.Implausible -> SnapshotFloorGrounds.IMPLAUSIBLE
        is PublishedFloorTrust.OriginNotJudged -> SnapshotFloorGrounds.ORIGIN_NOT_PUBLISHED
    }

internal fun snapshotMlStateOf(outcome: MlAnalysisOutcome?): SnapshotMlState =
    when (outcome) {
        null -> SnapshotMlState.NOT_REACHED
        is MlAnalysisOutcome.Analyzed -> SnapshotMlState.ANALYZED
        is MlAnalysisOutcome.Unavailable -> SnapshotMlState.UNAVAILABLE
        is MlAnalysisOutcome.SimilarityProjectionNotReady -> SnapshotMlState.SIMILARITY_PROJECTION_NOT_READY
    }

internal fun snapshotInboxRecordOf(outcome: NotificationInboxOutcome?): SnapshotInboxRecord =
    when (outcome) {
        NotificationInboxOutcome.Created -> SnapshotInboxRecord.RECORDED_NEW
        NotificationInboxOutcome.Updated -> SnapshotInboxRecord.RECORDED_UPDATED
        NotificationInboxOutcome.Failed, null -> SnapshotInboxRecord.NOT_RECORDED
    }
