package bidvector.app.collection

import bidvector.adapters.evaluation.PromotedOpeningKeys
import bidvector.adapters.evaluation.SampleGaugeCounter
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.NoticeReader
import bidvector.procurement.OpeningResultReader
import bidvector.sharedkernel.NoticeRound
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.boot.DefaultApplicationArguments
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

private val NOW: Instant = Instant.parse("2026-11-20T00:00:00Z")

/**
 * M16/16B D-4 — 종료 코드와 결말 줄. **쟀으면 0** 이고(관문 미달도 0 이다) 문턱을 읽지 못하면
 * **재지 않고** 실패 경로로 간다. mock framework 0 — fake port 와 임시 파일만 쓴다.
 */
class SampleGaugeRunnerTest {
    private val lines = mutableListOf<String>()
    private val exitCodes = mutableListOf<Int>()

    @Test
    fun `관문에 미달해도 쟀으면 0 으로 끝난다 — 통과 여부는 출력 칸이다`(
        @TempDir dir: Path,
    ) {
        val policy = write(dir, "verdict.min_window_rows: 483\nverdict.min_window_count: 3\n")

        runner(policy).run(DefaultApplicationArguments())

        exitCodes shouldBe listOf(CollectionExitCode.COMPLETE.value)
        lines.first() shouldBe "sample-gauge threshold minWindowRows=483 minWindowCount=3"
        lines.count { it.startsWith("sample-gauge division ") } shouldBe 5
        val finished = lines.last()
        (" promotedRows=1 noticeAbsent=1 " in finished) shouldBe true
        (" gateRemaining=1449 gateEstimatedPass=false" in finished) shouldBe true
    }

    @Test
    fun `문턱을 읽지 못하면 재지 않고 사유 토큰을 남긴다`(
        @TempDir dir: Path,
    ) {
        val policy = write(dir, "verdict.min_window_rows: 483\n")

        val thrown = runCatching { runner(policy).run(DefaultApplicationArguments()) }.exceptionOrNull()

        (thrown as CollectionRunFailedException).causeCode shouldBe "GATE_POLICY_KEY_MISSING"
        lines shouldBe listOf("collection failed cause=GATE_POLICY_KEY_MISSING")
        // **끝났다고 알리지 않는다** — 종료 코드 0 이 나가면 unit 이 그 run 을 성공으로 읽는다.
        exitCodes shouldBe emptyList()
    }

    private fun runner(policy: Path): SampleGaugeRunner {
        val id = NoticeId(NoticeNumber.of("GAUGE-RUNNER-001"), NoticeRound.of("000"))
        val counter =
            SampleGaugeCounter(
                keys = PromotedOpeningKeys { action -> action(id) },
                // 승격 행은 있고 공고 상세는 없다 — 러너가 계수를 그대로 싣는지만 본다.
                notices = NoticeReader { null },
                openings = OpeningResultReader { null },
                clock = Clock.fixed(NOW, ZoneOffset.UTC),
            )
        return SampleGaugeRunner(
            SampleGateThresholdFile(policy),
            counter,
            CollectionLog { lines += it },
            CollectionTermination { exitCodes += it },
        )
    }

    private fun write(
        dir: Path,
        text: String,
    ): Path = Files.writeString(dir.resolve("policy.yaml"), text)
}
