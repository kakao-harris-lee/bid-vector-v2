package bidvector.app.http

import bidvector.app.wiring.BidPriceRequestRun
import bidvector.decision.trustPublishedFloorRate
import bidvector.workflow.evaluation.CandidateEvaluation
import bidvector.workflow.evaluation.EVALUATION_LADDER_POLICY_VERSION
import bidvector.workflow.evaluation.EvaluationSnapshot
import bidvector.workflow.evaluation.EvaluationSnapshotWrite
import bidvector.workflow.evaluation.evaluationSnapshotOf
import bidvector.workflow.notificationinbox.NotificationInboxOutcome
import java.time.Instant

/**
 * 얼린 평가의 **적재 처분**(M17/17D, 계약 R-3) — 알림함 기록 축과 **같은 규약**이다
 * (`inboxRecordState` · `inboxRecordNotRecordedReason`). 평가 결과는 그대로 유효하고, 잃은 것은
 * 「다음에 복원할 수 있다」뿐이다 — 그 사실을 조용히 삼키지 않고 응답이 든다.
 *
 * 복원 응답에서는 늘 [SnapshotRecordState.RECORDED] 다(그 행을 읽어 응답을 지었으니 저장돼 있다).
 */
data class SnapshotFields(
    val snapshotRecordState: String,
    val snapshotNotRecordedReason: String?,
)

/** 이 평가가 얼려졌는가 — [InboxRecordState] 와 같은 두 갈래다. */
enum class SnapshotRecordState {
    RECORDED,
    NOT_RECORDED,
}

/**
 * 얼리지 못한 사유 — 오늘 하나다.
 *
 * 형제 축(`InboxRecordNotRecordedReason`)은 `NO_ACCOUNT_SUBJECT` 를 함께 갖는데 이 축은 갖지
 * 않는다: 그 값은 계정이 **선택**이던 시절의 갈래이고(M15/15A 가 필수로 바꿨다) 오늘 이 표면에
 * 도달 경로가 없다. 새 축이 닿지 않는 갈래를 미리 만들면 그 갈래의 거동을 아무도 재지 못한다.
 */
enum class SnapshotNotRecordedReason {
    SNAPSHOT_WRITE_FAILED,
}

/**
 * 적재 결과 → 표시 상태. 소진 `when` 이라 결과 갈래가 늘면 답을 주지 않고는 컴파일되지 않는다.
 * [EvaluationSnapshotWrite.AlreadyStored] 는 **저장됐다** — 재시도이고 그 행은 이미 있다.
 */
internal fun snapshotFieldsOf(write: EvaluationSnapshotWrite): SnapshotFields =
    SnapshotFields(
        snapshotRecordState = snapshotRecordStateOf(write).name,
        snapshotNotRecordedReason = snapshotNotRecordedReasonOf(write)?.name,
    )

private fun snapshotRecordStateOf(write: EvaluationSnapshotWrite): SnapshotRecordState =
    when (write) {
        EvaluationSnapshotWrite.Stored, EvaluationSnapshotWrite.AlreadyStored -> SnapshotRecordState.RECORDED
        EvaluationSnapshotWrite.Failed -> SnapshotRecordState.NOT_RECORDED
    }

/** 사유는 얼리지 못한 갈래에만 있다 — 저장된 응답에 사유 칸이 서면 화면이 둘을 함께 읽는다. */
private fun snapshotNotRecordedReasonOf(write: EvaluationSnapshotWrite): SnapshotNotRecordedReason? =
    when (write) {
        EvaluationSnapshotWrite.Failed -> SnapshotNotRecordedReason.SNAPSHOT_WRITE_FAILED
        EvaluationSnapshotWrite.Stored, EvaluationSnapshotWrite.AlreadyStored -> null
    }

/**
 * 이 요청의 평가를 얼릴 값으로 옮긴다 — **응답 조립과 같은 입력**에서 나온다(판정을 다시 계산하지
 * 않는다). 하한율 게이트 판정도 요청 묶음이 나르는 **같은 정책**으로 해소한다: 표시와 저장이
 * 다른 밴드를 보면 복원이 그때의 화면과 달라진다.
 */
internal fun evaluationSnapshotOfRun(
    run: BidPriceRequestRun,
    evaluation: CandidateEvaluation,
    currentActiveBids: Int,
    inbox: NotificationInboxOutcome?,
    evaluatedAt: Instant,
): EvaluationSnapshot =
    evaluationSnapshotOf(
        evaluation = evaluation,
        noticeStatus = run.notice.status,
        // 포트가 공고와 **같은 읽기에서** 낸 판 번호다(vr r1 F-7) — 둘째 조회로 집으면 그 사이의
        // 개정이 평가가 본 판과 다른 수를 얼린다.
        noticeRevisionNumber = run.noticeRevisionNumber,
        baseAmount = run.notice.baseAmount,
        floorRate = run.notice.floorRate,
        floorTrust = trustPublishedFloorRate(run.notice.floorRate, run.floorTrustPolicy),
        // **판정에 쓰인 그 version 을 적는다** — 묶음이 나르는 해소 결과의 version 이고, 표시
        // 조립이 읽는 것과 같은 값이다(둘이 갈릴 자리가 없다).
        floorTrustPolicyVersion = run.floorTrustPolicy.version,
        // 커널이 쓰는 **같은 `val`** 을 참조한다(`EvaluateCandidatesUseCase` 기본값 · 알림 payload
        // 와 같은 인스턴스) — 값을 두 자리에 적으면 「판정에 쓰인 버전」과 「행에 적힌 버전」이
        // 갈린다(`LadderPolicySlot` KDoc 의 같은 사유).
        ladderPolicyVersion = EVALUATION_LADDER_POLICY_VERSION,
        licenseJudgement = run.licenseJudgement,
        mlOutcome = run.mlOutcome(),
        wouldNotify = run.wouldNotify(),
        inboxOutcome = inbox,
        strategyRevision = run.strategy.revision.value,
        currentActiveBids = currentActiveBids,
        maxActiveBids =
            requireNotNull(run.strategy.maxActiveBids) {
                "factory 가 이미 상한 존재를 보장한다(MaxActiveBidsNotConfiguredException)"
            }.value,
        evaluatedAt = evaluatedAt,
    )
