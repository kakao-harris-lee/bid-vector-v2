package bidvector.adapters.persistence

import bidvector.procurement.AwardMethodAxis
import bidvector.procurement.KONEPS_COLLECTION_POLICY
import bidvector.procurement.KonepsCollectionPolicyData
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceEndpoint
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.Resolution
import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

private val EARLY_WALK = Instant.parse("2026-09-24T09:53:29Z")
private val LATE_WALK = Instant.parse("2026-10-02T10:53:59Z")

private const val SMALL_SUM = "소액수의견적-소액수의견적(2인 이상 견적)"
private const val QUALIFICATION = "적격심사제"

/**
 * M16/16A1 — 공고 목록 원문에서 낙찰방법명을 읽는 어댑터. **어느 행을 읽는가가 계약의 일부다**
 * (계약 갱신 ①): 스냅숏 조립이 목록 축에서 고르는 행과 같아야 규칙 표가 본 값과 술어가 본 값이
 * 갈리지 않는다(우회 ⓒ).
 *
 * 시각 둘은 6G 자료의 모양 그대로다 — 공고 목록 갈래가 방법명 필드 계약이 서기 **전**(09-24)과
 * **후**(10-02)에 각각 걸었고, 그래서 같은 공고에 「칸이 없는 이른 행」과 「값이 있는 늦은 행」이
 * 함께 있다. 적재 순서로 고르면 그 공고가 방법명을 잃는다.
 */
class JdbcAwardMethodSourceTest : PersistenceTestSupport() {
    @Test
    fun `같은 공고에 걷기가 둘이면 늦은 걷기의 방법명을 읽는다`() {
        val id = noticeId("20260924001-00")
        // 이른 걷기 — 계약이 서기 전이라 그 칸이 아예 없다.
        appendRawObservation(noticeListRow("20260924001-00", method = null, at = EARLY_WALK))
        appendRawObservation(noticeListRow("20260924001-00", method = SMALL_SUM, at = LATE_WALK))

        source().awardMethodsOf(listOf(id)) shouldBe mapOf(id to AwardMethodAxis.Named(SMALL_SUM))
    }

    /**
     * 음성 대조 — **행 선택을 이른 걷기로 바꿔치우면** 이 공고는 「방법명 없음」이 된다. 그 선택으로
     * 6G 자료를 재면 표본의 4 분의 1 이 방법명을 잃고 집합 등식이 깨진다(계약 갱신 ① 완료 기준 3).
     * 그 바꿔치움이 재는 축이 있다는 것을 여기서 보인다: 늦은 행만 지우면 같은 공고가 부재로 답한다.
     */
    @Test
    fun `이른 걷기만 있으면 방법명 없음이다 — 행 선택이 답을 가른다`() {
        val id = noticeId("20260924002-00")
        appendRawObservation(noticeListRow("20260924002-00", method = null, at = EARLY_WALK))

        source().awardMethodsOf(listOf(id)) shouldBe mapOf(id to AwardMethodAxis.NoMethodName)
    }

    /** 공백뿐인 값은 **부재**다(원천이 옵션 칸을 빈 문자열로 낸다) — 「값」 갈래에 들이지 않는다. */
    @Test
    fun `방법명이 공백뿐이면 방법명 없음이다`() {
        val id = noticeId("20260924003-00")
        appendRawObservation(noticeListRow("20260924003-00", method = "   ", at = LATE_WALK))

        source().awardMethodsOf(listOf(id)) shouldBe mapOf(id to AwardMethodAxis.NoMethodName)
    }

    /** 공고 목록 행이 아예 없는 공고는 **결과에 없다** — 부르는 쪽이 그것을 「행 없음」으로 읽는다. */
    @Test
    fun `공고 목록 행이 없는 공고는 결과에 없다`() {
        appendRawObservation(noticeListRow("20260924004-00", method = SMALL_SUM, at = LATE_WALK))

        source().awardMethodsOf(listOf(noticeId("20260924005-00"))).shouldBeEmpty()
    }

    /**
     * 번호·차수는 **도메인 규칙으로** 접은 뒤 맞댄다(형제 [JdbcCollectedAxisStore] 와 같은 이유) —
     * 원문과 canonical 을 SQL 에서 그대로 맞대면 소문자가 든 번호에서 조용히 빗나간다.
     */
    @Test
    fun `원문이 소문자여도 canonical 공고와 맞는다`() {
        val id = noticeId("2026abc-01")
        appendRawObservation(noticeListRow("2026abc-01", method = QUALIFICATION, at = LATE_WALK))

        source().awardMethodsOf(listOf(id)) shouldBe mapOf(id to AwardMethodAxis.Named(QUALIFICATION))
    }

    /** 차수가 다르면 **다른 공고**다 — 기본값으로 접으면 다른 차수의 방법명이 그 공고를 답한다. */
    @Test
    fun `차수가 다른 행은 그 공고의 방법명이 아니다`() {
        appendRawObservation(
            RawNoticeObservation.of(
                mapOf(
                    RawKey("bidNtceNo") to "20260924006-00",
                    RawKey("bidNtceOrd") to "001",
                    RawKey("sucsfbidMthdNm") to SMALL_SUM,
                ),
                SourceEndpoint.NOTICE_LIST,
                LATE_WALK,
            ),
        )

        source().awardMethodsOf(listOf(noticeId("20260924006-00"))).shouldBeEmpty()
    }

    /** 개찰 축 원문은 이 축이 아니다 — 같은 공고의 다른 끝점 행이 방법명을 답하지 않는다. */
    @Test
    fun `다른 끝점의 행은 읽지 않는다`() {
        appendRawObservation(
            RawNoticeObservation.of(
                mapOf(
                    RawKey("bidNtceNo") to "20260924007-00",
                    RawKey("bidNtceOrd") to "000",
                    RawKey("sucsfbidMthdNm") to SMALL_SUM,
                ),
                SourceEndpoint.OPENING_RESULT_LIST,
                LATE_WALK,
            ),
        )

        source().awardMethodsOf(listOf(noticeId("20260924007-00"))).shouldBeEmpty()
    }

    @Test
    fun `물어본 공고가 없으면 질의하지 않는다`() {
        source().awardMethodsOf(emptyList()).shouldBeEmpty()
    }

    private fun source() = JdbcAwardMethodSource(dataSource(), policy())

    private fun policy(): KonepsCollectionPolicyData =
        when (val resolution = KONEPS_COLLECTION_POLICY.resolve(LocalDate.of(2026, 9, 7))) {
            is Resolution.Resolved -> resolution.value
            is Resolution.NotApplicable -> error("운영 정책이 해석되지 않는다: ${resolution.reason}")
        }

    private fun noticeId(number: String): NoticeId = NoticeId(NoticeNumber.of(number), NoticeRound.of("000"))

    /** `method` 가 `null` 이면 그 칸을 **싣지 않는다** — 계약이 서기 전 걷기의 모양이다. */
    private fun noticeListRow(
        number: String,
        method: String?,
        at: Instant,
    ): RawNoticeObservation =
        RawNoticeObservation.of(
            buildMap {
                put(RawKey("bidNtceNo"), number)
                put(RawKey("bidNtceOrd"), "000")
                method?.let { put(RawKey("sucsfbidMthdNm"), it) }
            },
            SourceEndpoint.NOTICE_LIST,
            at,
        )
}
