package bidvector.app.wiring

import bidvector.adapters.retention.accountErasureStore
import bidvector.app.collection.CollectionLog
import bidvector.app.collection.CollectionTermination
import bidvector.app.retention.AccountPurgeRunner
import bidvector.workflow.retention.ACCOUNT_PURGE_WINDOW
import bidvector.workflow.retention.PurgeClosedAccounts
import bidvector.workflow.strategy.Clock
import org.postgresql.ds.PGSimpleDataSource
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import

/**
 * 일회성 탈퇴 파기 배선(M17/17E, D-17E-13) — **`bidvector.purge.mode=once` 일 때만** 이 설정
 * 전체가 올라온다. 속성이 없으면(기본) 러너도, 소유자 연결도, 저장소도 없다. compose 는
 * `*.mode` 를 설정하지 않으므로 **출하 조립의 기본값은 「파기가 꺼진 상태」**다.
 *
 * **빈이 하나뿐이다** — 소유자 `DataSource`·파기 저장소·use case 는 모두 아래 `@Bean` 함수
 * **안의 지역 객체**다. 컨텍스트에 그 셋 가운데 어느 것도 빈으로 없으므로 다른 빈이 「파기
 * 능력」이나 「소유자 권한 연결」을 주입받을 자리가 없다. `RetentionWiring` 과 같은 규율이고
 * 같은 이유다 — 그리고 이쪽이 더 중요하다: 이 능력은 **계정 소유 행 전수**를 지운다.
 *
 * **보존 레인과 다른 설정 키·다른 unit** 이다(R-1). 한 키로 묶으면 둘 중 하나만 켜는 운영이
 * 불가능하고, 보존이 운영에서 아직 돌지 않는다는 실측 위에서 그것은 「파기도 안 돈다」를 뜻한다.
 */
@Configuration
@Import(CollectionTerminationWiring::class)
@ConditionalOnProperty(prefix = "bidvector.purge", name = ["mode"], havingValue = "once")
open class AccountPurgeWiring {
    /**
     * **풀 `DataSource` 를 인자로 받지 않는다** — 이 배선은 런타임 풀을 손에 쥐지 않는다.
     * 경계는 **소유자 연결 자체**다: 앱 역할에는 계정 소유 표의 DELETE 권한이 없고(V33 은
     * GRANT 를 넓히지 않았다) 입찰 이력 셋은 트리거가 소유자만 통과시킨다.
     */
    @Bean
    open fun accountPurgeRunner(
        properties: PersistenceProperties,
        clock: Clock,
        termination: CollectionTermination,
    ): AccountPurgeRunner {
        val logger = LoggerFactory.getLogger(AccountPurgeRunner::class.java)
        return AccountPurgeRunner(
            purge = PurgeClosedAccounts(accountErasureStore(ownerDataSource(properties)), clock, ACCOUNT_PURGE_WINDOW),
            log = CollectionLog { logger.info(it) },
            termination = termination,
        )
    }

    /**
     * 파기 전용 소유자 연결 — **지역 객체**다. 이름표를 다는 이유는 운영자가
     * `pg_stat_activity` 에서 파기 세션을 앱 풀·보존·migration 과 가를 수 있어야 해서다.
     */
    private fun ownerDataSource(properties: PersistenceProperties): PGSimpleDataSource =
        PGSimpleDataSource().apply {
            setUrl(properties.jdbcUrl)
            user = properties.username
            password = properties.credential
            applicationName = ACCOUNT_PURGE_APPLICATION_NAME
        }

    companion object {
        /** `pg_stat_activity.application_name` 에 실리는 이름표 — runbook 의 파기 절이 든다. */
        internal const val ACCOUNT_PURGE_APPLICATION_NAME = "bidvector-account-purge"
    }
}
