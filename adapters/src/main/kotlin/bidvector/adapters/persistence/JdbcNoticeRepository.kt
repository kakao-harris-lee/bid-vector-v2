package bidvector.adapters.persistence

import bidvector.procurement.AllowedNoticeUrlHosts
import bidvector.procurement.Notice
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeEvent
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeKindObservation
import bidvector.procurement.NoticePersistResult
import bidvector.procurement.NoticeRepository
import bidvector.procurement.NoticeStatus
import bidvector.procurement.ObservationKey
import bidvector.procurement.PersistOutcome
import bidvector.procurement.RejectionReason
import bidvector.procurement.StatusObservationOutcome
import bidvector.procurement.TransitionResult
import bidvector.procurement.observedEvent
import bidvector.procurement.statusesReachedBy
import bidvector.procurement.transition
import org.postgresql.util.PSQLException
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.Timestamp
import java.sql.Types
import java.time.Instant
import javax.sql.DataSource

/**
 * [NoticeRepository] JDBC 구현(⑤) — `persist` 하나가 항목 트랜잭션 하나다(raw는 이미
 * [JdbcRawObservationStore]가 별도 append했다 — 이 클래스는 canonical fold + audit만 진다).
 * Kotlin 쪽 write 규칙([mergeNoticeRow], `bidvector.procurement.mayOverwrite`)이 먼저 걸러
 * 정상 경로에서는 트리거가 거부할 write를 만들지 않는다 — 그래도 트리거가 거부하면(방어
 * 심층, 예: 이 클래스의 버그) [PSQLException]을 잡아 그 원문 메시지를 `rejected_write`에
 * 함께 기록하고 [PersistOutcome.Rejected]를 낸다.
 */
class JdbcNoticeRepository(
    private val dataSource: DataSource,
    /**
     * 저장된 주소를 되살릴 때 지나는 **허용 호스트**(M18/18D D-13) — 기본값을 두지 않는다. 배선은 수집
     * 정책 한 자리에서 읽고(`requireNoticeUrlHosts`), 없으면 기동이 선다.
     */
    private val allowedUrlHosts: AllowedNoticeUrlHosts,
) : NoticeRepository {
    override fun persist(
        command: NoticeCollected,
        observationKey: ObservationKey,
    ): NoticePersistResult {
        dataSource.connection.use { connection ->
            connection.autoCommit = false
            val existing =
                connection.queryNoticeScoped(Sql.SELECT_NOTICE_FOR_UPDATE, command.id) { rs -> rs.toNoticeRow() }
            val result =
                if (existing == null) {
                    insertNotice(connection, command, observationKey)
                } else {
                    updateNotice(connection, command.id, existing, command, observationKey)
                }
            connection.commit()
            return result
        }
    }

    override fun find(id: NoticeId): Notice? = selectNotice(dataSource, id, allowedUrlHosts)

    /**
     * 첫 진입의 상태도 **도메인이 정한다**(M18/18C D-10′) — 진입 상태는 `Notice.collected` 가 내고
     * 관측된 종류가 그 위에서 전이를 돈다. 이 클래스에 상태 리터럴이 없는 것이 그 규율의 표면이다.
     */
    private fun insertNotice(
        connection: Connection,
        command: NoticeCollected,
        observationKey: ObservationKey,
    ): NoticePersistResult {
        val decision = decideStatus(Notice.collected(command).status, command.noticeKind)
        val row = command.toNoticeRow(decision.status)
        connection.prepareStatement(Sql.INSERT_NOTICE).use { statement ->
            bindNoticeColumns(statement, command.id, row, observationKey, includeId = true)
            statement.executeUpdate()
        }
        return NoticePersistResult(PersistOutcome.Inserted, decision.outcome)
    }

    /**
     * 갱신 경로의 상태는 **병합 행의 칸**이다(D-10′) — 별 문장을 두지 않는다([Sql.UPDATE_NOTICE] KDoc 의
     * 가드 사유). 사건이 없으면 결정이 잠근 행의 지금 값을 그대로 내므로 `merged == existing` 판정도,
     * 가드의 「축이 바뀌었는가」도 상태를 보지 않는다 — 사건 없는 재수집은 상태를 움직일 수 없다.
     */
    private fun updateNotice(
        connection: Connection,
        id: NoticeId,
        existing: NoticeRow,
        command: NoticeCollected,
        observationKey: ObservationKey,
    ): NoticePersistResult {
        val decision = decideStatus(NoticeStatus.valueOf(existing.status), command.noticeKind)
        val merged = mergeNoticeRow(existing, command, decision.status)
        if (merged == existing) return NoticePersistResult(PersistOutcome.Unchanged, decision.outcome)
        return try {
            connection.prepareStatement(Sql.UPDATE_NOTICE).use { statement ->
                bindNoticeColumns(statement, id, merged, observationKey, includeId = false)
                statement.executeUpdate()
            }
            NoticePersistResult(PersistOutcome.Updated(existing.revision + 1), decision.outcome)
        } catch (rejection: PSQLException) {
            connection.rollback()
            connection.autoCommit = false
            recordRejection(connection, id, observationKey, merged, rejection)
            connection.commit()
            NoticePersistResult(
                PersistOutcome.Rejected(RejectionReason.NON_AUTHORITATIVE_OVERWRITE),
                decision.outcome,
            )
        }
    }

    private fun recordRejection(
        connection: Connection,
        id: NoticeId,
        observationKey: ObservationKey,
        attempted: NoticeRow,
        cause: PSQLException,
    ) {
        connection.prepareStatement(Sql.INSERT_REJECTED_WRITE).use { statement ->
            var index = 1
            statement.setString(index++, id.number.value)
            statement.setString(index++, id.round.value)
            statement.setString(index++, observationKey.value)
            statement.setString(index++, RejectionReason.NON_AUTHORITATIVE_OVERWRITE.name)
            statement.setString(index, ObservationPayloadCodec.encodeNoticeRow(attempted, cause.message))
            statement.executeUpdate()
        }
    }

    /**
     * **상태는 두 문장 모두의 칸이다**(D-10′) — 삽입은 식별자 뒤, 갱신은 `SET` 의 첫 자리다. 그래서
     * 이 바인더는 식별자 자리만 갈라 보고 상태는 **언제나** 싣는다. 앞 판은 그 둘을 한 플래그로 묶어
     * 갱신에서 상태를 건너뛰었다.
     */
    @Suppress("LongParameterList")
    private fun bindNoticeColumns(
        statement: PreparedStatement,
        id: NoticeId,
        row: NoticeRow,
        observationKey: ObservationKey,
        includeId: Boolean,
    ) {
        var index = 1
        if (includeId) {
            statement.setString(index++, id.number.value)
            statement.setString(index++, id.round.value)
        }
        statement.setString(index++, row.status)
        statement.setString(index++, row.businessCategoryCode)
        statement.setString(index++, row.businessCategoryLabel)
        statement.setBigDecimal(index++, row.baseAmountWon)
        statement.setString(index++, row.baseAmountCurrency)
        statement.setString(index++, row.baseAmountVat)
        statement.setString(index++, row.baseAmountProvenance)
        statement.setString(index++, row.baseAmountProvenanceDetail)
        statement.setBigDecimal(index++, row.estimatedAmountWon)
        statement.setString(index++, row.estimatedAmountCurrency)
        statement.setString(index++, row.estimatedAmountVat)
        statement.setString(index++, row.estimatedAmountProvenance)
        statement.setString(index++, row.estimatedAmountProvenanceDetail)
        statement.setString(index++, row.estimatedAmountSourceKey)
        statement.setBigDecimal(index++, row.allocatedBudgetWon)
        statement.setString(index++, row.allocatedBudgetProvenance)
        statement.setString(index++, row.allocatedBudgetProvenanceDetail)
        statement.setBigDecimal(index++, row.floorRateFraction)
        statement.setString(index++, row.floorRateOriginKind)
        statement.setString(index++, row.floorRateOriginDetail)
        statement.setString(index++, row.agencies.demandCode)
        statement.setString(index++, row.agencies.demandName)
        statement.setString(index++, row.agencies.noticeCode)
        statement.setString(index++, row.agencies.noticeName)
        statement.setString(index++, row.title)
        statement.setString(index++, row.businessDivision)
        statement.setString(index++, row.serviceDivision)
        statement.setString(index++, row.mainConstructionType)
        index = bindNoticeFacts(statement, index, row)
        index = bindTimestamp(statement, index, row.deadlineAt)
        statement.setString(index++, observationKey.value)
        if (!includeId) {
            statement.setString(index++, id.number.value)
            statement.setString(index, id.round.value)
        }
    }

    /** 공고 사실 다섯 + 표지(M18/18D) — 두 문장의 같은 자리라 바인더도 한 자리다. */
    private fun bindNoticeFacts(
        statement: PreparedStatement,
        index: Int,
        row: NoticeRow,
    ): Int {
        var next = index
        statement.setString(next++, row.facts.constructionSiteRegion)
        statement.setString(next++, row.facts.awardMethodName)
        next = bindTimestamp(statement, next, row.facts.briefingAt)
        statement.setString(next++, row.facts.briefingPlace)
        statement.setString(next++, row.facts.noticeDetailUrl)
        statement.setBoolean(next++, row.facts.observed)
        return next
    }

    /** 시각 칸 하나 — 부재는 `NULL` 이다(마감·현장설명 일시가 같은 자리를 쓴다). */
    private fun bindTimestamp(
        statement: PreparedStatement,
        index: Int,
        instant: Instant?,
    ): Int {
        if (instant != null) {
            statement.setTimestamp(index, Timestamp.from(instant))
        } else {
            statement.setNull(index, Types.TIMESTAMP)
        }
        return index + 1
    }
}

/** 상태 축 판정 하나 — **쓸 상태**와 **처분**. 쓸 상태는 전이 함수가 내거나 잠근 행의 지금 값이다. */
private data class StatusDecision(
    val status: NoticeStatus,
    val outcome: StatusObservationOutcome,
)

/**
 * 관측된 종류 하나를 상태 축 판정으로 옮긴다(M18/18C D-9 · D-10′) — **상태 리터럴이 없다.**
 *
 * 「이미 그 상태다」와 「전이표가 거부했다」를 가르는 입력은 `statusesReachedBy(event)` 이고, 그 집합은
 * 전이표에서 기계 산출된다 — 어느 상태가 취소인가를 이 파일이 알지 못한다. 거부는 **쓰지 않고**
 * 센다(수집 run 의 마침 줄).
 */
private fun decideStatus(
    current: NoticeStatus,
    observation: NoticeKindObservation,
): StatusDecision {
    val event = observation.observedEvent() ?: return StatusDecision(current, observation.withoutEventOutcome())
    return when (val result = transition(current, event)) {
        is TransitionResult.Moved -> {
            StatusDecision(result.to, StatusObservationOutcome.MOVED)
        }

        is TransitionResult.Rejected -> {
            StatusDecision(current, rejectedOutcomeOf(current, event))
        }
    }
}

/**
 * 거부의 뜻 둘을 가른다 — **이미 그 사건이 데려가는 상태에 있으면 무변경**이고 거부가 아니다(D-10′).
 * 그 집합은 전이표에서 기계 산출되므로 이 파일이 어느 상태가 취소인지 알지 못한다.
 */
private fun rejectedOutcomeOf(
    current: NoticeStatus,
    event: NoticeEvent,
): StatusObservationOutcome =
    if (current in statusesReachedBy(event)) {
        StatusObservationOutcome.ALREADY
    } else {
        StatusObservationOutcome.REJECTED
    }

/** 사건을 일으키지 않은 관측의 처분 — 소진 `when` 이라 관측 꼴이 늘면 여기서 멈춘다. */
private fun NoticeKindObservation.withoutEventOutcome(): StatusObservationOutcome =
    when (this) {
        NoticeKindObservation.NotPresent -> StatusObservationOutcome.NOT_OBSERVED
        NoticeKindObservation.Unrecognized -> StatusObservationOutcome.UNRECOGNIZED
        is NoticeKindObservation.Recognized -> StatusObservationOutcome.NO_EVENT
    }

/**
 * 공고 복원의 **유일한 자리**(M16/16C 계약 갱신 ⑤) — 저장소와 읽기 전용 구현
 * ([JdbcNoticeReader])이 이 함수를 함께 쓴다(사본 금지, [selectOpeningResult] 와 같은 사유).
 */
internal fun selectNotice(
    dataSource: DataSource,
    id: NoticeId,
    allowedUrlHosts: AllowedNoticeUrlHosts,
): Notice? =
    dataSource.connection.use { connection ->
        connection.queryNoticeScoped(Sql.SELECT_NOTICE, id) { rs ->
            id.reconstructNotice(rs.toNoticeRow(), allowedUrlHosts)
        }
    }
