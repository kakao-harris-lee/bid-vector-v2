package bidvector.app.wiring

import bidvector.adapters.persistence.JdbcCollectionCoverage
import bidvector.procurement.CollectionCoveragePort
import bidvector.sharedkernel.EffectiveDatedPolicy
import bidvector.sharedkernel.Resolution
import bidvector.workflow.freshness.COLLECTION_FRESHNESS_POLICY
import bidvector.workflow.freshness.COLLECTION_FRESHNESS_ZONE
import bidvector.workflow.freshness.ReadDataFreshnessUseCase
import bidvector.workflow.freshness.SUPPORTED_SCOPE_POLICY
import bidvector.workflow.strategy.Clock
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.LocalDate
import javax.sql.DataSource

/**
 * 신선도 표면의 조립(M17/17C D-1·D-3).
 *
 * **설정 키를 하나도 만들지 않는다.** 문턱은 저장소의 정책 데이터에서 오고 지원 범위도 그렇다 —
 * 환경 변수로 열면 운영에서 느슨한 문턱이 서고 「늘 신선」이 설정 한 줄로 만들어진다. 두 값은
 * 모듈 밖에서 **지을 수 없다**(생성자가 `internal`) — 이 조립은 해소만 한다.
 *
 * **해소는 기동 때 한 번이다** — use case 가 매 요청에 `resolve(LocalDate.now())` 를 부르면
 * 정책 판본이 요청마다 바뀔 수 있고, 그 판본은 응답에 실리지 않으므로 바뀐 사실이 아무 자리에도
 * 남지 않는다. 해소되지 않으면 지어내지 않고 **기동을 실패시킨다**(기본 문턱 없음 — 조용히 넓은
 * 문턱으로 서지 않는다).
 *
 * **비활성화 경로**: 이 `@Configuration` 을 빼면 신선도 경로 전체가 사라진다(컨트롤러가 use case
 * 를 요구하므로 기동이 실패한다) — 되돌리는 자리가 하나다.
 */
@Configuration
open class DataFreshnessWiring {
    /**
     * 수집 기록 읽기 — 쓰기 표면이 없다(`CollectionRunStore` 와 **다른 port** 다. 한 타입에
     * 묶으면 읽기 경로를 쥔 자리가 기록도 쓸 수 있다).
     */
    @Bean
    open fun collectionCoveragePort(dataSource: DataSource): CollectionCoveragePort = JdbcCollectionCoverage(dataSource)

    @Bean
    open fun readDataFreshnessUseCase(
        collectionCoveragePort: CollectionCoveragePort,
        clock: Clock,
    ): ReadDataFreshnessUseCase =
        ReadDataFreshnessUseCase(
            coverage = collectionCoveragePort,
            clock = clock,
            freshnessPolicy = resolvedToday(COLLECTION_FRESHNESS_POLICY),
            supportedScope = resolvedToday(SUPPORTED_SCOPE_POLICY),
        )

    /**
     * 개정 판본을 고르는 기준일도 **KST 달력일**이다(수정 r1 · vr F6 · kimi LOW).
     *
     * 앞 판은 `LocalDate.now()` 였다 — 시스템 기본 구역이다. 판정 쪽은 이미 KST 로 세고 있었으므로
     * 개정 항목이 둘이 되는 날 KST 00~09 시에 **판정과 다른 판본**을 골랐을 것이다(지금 항목이
     * 하나라 거동 변화는 0 이고, 그 0 이 이 자리를 고칠 수 있는 이유다).
     */
    private fun <T> resolvedToday(policy: EffectiveDatedPolicy<T>): T =
        when (val resolution = policy.resolve(LocalDate.now(COLLECTION_FRESHNESS_ZONE))) {
            is Resolution.Resolved -> resolution.value
            is Resolution.NotApplicable -> error("신선도 정책이 해소되지 않았다: ${resolution.reason}")
        }
}
