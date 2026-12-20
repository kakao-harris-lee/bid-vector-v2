package bidvector.adapters.bidding

import bidvector.adapters.notificationinbox.JdbcNotificationInboxStore
import bidvector.bidding.BidKind
import bidvector.bidding.NoticeKey
import bidvector.procurement.NoticeStatus
import bidvector.sharedkernel.AccountId
import bidvector.workflow.notificationinbox.NotificationBidKind
import bidvector.workflow.notificationinbox.NotificationKind
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * **공고 취소 축**의 실 DB(M19/19D). 시간 창 셋과 조건의 모양이 다르다 — 마감 조건이 **없고**
 * 가르는 것은 공고 행의 갱신과 건을 담은 시각의 비교다. 그래서 후보 질의의 갈래도 따로다
 * (`SELECT_SWEEP_CANDIDATES` 의 넷째 OR).
 *
 * 여기서 재는 것 넷: ⓐ 그 갈래가 없으면 들어오지 못하는 건이 들어온다 ⓑ 상태 어휘 전수에서
 * 취소 하나만 사실을 세운다 ⓒ 닫히지 않은 열의 낯선 글자가 훑기를 멈추지 않는다 ⓓ 한 건에
 * 한 번이고 읽은 표시가 남는다. 공용 하네스는 [SweepCandidatesFixture] 다.
 */
internal class NoticeCancelSweepCandidatesTest : SweepCandidatesFixture() {
    /**
     * 이미 지난 마감 — **시간 창 셋과 개정 축의 「마감 미경과」가 모두 닫히는 자리**다. 공용
     * 하네스가 아니라 이 class 가 드는 이유는 그 성질이 취소 축에서만 쓰이기 때문이다(시간 창을
     * 재는 쪽은 창 **안**의 마감이 필요하다).
     */
    private val pastDeadline: Instant = Instant.parse("2026-10-20T05:00:00Z")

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
     * 넷째 갈래의 **둘째 연언지**(「공고 행의 갱신이 건을 담은 뒤」)를 잰다. 그 조건이 없으면
     * 질의가 「취소된 공고를 담은 **모든** 건」을 매 훑기마다 실어 오고, 그 집합은 시간이
     * 지날수록 자라기만 한다 — 순수 커널이 걸러도 읽는 행은 는다.
     *
     * 담는 시계를 공고 관측 **뒤로** 옮긴다. 이 하네스의 [now] 는 test 시계이고 DB 의 `now()` 는
     * 벽시계라, 옮기지 않으면 「먼저 취소된」 모양을 DB 위에서 만들 수 없다(씨앗은 test 시계로
     * 쓰이고 `UPDATE` 는 벽시계로 찍힌다).
     *
     * 같은 공고에 **담은 뒤 취소가 된 건**을 함께 두어 결과가 공허하지 않게 한다 — 질의가 통째로
     * 비면 그 건이 빠진 것으로 붉는다.
     */
    @Test
    fun `담을 때 이미 취소였던 공고의 건은 후보가 아니다`() {
        val early = account("sweep-cancel-early")
        val late = account("sweep-cancel-late")
        val key = notice("SWEEP-CB")
        seedNotice(key, LATE_DEADLINE)
        workflow().open(early, key, BidKind.REAL)
        observeNoticeStatus(key, CANCELLED)

        now = Instant.now().plusSeconds(3_600)
        workflow().open(late, key, BidKind.REAL)

        candidates().map { it.account.value } shouldContainExactly listOf(early.value)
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
     * **한 건에 한 번**(D-7)이고 **읽음은 풀리지 않는다**(D-2) — 두 걸음으로 잰다.
     *
     * ⓐ 같은 사실의 재기록: 행이 늘지 않고 읽은 표시가 남는다. **ⓐ 만으로는 정책을 가르지
     * 못한다**(변이 실측): 사실의 시각이 그대로라 「새 사실이면 푼다」 쪽으로 뒤집어도 거동이
     * 같다. ⓑ 가 그 자리를 닫는다.
     *
     * ⓑ **사실의 시각이 전진해도** 읽음은 그대로다. 취소는 종단이라 그 뒤의 공고 행 갱신은
     * 취소와 무관한 다른 칸의 관측이고(트리거가 `updated_at` 을 함께 올린다), 전진으로 읽음을
     * 풀면 그런 갱신마다 배지가 다시 선다 — 바뀐 것이 없는데 「새 소식」으로 보인다.
     */
    @Test
    fun `취소 항목은 훑기를 두 번 돌려도 하나이고 시각이 전진해도 읽은 표시가 남는다`() {
        val account = account("sweep-cancel-twice")
        val key = notice("SWEEP-C2")
        openThenCancel(account, key)
        val runner = sweep()

        runner.run().created shouldBe 1
        val first = itemsOf(account).single()
        first.fact.kind shouldBe NotificationKind.NOTICE_CANCELLED
        JdbcNotificationInboxStore(dataSource()).markRead(account, first.key, READ_AT)

        // ⓐ 같은 사실을 다시 적는다.
        val second = runner.run()
        second.created shouldBe 0
        second.updated shouldBe 1
        val afterSame = itemsOf(account).single()
        afterSame.readAt shouldBe READ_AT
        afterSame.occurredAt shouldBe first.occurredAt

        // ⓑ 공고 행이 **다른 축으로** 갱신돼 사실의 시각이 전진한다.
        correctNoticeDeadline(key, pastDeadline.minusSeconds(3_600))
        runner.run().updated shouldBe 1
        val afterAdvance = itemsOf(account).single()
        afterAdvance.occurredAt.isAfter(first.occurredAt) shouldBe true
        afterAdvance.readAt shouldBe READ_AT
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

        /** 벽시계보다 **뒤**의 마감 — test 시계를 벽시계 뒤로 옮기는 갈래가 쓴다. */
        val LATE_DEADLINE: Instant = Instant.parse("2027-06-01T05:00:00Z")
    }
}
