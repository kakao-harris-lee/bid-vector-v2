package bidvector.workflow.evaluation

import bidvector.decision.PublishedFloorTrust
import bidvector.qualification.LicenseVerdict
import bidvector.qualification.UncertainReason
import bidvector.strategy.WatchRuleId
import bidvector.strategy.WatchUndeterminableReason
import bidvector.workflow.notificationinbox.NotificationInboxOutcome

/*
 * **함께 얼리는 사실의 투영**(M17/17D) — `EvaluationSnapshotAxes.kt` 가 선언한 열거로 가는 소진 `when` 들.
 *
 * 이 파일은 사다리 **밖의** 도메인 값을 투영한다 — 감시 규칙 · 면허 판정 · 게시 하한 신뢰 · ML
 * 상태 · 알림함 결과. 사다리 자신의 결과는 `EvaluationSnapshotLadderProjection.kt` 가 든다.
 */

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
        UncertainReason.RequirementDataAbsent -> {
            SnapshotUncertainReason.REQUIREMENT_DATA_ABSENT
        }

        UncertainReason.RequirementUnparsable -> {
            SnapshotUncertainReason.REQUIREMENT_UNPARSABLE
        }

        UncertainReason.OperatorLicensesNotDeclared -> {
            SnapshotUncertainReason.OPERATOR_LICENSES_NOT_DECLARED
        }

        UncertainReason.CollectionFailed -> {
            SnapshotUncertainReason.COLLECTION_FAILED
        }

        UncertainReason.PermittedIndustryCombinationRuleUndecided -> {
            SnapshotUncertainReason.PERMITTED_INDUSTRY_COMBINATION_RULE_UNDECIDED
        }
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
