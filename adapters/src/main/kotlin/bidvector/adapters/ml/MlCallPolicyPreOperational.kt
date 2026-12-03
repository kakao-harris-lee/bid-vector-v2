package bidvector.adapters.ml

import java.time.Duration

/**
 * cpd 블록 2 — 예측(`ML_CALL_POLICY`)과 임베딩(`EMBEDDING_CALL_POLICY`)이 같은 숫자를 쓰는 것은
 * 우연이 아니라 **둘 다 「테스트 단계의 값」이기 때문**이다.
 *
 * ## 표지(M16/16E D-4 ⓐ)
 *
 * 앞 판은 이 자리를 「placeholder」로 불렀다. 그 말은 **틀린 두 가지**를 함의한다 — ⓐ 아직 아무도
 * 고르지 않은 자리값이라는 것(사실은 `ML_CALL_POLICY` 쪽이 사용자 승인으로 확정됐다,
 * `reports/evidence/m4/4d/policy-values.md` §1~§3) ⓑ 쓰기 전에 반드시 갈아야 한다는 것(사실은
 * 이 값으로 **지금 돌고 있다**).
 *
 * 맞는 표지는 이것이다: **테스트 단계의 값이고, 그것을 고칠 근거는 shadow 실측 뒤에 온다.**
 * 「실측」의 자리가 바뀐 것이 16E 가 적는 사실이다 — 앞 판은 그것을 M5 5E 의 엔진 교차 측정으로
 * 적었는데, 호출 상한·재시도·breaker 를 정하는 분포는 **운영 compose 에서 켜진 shadow 가 쌓는
 * 지연 기록**(`ml_shadow_prediction` 의 경과 시간)에서 온다. 그 전에 숫자를 옮기면 근거 없이
 * 옮기는 것이다. 그래서 값은 **이 slice 에서 바뀌지 않는다** — `OPEN-M2-DEADLINE-VALUES` ·
 * `OPEN-4D2-POLICY-VALUES` 가 그 처분을 든다(`docs/discovery/capability-map.md`).
 *
 * ## 공용 팩토리인 이유
 *
 * 값이 우연히 같은 동안 리터럴 중복을 닫되 **정책 레지스트리는 여전히 둘**이다(D-4D2-2, 값 슬롯
 * 분리) — 어느 한쪽이 먼저 실측되어 다른 값이 되면 그 slice 가 이 팩토리 호출을 그치고 자기 값을
 * 인라인한다.
 */
internal fun preOperationalMlCallPolicy(featureSchemaVersion: String): MlCallPolicyData =
    MlCallPolicyData(
        deadlineCeiling = Duration.ofSeconds(PRE_OPERATIONAL_DEADLINE_CEILING_SECONDS),
        maxAttempts = PRE_OPERATIONAL_MAX_ATTEMPTS,
        backoff =
            listOf(
                Duration.ofMillis(PRE_OPERATIONAL_BACKOFF_FIRST_MILLIS),
                Duration.ofMillis(PRE_OPERATIONAL_BACKOFF_SECOND_MILLIS),
            ),
        breakerFailureRateThresholdPercent = PRE_OPERATIONAL_BREAKER_FAILURE_RATE_PERCENT,
        breakerSlidingWindowSize = PRE_OPERATIONAL_BREAKER_SLIDING_WINDOW_SIZE,
        breakerWaitDurationInOpenState = Duration.ofSeconds(PRE_OPERATIONAL_BREAKER_WAIT_SECONDS),
        featureSchemaVersion = featureSchemaVersion,
    )

// detekt MagicNumber — 이 리터럴들 자체가 D-4D2-2 와 위 두 OPEN 의 근거라 이름을 붙인다
// (`MlCallPolicyData.kt` 의 MIN_PERCENT/MAX_PERCENT 관례). 값은 4D-1 에서 승인된 그대로다.
private const val PRE_OPERATIONAL_DEADLINE_CEILING_SECONDS = 5L
private const val PRE_OPERATIONAL_MAX_ATTEMPTS = 3
private const val PRE_OPERATIONAL_BACKOFF_FIRST_MILLIS = 200L
private const val PRE_OPERATIONAL_BACKOFF_SECOND_MILLIS = 800L
private const val PRE_OPERATIONAL_BREAKER_FAILURE_RATE_PERCENT = 50
private const val PRE_OPERATIONAL_BREAKER_SLIDING_WINDOW_SIZE = 10
private const val PRE_OPERATIONAL_BREAKER_WAIT_SECONDS = 30L
