package bidvector.adapters.evaluationsnapshot

import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.sharedkernel.AccountId
import bidvector.workflow.evaluation.EvaluationRequestKey
import bidvector.workflow.evaluation.EvaluationSnapshot
import bidvector.workflow.evaluation.EvaluationSnapshotWrite
import bidvector.workflow.evaluation.SnapshotMlAxes
import bidvector.workflow.evaluation.SnapshotMlState
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldNotBeIn
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.postgresql.util.PSQLException
import java.sql.SQLException
import java.time.Instant
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * 얼린 평가의 저장소(M17/17D ①) — V32 의 표와 어댑터 매핑이 **서로를 잡는지**를 재는 자리다.
 *
 * 축 여덟.
 *  ① **왕복 등식** — 적은 스냅샷과 읽어 낸 스냅샷이 같은 값이다. nullable 칸을 전부 채운 극과 전혀
 *    채우지 않은 극 둘로 잰다(빈 행만으로는 바인더가 한 칸을 빼먹어도 양쪽이 `null` 이라 초록이다).
 *  ② **마지막을 읽는다** — 같은 공고를 여러 번 평가하면 평가 시각이 가장 늦은 행이다.
 *  ③ **계정 격리** — 남의 계정이 얼린 행은 **없는 것과 같다**(`null`).
 *  ④ **correlation 유일 제약은 손상 방어다** — 같은 correlation ID 가 다른 요청 키로 오면 행이 늘지
 *    않고 **적재 실패**다(멱등은 ④' 의 요청 키가 진다).
 *  ④' **요청 키 멱등**(codex r3 R3) — 응답만 유실된 요청을 **같은 키로** 다시 보내도 행이 하나고,
 *    읽히는 것은 **첫 결과**다(둘째 평가 결과가 그 자리를 덮지 않는다). 키가 다르면 각자 한 행이고
 *    (음성 대조) 같은 키의 **동시** 둘도 한 행이다 — 그 축은 동시성으로만 갈린다(select-then-insert
 *    로 구현해도 직렬 test 는 전부 통과한다). 남의 계정 키로는 그 결과가 보이지 않는다.
 *  ⑤ **추가 전용** — 소유자 연결로도 UPDATE 는 트리거가 거부한다(앱 역할의 권한 부재가 첫 겹,
 *    트리거가 둘째 겹).
 *  ⑥ **적재 시각을 앱이 지정할 수 없다** — INSERT 권한이 열 단위이고 `created_at` 과 `id` 가 그 집합
 *    밖이다. 지정할 수 있으면 먼 미래로 적어 보존 cutoff 를 영영 지나지 않는 행을 만들 수 있다.
 *  ⑦ **모순 행 거부** — 「이르렀는데 탈락 단계가 있다」를 표가 받지 않는다(한쪽만 있어도).
 *  ⑧ **배열 원소의 바닥** — 배열 열 전수가 NULL 원소와 빈 문자열 원소를 거부한다.
 *
 * 표 비우기는 기반 하네스가 `account` 를 `TRUNCATE … CASCADE` 할 때 함께 한다(이 표가 그 계정을 FK 로
 * 참조한다) — 기반 클래스의 목록을 건드리지 않는다.
 */
class JdbcEvaluationSnapshotStoreTest : PersistenceTestSupport() {
    @Test
    fun `nullable 칸을 전부 채운 스냅샷이 값으로 왕복한다`() {
        val account = testAccount()
        val snapshot = reachedSnapshot()

        store().storeFresh(account, snapshot) shouldBe EvaluationSnapshotWrite.Stored
        store().latest(account, snapshot.notice) shouldBe snapshot
    }

    @Test
    fun `사다리에 이르지 못한 스냅샷도 값으로 왕복한다`() {
        val account = testAccount()
        val snapshot = notReachedSnapshot()

        store().storeFresh(account, snapshot) shouldBe EvaluationSnapshotWrite.Stored
        store().latest(account, snapshot.notice) shouldBe snapshot
    }

    @Test
    fun `같은 공고를 여러 번 평가하면 평가 시각이 가장 늦은 행을 읽는다`() {
        val account = testAccount()
        val notice = fixtureNotice()
        val older =
            notReachedSnapshot(
                notice = notice,
                correlationId = "corr-older",
                evaluatedAt = Instant.parse("2026-12-01T00:00:00Z"),
            )
        val newer =
            reachedSnapshot(
                notice = notice,
                correlationId = "corr-newer",
                evaluatedAt = Instant.parse("2026-12-02T00:00:00Z"),
            )

        // **늦은 것을 먼저 적는다** — 삽입 순서가 아니라 평가 시각이 고르는지를 가른다.
        store().storeFresh(account, newer)
        store().storeFresh(account, older)

        store().latest(account, notice) shouldBe newer
    }

    @Test
    fun `남의 계정이 얼린 평가는 없는 것과 같다`() {
        val owner = testAccount()
        val other = seedAccount(OTHER_SNAPSHOT_LOGIN)
        val snapshot = reachedSnapshot()
        store().storeFresh(owner, snapshot)

        store().latest(other, snapshot.notice) shouldBe null
    }

    /**
     * **멱등은 요청 키가 진다**(codex r3 R3) — 그래서 `ON CONFLICT` 의 추론 대상이 요청 키 제약
     * 하나이고, correlation 유일 제약은 **손상 방어**로 남는다. 서버가 요청마다 새로 만드는 값이라
     * 같은 correlation ID 가 **다른 요청 키로** 오는 일은 정상 경로에 없다: 그런 쓰기는 「이미
     * 적혔다」가 아니라 **적재 실패**다(그것을 멱등으로 삼키면 호출부가 요청 키로 읽어도 아무 행을
     * 찾지 못해 조용히 모순된 상태로 들어간다 — 그 사실이 사유 칸으로 나가야 한다).
     *
     * 행이 늘지 않는 것은 그대로 잰다 — 거부된 쓰기가 반쯤 남지 않는다.
     */
    @Test
    fun `같은 correlation ID 를 다른 요청 키로 적으면 행이 늘지 않고 적재 실패다`() {
        val account = testAccount()
        val snapshot = reachedSnapshot()

        store().storeFresh(account, snapshot) shouldBe EvaluationSnapshotWrite.Stored
        store().storeFresh(account, snapshot) shouldBe EvaluationSnapshotWrite.Failed

        rowCount() shouldBe 1
    }

    /**
     * 계정이 다르면 같은 correlation ID 도 **각자 한 행**이다 — 전역 UNIQUE 였다면 둘째 계정의 적재가
     * 「이미 적혔다」로 삼켜졌을 자리다(R-2 가 닫은 통로의 거동 증인).
     */
    @Test
    fun `계정이 다르면 같은 correlation ID 가 각자 한 행이다`() {
        val owner = testAccount()
        val other = seedAccount(OTHER_SNAPSHOT_LOGIN)
        val snapshot = reachedSnapshot()

        store().storeFresh(owner, snapshot) shouldBe EvaluationSnapshotWrite.Stored
        store().storeFresh(other, snapshot) shouldBe EvaluationSnapshotWrite.Stored

        rowCount() shouldBe 2
        store().latest(owner, snapshot.notice) shouldBe snapshot
        store().latest(other, snapshot.notice) shouldBe snapshot
    }

    @Test
    fun `소유자 연결의 UPDATE 도 트리거가 거부한다`() {
        val account = testAccount()
        store().storeFresh(account, reachedSnapshot())

        dataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                shouldThrow<SQLException> {
                    statement.executeUpdate("UPDATE evaluation_snapshot SET would_notify = false")
                }
            }
        }
    }

    @Test
    fun `앱 역할의 INSERT 열 집합에 적재 시각과 대리 키가 없다`() {
        val insertable = insertableColumns()

        insertable.contains("created_at") shouldBe false
        insertable.contains("id") shouldBe false
        insertable.contains("outcome") shouldBe true
        insertable.contains("account_id") shouldBe true
    }

    /**
     * 점수 문턱 탈락 — **점수 칸을 든 유일한 모양**이라 이 자리가 없으면 그 두 열과 두 짝 CHECK 의
     * 참 쪽이 아무 행도 지나지 않는다(라운드 4 실측: 이르른 fixture 가 점수를 들고 있었고 표가
     * 그 행을 거부했다 — 투영은 그 조합을 만들지 않는다).
     */
    @Test
    fun `점수 문턱에서 멈춘 스냅샷이 점수 칸까지 값으로 왕복한다`() {
        val account = testAccount()
        val snapshot = scoreDropSnapshot()

        store().storeFresh(account, snapshot) shouldBe EvaluationSnapshotWrite.Stored
        store().latest(account, snapshot.notice) shouldBe snapshot
    }

    /**
     * **R-3 — 적재 실패는 예외가 아니라 결과 값이고, 아무것도 적히지 않는다.**
     *
     * 실패를 **표가 만든다**: ML 축의 짝 CHECK(`UNAVAILABLE` 이면 사유가 있어야 한다)를 어기는
     * 조합을 넣는다. Kotlin 타입이 두 칸을 따로 들어 그 조합을 **만들 수 있고**(그래서 이 갈래가
     * 실재한다), SQL 이 그것을 거부한다 — 실패 값을 손으로 적으면 적재 경로를 지나지 않는다.
     *
     * 이 자리가 없으면 R-3 의 방어는 app 층의 메모리 이중체만 진다.
     */
    @Test
    fun `표가 거부하는 스냅샷은 적히지 않고 실패로 답한다`() {
        val before = rowCount()
        val rejected =
            reachedSnapshot(correlationId = "corr-rejected-1").let {
                it.copy(ml = SnapshotMlAxes(state = SnapshotMlState.UNAVAILABLE, unavailableReason = null))
            }

        store().storeFresh(testAccount(), rejected) shouldBe EvaluationSnapshotWrite.Failed

        withClue("거부된 행이 남지 않는다") { rowCount() shouldBe before }
    }

    /**
     * **표가 모순 행을 거부하는가**(codex r1 H10). 어댑터는 이런 행을 지을 수 없다 — 투영이
     * `NotReached` 에서만 단계·사유를 낸다. 그래서 이 자리는 **표 자신의 보증**을 잰다: 추가 전용
     * 장부의 바닥이라 어댑터를 지나지 않는 쓰기(운영 SQL · 뒤 slice 의 다른 경로)도 그 보증 안에
     * 있어야 한다.
     *
     * 행은 손으로 적지 않고 **적법한 행을 복제하며 두 칸만 바꿔치운다** — 열이 늘 때(이 라운드가
     * 둘 더한다) 손으로 적은 목록이 먼저 썩는다. 복제 기구 자신이 성립하는지는 마지막 양성
     * 대조가 잰다(그것 없이는 두 `shouldThrow` 가 **공허하게** 통과한다 — SQL 이 깨져도 예외다).
     */
    @Test
    fun `이르른 평가에 탈락 단계나 사유가 한쪽만 있어도 표가 거부한다`() {
        val account = testAccount()
        store().storeFresh(account, reachedSnapshot(correlationId = "corr-reached-base"))

        withClue("단계만 있는 행") {
            shouldThrow<SQLException> {
                cloneReachedRow("corr-stage-only", "drop_stage" to "'WATCH_GATE'")
            }
        }
        withClue("사유만 있는 행") {
            shouldThrow<SQLException> {
                cloneReachedRow("corr-reason-only", "drop_reason" to "'WATCH_GATE_REJECTED'")
            }
        }
        withClue("양성 대조 — 바꿔치우지 않은 복제는 적힌다(복제 기구가 성립한다)") {
            cloneReachedRow("corr-clone-ok")
            rowCount() shouldBe 2
        }
    }

    /**
     * **배열 원소의 바닥**(vr r1 F-6). 열린 어휘 배열은 낱말로 닫을 수 없지만 「원소가 NULL 이거나
     * 비어 있지 않다」는 닫을 수 있고, 그 둘이 읽기를 깨뜨린다 — NULL 원소는 복원 GET 을 500 으로
     * 만들고(`textArray` 의 `requireNotNull`) 빈 문자열은 화면에 이름 없는 면허로 나간다.
     *
     * 대상은 **카탈로그의 배열 열 전수**다 — 손으로 고르면 배열 열이 늘 때 그 열만 조용히 열린다.
     * 닫힌 어휘 배열 셋은 `<@ ARRAY[…]` 가 같은 둘을 이미 거부하므로(담김 술어는 NULL 원소와 어휘
     * 밖 `''` 를 둘 다 false 로 낸다) 이 단언은 일곱 열에 **같은 모양**으로 선다.
     *
     * **거부한 제약의 이름을 단언에 넣는다**(cr r2 L-5). 앞 판은 「예외가 났다」까지만 재서, 기저
     * 행의 **꼴 제약**이 먼저 거부하는 열에서는 그 열의 원소 방어를 지워도 초록이었다 — 실측:
     * `failed_watch_rules` 는 REACHED 기저에서 `…_reached_has_no_drop_detail` 이 먼저 거부한다.
     * 그래서 ① 그 열은 **NOT_REACHED 기저**에서 복제하고(그 꼴에서 자유로운 열이다) ② 거부한 제약이
     * **꼴 제약 둘 중 하나가 아님**을 단언한다. 열의 원소 방어를 지우면 둘 중 하나가 붉어진다.
     *
     * **공백만으로 된 원소는 닫지 않는다**: 원소마다 `btrim` 을 걸려면 부질의가 필요하고 CHECK 는
     * 부질의를 금한다. 그 자리는 소유자 연결(경계 ⓑ)만 닿는다.
     */
    @Test
    fun `모든 배열 열이 NULL 원소와 빈 문자열 원소를 거부한다`() {
        val account = testAccount()
        store().storeFresh(account, reachedSnapshot(correlationId = "corr-reached-base"))
        store().storeFresh(account, notReachedSnapshot(correlationId = "corr-not-reached-base"))
        val arrayColumns = arrayColumns()

        withClue("배열 열이 0 이면 이 단언은 공허하다") { arrayColumns.isEmpty() shouldBe false }
        arrayColumns.forEachIndexed { index, column ->
            val base = baseRowFor(column)
            withClue("$column — NULL 원소") {
                val rejecting = rejectingConstraint(base, "corr-null-$index", column to "ARRAY[NULL]::text[]")
                rejecting shouldNotBeIn SHAPE_CONSTRAINTS
            }
            withClue("$column — 빈 문자열 원소") {
                val rejecting = rejectingConstraint(base, "corr-blank-$index", column to "ARRAY['']::text[]")
                rejecting shouldNotBeIn SHAPE_CONSTRAINTS
            }
        }
        withClue("양성 대조 — 바꿔치우지 않은 복제는 적힌다(복제 기구가 성립한다)") {
            cloneRow("corr-reached-base", "corr-array-clone-ok")
            rowCount() shouldBe 3
        }
    }

    /**
     * 그 열이 **자유로운** 기저 행 — 탈락 상세 배열은 REACHED 꼴에서 `'{}'` 로 묶여 있고(짝 ①)
     * 판정 사유 배열은 NOT_REACHED 꼴에서 묶여 있다(짝 ③). 꼴 제약이 먼저 거부하면 그 열의 원소
     * 방어는 측정되지 않는다 — 조건은 **꼴 제약의 문면**에서 읽었고, 그 둘이 바뀌면 아래
     * `shouldNotBeIn` 이 붉어 이 선택이 낡은 것을 알린다.
     */
    private fun baseRowFor(column: String): String =
        if (column == "failed_watch_rules") "corr-not-reached-base" else "corr-reached-base"

    /** 복제가 **어느 제약에** 걸렸는가 — 이름이 없으면(제약 아닌 실패) 그 자리에서 드러난다. */
    private fun rejectingConstraint(
        base: String,
        correlationId: String,
        vararg overrides: Pair<String, String>,
    ): String {
        val failure = shouldThrow<SQLException> { cloneRow(base, correlationId, *overrides) }
        return (failure as PSQLException).serverErrorMessage?.constraint
            ?: throw AssertionError("제약 위반이 아닌 실패다: ${failure.message}")
    }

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

    private fun store() = JdbcEvaluationSnapshotStore(dataSource())

    /**
     * 요청 키를 **이 test 가 신경 쓰지 않는** 자리의 쓰기 — 키마다 새 값이라 멱등 제약이 다른 축의
     * 단언을 삼키지 않는다. 키를 재는 자리는 아래에서 키를 **직접** 든다.
     */
    private fun JdbcEvaluationSnapshotStore.storeFresh(
        account: AccountId,
        snapshot: EvaluationSnapshot,
    ): EvaluationSnapshotWrite = store(account, freshRequestKey(), snapshot)

    /**
     * 꼴만 맞춘 요청 키 — 난수를 쓰지 않는다(실패가 실행마다 다른 값으로 재현된다). V32 의 CHECK 와
     * `EvaluationRequestKey` 의 정규식을 지나는 최소 꼴이고, 수를 세어 서로 다르게 만든다.
     */
    private fun freshRequestKey(): EvaluationRequestKey =
        EvaluationRequestKey("00000000-0000-4000-8000-" + requestKeys.incrementAndGet().toString().padStart(12, '0'))

    /**
     * 적법한 REACHED 행 하나를 복제한다. `id`·`created_at` 은 표가 짓는 칸이라 투영에서 뺀다.
     * 열 목록은 **카탈로그에서** 온다(손으로 적은 목록은 열이 늘면 조용히 낡는다).
     */
    private fun cloneReachedRow(
        correlationId: String,
        vararg overrides: Pair<String, String>,
    ) = cloneRow("corr-reached-base", correlationId, *overrides)

    private fun cloneRow(
        base: String,
        correlationId: String,
        vararg overrides: Pair<String, String>,
    ) {
        // **요청 키도 바꿔 적는다** — 복제가 원본의 키를 그대로 들면 새 유일 제약이 먼저 거부해
        // 재려던 CHECK 를 지나지 않는다(양성 대조가 그 사실을 붉게 낸다).
        val assigned =
            mapOf(
                "correlation_id" to "'$correlationId'",
                "request_key" to "'${freshRequestKey().value}'",
                *overrides,
            )
        val columns = tableColumns() - setOf("id", "created_at")
        val projection = columns.map { assigned[it] ?: it }
        dataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.executeUpdate(
                    "INSERT INTO evaluation_snapshot (${columns.joinToString()}) " +
                        "SELECT ${projection.joinToString()} FROM evaluation_snapshot " +
                        "WHERE correlation_id = '$base'",
                )
            }
        }
    }

    private fun arrayColumns(): List<String> =
        dataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                statement
                    .executeQuery(
                        "SELECT column_name FROM information_schema.columns " +
                            "WHERE table_name = 'evaluation_snapshot' AND data_type = 'ARRAY' " +
                            "ORDER BY ordinal_position",
                    ).use { rows ->
                        val names = mutableListOf<String>()
                        while (rows.next()) names += rows.getString(1)
                        names
                    }
            }
        }

    private fun tableColumns(): List<String> =
        dataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                statement
                    .executeQuery(
                        "SELECT column_name FROM information_schema.columns " +
                            "WHERE table_name = 'evaluation_snapshot' ORDER BY ordinal_position",
                    ).use { rows ->
                        val names = mutableListOf<String>()
                        while (rows.next()) names += rows.getString(1)
                        names
                    }
            }
        }

    private fun rowCount(): Int =
        dataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery("SELECT count(*) FROM evaluation_snapshot").use { rows ->
                    rows.next()
                    rows.getInt(1)
                }
            }
        }

    private fun insertableColumns(): Set<String> =
        dataSource().connection.use { connection ->
            connection
                .createStatement()
                .use { statement ->
                    statement
                        .executeQuery(
                            "SELECT column_name FROM information_schema.column_privileges " +
                                "WHERE table_name = 'evaluation_snapshot' AND privilege_type = 'INSERT' " +
                                "AND grantee = 'bidvector_app'",
                        ).use { rows ->
                            val names = mutableSetOf<String>()
                            while (rows.next()) names += rows.getString(1)
                            names
                        }
                }
        }
}

/**
 * **꼴 제약 둘** — 상태에 따라 어느 배열이 비어야 하는지를 정한다(짝 ① · ③). 원소 방어를 재는
 * 단언은 이 둘에 걸려서는 안 된다: 그때 거부한 것은 그 열의 원소 방어가 아니라 행의 꼴이다.
 */
/** 경합 쓰기 둘 — 같은 키의 동시 요청은 운영자의 두 탭이고, 둘이면 그 축이 갈린다. */
private const val CONCURRENT_WRITERS = 2
private const val BARRIER_TIMEOUT_SECONDS = 10L
private const val TASK_TIMEOUT_SECONDS = 30L

/** 요청 키 순번 — class 바깥이라 test 사이에서도 값이 겹치지 않는다. */
private val requestKeys = AtomicLong()

private val SHAPE_CONSTRAINTS =
    listOf(
        "evaluation_snapshot_reached_has_no_drop_detail",
        "evaluation_snapshot_not_reached_has_no_verdict_reason",
    )
