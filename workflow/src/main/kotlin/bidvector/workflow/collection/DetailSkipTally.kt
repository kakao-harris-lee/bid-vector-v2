package bidvector.workflow.collection

import bidvector.procurement.CollectionAccounting
import bidvector.procurement.CollectionReferenceDate
import bidvector.procurement.CollectionRunMeta
import bidvector.procurement.CollectionRunStore
import bidvector.procurement.DetailFetchSkipReason
import bidvector.procurement.InstitutionalExclusion
import bidvector.procurement.SourceEndpoint
import java.time.Instant

/**
 * 조회 가치 술어가 **부르지 않기로 한** 축의 사유별 수(COL-03 둘째 bullet, M6/G1-C03) — 수집 보고가
 * 나른다.
 *
 * 회계 열은 하나(`backoff_skipped`)이고 거기에는 속도 보호의 허가 거부와 **같은 칸에** 실린다. 그 칸은
 * 「이번 스윕이 부르지 않은 호출이 몇인가」에 답하고, 「왜」에 답하는 것은 이 값이다 — 한 칸에 섞되 사유를
 * 잃지 않는다는 것이 이것이고, 열을 늘리지 않으므로 마이그레이션이 없다.
 */
data class DetailSkipCounts(
    val ageGate: Int,
    val recheckGate: Int,
    /**
     * 제도 사유로 **부르지 않은 호출 수**(M16/16A1) — 축 단위다. 회계 열이 답하는 물음(「이번 스윕이
     * 부르지 않은 호출이 몇인가」)의 단위가 그것이므로 형제 둘과 같은 칸에 실린다.
     */
    val institutionalAxes: Int,
    /**
     * **이번 실행에서 제도 사유로 호출이 나가지 않은 공고 수**, 사유별(M16/16A1 D-16A1-2) — 공고
     * 하나가 축 셋·넷을 건너뛰므로 위 호출 수와 같을 수 없다.
     *
     * 「상세를 한 축도 부르지 않은 공고」가 **아니다**(code-review r1 LOW⑤). 키를 켠 뒤 앞 실행이
     * 이미 받아 둔 축이 있는 공고는 그 축이 「이미 받음」으로 먼저 접히고, 남은 축의 첫 제도 건너뜀에서
     * 이 수에 든다 — 그 공고는 상세 행을 **가지고** 있다. 그래서 이 수는 「사전 제외」 집합의 크기가
     * 아니라 **이번 실행이 아낀 공고 수**다. 스냅숏의 닫힌 항등식은 「상세 없는 표본」이 나머지의
     * 차집합이라 그와 무관하게 선다.
     *
     * 영속 자리는 없다 — 16B 가 폭포를 메울 때 읽을 출처는 끝 줄과 이 보고뿐이고, 그 등재는
     * `OPEN-16A1-SKIP-REASON-PERSISTENCE` 가 든다(code-review r1 LOW③).
     */
    val institutionalNotices: Map<InstitutionalExclusion, Int>,
)

/**
 * 한 실행이 건너뛴 축의 누적 — 사유별 합(보고)과 **축별 합**(회계 줄)을 함께 센다.
 *
 * **이미 받은 축은 세지 않는다.** 그것은 백오프가 아니라 이어 돌기의 정상 결론이고, 세면 그 신호가 매
 * 스윕 표본 크기만큼 울려 「수집이 줄었다」를 가리키지 못한다. 소진 `when` 이라 술어에 사유가 하나 늘면
 * 컴파일이 이 자리를 가리킨다.
 */
internal class DetailSkipTally {
    private val byAxis = mutableMapOf<SourceEndpoint, Int>()
    private var ageGate = 0
    private var recheckGate = 0
    private var institutionalAxes = 0
    private val institutionalNotices = mutableMapOf<InstitutionalExclusion, Int>()

    /**
     * 축 하나의 건너뜀 — 공고 단위로 **한 번만** 세야 하는 사유는 돌려준다. 두 계수가 한 판독에서
     * 나오므로 사유를 다시 꺼내는 다운캐스트가 없고, 소진 `when` 이 사유가 늘면 이 자리를 가리킨다.
     */
    fun record(
        endpoint: SourceEndpoint,
        reason: DetailFetchSkipReason,
    ): InstitutionalExclusion? {
        val institutional =
            when (reason) {
                DetailFetchSkipReason.AlreadyHeld -> {
                    return null
                }

                is DetailFetchSkipReason.InstitutionallyExcluded -> {
                    institutionalAxes++
                    reason.exclusion
                }

                is DetailFetchSkipReason.AgeGateNotPassed -> {
                    ageGate++
                    null
                }

                is DetailFetchSkipReason.RecheckGateNotPassed -> {
                    recheckGate++
                    null
                }
            }
        byAxis[endpoint] = (byAxis[endpoint] ?: 0) + 1
        return institutional
    }

    /** 공고 하나를 사유에 센다 — 부르는 쪽이 공고마다 한 번만 부른다. */
    fun recordNotice(exclusion: InstitutionalExclusion) {
        institutionalNotices[exclusion] = (institutionalNotices[exclusion] ?: 0) + 1
    }

    fun counts(): DetailSkipCounts =
        DetailSkipCounts(ageGate, recheckGate, institutionalAxes, institutionalNotices.toMap())

    /**
     * 축마다 한 줄 — 건너뜀은 **호출이 아니므로** 받은 항목도 걸은 쪽도 0 이다. 줄 자체가 0 이면 적지
     * 않는다(아무 일도 없던 축에 줄을 남기면 「건너뜀이 있었다」가 희석된다).
     */
    fun recordInto(
        runs: CollectionRunStore,
        referenceDate: CollectionReferenceDate,
        startedAt: Instant,
        finishedAt: Instant,
    ) {
        byAxis.forEach { (endpoint, skipped) ->
            runs.record(
                skipAccounting(skipped),
                CollectionRunMeta(referenceDate, endpoint, startedAt, finishedAt),
            )
        }
    }
}

/** 건너뜀만 실은 회계 — COL-06 항등식은 0 = 0 + 0 + 0 으로 선다. */
private fun skipAccounting(skipped: Int): CollectionAccounting =
    CollectionAccounting(
        received = 0,
        normalized = 0,
        duplicate = 0,
        dropped = 0,
        dropReasons = emptyMap(),
        sourceTotal = null,
        pagesFetched = 0,
        truncated = false,
        unknownFields = 0,
        backoffSkipped = skipped,
    )
