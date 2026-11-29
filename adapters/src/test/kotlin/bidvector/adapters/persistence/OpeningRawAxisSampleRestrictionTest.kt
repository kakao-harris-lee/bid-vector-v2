package bidvector.adapters.persistence

import bidvector.procurement.NOTICE_NUMBER_RAW_KEY
import bidvector.procurement.NOTICE_ROUND_RAW_KEY
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.ObservationKey
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceEndpoint
import bidvector.sharedkernel.NoticeRound
import bidvector.workflow.collection.NoticeKeyHash
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant

private val WALK: Instant = Instant.parse("2026-11-20T01:00:00Z")

/**
 * M16/16A 계약 갱신 ① — **승격의 원문 읽기가 확정 표본의 키로 한정된다.**
 *
 * 앞 판은 보존 창 안의 개찰 축 적격 행을 **전부** 공고별 지도에 올린 뒤 use case 가 표본으로 걸렀다.
 * 그 모양에서 힙은 표본 크기가 아니라 **표 크기**의 함수이고, 주기 운영은 하루 약 12 만 행씩 그 표를
 * 늘린다(16A 착수 실측) — 운영 app 의 cgroup 한도(2 GiB)를 몇 주 안에 넘는다. 한정이 **질의**로
 * 내려가면 그 축이 표본 크기로 묶인다.
 *
 * **이 판이 재는 것은 「무엇이 메모리에 올라오는가」다** — 산출(canonical 쓰기)이 바뀌지 않는다는 것은
 * 기존 승격 test 전건이 재고, 여기서는 **읽기 경계**를 잰다. 둘을 한 판에 섞으면 어느 쪽이 붉은지
 * 가릴 수 없다.
 */
class OpeningRawAxisSampleRestrictionTest : PersistenceTestSupport() {
    private fun idOf(
        number: String,
        round: String = "000",
    ) = NoticeId(NoticeNumber.of(number), NoticeRound.of(round))

    /**
     * 확정 표본이 싣는 것과 **같은 키**다 — 정규화된 식별자의 해시다(`PromoteOpeningResultsUseCase`
     * 가 `NoticeKeyHash.of(group.noticeId.number.value, group.noticeId.round.value)` 로 짓는 그 값).
     */
    private fun keyOf(id: NoticeId): String = NoticeKeyHash.of(id.number.value, id.round.value).value

    /** 원문 한 행 — `payload_fields` 의 식별자 칸을 **원문 그대로** 싣는다(정규화하지 않는다). */
    private fun seedRaw(
        rawNumber: String,
        rawRound: String,
        endpoint: SourceEndpoint = SourceEndpoint.OPENING_COMPLETE,
        fields: Map<String, String> = mapOf("prcbdrNm" to "FIXTURE", "opengRank" to "1"),
    ): ObservationKey =
        appendRawObservation(
            RawNoticeObservation.of(
                fields =
                    fields.mapKeys { (name, _) -> RawKey(name) } +
                        mapOf(NOTICE_NUMBER_RAW_KEY to rawNumber, NOTICE_ROUND_RAW_KEY to rawRound),
                sourceEndpoint = endpoint,
                observedAt = WALK,
                sourceDivision = null,
            ),
        )

    /**
     * 한정 술어를 **표본 키 집합에서** 짓는다 — 출하의 use case 와 같은 식이다. 집합을 그대로 넘기지
     * 않는 이유는 port 가 술어를 받기 때문이고(층 경계 — 구현이 키 해시 타입을 이름으로 부르지 않는다),
     * 그래서 이 판들이 재는 것은 「**정규화된** 식별자의 키로 물었을 때 구현이 그 공고를 찾는가」다.
     */
    private fun read(sample: Set<String>) =
        JdbcOpeningRawAxisSource(dataSource()).readOpeningAxes(Instant.EPOCH) { id ->
            NoticeKeyHash.of(id.number.value, id.round.value).value in sample
        }

    @Test
    fun `표본 키 밖 공고의 행은 메모리에 올라오지 않는다`() {
        val inside = idOf("R26AA00000001-00")
        val outside = idOf("R26AA00000002-00")
        seedRaw(inside.number.value, inside.round.value)
        seedRaw(outside.number.value, outside.round.value)

        val read = read(setOf(keyOf(inside)))

        read.groups.map { it.noticeId } shouldContainExactly listOf(inside)
    }

    /**
     * **빈 집합은 「전부」가 아니다**(fail-closed). 확정 표본은 비어 있을 수 없지만(`빈 표본은
     * 확정하지 않는다`), 이 port 의 새 인자는 **공개 표면**이라 그 값에서 「한정 없음」으로 되돌아가는
     * 길을 두지 않는다 — 되돌아가면 바로 앞 판의 힙이다.
     */
    @Test
    fun `표본 키가 비면 한 공고도 읽지 않는다`() {
        val id = idOf("R26AA00000003-00")
        seedRaw(id.number.value, id.round.value)

        read(emptySet()).groups.shouldBeEmpty()
    }

    /**
     * **키는 정규화된 식별자의 해시이고, 원문 칸은 정규화되지 않은 글자를 싣는다.**
     *
     * 이 판이 막는 것은 한정을 **SQL 안에서 해시로** 거는 꼴이다. 그 꼴은 `payload_fields` 의 원문
     * 글자를 해시하므로, 공백·소문자가 든 공고번호에서 `NoticeNumber` 의 정규화
     * (trim · 공백 run → `-` · ASCII 대문자화)와 **다른 값**이 나와 그 공고가 **조용히 승격에서
     * 빠진다**. 정규화 규칙의 사본을 SQL 에 두지 않는다는 규율이 이 자리에서 측정으로 선다.
     */
    @Test
    fun `원문 식별자가 정규화 전 글자여도 정규화된 키로 찾는다`() {
        val raw = "r26aa 00000004-00"
        val normalized = idOf(raw)
        normalized.number.value shouldBe "R26AA-00000004-00"
        seedRaw(raw, "000")

        read(setOf(keyOf(normalized))).groups.map { it.noticeId } shouldContainExactly listOf(normalized)
    }

    /**
     * 키를 갖지 못한 행의 계수는 **한정 뒤에도 남는다**(D-6G2d-8 ⓐ 와 같은 규율) — 한정이 그 행을
     * 「표본 밖」으로 접어 세지 않으면 「왜 승격이 비었나」를 물을 자리가 사라진다.
     */
    @Test
    fun `공고 식별자가 서지 않는 행은 한정 뒤에도 계수된다 — 그 수는 식별 걸음의 행 수다`() {
        val id = idOf("R26AA00000005-00")
        seedRaw(id.number.value, id.round.value)
        // **같은 키 없는 식별자로 둘** 심는다(cr r1 A-L1). 한 행이면 「1」이 어느 걸음에서 왔는지
        // 구별되지 않는다 — 적격 걸음은 그 쌍을 **받지 않으므로**(식별 걸음이 걸렀다) 그 수는 식별
        // 걸음의 `count(*)` 에서만 올 수 있고, 둘을 심으면 그 사실이 값으로 선다.
        seedRaw("   ", "000", fields = mapOf("prcbdrNm" to "A"))
        seedRaw("   ", "000", fields = mapOf("prcbdrNm" to "B"))

        val read = read(setOf(keyOf(id)))

        read.groups.map { it.noticeId } shouldContainExactly listOf(id)
        read.unkeyedRows shouldBe 2
    }

    /**
     * **적격 걸음의 `unkeyedRows` 는 구조적으로 0 이다**(cr r1 A-L1) — 그 걸음이 받는 쌍은 식별 걸음에서
     * `noticeIdOfRaw` 가 non-null 을 낸 것만이고 `groupRows` 의 `noticeIdOf` 는 **같은 함수**를 부른다.
     * 그래서 더하기의 둘째 항은 더할 것이 없다. 분기를 지우지 않고 **주장을 바꿔 측정으로 잠근다**:
     * 키 없는 행이 **하나도 없는** 입력에서 그 계수가 0 이고, 위 판이 키 없는 행의 수를 식별 걸음에서
     * 센다 — 둘이 함께 그 더하기의 두 항을 가른다.
     */
    @Test
    fun `키 없는 행이 없으면 계수가 0 이다`() {
        val id = idOf("R26AA00000008-00")
        seedRaw(id.number.value, id.round.value)
        seedRaw(id.number.value, id.round.value, endpoint = SourceEndpoint.RESERVE_PRICE_DETAIL)

        val read = read(setOf(keyOf(id)))

        read.groups.map { it.noticeId } shouldContainExactly listOf(id)
        read.unkeyedRows shouldBe 0
    }

    /**
     * 제외 계수는 **표 전체의 축**이라 한정과 무관하다(`masked` 는 누적 · `expired` 는 이 실행의 창).
     * 한정이 그 둘을 함께 좁히면 운영자가 「영구 제외가 몇 행인가」를 표본마다 다른 수로 읽는다.
     */
    @Test
    fun `제외 계수는 표본 한정에 좁혀지지 않는다`() {
        val inside = idOf("R26AA00000006-00")
        val outside = idOf("R26AA00000007-00")
        seedRaw(inside.number.value, inside.round.value)
        val maskedOutside = seedRaw(outside.number.value, outside.round.value)
        dataSource().connection.use { connection ->
            connection
                .prepareStatement(
                    "UPDATE raw_observation SET pii_masked_at = now() WHERE observation_key = ?",
                ).use {
                    it.setString(1, maskedOutside.value)
                    it.executeUpdate() shouldBe 1
                }
        }

        read(setOf(keyOf(inside))).maskedRows shouldBe 1
    }
}
