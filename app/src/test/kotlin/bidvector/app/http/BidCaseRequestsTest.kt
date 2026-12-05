package bidvector.app.http

import bidvector.bidding.BidMemo
import bidvector.bidding.EvidenceRef
import bidvector.bidding.SkipReason
import bidvector.bidding.TransitionReason
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/**
 * **요청 값이 도메인 규칙을 어기면 400 이다 — 500 이 아니다**(M7/7B, D-7B-2 작업 중 발견).
 *
 * 값 객체의 `require` 가 던지는 `IllegalArgumentException` 은 기본 처리기에서 500 이 된다.
 * 요청 판독이 그것을 [InvalidEditRequestException](400)으로 옮기는지를 자리마다 잰다 — 차수
 * 형식 · 증빙 참조 길이 · 메모 길이 · 추첨번호 부호. 정상 값은 그대로 통과한다(양성 대조).
 */
class BidCaseRequestsTest {
    private val mapper = JsonMapper.builder().build()

    private fun json(text: String): JsonNode = mapper.readTree(text)

    @Test
    fun `차수 형식이 틀리면 400 이다`() {
        shouldThrow<InvalidEditRequestException> {
            BidCaseRequests.openCase(json("""{"noticeNumber":"R7B-REQ","noticeRound":"00","bidKind":"REAL"}"""))
        }
    }

    @Test
    fun `정상 차수는 그대로 읽힌다 — 양성 대조`() {
        val (notice, _) =
            BidCaseRequests.openCase(json("""{"noticeNumber":"R7B-REQ","noticeRound":"000","bidKind":"REAL"}"""))

        notice.noticeRound.value shouldBe "000"
    }

    @Test
    fun `증빙 참조 · 메모 길이 상한과 추첨번호 부호를 어기면 400 이다`() {
        val tooLongRef = "r".repeat(EvidenceRef.MAX_LENGTH + 1)
        val tooLongMemo = "m".repeat(BidMemo.MAX_LENGTH + 1)

        listOf(
            """"evidenceRef":"$tooLongRef"""",
            """"memo":"$tooLongMemo"""",
            """"drawNumbers":[0]""",
        ).forEach { extra ->
            shouldThrow<InvalidEditRequestException> { BidCaseRequests.submission(json(record(extra))) }
        }
    }

    @Test
    fun `상한 안의 기록은 그대로 읽힌다 — 양성 대조`() {
        val ok = "r".repeat(EvidenceRef.MAX_LENGTH)

        val read = BidCaseRequests.submission(json(record(""""evidenceRef":"$ok","drawNumbers":[3]""")))

        read.drawNumbers shouldBe listOf(3)
    }

    private fun record(extra: String): String =
        """{"amountWon":1000000,"vatTreatment":"INCLUSIVE","submittedAt":"2026-10-23T00:00:00Z",$extra}"""

    /**
     * 요청 문서의 `maxLength` ↔ 도메인 상한 상수, 등식(D-7B-5 C3-M2) — 입찰 건 요청 셋의 문자열 상한 전수를 문서에서 읽는다.
     * 문서와 도메인 중 한쪽만 바뀌면 붉다(생성 타입은 W-5 가 문서와 바이트로 묶는다).
     */
    @Test
    fun `입찰 건 요청 문서의 문자열 상한은 도메인 상한 상수와 같다`() {
        @Suppress("UNCHECKED_CAST")
        val schemas = (loadOpenApiSpec()["components"] as Map<String, Any?>)["schemas"] as Map<String, Any?>
        val documented =
            BID_CASE_REQUEST_SCHEMAS
                .flatMap { name ->
                    @Suppress("UNCHECKED_CAST")
                    val properties = (schemas.getValue(name) as Map<String, Any?>)["properties"] as Map<String, Any?>
                    properties.mapNotNull { (property, schema) ->
                        @Suppress("UNCHECKED_CAST")
                        ((schema as Map<String, Any?>)["maxLength"] as Int?)?.let { "$name.$property" to it }
                    }
                }.toMap()

        documented shouldBe
            mapOf(
                "SkipRequest.reason" to SkipReason.MAX_LENGTH,
                "RecordBidRequest.evidenceRef" to EvidenceRef.MAX_LENGTH,
                "RecordBidRequest.memo" to BidMemo.MAX_LENGTH,
                "CorrectOutcomeRequest.reason" to TransitionReason.MAX_LENGTH,
            )
    }

    /**
     * **계약을 좁히지 않는다**(codex r3 R2 — r1 H2 의 처분을 뒤집는다). 1 천조 벽은 걷었다:
     * 그 벽은 표가 **이미 받아들인 값**(열은 `NUMERIC`, CHECK 상한 2^63−1)을 응답에서 그대로
     * 내보내므로 소비자의 수 표현 문제를 풀지 못하면서, 적법하게 적힌 금액을 **고칠 수 없게**
     * 만들었다(그 행의 금액을 다시 보내면 400).
     *
     * 두 값으로 잰다 — 옛 벽 바로 위(`1e15 + 1`)와 **안전 정수 밖**(2^53+1). 둘 다 읽히는 것이
     * 「계약은 `int64` 다」의 거동이고, 소비자의 한계는 계약이 아니라 **클라이언트**가 진다
     * (web 쪽 test 가 그 자리를 잰다 — 그리지도 고치지도 않는다).
     */
    @Test
    fun `옛 상한 위와 안전 정수 밖의 금액도 요청으로 읽힌다`() {
        val justOverOldWall = 1_000_000_000_000_001L
        val beyondSafeInteger = 9_007_199_254_740_993L

        BidCaseRequests.submission(json(amountRecord(justOverOldWall))).amount.won shouldBe justOverOldWall
        BidCaseRequests.draft(json(amountDraft(justOverOldWall))).amount.won shouldBe justOverOldWall
        BidCaseRequests.submission(json(amountRecord(beyondSafeInteger))).amount.won shouldBe beyondSafeInteger
        BidCaseRequests.draft(json(amountDraft(beyondSafeInteger))).amount.won shouldBe beyondSafeInteger
    }

    /**
     * **문서의 금액 상한은 어디에 있는가** — 집합 등식이다(codex r3 R2). 상한을 든 스키마는
     * 시공능력 둘뿐이고, 그 둘은 **이 slice 전부터** 문서가 들고 있던 자리다(구현은 그 문면을
     * 따라간다). 초안·기록·예산에 상한이 다시 생기면 이 등식이 붉는다 — 계약을 좁히는 변경은
     * 소비자 전환 절차를 요구하므로 조용히 들어오면 안 된다.
     *
     * 이름을 손으로 적지 않고 **문서에서 찾는다**: 금액 칸이 새로 생겨도 그 자리가 상한을 들면
     * 집합에 나타난다.
     */
    @Test
    fun `문서에서 금액 상한을 든 스키마는 시공능력 둘뿐이다`() {
        @Suppress("UNCHECKED_CAST")
        val schemas = (loadOpenApiSpec()["components"] as Map<String, Any?>)["schemas"] as Map<String, Any?>
        val amountFields =
            schemas.mapNotNull { (name, schema) ->
                @Suppress("UNCHECKED_CAST")
                val properties = (schema as Map<String, Any?>)["properties"] as Map<String, Any?>?

                @Suppress("UNCHECKED_CAST")
                val amount = properties?.get("amountWon") as Map<String, Any?>?
                amount?.let { name to it["maximum"] }
            }

        withClue("문서에 금액 칸이 하나도 없다 — 이 등식이 공허하다") {
            amountFields.shouldNotBeEmpty()
        }
        amountFields.filter { it.second != null }.map { it.first }.toSet() shouldBe
            setOf("ConstructionCapacity", "ConstructionCapacityRequest")
    }

    private fun amountRecord(won: Long): String =
        "{\"amountWon\":$won,\"vatTreatment\":\"INCLUSIVE\",\"submittedAt\":\"2026-10-23T00:00:00Z\"}"

    private fun amountDraft(won: Long): String =
        "{\"amountWon\":$won,\"vatTreatment\":\"INCLUSIVE\",\"presentedAt\":\"2026-10-23T00:00:00Z\"}"

    private companion object {
        val BID_CASE_REQUEST_SCHEMAS = listOf("SkipRequest", "RecordBidRequest", "CorrectOutcomeRequest")
    }
}
