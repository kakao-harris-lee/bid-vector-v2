package bidvector.adapters.ml

import contract.bidvector.ml.v1.BidPredictionServiceGrpcKt
import contract.bidvector.ml.v1.CalculateOptimalBidRequest
import contract.bidvector.ml.v1.CalculateOptimalBidResponse
import contract.bidvector.ml.v1.FailureCode
import contract.bidvector.ml.v1.GetModelMetadataRequest
import contract.bidvector.ml.v1.GetModelMetadataResponse
import io.grpc.Status
import io.grpc.StatusException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicInteger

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
