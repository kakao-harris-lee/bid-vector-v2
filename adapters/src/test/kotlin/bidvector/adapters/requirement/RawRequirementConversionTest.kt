package bidvector.adapters.requirement

import bidvector.procurement.FieldConcept
import bidvector.procurement.RawNoticeObservation
import bidvector.qualification.LmtSno
import bidvector.qualification.RequirementCollection
import bidvector.qualification.RequirementRow
import bidvector.qualification.RequirementSourceField
import io.kotest.assertions.shouldFail
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * **구조화 응답 → 요건 수집**(M17/17I D-4). 이 변환이 요건 표를 채우는 유일한 경로이므로
 * 여기서 접히는 것은 **저장된 요건에 그대로 남는다**.
 *
 * ## 어느 단언이 무엇을 막는가
 *
 * - **슬래시 방향 둘**(`명/코드` vs `코드/명`) — 어느 쪽도 조용히 접지 않는다. 문서 방향은
 *   `Unparsable` 로 **계수**되고, 그 수가 첫 실 run 의 방향 판별이다. 뒤를 이름으로 집는 변형은
 *   「조달청 문서가 맞았다」를 **가정**하는 것이고, 틀렸을 때 **코드를 면허 이름으로** 저장한다.
 * - **두 필드가 한 행에 온 꼴** — `CollectionFailed`(D-4a). 행 단위 `Unparsable` 로 떨어뜨리는
 *   변형은 그룹의 AND 요구를 느슨하게 해 **가짜 `Eligible`** 을 만든다.
 * - **부분 채택 금지** — 레코드 하나가 안 읽히면 그 행 전체가 `Unparsable` 이다.
 * - **성분 구분자 등식** — 변환의 상수와 계약의 `listComponentSeparator` 가 **같은 글자**여야
 *   한다. 갈라지면 허용업종 레코드의 코드 접미가 이름에 섞인다.
 */
class RawRequirementConversionTest {
    /**
     * **이 파일의 `shouldBe` 가 공허하지 않다는 통제군**(cr r2 N-2 · 실측 2026-12-05). kotest 6.2.4 는
     * 「속성 없는 `data object` 를 감싼 data class」 비교에서 하위형 차이를 놓친다(이 slice 가 그래서
     * [shouldEqualValue] 를 쓴다). 이 파일의 꼴은 그 꼴이 **아니다** — 행 하위형 둘이 모두 속성을
     * 가지므로 matcher 가 차이를 본다. 양방향 변이(기대를 `Parsed`↔`Unparsable` 로 바꿔치움)에서 둘 다
     * 붉는 것을 쟀고, 그 사실을 여기 값으로 고정한다. matcher 가 다시 눈을 잃으면 이 통제군이 먼저
     * 붉고, 그때 14 곳을 `==` 꼴로 옮기면 된다.
     */
    @Test
    fun `행 하위형 차이를 matcher 가 본다 — 이 파일의 단언이 공허하지 않다`() {
        val parsed =
            RequirementCollection.Collected(
                listOf(
                    parsedRequirementRow(
                        serialNo = "000001",
                        groupNo = "001",
                        sourceField = RequirementSourceField.LcnsLmtNm,
                        licenseNames = listOf("토목공사업"),
                    ),
                ),
            )
        val unparsable = RequirementCollection.Collected(listOf(RequirementRow.Unparsable(LmtSno("000001"))))

        parsed shouldDifferFromValue unparsable
        shouldFail { parsed shouldBe unparsable }
        shouldFail { unparsable shouldBe parsed }
    }

    @Test
    fun `면허제한명 한 행 — 끝의 코드 접미만 뗀다`() {
        val collection = convert(requirementRow(serialNo = "000001", groupNo = "001", licenseName = "토목공사업/1001"))

        collection shouldBe
            RequirementCollection.Collected(
                listOf(
                    parsedRequirementRow(
                        serialNo = "000001",
                        groupNo = "001",
                        sourceField = RequirementSourceField.LcnsLmtNm,
                        licenseNames = listOf("토목공사업"),
                    ),
                ),
            )
    }

    @Test
    fun `이름 안의 슬래시는 이름의 일부다 — 좁은 이름으로 접지 않는다`() {
        val cell = "해양조사정보업(수로측량업/해도제작업/해양관측업)"
        val collection = convert(requirementRow(serialNo = "000001", groupNo = null, licenseName = cell))

        collection shouldBe
            RequirementCollection.Collected(
                listOf(
                    parsedRequirementRow(
                        serialNo = "000001",
                        groupNo = null,
                        sourceField = RequirementSourceField.LcnsLmtNm,
                        licenseNames = listOf(cell),
                    ),
                ),
            )
    }

    @Test
    fun `문서 방향(코드가 앞)은 뒤를 이름으로 집지 않고 계수된다`() {
        val collection = convert(requirementRow(serialNo = "000002", groupNo = "001", licenseName = "1253/건설폐기물 중간처리업"))

        collection shouldBe RequirementCollection.Collected(listOf(RequirementRow.Unparsable(LmtSno("000002"))))
    }

    @Test
    fun `코드만 온 칸도 이름을 지어내지 않는다`() {
        val collection = convert(requirementRow(serialNo = "000003", groupNo = null, licenseName = "1001"))

        collection shouldBe RequirementCollection.Collected(listOf(RequirementRow.Unparsable(LmtSno("000003"))))
    }

    @Test
    fun `허용업종목록은 레코드마다 이름 하나를 낸다`() {
        val cell = "[건설폐기물 중간처리업/1253],[건설폐기물 수집운반업/1254]"
        val collection = convert(requirementRow(serialNo = "000004", groupNo = "002", permittedIndustries = cell))

        collection shouldBe
            RequirementCollection.Collected(
                listOf(
                    parsedRequirementRow(
                        serialNo = "000004",
                        groupNo = "002",
                        sourceField = RequirementSourceField.PermsnIndstrytyList,
                        licenseNames = listOf("건설폐기물 중간처리업", "건설폐기물 수집운반업"),
                    ),
                ),
            )
    }

    @Test
    fun `대괄호 없는 허용업종 한 값도 그대로 읽는다 — legacy 실측 꼴`() {
        val collection =
            convert(
                requirementRow(serialNo = "000005", groupNo = null, permittedIndustries = "엔지니어링사업(해양)"),
            )

        collection shouldBe
            RequirementCollection.Collected(
                listOf(
                    parsedRequirementRow(
                        serialNo = "000005",
                        groupNo = null,
                        sourceField = RequirementSourceField.PermsnIndstrytyList,
                        licenseNames = listOf("엔지니어링사업(해양)"),
                    ),
                ),
            )
    }

    @Test
    fun `레코드 하나가 안 읽히면 그 행 전체가 Unparsable 이다 — 부분 채택 금지`() {
        val cell = "[건설폐기물 중간처리업/1253],[1254]"
        val collection = convert(requirementRow(serialNo = "000006", groupNo = null, permittedIndustries = cell))

        collection shouldBe RequirementCollection.Collected(listOf(RequirementRow.Unparsable(LmtSno("000006"))))
    }

    @Test
    fun `두 필드가 한 행에 오면 그 공고의 수집은 실패다 — D-4a`() {
        val collection =
            convert(
                requirementRow(
                    serialNo = "000007",
                    groupNo = "001",
                    licenseName = "종합공사업",
                    permittedIndustries = "엔지니어링 협회 회원",
                ),
            )

        collection shouldBe RequirementCollection.CollectionFailed
    }

    @Test
    fun `순번이 없으면 가짜 순번을 지어내지 않고 수집 실패다`() {
        val collection = convert(requirementRow(serialNo = null, groupNo = "001", licenseName = "토목공사업"))

        collection shouldBe RequirementCollection.CollectionFailed
    }

    @Test
    fun `행이 하나라도 실패하면 그 공고가 수집 실패다 — 나머지 행을 절반만 저장하지 않는다`() {
        val collection =
            convert(
                requirementRow(serialNo = "000008", groupNo = "001", licenseName = "토목공사업"),
                requirementRow(serialNo = null, groupNo = "001", licenseName = "건축공사업"),
            )

        collection shouldBe RequirementCollection.CollectionFailed
    }

    @Test
    fun `두 칸이 모두 비면 행 단위 Unparsable 이다`() {
        val collection = convert(requirementRow(serialNo = "000009", groupNo = "001"))

        collection shouldBe RequirementCollection.Collected(listOf(RequirementRow.Unparsable(LmtSno("000009"))))
    }

    @Test
    fun `행이 0 이면 요건 부재다 — 수집 실패와 다른 사유다`() {
        convert() shouldBe RequirementCollection.DataAbsent
    }

    @Test
    fun `같은 순번이 두 그룹에 오면 그 공고의 수집은 실패다 — 표 키에 그 짝을 담을 자리가 없다`() {
        // V13 `notice_requirement_row` 의 PK 는 (공고번호, 차수, serial_no) 다 — 그룹은 키가 아니다.
        // 두 행을 그대로 내면 둘째 insert 가 PK 를 치고 **run 전체가 실패**하며, 재실행도 같은 후보에서
        // 막힌다(마이그레이션 없이 고칠 수 있는 자리가 여기뿐이다 — D-4a 와 같은 결말로 보낸다).
        val collection =
            convert(
                requirementRow(serialNo = "000001", groupNo = "001", licenseName = "토목공사업"),
                requirementRow(serialNo = "000001", groupNo = "002", licenseName = "건축공사업"),
            )

        collection shouldBe RequirementCollection.CollectionFailed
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
    fun `코드와 슬래시 사이의 공백이 방향 판별을 바꾸지 않는다`() {
        // 앞 성분의 공백을 떼지 않으면 `1253 /이름` 의 **코드까지 면허 이름으로** 저장된다 —
        // 첫 실 run 의 대응률이 그만큼 부풀고 비교 키가 다른 면허를 가리킨다.
        convert(requirementRow(serialNo = "000011", groupNo = null, licenseName = "1253 /건설폐기물 중간처리업")) shouldBe
            RequirementCollection.Collected(listOf(RequirementRow.Unparsable(LmtSno("000011"))))

        // 거울 꼴(슬래시 뒤의 공백)은 접미 규칙이 이미 덮는다 — 통제군이다.
        convert(requirementRow(serialNo = "000012", groupNo = null, licenseName = "건설폐기물 중간처리업/ 1253")) shouldBe
            RequirementCollection.Collected(
                listOf(
                    parsedRequirementRow(
                        serialNo = "000012",
                        groupNo = null,
                        sourceField = RequirementSourceField.LcnsLmtNm,
                        licenseNames = listOf("건설폐기물 중간처리업"),
                    ),
                ),
            )
    }

    @Test
    fun `변환의 성분 구분자와 계약의 성분 구분자는 같은 글자다`() {
        // 변환 쪽 상수는 private 이라 **거동으로** 잰다: 계약의 구분자로 코드를 붙인 칸이
        // 이름만 남으면 두 글자가 같다(다르면 코드가 이름에 섞여 단언이 붉는다).
        val contract = REQUIREMENT_CONTRACTS.contractsFor(FieldConcept.PERMITTED_INDUSTRY_LIST).single()
        val separator = requireNotNull(contract.listComponentSeparator) { "허용업종 계약에 성분 구분자가 없다" }
        val cell = "항만설계${separator}7001"
        val collection = convert(requirementRow(serialNo = "000010", groupNo = null, permittedIndustries = cell))

        collection shouldBe
            RequirementCollection.Collected(
                listOf(
                    parsedRequirementRow(
                        serialNo = "000010",
                        groupNo = null,
                        sourceField = RequirementSourceField.PermsnIndstrytyList,
                        licenseNames = listOf("항만설계"),
                    ),
                ),
            )
    }
}

private fun convert(vararg observations: RawNoticeObservation): RequirementCollection =
    toRequirementCollection(observations.toList(), REQUIREMENT_CONTRACTS)
