package bidvector.adapters.evaluation

import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.sharedkernel.NoticeRound
import java.sql.Connection
import java.sql.ResultSet
import javax.sql.DataSource

/**
 * [PromotedOpeningKeys] 의 JDBC 구현(M16/16B D-5) — canonical `opening_result` 의 키를 서버 커서로
 * 훑는다.
 *
 * **커서가 서는 조건 둘을 함께 둔다**: PostgreSQL 드라이버는 `autoCommit` 이 켜져 있으면
 * `fetchSize` 를 **무시하고 전 행을 클라이언트 버퍼로 당긴다**. 둘 중 하나만 두면 「흘려 센다」가
 * 조용히 거짓이 되고(드라이버의 버퍼가 곧 전건 리스트다) 그 거짓은 행이 몇 만 줄 쌓인 날에만 보인다.
 *
 * **읽기 전용 트랜잭션이다** — `isReadOnly` 를 켜면 이 연결로 들어온 쓰기는 **서버가** 거부한다.
 * 「쓰기 0」을 호출 꼴로 세는 대신 연결의 성질로 둔다.
 *
 * 정렬은 기본 키 그대로다 — 같은 DB 상태에서 매일 같은 순서가 나오고(계수는 순서에 의존하지
 * 않지만 로그를 되짚을 수 있다) 기본 키 색인을 그대로 타므로 정렬 비용이 없다.
 */
class JdbcPromotedOpeningKeys(
    private val dataSource: DataSource,
    private val fetchSize: Int,
) : PromotedOpeningKeys {
    init {
        require(fetchSize > 0) { "fetchSize 는 양수여야 한다 — 0 은 「전 행을 당긴다」는 뜻이다: $fetchSize" }
    }

    override fun forEach(action: (NoticeId) -> Unit) {
        dataSource.connection.use { connection ->
            connection.autoCommit = false
            connection.isReadOnly = true
            try {
                scan(connection, action)
            } finally {
                // 읽기 전용이라 커밋할 것이 없다 — 커서를 닫고 트랜잭션을 끝낸다.
                connection.rollback()
            }
        }
    }

    private fun scan(
        connection: Connection,
        action: (NoticeId) -> Unit,
    ) {
        connection.prepareStatement(SELECT_PROMOTED_OPENING_KEYS).use { statement ->
            statement.fetchSize = fetchSize
            statement.executeQuery().use { rows ->
                while (rows.next()) {
                    action(keyOf(rows))
                }
            }
        }
    }

    private fun keyOf(rows: ResultSet): NoticeId =
        NoticeId(
            NoticeNumber(rows.getString("notice_number")),
            NoticeRound(rows.getString("notice_round")),
        )

    private companion object {
        const val SELECT_PROMOTED_OPENING_KEYS =
            """
            SELECT notice_number, notice_round
            FROM opening_result
            ORDER BY notice_number, notice_round
            """
    }
}
