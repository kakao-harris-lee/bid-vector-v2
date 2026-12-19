package bidvector.adapters.requirement

import bidvector.qualification.LicenseVerdict
import bidvector.qualification.LmtSno
import bidvector.qualification.RequirementCollection
import bidvector.qualification.RequirementRow
import bidvector.qualification.RequirementSourceField
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test

/**
 * **2026-12-18 실 응답이 보인 꼴을 변환이 받는가**(M19/19A D-1·D-2·D-3·D-5). `RawRequirementConversionTest`
 * 에서 **꼴 축만** 떼어낸 파일이다 — 저쪽은 한 칸에서 이름을 읽는 규칙(슬래시 방향 · 접미 · 레코드
 * 쪼개기)을 재고, 이 파일은 **한 원문 항목이 요건 행 몇 개가 되는가**와 **무엇이 중복인가**를 잰다
 * (분리 사유는 `CleanMigration*Test` 선례와 같다: 500 줄 한도).
 *
 * ## 어느 단언이 무엇을 막는가
 *
 * - **두 칸 공존은 행 둘이다** — 접으면 그 공고가 통째로 비어 남고(앞 판의 `CollectionFailed`),
 *   그 꼴이 공사 공고의 보통 꼴이라 갈래가 아무것도 채우지 못했다.
 * - **두 쪽은 따로 읽는다** — 한쪽을 못 읽었다고 읽은 쪽까지 버리면 그 요건이 그룹의 AND 집합에서
 *   사라져 **「충족」 쪽으로** 틀린다(가장 비싼 방향).
 * - **중복은 원문 항목의 (그룹, 순번)** 이다 — 요건 행에서 재면 두 칸 공존 항목이 자기 행 둘로 충돌을
 *   일으키고, 읽지 못한 행은 그룹을 잃어 다른 그룹의 두 행이 충돌로 보인다.
 * - **주력분야는 행마다 같은 값** — 한 항목에서 나온 행이 서로 다른 값을 실으면 저장이 그 어긋남을
 *   볼 길이 없다(길이만 맞으면 통과한다).
 */
class RawRequirementConversionShapeTest {
    @Test
    fun `두 필드가 한 행에 오면 제한 면허와 허용업종 행 둘로 수집된다 — D-1`() {
        val collection =
            convert(
                requirementRow(
                    serialNo = "000007",
                    groupNo = "001",
                    licenseName = "종합공사업",
                    permittedIndustries = "엔지니어링 협회 회원",
                ),
            )

        collection shouldBe
            RequirementCollection.Collected(
                listOf(
                    parsedRequirementRow(
                        serialNo = "000007",
                        groupNo = "001",
                        sourceField = RequirementSourceField.LcnsLmtNm,
                        licenseNames = listOf("종합공사업"),
                    ),
                    parsedRequirementRow(
                        serialNo = "000007",
                        groupNo = "001",
                        sourceField = RequirementSourceField.PermsnIndstrytyList,
                        licenseNames = listOf("엔지니어링 협회 회원"),
                    ),
                ),
            )
    }

    @Test
    fun `같은 순번이 두 그룹에 오면 함께 수집된다 — D-3`() {
        // V36 부터는 저장 키가 자리 번호라 그룹만 다른 같은 순번을 함께 담는다.
        val collection =
            convert(
                requirementRow(serialNo = "000001", groupNo = "001", licenseName = "토목공사업"),
                requirementRow(serialNo = "000001", groupNo = "002", licenseName = "건축공사업"),
            )

        collection shouldBe
            RequirementCollection.Collected(
                listOf(
                    parsedRequirementRow("000001", "001", RequirementSourceField.LcnsLmtNm, listOf("토목공사업")),
                    parsedRequirementRow("000001", "002", RequirementSourceField.LcnsLmtNm, listOf("건축공사업")),
                ),
            )
    }

    @Test
    fun `순번이 다르면 두 그룹의 행이 함께 수집된다 — 충돌 검출이 넓지 않다`() {
        val collection =
            convert(
                requirementRow(serialNo = "000001", groupNo = "001", licenseName = "토목공사업"),
                requirementRow(serialNo = "000002", groupNo = "002", licenseName = "건축공사업"),
            )

        collection shouldBe
            RequirementCollection.Collected(
                listOf(
                    parsedRequirementRow(
                        serialNo = "000001",
                        groupNo = "001",
                        sourceField = RequirementSourceField.LcnsLmtNm,
                        licenseNames = listOf("토목공사업"),
                    ),
                    parsedRequirementRow(
                        serialNo = "000002",
                        groupNo = "002",
                        sourceField = RequirementSourceField.LcnsLmtNm,
                        licenseNames = listOf("건축공사업"),
                    ),
                ),
            )
    }

    @Test
    fun `두 칸이 같은 면허명을 실어도 행 둘로 수집된다 — D-1`() {
        val collection =
            convert(
                requirementRow(
                    serialNo = "000041",
                    groupNo = "001",
                    licenseName = "토목공사업",
                    permittedIndustries = "토목공사업",
                ),
            )

        collection shouldBe
            RequirementCollection.Collected(
                listOf(
                    parsedRequirementRow("000041", "001", RequirementSourceField.LcnsLmtNm, listOf("토목공사업")),
                    parsedRequirementRow(
                        "000041",
                        "001",
                        RequirementSourceField.PermsnIndstrytyList,
                        listOf("토목공사업"),
                    ),
                ),
            )
    }

    @Test
    fun `그룹 칸이 없는 두 칸 공존은 두 행이 한 그룹으로 접힌다 — D-1`() {
        val collection =
            convert(
                requirementRow(
                    serialNo = "000042",
                    groupNo = null,
                    licenseName = "토목공사업",
                    permittedIndustries = "토목시설물축조업",
                ),
            )

        collection.shouldBeInstanceOf<RequirementCollection.Collected>().rows.map {
            (it as RequirementRow.Parsed).groupNo
        } shouldBe listOf(null, null)
        judgeWith(collection, held = "토목공사업").verdict.shouldBeInstanceOf<LicenseVerdict.Eligible>()
    }

    @Test
    fun `두 칸 공존의 한쪽만 못 읽으면 Parsed 와 Unparsable 이 따로 선다 — D-2`() {
        val collection =
            convert(
                requirementRow(
                    serialNo = "000043",
                    groupNo = "001",
                    licenseName = "토목공사업",
                    permittedIndustries = "1253/건설폐기물 중간처리업",
                ),
            )

        collection shouldBe
            RequirementCollection.Collected(
                listOf(
                    parsedRequirementRow("000043", "001", RequirementSourceField.LcnsLmtNm, listOf("토목공사업")),
                    RequirementRow.Unparsable(LmtSno("000043")),
                ),
            )
    }

    @Test
    fun `같은 그룹과 순번의 원문 항목이 셋이면 수집 실패다 — D-3`() {
        val collection =
            convert(
                requirementRow(serialNo = "000044", groupNo = "001", licenseName = "토목공사업"),
                requirementRow(serialNo = "000044", groupNo = "001", permittedIndustries = "건축공사업"),
                requirementRow(serialNo = "000044", groupNo = "001", licenseName = "전기공사업"),
            )

        collection shouldBe RequirementCollection.CollectionFailed
    }

    @Test
    fun `그룹이 없는 같은 순번 항목 둘도 수집 실패다 — D-3`() {
        val collection =
            convert(
                requirementRow(serialNo = "000045", groupNo = null, licenseName = "토목공사업"),
                requirementRow(serialNo = "000045", groupNo = null, licenseName = "건축공사업"),
            )

        collection shouldBe RequirementCollection.CollectionFailed
    }

    @Test
    fun `주력분야는 원문 항목에서 나온 모든 행에 같은 차례로 실린다 — D-5`() {
        val result =
            convertResult(
                requirementRow(
                    serialNo = "000046",
                    groupNo = "001",
                    licenseName = "토목공사업",
                    permittedIndustries = "토목시설물축조업",
                    mainFields = "[1^조경식재공사]",
                ),
                requirementRow(serialNo = "000047", groupNo = "001", licenseName = "1253/전기공사업"),
            )

        result.mainFields.values shouldBe listOf("[1^조경식재공사]", "[1^조경식재공사]", null)
    }

    @Test
    fun `공백뿐인 주력분야는 부재로 나른다 — D-5`() {
        val result =
            convertResult(
                requirementRow(serialNo = "000048", groupNo = "001", licenseName = "토목공사업", mainFields = " \t "),
            )

        result.mainFields.values shouldBe listOf(null)
    }
}
