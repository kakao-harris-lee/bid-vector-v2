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
import io.kotest.assertions.withClue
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

    /**
     * **원천이 거절한 꼴 → 멈춤 · 다음 후보를 부르는가**를 한 표로 잰다.
     *
     * 네 test 를 표로 합친 이유가 둘이다: ⓐ 네 본문이 사유 하나만 다른 사본이었고 중복 래칫이
     * 그 짝을 셌다(한도를 올리지 않고 **양쪽을 함께** 옮긴다) ⓑ 이 자리의 주장은 사유마다 다른
     * 거동이 아니라 **표가 가르는 두 갈래**다 — 멈추는 쪽은 다음 후보를 부르지 않고, 접는 쪽은
     * 부른다. 사유 **전수**(13 꼴)는 공용 멈춤 표의 자기 test 가 들고, 여기서는 그 표를 쓰는지만
     * 본다. 행이 적은 쪽으로 기울지 않게 **부르는 쪽도 한 행**으로 함께 선다.
     */
    @Test
    fun `원천의 거절 꼴이 멈춤과 다음 호출을 함께 정한다`() {
        val limit = BudgetLimit.DAILY
        val table =
            listOf(
                // 사유 → (기대 멈춤, 기대 호출 수) · 멈추면 1, 접으면 2(다음 후보까지)
                Triple(
                    TruncationCause.QuotaExhausted,
                    RequirementCollectionHalt.SourceRejected(TruncationCause.QuotaExhausted),
                    1,
                ),
                Triple(
                    TruncationCause.AccessBlocked,
                    RequirementCollectionHalt.SourceRejected(TruncationCause.AccessBlocked),
                    1,
                ),
                Triple(TruncationCause.BudgetExhausted(limit), RequirementCollectionHalt.Budget(limit), 1),
                Triple(TruncationCause.TransportFailure, null, 2),
            )

        table.forEach { (cause, halt, calls) ->
            val source =
                ScriptedRequirementSource(
                    mapOf(notice(1) to RequirementFetchOutcome.SourceUnavailable(cause)),
                )

            val report = runOf(pages = listOf(listOf(candidate(1), candidate(2))), source = source)

            withClue("사유 $cause") {
                report.halted shouldBe halt
                source.calls shouldBe List(calls) { notice(it + 1) }
                report.sourceUnavailable shouldBe 1
            }
        }
    }

    /**
     * **주장을 뒤집었다**(수정 라운드 2 · vr r2 R2-1). 앞 판은 불일치 공고 하나에서 run 을 멈췄다 —
     * 그러면 마감 창(≤30일) 동안 **매 run 이 같은 공고에서 다시 멈춰** 뒤 후보가 영원히 0 이고,
     * 종료 코드가 2 라 경보도 울지 않는다(verifier 탐침: 3 run · 호출 A×3 · B 0). 독이 든 후보
     * 하나가 갈래 전체를 조용히 세우는 것이 그 공고를 건너뛰는 것보다 비싸다.
     */
    @Test
    fun `응답이 다른 공고의 것이면 그 후보만 건너뛰고 다음으로 간다`() {
        val store = InMemoryRequirementStore()
        val source =
            ScriptedRequirementSource(mapOf(notice(1) to RequirementFetchOutcome.ResponseMismatched))

        val report =
            runOf(pages = listOf(listOf(candidate(1), candidate(2))), source = source, store = store)

        source.calls shouldBe listOf(notice(1), notice(2))
        store.saved.keys shouldBe setOf(notice(2))
        report.mismatched shouldBe 1
        report.noticesAnswered shouldBe 1
        report.halted shouldBe null
    }

    /**
     * 갈래를 세우는 것은 **출처 수준** 신호뿐이다(쿼터·거절·절단). 불일치는 공고 수준이지만, 연속으로
     * 쌓이면 그것이 **오퍼레이션이 요청 키를 무시한다**는 출처 수준 사실이 된다 — 그때는 멈추고
     * **경보가 울어야 한다**(종료 2 는 `SuccessExitStatus` 안이라 울지 않는다).
     */
    @Test
    fun `연속 불일치가 문턱에 닿으면 멈춘다`() {
        val source =
            ScriptedRequirementSource(
                (1..RESPONSE_MISMATCH_HALT_STREAK + 1).associate {
                    notice(it) to RequirementFetchOutcome.ResponseMismatched
                },
            )

        val report =
            runOf(
                pages = listOf((1..RESPONSE_MISMATCH_HALT_STREAK + 1).map { candidate(it) }),
                source = source,
            )

        source.calls shouldBe (1..RESPONSE_MISMATCH_HALT_STREAK).map { notice(it) }
        report.mismatched shouldBe RESPONSE_MISMATCH_HALT_STREAK
        report.halted shouldBe RequirementCollectionHalt.ResponseMismatch
    }

    /**
     * **답한 응답 하나가 연속 계수를 지운다** — 그 응답이 요청한 키로 왔다는 것이 곧 「오퍼레이션은
     * 키를 지킨다」의 증거다. 지우지 않으면 긴 run 에서 흩어진 불일치가 합쳐져 멀쩡한 갈래를 멈춘다.
     */
    @Test
    fun `답한 응답이 연속 계수를 지워 흩어진 불일치는 멈추지 않는다`() {
        val mismatchedNotices = listOf(1, 3, 5)
        val source =
            ScriptedRequirementSource(
                mismatchedNotices.associate { notice(it) to RequirementFetchOutcome.ResponseMismatched },
            )

        val report = runOf(pages = listOf((1..6).map { candidate(it) }), source = source)

        source.calls shouldBe (1..6).map { notice(it) }
        report.mismatched shouldBe mismatchedNotices.size
        report.halted shouldBe null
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
