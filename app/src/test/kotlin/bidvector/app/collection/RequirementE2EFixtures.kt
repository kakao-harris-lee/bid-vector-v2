package bidvector.app.collection

import bidvector.adapters.persistence.JdbcNoticeRepository
import bidvector.adapters.persistence.JdbcRawObservationStore
import bidvector.adapters.persistence.ReleaseIdentifier
import bidvector.app.TEST_NOTICE_URL_HOSTS
import bidvector.procurement.BusinessCategory
import bidvector.procurement.COLLECTION_BUDGET_ZONE
import bidvector.procurement.KONEPS_COLLECTION_POLICY
import bidvector.procurement.NOTICE_NUMBER_RAW_KEY
import bidvector.procurement.NOTICE_ROUND_RAW_KEY
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeKindObservation
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceEndpoint
import bidvector.sharedkernel.Resolution
import java.nio.file.Path
import java.sql.Connection
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import javax.sql.DataSource

/**
 * 후보가 될 공고 한 행 — **출하 쓰기 경로**로 심는다. 요건 수집 E2E 하네스 둘이 **함께 쓴다**:
 * 사본을 두지 않는 사유는 `CollectionRunStateFixtures` 의 그것과 같다(하네스가 하나 늘 때마다 같은
 * 스무 줄이 복제되고 중복 래칫이 그 짝을 센다).
 *
 * 심는 행의 상태는 쓰기 경로가 정하고(관측된 공고 **종류**가 그 입력이다 — 상태 리터럴을 하네스가
 * 적지 않는다), 차수와 마감은 부르는 쪽이 준다. 셋 다 후보 질의의 술어가 보는 축이다(M19/19B).
 */
internal fun seedRequirementCandidateNotice(
    dataSource: DataSource,
    id: NoticeId,
    release: ReleaseIdentifier,
    deadlineAt: Instant,
    noticeKind: NoticeKindObservation = NoticeKindObservation.NotPresent,
    businessCategory: BusinessCategory? = null,
) {
    val policy = (KONEPS_COLLECTION_POLICY.resolve(LocalDate.now()) as Resolution.Resolved).value
    val rawStore = JdbcRawObservationStore(dataSource, policy.fieldContracts, release)
    val observation =
        RawNoticeObservation.of(
            mapOf(NOTICE_NUMBER_RAW_KEY to id.number.value, NOTICE_ROUND_RAW_KEY to id.round.value),
            SourceEndpoint.NOTICE_LIST,
            Instant.now(),
        )
    JdbcNoticeRepository(dataSource, TEST_NOTICE_URL_HOSTS).persist(
        NoticeCollected(
            id = id,
            businessCategory = businessCategory,
            baseAmount = null,
            estimatedAmount = null,
            allocatedBudget = null,
            floorRate = null,
            deadlineAt = deadlineAt,
            openingScheduledAt = null,
            raw = observation,
            noticeKind = noticeKind,
        ),
        rawStore.append(observation),
    )
}

/** 기동 인자의 공통 묶음 — DB 자리와 자격, 그리고 이 갈래와 무관한 상한 하나. */
internal fun collectionE2EBaseProperties(
    database: E2EDatabase,
    operatorCredential: String,
    releaseSha: String,
): Map<String, String> =
    mapOf(
        "server.port" to "0",
        "spring.profiles.active" to "collection-e2e",
        "bidvector.persistence.jdbc-url" to database.jdbcUrl,
        "bidvector.persistence.username" to database.username,
        "bidvector.persistence.credential" to database.credential,
        "operator.credential.value" to operatorCredential,
        "bidvector.evaluation.candidate-cap" to "1000",
        "bidvector.release.sha" to releaseSha,
    )

/**
 * 운영 래퍼가 주는 그 묶음 — 상한·창·쪽 크기·실행 상태에 기본값이 없다. 쪽 크기만 하네스가 정한다
 * (걸러질 공고가 쪽을 통째로 채우는 판을 지으려면 그 수가 작아야 한다).
 *
 * 붙은 달은 래퍼와 **같은 규칙**으로 짓는다(`date +%Y-%m`, KST) — 이 값은 단언이 아니라 입력이고,
 * 기동 대조는 붙은 달과 기동 날짜의 달이 같을 때 선다.
 */
internal fun requirementRunProperties(
    baseUrl: String,
    runStateDir: Path,
    serviceKey: String,
    pageSize: Int,
): Map<String, String> =
    mapOf(
        "bidvector.requirement-collection.mode" to "once",
        "bidvector.requirement-collection.calls-per-day" to "10",
        "bidvector.requirement-collection.calls-total" to "10",
        "bidvector.requirement-collection.deadline-window-days" to "30",
        "bidvector.requirement-collection.page-size" to pageSize.toString(),
        "bidvector.requirement-collection.run-state-dir" to runStateDir.toString(),
        "bidvector.requirement-collection.accounting-period" to YearMonth.now(COLLECTION_BUDGET_ZONE).toString(),
        "bidvector.koneps.service-key" to serviceKey,
        "bidvector.koneps.base-url" to baseUrl,
    )

/**
 * 좁히기가 읽는 **두 입력**을 심는다(M19/19E) — 열린 계정 한 행과 그 계정의 현행 전략 한 행.
 *
 * 전략 행이 없는 계정은 빈 초안으로 읽혀 **아무것도 통과시키지 않으므로**, 계정만 심으면 후보가
 * 0 이다. 그래서 둘을 한 자리에서 심는다 — 하나만 심는 하네스가 조용히 0 을 내지 않게.
 *
 * 칸 이름을 목록으로 들고 그 차례대로 묶는다 — 자리 표시자와 바인드 번호를 손으로 맞추면 칸 하나가
 * 늘 때 두 자리가 갈린다.
 */
internal fun seedNarrowingAccount(
    dataSource: DataSource,
    login: String,
    focusCategories: List<String> = emptyList(),
    excludeKeywordTerms: List<String> = emptyList(),
): Long =
    dataSource.connection.use { connection ->
        val account = connection.insertOpenAccount(login)
        val termsByColumn =
            listOf(focusCategories, emptyList(), emptyList(), emptyList(), excludeKeywordTerms)
        val columns = listOf("account_id", "revision") + STRATEGY_TERM_COLUMNS
        val placeholders = columns.joinToString { "?" }
        connection
            .prepareStatement("INSERT INTO operator_strategy (${columns.joinToString()}) VALUES ($placeholders)")
            .use { statement ->
                statement.setLong(1, account)
                statement.setInt(2, 0)
                termsByColumn.forEachIndexed { index, terms ->
                    statement.setArray(3 + index, connection.createArrayOf("text", terms.toTypedArray()))
                }
                check(statement.executeUpdate() == 1) { "전략 행이 하나 심기지 않았다" }
            }
        account
    }

/** 감시 낱말이 담기는 칸들 — [seedNarrowingAccount] 가 넘기는 목록의 **차례가 이것**이다. */
private val STRATEGY_TERM_COLUMNS =
    listOf(
        "focus_categories",
        "focus_region_terms",
        "exclude_region_terms",
        "required_keyword_terms",
        "exclude_keyword_terms",
    )

/** 닫히지 않은 계정 한 행 — 알림이 갈 계정 전수(곧 좁히기의 모집단)가 이 축으로 읽힌다. */
private fun Connection.insertOpenAccount(login: String): Long {
    val columns = listOf("login_name", "passphrase_hash", "created_at", "updated_at", "failed_attempts")
    val values = listOf("?", "'fixture-hash'", "now()", "now()", "0")
    val sql = "INSERT INTO account (${columns.joinToString()}) VALUES (${values.joinToString()}) RETURNING id"
    return prepareStatement(sql).use { statement ->
        statement.setString(1, login)
        statement.executeQuery().use { rows ->
            check(rows.next()) { "계정 행이 심기지 않았다" }
            rows.getLong("id")
        }
    }
}
