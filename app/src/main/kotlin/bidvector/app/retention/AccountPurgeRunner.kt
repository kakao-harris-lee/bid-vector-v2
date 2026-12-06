package bidvector.app.retention

import bidvector.app.collection.CollectionLog
import bidvector.app.collection.CollectionTermination
import bidvector.app.relay.causeCodeOf
import bidvector.workflow.retention.AccountPurgeOutcome
import bidvector.workflow.retention.AccountPurgeReport
import bidvector.workflow.retention.PurgeClosedAccounts
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner

/**
 * 탈퇴 파기의 종료 코드 — 보존 레인과 **같은 값 배치**다(0 완료 · 1 실패 · 2 미완). 운영자가 두
 * 타이머의 로그를 같은 규칙으로 읽는다.
 */
enum class AccountPurgeExitCode(
    val value: Int,
) {
    COMPLETE(0),

    /** 예외로 끝났다 — 정제된 원인 코드만 로그에 남는다. */
    FAILED(1),

    /**
     * 계정 하나 이상이 실패했거나 FK 순환으로 아무것도 지우지 못했다 — **run 자체는 돌았다**.
     * 0 을 내면 타이머가 조용해지고 그 계정은 다음 run 까지 남는다.
     */
    INCOMPLETE(2),
}

/**
 * 일회성 탈퇴 파기 러너(M17/17E, D-17E-13) — `bidvector.purge.mode=once` 일 때만 빈으로
 * 등록된다(배선이 조건을 건다). 주기는 외부 타이머가 진다.
 *
 * **보존 레인에 얹지 않았다**(R-1). 운영 타이머 열하나에 보존이 없다는 실측이 근거다 — 얹으면
 * 「닫혔는데 영영 파기되지 않는다」가 기본 상태가 된다. 독립 unit·timer 라 그 설치 여부가
 * 운영자에게 보인다.
 *
 * 예외를 Spring 에 넘기지 않고 이 자리에서 **종료 코드로 옮긴다**(보존 러너와 같은 규율).
 * 원인 코드는 [causeCodeOf] 가 정제한다 — 저장소 예외 메시지에는 행 값이 실릴 수 있다.
 */
class AccountPurgeRunner(
    internal val purge: PurgeClosedAccounts,
    private val log: CollectionLog,
    private val termination: CollectionTermination,
) : ApplicationRunner {
    @Suppress("TooGenericExceptionCaught")
    override fun run(args: ApplicationArguments) {
        log.write("account-purge start")
        val outcome =
            try {
                purge.run()
            } catch (failure: Exception) {
                log.write("account-purge result=failed cause=${causeCodeOf(failure)}")
                termination.terminate(AccountPurgeExitCode.FAILED.value)
                return
            }
        termination.terminate(reportAndCode(outcome).value)
    }

    private fun reportAndCode(outcome: AccountPurgeOutcome): AccountPurgeExitCode =
        when (outcome) {
            is AccountPurgeOutcome.Completed -> {
                val exitCode = exitCodeOf(outcome.report)
                log.write(finishLine(outcome.report, exitCode))
                exitCode
            }

            // **아무것도 지우지 않았다** — 순서가 없으면 지우는 것이 곧 FK 위반이고, 그 위반은
            // 부분 파기로 끝난다. 분류·FK 를 사람이 본 뒤에 다시 돌린다.
            is AccountPurgeOutcome.CyclicDependencies -> {
                val tables = outcome.tables.sorted().joinToString(",")
                log.write("account-purge result=refused cause=cyclic tables=$tables")
                AccountPurgeExitCode.INCOMPLETE
            }
        }

    /**
     * 마침 줄 — 운영자가 읽는 것은 「몇 계정이 사라졌나 · 몇이 남았나 · 표별 몇 행」이다.
     * 계정 식별자는 싣지 않는다(탈퇴한 사람의 식별자를 로그에 남기지 않는다).
     *
     * **`sortedBy` 를 쓰지 않는다**(`SampleGaugeLines` 와 같은 처방). 그 inline 함수는 비교자
     * 클래스를 하나 낳고 그 클래스의 `SourceFile` 은 stdlib 의 것이라 배포물 내용 게이트
     * (`jarContentGate`·`packageOwnershipGate`)가 거부한다 — 「이 모듈의 산출물은 이 모듈이
     * 게이트를 통과한 소스에서만 나온다」가 그 게이트의 뜻이다. 표 이름이 `String` 이므로
     * 키를 `sorted()`(inline 이 아니다) 한 뒤 값을 찾아 쓰면 족하다.
     */
    private fun finishLine(
        report: AccountPurgeReport,
        exitCode: AccountPurgeExitCode,
    ): String =
        "account-purge result=${exitCode.name.lowercase()} cutoff=${report.cutoff} " +
            "purged=${report.purged.size} failed=${report.failed.size} " +
            "rows=${report.tallies.keys.sorted().joinToString(",") { "$it=${report.tallies.getValue(it)}" }}"
}

/** 실패한 계정이 하나라도 있으면 **0 이 아니다** — 그 계정은 다음 run 까지 남아 있다. */
internal fun exitCodeOf(report: AccountPurgeReport): AccountPurgeExitCode =
    if (report.failed.isEmpty()) AccountPurgeExitCode.COMPLETE else AccountPurgeExitCode.INCOMPLETE
