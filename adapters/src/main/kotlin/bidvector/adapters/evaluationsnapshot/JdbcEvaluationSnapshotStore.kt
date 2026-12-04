package bidvector.adapters.evaluationsnapshot

import bidvector.adapters.persistence.ConnectionSource
import bidvector.adapters.persistence.DataSourceConnectionSource
import bidvector.procurement.NoticeId
import bidvector.sharedkernel.AccountId
import bidvector.workflow.evaluation.EvaluationSnapshot
import bidvector.workflow.evaluation.EvaluationSnapshotStorePort
import bidvector.workflow.evaluation.EvaluationSnapshotWrite
import java.sql.SQLException
import javax.sql.DataSource

/**
 * 얼린 평가의 저장소(M17/17D ①) — **추가 전용 INSERT 하나와 복원 SELECT 하나**다.
 *
 * **쓰기 실패를 값으로 낸다**(계약 D-17D-10, R-3). `JdbcNotificationInbox` 의 규약을 그대로 잇는다:
 * 좁은 예외 타입([SQLException]) 만 잡아 [EvaluationSnapshotWrite.Failed] 로 옮기고 그 밖의 예외는
 * 그대로 나간다(버그를 「저장 실패」로 위장하지 않는다). 평가는 이미 끝났고 그 결과는 유효하다 —
 * 잃은 것은 「다음에 복원할 수 있다」뿐이므로, 그 사실을 **응답의 사유 칸**이 든다.
 *
 * **고치는 operation 이 없다.** 포트에도 없고 이 class 에도 없다. 그 위에 V32 가 두 겹을 더 얹는다
 * (앱 역할에 UPDATE 권한 없음 · `BEFORE UPDATE` 트리거).
 */
class JdbcEvaluationSnapshotStore(
    private val connections: ConnectionSource,
) : EvaluationSnapshotStorePort {
    /** 조립이 쓰는 생성자 — `ConnectionSource` 는 adapters 안의 타입이다. */
    constructor(dataSource: DataSource) : this(DataSourceConnectionSource(dataSource))

    override fun store(
        account: AccountId,
        snapshot: EvaluationSnapshot,
    ): EvaluationSnapshotWrite =
        try {
            connections.withConnection { connection ->
                connection.prepareStatement(EvaluationSnapshotSql.INSERT).use { statement ->
                    EvaluationSnapshotBinder(statement, connection).bind(account, snapshot)
                    // `DO NOTHING` 이 걸리면 영향 행이 0 이다 — 재시도이고, 행은 늘지 않았다.
                    if (statement.executeUpdate() == 0) {
                        EvaluationSnapshotWrite.AlreadyStored
                    } else {
                        EvaluationSnapshotWrite.Stored
                    }
                }
            }
        } catch (_: SQLException) {
            EvaluationSnapshotWrite.Failed
        }

    override fun latest(
        account: AccountId,
        notice: NoticeId,
    ): EvaluationSnapshot? =
        connections.withConnection { connection ->
            connection.prepareStatement(EvaluationSnapshotSql.SELECT_LATEST).use { statement ->
                // 자리 번호를 리터럴로 적지 않는다 — 술어 순서를 고치는 편집이 번호 하나를 빼먹으면
                // 계정 술어가 조용히 다른 칸에 묶인다(쓰기 쪽 `EvaluationSnapshotBinder` 와 같은 이유).
                var slot = 0
                statement.setLong(++slot, account.value)
                statement.setString(++slot, notice.number.value)
                statement.setString(++slot, notice.round.value)
                statement.executeQuery().use { rs ->
                    if (rs.next()) readEvaluationSnapshot(rs) else null
                }
            }
        }
}
