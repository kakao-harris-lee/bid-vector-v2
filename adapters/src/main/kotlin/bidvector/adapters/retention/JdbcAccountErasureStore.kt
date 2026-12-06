package bidvector.adapters.retention

import bidvector.adapters.persistence.ConnectionSource
import bidvector.adapters.persistence.OwnTransactionConnectionSource
import bidvector.adapters.persistence.applyLockWait
import bidvector.sharedkernel.AccountId
import bidvector.workflow.retention.ACCOUNT_PURGE_LOCK_WAIT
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

    /**
     * **try/catch 가 [ConnectionSource.withConnection] 바깥이다**(code-review r1 — 앞 판은 안이었다).
     *
     * 안에 두면 삭제가 터져도 블록이 **정상 반환**하고 공급원은 이어서 `commit()` 을 부른다.
     * 오늘 반쯤 지워진 계정이 커밋되지 않는 이유는 서버가 중단된 트랜잭션의 COMMIT 을 ROLLBACK
     * 으로 바꾸기 때문이지 **이 코드가 그렇게 하기 때문이 아니었다** — 드라이버 쪽에서 난
     * `SQLException`(서버는 적용했는데 클라이언트가 실패로 읽는 경우)이면 앞 표의 삭제가 커밋된
     * 채 그 계정이 `Failed` 로 보고된다. 밖에 두면 예외가 블록을 **빠져나가므로** `commit()` 이
     * 돌지 않고 닫힘이 되돌린다 — 「계정 하나 = 한 트랜잭션, 중간에 터지면 통째로 롤백」을
     * 이제 이 코드가 진다.
     */
    override fun erase(
        account: AccountId,
        order: List<String>,
    ): AccountErasure =
        try {
            connections.withConnection { connection ->
                AccountErasure.Erased(deleteRows(connection, account, order))
            }
        } catch (failure: SQLException) {
            // **리플렉션을 쓰지 않는다**(`javaClass.simpleName`) — 그 호출은 게이트가 등재 쌍으로
            // 막는 축이고, 여기서 필요한 것은 타입 이름이 아니라 **운영자가 원인을 찾을 값**이다.
            // SQLSTATE 가 그 값이다(권한 42501 · 트리거 P0001 · 잠금 55P03 처럼 처방이 갈린다).
            AccountErasure.Failed(failure.sqlState ?: UNKNOWN_SQL_STATE)
        }

    /**
     * **첫 문장이 잠금 대기의 상한**이다(Codex r1 high) — 없으면 대상 행을 쥔 트랜잭션 하나가
     * 첫 계정에서 run 을 세우고, 그동안 래퍼가 쥔 운영 잠금 둘이 수집·백업·반입을 함께 민다.
     * 상한을 넘으면 PostgreSQL 이 `55P03` 으로 끊고 위의 catch 가 그 계정만 접는다.
     *
     * 바인딩으로 거는 이유는 로그인 경로와 같다(`applyLockWait` 의 KDoc) — 유틸리티 문장인 `SET`
     * 은 매개변수를 받지 않아 정책 값이 SQL 문면에 섞인다.
     *
     * [ERASED_TABLES] 조회는 **분류에 있는 표를 전제한다.** [order] 는
     * `deletionOrderOf(store.erasureTargets(), …)` 가 내고 그 함수는 입력 밖의 표를 결과에 넣지
     * 않으므로 오늘 닿지 않는 자리이고, 분류 없는 표가 들어오는 길은 카탈로그 술어가 빌드에서
     * 먼저 막는다. **그래도 들어오면 `getValue` 가 던지고 그 예외는 run 을 끝낸다** — 위
     * `catch (SQLException)` 에 걸리지 않아 한 계정으로 접히지 않는다(code-review r2 LOW: 앞 판은
     * `requireNotNull` 을 뺀 사유로 바로 그 성질을 들었는데, 바뀐 것은 예외 타입과 메시지뿐이었다).
     */
    private fun deleteRows(
        connection: Connection,
        account: AccountId,
        order: List<String>,
    ): Map<String, Int> {
        connection.applyLockWait(ACCOUNT_PURGE_LOCK_WAIT)
        return order.associateWith { table ->
            val column = ERASED_TABLES.getValue(table)
            connection
                .prepareStatement("DELETE FROM ${quoteIdent(table)} WHERE ${quoteIdent(column)} = ?")
                .use { statement ->
                    statement.setLong(1, account.value)
                    statement.executeUpdate()
                }
        }
    }
}

/** 드라이버가 코드를 주지 않은 실패 — 보고에서 「코드 없음」과 「코드 42501」이 갈려야 한다. */
private const val UNKNOWN_SQL_STATE = "UNKNOWN"
