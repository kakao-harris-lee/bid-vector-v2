package bidvector.app.http

import bidvector.app.wiring.BidWorksheetQuery
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 담아 둔 초안·기록의 **조회**(M17/17D ②, 리뷰 §6.2 D) — 지금까지 둘은 쓰기 전용이었고 재접속 뒤
 * 제출 폼이 빈 칸으로 섰다(`DRAFT_AMOUNT_NOT_READABLE`).
 *
 * **읽기만 한다.** 상태를 옮기지 않으므로 `BidCaseCommandController` 와 가른 자리에 있고, GET 둘뿐이라
 * CSRF 요구 대상이 아니다(`BrowserSessionAuthenticator.CSRF_EXEMPT_METHODS`).
 *
 * **남의 건은 `null` 이다** — 포트가 계정 술어를 서명으로 받고, 없는 건과 남의 건을 같은 404 로 낸다
 * (존재 여부를 흘리지 않는다, `BidCaseHttp.caseNotFound` 와 같은 규약).
 *
 * 초안·기록이 **없는** 건도 404 다. 「건은 있는데 초안이 없다」를 200 + `null` 로 내면 화면이 그 둘을
 * 같은 모양으로 받고, 「아직 담지 않았다」와 「남의 건이다」를 구별하려 들게 된다.
 */
@RestController
@RequestMapping(AccountScopedRoutes.BID_CASES)
class BidWorksheetReadController(
    private val worksheet: BidWorksheetQuery,
) {
    /**
     * **`produces` 를 선언한다**(D-6A2b-21 축 · `OpeningResultController` 선례). 이 자리들은 **필수
     * 입력**(질의 칸 · 경로 변수)이 있어, 그것이 없거나 꼴이 아니면 핸들러가 **던진다** — 그러면
     * 협상 실패가 「본문을 쓸 수 없다」로 한 번 더 나고 그 두 번째 실패가 **500** 으로 나간다
     * (라운드 2 실측: 받아들일 수 없는 `Accept` 전수 집합이 `{406, 500}`). `produces` 는 협상을
     * **매핑 단계로** 당겨, 받아들일 수 없는 `Accept` 가 핸들러에 닿기 전에 406 으로 끝낸다.
     */
    @GetMapping("/{caseId}/draft", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun draft(
        @PathVariable caseId: String,
        request: HttpServletRequest,
    ): ResponseEntity<Any> {
        val account = request.authenticatedAccount() ?: return unauthenticated(request)
        return worksheet
            .latestDraft(account, BidCaseRouting.caseId(caseId))
            ?.let { ResponseEntity.ok<Any>(BidDraftResponse.from(it)) }
            ?: BidCaseHttp.caseNotFound(request)
    }

    @GetMapping("/{caseId}/record", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun record(
        @PathVariable caseId: String,
        request: HttpServletRequest,
    ): ResponseEntity<Any> {
        val account = request.authenticatedAccount() ?: return unauthenticated(request)
        return worksheet
            .record(account, BidCaseRouting.caseId(caseId))
            ?.let { ResponseEntity.ok<Any>(BidRecordResponse.from(it)) }
            ?: BidCaseHttp.caseNotFound(request)
    }
}
