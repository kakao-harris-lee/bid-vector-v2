package bidvector.adapters.requirement

import bidvector.procurement.Notice
import bidvector.procurement.NoticeId
import bidvector.qualification.LicenseEligibility
import bidvector.qualification.LicenseJudgement
import bidvector.qualification.LicenseQualificationPolicyData
import bidvector.qualification.LicenseVerdict
import bidvector.qualification.OperatorLicenses
import bidvector.qualification.RequirementCollection
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.Resolution
import bidvector.workflow.evaluation.LicenseGatePort
import bidvector.workflow.evaluation.LicenseJudgementPort
import bidvector.workflow.evaluation.OperatorProfilePort

/**
 * **면허 판정을 켤지 말지의 선언**(M17/17I D-6). 17I 는 요건 표를 채우기만 하고 **사용자가 보는
 * 것은 바꾸지 않는다** — 채워진 요건으로 낸 실제 판정은 기록으로만 나간다.
 *
 * **기본값이 없다**: 배선이 잊으면 컴파일이 깨진다(`AwardMethodAxis` 선례 — 「꺼짐은 표가 아니라
 * 선언으로 말한다」). 불리언을 쓰지 않는 이유도 같다 — `false` 가 「기록만」인지 「게이트 없음」인지
 * 호출부가 알 수 없고, 그 모호함이 곧 조용히 켜지는 길이다.
 */
sealed interface LicenseEnforcement {
    /**
     * 기록만 — 심사·표시·알림이 보는 값은 **요건 부재와 같은 갈래**다(오늘과 같은 값). 실제 판정은
     * [LicenseShadowRecorder] 로만 나간다.
     */
    data object RecordOnly : LicenseEnforcement

    /** 켜짐 — 실제 판정이 그대로 소비자에게 간다. **출하 배선의 값이 아니다**(test 와 켜는 결정의 몫). */
    data object Enforcing : LicenseEnforcement
}

/**
 * 가려진 실제 판정의 기록 자리 — **새 표가 아니다**(D-12). 면허 판정은 (저장된 요건 · 프로필 ·
 * 정책)의 순수 함수라 다시 계산할 수 있고, 그래서 snapshot 표가 필요 없다(V31
 * `ml_shadow_prediction` 이 표를 가진 이유는 그 반대다 — 예측은 재현 불가다).
 *
 * 구현은 로그 한 줄이다(`app` 층) — `adapters` 는 로깅 표면을 갖지 않는다.
 */
fun interface LicenseShadowRecorder {
    /** 요건 부재 기준선과 **다른 판정이 났을 때만** 불린다 — 모든 후보를 적지 않는다. */
    fun record(
        account: AccountId,
        noticeId: NoticeId,
        verdict: LicenseVerdict,
    )
}

/**
 * [LicenseGatePort] 의 shadow — 심사(제안 목록 · 평가 · 알림)가 이 포트 하나로 면허 사실을 받는다.
 *
 * **왜 store 가 아니라 포트를 감싸는가**(D-6a): 요건 표를 읽는 두 어댑터가 생성자로 받는 것은
 * 인터페이스가 아니라 구체 클래스 `JdbcRequirementStore` 이고 Kotlin 클래스는 기본이 `final` 이라
 * 그 자리에 다른 구현을 넣을 수 없다. 포트 둘은 `fun interface` 이고 배선 bean 하나가 전 소비자에
 * 그 포트를 나르므로, 끊는 자리가 **소비자 앞**으로 옮겨져 스위치 하나가 전수를 덮는다.
 */
class RecordingLicenseGate(
    private val delegate: LicenseGatePort,
    private val operatorProfilePort: OperatorProfilePort,
    private val policy: Resolution.Resolved<LicenseQualificationPolicyData>,
    private val enforcement: LicenseEnforcement,
    private val recorder: LicenseShadowRecorder,
) : LicenseGatePort {
    override fun verdictFor(
        account: AccountId,
        notice: Notice,
    ): LicenseVerdict {
        val real = delegate.verdictFor(account, notice)
        return when (enforcement) {
            LicenseEnforcement.Enforcing -> {
                real
            }

            LicenseEnforcement.RecordOnly -> {
                val shadow = requirementAbsentJudgement(account, operatorProfilePort, policy).verdict
                if (real != shadow) recorder.record(account, notice.id, real)
                shadow
            }
        }
    }
}

/**
 * [LicenseJudgementPort] 의 shadow — 평가 **봉투**가 이 포트로 온다. verdict 만 가리면
 * `requiredLicenses`·`requirementSourceFields`·`unparsableRowCount` 가 사용자 가시 응답에서
 * 「요건이 찼다」를 누설한다(7C ② 의 칸 넷이 `qualificationFieldsOf` 를 거쳐 그대로 나간다).
 */
class RecordingLicenseJudgement(
    private val delegate: LicenseJudgementPort,
    private val operatorProfilePort: OperatorProfilePort,
    private val policy: Resolution.Resolved<LicenseQualificationPolicyData>,
    private val enforcement: LicenseEnforcement,
    private val recorder: LicenseShadowRecorder,
) : LicenseJudgementPort {
    override fun judgementFor(
        account: AccountId,
        notice: Notice,
    ): LicenseJudgement {
        val real = delegate.judgementFor(account, notice)
        return when (enforcement) {
            LicenseEnforcement.Enforcing -> {
                real
            }

            LicenseEnforcement.RecordOnly -> {
                val shadow = requirementAbsentJudgement(account, operatorProfilePort, policy)
                if (real != shadow) recorder.record(account, notice.id, real.verdict)
                shadow
            }
        }
    }
}

/**
 * **오늘 빈 요건 표가 지나는 그 함수 · 그 분기**를 그대로 부른다 — `RequirementCollection.DataAbsent`
 * 하나만 바꿔 넣는다. 값을 손으로 조립하지 않는 것이 요점이다(`LicenseVerdict.Uncertain(…)` 를
 * 짓는 순간 「오늘과 같다」가 문면 주장이 되고, 커널이 바뀌면 조용히 갈린다).
 *
 * 보유 선언을 넘기는 이유: 커널의 `DataAbsent` 분기가 오늘은 그 값을 보지 않지만, **그 사실에
 * 기대어 아무 값이나 넣으면** 커널이 분기를 바꿀 때 거짓이 된다. 대가는 후보당 프로필 조회 하나다
 * (`Enforcing` 으로 켜면 다시 하나가 된다 — 알려진 제한 12).
 */
internal fun requirementAbsentJudgement(
    account: AccountId,
    operatorProfilePort: OperatorProfilePort,
    policy: Resolution.Resolved<LicenseQualificationPolicyData>,
): LicenseJudgement {
    val operatorLicenses = operatorProfilePort.current(account)?.licenses ?: OperatorLicenses.NotDeclared
    return LicenseEligibility.judge(RequirementCollection.DataAbsent, operatorLicenses, policy)
}
