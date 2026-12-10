package bidvector.app

import bidvector.adapters.audit.ApiAuditRow
import bidvector.adapters.audit.ApiAuditStore
import bidvector.adapters.evaluation.UuidCorrelationIdFactory
import bidvector.adapters.strategy.SystemClock
import bidvector.app.http.ApiAuditRecord
import bidvector.app.http.BrowserSessionAuthenticator
import bidvector.app.http.OperatorCredential
import bidvector.app.http.OperatorCredentialAuthenticator
import bidvector.app.http.RequestAuditFilter
import bidvector.app.http.RequestAuthenticationFilter
import bidvector.app.http.SessionCookieWriter
import bidvector.app.http.SignUpThrottle
import bidvector.app.http.SignUpThrottleLog
import bidvector.app.wiring.BrowserAccessExecutor
import bidvector.workflow.access.BrowserAccessPolicyData
import bidvector.workflow.evaluation.CorrelationIdFactory
import bidvector.workflow.strategy.Clock
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.AutoConfigurationExcludeFilter
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.context.TypeExcludeFilter
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.ComponentScan
import org.springframework.context.annotation.FilterType
import org.springframework.core.Ordered
import java.time.Duration
import javax.sql.DataSource

/**
 * 조립 근(D-6A1-4, (2b) 「경계로 처리」) — 이 slice가 저장소 최초로 `main()`을 만든다.
 * 이 클래스 자신은 도메인 값을 만들지 않는다 — 환경변수/설정을 읽어 어댑터·필터를
 * 생성자에 꽂을 뿐이다(v2-지침서 §5 「생성자 주입 DI, 전역 상태·service locator 금지」).
 *
 * **D-6A1-21 실측 전제 — 둘 다 필요한 것이 아니라 `add-mappings=false` 하나가
 * 지탱한다.** `spring.web.resources.add-mappings=false`가 없으면 미매핑 경로가 정적
 * 리소스 핸들러(`add-mappings` 기본값 true가 등록하는 전체 경로 매핑)에 먼저 걸려
 * `sendError()`로 컨테이너의 **별도 ERROR 재디스패치**를 유발한다 — 그 재디스패치는 이
 * 필터 체인 밖이라(`FilterRegistrationBean` 기본 dispatcher가 REQUEST뿐) audit·인증을
 * 모두 우회한다(우회 (1)·(2)가 만나는 자리, D-6A1-21). `spring.mvc.throw-exception-if-
 * no-handler-found=true`는 정적 리소스 핸들러가 비활성화된 뒤 남는 미매핑 경로를
 * `NoHandlerFoundException`으로 만들어 [bidvector.app.http.GlobalErrorHandler]를
 * 지나게 한다 — **실측: 이 값만 빼면 여전히 GREEN이다**(`add-mappings=false`
 * 하나로 이미 같은 REQUEST 디스패치 안에서 끝난다). 그래도 두 값을 함께 둔다 — 정적
 * 리소스 핸들러 재활성 같은 미래 변경에서 `NoHandlerFoundException`으로의 변환을 명시
 * 보장으로 남겨 두는 편이 암묵적 부작용에 기대는 것보다 낫다(비용은 설정 값 한 줄).
 * `RequestAuditFilterTest`(app/src/test)의 D-6A1-21 test와 `ProductionAssemblyAuthAuditTest`가
 * 실제 디스패치 형태를 실측으로 확인한다(가정이 아니라 실측).
 *
 * **D-6A1-27 — 중첩 `@SpringBootApplication`을 스캔에서 뺀다.** 기본 컴포넌트 스캔은
 * `bidvector.app`과 그 하위 전부를 본다 — `bidvector.app.http.HttpTestApplication`
 * (test 전용, 하위 패키지)도 그 범위 안이다. production 조립을 직접 부팅하는
 * `ProductionAssemblyAuthAuditTest`가 이 클래스를 부팅하면 두 `@SpringBootApplication`이
 * 같은 컨텍스트에서 겹쳐 `strategyRepository` 등 bean 이름이 충돌한다(실측 —
 * `BeanDefinitionOverrideException`). 배포되는 jar에는 test 클래스가 없어 이 필터는
 * production 런타임에서 공집합이다 — 순수하게 test 부팅을 여는 변경이다.
 */
@SpringBootApplication
@ComponentScan(
    excludeFilters = [
        // D-6A2b-9 — Boot 기본 `@ComponentScan` 이 늘 거는 필터 둘을 되살린다
        // (`OPEN-6A1-SCAN-FILTER-SIDE-EFFECT`). 명시 `@ComponentScan` 을 쓰면 `@SpringBootApplication`
        // 의 메타 애너테이션이 아니라 **이 선언**이 이긴다 — 중첩 조립을 빼려고 이 애너테이션을
        // 붙이면서 그 둘이 함께 사라졌다. 「오늘 영향이 없다」는 것과
        // 「없어도 된다」는 다르다: 두 필터가 없으면 test 슬라이스 표지(`TypeExcludeFilter`)와
        // 자동 구성 등록 클래스(`AutoConfigurationExcludeFilter`)가 스캔에 섞일 수 있고, 새 컨트롤러·
        // 조립기가 스캔에 들어오는 이 slice 가 그 자리를 닫기에 가장 싸다.
        ComponentScan.Filter(type = FilterType.CUSTOM, classes = [TypeExcludeFilter::class]),
        ComponentScan.Filter(type = FilterType.CUSTOM, classes = [AutoConfigurationExcludeFilter::class]),
        ComponentScan.Filter(type = FilterType.ANNOTATION, classes = [SpringBootApplication::class]),
    ],
)
@EnableConfigurationProperties(
    OperatorCredentialProperties::class,
    AccessCookieProperties::class,
    SignUpThrottleProperties::class,
    PublicFreshnessProperties::class,
)
open class BidVectorApplication {
    @Bean
    open fun clock(): Clock = SystemClock()

    @Bean
    open fun correlationIdFactory(): CorrelationIdFactory = UuidCorrelationIdFactory()

    @Bean
    open fun apiAuditStore(dataSource: DataSource): ApiAuditStore = ApiAuditStore(dataSource)

    /**
     * **모든 경로 기본 거부의 등록 하나**(M7/7D 산출물 4) — 인증 경로 둘이 **이 한 등록**에서
     * 판정된다(설계 검토 (1) 「열거가 아니라 구성」). 그래서 「한쪽 경로만 지나는 endpoint」나
     * 「어느 경로에도 안 걸리고 열린 endpoint」라는 상태가 조립상 존재하지 않는다.
     *
     * 순서는 **자격 헤더 먼저**다: 그 경로는 DB 에 닿지 않으므로, 기계·배치 호출이 세션 조회
     * 트랜잭션을 열지 않고 끝난다(거동은 순서와 무관하다 — 둘 다 거부면 401 하나다).
     *
     * **D-6A1-43** — 환경변수를 읽는 이 자리에서 곧바로 [OperatorCredential.of]로 감싼다.
     * 그 뒤로는 [OperatorCredentialAuthenticator]도, 이 조립 메서드도 raw 자격증명 문자열을
     * 다시 다루지 않는다(`properties.value`는 이 한 줄에서만 참조된다).
     */
    @Bean
    open fun requestAuthenticationFilterRegistration(
        properties: OperatorCredentialProperties,
        browserAccessExecutor: BrowserAccessExecutor,
        sessionCookieWriter: SessionCookieWriter,
        publicFreshnessProperties: PublicFreshnessProperties,
    ): FilterRegistrationBean<RequestAuthenticationFilter> =
        FilterRegistrationBean(
            RequestAuthenticationFilter(
                listOf(
                    OperatorCredentialAuthenticator(OperatorCredential.of(properties.value)),
                    BrowserSessionAuthenticator(browserAccessExecutor, sessionCookieWriter),
                ),
                publicFreshnessEnabled = publicFreshnessProperties.enabled,
            ),
        ).apply {
            urlPatterns = listOf("/*")
            order = Ordered.HIGHEST_PRECEDENCE + 1
        }

    /**
     * 세션 쿠키를 쓰는 빈 — **이 자리에 있는 이유는 패키지 방향**이다(`BrowserAccessWiring` 의
     * 주석): `app.wiring` 이 `app.http` 를 이름 부르면 두 패키지가 순환한다. 조립 근은 이미
     * `app.http` 를 한 방향으로 참조한다.
     *
     * 정책 값(절대 창)과 환경 값(Secure 여부)이 **다른 출처**에서 온다 — 앞은 versioned
     * policy, 뒤는 설정 키다.
     */
    @Bean
    open fun sessionCookieWriter(
        properties: AccessCookieProperties,
        resolvedBrowserAccessPolicy: BrowserAccessPolicyData,
    ): SessionCookieWriter = SessionCookieWriter(properties.cookieSecure, resolvedBrowserAccessPolicy.absoluteWindow)

    /**
     * 열린 가입의 남용 상한(M15/15B) — **이 자리에 있는 이유도 패키지 방향**이다(위 빈과 같다):
     * `app.wiring` 이 `app.http` 를 이름 부르면 두 패키지가 순환한다.
     *
     * **빈 하나**인 것이 중요하다 — 계수가 그 인스턴스의 메모리에 살므로, 요청마다 새로 만들면
     * 상한이 아무것도 세지 않는다.
     *
     * 로거는 러너 레인의 관례대로 **배선이 한 줄 출구를 만들어** 넘긴다(`AccountCommandWiring` 과
     * 같은 형태) — 상한 자신은 로거를 모른다.
     */
    @Bean
    open fun signUpThrottle(
        clock: Clock,
        properties: SignUpThrottleProperties,
    ): SignUpThrottle {
        val logger = LoggerFactory.getLogger(SignUpThrottle::class.java)
        return SignUpThrottle(
            clock = clock,
            attemptsPerWindow = properties.attemptsPerHour,
            window = properties.window,
            trackedAddressLimit = properties.trackedAddressLimit,
            log = SignUpThrottleLog { line -> logger.warn(line) },
        )
    }

    /**
     * `RequestAuditFilter`가 부르는 sink — [ApiAuditRecord](app/http, HTTP 어휘) →
     * [ApiAuditRow](adapters/audit, 저장 어휘) 변환은 이 조립 지점 하나가 진다(두 타입을
     * 합치지 않는다 — app이 adapters의 저장 행 형태를 몰라도 되게 한다).
     */
    @Bean
    open fun requestAuditFilterRegistration(
        clock: Clock,
        correlationIdFactory: CorrelationIdFactory,
        apiAuditStore: ApiAuditStore,
    ): FilterRegistrationBean<RequestAuditFilter> {
        val filter =
            RequestAuditFilter(clock, correlationIdFactory) { record: ApiAuditRecord ->
                apiAuditStore.append(
                    ApiAuditRow(
                        occurredAt = record.occurredAt,
                        subject = record.subject,
                        method = record.method,
                        path = record.path,
                        statusCode = record.status,
                        durationMillis = record.durationMillis,
                        correlationId = record.correlationId,
                    ),
                )
            }
        return FilterRegistrationBean(filter).apply {
            urlPatterns = listOf("/*")
            // 우회 (1)·(2)가 만나는 자리 — 인증 필터보다 바깥(먼저 진입/마지막에 기록).
            order = Ordered.HIGHEST_PRECEDENCE
        }
    }
}

/**
 * 단일 운영자 자격증명 설정 키(D-6A1-9, 「인증 관련」 이름 규율) — 값은 환경변수 주입,
 * 기본값 없음.
 *
 * **실측 — `data class`였을 때 `toString()`이 원문을 그대로 냈다.** Spring은
 * 기동 실패·바인딩 오류·actuator 환경 노출 등에서 `@ConfigurationProperties` 객체를
 * 문자열화해 로그·응답에 낼 수 있다 — 컴파일러가 합성하는 `data class`의 `toString()`이
 * 그 경로로 자격증명 원문을 흘린다(D-6A1-43의 (2b) 값 획득 축 전수에서 이 타입이 누락돼
 * 있었다). 그래서 **`data class`가 아니다** — `equals`/`hashCode`/`copy`/구조 분해도
 * 같이 사라지지만 이 타입은 [OperatorCredentialAuthenticator]에 생성 직후 한 번 읽히고 버려질
 * 뿐이라 필요하지 않다. 재정의하지 않은 `Any.toString()`(클래스명@해시코드)을 그대로
 * 쓴다 — [OperatorCredential]과 같은 근거.
 */
@ConfigurationProperties(prefix = "operator.credential")
class OperatorCredentialProperties(
    val value: String,
)

/**
 * 쿠키의 **환경 값** 하나(정책 값이 아니다 — 정책은 `BROWSER_ACCESS_POLICY` 가 든다).
 * 기본이 `true` 인 이유: 기본값을 「안전한 쪽」에 두면 설정을 잊은 배포가 http 로 쿠키를
 * 흘리지 않는다. 로컬 http 개발 실행만 `bidvector.access.cookie-secure=false` 로 내린다
 * (운영 TLS 는 7F).
 */
@ConfigurationProperties(prefix = "bidvector.access")
class AccessCookieProperties(
    val cookieSecure: Boolean = true,
)

/**
 * 공개 신선도 투영을 **여는 손잡이 하나**(M17/17M · Codex r1 ①) — 정책 데이터가 아니라 환경 값이다.
 *
 * 기본이 **꺼짐**인 이유: 이 경로는 이 저장소의 유일한 **무인증 200** 이고, 남용을 막는 것은 앱이
 * 아니라 reverse proxy 의 요청 상한이다(runbook §9.7 의 nginx 조각). 기존 운영 host 의 반입
 * 스크립트는 nginx 설정을 바꾸지 않으므로, 앱이 먼저 반입되고 조각이 아직 없으면 그 경로가
 * **상한 없는 `location /`** 로 열린다. **다만 운영 조립에서 그 창을 닫는 것은 이 기본값이 아니다** —
 * 운영은 compose 를 겹쳐 싣고 가운데 파일이 같은 키를 참으로 두므로, 이 기본값이 답이 된 적이 없다.
 * 그 창을 닫던 것은 운영 compose 의 **명시적 거짓**이었고 2026-12-07 에 참으로 옮겨졌다(runbook §9.7).
 * 여기 기본값이 지는 것은 **그 키를 아무도 주지 않는 조립**(test·로컬 기동)이다.
 *
 * 왜 「nginx 를 앱이 확인한다」가 아닌가: 앱은 자기 앞의 proxy 설정을 알 수 없고, 조각이 넣는
 * 헤더를 신뢰하는 꼴은 조각이 **없는** host 에서 `location /` 가 클라이언트 헤더를 그대로
 * 통과시키므로 바로 그 상황에서 fail-open 이다.
 *
 * **`data class` 가 아니다** — 이 파일의 다른 설정 타입과 같은 규율이다.
 */
@ConfigurationProperties(prefix = "bidvector.public-freshness")
class PublicFreshnessProperties(
    val enabled: Boolean = false,
)

/**
 * 열린 가입의 **남용 상한 설정**(M15/15B, code-review r1 H-1) — 정책 데이터가 아니라 설정 키다.
 *
 * 왜 versioned policy 가 아닌가: 이 수는 **운영자가 환경에서 올릴 수 있어야 하는 값**이다.
 * 키가 `remoteAddr` 이라 프록시 뒤에서 버킷이 하나가 되고(그 자리의 사유는 [SignUpThrottle] 의
 * KDoc), 그동안 이 손잡이가 「가입이 닫혔다」를 푸는 유일한 길이다. 정책 데이터였다면 그 수를
 * 바꾸는 데 배포가 필요하다.
 *
 * 기본값이 **30** 인 것은 계약의 10 보다 넉넉한 쪽을 고른 결과다 — 전역 버킷에서 10 은 열 번의
 * 싸구려 요청으로 한 시간을 닫는다. 창은 **속성 이름이 정한다**(`attempts-per-hour`).
 *
 * **`data class` 가 아니다** — 합성 `toString()` 은 여기서 해롭지 않지만, 이 파일의 다른 설정
 * 타입과 같은 규율을 지킨다(바인딩 실패 분석기가 객체를 문자열화하는 자리).
 */
@ConfigurationProperties(prefix = "bidvector.signup")
class SignUpThrottleProperties(
    val attemptsPerHour: Int = DEFAULT_ATTEMPTS_PER_HOUR,
    /**
     * 창 안에 시도를 가진 주소를 몇 개까지 기억하는가 — 키 축이 IP 로 바뀌는 날 맵이 창 길이만큼
     * 자라는 것을 이 상한이 막는다(`OPEN-M15-SIGNUP-HARDENING`). 오늘은 프록시 뒤라 키가 하나다.
     *
     * **넘치면 모르는 주소를 거부한다**(fail-closed, cr r1 N-3) — 이미 세고 있는 주소는 자기 창을
     * 잃지 않는다. 앞 판은 반대였다(가장 오래된 주소를 버렸고, 그래서 공격자가 남의 창을 지울 수
     * 있었다). **이 수를 낮추면 새 주소의 가입이 먼저 막힌다** — 「오래된 주소가 밀려난다」가
     * 아니다. 그래서 이 값은 곧 **전역 잠금의 문턱**이기도 하다(같은 OPEN ④).
     */
    val trackedAddressLimit: Int = DEFAULT_TRACKED_ADDRESS_LIMIT,
) {
    init {
        require(attemptsPerHour >= 1) { "bidvector.signup.attempts-per-hour 는 1 이상이어야 한다" }
        require(trackedAddressLimit >= 1) { "bidvector.signup.tracked-address-limit 는 1 이상이어야 한다" }
    }

    /** 창은 **속성 이름**이 정한다 — `attempts-per-hour` 라 한 시간이다. */
    val window: Duration get() = Duration.ofHours(1)

    private companion object {
        const val DEFAULT_ATTEMPTS_PER_HOUR = 30
        const val DEFAULT_TRACKED_ADDRESS_LIMIT = 10_000
    }
}

/**
 * D-6A1-21 — 위 클래스 문서의 실측 전제. 새 파일(application.yml)을 만들지 않는다
 * (scope.md in_scope 파일 목록 밖) — 조립 근이 프로그램적으로 못박는다.
 *
 * **D-6A1-27 — `main()`과 production 조립 boot test(`ProductionAssemblyAuthAuditTest`)가
 * 같은 값을 참조한다.** 이 값을 `main()`과 production
 * boot test가 **같은 참조**로 공유하면, 여기서 지우는 순간 두 자리 모두 같이 비어 실제
 * 런타임 동작(미매핑 경로의 디스패치 형태)이 갈라지고 그 test가 붉어진다.
 */
val PRODUCTION_DISPATCH_PROPERTIES: Map<String, String> =
    mapOf(
        "spring.mvc.throw-exception-if-no-handler-found" to "true",
        "spring.web.resources.add-mappings" to "false",
    )

/**
 * 관리 포트 기본값(D-6A2a-4) — 이 값 하나만 **환경이 덮을 수 있다**(배치가 포트를 고른다).
 * 기본값을 두는 이유는 기존 `java -jar` 경로가 새 환경변수 없이 그대로 뜨게 하는 것이고,
 * 그 값이 API 포트 기본값(8080)과 달라야 [lockManagementSurface] 의 분리 판정이 선다.
 * 나머지 관리 표면 값은 [MANAGEMENT_SURFACE_LOCK] 이 환경보다 높은 자리에서 못박는다.
 */
val PRODUCTION_MANAGEMENT_PROPERTIES: Map<String, String> =
    mapOf("management.server.port" to "8081")

/**
 * 출하 조립의 **유일한** 조립 호출(D-6A1-27 의 교훈 — test 가 자기 사본으로 조립하면
 * production 배선을 지워도 초록이다). `main()` 과 production boot test 가 이 하나를 공유하므로,
 * 여기서 [ManagementSurfaceLock]·[ManagementSurfaceLateCheck] 나 두 property 묶음을 지우면 두
 * 자리가 함께 무너진다.
 *
 * 관리 표면 잠금이 **두 자리**인 근거(D-6A2a-14): 초기화자는 그 시점에 열거 가능한 소스만 보고,
 * 서블릿 컨텍스트 init-param 처럼 refresh 중에 실체로 채워지는 소스는 그 모집단 밖이다. 같은
 * 술어를 refresh 뒤에 한 번 더 도는 listener 가 주 잠금이고 초기화자는 빠른 실패다.
 */
fun productionApplication(): SpringApplicationBuilder =
    SpringApplicationBuilder(BidVectorApplication::class.java)
        .properties(PRODUCTION_DISPATCH_PROPERTIES + PRODUCTION_MANAGEMENT_PROPERTIES)
        .initializers(ManagementSurfaceLock())
        .listeners(ManagementSurfaceLateCheck())

fun main(args: Array<String>) {
    productionApplication().run(*args)
}
