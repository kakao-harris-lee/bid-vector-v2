package bidvector.adapters.evaluation

import bidvector.adapters.notice.JdbcNoticeSearch
import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.adapters.persistence.TEST_NOTICE_URL_HOSTS
import bidvector.adapters.qualification.JdbcRequirementStore
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.NoticeStatus
import bidvector.qualification.RequirementCollection
import bidvector.sharedkernel.NoticeRound
import bidvector.workflow.notice.NoticeSearchParameters
import bidvector.workflow.notice.NoticeSearchRequest
import bidvector.workflow.notice.parseNoticeSearchParameters
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import kotlin.io.path.readText

/**
 * **요건 후보 조사 질의와 출하가 같은 수를 낸다**(M19/19B D-11) — 그 질의의 「앞」과 「뒤」가
 * `milestone-19.md` 완료 조건 5 의 증인이고, 증인이 증인이려면 출하와 묶여 있어야 한다.
 *
 * 맞대는 짝이 둘이다. **앞**(`B.before`)의 상대는 **출하된 검색 포트**다 — 오늘 요건 수집이 쓰던
 * 조건이 그 포트의 마감 구간 둘뿐이었으므로, 「지금 조건의 후보」가 무엇인지 아는 자리는 그
 * 포트다. **뒤**(`B.after`)의 상대는 이 slice 가 세운 창 읽기 클래스의 **전 쪽의 합**이다.
 *
 * **질의 문자열을 이 test 가 다시 적지 않는다** — 커밋된 질의 파일에서 본문을 뽑아 그대로 돌린다.
 * 뽑는 자리의 표지가 정확히 한 번 맞지 않으면 **던진다**: 조용히 빈 문자열을 돌리면 등식이
 * 0 == 0 으로 서고 아무것도 말하지 않는다. 파일 경로는 Gradle 이 **선언 입력과 함께** 넘긴다
 * (`CandidateCensusParityTest` 의 선례 — 없으면 질의만 고친 변경에서 task 가 UP-TO-DATE 다).
 *
 * **두 시계가 다르다.** 질의는 DB 의 `now()` 를 쓰고(읽기 통로가 인자를 받지 않는다) 출하 둘은
 * 이 test 가 주입한 시각을 쓴다. 그래서 표본의 마감을 양쪽 지금에서 **하루 이상** 떨어뜨린다 —
 * 그 차이(밀리초)가 어느 행도 가르지 못한다. 「하한의 한 점」 축은 그 사이에 사는 축이라 이
 * test 가 재지 않는다(그 자리는 `JdbcOpenCandidateWindowTest` 가 주입 시계로 잰다).
 */
class RequirementCandidateCensusParityTest : PersistenceTestSupport() {
    /** 양쪽 지금의 차이보다 한참 큰 간격으로 표본을 놓는다 — 가장 가까운 마감이 하루 뒤다. */
    private val now: Instant = Instant.now()

    private val upperBound: Instant = now.plus(Duration.ofDays(censusWindowDays().toLong()))

    @Test
    fun `조사 질의의 창 일수가 운영 래퍼에 넘기는 값과 같다`() {
        val operational = requirementWindowDaysIn(prodPathLinesPath.readText())

        operational.shouldNotBeEmpty()
        withClue("운영 argv 의 창 일수가 둘 이상으로 갈려 있다: $operational") {
            operational.size shouldBe 1
        }
        censusWindowDays() shouldBe operational.single()
    }

    /**
     * **창 일수는 요건 갈래 줄에서만 뽑는다**(cr r1 LOW). 등록부를 전수로 훑으면 다른 갈래가 같은
     * 플래그를 쓰는 날 조용히 섞인다 — 값이 같으면 주장이 넓어지고(「요건 갈래의 값」이 아니라
     * 「저장소 전체의 값」) 다르면 조사 질의와 무관한 실패로 읽는 사람을 엉뚱한 데로 보낸다.
     *
     * 뽑은 줄이 **0 이면 던진다** — 등록부에서 그 래퍼 줄이 사라지는 날 빈 집합이 조용히 돌아오면
     * 위 등식이 `shouldNotBeEmpty` 로만 걸리고 그 실패가 사유를 말하지 않는다.
     *
     * **거른 줄에서 값이 하나가 아니어도 던진다**(vr L-3). 그 꼴은 `shouldNotBeEmpty` 가 보지
     * 못한다 — 형제 요건 줄이 값을 하나 내면 집합이 비지 않기 때문이다.
     */
    @Test
    fun `창 일수는 요건 갈래 줄에서만 뽑는다`() {
        val synthetic =
            """
            | ./tools/prod-opening-collection.sh --deadline-window-days 99 --state-dir /x
            | ./tools/prod-requirement-collection.sh --calls-per-day 10 --deadline-window-days 30 --state-dir /y
            """.trimIndent()

        requirementWindowDaysIn(synthetic) shouldBe setOf(30)
        // **메시지까지 본다**(cr NIT) — 어느 `check` 가 섰는지 못박지 않으면 술어가 옮겨 가는 날
        // 던지는 자리가 바뀌어도 이 셋이 조용히 따라간다.
        shouldThrow<IllegalStateException> {
            requirementWindowDaysIn("| ./tools/prod-opening-collection.sh --deadline-window-days 99")
        }.message shouldContain "담은 줄을 찾지 못했다"
        // 값을 뽑지 못한 요건 줄은 **형제 요건 줄의 값에 가려진다** — 그 줄이 조용히 빠지면 집합이
        // `{30}` 하나로 서서 초록이다(vr L-3). 공백 둘과 플래그 부재가 그 꼴이다.
        val valued = "| ./tools/prod-requirement-collection.sh --deadline-window-days 30\n"
        shouldThrow<IllegalStateException> {
            requirementWindowDaysIn(valued + "| ./tools/prod-requirement-collection.sh --deadline-window-days  31")
        }.message shouldContain "정확히 하나"
        shouldThrow<IllegalStateException> {
            requirementWindowDaysIn(valued + "| ./tools/prod-requirement-collection.sh --calls-per-day 10")
        }.message shouldContain "정확히 하나"
    }

    /**
     * 질의가 적은 상태 글자가 출하의 입찰 가능 집합과 같다 — 표본이 가르는 것(오늘의 값)과
     * **도메인에 상태가 느는 날**은 서로를 갈음하지 않는다(`CandidateCensusParityTest` 와 같은 축).
     */
    @Test
    fun `조사 질의의 상태 집합이 출하의 입찰 가능 집합과 같다`() {
        val fromCensus = censusCandidateStatuses()

        fromCensus.shouldNotBeEmpty()
        fromCensus shouldBe biddableStatuses().map { it.name }.toSet()
    }

    @Test
    fun `앞 수는 검색 포트의 총수와 같고 뒤 수는 창 읽기 클래스의 전 쪽과 같다`() {
        seedSamples()
        val census = runCensus()

        val searchTotal = searchPortTotal()
        val windowed = allWindowPages()

        withClue("빈 표본의 등식은 아무것도 말하지 않는다") {
            searchTotal shouldBeGreaterThan 0
            windowed.size shouldBeGreaterThan 0
        }
        withClue("좁히지 않으면 두 수가 같아 이 test 가 공허하다") {
            searchTotal shouldBeGreaterThan windowed.size
        }
        census.getValue("B.before") shouldBe searchTotal
        census.getValue("B.after") shouldBe windowed.size
    }

    /**
     * 분해가 `before − after` 를 **덮는다**(잔차 0)는 것과, 그 분해의 각 칸이 **공허하지 않다**는
     * 것을 함께 잰다. 잔차만 보면 분해가 통째로 0 일 때도 참이다(그때는 `before == after` 라
     * 위 test 가 먼저 붉지만, 이 줄들이 어느 성질이 비었는지를 말한다).
     */
    @Test
    fun `빠진 수의 분해가 잔차 0 으로 앞뒤의 차를 덮는다`() {
        seedSamples()
        val census = runCensus()

        census.getValue("C.residual") shouldBe 0
        census.getValue("C.dropped_status_only") shouldBeGreaterThan 0
        census.getValue("C.dropped_stale_round_only") shouldBeGreaterThan 0
        census.getValue("C.dropped_both") shouldBeGreaterThan 0
        val decomposed =
            census.getValue("C.dropped_status_only") +
                census.getValue("C.dropped_stale_round_only") +
                census.getValue("C.dropped_both") +
                census.getValue("C.dropped_lower_bound_point")
        decomposed shouldBe census.getValue("B.before") - census.getValue("B.after")
    }

    /** 남은 몫의 두 칸이 좁힌 뒤를 가른다 — 날을 두고 다시 셀 때 창 전체의 진도가 이 둘로 선다. */
    @Test
    fun `좁힌 뒤가 저장된 몫과 남은 몫으로 갈린다`() {
        seedSamples()
        // 요건 헤더 하나를 **출하 쓰기 경로로** 적는다 — 두 칸이 모두 공허하지 않아야 합이 뜻을 갖는다.
        JdbcRequirementStore(dataSource()).save(
            NoticeId(NoticeNumber.of("RQC-LIVE-1"), NoticeRound.of("000")),
            RequirementCollection.Collected(emptyList()),
            emptyList(),
        )
        val census = runCensus()

        census.getValue("D.after_stored") shouldBeGreaterThan 0
        census.getValue("D.after_remaining") shouldBeGreaterThan 0
        census.getValue("D.after_stored") + census.getValue("D.after_remaining") shouldBe
            census.getValue("B.after")
    }

    /**
     * 표본 — 분해의 세 칸이 각각 한 줄 이상이고, 창 밖 둘이 `before` 에도 들지 않는다.
     *
     * 「하한의 한 점」은 심지 않는다: 그 행의 마감은 DB `now()` 와 **정확히** 같아야 하는데 이
     * 하네스는 그 시각을 쥘 수 없다(위 클래스 KDoc).
     */
    private fun seedSamples() {
        seedRow("RQC-LIVE-1", "000", NoticeStatus.Open, now.plus(Duration.ofDays(1)))
        seedRow("RQC-LIVE-2", "000", NoticeStatus.Renoticed, now.plus(Duration.ofDays(2)))
        // 상태 때문에만 빠진다 — 단독 차수라 유효 차수는 통과한다.
        seedRow("RQC-CANCELLED", "000", NoticeStatus.Cancelled, now.plus(Duration.ofDays(3)))
        // 낡은 차수 때문에만 빠진다 — 둘 다 열려 있고 마감이 창 안이다.
        seedRow("RQC-STALE", "000", NoticeStatus.Open, now.plus(Duration.ofDays(4)))
        seedRow("RQC-STALE", "001", NoticeStatus.Open, now.plus(Duration.ofDays(5)))
        // 둘 다 — 낮은 차수가 취소이고 더 높은 차수가 있다.
        seedRow("RQC-BOTH", "000", NoticeStatus.Cancelled, now.plus(Duration.ofDays(6)))
        seedRow("RQC-BOTH", "001", NoticeStatus.Open, now.plus(Duration.ofDays(7)))
        // 창 밖 둘 — 앞 수의 모집단에도 들지 않는다.
        seedRow("RQC-PAST", "000", NoticeStatus.Open, now.minus(Duration.ofDays(1)))
        seedRow("RQC-BEYOND", "000", NoticeStatus.Open, upperBound.plus(Duration.ofDays(1)))
    }

    private fun seedRow(
        number: String,
        round: String,
        status: NoticeStatus,
        deadline: Instant,
    ) {
        val id = seedNotice(number, observedAt = now, round = round, deadlineAt = deadline)
        if (status != NoticeStatus.Open) updateNoticeColumn(id, "status", status.name, now.plusSeconds(1))
    }

    /** 오늘 요건 수집이 쓰던 조건 그대로 — 마감 구간 둘뿐이고 조건의 생산 경로는 검색 계약의 파서다. */
    private fun searchPortTotal(): Int {
        val parameters =
            NoticeSearchParameters(
                deadlineFrom = now.toString(),
                deadlineTo = upperBound.toString(),
                page = "0",
                size = "1",
            )
        val criteria =
            when (val request = parseNoticeSearchParameters(parameters)) {
                is NoticeSearchRequest.Accepted -> request.criteria
                is NoticeSearchRequest.Rejected -> error("검색 계약이 조건을 거부했다: ${request.reason}")
            }
        return JdbcNoticeSearch(dataSource(), TEST_NOTICE_URL_HOSTS).search(criteria).totalCount.toInt()
    }

    private fun allWindowPages(): List<NoticeId> {
        val window = JdbcOpenCandidateWindow(dataSource())
        val collected = mutableListOf<NoticeId>()
        var page = 0
        while (true) {
            val read = window.noticeIds(now, upperBound, page, PAGE, unnarrowedWindowFragment())
            if (read.isEmpty()) return collected
            collected += read
            page += 1
            check(page <= PAGE_WALK_LIMIT) { "쪽이 끝나지 않는다 — 표본보다 많이 걸었다" }
        }
    }

    /** 질의 본문을 돌려 `절표지 → 수` 로 읽는다. 수가 아닌 줄(기준 시각)은 담지 않는다. */
    private fun runCensus(): Map<String, Int> =
        dataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(censusBody()).use { rows ->
                    buildMap {
                        while (rows.next()) {
                            rows.getString(2).toIntOrNull()?.let { put(rows.getString(1), it) }
                        }
                    }
                }
            }
        }

    private companion object {
        private const val PAGE = 3

        private const val PAGE_WALK_LIMIT = 1_000

        /** 본문이 시작하는 줄 — 트랜잭션 머리(`BEGIN READ ONLY` · 두 timeout)는 JDBC 로 보내지 않는다. */
        private const val BODY_START = "WITH"

        /** 본문이 끝나는 줄 — 이 뒤는 `COMMIT;` 뿐이다. */
        private const val BODY_END = "ORDER BY 1;"

        private val WINDOW_INTERVAL = Regex("""interval '(\d+) days'""")

        private val WINDOW_ARGV = Regex("""--deadline-window-days (\d+)""")

        /** 갈래 앵커 — 이 래퍼를 부르는 줄만 이 test 의 모집단이다. */
        private const val REQUIREMENT_WRAPPER = "prod-requirement-collection.sh"

        private val censusSqlPath: Path =
            Path.of(
                requireNotNull(System.getProperty("bidvector.census.requirementCandidateSql")) {
                    "bidvector.census.requirementCandidateSql 이 없다 — adapters/build.gradle.kts 가 선언 입력으로 넘긴다"
                },
            )

        private val prodPathLinesPath: Path =
            Path.of(
                requireNotNull(System.getProperty("bidvector.runbook.prodPathLines")) {
                    "bidvector.runbook.prodPathLines 가 없다 — adapters/build.gradle.kts 가 선언 입력으로 넘긴다"
                },
            )

        /**
         * 뽑기는 **표지가 정확히 한 번** 맞을 때만 선다. 표지를 잃거나 둘로 늘면 여기서 던진다 —
         * 조용히 빈 문자열을 돌려 등식을 공허하게 만들지 않는다.
         */
        private fun censusBody(): String {
            val lines = censusSqlPath.readText().lines()
            val from = lines.indexOfFirst { it.trim() == BODY_START }
            check(from >= 0) { "질의에서 `$BODY_START` 줄을 찾지 못했다: $censusSqlPath" }
            check(lines.count { it.trim() == BODY_START } == 1) { "`$BODY_START` 줄이 둘 이상이다" }
            val to = lines.indexOfFirst { it.trim() == BODY_END }
            check(to > from) { "질의에서 `$BODY_END` 줄을 찾지 못했다: $censusSqlPath" }
            check(lines.count { it.trim() == BODY_END } == 1) { "`$BODY_END` 줄이 둘 이상이다" }
            return lines.subList(from, to + 1).joinToString("\n")
        }

        private fun censusWindowDays(): Int {
            val found = WINDOW_INTERVAL.findAll(censusSqlPath.readText()).map { it.groupValues[1] }.toList()
            check(found.size == 1) { "질의의 창 간격 리터럴이 하나가 아니다: $found" }
            return found.single().toInt()
        }

        /**
         * 운영 argv 의 창 일수 — **요건 수집 래퍼를 담은 줄로 먼저 거른 뒤** 뽑는다(래퍼 자신은 그
         * 값을 갖고 있지 않다 — 인자로 받는다). 거른 줄이 0 이면 던진다.
         *
         * **거른 줄마다 값이 정확히 하나여야 한다**(vr L-3). 한 줄에서 아무것도 뽑지 못하면 그 줄이
         * 집합에서 조용히 빠지고, 형제 요건 줄이 하나라도 값을 내면 등식이 그 값으로 선다 — 그때
         * 「운영이 넘기는 값」이라는 주장이 **재지 않은 줄을 포함하지 않는다**. 정규식을 `\s+` 로
         * 넓혀 받지 않는다: 래퍼가 받지 않는 꼴은 여기서도 통과시키지 않는다.
         */
        private fun requirementWindowDaysIn(registry: String): Set<Int> {
            val branchLines = registry.lines().filter { it.contains(REQUIREMENT_WRAPPER) }
            check(branchLines.isNotEmpty()) { "등록부에서 `$REQUIREMENT_WRAPPER` 를 담은 줄을 찾지 못했다" }
            return branchLines
                .map { line ->
                    val values = WINDOW_ARGV.findAll(line).map { it.groupValues[1].toInt() }.toList()
                    check(values.size == 1) { "요건 줄에서 창 일수를 정확히 하나 뽑지 못했다: $line" }
                    values.single()
                }.toSet()
        }

        private fun censusCandidateStatuses(): Set<String> {
            val lines = censusSqlPath.readText().lines()
            val statusLine = lines.singleOrNull { it.contains(CENSUS_STATUS_IN_MARKER) }
            check(statusLine != null) { "질의에서 `$CENSUS_STATUS_IN_MARKER` 줄을 한 번 찾지 못했다" }
            return censusStatusLiterals(statusLine)
        }
    }
}
