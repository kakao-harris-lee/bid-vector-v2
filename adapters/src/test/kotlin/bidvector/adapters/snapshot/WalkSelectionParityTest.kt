package bidvector.adapters.snapshot

import bidvector.adapters.persistence.JdbcAwardMethodSource
import bidvector.procurement.AwardMethodAxis
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceEndpoint
import bidvector.sharedkernel.NoticeRound
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant

private const val EARLY_METHOD = "소액수의견적-소액수의견적(2인 이상 견적)"
private const val LATE_METHOD = "적격심사제-추정가격이 4억원 미만"

/**
 * M16/16A1 — **두 선택기가 같은 행을 고른다**(code-review r1 M1 · verifier r1 F-4).
 *
 * 계약 갱신 ① 과 우회 ⓒ 는 「거르기가 읽는 행 == 스냅숏 조립이 읽는 행」을 계약으로 든다. 그 등식은
 * 두 파일의 산문으로만 서 있었고, 코드에는 실제로 가름이 둘이었다(조립은 적재가 이른 행, 어댑터는
 * 관측 키가 작은 행). 이 test 가 **같은 dev DB 에서 두 선택기를 함께 돌려** 같은 방법명을 내는지 잰다.
 *
 * 선택 규칙을 한 함수로 뽑지 않은 이유: 조립은 한 걷기의 **행 전부**를 모아 축별로 쓰고(복수예가 15 행)
 * 어댑터는 공고마다 **한 행**을 고른다 — 모양이 달라 공통 함수가 그 둘을 다 설명하지 못한다. 조립 쪽
 * 코드를 그 모양에 맞추는 것은 **M8 판정 입력이 가리키는 추출 경로의 거동**을 건드리는 일이라 하지
 * 않았다. 대신 어댑터를 조립의 규칙으로 맞추고 그 등식을 여기서 잰다.
 *
 * 잠기지 않는 잔여 하나: 목록 축에 **원장 결말 줄**이 생기면 조립은 그 걷기의 행만 통과시키고 어댑터는
 * 무조건 최대 `observed_at` 을 본다. 오늘 그 줄을 쓰는 자리가 없어(결말 줄은 상세 축 넷만) 발화하지
 * 않는다 — `OPEN-16A1-WALK-SELECTOR` 가 든다.
 */
class WalkSelectionParityTest : SnapshotSourceTestBase() {
    @Test
    fun `걷기가 둘이면 두 선택기가 같은 방법명을 고른다 — 늦은 걷기`() {
        val number = syntheticNumbers(1..1).single()
        seedNotice(number, lateObservedAt = observedAt.plusSeconds(reWalkGapSeconds))

        snapshotMethodNameOf(number) shouldBe LATE_METHOD
        adapterMethodNameOf(number) shouldBe LATE_METHOD
    }

    /**
     * 같은 `observed_at` 이 둘이면 **먼저 적재된 행**이다(`inserted_at` 이 `default now()` 라 적재
     * 순서가 곧 그 순서다). 앞 판의 어댑터는 여기서 **관측 키**로 갈라 조립과 다른 답을 낼 수 있었다.
     *
     * **이 판이 그 둘을 가르는지 test 가 스스로 단언한다.** 관측 키는 내용 해시라 두 행의 키 순서가
     * 적재 순서와 **같을 수도** 있고, 그러면 앞 판의 가름으로도 같은 답이 나와 이 test 가 공허해진다
     * (음성 대조가 초록이었던 첫 판이 정확히 그 자리였다). 그래서 먼저 적재한 행의 키가 **최소가
     * 아님**을 단언한다 — 아니면 이 fixture 를 고쳐야 한다는 뜻이고, 그 사실이 여기서 붉게 선다.
     */
    @Test
    fun `동시각이면 두 선택기가 먼저 적재된 행을 고른다 — 관측 키로는 갈리는 fixture 다`() {
        val number = syntheticNumbers(2..2).single()
        // 적재 순서를 **키 순서와 어긋나게** 잡는다 — 그러지 않으면 두 규칙이 같은 답을 내고 이 test 가
        // 아무것도 가르지 않는다(실측: 반대 순서에서 그랬다).
        val first = noticeListObservation(number, LATE_METHOD, observedAt)
        val second = noticeListObservation(number, EARLY_METHOD, observedAt)
        val firstKey = appendRawObservation(first)
        val secondKey = appendRawObservation(second)
        persistCanonical(number, first)
        serviceAxes.forEach { axis -> appendRawObservation(detailObservation(number, axis)) }

        // 전제: 관측 키로 가르면 **뒤에 적재된 행**이 이긴다 — 두 규칙의 답이 갈리는 fixture 다.
        (secondKey.value < firstKey.value) shouldBe true

        snapshotMethodNameOf(number) shouldBe LATE_METHOD
        adapterMethodNameOf(number) shouldBe LATE_METHOD
    }

    /** 조립이 읽은 값과 어댑터가 읽은 값이 **같다**는 것이 이 test 의 축이다 — 둘을 직접 맞댄다. */
    @Test
    fun `두 선택기의 답이 서로 같다`() {
        val number = syntheticNumbers(3..3).single()
        seedNotice(number, lateObservedAt = observedAt.plusSeconds(reWalkGapSeconds))

        adapterMethodNameOf(number) shouldBe snapshotMethodNameOf(number)
    }

    /**
     * 공고 하나를 세운다 — 공고 목록 걷기 **둘**(이른 것은 소액수의 · 늦은 것은 적격심사)과 용역 축 셋의
     * 상세, canonical 공고. 적재 순서가 `inserted_at` 순서다.
     */
    private fun seedNotice(
        number: String,
        lateObservedAt: Instant,
    ) {
        val early = noticeListObservation(number, EARLY_METHOD, observedAt)
        appendRawObservation(early)
        appendRawObservation(noticeListObservation(number, LATE_METHOD, lateObservedAt))
        persistCanonical(number, early)
        serviceAxes.forEach { axis -> appendRawObservation(detailObservation(number, axis)) }
    }

    private fun snapshotMethodNameOf(number: String): String? =
        extract(sampleOf(number))
            .rows
            .single()
            .notice.successfulBidMethodName

    private fun adapterMethodNameOf(number: String): String? {
        val id = NoticeId(NoticeNumber.of(number), NoticeRound.of("000"))
        return when (val axis = JdbcAwardMethodSource(dataSource(), policy()).awardMethodsOf(listOf(id))[id]) {
            is AwardMethodAxis.Named -> axis.value
            else -> null
        }
    }

    private fun noticeListObservation(
        number: String,
        method: String,
        at: Instant,
    ): RawNoticeObservation =
        RawNoticeObservation.of(
            mapOf(
                RawKey("bidNtceNo") to number,
                RawKey("bidNtceOrd") to "000",
                RawKey("sucsfbidMthdNm") to method,
            ),
            SourceEndpoint.NOTICE_LIST,
            at,
        )

    private fun detailObservation(
        number: String,
        axis: SourceEndpoint,
    ): RawNoticeObservation =
        RawNoticeObservation.of(
            mapOf(RawKey("bidNtceNo") to number, RawKey("bidNtceOrd") to "000"),
            axis,
            observedAt,
        )
}
