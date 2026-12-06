package bidvector.adapters.evaluationsnapshot

import bidvector.qualification.LmtGrpNo
import bidvector.qualification.RequirementGroupId
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * 어댑터 codec 넷의 **전사(全射)와 왕복**(M17/17D) — DB 어휘와 도메인 값 사이의 변환이다.
 *
 * 왕복만 재면 부족하다: `encode` 가 두 값에 같은 낱말을 내도 그 낱말을 **한쪽으로만** 되읽으면
 * 왕복이 한쪽에서만 깨지고, 그 한쪽을 test 가 고르지 않으면 초록이다. 그래서 요건 그룹은
 * **두 갈래 다**(번호 있는 그룹 · 묶이지 않은 그룹) 재고, 꼴이 아닌 입력은 **거부**를 잰다.
 *
 * 거부가 예외인 이유: 이 경로는 **우리가 적은 행을 되읽는 자리**다. 꼴이 아닌 낱말이 나오면 그것은
 * 사용자 입력이 아니라 **적재와 복원의 어긋남**이고, 그 상태에서 화면에 그럴듯한 값을 내는 것이
 * 조용한 거짓이다(business control flow 가 아니라 불변식 위반이다).
 */
class EvaluationSnapshotCodecTest {
    @Test
    fun `번호 있는 요건 그룹은 접두사 붙은 낱말로 왕복한다`() {
        val group = RequirementGroupId.Numbered(LmtGrpNo("3"))

        val encoded = RequirementGroupCodec.encode(group)

        encoded shouldBe "G3"
        RequirementGroupCodec.decode(encoded) shouldBe group
    }

    @Test
    fun `묶이지 않은 요건 그룹은 자기 낱말로 왕복한다`() {
        val encoded = RequirementGroupCodec.encode(RequirementGroupId.Ungrouped)

        encoded shouldBe "UNGROUPED"
        RequirementGroupCodec.decode(encoded) shouldBe RequirementGroupId.Ungrouped
    }

    /**
     * 그룹 번호에 **접두사를 붙이는 이유** — `LmtGrpNo.value` 는 임의 문자열이라 `"UNGROUPED"` 를
     * 번호로 가진 그룹이 표현 가능하다. 접두사가 없으면 그 그룹과 「묶이지 않음」이 같은 낱말이 되고
     * 복원이 한쪽을 잃는다.
     */
    @Test
    fun `묶이지 않음과 같은 번호를 가진 그룹도 서로 다른 낱말이다`() {
        val collidingGroup = RequirementGroupId.Numbered(LmtGrpNo("UNGROUPED"))

        val encoded = RequirementGroupCodec.encode(collidingGroup)

        encoded shouldBe "GUNGROUPED"
        RequirementGroupCodec.decode(encoded) shouldBe collidingGroup
    }

    @Test
    fun `꼴이 아닌 그룹 낱말은 거부된다`() {
        shouldThrow<IllegalStateException> { RequirementGroupCodec.decode("3") }
    }
}
