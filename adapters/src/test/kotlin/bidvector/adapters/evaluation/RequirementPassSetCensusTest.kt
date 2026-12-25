package bidvector.adapters.evaluation

import bidvector.adapters.qualification.JdbcRequirementStore
import bidvector.procurement.Agency
import bidvector.procurement.AgencyName
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.NoticeStatus
import bidvector.procurement.NoticeTitle
import bidvector.qualification.RequirementCollection
import bidvector.sharedkernel.NoticeRound
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import kotlin.io.path.readText

/**
 * M19/19E-0 — 착수 실측 질의의 **모집단 · 날마다의 유입과 마감 · 요건이 적힌 시각에서 마감까지**
 * (계약 K-1 ~ K-4)와 **무엇을 내지 않는가**(K-7)를 이주가 끝난 실 DB 에서 **읽기 역할로** 잰다.
 * 전략 축(K-5 · K-6)은 [RequirementPassSetStrategyParityTest] 가 출하 포트와의 등식으로 잰다.
 *
 * **빈 표에서 초록인 test 를 두지 않는다** — 질의가 아무것도 세지 않아도 빈 표에서는 0 == 0 이다.
 * 그래서 경계의 **양쪽**에 씨앗을 둔다: 날의 경계(KST 자정 앞뒤) · 창의 경계(마감 − 적힌 시각이
 * 창 일수와 **같은** 행과 1 초 넘는 행) · 구간 다섯의 끝점 · 오후 평가 시각의 앞뒤.
 *
 * **질의 문자열을 이 test 가 다시 적지 않는다** — 커밋된 파일에서 본문을 뽑아 그대로 돌린다
 * (`CensusReadonlyQuery.kt`). 경로는 Gradle 이 **선언 입력과 함께** 넘긴다: 걸지 않으면 질의만 고친
 * 실행에서 task 가 UP-TO-DATE 로 건너뛰어 그 변경을 아무도 보지 못한다.
 *
 * **세 칸을 모두 읽는다**(r1 vr H-1 · G-5). 앞 판은 두 칸만 읽고 「값이 설명 칸으로 가는 길은 리터럴
 * 뿐이라 파일 검사가 닫는다」고 적었는데 **그 문장이 거짓이었다** — 설명을 식으로 이어 붙이면
 * (`|| (SELECT string_agg(…))`) 심은 값은 파일 문면에 나타나지 않는다. 지금은 설명 칸의 값이 질의
 * 파일에 적힌 작은따옴표 리터럴의 **집합에 들어야** 하므로, 식으로 만든 값은 그 집합 밖이라 붉고
 * 리터럴로 적은 값은 파일 검사에 걸린다(두 검사가 두 길을 각각 닫는다).
 */
class RequirementPassSetCensusTest : RequirementPassSetCensusSupport() {
    /**
     * 질의가 적은 상태 글자가 출하의 입찰 가능 집합과 같다 — 표본이 가르는 것(오늘의 값)과 **도메인에
     * 상태가 느는 날**은 서로를 갈음하지 않는다(형제 질의들과 같은 축).
     */
    @Test
    fun `조사 질의의 상태 집합이 출하의 입찰 가능 집합과 같다`() {
        val fromCensus = censusStatuses(censusSqlPath(CENSUS_SQL_PROPERTY))

        fromCensus.shouldNotBeEmpty()
        fromCensus shouldBe biddableStatuses().map { it.name }.toSet()
    }

    /**
     * 창 일수가 **형제 질의와 같다**. 운영 argv 와의 등식은 그 형제가 지므로
     * (`RequirementCandidateCensusParityTest` 가 등록부에서 뽑아 맞댄다) 여기서는 그 사슬에 이어
     * 붙인다 — 등록부 뽑기를 두 번째로 적지 않는다. 한쪽만 고치면 이 등식이, 둘 다 고치면 형제의
     * 등식이 붉는다.
     *
     * 뽑기의 앵커가 다르다: 이 질의는 창 간격 말고도 구간 간격(24 시간 · 3 일 · 7 일)을 쓰므로
     * 창만 `AS span` 으로 이름을 달아 그 자리를 **하나로** 못박는다.
     */
    @Test
    fun `조사 질의의 창 일수가 형제 질의와 같다`() {
        val mine = windowDaysIn(censusSqlPath(CENSUS_SQL_PROPERTY), WINDOW_SPAN)
        val sibling = windowDaysIn(censusSqlPath(SIBLING_SQL_PROPERTY), SIBLING_WINDOW)

        mine shouldBe sibling
    }

    /**
     * 수집 모집단이 형제 질의의 「좁힌 뒤」와 **같은 DB · 같은 씨앗에서 같다** — 같은 술어를 세 번째로
     * 옮겨 적은 자리의 잠금이다. 평가 모집단은 **창의 상한이 없어** 그보다 넓고, 그 차이를 내는 씨앗
     * (창 밖 하나)이 있어야 두 수의 구분이 공허하지 않다.
     */
    @Test
    fun `수집 모집단이 형제 질의의 좁힌 뒤와 같고 평가 모집단이 그보다 넓다`() {
        seedPopulationSamples()
        val census = runCensus()
        val sibling = runCensusAsReadonlyRole(censusSqlPath(SIBLING_SQL_PROPERTY))

        census.censusCount("B.collect_pop") shouldBe 2L
        census.censusCount("B.eval_pop") shouldBe 3L
        census.censusCount("B.collect_pop") shouldBeGreaterThan 0L
        census.censusCount("B.eval_pop") shouldBeGreaterThan census.censusCount("B.collect_pop")
        census.censusCount("B.collect_pop") shouldBe sibling.censusCount("B.after")
    }

    /**
     * 날마다의 유입과 마감(K-3) — 칸 전수를 **0 이 아닌 칸의 집합**으로 맞댄다. 날 하나를 옮기거나
     * 창의 끝을 옮기는 변이가 여기서 붉는다.
     *
     * 씨앗이 드는 자리(기준 시각의 날에서 센 것):
     *
     * | 씨앗 | 적힌 시각 | 마감 | 드는 칸 |
     * | --- | --- | --- | --- |
     * | `ARR-3` | 3 일 전 00:30 | +10 일 | 유입 3 일 전 |
     * | `ARR-CLOSED` | 5 일 전 00:30 | +1 일 | 유입 5 일 전 · 마감 4 일 전 |
     * | `SLID-2` | 6 일 전 00:30 | +34 일 | 미끄러져 듦 2 일 전 |
     * | `MID-1` | 1 일 전 **자정** | +5 일 | 유입 1 일 전(아래 끝을 품는다) |
     * | `MID-0` | 오늘 **자정** | +5 일 | 유입 오늘(부분)(위 끝을 품지 않는다) |
     * | `WIN-IN` | 4 일 전 00:30 | **+창 일수** | 유입 4 일 전 |
     * | `WIN-OUT` | 4 일 전 00:30 | 창 일수 **+1 초** | 유입 아님 · 미끄러져 듦 4 일 전 |
     * | `REVERSED` | 1 일 전 자정 | −1 일 | 어느 칸에도 들지 않는다 |
     * | `CANCELLED` | 3 일 전 00:30 | +1 일 | 상태 때문에 빠진다 |
     * | `STALE/001` | 3 일 전 00:30 | +1 일 | 유입 3 일 전 · 마감 2 일 전(`/000` 은 낡은 차수라 빠진다) |
     */
    @Test
    fun `날마다의 유입과 마감이 심은 표본과 같다`() {
        seedInflowSamples()
        val census = runCensus()

        val expected =
            mapOf(
                "C.arrived.${dayLabel(5)}" to "1",
                "C.arrived.${dayLabel(4)}" to "1",
                "C.arrived.${dayLabel(3)}" to "2",
                "C.arrived.${dayLabel(1)}" to "1",
                "C.arrived.$TODAY_LABEL" to "1",
                "C.slid.${dayLabel(4)}" to "1",
                "C.slid.${dayLabel(2)}" to "1",
                "C.closed.${dayLabel(4)}" to "1",
                "C.closed.${dayLabel(2)}" to "1",
            )
        census.filterKeys { it.startsWith("C.") }.filterValues { it != "0" } shouldBe expected
        // 칸이 통째로 사라지는 변이와 「0 이다」를 가른다 — 날 여덟 × 갈래 셋이 **언제나** 나온다.
        census.keys.count { it.startsWith("C.") } shouldBe 24
    }

    /**
     * 요건이 적힌 시각에서 마감까지(K-4) — 구간은 **아래 끝을 품지 않고 위 끝을 품는다**. 끝점마다
     * 1 초 앞뒤로 씨앗이 있으므로 경계 하나를 옮기는 변이가 붉는다. 「적힌 날의 오후 평가 시각 전에
     * 마감」도 그 시각 **정각**과 1 초 앞으로 가른다(정각은 들지 않는다).
     *
     * 헤더 전수는 열셋이고, 그 가운데 하나는 공고 행이 없으며(V13 이 공고 FK 를 두지 않아 성립하는
     * 세계) **다른 날에** 적혀 날 축이 공허하지 않다.
     */
    @Test
    fun `요건이 적힌 시각에서 마감까지가 구간 다섯과 오후 평가 시각으로 갈린다`() {
        seedHeaderSamples()
        val census = runCensus()

        val buckets =
            mapOf(
                "0_적힐때이미마감" to 2,
                "1_24시간안" to 4,
                "2_1~3일" to 2,
                "3_3~7일" to 2,
                "4_그뒤" to 1,
                "5_마감미정" to 1,
            )
        val expected =
            buckets.mapKeys { "D.bucket.all.${it.key}" } +
                buckets.mapKeys { "D.bucket.${dayLabel(2)}.${it.key}" } +
                mapOf(
                    "D.bucket.all.6_공고행없음" to 1,
                    "D.bucket.${dayLabel(3)}.6_공고행없음" to 1,
                    "D.before_afternoon_eval" to 4,
                )
        census.filterKeys { it.startsWith("D.") }.mapValues { it.value.toInt() } shouldBe expected
        census.censusCount("B.header_rows") shouldBe 13L
    }

    /**
     * **내지 않는 것**(K-7) — 금지 열거가 아니라 **받는 꼴을 닫는다**. 세 칸 전부를 본다.
     *
     * - 키: 나온 줄 전부가 [OUTPUT_SHAPES] 에 들고, 그 꼴마다 실제로 든 줄이 있다(공허한 꼴 금지).
     * - 값: 기준 시각 한 줄은 분까지의 시각 꼴, 나머지는 전부 수다.
     * - 설명: 질의 파일에 적힌 작은따옴표 리터럴의 **집합에 든다**. 식으로 이어 붙인 값은 그 집합
     *   밖이고(파일에 그 문자열이 없다), 리터럴로 적은 값은 아래 파일 검사에 걸린다.
     * - 서수: 계정 키가 아니다. 전략이 없는 계정을 **먼저** 심어 둘을 어긋나게 두었으므로, 서수를
     *   계정 키로 바꾸면 서수 집합이 `1 ..` 연속이 아니게 되어 붉는다.
     *
     * 심은 값(감시 낱말 · 공고번호 · 기관명 · 계정의 로그인 이름)은 **세 칸 어디에도, 질의 파일에도**
     * 부분 문자열로 없다.
     */
    @Test
    fun `출력 세 칸이 닫힌 꼴이고 심은 값이 한 칸도 실리지 않는다`() {
        seedIdentitySamples()
        val rows = runCensusRows()

        rows.map { it.key }.filterNot { key -> OUTPUT_SHAPES.any { it.matches(key) } }.shouldBeEmpty()
        OUTPUT_SHAPES.filter { shape -> rows.none { shape.matches(it.key) } }.shouldBeEmpty()
        rows.single { it.key == ASOF_KEY }.value.let { MINUTE_SHAPE.matches(it) shouldBe true }
        rows
            .filter { it.key != ASOF_KEY }
            .map { it.value }
            .filterNot(COUNT_SHAPE::matches)
            .shouldBeEmpty()

        val queryText = censusSqlPath(CENSUS_SQL_PROPERTY).readText()
        val literals = SINGLE_QUOTED.findAll(queryText).map { it.groupValues[1] }.toSet()
        literals.shouldNotBeEmpty()
        rows.map { it.note }.filterNot { it in literals }.shouldBeEmpty()

        val ordinals = rows.mapNotNull { ordinalOf(it.key) }.distinct().sorted()
        val strategyAccounts = rows.single { it.key == STRATEGY_ACCOUNTS_KEY }.value.toInt()
        ordinals shouldBe (1..strategyAccounts).toList()

        val printed = rows.flatMap { listOf(it.key, it.value, it.note) }.joinToString("\n")
        SEEDED_VALUES.filter { printed.contains(it) || queryText.contains(it) }.shouldBeEmpty()
    }

    /**
     * **접기 탐침**이 이 DB 에서 1 이다(G-4 · r1 cr MEDIUM). 「내릴 수 있는 꼴」의 판정은 출하에서 JVM 의
     * 접기로, 질의에서 DB 의 `lower()` 로 내려가는데 그 함수는 collation 의 것이다 — `C`·`POSIX` 에서는
     * 비-ASCII 를 한 글자도 내리지 않아 **근사가 출하보다 좁아진다**(절이 늘어 통과가 준다).
     *
     * 그 조건을 숨은 전제로 두지 않고 질의가 **값으로** 낸다. 이 test 는 그 값이 실제로 선다는 것을
     * 못박는다 — 읽는 사람은 0 인 읽기의 E 절을 쓰지 않는다. 등식의 상대는 형제 갈래가 지므로
     * ([RequirementPassSetStrategyParityTest] 의 접기 갈래) 여기서는 탐침 자체만 센다.
     */
    @Test
    fun `접기 탐침이 이 DB 에서 비-ASCII 를 내린다`() {
        runCensus().censusCount("A.fold_probe") shouldBe 1L
        // 값만 보면 **상수 1 과 진짜 탐침이 같아 보인다** — 그 줄이 소문자화를 실제로 묻는지는 값으로
        // 가를 수 없으므로, 그 절이 적힌 자리에 그 호출이 있는지를 함께 본다(줄 번호가 아니라 표지로).
        val probeClause =
            censusSqlPath(CENSUS_SQL_PROPERTY)
                .readText()
                .lines()
                .dropWhile { !it.contains(FOLD_PROBE_SELECT) }
                .takeWhile { !it.contains(UNION_MARKER) }
        // 집은 자리가 **그 줄의 절**임을 양끝으로 못박는다 — 머리글이 같은 표지를 산문으로 적으므로,
        // 앞 끝만 보면 범위가 질의 거의 전부로 넓어져 어디서든 소문자화가 걸린다(이 변이가 그래서 한 번
        // 초록이었다).
        probeClause.firstOrNull()?.contains(FOLD_PROBE_SELECT) shouldBe true
        probeClause.lastOrNull()?.contains(FOLD_PROBE_NOTE_MARKER) shouldBe true
        probeClause.joinToString("\n").contains(LOWER_CALL) shouldBe true
    }

    /**
     * 질의가 든 **오후 평가 시각**이 등록부에서 유도된다(G-2 · r1 cr LOW). 창 일수는 형제 질의와 묶이고
     * 상태 글자는 도메인 술어와 묶이는데 이 시각만 사본이었다 — 「실측값을 손으로 적지 마라」가 이
     * 저장소에서 여러 라운드 어긋난 부류다.
     *
     * 등식은 **유도**다: 「요건 수집 시각 뒤의 첫 평가 시각」을 timer 집합에서 뽑아 맞댄다. 그래서 시각
     * 하나가 아니라 이 지표가 선 **전제**(수집이 아침 평가 뒤 · 오후 평가 앞에 하루 한 번 돈다)까지
     * 함께 잠긴다 — 수집이 평가보다 앞으로 옮겨지면 「첫 독자」가 아침 run 이 되어 이 등식이 붉는다.
     */
    @Test
    fun `질의가 든 오후 평가 시각이 등록부의 첫 평가 시각과 같다`() {
        val registry = censusSqlPath(GUARDS_SCRIPT_PROPERTY).readText()
        val collections = timerMinutesOf(registry, "bidvector-requirement-collection")
        val evaluations = timerMinutesOf(registry, "bidvector-evaluation-commit")

        collections.size shouldBe 1
        evaluations.shouldNotBeEmpty()
        val firstAfterCollection = evaluations.filter { it > collections.single() }.minOrNull()
        check(firstAfterCollection != null) { "요건 수집 시각 뒤에 도는 평가 시각이 등록부에 없다" }
        afternoonEvalMinutesIn(censusSqlPath(CENSUS_SQL_PROPERTY)) shouldBe firstAfterCollection
    }

    /** 모집단 둘의 차를 내는 씨앗 — 창 안 둘 · 창 밖 하나 · 마감 지남 하나 · 입찰 못 할 상태 하나. */
    private fun seedPopulationSamples() {
        seedNotice("PSB-IN-1", observedAt = now, deadlineAt = now.plus(Duration.ofDays(5)))
        seedNotice("PSB-IN-2", observedAt = now, deadlineAt = now.plus(Duration.ofDays(6)))
        seedNotice("PSB-BEYOND", observedAt = now, deadlineAt = now.plus(Duration.ofDays(31)))
        seedNotice("PSB-PAST", observedAt = now, deadlineAt = now.minus(Duration.ofDays(1)))
        val cancelled = seedNotice("PSB-CANCELLED", observedAt = now, deadlineAt = now.plus(Duration.ofDays(5)))
        updateNoticeColumn(cancelled, "status", NoticeStatus.Cancelled.name, now.plusSeconds(1))
    }

    private fun seedInflowSamples() {
        val samples =
            listOf(
                InflowSeed("PSC-ARR-3", kstAt(3, 0, 30), Duration.ofDays(10)),
                InflowSeed("PSC-ARR-CLOSED", kstAt(5, 0, 30), Duration.ofDays(1)),
                InflowSeed("PSC-SLID-2", kstAt(6, 0, 30), Duration.ofDays(34)),
                InflowSeed("PSC-MID-1", kstMidnight(1), Duration.ofDays(5)),
                InflowSeed("PSC-MID-0", kstMidnight(0), Duration.ofDays(5)),
                InflowSeed("PSC-WIN-IN", kstAt(4, 0, 30), Duration.ofDays(30)),
                InflowSeed("PSC-WIN-OUT", kstAt(4, 0, 30), Duration.ofDays(30).plusSeconds(1)),
                InflowSeed("PSC-REVERSED", kstMidnight(1), Duration.ofDays(-1)),
                InflowSeed("PSC-CANCELLED", kstAt(3, 0, 30), Duration.ofDays(1)),
                InflowSeed("PSC-STALE", kstAt(3, 0, 30), Duration.ofDays(1)),
            )
        samples.forEach { seedInflowRow(it, "000") }
        // 낡은 차수 — 같은 번호의 `001` 이 유효 차수라 `000` 은 어느 칸에도 들지 않는다.
        seedInflowRow(samples.last(), "001")
        updateNoticeColumn(idOf("PSC-CANCELLED"), "status", NoticeStatus.Cancelled.name, now.plusSeconds(1))
    }

    private fun seedInflowRow(
        seed: InflowSeed,
        round: String,
    ) {
        val id =
            seedNotice(
                seed.number,
                observedAt = now,
                round = round,
                deadlineAt = seed.createdAt.plus(seed.shift),
            )
        craftNoticeCreatedAt(id, seed.createdAt)
    }

    /** 구간 씨앗 — 마감은 **적힌 시각에서** 센다(`writtenAt` 하나가 모든 간격의 기준이다). */
    private fun seedHeaderSamples() {
        val store = JdbcRequirementStore(dataSource())
        val writtenAt = kstAt(2, 8, 10)
        BUCKET_SEEDS.forEach { (suffix, gap) ->
            val id = seedNotice("PSH-$suffix", observedAt = now, deadlineAt = writtenAt.plus(gap))
            store.save(id, RequirementCollection.Collected(emptyList()), emptyList())
            craftHeaderCreatedAt(id, writtenAt)
        }
        val noDeadline = seedNotice("PSH-NULLDL", observedAt = now)
        store.save(noDeadline, RequirementCollection.Collected(emptyList()), emptyList())
        craftHeaderCreatedAt(noDeadline, writtenAt)
        // 공고 행이 없는 헤더 — **다른 날에** 적어 날 축이 공허하지 않게 둔다.
        val ghost = idOf("PSH-GHOST")
        store.save(ghost, RequirementCollection.Collected(emptyList()), emptyList())
        craftHeaderCreatedAt(ghost, kstAt(3, 8, 10))
    }

    /**
     * 절 전부가 나오도록 전략 · 공고 · 헤더를 하나씩 — 값은 전부 [SEEDED_VALUES] 의 것이다.
     *
     * **전략이 없는 계정을 먼저 심는다** — 표를 비울 때 identity 가 1 부터 다시 매겨지므로, 그러지 않으면
     * 계정 키와 서수가 언제나 같아 「서수를 계정 키로」 바꾼 변이가 초록으로 남는다(r1 vr H-1 재현 ③).
     */
    private fun seedIdentitySamples() {
        seedAccount("psk7-no-strategy-1")
        seedAccount("psk7-no-strategy-2")
        seedStrategy(SEEDED_LOGIN, requiredKeywordTerms = listOf(SEEDED_TERM))
        val id =
            seedNotice(
                SEEDED_NUMBER,
                observedAt = now,
                deadlineAt = now.plus(Duration.ofDays(5)),
                title = NoticeTitle.of("$SEEDED_TERM 상수도관"),
                noticeAgency = Agency(null, AgencyName.of(SEEDED_AGENCY)),
            )
        JdbcRequirementStore(dataSource()).save(id, RequirementCollection.Collected(emptyList()), emptyList())
    }

    private fun idOf(
        number: String,
        round: String = "000",
    ) = NoticeId(NoticeNumber.of(number), NoticeRound.of(round))

    private data class InflowSeed(
        val number: String,
        val createdAt: Instant,
        val shift: Duration,
    )

    private companion object {
        private const val SIBLING_SQL_PROPERTY = "bidvector.census.requirementCandidateSql"

        /** 운영 가드 검사의 timer 집합 — 오후 평가 시각과 요건 수집 시각의 정본이다. */
        private const val GUARDS_SCRIPT_PROPERTY = "bidvector.census.prodGuardsScript"

        private const val SEEDED_TERM = "제라늄설계"
        private const val SEEDED_NUMBER = "PSK7-7731"
        private const val SEEDED_AGENCY = "제라늄조달원"
        private const val SEEDED_LOGIN = "psk7-login-7731"

        private val SEEDED_VALUES = listOf(SEEDED_TERM, SEEDED_NUMBER, SEEDED_AGENCY, SEEDED_LOGIN)

        /** 창 간격의 앵커 — 이 질의에는 구간 간격도 있어 이름이 붙은 자리만 센다. */
        private val WINDOW_SPAN = Regex("""interval '(\d+) days' AS span""")

        /** 형제 질의의 창 간격 — 그 파일에는 날 간격이 하나뿐이라 이름이 없다. */
        private val SIBLING_WINDOW = Regex("""interval '(\d+) days'""")

        private val COUNT_SHAPE = Regex("""^\d+$""")

        /** 기준 시각의 받는 꼴 — 값이 한 번도 단언되지 않던 유일한 줄이었다(r1 cr MEDIUM). */
        private val MINUTE_SHAPE = Regex("""^\d{4}-\d{2}-\d{2} \d{2}:\d{2}$""")

        /** 설명 칸이 들어야 하는 집합을 뽑는 꼴 — 질의 파일의 작은따옴표 리터럴. */
        private val SINGLE_QUOTED = Regex("""'([^']*)'""")

        private const val STRATEGY_ACCOUNTS_KEY = "B.strategy_accounts"

        /** 탐침 절의 앞 끝 — **내는 줄**의 표지다(머리글은 같은 이름을 홑따옴표 없이 적는다). */
        private const val FOLD_PROBE_SELECT = "SELECT 'A.fold_probe'"

        /** 탐침 절의 뒤 끝 — 그 줄의 설명 칸이다. */
        private const val FOLD_PROBE_NOTE_MARKER = "DB 의 소문자화가"

        private const val UNION_MARKER = "UNION ALL"

        private const val LOWER_CALL = "lower("

        /** 서수 표지 — 계정 키가 아니라 1 부터의 연속이어야 한다. */
        private val ORDINAL_KEY = Regex("""^E\.ord\.(\d+)\.""")

        private fun ordinalOf(key: String): Int? {
            val found = ORDINAL_KEY.find(key) ?: return null
            return found.groupValues[1].toInt()
        }

        private const val DAY = """(\d{4}-\d{2}-\d{2}|오늘\(부분\))"""

        private const val BUCKET =
            """(0_적힐때이미마감|1_24시간안|2_1~3일|3_3~7일|4_그뒤|5_마감미정|6_공고행없음)"""

        private const val SUBJECT = """(ord\.[1-9]\d*|union)"""

        /** 받는 꼴 — 나온 줄은 전부 이 가운데 하나에 들고, 이 가운데 쓰이지 않는 꼴은 없다. */
        private val OUTPUT_SHAPES =
            listOf(
                Regex("""^A\.(asof|window_days|fold_probe)$"""),
                Regex("""^B\.(eval_pop|collect_pop|strategy_accounts|budget_run_accounts|header_rows)$"""),
                Regex("""^C\.(arrived|slid|closed)\.$DAY$"""),
                Regex("""^D\.bucket\.(all|\d{4}-\d{2}-\d{2})\.$BUCKET$"""),
                Regex("""^D\.before_afternoon_eval$"""),
                Regex("""^E\.$SUBJECT\.(eval_pass|collect_pass|collect_stored|collect_remaining)$"""),
                Regex("""^E\.$SUBJECT\.(inflow|closed)\.$DAY$"""),
            )

        /** 구간 씨앗 — 끝점마다 1 초 앞뒤로 둔다. 마지막 둘은 오후 평가 시각(적힌 날 13:35)의 앞뒤다. */
        private val BUCKET_SEEDS =
            listOf(
                "B0-EQ" to Duration.ZERO,
                "B0-NEG" to Duration.ofHours(-1),
                "B1-LOW" to Duration.ofSeconds(1),
                "B1-HIGH" to Duration.ofHours(24),
                "B2-LOW" to Duration.ofHours(24).plusSeconds(1),
                "B2-HIGH" to Duration.ofDays(3),
                "B3-LOW" to Duration.ofDays(3).plusSeconds(1),
                "B3-HIGH" to Duration.ofDays(7),
                "B4" to Duration.ofDays(7).plusSeconds(1),
                "AFT-EQ" to Duration.ofHours(5).plusMinutes(25),
                "AFT-IN" to Duration.ofHours(5).plusMinutes(25).minusSeconds(1),
            )

        /**
         * 창 간격 리터럴을 뽑는다 — 맞는 자리가 **정확히 하나**가 아니면 던진다. 조용히 빈 값을 돌리면
         * 아래 등식이 0 == 0 으로 설 수 있다.
         */
        private fun windowDaysIn(
            path: Path,
            pattern: Regex,
        ): Int {
            val found = pattern.findAll(path.readText()).map { it.groupValues[1].toInt() }.toList()
            check(found.size == 1) { "창 간격 리터럴이 하나가 아니다($path): $found" }
            return found.single()
        }

        /** timer 집합에서 한 unit 의 시각을 **자정으로부터의 분**으로 뽑는다(없으면 빈 목록). */
        private fun timerMinutesOf(
            registry: String,
            unit: String,
        ): List<Int> =
            Regex("""'${Regex.escape(unit)}\|\*-\*-\* (\d{2}):(\d{2}) Asia/Seoul'""")
                .findAll(registry)
                .map { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }
                .toList()

        /** 질의가 든 오후 평가 시각 — 「시 · 분」을 함께 든 간격은 그 자리 하나뿐이다. */
        private fun afternoonEvalMinutesIn(path: Path): Int {
            val found =
                Regex("""interval '(\d+) hours (\d+) minutes'""")
                    .findAll(path.readText())
                    .map { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }
                    .toList()
            check(found.size == 1) { "오후 평가 시각 간격이 하나가 아니다($path): $found" }
            return found.single()
        }

        /** 질의가 상태 글자를 적은 **그 한 줄**에서 집합을 뽑는다 — 표지가 한 번 맞지 않으면 던진다. */
        private fun censusStatuses(path: Path): Set<String> {
            val statusLine = path.readText().lines().singleOrNull { it.contains(CENSUS_STATUS_IN_MARKER) }
            check(statusLine != null) { "질의에서 `$CENSUS_STATUS_IN_MARKER` 줄을 한 번 찾지 못했다: $path" }
            return censusStatusLiterals(statusLine)
        }
    }
}
