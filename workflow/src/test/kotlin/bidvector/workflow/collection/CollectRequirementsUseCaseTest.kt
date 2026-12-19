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
import io.kotest.assertions.throwables.shouldThrow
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
                source =
                    ScriptedRequirementSource(
                        mapOf(notice(1) to RequirementFetchOutcome.Answered(collection, absentMainFields(3))),
                    ),
                store = store,
            )

        store.saved shouldBe mapOf(notice(1) to collection)
        report.noticesAnswered shouldBe 1
        report.parsedRows shouldBe 2
        report.unparsableRows shouldBe 1
    }

    @Test
    fun `주력분야 덧붙임은 계수하지 않고 받은 그대로 저장에 넘긴다`() {
        val collection = RequirementCollection.Collected(listOf(parsedRow("000001"), parsedRow("000002")))
        val mainFields = RequirementMainFields(listOf("[1^조경식재공사]", null))
        val store = InMemoryRequirementStore()

        val report =
            runOf(
                pages = listOf(listOf(candidate(1))),
                source =
                    ScriptedRequirementSource(
                        mapOf(notice(1) to RequirementFetchOutcome.Answered(collection, mainFields)),
                    ),
                store = store,
            )

        store.savedMainFields shouldBe mapOf(notice(1) to mainFields)
        report.parsedRows shouldBe 2
        report.unparsableRows shouldBe 0
    }

    /**
     * **받는 꼴을 결말 타입이 닫는다**(수정 라운드 1 · cr MEDIUM · 통합 L-2 · vr L-1). 길이 등식을
     * 저장 한 자리에만 두면 **다른 저장 구현**이 그 불변을 잃는다 — 이 파일의 대역 저장소가 그
     * 실물이고, 그러면 이 층의 test 가 「출하 저장이 거절할 상태」를 단언하면서 초록이 된다.
     */
    @Test
    fun `행 수와 어긋난 덧붙임으로는 답을 지을 수 없다`() {
        val collection = RequirementCollection.Collected(listOf(parsedRow("000001"), parsedRow("000002")))

        shouldThrow<IllegalArgumentException> {
            RequirementFetchOutcome.Answered(collection, RequirementMainFields(listOf("[1^조경식재공사]")))
        }

        // 통제군 — 같은 수집에 길이가 맞는 덧붙임은 선다(위 거절이 다른 불변 때문이 아니다).
        RequirementFetchOutcome.Answered(collection, absentMainFields(2))
    }

    /** 담을 수 없는 답에는 실을 행이 없다 — 덧붙임이 비어 있지 않으면 그 짐은 **갈 곳이 없다**. */
    @Test
    fun `수집 실패에 덧붙임을 실으면 답을 지을 수 없다`() {
        shouldThrow<IllegalArgumentException> {
            RequirementFetchOutcome.Answered(
                RequirementCollection.CollectionFailed,
                RequirementMainFields(listOf("[1^조경식재공사]")),
            )
        }

        RequirementFetchOutcome.Answered(RequirementCollection.CollectionFailed, RequirementMainFields.EMPTY)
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
                            RequirementFetchOutcome.Answered(
                                RequirementCollection.Collected(emptyList()),
                                RequirementMainFields.EMPTY,
                            ),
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
                        mapOf(
                            notice(1) to
                                RequirementFetchOutcome.Answered(
                                    RequirementCollection.CollectionFailed,
                                    RequirementMainFields.EMPTY,
                                ),
                        ),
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
                // **이 갈래 전용 사전 분류**(수정 라운드 3 · Codex r2 high): 비재시도 거절은 공유
                // 표에서 「계속」인데 여기서는 원천 수준이다 — 후보마다 **같은 오퍼레이션·같은 키**를
                // 부르므로 그 거절은 그 공고의 사실이 아니다(활용 미승인 20 · 미등록 키 30 · 만료
                // 키 31 · 미등록 IP 32 · 오퍼레이션 부재 12 가 그 코드들이다).
                Triple(
                    TruncationCause.NotRetryable,
                    RequirementCollectionHalt.SourceRejected(TruncationCause.NotRetryable),
                    1,
                ),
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
     * **인접한 불일치도 순회를 멈추지 않는다**(수정 라운드 3 · vr r3 R3-1). 앞 판은 「잇따른」 불일치를
     * 출처 수준 신호로 보고 그 자리에서 멈췄다 — 그런데 건너뜀(저장됨·제한없음)이 연속 계수를
     * 지우지 않으므로, 서로 **무관한** 불일치 공고 셋이 호출 순서에서 인접하기만 하면 매 run 그
     * 지점에서 멈추고 뒤 후보가 창이 지날 때까지 0 이 됐다(verifier 탐침 「인접 셋」: 매 run 호출
     * `1,2,3` · 4·5 영원히 미호출). R2-1 이 지적한 굶주림이 꼴만 바꿔 남아 있던 것이다.
     *
     * 그래서 술어를 **run 단위**로 옮겼다: 불일치는 끝까지 걷고, run 이 끝날 때 그 수가 문턱 이상이면
     * **종료 코드가 실패**다(경보). 호출 낭비는 이 갈래의 하루 예산이 묶는다.
     */
    @Test
    fun `인접한 불일치 셋 뒤의 후보도 수집된다 — 그 run 은 실패로 끝난다`() {
        val store = InMemoryRequirementStore()
        val source =
            ScriptedRequirementSource(
                (1..RESPONSE_MISMATCH_FAILURE_THRESHOLD).associate {
                    notice(it) to RequirementFetchOutcome.ResponseMismatched
                },
            )

        val report =
            runOf(
                pages = listOf((1..RESPONSE_MISMATCH_FAILURE_THRESHOLD + 2).map { candidate(it) }),
                source = source,
                store = store,
            )

        source.calls shouldBe (1..RESPONSE_MISMATCH_FAILURE_THRESHOLD + 2).map { notice(it) }
        store.saved.keys shouldBe
            (RESPONSE_MISMATCH_FAILURE_THRESHOLD + 1..RESPONSE_MISMATCH_FAILURE_THRESHOLD + 2)
                .map { notice(it) }
                .toSet()
        report.mismatched shouldBe RESPONSE_MISMATCH_FAILURE_THRESHOLD
        report.halted shouldBe null
        report.responseMismatchBeyondThreshold() shouldBe true
    }

    /**
     * **사이에 무엇이 오든 run 단위로 센다**(수정 라운드 3 · cr r3 R3-2 가 지목한 투명성). 앞 판은
     * 「답한 응답」만 연속 계수를 지웠고 `unavailable`·`alreadyStored`·`skipped` 는 투명했다 — 그래서
     * 운영자 문면(「잇따라 세 번」)과 코드가 갈렸다. 이제 센 수는 누계뿐이고 투명한 갈래가 없다.
     */
    @Test
    fun `답한 응답과 불가가 섞여도 run 의 불일치 누계가 문턱을 넘으면 실패다`() {
        val source =
            ScriptedRequirementSource(
                mapOf(
                    notice(1) to RequirementFetchOutcome.ResponseMismatched,
                    notice(2) to RequirementFetchOutcome.SourceUnavailable(cause = null),
                    notice(3) to RequirementFetchOutcome.ResponseMismatched,
                    notice(5) to RequirementFetchOutcome.ResponseMismatched,
                ),
            )

        val report = runOf(pages = listOf((1..6).map { candidate(it) }), source = source)

        source.calls shouldBe (1..6).map { notice(it) }
        report.mismatched shouldBe 3
        report.sourceUnavailable shouldBe 1
        report.noticesAnswered shouldBe 2
        report.halted shouldBe null
        report.responseMismatchBeyondThreshold() shouldBe true
    }

    /** 문턱 **아래**는 실패가 아니다 — 정정 중인 공고 하나둘은 이 갈래의 보통 상태다. */
    @Test
    fun `문턱 아래의 불일치는 run 을 실패로 만들지 않는다`() {
        val mismatchedNotices = (1 until RESPONSE_MISMATCH_FAILURE_THRESHOLD).toList()
        val source =
            ScriptedRequirementSource(
                mismatchedNotices.associate { notice(it) to RequirementFetchOutcome.ResponseMismatched },
            )

        val report = runOf(pages = listOf((1..6).map { candidate(it) }), source = source)

        report.mismatched shouldBe mismatchedNotices.size
        report.halted shouldBe null
        report.responseMismatchBeyondThreshold() shouldBe false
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

/**
 * 주력분야가 **주제가 아닌** 자리의 덧붙임 — 행마다 「없음」이다. 길이를 여기서 맞추는 이유는
 * `Answered` 가 그 등식을 **지을 때** 거절하기 때문이다(기본값이 없다).
 */
private fun absentMainFields(rows: Int): RequirementMainFields = RequirementMainFields(List(rows) { null })

/** 응답 대역 — 적지 않은 공고는 **행 0 의 답**이다(원천이 답했고 요건이 없었다). */
private class ScriptedRequirementSource(
    private val answers: Map<NoticeId, RequirementFetchOutcome> = emptyMap(),
) : RequirementSourcePort {
    val calls = mutableListOf<NoticeId>()

    override fun collect(evidence: bidvector.procurement.QualificationFetchDecision.Fetch): RequirementFetchOutcome {
        calls += evidence.noticeId
        return answers[evidence.noticeId]
            ?: RequirementFetchOutcome.Answered(
                RequirementCollection.Collected(emptyList()),
                RequirementMainFields.EMPTY,
            )
    }
}

private class InMemoryRequirementStore(
    val saved: MutableMap<NoticeId, RequirementCollection> = mutableMapOf(),
    val savedMainFields: MutableMap<NoticeId, RequirementMainFields> = mutableMapOf(),
) : RequirementStorePort {
    override fun stored(noticeId: NoticeId): RequirementCollection = saved[noticeId] ?: RequirementCollection.DataAbsent

    override fun save(
        noticeId: NoticeId,
        collection: RequirementCollection,
        mainFields: RequirementMainFields,
    ) {
        saved[noticeId] = collection
        savedMainFields[noticeId] = mainFields
    }
}
