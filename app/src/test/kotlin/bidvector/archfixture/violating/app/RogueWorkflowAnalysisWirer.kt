package bidvector.archfixture.violating.app

import bidvector.workflow.evaluation.OpportunityAnalysis

/**
 * M16/16C ⓙ 위반 표본 — **`adapters.ml` 의 이름을 하나도 적지 않는 우회**다.
 *
 * `OpportunityAnalysis`(실 ML 분석, `workflow.evaluation`)를 `@Bean` 으로 꽂고 협력자는 포트
 * 인터페이스로 주입받으면 app 은 `adapters.ml` 의 타입을 **참조하지 않는다** — 그래서
 * `appMustOnlyReferenceMlTypes`(패키지 축)는 이 표본에서 **아무것도 보고하지 않는다**. 그 침묵이
 * 그 게이트의 사각이고, `appMlPortMustBeStructurallyClosed`(구현 가능성 축)가 그 자리를 채운다.
 *
 * 두 규칙을 **같은 표본에 함께 걸어** 두 열로 비교하는 것이 요점이다(한 열만 보면 「새 규칙이
 * 잡는다」가 앞 규칙도 이미 잡는 것과 구별되지 않는다). production classpath 에는 오르지 않는다.
 */
class RogueWorkflowAnalysisWirer(
    private val analysis: OpportunityAnalysis,
)
