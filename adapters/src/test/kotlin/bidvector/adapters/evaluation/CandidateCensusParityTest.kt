package bidvector.adapters.evaluation

import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.adapters.persistence.TEST_NOTICE_URL_HOSTS
import bidvector.procurement.NoticeStatus
import bidvector.workflow.strategy.Clock
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.nio.file.Path
import java.time.Instant
import kotlin.io.path.readText

/**
 * **조사 질의와 출하 술어가 같은 수를 낸다**(M18 후속 묶음 S-1′) — 종결 대조의 완료 조건 4 는 「뒤」의
 * 수를 평가 run 마침 줄의 `scanned=` 로 정했고, 같은 시점의 조사 질의와 **등식으로** 맞댈 상대는 그
 * 질의 §B 의 `B.candidates_after` 다. 두 사본이 조용히 갈리지 않게 여기서 잠근다.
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
     * ⓐ 차수가 둘인 번호(낮은 차수가 떨어진다) ⓑ 최고 차수가 취소인 번호(그 번호가 **통째로**
     * 떨어진다 — 낮은 차수가 되살아나지 않는다) ⓒ 마감이 지난 행(상태·마감 축에서 떨어진다).
     * 그리고 아무 조건에도 걸리지 않는 통제군 하나 — 그것이 없으면 「전건이 빈다」가 초록이 된다.
     */
    private fun seedEffectiveRoundSamples() {
        seedNotice("CENSUS-PARITY-MULTI", observedAt = now, round = "000", deadlineAt = farFuture)
        seedNotice("CENSUS-PARITY-MULTI", observedAt = now, round = "001", deadlineAt = farFuture)

        seedNotice("CENSUS-PARITY-CANCEL", observedAt = now, round = "001", deadlineAt = farFuture)
        val cancelledTop =
            seedNotice("CENSUS-PARITY-CANCEL", observedAt = now, round = "002", deadlineAt = farFuture)
        updateNoticeColumn(cancelledTop, "status", NoticeStatus.Cancelled.name, now.plusSeconds(1))

        seedNotice("CENSUS-PARITY-EXPIRED", observedAt = now, round = "000", deadlineAt = farPast)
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

        /** CTE 묶음이 끝나는 자리의 표지 — 질의 §A 의 머리 주석이다. */
        private const val MAIN_SELECT_MARKER = "-- ── A. 기준 시각과 모집단"

        /** 「뒤」를 세는 줄의 표지 — 그 라벨이 질의 안에서 유일하다. */
        private const val AFTER_LABEL = "'B.candidates_after'"

        private const val UNION_PREFIX = "UNION ALL "

        private val censusSqlPath: Path =
            Path.of(
                requireNotNull(System.getProperty("bidvector.census.effectiveRoundSql")) {
                    "bidvector.census.effectiveRoundSql 이 없다 — adapters/build.gradle.kts 가 선언 입력으로 넘긴다"
                },
            )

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

            return "$ctes\n$afterSelect"
        }
    }
}
