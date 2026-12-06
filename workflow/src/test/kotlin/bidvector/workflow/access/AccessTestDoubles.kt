package bidvector.workflow.access

import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.Resolution
import bidvector.workflow.strategy.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/**
 * **출하 가입 정책을 test 가 읽는 한 자리**(M15/15B) — 경계값을 test 에 베껴 적으면 정책을 바꾼
 * 날 둘이 갈리고, 그때 그 test 는 바뀐 값이 아니라 옛 값을 지킨다.
 */
fun shippedSignUpPolicy(): SignUpPolicyData =
    (SIGN_UP_POLICY.resolve(LocalDate.of(2026, 11, 21)) as Resolution.Resolved<SignUpPolicyData>).value

/**
 * 7D use case test 의 이중체 — **mock framework 를 쓰지 않는다**(v2-지침서 §5: 도메인·use case
 * test 는 값과 fake port 로).
 */
class MovableClock(
    private var instant: Instant,
) : Clock {
    override fun now(): Instant = instant

    fun advance(amount: Duration) {
        instant = instant.plus(amount)
    }
}

/** 해시를 흉내 내는 fake — 실 KDF 는 어댑터 test 가 잰다. 원문을 **되돌릴 수 있게** 두지 않는다. */
class FakePassphraseHasher : PassphraseHasher {
    override fun hash(clear: ClearPassphrase): PassphraseHash = PassphraseHash("fake:${fingerprint(clear)}")

    override fun verify(
        clear: ClearPassphrase,
        hash: PassphraseHash,
    ): Boolean = hash.encoded == hash(clear).encoded

    /** 같은 입력이 같은 값을 내고 다른 입력이 다른 값을 내는 것만 보장한다(test 용). */
    private fun fingerprint(clear: ClearPassphrase): Int = clear.hashInput().concatToString().hashCode()
}

/** 발급 값을 셀 수 있는 fake — 「로그인마다 새 값」을 단언할 수 있어야 한다. */
class CountingKeySource(
    private val prefix: String = "session-value",
) : BrowserSessionKeySource {
    var issued: Int = 0
        private set

    override fun newKey(): BrowserSessionKey {
        issued += 1
        return BrowserSessionKey("$prefix-$issued")
    }
}

/**
 * 계수는 **이 사본 안에서만** 산다(스냅숏에 없다, H-1) — 포트 서명이 「올린다」이므로 fake 도
 * 같은 모양으로 올린다. 동시성 자체는 여기서 재지 못한다(실 DB test 가 잰다).
 */
class InMemoryAccountStore(
    private val knownLogin: LoginName,
    private var snapshot: AccountSnapshot,
) : AccountStorePort {
    /** 올라간 계수의 이력 — 「상한까지 몇 번 셌나」를 use case test 가 단언한다. */
    val recordedFailures: MutableList<Int> = mutableListOf()
    private var attempts: Int = 0

    /** 닫힌 계정은 **없는 것으로** 읽힌다(실물의 `closed_at IS NULL`). */
    var closed: Boolean = false

    override fun byLogin(login: LoginName): AccountSnapshot? =
        snapshot.takeIf { !closed && login.value == knownLogin.value }

    override fun byId(account: AccountId): AccountSnapshot? =
        snapshot.takeIf { !closed && it.id.value == account.value }

    override fun registerFailure(
        account: AccountId,
        attemptLimit: Int,
        lockUntil: Instant,
    ) {
        val next = attempts + 1
        recordedFailures += next
        if (next >= attemptLimit) {
            attempts = 0
            snapshot = AccountSnapshot(snapshot.id, snapshot.hash, lockUntil)
        } else {
            attempts = next
        }
    }

    /** 자기 관리 교체가 쓰는 자리 — 실물에서는 같은 조건부 UPDATE 의 SET 절이다. */
    fun replaceHashForSelf(replacement: PassphraseHash) {
        snapshot = AccountSnapshot(snapshot.id, replacement, null)
    }

    /**
     * 확정 포트의 fake 가 쓰는 자리 — 실물에서는 이것이 조건부 UPDATE 한 문장이다(자격 조건 ·
     * 잠금 조건 · 행 잠금이 한 자리에 있다).
     */
    fun claim(
        verified: PassphraseHash,
        now: Instant,
    ): Boolean {
        val claimable = snapshot.hash.encoded == verified.encoded && snapshot.lockedUntil?.isAfter(now) != true
        if (claimable) {
            attempts = 0
            snapshot = AccountSnapshot(snapshot.id, snapshot.hash, null)
        }
        return claimable
    }

    /** 운영자 명령의 교체를 흉내 낸다 — 자격 조건이 실제로 갈리는 상황을 use case test 가 만든다. */
    fun replaceHash(next: PassphraseHash) {
        snapshot = AccountSnapshot(snapshot.id, next, snapshot.lockedUntil)
    }
}

/**
 * 로그인 확정의 fake — 실물의 **한 트랜잭션**을 단일 스레드 순서로 흉내 낸다. 직렬화 자체는
 * 여기서 재지 못한다(실 DB test 가 잰다) — 여기서 재는 것은 **조건**이다.
 */
class InMemorySignInCompletion(
    private val accounts: InMemoryAccountStore,
    private val sessions: InMemorySessionStore,
) : SignInCompletionPort {
    override fun complete(
        session: NewBrowserSession,
        verified: PassphraseHash,
        at: Instant,
    ): SignInWrite {
        if (!accounts.claim(verified, at)) return SignInWrite.CredentialMoved
        sessions.revokeAllOf(session.account, at)
        sessions.put(session)
        return SignInWrite.Applied
    }
}

/** 세션 저장의 in-memory 판 — 해시 키로만 색인한다(포트 서명이 원문을 받지 않는다). */
class InMemorySessionStore : BrowserSessionStorePort {
    private val rows: MutableMap<String, BrowserSessionSnapshot> = mutableMapOf()

    val openCount: Int get() = rows.size

    /** 확정 fake 가 폐기 뒤에 부른다 — 포트 표면에는 없다(실물에서 여는 자리는 확정 하나다). */
    fun put(session: NewBrowserSession) {
        rows[session.digest.hex] =
            BrowserSessionSnapshot(
                digest = session.digest,
                account = session.account,
                csrfDigest = session.csrfDigest,
                lastUsedAt = session.startedAt,
                idleExpiresAt = session.idleExpiresAt,
                absoluteExpiresAt = session.absoluteExpiresAt,
                revokedAt = null,
            )
    }

    override fun byDigest(digest: BrowserSessionDigest): BrowserSessionSnapshot? = rows[digest.hex]

    override fun touch(
        digest: BrowserSessionDigest,
        usedAt: Instant,
        idleExpiresAt: Instant,
    ) {
        rows[digest.hex]?.let { rows[digest.hex] = it.copyWith(lastUsedAt = usedAt, idleExpiresAt = idleExpiresAt) }
    }

    override fun revoke(
        digest: BrowserSessionDigest,
        at: Instant,
    ) {
        rows[digest.hex]?.let { rows[digest.hex] = it.copyWith(revokedAt = at) }
    }

    override fun revokeAllOf(
        account: AccountId,
        at: Instant,
    ) {
        rows
            .filterValues { it.account.value == account.value && it.revokedAt == null }
            .forEach { (key, row) -> rows[key] = row.copyWith(revokedAt = at) }
    }
}

/** `BrowserSessionSnapshot` 은 data class 가 아니다(값 획득 축을 좁게 두려고) — test 쪽 사본 helper. */
private fun BrowserSessionSnapshot.copyWith(
    lastUsedAt: Instant = this.lastUsedAt,
    idleExpiresAt: Instant = this.idleExpiresAt,
    revokedAt: Instant? = this.revokedAt,
): BrowserSessionSnapshot =
    BrowserSessionSnapshot(
        digest = digest,
        account = account,
        csrfDigest = csrfDigest,
        lastUsedAt = lastUsedAt,
        idleExpiresAt = idleExpiresAt,
        absoluteExpiresAt = absoluteExpiresAt,
        revokedAt = revokedAt,
    )

class InMemoryProvisioningStore : AccountProvisioningPort {
    private val byLogin: MutableMap<String, Pair<AccountId, PassphraseHash>> = mutableMapOf()
    private var nextId: Long = 1

    /** 「만든 것이 하나도 없다」를 test 가 볼 수 있게 — 포트 표면에는 없다(M15/15B 가 좁혔다). */
    val isEmpty: Boolean get() = byLogin.isEmpty()

    override fun existsWithLogin(login: LoginName): Boolean = byLogin.containsKey(login.value)

    override fun insert(
        login: LoginName,
        hash: PassphraseHash,
        at: Instant,
    ): AccountId {
        val id = AccountId(nextId)
        nextId += 1
        byLogin[login.value] = id to hash
        return id
    }

    override fun replaceHash(
        login: LoginName,
        hash: PassphraseHash,
        at: Instant,
    ): AccountId? {
        val existing = byLogin[login.value] ?: return null
        byLogin[login.value] = existing.first to hash
        return existing.first
    }

    fun hashOf(login: LoginName): PassphraseHash? = byLogin[login.value]?.second
}

/**
 * 열린 가입의 쓰기 fake(M15/15B) — 실물에서는 `ON CONFLICT DO NOTHING` 한 문장이다. 「읽고 나서
 * 쓴다」가 아니라 **쓰기 하나가 판정까지 한다**는 성질을 같은 모양으로 둔다.
 */
class InMemorySignUpStore : AccountSignUpPort {
    private val byLogin: MutableMap<String, Pair<AccountId, PassphraseHash>> = mutableMapOf()
    private var nextId: Long = 100

    val count: Int get() = byLogin.size

    override fun insertIfAbsent(
        login: LoginName,
        hash: PassphraseHash,
    ): AccountId? {
        if (byLogin.containsKey(login.value)) return null
        val id = AccountId(nextId)
        nextId += 1
        byLogin[login.value] = id to hash
        return id
    }

    fun hashOf(login: LoginName): PassphraseHash? = byLogin[login.value]?.second

    fun idOf(login: LoginName): AccountId? = byLogin[login.value]?.first
}

/**
 * 가입이 낸 계정을 **로그인 경로가 그대로 읽을 수 있게** 잇는 fake — 실물에서는 같은 `account`
 * 표다. 이 이음이 없으면 「가입 → 로그아웃 → 로그인」을 use case 층에서 잴 수 없다.
 */
class SignUpBackedAccountStore(
    private val signUps: InMemorySignUpStore,
) : AccountStorePort {
    override fun byLogin(login: LoginName): AccountSnapshot? {
        val id = signUps.idOf(login) ?: return null
        return AccountSnapshot(id, requireNotNull(signUps.hashOf(login)), null)
    }

    /** 가입 축의 이중체라 식별자 읽기는 쓰지 않는다 — 부르면 그 사실이 드러나게 둔다. */
    override fun byId(account: AccountId): AccountSnapshot? = null

    override fun registerFailure(
        account: AccountId,
        attemptLimit: Int,
        lockUntil: Instant,
    ) = Unit
}

/**
 * 가입이 만든 계정의 세션 확정 — 막 만든 행이라 자격 조건이 늘 성립한다(실물에서는 그 조건이
 * `WHERE passphrase_hash = ?` 다). 조건이 **깨지는** 쪽은 아래 [ContendedCompletion] 이 든다.
 */
class SignUpBackedCompletion(
    private val sessions: InMemorySessionStore,
) : SignInCompletionPort {
    override fun complete(
        session: NewBrowserSession,
        verified: PassphraseHash,
        at: Instant,
    ): SignInWrite {
        sessions.revokeAllOf(session.account, at)
        sessions.put(session)
        return SignInWrite.Applied
    }
}

/** 확정이 늘 경합으로 끝나는 fake — 「계정은 섰는데 세션이 서지 않았다」 갈래를 만든다. */
class ContendedCompletion : SignInCompletionPort {
    override fun complete(
        session: NewBrowserSession,
        verified: PassphraseHash,
        at: Instant,
    ): SignInWrite = SignInWrite.Contended
}

/**
 * 자기 관리 쓰기의 이중체 — 실물과 **같은 행 조건** 위에 선다(자격이 그대로 · 잠기지 않음 ·
 * 닫히지 않음). 조건이 깨지면 아무것도 바꾸지 않고 세션도 그대로다.
 *
 * [contended] 로 경합 갈래를 세울 수 있다 — use case 가 그 갈래를 거부로 접는지 재는 자리다.
 */
class InMemorySelfWrite(
    private val accounts: InMemoryAccountStore,
    private val sessions: InMemorySessionStore,
) : AccountSelfWritePort {
    var contended: Boolean = false

    /** 교체된 해시 — 「무엇으로 바뀌었나」를 use case test 가 단언한다. */
    var replaced: PassphraseHash? = null

    override fun replacePassphrase(
        account: AccountId,
        verified: PassphraseHash,
        replacement: PassphraseHash,
        at: Instant,
    ): SelfWrite =
        applied(account, verified, at) {
            replaced = replacement
            accounts.replaceHashForSelf(replacement)
        }

    override fun close(
        account: AccountId,
        verified: PassphraseHash,
        at: Instant,
    ): SelfWrite = applied(account, verified, at) { accounts.closed = true }

    private fun applied(
        account: AccountId,
        verified: PassphraseHash,
        at: Instant,
        change: () -> Unit,
    ): SelfWrite =
        when {
            contended -> {
                SelfWrite.Contended
            }

            accounts.byId(account)?.hash?.encoded != verified.encoded -> {
                SelfWrite.CredentialMoved
            }

            else -> {
                change()
                sessions.revokeAllOf(account, at)
                SelfWrite.Applied
            }
        }
}

/**
 * 접근 정책 한 벌 — **test 가 둘이 됐을 때 공유 자리로 옮겼다**(중복 래칫). 값은 거동을 재는 데
 * 쓰이는 창·상한이고, 두 test 가 같은 창을 전제하므로 사본을 두면 한쪽만 고쳐지는 날 두 파일의
 * 단언이 서로 다른 세계를 잰다.
 */
val TEST_ACCESS_POLICY: BrowserAccessPolicyData =
    BrowserAccessPolicyData(
        idleWindow = Duration.ofMinutes(30),
        absoluteWindow = Duration.ofHours(12),
        maxFailedAttempts = 5,
        lockWindow = Duration.ofMinutes(15),
        hashCost = 12,
        lockWait = Duration.ofMillis(500),
    )
