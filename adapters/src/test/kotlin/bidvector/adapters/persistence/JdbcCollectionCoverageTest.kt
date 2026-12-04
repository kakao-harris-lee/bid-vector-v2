package bidvector.adapters.persistence

import bidvector.procurement.BusinessDivision
import bidvector.procurement.CollectionBranch
import bidvector.procurement.RequiredSlots
import bidvector.procurement.SourceEndpoint
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate

private val DAY = LocalDate.of(2026, 12, 4)

/** 업종이 하나인 조립 — 바를 뜻 있는 값으로 두되 아래 test 들의 축(잘림·건너뜀·갈래)과 섞지 않는다. */
private val ONE_SLOT = RequiredSlots.of(setOf(BusinessDivision.CONSTRUCTION))

/** 운영 처방의 업종 수(`--categories construction,service`) — 덮임의 바가 이 수다. */
private val TWO_SLOTS = RequiredSlots.of(setOf(BusinessDivision.CONSTRUCTION, BusinessDivision.SERVICE))

/**
 * `collection_run` 읽기(M17/17C D-1·D-4) — 그 표의 **첫 읽기 경로**다.
 *
 * 재는 것 여섯: ⓐ 성공 행이 없으면 `null` ⓑ 잘린 슬롯은 덮임으로 세지 않는다 ⓒ 한도 소진·백오프
 * 건너뜀은 성공을 깨지 않는다 ⓓ 갈래가 `source_endpoint` 로 갈린다(남의 갈래를 세지 않는다)
 * ⓔ **조회일 하나가 덮였다고 세려면 성공 슬롯이 바만큼 있어야 한다**(수정 r1 — 반쪽 수집)
 * ⓕ 그 바는 **잘림으로 끊기지 않은 연속 성공 구간**에서 찬다(수정 r3) — 구간의 경계는 잘린 행뿐이라
 * **호출을 건너고**, 그래서 행을 남기지 않은 업종은 가려지지 않는다(그 사각의 특성 test 하나).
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
        CollectionBranch.entries.forEach { branch -> coverage().coverageOf(branch, ONE_SLOT) shouldBe null }
    }

    @Test
    fun `잘린 슬롯은 그 조회일을 덮지 않는다`() {
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, Instant.parse("2026-12-04T04:10:00Z"), truncated = true)

        coverage().coverageOf(CollectionBranch.NOTICE_LIST, ONE_SLOT) shouldBe null
    }

    /** 건너뜀은 다음 run 에 다시 온다 — 그 조회일은 덮였다(D-4). */
    @Test
    fun `한도 소진과 백오프 건너뜀은 성공을 깨지 않는다`() {
        val finishedAt = Instant.parse("2026-12-04T04:10:00Z")
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, finishedAt, quotaExceeded = 7, backoffSkipped = 3)

        val read = coverage().coverageOf(CollectionBranch.NOTICE_LIST, ONE_SLOT)

        read?.coveredThrough shouldBe DAY
        read?.lastRunAt shouldBe finishedAt
    }

    /** 받은 건수 0 은 **성공**이다 — 「그 날 공고가 없었다」는 「그 날을 받지 않았다」와 다르다. */
    @Test
    fun `받은 건수가 0 인 슬롯도 그 조회일을 덮는다`() {
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, Instant.parse("2026-12-04T04:10:00Z"), received = 0)

        coverage().coverageOf(CollectionBranch.NOTICE_LIST, ONE_SLOT)?.coveredThrough shouldBe DAY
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

        val read = coverage().coverageOf(CollectionBranch.NOTICE_LIST, ONE_SLOT)

        read?.coveredThrough shouldBe DAY.minusDays(6)
        read?.lastRunAt shouldBe recentRun
    }

    /**
     * **조회일 하나는 성공 슬롯이 요구 수를 채워야 덮인다**(수정 r1 · kimi HIGH ⅰ).
     *
     * 수집의 최소 단위는 조회일 × 업종이고 회계 한 줄이 그 단위로 남는데, `collection_run` 에는
     * 업종을 가를 칸이 **없다**. 앞 판의 `max(reference_date)` 는 그래서 **한 슬롯만 성공한 날도**
     * 덮였다고 셌다 — 공사는 받고 용역은 잘린 날에 화면이 「최신」이라고 말했다. 바를 올린 뒤에는
     * 그 날이 덮임에서 빠지고 **마침 시각도 함께 빠진다**(둘은 같은 성공 집합의 집계다).
     *
     * **이 test 의 이름이 「업종」이라고 말하지 않는 이유**(수정 r2 · cr N-7): 재는 것은 성공 슬롯의
     * **계수**이고 업종 집합이 아니다. 같은 업종이 두 번 성공한 날도 바를 채운다
     * (`OPEN-17C-COVERAGE-SLOT-COUNT-NOT-SET`) — 이름이 측정보다 강하게 말하면 뒤에 읽는 사람이
     * 업종이 검사된다고 믿는다.
     */
    @Test
    fun `성공 슬롯 수가 요구 수에 못 미친 날은 덮임이 아니고 어제까지로 물러난다`() {
        val yesterdayRun = Instant.parse("2026-12-03T04:10:00Z")
        val todayRun = Instant.parse("2026-12-04T04:10:00Z")
        insertRun(SourceEndpoint.NOTICE_LIST, DAY.minusDays(1), yesterdayRun)
        insertRun(SourceEndpoint.NOTICE_LIST, DAY.minusDays(1), yesterdayRun.plusSeconds(60))
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, todayRun)

        val read = coverage().coverageOf(CollectionBranch.NOTICE_LIST, TWO_SLOTS)

        read?.coveredThrough shouldBe DAY.minusDays(1)
        read?.lastRunAt shouldBe yesterdayRun.plusSeconds(60)
    }

    @Test
    fun `성공 슬롯 수가 요구 수를 채운 날은 덮임이다`() {
        val first = Instant.parse("2026-12-04T04:10:00Z")
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, first)
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, first.plusSeconds(120))

        val read = coverage().coverageOf(CollectionBranch.NOTICE_LIST, TWO_SLOTS)

        read?.coveredThrough shouldBe DAY
        read?.lastRunAt shouldBe first.plusSeconds(120)
    }

    /**
     * **정규 처방 꼴에서 반쪽 수집이 최신으로 나가지 않는다**(수정 r2 · vr F8 · kimi HIGH ⅰ).
     *
     * 운영 처방은 timer 가 하루 두 번 돌고 창이 `--days-back 1` 이라 **조회일 하나에 run 이 두 번
     * 이상 닿는다**. 앞 판의 바는 「그 날의 성공 행 수 ≥ 요구 슬롯 수」였고, 그래서 용역 슬롯이
     * 매번 잘려도 공사 성공 **둘**로 바가 채워졌다 — 즉 바를 넣고도 「한 업종만 들어온 날」이
     * 최신으로 나갔다. 지금 바는 **잘림으로 끊기지 않은 연속 성공 구간**에서 채워져야 한다(아래
     * 질의의 섬 계수) — 그래서 잘린 행이 매 호출에 서는 이 꼴은 구간이 하나씩으로 쪼개져 바에
     * 못 미친다.
     */
    @Test
    fun `하루 두 번 돌아도 매 호출에서 한 슬롯만 성공하면 덮임이 아니다`() {
        val yesterday = Instant.parse("2026-12-03T04:12:00Z")
        insertRun(SourceEndpoint.NOTICE_LIST, DAY.minusDays(1), yesterday)
        insertRun(SourceEndpoint.NOTICE_LIST, DAY.minusDays(1), yesterday.plusSeconds(120))
        // 07:10 호출 — 공사 성공 · 용역 잘림. 13:10 호출도 같다(조회일 창이 겹쳐 같은 날을 다시 쓴다).
        val morning = Instant.parse("2026-12-04T07:12:00Z")
        val afternoon = Instant.parse("2026-12-04T13:12:00Z")
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, morning)
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, morning.plusSeconds(120), truncated = true)
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, afternoon)
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, afternoon.plusSeconds(120), truncated = true)

        val read = coverage().coverageOf(CollectionBranch.NOTICE_LIST, TWO_SLOTS)

        read?.coveredThrough shouldBe DAY.minusDays(1)
        read?.lastRunAt shouldBe yesterday.plusSeconds(120)
    }

    /**
     * **앞선 호출이 온전했으면 뒤의 반쪽이 그 날을 깎지 않는다.** 섬 계수가 「마지막 잘림 뒤」가
     * 아니라 **연속 성공의 최댓값**이어야 하는 이유다 — 아니면 오후 한 번의 잘림이 오전에 다 받은
     * 날을 낡음으로 돌린다(쓰이지 않는 거짓 경보).
     */
    @Test
    fun `온전한 호출 뒤에 반쪽 호출이 와도 그 날은 덮임이다`() {
        val morning = Instant.parse("2026-12-04T07:12:00Z")
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, morning)
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, morning.plusSeconds(120))
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, Instant.parse("2026-12-04T13:12:00Z"), truncated = true)

        val read = coverage().coverageOf(CollectionBranch.NOTICE_LIST, TWO_SLOTS)

        read?.coveredThrough shouldBe DAY
        read?.lastRunAt shouldBe morning.plusSeconds(120)
    }

    /** 반쪽 호출 뒤 온전한 호출이 오면 그 날은 **되찾는다** — 섬이 잘림 뒤에서 다시 선다. */
    @Test
    fun `반쪽 호출 뒤 온전한 호출이 오면 그 날은 덮임이다`() {
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, Instant.parse("2026-12-04T07:12:00Z"), truncated = true)
        val afternoon = Instant.parse("2026-12-04T13:12:00Z")
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, afternoon)
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, afternoon.plusSeconds(120))

        val read = coverage().coverageOf(CollectionBranch.NOTICE_LIST, TWO_SLOTS)

        read?.coveredThrough shouldBe DAY
        read?.lastRunAt shouldBe afternoon.plusSeconds(120)
    }

    /**
     * **현 거동의 특성 test — 행을 남기지 않은 업종은 가려지지 않는다**(수정 r3 · vr G1).
     *
     * 섬의 경계는 **잘린 행뿐이고 호출 경계가 아니다**. 그래서 한 업종이 여러 호출에서 성공하고
     * 다른 업종이 그 사이에 **잘린 행조차 남기지 않으면** 구간이 바를 채운다 — 이 test 가 그
     * 사각의 증인이다(검증 레인의 실 PostgreSQL probe 꼴: 07:10 공사 성공 · 13:10 공사 성공 ·
     * 용역 행 없음 → 당일 덮임). **이것은 잠그려는 거동이 아니라 알려진 한계의 기록**이고, 닫으려면
     * 수집 기록에 슬롯 축이 필요하다(`OPEN-17C-COVERAGE-SLOT-COUNT-NOT-SET` — 마이그레이션).
     *
     * 이 꼴이 운영에서 생기는 길은 둘이다: 슬롯에서 예외로 run 이 죽거나 프로세스가 끊길 때(**둘 다
     * unit 실패라 `OnFailure` 경보가 뜬다**)와, **단일 업종 수동 run**(`--categories construction`)을
     * 두 번 이상 돌릴 때(경보가 없다). 질의는 그 둘을 가를 수 없다 — 행이 없는 것은 질의에 보이지
     * 않는다.
     */
    @Test
    fun `같은 업종이 두 호출에서 성공하고 다른 업종이 행을 남기지 않으면 덮임으로 센다 — 현 거동`() {
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, Instant.parse("2026-12-04T07:12:00Z"))
        val afternoon = Instant.parse("2026-12-04T13:12:00Z")
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, afternoon)

        val read = coverage().coverageOf(CollectionBranch.NOTICE_LIST, TWO_SLOTS)

        read?.coveredThrough shouldBe DAY
        read?.lastRunAt shouldBe afternoon
    }

    /** 잘린 슬롯은 **계수에도** 들지 않는다 — 성공 집합 밖이라는 성질이 바 아래에서도 같다. */
    @Test
    fun `잘린 슬롯은 덮임의 계수를 채우지 않는다`() {
        val at = Instant.parse("2026-12-04T04:10:00Z")
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, at)
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, at.plusSeconds(60), truncated = true)

        coverage().coverageOf(CollectionBranch.NOTICE_LIST, TWO_SLOTS) shouldBe null
    }

    @Test
    fun `갈래는 자기 엔드포인트의 행만 센다`() {
        insertRun(SourceEndpoint.NOTICE_LIST, DAY, Instant.parse("2026-12-04T04:10:00Z"))
        insertRun(SourceEndpoint.OPENING_AWARD_LIST, DAY, Instant.parse("2026-12-04T05:10:00Z"))

        coverage().coverageOf(CollectionBranch.NOTICE_LIST, ONE_SLOT)?.coveredThrough shouldBe DAY
        coverage().coverageOf(CollectionBranch.OPENING_RESULT_LIST, ONE_SLOT) shouldBe null
    }
}
