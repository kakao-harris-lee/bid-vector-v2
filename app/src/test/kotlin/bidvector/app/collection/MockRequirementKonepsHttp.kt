package bidvector.app.collection

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * 면허제한 목록 KONEPS mock(M17/17I) — loopback in-process(네트워크 0 · 실 조달청 호출 0).
 *
 * 형제 mock 셋과 따로 두는 이유는 **이 축의 요청이 공고 하나를 지목한다**는 점이다: 목록 축은
 * 기간창으로 걷고 이쪽은 `bidNtceNo`·`bidNtceOrd` 로 한 공고를 부른다. 그래서 응답의 그 두 칸을
 * **요청에서 받아 에코한다** — 어댑터가 「요청한 공고의 응답인가」를 그 두 칸으로 가르므로, 상수로
 * 박아 두면 test 가 그 대조를 우연히 통과하거나 우연히 실패한다.
 *
 * 받은 요청의 공고 키를 전수 기록한다 — 「두 번째 run 이 호출 0 회인가」는 그 목록으로만 선다
 * (저장 행 수가 늘지 않는 것은 **적재를 건너뛴 것**과 **호출하고 버린 것**을 가르지 못한다).
 */
internal class MockRequirementKonepsHttp(
    /** 한 공고가 내는 면허제한 행 — 제한그룹 하나에 순번 둘(묶음이 사는지 보는 자리). */
    private val licenseNames: List<String>,
) : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

    /** 받은 요청의 `bidNtceNo|bidNtceOrd` 전수 — 호출 수와 그 대상이 함께 선다. */
    val requestedNotices = CopyOnWriteArrayList<String>()

    val baseUrl: String get() = "http://127.0.0.1:${server.address.port}/mock"

    init {
        server.createContext("/mock") { exchange -> respond(exchange) }
        server.executor = Executors.newCachedThreadPool()
        server.start()
    }

    override fun close() {
        server.stop(0)
    }

    private fun respond(exchange: HttpExchange) {
        val query = exchange.requestURI.rawQuery.orEmpty()
        val operation = exchange.requestURI.path.substringAfterLast('/')
        require(operation == LICENSE_LIMIT_MOCK_OPERATION) { "면허제한 목록 외의 오퍼레이션: $operation" }
        val number = requireNotNull(paramOf(query, "bidNtceNo")) { "요청에 공고번호가 없다" }
        val round = requireNotNull(paramOf(query, "bidNtceOrd")) { "요청에 차수가 없다" }
        requestedNotices += "$number|$round"
        val items =
            licenseNames.mapIndexed { index, name ->
                mapOf(
                    "bidNtceNo" to number,
                    "bidNtceOrd" to round,
                    "lmtGrpNo" to "1",
                    "lmtSno" to "%06d".format(index + 1),
                    "lcnsLmtNm" to name,
                )
            }
        val bytes =
            mockKonepsEnvelope(items, items.size, page = 1, rows = MOCK_DEFAULT_PAGE_ROWS)
                .toByteArray(StandardCharsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
        exchange.sendResponseHeaders(MOCK_HTTP_OK, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun paramOf(
        query: String,
        name: String,
    ): String? =
        query
            .split('&')
            .firstOrNull { it.startsWith("$name=") }
            ?.substringAfter('=')
            ?.let { URLDecoder.decode(it, StandardCharsets.UTF_8) }
}

/**
 * mock 이 받는 오퍼레이션 이름 — **출하 기본값과 같아야 한다**(`RequirementCollectionProperties`
 * 의 `operationPath`). 상수를 여기 두고 test 가 그 등식을 단언한다: 배선이 다른 경로를 부르면 이
 * mock 이 `require` 로 거부하므로 「경로가 조용히 바뀌었다」가 초록으로 지나가지 않는다.
 */
internal const val LICENSE_LIMIT_MOCK_OPERATION = "getBidPblancListInfoLicenseLimit02"

private const val MOCK_HTTP_OK = 200
