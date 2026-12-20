package bidvector.adapters.bidding

import bidvector.adapters.notificationinbox.JdbcNotificationInbox
import bidvector.adapters.notificationinbox.JdbcNotificationInboxStore
import bidvector.adapters.notificationinbox.JdbcNotificationSweepCandidates
import bidvector.bidding.BidKind
import bidvector.bidding.NoticeKey
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.Resolution
import bidvector.workflow.bidding.NOTIFICATION_WINDOW_POLICY
import bidvector.workflow.bidding.NotificationWindowPolicyData
import bidvector.workflow.bidding.SweepNotifications
import bidvector.workflow.notificationinbox.NotificationInboxItem
import bidvector.workflow.notificationinbox.NotificationPageRequest
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * 훑기 후보 질의의 실 DB test 공용 자리 — 축이 둘로 갈리면서 생겼다(M19/19D). 한쪽은 **시간 창**이
 * 집는 모집단(`NotificationSweepCandidatesTest` — 마감 · 서류 기한 · 공고 개정)이고 다른 쪽은
 * **공고의 취소**가 집는 모집단(`NoticeCancelSweepCandidatesTest`)이다. 뒤는 마감 조건이 없어 앞의
 * 창 셋 **밖**에 살고, 그래서 질의의 갈래도 따로다.
 *
 * `bidvector.adapters.bidding` 에 두는 이유는 모집단이 `bid_case` 이고 [BidCaseDbFixture] 의 출하
 * 조립(건 저장소 · 마감 질의 · use case)을 그대로 쓰기 때문이다 — 어댑터 클래스의 패키지가 아니라
 * **읽는 표**를 따라간다.
 */
internal abstract class SweepCandidatesFixture : BidCaseDbFixture() {
    protected val policy: NotificationWindowPolicyData =
        (NOTIFICATION_WINDOW_POLICY.resolve(LocalDate.ofInstant(now, ZoneOffset.UTC)) as Resolution.Resolved).value

    /** 마감이 KST 로 내일인 시각 — 출하 창(D-1)의 한가운데다. */
    protected val tomorrow: Instant = Instant.parse("2026-10-22T05:00:00Z")
    protected val farFuture: Instant = Instant.parse("2026-12-01T05:00:00Z")

    /** 이미 지난 마감 — 시간 창 셋과 개정 축의 「마감 미경과」가 모두 닫히는 자리다(M19/19D). */
    protected val pastDeadline: Instant = Instant.parse("2026-10-20T05:00:00Z")

    protected fun candidates(horizon: Instant = now.plus(Duration.ofDays(policy.horizonDays + 1))) =
        JdbcNotificationSweepCandidates(dataSource()).candidates(now, horizon)

    /** 건 하나를 담는다 — 공고를 먼저 심어 유효 마감이 **공고 행의 값**이 되게 한다. */
    protected fun openCase(
        account: AccountId,
        key: NoticeKey,
        deadline: Instant,
        kind: BidKind = BidKind.REAL,
    ): Long {
        seedNotice(key, deadline)
        return workflow()
            .open(account, key, kind)
            .view.case.id.value
    }

    /** 출하 조립 그대로의 훑기 한 번 — 이중체를 끼우면 실 DB 위에서 선다는 사실이 사라진다. */
    protected fun sweep() =
        SweepNotifications(
            JdbcNotificationSweepCandidates(dataSource()),
            JdbcNotificationInbox(dataSource()),
            { now },
            policy,
        )

    protected fun itemsOf(account: AccountId): List<NotificationInboxItem> =
        JdbcNotificationInboxStore(dataSource())
            .list(account, NotificationPageRequest(page = 0, size = 20, unreadOnly = false))
            .items
}
