package bidvector.adapters.evaluation

import bidvector.adapters.persistence.CandidateSql
import bidvector.adapters.persistence.setTextArray
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.sharedkernel.NoticeRound
import java.sql.Timestamp
import java.time.Instant
import javax.sql.DataSource

/**
 * **마감 창 안의, 입찰할 수 있는 유효 차수** 한 쪽(M19/19B D-3) — 요건 수집의 후보 질의다.
 *
 * 집이 이 패키지인 이유는 **이름으로 부를 수 있는 것** 둘 때문이다: 모집단 술어
 * ([CandidateSql.OPEN_CANDIDATE_PREDICATE] — `adapters.persistence` 의 모듈 `internal`)와 상태
 * 집합([biddableStatuses] — 이 패키지의 `internal`, 도메인 술어에서 기계 산출). 그 둘을 함께
 * 부를 수 있는 패키지가 저장소에 여기 하나다. 층 계약이 `workflow.collection` 을 이 패키지에
 * 들이지 않으므로 이 클래스는 **공고 식별자의 목록만** 낸다 — 요건 수집의 후보 타입으로 옮기는
 * 일은 `app` 이 한다(`RequirementCollectionCandidates.Window`).
 *
 * **평가 후보와 같은 모집단을 본다.** 평가 쪽([JdbcCandidateSource])이 같은 술어로 공고 **전체**를
 * 이미 내므로 이 클래스가 여는 권한은 새것이 아니다(식별자 둘뿐이고 쓰기가 없다). 두 갈래가
 * 갈리는 자리는 **마감 상한 하나**다 — 평가에는 상한이 없고 요건 수집은 창을 둔다.
 *
 * 기준 시각을 **주입받는다**(시계를 쥐지 않는다). 「한 run 의 쪽들은 같은 창을 본다」는 호출자의
 * 불변이고, 그 불변을 DB 없이 재려면 창의 두 끝이 **인자**여야 한다.
 *
 * **M19/19E — 쪽 읽기는 모듈 `internal` 이다.** 거르기 조각을 인자로 받기 때문이고(그 타입이
 * `internal` 이다), 그 폐쇄가 곧 E-1 의 구조다: 좁히기를 **열지 않고** 창을 읽는 길이 이 저장소에
 * 없다 — 배선이 쥐는 것은 [NarrowedOpenCandidateWindow] 이고 그것은 청중과 전략을 읽어야만 쪽을
 * 내는 값을 돌려준다.
 *
 * **class 도 `internal` 이다**(리뷰 r1 L-2) — 읽는 멤버를 모듈 안으로 좁힌 뒤 밖에서 쓸 수 있는 것이
 * 생성자뿐이었다. 창을 여는 길은 [NarrowedOpenCandidateWindow] 하나다.
 */
internal class JdbcOpenCandidateWindow(
    private val dataSource: DataSource,
) {
    /**
     * [page] 번째 쪽(0 부터)의 공고 식별자 — 차례는 마감 오름차순이고 결정적이다.
     *
     * 쪽 번호와 쪽 크기는 **질의를 내기 전에** 거절한다. 두 거절의 사유가 다르다.
     *
     * 음수는 **시끄럽게** 샌다 — 음수 `OFFSET`·`LIMIT` 은 DB 오류이고, 그 실패는 걷기 쪽에서
     * 「후보를 읽지 못했다」가 아니라 전송 실패처럼 보인다. 조용한 쪽은 **쪽 크기 0** 이다
     * (cr r1 NIT): `LIMIT 0` 은 합법이고 **빈 쪽**을 낸다. 걷기의 끝 술어가 「빈 쪽이 끝」이라
     * 그 run 은 첫 쪽에서 멈추고 마침 줄은 `candidates=0 pages=1 exit=0` 으로 **「창을 끝까지
     * 걸었다」**를 말한다 — 그래서 `>= 0` 이 아니라 `>= 1` 이다.
     *
     * 곱은 `Long` 이다 — 쪽 번호가 크면 `Int` 곱이 **음수로 감긴다**(그 자리는 `require` 가 보지
     * 못한다).
     */
    internal fun noticeIds(
        asOf: Instant,
        deadlineAtOrBefore: Instant,
        page: Int,
        size: Int,
        kept: PrefilterSqlFragment,
    ): List<NoticeId> {
        require(page >= 0) { "쪽 번호는 0 이상이어야 한다: $page" }
        require(size >= 1) { "쪽 크기는 1 이상이어야 한다: $size" }
        return dataSource.connection.use { connection ->
            connection.prepareStatement(CandidateSql.selectOpenCandidateWindow(kept.expression)).use { statement ->
                // 모집단 술어가 **한 자리**다(평가 쪽의 두 자리와 다르다) — 바인드 차례가 곧 질의의
                // `?` 차례이고, 수를 적지 않고 세어 올려 그 둘이 갈릴 자리를 없앤다. 낱말 배열은
                // 거르기 조각이 **식에 나타난 차례 그대로** 들고, 그 자리 수 등식은 그 값이 지어질 때
                // 이미 섰다(`PrefilterSqlFragment` 의 `require`).
                var index = 0
                statement.setTextArray(++index, biddableStatuses().map { it.name })
                statement.setTimestamp(++index, Timestamp.from(asOf))
                statement.setTimestamp(++index, Timestamp.from(deadlineAtOrBefore))
                kept.termArrays.forEach { terms -> statement.setTextArray(++index, terms) }
                statement.setInt(++index, size)
                statement.setLong(++index, page.toLong() * size)
                statement.executeQuery().use { rows ->
                    buildList {
                        while (rows.next()) {
                            add(
                                NoticeId(
                                    NoticeNumber(rows.getString("notice_number")),
                                    NoticeRound(rows.getString("notice_round")),
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}
