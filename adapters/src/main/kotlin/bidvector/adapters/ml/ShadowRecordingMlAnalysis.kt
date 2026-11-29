package bidvector.adapters.ml

import bidvector.procurement.Notice
import bidvector.sharedkernel.AccountId
import bidvector.workflow.evaluation.MlAnalysisOutcome
import bidvector.workflow.evaluation.MlAnalysisPort
import bidvector.workflow.evaluation.MlShadowRecord
import bidvector.workflow.evaluation.MlShadowRecordPort
import bidvector.workflow.evaluation.MlShadowRunId
import bidvector.workflow.evaluation.PricePathOutcome
import bidvector.workflow.evaluation.PricePathStage
import bidvector.workflow.event.CorrelationId
import bidvector.workflow.strategy.Clock
import java.time.Duration
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.cancellation.CancellationException

/**
 * shadow 계수(M16/16C D-16C-5) — run 의 끝 줄이 읽는다. 「조용히 사라지지 않게」가 이 타입의
 * 존재 이유다: 기록 쓰기가 전부 실패해도, 서빙이 전부 죽어 있어도 run 은 성공으로 끝나므로
 * (판정을 막지 않는 것이 D-16C-1 이다) **계수만이 그 사실을 말한다**.
 *
 * [probeFailed] 는 가격 경로가 **던진** 횟수다 — 결말 다섯과 다른 축이다(결말은 값으로 돌아온
 * 답이고 이것은 답이 없는 경우다). [recordFailed] 는 결말은 있었으나 행을 쓰지 못한 횟수다.
 */
data class MlShadowCounts(
    val attempted: Int = 0,
    val predicted: Int = 0,
    val unmeasurable: Int = 0,
    val unavailable: Int = 0,
    val samplesUnavailable: Int = 0,
    val baseAmountAbsent: Int = 0,
    val probeFailed: Int = 0,
    val recordFailed: Int = 0,
    /**
     * `ON CONFLICT … DO NOTHING` 이 **버린** 쓰기의 수(r2 vr R2-F4 · cr A2-L1). 결말 계수에는
     * 더해졌지만 행이 늘지 않은 횟수다 — 이 칸이 없으면 끝 줄의 계수 합과 표의 행 수가 **조용히**
     * 어긋난다. 이 칸을 채우는 것은 래퍼가 아니라 **손잡이**다(저장소가 아는 사실이고, port 의
     * 반환으로 올리면 우회 ⓐ 의 구조적 차단이 약해진다 — `JdbcMlShadowRecordStore.dropped` KDoc).
     */
    val recordDuplicate: Int = 0,
    val elapsedMillisTotal: Long = 0,
)

/**
 * **판정에 닿지 않는** ML 분석 port(M16/16C D-16C-1) — 가격 경로를 한 번 부르고 기록한 뒤
 * **안쪽의 결과를 그대로** 낸다.
 *
 * ## 왜 안쪽을 인자로 받지 않는가 (설계 검토 우회 ⓑ, 값 획득 축)
 *
 * 안쪽은 이 타입 안에서 [UnavailableMlAnalysis] 로 **고정**이다. 생성자로 받으면 「shadow 를
 * 켠다」가 「아무 분석이나 판정 경로에 꽂는다」와 같은 행위가 되고, 그 교체는 설정 한 줄로
 * 일어난다. 받지 않으면 그 길이 **타입에 없다** — 이 class 를 쓰는 어떤 배선도 판정이 보는 답을
 * 바꿀 수 없다. 그 사실의 증인은 `ShadowRecordingMlAnalysisTest` 의 값 등식이다: 반환이 언제나
 * `UnavailableMlAnalysis` 자신의 답과 같다(리터럴이 아니라 **그 타입의 답**과 견준다).
 *
 * ## 무엇이 반환에 닿지 못하는가 (우회 ⓐ)
 *
 * [PricePathOutcome] → [MlAnalysisOutcome] 변환 함수가 이 모듈에도, 그 타입 옆에도 없다.
 * [MlShadowRecordPort] 는 `Unit` 을 내므로 기록 결과도 흐를 자리가 없다. 그래서 shadow 의 어떤
 * 결말(성공·미가용·예외·시간 초과·기록 실패)도 반환값·알림 요청·후보 결과에 닿지 않는다.
 *
 * ## 취소 (우회 ⓒ)
 *
 * `CancellationException` 은 **접지 않고 다시 던진다** — 판정 경로의 취소 전파 계약
 * (ADR 0010 D-2)은 shadow 가 끼었다고 달라지지 않는다. 그 밖의 예외만 계수로 접는다.
 *
 * ## 왜 `internal` 인가
 *
 * 조립 근(app)은 이 타입의 **이름을 적을 수 없다** — `MlShadowHandle` 이 포트 타입으로 내준다.
 * 그래서 app 이 참조할 수 있는 [MlAnalysisPort] 구현 집합이 shadow 가 켜져도 지금과 같고,
 * 의존 게이트의 「꺼짐의 집합」이 문면 그대로 남는다(D-16C-3). test 는 같은 모듈이라 직접 짓는다.
 *
 * ## run 과 breaker
 *
 * [runId] 는 **생성 시점에** 정해진다 — 평가 커밋은 일회 러너이고 이 빈은 그 조건부 배선 안에만
 * 서므로 인스턴스 수명이 run 수명이다. 같은 성질이 회로 차단기에도 쓰인다: 예측 gateway 인스턴스
 * 하나를 run 전체가 공유하므로 서빙이 죽어 회로가 열리면 **그 run 의 나머지는 부르지 않고**
 * 미가용으로 적힌다(D-16C-5) — run 단위 상한을 따로 두지 않는 이유다.
 */
internal class ShadowRecordingMlAnalysis(
    private val pricePath: PricePathStage,
    private val records: MlShadowRecordPort,
    private val clock: Clock,
) : MlAnalysisPort {
    private val inner = UnavailableMlAnalysis()
    private val runId = MlShadowRunId(UUID.randomUUID().toString())

    /**
     * **원자 갱신**이다(r1 cr A-L1). 앞 판은 `@Volatile var` + `copy` 였고 순차성을 **다른 모듈**
     * (러너가 후보를 한 줄로 돈다)의 성질로 정당화했다. 그 성질은 이 파일 옆에서 강제되지 않으므로,
     * 언젠가 후보 순회를 팬아웃하면 증가가 조용히 사라진다 — 계수가 **작아지는** 방향이고 그것은
     * 이 타입의 존재 이유(「조용히 사라지지 않게」)의 반대다. 비용은 사실상 0 이다.
     */
    private val counts = AtomicReference(MlShadowCounts())

    /** run 의 끝 줄이 읽는 스냅숏 — 읽기 전용 값이라 밖에서 계수를 고칠 수 없다. */
    fun counts(): MlShadowCounts = counts.get()

    override suspend fun analyze(
        account: AccountId,
        notice: Notice,
        correlationId: CorrelationId,
    ): MlAnalysisOutcome {
        // **안쪽을 먼저 부른다** — 반환값이 shadow 보다 앞에서 확정되는 것이 D-16C-1 의 가장 짧은
        // 증거다(그 뒤의 어떤 일도 이 값에 닿지 못한다).
        val judged = inner.analyze(account, notice, correlationId)
        runShadow(account, notice, correlationId)
        return judged
    }

    /**
     * 예외를 전부 접는다(`CancellationException` 제외) — shadow 는 run 을 죽이지 않는다(D-16C-5).
     * `TooGenericExceptionCaught` 를 억제하는 이유가 그것이다: 어떤 예외가 올지 **열거할 수 없고**,
     * 열거하는 술어는 그 목록 밖의 예외로 판정 경로를 죽인다.
     */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun runShadow(
        account: AccountId,
        notice: Notice,
        correlationId: CorrelationId,
    ) {
        val startedAt = clock.now()
        val outcome =
            try {
                pricePath.probe(notice, correlationId)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (
                @Suppress("SwallowedException") failure: Exception,
            ) {
                counts.updateAndGet { it.copy(attempted = it.attempted + 1, probeFailed = it.probeFailed + 1) }
                return
            }
        val elapsed = Duration.between(startedAt, clock.now())
        counts.updateAndGet { it.noting(outcome, elapsed) }
        writeRecord(MlShadowRecord(runId, account, notice.id, correlationId, outcome, elapsed))
    }

    /** 기록 실패는 판정을 막지 않는다 — 계수에만 남는다(D-16C-5). */
    @Suppress("TooGenericExceptionCaught")
    private fun writeRecord(record: MlShadowRecord) {
        try {
            records.record(record)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (
            @Suppress("SwallowedException") failure: Exception,
        ) {
            counts.updateAndGet { it.copy(recordFailed = it.recordFailed + 1) }
        }
    }
}

/**
 * 결말 하나를 계수에 더한다 — **소진 `when`** 이라 [PricePathOutcome] 에 가지가 늘면 이 함수가
 * 컴파일되지 않는다(새 결말이 아무 칸에도 세어지지 않고 지나가는 길을 컴파일이 막는다).
 */
private fun MlShadowCounts.noting(
    outcome: PricePathOutcome,
    elapsed: Duration,
): MlShadowCounts {
    val counted =
        when (outcome) {
            is PricePathOutcome.Predicted -> copy(predicted = predicted + 1)
            is PricePathOutcome.Unmeasurable -> copy(unmeasurable = unmeasurable + 1)
            is PricePathOutcome.PredictionUnavailable -> copy(unavailable = unavailable + 1)
            is PricePathOutcome.SamplesUnavailable -> copy(samplesUnavailable = samplesUnavailable + 1)
            PricePathOutcome.BaseAmountAbsent -> copy(baseAmountAbsent = baseAmountAbsent + 1)
        }
    return counted.copy(
        attempted = counted.attempted + 1,
        elapsedMillisTotal = counted.elapsedMillisTotal + elapsed.toMillis(),
    )
}
