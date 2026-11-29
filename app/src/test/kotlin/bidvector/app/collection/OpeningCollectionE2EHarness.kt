package bidvector.app.collection

import bidvector.app.BidVectorApplication
import bidvector.app.PRODUCTION_DISPATCH_PROPERTIES
import bidvector.app.wiring.CollectionTerminationTestConfiguration
import bidvector.app.wiring.E2E_FIXED_NOW
import bidvector.app.wiring.FixedClockTestConfiguration
import bidvector.app.wiring.RecordingCollectionTermination
import bidvector.workflow.evaluation.OPENING_DATE_ZONE
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.ThrowableProxyUtil
import ch.qos.logback.core.read.ListAppender
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.context.event.ApplicationPreparedEvent
import org.springframework.context.ApplicationContext
import org.springframework.context.ApplicationListener
import org.springframework.context.ConfigurableApplicationContext
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate
import javax.sql.DataSource

/** M9/OPS-10 — 이 조립이 쓰는 행에 찍히는 릴리스 라벨(test 고정값). */
private const val TEST_RELEASE_LABEL = "opening-collection-e2-e-harness-release"

/** 업무마다 여섯 — 마지막 하나는 상세 응답이 비어 원문이 한 줄도 남지 않는다(D-6G-42). */
internal const val NOTICES_PER_SLOT = 6

internal const val TARGET_PER_STRATUM = 2

/** 층 = 업무 × 공고 주 — 이 E2E 는 하루치 두 업무라 층이 둘이다. */
internal const val DIVISIONS = 2

/** 개찰완료 축을 두 쪽으로 나눈다 — 투찰 행 셋이 2 + 1 로 갈린다(D-6G-58). */
internal const val OPENING_COMPLETE_PAGE_SIZE = 2

/**
 * mock 이 공고마다 내는 투찰 행 수 — 전 참가자다. **기본 판에서만 이 값이다**:
 * [MockPagingMode.biddersPerNotice] 를 준 판은 그 수만큼 짓는다(참가가 많은 공고).
 */
internal const val BIDDERS_PER_NOTICE = 3

private const val POSTGRES_IMAGE = "postgres:16.4"
private const val TEST_CREDENTIAL_VALUE = "opening-e2e-test-fixture-credential"
private const val SERVICE_KEY = "OPENING-E2E-SENTINEL+KEY/value="
private const val BIDDER_NAME = "SYN-투찰업체-이름"

/**
 * 개찰 수집 E2E 의 **출하 조립 기동기**. **세** test 클래스가 이것 하나를 쓴다 — 클래스를 가른 축은
 * 「무엇을 부르는가」(표본·원문·조립 타입, [OpeningCollectionE2ETest]) · 「얼마나·언제 부르는가」
 * (상한·잠금·이어 돌기, [OpeningBudgetE2ETest]) · 「한 호출이 몇 행을 받는가」(쪽 크기가 wire·호출
 * 수·표본에 미치는 것, [OpeningPageSizeE2ETest])이고, 기동 장치를 여러 벌 두면 그 test 들이 **서로
 * 다른 조립**을 재게 된다. 그 어긋남은 조용하다.
 *
 * 기동은 `bidvector.opening-collection.mode=once` 로 `app` 의 배선 그대로 뜨고, 바깥 호출은 전부
 * loopback in-process mock 으로 간다(실 KONEPS 호출 0).
 */
internal class OpeningCollectionE2EHarness {
    private val postgres: PostgreSQLContainer =
        PostgreSQLContainer(DockerImageName.parse(POSTGRES_IMAGE))
            .withDatabaseName("bidvector_opening_e2e_test")
            .withUsername("bidvector_admin")
            .withPassword("bidvector_test_only")
            .also { it.start() }

    private val dataSource: DataSource =
        org.postgresql.ds.PGSimpleDataSource().apply {
            setUrl(postgres.jdbcUrl)
            user = postgres.username
            password = postgres.password
        }

    private val today: LocalDate = LocalDate.now(OPENING_DATE_ZONE)

    val logs = ListAppender<ILoggingEvent>()

    /** test 마다 새 실행 상태 — 앞 test 의 공고번호(nonce 가 다르다)와 시도를 물려받지 않는다. */
    lateinit var runStateDir: Path
        private set

    fun stop() {
        postgres.stop()
    }

    /** 실행 상태를 **밖에서** 새로 깐다 — seed 나 잠금을 미리 걸어 두는 test 가 쓴다. */
    fun freshRunStateDir(): Path = Files.createTempDirectory("6g-e2e-run-state").also { runStateDir = it }

    /** 전수 표본 — 상세가 비는 마지막 순번까지 표본에 들어야 그 축의 이어 돌기를 잴 수 있다. */
    fun censusSample(): Map<String, String> =
        mapOf("bidvector.opening-collection.sample-size" to (NOTICES_PER_SLOT * DIVISIONS).toString())

    fun pendingLines(): Int = attemptKindCount(runStateDir, "PENDING")

    fun httpLines(): Int = attemptKindCount(runStateDir, "HTTP")

    fun capturedLog(): String = logs.list.joinToString("\n") { it.formattedMessage }

    /**
     * 부재 단언의 대상(D-6G-73) — 로거 메시지에 **예외 cause 체인 전체**와 **표준 출력·오류**를
     * 더한다. 공고 목록 갈래는 처음부터 이 셋을 함께 봤고 이 갈래는 메시지만 봤다: 서비스 키가
     * 새는 가장 흔한 길은 정상 로그가 아니라 **실패 경로의 스택 트레이스**다.
     */
    fun capturedEverything(): String =
        logs.list.joinToString("\n") { event ->
            event.formattedMessage + "\n" + event.throwableProxy?.let(ThrowableProxyUtil::asString).orEmpty()
        } + "\n" + lastStdio

    /** 실행 상태 디렉터리의 파일 전부 — 원장·표본·장부에 키가 적히지 않았는가. */
    fun runStateText(): String =
        Files
            .list(runStateDir)
            .use { paths -> paths.filter { Files.isRegularFile(it) }.toList() }
            .joinToString("\n") { runCatching { Files.readString(it) }.getOrDefault("") }

    private var lastStdio: String = ""

    fun <T> query(
        sql: String,
        read: (ResultSet) -> T,
    ): T = queryOne(dataSource, sql, read)

    fun bootAndRun(
        extra: Map<String, String>,
        nonce: String? = null,
        throttleOnce: Set<String> = emptySet(),
        openingCompletePageSize: Int = 0,
        failOpeningCompleteSecondPageOnce: Boolean = false,
        paging: MockPagingMode = MockPagingMode(),
        reuseRunState: Boolean = false,
        now: Instant? = null,
        /** 공고 목록 행의 낙찰방법명을 순번마다 바꾼다(M16/16A1) — 사전 거르기를 재는 판만 넣는다. */
        awardMethodNames: Map<Int, String> = emptyMap(),
        inspect: (ApplicationContext) -> Unit = {},
    ): Pair<List<Int>, MockOpeningKonepsHttp> {
        logs.list.clear()
        // 표준 출력·오류도 실행 동안 잡는다(D-6G-73) — Boot 의 실패 보고가 그 채널로 나간다.
        val stdio = ByteArrayOutputStream()
        val originalOut = System.out
        val originalErr = System.err
        System.setOut(PrintStream(stdio, true, StandardCharsets.UTF_8))
        System.setErr(PrintStream(stdio, true, StandardCharsets.UTF_8))
        // **기동도 `try` 안이다**(D-6G2c-19 (a) = cr r5-t M-4 = vr r5-t M-4). 앞 판은 `.run()` 이
        // `try` **밖**이라 기동이 던지면 `finally` 가 돌지 않았다: 표준 출력·오류가 되돌려지지 않고
        // [lastStdio] 가 **앞 실행의 것**으로 남았다. 그래서 실패 경로의 누출 자물쇠가 이번 실행의
        // 출력을 보지 않았다 — 심은 누출 둘이 그 경로에서 초록이었다.
        var mock: MockOpeningKonepsHttp? = null
        var context: ConfigurableApplicationContext? = null
        try {
            E2E_FIXED_NOW.set(now)
            if (!reuseRunState) freshRunStateDir()
            val started =
                mockFor(
                    nonce,
                    throttleOnce,
                    openingCompletePageSize,
                    failOpeningCompleteSecondPageOnce,
                    paging,
                    awardMethodNames,
                )
            mock = started
            context = bootContext(started, extra)
            inspect(context)
            return context.getBean(RecordingCollectionTermination::class.java).exitCodes.toList() to started
        } finally {
            context?.close()
            mock?.close()
            E2E_FIXED_NOW.set(null)
            System.setOut(originalOut)
            System.setErr(originalErr)
            lastStdio = stdio.toString(StandardCharsets.UTF_8)
        }
    }

    /** 출하 조립을 띄운다 — 기동 절차와 누출 자물쇠의 `try/finally` 를 한 함수에 섞지 않는다. */
    private fun bootContext(
        mock: MockOpeningKonepsHttp,
        extra: Map<String, String>,
    ): ConfigurableApplicationContext =
        SpringApplicationBuilder(
            BidVectorApplication::class.java,
            CollectionTerminationTestConfiguration::class.java,
            FixedClockTestConfiguration::class.java,
        ).properties(
            PRODUCTION_DISPATCH_PROPERTIES + baseProperties(mock) + extra,
        ).listeners(ApplicationListener<ApplicationPreparedEvent> { attachRootLogCapture(logs) })
            .run()

    /** mock 을 짓는 자리 — 기동 절차와 응답 판을 한 함수에 섞지 않는다. */
    private fun mockFor(
        nonce: String?,
        throttleOnce: Set<String>,
        openingCompletePageSize: Int,
        failOpeningCompleteSecondPageOnce: Boolean,
        paging: MockPagingMode,
        awardMethodNames: Map<Int, String>,
    ) = MockOpeningKonepsHttp(
        noticesPerSlot = NOTICES_PER_SLOT,
        bidderName = BIDDER_NAME,
        nonce = nonce ?: newE2ENonce(),
        throttleOnce = throttleOnce,
        openingCompletePageSize = openingCompletePageSize,
        failOpeningCompleteSecondPageOnce = failOpeningCompleteSecondPageOnce,
        paging = paging,
        awardMethodNames = awardMethodNames,
    )

    /** 기동 속성의 바탕 — test 가 `extra` 로 덮어쓴다. */
    private fun baseProperties(mock: MockOpeningKonepsHttp): Map<String, String> =
        mapOf(
            "server.port" to "0",
            "spring.profiles.active" to "collection-e2e",
            "bidvector.persistence.jdbc-url" to postgres.jdbcUrl,
            // M9/OPS-10 — `bidvector.release.sha` 는 기본값이 없다(`ReleaseWiring`).
            // 값을 주지 않으면 출하 조립이 바인딩 실패로 뜨지 않는다.
            "bidvector.release.sha" to TEST_RELEASE_LABEL,
            "bidvector.persistence.username" to postgres.username,
            "bidvector.persistence.credential" to postgres.password,
            "operator.credential.value" to TEST_CREDENTIAL_VALUE,
            "bidvector.evaluation.candidate-cap" to "1000",
            "bidvector.opening-collection.mode" to "once",
            "bidvector.opening-collection.from" to today.toString(),
            "bidvector.opening-collection.to" to today.toString(),
            "bidvector.opening-collection.categories" to "construction,service",
            "bidvector.opening-collection.sampling-seed" to "6g-e2e-seed",
            "bidvector.opening-collection.sample-size" to (TARGET_PER_STRATUM * DIVISIONS).toString(),
            "bidvector.opening-collection.calls-per-day" to "1000",
            "bidvector.opening-collection.calls-total" to "1000",
            "bidvector.opening-collection.run-state-dir" to runStateDir.toString(),
            "bidvector.koneps.service-key" to SERVICE_KEY,
            "bidvector.koneps.base-url" to mock.baseUrl,
            "bidvector.koneps.opening.scsbid-base-url" to mock.baseUrl,
        )

    /** 이 mock 이 로그에 새지 않아야 하는 값 둘 — 「로그에 서비스 키도 상호도 없다」가 쓴다. */
    val sentinels: Pair<String, String> get() = SERVICE_KEY to BIDDER_NAME
}
