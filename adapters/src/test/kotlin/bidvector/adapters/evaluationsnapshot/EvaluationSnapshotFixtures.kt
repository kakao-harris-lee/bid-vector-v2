package bidvector.adapters.evaluationsnapshot

import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.NoticeStatus
import bidvector.qualification.LicenseValidity
import bidvector.qualification.LmtGrpNo
import bidvector.qualification.RequirementGroupId
import bidvector.qualification.RequirementSourceField
import bidvector.sharedkernel.BaseAmount
import bidvector.sharedkernel.Currency
import bidvector.sharedkernel.EffectiveFrom
import bidvector.sharedkernel.FloorRate
import bidvector.sharedkernel.FloorRateOrigin
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.PolicyVersion
import bidvector.sharedkernel.Provenance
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
import bidvector.workflow.event.CorrelationId
import bidvector.workflow.notificationinbox.NotificationInboxOutcome
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

/**
 * 얼린 평가의 test 입력(M17/17D) — **두 극**을 든다.
 *
 * ① [reachedSnapshot] 은 **nullable 칸을 전부 채운다**. 왕복이 그 칸들을 실제로 지나는지는 빈 행으로는
 *    재지 못한다 — 바인더가 한 칸을 빼먹어도 양쪽이 `null` 이면 등식이 초록이다.
 * ② [notReachedSnapshot] 은 **사다리에 이르지 못한 행**이다. V32 의 짝 CHECK 가 그 갈래에서 요구하는
 *    것(판정 없음 · 사유 배열 빈 것 · 점수 쌍 없음)을 어댑터가 실제로 그렇게 쓰는지 잰다.
 *
 * 값은 전부 **test 상수**다(정책 값이 아니다) — 「그때 이랬다」를 재현하는 데 쓰이고, 어느 칸도
 * 운영 정책을 대신하지 않는다.
 */
internal fun reachedSnapshot(
    notice: NoticeId = fixtureNotice(),
    correlationId: String = "corr-reached-1",
    evaluatedAt: Instant = Instant.parse("2026-12-01T03:04:05Z"),
): EvaluationSnapshot =
    EvaluationSnapshot(
        notice = notice,
        correlationId = CorrelationId(correlationId),
        evaluatedAt = evaluatedAt,
        noticeStatus = NoticeStatus.Open,
        // 판 번호는 **극마다 다른 수**다 — 두 극이 같은 수면 바인드·읽기가 그 칸을 서로 바꿔도 초록이다.
        noticeRevisionNumber = 12L,
        strategyRevision = 7,
        ladderPolicyVersion =
            PolicyVersion(
                effectiveFrom = EffectiveFrom.On(LocalDate.of(2026, 11, 2)),
                source = "fixture-ladder-policy",
            ),
        currentActiveBids = 2,
        maxActiveBids = 5,
        wouldNotify = true,
        inboxOutcome = null,
        evaluation = reachedEvaluationAxes(),
        license = reachedLicenseAxes(),
        baseAmount = reachedBaseAmountAxes(),
        floorRate = reachedFloorRateAxes(),
        // 짝 CHECK — `UNAVAILABLE` 이면 사유가 **있어야** 한다(V32). 이 행은 nullable 칸을 전부 채운다.
        ml =
            SnapshotMlAxes(
                state = SnapshotMlState.UNAVAILABLE,
                unavailableReason = SnapshotMlUnavailableReason.SCORE_NOT_PROVIDED,
            ),
    )

private fun reachedEvaluationAxes(): SnapshotEvaluationAxes =
    SnapshotEvaluationAxes(
        outcome = SnapshotOutcome.REACHED,
        verdict = SnapshotVerdict.REVIEW,
        verdictReasons = listOf(SnapshotVerdictReason.ML_UNAVAILABLE),
        dropStage = null,
        dropReason = null,
        failedWatchRules = emptyList(),
        watchUndeterminable = null,
        // **이르른 평가에는 점수 칸이 없다.** 투영이 점수를 내는 자리는 탈락 사유 둘뿐이고
        // (`snapshotScorePairOf`), 표의 짝 둘이 그것을 강제한다 — 여기에 값을 적으면 투영이
        // 만들 수 없는 행이 된다(첫 DB 왕복이 잡았다. 메모리 이중체는 조용히 받는다).
        // 점수 칸의 왕복은 [scoreDropSnapshot] 이 잰다.
        scoreThreshold = null,
        scoreActual = null,
    )

private fun reachedLicenseAxes(): SnapshotLicenseAxes =
    SnapshotLicenseAxes(
        verdict = SnapshotLicenseVerdict.ELIGIBLE,
        uncertainReason = null,
        requiredLicenses = listOf("토목공사업", "건축공사업"),
        requirementSourceFields = listOf(RequirementSourceField.LcnsLmtNm),
        groupsSatisfied = listOf(RequirementGroupId.Numbered(LmtGrpNo("1"))),
        groupsMissing = emptyList(),
        missingLicenses = emptyList(),
        unparsableRowCount = 1,
        validity = LicenseValidity.NotVerified,
        policyVersion =
            PolicyVersion(
                effectiveFrom = EffectiveFrom.On(LocalDate.of(2026, 10, 15)),
                source = "fixture-license-policy",
            ),
    )

private fun reachedBaseAmountAxes(): SnapshotBaseAmountAxes =
    SnapshotBaseAmountAxes(
        amount =
            BaseAmount(
                won = 1_234_000_000L,
                currency = Currency.KRW,
                vatTreatment = VatTreatment.INCLUSIVE,
                provenance = Provenance.Published(noticeRevision = NoticeRound.of("000")),
            ),
        resolution = SnapshotBaseAmountResolution.DIRECT,
    )

private fun reachedFloorRateAxes(): SnapshotFloorRateAxes =
    SnapshotFloorRateAxes(
        floorRate =
            FloorRate(
                rate = Rate.ofFraction(BigDecimal("0.8795")),
                origin = FloorRateOrigin.NoticeValue(NoticeRound.of("000")),
            ),
        grounds = SnapshotFloorGrounds.USABLE,
        policyVersion =
            PolicyVersion(
                effectiveFrom = EffectiveFrom.On(LocalDate.of(2026, 10, 20)),
                source = "fixture-floor-policy",
            ),
    )

internal fun notReachedSnapshot(
    notice: NoticeId = fixtureNotice(),
    correlationId: String = "corr-not-reached-1",
    evaluatedAt: Instant = Instant.parse("2026-12-01T01:02:03Z"),
): EvaluationSnapshot =
    EvaluationSnapshot(
        notice = notice,
        correlationId = CorrelationId(correlationId),
        evaluatedAt = evaluatedAt,
        noticeStatus = NoticeStatus.Closed,
        noticeRevisionNumber = 1L,
        strategyRevision = 0,
        ladderPolicyVersion = PolicyVersion(effectiveFrom = EffectiveFrom.Initial, source = "fixture-initial-ladder"),
        currentActiveBids = 0,
        maxActiveBids = 0,
        wouldNotify = false,
        inboxOutcome = NotificationInboxOutcome.Created,
        evaluation = watchRejectedEvaluationAxes(),
        license = uncertainLicenseAxes(),
        baseAmount = null,
        floorRate =
            SnapshotFloorRateAxes(
                floorRate = null,
                grounds = SnapshotFloorGrounds.ABSENT,
                policyVersion = PolicyVersion(effectiveFrom = EffectiveFrom.Initial, source = "fixture-initial-floor"),
            ),
        ml = SnapshotMlAxes(state = SnapshotMlState.NOT_REACHED, unavailableReason = null),
    )

/** 감시 게이트에서 거절된 축 — 걸린 규칙이 **둘**이라 집합→목록 정렬 축이 비공허하다. */
private fun watchRejectedEvaluationAxes(): SnapshotEvaluationAxes =
    SnapshotEvaluationAxes(
        outcome = SnapshotOutcome.NOT_REACHED,
        verdict = null,
        verdictReasons = emptyList(),
        dropStage = SnapshotDropStage.WATCH_GATE,
        dropReason = SnapshotDropReason.WATCH_GATE_REJECTED,
        failedWatchRules = listOf(SnapshotWatchRule.FOCUS_REGION, SnapshotWatchRule.MIN_BUDGET),
        watchUndeterminable = null,
        scoreThreshold = null,
        scoreActual = null,
    )

/** 요건 원문이 없어 **판정하지 못한** 자격 축 — 요건 목록이 `null` 이고 그것이 짝 CHECK 의 참 쪽이다. */
private fun uncertainLicenseAxes(): SnapshotLicenseAxes =
    SnapshotLicenseAxes(
        verdict = SnapshotLicenseVerdict.UNCERTAIN,
        uncertainReason = SnapshotUncertainReason.REQUIREMENT_DATA_ABSENT,
        requiredLicenses = null,
        requirementSourceFields = emptyList(),
        groupsSatisfied = emptyList(),
        groupsMissing = emptyList(),
        missingLicenses = emptyList(),
        unparsableRowCount = 0,
        validity = LicenseValidity.NotVerified,
        policyVersion = PolicyVersion(effectiveFrom = EffectiveFrom.Initial, source = "fixture-initial"),
    )

/**
 * 점수 문턱에서 멈춘 평가 — **점수 칸을 든 유일한 모양**이다.
 *
 * 이 행이 없으면 `score_threshold`·`score_actual` 의 왕복과 두 짝 CHECK 의 참 쪽
 * (`evaluation_snapshot_score_pair` · `evaluation_snapshot_score_reason_pair`)이 아무 행도 지나지
 * 않는다 — 거짓 쪽만 재는 게이트는 그 제약을 지우는 편집을 초록으로 보낸다.
 */
internal fun scoreDropSnapshot(
    notice: NoticeId = fixtureNotice(),
    correlationId: String = "corr-score-drop-1",
    evaluatedAt: Instant = Instant.parse("2026-12-01T05:06:07Z"),
): EvaluationSnapshot =
    notReachedSnapshot(notice = notice, correlationId = correlationId, evaluatedAt = evaluatedAt).let {
        it.copy(
            evaluation =
                it.evaluation.copy(
                    dropStage = SnapshotDropStage.SCORE_THRESHOLD,
                    dropReason = SnapshotDropReason.BELOW_MINIMUM_MATCH_SCORE,
                    // 짝 ④ — 걸린 규칙은 감시 거부에만 실린다.
                    failedWatchRules = emptyList(),
                    scoreThreshold = BigDecimal("0.40"),
                    scoreActual = BigDecimal("0.55"),
                ),
        )
    }

internal fun fixtureNotice(
    number: String = "20261201001",
    round: String = "000",
): NoticeId = NoticeId(NoticeNumber.of(number), NoticeRound.of(round))

/** 격리 축이 쓰는 둘째 계정의 로그인 — 기반 하네스의 기본 계정과 다른 이름이어야 한다. */
internal const val OTHER_SNAPSHOT_LOGIN = "snapshot-other-owner"
