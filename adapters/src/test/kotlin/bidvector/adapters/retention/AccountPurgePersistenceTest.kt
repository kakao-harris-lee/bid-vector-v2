package bidvector.adapters.retention

import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.sharedkernel.AccountId
import bidvector.workflow.retention.ACCOUNT_PURGE_WINDOW
import bidvector.workflow.retention.AccountPurgeOutcome
import bidvector.workflow.retention.PurgeClosedAccounts
import bidvector.workflow.strategy.Clock
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * 탈퇴 파기의 **실 PostgreSQL 측정**(M17/17E) — 계약의 게이트 술어 ③ 이다: fixture 를 **분류된
 * 표 전수**에 심고, 파기 뒤 **내 계정 0 · 남의 계정 불변** 두 계수를 센다.
 *
 * 두 계정인 것이 요점이다. 한 계정만 심으면 「전부 지우는」 구현과 「그 계정만 지우는」 구현이
 * 같은 값을 낸다 — 남의 행이 남는다는 것을 재야 `WHERE account_id = ?` 가 실제로 붙었음이 선다.
 *
 * 소유자 연결로 돈다 — 앱 역할에는 이 표들의 DELETE 권한이 없고, 입찰 이력 셋은 트리거가
 * 소유자만 통과시킨다(`AccountClosurePrivilegeTest` 가 그 둘을 따로 잰다).
 */
class AccountPurgePersistenceTest : PersistenceTestSupport() {
    private val now: Instant = Instant.parse("2026-12-06T03:00:00Z")

    @Test
    fun `닫힌 계정의 행은 분류된 표 전수에서 사라지고 남의 계정은 그대로다`() {
        val mine = seedEverything("purge-mine")
        val theirs = seedEverything("purge-theirs")
        val before = countsOf(theirs)
        before.values.sum() shouldBe ERASED_TABLES.size // 표마다 한 행씩 — 모집단이 비어 있지 않다

        close(mine, now.minus(ACCOUNT_PURGE_WINDOW).minusSeconds(60))

        val outcome = purge().run()

        outcome
            .shouldBeCompleted()
            .report.purged
            .map { it.value } shouldContainExactly listOf(mine.value)
        countsOf(mine).filterValues { it > 0 } shouldBe emptyMap()
        countsOf(theirs) shouldBe before
    }

    /**
     * 창이 지나지 않은 계정은 **이 run 의 대상이 아니다**(D-17E-15 — 하루). 이 단언이 없으면
     * 창 값이 0 이 되어도 아무 test 도 지나지 않는다.
     */
    @Test
    fun `창이 지나지 않은 계정은 아직 지우지 않는다`() {
        val fresh = seedEverything("purge-fresh")
        close(fresh, now.minusSeconds(60))

        val outcome = purge().run()

        outcome
            .shouldBeCompleted()
            .report.purged
            .map { it.value } shouldBe emptyList()
        countsOf(fresh).values.sum() shouldBe ERASED_TABLES.size
    }

    /** 닫히지 않은 계정은 건드리지 않는다 — 파기의 입력은 `closed_at` 하나다. */
    @Test
    fun `닫히지 않은 계정은 대상이 아니다`() {
        val live = seedEverything("purge-live")

        purge()
            .run()
            .shouldBeCompleted()
            .report.purged
            .map { it.value } shouldBe emptyList()

        countsOf(live).values.sum() shouldBe ERASED_TABLES.size
    }

    /**
     * 삭제 **순서**는 FK 간선에서 도출된다 — 손 순서가 아니다. 자식이 부모보다 앞선다는 것을
     * 보고의 순서에서 직접 잰다(순서가 뒤집히면 실행이 FK 위반으로 터지지만, 그때는 「왜」가
     * 보고에 남지 않는다).
     */
    @Test
    fun `삭제 순서는 자식이 부모보다 앞선다`() {
        val order =
            purge()
                .run()
                .shouldBeCompleted()
                .report.deletionOrder
        order.shouldNotBeEmpty()

        (order.indexOf("bid_record") < order.indexOf("bid_case")) shouldBe true
        (order.indexOf("bid_case") < order.indexOf("account")) shouldBe true
        (order.indexOf("browser_session") < order.indexOf("account")) shouldBe true
    }

    private fun purge(): PurgeClosedAccounts =
        PurgeClosedAccounts(accountErasureStore(dataSource()), Clock { now }, ACCOUNT_PURGE_WINDOW)

    /**
     * 순환 거부가 아니라 **완료**로 끝났는가 — 캐스팅이 실패하면 그 자리에서 터진다.
     * `AccountId` 에 값 동등성이 없으므로(식별자를 `==` 로 비교하는 코드를 막는 선택) 계정
     * 비교는 전부 `value` 로 한다.
     */
    private fun AccountPurgeOutcome.shouldBeCompleted(): AccountPurgeOutcome.Completed =
        this as AccountPurgeOutcome.Completed

    private fun close(
        account: AccountId,
        at: Instant,
    ) = execute("UPDATE account SET closed_at = '$at' WHERE id = ${account.value}")

    /** 분류된 표마다 그 계정의 행 수 — **표 전수**가 키다(빠진 표가 조용히 0 으로 세어지지 않게). */
    private fun countsOf(account: AccountId): Map<String, Long> =
        dataSource().connection.use { connection ->
            ERASED_TABLES.entries.associate { (table, column) ->
                connection.createStatement().use { statement ->
                    statement
                        .executeQuery(
                            "SELECT count(*) FROM ${quoteIdent(table)} WHERE ${quoteIdent(column)} = ${account.value}",
                        ).use { rs ->
                            rs.next()
                            table to rs.getLong(1)
                        }
                }
            }
        }

    /**
     * 분류된 표 **전수**에 한 행씩 — 「심은 표 집합 == 분류 집합」을 위 test 가 계수로 잰다.
     * 새 표가 분류만 되고 여기 없으면 그 등식이 먼저 붉는다.
     */
    private fun seedEverything(login: String): AccountId {
        val account = seedAccount(login)
        val id = account.value
        statementsFor(login, id).forEach(::execute)
        return account
    }

    private fun statementsFor(
        login: String,
        id: Long,
    ): List<String> =
        listOf(
            "INSERT INTO browser_session (session_digest, account_id, csrf_digest, created_at, last_used_at, " +
                "idle_expires_at, absolute_expires_at) " +
                "VALUES ('$login-digest', $id, '$login-csrf', '$now', '$now', '$now', '$now')",
            "INSERT INTO operator_strategy (account_id, focus_categories, focus_region_terms, exclude_region_terms, " +
                "required_keyword_terms, exclude_keyword_terms, revision, updated_at) " +
                "VALUES ($id, '{}', '{}', '{}', '{}', '{}', 0, '$now')",
            "INSERT INTO operator_strategy_revision (account_id, revision, focus_categories, focus_region_terms, " +
                "exclude_region_terms, required_keyword_terms, exclude_keyword_terms, applied_at) " +
                "VALUES ($id, 0, '{}', '{}', '{}', '{}', '{}', '$now')",
            "INSERT INTO operator_profile (account_id, business_types, licenses_declared, license_names, " +
                "region_terms, updated_at) VALUES ($id, '{}', false, '{}', '{}', '$now')",
            "INSERT INTO edit_session (id, account_id, operator_id, state, state_payload, expires_at, " +
                "session_version, created_at) " +
                "VALUES ('$login-edit', $id, 'operator', 'WAITING_FOR_VALUE', '{}', '$now', 0, '$now')",
            "INSERT INTO account_business_profile (account_id, nara_registration, nara_registered_fields, " +
                "updated_at) VALUES ($id, 'UNANSWERED', '{}', '$now')",
            "INSERT INTO account_construction_capacity (account_id, license_name, amount_won, assessment_year, " +
                "updated_at) VALUES ($id, '$login-license', 1, 2026, '$now')",
            "INSERT INTO notification_inbox (account_id, kind, notice_number, notice_round, bid_kind, occurred_at, " +
                "created_at, updated_at) " +
                "VALUES ($id, 'NOTICE_REVISED', '$login-N', '001', 'REAL', '$now', '$now', '$now')",
            "INSERT INTO ml_shadow_prediction (run_id, account_id, notice_number, notice_round, correlation_id, " +
                "outcome, elapsed_millis, created_at) " +
                "VALUES ('$login-run', $id, '$login-N', '001', '$login-corr', 'BASE_AMOUNT_ABSENT', 0, '$now')",
            "INSERT INTO bid_case (account_id, notice_number, notice_round, bid_kind, state, case_version, " +
                "created_at, updated_at) " +
                "VALUES ($id, '$login-N', '000', 'REAL', 'WATCHING', 0, '$now', '$now')",
            "INSERT INTO bid_case_transition (case_id, account_id, case_version, from_state, to_state, command, " +
                "actor_kind, actor_detail, reason, retroactive, occurred_at) " +
                "SELECT id, account_id, 1, 'WATCHING', 'WATCHING', 'ADD_TO_BID_BOX', 'USER', NULL, NULL, false, " +
                "'$now' FROM bid_case WHERE account_id = $id",
            "INSERT INTO bid_draft (case_id, account_id, draft_seq, amount_won, amount_currency, amount_vat, " +
                "amount_provenance, presented_at, snapshot_notice_revision, snapshot_taken_at, created_at) " +
                "SELECT id, account_id, 0, 1000, 'KRW', 'INCLUSIVE', 'OPERATOR_ENTERED', '$now', 1, '$now', '$now' " +
                "FROM bid_case WHERE account_id = $id",
            "INSERT INTO bid_record (case_id, account_id, record_seq, amount_won, amount_currency, amount_vat, " +
                "amount_provenance, submitted_at, confirmed_at, retroactive, draw_numbers) " +
                "SELECT id, account_id, 0, 1000, 'KRW', 'INCLUSIVE', 'OPERATOR_ENTERED', '$now', '$now', false, " +
                "'{1}' FROM bid_case WHERE account_id = $id",
            EVALUATION_SNAPSHOT_SEED.statements(login, now).single().replace(
                "FROM account WHERE login_name = 'ret-$login'",
                "FROM account WHERE id = $id",
            ),
        )

    private fun execute(sql: String) =
        dataSource().connection.use { connection -> connection.createStatement().use { it.execute(sql) } }
}
