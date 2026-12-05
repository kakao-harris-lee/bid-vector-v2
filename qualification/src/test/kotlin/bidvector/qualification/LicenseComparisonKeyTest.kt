package bidvector.qualification

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * M17/17I D-5 — 비교 키의 **충실도**. `R-QUAL-03` 의 반대 방향 회귀(「정규화가 서로 다른 면허를
 * 같은 키로 collapse 시키지 않는다」)를 잰다.
 *
 * 입력 꼴의 출처는 legacy 저장소의 `lcnsLmtNm` **축어**다(`data-extract.md` §2·§5 가 허용하는
 * 「입력 형태의 출처」 — 기대값은 legacy 출력이 아니라 **규칙**에서 온다). 조달청 참고자료는
 * 이 칸을 *"면허제한코드/면허제한명"* 으로 적고 legacy 실측은 *"면허명/코드"* 로 적는다 —
 * **두 방향이 어긋나므로** 커널은 한 방향을 이름으로 **집지 않는다**: 끝의 `/<숫자>` 만 코드
 * 접미로 떼고 그 밖의 슬래시는 이름의 일부다. 방향이 다른 꼴은 키가 달라져 **대조에서 걸린다**.
 *
 * 단언은 **키 집합 등식**이다(존재 단언이 아니다 — D-6F5-21 이 네 번째로 겪은 자리). 어떤 제자리
 * 편집도 집합을 바꾸므로 열거를 늘리지 않고 구조로 닫힌다.
 */
class LicenseComparisonKeyTest {
    private val emptyAliases = LicenseAliasTable(emptyList())

    private fun keysOf(vararg names: String): Set<LicenseName> =
        names.map { licenseComparisonKey(LicenseName(it), emptyAliases) }.toSet()

    /**
     * 괄호 안에 종목을 슬래시로 묶은 이름은 **좁은 이름과 다른 면허**다. 접히면 세 종목을 요구하는
     * 공고가 한 종목만 보유한 운영자에게 `Eligible` 로 나간다 — 6F-5-a 가 「가장 비싼 방향의
     * 오판」으로 세 라운드에 걸쳐 닫은 바로 그 방향이다.
     */
    @Test
    fun `종목을 슬래시로 묶은 이름은 좁은 이름으로 접히지 않는다`() {
        keysOf(
            "해양조사정보업(수로측량업)",
            "해양조사정보업(수로측량업)/5034",
            "해양조사정보업(수로측량업/해도제작업/해양관측업)",
        ) shouldBe
            setOf(
                LicenseName("해양조사정보업수로측량업"),
                LicenseName("해양조사정보업수로측량업해도제작업해양관측업"),
            )
    }

    /** 끝의 숫자 코드 접미는 **같은 면허의 다른 표기**다 — 그것만 접힌다. */
    @Test
    fun `끝의 숫자 코드 접미만 떼어 같은 면허를 한 키로 모은다`() {
        keysOf("토목공사업", "토목공사업/1001", "토목공사업/1234", " 토목공사업 / 1001 ") shouldBe
            setOf(LicenseName("토목공사업"))
    }

    /**
     * **숫자의 뜻이 한 자리에서만 정해진다.** legacy 정본 `_CODE_SUFFIX_RE = r"/\s*\d+\s*$"` 의
     * `\d` 는 Python 에서 **유니코드 십진 숫자**다(전각 포함) — 그래서 커널의 접미 규칙도 ASCII
     * 범위가 아니라 같은 집합을 본다. 이 꼴이 두 키로 갈리면 변환 어댑터와 커널이 **다른 규칙**을
     * 쓰고 있다는 뜻이고(어댑터는 `isDigit()` 을 쓴다), 그때 저장한 이름과 비교 키가 서로 다른
     * 면허를 가리킨다.
     */
    @Test
    fun `전각 숫자 접미도 코드 접미다 — 어댑터와 같은 숫자 집합을 본다`() {
        keysOf("토목공사업", "토목공사업/１２３") shouldBe setOf(LicenseName("토목공사업"))
    }

    /**
     * 코드가 **앞에** 오는 꼴(조달청 문서 방향)은 뒤를 이름으로 집지 않는다 — 집으면 어느 방향이
     * 참인지 영원히 모르고, 틀린 방향일 때 전 공고가 조용히 어긋난다.
     */
    @Test
    fun `코드가 앞에 오는 꼴은 이름만 남기지 않는다 — 키가 달라 대조에서 걸린다`() {
        keysOf("1253/건설폐기물 중간처리업", "건설폐기물 중간처리업") shouldBe
            setOf(
                LicenseName("1253건설폐기물중간처리업"),
                LicenseName("건설폐기물중간처리업"),
            )
    }

    /** 슬래시 앞이 같고 뒤가 다른 두 면허는 **둘**이다(최소 꼴 — 위 실측 꼴의 뼈대). */
    @Test
    fun `슬래시 앞이 같고 뒤가 다르면 두 키다`() {
        keysOf("가/나", "가/다") shouldBe setOf(LicenseName("가나"), LicenseName("가다"))
    }

    /**
     * **비교할 글자가 남는가** — 커널이 그 술어를 갖고 어댑터가 요구 이름을 적기 전에 묻는다.
     *
     * 빈 키를 요구로 적으면 보유 쪽의 빈 키와 **같다고** 판정돼 요건을 하나도 읽지 못한 공고가
     * `Eligible` 로 선다(그룹 안은 AND 라 가짜 충족 쪽 — 6F-5-a 가 「가장 비싼 방향」으로 닫은 그
     * 방향이다).
     *
     * **단언이 양방향인 이유는 이 모듈이 그 술어의 주인이기 때문이다**(수정 라운드 5 · mutation).
     * 거동을 어댑터 test 만 잠그던 동안 변이 분석은 이 함수의 변이 셋(참 반환 치환 · 경계 · 부정)을
     * **아무도 죽이지 않는** 것으로 쟀다 — 변이는 모듈 자신의 test 로만 죽는다. 참·거짓 두 사례가
     * 셋을 모두 죽인다(거짓 기대가 참 반환 치환을, 거짓 사례가 경계를, 둘 중 하나가 부정을).
     */
    @Test
    fun `비교할 글자가 남는지가 요구 여부를 가른다`() {
        listOf("---", "()", "", "   ").map(::hasComparableLicenseKey) shouldBe listOf(false, false, false, false)
        listOf("토목공사업", "토목공사업/1001", "해양조사정보업(수로측량업)").map(::hasComparableLicenseKey) shouldBe
            listOf(true, true, true)
    }
}
