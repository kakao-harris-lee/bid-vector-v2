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
 * provenance 축이 없는 열의 **존재 가드**(V1 migration KDoc · D-3H-3) — 유입 값이 있으면 쓰고 없으면 기존을
 * 지킨다. 열마다 규칙을 따로 쓰면 새 열 하나가 가드를 빠뜨려도 초록이다(`OPEN-3H-MERGE-GUARD-TESTS`) —
 * 그래서 **축 넷(분류·기관·서술·공고 사실)을 한 함수**가 받는다. 앞 판은 축마다 함수가 있었고 M18/18D 가
 * 넷째 축을 더하자 파일의 함수 수 한도가 걸렸다 — 규칙이 하나이므로 자리도 하나가 맞다. 금액 셋은 권위
 * 계층이라 여기 없고, 낙찰하한율·마감은 [mergeNoticeRow] 가 같은 규칙으로 받는다.
 *
 * **한계** — 대분류(`businessDivision`)는 공고 목록 관측에서 절대 `null` 이 아니다(오퍼레이션이 정한다).
 * 그래서 그 축에 대해 존재 가드는 사실상 「유입이 항상 이긴다」다: 같은 공고번호·차수가 두 오퍼레이션에
 * 모두 나오면 저장값이 **슬롯 순서**로 정해지고 그 행은 매 실행 `Updated` 로 뒤집힌다(순서 독립·멱등이
 * 아니다). 충돌을 세는 자리도 없다 — 오늘은 공고번호가 오퍼레이션 간 배타라는 **전제**에 의존한다
 * (실측은 D-6F9-5 의 SQL). 거동은 `NoticeBusinessClassificationPersistenceTest` 가 측정으로 잠갔다.
 *
 * **표지만 존재 가드가 아니라 논리합이다**(M18/18D D-10) — 「공고 목록 관측으로 쓰인 적이 있다」는 한 번
 * 서면 내려가지 않는다. 다른 갈래의 관측이 이 공고를 갱신해도(그 갈래는 사실 다섯을 싣지 않는다) 표지가
 * 거짓으로 되돌아가면 이미 받은 사실이 「아직 모른다」로 읽힌다.
 */
private fun NoticeRow.keepingValuesAbsentIn(incoming: NoticeRow): NoticeRow =
    copy(
        businessCategoryCode = incoming.businessCategoryCode ?: businessCategoryCode,
        businessCategoryLabel = incoming.businessCategoryLabel ?: businessCategoryLabel,
        businessDivision = incoming.businessDivision ?: businessDivision,
        serviceDivision = incoming.serviceDivision ?: serviceDivision,
        mainConstructionType = incoming.mainConstructionType ?: mainConstructionType,
        agencies =
            AgencyColumns(
                demandCode = incoming.agencies.demandCode ?: agencies.demandCode,
                demandName = incoming.agencies.demandName ?: agencies.demandName,
                noticeCode = incoming.agencies.noticeCode ?: agencies.noticeCode,
                noticeName = incoming.agencies.noticeName ?: agencies.noticeName,
            ),
        title = incoming.title ?: title,
        facts =
            NoticeFactColumns(
                constructionSiteRegion = incoming.facts.constructionSiteRegion ?: facts.constructionSiteRegion,
                awardMethodName = incoming.facts.awardMethodName ?: facts.awardMethodName,
                briefingAt = incoming.facts.briefingAt ?: facts.briefingAt,
                briefingPlace = incoming.facts.briefingPlace ?: facts.briefingPlace,
                noticeDetailUrl = incoming.facts.noticeDetailUrl ?: facts.noticeDetailUrl,
                observed = incoming.facts.observed || facts.observed,
            ),
    )

/**
 * 권위 계층 merge(④, §5.1 규율 1) — 세 금액 축(base·estimated·allocated)을 각자의 헬퍼로
 * 독립 판단한다(`mergeBaseAmount`·`mergeEstimatedAmount`·`mergeAllocatedBudget`). floor_rate는
 * provenance 축이 없어(V1 migration KDoc) 존재 가드만 받는다 — 유입 값이 있으면 항상 쓴다. 분류·서술 열도 같은 가드다
 * ([keepingValuesAbsentIn]).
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
        ).keepingValuesAbsentIn(incomingRow)
}
