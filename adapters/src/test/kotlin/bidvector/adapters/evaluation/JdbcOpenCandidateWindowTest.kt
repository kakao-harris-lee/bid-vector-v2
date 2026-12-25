package bidvector.adapters.evaluation

import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.adapters.persistence.TEST_NOTICE_URL_HOSTS
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.NoticeStatus
import bidvector.sharedkernel.NoticeRound
import bidvector.workflow.strategy.Clock
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/**
 * **요건 수집의 후보가 평가 후보와 같은 성질을 쓴다**(M19/19B D-12) — 창 상한 하나만 더한다.
 *
 * 판정의 기준을 **출하 평가 포트**로 두는 것이 이 class 의 중심이다: 기대값을 손으로 적으면 그
 * 목록이 술어의 둘째 문면이 되고, 두 문면이 갈리는 날을 아무도 보지 못한다. 그래서 기대는
 * [JdbcCandidateSource] 가 **사전 거르기 없이** 낸 후보 가운데 마감이 상한 이하인 것이고, 관측은
 * [JdbcOpenCandidateWindow] 가 낸 전 쪽의 합이다. 둘이 갈리면 어느 쪽이 틀렸는지가 아니라
 * **둘이 다른 것을 묻고 있다**는 사실이 선다.
 *
 * **표본은 세 축의 곱이다** — 상태([NoticeStatus.entries] 전부) × 차수 꼴(단독 · 둘 중 낮은 쪽 ·
 * 둘 중 높은 쪽 · 높은 쪽이 취소인데 낮은 쪽이 열림) × 마감 꼴(지남 · 기준 시각과 같음 · 창 안 ·
 * 상한과 같음 · 창 밖). 성질마다 **빠지는 행이 한 줄 이상**임은 따로 단언한다(아래) — 등식만
 * 두면 양쪽이 같은 것을 **빠뜨릴** 때 초록이다.
 *
 * 시계는 **주입된 하나**다(질의가 DB `now()` 를 쓰지 않는다) — 그래서 「마감이 기준 시각과 정확히
 * 같다」를 잴 수 있다. 조사 질의와의 대조는 두 시계가 다른 축이고 그쪽은
 * `RequirementCandidateCensusParityTest` 가 진다.
 */
class JdbcOpenCandidateWindowTest : PersistenceTestSupport() {
    private val now = Instant.parse("2026-12-20T00:00:00Z")

    private val clock = Clock { now }

    private val upperBound: Instant = now.plus(WINDOW)

    /** 마감 꼴 다섯 — 이름이 공고번호의 꼬리로 들어가 단언이 그 행을 지목한다. */
    private val deadlines: Map<String, Instant> =
        mapOf(
            "PAST" to now.minus(Duration.ofDays(1)),
            "ATNOW" to now,
            "IN" to now.plus(Duration.ofDays(5)),
            "ATCAP" to upperBound,
            "OUT" to upperBound.plus(Duration.ofDays(1)),
        )

    @Test
    fun `창 안의 후보 집합이 평가 후보 가운데 마감 상한 이하인 것과 같다`() {
        seedShapes()

        val expected =
            JdbcCandidateSource(dataSource(), clock, CAP, TEST_NOTICE_URL_HOSTS)
                .openCandidates(fullScanPrefilter())
                .candidates
                .filter { notice -> notice.deadlineAt?.isAfter(upperBound) == false }
                .map { it.id }
                .toSet()
        val observed = allPages(size = PAGE).toSet()

        // 빈 집합끼리의 등식은 아무것도 말하지 않는다.
        expected.shouldNotBeEmpty()
        observed shouldBe expected
    }

    /**
     * **성질마다 빠지는 행이 한 줄 이상이다** — 위 등식이 「둘 다 전건을 낸다」로 서지 않게 한다.
     *
     * 넷을 따로 든다: 입찰할 수 없는 상태 · 낡은 차수 · 하한의 한 점 · 상한 밖. 낡은 차수 쪽은
     * **그 번호의 높은 차수가 후보로 남는 것**까지 함께 단언한다(번호가 통째로 사라지는 것과
     * 낮은 차수만 떨어지는 것은 다른 사실이다).
     */
    @Test
    fun `성질마다 빠지는 행이 한 줄 이상이다`() {
        seedShapes()

        val observed = allPages(size = PAGE).toSet()

        val notBiddable = NoticeStatus.entries - biddableStatuses()
        notBiddable.shouldNotBeEmpty()
        notBiddable.forEach { status ->
            withClue("입찰할 수 없는 상태 $status 의 단독 차수가 창 안에 있다") {
                observed shouldNotContain idOf("W-SOLO-$status-IN", "000")
            }
        }
        withClue("낡은 차수 — 열려 있고 마감이 창 안이지만 더 높은 차수가 있다") {
            observed shouldNotContain idOf("W-LOW-${NoticeStatus.Open}-IN", "000")
        }
        withClue("그 번호의 높은 차수는 후보로 남는다") {
            observed shouldContain idOf("W-LOW-${NoticeStatus.Open}-IN", "001")
        }
        withClue("하한의 한 점 — 마감이 기준 시각과 정확히 같다") {
            observed shouldNotContain idOf("W-SOLO-${NoticeStatus.Open}-ATNOW", "000")
        }
        withClue("상한 밖") {
            observed shouldNotContain idOf("W-SOLO-${NoticeStatus.Open}-OUT", "000")
        }
    }

    /**
     * **높은 쪽이 취소면 낮은 쪽이 되살아나지 않는다** — 유효 차수 부분질의의 모집단이 `notice`
     * 전체이고 상태·마감 조건이 없다는 사실의 증인이다. 그 부분질의에 상태 조건을 거는 변이는
     * 취소된 001 을 보지 못해 000 을 최고로 삼고, 그러면 이 단언이 붉는다.
     */
    @Test
    fun `높은 쪽이 취소인데 낮은 쪽이 열려 있으면 둘 다 후보가 아니다`() {
        seedShapes()

        val observed = allPages(size = PAGE).toSet()

        observed shouldNotContain idOf("W-CANCELTOP-IN", "000")
        observed shouldNotContain idOf("W-CANCELTOP-IN", "001")
    }

    /** 창의 두 끝이 다르다 — 상한은 끝을 포함하고 하한은 반개구간이다(D-4). */
    @Test
    fun `마감이 상한과 같으면 후보고 기준 시각과 같으면 아니다`() {
        seedShapes()

        val observed = allPages(size = PAGE).toSet()

        observed shouldContain idOf("W-SOLO-${NoticeStatus.Open}-ATCAP", "000")
        observed shouldNotContain idOf("W-SOLO-${NoticeStatus.Open}-ATNOW", "000")
    }

    /**
     * **쪽을 이어 붙인 것이 한 번에 읽은 차례와 같다** — 겹침 0 · 빈틈 0 · 끝 다음 쪽은 빈 목록.
     *
     * 쪽 크기 1 로 재는 이유는 쪽 경계가 **같은 마감의 행 가운데**를 지나게 하기 위해서다. 표본의
     * `W-LOW-*` 번호들은 전부 같은 마감(창 안)의 001 차수를 갖고 있어 동률이 여럿이고, 동률 정렬을
     * 빼면 `OFFSET` 이 가리키는 행이 질의마다 달라져 이 등식이 깨진다.
     */
    @Test
    fun `쪽 크기 1 로 이어 붙인 것이 한 번에 읽은 차례와 같다`() {
        seedShapes()

        val whole = window().noticeIds(now, upperBound, page = 0, size = CAP, kept = unnarrowedWindowFragment())
        val stitched = allPages(size = 1)

        whole.size shouldBeGreaterThan 1
        withClue("같은 마감의 행이 여럿이어야 동률 정렬을 잰다") {
            whole.count { it.number.value.startsWith("W-LOW-") } shouldBeGreaterThan 1
        }
        stitched shouldBe whole
        stitched.toSet() shouldHaveSize stitched.size
        val beyondEnd =
            window().noticeIds(now, upperBound, page = whole.size, size = 1, kept = unnarrowedWindowFragment())
        beyondEnd.shouldBeEmpty()
    }

    /**
     * 쪽 번호 음수 · 쪽 크기 0 은 **질의를 내기 전에** 거절한다. 그 사실의 증인이 **닿지 않는
     * `DataSource`** 다 — 질의가 나갔다면 연결 실패가 먼저 터진다(`NotificationSweepWiringTest`
     * 가 같은 축을 같은 꼴로 적는다).
     */
    @Test
    fun `쪽 번호 음수와 쪽 크기 0 은 질의를 내기 전에 거절한다`() {
        val unreachable = JdbcOpenCandidateWindow(unreachableDataSource())

        shouldThrow<IllegalArgumentException> {
            unreachable.noticeIds(now, upperBound, page = -1, size = 10, kept = unnarrowedWindowFragment())
        }
        shouldThrow<IllegalArgumentException> {
            unreachable.noticeIds(now, upperBound, page = 0, size = 0, kept = unnarrowedWindowFragment())
        }
    }

    @Test
    fun `후보가 없으면 첫 쪽이 빈 목록이다 — 예외가 아니다`() {
        window().noticeIds(now, upperBound, page = 0, size = PAGE, kept = unnarrowedWindowFragment()).shouldBeEmpty()
    }

    private fun window() = JdbcOpenCandidateWindow(dataSource())

    private fun allPages(size: Int): List<NoticeId> {
        val collected = mutableListOf<NoticeId>()
        var page = 0
        while (true) {
            val read = window().noticeIds(now, upperBound, page, size, unnarrowedWindowFragment())
            if (read.isEmpty()) return collected
            collected += read
            page += 1
            check(page <= PAGE_WALK_LIMIT) { "쪽이 끝나지 않는다 — 표본보다 많이 걸었다" }
        }
    }

    /**
     * 표본 — 상태 × 차수 꼴 × 마감 꼴. 차수 꼴 셋(`SOLO`·`LOW`·`HIGH`)은 상태 축과 곱하고, 넷째
     * (`CANCELTOP`)는 「높은 쪽이 취소 · 낮은 쪽이 열림」이 정의라 마감 축과만 곱한다.
     */
    private fun seedShapes() {
        NoticeStatus.entries.forEach { status ->
            deadlines.forEach { (shape, deadline) ->
                seedRow("W-SOLO-$status-$shape", "000", status, deadline)
                // 낮은 쪽 — 더 높은 차수가 창 안에 열려 있다(그 001 은 후보다).
                seedRow("W-LOW-$status-$shape", "000", status, deadline)
                seedRow("W-LOW-$status-$shape", "001", NoticeStatus.Open, inWindow())
                // 높은 쪽 — 낮은 차수가 창 안에 열려 있어도 최고 차수의 사실이 그 번호를 정한다.
                seedRow("W-HIGH-$status-$shape", "000", NoticeStatus.Open, inWindow())
                seedRow("W-HIGH-$status-$shape", "001", status, deadline)
            }
        }
        deadlines.forEach { (shape, deadline) ->
            seedRow("W-CANCELTOP-$shape", "000", NoticeStatus.Open, deadline)
            seedRow("W-CANCELTOP-$shape", "001", NoticeStatus.Cancelled, inWindow())
        }
    }

    private fun inWindow(): Instant = deadlines.getValue("IN")

    /**
     * 행 하나 — 상태는 쓰기 경로가 정규화하는 축이라 심은 뒤 한 칸을 직접 고친다(공유 하네스의
     * `updateNoticeColumn` 이 그 유일한 길이고, 신선도 가드가 요구하는 새 관측을 함께 남긴다).
     */
    private fun seedRow(
        number: String,
        round: String,
        status: NoticeStatus,
        deadline: Instant,
    ): NoticeId {
        val id = seedNotice(number, observedAt = now, round = round, deadlineAt = deadline)
        if (status != NoticeStatus.Open) updateNoticeColumn(id, "status", status.name, now.plusSeconds(1))
        return id
    }

    private fun idOf(
        number: String,
        round: String,
    ): NoticeId = NoticeId(NoticeNumber.of(number), NoticeRound.of(round))

    private companion object {
        /** 운영 창과 같은 일수 — 이 class 가 재는 것은 창의 **두 끝**이고 그 값 자체가 아니다. */
        private val WINDOW: Duration = Duration.ofDays(30)

        /** 표본보다 넉넉한 상한 — 절삭이 끼어들면 등식이 다른 것을 잰다. */
        private const val CAP = 500

        private const val PAGE = 7

        private const val PAGE_WALK_LIMIT = 1_000
    }
}
