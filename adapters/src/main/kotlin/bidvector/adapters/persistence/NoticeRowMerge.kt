package bidvector.adapters.persistence

import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeStatus
import bidvector.procurement.mayOverwrite
import bidvector.sharedkernel.Provenance
import java.math.BigDecimal

private fun decodeProvenance(
    kind: String?,
    detail: String?,
): Provenance? = kind?.let { ProvenanceCodec.decode(it, detail) }

/** 유입이 없으면 기존을 지키고, 있으면 [mayOverwrite]가 허용할 때만 새 값을 쓴다(④, §5.1 규율 1). */
private fun overwriteAllowed(
    existingProvenance: Provenance?,
    incomingProvenance: Provenance?,
): Boolean = incomingProvenance != null && mayOverwrite(existingProvenance, incomingProvenance)

private data class BaseAmountRow(
    val won: BigDecimal?,
    val currency: String?,
    val vat: String?,
    val provenance: String?,
    val provenanceDetail: String?,
)

private fun NoticeRow.baseAmountRow() =
    BaseAmountRow(baseAmountWon, baseAmountCurrency, baseAmountVat, baseAmountProvenance, baseAmountProvenanceDetail)

private fun mergeBaseAmount(
    existing: NoticeRow,
    incomingRow: NoticeRow,
    incomingProvenance: Provenance?,
): BaseAmountRow {
    val existingProvenance = decodeProvenance(existing.baseAmountProvenance, existing.baseAmountProvenanceDetail)
    val overwrite = overwriteAllowed(existingProvenance, incomingProvenance)
    return if (overwrite) incomingRow.baseAmountRow() else existing.baseAmountRow()
}

private data class EstimatedAmountRow(
    val won: BigDecimal?,
    val currency: String?,
    val vat: String?,
    val provenance: String?,
    val provenanceDetail: String?,
    val sourceKey: String?,
)

private fun NoticeRow.estimatedAmountRow() =
    EstimatedAmountRow(
        estimatedAmountWon,
        estimatedAmountCurrency,
        estimatedAmountVat,
        estimatedAmountProvenance,
        estimatedAmountProvenanceDetail,
        estimatedAmountSourceKey,
    )

private fun mergeEstimatedAmount(
    existing: NoticeRow,
    incomingRow: NoticeRow,
    incomingProvenance: Provenance?,
): EstimatedAmountRow {
    val existingProvenance =
        decodeProvenance(existing.estimatedAmountProvenance, existing.estimatedAmountProvenanceDetail)
    val overwrite = overwriteAllowed(existingProvenance, incomingProvenance)
    return if (overwrite) incomingRow.estimatedAmountRow() else existing.estimatedAmountRow()
}

private data class AllocatedBudgetRow(
    val won: BigDecimal?,
    val provenance: String?,
    val provenanceDetail: String?,
)

private fun NoticeRow.allocatedBudgetRow() =
    AllocatedBudgetRow(allocatedBudgetWon, allocatedBudgetProvenance, allocatedBudgetProvenanceDetail)

private fun mergeAllocatedBudget(
    existing: NoticeRow,
    incomingRow: NoticeRow,
    incomingProvenance: Provenance?,
): AllocatedBudgetRow {
    val existingProvenance =
        decodeProvenance(existing.allocatedBudgetProvenance, existing.allocatedBudgetProvenanceDetail)
    val overwrite = overwriteAllowed(existingProvenance, incomingProvenance)
    return if (overwrite) incomingRow.allocatedBudgetRow() else existing.allocatedBudgetRow()
}

/**
 * provenance 축이 없는 열의 **존재 가드**(V1 migration KDoc · D-3H-3) — 유입 값이 있으면 쓰고 없으면 기존을 지킨다.
 * 열마다 규칙을 따로 쓰면 새 열 하나가 가드를 빠뜨려도 초록이다(`OPEN-3H-MERGE-GUARD-TESTS`) — 같은 규칙을 두 함수(분류 축·서술 축)와
 * [mergeNoticeRow] 의 낙찰하한율·마감이 받는다. 금액 셋은 권위 계층이라 여기 없다. 분류 축 = 업무구분 코드·라벨 + 6F-9 새 칸 셋.
 *
 * **한계** — 대분류(`businessDivision`)는 공고 목록 관측에서 절대 `null` 이 아니다(오퍼레이션이
 * 정한다). 그래서 이 축에 대해 존재 가드는 사실상 「유입이 항상 이긴다」다: 같은 공고번호·차수가 두 오퍼레이션에 모두
 * 나오면 저장값이 **슬롯 순서**로 정해지고 그 행은 매 실행 `Updated` 로 뒤집힌다(순서 독립·멱등이 아니다).
 * 충돌을 세는 자리도 없다 — D-6F9-1 R1 은 응답 라벨 불일치만 다루고 오퍼레이션 대 오퍼레이션은 다루지 않는다. 오늘은
 * 공고번호가 오퍼레이션 간 배타라는 **전제**에 의존한다(실측은 D-6F9-5 의 SQL). 이 slice 는 병합 의미를 바꾸지 않는다 —
 * 거동은 `NoticeBusinessClassificationPersistenceTest` 가 측정으로 잠갔고 제한은 `checklist.md` 에 등재했다.
 */
private fun NoticeRow.keepingClassificationWhereAbsentIn(incoming: NoticeRow): NoticeRow =
    copy(
        businessCategoryCode = incoming.businessCategoryCode ?: businessCategoryCode,
        businessCategoryLabel = incoming.businessCategoryLabel ?: businessCategoryLabel,
        businessDivision = incoming.businessDivision ?: businessDivision,
        serviceDivision = incoming.serviceDivision ?: serviceDivision,
        mainConstructionType = incoming.mainConstructionType ?: mainConstructionType,
    )

/**
 * 공고 사실 축(M18/18D D-2)의 존재 가드 — 위 [keepingClassificationWhereAbsentIn] 과 **같은 규칙**이고
 * 같은 사유로 한 자리에 모았다(열마다 규칙을 따로 쓰면 새 열 하나가 가드를 빠뜨려도 초록이다).
 *
 * **표지는 존재 가드가 아니라 논리합이다**(D-10) — 「공고 목록 관측으로 쓰인 적이 있다」는 **한 번 서면
 * 내려가지 않는다**. 다른 갈래의 관측이 이 공고를 갱신해도(그 갈래는 사실 다섯을 싣지 않는다) 표지가
 * 거짓으로 되돌아가면 이미 받은 사실이 「아직 모른다」로 읽힌다.
 */
private fun NoticeRow.keepingNoticeFactsWhereAbsentIn(incoming: NoticeRow): NoticeRow =
    copy(
        constructionSiteRegion = incoming.constructionSiteRegion ?: constructionSiteRegion,
        awardMethodName = incoming.awardMethodName ?: awardMethodName,
        briefingAt = incoming.briefingAt ?: briefingAt,
        briefingPlace = incoming.briefingPlace ?: briefingPlace,
        noticeDetailUrl = incoming.noticeDetailUrl ?: noticeDetailUrl,
        factsObserved = incoming.factsObserved || factsObserved,
    )

/** 서술 축(발주기관 넷·공고명)의 존재 가드 — 위 [keepingClassificationWhereAbsentIn] 과 같은 규칙. */
private fun NoticeRow.keepingDescriptionWhereAbsentIn(incoming: NoticeRow): NoticeRow =
    copy(
        demandAgencyCode = incoming.demandAgencyCode ?: demandAgencyCode,
        demandAgencyName = incoming.demandAgencyName ?: demandAgencyName,
        noticeAgencyCode = incoming.noticeAgencyCode ?: noticeAgencyCode,
        noticeAgencyName = incoming.noticeAgencyName ?: noticeAgencyName,
        title = incoming.title ?: title,
    )

/**
 * 권위 계층 merge(④, §5.1 규율 1) — 세 금액 축(base·estimated·allocated)을 각자의 헬퍼로
 * 독립 판단한다(`mergeBaseAmount`·`mergeEstimatedAmount`·`mergeAllocatedBudget`). floor_rate는
 * provenance 축이 없어(V1 migration KDoc) 존재 가드만 받는다 — 유입 값이 있으면 항상 쓴다. 분류·서술 열도 같은 가드다
 * ([keepingClassificationWhereAbsentIn]·[keepingDescriptionWhereAbsentIn]).
 *
 * **[status]는 쓸 상태를 받는다**(M18/18C 수정 라운드 2, cr r2 LOW-e). 상태는 merge 판단의 입력이
 * 아니다 — 유입 행의 상태 칸은 이 함수가 한 번도 읽지 않는다(세 금액 축과 분류·서술만 읽는다). 앞
 * 판은 잠근 행의 값을 싣고 호출부가 `copy` 로 덮었는데, 그러면 **같은 칸을 두 자리가 쓴다**. 받게
 * 하면 쓰는 자리가 하나이고 그 값은 호출부에서 전이 함수가 낸 것이다(문자열을 되읽는 자리가 늘지
 * 않는다 — 호출부가 이미 그 타입을 들고 있다).
 */
internal fun mergeNoticeRow(
    existing: NoticeRow,
    incoming: NoticeCollected,
    status: NoticeStatus,
): NoticeRow {
    val incomingRow = incoming.toNoticeRow(status)
    val base = mergeBaseAmount(existing, incomingRow, incoming.baseAmount?.amount?.provenance)
    val estimated = mergeEstimatedAmount(existing, incomingRow, incoming.estimatedAmount?.amount?.provenance)
    val allocated = mergeAllocatedBudget(existing, incomingRow, incoming.allocatedBudget?.provenance)

    return existing
        .copy(
            status = status.name,
            baseAmountWon = base.won,
            baseAmountCurrency = base.currency,
            baseAmountVat = base.vat,
            baseAmountProvenance = base.provenance,
            baseAmountProvenanceDetail = base.provenanceDetail,
            estimatedAmountWon = estimated.won,
            estimatedAmountCurrency = estimated.currency,
            estimatedAmountVat = estimated.vat,
            estimatedAmountProvenance = estimated.provenance,
            estimatedAmountProvenanceDetail = estimated.provenanceDetail,
            estimatedAmountSourceKey = estimated.sourceKey,
            allocatedBudgetWon = allocated.won,
            allocatedBudgetProvenance = allocated.provenance,
            allocatedBudgetProvenanceDetail = allocated.provenanceDetail,
            floorRateFraction = incomingRow.floorRateFraction ?: existing.floorRateFraction,
            floorRateOriginKind = incomingRow.floorRateOriginKind ?: existing.floorRateOriginKind,
            floorRateOriginDetail = incomingRow.floorRateOriginDetail ?: existing.floorRateOriginDetail,
            deadlineAt = incomingRow.deadlineAt ?: existing.deadlineAt,
        ).keepingClassificationWhereAbsentIn(incomingRow)
        .keepingDescriptionWhereAbsentIn(incomingRow)
        .keepingNoticeFactsWhereAbsentIn(incomingRow)
}
