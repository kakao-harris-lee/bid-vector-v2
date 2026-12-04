package bidvector.adapters.persistence

import bidvector.procurement.CollectionBranch
import bidvector.procurement.SourceEndpoint
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate

private val DAY = LocalDate.of(2026, 12, 4)

/**
 * `collection_run` 읽기(M17/17C D-1·D-4) — 그 표의 **첫 읽기 경로**다.
 *
 * 재는 것 넷: ⓐ 성공 행이 없으면 `null` ⓑ 잘린 슬롯은 덮임으로 세지 않는다 ⓒ 한도 소진·백오프
 * 건너뜀은 성공을 깨지 않는다 ⓓ 갈래가 `source_endpoint` 로 갈린다(남의 갈래를 세지 않는다).
 */
class JdbcCollectionCoverageTest : PersistenceTestSupport() {
    private fun coverage() = JdbcCollectionCoverage(dataSource())

    private fun insertRun(
        endpoint: SourceEndpoint,
        referenceDate: LocalDate,
        finishedAt: Instant,
        truncated: Boolean = false,
        quotaExceeded: Int = 0,
        backoffSkipped: Int = 0,
        received: Int = 0,
    ) {
        dataSource().connection.use { connection ->
            connection
                .prepareStatement(
                    """
                    INSERT INTO collection_run (
                        reference_date, source_endpoint, started_at, finished_at,
                        received, normalized, duplicate, dropped, drop_reasons,
                        pages_fetched, truncated, unknown_fields, truncation_cause,
                        quota_exceeded, backoff_skipped, release_sha
                    ) VALUES (?, ?, ?, ?, ?, ?, 0, 0, '{}'::jsonb, 1, ?, 0, ?, ?, ?, ?)
                    """,
                ).use { statement ->
                    statement.setDate(1, java.sql.Date.valueOf(referenceDate))
                    statement.setString(2, endpoint.name)
                    statement.setTimestamp(3, Timestamp.from(finishedAt))
                    statement.setTimestamp(4, Timestamp.from(finishedAt))
                    statement.setInt(5, received)
                    statement.setInt(6, received)
                    statement.setBoolean(7, truncated)
                    statement.setString(8, if (truncated) "PageCapReached" else null)
                    statement.setInt(9, quotaExceeded)
                    statement.setInt(10, backoffSkipped)
                    statement.setString(11, TEST_RELEASE_SHA)
                    statement.executeUpdate()
                }
        }
    }

    @Test
    fun `성공 행이 없으면 덮임이 없다`() {
        CollectionBranch.entries.forEach { branch -> coverage().coverageOf(branch) shouldBe null }
    }

    @Test
    fun `잘린 슬롯은 그 조회일을 덮지 않는다`() {
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, Instant.parse("2026-12-04T04:10:00Z"), truncated = true)

        coverage().coverageOf(CollectionBranch.NOTICE_LIST) shouldBe null
    }

    /** 건너뜀은 다음 run 에 다시 온다 — 그 조회일은 덮였다(D-4). */
    @Test
    fun `한도 소진과 백오프 건너뜀은 성공을 깨지 않는다`() {
        val finishedAt = Instant.parse("2026-12-04T04:10:00Z")
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, finishedAt, quotaExceeded = 7, backoffSkipped = 3)

        val read = coverage().coverageOf(CollectionBranch.NOTICE_LIST)

        read?.coveredThrough shouldBe DAY
        read?.lastRunAt shouldBe finishedAt
    }

    /** 받은 건수 0 은 **성공**이다 — 「그 날 공고가 없었다」는 「그 날을 받지 않았다」와 다르다. */
    @Test
    fun `받은 건수가 0 인 슬롯도 그 조회일을 덮는다`() {
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, Instant.parse("2026-12-04T04:10:00Z"), received = 0)

        coverage().coverageOf(CollectionBranch.NOTICE_LIST)?.coveredThrough shouldBe DAY
    }

    /**
     * 조회일의 최댓값과 마침 시각의 최댓값은 **같은 행이 아니다** — 캠페인이 과거를 걷고 일일
     * 수집이 멈춘 모양을 그대로 심어 둘이 따로 집계되는지 본다.
     */
    @Test
    fun `덮인 조회일과 마지막 마침 시각은 각각의 최댓값이다`() {
        val oldRun = Instant.parse("2026-11-28T04:10:00Z")
        val recentRun = Instant.parse("2026-12-04T15:30:00Z")
        insertRun(SourceEndpoint.NOTICE_LIST, DAY.minusDays(6), oldRun)
        insertRun(SourceEndpoint.NOTICE_LIST, DAY.minusDays(40), recentRun)

        val read = coverage().coverageOf(CollectionBranch.NOTICE_LIST)

        read?.coveredThrough shouldBe DAY.minusDays(6)
        read?.lastRunAt shouldBe recentRun
    }

    @Test
    fun `갈래는 자기 엔드포인트의 행만 센다`() {
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, Instant.parse("2026-12-04T04:10:00Z"))
        insertRun(SourceEndpoint.OPENING_AWARD_LIST, DAY, Instant.parse("2026-12-04T05:10:00Z"))

        coverage().coverageOf(CollectionBranch.NOTICE_LIST)?.coveredThrough shouldBe DAY
        coverage().coverageOf(CollectionBranch.OPENING_RESULT_LIST) shouldBe null
    }
}
