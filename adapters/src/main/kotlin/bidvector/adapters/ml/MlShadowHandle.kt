package bidvector.adapters.ml

import bidvector.workflow.evaluation.MlAnalysisPort
import io.grpc.ManagedChannel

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
    private val store: JdbcMlShadowRecordStore,
    private val channel: ManagedChannel,
) : AutoCloseable {
    /**
     * 판정 경로에 꽂히는 포트 — **구현 타입을 드러내지 않는다**(위 KDoc). 같은 객체를 두 필드로
     * 들지 않고 접근자로 낸다: 두 필드면 「분석기와 계수가 다른 객체일 수 있다」가 표현 가능해진다.
     */
    val analysis: MlAnalysisPort get() = recording

    /**
     * run 의 끝 줄이 읽는 스냅숏(D-16C-5) — 값이라 밖에서 계수를 고칠 수 없다.
     *
     * **두 출처를 여기서 합친다**(r2 vr R2-F4 · cr A2-L1): 결말·실패 계수는 래퍼가 알고, `DO
     * NOTHING` 이 버린 쓰기의 수는 **저장소만** 안다. 그 수를 기록 port 의 반환으로 올리지 않는
     * 이유는 우회 ⓐ 다 — `Unit` 반환이 「기록 결과가 판정으로 흐를 자리가 타입에 없다」를 진다.
     * 합치는 자리를 손잡이로 둔 덕에 그 성질이 그대로 남고, 끝 줄은 한 값만 읽는다.
     */
    fun counts(): MlShadowCounts = recording.counts().copy(recordDuplicate = store.droppedDuplicates())

    override fun close() {
        channel.shutdownNow()
    }
}
