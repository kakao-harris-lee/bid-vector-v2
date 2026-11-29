package bidvector.adapters.ml

import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.decision.MlUnavailableReason
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.ResolvedBaseAmount
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.Currency
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.Provenance
import bidvector.sharedkernel.Rate
import bidvector.sharedkernel.VatTreatment
import bidvector.workflow.evaluation.CompetitionSampleSupply
import bidvector.workflow.evaluation.MlShadowRecord
import bidvector.workflow.evaluation.MlShadowRunId
import bidvector.workflow.evaluation.PricePathOutcome
import bidvector.workflow.evaluation.SampleExclusionReason
import bidvector.workflow.evaluation.SampleTally
import bidvector.workflow.event.CorrelationId
import bidvector.workflow.prediction.BidPredictionOutcome
import bidvector.workflow.prediction.BidRateCandidates
import bidvector.workflow.prediction.IntervalSource
import bidvector.workflow.prediction.ModelReleaseRef
import bidvector.workflow.prediction.PredictionDiagnostics
import bidvector.workflow.prediction.PriceFitness
import bidvector.workflow.prediction.SegmentSupport
import bidvector.workflow.prediction.Uncertainty
import bidvector.workflow.prediction.UnmeasurableReason
import bidvector.workflow.prediction.Weight
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.sql.SQLException
import java.time.Duration

/**
 * shadow 기록 저장소(M16/16C D-16C-4) — V31 의 표와 어댑터 매핑이 **서로를 잡는지**를 재는 자리다.
 *
 * 축 넷.
 *  ① 결말 다섯이 각자 한 행이고 칸이 기대와 같다 — 특히 `PREDICTED` 가 아닌 행은 값 칸이 **전부**
 *    NULL 이다(V31 의 짝 ②가 그것을 표 층에서 강제하고, 이 test 는 어댑터가 실제로 그렇게 쓰는지를 잰다).
 *  ② **어휘 등식** — DB 의 CHECK 어휘와 Kotlin 매퍼가 내는 문자열 집합이 같다. 한쪽만 늘리는 편집이
 *    둘 다 잡힌다: 가지를 늘리면 매퍼의 소진 `when` 이 컴파일을 멈추고, 어휘를 늘리지 않으면 쓰기가
 *    거부되며, 이 등식을 갱신하지 않으면 집합이 어긋나 붉는다.
 *  ③ **추가 전용** — 앱 역할에 UPDATE 권한이 없고, 소유자 연결로도 트리거가 거부한다(두 겹).
 *  ④ **적재 시각을 앱이 지정할 수 없다** — INSERT 권한이 열 단위이고 `created_at` 이 그 집합 밖이다.
 *    그 열을 지정할 수 있으면 먼 미래로 적어 보존 cutoff 를 영영 지나지 않는 행을 만들 수 있다.
 *
 * 표 비우기는 기반 하네스가 `account` 를 `TRUNCATE … CASCADE` 할 때 함께 한다(이 표가 그 계정을
 * FK 로 참조한다) — 기반 클래스의 목록을 건드리지 않는다.
 */
class JdbcMlShadowRecordStoreTest : PersistenceTestSupport() {
    @Test
    fun `예측됨 결말은 값 칸 전부를 적는다`() {
        val account = testAccount()
        store().record(recordOf(account, predictedOutcome(), elapsedMillis = 37))

        val row = singleRow()
        row["outcome"] shouldBe "PREDICTED"
        row["reason"] shouldBe null
        row["sample_count"] shouldBe 4
        row["excluded_total"] shouldBe 3
        (row["rate_base"] as BigDecimal).compareTo(BigDecimal("0.85")) shouldBe 0
        (row["fitness"] as BigDecimal).compareTo(BigDecimal("0.70")) shouldBe 0
        row["uncertainty_sample_size"] shouldBe 10
        row["uncertainty_interval_source"] shouldBe "CROSS_VALIDATION_RESIDUAL"
        row["release_id"] shouldBe "release-shadow"
        // r1 cr B-M1 — 그 율이 걸린 금액. 금액만이 아니라 **basis 셋**이 함께 있어야 해석된다.
        (row["base_amount_won"] as BigDecimal).compareTo(BigDecimal("1000000000")) shouldBe 0
        row["base_amount_currency"] shouldBe "KRW"
        row["base_amount_vat"] shouldBe "EXCLUSIVE"
        row["release_kind"] shouldBe "ARTIFACT"
        row["elapsed_millis"] shouldBe 37L
        // 값 자체는 축이 아니다 — **서버가 찍었다**는 것만 잰다(앱은 이 열을 지정할 수 없다).
        (row["created_at"] != null) shouldBe true
    }

    @Test
    fun `예측됨이 아닌 결말은 값 칸이 전부 NULL 이다`() {
        val account = testAccount()
        store().record(
            recordOf(account, PricePathOutcome.Unmeasurable(UnmeasurableReason.InsufficientSamples, tally())),
        )

        val row = singleRow()
        row["outcome"] shouldBe "UNMEASURABLE"
        row["reason"] shouldBe "INSUFFICIENT_SAMPLES"
        // 조회는 **했다** — 0 이 아니라 4 다(NULL 과 0 과 N 이 서로 다른 뜻이다).
        row["sample_count"] shouldBe 4
        VALUE_COLUMNS.forEach { column -> row[column] shouldBe null }
    }

    /** 표본 조회 자체가 실패한 판 — 계수는 0 이 아니라 **NULL** 이다(「세지 못했다」). */
    @Test
    fun `표본 공급 불가는 계수를 NULL 로 적는다`() {
        val account = testAccount()
        val supply = CompetitionSampleSupply.Unavailable(MlUnavailableReason.TransportFailed)
        store().record(recordOf(account, PricePathOutcome.SamplesUnavailable(supply)))

        val row = singleRow()
        row["outcome"] shouldBe "SAMPLES_UNAVAILABLE"
        row["reason"] shouldBe "TRANSPORT_FAILED"
        row["sample_count"] shouldBe null
        row["excluded_total"] shouldBe null
    }

    @Test
    fun `기초금액 부재는 사유도 계수도 없다`() {
        val account = testAccount()
        store().record(recordOf(account, PricePathOutcome.BaseAmountAbsent))

        val row = singleRow()
        row["outcome"] shouldBe "BASE_AMOUNT_ABSENT"
        row["reason"] shouldBe null
        row["sample_count"] shouldBe null
    }

    /**
     * 축 ② — **두 열 비교**다. 왼쪽은 DB 의 CHECK 어휘, 오른쪽은 Kotlin 매퍼가 실제로 낸 값
     * 전수다. 매퍼를 통과시키지 않고 손으로 적은 목록끼리 견주면 「매퍼가 그 값을 낸다」는
     * 주장이 비어 있게 된다 — 그래서 사유 열넷을 **전부 저장해** 오른쪽 열을 만든다.
     */
    @Test
    fun `사유 어휘는 DB CHECK 와 매퍼가 내는 값 집합이 같다`() {
        val account = testAccount()
        ALL_UNAVAILABLE_REASONS.forEachIndexed { index, reason ->
            store().record(
                recordOf(account, PricePathOutcome.PredictionUnavailable(reason, tally()), number = reasonKey(index)),
            )
        }
        ALL_UNMEASURABLE_REASONS.forEachIndexed { index, reason ->
            store().record(
                recordOf(
                    account,
                    PricePathOutcome.Unmeasurable(reason, tally()),
                    number = reasonKey(ALL_UNAVAILABLE_REASONS.size + index),
                ),
            )
        }

        val stored = queryColumn("SELECT DISTINCT reason FROM ml_shadow_prediction").toSet()
        stored shouldBe checkVocabulary("reason")
    }

    /** 같은 꼴로 결말 어휘도 잰다 — 다섯을 전부 저장해 오른쪽 열을 만든다. */
    @Test
    fun `결말 어휘는 DB CHECK 와 매퍼가 내는 값 집합이 같다`() {
        val account = testAccount()
        allOutcomes().forEachIndexed { index, outcome ->
            store().record(recordOf(account, outcome, number = reasonKey(index)))
        }

        val stored = queryColumn("SELECT DISTINCT outcome FROM ml_shadow_prediction").toSet()
        stored shouldBe checkVocabulary("outcome")
    }

    /**
     * **새 어휘 둘도 같은 등식을 받는다**(r2 cr B2-M1). 매퍼가 이 두 칸만 `.name` 을 쓰는데
     * (persistence 관례 — V1 `notice` 의 세 칸과 같은 꼴) 소진 `when` 이 없으므로 **enum 이 늘거나
     * 이름이 바뀌는 날 컴파일이 멈추지 않는다**. 그때 CHECK 가 쓰기를 거부하고 래퍼가 접어 그 행만
     * 조용히 사라진다. 이 두 줄이 그 공백을 메운다 — 컴파일 대신 **test 가** 결정을 강제한다.
     *
     * 왼쪽은 enum 전수이고 오른쪽은 DB 의 CHECK 어휘다. 저장을 지나지 않는 이유: 이 두 칸은
     * `PREDICTED` 행에서만 채워지고 열거 전수를 한 run 에 저장할 수 없다(짝 CHECK 가 막는다).
     */
    @Test
    fun `기초금액 통화 어휘는 DB CHECK 와 enum 전수가 같다`() {
        Currency.entries.map { it.name }.toSet() shouldBe checkVocabulary("base_amount_currency")
    }

    @Test
    fun `기초금액 과세 어휘는 DB CHECK 와 enum 전수가 같다`() {
        VatTreatment.entries.map { it.name }.toSet() shouldBe checkVocabulary("base_amount_vat")
    }

    /**
     * **멱등이다**(r1 cr A-L4) — 같은 (run, 계정, 공고)의 둘째 쓰기는 **첫 행을 남기고** 조용히
     * 지나간다(`ON CONFLICT … DO NOTHING`). 앞 판은 평범한 INSERT 라 그 둘째가 예외가 되어 호출자의
     * `recordFailed` 로만 남았다 — 「멱등」이라고 적은 표가 중복 평가에서 행을 잃는 자리였다.
     */
    @Test
    fun `같은 키의 둘째 쓰기는 행을 늘리지 않고 첫 답을 남긴다`() {
        val account = testAccount()
        store().record(recordOf(account, predictedOutcome(), elapsedMillis = 11))
        store().record(recordOf(account, PricePathOutcome.BaseAmountAbsent, elapsedMillis = 22))

        val row = singleRow()
        // 첫 답이 남는다 — 둘째가 덮지 않는다.
        row["outcome"] shouldBe "PREDICTED"
        row["elapsed_millis"] shouldBe 11L
    }

    /**
     * **버린 쓰기가 계수에 남는다**(r2 vr R2-F4 · cr A2-L1). 위 test 는 「행이 늘지 않는다」만
     * 재는데, 그것만으로는 **아무 데도 남지 않는** 쓰기와 구별되지 않는다 — 결말 계수는 올랐고
     * 행은 없는 상태가 조용히 성립한다. 이 수가 그 차이를 든다.
     *
     * 저장소 **하나**를 쓴다(계수가 인스턴스에 산다 — 위 test 처럼 매번 `store()` 를 새로 지으면
     * 그 수가 0 으로 돌아간다. 출하 경로는 조립이 한 벌을 쥐므로 그쪽이 실제 꼴이다).
     */
    @Test
    fun `DO NOTHING 이 버린 쓰기가 계수로 남는다`() {
        val account = testAccount()
        val store = store()

        store.droppedDuplicates() shouldBe 0
        store.record(recordOf(account, predictedOutcome()))
        // 첫 쓰기는 버려지지 않는다 — 이 줄이 「언제나 1」과 가른다(음성 대조).
        store.droppedDuplicates() shouldBe 0
        store.record(recordOf(account, PricePathOutcome.BaseAmountAbsent))
        store.droppedDuplicates() shouldBe 1

        // 다른 키의 쓰기는 다시 0 쪽이다 — 수가 모든 쓰기를 세는 것이 아니다.
        store.record(recordOf(account, predictedOutcome(), number = "20260101999"))
        store.droppedDuplicates() shouldBe 1
    }

    @Test
    fun `앱 역할은 적은 행을 고치거나 지울 수 없다`() {
        val account = testAccount()
        store().record(recordOf(account, predictedOutcome()))

        appConnection().use { connection ->
            connection.createStatement().use { statement ->
                shouldThrow<SQLException> {
                    statement.executeUpdate("UPDATE ml_shadow_prediction SET outcome = 'UNAVAILABLE'")
                }
            }
        }
        appConnection().use { connection ->
            connection.createStatement().use { statement ->
                shouldThrow<SQLException> { statement.executeUpdate("DELETE FROM ml_shadow_prediction") }
            }
        }
    }

    /** 둘째 겹 — 권한을 가진 소유자 연결로도 UPDATE 는 트리거가 거부한다(V3 의 `reject_mutation`). */
    @Test
    fun `소유자 연결의 UPDATE 도 트리거가 거부한다`() {
        val account = testAccount()
        store().record(recordOf(account, predictedOutcome()))

        dataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                shouldThrow<SQLException> {
                    statement.executeUpdate("UPDATE ml_shadow_prediction SET elapsed_millis = 0")
                }
            }
        }
    }

    /** 축 ④ — INSERT 가 열 단위이고 `created_at` 이 그 집합 **밖**이다. */
    @Test
    fun `앱 역할의 INSERT 열 집합에 적재 시각이 없다`() {
        val insertable =
            queryColumn(
                "SELECT column_name FROM information_schema.column_privileges " +
                    "WHERE table_name = 'ml_shadow_prediction' AND privilege_type = 'INSERT' " +
                    "AND grantee = 'bidvector_app'",
            ).toSet()

        insertable.contains("created_at") shouldBe false
        insertable.contains("outcome") shouldBe true
    }

    private fun store() = JdbcMlShadowRecordStore(dataSource())

    private fun recordOf(
        account: AccountId,
        outcome: PricePathOutcome,
        number: String = "20260101001",
        elapsedMillis: Long = 5,
    ) = MlShadowRecord(
        runId = MlShadowRunId("run-shadow-1"),
        account = account,
        noticeId = NoticeId(NoticeNumber.of(number), NoticeRound.of("000")),
        correlationId = CorrelationId("corr-$number"),
        outcome = outcome,
        elapsed = Duration.ofMillis(elapsedMillis),
    )

    private fun singleRow(): Map<String, Any?> {
        val rows =
            query("SELECT * FROM ml_shadow_prediction") { result ->
                val meta = result.metaData
                (1..meta.columnCount).associate { index -> meta.getColumnName(index) to result.getObject(index) }
            }
        rows.size shouldBe 1
        return rows.single()
    }

    private fun queryColumn(sql: String): List<String> = query(sql) { result -> result.getString(1) }.filterNotNull()

    private fun <T> query(
        sql: String,
        read: (java.sql.ResultSet) -> T,
    ): List<T> {
        val values = mutableListOf<T>()
        dataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(sql).use { result ->
                    while (result.next()) values += read(result)
                }
            }
        }
        return values
    }

    /**
     * 그 열의 어휘 CHECK 에서 인용 문자열을 뽑는다 — 목록을 test 에 베껴 적지 않는다(베끼면 DB 의
     * 어휘가 줄어도 이 등식이 그것을 보지 못한다).
     *
     * **고르는 술어는 「정의 문면에 그 열 이름이 있다」가 아니다**(첫 판이 그렇게 했고 틀렸다 —
     * 실측: 짝 CHECK(결말 ↔ 사유)가 두 어휘를 **함께** 들어 양쪽 집합이 서로의 값으로 오염됐다).
     * 술어는 **그 제약이 참조하는 열이 정확히 하나이고 그 열이 대상**이다 — 어휘 CHECK 는 단일
     * 열이고 짝 CHECK 는 둘 이상이라 구조로 갈린다. 하나만 잡히는지도 함께 단언한다(둘이 잡히면
     * 어느 것을 읽었는지가 순서에 달린다).
     */
    private fun checkVocabulary(column: String): Set<String> {
        val definitions =
            queryColumn(
                "SELECT pg_get_constraintdef(c.oid) FROM pg_constraint c " +
                    "WHERE c.conrelid = 'ml_shadow_prediction'::regclass AND c.contype = 'c' " +
                    "AND cardinality(c.conkey) = 1 " +
                    "AND (SELECT a.attname FROM pg_attribute a " +
                    "     WHERE a.attrelid = c.conrelid AND a.attnum = c.conkey[1]) = '$column'",
            )
        definitions.size shouldBe 1
        return QUOTED.findAll(definitions.single()).map { match -> match.groupValues[1] }.toSet()
    }

    private companion object {
        val QUOTED = Regex("'([A-Z_]+)'")

        /** 값 칸 전수 — 비-`PREDICTED` 행에서 전부 NULL 이어야 한다. */
        val VALUE_COLUMNS =
            listOf(
                "rate_conservative",
                "rate_base",
                "rate_aggressive",
                "fitness",
                "uncertainty_sample_size",
                "uncertainty_dispersion",
                "uncertainty_estimate_margin",
                "uncertainty_interval_source",
                "release_id",
                "release_artifact_checksum",
                "release_feature_schema_version",
                "release_code_version",
                "release_dataset_id",
                "release_kind",
                "base_amount_won",
                "base_amount_currency",
                "base_amount_vat",
            )

        val ALL_UNAVAILABLE_REASONS =
            listOf(
                MlUnavailableReason.ScoreNotProvided,
                MlUnavailableReason.DeadlineExceeded,
                MlUnavailableReason.CircuitOpen,
                MlUnavailableReason.RetryBudgetExhausted,
                MlUnavailableReason.TransportFailed,
                MlUnavailableReason.ModelNotReady,
                MlUnavailableReason.ReleaseMismatch,
                MlUnavailableReason.ContractViolation,
                MlUnavailableReason.UnsupportedSchema,
                MlUnavailableReason.UnsupportedRelease,
                MlUnavailableReason.InvalidRequest,
            )

        val ALL_UNMEASURABLE_REASONS =
            listOf(
                UnmeasurableReason.InsufficientSamples,
                UnmeasurableReason.UntrainedSegment,
                UnmeasurableReason.FeatureAbsent,
            )

        fun reasonKey(index: Int): String = "20260101%03d".format(index + 1)

        fun tally() = SampleTally(count = 4, excluded = mapOf(SampleExclusionReason.RANK_ONE_RATE_MISSING to 3))

        fun allOutcomes(): List<PricePathOutcome> =
            listOf(
                predictedOutcome(),
                PricePathOutcome.Unmeasurable(UnmeasurableReason.InsufficientSamples, tally()),
                PricePathOutcome.PredictionUnavailable(MlUnavailableReason.CircuitOpen, tally()),
                PricePathOutcome.SamplesUnavailable(
                    CompetitionSampleSupply.Unavailable(MlUnavailableReason.TransportFailed),
                ),
                PricePathOutcome.BaseAmountAbsent,
            )

        fun predictedOutcome(): PricePathOutcome.Predicted =
            PricePathOutcome.Predicted(
                predicted =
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
                                segmentSupport = SegmentSupport.Direct,
                                shrinkageWeight = Weight(BigDecimal("0.1000")),
                                excludedObservations = 2,
                                agencySampleCount = 15,
                                agencySampleBelowThreshold = false,
                            ),
                    ),
                baseAmount =
                    ResolvedBaseAmount.Direct.of(
                        1_000_000_000L,
                        Currency.KRW,
                        VatTreatment.EXCLUSIVE,
                        Provenance.Published(NoticeRound.of("000")),
                    ),
                tally = tally(),
            )
    }
}
