package bidvector.app.wiring

import bidvector.procurement.Notice
import bidvector.procurement.NoticeId
import bidvector.workflow.evaluation.NoticeByIdPort

/**
 * 공고 단건 **읽기 전용 조회기**(M17/17D ③) — 제한 층은 포트를 직접 받지 못하므로
 * (`app.http.denied-types`) 이 자리를 지난다(`NoticeSearchQuery` 관례).
 *
 * 포트를 새로 만들지 않는다 — [NoticeByIdPort] 가 이미 그 질의이고 단건 평가가 쓰고 있다. 같은
 * 사실에 두 포트를 두면 「어느 쪽이 정본인가」가 생긴다.
 */
class SingleNoticeQuery(
    private val notices: NoticeByIdPort,
) {
    /** 단건 조회는 **공고만** 쓴다 — 판 번호는 얼리는 자리(스냅샷)의 축이고 응답 스키마는 그대로다. */
    fun find(id: NoticeId): Notice? = notices.find(id)?.notice
}
