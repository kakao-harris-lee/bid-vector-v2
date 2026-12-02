package bidvector.adapters.koneps

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class KonepsJsonTest {
    @Test
    fun `객체와 숫자의 원문을 보존하고 Jackson으로 직렬화한다`() {
        val source = """{ "b": 1e+02, "a" : [true, null, {"s":"x\n"}] }"""

        val root = KonepsJsonParser.parse(source, maxDepth = 8).asObject()!!

        root.sourceText shouldBe source
        (root.member("b") as JsonValue.JsonNumber).raw shouldBe "1e+02"
        root.render() shouldBe """{"b":1e+02,"a":[true,null,{"s":"x\n"}]}"""
    }

    @Test
    fun `선행 0 숫자도 정규화하지 않고 원문을 돌려준다`() {
        val value = KonepsJsonParser.parse("01", maxDepth = 8)

        (value as JsonValue.JsonNumber).raw shouldBe "01"
    }

    @Test
    fun `뒤따르는 JSON 값은 거부한다`() {
        shouldThrow<JsonParseException> {
            KonepsJsonParser.parse("{} true", maxDepth = 8)
        }
    }

    /**
     * 손으로 짠 앞 판은 문자열 안의 **escape 되지 않은** U+0000..U+001F 를 그대로 받았고, 같은
     * 파일의 `render()` 가 그 형태를 **스스로 만들어** 영속 payload 에 실었다. 그래서 이 수용은
     * 옛 payload 를 다시 읽는 계약이다 — 좁히면 보존 마스킹이 그런 행을 되돌릴 수 없는
     * fail-closed 로 접는다(`RawPayloadMaskingTest` 의 같은 축).
     */
    @Test
    fun `escape 되지 않은 원시 제어문자를 받고 값을 그대로 보존한다`() {
        val raw = "a\u0001b\u001Fc\u000Bd\te\nf"

        val root = KonepsJsonParser.parse("{\"s\":\"$raw\"}", maxDepth = 8).asObject()!!

        root.member("s").asStringOrNull() shouldBe raw
    }

    /**
     * 앞 판 `render()` 는 `\` 와 `"` 만 escape 해 제어문자·따옴표 키에서 **무효 JSON** 을 냈다.
     * 그 결함은 되돌리지 않으므로, 대신 지금 출력이 **자기 파서로 다시 읽힌다**는 성질을 잠근다.
     */
    @Test
    fun `제어문자를 담은 값의 render 는 자기 파서로 다시 읽혀 같은 값을 낸다`() {
        val raw = "a\u001Fb\u000Bc\"d\\e"

        val rendered = JsonValue.JsonObject(mapOf("s" to JsonValue.JsonString(raw)), sourceText = "").render()

        rendered shouldBe """{"s":"a\u001Fb\u000Bc\"d\\e"}"""
        val reread = KonepsJsonParser.parse(rendered, maxDepth = 8).asObject()!!
        reread.member("s").asStringOrNull() shouldBe raw
    }
}
