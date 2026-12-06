package bidvector.adapters.access

import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.adapters.persistence.TransactionBoundary
import bidvector.workflow.access.AccessVerdict
import bidvector.workflow.access.BrowserAccessPolicyData
import bidvector.workflow.access.BrowserSessionKey
import bidvector.workflow.access.ClearPassphrase
import bidvector.workflow.access.CsrfDemand
import bidvector.workflow.access.IssuedSession
import bidvector.workflow.access.LoginName
import bidvector.workflow.access.PassphraseHash
import bidvector.workflow.access.ProvisionOutcome
import bidvector.workflow.access.SignInOutcome
import bidvector.workflow.access.SignUpOutcome
import bidvector.workflow.strategy.Clock
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

private val LOGIN = LoginName("adapter-test-operator")
private const val FIRST = "adapter-test-fixture-passphrase"
private const val SECOND = "adapter-test-fixture-passphrase-two"

/** 실 KDF 를 쓰되 느리지 않게 — 정책 최소 비용(값의 축은 정책 test 가 잰다). */
private const val TEST_HASH_COST = 10

/**
 * bcrypt 블록 입력의 한계(72바이트)를 **넘는** 길이. 값을 직접 적는 대신 한계보다 길다는
 * 사실만 쓰면 되므로 넉넉히 잡는다 — 이 수가 재는 것은 「한계 위에서 무슨 일이 일어나는가」다.
 */
private const val LONG_PASSPHRASE_BYTES = 100

private val POLICY =
    BrowserAccessPolicyData(
        idleWindow = Duration.ofMinutes(30),
        absoluteWindow = Duration.ofHours(12),
        maxFailedAttempts = 5,
        lockWindow = Duration.ofMinutes(15),
        hashCost = TEST_HASH_COST,
        lockWait = Duration.ofMillis(500),
    )

/** 밀 수 있는 시계 — 만료·폐기 시각을 실 DB 에서 재려면 시간을 통제해야 한다. */
private class MovableClock(
    private var instant: Instant,
) : Clock {
    override fun now(): Instant = instant

    fun advance(amount: Duration) {
        instant = instant.plus(amount)
    }
}

/**
 * M7/7D — V20 두 표와 그 어댑터의 실 DB 측정. **use case 는 실물**이고 바뀌는 것이 없다
 * (경계·저장소가 전부 production 경로다) — 그래서 이 test 가 재는 것은 「SQL·열·트랜잭션이
 * 도메인 판정을 그대로 실어 나르는가」와 **DB 에 무엇이 남는가**다.
 *
 * 운영자 명령 경로(계정 생성·해시 교체)도 같은 자리에서 잰다 — 그 경로는 소유자 연결로만
 * 서고, 이 하네스의 `dataSource()` 가 그 소유자다(권한 축은 `AccessPrivilegeTest`).
 */
class AccessStorePersistenceTest : PersistenceTestSupport() {
    private val clock = MovableClock(Instant.parse("2026-10-16T00:00:00Z"))
    private val hasher = BcryptPassphraseHasher(TEST_HASH_COST)

    @Test
    fun `실 KDF 해시는 원문을 담지 않고 같은 원문도 매번 다른 문면이다 — salt`() {
        val first = hasher.hash(ClearPassphrase.wrap(FIRST))
        val second = hasher.hash(ClearPassphrase.wrap(FIRST))

        first.encoded shouldNotBe second.encoded
        first.encoded.contains(FIRST) shouldBe false
        hasher.verify(ClearPassphrase.wrap(FIRST), first) shouldBe true
        hasher.verify(ClearPassphrase.wrap(FIRST), second) shouldBe true
        hasher.verify(ClearPassphrase.wrap(SECOND), first) shouldBe false
    }

    @Test
    fun `한계를 넘는 긴 비밀 문구도 해시·검증이 왕복한다 — 거부도 절단도 아니다`() {
        val long = "x".repeat(LONG_PASSPHRASE_BYTES)
        val longWithDifferentTail = long.dropLast(1) + "y"

        val stored = hasher.hash(ClearPassphrase.wrap(long))

        hasher.verify(ClearPassphrase.wrap(long), stored) shouldBe true
        // 절단 전략이었다면 앞 72바이트가 같은 이 값이 통과한다 — 통과하면 유효 강도가 잘린 것이다.
        hasher.verify(ClearPassphrase.wrap(longWithDifferentTail), stored) shouldBe false
        hasher.verify(ClearPassphrase.wrap(FIRST), stored) shouldBe false
    }

    @Test
    fun `긴 비밀 문구의 로그인은 예외가 아니라 보통의 거부다`() {
        createAccount()

        val long = ClearPassphrase.wrap("y".repeat(LONG_PASSPHRASE_BYTES))

        access().inSignInScope { it.signIn(LOGIN, long) } shouldBe SignInOutcome.Refused
    }

    @Test
    fun `부트스트랩은 계정을 만들고 같은 아이디의 두 번째 실행은 거부한다 — 덮어쓰지 않는다`() {
        provisioning().inTransaction { it.create(LOGIN, ClearPassphrase.wrap(FIRST)) } shouldBe ProvisionOutcome.Created
        val stored = storedHash()

        provisioning().inTransaction {
            it.create(LOGIN, ClearPassphrase.wrap(SECOND))
        } shouldBe ProvisionOutcome.RefusedAccountExists

        accountCount() shouldBe 1
        storedHash() shouldBe stored
    }

    /**
     * M15/15B — **완화된 조건의 반대쪽**(실 DB). 앞 판은 계정이 하나라도 있으면 거부했고, 그래서
     * 운영자가 둘째 계정을 손으로 만들 수 없었다. 조건이 `login_name` 하나로 좁아졌다.
     */
    @Test
    fun `다른 아이디는 계정이 이미 있어도 만든다 — 운영자 명령의 둘째 계정`() {
        provisioning().inTransaction { it.create(LOGIN, ClearPassphrase.wrap(FIRST)) } shouldBe ProvisionOutcome.Created

        provisioning().inTransaction {
            it.create(LoginName("another-operator"), ClearPassphrase.wrap(SECOND))
        } shouldBe ProvisionOutcome.Created

        accountCount() shouldBe 2
    }

    @Test
    fun `저장된 세션 식별자는 쿠키 값의 해시다 — 평문 열이 없다`() {
        createAccount()
        val issued = signIn()

        storedDigests() shouldBe setOf(issued.key.digest().hex)
        storedDigests().contains(issued.key.cookieValue()) shouldBe false
        columnDump().any { it.contains(issued.key.cookieValue()) } shouldBe false
    }

    @Test
    fun `인증은 유휴 시한을 밀고 절대 시한은 밀지 않는다`() {
        createAccount()
        val issued = signIn()
        val absoluteBefore = timestampOf("absolute_expires_at")

        clock.advance(Duration.ofMinutes(10))
        access()
            .inTransaction { it.authenticate(issued.key, CsrfDemand.Exempt) }
            .shouldBeInstanceOf<AccessVerdict.Granted>()

        timestampOf("idle_expires_at") shouldBe clock.now().plus(POLICY.idleWindow)
        timestampOf("absolute_expires_at") shouldBe absoluteBefore
    }

    @Test
    fun `로그인 재발급은 앞 세션을 폐기한다 — 폐기와 등록이 포트 한 호출이다`() {
        createAccount()
        val first = signIn()

        val second = signIn()

        revokedCount() shouldBe 1
        access().inTransaction { it.authenticate(first.key, CsrfDemand.Exempt) } shouldBe AccessVerdict.Denied
        access()
            .inTransaction { it.authenticate(second.key, CsrfDemand.Exempt) }
            .shouldBeInstanceOf<AccessVerdict.Granted>()
    }

    @Test
    fun `폐기 시각은 처음 값이 남는다 — 두 번째 로그아웃이 덮지 않는다`() {
        createAccount()
        val issued = signIn()

        access().inTransaction { it.signOut(issued.key) }
        val firstRevokedAt = timestampOf("revoked_at")
        clock.advance(Duration.ofMinutes(1))
        access().inTransaction { it.signOut(issued.key) }

        timestampOf("revoked_at") shouldBe firstRevokedAt
        access().inTransaction { it.authenticate(issued.key, CsrfDemand.Exempt) } shouldBe AccessVerdict.Denied
    }

    @Test
    fun `해시 교체는 그 계정의 세션을 전부 폐기한다 — 한 트랜잭션`() {
        createAccount()
        val issued = signIn()

        provisioning().inTransaction { it.rotate(LOGIN, ClearPassphrase.wrap(SECOND)) } shouldBe
            ProvisionOutcome.Rotated

        revokedCount() shouldBe 1
        access().inTransaction { it.authenticate(issued.key, CsrfDemand.Exempt) } shouldBe AccessVerdict.Denied
        access().inSignInScope { it.signIn(LOGIN, ClearPassphrase.wrap(FIRST)) } shouldBe SignInOutcome.Refused
        access()
            .inSignInScope { it.signIn(LOGIN, ClearPassphrase.wrap(SECOND)) }
            .shouldBeInstanceOf<SignInOutcome.Granted>()
    }

    @Test
    fun `교체 대상이 없으면 거부하고 계정을 만들지 않는다`() {
        provisioning().inTransaction { it.rotate(LOGIN, ClearPassphrase.wrap(FIRST)) } shouldBe
            ProvisionOutcome.RefusedAccountAbsent

        accountCount() shouldBe 0
    }

    @Test
    fun `연속 실패는 계수를 올리고 상한에서 잠근다 — 두 열이 그 상태를 든다`() {
        createAccount()

        repeat(POLICY.maxFailedAttempts - 1) {
            access().inSignInScope { it.signIn(LOGIN, ClearPassphrase.wrap(SECOND)) } shouldBe SignInOutcome.Refused
        }
        failedAttempts() shouldBe POLICY.maxFailedAttempts - 1
        lockedUntil() shouldBe null

        access().inSignInScope { it.signIn(LOGIN, ClearPassphrase.wrap(SECOND)) } shouldBe SignInOutcome.Refused

        failedAttempts() shouldBe 0
        lockedUntil() shouldBe clock.now().plus(POLICY.lockWindow)
        access().inSignInScope { it.signIn(LOGIN, ClearPassphrase.wrap(FIRST)) } shouldBe SignInOutcome.Refused
    }

    /**
     * verifier r1 F5 — **계정 간 격리**. 실패 계수·잠금 문장의 `WHERE id = ?` 를 무력화해(전 계정에
     * 적용) 돌려도 access 전 test 가 초록이었다. 지금 코드는 맞지만 그 사실을 잠그는 test 가
     * 없었다 — R-2 가 다수 계정을 전제하므로 이 축은 행이 둘이 되는 날 조용히 깨질 자리다.
     */
    @Test
    fun `한 계정의 실패·잠금이 다른 계정에 닿지 않는다 — 계정 간 격리`() {
        createAccount()
        val other = LoginName("adapter-test-operator-other")
        insertSecondAccount(other)

        repeat(POLICY.maxFailedAttempts) {
            access().inSignInScope { it.signIn(LOGIN, ClearPassphrase.wrap(SECOND)) } shouldBe SignInOutcome.Refused
        }

        lockedUntilOf(LOGIN) shouldNotBe null
        failedAttemptsOf(other) shouldBe 0
        lockedUntilOf(other) shouldBe null
        // 잠긴 쪽은 올바른 값에도 거부되고, 다른 계정은 그대로 들어온다.
        access().inSignInScope { it.signIn(LOGIN, ClearPassphrase.wrap(FIRST)) } shouldBe SignInOutcome.Refused
        access()
            .inSignInScope { it.signIn(other, ClearPassphrase.wrap(SECOND)) }
            .shouldBeInstanceOf<SignInOutcome.Granted>()
    }

    /**
     * **닫힌 계정은 없는 이름과 같은 답이고 같은 흔적이다**(M17/17E, R-2 · r1 vr F-4).
     *
     * 결과만 보면 이 축은 **미측정으로 남는다** — 로그인 확정에도 닫힘 조건이 있어서(수정 라운드
     * 1), 첫 걸음의 술어를 지워도 답은 여전히 거부다. 두 방어가 겹친 자리에서 앞의 것을 재는
     * 방법은 **흔적**이다: 조회가 닫힌 행을 보지 않으므로 틀린 값으로 쳐도 실패 계수가 오르지
     * 않는다(없는 아이디와 같다). 술어를 지우면 그 행이 조회에 들어와 계수가 오르고 이 단언이
     * 붉는다.
     *
     * 흔적이 남지 않는 것 자체가 계약이기도 하다 — 계수가 오르면 「그 이름의 계정이 있다」가
     * 잠금 거동으로 샌다.
     */
    @Test
    fun `닫힌 계정의 로그인 시도는 행에 흔적을 남기지 않는다 — 없는 이름과 같다`() {
        createAccount()
        closeAccount()

        access().inSignInScope { it.signIn(LOGIN, ClearPassphrase.wrap(SECOND)) } shouldBe SignInOutcome.Refused
        access().inSignInScope { it.signIn(LOGIN, ClearPassphrase.wrap(FIRST)) } shouldBe SignInOutcome.Refused

        failedAttempts() shouldBe 0
        lockedUntil() shouldBe null
        storedDigests() shouldBe emptySet()
    }

    /**
     * 같은 축의 반대 방향 — **성공의 초기화**도 자기 계정에만 닿는다(확정 문장의 `WHERE id = ?`).
     */
    @Test
    fun `한 계정의 성공이 다른 계정의 실패 계수를 비우지 않는다`() {
        createAccount()
        val other = LoginName("adapter-test-operator-other")
        insertSecondAccount(other)
        repeat(2) {
            access().inSignInScope { it.signIn(other, ClearPassphrase.wrap(FIRST)) } shouldBe SignInOutcome.Refused
        }

        access()
            .inSignInScope { it.signIn(LOGIN, ClearPassphrase.wrap(FIRST)) }
            .shouldBeInstanceOf<SignInOutcome.Granted>()

        failedAttemptsOf(other) shouldBe 2
    }

    /**
     * verifier r2 R2-2 — **성공이 실 DB 의 실패 계수를 비우는가.** 앞 판은 fake 위의 use case
     * test 뿐이었다. 그 공백이 실제로 드러난 적이 있다: 확정 문장을 SELECT 로 바꾼 변이가
     * **초기화까지 없앴는데** 동시성 test 말고는 아무것도 붉지 않았다.
     */
    @Test
    fun `성공한 로그인이 실 DB 의 실패 계수와 잠금을 비운다`() {
        createAccount()
        repeat(POLICY.maxFailedAttempts - 1) {
            access().inSignInScope { it.signIn(LOGIN, ClearPassphrase.wrap(SECOND)) } shouldBe SignInOutcome.Refused
        }
        failedAttempts() shouldBe POLICY.maxFailedAttempts - 1

        access()
            .inSignInScope { it.signIn(LOGIN, ClearPassphrase.wrap(FIRST)) }
            .shouldBeInstanceOf<SignInOutcome.Granted>()

        failedAttempts() shouldBe 0
        lockedUntil() shouldBe null
    }

    @Test
    fun `모르는 세션 해시는 조회되지 않는다 — 다른 계정의 세션도 자기 해시로만 산다`() {
        createAccount()
        signIn()

        access().inTransaction {
            it.authenticate(BrowserSessionKey("never-issued-cookie-value"), CsrfDemand.Exempt)
        } shouldBe AccessVerdict.Denied
    }

    /**
     * M15/15B — **열린 가입의 실 DB 왕복**. 요청 경로의 조립이 계정 행을 세우고(V29 의 열 단위
     * INSERT), 시각 세 열은 **DB 의 DEFAULT** 가 채운다(앱이 그 값을 고를 수 없다).
     */
    @Test
    fun `가입은 계정 행을 세우고 시각 세 열을 DB 가 채운다 — 앱이 그 값을 고르지 않는다`() {
        val login = LoginName("opened-operator")

        val granted =
            access()
                .inSignInScope { it.signUp(login, ClearPassphrase.wrap(FIRST)) }
                .shouldBeInstanceOf<SignUpOutcome.Granted>()

        accountCount() shouldBe 1
        // 해시 문면이 저장되고 원문은 어느 열에도 없다.
        storedHash().contains(FIRST) shouldBe false
        hasher.verify(ClearPassphrase.wrap(FIRST), PassphraseHash(storedHash())) shouldBe true
        // 세션이 그 계정으로 선다 — 가입 직후 보호 경로가 열린다.
        access()
            .inTransaction { it.authenticate(granted.session.key, CsrfDemand.Exempt) }
            .shouldBeInstanceOf<AccessVerdict.Granted>()
        queryStrings("SELECT created_at IS NOT NULL AND updated_at IS NOT NULL FROM account").single() shouldBe "t"
        queryStrings("SELECT failed_attempts FROM account").single() shouldBe "0"
    }

    @Test
    fun `같은 아이디로 두 번 가입하면 둘째는 행을 세우지 않는다 — ON CONFLICT 가 판정한다`() {
        val login = LoginName("opened-operator")
        access()
            .inSignInScope { it.signUp(login, ClearPassphrase.wrap(FIRST)) }
            .shouldBeInstanceOf<SignUpOutcome.Granted>()

        access().inSignInScope { it.signUp(login, ClearPassphrase.wrap(SECOND)) } shouldBe
            SignUpOutcome.RefusedDuplicate

        accountCount() shouldBe 1
        hasher.verify(ClearPassphrase.wrap(FIRST), PassphraseHash(storedHash())) shouldBe true
    }

    // --- 조립·조회 헬퍼 -------------------------------------------------------

    private fun access(): JdbcBrowserAccessTransaction =
        JdbcBrowserAccessTransaction(
            transactions = TransactionBoundary(dataSource()),
            dataSource = dataSource(),
            hasher = hasher,
            keys = SecureBrowserSessionKeySource(),
            clock = clock,
            policy = POLICY,
            signUpPolicy = shippedSignUpPolicy(),
        )

    private fun provisioning(): JdbcAccountProvisioningTransaction =
        JdbcAccountProvisioningTransaction(
            transactions = TransactionBoundary(dataSource()),
            hasher = hasher,
            clock = clock,
        )

    private fun createAccount() {
        provisioning().inTransaction { it.create(LOGIN, ClearPassphrase.wrap(FIRST)) } shouldBe ProvisionOutcome.Created
    }

    private fun signIn(): IssuedSession =
        access()
            .inSignInScope { it.signIn(LOGIN, ClearPassphrase.wrap(FIRST)) }
            .shouldBeInstanceOf<SignInOutcome.Granted>()
            .session

    /** 소유자 연결로 닫는다 — 요청 경로의 탈퇴가 **함께 하는 세션 폐기**를 섞지 않는다. */
    private fun closeAccount() =
        dataSource().connection.use { connection ->
            connection.createStatement().use { it.executeUpdate("UPDATE account SET closed_at = now()") }
        }

    private fun storedDigests(): Set<String> = queryStrings("SELECT session_digest FROM browser_session").toSet()

    private fun columnDump(): List<String> =
        queryStrings(
            "SELECT concat_ws('|', session_digest, account_id, csrf_digest, created_at, last_used_at, " +
                "idle_expires_at, absolute_expires_at, revoked_at) FROM browser_session",
        )

    private fun storedHash(): String = queryStrings("SELECT passphrase_hash FROM account").single()

    private fun accountCount(): Int = queryStrings("SELECT COUNT(*) FROM account").single().toInt()

    private fun revokedCount(): Int =
        queryStrings("SELECT COUNT(*) FROM browser_session WHERE revoked_at IS NOT NULL").single().toInt()

    /**
     * 둘째 계정은 **저장소 직접**으로 심는다 — 부트스트랩 use case 는 「이미 있으면 거부」라
     * 둘째를 만들지 않는다(산출물 2). 쓰는 경로는 production 의 소유자 연결 저장소 그대로다.
     */
    private fun insertSecondAccount(login: LoginName) {
        val boundary = TransactionBoundary(dataSource())
        boundary.inTransaction {
            JdbcAccountProvisioningStore(boundary)
                .insert(login, hasher.hash(ClearPassphrase.wrap(SECOND)), clock.now())
        }
    }

    private fun failedAttemptsOf(login: LoginName): Int =
        queryStrings("SELECT failed_attempts FROM account WHERE login_name = '${login.value}'").single().toInt()

    private fun lockedUntilOf(login: LoginName): Instant? =
        timestampOrNull("SELECT locked_until FROM account WHERE login_name = '${login.value}'")

    private fun failedAttempts(): Int = queryStrings("SELECT failed_attempts FROM account").single().toInt()

    private fun lockedUntil(): Instant? = timestampOrNull("SELECT locked_until FROM account")

    private fun timestampOf(column: String): Instant? = timestampOrNull("SELECT $column FROM browser_session")

    private fun timestampOrNull(sql: String): Instant? =
        dataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(sql).use { rs ->
                    check(rs.next()) { "행이 없다: $sql" }
                    rs.getTimestamp(1)?.toInstant()
                }
            }
        }

    private fun queryStrings(sql: String): List<String> {
        val values = mutableListOf<String>()
        dataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(sql).use { rs ->
                    while (rs.next()) values += rs.getString(1)
                }
            }
        }
        return values
    }
}
