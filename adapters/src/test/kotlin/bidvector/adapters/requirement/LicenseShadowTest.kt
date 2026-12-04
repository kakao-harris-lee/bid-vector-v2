package bidvector.adapters.requirement

import bidvector.adapters.evaluation.NoticeWatchSubjectPort
import bidvector.adapters.evaluation.strategyOf
import bidvector.adapters.ml.UnavailableMlAnalysis
import bidvector.procurement.Notice
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.NoticeTitle
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceEndpoint
import bidvector.qualification.LICENSE_QUALIFICATION_POLICY
import bidvector.qualification.LicenseEligibility
import bidvector.qualification.LicenseJudgement
import bidvector.qualification.LicenseName
import bidvector.qualification.LicenseQualificationPolicyData
import bidvector.qualification.LicenseVerdict
import bidvector.qualification.LmtGrpNo
import bidvector.qualification.LmtSno
import bidvector.qualification.OperatorLicenses
import bidvector.qualification.RequirementCollection
import bidvector.qualification.RequirementRow
import bidvector.qualification.RequirementSourceField
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.Resolution
import bidvector.strategy.StrategyDraft
import bidvector.strategy.StrategyRevision
import bidvector.workflow.evaluation.CandidateEvaluations
import bidvector.workflow.evaluation.CandidateScan
import bidvector.workflow.evaluation.CandidateSourcePort
import bidvector.workflow.evaluation.CapacityPort
import bidvector.workflow.evaluation.CapacitySnapshot
import bidvector.workflow.evaluation.CorrelationIdFactory
import bidvector.workflow.evaluation.EvaluateCandidatesUseCase
import bidvector.workflow.evaluation.LicenseGatePort
import bidvector.workflow.evaluation.LicenseJudgementPort
import bidvector.workflow.evaluation.NotificationRequest
import bidvector.workflow.evaluation.NotificationRequestOutcome
import bidvector.workflow.evaluation.NotificationRequestPort
import bidvector.workflow.evaluation.OperatorProfilePort
import bidvector.workflow.evaluation.ProfileFacts
import bidvector.workflow.event.CorrelationId
import bidvector.workflow.strategy.AppliedStrategy
import bidvector.workflow.strategy.Clock
import bidvector.workflow.strategy.StrategyRepository
import bidvector.workflow.suggestion.ListSuggestionsUseCase
import bidvector.workflow.suggestion.SuggestionList
import bidvector.workflow.suggestion.SuggestionState
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

/**
 * **`RecordOnly` 에서 사용자 가시 출력이 요건 표의 상태와 무관하다**(M17/17I D-6·D-11 수용 기준).
 *
 * ## 두 arm 이 무엇인가
 *
 * 「빈 요건 표」와 「찬 요건 표」를 **커널에 들어가는 `RequirementCollection` 으로** 만든다 —
 * `JdbcRequirementStore` 가 하는 일이 그 값을 내는 것 하나이고(그 왕복은
 * `JdbcRequirementStoreTest` 가 잠근다), 그래서 DB 두 상태를 세우지 않고 같은 명제를 잰다.
 * 두 arm 모두 **실 커널·실 정책**을 지난다 — 다른 것은 collection 하나뿐이다.
 *
 * ## 무엇을 등식으로 두는가
 *
 * ⓐ 포트 출력(verdict) — 실제 판정 **다섯 꼴 전수**에서 `RecordOnly` 의 값이 요건 부재와 같다.
 * ⓑ 평가 **봉투** 전체 — 칸 하나가 「요건이 찼다」를 누설하면 붉는다(7C ② 의 칸 넷이
 * `qualificationFieldsOf` 를 거쳐 사용자 응답에 나간다).
 * ⓒ **제안 목록**(`ListSuggestionsUseCase`) — 실 use case 다.
 * ⓓ **평가 결과 전체**(`EvaluateCandidatesUseCase`) — 알림 요청이 나오는 그 순회의 결과다.
 *
 * **알림 요청 자체를 등식의 칸으로 쓰지 않는 이유**: `NotificationRequest` 는 `Verdict.BidNow`
 * 를 요구하고 이 하네스의 ML 은 `UnavailableMlAnalysis` 라 **두 arm 모두 0 건**이다 — 그 등식은
 * 공허하다. 그래서 알림이 나오는 **유일한 자리**인 평가 결과 순회를 통째로 등식에 둔다(ⓓ):
 * 그 값이 같으면 그 순회가 내는 요청도 같고, `Enforcing` 에서는 ⓓ 가 **갈린다**(비공허).
 * 요청 목록은 둘 다 0 임을 **따로 단언**해 하네스가 조용히 바뀌는 것을 잡는다.
 *
 * ## 공허 방지
 *
 * 등식만 재면 shadow 가 아무것도 가리지 않아도 초록이다. 그래서 같은 입력에
 * `LicenseEnforcement.Enforcing` 을 넣은 **음성 대조**를 네 자리 모두에 붙인다 — 그쪽에서는
 * 값이 달라야 한다. `RecordOnly` 갈래를 `real` 로 바꿔치우는 변이는 이 음성 대조가 아니라
 * **등식 쪽**을 붉게 만든다(둘이 서로를 지탱한다).
 */
class LicenseShadowTest {
    @Test
    fun `RecordOnly 는 실제 판정 다섯 꼴 전부를 요건 부재와 같은 값으로 낸다`() {
        realVerdicts().shouldNotBeEmpty()

        realVerdicts().forEach { real ->
            recordingGate(LicenseEnforcement.RecordOnly, LicenseGatePort { _, _ -> real })
                .verdictFor(ACCOUNT, notice()) shouldEqualValue absentVerdict()
        }
    }

    @Test
    fun `Enforcing 은 실제 판정을 그대로 낸다 — 음성 대조`() {
        realVerdicts().forEach { real ->
            recordingGate(LicenseEnforcement.Enforcing, LicenseGatePort { _, _ -> real })
                .verdictFor(ACCOUNT, notice()) shouldEqualValue real
        }
    }

    @Test
    fun `RecordOnly 의 평가 봉투는 칸 전부가 요건 부재와 같다`() {
        recordingJudgement(LicenseEnforcement.RecordOnly, filledJudgementPort())
            .judgementFor(ACCOUNT, notice()) shouldEqualValue absentJudgement()
    }

    /**
     * shadow 가 **프로필을 읽지 않는** 근거를 이 자리에서도 잠근다 — 비교 대상은 **보유 선언이 있는
     * 계정**의 커널 값이다(`judgementOf` 가 `Declared` 를 넘긴다). 커널의 `DataAbsent` 분기가 보유
     * 선언을 보기 시작하면 이 등식이 붉는다. 커널 쪽 짝은 `LicenseEligibilityTest` 다.
     */
    @Test
    fun `shadow 의 기준선은 보유 선언을 읽지 않고도 오늘의 값과 같다`() {
        requirementAbsentJudgement(policy()) shouldEqualValue absentJudgement()
    }

    @Test
    fun `Enforcing 의 평가 봉투는 찬 요건을 싣는다 — 음성 대조`() {
        val port = recordingJudgement(LicenseEnforcement.Enforcing, filledJudgementPort())
        val envelope = port.judgementFor(ACCOUNT, notice())

        envelope shouldDifferFromValue absentJudgement()
        envelope.requiredLicenses shouldBe listOf(LicenseName(REQUIRED_LICENSE))
    }

    @Test
    fun `제안 목록이 빈 요건 표와 찬 요건 표에서 같다`() {
        suggestions(LicenseEnforcement.RecordOnly, filledGatePort()) shouldEqualValue
            suggestions(LicenseEnforcement.RecordOnly, emptyGatePort())
    }

    @Test
    fun `Enforcing 에서는 제안 목록이 갈린다 — 등식의 비공허`() {
        val filled = suggestions(LicenseEnforcement.Enforcing, filledGatePort())
        val empty = suggestions(LicenseEnforcement.Enforcing, emptyGatePort())

        filled shouldDifferFromValue empty
        // 찬 쪽은 면허 미달로 떨어진다 — 그것이 켜짐의 뜻이고, RecordOnly 가 가리는 거동이다.
        filled.rows.shouldBeEmpty()
        empty.rows.shouldNotBeEmpty()
    }

    @Test
    fun `평가 결과가 빈 요건 표와 찬 요건 표에서 같다 — 알림이 나오는 그 순회다`() {
        val filled = evaluations(LicenseEnforcement.RecordOnly, filledGatePort())
        val empty = evaluations(LicenseEnforcement.RecordOnly, emptyGatePort())

        filled.results shouldEqualValue empty.results
        // 하네스의 ML 이 부재라 요청은 둘 다 0 이다 — 그 사실을 단언해 하네스 변화를 잡는다.
        filled.requests shouldBe emptyList()
        empty.requests shouldBe emptyList()
    }

    @Test
    fun `Enforcing 에서는 평가 결과가 갈린다 — 등식의 비공허`() {
        evaluations(LicenseEnforcement.Enforcing, filledGatePort()).results shouldDifferFromValue
            evaluations(LicenseEnforcement.Enforcing, emptyGatePort()).results
    }

    @Test
    fun `가려진 실제 판정은 기록으로 나간다`() {
        val recorded = mutableListOf<LicenseVerdict>()
        val gate =
            RecordingLicenseGate(
                filledGatePort(),
                policy(),
                LicenseEnforcement.RecordOnly,
                { _, verdict -> recorded += verdict },
            )

        gate.verdictFor(ACCOUNT, notice())

        recorded shouldEqualValue listOf(filledVerdict())
    }

    @Test
    fun `기준선과 같은 판정은 기록하지 않는다 — 모든 후보를 적지 않는다`() {
        val recorded = mutableListOf<LicenseVerdict>()
        val gate =
            RecordingLicenseGate(
                emptyGatePort(),
                policy(),
                LicenseEnforcement.RecordOnly,
                { _, verdict -> recorded += verdict },
            )

        gate.verdictFor(ACCOUNT, notice())

        recorded shouldBe emptyList()
    }

    @Test
    fun `기록이 던져도 심사 경로는 기준선 값을 받는다`() {
        // 가려진 기록의 출구는 로그 한 줄이고, 그것이 실패하는 날 제안 목록·평가·알림이 함께
        // 끝나면 **켜지지도 않은 기능이 가용성을 깎는다**(vr r1 L-6).
        val gate =
            RecordingLicenseGate(
                filledGatePort(),
                policy(),
                LicenseEnforcement.RecordOnly,
                { _, _ -> error("기록 출구가 던졌다") },
            )

        gate.verdictFor(ACCOUNT, notice()) shouldEqualValue requirementAbsentJudgement(policy()).verdict
    }

    @Test
    fun `봉투 팔에서도 기록이 던져도 기준선 봉투를 받는다`() {
        val judgement =
            RecordingLicenseJudgement(
                filledJudgementPort(),
                policy(),
                LicenseEnforcement.RecordOnly,
                { _, _ -> error("기록 출구가 던졌다") },
            )

        judgement.judgementFor(ACCOUNT, notice()) shouldEqualValue requirementAbsentJudgement(policy())
    }
}

private const val REQUIRED_LICENSE = "건축공사업"
private const val HELD_LICENSE = "토목공사업"
private val ACCOUNT = AccountId(1)
private val NOW: Instant = Instant.parse("2026-12-04T00:00:00Z")
private const val NOTICE_NUMBER = "20261201001"
private const val NOTICE_ROUND = "000"
private val NOTICE_ID = NoticeId(NoticeNumber.of(NOTICE_NUMBER), NoticeRound.of(NOTICE_ROUND))
private val CORRELATION_ID = CorrelationId("17i-shadow-equality")

/** 하네스가 모은 것 — 평가 결과와 그 순회가 낸 알림 요청. */
private data class EvaluationRun(
    val results: CandidateEvaluations,
    val requests: List<NotificationRequest>,
)

private fun policy(): Resolution.Resolved<LicenseQualificationPolicyData> =
    when (val resolution = LICENSE_QUALIFICATION_POLICY.resolve(LocalDate.of(2026, 12, 4))) {
        is Resolution.Resolved -> resolution
        is Resolution.NotApplicable -> error("면허 정책이 해소되지 않았다: ${resolution.reason}")
    }

private fun profiles(): OperatorProfilePort =
    OperatorProfilePort {
        ProfileFacts(
            businessTypes = emptySet(),
            licenses = OperatorLicenses.Declared(listOf(LicenseName(HELD_LICENSE))),
            regionTerms = emptyList(),
        )
    }

/** 찬 요건 표 — 보유하지 않은 면허 하나를 요구하는 행 하나. 커널이 `Ineligible` 을 낸다. */
private fun filledCollection(): RequirementCollection =
    RequirementCollection.Collected(
        listOf(
            RequirementRow.Parsed(
                groupNo = LmtGrpNo("001"),
                serialNo = LmtSno("000001"),
                sourceField = RequirementSourceField.LcnsLmtNm,
                licenseNames = listOf(LicenseName(REQUIRED_LICENSE)),
            ),
        ),
    )

private fun judgementOf(collection: RequirementCollection): LicenseJudgement =
    LicenseEligibility.judge(collection, OperatorLicenses.Declared(listOf(LicenseName(HELD_LICENSE))), policy())

private fun filledVerdict(): LicenseVerdict = judgementOf(filledCollection()).verdict

private fun absentJudgement(): LicenseJudgement = judgementOf(RequirementCollection.DataAbsent)

private fun absentVerdict(): LicenseVerdict = absentJudgement().verdict

/**
 * 실제 판정의 꼴 전수 — `Eligible` · `Ineligible` · `Uncertain` 셋(요건 부재 · 수집 실패 ·
 * 보유 선언 부재). 전부 **커널이 낸 값**이다(손으로 조립하지 않는다 — 꼴을 지어내면 커널이
 * 내지 않는 조합까지 재게 된다).
 */
private fun realVerdicts(): List<LicenseVerdict> =
    listOf(
        judgementOf(RequirementCollection.Collected(emptyList())).verdict,
        judgementOf(RequirementCollection.CollectionFailed).verdict,
        judgementOf(filledCollection()).verdict,
        LicenseEligibility.judge(filledCollection(), OperatorLicenses.NotDeclared, policy()).verdict,
        LicenseEligibility
            .judge(
                filledCollection(),
                OperatorLicenses.Declared(listOf(LicenseName(REQUIRED_LICENSE))),
                policy(),
            ).verdict,
    ).distinct()

private fun filledGatePort(): LicenseGatePort = LicenseGatePort { _, _ -> filledVerdict() }

private fun emptyGatePort(): LicenseGatePort = LicenseGatePort { _, _ -> absentVerdict() }

private fun filledJudgementPort(): LicenseJudgementPort =
    LicenseJudgementPort { _, _ -> judgementOf(filledCollection()) }

private fun recordingGate(
    enforcement: LicenseEnforcement,
    delegate: LicenseGatePort,
): LicenseGatePort = RecordingLicenseGate(delegate, policy(), enforcement, { _, _ -> })

private fun recordingJudgement(
    enforcement: LicenseEnforcement,
    delegate: LicenseJudgementPort,
): LicenseJudgementPort = RecordingLicenseJudgement(delegate, policy(), enforcement, { _, _ -> })

/**
 * 제안 목록의 **사용자 가시 투영** — `SuggestionList`·`Suggestion` 은 `equals` 를 갖지 않아
 * (동일성 비교라 두 실행이 언제나 다르다) 화면에 나가는 칸으로 등식을 짠다. 면허 칸(`license`)을
 * **포함**하는 것이 요점이다: 목록의 길이만 비교하면 같은 공고에 다른 판정 라벨이 붙는 변화를
 * 놓친다.
 */
private data class SuggestionScreen(
    val strategyRevision: StrategyRevision,
    val computedAt: Instant,
    val totalCount: Int,
    val state: SuggestionState,
    val rows: List<Pair<NoticeId, LicenseVerdict>>,
)

private fun SuggestionList.screen(): SuggestionScreen =
    SuggestionScreen(
        strategyRevision = strategyRevision,
        computedAt = computedAt,
        totalCount = totalCount,
        state = state,
        rows = suggestions.map { it.notice.id to it.license },
    )

private fun suggestions(
    enforcement: LicenseEnforcement,
    delegate: LicenseGatePort,
): SuggestionScreen =
    ListSuggestionsUseCase(
        strategies = FixedStrategy,
        profiles = profiles(),
        candidateSource = CandidateSourcePort { CandidateScan(1, listOf(notice())) },
        watchSubjects = NoticeWatchSubjectPort(),
        licenseGate = recordingGate(enforcement, delegate),
        clock = Clock { NOW },
    ).list(ACCOUNT).screen()

private fun evaluations(
    enforcement: LicenseEnforcement,
    delegate: LicenseGatePort,
): EvaluationRun {
    val requests = mutableListOf<NotificationRequest>()
    val results =
        runBlocking {
            EvaluateCandidatesUseCase(
                account = ACCOUNT,
                strategies = FixedStrategy,
                candidateSource = CandidateSourcePort { CandidateScan(1, listOf(notice())) },
                watchSubjects = NoticeWatchSubjectPort(),
                licenseGate = recordingGate(enforcement, delegate),
                mlAnalysis = UnavailableMlAnalysis(),
                capacity = CapacityPort { CapacitySnapshot(currentActiveBids = 0, maxActiveBids = 10) },
                notifications =
                    NotificationRequestPort { request ->
                        requests += request
                        NotificationRequestOutcome.Requested
                    },
                correlationIds = CorrelationIdFactory { CORRELATION_ID },
                clock = Clock { NOW },
            ).evaluate()
        }
    return EvaluationRun(results, requests)
}

private object FixedStrategy : StrategyRepository {
    override fun load(account: AccountId) = strategyOf(StrategyDraft(requiredKeywordTerms = listOf("도로")))

    override fun save(
        account: AccountId,
        applied: AppliedStrategy,
    ) = error("이 하네스는 전략을 쓰지 않는다")
}

/**
 * 감시 규칙(「도로」)에 걸리고 마감이 열려 있는 공고 하나 — 면허 게이트까지 간다.
 *
 * 원문에 **업종제한 `Y`** 를 싣는다: 이 하네스가 재는 것이 「요건을 조회할 값이 있는 공고」의
 * 거동이고, 그 축이 목록 응답에 오는 필드다(그 자리를 비우면 shadow 가 아니라 조회 생략을 잰다).
 */
private fun notice(): Notice =
    Notice.collected(
        NoticeCollected(
            id = NOTICE_ID,
            raw = noticeObservation(),
            title = NoticeTitle.of("도로포장 공사"),
            deadlineAt = NOW.plusSeconds(86_400),
            businessCategory = null,
            baseAmount = null,
            estimatedAmount = null,
            allocatedBudget = null,
            floorRate = null,
            openingScheduledAt = null,
        ),
    )

private fun noticeObservation(): RawNoticeObservation =
    RawNoticeObservation.of(
        mapOf(
            RawKey("bidNtceNo") to NOTICE_NUMBER,
            RawKey("bidNtceOrd") to NOTICE_ROUND,
            RawKey("indstrytyLmtYn") to "Y",
        ),
        SourceEndpoint.NOTICE_LIST,
        NOW,
    )
