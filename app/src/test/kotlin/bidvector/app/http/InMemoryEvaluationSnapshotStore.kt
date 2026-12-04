package bidvector.app.http

import bidvector.procurement.NoticeId
import bidvector.sharedkernel.AccountId
import bidvector.workflow.evaluation.EvaluationSnapshot
import bidvector.workflow.evaluation.EvaluationSnapshotStorePort
import bidvector.workflow.evaluation.EvaluationSnapshotWrite

/**
 * HTTP test 조립의 얼린 평가 이중체(M17/17D ①) — **멱등 키와 계정 격리를 실제로 진다.**
 *
 * 늘 `Stored` 를 내는 이중체로 두면 표면의 `RECORDED` / `NOT_RECORDED` 갈래를 가를 수 없고,
 * 「남의 계정이 얼린 평가는 보이지 않는다」도 HTTP 층에서 미측정으로 남는다. 키는 V32 의 멱등
 * 제약과 같은 축이다(계정 · correlation ID) — 실 DB 의 `ON CONFLICT` 는 `adapters` 쪽 test 가
 * 따로 잰다.
 *
 * [failing] 이면 적재 실패를 흉내 낸다 — 표면이 `NOT_RECORDED` + `SNAPSHOT_WRITE_FAILED` 를
 * 내면서도 **평가 응답은 그대로 내는지** 재는 자리다(그 갈래는 실 DB 에서 만들기 어렵다).
 */
class InMemoryEvaluationSnapshotStore(
    private val failing: Boolean = false,
) : EvaluationSnapshotStorePort {
    private val rows = mutableListOf<Pair<AccountId, EvaluationSnapshot>>()

    override fun store(
        account: AccountId,
        snapshot: EvaluationSnapshot,
    ): EvaluationSnapshotWrite {
        // 멱등 키는 **(계정, 상관 ID)** 다 — 전역이 아니다(계약 R-2). 전역으로 두면 한 계정이
        // 남의 상관 ID 를 선점해 그 계정의 적재를 막는 통로가 된다.
        val duplicate = rows.any { it.first == account && it.second.correlationId == snapshot.correlationId }
        return when {
            failing -> {
                EvaluationSnapshotWrite.Failed
            }

            duplicate -> {
                EvaluationSnapshotWrite.AlreadyStored
            }

            else -> {
                rows += account to snapshot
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
    }

    /**
     * 이 문맥에 적힌 **한 행** — HTTP 축은 세션의 계정 id 를 모르므로 주체로 찾지 않는다(계정 술어는
     * 실 PostgreSQL 쪽이 잰다). 행이 하나가 아니면 그 자리에서 터진다: 「없는데 초록」과 「둘인데
     * 하나를 읽음」을 둘 다 막는다.
     */
    fun onlyStored(): EvaluationSnapshot = rows.map { it.second }.single()

    override fun latest(
        account: AccountId,
        notice: NoticeId,
    ): EvaluationSnapshot? =
        rows
            .filter { it.first == account && it.second.notice == notice }
            .maxByOrNull { it.second.evaluatedAt }
            ?.second
}
