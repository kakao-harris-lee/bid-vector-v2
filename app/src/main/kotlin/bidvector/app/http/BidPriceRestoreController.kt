package bidvector.app.http

import bidvector.app.wiring.BidPriceRequestFactory
import bidvector.app.wiring.BidWorksheetQuery
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 얼린 평가의 **복원**과 「진행 중 투찰 건수」의 서버 제안값(M17/17D ① · ④).
 *
 * **공고 키 축이다**(계약 D-17D-11, R-4). 건 축(`…/bid-cases/{caseId}/…`)으로 두면 건 없이 평가만 한
 * 공고를 재접속 뒤 워크시트에서 열 때 복원이 서지 않는다 — 워크시트의 경로가
 * `/notices/:noticeNumber/:noticeRound` 이고 그 화면은 건을 먼저 담지 않는다(리뷰 §8.3 과제 4 의
 * 한 갈래). 그래서 **새 경로 문자열을 더하지 않고** 같은 뿌리의 GET 으로 둔다: 「내 투찰가 요청의
 * 마지막 결과」가 이 표면의 뜻이다.
 *
 * 질의 값은 [readDeclaredValues] 로 **핸들러 안에서** 읽는다(`NoticeSearchController` 와 같은 규율) —
 * `@RequestParam` 으로 받으면 깨진 퍼센트 인코딩 같은 입력이 전역 폴백(500)으로 샌다.
 *
 * 공고 키의 정규화·거부는 **[parseBidPriceNoticeId] 하나**가 한다 — POST 와 같은 함수다. 두 자리가
 * 다른 규칙으로 키를 읽으면 POST 로 적은 것을 GET 으로 못 찾는 조합이 생긴다.
 */
@RestController
class BidPriceRestoreController(
    private val factory: BidPriceRequestFactory,
    private val worksheet: BidWorksheetQuery,
) {
    /**
     * **`produces` 를 선언한다**(D-6A2b-21 축 · `OpeningResultController` 선례). 이 자리들은 **필수
     * 입력**(질의 칸 · 경로 변수)이 있어, 그것이 없거나 꼴이 아니면 핸들러가 **던진다** — 그러면
     * 협상 실패가 「본문을 쓸 수 없다」로 한 번 더 나고 그 두 번째 실패가 **500** 으로 나간다
     * (라운드 2 실측: 받아들일 수 없는 `Accept` 전수 집합이 `{406, 500}`). `produces` 는 협상을
     * **매핑 단계로** 당겨, 받아들일 수 없는 `Accept` 가 핸들러에 닿기 전에 406 으로 끝낸다.
     */
    @GetMapping(AccountScopedRoutes.BID_PRICE_REQUESTS, produces = [MediaType.APPLICATION_JSON_VALUE])
    fun latest(request: HttpServletRequest): ResponseEntity<Any> {
        val account = request.authenticatedAccount() ?: return unauthenticated(request)
        val notice = parseBidPriceNoticeIdFromQuery(request)
        return factory
            .latestSnapshot(account, notice)
            ?.let { ResponseEntity.ok<Any>(bidPriceResponseFromSnapshot(it)) }
            // 얼린 평가가 없다 — 「아직 평가하지 않았다」이고, 그 사실을 빈 응답으로 꾸미지 않는다.
            ?: throw NoEvaluationSnapshotException()
    }

    @GetMapping(ACTIVE_BIDS_SUGGESTION, produces = [MediaType.APPLICATION_JSON_VALUE])
    fun activeBidsSuggestion(request: HttpServletRequest): ResponseEntity<Any> {
        val account = request.authenticatedAccount() ?: return unauthenticated(request)
        return ResponseEntity.ok(ActiveBidsSuggestionResponse(worksheet.activeBidSuggestion(account)))
    }

    internal companion object {
        /**
         * 같은 뿌리 아래의 **고정 segment** 다 — `{caseId}` 류의 변수 경로가 이 뿌리에 없으므로
         * 경로 하나가 두 핸들러에 맞을 일이 없다(`/api/bid-cases/active-…` 로 두면 `{caseId}` 와
         * 겹쳐 「숫자가 아닌 건 id」 거부에 걸릴 수 있다).
         */
        const val ACTIVE_BIDS_SUGGESTION = "${AccountScopedRoutes.BID_PRICE_REQUESTS}/active-bids-suggestion"
    }
}

/** 얼린 평가가 없다 — 표면이 404 로 옮긴다(`ErrorBody.kt` 가 오류 형태를 만드는 유일한 자리다). */
class NoEvaluationSnapshotException : RuntimeException("얼린 평가가 없다")
