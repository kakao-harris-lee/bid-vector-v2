package bidvector.app.collection

import bidvector.adapters.snapshot.RunStateDirectory
import bidvector.procurement.BudgetLimit
import bidvector.procurement.IndustryRestrictionAxis
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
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
import bidvector.workflow.strategy.Clock
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.springframework.boot.DefaultApplicationArguments
import java.nio.file.Files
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

    /**
     * **이 갈래가 넘기는 것은 창의 두 끝과 쪽뿐이다**(M19/19B D-6 — 앞 판의 주장을 바꿨다).
     *
     * 앞 판은 검색 조건의 낱말·기관·금액이 `null` 임을 단언했다 — 이 갈래가 검색 포트를 떠나면서
     * 그 주장은 **주장할 것이 없어졌다**(조건을 짓는 자리가 사라졌다). 남은 사실은 이음매의
     * 서명이다: 창의 두 끝과 쪽 번호·쪽 크기 넷뿐이라 이 층이 후보를 다른 축으로 좁힐 길이 없고,
     * 그 네 값이 설정에서 그대로 온다.
     */
    @Test
    fun `이 갈래가 넘기는 것은 창의 두 끝과 쪽뿐이다`() {
        val window = CapturingWindow()
        val candidates =
            RequirementCollectionCandidates(
                window = window,
                clock = Clock { NOW },
                deadlineWindow = Duration.ofDays(7),
                pageSize = 50,
            )

        candidates.open()
        candidates.candidatePage(2) shouldBe emptyList()

        val call = window.calls.single()
        call.asOf shouldBe NOW
        call.toInclusive shouldBe NOW.plus(Duration.ofDays(7))
        call.page shouldBe 2
        call.size shouldBe 50
    }

    @Test
    fun `한 run 의 쪽들은 같은 마감 창을 본다 — 걷는 사이에 시각이 전진해도`() {
        // 쪽마다 창의 하한을 다시 읽으면, 걷는 사이에 마감이 지난 공고가 집합에서 빠지면서
        // **뒷쪽이 앞으로 밀린다** — OFFSET 은 그대로이므로 그 run 에서 아예 안 보이는 후보가
        // 생기고, run 은 「창을 끝까지 걸었다」로 0 을 낸다.
        val ticks = mutableListOf(NOW, NOW.plus(Duration.ofMinutes(30)), NOW.plus(Duration.ofHours(2)))
        val window =
            CapturingWindow(pages = listOf(listOf(noticeIdOf("000")), listOf(noticeIdOf("001")), emptyList()))
        val candidates =
            RequirementCollectionCandidates(
                window = window,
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

        candidates.open()
        CollectRequirementsUseCase(
            candidates = candidates,
            source = answeredEmpty,
            store = AbsentRequirementStore,
        ).collect(callBudget = 5)

        window.calls shouldHaveSize 3
        window.calls.map { it.asOf }.distinct() shouldHaveSize 1
        window.calls.map { it.toInclusive }.distinct() shouldHaveSize 1
        // **쪽을 여럿 걸어도 창은 한 번 열린다**(M19/19E E-5 · ⓖ) — 쪽마다 다시 열면 걷는 사이에
        // 전략이 바뀌어 쪽이 밀린다. 그 수는 쪽 수(셋)와 갈려야 「쪽마다 연다」가 초록으로 남지 않는다.
        window.opens shouldBe 1
    }

    /**
     * **열지 않고는 쪽이 없다**(M19/19E E-9 의 차례) — 꼴 줄이 첫 쪽보다 먼저 선다는 것을 배선
     * 관례가 아니라 값으로 잠근다. 질의가 나가지 않았다는 것도 함께 센다.
     */
    @Test
    fun `좁히기를 열기 전에 쪽을 청하면 거절한다`() {
        val window = CapturingWindow(pages = listOf(listOf(noticeIdOf("000"))))
        val candidates =
            RequirementCollectionCandidates(window, Clock { NOW }, Duration.ofDays(1), pageSize = 1)

        shouldThrow<IllegalStateException> { candidates.candidatePage(0) }

        window.calls.shouldBeEmpty()
    }

    /**
     * **두 번 열지 않는다**(리뷰 r1 L-3) — 두 번째 열기는 청중과 전략을 다시 읽어 거르기 조각을 바꾸고,
     * 걷는 도중이라면 뒤쪽 쪽이 다른 조건으로 질의된다(E-5 가 금한 밀림). 열지 않고 쪽을 청하는 반대
     * 방향과 **같은 급으로** 값이 거절한다 — 호출 그래프에 기대지 않는다.
     */
    @Test
    fun `좁히기를 두 번 열면 거절한다`() {
        val window = CapturingWindow(pages = listOf(listOf(noticeIdOf("000"))))
        val candidates =
            RequirementCollectionCandidates(window, Clock { NOW }, Duration.ofDays(1), pageSize = 1)

        candidates.open()

        shouldThrow<IllegalStateException> { candidates.open() }
        withClue("거절한 열기가 창을 다시 열었다") { window.opens shouldBe 1 }
    }

    /**
     * **ⓕ 꼴 줄이 시작 줄 뒤 · 첫 쪽 앞에 선다**(M19/19E E-9) — 걷는 도중 실패로 끝난 run 에도 그
     * 줄이 남는다는 것이 그 차례의 요점이다.
     *
     * 차례를 재려면 두 사건이 **한 줄기**에 있어야 한다 — 로그 줄과 쪽 요청을 같은 목록에 적어
     * 그 순서를 값으로 본다.
     */
    @Test
    fun `꼴 줄은 시작 줄 뒤 첫 쪽 앞에 선다`() {
        val events = mutableListOf<String>()
        val shape = CandidateNarrowingShape(accounts = 2, narrowed = 1, fullScan = 0, admitsNothing = 1)

        runRequirementRunner(
            events = events,
            narrowing = { shape },
            candidates = { page -> events += "page=$page" },
        )

        // 마지막 칸을 관측에서 뽑지 않는다 — 그 등식은 항진이다(리뷰 r1 L-7). 「마침 줄이 마지막이다」는
        // 그 말대로 적는다.
        events.dropLast(1) shouldBe
            listOf(
                requirementStartLine(RUNNER_CALL_BUDGET),
                requirementShapeLine(shape),
                "page=0",
            )
        events.last() shouldContain "requirement-collection finished"
    }

    /**
     * **ⓔ 청중이나 전략을 읽지 못하면 호출 0 · 실패 줄이고 꼴 줄은 없다**(E-8). 「끝까지 걸었고
     * 후보가 0」과 같은 줄로 끝나면 계정을 잃은 고장이 날마다 조용하다.
     */
    @Test
    fun `여는 걸음이 실패하면 꼴 줄 없이 실패 줄로 끝난다`() {
        val events = mutableListOf<String>()

        shouldThrow<CollectionRunFailedException> {
            runRequirementRunner(
                events = events,
                narrowing = { error("fixture: 청중을 읽지 못했다") },
                candidates = { page -> events += "page=$page" },
            )
        }

        events shouldBe
            listOf(
                requirementStartLine(RUNNER_CALL_BUDGET),
                "requirement-collection failed cause=java.lang.IllegalStateException",
            )
        withClue("여는 걸음이 선 run 은 쪽을 청하지 않는다") { events.none { it.startsWith("page=") } shouldBe true }
    }

    /**
     * 꼴 줄이 싣는 것은 **수 넷뿐**이다(E-9) — 문면을 통째로 고정해 계정 키·낱말·전략 행이 실리는
     * 변이가 붉게 한다. 시작 줄과 마침 줄의 문면은 이 줄이 생겨도 움직이지 않는다(범위 밖).
     */
    @Test
    fun `꼴 줄은 계정 수와 갈래 셋의 수만 싣는다`() {
        // 네 수가 **모두 다르다** — 두 칸이 같으면 그 둘을 맞바꾼 변이에서 이 등식이 초록이다
        // (검증 r1 M-2).
        val line =
            requirementShapeLine(CandidateNarrowingShape(accounts = 6, narrowed = 3, fullScan = 2, admitsNothing = 1))

        line shouldBe "requirement-collection narrowing accounts=6 narrowed=3 fullScan=2 admitsNothing=1"
    }

    @Test
    fun `후보의 업종제한 선언은 묻지 않았다다 — 그래서 전부 조회 쪽으로 간다`() {
        val id = noticeIdOf("000")
        val window = CapturingWindow(pages = listOf(listOf(id)))
        val candidates =
            RequirementCollectionCandidates(window, Clock { NOW }, Duration.ofDays(1), pageSize = 1)

        candidates.open()
        val page = candidates.candidatePage(0)

        page.map { it.noticeId } shouldBe listOf(id)
        // **값이 하나다** — 그 칸은 이 slice 가 계약에 처음 등재했고 이미 저장된 공고의 투영에 없다.
        // 「값이 없다」(NoFlag)로 적으면 원천 품질 문제로 보이고, 「제한 없음」으로 적으면 조회를
        // 생략해 요건이 영영 비어 있다.
        page.map { it.restriction } shouldBe listOf(IndustryRestrictionAxis.NotCollected)
    }
}

private val NOW: Instant = Instant.parse("2026-12-04T09:00:00Z")

/** 이 run 의 호출 예산 — 단언이 시작 줄의 문면을 같은 수로 짓는다(손으로 두 번 적지 않는다). */
private const val RUNNER_CALL_BUDGET = 5

/**
 * 러너를 **그대로** 돌린다 — 잠금·시작 줄·여는 걸음·걷기·마침 줄의 **차례**가 이 함수의 측정
 * 대상이다(M19/19E E-5 · E-8 · E-9). 로그 줄과 쪽 요청을 같은 [events] 에 적어 그 순서를 값으로
 * 본다.
 *
 * 실행 상태 디렉터리는 임시 디렉터리다 — 이 test 는 잠금 축을 재지 않지만(형제 test 가 잰다) 러너가
 * 잠금 안에서만 돌기 때문에 자리가 있어야 한다.
 */
private fun runRequirementRunner(
    events: MutableList<String>,
    narrowing: CandidateNarrowingOpener,
    candidates: (Int) -> Unit,
) {
    val runStateDir = Files.createTempDirectory("m19-19e1-runner")
    RequirementCollectionRunner(
        useCase =
            CollectRequirementsUseCase(
                candidates = { page ->
                    candidates(page)
                    emptyList()
                },
                source = RequirementSourcePort { error("이 run 은 호출을 내지 않는다") },
                store = AbsentRequirementStore,
            ),
        narrowing = narrowing,
        callsPerRun = RUNNER_CALL_BUDGET,
        runState = RunStateDirectory(runStateDir),
        log = { events += it },
        termination = { },
    ).run(DefaultApplicationArguments())
}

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

/**
 * 창 쪽을 읽는 이음매의 이중체 — **창의 두 끝이 이 경계를 지나는 것이 이음매를 둔 이유다**
 * (M19/19B D-6). 호출마다 인자를 통째로 적어 두므로 「쪽마다 시계를 다시 읽는다」가 값으로 보인다.
 */
private class CapturingWindow(
    private val pages: List<List<NoticeId>> = emptyList(),
    private val shape: CandidateNarrowingShape = CandidateNarrowingShape(1, 1, 0, 0),
) : RequirementCollectionCandidates.Window {
    val calls = mutableListOf<WindowCall>()

    /** 연 횟수 — **run 당 한 번**이라는 사실을 쪽 수와 따로 센다(M19/19E E-5 · ⓖ). */
    var opens = 0
        private set

    override fun open(): RequirementCollectionCandidates.Window.Opened {
        opens += 1
        return object : RequirementCollectionCandidates.Window.Opened {
            override val shape = this@CapturingWindow.shape

            override fun noticeIds(
                asOf: Instant,
                toInclusive: Instant,
                page: Int,
                size: Int,
            ): List<NoticeId> {
                calls += WindowCall(asOf, toInclusive, page, size)
                return pages.getOrElse(calls.size - 1) { emptyList() }
            }
        }
    }
}

private data class WindowCall(
    val asOf: Instant,
    val toInclusive: Instant,
    val page: Int,
    val size: Int,
)

/** 후보 식별자 하나 — 이 층이 쥐는 것은 식별자이고 공고의 칸이 아니다. */
private fun noticeIdOf(round: String): NoticeId = NoticeId(NoticeNumber.of("20261204001"), NoticeRound.of(round))

/** 요건 표가 빈 상태 — 이 test 들이 재는 것은 후보·창·계수이고 저장이 아니다. */
private object AbsentRequirementStore : RequirementStorePort {
    override fun stored(noticeId: NoticeId): RequirementCollection = RequirementCollection.DataAbsent

    override fun save(
        noticeId: NoticeId,
        collection: RequirementCollection,
        mainFields: RequirementMainFields,
    ) = Unit
}
