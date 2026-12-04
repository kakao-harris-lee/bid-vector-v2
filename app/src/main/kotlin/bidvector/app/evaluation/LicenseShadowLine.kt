package bidvector.app.evaluation

import bidvector.procurement.NoticeId
import bidvector.qualification.LicenseVerdict

/**
 * 가려진 면허 판정의 기록 한 줄(M17/17I D-12) — **새 표가 아니다.** 면허 판정은 (저장된 요건 ·
 * 프로필 · 정책)의 순수 함수라 언제든 다시 계산할 수 있다(V31 `ml_shadow_prediction` 이 표를 가진
 * 이유는 그 반대다 — 예측은 재현 불가다). 그래서 이 줄의 일은 「그날 갈렸다」는 **사실의 표시**이고
 * 값의 보존이 아니다.
 *
 * **계정을 싣지 않는다.** 「어느 사업자가 이 공고를 보고 있었는가」는 판정 기록이 아니라 관심의
 * 기록이고, 그 축은 감사 경로(`RequestAuditFilter`)가 자기 규율로 다룬다. 공고 식별자는 공개
 * 식별자이고 이 줄의 유일한 쓸모(그 공고를 다시 계산해 본다)가 그것에 걸려 있다.
 *
 * **판정은 `toString()` 으로 적지 않는다** — 그 값은 미달 면허 이름 목록을 싣고, 타입 이름을
 * 영속 값으로 쓰면 이름을 바꾼 날 앞 실행이 남긴 줄을 읽지 못한다(형제 절단 사유 줄과 같은
 * 논거). 닫힌 어휘의 토큰 하나로 적는다.
 */
internal fun licenseShadowLine(
    noticeId: NoticeId,
    verdict: LicenseVerdict,
): String =
    "license-shadow diverged notice=${noticeId.number.value}-${noticeId.round.value} " +
        "verdict=${licenseVerdictToken(verdict)}"

/**
 * 판정의 닫힌 어휘 — **소진 `when`** 이다(판정 꼴이 늘면 컴파일이 이 자리를 가리킨다).
 * `Uncertain` 의 사유는 싣지 않는다: 그 어휘는 커널의 것이고 여기서 두 번째 표가 되면 둘이 갈린다.
 */
private fun licenseVerdictToken(verdict: LicenseVerdict): String =
    when (verdict) {
        is LicenseVerdict.Eligible -> "ELIGIBLE"
        is LicenseVerdict.Ineligible -> "INELIGIBLE"
        is LicenseVerdict.Uncertain -> "UNCERTAIN"
    }
