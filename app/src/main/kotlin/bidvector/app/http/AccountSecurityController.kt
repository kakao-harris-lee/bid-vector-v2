package bidvector.app.http

import bidvector.app.wiring.BrowserAccessExecutor
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 내 계정의 보안 조작(M17/17E) — 이 slice 가 여는 것은 **전체 세션 종료** 하나다. 비밀번호 변경과
 * 탈퇴는 `account` 표의 새 열·권한을 요구해서 V33 뒤에 이 클래스에 붙는다(계약 걸음 절).
 *
 * **계정은 요청에서 오지 않는다.** [HttpServletRequest.authenticatedAccount] 가 세션 인증이 적어
 * 둔 요청 속성에서만 꺼내고, 요청 본문·쿼리·경로로 `AccountId` 를 짓는 길은 [AccountBindingGuard] 가
 * **짓는 층에서** 막는다(400). 그래서 「남의 계정으로 이것을 부른다」가 모양과 무관하게 성립하지
 * 않는다 — 열거가 아니라 구성이다.
 *
 * **CSRF 는 이 클래스가 보지 않는다.** [RequestAuthenticationFilter] 가 안전하지 않은 메서드
 * 전부에서 요구하므로 `POST` 인 것으로 충분하다. 본문을 받지 않는 것도 의도다 — 받을 값이 없고,
 * 없으면 `Content-Type` 협상·키 검사·바인딩 표면이 함께 없다.
 */
@RestController
@RequestMapping(AccountScopedRoutes.ACCOUNT)
class AccountSecurityController(
    private val access: BrowserAccessExecutor,
    private val cookies: SessionCookieWriter,
) {
    /**
     * 전체 세션 종료 — **현재 세션도 끊는다**(D-17E-9). 그래서 응답은 로그아웃과 같은 모양이다:
     * 204 와 **쿠키 삭제**. 끊긴 쿠키를 그대로 들고 있으면 다음 요청이 401 이 되고 화면은 그것을
     * 「로그아웃됨」으로 읽는데, 그 한 번의 401 을 굳이 겪게 할 이유가 없다.
     *
     * 멱등이다 — 살아 있는 세션이 없어도 같은 204 다(「세션이 있었는지」를 응답으로 알리지 않는
     * 것은 로그아웃과 같은 규율이다).
     */
    @PostMapping(AccountScopedRoutes.ACCOUNT_SESSIONS_REVOKE_ALL)
    fun revokeAllSessions(request: HttpServletRequest): ResponseEntity<Any> {
        val account = request.authenticatedAccount() ?: return unauthenticated(request)
        access.signOutEverywhere(account)
        return ResponseEntity
            .noContent()
            .header(HttpHeaders.SET_COOKIE, cookies.cleared())
            .build()
    }
}
