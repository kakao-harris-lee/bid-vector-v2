package bidvector.adapters.evaluation

import bidvector.adapters.persistence.TEST_NOTICE_URL_HOSTS
import bidvector.adapters.qualification.JdbcRequirementStore
import bidvector.procurement.Agency
import bidvector.procurement.AgencyName
import bidvector.procurement.BusinessCategory
import bidvector.procurement.BusinessDivision
import bidvector.procurement.CategoryCode
import bidvector.procurement.CategoryLabel
import bidvector.procurement.MainConstructionType
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.NoticeTitle
import bidvector.procurement.ServiceDivision
import bidvector.qualification.RequirementCollection
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.NoticeRound
import bidvector.workflow.evaluation.CandidateScan
import bidvector.workflow.evaluation.candidatePrefilterFor
import bidvector.workflow.strategy.Clock
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.longs.shouldBeLessThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/**
 * M19/19E-0 — 착수 실측 질의의 **전략 축**(계약 K-5 · K-6)을 **출하 평가 후보 포트와의 등식**으로 잰다.
 *
 * 질의는 사전 거르기의 유도를 SQL 로 옮긴 **근사**이고, 그 근사의 상대는 문면이 아니라 거동이다. 그래서
 * 심은 전략 행마다 ⓐ 출하 읽기 경로([bidvector.adapters.strategy.JdbcStrategyRepository])로 그 **같은
 * 행**을 되살려 ⓑ 유일한 유도 경로([candidatePrefilterFor])를 지나 ⓒ 출하 원천([JdbcCandidateSource])이
 * 낸 후보 수와 맞댄다. **등식이다** — 근사가 넓어도 좁아도 붉는다.
 *
 * 씨앗이 덮는 갈래(이름을 묻지 않고 **수**로 가른다 — 질의는 갈래 표지를 내지 않는다): 절 하나 ·
 * 깎기가 필요한 낱말 · 절 셋 · 내릴 수 없는 낱말이 든 축(그 축의 절이 빠진다) · 감시 규칙이 없는
 * 전략(0) · 접기가 갈릴 수 있는 글자가 든 낱말(전건) · 그리고 **내려가지 않는 축 넷**(제외 낱말 ·
 * 제외 지역 · 예산 하한 · 예산 상한)마다 **그 칸 하나만** 가진 전략(전건) · 관심 지역만 가진 전략.
 *
 * 공고 쪽은 **칸마다 따로 맞는** 아홉 건이라, 축과 칸의 짝 열둘 가운데 어느 하나를 빼도 그 짝으로만
 * 맞던 공고가 빠져 수가 준다 — 관심 지역 축의 다섯 칸은 「관심 지역만」 갈래가, 관심 업종 축의 네 칸과
 * 필수 낱말 축의 세 칸은 그 축만 가진 갈래가 각각 센다.
 */
class RequirementPassSetStrategyParityTest : RequirementPassSetCensusSupport() {
    /**
     * 서수마다의 근사 통과 수가 출하 포트의 후보 수와 같다. **공허하지 않다**는 것도 함께 잰다 — 0 인
     * 서수 · 모집단 전부인 서수 · 그 사이인 서수가 모두 있어야 「언제나 전건」·「언제나 0」인 질의가 이
     * 등식을 통과하지 못한다. 모집단 자체도 포트의 `scanned` 와 맞댄다.
     */
    @Test
    fun `서수마다의 근사 통과 수가 출하 평가 후보 포트와 같다`() {
        seedColumnSamples()
        val branches = seedBranchStrategies()
        val census = runCensus()

        census.censusCount("B.strategy_accounts") shouldBe branches.size.toLong()
        // 분석 예산이 든 전략은 그 가운데 하나뿐이다 — 두 수가 갈려야 그 절이 전략 수의 사본이 아니다.
        census.censusCount("B.budget_run_accounts") shouldBe 1L
        val evalPop = census.censusCount("B.eval_pop")
        evalPop shouldBe shippingScan(branches.first().account).scanned.toLong()

        val counted =
            branches.mapIndexed { index, branch ->
                val fromCensus = census.censusCount("E.ord.${index + 1}.eval_pass")
                withClue(branch.label) { fromCensus shouldBe shippingPass(branch.account).size.toLong() }
                branch.label to fromCensus
            }
        // 같은 이름을 쓴 갈래를 더하면 지도에서 하나가 조용히 사라지고, 아래 이름 단언이 한 갈래를 잃는다.
        check(counted.distinctBy { it.first }.size == counted.size) { "갈래 이름이 겹친다: ${counted.map { it.first }}" }
        val counts = counted.toMap()
        counts.values shouldContain 0L
        counts.values shouldContain evalPop
        counts.values.filter { it in 1L until evalPop }.shouldNotBeEmpty()
        // **갈래마다 따로 못박는다**(차례가 아니라 이름으로). 위의 등식은 양쪽이 함께 0 이 되는 변이에서
        // 공허해지므로, 전건이어야 하는 갈래와 0 이어야 하는 갈래를 여기서 수로 고정한다.
        FULL_SCAN_BRANCHES.forEach { label -> withClue(label) { counts.getValue(label) shouldBe evalPop } }
        counts.getValue(NO_RULE_BRANCH) shouldBe 0L
        // 관심 지역 축의 **다섯 칸이 전부 결정적**이다 — 칸 하나를 빼면 이 수가 준다(r1 vr H-2).
        counts.getValue(REGION_ONLY_BRANCH) shouldBe REGION_ONLY_PASS
    }

    /**
     * **합집합은 합이 아니다** — 두 계정에 함께 통과하는 공고를 심어 합집합이 서수별 수의 합보다 작게
     * 선다. 합집합 자체도 출하 포트가 낸 두 집합의 합집합 크기와 같다(수만 맞고 집합이 다른 세계를 그
     * 등식이 닫는다).
     *
     * 이 씨앗에는 좁히지 않는 전략을 두지 않는다 — 전건 하나가 끼면 합집합이 언제나 모집단이라 겹침의
     * 뜻이 사라진다.
     */
    @Test
    fun `합집합이 서수별 수의 합보다 작고 출하 두 집합의 합집합과 같다`() {
        seedOverlapSamples()
        val first = seedStrategy("pss-u1", requiredKeywordTerms = listOf(LAMP))
        val second = seedStrategy("pss-u2", requiredKeywordTerms = listOf(WATER))
        val census = runCensus()

        val perOrdinal = listOf(census.censusCount("E.ord.1.eval_pass"), census.censusCount("E.ord.2.eval_pass"))
        perOrdinal shouldBe listOf(2L, 2L)
        val union = census.censusCount("E.union.eval_pass")
        union shouldBe (shippingPass(first) + shippingPass(second)).size.toLong()
        union shouldBeLessThan perOrdinal.sum()
        union shouldBe 3L
    }

    /**
     * 전략 축의 **모집단 술어**를 따로 잠근다(G-6 · r1 vr H-3). 그 술어는 `B.*` 와 **다른 자리**에 적혀
     * 있어서, 창의 상한을 `B.collect_pop` 에서 빼면 붉지만 `E.*` 쪽에서 빼면 앞 판은 초록이었다.
     *
     * 통과하는 낱말을 가진 공고를 심는다 — 창 안 둘(헤더 있는 하나 · 없는 하나) · **창 밖** 하나(마감이
     * 창의 상한 뒤) · **마감 뒤** 하나 · **낡은 차수에만 헤더가 있는** 하나. 그래서 상한을 빼면 창 밖이
     * 수집에 들고, 하한을 빼면 마감 뒤가 들며, 평가 술어를 참으로 바꾸면 마감 뒤가 평가에 들고, `stored`
     * 의 차수 조건을 빼면 적힌 몫과 남은 몫이 뒤바뀐다 — 넷이 각각 다른 수를 움직인다.
     */
    @Test
    fun `전략 축의 평가와 수집 모집단이 창의 두 끝과 마감으로 갈린다`() {
        seedWindowSamples()
        seedStrategy("pss-w1", requiredKeywordTerms = listOf(LAMP))
        val census = runCensus()

        census.censusCount("E.ord.1.eval_pass") shouldBe 4L
        census.censusCount("E.ord.1.collect_pass") shouldBe 3L
        // 적힌 몫은 하나다 — 낡은 차수에만 붙은 헤더는 유효 차수의 것이 아니다.
        census.censusCount("E.ord.1.collect_stored") shouldBe 1L
        census.censusCount("E.ord.1.collect_remaining") shouldBe 2L
        // 모집단 쪽 수와 나란히 선다 — 통과 집합이 그 모집단의 부분집합이라는 것까지 읽힌다.
        census.censusCount("B.eval_pop") shouldBe 5L
        census.censusCount("B.collect_pop") shouldBe 4L
    }

    /** 통과 집합이 요건 헤더의 유무로 갈린다 — 두 칸이 모두 공허하지 않아야 합이 뜻을 갖는다. */
    @Test
    fun `통과 집합이 적힌 몫과 남은 몫으로 갈린다`() {
        seedOverlapSamples()
        seedStrategy("pss-u1", requiredKeywordTerms = listOf(LAMP))
        JdbcRequirementStore(dataSource())
            .save(idOf("PSU-LAMP"), RequirementCollection.Collected(emptyList()), emptyList())
        val census = runCensus()

        val stored = census.censusCount("E.ord.1.collect_stored")
        val remaining = census.censusCount("E.ord.1.collect_remaining")
        stored shouldBe 1L
        remaining shouldBe 1L
        stored + remaining shouldBe census.censusCount("E.ord.1.collect_pass")
        census.censusCount("E.ord.1.collect_pass") shouldBeGreaterThan 0L
    }

    /**
     * 통과 집합으로 좁힌 날별 유입과 마감(K-6) — 유입은 **새로 수집된 것과 창으로 미끄러져 든 것의 합**
     * 이고(그 둘은 서로 배타다: 마감이 적힌 시각에서 창 안이거나 밖이다) 마감은 그 날에 마감된 것이다.
     * 같은 날의 좁히지 않은 수(`C.arrived`)가 더 크므로 「좁혔다」가 공허하지 않다.
     */
    @Test
    fun `통과 집합으로 좁힌 날별 유입과 마감이 심은 표본과 같다`() {
        seedDaySamples()
        seedStrategy("pss-d1", requiredKeywordTerms = listOf(LAMP))
        val census = runCensus()

        val expected =
            mapOf(
                "E.ord.1.inflow.${dayLabel(5)}" to "1",
                "E.ord.1.inflow.${dayLabel(3)}" to "1",
                "E.ord.1.inflow.${dayLabel(2)}" to "1",
                "E.ord.1.closed.${dayLabel(4)}" to "1",
                "E.ord.1.closed.${dayLabel(2)}" to "1",
            )
        dayCells(census, "E.ord.1.") shouldBe expected
        dayCells(census, "E.union.") shouldBe expected.mapKeys { it.key.replace("E.ord.1.", "E.union.") }
        // 좁히지 않은 그 날의 유입은 둘이다 — 통과하지 않는 공고 하나가 거기 있다.
        census.censusCount("C.arrived.${dayLabel(3)}") shouldBe 2L
    }

    /** 출하 원천 — 상한은 표본보다 한참 크게 둔다(절삭은 이 test 의 축이 아니다). */
    private fun shippingScan(account: AccountId): CandidateScan =
        JdbcCandidateSource(dataSource(), Clock { now }, CAP, TEST_NOTICE_URL_HOSTS)
            .openCandidates(candidatePrefilterFor(strategies.load(account)))

    private fun shippingPass(account: AccountId): Set<NoticeId> = shippingScan(account).candidates.map { it.id }.toSet()

    /**
     * 칸마다 하나씩 — 각 공고는 표지를 **정확히 한 칸**에만 담는다. 어떤 칸이 거르기에서 빠지면 그 칸의
     * 공고만 사라지므로 어느 칸이 빠졌는지도 드러난다.
     *
     * 마지막 하나는 업무구분 코드 칸의 **가드가 발화하는** 꼴이다 — 그 칸만 복원이 글자 전수 소문자화를
     * 더 걸어 질의가 덜 접을 수 있고, 그래서 비-ASCII 가 있으면 묻지 않고 남긴다. 쓰기 경로는 그 값을
     * 정규화하므로 칸을 직접 고치는 길이 유일하다(형제 하네스와 같은 사유).
     */
    private fun seedColumnSamples() {
        seedNotice("PSS-TITLE", observedAt = now, deadlineAt = soon, title = NoticeTitle.of("$KEYWORD 상수도관"))
        seedNotice(
            "PSS-LABEL",
            observedAt = now,
            deadlineAt = soon,
            businessCategory = BusinessCategory(CategoryCode.of("0411"), CategoryLabel("토목$KEYWORD")),
        )
        seedNotice(
            "PSS-MCT",
            observedAt = now,
            deadlineAt = soon,
            mainConstructionType = MainConstructionType.of("${KEYWORD}공사업"),
        )
        seedNotice("PSS-DIVISION", observedAt = now, deadlineAt = soon, businessDivision = BusinessDivision.SERVICE)
        seedNotice(
            "PSS-SERVICE",
            observedAt = now,
            deadlineAt = soon,
            serviceDivision = ServiceDivision.of("${KEYWORD}일반"),
        )
        seedNotice(
            "PSS-DEMAND",
            observedAt = now,
            deadlineAt = soon,
            demandAgency = Agency(null, AgencyName.of("${KEYWORD}청")),
        )
        seedNotice(
            "PSS-AGENCY",
            observedAt = now,
            deadlineAt = soon,
            noticeAgency = Agency(null, AgencyName.of("${KEYWORD}원")),
        )
        seedNotice("PSS-NONE", observedAt = now, deadlineAt = soon)
        seedKelvinCode()
    }

    private fun seedKelvinCode() {
        val id =
            seedNotice(
                "PSS-KELVIN",
                observedAt = now,
                deadlineAt = soon,
                businessCategory = BusinessCategory(CategoryCode.of("placeholder"), null),
            )
        updateNoticeColumn(id, "business_category_code", "041\u212A", now.plusSeconds(1))
    }

    /**
     * 갈래 전부 — 서수는 계정 키의 오름차순이고 [seedAccount] 가 그 순서로 심는다.
     *
     * **감시 규칙의 일곱 칸마다 그 칸 하나만 가진 전략이 있다**(G-6). 「비었다」의 판정은 그 일곱의 AND
     * 이므로, 어느 항을 빼도 그 칸만 가진 전략이 전건에서 0 으로 떨어져 붉는다. 내려가지 않는 축 넷
     * (제외 둘 · 예산 둘)은 그래서 각자 한 줄씩 든다.
     */
    private fun seedBranchStrategies(): List<Branch> =
        listOf(
            Branch("필수 낱말만", seedStrategy("pss-a1", requiredKeywordTerms = listOf(KEYWORD))),
            // 깎기가 필요한 낱말 — 도메인이 비교 전에 깎으므로 깎은 꼴이 내려간다.
            Branch("관심 업종만(깎기)", seedStrategy("pss-a2", focusCategories = listOf("  용역  ", "0411"))),
            // 분석 예산이 든 전략은 이 하나다 — 유도된 거르기는 그 값을 묻지 않으므로 갈래는 「절 셋」 그대로다.
            // **첫 서수에 두지 않는다**: 계정 키가 마침 1 이면 「수를 계정 키로」 바꾼 변이가 초록으로
            // 남는다(vr r2 L-3). 셋째 자리라 그 수(1)와 계정 키(3)가 갈린다.
            Branch(
                "절 셋",
                seedStrategy(
                    "pss-a3",
                    focusCategories = listOf("용역", "0411"),
                    focusRegionTerms = listOf(KEYWORD),
                    requiredKeywordTerms = listOf(KEYWORD),
                    candidateLimit = 5,
                ),
            ),
            // 내릴 수 없는 낱말(조립 구분자를 담는다)이 든 축은 절을 만들지 않는다 — 남는 절은 키워드뿐이다.
            Branch(
                "내릴 수 없는 지역 낱말",
                seedStrategy("pss-a4", focusRegionTerms = listOf("서울 특별시"), requiredKeywordTerms = listOf(KEYWORD)),
            ),
            // 제외 축 둘은 방향이 뒤집혀 내려가지 않는다 — 감시 규칙은 있고 절은 없다(전건).
            Branch(FULL_SCAN_EXCLUDE_KEYWORD, seedStrategy("pss-a5", excludeKeywordTerms = listOf(ABSENT_TERM))),
            Branch(FULL_SCAN_EXCLUDE_REGION, seedStrategy("pss-a6", excludeRegionTerms = listOf(ABSENT_TERM))),
            // 감시 규칙이 하나도 없다 — 도메인이 어떤 공고도 통과시키지 않는다.
            Branch(NO_RULE_BRANCH, seedStrategy("pss-a7")),
            // 접기가 갈릴 수 있는 글자(켈빈 기호)가 든 낱말 — 그 축의 절이 빠져 전건이다.
            Branch(FULL_SCAN_UNFOLDABLE, seedStrategy("pss-a8", requiredKeywordTerms = listOf("설계\u212A"))),
            // 예산 한계 둘 — 감시 규칙은 **있고** 칸 비교로 갈음되지 않아 내려가지 않는다(전건).
            Branch(FULL_SCAN_MIN_BUDGET, seedStrategy("pss-a9", minBudgetWon = 1_000_000L)),
            Branch(FULL_SCAN_MAX_BUDGET, seedStrategy("pss-b1", maxBudgetWon = 50_000_000L)),
            // 관심 지역만 — 그 축의 **다섯 칸이 전부 결정적**이 되는 유일한 갈래다.
            Branch(REGION_ONLY_BRANCH, seedStrategy("pss-b2", focusRegionTerms = listOf(KEYWORD))),
        )

    /**
     * 모집단의 두 끝 — 창 안 둘 · 창 밖 하나 · 마감 뒤 하나 · 통과하지 않는 하나. 마감 뒤의 공고도
     * 날 축의 사건을 가지므로 질의가 보는 범위 안에 있다(그래서 술어를 빼면 수가 움직인다).
     */
    private fun seedWindowSamples() {
        val inWindow =
            seedNotice("PSW-IN", observedAt = now, deadlineAt = soon, title = NoticeTitle.of("$LAMP 공사"))
        seedNotice(
            "PSW-IN2",
            observedAt = now,
            deadlineAt = now.plus(Duration.ofDays(6)),
            title = NoticeTitle.of("$LAMP 보수"),
        )
        seedNotice(
            "PSW-BEYOND",
            observedAt = now,
            deadlineAt = now.plus(Duration.ofDays(31)),
            title = NoticeTitle.of("$LAMP 교체"),
        )
        seedNotice(
            "PSW-PAST",
            observedAt = now,
            deadlineAt = now.minus(Duration.ofDays(1)),
            title = NoticeTitle.of("$LAMP 철거"),
        )
        seedNotice("PSW-OTHER", observedAt = now, deadlineAt = soon, title = NoticeTitle.of("$WATER 공사"))
        // 낡은 차수에만 헤더가 있는 공고 — 유효 차수는 `001` 이고 헤더는 `000` 에 붙어 있다. `stored` 에서
        // 차수 조건을 빼면 그 헤더가 유효 차수의 것으로 세어져 적힌 몫과 남은 몫이 뒤바뀐다(vr r2 L-5).
        listOf("000", "001").forEach { round ->
            seedNotice(
                "PSW-OLDROUND",
                observedAt = now,
                round = round,
                deadlineAt = now.plus(Duration.ofDays(4)),
                title = NoticeTitle.of("$LAMP 보강"),
            )
        }
        val store = JdbcRequirementStore(dataSource())
        store.save(inWindow, RequirementCollection.Collected(emptyList()), emptyList())
        store.save(idOf("PSW-OLDROUND"), RequirementCollection.Collected(emptyList()), emptyList())
    }

    /** 겹침 — 한쪽만 맞는 둘과 **둘 다 맞는** 하나. */
    private fun seedOverlapSamples() {
        seedNotice("PSU-LAMP", observedAt = now, deadlineAt = soon, title = NoticeTitle.of("$LAMP 공사"))
        seedNotice("PSU-WATER", observedAt = now, deadlineAt = soon, title = NoticeTitle.of("$WATER 공사"))
        seedNotice("PSU-BOTH", observedAt = now, deadlineAt = soon, title = NoticeTitle.of("$LAMP $WATER 공사"))
    }

    /**
     * 날 축 — 통과하는 셋(새로 수집 · 미끄러져 듦 · 마감)과 통과하지 않는 하나를 심는다. 적힌 시각을
     * 고치는 이유는 쓰기 경로가 그 칸을 열거하지 않기 때문이다(서버 기본값 = 지금).
     */
    private fun seedDaySamples() {
        val seeds =
            listOf(
                DaySeed("PSD-IN-3", kstAt(3, 0, 30), kstAt(3, 0, 30).plus(Duration.ofDays(10)), LAMP),
                DaySeed("PSD-SLID-2", kstAt(6, 0, 30), kstAt(2, 0, 30).plus(Duration.ofDays(30)), LAMP),
                DaySeed("PSD-CLOSED-4", kstAt(5, 0, 30), kstAt(4, 0, 30), LAMP),
                // 이레보다 **먼저** 수집되어 최근 이레에 마감된 공고 — 날 축에 드는 길이 마감 줄뿐이다.
                // `scoped` 에서 그 줄을 빼면 이 칸이 사라진다(vr r2 M-1).
                DaySeed("PSD-OLD-CLOSED-2", kstAt(10, 0, 30), kstAt(2, 0, 30), LAMP),
                DaySeed("PSD-OTHER", kstAt(3, 0, 30), kstAt(3, 0, 30).plus(Duration.ofDays(10)), WATER),
            )
        seeds.forEach { seed ->
            val id =
                seedNotice(
                    seed.number,
                    observedAt = now,
                    deadlineAt = seed.deadlineAt,
                    title = NoticeTitle.of("${seed.term} 공사"),
                )
            craftNoticeCreatedAt(id, seed.createdAt)
        }
    }

    private val soon: Instant get() = now.plus(Duration.ofDays(5))

    private fun idOf(number: String) = NoticeId(NoticeNumber.of(number), NoticeRound.of("000"))

    /** 갈래 하나 — 단언이 **차례가 아니라 이름**으로 그 갈래를 집는다(씨앗이 늘어도 단언이 안 밀린다). */
    private data class Branch(
        val label: String,
        val account: AccountId,
    )

    private data class DaySeed(
        val number: String,
        val createdAt: Instant,
        val deadlineAt: Instant,
        val term: String,
    )

    private companion object {
        private const val CAP = 1_000

        private const val KEYWORD = "설계용역"

        /** 어느 공고에도 없는 낱말 — 제외 축의 전략이 통과 집합을 바꾸지 않게 둔다. */
        private const val ABSENT_TERM = "어떤-공고에도-없는-낱말"

        private const val NO_RULE_BRANCH = "감시 규칙 없음"

        private const val REGION_ONLY_BRANCH = "관심 지역만"

        private const val FULL_SCAN_EXCLUDE_KEYWORD = "제외 낱말만"

        private const val FULL_SCAN_EXCLUDE_REGION = "제외 지역만"

        private const val FULL_SCAN_UNFOLDABLE = "접기가 갈리는 낱말"

        private const val FULL_SCAN_MIN_BUDGET = "예산 하한만"

        private const val FULL_SCAN_MAX_BUDGET = "예산 상한만"

        /** 전건이어야 하는 갈래 — 감시 규칙은 있고 내릴 수 있는 절은 하나도 없는 전략들이다. */
        private val FULL_SCAN_BRANCHES =
            listOf(
                FULL_SCAN_EXCLUDE_KEYWORD,
                FULL_SCAN_EXCLUDE_REGION,
                FULL_SCAN_UNFOLDABLE,
                FULL_SCAN_MIN_BUDGET,
                FULL_SCAN_MAX_BUDGET,
            )

        /** 관심 지역 축의 칸 다섯에 **하나씩** 맞는 공고가 있다 — 칸이 빠지면 이 수가 준다. */
        private const val REGION_ONLY_PASS = 5L

        private const val LAMP = "가로등"

        private const val WATER = "상수도"

        /** 날 축의 절 표지 — 총수 칸(`eval_pass` 등)과 가른다. */
        private val DAY_METRIC = Regex("""\.(inflow|closed)\.""")

        /** 한 주체의 날 칸 가운데 **0 이 아닌 것** — 칸이 통째로 사라지는 변이는 날 수 단언이 잡는다. */
        private fun dayCells(
            census: Map<String, String>,
            prefix: String,
        ): Map<String, String> {
            val cells = census.filterKeys { it.startsWith(prefix) && DAY_METRIC.containsMatchIn(it) }
            check(cells.size == EXPECTED_DAY_CELLS) { "$prefix 의 날 칸이 $EXPECTED_DAY_CELLS 개가 아니다: ${cells.size}" }
            return cells.filterValues { it != "0" }
        }

        /** 날 여덟(온전한 이레 + 오늘(부분)) × 갈래 둘. */
        private const val EXPECTED_DAY_CELLS = 16
    }
}
