package bidvector.workflow.evaluation

import bidvector.decision.MlUnavailableReason
import bidvector.procurement.BusinessCategory
import bidvector.procurement.CategoryCode
import bidvector.procurement.Notice
import bidvector.sharedkernel.BaseAmount
import bidvector.sharedkernel.BaseAmountProvenance
import bidvector.sharedkernel.Currency
import bidvector.sharedkernel.Provenance
import bidvector.sharedkernel.Rate
import bidvector.sharedkernel.VatTreatment
import bidvector.workflow.event.CorrelationId
import bidvector.workflow.prediction.BidPredictionOutcome
import bidvector.workflow.prediction.CallBudget
import bidvector.workflow.prediction.CompetitionSample
import bidvector.workflow.prediction.UnmeasurableReason
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate

/**
 * 가격 경로 단계(M16/16C D-16C-2) — 표본 조회 → 예측 호출 **하나**를 출하 경로와 shadow 가 함께
 * 쓴다. 이 test 가 잠그는 것은 셋이다.
 *
 * ① **결말 다섯이 각자 다른 값이다**(D-16C-4). 출하 경로는 그중 셋을 같은 값으로 접는다
 * (`Unmeasurable`·`Unavailable`·표본 공급 불가가 전부 `ScoreFact.Absent`) — 사다리에는 그것이
 * 맞지만 기록에는 틀리다. 이 타입이 접기 **전**의 사실을 낸다.
 *
 * ② **사본이 아니다**(설계 검토 우회 ⓔ). `probe`(shadow 입구)와 `analyze`(출하 경로)가 조립하는
 * 예측 요청이 **trace 축을 빼면 같은 값**임을 잰다 — 요청 조립이 갈리면 shadow 가 재는 것이
 * 출하 경로가 아니게 된다. 두 경로가 같은 함수를 지난다는 주장을 **값으로** 확인하는 자리다.
 *
 * ③ **용량·작업량·프로필·감시·임베딩을 부르지 않는다**(D-16C-2). 이 타입의 생성자에 그 포트가
 * 아예 없다 — 부를 능력이 없다는 사실은 시그니처가 진다. 여기서는 그 대신 **예측 응답까지만**
 * 내는 것(파생 성분이 결과에 없다)을 타입으로 확인한다.
 */
class PricePathStageTest {
    private val category = BusinessCategory(CategoryCode.of("A01"), null)

    /**
     * (D-4B6B-4 · `PricePathOutcome.BaseAmountAbsent` KDoc) — **조회 호출이 0 이다.** 결말만 재면
     * 조회를 기초금액 확인 **앞**으로 옮기는 변이가 초록이다(r1 vr F7 의 M5a 실측). shadow 는 모든
     * 후보를 probe 하므로 그 회귀는 기초금액 없는 후보마다 DB 조회를 하나씩 더한다.
     *
     * **공고에 업종이 있어야 이 test 가 그 변이를 잡는다**(r2 vr R2-F2). 업종이 없으면 조회가 업종
     * 부재로 먼저 빠져서, 순서를 바꾼 변이에서도 호출이 0 이다 — r1 의 수정은 그래서 공허했다.
     * 아래 통제군(`noticeWithCategory`)과 **업종은 같고 기초금액만 다르다**: 그 한 축이 결말을 가른다.
     */
    @Test
    fun `기초금액이 없으면 표본 조회도 예측도 하지 않는다 — 호출 0`() {
        val samples = FakeCompetitionSamplePort()
        val prediction = FakeBidPredictionPort { predicted() }

        val outcome = probe(samples, prediction, notice = testNotice(businessCategory = category))

        outcome shouldBe PricePathOutcome.BaseAmountAbsent
        // 두 축을 **호출 수**로 잰다(목록이 비었다는 것보다 좁은 주장이다 — 호출 자체가 없다).
        samples.queriesSeen.size shouldBe 0
        prediction.callCount shouldBe 0
    }

    /**
     * 비공허성 — 같은 fake 로 **조회가 일어나는** 판을 함께 잰다. 위 「0」이 「fake 가 셈을 못
     * 한다」와 구별되지 않으면 그 단언은 아무것도 말하지 않는다. 위 test 와 **업종은 같고 기초금액만
     * 다르다** — 그래서 둘의 차이가 그 한 축에서만 온다(r2 vr R2-F2).
     */
    @Test
    fun `업종이 있고 기초금액이 있으면 조회가 한 번 일어난다 — 위 0 의 통제군`() {
        val samples = FakeCompetitionSamplePort()
        val prediction = FakeBidPredictionPort { predicted() }

        probe(samples, prediction, notice = noticeWithCategory())

        samples.queriesSeen.size shouldBe 1
        prediction.callCount shouldBe 1
    }

    @Test
    fun `표본 공급 불가는 그 사유를 그대로 내고 예측을 시도하지 않는다`() {
        val unavailable = CompetitionSampleSupply.Unavailable(MlUnavailableReason.TransportFailed)
        val samples = FakeCompetitionSamplePort { unavailable }
        val prediction = FakeBidPredictionPort { predicted() }

        val outcome = probe(samples, prediction, notice = noticeWithCategory())

        outcome shouldBe PricePathOutcome.SamplesUnavailable(unavailable)
        prediction.callCount shouldBe 0
    }

    @Test
    fun `예측 미가용은 그 사유를 그대로 낸다`() {
        val prediction =
            FakeBidPredictionPort { BidPredictionOutcome.Unavailable(MlUnavailableReason.CircuitOpen) }

        val outcome = probe(FakeCompetitionSamplePort(), prediction, notice = noticeWithCategory())

        outcome shouldBe PricePathOutcome.PredictionUnavailable(MlUnavailableReason.CircuitOpen, emptyTally())
    }

    /**
     * **출하 경로가 접는 자리**다 — `OpportunityAnalysis` 는 이 답을 `ScoreNotProvided` 로 옮겨
     * 사유를 버린다(`PredictionFacts.absentPair`). 기록에는 그 사유가 산출이므로 접지 않는다.
     */
    @Test
    fun `측정 불가는 그 사유를 그대로 낸다 — 미가용으로 접지 않는다`() {
        val prediction =
            FakeBidPredictionPort { BidPredictionOutcome.Unmeasurable(UnmeasurableReason.InsufficientSamples) }

        val outcome = probe(FakeCompetitionSamplePort(), prediction, notice = noticeWithCategory())

        outcome shouldBe PricePathOutcome.Unmeasurable(UnmeasurableReason.InsufficientSamples, emptyTally())
    }

    @Test
    fun `예측됨은 응답과 함께 쓴 기초금액·표본 수·제외 합을 낸다`() {
        val excluded = mapOf(SampleExclusionReason.RANK_ONE_RATE_MISSING to 3)
        val supplied = competitionSamples(count = 2)
        val samples =
            FakeCompetitionSamplePort {
                CompetitionSampleSupply.Supplied(samples = supplied, excluded = excluded)
            }
        val response = predicted()
        val notice = noticeWithCategory()

        val outcome = probe(samples, FakeBidPredictionPort { response }, notice)

        outcome shouldBe
            PricePathOutcome.Predicted(
                response,
                baseAmount = requireNotNull(notice.baseAmount),
                tally = SampleTally(count = 2, excluded = excluded),
            )
    }

    /** (D-4B7-3 보존) — 공종이 없으면 조회 축을 지어내지 않고 **표본 0 건으로** 예측을 시도한다. */
    @Test
    fun `공종이 없으면 조회하지 않고 표본 0 건으로 예측한다`() {
        val samples = FakeCompetitionSamplePort()
        val prediction = FakeBidPredictionPort { predicted() }
        val notice = testNoticeWithMoney()

        val outcome = probe(samples, prediction, notice)

        samples.queriesSeen.shouldBeEmpty()
        prediction.requestsSeen
            .single()
            .competitionSamples
            .shouldBeEmpty()
        outcome shouldBe
            PricePathOutcome.Predicted(
                predicted(),
                baseAmount = requireNotNull(notice.baseAmount),
                tally = emptyTally(),
            )
    }

    /** `probe` 는 출하 정책 정본을 해소한다 — test 가 값을 꽂지 않는다(조회 창·상한·예산이 그 값이다). */
    @Test
    fun `probe 의 조회 축과 예산은 출하 정책 정본에서 온다`() {
        val samples = FakeCompetitionSamplePort()
        val prediction = FakeBidPredictionPort { predicted() }
        val shipped = OPPORTUNITY_POLICY.entries.single().second

        probe(samples, prediction, notice = noticeWithCategory())

        val query = samples.queriesSeen.single()
        query.windowDays shouldBe shipped.sampleWindowDays
        query.limit shouldBe shipped.maxSamples
        query.asOf shouldBe NOW
        prediction.budgetsSeen.single() shouldBe CallBudget(shipped.predictionBudget)
    }

    /**
     * **우회 ⓔ 의 증인** — 요청 조립의 사본이 생기면 이 단언이 깨진다. 두 경로가 같은 공고·같은
     * 표본 공급을 받으면 `correlationId`(trace 축)만 다른 **같은 요청**을 보낸다.
     */
    @Test
    fun `probe 와 출하 경로가 조립하는 예측 요청은 trace 축을 빼면 같다`() {
        val notice = noticeWithCategory()
        val shadowPrediction = FakeBidPredictionPort { predicted() }
        val shippedPrediction = FakeBidPredictionPort { predicted() }

        probe(FakeCompetitionSamplePort(), shadowPrediction, notice)
        analyzeNotice(
            analysis(prediction = shippedPrediction, samples = FakeCompetitionSamplePort()),
            notice,
        )

        val shadowRequest = shadowPrediction.requestsSeen.single()
        val shippedRequest = shippedPrediction.requestsSeen.single()
        shadowRequest.copy(correlationId = shippedRequest.correlationId) shouldBe shippedRequest
    }

    private fun noticeWithCategory() = testNoticeWithMoney(businessCategory = category)

    /** 표본 0 건 · 제외 0 건 — fake 공급의 기본값과 같은 계수다(두 자리에 적지 않는다). */
    private fun emptyTally() = SampleTally(count = 0, excluded = emptyMap())

    private fun competitionSamples(count: Int): List<CompetitionSample> =
        (1..count).map { index ->
            CompetitionSample(
                observedBidRate = Rate.ofFraction(BigDecimal("0.9")),
                baseAmount =
                    BaseAmount(
                        1_000_000L * index,
                        Currency.KRW,
                        VatTreatment.UNKNOWN,
                        Provenance.Undeclared,
                    ),
                baseAmountProvenanceLabel = BaseAmountProvenance.Clean,
                openedOn = LocalDate.of(2026, 1, 1),
            )
        }

    private fun probe(
        samples: FakeCompetitionSamplePort,
        prediction: FakeBidPredictionPort,
        notice: Notice,
    ): PricePathOutcome =
        runBlocking {
            PricePathStage(samples, prediction, FixedClock()).probe(notice, CorrelationId("corr-shadow"))
        }
}
