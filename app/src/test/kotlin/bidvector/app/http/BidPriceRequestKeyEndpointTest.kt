package bidvector.app.http

import bidvector.workflow.event.CorrelationId
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test

/**
 * **요청 키 축의 HTTP 거동**(M17/17D · codex r3 R3 · r4 H4 · vr r4-F3).
 *
 * 되살림 축과 **다른 class** 인 것은 길이 한도 때문이고(형제 `JdbcEvaluationSnapshotRequestKeyTest`
 * 가 같은 사유로 갈렸다), 가르는 선도 같다: 이 자리는 「**같은 요청을 두 번 받았을 때**」와 「키를
 * 보내지 않았을 때」만 잰다.
 *
 * 넷.
 *  ① 직렬 재시도 — 행 하나 · 알림함 한 번 · **같은 상관 ID**(둘째 평가가 돌지 않았다는 증인).
 *  ② 키 없는 요청 — 200 이고 **매번** 새로 적힌다(멱등이 서지 않는다 · 상관 ID 가 다르다).
 *  ③ 쓰기 직전에 남의 행이 도착하는 경우 — **적힌 그 행**으로 수렴한다.
 *  ④ 같은 키로 다른 인자 — 400 이고 앞 공고의 판정을 주지 않는다.
 */
class BidPriceRequestKeyEndpointTest : BidPriceEvaluationHarness() {
    /**
     * **R3 — 같은 요청 키의 둘째 평가는 적재되지 않고 첫 결과가 그대로 나간다**(codex r3).
     *
     * 응답만 유실된 요청을 운영자가 다시 보내는 자리다. 재는 것 셋: 행이 하나 · **같은
     * `correlationId`**(둘째 응답이 그때 적힌 그 평가라는 증인) · 그 응답이 복원과 같은 꼴이다.
     * 행 수만 세면 「둘째 평가가 돌고 결과만 버린 판」과 가르지 못한다 — 상관 ID 가 그것을 가른다.
     */
    @Test
    fun `같은 요청 키의 둘째 평가는 적재하지 않고 첫 결과를 그대로 낸다`() {
        val key = nextEvaluationRequestKey()

        val first = evaluate("17D-R3-SAME", requestKey = key)
        val second = evaluate("17D-R3-SAME", requestKey = key)

        withClue("같은 요청이 두 행을 만들었다") { snapshots.storedCount() shouldBe 1 }
        withClue("둘째 요청이 평가를 다시 돌렸다 — 알림함이 한 번 더 움직인다") {
            inbox.records.size shouldBe 1
        }
        val landed = snapshots.onlyStored().correlationId.value
        withClue("첫 응답이 적힌 그 평가가 아니다") { first shouldContain landed }
        withClue("둘째 응답이 첫 결과가 아니다 — 평가가 다시 돌았다") { second shouldContain landed }
    }

    /**
     * **요청 키 없이 보낸 평가는 받는다 — 멱등만 서지 않는다**(운영자 결정 2026-12-05 H4).
     *
     * 필수로 두면 배포 순간 열려 있던 탭의 옛 번들이 첫 평가 요청에서 400 을 받고, 그 운영자는
     * 자기가 무엇을 잘못했는지 알 수 없다. 그래서 키 없는 요청을 **앞 판 거동으로** 받는다:
     * 매번 평가하고 매번 적힌다. 두 응답의 상관 ID 가 **다른 것**이 「다시 평가했다」의 증인이다
     * (행 수만 세면 「한 번 평가하고 두 번 적은 판」과 가르지 못한다).
     */
    @Test
    fun `요청 키 없이 보낸 평가는 200 이고 매번 새로 적힌다`() {
        val first = evaluate("17D-H4-NOKEY", requestKey = null)
        val second = evaluate("17D-H4-NOKEY", requestKey = null)

        withClue("키 없는 둘째 요청이 멱등으로 접혔다") { snapshots.storedCount() shouldBe 2 }
        val firstCorrelation = requireNotNull(CORRELATION_ID.find(first)?.groupValues?.get(1))
        val secondCorrelation = requireNotNull(CORRELATION_ID.find(second)?.groupValues?.get(1))
        withClue("둘째 응답이 첫 결과를 되냈다 — 키가 없는데 멱등이 섰다") {
            secondCorrelation shouldNotBe firstCorrelation
        }
    }

    /**
     * **서버는 키를 지어내지 않는다**(verifier r5-F1). 부재를 부재로 적는 것이 H4 의 사유다 —
     * 추가 전용 장부의 그 열은 「어느 요청이 이 행을 만들었나」에 답하므로, 서버가 지은 값이 적히면
     * **아무 요청도 보낸 적 없는 값**이 그 답이 된다.
     *
     * 이 주장은 응답으로는 서지 않는다: 지어낸 무작위 키도 「행 둘 · 상관 ID 다름」을 그대로
     * 만족한다. 그래서 **적힌 열**을 읽는다.
     */
    @Test
    fun `키 없이 보낸 요청의 적힌 키는 비어 있다 — 서버가 짓지 않는다`() {
        evaluate("17D-R5-NOKEY-COLUMN", requestKey = null)

        withClue("키 없는 요청이 적힌 키를 얻었다 — 서버가 지어냈다") {
            snapshots.storedRequestKeys() shouldBe listOf(null)
        }
    }

    /**
     * **쓰기 **직전**에 남의 행이 도착하면 적힌 그 행으로 수렴한다**(verifier r4-F3).
     *
     * 직렬 재시도는 쓰기 **전**의 되읽기에서 갈리므로 컨트롤러의 수렴 경로를 **한 번도 지나지
     * 않는다** — 그 경로를 끄는 변이가 초록이었다(verifier S4: `AlreadyStored` 가지를 늘 거짓으로).
     * 계약은 그 경우 둘째 응답이 **적힌 그 판정**을 든다고 주장한다(두 탭이 같은 요청에 대해 다른
     * 상관 ID 를 보지 않는다). 그 주장을 여기서 잠근다.
     */
    @Test
    fun `쓰기 직전에 같은 키의 행이 도착하면 적힌 그 행으로 수렴한다`() {
        val arriving = CorrelationId("17d-r4-arriving-correlation")
        snapshots.arriveDuringNextWrite(arriving)

        val body = evaluate("17D-R4-RACE")

        withClue("행이 둘이다 — 수렴이 아니라 각자 적혔다") { snapshots.storedCount() shouldBe 1 }
        withClue("자기 평가 결과를 냈다 — 적힌 행으로 수렴하지 않았다") { body shouldContain arriving.value }
        withClue("음성 대조 — 적힌 행이 그 상관 ID 를 든다(단언이 공허하지 않다)") {
            snapshots.onlyStored().correlationId shouldBe arriving
        }
    }

    /**
     * **같은 키로 다른 인자를 보내면 400 이다**(codex r3 R3). 요청 키는 논리적 요청 **하나**의
     * 이름이고 유일 제약의 범위는 계정이다 — 키를 재사용해 다른 공고를 물으면 그것은 재시도가
     * 아니다. 그 요청에 **앞 공고의 판정**을 답으로 주면 운영자는 지금 공고의 판정으로 읽는다.
     */
    @Test
    fun `같은 요청 키로 다른 공고를 물으면 400 이고 앞 공고의 판정을 주지 않는다`() {
        val key = nextEvaluationRequestKey()
        val first = evaluate("17D-R3-REUSE-A", requestKey = key)
        notices.notice =
            bidPriceNotice(
                id = bidPriceNoticeId("17D-R3-REUSE-B"),
                floorRate = publishedFloorRate("0.87745"),
            )

        val response =
            session.post(
                AccountScopedRoutes.BID_PRICE_REQUESTS,
                """
                {"requestKey":"$key","noticeNumber":"17D-R3-REUSE-B",
                 "noticeRound":"000","currentActiveBids":0}
                """.trimIndent(),
            )

        response.statusCode.value() shouldBe BAD_REQUEST
        response.body.orEmpty() shouldContain ErrorCode.INVALID_REQUEST
        withClue("거부한 요청이 앞 공고의 판정을 실었다") {
            response.body.orEmpty() shouldNotContain snapshots.onlyStored().correlationId.value
        }
        withClue("첫 평가는 그대로 서 있다") { first shouldContain "17D-R3-REUSE-A" }
        withClue("거부가 행을 만들었다") { snapshots.storedCount() shouldBe 1 }
    }
}
