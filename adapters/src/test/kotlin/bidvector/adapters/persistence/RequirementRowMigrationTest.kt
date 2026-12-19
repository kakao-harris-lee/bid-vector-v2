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
    /**
     * 심는 꼴이 **차수 둘**을 든다(수정 라운드 1 · vr L-3) — 같은 공고번호의 다른 차수는 **다른
     * 공고**이고 자리 번호가 각자 1 부터 선다. `PARTITION BY` 에서 차수를 빼면 `REQ-MIG-A` 의 네
     * 행이 한 묶음으로 번호를 받아 이 기대값이 붉는다.
     *
     * 심는 차례가 **순번 차례가 아니다**(`20` 먼저 · `30` 먼저) — 삽입 순서가 그대로 답이면 통과하는
     * 꼴이 아니라는 뜻이다.
     */
    @Test
    fun `행이 든 V35 에 V36 을 올리면 자리 번호가 공고·차수마다 순번 차례로 1 부터 선다`() {
        withDatabaseAt("35") { source ->
            source.connection.use { it.seedRequirementRows() }

            migrateTo(source, "36")

            val sql =
                "SELECT notice_number, notice_round, row_ordinal, serial_no FROM notice_requirement_row " +
                    "ORDER BY notice_number, notice_round, row_ordinal"
            source.connection.use { connection ->
                connection.createStatement().use { statement ->
                    statement.executeQuery(sql).use { rows ->
                        buildList {
                            while (rows.next()) {
                                add("${rows.getString(1)}|${rows.getString(2)}|${rows.getInt(3)}|${rows.getString(4)}")
                            }
                        } shouldBe
                            listOf(
                                "REQ-MIG-A|000|1|10",
                                "REQ-MIG-A|000|2|20",
                                "REQ-MIG-A|001|1|05",
                                "REQ-MIG-A|001|2|30",
                                "REQ-MIG-B|000|1|05",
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
            VALUES
                ('REQ-MIG-A', '000', 'COLLECTED'),
                ('REQ-MIG-A', '001', 'COLLECTED'),
                ('REQ-MIG-B', '000', 'COLLECTED');
            INSERT INTO notice_requirement_row (
                notice_number, notice_round, serial_no, kind, group_no, source_field, license_names
            ) VALUES
                ('REQ-MIG-A', '000', '20', 'PARSED', '001', 'LcnsLmtNm', '{토목공사업}'),
                ('REQ-MIG-A', '000', '10', 'UNPARSABLE', NULL, NULL, NULL),
                ('REQ-MIG-A', '001', '30', 'PARSED', '002', 'LcnsLmtNm', '{전기공사업}'),
                ('REQ-MIG-A', '001', '05', 'PARSED', NULL, 'PermsnIndstrytyList', '{정보통신공사업}'),
                ('REQ-MIG-B', '000', '05', 'PARSED', NULL, 'PermsnIndstrytyList', '{건축공사업}');
            """.trimIndent(),
        )
    }
}
