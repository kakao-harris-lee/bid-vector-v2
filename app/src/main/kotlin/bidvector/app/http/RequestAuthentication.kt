package bidvector.app.http

import bidvector.sharedkernel.AccountId
import jakarta.servlet.Filter
import jakarta.servlet.FilterChain
import jakarta.servlet.ServletRequest
import jakarta.servlet.ServletResponse
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse

/**
 * 인증 경로 하나의 판정 — 통과면 audit 주체 라벨을 함께 낸다. 거부의 **사유를 나누지
 * 않는다**(D-6A1-6): 자격이 없는 것과 틀린 것이 같은 값이다.
 *
 * [Authenticated.account] 는 **계정을 내는 경로만** 채운다(세션 — M7/7B 계약 D-7B-2). 라벨
 * [Authenticated.subject] 는 감사용 문자열이고, 계정은 그것을 파싱해 얻지 않는다.
 */
sealed interface AuthenticationResult {
    class Authenticated(
        val subject: String,
        val account: AccountId? = null,
    ) : AuthenticationResult

    data object Denied : AuthenticationResult
}

/**
 * 인증 경로 하나 — 요청에서 자기 자격을 찾아 판정한다. **경로를 모른다**(어느 endpoint 인지
 * 보지 않는다): 무인증으로 열리는 자리를 정하는 것은 아래 [RequestAuthenticationFilter] 의
 * 허용 목록 하나다.
 */
interface RequestAuthenticator {
    fun authenticate(request: HttpServletRequest): AuthenticationResult
}

/**
 * **모든 경로 기본 거부 필터 하나**(M7/7D 산출물 4) — 6A-1 의 `OperatorCredentialFilter` 가
 * 지던 자리를 이어받고, 인증 **경로**를 열거가 아니라 **구성**으로 받는다(설계 검토 (1)).
 *
 * **우회 ⑦ — 이 필터는 경로 이름을 모른다.** 등록(`BidVectorApplication`)이 urlPatterns 를
 * 와일드카드 하나로 명시하므로 어떤 새 endpoint 도 이 필터 밖에서 태어나지 않는다. 그리고
 * 두 인증 경로가 **한 등록**에서 판정되므로, 「한쪽 경로만 지나가는 endpoint」라는 상태가
 * 구성상 존재하지 않는다 — 경로를 더해도 이 필터를 지나고, 이 필터는 [OPEN_ROUTES] 밖
 * 전부를 거부한다.
 *
 * **허용 목록은 한 자리뿐이고 집합 등식 test 가 그것을 잠근다**(`BrowserSessionAuthenticationTest`).
 * 비교는 `(메서드, 경로)` **정확 일치**다 — 변형 표기(`/api/session/`·대소문자·경로 매개변수
 * `;a=b`·`/api/./session`)는 이 집합에 들지 못해 **거부 쪽으로** 떨어진다(fail-closed: 허용
 * 목록의 불일치는 401 이고, 그 반대 방향의 사고가 없다).
 *
 * 실패 응답은 6A-1 과 **같은 모양**이다 — 401 [ErrorBody] 하나이고, 세션·CSRF·자격 헤더 중
 * 무엇이 어긋났는지 말하지 않는다.
 */
class RequestAuthenticationFilter(
    private val authenticators: List<RequestAuthenticator>,
    publicFreshnessEnabled: Boolean = false,
) : Filter {
    /**
     * 이 등록이 실제로 여는 집합 — 생성 시점에 **한 번** 정해지고 요청마다 다시 계산되지 않는다.
     * 기본값이 **닫힘**인 이유가 Codex r1 ① 이다: 기존 운영 host 에서 `prod-deploy.sh` 는 nginx
     * 조각을 바꾸지 않으므로, 앱만 먼저 반입되면 공개 GET 이 **상한 없는 `location /`** 로 열린다.
     * 속성을 꺼짐으로 두면 그 순간 그 경로는 401 이고, 여는 걸음은 nginx 적용 **뒤에** 따로 온다
     * (runbook §9.7). 순서를 문서가 아니라 **조립**이 강제한다.
     */
    private val openRoutes: Set<String> = openRoutes(publicFreshnessEnabled)

    init {
        require(authenticators.isNotEmpty()) {
            "인증 경로가 하나도 없는 등록은 모든 요청을 거부한다 — 조립 오류다"
        }
    }

    override fun doFilter(
        request: ServletRequest,
        response: ServletResponse,
        chain: FilterChain,
    ) {
        val httpRequest = request as HttpServletRequest
        val httpResponse = response as HttpServletResponse
        // 계정 속성은 **이 판정만** 적는다 — 앞서 놓인 값이 있으면 판정 전에 지운다(fail-closed).
        httpRequest.removeAttribute(AUTHENTICATED_ACCOUNT_ATTRIBUTE)

        if (openRoutes.contains(routeOf(httpRequest))) {
            // 로그인 자체는 아직 주체가 없다 — audit 행은 남고 라벨은 실패와 같은 값이다
            // (주체가 아니라 「신원 없음」을 뜻한다. 그 요청의 결과는 상태 코드가 가른다).
            httpRequest.setAttribute(AUDIT_SUBJECT_ATTRIBUTE, UNAUTHENTICATED_SUBJECT)
            chain.doFilter(request, response)
            return
        }

        // `filterIsInstance` 를 쓰지 않는다 — reified inline 이라 stdlib(`_Sequences.kt`)의 람다
        // 클래스가 이 모듈 아카이브에 복사되고 `jarContentGate` 가 「게이트를 통과한 소스가
        // 아니다」로 끊는다(실측 — `ManagementSurface` 가 같은 자리에서 같은 이유로 `as?` 를 쓴다).
        // `firstNotNullOfOrNull` 의 람다는 이 파일의 것이고, **첫 통과에서 멈춘다**(자격 헤더가
        // 통과하면 세션 조회 트랜잭션이 아예 열리지 않는다).
        val granted =
            authenticators.firstNotNullOfOrNull {
                it.authenticate(httpRequest) as? AuthenticationResult.Authenticated
            }

        if (granted == null) {
            httpRequest.setAttribute(AUDIT_SUBJECT_ATTRIBUTE, UNAUTHENTICATED_SUBJECT)
            writeUnauthenticated(httpRequest, httpResponse)
            return
        }

        httpRequest.setAttribute(AUDIT_SUBJECT_ATTRIBUTE, granted.subject)
        granted.account?.let { httpRequest.setAttribute(AUTHENTICATED_ACCOUNT_ATTRIBUTE, it) }
        chain.doFilter(request, response)
    }

    /**
     * DispatcherServlet 밖(Spring MVC 진입 전)이라 [GlobalErrorHandler] 를 지나지 않는다 —
     * 이 필터 자신이 [ErrorBody] 형태로 직접 응답한다(6A-1 과 같은 자리, 같은 함수).
     */
    private fun writeUnauthenticated(
        request: HttpServletRequest,
        response: HttpServletResponse,
    ) {
        val correlationId = request.getAttribute(CORRELATION_ID_ATTRIBUTE) as? String ?: "unknown"
        response.status = HttpServletResponse.SC_UNAUTHORIZED
        response.contentType = "application/json"
        response.characterEncoding = "UTF-8"
        response.writer.write(ErrorMapping.unauthenticated(correlationId).toJson())
    }

    /**
     * **조립 실측용 창**(M7/7D) — 꽂힌 인증 경로 그대로다. 구성으로 받는 자리는 「다른 몸통을
     * 꽂을 수 있다」는 뜻이므로(`app.injection.carrier-exemptions` 의 둘째 쌍), 출하 조립에
     * **실제로** 무엇이 꽂혔는지를 test 가 등식으로 재야 한다. `internal` 이라 모듈 밖에서는
     * 보이지 않고, production 의 어느 코드도 이 값을 읽지 않는다.
     *
     * **타입 이름을 여기서 만들지 않는다** — `javaClass.name` 은 반사 접근이고 production 전
     * 층의 반사는 등재 쌍만 허용된다(`collection.reflection.*` 게이트). 이름이 필요한 쪽은
     * test 이므로 그 계산을 test 에 둔다.
     */
    internal val configuredAuthenticators: List<RequestAuthenticator> get() = authenticators

    /**
     * **조립 실측용 창** — 이 등록이 실제로 여는 집합이다. [configuredAuthenticators] 와 같은
     * 사유로 둔다: 열리는 범위를 구성으로 받는 자리는 「다른 값을 꽂을 수 있다」는 뜻이므로,
     * 출하 조립에 **실제로** 무엇이 열렸는지를 test 가 등식으로 재야 한다. production 의 어느
     * 코드도 이 값을 읽지 않는다.
     */
    internal val configuredOpenRoutes: Set<String> get() = openRoutes

    companion object {
        /** audit 주체 라벨 — 신원이 없는 요청(실패·로그인 시도) 전부가 이 값이다. */
        const val UNAUTHENTICATED_SUBJECT = "unauthenticated"

        /** 속성과 무관하게 늘 열린 둘 — 열려도 본문 검증에 걸려 통과하지 않는다. */
        val ALWAYS_OPEN_ROUTES: Set<String> = setOf("POST /api/session", "POST $ACCOUNTS_PATH")

        /** 속성이 켜질 때만 더해지는 셋째 — 이 저장소의 **유일한 무인증 200** 이다. */
        val PUBLIC_FRESHNESS_ROUTE: String = "GET ${PublicRoutes.DATA_FRESHNESS}"

        /**
         * **무인증으로 열리는 자리 전부** — 열거는 이 함수가 유도하고, 집합 등식 test 가 두 상태를
         * 각각 잠근다(그 밖 모든 등록 매핑이 401 이라는 것은 전수 probe 가 든다).
         *
         * 집합을 생성자로 받지 않는 이유: 받으면 「무엇이 열리는가」가 조립마다 달라질 수 있는
         * **새 값 획득 축**이 된다. **Boolean 하나**만 받으면 켜고 끄는 자유뿐이고 열거는 여기
         * 하나로 남는다.
         *
         * M7/7D 의 계약은 「로그인 endpoint 만」이었다. **M15/15B 가 둘째 자리를 열었다** —
         * 열린 가입(`POST /api/accounts`, 운영자 지시 2026-11-21 「초대 코드 + 운영자 승인 없이
         * 바로 가입」). 그 경로가 여는 것은 **계정 생성 하나**다: 그 뒤의 모든 요청은 다시 이
         * 필터를 지나고, 가입이 낸 세션도 쿠키 인증 경로로 판정된다.
         *
         * **M17/17M 이 셋째 자리를 열었고 그것은 앞의 둘과 종류가 다르다** — 이 저장소의 첫
         * **무인증 200** 이다(앞의 둘은 열린 뒤에도 본문 검증에 걸려 통과하지 않는다). 그래서
         * 전수 probe 가 「무인증 200」과 「그 밖의 비-401」을 **따로** 센다(계약 D-12): 한 집합만
         * 늘리면 뒤에 누가 쓰기 경로를 무인증 200 으로 열어도 같은 집합 안이라 조용하다.
         * 그 경로가 여는 것은 **읽기 하나**이고 질의 인자도 쓰기도 없다
         * ([PublicDataFreshnessController] · 공개 칸은 갈래 이름과 판정 둘). 그리고 그 셋째는
         * **기본으로 닫혀 있다** — 여는 사유와 순서는 생성자 쪽 [openRoutes] 주석에 있다.
         */
        fun openRoutes(publicFreshnessEnabled: Boolean): Set<String> =
            if (publicFreshnessEnabled) ALWAYS_OPEN_ROUTES + PUBLIC_FRESHNESS_ROUTE else ALWAYS_OPEN_ROUTES

        fun routeOf(request: HttpServletRequest): String = "${request.method} ${request.requestURI}"
    }
}
