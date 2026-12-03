package bidvector.workflow.evaluation

import bidvector.decision.ProvenancePolicyData
import bidvector.sharedkernel.Resolution
import java.time.LocalDate

/**
 * [SAMPLE_ELIGIBILITY_POLICY]의 해소(M16/16B) — [judgeEligibility]를 부르는 어댑터가 둘이
 * 되면서 같은 `when`이 두 벌이 될 자리였다. 해소를 정책 옆 한 자리에 둔다.
 *
 * `.single()`을 쓰지 않는 사유는 [SAMPLE_ELIGIBILITY_POLICY] 옆 KDoc과 같다 — entry가 하나
 * 더 붙는 순간 그 호출은 어댑터의 `catch`가 못 잡는 예외를 던진다. `error()`는 배선 방어다
 * (business control flow가 아니다 — 해소되지 않는 정책은 잘못 조립된 러너다).
 */
fun resolvedSampleEligibilityPolicy(referenceDate: LocalDate): SampleEligibilityPolicyData =
    when (val resolution = SAMPLE_ELIGIBILITY_POLICY.resolve(referenceDate)) {
        is Resolution.Resolved -> {
            resolution.value
        }

        is Resolution.NotApplicable -> {
            error("SAMPLE_ELIGIBILITY_POLICY 가 $referenceDate 에 적용되지 않는다: ${resolution.reason}")
        }
    }

/** [SAMPLE_PROVENANCE_POLICY]의 해소 — [resolvedSampleEligibilityPolicy]와 같은 사유·같은 꼴이다. */
fun resolvedSampleProvenancePolicy(referenceDate: LocalDate): Resolution.Resolved<ProvenancePolicyData> =
    when (val resolution = SAMPLE_PROVENANCE_POLICY.resolve(referenceDate)) {
        is Resolution.Resolved -> {
            resolution
        }

        is Resolution.NotApplicable -> {
            error("SAMPLE_PROVENANCE_POLICY 가 $referenceDate 에 적용되지 않는다: ${resolution.reason}")
        }
    }
