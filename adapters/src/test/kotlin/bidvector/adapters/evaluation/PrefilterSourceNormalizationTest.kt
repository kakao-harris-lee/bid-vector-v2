package bidvector.adapters.evaluation

import bidvector.procurement.BusinessDivision
import bidvector.procurement.CategoryCode
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test

/**
 * **사전 거르기가 서는 전제를 칸마다 잠근다**(M17/17B E-13 · 수정 라운드 1·2 로 다시 썼다).
 *
 * 거르기의 함의(「도메인 통과 ⟹ 질의 통과」)가 필요로 하는 명제는 하나다 — **도메인이 비교하는
 * 값은 `asciiFold(칸)` 의 부분문자열이다.** 그러면 질의가 부분문자열만 물어도 도메인이 통과시킨
 * 행을 잃지 않는다. 이 test 가 재는 것은 **그 명제 그 자체**이고, 정규화의 꼴을 열거하지 않는다.
 *
 * ## 앞 두 판이 왜 전제를 못 잠갔나 (vr H-2 → vr H-2′)
 *
 * **첫 판**은 **생성자**(`NoticeTitle.of` 등)를 고정 탐침에 직접 걸었다 — 실제 경로를 지나지 않아
 * 매퍼에 끼운 정규화를 보지 못했고, 공허 방지 계수가 건너뛴 쌍까지 담았다.
 *
 * **둘째 판**은 경로를 고쳤지만 탐침이 여전히 **손으로 고른 열둘**이었다. 그래서 verifier 가
 * 「탐침에 없는 글자를 **가운데에서** 지우는」 정규화를 변이로 보였고(`ServiceDivision.of` 가 전각
 * 공백을 지운 뒤 깎는다), slice test 다섯 class 가 **전부 초록**인데 실 DB 에서 행이 빠졌다.
 *
 * ## 이 판이 재는 것 — 탐침을 **고르지 않고 생성한다**
 *
 * 처방은 열거를 늘리는 것이 아니다(다음 라운드에 또 빠진 글자가 생긴다). 탐침을 **코드 포인트
 * 공간에서** 짓는다: 칸마다, [PROBE_MARKER] 글자 **사이와 양끝**에 BMP 글자를 하나씩 끼운 원문
 * (`a<c₀>a<c₁>a … a<cₙ>a`)을 [PROBE_CHUNK] 글자 덩이로 나눠 심는다. 표지를 끼우는 이유는 둘이다 —
 * 모든 글자가 **가운데 자리**에 서고(양끝 깎기가 가려 주지 않는다), 표지가 **인접 글자의 기준
 * 글자**가 되어 결합 문자 합성(NFC)도 길이를 바꾸는 꼴로 드러난다.
 *
 * 그러면 **한 글자의 지움·바꿈·접기가 전부 한 행에 덮인다.** 근거: 접힌 두 문자열이 부분문자열
 * 관계이려면 시작 자리가 0 또는 1 이어야 하고(길이 차가 0 또는 1), 자리 1 은 원문이 표지만으로
 * 이뤄졌다는 뜻이라 성립하지 않는다(글자가 서로 다르다). 그래서 자리 0 만 남고, 그 경우 **끝에서
 * 잘린 것**(= 양끝 깎기, 전제 안)을 빼면 반드시 어긋난다.
 *
 * 심는 길과 꺼내는 길은 [PrefilterProbeSupport] 가 든다. 제외한 코드 포인트는 **칸이 담지 못하는
 * 것뿐**이고([EXCLUDED_CODE_POINTS]) 그 수와 사유를 전용 test 둘이 든다. 공허 방지는 **실제로
 * 단언한 쌍의 수**를 명시 counter 로 세고 **리터럴**과 등식으로 본다(cr r2 L-2 — 양변을 같은
 * 목록에서 뽑으면 목록이 줄 때 함께 준다).
 *
 * ## 이 탐침이 보지 못하는 것 (vr M-b · cr r3 L-3)
 *
 * 범위는 **단일 글자**의 지움·바꿈·접기다. 밖은 셋이고, 셋의 성격이 서로 다르다.
 *
 * 1. **글자 열에 반응하는 정규화 — 못 본다.** 모든 탐침 글자가 표지 둘 사이에 **홀로** 서므로 두
 *    글자 이상의 연쇄에 걸리는 규칙은 입력 자체가 없다(`--`→`-` · 접두 `(주)` 제거 · `&amp;` 해독 ·
 *    길이 조건부 지움 · 표지가 기준 글자가 될 수 없는 합성). verifier 가 그 꼴 다섯을 변이로 보였고
 *    slice test 는 전부 초록이었다. 구조로 닫는 길은 `OPEN-17B-PREFILTER-MULTICHAR-NORMALIZATION`
 *    이다 — 여섯 칸의 도메인측 정규화가 양끝 깎기 외에 아무것도 부르지 않음을 호출 그래프로 잠근다.
 * 2. **BMP 밖 — 표본만 본다.** 형제 [PrefilterSupplementaryPlaneTest] 가 평면마다 표본 덩이 하나로
 *    덮는다(전수가 아니다).
 * 3. **길이 절삭 — 「못 보는 것」이 아니라 전제를 만족하는 것이다.** 도메인이 칸을 앞에서 N 글자로
 *    자르면 이 test 는 초록인데, 접두사도 부분문자열이라 함의가 그대로 선다. 다음 저자가 이 초록을
 *    결함으로 읽지 않도록 적어 둔다.
 *
 * 접기 표(질의의 사상)는 이 test 가 아니라 형제 `JdbcCandidatePrefilterEqualityTest` 의 26 글자
 * 표본이 잡는다 — 둘을 한 자리에서 재면 어느 쪽이 깨졌는지 문면이 가리지 못한다.
 */
class PrefilterSourceNormalizationTest : PrefilterProbeSupport() {
    /** 심을 코드 포인트 — BMP 전수에서 칸이 담지 못하는 것만 뺀다([EXCLUDED_CODE_POINTS]). */
    private val probedCodePoints: List<Int> = (0x0000..0xFFFF).filterNot { it in EXCLUDED_CODE_POINTS }

    /** 한 칸이 받는 행들 — 덩이마다 한 행이고, 한 행이 그 덩이의 글자 전부를 **가운데**에 담는다. */
    private val probeChunks: List<String> = probedCodePoints.chunked(PROBE_CHUNK, ::probeOf)

    // ── 전제 — 실제 복원·매핑 경로로 꺼낸 도메인 값 ────────────────────────────

    @Test
    fun `칸의 도메인 값은 접힌 칸의 부분문자열이다 — BMP 전 글자를 가운데에 끼워 잰다`() {
        var asserted = 0
        premiseSources.forEachIndexed { sourceIndex, source ->
            probeChunks.forEachIndexed { chunkIndex, probe ->
                val id = seedRawColumn(sourceIndex, chunkIndex, source, probe)
                val domainValues = domainValuesOf(source, id)
                // 한 칸만 채웠으므로 그 칸이 내는 값이 **하나**다 — 0 이면 경로가 값을 잃은 것이고
                // 그것 자체가 전제 밖이다(조용히 건너뛰지 않는다). 실패가 칸·덩이를 대도록 clue
                // 안에서 센다(cr r3 L-2).
                withSeedClue(source, "$chunkIndex") { domainValues shouldHaveSize 1 }
                withClue(source, probe, domainValues.single()) {
                    asciiFold(probe).contains(asciiFold(domainValues.single())) shouldBe true
                }
                asserted++
            }
        }
        // **하한도 아니고 같은 목록에서 뽑은 등식도 아니다**(cr r2 L-2) — 리터럴이라 칸이 줄거나
        // 덩이가 줄면 어긋난다(6 칸 × 16 덩이).
        asserted shouldBe 96
        premiseSources shouldHaveSize 6
        probeChunks shouldHaveSize 16
    }

    /**
     * **제외한 것은 「칸이 담지 못하는 것」뿐이다**(vr H-2′) — 탐침이 생성물이므로 「무엇을 뺐는가」가
     * 단언 대상이다. 수를 리터럴로 적어 제외 목록이 조용히 넓어질 수 없게 한다.
     *
     * - `U+0000` — PostgreSQL `text` 는 영 바이트를 담지 못한다.
     * - `U+D800..U+DFFF` — 짝 없는 서로게이트는 UTF-8 로 **왕복하지 못한다**.
     *
     * 그 사유는 산문이 아니라 아래 형제 test 가 값으로 잰다.
     */
    @Test
    fun `탐침은 BMP 전수에서 둘만 뺀다`() {
        EXCLUDED_CODE_POINTS shouldHaveSize 2_049
        probedCodePoints shouldHaveSize 63_487
        probedCodePoints.first() shouldBe 0x0001
        probedCodePoints.last() shouldBe 0xFFFF
        // 표지 글자도 탐침 안이다 — 표지라는 이유로 빼지 않는다.
        (PROBE_MARKER.code in probedCodePoints) shouldBe true
    }

    /**
     * 제외의 사유 — 그 둘은 **저장 왕복이 글자를 보존하지 못한다**. 거절이냐 조용한 치환이냐를
     * 가리지 않고(둘 다 「담지 못한다」다) 보존 실패만 잰다. 양성 대조가 같은 경로·같은 꼴로
     * 평범한 글자는 왕복한다는 것을 보여, 위 둘이 다른 사유로 깨진 것이 아님을 가른다.
     */
    @Test
    fun `제외한 둘은 저장 왕복이 글자를 보존하지 못한다`() {
        val id = insertBlank("20269002")

        roundTripOfTitle(id, "a\u0000a") shouldNotBe "a\u0000a"
        roundTripOfTitle(id, "a\uD800a") shouldNotBe "a\uD800a"
        // 양성 대조 — 표지 둘 사이에 평범한 글자를 끼운 같은 꼴은 그대로 돌아온다.
        roundTripOfTitle(id, "aba") shouldBe "aba"
    }

    /**
     * **업무구분 코드 칸은 전제 밖이다 — 그래서 어댑터가 가드를 둔다.** 복원이 `CategoryCode.of` →
     * `normalizeCategoryKey`(깎기 + **글자 전수 소문자화**)를 걸어 비-ASCII 대소문자 글자에서
     * 부분문자열이 깨진다. 그 깨짐을 값으로 보이고, 가드가 쓰는 등식(바이트 길이 ≠ 글자 길이)이 그
     * 꼴을 가려내는 것까지 본다. 그 행이 실제로 좁힌 결과에 **남는지**는
     * `JdbcCandidatePrefilterEqualityTest` 가 실 SQL 로 잰다.
     */
    @Test
    fun `업무구분 코드 칸은 순수 ASCII 일 때만 전제가 선다`() {
        val ascii = "  041A  "
        asciiFold(ascii).contains(asciiFold(CategoryCode.of(ascii).value)) shouldBe true
        (ascii.toByteArray(Charsets.UTF_8).size != ascii.length) shouldBe false

        // 켈빈 기호(U+212A) — Java 의 글자 소문자화가 `k` 로 내리고 ASCII 접기는 그대로 둔다.
        // 축어 글자를 쓰지 않는다 — 옮겨 적는 과정에서 ASCII `K` 로 바뀌면 이 test 가 공허해진다.
        val kelvin = "041\u212A"
        CategoryCode.of(kelvin).value shouldBe "041k"
        asciiFold(kelvin).contains(asciiFold(CategoryCode.of(kelvin).value)) shouldBe false
        (kelvin.toByteArray(Charsets.UTF_8).size != kelvin.length) shouldBe true

        // 그리스 대문자도 같은 꼴이다 — 가드가 무는 집합이 켈빈 한 글자가 아니다.
        val greek = "041\u03A3"
        asciiFold(greek).contains(asciiFold(CategoryCode.of(greek).value)) shouldBe false
        (greek.toByteArray(Charsets.UTF_8).size != greek.length) shouldBe true
    }

    /**
     * **대분류 칸은 DB CHECK 가 어휘 넷으로 닫는다** — 전제가 깨질 입력을 저장할 수 없다(cr L-6).
     * 자기충족 탐침으로 항등을 재는 것은 아무것도 보지 못하므로 그 **CHECK 자체**를 잰다. 복원
     * (`BusinessDivision.fromLabel`)이 정확 일치라 저장 꼴 = 도메인 값이고, 어휘가 넓어지는 날 이
     * 단언이 붉어 그 전제가 바뀌었음을 알린다.
     *
     * **「예외가 있었다」로는 재지 못한다**(cr r2 L-3) — 그 UPDATE 가 다른 사유(트리거·권한·문면
     * 오타)로 깨지기 시작하면 이 test 는 CHECK 를 재지 않으면서 초록이다. 그래서 CHECK 위반의
     * SQLState 를 단언하고, 어휘 안 값이 **같은 경로로 들어간다**는 양성 대조를 함께 둔다.
     */
    @Test
    fun `대분류 칸은 어휘 넷 밖을 DB 가 거절한다`() {
        val id = insertBlank("20269001")

        val rejected = runCatching { updateRawColumn(id, "business_division", "물품x") }.exceptionOrNull()
        sqlStateOf(rejected) shouldBe CHECK_VIOLATION
        // 양성 대조 — 어휘 안 값은 같은 경로로 들어간다(위 거절이 경로 자체의 고장이 아니다).
        updateRawColumn(id, "business_division", "물품")

        BusinessDivision.entries.map { it.label } shouldHaveSize 4
    }
}

/** 한 행이 담는 글자 수 — BMP 를 이 크기로 나눠 칸마다 행 열여섯을 심는다. */
private const val PROBE_CHUNK: Int = 0x1000

/** 칸이 담지 못해 제외하는 코드 포인트 — 수와 사유는 전용 test 둘이 든다. */
private val EXCLUDED_CODE_POINTS: Set<Int> = setOf(0x0000) + (0xD800..0xDFFF)
