package bidvector.app.http

import bidvector.app.adminDataSource
import bidvector.app.productionApplication
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.resttestclient.TestRestTemplate
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.ResponseEntity
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import javax.sql.DataSource
import io.kotest.matchers.string.shouldContain as shouldContainText

/** M9/OPS-10 — 이 조립이 쓰는 행에 찍히는 릴리스 라벨(test 고정값). */
private const val TEST_RELEASE_LABEL = "production-assembly-auth-audit-release"

/**
 * D-6A1-27 시정 — 그동안 http test 넷(`OperatorAuthenticationTest`·
 * `RequestAuditFilterTest`·`OpenApiContractTest`·`ConstantTimeComparisonStructureTest`)이
 * 전부 [HttpTestApplication](test 전용 조립)을 띄워 필터 등록을 **다시 선언**했다.
 * `BidVectorApplication`을 부팅하는 test가 **0**이라 production 자격증명 필터 bean을
 * 삭제(9줄)해도 `./gradlew check`가 BUILD SUCCESSFUL일 수 있다.
 *
 * 이 test는 **`main()`과 같은 조립 호출**([bidvector.app.productionApplication] —
 * `main()`과 이 test 가 공유하는 유일한 조립 함수)로 production 조립 그 자체를
 * 부팅해 위협 모델 (a)·(c)를 잰다. 닫힘 판정(D-6A1-27 문면 그대로) — **production 필터
 * bean을 삭제했을 때 전건 `check`가 RED**인가. 더해 ⓐ production `urlPatterns`를 아무
 * 것도 안 맞는 패턴으로 좁히면 RED(첫 test) ⓑ `PRODUCTION_DISPATCH_PROPERTIES`를 비우면
 * RED(둘째 test — 미매핑 경로가 컨테이너 ERROR 재디스패치로 새는 형태가 실제로 달라진다).
 *
 * `adapters` 모듈의 `PersistenceTestSupport`를 재사용하지 않는다 — `app`은 `adapters`의
 * test 소스에 의존하지 않는다(모듈 경계, 이 저장소는 testFixtures 관례를 쓰지 않는다,
 * scope.md「Phase 3 중 계약 정정」과 같은 이유). 같은 기법(수동 컨테이너 시작/종료,
 * `PersistenceTestSupport`와 같은 형태)을 이 파일 안에서 반복한다.
 *
 * **D-6A1-40 시정 — (a)만 재고 (c)는 안 쟀다.** 위 두 test는
 * 상태 코드·body 키만 확인해 production **audit 필터** bean을 삭제해도 전건 `check`가
 * 초록이었다(배포 앱이 audit 행 0건을 남겨도 무엇도 안 붉음). `ApiAuditStore`는
 * (2b) 「닫는다」에 따라 읽기 메서드가 없으므로(D-6A1-7, 추가 전용 불변식을 이 test가
 * 깨지 않는다) 이 test는 **자신의 DataSource로 `api_request_audit`를 직접 조회**해
 * 위협 모델 (c)를 잰다 — production 조립이 실제로 만든 `DataSource` bean을 그대로 쓴다
 * (`PersistenceWiring`이 유일한 조립 지점이므로 별도 연결 정보를 다시 만들지 않는다).
 */
class ProductionAssemblyAuthAuditTest {
    companion object {
        private const val TEST_CREDENTIAL_VALUE = "production-assembly-test-fixture-credential"

        private val fixture =
            ProductionApplicationTestSupport(
                databaseName = "bidvector_prod_assembly_test",
                credentialValue = TEST_CREDENTIAL_VALUE,
                releaseLabel = TEST_RELEASE_LABEL,
                candidateCap = "1000",
            )

        private val postgres = fixture.postgres
        private lateinit var context: ConfigurableApplicationContext
        private var port: Int = 0

        @JvmStatic
        @BeforeAll
        fun boot() {
            context =
                fixture.boot(
                    builder = productionApplication(),
                    additionalProperties =
                        mapOf(
                            "management.server.port" to "0",
                            // 이 class 의 전수·양성 단언은 **켜진** 표면을 잰다. 꺼진 쪽은 아래
                            // 「속성이 없으면 401」 test 가 **같은 출하 조립을 하나 더 띄워** 잰다.
                            "bidvector.public-freshness.enabled" to "true",
                        ),
                )
            port = fixture.port
        }

        @JvmStatic
        @AfterAll
        fun shutdown() = fixture.shutdown()
    }

    private val restTemplate: TestRestTemplate = TestRestTemplate()

    /**
     * D-6A1-40 — 매 test 시작 전 표를 비운다(테스트 간 행 격리, `TRUNCATE`는 append-only
     * 불변식을 어기지 않는다 — production 코드가 아니라 test fixture 초기화다).
     *
     * **M6/6E-2a — 이 자리만 admin 연결이다.** production `DataSource` 는 이제 최소 권한 역할
     * (`bidvector_app`)로 연결을 내주고 그 역할에는 `TRUNCATE` 권한이 **없다**(V15 GRANT 는
     * SELECT·INSERT 뿐). 아래 조회들은 그대로 production 빈을 쓴다 — 역할이 읽을 수 있다는 것도
     * 이 test 가 재는 사실이고, fixture 초기화만 권한 밖이라 자리를 옮긴다.
     */
    @BeforeEach
    fun resetAudit() {
        adminDataSource(postgres).connection.use { connection ->
            connection.createStatement().use { it.execute("TRUNCATE TABLE api_request_audit") }
        }
    }

    private fun url(path: String): String = "http://localhost:$port$path"

    private fun authorizedHeaders(): HttpHeaders =
        HttpHeaders().apply { set(OperatorCredentialAuthenticator.CREDENTIAL_HEADER, TEST_CREDENTIAL_VALUE) }

    /** production 조립이 실제로 만든 `DataSource` bean — `PersistenceWiring`이 유일한 조립 지점. */
    private fun auditDataSource(): DataSource = context.getBean(DataSource::class.java)

    private fun auditRowCount(): Int =
        auditDataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery("SELECT COUNT(*) FROM api_request_audit").use { rs ->
                    rs.next()
                    rs.getInt(1)
                }
            }
        }

    private fun auditRowCountByStatus(statusCode: Int): Int =
        auditDataSource().connection.use { connection ->
            val sql = "SELECT COUNT(*) FROM api_request_audit WHERE status_code = ?"
            connection.prepareStatement(sql).use { statement ->
                statement.setInt(1, statusCode)
                statement.executeQuery().use { rs ->
                    rs.next()
                    rs.getInt(1)
                }
            }
        }

    /**
     * **RT2-L-2** — 일회 러너 상호 배제 guard 가 **production 컨텍스트에 실린다.**
     *
     * guard 자신의 test 들은 `context.register(OneShotRunnerGuard::class.java, …)` 로 직접
     * 등록하므로, guard 가 컴포넌트 스캔에서 빠져도 전부 초록이다 — 클래스를 옮기거나 스캔
     * 필터가 바뀌는 날 조용히 꺼진다(verifier 가 `@Configuration` 한 줄을 지워 실측했다).
     * 이 한 줄이 그 자리를 잡는다: **실제로 부팅한** 컨텍스트에 그 빈이 있어야 한다.
     *
     * 여기에 두는 이유: 이 test 가 `BidVectorApplication` 을 그대로 띄우는 유일한 자리이고,
     * 「production 조립에 무엇이 실리는가」가 이 클래스의 축이다.
     */
    @Test
    fun `RT2-L-2 — production 조립에 일회 러너 guard 빈이 실린다`() {
        context.containsBean("oneShotRunnerLimit") shouldBe true
        // 러너가 하나도 없는 배포(모드 미설정)에서도 guard 는 올라온다 — 조용히 통과할 뿐이다.
        context.getBeanNamesForType(ApplicationRunner::class.java).toList().shouldBeEmpty()
    }

    @Test
    fun `D-6A1-27 — production 조립에서 등록된 모든 endpoint가 자격증명 없이는 401이다 — 기계 전수`() {
        val handlerMapping = context.getBean(RequestMappingHandlerMapping::class.java)
        assertUnauthenticatedCensus(
            registeredPathPatterns(handlerMapping),
            openPaths = setOf(PublicRoutes.DATA_FRESHNESS),
        ) {
            restTemplate.getForEntity(url(it), String::class.java).statusCode.value()
        }
    }

    /**
     * **M17/17M — 공개 경로의 양성 단언**: 위 전수는 「200 이 하나뿐」을 재고, 이 test 는 그 하나가
     * **실제 production 조립에서 실제 투영을 낸다**는 것을 잰다. 둘을 나눈 이유는 전수가
     * 상태 코드만 보기 때문이다 — 경로가 정적 자원이나 오류 화면으로 바뀌어도 200 은 200 이다.
     *
     * 감사 행도 함께 센다. 이 경로는 **감사에서 면제되지 않는다**(필터 순서상 audit 가 auth 를
     * 감싼다) — commands.md 의 알려진 제한과 nginx 주석이 그 사실에 의존하므로 여기서 잠근다.
     */
    @Test
    fun `M17-17M — production 조립에서 공개 신선도 투영은 무인증 200 이고 감사 행을 남긴다`() {
        val response = restTemplate.getForEntity(url(PublicRoutes.DATA_FRESHNESS), String::class.java)

        response.statusCode.value() shouldBe 200
        response.body!!.shouldContainText("\"branches\"")
        auditRowCountByStatus(200) shouldBe 1
    }

    /**
     * **Codex r1 ⑩ — 공개 경로가 여는 것은 `GET` 하나다.**
     *
     * 왜 이 자리인가: 이 경로의 변형 표기 probe 는 test 전용 조립에만 있었고, production 전수는
     * `GET` 만 보낸다. 그리고 브라우저 전수의 모집단은 **명시적으로 등록된 메서드**라, Spring 이
     * `GET` 매핑에 **암묵적으로** 붙이는 `HEAD`·`OPTIONS` 가 어느 전수에도 들지 않았다. 지금의
     * 문자열 정확 일치는 그 둘을 거부하지만, 그 비교를 느슨하게 만드는 회귀는 **아무 데도 걸리지
     * 않았다**.
     *
     * 원문 표기를 보존해야 하므로 소켓으로 쓴다([rawRequest]) — `URI`·`RestTemplate` 을 끼우면
     * 퍼센트 이스케이프와 `;`·`/./` 가 정규화되어 **서버가 받는 바이트가 달라진다**.
     */
    @Test
    fun `M17-17M — 공개 경로의 다른 메서드와 변형 표기는 production 조립에서 무인증 401 이다`() {
        val probes =
            listOf(
                "HEAD" to PublicRoutes.DATA_FRESHNESS,
                "OPTIONS" to PublicRoutes.DATA_FRESHNESS,
                "POST" to PublicRoutes.DATA_FRESHNESS,
                "PUT" to PublicRoutes.DATA_FRESHNESS,
                "DELETE" to PublicRoutes.DATA_FRESHNESS,
                "PATCH" to PublicRoutes.DATA_FRESHNESS,
                // 퍼센트 인코딩 — `%64` 는 `d` 다. 컨테이너는 **디코딩한 경로로 매핑**하므로 이
                // 요청은 핸들러까지 갈 수 있는 꼴이고, 허용 목록은 **원문**을 보므로 401 이다.
                "GET" to "/api/public/%64ata-freshness",
                "GET" to "${PublicRoutes.DATA_FRESHNESS}/",
                "GET" to "${PublicRoutes.DATA_FRESHNESS};a=b",
                "GET" to "/api/public/DATA-FRESHNESS",
            )

        val statuses = probes.associateWith { (method, target) -> rawRequest(port, method, target, null).status }

        statuses.keys.shouldNotBeEmpty()
        statuses.filterValues { it == 200 }.keys shouldBe emptySet()
        statuses.values.toSet() shouldBe setOf(401)
    }

    /**
     * **Codex r1 ① — 속성이 없는 출하 조립은 공개 투영도 닫는다.**
     *
     * 왜 이 자리에 또 띄우는가: 꺼짐을 재는 전수 둘(`OperatorAuthenticationTest`·
     * `BrowserSessionAuthenticationTest`)은 **test 전용 조립**이고 그 조립은 필터 등록을 자기
     * `@Bean` 으로 따로 든다. 그래서 그 둘이 초록인 채로 **출하 조립만** 속성을 무시하고 늘 열어
     * 둘 수 있다(리터럴 `true` 를 넘기는 회귀). 그 축은 출하 조립을 **그 속성 없이** 띄워야만
     * 보인다.
     *
     * 전수 두 축을 그대로 쓴다 — 무인증 200 집합이 **비어 있고**, 그 밖 전부 401 이다. 공개
     * 경로가 그 안에 **매핑된 채로** 401 이라는 것도 같은 전수가 든다(모집단이 그 조립의
     * 핸들러 매핑이므로, 404 로 사라졌다면 모집단에서 빠져 이 단언이 공허해지지 않는다).
     */
    @Test
    fun `M17-17M — 속성이 없는 production 조립에서는 공개 투영도 무인증 401 이다`() {
        fixture.bootIsolated(mapOf("management.server.port" to "0")).use { closed ->
            val closedPort = fixture.portOf(closed)
            val handlerMapping = closed.getBean(RequestMappingHandlerMapping::class.java)

            assertUnauthenticatedCensus(
                registeredPathPatterns(handlerMapping),
                openPaths = emptySet(),
            ) { path ->
                restTemplate
                    .getForEntity("http://localhost:$closedPort$path", String::class.java)
                    .statusCode
                    .value()
            }
        }
    }

    @Test
    fun `D-6A1-27 — production 조립에서 올바른 자격증명은 통과하고 미매핑 경로도 같은 REQUEST 디스패치에서 끝난다`() {
        val authorized =
            restTemplate.exchange(
                url(CREDENTIAL_REACHABLE_PATH),
                HttpMethod.GET,
                HttpEntity<Void>(authorizedHeaders()),
                String::class.java,
            )
        authorized.statusCode.value() shouldBe 200

        @Suppress("UNCHECKED_CAST")
        val unmapped =
            restTemplate.exchange(
                url("/does-not-exist"),
                HttpMethod.GET,
                HttpEntity<Void>(authorizedHeaders()),
                Map::class.java,
            ) as ResponseEntity<Map<String, Any?>>

        unmapped.statusCode.value() shouldBe 404
        unmapped.body?.get("code") shouldBe ErrorCode.NOT_FOUND
        // D-6A1-21 — Boot 기본 BasicErrorController/whitelabel 응답의 표식(timestamp·trace)이
        // 없다는 것은 컨테이너의 별도 ERROR 재디스패치가 아니라 우리 GlobalErrorHandler가
        // 같은 REQUEST 디스패치 안에서 처리했다는 실측이다. PRODUCTION_DISPATCH_PROPERTIES가
        // 비면 이 두 키가 사라져 whitelabel 표식이 나타난다(mutation closure).
        unmapped.body?.containsKey("timestamp") shouldBe false
        unmapped.body?.containsKey("trace") shouldBe false
    }

    /**
     * D-6A1-40 — 위협 모델 (c)를 production 조립에서 직접 잰다: 성공·인증 실패·예외(미매핑)
     * 각각 `api_request_audit` 행이 **정확히 하나**(0도 2도 아닌). 세 상태 코드가 서로
     * 달라 개별 카운트와 합계 둘 다로 겹쳐 세거나 놓치지 않았음을 확인한다.
     */
    @Test
    fun `D-6A1-40 — production 조립에서 성공·인증실패·예외 각각 api_request_audit 행이 정확히 하나다`() {
        val authorized =
            restTemplate.exchange(
                url(CREDENTIAL_REACHABLE_PATH),
                HttpMethod.GET,
                HttpEntity<Void>(authorizedHeaders()),
                String::class.java,
            )
        authorized.statusCode.value() shouldBe 200

        val unauthenticated = restTemplate.getForEntity(url(CREDENTIAL_REACHABLE_PATH), String::class.java)
        unauthenticated.statusCode.value() shouldBe 401

        val unmapped =
            restTemplate.exchange(
                url("/does-not-exist"),
                HttpMethod.GET,
                HttpEntity<Void>(authorizedHeaders()),
                String::class.java,
            )
        unmapped.statusCode.value() shouldBe 404

        auditRowCountByStatus(200) shouldBe 1
        auditRowCountByStatus(401) shouldBe 1
        auditRowCountByStatus(404) shouldBe 1
        auditRowCount() shouldBe 3
    }
}

// 두 축이 재는 것은 **audit 행의 수**이지 경로가 아니다 — 자격 헤더로 **닿는** 경로여야 성공(200)·
// 인증실패(401) 두 갈래가 같은 경로에서 갈린다. 그 경로의 정본은 `OperatorAuthenticationTest.kt` 의
// `internal const val CREDENTIAL_REACHABLE_PATH` 하나다(M17/17C 수정 r1 — 사본을 지웠다: 같은 패키지에
// 같은 이름의 file-private 사본이 있으면 다른 파일의 참조가 그 사본으로 해소되려다 멈춘다).
