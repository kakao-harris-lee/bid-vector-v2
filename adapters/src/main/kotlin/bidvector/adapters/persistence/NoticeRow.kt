package bidvector.adapters.persistence

import bidvector.procurement.NoticeCollected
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
    val demandAgencyCode: String?,
    val demandAgencyName: String?,
    val noticeAgencyCode: String?,
    val noticeAgencyName: String?,
    // D-6F4-9 — 공고명. provenance 컬럼 없음(business_category_*·agency_* 와 같은 축).
    val title: String?,
    // D-6F9-3 — 업무구분 새 칸 셋(V17). 대분류는 문서 열거 라벨 그대로 저장한다. provenance 컬럼 없음(같은 축).
    val businessDivision: String?,
    val serviceDivision: String?,
    val mainConstructionType: String?,
    val deadlineAt: Instant?,
    val revision: Long,
)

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
        demandAgencyCode = getString("demand_agency_code"),
        demandAgencyName = getString("demand_agency_name"),
        noticeAgencyCode = getString("notice_agency_code"),
        noticeAgencyName = getString("notice_agency_name"),
        title = getString("notice_title"),
        businessDivision = getString("business_division"),
        serviceDivision = getString("service_division"),
        mainConstructionType = getString("main_construction_type"),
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
        demandAgencyCode = demandAgency?.code?.value,
        demandAgencyName = demandAgency?.name?.value,
        noticeAgencyCode = noticeAgency?.code?.value,
        noticeAgencyName = noticeAgency?.name?.value,
        title = title?.value,
        businessDivision = businessDivision?.label,
        serviceDivision = serviceDivision?.value,
        mainConstructionType = mainConstructionType?.value,
        deadlineAt = deadlineAt,
        revision = 1L,
    )
