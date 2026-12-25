package bidvector.app.collection

import bidvector.adapters.snapshot.RunStateDirectory
import bidvector.procurement.truncationCodeOf
import bidvector.workflow.collection.CollectRequirementsUseCase
import bidvector.workflow.collection.RequirementCollectionHalt
import bidvector.workflow.collection.RequirementCollectionReport
import bidvector.workflow.collection.responseMismatchBeyondThreshold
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
    private val narrowing: CandidateNarrowingOpener,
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

    /**
     * **여는 걸음이 이 구간 안에 있다**(M19/19E E-5 · E-8 · E-9). 청중과 전략의 읽기는 실패할 수
     * 있으므로 그 실패가 아래 `catch` 를 지나야 닫힌 사유 어휘의 실패 줄이 서고, 그 run 은 호출 0 으로
     * 끝난다. 꼴 줄은 **연 뒤에** 나가므로 읽기가 실패한 run 에는 시작 줄과 실패 줄만 남는다.
     */
    @Suppress("TooGenericExceptionCaught")
    private fun sweepOrFail(): RequirementCollectionReport =
        try {
            log.write(requirementShapeLine(narrowing.open()))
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
 * **꼴 줄**(M19/19E E-9) — 후보를 좁히는 재료의 모양을 run 머리에 수로 적는다.
 *
 * 시작 줄과 마침 줄을 바꾸지 않고 **제 줄**로 세운 이유는 둘 다 읽는 쪽이 있기 때문이다(운영 가드
 * 검사가 시작 줄을 표본으로 들고, 운영 래퍼가 마침 줄을 읽는다). 이 줄이 싣는 것은
 * [CandidateNarrowingShape] 의 **수 넷**뿐이다 — 낱말도 계정 키도 계정별 가름도 없고, 입력 타입이
 * 그 셋을 아예 나르지 않으므로 여기서 새는 값은 구조적으로 없다.
 *
 * 쓰는 쪽이 러너인 것은 층이다 — 창을 읽는 클래스는 `adapters.evaluation` 에 살고 그 패키지는 이
 * 층의 로그 타입을 이름으로 부르지 못한다.
 */
internal fun requirementShapeLine(shape: CandidateNarrowingShape): String =
    "$REQUIREMENT_RUN_LABEL narrowing accounts=${shape.accounts} narrowed=${shape.narrowed} " +
        "fullScan=${shape.fullScan} admitsNothing=${shape.admitsNothing}"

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
        "mismatched=${report.mismatched} halted=${haltToken(report.halted)} " +
        "budgetExhausted=${report.budgetExhausted} exit=${exitCode.value}"

/**
 * run 의 **멈춤 사유** 토큰 — 닫힌 어휘다(`toString()` 금지, 형제 절단 사유 줄과 같은 논거:
 * 타입 이름을 영속 값으로 쓰면 이름을 바꾼 날 앞 실행의 줄을 읽지 못한다). 소진 `when` 이라
 * 사유가 늘면 컴파일이 이 자리를 가리킨다.
 */
private fun haltToken(halt: RequirementCollectionHalt?): String =
    when (halt) {
        null -> "NONE"

        is RequirementCollectionHalt.Budget -> "BUDGET"

        // **거절 사유마다 다른 값**(수정 라운드 3 · Codex r2 high) — 쿼터 소진과 자격 차단이 같은
        // 값이면 운영자가 「기다린다」와 「활용 신청의 자격을 고친다」를 가를 수 없다. 사유 어휘는
        // 원장의 그 어휘를 **그대로** 쓴다(사본을 만들면 둘이 갈린다 · 소진 `when` 이 그쪽에 있다).
        is RequirementCollectionHalt.SourceRejected -> "SOURCE_REJECTED_${truncationCodeOf(halt.cause)}"
    }

/**
 * **0 은 후보를 끝까지 걸었고 모든 호출이 답했고 받은 것을 전부 적었을 때만이다.** 남은 일이 있는
 * run 을 0 으로 내면 runbook 의 「0 = 다음 조각」이 운영자를 넘기고, 채우지 못한 공고는 사람이 다시
 * 지목하지 않으면 영영 비어 있다(형제 낙찰 갈래와 같은 논거).
 *
 * **표현 불가·불일치·멈춤도 2 다**(수정 라운드 1 — Codex r1 high · vr r1 F-3). 앞 판은 그 셋을
 * 0 으로 냈다: 「재실행이 같은 응답을 받으므로 미완이 아니다」는 **복구 가능성**의 축이고 종료 코드가
 * 말해야 하는 것은 **그 run 이 후보 전부를 끝냈는가**다. 둘을 섞으면 행을 잃은 run 과 멀쩡한 run 이
 * 운영자에게 같은 값으로 보인다. 어느 쪽인지는 마침 줄의 계수가 말한다(runbook §19.6 의 판독식).
 *
 * **예외 하나 — 한 run 의 불일치 누계가 문턱 이상이면 1 이다**(수정 라운드 3 · vr r3 R3-1). 2 는
 * 경보를 울리지 않는 코드이고(`SuccessExitStatus=2 4`), 그 상태는 기다려서 풀리지 않는다.
 */
internal fun requirementExitCodeOf(report: RequirementCollectionReport): CollectionExitCode =
    when {
        // **불일치 누계가 문턱 이상인 run 만 실패다**(수정 라운드 3 · vr r3 R3-1). 읽는 것이 멈춤이
        // 아니라 **계수**인 이유: 불일치는 순회를 멈추지 않으므로(그 후보만 건너뛴다) 끝까지 걸은
        // run 도 이 상태일 수 있다. 2 는 `SuccessExitStatus=2 4` 안이라 울지 않는데, 오퍼레이션이
        // 요청 키를 무시하는 상태는 다음 run 이 집어 주지 않는다 — 사람이 와야 풀린다. 문턱 **아래**의
        // 불일치는 그대로 미완이다(그 공고는 적히지 않았으니 다음 run 이 집는다).
        report.responseMismatchBeyondThreshold() -> CollectionExitCode.FAILED

        report.completedEverything() -> CollectionExitCode.COMPLETE

        else -> CollectionExitCode.INCOMPLETE
    }

private fun RequirementCollectionReport.completedEverything(): Boolean =
    !budgetExhausted && sourceUnavailable == 0 && unrepresentable == 0 && mismatched == 0 && halted == null
