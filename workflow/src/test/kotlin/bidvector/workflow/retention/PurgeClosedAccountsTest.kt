package bidvector.workflow.retention

import bidvector.sharedkernel.AccountId
import bidvector.workflow.strategy.Clock
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import java.time.Instant

private val NOW: Instant = Instant.parse("2026-12-06T05:10:00Z")

private const val CHILD = "child_rows"
private const val PARENT = "account"

/**
 * 대상과 실패를 **값으로 주는** 저장소 — mock framework 를 쓰지 않는다(domain test 규율).
 *
 * [erasedIds] 가 이 test 들의 핵심 계수다: 제동이 선 run 에서 이 목록이 **비어 있어야** 「한 행도
 * 지우지 않았다」가 사실이다(결과 타입만 보면 지운 뒤에 거절한 구현과 구별되지 않는다).
 */
private class FakeErasureStore(
    private val targets: List<AccountId>,
    private val failures: Map<Long, String> = emptyMap(),
) : AccountErasureStorePort {
    val erasedIds = mutableListOf<Long>()

    override fun erasureTargets(): List<String> = listOf(PARENT, CHILD)

    override fun dependencies(): Set<TableDependency> =
        setOf(TableDependency(child = CHILD, parent = PARENT, cascade = false))

    override fun closedBefore(cutoff: Instant): List<AccountId> = targets

    override fun erase(
        account: AccountId,
        order: List<String>,
    ): AccountErasure {
        val sqlState = failures[account.value]
        if (sqlState != null) return AccountErasure.Failed(sqlState)
        erasedIds += account.value
        return AccountErasure.Erased(order.associateWith { 1 })
    }
}

private fun accounts(count: Int): List<AccountId> = (1L..count).map { AccountId(it) }

/**
 * 탈퇴 파기 use case 의 **제동과 집계**(M17/17E 수정 라운드 1).
 *
 * 실 DB 없이 재는 축이다 — 제동은 「대상 수와 상한의 비교」이고 집계는 「실패 값의 분류」라,
 * 저장 층이 있으면 오히려 그 둘이 다른 실패와 섞인다. 실 저장 경로의 같은 경계는
 * `AccountPurgePersistenceTest` 가 따로 잰다(두 층이 같은 값을 말하는지가 그 쌍의 뜻이다).
 */
class PurgeClosedAccountsTest {
    @Test
    fun `상한과 같은 수는 지운다 — 경계는 포함이다`() {
        val store = FakeErasureStore(accounts(ACCOUNT_PURGE_MAX_PER_RUN))

        val outcome = purge(store).run()

        outcome
            .shouldBeInstanceOf<AccountPurgeOutcome.Completed>()
            .report.purged.size shouldBe ACCOUNT_PURGE_MAX_PER_RUN
        store.erasedIds.size shouldBe ACCOUNT_PURGE_MAX_PER_RUN
    }

    /**
     * **한 행도 지우지 않는다.** 「상한까지만 지운다」로 접으면 대량 닫힘이 며칠에 걸쳐 같은
     * 결과를 내고, 그동안 보고는 매일 정상으로 보인다.
     */
    @Test
    fun `상한을 넘으면 아무것도 지우지 않고 제동이 선다`() {
        val store = FakeErasureStore(accounts(ACCOUNT_PURGE_MAX_PER_RUN + 1))

        val outcome = purge(store).run()

        outcome.shouldBeInstanceOf<AccountPurgeOutcome.RefusedTooMany>().targets shouldBe
            ACCOUNT_PURGE_MAX_PER_RUN + 1
        outcome.limit shouldBe ACCOUNT_PURGE_MAX_PER_RUN
        store.erasedIds shouldBe emptyList()
    }

    /**
     * 운영자가 수를 확인한 뒤 **그 run 에 한해** 올린다 — 조용한 기본 우회가 없다는 것이 이 쌍의
     * 뜻이다(위 test 와 입력이 같고 상한만 다르다).
     */
    @Test
    fun `상한을 명시로 올리면 그 run 은 지운다`() {
        val targets = ACCOUNT_PURGE_MAX_PER_RUN + 1
        val store = FakeErasureStore(accounts(targets))

        val outcome = purge(store, maxPerRun = targets).run()

        outcome
            .shouldBeInstanceOf<AccountPurgeOutcome.Completed>()
            .report.purged.size shouldBe targets
        store.erasedIds.size shouldBe targets
    }

    /**
     * 한 계정의 실패가 run 을 멈추지 않는다 — 멈추면 「오늘은 아무도 안 지워졌다」가 조용히
     * 쌓인다. 사유는 **SQLSTATE 계수**로 보고에 실린다(운영자가 처방을 가르는 값이다).
     */
    @Test
    fun `실패한 계정은 사유 코드로 집계되고 나머지는 그대로 지워진다`() {
        val store = FakeErasureStore(accounts(3), failures = mapOf(2L to "55P03"))

        val report =
            purge(store)
                .run()
                .shouldBeInstanceOf<AccountPurgeOutcome.Completed>()
                .report

        report.purged.map { it.value } shouldBe listOf(1L, 3L)
        report.failed.map { it.value } shouldBe listOf(2L)
        report.failedCauses shouldBe mapOf("55P03" to 1)
    }

    /** 같은 코드로 둘이 실패하면 **계수가 둘**이다 — 집계가 덮어쓰기가 아니라 합이다. */
    @Test
    fun `같은 사유 코드의 실패는 수로 쌓인다`() {
        val store = FakeErasureStore(accounts(3), failures = mapOf(1L to "42501", 3L to "42501"))

        val report =
            purge(store)
                .run()
                .shouldBeInstanceOf<AccountPurgeOutcome.Completed>()
                .report

        report.failedCauses shouldBe mapOf("42501" to 2)
    }

    private fun purge(
        store: AccountErasureStorePort,
        maxPerRun: Int = ACCOUNT_PURGE_MAX_PER_RUN,
    ): PurgeClosedAccounts = PurgeClosedAccounts(store, Clock { NOW }, ACCOUNT_PURGE_WINDOW, maxPerRun)
}
