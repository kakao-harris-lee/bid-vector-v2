package bidvector.app.collection

import bidvector.procurement.IndustryRestrictionAxis
import bidvector.workflow.collection.RequirementCandidate
import bidvector.workflow.collection.RequirementCandidatePort
import bidvector.workflow.notice.NoticeSearchParameters
import bidvector.workflow.notice.NoticeSearchPort
import bidvector.workflow.notice.NoticeSearchRequest
import bidvector.workflow.notice.parseNoticeSearchParameters
import bidvector.workflow.strategy.Clock
import java.time.Duration

/**
 * 요건을 채울 후보 — **마감이 남은 공고**의 쪽(M17/17I D-2).
 *
 * 조건을 손으로 짓지 않는다: `NoticeSearchCriteria` 의 생성자는 `workflow` 모듈 `internal` 이고
 * 유일한 생산 경로가 [parseNoticeSearchParameters] 다(검색 경로의 거부 규칙표를 함께 지난다).
 * 그 폐쇄를 열지 않으려고 이 자리도 그 길로 들어온다 — 거부는 **기동 실패**로 올린다(설정 값이
 * 계약 상한 밖이면 run 이 조용히 빈 후보를 보는 대신 멈춘다).
 *
 * **업종제한 선언은 [IndustryRestrictionAxis.NotCollected] 다**(D-3). 그 칸(`indstrytyLmtYn`)은
 * 이 slice 가 필드 계약에 **처음** 등재했고, 이미 저장된 공고의 투영에는 들어 있지 않다 —
 * 「값이 없다」가 아니라 **묻지 않았다**. 그 셋 가운데 `NotRestricted` 하나만 호출을 생략하므로
 * 이 값은 전 후보를 조회 쪽으로 보낸다(쿼터를 쓰는 쪽이 판정을 틀리는 쪽이 아니다). 등재 뒤에
 * 수집된 공고에서 그 칸을 읽어 호출을 아끼는 것은 별 slice 다
 * (`OPEN-17I-RESTRICTION-FLAG-READ`, 선례 `JdbcAwardMethodSource`).
 */
class RequirementCollectionCandidates(
    private val notices: NoticeSearchPort,
    private val clock: Clock,
    private val deadlineWindow: Duration,
    private val pageSize: Int,
) : RequirementCandidatePort {
    override fun candidatePage(page: Int): List<RequirementCandidate> =
        notices
            .search(criteriaFor(page))
            .notices
            .map { RequirementCandidate(it.id, IndustryRestrictionAxis.NotCollected) }

    private fun criteriaFor(page: Int) =
        when (val request = parseNoticeSearchParameters(parametersFor(page))) {
            is NoticeSearchRequest.Accepted -> {
                request.criteria
            }

            is NoticeSearchRequest.Rejected -> {
                error("요건 수집 후보 조건이 검색 계약에 거부됐다: ${request.reason} — 설정을 고쳐라")
            }
        }

    private fun parametersFor(page: Int): NoticeSearchParameters {
        val now = clock.now()
        return NoticeSearchParameters(
            deadlineFrom = now.toString(),
            deadlineTo = now.plus(deadlineWindow).toString(),
            page = page.toString(),
            size = pageSize.toString(),
        )
    }
}
