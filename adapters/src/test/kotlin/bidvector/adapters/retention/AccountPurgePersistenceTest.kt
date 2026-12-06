package bidvector.adapters.retention

import bidvector.adapters.persistence.LOCK_NOT_AVAILABLE
import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.sharedkernel.AccountId
import bidvector.workflow.retention.ACCOUNT_PURGE_LOCK_WAIT
import bidvector.workflow.retention.ACCOUNT_PURGE_MAX_PER_RUN
import bidvector.workflow.retention.ACCOUNT_PURGE_WINDOW
import bidvector.workflow.retention.AccountPurgeOutcome
import bidvector.workflow.retention.PurgeClosedAccounts
import bidvector.workflow.strategy.Clock
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import java.time.Duration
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

    /**
     * **보존 표는 불변이다** — 술어 ③ 의 둘째 계수(레지스트리 KDoc 이 「센다」고 적었고 r1 까지
     * 세지 않았다: Codex M5 · vr F-8 ①).
     *
     * [ERASED_TABLES] 에서 0 만 세면 「전부 지우는」 구현과 구별되지 않는다. 보존 쪽을 **전수로**
     * 세고, 그 모집단이 비어 있지 않다는 것을 감사 행으로 함께 보인다(0 == 0 은 아무 말도 하지
     * 않는다).
     */
    @Test
    fun `파기는 보존 표를 건드리지 않는다 — 전수가 불변이다`() {
        val mine = seedEverything("purge-retain")
        seedAuditRow("account:${mine.value}")
        val before = retainedCounts()
        before.getValue("api_request_audit") shouldBe 1L

        close(mine, longClosed())
        purge()
            .run()
            .shouldBeCompleted()
            .report.purged
            .map { it.value } shouldContainExactly listOf(mine.value)

        countsOf(mine).filterValues { it > 0 } shouldBe emptyMap()
        retainedCounts() shouldBe before
    }

    /**
     * **순서 중간에서 터지면 앞 표의 삭제도 함께 되돌아간다**(code-review r1 — 앞 판의 try/catch 가
     * `withConnection` **안**이라 블록이 정상 반환하고 공급원이 `commit()` 을 불렀다. 반쯤 지워진
     * 계정이 커밋되지 않은 것은 서버가 중단된 트랜잭션의 COMMIT 을 ROLLBACK 으로 바꾸기 때문이지
     * 코드 때문이 아니었다).
     *
     * 중간 표에서 소유자에게도 터지는 트리거를 심는다 — `bid_record` 는 `bid_case` **앞**에
     * 지워지므로, 롤백이 없으면 그 행만 사라진 채 계정이 `Failed` 로 보고된다.
     */
    @Test
    fun `순서 중간에서 터지면 앞 표의 삭제도 함께 되돌아간다`() {
        val mine = seedEverything("purge-rollback")
        close(mine, longClosed())
        val before = countsOf(mine)
        raiseOnBidCaseDelete()

        val report =
            try {
                purge().run().shouldBeCompleted().report
            } finally {
                dropRaiseOnBidCaseDelete()
            }

        report.purged.map { it.value } shouldBe emptyList()
        report.failed.map { it.value } shouldContainExactly listOf(mine.value)
        report.failedCauses shouldBe mapOf("P0001" to 1)
        // 앞 표(`bid_record`)의 행이 **그대로**다 — 롤백이 섰다.
        countsOf(mine) shouldBe before
    }

    /** 두 번째 run 은 지울 것이 없다 — 멱등이고, 그 사실이 보고에 **0 으로** 나온다. */
    @Test
    fun `같은 run 을 다시 돌려도 지울 것이 없다`() {
        val mine = seedEverything("purge-idempotent")
        close(mine, longClosed())
        purge()
            .run()
            .shouldBeCompleted()
            .report.purged.size shouldBe 1

        val second =
            purge()
                .run()
                .shouldBeCompleted()
                .report

        second.purged shouldBe emptyList()
        second.failed shouldBe emptyList()
        second.tallies.values.sum() shouldBe 0
    }

    /**
     * **잠금 상한이 그 계정 하나만 접는다**(verifier r2 N-3 — 그 줄을 지우는 변이가 초록이었다:
     * 거동은 옳은데 재는 자리가 없었다).
     *
     * 다른 연결이 한 계정의 `bid_case` 행을 쥔 채 파기를 돌린다. 상한이 없으면 그 계정에서 run 이
     * **무한정 선다** — 그동안 운영 래퍼는 잠금 둘을 쥐고 있어 수집·백업·반입이 함께 밀린다.
     * 상한이 있으면 그 계정만 `55P03` 으로 접히고(통째 롤백) 다음 계정이 지워진다.
     *
     * 홀더는 **스스로 끝난다**(`idle_in_transaction_session_timeout`) — test 가 어떻게 되든 잠금이
     * 유한 시간에 풀린다(`AccessConcurrencyTest` 가 같은 사유로 같은 수법을 쓴다).
     */
    @Test
    fun `행을 쥔 계정은 상한 안에 사유 코드로 접히고 나머지는 지워진다`() {
        val blocked = seedEverything("purge-blocked")
        val other = seedEverything("purge-other")
        listOf(blocked, other).forEach { close(it, longClosed()) }
        val blockedBefore = countsOf(blocked)

        val started = System.nanoTime()
        val report = holdingBidCaseRow(blocked) { purge().run().shouldBeCompleted().report }
        val waited = Duration.ofNanos(System.nanoTime() - started)

        report.failed.map { it.value } shouldContainExactly listOf(blocked.value)
        report.failedCauses shouldBe mapOf(LOCK_NOT_AVAILABLE to 1)
        report.purged.map { it.value } shouldContainExactly listOf(other.value)
        // 쥔 계정은 **통째로** 남는다(앞 표의 삭제도 되돌아간다) · 다른 계정은 사라진다.
        countsOf(blocked) shouldBe blockedBefore
        countsOf(other).filterValues { it > 0 } shouldBe emptyMap()
        // 상한 안에서 끝났다 — 무한 대기가 아니다(여유는 왕복과 나머지 계정의 삭제).
        (waited < ACCOUNT_PURGE_LOCK_WAIT.plus(LOCK_WAIT_SLACK)) shouldBe true
    }

    /**
     * **제동은 실 저장 경로에서도 선다**(verifier r1 F-2 에 대한 처방). 경계 둘을 같은 fixture 로
     * 재는 것이 요점이다 — 상한과 같은 수는 지우고, 하나 더면 **한 행도** 지우지 않는다.
     */
    @Test
    fun `대상이 상한을 넘으면 한 행도 지우지 않는다`() {
        val targets = (1..ACCOUNT_PURGE_MAX_PER_RUN + 1).map { seedEverything("purge-brake-$it") }
        targets.forEach { close(it, longClosed()) }

        val refused = purge().run()

        refused.shouldBeInstanceOf<AccountPurgeOutcome.RefusedTooMany>().targets shouldBe targets.size
        targets.forEach { countsOf(it).values.sum() shouldBe ERASED_TABLES.size }

        // 같은 fixture 에서 상한만 올리면 그 run 은 지운다 — 거절이 「대상 수」 때문임을 가른다.
        purge(maxPerRun = targets.size)
            .run()
            .shouldBeCompleted()
            .report.purged.size shouldBe targets.size
    }

    /**
     * **파기 뒤에는 그 아이디가 빈다**(R-3). 닫힌 동안에는 행이 남아 있어 같은 이름의 가입이
     * 중복으로 거부되고(그 축은 `AccessStorePersistenceTest` 가 잰다), 파기가 그 행을 지운 뒤에야
     * 이름이 풀린다.
     */
    @Test
    fun `파기가 끝나면 같은 아이디를 다시 쓸 수 있다`() {
        val mine = seedEverything("purge-rename")
        close(mine, longClosed())
        accountRowsNamed("purge-rename") shouldBe 1L

        purge()
            .run()
            .shouldBeCompleted()
            .report.purged.size shouldBe 1

        accountRowsNamed("purge-rename") shouldBe 0L
        val reborn = seedAccount("purge-rename")
        (reborn.value != mine.value) shouldBe true
        // 새 계정이 **소유한 행은 0** 이다(자기 `account` 행은 빼고 센다) — 옛 계정의 자료가
        // 이름을 따라오지 않는다.
        countsOf(reborn).filterKeys { it != ACCOUNT_TABLE }.values.sum() shouldBe 0L
    }

    private fun purge(maxPerRun: Int = ACCOUNT_PURGE_MAX_PER_RUN): PurgeClosedAccounts =
        PurgeClosedAccounts(accountErasureStore(dataSource()), Clock { now }, ACCOUNT_PURGE_WINDOW, maxPerRun)

    /** 창이 지난 자리 — 닫는 시각을 세 곳에서 손으로 적지 않게 한 자리에 둔다. */
    private fun longClosed(): Instant = now.minus(ACCOUNT_PURGE_WINDOW).minusSeconds(60)

    /** [RETAINED_TABLES] 전수의 행 수 — 「지우지 않는다」를 **전수로** 센다. */
    private fun retainedCounts(): Map<String, Long> =
        dataSource().connection.use { connection ->
            RETAINED_TABLES.associateWith { table ->
                connection.createStatement().use { statement ->
                    statement.executeQuery("SELECT count(*) FROM ${quoteIdent(table)}").use { rs ->
                        rs.next()
                        rs.getLong(1)
                    }
                }
            }
        }

    private fun seedAuditRow(subject: String) =
        execute(
            "INSERT INTO api_request_audit (occurred_at, subject, method, path, status_code, duration_ms, " +
                "correlation_id) VALUES ('$now', '$subject', 'POST', '/api/account/withdrawal', 204, 1, 'corr')",
        )

    private fun accountRowsNamed(login: String): Long =
        dataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery("SELECT count(*) FROM account WHERE login_name = '$login'").use { rs ->
                    rs.next()
                    rs.getLong(1)
                }
            }
        }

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

    /**
     * 그 계정의 `bid_case` 행을 **쥔 채** [action] 을 돌린다. 쥐는 문장은 값을 바꾸지 않는
     * `FOR UPDATE` 라 행의 내용은 그대로이고 잠금만 선다.
     *
     * 상한을 **서버에** 건다 — 홀더의 트랜잭션이 [HOLD_MS] 넘게 유휴면 PostgreSQL 이 그 백엔드를
     * 끝내고 잠금을 놓는다. 그래야 이 test 가 어떤 이유로 끊겨도 다음 test 의 `TRUNCATE` 가 그
     * 뒤에서 막히지 않는다.
     */
    private fun <T> holdingBidCaseRow(
        account: AccountId,
        action: () -> T,
    ): T {
        require(HOLD_MS > ACCOUNT_PURGE_LOCK_WAIT.toMillis()) {
            "홀더가 파기의 대기 상한보다 먼저 놓으면 「상한에 걸렸다」와 「통과했다」를 가를 수 없다"
        }
        return dataSource().connection.use { connection ->
            connection.autoCommit = false
            connection.createStatement().use {
                it.execute("SET LOCAL idle_in_transaction_session_timeout = '${HOLD_MS}ms'")
                it.executeQuery("SELECT id FROM bid_case WHERE account_id = ${account.value} FOR UPDATE").close()
            }
            try {
                action()
            } finally {
                runCatching { connection.rollback() }
            }
        }
    }

    /**
     * 중간 표에서 **소유자에게도** 터지는 트리거 — 파기 레인은 소유자로 도므로, 소유자를 비껴가는
     * 가드로는 이 갈래가 서지 않는다. `P0001` 은 보고의 사유 코드로 그대로 올라온다.
     */
    private fun raiseOnBidCaseDelete() {
        execute(
            "CREATE FUNCTION purge_test_block_bid_case() RETURNS trigger AS \$block\$ BEGIN " +
                "RAISE EXCEPTION 'purge test block' USING ERRCODE = 'P0001'; END; \$block\$ LANGUAGE plpgsql",
        )
        execute(
            "CREATE TRIGGER purge_test_block_bid_case BEFORE DELETE ON bid_case " +
                "FOR EACH ROW EXECUTE FUNCTION purge_test_block_bid_case()",
        )
    }

    private fun dropRaiseOnBidCaseDelete() {
        execute("DROP TRIGGER IF EXISTS purge_test_block_bid_case ON bid_case")
        execute("DROP FUNCTION IF EXISTS purge_test_block_bid_case()")
    }

    private companion object {
        /** 홀더가 쥐는 **상한** — 파기의 대기 상한보다 길어야 「상한에 걸렸다」가 성립한다. */
        const val HOLD_MS = 20_000L

        /** 대기 상한 위의 여유 — 나머지 계정의 삭제와 왕복 몇 번이 그 안에 든다. */
        val LOCK_WAIT_SLACK: Duration = Duration.ofSeconds(15)
    }
}
