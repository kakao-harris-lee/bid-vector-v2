package bidvector.adapters.notificationinbox

import bidvector.adapters.persistence.ConnectionSource
import bidvector.adapters.persistence.DataSourceConnectionSource
import bidvector.bidding.BidKind
import bidvector.bidding.BidStateTag
import bidvector.bidding.NoticeKey
import bidvector.procurement.NoticeStatus
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.NoticeRound
import bidvector.workflow.bidding.NotificationSweepCandidatePort
import bidvector.workflow.bidding.NotificationSweepCase
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import javax.sql.DataSource

/**
 * 훑기 후보의 production 구현(M7/7C③-b) — **읽기 하나뿐**이라 이 포트를 쥔 코드가 무엇도 바꿀 수
 * 없다(`OpeningResultFactsPort` 와 같은 규율).
 *
 * 판정을 여기서 하지 않는다 — 창은 KST 달력일로 세는 순수 함수(`sweepNotificationsFor`)의 일이고,
 * 이 클래스는 「무엇을 읽었는가」만 나른다. 그 경계 덕에 창 판정 전수가 Testcontainers 없이 돈다.
 */
class JdbcNotificationSweepCandidates(
    private val connections: ConnectionSource,
) : NotificationSweepCandidatePort {
    /** 조립이 쓰는 생성자 — `DataSource` 하나를 받는다(`ConnectionSource` 는 adapters 안의 타입이다). */
    constructor(dataSource: DataSource) : this(DataSourceConnectionSource(dataSource))

    override fun candidates(
        now: Instant,
        horizon: Instant,
    ): List<NotificationSweepCase> =
        connections.withConnection { connection ->
            connection.prepareStatement(NotificationSweepSql.SELECT_SWEEP_CANDIDATES).use { statement ->
                val from = Timestamp.from(now)
                val to = Timestamp.from(horizon)
                // 자리는 문장의 순서 그대로다(취소 상태의 투영 · 마감 창 · 서류 창 · 개정 축의
                // 마감 하한) — 숫자를 손으로 적으면 문장을 고칠 때 둘이 갈린다(기존 어댑터들과
                // 같은 관례).
                var index = 1
                statement.setString(index++, CANCELLED_NOTICE_STATUS)
                statement.setTimestamp(index++, from)
                statement.setTimestamp(index++, to)
                statement.setTimestamp(index++, from)
                statement.setTimestamp(index++, to)
                statement.setTimestamp(index++, from)
                statement.setString(index, CANCELLED_NOTICE_STATUS)
                statement.executeQuery().use { rows ->
                    buildList {
                        while (rows.next()) {
                            add(rows.toSweepCase())
                        }
                    }
                }
            }
        }
}

/**
 * 행 → 값. 상태 꼬리표와 **투찰 종류**는 `valueOf` 로 복원한다 — 어휘가 코드와 DB CHECK 양쪽에
 * 있고 그 둘이 갈렸다면 **불가능한 상태**라 조용히 기본값으로 접지 않는다(어댑터의 기존 관례).
 * 투찰 종류를 `REAL` 로 접는 기본값을 두면 서면 건의 소식이 실투찰 묶음에 적힌다.
 */
private fun ResultSet.toSweepCase(): NotificationSweepCase =
    NotificationSweepCase(
        account = AccountId(getLong("account_id")),
        notice = NoticeKey(getString("notice_number"), NoticeRound.of(getString("notice_round"))),
        bidKind = BidKind.valueOf(getString("bid_kind")),
        state = BidStateTag.valueOf(getString("state")),
        deadlineAt = getTimestamp("effective_deadline_at")?.toInstant(),
        documentDueAt = getTimestamp("document_due_at")?.toInstant(),
        openedAt = getTimestamp("created_at").toInstant(),
        // 공고 행이 없으면 둘 다 `null` 이다(LEFT JOIN) — `getLong` 은 0 을 내므로 `wasNull` 로 가른다.
        noticeRevision = getLong("notice_revision").takeUnless { wasNull() },
        noticeUpdatedAt = getTimestamp("notice_updated_at")?.toInstant(),
        // 「취소인가」는 문장이 이미 불리언으로 접어 왔다 — 여기서 상태 어휘를 복원하지 않는다.
        noticeCancelled = getBoolean("notice_cancelled"),
    )

/**
 * 저장된 공고 상태가 「취소」일 때의 **글자** — 정본은 도메인 열거 하나다(`NoticeStatus` 를 쓰는
 * 쓰기 경로가 `name` 을 그대로 적는다, `NoticeRow.toNoticeRow`). 사본을 두지 않으므로 등식 test
 * 가 따로 필요 없고, 이 상수가 다른 값을 가리키면 상태 **전수**를 심는 실 DB test 가 붉는다.
 */
private val CANCELLED_NOTICE_STATUS: String = NoticeStatus.Cancelled.name
