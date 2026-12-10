package bidvector.app.http

import bidvector.bidding.BidCommand
import bidvector.workflow.bidding.BidCaseWorkflow
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 입찰함에서 빼기 — **쓰기 하나**(M18/18E 계약 갱신 ① D-16).
 *
 * **왜 별 class 인가**: `BidCaseCommandController` 가 endpoint 열하나로 detekt 의 클래스당 함수 상한에
 * 닿아 있다(그 사실이 `BidCaseHttp` 의 KDoc 에 적혀 있고, 그 파일 자체가 같은 상한 때문에 갈라져
 * 나왔다). 크기 회피용 분할이 아니라 **그 상한이 정한 자리**이고, 경계도 뜻이 있다 — 담기 취소는
 * 전이 열이 아니라 「담기를 되돌리는」 한 축이다.
 *
 * **본문을 받지 않는다**(D-3 · D-16). 사유를 묻지 않으므로 받을 것이 없고, **자리를 두지 않는 것이
 * 그 결정의 차단면**이다: 표의 제약은 사유를 *요구*만 하고 *금지*하지 않으므로, 요청에 그 자리가
 * 생기면 지울 수 없는 타임라인에 자유 글이 든다. 문서의 `requestBody` 유무와 이 매핑의
 * `@RequestBody` 유무가 같은 집합이라는 것은 `OpenApiRequestBodyContractTest` 가 잰다.
 *
 * POST 라 7D 의 기본 거부 필터가 **CSRF 를 요구한다**(`CSRF_EXEMPT_METHODS` 밖이라 자동이다).
 * 주체는 `BidCaseHttp.dispatch` 가 **본문보다 먼저** 꺼내고, 결과 → 상태 코드 변환도 그 한 자리를
 * 쓴다 — 형제 endpoint 와 **같은 통로**다(새 통로를 짓지 않는 것이 소유 경계가 자동으로 따라오는
 * 이유다).
 *
 * **되살림은 여기 없다**(D-12) — 담기(`POST /api/bid-cases`)의 문 안에서 일어난다.
 */
@RestController
@RequestMapping(AccountScopedRoutes.BID_CASES)
class BidCaseRemovalController(
    private val workflow: BidCaseWorkflow,
) {
    @PostMapping("/{caseId}/removal")
    fun remove(
        @PathVariable caseId: String,
        request: HttpServletRequest,
    ): ResponseEntity<Any> = BidCaseHttp.dispatch(workflow, caseId, request) { BidCommand.RemoveFromBidBox }
}
