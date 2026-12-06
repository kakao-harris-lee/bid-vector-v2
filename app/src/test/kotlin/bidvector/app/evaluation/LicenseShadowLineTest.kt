package bidvector.app.evaluation

import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.qualification.LicenseName
import bidvector.qualification.LicenseVerdict
import bidvector.qualification.LmtGrpNo
import bidvector.qualification.RequirementGroupId
import bidvector.sharedkernel.NoticeRound
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test

/**
 * 가려진 면허 판정의 기록 줄과 그 **상한**(M17/17I — cr r1 medium).
 *
 * 상한이 거동이 되는 자리가 둘이다: ① 앞쪽 갈림은 줄로 남는다(꼴을 읽는 표본) ② 그 뒤는
 * **침묵이 아니라 누계**다 — 침묵은 「갈림이 멈췄다」와 구별되지 않는다. 그래서 세 점(상한 직전 ·
 * 직후 · 다음 배수)을 **값으로** 잰다. 배선의 lambda 는 세는 일만 하므로 이 셋이 곧 그 거동이다.
 */
class LicenseShadowLineTest {
    @Test
    fun `상한까지의 갈림은 줄로 남는다`() {
        licenseShadowLineFor(1, noticeId(), verdict()) shouldBe licenseShadowLine(noticeId(), verdict())
        licenseShadowLineFor(LICENSE_SHADOW_LINE_CAP.toLong(), noticeId(), verdict()) shouldBe
            licenseShadowLine(noticeId(), verdict())
    }

    @Test
    fun `상한을 넘으면 줄을 내지 않는다`() {
        licenseShadowLineFor(LICENSE_SHADOW_LINE_CAP + 1L, noticeId(), verdict()) shouldBe null
        licenseShadowLineFor(LICENSE_SHADOW_LINE_CAP * 2L - 1, noticeId(), verdict()) shouldBe null
    }

    @Test
    fun `상한의 배수마다 누계 한 줄이 나간다 — 침묵이 아니다`() {
        licenseShadowLineFor(LICENSE_SHADOW_LINE_CAP * 2L, noticeId(), verdict()) shouldBe
            licenseShadowSuppressedLine(LICENSE_SHADOW_LINE_CAP * 2L)

        val total = LICENSE_SHADOW_LINE_CAP * 2L
        licenseShadowSuppressedLine(total) shouldContain "diverged=$total"
    }

    @Test
    fun `기록 줄은 공고와 판정 토큰만 싣는다`() {
        val line = licenseShadowLine(noticeId(), verdict())

        line shouldContain "notice=20261201001-000"
        line shouldContain "verdict=INELIGIBLE"
        // 미달 면허 이름은 판정 값이 나르지만 줄에는 싣지 않는다(토큰 하나다 — `toString()` 금지).
        line shouldNotContain REQUIRED_LICENSE
    }

    /**
     * **기록 실패 줄은 사실 하나만 싣는다**(cr r2 N-3) — 값·계정·공고도, 예외 메시지도, **타입
     * 이름도** 없다. 타입을 읽는 일이 리플렉션이고 app 모듈의 census 게이트가 그 쌍을 전수 열거한다
     * (실측: 타입을 싣던 앞 판에서 `CollectionArchitectureGateTest` 가 붉었다).
     */
    @Test
    fun `기록 실패 줄은 사실 하나만 싣는다`() {
        LICENSE_SHADOW_RECORD_FAILED_LINE shouldBe "license-shadow record failed"
    }
}

private const val REQUIRED_LICENSE = "건축공사업"

private fun noticeId(): NoticeId = NoticeId(NoticeNumber.of("20261201001"), NoticeRound.of("000"))

/**
 * **이 자리에서는 판정을 손으로 짓는다** — 자매 어댑터 test 의 규율(커널이 낸 값만 쓴다)과 다른
 * 이유: 여기서 재는 것은 커널의 의미가 아니라 **줄의 꼴**이고, 꼴 전수는 토큰 함수의 소진 `when`
 * 이 컴파일로 든다(판정 꼴이 늘면 그 자리가 붉는다). 커널을 부르면 정책 해석이 이 모듈 test 에
 * 들어오고, 그것은 이 줄과 무관한 전제다.
 */
private fun verdict(): LicenseVerdict =
    LicenseVerdict.Ineligible(
        missingByGroup = mapOf(RequirementGroupId.Numbered(LmtGrpNo("001")) to setOf(LicenseName(REQUIRED_LICENSE))),
    )
