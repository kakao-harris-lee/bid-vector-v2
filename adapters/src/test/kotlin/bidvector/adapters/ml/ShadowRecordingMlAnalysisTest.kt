package bidvector.adapters.ml

import bidvector.decision.MlUnavailableReason
import bidvector.procurement.BusinessCategory
import bidvector.procurement.CategoryCode
import bidvector.procurement.Notice
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.ResolvedBaseAmount
import bidvector.procurement.SourceEndpoint
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.Currency
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.Provenance
import bidvector.sharedkernel.Rate
import bidvector.sharedkernel.VatTreatment
import bidvector.workflow.evaluation.CompetitionSamplePort
import bidvector.workflow.evaluation.CompetitionSampleQuery
import bidvector.workflow.evaluation.CompetitionSampleSupply
import bidvector.workflow.evaluation.MlAnalysisOutcome
import bidvector.workflow.evaluation.MlShadowRecord
import bidvector.workflow.evaluation.MlShadowRecordPort
import bidvector.workflow.evaluation.PricePathOutcome
import bidvector.workflow.evaluation.PricePathStage
import bidvector.workflow.event.CorrelationId
import bidvector.workflow.prediction.BidPredictionOutcome
import bidvector.workflow.prediction.BidPredictionPort
import bidvector.workflow.prediction.BidPredictionRequest
import bidvector.workflow.prediction.BidRateCandidates
import bidvector.workflow.prediction.CallBudget
import bidvector.workflow.prediction.IntervalSource
import bidvector.workflow.prediction.ModelReleaseRef
import bidvector.workflow.prediction.PredictionDiagnostics
import bidvector.workflow.prediction.PriceFitness
import bidvector.workflow.prediction.Uncertainty
import bidvector.workflow.prediction.UnmeasurableReason
import bidvector.workflow.strategy.Clock
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.sql.SQLException
import java.time.Duration
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import bidvector.workflow.prediction.SegmentSupport as DomainSegmentSupport
import bidvector.workflow.prediction.Weight as DomainWeight

/**
 * shadow 래퍼(M16/16C D-16C-1·5) — **판정은 바이트로 같다**를 값 등식으로 잠그는 자리다.
 *
 * 증인의 축은 셋이다. ① 어떤 결말에서도 반환이 `UnavailableMlAnalysis` 의 것과 **같은 값**이다
 * (성공 · 미가용 · 측정 불가 · 표본 불가 · 기초금액 부재 다섯 전부). ② shadow 가 **던지는** 판과
 * **기록이 실패하는** 판에서도 같다. ③ 취소만은 접지 않고 다시 던진다(우회 ⓒ — 판정 경로의 취소
 * 전파 계약).
 *
 * **왜 `UnavailableMlAnalysis` 와 견주는가**: 「같다」의 기준을 리터럴로 적으면 그 리터럴이 자리
 * 지킴의 값과 갈리는 날 이 test 는 **틀린 것을 지킨다**. 기준은 자리지킴 자신의 답이어야 한다.
 */
class ShadowRecordingMlAnalysisTest {
    @Test
    fun `예측됨 결말에서도 반환은 자리지킴의 답과 같은 값이다`() {
        val records = RecordingShadowPort()
        val shadow = shadowOver(predictionOutcome = { predictedResponse() }, records = records)

        val returned = analyze(shadow)

        returned shouldBe analyze(UnavailableMlAnalysis())
        records.recorded
            .single()
            .outcome
            .shouldBeInstanceOf<PricePathOutcome.Predicted>()
    }

    /** 결말 다섯이 각자 한 행이다(D-16C-4) — 행 수와 결말 종류를 함께 센다. */
    @Test
    fun `결말 다섯이 각각 한 행으로 기록된다`() {
        val expected = ShadowCaseFixtures.cases()

        val recordedOutcomes =
            expected.map { case ->
                val records = RecordingShadowPort()
                val shadow =
                    shadowOver(
                        predictionOutcome = case.prediction,
                        supply = case.supply,
                        records = records,
                    )
                analyze(shadow, case.notice) shouldBe analyze(UnavailableMlAnalysis(), case.notice)
                records.recorded.single().outcome
            }

        recordedOutcomes.map { it::class } shouldBe expected.map { it.outcomeType }
    }

    @Test
    fun `shadow 가 던져도 반환은 같고 그 사실이 계수에 남는다`() {
        val records = RecordingShadowPort()
        val shadow =
            shadowOver(
                predictionOutcome = { predictedResponse() },
                supply = { throw SQLException("표본 조회가 터졌다") },
                records = records,
            )

        analyze(shadow) shouldBe analyze(UnavailableMlAnalysis())

        records.recorded.shouldBeEmpty()
        shadow.counts().attempted shouldBe 1
        shadow.counts().probeFailed shouldBe 1
    }

    @Test
    fun `기록이 실패해도 반환은 같고 그 사실이 계수에 남는다`() {
        val failing = MlShadowRecordPort { throw SQLException("기록 쓰기가 터졌다") }
        val shadow = shadowOver(predictionOutcome = { predictedResponse() }, records = failing)

        analyze(shadow) shouldBe analyze(UnavailableMlAnalysis())

        shadow.counts().predicted shouldBe 1
        shadow.counts().recordFailed shouldBe 1
    }

    /** 우회 ⓒ — 취소는 그 밖의 예외와 **다르다**. 접으면 판정 경로의 취소 전파가 끊긴다. */
    @Test
    fun `취소는 접지 않고 그대로 전파한다`() {
        val shadow =
            shadowOver(
                predictionOutcome = { throw CancellationException("run 이 취소됐다") },
                records = RecordingShadowPort(),
            )

        shouldThrow<CancellationException> { analyze(shadow) }
    }

    @Test
    fun `계수는 시도·결말별·소요 합을 센다`() {
        val records = RecordingShadowPort()
        val shadow = shadowOver(predictionOutcome = { predictedResponse() }, records = records, stepMillis = 7L)

        analyze(shadow)
        analyze(shadow, noticeWithCategory("20260101002"))

        val counts = shadow.counts()
        counts.attempted shouldBe 2
        counts.predicted shouldBe 2
        counts.elapsedMillisTotal shouldBe 14L
        records.recorded.map { it.elapsed } shouldBe listOf(Duration.ofMillis(7), Duration.ofMillis(7))
    }

    /** 한 래퍼가 적는 행은 전부 같은 run 축을 든다 — 「어느 run 이 적었는가」가 16F 의 묶음 축이다. */
    @Test
    fun `같은 래퍼가 적은 행은 같은 run 축을 든다`() {
        val records = RecordingShadowPort()
        val shadow = shadowOver(predictionOutcome = { predictedResponse() }, records = records)

        analyze(shadow)
        analyze(shadow, noticeWithCategory("20260101003"))

        records.recorded
            .map { it.runId }
            .distinct()
            .size shouldBe 1
    }

    private fun analyze(
        port: bidvector.workflow.evaluation.MlAnalysisPort,
        notice: Notice = noticeWithCategory(),
    ): MlAnalysisOutcome = runBlocking { port.analyze(ACCOUNT, notice, CorrelationId("corr-1")) }

    private fun shadowOver(
        predictionOutcome: (BidPredictionRequest) -> BidPredictionOutcome,
        supply: (CompetitionSampleQuery) -> CompetitionSampleSupply = {
            CompetitionSampleSupply.Supplied(samples = emptyList(), excluded = emptyMap())
        },
        records: MlShadowRecordPort,
        stepMillis: Long = 0L,
    ): ShadowRecordingMlAnalysis {
        // **시계를 둘로 둔다.** 래퍼의 소요는 그것이 **스스로 읽은 두 시각의 차**여야 한다 — 한
        // 인스턴스를 공유하면 단계 안쪽의 읽기 횟수(기준일 · 조회 asOf)가 그 차에 섞이고, 그
        // 횟수가 바뀌는 리팩터가 이 단언을 흔든다(실측: 7 을 기대한 자리에서 21 이 나왔다).
        // 출하 조립은 같은 빈 하나를 넘긴다 — 그래도 차의 정의는 같다.
        val stage = PricePathStage(FakeSamples(supply), FakePrediction(predictionOutcome), FixedShadowClock)
        return ShadowRecordingMlAnalysis(stage, records, SteppingClock(stepMillis))
    }

    private class FakeSamples(
        private val supply: (CompetitionSampleQuery) -> CompetitionSampleSupply,
    ) : CompetitionSamplePort {
        override fun samplesFor(query: CompetitionSampleQuery): CompetitionSampleSupply = supply(query)
    }

    private class FakePrediction(
        private val outcome: (BidPredictionRequest) -> BidPredictionOutcome,
    ) : BidPredictionPort {
        override suspend fun predict(
            request: BidPredictionRequest,
            budget: CallBudget,
        ): BidPredictionOutcome = outcome(request)
    }

    /**
     * 읽을 때마다 [stepMillis] 만큼 나아가는 시계 — 소요 계수를 **고정값으로** 잰다(실 경과에
     * 기대면 느린 호스트에서 흔들린다). `stepMillis = 0` 이면 소요는 0 이고 그 자체가 결말·행
     * 축을 재는 test 의 잡음을 없앤다.
     */
    private class SteppingClock(
        private val stepMillis: Long,
    ) : Clock {
        private var current = START

        override fun now(): Instant {
            val answer = current
            current = current.plusMillis(stepMillis)
            return answer
        }
    }

    /** 가격 경로 단계의 시계 — 이 test 의 축이 아니다(기준일 해소와 조회 `asOf` 만 쓴다). */
    private object FixedShadowClock : Clock {
        override fun now(): Instant = START
    }

    private class RecordingShadowPort : MlShadowRecordPort {
        val recorded = mutableListOf<MlShadowRecord>()

        override fun record(record: MlShadowRecord) {
            recorded += record
        }
    }

    /** 결말 다섯의 입력 — 표(열거)로 두어 가지가 늘면 행을 더해야 한다는 것이 눈에 보인다. */
    private data class ShadowCase(
        val outcomeType: kotlin.reflect.KClass<out PricePathOutcome>,
        val notice: Notice,
        val prediction: (BidPredictionRequest) -> BidPredictionOutcome,
        val supply: (CompetitionSampleQuery) -> CompetitionSampleSupply = {
            CompetitionSampleSupply.Supplied(samples = emptyList(), excluded = emptyMap())
        },
    )

    private object ShadowCaseFixtures {
        fun cases(): List<ShadowCase> =
            listOf(
                ShadowCase(
                    PricePathOutcome.Predicted::class,
                    noticeWithCategory("20260101011"),
                    { predictedResponse() },
                ),
                ShadowCase(
                    PricePathOutcome.Unmeasurable::class,
                    noticeWithCategory("20260101012"),
                    { BidPredictionOutcome.Unmeasurable(UnmeasurableReason.InsufficientSamples) },
                ),
                ShadowCase(
                    PricePathOutcome.PredictionUnavailable::class,
                    noticeWithCategory("20260101013"),
                    { BidPredictionOutcome.Unavailable(MlUnavailableReason.CircuitOpen) },
                ),
                ShadowCase(
                    PricePathOutcome.SamplesUnavailable::class,
                    noticeWithCategory("20260101014"),
                    { predictedResponse() },
                    { CompetitionSampleSupply.Unavailable(MlUnavailableReason.TransportFailed) },
                ),
                ShadowCase(
                    PricePathOutcome.BaseAmountAbsent::class,
                    noticeWithoutMoney("20260101015"),
                    { predictedResponse() },
                ),
            )
    }

    private companion object {
        val ACCOUNT = AccountId(1)
        val START: Instant = Instant.parse("2026-11-29T00:00:00Z")

        /**
         * **도메인** 예측 응답 — 이 파일 전용이다. 같은 패키지의 `testModelRelease`·
         * `testDiagnostics`(`MlTestFixtures.kt`)는 **proto** 타입을 짓는 매핑층 fixture 라
         * 이 자리에 쓸 수 없다(이름을 가리지 않도록 접두를 다르게 둔다).
         */
        fun predictedResponse(): BidPredictionOutcome.Predicted =
            BidPredictionOutcome.Predicted(
                candidates =
                    BidRateCandidates(
                        conservative = Rate.ofFraction(BigDecimal("0.80")),
                        base = Rate.ofFraction(BigDecimal("0.85")),
                        aggressive = Rate.ofFraction(BigDecimal("0.90")),
                    ),
                fitness = PriceFitness(BigDecimal("0.70")),
                uncertainty =
                    Uncertainty(
                        sampleSize = 10,
                        dispersion = BigDecimal("0.05"),
                        estimateMargin = BigDecimal("0.02"),
                        intervalSource = IntervalSource.CrossValidationResidual,
                    ),
                release =
                    ModelReleaseRef(
                        releaseId = "release-shadow",
                        artifactChecksum = "sha256:shadow",
                        featureSchemaVersion = "award-rate-features-v2",
                        codeVersion = "code-shadow",
                        datasetId = "dataset-shadow",
                    ),
                diagnostics =
                    PredictionDiagnostics(
                        trainingRowCount = 120,
                        segmentSupport = DomainSegmentSupport.Direct,
                        shrinkageWeight = DomainWeight(BigDecimal("0.1000")),
                        excludedObservations = 2,
                        agencySampleCount = 15,
                        agencySampleBelowThreshold = false,
                    ),
            )

        fun noticeWithCategory(number: String = "20260101001"): Notice =
            testShadowNotice(number, withMoney = true, withCategory = true)

        fun noticeWithoutMoney(number: String): Notice =
            testShadowNotice(number, withMoney = false, withCategory = true)

        private fun testShadowNotice(
            number: String,
            withMoney: Boolean,
            withCategory: Boolean,
        ): Notice {
            val round = NoticeRound.of("000")
            val observation =
                RawNoticeObservation.of(
                    mapOf(RawKey("bidNtceNo") to number, RawKey("bidNtceOrd") to "000"),
                    SourceEndpoint.NOTICE_LIST,
                    START,
                )
            return Notice.collected(
                NoticeCollected(
                    id = NoticeId(NoticeNumber.of(number), round),
                    businessCategory =
                        if (withCategory) BusinessCategory(CategoryCode.of("A01"), null) else null,
                    baseAmount =
                        if (withMoney) {
                            ResolvedBaseAmount.Direct.of(
                                1_000_000_000L,
                                Currency.KRW,
                                VatTreatment.EXCLUSIVE,
                                Provenance.Published(round),
                            )
                        } else {
                            null
                        },
                    estimatedAmount = null,
                    allocatedBudget = null,
                    floorRate = null,
                    deadlineAt = START.plusSeconds(86_400),
                    openingScheduledAt = null,
                    raw = observation,
                ),
            )
        }
    }
}
