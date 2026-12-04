package bidvector.workflow.evaluation

import bidvector.decision.BidNowReason
import bidvector.decision.ReviewReason
import bidvector.decision.SkipReason
import bidvector.decision.Verdict

/*
 * **판정 사다리의 투영**(M17/17D) — `EvaluationSnapshotAxes.kt` 가 선언한 열거로 가는 소진 `when` 들.
 *
 * 이 파일은 **사다리 자신의 결과**를 투영한다 — `CandidateEvaluation` 과 `EvaluationDropReason` 에서
 * 나오는 축이다. 사실 축(면허·하한·ML·알림함)은 `EvaluationSnapshotFactProjection.kt` 가 든다:
 * 한 파일에 두면 사다리 갈래가 늘 때 고칠 자리와 도메인 사실이 늘 때 고칠 자리가 섞인다.
 */

internal fun snapshotOutcomeOf(evaluation: CandidateEvaluation): SnapshotOutcome =
    when (evaluation) {
        is CandidateEvaluation.Reached -> SnapshotOutcome.REACHED
        is CandidateEvaluation.NotReached -> SnapshotOutcome.NOT_REACHED
    }

internal fun snapshotVerdictOf(evaluation: CandidateEvaluation): SnapshotVerdict? =
    when (evaluation) {
        is CandidateEvaluation.NotReached -> {
            null
        }

        is CandidateEvaluation.Reached -> {
            when (evaluation.verdict) {
                is Verdict.BidNow -> SnapshotVerdict.BID_NOW
                is Verdict.Review -> SnapshotVerdict.REVIEW
                is Verdict.Skip -> SnapshotVerdict.SKIP
            }
        }
    }

internal fun snapshotVerdictReasonsOf(evaluation: CandidateEvaluation): List<SnapshotVerdictReason> =
    when (evaluation) {
        is CandidateEvaluation.NotReached -> {
            emptyList()
        }

        is CandidateEvaluation.Reached -> {
            when (val verdict = evaluation.verdict) {
                is Verdict.BidNow -> verdict.reasons.map(::bidNowReasonTag)
                is Verdict.Review -> verdict.reasons.map(::reviewReasonTag)
                is Verdict.Skip -> listOf(skipReasonTag(verdict.reason))
            }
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

/**
 * 탈락 단계 → 저장 어휘. 단계를 더하면 여기서 컴파일이 멈춘다(이 축의 유일한 사상 자리다).
 */
fun snapshotDropStageOf(stage: EvaluationStage): SnapshotDropStage =
    when (stage) {
        EvaluationStage.NoticeLifecycle -> SnapshotDropStage.NOTICE_LIFECYCLE
        EvaluationStage.WatchGate -> SnapshotDropStage.WATCH_GATE
        EvaluationStage.LicenseGate -> SnapshotDropStage.LICENSE_GATE
        EvaluationStage.ThresholdConfiguration -> SnapshotDropStage.THRESHOLD_CONFIGURATION
        EvaluationStage.AnalysisBudget -> SnapshotDropStage.ANALYSIS_BUDGET
        EvaluationStage.MlAvailability -> SnapshotDropStage.ML_AVAILABILITY
        EvaluationStage.ScoreThreshold -> SnapshotDropStage.SCORE_THRESHOLD
    }
