package bidvector.app.evaluation

import bidvector.adapters.ml.MlShadowCounts
import bidvector.app.collection.CollectionTermination
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.springframework.boot.DefaultApplicationArguments

/**
 * shadow 계수 줄(M16/16C D-16C-5) — **꺼짐이면 없고, 켜짐이면 마침 줄 뒤에 하나**다.
 *
 * 이 test 의 축은 「조용히 사라지지 않는다」다. shadow 는 판정을 막지 않으므로(D-16C-1) 기록이
 * 전부 실패해도 run 은 성공으로 끝난다 — 그때 그 사실을 말하는 것은 이 줄뿐이고, 그래서
 * **실패 둘**(가격 경로가 던진 횟수 · 행을 쓰지 못한 횟수)이 줄에 있어야 한다.
 *
 * 꺼짐 축을 **같은 class 에서** 잰다: 「줄이 하나 늘었다」와 「꺼짐일 때도 늘어 있다」는 다른
 * 실패이고, 둘을 다른 파일에 두면 한쪽만 보고 넘어갈 수 있다.
 */
class EvaluationCommitShadowLineTest {
    @Test
    fun `꺼짐이면 shadow 줄이 없다`() {
        val log = RecordingCommitLog()

        runnerFor(healthyRuns(accounts = 1), log, noopTermination()).run(DefaultApplicationArguments())

        log.written.filter { it.contains("shadow") }.shouldBeEmpty()
    }

    @Test
    fun `켜짐이면 마침 줄 뒤에 계수 줄이 하나 선다`() {
        val log = RecordingCommitLog()
        val counts =
            MlShadowCounts(
                attempted = 7,
                predicted = 2,
                unmeasurable = 3,
                unavailable = 1,
                samplesUnavailable = 1,
                baseAmountAbsent = 0,
                probeFailed = 4,
                recordFailed = 5,
                recordDuplicate = 6,
                elapsedMillisTotal = 1234,
            )

        runnerFor(healthyRuns(accounts = 1), log, noopTermination(), shadowCounts = { counts })
            .run(DefaultApplicationArguments())

        val shadowLines = log.written.filter { it.contains("shadow") }
        shadowLines.size shouldBe 1
        // **마침 줄 뒤다** — 판정 계수를 읽는 자리(runbook §3.4 종료 줄)가 shadow 때문에 움직이지 않는다.
        val finishedAt = log.written.indexOfFirst { it.contains("finished") }
        (finishedAt in 0 until log.written.indexOf(shadowLines.single())) shouldBe true
        shadowLines.single() shouldBe
            "evaluation-commit shadow attempted=7 predicted=2 unmeasurable=3 unavailable=1 " +
            "samplesUnavailable=1 baseAmountAbsent=0 probeFailed=4 recordFailed=5 " +
            "recordDuplicate=6 elapsedMillis=1234"
    }

    /**
     * 끝 줄의 칸과 계수의 칸이 **짝으로** 붙어 있는가 — 값을 전부 다르게 주고 각 칸이 자기 수를
     * 들었는지 센다. 위 등식 하나로는 두 칸이 **바뀌어 꽂혀도** 값이 같은 판에서 조용하다
     * (r2 cr A2-L1 이 칸을 더해 칸 수가 아홉이 된 자리라 이 비공허성이 값싸다).
     */
    @Test
    fun `끝 줄의 칸 아홉이 각자 자기 계수를 든다`() {
        val log = RecordingCommitLog()
        val counts =
            MlShadowCounts(
                attempted = 11,
                predicted = 12,
                unmeasurable = 13,
                unavailable = 14,
                samplesUnavailable = 15,
                baseAmountAbsent = 16,
                probeFailed = 17,
                recordFailed = 18,
                recordDuplicate = 19,
                elapsedMillisTotal = 20,
            )

        runnerFor(healthyRuns(accounts = 1), log, noopTermination(), shadowCounts = { counts })
            .run(DefaultApplicationArguments())

        val line = log.written.single { it.contains("shadow") }
        listOf(
            "attempted=11",
            "predicted=12",
            "unmeasurable=13",
            "unavailable=14",
            "samplesUnavailable=15",
            "baseAmountAbsent=16",
            "probeFailed=17",
            "recordFailed=18",
            "recordDuplicate=19",
            "elapsedMillis=20",
        ).forEach { pair -> line shouldContain pair }
    }

    /**
     * **계수는 run 이 끝난 뒤에 읽힌다**(조립 시점이 아니다) — 러너가 값이 아니라 함수를 받는
     * 이유다. 함수가 아니라 값이었다면 이 단언은 조립 시점의 0 을 보게 된다.
     */
    @Test
    fun `계수는 run 이 끝난 뒤에 읽힌다`() {
        val log = RecordingCommitLog()
        var reads = 0

        runnerFor(healthyRuns(accounts = 1), log, noopTermination(), shadowCounts = {
            reads += 1
            MlShadowCounts(attempted = reads)
        }).run(DefaultApplicationArguments())

        reads shouldBe 1
        log.written.single { it.contains("shadow") } shouldContain "attempted=1"
    }

    private fun noopTermination() = CollectionTermination { }
}
