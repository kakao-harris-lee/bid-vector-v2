package bidvector.app.http

import bidvector.adapters.evaluation.NoticeWatchSubjectPort
import bidvector.app.wiring.BidPriceRequestFactory
import bidvector.app.wiring.BidPriceRequestOutcome
import bidvector.app.wiring.BidPriceRequestRun
import bidvector.decision.MlUnavailableReason
import bidvector.procurement.Notice
import bidvector.procurement.ResolvedBaseAmount
import bidvector.qualification.LicenseJudgement
import bidvector.qualification.LicenseName
import bidvector.qualification.LicenseVerdict
import bidvector.qualification.LmtGrpNo
import bidvector.qualification.RequirementGroupId
import bidvector.qualification.UncertainReason
import bidvector.sharedkernel.AccountId
import bidvector.workflow.evaluation.EvaluationSnapshotWrite
import bidvector.workflow.evaluation.MlAnalysisOutcome
import bidvector.workflow.evaluation.SnapshotBaseAmountResolution
import bidvector.workflow.evaluation.SnapshotMlUnavailableReason
import bidvector.workflow.evaluation.snapshotMlUnavailableReasonOf
import bidvector.workflow.notificationinbox.NotificationInboxOutcome
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * **얼린 평가가 응답 전수를 복원한다**(M17/17D ①, 계약 D-17D-3) — 이 slice 의 피복 게이트다.
 *
 * 단언은 **응답 객체 하나의 등식**이다: 살아 있는 조립(`bidPriceRequestResponseOf`)이 낸 응답과,
 * 그 실행에서 얼린 스냅샷을 복원 렌더러(`bidPriceResponseFromSnapshot`)에 넣어 낸 응답이 같다.
 *
 * **왜 칸 이름을 적지 않는가**: 적으면 응답에 칸을 더하면서 이 목록을 갱신하지 않는 편집이 초록으로
 * 지난다(장부 하나를 더 두는 셈이다). 객체 등식은 **그 편집 자체를 붉게 만든다** — 새 칸이 입력을
 * 나르면 복원 쪽이 그것을 낼 길이 없어 두 응답이 갈린다. 칸이 상수이거나 저장된 축의 순함수일 때만
 * 등식이 유지되고, 그것이 정확히 「얼리지 않아도 되는 칸」의 정의다.
 *
 * **[SnapshotFields] 군만 뺀다** — 그 둘은 이 **요청**의 적재 결과이고 평가의 성질이 아니다(복원
 * 응답에서는 늘 `RECORDED` 다). 빼는 방식은 「복사 뒤 치환」이다: 칸 이름을 열거하지 않으므로
 * 새 칸이 생겼을 때 이 자리가 조용히 좁아지지 않는다.
 *
 * 갈래를 **셋** 돈다 — 사다리 도달(자격 적격) · 사다리 도달(자격 불확실) · **자격 게이트 드롭**
 * (부적격). 마지막이 `NOT_REACHED` 갈래라 드롭 단계·사유·그룹별 누락 칸이 비공허로 지난다. 한
 * 갈래만 돌면 그 갈래가 쓰지 않는 칸은 양쪽이 `null` 이라 등식이 공허하게 초록이다.
 */
class SnapshotRendersLikeLiveResponseTest {
    private val clock = FixedClock(Instant.parse("2026-10-23T00:00:00Z"))

    @Test
    fun `사다리에 이른 평가가 응답 전수로 복원된다`() {
        assertRestoresIdentically(bidPriceNotice(), licenseJudgementFixture())
    }

    @Test
    fun `자격 불확실 평가가 응답 전수로 복원된다`() {
        assertRestoresIdentically(
            bidPriceNotice(),
            licenseJudgementFixture(
                verdict = LicenseVerdict.Uncertain(UncertainReason.RequirementDataAbsent),
                requiredLicenses = null,
                unparsableRowCount = 2,
                sourceFields = emptySet(),
            ),
        )
    }

    /**
     * 그룹이 **둘**이고 한쪽이 「묶이지 않음」이다 — 그룹 라벨 codec 의 두 갈래가 왕복에 실제로
     * 닿는 유일한 갈래다(한 갈래만 돌면 접두사 규칙이 미측정으로 남는다).
     */
    @Test
    fun `자격 부적격 평가가 응답 전수로 복원된다`() {
        val missing =
            mapOf(
                RequirementGroupId.Numbered(LmtGrpNo("1")) to setOf(LicenseName("토목공사업")),
                RequirementGroupId.Ungrouped to setOf(LicenseName("건축공사업")),
            )
        assertRestoresIdentically(
            bidPriceNotice(),
            licenseJudgementFixture(
                verdict = LicenseVerdict.Ineligible(missing),
                requiredLicenses = listOf(LicenseName("토목공사업"), LicenseName("건축공사업")),
                missingByGroup = missing,
            ),
        )
    }

    /**
     * 적재가 실패한 요청 — **평가 응답은 그대로 나가고** 그 사실이 두 칸으로 실린다. 등식 축이
     * 아니라 **거동 축**이다(복원할 것이 없으므로 비교 대상이 없다).
     */
    @Test
    fun `적재가 실패해도 평가 응답은 그대로 나가고 사유를 싣는다`() {
        val failing = InMemoryEvaluationSnapshotStore(failing = true)
        val run = runFor(bidPriceNotice(), licenseJudgementFixture(), failing)
        val evaluation = runBlocking { run.evaluate() }
        val snapshot =
            evaluationSnapshotOfRun(
                run = run,
                evaluation = evaluation,
                currentActiveBids = 0,
                inbox = NotificationInboxOutcome.Created,
                evaluatedAt = clock.now(),
            )
        // 실패는 **이중체가 내는 것**이다 — 결과 값을 손으로 적으면 적재 경로를 지나지 않는다.
        val write = failing.store(account, snapshot)
        write shouldBe EvaluationSnapshotWrite.Failed

        val live = bidPriceRequestResponseOf(run, evaluation, 0, NotificationInboxOutcome.Created, write)

        live.snapshot.snapshotRecordState shouldBe SnapshotRecordState.NOT_RECORDED.name
        live.snapshot.snapshotNotRecordedReason shouldBe SnapshotNotRecordedReason.SNAPSHOT_WRITE_FAILED.name
        withClue("적재 실패가 판정을 되돌리지 않는다") { live.evaluation.outcome shouldBe "REACHED" }
        withClue("적재되지 않았으니 복원할 것도 없다") {
            failing.latest(account, bidPriceNotice().id) shouldBe null
        }
    }

    /**
     * **표시 어휘와 얼린 어휘가 같은 낱말이다** — 복원 쪽이 얼린 열거의 `name` 을 그대로 싣고 살아
     * 있는 쪽은 `mlUnavailableReasonCode` 를 지난다. 둘이 갈리면 같은 평가가 방문마다 다른 사유를
     * 말한다. 위 등식은 갈래 **하나**(점수 미제공)만 지나므로 나머지 열은 이 자리가 잰다.
     *
     * 기댓값을 손으로 적지 않는다 — sealed 하위 타입 전수에서 뽑고, 사유가 늘면 투영의 소진 `when`
     * 이 먼저 멈춘다.
     */
    @Test
    fun `ML 미가용 사유의 표시 어휘와 얼린 어휘가 전수에서 같다`() {
        val reasons = MlUnavailableReason::class.sealedSubclasses.mapNotNull { it.objectInstance }

        withClue("sealed 하위 타입을 하나도 못 뽑았다 — 등식이 공허하다") {
            reasons.size shouldBe SnapshotMlUnavailableReason.entries.size
        }
        reasons.forEach { reason ->
            withClue(reason.toString()) {
                mlUnavailableReasonCode(reason) shouldBe snapshotMlUnavailableReasonOf(reason).name
            }
        }
    }

    /**
     * **기초금액 해석 갈래의 수가 두 어휘에서 같다.** 투영의 소진 `when` 은 새 갈래를 **어딘가로**
     * 보내라고만 요구하므로, 이미 있는 값에 접어 넣는 편집이 컴파일을 지난다 — 그러면 복원이 다른
     * 해석을 말한다. 계수 등식이 그 편집을 붉게 만든다.
     */
    @Test
    fun `기초금액 해석 어휘가 도메인 갈래 수와 같다`() {
        val variants = ResolvedBaseAmount::class.sealedSubclasses

        variants.isEmpty() shouldBe false
        SnapshotBaseAmountResolution.entries.size shouldBe variants.size
    }

    private fun assertRestoresIdentically(
        notice: Notice,
        judgement: LicenseJudgement,
        currentActiveBids: Int = 0,
        inbox: NotificationInboxOutcome? = NotificationInboxOutcome.Created,
    ) {
        val store = InMemoryEvaluationSnapshotStore()
        val run = runFor(notice, judgement, store)
        val evaluation = runBlocking { run.evaluate() }
        val snapshot =
            evaluationSnapshotOfRun(
                run = run,
                evaluation = evaluation,
                currentActiveBids = currentActiveBids,
                inbox = inbox,
                evaluatedAt = clock.now(),
            )
        val write = store.store(account, snapshot)
        write shouldBe EvaluationSnapshotWrite.Stored

        val live = bidPriceRequestResponseOf(run, evaluation, currentActiveBids, inbox, write)
        val restored = bidPriceResponseFromSnapshot(requireNotNull(store.latest(account, notice.id)))

        // 적재 결과 군만 맞춰 둔다 — 복원 응답은 늘 `RECORDED` 이고 그것이 사실이다.
        withClue("복원 응답이 살아 있는 응답과 칸 하나라도 다르다") {
            restored shouldBe live.copy(snapshot = restored.snapshot)
        }
        withClue("복원 응답의 적재 결과는 늘 적혔다는 사실이다") {
            restored.snapshot shouldBe SnapshotFields(SnapshotRecordState.RECORDED.name, null)
        }
    }

    /**
     * 이 파일의 계정 — 같은 이름의 상수가 형제 test 둘에 있지만 **파일 private** 이라 보이지 않는다.
     * 공유로 올리지 않는 이유: 이 등식이 재는 것에 계정 값은 들어가지 않고(주체 하나로 적고 읽는다),
     * 공유 상수를 만들면 그 파일들의 격리 전제를 이 slice 가 함께 바꾼다.
     */
    private val account = AccountId(1)

    private fun runFor(
        notice: Notice,
        judgement: LicenseJudgement,
        snapshots: InMemoryEvaluationSnapshotStore,
    ): BidPriceRequestRun {
        val outcome =
            BidPriceRequestFactory(
                notices = FakeNoticeByIdPort(mapOf(notice.id to notice)),
                strategyRepository = TestStrategyRepository(bidPriceStrategy()),
                licenseJudgements = FakeLicenseJudgementPort(judgement),
                watchSubjects = NoticeWatchSubjectPort(),
                mlAnalysis =
                    CountingMlAnalysisPort(
                        MlAnalysisOutcome.Unavailable(MlUnavailableReason.ScoreNotProvided),
                    ),
                correlationIds = SequentialCorrelationIdFactory(),
                clock = clock,
                notificationInbox = InMemoryNotificationInbox(),
                evaluationSnapshots = snapshots,
            ).forRequest(account, notice.id, 0)
        return (outcome as BidPriceRequestOutcome.Prepared).run
    }
}
