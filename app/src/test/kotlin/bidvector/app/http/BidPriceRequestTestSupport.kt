package bidvector.app.http

import bidvector.adapters.evaluation.NoticeWatchSubjectPort
import bidvector.app.wiring.BidPriceRequestFactory
import bidvector.app.wiring.BidPriceRequestOutcome
import bidvector.app.wiring.BidPriceRequestRun
import bidvector.decision.MlUnavailableReason
import bidvector.procurement.Notice
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.NoticeTitle
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.ResolvedBaseAmount
import bidvector.procurement.SourceEndpoint
import bidvector.qualification.LicenseJudgement
import bidvector.qualification.LicenseName
import bidvector.qualification.LicenseVerdict
import bidvector.qualification.RequirementGroupId
import bidvector.qualification.RequirementSourceField
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.Currency
import bidvector.sharedkernel.EffectiveFrom
import bidvector.sharedkernel.FloorRate
import bidvector.sharedkernel.FloorRateOrigin
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.PolicyVersion
import bidvector.sharedkernel.Provenance
import bidvector.sharedkernel.Rate
import bidvector.sharedkernel.Resolution
import bidvector.sharedkernel.VatTreatment
import bidvector.strategy.OperatorStrategy
import bidvector.strategy.STRATEGY_POLICY
import bidvector.strategy.StrategyDraft
import bidvector.strategy.StrategyPolicyData
import bidvector.strategy.StrategyRevision
import bidvector.strategy.StrategyValidation
import bidvector.strategy.validate
import bidvector.workflow.evaluation.LicenseJudgementPort
import bidvector.workflow.evaluation.MlAnalysisOutcome
import bidvector.workflow.evaluation.MlAnalysisPort
import bidvector.workflow.evaluation.NoticeByIdPort
import bidvector.workflow.evaluation.NoticeEdition
import bidvector.workflow.evaluation.WatchSubjectOutcome
import bidvector.workflow.evaluation.WatchSubjectPort
import bidvector.workflow.event.CorrelationId
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong

/** 7C ② test 가 공유하는 fixture·이중체. `@Test` 가 없어 게이트 등록부의 대상이 아니다. */
val BID_PRICE_TEST_DEADLINE: Instant = Instant.parse("2026-12-01T00:00:00Z")

fun bidPriceNoticeId(
    number: String = "BP-1",
    round: String = "000",
): NoticeId = NoticeId(NoticeNumber.of(number), NoticeRound.of(round))

/**
 * 공고 fixture — `Notice` 를 직접 짓지 않는다(유일한 공개 생성 경로 `collected` 를 지난다).
 * [floorRateFraction] 과 [floorRateOrigin] 을 따로 받는 이유는 **게시값 출처와 법정 표 출처를
 * 같은 자리에 넣어 볼 수 있어야** 하기 때문이다(근거 칸이 출처를 가르는지 재는 test).
 */
fun bidPriceNotice(
    id: NoticeId = bidPriceNoticeId(),
    baseAmountWon: Long? = 1_500L,
    floorRate: FloorRate? = null,
    deadlineAt: Instant? = BID_PRICE_TEST_DEADLINE,
    /** 공고명 — 감시 키워드 축이 이 값을 본다(기본 `null` 이면 그 축은 공허하다). */
    title: String? = null,
): Notice =
    Notice.collected(
        NoticeCollected(
            id = id,
            title = title?.let(NoticeTitle::of),
            businessCategory = null,
            baseAmount =
                baseAmountWon?.let {
                    ResolvedBaseAmount.Direct.of(
                        it,
                        Currency.KRW,
                        VatTreatment.INCLUSIVE,
                        Provenance.Published(id.round),
                    )
                },
            estimatedAmount = null,
            allocatedBudget = null,
            floorRate = floorRate,
            deadlineAt = deadlineAt,
            openingScheduledAt = null,
            raw =
                RawNoticeObservation.of(
                    mapOf(
                        RawKey("bidNtceNo") to id.number.value,
                        RawKey("bidNtceOrd") to id.round.value,
                    ),
                    SourceEndpoint.NOTICE_LIST,
                    Instant.parse("2026-10-23T00:00:00Z"),
                ),
        ),
    )

fun publishedFloorRate(
    fraction: String = "0.87745",
    round: NoticeRound = NoticeRound.of("000"),
): FloorRate = FloorRate(Rate.ofFraction(BigDecimal(fraction)), FloorRateOrigin.NoticeValue(round))

fun statutoryFloorRate(fraction: String = "0.87745"): FloorRate =
    FloorRate(
        Rate.ofFraction(BigDecimal(fraction)),
        FloorRateOrigin.StatutoryTable(EffectiveFrom.On(LocalDate.parse("2026-01-01"))),
    )

val BID_PRICE_TEST_POLICY_VERSION: PolicyVersion =
    PolicyVersion(EffectiveFrom.On(LocalDate.parse("2026-08-26")), "test-license-policy")

/**
 * 자격 판정 봉투 fixture. `missingByGroup` 을 직접 받는 이유는 **그룹 둘 이상일 때 미보유 면허를
 * 접지 않는다**는 성질을 재야 하기 때문이다.
 */
fun licenseJudgementFixture(
    verdict: LicenseVerdict = LicenseVerdict.Eligible(setOf(RequirementGroupId.Ungrouped)),
    requiredLicenses: List<LicenseName>? = listOf(LicenseName("토목공사업")),
    missingByGroup: Map<RequirementGroupId, Set<LicenseName>> = emptyMap(),
    unparsableRowCount: Int = 0,
    sourceFields: Set<RequirementSourceField> = setOf(RequirementSourceField.LcnsLmtNm),
): LicenseJudgement =
    LicenseJudgement(
        verdict = verdict,
        requiredLicenses = requiredLicenses,
        missingByGroup = missingByGroup,
        unparsableRowCount = unparsableRowCount,
        requirementSourceFields = sourceFields,
        policyVersion = BID_PRICE_TEST_POLICY_VERSION,
    )

/**
 * 전략 fixture — `OperatorStrategy` 를 직접 짓지 않고 [validate] 를 지난다.
 * [maxActiveBids] 가 `null` 이면 평가가 fail-closed 로 거부되는 전략이고,
 * [candidateLimit] 은 전건 스캔의 분석 예산이다(단건 경로에는 적용되지 않는다).
 */
fun bidPriceStrategy(
    maxActiveBids: Int? = 10,
    candidateLimit: Int? = null,
    /** 제외 키워드 — 기본값은 **통과하는** 규칙이고, 거절 갈래를 재는 test 가 공고명에 든 낱말을 준다. */
    excludeKeywordTerms: List<String> = listOf("이-문구는-공고에-없다"),
): OperatorStrategy {
    val policy = STRATEGY_POLICY.resolve(LocalDate.now()) as Resolution.Resolved<StrategyPolicyData>
    val draft =
        StrategyDraft(
            // 감시 규칙은 **비어 있지 않고 통과해야** 한다. `focusCategories` 를 쓰면 fixture 공고의
            // 업무 분류가 비어 있어 거절되고(그러면 ML 단계에 영원히 닿지 않는다), 규칙을 아예 비우면
            // `NoGate` 로 떨어진다 — 둘 다 통과가 아니다. 공고에 나타날 수 없는 제외 키워드 하나만
            // 채우면 규칙이 서면서 그 축은 항상 통과한다(실 DB E2E 가 쓰는 것과 같은 기법).
            excludeKeywordTerms = excludeKeywordTerms,
            // 사다리 임계가 없으면 `ThresholdConfiguration` 에서 멈춘다 — 역시 ML 에 닿지 않는다.
            bidNowThreshold = java.math.BigDecimal("0.80"),
            reviewThreshold = java.math.BigDecimal("0.50"),
            maxActiveBids = maxActiveBids,
            candidateLimit = candidateLimit,
        )
    return when (val result = validate(draft, StrategyRevision(1), policy)) {
        is StrategyValidation.Valid -> result.strategy
        is StrategyValidation.Invalid -> error("test fixture 가 유효하지 않다: ${result.violations}")
    }
}

/**
 * 공고를 식별자로 내는 이중체 — 호출 계수를 센다(요청당 상한 측정).
 *
 * 판 번호는 **공고마다 다른 수**를 낸다(vr r1 F-7) — 전부 같은 수로 두면 「얼린 판 == 읽은 판」이
 * 상수 하나로 성립해 그 이음매가 끊겨도 초록이다. 등재 순서로 **2 부터** 올린다(1 은 「어딘가의
 * 기본값을 그대로 썼다」와 구별되지 않는다).
 */
class FakeNoticeByIdPort(
    private val notices: Map<NoticeId, Notice> = emptyMap(),
) : NoticeByIdPort {
    private val editions: Map<NoticeId, NoticeEdition> =
        notices.entries.mapIndexed { index, entry -> entry.key to NoticeEdition(entry.value, index + 2L) }.toMap()

    var callCount: Int = 0
        private set

    override fun find(id: NoticeId): NoticeEdition? {
        callCount += 1
        return editions[id]
    }
}

/**
 * Spring 조립용 이중체 — test 가 공고를 밀어 넣는다(`TestStrategyRepository` 관례).
 * 기본값이 `null` 이라 아무것도 설정하지 않은 test(401 전수·계약 순회 등)에서는 404 다.
 */
class MutableNoticeByIdPort : NoticeByIdPort {
    @Volatile
    var notice: Notice? = null

    /** 판 번호도 움직일 수 있다 — 기본값은 1 이 아니라 **3** 이다(상수 1 은 기본값과 구별되지 않는다). */
    @Volatile
    var revisionNumber: Long = 3L

    override fun find(id: NoticeId): NoticeEdition? =
        notice?.takeIf { it.id == id }?.let { NoticeEdition(it, revisionNumber) }
}

/** 같은 목적의 자격 판정 이중체 — 기본값은 통과 판정이다. */
class MutableLicenseJudgementPort : LicenseJudgementPort {
    @Volatile
    var judgement: LicenseJudgement = licenseJudgementFixture()

    override fun judgementFor(
        account: AccountId,
        notice: Notice,
    ): LicenseJudgement = judgement
}

/** 자격 판정 봉투를 내는 이중체 — **요청당 한 번만 불려야 한다**는 성질을 이 계수가 잰다. */
class FakeLicenseJudgementPort(
    private val judgement: LicenseJudgement = licenseJudgementFixture(),
) : LicenseJudgementPort {
    var callCount: Int = 0
        private set

    override fun judgementFor(
        account: AccountId,
        notice: Notice,
    ): LicenseJudgement {
        callCount += 1
        return judgement
    }
}

/** 감시 입력 조립 이중체 — 실 production 매퍼를 감싸 계수만 더한다(거동을 바꾸지 않는다). */
class CountingWatchSubjectPort(
    private val delegate: WatchSubjectPort,
) : WatchSubjectPort {
    var callCount: Int = 0
        private set

    override fun subjectFor(notice: Notice): WatchSubjectOutcome {
        callCount += 1
        return delegate.subjectFor(notice)
    }
}

/** ML 이중체 — 결과를 고정하고 계수를 센다. */
class CountingMlAnalysisPort(
    private val outcome: MlAnalysisOutcome,
) : MlAnalysisPort {
    var callCount: Int = 0
        private set

    override suspend fun analyze(
        account: AccountId,
        notice: Notice,
        correlationId: CorrelationId,
    ): MlAnalysisOutcome {
        callCount += 1
        return outcome
    }
}

/**
 * 응답이 **wire 에 내는 필드 이름 전부** — 최상위 + 펴지는 묶음 여섯의 선언 필드를 모은다.
 * 중복은 지우지 않는다(「키 충돌 0」 단언이 그 중복을 본다).
 *
 * 리플렉션으로 모으는 이유: 이름 목록을 test 가 손으로 복제하면 필드를 더해도 초록이다.
 */
fun bidPriceResponseFieldNames(): List<String> {
    val groups =
        listOf(
            EvaluationDetailFields::class.java,
            NotificationFields::class.java,
            QualificationFields::class.java,
            BaseAmountFields::class.java,
            FloorRateFields::class.java,
            PriceAxesFields::class.java,
            SnapshotFields::class.java,
        )
    val unwrapped = groups.flatMap { type -> type.declaredFields.map { it.name } }
    val topLevel =
        BidPriceRequestResponse::class.java.declaredFields
            .map { it.name }
            .filterNot { it in BID_PRICE_GROUP_PROPERTY_NAMES }
    return topLevel + unwrapped
}

/**
 * 펴지는 묶음 프로퍼티의 이름 — 이 이름들은 **wire 에 나타나지 않는다**(펴진다).
 *
 * M17/17D 가 `snapshot` 을 더했다. 빠뜨리면 「묶음 이름이 본문에 없다」 등식이 그 이름을 **기대
 * 쪽에만** 담아 붉는다 — 그 자리가 이 목록의 존재 이유다(묶음이 늘 때 알려 준다).
 */
val BID_PRICE_GROUP_PROPERTY_NAMES: Set<String> =
    setOf("evaluation", "notification", "qualification", "baseAmount", "floorRate", "priceAxes", "snapshot")

/**
 * 평가 팩토리를 **한 자리에서** 조립한다 — 포트 아홉을 test 마다 적으면 포트가 하나 늘 때 모든
 * 자리를 고쳐야 하고, 고치지 않은 자리는 **옛 조립으로 초록**이다(그 자리는 새 포트가 하는 일을
 * 영영 보지 않는다).
 *
 * 기본값은 「이 축을 재지 않는다」는 뜻이다. 계수 이중체를 끼우는 test 는 그 자리만 바꿔 넣는다.
 */
fun bidPriceRequestFactory(
    notices: NoticeByIdPort,
    licenseJudgements: LicenseJudgementPort,
    clock: FixedClock,
    strategy: OperatorStrategy = bidPriceStrategy(),
    watchSubjects: WatchSubjectPort = NoticeWatchSubjectPort(),
    mlAnalysis: MlAnalysisPort = CountingMlAnalysisPort(UNAVAILABLE_ML_ANALYSIS),
    evaluationSnapshots: InMemoryEvaluationSnapshotStore = InMemoryEvaluationSnapshotStore(),
): BidPriceRequestFactory =
    BidPriceRequestFactory(
        notices = notices,
        strategyRepository = TestStrategyRepository(strategy),
        licenseJudgements = licenseJudgements,
        watchSubjects = watchSubjects,
        mlAnalysis = mlAnalysis,
        correlationIds = SequentialCorrelationIdFactory(),
        clock = clock,
        notificationInbox = InMemoryNotificationInbox(),
        evaluationSnapshots = evaluationSnapshots,
    )

/** 「점수를 주지 않았다」 — ML 축을 재지 않는 test 들의 기본 결과다. */
val UNAVAILABLE_ML_ANALYSIS: MlAnalysisOutcome =
    MlAnalysisOutcome.Unavailable(MlUnavailableReason.ScoreNotProvided)

/**
 * 공고 하나 · 판정 하나로 **준비된 실행**까지 간다 — 위 조립의 가장 흔한 쓰임이다.
 *
 * 준비되지 않은 갈래는 이 입력으로 생길 수 없다(공고가 있고 전략이 유효하다) — 그 갈래를 재는
 * test 는 `forRequest` 를 직접 부른다.
 */
fun preparedBidPriceRun(
    notice: Notice,
    judgement: LicenseJudgement,
    clock: FixedClock,
    account: AccountId,
    currentActiveBids: Int = 0,
    ml: MlAnalysisOutcome = UNAVAILABLE_ML_ANALYSIS,
    snapshots: InMemoryEvaluationSnapshotStore = InMemoryEvaluationSnapshotStore(),
    strategy: OperatorStrategy = bidPriceStrategy(),
): BidPriceRequestRun {
    val outcome =
        bidPriceRequestFactory(
            notices = FakeNoticeByIdPort(mapOf(notice.id to notice)),
            licenseJudgements = FakeLicenseJudgementPort(judgement),
            clock = clock,
            strategy = strategy,
            mlAnalysis = CountingMlAnalysisPort(ml),
            evaluationSnapshots = snapshots,
        ).forRequest(account, notice.id, currentActiveBids)
    return (outcome as BidPriceRequestOutcome.Prepared).run
}

/**
 * 평가 요청 키 — **호출마다 다른 값**이다(codex r3 R3). 같은 키는 재시도로 읽혀 평가가 돌지
 * 않으므로, 두 평가를 재는 test 가 키를 공유하면 둘째 단언이 첫 결과를 보게 된다.
 *
 * UUID 를 **만들지 않고 꼴만 맞춘다** — 난수를 쓰면 실패 재현이 실행마다 달라진다. 변종 4 ·
 * 변형 비트를 고정한 뒤 수를 세는 꼴이고, `EvaluationRequestKey` 의 정규식을 지난다.
 */
private val evaluationRequestKeySequence = AtomicLong()

fun nextEvaluationRequestKey(): String {
    val serial = evaluationRequestKeySequence.incrementAndGet()
    return "00000000-0000-4000-8000-" + serial.toString().padStart(12, '0')
}
