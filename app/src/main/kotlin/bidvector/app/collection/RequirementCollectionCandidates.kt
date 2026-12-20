package bidvector.app.collection

import bidvector.procurement.IndustryRestrictionAxis
import bidvector.procurement.NoticeId
import bidvector.workflow.collection.RequirementCandidate
import bidvector.workflow.collection.RequirementCandidatePort
import bidvector.workflow.strategy.Clock
import java.time.Duration
import java.time.Instant

/**
 * 요건을 채울 후보 — **마감 창 안의, 입찰할 수 있는 유효 차수**의 쪽(M19/19B D-2 · D-6).
 *
 * 거르기는 **질의가** 한다(배선이 꽂는 [Window]). 쪽 안에서 거르지 않는 이유는 끝 술어다: 걷기는
 * 「빈 쪽이 끝」이라, 쪽 안에서 거르면 통째로 걸러진 쪽 하나가 그 run 을 끊고 뒤의 후보를 버린다 —
 * 후보가 마감 순으로 오므로 낡은 차수와 취소 공고는 **뭉쳐서** 온다. 질의로 내리면 쪽이 빽빽하게
 * 오고 끝 술어·포트 서명·마침 줄의 꼴이 한 줄도 움직이지 않는다.
 *
 * 이 갈래는 공고 **검색** 포트를 지나지 않는다 — 검색의 계약(「감시 조건과 무관하게 조회」, 18C
 * D-14)을 건드리지 않으면서 후보만 좁히는 길이 그것이다.
 *
 * **업종제한 선언은 [IndustryRestrictionAxis.NotCollected] 다**(M17/17I D-3). 그 칸
 * (`indstrytyLmtYn`)은 17I 가 필드 계약에 등재했고 이미 저장된 공고의 투영에는 들어 있지 않다 —
 * 「값이 없다」가 아니라 **묻지 않았다**. 그 셋 가운데 `NotRestricted` 하나만 호출을 생략하므로
 * 이 값은 전 후보를 조회 쪽으로 보낸다(쿼터를 쓰는 쪽이 판정을 틀리는 쪽이 아니다). 등재 뒤에
 * 수집된 공고에서 그 칸을 읽어 호출을 아끼는 것은 별 slice 다
 * (`OPEN-17I-RESTRICTION-FLAG-READ`, 선례 `JdbcAwardMethodSource`).
 */
class RequirementCollectionCandidates(
    private val window: Window,
    clock: Clock,
    deadlineWindow: Duration,
    private val pageSize: Int,
) : RequirementCandidatePort {
    /**
     * 창 쪽을 읽는 **이음매**(D-6) — 배선이 `adapters.evaluation` 의 읽기 클래스를 꽂는다.
     *
     * 이음매를 두는 이유는 측정이다: 「한 run 의 쪽들은 같은 창을 본다」를 **DB 없이** 재려면 창의
     * 두 끝이 이 경계를 지나야 한다.
     *
     * **두 끝은 같은 말을 하지 않는다**(cr r1 LOW). 상한은 끝을 **포함하고**([toInclusive]) 하한은
     * **포함하지 않는다** — 그래서 아래쪽을 `from` 이 아니라 어댑터와 같은 말([asOf])로 부른다.
     * 한쪽에만 `Inclusive` 를 붙이면 표시 없는 끝이 「당연히 포함」으로 읽히고, 그렇게 읽은 둘째
     * 구현은 `deadline_at >= asOf` 로 **D-4 가 일부러 뺀 한 점**(마감이 기준 시각과 정확히 같은
     * 공고 — 입찰할 수 없다)을 조용히 되살린다. 그 한 점을 잠그는 단언은 구체 클래스를 재므로
     * 이음매에서는 이름이 유일한 방어다.
     */
    fun interface Window {
        fun noticeIds(
            asOf: Instant,
            toInclusive: Instant,
            page: Int,
            size: Int,
        ): List<NoticeId>
    }

    /**
     * **한 run 은 한 시각을 본다**(M17/17I cr r1 medium). 앞 판은 쪽마다 `clock.now()` 를 불렀고,
     * 그러면 창의 하한이 걷는 사이 전진해 **뒷쪽이 앞으로 밀린다** — 그 run 에서 아예 보이지 않는
     * 후보가 생기는데 run 은 「창을 끝까지 걸었다」로 0 을 냈다. 이 배선은 일회 run 전용이라
     * (`mode=once` 가 없으면 올라오지 않는다) instance 가 run 과 1:1 이고, 그래서 창을 **생성
     * 시각**에 고정하는 것이 곧 「run 당 한 번」이다.
     *
     * 시계를 **칸으로 들지 않는다** — 두 끝을 생성 시각에 굳히고 나면 쪽마다 다시 읽을 것이 없다.
     */
    private val windowStart: Instant = clock.now()

    private val windowEnd: Instant = windowStart.plus(deadlineWindow)

    override fun candidatePage(page: Int): List<RequirementCandidate> =
        window
            .noticeIds(windowStart, windowEnd, page, pageSize)
            .map { RequirementCandidate(it, IndustryRestrictionAxis.NotCollected) }
}
