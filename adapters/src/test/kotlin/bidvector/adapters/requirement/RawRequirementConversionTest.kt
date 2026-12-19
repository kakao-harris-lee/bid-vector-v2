package bidvector.adapters.requirement

import bidvector.procurement.FieldConcept
import bidvector.procurement.RawNoticeObservation
import bidvector.qualification.LicenseAliasTable
import bidvector.qualification.LicenseEligibility
import bidvector.qualification.LicenseJudgement
import bidvector.qualification.LicenseName
import bidvector.qualification.LicenseQualificationPolicyData
import bidvector.qualification.LicenseVerdict
import bidvector.qualification.LmtSno
import bidvector.qualification.OperatorLicenses
import bidvector.qualification.RequirementCollection
import bidvector.qualification.RequirementRow
import bidvector.qualification.RequirementSourceField
import bidvector.sharedkernel.EffectiveFrom
import bidvector.sharedkernel.PolicyVersion
import bidvector.sharedkernel.Resolution
import io.kotest.assertions.shouldFail
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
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
 * - **두 필드가 한 행에 온 꼴** — 제한 면허 행과 허용업종 행 둘로 나른다(M19/19A D-1).
 *   한쪽만 읽지 못하면 다른 쪽까지 버리지 않는다(D-2).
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

    /**
     * **원문을 적고 접미 규칙은 비교 키가 한 번 적용한다**(수정 라운드 3 · Codex r2 medium —
     * 주장을 뒤집었다). 앞 판은 이 자리에서 접미를 떼어 저장했고, 커널의 비교 키가 **같은 규칙을 한
     * 번 더** 걸었다. 그 이중 적용이 보이는 꼴은 아래 왕복 test 다.
     */
    @Test
    fun `면허제한명 한 행 — 코드 접미를 단 원문을 적는다`() {
        val collection = convert(requirementRow(serialNo = "000001", groupNo = "001", licenseName = "토목공사업/1001"))

        collection shouldBe
            RequirementCollection.Collected(
                listOf(
                    parsedRequirementRow(
                        serialNo = "000001",
                        groupNo = "001",
                        sourceField = RequirementSourceField.LcnsLmtNm,
                        licenseNames = listOf("토목공사업/1001"),
                    ),
                ),
            )
    }

    /**
     * **접미 제거는 원문에서 판정 키까지 한 번이다**(수정 라운드 3 · Codex r2 medium). 두 번 걸리면
     * 이름의 일부였던 `/2` 가 사라져 **더 짧은 보유 면허**가 그 요구를 충족한 것으로 접힌다 — 그룹
     * 안이 AND 라 가짜 `Eligible` 쪽이고, 6F-5-a 가 「가장 비싼 방향의 오판」으로 닫은 그 방향이다.
     *
     * 이 test 는 **왕복으로** 잰다: 원문을 변환해 적고, 적힌 것으로 판정을 돌려 두 보유 꼴
     * (`SYN/2` · `SYN`)이 **갈리는지** 본다. 두 번 걸리던 앞 판에서는 둘 다 `Eligible` 이었다.
     */
    @Test
    fun `접미 규칙은 한 번만 걸린다 — 더 짧은 보유 면허와 구별된다`() {
        val collection = convert(requirementRow(serialNo = "000020", groupNo = "001", licenseName = "SYN/2/1253"))

        collection shouldBe
            RequirementCollection.Collected(
                listOf(
                    parsedRequirementRow(
                        serialNo = "000020",
                        groupNo = "001",
                        sourceField = RequirementSourceField.LcnsLmtNm,
                        licenseNames = listOf("SYN/2/1253"),
                    ),
                ),
            )
        // **왕복 등식**: 적힌 것과 같은 원문을 보유로 선언하면 키가 같다(충족).
        judgeWith(collection, held = "SYN/2/1253").verdict.shouldBeInstanceOf<LicenseVerdict.Eligible>()
        // **더 짧은 보유는 다르다**: 두 번 걸리던 앞 판에서는 이 보유가 충족으로 접혔다(가짜 Eligible).
        judgeWith(collection, held = "SYN").verdict.shouldBeInstanceOf<LicenseVerdict.Ineligible>()
    }

    /**
     * **비교할 글자가 하나도 없는 이름은 요구가 아니다**(수정 라운드 4 · Codex r3 high).
     * 커널의 비교 키는 구분자·공백을 전부 떼므로 `---` 같은 칸의 키는 **빈 문자열**이다. 빈 키를
     * 요구로 적으면 보유 쪽의 빈 키(예: `()`)와 **같다고** 판정되어 `Eligible` 이 선다 — 요건을
     * 하나도 읽지 못한 공고가 「충족」으로 집계되는 자리이고, 가장 비싼 방향의 오판이다.
     *
     * 그래서 이름을 읽는 자리에서 **커널과 같은 규칙**으로 키가 비는지 보고 `Unparsable` 로
     * 계수한다(`parsedRows` 는 `Parsed` 행만 세므로 늘지 않는다 — 그 수가 첫 실 run 의 신호다).
     */
    @Test
    fun `비교할 글자가 없는 이름은 Unparsable 이다 — 빈 키가 보유 면허를 충족하지 않는다`() {
        val collection = convert(requirementRow(serialNo = "000030", groupNo = "001", licenseName = "---"))

        collection shouldBe RequirementCollection.Collected(listOf(RequirementRow.Unparsable(LmtSno("000030"))))
        // 보유 쪽도 키가 비는 선언이다 — 앞 판은 이 짝에서 `Eligible` 을 냈다(빈 키 == 빈 키).
        judgeWith(collection, held = "()").verdict.shouldBeInstanceOf<LicenseVerdict.Uncertain>()
    }

    /** 통제군 — 같은 자리에서 **글자가 하나라도 남는** 이름은 그대로 요구로 선다. */
    @Test
    fun `구분자 사이에 글자가 있으면 그 이름은 요구로 남는다`() {
        val collection = convert(requirementRow(serialNo = "000031", groupNo = "001", licenseName = "-가-"))

        collection shouldBe
            RequirementCollection.Collected(
                listOf(
                    parsedRequirementRow(
                        serialNo = "000031",
                        groupNo = "001",
                        sourceField = RequirementSourceField.LcnsLmtNm,
                        licenseNames = listOf("-가-"),
                    ),
                ),
            )
        judgeWith(collection, held = "()").verdict.shouldBeInstanceOf<LicenseVerdict.Ineligible>()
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
                        licenseNames = listOf("건설폐기물 중간처리업/1253", "건설폐기물 수집운반업/1254"),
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
                        licenseNames = listOf("건설폐기물 중간처리업/ 1253"),
                    ),
                ),
            )
    }

    /**
     * **가짜 그룹 이름이 OR 분기를 하나 더 열던 자리**(수정 라운드 5 · Codex r4 high) — 값으로 적는다.
     *
     * 그룹 식별자의 JSON 타입을 보지 않던 앞 판에서 `lmtGrpNo` 가 불리언·객체로 오면 그 **텍스트**가
     * 그룹 이름이 됐다. 그룹은 커널에서 **OR** 이라 그 이름이 분기를 하나 더 열고, 그 분기의 요구만
     * 보유하면 **다른 그룹의 요구를 못 채워도** `Eligible` 이 선다(가짜 충족 쪽 — 6F-5-a 가 「가장 비싼
     * 방향」으로 닫은 그 방향이다).
     *
     * 세 열이 그 크기와 **막는 자리**를 함께 적는다. ①②가 같은 값이라는 것이 핵심이다: 판정 쪽에는
     * 가짜 그룹만 골라낼 근거가 없다(그룹 이름은 불투명한 식별자다) — 그래서 막는 자리는 **원문
     * 타입이 보이는 곳**일 수밖에 없고, 지금 그 자리가 이 꼴을 떨어뜨린다
     * (`KonepsLicenseLimitDocumentSourceTest` 의 「제한그룹번호가 JSON 불리언이면…」).
     */
    @Test
    fun `그룹이 둘이면 한 쪽 충족으로 Eligible 이다 — 가짜 그룹 이름의 크기`() {
        // ① 받았을 때 — 가짜 이름이 둘째 그룹이 되어 보유한 쪽 하나로 충족이 선다.
        judgeWith(
            convert(
                requirementRow(serialNo = "000021", groupNo = "false", licenseName = "토목공사업"),
                requirementRow(serialNo = "000022", groupNo = "002", licenseName = "건축공사업"),
            ),
            held = "토목공사업",
        ).verdict.shouldBeInstanceOf<LicenseVerdict.Eligible>()

        // ② 통제군 — 두 그룹이 **정상 이름**이어도 값이 같다(OR 이라서다, 가짜라서가 아니다).
        judgeWith(
            convert(
                requirementRow(serialNo = "000021", groupNo = "001", licenseName = "토목공사업"),
                requirementRow(serialNo = "000022", groupNo = "002", licenseName = "건축공사업"),
            ),
            held = "토목공사업",
        ).verdict.shouldBeInstanceOf<LicenseVerdict.Eligible>()

        // ③ 통제군 둘 — **같은 그룹** 안의 두 요구는 AND 다(같은 보유로 충족되지 않는다). 이 열이
        //    없으면 ①②의 `Eligible` 이 「무엇이든 충족」으로도 설 수 있다.
        judgeWith(
            convert(
                requirementRow(serialNo = "000021", groupNo = "001", licenseName = "토목공사업"),
                requirementRow(serialNo = "000022", groupNo = "001", licenseName = "건축공사업"),
            ),
            held = "토목공사업",
        ).verdict.shouldBeInstanceOf<LicenseVerdict.Ineligible>()
    }

    /**
     * **재는 자리를 옮겼다**(수정 라운드 3 · Codex r2 medium). 앞 판은 「계약의 구분자로 코드를 붙인
     * 칸이 **이름만** 남는가」로 쟀는데, 이제 변환은 **원문을 적으므로** 저장된 이름으로는 두 글자가
     * 같은지 볼 수 없다. 같은 상수를 보는 다른 거동이 **방향 판별**이다: 구분자가 갈리면 코드가 앞에
     * 온 칸의 앞 성분을 끊지 못해 그 칸이 `Unparsable` 이 아니라 **이름으로** 적힌다.
     */
    @Test
    fun `변환의 성분 구분자와 계약의 성분 구분자는 같은 글자다`() {
        val contract = REQUIREMENT_CONTRACTS.contractsFor(FieldConcept.PERMITTED_INDUSTRY_LIST).single()
        val separator = requireNotNull(contract.listComponentSeparator) { "허용업종 계약에 성분 구분자가 없다" }
        val codeFirst = "7001${separator}항만설계"
        val nameFirst = "항만설계${separator}7001"

        // 코드가 앞이면 이름을 지어내지 않는다 — 구분자가 갈리면 이 단언이 붉는다(이름으로 적힌다).
        convert(requirementRow(serialNo = "000010", groupNo = null, permittedIndustries = codeFirst)) shouldBe
            RequirementCollection.Collected(listOf(RequirementRow.Unparsable(LmtSno("000010"))))
        // 통제군 — 같은 구분자의 거울 꼴은 이름으로 적힌다(위 단언이 「전부 Unparsable」이 아니다).
        convert(requirementRow(serialNo = "000010", groupNo = null, permittedIndustries = nameFirst)) shouldBe
            RequirementCollection.Collected(
                listOf(
                    parsedRequirementRow(
                        serialNo = "000010",
                        groupNo = null,
                        sourceField = RequirementSourceField.PermsnIndstrytyList,
                        licenseNames = listOf(nameFirst),
                    ),
                ),
            )
    }
}

/** 적힌 요건으로 판정을 돌린다 — 별칭 표는 비운다(이 test 가 재는 축은 접미 규칙 하나다). */
private fun judgeWith(
    collection: RequirementCollection,
    held: String,
): LicenseJudgement =
    LicenseEligibility.judge(
        collection,
        OperatorLicenses.Declared(listOf(LicenseName(held))),
        Resolution.Resolved(
            LicenseQualificationPolicyData(LicenseAliasTable(emptyList()), emptyList()),
            PolicyVersion(EffectiveFrom.Initial, "17i-접미-왕복"),
        ),
    )

private fun convert(vararg observations: RawNoticeObservation): RequirementCollection =
    convertResult(*observations).collection

private fun convertResult(vararg observations: RawNoticeObservation): RequirementConversion =
    toRequirementConversion(observations.toList(), REQUIREMENT_CONTRACTS)
