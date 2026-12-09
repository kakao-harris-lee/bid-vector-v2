package bidvector.adapters.persistence

import bidvector.procurement.Agency
import bidvector.procurement.AgencyCode
import bidvector.procurement.AgencyName
import bidvector.procurement.AllowedNoticeUrlHosts
import bidvector.procurement.AwardMethodName
import bidvector.procurement.BriefingPlace
import bidvector.procurement.BusinessCategory
import bidvector.procurement.BusinessDivision
import bidvector.procurement.CategoryCode
import bidvector.procurement.CategoryLabel
import bidvector.procurement.ConstructionSiteRegion
import bidvector.procurement.MainConstructionType
import bidvector.procurement.Notice
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeDetailUrl
import bidvector.procurement.NoticeEvent
import bidvector.procurement.NoticeFacts
import bidvector.procurement.NoticeFactsObservation
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeStatus
import bidvector.procurement.NoticeTitle
import bidvector.procurement.NoticeTransitionOutcome
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.ResolvedBaseAmount
import bidvector.procurement.ResolvedEstimatedAmount
import bidvector.procurement.ServiceDivision
import bidvector.procurement.SourceEndpoint
import bidvector.sharedkernel.AllocatedBudget
import bidvector.sharedkernel.BaseAmount
import bidvector.sharedkernel.Currency
import bidvector.sharedkernel.EstimatedAmount
import bidvector.sharedkernel.FloorRate
import bidvector.sharedkernel.Provenance
import bidvector.sharedkernel.Rate
import bidvector.sharedkernel.VatTreatment
import java.time.Instant

/**
 * `Open`에서 각 종단(또는 중간) 상태로 가는 고정 경로 — [NoticeStatus] 전이표(`Canonicalize.kt`)와
 * 같은 표.
 *
 * 이 표를 `Map<NoticeStatus, List<NoticeEvent>>`로
 * 두고 [applyStatusPath]가 `Map.getValue`(표에 없으면 `NoSuchElementException`)로 읽으면,
 * 항목 하나를 실수로 지워도(예: `Cancelled`) **컴파일은 그대로 성공한다** — 런타임에
 * 그 상태를 실제로 만나야만 예외가 드러난다. `when`으로 두면 [NoticeStatus]에 새 값이
 * 추가되거나 이 함수의 분기가 하나
 * 빠지면 **컴파일 자체가 실패한다**(Kotlin의 exhaustive `when` — sealed/enum 소진 검사) —
 * 런타임 예외보다 훨씬 이른 지점에서, 그리고 무조건 잡히는 형태로 같은 결손을 막는다
 * (「회귀 구조적 방지」, CLAUDE.md).
 */
private fun eventPathFor(status: NoticeStatus): List<NoticeEvent> =
    when (status) {
        NoticeStatus.Open -> emptyList()
        NoticeStatus.Renoticed -> listOf(NoticeEvent.RenoticeObserved)
        NoticeStatus.Closed -> listOf(NoticeEvent.DeadlineReached)
        NoticeStatus.Awarded -> listOf(NoticeEvent.DeadlineReached, NoticeEvent.AwardObserved)
        NoticeStatus.Failed -> listOf(NoticeEvent.DeadlineReached, NoticeEvent.FailureObserved)
        NoticeStatus.Cancelled -> listOf(NoticeEvent.CancellationObserved)
    }

/**
 * D-4B8-4 — 복원 경로도 [CategoryCode.of]로 정규화한다(관용). 정규화 전에 저장된 기존 행은
 * 도메인 객체로는 복원되지만 조회 SQL(정확 일치, `business_category_code = ?`)에서는 빠진다
 * — `OPEN-4B8-CATEGORY-BACKFILL`(운영 데이터 없음, M6).
 */
private fun businessCategoryOf(row: NoticeRow): BusinessCategory? {
    val code = row.businessCategoryCode ?: return null
    return BusinessCategory(CategoryCode.of(code), row.businessCategoryLabel?.let(::CategoryLabel))
}

/**
 * D-6F9-3 — 저장된 대분류 라벨을 복원한다. 어휘 밖 값은 손상이다(DB CHECK 가 막는 값) — `NoticeStatus.valueOf`·
 * `Currency.valueOf` 와 같은 관례로 조용히 `null` 로 접지 않고 실패한다(대분류가 사라진 채 「없음」으로 읽히는 것보다 낫다).
 */
private fun businessDivisionOf(label: String): BusinessDivision =
    BusinessDivision.fromLabel(label) ?: error("business_division 이 문서 열거 어휘 밖이다: '$label'")

/**
 * D-6F9-3 — 세부 분류 이름 두 열(`service_division`·`main_construction_type`)의 손상 정책을
 * [businessDivisionOf] 와 **같게** 맞춘다. 세 열 다 감시 「관심 업종」 집합의 입력이고, V17 이 공백 CHECK 를 건 이유가
 * 「빈 값이 조용히 성립하면 아무것과도 안 맞는다」(D-6F4-8)다. CHECK 가 1차 잠금이라 정상 DB 에서는 도달 불가이고,
 * 도달했다면 CHECK 없이 만든 열이라는 뜻이라 조용히 `null` 로 접지 않는다. (열 자체가 `NULL` 인 것은 손상이 아니다 —
 * 재수집 전 행이라 호출부가 `?.let` 으로 가른다.)
 */
private fun <T : Any> restoredName(
    column: String,
    stored: String,
    of: (String) -> T?,
): T = of(stored) ?: error("$column 이 공백뿐이다(V17 CHECK 가 막는 값)")

/**
 * D-3H-3 — 복원 경로도 [AgencyCode.of]·[AgencyName.of]로 정규화·trim 한다(위
 * [businessCategoryOf]와 같은 관례). 저장 시점에 이미 정규화·trim 된 문자열만 오므로(D-3H-4
 * KDoc) 여기서는 값을 다시 뒤틀지 않는다 — 코드·이름이 둘 다 없으면 fact 없음(`null`).
 */
private fun agencyOf(
    code: String?,
    name: String?,
): Agency? {
    val agencyCode = code?.let(AgencyCode::of)
    val agencyName = name?.let(AgencyName::of)
    return if (agencyCode == null && agencyName == null) null else Agency(agencyCode, agencyName)
}

/**
 * `EVENT_PATH_TO_STATUS[status] ?: return collected` 형태로 두면
 * 표에 없는 상태를 만났을 때 예외 대신 **조용히 `Open`을 낸다**. [eventPathFor]의 exhaustive
 * `when`이 그 결손 자체를 컴파일 시점에 막는다(위 KDoc).
 */
private fun applyStatusPath(
    collected: Notice,
    status: NoticeStatus,
): Notice {
    val path = eventPathFor(status)
    return path.fold(collected) { notice, event ->
        when (val outcome = notice.applyEvent(event)) {
            is NoticeTransitionOutcome.Applied -> outcome.notice
            is NoticeTransitionOutcome.Rejected -> error("상태 재구성 경로가 유효하지 않다: $outcome")
        }
    }
}

/**
 * 공고 사실 열 묶음 → 도메인 묶음(M18/18D). **주소는 같은 네 축을 다시 지난다**(D-13) — 축을 못 지난
 * 값은 **부재**로 읽고 던지지 않는다(그 행의 다른 사실은 멀쩡하다).
 */
private fun NoticeFactColumns.restored(allowedUrlHosts: AllowedNoticeUrlHosts): NoticeFacts =
    NoticeFacts(
        constructionSiteRegion = constructionSiteRegion?.let(ConstructionSiteRegion::of),
        awardMethodName = awardMethodName?.let(AwardMethodName::of),
        briefingAt = briefingAt,
        briefingPlace = briefingPlace?.let(BriefingPlace::of),
        noticeDetailUrl = noticeDetailUrl?.let { NoticeDetailUrl.restore(it, allowedUrlHosts) },
        observation = if (observed) NoticeFactsObservation.OBSERVED else NoticeFactsObservation.NOT_OBSERVED,
    )

/**
 * DB 행 → [Notice] — `Notice`의 유일한 공개 생성 경로(`collected` + `applyEvent`)만 쓴다.
 *
 * **[allowedUrlHosts] 를 받는 것이 D-13 의 요점이다**(M18/18D). 저장된 주소도 **같은 네 축**을 다시
 * 지난다: 허용 목록이 좁아진 뒤의 옛 값이 실리지 않고, 되살리기가 검증을 비키는 뒷문이 되지 않는다.
 * 축을 못 지난 값은 **부재**로 읽고 던지지 않는다 — 그 행의 다른 사실은 멀쩡하다. 기본값을 두지 않는다:
 * 기본값이 있으면 호출부가 검증 입력을 **잊은 채** 초록이 된다.
 */
internal fun NoticeId.reconstructNotice(
    row: NoticeRow,
    allowedUrlHosts: AllowedNoticeUrlHosts,
): Notice {
    val placeholderRaw =
        RawNoticeObservation.of(emptyMap(), SourceEndpoint.NOTICE_LIST, row.deadlineAt ?: Instant.EPOCH)
    val command =
        NoticeCollected(
            id = this,
            businessCategory = businessCategoryOf(row),
            baseAmount = row.toResolvedBaseAmount(),
            estimatedAmount = row.toResolvedEstimatedAmount(),
            allocatedBudget = row.toAllocatedBudget(),
            floorRate = row.toFloorRate(),
            deadlineAt = row.deadlineAt,
            openingScheduledAt = null,
            raw = placeholderRaw,
            demandAgency = agencyOf(row.agencies.demandCode, row.agencies.demandName),
            noticeAgency = agencyOf(row.agencies.noticeCode, row.agencies.noticeName),
            title = row.title?.let(NoticeTitle::of),
            businessDivision = row.businessDivision?.let(::businessDivisionOf),
            serviceDivision = row.serviceDivision?.let { restoredName("service_division", it, ServiceDivision::of) },
            mainConstructionType =
                row.mainConstructionType?.let { restoredName("main_construction_type", it, MainConstructionType::of) },
            facts = row.facts.restored(allowedUrlHosts),
        )
    return applyStatusPath(Notice.collected(command), NoticeStatus.valueOf(row.status))
}

private fun NoticeRow.toResolvedBaseAmount(): ResolvedBaseAmount? {
    val won = baseAmountWon ?: return null
    val provenance = ProvenanceCodec.decode(requireNotNull(baseAmountProvenance), baseAmountProvenanceDetail)
    val currency = Currency.valueOf(requireNotNull(baseAmountCurrency))
    val vat = VatTreatment.valueOf(requireNotNull(baseAmountVat))
    return when (provenance) {
        is Provenance.Published -> {
            ResolvedBaseAmount.Direct.of(won.toLong(), currency, vat, provenance)
        }

        is Provenance.FilledFromBudgetKey -> {
            val amount = BaseAmount(won.toLong(), currency, vat, provenance)
            ResolvedBaseAmount.FallbackFromBudget(RawKey(provenance.key), amount)
        }

        Provenance.DerivedFromOpening -> {
            ResolvedBaseAmount.DerivedFromOpeningAmount(BaseAmount(won.toLong(), currency, vat, provenance))
        }

        else -> {
            error("base_amount에 올 수 없는 provenance: $provenance")
        }
    }
}

private fun NoticeRow.toResolvedEstimatedAmount(): ResolvedEstimatedAmount? {
    val won = estimatedAmountWon ?: return null
    val provenance = ProvenanceCodec.decode(requireNotNull(estimatedAmountProvenance), estimatedAmountProvenanceDetail)
    val currency = Currency.valueOf(requireNotNull(estimatedAmountCurrency))
    val vat = VatTreatment.valueOf(requireNotNull(estimatedAmountVat))
    val sourceKey = RawKey(requireNotNull(estimatedAmountSourceKey))
    return ResolvedEstimatedAmount(sourceKey, EstimatedAmount(won.toLong(), currency, vat, provenance))
}

private fun NoticeRow.toAllocatedBudget(): AllocatedBudget? {
    val won = allocatedBudgetWon ?: return null
    val provenance = ProvenanceCodec.decode(requireNotNull(allocatedBudgetProvenance), allocatedBudgetProvenanceDetail)
    return AllocatedBudget(won.toLong(), Currency.KRW, provenance)
}

private fun NoticeRow.toFloorRate(): FloorRate? {
    val fraction = floorRateFraction ?: return null
    val origin = FloorRateOriginCodec.decode(requireNotNull(floorRateOriginKind), requireNotNull(floorRateOriginDetail))
    return FloorRate(Rate.ofFraction(fraction), origin)
}
