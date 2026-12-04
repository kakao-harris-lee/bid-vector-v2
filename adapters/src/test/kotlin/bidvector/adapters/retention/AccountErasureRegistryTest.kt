package bidvector.adapters.retention

import bidvector.adapters.persistence.PersistenceTestSupport
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.maps.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * M17/17E D-17E-4 — **「계정 소유 표 전수」를 술어로 닫는다.**
 *
 * 왜 이 자리가 필요한가: 탈퇴 파기의 가장 조용한 결함은 「새 계정 소유 표가 파기 결정 없이
 * 들어오는 것」이다. 그 표의 행은 탈퇴 뒤에도 남고, 남은 사실이 **어디에도 적혀 있지 않다** —
 * 손으로 센 목록은 그 사고를 막지 못한다(이 저장소에서 보존 분류가 같은 이유로 집합 등식이
 * 됐다).
 *
 * 술어 둘이 함께 선다. **하나만으로는 열린다:**
 *  · 분할 등식 혼자면 새 계정 소유 표를 `Retain` 으로 적어 지날 수 있다.
 *  · 카탈로그 포함 관계 혼자면 FK 없이 계정을 담는 표가 분류 밖에 머문다.
 *
 * **열 이름을 grep 하지 않는다.** 판정 입력은 `pg_constraint` 다(`readForeignKeyEdges`) —
 * 우회하려면 FK 를 떼야 하고, 떼면 첫 술어가 그 표의 처분을 요구한다. 텍스트 술어였다면
 * 열 이름을 `owner_account` 로 바꾸는 것만으로 열렸다.
 *
 * 셋째 술어(파기 실측 — 심은 뒤 내 계정 0 · 남의 계정 불변)는 **V33 뒤**다. 파기 실행에
 * `account.closed_at` 과 입찰 이력 셋의 트리거 완화가 필요하고, 그 마이그레이션은 17D(V32)
 * 머지 뒤에 선다(계약 걸음 절). 그때까지 이 자리가 재는 것은 **분류의 전수성**이다.
 */
class AccountErasureRegistryTest : PersistenceTestSupport() {
    @Test
    fun `술어 1 — 탈퇴 처분 레지스트리의 표 집합은 스키마의 표 집합과 같다`() {
        ACCOUNT_ERASURE_RULES.map { it.table } shouldContainExactlyInAnyOrder publicTables()
    }

    @Test
    fun `처분에 중복 표가 없다 — 한 표의 처분은 하나다`() {
        ACCOUNT_ERASURE_RULES.map { it.table }.distinct().size shouldBe ACCOUNT_ERASURE_RULES.size
    }

    /**
     * 술어 2 — `account` 를 참조하는 FK 를 가진 표는 **전부** 파기 대상이어야 한다.
     *
     * 이 집합을 레지스트리에서 끌지 않고 **카탈로그에서** 끈다. 그래서 새 `account_id` 표가
     * 들어오면서 누군가 그것을 `Retain` 으로 적으면 여기서 붉어진다.
     */
    @Test
    fun `술어 2 — account 를 참조하는 모든 표가 파기 대상이다`() {
        val children = accountReferencingTables()

        children.shouldNotBeEmpty()
        (children - ERASED_TABLES.keys) shouldBe emptySet()
    }

    /**
     * 술어 2 의 **이빨** — 선언한 소유자 열이 실제 FK 의 자식 열과 같아야 한다.
     *
     * 틀린 열 이름은 컴파일도 분할 등식도 지난다. 그리고 그 결과는 「아무 행도 지우지 않는
     * 파기」이고, 그것이 부분 파기의 가장 조용한 꼴이다 — 파기는 성공으로 끝나고 행은 남는다.
     */
    @Test
    fun `술어 2 — 선언한 소유자 열이 실제 FK 의 자식 열과 같다`() {
        val mismatched =
            accountForeignKeys()
                .mapNotNull { edge ->
                    val declared = ERASED_TABLES[edge.child] ?: return@mapNotNull null
                    val actual = edge.columnPairs.single { it.second == ACCOUNT_KEY_COLUMN }.first
                    if (declared == actual) null else "${edge.child}: 선언 $declared ≠ 카탈로그 $actual"
                }

        accountForeignKeys().shouldNotBeEmpty()
        mismatched.shouldBeEmpty()
    }

    /**
     * 계정 표 자신은 FK 의 자식이 아니므로 위 술어가 닿지 않는다 — **따로 단언한다.** 빠뜨리면
     * 「계정 소유 행 전수」에서 신원 그 자체가 빠지고, 남은 `account` 행 하나가 로그인 식별자를
     * 영원히 쥔다.
     */
    @Test
    fun `계정 표 자신이 파기 대상이고 소유자 열은 그 기본 키다`() {
        ERASED_TABLES[ACCOUNT_TABLE] shouldBe ACCOUNT_KEY_COLUMN
        columnsOf(ACCOUNT_TABLE) shouldContain ACCOUNT_KEY_COLUMN
    }

    /** 파기 대상으로 선언한 표는 **그 열을 실제로 가진다** — `account` 를 포함한 전수. */
    @Test
    fun `파기 대상 전수가 선언한 소유자 열을 실제로 가진다`() {
        val missing =
            ERASED_TABLES
                .filterNot { (table, column) -> columnsOf(table).contains(column) }
                .map { (table, column) -> "$table.$column" }

        ERASED_TABLES.shouldNotBeEmpty()
        missing.shouldBeEmpty()
    }

    /**
     * 두 축이 **독립**이라는 사실을 한 자리에 세운다 — 보존 분류를 탈퇴 처분으로 읽는 편집을
     * 막는다. 둘이 같다면 레지스트리가 둘일 이유가 없고, 누군가 하나를 지운다.
     */
    @Test
    fun `보존 분류와 탈퇴 처분은 같은 분할이 아니다 — 표마다 독립이다`() {
        val retentionPurged = RETENTION_TABLE_RULES.filterIsInstance<RetentionRule.Purge>().map { it.table }.toSet()

        // 시간 축으로 지우지만 탈퇴 축으로는 **남긴다**(감사 원장).
        retentionPurged shouldContain "api_request_audit"
        ERASED_TABLES.keys shouldNotContain "api_request_audit"
        // 시간 축에서 빠지지만 탈퇴 축으로 **지운다**(입찰 이력).
        retentionPurged shouldNotContain "bid_record"
        ERASED_TABLES.keys shouldContain "bid_record"
    }

    /**
     * **관리자 연결로 읽는다**(`appConnection()` 이 아니다). `information_schema` 는 권한으로
     * 걸러진 뷰라 앱 역할에서는 그 역할에 권한이 없는 표가 **보이지 않는다** — 그 성질이 이
     * 저장소에서 실제로 문제가 됐다(`flyway_schema_history` 가 앱 역할에 보이지 않아 보존
     * 분류 등식이 `REFUSED` 로 떨어진다, `RetentionWiring` KDoc 의 실측). 앱 역할로 재면 이
     * 등식은 **분류 누락을 못 보면서 초록**이 된다. 보존 분류 등식도 같은 이유로 관리자를 쓴다.
     */
    private fun publicTables(): List<String> =
        dataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(PUBLIC_TABLES_SQL).use { rs ->
                    buildList { while (rs.next()) add(rs.getString("table_name")) }
                }
            }
        }

    /** `account` 를 부모로 갖는 FK 간선 — 판정 입력은 카탈로그다(열 이름 훑기가 아니다). */
    private fun accountForeignKeys(): List<ForeignKeyEdge> =
        dataSource().connection.use { connection ->
            readForeignKeyEdges(connection).filter { it.parent == ACCOUNT_TABLE }
        }

    private fun accountReferencingTables(): Set<String> = accountForeignKeys().map { it.child }.toSet()

    private fun columnsOf(table: String): Set<String> =
        dataSource().connection.use { connection ->
            connection
                .prepareStatement(
                    "SELECT column_name FROM information_schema.columns " +
                        "WHERE table_schema = 'public' AND table_name = ?",
                ).use { statement ->
                    statement.setString(1, table)
                    statement.executeQuery().use { rs ->
                        buildSet { while (rs.next()) add(rs.getString("column_name")) }
                    }
                }
        }
}
