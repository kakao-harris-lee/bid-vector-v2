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
}
