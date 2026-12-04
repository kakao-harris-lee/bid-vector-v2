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
    /**
     * 요건 부재 기준선과 **다른 판정이 났을 때만** 불린다 — 모든 후보를 적지 않는다.
     *
     * **계정을 받지 않는다**(cr r1 low). 기록 줄은 계정을 싣지 않는다고 그 줄의 KDoc 이 사유까지
     * 적어 두었는데(관심의 기록은 감사 경로의 몫이다) 포트가 그 값을 계속 나르면 **다음 구현이
     * 그것을 쓸 수 있다** — 그러면 그 규율은 구현마다 다시 세워야 하는 약속이 된다. 받지 않으면
     * 쓸 수 없다.
     */
    fun record(
        noticeId: NoticeId,
        verdict: LicenseVerdict,
    )
}

/**
 * **기록의 실패가 심사 경로를 깨지 않는다**(vr r1 L-6). 이 slice 의 핵심 주장이 「사용자가 보는
 * 것은 바뀌지 않는다」인데, 기록 구현(출구는 로그 한 줄이다)이 던지면 제안 목록·평가·알림이 그
 * 예외로 끝난다 — 켜지지도 않은 기능이 **가용성**을 깎는 꼴이고, 그 사고는 오늘과 다른 거동이다.
 *
 * **`Throwable` 이 아니라 `Exception` 을 잡는다**(cr r2 N-3). 앞 판은 `runCatching` 이라 `OutOfMemoryError`·
 * `StackOverflowError` 까지 먹었고, 그러면 프로세스가 **반쯤 죽은 채로** 계속 돌아 다음 요청이 어디서
 * 깨졌는지 말하는 자리가 사라진다. 잡은 값을 **쓰지 않는** 이유는 쓸 자리가 심사 경로뿐이라는 것이다
 * (그 결과를 읽어 무언가 바꾸면 그것이 곧 「shadow 가 거동을 바꾼다」다).
 *
 * 「기록하지 못했다」를 **말하는 자리는 기록 구현을 가진 층**이다 — `app` 출구(`LicenseShadowWiring`)가
 * 자기 로거로 process 당 한 줄을 낸다(`LICENSE_SHADOW_RECORD_FAILED_LINE`). 이 모듈에 로거를 들이면 모듈의
 * 바깥 참조 허용 집합이 넓어지고, 그 허용은 다음 사람에게 **이미 열린 문**으로 보인다. 선례는 감사
 * 필터다(`RequestAuditFilter` — audit 을 dispatch 에서 끊는 그 꼴).
 */
@Suppress("SwallowedException", "TooGenericExceptionCaught")
private fun LicenseShadowRecorder.recordIsolated(
    noticeId: NoticeId,
    verdict: LicenseVerdict,
) {
    try {
        record(noticeId, verdict)
    } catch (failure: Exception) {
        // 여기서 할 수 있는 일은 심사 경로를 살리는 것뿐이다(위 KDoc) — 말하는 자리는 app 출구다.
    }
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
                val shadow = requirementAbsentJudgement(policy).verdict
                if (real != shadow) recorder.recordIsolated(notice.id, real)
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
                val shadow = requirementAbsentJudgement(policy)
                if (real != shadow) recorder.recordIsolated(notice.id, real.verdict)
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
 * **보유 선언을 읽지 않는다** — `DataAbsent` 분기의 봉투는 `policy.version` 만의 함수다(커널 실측:
 * 그 분기가 `operatorLicenses` 를 보지 않는다). shadow 가 프로필을 또 읽으면 **질의 수가 바뀌어**
 * 「오늘과 같다」가 사용자 가시 출력에서만 참이 된다(읽기 문장 수 등식이 그것을 잰다 — 후보당 하나씩
 * 늘었다, 실측).
 *
 * 그 사실에 기대는 대가는 **두 단언이 함께 진다**: ① 커널 쪽 — 요건 부재·수집 실패의 봉투가 보유
 * 선언과 무관하다(`LicenseEligibilityTest`) ② 어댑터 쪽 — 등식 arm 은 **선언이 있는 계정**의
 * 커널 값과 비교한다(`LicenseShadowTest`). 커널이 그 분기에서 보유 선언을 보기 시작하면 둘 다 붉는다.
 */
internal fun requirementAbsentJudgement(policy: Resolution.Resolved<LicenseQualificationPolicyData>): LicenseJudgement =
    LicenseEligibility.judge(RequirementCollection.DataAbsent, OperatorLicenses.NotDeclared, policy)
