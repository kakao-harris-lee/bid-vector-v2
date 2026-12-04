package bidvector.adapters.evaluationsnapshot

import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.workflow.evaluation.EvaluationSnapshotWrite
import bidvector.workflow.evaluation.SnapshotMlAxes
import bidvector.workflow.evaluation.SnapshotMlState
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import java.sql.SQLException
import java.time.Instant
import org.junit.jupiter.api.Test

/**
 * 얼린 평가의 저장소(M17/17D ①) — V32 의 표와 어댑터 매핑이 **서로를 잡는지**를 재는 자리다.
 *
 * 축 여섯.
 *  ① **왕복 등식** — 적은 스냅샷과 읽어 낸 스냅샷이 같은 값이다. nullable 칸을 전부 채운 극과 전혀
 *    채우지 않은 극 둘로 잰다(빈 행만으로는 바인더가 한 칸을 빼먹어도 양쪽이 `null` 이라 초록이다).
 *  ② **마지막을 읽는다** — 같은 공고를 여러 번 평가하면 평가 시각이 가장 늦은 행이다.
 *  ③ **계정 격리** — 남의 계정이 얼린 행은 **없는 것과 같다**(`null`).
 *  ④ **멱등 무해**(R-2) — 같은 correlation ID 로 다시 적으면 예외가 아니라 `AlreadyStored` 이고 행이
 *    늘지 않는다. 그 통로가 닫혀 있지 않으면 재시도가 요청을 500 으로 만든다.
 *  ⑤ **추가 전용** — 소유자 연결로도 UPDATE 는 트리거가 거부한다(앱 역할의 권한 부재가 첫 겹,
 *    트리거가 둘째 겹).
 *  ⑥ **적재 시각을 앱이 지정할 수 없다** — INSERT 권한이 열 단위이고 `created_at` 과 `id` 가 그 집합
 *    밖이다. 지정할 수 있으면 먼 미래로 적어 보존 cutoff 를 영영 지나지 않는 행을 만들 수 있다.
 *
 * 표 비우기는 기반 하네스가 `account` 를 `TRUNCATE … CASCADE` 할 때 함께 한다(이 표가 그 계정을 FK 로
 * 참조한다) — 기반 클래스의 목록을 건드리지 않는다.
 */
class JdbcEvaluationSnapshotStoreTest : PersistenceTestSupport() {
    @Test
    fun `nullable 칸을 전부 채운 스냅샷이 값으로 왕복한다`() {
        val account = testAccount()
        val snapshot = reachedSnapshot()

        store().store(account, snapshot) shouldBe EvaluationSnapshotWrite.Stored
        store().latest(account, snapshot.notice) shouldBe snapshot
    }

    @Test
    fun `사다리에 이르지 못한 스냅샷도 값으로 왕복한다`() {
        val account = testAccount()
        val snapshot = notReachedSnapshot()

        store().store(account, snapshot) shouldBe EvaluationSnapshotWrite.Stored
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
        store().store(account, newer)
        store().store(account, older)

        store().latest(account, notice) shouldBe newer
    }

    @Test
    fun `남의 계정이 얼린 평가는 없는 것과 같다`() {
        val owner = testAccount()
        val other = seedAccount(OTHER_SNAPSHOT_LOGIN)
        val snapshot = reachedSnapshot()
        store().store(owner, snapshot)

        store().latest(other, snapshot.notice) shouldBe null
    }

    @Test
    fun `같은 correlation ID 로 다시 적으면 행이 늘지 않고 이미 적혔다고 답한다`() {
        val account = testAccount()
        val snapshot = reachedSnapshot()

        store().store(account, snapshot) shouldBe EvaluationSnapshotWrite.Stored
        store().store(account, snapshot) shouldBe EvaluationSnapshotWrite.AlreadyStored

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

        store().store(owner, snapshot) shouldBe EvaluationSnapshotWrite.Stored
        store().store(other, snapshot) shouldBe EvaluationSnapshotWrite.Stored

        rowCount() shouldBe 2
        store().latest(owner, snapshot.notice) shouldBe snapshot
        store().latest(other, snapshot.notice) shouldBe snapshot
    }

    @Test
    fun `소유자 연결의 UPDATE 도 트리거가 거부한다`() {
        val account = testAccount()
        store().store(account, reachedSnapshot())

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

        store().store(account, snapshot) shouldBe EvaluationSnapshotWrite.Stored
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

        store().store(testAccount(), rejected) shouldBe EvaluationSnapshotWrite.Failed

        withClue("거부된 행이 남지 않는다") { rowCount() shouldBe before }
    }

    private fun store() = JdbcEvaluationSnapshotStore(dataSource())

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
