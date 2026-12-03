package bidvector.adapters.evaluation

import bidvector.sharedkernel.Resolution
import bidvector.strategy.OperatorStrategy
import bidvector.strategy.STRATEGY_POLICY
import bidvector.strategy.StrategyDraft
import bidvector.strategy.StrategyPolicyData
import bidvector.strategy.StrategyRevision
import bidvector.strategy.StrategyValidation
import bidvector.strategy.validate
import bidvector.workflow.evaluation.CandidatePrefilter
import bidvector.workflow.evaluation.candidatePrefilterFor
import java.time.LocalDate

/**
 * 사전 거르기를 쓰는 어댑터 test 들의 공통 입력(M17/17B).
 *
 * **거르기를 직접 지을 수 없다**(생성자가 `workflow` 모듈 `internal`) — 유일한 생산 경로는
 * `candidatePrefilterFor(strategy)` 다. 그 폐쇄가 이 slice 의 요점이므로 test 도 그 길로만
 * 들어온다(대역을 지으려면 `workflow` 를 열어야 하고, 그러면 폐쇄가 폐쇄가 아니다).
 */
internal fun strategyOf(draft: StrategyDraft): OperatorStrategy =
    when (val result = validate(draft, StrategyRevision(1), resolvedStrategyPolicy())) {
        is StrategyValidation.Valid -> result.strategy
        is StrategyValidation.Invalid -> error("test fixture 는 Valid 여야 한다: ${result.violations}")
    }

private fun resolvedStrategyPolicy(): Resolution.Resolved<StrategyPolicyData> =
    STRATEGY_POLICY.resolve(LocalDate.now()) as Resolution.Resolved<StrategyPolicyData>

/**
 * 좁히지 않는 전략 — 감시 규칙은 **비어 있지 않지만**(그래야 `AdmitsNothing` 이 아니다) 내릴 수
 * 있는 축이 없어 전건이 나온다. 아무 공고에도 맞지 않는 **제외** 낱말 하나로 그 꼴을 만든다:
 * 제외 축은 방향이 뒤집혀 애초에 내려가지 않고, 맞는 공고가 없으니 도메인 판정도 바꾸지 않는다.
 */
internal fun unnarrowedStrategy(): OperatorStrategy =
    strategyOf(StrategyDraft(excludeKeywordTerms = listOf("어떤-공고에도-없는-낱말")))

/** 이 slice 이전의 거동(열린 후보 전건)을 내는 거르기 — 기존 test 들이 재는 축이 그것이다. */
internal fun fullScanPrefilter(): CandidatePrefilter = candidatePrefilterFor(unnarrowedStrategy())
