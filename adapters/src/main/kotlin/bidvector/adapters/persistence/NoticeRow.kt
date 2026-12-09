package bidvector.adapters.persistence

import bidvector.procurement.AllowedNoticeUrlHosts
import bidvector.procurement.AwardMethodName
import bidvector.procurement.BriefingPlace
import bidvector.procurement.ConstructionSiteRegion
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeDetailUrl
import bidvector.procurement.NoticeFacts
import bidvector.procurement.NoticeFactsObservation
import bidvector.procurement.NoticeStatus
import bidvector.sharedkernel.Money
import bidvector.sharedkernel.export
import java.math.BigDecimal
import java.sql.ResultSet
import java.time.Instant

/** `notice` 행 하나의 원시 컬럼 값 — Kotlin 규칙(정책 값 X, 저장 표현)이 이 형태로 merge를 잰다. */
internal data class NoticeRow(
    val status: String,
    val businessCategoryCode: String?,
    val businessCategoryLabel: String?,
    val baseAmountWon: BigDecimal?,
    val baseAmountCurrency: String?,
    val baseAmountVat: String?,
    val baseAmountProvenance: String?,
    val baseAmountProvenanceDetail: String?,
    val estimatedAmountWon: BigDecimal?,
    val estimatedAmountCurrency: String?,
    val estimatedAmountVat: String?,
    val estimatedAmountProvenance: String?,
    val estimatedAmountProvenanceDetail: String?,
    val estimatedAmountSourceKey: String?,
    val allocatedBudgetWon: BigDecimal?,
    val allocatedBudgetProvenance: String?,
    val allocatedBudgetProvenanceDetail: String?,
    val floorRateFraction: BigDecimal?,
    val floorRateOriginKind: String?,
    val floorRateOriginDetail: String?,
    // D-3H-4 — 발주기관 넷. provenance 컬럼 없음(business_category_* 와 같은 축).
    val agencies: AgencyColumns,
    // D-6F4-9 — 공고명. provenance 컬럼 없음(business_category_*·agency_* 와 같은 축).
    val title: String?,
    // D-6F9-3 — 업무구분 새 칸 셋(V17). 대분류는 문서 열거 라벨 그대로 저장한다. provenance 컬럼 없음(같은 축).
    val businessDivision: String?,
    val serviceDivision: String?,
    val mainConstructionType: String?,
    // M18/18D D-2 · D-10 — 공고 사실 다섯 + 관측 표지(V34). provenance 컬럼 없음(서술 축과 같다).
    // 주소는 **행에서는 문자열**이다 — 타입의 불변식은 복원이 다시 세운다(`reconstructNotice` 가 같은 네
    // 축을 지난다, D-13). 여기서 `NoticeDetailUrl` 을 들면 「저장된 것은 이미 검증됐다」가 되어 그 축이
    // 사라진다.
    val facts: NoticeFactColumns,
    val deadlineAt: Instant?,
    val revision: Long,
)

/**
 * 발주기관 넷의 열 묶음(D-3H-4) — **축 하나가 멤버 하나**다. 묶는 이유는 [NoticeRow] 의 멤버 한도다
 * (크기 게이트 `limit.type.members`): 35 열을 평탄하게 들면 그 한도를 넘고, 열이 늘 때마다 한도가
 * 다시 걸린다. 축으로 묶으면 열이 늘어도 멤버 수가 축 수를 따라간다.
 */
internal data class AgencyColumns(
    val demandCode: String?,
    val demandName: String?,
    val noticeCode: String?,
    val noticeName: String?,
) {
    /** 존재 가드 — 유입 값이 있으면 쓰고 없으면 기존을 지킨다. **묶음이 자기 병합을 안다**(분기가 그 타입 곁에 선다). */
    fun keepingAbsentIn(incoming: AgencyColumns): AgencyColumns =
        AgencyColumns(
            demandCode = incoming.demandCode ?: demandCode,
            demandName = incoming.demandName ?: demandName,
            noticeCode = incoming.noticeCode ?: noticeCode,
            noticeName = incoming.noticeName ?: noticeName,
        )
}

/**
 * 공고 사실 다섯 + 관측 표지의 열 묶음(M18/18D D-2 · D-10) — [AgencyColumns] 와 같은 사유로 묶는다.
 *
 * 주소는 **문자열**이다 — 여기서 [bidvector.procurement.NoticeDetailUrl] 을 들면 「저장된 것은 이미
 * 검증됐다」가 되어 복원의 네 축이 사라진다(D-13).
 */
internal data class NoticeFactColumns(
    val constructionSiteRegion: String?,
    val awardMethodName: String?,
    val briefingAt: Instant?,
    val briefingPlace: String?,
    val noticeDetailUrl: String?,
    val observed: Boolean,
) {
    /**
     * 열 묶음 → 도메인 묶음(M18/18D). **주소는 같은 네 축을 다시 지난다**(D-13) — 축을 못 지난 값은
     * **부재**로 읽고 던지지 않는다(그 행의 다른 사실은 멀쩡하다). 복원이 이 타입 곁에 있는 이유는
     * 병합과 같다: 열을 아는 자리가 하나다.
     * **서술 축 셋의 조용한 부재는 도달 불가다** — 그 열의 CHECK 가 공백뿐인 값을 막으므로 손으로 심는
     * 길 말고는 닿지 않는다. 형제 축처럼 던지게 바꾸지 않는다: 닿는 날에도 그 **칸만** 부재가 되고 그 행의
     * 다른 사실은 산다(주소는 조용한 부재가 설계다 — D-13).
     */
    fun restored(allowedUrlHosts: AllowedNoticeUrlHosts): NoticeFacts =
        NoticeFacts(
            constructionSiteRegion = constructionSiteRegion?.let(ConstructionSiteRegion::of),
            awardMethodName = awardMethodName?.let(AwardMethodName::of),
            briefingAt = briefingAt,
            briefingPlace = briefingPlace?.let(BriefingPlace::of),
            noticeDetailUrl = noticeDetailUrl?.let { NoticeDetailUrl.restore(it, allowedUrlHosts) },
            observation = if (observed) NoticeFactsObservation.OBSERVED else NoticeFactsObservation.NOT_OBSERVED,
        )

    /**
     * 존재 가드 — 다섯 칸은 유입이 있으면 쓰고 없으면 기존을 지킨다. **표지만 논리합이다**(M18/18D D-10):
     * 「공고 목록 관측으로 쓰인 적이 있다」는 한 번 서면 내려가지 않는다 — 다른 갈래의 관측이 이 공고를
     * 갱신해도(그 갈래는 사실 다섯을 싣지 않는다) 표지가 거짓으로 되돌아가면 이미 받은 사실이 「아직
     * 모른다」로 읽힌다.
     */
    fun keepingAbsentIn(incoming: NoticeFactColumns): NoticeFactColumns =
        NoticeFactColumns(
            constructionSiteRegion = incoming.constructionSiteRegion ?: constructionSiteRegion,
            awardMethodName = incoming.awardMethodName ?: awardMethodName,
            briefingAt = incoming.briefingAt ?: briefingAt,
            briefingPlace = incoming.briefingPlace ?: briefingPlace,
            noticeDetailUrl = incoming.noticeDetailUrl ?: noticeDetailUrl,
            observed = incoming.observed || observed,
        )
}

internal fun ResultSet.toNoticeRow(): NoticeRow =
    NoticeRow(
        status = getString("status"),
        businessCategoryCode = getString("business_category_code"),
        businessCategoryLabel = getString("business_category_label"),
        baseAmountWon = getBigDecimal("base_amount_won"),
        baseAmountCurrency = getString("base_amount_currency"),
        baseAmountVat = getString("base_amount_vat"),
        baseAmountProvenance = getString("base_amount_provenance"),
        baseAmountProvenanceDetail = getString("base_amount_provenance_detail"),
        estimatedAmountWon = getBigDecimal("estimated_amount_won"),
        estimatedAmountCurrency = getString("estimated_amount_currency"),
        estimatedAmountVat = getString("estimated_amount_vat"),
        estimatedAmountProvenance = getString("estimated_amount_provenance"),
        estimatedAmountProvenanceDetail = getString("estimated_amount_provenance_detail"),
        estimatedAmountSourceKey = getString("estimated_amount_source_key"),
        allocatedBudgetWon = getBigDecimal("allocated_budget_won"),
        allocatedBudgetProvenance = getString("allocated_budget_provenance"),
        allocatedBudgetProvenanceDetail = getString("allocated_budget_provenance_detail"),
        floorRateFraction = getBigDecimal("floor_rate_fraction"),
        floorRateOriginKind = getString("floor_rate_origin_kind"),
        floorRateOriginDetail = getString("floor_rate_origin_detail"),
        agencies =
            AgencyColumns(
                demandCode = getString("demand_agency_code"),
                demandName = getString("demand_agency_name"),
                noticeCode = getString("notice_agency_code"),
                noticeName = getString("notice_agency_name"),
            ),
        title = getString("notice_title"),
        businessDivision = getString("business_division"),
        serviceDivision = getString("service_division"),
        mainConstructionType = getString("main_construction_type"),
        facts =
            NoticeFactColumns(
                constructionSiteRegion = getString("construction_site_region"),
                awardMethodName = getString("award_method_name"),
                briefingAt = getTimestamp("briefing_at")?.toInstant(),
                briefingPlace = getString("briefing_place"),
                noticeDetailUrl = getString("notice_detail_url"),
                observed = getBoolean("notice_facts_observed"),
            ),
        deadlineAt = getTimestamp("deadline_at")?.toInstant(),
        revision = getLong("revision"),
    )

/** `shared-kernel`이 `won`을 `internal`로 닫아 다른 모듈은 export 경로로만 값을 읽는다(`Money.export()`). */
private fun Money.exportWon(): Long = this.export().won

/**
 * [NoticeCollected]를 신규 행 형태로 편다 — `Sql.INSERT_NOTICE`의 열 순서와 맞춘다.
 *
 * **[status]에 기본값을 두지 않는다**(M18/18C 수정 라운드 1, cr r1 LOW-3). 앞 판은 여기서
 * `NoticeStatus.Open`을 리터럴로 싣고 호출부 둘이 그 칸을 덮거나 쓰지 않았다 — 거동은 옳았지만
 * 도메인의 진입 상태가 바뀌는 날 이 줄이 조용히 그것과 어긋나고, 그 어긋남을 아무것도 붉히지
 * 않는다. 받게 하면 호출부가 **전이 함수가 낸 값**을 싣는다.
 *
 * **타입은 도메인의 상태다**(cr r2 LOW-e). `String` 으로 받으면 다음 호출부가 리터럴을 넘기는 것을
 * 컴파일러가 막지 못해 LOW-3 이 모은 출처가 다시 갈린다. 행의 칸은 `String` 그대로이고 변환은 이
 * 함수 안에서 한 번 일어난다.
 */
internal fun NoticeCollected.toNoticeRow(status: NoticeStatus): NoticeRow =
    NoticeRow(
        status = status.name,
        businessCategoryCode = businessCategory?.code?.value,
        businessCategoryLabel = businessCategory?.label?.value,
        baseAmountWon = baseAmount?.amount?.let { BigDecimal.valueOf(it.exportWon()) },
        baseAmountCurrency = baseAmount?.amount?.currency?.name,
        baseAmountVat = baseAmount?.amount?.vatTreatment?.name,
        baseAmountProvenance = baseAmount?.amount?.provenance?.let { ProvenanceCodec.kindOf(it).name },
        baseAmountProvenanceDetail = baseAmount?.amount?.provenance?.let(ProvenanceCodec::detailOf),
        estimatedAmountWon = estimatedAmount?.amount?.let { BigDecimal.valueOf(it.exportWon()) },
        estimatedAmountCurrency = estimatedAmount?.amount?.currency?.name,
        estimatedAmountVat = estimatedAmount?.amount?.vatTreatment?.name,
        estimatedAmountProvenance = estimatedAmount?.amount?.provenance?.let { ProvenanceCodec.kindOf(it).name },
        estimatedAmountProvenanceDetail = estimatedAmount?.amount?.provenance?.let(ProvenanceCodec::detailOf),
        estimatedAmountSourceKey = estimatedAmount?.sourceKey?.name,
        allocatedBudgetWon = allocatedBudget?.let { BigDecimal.valueOf(it.exportWon()) },
        allocatedBudgetProvenance = allocatedBudget?.provenance?.let { ProvenanceCodec.kindOf(it).name },
        allocatedBudgetProvenanceDetail = allocatedBudget?.provenance?.let(ProvenanceCodec::detailOf),
        floorRateFraction = floorRate?.rate?.fraction,
        floorRateOriginKind = floorRate?.origin?.let(FloorRateOriginCodec::kindOf),
        floorRateOriginDetail = floorRate?.origin?.let(FloorRateOriginCodec::detailOf),
        agencies =
            AgencyColumns(
                demandCode = demandAgency?.code?.value,
                demandName = demandAgency?.name?.value,
                noticeCode = noticeAgency?.code?.value,
                noticeName = noticeAgency?.name?.value,
            ),
        title = title?.value,
        businessDivision = businessDivision?.label,
        serviceDivision = serviceDivision?.value,
        mainConstructionType = mainConstructionType?.value,
        facts =
            NoticeFactColumns(
                constructionSiteRegion = facts.constructionSiteRegion?.value,
                awardMethodName = facts.awardMethodName?.value,
                briefingAt = facts.briefingAt,
                briefingPlace = facts.briefingPlace?.value,
                noticeDetailUrl = facts.noticeDetailUrl?.value,
                // 표지는 **관측 갈래가 정한다**(D-10) — 어댑터가 불리언 리터럴을 적지 않는다.
                observed = facts.observation == NoticeFactsObservation.OBSERVED,
            ),
        deadlineAt = deadlineAt,
        revision = 1L,
    )
