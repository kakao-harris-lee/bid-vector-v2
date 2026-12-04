package bidvector.workflow.evaluation

import bidvector.decision.MlUnavailableReason
import bidvector.decision.PublishedFloorTrust
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeStatus
import bidvector.procurement.ResolvedBaseAmount
import bidvector.qualification.LicenseJudgement
import bidvector.qualification.LicenseValidity
import bidvector.qualification.LicenseVerdict
import bidvector.qualification.RequirementGroupId
import bidvector.qualification.RequirementSourceField
import bidvector.sharedkernel.BaseAmount
import bidvector.sharedkernel.FloorRate
import bidvector.sharedkernel.PolicyVersion
import bidvector.workflow.event.CorrelationId
import bidvector.workflow.notificationinbox.NotificationInboxOutcome
import java.math.BigDecimal
import java.time.Instant

/**
 * **그때 그 평가**(M17/17D ①) — 한 번의 투찰가 평가가 본 공고·자격·금액·하한·정책 version 을 값으로
 * 얼린 것이다. 재접속 뒤 같은 화면을 세우는 입력이고, 그 뒤 공고가 정정돼도 이 값은 그대로다.
 *
 * **얼리는 것과 참조로 두는 것**(계약 D-17D-1): 공고 **키**(`notice`)는 참조이고 그 밖은 전부 값이다.
 * 공고 본문·기관명·사업자번호는 어느 칸도 아니다 — 응답에 그 자리가 없고(`BidPriceRequestResponse`
 * KDoc), 없는 칸을 스냅샷이 만들면 응답보다 넓은 개인·기관 정보를 평가마다 복사한다.
 *
 * **왜 응답 DTO 가 아니라 이 타입인가**: 응답 DTO 는 `app` 에 있고 저장소는 `adapters` 다(의존 방향).
 * 그리고 응답의 여덟 칸은 **입력이 없는 값**이다 — 상수 넷(`floorShortfall*`·`bidPriceMenu*`)과
 * 파생 둘(`confidence*`), 열거 전수 둘(`disclosures`·`unjudgedAxes`). 그 여덟을 적어 두면 「그때는
 * 달랐다」를 말하지 못하면서 칸만 늘고, 오늘 코드가 내는 값과 저장값이 어긋나는 자리가 생긴다.
 * 복원은 그 여덟을 **지금 조립 함수에서** 받는다.
 *
 * 그래서 이 타입의 유일한 보장은 **「복원 응답 == 그 평가의 응답」**이고, 그 등식을
 * `SnapshotRendersLikeLiveResponseTest` 가 응답 object 전체 비교로 잰다 — 입력을 나르는 칸이 응답에
 * 새로 생기면 그 칸을 얼리지 않고는 등식이 서지 않는다(계약 D-17D-3 의 coverage 게이트 — 제외 집합은 D-17D-1 개정이 다시 적었다).
 */
data class EvaluationSnapshot(
    val notice: NoticeId,
    val correlationId: CorrelationId,
    val evaluatedAt: Instant,
    val noticeStatus: NoticeStatus,
    /**
     * **그때 그 공고의 판 번호**(vr r1 F-7) — 계약 D-17D-1 이 「공고 **판 번호**와 **상태**는 값으로
     * 얼린다」를 적었고 상태만 칸이 있었다. 키의 차수(`notice.round`)와 **다른 축**이다: 차수는
     * 재공고의 번호이고 이 수는 **그 행이 몇 번 고쳐졌는가**다(V1 `notice.revision` ·
     * `bid_draft.snapshot_revision` 과 같은 축).
     *
     * 이 칸은 **wire 에 닿지 않는다** — 복원 응답은 라이브 응답과 같은 칸 집합이어야 하고(D-17D-3),
     * 「지금의 판 번호」를 내는 자리는 검색과 공유하는 `NoticeSummary` 다(D-17D-5 가 그 스키마를
     * 「그대로」로 고른 이유). 그래서 화면 비교 축은 상태·기초금액 둘로 두고, 이 칸은 원장에서
     * 「어느 판을 보고 판정했는가」를 특정한다.
     */
    val noticeRevisionNumber: Long,
    val strategyRevision: Int,
    /**
     * 판정 사다리 정책의 version(codex r1 H4) — 같은 사실을 알림 payload 는 이미 싣는다
     * (`NotificationRequestedPayload.ladderPolicyVersion`, D-6F10-19 재현 등식). 평가 이력의
     * 유일한 영속 흔적인 이 타입이 그것을 빼면 그 등식의 입력이 반쪽이 된다.
     */
    val ladderPolicyVersion: PolicyVersion,
    val currentActiveBids: Int,
    val maxActiveBids: Int,
    val wouldNotify: Boolean,
    /** `null` 은 **포트를 부르지 않았다** — 계정 주체가 없는 요청이다(「불렀는데 실패」와 구조로 갈린다). */
    val inboxOutcome: NotificationInboxOutcome?,
    val evaluation: SnapshotEvaluationAxes,
    val license: SnapshotLicenseAxes,
    val baseAmount: SnapshotBaseAmountAxes?,
    val floorRate: SnapshotFloorRateAxes,
    val ml: SnapshotMlAxes,
)

/** 판정에 이르렀는가와 그 사유 — 이르지 못한 평가는 단계·사유를 갖고 판정 칸이 비어 있다. */
data class SnapshotEvaluationAxes(
    val outcome: SnapshotOutcome,
    val verdict: SnapshotVerdict?,
    val verdictReasons: List<SnapshotVerdictReason>,
    val dropStage: SnapshotDropStage?,
    val dropReason: SnapshotDropReason?,
    val failedWatchRules: List<SnapshotWatchRule>,
    val watchUndeterminable: SnapshotWatchUndeterminable?,
    /**
     * 점수 미달 두 사유가 싣는 (임계, 실제) — **`BigDecimal` 로 얼린다.** 응답은 `toPlainString()`
     * 으로 내보내므로 자리수가 보존돼야 같은 문자열이 다시 나온다(`0.10` ≠ `0.1`).
     */
    val scoreThreshold: BigDecimal?,
    val scoreActual: BigDecimal?,
)

/**
 * 면허 자격 — **투영을 얼린다**(계약 D-17D-1). `LicenseVerdict.Ineligible(missingByGroup)` 을
 * 되살리려면 그룹마다 모자란 면허 집합이 필요하고, 응답은 그룹이 둘 이상일 때 그 짝을 **버린다**
 * (그룹 간 OR 을 합집합으로 접지 않으려고). 버린 것을 저장소가 지어내지 않는다 — 스냅샷이 잃는
 * 것은 응답이 이미 잃은 것과 같다.
 */
data class SnapshotLicenseAxes(
    val verdict: SnapshotLicenseVerdict,
    val uncertainReason: SnapshotUncertainReason?,
    /** `null` 은 요건 표 자체가 없었다 — 빈 목록(요건이 0 개)과 다른 사실이다. */
    val requiredLicenses: List<String>?,
    val requirementSourceFields: List<RequirementSourceField>,
    val groupsSatisfied: List<RequirementGroupId>,
    val groupsMissing: List<RequirementGroupId>,
    val missingLicenses: List<String>,
    val unparsableRowCount: Int,
    val validity: LicenseValidity,
    val policyVersion: PolicyVersion,
)

/** 기초금액 — 값과 **해석 갈래**가 짝이다. 금액이 없으면 이 묶음 자체가 `null` 이다. */
data class SnapshotBaseAmountAxes(
    val amount: BaseAmount,
    val resolution: SnapshotBaseAmountResolution,
)

/** 기초금액 해석 — `procurement` 의 `ResolvedBaseAmount` 세 갈래. */
enum class SnapshotBaseAmountResolution {
    DIRECT,
    FALLBACK_FROM_BUDGET,
    DERIVED_FROM_OPENING,
}

/**
 * 게시 하한율 — 원값과 **DEC-10 게이트 판정**이 짝이다. 판정을 다시 계산하지 않고 얼린다: 밴드
 * 정책이 개정되면 같은 값이 다른 판정을 받고, 그러면 복원이 그때의 화면과 달라진다.
 */
data class SnapshotFloorRateAxes(
    val floorRate: FloorRate?,
    val grounds: SnapshotFloorGrounds,
    /**
     * 그 판정을 낸 **밴드 정책의 version**(codex r1 H4) — 면허 축의 같은 칸과 같은 사유다. 얼린
     * 것은 판정이고, 그 판정을 낸 규칙이 어느 판이었는지는 판정으로부터 복원되지 않는다.
     */
    val policyVersion: PolicyVersion,
)

/** ML 단계 — 상태와 미가용 사유. 점수는 응답에 칸이 없어 스냅샷에도 없다. */
data class SnapshotMlAxes(
    val state: SnapshotMlState,
    val unavailableReason: SnapshotMlUnavailableReason?,
)

/**
 * 미가용 사유의 **얼린 어휘**. `MlUnavailableReason` 을 그대로 들지 않는 이유는 저장 표기의
 * 소유자가 여기여야 하기 때문이다 — sealed 타입의 `simpleName` 은 Kotlin 이름의 꼴(CamelCase)이고,
 * 그것을 저장 표기로 쓰면 **이름을 고치는 리팩터가 조용히 저장 형식을 바꾼다**. 열거로 두면
 * 저장·복원·응답이 모두 `name` 하나를 쓰고, 어댑터가 자기 매핑표를 갖지 않는다(`adapters.ml` 의
 * 같은 표와 쌍둥이가 되는 것을 구성으로 막는다 — 그 패키지와 이 slice 의 패키지는 경계가 서로를
 * 가려 한쪽을 다른 쪽에서 쓸 수 없다).
 */
enum class SnapshotMlUnavailableReason {
    SCORE_NOT_PROVIDED,
    DEADLINE_EXCEEDED,
    CIRCUIT_OPEN,
    RETRY_BUDGET_EXHAUSTED,
    TRANSPORT_FAILED,
    MODEL_NOT_READY,
    RELEASE_MISMATCH,
    CONTRACT_VIOLATION,
    UNSUPPORTED_SCHEMA,
    UNSUPPORTED_RELEASE,
    INVALID_REQUEST,
}

/** 소진 `when` — 도메인에 사유가 늘면 이 함수가 컴파일되지 않는다. */
fun snapshotMlUnavailableReasonOf(reason: MlUnavailableReason): SnapshotMlUnavailableReason =
    when (reason) {
        MlUnavailableReason.ScoreNotProvided -> SnapshotMlUnavailableReason.SCORE_NOT_PROVIDED
        MlUnavailableReason.DeadlineExceeded -> SnapshotMlUnavailableReason.DEADLINE_EXCEEDED
        MlUnavailableReason.CircuitOpen -> SnapshotMlUnavailableReason.CIRCUIT_OPEN
        MlUnavailableReason.RetryBudgetExhausted -> SnapshotMlUnavailableReason.RETRY_BUDGET_EXHAUSTED
        MlUnavailableReason.TransportFailed -> SnapshotMlUnavailableReason.TRANSPORT_FAILED
        MlUnavailableReason.ModelNotReady -> SnapshotMlUnavailableReason.MODEL_NOT_READY
        MlUnavailableReason.ReleaseMismatch -> SnapshotMlUnavailableReason.RELEASE_MISMATCH
        MlUnavailableReason.ContractViolation -> SnapshotMlUnavailableReason.CONTRACT_VIOLATION
        MlUnavailableReason.UnsupportedSchema -> SnapshotMlUnavailableReason.UNSUPPORTED_SCHEMA
        MlUnavailableReason.UnsupportedRelease -> SnapshotMlUnavailableReason.UNSUPPORTED_RELEASE
        MlUnavailableReason.InvalidRequest -> SnapshotMlUnavailableReason.INVALID_REQUEST
    }

/**
 * 도메인 값에서 스냅샷을 **서버가 뜬다** — 요청이 실어 오지 않는다(위협 모델 ②). 전부 소진 `when`
 * 이라 도메인에 갈래가 늘면 이 함수가 컴파일되지 않는다.
 *
 * `evaluatedAt` 은 호출부가 주는 **clock 값**이다(`Instant.now()` 를 이 함수가 부르지 않는다 — test
 * 가 고정 시각으로 얼릴 수 있어야 한다).
 */
@Suppress("LongParameterList")
fun evaluationSnapshotOf(
    evaluation: CandidateEvaluation,
    noticeStatus: NoticeStatus,
    noticeRevisionNumber: Long,
    baseAmount: ResolvedBaseAmount?,
    floorRate: FloorRate?,
    floorTrust: PublishedFloorTrust,
    floorTrustPolicyVersion: PolicyVersion,
    ladderPolicyVersion: PolicyVersion,
    licenseJudgement: LicenseJudgement,
    mlOutcome: MlAnalysisOutcome?,
    wouldNotify: Boolean,
    inboxOutcome: NotificationInboxOutcome?,
    strategyRevision: Int,
    currentActiveBids: Int,
    maxActiveBids: Int,
    evaluatedAt: Instant,
): EvaluationSnapshot =
    EvaluationSnapshot(
        notice = evaluation.noticeId,
        correlationId = evaluation.correlationId,
        evaluatedAt = evaluatedAt,
        noticeStatus = noticeStatus,
        noticeRevisionNumber = noticeRevisionNumber,
        strategyRevision = strategyRevision,
        ladderPolicyVersion = ladderPolicyVersion,
        currentActiveBids = currentActiveBids,
        maxActiveBids = maxActiveBids,
        wouldNotify = wouldNotify,
        inboxOutcome = inboxOutcome,
        evaluation = snapshotEvaluationAxesOf(evaluation),
        license = snapshotLicenseAxesOf(licenseJudgement),
        baseAmount = baseAmount?.let { SnapshotBaseAmountAxes(it.amount, snapshotResolutionOf(it)) },
        floorRate = SnapshotFloorRateAxes(floorRate, snapshotFloorGroundsOf(floorTrust), floorTrustPolicyVersion),
        ml =
            SnapshotMlAxes(
                state = snapshotMlStateOf(mlOutcome),
                unavailableReason =
                    (mlOutcome as? MlAnalysisOutcome.Unavailable)
                        ?.reason
                        ?.let(::snapshotMlUnavailableReasonOf),
            ),
    )

private fun snapshotEvaluationAxesOf(evaluation: CandidateEvaluation): SnapshotEvaluationAxes {
    val notReached = evaluation as? CandidateEvaluation.NotReached
    val reason = notReached?.reason
    val scores = reason?.let(::snapshotScorePairOf)
    return SnapshotEvaluationAxes(
        outcome = snapshotOutcomeOf(evaluation),
        verdict = snapshotVerdictOf(evaluation),
        verdictReasons = snapshotVerdictReasonsOf(evaluation),
        dropStage = notReached?.stage?.let(::snapshotDropStageOf),
        dropReason = reason?.let(::snapshotDropReasonOf),
        failedWatchRules = reason?.let(::snapshotFailedWatchRulesOf).orEmpty(),
        watchUndeterminable =
            (reason as? EvaluationDropReason.WatchGateUndeterminable)
                ?.undeterminable
                ?.reason
                ?.let(::snapshotWatchUndeterminableOf),
        scoreThreshold = scores?.first,
        scoreActual = scores?.second,
    )
}

/**
 * 집합을 목록으로 적는 자리라 순서를 고정한다. 그 순서는 **낱말의 순서**다 — 응답이 이 축을 내는
 * 자리(`failedWatchRuleCodesOf`)가 토큰 문자열을 `sorted()` 하기 때문이다(cr r1 OQ-2).
 *
 * 앞 판은 두 자리의 정렬 축이 **달랐다**(여기는 열거 순서, 응답은 낱말). 걸린 규칙이 둘 이상인
 * 행에서 복원 응답이 「순서만 다른 같은 집합」을 내고 객체 등식이 깨진다 — 오늘 그 행은 생기지
 * 않지만(커널이 `Rejected(setOf(첫 규칙))` 으로 하나만 싣는다 — D-9) 그 결정이 「부분집합이면
 * 된다」였으므로 전체 집합으로 바뀌는 날 조용히 갈린다.
 *
 * 축을 맞추는 방법은 **비교자가 아니라 선언 순서**다 — `sortedBy` 는 stdlib 에 귀속되는 합성
 * 비교자 클래스를 내고 jar 내용·패키지 귀속 게이트가 그것을 막는다(D-17D-25). 열거를 낱말 순으로
 * 선언했으므로 자연 순서 `sorted()` 가 곧 응답의 순서다.
 */
private fun snapshotFailedWatchRulesOf(reason: EvaluationDropReason): List<SnapshotWatchRule> =
    (reason as? EvaluationDropReason.WatchGateRejected)
        ?.rejected
        ?.failed
        ?.map(::snapshotWatchRuleTag)
        ?.sorted()
        .orEmpty()

private fun snapshotScorePairOf(reason: EvaluationDropReason): Pair<BigDecimal, BigDecimal>? =
    when (reason) {
        is EvaluationDropReason.BelowMinimumMatchScore -> reason.threshold to reason.actual
        is EvaluationDropReason.BelowMinimumProbabilityScore -> reason.threshold to reason.actual
        else -> null
    }

private fun snapshotLicenseAxesOf(judgement: LicenseJudgement): SnapshotLicenseAxes {
    val verdict = judgement.verdict
    val missingByGroup = judgement.missingByGroup
    return SnapshotLicenseAxes(
        verdict = snapshotLicenseVerdictOf(verdict),
        uncertainReason = (verdict as? LicenseVerdict.Uncertain)?.reason?.let(::snapshotUncertainReasonOf),
        // **게시 순서를 그대로 얼린다** — 이 칸은 `List` 이고(출처가 공고의 나열이다) 응답도 그
        // 순서를 낸다. 정렬하면 복원 응답이 「그때 본 순서」와 달라진다(전수 등식이 잡았다).
        requiredLicenses = judgement.requiredLicenses?.map { it.value },
        // 반대로 이 칸은 `Set` 이라 나열 순서가 없다 — 배열로 적으려면 **순서를 정해야** 한다.
        requirementSourceFields = judgement.requirementSourceFields.sorted(),
        groupsSatisfied = (verdict as? LicenseVerdict.Eligible)?.satisfiedGroups?.sortedWith(GROUP_ORDER).orEmpty(),
        groupsMissing = missingByGroup.keys.sortedWith(GROUP_ORDER),
        // 그룹이 둘 이상이면 비운다 — 응답이 버리는 것을 저장소가 들고 있지 않는다.
        missingLicenses =
            missingByGroup.entries
                .singleOrNull()
                ?.value
                ?.map { it.value }
                ?.sorted()
                .orEmpty(),
        unparsableRowCount = judgement.unparsableRowCount,
        validity = judgement.validity,
        policyVersion = judgement.policyVersion,
    )
}

/**
 * 그룹 라벨의 저장 순서 — 번호 있는 그룹을 번호로, 번호 없는 묶음을 마지막에 둔다(응답의 라벨 정렬과
 * 같은 결과다). 집합을 목록으로 적는 자리라 **결정적이어야** 한다: 두 번 얼린 같은 판정이 다른
 * 배열을 내면 복원 등식이 순서 때문에 깨진다.
 *
 * 둘째 선택자의 갈음값이 **빈 문자열**인 것은 타입 때문이다 — `Comparable<*>` 두 선택자가 서로 다른
 * 타입을 내면 비교가 실행 중에 깨진다. 「묶이지 않음」이 먼저 뒤로 가므로 그 갈래는 둘째 선택자에
 * 이르지 않지만, 같은 갈래끼리의 비교는 이른다.
 */
private val GROUP_ORDER =
    compareBy<RequirementGroupId>(
        { if (it is RequirementGroupId.Ungrouped) 1 else 0 },
        { (it as? RequirementGroupId.Numbered)?.groupNo?.value ?: "" },
    )

private fun snapshotResolutionOf(resolved: ResolvedBaseAmount): SnapshotBaseAmountResolution =
    when (resolved) {
        is ResolvedBaseAmount.Direct -> SnapshotBaseAmountResolution.DIRECT
        is ResolvedBaseAmount.FallbackFromBudget -> SnapshotBaseAmountResolution.FALLBACK_FROM_BUDGET
        is ResolvedBaseAmount.DerivedFromOpeningAmount -> SnapshotBaseAmountResolution.DERIVED_FROM_OPENING
    }
