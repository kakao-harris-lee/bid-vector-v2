package bidvector.app.wiring

import bidvector.adapters.koneps.KonepsLicenseLimitDocumentSource
import bidvector.adapters.koneps.KonepsSourceConfig
import bidvector.adapters.qualification.JdbcRequirementStore
import bidvector.adapters.requirement.KonepsRequirementSource
import bidvector.adapters.snapshot.RunStateDirectory
import bidvector.app.collection.CollectionLog
import bidvector.app.collection.CollectionTermination
import bidvector.app.collection.KonepsCredentialProperties
import bidvector.app.collection.KonepsEndpointProperties
import bidvector.app.collection.RequirementCollectionCandidates
import bidvector.app.collection.RequirementCollectionProperties
import bidvector.app.collection.RequirementCollectionRunner
import bidvector.app.collection.requireOutsideRepository
import bidvector.procurement.COLLECTION_BUDGET_ZONE
import bidvector.procurement.CallBudgetLedger
import bidvector.procurement.CollectionReferenceDate
import bidvector.procurement.NoticeId
import bidvector.qualification.RequirementCollection
import bidvector.workflow.collection.CollectRequirementsUseCase
import bidvector.workflow.collection.RequirementCandidatePort
import bidvector.workflow.collection.RequirementSourcePort
import bidvector.workflow.collection.RequirementStorePort
import bidvector.workflow.notice.NoticeSearchPort
import bidvector.workflow.strategy.Clock
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import java.net.URI
import java.nio.file.Path
import java.time.Duration
import java.time.LocalDate
import javax.sql.DataSource

/**
 * 면허 요건 수집 배선(M17/17I D-2) — **`bidvector.requirement-collection.mode=once` 일 때만** 이 설정
 * 전체가 올라온다. 속성이 없으면(기본) 러너도, 서비스 키 바인딩도, 이 갈래의 어댑터 생성도 일어나지
 * 않는다. **끄는 법이 그 한 줄이다**(rollback.md 가 이 경로를 적는다).
 *
 * 켜졌을 때의 설정 오류(상한 값·쪽 크기·실행 상태 디렉터리 부재·키 부재)는 전부 **기동 실패**다.
 *
 * 이 클래스는 조립만 한다 — 수집 포트를 직접 부르지 않는다(use case 가 유일한 호출자다, 구조 게이트).
 * **`adapters.qualification` 을 한 줄도 고치지 않는다**(계약 out_of_scope): 그 패키지의 구체 저장소를
 * **여기서** port 로 감싼다. 감싸는 자리가 배선이라 저장소 쪽에 새 인터페이스가 생기지 않는다.
 */
@Configuration
@Import(CollectionTerminationWiring::class)
@ConditionalOnProperty(prefix = "bidvector.requirement-collection", name = ["mode"], havingValue = "once")
@EnableConfigurationProperties(
    RequirementCollectionProperties::class,
    KonepsCredentialProperties::class,
    KonepsEndpointProperties::class,
)
open class RequirementCollectionWiring {
    @Bean
    open fun requirementRunState(properties: RequirementCollectionProperties): RunStateDirectory =
        RunStateDirectory(requireOutsideRepository(Path.of(properties.runStateDir)))

    /**
     * 승인 상한 원장 — **시도 원장에서 seed** 한다(형제 갈래와 같은 자리·같은 이유). use case 의
     * run 예산과 **다른 축**이다: 이쪽은 재기동을 가로질러 남는 쿼터 회계이고, 저쪽은 한 run 이
     * 스스로 멈추는 수다. 둘이 같은 값에서 오면(아래 러너) 어긋날 자리가 없다.
     */
    @Bean
    open fun requirementCallBudget(
        properties: RequirementCollectionProperties,
        requirementRunState: RunStateDirectory,
        clock: Clock,
    ): CallBudgetLedger =
        seededBudget(requirementRunState, properties.callsPerDay, properties.callsTotal, clock)

    @Bean
    open fun requirementSourcePort(
        properties: RequirementCollectionProperties,
        endpoints: KonepsEndpointProperties,
        credential: KonepsCredentialProperties,
        requirementRunState: RunStateDirectory,
        requirementCallBudget: CallBudgetLedger,
        clock: Clock,
    ): RequirementSourcePort =
        requirementSourceFrom(
            properties,
            endpoints,
            requirementTransportFor(credential, requirementRunState, requirementCallBudget, clock),
            clock,
        )

    /**
     * 전송을 만드는 자리 — **빈이 아니라 이 class 의 함수**다(`KonepsTransport` 는 모듈
     * `internal` 이라 빈 타입이 될 수 없다). 조립 메서드 안에 묻어 두지 않은 이유는 측정이다:
     * 출하 간격이 실제 대기까지 가는지를 재는 게이트는 **관문 하나를 공유하는 소스 둘**로 간격 축을
     * 계수 축(소스마다 자기 몫인 rate limiter)에서 떼어 낸다. 이 갈래의 소스는 **하나**라 그 꼴이
     * 조립 안에 없다 — 전송과 소스를 가르면 탐침이 전송 하나로 소스 둘을 지어 그 꼴을 만든다.
     */
    internal fun requirementTransportFor(
        credential: KonepsCredentialProperties,
        runState: RunStateDirectory,
        budget: CallBudgetLedger,
        clock: Clock,
    ): KonepsTransport =
        konepsTransportFor(
            credential,
            LocalDate.ofInstant(clock.now(), COLLECTION_BUDGET_ZONE),
            runState,
            budget,
            clock,
        )

    /** 소스 하나 — 전송을 **받는다**(짓지 않는다). 그래서 같은 전송으로 둘을 지을 수 있다. */
    internal fun requirementSourceFrom(
        properties: RequirementCollectionProperties,
        endpoints: KonepsEndpointProperties,
        transport: KonepsTransport,
        clock: Clock,
    ): RequirementSourcePort {
        val today = LocalDate.ofInstant(clock.now(), COLLECTION_BUDGET_ZONE)
        val base = requireSafeKonepsBaseUri(endpoints.baseUrl)
        val config =
            KonepsSourceConfig(
                gate = transport.gate,
                serviceKey = transport.serviceKey,
                httpPolicy = transport.httpPolicy,
                collectionPolicyProvider = ::collectionPolicyAt,
                numOfRowsPerPage = properties.rowsPerPage,
            )
        return KonepsRequirementSource(
            documents = KonepsLicenseLimitDocumentSource(URI.create("$base/${properties.operationPath}"), config),
            contracts = collectionPolicyAt(CollectionReferenceDate(today)).fieldContracts,
        )
    }

    /**
     * 후보 — 검색 포트를 **그대로** 쓴다(이 갈래 전용 질의를 새로 쓰지 않는다). 그 포트는 이미
     * 배선된 빈이고, 조건의 유일한 생산 경로가 검색 계약의 파서다.
     */
    @Bean
    open fun requirementCandidatePort(
        properties: RequirementCollectionProperties,
        notices: NoticeSearchPort,
        clock: Clock,
    ): RequirementCandidatePort =
        RequirementCollectionCandidates(
            notices = notices,
            clock = clock,
            deadlineWindow = Duration.ofDays(properties.deadlineWindowDays),
            pageSize = properties.pageSize,
        )

    /**
     * 요건 표 port — 구체 저장소를 **읽기·쓰기 두 함수로만** 노출한다. `JdbcRequirementStore` 는
     * `final` 이고 인터페이스를 달고 있지 않아(그 패키지는 이 slice 의 범위 밖) 감싸는 것이 유일한
     * 길이다. 감싸면서 **쓰기 한 자리**로 좁혀지는 것이 덤이다: use case 밖에서 이 저장소에 쓰는
     * 경로가 이 갈래에 없다.
     */
    @Bean
    open fun requirementStorePort(dataSource: DataSource): RequirementStorePort {
        val store = JdbcRequirementStore(dataSource)
        return object : RequirementStorePort {
                override fun stored(noticeId: NoticeId): RequirementCollection = store.find(noticeId)

                override fun save(
                    noticeId: NoticeId,
                    collection: RequirementCollection,
                ) = store.save(noticeId, collection)
            }
    }

    @Bean
    open fun collectRequirementsUseCase(
        candidates: RequirementCandidatePort,
        source: RequirementSourcePort,
        store: RequirementStorePort,
    ): CollectRequirementsUseCase = CollectRequirementsUseCase(candidates, source, store)

    /**
     * **run 의 예산은 하루 상한과 같은 값이다** — 이 갈래는 타이머가 하루 한 번 돌리므로 두 수가
     * 갈릴 자리가 없고, 갈라 두면 「run 은 더 부르려 하는데 원장이 거부한다」가 조용한 미완으로
     * 쌓인다(그 꼴은 종료 코드 2 로 보이지만 사유가 호출 쪽이 아니라 설정의 어긋남이 된다).
     */
    @Bean
    open fun requirementCollectionRunner(
        useCase: CollectRequirementsUseCase,
        properties: RequirementCollectionProperties,
        requirementRunState: RunStateDirectory,
        termination: CollectionTermination,
    ): RequirementCollectionRunner {
        val logger = LoggerFactory.getLogger(RequirementCollectionRunner::class.java)
        return RequirementCollectionRunner(
            useCase,
            properties.callsPerDay,
            requirementRunState,
            CollectionLog { logger.info(it) },
            termination,
        )
    }
}
