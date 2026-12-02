package bidvector.adapters.evaluation

import bidvector.adapters.ml.UnavailableMlAnalysis
import bidvector.procurement.NoticeId
import bidvector.strategy.StrategyDraft
import bidvector.workflow.evaluation.CandidateEvaluation
import bidvector.workflow.evaluation.CandidatePrefilter
import bidvector.workflow.evaluation.CapacityPort
import bidvector.workflow.evaluation.CapacitySnapshot
import bidvector.workflow.evaluation.CorrelationIdFactory
import bidvector.workflow.evaluation.EvaluateCandidatesUseCase
import bidvector.workflow.evaluation.EvaluationStage
import bidvector.workflow.evaluation.NotificationRequestOutcome
import bidvector.workflow.evaluation.NotificationRequestPort
import bidvector.workflow.evaluation.candidatePrefilterFor
import bidvector.workflow.event.CorrelationId
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.util.UUID

/**
 * **E-14 — 분석 예산의 뜻이 보존되는지 실 PostgreSQL 에서 잰다**(수정 라운드 1 · vr H-1 = cr H-1).
 *
 * 평가 경로는 `strategy.candidateLimit` 을 분석 예산으로 받고 `EvaluateCandidatesUseCase` 는 그것을
 * screening **앞**에서 목록의 **순번**으로 센다. 그래서 좁히기가 목록을 줄이면 같은 공고의 순번이
 * 앞당겨져 **옛 판에서 예산으로 떨어졌던 공고가 판정까지 간다** — 그것은 계약 out_of_scope 「판정
 * 거동 변경 0」과 어긋난다. **그 use case 가 예산을 받으면 원천에 전건을 넘기는 것**으로 막고
 * (E-14 정밀화, 수정 라운드 2), 이 class 가 그 사실을 실 원천·실 질의로 잰다 — 유도만 보면 이
 * 전략은 좁히므로, 그 가지를 걷으면 아래 단언이 붉는다.
 *
 * 형제 [JdbcCandidatePrefilterEqualityTest] 와 **같은 하네스**([CandidatePrefilterDbSupport])를 쓴다 —
 * 표본 심는 법이 두 벌이 되면 두 test 가 서로 다른 행을 보게 된다.
 */
class JdbcCandidateBudgetSemanticsTest : CandidatePrefilterDbSupport() {
    // ── E-14 분석 예산의 뜻이 보존된다(vr H-1 = cr H-1) ───────────────────────

    /**
     * **E-14 — 예산이 설정된 계정의 판정 집합이 바뀌지 않는다.**
     *
     * 평가 경로는 `strategy.candidateLimit` 을 분석 예산으로 받고(`EvaluationCommitRuns`),
     * `EvaluateCandidatesUseCase` 는 그것을 screening **앞**에서 목록의 **순번**으로 센다. 그래서
     * 좁히기가 목록을 줄이면 같은 공고의 순번이 앞당겨져 **옛 판에서 예산으로 떨어졌던 공고가
     * 판정까지 간다** — 그 거동 변화를 use case 의 예산 가지가 막는다(예산을 받으면 전건을 넘긴다).
     *
     * 표본은 verifier 의 재현 꼴이다: 마감 순으로 **안 맞는 공고 둘이 앞**, 맞는 공고가 뒤.
     * `candidateLimit = 1` 이면 옛 판에서 맞는 공고의 순번이 2 이고 `2 >= 1` 이라
     * `NotReached(AnalysisBudget)` 이다. 좁히면 그 공고가 순번 0 이 되어 판정까지 가므로, 이
     * 단언은 **`evaluate()` 에서 예산 가지를 걷으면 붉는다**.
     *
     * 원천은 실 [JdbcCandidateSource] 이고 거르기는 production 과 같은 자리(use case 안)에서
     * 정해진다 — 그래야 이 test 가 재는 것이 그 결정 자체다.
     */
    @Test
    fun `E-14 예산이 설정되면 맞는 공고가 옛 판처럼 예산으로 떨어진다`() {
        val matching = insertWithDeadline("20260101", title = "도로포장 공사", plusSeconds = 9_000)
        insertWithDeadline("20260102", title = "상수도 설계", plusSeconds = 3_000)
        insertWithDeadline("20260103", title = "전기 증설", plusSeconds = 6_000)

        val draft = StrategyDraft(requiredKeywordTerms = listOf("도로"), candidateLimit = 1)

        // 공허 방지 — 유도만 보면 이 전략은 **좁힌다**. 전건을 내는 것은 use case 의 예산 가지이고,
        // 그것이 없으면 맞는 공고가 순번 0 으로 올라와 아래 단언이 성립하지 않는다.
        candidatePrefilterFor(strategyOf(draft)).shouldBeInstanceOf<CandidatePrefilter.Narrowed>()

        val evaluation = evaluationsOf(draft).single { it.noticeId == matching }
        val notReached = evaluation.shouldBeInstanceOf<CandidateEvaluation.NotReached>()
        notReached.stage shouldBe EvaluationStage.AnalysisBudget
    }

    /**
     * 음성 대조 — 같은 표본·같은 감시 규칙에서 **예산만 빼면** 그 공고가 예산으로 떨어지지 않는다.
     * 위 단언이 「늘 `AnalysisBudget`」을 재는 것이 아님을 보인다.
     */
    @Test
    fun `E-14 음성 대조 — 예산이 없으면 그 공고는 예산으로 떨어지지 않는다`() {
        val matching = insertWithDeadline("20260101", title = "도로포장 공사", plusSeconds = 9_000)
        insertWithDeadline("20260102", title = "상수도 설계", plusSeconds = 3_000)
        insertWithDeadline("20260103", title = "전기 증설", plusSeconds = 6_000)

        val draft = StrategyDraft(requiredKeywordTerms = listOf("도로"))
        val evaluation = evaluationsOf(draft).single { it.noticeId == matching }
        val budgetDropped =
            evaluation is CandidateEvaluation.NotReached && evaluation.stage == EvaluationStage.AnalysisBudget
        budgetDropped shouldBe false
    }

    /**
     * 실 원천·실 거르기로 돌린 평가 결과 전부 — 예산은 production 과 같은 자리에서 온다
     * (`strategy.candidateLimit?.value`).
     */
    private fun evaluationsOf(draft: StrategyDraft): List<CandidateEvaluation> {
        val strategy = strategyOf(draft)
        return runBlocking {
            EvaluateCandidatesUseCase(
                account = account,
                strategies = FixedStrategyRepository(strategy),
                candidateSource = source(),
                watchSubjects = productionWatchSubjects(),
                licenseGate = eligibleGate(),
                mlAnalysis = UnavailableMlAnalysis(),
                capacity = CapacityPort { CapacitySnapshot(currentActiveBids = 0, maxActiveBids = 10) },
                notifications = NotificationRequestPort { NotificationRequestOutcome.Requested },
                correlationIds = CorrelationIdFactory { CorrelationId(UUID.randomUUID().toString()) },
                clock = clock,
                analysisBudget = strategy.candidateLimit?.value,
            ).evaluate()
        }.evaluations
    }

    /** 마감 순서를 고를 수 있는 삽입 — 예산 순번은 그 순서에 달렸다. */
    private fun insertWithDeadline(
        number: String,
        title: String,
        plusSeconds: Long,
    ): NoticeId = insert(number, title = title, deadlineAt = now.plusSeconds(plusSeconds))
}
