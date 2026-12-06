package bidvector.adapters.access

import bidvector.sharedkernel.AccountId
import bidvector.workflow.access.AccountSelfWritePort
import bidvector.workflow.access.PassphraseHash
import bidvector.workflow.access.SelfWrite
import java.sql.Connection
import java.sql.Timestamp
import java.time.Instant

/**
 * 계정 보안 자기 관리의 쓰기(M17/17E) — [JdbcSignInCompletion] 과 **같은 꼴**이다.
 *
 * 두 메서드 다 문장 **둘**이 한 [SignInConnections.withBoundedConnection] 블록 안에 있다:
 *  1. 조건부 UPDATE — 자격이 그대로이고, 잠기지 않았고, 닫히지 않았을 때만 1 행이다.
 *     그 UPDATE 가 거는 **행 잠금**이 동시 로그인·교체와 이 단위를 직렬화한다.
 *  2. 그 계정의 살아 있는 세션 전부 폐기 — 1 의 잠금 아래라, 1 과 2 사이에 열린 세션도
 *     2 의 스냅숏에 들어온다.
 *
 * **나누면 중간 상태가 커밋된다**: 자격만 바뀌고 옛 세션이 살아 있거나, 계정만 닫히고 세션이
 * 남는 상태다. 한 블록이 곧 한 커밋이라 그 창이 없다.
 *
 * `internal` 이다 — 받는 타입이 이 패키지의 좁은 공급원이라 모듈 밖에서는 조립할 수 없다.
 */
internal class JdbcAccountSelfWrite(
    private val connections: SignInConnections,
) : AccountSelfWritePort {
    override fun replacePassphrase(
        account: AccountId,
        verified: PassphraseHash,
        replacement: PassphraseHash,
        at: Instant,
    ): SelfWrite =
        applied(account, at) { connection ->
            connection.prepareStatement(AccessSql.REPLACE_PASSPHRASE_FOR_SELF).use { statement ->
                var index = 1
                statement.setString(index++, replacement.encoded)
                statement.setLong(index++, account.value)
                statement.setString(index++, verified.encoded)
                statement.setTimestamp(index, Timestamp.from(at))
                statement.executeQuery().use { rs -> rs.next() }
            }
        }

    override fun close(
        account: AccountId,
        verified: PassphraseHash,
        at: Instant,
    ): SelfWrite =
        applied(account, at) { connection ->
            connection.prepareStatement(AccessSql.CLOSE_ACCOUNT_FOR_SELF).use { statement ->
                var index = 1
                statement.setTimestamp(index++, Timestamp.from(at))
                statement.setLong(index++, account.value)
                statement.setString(index++, verified.encoded)
                statement.setTimestamp(index, Timestamp.from(at))
                statement.executeQuery().use { rs -> rs.next() }
            }
        }

    /**
     * 두 쓰기의 **공통 뼈대** — 조건부 UPDATE 가 성립하면 세션을 전부 폐기한다. 폐기 문장을
     * 두 메서드에 복사하지 않는 이유는 그 둘이 어긋나는 날을 없애기 위해서다.
     */
    private fun applied(
        account: AccountId,
        at: Instant,
        claim: (Connection) -> Boolean,
    ): SelfWrite =
        connections.withBoundedConnection { connection ->
            if (!claim(connection)) {
                SelfWrite.CredentialMoved
            } else {
                connection.prepareStatement(AccessSql.REVOKE_ACCOUNT_SESSIONS).use { statement ->
                    statement.setTimestamp(1, Timestamp.from(at))
                    statement.setLong(2, account.value)
                    statement.executeUpdate()
                }
                SelfWrite.Applied
            }
        } ?: SelfWrite.Contended
}
