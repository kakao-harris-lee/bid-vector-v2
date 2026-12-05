package bidvector.app.collection

import bidvector.adapters.snapshot.RunStateDirectory
import bidvector.app.BidVectorApplication
import bidvector.app.PRODUCTION_DISPATCH_PROPERTIES
import bidvector.app.wiring.CollectionTerminationTestConfiguration
import bidvector.app.wiring.FixedClockTestConfiguration
import bidvector.app.wiring.RecordingCollectionTermination
import bidvector.procurement.AttemptKind
import bidvector.procurement.AttemptOutcome
import bidvector.procurement.CollectionAttempt
import bidvector.procurement.SourceEndpoint
import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.ThrowableProxyUtil
import ch.qos.logback.core.read.ListAppender
import org.postgresql.ds.PGSimpleDataSource
import org.slf4j.LoggerFactory
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.context.event.ApplicationPreparedEvent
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
import javax.sql.DataSource

/**
 * 저장소 밖 실행 상태(D-6G-47 H-1) — 공고 목록 갈래도 승인 상한 아래이므로 그 갈래를 켜는 E2E 는
 * 실행 상태 디렉터리를 대야 한다. 한 test 의 모든 기동이 같은 자리를 써야 상한이 누적된다.
 */
internal val NOTICE_E2E_RUN_STATE: Path = Files.createTempDirectory("6g-notice-e2e-run-state")

/**
 * 시도 원장의 줄 갈래별 개수(D-6G-56) — `PENDING` 은 상한이 세는 것, `HTTP` 는 나간 호출의 결말이다.
 * E2E 가 이것을 **mock 이 받은 요청 수**와 맞댄다: 원장이 센 것을 원장의 합으로 재면 덜 센 것을
 * 볼 수 없다.
 */
internal fun attemptKindCount(
    root: Path,
    kind: String,
): Int =
    runCatching { Files.readString(root.resolve("attempts.jsonl")) }
        .getOrDefault("")
        .lineSequence()
        .count { it.contains("\"kind\":\"$kind\"") }

internal fun attemptLinesOf(root: Path): List<String> =
    Files.readString(root.resolve("attempts.jsonl")).trimEnd('\n').lines()

/**
 * 한 축의 **나간 호출** 줄 수 — 원장의 `HTTP` 줄을 축으로 좁힌다(D-6G2f-3). 쪽 크기가 호출 수를
 * 줄였는지는 mock 이 받은 요청 수와 이 값 **둘로** 본다: 한쪽만 보면 세는 자리의 결함을 그 자리로
 * 재게 된다(D-6G-56 과 같은 이유).
 */
internal fun httpAttemptCountOf(
    root: Path,
    axis: SourceEndpoint,
): Int =
    attemptLinesOf(root).count {
        it.contains("\"axis\":\"${axis.name}\"") && it.contains("\"kind\":\"HTTP\"")
    }

/**
 * 오늘치를 그만큼 써 둔 실행 상태 — **출하 경로로** 적는다(손으로 줄만 쓰면 무결성 장부와 어긋나
 * 기동이 거부되고, 그 거부는 재려는 것이 아니다). 쓰고 나면 잠금을 놓는다.
 */
internal fun seedSpentCallsAt(
    root: Path,
    at: Instant,
    calls: Int,
) {
    val runState = RunStateDirectory(root)
    repeat(calls) {
        runState.attempts.append(
            CollectionAttempt(
                noticeKey = null,
                axis = SourceEndpoint.OPENING_RESULT_LIST,
                outcome = AttemptOutcome.Succeeded,
                at = at,
                kind = AttemptKind.PENDING,
                walk = null,
            ),
        )
    }
    runState.close()
}

/** 이 nonce 의 개찰완료 원문만 — 컨테이너를 test 끼리 나눠 쓰므로 좁힌다. */
private fun openingRowsOf(nonce: String): String =
    "source_endpoint = 'OPENING_COMPLETE' AND payload_fields::text LIKE '%$nonce%'"

/**
 * 공고 **하나**로 좁힌다. 표본에는 상세가 비어 오는 공고가 섞여 있어(D-6G-42) nonce 단위로 세면
 * 「몇 공고가 뽑혔나」가 아니라 「몇 공고가 행을 냈나」에 기대게 된다 — 그 수는 표본 추첨이 바뀌면
 * 같이 움직여, 재려던 것이 흐려진다.
 */
private fun openingRowsOfNotice(notice: String): String =
    "source_endpoint = 'OPENING_COMPLETE' AND payload_fields ->> 'bidNtceNo' = '$notice'"

/** 남은 투찰 원문 전부 — 다시 걸었으면 앞 걷기의 쪽까지 든다(원문은 append-only 다). */
internal fun allOpeningRowsSql(nonce: String): String = openingRowCountOf(openingRowsOf(nonce))

internal fun allOpeningRowsForNoticeSql(notice: String): String = openingRowCountOf(openingRowsOfNotice(notice))

/** 추출이 실제로 쓰는 몫 — (공고, 축)마다 **마지막 걷기**의 행만(D-6G-58). */
internal fun latestWalkOpeningRowsSql(nonce: String): String = latestWalkRowCountOf(openingRowsOf(nonce))

internal fun latestWalkOpeningRowsForNoticeSql(notice: String): String =
    latestWalkRowCountOf(openingRowsOfNotice(notice))

private fun openingRowCountOf(scope: String): String = "SELECT count(*) FROM raw_observation WHERE $scope"

private fun latestWalkRowCountOf(scope: String): String =
    "SELECT count(*) FROM raw_observation r WHERE $scope " +
        "AND r.observed_at = (SELECT max(r2.observed_at) FROM raw_observation r2 " +
        "WHERE r2.source_endpoint = r.source_endpoint " +
        "AND r2.payload_fields ->> 'bidNtceNo' = r.payload_fields ->> 'bidNtceNo')"

/**
 * D-6F9-2 — 오퍼레이션마다 응답이 싣는 세부 분류 키가 다르다(6F-8 실측): 용역은 용역구분·공공조달분류
 * 번호·명, 공사는 주공종이고 주공종은 일부 항목만 채워진다(전기공사업 · 빈 문자열 · 키 없음이 한
 * 슬롯에 섞인다).
 */
internal fun classificationFor(
    category: String,
    index: Int,
): Map<String, String> =
    when (category) {
        "Servc" -> {
            mapOf(
                "srvceDivNm" to if (index == 1) "일반용역" else "기술용역",
                "pubPrcrmntClsfcNo" to SERVICE_CLASS_CODE,
                "pubPrcrmntClsfcNm" to SERVICE_CLASS_NAME,
            )
        }

        else -> {
            when (index) {
                1 -> mapOf("mainCnsttyNm" to CONSTRUCTION_TYPE)
                2 -> mapOf("mainCnsttyNm" to "")
                else -> emptyMap()
            }
        }
    }

/** 빈 문자열로 오는 옵션 값(D-6F8-11) — 새 세부 분류 키도 빈 값은 없는 값이다. */
internal fun blankClassificationFor(category: String): Map<String, String> =
    when (category) {
        "Servc" -> mapOf("srvceDivNm" to "", "pubPrcrmntClsfcNo" to " ", "pubPrcrmntClsfcNm" to "  ")
        else -> mapOf("mainCnsttyNm" to "   ")
    }

internal const val SERVICE_CLASS_CODE = "81111500"
internal const val SERVICE_CLASS_NAME = "정보시스템 개발 서비스"
internal const val CONSTRUCTION_TYPE = "전기공사업"

/** test 마다 다른 공고번호 표식 — 같은 컨테이너를 쓰는 앞 test 의 적재를 물려받지 않는다. */
internal fun newE2ENonce(): String =
    java.util.UUID
        .randomUUID()
        .toString()
        .take(NONCE_CHARS)
        .uppercase()

private const val NONCE_CHARS = 8

/** 실행 동안의 로거 이벤트를 전부 잡는다 — 「로그에 서비스 키도 상호도 없다」를 재는 자리다. */
internal fun attachRootLogCapture(sink: ListAppender<ILoggingEvent>) {
    val root = LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME) as Logger
    root.level = Level.DEBUG
    (LoggerFactory.getLogger("com.sun.net.httpserver") as Logger).level = Level.WARN
    if (!sink.isStarted) sink.start()
    if (!root.isAttached(sink)) root.addAppender(sink)
}

/**
 * 표준 출력·오류를 [run] 이 도는 동안 잡아 [into] 로 넘긴다(D-6G-73) — 서비스 키가 새는 가장 흔한
 * 길은 정상 로그가 아니라 **실패 경로**이고, Boot 의 실패 보고는 로거가 아니라 이 채널로 나간다.
 *
 * **기동도 블록 안이다**(D-6G2c-19 (a)). 앞 판의 한 하네스는 `.run()` 을 `try` **밖**에 두어 기동이
 * 던지면 `finally` 가 돌지 않았고, 그래서 잡은 출력이 **앞 실행의 것**으로 남아 실패 경로에 심은
 * 누출 둘이 초록이었다. [into] 는 던지든 끝나든 **그 실행의** 출력을 받는다.
 */
internal fun <T> capturingStdio(
    into: (String) -> Unit,
    run: () -> T,
): T {
    val stdio = ByteArrayOutputStream()
    val originalOut = System.out
    val originalErr = System.err
    System.setOut(PrintStream(stdio, true, StandardCharsets.UTF_8))
    System.setErr(PrintStream(stdio, true, StandardCharsets.UTF_8))
    return try {
        run()
    } finally {
        System.setOut(originalOut)
        System.setErr(originalErr)
        into(stdio.toString(StandardCharsets.UTF_8))
    }
}

/**
 * **부재 단언의 대상** — 로거 **메시지**에 예외 cause 체인 전체와 그 실행의 표준 출력·오류를 더한다
 * (D-6G-73). 서비스 키가 새는 가장 흔한 길은 정상 로그가 아니라 **실패 경로의 스택 트레이스**이고,
 * 전송 예외의 메시지에는 요청 URI 가 실린다(그 질의에 인코딩된 키가 있다).
 *
 * **자리가 하나인 사유는 규율의 통일이다**(M17/17I 라운드 5). 갈래 셋이 같은 꼴을 각자 갖고 있었고
 * 그 가운데 하나는 메시지만 보고 있었다 — 사본이 셋이면 다음 갈래가 어느 축을 보는지는 저자 몫이
 * 되고, 한 자리면 갈릴 수 없다(중복 래칫이 그 사본 둘을 셌다).
 */
internal fun capturedEverythingOf(
    logs: ListAppender<ILoggingEvent>,
    stdio: String,
): String =
    logs.list.joinToString("\n") { event ->
        event.formattedMessage + "\n" + event.throwableProxy?.let(ThrowableProxyUtil::asString).orEmpty()
    } + "\n" + stdio

/** 한 줄짜리 조회 — E2E 가 적재 결과를 실 DB 에서 센다. */
internal fun <T> queryOne(
    dataSource: DataSource,
    sql: String,
    read: (ResultSet) -> T,
): T =
    dataSource.connection.use { connection ->
        connection.createStatement().use { statement ->
            statement.executeQuery(sql).use { rows ->
                rows.next()
                read(rows)
            }
        }
    }

/**
 * E2E 의 **격리 DB 한 벌**(M17/17I 수정 라운드 3) — 컨테이너를 띄우고 그 자리를 가리키는
 * `DataSource` 를 준다. 앞 판은 같은 열한 줄을 하네스마다 복사해 두었다(중복 래칫이 그것을 세웠다).
 *
 * 이미지 핀·계정 이름을 한 자리에 두는 것이 덤이 아니다: 갈래마다 다른 값을 쓰면 「운영과 같은 판」이
 * 갈래마다 다른 뜻이 된다. **DB 이름만** 갈래가 정한다(한 JVM 에 여러 컨테이너가 함께 산다).
 */
internal fun e2ePostgres(databaseName: String): PostgreSQLContainer =
    PostgreSQLContainer(DockerImageName.parse(E2E_POSTGRES_IMAGE))
        .withDatabaseName(databaseName)
        .withUsername(E2E_POSTGRES_USER)
        .withPassword(E2E_POSTGRES_PASSWORD)
        .also { it.start() }

/** 그 컨테이너를 가리키는 `DataSource` — 심기와 세기가 러너와 **같은 DB** 를 본다. */
internal fun e2eDataSource(container: PostgreSQLContainer): DataSource =
    PGSimpleDataSource().apply {
        setUrl(container.jdbcUrl)
        user = container.username
        password = container.password
    }

/**
 * 일회 러너 하나를 **출하 조립으로** 띄우고 그 run 의 종료 코드를 돌려준다(M17/17I 수정 라운드 3 —
 * 하네스마다 복사돼 있던 스물한 줄).
 *
 * `finally` 에서 닫는다: 기동이 던지는 판(상한 구성 오류·배선 거부)이 E2E 의 단언 대상이고, 그때
 * 컨텍스트를 닫지 않으면 실패한 기동마다 풀과 스레드가 test JVM 에 남는다.
 */
internal fun bootCollectionOnce(
    logs: ListAppender<ILoggingEvent>,
    properties: Map<String, String>,
): List<Int> {
    var context: ConfigurableApplicationContext? = null
    try {
        context =
            SpringApplicationBuilder(
                BidVectorApplication::class.java,
                CollectionTerminationTestConfiguration::class.java,
                FixedClockTestConfiguration::class.java,
            ).properties(PRODUCTION_DISPATCH_PROPERTIES + properties)
                .listeners(ApplicationListener<ApplicationPreparedEvent> { attachRootLogCapture(logs) })
                .run()
        return context.getBean(RecordingCollectionTermination::class.java).exitCodes.toList()
    } finally {
        context?.close()
    }
}

/** 운영과 같은 판으로 핀한다 — 갈래마다 다른 이미지를 쓰면 「같은 DB 판에서 돌았다」가 거짓이 된다. */
private const val E2E_POSTGRES_IMAGE = "postgres:16.4"

private const val E2E_POSTGRES_USER = "bidvector_admin"

/** fixture 자격이다 — 운영 어디에도 없다(컨테이너는 test JVM 과 함께 죽는다). */
private const val E2E_POSTGRES_PASSWORD = "bidvector_test_only"
