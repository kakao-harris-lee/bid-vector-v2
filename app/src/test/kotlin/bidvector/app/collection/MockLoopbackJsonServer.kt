package bidvector.app.collection

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * E2E mock 들이 공유하는 **loopback 서버 한 벌**(M17/17I 수정 라운드 3) — 띄우고, 주소를 알려 주고,
 * 닫는다. 네트워크는 나가지 않는다(127.0.0.1 · 포트 0).
 *
 * 갈래마다 다른 것은 `respond` 하나뿐인데 앞 판은 **그 한 벌을 mock 마다 복사**해 두었다(중복 래칫이
 * 네 번째 사본에서 그것을 세웠다). 여기 한 자리로 모으면 「포트 0 으로 띄운다 · 경로는 `/mock` ·
 * 스레드 풀을 쓴다 · 닫을 때 풀까지 내린다」가 한 번만 적힌다 — 그 넷이 갈리면 어느 갈래의 E2E 가
 * 조용히 다른 서버를 쓰게 된다.
 *
 * 닫을 때 **스레드 풀까지 내린다**: `stop(0)` 만 하면 `newCachedThreadPool` 의 스레드가 test JVM 에
 * 남고, 기동이 던지는 판을 재는 E2E 는 그 자리를 여러 번 지난다.
 */
internal class MockLoopbackJsonServer(
    respond: (HttpExchange) -> Unit,
) : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

    val baseUrl: String get() = "http://127.0.0.1:${server.address.port}/mock"

    init {
        server.createContext("/mock") { exchange -> respond(exchange) }
        server.executor = Executors.newCachedThreadPool()
        server.start()
    }

    override fun close() {
        server.stop(0)
        (server.executor as? ExecutorService)?.shutdownNow()
    }
}

/** JSON 본문을 그대로 돌려준다 — 모든 mock 의 마지막 세 줄이 같은 꼴이라 그 꼴도 한 자리에 둔다. */
internal fun HttpExchange.respondJson(body: String) {
    val bytes = body.toByteArray(Charsets.UTF_8)
    responseHeaders.add("Content-Type", "application/json; charset=utf-8")
    sendResponseHeaders(MOCK_HTTP_OK, bytes.size.toLong())
    responseBody.use { it.write(bytes) }
}

private const val MOCK_HTTP_OK = 200
