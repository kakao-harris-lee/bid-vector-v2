package bidvector.workflow.retention

import bidvector.sharedkernel.AccountId
import bidvector.workflow.strategy.Clock
import java.time.Duration
import java.time.Instant

/**
 * 닫기 → 파기 사이의 창(D-17E-15) — **하루**다.
 *
 * 이 값이 하는 일은 둘이다: ⓐ 오조작·탈취로 닫힌 계정을 운영자가 알아차릴 최소 시간 ⓑ 그
 * 사이 그 계정의 행은 DB 에 있고 그날의 덤프에 실린다(알려진 제한 — 「유예」가 아니라 레인
 * 지연이다). **개인정보처리방침과 17L 보관 기간이 같은 값으로 말해야 한다**
 * (`OPEN-17E-RETENTION-PROSE-PARITY`).
 *
 * 값이 여기 한 자리에 있는 이유는 조립 안에 정책 값이 두 벌 있으면 로그가 말하는 창과 실제
 * cutoff 가 갈릴 수 있기 때문이다(보존 러너가 같은 사유로 값을 한 벌로 줄였다).
 */
val ACCOUNT_PURGE_WINDOW: Duration = Duration.ofDays(1)

/**
 * 한 계정을 지운 결과 — 실패를 **값으로** 낸다(business control flow 에 예외를 쓰지 않는다).
 *
 * 실패가 run 을 멈추지 않는 것이 이 축의 핵심이다: 한 계정의 파기가 터져도 그 계정만 롤백되고
 * 다음 계정으로 간다. 멈추면 **부분 파기가 영속**되는 쪽이 아니라 「오늘은 아무도 안 지워졌다」가
 * 조용히 쌓인다(우회 ⑥).
 */
sealed interface AccountErasure {
    data class Erased(
        val tallies: Map<String, Int>,
    ) : AccountErasure

    data class Failed(
        val reason: String,
    ) : AccountErasure
}

/**
 * 파기 레인의 저장 경계 — **소유자 연결 위에서만** 구현이 선다(출하 조립에는 빈으로 없다).
 */
interface AccountErasureStorePort {
    /** 분류가 「지운다」로 표시한 표 전수. 순서는 이 집합에서 **도출**한다(손 순서 금지). */
    fun erasureTargets(): List<String>

    /** 저장소가 보고하는 FK 간선 전수. */
    fun dependencies(): Set<TableDependency>

    /** [cutoff] 보다 먼저 닫힌 계정 — 창이 지나지 않은 계정은 이 run 의 대상이 아니다. */
    fun closedBefore(cutoff: Instant): List<AccountId>

    /**
     * 계정 하나를 **한 트랜잭션에서** 지운다([order] 순서대로). 중간에 터지면 그 계정의 모든
     * 삭제가 함께 롤백된다 — 반쯤 지워진 계정이 커밋되지 않는다.
     */
    fun erase(
        account: AccountId,
        order: List<String>,
    ): AccountErasure
}

/**
 * 한 run 의 보고 — 운영자가 로그 한 줄에서 「몇 계정이 사라졌고 무엇이 남았나」를 읽는다.
 *
 * [failed] 를 [purged] 와 접지 않는다: 둘의 처방이 다르다(하나는 정상, 하나는 원인을 봐야
 * 한다). [tallies] 는 표별 삭제 행 수이고, 0 행인 표도 **키로 남는다** — 「그 표가 분류에
 * 있었고 이 run 이 실제로 쳤다」와 「분류를 빠뜨렸다」가 보고에서 구별되어야 한다.
 */
data class AccountPurgeReport(
    val cutoff: Instant,
    val deletionOrder: List<String>,
    val purged: List<AccountId>,
    val failed: List<AccountId>,
    val tallies: Map<String, Int>,
)

sealed interface AccountPurgeOutcome {
    data class Completed(
        val report: AccountPurgeReport,
    ) : AccountPurgeOutcome

    /** FK 간선에 순환이 있어 자식 → 부모 순서가 없다 — **아무것도 지우지 않는다**. */
    data class CyclicDependencies(
        val tables: Set<String>,
    ) : AccountPurgeOutcome
}

/**
 * 탈퇴한 계정의 행을 지우는 use case(M17/17E, D-17E-1 의 ②).
 *
 * **닫기와 지우기가 다른 프로세스인 이유**는 능력이다 — 닫기는 요청 경로(앱 역할)가 하고,
 * 지우기는 표 소유자만 할 수 있다(V33 의 트리거와 GRANT). 출하 프로세스에 파기 능력을 두면
 * 그 능력은 요청 하나의 결함 거리 안에 있다.
 *
 * **순서는 FK 간선에서 도출한다** — 보존 레인과 **같은 함수**([deletionOrderOf])를 쓴다. 손
 * 순서를 두면 새 FK 가 생길 때 조용히 틀리고, 그 틀림은 「부모를 먼저 지워 FK 위반으로 멈춤」
 * 이라 부분 파기로 보인다.
 *
 * **계정 하나가 한 트랜잭션**이다(R-4). 전체를 한 트랜잭션에 묶으면 한 계정의 실패가 그날
 * 파기된 모두를 되돌리고, 묶지 않으면 반쯤 지워진 계정이 커밋된다.
 */
class PurgeClosedAccounts(
    private val store: AccountErasureStorePort,
    private val clock: Clock,
    private val window: Duration,
) {
    fun run(): AccountPurgeOutcome {
        val cutoff = clock.now().minus(window)
        return when (val order = deletionOrderOf(store.erasureTargets(), store.dependencies())) {
            is DeletionOrder.Cyclic -> {
                AccountPurgeOutcome.CyclicDependencies(order.tables)
            }

            is DeletionOrder.Ordered -> {
                AccountPurgeOutcome.Completed(erased(cutoff, order.tables))
            }
        }
    }

    private fun erased(
        cutoff: Instant,
        order: List<String>,
    ): AccountPurgeReport {
        val purged = mutableListOf<AccountId>()
        val failed = mutableListOf<AccountId>()
        val tallies = order.associateWith { 0 }.toMutableMap()
        store.closedBefore(cutoff).forEach { account ->
            when (val outcome = store.erase(account, order)) {
                is AccountErasure.Erased -> {
                    purged += account
                    outcome.tallies.forEach { (table, rows) -> tallies[table] = (tallies[table] ?: 0) + rows }
                }

                is AccountErasure.Failed -> {
                    failed += account
                }
            }
        }
        return AccountPurgeReport(cutoff, order, purged.toList(), failed.toList(), tallies.toMap())
    }
}
