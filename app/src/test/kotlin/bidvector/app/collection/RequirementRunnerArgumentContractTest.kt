package bidvector.app.collection

import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.bind.Bindable
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource
import java.nio.file.Path

private const val WRAPPER_PATH = "tools/prod-requirement-collection.sh"

private const val PREFIX = "bidvector.requirement-collection"

/**
 * 갈래를 켜는 스위치 — 설정 **클래스의 속성이 아니라** 배선의 `@ConditionalOnProperty` 조건이다
 * (`RequirementCollectionWiring`). 그래서 필수 키 집합과 **따로** 센다.
 */
private const val MODE_KEY = "mode"

/**
 * 래퍼가 셸 변수로 넘기는 값의 표본 — **값의 정당성을 재는 자리가 아니다**(그 값의 상한은 래퍼의
 * 정규식과 설정 클래스의 `require` 가 각자 잰다). 여기 있는 이유는 하나다: 바인딩을 재려면 변수에
 * 무언가 들어가야 한다. 표본이 없는 키가 래퍼에 생기면 이 표가 **비어서** test 가 붉는다 — 조용히
 * 건너뛰지 않는다.
 */
private val WRAPPER_VARIABLE_SAMPLES =
    mapOf(
        "calls-per-day" to "300",
        "calls-total" to "9300",
        "deadline-window-days" to "30",
        "run-state-dir" to "/var/lib/bidvector-run-state",
    )

/**
 * **운영 래퍼가 넘기는 인자열로 러너가 실제로 선다**(M17/17I — Codex r1 blocker · verifier r1 F-1).
 *
 * 앞 판은 이 자리를 두 겹으로 **놓쳤다**: 가드의 argv 항목열 단언은 래퍼가 넘기는 그 목록을
 * **정답으로 고정**했고(빠진 키는 기대값에도 없다), Kotlin 배선 test 는 `pageSize` 를 손으로
 * 주입했다. 그래서 기본값 없는 필수 속성 하나가 argv 에서 빠진 채 두 게이트가 초록이었고, 운영에서는
 * 매 run 이 `BindException` 으로 끝난다 — **문서대로 첫 수집을 시작할 수 없다**.
 *
 * 그래서 단언은 둘이고 **둘 다 기계가 산출한다**.
 *  ① **등식** — 설정 클래스의 **필수 키 집합**(기본값 없는 생성자 매개변수, 리플렉션)이 래퍼가
 *    argv 에 싣는 키 집합과 같다(+ [MODE_KEY]). 한쪽을 빼면 붉는다. 새 필수 속성이 생겨도 붉는다.
 *  ② **실제 바인딩** — 래퍼의 그 인자열을 Spring [Binder] 에 그대로 먹여 설정 객체를 만든다.
 *    생성자 `require` 와 타입 변환이 다 지나야 선다(가짜 통과가 없다 — 바인딩이 곧 기동이다).
 *
 * 래퍼 파일을 **읽는다**(인자 목록을 test 에 두 번 적지 않는다). 주석 줄은 세지 않는다 — 문면이
 * 속성을 설명하는 자리와 argv 가 갈린다.
 */
class RequirementRunnerArgumentContractTest {
    private val wrapperArguments: Map<String, String> = wrapperArguments()

    @Test
    fun `래퍼가 넘기는 속성 집합은 러너의 필수 키 집합과 같다`() {
        val required = requiredPropertyKeys()

        required.shouldNotBeEmpty()
        wrapperArguments.keys.shouldNotBeEmpty()
        wrapperArguments.keys.sorted() shouldBe (required + MODE_KEY).sorted()
    }

    @Test
    fun `래퍼가 조립한 인자열이 러너의 설정 객체로 바인딩된다`() {
        val source =
            MapConfigurationPropertySource(
                wrapperArguments.filterKeys { it != MODE_KEY }.mapKeys { (key, _) -> "$PREFIX.$key" },
            )

        val bound = Binder(source).bind(PREFIX, Bindable.of(RequirementCollectionProperties::class.java)).get()

        // 래퍼가 **고정 값으로** 싣는 둘은 표본이 아니라 셸 파일의 값이다 — 그 값이 wire 에 닿는지를
        // 여기서 잰다(후보 쪽 크기는 운영자 플래그가 아니다).
        bound.pageSize shouldBe 100
        wrapperArguments.getValue(MODE_KEY) shouldBe "once"
    }

    /** 기본값이 **없는** 생성자 매개변수가 필수 키다 — 목록을 손으로 적지 않는다. */
    private fun requiredPropertyKeys(): List<String> =
        RequirementCollectionProperties::class
            .constructors
            .single()
            .parameters
            .filterNot { it.isOptional }
            .map { kebabCase(requireNotNull(it.name) { "설정 클래스의 매개변수 이름을 읽지 못했다" }) }

    private fun kebabCase(name: String): String =
        name.flatMap { if (it.isUpperCase()) listOf('-', it.lowercaseChar()) else listOf(it) }.joinToString("")

    private fun wrapperArguments(): Map<String, String> {
        val root = requireNotNull(repositoryRoot(Path.of("").toAbsolutePath())) { "저장소 루트를 찾지 못했다" }
        val lines = root.resolve(WRAPPER_PATH).toFile().readLines()
        return lines
            .filterNot { it.trimStart().startsWith("#") }
            .flatMap { ARGUMENT_PATTERN.findAll(it) }
            .associate { match ->
                val key = match.groupValues[1]
                val raw = match.groupValues[2]
                key to if (raw.contains('$')) sampleFor(key) else raw.trim('"')
            }
    }

    private fun sampleFor(key: String): String =
        requireNotNull(WRAPPER_VARIABLE_SAMPLES[key]) {
            "래퍼가 넘기는 새 속성 '$key' 의 표본이 없다 — 표본을 더해 바인딩까지 재라"
        }
}

/** `--bidvector.requirement-collection.<키>=<값>` 한 항목. 값은 리터럴이거나 셸 변수 확장이다. */
private val ARGUMENT_PATTERN = Regex("""--\Q$PREFIX\E\.([a-z0-9-]+)=("?[^\s"]*"?)""")
