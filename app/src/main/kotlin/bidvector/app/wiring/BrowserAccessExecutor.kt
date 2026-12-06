package bidvector.app.wiring

import bidvector.adapters.access.BrowserAccessTransaction
import bidvector.sharedkernel.AccountId
import bidvector.workflow.access.AccessVerdict
import bidvector.workflow.access.BrowserSessionKey
import bidvector.workflow.access.ClearPassphrase
import bidvector.workflow.access.CsrfDemand
import bidvector.workflow.access.LoginName
import bidvector.workflow.access.PassphraseChangeOutcome
import bidvector.workflow.access.SessionDescription
import bidvector.workflow.access.SignInOutcome
import bidvector.workflow.access.SignUpOutcome
import bidvector.workflow.access.WithdrawalOutcome

/**
 * HTTP 가 부르는 유일한 접근 실행기(M7/7D, `StrategyEditExecutor` 와 같은 자리·같은 이유) —
 * 필터와 컨트롤러는 이 클래스만 받는다.
 *
 * **(2b) 「경계로 처리」 — 포트를 밖에 내지 않는다.** 이 클래스가 쥔 것은
 * [BrowserAccessTransaction] 하나이고, 그 계약의 유일한 메서드는 트랜잭션 **안에서만** use
 * case 를 빌려준다. 저장소·`ConnectionSource` 를 돌려주는 공개 경로가 없다.
 *
 * **이 표면이 밖에 허락하는 것**(값 획득 축) — 인자가 곧 자격이다. [signIn]·[signUp] 은 올바른
 * 비밀 문구 없이는 아무것도 내지 않고, [authenticate]·[describe]·[signOut] 은 **이미 세션 값을
 * 쥔** 호출자만 쓸 수 있고(인자가 그 값이다), [signOutEverywhere] 는 **인증이 이미 낸**
 * `AccountId` 만 받는다(요청 값으로 그 타입을 짓는 길은 `AccountBindingGuard` 가 막는다).
 * 세션을 만드는 길은 [signIn]·[signUp] 이 지나는 use case 하나다 — 그쪽
 * `NewBrowserSession` 의 `internal` 생성자가 그 사실을 타입으로 들고, 자기 관리 경로가 빌리는
 * use case 는 그 포트를 아예 쥐지 않는다.
 *
 * **로그인만 경계가 다르다**(code-review r1 M-2) — 느린 KDF 검증이 풀 커넥션을 쥐지 않도록
 * 문장마다 제 트랜잭션으로 돈다([BrowserAccessTransaction.signIn]). 한 커밋이 필요한 묶음은
 * 포트 한 호출 안에 있어(기존 세션 폐기 + 새 세션 등록 · 실패 계수와 잠금) 반쯤 발급된
 * 세션이 남지 않는다.
 */
class BrowserAccessExecutor(
    private val transaction: BrowserAccessTransaction,
) {
    fun signIn(
        login: LoginName,
        clear: ClearPassphrase,
    ): SignInOutcome = transaction.inSignInScope { it.signIn(login, clear) }

    /**
     * 열린 가입(M15/15B) — **로그인과 같은 경계**다. 가입도 KDF 를 돌리므로 그 느린 구간이 풀
     * 커넥션을 쥐면 안 되고(그 이유가 [BrowserAccessTransaction.inSignInScope] 의 사유 그대로다),
     * 무인증으로 닿는 자리라 그 증폭의 입구가 **더 싸다**.
     *
     * 남용 상한은 여기 없다 — 키가 원격 주소라 HTTP 층이 진다(`SignUpThrottle`).
     */
    fun signUp(
        login: LoginName,
        clear: ClearPassphrase,
    ): SignUpOutcome = transaction.inSignInScope { it.signUp(login, clear) }

    fun authenticate(
        key: BrowserSessionKey,
        demand: CsrfDemand,
    ): AccessVerdict = transaction.inTransaction { it.authenticate(key, demand) }

    fun describe(key: BrowserSessionKey): SessionDescription? = transaction.inTransaction { it.describe(key) }

    fun signOut(key: BrowserSessionKey) {
        transaction.inTransaction { it.signOut(key) }
    }

    /**
     * 전체 세션 종료(M17/17E D-17E-9) — **다른 use case 를 빌린다**
     * ([BrowserAccessTransaction.inSelfServiceScope]). 그 자리에서 나오는 class 는 세션을 만드는
     * 포트를 쥐지 않으므로, 이 메서드가 늘려 준 능력은 「그 계정의 세션 행을 폐기한다」뿐이다.
     *
     * 계정은 **인자로 받지만 요청에서 오지 않는다** — 컨트롤러가 세션 인증이 낸 요청 속성에서만
     * 꺼낸다. KDF 를 돌리지 않으므로 경계는 짧은 경로와 같다.
     */
    fun signOutEverywhere(account: AccountId) {
        transaction.inSelfServiceScope { it.signOutEverywhere(account) }
    }

    /**
     * 비밀 문구 변경(D-17E-8) — **현재 값을 함께 받는다.** 그 재확인이 이 표면의 권한 경계다:
     * 세션만 쥔 쪽은 현재 값을 모르면 바꾸지 못한다(저장 층의 행 조건이 그 판정을 진다).
     */
    fun changePassphrase(
        account: AccountId,
        current: ClearPassphrase,
        replacement: ClearPassphrase,
    ): PassphraseChangeOutcome = transaction.inSelfServiceScope { it.changePassphrase(account, current, replacement) }

    /** 탈퇴 요청(D-17E-1 의 ①) — **닫기까지**다. 지우는 능력은 이 프로세스에 없다. */
    fun requestWithdrawal(
        account: AccountId,
        current: ClearPassphrase,
    ): WithdrawalOutcome = transaction.inSelfServiceScope { it.requestWithdrawal(account, current) }
}
