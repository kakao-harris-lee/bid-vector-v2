package bidvector.adapters.ml

import contract.bidvector.ml.v1.BidPredictionServiceGrpcKt
import contract.bidvector.ml.v1.CalculateOptimalBidRequest
import contract.bidvector.ml.v1.CalculateOptimalBidResponse
import contract.bidvector.ml.v1.FailureCode
import contract.bidvector.ml.v1.GetModelMetadataRequest
import contract.bidvector.ml.v1.GetModelMetadataResponse
import io.grpc.Context
import io.grpc.Status
import io.grpc.StatusException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * M16/16E — 서버가 **받은** deadline 을 적는다. `Context.current().deadline` 은 gRPC 가 요청의
 * `grpc-timeout` 헤더에서 복원한 값이다 — client 쪽 값을 그대로 읽는 것이 아니라 **wire 를 지나온**
 * 것이고, 그 성질이 `MlCallPolicyDeadlineWireTest` 의 축이다. 걸리지 않은 호출에서는 `null` 이다
 * (그 test 의 음성 대조).
 */
internal class DeadlineRecordingBidPredictionServicer :
    BidPredictionServiceGrpcKt.BidPredictionServiceCoroutineImplBase() {
    var observedRemainingMillis: Long? = null

    override suspend fun calculateOptimalBid(request: CalculateOptimalBidRequest): CalculateOptimalBidResponse {
        observedRemainingMillis = Context.current().deadline?.timeRemaining(TimeUnit.MILLISECONDS)
        // 판정 경로를 타지 않는 응답 하나 — 그 test 는 응답 매핑을 재지 않는다.
        return CalculateOptimalBidResponse
            .newBuilder()
            .also { it.failureBuilder.code = FailureCode.FAILURE_CODE_INVALID_REQUEST }
            .build()
    }

    override suspend fun getModelMetadata(request: GetModelMetadataRequest): GetModelMetadataResponse =
        error("이 test 는 GetModelMetadata 를 부르지 않는다")
}

internal class DelayedBidPredictionServicer(
    private val delayMillis: Long,
) : BidPredictionServiceGrpcKt.BidPredictionServiceCoroutineImplBase() {
    val started = AtomicInteger(0)
    val cancelled = AtomicInteger(0)

    override suspend fun calculateOptimalBid(request: CalculateOptimalBidRequest): CalculateOptimalBidResponse {
        started.incrementAndGet()
        try {
            delay(delayMillis)
        } catch (cancellation: CancellationException) {
            cancelled.incrementAndGet()
            throw cancellation
        }
        return CalculateOptimalBidResponse
            .newBuilder()
            .also { it.failureBuilder.code = FailureCode.FAILURE_CODE_INVALID_REQUEST }
            .build()
    }

    override suspend fun getModelMetadata(request: GetModelMetadataRequest): GetModelMetadataResponse =
        error("이 test 는 GetModelMetadata 를 부르지 않는다")
}

internal class FlakyBidPredictionServicer(
    private val failuresBeforeSuccess: Int,
) : BidPredictionServiceGrpcKt.BidPredictionServiceCoroutineImplBase() {
    val attempts = AtomicInteger(0)

    override suspend fun calculateOptimalBid(request: CalculateOptimalBidRequest): CalculateOptimalBidResponse {
        val attempt = attempts.incrementAndGet()
        if (attempt <= failuresBeforeSuccess) {
            throw StatusException(Status.UNAVAILABLE.withDescription("attempt $attempt"))
        }
        return CalculateOptimalBidResponse
            .newBuilder()
            .also { it.failureBuilder.code = FailureCode.FAILURE_CODE_INVALID_REQUEST }
            .build()
    }

    override suspend fun getModelMetadata(request: GetModelMetadataRequest): GetModelMetadataResponse =
        error("이 test 는 GetModelMetadata 를 부르지 않는다")
}
