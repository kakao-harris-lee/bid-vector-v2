package bidvector.workflow.evaluation

import bidvector.decision.LadderInput
import bidvector.decision.MlUnavailableReason
import bidvector.decision.UnitScore
import bidvector.decision.Verdict
import bidvector.decision.VerdictLadder
import bidvector.decision.VerdictLadderPolicyData
import bidvector.procurement.BusinessCategory
import bidvector.procurement.Notice
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeEvent
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.NoticeStatus
import bidvector.procurement.NoticeTransitionOutcome
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.ResolvedBaseAmount
import bidvector.procurement.SourceEndpoint
import bidvector.qualification.LicenseVerdict
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.Currency
import bidvector.sharedkernel.EffectiveFrom
import bidvector.sharedkernel.Fact
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.PolicyVersion
import bidvector.sharedkernel.Provenance
import bidvector.sharedkernel.ReasonCode
import bidvector.sharedkernel.Resolution
import bidvector.sharedkernel.VatTreatment
import bidvector.strategy.BudgetBoundInclusivity
import bidvector.strategy.OperatorStrategy
import bidvector.strategy.ScoreRange
import bidvector.strategy.StrategyDraft
import bidvector.strategy.StrategyPolicyData
import bidvector.strategy.StrategyRevision
import bidvector.strategy.StrategyValidation
import bidvector.strategy.WatchSubject
import bidvector.strategy.validate
import bidvector.workflow.event.CorrelationId
import bidvector.workflow.strategy.AppliedStrategy
import bidvector.workflow.strategy.Clock
import bidvector.workflow.strategy.StrategyRepository
import java.math.BigDecimal
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

/**
 * `EvaluateCandidatesUseCaseTest`·`EvaluateCandidatesUseCaseIsolationTest`(파일 크기
 * 한도 500줄, v2-지침서 §5)가 함께 쓰는 fake port·조립 헬퍼 — `internal`(같은 모듈 test
 * 소스셋, 이 패키지 파일 둘만 실제로 쓴다).
 */
internal val TEST_STRATEGY_POLICY_VERSION = PolicyVersion(EffectiveFrom.Initial, "test-strategy-policy")
internal val NOW: Instant = Instant.parse("2026-09-09T00:00:00Z")
internal val FUTURE_DEADLINE: Instant = NOW.plusSeconds(86_400)

internal fun strategyPolicy(): Resolution.Resolved<StrategyPolicyData> =
    Resolution.Resolved(
        StrategyPolicyData(
            matchScoreRange = ScoreRange(BigDecimal.ZERO, BigDecimal.ONE),
            probabilityScoreRange = ScoreRange(BigDecimal.ZERO, BigDecimal.ONE),
            priorityScoreRange = ScoreRange(BigDecimal.ZERO, BigDecimal.ONE),
            budgetBoundInclusivity = BudgetBoundInclusivity.Inclusive,
        ),
        TEST_STRATEGY_POLICY_VERSION,
    )

/**
 * 감시 카테고리 하나 + 사다리 임계만 설정된 기본 전략 — 개별 test가 draft를 바꿔
 * 재구성한다. **감시 규칙을 반드시 하나 둔다** — `NoGate`가
 * 통과가 아니므로, 다른 단계를 재는 test는 감시 게이트를 먼저 통과해야 한다.
 * `MATCHING_SUBJECT`가 이 카테고리와 일치해 `Passed`를 낸다.
 */
internal fun testStrategy(
    draft: StrategyDraft =
        StrategyDraft(
            focusCategories = listOf(DEFAULT_FOCUS_CATEGORY),
            bidNowThreshold = BigDecimal("0.7"),
            reviewThreshold = BigDecimal("0.45"),
        ),
    // M6/6F-10 — 개정 번호가 payload 에 실리므로 그 값을 고를 수 있어야 한다(값 두 축 ②).
    revision: Int = 1,
): OperatorStrategy {
    val result = validate(draft, StrategyRevision(revision), strategyPolicy())
    return (result as StrategyValidation.Valid).strategy
}

/** 사다리가 `Skip` 을 내는 분석 — 우선도가 review 임계(0.45) 아래다. */
internal fun skipAnalysis(): MlAnalysisOutcome =
    MlAnalysisOutcome.Analyzed(
        priorityScore = UnitScore(BigDecimal("0.1")),
        probabilityScore = null,
        matchedScore = null,
        evidence = PredictionEvidence.NotPredicted(MlUnavailableReason.ScoreNotProvided),
        floorExclusion = null,
    )

internal fun testNotice(
    number: String = "20260101001",
    status: NoticeStatus = NoticeStatus.Open,
    deadlineAt: Instant? = FUTURE_DEADLINE,
    // (M16/16C r2 vr R2-F2) — **업종은 있고 기초금액은 없는** 공고를 만드는 축. 업종이 없으면 표본
    // 조회가 업종 부재로 먼저 빠져서, 「기초금액이 없으면 조회하지 않는다」를 재는 test 가 조회 순서를
    // 바꾸는 변이에 초록이 된다. 기본값 null 은 기존 호출부와 바이트 동일하다.
    businessCategory: BusinessCategory? = null,
    /**
     * 기초금액 축(M18/18C D-12) — 표시 순서 test 가 쓰는 자리다. 통화는 원이고 과세 구분은 **운영
     * 계약과 같은 「모름」**이다(`bssamt` 행이 그렇게 고정한다) — 그래서 이 표본으로 재는 정렬이
     * 운영에서 실제로 마주치는 값 꼴과 같다. `null` 이면 기존 호출부와 바이트 동일하다.
     */
    baseAmountWon: Long? = null,
): Notice {
    val observation =
        RawNoticeObservation.of(
            mapOf(RawKey("bidNtceNo") to number, RawKey("bidNtceOrd") to "000"),
            SourceEndpoint.NOTICE_LIST,
            NOW,
        )
    val notice =
        Notice.collected(
            NoticeCollected(
                id = NoticeId(NoticeNumber.of(number), NoticeRound.of("000")),
                businessCategory = businessCategory,
                baseAmount =
                    baseAmountWon?.let { won ->
                        ResolvedBaseAmount.Direct.of(
                            won,
                            Currency.KRW,
                            VatTreatment.UNKNOWN,
                            Provenance.Published(NoticeRound.of("000")),
                        )
                    },
                estimatedAmount = null,
                allocatedBudget = null,
                floorRate = null,
                deadlineAt = deadlineAt,
                openingScheduledAt = null,
                raw = observation,
            ),
        )
    return when (status) {
        NoticeStatus.Open -> {
            notice
        }

        NoticeStatus.Closed -> {
            val outcome = notice.applyEvent(NoticeEvent.DeadlineReached)
            (outcome as NoticeTransitionOutcome.Applied).notice
        }

        else -> {
            error("test helper는 Open·Closed만 지원한다: $status")
        }
    }
}

internal class FixedClock(
    val instant: Instant = NOW,
) : Clock {
    override fun now(): Instant = instant
}

/** 이 모듈 test 의 기본 계정 — 계정 축을 재지 않는 test 가 쓰는 한 값(M15/15A). */
internal val TEST_ACCOUNT = AccountId(1)

/**
 * **계정을 받아 기록한다**(M15/15A) — 인자를 버리면 「계정을 빠뜨린 조립」이 이 fake 위에서
 * 초록이 된다. [loadedFor] 가 어느 계정으로 물었는지를 남기므로 계정 축 test 가 그것을 잰다.
 */
internal class FakeStrategyRepository(
    var strategy: OperatorStrategy,
) : StrategyRepository {
    var loadCount = 0
    val loadedFor = mutableListOf<Long>()

    override fun load(account: AccountId): OperatorStrategy {
        loadCount += 1
        loadedFor += account.value
        return strategy
    }

    override fun save(
        account: AccountId,
        applied: AppliedStrategy,
    ) {
        error("이 use case는 전략을 저장하지 않는다")
    }
}

/**
 * 후보 원천 대역 — **사전 거르기를 적용하지 않는다.** 이 fake 가 거르면 use case test 는 「거르기가
 * 무엇을 하는가」를 재게 되고, 그것은 실 SQL 의 일이라 여기서 흉내 내면 두 벌이 된다(실 거동은
 * `JdbcCandidatePrefilterEqualityTest` 가 실 DB 에서 잰다). 받은 거르기는 [lastPrefilter] 에
 * 적어 둔다 — use case 가 **전략에서 유도한 값을 실제로 넘기는가**는 재야 하는 사실이다.
 * 읽는 자리는 `EvaluateCandidatesUseCaseTest`·`ListSuggestionsUseCaseTest` 의 `cr M-3` test 넷이다
 * (앞 판은 이 프로퍼티를 적어 두기만 하고 **읽는 자리가 0** 이어서, 넘기는 인자를 전건 스캔으로
 * 바꿔치워도 전건이 초록이었다 — 이 slice 의 목적 자체가 조용히 사라지는 변이다).
 *
 * [scanned] 는 좁히기 전 수의 대역이고 기본값은 목록 길이다(좁히지 않은 원천과 같은 꼴).
 */
internal class FakeCandidateSource(
    val notices: List<Notice>,
    private val scanned: Int = notices.size,
) : CandidateSourcePort {
    var lastPrefilter: CandidatePrefilter? = null
        private set

    override fun openCandidates(prefilter: CandidatePrefilter): CandidateScan {
        lastPrefilter = prefilter
        return CandidateScan(scanned, notices)
    }
}

/**
 * 규칙이 하나도 없는 감시 subject — `testStrategy()`의 기본 draft가 아닌, 감시 미설정 자체를
 * 재는 test용. **D-6F4W-7/8 이관** — 빈 문자열은 `assembleKeywordScopeText`/
 * `assembleFullScopeText`가 두 조각 다 없을 때 내는 값 그대로다(ⓐ).
 */
internal val EMPTY_SUBJECT =
    WatchSubject(
        categories = emptySet(),
        keywordText = bidvector.strategy.assembleKeywordScopeText(null, null),
        fullText = bidvector.strategy.assembleFullScopeText(null, null, null, null),
        baseAmount = Fact.Absent(ReasonCode.POLICY_NOT_APPLICABLE),
    )

internal const val DEFAULT_FOCUS_CATEGORY = "SYN-CAT-001"

/** `testStrategy()`의 기본 `focusCategories`와 일치해 감시 게이트를 `Passed`로 통과하는 subject. */
internal val MATCHING_SUBJECT =
    WatchSubject(
        categories = setOf(bidvector.strategy.CategoryCode(DEFAULT_FOCUS_CATEGORY)),
        keywordText = bidvector.strategy.assembleKeywordScopeText(null, null),
        fullText = bidvector.strategy.assembleFullScopeText(null, null, null, null),
        baseAmount = Fact.Absent(ReasonCode.POLICY_NOT_APPLICABLE),
    )

internal class FakeWatchSubjectPort(
    val outcomeFor: (Notice) -> WatchSubjectOutcome = { WatchSubjectOutcome.Found(MATCHING_SUBJECT) },
) : WatchSubjectPort {
    val calledFor = mutableListOf<NoticeId>()

    override fun subjectFor(notice: Notice): WatchSubjectOutcome {
        calledFor += notice.id
        return outcomeFor(notice)
    }
}

internal class FakeLicenseGatePort(
    val verdictFor: (Notice) -> LicenseVerdict = { LicenseVerdict.Eligible(emptySet()) },
) : LicenseGatePort {
    val calledFor = mutableListOf<NoticeId>()

    /** 계정도 기록한다(M15/15A) — 커널이 어느 계정으로 자격을 물었는지가 이 목록이다. */
    val calledForAccount = mutableListOf<Long>()

    override fun verdictFor(
        account: AccountId,
        notice: Notice,
    ): LicenseVerdict {
        calledFor += notice.id
        calledForAccount += account.value
        return verdictFor.invoke(notice)
    }
}

internal class FakeMlAnalysisPort(
    val outcomeFor: (Notice) -> MlAnalysisOutcome,
) : MlAnalysisPort {
    val callCountFor = mutableMapOf<NoticeId, AtomicInteger>()
    val correlationIdSeenFor = mutableMapOf<NoticeId, CorrelationId>()

    /** 계정도 기록한다(M15/15A) — 기회 분석이 어느 계정의 프로필을 합성했는지가 이 목록이다. */
    val accountsSeen = mutableListOf<Long>()

    override suspend fun analyze(
        account: AccountId,
        notice: Notice,
        correlationId: CorrelationId,
    ): MlAnalysisOutcome {
        accountsSeen += account.value
        callCountFor.getOrPut(notice.id) { AtomicInteger(0) }.incrementAndGet()
        correlationIdSeenFor[notice.id] = correlationId
        return outcomeFor(notice)
    }
}

internal class FakeCapacityPort(
    val result: CapacitySnapshot,
) : CapacityPort {
    var callCount = 0

    override fun snapshot(): CapacitySnapshot {
        callCount += 1
        return result
    }
}

/**
 * [outcome] 은 **고를 수 있다**(M6/6F-10) — `reach` 가 port 반환값을 버리지 않는지 재려면
 * `Failed` 를 돌려주는 fake 가 필요하다. 기본값은 `Requested` 라 기존 test 는 무변경이다.
 */
internal class FakeNotificationRequestPort(
    private val outcome: NotificationRequestOutcome = NotificationRequestOutcome.Requested,
) : NotificationRequestPort {
    val requested = mutableListOf<NotificationRequest>()

    override fun request(notification: NotificationRequest): NotificationRequestOutcome {
        requested += notification
        return outcome
    }
}

internal class SequentialCorrelationIdFactory : CorrelationIdFactory {
    private var counter = 0

    override fun newId(): CorrelationId {
        counter += 1
        return CorrelationId("corr-$counter")
    }
}

/**
 * 항상 확정 BidNow를 내는 ML 분석 — priority가 bidNowThreshold(0.7) 이상. `evidence`는
 * (D-4D4-2) — 이 fixture는 예측 자체를 재지 않는 test가 쓰므로 `NotPredicted`
 * 고정값을 싣는다(예측 경로 test는 `OpportunityAnalysisFixtures.predicted()`를 쓴다).
 */
internal fun bidNowAnalysis(): MlAnalysisOutcome =
    MlAnalysisOutcome.Analyzed(
        priorityScore = UnitScore(BigDecimal("0.9")),
        probabilityScore = null,
        matchedScore = null,
        evidence = PredictionEvidence.NotPredicted(MlUnavailableReason.ScoreNotProvided),
        floorExclusion = null,
    )

/** (scope.md ①) — ML 미가용 값(기본 사유 `ScoreNotProvided`, 항상-미가용 배선 관례). */
internal fun unavailableAnalysis(
    reason: MlUnavailableReason = MlUnavailableReason.ScoreNotProvided,
): MlAnalysisOutcome = MlAnalysisOutcome.Unavailable(reason)

/**
 * [EvaluateCandidatesUseCase]의 `judge` 위임을 감싸 호출 횟수를 센다
 * — `VerdictLadder`는 `object`라 fake로 대체할 수 없어 얇은 위임 뒤에서 센다.
 */
internal class CountingJudge {
    val callCountFor = mutableMapOf<NoticeId, AtomicInteger>()

    fun wrap(
        notice: Notice,
        delegate: (LadderInput, Resolution.Resolved<VerdictLadderPolicyData>) -> Verdict,
    ): (LadderInput, Resolution.Resolved<VerdictLadderPolicyData>) -> Verdict =
        { input, policy ->
            callCountFor.getOrPut(notice.id) { AtomicInteger(0) }.incrementAndGet()
            delegate(input, policy)
        }
}

internal fun useCase(
    strategyRepository: FakeStrategyRepository,
    candidateSource: FakeCandidateSource,
    watchSubjects: FakeWatchSubjectPort = FakeWatchSubjectPort(),
    licenseGate: FakeLicenseGatePort = FakeLicenseGatePort(),
    mlAnalysis: FakeMlAnalysisPort,
    capacity: FakeCapacityPort = FakeCapacityPort(CapacitySnapshot(currentActiveBids = 0, maxActiveBids = 10)),
    notifications: FakeNotificationRequestPort = FakeNotificationRequestPort(),
    correlationIds: SequentialCorrelationIdFactory = SequentialCorrelationIdFactory(),
    analysisBudget: Int? = null,
    account: AccountId = TEST_ACCOUNT,
    judge: (LadderInput, Resolution.Resolved<VerdictLadderPolicyData>) -> Verdict = VerdictLadder::judge,
): EvaluateCandidatesUseCase =
    EvaluateCandidatesUseCase(
        account = account,
        strategies = strategyRepository,
        candidateSource = candidateSource,
        watchSubjects = watchSubjects,
        licenseGate = licenseGate,
        mlAnalysis = mlAnalysis,
        capacity = capacity,
        notifications = notifications,
        correlationIds = correlationIds,
        clock = FixedClock(),
        analysisBudget = analysisBudget,
        judge = judge,
    )

/**
 * 거르기의 **꼴** — 갈래 이름과, `Narrowed` 면 절마다 (정렬한 낱말, 정렬한 칸). 유도는 매번 **새
 * 값**을 짓고 `CandidatePrefilter` 는 data class 가 **아니므로**(생성자 폐쇄가 이 slice 의 요점이고
 * `copy()` 가 생기면 그 폐쇄가 폐쇄가 아니다) 인스턴스로 비교할 수 없다. 그래서 값으로 비교할 수
 * 있는 문면을 만든다.
 */
internal fun CandidatePrefilter?.shapeOf(): String =
    when (this) {
        null -> {
            "(없음)"
        }

        is CandidatePrefilter.FullScan -> {
            "FullScan"
        }

        is CandidatePrefilter.AdmitsNothing -> {
            "AdmitsNothing"
        }

        is CandidatePrefilter.Narrowed -> {
            "Narrowed" +
                clauses.joinToString(prefix = "[", postfix = "]") { clause ->
                    clause.terms.sorted().toString() + clause.sources.sorted().toString()
                }
        }
    }
