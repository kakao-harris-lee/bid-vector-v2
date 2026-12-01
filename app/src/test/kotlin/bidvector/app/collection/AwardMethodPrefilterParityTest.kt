package bidvector.app.collection

import bidvector.procurement.AwardMethodAxis
import bidvector.procurement.AwardMethodRule
import bidvector.procurement.AwardMethodRuleScope
import bidvector.procurement.BusinessDivision
import bidvector.procurement.DetailFetchDecision
import bidvector.procurement.DetailFetchSkipReason
import bidvector.procurement.InstitutionalAxis
import bidvector.procurement.InstitutionalExclusion
import bidvector.procurement.KONEPS_AWARD_METHOD_PREFILTER
import bidvector.procurement.KONEPS_COLLECTION_POLICY
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.decideDetailFetch
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.Resolution
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate

/**
 * M16/16A1 D-16A1-5 — 사전 거르기 어휘의 **등식 게이트, Kotlin 쪽 짝**.
 *
 * 규칙 표는 Python 이고 그 코드는 고정이다(M8 의 판정 입력이 그 커밋을 가리킨다). 그래서 가운데 중립
 * 파일 **둘**을 두고 양쪽이 맞댄다.
 *
 * - `award-method-prefilter.properties` — **표**(순서 · 표지 · 부정 · 적용 업무). 값 축을 닫는다.
 * - `award-method-corpus.tsv` — **거동**. 이 test 는 corpus 의 이름마다 **출하 경로**
 *   [decideDetailFetch] 를 불러 사유 열과 맞댄다. 표만 맞대면 술어 **본문의 의미**가 열리고, 그것이
 *   verifier r1 F-2 가 변이로 실측한 구멍이다(표·상수를 그대로 둔 채 `fires` 의 뜻을 바꿔도 초록).
 *
 * 짝은 `ml-engine` 의 `test_award_method_prefilter_parity.py` 다 — 같은 corpus 를 **출하 규칙 표**로
 * 다시 내어 맞댄다(F-1). 한쪽 본문이 바뀌면 그쪽이 붉다.
 *
 * **술어를 직접 부르지 않는다.** `institutionalExclusionOf` 는 `internal` 이고, 여기서 보는 것은
 * 상세 호출이 실제로 지나는 경계([decideDetailFetch])다 — 그 경계를 거치지 않은 호출은 컴파일되지
 * 않으므로 이 test 가 재는 것이 곧 출하 거동이다. 창 둘은 입력을 `null` 로 두어 발화하지 않는다
 * (그 전이는 `DetailFetchTest` 가 따로 잰다).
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

    /**
     * **거동 등식의 Kotlin 쪽.** corpus 의 (이름 × 업무)마다 출하 경로가 낸 사유가 committed 열과 같다.
     * 규칙 표가 네 사유 밖으로 보낸 이름은 `NONE` 이고, 거르기는 그 공고를 통과시킨다.
     */
    @Test
    fun `corpus 의 사유 열이 출하 술어의 답과 같다`() {
        val rows = corpusRows()
        rows.forEach { (name, expected) ->
            CORPUS_DIVISIONS.forEachIndexed { index, division ->
                verdictOf(name, division) shouldBe expected[index]
            }
        }
    }

    /**
     * 외자는 규칙 표에 없는 업무다(`BusinessCategory` 셋 ↔ `BusinessDivision` 넷) — corpus 가 그 열을
     * 들 수 없다. 대신 **「전 업무」 규칙이 외자도 덮는가**를 잰다: 물품 한정 규칙(선박) 하나를 뺀
     * 나머지가 공사와 같은 답을 내야 한다. 물품·외자 수집이 배선되는 날은 `OPEN-16A1-FOREIGN-DIVISION`
     * 이 든다.
     */
    @Test
    fun `외자는 물품 한정 규칙만 빼고 공사와 같은 답이다`() {
        corpusRows().forEach { (name, _) ->
            verdictOf(name, BusinessDivision.FOREIGN) shouldBe verdictOf(name, BusinessDivision.CONSTRUCTION)
        }
    }

    /** 다섯 답(네 사유 + 통과)을 **다 밟아야** 등식이 공허하지 않다. */
    @Test
    fun `corpus 가 네 사유와 통과를 모두 밟는다`() {
        val seen =
            corpusRows()
                .flatMap { (name, _) -> CORPUS_DIVISIONS.map { division -> verdictOf(name, division) } }
                .toSet()
        seen shouldBe InstitutionalExclusion.entries.map { it.name }.toSet() + PASS_THROUGH
    }

    /**
     * **corpus 를 줄이는 편집이 붉다**(M16/16A1b D-5 · 16A1 verifier r2 F-9). 「다섯 답을 다 밟는다」는
     * **비움**만 막는다 — 다섯 답을 처음 밟는 5 행으로 줄이면 그 단언도, 형식 단언도 전부 초록이고
     * 그 축소본 위에서는 닫았던 구멍이 다시 열린다(실측). 그래서 **행 수와 이름 열의 다이제스트**를
     * 중립 파일에 핀하고 양쪽 test 가 그 핀을 단언한다.
     *
     * 핀이 **다른 파일**에 있는 것이 처방의 핵심이다 — corpus 머리에 두면 줄이는 편집이 한 파일 안에서
     * 끝난다. 다이제스트의 입력 꼴과 산출 명령은 그 파일의 주석에 있다.
     */
    @Test
    fun `corpus 의 행 수와 이름 다이제스트가 핀과 같다`() {
        val names = corpusRows().map { it.first }
        names.size.toString() shouldBe properties().getValue(CORPUS_ROWS_KEY)
        sha256Hex(names.joinToString("") { "$it\n" }) shouldBe properties().getValue(CORPUS_DIGEST_KEY)
    }

    /** 형식이 열려 있으면 등식이 조용히 비워진다 — 구분자·열 수·중복·공백뿐 이름을 닫는다. */
    @Test
    fun `corpus 형식이 닫혀 있다`() {
        val rows = corpusRows()
        rows.size shouldBe rows.map { it.first }.distinct().size
        rows.forEach { (name, expected) ->
            name.isBlank() shouldBe false
            name.contains(NAME_DELIMITER) shouldBe false
            name.contains('\t') shouldBe false
            expected.size shouldBe CORPUS_DIVISIONS.size
        }
    }

    /**
     * 출하 경로의 답 하나 — 창 둘은 입력이 `null` 이라 발화하지 않고, `alreadyHeld` 도 거짓이다.
     * 그래서 남는 갈래는 제도 사유와 `Fetch` 둘이다. 그 밖의 답이 오면 이 단언이 먼저 붉다.
     */
    private fun verdictOf(
        name: String,
        division: BusinessDivision,
    ): String {
        val decision =
            decideDetailFetch(
                noticeId = CORPUS_NOTICE_ID,
                noticeKeyHash = CORPUS_KEY_HASH,
                alreadyHeld = false,
                openingObservedAt = null,
                lastCheckedAt = null,
                now = CORPUS_NOW,
                gates = shippingGates(),
                institutionalAxis = InstitutionalAxis(AwardMethodAxis.Named(name), division),
            )
        return when (decision) {
            is DetailFetchDecision.Fetch -> {
                PASS_THROUGH
            }

            is DetailFetchDecision.Skip -> {
                when (val reason = decision.reason) {
                    is DetailFetchSkipReason.InstitutionallyExcluded -> reason.exclusion.name
                    else -> error("corpus 가 제도 사유 밖의 건너뜀을 받았다: $reason")
                }
            }
        }
    }

    private fun shippingGates() =
        when (val resolution = KONEPS_COLLECTION_POLICY.resolve(CORPUS_POLICY_DATE)) {
            is Resolution.Resolved -> resolution.value.detailFetchGates
            is Resolution.NotApplicable -> error("출하 정책이 해석되지 않는다: ${resolution.reason}")
        }

    /** corpus 한 줄 — 이름과 업무 셋의 기대 사유. 주석·빈 줄은 건너뛴다. */
    private fun corpusRows(): List<Pair<String, List<String>>> =
        Files
            .readAllLines(repositoryFile(CORPUS_RELATIVE_PATH), Charsets.UTF_8)
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { line ->
                val fields = line.split('\t')
                val field = fields.first()
                require(field.length >= 2 && field.first() == NAME_DELIMITER && field.last() == NAME_DELIMITER) {
                    "이름 열이 구분자로 감싸이지 않았다: $field"
                }
                field.substring(1, field.length - 1) to fields.drop(1)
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

    private fun prefilterPath(): Path = repositoryFile(PREFILTER_RELATIVE_PATH)

    /**
     * corpus 이름 열의 다이제스트 — 입력은 **산출 명령이 내는 바이트 그대로**다(중립 파일의 주석이
     * 그 명령과 꼴을 든다). 손으로 미러를 짓지 않고 같은 바이트를 같은 해시로 돌린다.
     */
    private fun sha256Hex(text: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }

    private fun repositoryFile(relative: String): Path {
        val root = requireNotNull(repositoryRoot(Path.of("").toAbsolutePath())) { "저장소 루트를 찾지 못했다" }
        return root.resolve(relative)
    }
}

private const val PREFILTER_RELATIVE_PATH = "config/quality/award-method-prefilter.properties"
private const val PREFIX = "award-method-prefilter."
private const val ORDER_KEY = "order"
private const val MARKERS_KEY = "markers"
private const val DIVISIONS_KEY = "divisions"
private const val NEGATED_KEY = "negated"
private const val EVERY_DIVISION = "every"
private const val CORPUS_RELATIVE_PATH = "config/quality/award-method-corpus.tsv"
private const val NAME_DELIMITER = '|'
private const val CORPUS_ROWS_KEY = "award-method-corpus.rows"
private const val CORPUS_DIGEST_KEY = "award-method-corpus.names-sha256"
private const val PASS_THROUGH = "NONE"

/** corpus 가 도는 업무 — 규칙 표의 닫힌 셋과 **같은 순서**다(열 순서가 그 순서다). */
private val CORPUS_DIVISIONS =
    listOf(BusinessDivision.CONSTRUCTION, BusinessDivision.SERVICE, BusinessDivision.GOODS)

/** corpus 는 방법명만 가른다 — 공고 식별자와 시각은 답에 들지 않는 고정값이다. */
private val CORPUS_NOTICE_ID = NoticeId(NoticeNumber.of("20260101001"), NoticeRound.of("000"))
private const val CORPUS_KEY_HASH = "69319a9b03a9d88f35d363e669aff8ee6d36d64973c678594b5ab57b077bb7a6"
private val CORPUS_NOW: Instant = Instant.parse("2026-09-01T00:00:00Z")
private val CORPUS_POLICY_DATE: LocalDate = LocalDate.of(2026, 9, 7)
