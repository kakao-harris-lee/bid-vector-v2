package bidvector.adapters.evaluation

import bidvector.adapters.persistence.CandidateSql
import bidvector.adapters.persistence.NoticeRow
import bidvector.adapters.persistence.reconstructNotice
import bidvector.adapters.persistence.setTextArray
import bidvector.adapters.persistence.toNoticeRow
import bidvector.procurement.AllowedNoticeUrlHosts
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.NoticeStatus
import bidvector.procurement.isBiddable
import bidvector.sharedkernel.NoticeRound
import bidvector.workflow.evaluation.CandidatePrefilter
import bidvector.workflow.evaluation.CandidateScan
import bidvector.workflow.evaluation.CandidateSourcePort
import bidvector.workflow.strategy.Clock
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import javax.sql.DataSource

/**
 * SQL에 실릴 "입찰 가능" 상태 집합을 도메인 술어([isBiddable])에서 기계 산출한다(D-6F2-2)
 * — 상태 리터럴을 SQL 문자열에 직접 적지 않는다. `now`·`future`는 판정 자체가 요구하는
 * 임의의 두 시각일 뿐이다(`now`가 `future`보다 앞서기만 하면 된다) — 그 둘을 고정해
 * 마감 축을 항상 "아직 안 지남"으로 묶으면 상태 값만의 효과가 남는다. [NoticeStatus]에
 * 값이 늘거나 [isBiddable]의 정의가 바뀌면 이 집합도 같이 움직인다(`CandidateStatusSetTest`
 * 가 그 동기화를 잰다 — 하한 단언이 아니라 집합 등식으로).
 */
internal fun biddableStatuses(): Set<NoticeStatus> {
    val now = Instant.EPOCH
    val future = now.plusSeconds(1)
    return NoticeStatus.entries.filterTo(mutableSetOf()) { status -> isBiddable(status, now, future) }
}

/**
 * 상한 초과(D-6F2-4) — 조용한 `LIMIT`로 후보를 잘라내지 않는다. 질의가 `cap + 1`행만 읽어
 * "넘었다"는 사실만 알 뿐 정확한 초과 건수는 세지 않는다 — `cap`만 사유에 담는다.
 */
class CandidateCapExceededException(
    val cap: Int,
) : RuntimeException(
        "후보 스캔이 상한(cap=$cap)을 초과했다 — 조용히 자르지 않는다",
    )

/**
 * [CandidateSourcePort] 첫 production 구현(D-6F2-1~6). `EvaluateCandidatesUseCase
 * .evaluate()`의 둘째 줄(`candidateSource.openCandidates()`)이 지금까지 test fake뿐이었다
 * — 전략이 있어도 후보가 0이면 파이프라인은 여전히 빈 목록을 돈다. `notice`표(V1)의 기존
 * 행을 다건 스캔 질의로 읽는다(마이그레이션·인덱스 없음, D-6F2-7).
 *
 * **D-6F2-6 — 도메인 타입을 직접 만들지 않는다.** `Notice` 복원은 기존
 * [reconstructNotice](`adapters.persistence`, 같은 모듈의 `internal`)를 그대로 쓴다 — 이
 * 클래스는 `Notice`의 유일한 공개 생성 경로(`collected` + `applyEvent`)를 우회하지 않는다.
 *
 * **`cap`은 생성자 주입이고 기본값이 없다(D-6F2-4).** 값과 초과 시 운영 처분은 조립 축의
 * 결정이다(`OPEN-6F2-CANDIDATE-BOUND`) — 이 클래스는 "조용히 자르지 않는다"만 고정한다.
 * `cap <= 0`은 생성자에서 거부한다 — 잘못된 배선이 도메인 실패가 아니라
 * `LIMIT` 음수 등 DB 오류로 새지 않게 한다.
 */
class JdbcCandidateSource(
    private val dataSource: DataSource,
    private val clock: Clock,
    private val cap: Int,
    /**
     * 저장된 주소를 되살릴 때 지나는 **허용 호스트**(M18/18D D-13) — 기본값을 두지 않는다. 배선은 수집
     * 정책 한 자리에서 읽고(`requireNoticeUrlHosts`), 없으면 기동이 선다.
     */
    private val allowedUrlHosts: AllowedNoticeUrlHosts,
) : CandidateSourcePort {
    init {
        require(cap > 0) { "cap은 1 이상이어야 한다: $cap" }
    }

    /**
     * 상태 배열 바인딩은 [setTextArray](`adapters.persistence`, 6F-1 이 같은 목적으로 신설)을
     * 그대로 쓴다 — `connection.createArrayOf("text",
     * ...)`를 여기서 다시 적지 않는다(중복 금지, CLAUDE.md).
     */
    override fun openCandidates(prefilter: CandidatePrefilter): CandidateScan {
        val now = clock.now()
        val fragment = CandidatePrefilterSql.fragmentFor(prefilter)
        val read =
            dataSource.connection.use { connection ->
                connection.prepareStatement(CandidateSql.selectOpenCandidates(fragment.expression)).use { statement ->
                    // 모집단 술어가 **두 자리**에 있다(계수 쪽 · 목록 쪽) — 같은 값을 두 번 바인드한다.
                    var index = 0
                    repeat(OPEN_CANDIDATE_PREDICATE_SITES) {
                        statement.setTextArray(++index, biddableStatuses().map { it.name })
                        statement.setTimestamp(++index, Timestamp.from(now))
                    }
                    fragment.termArrays.forEach { terms -> statement.setTextArray(++index, terms) }
                    statement.setInt(++index, cap + 1)
                    statement.executeQuery().use { rs -> rs.readScan() }
                }
            }
        if (read.rows.size > cap) throw CandidateCapExceededException(cap)
        return CandidateScan(read.scanned, read.rows.map { (id, row) -> id.reconstructNotice(row, allowedUrlHosts) })
    }

    /**
     * 좁힌 행이 0 이어도 계수 한 줄이 나온다(`LEFT JOIN LATERAL … ON true`) — 그 줄은 공고
     * 식별자가 `NULL` 이라 **행으로 세지 않는다**. 세면 「조건에 맞는 공고가 없다」가 「한 건
     * 있다」로 읽히고, 반대로 그 줄을 아예 읽지 않으면 모집단 계수가 사라진다.
     */
    private fun ResultSet.readScan(): ScanRead {
        var scanned = 0
        val rows = mutableListOf<Pair<NoticeId, NoticeRow>>()
        while (next()) {
            scanned = getInt("scanned")
            if (getString("notice_number") == null) continue
            rows += candidateId() to toNoticeRow()
        }
        return ScanRead(scanned, rows)
    }

    private data class ScanRead(
        val scanned: Int,
        val rows: List<Pair<NoticeId, NoticeRow>>,
    )

    private fun ResultSet.candidateId(): NoticeId =
        NoticeId(NoticeNumber(getString("notice_number")), NoticeRound(getString("notice_round")))

    private companion object {
        /**
         * 모집단 술어가 질의에 나타나는 횟수(계수 쪽 · 목록 쪽) — 바인드 반복 수와 SQL 의 보간
         * 횟수가 같아야 한다. 하나를 늘리고 다른 쪽을 안 늘리면 `?` 자리가 어긋나 질의가 선 채
         * **다른 것을 묻는다**.
         */
        const val OPEN_CANDIDATE_PREDICATE_SITES = 2
    }
}
