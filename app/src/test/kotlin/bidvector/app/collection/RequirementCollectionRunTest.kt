package bidvector.app.collection

import bidvector.procurement.IndustryRestrictionAxis
import bidvector.procurement.Notice
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceEndpoint
import bidvector.sharedkernel.NoticeRound
import bidvector.workflow.collection.RequirementCollectionReport
import bidvector.workflow.notice.NoticeSearchCriteria
import bidvector.workflow.notice.NoticeSearchPage
import bidvector.workflow.notice.NoticeSearchPort
import bidvector.workflow.notice.NoticeSearchState
import bidvector.workflow.strategy.Clock
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/**
 * 요건 수집 run 의 **운영자 표면**(M17/17I D-2 · D-8 · D-9) — 마침 줄과 종료 코드, 그리고 후보 조건.
 *
 * 이 셋이 runbook §14 의 판독 대상이다: 운영자가 보는 것은 코드가 아니라 그 줄과 그 코드다.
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
    fun `표현 불가는 미완이 아니다 — 재실행이 같은 응답을 받는다`() {
        requirementExitCodeOf(reportOf(unrepresentable = 3)) shouldBe CollectionExitCode.COMPLETE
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
        budgetExhausted = budgetExhausted,
    )

private class CapturingSearch(
    private val page: List<Notice> = emptyList(),
) : NoticeSearchPort {
    var last: NoticeSearchCriteria? = null

    override fun search(criteria: NoticeSearchCriteria): NoticeSearchPage {
        last = criteria
        return if (page.isEmpty()) {
            NoticeSearchPage(emptyList(), 0L, NoticeSearchState.NO_MATCH)
        } else {
            NoticeSearchPage(page, page.size.toLong(), NoticeSearchState.MATCHED)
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
