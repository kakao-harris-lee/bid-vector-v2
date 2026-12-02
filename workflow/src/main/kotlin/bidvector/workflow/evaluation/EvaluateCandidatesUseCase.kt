package bidvector.workflow.evaluation

import bidvector.decision.LadderInput
import bidvector.decision.MlUnavailableReason
import bidvector.decision.PublishedFloorExclusion
import bidvector.decision.UnitScore
import bidvector.decision.Verdict
import bidvector.decision.VerdictLadder
import bidvector.decision.VerdictLadderPolicyData
import bidvector.procurement.Notice
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.PolicyVersion
import bidvector.sharedkernel.Resolution
import bidvector.strategy.OperatorStrategy
import bidvector.strategy.PriorityScore
import bidvector.strategy.StrategyRevision
import bidvector.workflow.event.CorrelationId
import bidvector.workflow.strategy.Clock
import bidvector.workflow.strategy.StrategyRepository

/**
 * 조합 use case(scope.md, M4 4B-2) — 열린 공고를 순회하며 각각을 판정(4B-1 사다리)에
 * 이르게 하거나, 이르지 못한 단계와 사유를 값으로 남긴다. **조합만 한다** — 수집·저장·
 * ML·알림 구현은 각각 port(scope.md ⑦, S-3b가 그 경계를 소스 스캔으로 단언).
 *
 * **판정은 공고당 한 번**(결정 5) — [VerdictLadder.judge] 호출 자리는 [reach] 안 정확히
 * 하나다. **전략은 진입에서 한 번**(결정 4) — [strategies].`load()`는 [evaluate] 안에서
 * 한 번만 불린다. **용량도 진입에서 한 번**(결정 10, 형태 ⑧) — [capacity].`snapshot()`도
 * 한 번만 불려 모든 후보가 같은 스냅샷을 공유한다(legacy처럼 스캔·영속 두 시점에 다시
 * 세지 않는다 — 애초에 두 번째로 셀 「영속 시점」이 이 slice에 없다).
 *
 * **catch-all이 없다**(결정 7) — 모든 port가 예외가 아니라 결과 갈래를 돌려주므로
 * `try`를 쓸 자리 자체가 없다. **후보 단위 격리**(결정 6) — [evaluate]는 `List.map`으로
 * 각 후보를 독립 평가한다. 한 후보의 port 실패가 다른 후보의 결과를 지우지 않는다 —
 * 공유 가변 상태·전역 rollback이 없다(legacy 실패 형태 ②의 뒤집기).
 *
 * `evaluateOne`은 각 단계가 [CandidateEvaluation.NotReached]를 내면 그 자리에서 그치는
 * guard 함수 체인(`?:` 연쇄, 4A `apply`·4B-1 `VerdictLadder.judge` 관례)으로 구성된다.
 *
 * **주 생성자는 `internal`이다.** `judge` 위임(아래)을 받는
 * 자리가 `private val`이면 **생성자 매개변수는 그래도 공개 시그니처라**
 * 다른 모듈이 `judge = ...`로 넘겨 사다리를 후보와 무관한 입력·정책으로 몰 수 있다
 * (실측 — 정직한 배선은 `Skip`·알림 0건인데 주입 배선은 `BidNow`·알림
 * 2건을 냈다). `Verdict.BidNow`는 위조를 막아도(4B-1) **정당한 값을 사다리 밖에서
 * 얻는 경로**가 열려 있었다는 뜻이다 — 그 값이 [NotificationRequest]의 `internal`
 * 생성자를 정직하게 지나 「판정 없이 알림을 요청했다」가 다른 문으로 성립했다. 이제
 * `judge`를 받는 이 생성자 자체가 `internal`이라 `workflow` 밖에서는 호출할 수
 * 없다 — 아래 public 보조 생성자만 밖에 남는다.
 */
class EvaluateCandidatesUseCase internal constructor(
    /**
     * **M15/15A — 이 run 은 계정 하나의 평가다.** 전략 · 자격 사실 · 기회 분석이 전부 이 계정의
     * 것이고, 알림도 이 계정의 알림함으로만 간다(조립이 청중을 이 계정으로 고정한다).
     * 계정마다 run 이 하나씩이라 인스턴스가 두 계정을 섞는 상태가 없다.
     */
    private val account: AccountId,
    private val strategies: StrategyRepository,
    private val candidateSource: CandidateSourcePort,
    private val watchSubjects: WatchSubjectPort,
    private val licenseGate: LicenseGatePort,
    private val mlAnalysis: MlAnalysisPort,
    private val capacity: CapacityPort,
    private val notifications: NotificationRequestPort,
    private val correlationIds: CorrelationIdFactory,
    private val clock: Clock,
    private val ladderPolicySlot: LadderPolicySlot = EVALUATION_LADDER_POLICY_SLOT,
    /**
     * 분석 예산(D-10) — 이 run에서 ML 분석까지 실제로 도는 후보 수 상한. `null`이면
     * 무제한. legacy의 `break`(그 뒤 후보는 아예 안 본다)와 달리 이 use case는 예산을
     * 넘긴 후보도 [CandidateEvaluation.NotReached]로 **결과에 남긴다**(legacy 실패 형태
     * ⑥의 뒤집기 — 「평가하지 않았다」도 흔적 없이 사라지지 않는다). 순서는
     * [CandidateSourcePort.openCandidates]가 낸 목록 순서 그대로다.
     *
     * **이 값이 사전 거르기를 끈다**(M17/17B E-14 정밀화) — 설정돼 있으면 [evaluate]가 원천에
     * [unnarrowedPrefilter]를 넘긴다. 순번을 세는 값과 좁히기를 끄는 값이 **같은 칸**이라 둘이
     * 어긋날 자리가 없다(앞 판은 전략의 `candidateLimit` 을 유도에서 보아 호출부 관례에 기댔다).
     */
    private val analysisBudget: Int? = null,
    /**
     * 사다리 호출 위임(결정 5) — **`internal` 주 생성자를 통해서만
     * 닿는다.** 실 배선(아래 public 보조 생성자)은 이 자리를 항상
     * [VerdictLadder.judge] 그대로 채운다 — 바꿀 수 없다. test만(같은 `workflow`
     * 모듈) 이 생성자를 직접 불러 계수 래퍼로 바꿀 수 있다. `reach` 안 정확히 한
     * 자리에서만 불린다는 사실은 이 위임이 있든 없든 같다 — 이 자리는 **셀 수 있게**
     * 하는 것이지 정상 배선의 호출 경로를 바꾸는 것이 아니다.
     */
    private val judge: (LadderInput, Resolution.Resolved<VerdictLadderPolicyData>) -> Verdict,
) {
    /** 실 배선(public) — `judge`는 항상 [VerdictLadder.judge]다. */
    constructor(
        account: AccountId,
        strategies: StrategyRepository,
        candidateSource: CandidateSourcePort,
        watchSubjects: WatchSubjectPort,
        licenseGate: LicenseGatePort,
        mlAnalysis: MlAnalysisPort,
        capacity: CapacityPort,
        notifications: NotificationRequestPort,
        correlationIds: CorrelationIdFactory,
        clock: Clock,
        ladderPolicySlot: LadderPolicySlot = EVALUATION_LADDER_POLICY_SLOT,
        analysisBudget: Int? = null,
    ) : this(
        account,
        strategies,
        candidateSource,
        watchSubjects,
        licenseGate,
        mlAnalysis,
        capacity,
        notifications,
        correlationIds,
        clock,
        ladderPolicySlot,
        analysisBudget,
        VerdictLadder::judge,
    )

    /**
     * `suspend`다(scope.md ④, ADR 0010 D-2) — [mlAnalysis].`analyze`가 suspend라
     * 이 자리부터 그래야 취소 전파가 끊기지 않는다. 후보 순회는 여전히 순차다(`mapIndexed`,
     * 병렬화는 이 slice 밖).
     */
    suspend fun evaluate(): CandidateEvaluations {
        val strategy = strategies.load(account)
        // **사전 거르기는 전략에서 유도한다**(M17/17B E-1) — 전략을 읽는 자리는 여전히 이 한 줄
        // 위이고(결정 4), 그래서 거르기와 정밀 판정이 **같은 개정**을 본다. 스캔을 호출부로
        // 끌어내면 호출부가 거르기를 만들 전략을 또 읽어 그 등식이 깨진다.
        //
        // **예산이 설정된 run 은 좁히지 않는다**(E-14 정밀화) — 아래 [analysisBudgetDrop] 이 세는
        // 순번이 좁힌 목록의 순번이 되면 옛 판에서 예산으로 떨어졌던 공고가 판정·알림까지 간다.
        // 그 판정을 전략의 칸이 아니라 **예산을 소비하는 이 자리**에서 한다
        // ([unnarrowedPrefilter] KDoc — 둘이 같은 읽기에서 온다는 호출부 관례에 기대지 않는다).
        val prefilter = if (analysisBudget == null) candidatePrefilterFor(strategy) else unnarrowedPrefilter()
        val scan = candidateSource.openCandidates(prefilter)
        val capacitySnapshot = capacity.snapshot()
        return CandidateEvaluations(
            scanned = scan.scanned,
            evaluations =
                scan.candidates.mapIndexed { index, notice ->
                    evaluateOne(index, notice, strategy, capacitySnapshot)
                },
        )
    }

    private suspend fun evaluateOne(
        index: Int,
        notice: Notice,
        strategy: OperatorStrategy,
        capacitySnapshot: CapacitySnapshot,
    ): CandidateEvaluation {
        val correlationId = correlationIds.newId()
        return analysisBudgetDrop(index, notice, correlationId)
            ?: screeningDrop(notice, strategy, correlationId)
            ?: thresholdConfigurationDrop(strategy, notice, correlationId)
            ?: analyzeAndJudge(notice, strategy, capacitySnapshot, correlationId)
    }

    private fun analysisBudgetDrop(
        index: Int,
        notice: Notice,
        correlationId: CorrelationId,
    ): CandidateEvaluation.NotReached? =
        if (analysisBudget != null && index >= analysisBudget) {
            notReached(
                notice,
                correlationId,
                EvaluationStage.AnalysisBudget,
                EvaluationDropReason.AnalysisBudgetExhausted,
                // 분석 전 가지 — 계수 축을 계산하지 않았다(r2 CR M-3: 기본값 대신 명시).
                null,
            )
        } else {
            null
        }

    /**
     * 값싼 게이트 셋(생애주기 → 감시 → 면허)은 [screenCandidate] 하나가 돈다(M7/7C①b — 제안 목록
     * use case 와 같은 함수). 통과면 `null` 이고 면허 판정 값은 이 use case 가 쓰지 않는다.
     */
    private fun screeningDrop(
        notice: Notice,
        strategy: OperatorStrategy,
        correlationId: CorrelationId,
    ): CandidateEvaluation.NotReached? =
        when (val screening = screenCandidate(account, notice, strategy, clock, watchSubjects, licenseGate)) {
            is CandidateScreening.Passed -> null
            is CandidateScreening.Dropped -> notReached(notice, correlationId, screening.stage, screening.reason, null)
        }

    private fun thresholdConfigurationDrop(
        strategy: OperatorStrategy,
        notice: Notice,
        correlationId: CorrelationId,
    ): CandidateEvaluation.NotReached? =
        if (strategy.actionThresholds.bidNowThreshold != null && strategy.actionThresholds.reviewThreshold != null) {
            null
        } else {
            notReached(
                notice,
                correlationId,
                EvaluationStage.ThresholdConfiguration,
                EvaluationDropReason.ActionThresholdsNotConfigured,
                // 분석 전 가지 — 계수 축을 계산하지 않았다(r2 CR M-3: 기본값 대신 명시).
                null,
            )
        }

    /**
     * [thresholdConfigurationDrop]이 이미 둘 다 non-null임을 확인한 뒤에만 불린다.
     *
     * **`Unavailable` 가지(scope.md ③)** — `scoreThresholdDrop`을 거치지 않고
     * `reach`로 직행한다(점수가 없으니 최소치 비교가 성립하지 않는다, 설계 검토 (3)).
     * `LadderInput`의 점수 셋은 전부 null, `mlUnavailableReason`에는 어댑터가 실은 사유를
     * 그대로 싣는다(설계 검토 (4) 우회 2 차단 — `ScoreNotProvided`로 접지 않는다).
     *
     * **`Analyzed` 가지의 `ladderInputFor(...)`는 `?:`의 우변에 인라인된다.**
     * Kotlin의 `?:`는 우변을 좌변이 `null`일 때만 평가한다 — `scoreThresholdDrop`
     * 이 드롭을 내면 `ladderInputFor`가 아예 불리지 않는다. base(4B-2)의 `reach` 안 조립과
     * 같은 시점을 회복한다 — 드롭될 후보에서 `LadderInput.init`의 용량 `require`가 먼저
     * 터지는 일이 없다(`CapacitySnapshot`은 자체 불변식이 없어, 드롭 전 조립은 실 음수
     * `CapacityPort` 구현이 붙는 순간 관측 가능한 결함이었다).
     */
    private suspend fun analyzeAndJudge(
        notice: Notice,
        strategy: OperatorStrategy,
        capacitySnapshot: CapacitySnapshot,
        correlationId: CorrelationId,
    ): CandidateEvaluation {
        val bidNowThreshold = requireNotNull(strategy.actionThresholds.bidNowThreshold)
        val reviewThreshold = requireNotNull(strategy.actionThresholds.reviewThreshold)
        return when (val outcome = mlAnalysis.analyze(account, notice, correlationId)) {
            is MlAnalysisOutcome.SimilarityProjectionNotReady -> {
                notReached(
                    notice,
                    correlationId,
                    EvaluationStage.MlAvailability,
                    EvaluationDropReason.SimilarityProjectionNotReady,
                    // 분석 전 가지 — 계수 축을 계산하지 않았다(r2 CR M-3: 기본값 대신 명시).
                    null,
                )
            }

            is MlAnalysisOutcome.Unavailable -> {
                reach(
                    notice,
                    correlationId,
                    bidNowThreshold,
                    reviewThreshold,
                    ladderInputFor(capacitySnapshot, mlUnavailableReason = outcome.reason),
                    PredictionEvidence.NotPredicted(outcome.reason),
                    strategy.revision,
                    floorExclusion = null,
                )
            }

            is MlAnalysisOutcome.Analyzed -> {
                judgeAnalyzed(
                    notice,
                    strategy,
                    capacitySnapshot,
                    correlationId,
                    outcome,
                    bidNowThreshold,
                    reviewThreshold,
                )
            }
        }
    }

    /**
     * 점수가 있는 가지 — 최소치 드롭이 먼저이고, 통과하면 사다리가 판정한다. 임계 둘은
     * **호출부가 이미 세운 값을 받는다**(r1 CR L-1 — `requireNotNull` 을 여기서 다시 짓지
     * 않는다; 같은 불변식의 사본을 늘리면 `analyzeAndJudge` KDoc 의 문면과 어긋난다). `?:` 의 우변은
     * 좌변이 `null` 일 때만 평가되므로 드롭될 후보에서 `LadderInput` 조립이 아예 돌지 않는다
     * (그 시점 보존이 이 구조의 요점이다 — `CapacitySnapshot` 은 자체 불변식이 없다).
     */
    private fun judgeAnalyzed(
        notice: Notice,
        strategy: OperatorStrategy,
        capacitySnapshot: CapacitySnapshot,
        correlationId: CorrelationId,
        outcome: MlAnalysisOutcome.Analyzed,
        bidNowThreshold: PriorityScore,
        reviewThreshold: PriorityScore,
    ): CandidateEvaluation =
        scoreThresholdDrop(strategy, outcome, notice, correlationId)
            ?: reach(
                notice,
                correlationId,
                bidNowThreshold,
                reviewThreshold,
                ladderInputFor(
                    capacitySnapshot,
                    priorityScore = outcome.priorityScore,
                    probabilityScore = outcome.probabilityScore,
                    matchedScore = outcome.matchedScore,
                ),
                outcome.evidence,
                strategy.revision,
                outcome.floorExclusion,
            )

    /**
     * [analyzeAndJudge]의 두 가지(`Analyzed`·`Unavailable`)가 공유하는 `LadderInput`
     * 조립 — 함수 50줄 한도(v2-지침서 §5) 회피 겸 중복 제거.
     */
    private fun ladderInputFor(
        capacitySnapshot: CapacitySnapshot,
        priorityScore: UnitScore? = null,
        probabilityScore: UnitScore? = null,
        matchedScore: UnitScore? = null,
        mlUnavailableReason: MlUnavailableReason = MlUnavailableReason.ScoreNotProvided,
    ): LadderInput =
        LadderInput(
            priorityScore = priorityScore,
            probabilityScore = probabilityScore,
            matchedScore = matchedScore,
            currentActiveBids = capacitySnapshot.currentActiveBids,
            maxActiveBids = capacitySnapshot.maxActiveBids,
            mlUnavailableReason = mlUnavailableReason,
        )

    private fun scoreThresholdDrop(
        strategy: OperatorStrategy,
        analysis: MlAnalysisOutcome.Analyzed,
        notice: Notice,
        correlationId: CorrelationId,
    ): CandidateEvaluation.NotReached? {
        val minimumMatch =
            strategy.actionThresholds.minimumMatchScore
                ?.score
                ?.value
        val actualMatch = analysis.matchedScore?.value
        if (minimumMatch != null && actualMatch != null && actualMatch < minimumMatch) {
            return notReached(
                notice,
                correlationId,
                EvaluationStage.ScoreThreshold,
                EvaluationDropReason.BelowMinimumMatchScore(minimumMatch, actualMatch),
                analysis.floorExclusion,
            )
        }
        val minimumProbability =
            strategy.actionThresholds.minimumProbabilityScore
                ?.score
                ?.value
        val actualProbability = analysis.probabilityScore?.value
        return if (minimumProbability != null && actualProbability != null && actualProbability < minimumProbability) {
            notReached(
                notice,
                correlationId,
                EvaluationStage.ScoreThreshold,
                EvaluationDropReason.BelowMinimumProbabilityScore(minimumProbability, actualProbability),
                analysis.floorExclusion,
            )
        } else {
            null
        }
    }

    /**
     * 판정은 정확히 이 한 자리에서만 돈다(결정 5) — 두 번째 호출 경로가 이 클래스에 없다.
     * `ladderInput`은 호출자가 조립한다 — `Analyzed`·`Unavailable` 두 가지가
     * 서로 다른 `LadderInput`을 낳으므로 이 함수는 그 차이를 모른다).
     *
     * `evidence`(D-4D4-3) — 호출자가 건넨 값을 그대로 [NotificationRequest]에
     * 싣는다. 이 함수 자신이 `Analyzed`인지 `Unavailable`인지 모르므로 근거도 스스로
     * 짓지 않는다 — [analyzeAndJudge]의 두 가지가 이미 만든 값을 옮길 뿐이다.
     */
    private fun reach(
        notice: Notice,
        correlationId: CorrelationId,
        bidNowThreshold: PriorityScore,
        reviewThreshold: PriorityScore,
        ladderInput: LadderInput,
        evidence: PredictionEvidence,
        strategyRevision: StrategyRevision,
        floorExclusion: PublishedFloorExclusion?,
    ): CandidateEvaluation.Reached {
        val ladderPolicy =
            Resolution.Resolved(
                VerdictLadderPolicyData(
                    capacityHoldPriorityThreshold = ladderPolicySlot.capacityHoldPriorityThreshold,
                    bidNowThreshold = bidNowThreshold.score.value,
                    reviewThreshold = reviewThreshold.score.value,
                    forceBidProbabilityThreshold = ladderPolicySlot.forceBidProbabilityThreshold,
                    forceBidMatchedThreshold = ladderPolicySlot.forceBidMatchedThreshold,
                ),
                EVALUATION_LADDER_POLICY_VERSION,
            )
        val verdict = judge(ladderInput, ladderPolicy)
        return CandidateEvaluation.Reached(
            notice.id,
            correlationId,
            verdict,
            notifications.requestFor(notice, correlationId, verdict, evidence, ladderPolicy.version, strategyRevision),
            floorExclusion,
        )
    }
}

/**
 * **반환값을 버리지 않는다**(D-6F10-4) — 앞 판의 `reach` 는 `notifications.request(...)` 의
 * 결과를 버렸고, 오늘 평가에 판정 기록 표가 없어(D-6F7-2) outbox 행이 판정의 **유일한 영속
 * 흔적**이므로 그것은 판정이 흔적 없이 사라지는 길이었다.
 *
 * 정책 버전은 **판정에 쓴 것과 같은 인스턴스**다(`reach` 가 `Resolution.Resolved` 에 실은
 * `version` 을 그대로 받는다) — payload 가 다른 자리에서 같은 값을 다시 짓지 않으므로 둘이
 * 갈릴 자리가 없다.
 *
 * top-level 로 둔 이유는 크기 회피가 아니라 상태 부재다 — 이 함수는 port 하나와 인자만
 * 쓴다(클래스당 함수 11개 한도, detekt `TooManyFunctions` — 값싼 게이트 셋을
 * `CandidateScreening.kt` 로 옮긴 것과 같은 처분).
 */
private fun NotificationRequestPort.requestFor(
    notice: Notice,
    correlationId: CorrelationId,
    verdict: Verdict,
    evidence: PredictionEvidence,
    ladderPolicyVersion: PolicyVersion,
    strategyRevision: StrategyRevision,
): NotificationDisposition {
    if (verdict !is Verdict.BidNow) return NotificationDisposition.NotApplicable
    val requested =
        request(
            NotificationRequest(
                noticeId = notice.id,
                correlationId = correlationId,
                verdict = verdict,
                evidence = evidence,
                ladderPolicyVersion = ladderPolicyVersion,
                strategyRevision = strategyRevision,
            ),
        )
    return NotificationDisposition.Requested(requested)
}

/**
 * `floorExclusion` 은 **필수 인자다 — 기본값이 없다**(r2 CR M-3). D-DEC10-8 이 형제 자리
 * (`MlAnalysisOutcome.Analyzed`)에 정한 것과 같은 규율이고, 이유도 같다: 칸을 비워 두는 길이
 * 있으면 **분석 뒤** 드롭 가지가 하나 더 생길 때 컴파일이 아무 말 없이 계수를 버린다. 분석 전
 * 가지(화면·공고 선별·ML 미가용)는 그 축을 계산하지 않았으므로 `null` 을 **명시**한다.
 */
private fun notReached(
    notice: Notice,
    correlationId: CorrelationId,
    stage: EvaluationStage,
    reason: EvaluationDropReason,
    floorExclusion: PublishedFloorExclusion?,
): CandidateEvaluation.NotReached =
    CandidateEvaluation.NotReached(notice.id, correlationId, stage, reason, floorExclusion)
