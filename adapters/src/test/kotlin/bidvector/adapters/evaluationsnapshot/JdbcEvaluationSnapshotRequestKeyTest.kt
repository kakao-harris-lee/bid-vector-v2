package bidvector.adapters.evaluationsnapshot

import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.workflow.evaluation.EvaluationSnapshotWrite
import bidvector.workflow.evaluation.SnapshotMlAxes
import bidvector.workflow.evaluation.SnapshotMlState
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 얼린 평가의 **요청 키 멱등**(M17/17D · codex r3 R3) — 축 ④' 의 자리다.
 *
 * 형제 클래스([JdbcEvaluationSnapshotStoreTest])가 왕복·격리·추가 전용·제약 거부를 재고, 이 클래스는
 * 「**같은 요청을 두 번 받았을 때**」만 잰다. 두 축을 한 파일에 두면 그 파일이 500 줄 한도를 넘는다.
 *
 * 다섯 자리.
 *  ① 같은 키의 둘째 쓰기는 행을 늘리지 않고 **첫 결과**를 남긴다(값까지 봐야 `DO UPDATE` 로 바뀐
 *    판을 가른다 — 행 수만으로는 덮어쓰기가 보이지 않는다).
 *  ② **적재 전에 실패한** 요청은 같은 키의 둘째 시도에서 적힌다(멱등이 「한 번만 받아 준다」로
 *    과잉이 되면 그 평가가 영영 적히지 않는다).
 *  ③ **음성 대조** — 키가 다르면 각자 한 행이다(이 자리가 없으면 ①이 「언제나 한 행」인 술어에서도
 *    초록이다).
 *  ④ **동시** 두 쓰기도 한 행이고 결과는 「삽입 하나 · 이미 적혔다 하나」다 — 이 축은 동시성으로만
 *    갈린다(select-then-insert 로 구현해도 직렬 test 는 전부 통과한다).
 *  ⑤ **값 획득 축** — 키를 아는 것이 남의 결과를 읽는 권한이 아니다.
 */
class JdbcEvaluationSnapshotRequestKeyTest : PersistenceTestSupport() {
    /**
     * **R3 ① — 응답만 유실된 요청을 같은 키로 다시 보내면 행이 하나고 첫 결과가 읽힌다.**
     *
     * 둘째 쓰기는 **다른 평가 결과**를 든다(운영자가 다시 누르는 사이 공고가 바뀌었을 수 있다).
     * 그래도 적힌 것은 첫 행이어야 한다 — 추가 전용 장부에서 「덮어쓰기 아님」은 행 수만으로
     * 보이지 않는다(값까지 봐야 `DO UPDATE` 로 바뀐 판을 가른다).
     */
    @Test
    fun `같은 요청 키로 다시 적으면 행이 늘지 않고 첫 결과가 그대로다`() {
        val account = testAccount()
        val key = freshRequestKey()
        val first = reachedSnapshot(correlationId = "corr-r3-first")
        val second = notReachedSnapshot(correlationId = "corr-r3-second")

        store().store(account, key, first) shouldBe EvaluationSnapshotWrite.Stored
        store().store(account, key, second) shouldBe EvaluationSnapshotWrite.AlreadyStored

        rowCount() shouldBe 1
        store().byRequestKey(account, key) shouldBe first
    }

    /**
     * **R3 ② — 적재 전에 실패한 요청을 같은 키로 다시 보내면 그때 적힌다.**
     *
     * 멱등 키가 「요청을 한 번만 받아 준다」로 과잉이 되면 첫 시도가 실패한 요청이 **영영 적히지
     * 않는다**(복원 화면이 영구 공백). 실패는 행을 남기지 않으므로 둘째 시도는 `Stored` 다.
     */
    @Test
    fun `적재가 실패한 요청은 같은 키의 둘째 시도에서 적힌다`() {
        val account = testAccount()
        val key = freshRequestKey()
        val rejected =
            reachedSnapshot(correlationId = "corr-r3-rejected").let {
                it.copy(ml = SnapshotMlAxes(state = SnapshotMlState.UNAVAILABLE, unavailableReason = null))
            }

        store().store(account, key, rejected) shouldBe EvaluationSnapshotWrite.Failed
        store().store(account, key, reachedSnapshot(correlationId = "corr-r3-retried")) shouldBe
            EvaluationSnapshotWrite.Stored

        rowCount() shouldBe 1
    }

    /**
     * **R3 ③ 음성 대조 — 키가 다르면 각자 한 행이다.** 다른 탭에서 새로 평가한 것은 재시도가
     * 아니다. 이 자리가 없으면 위 단언이 「언제나 한 행」인 술어에서도 초록이다.
     */
    @Test
    fun `키가 다른 두 평가는 각자 한 행이고 각자 자기 결과를 읽는다`() {
        val account = testAccount()
        val one = freshRequestKey()
        val other = freshRequestKey()
        val first = reachedSnapshot(correlationId = "corr-r3-tab-1")
        val second = notReachedSnapshot(correlationId = "corr-r3-tab-2")

        store().store(account, one, first) shouldBe EvaluationSnapshotWrite.Stored
        store().store(account, other, second) shouldBe EvaluationSnapshotWrite.Stored

        rowCount() shouldBe 2
        store().byRequestKey(account, one) shouldBe first
        store().byRequestKey(account, other) shouldBe second
    }

    /**
     * **R3 ④ — 같은 키의 동시 두 쓰기 가운데 하나만 적힌다.** 이 축은 동시성으로만 갈린다:
     * 멱등을 「읽어 보고 없으면 쓴다」로 구현해도 직렬 test 는 전부 통과하고, 그때 둘째는 유일
     * 제약 위반으로 **실패**가 된다(계약은 실패가 아니라 「이미 적혔다」다 — 운영자의 두 탭이 같은
     * 요청에 대해 한쪽은 오류를 보는 자리).
     */
    @Test
    fun `같은 키를 동시에 적어도 행은 하나다 — 삽입 하나와 이미 적혔다 하나`() {
        val account = testAccount()
        val key = freshRequestKey()
        val barrier = CyclicBarrier(CONCURRENT_WRITERS)
        val pool = Executors.newFixedThreadPool(CONCURRENT_WRITERS)

        val outcomes =
            try {
                (0 until CONCURRENT_WRITERS)
                    .map { index ->
                        pool.submit<EvaluationSnapshotWrite> {
                            barrier.await(BARRIER_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                            store().store(account, key, reachedSnapshot(correlationId = "corr-r3-race-$index"))
                        }
                    }.map { it.get(TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS) }
            } finally {
                pool.shutdownNow()
            }

        outcomes shouldContainExactlyInAnyOrder
            listOf(EvaluationSnapshotWrite.Stored, EvaluationSnapshotWrite.AlreadyStored)
        rowCount() shouldBe 1
    }

    /**
     * **R3 값 획득 축 — 요청 키를 아는 것은 남의 결과를 읽는 권한이 아니다.** 키는 요청자가 짓는
     * 값이라 추측·유출 둘 다 가능하다고 보아야 한다: 그 값만으로 읽히면 「남의 평가 결과」가
     * 통째로 새는 통로가 된다(계정 술어가 서명에 있는 이유).
     */
    @Test
    fun `남의 계정 키로는 그 평가 결과가 보이지 않는다`() {
        val owner = testAccount()
        val other = seedAccount(OTHER_SNAPSHOT_LOGIN)
        val key = freshRequestKey()
        store().store(owner, key, reachedSnapshot()) shouldBe EvaluationSnapshotWrite.Stored

        store().byRequestKey(other, key) shouldBe null
        withClue("음성 대조 — 주인에게는 보인다(단언이 공허하지 않다)") {
            store().byRequestKey(owner, key) shouldBe reachedSnapshot()
        }
    }

    /**
     * **유일 제약의 범위가 계정이라는 것을 거동으로 잰다**(verifier r4-F4). 그 사실은 지금까지
     * index **정의 문자열** test 로만 섰다 — 범위가 전역이면 한 계정이 키를 선점해 **남의 적재를
     * 막는 통로**가 되고(계약 R-2 의 사유), 그 통로는 문자열이 아니라 두 계정의 쓰기로 드러난다.
     */
    @Test
    fun `남이 쓴 요청 키로 내 평가도 적힌다 — 유일 제약의 범위는 계정이다`() {
        val owner = testAccount()
        val other = seedAccount(OTHER_SNAPSHOT_LOGIN)
        val key = freshRequestKey()
        val ownerSnapshot = reachedSnapshot(correlationId = "corr-r4-scope-owner")
        val otherSnapshot = notReachedSnapshot(correlationId = "corr-r4-scope-other")

        store().store(owner, key, ownerSnapshot) shouldBe EvaluationSnapshotWrite.Stored
        withClue("남의 키가 내 적재를 막았다 — 제약의 범위가 전역이다") {
            store().store(other, key, otherSnapshot) shouldBe EvaluationSnapshotWrite.Stored
        }

        rowCount() shouldBe 2
        withClue("각자 자기 행을 읽지 못한다") {
            store().byRequestKey(owner, key) shouldBe ownerSnapshot
            store().byRequestKey(other, key) shouldBe otherSnapshot
        }
    }

    /**
     * **키 없는 요청 둘은 서로 다른 행이다**(운영자 결정 2026-12-05 H4). 열이 NULL 을 받고, 유일
     * 제약이 PostgreSQL 기본 `NULLS DISTINCT` 라 NULL 여럿이 충돌하지 않는다 — 그래서 키를 보내지
     * 않는 옛 번들의 평가가 **적히기는 한다**(멱등만 서지 않는다). 둘 중 하나라도 어긋나면 그
     * 요청의 적재가 통째로 실패하고 되살림이 영구 공백이 된다.
     *
     * **음성 대조는 위 ①** 이다(같은 **non-null** 키의 둘째 쓰기는 `AlreadyStored` 로 접힌다) —
     * 그것이 없으면 이 단언은 「제약이 아예 없다」에서도 초록이다.
     */
    @Test
    fun `요청 키 없이 적은 평가 둘은 각자 한 행이다 — NULL 은 서로 다르다`() {
        val account = testAccount()
        val first = reachedSnapshot(correlationId = "corr-h4-nokey-1")
        val second = notReachedSnapshot(correlationId = "corr-h4-nokey-2")

        store().store(account, null, first) shouldBe EvaluationSnapshotWrite.Stored
        withClue("둘째 키 없는 적재가 멱등으로 접혔다 — 제약이 NULL 을 같은 값으로 봤다") {
            store().store(account, null, second) shouldBe EvaluationSnapshotWrite.Stored
        }

        rowCount() shouldBe 2
        withClue("공고 축 되읽기가 키 없는 행을 못 본다 — 되살림이 공백이다") {
            store().latest(account, first.notice) shouldNotBe null
        }
    }

    private fun store() = JdbcEvaluationSnapshotStore(dataSource())

    private fun rowCount(): Int = snapshotRowCount(dataSource())
}

/** 경합 쓰기 둘 — 같은 키의 동시 요청은 운영자의 두 탭이고, 둘이면 그 축이 갈린다. */
private const val CONCURRENT_WRITERS = 2
private const val BARRIER_TIMEOUT_SECONDS = 10L
private const val TASK_TIMEOUT_SECONDS = 30L
