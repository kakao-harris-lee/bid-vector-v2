package bidvector.workflow.access

import bidvector.sharedkernel.AccountId
import bidvector.workflow.strategy.Clock

/**
 * 계정 보안 자기 관리 use case(M17/17E) — **이미 인증된 계정이 자기 것에 하는 일**이다.
 * 접근을 **세우는** 일([BrowserAccessWorkflow])과 나누어 둔 이유는 셋이다.
 *
 * ⓐ **값 획득 축이 다르다.** 이 class 가 쥔 포트는 [BrowserSessionStorePort] 하나다 —
 * [BrowserSessionKeySource] 도 [SignInCompletionPort] 도 [AccountSignUpPort] 도 받지 않는다.
 * 그래서 「세션을 만드는 함수는 [BrowserAccessWorkflow.signIn] 하나」라는 단언이 이 표면이
 * 늘어나도 그대로 선다 — 여기서는 만들 포트가 **없다**(`NewBrowserSession` 의 `internal`
 * 생성자가 드는 경계를 이 class 는 애초에 건드릴 수 없다).
 *
 * ⓑ **입력의 출처가 다르다.** 접근을 세우는 함수들은 제시된 자격·쿠키를 받고, 이 자리의
 * 함수들은 **인증이 이미 낸 [AccountId]** 를 받는다. 두 종류를 한 class 에 두면 「인자로 받은
 * 계정」과 「검증해서 얻은 계정」이 같은 자리에 섞인다.
 *
 * ⓒ 17E 가 여기에 더 붙인다 — 비밀 문구 변경과 탈퇴 요청이 같은 성질(인증 뒤 · 자기 것 ·
 * 세션을 만들지 않음)이다. 그 셋이 접근 use case 로 들어가면 한 class 가 두 축을 진다.
 *
 * 선례는 [AccountProvisioning] 이다 — 운영자 명령 경로를 **다른 타입**으로 두어 요청 경로가
 * 그것을 주입받지 못하게 한 것과 같은 선택이고, 빌려주는 경계도 같은 모양이다.
 */
class AccountSelfService(
    private val sessions: BrowserSessionStorePort,
    private val clock: Clock,
) {
    /**
     * 전체 세션 종료(D-17E-9) — **현재 세션도 끊는다.** 「다른 기기만」으로 두지 않는 이유는
     * 둘이다: ⓐ 이것은 침해 대응 기능이고 그 기본값은 전부 끊는 쪽이다 ⓑ 현재 세션을 남기려면
     * 「현재」를 가리키는 식별자가 폐기 질의에 들어가야 하고, 그러면 그 값을 쥔 쪽이 자기 세션을
     * 살려 두는 경로가 생긴다.
     *
     * 계정은 **인자로 받지만 요청에서 오지 않는다** — HTTP 층이 세션 인증이 낸 요청 속성에서만
     * 꺼내고, 요청 값으로 [AccountId] 를 짓는 길은 `AccountBindingGuard` 가 짓는 층에서 막는다.
     *
     * 폐기 자체는 [BrowserSessionStorePort.revokeAllOf] 다 — 로그인 재발급과 운영자 해시 교체가
     * 쓰는 그 함수이고, 새 질의를 만들지 않는다.
     */
    fun signOutEverywhere(account: AccountId) {
        sessions.revokeAllOf(account, clock.now())
    }
}
