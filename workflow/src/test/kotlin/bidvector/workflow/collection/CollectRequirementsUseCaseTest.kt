package bidvector.workflow.collection

import bidvector.procurement.BudgetLimit
import bidvector.procurement.IndustryRestrictionAxis
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.TruncationCause
import bidvector.qualification.LicenseName
import bidvector.qualification.LmtGrpNo
import bidvector.qualification.LmtSno
import bidvector.qualification.RequirementCollection
import bidvector.qualification.RequirementRow
import bidvector.qualification.RequirementSourceField
import bidvector.sharedkernel.NoticeRound
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * **요건 수집 run 의 회계**(M17/17I D-2 · D-8).
 *
 * 이 use case 가 지는 판단은 셋이다: 어느 후보에 **호출을 내는가**(조회 가치 술어 + 이미 저장됨),
 * 받은 응답을 **적는가**, 그리고 run 이 **무엇을 셌는가**. 마침 줄의 계수가 곧 대응률 측정이므로
 * (D-8 · 첫 실 run) 그 수가 어디서 오는지를 여기서 잠근다 — 사람이 손으로 더하는 수가 없다.
 */
class CollectRequirementsUseCaseTest {
    @Test
    fun `후보가 없으면 호출을 내지 않는다`() {
        val source = ScriptedRequirementSource()
        val report = runOf(pages = emptyList(), source = source)

        source.calls shouldBe emptyList()
        report.candidates shouldBe 0
        report.fetched shouldBe 0
        report.pagesWalked shouldBe 1
        report.budgetExhausted shouldBe false
    }

    @Test
    fun `이미 저장된 공고에는 호출을 내지 않는다`() {
        val source = ScriptedRequirementSource()
        val store = InMemoryRequirementStore(mutableMapOf(notice(1) to RequirementCollection.Collected(emptyList())))

        val report = runOf(pages = listOf(listOf(candidate(1))), source = source, store = store)

        source.calls shouldBe emptyList()
        report.alreadyStored shouldBe 1
        report.fetched shouldBe 0
    }

    @Test
    fun `업종제한 없음은 호출도 기록도 내지 않는다`() {
        val source = ScriptedRequirementSource()
        val store = InMemoryRequirementStore()

        val report =
            runOf(
                pages = listOf(listOf(candidate(1, IndustryRestrictionAxis.NotRestricted))),
                source = source,
                store = store,
            )

        source.calls shouldBe emptyList()
        store.saved shouldBe emptyMap()
        report.skippedNoRestriction shouldBe 1
    }

    @Test
    fun `모름 셋은 호출한다 — 쿼터를 쓰는 쪽이 판정을 틀리는 쪽이 아니다`() {
        val source = ScriptedRequirementSource()

        val report =
            runOf(
                pages =
                    listOf(
                        listOf(
                            candidate(1, IndustryRestrictionAxis.NotCollected),
                            candidate(2, IndustryRestrictionAxis.NoFlag),
                            candidate(3, IndustryRestrictionAxis.Restricted),
                        ),
                    ),
                source = source,
            )

        source.calls shouldBe listOf(notice(1), notice(2), notice(3))
        report.fetched shouldBe 3
    }

    @Test
    fun `답한 응답을 그대로 적고 행을 센다`() {
        val collection =
            RequirementCollection.Collected(
                listOf(parsedRow("000001"), parsedRow("000002"), RequirementRow.Unparsable(LmtSno("000003"))),
            )
        val store = InMemoryRequirementStore()

        val report =
            runOf(
                pages = listOf(listOf(candidate(1))),
                source = ScriptedRequirementSource(mapOf(notice(1) to RequirementFetchOutcome.Answered(collection))),
                store = store,
            )

        store.saved shouldBe mapOf(notice(1) to collection)
        report.noticesAnswered shouldBe 1
        report.parsedRows shouldBe 2
        report.unparsableRows shouldBe 1
    }

    @Test
    fun `행 0 응답도 적는다 — 요건 없음은 모름이 아니다`() {
        val store = InMemoryRequirementStore()

        runOf(
            pages = listOf(listOf(candidate(1))),
            source =
                ScriptedRequirementSource(
                    mapOf(
                        notice(1) to
                            RequirementFetchOutcome.Answered(RequirementCollection.Collected(emptyList())),
                    ),
                ),
            store = store,
        )

        store.saved shouldBe mapOf(notice(1) to RequirementCollection.Collected(emptyList()))
    }

    @Test
    fun `표현 불가는 적힌다 — 다음 run 이 같은 공고를 또 부르지 않는다`() {
        val store = InMemoryRequirementStore()

        val report =
            runOf(
                pages = listOf(listOf(candidate(1))),
                source =
                    ScriptedRequirementSource(
                        mapOf(notice(1) to RequirementFetchOutcome.Answered(RequirementCollection.CollectionFailed)),
                    ),
                store = store,
            )

        store.saved shouldBe mapOf(notice(1) to RequirementCollection.CollectionFailed)
        report.unrepresentable shouldBe 1
        report.noticesAnswered shouldBe 0
    }

    @Test
    fun `원천이 답하지 못하면 아무것도 적지 않는다`() {
        val store = InMemoryRequirementStore()

        val report =
            runOf(
                pages = listOf(listOf(candidate(1))),
                source = ScriptedRequirementSource(mapOf(notice(1) to RequirementFetchOutcome.SourceUnavailable(null))),
                store = store,
            )

        store.saved shouldBe emptyMap()
        report.sourceUnavailable shouldBe 1
        report.fetched shouldBe 1
    }

    @Test
    fun `쿼터 소진은 첫 응답에서 멈춘다 — 남은 후보를 부르지 않는다`() {
        val source =
            ScriptedRequirementSource(
                mapOf(
                    notice(1) to RequirementFetchOutcome.SourceUnavailable(TruncationCause.QuotaExhausted),
                ),
            )

        val report = runOf(pages = listOf(listOf(candidate(1), candidate(2))), source = source)

        // 쿼터는 **원천의 거절**이다 — 다음 후보도 같은 답을 받는다. 계속 걸으면 승인 호출만 태운다.
        source.calls shouldBe listOf(notice(1))
        report.halted shouldBe RequirementCollectionHalt.SourceRejected(TruncationCause.QuotaExhausted)
    }

    @Test
    fun `자격 차단도 같은 자리에서 멈춘다`() {
        val source =
            ScriptedRequirementSource(
                mapOf(notice(1) to RequirementFetchOutcome.SourceUnavailable(TruncationCause.AccessBlocked)),
            )

        val report = runOf(pages = listOf(listOf(candidate(1), candidate(2))), source = source)

        source.calls shouldBe listOf(notice(1))
        report.halted shouldBe RequirementCollectionHalt.SourceRejected(TruncationCause.AccessBlocked)
    }

    @Test
    fun `전송 실패는 그 공고만 접고 다음 후보로 간다 — 멈춤 표가 넓지 않다`() {
        val source =
            ScriptedRequirementSource(
                mapOf(notice(1) to RequirementFetchOutcome.SourceUnavailable(TruncationCause.TransportFailure)),
            )

        val report = runOf(pages = listOf(listOf(candidate(1), candidate(2))), source = source)

        source.calls shouldBe listOf(notice(1), notice(2))
        report.halted shouldBe null
        report.sourceUnavailable shouldBe 1
    }

    @Test
    fun `승인 상한이 막으면 그 한도를 싣고 멈춘다`() {
        val limit = BudgetLimit.DAILY
        val source =
            ScriptedRequirementSource(
                mapOf(
                    notice(1) to
                        RequirementFetchOutcome.SourceUnavailable(TruncationCause.BudgetExhausted(limit)),
                ),
            )

        val report = runOf(pages = listOf(listOf(candidate(1), candidate(2))), source = source)

        source.calls shouldBe listOf(notice(1))
        report.halted shouldBe RequirementCollectionHalt.Budget(limit)
    }

    @Test
    fun `응답이 다른 공고의 것이면 적지 않고 멈춘다`() {
        val store = InMemoryRequirementStore()
        val source =
            ScriptedRequirementSource(mapOf(notice(1) to RequirementFetchOutcome.ResponseMismatched))

        val report =
            runOf(pages = listOf(listOf(candidate(1), candidate(2))), source = source, store = store)

        store.saved shouldBe emptyMap()
        source.calls shouldBe listOf(notice(1))
        report.mismatched shouldBe 1
        report.halted shouldBe RequirementCollectionHalt.ResponseMismatch
    }

    @Test
    fun `예산이 떨어지면 남은 후보를 부르지 않는다`() {
        val source = ScriptedRequirementSource()

        val report =
            runOf(
                pages = listOf(listOf(candidate(1), candidate(2), candidate(3))),
                source = source,
                callBudget = 2,
            )

        source.calls shouldBe listOf(notice(1), notice(2))
        report.fetched shouldBe 2
        report.budgetExhausted shouldBe true
        report.candidates shouldBe 3
    }

    @Test
    fun `예산을 쓰지 않는 건너뜀은 다음 쪽까지 걷는다`() {
        val source = ScriptedRequirementSource()
        val store = InMemoryRequirementStore(mutableMapOf(notice(1) to RequirementCollection.CollectionFailed))

        val report =
            runOf(
                pages = listOf(listOf(candidate(1)), listOf(candidate(2), candidate(3))),
                source = source,
                store = store,
                callBudget = 1,
            )

        // 첫 쪽의 하나는 이미 저장돼 예산을 쓰지 않았다 — 그래서 둘째 쪽까지 걸었고, 거기서 예산이 떨어졌다.
        source.calls shouldBe listOf(notice(2))
        report.pagesWalked shouldBe 2
        report.budgetExhausted shouldBe true
    }

    @Test
    fun `빈 쪽이 오면 멈춘다`() {
        val report = runOf(pages = listOf(listOf(candidate(1))))

        report.pagesWalked shouldBe 2
        report.candidates shouldBe 1
    }
}

private const val DEFAULT_BUDGET = 100

private fun runOf(
    pages: List<List<RequirementCandidate>>,
    source: RequirementSourcePort = ScriptedRequirementSource(),
    store: RequirementStorePort = InMemoryRequirementStore(),
    callBudget: Int = DEFAULT_BUDGET,
): RequirementCollectionReport =
    CollectRequirementsUseCase(
        candidates = RequirementCandidatePort { page -> pages.getOrElse(page) { emptyList() } },
        source = source,
        store = store,
    ).collect(callBudget)

private fun notice(serial: Int): NoticeId = NoticeId(NoticeNumber.of("2026120000$serial"), NoticeRound.of("000"))

private fun candidate(
    serial: Int,
    restriction: IndustryRestrictionAxis = IndustryRestrictionAxis.Restricted,
): RequirementCandidate = RequirementCandidate(notice(serial), restriction)

private fun parsedRow(serialNo: String): RequirementRow.Parsed =
    RequirementRow.Parsed(
        groupNo = LmtGrpNo("001"),
        serialNo = LmtSno(serialNo),
        sourceField = RequirementSourceField.LcnsLmtNm,
        licenseNames = listOf(LicenseName("토목공사업")),
    )

/** 응답 대역 — 적지 않은 공고는 **행 0 의 답**이다(원천이 답했고 요건이 없었다). */
private class ScriptedRequirementSource(
    private val answers: Map<NoticeId, RequirementFetchOutcome> = emptyMap(),
) : RequirementSourcePort {
    val calls = mutableListOf<NoticeId>()

    override fun collect(evidence: bidvector.procurement.QualificationFetchDecision.Fetch): RequirementFetchOutcome {
        calls += evidence.noticeId
        return answers[evidence.noticeId]
            ?: RequirementFetchOutcome.Answered(RequirementCollection.Collected(emptyList()))
    }
}

private class InMemoryRequirementStore(
    val saved: MutableMap<NoticeId, RequirementCollection> = mutableMapOf(),
) : RequirementStorePort {
    override fun stored(noticeId: NoticeId): RequirementCollection = saved[noticeId] ?: RequirementCollection.DataAbsent

    override fun save(
        noticeId: NoticeId,
        collection: RequirementCollection,
    ) {
        saved[noticeId] = collection
    }
}
