package bidvector.adapters.bidding

import bidvector.adapters.notificationinbox.JdbcNotificationInbox
import bidvector.adapters.notificationinbox.JdbcNotificationInboxStore
import bidvector.adapters.notificationinbox.JdbcNotificationSweepCandidates
import bidvector.bidding.BidKind
import bidvector.bidding.BidStateTag
import bidvector.bidding.NoticeKey
import bidvector.procurement.NoticeStatus
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.Resolution
import bidvector.workflow.bidding.NOTIFICATION_WINDOW_POLICY
import bidvector.workflow.bidding.NotificationWindowPolicyData
import bidvector.workflow.bidding.SweepNotifications
import bidvector.workflow.notificationinbox.NotificationBidKind
import bidvector.workflow.notificationinbox.NotificationInboxItem
import bidvector.workflow.notificationinbox.NotificationKind
import bidvector.workflow.notificationinbox.NotificationPageRequest
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * 훑기 후보 질의의 실 DB 축(M7/7C③-b · D-7C3B-8) — 창 판정은 순수 test 가 재고, 여기서 재는 것은
 * **질의가 무엇을 읽어 오는가**다: 전 계정 · 실투찰만 · 유효 마감의 정의 · 공고 개정 축.
 *
 * `bidvector.adapters.bidding` 에 두는 이유는 모집단이 `bid_case` 이고 [BidCaseDbFixture] 의 출하
 * 조립(건 저장소 · 마감 질의 · use case)을 그대로 쓰기 때문이다 — 어댑터 클래스의 패키지가 아니라
 * **읽는 표**를 따라간다.
 */
internal class NotificationSweepCandidatesTest : BidCaseDbFixture() {
    private val policy: NotificationWindowPolicyData =
        (NOTIFICATION_WINDOW_POLICY.resolve(LocalDate.ofInstant(now, ZoneOffset.UTC)) as Resolution.Resolved).value

    /** 마감이 KST 로 내일인 시각 — 출하 창(D-1)의 한가운데다. */
    private val tomorrow: Instant = Instant.parse("2026-10-22T05:00:00Z")
    private val farFuture: Instant = Instant.parse("2026-12-01T05:00:00Z")

    /** 이미 지난 마감 — 시간 창 셋과 개정 축의 「마감 미경과」가 모두 닫히는 자리다(M19/19D). */
    private val pastDeadline: Instant = Instant.parse("2026-10-20T05:00:00Z")

    private fun candidates(horizon: Instant = now.plus(Duration.ofDays(policy.horizonDays + 1))) =
        JdbcNotificationSweepCandidates(dataSource()).candidates(now, horizon)

    /**
     * 같은 공고에 **서면 건과 실투찰 건을 각각** 담는다 — 공고는 한 번만 심는다([seedNotice] 가
     * 원문 관측도 함께 넣으므로 같은 키로 두 번 부르면 그 표의 PK 에서 걸린다).
     */
    private fun openTwoKindsOn(
        account: AccountId,
        key: NoticeKey,
    ) {
        seedNotice(key, tomorrow)
        val flow = workflow()
        flow.open(account, key, BidKind.PAPER)
        flow.open(account, key, BidKind.REAL)
    }

    /** 건 하나를 담는다 — 공고를 먼저 심어 유효 마감이 **공고 행의 값**이 되게 한다. */
    private fun openCase(
        account: AccountId,
        key: NoticeKey,
        deadline: Instant,
        kind: BidKind = BidKind.REAL,
    ): Long {
        seedNotice(key, deadline)
        return workflow()
            .open(account, key, kind)
            .view.case.id.value
    }

    @Test
    fun `훑기는 전 계정을 보고 계정을 행에서 낸다`() {
        val first = account("sweep-one")
        val second = account("sweep-two")
        openCase(first, notice("SWEEP-A"), tomorrow)
        openCase(second, notice("SWEEP-B"), tomorrow)

        // `AccountId` 는 내용 비교를 제공하지 않는다(그 선택의 사유는 그 타입의 KDoc) — 값으로 본다.
        candidates().map { it.account.value } shouldContainExactly listOf(first.value, second.value)
    }

    /**
     * **페이퍼도 모집단이고 종류가 실려 나온다**(M9/paper-bid · D-M9P-2).
     *
     * 앞 판은 질의가 `bid_kind = 'REAL'` 로 서면 건을 **버렸고** 이 자리의 test 가 「후보가
     * 아니다」를 잠그고 있었다. V25 가 축을 알림함 키에 넣어 덮어쓸 자리가 없어졌으므로 그
     * 주장이 뒤집힌 것이지 자리가 없어진 것이 아니다 — **같은 자리에서 반대 주장을 잰다**.
     *
     * 재는 것 둘: ⓐ 같은 공고의 두 건이 **둘 다** 후보다 ⓑ 각 행이 **자기 종류**를 싣고 온다
     * (한 값으로 접히면 순수 함수가 두 건을 같은 묶음에 적는다 — 그러면 저장 층에서 다시
     * 덮어쓴다). 종류를 세는 것이 아니라 **짝**으로 본다.
     */
    @Test
    fun `페이퍼 건도 후보이고 행이 자기 투찰 종류를 싣고 온다`() {
        val account = account("sweep-paper")
        val shared = notice("SWEEP-P")
        // 공고는 **한 번만** 심는다(`openCase` 는 공고를 함께 심으므로 같은 키로 두 번 부를 수
        // 없다) — 두 건은 같은 공고에 서고, 그것이 이 test 가 재려는 모양이다.
        openTwoKindsOn(account, shared)

        val found = candidates()

        found.size shouldBe 2
        found.map { it.bidKind } shouldContainExactlyInAnyOrder listOf(BidKind.PAPER, BidKind.REAL)
        // 같은 공고다 — 갈리는 것은 종류 하나뿐이고, 그 하나가 묶음을 가른다.
        found.map { it.notice.noticeNumber }.distinct().size shouldBe 1
    }

    @Test
    fun `창 밖의 마감은 후보가 아니다`() {
        val account = account("sweep-far")
        openCase(account, notice("SWEEP-F"), farFuture)

        candidates().shouldBeEmpty()
    }

    /**
     * 유효 마감의 정의가 **마감 판정과 같다**: 공고 행이 있으면 그 값, 파기돼 행이 없으면 담을 때의
     * 사본. 둘이 갈리면 마감 판정과 마감 알림이 서로 다른 마감을 본다.
     */
    @Test
    fun `유효 마감은 공고 행의 값이고 파기 뒤에는 담을 때의 사본이다`() {
        val account = account("sweep-eff")
        val key = notice("SWEEP-E")
        openCase(account, key, tomorrow)

        candidates().single().deadlineAt shouldBe tomorrow

        // 공고가 정정되면 **라이브 값**이 따라 움직인다 — 마감이 창 밖으로 나갔는데도 후보로
        // 남는 것은 **개정 축**이 집기 때문이고, 그 건이 보는 마감은 이제 공고 행의 새 값이다.
        correctNoticeDeadline(key, farFuture)
        candidates().single().deadlineAt shouldBe farFuture

        // 공고가 파기되면 담을 때의 **사본**이 남는다(건은 FK 가 없어 그대로 있다). 개정 축은
        // 공고 행과 함께 사라지므로 이 건은 다시 마감 축으로만 후보가 된다.
        purgeNotice(key)
        val afterPurge = candidates().single()
        afterPurge.deadlineAt shouldBe tomorrow
        afterPurge.noticeRevision shouldBe null
        afterPurge.noticeUpdatedAt shouldBe null
    }

    @Test
    fun `적격심사 건은 서류 기한으로 후보가 된다`() {
        val account = account("sweep-doc")
        val key = notice("SWEEP-D")
        val id = openCase(account, key, farFuture)
        adminExecute(
            "UPDATE bid_case SET state = 'UNDER_QUALIFICATION_REVIEW', document_due_at = '$tomorrow' " +
                "WHERE id = $id",
        )

        val found = candidates().single()
        found.state shouldBe BidStateTag.UNDER_QUALIFICATION_REVIEW
        found.documentDueAt shouldBe tomorrow
    }

    /** 개정 축은 **V2 트리거가 올린 값**이다 — test 가 숫자를 심지 않는다. */
    @Test
    fun `담은 뒤 정정된 공고는 개정 번호와 개정 시각을 싣고 온다`() {
        val account = account("sweep-rev")
        val key = notice("SWEEP-R")
        openCase(account, key, farFuture)
        candidates().shouldBeEmpty()

        correctNoticeDeadline(key, farFuture.plusSeconds(3_600))

        val found = candidates().single()
        found.noticeRevision shouldBe 2L
        requireNotNull(found.noticeUpdatedAt)
        found.noticeUpdatedAt!!.isAfter(found.openedAt) shouldBe true
    }

    // --- 출하 조립 전체 ---------------------------------------------------------

    /**
     * 질의 → 순수 판정 → 알림함 쓰기 → 읽기까지 **출하 어댑터만으로** 한 번(D-7C3B-8). 이 test 가
     * 초록이면 러너가 하는 일이 실 DB 위에서 선다는 뜻이다 — 창 판정의 전수는 순수 test 가 진다.
     */
    @Test
    fun `훑기 한 번이 마감 임박 항목을 실 DB 알림함에 세운다`() {
        val account = account("sweep-e2e")
        openCase(account, notice("SWEEP-X"), tomorrow)

        val sweep =
            SweepNotifications(
                JdbcNotificationSweepCandidates(dataSource()),
                JdbcNotificationInbox(dataSource()),
                { now },
                policy,
            )
        val first = sweep.run()

        first.casesRead shouldBe 1
        first.created shouldBe 1
        first.failed shouldBe 0
        itemsOf(account).map { it.fact.kind } shouldContainExactly listOf(NotificationKind.BID_DEADLINE_IMMINENT)
        itemsOf(account).map { it.group.bidKind } shouldContainExactly listOf(NotificationBidKind.REAL)

        // **멱등하다** — 두 번째 실행은 같은 키를 갱신할 뿐 항목을 늘리지 않는다(NOTI-10 의 PK).
        val second = sweep.run()
        second.created shouldBe 0
        second.updated shouldBe 1
        itemsOf(account).size shouldBe 1
    }

    /**
     * **출하 경로 전체에서 두 연습이 두 항목이 된다**(M9/paper-bid 의 acceptance 를 러너 축에서).
     * 질의 → 순수 판정 → 알림함 쓰기까지 어댑터만으로 돌려, 같은 공고의 서면·실투찰 건이 각자의
     * 항목을 얻고 **묶음 계수가 섞이지 않는지**를 본다.
     */
    @Test
    fun `훑기 한 번이 같은 공고의 서면과 실투찰에 각각 항목을 세운다`() {
        val account = account("sweep-both")
        val shared = notice("SWEEP-B2")
        openTwoKindsOn(account, shared)

        val report =
            SweepNotifications(
                JdbcNotificationSweepCandidates(dataSource()),
                JdbcNotificationInbox(dataSource()),
                { now },
                policy,
            ).run()

        report.casesRead shouldBe 2
        report.created shouldBe 2
        val items = itemsOf(account)
        items.map { it.group.bidKind } shouldContainExactlyInAnyOrder
            listOf(NotificationBidKind.PAPER, NotificationBidKind.REAL)
        // 묶음 계수가 두 축을 합치지 않는다 — 합치면 둘 다 2 다.
        items.forEach { it.groupCounts.itemCount shouldBe 1 }
    }

    private fun itemsOf(account: AccountId): List<NotificationInboxItem> =
        JdbcNotificationInboxStore(dataSource())
            .list(account, NotificationPageRequest(page = 0, size = 20, unreadOnly = false))
            .items

    // --- 공고 취소 축 (M19/19D) --------------------------------------------------

    /**
     * 재수집이 새 상태를 관측한 꼴 — 상태 축 변경은 **새 관측을 동반해야 한다**(V2 의 신선도
     * 가드). 손으로 `status` 만 바꾸는 `UPDATE` 는 거부되므로 이 하네스가 production 과 같은
     * 모양을 만든다. 그 `UPDATE` 가 트리거로 `revision` 과 `updated_at` 을 함께 올린다.
     */
    private fun observeNoticeStatus(
        key: NoticeKey,
        status: String,
    ) {
        val observationKey = "obs-${key.noticeNumber}-$status"
        adminExecute(
            "INSERT INTO raw_observation (observation_key, source_endpoint, payload, payload_fields, " +
                "observed_at, release_sha, inserted_at) " +
                "VALUES ('$observationKey', 'NOTICE_LIST', '{}', '{}'::jsonb, now(), 'test', now())",
        )
        adminExecute(
            "UPDATE notice SET status = '$status', observation_key = '$observationKey' " +
                "WHERE notice_number = '${key.noticeNumber}'",
        )
    }

    /**
     * 담은 **뒤** 취소가 관측되고 **마감은 이미 지난** 건 — 시간 창 셋 가운데 어느 것도 집지
     * 않는 모양이다. 개정 축까지 닫히는 것이 요점이다: 취소 관측이 `revision` 을 2 로 올리므로
     * 마감이 남아 있으면 그 축이 이 건을 집어 **넷째 갈래가 없어도** 후보가 된다.
     */
    private fun openThenCancel(
        account: AccountId,
        key: NoticeKey,
    ) {
        openCase(account, key, tomorrow)
        correctNoticeDeadline(key, pastDeadline)
        observeNoticeStatus(key, CANCELLED)
    }

    private fun sweep() =
        SweepNotifications(
            JdbcNotificationSweepCandidates(dataSource()),
            JdbcNotificationInbox(dataSource()),
            { now },
            policy,
        )

    /**
     * **넷째 갈래가 없으면 이 건은 모집단에 아예 들지 않는다**(D-5) — 순수 커널의 새 술어가
     * 아무리 옳아도 영영 거짓이고, 순수 test 는 그래도 전부 초록이다. 그 갈래를 지키는 것이
     * 이 자리다.
     *
     * 음성 대조가 같은 test 안에 있다 — 취소를 관측하기 **전에는** 후보가 0 이다. 그래야
     * 「원래 들어오던 건이었다」가 아님이 보인다.
     */
    @Test
    fun `마감이 지난 취소 공고의 건도 후보가 되고 취소 사실을 싣고 온다`() {
        val account = account("sweep-cancel")
        val key = notice("SWEEP-C1")
        openCase(account, key, tomorrow)
        correctNoticeDeadline(key, pastDeadline)
        candidates().shouldBeEmpty()

        observeNoticeStatus(key, CANCELLED)

        val found = candidates().single()
        found.noticeCancelled shouldBe true
        found.deadlineAt shouldBe pastDeadline
    }

    /**
     * **상태 어휘 전수에서 취소 하나만** 사실을 세운다(설계 검토 우회 6). 모집단은 도메인 열거이고
     * 손 목록이 아니다 — 어휘가 늘면 이 test 의 모집단도 함께 자란다.
     *
     * 마감을 멀리 두어 여섯 **전부가 후보**가 되게 한다(개정 축이 집는다). 그래야 「취소만
     * 후보다」가 아니라 「후보 여섯 가운데 취소만 사실을 세운다」를 재게 된다 — 상태 비교를
     * 「열림이 아니면」으로 넓히는 변이가 여기서 붉는다.
     */
    @Test
    fun `공고 상태 전수 가운데 취소에서만 취소 사실이 선다`() {
        val account = account("sweep-status")
        // 번호는 **대문자 토막**으로 짓는다 — 상태 이름을 그대로 끼우면 담기 경로의 정규화와
        // 씨앗의 글자가 갈릴 수 있고, 그러면 LEFT JOIN 이 조용히 비켜 간다.
        val seeded =
            NoticeStatus.entries.withIndex().associate { (index, status) ->
                val key = notice("SWEEP-ST$index")
                openCase(account, key, farFuture)
                observeNoticeStatus(key, status.name)
                key.noticeNumber to status
            }
        seeded.keys.shouldNotBeEmpty()

        val found = candidates().associateBy { it.notice.noticeNumber }

        found.keys shouldContainExactlyInAnyOrder seeded.keys
        seeded.forEach { (number, status) ->
            withClue(status.name) {
                found.getValue(number).noticeCancelled shouldBe (status == NoticeStatus.Cancelled)
            }
        }
    }

    /**
     * **어휘 밖 글자 한 행이 훑기를 멈추지 않는다**(D-6). `notice.status` 는 닫힌 어휘의 CHECK 가
     * 없는 `TEXT` 라(V1: `status <> ''`) 이 모양이 실제로 들어올 수 있고, 어댑터가 그 열을
     * `valueOf` 로 복원했다면 **한 행이 훑기 run 전체를 멈춘다**.
     */
    @Test
    fun `어휘 밖 상태 글자는 훑기를 멈추지 않고 취소도 아니다`() {
        val account = account("sweep-unknown-status")
        val key = notice("SWEEP-U1")
        openCase(account, key, farFuture)
        observeNoticeStatus(key, OUTSIDE_VOCABULARY_STATUS)

        candidates().single().noticeCancelled shouldBe false
        sweep().run().failed shouldBe 0
    }

    /** 공고 행이 없으면 취소가 아니다 — `LEFT JOIN` 의 NULL 을 **거짓**으로 접는다. */
    @Test
    fun `공고 행이 없으면 취소가 아니다`() {
        val account = account("sweep-cancel-purged")
        val key = notice("SWEEP-C0")
        openCase(account, key, tomorrow)
        purgeNotice(key)

        candidates().single().noticeCancelled shouldBe false
    }

    /**
     * **한 건에 한 번**(D-7)이고 **읽음은 풀리지 않는다**(D-2). 취소에는 세부가 없으므로 같은
     * 사실을 다시 적어도 `ON_DETAIL_CHANGE` 가 읽은 표시를 지킨다 — 매 훑기마다 배지가 다시
     * 서면 운영자가 같은 소식을 반복해 읽는다.
     */
    @Test
    fun `취소 항목은 훑기를 두 번 돌려도 하나이고 사이에 읽은 표시가 유지된다`() {
        val account = account("sweep-cancel-twice")
        openThenCancel(account, notice("SWEEP-C2"))
        val runner = sweep()

        runner.run().created shouldBe 1
        val first = itemsOf(account).single()
        first.fact.kind shouldBe NotificationKind.NOTICE_CANCELLED
        JdbcNotificationInboxStore(dataSource()).markRead(account, first.key, READ_AT)

        val second = runner.run()

        second.created shouldBe 0
        second.updated shouldBe 1
        val after = itemsOf(account).single()
        after.readAt shouldBe READ_AT
        after.occurredAt shouldBe first.occurredAt
    }

    /**
     * 취소는 **건마다 서는 알림**이다(D-2) — 한 공고의 취소가 계정 둘과 투찰 종류 둘에 각자의
     * 항목을 낸다. 축 하나라도 키에서 빠지면 세 기록이 한 행을 덮어쓴다.
     */
    @Test
    fun `같은 공고의 취소가 계정마다 투찰 종류마다 각자 항목을 세운다`() {
        val first = account("sweep-cancel-a")
        val second = account("sweep-cancel-b")
        val key = notice("SWEEP-C3")
        seedNotice(key, tomorrow)
        val flow = workflow()
        flow.open(first, key, BidKind.REAL)
        flow.open(first, key, BidKind.PAPER)
        flow.open(second, key, BidKind.REAL)
        correctNoticeDeadline(key, pastDeadline)
        observeNoticeStatus(key, CANCELLED)

        sweep().run().created shouldBe 3

        itemsOf(first).map { it.group.bidKind } shouldContainExactlyInAnyOrder
            listOf(NotificationBidKind.REAL, NotificationBidKind.PAPER)
        itemsOf(second).map { it.group.bidKind } shouldContainExactly listOf(NotificationBidKind.REAL)
        (itemsOf(first) + itemsOf(second)).forEach {
            it.fact.kind shouldBe NotificationKind.NOTICE_CANCELLED
        }
    }

    private companion object {
        /** 저장된 「취소」의 글자 — 정본은 도메인 열거 하나다(어댑터가 쓰는 것과 같은 자리). */
        val CANCELLED: String = NoticeStatus.Cancelled.name

        /** 어휘 **밖**의 상태 글자 — V1 의 CHECK 는 비어 있지 않음만 보므로 저장된다. */
        const val OUTSIDE_VOCABULARY_STATUS = "Rescinded"

        val READ_AT: Instant = Instant.parse("2026-10-21T06:00:00Z")
    }
}
