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
 * 한 run 이 지울 수 있는 계정 수의 **상한**(M17/17E 수정 라운드 1 — verifier r1 F-2 에 대한 제동).
 *
 * **왜 제동이 필요한가.** V33 은 앱 역할에 `closed_at` UPDATE 를 **모든 행**에 열었고, 행 조건은
 * 앱 SQL 에만 있다. 그래서 출하 프로세스를 손에 넣은 쪽은 전 계정을 닫을 수 있고, 창이 지나면
 * 그 닫힘이 **되돌릴 수 없는 파기**가 된다. 닫는 것을 DB 층에서 막는 길은 이 slice 에 없다
 * (`OPEN-17E-SESSION-ROW-FORGERY` 와 같은 축이다) — 그래서 **지우는 쪽**에 제동을 둔다.
 *
 * 넘으면 **한 행도 지우지 않는다**(부분 파기 금지). 운영자가 수를 확인한 뒤 그 run 에 한해
 * `bidvector.purge.max-accounts` 로 올린다 — 조용한 기본 우회가 없다는 것이 이 값의 요점이다.
 *
 * **테스트 단계 값**이다. 실제 탈퇴가 하루 다섯을 넘는 단계가 오면 그때 정책 데이터로 옮긴다.
 */
const val ACCOUNT_PURGE_MAX_PER_RUN: Int = 5

/**
 * 계정 하나의 파기 트랜잭션이 잠금을 기다리는 **상한**.
 *
 * 없으면 대상 행을 쥔 트랜잭션 하나가 **첫 계정에서** run 을 멈춰 세운다 — 그동안 래퍼는
 * 프로젝트·상태 디렉터리 잠금을 쥐고 있으므로 수집·백업·반입까지 함께 밀린다(Codex r1 high).
 * 상한을 두면 그 계정만 `55P03` 으로 접히고(롤백) 다음 계정으로 간다.
 *
 * 값은 V33 의 마이그레이션 상한과 같다 — 같은 표를 상대로 「사람이 보는 사이」가 아니라 「다른
 * 트랜잭션이 끝나는 사이」를 기다리는 자리라 초 단위면 족하다.
 */
val ACCOUNT_PURGE_LOCK_WAIT: Duration = Duration.ofSeconds(5)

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

    /**
     * 실패의 **분류 코드만** 싣는다 — SQLSTATE 다(권한 `42501` · 트리거 `P0001` · 잠금 `55P03`
     * 처럼 처방이 갈리는 값이다). 드라이버 메시지에는 **행 값이 실릴 수 있어** 담지 않는다
     * (code-review r1 — 앞 판은 메시지를 담고도 아무도 읽지 않았다. 읽히지 않는 값이 누출
     * 대기 상태로 앉아 있던 자리다).
     */
    data class Failed(
        val sqlState: String,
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
    /** SQLSTATE → 그 코드로 실패한 계정 수. 식별자는 싣지 않는다(코드가 처방을 가른다). */
    val failedCauses: Map<String, Int>,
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

    /**
     * 창이 지난 대상이 [ACCOUNT_PURGE_MAX_PER_RUN] 을 넘었다 — **한 행도 지우지 않는다**.
     *
     * 부분 파기로 접지 않는 것이 요점이다: 「상한까지만 지운다」면 공격자는 며칠에 걸쳐 같은
     * 결과를 얻고, 그동안 보고는 매일 정상으로 보인다. 아무것도 지우지 않고 **울어야** 사람이
     * 본다.
     */
    data class RefusedTooMany(
        val targets: Int,
        val limit: Int,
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
 *
 * **대상 수에 제동이 있다**([ACCOUNT_PURGE_MAX_PER_RUN]) — 닫는 능력이 출하 프로세스에 있다는
 * 사실이 그 제동의 사유다.
 */
class PurgeClosedAccounts(
    private val store: AccountErasureStorePort,
    private val clock: Clock,
    /**
     * 조립을 지난 **그 한 벌**이다 — 러너가 시작 줄에 싣고 배선 test 가 같은 자리를 읽는다.
     * 값을 읽을 수 없으면 「정책 값 한 벌」은 산문으로만 남고, r1 의 배선 test 가 실제로 그랬다
     * (제목은 창을 말하는데 단언은 창을 보지 않았다 — vr F-9).
     */
    val window: Duration,
    val maxPerRun: Int,
) {
    fun run(): AccountPurgeOutcome {
        val cutoff = clock.now().minus(window)
        return when (val order = deletionOrderOf(store.erasureTargets(), store.dependencies())) {
            is DeletionOrder.Cyclic -> {
                AccountPurgeOutcome.CyclicDependencies(order.tables)
            }

            is DeletionOrder.Ordered -> {
                braked(cutoff, order.tables)
            }
        }
    }

    /**
     * **대상을 먼저 세고 나서 지운다** — 제동이 삭제 **앞**에 서야 「한 행도 지우지 않았다」가
     * 참이 된다. 세는 질의와 지우는 반복이 한 자리에 있는 것이 그 순서의 보장이다.
     */
    private fun braked(
        cutoff: Instant,
        order: List<String>,
    ): AccountPurgeOutcome {
        val targets = store.closedBefore(cutoff)
        return if (targets.size > maxPerRun) {
            AccountPurgeOutcome.RefusedTooMany(targets.size, maxPerRun)
        } else {
            AccountPurgeOutcome.Completed(erased(cutoff, order, targets))
        }
    }

    private fun erased(
        cutoff: Instant,
        order: List<String>,
        targets: List<AccountId>,
    ): AccountPurgeReport {
        val purged = mutableListOf<AccountId>()
        val failed = mutableListOf<AccountId>()
        val causes = mutableMapOf<String, Int>()
        val tallies = order.associateWith { 0 }.toMutableMap()
        targets.forEach { account ->
            when (val outcome = store.erase(account, order)) {
                is AccountErasure.Erased -> {
                    purged += account
                    outcome.tallies.forEach { (table, rows) -> tallies[table] = (tallies[table] ?: 0) + rows }
                }

                is AccountErasure.Failed -> {
                    failed += account
                    causes[outcome.sqlState] = (causes[outcome.sqlState] ?: 0) + 1
                }
            }
        }
        return AccountPurgeReport(cutoff, order, purged.toList(), failed.toList(), causes.toMap(), tallies.toMap())
    }
}
