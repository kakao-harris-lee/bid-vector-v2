package bidvector.app.evaluation

import bidvector.adapters.evaluation.EvaluationCommitRuns
import bidvector.adapters.ml.MlShadowHandle
import bidvector.adapters.ml.openMlShadow
import bidvector.adapters.notificationinbox.JdbcNotificationAudience
import bidvector.adapters.notificationinbox.JdbcNotificationInbox
import bidvector.app.wiring.EvaluationCommitProperties
import bidvector.app.wiring.EvaluationCommitWiring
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
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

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
        val on = evaluateWith(shadowHandle = handle)

        // **trace 축만 뺀다** — correlation id 는 후보마다 새로 만들어지는 값이라 두 run 에서 다른
        // 것이 정상이고(그 사실을 실측했다), 나머지 **모든 칸**은 같아야 한다.
        on.withoutTrace() shouldBe off.withoutTrace()
        // 비공허성 둘: 비교할 것이 있었고, 가린 축이 실제로 거기 있었다.
        on.shouldNotBeEmpty()
        on.withoutTrace().all { it.contains(TRACE_MASK) } shouldBe true
    }

    @Test
    fun `손잡이를 준 run 만 행을 적고 그 계수가 움직인다`() {
        val before = shadowRowCount()

        evaluateWith(shadowHandle = null)
        val afterOff = shadowRowCount()
        evaluateWith(shadowHandle = handle)
        val afterOn = shadowRowCount()

        // 꺼짐은 행을 더하지 않는다.
        afterOff shouldBe before
        // 켜짐은 후보 하나에 한 행.
        (afterOn - afterOff) shouldBe 1
        // **운반이 섰다는 증거** — 그 분석기가 실제로 불렸다(기록 자체는 저장소가 하므로 계수가 축이다).
        (handle.counts().attempted >= 1) shouldBe true
        (handle.counts().baseAmountAbsent >= 1) shouldBe true
    }

    private fun evaluateWith(shadowHandle: MlShadowHandle?): List<CandidateEvaluation> {
        val runs = commitRuns(shadowHandle)
        val run = requireNotNull(runs.forAccount(account, channelHolder = account)) { "전략이 있으므로 run 이 선다" }
        return runBlocking { run.evaluate() }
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

        private lateinit var handle: MlShadowHandle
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
            // **주소는 닿지 않아도 된다** — 채널은 게으르게 연결하고, seed 공고에 기초금액이 없어
            // 예측 호출 자체가 일어나지 않는다. 읽기 포트도 부르지 않으므로 값으로 꽂는다.
            handle =
                openMlShadow(
                    address = "127.0.0.1:1",
                    dataSource = fixture.dataSource(),
                    notices = NoticeReader { null },
                    openings = OpeningResultReader { null },
                    clock = fixture.bean(Clock::class.java),
                )
        }

        @JvmStatic
        @AfterAll
        fun stop() {
            handle.close()
            fixture.stop()
        }
    }
}
