package bidvector.workflow.freshness

import bidvector.sharedkernel.EffectiveDatedPolicy
import bidvector.sharedkernel.EffectiveFrom
import java.time.LocalDate
import java.time.ZoneId

/**
 * 신선도 문턱 정책(M17/17C D-3) — **허용 지연 일수 하나**다.
 *
 * **문턱을 타이머 주기에서 유도하지 않는다.** 출하 프로세스는 systemd 를 읽지 못하고, 주기 값을
 * 출하 설정에 복사하면 운영자가 `OnCalendar` 을 고치는 날 두 자리가 조용히 갈린다. 대신 **수집
 * 계약의 날 수**에서 유도한다: 일일 공고 수집 unit 은 `--days-back 1` 로 돌아 건강한 run 이 늘
 * **오늘과 어제**를 받는다. 그러면 「어제까지는 덮였다」가 정상이고 「그제까지만 덮였다」가 낡음이다.
 *
 * 생성자가 `internal` 이다([CollectionRangePolicyData] 와 같은 판단) — 느슨한 문턱을 다른
 * 모듈(배선·test)이 지어 커널에 넘기는 경로가 없다. 값은 이 모듈 안의 [COLLECTION_FRESHNESS_POLICY]
 * 하나에서만 온다.
 */
@ConsistentCopyVisibility
data class CollectionFreshnessPolicyData internal constructor(
    val maxLagDays: Int,
) {
    init {
        // 0 은 「오늘이 덮여 있어야 한다」는 **뜻 있는 값**이다 — 양수를 요구하면 그 정책을 거부한다.
        require(maxLagDays >= 0) { "허용 지연 일수는 음수일 수 없다: $maxLagDays" }
    }
}

/**
 * 값 **1 일**의 유도: 일일 공고 수집 unit 의 `--days-back 1`. `tools/prod-guards-check.sh` 가
 * runbook 의 그 플래그 값과 이 수의 등식을 재므로, 운영자가 창을 좁히거나 넓히면 게이트가
 * 붉어지고 문턱이 뒤에 남지 않는다.
 */
val COLLECTION_FRESHNESS_POLICY: EffectiveDatedPolicy<CollectionFreshnessPolicyData> =
    EffectiveDatedPolicy(
        source = "reports/evidence/m17/17c/scope.md D-3 — 주기 수집 unit 의 --days-back 1 에서 유도, 허용 지연 1 일",
        entries = listOf(EffectiveFrom.Initial to CollectionFreshnessPolicyData(maxLagDays = 1)),
    )

/**
 * 신선도를 세는 달력 구역 — 날짜 경계가 운영자의 하루와 같아야 한다(KST). 수집 unit 의
 * `OnCalendar` 도, `collection_run.reference_date` 를 만드는 조회일도 같은 구역의 달력일이다.
 * UTC 로 세면 KST 00~09 시에 **어제를 오늘로** 읽어 그 아홉 시간 동안 낡음이 하루 늦게 뜬다.
 */
val COLLECTION_FRESHNESS_ZONE: ZoneId = ZoneId.of("Asia/Seoul")

/**
 * 갈래 하나의 신선도(M17/17C D-5) — 세 값이고 **접지 않는다.**
 *
 * [NEVER_COLLECTED] 와 [STALE] 를 한 값으로 접으면 화면이 「아직 수집되지 않았습니다」와
 * 「마지막 수집이 언제까지입니다」를 같은 문면으로 말하게 되고, 앞의 것에는 보여 줄 날짜가 없다.
 * 완료 조건 3 이 요구하는 구분이 바로 그 둘 사이다.
 */
enum class CollectionFreshnessVerdict {
    FRESH,
    STALE,
    NEVER_COLLECTED,
}

/**
 * 신선도 판정 — **값 → 값**이다(port 가 아니라 순수 함수라 바꿔치울 주입 자리가 없다).
 *
 * **시각을 인자로 받지 않는다**(D-2). 「마지막으로 돈 시각」으로 재면 개찰 캠페인의 선행 목록
 * run 이 거짓 [FRESH] 를 만든다(`CollectionCoverage` KDoc 이 그 사실을 든다). 이 서명이 그 축을
 * 타입으로 닫는다 — 시각으로 재려면 서명을 고쳐야 하고, 고치면 호출부가 컴파일에서 멈춘다.
 *
 * [coveredThrough] 가 `null` 이면 성공 수집 행이 하나도 없다는 뜻이고 그것이 [NEVER_COLLECTED] 다.
 * 미래 날짜(조회일이 오늘보다 뒤)는 지연이 음수라 [FRESH] 다 — 지어낸 날짜를 거부하지 않는 것은
 * 이 커널의 일이 아니다(그 값은 수집이 실제로 받은 조회일이다).
 */
fun collectionFreshnessOf(
    coveredThrough: LocalDate?,
    today: LocalDate,
    policy: CollectionFreshnessPolicyData,
): CollectionFreshnessVerdict =
    when {
        coveredThrough == null -> CollectionFreshnessVerdict.NEVER_COLLECTED
        today.toEpochDay() - coveredThrough.toEpochDay() > policy.maxLagDays ->
            CollectionFreshnessVerdict.STALE
        else -> CollectionFreshnessVerdict.FRESH
    }
