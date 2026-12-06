package bidvector.app.wiring

import bidvector.adapters.snapshot.RunStateDirectory
import bidvector.app.collection.RequirementCollectionProperties
import bidvector.procurement.AttemptKind
import bidvector.procurement.BudgetLimit
import bidvector.procurement.BudgetOutcome
import bidvector.procurement.CallBudgetLedger
import bidvector.procurement.SourceEndpoint
import bidvector.workflow.strategy.Clock
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * **달 경계의 자정이 승인 상한을 하루에 두 번 열던 길**(M17/17I 라운드 4 · Codex r3 high).
 *
 * 래퍼는 자기 시각으로 `<갈래>/<yyyy-MM>` 을 고르고 그 디렉터리를 컨테이너의 고정 경로에 붙인다.
 * 두 걸음 사이에 달이 바뀌면 러너는 **지난 달 원장**에서 오늘치를 읽고, 그 원장에 오늘 줄이 없으므로
 * 하루 상한이 통째로 열린다. 같은 날 다음 run 은 **새 달** 디렉터리에서 또 0 을 읽는다.
 *
 * 그래서 이 파일은 세 자리를 잰다: ⓐ 갈린 기동은 거부된다 · ⓑ 같은 달 안의 자정은 거부되지 않는다
 * (통제군 — 「언제나 거부」로 접히지 않는다) · ⓒ 열려 있던 **합산 두 배**를 원장 값으로 적고 그 길의
 * 첫 걸음이 지금 막히는 것을 같은 test 에서 잰다.
 */
class RequirementAccountingPeriodTest {
    @Test
    fun `붙은 달이 기동 날짜의 달과 갈리면 기동을 거부한다`() {
        val justAfterMonthBoundary = ledgerMoment(LocalDate.of(2027, 1, 1), LocalTime.of(0, 0, 30))

        val refused =
            shouldThrow<IllegalArgumentException> {
                requireMountedPeriodHoldsBootDay("2026-12", Clock { justAfterMonthBoundary })
            }

        // 사유가 두 값을 함께 싣는다 — 운영자가 보는 것은 이 줄 하나다.
        refused.message!! shouldContain "2026-12"
        refused.message!! shouldContain "2027-01"
    }

    /**
     * **통제군** — 같은 달 안의 자정은 원장을 바꾸지 않으므로 이 자리의 일이 아니다(그 자정은
     * `CallBudgetLedger` 의 불변 `day` 와 관문의 전송 직전 확인이 잡는다). 이 단언이 없으면 「붙은 달을
     * 늘 거부한다」도 위 test 를 통과한다.
     */
    @Test
    fun `같은 달 안의 자정은 거부하지 않는다`() {
        val lastMoment = ledgerMoment(LocalDate.of(2026, 12, 31), LocalTime.of(23, 59, 59))
        requireMountedPeriodHoldsBootDay("2026-12", Clock { lastMoment })
        val firstMoment = ledgerMoment(LocalDate.of(2026, 12, 1), LocalTime.of(0, 0, 0))
        requireMountedPeriodHoldsBootDay("2026-12", Clock { firstMoment })
    }

    /**
     * **합산 두 배가 어디서 왔는지**를 값으로 적는다 — 두 열이다.
     *
     * ① 앞 판(대조 없음): 달 경계를 넘긴 기동이 **지난 달** 자리에서 seed 하면 오늘치가 0 이라 하루
     *    상한을 통째로 쓰고, 그 호출들은 지난 달 원장에 **오늘 줄**로 남는다. 같은 날 다음 run 은 **새
     *    달** 자리에서 또 0 을 읽어 상한을 다시 연다 — 하루 합계가 상한의 두 배다.
     * ② 지금: 그 첫 걸음의 기동이 **거부**되므로 하루에 서는 run 은 새 달 자리의 하나뿐이다.
     */
    @Test
    fun `달 경계를 넘긴 기동이 지난 달 자리에서 상한을 다시 열던 길을 막는다`() {
        val december = Files.createTempDirectory("17i-period-dec")
        val january = Files.createTempDirectory("17i-period-jan")
        val newYearsDay = LocalDate.of(2027, 1, 1)
        val bootAcrossBoundary = ledgerMoment(newYearsDay, LocalTime.of(0, 0, 30))
        val bootSameDay = ledgerMoment(newYearsDay, LocalTime.of(0, 5, 0))

        // ① 앞 판의 셈 — 12 월 자리에는 **그 달의** 줄만 있다(12-31 저녁의 호출 한 벌).
        fillWithDecemberEveningCalls(december)

        val wouldHaveBeenSeeded = budgetSeededAt(december, bootAcrossBoundary)
        // 12 월 원장에 1-1 줄이 없으므로 오늘치가 0 이다 — 하루 상한이 통째로 열린다.
        wouldHaveBeenSeeded.spentToday shouldBe 0
        repeat(PERIOD_DAILY_CAP) { wouldHaveBeenSeeded.consume(newYearsDay, 1) shouldBe BudgetOutcome.Allowed }

        // 같은 날 다음 run 은 **새 달** 자리에서 또 0 을 읽는다(두 자리가 서로를 보지 않는다).
        val secondRun = budgetSeededAt(january, bootSameDay)
        secondRun.spentToday shouldBe 0
        // 두 원장이 같은 날 허가한 합계 — 승인 상한의 **두 배**다. 그 수가 이 결함의 크기다.
        val allowedInSecondRun =
            (1..PERIOD_DAILY_CAP).count {
                secondRun.consume(newYearsDay, 1) == BudgetOutcome.Allowed
            }
        val allowedTwiceOverCap = wouldHaveBeenSeeded.spentToday + allowedInSecondRun
        allowedTwiceOverCap shouldBe 2 * PERIOD_DAILY_CAP

        // ② 지금 — 그 길의 **첫 걸음**이 기동에서 막힌다(호출 0). 둘째 run 은 그대로 선다.
        shouldThrow<IllegalArgumentException> {
            requireMountedPeriodHoldsBootDay("2026-12", Clock { bootAcrossBoundary })
        }
        requireMountedPeriodHoldsBootDay("2027-01", Clock { bootSameDay })
    }

    /**
     * **달 검사와 원장이 같은 한 시각을 본다**(수정 라운드 5 · Codex r4 high).
     *
     * 빈은 두 걸음이다 — 붙은 달 대조와 원장 seed. 둘이 **각각** `clock.now()` 를 읽으면 그 사이의
     * 자정이 둘을 갈라놓는다: 대조는 12-31 을 보고 통과하고(붙은 자리는 12 월) 원장은 1-1 로 서서
     * **12 월 자리에서 1-1 의 하루 상한을 통째로** 연다(그 자리에 1-1 줄이 없다). 같은 날 새 달
     * 자리의 run 이 또 열어 하루 합계가 상한의 두 배가 되던 바로 그 길이다(위 test 의 ① 열).
     *
     * 재는 꼴: **빈을 직접 부른다**(두 함수를 따로 부르면 각자 고정 시각을 받아 이 자리가 비어
     * 있다 — 앞 판의 세 test 가 그랬다). 시계는 첫 읽기에 12-31 의 마지막 순간, 그 뒤로는 1-1 을
     * 낸다. 한 번만 읽으면 원장의 날은 **12-31** 이고, 1-1 의 소비는 원장의 날 밖이라 멈춘다.
     */
    @Test
    fun `예산 빈은 한 번 읽은 시각으로 달을 대조하고 원장을 짓는다`() {
        val december = Files.createTempDirectory("17i-period-single-read")
        val lastMomentOfDecember = ledgerMoment(LocalDate.of(2026, 12, 31), LocalTime.of(23, 59, 59))
        val firstMomentOfJanuary = ledgerMoment(LocalDate.of(2027, 1, 1), LocalTime.of(0, 0, 0))
        var readings = 0
        // 읽을 때마다 **다음 순간**을 낸다 — 두 번 읽는 구현에서만 둘째 값이 쓰인다.
        val crossingMidnight = Clock { if (readings++ == 0) lastMomentOfDecember else firstMomentOfJanuary }
        val runState = RunStateDirectory(december)

        val budget =
            try {
                RequirementCollectionWiring().requirementCallBudget(
                    properties = periodProperties(december, accountingPeriod = "2026-12"),
                    requirementRunState = runState,
                    clock = crossingMidnight,
                )
            } finally {
                runState.close()
            }

        // 시계를 한 번만 읽었다 — 그 사실 자체를 값으로 잠근다(둘째 읽기가 돌아오면 여기서 붉는다).
        readings shouldBe 1
        // 원장의 날은 **12-31** 이다: 1-1 의 소비는 날 밖이라 멈춘다(상한을 다시 열지 않는다).
        budget.consume(LocalDate.of(2027, 1, 1), 1) shouldBe BudgetOutcome.Exhausted(BudgetLimit.DAILY)
        // 통제군 — 같은 원장은 **그 날**의 몫은 그대로 허가한다(「언제나 멈춘다」가 아니다).
        budget.consume(LocalDate.of(2026, 12, 31), 1) shouldBe BudgetOutcome.Allowed
    }

    /** 12-31 저녁의 성공 호출 한 벌 — **그 달의 줄만** 있는 원장을 만든다. */
    private fun fillWithDecemberEveningCalls(directory: Path) {
        val writer = RunStateDirectory(directory)
        repeat(PERIOD_DAILY_CAP) {
            writer.attempts.append(
                succeededAttemptAt(
                    ledgerMoment(LocalDate.of(2026, 12, 31), LocalTime.of(20, 0)),
                    SourceEndpoint.LICENSE_LIMIT_DETAIL,
                    AttemptKind.HTTP,
                ),
            )
        }
        writer.close()
    }

    /** 빈이 받는 설정 — 이 test 가 쓰는 축은 상한 둘과 붙은 회계 기간이다(나머지는 꼴만 맞춘다). */
    private fun periodProperties(
        directory: Path,
        accountingPeriod: String,
    ): RequirementCollectionProperties =
        RequirementCollectionProperties(
            callsPerDay = PERIOD_DAILY_CAP,
            callsTotal = PERIOD_TOTAL_CAP,
            deadlineWindowDays = 7,
            pageSize = 100,
            runStateDir = directory.toString(),
            accountingPeriod = accountingPeriod,
        )

    /** 그 자리의 원장을 **그 시각에** seed 한 결과. 자리는 읽고 바로 놓는다(run 둘이 겹치지 않는다). */
    private fun budgetSeededAt(
        directory: Path,
        boot: Instant,
    ): CallBudgetLedger {
        val state = RunStateDirectory(directory)
        return try {
            seededBudget(state, PERIOD_DAILY_CAP, PERIOD_TOTAL_CAP, Clock { boot })
        } finally {
            state.close()
        }
    }
}

private const val PERIOD_DAILY_CAP = 3

private const val PERIOD_TOTAL_CAP = 1_000
