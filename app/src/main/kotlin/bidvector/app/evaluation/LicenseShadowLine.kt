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
 * 한 process 가 내는 기록 줄의 **상한**(cr r1 medium). 갈림은 **상태**다 — 요건이 찬 공고가 계정의
 * 보유 선언과 어긋나는 동안 그 쌍은 요청마다 다시 갈리고, 줄은 사용자 요청 경로에서 나간다.
 * 상한이 없으면 첫 실 수집 뒤 제안 목록 한 번이 (계정 × 후보) 만큼의 줄을 쓴다.
 *
 * 200 인 사유: 갈림은 **같은 몇 가지 꼴**로 반복되므로(면허 이름 표기·등급 누락) 꼴을 읽는 데는
 * 앞쪽 표본이면 족하고, 「얼마나 많이」는 아래 누계 줄이 답한다. 후보 상한
 * (`bidvector.evaluation.candidate-cap`)과 묶지 않는다 — 그 값은 운영자가 정하는 입력이고, 여기에
 * 곱해지는 것은 계정 수다(둘을 묶으면 상한이 **설정으로 커진다**).
 *
 * **이 누계는 process 생애의 것이다**(vr r2 L-r2-2). 상시 app 은 재기동 전까지 같은 bean 을 쓰므로
 * 기동 뒤 갈림 200 건이 지나면 **표본 줄은 끊긴다** — 그 뒤로는 아래 누계 줄만 남는다. 끊겨도
 * 잃는 것이 없는 이유는 이 줄이 **보존이 아니라 표시**라는 것이다(위 머리말): 판정은 (저장된 요건 ·
 * 프로필 · 정책)의 순수 함수라 언제든 다시 계산된다. 상한을 run 단위·시간 단위로 바꾸는 것은 세는
 * 자리에 시계를 들이는 일이라 이 slice 밖이고, 알려진 제한으로 적는다.
 */
internal const val LICENSE_SHADOW_LINE_CAP = 200

/**
 * 상한을 넘은 뒤의 **누계 한 줄** — 상한의 배수마다 한 번 낸다(cr r2 N-7: 「한 번만」이 아니라
 * **배수에서만**이다 — 앞쪽 200 건은 표본 줄이 나가므로 첫 누계 줄은 400 번째 갈림이고 그 사이
 * 199 건은 **줄이 없다**). 배수 사이의 침묵을 두는 이유는 상한의 뜻이고, 영원히 침묵하지 않는
 * 이유는 그 침묵이 「갈림이 멈췄다」와 구별되지 않기 때문이다(형제 훑기 경보가 그 사고를 겪었다).
 */
internal fun licenseShadowSuppressedLine(diverged: Long): String =
    "license-shadow suppressed diverged=$diverged cap=$LICENSE_SHADOW_LINE_CAP"

/**
 * **기록이 실패했다는 한 줄**(cr r2 N-3) — 어댑터의 격리가 삼킨 사실을 말하는 **유일한 자리**다.
 * 값도 계정도 공고도 싣지 않는다(기록 줄과 같은 규율): 실패는 이 **출구의 성질**이고 어느 공고의
 * 성질이 아니다. 예외 메시지도 잇지 않는다 — SQL·전송 예외의 메시지에 값과 요청 URI 가 실릴 수
 * 있다(형제 수집 러너와 같은 논거).
 *
 * **예외의 타입 이름도 싣지 않는다**(실측). 그 값을 읽으려면 `javaClass` 를 지나야 하고 app 모듈의
 * 리플렉션 census 게이트는 (클래스, 메서드) 쌍을 **전수 열거**한다 — 새 쌍 하나를 그 목록에 넣는
 * 일은 이 slice 의 in_scope 밖 파일을 여는 일이고, 얻는 것은 처방을 가르지 않는 토큰이다(어느
 * 타입이든 운영자의 다음 행동은 「이 출구를 본다」 하나다).
 *
 * process 당 **한 번만** 나간다(배선이 센다) — 갈림은 요청마다 다시 나므로 실패도 요청마다 나고,
 * 그 줄을 다 내면 실패한 출구가 로그를 메운다.
 */
internal fun licenseShadowRecordFailedLine(): String = "license-shadow record failed"

/**
 * 줄을 낼지 말지와 **무엇을 낼지**를 정하는 자리 — 배선의 lambda 가 아니라 여기다(상한의 거동을
 * test 가 값으로 잰다). `null` = 이 갈림은 줄을 내지 않는다.
 *
 * `diverged` 는 **1 부터** 세는 누계다(그 process 의 몇 번째 갈림인가).
 */
internal fun licenseShadowLineFor(
    diverged: Long,
    noticeId: NoticeId,
    verdict: LicenseVerdict,
): String? =
    when {
        diverged <= LICENSE_SHADOW_LINE_CAP -> licenseShadowLine(noticeId, verdict)
        diverged % LICENSE_SHADOW_LINE_CAP == 0L -> licenseShadowSuppressedLine(diverged)
        else -> null
    }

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
