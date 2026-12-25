package bidvector.adapters.evaluation

import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.adapters.persistence.setTextArray
import bidvector.sharedkernel.AccountId
import java.math.BigDecimal
import java.sql.PreparedStatement
import java.sql.Types

/**
 * 계정 하나와 그 계정의 **현행 전략 행** 하나를 심는 하네스 — 전략 축을 실 DB 에서 재는 test 들이
 * 함께 쓴다(M19/19E-0 의 조사 질의 하네스가 세운 자리를 19E-1 이 올려 공유로 만들었다).
 *
 * 행을 직접 적는 이유는 둘이다 — ⓐ 저장 경로(`AppliedStrategy`)는 `workflow` 모듈 밖에서 지을 수
 * 없고 ⓑ 이 test 들이 재는 것은 **저장된 행에서** 출하 읽기와 좁히기가 같은 집합을 얻는가이므로,
 * 심기와 읽기가 같은 행 하나를 지나야 한다.
 *
 * 사본을 두지 않는 사유는 형제 하네스들의 그것과 같다 — 심는 법이 두 벌이 되면 두 test 가 서로 다른
 * 행을 본다.
 */
abstract class StrategyRowSupport : PersistenceTestSupport() {
    /**
     * 넘기지 않은 칸은 빈 배열과 `NULL` 이다 — 감시 규칙이 하나도 없는 전략(통과 0)이 그 꼴이다.
     *
     * **감시 축 다섯과 예산 한계 둘을 모두 받는다**. 「감시 규칙이 비었다」의 판정은 그 일곱 칸의
     * AND 이므로, 어느 칸이든 **그 칸 하나만 가진 전략**을 세울 수 있어야 그 항을 빼는 변이가 붉는다.
     * 그런 전략은 감시 규칙이 있으되 내릴 축은 없어 **전건이 통과한다**(제외 축은 방향이 뒤집혀,
     * 예산은 칸 비교로 갈음되지 않아 내려가지 않는다). V9 가 한 한계의 다섯 칸을 함께 NULL 이거나
     * 함께 값이게 묶으므로 원화 값과 나머지 셋을 같이 쓴다.
     *
     * [candidateLimit] 은 **분석 예산**이고 [maxActiveBids] 는 **여력 상한**이다. 둘은 평가 러너가
     * 그 계정의 run 을 세우는가를 가르는 값이고(상한이 없으면 평가는 그 계정을 건너뛴다), 유도된
     * 거르기는 **둘 다 묻지 않는다** — 그래서 상한 없는 계정을 씨앗에 두면 「평가 러너처럼 계정을
     * 고른다」는 변이가 붉는다(M19/19E E-3 · 우회 3).
     */
    @Suppress("LongParameterList")
    protected fun seedStrategy(
        login: String,
        focusCategories: List<String> = emptyList(),
        focusRegionTerms: List<String> = emptyList(),
        excludeRegionTerms: List<String> = emptyList(),
        requiredKeywordTerms: List<String> = emptyList(),
        excludeKeywordTerms: List<String> = emptyList(),
        minBudgetWon: Long? = null,
        maxBudgetWon: Long? = null,
        candidateLimit: Int? = null,
        maxActiveBids: Int? = null,
    ): AccountId {
        val account = seedAccount(login)
        dataSource().connection.use { connection ->
            connection.prepareStatement(INSERT_STRATEGY).use { statement ->
                statement.setLong(1, account.value)
                statement.setTextArray(2, focusCategories)
                statement.setTextArray(3, focusRegionTerms)
                statement.setTextArray(4, excludeRegionTerms)
                statement.setTextArray(5, requiredKeywordTerms)
                statement.setTextArray(6, excludeKeywordTerms)
                statement.bindBudget(7, minBudgetWon)
                statement.bindBudget(11, maxBudgetWon)
                statement.bindCount(15, candidateLimit)
                statement.bindCount(16, maxActiveBids)
                check(statement.executeUpdate() == 1) { "전략 행이 하나 심기지 않았다" }
            }
        }
        return account
    }

    /** 한 예산 한계의 묶인 네 칸 — V9 가 함께 NULL 이거나 함께 값이게 묶는다. */
    private fun PreparedStatement.bindBudget(
        index: Int,
        won: Long?,
    ) {
        if (won == null) {
            setNull(index, Types.NUMERIC)
        } else {
            setBigDecimal(index, BigDecimal.valueOf(won))
        }
        setString(index + 1, won?.let { BUDGET_CURRENCY })
        setString(index + 2, won?.let { BUDGET_VAT })
        setString(index + 3, won?.let { BUDGET_PROVENANCE })
    }

    private fun PreparedStatement.bindCount(
        index: Int,
        value: Int?,
    ) {
        if (value == null) setNull(index, Types.INTEGER) else setInt(index, value)
    }
}

private const val INSERT_STRATEGY =
    "INSERT INTO operator_strategy (account_id, revision, focus_categories, focus_region_terms, " +
        "exclude_region_terms, required_keyword_terms, exclude_keyword_terms, " +
        "min_budget_won, min_budget_currency, min_budget_vat, min_budget_provenance, " +
        "max_budget_won, max_budget_currency, max_budget_vat, max_budget_provenance, " +
        "candidate_limit, max_active_bids) " +
        "VALUES (?, 0, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"

private const val BUDGET_CURRENCY = "KRW"

private const val BUDGET_VAT = "INCLUSIVE"

private const val BUDGET_PROVENANCE = "OPERATOR_DECLARED"
