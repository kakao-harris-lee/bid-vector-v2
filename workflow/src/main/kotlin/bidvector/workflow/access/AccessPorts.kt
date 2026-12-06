package bidvector.workflow.access

import bidvector.sharedkernel.AccountId
import java.time.Instant

/**
 * 브라우저 접근의 포트 — **요청 경로와 운영자 명령 경로를 두 포트로 가른다**(M7/7D 설계 검토 (1)).
 *
 * 왜 둘인가: 요청 경로가 계정을 **만들거나 해시를 바꿀 수 있으면** 그것은 인증 결함 하나가
 * 계정 탈취로 번지는 경로다. 포트를 가르면 그 능력이 타입으로 없다 — 그리고 같은 경계를 DB
 * 권한이 한 겹 더 진다(V20: 앱 역할은 `account` 에 INSERT 가 없고 UPDATE 는 실패 계수·잠금
 * 두 열에만 있다).
 */
interface AccountStorePort {
    /** 로그인 식별자로 한 계정을 읽는다 — 없으면 null(지어내지 않는다). */
    fun byLogin(login: LoginName): AccountSnapshot?

    /**
     * 식별자로 한 계정을 읽는다 — 인증이 **이미 낸** 주체로만 부른다(M17/17E).
     *
     * 새 권한이 아니다: 이 식별자를 쥐려면 그 계정의 세션이 있어야 하고, 돌려주는 것은
     * [byLogin] 과 같은 스냅숏이다. **닫힌 계정은 없는 것으로 읽는다**(R-2) — 닫힌 뒤에는
     * 세션이 전부 폐기되어 닿을 길이 먼저 막히지만, 겹을 둘로 둔다.
     */
    fun byId(account: AccountId): AccountSnapshot?

    /**
     * 실패 하나를 적는다 — 계수를 **하나 올리고**, 그 올린 값이 [attemptLimit] 에 닿으면 같은
     * 갱신에서 [lockUntil] 까지 싣는다.
     *
     * **「올린다」이지 「이 값으로 둔다」가 아니다**(code-review r1 H-1). 읽은 값에 더해 절대값을
     * 쓰면 ⓐ 동시 실패 K 건이 전부 같은 값을 읽어 계수가 1 만 오르고 ⓑ 느린 검증 뒤에 늦게
     * 끝난 요청이 그 사이 걸린 잠금을 덮어 지운다. 구현은 두 효과를 **한 문장**에 담아 그
     * 창을 없앤다 — 상한 아래면 잠금 열은 자기 값을 유지해야 한다.
     *
     * **갱신 시각을 받지 않는다** — V20 의 앱 역할은 `account` 의 `updated_at` 에 UPDATE 권한이
     * 없다(그 열은 운영자 명령의 사건을 적는다). 서명에 없으면 그 열을 쓰는 코드가 생길 수 없다.
     */
    fun registerFailure(
        account: AccountId,
        attemptLimit: Int,
        lockUntil: Instant,
    )
}

/**
 * 로그인 성공의 **확정** — 계정과 세션 **두 표에 걸친 한 단위**라 어느 한쪽 저장 포트에도 두지
 * 않는다. 그 경계가 곧 결함의 자리였다(verifier r1 F1): 자격 확인과 세션 등록이 서로 다른
 * 트랜잭션이면 그 사이에 비밀 문구 교체가 끼어들어, **옛 값으로 시작한 로그인이 교체 뒤에
 * 세션을 받는다**(그리고 그 세션이 교체의 「전부 폐기」를 지나 유일하게 살아남는다).
 */
sealed interface SignInWrite {
    /** 세션이 열렸다. */
    data object Applied : SignInWrite

    /** 검증 때 읽은 자격이 더 이상 그 계정의 자격이 아니거나, 그 사이에 잠겼다. */
    data object CredentialMoved : SignInWrite

    /**
     * **경합** — 계정 행 잠금을 대기 상한 안에 얻지 못했다(code-review r4 L-1). 거부의 결과는
     * 다른 갈래와 같은 401 이지만, 사유가 「틀린 비밀 문구」와 **섞이지 않게** 이름을 남긴다.
     * 아직 이 이름을 기록하는 소비자는 없다 — 저장 층은 로그를 쓸 수 없고, 받는 자리는 관측이
     * 가능한 위층이다(알려진 제한으로 등재).
     */
    data object Contended : SignInWrite
}

interface SignInCompletionPort {
    /**
     * 한 트랜잭션에서 ⓐ 계정 행을 **잠그며** 실패 계수·잠금을 비우고 ⓑ 그 계정의 기존 세션을
     * 폐기하고 ⓒ [session] 을 등록한다.
     *
     * ⓐ 는 **[verified] 가 아직 그 계정의 자격이고, [at] 기준으로 잠겨 있지 않을 때만** 성립한다.
     * 성립하지 않으면 **아무것도 쓰지 않고** [SignInWrite.CredentialMoved] 다 — 호출부는 그
     * 로그인을 거부한다. 계정 행 잠금을 대기 상한 안에 얻지 못하면 [SignInWrite.Contended] 이고,
     * 그것도 거부지만 **사유가 다르다**(code-review r4 L-1).
     *
     * 자격 비교는 코드가 아니라 **행 조건**이다. 제시값이 섞이지 않고(양쪽 다 이미 저장된 자격)
     * 그래서 이것은 인증이 아니라 **판 확인**이다 — 상수 시간이 필요한 자리가 아니고,
     * [PassphraseHash] 에 비교를 더하지 않아도 되는 이유이기도 하다.
     *
     * ⓐ 가 거는 행 잠금이 **동시 로그인 둘과 비밀 문구 교체를 이 단위와 직렬화한다**
     * (code-review r2 M-1): 뒤에 선 쪽은 잠금이 풀린 뒤 **새 스냅숏**으로 ⓑ 를 돌아 앞사람이
     * 방금 연 세션을 보고 폐기한다. 한 계정에 살아 있는 세션은 늘 하나다.
     */
    fun complete(
        session: NewBrowserSession,
        verified: PassphraseHash,
        at: Instant,
    ): SignInWrite
}

/**
 * 인증된 계정이 **자기 자격에** 하는 쓰기의 결과(M17/17E) — [SignInWrite] 와 같은 세 갈래다.
 * 같은 조건(자격이 그대로 · 잠기지 않음 · 행 잠금을 상한 안에 얻음) 위에 서기 때문이다.
 */
sealed interface SelfWrite {
    data object Applied : SelfWrite

    /** 그 사이에 자격이 바뀌었거나 잠겼거나 **계정이 닫혔다**. */
    data object CredentialMoved : SelfWrite

    /** 계정 행 잠금을 대기 상한 안에 얻지 못했다. */
    data object Contended : SelfWrite
}

/**
 * 계정 보안 자기 관리의 쓰기 둘(M17/17E) — 비밀 문구 변경과 닫기.
 *
 * **이 포트가 요청 경로에 해시 교체 능력을 들인다.** 그래서 [AccountProvisioningPort.replaceHash]
 * 와 무엇이 다른지가 이 포트의 전부다: 두 메서드 다 **[verified] 를 받고**, 구현은 「지금 저장된
 * 자격이 바로 그 값일 때만」이라는 **행 조건** 아래 쓴다. 즉 세션을 훔친 쪽은 현재 비밀 문구를
 * 모르면 아무것도 바꾸지 못한다(우회 ⑤ — 재확인은 화면이 아니라 서버가 요구한다). 운영자 경로에는
 * 그 조건이 없고, 그래서 그쪽은 여전히 소유자 연결 전용이다.
 *
 * **계정을 고를 수 없다**: 받는 것이 [LoginName] 이 아니라 인증이 낸 [AccountId] 다.
 *
 * 두 쓰기 모두 **세션 전부 폐기를 같은 트랜잭션에 담는다**(D-17E-8 · D-17E-1). 나누면 자격만
 * 바뀌고 옛 세션이 살아 있는 중간 상태가 커밋된다 — [SignInCompletionPort] 가 셋을 한 호출에
 * 둔 것과 같은 이유다.
 */
interface AccountSelfWritePort {
    /** 자격을 [replacement] 로 바꾸고 그 계정의 세션을 전부 폐기한다. */
    fun replacePassphrase(
        account: AccountId,
        verified: PassphraseHash,
        replacement: PassphraseHash,
        at: Instant,
    ): SelfWrite

    /**
     * 계정을 닫고 그 계정의 세션을 전부 폐기한다. 닫힌 시각은 **DB 가 정한다** — 앱 역할의
     * UPDATE 에는 V33 의 트리거가 `now()` 를 덮어 싣는다(요청이 창을 미래로 밀 수 없다).
     */
    fun close(
        account: AccountId,
        verified: PassphraseHash,
        at: Instant,
    ): SelfWrite
}

/**
 * 운영자 명령 경로 전용 — 계정 생성과 해시 교체. 요청 경로의 조립에는 이 포트의 구현이
 * **들어가지 않는다**(배선이 소유자 연결 위에서만 만든다, `JdbcRetentionStore` 선례).
 */
interface AccountProvisioningPort {
    /**
     * 그 이름의 계정이 이미 있는가 — 「같은 이름이면 거부」의 판정 입력이다.
     *
     * **M15/15B 가 술어를 좁혔다.** 앞 판은 `anyExists()`(계정이 하나라도 있는가)였고, 그것이
     * 「운영 계정이 있으면 둘째 계정을 손으로 만들 수 없다」는 뜻이었다 — 가입이 열린 뒤 그 금지는
     * 아무것도 지키지 않는다(가입자가 이미 계정을 만든다). 지켜야 하는 것은 **덮어쓰지 않는 것**
     * 이고 그 조건은 이름 하나다.
     */
    fun existsWithLogin(login: LoginName): Boolean

    fun insert(
        login: LoginName,
        hash: PassphraseHash,
        at: Instant,
    ): AccountId

    /** 해시를 바꾼다 — 그 계정이 없으면 null(만들지 않는다). */
    fun replaceHash(
        login: LoginName,
        hash: PassphraseHash,
        at: Instant,
    ): AccountId?
}

/**
 * 열린 가입이 쓰는 **쓰기 하나**(M15/15B) — 요청 경로가 계정을 만들 수 있게 된 뒤에도
 * **만드는 것 말고는 못 한다**는 사실을 타입이 진다.
 *
 * [AccountProvisioningPort] 와 **다른 포트**로 둔다: 그쪽에는 [AccountProvisioningPort.replaceHash]
 * 가 있고 그것은 계정 탈취의 서명이다 — **조건 없이** 이름 하나로 해시를 바꾼다. 요청 경로의
 * 조립은 그 포트를 받지 않는다.
 *
 * **M17/17E 가 요청 경로에 자격 쓰기를 하나 들였다**([AccountSelfWritePort]) — 그래서 이 문단의
 * 경계는 「요청 경로에 자격 쓰기가 없다」가 아니라 **「조건 없는 자격 쓰기가 없다」**로 좁아졌다.
 * 그쪽 쓰기는 현재 자격을 행 조건으로 요구하므로 인증 결함 하나만으로는 성립하지 않는다.
 * V29·V33 의 열 단위 GRANT 가 같은 경계를 한 겹 더 진다(이 포트가 쓰는 열은 `login_name`·
 * `passphrase_hash` 의 INSERT 뿐이다).
 */
interface AccountSignUpPort {
    /**
     * 그 이름이 비어 있으면 계정을 만들고 식별자를 낸다. **이미 있으면 아무것도 쓰지 않고
     * `null`** 이다 — 「읽어 보고 없으면 쓴다」가 아니라 **한 문장**이라, 같은 이름으로 동시에
     * 들어온 둘 가운데 하나만 성립한다(판정이 코드가 아니라 UNIQUE 제약이다).
     *
     * **시각을 받지 않는다**: V29 가 `created_at`·`updated_at` 에 DEFAULT 를 두고 앱 역할에는 그
     * 열의 INSERT 권한이 없다 — 요청 경로는 계정이 언제 생겼는지를 **고를 수 없다**.
     */
    fun insertIfAbsent(
        login: LoginName,
        hash: PassphraseHash,
    ): AccountId?
}

/**
 * 세션 저장 — **받는 세션 식별 타입이 [BrowserSessionDigest] 하나다.** 쿠키 원문을 받는
 * 서명이 없으므로 「세션 식별자는 해시로만 저장」이 문장이 아니라 타입으로 선다.
 *
 * **여는 서명이 여기 없다**(verifier r1 F1 뒤). 세션을 만드는 쓰기는 자격 확인·기존 세션 폐기와
 * 한 트랜잭션이어야 하므로 [SignInCompletionPort] 하나가 그 셋을 진다 — 이 포트에 `open` 이
 * 남아 있으면 그 단위를 비껴가는 길이 표면에 다시 생긴다.
 */
interface BrowserSessionStorePort {
    fun byDigest(digest: BrowserSessionDigest): BrowserSessionSnapshot?

    fun touch(
        digest: BrowserSessionDigest,
        usedAt: Instant,
        idleExpiresAt: Instant,
    )

    fun revoke(
        digest: BrowserSessionDigest,
        at: Instant,
    )

    /** 한 계정의 **모든** 세션을 폐기한다 — 로그인 재발급과 해시 교체가 함께 쓴다. */
    fun revokeAllOf(
        account: AccountId,
        at: Instant,
    )
}

/** 비밀 문구 해시·검증 — 느린 KDF 는 어댑터의 일이다(workflow 는 알고리즘을 모른다). */
interface PassphraseHasher {
    fun hash(clear: ClearPassphrase): PassphraseHash

    fun verify(
        clear: ClearPassphrase,
        hash: PassphraseHash,
    ): Boolean
}

/** 난수 주입 자리 — 구현이 `SecureRandom` 을 쥐고, 그 주입은 어댑터의 `internal` 주 생성자다. */
interface BrowserSessionKeySource {
    fun newKey(): BrowserSessionKey
}

/**
 * 계정 한 행의 읽기 스냅숏 — 저장 층이 만든다(해시 문면은 [PassphraseHasher] 만 읽는다).
 *
 * **실패 계수를 싣지 않는다**(code-review r1 H-1). 계수를 스냅숏으로 내보내면 「읽어서 더한
 * 값을 되쓰는」 형태가 다시 설 자리가 생긴다 — 그 계산은 [AccountStorePort.registerFailure]
 * 의 한 갱신 안에만 있다. 여기 남는 [lockedUntil] 은 **검증 전 조기 거부**에만 쓰이고,
 * 판정의 정본은 [SignInCompletionPort.complete] 의 조건이다(심층 방어의 바깥 겹).
 */
class AccountSnapshot(
    val id: AccountId,
    val hash: PassphraseHash,
    val lockedUntil: Instant?,
)

/**
 * 새 세션 한 벌 — **생성자가 `internal` 이다.** 이 모듈 밖에서는 세션을 만들 수 없고, 이
 * 모듈 안에서 만드는 자리는 [BrowserAccessWorkflow.signIn] 하나다((2b) 「로그인 use case 밖에서
 * 세션을 만들 수 있으면 없던 권한」의 폐쇄 — `EditSession` 의 `internal constructor` 선례).
 * 만들어도 [SignInCompletionPort] 의 자격 조건을 지나야 행이 된다.
 */
class NewBrowserSession internal constructor(
    val digest: BrowserSessionDigest,
    val account: AccountId,
    val csrfDigest: CsrfDigest,
    val startedAt: Instant,
    val idleExpiresAt: Instant,
    val absoluteExpiresAt: Instant,
)

/** 세션 한 행의 읽기 스냅숏 — 저장 층이 만든다. */
class BrowserSessionSnapshot(
    val digest: BrowserSessionDigest,
    val account: AccountId,
    val csrfDigest: CsrfDigest,
    val lastUsedAt: Instant,
    val idleExpiresAt: Instant,
    val absoluteExpiresAt: Instant,
    val revokedAt: Instant?,
)
