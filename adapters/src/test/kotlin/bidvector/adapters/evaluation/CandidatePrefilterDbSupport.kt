package bidvector.adapters.evaluation

import bidvector.adapters.ml.UnavailableMlAnalysis
import bidvector.adapters.persistence.JdbcNoticeRepository
import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.procurement.Agency
import bidvector.procurement.AgencyName
import bidvector.procurement.BusinessCategory
import bidvector.procurement.BusinessDivision
import bidvector.procurement.CategoryCode
import bidvector.procurement.CategoryLabel
import bidvector.procurement.MainConstructionType
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.NoticeTitle
import bidvector.procurement.PersistOutcome
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.ServiceDivision
import bidvector.procurement.SourceEndpoint
import bidvector.qualification.LicenseVerdict
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.NoticeRound
import bidvector.strategy.OperatorStrategy
import bidvector.strategy.StrategyDraft
import bidvector.workflow.evaluation.CandidateEvaluation
import bidvector.workflow.evaluation.CandidateScan
import bidvector.workflow.evaluation.CapacityPort
import bidvector.workflow.evaluation.CapacitySnapshot
import bidvector.workflow.evaluation.CorrelationIdFactory
import bidvector.workflow.evaluation.EvaluateCandidatesUseCase
import bidvector.workflow.evaluation.EvaluationStage
import bidvector.workflow.evaluation.LicenseGatePort
import bidvector.workflow.evaluation.NotificationRequestOutcome
import bidvector.workflow.evaluation.NotificationRequestPort
import bidvector.workflow.evaluation.WatchSubjectPort
import bidvector.workflow.evaluation.candidatePrefilterFor
import bidvector.workflow.event.CorrelationId
import bidvector.workflow.strategy.AppliedStrategy
import bidvector.workflow.strategy.Clock
import bidvector.workflow.strategy.StrategyRepository
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.util.UUID

/**
 * 사전 거르기를 **실 PostgreSQL** 에서 재는 test 들의 공통 하네스(M17/17B 수정 라운드 1).
 *
 * 둘로 나눈 이유는 크기 한도(500 줄)다 — 한 파일에 담으니 594 줄이었다. 나눈 축은 **무엇을 재는가**다:
 * [JdbcCandidatePrefilterEqualityTest] 는 **D-1 함의**(도메인 통과 ⟹ 질의 통과)를,
 * [JdbcCandidateBudgetSemanticsTest] 는 **E-14 분석 예산의 뜻**(판정 거동이 바뀌지 않았는가)을 잰다.
 * 하네스를 복제하지 않고 이 abstract 로 모은다 — 표본 심는 법이 두 벌이 되면 두 test 가 서로 다른
 * 행을 보게 된다. 같은 이유로 생성 탐침 쪽 하네스([PrefilterProbeSupport])도 이 class 를 **상속해**
 * 행 심기를 아래 `insert` 하나에 맡긴다(일괄 정리).
 *
 * 거르기를 test 가 **직접 지을 수 없다**(생성자가 `workflow` 모듈 `internal`) — 그 폐쇄가 이 slice 의
 * 요점이라 여기서도 `candidatePrefilterFor` 한 길로만 들어온다.
 */
abstract class CandidatePrefilterDbSupport : PersistenceTestSupport() {
    protected val now = Instant.parse("2026-12-02T00:00:00Z")
    protected val clock = Clock { now }
    protected val deadline = now.plusSeconds(3_600)
    protected val account = AccountId(1)

    protected fun source(cap: Int = 1_000) = JdbcCandidateSource(dataSource(), clock, cap)

    /** 좁히지 않은 원천 — 도메인 통과 집합의 기준을 내는 자리다. */
    protected fun unnarrowed() = source().openCandidates(candidatePrefilterFor(unnarrowedStrategy())).candidates

    // ── 표본 ───────────────────────────────────────────────────────────────────

    /**
     * 칸마다 하나씩 — 각 공고는 표지(`설계용역`)를 **정확히 한 칸**에만 담는다. 어떤 칸이 거르기에서
     * 빠지면 그 칸의 공고만 사라지므로 어느 칸이 빠졌는지도 드러난다.
     *
     * 뒤의 둘은 **운영 자료로는 잡을 수 없는 회귀**의 표본이다(E-10) — 걸음 1 실측에서 운영 DB 의
     * 해당 행 수가 `0` 이었다. 그래서 fixture 에 심는다.
     *
     * `title` 표본의 공고명이 `설계용역 상수도관` 인 것은 **의도**다. `상수도 설계용역` 로 두면
     * `acrossBoundary` 표본의 **조립 텍스트와 글자까지 같아져**(공고명 하나 vs 공고명+공종) 경계
     * 낱말이 둘 다에 맞고, 그러면 「경계를 넘어야만 맞는 표본」이라는 그 표본의 뜻이 사라진다.
     */
    protected fun seedSamples(): Map<String, NoticeId> =
        mapOf(
            "title" to insert("20260001", title = "설계용역 상수도관"),
            "label" to insert("20260002", category = "0411" to "토목설계용역"),
            "mct" to insert("20260003", mainConstructionType = "설계용역공사업"),
            "division" to insert("20260004", businessDivision = BusinessDivision.CONSTRUCTION),
            "service" to insert("20260005", serviceDivision = "설계용역일반"),
            "demandAgency" to insert("20260006", demandAgency = "설계용역청"),
            "noticeAgency" to insert("20260007", noticeAgency = "설계용역원"),
            // E-10 ① 저장 꼴이 도메인 정규형과 다른 칸 — 아래 KDoc 의 사유로 **직접 SQL** 로 심는다.
            "unnormalizedCode" to insertUnnormalizedCode("20260008", storedCode = "  041A  "),
            // E-10 ② 조립 경계를 넘는 낱말만 맞는 꼴 — 공고명과 공종이 이어진 자리에서만 맞는다.
            "acrossBoundary" to insert("20260009", title = "상수도", category = "0412" to "설계용역"),
            // E-13 업무구분 코드 칸의 **순수 ASCII 가드가 발화하는** 꼴 — 아래 test 가 든다.
            "kelvinCode" to insertUnnormalizedCode("20260010", storedCode = "041\u212A"),
        )

    /**
     * **E-10 ① 의 표본은 출하 경로로 만들 수 없다 — 그래서 직접 SQL 로 심는다.**
     *
     * 쓰기 경로가 이미 정규화한다: `NoticeRow.businessCategoryCode` 는 `CategoryCode.of` 를 지난
     * 값(`normalizeCategoryKey` = 깎기 + 글자 전수 소문자화)이므로 `NoticeCollected` 로는 정규형
     * 밖의 코드를 **저장할 수 없다**. 그런 행이 실제로 있는 자리는 **정규화가 생기기 전에 적힌
     * 행**이고(`OPEN-4B8-CATEGORY-BACKFILL`), 그것은 이 경로로만 재현된다.
     *
     * 이 사실 자체가 측정이다 — 처음에 이 표본을 `insert(category = …)` 로 심었더니 저장 값이
     * `041a` 로 정규화돼 **정확 일치 변이에서도 초록**이었다(그 단언이 공허했다). 걸음 1 실측의
     * `code_not_normalized|0` 도 같은 사실의 다른 얼굴이다.
     *
     * 상태 축을 직접 SQL 로 바꾸는 형제 test(`JdbcCandidateSourceTest.setStatus`)와 같은 꼴이고,
     * 신선도 가드(V2) 때문에 **새 관측 키**를 함께 준다.
     */
    protected fun insertUnnormalizedCode(
        number: String,
        storedCode: String,
    ): NoticeId {
        val id = insert(number, category = "placeholder" to null)
        val freshKey =
            appendRawObservation(
                RawNoticeObservation.of(
                    mapOf(RawKey("bidNtceNo") to id.number.value, RawKey("bidNtceOrd") to id.round.value),
                    SourceEndpoint.NOTICE_LIST,
                    now.plusSeconds(1),
                ),
            )
        dataSource().connection.use { connection ->
            connection
                .prepareStatement(
                    "UPDATE notice SET business_category_code = ?, observation_key = ? " +
                        "WHERE notice_number = ? AND notice_round = ?",
                ).use { statement ->
                    statement.setString(1, storedCode)
                    statement.setString(2, freshKey.value)
                    statement.setString(3, id.number.value)
                    statement.setString(4, id.round.value)
                    statement.executeUpdate() shouldBe 1
                }
        }
        return id
    }

    protected fun insert(
        number: String,
        title: String? = null,
        category: Pair<String, String?>? = null,
        businessDivision: BusinessDivision? = null,
        serviceDivision: String? = null,
        mainConstructionType: String? = null,
        demandAgency: String? = null,
        noticeAgency: String? = null,
        deadlineAt: Instant = deadline,
    ): NoticeId {
        val id = NoticeId(NoticeNumber.of(number), NoticeRound.of("000"))
        val observation =
            RawNoticeObservation.of(
                mapOf(RawKey("bidNtceNo") to id.number.value, RawKey("bidNtceOrd") to id.round.value),
                SourceEndpoint.NOTICE_LIST,
                now,
            )
        val key = appendRawObservation(observation)
        val command =
            NoticeCollected(
                id = id,
                businessCategory =
                    category?.let { (code, label) ->
                        BusinessCategory(CategoryCode.of(code), label?.let(::CategoryLabel))
                    },
                baseAmount = null,
                estimatedAmount = null,
                allocatedBudget = null,
                floorRate = null,
                deadlineAt = deadlineAt,
                openingScheduledAt = null,
                raw = observation,
                demandAgency = demandAgency?.let { Agency(null, AgencyName.of(it)) },
                noticeAgency = noticeAgency?.let { Agency(null, AgencyName.of(it)) },
                title = title?.let(NoticeTitle::of),
                businessDivision = businessDivision,
                serviceDivision = serviceDivision?.let(ServiceDivision::of),
                mainConstructionType = mainConstructionType?.let(MainConstructionType::of),
            )
        JdbcNoticeRepository(dataSource()).persist(command, key) shouldBe PersistOutcome.Inserted
        return id
    }

    // ── 전략과 도메인 통과 집합 ────────────────────────────────────────────────

    /**
     * 도메인이 **값싼 게이트 셋을 통과시키는** 공고 — 실 [EvaluateCandidatesUseCase] 를 좁히지 않은
     * 원천으로 돌려 얻는다. 통과의 정의는 「[SCREENING_STAGES] 중 어느 단계에서도 떨어지지
     * 않았다」다 — 뒤 단계(임계 미설정 등)의 드롭은 **통과한 뒤**의 일이라 세지 않는다. 면허
     * 게이트는 전건 `Eligible` 로 고정해 감시 축만 남긴다(면허는 다른 표를 읽어 사전 거르기의
     * 대상이 아니다).
     */
    protected fun domainPassed(draft: StrategyDraft): List<NoticeId> {
        val all = unnarrowed()
        val results =
            runBlocking {
                EvaluateCandidatesUseCase(
                    account = account,
                    strategies = FixedStrategyRepository(strategyOf(draft)),
                    candidateSource = { _ -> CandidateScan(all.size, all) },
                    watchSubjects = productionWatchSubjects(),
                    licenseGate = eligibleGate(),
                    mlAnalysis = UnavailableMlAnalysis(),
                    capacity = CapacityPort { CapacitySnapshot(currentActiveBids = 0, maxActiveBids = 10) },
                    notifications = NotificationRequestPort { NotificationRequestOutcome.Requested },
                    correlationIds = CorrelationIdFactory { CorrelationId(UUID.randomUUID().toString()) },
                    clock = clock,
                ).evaluate()
            }
        return results.evaluations
            .filterNot { it is CandidateEvaluation.NotReached && it.stage in SCREENING_STAGES }
            .map { it.noticeId }
    }

    /** 좁힌 질의가 남기는 공고 — 실 SQL 이다. */
    protected fun prefiltered(draft: StrategyDraft): List<NoticeId> =
        source().openCandidates(candidatePrefilterFor(strategyOf(draft))).candidates.map { it.id }

    protected fun productionWatchSubjects(): WatchSubjectPort = NoticeWatchSubjectPort()

    protected fun eligibleGate(): LicenseGatePort = LicenseGatePort { _, _ -> LicenseVerdict.Eligible(emptySet()) }

    /**
     * **함의 하나를 잰다** — 도메인 통과 집합이 좁힌 결과에 전부 들어 있는가. 빠진 공고가 있으면
     * 그 식별자가 실패 문면에 나온다(어느 칸이 빠졌는지 보이도록).
     */
    protected fun assertPrefilterIsWeaker(draft: StrategyDraft) {
        val kept = prefiltered(draft).toSet()
        (domainPassed(draft) - kept).shouldBeEmpty()
    }

    protected class FixedStrategyRepository(
        private val strategy: OperatorStrategy,
    ) : StrategyRepository {
        override fun load(account: AccountId): OperatorStrategy = strategy

        override fun save(
            account: AccountId,
            applied: AppliedStrategy,
        ) {
            error("이 test 는 전략을 저장하지 않는다")
        }
    }
}

/**
 * `screenCandidate` 가 도는 단계 셋 — 이 단계의 드롭만 「통과하지 못했다」다. 파일 수준인 것은
 * 쓰는 자리가 이 파일의 `domainPassed` 하나이기 때문이다(하위 class 는 그 함수를 부른다).
 */
private val SCREENING_STAGES: Set<EvaluationStage> =
    setOf(EvaluationStage.NoticeLifecycle, EvaluationStage.WatchGate, EvaluationStage.LicenseGate)
