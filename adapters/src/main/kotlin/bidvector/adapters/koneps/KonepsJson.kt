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
        /** 공백·키 순서·escape 형태를 포함한 객체 원문. */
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

private fun checkDepth(
    depth: Int,
    maxDepth: Int,
) {
    if (depth > maxDepth) {
        throw JsonParseException("JSON 중첩 깊이가 정책 상한을 넘었다: depth=$depth max=$maxDepth")
    }
}
