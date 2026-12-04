package bidvector.app.http

import bidvector.sharedkernel.export
import bidvector.workflow.evaluation.EvaluationSnapshot
import bidvector.workflow.evaluation.SnapshotEvaluationAxes
import bidvector.workflow.evaluation.SnapshotFloorGrounds
import bidvector.workflow.evaluation.SnapshotLicenseAxes
import bidvector.workflow.evaluation.SnapshotMlAxes
import bidvector.workflow.evaluation.SnapshotMlState
import bidvector.workflow.evaluation.UnjudgedQualificationAxis

/**
 * 얼린 평가에서 **그때의 응답을 다시 짓는다**(M17/17D ①, 리뷰 §8.3 과제 4).
 *
 * **보장은 하나다**: 같은 평가에서 나온 두 응답이 같다 —
 * `bidPriceRequestResponseOf(…) == bidPriceResponseFromSnapshot(evaluationSnapshotOfRun(…))`
 * (적재 처분 묶음만 다르다 — 그것은 평가의 사실이 아니라 **이 요청**의 사실이다).
 * `SnapshotRendersLikeLiveResponseTest` 가 응답 object **전체 비교**로 그 등식을 잰다 — 입력을
 * 나르는 칸이 응답에 새로 생기면 그 칸을 얼리지 않고는 등식이 서지 않는다.
 *
 * **열거 이름을 그대로 싣는다.** 얼린 축의 열거는 wire 토큰과 같은 이름으로 선언돼 있고
 * (`EvaluationSnapshotAxes.kt`), 그 등식은 위 비교가 잰다 — 그래서 이 파일이 사유 코드를 다시
 * 적지 않는다. 이름이 어긋나면 비교가 붉어진다.
 *
 * **입력이 없는 여덟 칸은 얼리지 않고 여기서 짓는다**(계약 D-17D-1 개정): 상수 넷
 * (`floorShortfall*`·`bidPriceMenu*`), 파생 둘(`confidence*`), 열거 전수 둘
 * (`disclosures`·`unjudgedAxes`). 적어 두면 「그때는 달랐다」를 말하지 못하면서 칸만 늘고,
 * 오늘 코드가 내는 값과 저장값이 어긋나는 자리가 생긴다.
 */
fun bidPriceResponseFromSnapshot(snapshot: EvaluationSnapshot): BidPriceRequestResponse =
    BidPriceRequestResponse(
        noticeNumber = snapshot.notice.number.value,
        noticeRound = snapshot.notice.round.value,
        correlationId = snapshot.correlationId.value,
        strategyRevision = snapshot.strategyRevision,
        currentActiveBids = snapshot.currentActiveBids,
        maxActiveBids = snapshot.maxActiveBids,
        evaluation = restoredEvaluationDetailFieldsOf(snapshot),
        notification =
            NotificationFields(
                wouldNotify = snapshot.wouldNotify,
                inboxRecordState = inboxRecordStateOf(snapshot.inboxOutcome).name,
                inboxRecordNotRecordedReason = inboxNotRecordedReasonOf(snapshot.inboxOutcome)?.name,
            ),
        qualification = restoredQualificationFieldsOf(snapshot.license),
        baseAmount = restoredBaseAmountFieldsOf(snapshot),
        floorRate = restoredFloorRateFieldsOf(snapshot),
        priceAxes = restoredPriceAxesFieldsOf(snapshot.ml),
        // 복원 응답은 그 행을 읽어 지었으므로 저장돼 있다.
        snapshot =
            SnapshotFields(
                snapshotRecordState = SnapshotRecordState.RECORDED.name,
                snapshotNotRecordedReason = null,
            ),
        disclosures = BidPriceDisclosure.entries.map { it.name },
    )

private fun restoredEvaluationDetailFieldsOf(snapshot: EvaluationSnapshot): EvaluationDetailFields {
    val axes: SnapshotEvaluationAxes = snapshot.evaluation
    return EvaluationDetailFields(
        outcome = axes.outcome.name,
        verdict = axes.verdict?.name,
        verdictReasonCodes = axes.verdictReasons.map { it.name },
        // 표시 어휘로 옮기는 자리는 **살아 있는 경로와 같은 함수**다(저장은 도메인 이름을 얼린다).
        dropStage = axes.dropStage?.let(::stageCode),
        dropReasonCode = axes.dropReason?.name,
        noticeStatus = snapshot.noticeStatus.name,
        failedWatchRuleIds = axes.failedWatchRules.map { it.name },
        watchUndeterminableReason = axes.watchUndeterminable?.name,
        // 자리수를 보존한 10진 문자열 — 부동소수로 내면 `0.1` 같은 값이 다른 수가 된다.
        scoreThreshold = axes.scoreThreshold?.toPlainString(),
        scoreActual = axes.scoreActual?.toPlainString(),
    )
}

private fun restoredQualificationFieldsOf(axes: SnapshotLicenseAxes): QualificationFields =
    QualificationFields(
        licenseVerdict = axes.verdict.name,
        licenseUncertainReason = axes.uncertainReason?.name,
        licenseRequiredLicenses = axes.requiredLicenses,
        licenseRequirementSourceFields = axes.requirementSourceFields.map { it.name }.sorted(),
        licenseGroupsSatisfied = axes.groupsSatisfied.map(::requirementGroupLabel).sorted(),
        licenseGroupsMissing = axes.groupsMissing.map(::requirementGroupLabel).sorted(),
        licenseMissingLicenses = axes.missingLicenses,
        licenseMissingDetailState = missingDetailStateOf(axes.groupsMissing.size).name,
        licenseUnparsableRowCount = axes.unparsableRowCount,
        licenseValidity = licenseValidityLabelOf(axes.validity),
        licensePolicySource = axes.policyVersion.source,
        licensePolicyEffectiveFrom = effectiveFromLabelOf(axes.policyVersion),
        unjudgedAxes = UnjudgedQualificationAxis.entries.map { it.name },
    )

private fun restoredBaseAmountFieldsOf(snapshot: EvaluationSnapshot): BaseAmountFields {
    val exported = snapshot.baseAmount?.amount?.export()
    return BaseAmountFields(
        baseAmountWon = exported?.won,
        baseAmountCurrency = exported?.currency?.name,
        baseAmountBasis = exported?.basis?.name,
        baseAmountVatTreatment = exported?.vatTreatment?.name,
        baseAmountProvenance = exported?.provenance?.let(::provenanceLabel),
        baseAmountResolution = snapshot.baseAmount?.resolution?.name,
    )
}

/**
 * 근거 칸 — **판정은 얼려 있고 값은 그 판정이 허락할 때만 싣는다**(D-7C2B-2 의 관례 그대로).
 * 개연 불가·출처 미판정 게시값은 원값이 남아 있어도 이 칸을 비운다: 근거로 설 수 없는 값을 근거
 * 칸에 실으면 화면이 그것을 근거로 읽는다.
 */
private fun restoredFloorRateFieldsOf(snapshot: EvaluationSnapshot): FloorRateFields {
    val floor = snapshot.floorRate.floorRate
    val grounds = snapshot.floorRate.grounds
    return FloorRateFields(
        publishedFloorRateFraction =
            floor
                ?.rate
                ?.fraction
                ?.toPlainString()
                ?.takeIf { grounds == SnapshotFloorGrounds.USABLE },
        publishedFloorRateOrigin = floor?.let(::floorRateOriginLabel),
        publishedFloorRateNoticeRound = publishedOriginRoundOf(floor),
        floorRateGroundsState = grounds.name,
    )
}

private fun restoredPriceAxesFieldsOf(axes: SnapshotMlAxes): PriceAxesFields {
    val state = mlAnalysisStateLabelOf(axes.state)
    return PriceAxesFields(
        floorShortfallState = NotComputedState.NOT_COMPUTED.name,
        floorShortfallNotComputedReason = FloorShortfallNotComputedReason.SHORTFALL_POLICY_NOT_PUBLISHED.name,
        mlAnalysisState = state.name,
        mlUnavailableReason = axes.unavailableReason?.let(::mlUnavailableReasonCode),
        confidenceState = ConfidenceState.NOT_AVAILABLE.name,
        confidenceNotAvailableReason = confidenceNotAvailableReasonOf(state).name,
        bidPriceMenuState = NotComputedState.NOT_COMPUTED.name,
        bidPriceMenuNotComputedReason = BidPriceMenuNotComputedReason.MENU_PATH_NOT_WIRED.name,
    )
}

/**
 * 얼린 ML 상태 → 표시 열거. **소진 `when`** 이다 — 이름으로 맞추지 않는다(`valueOf(name)` 은 한쪽만
 * 늘어나도 런타임에야 깨진다).
 */
private fun mlAnalysisStateLabelOf(state: SnapshotMlState): MlAnalysisStateLabel =
    when (state) {
        SnapshotMlState.ANALYZED -> MlAnalysisStateLabel.ANALYZED
        SnapshotMlState.UNAVAILABLE -> MlAnalysisStateLabel.UNAVAILABLE
        SnapshotMlState.SIMILARITY_PROJECTION_NOT_READY -> MlAnalysisStateLabel.SIMILARITY_PROJECTION_NOT_READY
        SnapshotMlState.NOT_REACHED -> MlAnalysisStateLabel.NOT_REACHED
    }
