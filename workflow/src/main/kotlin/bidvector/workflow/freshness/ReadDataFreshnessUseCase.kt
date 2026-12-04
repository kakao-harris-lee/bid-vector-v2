package bidvector.workflow.freshness

import bidvector.procurement.CollectionBranch
import bidvector.procurement.CollectionCoveragePort
import bidvector.procurement.RequiredSlots
import bidvector.workflow.evaluation.UnjudgedQualificationAxis
import bidvector.workflow.strategy.Clock
import java.time.Instant
import java.time.LocalDate

/**
 * 알림 평가 run 의 계정별 시각이 **없는 이유**(M17/17C D-7).
 *
 * 그 run 은 영속 행을 남기지 않는다 — 흔적은 `outbox` 행(전역 채널을 쥔 계정 하나)과 알림함
 * 행(통과한 후보가 있을 때만)뿐이고, 둘 다 「평가했다」가 아니라 「판정이 무언가를 만들었다」의
 * 흔적이다. 통과가 0 인 계정에서는 「평가하지 않았다」와 구별되지 않는다.
 *
 * **그래서 이 축은 지어내지 않고 사유로 낸다.** 「기록되지 않았다」와 「평가하지 않았다」가 같은
 * 값이 되면 화면이 없는 사실을 말한다. 원천을 실제로 만드는 것은 M17/17D 의 평가 스냅샷이고
 * (`OPEN-17C-EVALUATION-RUN-LEDGER`), 그때 이 축이 시각을 갖는다.
 *
 * **제안 목록의 계산 시각은 이 축이 아니다** — 그 목록은 조회가 곧 계산이라 시각이 이미
 * `GET /api/suggestions` 의 `X-Computed-At` 으로 나온다. 같은 사실을 두 자리에 두지 않는다.
 */
enum class NotificationEvaluationAbsence {
    RUN_LEDGER_ABSENT,
}

/**
 * 갈래 하나의 신선도 — 날짜·시각은 성공 행이 없으면 `null` 이고 그때 판정이 `NEVER_COLLECTED` 다.
 *
 * [notJudgedReason] 은 **판정하지 않은 갈래에만** 있다(수정 r1). 그 짝을 `init` 이 요구하므로
 * 「사유 없는 NOT_JUDGED」와 「판정했는데 사유가 붙은 줄」이 **값으로 서지 못한다** — 화면이
 * 사유를 물어볼 자리가 비거나, 반대로 판정을 받은 갈래가 사유를 들고 오는 일이 없다.
 */
data class BranchFreshness(
    val branch: CollectionBranch,
    val coveredThrough: LocalDate?,
    val lastRunAt: Instant?,
    val verdict: CollectionFreshnessVerdict,
    val notJudgedReason: FreshnessJudgementAbsence?,
) {
    init {
        require((verdict == CollectionFreshnessVerdict.NOT_JUDGED) == (notJudgedReason != null)) {
            "판정하지 않음과 사유는 함께 선다: $branch 의 판정 $verdict · 사유 $notJudgedReason"
        }
    }
}

/**
 * 신선도 표면 하나의 결과(M17/17C D-2).
 *
 * 계정 축이 **없다** — 갈래의 신선도도 지원 범위도 계정마다 다르지 않다. 계정별로 다른 값이
 * 섞이면 그것이 곧 누출이므로, 두 계정의 응답이 같다는 것을 HTTP 층 test 가 단언한다.
 */
data class DataFreshness(
    /** [CollectionBranch] 의 선언 순서 그대로다(정렬하지 않는다 — 화면 순서가 조립의 판단이 되지 않게). */
    val branches: List<BranchFreshness>,
    val notificationEvaluationAbsence: NotificationEvaluationAbsence,
    val supportedScope: SupportedScopePolicyData,
    val judgedQualificationAxes: List<JudgedQualificationAxis>,
    val unjudgedQualificationAxes: List<UnjudgedQualificationAxis>,
)

/**
 * 신선도 읽기(M17/17C) — 쓰기가 0 이다.
 *
 * 문턱·지원 범위는 **해소된 값으로 받는다**(선례 D-6A2b-23 · `reports/evidence/m6/6a2b/scope.md` —
 * 정책 해소는 조립에서 한 번이고 같은 인스턴스를 공유한다). 여기서
 * `resolve(LocalDate.now())` 를 다시 부르면 같은 기동 안에서 자정을 넘길 때 다른 정책 인스턴스를
 * 쥘 여지가 생긴다.
 *
 * 갈래 전수를 돈다 — [CollectionBranch] 에 값이 늘면 이 목록도 함께 는다(열거에서 파생하므로
 * 한쪽만 늘어나는 자리가 없다).
 */
class ReadDataFreshnessUseCase(
    private val coverage: CollectionCoveragePort,
    private val clock: Clock,
    private val freshnessPolicy: CollectionFreshnessPolicyData,
    private val supportedScope: SupportedScopePolicyData,
) {
    fun read(): DataFreshness {
        val today = LocalDate.ofInstant(clock.now(), COLLECTION_FRESHNESS_ZONE)
        // 덮임의 바는 **지원 업종 수**다(수정 r1 · kimi HIGH ⅰ) — 한 업종만 성공한 날을 덮였다고
        // 세면 화면이 반쪽 수집을 「최신」이라 말한다. 수를 여기서 다시 적지 않고 정책에서 받는다.
        val required = RequiredSlots(supportedScope.businessDivisions.size)
        return DataFreshness(
            branches = CollectionBranch.entries.map { branch -> freshnessOf(branch, today, required) },
            notificationEvaluationAbsence = NotificationEvaluationAbsence.RUN_LEDGER_ABSENT,
            supportedScope = supportedScope,
            judgedQualificationAxes = JudgedQualificationAxis.entries,
            unjudgedQualificationAxes = UnjudgedQualificationAxis.entries,
        )
    }

    private fun freshnessOf(
        branch: CollectionBranch,
        today: LocalDate,
        required: RequiredSlots,
    ): BranchFreshness {
        val read = coverage.coverageOf(branch, required)
        val rule = freshnessPolicy.ruleFor(branch)
        return BranchFreshness(
            branch = branch,
            coveredThrough = read?.coveredThrough,
            lastRunAt = read?.lastRunAt,
            verdict = collectionFreshnessOf(read?.coveredThrough, today, rule),
            notJudgedReason = (rule as? BranchFreshnessRule.NotJudged)?.reason,
        )
    }
}
