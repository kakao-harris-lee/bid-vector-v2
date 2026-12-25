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
 * 씨앗이 덮는 갈래(이름을 묻지 않고 **수**로 가른다 — 질의는 갈래 표지를 내지 않는다): 절 하나 · 깎기가
 * 필요한 낱말 · 절 셋 · 내릴 수 없는 낱말이 든 축(그 축의 절이 빠진다) · 절이 하나도 없는 전략(전건) ·
 * 감시 규칙이 없는 전략(0) · 접기가 갈릴 수 있는 글자가 든 낱말(전건) · 예산 한계만 있는 전략(전건).
 * 공고 쪽은 **칸마다 따로 맞는** 아홉 건이라 칸 하나가 빠지는 변이가 그 칸의 공고만 잃는다.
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
        val accounts = seedBranchStrategies()
        val census = runCensus()

        census.censusCount("B.strategy_accounts") shouldBe accounts.size.toLong()
        val evalPop = census.censusCount("B.eval_pop")
        evalPop shouldBe shippingScan(accounts.last()).scanned.toLong()

        val counts =
            accounts.mapIndexed { index, account ->
                val ordinal = index + 1
                val fromCensus = census.censusCount("E.ord.$ordinal.eval_pass")
                withClue("서수 $ordinal") { fromCensus shouldBe shippingPass(account).size.toLong() }
                fromCensus
            }
        counts shouldContain 0L
        counts shouldContain evalPop
        counts.filter { it in 1L until evalPop }.shouldNotBeEmpty()
        // 예산 한계만 있는 전략(마지막 서수)은 **전건**이다. 위의 등식은 양쪽이 함께 0 이면 공허해지므로
        // 그 갈래만 따로 못박는다 — 출하가 그 전략을 「통과 0」으로 바꾸면 질의의 뜻이 조용히 달라진다.
        counts.last() shouldBe evalPop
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
            )
        dayCells(census, "E.ord.1.") shouldBe expected
        dayCells(census, "E.union.") shouldBe expected.mapKeys { it.key.replace("E.ord.1.", "E.union.") }
        // 좁히지 않은 그 날의 유입은 둘이다 — 통과하지 않는 공고 하나가 거기 있다.
        census.censusCount("C.arrived.${dayLabel(3)}") shouldBe 2L
    }

    // ── 출하 쪽 ────────────────────────────────────────────────────────────────

    /** 출하 원천 — 상한은 표본보다 한참 크게 둔다(절삭은 이 test 의 축이 아니다). */
    private fun shippingScan(account: AccountId): CandidateScan =
        JdbcCandidateSource(dataSource(), Clock { now }, CAP, TEST_NOTICE_URL_HOSTS)
            .openCandidates(candidatePrefilterFor(strategies.load(account)))

    private fun shippingPass(account: AccountId): Set<NoticeId> = shippingScan(account).candidates.map { it.id }.toSet()

    // ── 표본 ───────────────────────────────────────────────────────────────────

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

    /** 갈래 일곱 — 서수는 계정 키의 오름차순이고 [seedAccount] 가 그 순서로 심는다. */
    private fun seedBranchStrategies(): List<AccountId> =
        listOf(
            seedStrategy("pss-a1", requiredKeywordTerms = listOf(KEYWORD)),
            // 깎기가 필요한 낱말 — 도메인이 비교 전에 깎으므로 깎은 꼴이 내려간다.
            seedStrategy("pss-a2", focusCategories = listOf("  용역  ", "0411")),
            seedStrategy(
                "pss-a3",
                focusCategories = listOf("용역", "0411"),
                focusRegionTerms = listOf(KEYWORD),
                requiredKeywordTerms = listOf(KEYWORD),
            ),
            // 내릴 수 없는 낱말(조립 구분자를 담는다)이 든 축은 절을 만들지 않는다 — 남는 절은 키워드뿐이다.
            seedStrategy("pss-a4", focusRegionTerms = listOf("서울 특별시"), requiredKeywordTerms = listOf(KEYWORD)),
            // 제외 축은 방향이 뒤집혀 내려가지 않는다 — 감시 규칙은 있고 절은 없다(전건).
            seedStrategy("pss-a5", excludeKeywordTerms = listOf("어떤-공고에도-없는-낱말")),
            // 감시 규칙이 하나도 없다 — 도메인이 어떤 공고도 통과시키지 않는다.
            seedStrategy("pss-a6"),
            // 접기가 갈릴 수 있는 글자(켈빈 기호)가 든 낱말 — 그 축의 절이 빠져 전건이다.
            seedStrategy("pss-a7", requiredKeywordTerms = listOf("설계\u212A")),
            // 예산 한계만 있는 전략 — 감시 규칙은 **있고**(통과 0 이 아니다) 내릴 축은 없다(전건).
            // 이 갈래를 빠뜨리면 근사가 출하보다 좁아진다(0 으로 센다).
            seedStrategy("pss-a8", minBudgetWon = 1_000_000L),
        )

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

    private data class DaySeed(
        val number: String,
        val createdAt: Instant,
        val deadlineAt: Instant,
        val term: String,
    )

    private companion object {
        private const val CAP = 1_000

        private const val KEYWORD = "설계용역"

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
