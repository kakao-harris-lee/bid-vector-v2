package bidvector.adapters.requirement

import bidvector.procurement.KONEPS_COLLECTION_POLICY
import bidvector.procurement.KonepsFieldContractRegistry
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceEndpoint
import bidvector.qualification.LicenseAliasTable
import bidvector.qualification.LicenseEligibility
import bidvector.qualification.LicenseJudgement
import bidvector.qualification.LicenseName
import bidvector.qualification.LicenseQualificationPolicyData
import bidvector.qualification.LmtGrpNo
import bidvector.qualification.LmtSno
import bidvector.qualification.OperatorLicenses
import bidvector.qualification.RequirementCollection
import bidvector.qualification.RequirementRow
import bidvector.qualification.RequirementSourceField
import bidvector.sharedkernel.EffectiveFrom
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.PolicyVersion
import bidvector.sharedkernel.Resolution
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import java.time.Instant
import java.time.LocalDate

/**
 * 요건 갈래 test 의 공용 입력 — **한 자리에서만 짓는다**. 변환 test 와 원천 test 가 같은 관측 꼴을
 * 쓰므로 사본을 두면 중복 탐지가 세고, 더 나쁘게는 두 test 가 **서로 다른 응답 꼴**을 믿게 된다.
 */
internal val REQUIREMENT_REFERENCE_DATE: LocalDate = LocalDate.of(2026, 12, 4)

internal val REQUIREMENT_OBSERVED_AT: Instant = Instant.parse("2026-12-04T00:00:00Z")

internal const val REQUIREMENT_NOTICE_NUMBER = "20261201001"

internal const val REQUIREMENT_NOTICE_ROUND = "000"

internal val REQUIREMENT_CONTRACTS: KonepsFieldContractRegistry =
    when (val resolution = KONEPS_COLLECTION_POLICY.resolve(REQUIREMENT_REFERENCE_DATE)) {
        is Resolution.Resolved -> resolution.value.fieldContracts
        is Resolution.NotApplicable -> error("수집 정책이 $REQUIREMENT_REFERENCE_DATE 에 해석되지 않는다: ${resolution.reason}")
    }

internal fun requirementNoticeId(
    number: String = REQUIREMENT_NOTICE_NUMBER,
    round: String = REQUIREMENT_NOTICE_ROUND,
): NoticeId = NoticeId(NoticeNumber.of(number), NoticeRound.of(round))

/**
 * 관측 하나 = license-limit 응답의 한 행. 값이 없는 칸은 **키 자체를 싣지 않는다**(부재 = `null`).
 * 공고 번호·차수를 인자로 받는 이유는 응답이 **다른 공고를 돌려주는 꼴**을 재야 하기 때문이다.
 */
internal fun requirementRow(
    serialNo: String?,
    groupNo: String?,
    licenseName: String? = null,
    permittedIndustries: String? = null,
    mainFields: String? = null,
    noticeNumber: String = REQUIREMENT_NOTICE_NUMBER,
    noticeRound: String = REQUIREMENT_NOTICE_ROUND,
): RawNoticeObservation {
    val fields =
        buildMap {
            put(RawKey("bidNtceNo"), noticeNumber)
            put(RawKey("bidNtceOrd"), noticeRound)
            serialNo?.let { put(RawKey("lmtSno"), it) }
            groupNo?.let { put(RawKey("lmtGrpNo"), it) }
            licenseName?.let { put(RawKey("lcnsLmtNm"), it) }
            permittedIndustries?.let { put(RawKey("permsnIndstrytyList"), it) }
            mainFields?.let { put(RawKey("indstrytyMfrcFldList"), it) }
        }
    return RawNoticeObservation.of(fields, SourceEndpoint.LICENSE_LIMIT_DETAIL, REQUIREMENT_OBSERVED_AT)
}

/**
 * **등식은 Kotlin 이 생성한 `equals` 로 잰다.**
 *
 * 실측(kotest 6.2.4, 2026-12-05): data class 두 값을 matcher 로 비교하면 **중첩된 sealed 필드의
 * 타입 차이를 보지 못한다** — `Answered(Collected(rows=[]))` 와 `Answered(CollectionFailed)` 가
 * 「같다」로 통과했고, 같은 run 의 통제군(`"A" shouldBe "B"`)과 같은 쌍의 **top-level** 비교는 붉었다.
 * 이 slice 의 핵심 주장이 「두 팔의 값이 같다」(기록 전용 shadow)라서 그 비교가 공허하면 주장 자체가
 * 없는 것과 같다 — 그래서 등식·비등식 둘 다 `==` 를 지나고 matcher 는 `Boolean` 만 본다.
 */
internal infix fun <T> T.shouldEqualValue(expected: T) {
    withClue("actual=$this\nexpected=$expected") { (this == expected) shouldBe true }
}

/** [shouldEqualValue] 의 음성 짝 — 비공허 대조가 **실제로** 다른 값을 보는지 잰다. */
internal infix fun <T> T.shouldDifferFromValue(other: T) {
    withClue("둘이 같다 — 비공허 대조가 서지 않는다: $this") { (this == other) shouldBe false }
}

/**
 * 대응한 행 하나의 **기대값** — 변환 test 와 원천 test 가 같은 꼴을 기대하므로 한 자리에서 짓는다
 * (중복 래칫이 그 사본 둘을 셌다 · 한도를 올리지 않고 자리를 합쳤다). 인자를 다 받는 이유는
 * 기대값이 **test 마다 다른 값**이어야 하기 때문이다 — 기본값을 주면 단언이 서로를 베낀다.
 */
internal fun parsedRequirementRow(
    serialNo: String,
    groupNo: String?,
    sourceField: RequirementSourceField,
    licenseNames: List<String>,
): RequirementRow.Parsed =
    RequirementRow.Parsed(
        groupNo = groupNo?.let(::LmtGrpNo),
        serialNo = LmtSno(serialNo),
        sourceField = sourceField,
        licenseNames = licenseNames.map(::LicenseName),
    )

/**
 * 적힌 요건으로 판정을 돌린다 — 별칭 표는 비운다(부르는 test 가 재는 축은 접미 규칙 하나다).
 *
 * 아래 셋은 변환 갈래 test 둘(`RawRequirementConversionTest` · `…ShapeTest`)의 **공용 입구**다.
 * 한 test 파일 바닥이 아니라 이 자리에 사는 이유는 이 파일의 머리 KDoc 과 같다 — 공용 입구가 두
 * 자리로 갈리면 다음에 그 파일을 쪼개거나 지울 때 또 이사한다.
 */
internal fun judgeWith(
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

internal fun convert(vararg observations: RawNoticeObservation): RequirementCollection =
    convertResult(*observations).collection

internal fun convertResult(vararg observations: RawNoticeObservation): RequirementConversion =
    toRequirementConversion(observations.toList(), REQUIREMENT_CONTRACTS)
