package bidvector.workflow.bidding

import bidvector.bidding.BidStateTag
import bidvector.workflow.notificationinbox.NotificationFact
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * **공고의 변화가 낳는 알림**(개정 · 취소)의 순수 판정 — 시간이 낳는 알림과 조건의 모양이 다르다.
 * 그쪽은 KST 달력일 창이고 이쪽은 **공고 행의 갱신과 건을 담은 시각의 비교**다. 사실의 시각도
 * 갈린다: 그쪽은 달력일의 시작이고 이쪽은 공고 행의 갱신 시각이다.
 *
 * 두 축을 한 class 에 두는 것은 서로가 서로의 대조이기 때문이다 — 「마감 미경과」 조건이 개정에는
 * 있고 취소에는 **없다**, 「입찰함 밖」 조건은 둘 다에 있다, 그리고 둘은 **함께 설 수 있다**.
 * 공용 하네스는 [NotificationSweepFixture] 다.
 */
class NoticeChangeSweepTest : NotificationSweepFixture() {
    // --- 공고 개정 축 -----------------------------------------------------------

    private fun revised(
        revision: Long? = 2L,
        updatedAt: Instant? = now.minusSeconds(3_600),
        openedAt: Instant = now.minusSeconds(86_400),
        deadlineAt: Instant? = kst(2026, 11, 5, 11, 0),
        state: BidStateTag = BidStateTag.WATCHING,
    ) = case(
        state = state,
        deadlineAt = deadlineAt,
        openedAt = openedAt,
        noticeRevision = revision,
        noticeUpdatedAt = updatedAt,
    )

    @Test
    fun `담은 뒤에 개정된 공고는 알린다`() {
        factsOf(revised()) shouldBe listOf(NotificationFact.NoticeRevised)
    }

    /** **사실의 시각은 개정 시각**이다 — 훑은 시각이 아니다. */
    @Test
    fun `공고 개정 알림의 시각은 개정이 일어난 시각이다`() {
        val changedAt = now.minusSeconds(7_200)
        sweepNotificationsFor(revised(updatedAt = changedAt), now, policy).single().occurredAt shouldBe changedAt
    }

    @Test
    fun `첫 적재뿐인 공고는 개정이 아니다`() {
        factsOf(revised(revision = 1L)).shouldBeEmpty()
    }

    @Test
    fun `담기 전의 개정은 알리지 않는다`() {
        factsOf(revised(openedAt = now.minusSeconds(60))).shouldBeEmpty()
    }

    @Test
    fun `공고 행이 없으면 개정을 알 수 없다`() {
        factsOf(revised(revision = null)).shouldBeEmpty()
        factsOf(revised(updatedAt = null)).shouldBeEmpty()
    }

    @Test
    fun `마감이 지난 공고의 개정은 할 일을 바꾸지 않는다`() {
        factsOf(revised(deadlineAt = now.minusSeconds(60))).shouldBeEmpty()
    }

    /**
     * D-13 ② — **뺀 건은 입찰함 밖**이라 공고 개정 알림이 서지 않는다. 그 알림의 관련성은 「이
     * 계정이 그 건을 담았다」가 지는데 뺀 건에는 그것이 없다. 술어의 상태 축은 **전이표에서 유도한
     * 집합**이고(빼는 명령의 도착) 손으로 적은 목록이 아니다.
     */
    @Test
    fun `뺀 건의 공고 개정은 알리지 않는다`() {
        factsOf(revised(state = BidStateTag.REMOVED_FROM_BID_BOX)).shouldBeEmpty()
    }

    /**
     * **거동을 넓히지 않았다는 증인**(D-13 · D-20 ①) — 건너뛴 건은 **지금처럼** 개정 알림을 받는다.
     * 건너뜀은 여전히 입찰함의 기록이고, 그 알림이 결함인지 의도인지는 18E 가 정할 일이 아니었다
     * (`OPEN-18E-SKIPPED-NOTICE-REVISION-ALERT`). 어느 쪽으로 정하든 이 단언이 먼저 붉는다 —
     * 그래서 이 줄은 「아직 고치지 않았다」가 아니라 **무엇을 고치지 않았는가의 기록**이다.
     */
    @Test
    fun `건너뛴 건의 공고 개정은 지금처럼 알린다 — 넓히지 않은 자리의 증인`() {
        factsOf(revised(state = BidStateTag.SKIPPED)) shouldBe listOf(NotificationFact.NoticeRevised)
    }

    /** 시간 기반 하나 + 개정 하나는 **함께 선다** — 서로 다른 종류라 항목도 둘이다. */
    @Test
    fun `마감 임박과 공고 개정은 한 건에서 함께 설 수 있다`() {
        factsOf(revised(deadlineAt = kst(2026, 11, 1, 11, 0))) shouldBe
            listOf(NotificationFact.BidDeadlineImminent, NotificationFact.NoticeRevised)
    }

    // --- 공고 취소 축 (M19/19D) -------------------------------------------------

    /**
     * 취소 축의 하네스 — [revised] 와 **기본값이 다르다**. 개정 축은 「개정이 있었다」를 기본으로
     * 두지만 여기서는 개정 번호를 올리지 않는다(취소 관측이 정정공고를 동반한다는 보장이 없다).
     */
    private fun cancelled(
        updatedAt: Instant? = now.minusSeconds(3_600),
        openedAt: Instant = now.minusSeconds(86_400),
        deadlineAt: Instant? = kst(2026, 11, 5, 11, 0),
        state: BidStateTag = BidStateTag.WATCHING,
        noticeCancelled: Boolean = true,
    ) = case(
        state = state,
        deadlineAt = deadlineAt,
        openedAt = openedAt,
        noticeUpdatedAt = updatedAt,
        noticeCancelled = noticeCancelled,
    )

    @Test
    fun `담은 뒤에 취소된 공고는 알린다`() {
        factsOf(cancelled()) shouldBe listOf(NotificationFact.NoticeCancelled)
    }

    /** 음성 대조 — 취소가 아닌 건은 조용하다(같은 하네스에서 축 하나만 뒤집는다). */
    @Test
    fun `취소가 아닌 공고는 알리지 않는다`() {
        factsOf(cancelled(noticeCancelled = false)).shouldBeEmpty()
    }

    /**
     * **마감 조건이 없다**(D-3) — 개정 축의 다섯 조건 가운데 「마감 미경과」가 이 축에는 없다.
     * 마감이 멀면 시간 창 셋 어디에도 들지 않고, 마감이 지났으면 개정 축이 스스로 닫는다. 두
     * 끝을 함께 재는 것은 「마감으로 좁히는」 변이가 **한쪽만** 막아도 붉게 하기 위해서다.
     *
     * 지난 마감 쪽이 더 무겁다: 투찰을 마친 건의 공고가 취소된 것은 그 운영자가 가장 알아야 할
     * 소식이고, 그 건은 이미 마감 축·서류 축의 모집단 밖이다.
     */
    @Test
    fun `마감이 멀어도 이미 지났어도 취소는 알린다`() {
        factsOf(cancelled(deadlineAt = now.plusSeconds(30 * 86_400L))) shouldBe
            listOf(NotificationFact.NoticeCancelled)
        factsOf(cancelled(deadlineAt = now.minusSeconds(60))) shouldBe
            listOf(NotificationFact.NoticeCancelled)
        factsOf(cancelled(deadlineAt = null)) shouldBe listOf(NotificationFact.NoticeCancelled)
    }

    /**
     * 담을 때 **이미** 취소였던 건에는 알리지 않는다 — 담기 화면의 카드가 그 사실을 이미 말했다
     * (19C). 경계는 **반개구간**이다: 공고 행의 갱신이 담은 시각과 **같으면** 「뒤」가 아니다.
     */
    @Test
    fun `담기 전에 끝난 취소는 알리지 않는다 — 같은 시각은 뒤가 아니다`() {
        val openedAt = now.minusSeconds(600)

        factsOf(cancelled(updatedAt = openedAt.minusSeconds(1), openedAt = openedAt)).shouldBeEmpty()
        factsOf(cancelled(updatedAt = openedAt, openedAt = openedAt)).shouldBeEmpty()
        factsOf(cancelled(updatedAt = openedAt.plusSeconds(1), openedAt = openedAt)) shouldBe
            listOf(NotificationFact.NoticeCancelled)
    }

    /** 공고 행이 없으면 **언제 취소됐는지도 모른다** — 그 축은 행과 함께 사라진다. */
    @Test
    fun `공고 행이 없으면 취소를 알 수 없다`() {
        factsOf(cancelled(updatedAt = null)).shouldBeEmpty()
    }

    /** D-3 — 「입찰함 밖」 축은 18E 가 개정 축에 세운 그대로다(뺀 건은 받지 않는다). */
    @Test
    fun `뺀 건의 공고 취소는 알리지 않는다`() {
        factsOf(cancelled(state = BidStateTag.REMOVED_FROM_BID_BOX)).shouldBeEmpty()
    }

    /**
     * **거동을 넓히지 않았다는 증인** — 건너뛴 건은 개정 알림과 **같은 축**을 따라 취소도 받는다.
     * 그 결정은 `OPEN-18E-SKIPPED-NOTICE-REVISION-ALERT` 가 들고 있고 19D 는 닫지 않았다 —
     * 어느 쪽으로 정하든 이 단언과 개정 쪽 짝이 **함께** 붉는다.
     */
    @Test
    fun `건너뛴 건의 공고 취소는 개정과 같은 축을 따른다 — 넓히지 않은 자리의 증인`() {
        factsOf(cancelled(state = BidStateTag.SKIPPED)) shouldBe listOf(NotificationFact.NoticeCancelled)
    }

    /**
     * **사실의 시각은 공고 행의 갱신 시각이다**(D-4) — 달력일의 시작이 아니다. 달력일을 쓰면
     * 같은 항목이 날마다 목록 맨 위로 올라와 새 소식처럼 보인다(목록은 `occurred_at` 의 역순).
     *
     * 음성 대조로 **훑은 시각이 아님**도 같은 자리에서 본다 — 두 시각에 훑어도 값이 같다.
     */
    @Test
    fun `공고 취소 알림의 시각은 공고 행의 갱신 시각이다`() {
        val changedAt = kst(2026, 10, 30, 9, 30)
        val case = cancelled(updatedAt = changedAt, openedAt = kst(2026, 10, 20, 0, 0))
        val laterSweep = kst(2026, 11, 1, 22, 0)

        sweepNotificationsFor(case, now, policy).single().occurredAt shouldBe changedAt
        sweepNotificationsFor(case, laterSweep, policy).single().occurredAt shouldBe changedAt
        // 음성 대조 — 위 두 단언이 「달력일 시작」 가설을 가르려면 **두 훑기가 서로 다른 KST
        // 달력일**이어야 한다. 그 전제를 **쓰는 두 순간에서 직접** 뽑는다: 손으로 적은 날짜 쌍은
        // 둘째 훑기 시각을 같은 날로 옮기는 편집을 따라오지 못하고 그대로 초록이다.
        kstDayOf(now) shouldNotBe kstDayOf(laterSweep)
    }

    /**
     * **하나가 다른 것을 가리지 않는다** — 정정공고가 떴고 그 뒤 취소된 공고는 두 소식을 다 낸다.
     * 종류가 둘이라 알림함의 키도 둘이고, 접으면 운영자가 「바뀌었다」만 보고 작업을 이어 간다.
     */
    @Test
    fun `공고 개정과 공고 취소는 한 건에서 함께 선다`() {
        val both = cancelled().copy(noticeRevision = 2L)

        factsOf(both) shouldBe listOf(NotificationFact.NoticeRevised, NotificationFact.NoticeCancelled)
    }
}
