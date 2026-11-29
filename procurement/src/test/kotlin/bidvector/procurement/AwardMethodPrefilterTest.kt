package bidvector.procurement

import bidvector.sharedkernel.Resolution
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalDate

private val PREFILTER_REFERENCE_DATE: LocalDate = LocalDate.of(2026, 9, 7)

/**
 * M16/16A1 — 상세 전 제도 거르기 술어(D-16A1-1). 규칙 표의 **어휘·순서·부분 문자열 일치·물품 제한**을
 * 그대로 옮겼는가와, 「모름」을 「제외」로 접지 않는가를 잰다.
 *
 * 규칙 표(Python)와의 어휘 등식은 여기가 아니다 — `config/quality/award-method-prefilter.properties` 를
 * 가운데 두고 Kotlin·Python 양쪽 test 가 값을 읽어 맞댄다(D-16A1-5). 이 test 는 **그 표로 무엇이
 * 거러지는가**를 잰다.
 */
class AwardMethodPrefilterTest {
    @Test
    fun `소액수의 표지가 든 방법명은 소액수의견적으로 거른다`() {
        exclusionOf("소액수의견적-소액수의견적(2인 이상 견적)") shouldBe InstitutionalExclusion.SMALL_SUM_QUOTE
    }

    @Test
    fun `중소기업자간 표지가 든 방법명은 중소기업자간으로 거른다`() {
        exclusionOf("중소기업자간 경쟁물품 계약이행능력심사") shouldBe InstitutionalExclusion.SME_COMPETITION_SCREENING
    }

    @Test
    fun `적격심사 표지가 있으면 거르지 않는다`() {
        exclusionOf("적격심사제-추정가격이 4억원 미만") shouldBe null
    }

    @Test
    fun `계약이행능력심사 표지도 적격심사 계열이라 거르지 않는다`() {
        exclusionOf("계약이행능력심사") shouldBe null
    }

    @Test
    fun `심사 계열 표지가 전혀 없으면 적격심사 아님으로 거른다`() {
        exclusionOf("협상에 의한 계약") shouldBe InstitutionalExclusion.NOT_QUALIFICATION_SCREENING
    }

    /**
     * 우회 ⓑ — 소액수의·중소기업자간 공고의 방법명에도 「심사」 계열 어휘가 함께 나타난다. 부정 규칙이
     * 먼저 발화하면 그 공고가 **틀린 사유**로 귀속되고, 그러면 16B 폭포의 사유 칸이 사실과 어긋난다.
     */
    @Test
    fun `소액수의와 심사 어휘가 함께 있으면 소액수의가 먼저다`() {
        exclusionOf("소액수의견적 적격심사") shouldBe InstitutionalExclusion.SMALL_SUM_QUOTE
    }

    @Test
    fun `중소기업자간과 심사 어휘가 함께 있으면 중소기업자간이 먼저다`() {
        exclusionOf("중소기업자간 경쟁물품 계약이행능력심사", BusinessDivision.GOODS) shouldBe
            InstitutionalExclusion.SME_COMPETITION_SCREENING
    }

    @Test
    fun `선박 표지는 물품에서만 거른다`() {
        exclusionOf("선박 제조 적격심사", BusinessDivision.GOODS) shouldBe InstitutionalExclusion.SHIP_MANUFACTURING
    }

    /** 규칙 표가 물품만 보므로 공사·용역에서 거르면 **규칙 표보다 넓어진다** — 승인될 공고를 떨어뜨린다. */
    @Test
    fun `선박 표지만으로 공사 용역을 거르지 않는다`() {
        exclusionOf("선박 수리 적격심사", BusinessDivision.CONSTRUCTION) shouldBe null
        exclusionOf("선박 수리 적격심사", BusinessDivision.SERVICE) shouldBe null
    }

    /** 거르기가 꺼진 실행 — 포트를 묻지도 않았다. 「모름」은 「제외」가 아니다. */
    @Test
    fun `묻지 않은 실행은 거르지 않는다`() {
        axisExclusionOf(AwardMethodAxis.NotConsulted) shouldBe null
    }

    /** 우회 ⓐ — 「공고 목록 행이 없다」와 「방법명이 없다」는 다른 사실이고, **둘 다** 거르지 않는다. */
    @Test
    fun `공고 목록 행이 없으면 거르지 않는다`() {
        axisExclusionOf(AwardMethodAxis.NoNoticeRow) shouldBe null
    }

    @Test
    fun `방법명이 없으면 거르지 않는다`() {
        axisExclusionOf(AwardMethodAxis.NoMethodName) shouldBe null
    }

    /**
     * 「빈 값」이 「값」으로 들어오는 길을 타입이 막는다 — 들어오면 부정 규칙이 그 공고를 거르고, 그것이
     * 규칙 표의 「낙찰방법 부재」를 사칭해 표본을 조용히 깎는 결함이다.
     */
    @Test
    fun `공백뿐인 방법명은 Named 가 될 수 없다`() {
        shouldThrow<IllegalArgumentException> { AwardMethodAxis.Named("   ") }
        shouldThrow<IllegalArgumentException> { AwardMethodAxis.Named("") }
    }

    @Test
    fun `운영 표는 규칙 표의 네 사유를 그 순서로 담는다`() {
        KONEPS_AWARD_METHOD_PREFILTER.rules.map { it.exclusion } shouldBe
            listOf(
                InstitutionalExclusion.SMALL_SUM_QUOTE,
                InstitutionalExclusion.SME_COMPETITION_SCREENING,
                InstitutionalExclusion.SHIP_MANUFACTURING,
                InstitutionalExclusion.NOT_QUALIFICATION_SCREENING,
            )
    }

    @Test
    fun `운영 표에서 부정 규칙은 적격심사 하나이고 업무 제한은 선박 하나다`() {
        KONEPS_AWARD_METHOD_PREFILTER.rules.filter { it.negated }.map { it.exclusion } shouldBe
            listOf(InstitutionalExclusion.NOT_QUALIFICATION_SCREENING)
        KONEPS_AWARD_METHOD_PREFILTER.rules
            .filter { it.scope != AwardMethodRuleScope.EveryDivision }
            .map { it.exclusion to it.scope } shouldBe
            listOf(
                InstitutionalExclusion.SHIP_MANUFACTURING to
                    AwardMethodRuleScope.OnlyDivisions(setOf(BusinessDivision.GOODS)),
            )
    }

    /** 출하 정책이 **그 표**를 싣는가 — 표가 옳아도 배선이 다른 표를 싣고 있으면 게이트가 헛것을 잰다. */
    @Test
    fun `출하 정책의 조회 가치 게이트가 운영 표를 싣는다`() {
        resolvedPolicy().detailFetchGates.awardMethodPrefilter shouldBe KONEPS_AWARD_METHOD_PREFILTER
    }

    @Test
    fun `표지가 없거나 공백인 규칙은 세울 수 없다`() {
        shouldThrow<IllegalArgumentException> { ruleWithMarkers(emptyList()) }
        shouldThrow<IllegalArgumentException> { ruleWithMarkers(listOf(" ")) }
        shouldThrow<IllegalArgumentException> { ruleWithMarkers(listOf("소액수의", "소액수의")) }
    }

    @Test
    fun `빈 표는 세울 수 없다 — 꺼짐은 표가 아니라 선언으로 말한다`() {
        shouldThrow<IllegalArgumentException> { AwardMethodPrefilterPolicy(emptyList()) }
    }

    @Test
    fun `한 사유가 두 줄에 있는 표는 세울 수 없다`() {
        shouldThrow<IllegalArgumentException> {
            AwardMethodPrefilterPolicy(listOf(ruleWithMarkers(listOf("가")), ruleWithMarkers(listOf("나"))))
        }
    }

    @Test
    fun `어느 업무에도 걸리지 않는 적용 범위는 세울 수 없다`() {
        shouldThrow<IllegalArgumentException> { AwardMethodRuleScope.OnlyDivisions(emptySet()) }
    }

    private fun ruleWithMarkers(markers: List<String>): AwardMethodRule =
        AwardMethodRule(
            InstitutionalExclusion.SMALL_SUM_QUOTE,
            markers,
            AwardMethodRuleScope.EveryDivision,
            negated = false,
        )

    private fun exclusionOf(
        methodName: String,
        division: BusinessDivision = BusinessDivision.CONSTRUCTION,
    ): InstitutionalExclusion? = axisExclusionOf(AwardMethodAxis.Named(methodName), division)

    private fun axisExclusionOf(
        awardMethod: AwardMethodAxis,
        division: BusinessDivision = BusinessDivision.CONSTRUCTION,
    ): InstitutionalExclusion? =
        institutionalExclusionOf(InstitutionalAxis(awardMethod, division), KONEPS_AWARD_METHOD_PREFILTER)

    private fun resolvedPolicy(): KonepsCollectionPolicyData =
        when (val resolution = KONEPS_COLLECTION_POLICY.resolve(PREFILTER_REFERENCE_DATE)) {
            is Resolution.Resolved -> {
                resolution.value
            }

            is Resolution.NotApplicable -> {
                error("KONEPS_COLLECTION_POLICY 가 $PREFILTER_REFERENCE_DATE 에 해석되지 않는다: ${resolution.reason}")
            }
        }
}
