package bidvector.adapters.ml

import bidvector.decision.MlUnavailableReason
import bidvector.sharedkernel.BaseAmount
import bidvector.sharedkernel.export
import bidvector.workflow.evaluation.MlShadowRecord
import bidvector.workflow.evaluation.MlShadowRecordPort
import bidvector.workflow.evaluation.PricePathOutcome
import bidvector.workflow.evaluation.SampleTally
import bidvector.workflow.prediction.BidPredictionOutcome
import bidvector.workflow.prediction.IntervalSource
import bidvector.workflow.prediction.ReleaseKind
import bidvector.workflow.prediction.UnmeasurableReason
import java.math.BigDecimal
import java.sql.PreparedStatement
import java.sql.Types
import java.util.concurrent.atomic.AtomicInteger
import javax.sql.DataSource

/**
 * shadow 기록 저장소(M16/16C D-16C-4) — **추가 전용 INSERT 하나**다.
 *
 * `adapters.persistence` 의 `ConnectionSource` 를 쓰지 않는다: `MlAdapterDependencyTest` 가 이
 * 패키지의 참조를 `procurement`·`decision`·`sharedkernel`·`workflow`·`adapters.ml` 로 좁게
 * 막는다(`JdbcCompetitionSampleSource` 가 같은 경계를 적는다). 문장이 하나뿐이라 명시 트랜잭션이
 * 필요 없고, SQL 도 `Sql.kt`(persistence)가 아니라 이 파일에 둔다 — 공유하면 그 참조 자체가
 * 게이트에 걸린다(중복이 아니라 경계가 강제한 위치다).
 *
 * **멱등이다**(r1 cr A-L4) — `ON CONFLICT … DO NOTHING`. 주 키가 「한 run · 한 계정 · 한 공고에
 * 한 행」을 말하므로 같은 자리의 둘째 쓰기는 **첫 행을 남기고 조용히 지나간다**. 앞 판은 평범한
 * INSERT 라 그 둘째가 `SQLException` → 호출자의 `recordFailed` 로만 남았고, 그러면 **멱등이라고
 * 적은 표가 중복 평가에서 행을 잃는다**(러너는 오늘 후보를 한 번만 돌아 닿지 않는 자리였다).
 * 「첫 답을 남긴다」를 고른 이유: 같은 run·같은 공고의 가격 경로는 같은 입력을 지나므로 둘째 답이
 * 첫 답과 다를 이유가 없고, 다르다면 그것은 기록의 문제가 아니라 러너의 문제다.
 *
 * **예외를 접지 않는다.** 쓰기 실패를 값으로 바꾸는 자리는 호출자(`ShadowRecordingMlAnalysis`)이고
 * 그쪽이 계수로 옮긴다(D-16C-5). 이 class 가 접으면 「조용히 사라지지 않게」가 깨진다 — 포트가
 * `Unit` 을 내므로 접힌 실패는 어디에도 남지 않는다.
 */
class JdbcMlShadowRecordStore(
    private val dataSource: DataSource,
) : MlShadowRecordPort {
    /**
     * `DO NOTHING` 이 **버린** 쓰기의 수(r2 vr R2-F4 · cr A2-L1). 「조용히 지나간다」는 멱등의
     * 성질이지만 **아무 데도 남지 않으면** run 끝 줄의 결말 계수와 표의 행 수가 조용히 어긋난다 —
     * D-16C-5 의 「다만 조용히 사라지지 않게」가 닿는 자리다.
     *
     * **왜 port 의 반환으로 올리지 않는가**: [MlShadowRecordPort] 가 `Unit` 을 내는 것이 우회 ⓐ 의
     * 구조적 차단이다(기록 결과가 판정으로 흐를 자리가 **타입에 없다**). 반환을 만들면 그 차단이
     * 「아무도 쓰지 않는다」라는 검사 의존 성질로 약해진다 — r1 이 그 부류의 처방을 걷은 라운드다.
     * 그래서 수는 **읽기 전용 접근자**로만 나가고, 손잡이가 그것을 끝 줄 계수에 합친다.
     */
    private val dropped = AtomicInteger(0)

    override fun record(record: MlShadowRecord) {
        dataSource.connection.use { connection ->
            connection.prepareStatement(INSERT_SHADOW_RECORD).use { statement ->
                statement.bindKeys(record)
                statement.bindOutcome(record.outcome)
                statement.setLong(ELAPSED_MILLIS, record.elapsed.toMillis())
                // `DO NOTHING` 이 걸리면 영향 행이 0 이다 — 예외가 아니라 이 수가 그 사실을 든다.
                if (statement.executeUpdate() == 0) {
                    dropped.incrementAndGet()
                }
            }
        }
    }

    /** 버린 쓰기의 누적 수 — 손잡이가 끝 줄로 나른다. */
    fun droppedDuplicates(): Int = dropped.get()
}

private fun PreparedStatement.bindKeys(record: MlShadowRecord) {
    setString(RUN_ID, record.runId.value)
    setLong(ACCOUNT_ID, record.account.value)
    setString(NOTICE_NUMBER, record.noticeId.number.value)
    setString(NOTICE_ROUND, record.noticeId.round.value)
    setString(CORRELATION_ID, record.correlationId.value)
}

/**
 * 결말 하나를 칸으로 옮긴다 — **소진 `when`** 이라 [PricePathOutcome] 에 가지가 늘면 이 함수가
 * 컴파일되지 않는다. 그 성질이 V31 의 `outcome` CHECK 어휘와 이 매핑을 묶는다: 가지를 늘리면
 * 여기서 컴파일이 멈추고, 어휘를 늘리지 않으면 쓰기가 거부된다(두 층이 서로를 잡는다).
 */
private fun PreparedStatement.bindOutcome(outcome: PricePathOutcome) {
    when (outcome) {
        is PricePathOutcome.Predicted -> {
            setString(OUTCOME, "PREDICTED")
            setNull(REASON, Types.VARCHAR)
            bindTally(outcome.tally)
            bindPrediction(outcome.predicted)
            // 그 율이 걸린 금액(r1 cr B-M1) — 결말이 나르는 값이고 새 조회가 없다.
            bindBaseAmount(outcome.baseAmount.amount)
        }

        is PricePathOutcome.Unmeasurable -> {
            setString(OUTCOME, "UNMEASURABLE")
            setString(REASON, outcome.reason.columnValue())
            bindTally(outcome.tally)
            bindNoPrediction()
        }

        is PricePathOutcome.PredictionUnavailable -> {
            setString(OUTCOME, "UNAVAILABLE")
            setString(REASON, outcome.reason.columnValue())
            bindTally(outcome.tally)
            bindNoPrediction()
        }

        is PricePathOutcome.SamplesUnavailable -> {
            setString(OUTCOME, "SAMPLES_UNAVAILABLE")
            setString(REASON, outcome.supply.reason.columnValue())
            bindTally(null)
            bindNoPrediction()
        }

        PricePathOutcome.BaseAmountAbsent -> {
            setString(OUTCOME, "BASE_AMOUNT_ABSENT")
            setNull(REASON, Types.VARCHAR)
            bindTally(null)
            bindNoPrediction()
        }
    }
}

/** `null` 은 「조회를 하지 않았다」이고 0 은 「조회했고 0 건이었다」다 — V31 의 두 칸이 그 둘을 가른다. */
private fun PreparedStatement.bindTally(tally: SampleTally?) {
    if (tally == null) {
        setNull(SAMPLE_COUNT, Types.INTEGER)
        setNull(EXCLUDED_TOTAL, Types.INTEGER)
    } else {
        setInt(SAMPLE_COUNT, tally.count)
        setInt(EXCLUDED_TOTAL, tally.excludedTotal)
    }
}

private fun PreparedStatement.bindPrediction(predicted: BidPredictionOutcome.Predicted) {
    setBigDecimal(RATE_CONSERVATIVE, predicted.candidates.conservative.fraction)
    setBigDecimal(RATE_BASE, predicted.candidates.base.fraction)
    setBigDecimal(RATE_AGGRESSIVE, predicted.candidates.aggressive.fraction)
    setBigDecimal(FITNESS, predicted.fitness.score)
    setInt(UNCERTAINTY_SAMPLE_SIZE, predicted.uncertainty.sampleSize)
    setBigDecimal(UNCERTAINTY_DISPERSION, predicted.uncertainty.dispersion)
    setBigDecimal(UNCERTAINTY_ESTIMATE_MARGIN, predicted.uncertainty.estimateMargin)
    setString(UNCERTAINTY_INTERVAL_SOURCE, predicted.uncertainty.intervalSource.columnValue())
    setString(RELEASE_ID, predicted.release.releaseId)
    setString(RELEASE_ARTIFACT_CHECKSUM, predicted.release.artifactChecksum)
    setString(RELEASE_FEATURE_SCHEMA_VERSION, predicted.release.featureSchemaVersion)
    setString(RELEASE_CODE_VERSION, predicted.release.codeVersion)
    setString(RELEASE_DATASET_ID, predicted.release.datasetId)
    setString(RELEASE_KIND, predicted.release.kind.columnValue())
}

/**
 * 예측에 쓴 기초금액(r1 cr B-M1) — 금액·통화·과세를 **함께** 적는다. 금액만 적으면 그 수의 basis 가
 * 행 밖에 있어 16F 가 해석할 수 없다(V1 `notice` 의 세 칸 관례와 같은 이유).
 */
private fun PreparedStatement.bindBaseAmount(amount: BaseAmount) {
    // `shared-kernel` 이 `won` 을 `internal` 로 닫아 다른 모듈은 **export 경로로만** 값을 읽는다
    // (`NoticeRow` 의 같은 관례) — 그 경로가 단위·basis 를 함께 내므로 수만 떼어 쓰는 길이 없다.
    val record = amount.export()
    setBigDecimal(BASE_AMOUNT_WON, BigDecimal.valueOf(record.won))
    setString(BASE_AMOUNT_CURRENCY, record.currency.name)
    setString(BASE_AMOUNT_VAT, record.vatTreatment.name)
}

/** 예측이 없으면 값 칸 **전부** NULL 이다 — V31 의 짝 ② 가 같은 사실을 표 층에서 강제한다. */
private fun PreparedStatement.bindNoPrediction() {
    setNull(RATE_CONSERVATIVE, Types.NUMERIC)
    setNull(RATE_BASE, Types.NUMERIC)
    setNull(RATE_AGGRESSIVE, Types.NUMERIC)
    setNull(FITNESS, Types.NUMERIC)
    setNull(UNCERTAINTY_SAMPLE_SIZE, Types.INTEGER)
    setNull(UNCERTAINTY_DISPERSION, Types.NUMERIC)
    setNull(UNCERTAINTY_ESTIMATE_MARGIN, Types.NUMERIC)
    setNull(UNCERTAINTY_INTERVAL_SOURCE, Types.VARCHAR)
    setNull(RELEASE_ID, Types.VARCHAR)
    setNull(RELEASE_ARTIFACT_CHECKSUM, Types.VARCHAR)
    setNull(RELEASE_FEATURE_SCHEMA_VERSION, Types.VARCHAR)
    setNull(RELEASE_CODE_VERSION, Types.VARCHAR)
    setNull(RELEASE_DATASET_ID, Types.VARCHAR)
    setNull(RELEASE_KIND, Types.VARCHAR)
    setNull(BASE_AMOUNT_WON, Types.NUMERIC)
    setNull(BASE_AMOUNT_CURRENCY, Types.VARCHAR)
    setNull(BASE_AMOUNT_VAT, Types.VARCHAR)
}

/**
 * 사유 어휘 — `.name` 을 쓰지 않는다. 그 표기는 Kotlin 이름의 꼴(CamelCase)을 그대로 DB 에 흘리고,
 * 그러면 **이름을 고치는 리팩터가 조용히 저장 형식을 바꾼다**. 명시 `when` 은 소진이라 가지가 늘면
 * 컴파일이 멈춘다.
 */
private fun MlUnavailableReason.columnValue(): String =
    when (this) {
        MlUnavailableReason.ScoreNotProvided -> "SCORE_NOT_PROVIDED"
        MlUnavailableReason.DeadlineExceeded -> "DEADLINE_EXCEEDED"
        MlUnavailableReason.CircuitOpen -> "CIRCUIT_OPEN"
        MlUnavailableReason.RetryBudgetExhausted -> "RETRY_BUDGET_EXHAUSTED"
        MlUnavailableReason.TransportFailed -> "TRANSPORT_FAILED"
        MlUnavailableReason.ModelNotReady -> "MODEL_NOT_READY"
        MlUnavailableReason.ReleaseMismatch -> "RELEASE_MISMATCH"
        MlUnavailableReason.ContractViolation -> "CONTRACT_VIOLATION"
        MlUnavailableReason.UnsupportedSchema -> "UNSUPPORTED_SCHEMA"
        MlUnavailableReason.UnsupportedRelease -> "UNSUPPORTED_RELEASE"
        MlUnavailableReason.InvalidRequest -> "INVALID_REQUEST"
    }

private fun UnmeasurableReason.columnValue(): String =
    when (this) {
        UnmeasurableReason.InsufficientSamples -> "INSUFFICIENT_SAMPLES"
        UnmeasurableReason.UntrainedSegment -> "UNTRAINED_SEGMENT"
        UnmeasurableReason.FeatureAbsent -> "FEATURE_ABSENT"
    }

private fun IntervalSource.columnValue(): String =
    when (this) {
        IntervalSource.CrossValidationResidual -> "CROSS_VALIDATION_RESIDUAL"
        IntervalSource.TimeHoldoutResidual -> "TIME_HOLDOUT_RESIDUAL"
        IntervalSource.PosteriorPredictive -> "POSTERIOR_PREDICTIVE"
    }

private fun ReleaseKind.columnValue(): String =
    when (this) {
        ReleaseKind.Artifact -> "ARTIFACT"
        ReleaseKind.Derived -> "DERIVED"
    }

/**
 * 열 순서는 아래 상수가 정본이다 — 숫자를 본문에 흩으면 한 칸을 끼울 때 뒤의 모든 바인딩이 조용히
 * 한 칸씩 밀린다(그 어긋남은 타입이 같은 이웃 칸끼리는 예외도 내지 않는다).
 */
private const val RUN_ID = 1
private const val ACCOUNT_ID = 2
private const val NOTICE_NUMBER = 3
private const val NOTICE_ROUND = 4
private const val CORRELATION_ID = 5
private const val OUTCOME = 6
private const val REASON = 7
private const val SAMPLE_COUNT = 8
private const val EXCLUDED_TOTAL = 9
private const val RATE_CONSERVATIVE = 10
private const val RATE_BASE = 11
private const val RATE_AGGRESSIVE = 12
private const val FITNESS = 13
private const val UNCERTAINTY_SAMPLE_SIZE = 14
private const val UNCERTAINTY_DISPERSION = 15
private const val UNCERTAINTY_ESTIMATE_MARGIN = 16
private const val UNCERTAINTY_INTERVAL_SOURCE = 17
private const val BASE_AMOUNT_WON = 18
private const val BASE_AMOUNT_CURRENCY = 19
private const val BASE_AMOUNT_VAT = 20
private const val RELEASE_ID = 21
private const val RELEASE_ARTIFACT_CHECKSUM = 22
private const val RELEASE_FEATURE_SCHEMA_VERSION = 23
private const val RELEASE_CODE_VERSION = 24
private const val RELEASE_DATASET_ID = 25
private const val RELEASE_KIND = 26
private const val ELAPSED_MILLIS = 27

private val INSERT_SHADOW_RECORD =
    """
    INSERT INTO ml_shadow_prediction (
        run_id, account_id, notice_number, notice_round, correlation_id,
        outcome, reason, sample_count, excluded_total,
        rate_conservative, rate_base, rate_aggressive, fitness,
        uncertainty_sample_size, uncertainty_dispersion, uncertainty_estimate_margin,
        uncertainty_interval_source,
        base_amount_won, base_amount_currency, base_amount_vat,
        release_id, release_artifact_checksum, release_feature_schema_version,
        release_code_version, release_dataset_id, release_kind,
        elapsed_millis
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT (run_id, account_id, notice_number, notice_round) DO NOTHING
    """.trimIndent()
