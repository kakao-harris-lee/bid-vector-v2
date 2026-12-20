package bidvector.app.collection

import com.sun.net.httpserver.HttpExchange
import java.util.concurrent.CopyOnWriteArrayList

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
    /**
     * 요청한 공고가 내는 응답 항목들 — **함수**다. 공고마다 다른 꼴을 먹일 수 있어야 하기 때문이다
     * (M19/19A: 12-18 표본의 꼴 넷을 한 run 에 함께 먹인다). 공고 키를 받는 이유는 응답이 그 두 칸을
     * **에코**해야 하기 때문이고, 그 사유는 아래 클래스 KDoc 에 있다.
     */
    private val itemsOf: (number: String, round: String) -> List<Map<String, String>>,
) : AutoCloseable {
    private val server = MockLoopbackJsonServer { exchange -> respond(exchange) }

    /** 받은 요청의 `bidNtceNo|bidNtceOrd` 전수 — 호출 수와 그 대상이 함께 선다. */
    val requestedNotices = CopyOnWriteArrayList<String>()

    /**
     * 받은 요청의 **원시 질의 전수** — 서비스 키 부재 단언의 **비공허 증인**이다(수정 라운드 4 ·
     * Codex r3 medium). 키가 실제로 wire 에 실린 꼴(URL 인코딩)을 여기서 읽으므로 「로그에 없다」가
     * 「애초에 아무것도 보내지 않았다」와 갈린다.
     */
    val queries = CopyOnWriteArrayList<String>()

    val baseUrl: String get() = server.baseUrl

    override fun close() {
        server.close()
    }

    private fun respond(exchange: HttpExchange) {
        val query = exchange.requestURI.rawQuery.orEmpty()
        queries += query
        val operation = exchange.requestURI.path.substringAfterLast('/')
        require(operation == LICENSE_LIMIT_MOCK_OPERATION) { "면허제한 목록 외의 오퍼레이션: $operation" }
        val number = requireNotNull(mockQueryParam(query, "bidNtceNo")) { "요청에 공고번호가 없다" }
        val round = requireNotNull(mockQueryParam(query, "bidNtceOrd")) { "요청에 차수가 없다" }
        requestedNotices += "$number|$round"
        val items = itemsOf(number, round)
        exchange.respondJson(mockKonepsEnvelope(items, items.size, page = 1, rows = MOCK_DEFAULT_PAGE_ROWS))
    }
}

/**
 * 면허제한 응답 항목 하나 — 값이 **없는 칸은 키 자체를 싣지 않는다**(부재 = 없음. 빈 문자열을 넣으면
 * 「있는데 못 읽었다」가 되어 다른 거동을 탄다).
 */
internal fun licenseLimitItem(
    number: String,
    round: String,
    serialNo: String,
    groupNo: String? = null,
    licenseName: String? = null,
    permittedIndustries: String? = null,
    mainFields: String? = null,
): Map<String, String> =
    listOfNotNull(
        "bidNtceNo" to number,
        "bidNtceOrd" to round,
        "lmtSno" to serialNo,
        groupNo?.let { "lmtGrpNo" to it },
        licenseName?.let { "lcnsLmtNm" to it },
        permittedIndustries?.let { "permsnIndstrytyList" to it },
        mainFields?.let { "indstrytyMfrcFldList" to it },
    ).toMap()

/**
 * mock 이 받는 오퍼레이션 이름 — **출하 기본값과 같아야 한다**(`RequirementCollectionProperties`
 * 의 `operationPath`). 상수를 여기 두고 test 가 그 등식을 단언한다: 배선이 다른 경로를 부르면 이
 * mock 이 `require` 로 거부하므로 「경로가 조용히 바뀌었다」가 초록으로 지나가지 않는다.
 */
internal const val LICENSE_LIMIT_MOCK_OPERATION = "getBidPblancListInfoLicenseLimit02"
