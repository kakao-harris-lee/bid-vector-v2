package bidvector.adapters.ml

import bidvector.procurement.NoticeRepository
import bidvector.procurement.OpeningResultRepository
import bidvector.workflow.evaluation.PricePathStage
import bidvector.workflow.strategy.Clock
import io.grpc.ManagedChannelBuilder
import javax.sql.DataSource
import java.time.Clock as SystemClock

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
