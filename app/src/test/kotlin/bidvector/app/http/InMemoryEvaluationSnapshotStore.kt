package bidvector.app.http

import bidvector.procurement.NoticeId
import bidvector.sharedkernel.AccountId
import bidvector.workflow.evaluation.EvaluationRequestKey
import bidvector.workflow.evaluation.EvaluationSnapshot
import bidvector.workflow.evaluation.EvaluationSnapshotStorePort
import bidvector.workflow.evaluation.EvaluationSnapshotWrite
import bidvector.workflow.event.CorrelationId

/**
 * HTTP test 조립의 얼린 평가 이중체(M17/17D ①) — **멱등 키와 계정 격리를 실제로 진다.**
 *
 * 늘 `Stored` 를 내는 이중체로 두면 표면의 `RECORDED` / `NOT_RECORDED` 갈래를 가를 수 없고,
 * 「남의 계정이 얼린 평가는 보이지 않는다」도 HTTP 층에서 미측정으로 남는다. 키는 V32 의 멱등
 * 제약과 같은 축이다(**계정 · 요청 키**, codex r3 R3) — 실 DB 의 `ON CONFLICT` 는 `adapters` 쪽
 * test 가 따로 잰다.
 *
 * [failing] 이면 적재 실패를 흉내 낸다 — 표면이 `NOT_RECORDED` + `SNAPSHOT_WRITE_FAILED` 를
 * 내면서도 **평가 응답은 그대로 내는지** 재는 자리다(그 갈래는 실 DB 에서 만들기 어렵다).
 */
class InMemoryEvaluationSnapshotStore(
    private val failing: Boolean = false,
) : EvaluationSnapshotStorePort {
    private val rows = mutableListOf<Triple<AccountId, EvaluationRequestKey?, EvaluationSnapshot>>()
    private var raceCorrelationId: CorrelationId? = null

    /**
     * **되읽기와 쓰기 **사이**에 남의 행이 도착하는 순간**(verifier r4-F3). 그 자리는 같은 키의
     * 동시 요청 둘에서만 생긴다 — 직렬 재시도는 쓰기 **전**의 되읽기에서 갈리므로 컨트롤러의
     * 수렴 경로를 한 번도 지나지 않는다. 실 DB 에서도 타이밍으로 만들기 어려워 이중체가 든다
     * (DB 쪽 동시성은 `JdbcEvaluationSnapshotRequestKeyTest` 가 따로 잰다).
     *
     * 도착한 행은 이 요청의 평가와 **상관 ID 만 다르다** — 그것이 「적힌 행으로 수렴했는가」의
     * 증인이고, 다른 칸까지 흉내 낼 필요가 없다.
     */
    fun arriveDuringNextWrite(correlationId: CorrelationId) {
        raceCorrelationId = correlationId
    }

    override fun store(
        account: AccountId,
        requestKey: EvaluationRequestKey?,
        snapshot: EvaluationSnapshot,
    ): EvaluationSnapshotWrite {
        // 멱등 키는 **(계정, 요청 키)** 다 — 전역이 아니다(계약 R-2 의 사유 그대로: 전역이면 한
        // 계정이 남의 키를 선점해 그 계정의 적재를 막는 통로가 된다).
        // **키가 없으면 중복이 아니다**(H4) — 실 DB 의 유일 제약은 PostgreSQL 기본 `NULLS DISTINCT`
        // 라 NULL 여럿을 서로 다른 행으로 본다. 이중체가 `null == null` 로 접으면 그 요청의 둘째
        // 적재가 여기서만 `AlreadyStored` 가 되어, HTTP 층 test 가 실 DB 와 반대를 잰다.
        val duplicate = requestKey != null && rows.any { it.first == account && it.second == requestKey }
        val arriving = raceCorrelationId
        return when {
            failing -> {
                EvaluationSnapshotWrite.Failed
            }

            arriving != null && !duplicate -> {
                raceCorrelationId = null
                rows += Triple(account, requestKey, snapshot.copy(correlationId = arriving))
                EvaluationSnapshotWrite.AlreadyStored
            }

            duplicate -> {
                EvaluationSnapshotWrite.AlreadyStored
            }

            else -> {
                rows += Triple(account, requestKey, snapshot)
                EvaluationSnapshotWrite.Stored
            }
        }
    }

    /**
     * 같은 Spring 문맥을 쓰는 다른 test class 와 이 이중체를 공유한다 — 앞 class 가 남긴 행이
     * 「평가 전에는 없다」를 거짓으로 만들므로 각 test 가 자기 자리에서 비운다.
     */
    fun clear() {
        rows.clear()
        raceCorrelationId = null
    }

    /**
     * 이 문맥에 적힌 **한 행** — HTTP 축은 세션의 계정 id 를 모르므로 주체로 찾지 않는다(계정 술어는
     * 실 PostgreSQL 쪽이 잰다). 행이 하나가 아니면 그 자리에서 터진다: 「없는데 초록」과 「둘인데
     * 하나를 읽음」을 둘 다 막는다.
     */
    fun onlyStored(): EvaluationSnapshot = rows.map { it.third }.single()

    /** 적힌 행 수 — 「재시도가 행을 늘리지 않았다」를 HTTP 층에서도 센다(codex r3 R3). */
    fun storedCount(): Int = rows.size

    /**
     * 적힌 **요청 키들** — 「서버가 키를 지어내지 않는다」를 재는 자리다(verifier r5-F1). 응답만
     * 보면 지어낸 무작위 키도 「행 둘 · 상관 ID 다름」을 만족하므로, 추가 전용 장부에 **아무 요청도
     * 보낸 적 없는 값**이 적히는 회귀가 조용히 들어온다.
     */
    fun storedRequestKeys(): List<EvaluationRequestKey?> = rows.map { it.second }

    override fun byRequestKey(
        account: AccountId,
        requestKey: EvaluationRequestKey,
    ): EvaluationSnapshot? = rows.firstOrNull { it.first == account && it.second == requestKey }?.third

    override fun latest(
        account: AccountId,
        notice: NoticeId,
    ): EvaluationSnapshot? =
        rows
            .filter { it.first == account && it.third.notice == notice }
            .maxByOrNull { it.third.evaluatedAt }
            ?.third
}
