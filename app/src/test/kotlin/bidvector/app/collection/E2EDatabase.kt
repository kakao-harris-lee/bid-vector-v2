package bidvector.app.collection

import bidvector.app.wiring.PersistenceWiring
import org.testcontainers.postgresql.PostgreSQLContainer
import javax.sql.DataSource

/**
 * 격리 DB 한 벌 — 컨테이너와 **마이그레이션된** `DataSource`, 그리고 멈춤(M19/19B).
 *
 * 하네스마다 같은 열다섯 줄을 복사하지 않는다(중복 래칫이 그 짝을 센다). 묶어 두면 「E2E 가 쓰는
 * 판은 한 벌」이 저장소 수준에서 서고, DB 이름만 갈래가 정한다.
 */
internal class E2EDatabase(
    databaseName: String,
) {
    private val container: PostgreSQLContainer = e2ePostgres(databaseName)

    /**
     * **출하 마이그레이션 구성 그대로** — 심기가 기동보다 앞서므로 표가 먼저 있어야 한다(test 가
     * 자기 사본으로 Flyway 를 세우면 출하 쪽 변화가 여기 비치지 않는다).
     */
    val dataSource: DataSource =
        e2eDataSource(container).also { source -> PersistenceWiring.ownerMigration(source).migrate() }

    val jdbcUrl: String get() = container.jdbcUrl

    val username: String get() = container.username

    val credential: String get() = container.password

    fun stop() {
        container.stop()
    }
}
