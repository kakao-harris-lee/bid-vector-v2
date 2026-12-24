package bidvector.adapters.evaluation

import bidvector.adapters.persistence.PersistenceTestSupport
import java.nio.file.Path
import java.sql.Connection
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

/** 본문이 끝나는 줄 — 이 뒤는 `COMMIT;` 뿐이다. */
private const val BODY_TAIL = "ORDER BY 1;"

/**
 * 역할을 **한 번만** 세운다. 역할 SQL 은 수렴형이라 여러 번 쳐도 같은 상태에 닿지만, 부여가 표
 * 전수를 도는 블록이라 test 마다 다시 치면 그 값이 실행 시간으로만 나간다.
 */
private val readonlyRoleApplied: Boolean by lazy {
    PersistenceTestSupport.adminDataSource.connection.use { connection ->
        connection.createStatement().use { it.execute(censusSqlPath(ROLE_SQL_PROPERTY).readText()) }
    }
    true
}

/** 선언 입력으로 넘어온 경로 — 없으면 던진다(조용히 다른 파일을 읽지 않는다). */
internal fun censusSqlPath(property: String): Path =
    Path.of(
        requireNotNull(System.getProperty(property)) {
            "$property 가 없다 — adapters/build.gradle.kts 가 선언 입력으로 넘긴다"
        },
    )

/**
 * 커밋된 질의 파일을 **읽기 역할로** 돌려 `절표지 → 값` 으로 읽는다.
 *
 * 돌리기 전에 주체와 그물을 **그 접속에서 확인한다** — 이름만 「역할로」이고 실제로는 소유자로 도는
 * 자리가 형제 test 에서 한 번 있었다(`ReadonlyRoleTest.asRole` 의 KDoc).
 */
internal fun runCensusAsReadonlyRole(path: Path): Map<String, String> {
    check(readonlyRoleApplied) { "읽기 역할을 세우지 못했다" }
    return PersistenceTestSupport.adminDataSource.connection.use { connection ->
        becomeReadonlyRole(connection)
        connection.createStatement().use { statement ->
            statement.executeQuery(censusQueryBody(path)).use { rows ->
                buildMap {
                    while (rows.next()) put(rows.getString(1), rows.getString(2))
                }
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
    return lines.subList(head, tail + 1).joinToString("\n")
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
