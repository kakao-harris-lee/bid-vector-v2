package bidvector.procurement

import bidvector.sharedkernel.Resolution
import java.time.LocalDate

/**
 * 등재된 수집 정책을 **한 자리에서** 해소한다 — 계약 인스턴스를 test 가 지어내지 않게 하는 입구다.
 *
 * 앞 판은 이 여덟 줄이 `CollectionPolicyTest` 안의 `private val` 이었고, 계약을 묻는 test 가 둘이 되는
 * 순간(M18/18D 의 주소 축) 그 토막이 복사될 자리였다. 한 자리에 둔다.
 */
internal val REFERENCE_DATE: LocalDate = LocalDate.of(2026, 9, 7)

internal val RESOLVED_KONEPS_POLICY: KonepsCollectionPolicyData =
    when (val resolution = KONEPS_COLLECTION_POLICY.resolve(REFERENCE_DATE)) {
        is Resolution.Resolved -> {
            resolution.value
        }

        is Resolution.NotApplicable -> {
            error("KONEPS_COLLECTION_POLICY 가 $REFERENCE_DATE 에 해석되지 않는다: ${resolution.reason}")
        }
    }
