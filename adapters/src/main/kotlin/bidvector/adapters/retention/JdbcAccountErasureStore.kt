package bidvector.adapters.retention

import bidvector.adapters.persistence.ConnectionSource
import bidvector.adapters.persistence.OwnTransactionConnectionSource
import bidvector.sharedkernel.AccountId
import bidvector.workflow.retention.AccountErasure
import bidvector.workflow.retention.AccountErasureStorePort
import bidvector.workflow.retention.TableDependency
import java.sql.Connection
import java.sql.SQLException
import java.sql.Timestamp
import java.time.Instant
import javax.sql.DataSource

/**
 * 배선이 쥐는 **유일한 공개 자리** — 구현 class 와 레지스트리는 `internal` 로 남는다.
 *
 * 공급원이 [OwnTransactionConnectionSource] 인 것이 계약이다: 빌림 하나가 트랜잭션 하나이고,
 * 그래서 「계정 하나 = 한 트랜잭션」이 조립에서 성립한다.
 */
fun accountErasureStore(dataSource: DataSource): AccountErasureStorePort =
    JdbcAccountErasureStore(OwnTransactionConnectionSource(dataSource))

/** 닫힌 계정을 고르는 질의 — 창이 지난 것만. 순서는 **결정적**이어야 보고가 비교된다. */
private const val SELECT_CLOSED_BEFORE =
    "SELECT id FROM account WHERE closed_at IS NOT NULL AND closed_at <= ? ORDER BY id"

/**
 * 탈퇴 파기의 저장 경계(M17/17E) — **소유자 연결 위에서만** 선다.
 *
 * 지우는 대상과 그 소유 열은 [ACCOUNT_ERASURE_RULES] 하나가 낸다. 이 클래스가 표 이름을 따로
 * 적지 않는 것이 요점이다: 분류와 실행이 **같은 출처**라, 분류를 고치면 실행이 따라오고
 * 분류를 빠뜨리면 카탈로그 술어가 먼저 붉는다.
 *
 * **계정 하나가 한 트랜잭션**이다 — 중간에 터지면 그 계정의 삭제가 통째로 롤백된다. 실패를
 * 예외로 올리지 않고 값으로 내는 것은 run 이 다음 계정으로 가야 하기 때문이다(한 계정의 사고가
 * 그날 전체를 멈추면 「아무도 안 지워졌다」가 조용히 쌓인다).
 */
internal class JdbcAccountErasureStore(
    private val connections: ConnectionSource,
) : AccountErasureStorePort {
    override fun erasureTargets(): List<String> = ERASED_TABLES.keys.toList()

    override fun dependencies(): Set<TableDependency> =
        connections.withConnection { connection ->
            readForeignKeyEdges(connection)
                .map { TableDependency(child = it.child, parent = it.parent, cascade = it.cascade) }
                .toSet()
        }

    override fun closedBefore(cutoff: Instant): List<AccountId> =
        connections.withConnection { connection ->
            connection.prepareStatement(SELECT_CLOSED_BEFORE).use { statement ->
                statement.setTimestamp(1, Timestamp.from(cutoff))
                statement.executeQuery().use { rs ->
                    buildList { while (rs.next()) add(AccountId(rs.getLong("id"))) }
                }
            }
        }

    override fun erase(
        account: AccountId,
        order: List<String>,
    ): AccountErasure =
        connections.withConnection { connection ->
            // 저장 층의 예외를 **여기서 값으로 접는다** — 위층은 계정 하나의 실패를 거동으로
            // 다루지 예외로 다루지 않는다. 사유 문면은 보고에 실려 운영자가 원인을 본다.
            try {
                AccountErasure.Erased(deleteRows(connection, account, order))
            } catch (failure: SQLException) {
                // **리플렉션을 쓰지 않는다**(`javaClass.simpleName`) — 그 호출은 게이트가 등재 쌍으로
                // 막는 축이고, 여기서 필요한 것은 타입 이름이 아니라 **운영자가 원인을 찾을 값**이다.
                // SQLSTATE 가 그 값이다(권한 42501 · 트리거 P0001 처럼 처방이 갈리는 코드다).
                AccountErasure.Failed(failure.message ?: "SQLSTATE=${failure.sqlState}")
            }
        }

    private fun deleteRows(
        connection: Connection,
        account: AccountId,
        order: List<String>,
    ): Map<String, Int> =
        order.associateWith { table ->
            val column = requireNotNull(ERASED_TABLES[table]) { "분류에 없는 표를 지우려 한다: $table" }
            connection
                .prepareStatement("DELETE FROM ${quoteIdent(table)} WHERE ${quoteIdent(column)} = ?")
                .use { statement ->
                    statement.setLong(1, account.value)
                    statement.executeUpdate()
                }
        }
}
