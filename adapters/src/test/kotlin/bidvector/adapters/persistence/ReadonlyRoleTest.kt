package bidvector.adapters.persistence

import io.kotest.assertions.withClue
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
     * **자격 재료를 든 표는 열을 못박는다**(계약 갱신 ③ D-4) — 읽히는 열과 보류하는 열을 **둘 다**
     * 적고, 그 합집합이 그 표의 **모든 열**과 같아야 한다. 앞 판은 보류 열만 적고 기대값을
     * `allColumns − withheld` 로 뽑아, **기존 표에 더해진 새 자격 열이 조용히 읽히는** 쪽으로
     * 미끄러졌다(verifier r1 M-3 재현: `account` 에 열을 더해도 초록이었다). 지금은 그 표에 열이
     * 하나라도 더해지면 분류하기 전에는 붉다.
     *
     * 이 표가 역할 SQL 안의 배열을 다시 적은 것이 아니다: 등식은 「SQL 을 적용한 뒤의 **실제 권한**」과
     * 이 분류를 맞댄다.
     */
    private val credentialTables: Map<String, ColumnSplit> =
        mapOf(
            "account" to
                ColumnSplit(
                    readable =
                        setOf(
                            "id",
                            "login_name",
                            "created_at",
                            "updated_at",
                            "failed_attempts",
                            "locked_until",
                            "closed_at",
                        ),
                    withheld = setOf("passphrase_hash"),
                ),
            "browser_session" to
                ColumnSplit(
                    readable =
                        setOf(
                            "account_id",
                            "created_at",
                            "last_used_at",
                            "idle_expires_at",
                            "absolute_expires_at",
                            "revoked_at",
                        ),
                    withheld = setOf("session_digest", "csrf_digest"),
                ),
        )

    /** 읽히는 열과 보류하는 열. 합집합이 그 표의 모든 열이어야 하고, 겹치는 열이 있으면 분류가 모순이다. */
    private data class ColumnSplit(
        val readable: Set<String>,
        val withheld: Set<String>,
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
        val discovered = queryStrings(GRANTED_TABLES)
        discovered shouldContainExactlyInAnyOrder (fullyReadableTables + credentialTables.keys)

        val actual = discovered.associateWith { readableColumns(it) }
        val expected =
            discovered.associateWith { table ->
                credentialTables[table]?.readable ?: allColumns(table)
            }
        actual shouldBe expected

        // 자격 재료를 든 표는 **열 전수**가 분류와 같아야 한다 — 새 열이 분류 없이 들어오면 여기서 붉다.
        val columnCensus = credentialTables.mapValues { (_, split) -> split.readable + split.withheld }
        columnCensus shouldBe credentialTables.keys.associateWith { allColumns(it) }
        credentialTables.forEach { (table, split) ->
            (split.readable intersect split.withheld).shouldBeEmpty()
            withClue("$table 의 보류 열이 실제로 읽히지 않아야 한다") {
                split.withheld.none { readableColumns(table).contains(it) } shouldBe true
            }
        }
    }

    @Test
    fun `뷰는 읽기 범위 밖이다 — 통짜 부여가 보류 열을 다시 열지 않는다`() {
        // 뷰는 **뷰 소유자의 권한으로** 돈다. 통짜 `GRANT SELECT` 를 주면 열 단위로 보류한 재료가 그
        // 뷰를 지나 읽힌다(cr r1 M-6). 부여 대상이 표뿐이라는 것을 **그 길로** 잰다.
        owner("CREATE VIEW credential_peek AS SELECT passphrase_hash FROM account")
        try {
            applyRoleSql()
            queryStrings(
                "SELECT pg_catalog.has_any_column_privilege('$ROLE', 'public.credential_peek', 'SELECT')::text",
            ) shouldBe listOf("false")
        } finally {
            owner("DROP VIEW credential_peek")
            applyRoleSql()
        }
    }

    @Test
    fun `수렴 — 역할이 스스로 건 것은 범위와 무관하게 지워진다`() {
        // 역할은 자기에게 **DB 를 지정한 설정**도 걸 수 있고, 지정 없는 되돌림은 그것을 지우지 않았다
        // (verifier r1 H-1). 소유자가 그 자리를 재현하고 다시 치기가 둘 다 지우는지 본다.
        owner("ALTER ROLE $ROLE SET statement_timeout = '3s'")
        owner("ALTER ROLE $ROLE IN DATABASE ${container.databaseName} SET search_path = pg_temp")
        owner("ALTER ROLE $ROLE PASSWORD '$NETWORK_PROBE_PASSWORD'")
        try {
            queryStrings(SETTING_SCOPES) shouldBe listOf("0", "${container.databaseName}")
        } finally {
            applyRoleSql()
        }
        queryStrings(SETTING_SCOPES).shouldBeEmpty()
        queryStrings("SELECT (rolpassword IS NULL)::text FROM pg_catalog.pg_authid WHERE rolname = '$ROLE'") shouldBe
            listOf("true")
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
    fun `수렴은 등식이다 — 역할이 스스로 남긴 것을 다시 치면 발자국이 처음과 같다`() {
        // 「역할이 스스로 바꿀 수 있는 것」의 **목록**은 세 라운드 연속으로 깨졌다(비밀번호 · 역할 설정 ·
        // DB 를 지정한 설정 · 자기 기본 권한). 그래서 계약 갱신 ⑤ 는 수렴을 **등식**으로 정했고, 이
        // test 는 그 등식을 **실 마이그레이션 스키마 위에서** 잰다(하네스는 최소 표본에서 잰다).
        applyRoleSql()
        val first = footprint()
        first.any { it.startsWith("role|") } shouldBe true

        // `asRole` 이 **그 역할로 전환한 채** 블록을 돈다 — 재는 대상이 「역할이 할 수 있는 일」이고,
        // 소유자로 치면 그 역할의 기본 권한이 아니라 소유자의 것이 바뀌어 등식이 그 축을 재지 못한다.
        asRole { connection ->
            connection.createStatement().use {
                it.execute("ALTER ROLE $ROLE PASSWORD '$NETWORK_PROBE_PASSWORD'")
                it.execute("ALTER ROLE $ROLE SET statement_timeout = '1s'")
                it.execute("ALTER ROLE $ROLE IN DATABASE ${container.databaseName} SET search_path = pg_temp")
                it.execute("ALTER DEFAULT PRIVILEGES GRANT SELECT ON TABLES TO bidvector_app")
                it.execute("ALTER DEFAULT PRIVILEGES REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC")
            }
            connection.commit()
        }
        withClue("역할이 남긴 것이 발자국에 보여야 한다 — 보이지 않으면 아래 등식이 공허하다") {
            (footprint() == first) shouldBe false
        }

        applyRoleSql()
        footprint() shouldBe first
    }

    /** 소유자 접속으로만 읽힌다 — `pg_authid` 가 그 역할에게 닫혀 있고 비밀번호의 유무가 한 칸이다. */
    private fun footprint(): List<String> = queryStrings(footprintSqlPath.readText())

    @Test
    fun `실 스키마 위에서 자세는 유효 기한 말고는 어긋나지 않는다 — 거짓 양성 0`() {
        // 자세 질의는 **그 역할의 접속**으로만 뜻이 선다(`session_user` 를 본다). 그 역할은 망으로
        // 들어올 수 없으므로 망 경로를 연 채 재고 끝에 다시 쳐서 닫는다 — 그 상태에서 어긋나야 하는
        // 것은 **유효 기한 하나뿐**이고, 그것이 유효 권한 축(계약 갱신 ④ ⓐ~ⓔ)이 실 스키마에서
        // 거짓 양성을 내지 않는다는 증인이다(정의자 권한 함수는 전부 트리거다 · 모든 역할 앞의 부여 0).
        try {
            owner("ALTER ROLE $ROLE VALID UNTIL 'infinity' PASSWORD '$NETWORK_PROBE_PASSWORD'")
            postureAsRole() shouldBe listOf("posture|bad|1", "bad|valid-until|infinity")
        } finally {
            applyRoleSql()
        }
    }

    /** 운영자와 test 가 **같은 질의**를 읽는다 — 문면의 사본을 두지 않는다. */
    private fun postureAsRole(): List<String> =
        PGSimpleDataSource()
            .apply {
                setUrl(container.jdbcUrl)
                user = ROLE
                password = NETWORK_PROBE_PASSWORD
            }.connection
            .use { queryStrings(it, postureSqlPath.readText()) }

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
        becomeRole(connection)
        return try {
            connection.createStatement().use { it.execute(statement) }
            false
        } catch (_: SQLException) {
            true
        }
    }

    /**
     * 소유자 접속을 열어 **그 역할로 전환한 채** 블록을 돈다. 소유자는 멤버십 없이도 어느 역할로든
     * 전환할 수 있고, 그 역할은 망으로 들어올 수 없으며 컨테이너 소켓은 이 JVM 밖이라 권한 축을 재는
     * 길이 이것뿐이다. 권한 판정은 `current_user` 로 가므로 전환한 주체의 권한이 그대로 선다.
     *
     * **전환을 이 자리에서 한다** — 앞 판은 이름만 `asRole` 이고 전환은 [refused] 안에만 있어서,
     * 이 블록을 쓰는 수렴 등식 test 가 **소유자로** 쳤다(그 판에서 `DROP OWNED BY` 를 걷은 변이가
     * 초록이었다 — 재지 못하면서 잰다고 말한 자리다).
     */
    private fun asRole(block: (Connection) -> Unit) =
        ownerSource.connection.use { connection ->
            connection.autoCommit = false
            becomeRole(connection)
            block(connection)
        }

    /**
     * 주체와 그물을 세우고 **그 자리에서 확인한다**. `SET ROLE` 과 읽기 전용 GUC 는 둘 다 트랜잭션
     * 범위라 `rollback` 이 함께 되돌린다 — 그래서 [refused] 가 문장마다 이 함수를 다시 부른다.
     */
    private fun becomeRole(connection: Connection) {
        connection.createStatement().use {
            it.execute("SET ROLE $ROLE")
            it.execute("SET transaction_read_only = off")
        }
        val subject = queryStrings(connection, "SELECT current_user || '/' || current_setting('transaction_read_only')")
        check(subject == listOf("$ROLE/off")) { "주체·그물이 기대와 다르다: $subject" }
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
        private const val GRANTED_TABLES =
            "SELECT c.relname FROM pg_catalog.pg_class c " +
                "JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace " +
                "WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p')"

        /** 그 역할에 걸린 설정의 **범위**(`0` 은 DB 를 가리지 않는 설정, 그 밖은 DB 이름). */
        private const val SETTING_SCOPES =
            "SELECT COALESCE(d.datname, '0') FROM pg_catalog.pg_db_role_setting s " +
                "LEFT JOIN pg_catalog.pg_database d ON d.oid = s.setdatabase " +
                "WHERE s.setrole = '$ROLE'::regrole ORDER BY 1"

        private val footprintSqlPath: Path =
            Path.of(
                requireNotNull(System.getProperty("bidvector.census.footprintSql")) {
                    "bidvector.census.footprintSql 이 없다 — adapters/build.gradle.kts 가 선언 입력으로 넘긴다"
                },
            )

        private val postureSqlPath: Path =
            Path.of(
                requireNotNull(System.getProperty("bidvector.census.postureSql")) {
                    "bidvector.census.postureSql 이 없다 — adapters/build.gradle.kts 가 선언 입력으로 넘긴다"
                },
            )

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
