package bidvector.app.http

import bidvector.bidding.BidAmountOrigin
import bidvector.bidding.BidDraft
import bidvector.bidding.BidRecordEntry
import bidvector.bidding.SubmittedBidAmount

/**
 * 담아 둔 초안 하나(M17/17D ②) — 재접속 뒤 제출 폼이 다시 채울 값이다. **평탄하다**(D-6A1-20 ⓑ).
 *
 * 금액은 값만 싣지 않고 통화·과세·출처와 함께 싣는다(R-BASIS-06). 공고 스냅샷은 **판 번호와 시각만**
 * 낸다 — 그때의 금액·하한율까지 내보내면 이 표면이 「그때의 공고」를 복제하는 둘째 자리가 된다
 * (그 자리는 평가 스냅샷 복원 하나다).
 *
 * `chosenOptionRef` 는 출처가 투찰가 메뉴일 때만 있다 — 오늘 그 경로의 호출자가 없으므로 늘 `null`
 * 이지만, 짝을 응답에서 지우면 경로가 서는 날 화면이 「어느 안을 골랐는지」를 잃는다.
 */
data class BidDraftResponse(
    val amountWon: Long,
    val amountCurrency: String,
    val amountVatTreatment: String,
    val amountOrigin: String,
    val chosenOptionRef: String?,
    val presentedAt: String,
    val snapshotNoticeRevision: Long,
    val snapshotTakenAt: String,
) {
    companion object {
        fun from(draft: BidDraft): BidDraftResponse {
            val origin = amountOriginCodes(draft.amount)
            return BidDraftResponse(
                amountWon = draft.amount.won,
                amountCurrency = draft.amount.currency.name,
                amountVatTreatment = draft.amount.vatTreatment.name,
                amountOrigin = origin.first,
                chosenOptionRef = origin.second,
                presentedAt = draft.presentedAt.toString(),
                snapshotNoticeRevision = draft.snapshot.noticeRevisionNumber,
                snapshotTakenAt = draft.snapshot.takenAt.toString(),
            )
        }
    }
}

/**
 * 적어 둔 기록 하나(M17/17D ②) — 제출 폼의 **메모·추첨번호·증빙 참조**가 여기서 온다
 * (`bid_draft` 에는 그 칸이 없다 — 메모는 제출 진술의 일부다).
 *
 * **증빙 참조와 메모를 그대로 낸다.** 둘은 운영자가 자기 계정에 적은 값이고 이 표면은 계정 경로다 —
 * 그 둘의 `toString()` 이 가려진 것은 **로그·예외 문면**을 위한 것이고 소유자 응답과 다른 축이다.
 */
data class BidRecordResponse(
    val amountWon: Long,
    val amountCurrency: String,
    val amountVatTreatment: String,
    val amountOrigin: String,
    val chosenOptionRef: String?,
    val submittedAt: String,
    val confirmedAt: String,
    val retroactive: Boolean,
    val drawNumbers: List<Int>,
    val evidenceRef: String?,
    val evidenceRetainUntil: String?,
    val memo: String?,
) {
    companion object {
        fun from(entry: BidRecordEntry): BidRecordResponse {
            val submission = entry.submission
            val origin = amountOriginCodes(submission.amount)
            return BidRecordResponse(
                amountWon = submission.amount.won,
                amountCurrency = submission.amount.currency.name,
                amountVatTreatment = submission.amount.vatTreatment.name,
                amountOrigin = origin.first,
                chosenOptionRef = origin.second,
                submittedAt = submission.submittedAt.toString(),
                confirmedAt = entry.confirmedAt.toString(),
                retroactive = entry.retroactive,
                drawNumbers = submission.drawNumbers,
                evidenceRef = submission.evidence?.value,
                evidenceRetainUntil = entry.evidenceRetainUntil?.toString(),
                memo = submission.memo?.value,
            )
        }
    }
}

/**
 * 「진행 중 투찰 건수」의 서버 제안값(M17/17D ④, 리뷰 §7.5) — **제안이고 판정이 아니다.** 화면은 이
 * 수를 **읽기 전용**으로 쓰고(M18/18C D-5) 요청의 여력 판정은 여전히 선언값으로 돈다. 서버가 세는 것은
 * 이 서비스에 기록된 투찰뿐이다.
 */
data class ActiveBidsSuggestionResponse(
    val suggestedActiveBids: Int,
)

/** 금액 출처 ↔ 두 칸. 저장 어휘(`OPERATOR_ENTERED`·`PRICE_MENU`)와 같은 낱말을 쓴다. */
private fun amountOriginCodes(amount: SubmittedBidAmount): Pair<String, String?> =
    when (val origin = amount.origin) {
        BidAmountOrigin.OperatorEntered -> "OPERATOR_ENTERED" to null
        is BidAmountOrigin.PriceMenu -> "PRICE_MENU" to origin.chosenOption.value
    }
