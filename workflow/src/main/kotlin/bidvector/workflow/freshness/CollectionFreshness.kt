package bidvector.workflow.freshness

import bidvector.procurement.CollectionBranch
import bidvector.sharedkernel.EffectiveDatedPolicy
import bidvector.sharedkernel.EffectiveFrom
import java.time.LocalDate
import java.time.ZoneId

/**
 * 날짜 지연으로 **재지 않는** 갈래의 사유(M17/17C 수정 r1 · vr F1 · cr H-1).
 *
 * 열거로 두는 이유: 화면이 「왜 판정이 없는가」를 말해야 하고, 그 말을 자유 문자열로 두면 계약이
 * 닫히지 않는다. 사유가 늘면 web 표가 `satisfies` 로 함께 멈춘다.
 */
enum class FreshnessJudgementAbsence {
    /**
     * 성숙 지연 캠페인 — 개찰 결과는 **공고주가 성숙한 뒤에** 걷는다(runbook §15 `--maturity-lag`).
     * 그래서 그 갈래의 덮인 조회일은 **구조적으로** 오늘보다 한참 과거이고, 그것이 정상이다.
     * 일일 수집의 허용 지연으로 재면 건강한 캠페인을 영구히 「지연」이라 말한다.
     */
    MATURITY_CAMPAIGN,
}

/**
 * 갈래 하나를 **어떻게 재는가**(M17/17C 수정 r1).
 *
 * 앞 판은 허용 지연 일수 하나를 전 갈래에 적용했고, 그래서 성숙 지연 캠페인 갈래가 **설계상 영구
 * `STALE`** 이었다(vr F1 · cr H-1 — 화면이 건강한 수집을 사고로 말했다). 문턱을 28 로 늘려 맞추는
 * 길은 고르지 않는다: 그러면 일일 갈래의 문턱이 함께 느슨해지거나 두 축이 한 수에 매달린다.
 *
 * **축 자체를 갈래마다 고른다** — sealed 로 두어 새 갈래가 둘 중 하나를 고르지 않고는 정책이 서지
 * 못하게 한다(`when` 소진 + 정책 데이터의 전수 require).
 */
sealed interface BranchFreshnessRule {
    /** 일일 수집 갈래 — 덮인 조회일이 오늘에서 [maxLagDays] 일 넘게 뒤처지면 낡음이다. */
    data class DailyLag(
        val maxLagDays: Int,
    ) : BranchFreshnessRule

    /** 날짜 지연으로 재지 않는 갈래 — 판정 대신 [reason] 을 낸다. */
    data class NotJudged(
        val reason: FreshnessJudgementAbsence,
    ) : BranchFreshnessRule
}

/**
 * 신선도 판정 정책(M17/17C D-3 · 수정 r1) — **갈래 → 규칙 표**다.
 *
 * 표가 갈래 **전수**를 요구한다: `CollectionBranch` 에 값이 늘면 이 정책이 기동에서 멈추고, 새
 * 갈래가 아무 규칙 없이 일일 문턱을 물려받는 길이 없다.
 *
 * 생성자가 `internal` 이다([CollectionRangePolicyData] 와 같은 판단) — 느슨한 문턱을 다른
 * 모듈(배선·test)이 지어 커널에 넘기는 경로가 없다. 값은 이 모듈 안의 [COLLECTION_FRESHNESS_POLICY]
 * 하나에서만 온다.
 */
@ConsistentCopyVisibility
data class CollectionFreshnessPolicyData internal constructor(
    val rules: Map<CollectionBranch, BranchFreshnessRule>,
) {
    init {
        require(rules.keys == CollectionBranch.entries.toSet()) {
            "규칙이 갈래 전수를 덮지 않는다: ${CollectionBranch.entries.toSet() - rules.keys} 가 없다"
        }
        rules.forEach { (branch, rule) ->
            // 0 은 「오늘이 덮여 있어야 한다」는 **뜻 있는 값**이다 — 양수를 요구하면 그 정책을 거부한다.
            if (rule is BranchFreshnessRule.DailyLag) {
                require(rule.maxLagDays >= 0) { "$branch 의 허용 지연 일수는 음수일 수 없다: ${rule.maxLagDays}" }
            }
        }
    }

    fun ruleFor(branch: CollectionBranch): BranchFreshnessRule = rules.getValue(branch)
}

/**
 * 값의 유도(수정 r1 · vr F2).
 *
 * **일일 갈래의 허용 지연 1 일은 `--days-back` 이 아니라 수집 unit 의 주기에서 온다.**
 * `--days-back` 은 한 run 이 **다시 덮는 창의 폭**이다 — 창을 3 으로 넓혀도 건강한 run 은 오늘을
 * 덮으므로 지연은 0 이고 화면은 「최신」이다. 즉 그 수는 허용 지연과 축이 다르고, 앞 판의 등식
 * (`maxLagDays == --days-back`)은 운영자가 공백을 메우려 창을 넓히는 날 **문턱을 함께 느슨하게**
 * 만들었다.
 *
 * 유도는 이것이다: 처방 timer 가 **매 달력일**(`OnCalendar=*-*-* …`) 하루 두 번 돈다(runbook §14.3
 * `bidvector-collection.timer`). 그러면 건강한 상태에서 덮인 조회일은 오늘이거나, 그 날 첫 run 전
 * 이라면 어제다. **그제까지만 덮였다면 건강한 상태에서 나올 수 없는 날짜**이고 그것이 낡음이다
 * (「한 주기를 놓쳤다」가 아니다 — 하루 두 번 도니 하루 지연은 두 주기 누락이다. 문턱이 1 일인
 * 사유는 **판정 축이 `DATE`** 라 달력일이 잴 수 있는 최소 단위라는 쪽이다 · 수정 r5 · cr R3-6). 그 유도를
 * `CollectionFreshnessPrescriptionTest` 가 runbook 원문과 이 정책 **전 항목**으로 재므로, 주기를
 * 늘리면서 문턱을 두면 게이트가 붉어진다.
 *
 * 개찰 갈래는 [BranchFreshnessRule.NotJudged] 다 — 사유는 [FreshnessJudgementAbsence.MATURITY_CAMPAIGN].
 * 그 갈래가 「돌았는가」는 날짜 축이 아니라 **unit 실행 축**이고 M17/17K 의 몫이다
 * (`OPEN-17C-OPENING-BRANCH-NOT-JUDGED`).
 */
val COLLECTION_FRESHNESS_POLICY: EffectiveDatedPolicy<CollectionFreshnessPolicyData> =
    EffectiveDatedPolicy(
        source =
            "reports/evidence/m17/17c/scope.md D-3 — 일일 갈래는 수집 unit 의 매일 주기에서 유도" +
                "(허용 지연 1 일) · 개찰 갈래는 성숙 지연 캠페인이라 판정하지 않는다",
        entries =
            listOf(
                EffectiveFrom.Initial to
                    CollectionFreshnessPolicyData(
                        rules =
                            mapOf(
                                CollectionBranch.NOTICE_LIST to BranchFreshnessRule.DailyLag(maxLagDays = 1),
                                CollectionBranch.OPENING_RESULT_LIST to
                                    BranchFreshnessRule.NotJudged(FreshnessJudgementAbsence.MATURITY_CAMPAIGN),
                            ),
                    ),
            ),
    )

/**
 * 신선도를 세는 달력 구역 — 날짜 경계가 운영자의 하루와 같아야 한다(KST). 수집 unit 의
 * `OnCalendar` 도, `collection_run.reference_date` 를 만드는 조회일도 같은 구역의 달력일이다.
 * UTC 로 세면 KST 00~09 시에 **어제를 오늘로** 읽어 그 아홉 시간 동안 낡음이 하루 늦게 뜬다.
 */
val COLLECTION_FRESHNESS_ZONE: ZoneId = ZoneId.of("Asia/Seoul")

/**
 * 갈래 하나의 신선도(M17/17C D-5 · 수정 r1) — 네 값이고 **접지 않는다.**
 *
 * [NEVER_COLLECTED] 와 [STALE] 를 한 값으로 접으면 화면이 「아직 수집되지 않았습니다」와
 * 「마지막 수집이 언제까지입니다」를 같은 문면으로 말하게 되고, 앞의 것에는 보여 줄 날짜가 없다.
 * 완료 조건 3 이 요구하는 구분이 바로 그 둘 사이다.
 *
 * [NOT_JUDGED] 는 **그 둘과도 다르다** — 「재지 않았다」이고 「낡았다」도 「없다」도 아니다. 사유는
 * 같은 줄의 [FreshnessJudgementAbsence] 가 든다.
 */
enum class CollectionFreshnessVerdict {
    FRESH,
    STALE,
    NEVER_COLLECTED,
    NOT_JUDGED,
}

/**
 * 신선도 판정 — **값 → 값**이다(port 가 아니라 순수 함수라 바꿔치울 주입 자리가 없다).
 *
 * **시각을 인자로 받지 않는다**(D-2). 「마지막으로 돈 시각」으로 재면 개찰 캠페인의 선행 목록
 * run 이 거짓 [CollectionFreshnessVerdict.FRESH] 를 만든다(`CollectionCoverage` KDoc 이 그 사실을
 * 든다). 이 서명이 그 축을 타입으로 닫는다 — 시각으로 재려면 서명을 고쳐야 하고, 고치면 호출부가
 * 컴파일에서 멈춘다.
 *
 * **모듈 밖에서 부를 수 없다**(`internal` · 수정 r1 vr F7). 기준일과 구역을 고르는 자리는
 * [ReadDataFreshnessUseCase] 하나다 — 17K·17M 이 그 use case 를 쓰므로(계약 D-1) 커널을 직접 불러
 * 다른 구역이나 다른 기준일로 재는 길을 문서가 아니라 가시성으로 닫는다.
 *
 * [coveredThrough] 가 `null` 이면 성공 수집 행이 하나도 없다는 뜻이고 그것이
 * [CollectionFreshnessVerdict.NEVER_COLLECTED] 다. 미래 날짜(조회일이 오늘보다 뒤)는 지연이 음수라
 * [CollectionFreshnessVerdict.FRESH] 다 — 지어낸 날짜를 거부하지 않는 것은 이 커널의 일이 아니다
 * (그 값은 수집이 실제로 받은 조회일이고, 수집 경로는 미래 창을 거부한다). 그 거동을 값 test 가
 * 든다(cr L-9).
 */
internal fun collectionFreshnessOf(
    coveredThrough: LocalDate?,
    today: LocalDate,
    rule: BranchFreshnessRule,
): CollectionFreshnessVerdict =
    when (rule) {
        is BranchFreshnessRule.NotJudged -> CollectionFreshnessVerdict.NOT_JUDGED
        is BranchFreshnessRule.DailyLag -> dailyLagVerdictOf(coveredThrough, today, rule.maxLagDays)
    }

/** 일일 갈래의 세 값 — 분기를 가른 자리는 꼴이 아니라 **축**이다(판정하지 않는 갈래는 위에서 끝난다). */
private fun dailyLagVerdictOf(
    coveredThrough: LocalDate?,
    today: LocalDate,
    maxLagDays: Int,
): CollectionFreshnessVerdict =
    when {
        coveredThrough == null -> CollectionFreshnessVerdict.NEVER_COLLECTED
        today.toEpochDay() - coveredThrough.toEpochDay() > maxLagDays -> CollectionFreshnessVerdict.STALE
        else -> CollectionFreshnessVerdict.FRESH
    }
