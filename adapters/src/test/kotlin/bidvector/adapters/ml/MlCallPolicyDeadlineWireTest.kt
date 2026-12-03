package bidvector.adapters.ml

import bidvector.adapters.contract.InProcessGrpcServer
import bidvector.sharedkernel.Resolution
import bidvector.workflow.prediction.CallBudget
import contract.bidvector.ml.v1.BidPredictionServiceGrpcKt
import contract.bidvector.ml.v1.CalculateOptimalBidRequest
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThanOrEqualTo
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.LocalDate

/**
 * M16/16E D-4 ⓑ — **출하 정책의 `deadlineCeiling` 이 호출의 wire deadline 이 되는가.**
 *
 * 왜 이 test 가 따로 필요한가: `MlCallPolicyDataTest` 는 `ML_CALL_POLICY` 의 **값**을 재고
 * `DeadlineCancellationRetryTest` 는 deadline 의 **거동**을 재지만, 뒤엣것은 좁은 test 인스턴스
 * (`testMlCallPolicy`)로 돈다. 그래서 출하 인스턴스의 그 값이 실제 호출에 **실리는지**를 재는 자리가
 * 없었다 — `GrpcBidPredictionGateway.predict` 가 `stub.withDeadlineAfter(...)` 를 그치거나 정책이 아닌
 * 다른 값을 거는 변이가 두 test 아래에서 모두 초록이다(16E 변이 실측).
 *
 * 16E 가 그 값을 **운영에서 처음 쓰기 시작한다**(shadow 가 켜진다) — 쓰기 시작하는 값은 「닿는가」를
 * 잠근다는 규율의 자리다.
 *
 * ## 무엇을 단언하고 무엇을 하지 않는가
 *
 * 기대값을 `ML_CALL_POLICY` **에서 읽는다** — 그 수를 여기 다시 적으면 `MlCallPolicyDataTest` 의
 * 값 단언과 중복이고, 값이 승인 경로로 바뀌는 날 이 test 가 두 번째로 붉어진다(고칠 자리는 한 곳이다).
 * 그래서 이 test 가 잠그는 것은 **연결**이다: 「정책이 든 수 == 서버가 본 deadline」.
 *
 * 예산(`CallBudget`)은 상한보다 **넉넉히** 준다 — gateway 가 `minOf(예산, 상한)` 을 걸므로 묶는 쪽이
 * 정책이어야 이 단언이 정책을 본다. 반대로 두면 예산을 재는 test 가 된다.
 *
 * 서버·채널은 [InProcessGrpcServer] 가 들고 servicer 는 `BidPredictionServicers.kt` 에 산다 —
 * 둘 다 PR #230 이 뽑아 둔 자리이고, 이 test 는 그 자리를 쓴다(사본을 만들지 않는다).
 */
class MlCallPolicyDeadlineWireTest {
    private val grpc = InProcessGrpcServer("bidvector-16e-deadline-wire")

    @AfterEach
    fun tearDown() {
        grpc.shutdown()
    }

    @Test
    fun `ML_CALL_POLICY 의 deadlineCeiling 이 예측 호출의 wire deadline 으로 실린다`() {
        val ceiling =
            ML_CALL_POLICY
                .resolve(LocalDate.now())
                .shouldBeInstanceOf<Resolution.Resolved<MlCallPolicyData>>()
                .value
                .deadlineCeiling
        val servicer = DeadlineRecordingBidPredictionServicer()
        // **출하 인스턴스를 그대로 넘긴다** — 이 test 의 대상이 그것이다.
        val gateway = GrpcBidPredictionGateway(grpc.start(servicer), ML_CALL_POLICY, Clock.systemUTC())

        runBlocking {
            // 예산은 상한의 열 배 — 묶는 쪽이 정책이게 한다(위 KDoc).
            gateway.predict(testBidPredictionRequest(), CallBudget(ceiling.multipliedBy(BUDGET_FACTOR)))
        }

        // 호출이 서버에 닿지 않았다면 아래 두 비교가 **공허하게 통과**한다 — 그 갈래를 먼저 끊는다.
        val observed = servicer.observedRemainingMillis.shouldNotBeNull()
        // 남은 시간은 상한 **이하**(전송·직렬화에 쓴 만큼 줄어든다)이고, 그 손실은 상한에 비해 작다.
        // 아래쪽 경계를 「상한 - 여유」로 두는 것이 이 단언의 하중이다: deadline 이 예산(열 배)에서
        // 왔거나 다른 수에서 왔으면 이 구간 밖이다.
        Duration.ofMillis(observed) shouldBeLessThanOrEqualTo ceiling
        Duration.ofMillis(observed) shouldBeGreaterThan ceiling.minus(TRANSPORT_SLACK)
    }

    @Test
    fun `출하값과 다른 상한의 정책도 그 상한이 wire 에 실린다 — 리터럴로 박은 변이가 여기서 붉는다`() {
        // verifier L-2 — 위 test 는 기대값을 출하 인스턴스에서 **읽으므로**, gateway 가 정책 대신
        // **출하값과 같은 수를 리터럴로 박아도** 통과한다(그 변이가 실제로 초록이었다 — verifier 변이 C).
        // 그래서 같은 단언을 **출하값과 다른 상한**으로 한 번 더 둔다: 리터럴을 박은 gateway 는 이
        // 인스턴스에서도 그 리터럴을 걸어 구간 밖이 된다. 두 test 가 함께 「정책이 든 수가 wire 에
        // 실린다」를 잠근다 — 한쪽은 출하 인스턴스가 대상이고, 한쪽은 **정책을 읽는다는 성질**이 대상이다.
        val ceiling = SECOND_CEILING
        val policy = testMlCallEffectivePolicy(testMlCallPolicy(deadlineCeiling = ceiling, maxAttempts = 1))
        val servicer = DeadlineRecordingBidPredictionServicer()
        val gateway = GrpcBidPredictionGateway(grpc.start(servicer), policy, Clock.systemUTC())

        runBlocking {
            gateway.predict(testBidPredictionRequest(), CallBudget(ceiling.multipliedBy(BUDGET_FACTOR)))
        }

        val observed = servicer.observedRemainingMillis.shouldNotBeNull()
        Duration.ofMillis(observed) shouldBeLessThanOrEqualTo ceiling
        Duration.ofMillis(observed) shouldBeGreaterThan ceiling.minus(TRANSPORT_SLACK)
    }

    @Test
    fun `deadline 이 걸리지 않은 호출은 이 축의 음성 대조다 — 서버가 deadline 을 보지 못한다`() {
        // 양성 대조의 짝. 같은 servicer 에 **gateway 를 지나지 않은** 호출을 하나 보내 서버가 그때는
        // `Context.current().deadline` 을 null 로 본다는 것을 쟀다. 그래서 위 test 의
        // `shouldNotBeNull` 은 「언제나 참인 단언」이 아니다 — deadline 을 걸지 않으면 null 이 온다.
        val servicer = DeadlineRecordingBidPredictionServicer()
        val bareStub = BidPredictionServiceGrpcKt.BidPredictionServiceCoroutineStub(grpc.start(servicer))

        runBlocking { bareStub.calculateOptimalBid(CalculateOptimalBidRequest.getDefaultInstance()) }

        servicer.observedRemainingMillis shouldBe null
    }

    private companion object {
        const val BUDGET_FACTOR = 10L

        /** 전송·직렬화가 먹는 몫의 상한. in-process·directExecutor 라 실측은 이보다 훨씬 작다. */
        val TRANSPORT_SLACK: Duration = Duration.ofSeconds(1)

        /**
         * 둘째 단언의 상한 — **출하값(5s)과 달라야** 그 test 가 「정책을 읽는다」를 재는 자리가 된다
         * (verifier L-2). 전송 여유보다 넉넉히 크게 둔다.
         */
        val SECOND_CEILING: Duration = Duration.ofSeconds(17)
    }
}
