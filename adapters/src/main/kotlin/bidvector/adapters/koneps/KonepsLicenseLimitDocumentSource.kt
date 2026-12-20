package bidvector.adapters.koneps

import bidvector.procurement.CollectionDropReason
import bidvector.procurement.ContractViolationAxis
import bidvector.procurement.DocumentSourcePort
import bidvector.procurement.FieldConcept
import bidvector.procurement.KonepsCollectionPolicyData
import bidvector.procurement.QualificationFetchDecision
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceBatch
import bidvector.procurement.SourceEndpoint
import io.github.resilience4j.ratelimiter.RateLimiter
import io.github.resilience4j.retry.Retry
import java.net.URI

/**
 * `DocumentSourcePort` 구현(③, COL-04) — `getBidPblancListInfoLicenseLimit`(입찰공고정보서비스
 * 오퍼레이션 15, §1.9.5). 서명이 [QualificationFetchDecision.Fetch]를 요구해 D-3B2-5 (a)
 * 조회 가치 술어([bidvector.procurement.decideQualificationFetch])를 거치지 않은 호출이
 * 컴파일되지 않는다.
 *
 * license-limit 응답 필드(`lmtGrpNo`·`lmtSno`·`lcnsLmtNm`·`permsnIndstrytyList`·`rgstDt`·
 * `bsnsDivNm`·`indstrytyMfrcFldList`)는 사업자·개인 식별자가 아니다 — P-10 (a) masking 은
 * 개찰 축(`opengCorpInfo`·`bidwinnrNm`·`bidwinnrBizno`)에만 해당한다. 그래서 이 port 는
 * [mapMaskedOpeningItem]이 아니라 3B 의 [mapRawItem](전체 원문 보존 + COL-07 unknownFields
 * 계수)을 그대로 재사용한다 — 이 오퍼레이션 전용 **masking** 계약 행을 새로 만들지 않는다(과잉
 * 금지, 설계 검토 (3)).
 *
 * 「제한 없음」(resultCode `00`+`totalCount=0`)은 3B 의 envelope·pagination 기계가 이미
 * 「성공 + 빈 항목」으로 낸다 — `bidNtceOrd` 누락(resultCode `08`)은 3A `resultCodeCategories`
 * 표(P-4)의 `INPUT_ERROR` 분류를 그대로 탄다. 이 port 는 어느 쪽도 새로 만들지 않는다.
 */
class KonepsLicenseLimitDocumentSource(
    private val baseUri: URI,
    private val config: KonepsSourceConfig,
) : DocumentSourcePort {
    private val retry: Retry = buildKonepsRetry("koneps-license-limit", config.httpPolicy)
    private val rateLimiter: RateLimiter = buildKonepsRateLimiter("koneps-license-limit", config.httpPolicy)

    override fun fetchQualificationText(evidence: QualificationFetchDecision.Fetch): SourceBatch<RawNoticeObservation> =
        fetchSingleKonepsNotice(
            config,
            retry,
            rateLimiter,
            baseUri,
            KonepsOperationPolicy.LICENSE_LIMIT_DETAIL,
            evidence.noticeId,
            SourceEndpoint.LICENSE_LIMIT_DETAIL,
            // 자격 축 증거에는 공고 키 해시가 없다 — 6G 표본 축이 아니라 이어 돌기 대상이 아니다.
            noticeKeyHash = null,
        ) { item, itemPolicy, observedAt ->
            if (item.hasNonStringRequirementCell(itemPolicy)) {
                RawItemOutcome.Dropped(CollectionDropReason.CollectionContractViolation(ContractViolationAxis.SCALE))
            } else {
                // license-limit 은 한 공고에 제한그룹번호·제한순번 축으로
                // 복수 행이 온다. 그 짝을 행 식별자에 더하지 않으면 첫 행만 남고 나머지가
                // duplicate 로 잘못 접힌다.
                mapRawItem(
                    item,
                    itemPolicy,
                    SourceEndpoint.LICENSE_LIMIT_DETAIL,
                    observedAt,
                    KonepsOperationPolicy.LICENSE_LIMIT_DETAIL.rowIdentifierRawKeys,
                    sourceDivision = null,
                )
            }
        }
}

/**
 * 요건 행의 **원문이 그대로 뜻이 되는 칸 다섯** — 키를 축어로 적지 않고 개념으로 적는 이유는 그
 * 이름이 계약의 것이기 때문이다.
 *
 * 앞 둘은 **내용**이다: 그 텍스트가 면허·업종 **이름**이 된다(P-17 · 운영자 승인 2026-12-04).
 * 다음 둘은 **식별자**다(수정 라운드 5 · Codex r4 high): 그 텍스트가 그룹과 행의 **이름**이 된다 —
 * 그룹은 커널에서 OR 이라 가짜 그룹 하나가 분기를 더 열고(가짜 충족 쪽), 순번은 행 키·중복 판정의
 * 한 성분이라 지어진 값이 행을 가리키게 된다. 마지막 하나는 **요건 행에 그대로 적히는 상세**다
 * (M19/19A D-5 · D-6): 판정이 읽지 않아도 그 텍스트는 요건 표의 한 칸에 **영구히** 남으므로
 * `{"field":"토목"}` 이 그 칸의 값이 되는 길을 열지 않는다. 다섯 칸의 허용 꼴이 같으므로
 * (**문자열 또는 없음**) 표가 하나다 — 두 표로 가르면 같은 규칙이 두 자리에서 갈린다.
 */
private val REQUIREMENT_STRING_CONCEPTS =
    listOf(
        FieldConcept.LICENSE_LIMIT_NAME,
        FieldConcept.PERMITTED_INDUSTRY_LIST,
        FieldConcept.LICENSE_LIMIT_GROUP_NUMBER,
        FieldConcept.LICENSE_LIMIT_SEQUENCE_NUMBER,
        FieldConcept.INDUSTRY_MAIN_FIELD_LIST,
    )

/**
 * 요건 행의 칸 값이 **문자열이 아닌 꼴**로 왔는가 — 왔으면 그 행을 적지 않는다
 * (수정 라운드 3 · Codex r2 medium → **라운드 4 로 타입 전수** · Codex r3 medium → **라운드 5 로
 * 식별자까지** · Codex r4 high).
 *
 * 공통 원문 매퍼는 어떤 JSON 값이든 **텍스트로** 옮긴다(「원문 그대로」 — 그 규칙 자체는 맞고 개찰
 * 축의 객체 칸들이 그것에 기대 있다). 그래서 이 오퍼레이션에서 그 텍스트가 그대로 **면허 이름**이
 * 되는 것이 문제다: `{"name":"토목공사업"}` 은 물론 `false` 와 `-1.5` 도 이름으로 저장되고 대응
 * 성공 행으로 세어지며 shadow 판정의 비교 키가 된다(`-1.5` 의 키는 `15` 였다 — 실측).
 *
 * **열거가 아니라 소진이다.** 라운드 3 은 객체·배열만 열거해 불리언·숫자가 그대로 통과했다. 지금은
 * `when` 이 `JsonValue` 의 모든 꼴과 `null` 을 **소진**하므로, 새 JSON 꼴이 생기는 날 이 자리가
 * **컴파일에서** 선다(열거는 다음 꼴에서 다시 열린다). 형식 판단은 **JSON 타입이 보이는 자리**
 * 에서만 가능하므로 여기서 한다(문자열 꼴 훑기로 흉내 내지 않는다 — `[` 는 허용업종 레코드의
 * 울타리라 텍스트 술어로는 가를 수 없다).
 *
 * **부재와 `null` 은 위반이 아니다** — 기존 부재 정책 그대로다(내용 두 칸이 다 없으면 행 단위
 * `Unparsable`, 하나만 있으면 그 칸으로 읽는다. 식별자 쪽은 그룹 번호의 부재가 「그룹 없음」이고
 * 순번의 부재는 변환이 수집 실패로 낸다 — **부재 정책을 여기서 다시 적지 않는다**).
 *
 * 떨어진 행은 `dropped` 로 서고, 잃은 행이 있는 배치는 그 공고를 **수집 실패**로 적는다 —
 * `parsedRows` 가 늘지 않고 요건 표에 가짜 이름이 남지 않는다. 축은 `SCALE` 이다(계약이 이 칸을
 * `OPAQUE_TEXT` 로 선언한다).
 *
 * **다섯째 칸(주력분야)의 값은 비대칭이다 — 알고 치르는 값이다**(수정 라운드 1 · 통합 M-2). 앞 넷은
 * 막는 해악과 치르는 값이 같은 축이다(가짜 이름이 판정에 들어가는 것을 막고 그 공고를 잃는다).
 * 다섯째는 다르다: 판정이 그 값을 **볼 길이 없는데도** 그 칸 하나의 꼴 때문에 항목이 떨어지고, 잃은
 * 행이 있는 배치라 그 공고가 수집 실패로 적히며, 적힌 실패 헤더 때문에 그 공고는 다음 run 의
 * 후보에서도 빠진다(회복은 요건 표를 비우는 운영자 걸음뿐이다). 그래도 지금 꼴을 유지하는 이유는
 * **조용하지 않기** 때문이다 — 마침 줄의 `unrepresentable` 과 종료 코드 `2` 가 그 수를 세고
 * runbook §19.2 의 go/no-go 가 그 축을 읽는다(12-18 표본 16 항목에서 비문자열 0). 부재로 접는 길은
 * 그 선택을 세는 계수가 함께 서야 하므로 이 slice 밖이다 — `OPEN-19A-MAIN-FIELD-NON-STRING` 이 그
 * 자리이고, 뿌리인 「실패 헤더의 영구성」은 19B 의 설계 안건이다.
 */
private fun JsonValue.JsonObject.hasNonStringRequirementCell(policy: KonepsCollectionPolicyData): Boolean =
    REQUIREMENT_STRING_CONCEPTS.any { concept ->
        val rawKey =
            policy
                .fieldContracts
                .contractsFor(concept)
                .single()
                .rawName
        when (member(rawKey.name)) {
            null, JsonValue.JsonNull, is JsonValue.JsonString -> false
            is JsonValue.JsonObject, is JsonValue.JsonArray, is JsonValue.JsonNumber, is JsonValue.JsonBool -> true
        }
    }
