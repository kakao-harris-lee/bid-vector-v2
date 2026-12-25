package bidvector.adapters.evaluation

import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.adapters.persistence.setTextArray
import bidvector.adapters.persistence.testPolicy
import bidvector.adapters.strategy.JdbcStrategyRepository
import bidvector.procurement.NoticeId
import bidvector.sharedkernel.AccountId
import java.math.BigDecimal
import java.sql.PreparedStatement
import java.sql.Types
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/**
 * M19/19E-0 조사 질의(`tools/census/requirement-pass-set-census.sql`) test 둘의 공통 하네스.
 *
 * 나눈 축은 **무엇을 재는가**다 — [RequirementPassSetCensusTest] 는 모집단 · 날마다의 유입과 마감 ·
 * 요건이 적힌 시각에서 마감까지(계약 K-1 ~ K-4 · K-7)를, [RequirementPassSetStrategyParityTest] 는
 * 전략 축의 근사(K-5 · K-6)를 **출하 포트와의 등식**으로 잰다. 하네스를 복제하지 않고 여기 모은다:
 * 날 좌표를 두 벌로 두면 두 test 가 서로 다른 날을 보고, 그 어긋남은 조용하다.
 *
 * **시계는 한 번만 읽는다** — KST 자정에 두 번째로 읽으면 하루가 갈린다(이 저장소를 여러 번 문 flake).
 * 질의는 DB 의 `now()` 를 쓰고(읽기 통로가 인자를 받지 않는다) 이 하네스는 자기 [Instant.now] 를 쓰므로,
 * 씨앗은 경계에서 **30 분 이상** 떨어뜨려 그 둘의 차이(밀리초)가 어느 행도 가르지 못하게 둔다.
 */
abstract class RequirementPassSetCensusSupport : PersistenceTestSupport() {
    protected val now: Instant = Instant.now()

    /** 저장된 전략 행을 **출하 읽기 경로**로 되살린다 — 심은 draft 의 사본을 test 가 따로 들지 않는다. */
    protected val strategies by lazy { JdbcStrategyRepository(dataSource(), testPolicy()) }

    /** 커밋된 질의 파일을 **읽기 역할로** 돌린다(경로는 Gradle 이 선언 입력과 함께 넘긴다). */
    protected fun runCensus(): Map<String, String> =
        buildMap {
            runCensusRows().forEach { put(it.key, it.value) }
        }

    /**
     * 같은 실행의 세 칸 전부. **날을 먼저 맞댄다** — 하네스는 자기 [Instant.now] 로, 질의는 DB 의
     * `now()` 로 날을 매기므로 그 둘이 `Asia/Seoul` 자정을 사이에 두면 날 표지가 하루 밀린다. 그때는
     * 기대값 어긋남이 아니라 **사유를 든 실패**로 끝낸다(전건 `check` 가 하루 여러 번 도는 저장소다).
     */
    internal fun runCensusRows(): List<CensusRow> {
        val rows = runCensusRowsAsReadonlyRole(censusSqlPath(CENSUS_SQL_PROPERTY))
        val asof = rows.single { it.key == ASOF_KEY }.value
        val day = censusDayLabel(now, CENSUS_LABEL_ZONE)
        check(asof.startsWith(day)) {
            "두 시계가 Asia/Seoul 자정을 사이에 뒀다 — 하네스의 날 $day · 질의의 기준 시각 $asof"
        }
        return rows
    }

    /** KST 로 [daysBack] 일 전 자정 — 공유 하네스의 00:30 에서 30 분을 뺀다(띠 계산을 다시 적지 않는다). */
    protected fun kstMidnight(daysBack: Long): Instant =
        censusKstEarlyMorning(now, daysBack).minus(Duration.ofMinutes(30))

    protected fun kstAt(
        daysBack: Long,
        hours: Long,
        minutes: Long,
    ): Instant = kstMidnight(daysBack).plus(Duration.ofHours(hours)).plus(Duration.ofMinutes(minutes))

    /** 질의가 그 날에 붙이는 라벨 — 기준 시각의 날은 라벨이 아니라 [TODAY_LABEL] 이다. */
    protected fun dayLabel(daysBack: Long): String = censusDayLabel(kstMidnight(daysBack), CENSUS_LABEL_ZONE)

    /**
     * 공고 행이 **처음 적힌 시각**을 고친다 — 쓰기 경로는 그 칸을 열거하지 않으므로(서버 기본값) 이것이
     * 지난 날의 유입을 재현하는 유일한 길이다. 이 칸은 V2 의 가드 셋이 보는 축이 아니라 새 관측 키를
     * 요구하지 않는다(가드는 금액 · 하한율 · 상태 축만 본다).
     */
    protected fun craftNoticeCreatedAt(
        id: NoticeId,
        at: Instant,
    ) = craftCreatedAt(CRAFT_NOTICE_CREATED_AT, id, at)

    /** 요건 헤더가 **적힌 시각**을 고친다 — 헤더 upsert 는 `status`·`updated_at` 만 다시 쓴다. */
    protected fun craftHeaderCreatedAt(
        id: NoticeId,
        at: Instant,
    ) = craftCreatedAt(CRAFT_HEADER_CREATED_AT, id, at)

    private fun craftCreatedAt(
        sql: String,
        id: NoticeId,
        at: Instant,
    ) {
        dataSource().connection.use { connection ->
            connection.prepareStatement(sql).use { statement ->
                statement.setObject(1, at.atOffset(ZoneOffset.UTC))
                statement.setString(2, id.number.value)
                statement.setString(3, id.round.value)
                check(statement.executeUpdate() == 1) { "적힌 시각을 고친 행이 하나가 아니다: $id" }
            }
        }
    }

    /**
     * 계정 하나와 그 계정의 **현행 전략 행** 하나를 심는다. 행을 직접 적는 이유는 둘이다 — ⓐ 저장
     * 경로(`AppliedStrategy`)는 `workflow` 모듈 밖에서 지을 수 없고 ⓑ 이 test 가 재는 것은 **저장된
     * 행에서** 출하와 질의가 같은 집합을 얻는가이므로, 심기와 읽기가 같은 행 하나를 지나야 한다.
     *
     * 넘기지 않은 칸은 빈 배열과 `NULL` 이다 — 감시 규칙이 하나도 없는 전략(통과 0)이 그 꼴이다.
     *
     * **감시 축 다섯과 예산 한계 둘을 모두 받는다**(r1 vr M-1 · cr HIGH). 「감시 규칙이 비었다」의 판정은
     * 그 일곱 칸의 AND 이므로, 어느 칸이든 **그 칸 하나만 가진 전략**을 세울 수 있어야 그 항을 빼는 변이가
     * 붉는다. 그런 전략은 감시 규칙이 있으되 내릴 축은 없어 **전건이 통과한다**(제외 축은 방향이 뒤집혀,
     * 예산은 칸 비교로 갈음되지 않아 내려가지 않는다). V9 가 한 한계의 다섯 칸을 함께 NULL 이거나 함께
     * 값이게 묶으므로 원화 값과 나머지 셋을 같이 쓴다.
     *
     * [candidateLimit] 은 **분석 예산**이다 — 그 값이 있는 계정의 평가 run 은 좁히지 않고 훑으므로
     * `B.budget_run_accounts` 가 그 수를 따로 센다(G-4). 유도된 거르기는 그 값을 묻지 않는다.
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
                if (candidateLimit == null) {
                    statement.setNull(15, Types.INTEGER)
                } else {
                    statement.setInt(15, candidateLimit)
                }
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

    protected companion object {
        const val CENSUS_SQL_PROPERTY = "bidvector.census.requirementPassSetSql"

        /** 기준 시각의 날이 받는 닫힌 어휘 — 날짜가 아니다(그 날은 아직 끝나지 않았다). */
        const val TODAY_LABEL = "오늘(부분)"

        private const val CRAFT_NOTICE_CREATED_AT =
            "UPDATE notice SET created_at = ? WHERE notice_number = ? AND notice_round = ?"

        private const val CRAFT_HEADER_CREATED_AT =
            "UPDATE notice_requirement SET created_at = ? WHERE notice_number = ? AND notice_round = ?"

        /** 기준 시각의 절 표지 — 날을 먼저 맞대는 자리와 꼴 검사가 함께 쓴다. */
        const val ASOF_KEY = "A.asof"

        /** 형제 조사 질의 — 같은 술어를 두 번째로 적은 자리이고, 두 test 가 함께 맞댄다. */
        const val SIBLING_SQL_PROPERTY = "bidvector.census.requirementCandidateSql"

        private const val INSERT_STRATEGY =
            "INSERT INTO operator_strategy (account_id, revision, focus_categories, focus_region_terms, " +
                "exclude_region_terms, required_keyword_terms, exclude_keyword_terms, " +
                "min_budget_won, min_budget_currency, min_budget_vat, min_budget_provenance, " +
                "max_budget_won, max_budget_currency, max_budget_vat, max_budget_provenance, " +
                "candidate_limit) " +
                "VALUES (?, 0, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"

        private const val BUDGET_CURRENCY = "KRW"

        private const val BUDGET_VAT = "INCLUSIVE"

        private const val BUDGET_PROVENANCE = "OPERATOR_DECLARED"
    }
}
