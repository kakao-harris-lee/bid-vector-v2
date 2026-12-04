package bidvector.app.policy

import bidvector.procurement.CollectionBranch
import bidvector.workflow.freshness.BranchFreshnessRule
import bidvector.workflow.freshness.COLLECTION_FRESHNESS_POLICY
import bidvector.workflow.freshness.FreshnessJudgementAbsence
import bidvector.workflow.freshness.SUPPORTED_SCOPE_POLICY
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotBeBlank
import org.junit.jupiter.api.Test
import java.io.File

private val RUNBOOK: String by lazy {
    val path =
        requireNotNull(System.getProperty("bidvector.runbook.production")) {
            "bidvector.runbook.production system property 가 없다 — app/build.gradle.kts 의 주입을 보라"
        }
    File(path).readText()
}

/**
 * 갈래 하나의 **운영 처방 자리** — 래퍼와 timer 이름이다. 아래 test 가 이 표와
 * `CollectionBranch` 의 등식을 요구하므로, 갈래가 늘면 처방 자리를 적지 않고는 통과하지 못한다.
 */
private enum class BranchUnit(
    val branch: CollectionBranch,
    val wrapper: String,
    val timer: String,
) {
    NOTICES(CollectionBranch.NOTICE_LIST, "prod-collection.sh", "bidvector-collection.timer"),
    OPENINGS(CollectionBranch.OPENING_RESULT_LIST, "prod-opening-collection.sh", "bidvector-opening-collection.timer"),
}

private fun execStartLinesOf(wrapper: String): List<String> =
    RUNBOOK
        .lines()
        .filter { it.startsWith("ExecStart=") && it.contains("/$wrapper ") }
        .also { require(it.isNotEmpty()) { "$wrapper 의 ExecStart 처방이 runbook 에 없다" } }

private fun timerBlockOf(timer: String): String {
    val marker = "# /etc/systemd/system/$timer"
    val found = RUNBOOK.split(marker)
    require(found.size == 2) { "$timer 의 처방 토막이 하나가 아니다(${found.size - 1} 개)" }
    return found[1].substringBefore("```")
}

/**
 * 처방 주기를 **일수**로 — `OnCalendar` 의 날짜 자리가 `*-*-*` 면 매 달력일이라 1 이다.
 *
 * 다른 꼴(요일·격일)이 오면 유도가 성립하지 않으므로 수를 지어내지 않고 멈춘다.
 */
private fun cadenceDaysOf(timer: String): Int {
    val days =
        timerBlockOf(timer)
            .lines()
            .filter { it.startsWith("OnCalendar=") }
            .map { it.removePrefix("OnCalendar=").trim().substringBefore(' ') }
            .distinct()
    require(days.isNotEmpty()) { "$timer 에 OnCalendar 처방이 없다" }
    require(days == listOf("*-*-*")) { "$timer 의 주기가 매 달력일이 아니다: $days — 문턱 유도를 다시 적어야 한다" }
    return 1
}

private fun maturityLagOf(wrapper: String): Int? {
    val lags =
        execStartLinesOf(wrapper)
            .flatMap { Regex("--maturity-lag (\\d+)").findAll(it).map { hit -> hit.groupValues[1].toInt() } }
            .distinct()
    require(lags.size <= 1) { "$wrapper 의 성숙 지연 처방이 하나가 아니다: $lags" }
    return lags.singleOrNull()
}

private fun categoriesOf(wrapper: String): Set<String> {
    val sets =
        execStartLinesOf(wrapper)
            .flatMap { Regex("--categories ([a-z,]+)").findAll(it).map { hit -> hit.groupValues[1] } }
            .map { it.split(",").toSet() }
            .distinct()
    require(sets.size == 1) { "$wrapper 의 --categories 처방이 하나가 아니다: $sets" }
    return sets.single()
}

/**
 * **일일 축의 주기** — 성숙 지연 처방이 없는 갈래들의 timer 주기다(여럿이면 같아야 한다).
 *
 * 성숙 지연이 「주기 밖인가」를 재는 자리가 이 값이다. 판정하지 않는 갈래의 **자기** timer 로
 * 재면 안 된다(수정 r2 · cr N-4) — 그 갈래의 주기를 주 단위로 바꾸는 것은 캠페인에 자연스러운
 * 변경이고 규칙(`NotJudged`)을 바꾸지 않는데, 자기 timer 로 재면 그 변경이 「문턱 유도를 다시
 * 적어야 한다」로 붉었다. 문턱을 받는 쪽은 **일일 갈래**이므로 비교의 기준도 그쪽이다.
 */
private fun dailyAxisCadenceDays(): Int {
    val cadences =
        BranchUnit.entries
            .filter { maturityLagOf(it.wrapper) == null }
            .map { cadenceDaysOf(it.timer) }
            .distinct()
    require(cadences.size == 1) { "일일 축 갈래의 주기가 하나가 아니다: $cadences" }
    return cadences.single()
}

/**
 * 갈래의 판정 규칙을 **처방에서 유도한다**.
 *
 * 성숙 지연(`--maturity-lag`)을 받는 갈래는 걷는 조회일이 **구조적으로** 그만큼 과거다 — 일일
 * 지연 축으로 재면 건강한 run 이 영구히 낡음이 된다. 그 갈래는 판정하지 않는다. 그 밖의 갈래는
 * timer 주기에서 허용 지연을 받는다(매 달력일이면 1 일). **사유는 「한 주기를 놓쳤다」가 아니라
 * 판정 축이다**(수정 r5 · cr R3-6) — 처방은 하루 **두 번** 도므로 하루 지연은 두 주기 누락이지만,
 * 덮임의 축이 `DATE` 라 **달력일이 잴 수 있는 최소 단위**이고 그래서 1 일이 문턱의 하한이다.
 *
 * 지연을 **먼저** 읽는다 — 판정하지 않는 갈래의 주기 꼴은 이 유도에 들어오지 않는다.
 */
private fun prescribedRuleOf(unit: BranchUnit): BranchFreshnessRule {
    val lag = maturityLagOf(unit.wrapper) ?: return BranchFreshnessRule.DailyLag(cadenceDaysOf(unit.timer))
    val dailyCadence = dailyAxisCadenceDays()
    require(lag > dailyCadence) { "${unit.wrapper} 의 성숙 지연($lag)이 일일 축 주기($dailyCadence) 안이다" }
    return BranchFreshnessRule.NotJudged(FreshnessJudgementAbsence.MATURITY_CAMPAIGN)
}

/**
 * 신선도 정책 ↔ 운영 처방(M17/17C 수정 r1 · vr F2·F3).
 *
 * **글자 등식이 아니라 구조 대조다.** 앞 판의 자리는 가드 셸이었고, 거기서 재던 것은 ⓐ
 * `maxLagDays` 와 `--days-back` 의 **수 일치**(축이 다른 두 값이라 애초에 거짓 등식이었다) ⓑ
 * `--categories` ↔ `BusinessDivision.*` 의 **원문 grep**(표기 하나로 열린다)이었다.
 *
 * 여기서는 정책 **객체**를 읽는다: 개정 항목 **전수**의 규칙 표를 처방에서 유도한 표와 맞대고,
 * 지원 범위도 개정 전수로 맞댄다. 그래서 ⓐ 처방 줄의 인자를 지우거나 옮기면 유도가 달라져 붉고
 * ⓑ 두 번째 개정 항목에 느슨한 규칙을 넣으면 그 항목에서 붉다 — 둘 다 게이트 자체를 바꾸지
 * 않고는 지나갈 수 없다.
 */
class CollectionFreshnessPrescriptionTest {
    private val prescribed: Map<CollectionBranch, BranchFreshnessRule> =
        BranchUnit.entries.associate { it.branch to prescribedRuleOf(it) }

    /**
     * 처방 자리가 갈래 전수를 덮는다 — 처방 없는 갈래가 서면 위 유도가 그 갈래를 보지 못한다.
     *
     * **두 자리가 실제로 처방돼 있는지도 함께 잰다**: 래퍼의 `ExecStart` 와 timer 토막. 판정하지
     * 않는 갈래의 timer 는 주기 꼴을 요구하지 않으므로(cr N-4) 그 부재를 잡는 자리가 여기다 —
     * 수집 처방이 사라진 갈래의 신선도를 표면이 계속 내는 것이 막을 일이다.
     */
    @Test
    fun `처방 자리가 갈래 전수를 덮는다`() {
        BranchUnit.entries.map { it.branch } shouldBe CollectionBranch.entries
        BranchUnit.entries.forEach { unit ->
            withClue("${unit.branch} 의 처방") {
                execStartLinesOf(unit.wrapper).shouldNotBeEmpty()
                timerBlockOf(unit.timer).shouldNotBeBlank()
            }
        }
    }

    /**
     * 개정 **전수**가 같은 표를 든다 — 느슨한 규칙을 둘째 개정 항목에 넣는 변이가 그 항목에서
     * 붉는다. 개정 목록이 **비면 공허하게 초록**이라(cr N-5) 비공허를 함께 단언한다.
     */
    @Test
    fun `정책 개정 전수가 운영 처방에서 유도한 규칙 표와 같다`() {
        COLLECTION_FRESHNESS_POLICY.entries.shouldNotBeEmpty()
        COLLECTION_FRESHNESS_POLICY.entries.forEach { (effectiveFrom, data) ->
            withClue("개정 $effectiveFrom") { data.rules shouldBe prescribed }
        }
    }

    /**
     * **성숙 지연은 일일 주기 밖이다** — 그 수가 주기 안으로 내려오면 그 갈래를 일일 축으로 재는
     * 선택이 가능해지고, 위 유도의 전제가 바뀐다(그때는 이 test 가 멈춘다).
     */
    @Test
    fun `성숙 지연 캠페인 갈래는 일일 주기 밖이라 판정하지 않는다`() {
        val opening = BranchUnit.OPENINGS
        val lag = requireNotNull(maturityLagOf(opening.wrapper)) { "개찰 처방에 성숙 지연이 없다" }

        lag shouldBe 28
        (lag > dailyAxisCadenceDays()) shouldBe true
        prescribed.getValue(opening.branch) shouldBe
            BranchFreshnessRule.NotJudged(FreshnessJudgementAbsence.MATURITY_CAMPAIGN)
    }

    /** 지원 업종은 처방의 `--categories` 집합이다 — 화면이 「판정이 서는 범위」로 내는 값이다. */
    @Test
    fun `지원 업종 개정 전수가 처방의 업종 집합과 같다`() {
        val perWrapper = BranchUnit.entries.map { categoriesOf(it.wrapper) }
        val fromPrescription = perWrapper.distinct().single()

        SUPPORTED_SCOPE_POLICY.entries.shouldNotBeEmpty()
        SUPPORTED_SCOPE_POLICY.entries.forEach { (effectiveFrom, data) ->
            withClue("개정 $effectiveFrom") {
                data.businessDivisions.map { it.name.lowercase() }.toSet() shouldBe fromPrescription
            }
        }
    }
}
