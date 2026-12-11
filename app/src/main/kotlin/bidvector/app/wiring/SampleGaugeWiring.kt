package bidvector.app.wiring

import bidvector.adapters.evaluation.JdbcPromotedOpeningKeys
import bidvector.adapters.evaluation.SampleGaugeCounter
import bidvector.adapters.persistence.JdbcNoticeReader
import bidvector.adapters.persistence.JdbcOpeningResultReader
import bidvector.app.collection.CollectionLog
import bidvector.app.collection.CollectionTermination
import bidvector.app.collection.SampleGateThresholdFile
import bidvector.app.collection.SampleGaugeProperties
import bidvector.app.collection.SampleGaugeRunner
import bidvector.procurement.AllowedNoticeUrlHosts
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import java.nio.file.Path
import java.time.Clock
import javax.sql.DataSource

/**
 * 표본 충족 계기판 배선(M16/16B) — **`bidvector.sample-gauge.mode=once` 일 때만** 이 설정 전체가
 * 올라온다. 속성이 없으면(기본) 러너도, 읽기 어댑터도, 키 스캔도 서지 않는다. **끄는 법이 그 한
 * 줄이다**(rollback.md 가 이 경로를 적는다).
 *
 * 꽂는 것은 **쓰기 멤버가 없는 읽기 구현 둘**([JdbcNoticeReader]·[JdbcOpeningResultReader], 16C ⑤ 가
 * 신설)과 키 스캔 하나다 — canonical 저장소(`JdbcOpeningResultRepository`)를 짓는 자리는 그대로
 * 승격 배선 하나다. KONEPS 를 부르지 않아 서비스 키 설정을 요구하지 않는다(추출·승격 배선과 같은 성질).
 */
@Configuration
@Import(CollectionTerminationWiring::class)
@ConditionalOnProperty(prefix = "bidvector.sample-gauge", name = ["mode"], havingValue = "once")
@EnableConfigurationProperties(SampleGaugeProperties::class)
open class SampleGaugeWiring {
    @Bean
    open fun sampleGaugeCounter(
        dataSource: DataSource,
        properties: SampleGaugeProperties,
        allowedUrlHosts: AllowedNoticeUrlHosts,
    ): SampleGaugeCounter =
        SampleGaugeCounter(
            keys = JdbcPromotedOpeningKeys(dataSource, properties.fetchSize),
            notices = JdbcNoticeReader(dataSource, allowedUrlHosts),
            openings = JdbcOpeningResultReader(dataSource),
            clock = Clock.systemUTC(),
        )

    /**
     * 문턱의 원천은 **설정 경로 하나**다 — 여기서 경로를 짓지 않는다(기본값을 두면 그것이 둘째
     * 문턱이 된다). 읽기 실패는 기동이 아니라 **러너의 fail-closed 결말**이 진다: 사유 토큰이 로그에
     * 남아야 운영자가 「마운트가 빠졌다」와 「정책 판이 바뀌었다」를 가린다.
     */
    @Bean
    open fun sampleGateThresholdFile(properties: SampleGaugeProperties): SampleGateThresholdFile =
        SampleGateThresholdFile(Path.of(properties.backtestPolicyFile))

    @Bean
    open fun sampleGaugeRunner(
        thresholdFile: SampleGateThresholdFile,
        counter: SampleGaugeCounter,
        termination: CollectionTermination,
    ): SampleGaugeRunner {
        val logger = LoggerFactory.getLogger(SampleGaugeRunner::class.java)
        return SampleGaugeRunner(thresholdFile, counter, CollectionLog { logger.info(it) }, termination)
    }
}
