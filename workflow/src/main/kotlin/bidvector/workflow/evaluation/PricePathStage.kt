package bidvector.workflow.evaluation

import bidvector.decision.MlUnavailableReason
import bidvector.decision.ProvenancePolicyData
import bidvector.procurement.Notice
import bidvector.procurement.ResolvedBaseAmount
import bidvector.sharedkernel.EffectiveDatedPolicy
import bidvector.sharedkernel.Resolution
import bidvector.workflow.event.CorrelationId
import bidvector.workflow.prediction.BidPredictionOutcome
import bidvector.workflow.prediction.BidPredictionPort
import bidvector.workflow.prediction.CallBudget
import bidvector.workflow.prediction.UnmeasurableReason
import bidvector.workflow.strategy.Clock
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * 가격 경로 단계의 결말(M16/16C D-16C-4) — **다섯이고 다섯뿐이다**.
 *
 * `OpportunityAnalysis` 는 이 다섯 중 셋을 사다리 입력에서 **같은 값으로 접는다**(예측 미가용 ·
 * 측정 불가 · 기초금액 부재가 모두 `ScoreFact.Absent`). 사다리에는 그것이 맞다 — 점수가 없다는
 * 사실 하나만 필요하다. 기록에는 틀리다: 「서빙이 측정 불가라고 답했다」와 「서빙에 닿지 못했다」는
 * 다음 마일스톤이 재려는 바로 그 차이다. 그래서 접기 **전**의 사실에 이름을 준다.
 *
 * **이 타입에서 [MlAnalysisOutcome] 으로 가는 변환 함수가 없다**(설계 검토 우회 ⓐ). 판정으로
 * 가는 번역은 `OpportunityAnalysis.predictionFacts` 한 자리이고 그 자리는 `private` 이다 —
 * shadow 쪽에서 이 값을 판정에 실을 길이 타입에 없다.
 */
sealed interface PricePathOutcome {
    /** `notice.baseAmount` 가 없다 — 표본 조회도 예측도 **하지 않는다**(D-4B6B-4). */
    data object BaseAmountAbsent : PricePathOutcome

    /**
     * 표본 공급 자체가 실패했다(D-4B7-9). 사유를 꺼내 다시 싣지 않고 **공급 값을 그대로** 나른다
     * — 꺼내 담으면 `absentPairForUnavailableSupply` 가 받을 값을 이 자리에서 다시 지어야 하고,
     * 그 재조립이 「사유를 그대로 옮긴다」는 D-4B7-9 가 깨질 수 있는 자리가 된다.
     */
    data class SamplesUnavailable(
        val supply: CompetitionSampleSupply.Unavailable,
    ) : PricePathOutcome

    /**
     * 어댑터가 답을 얻지 못했다(transport·breaker·application 실패).
     *
     * [tally] 가 **nullable 인 유일한 결말**이다 — 정책 해소가 실패한 판(`ContractViolation`)은
     * 표본 조회를 **하지도 않았다**. 그 판을 별도 결말로 두지 않는 이유는 출하 경로가 같은
     * 사유·같은 종류의 답을 내기 때문이고(`resolvePolicies` 실패 → `Unavailable(ContractViolation)`),
     * 그래서 「세지 못한 표본」과 「0 건」을 가르는 것은 이 `null` 하나다.
     */
    data class PredictionUnavailable(
        val reason: MlUnavailableReason,
        val tally: SampleTally?,
    ) : PricePathOutcome

    /** 성공한 호출의 정직한 「측정 불가」 답 — [PredictionUnavailable] 과 **다른 축**이다(ADR 0010 D-3). */
    data class Unmeasurable(
        val reason: UnmeasurableReason,
        val tally: SampleTally,
    ) : PricePathOutcome

    /**
     * 예측이 왔다. [baseAmount] 를 함께 나르는 이유는 소비자가 `notice.baseAmount` 를 **다시
     * 읽지 않게** 하는 것이다 — 이 결말에 이른 이상 그 값은 있으나, 다시 읽는 자리는 `!!` 나
     * 둘째 분기를 낳고 그 분기는 「없는데 예측됐다」는 불가능한 상태를 표현 가능하게 만든다.
     */
    data class Predicted(
        val predicted: BidPredictionOutcome.Predicted,
        val baseAmount: ResolvedBaseAmount,
        val tally: SampleTally,
    ) : PricePathOutcome
}

/**
 * 예측 요청에 실린 표본의 계수(M16/16C D-16C-4) — **서빙을 부른 세 결말이 함께 드는 축**이다.
 * 「표본이 공급되는가」는 이 slice 가 기록하려는 세 질문의 첫째이고(계약 「무엇을 닫는가」), 그
 * 답은 예측이 성공했을 때만 필요한 것이 아니다 — 「측정 불가」가 돌아온 판에서 표본이 몇 건이었나가
 * 바로 그 사유를 설명한다.
 *
 * [excludedTotal] 은 [excluded] 에서 **파생**한다 — 두 칸으로 두면 합이 어긋날 자리가 생긴다.
 */
data class SampleTally(
    val count: Int,
    val excluded: Map<SampleExclusionReason, Int>,
) {
    init {
        require(count >= 0) { "SampleTally.count 는 0 이상이어야 한다: $count" }
    }

    val excludedTotal: Int get() = excluded.values.sum()
}

/**
 * 가격 경로가 읽는 정책 **둘**(M16/16C) — `ResolvedPolicies` 다섯 중 이 단계가 실제로 쓰는 것이다.
 * 나머지 셋(derivation · priority · floorTrust)은 예측 **응답 뒤의 파생**이 쓴다. 다섯을 통째로
 * 넘기면 shadow 가 쓰지 않는 정책의 해소 실패로 멈추게 되고, 그 멈춤은 가격 경로의 사실이 아니다.
 */
internal data class PricePathPolicies(
    val opportunity: OpportunityPolicyData,
    val provenance: Resolution.Resolved<ProvenancePolicyData>,
)

/**
 * 가격 경로 단계(M16/16C D-16C-2) — **표본 조회 → 예측 호출** 하나를 출하 경로와 shadow 가
 * 함께 쓰는 자리다. 사본을 만들지 않는 것이 요점이다(설계 검토 우회 ⓔ): 요청 조립이 갈리면
 * shadow 가 재는 것이 출하 경로가 아니게 된다.
 *
 * **이 타입이 쥐는 포트는 둘뿐이다.** 용량·작업량·프로필·감시·임베딩은 생성자에 없다 — 가격 경로가
 * 그것을 읽지 않는다는 사실을 KDoc 이 아니라 시그니처가 진다(D-16C-2, 부를 능력이 없다).
 *
 * 주 생성자는 `internal`(정책 둘을 test 가 교체할 수 있게, 4B-2 `OpportunityAnalysis` 선례).
 * 공개 경로는 보조 생성자(포트 둘 + [Clock])뿐이고 정책은 출하 정본([OPPORTUNITY_POLICY] ·
 * [SAMPLE_PROVENANCE_POLICY])으로 고정된다 — 밖에서 다른 창·다른 상한·다른 예산을 꽂을 수 없다.
 */
class PricePathStage internal constructor(
    private val samples: CompetitionSamplePort,
    private val prediction: BidPredictionPort,
    private val clock: Clock,
    private val opportunityPolicyTable: EffectiveDatedPolicy<OpportunityPolicyData>,
    private val provenancePolicyTable: EffectiveDatedPolicy<ProvenancePolicyData>,
) {
    constructor(
        samples: CompetitionSamplePort,
        prediction: BidPredictionPort,
        clock: Clock,
    ) : this(samples, prediction, clock, OPPORTUNITY_POLICY, SAMPLE_PROVENANCE_POLICY)

    /**
     * shadow 입구 — 판정 사슬을 지나지 않고 가격 경로만 부른다(D-16C-2). 정책은 **자기가**
     * 출하 정본에서 해소한다: `ResolvedPolicies`(그리고 그것을 만드는 `resolvePolicies`)가
     * `internal` 이라 다른 모듈은 해소된 정책을 지어 넘길 수 없다 — 해소 자리는 이 함수다.
     */
    suspend fun probe(
        notice: Notice,
        correlationId: CorrelationId,
    ): PricePathOutcome {
        val referenceDate = LocalDate.ofInstant(clock.now(), ZoneOffset.UTC)
        val policies =
            resolvePricePathPolicies(referenceDate)
                // 표본 조회를 **하지 않았다** — 계수가 0 이 아니라 `null` 이다.
                ?: return PricePathOutcome.PredictionUnavailable(MlUnavailableReason.ContractViolation, tally = null)
        return evaluate(notice, policies, correlationId)
    }

    /**
     * 출하 경로 입구 — `OpportunityAnalysis` 가 **이미 해소한** 정책을 그대로 넘긴다(한 `analyze`
     * 호출에 해소는 한 번이라는 성질을 깨지 않는다). `internal` 이라 `adapters`·`app` 에서 부를 수
     * 없다 — 그쪽의 입구는 [probe] 하나다.
     */
    internal suspend fun evaluate(
        notice: Notice,
        policies: PricePathPolicies,
        correlationId: CorrelationId,
    ): PricePathOutcome {
        val resolvedBaseAmount = notice.baseAmount ?: return PricePathOutcome.BaseAmountAbsent
        return when (val supply = supplyFor(notice, policies.opportunity)) {
            is CompetitionSampleSupply.Unavailable -> {
                PricePathOutcome.SamplesUnavailable(supply)
            }

            is CompetitionSampleSupply.Supplied -> {
                callPrediction(resolvedBaseAmount, notice, policies, correlationId, supply)
            }
        }
    }

    private suspend fun callPrediction(
        resolvedBaseAmount: ResolvedBaseAmount,
        notice: Notice,
        policies: PricePathPolicies,
        correlationId: CorrelationId,
        supply: CompetitionSampleSupply.Supplied,
    ): PricePathOutcome {
        val request = predictionRequestFor(resolvedBaseAmount, notice, policies, correlationId, supply.samples)
        val budget = CallBudget(policies.opportunity.predictionBudget)
        // 세 결말이 **같은 계수**를 든다 — 요청에 실린 표본이 몇 건이었는지는 답의 종류와 무관한
        // 사실이고, 「측정 불가」 판에서 특히 그 수가 사유를 설명한다.
        val tally = SampleTally(supply.samples.size, supply.excluded)
        return when (val outcome = prediction.predict(request, budget)) {
            is BidPredictionOutcome.Unavailable -> {
                PricePathOutcome.PredictionUnavailable(outcome.reason, tally)
            }

            is BidPredictionOutcome.Unmeasurable -> {
                PricePathOutcome.Unmeasurable(outcome.reason, tally)
            }

            is BidPredictionOutcome.Predicted -> {
                PricePathOutcome.Predicted(outcome, resolvedBaseAmount, tally)
            }
        }
    }

    /**
     * (D-4B7-3·9) — 대상 공고에 공종이 없으면 조회 자체를 하지 않고 표본 0건으로 접는다(값을
     * 지어내지 않는다 — 조회 축[CompetitionSampleQuery.categoryCode]이 필수라 지을 값이 없다).
     * 공종이 있으면 port 로 넘긴다 — 자격 판정은 port 구현(어댑터)이 `SampleEligibility` 를 불러
     * 진다(D-4B7-4).
     */
    private fun supplyFor(
        notice: Notice,
        opportunity: OpportunityPolicyData,
    ): CompetitionSampleSupply {
        val categoryCode =
            notice.businessCategory?.code
                ?: return CompetitionSampleSupply.Supplied(samples = emptyList(), excluded = emptyMap())
        val query =
            CompetitionSampleQuery(
                categoryCode = categoryCode,
                excludeNoticeId = notice.id,
                asOf = clock.now(),
                windowDays = opportunity.sampleWindowDays,
                limit = opportunity.maxSamples,
            )
        return samples.samplesFor(query)
    }

    private fun resolvePricePathPolicies(referenceDate: LocalDate): PricePathPolicies? {
        val opportunity = opportunityPolicyTable.resolve(referenceDate)
        val provenance = provenancePolicyTable.resolve(referenceDate)
        return if (opportunity is Resolution.Resolved && provenance is Resolution.Resolved) {
            PricePathPolicies(opportunity.value, provenance)
        } else {
            null
        }
    }
}
