package bidvector.app.http

import bidvector.adapters.evaluation.NoticeWatchSubjectPort
import bidvector.app.wiring.BidPriceRequestFactory
import bidvector.app.wiring.BidPriceRequestOutcome
import bidvector.app.wiring.BidPriceRequestRun
import bidvector.decision.MlUnavailableReason
import bidvector.procurement.Notice
import bidvector.qualification.LicenseJudgement
import bidvector.qualification.LicenseName
import bidvector.qualification.LicenseVerdict
import bidvector.qualification.LmtGrpNo
import bidvector.qualification.RequirementGroupId
import bidvector.qualification.UncertainReason
import bidvector.workflow.evaluation.EvaluationSnapshotWrite
import bidvector.workflow.evaluation.MlAnalysisOutcome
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
            LicenseJudgement(
                verdict = LicenseVerdict.Uncertain(UncertainReason.RequirementDataAbsent),
                requiredLicenses = null,
                requirementSourceFields = emptySet(),
                unparsableRowCount = 2,
                validity = licenseJudgementFixture().validity,
                policyVersion = licenseJudgementFixture().policyVersion,
            ),
        )
    }

    @Test
    fun `자격 부적격 평가가 응답 전수로 복원된다`() {
        val ineligible =
            LicenseJudgement(
                verdict =
                    LicenseVerdict.Ineligible(
                        missingByGroup =
                            mapOf(
                                RequirementGroupId.Numbered(LmtGrpNo("1")) to setOf(LicenseName("토목공사업")),
                                RequirementGroupId.Ungrouped to setOf(LicenseName("건축공사업")),
                            ),
                    ),
                requiredLicenses = setOf(LicenseName("토목공사업"), LicenseName("건축공사업")),
                requirementSourceFields = licenseJudgementFixture().requirementSourceFields,
                unparsableRowCount = 0,
                validity = licenseJudgementFixture().validity,
                policyVersion = licenseJudgementFixture().policyVersion,
            )
        assertRestoresIdentically(bidPriceNotice(), ineligible)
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
        val write = failing.store(TEST_BID_ACCOUNT, snapshot)
        write shouldBe EvaluationSnapshotWrite.Failed

        val live = bidPriceRequestResponseOf(run, evaluation, 0, NotificationInboxOutcome.Created, write)

        live.snapshot.snapshotRecordState shouldBe SnapshotRecordState.NOT_RECORDED.name
        live.snapshot.snapshotNotRecordedReason shouldBe SnapshotNotRecordedReason.SNAPSHOT_WRITE_FAILED.name
        withClue("적재 실패가 판정을 되돌리지 않는다") { live.outcome shouldBe "REACHED" }
        withClue("적재되지 않았으니 복원할 것도 없다") {
            failing.latest(TEST_BID_ACCOUNT, bidPriceNotice().id) shouldBe null
        }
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
        val write = store.store(TEST_BID_ACCOUNT, snapshot)
        write shouldBe EvaluationSnapshotWrite.Stored

        val live = bidPriceRequestResponseOf(run, evaluation, currentActiveBids, inbox, write)
        val restored = bidPriceResponseFromSnapshot(requireNotNull(store.latest(TEST_BID_ACCOUNT, notice.id)))

        // 적재 결과 군만 맞춰 둔다 — 복원 응답은 늘 `RECORDED` 이고 그것이 사실이다.
        withClue("복원 응답이 살아 있는 응답과 칸 하나라도 다르다") {
            restored shouldBe live.copy(snapshot = restored.snapshot)
        }
        withClue("복원 응답의 적재 결과는 늘 적혔다는 사실이다") {
            restored.snapshot shouldBe SnapshotFields(SnapshotRecordState.RECORDED.name, null)
        }
    }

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
            ).forRequest(TEST_BID_ACCOUNT, notice.id, 0)
        return (outcome as BidPriceRequestOutcome.Prepared).run
    }
}
