package bidvector.workflow.access

import bidvector.sharedkernel.AccountId
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

private val ACCOUNT = AccountId(1)
private val LOGIN = LoginName("operator")
private const val RIGHT = "right-passphrase-value"
private const val WRONG = "wrong-passphrase-value"
private const val REPLACEMENT = "replacement-passphrase-value"
private val START: Instant = Instant.parse("2026-12-06T00:00:00Z")

private val POLICY =
    BrowserAccessPolicyData(
        idleWindow = Duration.ofMinutes(30),
        absoluteWindow = Duration.ofHours(12),
        maxFailedAttempts = 5,
        lockWindow = Duration.ofMinutes(15),
        hashCost = 12,
        lockWait = Duration.ofMillis(500),
    )

/**
 * 자기 관리 use case 의 **거동** 측정(M17/17E) — HTTP 없이 값과 fake 포트뿐이다(mock framework 0).
 *
 * 재는 축은 셋이다: **재확인이 실제로 쓰기를 막는가** · 실패가 로그인과 같은 계수·잠금을 지나는가 ·
 * 성공이 세션을 전부 끊는가. 셋 다 이 층이 판정 자리다(HTTP 는 운반만 한다).
 */
class AccountSelfServiceTest {
    private val hasher = FakePassphraseHasher()
    private val clock = MovableClock(START)
    private val sessions = InMemorySessionStore()
    private val accounts =
        InMemoryAccountStore(
            knownLogin = LOGIN,
            snapshot = AccountSnapshot(ACCOUNT, hasher.hash(ClearPassphrase.wrap(RIGHT)), null),
        )
    private val writes = InMemorySelfWrite(accounts, sessions)

    private fun service(): AccountSelfService =
        AccountSelfService(accounts, writes, sessions, hasher, clock, POLICY, shippedSignUpPolicy())

    private fun change(
        current: String = RIGHT,
        replacement: String = REPLACEMENT,
    ): PassphraseChangeOutcome =
        service().changePassphrase(ACCOUNT, ClearPassphrase.wrap(current), ClearPassphrase.wrap(replacement))

    private fun withdraw(current: String = RIGHT): WithdrawalOutcome =
        service().requestWithdrawal(ACCOUNT, ClearPassphrase.wrap(current))

    @Test
    fun `현재 값이 맞으면 자격이 바뀌고 그 계정의 세션이 전부 끊긴다`() {
        val live = plantSession()

        change() shouldBe PassphraseChangeOutcome.Changed

        writes.replaced?.encoded shouldBe hasher.hash(ClearPassphrase.wrap(REPLACEMENT)).encoded
        sessions.byDigest(live)?.revokedAt shouldBe START
    }

    /** 우회 ⑤ — **세션만으로는 자격을 바꿀 수 없다.** 이 단언이 이 slice 의 권한 경계다. */
    @Test
    fun `현재 값이 틀리면 자격도 세션도 그대로다 — 우회 ⑤`() {
        val live = plantSession()

        change(current = WRONG) shouldBe PassphraseChangeOutcome.Refused

        writes.replaced shouldBe null
        sessions.byDigest(live)?.revokedAt shouldBe null
    }

    @Test
    fun `재확인 실패는 로그인과 같은 계수를 올린다 — 두드리는 비용이 로그인보다 싸지 않다`() {
        repeat(3) { change(current = WRONG) }

        accounts.recordedFailures shouldBe listOf(1, 2, 3)
    }

    /**
     * 계수가 상한에 닿으면 잠기고, **그 뒤에는 올바른 값도 거부**된다 — 잠금이 재확인 경로에도
     * 걸린다는 뜻이다(잠금이 로그인에만 걸리면 이쪽이 더 싼 문이 된다).
     */
    @Test
    fun `상한까지 틀리면 잠기고 그 뒤에는 올바른 값도 거부된다`() {
        repeat(POLICY.maxFailedAttempts) { change(current = WRONG) }

        change() shouldBe PassphraseChangeOutcome.Refused

        clock.advance(POLICY.lockWindow.plusSeconds(1))
        change() shouldBe PassphraseChangeOutcome.Changed
    }

    /** 새 값은 **가입과 같은 정책**을 지난다 — 그 전에 KDF 를 돌리지 않는다(계수도 오르지 않는다). */
    @Test
    fun `새 값이 정책 밖이면 꼴 거부이고 현재 값을 보지도 않는다`() {
        change(current = WRONG, replacement = "short") shouldBe PassphraseChangeOutcome.RefusedShape

        accounts.recordedFailures shouldBe emptyList()
        writes.replaced shouldBe null
    }

    @Test
    fun `경합은 거부로 접힌다 — 자격은 그대로다`() {
        writes.contended = true

        change() shouldBe PassphraseChangeOutcome.Refused
        withdraw() shouldBe WithdrawalOutcome.Refused
        writes.replaced shouldBe null
    }

    @Test
    fun `탈퇴 요청은 계정을 닫고 세션을 전부 끊는다`() {
        val live = plantSession()

        withdraw() shouldBe WithdrawalOutcome.Closed

        accounts.closed shouldBe true
        sessions.byDigest(live)?.revokedAt shouldBe START
    }

    @Test
    fun `현재 값이 틀리면 탈퇴하지 않는다 — 세션만 훔친 쪽이 계정을 파기시킬 수 없다`() {
        withdraw(current = WRONG) shouldBe WithdrawalOutcome.Refused

        accounts.closed shouldBe false
    }

    /**
     * 닫힌 계정은 **없는 것으로 읽힌다** — 그래서 두 번째 탈퇴도, 닫힌 뒤의 자격 변경도 거부다.
     * 닫힌 뒤에는 세션이 없어 닿을 길이 먼저 막히지만, 겹을 둘로 둔 것을 여기서 잰다.
     */
    @Test
    fun `닫힌 계정에는 자기 관리 쓰기가 더 이상 서지 않는다`() {
        withdraw() shouldBe WithdrawalOutcome.Closed

        withdraw() shouldBe WithdrawalOutcome.Refused
        change() shouldBe PassphraseChangeOutcome.Refused
    }

    @Test
    fun `전체 세션 종료는 재확인 없이도 선다 — 권한을 줄이기만 하는 조작이다`() {
        val live = plantSession()

        service().signOutEverywhere(ACCOUNT)

        sessions.byDigest(live)?.revokedAt shouldBe START
    }

    /**
     * 살아 있는 세션 하나 — 생성자가 `internal` 이라 이 모듈 안에서만 되는 일이고, 그것이 그
     * 경계의 뜻이다(세션을 만드는 길은 로그인 use case 하나다).
     */
    private fun plantSession(): BrowserSessionDigest {
        val key = CountingKeySource().newKey()
        sessions.put(
            NewBrowserSession(
                digest = key.digest(),
                account = ACCOUNT,
                csrfDigest = key.deriveStamp().digest(),
                startedAt = START,
                idleExpiresAt = START.plus(POLICY.idleWindow),
                absoluteExpiresAt = START.plus(POLICY.absoluteWindow),
            ),
        )
        return key.digest()
    }
}
