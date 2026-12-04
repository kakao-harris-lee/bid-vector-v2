package bidvector.app.collection

import bidvector.adapters.snapshot.RunStateDirectory
import bidvector.workflow.collection.CollectRequirementsUseCase
import bidvector.workflow.collection.RequirementCollectionReport
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner

/** 잠금·건너뜀 줄의 이름 — 운영자가 로그에서 갈래를 가리는 토큰이고 한 자리에서만 나온다. */
private const val REQUIREMENT_RUN_LABEL = "requirement-collection"

/**
 * 면허 요건 수집 러너(M17/17I D-2 · D-8) — `bidvector.requirement-collection.mode=once` 일 때만 빈으로
 * 등록된다. use case 를 한 번 돌리고 요약을 로그로 남긴 뒤 프로세스를 끝낸다. HTTP 로 이 갈래를 여는
 * endpoint 는 없다.
 *
 * **잠금 안에서만 돈다**(형제 갈래와 같은 자리) — 겹쳐 돌면 두 상한 회계가 서로의 호출을 못 봐 승인
 * 상한이 사실상 두 배가 된다. 호출이 나간 뒤에 아는 사고다.
 */
class RequirementCollectionRunner(
    private val useCase: CollectRequirementsUseCase,
    private val callsPerRun: Int,
    private val runState: RunStateDirectory,
    private val log: CollectionLog,
    private val termination: CollectionTermination,
) : ApplicationRunner {
    override fun run(args: ApplicationArguments) =
        underRunStateLock(runState, REQUIREMENT_RUN_LABEL, log, termination) { sweepUnderLock() }

    private fun sweepUnderLock() {
        log.write(requirementStartLine(callsPerRun))
        val report = sweepOrFail()
        val exitCode = requirementExitCodeOf(report)
        log.write(requirementFinishLine(report, exitCode))
        termination.terminate(exitCode.value)
    }

    @Suppress("TooGenericExceptionCaught")
    private fun sweepOrFail(): RequirementCollectionReport =
        try {
            useCase.collect(callsPerRun)
        } catch (failure: Exception) {
            // 원 예외를 잇지 않는다(형제 갈래와 같은 규율) — SQL 메시지에 행 값이, 전송 예외에 요청
            // URI(서비스 키)가 실릴 수 있다. 사유는 닫힌 어휘의 토큰으로만 나간다.
            val causeCode = openingCauseCodeOf(failure)
            log.write("$REQUIREMENT_RUN_LABEL failed cause=$causeCode")
            throw CollectionRunFailedException(causeCode)
        }
}

internal fun requirementStartLine(callsPerRun: Int): String = "$REQUIREMENT_RUN_LABEL start callsPerRun=$callsPerRun"

/**
 * 마침 줄 — **이 줄이 대응률 측정이다**(D-8 · 첫 실 run). 계수는 전부
 * [RequirementCollectionReport] 에서 오고 사람이 더하는 수가 없다. 공고 식별자·상호·원문은 입력
 * 타입이 아예 나르지 않으므로 여기서 새는 값은 구조적으로 없다(형제 갈래와 같은 논거).
 *
 * `unparsableRows` 의 비가 높으면 **멈춘다** — 그 판독은 runbook §19.6 의 걸음이다(코드가 자동으로
 * 멈추지 않는다: 어느 비율이 「높다」인지는 첫 표본을 보고 사람이 정한다).
 */
internal fun requirementFinishLine(
    report: RequirementCollectionReport,
    exitCode: CollectionExitCode,
): String =
    "$REQUIREMENT_RUN_LABEL finished candidates=${report.candidates} pages=${report.pagesWalked} " +
        "alreadyStored=${report.alreadyStored} skipped=${report.skippedNoRestriction} " +
        "fetched=${report.fetched} unavailable=${report.sourceUnavailable} " +
        "collected=${report.noticesAnswered} parsedRows=${report.parsedRows} " +
        "unparsableRows=${report.unparsableRows} unrepresentable=${report.unrepresentable} " +
        "budgetExhausted=${report.budgetExhausted} exit=${exitCode.value}"

/**
 * **0 은 창을 끝까지 걸었고 모든 호출이 답했을 때만이다.** 예산이 떨어졌거나 답하지 못한 호출이
 * 있으면 남은 일이 있다 — 그 run 을 0 으로 내면 runbook 의 「0 = 다음 조각」이 운영자를 넘기고,
 * 채우지 못한 공고는 사람이 다시 지목하지 않으면 영영 비어 있다(형제 낙찰 갈래와 같은 논거).
 *
 * **표현 불가(`unrepresentable`)는 미완이 아니다** — 재실행이 같은 응답을 받으므로 풀리지 않는다.
 * 그 축은 종료 코드가 아니라 마침 줄의 계수와 runbook §19.6 의 판독이 든다.
 */
internal fun requirementExitCodeOf(report: RequirementCollectionReport): CollectionExitCode =
    if (!report.budgetExhausted && report.sourceUnavailable == 0) {
        CollectionExitCode.COMPLETE
    } else {
        CollectionExitCode.INCOMPLETE
    }
