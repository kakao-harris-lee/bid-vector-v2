package bidvector.adapters.evaluation

import bidvector.procurement.NoticeId
import bidvector.workflow.evaluation.candidatePrefilterFor
import bidvector.workflow.notificationinbox.NotificationAudience
import bidvector.workflow.notificationinbox.NotificationAudiencePort
import bidvector.workflow.strategy.StrategyReader
import java.time.Instant
import javax.sql.DataSource

/**
 * **판정이 읽는 공고로 좁힌 창**(M19/19E E-1 · E-3 · E-5) — 요건 수집의 후보를 내는 자리다.
 *
 * 재료 셋이 모두 **평가의 자리**에서 온다: 계정은 평가 run 이 계정을 얻는 포트([audience]), 거르기는
 * 그 계정의 전략에서 유도하는 유일한 경로([bidvector.workflow.evaluation.candidatePrefilterFor]), 식은
 * 평가 후보 질의가 쓰는 그 자리([CandidatePrefilterSql])다. 그래서 이 클래스에는 계정을 **고르는**
 * 규칙도 거르기를 **적는** 문면도 없다 — 둘 다 있으면 평가와 갈릴 자리가 생긴다(E-2).
 *
 * **계정을 고르지 않는다**(E-3). 닫히지 않은 계정 전부의 전략을 읽는다 — 후보 경로에서 요건을 읽는
 * 자리는 면허 관문 포트의 호출 하나이고 그 앞에 서는 것은 **그 계정의 감시 관문**이지 평가가 도는가
 * (여력 상한·회전)가 아니다. 전략 행이 없는 계정은 아무것도 통과시키지 않는 갈래라 넣어도 후보가
 * 늘지 않는다.
 *
 * 집이 `adapters.evaluation` 인 것은 층 때문이다 — 이 패키지의 허용 뿌리에 전략 읽기 포트와 청중
 * 포트가 이미 있고(평가 커밋의 계정별 run 공장이 같은 둘을 쥔다), `workflow.collection` 을 이름으로
 * 부르지 않는다. 그래서 내는 것은 **공고 식별자의 쪽**뿐이고, 요건 수집의 후보 타입으로 옮기는 일은
 * `app` 이 한다.
 */
class NarrowedOpenCandidateWindow(
    private val dataSource: DataSource,
    private val strategies: StrategyReader,
    private val audience: NotificationAudiencePort,
) {
    /**
     * 청중 전수와 계정마다의 전략을 **한 번** 읽어 좁히기를 굳힌다(E-5) — 돌려주는 값이 그 run 의
     * 쪽들이 함께 쓰는 창이다.
     *
     * **지을 때가 아니라 여기서 읽는다.** 조립은 잠금과 시작 줄보다 앞이라 그 자리의 실패는 러너의
     * 실패 줄을 세우지 못하고 닫힌 사유 어휘를 지나지 않는다(원 예외의 사슬에 전략 행이 실릴 수
     * 있다). 여는 자리를 러너가 쥐면 그 실패가 러너의 구간 안에서 난다(E-8).
     *
     * 청중을 읽지 못한 것을 **빈 목록으로 접지 않는다** — 그러면 「계정을 잃은 고장」이 「후보가
     * 0」과 같은 줄로 날마다 조용하다.
     */
    fun open(): OpenedCandidateWindow {
        val accounts =
            when (val read = audience.accounts()) {
                is NotificationAudience.Accounts -> read.accounts
                is NotificationAudience.Unavailable -> throw CandidateAudienceUnavailableException()
            }
        val prefilters = accounts.map { account -> candidatePrefilterFor(strategies.load(account)) }
        // `groupingBy` 를 쓰지 않는다 — 그 반환은 **합성 class** 라 jar 내용 게이트가 「게이트를 지나지 않은
        // 소스(`_Collections.kt`)」로 센다(실측: `…$open$$inlined$groupingBy$1`). 갈래가 셋으로 닫혀 있어
        // 세 번 세는 쪽이 같은 일을 하고 새 class 를 만들지 않는다.
        val shapes = prefilters.map { CandidatePrefilterSql.shapeOf(it) }
        return OpenedCandidateWindow(
            window = JdbcOpenCandidateWindow(dataSource),
            kept = CandidatePrefilterSql.anyOf(prefilters),
            accountsRead = accounts.size,
            narrowedAccounts = shapes.count { it == PrefilterShape.NARROWED },
            fullScanAccounts = shapes.count { it == PrefilterShape.FULL_SCAN },
            admitsNothingAccounts = shapes.count { it == PrefilterShape.ADMITS_NOTHING },
        )
    }
}

/**
 * **열린 창** — 좁히기의 꼴(수 넷)과 쪽 읽기가 한 값에 있다.
 *
 * 생성자가 `internal` 이라 밖에서는 지을 수 없고, 쪽 읽기는 이 값을 거치지 않고는 닿지 않는다 —
 * 「청중과 전략을 읽기 전에 쪽을 읽는다」가 표현되지 않는다는 뜻이다(E-5).
 *
 * 밖으로 내는 것은 **수 넷과 공고 식별자**뿐이다. 낱말·전략·계정 키·계정별 가름을 내는 멤버를 두지
 * 않는다(설계 검토의 값 획득 축) — 수 넷은 평가 마침 줄이 이미 같은 급으로 내는 것이고, 계정별
 * 가름은 그보다 한 겹 더 말한다.
 */
class OpenedCandidateWindow internal constructor(
    private val window: JdbcOpenCandidateWindow,
    private val kept: PrefilterSqlFragment,
    val accountsRead: Int,
    val narrowedAccounts: Int,
    val fullScanAccounts: Int,
    val admitsNothingAccounts: Int,
) {
    fun noticeIds(
        asOf: Instant,
        deadlineAtOrBefore: Instant,
        page: Int,
        size: Int,
    ): List<NoticeId> = window.noticeIds(asOf, deadlineAtOrBefore, page, size, kept)
}

/**
 * 계정 전수를 **읽지 못했다** — 이 run 은 호출 0 으로 끝난다(E-8).
 *
 * 사유를 값으로 나르지 않는다: 러너가 사유 코드로 쓰는 것은 예외의 **클래스 이름**이고, 청중 포트가
 * 쥔 예외 종류는 그 포트 자신의 표지가 이미 낸다. 메시지에 저장소 문면을 싣지 않는 것이 이 갈래의
 * 규율이다.
 *
 * **`internal` 이다**(리뷰 r1 L-2) — 던지는 자리도 받는 자리도 `adapters` 안이고, 러너는 사유 코드를
 * 클래스 이름으로만 읽는다(타입을 이름으로 부르지 않는다).
 */
internal class CandidateAudienceUnavailableException : RuntimeException("후보를 좁힐 계정 전수를 읽지 못했다 — 좁히지 않고 돌지 않는다")
