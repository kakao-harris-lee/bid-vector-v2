package bidvector.workflow.collection

import bidvector.procurement.AwardMethodAxis
import bidvector.procurement.AwardMethodSource
import bidvector.procurement.InstitutionalAxis
import bidvector.procurement.NoticeId

/**
 * 상세 전 제도 거르기를 **켤지 말지가 타입이다**(M16/16A1 D-16A1-4) — 불리언 분기도 전역 플래그도
 * 아니다. 배선이 둘 중 하나를 고르고, 고른 것이 「이번 실행이 방법명을 물었는가」를 나른다.
 *
 * [Disabled] 가 기본이다(계약 D-16A1-4). 꺼진 실행은 **포트를 부르지 않는다** — 묻지 않은 것과 물어서
 * 못 찾은 것은 다른 사실이고, 그 구별이 [AwardMethodAxis.NotConsulted] 와
 * [AwardMethodAxis.NoNoticeRow] 로 갈려 있다. 꺼져 있으면 술어가 어느 공고도 거르지 않으므로 거동이
 * 지금과 같다.
 */
sealed interface AwardMethodLookup {
    /**
     * **거르기가 켜졌는가** — 보고가 이 값을 싣는다. 「꺼져서 0」과 「켜졌는데 0」은 다른 사실이고,
     * 계수 하나로 접으면 「꺼진 줄 알았는데 켜진 실행」(위협 모델)을 줄에서 가릴 수 없다.
     *
     * **「물었는가」가 아니다**(code-review r1 M4). 표본틀에서 멈춘 실행은 [resolve] 를 한 번도 부르지
     * 않으므로 「물었는가」로 읽으면 그 자리에서 거짓이 된다. 이 값은 **스위치에서 나온다** — 그래서
     * 켜짐을 숨기지 않고, 그것이 이 칸을 둔 이유다.
     */
    val state: InstitutionalPrefilterState

    /** 이번 실행이 볼 선언 — 요청한 공고 **전부**에 값이 있다(없는 자리는 이 타입이 정한다). */
    fun resolve(noticeIds: List<NoticeId>): ResolvedAwardMethods

    /** 꺼짐 — 포트 호출 0. 모든 공고가 「묻지 않았다」다. */
    data object Disabled : AwardMethodLookup {
        override val state: InstitutionalPrefilterState = InstitutionalPrefilterState.DISABLED

        override fun resolve(noticeIds: List<NoticeId>): ResolvedAwardMethods =
            ResolvedAwardMethods(emptyMap(), AwardMethodAxis.NotConsulted)
    }

    /**
     * 켜짐 — 표본 전체를 **한 번** 묻는다(공고마다 묻지 않는다: 표본이 수천이면 그 왕복이 수천이 된다).
     * 포트가 내지 못한 공고는 「공고 목록 행이 없다」이고, 그것은 거르지 않는다(fail-open).
     */
    data class Enabled(
        val source: AwardMethodSource,
    ) : AwardMethodLookup {
        override val state: InstitutionalPrefilterState = InstitutionalPrefilterState.ENABLED

        override fun resolve(noticeIds: List<NoticeId>): ResolvedAwardMethods =
            ResolvedAwardMethods(source.awardMethodsOf(noticeIds), AwardMethodAxis.NoNoticeRow)
    }
}

/**
 * 거르기가 **켜졌는가**(M16/16A1) — 끝 줄과 보고가 싣는 닫힌 어휘다. 어휘를 스위치의 뜻으로 적는다:
 * 앞 판은 `CONSULTED`/`NOT_CONSULTED` 였고, 표본틀에서 멈춘 실행이 아무것도 묻지 않은 채
 * `CONSULTED` 를 실어 그 이름이 거짓이었다(code-review r1 M4).
 */
enum class InstitutionalPrefilterState {
    DISABLED,
    ENABLED,
}

/**
 * 이번 실행이 본 제도 축 — **[InstitutionalAxis] 를 짓는 자리는 이것 하나다**(후보를 짓는 자리가 표본틀
 * 하나인 것과 같은 규율). 호출부가 선언을 상수로 지어 넘길 자리가 없으므로, G1-T 가 거짓으로 판정했던
 * 「출하 경로가 술어에 상수를 넘긴다」가 이 축에서 생기지 않는다.
 *
 * 생성자가 `internal` 인 이유도 그것이다 — 모듈 밖에서 이 값을 조립할 수 없다.
 */
class ResolvedAwardMethods internal constructor(
    private val byNoticeId: Map<NoticeId, AwardMethodAxis>,
    private val unknown: AwardMethodAxis,
) {
    /**
     * 업무 대분류는 **후보가** 안다(D-6F9-1 — 어느 오퍼레이션으로 받았는가가 곧 대분류다). 포트가 그
     * 축을 나르지 않는 이유는 개찰·공고 목록 응답에 업무 필드가 없기 때문이다.
     */
    internal fun axisOf(candidate: Candidate): InstitutionalAxis =
        InstitutionalAxis(byNoticeId[candidate.id] ?: unknown, candidate.source.division)
}
