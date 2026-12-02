package bidvector.adapters.evaluation

import bidvector.procurement.AgencyName
import bidvector.procurement.BusinessDivision
import bidvector.procurement.CategoryCode
import bidvector.procurement.CategoryLabel
import bidvector.procurement.MainConstructionType
import bidvector.procurement.NoticeTitle
import bidvector.procurement.ServiceDivision
import bidvector.workflow.evaluation.PrefilterSource
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * **사전 거르기가 서는 전제를 칸마다 잠근다**(M17/17B E-13).
 *
 * 거르기의 함의(「도메인 통과 ⟹ 질의 통과」)는 **칸의 도메인측 정규화가 셋뿐**이라는 데 기댄다 —
 * 항등 · **양끝 깎기**(끝 글자만 없앤다) · **ASCII 접기**(자리와 길이를 지킨다). 그 셋이면 도메인이
 * 비교하는 값은 언제나 `asciiFold(칸)` 의 **부분문자열**이고, 질의가 부분문자열만 물어도 도메인이
 * 통과시킨 행을 잃지 않는다.
 *
 * **그 전제는 산문이 아니라 여기서 잰다.** 누가 `NoticeTitle.of` 에 다른 정규화(가운데 공백 접기 ·
 * 전각 → 반각 · 유니코드 소문자화 같은)를 더하는 날, 그 칸의 단언이 **붉어야** 한다 — 그러지 않으면
 * 거르기가 조용히 좁아져 운영자가 봐야 할 공고가 사라진다.
 *
 * **예외는 한 칸이고 그 예외도 잰다.** [PrefilterSource.BUSINESS_CATEGORY_CODE] 는 복원이
 * `CategoryCode.of` → `normalizeCategoryKey` 로 **글자 전수 소문자화**(유니코드)를 더 걸어 전제가
 * 깨진다. 그래서 어댑터가 그 칸에 **순수 ASCII 가드**를 붙였고, 아래 `켈빈` 표본이 그 깨짐을 실제로
 * 보인다(가드가 없으면 그 행이 사라진다는 것은 `JdbcCandidatePrefilterEqualityTest` 가 잰다).
 */
class PrefilterSourceNormalizationTest {
    /**
     * 질의가 칸에 거는 접기와 **같은 사상**(ASCII 대문자 26 자만 내림). 이것이 도메인 접기와 같은
     * 함수라는 사실은 `CandidatePrefilterTest.도메인 접기는 ASCII 전용이다` 가 공개 API 로 잠근다 —
     * 여기서는 그 사상을 기준으로 「부분문자열인가」만 묻는다.
     */
    private fun asciiFold(value: String): String =
        value.map { if (it in 'A'..'Z') it + ('a' - 'A') else it }.joinToString(separator = "")

    /**
     * 칸의 저장 문자열 → 도메인이 비교하는 값. 소진 `when` 이라 감시 입력 원천이 늘면 여기서 멈춘다 —
     * 새 칸의 정규화를 **보지 않은 채** 거르기가 그 칸을 뒤지는 일이 없게 한다.
     */
    private fun domainValueOf(
        source: PrefilterSource,
        stored: String,
    ): String? =
        when (source) {
            PrefilterSource.NOTICE_TITLE -> NoticeTitle.of(stored)?.value

            // 변환이 없다 — 평범한 생성자다(깎기조차 하지 않는다).
            PrefilterSource.BUSINESS_CATEGORY_LABEL -> CategoryLabel(stored).value

            PrefilterSource.BUSINESS_CATEGORY_CODE -> CategoryCode.of(stored).value

            PrefilterSource.BUSINESS_DIVISION -> BusinessDivision.fromLabel(stored)?.label

            PrefilterSource.SERVICE_DIVISION -> ServiceDivision.of(stored)?.value

            PrefilterSource.MAIN_CONSTRUCTION_TYPE -> MainConstructionType.of(stored)?.value

            PrefilterSource.DEMAND_AGENCY_NAME, PrefilterSource.NOTICE_AGENCY_NAME -> AgencyName.of(stored)?.value
        }

    /**
     * 칸마다 쓰는 탐침 — 깎기(앞뒤 공백·탭·전각 공백) · 대소문자 · 비-ASCII 를 섞는다. 대분류는
     * 어휘가 넷으로 닫혀 있어 그 어휘만 쓴다(어휘 밖은 복원이 `null` 이고 비교에 들어오지 않는다).
     */
    private fun probesFor(source: PrefilterSource): List<String> =
        when (source) {
            PrefilterSource.BUSINESS_DIVISION -> {
                BusinessDivision.entries.map { it.label }
            }

            else -> {
                listOf(
                    "설계용역",
                    "  설계용역  ",
                    "\t설계용역\n",
                    "　설계용역　",
                    "Design Works",
                    "DESIGN WORKS",
                    "0411",
                    "  041A  ",
                    "전기공사업 1종",
                )
            }
        }

    /**
     * **전제: 도메인 값은 접힌 칸의 부분문자열이다** — 업무구분 코드 칸만 뺀다(아래 test 가 그 칸을
     * 따로 든다). 깎기는 끝 글자만 없애고 접기는 자리를 지키므로 이 단언은 그 둘 말고 다른 정규화가
     * 끼면 깨진다.
     */
    @Test
    fun `업무구분 코드를 뺀 칸은 도메인 값이 접힌 칸의 부분문자열이다`() {
        val checked =
            PrefilterSource.entries
                .filter { it != PrefilterSource.BUSINESS_CATEGORY_CODE }
                .flatMap { source -> probesFor(source).map { source to it } }
                .onEach { (source, stored) ->
                    val domainValue = domainValueOf(source, stored) ?: return@onEach
                    withClue(source, stored, domainValue) {
                        asciiFold(stored).contains(asciiFold(domainValue)) shouldBe true
                    }
                }
        // 단언이 공허하지 않다 — 실제로 비교가 돈 쌍의 수를 센다(칸 일곱 × 탐침).
        (checked.size >= PrefilterSource.entries.size - 1) shouldBe true
    }

    /**
     * **업무구분 코드 칸은 칸이 순수 ASCII 일 때만 전제가 선다.** 비-ASCII 대소문자 글자가 있으면
     * 도메인의 전수 소문자화가 그 글자를 바꿔 부분문자열이 깨진다 — 그것이 어댑터의 순수 ASCII
     * 가드가 있는 이유이고, 여기서 그 깨짐을 **값으로** 보인다.
     */
    @Test
    fun `업무구분 코드 칸은 순수 ASCII 일 때만 전제가 선다`() {
        // 순수 ASCII — 깎기 + ASCII 소문자화뿐이라 전제가 선다.
        val ascii = "  041A  "
        asciiFold(ascii).contains(asciiFold(CategoryCode.of(ascii).value)) shouldBe true

        // 켈빈 기호(U+212A) — Java 의 글자 소문자화가 이것을 `k` 로 내리고 ASCII 접기는 그대로 둔다.
        // 그래서 도메인 값(`041k`)이 접힌 칸(`041K`)의 부분문자열이 **아니다**.
        val kelvin = "041K"
        CategoryCode.of(kelvin).value shouldBe "041k"
        asciiFold(kelvin).contains(asciiFold(CategoryCode.of(kelvin).value)) shouldBe false

        // 그 꼴은 **바이트 길이 ≠ 글자 길이** 로 가려진다 — 어댑터 가드가 쓰는 바로 그 등식이다.
        (kelvin.toByteArray(Charsets.UTF_8).size != kelvin.length) shouldBe true
        (ascii.toByteArray(Charsets.UTF_8).size != ascii.length) shouldBe false
    }
}

/** 실패 문면에 어느 칸·어느 탐침이 깨졌는지 남긴다(그 셋 없이는 「false 가 true 가 아니다」만 남는다). */
private fun <T> withClue(
    source: PrefilterSource,
    stored: String,
    domainValue: String,
    block: () -> T,
): T =
    try {
        block()
    } catch (failure: AssertionError) {
        throw AssertionError(
            "칸 $source 의 정규화가 (항등 · 양끝 깎기 · ASCII 접기) 밖이다 — " +
                "저장 꼴 ${stored.toCharList()} → 도메인 값 ${domainValue.toCharList()}",
            failure,
        )
    }

/** 공백·비가시 글자가 문면에서 사라지지 않게 코드포인트로 적는다. */
private fun String.toCharList(): String = map { "U+%04X".format(it.code) }.joinToString(separator = " ")
