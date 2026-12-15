package bidvector.procurement

/**
 * 공고 사실 다섯과 그 두 계수(M18/18D D-1 · D-16) — **값이 있었는데 경계를 못 지난 자리를 세고 항목은
 * 살린다.** 자르지 않는다(자르면 운영자가 보는 라벨·주소가 조용히 다른 것이 된다).
 */
internal class ResolvedNoticeFacts(
    val facts: NoticeFacts,
    val tally: NoticeFactTally,
)

/** 값이 **있었는데** 경계를 못 지난 자리 하나를 센다 — 공백·부재는 거부가 아니라 부재다(세지 않는다). */
private fun rejectedCount(
    raw: String?,
    resolved: Any?,
): Int = if (raw != null && raw.isNotBlank() && resolved == null) 1 else 0

/**
 * 주소는 **정책이 허용 호스트를 들 때만** 읽는다(D-13). 그 칸이 없는 정책 판은 주소 축을 열지 않으므로
 * 값을 지어내지 않고 비운다 — 그리고 그 비움은 **거부가 아니다**(호출부가 원문을 세지 않게 `null` 을 준다).
 */
private fun detailUrlFrom(
    observation: RawNoticeObservation,
    policy: KonepsCollectionPolicyData,
): NoticeDetailUrl? {
    val hosts = policy.allowedNoticeUrlHosts
    val contract = policy.fieldContracts.contractsFor(FieldConcept.NOTICE_DETAIL_URL).firstOrNull()
    return if (hosts == null || contract == null) null else NoticeDetailUrl.from(observation, contract, hosts)
}

/**
 * 다섯을 한 자리에서 해소한다 — 계약 경유로만 읽고(키 문자열이 이 파일에 없다) 관측 갈래는 **갈래**가
 * 정한다(공고 목록 관측만 「관측됨」이다, D-10).
 */
internal fun noticeFactsFrom(
    observation: RawNoticeObservation,
    policy: KonepsCollectionPolicyData,
): ResolvedNoticeFacts {
    val contracts = policy.fieldContracts
    val regionRaw = contracts.valueIn(observation, FieldConcept.CONSTRUCTION_SITE_REGION)
    val methodRaw = contracts.valueIn(observation, FieldConcept.AWARD_METHOD_NAME)
    val placeRaw = contracts.valueIn(observation, FieldConcept.BRIEFING_PLACE)
    val urlRaw = contracts.valueIn(observation, FieldConcept.NOTICE_DETAIL_URL)
    val region = regionRaw?.let(ConstructionSiteRegion::of)
    val method = methodRaw?.let(AwardMethodName::of)
    val place = placeRaw?.let(BriefingPlace::of)
    val url = detailUrlFrom(observation, policy)
    val briefing = instantResolutionOf(observation, policy, FieldConcept.BRIEFING_AT)
    val rejected =
        rejectedCount(regionRaw, region) + rejectedCount(methodRaw, method) + rejectedCount(placeRaw, place) +
            rejectedCount(urlRaw.takeIf { policy.allowedNoticeUrlHosts != null }, url) +
            if (briefing is InstantResolutionOutcome.ParseFailed) 1 else 0
    return ResolvedNoticeFacts(
        facts =
            NoticeFacts(
                constructionSiteRegion = region,
                awardMethodName = method,
                briefingAt = instantOrNull(briefing),
                briefingPlace = place,
                noticeDetailUrl = url,
                observation =
                    if (observation.sourceEndpoint == SourceEndpoint.NOTICE_LIST) {
                        NoticeFactsObservation.OBSERVED
                    } else {
                        NoticeFactsObservation.NOT_OBSERVED
                    },
            ),
        tally = NoticeFactTally(rejected, if (url != null) 1 else 0),
    )
}
