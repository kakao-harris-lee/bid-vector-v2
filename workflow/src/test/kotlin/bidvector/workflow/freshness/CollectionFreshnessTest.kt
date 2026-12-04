package bidvector.workflow.freshness

import bidvector.procurement.CollectionBranch
import bidvector.procurement.CollectionCoverage
import bidvector.procurement.CollectionCoveragePort
import bidvector.procurement.SourceEndpoint
import bidvector.sharedkernel.Resolution
import bidvector.workflow.evaluation.UnjudgedQualificationAxis
import bidvector.workflow.strategy.Clock
import bidvector.workflow.suggestion.SUGGESTION_UNJUDGED_AXES
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** KST 2026-12-04 09:30 — UTC 로 세면 **12-04 00:30** 이라 날짜가 같은, 함정이 안 보이는 시각이다. */
private val NOON_KST = Instant.parse("2026-12-04T00:30:00Z")

/** KST 2026-12-04 00:30 — UTC 로 세면 **12-03** 이다(구역을 틀리면 어제를 오늘로 읽는다). */
private val EARLY_KST = Instant.parse("2026-12-03T15:30:00Z")

private val TODAY_KST = LocalDate.of(2026, 12, 4)

private fun policyOf(maxLagDays: Int): CollectionFreshnessPolicyData =
    when (val resolved = COLLECTION_FRESHNESS_POLICY.resolve(TODAY_KST)) {
        is Resolution.Resolved -> resolved.value.copy(maxLagDays = maxLagDays)
        is Resolution.NotApplicable -> error("문턱 정책이 해소되지 않았다: ${resolved.reason}")
    }

private fun shippedPolicy(): CollectionFreshnessPolicyData =
    when (val resolved = COLLECTION_FRESHNESS_POLICY.resolve(TODAY_KST)) {
        is Resolution.Resolved -> resolved.value
        is Resolution.NotApplicable -> error("문턱 정책이 해소되지 않았다: ${resolved.reason}")
    }

private fun shippedScope(): SupportedScopePolicyData =
    when (val resolved = SUPPORTED_SCOPE_POLICY.resolve(TODAY_KST)) {
        is Resolution.Resolved -> resolved.value
        is Resolution.NotApplicable -> error("지원 범위 정책이 해소되지 않았다: ${resolved.reason}")
    }

/** 갈래마다 다른 답을 주는 fake — mock framework 를 쓰지 않는다(domain test 규율). */
private class FakeCoverage(
    private val rows: Map<CollectionBranch, CollectionCoverage>,
) : CollectionCoveragePort {
    override fun coverageOf(branch: CollectionBranch): CollectionCoverage? = rows[branch]
}

private class FixedClock(
    private val at: Instant,
) : Clock {
    override fun now(): Instant = at
}

/**
 * 신선도 커널과 읽기 use case(M17/17C D-2~D-5·D-7·D-8).
 *
 * **값 축 둘을 함께 잠근다**(팀장 지시): ⓐ 문턱 값이 응답에 닿는가 — 같은 덮임에서 문턱만 바꿔
 * 판정이 뒤집히는지 ⓑ 그 값이 만드는 거동 변화 — 출하 문턱(1 일)에서 어제까지 덮인 갈래가
 * `FRESH` 이고 그제까지만 덮인 갈래가 `STALE` 인지.
 */
class CollectionFreshnessTest {
    @Test
    fun `성공 행이 없으면 낡음이 아니라 미수집이다`() {
        collectionFreshnessOf(null, TODAY_KST, policyOf(maxLagDays = 1)) shouldBe
            CollectionFreshnessVerdict.NEVER_COLLECTED
    }

    @Test
    fun `문턱 값이 판정을 뒤집는다 — 같은 덮임에서 문턱만 바꾼다`() {
        val coveredThrough = TODAY_KST.minusDays(2)

        collectionFreshnessOf(coveredThrough, TODAY_KST, policyOf(maxLagDays = 1)) shouldBe
            CollectionFreshnessVerdict.STALE
        collectionFreshnessOf(coveredThrough, TODAY_KST, policyOf(maxLagDays = 2)) shouldBe
            CollectionFreshnessVerdict.FRESH
    }

    @Test
    fun `출하 문턱은 어제까지 덮인 갈래를 신선으로 그제까지를 낡음으로 낸다`() {
        val policy = shippedPolicy()

        policy.maxLagDays shouldBe 1
        collectionFreshnessOf(TODAY_KST, TODAY_KST, policy) shouldBe CollectionFreshnessVerdict.FRESH
        collectionFreshnessOf(TODAY_KST.minusDays(1), TODAY_KST, policy) shouldBe CollectionFreshnessVerdict.FRESH
        collectionFreshnessOf(TODAY_KST.minusDays(2), TODAY_KST, policy) shouldBe CollectionFreshnessVerdict.STALE
    }

    /**
     * **마지막으로 돈 시각이 판정에 닿지 않는다**(D-2). 개찰 캠페인의 선행 목록 run 이 **오늘**
     * 끝났어도 그 run 의 조회일은 과거다 — 그 상태에서 `FRESH` 가 나오면 화면이 「방금 수집」이라고
     * 거짓을 말한다.
     */
    @Test
    fun `오늘 끝난 run 이 과거 조회일만 덮었으면 낡음이다`() {
        val useCase =
            ReadDataFreshnessUseCase(
                coverage =
                    FakeCoverage(
                        mapOf(
                            CollectionBranch.NOTICE_LIST to
                                CollectionCoverage(
                                    coveredThrough = TODAY_KST.minusDays(40),
                                    lastRunAt = NOON_KST,
                                ),
                        ),
                    ),
                clock = FixedClock(NOON_KST),
                freshnessPolicy = shippedPolicy(),
                supportedScope = shippedScope(),
            )

        val notices = useCase.read().branches.single { it.branch == CollectionBranch.NOTICE_LIST }

        notices.verdict shouldBe CollectionFreshnessVerdict.STALE
        notices.lastRunAt shouldBe NOON_KST
        notices.coveredThrough shouldBe TODAY_KST.minusDays(40)
    }

    /** 오늘은 **KST 달력일**이다 — UTC 로 세면 KST 00~09 시에 어제를 오늘로 읽어 낡음이 하루 늦게 뜬다. */
    @Test
    fun `오늘의 경계는 KST 달력일이다`() {
        LocalDate.ofInstant(EARLY_KST, COLLECTION_FRESHNESS_ZONE) shouldBe TODAY_KST
        LocalDate.ofInstant(EARLY_KST, ZoneOffset.UTC) shouldBe TODAY_KST.minusDays(1)

        val useCase =
            ReadDataFreshnessUseCase(
                coverage =
                    FakeCoverage(
                        CollectionBranch.entries.associateWith {
                            CollectionCoverage(coveredThrough = TODAY_KST.minusDays(2), lastRunAt = EARLY_KST)
                        },
                    ),
                clock = FixedClock(EARLY_KST),
                freshnessPolicy = shippedPolicy(),
                supportedScope = shippedScope(),
            )

        useCase.read().branches.map { it.verdict } shouldBe
            CollectionBranch.entries.map { CollectionFreshnessVerdict.STALE }
    }

    @Test
    fun `갈래 전수를 선언 순서대로 내고 성공 행이 없는 갈래는 미수집이다`() {
        val useCase =
            ReadDataFreshnessUseCase(
                coverage =
                    FakeCoverage(
                        mapOf(
                            CollectionBranch.NOTICE_LIST to
                                CollectionCoverage(coveredThrough = TODAY_KST, lastRunAt = NOON_KST),
                        ),
                    ),
                clock = FixedClock(NOON_KST),
                freshnessPolicy = shippedPolicy(),
                supportedScope = shippedScope(),
            )

        val branches = useCase.read().branches

        branches.map { it.branch } shouldBe CollectionBranch.entries
        branches.map { it.verdict } shouldBe
            listOf(CollectionFreshnessVerdict.FRESH, CollectionFreshnessVerdict.NEVER_COLLECTED)
        branches.last().coveredThrough shouldBe null
        branches.last().lastRunAt shouldBe null
    }

    /** 갈래는 엔드포인트 열거의 **부분집합**이다 — 화면이 보지 않는 갈래가 늘어 서지 않게. */
    @Test
    fun `갈래는 수집 엔드포인트 둘을 가리킨다`() {
        CollectionBranch.entries.map { it.endpoint } shouldBe
            listOf(SourceEndpoint.NOTICE_LIST, SourceEndpoint.OPENING_RESULT_LIST)
    }

    /**
     * 미판정 축은 제안 목록이 싣는 그 집합과 **같은 원천**에서 온다(D-8 「사본 금지」) — 한쪽만
     * 늘어나면 화면이 하지 않은 판정을 했다고 말한다.
     */
    @Test
    fun `미판정 축은 제안 목록과 같은 집합이고 판정 축과 겹치지 않는다`() {
        val view =
            ReadDataFreshnessUseCase(
                coverage = FakeCoverage(emptyMap()),
                clock = FixedClock(NOON_KST),
                freshnessPolicy = shippedPolicy(),
                supportedScope = shippedScope(),
            ).read()

        view.unjudgedQualificationAxes shouldBe SUGGESTION_UNJUDGED_AXES
        view.unjudgedQualificationAxes shouldBe UnjudgedQualificationAxis.entries
        view.judgedQualificationAxes shouldBe JudgedQualificationAxis.entries
        val judged = view.judgedQualificationAxes.map { it.capability }
        val unjudged = view.unjudgedQualificationAxes.map { it.capability }.toSet()

        judged.intersect(unjudged) shouldBe emptySet()
    }

    /** 알림 평가 run 의 시각은 **지어내지 않는다** — 원천 부재가 답이다(D-7). */
    @Test
    fun `알림 평가 축은 원천 부재 사유를 낸다`() {
        ReadDataFreshnessUseCase(
            coverage = FakeCoverage(emptyMap()),
            clock = FixedClock(NOON_KST),
            freshnessPolicy = shippedPolicy(),
            supportedScope = shippedScope(),
        ).read().notificationEvaluationAbsence shouldBe NotificationEvaluationAbsence.RUN_LEDGER_ABSENT
    }

    /** 지원 범위는 운영 수집 unit 의 `--categories` 와 같은 집합이다(가드가 그 등식을 잰다). */
    @Test
    fun `지원 업종은 용역과 공사 둘이고 낙찰 방식은 술어로 선다`() {
        val scope = shippedScope()

        scope.businessDivisions.map { it.label } shouldBe listOf("용역", "공사")
        scope.awardMethodScope shouldBe AwardMethodScope.PUBLISHED_FLOOR_REQUIRED
    }
}
