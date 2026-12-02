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
