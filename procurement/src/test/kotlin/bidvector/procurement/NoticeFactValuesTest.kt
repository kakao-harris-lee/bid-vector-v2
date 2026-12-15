package bidvector.procurement

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * 공고 사실의 **서술 축 값 객체 셋**(M18/18D D-12) — 앞뒤 공백 · 공백뿐인 값 · 길이 상한. 값과 순수
 * 함수만 잰다.
 *
 * **상한이 있는 축은 하나**다(낙찰 방식 — 승인 표 §1.6 의 항목크기). 나머지 둘은 승인 표에 크기가 없어
 * 상한의 근거가 한 창의 실측뿐이므로 두지 않는다(알려진 제한).
 */
class NoticeFactValuesTest {
    @Test
    fun `앞뒤 공백을 걷는다`() {
        ConstructionSiteRegion.of("  서울특별시  ")?.value shouldBe "서울특별시"
        AwardMethodName.of("  적격심사제  ")?.value shouldBe "적격심사제"
        BriefingPlace.of("  현장 사무실  ")?.value shouldBe "현장 사무실"
    }

    /** 「없음」은 센티넬이 아니라 타입으로 닫는다(D-6F8-11 과 같은 관례) — 공백류까지 포함한다. */
    @Test
    fun `공백뿐인 값은 부재다 — 전각 공백과 NBSP 도 같다`() {
        listOf("", " ", "\t", "\n", " ", "　", " 　 ").forEach { blank ->
            ConstructionSiteRegion.of(blank).shouldBeNull()
            AwardMethodName.of(blank).shouldBeNull()
            BriefingPlace.of(blank).shouldBeNull()
        }
    }

    @Test
    fun `낙찰 방식은 문서 항목크기까지 받는다`() {
        val atLimit = "가".repeat(AwardMethodName.MAX_LENGTH)

        AwardMethodName.of(atLimit)?.value shouldBe atLimit
    }

    /**
     * **자르지 않는다**(D-12 · 우회 3). 자르면 운영자가 보는 라벨이 조용히 다른 말이 되고, 그 사실을
     * 아무것도 붉히지 않는다 — 부재로 읽고 수집 마침 줄이 센다(D-16 ⓐ).
     */
    @Test
    fun `낙찰 방식이 상한을 넘으면 자르지 않고 부재다`() {
        AwardMethodName.of("가".repeat(AwardMethodName.MAX_LENGTH + 1)).shouldBeNull()
    }

    /** 상한은 **trim 뒤** 길이로 잰다 — 공백이 상한을 먹지 않는다. */
    @Test
    fun `상한은 앞뒤 공백을 걷은 뒤의 길이로 잰다`() {
        val atLimit = "가".repeat(AwardMethodName.MAX_LENGTH)

        AwardMethodName.of("  $atLimit  ")?.value shouldBe atLimit
    }

    /** 상한이 없는 두 축은 긴 값을 **받는다** — 그 사실을 단언으로 둬 상한이 생기는 날 이 자리가 붉게 한다. */
    @Test
    fun `상한 없는 두 축은 긴 값을 받는다`() {
        val long = "가".repeat(AwardMethodName.MAX_LENGTH + 1)

        ConstructionSiteRegion.of(long)?.value shouldBe long
        BriefingPlace.of(long)?.value shouldBe long
    }
}
