package bidvector.adapters.ml

import bidvector.procurement.NoticeReader
import bidvector.procurement.OpeningResultReader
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
 * 공고·개찰은 **읽기 포트로 받는다**(계약 갱신 ⑤) — 쓰기 멤버가 없는 타입이라 이 경로가 그
 * 저장소에 쓸 **능력이 없다**(호출 꼴을 세지 않는다). 구현은 `adapters.persistence` 이고 이
 * 패키지는 그것을 참조할 수 없으므로(`MlAdapterDependencyTest` 의 경계) 그 둘만 조립 근이 넘긴다.
 *
 * 호출 정책은 승인된 [ML_CALL_POLICY] 하나다(deadline·재시도·회로) — 그 값의 처분은 16E 다.
 * 예측 **예산**은 그와 별도로 `OpportunityPolicyData.predictionBudget` 에서 오고 gateway 가 둘의
 * 최솟값으로 deadline 을 만든다.
 */
fun openMlShadow(
    address: String,
    dataSource: DataSource,
    notices: NoticeReader,
    openings: OpeningResultReader,
    clock: Clock,
): MlShadowHandle {
    require(address.isNotBlank()) { "shadow 서빙 주소는 빈 문자열일 수 없다" }
    val channel = ManagedChannelBuilder.forTarget(address).usePlaintext().build()
    val stage =
        PricePathStage(
            // **시계는 하나다**(r1 cr A-L3) — 넘겨받은 것을 어댑터 둘에도 넘긴다. 앞 판은 여기서
            // 벽시계를 새로 집어, 고정 시계를 주는 run(재현·backfill)에서 조회 축의 `asOf` 와
            // 어댑터 내부의 자격·deadline 시각이 갈렸다. 경계에서 `java.time.Clock` 으로 변환한다.
            samples = JdbcCompetitionSampleSource(dataSource, notices, openings, clock.asSystemClock()),
            prediction = GrpcBidPredictionGateway(channel, ML_CALL_POLICY, clock.asSystemClock()),
            clock = clock,
        )
    // 소요를 재는 시계는 **주입된 시계**다 — test 가 소요를 고정값으로 잴 수 있어야 한다.
    val store = JdbcMlShadowRecordStore(dataSource)
    val recording = ShadowRecordingMlAnalysis(stage, store, clock)
    // 손잡이가 저장소도 쥐는 이유는 계수 하나뿐이다(버린 쓰기 수 — `MlShadowHandle.counts` KDoc).
    return MlShadowHandle(recording, store, channel)
}

/**
 * workflow 시계를 어댑터가 요구하는 `java.time.Clock` 으로 **감싼다**(r1 cr A-L3) — 변환이지 새
 * 시간 원천이 아니다. `instant()` 만 쓰이므로 구역은 UTC 로 고정한다(어댑터 둘 다 `instant()`
 * 로만 읽는다 — 구역을 쓰는 자리가 없다).
 */
private fun Clock.asSystemClock(): SystemClock =
    object : SystemClock() {
        override fun instant() = now()

        override fun getZone() = java.time.ZoneOffset.UTC

        override fun withZone(zone: java.time.ZoneId?): SystemClock = this
    }
