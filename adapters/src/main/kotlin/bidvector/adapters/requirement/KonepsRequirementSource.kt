package bidvector.adapters.requirement

import bidvector.procurement.DocumentSourcePort
import bidvector.procurement.KonepsFieldContractRegistry
import bidvector.procurement.QualificationFetchDecision
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceBatch
import bidvector.qualification.RequirementCollection
import bidvector.workflow.collection.RequirementFetchOutcome
import bidvector.workflow.collection.RequirementSourcePort

/**
 * 자격 원문 조회 → 요건 수집(M17/17I D-2) — `DocumentSourcePort` 의 응답을 use case 가 소비하는
 * 결말로 옮긴다. **조립뿐이다**: 원문 판독은 [toRequirementCollection], 호출은 어댑터가 한다.
 *
 * **「답하지 못했다」를 응답의 계수에서 읽는다.** 쿼터 초과·backoff 건너뜀·절단이 있으면 그 호출은
 * 요건을 말하지 않았다 — 그 상태에서 항목이 0 인 것을 「요건 없음」으로 적으면, 쿼터가 바닥난 날
 * 전 공고가 「면허 제한 없음」으로 적히고 그 거짓은 **영구**다(다음 run 이 그 공고를 다시 부르지
 * 않는다). 그래서 계수가 하나라도 서 있으면 적지 않는다.
 *
 * 전송 예외는 **삼키지 않는다** — 형제 수집 갈래와 같이 러너까지 올라가 원인 코드 한 줄과 종료
 * 코드 1 로 끝난다. 여기서 `catch` 하면 「호출이 실패했는데 run 은 성공」이 된다.
 */
class KonepsRequirementSource(
    private val documents: DocumentSourcePort,
    private val contracts: KonepsFieldContractRegistry,
) : RequirementSourcePort {
    override fun collect(evidence: QualificationFetchDecision.Fetch): RequirementFetchOutcome {
        val batch = documents.fetchQualificationText(evidence)
        if (!batch.answered()) return RequirementFetchOutcome.SourceUnavailable
        return RequirementFetchOutcome.Answered(collectionOf(batch.items))
    }

    /**
     * 「성공 + 항목 0」은 **요건 없음**이다([RequirementCollection.Collected] 의 빈 행) — 판독기의
     * `DataAbsent` 는 「저장된 것이 없다」는 읽기 쪽 어휘라 쓰기 경로가 쓸 수 없다. 이 자리가 그
     * 두 어휘를 가르는 유일한 지점이고, use case 는 `DataAbsent` 를 받으면 생성자에서 거부한다.
     */
    private fun collectionOf(items: List<RawNoticeObservation>): RequirementCollection =
        when (val collection = toRequirementCollection(items, contracts)) {
            RequirementCollection.DataAbsent -> RequirementCollection.Collected(emptyList())
            else -> collection
        }
}

private fun SourceBatch<*>.answered(): Boolean =
    accounting.quotaExceeded == 0 && accounting.backoffSkipped == 0 && !accounting.truncated
