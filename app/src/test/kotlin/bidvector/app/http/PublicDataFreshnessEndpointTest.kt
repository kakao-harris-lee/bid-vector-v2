package bidvector.app.http

import bidvector.procurement.CollectionBranch
import bidvector.procurement.CollectionCoverage
import bidvector.workflow.freshness.COLLECTION_FRESHNESS_ZONE
import bidvector.workflow.freshness.CollectionFreshnessVerdict
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import java.time.LocalDate

/**
 * **인증 없이 닿는 신선도 투영**(M17/17M) — 이 저장소의 **첫 무인증 200** 이다.
 *
 * 여기서 잠그는 것:
 *  · 자격 **하나도 없이** 200 이고, 싣는 칸이 **갈래 이름과 판정 둘**이다(계약 D-1 의 열거).
 *  · 갈래 목록이 **비지 않는다**(D-9) — 0 이면 「낡은 갈래가 있는가」를 묻는 밖의 술어가
 *    **공허하게 참**이 되어 감시가 아무것도 보지 않는다.
 *  · 판정이 **17C 와 같은 원천**에서 온다: 덮인 조회일을 옮기면 공개 응답의 판정이 뒤집힌다.
 *    문턱을 test 가 다시 적지 않는다 — 그러면 정책 값이 바뀌는 날 「새 값이 무엇인가」를 묻지
 *    않고 **거동으로** 붉는다(17C 의 같은 규율).
 *  · 경로 변형(후행 슬래시 · 대소문자 · 경로 매개변수 표기)은 **200 을 내지 못한다** — 허용
 *    목록이 `(메서드, requestURI)` 정확 일치라 변형은 거부 쪽으로 떨어진다.
 *  · 공개 뿌리의 **형제 경로는 401** 이다 — 열리는 것은 뿌리가 아니라 **경로 하나**다.
 *  · 17C 의 인증 표면은 **여전히 익명에 401** 이다(투영을 더한 것이고 경계를 옮긴 것이 아니다).
 *
 * 응답 **꼴의 계약**(키 집합 · 닫힌 어휘 · 보안 선언 · 상태 코드)은
 * `OpenApiPublicDataFreshnessContractTest` 가 문서와 맞댄다. 이 class 는 **실제 왕복**을 잰다.
 */
@SpringBootTest(
    classes = [HttpTestApplication::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        PROP_THROW_EXCEPTION_IF_NO_HANDLER_FOUND,
        PROP_NO_STATIC_RESOURCE_MAPPINGS,
        PROP_NO_MANAGEMENT_SERVER,
        // 이 class 가 재는 것은 **켜진** 표면이다 — 끄면 전부 401 이고, 그 상태는 전수 두 자리가 든다.
        PROP_PUBLIC_FRESHNESS_ENABLED,
    ],
)
class PublicDataFreshnessEndpointTest : HttpIntegrationTestBase() {
    @Autowired
    private lateinit var coverage: MovableCollectionCoverage

    @Autowired
    private lateinit var clock: FixedClock

    @BeforeEach
    fun clearCoverage() {
        coverage.clear()
    }

    /**
     * **던지는 이중체를 무장한 쪽이 해제한다.** 이 class 는 공유 bean 의 `failure` 를 세우는
     * 유일한 자리다 — 그대로 두고 나가면 같은 조립을 쓰는 다음 class 가 **모든 요청이 깨지는**
     * 이중체를 물려받고, 그 고장은 실행 순서에 따라만 나타난다. `put` 이 남기는 자료와 달리
     * 이쪽은 요청 자체를 세우므로 되돌림을 여기서 보장한다.
     */
    @AfterEach
    fun disarmFailure() {
        coverage.failure = null
    }

    /** 판정 기준일 — **조립의 시계**에서 받는다(KST 달력일). 날짜 상수를 적으면 시계가 밀릴 때 낡는다. */
    private fun today(): LocalDate = LocalDate.ofInstant(clock.now(), COLLECTION_FRESHNESS_ZONE)

    private fun coveredDaysAgo(days: Long) {
        coverage.put(
            CollectionBranch.NOTICE_LIST,
            CollectionCoverage(coveredThrough = today().minusDays(days), lastRunAt = clock.now()),
        )
    }

    /** 자격을 **하나도** 싣지 않은 요청 — 쿠키도 CSRF 헤더도 자격 헤더도 없다. */
    private fun anonymous(path: String = PublicRoutes.DATA_FRESHNESS) =
        restTemplate.exchange(
            url(path),
            HttpMethod.GET,
            HttpEntity<Void>(HttpHeaders()),
            Map::class.java,
        )

    @Suppress("UNCHECKED_CAST")
    private fun branches(): List<Map<String, Any?>> {
        val response = anonymous()
        response.statusCode.value() shouldBe 200
        val body = response.body as Map<String, Any?>
        body.keys shouldBe setOf("branches")
        return body["branches"] as List<Map<String, Any?>>
    }

    @Test
    fun `자격 없이 200 이고 최상위 칸은 갈래 목록 하나뿐이다`() {
        branches().shouldNotBeEmpty()
    }

    /**
     * **중간 캐시가 낡은 판정을 되돌려 주면 밖의 감시가 과거를 본다** — 정지를 「아직 괜찮다」로
     * 읽는다. 컨트롤러가 `no-store` 를 싣는 사유가 그것이고, 그 한 줄을 **재는 자리가 없었다**
     * (code review r1: Kotlin 0 · 스모크 0 · N10 0 · OpenAPI 0 — 지워도 아무것도 붉지 않았다).
     *
     * 값을 **등식**으로 든다: `no-cache` 로 느슨해지거나 `max-age` 가 붙는 변경도 붉어야 한다
     * (둘 다 중간 캐시에 저장을 허락하는 꼴이다).
     */
    @Test
    fun `공개 응답은 저장을 금지한다 — Cache-Control 등식`() {
        anonymous().headers.cacheControl shouldBe "no-store"
    }

    /**
     * 갈래 한 줄은 **두 칸**이다. 날짜·시각·사유·건수는 싣지 않는다 — 그 부재가 공개 동의의
     * 범위이고, 칸이 늘어나면 이 등식이 먼저 붉어진다.
     */
    @Test
    fun `갈래 한 줄의 칸은 이름과 판정 둘이다`() {
        coveredDaysAgo(0)

        branches().forEach { it.keys shouldBe setOf("branch", "verdict") }
    }

    /**
     * 갈래 집합이 **구현 열거 전수**다(D-9 의 비공허 축) — 목록이 비거나 한 갈래가 조용히 빠지면
     * 밖의 술어가 그 갈래를 영원히 보지 않는다.
     */
    @Test
    fun `갈래 집합이 구현 열거 전수이고 비지 않는다`() {
        val names = branches().map { it["branch"] }

        names.shouldNotBeEmpty()
        names.toSet() shouldBe CollectionBranch.entries.map { it.name }.toSet()
    }

    /** 어휘는 **구현 열거 안**이다 — 생산자의 글자를 바꾸는 변이가 wire 만 바꾸는 길을 닫는다. */
    @Test
    fun `판정 어휘가 구현 열거 안이다`() {
        coveredDaysAgo(0)

        val allowed = CollectionFreshnessVerdict.entries.map { it.name }.toSet()
        val observed = branches().map { it["verdict"] as String }.toSet()

        observed.shouldNotBeEmpty()
        observed - allowed shouldBe emptySet()
    }

    /**
     * **공개 판정이 17C 커널과 같은 원천에서 온다.** 덮인 조회일 하나를 옮겨 판정이 뒤집히는
     * 자리를 잰다 — 문턱을 넓히는 변이는 둘째 단언에서, 좁히는 변이는 첫째에서 붉는다.
     * 밖에 문턱 사본을 두지 않는다는 계약(D-1)이 성립하는지가 이 자리에서 측정된다.
     */
    @Test
    fun `덮인 조회일을 옮기면 공개 판정이 뒤집힌다 — 문턱 사본 0`() {
        coveredDaysAgo(1)
        verdictOfNoticeList() shouldBe CollectionFreshnessVerdict.FRESH.name

        coveredDaysAgo(2)
        verdictOfNoticeList() shouldBe CollectionFreshnessVerdict.STALE.name
    }

    /** 성공 수집 행이 없으면 「아직 수집되지 않았다」이고 **「낡았다」와 다른 값**이다. */
    @Test
    fun `성공 수집 기록이 없으면 NEVER_COLLECTED 다`() {
        verdictOfNoticeList() shouldBe CollectionFreshnessVerdict.NEVER_COLLECTED.name
    }

    private fun verdictOfNoticeList(): String =
        branches().single { it["branch"] == CollectionBranch.NOTICE_LIST.name }["verdict"] as String

    /**
     * 허용 목록은 정확 일치라 **변형은 거부 쪽**으로 떨어진다. 위험한 방향(변형으로 **다른**
     * endpoint 에 무인증으로 닿기)도 같은 성질이 닫는다 — 정규화하면 비교 대상이 그 다른 경로가
     * 되어 목록 밖이고, 정규화하지 않으면 문자열이 다르다.
     */
    @Test
    fun `경로 변형은 200 을 내지 못한다`() {
        val probes =
            listOf(
                "${PublicRoutes.DATA_FRESHNESS}/",
                "${PublicRoutes.DATA_FRESHNESS};a=b",
                "/API/public/data-freshness",
                "/api/public/data-freshness/../../strategy",
                "/api/public/./data-freshness",
            )

        val statuses = probes.associateWith { rawGet(port, it, credential = null).status }

        statuses.filterValues { it == 200 } shouldBe emptyMap()
        // **비공허 단언** — 위 등식은 「변형이 필터에 닿는다」에 기대고 있다. 전제가 깨지면(컨테이너가
        // 다섯을 다 400 으로 끊는다면) 등식은 공허하게 참이 되고, 허용 목록이 접두 매칭으로 바뀌어도
        // 초록이다. 적어도 하나가 **401** 이라는 것이 「닿았고 거부됐다」의 증거다(400·404 는 그 앞에서
        // 끊긴 것이고 이 대조가 지키는 축이 아니다).
        statuses.filterValues { it == 401 }.keys.shouldNotBeEmpty()
    }

    /**
     * **열리는 것은 뿌리가 아니라 경로 하나다.** 이 뿌리 아래 형제 경로를 더해도 허용 목록에
     * 들지 않으므로 401 이다 — 공개 뿌리가 생겼다는 사실이 그 아래를 열지 않는다.
     */
    @Test
    fun `공개 뿌리의 형제 경로는 401 이다`() {
        rawGet(port, "/api/public/anything-else", credential = null).status shouldBe 401
    }

    /**
     * **조회가 깨져도 본문에 내부 정보가 없다.** 이 성질은 새 방어가 아니라 이미 구조다 —
     * 오류 본문은 코드·**고정 문구**·correlation id 셋뿐이고 매핑표 밖의 모든 예외가
     * `INTERNAL_ERROR` 고정 문구로만 나간다. 그래도 **공개 경로에서** 재는 이유는 이 응답을
     * 누구나 받기 때문이다: 재지 않으면 「막았다」와 「측정하지 않았다」가 같은 값이 된다.
     *
     * **양성 대조를 함께 둔다** — 씨앗이 비어 있거나 예외에 실리지 않았다면 아래 「본문에 없다」는
     * **공허하게 참**이다. 그래서 씨앗이 실제로 예외에 들어 있음을 먼저 단언한다.
     */
    @Test
    fun `조회가 깨지면 500 이고 본문에 예외 문면이 실리지 않는다`() {
        val seed = "coverage-probe-seed-7f3a9c select from collection_run host=db.internal"
        coverage.failure = IllegalStateException(seed)

        seed.isNotBlank() shouldBe true
        coverage.failure?.message shouldBe seed

        val raw = rawGet(port, PublicRoutes.DATA_FRESHNESS, credential = null)

        raw.status shouldBe 500
        seed.split(" ").forEach { token -> raw.body.contains(token) shouldBe false }
    }

    /**
     * 회귀 — 17C 의 인증 표면은 **여전히** 익명에 401 이다(투영을 더했고 경계를 옮기지 않았다).
     *
     * **이 초록이 무엇에 기대는지 실측했다**(변이 M3 — 17C 경로를 허용 목록에 더한다): 이 test 는
     * **붉지 않는다.** 그 경로는 계정 전용 뿌리라 필터를 지나도 계정 해소 층이 익명을 거부하고,
     * 두 거부는 같은 401 이라 HTTP 층에서 갈리지 않는다(D-6A1-6 — 사유를 나누지 않는다). 그래서
     * 이 test 가 드는 것은 「익명은 401 이다」이고 **허용 목록 축이 아니다** — 그 축은 허용 목록
     * **집합 등식** test 가 든다(M3 에서 붉는 유일한 자리다). 두 자리를 겹쳐 두는 이유가 이것이다.
     */
    @Test
    fun `17C 의 인증 신선도 표면은 익명에 여전히 401 이다`() {
        rawGet(port, AccountScopedRoutes.DATA_FRESHNESS, credential = null).status shouldBe 401
    }
}
