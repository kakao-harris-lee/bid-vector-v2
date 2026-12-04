package bidvector.adapters.koneps

import com.fasterxml.jackson.core.JacksonException
import com.fasterxml.jackson.core.JsonFactory
import com.fasterxml.jackson.core.JsonGenerator
import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.core.JsonToken
import com.fasterxml.jackson.core.json.JsonReadFeature
import java.io.StringWriter

/** KONEPS 응답에서 쓰는 JSON 값. 파싱과 직렬화는 Jackson이 담당한다. */
internal sealed interface JsonValue {
    data class JsonObject(
        val fields: Map<String, JsonValue>,
        /**
         * 공백·키 순서·escape 형태를 포함한 객체 원문.
         *
         * **재직렬화가 아니라 원문 절삭이어야 한다**(`F-7` 3B 몫 · 운영자 결정 2026-09-08 (a) —
         * PR #230 cr-kotlin r1 M-3 이 이 표지가 지워진 것을 지적했다). 이 값이 관측 키 유도의
         * 재료이므로, `render()` 로 다시 지으면 **같은 응답이 판마다 다른 키를 낳는다**(키 순서나
         * escape 꼴을 바꾸는 라이브러리 변경 하나로 충분하다). 그래서 파서는 토큰 위치로 입력을
         * 잘라 담는다.
         */
        val sourceText: String,
    ) : JsonValue {
        fun member(name: String): JsonValue? = fields[name]
    }

    data class JsonArray(
        val items: List<JsonValue>,
    ) : JsonValue

    data class JsonString(
        val value: String,
    ) : JsonValue

    /** 원문 숫자 텍스트를 그대로 보존한다 — `Double`로 접지 않는다. */
    data class JsonNumber(
        val raw: String,
    ) : JsonValue

    data class JsonBool(
        val value: Boolean,
    ) : JsonValue

    data object JsonNull : JsonValue
}

internal fun JsonValue?.asObject(): JsonValue.JsonObject? = this as? JsonValue.JsonObject

internal fun JsonValue?.asArray(): JsonValue.JsonArray? = this as? JsonValue.JsonArray

internal fun JsonValue?.asStringOrNull(): String? = (this as? JsonValue.JsonString)?.value

internal fun JsonValue?.asIntOrNull(): Int? =
    when (this) {
        is JsonValue.JsonNumber -> raw.toIntOrNull()
        is JsonValue.JsonString -> value.toIntOrNull()
        else -> null
    }

// 선행 0도 도메인 형식 검사까지 전달해야 기존 거부 사유가 유지된다.
//
// escape 되지 않은 제어문자도 받는다 — 앞 판 수동 파서의 수락 집합이고, 같은 파일의 앞 판
// `render()` 가 그 형태를 **스스로 만들어** 영속 payload 에 실었다. 좁히면 이미 저장된 그 행이
// 재판독에서 조용한 빈 맵(`SnapshotRawRow.parseFields`)·되돌릴 수 없는 fail-closed
// (`RawPayloadMasking`)·페이지 전체 구조 실패(`KonepsEnvelopeOutcome`)로 갈린다.
//
// **수락 집합이 앞 판과 같아지지는 않는다**(PR #230 vr r2 M-1 · cr r2 OQ-2). 이 플래그가 듣는 자리는
// 문자열·키 **안**이다. 토큰 **사이**의 비 JSON 공백(수직 탭 · 폼 피드 · U+001C–U+001F · 줄바꿈 없는
// 빈칸 · 전각 빈칸)은 앞 판 `Char.isWhitespace()` 가 받았고 이 판은 거부한다. 저장된 payload 는 앞 판
// `render()` 가 그 공백을 내지 않았으므로 닿지 않고 **남는 노출은 응답 본문 경로 하나**다 — 그 경로의
// 실제 입력은 아직 재지 못했다(그 라운드에 운영 DB·망 조회가 금지였다).
private val JSON_FACTORY =
    JsonFactory
        .builder()
        .configure(JsonReadFeature.ALLOW_LEADING_ZEROS_FOR_NUMBERS, true)
        .configure(JsonReadFeature.ALLOW_UNESCAPED_CONTROL_CHARS, true)
        .build()

internal fun JsonValue.render(): String {
    val output = StringWriter()
    JSON_FACTORY.createGenerator(output).use { generator -> generator.writeJson(this) }
    return output.toString()
}

private fun JsonGenerator.writeJson(value: JsonValue) {
    when (value) {
        is JsonValue.JsonString -> {
            writeString(value.value)
        }

        is JsonValue.JsonNumber -> {
            writeNumber(value.raw)
        }

        is JsonValue.JsonBool -> {
            writeBoolean(value.value)
        }

        JsonValue.JsonNull -> {
            writeNull()
        }

        is JsonValue.JsonArray -> {
            writeStartArray()
            value.items.forEach(::writeJson)
            writeEndArray()
        }

        is JsonValue.JsonObject -> {
            writeStartObject()
            value.fields.forEach { (key, item) ->
                writeFieldName(key)
                writeJson(item)
            }
            writeEndObject()
        }
    }
}

internal class JsonParseException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

internal object KonepsJsonParser {
    fun parse(
        text: String,
        maxDepth: Int,
    ): JsonValue {
        try {
            JSON_FACTORY.createParser(text).use { parser ->
                val value = parser.readJson(text, maxDepth, depth = 0)
                if (parser.nextToken() != null) {
                    throw JsonParseException("JSON 뒤에 남은 문자가 있다 at ${parser.currentLocation().charOffset}")
                }
                return value
            }
        } catch (error: JacksonException) {
            throw JsonParseException(error.message ?: "JSON을 읽지 못했다", error)
        }
    }
}

private fun JsonParser.readJson(
    source: String,
    maxDepth: Int,
    depth: Int,
    token: JsonToken? = nextToken(),
): JsonValue =
    when (token) {
        JsonToken.START_OBJECT -> {
            readJsonObject(source, maxDepth, depth + 1)
        }

        JsonToken.START_ARRAY -> {
            readJsonArray(source, maxDepth, depth + 1)
        }

        JsonToken.VALUE_STRING -> {
            JsonValue.JsonString(text)
        }

        JsonToken.VALUE_NUMBER_INT, JsonToken.VALUE_NUMBER_FLOAT -> {
            val start = currentTokenLocation().charOffset.toInt()
            val end = currentLocation().charOffset.toInt()
            JsonValue.JsonNumber(source.substring(start, end))
        }

        JsonToken.VALUE_TRUE -> {
            JsonValue.JsonBool(true)
        }

        JsonToken.VALUE_FALSE -> {
            JsonValue.JsonBool(false)
        }

        JsonToken.VALUE_NULL -> {
            JsonValue.JsonNull
        }

        else -> {
            throw JsonParseException("JSON 값을 기대했으나 ${token ?: "입력 끝"}이다")
        }
    }

private fun JsonParser.readJsonObject(
    source: String,
    maxDepth: Int,
    depth: Int,
): JsonValue.JsonObject {
    checkDepth(depth, maxDepth)
    val start = currentTokenLocation().charOffset.toInt()
    val fields = LinkedHashMap<String, JsonValue>()
    while (true) {
        when (val token = nextToken()) {
            JsonToken.END_OBJECT -> {
                val end = currentLocation().charOffset.toInt()
                return JsonValue.JsonObject(fields, source.substring(start, end))
            }

            JsonToken.FIELD_NAME -> {
                val key = currentName()
                // **중복 키는 마지막이 이긴다 — 우연이 아니다**(`L-5` · PR #230 cr-kotlin r1 M-3 이
                // 이 표지가 지워진 것을 지적했다). RFC 8259 는 중복 키의 처리를 정하지 않으므로
                // 이 선택을 명시로 남긴다. `resultCode` 가 중복이어도 같은 규칙이라, 마지막 값이
                // 미지 코드면 `Unclassified` 로 — 즉 fail-safe(비재시도) 방향으로 — 접힌다.
                // `LinkedHashMap` 의 대입이 그 규칙이고, 바꾸려면 그 결정을 먼저 뒤집어야 한다.
                // 마지막 승리를 잠그는 test 는 항목 필드 축에 있다(`KonepsOpenApiNoticeSourceTest`
                // 「L-5 — 항목 안 중복 JSON 키는 마지막 값이 승리한다」) — `resultCode` 축은 잠겨
                // 있지 않다.
                fields[key] = readJson(source, maxDepth, depth)
            }

            else -> {
                throw JsonParseException("객체 필드 또는 '}'를 기대했으나 ${token ?: "입력 끝"}이다")
            }
        }
    }
}

private fun JsonParser.readJsonArray(
    source: String,
    maxDepth: Int,
    depth: Int,
): JsonValue.JsonArray {
    checkDepth(depth, maxDepth)
    val items = mutableListOf<JsonValue>()
    while (true) {
        val token = nextToken()
        if (token == JsonToken.END_ARRAY) return JsonValue.JsonArray(items)
        items += readJson(source, maxDepth, depth, token)
    }
}

// **이 상한이 막는 것은 정책 위반이 아니라 `StackOverflowError` 다**(`M-4` · PR #230 cr-kotlin r1
// M-3 이 이 표지가 지워진 것을 지적했다). 읽기가 재귀라서 깊은 입력은 상한이 없으면 스택을
// 넘기고, 그것은 `JsonParseException` 이 아니라 `Error` 다 — `parseKonepsEnvelope` 의
// `runCatching` 이 그것까지 삼켜 `StructureFailure` 로 접으니 오늘도 봉쇄는 되지만, 실제 JVM
// 스택 한계 근처까지 재귀를 태우는 것 자체가 취약하다. 상한을 미리 걸면 훨씬 이른 지점에서
// 통제된 `JsonParseException` 으로 끝난다.
// 그래서 정책값은 작아야 하고(`PAYLOAD_MAX_DEPTH=8` 등) Jackson 자신의 중첩 상한(기본 1000)에
// 닿기 전에 여기서 걸려야 한다 — 정책값이 1000 을 넘으면 메시지가 Jackson 쪽으로 넘어간다
// (PR #230 cr-kotlin r1 L-6).
private fun checkDepth(
    depth: Int,
    maxDepth: Int,
) {
    if (depth > maxDepth) {
        throw JsonParseException("JSON 중첩 깊이가 정책 상한을 넘었다: depth=$depth max=$maxDepth")
    }
}
