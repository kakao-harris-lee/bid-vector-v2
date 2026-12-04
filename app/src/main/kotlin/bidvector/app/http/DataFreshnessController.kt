package bidvector.app.http

import bidvector.workflow.freshness.BranchFreshness
import bidvector.workflow.freshness.DataFreshness
import bidvector.workflow.freshness.ReadDataFreshnessUseCase
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 신선도 표면(M17/17C · 리뷰 §6.2 B · §7.4) — 읽기 하나뿐이고 질의 매개변수가 없다.
 *
 * 받는 것은 use case 하나다([OnboardingChecklistController] 와 같은 자리) — 이 컨트롤러는
 * 수집 기록 port 도 정책도 이름조차 부르지 않으므로 HTTP 층에서 판정 입력을 바꿔 끼울 자리가 없다.
 *
 * 계정 없는 인증(자격 헤더 경로)은 401 이고 사유를 나누지 않는다(선례 D-6A1-6 ·
 * `reports/evidence/m6/6a1/scope.md`).
 */
@RestController
@RequestMapping(AccountScopedRoutes.DATA_FRESHNESS)
class DataFreshnessController(
    private val freshness: ReadDataFreshnessUseCase,
) {
    @GetMapping
    fun read(request: HttpServletRequest): ResponseEntity<Any> {
        request.authenticatedAccount() ?: return unauthenticated(request)
        return ResponseEntity.ok(DataFreshnessResponse.from(freshness.read()))
    }
}

/**
 * 신선도 응답(M17/17C D-2) — 평탄 계약(선례 D-6A1-38 · `reports/evidence/m6/6a3f3/scope.md` 가 그
 * 게이트의 경계를 적는다) 아래 **깊이 1 object 배열 하나**(갈래)와
 * 나머지는 스칼라·스칼라 배열이다.
 *
 * **지원 범위를 중첩 object 로 묶지 않는다.** 세 축은 서로 짝이 아니라 독립 집합이라 자리로 묶을
 * 이유가 없고(선례 D-7C4C-1 이 짝을 자리로 묶는 것을 금한 반대 축이다), 묶으면 계약의 깊이가
 * 한 겹 는다.
 *
 * **알림 평가 축은 사유 하나로 낸다**(D-7). 「있는가」 boolean 과 사유를 함께 싣는 길은 **두 칸이
 * 서로를 반박할 수 있어** 두지 않았다(`available=true` + 사유, `available=false` + 사유 없음이
 * 표현된다). 원천이 생기는 날(M17/17D) 시각 칸이 더해지고 이 사유가 nullable 이 된다 — additive 다.
 */
data class DataFreshnessResponse(
    val branches: List<BranchFreshnessResponse>,
    val notificationEvaluationUnavailableReason: String,
    val supportedBusinessDivisions: List<String>,
    val judgedQualificationAxes: List<String>,
    val unjudgedQualificationAxes: List<String>,
    val awardMethodScope: String,
) {
    companion object {
        fun from(view: DataFreshness): DataFreshnessResponse =
            DataFreshnessResponse(
                branches = view.branches.map(BranchFreshnessResponse::from),
                notificationEvaluationUnavailableReason = view.notificationEvaluationAbsence.name,
                supportedBusinessDivisions = view.supportedScope.businessDivisions.map { it.name },
                judgedQualificationAxes = view.judgedQualificationAxes.map { it.name },
                unjudgedQualificationAxes = view.unjudgedQualificationAxes.map { it.name },
                awardMethodScope = view.supportedScope.awardMethodScope.name,
            )
    }
}

/**
 * 갈래 하나 — 날짜·시각은 **원값**이다(「며칠 전」 같은 표시는 화면이 한다, `X-Computed-At` 과
 * 같은 규율). 성공 수집 행이 없으면 둘이 `null` 이고 그때 [verdict] 가 `NEVER_COLLECTED` 다.
 *
 * [lastRunAt] 을 **싣되 판정에 쓰지 않는다**: 운영자·화면이 「언제 돌았는지」를 볼 값이고, 낡음을
 * 그 시각으로 재면 개찰 캠페인의 선행 목록 run 이 거짓 `FRESH` 를 만든다(커널이 그 축을 타입으로
 * 닫는다 — 판정 함수는 시각을 받지 않는다).
 *
 * [notJudgedReason] 은 **날짜로 재지 않는 갈래**의 사유다(수정 r1 · vr F1 · cr H-1) — 성숙 지연
 * 캠페인 갈래를 일일 문턱으로 재면 건강한 수집을 영구히 「지연」이라 말한다.
 */
data class BranchFreshnessResponse(
    val branch: String,
    val coveredThrough: String?,
    val lastRunAt: String?,
    val verdict: String,
    /** `NOT_JUDGED` 인 갈래에만 있다 — 커널의 짝 불변식이 그 대응을 값에서 이미 요구한다. */
    val notJudgedReason: String?,
) {
    companion object {
        fun from(branch: BranchFreshness): BranchFreshnessResponse =
            BranchFreshnessResponse(
                branch = branch.branch.name,
                coveredThrough = branch.coveredThrough?.toString(),
                lastRunAt = branch.lastRunAt?.toString(),
                verdict = branch.verdict.name,
                notJudgedReason = branch.notJudgedReason?.name,
            )
    }
}
