package bidvector.adapters.persistence

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.postgresql.ds.PGSimpleDataSource
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.nio.file.Path
import java.sql.Connection
import java.sql.SQLException
import javax.sql.DataSource
import kotlin.io.path.readText

/**
 * M17/17F-role (계약 D-10 ⓐ) — `tools/census/readonly-role.sql` 이 **실 마이그레이션 스키마** 위에서
 * 무엇을 세우는지 잰다. 버릴 컨테이너 위의 최소 표본은 셸 하네스(`tools/census/readonly-role-check.sh`)
 * 가 들고, 여기서 재는 것은 **그 SQL 과 이 저장소의 스키마가 함께 만드는 상태**다.
 *
 * **자기 컨테이너를 띄운다**(`ForeignKeyEdgeIdentityTest`·`MigrationLockTimeoutTest` 선례). 역할은
 * **클러스터 객체**이고 이 SQL 은 그 위에 `REVOKE … FROM PUBLIC` 까지 건다 — 공유 컨테이너에 넣으면
 * 다른 test 가 보는 클러스터가 이 파일 때문에 달라진다.
 *
 * **SQL 파일은 선언 입력이다**(`adapters/build.gradle.kts`). 아니면 그 파일만 고친 실행에서 이 test 가
 * UP-TO-DATE 로 건너뛰어, 분류가 어긋난 채 초록이 된다.
 */
@Testcontainers(disabledWithoutDocker = false)
class ReadonlyRoleTest {
    /**
     * **보류하는 열**(D-4) — 「그 값을 읽으면 다른 주체로 행세할 수 있다」는 축이다. 이 표가 역할 SQL
     * 안의 배열을 **다시 적은 것이 아니다**: 아래 등식은 「SQL 을 적용한 뒤의 **실제 권한**」과 이 분류를
     * 맞대고, 둘이 갈리면 붉어진다.
     */
    private val withheldColumns: Map<String, Set<String>> =
        mapOf(
            "account" to setOf("passphrase_hash"),
            "browser_session" to setOf("session_digest", "csrf_digest"),
        )

    /**
     * 나머지 전부 — **열거다.** 새 마이그레이션이 표를 들이면 이 목록과 스키마가 갈려 붉어진다(D-4
     * 「새 표가 분류 없이 들어오면 붉다」). 분류 없이 자동으로 「전부 읽힘」으로 미끄러지는 길을 막는 것이
     * 이 열거의 일이고, `flyway_schema_history` 도 **실측값**으로 여기 든다(이력 표는 자격 재료가 아니다).
     */
    private val fullyReadableTables: Set<String> =
        setOf(
            "account_business_profile",
            "account_construction_capacity",
            "api_request_audit",
            "bid_case",
            "bid_case_transition",
            "bid_draft",
            "bid_record",
            "collection_run",
            "edit_session",
            "evaluation_snapshot",
            "flyway_schema_history",
            "inbox",
            "ml_shadow_prediction",
            "notice",
            "notice_audit",
            "notice_requirement",
            "notice_requirement_row",
            "notification_inbox",
            "opening_reserve_price",
            "opening_result",
            "operator_profile",
            "operator_strategy",
            "operator_strategy_revision",
            "outbox",
            "provenance_authority",
            "qualification_text",
            "raw_observation",
            "rejected_write",
        )

    @Test
    fun `D-4 분류 등식 — public 의 표 집합이 분류의 합집합이고, 읽히는 열이 분류와 정확히 같다`() {
        val discovered = queryStrings(PUBLIC_RELATIONS)
        discovered shouldContainExactlyInAnyOrder (fullyReadableTables + withheldColumns.keys)

        val actual = discovered.associateWith { readableColumns(it) }
        val expected =
            discovered.associateWith { table ->
                allColumns(table) - withheldColumns.getOrDefault(table, emptySet())
            }
        actual shouldBe expected

        // 보류 열이 **실제로 존재하는** 열이어야 한다 — 없는 열을 뺀 분류는 아무것도 보류하지 않는다.
        withheldColumns.forEach { (table, columns) ->
            allColumns(table).containsAll(columns) shouldBe true
        }
    }

    @Test
    fun `정의자 권한 함수 가운데 그 역할이 실행할 수 있고 트리거가 아닌 것은 0 이다`() {
        queryStrings(
            "SELECT n.nspname || '.' || p.proname FROM pg_catalog.pg_proc p " +
                "JOIN pg_catalog.pg_namespace n ON n.oid = p.pronamespace " +
                "WHERE p.prosecdef AND p.prorettype <> 'pg_catalog.trigger'::regtype " +
                "AND pg_catalog.has_function_privilege('$ROLE', p.oid, 'EXECUTE')",
        ).shouldBeEmpty()
    }

    @Test
    fun `그 역할로는 쓰지 못하고 보류 열을 읽지 못한다 — 읽기 전용 그물을 끈 채로도`() {
        asRole { connection ->
            // **어느 문장이 통과했는지**를 실패 문면이 말하게 한다 — 하나씩 단언하면 첫 실패에서 서고
            // 그 메시지는 `expected true but was false` 뿐이다.
            val statements =
                listOf(
                    "INSERT INTO notice (notice_number, notice_round) VALUES ('X', '000')",
                    "UPDATE notice SET notice_number = 'X'",
                    "DELETE FROM notice",
                    "TRUNCATE TABLE notice",
                    "CREATE TABLE census_probe (id int)",
                    "SELECT passphrase_hash FROM account",
                    "SELECT session_digest FROM browser_session",
                    "SELECT csrf_digest FROM browser_session",
                    "SELECT lo_create(0)",
                )
            statements.associateWith { refused(connection, it) } shouldBe statements.associateWith { true }

            // 양성 대조 — 허용된 열은 같은 접속에서 읽힌다(위 거절이 「전부 막혔다」가 아니다).
            refused(connection, "SELECT login_name FROM account") shouldBe false
            refused(connection, "SELECT notice_number FROM notice") shouldBe false
        }
    }

    @Test
    fun `비밀번호 없음과 과거의 유효 기한이 망 경로를 닫는다 — 기한을 풀면 같은 비밀번호로 들어간다`() {
        networkConnects(NETWORK_PROBE_PASSWORD) shouldBe false

        // 역할이 **스스로 할 수 있는 일**(자기 비밀번호 설정)을 소유자가 대신 재현한다. 그것만으로는
        // 들어오지 못하고, 기한까지 풀어야 들어온다 — 무력화가 걸려 있는 값이 어느 것인지 가른다.
        try {
            owner("ALTER ROLE $ROLE PASSWORD '$NETWORK_PROBE_PASSWORD'")
            networkConnects(NETWORK_PROBE_PASSWORD) shouldBe false

            owner("ALTER ROLE $ROLE VALID UNTIL 'infinity'")
            networkConnects(NETWORK_PROBE_PASSWORD) shouldBe true
        } finally {
            applyRoleSql()
        }

        // 다시 치기가 비밀번호와 기한을 **되돌린다**(수렴) — 그 성질이 없으면 위 대조가 클러스터를 연 채 끝난다.
        networkConnects(NETWORK_PROBE_PASSWORD) shouldBe false
    }

    /**
     * **`SET ROLE` 과 읽기 전용 GUC 는 둘 다 트랜잭션 범위다** — 거절이 트랜잭션을 세우고 그 뒤의
     * `rollback` 이 **둘을 함께 되돌린다**. 앞 판은 주체를 한 번만 세웠고, 그래서 첫 거절 뒤의 문장
     * 여덟이 전부 **소유자 권한으로** 돌아 조용히 통과했다(실측 — 거절 1·통과 8 이 초록이 될 뻔했다).
     * 매 문장 앞에서 주체와 그물을 다시 세우고 **그 자리에서 확인한다**.
     *
     * 그물을 **끄고** 재는 것이 요점이다: 그 값은 역할이 되돌릴 수 있어 경계가 아니고, 켜 둔 채 재면
     * 거절의 사유가 권한인지 그물인지 갈리지 않는다.
     */
    private fun refused(
        connection: Connection,
        statement: String,
    ): Boolean {
        connection.rollback()
        connection.createStatement().use {
            it.execute("SET ROLE $ROLE")
            it.execute("SET transaction_read_only = off")
        }
        val subject = queryStrings(connection, "SELECT current_user || '/' || current_setting('transaction_read_only')")
        check(subject == listOf("$ROLE/off")) { "주체·그물이 기대와 다르다: $subject" }
        return try {
            connection.createStatement().use { it.execute(statement) }
            false
        } catch (_: SQLException) {
            true
        }
    }

    private fun asRole(block: (Connection) -> Unit) =
        ownerSource.connection.use { connection ->
            // 소유자는 멤버십 없이도 어느 역할로든 전환할 수 있다 — 그 역할은 망으로 들어올 수 없고
            // (아래 test) 컨테이너 소켓은 이 JVM 밖이라, 권한 축을 재는 길이 이것뿐이다. 권한 판정은
            // `current_user` 로 가므로 전환한 주체의 권한이 그대로 선다.
            connection.autoCommit = false
            block(connection)
        }

    private fun readableColumns(table: String): Set<String> =
        queryStrings(
            "SELECT a.attname FROM pg_catalog.pg_attribute a " +
                "WHERE a.attrelid = to_regclass('public.' || quote_ident('$table')) " +
                "AND a.attnum > 0 AND NOT a.attisdropped " +
                "AND pg_catalog.has_column_privilege('$ROLE', a.attrelid, a.attname, 'SELECT')",
        ).toSet()

    private fun allColumns(table: String): Set<String> =
        queryStrings(
            "SELECT a.attname FROM pg_catalog.pg_attribute a " +
                "WHERE a.attrelid = to_regclass('public.' || quote_ident('$table')) " +
                "AND a.attnum > 0 AND NOT a.attisdropped",
        ).toSet()

    private fun queryStrings(sql: String): List<String> = ownerSource.connection.use { queryStrings(it, sql) }

    private fun queryStrings(
        connection: Connection,
        sql: String,
    ): List<String> =
        connection.createStatement().use { statement ->
            statement.executeQuery(sql).use { rows ->
                generateSequence { if (rows.next()) rows.getString(1) else null }.toList()
            }
        }

    private fun networkConnects(password: String): Boolean =
        try {
            PGSimpleDataSource()
                .apply {
                    setUrl(container.jdbcUrl)
                    user = ROLE
                    this.password = password
                }.connection
                .use { it.createStatement().use { s -> s.execute("SELECT 1") } }
            true
        } catch (_: SQLException) {
            false
        }

    companion object {
        private const val ROLE = "bidvector_readonly"

        /** 망 경로 대조에만 쓰는 값 — 이 test 가 지어내 심고 `applyRoleSql()` 이 되돌린다. */
        private const val NETWORK_PROBE_PASSWORD = "readonly-role-network-probe"

        /** 역할 SQL 이 부여를 도는 모집단과 **같은 relkind 집합**이다(그 파일과 이 술어가 갈리면 등식이 공허해진다). */
        private const val PUBLIC_RELATIONS =
            "SELECT c.relname FROM pg_catalog.pg_class c " +
                "JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace " +
                "WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p', 'v', 'm')"

        private val roleSqlPath: Path =
            Path.of(
                requireNotNull(System.getProperty("bidvector.census.readonlyRoleSql")) {
                    "bidvector.census.readonlyRoleSql 이 없다 — adapters/build.gradle.kts 가 선언 입력으로 넘긴다"
                },
            )

        private val container: PostgreSQLContainer =
            PostgreSQLContainer(DockerImageName.parse(PersistenceTestSupport.POSTGRES_IMAGE))
                .withDatabaseName("bidvector_readonly_role")
                .withUsername("bidvector_admin")
                .withPassword("bidvector_test_only")
                .also { it.start() }

        private val ownerSource: DataSource =
            PGSimpleDataSource().apply {
                setUrl(container.jdbcUrl)
                user = container.username
                password = container.password
            }

        private fun owner(sql: String) =
            ownerSource.connection.use { connection ->
                connection.createStatement().use { it.execute(sql) }
            }

        /** 운영자와 test 가 **같은 파일**을 읽는다(D-2 「사본 0」) — 문면을 여기 베끼지 않는다. */
        private fun applyRoleSql() = owner(roleSqlPath.readText())

        init {
            Flyway
                .configure()
                .dataSource(ownerSource)
                .locations("classpath:db/migration")
                .load()
                .migrate()
            applyRoleSql()
        }
    }
}
