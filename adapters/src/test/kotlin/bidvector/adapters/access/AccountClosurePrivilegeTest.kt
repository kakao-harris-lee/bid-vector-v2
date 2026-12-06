package bidvector.adapters.access

import bidvector.adapters.persistence.PersistenceTestSupport
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import java.sql.SQLException

/** 권한 거부와 트리거 거부는 **다른 코드**다 — 둘을 한 단언으로 접으면 어느 겹이 막았는지 모른다. */
private const val INSUFFICIENT_PRIVILEGE = "42501"
private const val TRIGGER_REFUSAL = "P0001"

/**
 * **비파괴 확인** — runbook §4.5 의 사고 처치 절이 받아 적는 질의와 같은 것이다(verifier r2 N-1).
 * 가드가 섰는지를 「닫아 보고」 확인하면 그 한 줄이 실제 계정을 영영 닫는다.
 */
private const val GUARD_ENABLED =
    "SELECT tgenabled = 'O' FROM pg_trigger WHERE tgname = 'account_closure_guard'"

/**
 * V33 이 세운 경계의 **실측**(M17/17E) — R-5 가 요구한 「양쪽 다 재라」다.
 *
 * 재는 것은 넷이다.
 *  ① 입찰 이력 셋의 DELETE: **소유자는 되고 앱 역할은 안 된다**. 앱 역할 쪽은 겹이 둘이라
 *    권한(42501)과 트리거(P0001)를 **따로** 잰다 — 한쪽만 재면 다른 쪽이 조용히 열려도 초록이다.
 *  ② 닫기의 단방향성: 값 → NULL 도, 값 → 다른 값도 거부다(소유자에게도).
 *  ③ 비소유자가 닫으면 시각을 **DB 가 정한다** — 미래로 밀어 파기 창을 늦출 수 없다.
 *  ④ 비소유자의 자격 변경이 `updated_at` 을 **멈추지 않는다**(권한 없이 트리거가 찍는다).
 */
class AccountClosurePrivilegeTest : PersistenceTestSupport() {
    /**
     * **행을 먼저 심는다.** `FOR EACH ROW` 트리거는 지울 행이 0 이면 아예 돌지 않으므로, 빈 표를
     * 상대로 한 DELETE 는 트리거가 막든 말든 성공한다 — 그 초록은 방어의 증거가 아니다
     * (이 test 의 첫 판이 실제로 그렇게 통과했다).
     */
    @Test
    fun `앱 역할은 입찰 이력을 지우지 못한다 — 권한이 먼저 막는다`() {
        seedHistory("app-delete-probe")

        refusedWith(INSUFFICIENT_PRIVILEGE, "DELETE FROM bid_record")
        refusedWith(INSUFFICIENT_PRIVILEGE, "DELETE FROM bid_case_transition")
    }

    /**
     * 둘째 겹 — **권한을 받은 역할이라도** 소유자가 아니면 트리거가 막는다. 권한 표가 언젠가
     * 넓어져도 이 겹이 남는다는 것을 재는 자리다(권한만 재면 그날 조용히 열린다).
     */
    @Test
    fun `권한을 준 비소유자도 트리거가 막는다 — 둘째 겹`() {
        seedHistory("second-layer-probe")
        asOwner("GRANT DELETE ON bid_record TO $APP_ROLE")
        try {
            refusedWith(TRIGGER_REFUSAL, "DELETE FROM bid_record")
        } finally {
            asOwner("REVOKE DELETE ON bid_record FROM $APP_ROLE")
        }
    }

    /**
     * 파기 레인의 자리 — **심은 행이 실제로 사라지는지**까지 센다. `WHERE 1 = 0` 으로는 트리거가
     * 돌지 않아 「소유자도 막힌다」와 구별되지 않는다.
     */
    @Test
    fun `소유자는 입찰 이력을 지울 수 있다 — 파기 레인의 자리다`() {
        val account = seedHistory("owner-delete-probe")

        asOwner("DELETE FROM bid_record WHERE account_id = $account")
        asOwner("DELETE FROM bid_case_transition WHERE account_id = $account")
        asOwner("DELETE FROM bid_case WHERE account_id = $account")

        scalar("SELECT NOT EXISTS (SELECT 1 FROM bid_record WHERE account_id = $account)") shouldBe true
    }

    /** UPDATE 는 **여전히 누구에게도** 열리지 않는다 — 이 slice 가 건드리지 않은 축이다. */
    @Test
    fun `소유자도 입찰 이력을 고칠 수는 없다`() {
        val account = seedHistory("owner-update-probe")

        val thrown =
            runCatching {
                asOwner("UPDATE bid_record SET record_seq = record_seq WHERE account_id = $account")
            }.exceptionOrNull()

        (thrown as? SQLException)?.sqlState shouldBe TRIGGER_REFUSAL
    }

    @Test
    fun `닫힌 시각은 되돌릴 수도 옮길 수도 없다 — 소유자에게도`() {
        val id = seedAccount("closure-probe").value
        asOwner("UPDATE account SET closed_at = now() WHERE id = $id")

        reopening(id, "NULL") shouldBe TRIGGER_REFUSAL
        reopening(id, "now() + interval '10 days'") shouldBe TRIGGER_REFUSAL
    }

    /**
     * **사고 처치의 실측**(M17/17E 수정 라운드 1 — runbook §4.5 의 「악의로 닫힌 계정 되살리기」).
     *
     * 단방향 가드는 **소유자에게도** 서므로(바로 위 test), 창 안에 되살리려면 소유자가 트리거를
     * 잠시 내렸다 다시 달아야 한다. 그 순서를 산문으로만 두면 다음 사람이 그 자리에서 `P0001` 을
     * 만나고, 그때는 파기 창이 돌고 있다.
     *
     * **다시 단 뒤에 가드가 그대로 서는 것**까지 같은 test 가 센다 — 되살림이 가드를 영구히
     * 걷어내는 절차가 되면 그 사고 처치가 다음 사고의 입구다.
     */
    @Test
    fun `소유자는 가드를 내렸다 다시 달아 닫힌 계정을 되살린다 — 그리고 가드는 그대로 선다`() {
        val id = seedAccount("closure-revive").value
        asOwner("UPDATE account SET closed_at = now() WHERE id = $id")
        reopening(id, "NULL") shouldBe TRIGGER_REFUSAL

        asOwner("ALTER TABLE account DISABLE TRIGGER account_closure_guard")
        asOwner("UPDATE account SET closed_at = NULL WHERE id = $id")
        asOwner("ALTER TABLE account ENABLE TRIGGER account_closure_guard")

        scalar("SELECT closed_at IS NULL FROM account WHERE id = $id") shouldBe true
        // **가드가 다시 섰는지는 표에 묻는다**(verifier r2 N-1). 「닫고 되돌려 본다」로 확인하면
        // runbook 을 글자대로 따르는 운영자가 **실제 계정 하나를 영영 닫는다** — 닫기는 되돌릴 수
        // 없고 하루 뒤 파기다. 그래서 절차도 이 test 도 같은 비파괴 확인을 쓴다.
        scalar(GUARD_ENABLED) shouldBe true
    }

    /**
     * 위 확인이 **공허하지 않다**는 증인(음성 대조) — 내려간 가드에서는 같은 질의가 거짓이다.
     * 이것이 없으면 `tgenabled` 조회는 「언제나 참」과 구별되지 않는다.
     */
    @Test
    fun `가드를 내린 동안에는 그 비파괴 확인이 거짓이다`() {
        asOwner("ALTER TABLE account DISABLE TRIGGER account_closure_guard")
        try {
            scalar(GUARD_ENABLED) shouldBe false
        } finally {
            asOwner("ALTER TABLE account ENABLE TRIGGER account_closure_guard")
        }
        scalar(GUARD_ENABLED) shouldBe true
    }

    /**
     * 비소유자가 닫으면 **시각을 고르지 못한다** — 요청이 먼 미래를 실어 파기 창을 늦추는 길이
     * 없다. 그 값이 그대로 들어가면 이 단언이 붉는다.
     */
    @Test
    fun `앱 역할이 닫으면 시각은 DB 가 정한다`() {
        val id = seedAccount("closure-stamp-probe").value

        appConnection().use { connection ->
            connection.createStatement().use {
                it.executeUpdate("UPDATE account SET closed_at = now() + interval '3650 days' WHERE id = $id")
            }
            connection.commit()
        }

        scalar("SELECT closed_at < now() + interval '1 day' FROM account WHERE id = $id") shouldBe true
    }

    /**
     * 앱 역할에는 `updated_at` 의 UPDATE 권한이 **없다**(V20 의 경계 그대로). 그래도 자격 변경
     * 시각이 멈추지 않는 것은 트리거가 찍기 때문이다 — 권한을 넓히지 않고 얻은 것이다.
     */
    @Test
    fun `앱 역할의 자격 변경은 갱신 시각을 움직인다 — 권한 없이 트리거가 찍는다`() {
        val id = seedAccount("stamp-probe").value
        asOwner("UPDATE account SET updated_at = now() - interval '7 days' WHERE id = $id")

        appConnection().use { connection ->
            connection.createStatement().use {
                it.executeUpdate("UPDATE account SET passphrase_hash = 'rotated-hash' WHERE id = $id")
            }
            connection.commit()
        }

        scalar("SELECT updated_at > now() - interval '1 minute' FROM account WHERE id = $id") shouldBe true
    }

    /**
     * **반대 방향** — 자격도 닫힘도 바뀌지 않는 UPDATE 는 그 열을 움직이지 않는다(code-review r1
     * LOW). 앱 역할의 `account` UPDATE 는 셋이고 그 가운데 하나가 **로그인 실패 계수 갱신**이다.
     * 조건이 없으면 실패 한 번도 「자격 변경 시각」을 밀어, 열의 뜻이 「앱이 마지막으로 건드린
     * 시각」으로 넓어진다.
     *
     * 위 test 와 쌍이다 — 하나는 움직이는 갈래, 하나는 움직이지 않는 갈래이고, 둘이 함께여야
     * 「범위가 그만큼이다」가 선다.
     */
    @Test
    fun `앱 역할의 실패 계수 갱신은 갱신 시각을 움직이지 않는다`() {
        val id = seedAccount("stamp-untouched").value
        asOwner("UPDATE account SET updated_at = now() - interval '7 days' WHERE id = $id")

        appConnection().use { connection ->
            connection.createStatement().use {
                it.executeUpdate("UPDATE account SET failed_attempts = failed_attempts + 1 WHERE id = $id")
            }
            connection.commit()
        }

        scalar("SELECT updated_at < now() - interval '6 days' FROM account WHERE id = $id") shouldBe true
        scalar("SELECT failed_attempts = 1 FROM account WHERE id = $id") shouldBe true
    }

    /**
     * 계정 하나와 그 계정의 입찰 이력 한 벌 — 트리거가 **돌 수 있는** 상태를 만든다.
     * 돌려주는 것은 계정 식별자이고, 각 test 가 자기 계정만 상대한다(남의 행을 건드리지 않는다).
     */
    private fun seedHistory(login: String): Long {
        val account = seedAccount(login).value
        asOwner(
            "INSERT INTO bid_case (account_id, notice_number, notice_round, bid_kind, state, " +
                "case_version, created_at, updated_at) " +
                "VALUES ($account, 'closure-$login', '000', 'REAL', 'WATCHING', 0, now(), now())",
        )
        asOwner(
            "INSERT INTO bid_case_transition (case_id, account_id, case_version, from_state, to_state, " +
                "command, actor_kind, actor_detail, reason, retroactive, occurred_at) " +
                "SELECT id, account_id, 1, 'WATCHING', 'WATCHING', 'ADD_TO_BID_BOX', 'USER', " +
                "NULL, NULL, false, now() FROM bid_case WHERE account_id = $account",
        )
        asOwner(
            "INSERT INTO bid_record (case_id, account_id, record_seq, amount_won, amount_currency, amount_vat, " +
                "amount_provenance, submitted_at, confirmed_at, retroactive, draw_numbers) " +
                "SELECT id, account_id, 0, 1000, 'KRW', 'INCLUSIVE', 'OPERATOR_ENTERED', now(), now(), false, '{1}' " +
                "FROM bid_case WHERE account_id = $account",
        )
        return account
    }

    /** 되돌림 시도의 SQLSTATE — 성공해 버리면 `null` 이고 그때 단언이 붉는다. */
    private fun reopening(
        id: Long,
        value: String,
    ): String? {
        val thrown =
            runCatching { asOwner("UPDATE account SET closed_at = $value WHERE id = $id") }.exceptionOrNull()
        thrown shouldNotBe null
        return (thrown as? SQLException)?.sqlState
    }

    private fun refusedWith(
        sqlState: String,
        sql: String,
    ) {
        val thrown =
            runCatching {
                appConnection().use { connection -> connection.createStatement().use { it.execute(sql) } }
            }.exceptionOrNull()

        (thrown as? SQLException)?.sqlState shouldBe sqlState
    }

    private fun asOwner(sql: String) {
        dataSource().connection.use { connection -> connection.createStatement().use { it.execute(sql) } }
    }

    private fun scalar(sql: String): Boolean =
        dataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(sql).use { rs ->
                    rs.next()
                    rs.getBoolean(1)
                }
            }
        }

    private companion object {
        /** 앱 역할 이름 — V2 가 만든 그 역할이다(GRANT 문면이 쓰는 이름과 같아야 한다). */
        const val APP_ROLE = "bidvector_app"
    }
}
