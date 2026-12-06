package bidvector.app.wiring

import bidvector.app.collection.CollectionLog
import bidvector.app.collection.CollectionTermination
import bidvector.app.collection.FreshnessReportRunner
import bidvector.workflow.freshness.ReadDataFreshnessUseCase
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import

/**
 * 자료 축 보고 배선(M17/17K) — **`bidvector.freshness-report.mode=once` 일 때만** 이 설정이 올라온다.
 * 속성이 없으면(기본) 러너가 서지 않는다. **끄는 법이 그 한 줄이다**(rollback.md 가 이 경로를 적는다).
 *
 * **설정 키를 만들지 않는다** — 스위치 하나뿐이다. 문턱도 지원 범위도 17C 의 정책 데이터에서 오고
 * (`DataFreshnessWiring` 이 해소한다) 이 배선은 그 use case 빈을 **받기만** 한다. 여기서 use case 를
 * 짓지 않는 것이 요점이다: 지으면 기준일·구역·문턱을 고르는 자리가 둘이 되고, 경보와 화면이 다른
 * 값을 말할 수 있다.
 *
 * `@Bean` 의 반환 타입이 **구체 러너**다(`ApplicationRunner` 가 아니다) — 형제 배선과 같은 꼴이고,
 * 프로세스를 자동으로 시작하는 타입의 참조 집합(`app.runner.allowed-referencers`)에 배선이 들지
 * 않는 까닭이다.
 */
@Configuration
@Import(CollectionTerminationWiring::class)
@ConditionalOnProperty(prefix = "bidvector.freshness-report", name = ["mode"], havingValue = "once")
open class FreshnessReportWiring {
    @Bean
    open fun freshnessReportRunner(
        readDataFreshnessUseCase: ReadDataFreshnessUseCase,
        collectionTermination: CollectionTermination,
    ): FreshnessReportRunner {
        val logger = LoggerFactory.getLogger(FreshnessReportRunner::class.java)
        return FreshnessReportRunner(
            useCase = readDataFreshnessUseCase,
            log = CollectionLog { logger.info(it) },
            termination = collectionTermination,
        )
    }
}
