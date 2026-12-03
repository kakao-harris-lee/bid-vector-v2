package bidvector.workflow.evaluation

import bidvector.decision.MlUnavailableReason
import bidvector.decision.ReviewReason
import bidvector.decision.UnitScore
import bidvector.decision.Verdict
import bidvector.procurement.Notice
import bidvector.procurement.NoticeStatus
import bidvector.qualification.LicenseVerdict
import bidvector.qualification.RequirementGroupId
import bidvector.strategy.OperatorStrategy
import bidvector.strategy.StrategyDraft
import bidvector.strategy.WatchRuleId
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/**
 * `EvaluateCandidatesUseCase`의 판정 경로(D-2·D-3~D-8·D-9·D-11·D-12) — 「판정에
 * 이르렀다」·「이르지 못했다」가 값으로 갈리는지, 기존 축(1E·1C·3A)을 그대로 싣는지를
 * 잰다. 후보 단위 격리·호출 횟수 불변식은 `EvaluateCandidatesUseCaseIsolationTest`
 * (파일 크기 한도, v2-지침서 §5).
 */
class EvaluateCandidatesUseCaseTest {
    /**
     * 공고 하나를 실 use case 로 돌린 결과.
     *
     * 이 조립(`FakeStrategyRepository` + 공고 하나 + `bidNowAnalysis`)을 네 test 가 축어로 적고
     * 있었고, 그 사본 둘이 **중복 래칫**(`tools/duplication-ratchet.py` 의 Kotlin test CPD 축)에
     * 세어졌다. 17B 가 port 시그니처를 바꿔 호출마다 `.evaluations` 두 토큰이 늘자 그 가운데 하나가
     * CPD 의 50 토큰 문턱을 넘어 수가 **38 → 39** 가 됐다 — 한도를 올리는 대신 뽑아낸다.
     */
    private fun evaluateOne(
        strategy: OperatorStrategy,
        notice: Notice,
        watchSubjects: FakeWatchSubjectPort = FakeWatchSubjectPort(),
        notifications: FakeNotificationRequestPort = FakeNotificationRequestPort(),
    ): List<CandidateEvaluation> =
        runBlocking {
            useCase(
                strategyRepository = FakeStrategyRepository(strategy),
                candidateSource = FakeCandidateSource(listOf(notice)),
                watchSubjects = watchSubjects,
                mlAnalysis = FakeMlAnalysisPort { bidNowAnalysis() },
                notifications = notifications,
            ).evaluate().evaluations
        }

    // 결정 1 — 판정에 이른 것과 못 이른 것이 값으로 갈린다. BidNow 확정 시 알림 요청도 낳는다.
    @Test
    fun `판정에 이르면 Reached 로 남고 BidNow 면 알림 요청을 낳는다`() {
        val notice = testNotice()
        val notifications = FakeNotificationRequestPort()

        val results = evaluateOne(testStrategy(), notice, notifications = notifications)

        results.size shouldBe 1
        val reached = results.single().shouldBeInstanceOf<CandidateEvaluation.Reached>()
        reached.verdict.shouldBeInstanceOf<Verdict.BidNow>()
        reached.noticeId shouldBe notice.id
        notifications.requested.size shouldBe 1
        notifications.requested.single().noticeId shouldBe notice.id
    }

    // legacy 실패 형태 ④ 뒤집기 — correlationId가 필수고 판정·알림 요청에 같은 값이 실린다.
    @Test
    fun `correlationId 는 필수 필드이고 판정과 알림 요청에 같은 값이 실린다`() {
        val notice = testNotice()
        val notifications = FakeNotificationRequestPort()

        val results = evaluateOne(testStrategy(), notice, notifications = notifications)

        val reached = results.single() as CandidateEvaluation.Reached
        notifications.requested.single().correlationId shouldBe reached.correlationId
    }

    // D-2 — 공고가 입찰 가능 상태가 아니면(마감 지남) NotReached(NoticeLifecycle).
    @Test
    fun `마감 지난 공고는 NoticeLifecycle 에서 멈춘다`() {
        val notice = testNotice(status = NoticeStatus.Closed, deadlineAt = NOW.minusSeconds(60))
        val useCase =
            useCase(
                strategyRepository = FakeStrategyRepository(testStrategy()),
                candidateSource = FakeCandidateSource(listOf(notice)),
                mlAnalysis = FakeMlAnalysisPort { bidNowAnalysis() },
            )

        val result = runBlocking { useCase.evaluate().evaluations }.single() as CandidateEvaluation.NotReached

        result.stage shouldBe EvaluationStage.NoticeLifecycle
        result.reason.shouldBeInstanceOf<EvaluationDropReason.NoticeNotBiddable>()
    }

    // D-1 — 감시 규칙 미설정은 이제 통과가 아니다.
    // legacy는 이 상태에서 스캔 자체를 하지 않았다 — 결과(후보 0)는
    // legacy와 같고, 탈락이 값으로 남는다는 것만 다르다.
    @Test
    fun `감시 규칙이 미설정이면 WatchGate 에서 멈추고 NoGate 를 그대로 싣는다`() {
        val notice = testNotice()
        val unconfigured =
            testStrategy(StrategyDraft(bidNowThreshold = BigDecimal("0.7"), reviewThreshold = BigDecimal("0.45")))

        val result =
            evaluateOne(
                unconfigured,
                notice,
                watchSubjects = FakeWatchSubjectPort { WatchSubjectOutcome.Found(EMPTY_SUBJECT) },
            ).single() as CandidateEvaluation.NotReached

        result.stage shouldBe EvaluationStage.WatchGate
        val reason = result.reason.shouldBeInstanceOf<EvaluationDropReason.WatchGateNotConfigured>()
        reason.noGate shouldBe bidvector.strategy.WatchVerdict.NoGate
    }

    // D-3~D-8 — 감시 필드 거절은 WatchVerdict.Rejected 를 그대로 싣는다(복제하지 않는다).
    @Test
    fun `감시 필드가 거절하면 WatchVerdict Rejected 를 그대로 싣는다`() {
        val notice = testNotice()
        val watchSubjects = FakeWatchSubjectPort { WatchSubjectOutcome.Found(EMPTY_SUBJECT) }
        val strategyWithFocus =
            testStrategy(
                StrategyDraft(
                    focusCategories = listOf("A001"),
                    bidNowThreshold = BigDecimal("0.7"),
                    reviewThreshold = BigDecimal("0.45"),
                ),
            )
        val result =
            evaluateOne(strategyWithFocus, notice, watchSubjects = watchSubjects)
                .single() as CandidateEvaluation.NotReached

        result.stage shouldBe EvaluationStage.WatchGate
        val reason = result.reason.shouldBeInstanceOf<EvaluationDropReason.WatchGateRejected>()
        reason.rejected.failed shouldBe setOf(WatchRuleId.FocusCategory)
    }

    // D-9 — 면허 미달은 LicenseVerdict.Ineligible 을 그대로 싣는다.
    @Test
    fun `면허가 미달이면 LicenseVerdict Ineligible 을 그대로 싣는다`() {
        val notice = testNotice()
        val ineligible = LicenseVerdict.Ineligible(mapOf(RequirementGroupId.Ungrouped to emptySet()))
        val useCase =
            useCase(
                strategyRepository = FakeStrategyRepository(testStrategy()),
                candidateSource = FakeCandidateSource(listOf(notice)),
                licenseGate = FakeLicenseGatePort { ineligible },
                mlAnalysis = FakeMlAnalysisPort { bidNowAnalysis() },
            )

        val result = runBlocking { useCase.evaluate().evaluations }.single() as CandidateEvaluation.NotReached

        result.stage shouldBe EvaluationStage.LicenseGate
        (result.reason as EvaluationDropReason.LicenseIneligible).verdict shouldBe ineligible
    }

    // 신설 — 임계 미설정 전략은 사다리를 돌릴 입력이 없다(감시 게이트는 통과시켜 이
    // 단계 자체를 재도록 focusCategories 를 둔다 — NoGate 는
    // 통과가 아니라서, 감시까지 미설정이면 그 자리에서 먼저 멈춘다).
    @Test
    fun `사다리 임계가 미설정이면 ThresholdConfiguration 에서 멈춘다`() {
        val notice = testNotice()
        val unconfigured = testStrategy(StrategyDraft(focusCategories = listOf(DEFAULT_FOCUS_CATEGORY)))
        val useCase =
            useCase(
                strategyRepository = FakeStrategyRepository(unconfigured),
                candidateSource = FakeCandidateSource(listOf(notice)),
                mlAnalysis = FakeMlAnalysisPort { bidNowAnalysis() },
            )

        val result = runBlocking { useCase.evaluate().evaluations }.single() as CandidateEvaluation.NotReached

        result.stage shouldBe EvaluationStage.ThresholdConfiguration
        result.reason shouldBe EvaluationDropReason.ActionThresholdsNotConfigured
    }

    // D-11 — 유사도 projection 미준비는 ML 부재와 다른 신호다.
    @Test
    fun `유사도 projection 미준비는 MlAvailability 에서 멈춘다`() {
        val notice = testNotice()
        val useCase =
            useCase(
                strategyRepository = FakeStrategyRepository(testStrategy()),
                candidateSource = FakeCandidateSource(listOf(notice)),
                mlAnalysis = FakeMlAnalysisPort { MlAnalysisOutcome.SimilarityProjectionNotReady },
            )

        val result = runBlocking { useCase.evaluate().evaluations }.single() as CandidateEvaluation.NotReached

        result.stage shouldBe EvaluationStage.MlAvailability
        result.reason shouldBe EvaluationDropReason.SimilarityProjectionNotReady
    }

    // D-12/D-13 — 적합도·확률 점수가 운영자 최소치 미만이면 사다리 전에 멈춘다.
    @Test
    fun `적합도가 운영자 최소치 미만이면 ScoreThreshold 에서 멈춘다`() {
        val notice = testNotice()
        val strategyWithMinMatch =
            testStrategy(
                StrategyDraft(
                    focusCategories = listOf(DEFAULT_FOCUS_CATEGORY),
                    bidNowThreshold = BigDecimal("0.7"),
                    reviewThreshold = BigDecimal("0.45"),
                    minimumMatchScore = BigDecimal("0.5"),
                ),
            )
        val useCase =
            useCase(
                strategyRepository = FakeStrategyRepository(strategyWithMinMatch),
                candidateSource = FakeCandidateSource(listOf(notice)),
                mlAnalysis =
                    FakeMlAnalysisPort {
                        MlAnalysisOutcome.Analyzed(
                            priorityScore = UnitScore(BigDecimal("0.9")),
                            probabilityScore = null,
                            matchedScore = UnitScore(BigDecimal("0.2")),
                            evidence = PredictionEvidence.NotPredicted(MlUnavailableReason.ScoreNotProvided),
                            floorExclusion = null,
                        )
                    },
            )

        val result = runBlocking { useCase.evaluate().evaluations }.single() as CandidateEvaluation.NotReached

        result.stage shouldBe EvaluationStage.ScoreThreshold
        val reason = result.reason.shouldBeInstanceOf<EvaluationDropReason.BelowMinimumMatchScore>()
        reason.threshold shouldBe BigDecimal("0.5")
        reason.actual shouldBe BigDecimal("0.2")
    }

    // LadderInput 조립(용량 불변식 require 포함)은 scoreThresholdDrop
    // 판정 **뒤**에만 일어나야 한다. 음수 CapacitySnapshot(현재 CapacityPort 실 구현이 없어
    // 구조적으로 막히지 않는 값)에서도 최소치 미달 후보는 예외 없이 드롭돼야 한다 — 조립이
    // 드롭보다 앞서면 LadderInput.init의 require(currentActiveBids >= 0)이 이 후보에서 먼저
    // 터진다(드롭되지 않았어야 할 이유가 없는데도).
    @Test
    fun `최소치 미달이면 용량 스냅샷이 음수여도 예외 없이 ScoreThreshold 에서 멈춘다`() {
        val notice = testNotice()
        val strategyWithMinMatch =
            testStrategy(
                StrategyDraft(
                    focusCategories = listOf(DEFAULT_FOCUS_CATEGORY),
                    bidNowThreshold = BigDecimal("0.7"),
                    reviewThreshold = BigDecimal("0.45"),
                    minimumMatchScore = BigDecimal("0.5"),
                ),
            )
        val useCase =
            useCase(
                strategyRepository = FakeStrategyRepository(strategyWithMinMatch),
                candidateSource = FakeCandidateSource(listOf(notice)),
                mlAnalysis =
                    FakeMlAnalysisPort {
                        MlAnalysisOutcome.Analyzed(
                            priorityScore = UnitScore(BigDecimal("0.9")),
                            probabilityScore = null,
                            matchedScore = UnitScore(BigDecimal("0.2")),
                            evidence = PredictionEvidence.NotPredicted(MlUnavailableReason.ScoreNotProvided),
                            floorExclusion = null,
                        )
                    },
                capacity = FakeCapacityPort(CapacitySnapshot(currentActiveBids = -1, maxActiveBids = 10)),
            )

        val result = runBlocking { useCase.evaluate().evaluations }.single() as CandidateEvaluation.NotReached

        result.stage shouldBe EvaluationStage.ScoreThreshold
    }

    // scope.md ③, 설계 검토 (4) 우회 1·3 — Unavailable 은 scoreThresholdDrop 을
    // 거치지 않고 reach 로 직행한다(최소치가 설정돼 있어도 무관), 알림은 0건이다.
    @Test
    fun `ML 미가용이면 최소치 설정과 무관하게 Reached(Review(MlUnavailable)) 로 남고 알림은 0건이다`() {
        val notice = testNotice()
        val notifications = FakeNotificationRequestPort()
        val strategyWithMinimums =
            testStrategy(
                StrategyDraft(
                    focusCategories = listOf(DEFAULT_FOCUS_CATEGORY),
                    bidNowThreshold = BigDecimal("0.7"),
                    reviewThreshold = BigDecimal("0.45"),
                    minimumMatchScore = BigDecimal("0.5"),
                    minimumProbabilityScore = BigDecimal("0.5"),
                ),
            )
        val useCase =
            useCase(
                strategyRepository = FakeStrategyRepository(strategyWithMinimums),
                candidateSource = FakeCandidateSource(listOf(notice)),
                mlAnalysis = FakeMlAnalysisPort { unavailableAnalysis() },
                notifications = notifications,
            )

        val result = runBlocking { useCase.evaluate().evaluations }.single() as CandidateEvaluation.Reached

        val verdict = result.verdict.shouldBeInstanceOf<Verdict.Review>()
        verdict.reasons.single().shouldBeInstanceOf<ReviewReason.MlUnavailable>()
        notifications.requested.shouldBeEmpty()
    }

    // 설계 검토 (4) 우회 2 — 어댑터가 실은 사유가 ScoreNotProvided 로 접히지 않고
    // Review(MlUnavailable(reason))에 그대로 실린다.
    @Test
    fun `ML 미가용 사유는 어댑터가 실은 값 그대로 사다리까지 전달된다`() {
        val notice = testNotice()
        val useCase =
            useCase(
                strategyRepository = FakeStrategyRepository(testStrategy()),
                candidateSource = FakeCandidateSource(listOf(notice)),
                mlAnalysis = FakeMlAnalysisPort { unavailableAnalysis(MlUnavailableReason.DeadlineExceeded) },
            )

        val result = runBlocking { useCase.evaluate().evaluations }.single() as CandidateEvaluation.Reached

        val verdict = result.verdict.shouldBeInstanceOf<Verdict.Review>()
        val reason = verdict.reasons.single().shouldBeInstanceOf<ReviewReason.MlUnavailable>()
        reason.reason shouldBe MlUnavailableReason.DeadlineExceeded
    }

    // ---- (scope.md 우회 (2)·(3)) ----

    // 우회 (3) — NotificationRequest.evidence 는 같은 reach 호출의 Analyzed.evidence 그대로다
    // (다른 호출·다른 공고의 근거가 실릴 통로가 없다).
    @Test
    fun `BidNow 알림 요청의 evidence 는 Analyzed evidence 와 같다(우회 3)`() {
        val notice = testNotice()
        val notifications = FakeNotificationRequestPort()
        val evidence = PredictionEvidence.NotPredicted(MlUnavailableReason.CircuitOpen)
        val analyzed =
            MlAnalysisOutcome.Analyzed(
                priorityScore = UnitScore(BigDecimal("0.9")),
                probabilityScore = null,
                matchedScore = null,
                evidence = evidence,
                floorExclusion = null,
            )
        val useCase =
            useCase(
                strategyRepository = FakeStrategyRepository(testStrategy()),
                candidateSource = FakeCandidateSource(listOf(notice)),
                mlAnalysis = FakeMlAnalysisPort { analyzed },
                notifications = notifications,
            )

        runBlocking { useCase.evaluate().evaluations }

        notifications.requested.single().evidence shouldBe evidence
    }

    // 우회 (2) — 근거가 decision(LadderInput·Verdict)에 스며 판정을 바꾸지 않는다. 같은 점수,
    // 다른 evidence 두 번 평가해도 같은 Verdict(사유 내용까지)가 나온다.
    @Test
    fun `같은 점수 다른 evidence 는 같은 Verdict 를 낸다(우회 2)`() {
        val noticeA = testNotice(number = "20260101030")
        val noticeB = testNotice(number = "20260101031")
        val evidenceA = PredictionEvidence.NotPredicted(MlUnavailableReason.CircuitOpen)
        val evidenceB =
            PredictionEvidence.Diagnosed(
                diagnostics = TEST_DIAGNOSTICS,
                release = TEST_RELEASE,
                excludedSamples = mapOf(SampleExclusionReason.BASE_AMOUNT_MISSING to 5),
            )
        val useCase =
            useCase(
                strategyRepository = FakeStrategyRepository(testStrategy()),
                candidateSource = FakeCandidateSource(listOf(noticeA, noticeB)),
                mlAnalysis =
                    FakeMlAnalysisPort { notice ->
                        val evidence = if (notice.id == noticeA.id) evidenceA else evidenceB
                        MlAnalysisOutcome.Analyzed(
                            priorityScore = UnitScore(BigDecimal("0.9")),
                            probabilityScore = null,
                            matchedScore = null,
                            evidence = evidence,
                            floorExclusion = null,
                        )
                    },
            )

        val results = runBlocking { useCase.evaluate().evaluations }

        val verdictA = (results[0] as CandidateEvaluation.Reached).verdict
        val verdictB = (results[1] as CandidateEvaluation.Reached).verdict
        verdictA shouldBe verdictB
    }

    /**
     * **cr M-3 — 거르기가 이 use case 에서 실제로 넘어간다.**
     *
     * 앞 판은 `FakeCandidateSource.lastPrefilter` 를 적어 두기만 하고 **읽는 자리가 저장소에 0** 이었다.
     * 그래서 `evaluate()` 의 `candidateSource.openCandidates(candidatePrefilterFor(strategy))` 를
     * `FullScan()` 으로 바꿔치워도(같은 모듈이라 `internal` 생성자에 닿는다) 전건이 초록이었다 —
     * 이 slice 의 **목적 자체가 조용히 사라지는** 변이이고 종결 조건도 함께 거짓이 된다.
     *
     * 넘긴 값을 **전략에서 유도한 것과 꼴로** 맞댄다. 같은 인스턴스일 수는 없다(유도가 매번 새 값을
     * 짓는다) — 그래서 갈래와 절의 낱말·칸을 비교한다.
     */
    @Test
    fun `cr M-3 — 전략에서 유도한 거르기를 원천에 넘긴다`() {
        val strategy = testStrategy()
        val source = FakeCandidateSource(listOf(testNotice()))

        runBlocking {
            useCase(
                strategyRepository = FakeStrategyRepository(strategy),
                candidateSource = source,
                mlAnalysis = FakeMlAnalysisPort { skipAnalysis() },
            ).evaluate()
        }

        source.lastPrefilter.shapeOf() shouldBe candidatePrefilterFor(strategy).shapeOf()
        // 공허 방지 — 그 전략은 **좁히는** 전략이다(둘 다 `FullScan` 이면 단언이 아무것도 안 잰다).
        source.lastPrefilter.shapeOf().startsWith("Narrowed") shouldBe true
    }

    /**
     * **E-14 정밀화 — 예산을 받은 run 은 좁히지 않는다**(수정 라운드 2 · vr M-a = cr r2 M-1).
     *
     * 좁히기를 끄는 판정이 **예산을 소비하는 이 자리**로 왔다. 그래서 전략에 `candidateLimit` 이
     * 없어도 — 유도만 보면 좁히는 전략이어도 — 예산을 받은 run 은 원천에 전건을 넘긴다. 앞 판은
     * 그 판정을 유도에 두어 「예산과 전략이 같은 읽기에서 온다」는 호출부 관례에 기댔고, verifier 가
     * 바로 이 배선(`candidateLimit` 없음 + 예산 1)으로 좁히기가 켜져 옛 판에서 예산으로 떨어졌던
     * 공고가 판정까지 가는 것을 실 PostgreSQL 에서 실측했다.
     *
     * 위 단언의 음성 대조이기도 하다(「늘 Narrowed」를 재는 것이 아니다). `evaluate()` 의 예산
     * 가지를 걷으면 붉고, 실 원천·실 DB 쪽 같은 축은 `JdbcCandidateBudgetSemanticsTest` 가 잰다.
     */
    @Test
    fun `E-14 예산을 받은 run 은 candidateLimit 이 없어도 전건을 넘긴다`() {
        val strategy = testStrategy(StrategyDraft(focusCategories = listOf(DEFAULT_FOCUS_CATEGORY)))
        val source = FakeCandidateSource(listOf(testNotice()))

        runBlocking {
            useCase(
                strategyRepository = FakeStrategyRepository(strategy),
                candidateSource = source,
                mlAnalysis = FakeMlAnalysisPort { skipAnalysis() },
                analysisBudget = 1,
            ).evaluate()
        }

        source.lastPrefilter.shapeOf() shouldBe "FullScan"
        // 공허 방지 — 유도만 보면 이 전략은 **좁힌다**(예산 가지가 없으면 그 값이 넘어간다).
        candidatePrefilterFor(strategy).shapeOf().startsWith("Narrowed") shouldBe true
    }
}
