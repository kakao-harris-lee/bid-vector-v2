package bidvector.workflow.bidding

import bidvector.bidding.NoticeSnapshot
import bidvector.sharedkernel.EffectiveFrom
import bidvector.sharedkernel.PolicyVersion
import bidvector.sharedkernel.Resolution
import bidvector.workflow.notificationinbox.NotificationInboxOutcome
import bidvector.workflow.notificationinbox.NotificationInboxPort
import java.time.Instant
import java.time.Period

/**
 * 건 use case 조립의 **한 자리** — 이 패키지의 test class 둘(`BidCaseWorkflowTest` ·
 * `BidCaseRemovalTest`)이 같은 조립을 쓴다. 사본을 두면 한쪽만 고쳐지고, 중복 래칫이 그 사본을
 * 센다(`bidding` 모듈의 `BidFixtures.kt` 와 같은 자리).
 *
 * **공고 마감을 인자로 받는다** — 「아직 미래다」와 「이미 지났다」가 이 조립을 쓰는 test 의 축이기
 * 때문이다. 마감 포트는 **모든 키에 값을 낸다**: 「키 부재 = 공고 행 없음」은 다른 축이고, 그 축을
 * 재는 test 는 자기 포트를 짓는다(이 조립을 쓰지 않는다).
 */
internal fun bidCaseWorkflow(
    store: BidCaseStorePort,
    now: Instant,
    deadline: Instant?,
    projections: NoticeProjectionQueryPort = NoticeProjectionQueryPort { emptyMap() },
): BidCaseWorkflow =
    BidCaseWorkflow(
        cases = store,
        noticeProjections = projections,
        deadlines = { keys -> keys.associateWith { NoticeDeadline(deadline) } },
        // 스냅샷은 **서버가 뜬다** — 이 이중체가 그 자리를 메운다(요청이 실어 오지 않는다).
        snapshots = { _, takenAt ->
            NoticeSnapshot(
                noticeRevisionNumber = 1L,
                takenAt = takenAt,
                deadlineAt = deadline,
                floorRate = null,
                baseAmount = null,
            )
        },
        clock = { now },
        retentionPolicy =
            Resolution.Resolved(
                EvidenceRetentionPolicyData(Period.ofYears(3)),
                PolicyVersion(EffectiveFrom.Initial, "test"),
            ),
        // 되비춤 자체는 `BidCaseNotificationTest` 가 잰다 — 이 조립은 전이가 알림 포트에 기대지
        // 않는다는 사실만 유지한다(무엇을 돌려주든 이것을 쓰는 단언이 흔들리지 않는다).
        notifications = NotificationInboxPort { NotificationInboxOutcome.Created },
    )
