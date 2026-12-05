package bidvector.adapters.evaluationsnapshot

import bidvector.adapters.persistence.FloorRateOriginCodec
import bidvector.adapters.persistence.ProvenanceCodec
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.EffectiveFrom
import bidvector.sharedkernel.PolicyVersion
import bidvector.sharedkernel.export
import bidvector.workflow.evaluation.EvaluationRequestKey
import bidvector.workflow.evaluation.EvaluationSnapshot
import bidvector.workflow.evaluation.SnapshotBaseAmountAxes
import bidvector.workflow.evaluation.SnapshotEvaluationAxes
import bidvector.workflow.evaluation.SnapshotFloorRateAxes
import bidvector.workflow.evaluation.SnapshotLicenseAxes
import bidvector.workflow.evaluation.SnapshotMlAxes
import java.math.BigDecimal
import java.sql.Connection
import java.sql.PreparedStatement

/**
 * 스냅샷 하나를 V32 의 열로 옮긴다 — **순서는 [EvaluationSnapshotSql.COLUMNS] 하나에서 온다**
 * (열 상수와 바인딩이 어긋나면 값이 옆 칸에 들어가므로, 번호를 손으로 적지 않고 흐르는 색인을 쓴다).
 *
 * 열거는 `name` 을 그대로 적는다(V32 의 어휘 표기 규칙) — 표시 어휘로 옮기는 것은 `app` 의 일이다.
 * **sealed 축만 코덱을 지난다**(면허 유효기간 · 사다리 단계 · 그룹 라벨 · provenance): 열거가 아닌
 * 타입은 `name` 이 없고, `simpleName` 을 쓰면 이름을 고치는 리팩터가 저장 형식을 바꾼다.
 *
 * 자리 번호는 [SequentialColumnWriter] 가 진다 — 이 class 는 **어느 값을 어느 어휘로 적는가**만 안다.
 */
internal class EvaluationSnapshotBinder(
    statement: PreparedStatement,
    connection: Connection,
) {
    private val columns = SequentialColumnWriter(statement, connection)

    fun bind(
        account: AccountId,
        requestKey: EvaluationRequestKey?,
        snapshot: EvaluationSnapshot,
    ) {
        bindIdentity(account, requestKey, snapshot)
        bindEvaluation(snapshot.evaluation)
        bindLicense(snapshot.license)
        bindBaseAmount(snapshot.baseAmount)
        bindFloorRate(snapshot.floorRate)
        bindPolicyVersion(snapshot.ladderPolicyVersion)
        bindMl(snapshot.ml)
        check(columns.boundCount == EvaluationSnapshotSql.COLUMNS.size) {
            "바인딩한 칸 수가 열 수와 다르다: ${columns.boundCount} vs ${EvaluationSnapshotSql.COLUMNS.size}"
        }
    }

    private fun bindIdentity(
        account: AccountId,
        requestKey: EvaluationRequestKey?,
        snapshot: EvaluationSnapshot,
    ) {
        columns.long(account.value)
        columns.text(snapshot.notice.number.value)
        columns.text(snapshot.notice.round.value)
        columns.text(snapshot.correlationId.value)
        // 키 **부재는 NULL 로 적는다**(H4) — 지어낸 값을 채우지 않는다.
        columns.nullableText(requestKey?.value)
        columns.instant(snapshot.evaluatedAt)
        columns.text(snapshot.noticeStatus.name)
        columns.long(snapshot.noticeRevisionNumber)
        columns.int(snapshot.strategyRevision)
        columns.int(snapshot.currentActiveBids)
        columns.int(snapshot.maxActiveBids)
        columns.boolean(snapshot.wouldNotify)
        columns.nullableText(snapshot.inboxOutcome?.let(InboxOutcomeCodec::encode))
    }

    private fun bindEvaluation(axes: SnapshotEvaluationAxes) {
        columns.text(axes.outcome.name)
        columns.nullableText(axes.verdict?.name)
        columns.textArray(axes.verdictReasons.map { it.name })
        columns.nullableText(axes.dropStage?.name)
        columns.nullableText(axes.dropReason?.name)
        columns.textArray(axes.failedWatchRules.map { it.name })
        columns.nullableText(axes.watchUndeterminable?.name)
        columns.nullableNumeric(axes.scoreThreshold)
        columns.nullableNumeric(axes.scoreActual)
    }

    private fun bindLicense(axes: SnapshotLicenseAxes) {
        columns.text(axes.verdict.name)
        columns.nullableText(axes.uncertainReason?.name)
        // NULL 과 빈 배열이 다른 뜻이다 — 요건 표 부재 vs 요건 0 개.
        columns.nullableTextArray(axes.requiredLicenses)
        columns.textArray(axes.requirementSourceFields.map { it.name })
        columns.textArray(axes.groupsSatisfied.map(RequirementGroupCodec::encode))
        columns.textArray(axes.groupsMissing.map(RequirementGroupCodec::encode))
        columns.textArray(axes.missingLicenses)
        columns.int(axes.unparsableRowCount)
        columns.text(LicenseValidityCodec.encode(axes.validity))
        bindPolicyVersion(axes.policyVersion)
    }

    /**
     * 정책 version 한 짝 — 출처 문면과 시행일. 시행일 NULL 이 `EffectiveFrom.Initial`(시행일이라는
     * 값 자체가 없다)이고, 그 둘을 한 문자열로 합치지 않는다. **자리가 셋이라 함수 하나다**
     * (codex r1 H4 로 둘이 늘었다 — 같은 `when` 을 세 번 적으면 한 곳만 고쳐질 수 있다).
     */
    private fun bindPolicyVersion(version: PolicyVersion) {
        columns.text(version.source)
        columns.nullableDate(
            when (val effectiveFrom = version.effectiveFrom) {
                EffectiveFrom.Initial -> null
                is EffectiveFrom.On -> effectiveFrom.date
            },
        )
    }

    /**
     * 금액 — `BaseAmount.won` 이 `shared-kernel` 의 `internal` 이라 [export] 를 지난다(응답 조립도
     * 같은 경로다). 네 성분이 함께 있거나 함께 없고, 그 짝은 V32 의 CHECK 가 진다.
     */
    private fun bindBaseAmount(axes: SnapshotBaseAmountAxes?) {
        val exported = axes?.amount?.export()
        columns.nullableNumeric(exported?.won?.let(BigDecimal::valueOf))
        columns.nullableText(exported?.currency?.name)
        columns.nullableText(exported?.vatTreatment?.name)
        columns.nullableText(exported?.provenance?.let(ProvenanceCodec::kindNameOf))
        columns.nullableText(exported?.provenance?.let(ProvenanceCodec::detailOf))
        columns.nullableText(axes?.resolution?.name)
    }

    private fun bindFloorRate(axes: SnapshotFloorRateAxes) {
        val origin = axes.floorRate?.origin
        columns.nullableNumeric(axes.floorRate?.rate?.fraction)
        columns.nullableText(origin?.let(FloorRateOriginCodec::kindOf))
        columns.nullableText(origin?.let(FloorRateOriginCodec::detailOf))
        columns.text(axes.grounds.name)
        bindPolicyVersion(axes.policyVersion)
    }

    private fun bindMl(axes: SnapshotMlAxes) {
        columns.text(axes.state.name)
        columns.nullableText(axes.unavailableReason?.name)
    }
}
