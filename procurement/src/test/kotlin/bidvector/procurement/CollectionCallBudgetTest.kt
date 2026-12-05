package bidvector.procurement

import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import java.time.LocalDate

private val DAY = LocalDate.of(2026, 9, 28)

/**
 * A-1 승인 수치(일 20,000 · 총 80,000)는 **설정값**이고 코드에 기본값이 없다 — 이 test 는
 * 한도가 실제로 호출을 멈추는지를 잰다. 「상한이 있다」와 「상한이 무른다」는 다른 것이다.
 */
class CollectionCallBudgetTest {
    @Test
    fun `이미 쓴 몫으로 seed 되면 그 값에서 이어 센다 — 실행 사이에 상한이 이어진다`() {
        val ledger =
            CallBudgetLedger(
                CollectionCallBudget(perDay = 10, total = 100),
                DAY,
                CallSpend(total = 40, today = 9),
            )

        ledger.spentTotal shouldBe 40
        ledger.consume(DAY, 1).shouldBeInstanceOf<BudgetOutcome.Allowed>()
        ledger.consume(DAY, 1).shouldBeInstanceOf<BudgetOutcome.Exhausted>()
    }

    /**
     * **seed 는 그 날의 것이다**(M17/17I 수정 라운드 3 · Codex r2 high). 앞 판은 날이 바뀌면
     * 오늘치를 0 으로 되돌렸다 — 그 되돌림이 **승인 상한을 넘기는 길**이었다: 실행 상태 자리는
     * 기간(달·주) 디렉터리이고 그 자리는 run 이 **시작할 때** 정해지므로, 기간 경계의 자정을 넘긴
     * run 이 쓴 다음 날 호출은 **지난 기간의 원장**에 남는다. 그 다음 run 은 새 기간 자리에서 같은
     * 날을 0 에서 다시 세고, 하루 합계가 상한을 넘는다(Codex 실측: 일 상한 2 에 1+2 = 3 허가).
     *
     * 그래서 날이 바뀌면 **멈춘다**. 이 run 의 seed 는 그 날의 원장에서 왔고 다음 날에 대해서는
     * 아무 근거도 없다 — 0 으로 가정하는 것이 그 거짓 근거였다. 다음 run 이 올바르게 seed 된
     * 원장으로 이어 받는다(`INCOMPLETE` — 「다음 run 이 집는다」가 참인 쪽).
     */
    @Test
    fun `날이 바뀌면 멈춘다 — seed 가 그 날의 것이라 다음 날 몫을 0 으로 가정하지 않는다`() {
        val ledger =
            CallBudgetLedger(
                CollectionCallBudget(perDay = 2, total = 100),
                DAY,
                CallSpend(total = 0, today = 0),
            )

        ledger.consume(DAY, 1).shouldBeInstanceOf<BudgetOutcome.Allowed>()
        val crossed = ledger.consume(DAY.plusDays(1), 1)
        crossed.shouldBeInstanceOf<BudgetOutcome.Exhausted>().limit shouldBe BudgetLimit.DAILY
        // 멈춘 호출은 **쓰지 않는다** — 거부가 몫을 태우면 다음 run 의 seed 가 거짓이 된다.
        ledger.spentToday shouldBe 1
        ledger.spentTotal shouldBe 1
        // 어제로 돌아가는 호출도 같다(시계 되돌림·시간대 혼용 — 어느 쪽도 0 재시작의 근거가 아니다).
        ledger.consume(DAY.minusDays(1), 1).shouldBeInstanceOf<BudgetOutcome.Exhausted>()
    }

    @Test
    fun `한도 값은 양수여야 한다 — 0 이나 음수는 구성 오류다`() {
        runCatching { CollectionCallBudget(perDay = 0, total = 10) }.isFailure shouldBe true
        runCatching { CollectionCallBudget(perDay = 10, total = 0) }.isFailure shouldBe true
        runCatching { CollectionCallBudget(perDay = 100, total = 10) }.isFailure shouldBe true
    }
}
