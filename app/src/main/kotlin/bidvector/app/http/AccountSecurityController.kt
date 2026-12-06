package bidvector.app.http

import bidvector.app.wiring.BrowserAccessExecutor
import bidvector.workflow.access.ClearPassphrase
import bidvector.workflow.access.PassphraseChangeOutcome
import bidvector.workflow.access.WithdrawalOutcome
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.JsonNode

/**
 * 내 계정의 보안 조작(M17/17E) — 전체 세션 종료 · 비밀 문구 변경 · 탈퇴 요청 셋.
 *
 * **셋 다 응답이 같은 모양이다**: 204 와 **쿠키 삭제**. 셋 다 그 계정의 세션을 전부 폐기하기
 * 때문이고(자격이 바뀌었거나 계정이 닫혔으면 더욱), 그래서 화면의 뒤처리도 로그아웃과 같은
 * 한 자리를 쓴다.
 *
 * **자격을 바꾸는 둘은 현재 비밀 문구를 본문으로 받는다**(우회 ⑤) — 화면의 확인 단계는 오조작을
 * 줄일 뿐이고 세션을 훔친 쪽은 화면을 지나지 않는다. 재확인 실패의 사유는 나누지 않는다.
 *
 * **계정은 요청에서 오지 않는다.** [HttpServletRequest.authenticatedAccount] 가 세션 인증이 적어
 * 둔 요청 속성에서만 꺼내고, 요청 본문·쿼리·경로로 `AccountId` 를 짓는 길은 [AccountBindingGuard] 가
 * **짓는 층에서** 막는다(400). 그래서 「남의 계정으로 이것을 부른다」가 모양과 무관하게 성립하지
 * 않는다 — 열거가 아니라 구성이다.
 *
 * **CSRF 는 이 클래스가 보지 않는다.** [RequestAuthenticationFilter] 가 안전하지 않은 메서드
 * 전부에서 요구하므로 `POST` 인 것으로 충분하다.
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
     *
     * **본문을 받지 않는 것도 의도다** — 받을 값이 없고, 없으면 `Content-Type` 협상·키 검사·
     * 바인딩 표면이 함께 없다. 자격을 바꾸는 둘은 현재 비밀 문구가 필요해 본문을 받는다.
     */
    @PostMapping(AccountScopedRoutes.ACCOUNT_SESSIONS_REVOKE_ALL)
    fun revokeAllSessions(request: HttpServletRequest): ResponseEntity<Any> {
        val account = request.authenticatedAccount() ?: return unauthenticated(request)
        access.signOutEverywhere(account)
        return endedSession()
    }

    /**
     * 비밀 문구 변경(D-17E-8) — 성공하면 **다시 로그인해야 한다**(D-17E-17). 이 use case 는 세션을
     * 만드는 포트를 쥐지 않으므로 새 세션을 내줄 수 없고, 그 선택의 값은 자격이 바뀐 순간 그
     * 계정의 세션이 **예외 없이** 끊긴다는 것이다.
     */
    @PostMapping(AccountScopedRoutes.ACCOUNT_PASSPHRASE, consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun changePassphrase(
        @RequestBody body: JsonNode,
        request: HttpServletRequest,
    ): ResponseEntity<Any> {
        val account = request.authenticatedAccount() ?: return unauthenticated(request)
        val payload = body.requireObject().requireKnownKeys(setOf("currentPassphrase", "newPassphrase"))
        val outcome =
            access.changePassphrase(
                account,
                ClearPassphrase.wrap(payload.requiredNonBlankText("currentPassphrase")),
                ClearPassphrase.wrap(payload.requiredNonBlankText("newPassphrase")),
            )
        return when (outcome) {
            is PassphraseChangeOutcome.Changed -> {
                endedSession()
            }

            is PassphraseChangeOutcome.RefusedShape -> {
                refusedWith(request, HttpStatus.BAD_REQUEST, ErrorCode.PASSPHRASE_INVALID, "비밀번호의 형식이 올바르지 않다")
            }

            is PassphraseChangeOutcome.Refused -> {
                reauthenticationFailed(request)
            }
        }
    }

    /**
     * 탈퇴 요청(D-17E-1 의 ①) — 계정을 **닫는다**. 지우는 것은 이 경로가 아니라 소유자 레인이고,
     * 그 사이의 창 동안 행은 DB 에 남아 있다(알려진 제한). 닫기는 되돌릴 수 없다.
     */
    @PostMapping(AccountScopedRoutes.ACCOUNT_WITHDRAWAL, consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun requestWithdrawal(
        @RequestBody body: JsonNode,
        request: HttpServletRequest,
    ): ResponseEntity<Any> {
        val account = request.authenticatedAccount() ?: return unauthenticated(request)
        // **이 요청의 감사 주체만 비계정 어휘다**(D-17E-5). `api_request_audit` 는 보존 대상이라
        // 계정이 파기된 뒤에도 보존 기간 동안 남는데, 주체가 `account:<번호>` 면 「그 번호가
        // 탈퇴했다」가 그 기간 내내 남는다. 인증과 계정 바인딩은 그대로이고 바뀌는 것은 **장부에
        // 적히는 이름** 하나다 — 인증 필터가 심어 둔 값을 덮는다(감사 필터는 dispatch 가 끝난
        // 뒤에 그 속성을 읽는다). 재확인이 실패한 시도도 같은 이유로 같은 라벨이다.
        request.setAttribute(AUDIT_SUBJECT_ATTRIBUTE, WITHDRAWAL_AUDIT_SUBJECT)
        val payload = body.requireObject().requireKnownKeys(setOf("passphrase"))
        val outcome =
            access.requestWithdrawal(account, ClearPassphrase.wrap(payload.requiredNonBlankText("passphrase")))
        return when (outcome) {
            is WithdrawalOutcome.Closed -> {
                endedSession()
            }

            is WithdrawalOutcome.Refused -> {
                reauthenticationFailed(request)
            }
        }
    }

    /** 세션이 끝난 응답 하나 — 204 와 쿠키 삭제. 셋이 같은 자리를 쓴다(사본을 두지 않는다). */
    private fun endedSession(): ResponseEntity<Any> =
        ResponseEntity
            .noContent()
            .header(HttpHeaders.SET_COOKIE, cookies.cleared())
            .build()

    /** 재확인 실패 — **사유를 나누지 않는다**(불일치·잠김·경합·자격 이동이 한 답이다). */
    private fun reauthenticationFailed(request: HttpServletRequest): ResponseEntity<Any> =
        refusedWith(request, HttpStatus.FORBIDDEN, ErrorCode.REAUTHENTICATION_FAILED, "현재 비밀번호를 다시 확인하라")

    internal companion object {
        /**
         * 탈퇴 요청의 감사 주체(D-17E-5) — **계정 식별자가 들어가지 않는 고정 라벨**이다.
         * 인증 필터의 `unauthenticated` 와도, `account:<번호>` 와도 겹치지 않는 어휘라 장부를
         * 읽는 쪽이 그 행을 가릴 수 있다.
         */
        internal const val WITHDRAWAL_AUDIT_SUBJECT = "account-withdrawal"
    }
}
