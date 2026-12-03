package bidvector.app.collection

import bidvector.workflow.evaluation.SampleGateThreshold
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/**
 * M16/16B D-2 ⓕ — 관문 문턱을 **M8 채점이 쓰는 그 정책 파일에서** 읽는지, 읽지 못할 때
 * **지어내지 않는지**를 잰다.
 *
 * 첫 test 가 그 등식의 비공허 전건이다: 경로를 test 가 추측하지 않고 build script 가 선언 입력으로
 * 꽂은 출하 정책 파일(`bidvector.ml.backtest-policy`)을 그대로 읽는다 — 그 파일에서 키가 사라지거나
 * 꼴이 바뀌면 이 test 가 먼저 붉어지고, 계기판은 운영에서 fail-closed 로 선다.
 */
private val POLICY_KEYS =
    linkedMapOf(
        "verdict.min_window_rows" to "483",
        "verdict.min_window_count" to "3",
        "window.days" to "7",
        "window.embargo_days" to "7",
    )

class SampleGateThresholdFileTest {
    private val shippedPolicy: Path =
        Path.of(
            requireNotNull(System.getProperty("bidvector.ml.backtest-policy")) {
                "bidvector.ml.backtest-policy system property 가 없다 — app/build.gradle.kts 의 주입을 보라"
            },
        )

    @Test
    fun `출하 백테스트 정책에서 문턱 둘을 읽는다 — 사본 상수가 아니다`() {
        val outcome = SampleGateThresholdFile(shippedPolicy).read()

        val threshold = (outcome as SampleGateThresholdFile.Outcome.Read).threshold
        // 값 자체를 여기 베껴 적지 않는다(그 사본이 곧 둘째 문턱이다) — 양수 둘이라는 성질만 잰다.
        (threshold.minWindowRows > 0) shouldBe true
        (threshold.minWindowCount > 0) shouldBe true
    }

    @Test
    fun `파일이 없으면 문턱을 지어내지 않는다`(
        @TempDir dir: Path,
    ) {
        read(dir.resolve("없는-파일.yaml")) shouldBe unreadable(SampleGateThresholdFile.Problem.FILE_UNREADABLE)
    }

    @Test
    fun `지도가 아닌 문서는 거부한다`(
        @TempDir dir: Path,
    ) {
        read(write(dir, "- verdict.min_window_rows\n- verdict.min_window_count\n")) shouldBe
            unreadable(SampleGateThresholdFile.Problem.NOT_A_MAPPING)
    }

    @Test
    fun `꼴이 깨진 yaml 도 거부한다`(
        @TempDir dir: Path,
    ) {
        read(write(dir, "verdict.min_window_rows: [483\n")) shouldBe
            unreadable(SampleGateThresholdFile.Problem.NOT_A_MAPPING)
    }

    @Test
    fun `키 넷 가운데 하나라도 없으면 거부한다`(
        @TempDir dir: Path,
    ) {
        POLICY_KEYS.keys.forEach { missing ->
            val text =
                POLICY_KEYS
                    .filterKeys { it != missing }
                    .entries
                    .joinToString("\n") { "${it.key}: ${it.value}" }
            read(write(dir, text + "\n")) shouldBe unreadable(SampleGateThresholdFile.Problem.KEY_MISSING)
        }
    }

    /** 키가 **있는데** 값의 꼴이 다른 것은 「키 없음」과 다른 사유다 — 처방이 다르다. */
    @Test
    fun `양의 정수가 아닌 값은 거부한다 — 조용히 반올림하거나 파싱하지 않는다`(
        @TempDir dir: Path,
    ) {
        listOf("483.0", "\"483\"", "0", "-1", "null", "true").forEach { value ->
            read(write(dir, policy("verdict.min_window_rows" to value))) shouldBe
                unreadable(SampleGateThresholdFile.Problem.NOT_A_POSITIVE_INTEGER)
        }
        read(write(dir, policy("verdict.min_window_count" to "0"))) shouldBe
            unreadable(SampleGateThresholdFile.Problem.NOT_A_POSITIVE_INTEGER)
        read(write(dir, policy("window.days" to "0"))) shouldBe
            unreadable(SampleGateThresholdFile.Problem.NOT_A_POSITIVE_INTEGER)
        // embargo 만 0 을 받는다 — 음수는 거부한다.
        read(write(dir, policy("window.embargo_days" to "-1"))) shouldBe
            unreadable(SampleGateThresholdFile.Problem.NOT_A_POSITIVE_INTEGER)
    }

    /**
     * **창 폭이 ISO 주가 아니면 읽지 않는다**(vr F1 뒤). 계기판의 창 축은 ISO 주이므로 그 두 수가
     * 갈리면 계기판이 관문과 다른 축으로 세고, 그 수는 틀린 이야기를 한다.
     */
    @Test
    fun `창 폭이 ISO 주와 다르면 거부한다`(
        @TempDir dir: Path,
    ) {
        read(write(dir, policy("window.days" to "10"))) shouldBe
            unreadable(SampleGateThresholdFile.Problem.WINDOW_DAYS_NOT_A_WEEK)
        read(write(dir, policy("window.days" to "1"))) shouldBe
            unreadable(SampleGateThresholdFile.Problem.WINDOW_DAYS_NOT_A_WEEK)
    }

    /** 양성 대조 — 위 거부들이 「무엇이든 거부한다」가 아니라는 것. */
    @Test
    fun `키 넷이 서면 그 값으로 읽는다`(
        @TempDir dir: Path,
    ) {
        read(
            write(dir, policy("verdict.min_window_rows" to "12", "verdict.min_window_count" to "5")),
        ) shouldBe
            SampleGateThresholdFile.Outcome.Read(
                SampleGateThreshold(minWindowRows = 12, minWindowCount = 5, windowDays = 7, embargoDays = 7),
            )
        // embargo 0 도 값이다(「금지 기간 없음」).
        read(write(dir, policy("window.embargo_days" to "0"))) shouldBe
            SampleGateThresholdFile.Outcome.Read(
                SampleGateThreshold(minWindowRows = 483, minWindowCount = 3, windowDays = 7, embargoDays = 0),
            )
    }

    /** 출하 정책의 네 키를 담은 문면 — `overrides` 로 한 칸씩 바꿔 거절 갈래를 만든다. */
    private fun policy(vararg overrides: Pair<String, String>): String =
        (POLICY_KEYS + overrides).entries.joinToString("\n") { "${it.key}: ${it.value}" } + "\n"

    private fun unreadable(problem: SampleGateThresholdFile.Problem): SampleGateThresholdFile.Outcome =
        SampleGateThresholdFile.Outcome.Unreadable(problem)

    private fun read(path: Path): SampleGateThresholdFile.Outcome = SampleGateThresholdFile(path).read()

    private fun write(
        dir: Path,
        text: String,
    ): Path = Files.writeString(Files.createTempFile(dir, "policy", ".yaml"), text)
}
