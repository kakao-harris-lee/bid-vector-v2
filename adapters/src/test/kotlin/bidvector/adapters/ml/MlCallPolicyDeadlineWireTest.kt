package bidvector.adapters.ml

import bidvector.sharedkernel.Resolution
import bidvector.workflow.prediction.CallBudget
import contract.bidvector.ml.v1.BidPredictionServiceGrpcKt
import contract.bidvector.ml.v1.CalculateOptimalBidRequest
import contract.bidvector.ml.v1.CalculateOptimalBidResponse
import contract.bidvector.ml.v1.FailureCode
import contract.bidvector.ml.v1.GetModelMetadataRequest
import contract.bidvector.ml.v1.GetModelMetadataResponse
import io.grpc.Context
import io.grpc.ManagedChannel
import io.grpc.Server
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.inprocess.InProcessServerBuilder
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
import java.util.concurrent.TimeUnit

/**
 * M16/16E D-4 ⓑ — **출하 정책의 `deadlineCeiling` 이 호출의 wire deadline 이 되는가.**
 *
 * 왜 이 test 가 따로 필요한가: `MlCallPolicyDataTest` 는 `ML_CALL_POLICY` 의 **값**을 재고
 * `DeadlineCancellationRetryTest` 는 deadline 의 **거동**을 재지만, 뒤엣것은 좁은 test 인스턴스
 * (`testMlCallPolicy`)로 돈다. 그래서 출하 인스턴스의 그 값이 실제 호출에 **실리는지**를 재는 자리가
 * 없었다 — `GrpcBidPredictionGateway.predict` 가 `stub.withDeadlineAfter(...)` 를 그치거나 정책이 아닌
 * 다른 값을 거는 변이가 두 test 아래에서 모두 초록이다(16E 착수 실측).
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
 */
class MlCallPolicyDeadlineWireTest {
    private var server: Server? = null
    private var channel: ManagedChannel? = null

    @AfterEach
    fun tearDown() {
        channel?.shutdownNow()
        server?.shutdownNow()
    }

    /**
     * 서버가 **받은** deadline 을 적는 servicer. `Context.current().deadline` 은 gRPC 가 요청의
     * `grpc-timeout` 헤더에서 복원한 값이다 — client 쪽 값을 그대로 읽는 것이 아니라 **wire 를 지나온
     * 것**이다(이 test 의 축이 그것이다).
     */
    private class DeadlineRecordingServicer :
        BidPredictionServiceGrpcKt.BidPredictionServiceCoroutineImplBase() {
        var observedRemainingMillis: Long? = null

        override suspend fun calculateOptimalBid(request: CalculateOptimalBidRequest): CalculateOptimalBidResponse {
            observedRemainingMillis = Context.current().deadline?.timeRemaining(TimeUnit.MILLISECONDS)
            // 판정 경로를 타지 않는 응답 하나 — 이 test 는 응답 매핑을 재지 않는다.
            return CalculateOptimalBidResponse
                .newBuilder()
                .also { it.failureBuilder.code = FailureCode.FAILURE_CODE_INVALID_REQUEST }
                .build()
        }

        override suspend fun getModelMetadata(request: GetModelMetadataRequest): GetModelMetadataResponse =
            error("이 test 는 GetModelMetadata 를 부르지 않는다")
    }

    private fun gatewayOn(servicer: DeadlineRecordingServicer): GrpcBidPredictionGateway {
        val serverName = "bidvector-16e-deadline-wire-${System.nanoTime()}"
        server =
            InProcessServerBuilder
                .forName(serverName)
                .directExecutor()
                .addService(servicer)
                .build()
                .start()
        val openChannel = InProcessChannelBuilder.forName(serverName).directExecutor().build()
        channel = openChannel
        // **출하 인스턴스를 그대로 넘긴다** — 이 test 의 대상이 그것이다.
        return GrpcBidPredictionGateway(openChannel, ML_CALL_POLICY, Clock.systemUTC())
    }

    @Test
    fun `ML_CALL_POLICY 의 deadlineCeiling 이 예측 호출의 wire deadline 으로 실린다`() {
        val ceiling =
            ML_CALL_POLICY
                .resolve(LocalDate.now())
                .shouldBeInstanceOf<Resolution.Resolved<MlCallPolicyData>>()
                .value
                .deadlineCeiling
        val servicer = DeadlineRecordingServicer()
        val gateway = gatewayOn(servicer)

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
    fun `deadline 이 걸리지 않은 호출은 이 축의 음성 대조다 — 서버가 deadline 을 보지 못한다`() {
        // 양성 대조의 짝. 같은 servicer·같은 서버에 **gateway 를 지나지 않은** 호출을 하나 보내 서버가
        // 그때는 `Context.current().deadline` 을 null 로 본다는 것을 쟀다. 그래서 위 test 의
        // `shouldNotBeNull` 은 「언제나 참인 단언」이 아니다 — deadline 을 걸지 않으면 null 이 온다.
        val servicer = DeadlineRecordingServicer()
        val serverName = "bidvector-16e-deadline-wire-neg-${System.nanoTime()}"
        server =
            InProcessServerBuilder
                .forName(serverName)
                .directExecutor()
                .addService(servicer)
                .build()
                .start()
        val openChannel = InProcessChannelBuilder.forName(serverName).directExecutor().build()
        channel = openChannel
        val bareStub = BidPredictionServiceGrpcKt.BidPredictionServiceCoroutineStub(openChannel)

        runBlocking { bareStub.calculateOptimalBid(CalculateOptimalBidRequest.getDefaultInstance()) }

        servicer.observedRemainingMillis shouldBe null
    }

    private companion object {
        const val BUDGET_FACTOR = 10L

        /** 전송·직렬화가 먹는 몫의 상한. in-process·directExecutor 라 실측은 이보다 훨씬 작다. */
        val TRANSPORT_SLACK: Duration = Duration.ofSeconds(1)
    }
}
