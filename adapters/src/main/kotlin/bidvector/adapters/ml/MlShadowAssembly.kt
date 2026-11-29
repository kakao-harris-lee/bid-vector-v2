package bidvector.adapters.ml

import bidvector.procurement.NoticeRepository
import bidvector.procurement.OpeningResultRepository
import bidvector.workflow.evaluation.MlAnalysisPort
import bidvector.workflow.evaluation.PricePathStage
import bidvector.workflow.strategy.Clock
import io.grpc.ManagedChannel
import io.grpc.ManagedChannelBuilder
import javax.sql.DataSource
import java.time.Clock as SystemClock

/**
 * shadow 한 벌의 손잡이(M16/16C) — 조립 근(app)이 쥐는 **유일한 표면**이다.
 *
 * ## 왜 손잡이인가
 *
 * app 이 채널·gateway·표본 어댑터·기록 저장소를 각각 쥐면 두 가지가 따라온다. ① `io.grpc` 가
 * app 모듈의 컴파일 의존이 되고(그 모듈은 지금 gRPC 를 모른다 — 넓히면 전송 표면 등재와 의존
 * 허용 목록이 함께 움직인다) ② app 이 참조하는 `adapters.ml` 타입이 다섯으로 늘어 의존 게이트의
 * 허용 쌍이 그만큼 열린다. 손잡이 하나로 좁히면 **셋**(이 타입 · 아래 팩토리 · [MlShadowCounts])
 * 이고 `io.grpc` 는 이 모듈에 남는다.
 *
 * ## 분석기를 포트 타입으로 낸다
 *
 * [analysis] 의 타입은 [MlAnalysisPort] 다 — 구현 타입([ShadowRecordingMlAnalysis])은 이 모듈의
 * `internal` 이라 app 이 **이름을 적을 수 없다**. 그래서 app 이 참조할 수 있는 `MlAnalysisPort`
 * 구현 집합은 shadow 가 켜져도 **지금과 같다**(의존 게이트의 「꺼짐의 집합」이 문면 그대로 남는다,
 * D-16C-3). 안쪽이 자리지킴으로 고정이라는 성질은 그 구현이 진다(우회 ⓑ).
 *
 * [close] 는 채널을 닫는다 — 일회 러너가 끝나고도 채널 스레드가 남으면 프로세스가 매달린다.
 */
class MlShadowHandle internal constructor(
    private val recording: ShadowRecordingMlAnalysis,
    private val channel: ManagedChannel,
) : AutoCloseable {
    /**
     * 판정 경로에 꽂히는 포트 — **구현 타입을 드러내지 않는다**(위 KDoc). 같은 객체를 두 필드로
     * 들지 않고 접근자로 낸다: 두 필드면 「분석기와 계수가 다른 객체일 수 있다」가 표현 가능해진다.
     */
    val analysis: MlAnalysisPort get() = recording

    /** run 의 끝 줄이 읽는 스냅숏(D-16C-5) — 값이라 밖에서 계수를 고칠 수 없다. */
    fun counts(): MlShadowCounts = recording.counts()

    override fun close() {
        channel.shutdownNow()
    }
}

/**
 * shadow 한 벌을 연다(M16/16C D-16C-3) — 평문 채널 하나, 예측 gateway 하나, 표본 어댑터 하나,
 * 기록 저장소 하나, 그리고 그것을 감싼 래퍼 하나.
 *
 * **gateway 인스턴스가 하나인 것이 D-16C-5 의 절반이다** — 회로 차단기가 그 인스턴스에 붙으므로
 * 서빙이 죽어 회로가 열리면 그 run 의 나머지 후보는 호출 없이 미가용으로 적힌다(run 단위 상한을
 * 따로 두지 않는 이유).
 *
 * 공고·개찰 저장소는 **포트로 받는다** — 그 구현은 `adapters.persistence` 이고 이 패키지는 그것을
 * 참조할 수 없다(`MlAdapterDependencyTest` 의 경계, `JdbcCompetitionSampleSource` 가 같은 사유를
 * 적는다). 그래서 그 둘만 조립 근이 넘긴다.
 *
 * 호출 정책은 승인된 [ML_CALL_POLICY] 하나다(deadline·재시도·회로) — 그 값의 처분은 16E 다.
 * 예측 **예산**은 그와 별도로 `OpportunityPolicyData.predictionBudget` 에서 오고 gateway 가 둘의
 * 최솟값으로 deadline 을 만든다.
 */
fun openMlShadow(
    address: String,
    dataSource: DataSource,
    notices: NoticeRepository,
    openings: OpeningResultRepository,
    clock: Clock,
): MlShadowHandle {
    require(address.isNotBlank()) { "shadow 서빙 주소는 빈 문자열일 수 없다" }
    val channel = ManagedChannelBuilder.forTarget(address).usePlaintext().build()
    val stage =
        PricePathStage(
            samples = JdbcCompetitionSampleSource(dataSource, notices, openings, SystemClock.systemUTC()),
            prediction = GrpcBidPredictionGateway(channel, ML_CALL_POLICY, SystemClock.systemUTC()),
            clock = clock,
        )
    // 소요를 재는 시계는 **주입된 시계**다 — test 가 소요를 고정값으로 잴 수 있어야 한다.
    val recording = ShadowRecordingMlAnalysis(stage, JdbcMlShadowRecordStore(dataSource), clock)
    return MlShadowHandle(recording, channel)
}
