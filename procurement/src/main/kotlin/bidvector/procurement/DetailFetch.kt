package bidvector.procurement

import java.time.Duration
import java.time.Instant

/** [DetailFetchDecision.Skip]의 사유 — 백오프 상태를 데이터 컬럼에 얹지 않는다(COL-03 legacy 형태 처리). */
sealed interface DetailFetchSkipReason {
    data object AlreadyHeld : DetailFetchSkipReason

    /**
     * 사전 등록 규칙 표의 낙찰방법 사유에 걸렸다(M16/16A1 D-16A1-1) — **창이 없다.** age·recheck 는
     * 「아직 부를 때가 아니다」이고 이것은 「이 공고는 애초에 이 실험의 자리가 아니다」다. 그래서 다음
     * 실행도 같은 답을 내고(술어가 순수 함수다) 원장에 결말 줄을 남기지 않는다 — 남기면 조립의 걷기
     * 선택이 가리킬 걷기를 잃고, 켜는 키를 꺼도 그 공고가 돌아오지 않는다(계약 갱신 ①).
     */
    data class InstitutionallyExcluded(
        val exclusion: InstitutionalExclusion,
    ) : DetailFetchSkipReason

    data class AgeGateNotPassed(
        val until: Instant,
    ) : DetailFetchSkipReason

    data class RecheckGateNotPassed(
        val until: Instant,
    ) : DetailFetchSkipReason
}

/**
 * 사전 등록 규칙 표가 **낙찰방법명 하나로** 떨어뜨리는 사유 넷(D-16A1-1) — 공고 시점 값이라 상세를
 * 부르기 전에 안다. 이름·순서는 규칙 표의 것이고 그 등식은
 * `config/quality/award-method-prefilter.properties` 를 가운데 두고 Kotlin·Python 양쪽 test 가 **값을
 * 읽어** 잰다(D-16A1-5). 한쪽만 바뀌면 그쪽이 붉다.
 */
enum class InstitutionalExclusion {
    SMALL_SUM_QUOTE,
    SME_COMPETITION_SCREENING,
    SHIP_MANUFACTURING,
    NOT_QUALIFICATION_SCREENING,
}

/**
 * 낙찰방법명 축의 **선언**(D-16A1-1 · 우회 ⓐ) — 값이 아니라 선언인 이유는 개찰 일시 앵커와 같다:
 * 「묻지 않았다」·「공고 목록 행이 없다」·「행은 있고 방법명이 없다」·「값」 넷이 조용한 `null` 하나로
 * 접히면 그 구별이 사라진 자리가 곧 표본을 깎는 자리다.
 *
 * - [NotConsulted] — 거르기가 꺼져 있다. 포트를 **부르지도 않았다**.
 * - [NoNoticeRow] — 공고 목록 원문이 없다. 처방은 「대상 주의 공고 목록을 먼저 받아라」다(D-16A1-7).
 * - [NoMethodName] — 행은 있고 그 칸이 비었다. 처방은 원천 품질 쪽이다.
 * - [Named] — 공고 시점의 방법명. **공백뿐인 값은 이 갈래가 아니다**(생성자가 막는다) — 「빈 값」을
 *   「값」으로 들이면 부정 규칙이 그 공고를 거르고, 그것이 「모름을 제외로 접는」 그 결함이다.
 *
 * 넷 가운데 [Named] 만 거르기의 입력이고 나머지 셋은 **거르지 않는다**(fail-open).
 */
sealed interface AwardMethodAxis {
    data object NotConsulted : AwardMethodAxis

    data object NoNoticeRow : AwardMethodAxis

    data object NoMethodName : AwardMethodAxis

    data class Named(
        val value: String,
    ) : AwardMethodAxis {
        init {
            require(value.isNotBlank()) { NAMED_REQUIRES_VALUE }
        }
    }
}

internal const val NAMED_REQUIRES_VALUE = "방법명이 공백뿐이면 Named 가 아니다 — NoMethodName 이다"

/**
 * 공고 목록 원문의 낙찰방법명을 읽는 port(ADR 0005 D-10.1 — domain 이 의존하는 port 는 domain 안에
 * 선다). 읽는 행은 **가장 늦은 걷기**의 것이다(계약 갱신 ① — 스냅숏 조립이 목록 축에서 고르는 행과
 * 같다). 그 선택이 어긋나면 규칙 표가 본 값과 술어가 본 값이 갈린다(우회 ⓒ).
 *
 * 반환은 **찾은 공고만** 담는다 — 공고 목록 행이 없는 공고는 **결과에 없다**(verifier r1 F-6 이
 * 가른 자리: 앞 문면은 「전부를 덮는다」였고 구현은 그러지 않았다). 그 공고를
 * [AwardMethodAxis.NoNoticeRow] 로 읽는 것은 부르는 쪽이고, 그 기본값을 두는 자리는 하나다
 * (`ResolvedAwardMethods`) — fail-open 은 그래서 유지된다.
 *
 * [AwardMethodAxis.NotConsulted] 는 내지 않는다: 그것은 **꺼진 실행**의 값이고, 켜진 실행만 이
 * port 를 부른다.
 */
interface AwardMethodSource {
    fun awardMethodsOf(noticeIds: Collection<NoticeId>): Map<NoticeId, AwardMethodAxis>
}

/**
 * 술어가 보는 **제도 축 묶음**(D-16A1-3) — 공고 시점 값뿐이다. 개찰 축 원문이 들어올 자리가 이 타입에
 * 없으므로 「결과를 보고 거른다」가 컴파일되지 않는다. 업무 대분류는 응답 필드가 아니라 어느
 * 오퍼레이션으로 받았는가다(D-6F9-1) — 그래서 후보가 안다.
 */
data class InstitutionalAxis(
    val awardMethod: AwardMethodAxis,
    val division: BusinessDivision,
)

/** 규칙 하나가 **어느 업무에** 걸리는가 — 「전부」를 업무 열거의 전원으로 적지 않는다(그 열거가 늘면 뜻이 변한다). */
sealed interface AwardMethodRuleScope {
    data object EveryDivision : AwardMethodRuleScope

    data class OnlyDivisions(
        val divisions: Set<BusinessDivision>,
    ) : AwardMethodRuleScope {
        init {
            require(divisions.isNotEmpty()) { "빈 업무 집합은 「어느 업무에도 걸리지 않는다」이고 규칙이 아니다" }
        }
    }
}

/**
 * 규칙 표의 한 줄 — 사유 · 방법명 표지 · 적용 업무 · 부정 여부.
 *
 * [negated] 가 참이면 **표지가 없을 때** 발화한다(규칙 표의 「적격심사도 계약이행능력심사도 아니면
 * 제외」). 그 축을 불리언으로 두는 것은 규칙 표가 그 한 줄만 부정이기 때문이고, 표지 목록을 「허용
 * 어휘」로 뒤집어 적으면 두 어휘 집합이 생겨 등식 게이트가 둘을 맞댈 수 없다.
 */
data class AwardMethodRule(
    val exclusion: InstitutionalExclusion,
    val markers: List<String>,
    val scope: AwardMethodRuleScope,
    val negated: Boolean,
) {
    init {
        require(markers.isNotEmpty()) { "표지가 없는 규칙은 모든 방법명에 같은 답을 낸다: $exclusion" }
        require(markers.none(String::isBlank)) { "공백 표지는 모든 방법명에 들어맞는다: $exclusion" }
        require(markers.distinct().size == markers.size) { "표지가 겹친다: $exclusion" }
    }
}

/**
 * 사전 거르기 정책(D-16A1-1·5) — **순서가 있는 표**다. 순서가 계약인 이유는 규칙 표의 주석이 적은
 * 그것이다: 소액수의·중소기업자간 공고의 방법명에도 「심사」 계열 어휘가 함께 나타나므로, 부정 규칙을
 * 먼저 보면 그 공고들이 **틀린 사유**로 귀속된다(우회 ⓑ).
 */
data class AwardMethodPrefilterPolicy(
    val rules: List<AwardMethodRule>,
) {
    init {
        require(rules.isNotEmpty()) { "빈 표는 아무것도 거르지 않는다 — 꺼짐은 표가 아니라 선언으로 말한다" }
        require(rules.map { it.exclusion }.distinct().size == rules.size) {
            "한 사유가 두 줄에 있으면 어느 줄이 발화했는지 사유로 되짚을 수 없다"
        }
    }
}

/**
 * 사전 거르기 술어 — 순수 함수. 표를 **순서대로** 보고 **먼저 걸린** 사유 하나를 낸다(규칙 표의
 * 첫 사유 귀속과 같은 모양). 거르지 않으면 `null`.
 *
 * `internal` 인 것은 범위다 — 유일한 소비자는 같은 파일의 [decideDetailFetch] 이고, 그 경계를 거치지
 * 않은 상세 호출은 이미 컴파일되지 않는다([DetailFetchDecision.Fetch] 의 `internal constructor`).
 * 모듈 밖에 내보내면 「상세 호출과 무관한 자리에서 공고를 거르는」 두 번째 길이 생긴다.
 */
internal fun institutionalExclusionOf(
    axis: InstitutionalAxis,
    policy: AwardMethodPrefilterPolicy,
): InstitutionalExclusion? {
    // 소진 `when` — 선언이 하나 늘면 컴파일이 이 자리를 가리킨다. 셋은 전부 거르지 않는다(fail-open).
    val name =
        when (val awardMethod = axis.awardMethod) {
            AwardMethodAxis.NotConsulted -> null
            AwardMethodAxis.NoNoticeRow -> null
            AwardMethodAxis.NoMethodName -> null
            is AwardMethodAxis.Named -> awardMethod.value
        }
    return name?.let { value -> policy.rules.firstOrNull { it.fires(value, axis.division) }?.exclusion }
}

/**
 * 표지는 **부분 문자열**로 본다(규칙 표의 표지 일치 방식과 같다) — 원천이 방법명을 설명째 싣기
 * 때문이다. 적용 업무 밖이면 부정 규칙도 발화하지 않는다.
 */
private fun AwardMethodRule.fires(
    name: String,
    division: BusinessDivision,
): Boolean {
    if (!scope.covers(division)) return false
    return markers.any { marker -> marker in name } != negated
}

private fun AwardMethodRuleScope.covers(division: BusinessDivision): Boolean =
    when (this) {
        AwardMethodRuleScope.EveryDivision -> true
        is AwardMethodRuleScope.OnlyDivisions -> division in divisions
    }

/**
 * 「무엇을 언제 조회할 가치가 있는가」라는 도메인 판단(⑪, COL-03). [Fetch]는 `internal
 * constructor`다 — 유일한 생성 경로는 [decideDetailFetch]이고, 상세 조회 port 서명이 이
 * 값을 인자로 요구해(위협 모델 방어 (h)) 술어를 거치지 않은 호출이 컴파일되지 않는다.
 */
sealed interface DetailFetchDecision {
    @ConsistentCopyVisibility
    data class Fetch internal constructor(
        val noticeId: NoticeId,
        /**
         * 공고 키 해시 hex — **호출부가 이미 지은 값**이다. 어댑터가 호출 원장에 줄을 쓸 때
         * 필요하고, 도메인은 sha256 을 계산하지 않는다(architecture 게이트). 해시를 짓는 자리는
         * workflow 하나이므로 규칙이 두 벌이 되지 않는다.
         */
        val noticeKeyHash: String,
    ) : DetailFetchDecision {
        init {
            // 형태를 **값이 들어오는 자리**에서 닫는다 — 원장까지 흘러간 뒤에 잡으면 그 사이의
            // 어댑터는 이미 그 문자열을 URI·로그에 실었을 수 있다.
            require(NOTICE_KEY_HEX.matches(noticeKeyHash)) { NOTICE_KEY_HEX_MESSAGE }
        }
    }

    data class Skip(
        val reason: DetailFetchSkipReason,
    ) : DetailFetchDecision
}

/**
 * 「무엇을 언제 다시 조회할 가치가 있는가」의 값들 — age-gate·recheck-gate 시간(legacy 기본 24h/48h)과
 * 축 재호출 상한. 전부 정책 데이터다(매직넘버 금지).
 */
data class DetailFetchGates(
    val ageGateHours: Long,
    val recheckGateHours: Long,
    /**
     * 한 (공고, 축)을 **일시 실패로 다시 부를 횟수 상한**(D-6G2d-8 ⓒ). 앞 판에는 상한이 없어, 구조적
     * 으로 실패하는 축이 매 실행 승인 호출을 다시 태우고도 같은 답을 받았다 — 실제로 나간 호출 수와
     * 상한이 어긋나는 D-6G-65 의 항목이다. 상한에 닿은 축은 확정으로 접고, 추출이 그 공고를
     * `incomplete_axis` 로 공시한다.
     *
     * **기본값이 없다**: 상한을 잊은 배선이 「상한 없음」으로 조용히 돌지 않는다. 이 값이 여기 있는
     * 이유는 이것이 조회 가치 술어의 값이고, 수집 use case 가 **읽을 수 있는** 유일한 정책 자리이기
     * 때문이다 — `KonepsCollectionPolicyData` 는 그 패키지에서 통과 전용이다(구조 게이트가 멤버 접근을
     * 막는다, D-6F8-1 우회 1). 그 금지는 옳다: 정책의 원문 키를 use case 가 들여다볼 자리를 주지 않는다.
     *
     * 하한(1 이상)은 **이 생성자**가 본다(cr r4 ④ — D-6G2d-18 의 「쓰는 자리 하나로」를 뒤집는다).
     * 정책이 서는 시점이 첫 호출보다 이르므로, 여기서 막으면 잘못된 상한으로 **호출이 한 번도 나가지
     * 않는다**. 읽는 자리에 두면 그 앞의 배선·표본 선택이 이미 돌아 있고, 형제 필드의 하한과 같은
     * 자리에 없어 한쪽만 보는 판이 된다.
     */
    val axisRetryLimit: Int,
    /**
     * 사전 거르기의 **어휘와 순서**(D-16A1-1·5). 여기 있는 이유는 형제 셋과 같다 — 이것이 조회 가치
     * 술어의 값이고, 수집 use case 가 읽을 수 있는 유일한 정책 자리다(`KonepsCollectionPolicyData` 는
     * 그 패키지에서 통과 전용이고 그 금지는 옳다).
     *
     * **기본값이 없다**(형제 `axisRetryLimit` 과 같은 규율) — 어휘를 잊은 배선이 「표가 비었다」로
     * 조용히 돌면 등식 게이트가 재는 것이 출하 경로와 무관해진다. 거르기의 **꺼짐은 이 표가 아니라**
     * [AwardMethodAxis.NotConsulted] 선언이 말한다: 표를 비우는 길을 두면 꺼짐이 두 가지 모양이 되고
     * 그중 하나는 게이트가 보지 못한다.
     */
    val awardMethodPrefilter: AwardMethodPrefilterPolicy,
) {
    init {
        require(ageGateHours >= 0) { "ageGateHours는 음수일 수 없다: $ageGateHours" }
        require(recheckGateHours >= 0) { "recheckGateHours는 음수일 수 없다: $recheckGateHours" }
        require(axisRetryLimit >= 1) { AXIS_RETRY_LIMIT_MINIMUM }
    }
}

/**
 * 재호출 상한의 하한 — 상한 N 은 **N 번째 일시 실패에서 확정**한다(N=1 이면 첫 실패에 확정). 0 이면
 * 첫 일시 실패가 그 축을 버리므로 「상한 없음」이 아니라 「재호출 없음」이고, 그 값을 정책으로 두는
 * 길은 열지 않는다.
 */
internal const val AXIS_RETRY_LIMIT_MINIMUM = "재호출 상한은 1 이상이어야 한다 — N 번째 일시 실패에서 확정한다"

/**
 * 조회 가치 술어(⑪) — 순수 함수. 이미 저장돼 있으면 [DetailFetchSkipReason.AlreadyHeld],
 * 사전 등록 규칙 표의 낙찰방법 사유에 걸리면 [DetailFetchSkipReason.InstitutionallyExcluded],
 * 개찰 후 age-gate 미만이면 [DetailFetchSkipReason.AgeGateNotPassed], recheck-gate 미만이면
 * [DetailFetchSkipReason.RecheckGateNotPassed], 그 외에는 [DetailFetchDecision.Fetch]다
 * (gate를 넘긴 뒤 정확히 1회 — recheck-gate가 다음 창을 정한다, COL-03 acceptance).
 *
 * **제도 거르기의 자리는 「이미 받음」 뒤이고 두 창 앞이다**(계약 갱신 ①). 뒤인 이유: 이미 받은 축은
 * 백오프가 아니라 이어 돌기의 정상 결론이고 회계가 세지 않는다 — 앞에 두면 그 축들이 거르기 계수로
 * 들어와 **계수가 수집 이력에 따라 달라진다**. 앞인 이유: 두 창은 「아직 부를 때가 아니다」라는 일시적
 * 사실이고 제도 사유는 영구적이다 — 창이 먼저 발화하면 영구 사실이 일시 사유로 계수된다.
 */
fun decideDetailFetch(
    noticeId: NoticeId,
    noticeKeyHash: String,
    alreadyHeld: Boolean,
    openingObservedAt: Instant?,
    lastCheckedAt: Instant?,
    now: Instant,
    gates: DetailFetchGates,
    institutionalAxis: InstitutionalAxis,
): DetailFetchDecision {
    val ageGateUntil = openingObservedAt?.plus(Duration.ofHours(gates.ageGateHours))
    val recheckUntil = lastCheckedAt?.plus(Duration.ofHours(gates.recheckGateHours))
    val exclusion = institutionalExclusionOf(institutionalAxis, gates.awardMethodPrefilter)
    return when {
        alreadyHeld -> {
            DetailFetchDecision.Skip(DetailFetchSkipReason.AlreadyHeld)
        }

        exclusion != null -> {
            DetailFetchDecision.Skip(DetailFetchSkipReason.InstitutionallyExcluded(exclusion))
        }

        ageGateUntil != null && now.isBefore(ageGateUntil) -> {
            DetailFetchDecision.Skip(DetailFetchSkipReason.AgeGateNotPassed(ageGateUntil))
        }

        recheckUntil != null && now.isBefore(recheckUntil) -> {
            DetailFetchDecision.Skip(DetailFetchSkipReason.RecheckGateNotPassed(recheckUntil))
        }

        else -> {
            DetailFetchDecision.Fetch(noticeId, noticeKeyHash)
        }
    }
}

/** [QualificationFetchDecision.Skip]의 사유(D-3B2-5 (a), COL-04). */
sealed interface QualificationFetchSkipReason {
    /** 업종제한 플래그(`indstrytyLmtYn`)가 `N` — 서브콜 자체가 쿼터 낭비다(COL-04 acceptance 첫째). */
    data object NoRestriction : QualificationFetchSkipReason
}

/**
 * 「자격 원문을 조회할 가치가 있는가」라는 도메인 판단(D-3B2-5 (a) 승인, 3B-2 scope.md ④) —
 * [DetailFetchDecision]과 같은 형태(3A ⑪). [Fetch]는 `internal constructor`다 — 유일한 생성
 * 경로는 [decideQualificationFetch]이고, `DocumentSourcePort.fetchQualificationText`의 서명이
 * 이 값을 인자로 요구해 술어를 거치지 않은 호출이 컴파일되지 않는다(위협 모델 방어 (a),
 * 우회 후보 (4)).
 */
sealed interface QualificationFetchDecision {
    @ConsistentCopyVisibility
    data class Fetch internal constructor(
        val noticeId: NoticeId,
    ) : QualificationFetchDecision

    data class Skip(
        val reason: QualificationFetchSkipReason,
    ) : QualificationFetchDecision
}

/**
 * 업종제한여부(`indstrytyLmtYn`, §1.9.5)의 **선언**(M17/17I D-3) — 값이 아니라 선언인 이유는
 * 형제 [AwardMethodAxis] 와 같다: 「묻지 않았다」·「칸이 비었다」·「값」이 불리언 하나로 접히면
 * 그 구별이 사라진 자리가 곧 **모름을 제외로 접는** 자리다.
 *
 * - [NotCollected] — **오늘의 값이다.** 그 칸은 M17/17I 가 **등재했지만**(P-17, 2026-12-04) 저장
 *   투영(`payload_fields`)은 등재 **뒤에 수집한** 공고에만 그 칸을 갖는다 — 이미 저장된 공고에는
 *   영원히 없다. 그 칸을 읽어 서브콜을 생략하는 일과 옛 공고의 백필은
 *   `OPEN-17I-RESTRICTION-FLAG-READ` 가 받는다(vr r1 L-2 — 앞 판이 적은
 *   `OPEN-17I-FIELD-CONTRACT-REGISTRATION` 은 capability map 에 서지 않았고 P-17 로 닫혔다).
 * - [NoFlag] — 등재된 뒤, 행은 있고 그 칸이 비었다. 처방은 원천 품질 쪽이다.
 * - [Restricted]·[NotRestricted] — 공고 시점의 값. 해석(`Y`/`N` → 어느 갈래)은 **호출부**가 한다.
 *
 * 넷 가운데 [NotRestricted] **하나만** 조회를 생략한다 — 나머지 셋은 **조회한다**(fail-open 방향이
 * 쿼터를 쓰는 쪽이고 판정을 틀리는 쪽이 아니다).
 */
sealed interface IndustryRestrictionAxis {
    data object NotCollected : IndustryRestrictionAxis

    data object NoFlag : IndustryRestrictionAxis

    data object Restricted : IndustryRestrictionAxis

    data object NotRestricted : IndustryRestrictionAxis
}

/**
 * 조회 가치 술어(D-3B2-5 (a)) — 순수 함수. [restriction] 이 [IndustryRestrictionAxis.NotRestricted]
 * 일 때만 서브콜 0회(`Skip(NoRestriction)`)다 — 「제한 없음」을 조회 실패가 아니라 조회 자체를
 * 생략하는 이유로 다룬다(COL-04 「제한 없음」과 「수집 실패」의 구분과는 다른 축 — 이쪽은 호출 전
 * 판단).
 *
 * **소진 `when` 이다** — 선언이 하나 늘면 컴파일이 이 자리를 가리킨다. 기본값을 두지 않는 것도
 * 같은 사유다: 「모름」을 쥔 호출부가 아무 값이나 고르는 길을 주지 않는다.
 */
fun decideQualificationFetch(
    noticeId: NoticeId,
    restriction: IndustryRestrictionAxis,
): QualificationFetchDecision =
    when (restriction) {
        IndustryRestrictionAxis.NotRestricted -> {
            QualificationFetchDecision.Skip(QualificationFetchSkipReason.NoRestriction)
        }

        IndustryRestrictionAxis.NotCollected,
        IndustryRestrictionAxis.NoFlag,
        IndustryRestrictionAxis.Restricted,
        -> {
            QualificationFetchDecision.Fetch(noticeId)
        }
    }
