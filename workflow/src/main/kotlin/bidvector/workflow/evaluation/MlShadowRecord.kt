package bidvector.workflow.evaluation

import bidvector.procurement.NoticeId
import bidvector.sharedkernel.AccountId
import bidvector.workflow.event.CorrelationId
import java.time.Duration

/**
 * shadow 기록 하나가 속한 run(M16/16C D-16C-4) — 평가 커밋은 일회 러너라 **shadow 인스턴스 하나의
 * 수명 == run 하나**이고, 그 인스턴스가 기동 시점에 이 값을 만든다. 「어느 run 이 이 행을 적었는가」가
 * 16F 의 앞방향 검증에서 행을 묶는 축이다.
 *
 * `CorrelationId`(후보 하나의 trace 축)와 **다른 축**이다 — 그쪽은 run 안에서 후보마다 새로 만들어진다.
 */
data class MlShadowRunId(
    val value: String,
) {
    init {
        require(value.isNotBlank()) { "MlShadowRunId 는 빈 문자열일 수 없다" }
    }
}

/**
 * shadow 가 적는 한 행(M16/16C D-16C-4) — 후보 하나에 한 행이다.
 *
 * [outcome] 은 **[PricePathOutcome] 그대로**다. 결말 어휘를 기록 쪽에 한 벌 더 두지 않는다
 * (중복 금지): 두 벌이면 가지가 늘 때 한쪽만 늘고, 그 사각은 「새 결말이 기록에서 다른 결말로
 * 적힌다」는 조용한 거짓이 된다. 열 매핑(닫힌 어휘 문자열)은 어댑터가 소진 `when` 으로 지며,
 * 가지가 늘면 **그 `when` 이 컴파일되지 않는다**.
 *
 * **계정이 칸이다**(계약 갱신 ①). 가격 경로는 계정과 무관하므로 계정 K 개가 같은 공고를 평가하면
 * 같은 요청이 K 번 나가고 행도 K 개다 — 그 중복을 지우는 술어를 새로 만들지 않고(읽는 쪽이 공고로
 * 접는다) 왜 중복인지를 칸이 설명한다.
 */
data class MlShadowRecord(
    val runId: MlShadowRunId,
    val account: AccountId,
    val noticeId: NoticeId,
    val correlationId: CorrelationId,
    val outcome: PricePathOutcome,
    val elapsed: Duration,
)

/**
 * shadow 기록 port(M16/16C D-16C-4) — **[Unit] 을 낸다.**
 *
 * 그것이 설계 검토 우회 ⓐ 의 구조적 차단이다: 기록이 값을 돌려주지 않으므로 기록 결과가 판정으로
 * 흐를 수 없다. 쓰기 실패도 이 자리에서 값으로 올라오지 않는다 — 호출자(shadow 래퍼)가 예외를
 * 접어 계수로 옮긴다(D-16C-5 「기록 쓰기 실패도 판정을 막지 않는다 — 다만 조용히 사라지지 않게」).
 */
fun interface MlShadowRecordPort {
    fun record(record: MlShadowRecord)
}
