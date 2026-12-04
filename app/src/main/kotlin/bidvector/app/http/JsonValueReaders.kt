package bidvector.app.http

import tools.jackson.databind.JsonNode

/**
 * JSON 원시 값 읽기 — **명시** 검증만 한다(D-6A3-19 와 같은 규율). Jackson 의 기본 강제
 * 변환(`"3"` → 3, `1.7` → 1)이 값을 조용히 지어내지 못하게, 표기 자체를 먼저 판정하고
 * 어긋나면 [InvalidEditRequestException](400)으로 옮긴다.
 *
 * `StrategyEditRequests.kt` 에서 갈라 나왔다 — 파일당 함수 한도(11) 때문이고, 경계는
 * 「요청 모양을 아는 읽기」와 「JSON 타입만 아는 읽기」다(기능 변경 없음).
 */

internal fun JsonNode.requiredNode(key: String): JsonNode {
    val node = get(key)
    if (node == null || node.isNull) throw InvalidEditRequestException("$key 가 없다")
    return node
}

internal fun JsonNode.requiredNonBlankText(key: String): String {
    val node = requiredNode(key)
    if (!node.isString) throw InvalidEditRequestException("$key 는 문자열이어야 한다")
    val value = node.stringValue()
    if (value.isBlank()) throw InvalidEditRequestException("$key 는 빈 문자열일 수 없다")
    return value
}

internal fun JsonNode.requiredInt(
    key: String,
    minimum: Int,
): Int {
    val node = requiredNode(key)
    if (!node.isIntegralNumber || !node.canConvertToInt()) {
        throw InvalidEditRequestException("$key 는 Int 범위의 JSON 정수여야 한다")
    }
    val value = node.intValue()
    if (value < minimum) throw InvalidEditRequestException("$key 는 $minimum 이상이어야 한다")
    return value
}

/**
 * **상한을 호출자가 선언한다**(codex r1 H2). 기본값을 두지 않는 까닭: 이 읽기를 쓰는 칸은 모두
 * 금액이고, 상한 없는 `Long` 은 **받는 쪽에서 다른 수가 된다** — 출하 web 은 이 값을 JSON 수로
 * 읽고 JavaScript 의 수는 2^53 위에서 조용히 어긋난다. 그러면 적은 금액과 보이는 금액이 갈리고,
 * 그 갈림을 **서버가** 만든 것이 된다. 값을 지어내지 않되 **받지도 않는다**(`MAX_DECIMAL_SCALE`
 * 와 같은 규율).
 */
internal fun JsonNode.requiredLong(
    key: String,
    minimum: Long,
    maximum: Long,
): Long {
    val node = requiredNode(key)
    if (!node.isIntegralNumber || !node.canConvertToLong()) {
        throw InvalidEditRequestException("$key 는 Long 범위의 JSON 정수여야 한다")
    }
    val value = node.longValue()
    // 범위를 **한 단언**으로 — 두 쪽을 따로 던지면 같은 사실(「범위 밖이다」)이 두 갈래가 되고,
    // 메시지는 응답에 실리지 않으므로 호출자가 그 둘을 가를 수도 없다.
    if (value < minimum || value > maximum) {
        throw InvalidEditRequestException("$key 는 $minimum 이상 $maximum 이하여야 한다")
    }
    return value
}

/**
 * 금액 한 칸의 상한 — **형식 상한**이고 업무 판단이 아니다(어떤 낙찰·투찰 규칙도 이 숫자에
 * 걸려 있지 않다). 값은 계약이 **이미 다른 금액 칸에 든 상한**과 같다(`maximum: 1e15`, 사업
 * 평가·연 매출 선언) — 새 수를 고르지 않는다. 2^53 − 1 보다 작아 JSON 수로 왕복해도 어긋나지
 * 않는다.
 */
internal const val MAX_AMOUNT_WON: Long = 1_000_000_000_000_000L

/**
 * 척도를 깎지 않는다 — 문자열 표기 그대로 `BigDecimal` 로 읽는다(`EditSessionRow` 코덱과 같은
 * 규율). 다만 **무한히 큰 표기는 받지 않는다**(D-6A2b-25): 지수와 척도에
 * 상한을 둔다. 임계 값은 어차피 0..1 범위 검증을 지나지만, 900자리 소수는 그 검증을 통과한 채
 * 저장·직렬화 비용으로만 남는다 — 값을 지어내지 않되 **받지도 않는다**.
 */
internal fun JsonNode.requiredDecimal(key: String): java.math.BigDecimal {
    val node = requiredNode(key)
    if (!node.isNumber) throw InvalidEditRequestException("$key 는 JSON 수여야 한다")
    val value = node.decimalValue()
    if (value.scale() > MAX_DECIMAL_SCALE || value.precision() > MAX_DECIMAL_PRECISION) {
        throw InvalidEditRequestException("$key 의 자릿수가 상한을 넘는다(척도 $MAX_DECIMAL_SCALE · 유효숫자 $MAX_DECIMAL_PRECISION)")
    }
    return value
}

/**
 * 임계는 0..1 의 비율이라 소수 열 자리면 넘친다 — 이 값 자체는 정책이 아니라 **형식 상한**
 * 이다(어떤 업무 판단도 이 숫자에 걸려 있지 않다).
 */
private const val MAX_DECIMAL_SCALE = 10
private const val MAX_DECIMAL_PRECISION = 20

internal fun JsonNode.requiredStringArray(key: String): List<String> {
    val node = requiredNode(key)
    if (!node.isArray) throw InvalidEditRequestException("$key 는 배열이어야 한다")
    return node.values().map { element ->
        if (!element.isString) throw InvalidEditRequestException("$key 의 원소는 문자열이어야 한다")
        element.stringValue()
    }
}

/**
 * M7/7B — 시각. **ISO-8601 문자열만** 받는다(epoch 숫자를 받지 않는다): 두 표기를 함께 받으면
 * 「초인가 밀리초인가」가 요청마다 달라지고, 그 모호함이 투찰 시각에 들어오면 복기가 깨진다.
 */
internal fun JsonNode.requiredInstant(key: String): java.time.Instant {
    val raw = requiredNonBlankText(key)
    return runCatching { java.time.Instant.parse(raw) }
        .getOrElse { throw InvalidEditRequestException("$key 는 ISO-8601 시각이어야 한다") }
}

/** M7/7B — 없거나 빈 값이면 `null`(「없음」과 「빈 문자열」을 같은 값으로 접는다). */
internal fun JsonNode.optionalNonBlankText(key: String): String? {
    val node = get(key)
    if (node == null || node.isNull) return null
    if (!node.isString) throw InvalidEditRequestException("$key 는 문자열이어야 한다")
    return node.stringValue().takeIf { it.isNotBlank() }
}

/** M7/7B — 추첨번호. 없으면 빈 목록이고, 원소는 **정수 표기**여야 한다(`1.0` 거부). */
internal fun JsonNode.optionalIntArray(key: String): List<Int> {
    val node = get(key)
    if (node == null || node.isNull) return emptyList()
    if (!node.isArray) throw InvalidEditRequestException("$key 는 배열이어야 한다")
    return node.values().map { element ->
        if (!element.isIntegralNumber) throw InvalidEditRequestException("$key 의 원소는 정수여야 한다")
        element.asInt()
    }
}
