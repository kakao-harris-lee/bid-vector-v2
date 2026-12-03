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
    fun `키 하나만 있으면 거부한다 — 둘 다 있어야 문턱이다`(
        @TempDir dir: Path,
    ) {
        read(write(dir, "verdict.min_window_rows: 483\n")) shouldBe
            unreadable(SampleGateThresholdFile.Problem.KEY_MISSING)
        read(write(dir, "verdict.min_window_count: 3\n")) shouldBe
            unreadable(SampleGateThresholdFile.Problem.KEY_MISSING)
    }

    /** 키가 **있는데** 값의 꼴이 다른 것은 「키 없음」과 다른 사유다 — 처방이 다르다. */
    @Test
    fun `양의 정수가 아닌 값은 거부한다 — 조용히 반올림하거나 파싱하지 않는다`(
        @TempDir dir: Path,
    ) {
        listOf("483.0", "\"483\"", "0", "-1", "null", "true").forEach { value ->
            read(write(dir, "verdict.min_window_rows: $value\nverdict.min_window_count: 3\n")) shouldBe
                unreadable(SampleGateThresholdFile.Problem.NOT_A_POSITIVE_INTEGER)
        }
        read(write(dir, "verdict.min_window_rows: 483\nverdict.min_window_count: 0\n")) shouldBe
            unreadable(SampleGateThresholdFile.Problem.NOT_A_POSITIVE_INTEGER)
    }

    /** 양성 대조 — 위 거부들이 「무엇이든 거부한다」가 아니라는 것. */
    @Test
    fun `양의 정수 둘이면 그 값으로 읽는다`(
        @TempDir dir: Path,
    ) {
        read(write(dir, "verdict.min_window_rows: 12\nverdict.min_window_count: 5\n")) shouldBe
            SampleGateThresholdFile.Outcome.Read(SampleGateThreshold(minWindowRows = 12, minWindowCount = 5))
    }

    private fun unreadable(problem: SampleGateThresholdFile.Problem): SampleGateThresholdFile.Outcome =
        SampleGateThresholdFile.Outcome.Unreadable(problem)

    private fun read(path: Path): SampleGateThresholdFile.Outcome = SampleGateThresholdFile(path).read()

    private fun write(
        dir: Path,
        text: String,
    ): Path = Files.writeString(Files.createTempFile(dir, "policy", ".yaml"), text)
}
