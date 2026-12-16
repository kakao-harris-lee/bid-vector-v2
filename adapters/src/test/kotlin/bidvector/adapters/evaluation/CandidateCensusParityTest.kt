package bidvector.adapters.evaluation

import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.adapters.persistence.TEST_NOTICE_URL_HOSTS
import bidvector.procurement.NoticeStatus
import bidvector.workflow.strategy.Clock
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.nio.file.Path
import java.time.Instant
import kotlin.io.path.readText

/**
 * **조사 질의와 출하 술어가 같은 수를 낸다**(M18 후속 묶음 S-1′) — 종결 대조의 완료 조건 4 는 「뒤」의
 * 수를 평가 run 마침 줄의 `scanned=` 로 정했고, 같은 시점의 조사 질의와 **등식으로** 맞댈 상대는 그
 * 질의 §B 의 `B.candidates_after` 다.
 *
 * **무엇을 잠그는가.** 출하 술어의 성질은 셋이다 — 상태 집합 · 마감 반개구간 · 유효 차수. 이
 * 클래스가 그 셋을 **각각** 잰다: 유효 차수와 마감은 표본이 가르고(최고 차수가 취소인 번호 · 최고
 * 차수가 열렸는데 마감이 지난 번호 · 마감이 지난 행), **상태 집합은 집합 등식 한 줄**이 가른다.
 * 그 등식이 없으면 도메인에 상태가 느는 날 포트만 움직이고 질의 리터럴은 남아도 수 등식이 초록이다.
 *
 * **근사로 남는 것은 시계 하나다** — 질의는 DB 의 `now()` 를, 포트는 주입 시계를 쓴다(아래). 그
 * 차이는 표본을 양쪽 지금에서 멀리 떨어뜨려 비켰고, 그래서 이 test 는 그 축을 **재지 않는다**.
 *
 * **질의 문자열을 이 test 가 다시 적지 않는다** — 커밋된 질의 파일에서 CTE 묶음과 그 한 줄을 뽑아
 * 그대로 돌린다. 뽑는 자리의 표지가 정확히 한 번 맞지 않으면 **던진다**: 조용히 빈 문자열을 돌리면
 * 등식이 0 == 0 으로 서고 아무것도 말하지 않는다.
 *
 * 파일 경로는 Gradle 이 **선언 입력과 함께** 넘긴다(`ReadonlyRoleTest` 의 선례). 선언 입력이 없으면
 * 질의만 고친 변경에서 이 task 가 UP-TO-DATE 로 건너뛰어 그 변경을 아무도 보지 못한다.
 *
 * **두 시계가 다르다.** 질의는 DB 의 `now()` 를 쓰고(읽기 통로가 인자를 받지 않는다 — 그 근사는 질의
 * 머리말이 적는다) 포트는 주입된 시계를 쓴다. 그래서 표본의 마감을 **양쪽 지금에서 넉넉히** 떨어뜨려
 * 그 차이가 결과를 가르지 않게 한다 — 살아 있는 건은 먼 미래, 지나간 건은 먼 과거다.
 */
class CandidateCensusParityTest : PersistenceTestSupport() {
    private val now = Instant.parse("2026-09-18T00:00:00Z")
    private val clock = Clock { now }

    /** 양쪽 지금(주입 시계 · DB `now()`)보다 한참 뒤 — 두 시계의 차이가 이 표본을 가르지 못한다. */
    private val farFuture = Instant.parse("2099-01-01T00:00:00Z")

    /** 양쪽 지금보다 한참 앞 — 같은 사유다. */
    private val farPast = Instant.parse("2000-01-01T00:00:00Z")

    /**
     * **상태 집합도 두 사본이다**(후속 묶음 S-9 · verifier F-1 · code-review M-1). 표본은 **오늘의
     * 값**을 가르고 이 등식은 **도메인에 상태가 느는 날**을 가른다 — 둘은 서로를 갈음하지 않는다.
     *
     * 질의는 상태 글자를 리터럴로 적고(읽기 통로가 인자를 받지 않는다) 포트는 도메인 술어에서 기계
     * 산출한다. 그래서 `NoticeStatus` 에 값이 늘어 입찰 가능 집합이 움직이는 날 **포트만 움직이고
     * 질의 리터럴은 남는다** — 위 등식 test 는 표본의 상태가 그 둘뿐이라 그때도 초록이다. 이 줄이
     * 그 자리를 닫는다.
     *
     * `biddableStatuses()` 는 같은 패키지의 `internal` 이라 **가시성을 넓히지 않고** 닿는다
     * (`CandidateStatusSetTest` 와 같은 자리 — 그 test 는 도메인과 포트만 보고 질의 파일은 보지 않는다).
     */
    @Test
    fun `조사 질의의 상태 집합이 출하의 입찰 가능 집합과 같다`() {
        val fromCensus = censusCandidateStatuses()

        fromCensus.shouldNotBeEmpty()
        fromCensus shouldBe biddableStatuses().map { it.name }.toSet()
    }

    @Test
    fun `조사 질의의 뒤 수와 출하 포트의 scanned 가 같다`() {
        seedEffectiveRoundSamples()

        val scanned =
            JdbcCandidateSource(dataSource(), clock, CAP, TEST_NOTICE_URL_HOSTS)
                .openCandidates(fullScanPrefilter())
                .scanned
        val censusAfter = runCensusCandidatesAfter()

        // 빈 표본의 등식은 아무것도 말하지 않는다 — 둘 다 0 이 아님을 먼저 세운다.
        scanned shouldBeGreaterThan 0
        censusAfter shouldBeGreaterThan 0
        censusAfter shouldBe scanned
    }

    /**
     * 표본이 가르는 것 셋 — 유효 차수가 **실제로 걸리는** 판이어야 등식이 뜻을 갖는다.
     *
     * ⓐ 차수가 둘인 번호(낮은 차수가 떨어진다) ⓑ 최고 차수가 **취소**인 번호(그 번호가 통째로
     * 떨어진다 — 낮은 차수가 되살아나지 않는다) ⓒ 마감이 지난 행(마감 축에서 떨어진다) ⓓ **재공고**
     * 행(상태 집합의 둘째 낱말) ⓔ 최고 차수가 **열렸는데 마감이 지난** 번호(ⓑ 와 같은 요점을 마감
     * 축으로 — 그 번호도 통째로 떨어진다). 그리고 아무 조건에도 걸리지 않는 **단일 차수 번호** 하나.
     *
     * 「전건이 빈다」가 초록이 되지 않는 몫은 그 마지막 행이 아니라 **두 수가 0 이 아님을 먼저 세는
     * 두 줄**이 진다(그 행이 없어도 ⓐ 의 최고 차수가 남아 두 수는 1 이다).
     */
    private fun seedEffectiveRoundSamples() {
        seedNotice("CENSUS-PARITY-MULTI", observedAt = now, round = "000", deadlineAt = farFuture)
        seedNotice("CENSUS-PARITY-MULTI", observedAt = now, round = "001", deadlineAt = farFuture)

        seedNotice("CENSUS-PARITY-CANCEL", observedAt = now, round = "001", deadlineAt = farFuture)
        val cancelledTop =
            seedNotice("CENSUS-PARITY-CANCEL", observedAt = now, round = "002", deadlineAt = farFuture)
        updateNoticeColumn(cancelledTop, "status", NoticeStatus.Cancelled.name, now.plusSeconds(1))

        seedNotice("CENSUS-PARITY-EXPIRED", observedAt = now, round = "000", deadlineAt = farPast)

        // 재공고도 **입찰 가능**이다 — 질의의 상태 집합에서 그 낱말을 빼는 변이가 이 행에서 갈린다.
        val renoticed = seedNotice("CENSUS-PARITY-RENOTICED", observedAt = now, round = "000", deadlineAt = farFuture)
        updateNoticeColumn(renoticed, "status", NoticeStatus.Renoticed.name, now.plusSeconds(1))

        // **최고 차수가 후보가 아니어도 앞 차수는 되살아나지 않는다** — 출하 술어의 요점이다. 여기서는
        // 최고 차수(001)가 열려 있는데 마감이 지났고 앞 차수(000)는 마감이 멀다. 둘 다 후보가 아니다.
        // 질의의 「수집된 최고 차수」에 마감 조건을 거는 변이는 001 을 보지 못해 000 을 최고로 삼고,
        // 그러면 이 번호가 한 행을 보태 두 수가 갈린다.
        seedNotice("CENSUS-PARITY-TOP-EXPIRED", observedAt = now, round = "000", deadlineAt = farFuture)
        seedNotice("CENSUS-PARITY-TOP-EXPIRED", observedAt = now, round = "001", deadlineAt = farPast)

        seedNotice("CENSUS-PARITY-PLAIN", observedAt = now, round = "000", deadlineAt = farFuture)
    }

    /** 질의 파일에서 뽑은 CTE 묶음 + 「뒤」를 세는 그 한 줄을 돌려 수를 읽는다. */
    private fun runCensusCandidatesAfter(): Int =
        dataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(censusCandidatesAfterQuery()).use { rows ->
                    check(rows.next()) { "조사 질의의 뒤 줄이 행을 내지 않았다" }
                    rows.getString(2).toInt()
                }
            }
        }

    private companion object {
        /** 출하 상한 — 이 test 의 표본은 그보다 한참 적다(절삭이 끼어들면 등식이 다른 것을 잰다). */
        private const val CAP = 100

        /** 후보 CTE 가 시작하는 자리의 표지 — 그 블록에서 상태 글자를 뽑는다. */
        private const val CANDIDATE_CTE_MARKER = "cand AS MATERIALIZED ("

        /** CTE 묶음이 끝나는 자리의 표지 — 질의 §A 의 머리 주석이다. */
        private const val MAIN_SELECT_MARKER = "-- ── A. 기준 시각과 모집단"

        /** 「뒤」를 세는 줄의 표지 — 그 라벨이 질의 안에서 유일하다. */
        private const val AFTER_LABEL = "'B.candidates_after'"

        private const val UNION_PREFIX = "UNION ALL "

        private const val STATUS_IN_MARKER = "status IN ("

        /** 후보 CTE 의 머리에서 이 줄 수 안에 상태 줄이 있다 — 그 블록은 네 줄짜리다. */
        private const val CANDIDATE_CTE_SCAN = 8

        private val QUOTED = Regex("'([^']*)'")

        private val censusSqlPath: Path =
            Path.of(
                requireNotNull(System.getProperty("bidvector.census.effectiveRoundSql")) {
                    "bidvector.census.effectiveRoundSql 이 없다 — adapters/build.gradle.kts 가 선언 입력으로 넘긴다"
                },
            )

        /**
         * 후보 CTE 의 상태 글자들 — 질의가 **그 집합을 어디에 적었는지** 한 자리에서 읽는다. 표지가
         * 정확히 한 번 맞지 않으면 던지고, 뽑은 것이 비면 그것도 던진다(빈 집합끼리의 등식은
         * 아무것도 말하지 않는다 — 비어 있지 않음은 부르는 쪽이 다시 단언한다).
         */
        private fun censusCandidateStatuses(): Set<String> {
            val text = censusSqlPath.readText()
            check(text.count { it == '\n' } > 0) { "질의 파일이 비었다: $censusSqlPath" }
            val lines = text.lines()
            val candAt = lines.indexOfFirst { it.startsWith(CANDIDATE_CTE_MARKER) }
            check(candAt >= 0) { "질의에서 후보 CTE 의 머리를 찾지 못했다: $CANDIDATE_CTE_MARKER" }
            check(lines.count { it.startsWith(CANDIDATE_CTE_MARKER) } == 1) { "그 표지가 둘 이상이다" }
            val statusLine =
                lines.drop(candAt).take(CANDIDATE_CTE_SCAN).singleOrNull { it.contains(STATUS_IN_MARKER) }
            check(statusLine != null) { "후보 CTE 에서 `$STATUS_IN_MARKER` 줄을 한 번 찾지 못했다" }
            val inside = statusLine.substringAfter(STATUS_IN_MARKER).substringBefore(')')
            val statuses = QUOTED.findAll(inside).map { it.groupValues[1] }.toSet()
            check(statuses.isNotEmpty()) { "그 줄에서 상태 글자를 뽑지 못했다: $statusLine" }
            return statuses
        }

        /**
         * 뽑기는 **표지가 정확히 한 번** 맞을 때만 선다. 질의가 그 표지를 잃거나 둘로 늘면 여기서
         * 던진다 — 조용히 빈 문자열을 돌려 등식을 공허하게 만들지 않는다.
         */
        private fun censusCandidatesAfterQuery(): String {
            val lines = censusSqlPath.readText().lines()

            val withAt = lines.indexOfFirst { it.trim() == "WITH" }
            check(withAt >= 0) { "질의에서 `WITH` 줄을 찾지 못했다: $censusSqlPath" }
            check(lines.count { it.trim() == "WITH" } == 1) { "`WITH` 줄이 둘 이상이다" }

            val mainAt = lines.indexOfFirst { it.startsWith(MAIN_SELECT_MARKER) }
            check(mainAt > withAt) { "질의에서 §A 의 머리 표지를 찾지 못했다: $MAIN_SELECT_MARKER" }
            check(lines.count { it.startsWith(MAIN_SELECT_MARKER) } == 1) { "§A 의 머리 표지가 둘 이상이다" }

            val labelAt = lines.indexOfFirst { it.contains(AFTER_LABEL) }
            check(labelAt > mainAt) { "질의에서 $AFTER_LABEL 줄을 찾지 못했다" }
            check(lines.count { it.contains(AFTER_LABEL) } == 1) { "$AFTER_LABEL 이 둘 이상이다" }

            val afterEnd =
                lines.drop(labelAt + 1).indexOfFirst {
                    it.startsWith(UNION_PREFIX) || it.startsWith("ORDER BY") || it.startsWith("--")
                }
            check(afterEnd >= 0) { "$AFTER_LABEL 줄의 끝을 찾지 못했다" }

            val ctes = lines.subList(withAt, mainAt).joinToString("\n")
            val afterSelect =
                lines
                    .subList(labelAt, labelAt + 1 + afterEnd)
                    .joinToString("\n")
                    .removePrefix(UNION_PREFIX)
            check(afterSelect.trimStart().startsWith("SELECT")) { "뽑은 줄이 SELECT 로 시작하지 않는다" }
            // 표지 사이에 열 0 의 주석이 끼면 `FROM` 이 잘려 **암묵 한 행**(`1`)이 돌아온다 — 지금
            // 표본에서는 수가 달라 붉지만 후보가 한 건인 판에서는 조용히 초록이다(NIT).
            check(afterSelect.contains("FROM")) { "뽑은 줄에 FROM 이 없다 — 표지 사이가 잘렸다" }

            return "$ctes\n$afterSelect"
        }
    }
}
