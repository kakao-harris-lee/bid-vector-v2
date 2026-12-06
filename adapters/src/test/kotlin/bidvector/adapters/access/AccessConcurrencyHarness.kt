package bidvector.adapters.access

import bidvector.workflow.access.BrowserAccessPolicyData
import bidvector.workflow.access.BrowserSessionKey
import bidvector.workflow.access.BrowserSessionKeySource
import bidvector.workflow.access.ClearPassphrase
import bidvector.workflow.access.LoginName
import bidvector.workflow.access.PassphraseHash
import bidvector.workflow.access.PassphraseHasher
import bidvector.workflow.strategy.Clock
import io.kotest.matchers.shouldBe
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 동시성 측정의 **하네스 한 자리**(M17/17E 수정 라운드 1 — `AccessTestPolicies` 와 같은 사유로
 * 뽑았다).
 *
 * 여기 있는 것은 전부 「언제·어떻게 만나게 하는가」의 도구다: 멈출 수 있는 해시기, 출발을
 * 맞추는 장벽, 그 둘이 서는 정책 값과 시한. **무엇을 단언하는가는 test class 가 든다** — 그
 * 가름이 이 파일의 경계이고, 축이 늘 때 class 가 커지는 대신 이 자리가 공유된다.
 */
internal val ACCOUNT = LoginName("concurrent-access-test-operator")
internal const val RIGHT = "concurrent-access-test-fixture-value"
internal const val WRONG = "concurrent-access-test-fixture-value-other"
internal const val NEXT = "concurrent-access-test-fixture-value-rotated"

/** 실 KDF 를 쓰되 느리지 않게 — 이 test 가 재는 축은 비용이 아니라 **동시성**이다. */
internal const val CONCURRENCY_HASH_COST = 10

/** 상한보다 작다 — 「계수가 K 올랐다」를 잠금과 섞이지 않게 재려면 상한 아래여야 한다. */
internal const val SIMULTANEOUS_FAILURES = 4

/** 둘이면 충분하다 — 「직렬화가 없으면 둘이 산다」를 재는 데 더 많은 스레드가 보태는 것이 없다. */
internal const val SIMULTANEOUS_LOGINS = 2

/** 결과 불변식의 보조 반복 — 결정성은 위 잠금 test 가 지고 이쪽은 되풀이로 거든다. */
internal const val CONCURRENT_LOGIN_ROUNDS = 5

/** 대기 상한 위의 여유 — KDF 한 번과 왕복 몇 번이 그 안에 든다. */
internal val LOCK_WAIT_SLACK: Duration = Duration.ofSeconds(5)

/**
 * 상한이 사라지면 이 test 는 **끝나지 않는다**(실측: 변이 아래에서 exit 124). `check` job 에
 * `timeout-minutes` 가 없어 CI 기본값은 360분이라, 그 회귀가 6시간 뒤에야 드러난다
 * (verifier r3 R3-1). JUnit 시한을 달아 **즉시 붉어지게** 한다 — 정상 경로는 상한(500ms) + KDF
 * 몇 번이라 이 값의 발끝에도 닿지 않는다.
 *
 * **`SEPARATE_THREAD` 가 아니면 소용이 없다**(변이로 실측했다). JUnit 의 기본 시한 모드는
 * `SAME_THREAD` 이고, 그것은 test 가 **돌아온 뒤에** 걸린 시간을 보는 사후 판정이다 — 블록된
 * JDBC 호출은 돌아오지 않으므로 영원히 판정되지 않는다. 별도 스레드 모드는 시한이 지나면
 * 본체가 끝나기를 기다리지 않고 실패로 **끊는다**.
 */
internal const val LOCK_TEST_TIMEOUT_SECONDS = 30L

internal const val MILLIS_PER_SECOND = 1_000L

/**
 * 홀더가 잠금을 쥐는 **상한**. 정상 경로의 대기(상한 500ms + KDF 한 번)보다 넉넉히 길어야
 * 「상한에 걸려 거부됐다」와 「홀더가 먼저 놓아 통과했다」가 구별되고, [LOCK_TEST_TIMEOUT_SECONDS]
 * 보다는 짧아야 **시한이 스레드를 버리기 전에** 잠금이 풀린다. 그 두 부등식을
 * [requireSelfTerminating] 이 코드로 센다(`MigrationLockTimeoutTest` 와 같은 관례 — 산문에만
 * 두면 값이 바뀔 때 조용히 깨진다).
 */
internal const val LOCK_HOLD_MS = 10_000L

internal fun requireSelfTerminating() {
    require(LOCK_HOLD_MS > CONCURRENCY_POLICY.lockWait.toMillis()) {
        "홀더가 대기 상한보다 먼저 놓으면 「상한에 걸렸다」를 「통과했다」와 가를 수 없다"
    }
    require(LOCK_HOLD_MS < LOCK_TEST_TIMEOUT_SECONDS * MILLIS_PER_SECOND) {
        "홀더가 시한보다 늦게 놓으면 버려진 스레드가 잠금을 쥔 채 남아 다음 test 가 막힌다"
    }
}

/**
 * 두 스레드를 **난수 발급 자리에서** 만나게 하는 장벽. 그 자리를 고른 이유는 확정 호출
 * **직전**이라 사이에 느린 일(KDF)이 없다는 것이다 — 둘이 같은 순간 확정으로 들어간다.
 */
internal class BarrierKeySource(
    parties: Int,
    private val label: String,
) : BrowserSessionKeySource {
    private val barrier = CyclicBarrier(parties)
    private val issued = AtomicInteger()

    override fun newKey(): BrowserSessionKey {
        val ordinal = issued.incrementAndGet()
        barrier.await(JOIN_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        return BrowserSessionKey("barrier-$label-$ordinal")
    }
}

internal const val JOIN_TIMEOUT_SECONDS = 60L

internal val CONCURRENCY_POLICY =
    BrowserAccessPolicyData(
        idleWindow = Duration.ofMinutes(30),
        absoluteWindow = Duration.ofHours(12),
        maxFailedAttempts = 5,
        lockWindow = Duration.ofMinutes(15),
        hashCost = CONCURRENCY_HASH_COST,
        lockWait = Duration.ofMillis(500),
    )

internal class FixedClock(
    private val instant: Instant,
) : Clock {
    override fun now(): Instant = instant
}

/**
 * 검증 한가운데에서 멈출 수 있는 해시기 — **늦게 끝난 요청**을 결정적으로 만든다. 실 KDF 를
 * 감싸므로 검증 결과 자체는 실물과 같고, 바뀌는 것은 「언제 끝나는가」뿐이다.
 */
internal class GatedPassphraseHasher(
    private val delegate: PassphraseHasher,
) : PassphraseHasher {
    private val entered = CountDownLatch(1)
    private val release = CountDownLatch(1)

    override fun hash(clear: ClearPassphrase): PassphraseHash = delegate.hash(clear)

    override fun verify(
        clear: ClearPassphrase,
        hash: PassphraseHash,
    ): Boolean {
        entered.countDown()
        release.await(JOIN_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        return delegate.verify(clear, hash)
    }

    /** 계정을 이미 읽었고 검증 안에 들어왔다 — 이 시점 뒤의 상태 변화가 「늦은 요청」의 전제다. */
    fun awaitEntry() {
        entered.await(JOIN_TIMEOUT_SECONDS, TimeUnit.SECONDS) shouldBe true
    }

    fun release() = release.countDown()
}
