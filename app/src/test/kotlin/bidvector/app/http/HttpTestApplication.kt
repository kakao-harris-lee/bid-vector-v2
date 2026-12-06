package bidvector.app.http

import bidvector.adapters.evaluation.NoticeWatchSubjectPort
import bidvector.adapters.ml.UnavailableMlAnalysis
import bidvector.app.PublicFreshnessProperties
import bidvector.app.wiring.BidWorksheetQuery
import bidvector.app.wiring.BrowserAccessExecutor
import bidvector.app.wiring.EvaluationDryRunFactory
import bidvector.app.wiring.NoticeSearchQuery
import bidvector.app.wiring.NotificationInboxQuery
import bidvector.app.wiring.OpeningResultQuery
import bidvector.app.wiring.SingleNoticeQuery
import bidvector.app.wiring.StrategyEditExecutor
import bidvector.app.wiring.StrategyQuery
import bidvector.app.wiring.SuggestionQuery
import bidvector.settlement.AwardMatchingPolicyData
import bidvector.sharedkernel.EffectiveDatedPolicy
import bidvector.sharedkernel.Resolution
import bidvector.strategy.STRATEGY_POLICY
import bidvector.strategy.StrategyPolicyData
import bidvector.workflow.bidding.BidCaseWorkflow
import bidvector.workflow.evaluation.CorrelationIdFactory
import bidvector.workflow.evaluation.OperatorProfilePort
import bidvector.workflow.freshness.COLLECTION_FRESHNESS_POLICY
import bidvector.workflow.freshness.ReadDataFreshnessUseCase
import bidvector.workflow.freshness.SUPPORTED_SCOPE_POLICY
import bidvector.workflow.opening.OPENING_PROGRESS_POLICY
import bidvector.workflow.opening.ReadOpeningResult
import bidvector.workflow.profile.operatorTradeNameOf
import bidvector.workflow.result.ReadMyBidResults
import bidvector.workflow.strategy.Clock
import bidvector.workflow.suggestion.ListSuggestionsUseCase
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.core.Ordered
import java.time.Instant
import java.time.LocalDate

/**
 * 실 DB 없이 HTTP 층만 올리는 test 전용 조립 — `PersistenceWiring`(다른 패키지
 * `bidvector.app.wiring`)을 스캔 범위 밖에 둔다(`@SpringBootApplication`의 기본 컴포넌트
 * 스캔이 이 클래스의 패키지 `bidvector.app.http`와 그 하위만 본다). `StrategyReadController`·
 * `GlobalErrorHandler`는 같은 패키지의 main 소스라 스캔으로 자동 등록된다 — 이 클래스는
 * fake 의존과 필터 등록만 배선한다.
 *
 * **M6/6E-2a — `DataSourceAutoConfiguration` 을 끈다.** 커넥션 풀 구현이 classpath 에 오면서
 * Boot 의 자동설정이 **`DataSource` 빈이 없는 조립에서** 스스로 풀을 만들려 든다(그 전에는 지원
 * 풀 구현이 없어 조용히 물러나 있었다). 이 조립은 DB 가 없는 HTTP 층 전용이라 접속 정보가 없고,
 * 자동설정은 「드라이버를 정할 수 없다」로 컨텍스트 기동을 깬다. 출하 조립은
 * `PersistenceWiring` 의 빈이 있어 같은 자동설정이 물러난다(그 사실은
 * [bidvector.app.wiring.ProductionPoolRoleTest] 의 빈 개수 단언이 잠근다).
 */
@SpringBootApplication(exclude = [DataSourceAutoConfiguration::class])
// **병합 주의**: `@EnableConfigurationProperties` 도 반복할 수 없다 — 레인이 각자 설정 타입을
// 들이면 충돌 해소는 **한 줄의 합집합**이다(위 `@Import` 와 같은 사유).
@EnableConfigurationProperties(PublicFreshnessProperties::class)
// **병합 주의**: `@Import` 는 반복할 수 없는 애너테이션이다. 레인이 각자 자기 이중체 조립을 들이므로
// 충돌 해소는 **두 줄이 아니라 한 줄의 합집합**이다(7C② 의 입찰가 조립과 7C④ 의 프로필 조립).
@Import(BidPriceTestWiring::class, ProfileTestWiring::class)
open class HttpTestApplication {
    /**
     * M7/7C③ — 알림함 컨트롤러의 협력자. 이 빈이 없으면 **컨텍스트가 기동에 실패**한다:
     * 컨트롤러는 main 의 `bidvector.app.http` 라 이 조립의 스캔에 자동 등록되는데 협력자는
     * `bidvector.app.wiring` 이라 스캔 범위 밖이다.
     *
     * **둘째 `@Configuration` 으로 두지 않는다**(실측으로 걷어낸 길). 그렇게 두면 출하 조립을
     * 띄우는 E2E(`SpringApplicationBuilder(BidVectorApplication::class, …)`)의 스캔에도 걸려
     * 같은 이름의 빈이 두 번 정의되고 `BeanDefinitionOverrideException` 으로 **E2E 여럿이
     * 기동 실패**한다. 빈을 **조립 자신**이 들면 출하 조립은 이 class 를 아예 모르므로 그
     * 충돌이 생길 자리가 없다.
     *
     * **fake 를 빈으로 따로 든다**(r1 검토 verifier F1 뒤). 표면 test 가 한 페이지를 꽂아
     * 직렬화를 실제로 돌려야 「문서 ↔ wire 키 등식」을 잴 수 있고, 그러려면 test 가 그 fake 를
     * 손에 쥐어야 한다 — main 의 `fakeOpeningResultFactsPort` · `openingResultQuery` 짝과 같은
     * 모양이다. 기본값은 여전히 빈 목록이라 꽂지 않는 test 의 거동은 그대로다.
     */
    @Bean
    open fun fakeNotificationInboxStore(): FakeNotificationInboxStore = FakeNotificationInboxStore()

    @Bean
    open fun notificationInboxQuery(
        fakeNotificationInboxStore: FakeNotificationInboxStore,
        clock: FixedClock,
    ): NotificationInboxQuery = NotificationInboxQuery(fakeNotificationInboxStore, clock)

    @Bean
    open fun strategyRepository(): TestStrategyRepository = TestStrategyRepository()

    /** D-6A2b-8 — `StrategyReadController` 는 포트가 아니라 이 조회기를 받는다. */
    @Bean
    open fun strategyQuery(strategyRepository: TestStrategyRepository): StrategyQuery =
        StrategyQuery(strategyRepository)

    @Bean
    open fun strategyEditTransaction(
        strategyRepository: TestStrategyRepository,
        clock: FixedClock,
    ): InMemoryStrategyEditTransaction = InMemoryStrategyEditTransaction(strategyRepository, clock)

    @Bean
    open fun strategyEditExecutor(strategyEditTransaction: InMemoryStrategyEditTransaction): StrategyEditExecutor =
        StrategyEditExecutor(
            strategyEditTransaction,
            STRATEGY_POLICY.resolve(LocalDate.now()) as Resolution.Resolved<StrategyPolicyData>,
        )

    @Bean
    open fun testClock(): FixedClock = FixedClock(Instant.parse("2026-09-19T00:00:00Z"))

    @Bean
    open fun correlationIdFactory(): CorrelationIdFactory = SequentialCorrelationIdFactory()

    @Bean
    open fun auditSink(): RecordingAuditSink = RecordingAuditSink()

    /** D-6A3-20 — `OpenApiContractTest`가 [EmptyCandidateSource.failure]를 autowire 해 제어한다. */
    @Bean
    open fun emptyCandidateSource(): EmptyCandidateSource = EmptyCandidateSource()

    /**
     * `EvaluationDryRunController`(같은 패키지 main)가 요구하는 최소 배선 — 후보가
     * 비어 있어 [watchSubjects]·[licenseGate]는 절대 안 불린다(auth·OpenAPI 계약
     * test 는 후보 거동을 보지 않는다). 실 후보·판정 거동은 production 조립 E2E
     * (`ProductionAssemblyAuthAuditTest` 계열)가 잰다.
     */
    @Bean
    open fun evaluationDryRunFactory(
        strategyRepository: TestStrategyRepository,
        candidateSource: EmptyCandidateSource,
        clock: Clock,
        correlationIdFactory: CorrelationIdFactory,
    ): EvaluationDryRunFactory =
        EvaluationDryRunFactory(
            strategyRepository = strategyRepository,
            candidateSource = candidateSource,
            watchSubjects = UnreachableWatchSubjectPort(),
            licenseGate = UnreachableLicenseGatePort(),
            mlAnalysis = UnavailableMlAnalysis(),
            correlationIds = correlationIdFactory,
            clock = clock,
        )

    /** 7D — 세션 경로의 이중체 조립(실 DB 없이 쿠키·CSRF 거동만 잰다). */
    @Bean
    open fun browserAccessTransaction(clock: FixedClock): InMemoryBrowserAccessTransaction =
        InMemoryBrowserAccessTransaction(clock)

    @Bean
    open fun browserAccessExecutor(transaction: InMemoryBrowserAccessTransaction): BrowserAccessExecutor =
        BrowserAccessExecutor(transaction)

    /**
     * M15/15B — 가입의 남용 상한. **빈 하나**라 계수가 컨텍스트 하나 안에서 이어진다(출하와 같다).
     * 시계가 `FixedClock` 이므로 test 가 창을 밀어 계수를 비울 수 있다 — 그것이 production 의
     * 「창 밖은 잊는다」와 **같은 경로**다(test 전용 초기화 메서드를 production 에 두지 않는다).
     */
    @Bean
    open fun signUpThrottle(clock: FixedClock): SignUpThrottle =
        SignUpThrottle(
            clock = clock,
            attemptsPerWindow = TEST_SIGN_UP_ATTEMPTS,
            window = TEST_SIGN_UP_WINDOW,
            trackedAddressLimit = TEST_TRACKED_ADDRESS_LIMIT,
            // 이 조립의 로그는 버린다 — 문면 축은 `SignUpThrottleTest` 가 직접 잡는다.
            log = SignUpThrottleLog { },
        )

    /** 출하 조립과 **같은 속성**(Secure 포함)을 쓴다 — 속성 단언이 test 전용 값을 재지 않게. */
    @Bean
    open fun sessionCookieWriter(): SessionCookieWriter =
        SessionCookieWriter(secure = true, absoluteWindow = TEST_ACCESS_POLICY.absoluteWindow)

    /** 7C ① — 공고 검색의 이중체. */
    @Bean
    open fun fakeNoticeSearchPort(): FakeNoticeSearchPort = FakeNoticeSearchPort()

    /** D-6A2b-8 — `NoticeSearchController` 는 포트가 아니라 조회기를 받는다(출하 조립과 같은 형태). */
    @Bean
    open fun noticeSearchQuery(fakeNoticeSearchPort: FakeNoticeSearchPort): NoticeSearchQuery =
        NoticeSearchQuery(fakeNoticeSearchPort)

    /**
     * 7C⑤-a — 개찰 결과 조회의 이중체와 조립. **이 class 안에 둔다**: 바깥의 `@Configuration` 은
     * 출하 조립(`BidVectorApplication`)의 component scan 에도 걸려 같은 이름 빈이 둘이 된다(실측 —
     * `BeanDefinitionOverrideException`). 이 class 는 `@SpringBootApplication` 어노테이션 필터가
     * 출하 scan 에서 제외하므로, test 전용 조립의 자리는 여기다.
     */
    @Bean
    open fun fakeOpeningResultFactsPort(): FakeOpeningResultFactsPort = FakeOpeningResultFactsPort()

    @Bean
    open fun openingResultQuery(
        fakeOpeningResultFactsPort: FakeOpeningResultFactsPort,
        clock: FixedClock,
    ): OpeningResultQuery =
        OpeningResultQuery(ReadOpeningResult(fakeOpeningResultFactsPort, clock, OPENING_PROGRESS_POLICY))

    @Bean // 7B — 입찰 건 이중체 · 옮기는 공고 마감 · 출하 모양의 워크플로(조립은 `testBidCaseWorkflow`)
    open fun inMemoryBidCaseStore(): InMemoryBidCaseStore = InMemoryBidCaseStore()

    @Bean
    open fun movableNoticeDeadlines(clock: FixedClock): MovableNoticeDeadlines = MovableNoticeDeadlines(clock)

    /** M14/14E — 공고 표시 칸의 이중체. test 가 「행 없음」·「칸 빔」을 옮긴다. */
    @Bean
    open fun movableNoticeProjections(): MovableNoticeProjections = MovableNoticeProjections()

    /**
     * 알림함 이중체는 **`BidPriceTestWiring` 의 빈 하나**를 받는다(M7/7C③-b) — 건 전이와 투찰가
     * 요청이 같은 알림함을 보므로, 표면 test 가 두 경로의 항목을 한자리에서 센다.
     */
    @Bean
    open fun bidCaseWorkflow(
        inMemoryBidCaseStore: InMemoryBidCaseStore,
        movableNoticeDeadlines: MovableNoticeDeadlines,
        clock: FixedClock,
        notificationInbox: InMemoryNotificationInbox,
        movableNoticeProjections: MovableNoticeProjections,
    ) = testBidCaseWorkflow(
        inMemoryBidCaseStore,
        movableNoticeDeadlines,
        clock,
        notificationInbox,
        movableNoticeProjections,
    )

    /**
     * M17/17D ② ④ — 워크시트 되읽기의 조립. **이중체가 하나**다(`InMemoryBidCaseStore` 가 쓰기와
     * 읽기를 함께 진다) — 둘로 두면 POST 로 담은 초안이 GET 에 보이지 않고, 그 어긋남이 「되읽기가
     * 선다」를 공허하게 만든다.
     */
    @Bean
    open fun bidWorksheetQuery(
        inMemoryBidCaseStore: InMemoryBidCaseStore,
        bidCaseWorkflow: BidCaseWorkflow,
    ): BidWorksheetQuery = BidWorksheetQuery(inMemoryBidCaseStore, bidCaseWorkflow)

    /**
     * M17/17D ③ — 공고 단건 조회의 조립. 공급원은 **투찰가 요청과 같은 이중체**다
     * (`BidPriceTestWiring.mutableNoticeByIdPort`) — 한 fixture 가 두 경로를 먹이므로 「평가가 본
     * 공고와 화면이 읽는 공고가 같다」를 한자리에서 잴 수 있다.
     */
    @Bean
    open fun singleNoticeQuery(mutableNoticeByIdPort: MutableNoticeByIdPort): SingleNoticeQuery =
        SingleNoticeQuery(mutableNoticeByIdPort)

    /**
     * M17/17C — 신선도 표면의 이중체와 조립. **정책은 출하와 같은 값**을 쓴다(저장소의 정책
     * 데이터를 해소한다) — test 전용 문턱을 꽂으면 「출하 문턱이 응답에 닿는가」를 이 조립이
     * 재지 못한다. 문턱이 만드는 거동은 커널 test 가 값으로 따로 잠근다.
     */
    @Bean
    open fun movableCollectionCoverage(): MovableCollectionCoverage = MovableCollectionCoverage()

    @Bean
    open fun readDataFreshnessUseCase(
        movableCollectionCoverage: MovableCollectionCoverage,
        clock: FixedClock,
    ): ReadDataFreshnessUseCase =
        ReadDataFreshnessUseCase(
            coverage = movableCollectionCoverage,
            clock = clock,
            freshnessPolicy = resolvedNow(COLLECTION_FRESHNESS_POLICY),
            supportedScope = resolvedNow(SUPPORTED_SCOPE_POLICY),
        )

    /** 7C①b — 제안 목록의 이중체 원천(기본 빈 목록)과 면허 게이트(기본 미결). */
    @Bean
    open fun fakeSuggestionCandidates(): FakeSuggestionCandidates = FakeSuggestionCandidates()

    @Bean
    open fun fakeSuggestionLicenseGate(): FakeSuggestionLicenseGate = FakeSuggestionLicenseGate()

    @Bean
    open fun suggestionQuery(
        strategyRepository: TestStrategyRepository,
        fakeSuggestionCandidates: FakeSuggestionCandidates,
        fakeSuggestionLicenseGate: FakeSuggestionLicenseGate,
        clock: FixedClock,
    ): SuggestionQuery =
        SuggestionQuery(
            ListSuggestionsUseCase(
                strategies = strategyRepository,
                profiles = OperatorProfilePort { null },
                candidateSource = fakeSuggestionCandidates,
                watchSubjects = NoticeWatchSubjectPort(),
                licenseGate = fakeSuggestionLicenseGate,
                clock = clock,
            ),
        )

    /**
     * 7C⑤-b — 결과 조회 포트 셋의 이중체. 조립만 여기 두고 이중체 자신은 자기 파일에 있다
     * (D-7C5-10 — 이 파일의 크기 한도가 레인 사이 경합이 되지 않게).
     *
     * 상호는 **프로필 이중체에서** 온다(`InMemoryBusinessProfileStore`) — 결과 조회가 상호를
     * 따로 들고 있으면 「프로필에 넣은 값이 판정에 닿는가」를 건너뛴 채 판정만 보게 된다.
     */
    @Bean
    open fun fakeRecordedBids(): FakeRecordedBids = FakeRecordedBids()

    @Bean
    open fun fakeBatchOpeningFacts(): FakeBatchOpeningFacts = FakeBatchOpeningFacts()

    @Bean
    open fun fakeAwardWinnerNames(): FakeAwardWinnerNames = FakeAwardWinnerNames()

    @Bean
    open fun readMyBidResults(
        fakeRecordedBids: FakeRecordedBids,
        fakeBatchOpeningFacts: FakeBatchOpeningFacts,
        fakeAwardWinnerNames: FakeAwardWinnerNames,
        inMemoryBusinessProfileStore: InMemoryBusinessProfileStore,
        clock: FixedClock,
    ): ReadMyBidResults =
        ReadMyBidResults(
            bids = fakeRecordedBids,
            openingFacts = fakeBatchOpeningFacts,
            winnerNames = fakeAwardWinnerNames,
            // 출하 조립과 **같은 함수**다(r1 v M-1) — 사본을 두면 그 사상이 측정 밖에 남는다.
            operatorNames = operatorTradeNameOf(inMemoryBusinessProfileStore),
            clock = clock,
            openingPolicy = OPENING_PROGRESS_POLICY,
            matchingPolicy = AwardMatchingPolicyData(listOf("주식회사", "(주)")),
        )

    /**
     * **기본 거부 등록 하나**(출하 조립과 같은 모양) — 인증 경로 둘을 구성으로 받는다.
     * 순서까지 출하와 같게 둔다(자격 헤더 먼저).
     *
     * **main 통합**: 7C ① 쪽은 여기에 옛 `operatorCredentialFilterRegistration` 을 두고 있었는데,
     * 7D 가 그 필터를 기본 거부 등록 하나로 **대체**했다(`OperatorCredentialFilter` →
     * `RequestAuthenticationFilter`, 자격 헤더 경로는 인증기로 그 안에 산다). 등록은 여전히
     * 하나이고 자격 헤더 경로도 그대로다 — 합집합에서 사라진 축이 없다.
     */
    @Bean
    open fun requestAuthenticationFilterRegistration(
        browserAccessExecutor: BrowserAccessExecutor,
        sessionCookieWriter: SessionCookieWriter,
        publicFreshnessProperties: PublicFreshnessProperties,
    ): FilterRegistrationBean<RequestAuthenticationFilter> =
        FilterRegistrationBean(
            RequestAuthenticationFilter(
                listOf(
                    OperatorCredentialAuthenticator(OperatorCredential.of(TEST_CREDENTIAL)),
                    BrowserSessionAuthenticator(browserAccessExecutor, sessionCookieWriter),
                ),
                publicFreshnessEnabled = publicFreshnessProperties.enabled,
            ),
        ).apply {
            urlPatterns = listOf("/*")
            order = Ordered.HIGHEST_PRECEDENCE + 1
        }

    @Bean
    open fun requestAuditFilterRegistration(
        clock: FixedClock,
        correlationIdFactory: CorrelationIdFactory,
        auditSink: RecordingAuditSink,
    ): FilterRegistrationBean<RequestAuditFilter> =
        FilterRegistrationBean(RequestAuditFilter(clock, correlationIdFactory, auditSink::record)).apply {
            urlPatterns = listOf("/*")
            order = Ordered.HIGHEST_PRECEDENCE
        }
}

/**
 * 오늘 자 정책 값 — 해소되지 않으면 **던진다**(M17/17C). 기본값으로 메우면 「출하 값이 응답에
 * 닿는가」를 재는 표면 test 가 test 전용 값을 재게 된다.
 */
private fun <T> resolvedNow(policy: EffectiveDatedPolicy<T>): T =
    when (val resolution = policy.resolve(LocalDate.now())) {
        is Resolution.Resolved -> resolution.value
        is Resolution.NotApplicable -> error("정책이 해소되지 않았다: ${resolution.reason}")
    }
