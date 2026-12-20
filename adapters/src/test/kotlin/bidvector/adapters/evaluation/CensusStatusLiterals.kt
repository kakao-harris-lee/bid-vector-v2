package bidvector.adapters.evaluation

/**
 * 조사 질의가 **상태 집합을 적은 자리**의 표지 — 읽기 통로가 인자를 받지 않으므로 그 질의들은
 * 상태 글자를 리터럴로 옮긴다(근사라고 질의 머리말이 적는다). 그 근사가 도메인 술어와 갈리는 날을
 * parity test 들이 집합 등식으로 잡는다.
 */
internal const val CENSUS_STATUS_IN_MARKER = "status IN ("

/**
 * 그 줄에서 상태 글자의 집합을 뽑는다 — 뽑은 것이 비면 **던진다**. 빈 집합끼리의 등식은 아무것도
 * 말하지 않으므로 조용히 빈 값을 돌리지 않는다(줄을 **찾는** 규칙은 질의마다 다르고 부르는 쪽이
 * 진다 — 여기 있는 것은 찾은 줄에서 값을 꺼내는 한 걸음뿐이다).
 */
internal fun censusStatusLiterals(statusLine: String): Set<String> {
    val inside = statusLine.substringAfter(CENSUS_STATUS_IN_MARKER).substringBefore(')')
    val statuses = QUOTED_LITERAL.findAll(inside).map { it.groupValues[1] }.toSet()
    check(statuses.isNotEmpty()) { "그 줄에서 상태 글자를 뽑지 못했다: $statusLine" }
    return statuses
}

private val QUOTED_LITERAL = Regex("'([^']*)'")
