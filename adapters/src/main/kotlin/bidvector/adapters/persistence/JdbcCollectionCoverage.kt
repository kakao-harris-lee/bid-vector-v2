package bidvector.adapters.persistence

import bidvector.procurement.CollectionBranch
import bidvector.procurement.CollectionCoverage
import bidvector.procurement.CollectionCoveragePort
import bidvector.procurement.RequiredSlots
import javax.sql.DataSource

/**
 * [CollectionCoveragePort] 의 **유일한** 구현(M17/17C D-1·D-6) — `collection_run` 을 읽는 첫 자리다.
 *
 * 질의는 [CollectionCoverageSql.SELECT_COVERAGE] 하나이고, 운영 경보(M17/17K)와 공개 투영(M17/17M)이
 * 둘째 질의를 짓는 대신 이 port 를 재사용한다. 그 약속을 구조로 받치는 것은 둘이다 — 이 port 의
 * 구현이 하나라는 단언(`app` 의 architecture test)과, 쓰기 표면이 없다는 성질(이 클래스에 쓰기
 * 메서드가 없고 역할 권한도 `collection_run` 에 `SELECT, INSERT` 뿐이다).
 */
class JdbcCollectionCoverage(
    private val dataSource: DataSource,
) : CollectionCoveragePort {
    override fun coverageOf(
        branch: CollectionBranch,
        required: RequiredSlots,
    ): CollectionCoverage? =
        dataSource.connection.use { connection ->
            connection.prepareStatement(CollectionCoverageSql.SELECT_COVERAGE).use { statement ->
                statement.setString(1, branch.endpoint.name)
                // 덮임의 바(조회일마다 요구하는 성공 슬롯 수)는 **도메인이 준다** — 어댑터가 업종 수를
                // 다시 세면 지원 범위 정책과 조용히 갈린다(이 층은 규칙을 이름으로 부르지 않는다).
                statement.setInt(2, required.perReferenceDate)
                statement.executeQuery().use { rs ->
                    // 집계 질의라 줄은 늘 하나다 — 없으면 이 문이 바뀌었다.
                    require(rs.next()) { "수집 덮임 집계가 한 줄도 내지 않았다: ${branch.name}" }
                    val coveredThrough = rs.getDate("covered_through")?.toLocalDate()
                    val lastRunAt = rs.getTimestamp("last_run_at")?.toInstant()
                    // 한쪽만 NULL 인 짝은 두 열이 표에서 NOT NULL 이라 성공 집합에서 나올 수 없다.
                    // 지어낸 값으로 메우지 않는다 — 질의가 바뀐 것이고 그것을 드러낸다.
                    when {
                        coveredThrough == null && lastRunAt == null -> null
                        coveredThrough != null && lastRunAt != null -> CollectionCoverage(coveredThrough, lastRunAt)
                        else -> error("수집 덮임의 두 집계가 어긋났다: ${branch.name}")
                    }
                }
            }
        }
}
