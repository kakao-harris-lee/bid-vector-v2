package bidvector.archfixture.violating.app

import bidvector.procurement.AwardMethodAxis
import bidvector.procurement.BusinessDivision
import bidvector.procurement.DetailFetchDecision
import bidvector.procurement.DetailFetchGates
import bidvector.procurement.InstitutionalAxis
import bidvector.procurement.NoticeId
import bidvector.procurement.decideDetailFetch
import java.time.Instant

/**
 * M6/G1-C03 위반 표본(V1) — 기준 시각 경계 밖에서 조회 가치 술어를 직접 부르고 기준 시각에 상수를 넘긴다
 * (G1-T 가 COL-03 을 거짓으로 판정한 결함의 모양). production classpath 에는 오르지 않는다(test 소스).
 */
class RogueDetailFetchCaller {
    fun decide(
        id: NoticeId,
        now: Instant,
        gates: DetailFetchGates,
    ): DetailFetchDecision =
        decideDetailFetch(
            noticeId = id,
            noticeKeyHash = "0".repeat(NOTICE_KEY_LENGTH),
            alreadyHeld = false,
            openingObservedAt = null,
            lastCheckedAt = null,
            now = now,
            gates = gates,
            // M16/16A1 — 서명이 늘어 이 표본도 값을 넘긴다. 이 표본이 어기는 것은 **부르는 자리**이지
            // 인자가 아니다(제도 축은 「묻지 않았다」로 둔다) — 게이트가 재는 축이 그대로다.
            institutionalAxis = InstitutionalAxis(AwardMethodAxis.NotConsulted, BusinessDivision.CONSTRUCTION),
        )
}

private const val NOTICE_KEY_LENGTH = 64
