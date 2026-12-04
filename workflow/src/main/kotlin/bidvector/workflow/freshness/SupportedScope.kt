package bidvector.workflow.freshness

import bidvector.procurement.BusinessDivision
import bidvector.sharedkernel.EffectiveDatedPolicy
import bidvector.sharedkernel.EffectiveFrom

/**
 * **판정하는** 자격 축(M17/17C D-8) — 오늘 하나다. 꼴은 [bidvector.workflow.evaluation
 * .UnjudgedQualificationAxis] 와 같다(표시 어휘 `name` + 추적표의 capability ID). 미판정 축은
 * 그 열거를 **재사용**한다 — 사본을 두면 한쪽만 늘어나는 날 화면이 하지 않은 판정을 했다고 말한다.
 */
enum class JudgedQualificationAxis(
    /** 추적표의 capability ID — 표시 어휘와 장부 어휘를 한 값에 묶지 않는다. */
    val capability: String,
) {
    /** 면허 축 — 요건 표의 면허 어휘와 운영자 보유 면허를 견준다. */
    QUAL_02_LICENSE("QUAL-02"),
}

/**
 * 낙찰 방식의 지원 범위를 말하는 **술어**(M17/17C D-8) — 라벨 열거가 아니다.
 *
 * 왜 열거가 아닌가: canonical `notice` 에 낙찰 방식 칸이 없고 원문 라벨은 **172 종**이다(17F
 * census). 그 목록을 화면에 복제하면 수집이 새 라벨을 받는 날 고지가 거짓이 되고, 고지를 고치는
 * 일이 라벨을 세는 일이 된다. 가격 경로가 실제로 서는 조건은 하나다 — **게시 낙찰하한율이 있는가**
 * (없으면 `bidvector.decision.PublishedFloorExclusion` 이 그 건을 제외하고 계수에 남긴다).
 */
enum class AwardMethodScope {
    /** 게시 낙찰하한율이 있는 공고에만 가격 경로가 선다. */
    PUBLISHED_FLOOR_REQUIRED,
}

/**
 * 지원 범위 정책(M17/17C D-8) — **운영 설정을 비추지 않고 저장소가 선언한다.**
 *
 * 업종을 운영 설정에서 읽지 않는 이유가 둘이다. ⓐ 수집은 **일회 컨테이너**로 돌고 업종은 그
 * 컨테이너의 인자(`--categories`)라 출하 프로세스에 그 값이 없다 ⓑ 지원 범위는 환경 손잡이가
 * 아니라 **제품이 무엇을 판정하는가**의 선언이다. 둘을 묶는 자리는 가드다 —
 * `tools/prod-guards-check.sh` 가 runbook 의 `--categories` 값과 이 집합의 **등식**을 재므로,
 * 운영이 업종을 늘리면 판정 범위를 함께 갱신할 때까지 게이트가 붉다(수집이 판정을 앞지르는
 * 조용한 거짓을 막는 방향이다).
 *
 * 생성자가 `internal` 이다 — 범위를 넓힌 값을 다른 모듈이 지어 응답에 싣는 경로가 없다.
 */
@ConsistentCopyVisibility
data class SupportedScopePolicyData internal constructor(
    /** 선언 순서가 [BusinessDivision] 의 문서 표기 순서다(정렬하지 않는다). */
    val businessDivisions: List<BusinessDivision>,
    val awardMethodScope: AwardMethodScope,
) {
    init {
        require(businessDivisions.isNotEmpty()) { "지원 업종이 비어 있다" }
        require(businessDivisions.toSet().size == businessDivisions.size) {
            "지원 업종에 같은 값이 두 번 있다: $businessDivisions"
        }
    }
}

val SUPPORTED_SCOPE_POLICY: EffectiveDatedPolicy<SupportedScopePolicyData> =
    EffectiveDatedPolicy(
        source = "reports/evidence/m17/17c/scope.md D-8 — 운영 수집 unit 의 --categories construction,service",
        entries =
            listOf(
                EffectiveFrom.Initial to
                    SupportedScopePolicyData(
                        businessDivisions = listOf(BusinessDivision.SERVICE, BusinessDivision.CONSTRUCTION),
                        awardMethodScope = AwardMethodScope.PUBLISHED_FLOOR_REQUIRED,
                    ),
            ),
    )
