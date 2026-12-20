package bidvector.adapters.persistence

import bidvector.workflow.notificationinbox.BidKindAxis
import bidvector.workflow.notificationinbox.NotificationBidKind
import bidvector.workflow.notificationinbox.NotificationDetail
import bidvector.workflow.notificationinbox.NotificationKind
import bidvector.workflow.notificationinbox.bidKindAxis
import bidvector.workflow.notificationinbox.notificationFactOf
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import java.sql.SQLException
import javax.sql.DataSource

/**
 * **V37 의 어휘 확장을 행이 든 DB 에서 잰다**(M19/19D D-8). 깨끗한 DB 에 전건을 올리는 스키마
 * 게이트들은 이 `DROP`+`ADD` 를 **0 행 위에** 돌리므로, 재선언이 기존 행과 어긋나도 초록이다 —
 * 어휘를 **넓히는** 방향이라 어긋날 수 없다는 것은 주장이고, 이 test 가 그 주장을 잰다.
 *
 * 앞 판 스키마에 행을 심고 다음 마이그레이션을 올리는 꼴은 [withDatabaseAt]·[migrateTo] 의
 * 선례를 그대로 쓴다(같은 패키지 · `RequirementRowMigrationTest` 와 `AccountScopedMigrationTest`).
 *
 * **컨테이너 하나에 이야기 하나**다 — V36 의 거절(음성 대조) · 올린 뒤의 생존 · 새 종류의 수용 ·
 * 어휘 밖의 거절이 **한 DB 의 시간 순서**라야 서로의 대조가 된다. 갈래마다 컨테이너를 띄우면
 * 「V36 에서도 되던 것 아닌가」를 아무 단언도 묻지 않는다.
 */
internal class NotificationKindMigrationTest {
    @Test
    fun `행이 든 V36 에 V37 을 올리면 옛 종류 전부가 남고 새 종류가 들어간다`() {
        withDatabaseAt(BEFORE_KIND_VOCABULARY_MIGRATION) { source ->
            // 모집단이 비면 아래 전수가 아무것도 재지 않는다.
            PRE_V37_KINDS.shouldNotBeEmpty()
            val account = source.insertAccount()
            PRE_V37_KINDS.forEach { kind -> source.insertInboxRow(account, kind) }
            source.kindsInInbox() shouldContainExactlyInAnyOrder PRE_V37_KINDS.map { it.name }

            // 음성 대조 — 올리기 **전에는** 새 종류가 CHECK 에 걸린다. 이것이 없으면 아래
            // 「들어간다」가 V36 에서도 참이었을 가능성을 아무도 묻지 않는다. **어느 제약이
            // 거절했는지까지** 본다: 짝 CHECK 둘도 같은 INSERT 를 거절할 수 있고, 그러면 이
            // 대조가 어휘 축이 아니라 다른 것을 재게 된다.
            withClue("V36 의 어휘는 새 종류를 받지 않아야 한다") {
                shouldThrow<SQLException> { source.insertInboxRow(account, NEW_KIND) }
                    .message shouldContain KIND_CONSTRAINT
            }

            migrateTo(source, KIND_VOCABULARY_MIGRATION)

            // ① 심은 행이 **전부** 남는다 — 재선언이 기존 행을 떨어뜨리지 않았다.
            source.kindsInInbox() shouldContainExactlyInAnyOrder PRE_V37_KINDS.map { it.name }
            // ② 새 종류가 들어간다.
            source.insertInboxRow(account, NEW_KIND)
            source.kindsInInbox() shouldContainExactlyInAnyOrder
                (PRE_V37_KINDS + NEW_KIND).map { it.name }
            // ③ 어휘는 여전히 **닫혀 있다** — 넓힌 것이 「아무 글자나」가 아니다.
            withClue("어휘 밖 종류는 V37 뒤에도 거절되어야 한다") {
                shouldThrow<SQLException> { source.insertRawKind(account, OUTSIDE_VOCABULARY_KIND) }
                    .message shouldContain KIND_CONSTRAINT
            }
        }
    }

    /**
     * 이 test 의 모집단이 **옛 어휘**라는 것을 그 자리에서 잰다 — [PRE_V37_KINDS] 를 「지금 어휘
     * 에서 하나를 뺀 것」으로 유도했으므로, 이 slice 가 종류를 **둘** 더했다면 빠진 쪽이 조용히
     * 「옛 종류」로 섞여 위 ① 이 거짓을 참으로 만든다.
     */
    @Test
    fun `이 마이그레이션이 더하는 종류는 하나다`() {
        (PRE_V37_KINDS + NEW_KIND) shouldContainExactlyInAnyOrder NotificationKind.entries
        PRE_V37_KINDS.filter { it == NEW_KIND }.shouldBeEmpty()
    }

    private companion object {
        /** V37 직전까지 적용한다(V36 포함) — 그 다음 파일이 종류 어휘 축이다. */
        const val BEFORE_KIND_VOCABULARY_MIGRATION = "36"
        const val KIND_VOCABULARY_MIGRATION = "37"

        /** 어휘 **밖**의 글자 — 생길 법한 다음 종류의 이름을 고른다(형태로는 멀쩡하다). */
        const val OUTSIDE_VOCABULARY_KIND = "NOTICE_WITHDRAWN"

        /** 거절한 제약의 이름 — V37 이 **같은 이름으로** 다시 세우는 그 어휘 CHECK 다. */
        const val KIND_CONSTRAINT = "notification_inbox_kind_check"

        val NEW_KIND = NotificationKind.NOTICE_CANCELLED

        /**
         * V37 **앞**의 어휘 — 「지금 어휘 ∖ 이 마이그레이션이 더한 하나」로 유도한다. 손 목록을
         * 두면 종류가 또 늘 때 이 test 가 조용히 좁은 모집단을 돈다. 그 유도가 유효하다는 것은
         * 위 「더하는 종류는 하나다」가 잰다.
         */
        val PRE_V37_KINDS: List<NotificationKind> = NotificationKind.entries.filterNot { it == NEW_KIND }
    }
}

private fun DataSource.insertAccount(): Long =
    connection.use { connection ->
        connection
            .prepareStatement(
                "INSERT INTO account (login_name, passphrase_hash, created_at, updated_at, failed_attempts) " +
                    "VALUES ('kind-migration', 'fixture-hash', now(), now(), 0) RETURNING id",
            ).use { statement ->
                statement.executeQuery().use { rows ->
                    rows.next()
                    rows.getLong("id")
                }
            }
    }

/** 종류 하나의 행 — 짝 둘(투찰 종류 · detail)은 **도메인에서 유도한다**. */
private fun DataSource.insertInboxRow(
    account: Long,
    kind: NotificationKind,
) = insertRow(account, kind.name, bidKindFor(kind).name, detailFor(kind)?.name)

/** 어휘 밖 글자의 행 — 짝 CHECK 가 아니라 **어휘 CHECK** 에 걸려야 한다(그래서 짝은 맞춰 둔다). */
private fun DataSource.insertRawKind(
    account: Long,
    kind: String,
) = insertRow(account, kind, NotificationBidKind.REAL.name, null)

private fun DataSource.insertRow(
    account: Long,
    kind: String,
    bidKind: String,
    detail: String?,
) = connection.use { connection ->
    connection
        .prepareStatement(
            "INSERT INTO notification_inbox " +
                "(account_id, kind, notice_number, notice_round, bid_kind, detail_code, occurred_at, updated_at) " +
                "VALUES (?, ?, 'R19D-MIG-1', '000', ?, ?, now(), now())",
        ).use { statement ->
            statement.setLong(1, account)
            statement.setString(2, kind)
            statement.setString(3, bidKind)
            statement.setString(4, detail)
            statement.executeUpdate()
        }
}

private fun DataSource.kindsInInbox(): List<String> =
    connection.use { connection ->
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT kind FROM notification_inbox").use { rows ->
                buildList {
                    while (rows.next()) add(rows.getString("kind"))
                }
            }
        }
    }

/** 그 종류의 축에 맞는 투찰 종류 — 축 표가 정본이고 소진 `when` 이라 축이 늘면 컴파일이 막힌다. */
private fun bidKindFor(kind: NotificationKind): NotificationBidKind =
    when (kind.bidKindAxis) {
        BidKindAxis.PER_BID_CASE -> NotificationBidKind.REAL
        BidKindAxis.PER_NOTICE -> NotificationBidKind.NONE
    }

/**
 * 그 종류가 **실을 수 있는** detail — 복원 codec([notificationFactOf])이 정본이다. 종류 ↔ detail
 * 짝의 표를 여기 손으로 또 적으면 셋째 정본이 생기고, 그 표가 뒤처지면 이 test 가 재는 것이
 * 「마이그레이션이 행을 지켰는가」에서 「짝 CHECK 가 거부했는가」로 조용히 바뀐다. 그 함수는
 * 어긋난 짝에 던지는 것이 **문서화된 거동**이라, 받는 값을 찾는 것이 곧 짝의 조회다.
 */
private fun detailFor(kind: NotificationKind): NotificationDetail? =
    (sequenceOf<NotificationDetail?>(null) + NotificationDetail.entries.asSequence())
        .first { candidate -> runCatching { notificationFactOf(kind, candidate) }.isSuccess }
