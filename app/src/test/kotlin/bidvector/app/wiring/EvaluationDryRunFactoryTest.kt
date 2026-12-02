package bidvector.app.wiring

import bidvector.adapters.evaluation.InvalidEvaluationRequestException
import bidvector.procurement.Notice
import bidvector.qualification.LicenseVerdict
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.Resolution
import bidvector.strategy.STRATEGY_POLICY
import bidvector.strategy.StrategyDraft
import bidvector.strategy.StrategyPolicyData
import bidvector.strategy.StrategyRevision
import bidvector.strategy.StrategyValidation
import bidvector.strategy.validate
import bidvector.workflow.evaluation.CandidatePrefilter
import bidvector.workflow.evaluation.CandidateScan
import bidvector.workflow.evaluation.CandidateSourcePort
import bidvector.workflow.evaluation.CorrelationIdFactory
import bidvector.workflow.evaluation.LicenseGatePort
import bidvector.workflow.evaluation.MlAnalysisOutcome
import bidvector.workflow.evaluation.MlAnalysisPort
import bidvector.workflow.evaluation.WatchSubjectOutcome
import bidvector.workflow.evaluation.WatchSubjectPort
import bidvector.workflow.event.CorrelationId
import bidvector.workflow.strategy.AppliedStrategy
import bidvector.workflow.strategy.Clock
import bidvector.workflow.strategy.StrategyRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

/** `load()` 호출 횟수를 세는 fake — D-6A3-5 「전략은 요청당 정확히 한 번」 계수 test 전용. */
private class CountingStrategyRepository(
    private val strategy: bidvector.strategy.OperatorStrategy,
) : StrategyRepository {
    var loadCount: Int = 0
        private set

    override fun load(account: AccountId): bidvector.strategy.OperatorStrategy {
        loadCount++
        return strategy
    }

    override fun save(
        account: AccountId,
        applied: AppliedStrategy,
    ) {
        error("이 test 는 save() 를 쓰지 않는다")
    }
}

/** `forRequest()` 자체는 이 넷을 부르지 않는다(use case 를 짓기만 한다) — 호출되면 실패시켜 그 사실을 잠근다. */
private class UnreachablePort :
    CandidateSourcePort,
    WatchSubjectPort,
    LicenseGatePort,
    MlAnalysisPort {
    override fun openCandidates(prefilter: CandidatePrefilter): CandidateScan = error("forRequest() 는 이 port 를 부르지 않는다")

    override fun subjectFor(notice: Notice): WatchSubjectOutcome = error("forRequest() 는 이 port 를 부르지 않는다")

    override fun verdictFor(
        account: AccountId,
        notice: Notice,
    ): LicenseVerdict = error("forRequest() 는 이 port 를 부르지 않는다")

    override suspend fun analyze(
        account: AccountId,
        notice: Notice,
        correlationId: CorrelationId,
    ): MlAnalysisOutcome = error("forRequest() 는 이 port 를 부르지 않는다")
}

private class UnreachableCorrelationIdFactory : CorrelationIdFactory {
    override fun newId(): CorrelationId = error("forRequest() 는 이 port 를 부르지 않는다")
}

private class UnreachableClock : Clock {
    override fun now(): Instant = error("forRequest() 는 이 port 를 부르지 않는다")
}

/**
 * D-6A3-18 — HIGH-2(verifier) 시정. `evaluate()`까지 돌리되 후보가 0건이라 watch·license·
 * ml·correlationId 넷에는 닿지 않는다(그 넷은 여전히 [UnreachablePort]/[UnreachableCorrelationIdFactory]
 * 로 잠근다) — `load` 1회 계수만 재는 최소 표본.
 */
private class EmptyCandidateSource : CandidateSourcePort {
    override fun openCandidates(prefilter: CandidatePrefilter): CandidateScan = CandidateScan(0, emptyList())
}

private fun strategyWithCap(maxActiveBids: Int?): bidvector.strategy.OperatorStrategy {
    val policy = STRATEGY_POLICY.resolve(LocalDate.now()) as Resolution.Resolved<StrategyPolicyData>
    val draft = StrategyDraft(focusCategories = listOf("CAT-1"), maxActiveBids = maxActiveBids)
    return when (val result = validate(draft, StrategyRevision(1), policy)) {
        is StrategyValidation.Valid -> result.strategy
        is StrategyValidation.Invalid -> error("test fixture가 유효하지 않다: ${result.violations}")
    }
}

private fun factoryWith(
    repository: StrategyRepository,
    candidateSource: CandidateSourcePort = UnreachablePort(),
): EvaluationDryRunFactory {
    val unreachable = UnreachablePort()
    return EvaluationDryRunFactory(
        strategyRepository = repository,
        candidateSource = candidateSource,
        watchSubjects = unreachable,
        licenseGate = unreachable,
        mlAnalysis = unreachable,
        correlationIds = UnreachableCorrelationIdFactory(),
        clock = UnreachableClock(),
    )
}

/**
 * D-6A3-5·D-6A3-4 — [EvaluationDryRunFactory.forRequest]의 순서·계수 계약을 use case 를
 * 실제로 구동하지 않고(위 `UnreachablePort` 넷이 호출되면 스스로 실패한다) 직접 잰다.
 * `EvaluationDryRunControllerTest`·`EvaluationDryRunE2ETest`는 HTTP 층 전체를 거쳐 같은
 * 분기를 간접으로 재확인한다 — 이 test는 그 판정이 어디서 나는지(팩토리 자신)를 좁혀 잠근다.
 *
 * **D-6A3-18 — `forRequest 는 전략을 정확히 한 번 읽는다`는 절반만
 * 잰다.** `forRequest()`만 부르고 `evaluate()`는 구동하지 않아, use case가 저장소를 따로
 * 부르는 경로(예: factory가 use case에 pinned 가 아니라 delegate 를 그대로 넘기는 변이)는
 * 이 test에 보이지 않는다. 아래 `forRequest 뒤 evaluate 까지 돌려도` test가
 * `evaluate()`까지 실제로 돌려 그 사각을 닫는다.
 */
class EvaluationDryRunFactoryTest {
    @Test
    fun `forRequest 는 전략을 정확히 한 번 읽는다`() {
        val repository = CountingStrategyRepository(strategyWithCap(10))

        factoryWith(repository).forRequest(DRY_RUN_ACCOUNT, 3)

        repository.loadCount shouldBe 1
    }

    /**
     * D-6A3-18 — `forRequest(n).useCase.evaluate()`까지 돌려 실 저장소
     * (delegate)의 `load` 호출이 **요청 전체**에서 1회임을 센다. 후보가 0건이어도 `load`는
     * `evaluate()` 진입에서 불리므로(`EvaluateCandidatesUseCase.evaluate` 첫 줄) 이 단언은
     * 성립한다. `factory`의 `strategies = pinnedStrategies`를 `strategies = strategyRepository`
     * (delegate 그대로)로 바꾸는 변이는 `evaluate()`가 `strategies.load()`를
     * 다시 불러 `loadCount`가 2가 되므로 이 test가 RED가 된다.
     */
    @Test
    fun `forRequest 뒤 evaluate 까지 돌려도 delegate 의 load 는 요청 전체에서 1회다`() {
        val repository = CountingStrategyRepository(strategyWithCap(10))

        val run = factoryWith(repository, EmptyCandidateSource()).forRequest(DRY_RUN_ACCOUNT, 3)
        runBlocking { run.useCase.evaluate() }

        repository.loadCount shouldBe 1
    }

    @Test
    fun `maxActiveBids 가 없으면 MaxActiveBidsNotConfiguredException 이다`() {
        val repository = CountingStrategyRepository(strategyWithCap(null))

        shouldThrow<MaxActiveBidsNotConfiguredException> { factoryWith(repository).forRequest(DRY_RUN_ACCOUNT, 0) }
    }

    @Test
    fun `currentActiveBids 가 음수면 저장소 상태보다 먼저 거부한다 — load 는 아예 안 부른다`() {
        // strategy 자체는 maxActiveBids 가 없어도(둘 다 실패할 조건이어도) 400 이 먼저다.
        val repository = CountingStrategyRepository(strategyWithCap(null))

        shouldThrow<InvalidEvaluationRequestException> { factoryWith(repository).forRequest(DRY_RUN_ACCOUNT, -1) }

        repository.loadCount shouldBe 0
    }
}

/** 이 test 의 계정(M15/15A) — 축은 전략 읽기 횟수이지 계정이 아니다. */
private val DRY_RUN_ACCOUNT = AccountId(1)
