package bidvector.adapters.evaluation

import bidvector.workflow.evaluation.CandidatePrefilter
import bidvector.workflow.evaluation.PrefilterClause
import bidvector.workflow.evaluation.PrefilterSource

/**
 * 사전 거르기([CandidatePrefilter]) → SQL 식(M17/17B E-1·E-2) — **비교만** 한다.
 *
 * 조립 규칙도 깎기의 공백 어휘도 여기 없다. 식이 하는 일은 「도메인이 낸 낱말이 이 칸의 **접힌**
 * 값 안에 부분문자열로 있는가」 하나다. 그 하나로 「도메인 통과 ⟹ 질의 통과」가 서는 근거는
 * [CandidatePrefilter] 의 KDoc(조각 갈음 · 깎기·접기가 부분문자열을 지킴)에 있다.
 *
 * **`LIKE` 를 쓰지 않는다**(E-2). [SUBSTRING_PREDICATE] 가 쓰는 `position(… IN …)` 은 와일드카드를
 * 해석하지 않으므로 `%`·`_`·백슬래시가 든 낱말도 **문자 그대로** 비교된다 — 이스케이프 규칙을
 * 지어낼 자리가 없다. 낱말은 전부 바인드 인자로 가고(배열 하나로 묶어 보낸다) SQL 문면에 값이
 * 실리지 않는다 — 그래서 계정의 감시 낱말이 로그·예외 문면에 새지 않는다(E-8).
 */
internal object CandidatePrefilterSql {
    /**
     * 접기 쌍 — **손으로 적지 않는다.** 두 문자열을 글자 범위에서 만들어 옮겨 적다 한 글자가
     * 빠지는 꼴(그러면 질의가 도메인보다 덜 접어 조용히 좁아진다)을 없앤다. 이 쌍을 `translate`
     * 에 주면 `'A'..'Z'` 만 내리는 per-char 사상이 되어 도메인 접기와 같은 함수다 — 그 사실은
     * `CandidatePrefilterTest` 가 공개 API 로 잠근다. `lower()` 는 **쓰지 않는다**: 비-ASCII 를
     * 함께 내리고 일부 글자에서 길이까지 바꿔 도메인 접기와 갈린다.
     */
    private val ASCII_UPPER = ('A'..'Z').joinToString(separator = "")
    private val ASCII_LOWER = ('a'..'z').joinToString(separator = "")

    /** `null` 칸은 빈 문자열로 접힌다 — 빈 낱말은 유도가 이미 거절했으므로 아무것도 맞지 않는다. */
    private fun folded(column: String): String = "translate(coalesce($column, ''), '$ASCII_UPPER', '$ASCII_LOWER')"

    private val FOLDED_TERM = "translate(t, '$ASCII_UPPER', '$ASCII_LOWER')"

    /**
     * 칸 이름 — 소진 `when` 이다. 감시 입력 원천이 늘면 여기서 멈춘다. 저장 열 이름을 아는 것은
     * 어댑터의 일이고(`workflow` 는 모른다) 그 번역이 이 표 하나다.
     */
    private fun columnOf(source: PrefilterSource): String =
        when (source) {
            PrefilterSource.NOTICE_TITLE -> "notice_title"
            PrefilterSource.BUSINESS_CATEGORY_LABEL -> "business_category_label"
            PrefilterSource.BUSINESS_CATEGORY_CODE -> "business_category_code"
            PrefilterSource.BUSINESS_DIVISION -> "business_division"
            PrefilterSource.SERVICE_DIVISION -> "service_division"
            PrefilterSource.MAIN_CONSTRUCTION_TYPE -> "main_construction_type"
            PrefilterSource.DEMAND_AGENCY_NAME -> "demand_agency_name"
            PrefilterSource.NOTICE_AGENCY_NAME -> "notice_agency_name"
        }

    private fun substringPredicate(source: PrefilterSource): String =
        "position($FOLDED_TERM IN ${folded(columnOf(source))}) > 0"

    /**
     * **업무구분 코드 칸만의 가드** — 이 칸은 복원이 `CategoryCode.of` → `normalizeCategoryKey`
     * 로 **글자 전수 소문자화**(유니코드)를 더 걸기 때문에, ASCII 만 내리는 `translate` 가 도메인
     * 보다 **덜 접는다**. 그 차이는 칸에 비-ASCII 대소문자 글자가 있을 때만 생기므로(예: 켈빈
     * 기호는 Java 가 `k` 로 내리고 `translate` 는 그대로 둔다) 그때는 **묻지 않고 남긴다** —
     * 넉넉한 쪽으로 물러나는 것이 이 slice 의 안전한 실패 방향이다.
     *
     * 판정은 UTF-8 에서 **바이트 길이 ≠ 글자 길이** ⟺ 비-ASCII 가 있다는 등식으로 한다(정규식·
     * 로케일을 끌어들이지 않는다). 걸음 1 실측에서 이 가드가 무는 행은 0 이었다.
     *
     * **전제: 서버 인코딩이 UTF-8 이다**(cr L-5). 단일바이트 인코딩(`SQL_ASCII`·`LATIN1`)에서는
     * `octet_length` 와 `length` 가 **늘 같아** 이 가드가 한 번도 발화하지 않고, 그러면 E-13 이
     * 유일한 예외로 든 이 칸에서 함의가 깨진다. 그 전제를 `JdbcCandidatePrefilterEqualityTest` 가
     * `SHOW server_encoding` 으로 단언하고(test DB), 운영 DB 의 확인은 runbook §14.5 의 운영자
     * 걸음이다 — 이 slice 는 운영 DB 를 만지지 않는다.
     */
    private const val CATEGORY_CODE_NON_ASCII =
        "octet_length(coalesce(business_category_code, '')) <> length(coalesce(business_category_code, ''))"

    /**
     * 절 하나의 식 — 낱말 배열 **하나**를 바인드하고 그 안에서 칸들에 OR 로 묻는다. 낱말마다 칸마다
     * 따로 바인드하면 인자 수가 곱으로 늘고 문면이 전략의 꼴을 드러낸다.
     */
    private fun expressionOf(clause: PrefilterClause): String {
        val perSource = clause.sources.sorted().joinToString(separator = " OR ", transform = ::substringPredicate)
        val exists = "EXISTS (SELECT 1 FROM unnest(?::text[]) AS t WHERE $perSource)"
        return if (PrefilterSource.BUSINESS_CATEGORY_CODE in clause.sources) {
            "($exists OR $CATEGORY_CODE_NON_ASCII)"
        } else {
            "($exists)"
        }
    }

    /**
     * 거르기 식과 그 식이 요구하는 바인드 값(절마다 낱말 배열 하나, **식에 나타난 순서대로**).
     *
     * [CandidatePrefilter.FullScan] 은 `true` 다 — 이 slice 이전의 거동이고 안전한 실패다.
     * [CandidatePrefilter.AdmitsNothing] 은 `false` 이고 **모집단 계수를 지우지 않는다**: 그 계수가
     * 그대로 나와야 제안 목록이 「열린 공고가 없다」와 「감시 조건이 없다」를 가른다(E-6).
     */
    fun fragmentFor(prefilter: CandidatePrefilter): PrefilterSqlFragment =
        when (prefilter) {
            is CandidatePrefilter.FullScan -> {
                PrefilterSqlFragment(ALWAYS, emptyList())
            }

            is CandidatePrefilter.AdmitsNothing -> {
                PrefilterSqlFragment(NEVER, emptyList())
            }

            is CandidatePrefilter.Narrowed -> {
                PrefilterSqlFragment(
                    expression = prefilter.clauses.joinToString(separator = " AND ", transform = ::expressionOf),
                    termArrays = prefilter.clauses.map { it.terms },
                )
            }
        }

    /**
     * 갈래 판정 — 계정마다의 꼴을 세는 쪽(E-9)이 봉인 타입을 다시 가르지 않도록 **값으로** 내준다.
     *
     * 갈래가 늘면 컴파일이 멈추는 자리는 **둘**이다 — 여기와 [fragmentFor] 가 각각 봉인 타입의 소진
     * `when` 이다. 식을 짓는 쪽을 이 판정 위에 얹지 않는 것이 요점이다: 얹으면 새 갈래를 여기서
     * 기존 갈래로 접는 순간 식을 짓는 쪽이 조용히 통과하고 내림 변환이 운영에서 터진다
     * (리뷰 r1 L-1).
     */
    fun shapeOf(prefilter: CandidatePrefilter): PrefilterShape =
        when (prefilter) {
            is CandidatePrefilter.FullScan -> PrefilterShape.FULL_SCAN
            is CandidatePrefilter.AdmitsNothing -> PrefilterShape.ADMITS_NOTHING
            is CandidatePrefilter.Narrowed -> PrefilterShape.NARROWED
        }

    /**
     * 계정마다의 거르기를 **OR 로 잇는다**(M19/19E E-10) — 요건 수집의 후보 조건이 받는 조각이다.
     *
     * 잇는 자리가 **하나**인 것이 요점이다: 식과 바인드가 [PrefilterSqlFragment] 한 값으로 나오므로
     * 자리 수 등식이 여기서도 그대로 서고(계정이 늘어도 센다), 요건 수집 쪽에 거르기를 적는 둘째
     * 문면이 생기지 않는다(E-2).
     *
     * 세 갈래의 처분은 OR 의 대수 그대로다. [CandidatePrefilter.FullScan] 이 하나라도 들면 참이라
     * 나머지를 묻지 않고(바인드 0), [CandidatePrefilter.AdmitsNothing] 은 항등원이라 **빠진다** —
     * `false` 항으로 실으면 자리는 늘지 않는데 문면만 길어진다. 드는 갈래가 하나도 없으면
     * (청중이 비었거나 전부 「아무 행도 없음」) 거짓이고 후보는 0 이다.
     */
    fun anyOf(prefilters: List<CandidatePrefilter>): PrefilterSqlFragment {
        val narrowed = prefilters.filter { shapeOf(it) == PrefilterShape.NARROWED }.map(::fragmentFor)
        return when {
            prefilters.any { shapeOf(it) == PrefilterShape.FULL_SCAN } -> {
                PrefilterSqlFragment(ALWAYS, emptyList())
            }

            narrowed.isEmpty() -> {
                PrefilterSqlFragment(NEVER, emptyList())
            }

            else -> {
                PrefilterSqlFragment(
                    expression = narrowed.joinToString(separator = " OR ") { "(${it.expression})" },
                    termArrays = narrowed.flatMap { it.termArrays },
                )
            }
        }
    }

    /** 상수 식 둘 — 두 자리(갈래 하나의 식 · 이음의 귀결)가 같은 글자를 쓴다. */
    private const val ALWAYS = "true"

    private const val NEVER = "false"
}

/**
 * 거르기의 **갈래** — 식을 짓는 판정과 계정마다의 꼴 계수(E-9)가 같은 어휘를 쓴다. 이름이 아니라
 * 갈래를 값으로 드는 이유는 그 계수가 `app` 까지 가야 하기 때문이다(그쪽은 `workflow.evaluation`
 * 의 봉인 타입을 다시 가르지 않는다).
 */
internal enum class PrefilterShape {
    NARROWED,
    FULL_SCAN,
    ADMITS_NOTHING,
}

/**
 * 거르기 SQL 조각 — 식과 그 식이 비우는 `?` 자리에 들어갈 값들이 **한 값**으로 묶여 있다. 둘을
 * 따로 돌려주면 식만 바꾸고 바인드를 그대로 두는(또는 반대의) 어긋남이 조용히 가능해진다.
 */
internal data class PrefilterSqlFragment(
    val expression: String,
    val termArrays: List<List<String>>,
) {
    init {
        // **자리 수 어긋남을 구조로 닫는다**(cr L-1). 식의 `?` 는 절마다 정확히 하나(낱말 배열
        // 하나)이고 `true`·`false` 는 하나도 없다. 그 등식이 깨지면 질의는 **서는 채 다른 것을
        // 묻는다** — 바인드가 밀려 모집단 술어의 인자가 낱말 배열을 받는 꼴이다. 오늘은 실 DB
        // test 가 예외로 잡아 주지만 그것은 우연한 이득이라 여기서 센다.
        require(expression.count { it == '?' } == termArrays.size) {
            "거르기 식의 `?` 자리 수와 낱말 배열 수가 다르다: " +
                "${expression.count { it == '?' }} vs ${termArrays.size}"
        }
    }
}
