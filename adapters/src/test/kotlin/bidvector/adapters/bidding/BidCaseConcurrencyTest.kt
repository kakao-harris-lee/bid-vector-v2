package bidvector.adapters.bidding

import bidvector.bidding.ActorKind
import bidvector.bidding.BidCommand
import bidvector.bidding.BidKind
import bidvector.bidding.BidStateTag
import bidvector.bidding.tag
import bidvector.workflow.bidding.BidActor
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * **같은 건을 동시에 여러 번 읽어도 마감 판정 전이는 한 줄이다**(검토 r2 V2-W3 — verifier probe R3b 를 회귀 test 로 커밋).
 *
 * 읽기 셋(목록 · 건 하나 · 타임라인)이 모두 판정을 지나므로, 마감이 막 지난 건을 여러 요청이 동시에 읽으면 판정 쓰기가
 * 경합한다. 조건부 갱신(`case_version = ?`)이 그 경합을 **아무것도 쓰지 않는 쪽**(`VersionConflict`)으로 접고, 진 쪽은
 * 다시 읽어 이미 선 판정을 본다. 그 조건을 빼면 같은 판에 전이 둘이 들어가 타임라인 UNIQUE 위반(500)이 난다(변이로 잰다).
 */
class BidCaseConcurrencyTest : BidCaseDbFixture() {
    @Test
    fun `마감이 지난 건을 동시에 읽어도 시스템 판정은 건마다 한 줄이고 오류가 없다`() {
        val pool = Executors.newFixedThreadPool(THREADS)
        val errors = Collections.synchronizedList(mutableListOf<String>())
        val states = Collections.synchronizedSet(mutableSetOf<BidStateTag>())
        val systemCounts = mutableListOf<Int>()
        try {
            repeat(ROUNDS) { round ->
                val mine = account("conc-$round")
                val key = notice("conc-$round")
                seedNotice(key, now.plusSeconds(HOUR))
                val caseId =
                    workflow()
                        .open(mine, key, BidKind.REAL)
                        .view.case.id
                now = now.plusSeconds(2 * HOUR)
                val start = CountDownLatch(1)
                val done = CountDownLatch(THREADS)
                repeat(THREADS) { thread ->
                    pool.submit {
                        runCatching {
                            start.await()
                            val reader = workflow()
                            when (thread % READ_KINDS) {
                                0 -> reader.list(mine, BidKind.REAL, null).single().case
                                1 -> reader.read(mine, caseId)!!.case
                                else -> reader.timeline(mine, caseId).let { reader.read(mine, caseId)!!.case }
                            }
                        }.onSuccess { states += it.state.tag }
                            .onFailure { errors += "${it::class.simpleName}: ${it.message}" }
                        done.countDown()
                    }
                }
                start.countDown()
                done.await(WAIT_SECONDS, TimeUnit.SECONDS) shouldBe true
                systemCounts += workflow().timeline(mine, caseId)!!.count { it.actorKind == ActorKind.SYSTEM }
            }
        } finally {
            pool.shutdown()
        }

        errors shouldBe emptyList()
        systemCounts shouldBe List(ROUNDS) { 1 }
        states shouldBe setOf(BidStateTag.DEADLINE_PASSED_UNRECORDED)
    }

    /**
     * **우회 2**(M18/18E 설계 검토) — 같은 판에서 출발한 초안과 빼기가 겹쳐도 **초안을 가진 건이
     * 입찰함 밖으로 나가지 않는다.**
     *
     * 전이표는 「초안을 가진 상태에서 빼기」를 막지만 그 판정은 **use case 가 방금 읽은 상태** 위에서
     * 돈다 — 읽기와 쓰기 사이에 초안이 끼면 표가 본 것은 「관심에서 빼기」였다. 막는 것은 조건부
     * 갱신(`case_version = ?`)이고, 그것이 없으면 초안 행이 남은 채 상태가 뺀 건이 된다. 초안은
     * append-only 라 그 고아는 되돌릴 길이 없다.
     *
     * **경합이 실제로 일어났는지는 단언하지 않는다**(스레드 일정에 달렸다) — 재는 것은 어느 끼임
     * 순서에서도 서야 하는 **불변식 둘**이다: ① 초안 행이 있으면 상태가 뺀 건이 아니다 ② 생성 전이
     * 뒤에 선 사용자 전이가 **정확히 하나**다(둘이 서면 둘째가 첫째의 판 위에 얹혔다는 뜻이고,
     * 타임라인 UNIQUE 위반(500)이면 `errors` 에 남는다).
     */
    @Test
    fun `초안과 빼기가 겹쳐도 초안을 가진 건이 입찰함 밖으로 나가지 않는다`() {
        val pool = Executors.newFixedThreadPool(2)
        val errors = Collections.synchronizedList(mutableListOf<String>())
        try {
            repeat(ROUNDS) { round ->
                val mine = account("race-$round")
                val key = notice("race-$round")
                seedNotice(key, now.plusSeconds(HOUR))
                val caseId =
                    workflow()
                        .open(mine, key, BidKind.REAL)
                        .view.case.id
                // **겹침을 강제한다** — 둘이 쓰기 직전에 만나므로 같은 판을 읽은 뒤 쓰기에 들어간다.
                val barrier = BarrierBidCaseStore(JdbcBidCaseStore(dataSource()))
                val racing = workflow(cases = barrier)
                val start = CountDownLatch(1)
                val done = CountDownLatch(2)
                pool.submit {
                    race(start, done, errors) {
                        racing.draft(mine, caseId, amount(1_000L), now, BidActor.User(mine))
                    }
                }
                pool.submit {
                    race(start, done, errors) {
                        racing.command(mine, caseId, BidCommand.RemoveFromBidBox, BidActor.User(mine))
                    }
                }
                start.countDown()
                done.await(WAIT_SECONDS, TimeUnit.SECONDS) shouldBe true

                // ⓞ 겹침이 **실제로** 일어났다 — 둘 다 쓰기 직전에 닿았고 혼자 지나간 쓰기가 없다.
                barrier.arrived shouldBe 2
                barrier.timedOut shouldBe 0

                val read = requireNotNull(workflow().read(mine, caseId)) { "건이 사라졌다" }
                val state = read.case.state.tag
                val drafts = childRowCountOf("bid_draft", caseId.value)
                // ① 초안이 있으면 입찰함 밖이 아니다.
                (drafts > 0 && state == BidStateTag.REMOVED_FROM_BID_BOX) shouldBe false
                // ② 생성 전이 뒤의 사용자 전이는 하나다.
                workflow().timeline(mine, caseId)!!.count { it.fromState != null } shouldBe 1
            }
        } finally {
            pool.shutdown()
        }
        errors shouldBe emptyList()
    }

    private fun race(
        start: CountDownLatch,
        done: CountDownLatch,
        errors: MutableList<String>,
        body: () -> Unit,
    ) {
        runCatching {
            start.await()
            body()
        }.onFailure { errors += "${it::class.simpleName}: ${it.message}" }
        done.countDown()
    }

    private companion object {
        const val THREADS = 8
        const val ROUNDS = 12
        const val READ_KINDS = 3
        const val HOUR = 3_600L
        const val WAIT_SECONDS = 60L
    }
}
