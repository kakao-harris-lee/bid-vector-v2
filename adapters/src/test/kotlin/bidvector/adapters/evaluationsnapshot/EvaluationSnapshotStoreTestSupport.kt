package bidvector.adapters.evaluationsnapshot

import bidvector.sharedkernel.AccountId
import bidvector.workflow.evaluation.EvaluationRequestKey
import bidvector.workflow.evaluation.EvaluationSnapshot
import bidvector.workflow.evaluation.EvaluationSnapshotWrite
import java.util.concurrent.atomic.AtomicLong
import javax.sql.DataSource

// 저장소 test 둘이 함께 쓰는 자리 — 요청 키 축이 자기 클래스로 갈리면서(500 줄 한도) 양쪽에 같은
// 본문이 서는 것을 막는다(중복 래칫은 한도를 올려 닫지 않는다). `dataSource()` 는 기반 클래스의
// `protected` 라 확장 함수가 부를 수 없다 — 그래서 **인자로** 받는다.

/**
 * 요청 키를 **그 test 가 신경 쓰지 않는** 자리의 쓰기 — 키마다 새 값이라 멱등 제약이 다른 축의
 * 단언을 삼키지 않는다. 키를 재는 자리는 키를 **직접** 든다.
 */
internal fun JdbcEvaluationSnapshotStore.storeFresh(
    account: AccountId,
    snapshot: EvaluationSnapshot,
): EvaluationSnapshotWrite = store(account, freshRequestKey(), snapshot)

/**
 * 꼴만 맞춘 요청 키 — 난수를 쓰지 않는다(실패가 실행마다 다른 값으로 재현된다). V32 의 CHECK 와
 * [EvaluationRequestKey] 의 정규식을 지나는 최소 꼴이고, 수를 세어 서로 다르게 만든다.
 */
internal fun freshRequestKey(): EvaluationRequestKey =
    EvaluationRequestKey("00000000-0000-4000-8000-" + requestKeys.incrementAndGet().toString().padStart(12, '0'))

internal fun snapshotRowCount(dataSource: DataSource): Int =
    dataSource.connection.use { connection ->
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT count(*) FROM evaluation_snapshot").use { rows ->
                rows.next()
                rows.getInt(1)
            }
        }
    }

/** 요청 키 순번 — 파일 밖에서 쓰지 않는다. 두 클래스가 한 수열을 보아 값이 겹치지 않는다. */
private val requestKeys = AtomicLong()
