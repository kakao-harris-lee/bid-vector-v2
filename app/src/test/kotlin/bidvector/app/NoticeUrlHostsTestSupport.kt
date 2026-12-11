package bidvector.app

import bidvector.procurement.AllowedNoticeUrlHosts
import bidvector.procurement.KONEPS_COLLECTION_POLICY
import bidvector.procurement.requireNoticeUrlHosts
import bidvector.sharedkernel.Resolution
import java.time.LocalDate

/**
 * test 가 쓰는 허용 호스트(M18/18D D-13) — **운영 정책에서 읽는다**(사유는 adapters 쪽 같은 이름의
 * 선언이 적는다). 모듈이 달라 그 선언을 공유할 수 없어 각 test source set 이 자기 입구를 갖는다.
 */
internal val TEST_NOTICE_URL_HOSTS: AllowedNoticeUrlHosts =
    (KONEPS_COLLECTION_POLICY.resolve(LocalDate.of(2026, 9, 7)) as Resolution.Resolved)
        .value
        .requireNoticeUrlHosts()
