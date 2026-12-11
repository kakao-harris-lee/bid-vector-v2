package bidvector.adapters.evaluation

import bidvector.adapters.persistence.JdbcNoticeRepository
import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.adapters.persistence.TEST_NOTICE_URL_HOSTS
import bidvector.adapters.persistence.noticeObservation
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticePersistResult
import bidvector.procurement.NoticeTitle
import bidvector.procurement.PersistOutcome
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * **판 번호를 production JDBC 구현에서 잰다**(M17/17D, vr r2-F2).
 *
 * `NoticeEdition.revisionNumber` 의 app 층 단언은 이중체 위에 서 있어서(fake 포트가 내는 수와 응답의 등식)
 * JDBC 구현이 그 칸을 **상수로** 내도 전건이 초록이었다 — verifier 가 `row.revision` → `1L` 변이로
 * 실측했다. 원인은 표본에 **판 번호 ≥ 2 인 행이 없었다**는 것이다: 모든 공고 표본이 갓 심은 1 판이라
 * 상수 `1L` 과 실제 칸이 같은 값을 냈다.
 *
 * 그래서 같은 행을 **두 번 개정하고** 개정마다 포트가 내는 봉투를 읽는다. 쌍 셋(판 번호, 공고명)이
 * 함께 움직이므로 어떤 상수도 이 test 를 통과하지 못하고(비고정점), 「판 번호가 공고와 **같은
 * 행**에서 온다」(D-17D-35 — 둘째 조회로 집지 않는다)도 쌍으로 선다.
 */
class JdbcNoticeByIdRevisionTest : PersistenceTestSupport() {
    private val firstObservedAt = Instant.parse("2026-12-05T00:00:00Z")

    @Test
    fun `포트는 공고 행의 지금 판 번호를 공고 값과 같은 행에서 낸다`() {
        val port = JdbcNoticeById(dataSource(), TEST_NOTICE_URL_HOSTS)
        val first = titleOf("정보시스템 유지보수 용역")
        val id = seedNotice("NOTICE-EDITION-001", observedAt = firstObservedAt, title = first)

        editionOf(port, id) shouldBe (1L to first)

        val second = titleOf("정보시스템 유지보수 용역(1차 정정)")
        reobserve(id, second, firstObservedAt.plusSeconds(3_600)).write shouldBe PersistOutcome.Updated(2L)
        editionOf(port, id) shouldBe (2L to second)

        val third = titleOf("정보시스템 유지보수 용역(2차 정정)")
        reobserve(id, third, firstObservedAt.plusSeconds(7_200)).write shouldBe PersistOutcome.Updated(3L)
        editionOf(port, id) shouldBe (3L to third)
    }

    private fun editionOf(
        port: JdbcNoticeById,
        id: NoticeId,
    ): Pair<Long, NoticeTitle?> {
        val edition = requireNotNull(port.find(id)) { "심은 공고를 포트가 읽지 못했다: $id" }
        return edition.revisionNumber to edition.notice.title
    }

    /** 개정 하나 — 공고명만 새 값으로 재관측한다(존재 가드가 다른 칸을 그대로 두므로 `Updated` 가 갈린다). */
    private fun reobserve(
        id: NoticeId,
        title: NoticeTitle,
        observedAt: Instant,
    ): NoticePersistResult {
        val observation = noticeObservation(id, observedAt)
        val command =
            NoticeCollected(
                id = id,
                businessCategory = null,
                baseAmount = null,
                estimatedAmount = null,
                allocatedBudget = null,
                floorRate = null,
                deadlineAt = null,
                openingScheduledAt = null,
                raw = observation,
                title = title,
            )
        return JdbcNoticeRepository(
            dataSource(),
            TEST_NOTICE_URL_HOSTS,
        ).persist(command, appendRawObservation(observation))
    }

    private fun titleOf(value: String): NoticeTitle = requireNotNull(NoticeTitle.of(value))
}
