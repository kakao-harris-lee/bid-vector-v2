package bidvector.adapters.evaluation

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import kotlin.io.path.readText

/**
 * chore/census-residue-origin-20261225 (계약 D-1 ~ D-6) · 날짜 축 둘은
 * chore/census-residue-registered-20261226 (계약 D-1 ~ D-6) — **재수집 잔여의 출처** 조사 질의를 이주가
 * 끝난 실 DB 에서 **읽기 역할로** 돌려, 모집단 둘의 아홉 축이 심은 표본과 같은지 잰다. 심는 자리와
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
     * ㉠ 의 날짜 축 둘 — ⓗ 가 창의 **네 자리를 모두** 받고 ⓘ 는 같은 네 행에서 「값 없음」둘과
     * 「꼴이 다름」하나를 받는다. 두 표가 서로 다른 것이 **두 키를 맞바꾼 질의**를 잡는 자리다.
     *
     * ⓗ 의 「값 없음」· 「꼴이 다름」이 **0 으로도 난다** — 그 줄이 사라지면 이 등식이 먼저 붉는다.
     */
    @Test
    fun `취소공고 모집단의 날짜 축 둘이 심은 표본과 같다`() {
        seedSamples()
        val census = runCensusAsReadonlyRole(censusSqlPath(CENSUS_SQL_PROPERTY))

        axisOf(census, CANCEL_POP, REGISTERED_AXIS) shouldBe
            mapOf(
                ABSENT_KEY to 0L,
                MALFORMED_KEY to 0L,
                windowKey(BEFORE_WINDOW) to 1L,
                windowKey(INSIDE_WINDOW) to 1L,
                windowKey(WINDOW_END_DAY) to 1L,
                windowKey(AFTER_WINDOW) to 1L,
                dayKey(D_BEFORE_WINDOW) to 1L,
                dayKey(D_WINDOW_FIRST) to 1L,
                dayKey(D_WINDOW_END_DAY) to 1L,
                dayKey(D_AFTER_WINDOW) to 1L,
            )
        axisOf(census, CANCEL_POP, POSTED_AXIS) shouldBe
            mapOf(
                ABSENT_KEY to 2L,
                MALFORMED_KEY to 1L,
                windowKey(AFTER_WINDOW) to 1L,
                dayKey(D_AFTER_WINDOW_MIDNIGHT) to 1L,
            )
    }

    /**
     * ㉡ 의 날짜 축 둘 — 「값 없음」의 갈래 셋(키 없음 · 객체가 아닌 원문 · 승자 원문 없음)이 세 행에
     * 하나씩 서고, 남은 한 행이 ⓗ 에서는 창 안, ⓘ 에서는 달력에 없는 날이다.
     *
     * `S-AFTER` 의 **승자가 아닌** 원문에는 멀쩡한 날이 실려 있다 — 질의가 그 원문을 읽으면 「값 없음」
     * 이 하나 줄고 날 줄이 하나 늘어 두 표가 함께 붉는다.
     */
    @Test
    fun `옛 행 모집단의 날짜 축 둘이 심은 표본과 같다`() {
        seedSamples()
        val census = runCensusAsReadonlyRole(censusSqlPath(CENSUS_SQL_PROPERTY))

        axisOf(census, STALE_POP, REGISTERED_AXIS) shouldBe
            mapOf(
                ABSENT_KEY to 3L,
                MALFORMED_KEY to 0L,
                windowKey(INSIDE_WINDOW) to 1L,
                dayKey(D_WINDOW_LAST_INSIDE) to 1L,
            )
        axisOf(census, STALE_POP, POSTED_AXIS) shouldBe mapOf(ABSENT_KEY to 3L, MALFORMED_KEY to 1L)
    }

    /**
     * 창의 두 끝이 **출력에 난다** — 그 리터럴을 하루 옮기면 ⓗ · ⓘ 의 자리가 통째로 움직이므로 값
     * 자체를 못박는다(`R.import_boundary` 와 같은 축). 모집단이 비어도 나는 줄이라 씨앗을 밖에만 둔다.
     */
    @Test
    fun `재수집이 물은 날들의 두 끝이 리터럴 그대로 난다`() {
        seedOutsidePopulation()
        val census = runCensusAsReadonlyRole(censusSqlPath(CENSUS_SQL_PROPERTY))

        census[WINDOW_OPENS_KEY] shouldBe WINDOW_OPENS_LABEL
        census[WINDOW_LAST_DAY_KEY] shouldBe WINDOW_LAST_DAY_LABEL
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
