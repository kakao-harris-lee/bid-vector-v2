package bidvector.app.collection

import bidvector.adapters.evaluation.SampleGaugeCounter
import bidvector.workflow.evaluation.SampleGateThreshold
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 계기판 실행의 입력(M16/16B) — `bidvector.sample-gauge.mode=once` 일 때만 바인딩된다.
 * **기본값을 두지 않는다**: 둘 다 실행자(래퍼)가 매번 정한다.
 */
@ConfigurationProperties(prefix = "bidvector.sample-gauge")
data class SampleGaugeProperties(
    /**
     * 관문 문턱의 원천 — 래퍼가 반입 트리의 `ml-engine/policy/strategy-backtest-v2.yaml` 을 일회
     * 컨테이너에 `:ro` 로 걸고 그 자리를 넘긴다. 기본값을 두면 그 기본값이 **둘째 문턱**이 된다.
     */
    val backtestPolicyFile: String,
    /**
     * 키 커서가 한 번에 받는 행 수 — 환경 값이라 래퍼가 정한다(`tools/prod-sample-gauge.sh` 의 상수).
     * 0 은 「전 행을 당긴다」는 뜻이라 어댑터가 거부한다.
     */
    val fetchSize: Int,
)

/**
 * 표본 충족 계기판 러너(M16/16B) — canonical 두 표를 **읽기만** 한다. 쓰기 0 · 마이그레이션 0 ·
 * 외부 호출 0(조달청도 ML 서빙도 부르지 않는다) · 실행 상태 디렉터리도 쓰지 않는다(수집 원장을 읽을
 * 이유가 없다). 그래서 형제 러너의 잠금 모양을 쓰지 않는다 — 잠글 상태가 없다.
 *
 * **종료 코드(D-4)**: `0` 은 **쟀다**이고 관문 미달도 0 이다 — 관문 통과는 코드가 아니라 출력 칸
 * (`gateEstimatedPass`)으로 알린다. unit 이 「통과」를 실패로 읽지 않게 하는 것이 그 결정의 이유다.
 * 문턱을 읽지 못하면(fail-closed) 형제 러너와 같은 실패 경로로 간다 — 사유 토큰을 한 줄 남기고
 * [CollectionRunFailedException] 으로 끝난다(`1`).
 */
@Suppress("TooGenericExceptionCaught")
class SampleGaugeRunner(
    private val thresholdFile: SampleGateThresholdFile,
    private val counter: SampleGaugeCounter,
    private val log: CollectionLog,
    private val termination: CollectionTermination,
) : ApplicationRunner {
    override fun run(args: ApplicationArguments) {
        when (val outcome = thresholdFile.read()) {
            is SampleGateThresholdFile.Outcome.Unreadable -> refuse(outcome.problem.name)
            is SampleGateThresholdFile.Outcome.Read -> measureOrFail(outcome.threshold)
        }
    }

    /**
     * 문턱이 없으면 **재지 않는다** — 기본값으로 물러서면 계기판이 자기가 만든 문턱에 대고 「통과」를
     * 낼 수 있다. 사유 토큰은 닫힌 어휘(`GATE_POLICY_<사유>`)라 로그에 실어도 새는 값이 없다.
     */
    private fun refuse(problem: String): Unit = fail("GATE_POLICY_$problem")

    private fun measureOrFail(threshold: SampleGateThreshold) {
        try {
            measure(threshold)
        } catch (failure: Exception) {
            // 형제 러너와 같은 형태(D-6F8-4) — 원 예외를 잇지 않는다. 저장소 예외 메시지에 행 값이
            // 실릴 수 있어 그 채널을 만들지 않는다.
            fail(openingCauseCodeOf(failure))
        }
    }

    private fun fail(causeCode: String): Nothing {
        log.write(failureLine(causeCode))
        throw CollectionRunFailedException(causeCode)
    }

    private fun measure(threshold: SampleGateThreshold) {
        val counts = counter.count(threshold)
        log.write(thresholdLine(threshold))
        weekLines(counts).forEach(log::write)
        divisionLines(counts).forEach(log::write)
        log.write(gaugeFinishedLine(counts))
        termination.terminate(CollectionExitCode.COMPLETE.value)
    }
}
