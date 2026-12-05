package bidvector.app.collection

import bidvector.app.http.MovableCollectionCoverage
import bidvector.procurement.CollectionBranch
import bidvector.procurement.CollectionCoverage
import bidvector.procurement.CollectionCoveragePort
import bidvector.procurement.RequiredSlots
import bidvector.sharedkernel.EffectiveDatedPolicy
import bidvector.sharedkernel.Resolution
import bidvector.workflow.freshness.COLLECTION_FRESHNESS_POLICY
import bidvector.workflow.freshness.ReadDataFreshnessUseCase
import bidvector.workflow.freshness.SUPPORTED_SCOPE_POLICY
import bidvector.workflow.strategy.Clock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.boot.DefaultApplicationArguments
import java.sql.SQLException
import java.time.Instant
import java.time.LocalDate

/** KST 2026-12-05 09:00 — 판정 구역이 KST 라 날짜 경계가 운영자의 하루와 같다. */
private val NOW: Instant = Instant.parse("2026-12-05T00:00:00Z")
private val TODAY_KST: LocalDate = LocalDate.of(2026, 12, 5)

/**
 * M17/17K 자료 축 러너 — **17C 의 use case 가 낸 값을 줄로 옮기기만 한다.**
 *
 * 이 test 가 잠그는 것은 셸 감시(`tools/prod-run-watch.sh`)와의 **계약된 꼴**이다. 줄 문법이 바뀌면
 * 감시가 자료 축을 읽지 못해 조용히 `UNKNOWN` 이 되므로(경보가 아니라 **침묵**이 결과다) 문법을
 * 값으로 고정한다. mock framework 0 — fake port 와 값만 쓴다.
 */
class FreshnessReportRunnerTest {
    private val lines = mutableListOf<String>()
    private val exitCodes = mutableListOf<Int>()
    private val coverage = MovableCollectionCoverage()

    @Test
    fun `갈래마다 한 줄과 완결 표식을 찍고 0 으로 끝난다`() {
        coverage.put(
            CollectionBranch.NOTICE_LIST,
            CollectionCoverage(coveredThrough = TODAY_KST, lastRunAt = NOW),
        )
        coverage.put(
            CollectionBranch.OPENING_RESULT_LIST,
            CollectionCoverage(coveredThrough = LocalDate.of(2026, 11, 20), lastRunAt = NOW),
        )

        runner(coverage).run(DefaultApplicationArguments())

        lines shouldBe
            listOf(
                "freshness-report NOTICE_LIST coveredThrough=2026-12-05 verdict=FRESH notJudged=none",
                "freshness-report OPENING_RESULT_LIST coveredThrough=2026-11-20 verdict=NOT_JUDGED " +
                    "notJudged=MATURITY_CAMPAIGN",
                "freshness-report-complete branches=2",
            )
        exitCodes shouldBe listOf(0)
    }

    /**
     * 줄 수가 **갈래 열거에서 파생**한다 — 갈래가 늘면 이 단언이 먼저 붉어진다(수를 손으로 적으면
     * 새 갈래가 보고에서 조용히 빠지고 감시는 그 갈래를 영영 `UNKNOWN` 으로 본다).
     */
    @Test
    fun `보고 줄 수가 갈래 전수와 같다`() {
        runner(coverage).run(DefaultApplicationArguments())

        lines.count { it.startsWith("freshness-report ") } shouldBe CollectionBranch.entries.size
        lines.last() shouldBe "freshness-report-complete branches=${CollectionBranch.entries.size}"
    }

    /**
     * **마지막으로 돈 시각을 찍지 않는다**(팀장 전달 · 17C `CollectionCoverage` KDoc). 그 값은
     * 「덮인 날들 가운데 마지막 마침 시각」이라 바를 못 넘기는 수집이 돌아도 움직이지 않는다 —
     * 「돌았는가」로 읽히면 감시가 **돌지 않는 갈래를 살아 있다고** 말한다. 찍지 않는 것이 그 오독을
     * 구조로 막는 자리다(없는 칸은 읽을 수 없다).
     */
    @Test
    fun `마지막으로 돈 시각은 어느 줄에도 없다`() {
        coverage.put(
            CollectionBranch.NOTICE_LIST,
            CollectionCoverage(coveredThrough = TODAY_KST, lastRunAt = NOW),
        )

        runner(coverage).run(DefaultApplicationArguments())

        lines.filter { "lastRunAt" in it || NOW.toString() in it } shouldBe emptyList()
    }

    /** 성공 수집이 없으면 날짜 칸이 `none` 이고 판정이 `NEVER_COLLECTED` 다 — 둘을 접지 않는다. */
    @Test
    fun `성공 수집이 없는 갈래는 none 과 NEVER_COLLECTED 로 선다`() {
        runner(coverage).run(DefaultApplicationArguments())

        lines.first() shouldBe
            "freshness-report NOTICE_LIST coveredThrough=none verdict=NEVER_COLLECTED notJudged=none"
    }

    /** 문턱을 넘긴 조회일은 `STALE` 이고, 그 수를 세는 자리는 **셸이 아니라 17C 커널**이다. */
    @Test
    fun `덮인 조회일이 문턱을 넘기면 STALE 이다`() {
        coverage.put(
            CollectionBranch.NOTICE_LIST,
            CollectionCoverage(coveredThrough = TODAY_KST.minusDays(2), lastRunAt = NOW),
        )

        runner(coverage).run(DefaultApplicationArguments())

        lines.first() shouldBe
            "freshness-report NOTICE_LIST coveredThrough=2026-12-03 verdict=STALE notJudged=none"
    }

    /**
     * 읽다가 깨지면 **보고 줄이 하나도 없고** 사유 토큰과 `1` 로 끝난다(형제 러너와 같은 꼴 ·
     * D-6F8-4 — 원 예외를 잇지 않는다: 저장소 예외 메시지에 행 값이 실릴 수 있다). 감시는 비-0 을
     * 「자료 축만 UNKNOWN」으로 읽으므로 **반쪽 보고를 초록으로 읽는 길이 없다.**
     */
    @Test
    fun `읽기가 깨지면 반쪽 보고 없이 사유 토큰과 1 로 끝난다`() {
        val broken =
            object : CollectionCoveragePort {
                override fun coverageOf(
                    branch: CollectionBranch,
                    required: RequiredSlots,
                ): CollectionCoverage = throw SQLException("행 값이 실릴 수 있는 메시지", "08006")
            }

        runner(broken).run(DefaultApplicationArguments())

        lines shouldBe listOf("freshness-report-failed cause=java.sql.SQLException:sqlState=08006")
        exitCodes shouldBe listOf(1)
    }

    private fun runner(port: CollectionCoveragePort): FreshnessReportRunner =
        FreshnessReportRunner(
            useCase =
                ReadDataFreshnessUseCase(
                    coverage = port,
                    clock = Clock { NOW },
                    freshnessPolicy = resolved(COLLECTION_FRESHNESS_POLICY),
                    supportedScope = resolved(SUPPORTED_SCOPE_POLICY),
                ),
            log = CollectionLog { lines += it },
            termination = CollectionTermination { exitCodes += it },
        )

    private fun <T> resolved(policy: EffectiveDatedPolicy<T>): T =
        when (val resolution = policy.resolve(TODAY_KST)) {
            is Resolution.Resolved -> resolution.value
            is Resolution.NotApplicable -> error("정책이 해소되지 않았다: ${resolution.reason}")
        }
}
