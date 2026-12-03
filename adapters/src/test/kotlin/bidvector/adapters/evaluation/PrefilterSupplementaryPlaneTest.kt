package bidvector.adapters.evaluation

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * **BMP 밖의 글자도 전제 안인지 본다 — 평면마다 표본 하나**(M17/17B 일괄 정리 · vr M-b 의 싼 처방).
 *
 * 형제 [PrefilterSourceNormalizationTest] 의 탐침은 BMP 전수이고, verifier 가 **BMP 밖을 지우는**
 * 정규화 변이를 보였다 — slice test 는 전부 초록인데 실 DB 에서 행이 빠졌다. 그 구멍을 평면 표본으로
 * 메운다.
 *
 * ## 전수가 아니다 — 표본이고, 그렇게 적는다
 *
 * 보충 평면 열여섯(`U+10000`~`U+10FFFF`)마다 코드 포인트 [SUPPLEMENTARY_SAMPLE] 개를 **고른 간격**
 * 으로 뽑아 한 행에 담는다. 전수(1,048,576 글자)를 심으면 행 하나가 300 만 글자가 되고 평면마다 칸마다
 * 심을 수 없다. 그래서 이 test 가 닫는 것은 「**보충 평면 글자를 건드리는 정규화가 있는가**」이고,
 * 특정 글자 하나의 전수 보장이 아니다.
 *
 * 꼴은 형제와 같다 — 표지 글자 **사이와 양끝**에 글자를 끼우고(`a<c>a<c>…a`), 같은 복원·매핑 경로로
 * 꺼낸 값이 접힌 원문의 부분문자열인지 본다. 보충 글자는 UTF-16 두 단위라 지움의 길이 차가 2 지만
 * 논증은 같다: 길이 차가 `d` 면 시작 자리가 `0..d` 뿐이고, 0 이 아닌 자리는 원문이 **주기적**이어야
 * 성립하는데 표지와 서로 다른 글자가 번갈아 서므로 그렇지 않다.
 *
 * ## 제외
 *
 * [EXCLUDED_PLANES] 는 **비어 있다** — 평면 열여섯 전부에서 저장 왕복이 글자를 보존했다(실측).
 * 깨지는 평면이 생기면 사유와 함께 그 집합에 적고, 아래 리터럴 수가 어긋나 알린다.
 */
class PrefilterSupplementaryPlaneTest : PrefilterProbeSupport() {
    @Test
    fun `보충 평면 글자도 도메인 값이 접힌 칸의 부분문자열이다`() {
        var asserted = 0
        premiseSources.forEachIndexed { sourceIndex, source ->
            SUPPLEMENTARY_PLANES.forEach { plane ->
                val probe = probeOf(sampleOf(plane))
                val id = seedRawColumn(SUPPLEMENTARY_SEED_OFFSET + sourceIndex, plane, source, probe)
                val domainValues = domainValuesOf(source, id)
                withSeedClue(source, "평면 $plane") { domainValues shouldHaveSize 1 }
                withClue(source, probe, domainValues.single()) {
                    asciiFold(probe).contains(asciiFold(domainValues.single())) shouldBe true
                }
                asserted++
            }
        }
        // 리터럴 — 칸이 줄거나 평면이 줄면 어긋난다(6 칸 × 16 평면).
        asserted shouldBe 96
        premiseSources shouldHaveSize 6
        SUPPLEMENTARY_PLANES shouldHaveSize 16
    }

    /** 표본의 모양을 리터럴로 고정한다 — 간격이 바뀌거나 평면이 빠지면 붉는다. */
    @Test
    fun `평면 표본은 간격이 고른 256 글자이고 제외한 평면이 없다`() {
        EXCLUDED_PLANES.shouldBeEmpty()
        SUPPLEMENTARY_SAMPLE shouldBe 256
        sampleOf(1) shouldHaveSize 256
        sampleOf(1).first() shouldBe 0x10000
        sampleOf(16).last() shouldBe 0x10FF00
        // 비-글자(`U+xFFFE`·`U+xFFFF`)는 간격 때문에 표본에 들어오지 않는다.
        SUPPLEMENTARY_PLANES.flatMap { sampleOf(it) }.filter { it and 0xFFFE == 0xFFFE }.shouldBeEmpty()
    }

    private fun sampleOf(plane: Int): List<Int> {
        val base = plane * PLANE_SIZE
        val stride = PLANE_SIZE / SUPPLEMENTARY_SAMPLE
        return (0 until SUPPLEMENTARY_SAMPLE).map { base + it * stride }
    }
}

/** 평면 하나의 코드 포인트 수. */
private const val PLANE_SIZE: Int = 0x10000

/** 평면마다 뽑는 코드 포인트 수 — 전수가 아니라 표본이다(class KDoc). */
private const val SUPPLEMENTARY_SAMPLE: Int = 256

/** 심은 행 번호가 형제 test 와 겹치지 않게 칸 번호를 밀어 준다. */
private const val SUPPLEMENTARY_SEED_OFFSET: Int = 50

/** 제외한 보충 평면 — **없다**(실측). 생기면 사유와 함께 여기 적는다. */
private val EXCLUDED_PLANES: Set<Int> = emptySet()

private val SUPPLEMENTARY_PLANES: List<Int> = (1..16).filterNot { it in EXCLUDED_PLANES }
