package bidvector.adapters.evaluation

import bidvector.sharedkernel.AccountId
import bidvector.strategy.OperatorStrategy
import bidvector.strategy.StrategyDraft
import bidvector.workflow.evaluation.CandidateSourcePort
import bidvector.workflow.evaluation.OperatorProfilePort
import bidvector.workflow.evaluation.candidatePrefilterFor
import bidvector.workflow.strategy.StrategyReader
import bidvector.workflow.suggestion.ListSuggestionsUseCase
import bidvector.workflow.suggestion.SuggestionList
import bidvector.workflow.suggestion.SuggestionState
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * **예산을 둔 계정의 제안 목록이 좁혀도 같은 화면을 낸다**(M17/17B 일괄 정리 · cr r3 M-1).
 *
 * 수정 라운드 2 가 유도에서 `candidateLimit` 가지를 걷어, 예산을 둔 계정의 제안 목록이 **처음으로**
 * 좁아졌다. 유도 쪽 성질(「유도는 그 칸을 보지 않는다」)은 `CandidatePrefilterTest` 가 잠갔지만,
 * **그 변화가 화면 값에 무해하다**는 명제는 산문뿐이었다.
 *
 * ## 무엇을 등식으로 두는가
 *
 * 같은 전략·같은 행에서 두 실행을 비교한다 — ⓐ 거르기를 **존중하는** 실 [JdbcCandidateSource] 와
 * ⓑ 거르기를 **무시하는**(전건) 원천. `suggestions` 의 식별자 **순서까지** · `totalCount` · `state`
 * 가 같아야 한다. base 대조(옛 판의 출력)는 이 저장소에 실을 수 없으므로 — 옛 판은 바로 이 전략에서
 * 전건이었다 — **「좁힘 vs 전건」 등식이 같은 명제를 잰다**. ⓑ 가 base 거동이다.
 *
 * ## 왜 동순위 마감 표본을 두는가
 *
 * `take(candidateLimit)` 는 이 경로에서 **순서에 기대는 유일한 자리**다. 그것을 지키는 것은 질의의
 * 꼬리 정렬 둘(`notice_number` · `notice_round` = `notice` 의 PRIMARY KEY)이고, 정렬이 마감 하나로
 * 줄면 동순위 행의 상대 순서가 두 실행에서 갈려 앞쪽 N 이 다른 집합이 된다. 그래서 표본에 **마감이
 * 같은 행 넷**을 둔다 — 꼬리 정렬을 걷는 변이가 그 자리에서 붉는다.
 *
 * ## 공허 방지
 *
 * 등식만 재면 좁히기가 아무것도 걸러내지 않아도 초록이다. 그래서 맞는 공고가 있는 경우에는
 * **좁힌 쪽이 실제로 좁혔고**(`scanned > candidates.size`) **통과 행이 하나 이상**임을 함께 단언한다.
 * 빈 상태 둘은 그 대신 `state` 의 값을 양성으로 단언한다(`WATCH_NOT_CONFIGURED` · `NO_MATCH` —
 * 좁히기가 그 둘을 `NO_OPEN_NOTICES` 로 접으면 붉는다).
 */
class SuggestionBudgetPrefilterEquivalenceTest : CandidatePrefilterDbSupport() {
    /**
     * 마감이 **같은** 행 넷 + 다른 행 둘 — 앞 넷의 상대 순서는 질의의 꼬리 정렬만이 정한다.
     *
     * **번호 역순으로 심는다**(큰 번호가 먼저). 그래야 저장 순서가 번호 순과 어긋나고, 꼬리 정렬이
     * 없으면 동순위 넷이 **다른 순서로** 나온다 — 그것이 아래 순서 단언을 꼬리 정렬에 **민감하게**
     * 만드는 유일한 조건이다(삽입 순 = 번호 순이면 꼬리를 걷어도 같은 답이 나와 단언이 둔감하다,
     * 변이 `Vsort` 실측).
     *
     * 이 단언이 **보장 없는 거동에 기대는 것은 아니다.** 정상 코드에서는 `ORDER BY deadline_at,
     * notice_number, notice_round` 가 전순서라 결과가 저장 순서와 무관하게 하나로 정해진다 —
     * vacuum·plan 이 바뀌어도 초록이다. 저장 순서에 기대는 쪽은 **변이된 판**뿐이고, 그쪽은 「대개
     * 붉다」로 충분하다.
     */
    private fun seedTiedDeadlines() {
        insert("20270006", title = "도로 보수", deadlineAt = deadline.plusSeconds(1_200))
        insert("20270005", title = "상수도 설계", deadlineAt = deadline.plusSeconds(600))
        insert("20270004", title = "도로 정비", deadlineAt = deadline)
        insert("20270003", title = "하수관로 정비", deadlineAt = deadline)
        insert("20270002", title = "도로 확장", deadlineAt = deadline)
        insert("20270001", title = "도로포장 공사", deadlineAt = deadline)
    }

    @Test
    fun `예산을 둔 계정의 제안 목록이 좁혀도 전건과 같다`() {
        seedTiedDeadlines()
        val draft = StrategyDraft(requiredKeywordTerms = listOf("도로"), candidateLimit = 2)

        val screen = assertSameScreen(draft)

        // 공허 방지 — 좁히기가 실제로 걸러냈고 통과 행이 있다.
        assertNarrowingHappened(draft)
        screen.totalCount shouldBeGreaterThanOrEqual 1
        screen.state shouldBe SuggestionState.MATCHED
    }

    @Test
    fun `표시 상한의 앞쪽 N 이 동순위 마감에서도 같다`() {
        seedTiedDeadlines()
        // 맞는 행 넷 가운데 셋이 동순위 마감이고 **저장 순서는 번호 역순**이다 — 상한 둘이면 앞쪽
        // 둘이 꼬리 정렬(PK)로만 정해지고, 그 꼬리를 걷으면 다른 둘이 올라온다(변이 `Vsort`).
        val draft = StrategyDraft(requiredKeywordTerms = listOf("도로"), candidateLimit = 2)

        val screen = assertSameScreen(draft)

        screen.suggestions.size shouldBe 2
        // 꼬리 정렬(PK 둘)이 정하는 앞쪽 둘 — 마감 동순위 가운데 번호가 작은 둘이다.
        screen.suggestions.map { it.notice.id.number.value } shouldContainExactly listOf("20270001", "20270002")
    }

    @Test
    fun `규칙이 없는 예산 계정은 좁혀도 같은 빈 상태다`() {
        seedTiedDeadlines()
        // 유도는 「아무 행도 없음」을 내고 전건 쪽은 모든 행을 낸다 — 그래도 화면은 같아야 한다.
        val draft = StrategyDraft(candidateLimit = 3)

        val screen = assertSameScreen(draft)

        screen.totalCount shouldBe 0
        screen.state shouldBe SuggestionState.WATCH_NOT_CONFIGURED
    }

    @Test
    fun `맞는 공고가 없는 예산 계정은 좁혀도 같은 빈 상태다`() {
        seedTiedDeadlines()
        val draft = StrategyDraft(requiredKeywordTerms = listOf("어떤-공고에도-없는-낱말"), candidateLimit = 3)

        val screen = assertSameScreen(draft)

        screen.totalCount shouldBe 0
        screen.state shouldBe SuggestionState.NO_MATCH
    }

    /** 두 실행의 등식 — 좁힌 쪽의 결과를 돌려준다(그 쪽이 오늘의 거동이다). */
    private fun assertSameScreen(draft: StrategyDraft): SuggestionList {
        val narrowed = suggestionsWith(draft, source())
        val fullScan = suggestionsWith(draft, fullScanSource())

        narrowed.suggestions.map { it.notice.id } shouldContainExactly fullScan.suggestions.map { it.notice.id }
        narrowed.totalCount shouldBe fullScan.totalCount
        narrowed.state shouldBe fullScan.state
        return narrowed
    }

    /** 좁힌 질의가 실제로 모집단보다 적은 행을 냈는가 — 등식이 공허하지 않다는 증인. */
    private fun assertNarrowingHappened(draft: StrategyDraft) {
        val scan = source().openCandidates(candidatePrefilterFor(strategyOf(draft)))
        scan.scanned shouldBeGreaterThan scan.candidates.size
    }

    /**
     * 거르기를 **무시하는** 원천 — 받은 값을 버리고 전건을 묻는다. 이 slice 이전의 거동이고 등식의
     * 기준이다. 거르기 값을 test 가 직접 지을 수 없으므로(생성자가 `workflow` 모듈 `internal`)
     * `fullScanPrefilter()` 한 길로 들어온다.
     */
    private fun fullScanSource(): CandidateSourcePort =
        CandidateSourcePort { source().openCandidates(fullScanPrefilter()) }

    private fun suggestionsWith(
        draft: StrategyDraft,
        candidates: CandidateSourcePort,
    ): SuggestionList =
        ListSuggestionsUseCase(
            strategies = fixedReader(strategyOf(draft)),
            profiles = OperatorProfilePort { null },
            candidateSource = candidates,
            watchSubjects = productionWatchSubjects(),
            licenseGate = eligibleGate(),
            clock = clock,
        ).list(account)

    private fun fixedReader(strategy: OperatorStrategy): StrategyReader =
        object : StrategyReader {
            override fun load(account: AccountId): OperatorStrategy = strategy
        }
}
