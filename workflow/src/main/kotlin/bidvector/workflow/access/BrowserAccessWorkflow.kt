package bidvector.workflow.access

import bidvector.sharedkernel.AccountId
import bidvector.workflow.strategy.Clock
import java.time.Instant

/** 상태를 바꾸는 요청인가 — 판정은 호출부(HTTP 층)가 메서드로 하고, 효과는 이 use case 가 진다. */
sealed interface CsrfDemand {
    /** 읽기 메서드 — CSRF 를 요구하지 않는다. */
    data object Exempt : CsrfDemand

    /** 상태를 바꾸는 메서드 — 헤더로 제시된 값이 **이 세션의 것**이어야 한다(없으면 거부). */
    class Required(
        val presented: CsrfStamp?,
    ) : CsrfDemand
}

/** 로그인 결과 — 거부의 **사유를 나누지 않는다**(D-6A1-6 의 규율: 401 하나). */
sealed interface SignInOutcome {
    class Granted(
        val session: IssuedSession,
    ) : SignInOutcome

    data object Refused : SignInOutcome
}

/**
 * 열린 가입의 결과(M15/15B) — **거부의 사유를 나눈다.** 로그인([SignInOutcome])과 반대인 것이
 * 의도다: 로그인에서 사유를 나누면 「그 계정이 있다」가 새지만, 가입은 그 사실을 **말해야 하는**
 * 자리다(이미 쓰는 이름을 쓸 수 없다는 것은 어느 가입 화면에서나 보이는 사실이다). 형식 거부를
 * 칸별로 가르는 것도 같은 이유다 — 화면이 어느 칸 옆에 문장을 둘지 알아야 한다.
 */
sealed interface SignUpOutcome {
    class Granted(
        val session: IssuedSession,
    ) : SignUpOutcome

    /** 아이디의 길이·글자가 정책 밖이다. */
    data object RefusedLoginNameShape : SignUpOutcome

    /** 비밀번호가 하한에 못 미치거나 바이트 상한을 넘는다. */
    data object RefusedPassphraseShape : SignUpOutcome

    /** 그 이름의 계정이 이미 있다 — **다른 정보를 함께 내지 않는다**(누가 언제 만들었는지 0). */
    data object RefusedDuplicate : SignUpOutcome

    /**
     * 계정은 만들어졌는데 세션이 서지 않았다(경합·자격 이동). 가입자는 로그인으로 들어올 수
     * 있으므로 **계정을 지우지 않는다** — 권한이 새는 방향이 아니다.
     */
    data object SessionUnavailable : SignUpOutcome
}

/** 요청 인증 결과. */
sealed interface AccessVerdict {
    class Granted(
        val account: AccountId,
        val stamp: CsrfStamp,
    ) : AccessVerdict

    data object Denied : AccessVerdict
}

/** 발급된 세션 — 쿠키에 실릴 값과 화면에 줄 CSRF 값, 그리고 절대 만료 시각. */
class IssuedSession(
    val key: BrowserSessionKey,
    val stamp: CsrfStamp,
    val absoluteExpiresAt: Instant,
)

/**
 * 살아 있는 세션의 보고 — 「지금 내 세션」 조회가 돌려주는 것. 쿠키를 **이미 쥔** 호출자만
 * 얻을 수 있고(인자가 세션 값이다) 새 권한을 만들지 않는다.
 */
class SessionDescription(
    val stamp: CsrfStamp,
    val absoluteExpiresAt: Instant,
)

/**
 * 브라우저 접근 use case(M7/7D) — 로그인·요청 인증·로그아웃. **세션을 만드는 유일한 자리**다
 * ([NewBrowserSession] 의 생성자가 `internal` 이라 이 모듈 밖에서는 만들 수 없고, 이 모듈
 * 안에서 만드는 함수는 [signIn] 하나다 — (2b) 값 획득 축의 핵).
 *
 * 거부는 전부 같은 모양이다 — 계정 부재·잠금·해시 불일치·세션 부재·폐기·만료·CSRF 불일치가
 * 호출부에 구분되어 나가지 않는다(사유를 나누면 무엇이 존재하는지가 새어 나간다).
 *
 * **인증 뒤에 자기 계정에 하는 일은 여기 없다** — [AccountSelfService] 다(전체 세션 종료 ·
 * 17E 가 더할 비밀 문구 변경·탈퇴 요청). 그 class 는 세션을 만드는 포트를 받지 않으므로 위의
 * 「[signIn] 하나」 단언이 그 표면이 늘어도 그대로 선다.
 */
class BrowserAccessWorkflow(
    private val accounts: AccountStorePort,
    private val sessions: BrowserSessionStorePort,
    private val completion: SignInCompletionPort,
    private val signUps: AccountSignUpPort,
    private val hasher: PassphraseHasher,
    private val keys: BrowserSessionKeySource,
    private val clock: Clock,
    private val policy: BrowserAccessPolicyData,
    private val signUpPolicy: SignUpPolicyData,
) {
    /**
     * 열린 가입(M15/15B) — 만들고 **곧바로 로그인 세션을 낸다**. 초대 코드도 운영자 승인도 없다
     * (운영자 지시 2026-11-21, 테스트 단계 진입용).
     *
     * **발급은 [signIn] 과 같은 자리다**([issue]) — 세션을 만드는 함수가 둘이 되면 한쪽만 고쳐지는
     * 날이 온다(기존 세션 폐기·CSRF 유도·절대 창이 그 안에 있다).
     *
     * 순서가 정해져 있다: ⓐ 형식 → ⓑ 해시 → ⓒ 삽입 → ⓓ 발급. 형식이 해시보다 **앞**인 것은
     * 비용 때문이다(틀린 입력에 KDF 를 돌리지 않는다). 남용 상한은 이 use case 가 아니라 HTTP 층이
     * 진다 — 그 키가 원격 주소라 도메인 어휘가 아니다(`SignUpThrottle`).
     */
    fun signUp(
        login: LoginName,
        clear: ClearPassphrase,
    ): SignUpOutcome =
        // 거부의 갈래 셋이 **한 표**에 선다(`signIn` 과 같은 모양) — 반환 자리가 하나뿐이라
        // 「한 갈래만 다르게 끝내는」 편집이 눈에 띈다.
        when {
            !signUpPolicy.accepts(login) -> {
                SignUpOutcome.RefusedLoginNameShape
            }

            !signUpPolicy.accepts(clear) -> {
                SignUpOutcome.RefusedPassphraseShape
            }

            else -> {
                opened(login, hasher.hash(clear))
            }
        }

    /**
     * 이름이 비어 있으면 행을 세우고 세션까지 낸다. 막 만든 행이라 잠금이 없고 자격이 그대로지만
     * **조건부 확정을 그대로 지난다** — 조건을 건너뛰는 둘째 경로를 두지 않는다.
     */
    private fun opened(
        login: LoginName,
        hash: PassphraseHash,
    ): SignUpOutcome {
        val account = signUps.insertIfAbsent(login, hash) ?: return SignUpOutcome.RefusedDuplicate
        return issue(AccountSnapshot(account, hash, null), clock.now())
            ?.let { SignUpOutcome.Granted(it) }
            ?: SignUpOutcome.SessionUnavailable
    }

    /**
     * 로그인 — 잠금 확인 → 해시 검증 → **재발급**. 실패는 계수를 올리고 상한에서 잠근다.
     *
     * 잠금 확인이 해시 검증보다 **앞**이다: 잠긴 동안에는 올바른 값에도 거부해야 하고,
     * 그 사이의 시도는 계수를 더 올리지 않는다(잠금 창이 겹겹이 길어지지 않는다).
     *
     * **읽은 뒤의 상태 변화를 전제한다**(code-review r1 H-1 · verifier r1 F1). 해시 검증은 느리고,
     * 그 사이에 다른 요청이 계수를 올리거나 잠금을 걸 수 있고 **운영자가 비밀 문구를 교체할 수도
     * 있다**. 그래서 이 함수가 읽은 스냅숏은 **조기 거부의 입력**일 뿐이고, 상태를 바꾸는 두
     * 자리는 포트의 **조건부 갱신**이다. 성공 경로는 확정 포트의 결과를 보고 끝낸다: 자격이
     * 바뀌었거나 잠겼으면 거부한다(늦은 성공 하나가 방금 걸린 잠금을 풀지 않고, **교체된
     * 비밀 문구의 옛 값이 교체 뒤에 세션을 받지 않는다**).
     */
    fun signIn(
        login: LoginName,
        clear: ClearPassphrase,
    ): SignInOutcome {
        val now = clock.now()
        val account = accounts.byLogin(login)
        // 거부의 갈래 셋(계정 부재·잠금·불일치)이 **같은 결과**라 한 표로 둔다 — 반환 자리가
        // 하나뿐이라 「한 갈래만 다르게 끝내는」 편집이 눈에 띈다.
        return when {
            account == null -> {
                SignInOutcome.Refused
            }

            isLocked(account, now) -> {
                SignInOutcome.Refused
            }

            !hasher.verify(clear, account.hash) -> {
                accounts.registerFailure(account.id, policy.maxFailedAttempts, now.plus(policy.lockWindow))
                SignInOutcome.Refused
            }

            else -> {
                issue(account, now)?.let { SignInOutcome.Granted(it) } ?: SignInOutcome.Refused
            }
        }
    }

    /**
     * 요청 인증 — 세션이 살아 있고 CSRF 요구가 충족되면 통과시키고 **유휴 시한을 민다**.
     *
     * 유휴 시한은 절대 시한을 넘지 못한다([idleDeadline]) — 밀기만으로 세션이 영구해지는
     * 길이 없다.
     */
    fun authenticate(
        key: BrowserSessionKey,
        demand: CsrfDemand,
    ): AccessVerdict {
        val now = clock.now()
        val session = sessions.byDigest(key.digest())
        return when {
            session == null -> {
                AccessVerdict.Denied
            }

            !isLive(session, now) -> {
                AccessVerdict.Denied
            }

            !csrfSatisfied(session, demand) -> {
                AccessVerdict.Denied
            }

            else -> {
                sessions.touch(session.digest, now, idleDeadline(now, session.absoluteExpiresAt))
                AccessVerdict.Granted(session.account, key.deriveStamp())
            }
        }
    }

    /**
     * 「지금 내 세션」 — **밀지 않는다**(읽기다). 살아 있지 않으면 null 이고, CSRF 값은 쥔
     * 세션 값에서 다시 유도한다(새로고침 뒤에도 화면이 그 값을 받을 수 있는 이유).
     */
    fun describe(key: BrowserSessionKey): SessionDescription? {
        val now = clock.now()
        return sessions
            .byDigest(key.digest())
            ?.takeIf { isLive(it, now) }
            ?.let { SessionDescription(key.deriveStamp(), it.absoluteExpiresAt) }
    }

    /** 로그아웃 — **서버 쪽 폐기**다(쿠키를 지우는 것으로 끝내지 않는다). */
    fun signOut(key: BrowserSessionKey) {
        sessions.revoke(key.digest(), clock.now())
    }

    /**
     * 로그인은 늘 **새 값**을 발급하고 그 계정의 기존 세션을 전부 폐기한다 — 제시된 쿠키를
     * 승격시키는 경로가 아예 없으므로 세션 고정(우회 ⑤)이 구조로 성립하지 않는다.
     *
     * 자격 확인·실패 초기화·폐기·등록은 포트 **한 호출**이다([SignInCompletionPort.complete]) —
     * 그 안에서 한 트랜잭션이고, **검증 때 읽은 자격이 그대로일 때만** 성립한다. `null` 은
     * 「그 사이에 자격이 바뀌었거나 잠겼다」이고 호출부는 그것을 거부로 읽는다.
     *
     * 발급 값은 조건이 성립하기 **전에** 만든다 — 성립하지 않으면 그 값은 어디에도 저장되지
     * 않고 버려진다(난수 하나를 버리는 비용이 조건 판정을 뒤로 미루는 것보다 싸다).
     */
    private fun issue(
        account: AccountSnapshot,
        now: Instant,
    ): IssuedSession? {
        val key = keys.newKey()
        val stamp = key.deriveStamp()
        val absoluteExpiresAt = now.plus(policy.absoluteWindow)
        val written =
            completion.complete(
                NewBrowserSession(
                    digest = key.digest(),
                    account = account.id,
                    csrfDigest = stamp.digest(),
                    startedAt = now,
                    idleExpiresAt = idleDeadline(now, absoluteExpiresAt),
                    absoluteExpiresAt = absoluteExpiresAt,
                ),
                verified = account.hash,
                at = now,
            )
        // **소진 `when`** — 거부의 사유가 늘면 컴파일이 이 자리를 먼저 가리킨다. 밖으로 나가는
        // 결과는 셋 다 같지만(401 하나), 그 사실을 이름을 지워서가 아니라 **여기서 접어서**
        // 만든다. 관측이 필요해지면 붙일 자리도 여기 하나다(code-review r4 L-1).
        return when (written) {
            SignInWrite.Applied -> IssuedSession(key, stamp, absoluteExpiresAt)
            SignInWrite.CredentialMoved, SignInWrite.Contended -> null
        }
    }

    private fun isLocked(
        account: AccountSnapshot,
        now: Instant,
    ): Boolean = account.lockedUntil?.isAfter(now) ?: false

    private fun isLive(
        session: BrowserSessionSnapshot,
        now: Instant,
    ): Boolean =
        session.revokedAt == null &&
            session.idleExpiresAt.isAfter(now) &&
            session.absoluteExpiresAt.isAfter(now)

    private fun csrfSatisfied(
        session: BrowserSessionSnapshot,
        demand: CsrfDemand,
    ): Boolean =
        when (demand) {
            CsrfDemand.Exempt -> {
                true
            }

            is CsrfDemand.Required -> {
                val presented = demand.presented
                presented != null && session.csrfDigest.matches(presented.digest())
            }
        }

    /**
     * `minOf` 를 쓰지 않는다 — 그 함수는 `kotlin.comparisons` 를 끌어오고, 이 모듈의 바깥 참조
     * 허용 집합은 **관측과 양방향 등식**이라 그 한 줄이 집합을 늘린다. 같은 판정을 `java.time`
     * 의 비교로 한다(이미 쓰는 패키지다).
     */
    private fun idleDeadline(
        now: Instant,
        absoluteExpiresAt: Instant,
    ): Instant {
        val candidate = now.plus(policy.idleWindow)
        return if (candidate.isBefore(absoluteExpiresAt)) candidate else absoluteExpiresAt
    }
}
