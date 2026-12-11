package bidvector.adapters.persistence

import bidvector.procurement.AllowedNoticeUrlHosts
import bidvector.procurement.Notice
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeReader
import bidvector.procurement.OpeningResult
import bidvector.procurement.OpeningResultReader
import javax.sql.DataSource

/**
 * canonical fact 의 **읽기 전용 구현 둘**(M16/16C 계약 갱신 ⑤) — 쓰기 멤버가 **없다**.
 *
 * ## 무엇이 달라지는가
 *
 * 앞 판에서 경쟁 표본 조회는 저장소 port 를 받았고, 그 port 에는 `persist` 가 있었다. 그래서
 * 「shadow 경로는 쓰기를 부르지 않는다」를 **호출 꼴을 세어** 지켰고 그 셈이 닫히지 않았다
 * (r1 — 구체 타입 수신자 · 합성 클래스 · 다른 모듈 도우미 경유 셋이 뚫렸다). 이 타입을 넘기면
 * 그 셈이 필요 없다: 부를 멤버가 **없다**.
 *
 * ## 복원 경로는 저장소와 한 자리를 쓴다
 *
 * 각 `find` 는 `selectNotice`·`selectOpeningResult`(같은 패키지의 `internal` 함수)를 부른다 —
 * 저장소의 `find` 가 부르는 **그 함수**다. SQL·매핑의 사본을 두지 않는 것이 요점이다: 두 벌이
 * 되면 한쪽만 고쳐지는 날 두 경로가 다른 값을 낸다(개찰 쪽은 부모 행 + 예비가 묶음 둘을 맞춘다).
 *
 * ## 생성 자리
 *
 * 7C⑤ 의 「canonical 개찰 저장소를 만드는 production 자리는 승격 배선 하나」는 **그대로다** —
 * 이 타입들은 그 저장소가 아니고, shadow 배선은 이쪽을 짓는다.
 */
class JdbcNoticeReader(
    private val dataSource: DataSource,
    /** 복원이 지나는 허용 호스트(M18/18D D-13) — 저장소와 **같은 함수**를 부르므로 같은 입력을 받는다. */
    private val allowedUrlHosts: AllowedNoticeUrlHosts,
) : NoticeReader {
    override fun find(id: NoticeId): Notice? = selectNotice(dataSource, id, allowedUrlHosts)
}

/** 개찰 결과의 읽기 전용 구현 — [JdbcNoticeReader] 와 같은 사유·같은 꼴이다. */
class JdbcOpeningResultReader(
    private val dataSource: DataSource,
) : OpeningResultReader {
    override fun find(id: NoticeId): OpeningResult? = selectOpeningResult(dataSource, id)
}
