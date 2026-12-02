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
import bidvector.workflow.evaluation.CandidatePrefilter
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
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

/**
 * **17B D-1 수용 기준의 측정 자리** — 사전 거르기(실 SQL)가 도메인 술어보다 **약함**을 실
 * PostgreSQL 에서 잰다.
 *
 * 등식이 아니라 **함의**를 잰다: 「도메인에서 통과 ⟹ 좁힌 질의에 남는다」. 반대 방향(좁힌 결과가
 * 도메인 통과보다 넓음)은 수용 기준이 **아니다** — 거른 뒤 도메인 술어가 그대로 돌기 때문에
 * 무해하다. 그래서 단언은 늘 「도메인 통과 ⊆ 좁힌 결과」이고 「⊇」는 의도적으로 재지 않는다.
 * 대신 좁히기가 **일을 하는지**를 따로 센다(음성 대조 — 거르기가 `true` 여도 함의는 초록이다).
 *
 * **도메인 술어를 흉내 내지 않는다.** 통과 집합은 실 [EvaluateCandidatesUseCase] 를 **좁히지 않은**
 * 원천으로 돌려 얻는다 — 그 안에서 `screenCandidate`(생애주기 → 감시 → 면허)가 그대로 돈다.
 * 그래서 이 test 에는 감시 규칙이 한 줄도 없고, 규칙이 바뀌면 양쪽이 함께 움직인다.
 *
 * 표본은 손으로 고른 몇 건이 아니라 **칸마다 하나씩**이다([seedSamples]). 거르기의 칸 목록에서 한
 * 칸이 빠지면 그 칸으로만 맞는 표본이 붉어진다 — 칸 누락은 컴파일러가 잡지 못하는 유일한 좁아짐
 * 경로다(`CandidatePrefilter` 의 `PUSHABLE_RULES` KDoc).
 */
class JdbcCandidatePrefilterEqualityTest : PersistenceTestSupport() {
    private val now = Instant.parse("2026-12-02T00:00:00Z")
    private val clock = Clock { now }
    private val deadline = now.plusSeconds(3_600)
    private val account = AccountId(1)

    private fun source(cap: Int = 1_000) = JdbcCandidateSource(dataSource(), clock, cap)

    /** 좁히지 않은 원천 — 도메인 통과 집합의 기준을 내는 자리다. */
    private fun unnarrowed() = source().openCandidates(candidatePrefilterFor(unnarrowedStrategy())).candidates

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
    private fun seedSamples(): Map<String, NoticeId> =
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
    private fun insertUnnormalizedCode(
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

    private fun insert(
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
    private fun domainPassed(draft: StrategyDraft): List<NoticeId> {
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
    private fun prefiltered(draft: StrategyDraft): List<NoticeId> =
        source().openCandidates(candidatePrefilterFor(strategyOf(draft))).candidates.map { it.id }

    private fun productionWatchSubjects(): WatchSubjectPort = NoticeWatchSubjectPort()

    private fun eligibleGate(): LicenseGatePort = LicenseGatePort { _, _ -> LicenseVerdict.Eligible(emptySet()) }

    /**
     * **함의 하나를 잰다** — 도메인 통과 집합이 좁힌 결과에 전부 들어 있는가. 빠진 공고가 있으면
     * 그 식별자가 실패 문면에 나온다(어느 칸이 빠졌는지 보이도록).
     */
    private fun assertPrefilterIsWeaker(draft: StrategyDraft) {
        val kept = prefiltered(draft).toSet()
        (domainPassed(draft) - kept).shouldBeEmpty()
    }

    // ── 칸마다 — 거르기에서 한 칸이 빠지면 그 칸의 표본이 붉어진다 ─────────────

    @Test
    fun `필수 키워드 — 도메인 통과가 좁힌 결과에 전부 남는다`() {
        seedSamples()
        assertPrefilterIsWeaker(StrategyDraft(requiredKeywordTerms = listOf("설계용역")))
    }

    @Test
    fun `지역 포함 — 도메인 통과가 좁힌 결과에 전부 남는다`() {
        seedSamples()
        assertPrefilterIsWeaker(StrategyDraft(focusRegionTerms = listOf("설계용역")))
    }

    @Test
    fun `관심 업종 — 네 원천 각각에서 도메인 통과가 좁힌 결과에 남는다`() {
        seedSamples()
        assertPrefilterIsWeaker(StrategyDraft(focusCategories = listOf("공사")))
        assertPrefilterIsWeaker(StrategyDraft(focusCategories = listOf("0411")))
        assertPrefilterIsWeaker(StrategyDraft(focusCategories = listOf("설계용역일반")))
        assertPrefilterIsWeaker(StrategyDraft(focusCategories = listOf("설계용역공사업")))
    }

    /**
     * **E-10 ① — 운영 자료가 잡지 못하는 회귀.** 저장 꼴(`  041A  `)이 도메인 정규형(`041a`)과
     * 다르다. 부분문자열 비교는 그 행을 지키지만 **정확 일치로 「최적화」하면 잃는다** — 걸음 1
     * 실측에서 운영 DB 의 해당 행이 0 이라 운영 자료로는 이 회귀가 보이지 않는다.
     */
    @Test
    fun `저장 꼴이 정규형과 달라도 도메인 통과가 남는다`() {
        val samples = seedSamples()
        val draft = StrategyDraft(focusCategories = listOf("041a"))
        domainPassed(draft) shouldContainExactly listOf(samples.getValue("unnormalizedCode"))
        assertPrefilterIsWeaker(draft)
    }

    /**
     * **E-10 ② — 조립 경계를 넘는 낱말.** 공고명(`상수도`)과 공종(`설계용역`)이 이어진 텍스트에서만
     * 맞는다. 조각 단위로 물으면 **아무 조각에도 없다** — 그래서 유도가 그 축을 아예 내리지 않아야
     * 하고, 내리면 이 공고가 조용히 사라진다.
     */
    @Test
    fun `조립 경계를 넘는 낱말은 좁히지 않아 도메인 통과가 남는다`() {
        val samples = seedSamples()
        val draft = StrategyDraft(requiredKeywordTerms = listOf("상수도 설계용역"))
        domainPassed(draft) shouldContainExactly listOf(samples.getValue("acrossBoundary"))
        (candidatePrefilterFor(strategyOf(draft)) is CandidatePrefilter.FullScan) shouldBe true
        assertPrefilterIsWeaker(draft)
    }

    /**
     * **E-13 — 칸측 순수 ASCII 가드가 실제로 발화한다.**
     *
     * `041\u212A`(켈빈 기호)가 저장된 칸에서 도메인은 `normalizeCategoryKey` 의 **글자 전수
     * 소문자화**로 `041k` 를 비교한다. 질의의 접기는 ASCII 26 자만 내리므로 그 칸은 `041\u212a` 로
     * 남고 **부분문자열 비교가 맞지 않는다** — 그대로면 도메인이 통과시킨 행이 사라진다.
     *
     * 그 자리를 **바이트 길이 ≠ 글자 길이**(= 비-ASCII 가 있다) 가드가 받아 **묻지 않고 남긴다**.
     * 이 test 는 그 가드가 없을 때 사라질 행이 실제로 남는지를 잰다 — 가드를 걷는 변이에서 붉는다.
     */
    @Test
    fun `칸에 비 ASCII 가 있으면 가드가 그 행을 남긴다`() {
        val samples = seedSamples()
        val draft = StrategyDraft(focusCategories = listOf("041k"))
        // 도메인은 그 행 하나를 통과시킨다(전수 소문자화가 켈빈 기호를 `k` 로 내린다).
        domainPassed(draft) shouldContainExactly listOf(samples.getValue("kelvinCode"))
        assertPrefilterIsWeaker(draft)
    }

    @Test
    fun `축 조합 — 포함 축이 함께 걸려도 도메인 통과가 전부 남는다`() {
        seedSamples()
        assertPrefilterIsWeaker(
            StrategyDraft(focusCategories = listOf("0412"), requiredKeywordTerms = listOf("설계용역")),
        )
        assertPrefilterIsWeaker(
            StrategyDraft(focusRegionTerms = listOf("설계용역"), requiredKeywordTerms = listOf("상수도")),
        )
        assertPrefilterIsWeaker(
            StrategyDraft(
                focusCategories = listOf("공사"),
                focusRegionTerms = listOf("설계용역"),
                requiredKeywordTerms = listOf("설계용역"),
            ),
        )
    }

    /** 제외 축이 섞이면 그 축은 도메인만 본다 — 좁힌 결과가 **더** 떨구지 않는다. */
    @Test
    fun `제외 축이 섞여도 도메인 통과가 전부 남는다`() {
        seedSamples()
        assertPrefilterIsWeaker(
            StrategyDraft(
                requiredKeywordTerms = listOf("설계용역"),
                excludeKeywordTerms = listOf("토목"),
                excludeRegionTerms = listOf("설계용역원"),
            ),
        )
    }

    // ── 음성 대조 — 함의만 재면 거르기가 `true` 여도 초록이다 ──────────────────

    /**
     * **좁히기가 실제로 일을 하는가.** 위 단언들은 거르기가 `true` 여도 전부 초록이다(전건을
     * 남기니 함의가 성립한다). 그래서 「줄었다」를 따로 센다 — 이 수가 전건과 같아지면 종결 조건
     * (상한을 되돌려도 run 이 선다)이 거짓이 된다.
     */
    @Test
    fun `좁힌 결과는 전건보다 작다`() {
        seedSamples()
        unnarrowed().size shouldBe 10
        // **2 다 — 1 이 아니다.** 낱말에 맞는 행 하나에, 칸이 비-ASCII 라 가드가 **묻지 않고 남기는**
        // 켈빈 표본 하나가 더해진다. 그것이 넉넉함의 값이고(넓은 쪽은 무해하다) 그 비용을 수로 적어 둔다.
        prefiltered(StrategyDraft(focusCategories = listOf("0411"))).size shouldBe 2
    }

    // ── E-5 좁히기 전 수 ──────────────────────────────────────────────────────

    @Test
    fun `좁힌 뒤에도 좁히기 전 수가 나온다`() {
        seedSamples()
        val scan =
            source().openCandidates(candidatePrefilterFor(strategyOf(StrategyDraft(focusCategories = listOf("0411")))))
        scan.scanned shouldBe 10
        // 가드가 남기는 켈빈 표본을 포함해 둘이다(위 음성 대조와 같은 사유).
        scan.candidates.size shouldBe 2
    }

    /**
     * 좁힌 결과가 **0 행**일 때도 모집단 계수가 나온다 — 그래야 제안 목록이 빈 뜻을 가른다(E-6).
     *
     * **축은 필수 키워드다 — 관심 업종으로는 이 꼴을 만들 수 없다.** 그 축에는 칸측 순수 ASCII
     * 가드가 붙어 있어 비-ASCII 코드를 가진 행이 **늘 남고**(여기 켈빈 표본), 그러면 좁힌 결과가
     * 비지 않는다. 가드가 없는 축으로 물어야 「0 행 + 모집단 계수」가 실제로 재진다.
     */
    @Test
    fun `좁힌 결과가 비어도 좁히기 전 수가 나온다`() {
        seedSamples()
        val scan =
            source().openCandidates(
                candidatePrefilterFor(
                    strategyOf(StrategyDraft(requiredKeywordTerms = listOf("아무공고에도없는낱말"))),
                ),
            )
        scan.candidates.shouldBeEmpty()
        scan.scanned shouldBe 10
    }

    /** 규칙 없는 전략은 행이 0 이지만 **모집단 계수는 산다**(E-4ⓐ·E-6), 그리고 도메인도 0 이다. */
    @Test
    fun `규칙 없는 전략은 행이 0 이고 좁히기 전 수는 산다`() {
        seedSamples()
        val emptyRules = strategyOf(StrategyDraft())
        (candidatePrefilterFor(emptyRules) is CandidatePrefilter.AdmitsNothing) shouldBe true
        val scan = source().openCandidates(candidatePrefilterFor(emptyRules))
        scan.candidates.shouldBeEmpty()
        scan.scanned shouldBe 10
        domainPassed(StrategyDraft()).shouldBeEmpty()
    }

    // ── D-3 상한의 뜻 — 좁힌 집합에 걸린다 ───────────────────────────────────

    @Test
    fun `상한은 좁힌 집합에 걸린다`() {
        seedSamples()
        val draft = StrategyDraft(requiredKeywordTerms = listOf("설계용역"))
        val kept = prefiltered(draft).size
        // 좁히기 전(10)보다 작아야 이 단언이 뜻을 가진다 — 그 사실을 먼저 고정한다.
        (kept < 10) shouldBe true
        JdbcCandidateSource(dataSource(), clock, kept)
            .openCandidates(candidatePrefilterFor(strategyOf(draft)))
            .candidates
            .size shouldBe kept
        val exceeded =
            runCatching {
                JdbcCandidateSource(dataSource(), clock, kept - 1)
                    .openCandidates(candidatePrefilterFor(strategyOf(draft)))
            }
        (exceeded.exceptionOrNull() is CandidateCapExceededException) shouldBe true
    }


    /**
     * **L-5 — 칸측 가드가 기대는 전제를 잰다.** 그 가드는 `octet_length <> length` 로 비-ASCII 를
     * 가려내는데, 그 등식은 **서버 인코딩이 UTF-8 일 때만** 「비-ASCII 가 있다」를 뜻한다. 단일바이트
     * 인코딩(`SQL_ASCII`·`LATIN1`)에서는 두 수가 늘 같아 가드가 **한 번도 발화하지 않고**, 그러면
     * E-13 이 유일한 예외로 든 그 칸에서 함의가 깨진다.
     *
     * 이 test 가 재는 것은 **test DB** 의 인코딩이다(위 켈빈 표본 단언이 그 위에서 돈다). 운영 DB 의
     * 확인은 runbook §14.5 의 운영자 걸음이다 — 이 slice 는 운영 DB 를 만지지 않는다.
     */
    @Test
    fun `가드의 전제 — 서버 인코딩이 UTF8 이다`() {
        val encoding =
            dataSource().connection.use { connection ->
                connection.prepareStatement("SHOW server_encoding").use { statement ->
                    statement.executeQuery().use { rows ->
                        rows.next() shouldBe true
                        rows.getString(1)
                    }
                }
            }
        encoding shouldBe "UTF8"
    }

    // ── 접기 표의 26 쌍 전부를 지난다 (vr L-1) ────────────────────────────────

    /**
     * **접기 표에서 한 글자가 빠지면 붉는다.**
     *
     * 질의는 낱말과 칸에 `translate(…, 'A..Z', 'a..z')` 를 건다. 그 표에서 한 쌍이 빠지면 그 글자를
     * 담은 칸은 접히지 않고(또는 `to` 쪽이 짧으면 PostgreSQL 이 그 글자를 **지운다**) 그 글자가
     * 필요한 맞음만 조용히 사라진다 — 나머지 25 글자로는 아무 단언도 붉지 않으므로 앞 판의
     * 표본으로는 보이지 않았다(verifier 가 `'A'..'Y'` 변이로 그것을 보였다).
     *
     * 그래서 **글자마다 한 행**을 심고 **글자마다 한 번** 묻는다. 축 안의 낱말은 OR 이므로 26 낱말을
     * 한 전략에 넣으면 다른 낱말이 맞아 가려진다 — 전략도 글자마다 하나다.
     */
    @Test
    fun `접기 표의 26 글자 각각이 좁힌 결과를 지킨다`() {
        val byLetter =
            ('A'..'Z').associateWith { letter ->
                insert("20267%03d".format(letter.code), title = "$letter 공고")
            }
        byLetter.size shouldBe 26

        ('A'..'Z').forEach { letter ->
            val draft = StrategyDraft(requiredKeywordTerms = listOf(letter.lowercaseChar().toString()))
            val passed = domainPassed(draft)
            // 공허 방지 — 그 글자의 행 하나가 실제로 도메인을 통과해야 단언에 뜻이 있다.
            passed shouldContainExactly listOf(byLetter.getValue(letter))
            val kept = prefiltered(draft).toSet()
            withLetterClue(letter) { (passed - kept).shouldBeEmpty() }
        }
    }

    // ── E-14 분석 예산의 뜻이 보존된다(vr H-1 = cr H-1) ───────────────────────

    /**
     * **E-14 — 예산이 설정된 계정의 판정 집합이 바뀌지 않는다.**
     *
     * 평가 경로는 `strategy.candidateLimit` 을 분석 예산으로 받고(`EvaluationCommitRuns`),
     * `EvaluateCandidatesUseCase` 는 그것을 screening **앞**에서 목록의 **순번**으로 센다. 그래서
     * 좁히기가 목록을 줄이면 같은 공고의 순번이 앞당겨져 **옛 판에서 예산으로 떨어졌던 공고가
     * 판정까지 간다** — 그 거동 변화를 유도가 막는다(예산이 있으면 전건 스캔).
     *
     * 표본은 verifier 의 재현 꼴이다: 마감 순으로 **안 맞는 공고 둘이 앞**, 맞는 공고가 뒤.
     * `candidateLimit = 1` 이면 옛 판에서 맞는 공고의 순번이 2 이고 `2 >= 1` 이라
     * `NotReached(AnalysisBudget)` 이다. 좁히면 그 공고가 순번 0 이 되어 판정까지 가므로, 이
     * 단언은 **유도에서 예산 검사를 빼면 붉는다**.
     *
     * 원천은 실 [JdbcCandidateSource] 이고 거르기는 production 과 같은 경로
     * (`candidatePrefilterFor`)로 유도한다 — 그래야 이 test 가 재는 것이 그 결정 자체다.
     */
    @Test
    fun `E-14 예산이 설정되면 맞는 공고가 옛 판처럼 예산으로 떨어진다`() {
        val matching = insertWithDeadline("20260101", title = "도로포장 공사", plusSeconds = 9_000)
        insertWithDeadline("20260102", title = "상수도 설계", plusSeconds = 3_000)
        insertWithDeadline("20260103", title = "전기 증설", plusSeconds = 6_000)

        val draft = StrategyDraft(requiredKeywordTerms = listOf("도로"), candidateLimit = 1)

        // 유도가 전건을 내야 순번이 모집단 순번이다.
        (candidatePrefilterFor(strategyOf(draft)) is CandidatePrefilter.FullScan) shouldBe true

        val evaluation = evaluationsOf(draft).single { it.noticeId == matching }
        val notReached = evaluation.shouldBeInstanceOf<CandidateEvaluation.NotReached>()
        notReached.stage shouldBe EvaluationStage.AnalysisBudget
    }

    /**
     * 음성 대조 — 같은 표본·같은 감시 규칙에서 **예산만 빼면** 그 공고가 예산으로 떨어지지 않는다.
     * 위 단언이 「늘 `AnalysisBudget`」을 재는 것이 아님을 보인다.
     */
    @Test
    fun `E-14 음성 대조 — 예산이 없으면 그 공고는 예산으로 떨어지지 않는다`() {
        val matching = insertWithDeadline("20260101", title = "도로포장 공사", plusSeconds = 9_000)
        insertWithDeadline("20260102", title = "상수도 설계", plusSeconds = 3_000)
        insertWithDeadline("20260103", title = "전기 증설", plusSeconds = 6_000)

        val draft = StrategyDraft(requiredKeywordTerms = listOf("도로"))
        val evaluation = evaluationsOf(draft).single { it.noticeId == matching }
        val budgetDropped =
            evaluation is CandidateEvaluation.NotReached && evaluation.stage == EvaluationStage.AnalysisBudget
        budgetDropped shouldBe false
    }

    /**
     * 실 원천·실 거르기로 돌린 평가 결과 전부 — 예산은 production 과 같은 자리에서 온다
     * (`strategy.candidateLimit?.value`).
     */
    private fun evaluationsOf(draft: StrategyDraft): List<CandidateEvaluation> {
        val strategy = strategyOf(draft)
        return runBlocking {
            EvaluateCandidatesUseCase(
                account = account,
                strategies = FixedStrategyRepository(strategy),
                candidateSource = source(),
                watchSubjects = productionWatchSubjects(),
                licenseGate = eligibleGate(),
                mlAnalysis = UnavailableMlAnalysis(),
                capacity = CapacityPort { CapacitySnapshot(currentActiveBids = 0, maxActiveBids = 10) },
                notifications = NotificationRequestPort { NotificationRequestOutcome.Requested },
                correlationIds = CorrelationIdFactory { CorrelationId(UUID.randomUUID().toString()) },
                clock = clock,
                analysisBudget = strategy.candidateLimit?.value,
            ).evaluate()
        }.evaluations
    }

    /** 마감 순서를 고를 수 있는 삽입 — 예산 순번은 그 순서에 달렸다. */
    private fun insertWithDeadline(
        number: String,
        title: String,
        plusSeconds: Long,
    ): NoticeId = insert(number, title = title, deadlineAt = now.plusSeconds(plusSeconds))

    private class FixedStrategyRepository(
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

    private companion object {
        /** `screenCandidate` 가 도는 단계 셋 — 이 단계의 드롭만 「통과하지 못했다」다. */
        val SCREENING_STAGES: Set<EvaluationStage> =
            setOf(EvaluationStage.NoticeLifecycle, EvaluationStage.WatchGate, EvaluationStage.LicenseGate)
    }
}

/** 어느 글자에서 깨졌는지 실패 문면에 남긴다 — 26 번 중 하나라서 글자 없이는 못 찾는다. */
private fun <T> withLetterClue(
    letter: Char,
    block: () -> T,
): T =
    try {
        block()
    } catch (failure: AssertionError) {
        throw AssertionError("접기 표의 '$letter' 쌍이 빠졌다 — 그 글자가 필요한 맞음만 사라진다", failure)
    }
