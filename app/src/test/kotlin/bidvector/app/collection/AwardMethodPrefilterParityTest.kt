package bidvector.app.collection

import bidvector.procurement.AwardMethodRule
import bidvector.procurement.AwardMethodRuleScope
import bidvector.procurement.BusinessDivision
import bidvector.procurement.InstitutionalExclusion
import bidvector.procurement.KONEPS_AWARD_METHOD_PREFILTER
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

/**
 * M16/16A1 D-16A1-5 — 사전 거르기 어휘의 **등식 게이트, Kotlin 쪽 짝**.
 *
 * 규칙 표는 Python 이고 그 코드는 고정이다(M8 의 판정 입력이 그 커밋을 가리킨다). 그래서 가운데 중립
 * 파일 하나를 두고 **양쪽이 값을 읽어** 맞댄다 — 이 test 는 그 파일과 **출하 정책의 표**를, 짝인
 * `ml-engine` 의 `test_award_method_prefilter_parity.py` 는 그 파일과 **규칙 표의 상수·거동**을 맞댄다.
 * 한쪽만 바뀌면 그쪽이 붉다.
 *
 * 저장소 루트는 이미 있는 [repositoryRoot] 로 찾는다(표식 `settings.gradle.kts`·`.git` — linked
 * worktree 의 `.git` 파일도 본다). 빌드가 넘기는 시스템 속성을 새로 만들지 않는다.
 */
class AwardMethodPrefilterParityTest {
    @Test
    fun `중립 파일의 사유 순서가 출하 표의 순서와 같다`() {
        fileOrder() shouldBe KONEPS_AWARD_METHOD_PREFILTER.rules.map { it.exclusion.name }
    }

    @Test
    fun `중립 파일의 표지가 출하 표의 표지와 같다`() {
        KONEPS_AWARD_METHOD_PREFILTER.rules.forEach { rule ->
            fileMarkers(rule.exclusion) shouldBe rule.markers
        }
    }

    @Test
    fun `중립 파일의 부정 사유가 출하 표의 부정 사유와 같다`() {
        fileNegated() shouldBe KONEPS_AWARD_METHOD_PREFILTER.rules.filter { it.negated }.map { it.exclusion.name }
    }

    @Test
    fun `중립 파일의 적용 업무가 출하 표의 적용 범위와 같다`() {
        KONEPS_AWARD_METHOD_PREFILTER.rules.forEach { rule ->
            fileDivisions(rule.exclusion) shouldBe renderedScope(rule)
        }
    }

    /** 사유마다 세 줄이 **모두** 있어야 한다 — 빠진 줄을 기본값으로 접으면 등식이 조용히 비워진다. */
    @Test
    fun `중립 파일은 사유마다 표지와 적용 업무를 명시한다`() {
        val keys = properties().keys
        KONEPS_AWARD_METHOD_PREFILTER.rules.forEach { rule ->
            keys.contains("$PREFIX$MARKERS_KEY.${rule.exclusion.name}") shouldBe true
            keys.contains("$PREFIX$DIVISIONS_KEY.${rule.exclusion.name}") shouldBe true
        }
        fileOrder().toSet() shouldBe InstitutionalExclusion.entries.map { it.name }.toSet()
    }

    private fun renderedScope(rule: AwardMethodRule): List<String> =
        when (val scope = rule.scope) {
            AwardMethodRuleScope.EveryDivision -> {
                listOf(EVERY_DIVISION)
            }

            is AwardMethodRuleScope.OnlyDivisions -> {
                BusinessDivision.entries.filter { it in scope.divisions }.map { it.name }
            }
        }

    private fun fileOrder(): List<String> = properties().getValue("$PREFIX$ORDER_KEY").split(",")

    private fun fileNegated(): List<String> =
        properties()["$PREFIX$NEGATED_KEY"].orEmpty().split(",").filter { it.isNotBlank() }

    private fun fileMarkers(exclusion: InstitutionalExclusion): List<String> =
        properties().getValue("$PREFIX$MARKERS_KEY.${exclusion.name}").split(",")

    private fun fileDivisions(exclusion: InstitutionalExclusion): List<String> =
        properties().getValue("$PREFIX$DIVISIONS_KEY.${exclusion.name}").split(",")

    /**
     * **UTF-8 로 읽는다.** `Properties.load(InputStream)` 은 ISO-8859-1 이라 한글 표지가 깨져 등식이
     * 늘 거짓이 된다 — 깨진 값으로 붉은 게이트는 아무것도 막지 못한다.
     */
    private fun properties(): Map<String, String> =
        Files
            .readAllLines(prefilterPath(), Charsets.UTF_8)
            .map(String::trim)
            .filter { it.isNotEmpty() && !it.startsWith("#") && it.contains('=') }
            .associate { line -> line.substringBefore('=').trim() to line.substringAfter('=').trim() }

    private fun prefilterPath(): Path {
        val root = requireNotNull(repositoryRoot(Path.of("").toAbsolutePath())) { "저장소 루트를 찾지 못했다" }
        return root.resolve(PREFILTER_RELATIVE_PATH)
    }
}

private const val PREFILTER_RELATIVE_PATH = "config/quality/award-method-prefilter.properties"
private const val PREFIX = "award-method-prefilter."
private const val ORDER_KEY = "order"
private const val MARKERS_KEY = "markers"
private const val DIVISIONS_KEY = "divisions"
private const val NEGATED_KEY = "negated"
private const val EVERY_DIVISION = "every"
