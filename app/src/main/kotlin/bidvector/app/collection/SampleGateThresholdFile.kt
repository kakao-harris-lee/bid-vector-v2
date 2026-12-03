package bidvector.app.collection

import bidvector.workflow.evaluation.SampleGateThreshold
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/**
 * 관문 문턱의 **유일한 읽기 자리**(M16/16B D-2 ⓕ) — M8 채점이 쓰는 그 정책 파일
 * (`ml-engine/policy/strategy-backtest-v2.yaml`)을 그대로 읽는다. 사본 상수를 두지 않는 것이 요점이다:
 * 두 자리에 적으면 한쪽만 움직이는 날 계기판이 관문과 다른 수를 낸다.
 *
 * **경로는 설정으로 받는다.** 운영에서는 래퍼가 반입 트리의 그 파일을 일회 컨테이너에 `:ro` 로 걸고
 * 그 자리를 넘긴다 — 반입 트리가 release 를 만든 커밋 그대로임은 래퍼의 공유 술어(`_prod_git_sha_match`)가
 * 단언하므로, 읽히는 바이트는 출하된 그 정책이다. app 이미지에는 이 파일이 없다(배포물은 bootJar layer 넷뿐).
 *
 * **fail-closed** — 읽을 수 없거나 꼴이 다르면 문턱을 **지어내지 않는다**. 기본값으로 물러서면 계기판이
 * 자기가 만든 문턱에 대고 「통과」를 낼 수 있다.
 *
 * YAML 은 `SafeConstructor` 로만 읽는다 — 이 파일은 저장소의 정책이지만 임의 태그로 객체를 짓는 통로를
 * 열어 둘 이유가 없다.
 *
 * [Outcome]·[Problem] 을 **이 클래스 안에** 두는 것은 그 둘이 이 읽기의 결과라는 뜻이고, 동시에
 * 의존 게이트의 판정 단위를 맞추는 자리다(중첩 타입은 최상위 소유자로 판정된다 —
 * `AppHttpDependencyRules` 의 「대상」 절).
 */
class SampleGateThresholdFile(
    private val path: Path,
) {
    /**
     * 문턱을 읽지 못한 사유 — **닫힌 어휘**라 로그에 실어도 새는 값이 없다. 사유를 한 값으로 접지
     * 않는 까닭은 처방이 다르기 때문이다: 파일이 없는 것은 래퍼의 마운트 문제이고, 키가 없거나 값의
     * 꼴이 다른 것은 정책 파일의 판이 바뀐 것이다.
     */
    enum class Problem {
        FILE_UNREADABLE,
        NOT_A_MAPPING,
        KEY_MISSING,
        NOT_A_POSITIVE_INTEGER,
    }

    sealed interface Outcome {
        data class Read(
            val threshold: SampleGateThreshold,
        ) : Outcome

        data class Unreadable(
            val problem: Problem,
        ) : Outcome
    }

    fun read(): Outcome {
        val text = readTextOrNull()
        val mapping = text?.let(::parseMappingOrNull)
        return when {
            text == null -> {
                unreadable(Problem.FILE_UNREADABLE)
            }

            mapping == null -> {
                unreadable(Problem.NOT_A_MAPPING)
            }

            // **`containsKey` 로 본다** — 키가 있는데 값이 `null` 인 것은 「키 없음」이 아니라 값의
            // 꼴 문제다. 지도 조회로 가르면 그 둘이 한 사유로 접힌다.
            !mapping.containsKey(MIN_WINDOW_ROWS_KEY) || !mapping.containsKey(MIN_WINDOW_COUNT_KEY) -> {
                unreadable(Problem.KEY_MISSING)
            }

            else -> {
                thresholdOf(mapping[MIN_WINDOW_ROWS_KEY], mapping[MIN_WINDOW_COUNT_KEY])
            }
        }
    }

    private fun readTextOrNull(): String? =
        try {
            Files.readString(path)
        } catch (
            @Suppress("SwallowedException") failure: IOException,
        ) {
            // 예외 메시지에 **절대 경로**가 실린다 — 그 채널을 로그로 만들지 않는다(형제 러너와 같은 규율).
            null
        }

    private fun parseMappingOrNull(text: String): Map<*, *>? =
        try {
            Yaml(SafeConstructor(LoaderOptions())).load<Any?>(text) as? Map<*, *>
        } catch (
            @Suppress("SwallowedException", "TooGenericExceptionCaught") failure: RuntimeException,
        ) {
            // snakeyaml 의 파싱 실패는 `YAMLException` 계열(RuntimeException)이다 — 사유 토큰으로만 낸다.
            null
        }

    /**
     * 값은 **양의 정수**여야 한다. `483.0`(실수) · `"483"`(문자열) · `null` · `0` · 음수는 거부한다 —
     * 그 꼴들은 정책 파일의 판이 바뀐 신호이고, 조용히 반올림하거나 파싱해 쓰면 계기판이 관문과 다른
     * 수로 센다.
     */
    private fun thresholdOf(
        rows: Any?,
        count: Any?,
    ): Outcome {
        val minWindowRows = positiveIntOrNull(rows)
        val minWindowCount = positiveIntOrNull(count)
        return if (minWindowRows != null && minWindowCount != null) {
            Outcome.Read(SampleGateThreshold(minWindowRows, minWindowCount))
        } else {
            unreadable(Problem.NOT_A_POSITIVE_INTEGER)
        }
    }

    /** 양의 정수만 값이다 — 그 밖의 꼴(실수·문자열·`null`·0·음수)은 모두 `null` 로 떨어진다. */
    private fun positiveIntOrNull(value: Any?): Int? = (value as? Int)?.takeIf { it > 0 }

    private fun unreadable(problem: Problem): Outcome = Outcome.Unreadable(problem)

    private companion object {
        /** 키 이름은 정책 파일의 것 그대로다 — 다른 이름으로 베껴 적으면 그 사본이 낡는다. */
        const val MIN_WINDOW_ROWS_KEY = "verdict.min_window_rows"
        const val MIN_WINDOW_COUNT_KEY = "verdict.min_window_count"
    }
}
