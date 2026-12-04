package bidvector.workflow.freshness

import bidvector.procurement.CollectionBranch
import bidvector.procurement.CollectionCoverage
import bidvector.procurement.CollectionCoveragePort
import bidvector.procurement.RequiredSlots
import bidvector.procurement.SourceEndpoint
import bidvector.sharedkernel.Resolution
import bidvector.workflow.evaluation.UnjudgedQualificationAxis
import bidvector.workflow.strategy.Clock
import bidvector.workflow.suggestion.SUGGESTION_UNJUDGED_AXES
import io.kotest.assertions.throwables.shouldThrow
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

private fun shippedPolicy(): CollectionFreshnessPolicyData =
    when (val resolved = COLLECTION_FRESHNESS_POLICY.resolve(TODAY_KST)) {
        is Resolution.Resolved -> resolved.value
        is Resolution.NotApplicable -> error("문턱 정책이 해소되지 않았다: ${resolved.reason}")
    }

/** 일일 갈래의 허용 지연만 옮긴 정책 — 개찰 갈래의 규칙은 출하 그대로다. */
private fun withDailyLag(maxLagDays: Int): CollectionFreshnessPolicyData =
    shippedPolicy().let { shipped ->
        shipped.copy(
            rules = shipped.rules + (CollectionBranch.NOTICE_LIST to BranchFreshnessRule.DailyLag(maxLagDays)),
        )
    }

private fun dailyRuleOf(policy: CollectionFreshnessPolicyData): BranchFreshnessRule.DailyLag =
    policy.ruleFor(CollectionBranch.NOTICE_LIST) as BranchFreshnessRule.DailyLag

private fun shippedScope(): SupportedScopePolicyData =
    when (val resolved = SUPPORTED_SCOPE_POLICY.resolve(TODAY_KST)) {
        is Resolution.Resolved -> resolved.value
        is Resolution.NotApplicable -> error("지원 범위 정책이 해소되지 않았다: ${resolved.reason}")
    }

/**
 * 갈래마다 다른 답을 주는 fake — mock framework 를 쓰지 않는다(domain test 규율).
 *
 * **요구 슬롯 수를 적어 둔다**: 그 값이 port 에 닿지 않으면 반쪽 수집을 덮임으로 세는 질의가
 * 돌아오고, 그것은 fake 로는 보이지 않는다(수정 r1 · kimi HIGH ⅰ).
 */
private class FakeCoverage(
    private val rows: Map<CollectionBranch, CollectionCoverage>,
) : CollectionCoveragePort {
    val asked = mutableListOf<Pair<CollectionBranch, RequiredSlots>>()

    override fun coverageOf(
        branch: CollectionBranch,
        required: RequiredSlots,
    ): CollectionCoverage? {
        asked += branch to required
        return rows[branch]
    }
}

private class FixedClock(
    private val at: Instant,
) : Clock {
    override fun now(): Instant = at
}

private fun useCaseOf(
    rows: Map<CollectionBranch, CollectionCoverage>,
    at: Instant = NOON_KST,
    policy: CollectionFreshnessPolicyData = shippedPolicy(),
    coverage: FakeCoverage = FakeCoverage(rows),
): Pair<ReadDataFreshnessUseCase, FakeCoverage> =
    ReadDataFreshnessUseCase(
        coverage = coverage,
        clock = FixedClock(at),
        freshnessPolicy = policy,
        supportedScope = shippedScope(),
    ) to coverage

/**
 * 신선도 커널과 읽기 use case(M17/17C D-2~D-5·D-7·D-8 · 수정 r1).
 *
 * **값 축 둘을 함께 잠근다**(팀장 지시): ⓐ 문턱 값이 응답에 닿는가 — 같은 덮임에서 문턱만 바꿔
 * 판정이 뒤집히는지 ⓑ 그 값이 만드는 거동 변화 — 출하 문턱(1 일)에서 어제까지 덮인 갈래가
 * `FRESH` 이고 그제까지만 덮인 갈래가 `STALE` 인지.
 *
 * **판정 축이 갈래마다 다르다**(수정 r1 · vr F1 · cr H-1): 성숙 지연 캠페인 갈래는 날짜 지연으로
 * 재지 않는다 — 운영에서 도달 가능한 꼴(오늘-28 이하)에서 그 갈래가 「지연」이라고 말하지 않는지를
 * 여기서 잠근다.
 */
class CollectionFreshnessTest {
    @Test
    fun `성공 행이 없으면 낡음이 아니라 미수집이다`() {
        collectionFreshnessOf(null, TODAY_KST, BranchFreshnessRule.DailyLag(1)) shouldBe
            CollectionFreshnessVerdict.NEVER_COLLECTED
    }

    @Test
    fun `문턱 값이 판정을 뒤집는다 — 같은 덮임에서 문턱만 바꾼다`() {
        val coveredThrough = TODAY_KST.minusDays(2)

        collectionFreshnessOf(coveredThrough, TODAY_KST, BranchFreshnessRule.DailyLag(1)) shouldBe
            CollectionFreshnessVerdict.STALE
        collectionFreshnessOf(coveredThrough, TODAY_KST, BranchFreshnessRule.DailyLag(2)) shouldBe
            CollectionFreshnessVerdict.FRESH
    }

    @Test
    fun `출하 문턱은 어제까지 덮인 갈래를 신선으로 그제까지를 낡음으로 낸다`() {
        val rule = dailyRuleOf(shippedPolicy())

        rule.maxLagDays shouldBe 1
        collectionFreshnessOf(TODAY_KST, TODAY_KST, rule) shouldBe CollectionFreshnessVerdict.FRESH
        collectionFreshnessOf(TODAY_KST.minusDays(1), TODAY_KST, rule) shouldBe CollectionFreshnessVerdict.FRESH
        collectionFreshnessOf(TODAY_KST.minusDays(2), TODAY_KST, rule) shouldBe CollectionFreshnessVerdict.STALE
    }

    /**
     * **미래 조회일은 신선이다** — 지연이 음수다(cr L-9: KDoc 의 주장을 값으로 받는다). 수집 경로는
     * 미래 창을 기동에서 거부하므로 그 행은 수집으로 서지 않고, 손으로 심은 행을 이 커널이 거부하는
     * 것은 이 커널의 일이 아니다. 그 성질을 문서가 아니라 test 가 든다.
     */
    @Test
    fun `미래 조회일은 지연이 음수라 신선이다`() {
        collectionFreshnessOf(TODAY_KST.plusDays(3), TODAY_KST, BranchFreshnessRule.DailyLag(1)) shouldBe
            CollectionFreshnessVerdict.FRESH
    }

    /**
     * **성숙 지연 캠페인 갈래는 날짜로 재지 않는다**(수정 r1 · vr F1 · cr H-1). 운영에서 그 갈래의
     * 덮인 조회일은 `--maturity-lag 28` 때문에 **늘 오늘-28 이하**다 — 일일 문턱으로 재면 건강한
     * 캠페인이 영구히 「지연」이 된다. 판정도 사유도 덮인 날짜와 **무관**하다.
     */
    @Test
    fun `성숙 지연 캠페인 갈래는 얼마나 과거든 판정하지 않는다`() {
        val rule = shippedPolicy().ruleFor(CollectionBranch.OPENING_RESULT_LIST)

        rule shouldBe BranchFreshnessRule.NotJudged(FreshnessJudgementAbsence.MATURITY_CAMPAIGN)
        listOf(TODAY_KST, TODAY_KST.minusDays(28), TODAY_KST.minusDays(56), null).forEach { day ->
            collectionFreshnessOf(day, TODAY_KST, rule) shouldBe CollectionFreshnessVerdict.NOT_JUDGED
        }
    }

    /** 판정하지 않는 갈래만 사유를 든다 — 짝이 어긋난 줄은 **값으로 서지 못한다**. */
    @Test
    fun `판정하지 않음과 사유는 함께 선다`() {
        val (useCase, _) =
            useCaseOf(
                mapOf(
                    CollectionBranch.NOTICE_LIST to
                        CollectionCoverage(coveredThrough = TODAY_KST, lastRunAt = NOON_KST),
                    CollectionBranch.OPENING_RESULT_LIST to
                        CollectionCoverage(coveredThrough = TODAY_KST.minusDays(56), lastRunAt = NOON_KST),
                ),
            )

        val branches = useCase.read().branches.associateBy { it.branch }

        branches.getValue(CollectionBranch.NOTICE_LIST).verdict shouldBe CollectionFreshnessVerdict.FRESH
        branches.getValue(CollectionBranch.NOTICE_LIST).notJudgedReason shouldBe null
        branches.getValue(CollectionBranch.OPENING_RESULT_LIST).verdict shouldBe
            CollectionFreshnessVerdict.NOT_JUDGED
        branches.getValue(CollectionBranch.OPENING_RESULT_LIST).notJudgedReason shouldBe
            FreshnessJudgementAbsence.MATURITY_CAMPAIGN
        shouldThrow<IllegalArgumentException> {
            BranchFreshness(
                branch = CollectionBranch.NOTICE_LIST,
                coveredThrough = TODAY_KST,
                lastRunAt = NOON_KST,
                verdict = CollectionFreshnessVerdict.NOT_JUDGED,
                notJudgedReason = null,
            )
        }
    }

    /** 규칙 표는 갈래 **전수**를 요구한다 — 새 갈래가 일일 문턱을 조용히 물려받는 자리가 없다. */
    @Test
    fun `규칙이 갈래 전수를 덮지 않으면 정책이 서지 못한다`() {
        shouldThrow<IllegalArgumentException> {
            shippedPolicy().copy(
                rules = mapOf(CollectionBranch.NOTICE_LIST to BranchFreshnessRule.DailyLag(1)),
            )
        }
        shouldThrow<IllegalArgumentException> { withDailyLag(maxLagDays = -1) }
    }

    /**
     * **마지막으로 돈 시각이 판정에 닿지 않는다**(D-2). 개찰 캠페인의 선행 목록 run 이 **오늘**
     * 끝났어도 그 run 의 조회일은 과거다 — 그 상태에서 `FRESH` 가 나오면 화면이 「방금 수집」이라고
     * 거짓을 말한다.
     */
    @Test
    fun `오늘 끝난 run 이 과거 조회일만 덮었으면 낡음이다`() {
        val (useCase, _) =
            useCaseOf(
                mapOf(
                    CollectionBranch.NOTICE_LIST to
                        CollectionCoverage(coveredThrough = TODAY_KST.minusDays(40), lastRunAt = NOON_KST),
                ),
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

        val (useCase, _) =
            useCaseOf(
                CollectionBranch.entries.associateWith {
                    CollectionCoverage(coveredThrough = TODAY_KST.minusDays(2), lastRunAt = EARLY_KST)
                },
                at = EARLY_KST,
            )

        // 날짜로 재는 갈래만 낡음이다 — 판정하지 않는 갈래는 구역을 바꿔도 그대로다.
        val notices = useCase.read().branches.first { it.branch == CollectionBranch.NOTICE_LIST }

        notices.verdict shouldBe CollectionFreshnessVerdict.STALE
    }

    @Test
    fun `갈래 전수를 선언 순서대로 내고 성공 행이 없는 일일 갈래는 미수집이다`() {
        val (useCase, fake) =
            useCaseOf(
                mapOf(
                    CollectionBranch.OPENING_RESULT_LIST to
                        CollectionCoverage(coveredThrough = TODAY_KST.minusDays(28), lastRunAt = NOON_KST),
                ),
            )

        val branches = useCase.read().branches

        branches.map { it.branch } shouldBe CollectionBranch.entries
        branches.first().verdict shouldBe CollectionFreshnessVerdict.NEVER_COLLECTED
        branches.first().coveredThrough shouldBe null
        branches.first().lastRunAt shouldBe null
        // **요구 슬롯 수가 port 에 닿는다**: 지원 업종 수(둘)를 갈래마다 묻는다.
        fake.asked shouldBe
            CollectionBranch.entries.map { it to RequiredSlots(shippedScope().businessDivisions.size) }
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
        val view = useCaseOf(emptyMap()).first.read()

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
        useCaseOf(emptyMap()).first.read().notificationEvaluationAbsence shouldBe
            NotificationEvaluationAbsence.RUN_LEDGER_ABSENT
    }

    /** 지원 범위는 운영 수집 unit 의 `--categories` 와 같은 집합이다(처방 test 가 그 등식을 잰다). */
    @Test
    fun `지원 업종은 용역과 공사 둘이고 낙찰 방식은 술어로 선다`() {
        val scope = shippedScope()

        scope.businessDivisions.map { it.label } shouldBe listOf("용역", "공사")
        scope.awardMethodScope shouldBe AwardMethodScope.PUBLISHED_FLOOR_REQUIRED
    }
}
