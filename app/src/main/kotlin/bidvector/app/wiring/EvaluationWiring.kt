package bidvector.app.wiring

import bidvector.adapters.evaluation.JdbcCandidateSource
import bidvector.adapters.evaluation.JdbcNoticeById
import bidvector.adapters.evaluation.NoticeWatchSubjectPort
import bidvector.adapters.evaluationsnapshot.JdbcEvaluationSnapshotStore
import bidvector.adapters.ml.UnavailableMlAnalysis
import bidvector.adapters.profile.JdbcOperatorProfileRepository
import bidvector.adapters.qualification.JdbcRequirementStore
import bidvector.adapters.qualification.StoredRequirementLicenseGate
import bidvector.adapters.qualification.StoredRequirementLicenseJudgement
import bidvector.adapters.requirement.LicenseEnforcement
import bidvector.adapters.requirement.LicenseShadowRecorder
import bidvector.adapters.requirement.RecordingLicenseGate
import bidvector.adapters.requirement.RecordingLicenseJudgement
import bidvector.procurement.AllowedNoticeUrlHosts
import bidvector.qualification.LICENSE_QUALIFICATION_POLICY
import bidvector.qualification.LicenseQualificationPolicyData
import bidvector.sharedkernel.Resolution
import bidvector.workflow.evaluation.CandidateSourcePort
import bidvector.workflow.evaluation.CorrelationIdFactory
import bidvector.workflow.evaluation.EvaluationSnapshotStorePort
import bidvector.workflow.evaluation.LicenseGatePort
import bidvector.workflow.evaluation.LicenseJudgementPort
import bidvector.workflow.evaluation.MlAnalysisPort
import bidvector.workflow.evaluation.NoticeByIdPort
import bidvector.workflow.evaluation.OperatorProfilePort
import bidvector.workflow.evaluation.WatchSubjectPort
import bidvector.workflow.notificationinbox.NotificationInboxPort
import bidvector.workflow.strategy.Clock
import bidvector.workflow.strategy.StrategyRepository
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.LocalDate
import javax.sql.DataSource

/**
 * 평가 포트 아홉 중 **싱글턴 여덟**의 조립(D-6A3-8, `OPEN-6F-ASSEMBLY` dry-run 닫음). 요청
 * 스코프 둘(`CapacityPort`·`NotificationRequestPort`)과 요청마다 use case 를 짓는
 * `EvaluationDryRunFactory`는 별도 파일이다 — 이 클래스는 요청 사이에 공유돼도 안전한
 * 것만 낸다(전부 무상태 또는 read-only 어댑터).
 *
 * **`MlAnalysisPort` 는 [UnavailableMlAnalysis] 고정이다(D-6A3-2, 운영자 결정 1).**
 * `OpportunityAnalysis`·`GrpcBidPredictionGateway`·`GrpcEmbeddingGateway`(adapters.ml)는
 * 이 파일 어디에도 나타나지 않는다 — 의존 게이트(`app.wiring`이 `adapters.ml`에서 참조하는
 * 클래스 집합 == {UnavailableMlAnalysis})가 그 사실을 잠근다.
 *
 * **면허 정책은 [PersistenceWiring.strategyRepository]와 같은 형태로 해소한다** — 해소
 * 실패는 기동 실패다(값을 지어내지 않는다, D-6F1-6과 같은 규율).
 */
@Configuration
@EnableConfigurationProperties(EvaluationProperties::class)
open class EvaluationWiring {
    @Bean
    open fun candidateSourcePort(
        dataSource: DataSource,
        clock: Clock,
        properties: EvaluationProperties,
        allowedUrlHosts: AllowedNoticeUrlHosts,
    ): CandidateSourcePort = JdbcCandidateSource(dataSource, clock, properties.candidateCap, allowedUrlHosts)

    @Bean
    open fun watchSubjectPort(): WatchSubjectPort = NoticeWatchSubjectPort()

    @Bean
    open fun operatorProfilePort(dataSource: DataSource): OperatorProfilePort =
        JdbcOperatorProfileRepository(dataSource)

    /**
     * **M17/17I — 출하 값은 [LicenseEnforcement.RecordOnly] 다.** 요건 표가 차도 심사·표시·알림이
     * 보는 값은 요건 부재와 같은 갈래이고(오늘과 같다), 실제 판정은 기록으로만 나간다. 켜는 것은
     * 실 표본 대조 뒤의 별도 결정이다 — 이 한 자리를 [LicenseEnforcement.Enforcing] 으로 바꾸면
     * 두 경로가 함께 켜진다.
     */
    @Bean
    open fun licenseGatePort(
        dataSource: DataSource,
        operatorProfilePort: OperatorProfilePort,
        licenseShadowRecorder: LicenseShadowRecorder,
    ): LicenseGatePort =
        RecordingLicenseGate(
            StoredRequirementLicenseGate(JdbcRequirementStore(dataSource), operatorProfilePort, resolvedLicensePolicy),
            resolvedLicensePolicy,
            LicenseEnforcement.RecordOnly,
            licenseShadowRecorder,
        )

    /**
     * M7/7C ② — 자격 판정 **봉투**를 내는 포트. [licenseGatePort] 와 같은 세 입력(요건 저장소·
     * 프로필·해소된 정책)으로 **같은 판정**을 내고, 단건 평가 조립이 그 `verdict` 를 커널에 pin
     * 한다. 정책 해소 자리는 [resolvedLicensePolicy] 하나다 — 두 빈이 각자 `resolve` 하면 서로
     * 다른 날짜에 해소될 수 있다.
     */
    @Bean
    open fun licenseJudgementPort(
        dataSource: DataSource,
        operatorProfilePort: OperatorProfilePort,
        licenseShadowRecorder: LicenseShadowRecorder,
    ): LicenseJudgementPort =
        RecordingLicenseJudgement(
            StoredRequirementLicenseJudgement(
                JdbcRequirementStore(dataSource),
                operatorProfilePort,
                resolvedLicensePolicy,
            ),
            resolvedLicensePolicy,
            LicenseEnforcement.RecordOnly,
            licenseShadowRecorder,
        )

    /** M7/7C ② — 공고 한 행을 키로 읽는 포트(쓰기 능력이 조립 그래프에 들어오지 않는다). */
    @Bean
    open fun noticeByIdPort(
        dataSource: DataSource,
        allowedUrlHosts: AllowedNoticeUrlHosts,
    ): NoticeByIdPort = JdbcNoticeById(dataSource, allowedUrlHosts)

    /**
     * 해소 실패는 기동 실패다 — 값을 지어내지 않는다(D-6F1-6 과 같은 규율).
     *
     * **`fun` 이 아니라 `val` 인 것이 요점이다**(`cr r1 M2`). 함수였을 때는 두 빈이 각자 불러
     * `LocalDate.now()` 를 **두 번** 읽었다. 자정 경계에 기동하면서 그 사이에 날이 바뀌면 게이트와
     * 봉투가 **서로 다른 정책 version** 을 받고, 응답의 정책 출처 칸이 커널 판정과 갈린다.
     * 조립 한 번에 해소도 한 번이다.
     */
    private val resolvedLicensePolicy: Resolution.Resolved<LicenseQualificationPolicyData> =
        when (val resolution = LICENSE_QUALIFICATION_POLICY.resolve(LocalDate.now())) {
            is Resolution.Resolved -> resolution
            else -> error("면허 자격 정책이 해소되지 않았다: $resolution")
        }

    /**
     * **M16/16C 뒤에도 이 빈이 `MlAnalysisPort` 의 유일한 자리다.** shadow 는 포트 빈을 더하지
     * 않는다 — `MlShadowWiring` 이 내는 것은 `MlShadowHandle`(포트가 아니다)이고 커밋 조립이
     * 그 손잡이에서 분석기를 꺼낸다. 그래서 타입 주입은 여전히 모호하지 않고 `@Primary` 가
     * 필요하지 않다(한때 붙였다가 걷었다 — 붙이면 test 조립의 `@Primary` 대역과 **둘 다 primary**
     * 가 되어 `bidPriceRequestFactory` 가 기동에 실패한다, 전건 check 실측).
     */
    @Bean
    open fun mlAnalysisPort(): MlAnalysisPort = UnavailableMlAnalysis()

    /**
     * 요청 스코프 use case 팩토리(D-6A3-8) — [StrategyRepository]는 `PersistenceWiring`,
     * [Clock]·[CorrelationIdFactory]는 `BidVectorApplication`이 이미 낸 빈을 그대로
     * 받는다(재선언하지 않는다 — 같은 값의 두 번째 빈 정의가 생기지 않게 한다).
     */
    @Bean
    open fun evaluationDryRunFactory(
        strategyRepository: StrategyRepository,
        candidateSourcePort: CandidateSourcePort,
        watchSubjectPort: WatchSubjectPort,
        licenseGatePort: LicenseGatePort,
        mlAnalysisPort: MlAnalysisPort,
        correlationIdFactory: CorrelationIdFactory,
        clock: Clock,
    ): EvaluationDryRunFactory =
        EvaluationDryRunFactory(
            strategyRepository = strategyRepository,
            candidateSource = candidateSourcePort,
            watchSubjects = watchSubjectPort,
            licenseGate = licenseGatePort,
            mlAnalysis = mlAnalysisPort,
            correlationIds = correlationIdFactory,
            clock = clock,
        )

    /**
     * M7/7C ② — 공고 단건·운영자 요청 평가의 요청 스코프 팩토리. 후보 스캔 포트를 **받지
     * 않는다**(요청당 비용이 공고 수에 비례하지 않는다) — 지목된 공고 한 행을 읽어 그것만 후보로
     * 세운다. 나머지 협력자는 dry-run 과 **같은 빈**이라 두 경로가 같은 판정 정책을 본다.
     */
    @Suppress("LongParameterList")
    @Bean
    open fun bidPriceRequestFactory(
        noticeByIdPort: NoticeByIdPort,
        strategyRepository: StrategyRepository,
        licenseJudgementPort: LicenseJudgementPort,
        watchSubjectPort: WatchSubjectPort,
        mlAnalysisPort: MlAnalysisPort,
        correlationIdFactory: CorrelationIdFactory,
        clock: Clock,
        notificationInboxPort: NotificationInboxPort,
        evaluationSnapshotStorePort: EvaluationSnapshotStorePort,
    ): BidPriceRequestFactory =
        BidPriceRequestFactory(
            notices = noticeByIdPort,
            strategyRepository = strategyRepository,
            licenseJudgements = licenseJudgementPort,
            watchSubjects = watchSubjectPort,
            mlAnalysis = mlAnalysisPort,
            correlationIds = correlationIdFactory,
            clock = clock,
            // 쓰기 빈은 `NotificationInboxWiring` 한 자리다(D-7C3B-2) — 이 경로가 R-4 의 종착점이다.
            notificationInbox = notificationInboxPort,
            // M17/17D ① — 얼린 평가. 앱 역할에 UPDATE·DELETE 권한이 없으므로 이 빈이 쥔 능력은
            // **추가뿐**이다(V32 의 GRANT). 파기는 소유자 연결의 일이다.
            evaluationSnapshots = evaluationSnapshotStorePort,
        )

    /** M17/17D ① — 얼린 평가의 저장소. 추가 전용 INSERT 하나와 복원 SELECT 하나를 든다. */
    @Bean
    open fun evaluationSnapshotStorePort(dataSource: DataSource): EvaluationSnapshotStorePort =
        JdbcEvaluationSnapshotStore(dataSource)

    /** M17/17D ③ — 공고 단건 조회기. 포트를 새로 만들지 않고 단건 평가와 같은 빈을 읽는다. */
    @Bean
    open fun singleNoticeQuery(noticeByIdPort: NoticeByIdPort): SingleNoticeQuery = SingleNoticeQuery(noticeByIdPort)
}

/**
 * 후보 스캔 상한(D-6A3-7, `OPEN-6F2-CANDIDATE-BOUND` 닫음) — 기본값 없음. 미설정이면 Spring
 * relaxed binding 이 `BindException`으로 기동을 fail-fast 시킨다([PersistenceProperties]와
 * 같은 규율) — 조용히 무제한으로 돌지 않는다.
 *
 * **아래 둘은 기본값이 있다**(M15/15B, `OPEN-M15-EVAL-COST-PER-ACCOUNT` · 팀장 결정 2026-11-22).
 * `candidateCap` 과 자격이 다르기 때문이다: 저것은 **운영자가 정해야 하는 입력**(지어내면 판정이
 * 조용히 바뀐다)이고, 이 둘은 **상한**이다 — 값을 안 주는 것이 「무제한」을 뜻하면 안 되므로
 * 안전한 쪽의 기본값이 서야 한다. 15B 가 가입을 열면 계정 수가 운영자의 손을 떠나므로, 그날
 * 설정 파일을 고치지 않은 배포도 상한 아래서 돈다.
 */
@ConfigurationProperties(prefix = "bidvector.evaluation")
data class EvaluationProperties(
    val candidateCap: Int,
    /**
     * run 하나가 평가하는 계정 수의 상한 — 넘는 계정은 **다음 KST 달력일의 창으로 미뤄지고**
     * (`deferred=`) 종료 코드를 바꾸지 않는다. 창은 **보유자(가장 작은 id) 고정 + 나머지 회전**
     * 이고 **달력일마다 한 칸씩** 미끄러지므로, run 사이의 최대 간격 `g` 가 `상한-1` 일 이하이면
     * **`K-상한+g` 달력일**에 모든 계정이 한 번씩 돈다 — 매 달력일 cron 은 `g=1` 이라
     * `K-상한+1` 이고, **평일만 도는 timer 는 `g=3` 이라 그만큼 는다**(`accountsForRun` KDoc —
     * 보폭이 1 인 사유와 그 교환이 거기 있다). 상한이 `1` 이면 칸이 0 이라 보유자만 돈다.
     *
     * 기본 50 은 오늘의 비용에서 고른 수가 아니라 「손을 떠난 수를 묶는다」는 결정의 값이다 —
     * 오늘 ML 호출이 `UnavailableMlAnalysis` 에 고정돼 있어 실제 run 비용은 0 에 가깝다.
     */
    val maxAccountsPerRun: Int = DEFAULT_MAX_ACCOUNTS_PER_RUN,
    /**
     * **끊기지 않는** 계정 실패가 이 수에 닿으면 run 이 남은 계정을 멈춘다. 흩어진 실패는 그
     * 계정들의 일이지만 연속 실패는 **체계가 내려간 것**의 신호이고, 그때 계속 도는 것은
     * K × 타임아웃을 치르는 일이다(15A 알려진 제한 6 의 「실패 비용도 같은 모양으로 늘었다」).
     */
    val maxConsecutiveAccountFailures: Int = DEFAULT_MAX_CONSECUTIVE_ACCOUNT_FAILURES,
) {
    init {
        require(maxAccountsPerRun >= 1) { "bidvector.evaluation.max-accounts-per-run 은 1 이상이어야 한다" }
        require(maxConsecutiveAccountFailures >= 1) {
            "bidvector.evaluation.max-consecutive-account-failures 는 1 이상이어야 한다"
        }
    }

    private companion object {
        const val DEFAULT_MAX_ACCOUNTS_PER_RUN = 50
        const val DEFAULT_MAX_CONSECUTIVE_ACCOUNT_FAILURES = 3
    }
}
