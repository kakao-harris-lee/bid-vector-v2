package bidvector.app.wiring

import bidvector.adapters.ml.MlShadowHandle
import bidvector.adapters.ml.openMlShadow
import bidvector.adapters.persistence.JdbcNoticeRepository
import bidvector.adapters.persistence.JdbcOpeningResultRepository
import bidvector.workflow.strategy.Clock
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import javax.sql.DataSource

/**
 * shadow 설정(M16/16C D-16C-3) — **기본은 꺼짐**이다.
 *
 * [enabled] 가 `false` 면 [MlShadowWiring] 전체가 올라오지 않으므로 채널도, gateway 도, 래퍼도
 * **서지 않는다**(조립이 지금과 같다 — 완료 기준 1). 켰는데 [address] 가 없으면 **기동 실패**다:
 * 주소를 지어내면 어디에도 닿지 않는 호출이 후보마다 타임아웃을 치르고, 그 run 은 「shadow 가 전부
 * 미가용」으로 끝나면서 그 사실이 설정 실수인지 서빙 장애인지 구별되지 않는다.
 *
 * 운영에서 이 키를 주는 자리는 **16E** 다(운영 compose · `prod.env.template` · 키 집합 등식) —
 * 이 slice 는 그 파일들을 만지지 않는다.
 */
@ConfigurationProperties(prefix = "bidvector.ml.shadow")
data class MlShadowProperties(
    val enabled: Boolean = false,
    val address: String? = null,
) {
    init {
        require(!enabled || !address.isNullOrBlank()) {
            "bidvector.ml.shadow.enabled=true 면 bidvector.ml.shadow.address 가 있어야 한다"
        }
    }
}

/**
 * shadow 배선(M16/16C D-16C-3) — **`bidvector.ml.shadow.enabled=true` 일 때만** 올라온다.
 *
 * ## 이 배선이 판정을 바꾸지 못하는 이유
 *
 * 내는 빈은 [MlShadowHandle] 하나다. 그 손잡이가 주는 분석기는 **포트 타입**이고 구현 타입은
 * `adapters.ml` 의 `internal` 이라 이 조립이 이름을 적을 수 없다 — 안쪽(자리지킴)을 꽂을 자리가
 * 애초에 없다(설계 검토 우회 ⓑ). 판정 경로가 타입으로 주입받는 `MlAnalysisPort` 는
 * `EvaluationWiring` 의 `@Primary` 빈 하나로 고정이고, 이 손잡이는 **정확한 타입으로만** 꺼내진다
 * (`EvaluationCommitWiring` 의 `ObjectProvider`) — 평가 **커밋** run 에만 걸고 HTTP 경로에는
 * 걸지 않는다는 결정이 그 자리에 산다.
 *
 * ## 채널 수명
 *
 * `destroyMethod = "close"` 로 종료를 컨텍스트에 맡긴다 — 일회 러너가 끝나고도 채널 스레드가
 * 남으면 프로세스가 매달린다. 채널 자체는 손잡이 안에 있고 이 조립은 그것을 보지 않는다
 * (`io.grpc` 가 app 모듈의 의존이 되지 않는다).
 *
 * ## 저장소 둘을 여기서 짓는 이유
 *
 * 표본 조회 어댑터는 `procurement` 의 포트 둘을 받고 그 구현은 `adapters.persistence` 다 —
 * `adapters.ml` 은 그 패키지를 참조할 수 없다(그 축의 의존 게이트). 그래서 구현 둘만 조립 근이
 * 짓는다. 공유 빈이 아니다: `JdbcNoticeRepository` 는 `CollectionWiring`,
 * `JdbcOpeningResultRepository` 는 `OpeningPromotionWiring` 이 각자 자기 조립 안에서 짓는다 —
 * 같은 관례를 따른다.
 */
@Configuration
@ConditionalOnProperty(prefix = "bidvector.ml.shadow", name = ["enabled"], havingValue = "true")
@EnableConfigurationProperties(MlShadowProperties::class)
open class MlShadowWiring {
    @Bean(destroyMethod = "close")
    open fun mlShadowHandle(
        properties: MlShadowProperties,
        dataSource: DataSource,
        clock: Clock,
    ): MlShadowHandle =
        openMlShadow(
            // 주소가 없으면 [MlShadowProperties] 의 `require` 가 이미 기동을 세웠다 — 여기서
            // 기본값으로 접지 않는다(지어낸 주소는 조용한 전량 미가용을 만든다).
            address = requireNotNull(properties.address) { "shadow 주소가 없다" },
            dataSource = dataSource,
            notices = JdbcNoticeRepository(dataSource),
            openings = JdbcOpeningResultRepository(dataSource),
            clock = clock,
        )
}
