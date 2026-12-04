package bidvector.procurement

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * 덮임의 바(M17/17C 수정 r2 · vr F10) — **바는 지원 업종에서만 온다.**
 *
 * 앞 판은 수를 그대로 받는 public 생성자라 소비자가 `RequiredSlots(1)` 로 바를 조용히 내릴 수
 * 있었다(그 한 줄이 「반쪽 수집을 최신이라 말하지 않는다」는 이 slice 의 목적을 지운다). 여기서
 * 잠그는 것 셋: ⓐ 바가 **서로 다른 업종의 수**다 ⓑ 빈 범위는 바를 세우지 못한다 ⓒ 수를 직접
 * 넣는 길이 **타입으로 닫혀** 있다(그 닫힘 자체는 바이트코드 게이트가 잰다 —
 * `CollectionCoverageSurfaceGateTest`, 이 모듈의 test classpath 에는 kotlin-reflect 가 없다).
 */
class RequiredSlotsTest {
    @Test
    fun `바는 서로 다른 업종의 수다`() {
        RequiredSlots.of(listOf(BusinessDivision.CONSTRUCTION, BusinessDivision.SERVICE)).perReferenceDate shouldBe 2
        RequiredSlots.of(setOf(BusinessDivision.SERVICE)).perReferenceDate shouldBe 1
    }

    /** 같은 업종이 두 번 적힌 목록이 와도 슬롯은 늘지 않는다 — 슬롯은 업종마다 하나다. */
    @Test
    fun `같은 업종이 두 번 적혀도 슬롯은 늘지 않는다`() {
        RequiredSlots
            .of(listOf(BusinessDivision.CONSTRUCTION, BusinessDivision.CONSTRUCTION))
            .perReferenceDate shouldBe 1
    }

    @Test
    fun `빈 지원 범위는 바를 세우지 못한다`() {
        shouldThrow<IllegalArgumentException> { RequiredSlots.of(emptyList()) }
    }
}
