package bidvector.workflow.evaluation

import bidvector.procurement.BusinessDivision
import bidvector.procurement.Notice
import bidvector.sharedkernel.Rate
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.IsoFields
import java.util.Locale

/**
 * 표본 충족 관문의 문턱(M16/16B D-2 ⓕ) — **사본 상수가 아니다.** 값은 M8 채점이 쓰는 그 원천
 * (`ml-engine/policy/strategy-backtest-v2.yaml`)에서 읽어 이 타입으로 들어온다. 그래서 이 파일에는
 * 483·3·7 이 없다 — 두 자리에 적으면 한쪽만 움직이는 날 계기판이 관문과 다른 수를 낸다.
 *
 * **네 칸이다**(vr F1 · cr M-1 뒤). 관문의 창 선택은 행 수 하나가 아니라 **둘**이다:
 * `plan_backtest_windows` 가 창마다 `history = 개찰일 < 창 시작 − embargo` 를 요구하고 비면
 * `NO_HISTORY` 로 **그 창을 뺀다**. 그 규칙을 모르는 계수는 관문을 **체계적으로 이르게** 통과로
 * 낸다(지금 정책에서 가장 이른 창 둘은 데이터와 무관하게 빠진다). 그래서 `window.days` 와
 * `window.embargo_days` 도 같은 파일에서 읽어 [SampleGaugeCounts.windowsWithHistory] 가 그 규칙을 진다.
 */
data class SampleGateThreshold(
    val minWindowRows: Int,
    val minWindowCount: Int,
    val windowDays: Int,
    val embargoDays: Int,
) {
    init {
        require(minWindowRows > 0) { "창당 행 하한은 양수여야 한다: $minWindowRows" }
        require(minWindowCount > 0) { "최소 창 수는 양수여야 한다: $minWindowCount" }
        require(windowDays > 0) { "창 폭은 양수여야 한다: $windowDays" }
        // embargo 0 은 「금지 기간 없음」이라는 **뜻 있는 값**이다 — 양수를 요구하면 그 정책을 거부한다.
        require(embargoDays >= 0) { "embargo 일수는 음수일 수 없다: $embargoDays" }
    }
}

/**
 * 창의 축 — **개찰 주**다(계약 갱신 ①). 관문의 창은 개찰일로 자르고(`windows.py` 의
 * `_calendar_windows(opened_days, …)`) `min_window_rows` 가 그 창의 행 수에 걸린다. 공고일은
 * canonical `notice` 에 칸이 없고 관문의 분모도 아니다.
 *
 * 표기는 ISO 주(`YYYY-Www`)이고 **주 기준 연도**를 쓴다 — 달력 연도로 적으면 연말 주가 두
 * 자리로 갈린다(1월 1일이 전해의 53주인 해가 있다). 16A 의 주 표기(`date '+%G-W%V'`)와 같은 어휘다.
 */
@ConsistentCopyVisibility
data class OpeningWeek private constructor(
    val label: String,
    /** 그 주의 월요일 — 관문의 이력 요구(`창 시작 − embargo`)가 이 날짜를 받는다. */
    val start: LocalDate,
) : Comparable<OpeningWeek> {
    override fun compareTo(other: OpeningWeek): Int = start.compareTo(other.start)

    companion object {
        /** 이 축의 창 폭 — ISO 주라 7 이다. 정책의 `window.days` 가 이 수와 다르면 축이 어긋난다. */
        const val DAYS: Int = 7

        fun of(openedOn: LocalDate): OpeningWeek {
            val monday = openedOn.minusDays((openedOn.dayOfWeek.value - 1).toLong())
            return OpeningWeek(
                // **`Locale.ROOT`** — 기본 로케일을 쓰면 비라틴 숫자 로케일에서 ISO 라벨이 깨진다(cr L-6).
                label =
                    "%04d-W%02d".format(
                        Locale.ROOT,
                        monday.get(IsoFields.WEEK_BASED_YEAR),
                        monday.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR),
                    ),
                start = monday,
            )
        }
    }
}

/**
 * 업종 코드 채움률의 분모 축(D-2 ⓒ) — 업무 대분류 넷 + 「대분류 없음」. 닫힌 열거라 소진 `when`
 * 이 새 값에서 컴파일로 자리를 가리킨다.
 */
enum class DivisionAxis {
    GOODS,
    SERVICE,
    CONSTRUCTION,
    FOREIGN,

    /** 대분류가 비어 있다 — 옛 행은 그 칸이 `null` 이다(V17 이 열을 더한 뒤의 재수집이 채운다). */
    UNKNOWN,
    ;

    companion object {
        fun of(division: BusinessDivision?): DivisionAxis =
            when (division) {
                BusinessDivision.GOODS -> GOODS
                BusinessDivision.SERVICE -> SERVICE
                BusinessDivision.CONSTRUCTION -> CONSTRUCTION
                BusinessDivision.FOREIGN -> FOREIGN
                null -> UNKNOWN
            }
    }
}

/**
 * 표본 자격 통과율 — 분모(판정한 행 수)가 0 이면 **값이 없다**. 0 이나 1 로 접지 않는다
 * (v2-지침서 §4 — 모르는 값을 지어내지 않는다).
 */
sealed interface EligibleRate {
    data class Measured(
        val rate: Rate,
    ) : EligibleRate

    data object Unmeasurable : EligibleRate
}

/**
 * 승격 행 하나의 관측 — 조용한 drop 없이 세 갈래를 값으로 나른다([SampleEligibilityOutcome] 과
 * 같은 처방).
 */
sealed interface SampleGaugeObservation {
    /**
     * 승격은 됐으나 공고 상세가 없다(D-2 ⓔ) — 16A0 이 실측한 「승격 수 ≠ 상세가 찬 공고 수」의
     * 그 축이다. 자격을 재지 못한 행이므로 통과율의 분모에 들지 않는다.
     */
    data object NoticeAbsent : SampleGaugeObservation

    /**
     * 스캔과 복원 사이에 개찰 행이 사라졌다 — [NoticeAbsent] 와 **다른 축**이다(경합이지 데이터
     * 공백이 아니다). 둘을 한 칸으로 접으면 「상세가 안 왔다」와 「동시에 지웠다」가 같은 수가 된다.
     */
    data object OpeningVanished : SampleGaugeObservation

    data class Judged(
        val notice: Notice,
        val outcome: SampleEligibilityOutcome,
    ) : SampleGaugeObservation
}

/**
 * 계기판 계수(D-2 ⓐ~ⓕ) — 창 수학은 [threshold] 와 함께 여기서 선다.
 *
 * **합계 항등식을 생성자가 진다**: 승격 행 수는 세 갈래의 합이다. `require` 로 닫으면 칸 하나를
 * 빼먹은 누산을 어느 호출부도 지을 수 없다(불법 상태를 타입으로 차단).
 */
data class SampleGaugeCounts(
    val promotedRows: Int,
    val noticeAbsent: Int,
    val openingVanished: Int,
    val eligible: Int,
    val excluded: Map<SampleExclusionReason, Int>,
    val weekSizes: Map<OpeningWeek, Int>,
    val divisionNotices: Map<DivisionAxis, Int>,
    val divisionWithCategoryCode: Map<DivisionAxis, Int>,
    /**
     * 자격을 통과한 표본 가운데 **가장 이른 개찰일** — 관문의 이력 요구가 이 한 값으로 선다
     * (「창 시작 − embargo 보다 이른 행이 하나라도 있는가」 ⟺ 「최소 개찰일이 그보다 이른가」).
     */
    val earliestOpenedOn: LocalDate?,
    val threshold: SampleGateThreshold,
) {
    init {
        require(promotedRows == noticeAbsent + openingVanished + judged) {
            "승격 행 수가 세 갈래의 합과 다르다: $promotedRows ≠ $noticeAbsent + $openingVanished + $judged"
        }
        require((earliestOpenedOn != null) == (eligible > 0)) {
            "자격 통과 수와 가장 이른 개찰일이 어긋난다: eligible=$eligible earliestOpenedOn=$earliestOpenedOn"
        }
    }

    /** 자격을 **잰** 행 수 — 공고가 없어 재지 못한 행은 들지 않는다. */
    val judged: Int get() = eligible + excluded.values.sum()

    val eligibleRate: EligibleRate
        get() =
            if (judged == 0) {
                EligibleRate.Unmeasurable
            } else {
                EligibleRate.Measured(
                    Rate.ofFraction(
                        BigDecimal(eligible).divide(BigDecimal(judged), ELIGIBLE_RATE_SCALE, RoundingMode.HALF_UP),
                    ),
                )
            }

    /**
     * 관문이 **고를 수 있는** 창 — 그 주 시작 `− embargo` 보다 이른 자격 통과 개찰 행이 **하나라도**
     * 있는 주다(`plan_backtest_windows` 의 `NO_HISTORY` 규칙). 가장 이른 주들이 자연히 빠진다 —
     * 지금 정책(`window.days 7` · `embargo_days 7`)에서는 둘이지만 **그 수를 박지 않는다**: 정책이
     * 바뀌면 이 술어가 따라 움직인다.
     */
    val windowsWithHistory: Map<OpeningWeek, Int>
        get() {
            val earliest = earliestOpenedOn ?: return emptyMap()
            val embargo = threshold.embargoDays.toLong()
            return weekSizes.filterKeys { week -> earliest < week.start.minusDays(embargo) }
        }

    /** 관문 후보인 창의 수 — [weekSizes] 보다 작다(이력이 없는 앞 창이 빠진다). */
    val candidateWeeks: Int get() = windowsWithHistory.size

    /** 문턱을 넘은 **후보** 창의 수 — 관문은 이 수가 [SampleGateThreshold.minWindowCount] 에 닿는지를 본다. */
    val qualifyingWeeks: Int get() = windowsWithHistory.values.count { it >= threshold.minWindowRows }

    val largestWeek: Int get() = weekSizes.values.maxOrNull() ?: 0

    /**
     * 관문까지 **남은 표본 수**(D-2 ⓕ) — 가장 큰 창 [SampleGateThreshold.minWindowCount] 개의
     * 부족분 합이다. 창이 모자라면 없는 창은 0 에서 시작하므로 「창을 더 모아야 한다」도 수로 보인다.
     * 넘친 창의 잉여는 다른 창을 메우지 않는다(관문이 창 단위라 그 이전이 성립하지 않는다).
     */
    val gateRemaining: Int
        get() {
            val top = windowsWithHistory.values.sortedDescending().take(threshold.minWindowCount)
            val padded = top + List(threshold.minWindowCount - top.size) { 0 }
            return padded.sumOf { (threshold.minWindowRows - it).coerceAtLeast(0) }
        }

    /**
     * **추정** 통과다 — 이력 요구([windowsWithHistory])까지 넣었지만 계기판의 창은 여전히 관문의
     * 창과 **같지 않다**(알려진 제한): 백테스트는 블록을 가장 이른 개찰일에 **정박**시키고(계기판은
     * ISO 주 경계로 자른다) 자기 제외(시행일 경계·밴드 밖·낙찰방법)를 **먼저** 걸고 센다.
     * 16F 를 여는 것은 이 칸이 참이 된 뒤 **실제 백테스트의 판정**이다.
     */
    val gateEstimatedPass: Boolean get() = gateRemaining == 0
}

/**
 * 계기판 누산기(D-5) — 행을 흘려 받고 **축의 수**만 보유한다(창·사유·대분류). 행 수가 두 배가
 * 되어도 보유 항목 수는 같다. 전건을 리스트로 올리지 않는 것이 이 타입의 요점이다.
 */
class SampleGaugeTally(
    private val threshold: SampleGateThreshold,
) {
    private var promotedRows = 0
    private var noticeAbsent = 0
    private var openingVanished = 0
    private var eligible = 0
    private var earliestOpenedOn: LocalDate? = null
    private val excluded = mutableMapOf<SampleExclusionReason, Int>()
    private val weekSizes = mutableMapOf<OpeningWeek, Int>()
    private val divisionNotices = mutableMapOf<DivisionAxis, Int>()
    private val divisionWithCategoryCode = mutableMapOf<DivisionAxis, Int>()

    fun add(observation: SampleGaugeObservation) {
        promotedRows += 1
        when (observation) {
            SampleGaugeObservation.NoticeAbsent -> noticeAbsent += 1
            SampleGaugeObservation.OpeningVanished -> openingVanished += 1
            is SampleGaugeObservation.Judged -> judge(observation)
        }
    }

    fun snapshot(): SampleGaugeCounts =
        SampleGaugeCounts(
            promotedRows = promotedRows,
            noticeAbsent = noticeAbsent,
            openingVanished = openingVanished,
            eligible = eligible,
            excluded = excluded.toMap(),
            weekSizes = weekSizes.toMap(),
            divisionNotices = divisionNotices.toMap(),
            divisionWithCategoryCode = divisionWithCategoryCode.toMap(),
            earliestOpenedOn = earliestOpenedOn,
            threshold = threshold,
        )

    private fun judge(observation: SampleGaugeObservation.Judged) {
        val axis = DivisionAxis.of(observation.notice.businessDivision)
        divisionNotices.increment(axis)
        if (observation.notice.businessCategory != null) {
            divisionWithCategoryCode.increment(axis)
        }
        when (val outcome = observation.outcome) {
            is SampleEligibilityOutcome.Eligible -> {
                eligible += 1
                val openedOn = outcome.sample.openedOn
                weekSizes.increment(OpeningWeek.of(openedOn))
                // 관문의 이력 요구가 이 한 값으로 선다 — 행을 모아 두지 않는다(D-5).
                earliestOpenedOn = listOfNotNull(earliestOpenedOn, openedOn).min()
            }

            is SampleEligibilityOutcome.Excluded -> {
                excluded.increment(outcome.reason)
            }
        }
    }
}

/**
 * 계수 한 칸 올리기 — `Map.merge(k, 1, Int::plus)` 를 쓰지 않는다. 그 함수의 셋째 인자가
 * `java.util.function.BiFunction` 이라 `workflow` 모듈의 **바깥 참조 패키지**가 하나 늘고, 그 축은
 * 기본 거부다(D-6G2b-22). 계수 하나를 올리려고 모듈의 참조 표면을 넓힐 이유가 없다.
 */
private fun <K> MutableMap<K, Int>.increment(key: K) {
    this[key] = (this[key] ?: 0) + 1
}

/**
 * 통과율의 표기 척도 — 만분율이다. 관문 판정에 들어가는 값이 아니라 **사람이 읽는 칸**이고,
 * 척도를 고정하지 않으면 로그 한 줄에 20자리가 실린다.
 *
 * **공개인 사유**(cr L-2): [Rate] 는 생성에서 `stripTrailingZeros()` 를 걸어 1/2 을 `0.5` 로,
 * 전부 통과를 `1` 로 만든다 — 그래서 「고정」은 값이 아니라 **내보낼 때** 서야 하고, 줄을 짓는
 * 자리가 같은 척도를 써야 그 말이 참이 된다.
 */
const val ELIGIBLE_RATE_SCALE: Int = 4
