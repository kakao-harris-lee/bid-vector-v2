package bidvector.adapters.evaluation

import bidvector.adapters.persistence.PersistenceTestSupport
import java.nio.file.Path
import java.sql.Connection
import java.sql.ResultSet
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.io.path.readText

// chore/census-eval-overlap (계약 D-5) — 조사 질의를 **읽기 역할로** 돌리는 한 자리.
//
// 운영에서 그 질의를 보내는 주체는 `bidvector_readonly` 하나이고(`tools/census/run-readonly.sh` 의
// 하드 경계), 그 역할이 못 읽는 표·칸을 건드리는 질의는 운영에서 **권한 거절로 선다**. 그래서 이
// 하네스도 같은 주체로 돈다 — 소유자로 돌리면 test 는 초록인데 운영 실행만 서는 세계가 성립한다.
//
// **역할 SQL 과 질의 파일의 사본을 두지 않는다** — 둘 다 커밋된 파일을 그대로 읽고, 경로는 Gradle 이
// 선언 입력과 함께 넘긴다(`ReadonlyRoleTest` 의 선례 · `adapters/build.gradle.kts`). 선언 입력이
// 아니면 질의만 고친 실행에서 task 가 UP-TO-DATE 로 건너뛰어 그 변경을 아무도 보지 못한다.
//
// **역할을 공유 클러스터에 세운다.** 형제 `ReadonlyRoleTest` 는 자기 컨테이너를 띄우는데, 그쪽은
// 역할 SQL 자체를 재면서 `REVOKE … FROM PUBLIC` 의 효과까지 잰다. 여기서 재는 것은 「그 주체로 이
// 질의가 서는가」뿐이고 표본을 심는 하네스가 공유 컨테이너에 있으므로(`seedNotice` 한 벌) 그 위에
// 역할을 세운다. 공유 클러스터에서 이 파일이 바꾸는 것은 ⓐ 그 역할 앞으로 난 `SELECT` 부여와
// ⓑ large object 생성 셋의 PUBLIC 실행권뿐이고, 이 모듈의 권한 test 들은 모두 `bidvector_app` 을
// 주체로 묻는다(실측: `has_table_privilege('bidvector_app', …)` · `grantee = 'bidvector_app'`).

/** 운영 통로의 접속 주체 — 그 스크립트의 상수와 같은 값이고, 둘이 갈리면 재는 주체가 달라진다. */
internal const val CENSUS_READONLY_ROLE = "bidvector_readonly"

/** 역할 SQL 의 경로를 넘기는 system property — `ReadonlyRoleTest` 와 **같은 선언**을 쓴다. */
private const val ROLE_SQL_PROPERTY = "bidvector.census.readonlyRoleSql"

/** 본문이 시작하는 줄 — 트랜잭션 머리(`BEGIN READ ONLY` · timeout 둘)는 JDBC 로 보내지 않는다. */
private const val BODY_HEAD = "WITH"

/** 본문이 끝나는 줄 — 이 뒤는 `COMMIT;` 뿐이고, 그 사실을 [checkTransactionFrame] 가 잰다. */
private const val BODY_TAIL = "ORDER BY 1;"

/**
 * 본문 **밖**의 문장 꼴과 **수**(r1 cr LOW). JDBC 로는 본문만 보내므로 머리·꼬리는 어느 단언도
 * 지나지 않았고, 그래서 `ORDER BY 1;` 뒤에 둘째 문장을 더해도 test 가 전부 초록이었다 — 그 문장은
 * **운영에서만** 돈다. 구멍은 「남는 문장이 끼어든다」이지 「시간 제한이 180 초다」가 아니므로 초 수를
 * 못박지 않는다. **다만 `0` 은 거절한다**(r2 vr L-2) — PostgreSQL 에서 `'0s'` 는 「제한 없음」이고,
 * 그 값이 들어오면 상한이 있다는 이 테두리의 주장이 거짓이 된다(값을 안 보던 앞 판은 통과시켰다).
 */
private val TRANSACTION_HEAD_SHAPE =
    listOf(
        Regex("""^BEGIN READ ONLY;$"""),
        Regex("""^SET LOCAL statement_timeout = '[1-9]\d*s';$"""),
        Regex("""^SET LOCAL idle_in_transaction_session_timeout = '[1-9]\d*s';$"""),
    )

private val TRANSACTION_TAIL_SHAPE = listOf(Regex("""^COMMIT;$"""))

/** 라벨의 시간대 — 두 질의가 날·시각 라벨을 모두 이 띠로 적는다(통로가 인자를 받지 않아 DB 쪽은 리터럴이다). */
internal val CENSUS_LABEL_ZONE: ZoneId = ZoneId.of("Asia/Seoul")

private val DAY_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd")

private val MINUTE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/**
 * 역할을 **한 번만** 세운다. 역할 SQL 은 수렴형이라 여러 번 쳐도 같은 상태에 닿지만, 부여가 표
 * 전수를 도는 블록이라 test 마다 다시 치면 그 값이 실행 시간으로만 나간다.
 *
 * **값이 없다**(r1 cr LOW) — 앞 판은 `true` 를 담고 호출부가 그것을 `check` 했는데, 그 거짓 가지는
 * 설 수 없다(이 블록은 참을 내거나 예외를 던진다). 실패는 여기 SQL 예외로 나간다.
 */
private val readonlyRoleApplied: Unit by lazy {
    PersistenceTestSupport.adminDataSource.connection.use { connection ->
        connection.createStatement().use { it.execute(censusSqlPath(ROLE_SQL_PROPERTY).readText()) }
    }
    // `execute` 의 Boolean 을 **버린다** — 이 값은 「세웠다」를 뜻하지 않는다(실패는 예외로 나간다).
    Unit
}

/** 질의가 라벨에 적는 **날**(KST 또는 다른 띠) — 그 띠를 바꾸는 변이를 호출부가 라벨 하나로 가른다. */
internal fun censusDayLabel(
    at: Instant,
    zone: ZoneId,
): String = DAY_FORMAT.format(at.atZone(zone))

/** 질의가 라벨에 적는 **분까지의 시각**(KST) — `to_char(…, 'YYYY-MM-DD HH24:MI')` 와 같은 절삭이다. */
internal fun censusMinuteLabel(at: Instant): String = MINUTE_FORMAT.format(at.atZone(CENSUS_LABEL_ZONE))

/**
 * KST 로 [daysBack] 일 전 **00:30** — 그 시각의 KST 날짜와 UTC 날짜가 **하루 다르다**(UTC 로는 전날
 * 15:30). 날 라벨의 띠를 바꾸는 변이를 라벨 하나가 가르는 자리다.
 *
 * 시계는 [from] 을 **한 번만** 읽는다 — KST 자정에 두 번째로 읽으면 하루가 갈린다(이 저장소를 여러
 * 번 문 flake 부류).
 */
internal fun censusKstEarlyMorning(
    from: Instant,
    daysBack: Long,
): Instant =
    from
        .atZone(CENSUS_LABEL_ZONE)
        .toLocalDate()
        .minusDays(daysBack)
        .atStartOfDay(CENSUS_LABEL_ZONE)
        .plusMinutes(30)
        .toInstant()

/** 선언 입력으로 넘어온 경로 — 없으면 던진다(조용히 다른 파일을 읽지 않는다). */
internal fun censusSqlPath(property: String): Path =
    Path.of(
        requireNotNull(System.getProperty(property)) {
            "$property 가 없다 — adapters/build.gradle.kts 가 선언 입력으로 넘긴다"
        },
    )

/**
 * 조사 질의가 내는 줄 하나 — 세 칸 전부(19E-0 G-5).
 *
 * 셋째 칸이 필요한 이유는 그 칸이 **단언 밖에 있으면 값이 새는 길**이기 때문이다: 설명을 식으로 이어
 * 붙이면(감시 낱말 · 로그인 이름) 심은 값은 질의 파일 문면에 나타나지 않으므로 파일 검사로는 닫히지
 * 않는다(r1 vr H-1 의 재현 둘).
 */
internal data class CensusRow(
    val key: String,
    val value: String,
    val note: String,
)

/**
 * 커밋된 질의 파일을 **읽기 역할로** 돌려 `절표지 → 값` 으로 읽는다.
 *
 * 돌리기 전에 주체와 그물을 **그 접속에서 확인한다** — 이름만 「역할로」이고 실제로는 소유자로 도는
 * 자리가 형제 test 에서 한 번 있었다(`ReadonlyRoleTest.asRole` 의 KDoc).
 */
internal fun runCensusAsReadonlyRole(path: Path): Map<String, String> =
    buildMap {
        readCensusAsReadonlyRole(path) { rows -> put(rows.getString(1), rows.getString(2)) }
    }

/**
 * 같은 실행의 **세 칸 전부**. 역할 전환 · 주체 확인 · 본문 뽑기는 위 함수와 **한 내부 함수**를 함께
 * 쓴다 — 같은 절차의 사본을 두면 한쪽만 고쳐지는 날이 온다. 칸을 꺼내는 일만 호출부가 한다: 셋째 칸이
 * 없는 형제 질의도 있으므로 모든 읽기를 세 칸으로 바꾸지 않는다.
 */
internal fun runCensusRowsAsReadonlyRole(path: Path): List<CensusRow> =
    buildList {
        readCensusAsReadonlyRole(path) { rows ->
            add(CensusRow(rows.getString(1), rows.getString(2), rows.getString(3)))
        }
    }

private fun readCensusAsReadonlyRole(
    path: Path,
    read: (ResultSet) -> Unit,
) {
    readonlyRoleApplied
    PersistenceTestSupport.adminDataSource.connection.use { connection ->
        becomeReadonlyRole(connection)
        connection.createStatement().use { statement ->
            statement.executeQuery(censusQueryBody(path)).use { rows ->
                while (rows.next()) read(rows)
            }
        }
    }
}

/**
 * 결과에서 수 하나를 꺼낸다 — 줄이 없으면 **던진다**. `?: 0` 으로 접으면 「그 절이 사라졌다」와
 * 「0 이다」가 같은 값이 되어 단언이 공허해진다.
 */
internal fun Map<String, String>.censusCount(label: String): Long =
    requireNotNull(this[label]) {
        "조사 질의 결과에 `$label` 줄이 없다 — 나온 줄: ${keys.sorted()}"
    }.toLong()

/**
 * 소유자 접속에서 **그 역할로 전환하고** 읽기 전용 기본값을 건다. 소유자는 멤버십 없이도 어느
 * 역할로든 전환할 수 있고, 그 역할은 망으로 들어올 수 없으며 컨테이너 소켓은 이 JVM 밖이라 권한
 * 축을 재는 길이 이것뿐이다(`ReadonlyRoleTest` 와 같은 사유).
 *
 * `default_transaction_read_only` 는 읽기 통로가 `PGOPTIONS` 로 거는 **바로 그 값**이다 — 자동
 * 커밋이라 문장마다 읽기 전용 트랜잭션이 선다.
 */
private fun becomeReadonlyRole(connection: Connection) {
    connection.createStatement().use { statement ->
        statement.execute("SET default_transaction_read_only = on")
        statement.execute("SET ROLE $CENSUS_READONLY_ROLE")
    }
    val probe = "SELECT current_user || '|' || current_setting('default_transaction_read_only')"
    val subject =
        connection.createStatement().use { statement ->
            statement.executeQuery(probe).use { rows ->
                check(rows.next()) { "주체를 읽지 못했다" }
                rows.getString(1)
            }
        }
    check(subject == "$CENSUS_READONLY_ROLE|on") { "주체·그물이 기대와 다르다: $subject" }
}

/**
 * 본문만 뽑는다 — 표지가 **정확히 한 번** 맞지 않으면 던진다. 조용히 빈 문자열을 돌리면 아래
 * 단언들이 「줄이 없다」로 한꺼번에 무너지는 대신 0 == 0 으로 설 수 있다.
 */
private fun censusQueryBody(path: Path): String {
    val lines = path.readText().lines()
    val head = soleLineAt(lines, BODY_HEAD, path)
    val tail = soleLineAt(lines, BODY_TAIL, path)
    check(tail > head) { "`$BODY_TAIL` 가 `$BODY_HEAD` 보다 앞에 있다: $path" }
    checkTransactionFrame(lines.subList(0, head), TRANSACTION_HEAD_SHAPE, "앞", path)
    checkTransactionFrame(lines.subList(tail + 1, lines.size), TRANSACTION_TAIL_SHAPE, "뒤", path)
    return lines.subList(head, tail + 1).joinToString("\n")
}

/**
 * 본문 밖의 문장을 **열거해 꼴과 맞댄다** — 개수까지 등식이라 남는 문장이 끼어들 자리가 없다.
 * 주석과 빈 줄은 문장이 아니다.
 */
private fun checkTransactionFrame(
    lines: List<String>,
    shape: List<Regex>,
    side: String,
    path: Path,
) {
    val statements = lines.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("--") }
    check(statements.size == shape.size && statements.zip(shape).all { (line, form) -> form.matches(line) }) {
        "본문 ${side}의 문장이 트랜잭션 테두리와 다르다(${statements.size} 개): $statements ($path)"
    }
}

private fun soleLineAt(
    lines: List<String>,
    marker: String,
    path: Path,
): Int {
    val hits = lines.indices.filter { lines[it].trim() == marker }
    check(hits.size == 1) { "`$marker` 줄이 정확히 하나가 아니다(${hits.size} 개): $path" }
    return hits.single()
}
