package bidvector.adapters.evaluation

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import kotlin.io.path.readText

/**
 * chore/census-residue-origin-20261225 (계약 D-1 ~ D-6) — **재수집 잔여의 출처** 조사 질의를 이주가
 * 끝난 실 DB 에서 **읽기 역할로** 돌려, 모집단 둘의 일곱 축이 심은 표본과 같은지 잰다. 심는 자리와
 * 잠그는 축은 [RecollectionResidueOriginCensusSupport] 가 든다 — 여기는 **무엇을 재는가**만 든다.
 *
 * **질의 문자열을 이 test 가 다시 적지 않는다** — 커밋된 질의 파일에서 본문을 뽑아 그대로 돌린다
 * (`CensusReadonlyQuery.kt`). 경로 둘(이 질의와 형제)은 Gradle 이 선언 입력과 함께 넘긴다.
 */
class RecollectionResidueOriginCensusTest : RecollectionResidueOriginCensusSupport() {
    /**
     * D-1 의 등식 — 같은 씨앗에서 형제 질의를 함께 돌려 그 두 줄과 맞댄다. 수를 **못박기도** 한다:
     * 등식만으로는 두 질의가 함께 0 을 내는 세계와 갈리지 않는다.
     */
    @Test
    fun `모집단 행 수가 형제 질의의 두 줄과 같다`() {
        seedSamples()
        val census = runCensusAsReadonlyRole(censusSqlPath(CENSUS_SQL_PROPERTY))
        val sibling = runCensusAsReadonlyRole(censusSqlPath(SIBLING_SQL_PROPERTY))

        census.censusCount("$CANCEL_POP.a_rows") shouldBe 4L
        census.censusCount("$STALE_POP.a_rows") shouldBe 4L
        census.censusCount("$CANCEL_POP.a_rows") shouldBe sibling.censusCount("R5.cancel_open")
        census.censusCount("$STALE_POP.a_rows") shouldBe sibling.censusCount("R7.facts_unobserved")
    }

    /**
     * ㉠ 의 일곱 축 — 네 행의 씨앗이 축마다 갈린다. 이 모집단은 **유효 차수를 묻지 않으므로** 네 행
     * 모두 낮은 차수이고(각자 `001` 차수가 위에 있다), 그래서 ㉡ 에는 한 행도 들지 않는다.
     */
    @Test
    fun `취소공고 모집단의 일곱 축이 심은 표본과 같다`() {
        seedSamples()
        val census = runCensusAsReadonlyRole(censusSqlPath(CENSUS_SQL_PROPERTY))

        axisOf(census, CANCEL_POP, "b_created_month.") shouldBe mapOf(NOV to 1L, DEC to 3L)
        axisOf(census, CANCEL_POP, "c_first_walk_month.") shouldBe mapOf(NOV to 1L, DEC to 3L)
        axisOf(census, CANCEL_POP, "c_last_walk_month.") shouldBe mapOf(DEC to 4L)
        census.censusCount("$CANCEL_POP.c_without_raw") shouldBe 0L
        axisOf(census, CANCEL_POP, "d_walk_shape.") shouldBe mapOf(ONCE to 1L, FEW to 2L, MANY to 1L)
        axisOf(census, CANCEL_POP, "e_last_walk_vs_import.") shouldBe
            mapOf(BEFORE_IMPORT to 3L, AFTER_IMPORT to 1L)
        axisOf(census, CANCEL_POP, "f_row_from_latest_walk.") shouldBe mapOf(OTHER_WALK to 4L)
        axisOf(census, CANCEL_POP, "g_division.") shouldBe
            mapOf(CONSTRUCTION_LABEL to 3L, SERVICE_LABEL to 1L)
        axisOf(census, CANCEL_POP, "g_status.") shouldBe mapOf(OPEN to 3L, RENOTICED to 1L)
    }

    /**
     * ㉡ 의 일곱 축 — 원문이 붙지 않는 행 하나가 ⓒ ~ ⓕ 의 합을 ⓐ 보다 하나 적게 만들고, 공고 행이
     * 바로 그 마지막 걷기에서 선 행 하나가 ⓕ 의 두 어휘를 **둘 다** 세운다.
     */
    @Test
    fun `옛 행 모집단의 일곱 축이 심은 표본과 같다`() {
        seedSamples()
        val census = runCensusAsReadonlyRole(censusSqlPath(CENSUS_SQL_PROPERTY))

        axisOf(census, STALE_POP, "b_created_month.") shouldBe mapOf(NOV to 1L, DEC to 3L)
        axisOf(census, STALE_POP, "c_first_walk_month.") shouldBe mapOf(NOV to 1L, DEC to 2L)
        axisOf(census, STALE_POP, "c_last_walk_month.") shouldBe mapOf(NOV to 1L, DEC to 2L)
        census.censusCount("$STALE_POP.c_without_raw") shouldBe 1L
        axisOf(census, STALE_POP, "d_walk_shape.") shouldBe mapOf(ONCE to 1L, FEW to 1L, MANY to 1L)
        axisOf(census, STALE_POP, "e_last_walk_vs_import.") shouldBe
            mapOf(BEFORE_IMPORT to 2L, AFTER_IMPORT to 1L)
        axisOf(census, STALE_POP, "f_row_from_latest_walk.") shouldBe
            mapOf(LATEST_WALK to 1L, OTHER_WALK to 2L)
        axisOf(census, STALE_POP, "g_division.") shouldBe
            mapOf(CONSTRUCTION_LABEL to 2L, SERVICE_LABEL to 1L, NO_DIVISION to 1L)
        axisOf(census, STALE_POP, "g_status.") shouldBe mapOf(OPEN to 3L, RENOTICED to 1L)
    }

    /**
     * 모집단이 비는 날에도 **줄이 사라지지 않는다**. 이 조사가 입력을 내려는 갈림에는 「그대로 두기」가
     * 있고, 잔여가 마감으로 빠져 모집단이 비는 날이 그 갈래다 — 그날 `a_rows` 가 0 으로 나지 않고
     * 사라지면 읽는 쪽은 「0 이다」가 아니라 「절이 없다」를 본다(공유 도우미는 없는 줄에 던진다).
     * 모집단 밖의 넷만 심어 두 바깥 조인이 실제로 하는 일을 재고, ⓑ ~ ⓖ 가 **한 줄도 없음**까지 문다.
     */
    @Test
    fun `모집단이 비어도 행 수와 원문 없는 행은 0 으로 난다`() {
        seedOutsidePopulation()
        val census = runCensusAsReadonlyRole(censusSqlPath(CENSUS_SQL_PROPERTY))

        census.keys shouldBe EMPTY_POPULATION_KEYS
        census.censusCount("$CANCEL_POP.a_rows") shouldBe 0L
        census.censusCount("$STALE_POP.a_rows") shouldBe 0L
        census.censusCount("$CANCEL_POP.c_without_raw") shouldBe 0L
        census.censusCount("$STALE_POP.c_without_raw") shouldBe 0L
    }

    /**
     * 질의가 적은 상태 글자가 출하의 입찰 가능 집합과 같다 — 표본이 가르는 것(오늘의 값)과 **도메인에
     * 상태가 느는 날**은 서로를 갈음하지 않는다(형제 parity test 들과 같은 축).
     */
    @Test
    fun `조사 질의의 상태 집합이 출하의 입찰 가능 집합과 같다`() {
        val fromCensus = censusStatuses()

        fromCensus.shouldNotBeEmpty()
        fromCensus shouldBe biddableStatuses().map { it.name }.toSet()
    }

    /**
     * **내지 않는 것**(D-3) — 금지 열거가 아니라 **받는 꼴을 닫는다**. 세 칸 전부를 본다.
     *
     *  * 키: 나온 줄 전부가 `KEY_SHAPES` 의 꼴 하나에 들고, 그 꼴마다 실제로 든 줄이 있다(공허한 꼴
     *    금지). 닫힌 어휘 둘(업무구분 · 상태)은 **도메인에서** 뽑으므로 어휘가 느는 날 함께 움직인다.
     *  * 값: 기준 시각은 초까지의 시각 꼴 · 경계는 그 리터럴 그대로 · 나머지는 전부 수다.
     *  * 설명: 질의 파일에 적힌 작은따옴표 리터럴의 **집합에 든다** — 식으로 이어 붙인 값은 그 집합
     *    밖이다(파일에 그 문자열이 없다).
     *
     * 그리고 심은 **식별 값 전수**(공고번호 · 공고명 · 기관명 둘 · 기관 코드 둘 · 관측 키)를 표에서
     * 읽어 세 칸 어디에도 없음을 단언한다. 그 앞에 **비지 않음**을 먼저 재는 까닭은, 이름 칸이 비면
     * 그 값을 이어 붙인 질의도 아무것도 늘리지 않아 이 대조가 조용히 공허해지기 때문이다.
     */
    @Test
    fun `출력 세 칸이 닫힌 꼴이고 심은 식별 값이 한 칸도 실리지 않는다`() {
        seedSamples()
        val rows = runCensusRowsAsReadonlyRole(censusSqlPath(CENSUS_SQL_PROPERTY))

        rows.forEach { row -> KEY_SHAPES.count { it.matches(row.key) } shouldBe 1 }
        KEY_SHAPES.forEach { shape -> rows.any { shape.matches(it.key) } shouldBe true }
        ASOF_SHAPE.matches(rows.single { it.key == ASOF_KEY }.value) shouldBe true
        rows.single { it.key == BOUNDARY_KEY }.value shouldBe IMPORT_BOUNDARY_LABEL
        rows.filterNot { it.key.startsWith(HEADER_PREFIX) }.filterNot { COUNT_SHAPE.matches(it.value) }.shouldBeEmpty()

        val queryText = censusSqlPath(CENSUS_SQL_PROPERTY).readText()
        val literals = SINGLE_QUOTED.findAll(queryText).map { it.groupValues[1] }.toSet()
        rows.forEach { row -> literals.contains(row.note) shouldBe true }

        val names = columnOf(SEEDED_NAMES)
        names.shouldNotBeEmpty()
        names.forEach { it.shouldNotBeNull().shouldContain(SEED_MARKER) }

        val identifiers = columnOf(SEEDED_IDENTIFIERS).map { it.shouldNotBeNull() }
        val printed = rows.joinToString("\n") { "${it.key}|${it.value}|${it.note}" }
        identifiers.forEach { printed.contains(it) shouldBe false }
        queryText.contains(SEED_MARKER) shouldBe false
    }
}
