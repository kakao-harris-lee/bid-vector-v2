package bidvector.app.evaluation

import bidvector.adapters.evaluation.EvaluationCommitRuns
import bidvector.adapters.ml.MlShadowHandle
import bidvector.adapters.ml.openMlShadow
import bidvector.adapters.notificationinbox.JdbcNotificationInbox
import bidvector.app.collection.CollectionTermination
import bidvector.app.wiring.EvaluationCommitProperties
import bidvector.app.wiring.EvaluationCommitWiring
import bidvector.app.wiring.EvaluationProperties
import bidvector.procurement.NoticeReader
import bidvector.procurement.OpeningResultReader
import bidvector.sharedkernel.AccountId
import bidvector.workflow.evaluation.CandidateEvaluation
import bidvector.workflow.evaluation.CandidateSourcePort
import bidvector.workflow.evaluation.CorrelationIdFactory
import bidvector.workflow.evaluation.LicenseGatePort
import bidvector.workflow.evaluation.MlAnalysisPort
import bidvector.workflow.evaluation.WatchSubjectPort
import bidvector.workflow.notificationinbox.NotificationAudience
import bidvector.workflow.strategy.Clock
import bidvector.workflow.strategy.StrategyRepository
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import org.springframework.boot.DefaultApplicationArguments

/**
 * **손잡이가 커밋 run 까지 실려 가는가**(M16/16C r1 vr F4) — 그리고 그때 **후보 결과가 꺼짐과 값으로
 * 같은가**(D-16C-1 의 증인을 run 단위로).
 *
 * ## 왜 이 test 가 필요한가
 *
 * 앞 판에서 운반은 조립의 한 줄(`shadowHandle?.analysis ?: mlAnalysisPort`)이었고 그것을 **부르는
 * test 가 없었다**. 그래서 그 줄을 `mlAnalysisPort` 로 되돌리는 변이(shadow 가 조용히 꺼진다)를 잡을
 * 자리가 비어 있었다. 위험한 방향은 아니지만(새는 쪽이 아니라 꺼지는 쪽) 「값이 wire 에 닿는가」가
 * 미측정이었다.
 *
 * ## 무엇을 재는가
 *
 * 같은 DB·같은 계정·같은 공고에서 **production 조립**(`EvaluationCommitWiring`)을 두 번 세운다 —
 * 손잡이를 주고, 안 주고. ① 후보 결과 목록이 **값으로 같다** ② 켠 쪽만 행을 적는다 ③ 손잡이의 계수가
 * 움직인다(= 그 분석기가 실제로 불렸다 — 운반이 섰다는 증거).
 *
 * seed 공고는 기초금액이 **없다**(fixture 의 그 공고). 그래서 shadow 는 표본 조회도 예측 호출도 하지
 * 않고 `BASE_AMOUNT_ABSENT` 한 행만 적는다 — 서빙도 네트워크도 필요 없고, 재는 축(운반·등식)은 그대로다.
 */
class ShadowCommitRunCarriageTest {
    @Test
    fun `손잡이를 준 run 과 안 준 run 의 후보 결과가 값으로 같다`() {
        val off = evaluateWith(shadowHandle = null)
        val on = ownHandle().use { own -> evaluateWith(shadowHandle = own) }

        // **trace 축만 뺀다** — correlation id 는 후보마다 새로 만들어지는 값이라 두 run 에서 다른
        // 것이 정상이고(그 사실을 실측했다), 나머지 **모든 칸**은 같아야 한다.
        on.withoutTrace() shouldBe off.withoutTrace()
        // 비공허성 둘: 비교할 것이 있었고, 가린 축이 실제로 거기 있었다.
        on.shouldNotBeEmpty()
        on.withoutTrace().all { it.contains(TRACE_MASK) } shouldBe true
    }

    /**
     * **이 test 는 자기 손잡이를 짓는다**(r2 cr A2-M1). 앞 판은 companion 의 손잡이 하나를 두
     * test 가 나눠 썼고, `run_id` 가 인스턴스 생성 시점에 정해지므로 **둘의 행 키가 같았다**. 그래서
     * 「행이 하나 늘었다」가 **메서드 실행 순서**(JUnit 의 이름 hashCode 정렬)에만 걸려 초록이었다 —
     * 이름을 고치거나 세째 test 를 더하면 코드와 무관한 이유로 붉고, 그때 흔한 수선은 단언을
     * `>= 0` 으로 약화하는 것이다(그러면 D-16C-1 증인이 공허해진다). 순서를 못 박는 대신 **결합을
     * 없앤다**.
     */
    @Test
    fun `손잡이를 준 run 만 행을 적고 그 계수가 움직인다`() {
        ownHandle().use { own ->
            val before = shadowRowCount()

            evaluateWith(shadowHandle = null)
            val afterOff = shadowRowCount()
            evaluateWith(shadowHandle = own)
            val afterOn = shadowRowCount()

            // 꺼짐은 행을 더하지 않는다.
            afterOff shouldBe before
            // 켜짐은 후보 하나에 한 행.
            (afterOn - afterOff) shouldBe 1
            // **운반이 섰다는 증거** — 그 분석기가 실제로 불렸다(기록은 저장소가 하므로 계수가 축이다).
            own.counts().attempted shouldBe 1
            own.counts().baseAmountAbsent shouldBe 1
            own.counts().recordDuplicate shouldBe 0
        }
    }

    /**
     * **같은 손잡이로 두 번 돌면 둘째 행은 버려지고 그 사실이 계수에 남는다**(r2 vr R2-F4 ·
     * cr A2-L1). 키가 `(run_id, 계정, 공고)` 이고 `run_id` 는 손잡이당 하나라, 같은 손잡이의 둘째
     * 평가는 같은 키를 쓴다 — 멱등이 「행을 잃지 않는다」를 뜻하려면 그 수가 **보여야** 한다.
     *
     * 이 자리가 손잡이의 **계수 합산**(래퍼 + 저장소)을 지나는 유일한 test 다.
     */
    @Test
    fun `같은 손잡이로 두 번 돌면 버린 쓰기가 계수에 남는다`() {
        ownHandle().use { own ->
            val before = shadowRowCount()

            evaluateWith(shadowHandle = own)
            evaluateWith(shadowHandle = own)

            // 행은 하나만 늘었다.
            (shadowRowCount() - before) shouldBe 1
            // 결말 계수는 둘이고, 버린 쓰기가 그 차이를 든다.
            own.counts().attempted shouldBe 2
            own.counts().recordDuplicate shouldBe 1
        }
    }

    /**
     * **러너 쪽 운반**(r2 vr R2-F5) — `evaluationCommitRunner(…, shadowHandle)` 의
     * `shadowCounts = shadowHandle?.let { … }` 를 부르는 test 가 없었다(`command grep` 0 건).
     * 끊기면 **줄이 사라지는** 쪽이라 위험한 방향은 아니지만, 그 줄이 「기록이 전부 실패해도 run 은
     * 성공한다」를 말하는 **유일한 자리**다(끝 줄 KDoc).
     *
     * appender 는 **이 러너의 로거 하나**에 붙인다(root 가 아니다 — 공유 하네스에서 root 를 열면
     * 남의 줄을 집는다). 끝나면 떼고 멈춘다.
     */
    @Test
    fun `손잡이를 준 러너만 shadow 끝 줄을 적는다`() {
        val logger = LoggerFactory.getLogger(EvaluationCommitRunner::class.java) as Logger
        val sink = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(sink)
        try {
            ownHandle().use { own ->
                runnerFor(shadowHandle = null).run(DefaultApplicationArguments())
                val withoutHandle = sink.list.count { it.formattedMessage.contains("shadow attempted=") }

                runnerFor(shadowHandle = own).run(DefaultApplicationArguments())
                val withHandle = sink.list.count { it.formattedMessage.contains("shadow attempted=") }

                // 꺼짐은 줄을 더하지 않는다 · 켜짐은 하나 더한다.
                withoutHandle shouldBe 0
                (withHandle - withoutHandle) shouldBe 1
                // 그 줄이 **이 손잡이의 계수**를 들었다(운반이 섰다는 증거 — 상수가 아니다).
                sink.list
                    .map { it.formattedMessage }
                    .last { it.contains("shadow attempted=") } shouldContain
                    "attempted=${own.counts().attempted}"
            }
        } finally {
            logger.detachAppender(sink)
            sink.stop()
        }
    }

    /** **production 조립의 러너**다 — 종료 자리만 아무것도 하지 않는 것으로 바꾼다. */
    private fun runnerFor(shadowHandle: MlShadowHandle?): EvaluationCommitRunner =
        EvaluationCommitWiring().evaluationCommitRunner(
            runs = commitRuns(shadowHandle),
            properties = EvaluationProperties(candidateCap = CARRIAGE_CANDIDATE_CAP),
            clock = fixture.bean(Clock::class.java),
            termination = CollectionTermination { },
            shadowHandle = shadowHandle,
        )

    private fun evaluateWith(shadowHandle: MlShadowHandle?): List<CandidateEvaluation> {
        val runs = commitRuns(shadowHandle)
        val run = requireNotNull(runs.forAccount(account, channelHolder = account)) { "전략이 있으므로 run 이 선다" }
        return runBlocking { run.evaluate().evaluations }
    }

    /** **production 조립을 지난다** — 운반 한 줄을 test 가 직접 부르는 자리가 여기다. */
    private fun commitRuns(shadowHandle: MlShadowHandle?): EvaluationCommitRuns =
        EvaluationCommitWiring().evaluationCommitRuns(
            dataSource = fixture.dataSource(),
            strategyReader = fixture.bean(StrategyRepository::class.java),
            candidateSourcePort = fixture.bean(CandidateSourcePort::class.java),
            watchSubjectPort = fixture.bean(WatchSubjectPort::class.java),
            licenseGatePort = fixture.bean(LicenseGatePort::class.java),
            mlAnalysisPort = fixture.bean(MlAnalysisPort::class.java),
            correlationIdFactory = fixture.bean(CorrelationIdFactory::class.java),
            clock = fixture.bean(Clock::class.java),
            commitProperties = EvaluationCommitProperties(currentActiveBids = 0),
            notificationInboxPort = JdbcNotificationInbox(fixture.dataSource()),
            notificationAudiencePort = { NotificationAudience.Accounts(listOf(account)) },
            release = fixture.release,
            shadowHandle = shadowHandle,
        )

    /**
     * 후보 결과를 **trace 축만 가려** 견준다. 왜 `toString` 인가: 이 sealed 의 변종마다 칸이 다르고
     * 생성자가 `internal` 이라 값을 지어 비교할 수 없다. `toString` 은 **모든 칸**을 담으므로, 칸이
     * 하나 늘어도 그 비교에 자동으로 들어온다 — 손으로 고른 칸 목록보다 넓다.
     */
    private fun List<CandidateEvaluation>.withoutTrace(): List<String> =
        map { evaluation -> evaluation.toString().replace(UUID_SHAPE, TRACE_MASK) }

    /**
     * **test 마다 새 손잡이** — `run_id` 가 인스턴스 생성 시점에 정해지므로 손잡이가 곧 run 의
     * 정체성이고, 손잡이를 나눠 쓰면 test 들이 같은 행 키를 다툰다(r2 cr A2-M1).
     *
     * **주소는 닿지 않아도 된다** — 채널은 게으르게 연결하고, seed 공고에 기초금액이 없어 예측 호출
     * 자체가 일어나지 않는다. 읽기 포트도 부르지 않으므로 값으로 꽂는다.
     */
    private fun ownHandle(): MlShadowHandle =
        openMlShadow(
            address = "127.0.0.1:1",
            dataSource = fixture.dataSource(),
            notices = NoticeReader { null },
            openings = OpeningResultReader { null },
            clock = fixture.bean(Clock::class.java),
        )

    private fun shadowRowCount(): Int =
        fixture.adminDataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery("SELECT count(*) FROM ml_shadow_prediction").use { rs ->
                    rs.next()
                    rs.getInt(1)
                }
            }
        }

    private companion object {
        private val fixture =
            CommitRunE2EFixture(seededRevision = 0, maxActiveBids = 10, candidateCap = CARRIAGE_CANDIDATE_CAP)

        private lateinit var account: AccountId

        /** 후보 상한은 이 test 의 축이 아니다 — 하나를 돌릴 만큼만 준다. */
        private const val CARRIAGE_CANDIDATE_CAP = 10

        private const val TRACE_MASK = "<trace>"

        /** correlation id 의 꼴(UUID) — 이 축만 가린다. */
        private val UUID_SHAPE =
            Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

        @JvmStatic
        @BeforeAll
        fun start() {
            fixture.start()
            account = AccountId(fixture.primaryAccount)
        }

        @JvmStatic
        @AfterAll
        fun stop() {
            fixture.stop()
        }
    }
}
