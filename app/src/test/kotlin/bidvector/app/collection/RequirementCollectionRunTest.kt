package bidvector.app.collection

import bidvector.procurement.BudgetLimit
import bidvector.procurement.IndustryRestrictionAxis
import bidvector.procurement.Notice
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceEndpoint
import bidvector.procurement.TruncationCause
import bidvector.qualification.RequirementCollection
import bidvector.sharedkernel.NoticeRound
import bidvector.workflow.collection.CollectRequirementsUseCase
import bidvector.workflow.collection.RequirementCollectionHalt
import bidvector.workflow.collection.RequirementCollectionReport
import bidvector.workflow.collection.RequirementFetchOutcome
import bidvector.workflow.collection.RequirementMainFields
import bidvector.workflow.collection.RequirementSourcePort
import bidvector.workflow.collection.RequirementStorePort
import bidvector.workflow.collection.responseMismatchBeyondThreshold
import bidvector.workflow.notice.NoticeSearchCriteria
import bidvector.workflow.notice.NoticeSearchPage
import bidvector.workflow.notice.NoticeSearchPort
import bidvector.workflow.notice.NoticeSearchState
import bidvector.workflow.strategy.Clock
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/**
 * 요건 수집 run 의 **운영자 표면**(M17/17I D-2 · D-8 · D-9) — 마침 줄과 종료 코드, 그리고 후보 조건.
 *
 * 이 셋이 runbook §19 의 판독 대상이다: 운영자가 보는 것은 코드가 아니라 그 줄과 그 코드다.
 */
class RequirementCollectionRunTest {
    @Test
    fun `창을 끝까지 걷고 모든 호출이 답했으면 0 이다`() {
        requirementExitCodeOf(reportOf()) shouldBe CollectionExitCode.COMPLETE
    }

    @Test
    fun `예산이 떨어졌으면 미완이다 — 남은 공고를 사람이 다시 지목하지 않아도 되게`() {
        requirementExitCodeOf(reportOf(budgetExhausted = true)) shouldBe CollectionExitCode.INCOMPLETE
    }

    @Test
    fun `답하지 못한 호출이 있으면 미완이다`() {
        requirementExitCodeOf(reportOf(sourceUnavailable = 1)) shouldBe CollectionExitCode.INCOMPLETE
    }

    @Test
    fun `표현 불가도 미완이다 — 그 공고가 비어 남았다`() {
        // **주장을 뒤집었다**(수정 라운드 1 · vr r1 F-3). 앞 판은 「재실행이 같은 응답을 받으므로
        // 미완이 아니다」로 0 을 냈다 — 그것은 **복구 가능성**의 축이고, 종료 코드가 말해야 하는 것은
        // **그 run 이 후보 전부를 끝냈는가**다. 섞으면 행을 잃은 run 과 멀쩡한 run 이 운영자에게 같은
        // 값으로 보인다. 어느 쪽인지는 마침 줄의 계수가 말한다(runbook §19.6).
        requirementExitCodeOf(reportOf(unrepresentable = 3)) shouldBe CollectionExitCode.INCOMPLETE
    }

    @Test
    fun `다른 공고의 응답도 미완이다`() {
        requirementExitCodeOf(reportOf(mismatched = 1)) shouldBe CollectionExitCode.INCOMPLETE
    }

    /** **멈춤은 미완이다**(2) — 예산도 원천 거절도 다음 run 이 집는다. */
    @Test
    fun `멈춤 사유가 종료 코드를 가른다`() {
        val table =
            listOf(
                RequirementCollectionHalt.Budget(BudgetLimit.DAILY) to CollectionExitCode.INCOMPLETE,
                RequirementCollectionHalt.SourceRejected(TruncationCause.QuotaExhausted) to
                    CollectionExitCode.INCOMPLETE,
            )

        table.forEach { (halt, expected) ->
            withClue("멈춤 $halt") {
                requirementExitCodeOf(reportOf(halted = halt)) shouldBe expected
            }
        }
    }

    /**
     * **run 의 불일치 누계가 실패를 가른다**(수정 라운드 3 · vr r3 R3-1). 멈춤이 아니라 **계수**가
     * 읽히는 이유: 불일치는 순회를 멈추지 않고(그 후보만 건너뛴다) 끝까지 걸은 run 도 그 수가 문턱
     * 이상이면 사람이 와야 풀리는 상태다.
     *
     * 문턱 **아래**는 미완(2)이다 — 그 공고는 적히지 않았으니 다음 run 이 집고, 2 는
     * `SuccessExitStatus=2 4` 안이라 울지 않는다. 그 「울지 않음」이 문턱 위에서 뒤집힌다.
     */
    @Test
    fun `run 의 불일치 누계가 문턱을 가른다`() {
        // 문턱 **값**은 workflow 의 것이고 이 층은 그 수를 모른다(`internal`). 술어가 뒤집히는 자리를
        // 찾아 그 경계에서만 재는 이유다 — 수를 베껴 오면 두 자리가 갈린다.
        val threshold = (0..32).first { reportOf(mismatched = it).responseMismatchBeyondThreshold() }
        withClue("문턱이 0 이면 아래 단언이 공허하다") { threshold shouldBeGreaterThan 0 }

        val table =
            listOf(
                0 to CollectionExitCode.COMPLETE,
                threshold - 1 to CollectionExitCode.INCOMPLETE,
                threshold to CollectionExitCode.FAILED,
                threshold * 3 to CollectionExitCode.FAILED,
            )

        table.forEach { (mismatched, expected) ->
            withClue("불일치 $mismatched") {
                requirementExitCodeOf(reportOf(mismatched = mismatched)) shouldBe expected
            }
        }
    }

    /** 문턱을 넘은 run 이 **멈추기도** 했다면 그래도 실패다 — 경보가 미완에 가려지지 않는다. */
    @Test
    fun `불일치 문턱은 멈춤보다 앞선다`() {
        requirementExitCodeOf(
            reportOf(
                mismatched = (0..32).first { reportOf(mismatched = it).responseMismatchBeyondThreshold() },
                halted = RequirementCollectionHalt.Budget(BudgetLimit.DAILY),
            ),
        ) shouldBe CollectionExitCode.FAILED
    }

    /**
     * **거절 사유마다 다른 토큰**(수정 라운드 3 · Codex r2 high). 앞 판은 쿼터 소진과 자격 차단이
     * 마침 줄에서 **같은 값**(`SOURCE_REJECTED`)이었다 — 운영자의 다음 행동이 「기다린다」와
     * 「활용 신청의 자격을 고친다」로 갈리는데 줄이 그것을 말하지 않았다. 어휘는 원장의 그
     * 어휘(`truncationCodeOf`)를 그대로 쓴다 — 사본을 만들면 둘이 갈린다.
     */
    @Test
    fun `마침 줄이 거절 사유를 가른다`() {
        val tokens =
            listOf(
                TruncationCause.QuotaExhausted,
                TruncationCause.AccessBlocked,
                TruncationCause.NotRetryable,
            ).associateWith { cause ->
                requirementFinishLine(
                    reportOf(halted = RequirementCollectionHalt.SourceRejected(cause)),
                    CollectionExitCode.INCOMPLETE,
                ).substringAfter("halted=").substringBefore(" ")
            }

        tokens.values.toSet() shouldHaveSize tokens.size
        tokens[TruncationCause.QuotaExhausted] shouldBe "SOURCE_REJECTED_QUOTA_EXHAUSTED"
        tokens[TruncationCause.AccessBlocked] shouldBe "SOURCE_REJECTED_ACCESS_BLOCKED"
        tokens[TruncationCause.NotRetryable] shouldBe "SOURCE_REJECTED_NOT_RETRYABLE"
    }

    @Test
    fun `마침 줄이 대응률의 두 계수를 싣는다`() {
        val line = requirementFinishLine(reportOf(parsedRows = 17, unparsableRows = 2), CollectionExitCode.COMPLETE)

        line shouldContain "parsedRows=17"
        line shouldContain "unparsableRows=2"
        line shouldContain "exit=0"
    }

    @Test
    fun `후보 조건은 지금부터 창 끝까지의 마감이고 쪽 크기를 그대로 쓴다`() {
        val notices = CapturingSearch()
        val candidates =
            RequirementCollectionCandidates(
                notices = notices,
                clock = Clock { NOW },
                deadlineWindow = Duration.ofDays(7),
                pageSize = 50,
            )

        candidates.candidatePage(2) shouldBe emptyList()

        val criteria = requireNotNull(notices.last) { "검색이 불리지 않았다" }
        criteria.deadlineFrom shouldBe NOW
        criteria.deadlineTo shouldBe NOW.plus(Duration.ofDays(7))
        criteria.page shouldBe 2
        criteria.size shouldBe 50
        // 창 밖 축을 조건에 넣지 않는다 — 낱말·기관·금액으로 후보를 좁히면 요건이 빈 공고가 생긴다.
        criteria.text shouldBe null
        criteria.agencyText shouldBe null
        criteria.amount shouldBe null
    }

    @Test
    fun `한 run 의 쪽들은 같은 마감 창을 본다 — 걷는 사이에 시각이 전진해도`() {
        // 쪽마다 창의 하한을 다시 읽으면, 걷는 사이에 마감이 지난 공고가 집합에서 빠지면서
        // **뒷쪽이 앞으로 밀린다** — OFFSET 은 그대로이므로 그 run 에서 아예 안 보이는 후보가
        // 생기고, run 은 「창을 끝까지 걸었다」로 0 을 낸다.
        val ticks = mutableListOf(NOW, NOW.plus(Duration.ofMinutes(30)), NOW.plus(Duration.ofHours(2)))
        val notices = CapturingSearch(pages = listOf(listOf(openNotice()), emptyList()))
        val candidates =
            RequirementCollectionCandidates(
                notices = notices,
                clock = Clock { ticks.removeFirst() },
                deadlineWindow = Duration.ofDays(7),
                pageSize = 1,
            )

        val answeredEmpty =
            RequirementSourcePort {
                RequirementFetchOutcome.Answered(
                    RequirementCollection.Collected(emptyList()),
                    RequirementMainFields.EMPTY,
                )
            }

        CollectRequirementsUseCase(
            candidates = candidates,
            source = answeredEmpty,
            store = AbsentRequirementStore,
        ).collect(callBudget = 5)

        notices.all shouldHaveSize 2
        notices.all.map { it.deadlineFrom }.distinct() shouldHaveSize 1
        notices.all.map { it.deadlineTo }.distinct() shouldHaveSize 1
    }

    @Test
    fun `후보의 업종제한 선언은 묻지 않았다다 — 그래서 전부 조회 쪽으로 간다`() {
        val notice = openNotice()
        val notices = CapturingSearch(listOf(notice))
        val candidates =
            RequirementCollectionCandidates(notices, Clock { NOW }, Duration.ofDays(1), pageSize = 1)

        val page = candidates.candidatePage(0)

        page.map { it.noticeId } shouldBe listOf(notice.id)
        // **값이 하나다** — 그 칸은 이 slice 가 계약에 처음 등재했고 이미 저장된 공고의 투영에 없다.
        // 「값이 없다」(NoFlag)로 적으면 원천 품질 문제로 보이고, 「제한 없음」으로 적으면 조회를
        // 생략해 요건이 영영 비어 있다.
        page.map { it.restriction } shouldBe listOf(IndustryRestrictionAxis.NotCollected)
    }
}

private val NOW: Instant = Instant.parse("2026-12-04T09:00:00Z")

private fun reportOf(
    budgetExhausted: Boolean = false,
    sourceUnavailable: Int = 0,
    unrepresentable: Int = 0,
    parsedRows: Int = 0,
    unparsableRows: Int = 0,
    mismatched: Int = 0,
    halted: RequirementCollectionHalt? = null,
): RequirementCollectionReport =
    RequirementCollectionReport(
        candidates = 1,
        pagesWalked = 1,
        alreadyStored = 0,
        skippedNoRestriction = 0,
        fetched = 1,
        sourceUnavailable = sourceUnavailable,
        noticesAnswered = 1,
        parsedRows = parsedRows,
        unparsableRows = unparsableRows,
        unrepresentable = unrepresentable,
        mismatched = mismatched,
        budgetExhausted = budgetExhausted,
        halted = halted,
    )

private class CapturingSearch(
    private val page: List<Notice> = emptyList(),
    private val pages: List<List<Notice>>? = null,
) : NoticeSearchPort {
    val all = mutableListOf<NoticeSearchCriteria>()

    val last: NoticeSearchCriteria? get() = all.lastOrNull()

    override fun search(criteria: NoticeSearchCriteria): NoticeSearchPage {
        all += criteria
        val answer = pages?.getOrElse(all.size - 1) { emptyList() } ?: page
        return if (answer.isEmpty()) {
            NoticeSearchPage(emptyList(), 0L, NoticeSearchState.NO_MATCH)
        } else {
            NoticeSearchPage(answer, answer.size.toLong(), NoticeSearchState.MATCHED)
        }
    }
}

/** 마감이 남은 공고 하나 — 후보의 모양만 필요하므로 칸은 식별자뿐이다. */
private fun openNotice(): Notice {
    val number = "20261204001"
    return Notice.collected(
        NoticeCollected(
            id = NoticeId(NoticeNumber.of(number), NoticeRound.of("000")),
            businessCategory = null,
            baseAmount = null,
            estimatedAmount = null,
            allocatedBudget = null,
            floorRate = null,
            deadlineAt = NOW.plus(Duration.ofHours(12)),
            openingScheduledAt = null,
            raw =
                RawNoticeObservation.of(
                    mapOf(RawKey("bidNtceNo") to number, RawKey("bidNtceOrd") to "000"),
                    SourceEndpoint.NOTICE_LIST,
                    NOW,
                ),
        ),
    )
}

/** 요건 표가 빈 상태 — 이 test 들이 재는 것은 후보·창·계수이고 저장이 아니다. */
private object AbsentRequirementStore : RequirementStorePort {
    override fun stored(noticeId: NoticeId): RequirementCollection = RequirementCollection.DataAbsent

    override fun save(
        noticeId: NoticeId,
        collection: RequirementCollection,
        mainFields: RequirementMainFields,
    ) = Unit
}
