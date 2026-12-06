package bidvector.workflow.access

import bidvector.sharedkernel.AccountId
import bidvector.workflow.strategy.Clock
import java.time.Instant

/**
 * 비밀 문구 변경의 결과 — **거부의 사유를 둘로만 나눈다.**
 *
 * 꼴 거부([RefusedShape])는 화면이 어느 칸 옆에 문장을 둘지 알아야 해서 나누고(가입과 같은
 * 이유), 나머지는 전부 [Refused] 하나다: 현재 값 불일치·잠김·경합·그 사이의 자격 이동이
 * 구분되어 나가면 무엇이 참인지가 샌다(로그인과 같은 규율).
 */
sealed interface PassphraseChangeOutcome {
    /** 바뀌었다 — **그 계정의 세션은 전부 끊겼다**(현재 세션 포함). 다시 로그인해야 한다. */
    data object Changed : PassphraseChangeOutcome

    /** 새 값이 정책 밖이다(길이·글자·바이트 상한). */
    data object RefusedShape : PassphraseChangeOutcome

    data object Refused : PassphraseChangeOutcome
}

/** 탈퇴 요청의 결과 — 닫혔거나, 거부다(사유를 나누지 않는다). */
sealed interface WithdrawalOutcome {
    /** 닫혔다 — 세션 전부 폐기. 남은 행은 파기 레인이 지운다. */
    data object Closed : WithdrawalOutcome

    data object Refused : WithdrawalOutcome
}

/**
 * 계정 보안 자기 관리 use case(M17/17E) — **이미 인증된 계정이 자기 것에 하는 일**이다.
 * 접근을 **세우는** 일([BrowserAccessWorkflow])과 나누어 둔 이유는 셋이다.
 *
 * ⓐ **값 획득 축이 다르다.** 이 class 는 [BrowserSessionKeySource] 도 [SignInCompletionPort] 도
 * [AccountSignUpPort] 도 받지 않는다. 그래서 「세션을 만드는 함수는 [BrowserAccessWorkflow.signIn]
 * 하나」라는 단언이 이 표면이 늘어도 그대로 선다 — 여기서는 만들 포트가 **없다**.
 *
 * ⓑ **입력의 출처가 다르다.** 접근을 세우는 함수들은 제시된 자격·쿠키를 받고, 이 자리의
 * 함수들은 **인증이 이미 낸** [AccountId] 를 받는다.
 *
 * ⓒ 자격을 **바꾸는** 일과 자격으로 **들어오는** 일은 권한의 방향이 반대다.
 *
 * 선례는 [AccountProvisioning] 이다 — 운영자 명령 경로를 **다른 타입**으로 두어 요청 경로가
 * 그것을 주입받지 못하게 한 것과 같은 선택이고, 빌려주는 경계도 같은 모양이다.
 *
 * **재확인은 서버가 한다**(우회 ⑤). 화면의 확인 단계는 오조작을 줄일 뿐이고 세션을 훔친 쪽은
 * 화면을 지나지 않는다 — 그래서 자격을 바꾸는 둘 다 현재 비밀 문구를 인자로 받는다.
 */
class AccountSelfService(
    private val accounts: AccountStorePort,
    private val writes: AccountSelfWritePort,
    private val sessions: BrowserSessionStorePort,
    private val hasher: PassphraseHasher,
    private val clock: Clock,
    private val policy: BrowserAccessPolicyData,
    private val signUpPolicy: SignUpPolicyData,
) {
    /**
     * 전체 세션 종료(D-17E-9) — **현재 세션도 끊는다.** 「다른 기기만」으로 두지 않는 이유는
     * 둘이다: ⓐ 이것은 침해 대응 기능이고 그 기본값은 전부 끊는 쪽이다 ⓑ 현재 세션을 남기려면
     * 「현재」를 가리키는 식별자가 폐기 질의에 들어가야 하고, 그러면 그 값을 쥔 쪽이 자기 세션을
     * 살려 두는 경로가 생긴다.
     *
     * **여기만 재확인이 없다** — 이 함수는 권한을 **줄이기만** 하고, 세션을 훔친 쪽이 이것을
     * 불러서 얻는 것은 자기 세션도 함께 끊기는 것뿐이다.
     *
     * 폐기 자체는 [BrowserSessionStorePort.revokeAllOf] 다 — 로그인 재발급과 운영자 해시 교체가
     * 쓰는 그 함수이고, 새 질의를 만들지 않는다.
     */
    fun signOutEverywhere(account: AccountId) {
        sessions.revokeAllOf(account, clock.now())
    }

    /**
     * 비밀 문구 변경(D-17E-8) — 꼴 검사 → 현재 값 재확인 → **조건부 교체 + 전체 폐기**.
     *
     * 꼴 검사가 재확인보다 **앞**인 것은 비용 때문이다(틀린 입력에 KDF 를 돌리지 않는다 — 가입이
     * 같은 순서를 쓴다). 꼴은 가입과 **같은 정책**을 지난다: 가입에서 거부되는 값이 변경으로는
     * 들어오는 길을 두지 않는다.
     *
     * **성공하면 다시 로그인해야 한다**(D-17E-17). 세션을 새로 내주지 않는 것은 이 use case 가
     * 세션을 만드는 포트를 쥐지 않기 때문이고, 그 선택이 주는 것은 ⓐ 위 ⓐ 의 단언이 그대로 서는
     * 것과 ⓑ 자격이 바뀐 순간 그 계정의 세션이 **예외 없이** 끊긴다는 것이다.
     */
    fun changePassphrase(
        account: AccountId,
        current: ClearPassphrase,
        replacement: ClearPassphrase,
    ): PassphraseChangeOutcome =
        // 꼴 거부가 **먼저**라 틀린 입력에 KDF 가 돌지 않는다 — 그 순서를 식의 모양이 든다.
        if (!signUpPolicy.accepts(replacement)) {
            PassphraseChangeOutcome.RefusedShape
        } else {
            val now = clock.now()
            reconfirm(account, current, now)
                ?.let { verified ->
                    when (writes.replacePassphrase(account, verified, hasher.hash(replacement), now)) {
                        SelfWrite.Applied -> PassphraseChangeOutcome.Changed
                        SelfWrite.CredentialMoved, SelfWrite.Contended -> PassphraseChangeOutcome.Refused
                    }
                } ?: PassphraseChangeOutcome.Refused
        }

    /**
     * 탈퇴 요청(D-17E-1 의 ①) — 현재 값 재확인 → **닫고 전체 폐기**. 지우는 것은 이 경로가
     * 아니라 소유자 레인이다(출하 프로세스에 파기 능력을 두지 않는다).
     *
     * 닫기는 **되돌릴 수 없다**(V33 의 트리거). 그래서 재확인이 오조작 방지가 아니라 권한
     * 경계다 — 세션만 훔친 쪽이 계정을 파기시킬 수 있으면 그것은 파괴 경로다.
     */
    fun requestWithdrawal(
        account: AccountId,
        current: ClearPassphrase,
    ): WithdrawalOutcome =
        clock.now().let { now ->
            reconfirm(account, current, now)
                ?.let { verified ->
                    when (writes.close(account, verified, now)) {
                        SelfWrite.Applied -> WithdrawalOutcome.Closed
                        SelfWrite.CredentialMoved, SelfWrite.Contended -> WithdrawalOutcome.Refused
                    }
                } ?: WithdrawalOutcome.Refused
        }

    /**
     * 현재 비밀 문구 재확인 — 통과하면 **검증 때 읽은 해시**를 낸다(쓰기의 행 조건이 될 값이다).
     *
     * 실패는 **로그인과 같은 계수·잠금**이다(D-17E-8): 재확인을 두드려 비밀 문구를 찾는 길이
     * 로그인보다 싸면 안 된다. 잠금 확인이 검증보다 앞인 것도 로그인과 같다.
     *
     * 읽은 스냅숏은 **조기 거부의 입력**일 뿐이고 판정의 정본은 쓰기 포트의 행 조건이다 — 느린
     * KDF 가 도는 사이에 자격이 바뀌거나 잠길 수 있다(로그인의 사유 그대로).
     */
    private fun reconfirm(
        account: AccountId,
        current: ClearPassphrase,
        now: Instant,
    ): PassphraseHash? {
        val snapshot = accounts.byId(account) ?: return null
        return when {
            snapshot.lockedUntil?.isAfter(now) == true -> {
                null
            }

            !hasher.verify(current, snapshot.hash) -> {
                accounts.registerFailure(account, policy.maxFailedAttempts, now.plus(policy.lockWindow))
                null
            }

            else -> {
                snapshot.hash
            }
        }
    }
}
