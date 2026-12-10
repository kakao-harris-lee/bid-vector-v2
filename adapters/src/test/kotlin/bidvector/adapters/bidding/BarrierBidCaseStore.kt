package bidvector.adapters.bidding

import bidvector.sharedkernel.AccountId
import bidvector.workflow.bidding.AppliedTransition
import bidvector.workflow.bidding.BidCaseStorePort
import bidvector.workflow.bidding.TransitionWrite
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 실 저장소를 감싸 **쓰기 직전에 둘을 만나게** 하는 test 전용 장식자.
 *
 * 왜 필요한가: use case 는 「읽기 → 전이표 → 쓰기」 순서이고, 두 요청을 스레드 둘에 던지는 것만으로는
 * 한쪽이 그 셋을 다 끝낸 뒤에 다른 쪽이 시작하기 쉽다. 그러면 이름이 경합인 test 가 **겹치지 않은**
 * 두 번의 순차 실행을 재고, 조건부 갱신을 느슨하게 바꾸는 변이에도 초록으로 남는다(실측: 다섯 라운드
 * 내내 초록이었다 — M18/18E 계약 갱신 ② D-27 ②).
 *
 * 그래서 [applyTransition] 입구에 장벽을 둔다. 거기 닿았다는 것은 그 요청이 **읽기를 이미 마쳤다**는
 * 뜻이므로, 둘이 장벽에서 만나면 **같은 판을 읽은 뒤 쓰기에 들어간다**가 성립한다. 한쪽이 전이표에서
 * 거절돼 쓰기에 닿지 않는 설계도 있을 수 있으니 장벽에 시간 제한을 두고, 그 경우 기다리던 쪽은
 * 매달리지 않고 그냥 쓴다([timedOut] 이 그 사실을 들어 test 가 「겹침이 없었다」를 구분한다).
 *
 * 출하 코드는 건드리지 않는다 — 이 장식자는 test source set 에만 있고 포트를 위임으로 넘긴다.
 */
internal class BarrierBidCaseStore(
    private val delegate: BidCaseStorePort,
    private val parties: Int = 2,
    private val waitSeconds: Long = 5,
) : BidCaseStorePort by delegate {
    private val barrier = CyclicBarrier(parties)
    private val arrivals = AtomicInteger(0)
    private val timeouts = AtomicInteger(0)

    /** 장벽에 닿은 쓰기의 수 — `parties` 와 같으면 **실제로 겹쳤다**. */
    val arrived: Int get() = arrivals.get()

    /** 시간 제한에 걸려 혼자 지나간 쓰기의 수 — 0 이어야 겹침이 섰다. */
    val timedOut: Int get() = timeouts.get()

    override fun applyTransition(
        account: AccountId,
        applied: AppliedTransition,
    ): TransitionWrite {
        arrivals.incrementAndGet()
        runCatching { barrier.await(waitSeconds, TimeUnit.SECONDS) }
            .onFailure { timeouts.incrementAndGet() }
        return delegate.applyTransition(account, applied)
    }
}
