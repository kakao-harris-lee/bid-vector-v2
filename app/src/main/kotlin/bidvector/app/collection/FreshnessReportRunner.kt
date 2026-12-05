package bidvector.app.collection

import bidvector.workflow.freshness.BranchFreshness
import bidvector.workflow.freshness.ReadDataFreshnessUseCase
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner

/**
 * 자료 축 보고 러너(M17/17K) — **17C 의 신선도 use case 가 낸 값을 줄로 옮기기만 한다.**
 *
 * 왜 러너인가: 미실행 감시(`tools/prod-run-watch.sh`)는 「주기 갈래가 돌았는가」를 systemd 결과와
 * 자기 장부로 재지만, 「돌아서 **무엇을 받았는가**」는 DB 의 사실이다. 그 사실을 셸이 직접 캐면
 * 「성공 수집」의 정의가 하나 더 생기고(화면과 경보가 다른 수를 말한다) 감시 스크립트에 SQL 이
 * 들어온다. 그래서 **화면과 같은 코드**를 일회 컨테이너로 불러 줄로 받는다 — 이 셸에 SQL 이 0 줄인
 * 까닭이고, 정의가 늘지 않는 까닭이다.
 *
 * **바를 세우지 않는다**: 요구 슬롯 수(`RequiredSlots`)를 짓는 자리는 신선도 use case 하나이고
 * (17C 의 바이트코드 게이트가 그 집합을 잰다) 이 러너는 그 use case 를 부른다. 문턱도 정책도 여기서
 * 고르지 않는다 — 고르면 그것이 둘째 문턱이 된다.
 *
 * **마지막으로 돈 시각을 찍지 않는다**: `CollectionCoverage.lastRunAt` 은 「덮인 날들 가운데 마지막
 * 마침 시각」이라 **덮임의 바를 못 넘기는 수집은 돌아도 그 값을 움직이지 않는다.** 「돌았는가」로
 * 읽히면 감시가 돌지 않는 갈래를 살아 있다고 말하므로, 그 칸을 **출력에 두지 않는다**(없는 칸은
 * 오독되지 않는다). 「돌았는가」의 축은 감시의 systemd 결과 + 단조 장부다.
 *
 * **쓰기 0**: 읽기 port 하나만 지난다. 마이그레이션도 외부 호출도 없고 실행 상태 디렉터리도 쓰지
 * 않는다 — 그래서 형제 러너의 잠금 모양을 쓰지 않는다(잠글 상태가 없다. 운영 잠금은 호출자인 감시가
 * 자기 창 동안만 쥔다).
 *
 * **종료 코드**: `0` 은 **읽었다**이고 `STALE`·`NEVER_COLLECTED` 도 0 이다 — 판정은 코드가 아니라
 * 출력 칸으로 간다(unit 이 「낡음」을 실행 실패로 읽으면 두 사실이 한 코드에 겹친다). 읽지 못하면
 * 사유 토큰 한 줄과 `1` 이다. 그 비-0 을 감시는 **자료 축만 `UNKNOWN`** 으로 읽는다.
 */
@Suppress("TooGenericExceptionCaught")
class FreshnessReportRunner(
    private val useCase: ReadDataFreshnessUseCase,
    private val log: CollectionLog,
    private val termination: CollectionTermination,
) : ApplicationRunner {
    override fun run(args: ApplicationArguments) {
        val branches =
            try {
                useCase.read().branches
            } catch (failure: Exception) {
                // 형제 러너와 같은 형태(D-6F8-4) — 원 예외를 잇지 않는다. 저장소 예외 메시지에 행
                // 값이 실릴 수 있고, 이 출력은 journal 로 나간다.
                log.write("$FAILED_PREFIX cause=${openingCauseCodeOf(failure)}")
                termination.terminate(FAILED_EXIT_CODE)
                return
            }
        // **완결 표식이 마지막 줄이다.** 표식이 없으면 감시는 자료 축을 읽지 않는다 — 출력이 중간에
        // 끊긴 run 을 「찍힌 갈래는 신선하다」로 읽는 길을 그 한 줄이 막는다(끊김과 완결이 같은 모양이
        // 되면 침묵이 초록이 된다).
        branches.forEach { log.write(reportLine(it)) }
        log.write("$COMPLETE_PREFIX branches=${branches.size}")
        termination.terminate(COMPLETE_EXIT_CODE)
    }

    /**
     * 셸 감시와의 **계약된 꼴**이다(runbook §9.6). 칸 이름과 값 어휘는 둘 다 닫혀 있다 — 날짜가
     * 없으면 [ABSENT] 이고 빈칸으로 두지 않는다(빈칸은 받는 쪽에서 「0 일 뒤처짐」으로 읽힌다).
     */
    private fun reportLine(branch: BranchFreshness): String =
        "$REPORT_PREFIX ${branch.branch.name} " +
            "coveredThrough=${branch.coveredThrough ?: ABSENT} " +
            "verdict=${branch.verdict.name} " +
            "notJudged=${branch.notJudgedReason?.name ?: ABSENT}"

    private companion object {
        const val REPORT_PREFIX = "freshness-report"
        const val COMPLETE_PREFIX = "freshness-report-complete"
        const val FAILED_PREFIX = "freshness-report-failed"
        const val ABSENT = "none"
        const val COMPLETE_EXIT_CODE = 0
        const val FAILED_EXIT_CODE = 1
    }
}
