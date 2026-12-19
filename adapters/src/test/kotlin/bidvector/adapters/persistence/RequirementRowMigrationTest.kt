package bidvector.adapters.persistence

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.sql.Connection

/**
 * **V36 의 백필을 행이 든 DB 에서 잰다**(M19/19A D-4). 깨끗한 DB 에 전건을 올리는 스키마 게이트들은
 * 백필 문장을 **0 행에** 돌리므로 그 `UPDATE` 가 틀려도 초록이다 — 자리 번호가 공고마다 1 부터
 * 빈틈없이 서는지는 행이 있어야 보인다.
 *
 * 앞 판 스키마에 행을 심고 다음 마이그레이션을 올리는 꼴은 [withDatabaseAt]·[migrateTo] 의 선례를
 * 그대로 쓴다(같은 패키지 · `AccountScopedMigrationTest` 가 그 둘의 KDoc 을 든다) — 갈래마다 자기
 * 컨테이너다.
 */
class RequirementRowMigrationTest {
    @Test
    fun `행이 든 V35 에 V36 을 올리면 자리 번호가 공고마다 순번 차례로 1 부터 선다`() {
        withDatabaseAt("35") { source ->
            source.connection.use { it.seedRequirementRows() }

            migrateTo(source, "36")

            source.connection.use { connection ->
                connection.createStatement().use { statement ->
                    statement.executeQuery(
                        "SELECT notice_number, row_ordinal, serial_no FROM notice_requirement_row " +
                            "ORDER BY notice_number, row_ordinal",
                    ).use { rows ->
                        buildList {
                            while (rows.next()) add(Triple(rows.getString(1), rows.getInt(2), rows.getString(3)))
                        } shouldBe
                            listOf(
                                Triple("REQ-MIG-A", 1, "10"),
                                Triple("REQ-MIG-A", 2, "20"),
                                Triple("REQ-MIG-B", 1, "05"),
                            )
                    }
                }
            }
        }
    }

    @Test
    fun `빈 요건 표에도 V36 을 올릴 수 있다`() {
        withDatabaseAt("35") { source ->
            migrateTo(source, "36")

            source.connection.use { connection ->
                connection.createStatement().use { statement ->
                    statement.executeQuery("SELECT count(*) FROM notice_requirement_row").use { rows ->
                        rows.next()
                        rows.getInt(1) shouldBe 0
                    }
                }
            }
        }
    }
}

private fun Connection.seedRequirementRows() {
    createStatement().use { statement ->
        statement.execute(
            """
            INSERT INTO notice_requirement (notice_number, notice_round, status)
            VALUES ('REQ-MIG-A', '000', 'COLLECTED'), ('REQ-MIG-B', '000', 'COLLECTED');
            INSERT INTO notice_requirement_row (
                notice_number, notice_round, serial_no, kind, group_no, source_field, license_names
            ) VALUES
                ('REQ-MIG-A', '000', '20', 'PARSED', '001', 'LcnsLmtNm', '{토목공사업}'),
                ('REQ-MIG-A', '000', '10', 'UNPARSABLE', NULL, NULL, NULL),
                ('REQ-MIG-B', '000', '05', 'PARSED', NULL, 'PermsnIndstrytyList', '{건축공사업}');
            """.trimIndent(),
        )
    }
}
