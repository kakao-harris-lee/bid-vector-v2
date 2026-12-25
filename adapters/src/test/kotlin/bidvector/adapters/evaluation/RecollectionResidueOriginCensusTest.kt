package bidvector.adapters.evaluation

import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.adapters.persistence.noticeObservation
import bidvector.procurement.BusinessDivision
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeKind
import bidvector.procurement.NoticeStatus
import bidvector.procurement.ObservationKey
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceEndpoint
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.io.path.readText

/**
 * chore/census-residue-origin-20261225 (계약 D-1 ~ D-6) — **재수집 잔여의 출처** 조사 질의를 이주가
 * 끝난 실 DB 에서 **읽기 역할로** 돌려, 모집단 둘의 일곱 축이 심은 표본과 같은지 잰다.
 *
 * **빈 표에서 초록인 test 를 두지 않는다** — 질의가 아무것도 세지 않아도 빈 표에서는 0 == 0 이다.
 * 그래서 두 모집단 **모두에** 씨앗을 두고 단언은 **줄 전체의 등식**이다(하한이 아니다). 잠그는 축:
 *
 *  * **달의 출처** — 처음 선 달(`created_at`) · 가장 이른 걷기 · 가장 늦은 걷기가 서로 **다른 달**을
 *    가리키는 행을 둔다. 한 축의 출처를 다른 칸으로 바꾸는 변이가 그 등식에서 붉는다.
 *  * **서울 시각의 달 경계** — KST 12-01 00:20 · 00:30(UTC 로는 11-30)인 시각을 처음 선 때와 걷기
 *    양쪽에 둔다. 띠를 걷으면 그 행이 전달로 간다.
 *  * **반입 경계** — 경계의 앞 · 뒤 · **경계와 같은 시각**. 부등호를 뒤집는 변이가 가운데에서 붉는다.
 *  * **원문 수의 꼴 셋**과 **원문이 하나도 붙지 않는 행**(마스킹으로 만든다).
 *  * **모집단 술어** — 모집단 밖의 행 넷(취소가 아닌 종류 · 관측된 행 · 마감 지남 · 입찰 못 할 상태)과
 *    낮은 차수(㉠ 의 네 행이 그 자리다).
 *
 * **시각은 고정 리터럴이다.** 질의가 든 반입 경계가 리터럴이므로 걷기와 처음 선 때도 그 둘레의 고정
 * 시각으로 둔다 — 마감만 기준 시각에서 센 상대값이다(질의는 DB 의 `now()` 를, 이 하네스는 자기
 * [Instant.now] 를 쓰므로 그 둘의 밀리초 차이가 어느 행도 가르지 못하게 넉넉히 떨어뜨린다).
 *
 * **질의 문자열을 이 test 가 다시 적지 않는다** — 커밋된 질의 파일에서 본문을 뽑아 그대로 돌린다
 * (`CensusReadonlyQuery.kt`). 경로 둘(이 질의와 형제)은 Gradle 이 선언 입력과 함께 넘긴다.
 */
class RecollectionResidueOriginCensusTest : PersistenceTestSupport() {
    private val now: Instant = Instant.now()

    /** 마감 — 기준 시각에서 넉넉히 뒤다(두 시계의 밀리초 차이가 어느 행도 가르지 못한다). */
    private val openDeadline: Instant get() = now.plus(Duration.ofDays(40))

    /** 마감이 이미 지난 행 — 후보 술어의 반개구간이 떨군다. */
    private val expiredDeadline: Instant get() = now.minus(Duration.ofDays(2))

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
     * 모두 낮은 차수이고(각자 마감이 지난 `001` 이 위에 있다), 그래서 ㉡ 에는 한 행도 들지 않는다.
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
     *  * 키: 나온 줄 전부가 [KEY_SHAPES] 의 꼴 하나에 들고, 그 꼴마다 실제로 든 줄이 있다(공허한 꼴
     *    금지). 닫힌 어휘 둘(업무구분 · 상태)은 **도메인에서** 뽑으므로 어휘가 느는 날 함께 움직인다.
     *  * 값: 기준 시각은 초까지의 시각 꼴 · 경계는 그 리터럴 그대로 · 나머지는 전부 수다.
     *  * 설명: 질의 파일에 적힌 작은따옴표 리터럴의 **집합에 든다** — 식으로 이어 붙인 값은 그 집합
     *    밖이다(파일에 그 문자열이 없다).
     *
     * 심은 공고번호는 접두사 하나를 공유한다([SEED_NUMBER_PREFIX]) — 그 글자가 **세 칸 어디에도,
     * 질의 파일에도** 없다.
     */
    @Test
    fun `출력 세 칸이 닫힌 꼴이고 심은 공고번호가 한 칸도 실리지 않는다`() {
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

        val printed = rows.joinToString("\n") { "${it.key}|${it.value}|${it.note}" }
        printed.contains(SEED_NUMBER_PREFIX) shouldBe false
        queryText.contains(SEED_NUMBER_PREFIX) shouldBe false
    }

    private fun seedSamples() {
        seedCancelPopulation()
        seedStalePopulation()
        seedOutsidePopulation()
    }

    /**
     * ㉠ 의 네 행 — 전부 「공고 행은 열림인데 가장 늦은 원문이 취소공고」다. 운영에 남은 행이 그
     * 모양인 것은 그 원문이 **공고 종류가 계약에 등재되기 전에** 걸렸기 때문이고, 여기서는 취소 원문을
     * 공고 행에 반영하지 않고 **원문만** 더해 같은 모양을 만든다(반영하면 상태가 취소로 가 모집단에서
     * 빠진다).
     */
    private fun seedCancelPopulation() {
        val nov = seedLowerRoundCandidate("$SEED_NUMBER_PREFIX-C-NOV", CONSTRUCTION, W_NOV_20)
        walk(nov, W_DEC_13, NoticeKind.CANCELLED)
        craftFirstSeenAt(nov, C_NOV_19)

        val edge = seedLowerRoundCandidate("$SEED_NUMBER_PREFIX-C-EDGE", SERVICE, W_DEC_01)
        walk(edge, IMPORT_AT, NoticeKind.CANCELLED)
        craftFirstSeenAt(edge, W_DEC_01)

        val after = seedLowerRoundCandidate("$SEED_NUMBER_PREFIX-C-AFTER", CONSTRUCTION, W_DEC_02)
        updateNoticeColumn(after, STATUS_COLUMN, NoticeStatus.Renoticed.name, W_DEC_09)
        walk(after, W_DEC_14)
        walk(after, W_AFTER_IMPORT, NoticeKind.CANCELLED)
        craftFirstSeenAt(after, C_DEC_17)

        val once = seedLowerRoundCandidate("$SEED_NUMBER_PREFIX-C-ONCE", CONSTRUCTION, W_NOV_28)
        maskWalk(walk(once, W_NOV_28))
        walk(once, W_DEC_01_EARLY, NoticeKind.CANCELLED)
        craftFirstSeenAt(once, C_DEC_17)
    }

    /**
     * ㉡ 의 네 행 — 유효 차수의 열린 후보이고 관측 표지가 거짓이다(심은 행의 기본 모양이다). 차수를
     * 하나만 두어 넷 다 유효 차수다.
     */
    private fun seedStalePopulation() {
        val nov = seedTopCandidate("$SEED_NUMBER_PREFIX-S-NOV", CONSTRUCTION, W_NOV_20)
        craftFirstSeenAt(nov, C_NOV_19)

        val edge = seedTopCandidate("$SEED_NUMBER_PREFIX-S-EDGE", SERVICE, W_DEC_01)
        walk(edge, IMPORT_AT)
        craftFirstSeenAt(edge, W_DEC_01)

        val after = seedTopCandidate("$SEED_NUMBER_PREFIX-S-AFTER", CONSTRUCTION, W_DEC_02)
        updateNoticeColumn(after, STATUS_COLUMN, NoticeStatus.Renoticed.name, W_DEC_09)
        walk(after, W_DEC_14)
        walk(after, W_AFTER_IMPORT)
        craftFirstSeenAt(after, C_DEC_17)

        val noRaw = seedTopCandidate("$SEED_NUMBER_PREFIX-S-NORAW", null, W_DEC_14)
        maskWalk(walk(noRaw, W_DEC_14))
        craftFirstSeenAt(noRaw, C_DEC_17)
    }

    /**
     * 모집단 **밖**의 넷 — 술어마다 하나씩 떨어진다. 취소 종류가 아닌 행은 ㉠ 의 종류 비교가, 나머지
     * 셋은 ㉡ 의 관측 표지 · 마감 반개구간 · 상태 집합이 떨군다.
     */
    private fun seedOutsidePopulation() {
        val other = seedLowerRoundCandidate("$SEED_NUMBER_PREFIX-X-OTHER", CONSTRUCTION, W_DEC_02)
        walk(other, W_DEC_14, NoticeKind.REGISTERED)

        markFactsObserved(seedTopCandidate("$SEED_NUMBER_PREFIX-X-OBSERVED", CONSTRUCTION, W_DEC_14))
        seedNotice("$SEED_NUMBER_PREFIX-X-PAST", observedAt = W_DEC_14, deadlineAt = expiredDeadline)

        val cancelled = seedTopCandidate("$SEED_NUMBER_PREFIX-X-CANCELLED", CONSTRUCTION, W_DEC_14)
        updateNoticeColumn(cancelled, STATUS_COLUMN, NoticeStatus.Cancelled.name, W_AFTER_IMPORT)
    }

    /** 유효 차수의 열린 후보 하나 — 차수를 하나만 두므로 그 행이 곧 수집된 최고 차수다. */
    private fun seedTopCandidate(
        number: String,
        division: BusinessDivision?,
        firstWalk: Instant,
    ): NoticeId = seedNotice(number, observedAt = firstWalk, deadlineAt = openDeadline, businessDivision = division)

    /**
     * 열린 후보 하나와, 그 위의 **마감이 지난 `001` 차수**. 위 차수가 서면 이 행은 유효 차수가 아니라서
     * ㉡ 에서 빠지고 ㉠ 에는 그대로 든다 — 두 모집단의 차수 축을 가르는 씨앗이다.
     */
    private fun seedLowerRoundCandidate(
        number: String,
        division: BusinessDivision,
        firstWalk: Instant,
    ): NoticeId {
        val id = seedTopCandidate(number, division, firstWalk)
        seedNotice(number, observedAt = firstWalk, round = HIGHER_ROUND, deadlineAt = expiredDeadline)
        return id
    }

    /**
     * 걷기 하나 — **공고 행을 건드리지 않고 원문만** 더한다. [kind] 를 주면 공고 종류를 실은 원문이고,
     * 그 종류가 공고 행에 반영되지 않은 세계(계약 등재 전의 걷기)가 그 모양이다.
     *
     * 같은 재료는 같은 관측 키를 내고 적재는 멱등이므로(`ON CONFLICT DO NOTHING`), 이미 심은 걷기의
     * 키를 집는 데에도 그대로 쓴다.
     */
    private fun walk(
        id: NoticeId,
        at: Instant,
        kind: NoticeKind? = null,
    ): ObservationKey = appendRawObservation(observationOf(id, at, kind))

    private fun observationOf(
        id: NoticeId,
        at: Instant,
        kind: NoticeKind?,
    ): RawNoticeObservation =
        if (kind == null) {
            noticeObservation(id, at)
        } else {
            RawNoticeObservation.of(
                mapOf(
                    RawKey("bidNtceNo") to id.number.value,
                    RawKey("bidNtceOrd") to id.round.value,
                    RawKey("ntceKindNm") to kind.label,
                ),
                SourceEndpoint.NOTICE_LIST,
                at,
            )
        }

    /** 공고 행이 **처음 선 때** — 쓰기 경로가 그 칸을 열거하지 않으므로(서버 기본값) 이것이 유일한 길이다. */
    private fun craftFirstSeenAt(
        id: NoticeId,
        at: Instant,
    ) = craft(CRAFT_FIRST_SEEN_AT, at.atOffset(ZoneOffset.UTC), id.round.value, id.number.value)

    /** 걷기 하나를 마스킹한다 — 그 뒤로 이 질의의 거르기가 그 원문을 보지 못한다(표지는 한 번만 간다). */
    private fun maskWalk(key: ObservationKey) = craft(MASK_WALK, key.value)

    /** 관측 표지를 참으로 올린다 — 공고 사실을 싣지 않고 표지만 세우는 경로가 출하에 없다. */
    private fun markFactsObserved(id: NoticeId) = craft(MARK_FACTS_OBSERVED, id.number.value, id.round.value)

    /**
     * 하네스가 손으로 고치는 칸 하나 — 고친 행이 하나가 아니면 던진다. 세 자리가 **한 함수**를 쓰는
     * 것은 같은 절차의 사본을 두지 않기 위해서다.
     */
    private fun craft(
        sql: String,
        vararg binds: Any,
    ) {
        dataSource().connection.use { connection ->
            connection.prepareStatement(sql).use { statement ->
                binds.forEachIndexed { index, value -> statement.setObject(index + 1, value) }
                check(statement.executeUpdate() == 1) { "손으로 고친 행이 하나가 아니다: $sql" }
            }
        }
    }

    private companion object {
        private const val CENSUS_SQL_PROPERTY = "bidvector.census.recollectionResidueOriginSql"

        /** 형제 질의 — 같은 모집단을 처음 적은 자리이고, D-1 의 등식이 그 파일을 읽는다. */
        private const val SIBLING_SQL_PROPERTY = "bidvector.census.recollectionResidueSql"

        /** 심은 공고번호가 공유하는 접두사 — 열거를 두지 않으려고 글자 하나로 묶는다. */
        private const val SEED_NUMBER_PREFIX = "ORG"

        private const val CANCEL_POP = "cancel_open"

        private const val STALE_POP = "unobserved"

        private const val HIGHER_ROUND = "001"

        private const val STATUS_COLUMN = "status"

        private const val ASOF_KEY = "R.asof"

        private const val BOUNDARY_KEY = "R.import_boundary"

        private const val HEADER_PREFIX = "R."

        private val CONSTRUCTION = BusinessDivision.CONSTRUCTION

        private val SERVICE = BusinessDivision.SERVICE

        private val CONSTRUCTION_LABEL = CONSTRUCTION.label

        private val SERVICE_LABEL = SERVICE.label

        private const val NO_DIVISION = "(없음)"

        private val OPEN = NoticeStatus.Open.name

        private val RENOTICED = NoticeStatus.Renoticed.name

        private const val NOV = "2026-11"

        private const val DEC = "2026-12"

        private const val ONCE = "1회"

        private const val FEW = "2~3회"

        private const val MANY = "4회 이상"

        private const val BEFORE_IMPORT = "반입 앞 또는 같음"

        private const val AFTER_IMPORT = "반입 뒤"

        private const val LATEST_WALK = "그 걷기에서"

        private const val OTHER_WALK = "다른 걷기에서"

        /** 질의가 든 반입 경계의 라벨(KST) — 그 리터럴을 바꾸는 변이가 이 등식에서 붉는다. */
        private const val IMPORT_BOUNDARY_LABEL = "2026-12-18 03:52"

        /** 질의가 든 경계와 **같은 시각** — ⓔ 의 부등호를 뒤집는 변이가 이 씨앗에서 갈린다. */
        private val IMPORT_AT: Instant = Instant.parse("2026-12-17T18:52:00Z")

        /** 그 반입 뒤의 걷기(KST 12-18 05:50) — 그날 재수집의 창 안이다. */
        private val W_AFTER_IMPORT: Instant = Instant.parse("2026-12-17T20:50:00Z")

        private val W_NOV_20: Instant = Instant.parse("2026-11-19T15:30:00Z")

        private val W_NOV_28: Instant = Instant.parse("2026-11-27T15:30:00Z")

        /** KST 12-01 00:20 — **UTC 로는 11-30** 이다(달 라벨의 띠를 가르는 씨앗, 걷기 쪽). */
        private val W_DEC_01_EARLY: Instant = Instant.parse("2026-11-30T15:20:00Z")

        /** KST 12-01 00:30 — 같은 띠 축을 처음 선 때와 걷기 양쪽에서 쓴다. */
        private val W_DEC_01: Instant = Instant.parse("2026-11-30T15:30:00Z")

        private val W_DEC_02: Instant = Instant.parse("2026-12-01T15:30:00Z")

        private val W_DEC_09: Instant = Instant.parse("2026-12-08T15:30:00Z")

        private val W_DEC_13: Instant = Instant.parse("2026-12-12T15:35:00Z")

        private val W_DEC_14: Instant = Instant.parse("2026-12-13T15:30:00Z")

        private val C_NOV_19: Instant = Instant.parse("2026-11-19T01:00:00Z")

        private val C_DEC_17: Instant = Instant.parse("2026-12-17T01:00:00Z")

        private const val CRAFT_FIRST_SEEN_AT =
            "UPDATE notice SET created_at = ? WHERE notice_round = ? AND notice_number = ?"

        private const val MASK_WALK =
            "UPDATE raw_observation SET pii_masked_at = now() WHERE observation_key = ?"

        private const val MARK_FACTS_OBSERVED =
            "UPDATE notice SET notice_facts_observed = TRUE WHERE notice_number = ? AND notice_round = ?"

        private const val POP_SHAPE = "(cancel_open|unobserved)"

        private const val MONTH_SHAPE = """\d{4}-\d{2}"""

        /** 닫힌 어휘 둘은 **도메인에서** 뽑는다 — 라벨·상태가 느는 날 이 꼴도 함께 움직인다. */
        private val DIVISION_SHAPE =
            (BusinessDivision.entries.map { it.label } + Regex.escape(NO_DIVISION)).joinToString("|")

        private val STATUS_SHAPE = biddableStatuses().joinToString("|") { it.name }

        private val KEY_SHAPES =
            listOf(
                Regex("""^\Q$ASOF_KEY\E$"""),
                Regex("""^\Q$BOUNDARY_KEY\E$"""),
                Regex("""^$POP_SHAPE\.a_rows$"""),
                Regex("""^$POP_SHAPE\.b_created_month\.$MONTH_SHAPE$"""),
                Regex("""^$POP_SHAPE\.c_first_walk_month\.$MONTH_SHAPE$"""),
                Regex("""^$POP_SHAPE\.c_last_walk_month\.$MONTH_SHAPE$"""),
                Regex("""^$POP_SHAPE\.c_without_raw$"""),
                Regex("""^$POP_SHAPE\.d_walk_shape\.($ONCE|$FEW|$MANY)$"""),
                Regex("""^$POP_SHAPE\.e_last_walk_vs_import\.($BEFORE_IMPORT|$AFTER_IMPORT)$"""),
                Regex("""^$POP_SHAPE\.f_row_from_latest_walk\.($LATEST_WALK|$OTHER_WALK)$"""),
                Regex("""^$POP_SHAPE\.g_division\.($DIVISION_SHAPE)$"""),
                Regex("""^$POP_SHAPE\.g_status\.($STATUS_SHAPE)$"""),
            )

        private val ASOF_SHAPE = Regex("""^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$""")

        private val COUNT_SHAPE = Regex("""^\d+$""")

        private val SINGLE_QUOTED = Regex("'([^']*)'")

        /** 한 축의 줄 전수를 「어휘 → 수」로 — 접두사를 지운 나머지가 그 축의 어휘다. */
        private fun axisOf(
            census: Map<String, String>,
            pop: String,
            axis: String,
        ): Map<String, Long> {
            val prefix = "$pop.$axis"
            return census
                .filterKeys { it.startsWith(prefix) }
                .mapKeys { it.key.removePrefix(prefix) }
                .mapValues { it.value.toLong() }
        }

        /** 질의가 상태 글자를 적은 **그 한 줄**에서 집합을 뽑는다(줄이 하나가 아니면 던진다). */
        private fun censusStatuses(): Set<String> {
            val lines = censusSqlPath(CENSUS_SQL_PROPERTY).readText().lines()
            return censusStatusLiterals(lines.single { it.contains(CENSUS_STATUS_IN_MARKER) })
        }
    }
}
