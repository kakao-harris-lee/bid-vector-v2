package bidvector.workflow.suggestion

import bidvector.sharedkernel.Currency
import bidvector.sharedkernel.export

/**
 * 제안 목록의 **표시 순서**(M18/18C D-12 · D-13) — 요청이 고를 수 있는 값 전부다.
 *
 * [DEADLINE_SOON] 은 **원천의 순서 그대로**다. 그 갈래에서 목록을 다시 늘어놓지 않는다 — 「기본은
 * 지금 순서」가 비교자의 성질이 아니라 **다시 정렬하지 않는다는 사실**로 서야, 꼬리 정렬을 옮기는
 * 변경이 기본 갈래를 조용히 바꾸지 못한다.
 */
enum class SuggestionOrder {
    /** 마감 임박 순 — 후보 원천의 결정적 순서 그대로다. */
    DEADLINE_SOON,

    /** 기초금액 큰 순. */
    BASE_AMOUNT_DESC,

    /** 기초금액 작은 순. */
    BASE_AMOUNT_ASC,
    ;

    companion object {
        /** 요청이 순서를 말하지 않았을 때의 값 — **기본을 고르는 자리는 여기 하나**다. */
        val DEFAULT: SuggestionOrder = DEADLINE_SOON

        /**
         * 어휘 밖 값은 `null` — 기본값으로 접지 않는다(그것이 곧 어휘를 지어내는 길이다,
         * `RequestValues.enumOf` 와 같은 규율). 거부를 400 으로 옮기는 것은 호출부의 일이다.
         */
        fun of(raw: String): SuggestionOrder? = entries.firstOrNull { it.name == raw }
    }
}

/**
 * 표시 상한을 적용하기 **전** 제안 목록을 그 순서로 늘어놓는다(D-13) — `take` 앞이 이 함수의 자리다.
 * 상한 안에서만 다시 늘어놓으면 「금액 큰 순」이 거짓이 된다.
 *
 * **정렬은 거르지 않는다** — 금액이 없거나 통화가 원이 아닌 건도 목록에 남고 뒤에서 기본 순서를
 * 지킨다. 순서를 바꿨는데 건수가 변하면 그것은 정렬이 아니다.
 */
internal fun List<Suggestion>.inDisplayOrder(order: SuggestionOrder): List<Suggestion> =
    when (order) {
        SuggestionOrder.DEADLINE_SOON -> this
        SuggestionOrder.BASE_AMOUNT_DESC -> sortedWith(baseAmountOrder(descending = true))
        SuggestionOrder.BASE_AMOUNT_ASC -> sortedWith(baseAmountOrder(descending = false))
    }

/**
 * **표시 순서이며 산술·판정에 쓰지 않는다**(D-12).
 *
 * 커널의 금액 비교(`compareKnownVat`)를 쓰지 않는 이유는 그것이 **공고 두 건에 대해 언제나 「알 수
 * 없음」**이기 때문이다: 공고 기초금액의 과세 구분은 필드 계약이 「모름」으로 고정하고, 그 비교의
 * 전건(`sameKnownVat`)은 「모름」을 자기끼리도 같지 않다고 본다. 그래서 그 경로로는 아무것도 정렬되지
 * 않는다. 또 그 비교는 **부분**이라(성립하지 않는 쌍이 있다) 전순서를 요구하는 정렬에 줄 수 없다.
 *
 * 이 비교자가 보는 것은 **응답이 싣는 그 금액의 원 값** 하나다. 과세 구분·출처로 묶지 않는다 — 묶으면
 * 「큰 순」이 목록 중간에서 다시 시작해 화면이 틀려 보인다. 그 대신 **판정에 쓰지 않는다**는 경계를
 * 이 파일의 `private` 가 진다: 모듈 밖에도, 같은 모듈의 다른 파일에도 이 비교자가 보이지 않는다.
 *
 * **전순서다.** 키는 (금액 유무, 금액, 마감, 공고번호, 차수) 이고 마지막 둘은 공고의 신원이라 동률이
 * 없다 — 같은 입력의 순서가 입력 순서에 달리지 않는다.
 */
private fun baseAmountOrder(descending: Boolean): Comparator<Suggestion> =
    Comparator { left, right ->
        val leftWon = left.displayAmountWon()
        val rightWon = right.displayAmountWon()
        when {
            leftWon == null && rightWon == null -> TIE_BREAK.compare(left, right)
            leftWon == null -> AFTER
            rightWon == null -> BEFORE
            leftWon != rightWon -> if (descending) rightWon.compareTo(leftWon) else leftWon.compareTo(rightWon)
            else -> TIE_BREAK.compare(left, right)
        }
    }

/**
 * 동률을 깨는 꼬리 — 후보 원천의 정렬 축과 **같은 셋**이다(마감 · 공고번호 · 차수). 그래서 금액이 같은
 * 건들의 상대 순서가 기본 갈래와 같다.
 */
private val TIE_BREAK: Comparator<Suggestion> =
    Comparator { left, right ->
        val byDeadline = compareDeadline(left, right)
        if (byDeadline != 0) return@Comparator byDeadline
        val leftId = left.notice.id
        val rightId = right.notice.id
        val byNumber = leftId.number.value.compareTo(rightId.number.value)
        if (byNumber != 0) byNumber else leftId.round.value.compareTo(rightId.round.value)
    }

/** 마감이 없는 건은 뒤다(`NULLS LAST` — 공고 검색의 정렬 관례와 같다). 후보는 마감이 있어야 후보다. */
private fun compareDeadline(
    left: Suggestion,
    right: Suggestion,
): Int {
    val leftAt = left.notice.deadlineAt
    val rightAt = right.notice.deadlineAt
    return when {
        leftAt == null && rightAt == null -> 0
        leftAt == null -> AFTER
        rightAt == null -> BEFORE
        else -> leftAt.compareTo(rightAt)
    }
}

/**
 * 정렬 키로 쓰는 금액 — 응답이 싣는 그 값이고(`NoticeSummaryResponse.baseAmountWon`), **통화가 원인
 * 건에 한해** 정렬 키가 된다. 두 자리가 같은 값을 읽는 것은 아니다: 응답은 통화와 무관하게 그 수를
 * 싣고 통화를 별 칸으로 내지만, 정렬 쪽은 한 겹 더 좁아 원이 아닌 건을 `null` 로 떨군다 — 다른
 * 통화의 수를 원과 한 줄에 세우면 화면이 거짓이 된다(cr r1 LOW-4 가 그 괄호를 정정했다).
 */
private fun Suggestion.displayAmountWon(): Long? =
    notice.baseAmount
        ?.amount
        ?.export()
        ?.takeIf { it.currency == Currency.KRW }
        ?.won

private const val BEFORE = -1
private const val AFTER = 1
