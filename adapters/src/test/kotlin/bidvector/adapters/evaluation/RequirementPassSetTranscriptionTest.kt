package bidvector.adapters.evaluation

import bidvector.adapters.persistence.PersistenceTestSupport
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.postgresql.ds.PGSimpleDataSource
import java.nio.file.Path
import kotlin.io.path.readText

/**
 * M19/19E-0 — 착수 실측 질의가 **옮겨 적은 값이 그 정본과 같은가**를 잰다. 질의가 내는 수를 심은 표본과
 * 맞대는 것은 [RequirementPassSetCensusTest] 가, 전략 축의 등식은 [RequirementPassSetStrategyParityTest] 가
 * 진다 — 여기 모인 넷은 모두 **다른 자리에 사는 값**(도메인 술어 · 형제 질의 · 운영 가드 검사의 timer 집합 ·
 * DB 의 소문자화)과의 등식이다.
 *
 * 사본은 조용히 낡는다. 그래서 어느 것도 기대값을 이 파일에 적지 않는다 — 정본에서 뽑아 유도한다. 뽑기가
 * 공허해지는 쪽(표지가 사라진다 · unit 이름이 바뀐다)은 **조용한 초록이 아니라 사유를 든 실패**다.
 */
class RequirementPassSetTranscriptionTest : RequirementPassSetCensusSupport() {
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
    fun `조사 질의의 창 일수가 형제 질의와 같고 내는 값도 그 리터럴이다`() {
        val mine = windowDaysIn(censusSqlPath(CENSUS_SQL_PROPERTY), WINDOW_SPAN)
        val sibling = windowDaysIn(censusSqlPath(SIBLING_SQL_PROPERTY), SIBLING_WINDOW)

        mine shouldBe sibling
        // **내는 값도 그 리터럴과 같다**(G-9) — 위 등식은 파일의 문면만 보므로, 내는 줄에 1 을 더하거나
        // 거기에 다른 수를 실어도 몰랐다. 기대값을 적지 않고 파일에서 유도해 맞댄다.
        runCensus().censusCount("A.window_days") shouldBe mine.toLong()
    }

    /**
     * 질의가 든 **오후 평가 시각**이 등록부에서 유도된다(G-2). 창 일수는 형제 질의와 묶이고 상태 글자는
     * 도메인 술어와 묶이는데 이 시각만 사본이었다 — 「실측값을 손으로 적지 마라」가 이 저장소에서 여러
     * 라운드 어긋난 부류다.
     *
     * 등식은 **유도**다: 「요건 수집 시각 뒤의 첫 평가 시각」을 timer 집합에서 뽑아 맞댄다. 그래서 시각
     * 하나가 아니라 이 지표가 선 **전제**(수집이 아침 평가 뒤 · 오후 평가 앞에 하루 한 번 돈다)까지
     * 함께 잠긴다 — 수집이 평가보다 앞으로 옮겨지면 「첫 독자」가 아침 run 이 되어 이 등식이 붉는다.
     *
     * **그 줄을 이 test 가 파일에서 읽지 않는다**(G-9) — Gradle 이 뽑아 선언 입력으로 건 값을 그대로
     * 받는다. 판정의 근거와 선언 입력이 같은 것이라야, 그 파일의 무관한 편집이 이 모듈의 test 를 통째로
     * 낡게 하지 않으면서 timer 값의 편집은 반드시 다시 돌린다.
     */
    @Test
    fun `질의가 든 오후 평가 시각이 등록부의 첫 평가 시각과 같다`() {
        val timerLines = requireNotNull(System.getProperty(TIMER_LINES_PROPERTY)) { "timer 줄이 넘어오지 않았다" }
        check(timerLines.isNotBlank()) { "timer 줄이 비었다 — 뽑기가 공허하다(unit 이름이 바뀌었는가)" }
        val collections = timerMinutesOf(timerLines, COLLECTION_UNIT)
        val evaluations = timerMinutesOf(timerLines, EVALUATION_UNIT)

        check(collections.size == 1) { "요건 수집 timer 가 하나가 아니다: ${collections.size}" }
        check(evaluations.isNotEmpty()) { "평가 timer 가 넘어온 줄에 없다 — unit 이름이 바뀌었는가" }
        val firstAfterCollection = evaluations.filter { it > collections.single() }.minOrNull()
        check(firstAfterCollection != null) { "요건 수집 시각 뒤에 도는 평가 시각이 등록부에 없다" }
        afternoonEvalMinutesIn(censusSqlPath(CENSUS_SQL_PROPERTY)) shouldBe firstAfterCollection
    }

    /**
     * **접기 탐침**이 이 DB 에서 1 이다(G-4). 「내릴 수 있는 꼴」의 판정은 출하에서 JVM 의 접기로, 질의에서
     * DB 의 `lower()` 로 내려가는데 그 함수는 collation 의 것이다 — `C`·`POSIX` 에서는 비-ASCII 를 한 글자도
     * 내리지 않아 **근사가 출하보다 좁아진다**(절이 늘어 통과가 준다).
     *
     * 그 조건을 숨은 전제로 두지 않고 질의가 **값으로** 낸다. 읽는 사람은 0 인 읽기의 E 절을 쓰지 않는다.
     *
     * **문면이 아니라 거동으로 닫는다**(G-9). 값 하나만 보면 상수 1 · ASCII 만 묻는 탐침 · 진짜 탐침이 모두
     * 같아 보이고, 「그 절에 소문자화 호출이 있는가」라는 글자열 단언은 표본을 ASCII 로 바꾼 변이를
     * 통과시킨다. 그래서 같은 절을 **소문자화가 비-ASCII 를 내리지 않는 DB**(`C` 로캘로 만든 임시 DB)에서
     * 한 번 더 돌려 0 을 단언한다 — 표본이 ASCII 가 되거나 가지가 늘 1 을 내면 그 쪽이 1 로 나와 붉는다.
     */
    @Test
    fun `접기 탐침이 이 DB 에서 비-ASCII 를 내리고 C 로캘에서는 내리지 않는다`() {
        runCensus().censusCount("A.fold_probe") shouldBe 1L

        val probeClause =
            censusSqlPath(CENSUS_SQL_PROPERTY)
                .readText()
                .lines()
                .dropWhile { !it.contains(FOLD_PROBE_SELECT) }
                .takeWhile { !it.contains(UNION_MARKER) }
        // 집은 자리가 **그 줄의 절**임을 양끝으로 못박는다 — 머리글이 같은 표지를 산문으로 적으므로,
        // 앞 끝만 보면 범위가 질의 거의 전부로 넓어진다.
        probeClause.firstOrNull()?.contains(FOLD_PROBE_SELECT) shouldBe true
        probeClause.lastOrNull()?.contains(FOLD_PROBE_NOTE_MARKER) shouldBe true

        foldProbeInCLocale(probeClause.joinToString("\n")) shouldBe "0"
    }

    private companion object {
        /** 운영 가드 검사의 timer 집합에서 **뽑은 줄** — 오후 평가 시각과 요건 수집 시각의 정본이다. */
        private const val TIMER_LINES_PROPERTY = "bidvector.census.prodGuardsTimerLines"

        private const val COLLECTION_UNIT = "bidvector-requirement-collection"

        private const val EVALUATION_UNIT = "bidvector-evaluation-commit"

        /** 창 간격의 앵커 — 이 질의에는 구간 간격도 있어 이름이 붙은 자리만 센다. */
        private val WINDOW_SPAN = Regex("""interval '(\d+) days' AS span""")

        /** 형제 질의의 창 간격 — 그 파일에는 날 간격이 하나뿐이라 이름이 없다. */
        private val SIBLING_WINDOW = Regex("""interval '(\d+) days'""")

        /** 탐침 절의 앞 끝 — **내는 줄**의 표지다(머리글은 같은 이름을 홑따옴표 없이 적는다). */
        private const val FOLD_PROBE_SELECT = "SELECT 'A.fold_probe'"

        /** 탐침 절의 뒤 끝 — 그 줄의 설명 칸이다. */
        private const val FOLD_PROBE_NOTE_MARKER = "DB 의 소문자화가"

        private const val UNION_MARKER = "UNION ALL"

        /** 소문자화가 비-ASCII 를 내리지 않는 DB — 탐침을 거동으로 재는 자리다. */
        private const val C_LOCALE_DB = "bidvector_fold_probe_c"

        /**
         * 창 간격 리터럴을 뽑는다 — 맞는 자리가 **정확히 하나**가 아니면 던진다. 조용히 빈 값을 돌리면
         * 위 등식이 0 == 0 으로 설 수 있다.
         */
        private fun windowDaysIn(
            path: Path,
            pattern: Regex,
        ): Int {
            val found = pattern.findAll(path.readText()).map { it.groupValues[1].toInt() }.toList()
            check(found.size == 1) { "창 간격 리터럴이 하나가 아니다($path): $found" }
            return found.single()
        }

        /** 넘어온 timer 줄에서 한 unit 의 시각을 **자정으로부터의 분**으로 뽑는다(없으면 빈 목록). */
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

        /**
         * 같은 컨테이너 안에 **`C` 로캘 DB** 를 만들어 그 절을 돌리고 값 칸을 돌려준다.
         *
         * 자격은 형제 하네스가 세운 것을 그대로 빌린다(새 리터럴을 두지 않는다 — 그 꼴이 바뀌면 형 변환이
         * 조용한 초록이 아니라 그 자리에서 터진다). 만들기 전에 지우므로 같은 컨테이너에서 다시 돌려도 선다.
         */
        private fun foldProbeInCLocale(clause: String): String {
            val base = PersistenceTestSupport.adminDataSource as PGSimpleDataSource
            PersistenceTestSupport.adminDataSource.connection.use { connection ->
                connection.createStatement().use { statement ->
                    statement.execute("DROP DATABASE IF EXISTS $C_LOCALE_DB")
                    statement.execute(
                        "CREATE DATABASE $C_LOCALE_DB TEMPLATE template0 " +
                            "ENCODING 'UTF8' LC_COLLATE 'C' LC_CTYPE 'C'",
                    )
                }
            }
            val probe =
                PGSimpleDataSource().apply {
                    serverNames = base.serverNames
                    portNumbers = base.portNumbers
                    databaseName = C_LOCALE_DB
                    user = base.user
                    password = base.password
                }
            return probe.connection.use { connection ->
                connection.createStatement().use { statement ->
                    statement.executeQuery(clause).use { rows ->
                        check(rows.next()) { "탐침 절이 줄을 내지 않았다" }
                        rows.getString(2)
                    }
                }
            }
        }
    }
}
