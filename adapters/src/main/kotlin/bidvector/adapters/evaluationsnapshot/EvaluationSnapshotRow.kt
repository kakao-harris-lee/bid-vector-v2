package bidvector.adapters.evaluationsnapshot

import bidvector.adapters.persistence.FloorRateOriginCodec
import bidvector.adapters.persistence.ProvenanceCodec
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.NoticeStatus
import bidvector.qualification.RequirementSourceField
import bidvector.sharedkernel.BaseAmount
import bidvector.sharedkernel.Currency
import bidvector.sharedkernel.EffectiveFrom
import bidvector.sharedkernel.FloorRate
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.PolicyVersion
import bidvector.sharedkernel.Rate
import bidvector.sharedkernel.VatTreatment
import bidvector.workflow.evaluation.EvaluationSnapshot
import bidvector.workflow.evaluation.SnapshotBaseAmountAxes
import bidvector.workflow.evaluation.SnapshotBaseAmountResolution
import bidvector.workflow.evaluation.SnapshotDropReason
import bidvector.workflow.evaluation.SnapshotDropStage
import bidvector.workflow.evaluation.SnapshotEvaluationAxes
import bidvector.workflow.evaluation.SnapshotFloorGrounds
import bidvector.workflow.evaluation.SnapshotFloorRateAxes
import bidvector.workflow.evaluation.SnapshotLicenseAxes
import bidvector.workflow.evaluation.SnapshotLicenseVerdict
import bidvector.workflow.evaluation.SnapshotMlAxes
import bidvector.workflow.evaluation.SnapshotMlState
import bidvector.workflow.evaluation.SnapshotMlUnavailableReason
import bidvector.workflow.evaluation.SnapshotOutcome
import bidvector.workflow.evaluation.SnapshotUncertainReason
import bidvector.workflow.evaluation.SnapshotVerdict
import bidvector.workflow.evaluation.SnapshotVerdictReason
import bidvector.workflow.evaluation.SnapshotWatchRule
import bidvector.workflow.evaluation.SnapshotWatchUndeterminable
import bidvector.workflow.event.CorrelationId
import java.sql.ResultSet

/**
 * V32 의 한 행을 [EvaluationSnapshot] 으로 되읽는다 — [EvaluationSnapshotBinder] 의 역함수다.
 *
 * **열거는 `valueOf` 로 되읽는다.** 그 호출이 어휘 밖 값에 예외를 내는 것이 의도다: 그런 행은
 * 이 저장소가 쓴 것이 아니므로(V32 의 CHECK 가 막는다) 업무 흐름의 분기가 아니라 손상이다.
 * 「사유를 값으로」 규율은 **쓰기 실패**에 걸리고 읽기의 데이터 손상에는 걸리지 않는다.
 *
 * 왜 [EvaluationSnapshotBinder] 와 같은 파일이 아닌가: 두 방향을 합치면 한 파일이 500 줄을 넘고,
 * 그 상한을 피하려 칸을 묶는 중간 타입을 만들면 그 타입의 이름이 하는 일을 말하지 못한다.
 */
internal fun readEvaluationSnapshot(rs: ResultSet): EvaluationSnapshot =
    EvaluationSnapshot(
        notice =
            NoticeId(
                number = NoticeNumber(rs.getString("notice_number")),
                round = NoticeRound(rs.getString("notice_round")),
            ),
        correlationId = CorrelationId(rs.getString("correlation_id")),
        evaluatedAt = rs.getTimestamp("evaluated_at").toInstant(),
        noticeStatus = NoticeStatus.valueOf(rs.getString("notice_status")),
        noticeRevisionNumber = rs.getLong("notice_revision_number"),
        strategyRevision = rs.getInt("strategy_revision"),
        ladderPolicyVersion = rs.policyVersion("ladder_policy_source", "ladder_policy_effective_from"),
        currentActiveBids = rs.getInt("current_active_bids"),
        maxActiveBids = rs.getInt("max_active_bids"),
        wouldNotify = rs.getBoolean("would_notify"),
        inboxOutcome = rs.getString("inbox_outcome")?.let(InboxOutcomeCodec::decode),
        evaluation = rs.readEvaluationAxes(),
        license = rs.readLicenseAxes(),
        baseAmount = rs.readBaseAmountAxes(),
        floorRate = rs.readFloorRateAxes(),
        ml = rs.readMlAxes(),
    )

private fun ResultSet.readEvaluationAxes(): SnapshotEvaluationAxes =
    SnapshotEvaluationAxes(
        outcome = SnapshotOutcome.valueOf(getString("outcome")),
        verdict = getString("verdict")?.let(SnapshotVerdict::valueOf),
        verdictReasons = textArray("verdict_reasons").orEmpty().map(SnapshotVerdictReason::valueOf),
        dropStage = getString("drop_stage")?.let(SnapshotDropStage::valueOf),
        dropReason = getString("drop_reason")?.let(SnapshotDropReason::valueOf),
        failedWatchRules = textArray("failed_watch_rules").orEmpty().map(SnapshotWatchRule::valueOf),
        watchUndeterminable = getString("watch_undeterminable")?.let(SnapshotWatchUndeterminable::valueOf),
        scoreThreshold = getBigDecimal("score_threshold"),
        scoreActual = getBigDecimal("score_actual"),
    )

private fun ResultSet.readLicenseAxes(): SnapshotLicenseAxes =
    SnapshotLicenseAxes(
        verdict = SnapshotLicenseVerdict.valueOf(getString("license_verdict")),
        uncertainReason = getString("license_uncertain_reason")?.let(SnapshotUncertainReason::valueOf),
        // NULL 을 빈 목록으로 접지 않는다 — 요건 표 부재와 요건 0 개가 다른 사실이다.
        requiredLicenses = textArray("license_required_licenses"),
        requirementSourceFields =
            textArray("license_requirement_source_fields")
                .orEmpty()
                .map(RequirementSourceField::valueOf),
        groupsSatisfied = textArray("license_groups_satisfied").orEmpty().map(RequirementGroupCodec::decode),
        groupsMissing = textArray("license_groups_missing").orEmpty().map(RequirementGroupCodec::decode),
        missingLicenses = textArray("license_missing_licenses").orEmpty(),
        unparsableRowCount = getInt("license_unparsable_row_count"),
        validity = LicenseValidityCodec.decode(getString("license_validity")),
        policyVersion = policyVersion("license_policy_source", "license_policy_effective_from"),
    )

/**
 * 정책 version 한 짝을 되읽는다 — 시행일 NULL 이 `EffectiveFrom.Initial` 이다(시행일이라는 값
 * 자체가 없는 최초 판). 열 이름을 **인자로 받는다**: 자리가 셋이고(면허·하한 밴드·판정 사다리,
 * codex r1 H4) 같은 되읽기를 세 번 적으면 한 곳만 고쳐질 수 있다. 이름을 조립하지 않고 그대로
 * 받는 이유는 열 이름이 저장소 전체에서 **grep 되어야** 하기 때문이다.
 */
private fun ResultSet.policyVersion(
    sourceColumn: String,
    effectiveFromColumn: String,
): PolicyVersion =
    PolicyVersion(
        effectiveFrom =
            getDate(effectiveFromColumn)
                ?.let { EffectiveFrom.On(it.toLocalDate()) }
                ?: EffectiveFrom.Initial,
        source = getString(sourceColumn),
    )

/** 금액은 **네 성분이 모두** 있을 때만 값을 낸다(V32 의 짝 CHECK 가 그것을 보장한다). */
private fun ResultSet.readBaseAmountAxes(): SnapshotBaseAmountAxes? {
    val won = getBigDecimal("base_amount_won") ?: return null
    return SnapshotBaseAmountAxes(
        amount =
            BaseAmount(
                won = won.longValueExact(),
                currency = Currency.valueOf(getString("base_amount_currency")),
                vatTreatment = VatTreatment.valueOf(getString("base_amount_vat")),
                provenance =
                    ProvenanceCodec.decode(
                        getString("base_amount_provenance"),
                        getString("base_amount_provenance_detail"),
                    ),
            ),
        resolution = SnapshotBaseAmountResolution.valueOf(getString("base_amount_resolution")),
    )
}

/** 하한율은 값과 출처가 **짝**이다(V32 의 짝 CHECK). 판정은 값이 없어도 늘 있다. */
private fun ResultSet.readFloorRateAxes(): SnapshotFloorRateAxes {
    val fraction = getBigDecimal("floor_rate_fraction")
    val kind = getString("floor_rate_origin_kind")
    val detail = getString("floor_rate_origin_detail")
    return SnapshotFloorRateAxes(
        floorRate =
            if (fraction == null || kind == null || detail == null) {
                null
            } else {
                FloorRate(Rate.ofFraction(fraction), FloorRateOriginCodec.decode(kind, detail))
            },
        grounds = SnapshotFloorGrounds.valueOf(getString("floor_rate_grounds")),
        policyVersion = policyVersion("floor_policy_source", "floor_policy_effective_from"),
    )
}

private fun ResultSet.readMlAxes(): SnapshotMlAxes =
    SnapshotMlAxes(
        state = SnapshotMlState.valueOf(getString("ml_state")),
        unavailableReason = getString("ml_unavailable_reason")?.let(SnapshotMlUnavailableReason::valueOf),
    )

/**
 * `TEXT[]` 를 읽는다 — **NULL 과 빈 배열을 가른다**(`null` 이면 `null`). 접으면 「요건 표가 없었다」가
 * 「요건이 0 개였다」로 읽힌다.
 */
private fun ResultSet.textArray(column: String): List<String>? {
    val array = getArray(column) ?: return null
    @Suppress("UNCHECKED_CAST")
    return (array.array as Array<String?>).map {
        requireNotNull(it) { "evaluation_snapshot.$column 의 원소가 NULL 이다" }
    }
}
