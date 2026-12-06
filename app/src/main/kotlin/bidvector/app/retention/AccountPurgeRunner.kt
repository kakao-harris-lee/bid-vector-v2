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

    /**
     * **제동이 섰다** — 창이 지난 대상이 상한을 넘어 한 행도 지우지 않았다
     * ([bidvector.workflow.retention.ACCOUNT_PURGE_MAX_PER_RUN]).
     *
     * [INCOMPLETE] 와 **다른 수**인 것이 요점이다: 미완은 「다음 run 이 집는다」이고 이쪽은
     * 「사람이 보기 전에는 다음 run 도 같은 자리에 선다」다. 둘을 한 수로 접으면 대량 닫힘이
     * 평범한 실패와 같은 얼굴로 지나간다.
     */
    REFUSED_TOO_MANY(REFUSED_TOO_MANY_EXIT_CODE),
}

/**
 * 제동의 종료 코드 — 상수로 두는 것은 `RelayExitCode` 와 같은 관례다(그 열거도 러너 밖 값을
 * 이름 있는 상수로 둔다). 가드의 세 갈래 등식이 이 이름을 따라와 값을 읽는다.
 */
private const val REFUSED_TOO_MANY_EXIT_CODE = 5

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
        // 시작 줄이 **그 run 의 정책 값**을 싣는다 — 제동이 섰을 때 「상한이 몇이었나」를 로그
        // 하나에서 읽는다(운영자가 올린 값으로 돈 run 도 그 사실이 남는다).
        log.write("account-purge start window=${purge.window} limit=${purge.maxPerRun}")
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

            // **제동** — 수와 상한만 싣는다(어느 계정인지는 싣지 않는다. 운영자는 DB 에서 센다).
            is AccountPurgeOutcome.RefusedTooMany -> {
                log.write(
                    "account-purge result=refused cause=too-many " +
                        "targets=${outcome.targets} limit=${outcome.limit}",
                )
                AccountPurgeExitCode.REFUSED_TOO_MANY
            }
        }

    /**
     * 마침 줄 — 운영자가 읽는 것은 「몇 계정이 사라졌나 · 몇이 남았나 · **왜** · 표별 몇 행」이다.
     * 계정 식별자는 싣지 않는다(탈퇴한 사람의 식별자를 로그에 남기지 않는다).
     *
     * `causes` 가 이 라운드에 생겼다(code-review r1) — 앞 판의 운영자가 보는 것은 「exit 2 ·
     * failed=1」뿐이었고 처방을 가르는 값(권한 42501 / 트리거 P0001 / 잠금 55P03)은 어디에도
     * 닿지 않았다. 래퍼의 안내가 「마침 줄의 failed 를 본다」인데 그 줄에 원인이 없었다.
     */
    private fun finishLine(
        report: AccountPurgeReport,
        exitCode: AccountPurgeExitCode,
    ): String =
        "account-purge result=${exitCode.name.lowercase()} cutoff=${report.cutoff} " +
            "purged=${report.purged.size} failed=${report.failed.size} " +
            "causes=${counted(report.failedCauses)} rows=${counted(report.tallies)}"
}

/** 실패한 계정이 하나라도 있으면 **0 이 아니다** — 그 계정은 다음 run 까지 남아 있다. */
internal fun exitCodeOf(report: AccountPurgeReport): AccountPurgeExitCode =
    if (report.failed.isEmpty()) AccountPurgeExitCode.COMPLETE else AccountPurgeExitCode.INCOMPLETE

/**
 * `키=수` 를 키 순서로 — 표별 삭제 행 수와 실패 SQLSTATE 계수가 **같은 꼴**로 나간다.
 *
 * `sortedBy` 를 쓰지 않는다(`SampleGaugeLines` 와 같은 처방): 그 inline 함수는 비교자 클래스를
 * 낳고 그 클래스의 `SourceFile` 은 stdlib 의 것이라 배포물 내용 게이트(`jarContentGate` ·
 * `packageOwnershipGate`)가 거부한다. 키가 `String` 이므로 `sorted()` 뒤에 값을 찾아 쓰면 족하다.
 */
private fun counted(values: Map<String, Int>): String =
    values.keys.sorted().joinToString(",") { "$it=${values.getValue(it)}" }
