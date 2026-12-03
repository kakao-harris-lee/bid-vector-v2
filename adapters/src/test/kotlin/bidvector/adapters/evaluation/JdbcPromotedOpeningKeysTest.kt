package bidvector.adapters.evaluation

import bidvector.adapters.persistence.JdbcNoticeRepository
import bidvector.adapters.persistence.JdbcOpeningResultRepository
import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.procurement.BusinessCategory
import bidvector.procurement.CategoryCode
import bidvector.procurement.CategoryLabel
import bidvector.procurement.DrawNumberObservation
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.OpeningRankOneOutcome
import bidvector.procurement.OpeningResult
import bidvector.procurement.PersistOutcome
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.ResolvedBaseAmount
import bidvector.procurement.SourceEndpoint
import bidvector.sharedkernel.Currency
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.Provenance
import bidvector.sharedkernel.VatTreatment
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.sql.Connection
import java.time.Instant
import javax.sql.DataSource

private val OBSERVED_AT: Instant = Instant.parse("2026-11-20T00:00:00Z")

/**
 * [JdbcPromotedOpeningKeys] — 승격 행의 키를 **전부 한 번씩** 내는지, 공고가 없는 승격 행도 내는지
 * (그 행이 ⓔ 의 입력이다), 승격되지 않은 공고는 내지 않는지를 잰다. `fetchSize` 를 1 로 두고도 같은
 * 집합이 나오는 것이 커서가 섰다는 뜻이다(`autoCommit=false` 가 없으면 드라이버가 그 값을 무시한다).
 */
class JdbcPromotedOpeningKeysTest : PersistenceTestSupport() {
    @Test
    fun `승격된 개찰 행의 키를 기본 키 순서로 전부 낸다`() {
        val second = seedPromoted("GAUGE-SCAN-002")
        val first = seedPromoted("GAUGE-SCAN-001")
        // 승격되지 않은 공고 — 개찰 행이 없으므로 스캔에 없어야 한다(음성 대조).
        seedNotice(idOf("GAUGE-SCAN-NO-OPENING"))

        scan(fetchSize = 1000) shouldBe listOf(first, second)
    }

    @Test
    fun `공고 상세가 없는 승격 행도 낸다 — 그 행이 상세 공백의 입력이다`() {
        val orphan = idOf("GAUGE-SCAN-ORPHAN-001")
        seedOpening(orphan)

        scan(fetchSize = 1000) shouldBe listOf(orphan)
    }

    @Test
    fun `fetchSize 가 1 이어도 같은 집합이 나온다 — 커서가 섰다`() {
        val first = seedPromoted("GAUGE-SCAN-CURSOR-001")
        val second = seedPromoted("GAUGE-SCAN-CURSOR-002")
        val third = seedPromoted("GAUGE-SCAN-CURSOR-003")

        scan(fetchSize = 1) shouldBe listOf(first, second, third)
    }

    @Test
    fun `fetchSize 0 은 거부한다 — 전 행을 당긴다는 뜻이다`() {
        shouldThrow<IllegalArgumentException> { JdbcPromotedOpeningKeys(dataSource(), fetchSize = 0) }
    }

    /**
     * **커서가 서는 조건 둘을 연결에 실제로 건다**(D-15). 위 「fetchSize 1」 test 는 **결과 집합**만
     * 보므로 `autoCommit = false` 를 지운 변이에서 초록이다(드라이버가 전 행을 당겨도 같은 행이
     * 나온다) — 그 변이를 잡는 자리가 여기다. 읽기 전용 여부도 같은 자리에서 센다.
     */
    @Test
    fun `커서 조건 둘과 읽기 전용을 연결에 건다 — 결과 집합으로는 보이지 않는 축`() {
        seedPromoted("GAUGE-SCAN-CONN-001")
        val calls = mutableListOf<String>()

        JdbcPromotedOpeningKeys(RecordingDataSource(dataSource(), calls), fetchSize = 7).forEach { }

        calls shouldBe listOf("autoCommit=false", "readOnly=true", "rollback")
    }

    private fun scan(fetchSize: Int): List<NoticeId> {
        val seen = mutableListOf<NoticeId>()
        JdbcPromotedOpeningKeys(dataSource(), fetchSize).forEach { seen += it }
        return seen
    }

    private fun idOf(number: String): NoticeId = NoticeId(NoticeNumber.of(number), NoticeRound.of("000"))

    private fun seedPromoted(number: String): NoticeId {
        val id = idOf(number)
        seedNotice(id)
        seedOpening(id)
        return id
    }

    private fun seedNotice(id: NoticeId) {
        val observation =
            RawNoticeObservation.of(
                mapOf(RawKey("bidNtceNo") to id.number.value, RawKey("bidNtceOrd") to id.round.value),
                SourceEndpoint.NOTICE_LIST,
                OBSERVED_AT,
            )
        val key = appendRawObservation(observation)
        val command =
            NoticeCollected(
                id = id,
                businessCategory = BusinessCategory(CategoryCode.of("A01"), CategoryLabel("공사")),
                baseAmount =
                    ResolvedBaseAmount.Direct.of(
                        1_000_000_000L,
                        Currency.KRW,
                        VatTreatment.INCLUSIVE,
                        Provenance.Published(id.round),
                    ),
                estimatedAmount = null,
                allocatedBudget = null,
                floorRate = null,
                deadlineAt = null,
                openingScheduledAt = null,
                raw = observation,
            )
        JdbcNoticeRepository(dataSource()).persist(command, key) shouldBe PersistOutcome.Inserted
    }

    private fun seedOpening(id: NoticeId) {
        val observation =
            RawNoticeObservation.of(emptyMap(), SourceEndpoint.OPENING_RESULT_LIST, OBSERVED_AT.minusSeconds(1))
        val result =
            OpeningResult(
                noticeId = id,
                winningRate = null,
                derivedBaseAmount = null,
                observedAt = OBSERVED_AT.minusSeconds(1),
                actualOpeningAt = null,
                reservePrices = emptyList(),
                openingRankOne = OpeningRankOneOutcome.NotObserved,
                drawNumbers = DrawNumberObservation.NotObserved,
            )
        JdbcOpeningResultRepository(dataSource()).persist(result, appendRawObservation(observation))
    }
}

/**
 * 연결에 건 **설정만** 기록하는 대역 — 나머지 멤버는 전부 위임한다(Kotlin 인터페이스 위임이라 손으로
 * 구현할 멤버가 둘·셋뿐이고, JDBC 전체를 흉내내는 가짜를 만들지 않는다).
 */
private class RecordingDataSource(
    private val delegate: DataSource,
    private val calls: MutableList<String>,
) : DataSource by delegate {
    override fun getConnection(): Connection = RecordingConnection(delegate.connection, calls)
}

private class RecordingConnection(
    private val delegate: Connection,
    private val calls: MutableList<String>,
) : Connection by delegate {
    override fun setAutoCommit(autoCommit: Boolean) {
        calls += "autoCommit=$autoCommit"
        delegate.autoCommit = autoCommit
    }

    override fun setReadOnly(readOnly: Boolean) {
        calls += "readOnly=$readOnly"
        delegate.isReadOnly = readOnly
    }

    override fun rollback() {
        calls += "rollback"
        delegate.rollback()
    }
}
