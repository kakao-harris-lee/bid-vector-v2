package bidvector.workflow.evaluation

import bidvector.sharedkernel.BaseAmount
import bidvector.sharedkernel.Currency
import bidvector.sharedkernel.Provenance
import bidvector.sharedkernel.VatTreatment
import bidvector.strategy.StrategyDraft
import bidvector.strategy.StrategyRevision
import bidvector.strategy.StrategyValidation
import bidvector.strategy.StrategyViolation
import bidvector.strategy.assembleKeywordScopeText
import bidvector.strategy.evaluate
import bidvector.strategy.validate
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test

/**
 * [candidatePrefilterFor] — **유도만** 잰다(SQL 은 어댑터이고 등식은
 * `JdbcCandidatePrefilterEqualityTest`가 실 DB 에서 잰다, 17B D-1).
 *
 * 이 test 가 지키는 것은 E-2·E-3·E-4 의 **거절 규칙**이다: 내릴 수 있음이 값마다 증명되지 않으면
 * 그 축은 사전 거르기에서 빠지고(넓은 쪽으로 물러난다), 방향이 뒤집히는 축은 애초에 들어오지
 * 않는다. 「빠졌다」는 거동상 **전건 스캔**이라 안전한 실패다 — 그래서 이 단언들이 붉어지지
 * 않으면 반대쪽(조용히 좁아짐)이 열린다.
 */
class CandidatePrefilterTest {
    private fun prefilter(draft: StrategyDraft) = candidatePrefilterFor(testStrategy(draft))

    private fun clausesOf(draft: StrategyDraft): List<PrefilterClause> =
        prefilter(draft).shouldBeInstanceOf<CandidatePrefilter.Narrowed>().clauses

    private fun won(amount: Long) =
        BaseAmount(amount, Currency.KRW, VatTreatment.INCLUSIVE, Provenance.OperatorDeclared)

    // ── E-4ⓐ 규칙이 하나도 없는 전략 ────────────────────────────────────────────

    /**
     * 감시 규칙이 비면 `WatchRules.evaluate`가 `NoGate`를 내고 `screenCandidate`가 **모든** 공고를
     * 떨어뜨린다 — 그래서 사전 거르기는 「아무 행도 없음」이 될 수 있다. 그 증명 자체는 등식
     * test 가 도메인 함수로 세운다(여기서는 유도가 그 갈래를 고르는지만 본다).
     */
    @Test
    fun `규칙이 하나도 없는 전략은 아무 행도 통과시키지 않는다`() {
        prefilter(StrategyDraft()).shouldBeInstanceOf<CandidatePrefilter.AdmitsNothing>()
    }

    /** 임계만 설정된 전략도 감시 규칙은 비어 있다 — `isConfigured()`와 다른 물음이다. */
    @Test
    fun `임계만 설정된 전략도 감시 규칙이 비어 아무 행도 통과시키지 않는다`() {
        prefilter(StrategyDraft(bidNowThreshold = java.math.BigDecimal("0.7")))
            .shouldBeInstanceOf<CandidatePrefilter.AdmitsNothing>()
    }

    // ── E-14 유도는 분석 예산을 보지 않는다(판정은 예산을 소비하는 자리에서) ───

    /**
     * **E-14 정밀화 (수정 라운드 2 · vr M-a = cr r2 M-1).** 예산이 있는 run 을 좁히지 않는 판정은
     * 이 유도가 아니라 `EvaluateCandidatesUseCase` 가 진다 — 순번을 실제로 세는 값이 그 use case 의
     * 생성자 인자 `analysisBudget` 이고, 전략의 `candidateLimit` 은 오늘 호출부 둘이 그 자리에
     * 넘기는 값일 뿐이라 **관례**다(verifier 가 `candidateLimit` 없는 전략에 예산만 주는 배선을
     * 실측해 그 결합이 구조가 아님을 보였다). 그래서 유도는 그 칸을 **보지 않고**, 같은 감시
     * 규칙이면 예산이 있든 없든 **같은 거르기**를 낸다.
     *
     * 가지를 걷는 대신 옮긴 이유는 「좁혀도 거동이 같다고 증명할 수 없으면 좁히지 않는다」(E-2 와
     * 같은 원리)를 **위험이 실제로 생기는 자리**에서 판정해야 하기 때문이다 — 그 자리는
     * `EvaluateCandidatesUseCaseTest` 가 잰다.
     */
    @Test
    fun `E-14 유도는 candidateLimit 을 보지 않는다 — 예산이 있든 없든 같은 절이다`() {
        val withBudget = clausesOf(StrategyDraft(focusCategories = listOf("기술용역"), candidateLimit = 1))
        val withoutBudget = clausesOf(StrategyDraft(focusCategories = listOf("기술용역")))

        withBudget shouldHaveSize 1
        withBudget.single().terms shouldContainExactly withoutBudget.single().terms
        withBudget.single().sources shouldBe withoutBudget.single().sources
    }

    /**
     * 규칙이 없으면 예산이 있어도 **「아무 행도 없음」**이다 — 유도는 예산을 모른다(E-4ⓐ). 예산이
     * 설정된 평가 run 에서 전건이 나가는 것은 use case 가 그렇게 **결정**하기 때문이고(E-14 정밀화),
     * 옛 판의 드롭 사유 분포(`AnalysisBudget` 과 `WatchGateNotConfigured` 의 섞임)도 그 자리가
     * 지킨다. 앞 라운드에 이 칸은 유도가 내는 `FullScan` 이었다.
     */
    @Test
    fun `E-14 규칙이 없으면 예산이 있어도 아무 행도 통과시키지 않는다`() {
        prefilter(StrategyDraft(candidateLimit = 1))
            .shouldBeInstanceOf<CandidatePrefilter.AdmitsNothing>()
    }

    // ── E-3 내리는 축 셋과 내리지 않는 축 ──────────────────────────────────────

    @Test
    fun `관심 업종 축은 업무구분 네 칸을 뒤진다`() {
        val clauses = clausesOf(StrategyDraft(focusCategories = listOf("기술용역")))
        clauses shouldHaveSize 1
        clauses[0].terms shouldContainExactly listOf("기술용역")
        clauses[0].sources shouldBe
            setOf(
                PrefilterSource.BUSINESS_DIVISION,
                PrefilterSource.SERVICE_DIVISION,
                PrefilterSource.BUSINESS_CATEGORY_CODE,
                PrefilterSource.MAIN_CONSTRUCTION_TYPE,
            )
    }

    /**
     * 「공종」 조각의 원천이 **둘**(업무구분 라벨 · 주공종)이고 복원이 그중 하나만 고르므로, 포함
     * 축의 칸 목록은 **둘 다** 담는다 — 넉넉한 쪽이라 무해하고, 하나만 담으면 복원이 다른 쪽을
     * 고른 행에서 조용히 좁아진다.
     */
    @Test
    fun `필수 키워드 축은 공고명과 공종 원천 둘을 뒤진다`() {
        val clauses = clausesOf(StrategyDraft(requiredKeywordTerms = listOf("설계")))
        clauses shouldHaveSize 1
        clauses[0].sources shouldBe
            setOf(
                PrefilterSource.NOTICE_TITLE,
                PrefilterSource.BUSINESS_CATEGORY_LABEL,
                PrefilterSource.MAIN_CONSTRUCTION_TYPE,
            )
    }

    @Test
    fun `지역 포함 축은 키워드 조각에 기관명 둘을 더해 뒤진다`() {
        val clauses = clausesOf(StrategyDraft(focusRegionTerms = listOf("서울")))
        clauses shouldHaveSize 1
        clauses[0].sources shouldBe
            setOf(
                PrefilterSource.NOTICE_TITLE,
                PrefilterSource.BUSINESS_CATEGORY_LABEL,
                PrefilterSource.MAIN_CONSTRUCTION_TYPE,
                PrefilterSource.DEMAND_AGENCY_NAME,
                PrefilterSource.NOTICE_AGENCY_NAME,
            )
    }

    @Test
    fun `포함 축 셋이 함께 걸리면 절이 셋이다`() {
        val clauses =
            clausesOf(
                StrategyDraft(
                    focusCategories = listOf("기술용역"),
                    requiredKeywordTerms = listOf("설계"),
                    focusRegionTerms = listOf("서울"),
                ),
            )
        clauses shouldHaveSize 3
    }

    /** 제외 축은 방향이 뒤집힌다 — 내리면 SQL 이 **더** 떨군다. 절을 만들지 않는다. */
    @Test
    fun `제외 축만 걸린 전략은 좁히지 않는다`() {
        prefilter(
            StrategyDraft(
                excludeRegionTerms = listOf("부산"),
                excludeKeywordTerms = listOf("철거"),
            ),
        ).shouldBeInstanceOf<CandidatePrefilter.FullScan>()
    }

    /** 예산 축은 `compareKnownVat` 의 전제(출처·과세 구분)를 지므로 칸 비교로 갈음되지 않는다. */
    @Test
    fun `예산 축만 걸린 전략은 좁히지 않는다`() {
        prefilter(StrategyDraft(minBudget = won(100_000_000), maxBudget = won(1_000_000_000)))
            .shouldBeInstanceOf<CandidatePrefilter.FullScan>()
    }

    /** 내릴 수 있는 축과 없는 축이 섞이면 내릴 수 있는 것만 절이 된다(나머지는 도메인이 본다). */
    @Test
    fun `내릴 수 없는 축이 섞여도 내릴 수 있는 축은 절이 된다`() {
        val clauses =
            clausesOf(
                StrategyDraft(
                    focusCategories = listOf("기술용역"),
                    excludeKeywordTerms = listOf("철거"),
                    minBudget = won(100_000_000),
                ),
            )
        clauses shouldHaveSize 1
        clauses[0].sources shouldBe
            setOf(
                PrefilterSource.BUSINESS_DIVISION,
                PrefilterSource.SERVICE_DIVISION,
                PrefilterSource.BUSINESS_CATEGORY_CODE,
                PrefilterSource.MAIN_CONSTRUCTION_TYPE,
            )
    }

    // ── E-2 낱말마다 증명한다 — 하나라도 걸리면 그 축을 떨어뜨린다 ─────────────

    /**
     * 조립 구분자를 담은 낱말은 **조각 하나 안에** 맞음이 들어 있다고 보장되지 않는다(경계를
     * 넘는 맞음이 있을 수 있다). 구분자는 `strategy` 의 조립 함수에서 **유도**한다 — 상수를
     * 복제하면 그쪽이 바뀌는 날 이 거절이 조용히 빗나간다.
     */
    @Test
    fun `조립 구분자를 담은 낱말이 있으면 그 축을 떨어뜨린다`() {
        val separator = assemblySeparator()
        // 유도한 구분자가 production 상수와 같은지 **여기서** 잠근다(production 은 조립 커널을
        // 부르지 않는다 — 그 호출자 집합을 넓히지 않으려는 선택이고, 사유는 상수의 KDoc 이 든다).
        separator shouldBe " "
        separator.length shouldBe 1
        prefilter(StrategyDraft(requiredKeywordTerms = listOf("설계${separator}용역")))
            .shouldBeInstanceOf<CandidatePrefilter.FullScan>()
    }

    /** 한 낱말만 걸려도 **그 축 전체**가 빠진다 — OR 에서 낱말 하나를 빼면 좁아진다. */
    @Test
    fun `한 낱말만 걸려도 그 축 전체가 빠진다`() {
        val clauses =
            clausesOf(
                StrategyDraft(
                    focusCategories = listOf("기술용역"),
                    requiredKeywordTerms = listOf("설계", "상수도${assemblySeparator()}관로"),
                ),
            )
        clauses shouldHaveSize 1
        clauses[0].sources shouldBe
            setOf(
                PrefilterSource.BUSINESS_DIVISION,
                PrefilterSource.SERVICE_DIVISION,
                PrefilterSource.BUSINESS_CATEGORY_CODE,
                PrefilterSource.MAIN_CONSTRUCTION_TYPE,
            )
    }

    /**
     * 비-ASCII 대문자는 두 런타임의 대소문자 접기가 갈릴 수 있는 글자다(E-2). 도메인 접기는
     * `'A'..'Z'` 만 내리므로 그 글자는 접히지 않고 남지만, 그 사실에 기대지 않고 거절한다.
     */
    @Test
    fun `비 ASCII 대문자를 담은 낱말이 있으면 그 축을 떨어뜨린다`() {
        prefilter(StrategyDraft(focusRegionTerms = listOf("Σigma")))
            .shouldBeInstanceOf<CandidatePrefilter.FullScan>()
    }

    /** PostgreSQL `text` 는 U+0000 을 담지 못한다 — 바인드 자체가 서지 않는다. */
    @Test
    fun `NUL 을 담은 낱말이 있으면 그 축을 떨어뜨린다`() {
        prefilter(StrategyDraft(focusCategories = listOf("04\u000011")))
            .shouldBeInstanceOf<CandidatePrefilter.FullScan>()
    }

    /**
     * `position(? IN …)` 은 와일드카드를 해석하지 않으므로(`LIKE` 를 쓰지 않는다) 이 글자들은
     * **거절 사유가 아니다** — 그대로 내려가 문자 그대로 비교된다. 거절하면 기능이 공연히 깎인다.
     */
    @Test
    fun `와일드카드 글자는 거절 사유가 아니다`() {
        val clauses =
            clausesOf(StrategyDraft(requiredKeywordTerms = listOf("100%", "a_b", "c\\d", "e'f")))
        clauses shouldHaveSize 1
        clauses[0].terms shouldContainExactly listOf("100%", "a_b", "c\\d", "e'f")
    }

    // ── 낱말은 접지 않고 나간다 — 접기는 SQL 이 **양쪽에 같은 식**으로 건다 ────

    /**
     * 접기를 Kotlin 에 한 벌 더 쓰지 않는다(`strategy.foldCase` 는 `private` 이고 이 slice 는
     * `strategy/` 를 고치지 않는다 — `OPEN-1E-TEXTFOLD` 와 같은 자리). 대신 SQL 이 낱말과 칸에
     * **같은 `translate`** 를 걸어 대칭으로 비교한다. 그 `translate` 가 도메인 접기와 같은 함수임은
     * 아래 [`도메인 접기는 ASCII 전용이다`] 가 공개 API 로 잠근다.
     */
    @Test
    fun `낱말은 접히지 않고 그대로 나간다`() {
        clausesOf(StrategyDraft(requiredKeywordTerms = listOf("Design")))[0]
            .terms shouldContainExactly listOf("Design")
    }

    /** 관심 업종 축은 비교 전에 낱말을 깎는다(`categoryMatches` 가 `trim` 한다) — 그 값은 도메인이 낸다. */
    @Test
    fun `관심 업종 낱말은 깎인 뒤 나간다`() {
        clausesOf(StrategyDraft(focusCategories = listOf("  0411  ")))[0]
            .terms shouldContainExactly listOf("0411")
    }

    /**
     * **SQL 의 `translate(…,'A..Z','a..z')` 가 도메인 접기와 같은 함수라는 가정을 여기서 잠근다.**
     * 그 가정이 사전 거르기의 함의(「도메인 통과 ⟹ SQL 통과」)를 지므로, `strategy` 의 접기가
     * 유니코드로 넓어지거나 좁아지는 날 **이 단언이 붉어야** 한다 — 산문으로 적어 두면 조용히
     * 깨진다. 공개 API(`WatchRules.evaluate`)로만 묻는다.
     *
     * ⓐ ASCII 대소문자는 접힌다 ⓑ **비-ASCII 대소문자는 접히지 않는다**(Σ/σ) — ⓑ 가 깨지면
     * `translate` 는 도메인보다 **덜 접는** 함수가 되어 SQL 이 좁아진다.
     */
    @Test
    fun `도메인 접기는 ASCII 전용이다`() {
        watchPasses(term = "DESIGN", text = "seoul design works") shouldBe true
        watchPasses(term = "design", text = "SEOUL DESIGN WORKS") shouldBe true
        watchPasses(term = "Σ", text = "σ") shouldBe false
        watchPasses(term = "σ", text = "Σ") shouldBe false
    }

    /**
     * **빈 낱말은 유도에 닿지 못한다 — 상류가 먼저 거절한다.** 빈 낱말은 아무 문자열에나 맞아
     * 축을 공허하게 만들 수 있으므로 [candidatePrefilterFor] 도 그것을 거절하지만, 그 가지는
     * **검증을 지난 전략에서는 도달 불가**다: `validate` 가 공백뿐인 낱말을 `BlankTerm` 으로
     * 떨구고, 깎기의 공백 어휘가 그 술어와 같아서 「검증을 지난 낱말을 깎으면 비는」 꼴이 없다.
     *
     * 그 전제를 **여기서 잰다.** 상류가 느슨해지면(공백뿐인 낱말을 받기 시작하면) 이 단언이
     * 붉어져 유도의 그 가지가 비로소 쓰이게 됐음을 알린다 — 산문으로 적어 두면 조용히 바뀐다.
     */
    @Test
    fun `공백뿐인 낱말은 검증이 먼저 거절해 유도에 닿지 않는다`() {
        val result =
            validate(
                StrategyDraft(focusCategories = listOf("기술용역", " ")),
                StrategyRevision(1),
                strategyPolicy(),
            )
        result
            .shouldBeInstanceOf<StrategyValidation.Invalid>()
            .violations
            .filterIsInstance<StrategyViolation.BlankTerm>()
            .shouldHaveSize(1)
    }
}

/**
 * 필수 키워드 규칙 하나를 `text` 에 돌린 도메인 판정 — **공개 API 만** 쓴다. 접기의 성질을
 * `strategy` 내부를 보지 않고 묻는 자리다.
 */
private fun watchPasses(
    term: String,
    text: String,
): Boolean {
    val rules =
        testStrategy(StrategyDraft(requiredKeywordTerms = listOf(term))).watchRules
    val subject =
        bidvector.strategy.WatchSubject(
            categories = emptySet(),
            keywordText = assembleKeywordScopeText(text, null),
            fullText = bidvector.strategy.assembleFullScopeText(text, null, null, null),
            baseAmount = bidvector.sharedkernel.Fact.Absent(bidvector.sharedkernel.ReasonCode.EMPTY_INPUT),
        )
    return rules.evaluate(subject) is bidvector.strategy.WatchVerdict.Passed
}

/**
 * 조립 구분자 — `strategy` 의 조립 함수에서 유도한다(그 모듈은 상수를 공개하지 않고, 이
 * slice 는 `strategy/` 를 고치지 않는다). 조각 둘을 넣고 가운데 남는 것이 구분자다.
 */
internal fun assemblySeparator(): String =
    assembleKeywordScopeText("\u0001", "\u0002")
        .value
        .removePrefix("\u0001")
        .removeSuffix("\u0002")
