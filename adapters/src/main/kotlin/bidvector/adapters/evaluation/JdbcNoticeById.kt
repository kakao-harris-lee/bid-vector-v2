package bidvector.adapters.evaluation

import bidvector.adapters.persistence.Sql
import bidvector.adapters.persistence.queryNoticeScoped
import bidvector.adapters.persistence.reconstructNotice
import bidvector.adapters.persistence.toNoticeRow
import bidvector.procurement.AllowedNoticeUrlHosts
import bidvector.procurement.NoticeId
import bidvector.workflow.evaluation.NoticeByIdPort
import bidvector.workflow.evaluation.NoticeEdition
import javax.sql.DataSource

/**
 * [NoticeByIdPort] 의 production 구현(M7/7C ②) — 공고 **한 행**을 키로 읽는다. 쓰기 메서드가
 * 없고 트랜잭션 경계도 없다.
 *
 * **이 파일이 `adapters.evaluation` 에 있는 이유**(M7/7C ②): `workflow` 포트를 구현하기 때문이다.
 * `adapters.persistence` 의 의존 게이트는 그 패키지가 `procurement`·shared-kernel 밖 domain 패키지를
 * 참조하지 못하게 막는다(실측으로 걸렸다). `JdbcCandidateSource` 가 같은 자리에 같은 이유로 있다 —
 * 질의·복원의 `internal` 헬퍼는 모듈 범위라 패키지를 옮겨도 그대로 쓴다.
 *
 * **`NoticeRepository` 를 평가 경로에 넘기지 않기 위해 따로 선다.** 그 저장소는 읽기와 함께
 * `persist` 를 들고 있어서, 운영자 요청 평가가 그것을 쥐면 「평가가 공고를 고칠 수 있다」가
 * 타입으로 가능해진다. 저장소를 빈으로 올려 좁혀 받는 대신 읽기만 하는 구현을 두면 쓰기 능력이
 * 조립 그래프에 아예 들어오지 않는다.
 *
 * 질의·복원은 새로 적지 않는다 — `Sql.SELECT_NOTICE`·`queryNoticeScoped`·`reconstructNotice`
 * 를 그대로 쓴다(SQL 문면은 상수 하나이고 이 클래스는 그 두 번째 호출부다). 그래서 이 포트와
 * 후보 스캔([JdbcCandidateSource])이 같은 행에서 **같은
 * `Notice` 값**을 복원한다 — 단건 평가와 전건 dry-run 의 차분이 성립하는 전제다.
 */
class JdbcNoticeById(
    private val dataSource: DataSource,
    /**
     * 저장된 주소를 되살릴 때 지나는 **허용 호스트**(M18/18D D-13) — 기본값을 두지 않는다. 배선은 수집
     * 정책 한 자리에서 읽고(`requireNoticeUrlHosts`), 없으면 기동이 선다.
     */
    private val allowedUrlHosts: AllowedNoticeUrlHosts,
) : NoticeByIdPort {
    override fun find(id: NoticeId): NoticeEdition? =
        dataSource.connection.use { connection ->
            connection.queryNoticeScoped(Sql.SELECT_NOTICE, id) { rs ->
                // 판 번호는 **같은 행에서** 온다(M17/17D, vr r1 F-7) — 둘째 조회로 집으면 그 사이의
                // 개정이 평가가 본 판과 다른 수를 얼린다. 복원이 그 칸을 버리고 있었을 뿐이다.
                val row = rs.toNoticeRow()
                NoticeEdition(id.reconstructNotice(row, allowedUrlHosts), row.revision)
            }
        }
}
