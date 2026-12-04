package bidvector.adapters.requirement

import bidvector.procurement.FieldConcept
import bidvector.procurement.KONEPS_COLLECTION_POLICY
import bidvector.procurement.KonepsFieldContractRegistry
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceEndpoint
import bidvector.qualification.LicenseName
import bidvector.qualification.LmtGrpNo
import bidvector.qualification.LmtSno
import bidvector.qualification.RequirementCollection
import bidvector.qualification.RequirementRow
import bidvector.qualification.RequirementSourceField
import bidvector.sharedkernel.Resolution
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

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
    @Test
    fun `면허제한명 한 행 — 끝의 코드 접미만 뗀다`() {
        val collection = convert(row(serialNo = "000001", groupNo = "001", licenseName = "토목공사업/1001"))

        collection shouldBe
            RequirementCollection.Collected(
                listOf(
                    RequirementRow.Parsed(
                        groupNo = LmtGrpNo("001"),
                        serialNo = LmtSno("000001"),
                        sourceField = RequirementSourceField.LcnsLmtNm,
                        licenseNames = listOf(LicenseName("토목공사업")),
                    ),
                ),
            )
    }

    @Test
    fun `이름 안의 슬래시는 이름의 일부다 — 좁은 이름으로 접지 않는다`() {
        val cell = "해양조사정보업(수로측량업/해도제작업/해양관측업)"
        val collection = convert(row(serialNo = "000001", groupNo = null, licenseName = cell))

        collection shouldBe
            RequirementCollection.Collected(
                listOf(
                    RequirementRow.Parsed(
                        groupNo = null,
                        serialNo = LmtSno("000001"),
                        sourceField = RequirementSourceField.LcnsLmtNm,
                        licenseNames = listOf(LicenseName(cell)),
                    ),
                ),
            )
    }

    @Test
    fun `문서 방향(코드가 앞)은 뒤를 이름으로 집지 않고 계수된다`() {
        val collection = convert(row(serialNo = "000002", groupNo = "001", licenseName = "1253/건설폐기물 중간처리업"))

        collection shouldBe RequirementCollection.Collected(listOf(RequirementRow.Unparsable(LmtSno("000002"))))
    }

    @Test
    fun `코드만 온 칸도 이름을 지어내지 않는다`() {
        val collection = convert(row(serialNo = "000003", groupNo = null, licenseName = "1001"))

        collection shouldBe RequirementCollection.Collected(listOf(RequirementRow.Unparsable(LmtSno("000003"))))
    }

    @Test
    fun `허용업종목록은 레코드마다 이름 하나를 낸다`() {
        val cell = "[건설폐기물 중간처리업/1253],[건설폐기물 수집운반업/1254]"
        val collection = convert(row(serialNo = "000004", groupNo = "002", permittedIndustries = cell))

        collection shouldBe
            RequirementCollection.Collected(
                listOf(
                    RequirementRow.Parsed(
                        groupNo = LmtGrpNo("002"),
                        serialNo = LmtSno("000004"),
                        sourceField = RequirementSourceField.PermsnIndstrytyList,
                        licenseNames = listOf(LicenseName("건설폐기물 중간처리업"), LicenseName("건설폐기물 수집운반업")),
                    ),
                ),
            )
    }

    @Test
    fun `대괄호 없는 허용업종 한 값도 그대로 읽는다 — legacy 실측 꼴`() {
        val collection = convert(row(serialNo = "000005", groupNo = null, permittedIndustries = "엔지니어링사업(해양)"))

        collection shouldBe
            RequirementCollection.Collected(
                listOf(
                    RequirementRow.Parsed(
                        groupNo = null,
                        serialNo = LmtSno("000005"),
                        sourceField = RequirementSourceField.PermsnIndstrytyList,
                        licenseNames = listOf(LicenseName("엔지니어링사업(해양)")),
                    ),
                ),
            )
    }

    @Test
    fun `레코드 하나가 안 읽히면 그 행 전체가 Unparsable 이다 — 부분 채택 금지`() {
        val cell = "[건설폐기물 중간처리업/1253],[1254]"
        val collection = convert(row(serialNo = "000006", groupNo = null, permittedIndustries = cell))

        collection shouldBe RequirementCollection.Collected(listOf(RequirementRow.Unparsable(LmtSno("000006"))))
    }

    @Test
    fun `두 필드가 한 행에 오면 그 공고의 수집은 실패다 — D-4a`() {
        val collection =
            convert(
                row(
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
        val collection = convert(row(serialNo = null, groupNo = "001", licenseName = "토목공사업"))

        collection shouldBe RequirementCollection.CollectionFailed
    }

    @Test
    fun `행이 하나라도 실패하면 그 공고가 수집 실패다 — 나머지 행을 절반만 저장하지 않는다`() {
        val collection =
            convert(
                row(serialNo = "000008", groupNo = "001", licenseName = "토목공사업"),
                row(serialNo = null, groupNo = "001", licenseName = "건축공사업"),
            )

        collection shouldBe RequirementCollection.CollectionFailed
    }

    @Test
    fun `두 칸이 모두 비면 행 단위 Unparsable 이다`() {
        val collection = convert(row(serialNo = "000009", groupNo = "001"))

        collection shouldBe RequirementCollection.Collected(listOf(RequirementRow.Unparsable(LmtSno("000009"))))
    }

    @Test
    fun `행이 0 이면 요건 부재다 — 수집 실패와 다른 사유다`() {
        convert() shouldBe RequirementCollection.DataAbsent
    }

    @Test
    fun `변환의 성분 구분자와 계약의 성분 구분자는 같은 글자다`() {
        // 변환 쪽 상수는 private 이라 **거동으로** 잰다: 계약의 구분자로 코드를 붙인 칸이
        // 이름만 남으면 두 글자가 같다(다르면 코드가 이름에 섞여 단언이 붉는다).
        val separator = CONTRACTS.contractsFor(FieldConcept.PERMITTED_INDUSTRY_LIST).single().listComponentSeparator!!
        val cell = "항만설계${separator}7001"
        val collection = convert(row(serialNo = "000010", groupNo = null, permittedIndustries = cell))

        collection shouldBe
            RequirementCollection.Collected(
                listOf(
                    RequirementRow.Parsed(
                        groupNo = null,
                        serialNo = LmtSno("000010"),
                        sourceField = RequirementSourceField.PermsnIndstrytyList,
                        licenseNames = listOf(LicenseName("항만설계")),
                    ),
                ),
            )
    }
}

private val REFERENCE_DATE: LocalDate = LocalDate.of(2026, 12, 4)
private val OBSERVED_AT: Instant = Instant.parse("2026-12-04T00:00:00Z")

private val CONTRACTS: KonepsFieldContractRegistry =
    when (val resolution = KONEPS_COLLECTION_POLICY.resolve(REFERENCE_DATE)) {
        is Resolution.Resolved -> resolution.value.fieldContracts
        is Resolution.NotApplicable -> error("수집 정책이 $REFERENCE_DATE 에 해석되지 않는다: ${resolution.reason}")
    }

private fun convert(vararg observations: RawNoticeObservation): RequirementCollection =
    toRequirementCollection(observations.toList(), CONTRACTS)

/** 관측 하나 = license-limit 응답의 한 행. 값이 없는 칸은 키 자체를 싣지 않는다(부재 = `null`). */
private fun row(
    serialNo: String?,
    groupNo: String?,
    licenseName: String? = null,
    permittedIndustries: String? = null,
): RawNoticeObservation {
    val fields =
        buildMap {
            put(RawKey("bidNtceNo"), "20261201001")
            put(RawKey("bidNtceOrd"), "000")
            serialNo?.let { put(RawKey("lmtSno"), it) }
            groupNo?.let { put(RawKey("lmtGrpNo"), it) }
            licenseName?.let { put(RawKey("lcnsLmtNm"), it) }
            permittedIndustries?.let { put(RawKey("permsnIndstrytyList"), it) }
        }
    return RawNoticeObservation.of(fields, SourceEndpoint.LICENSE_LIMIT_DETAIL, OBSERVED_AT)
}
