package bidvector.workflow.bidding

import bidvector.bidding.BidKind
import bidvector.bidding.BidStateTag
import bidvector.bidding.NoticeKey
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.Resolution
import bidvector.workflow.notificationinbox.NotificationFact
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * 훑기 순수 test 의 공용 자리 — 축이 둘로 갈리면서 생겼다(M19/19D). 한쪽은 **시간이 낳는**
 * 알림(`NotificationSweepTest` — 마감 창 · 서류 기한 창)이고 다른 쪽은 **공고의 변화가 낳는**
 * 알림(`NoticeChangeSweepTest` — 개정 · 취소)이다. 두 축은 조건의 모양이 다르다: 앞은 KST
 * 달력일 창이고 뒤는 공고 행의 갱신과 담은 시각의 비교다.
 *
 * 날짜 경계는 **KST 달력일**이다. 그래서 이 하네스의 시각은 전부 KST 로 짓는다 — UTC 로 지으면
 * 「내일」이 테스트가 도는 시각에 따라 흔들린다.
 */
abstract class NotificationSweepFixture {
    private val zone = ZoneId.of("Asia/Seoul")
    protected val mine = AccountId(1L)
    protected val notice = NoticeKey("R00SWEEP000001", NoticeRound.of("000"))

    /** KST 기준 「오늘 15시」 — 자정 경계에서 멀어 창 판정이 하루 단위로만 움직인다. */
    protected val now: Instant = kst(2026, 10, 31, 15, 0)

    /** 출하 정책 그대로 — 창 값을 test 가 다시 적으면 정책 표와 갈린다. */
    protected val policy: NotificationWindowPolicyData =
        resolvedOrFail(NOTIFICATION_WINDOW_POLICY.resolve(LocalDate.of(2026, 10, 31)))

    protected fun kst(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
    ): Instant =
        LocalDate
            .of(year, month, day)
            .atTime(LocalTime.of(hour, minute))
            .atZone(zone)
            .toInstant()

    /** 그 순간이 속한 **KST 달력일** — 창 판정의 단위다. 영역을 두 자리에 적지 않으려고 여기 둔다. */
    protected fun kstDayOf(at: Instant): LocalDate = LocalDate.ofInstant(at, zone)

    /**
     * 건 하나.
     *
     * **[NotificationSweepCase.noticeCancelled] 의 기본값은 이 하네스에만 있다** — 데이터 클래스에는
     * 없고, 그 KDoc 이 사유를 적는다(기본값을 두면 포트의 이중체가 그 칸을 묵시로 「취소 아님」으로
     * 접는다). 여기서는 그 접기가 안전하다: 취소 축을 재는 test 는 값을 **명시로** 싣고, 생산
     * 어댑터와 러너 test 의 손 생성자는 기본값이 없어 컴파일이 막는다. **공고 축이 하나 더 늘면
     * 이 자리를 먼저 본다** — 그때는 순수 test 전부가 새 칸을 묵시로 접은 채 초록일 수 있다.
     */
    protected fun case(
        state: BidStateTag = BidStateTag.WATCHING,
        deadlineAt: Instant? = null,
        documentDueAt: Instant? = null,
        openedAt: Instant = now.minusSeconds(86_400),
        noticeRevision: Long? = null,
        noticeUpdatedAt: Instant? = null,
        noticeCancelled: Boolean = false,
        notice: NoticeKey = this.notice,
        bidKind: BidKind = BidKind.REAL,
    ) = NotificationSweepCase(
        account = mine,
        notice = notice,
        bidKind = bidKind,
        state = state,
        deadlineAt = deadlineAt,
        documentDueAt = documentDueAt,
        openedAt = openedAt,
        noticeRevision = noticeRevision,
        noticeUpdatedAt = noticeUpdatedAt,
        noticeCancelled = noticeCancelled,
    )

    protected fun factsOf(case: NotificationSweepCase): List<NotificationFact> =
        sweepNotificationsFor(case, now, policy).map { it.fact }

    private fun resolvedOrFail(resolution: Resolution<NotificationWindowPolicyData>): NotificationWindowPolicyData =
        (resolution as Resolution.Resolved).value
}
