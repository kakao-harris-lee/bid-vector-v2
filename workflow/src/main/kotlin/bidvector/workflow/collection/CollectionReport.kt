package bidvector.workflow.collection

import bidvector.procurement.CollectionAccounting
import bidvector.procurement.TruncationCause

/**
 * canonical 저장 결과 계수 — 회계의 `normalized`(= inserted + updated)·`duplicate`(⊇ unchanged +
 * rejected)를 되짚을 수 있게 남긴다. 거부([rejected])는 canonical 을 바꾸지 않았으므로 회계에서는
 * `duplicate` 로 접히지만 거부 사실은 여기와 `rejected_write` 감사 표에 남는다.
 */
data class WriteTally(
    val inserted: Int,
    val updated: Int,
    val unchanged: Int,
    val rejected: Int,
    /**
     * 원문이 공고 종류를 **싣고 있던** 행 수(M18/18C D-20). 상류가 그 키를 응답에서 빼면 상태 축
     * 계수 셋이 전부 0 으로 평온해지므로, 그 회귀를 증언하는 것은 이 수뿐이다 — 0 으로 떨어지면
     * 어휘가 아니라 **응답의 모양**을 본다. 모집단이 아니라 행 수 하나다.
     */
    val noticeKindCarried: Int,
    /**
     * 공고 종류 관측이 **상태를 움직인** 행 수(M18/18C D-9 · D-10′) — 지금 그 사건은 취소 하나다.
     * canonical 쓰기가 거부된 행은 세지 않는다(아무것도 쓰이지 않았다).
     */
    val statusMoved: Int,
    /**
     * 공고 종류가 **어휘 밖** 값이던 행 수 — 전이는 0 이다. 상류가 새 라벨을 내면 이 수가 드러낸다
     * (0 이 정상이고, 0 이 아니면 어휘를 다시 본다).
     */
    val unknownNoticeKind: Int,
    /**
     * 전이표가 **거부한** 관측 수 — 쓰지 않았다. 「이미 그 상태였다」는 여기 들지 않는다(무변경이고
     * 거부가 아니다). 오늘의 전이표에서는 종단 상태(낙찰·실패)에서만 난다.
     */
    val statusRejected: Int,
    /**
     * 공고 사실에서 **버린 값**의 수(M18/18D D-16 ⓐ) — 길이 상한 초과 · 원문 주소의 네 축 · 읽지 못한
     * 현장설명 일시. **0 이 정상**이고, 포털이 호스트를 바꾸거나 라벨이 길어진 날 뛴다. 공백·부재는
     * 거부가 아니므로 세지 않는다.
     */
    val rejectedFactValues: Int,
    /**
     * **검증을 지난 원문 주소를 실은 공고**의 수(M18/18D D-16 ⓑ) — **0 이 회귀**다. 상류가 그 키를 빼면
     * 거부 계수는 평온한 채(거부가 아니라 부재다) 이 수만 떨어진다. 0 이 정상인 수와 한 수로 뭉치지 않는
     * 이유가 그것이다.
     */
    val noticeDetailUrlsCarried: Int,
)

/** 슬롯 하나의 최종 결과 — 원문·키·공고 내용을 나르지 않는다(건수와 열거값뿐). */
data class CollectionSlotReport(
    val slot: CollectionSlot,
    val accounting: CollectionAccounting,
    val writes: WriteTally,
)

/** 쿼터 소진으로 실행이 멈춘 사실 — 멈춘 자리와 끝내 부르지 않은 슬롯을 싣는다. */
data class CollectionHalt(
    val cause: TruncationCause,
    val at: CollectionSlot,
    val notAttempted: List<CollectionSlot>,
)

data class CollectionReport(
    val slots: List<CollectionSlotReport>,
    val halted: CollectionHalt?,
)

/** 슬롯이 끝날 때마다 불린다 — 긴 실행의 진행 표시와 중도 실패 지점 파악에 쓴다. */
fun interface CollectionProgress {
    fun onSlotFinished(report: CollectionSlotReport)
}
