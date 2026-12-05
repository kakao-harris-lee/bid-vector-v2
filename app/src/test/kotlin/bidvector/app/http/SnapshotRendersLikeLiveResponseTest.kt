package bidvector.app.http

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
import bidvector.strategy.OperatorStrategy
import bidvector.strategy.WatchRuleId
import bidvector.workflow.evaluation.EVALUATION_LADDER_POLICY_VERSION
import bidvector.workflow.evaluation.EvaluationRequestKey
import bidvector.workflow.evaluation.EvaluationSnapshot
import bidvector.workflow.evaluation.EvaluationSnapshotWrite
import bidvector.workflow.evaluation.EvaluationStage
import bidvector.workflow.evaluation.SnapshotBaseAmountResolution
import bidvector.workflow.evaluation.SnapshotDropStage
import bidvector.workflow.evaluation.SnapshotMlUnavailableReason
import bidvector.workflow.evaluation.SnapshotWatchRule
import bidvector.workflow.evaluation.snapshotDropStageOf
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
     * **감시 게이트 거절 갈래**(cr r1 OQ-2) — 앞 판의 세 갈래는 사다리 도달 둘 + 자격 게이트 드롭
     * 이라, 걸린 감시 규칙 칸(`failedWatchRuleIds`)이 양쪽 모두 빈 목록이어서 **공허하게** 지났다.
     *
     * **걸린 규칙은 하나다 — 그것이 커널의 결정이다**(D-9). 제외 규칙 둘이 동시에 매치해도
     * `WatchRules.evaluate` 는 `Rejected(setOf(먼저인 규칙))` 으로 **첫 축만** 싣는다(실측:
     * `combineAxes` 의 `firstOrNull`). 그래서 「규칙 둘인 행에서 두 배열의 순서가 갈리는가」라는
     * 물음은 오늘 **닿지 않는 자리**다. 그 물음을 닫는 것은 이 갈래가 아니라 아래 어휘 등식이다.
     */
    @Test
    fun `감시 게이트에서 거절된 평가가 응답 전수로 복원된다`() {
        assertRestoresIdentically(
            notice = bidPriceNotice(title = "제외어가 든 공고"),
            judgement = licenseJudgementFixture(),
            strategy = bidPriceStrategy(excludeKeywordTerms = listOf("제외어")),
        ) { snapshot ->
            withClue("감시 거절 갈래가 아니다 — 이 갈래의 칸들이 공허하다") {
                snapshot.evaluation.dropStage shouldBe SnapshotDropStage.WATCH_GATE
                snapshot.evaluation.failedWatchRules shouldBe listOf(SnapshotWatchRule.EXCLUDE_KEYWORD)
            }
        }
    }

    /**
     * **두 어휘가 같은 낱말이고, 그래서 두 정렬이 갈리지 않는다**(cr r1 OQ-2).
     *
     * 이 축은 두 자리가 각자 정렬한다 — 살아 있는 쪽은 토큰 **문자열**을 `sorted()` 하고, 얼린 쪽은
     * 열거를 정렬한다. 앞 판의 얼린 쪽은 **열거 순서**(ordinal)였고 그 둘은 다른 순서다
     * (`EXCLUDE_KEYWORD` 는 낱말로 둘째, 열거로 다섯째다) — 걸린 규칙이 둘 이상인 행에서 복원
     * 응답이 **순서만 다른 같은 집합**을 내고 객체 등식이 깨진다. 얼린 쪽을 낱말 순서로 옮겼고,
     * 이 test 는 그 전제를 잠근다: **두 어휘의 낱말 집합이 같다면** 같은 축으로 정렬한 두 목록은
     * 어떤 부분집합에서도 같다.
     *
     * 낱말을 손으로 적지 않는다 — 양쪽 전수에서 뽑고, 한쪽에만 규칙이 늘면 계수 단언이 먼저 멈춘다.
     */
    @Test
    fun `감시 규칙 어휘와 얼린 어휘가 같은 낱말 집합이다`() {
        val liveTokens = WatchRuleId::class.sealedSubclasses.mapNotNull { it.objectInstance }.map { it.token() }

        withClue("sealed 하위 타입을 하나도 못 뽑았다 — 등식이 공허하다") {
            liveTokens.size shouldBe SnapshotWatchRule.entries.size
        }
        liveTokens.sorted() shouldBe SnapshotWatchRule.entries.map { it.name }.sorted()
    }

    /**
     * **얼린 쪽의 정렬이 응답의 정렬과 같은 축이다**(cr r1 OQ-2). 얼린 쪽은 열거를 `sorted()` 하고
     * (자연 순서 = ordinal) 응답은 낱말을 `sorted()` 한다 — 그 둘이 같으려면 **선언 순서가 낱말
     * 순서**여야 한다. 비교자로 맞추지 않는 까닭은 합성 비교자 클래스가 jar 내용·패키지 귀속
     * 게이트에 걸리기 때문이다(D-17D-25).
     *
     * 그래서 이 단언이 그 축의 유일한 증인이다 — 어휘를 하나 끼워 넣으면서 자리를 틀리면 여기서
     * 멈춘다(그 편집은 둘 다 초록인 채로 두 배열의 순서만 갈라 놓는다).
     */
    @Test
    fun `얼린 감시 규칙 열거의 선언 순서가 낱말 순서다`() {
        val declared = SnapshotWatchRule.entries.map { it.name }

        declared shouldBe declared.sorted()
    }

    /**
     * **행에 적히는 정책 version 이 판정에 쓰인 그 version 이다**(codex r1 H4).
     *
     * 이 축은 **응답에 칸이 없다** — 그래서 피복 등식(복원 == 살아 있는 응답)이 이 값을 보지 못한다.
     * 값을 틀리게 적는 편집(상수를 손으로 박거나 다른 정책의 version 을 넘기는 것)은 다른 모든
     * 자리에서 초록이고, 그 행은 **영영 식별할 수 없는 행**이 된다. 그래서 이 자리가 그 값의 유일한
     * 증인이다.
     *
     * 하한 쪽은 **요청 묶음이 해소한 그 version** 과 맞댄다(값 복사가 아니라 같은 출처다). 사다리
     * 쪽은 커널이 알림 payload 에 싣는 **같은 `val`** 과 맞댄다 — payload 자체는 이 이음매에서
     * 읽을 수 없으므로(기록 포트가 묶음 속이다) 그 상수가 대리 증인이고, 손으로 박은 리터럴은
     * 그래도 잡힌다.
     */
    @Test
    fun `얼린 정책 version 둘이 판정의 출처와 같다`() {
        val (run, snapshot) = evaluatedAndProjected()

        withClue("하한 신뢰 판정의 정책 version 이 요청이 해소한 것과 다르다") {
            snapshot.floorRate.policyVersion shouldBe run.floorTrustPolicy.version
        }
        withClue("판정 사다리의 정책 version 이 커널이 쓰는 것과 다르다") {
            snapshot.ladderPolicyVersion shouldBe EVALUATION_LADDER_POLICY_VERSION
        }
    }

    /**
     * **얼린 공고 판 번호가 평가가 읽은 판이다**(vr r1 F-7). 이 칸은 **wire 에 닿지 않으므로** 복원
     * 등식이 지나가지 못한다 — 등식은 스냅샷에서 읽어 스냅샷으로 되돌리니 출처가 틀려도 선다.
     * 그래서 이 자리가 이음매의 유일한 증인이다: 포트가 공고와 **같은 읽기에서** 낸 수와 적힌 칸이
     * 같아야 한다. 이중체는 등재 순서로 `2` 부터 내므로 어딘가에 박힌 `1` 과 구별된다.
     */
    @Test
    fun `얼린 공고 판 번호가 포트가 낸 판과 같다`() {
        val (run, snapshot) = evaluatedAndProjected()

        withClue("묶음이 든 판 번호가 포트가 낸 수가 아니다") { run.noticeRevisionNumber shouldBe 2L }
        withClue("얼린 칸이 묶음이 든 판과 다르다") {
            snapshot.noticeRevisionNumber shouldBe run.noticeRevisionNumber
        }
    }

    /**
     * 평가 한 번을 돌려 **그 묶음과 투영**을 함께 낸다. 증인 test 둘이 같은 여섯 인자를 적지 않게
     * 하려는 것이고(중복 래칫), 투영의 입력이 한자리에 있어 「무엇이 그 칸을 만들었는가」가 읽힌다.
     */
    private fun evaluatedAndProjected(): Pair<BidPriceRequestRun, EvaluationSnapshot> {
        val run = runFor(bidPriceNotice(), licenseJudgementFixture(), InMemoryEvaluationSnapshotStore())
        val evaluation = runBlocking { run.evaluate() }
        return run to
            evaluationSnapshotOfRun(
                run = run,
                evaluation = evaluation,
                currentActiveBids = 0,
                inbox = NotificationInboxOutcome.Created,
                evaluatedAt = clock.now(),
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
        val write = failing.store(account, EvaluationRequestKey(nextEvaluationRequestKey()), snapshot)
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
     * **탈락 단계의 표시 어휘와 얼린 어휘가 전수에서 같다.** 복원 쪽은 얼린 열거의 `name` 을 그대로
     * 싣고 살아 있는 쪽은 `stageCode` 를 지난다 — 둘이 갈리면 같은 탈락이 방문마다 다른 단계를
     * 말한다. 위 전수 등식은 `LICENSE_GATE` 갈래 하나만 지나므로 나머지 여섯은 이 자리가 잰다.
     *
     * 기댓값을 손으로 적지 않는다 — sealed 하위 타입 전수에서 뽑고, 단계가 늘면 투영의 소진
     * `when` 이 먼저 멈춘다.
     */
    @Test
    fun `탈락 단계의 표시 어휘와 얼린 어휘가 전수에서 같다`() {
        val stages = EvaluationStage::class.sealedSubclasses.mapNotNull { it.objectInstance }

        withClue("sealed 하위 타입을 하나도 못 뽑았다 — 등식이 공허하다") {
            stages.size shouldBe SnapshotDropStage.entries.size
        }
        stages.forEach { stage ->
            withClue(stage.toString()) { stageCode(stage) shouldBe snapshotDropStageOf(stage).name }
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
        strategy: OperatorStrategy = bidPriceStrategy(),
        /** 이 갈래가 **실제로 그 갈래였는지** 재는 자리 — 등식만으로는 공허하게 지날 수 있다. */
        assertBranch: (EvaluationSnapshot) -> Unit = {},
    ) {
        val store = InMemoryEvaluationSnapshotStore()
        val run = runFor(notice, judgement, store, strategy)
        val evaluation = runBlocking { run.evaluate() }
        val snapshot =
            evaluationSnapshotOfRun(
                run = run,
                evaluation = evaluation,
                currentActiveBids = currentActiveBids,
                inbox = inbox,
                evaluatedAt = clock.now(),
            )
        val write = store.store(account, EvaluationRequestKey(nextEvaluationRequestKey()), snapshot)
        write shouldBe EvaluationSnapshotWrite.Stored
        assertBranch(snapshot)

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
        strategy: OperatorStrategy = bidPriceStrategy(),
    ): BidPriceRequestRun =
        preparedBidPriceRun(notice, judgement, clock, account, snapshots = snapshots, strategy = strategy)
}
