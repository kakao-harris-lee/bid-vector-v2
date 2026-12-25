package bidvector.app.wiring

import bidvector.adapters.evaluation.NarrowedOpenCandidateWindow
import bidvector.adapters.evaluation.OpenedCandidateWindow
import bidvector.adapters.koneps.KonepsLicenseLimitDocumentSource
import bidvector.adapters.koneps.KonepsSourceConfig
import bidvector.adapters.qualification.JdbcRequirementStore
import bidvector.adapters.requirement.KonepsRequirementSource
import bidvector.adapters.snapshot.RunStateDirectory
import bidvector.app.collection.CandidateNarrowingOpener
import bidvector.app.collection.CandidateNarrowingShape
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
import bidvector.workflow.collection.RequirementMainFields
import bidvector.workflow.collection.RequirementSourcePort
import bidvector.workflow.collection.RequirementStorePort
import bidvector.workflow.notificationinbox.NotificationAudiencePort
import bidvector.workflow.strategy.Clock
import bidvector.workflow.strategy.StrategyReader
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import java.net.URI
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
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
    ): CallBudgetLedger {
        // **기동 시각을 한 번 읽어 두 걸음에 같은 값으로 준다**(수정 라운드 5 · Codex r4 high).
        // 달 대조와 원장 seed 가 각각 읽으면 그 사이의 자정이 둘을 갈라놓는다: 대조는 지난 달을
        // 보고 통과하고 원장은 새 날로 서서 **지난 달 자리에서 새 날의 하루 상한을 통째로** 연다.
        // 고정 시계를 주는 이유는 `seededBudget` 이 형제 갈래 셋과 공유하는 자리라 서명을 갈래
        // 하나 때문에 바꾸지 않기 때문이다 — 주입하는 값이 「한 번 읽은 시각」임을 여기서 적는다.
        val boot = clock.now()
        val bootClock = Clock { boot }
        requireMountedPeriodHoldsBootDay(properties.accountingPeriod, bootClock)
        return seededBudget(requirementRunState, properties.callsPerDay, properties.callsTotal, bootClock)
    }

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
     * 후보 — **평가 후보의 술어를 쓰는 창 질의**를 꽂는다(M19/19B D-6). 공고 **검색** 포트는 이
     * 갈래를 더는 지나지 않는다: 검색의 계약(「감시 조건과 무관하게 조회」)을 고치지 않고 후보만
     * 좁히는 길이 그것이다.
     *
     * 꽂는 자리가 배선인 것은 층 계약 때문이다 — 읽기 클래스는 `adapters.evaluation` 에 살고 그
     * 패키지는 `workflow.collection` 을 이름으로 부르지 못한다. 둘을 함께 보는 층이 여기다.
     *
     * **M19/19E — 전략 읽기 포트와 청중 포트를 그 클래스에 넘긴다**(E-3 · E-6). 여기서 그 둘을
     * **부르지 않는다**: 읽는 일은 run 안에서 일어나야 하고(E-5) 이 메서드는 기동 시각에 돈다.
     * 넘기는 두 빈은 평가 커밋 배선이 쥐는 그 빈들이고, 새 DB 권한이 아니다 — 이 프로세스는 오늘도
     * 같은 접속으로 그 표들을 읽을 수 있다. 반환 타입이 구체 클래스인 것은 **한 instance 가 두
     * 자리에 서기** 때문이다(걷기의 이음매와 여는 자리) — 둘을 다른 빈으로 두면 창을 두 번 열거나
     * 열지 않은 창에서 쪽을 읽는 조립이 가능해진다.
     */
    @Bean
    open fun requirementCandidatePort(
        properties: RequirementCollectionProperties,
        dataSource: DataSource,
        strategyReader: StrategyReader,
        notificationAudiencePort: NotificationAudiencePort,
        clock: Clock,
    ): RequirementCollectionCandidates {
        val narrowed = NarrowedOpenCandidateWindow(dataSource, strategyReader, notificationAudiencePort)
        return RequirementCollectionCandidates(
            window = { openedWindowOf(narrowed.open()) },
            clock = clock,
            deadlineWindow = Duration.ofDays(properties.deadlineWindowDays),
            pageSize = properties.pageSize,
        )
    }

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

            // 덧붙임을 **푸는 유일한 자리**다(M19/19A D-5) — `adapters.qualification` 은 층 계약상
            // `workflow` 를 이름으로 부르지 않으므로 포트 타입이 아니라 값만 넘긴다.
            override fun save(
                noticeId: NoticeId,
                collection: RequirementCollection,
                mainFields: RequirementMainFields,
            ) = store.save(noticeId, collection, mainFields.values)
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
        candidates: RequirementCollectionCandidates,
        properties: RequirementCollectionProperties,
        requirementRunState: RunStateDirectory,
        termination: CollectionTermination,
    ): RequirementCollectionRunner {
        val logger = LoggerFactory.getLogger(RequirementCollectionRunner::class.java)
        return RequirementCollectionRunner(
            useCase,
            // 여는 걸음의 이음매 — 후보 포트와 **같은 객체**를 지나야 한다(쪽을 청하는 쪽과 창을 연
            // 쪽이 갈리면 「열지 않고 쪽을 청했다」로 선다). 그 객체가 bean 하나라 여기서 꽂는다.
            CandidateNarrowingOpener { candidates.open() },
            properties.callsPerDay,
            requirementRunState,
            CollectionLog { logger.info(it) },
            termination,
        )
    }

    /**
     * 열린 창을 걷기 이음매의 꼴로 옮긴다 — **수 넷과 쪽 읽기뿐**이다(M19/19E E-9 의 표면).
     *
     * 옮기는 자리가 여기인 것은 층이다: `adapters.evaluation` 은 `app.collection` 의 타입을 이름으로
     * 부르지 못하고, `app.collection` 은 창을 읽는 구체 클래스를 쥐지 않는다. 둘을 함께 보는 층이 배선
     * 하나이고, 그래서 그 경계를 지나는 값이 무엇인지가 이 함수 하나에 적힌다.
     *
     * **파일의 최상위가 아니라 이 class 의 멤버다** — 층 게이트는 파일 class(`…WiringKt`)를 배선
     * 클래스와 **다른 자리로 센다**. 그 자리가 어댑터 타입을 참조하면 허용 목록 밖이 되고, 목록에
     * 이름을 더하는 길은 배선 하나를 둘로 세는 것이라 좁지 않다.
     */
    private fun openedWindowOf(opened: OpenedCandidateWindow): RequirementCollectionCandidates.Window.Opened =
        object : RequirementCollectionCandidates.Window.Opened {
            override val shape =
                CandidateNarrowingShape(
                    accounts = opened.accountsRead,
                    narrowed = opened.narrowedAccounts,
                    fullScan = opened.fullScanAccounts,
                    admitsNothing = opened.admitsNothingAccounts,
                )

            // `Opened` 가 `shape` 를 함께 지므로 SAM 변환이 되지 않는다 — 메서드 참조 하나로 구현할
            // 길이 없다(앞 판의 「메서드 참조 하나다」는 cr r1 NIT 의 결정이고, 그 이음매가
            // `fun interface` 이던 동안의 말이다). 인자는 그대로 적어 창의 두 끝을 부르는 이름이
            // 양쪽에서 같은 끝인지 보이게 둔다(이음매 쪽은 `toInclusive`, 어댑터 쪽은
            // `deadlineAtOrBefore`).
            override fun noticeIds(
                asOf: Instant,
                toInclusive: Instant,
                page: Int,
                size: Int,
            ): List<NoticeId> = opened.noticeIds(asOf, toInclusive, page, size)
        }
}

/**
 * **붙은 달이 기동 날짜를 담지 않으면 기동을 거부한다**(M17/17I 라운드 4 · Codex r3 high).
 *
 * 래퍼는 자기 시각으로 `<갈래>/<yyyy-MM>` 을 고르고 그 디렉터리를 컨테이너의 **고정 경로**에
 * 붙인다. 두 걸음 사이에 자정이(달 경계의 자정이) 지나면 러너는 **지난 달 원장**에서 오늘치를
 * 읽는다 — 그 원장에 오늘 줄이 없으므로 `spentToday` 가 0 이고 하루 상한이 통째로 열린다. 같은 날
 * 다음 run 은 새 달 디렉터리에서 **또 0** 을 읽으므로 하루 합계가 승인 상한의 두 배가 된다(실측:
 * 상한 2 에 2 + 2 = 4).
 *
 * 날이 아니라 **달**로 재는 이유는 이 갈래의 자리가 달 디렉터리이기 때문이다 — 같은 달 안의 자정은
 * 원장을 바꾸지 않고, 그 자정은 `CallBudgetLedger` 의 불변 `day` 와 관문의 전송 직전 확인이 잡는다.
 *
 * 거부는 **기동 거부**다(수집 전 구성 검증 — 거동의 분기가 아니다). 그 run 은 호출 0 으로 끝나고
 * 다음 주기가 새 달 디렉터리로 돈다. 형제 갈래 둘(개찰·낙찰)은 **주** 디렉터리라 같은 노출이
 * 주 경계에 있고, 공고 목록 갈래는 이 갈래와 **같은 달 꼴**이다 — 셋 다 이 slice 의 in_scope 밖이라
 * 알려진 제한으로 등재한다(관문의 전송 직전 확인은 네 갈래 **전부**에 이미 걸린다).
 */
internal fun requireMountedPeriodHoldsBootDay(
    accountingPeriod: String,
    clock: Clock,
) {
    val mounted = YearMonth.parse(accountingPeriod)
    val bootMonth = YearMonth.from(LocalDate.ofInstant(clock.now(), COLLECTION_BUDGET_ZONE))
    require(mounted == bootMonth) {
        "붙은 회계 기간($mounted)이 기동 날짜의 달($bootMonth)과 다르다 — 달 경계의 자정을 가로지른 " +
            "기동이다. 그 원장에는 오늘 줄이 없어 승인 상한이 하루에 두 번 열린다. 다음 주기가 새 달 " +
            "디렉터리로 돈다(이 run 은 호출 0)"
    }
}
