package bidvector.app.http

import bidvector.bidding.ActorKind
import bidvector.bidding.BidCase
import bidvector.bidding.BidCaseId
import bidvector.bidding.BidDraft
import bidvector.bidding.BidKind
import bidvector.bidding.BidRecordEntry
import bidvector.bidding.BidState
import bidvector.bidding.BidStateTag
import bidvector.bidding.NoticeKey
import bidvector.bidding.NoticeSnapshot
import bidvector.bidding.OPEN_CASE_COMMAND
import bidvector.bidding.TransitionEffect
import bidvector.bidding.tag
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.Resolution
import bidvector.workflow.bidding.AppliedTransition
import bidvector.workflow.bidding.BidCaseStorePort
import bidvector.workflow.bidding.BidCaseWorkflow
import bidvector.workflow.bidding.BidWorksheetReadPort
import bidvector.workflow.bidding.EVIDENCE_RETENTION_POLICY
import bidvector.workflow.bidding.EvidenceRetentionPolicyData
import bidvector.workflow.bidding.NoticeDeadline
import bidvector.workflow.bidding.NoticeDeadlineQueryPort
import bidvector.workflow.bidding.NoticeProjection
import bidvector.workflow.bidding.NoticeProjectionQueryPort
import bidvector.workflow.bidding.OpenCaseResult
import bidvector.workflow.bidding.TimelineEntry
import bidvector.workflow.bidding.TransitionWrite
import java.time.Instant
import java.time.LocalDate

/**
 * 입찰 건의 HTTP 층 이중체(M7/7B) — 실 DB 없이 **운반 층 거동만** 잰다.
 *
 * 소유 필터를 이 fake 도 스스로 진다. 그래야 운반 층 test 가 「주체가 전달되는가」를 볼 수
 * 있다 — 실제 질의가 계정으로 좁혀지는지는 `BidCaseOwnershipTest`(실 DB)가 따로 잰다.
 *
 * **M17/17D ② — 초안·기록을 들고 있는다.** 앞 판은 전이가 나르는 효과(`applied.effect`)를 버렸고,
 * 그래서 운반 층에서 「적은 것이 되읽히는가」를 잴 수 없었다. 같은 이중체가 쓰기와 읽기를 함께
 * 지므로 HTTP 층 test 가 **POST 로 담고 GET 으로 되읽는** 한 바퀴를 실제로 돈다(실 질의의 계정
 * 술어는 `BidWorksheetReadTest`(실 DB)가 따로 잰다).
 */
class InMemoryBidCaseStore :
    BidCaseStorePort,
    BidWorksheetReadPort {
    private class Row(
        val account: AccountId,
        var case: BidCase,
        val timeline: MutableList<TimelineEntry> = mutableListOf(),
        // 초안은 **추가 전용**이라 여럿이다 — 되읽기가 마지막을 내는지 이 이중체에서도 잴 수 있게.
        val drafts: MutableList<BidDraft> = mutableListOf(),
        var record: BidRecordEntry? = null,
    )

    override fun latestDraft(
        account: AccountId,
        caseId: BidCaseId,
    ): BidDraft? = ownedRow(account, caseId)?.drafts?.lastOrNull()

    override fun record(
        account: AccountId,
        caseId: BidCaseId,
    ): BidRecordEntry? = ownedRow(account, caseId)?.record

    private fun ownedRow(
        account: AccountId,
        caseId: BidCaseId,
    ): Row? = rows[caseId.value]?.takeIf { it.account.value == account.value }

    private val rows = mutableMapOf<Long, Row>()
    private var nextId = 1L

    override fun open(
        account: AccountId,
        notice: NoticeKey,
        kind: BidKind,
        at: Instant,
        deadlineAt: Instant?,
    ): OpenCaseResult {
        val existing =
            rows.values.firstOrNull {
                it.account.value == account.value && it.case.notice == notice && it.case.kind == kind
            }
        if (existing != null) return OpenCaseResult.AlreadyOpen(existing.case)
        val id = BidCaseId(nextId++)
        val case =
            BidCase(
                id,
                notice,
                kind,
                BidState.Watching,
                caseVersion = 0,
                outcomeNoticeExpectedAt = null,
                deadlineAt = deadlineAt,
            )
        // 실 어댑터(`JdbcBidCaseStore.open`)처럼 **생성 전이 한 줄**을 남긴다(검토 C-M7) — 빠지면 이
        // 이중체 위의 「담은 직후 타임라인」이 실 DB 와 갈린다.
        rows[id.value] = Row(account, case, mutableListOf(creationEntry(at)))
        return OpenCaseResult.Opened(case)
    }

    private fun creationEntry(at: Instant): TimelineEntry =
        TimelineEntry(
            caseVersion = 0,
            fromState = null,
            toState = BidStateTag.WATCHING,
            command = OPEN_CASE_COMMAND,
            actorKind = ActorKind.USER,
            actorDetail = null,
            reason = null,
            retroactive = false,
            occurredAt = at,
        )

    /** 상위집합 — 마감을 모르므로 상태로만 좁힌다(판정은 use case 가 다시 한다, 포트 KDoc). */
    override fun settleCandidates(
        account: AccountId,
        kind: BidKind,
        judgedStates: Set<BidStateTag>,
        now: Instant,
    ): List<BidCase> =
        rows.values
            .filter { it.account.value == account.value && it.case.kind == kind }
            .filter { it.case.state.tag in judgedStates || it.case.state.tag == BidStateTag.DEADLINE_PASSED_UNRECORDED }
            .map { it.case }

    override fun load(
        account: AccountId,
        caseId: BidCaseId,
    ): BidCase? = rows[caseId.value]?.takeIf { it.account.value == account.value }?.case

    override fun list(
        account: AccountId,
        kind: BidKind,
        state: BidStateTag?,
        excluded: Set<BidStateTag>,
    ): List<BidCase> =
        rows.values
            .filter { it.account.value == account.value && it.case.kind == kind }
            .filter { state == null || it.case.state.tag == state }
            .filter { it.case.state.tag !in excluded }
            .map { it.case }

    override fun timeline(
        account: AccountId,
        caseId: BidCaseId,
    ): List<TimelineEntry> = rows[caseId.value]?.takeIf { it.account.value == account.value }?.timeline.orEmpty()

    override fun applyTransition(
        account: AccountId,
        applied: AppliedTransition,
    ): TransitionWrite {
        val row = rows[applied.caseId.value]?.takeIf { it.account.value == account.value }
        return if (row == null) {
            TransitionWrite.CaseNotFound
        } else if (row.case.caseVersion != applied.expectedVersion) {
            TransitionWrite.VersionConflict
        } else {
            append(row, applied)
        }
    }

    private fun append(
        row: Row,
        applied: AppliedTransition,
    ): TransitionWrite {
        // 효과를 **소진 `when`** 으로 받는다 — 효과가 늘면 이 자리가 컴파일에서 멈춘다.
        when (val effect = applied.effect) {
            is TransitionEffect.DraftWritten -> row.drafts += effect.draft
            is TransitionEffect.RecordWritten -> row.record = effect.record
            TransitionEffect.None -> Unit
        }
        val nextVersion = row.case.caseVersion + 1
        row.case = row.case.copy(state = applied.next, caseVersion = nextVersion)
        row.timeline +=
            TimelineEntry(
                caseVersion = nextVersion,
                fromState = applied.fromState.tag,
                toState = applied.next.tag,
                command = applied.command.name,
                actorKind = applied.actorKind,
                actorDetail = applied.actorDetail,
                reason = applied.reason?.value,
                retroactive = applied.retroactive,
                occurredAt = applied.occurredAt,
            )
        return TransitionWrite.Applied
    }
}

/** 공고 스냅샷 이중체 — 늘 같은 판을 낸다(운반 층은 스냅샷 **내용**을 보지 않는다). */
fun fixedNoticeSnapshot(takenAt: Instant): NoticeSnapshot =
    NoticeSnapshot(
        noticeRevisionNumber = 1L,
        takenAt = takenAt,
        deadlineAt = takenAt.plusSeconds(1800),
        floorRate = null,
        baseAmount = null,
    )

/**
 * test 가 옮기는 공고 마감(검토 r2 C2-N6) — 앞 판의 이중체는 마감이 늘 「지금 + 30분」이라 운반 층에서 마감 판정의
 * 어느 축도 잴 수 없었다. [at] 을 정하면 모든 공고의 마감이 그 값이고, [rowPresent] 를 끄면 공고 행이 없는 것(파기)과
 * 같다. [reset] 이 기본값으로 돌린다.
 */
class MovableNoticeDeadlines(
    private val clock: FixedClock,
) : NoticeDeadlineQueryPort {
    @Volatile
    var at: Instant? = null

    @Volatile
    var rowPresent: Boolean = true

    @Volatile
    private var explicit: Boolean = false

    /** 마감을 정한다 — `null` 이면 공고 행은 있고 마감이 미정이다. */
    fun set(deadline: Instant?) {
        at = deadline
        explicit = true
    }

    fun reset() {
        at = null
        explicit = false
        rowPresent = true
    }

    override fun deadlines(notices: Set<NoticeKey>): Map<NoticeKey, NoticeDeadline> =
        if (!rowPresent) {
            emptyMap()
        } else {
            val deadline = if (explicit) at else clock.now().plusSeconds(DEFAULT_AHEAD_SECONDS)
            notices.associateWith { NoticeDeadline(deadline) }
        }

    private companion object {
        const val DEFAULT_AHEAD_SECONDS = 1800L
    }
}

/**
 * test 가 옮기는 공고 표시 칸(M14/14E) — [MovableNoticeDeadlines] 와 **같은 꼴**이다. [rowPresent] 를
 * 끄면 그 키의 공고 행이 없는 것(파기 · 미수집)이고, 켠 채 [title] 만 비우면 행은 있고 제목 칸이 빈
 * 것이다. 그 둘이 HTTP 층에서 다른 응답이 되는지가 이 이중체가 여는 축이다.
 */
class MovableNoticeProjections : NoticeProjectionQueryPort {
    @Volatile
    var rowPresent: Boolean = true

    @Volatile
    var title: String? = DEFAULT_TITLE

    @Volatile
    var demandAgencyName: String? = DEFAULT_DEMAND_AGENCY

    @Volatile
    var noticeAgencyName: String? = DEFAULT_NOTICE_AGENCY

    /** 저장된 공고 상태(M19/19C) — 행이 있으면 언제나 값이 있다. */
    @Volatile
    var status: String = DEFAULT_STATUS

    /**
     * 그 번호로 수집된 가장 높은 차수(M19/19C). `null` 이면 **그 건 자신의 차수**다 — 새 차수가
     * 없는 평범한 갈래이고, 이중체는 그 갈래를 기본으로 둔다.
     */
    @Volatile
    var latestRound: String? = null

    fun reset() {
        rowPresent = true
        title = DEFAULT_TITLE
        demandAgencyName = DEFAULT_DEMAND_AGENCY
        noticeAgencyName = DEFAULT_NOTICE_AGENCY
        status = DEFAULT_STATUS
        latestRound = null
    }

    override fun projections(notices: Set<NoticeKey>): Map<NoticeKey, NoticeProjection> =
        if (!rowPresent) {
            emptyMap()
        } else {
            notices.associateWith {
                NoticeProjection(
                    title,
                    demandAgencyName,
                    noticeAgencyName,
                    status,
                    latestRound ?: it.noticeRound.value,
                )
            }
        }

    private companion object {
        const val DEFAULT_TITLE = "세종 청사 공조설비 교체"
        const val DEFAULT_DEMAND_AGENCY = "행정중심복합도시건설청"
        const val DEFAULT_NOTICE_AGENCY = "조달청"
        const val DEFAULT_STATUS = "Open"
    }
}

/**
 * HTTP test 조립의 입찰 건 워크플로 — 출하 조립(`BidCaseWiring`)과 같은 형태(controller 가 받는 단 하나의 협력자, 저장소를 controller 에
 * 직접 주지 않는다). `HttpTestSupport.kt` 의 빈이 이것을 부른다(그 파일의 크기 상한 — 두 slice 병합 뒤 500 줄을 넘었다).
 */
@Suppress("UNCHECKED_CAST", "LongParameterList")
fun testBidCaseWorkflow(
    store: InMemoryBidCaseStore,
    deadlines: MovableNoticeDeadlines,
    clock: FixedClock,
    notifications: InMemoryNotificationInbox = InMemoryNotificationInbox(),
    projections: NoticeProjectionQueryPort = MovableNoticeProjections(),
): BidCaseWorkflow =
    BidCaseWorkflow(
        cases = store,
        deadlines = deadlines,
        noticeProjections = projections,
        snapshots = { _, takenAt -> fixedNoticeSnapshot(takenAt) },
        clock = clock,
        retentionPolicy =
            EVIDENCE_RETENTION_POLICY.resolve(LocalDate.now()) as Resolution.Resolved<EvidenceRetentionPolicyData>,
        notifications = notifications,
    )
