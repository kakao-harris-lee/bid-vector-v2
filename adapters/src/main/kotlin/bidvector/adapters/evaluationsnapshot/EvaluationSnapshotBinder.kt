package bidvector.adapters.evaluationsnapshot

import bidvector.adapters.persistence.FloorRateOriginCodec
import bidvector.adapters.persistence.ProvenanceCodec
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.EffectiveFrom
import bidvector.sharedkernel.export
import bidvector.workflow.evaluation.EvaluationSnapshot
import bidvector.workflow.evaluation.SnapshotBaseAmountAxes
import bidvector.workflow.evaluation.SnapshotEvaluationAxes
import bidvector.workflow.evaluation.SnapshotFloorRateAxes
import bidvector.workflow.evaluation.SnapshotLicenseAxes
import bidvector.workflow.evaluation.SnapshotMlAxes
import java.math.BigDecimal
import java.sql.Connection
import java.sql.Date
import java.sql.PreparedStatement
import java.sql.Timestamp
import java.sql.Types

/**
 * 스냅샷 하나를 V32 의 열로 옮긴다 — **순서는 [EvaluationSnapshotSql.COLUMNS] 하나에서 온다**
 * (열 상수와 바인딩이 어긋나면 값이 옆 칸에 들어가므로, 번호를 손으로 적지 않고 흐르는 색인을 쓴다).
 *
 * 열거는 `name` 을 그대로 적는다(V32 의 어휘 표기 규칙) — 표시 어휘로 옮기는 것은 `app` 의 일이다.
 * 예외 둘은 코덱이 든다: 면허 유효기간(sealed)과 ML 미가용 사유(V31 과 같은 표기).
 */
internal class EvaluationSnapshotBinder(
    private val statement: PreparedStatement,
    private val connection: Connection,
) {
    private var index = 1

    fun bind(
        account: AccountId,
        snapshot: EvaluationSnapshot,
    ) {
        bindIdentity(account, snapshot)
        bindEvaluation(snapshot.evaluation)
        bindLicense(snapshot.license)
        bindBaseAmount(snapshot.baseAmount)
        bindFloorRate(snapshot.floorRate)
        bindMl(snapshot.ml)
        check(index == EvaluationSnapshotSql.COLUMNS.size + 1) {
            "바인딩한 칸 수가 열 수와 다르다: ${index - 1} vs ${EvaluationSnapshotSql.COLUMNS.size}"
        }
    }

    private fun bindIdentity(
        account: AccountId,
        snapshot: EvaluationSnapshot,
    ) {
        long(account.value)
        text(snapshot.notice.number.value)
        text(snapshot.notice.round.value)
        text(snapshot.correlationId.value)
        statement.setTimestamp(index++, Timestamp.from(snapshot.evaluatedAt))
        text(snapshot.noticeStatus.name)
        int(snapshot.strategyRevision)
        int(snapshot.currentActiveBids)
        int(snapshot.maxActiveBids)
        statement.setBoolean(index++, snapshot.wouldNotify)
        nullableText(snapshot.inboxOutcome?.let(InboxOutcomeCodec::encode))
    }

    private fun bindEvaluation(axes: SnapshotEvaluationAxes) {
        text(axes.outcome.name)
        nullableText(axes.verdict?.name)
        textArray(axes.verdictReasons.map { it.name })
        nullableText(axes.dropStage?.let(EvaluationStageCodec::encode))
        nullableText(axes.dropReason?.name)
        textArray(axes.failedWatchRules.map { it.name })
        nullableText(axes.watchUndeterminable?.name)
        nullableNumeric(axes.scoreThreshold)
        nullableNumeric(axes.scoreActual)
    }

    private fun bindLicense(axes: SnapshotLicenseAxes) {
        text(axes.verdict.name)
        nullableText(axes.uncertainReason?.name)
        // NULL 과 빈 배열이 다른 뜻이다 — 요건 표 부재 vs 요건 0 개.
        nullableTextArray(axes.requiredLicenses)
        textArray(axes.requirementSourceFields.map { it.name })
        textArray(axes.groupsSatisfied.map(RequirementGroupCodec::encode))
        textArray(axes.groupsMissing.map(RequirementGroupCodec::encode))
        textArray(axes.missingLicenses)
        int(axes.unparsableRowCount)
        text(LicenseValidityCodec.encode(axes.validity))
        text(axes.policyVersion.source)
        when (val effectiveFrom = axes.policyVersion.effectiveFrom) {
            EffectiveFrom.Initial -> statement.setNull(index++, Types.DATE)
            is EffectiveFrom.On -> statement.setDate(index++, Date.valueOf(effectiveFrom.date))
        }
    }

    /**
     * 금액 — `BaseAmount.won` 이 `shared-kernel` 의 `internal` 이라 [export] 를 지난다(응답 조립도
     * 같은 경로다). 네 성분이 함께 있거나 함께 없고, 그 짝은 V32 의 CHECK 가 진다.
     */
    private fun bindBaseAmount(axes: SnapshotBaseAmountAxes?) {
        val exported = axes?.amount?.export()
        nullableNumeric(exported?.won?.let(BigDecimal::valueOf))
        nullableText(exported?.currency?.name)
        nullableText(exported?.vatTreatment?.name)
        nullableText(exported?.provenance?.let(ProvenanceCodec::kindNameOf))
        nullableText(exported?.provenance?.let(ProvenanceCodec::detailOf))
        nullableText(axes?.resolution?.name)
    }

    private fun bindFloorRate(axes: SnapshotFloorRateAxes) {
        val origin = axes.floorRate?.origin
        nullableNumeric(axes.floorRate?.rate?.fraction)
        nullableText(origin?.let(FloorRateOriginCodec::kindOf))
        nullableText(origin?.let(FloorRateOriginCodec::detailOf))
        text(axes.grounds.name)
    }

    private fun bindMl(axes: SnapshotMlAxes) {
        text(axes.state.name)
        nullableText(axes.unavailableReason?.let(MlUnavailableReasonCodec::encode))
    }

    private fun text(value: String) = statement.setString(index++, value)

    private fun nullableText(value: String?) =
        if (value == null) statement.setNull(index++, Types.VARCHAR) else statement.setString(index++, value)

    private fun int(value: Int) = statement.setInt(index++, value)

    private fun long(value: Long) = statement.setLong(index++, value)

    private fun nullableNumeric(value: BigDecimal?) =
        if (value == null) statement.setNull(index++, Types.NUMERIC) else statement.setBigDecimal(index++, value)

    private fun textArray(values: List<String>) =
        statement.setArray(index++, connection.createArrayOf("text", values.toTypedArray()))

    private fun nullableTextArray(values: List<String>?) =
        if (values == null) statement.setNull(index++, Types.ARRAY) else textArray(values)
}
