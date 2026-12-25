package bidvector.adapters.evaluation

import bidvector.strategy.StrategyDraft
import bidvector.workflow.evaluation.candidatePrefilterFor
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

/**
 * **[PrefilterSqlFragment] 의 자리 수 등식을 잠근다**(cr r2 L-1).
 *
 * 그 `require` 는 앞 라운드에 리뷰 finding(생 문자열 경계)을 **구조로** 닫으려고 더한 가드인데,
 * 저장소에 그 타입을 이름으로 부르는 test 가 **하나도 없었다**. 그래서 그 줄을 지우는 변이가
 * 전건 초록이었다 — 가드 자체가 회귀 보호를 받지 못하면 다음 라운드에 조용히 사라진다.
 *
 * 재는 것은 둘이다. ⓐ 정상 산출에서 **등식이 실제로 성립한다**(가드가 옳은 입력을 거절하지
 * 않는다) ⓑ 어긋난 조각은 **지을 수 없다**. SQL 문면의 꼴·접기 표·실 질의는 이 test 가 아니라
 * `JdbcCandidatePrefilterEqualityTest` 가 실 DB 에서 잰다 — 여기서는 값의 불변식만 본다.
 */
class CandidatePrefilterSqlFragmentTest {
    /** 절마다 `?` 하나(낱말 배열 하나) — 축 둘을 내리는 전략은 자리도 배열도 둘이다. */
    @Test
    fun `정상 산출은 절 수만큼의 자리와 배열을 짝지어 낸다`() {
        val prefilter =
            candidatePrefilterFor(
                strategyOf(
                    StrategyDraft(focusCategories = listOf("기술용역"), requiredKeywordTerms = listOf("도로")),
                ),
            )

        val fragment = CandidatePrefilterSql.fragmentFor(prefilter)

        fragment.termArrays shouldHaveSize 2
        fragment.expression.count { it == '?' } shouldBe 2
    }

    /**
     * 전건과 「아무 행도 없음」은 식이 상수라 자리가 0 이다 — 그 쪽도 등식 안이다.
     *
     * **식까지 단언한다**(cr r3 L-1). `termArrays` 가 비었다는 사실은 **두 갈래에서 모두** 참이라
     * 그것만 보면, `unnarrowedStrategy()` 가 어떤 사유로든 전건을 그만 내는 날 이 test 는 초록인 채
     * **한 갈래만** 덮는다(공허가 아니라 반쪽이 되는 꼴). 상수 둘은 SQL 문면에 그대로 보간되므로
     * 함께 잠그는 이득도 있다.
     */
    @Test
    fun `전건과 아무 행도 없음은 자리가 없고 식이 상수다`() {
        val fullScan = CandidatePrefilterSql.fragmentFor(candidatePrefilterFor(unnarrowedStrategy()))
        fullScan.termArrays.shouldBeEmpty()
        fullScan.expression shouldBe "true"

        val admitsNothing = CandidatePrefilterSql.fragmentFor(candidatePrefilterFor(strategyOf(StrategyDraft())))
        admitsNothing.termArrays.shouldBeEmpty()
        admitsNothing.expression shouldBe "false"
    }

    /**
     * **계정마다의 조각을 잇는 자리도 같은 등식 안이다**(M19/19E E-10) — 절 수가 다른 전략 둘을
     * 이으면 자리도 배열도 그 합이다. 이으며 바인드 차례가 밀리면 질의는 **선 채 다른 것을 묻는다**
     * (설계 검토의 우회 7).
     */
    @Test
    fun `좁히는 갈래 둘을 이으면 자리와 배열이 절 수의 합이다`() {
        val oneClause = candidatePrefilterFor(strategyOf(StrategyDraft(requiredKeywordTerms = listOf("도로"))))
        val twoClauses =
            candidatePrefilterFor(
                strategyOf(StrategyDraft(focusCategories = listOf("기술용역"), focusRegionTerms = listOf("성남"))),
            )

        val joined = CandidatePrefilterSql.anyOf(listOf(oneClause, twoClauses))

        joined.termArrays shouldHaveSize 3
        joined.expression.count { it == '?' } shouldBe 3
        joined.expression shouldContain " OR "
    }

    /** 전건 갈래가 하나라도 들면 좁히기가 통째로 물러난다 — 식은 참이고 바인드는 없다. */
    @Test
    fun `전건 갈래가 하나라도 들면 식이 참이고 바인드가 없다`() {
        val narrowed = candidatePrefilterFor(strategyOf(StrategyDraft(requiredKeywordTerms = listOf("도로"))))

        val joined = CandidatePrefilterSql.anyOf(listOf(narrowed, candidatePrefilterFor(unnarrowedStrategy())))

        joined.expression shouldBe "true"
        joined.termArrays.shouldBeEmpty()
    }

    /**
     * 드는 갈래가 없으면 거짓이다 — 청중이 비었거나 전부 「아무 행도 없음」인 꼴이다. 둘을 함께
     * 재는 이유는 빈 목록만 보면 `AdmitsNothing` 을 전건으로 접는 변이가 초록이기 때문이다.
     */
    @Test
    fun `드는 갈래가 없으면 식이 거짓이고 바인드가 없다`() {
        val admitsNothing = candidatePrefilterFor(strategyOf(StrategyDraft()))

        listOf(CandidatePrefilterSql.anyOf(emptyList()), CandidatePrefilterSql.anyOf(listOf(admitsNothing))).forEach {
            it.expression shouldBe "false"
            it.termArrays.shouldBeEmpty()
        }
    }

    /** 「아무 행도 없음」은 OR 에서 **빠진다** — 그 갈래를 `false` 항으로 실으면 자리 수가 어긋난다. */
    @Test
    fun `아무 행도 없음 갈래는 이음에서 빠진다`() {
        val narrowed = candidatePrefilterFor(strategyOf(StrategyDraft(requiredKeywordTerms = listOf("도로"))))
        val admitsNothing = candidatePrefilterFor(strategyOf(StrategyDraft()))

        val joined = CandidatePrefilterSql.anyOf(listOf(narrowed, admitsNothing))

        joined.expression shouldBe CandidatePrefilterSql.anyOf(listOf(narrowed)).expression
        joined.termArrays shouldHaveSize 1
    }

    /** 갈래 판정은 **소진 `when` 하나**다 — 꼴 계수(E-9)와 이음이 같은 술어를 지난다. */
    @Test
    fun `갈래 판정이 세 꼴을 가른다`() {
        val narrowed = candidatePrefilterFor(strategyOf(StrategyDraft(requiredKeywordTerms = listOf("도로"))))

        CandidatePrefilterSql.shapeOf(narrowed) shouldBe PrefilterShape.NARROWED
        CandidatePrefilterSql.shapeOf(candidatePrefilterFor(unnarrowedStrategy())) shouldBe PrefilterShape.FULL_SCAN
        CandidatePrefilterSql.shapeOf(
            candidatePrefilterFor(strategyOf(StrategyDraft())),
        ) shouldBe PrefilterShape.ADMITS_NOTHING
    }

    /**
     * 어긋난 조각은 지을 수 없다 — **이 단언이 그 `require` 를 지우는 변이에서 붉는다.** 밀린
     * 바인드는 질의를 세우지 않고 **다른 것을 묻게** 만들므로(모집단 술어의 인자 자리에 낱말
     * 배열이 들어간다) 값이 지어지는 시점에 센다.
     */
    @Test
    fun `자리 수와 배열 수가 어긋난 조각은 지을 수 없다`() {
        val failure =
            shouldThrow<IllegalArgumentException> {
                PrefilterSqlFragment("position(? IN notice_title) > 0", emptyList())
            }

        failure.message!! shouldContain "1 vs 0"
    }
}
