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
import java.sql.SQLException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

private val NOW: Instant = Instant.parse("2026-11-20T00:00:00Z")

/** 출하 정책이 싣는 네 키 — 값은 그 파일의 것과 같은 수다(이 test 는 읽기 경로만 잰다). */
private val POLICY_TEXT =
    """
    verdict.min_window_rows: 483
    verdict.min_window_count: 3
    window.days: 7
    window.embargo_days: 7
    """.trimIndent() + "\n"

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
        val policy = write(dir, POLICY_TEXT)

        runner(policy).run(DefaultApplicationArguments())

        exitCodes shouldBe listOf(SampleGaugeExitCode.COMPLETE.value)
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

        runner(policy).run(DefaultApplicationArguments())

        lines shouldBe listOf("collection failed cause=GATE_POLICY_KEY_MISSING")
        // **0 이 아니다** — 0 이 나가면 unit 이 그 run 을 「쟀다」로 읽고 경보가 울지 않는다.
        exitCodes shouldBe listOf(SampleGaugeExitCode.FAILED.value)
    }

    /**
     * **누출 경계**다(cr M-2) — 「원 예외를 잇지 않는다. 저장소 예외 메시지에 행 값이 실릴 수 있어
     * 그 채널을 만들지 않는다」가 그 갈래의 주석이고 형제 러너 셋이 모두 그 경로를 test 로 잠근다.
     * 사유는 **클래스 이름 + SQLSTATE** 뿐이고 메시지는 줄에 없다(음성 단언).
     */
    @Test
    fun `저장소 예외는 클래스 이름과 sqlState 만 싣는다 — 메시지는 줄에 없다`(
        @TempDir dir: Path,
    ) {
        val policy = write(dir, POLICY_TEXT)
        val secret = "공고 2026-ROW-VALUE 의 기초금액이 CHECK 를 어겼다"

        failingRunner(policy, SQLException(secret, "23514")).run(DefaultApplicationArguments())

        // 문턱 줄은 계수보다 **앞**이다(cr L-8) — 끊긴 run 도 「무엇을 읽고 시작했는가」는 남긴다.
        lines shouldBe
            listOf(
                "sample-gauge threshold minWindowRows=483 minWindowCount=3",
                "collection failed cause=java.sql.SQLException:sqlState=23514",
            )
        lines.none { secret in it } shouldBe true
        exitCodes shouldBe listOf(SampleGaugeExitCode.FAILED.value)
    }

    private fun failingRunner(
        policy: Path,
        failure: Exception,
    ): SampleGaugeRunner =
        SampleGaugeRunner(
            SampleGateThresholdFile(policy),
            SampleGaugeCounter(
                keys = PromotedOpeningKeys { throw failure },
                notices = NoticeReader { null },
                openings = OpeningResultReader { null },
                clock = Clock.fixed(NOW, ZoneOffset.UTC),
            ),
            CollectionLog { lines += it },
            CollectionTermination { exitCodes += it },
        )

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
