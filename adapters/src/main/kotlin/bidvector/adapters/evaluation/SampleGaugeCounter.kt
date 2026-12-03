package bidvector.adapters.evaluation

import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeReader
import bidvector.procurement.OpeningResultReader
import bidvector.workflow.evaluation.SampleGateThreshold
import bidvector.workflow.evaluation.SampleGaugeCounts
import bidvector.workflow.evaluation.SampleGaugeObservation
import bidvector.workflow.evaluation.SampleGaugeTally
import bidvector.workflow.evaluation.judgeEligibility
import bidvector.workflow.evaluation.resolvedSampleEligibilityPolicy
import bidvector.workflow.evaluation.resolvedSampleProvenancePolicy
import java.time.Clock
import java.time.LocalDate

/**
 * 승격된 개찰 행의 키를 **흘려** 넘기는 원천(M16/16B D-5) — 목록을 돌려주는 꼴을 두지 않는다.
 * 개찰 표는 매일 늘고, `List<NoticeId>` 를 반환하는 서명은 호출부가 무엇을 하든 전건을 메모리에
 * 올린다(`OPEN-16A0-PROMOTE-HEAP` 가 그 반례다). 이 서명 아래에서는 전건 보유가 **불가능**하다.
 */
fun interface PromotedOpeningKeys {
    fun forEach(action: (NoticeId) -> Unit)
}

/**
 * 표본 충족 계기판의 계수(M16/16B D-1) — 승격 행마다 canonical 공고·개찰을 복원해 **표본 자격
 * 규칙 자신**(`judgeEligibility`)을 부르고 누산기에 넘긴다.
 *
 * **같은 규칙을 SQL 로 다시 쓰지 않는다.** 16A 계열의 선례가 그 이유다 — 정규화가 어긋나 행이
 * 조용히 빠진다. 이 클래스에 판정 로직은 없다: 조인도 창도 상한도 없고, SQL 은 키 스캔 하나뿐이다.
 *
 * **`adapters.evaluation` 에 두는 사유**는 층 게이트다. `adapters.persistence` 는
 * `bidvector.workflow`·`bidvector.decision` import 가 막혀 있고(`PersistenceAdapterDependencyTest`),
 * 이 패키지는 이름 층·바이트코드 층 모두에서 `bidvector.workflow.evaluation` 을 허용 뿌리로 갖는다
 * (`architecture-policy.properties` 의 `source.scoped-allowed-roots.bidvector.adapters.evaluation`).
 * 그래서 술어를 받아 넘기는 우회가 필요 없다 — 규칙을 이름으로 직접 부른다.
 *
 * **쓰기 0.** 받는 것은 쓰기 멤버가 없는 읽기 port 둘([NoticeReader]·[OpeningResultReader])이고,
 * 키 스캔도 읽기 전용 트랜잭션이다 — 「부르지 않는다」를 호출 꼴로 셀 필요가 없다(16C ⑤ 와 같은 처방).
 */
class SampleGaugeCounter(
    private val keys: PromotedOpeningKeys,
    private val notices: NoticeReader,
    private val openings: OpeningResultReader,
    private val clock: Clock,
) {
    /**
     * 문턱은 **인자로 받는다** — 이 클래스가 정책 파일을 읽지 않는다(사본 상수도, 둘째 읽기
     * 경로도 두지 않는다). 읽는 자리는 러너 하나다.
     */
    fun count(threshold: SampleGateThreshold): SampleGaugeCounts {
        // 기준일은 효력 개시 정책의 해소 축이다(형제 어댑터 `JdbcCompetitionSampleSource` 와 같은 꼴).
        val referenceDate = LocalDate.now(clock)
        val eligibilityPolicy = resolvedSampleEligibilityPolicy(referenceDate)
        val provenancePolicy = resolvedSampleProvenancePolicy(referenceDate)
        val tally = SampleGaugeTally(threshold)
        keys.forEach { id ->
            val notice = notices.find(id)
            // 공고가 없으면 개찰을 복원하지 않는다 — 자격을 재지 못하는 행이고, 두 조회를 다 하면
            // 그 행마다 쓸모없는 왕복이 하나 는다.
            val opening = notice?.let { openings.find(id) }
            tally.add(
                when {
                    // 승격은 됐으나 공고 상세가 없다(D-2 ⓔ).
                    notice == null -> {
                        SampleGaugeObservation.NoticeAbsent
                    }

                    // 방금 스캔한 행이 복원에서 사라졌다 — 경합이고 ⓔ 와 다른 축이다.
                    opening == null -> {
                        SampleGaugeObservation.OpeningVanished
                    }

                    else -> {
                        SampleGaugeObservation.Judged(
                            notice,
                            judgeEligibility(notice, opening, eligibilityPolicy, provenancePolicy),
                        )
                    }
                },
            )
        }
        return tally.snapshot()
    }
}
