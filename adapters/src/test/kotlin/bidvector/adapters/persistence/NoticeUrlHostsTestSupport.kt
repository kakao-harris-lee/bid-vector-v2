package bidvector.adapters.persistence

import bidvector.procurement.AllowedNoticeUrlHosts
import bidvector.procurement.KONEPS_COLLECTION_POLICY
import bidvector.procurement.requireNoticeUrlHosts
import bidvector.sharedkernel.Resolution
import java.time.LocalDate

/**
 * test 가 쓰는 허용 호스트(M18/18D D-13) — **운영 정책에서 읽는다.** 리터럴을 test 에 적으면 그 값이 두
 * 자리에 살고, 정책이 좁아진 날 test 만 옛 값으로 초록이 된다.
 *
 * 기준일은 고정값이다 — `KONEPS_COLLECTION_POLICY` 는 `EffectiveFrom.Initial` 한 entry 뿐이라 날짜가
 * 관측에 영향을 주지 않는다(`PersistenceTestSupport.testFieldContracts` 와 같은 관례).
 */
internal val TEST_NOTICE_URL_HOSTS: AllowedNoticeUrlHosts =
    (KONEPS_COLLECTION_POLICY.resolve(LocalDate.of(2026, 9, 7)) as Resolution.Resolved)
        .value
        .requireNoticeUrlHosts()
