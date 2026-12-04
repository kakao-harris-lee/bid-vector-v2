package bidvector.workflow.collection

import bidvector.procurement.IndustryRestrictionAxis
import bidvector.procurement.NoticeId
import bidvector.procurement.QualificationFetchDecision
import bidvector.procurement.decideQualificationFetch
import bidvector.qualification.RequirementCollection
import bidvector.qualification.RequirementRow

/**
 * 요건을 채울 후보 하나 — 공고와 그 공고의 업종제한 **선언**(D-3).
 *
 * 선언을 후보가 **싣고 오는** 이유: 그 값은 저장된 공고 목록 원문의 칸이고 그것을 읽는 것은 어댑터의
 * 일이다(필드 계약을 아는 자리). use case 가 원문을 들여다보면 구조 게이트가 막는다.
 */
data class RequirementCandidate(
    val noticeId: NoticeId,
    val restriction: IndustryRestrictionAxis,
)

/**
 * 후보 쪽 — **쪽 단위**다(한 번에 전건을 펴지 않는다). 건너뛴 후보는 호출 예산을 쓰지 않으므로 한 run 이
 * 여러 쪽을 걸을 수 있고, 빈 쪽이 끝이다.
 */
fun interface RequirementCandidatePort {
    fun candidatePage(page: Int): List<RequirementCandidate>
}

/**
 * 한 공고에 대한 원천의 결말.
 *
 * **둘을 가르는 것이 이 타입의 요점이다**(COL-04 「제한 없음」과 「수집 실패」의 구분과 같은 축).
 * 원천이 **답했다면** 그 답을 적는다 — 행이 0 이어도 적는다(요건 없음은 모름이 아니다). 원천이
 * 답하지 못했다면(전송·쿼터·게이트웨이) 아무것도 적지 않는다: 「모름」을 적는 순간 그것이 영구
 * 사실이 되고, 다음 run 은 그 공고를 다시 부르지 않는다.
 */
sealed interface RequirementFetchOutcome {
    /**
     * 원천이 답했다. [collection] 은 [RequirementCollection.DataAbsent] 일 수 **없다** —
     * 「저장된 것이 없다」는 읽기 쪽 어휘이고, 답한 응답을 그 값으로 적으면 적은 것과 안 적은 것이
     * 같은 값이 된다. 행 0 의 답은 `Collected(emptyList())` 다.
     */
    data class Answered(
        val collection: RequirementCollection,
    ) : RequirementFetchOutcome {
        init {
            require(collection != RequirementCollection.DataAbsent) {
                "답한 응답을 DataAbsent 로 적을 수 없다 — 행 0 은 Collected(emptyList()) 다"
            }
        }
    }

    /** 전송·쿼터·게이트웨이 결말 — 적지 않는다. 다음 run 이 같은 후보를 다시 집는다. */
    data object SourceUnavailable : RequirementFetchOutcome
}

/**
 * 자격 원문 조회 — 서명이 [QualificationFetchDecision.Fetch] 를 요구해 조회 가치 술어를 거치지 않은
 * 호출이 **컴파일되지 않는다**(`DocumentSourcePort` 와 같은 방어를 이 층에서도 잃지 않는다).
 */
fun interface RequirementSourcePort {
    fun collect(evidence: QualificationFetchDecision.Fetch): RequirementFetchOutcome
}

/**
 * 요건 표 읽기·쓰기. [stored] 가 [RequirementCollection.DataAbsent] 가 **아니면** 그 공고는 이 run 의
 * 후보가 아니다 — 그 하나가 이어 돌기(568 건 이틀)와 재실행 멱등을 함께 준다.
 */
interface RequirementStorePort {
    fun stored(noticeId: NoticeId): RequirementCollection

    fun save(
        noticeId: NoticeId,
        collection: RequirementCollection,
    )
}

/**
 * run 의 회계 — **마침 줄의 수가 여기서 온다**(D-8). 대응률은 사람이 더하는 수가 아니라
 * [parsedRows] 와 [unparsableRows] 의 비다.
 */
data class RequirementCollectionReport(
    val candidates: Int,
    val pagesWalked: Int,
    val alreadyStored: Int,
    val skippedNoRestriction: Int,
    val fetched: Int,
    val sourceUnavailable: Int,
    val noticesAnswered: Int,
    val parsedRows: Int,
    val unparsableRows: Int,
    val unrepresentable: Int,
    val budgetExhausted: Boolean,
)

/**
 * **면허 요건을 채우는 run**(M17/17I D-2) — 후보를 쪽 단위로 걸으며 조회 가치가 있는 공고에만 호출을
 * 내고, 원천이 답한 것을 요건 표에 적는다.
 *
 * 이 run 은 **판정을 바꾸지 않는다**(D-6) — 적힌 요건을 소비하는 포트는 `RecordOnly` shadow 뒤에 있어
 * 사용자 가시 출력이 오늘과 같다. 그래서 이 run 의 성공은 「사용자 화면이 달라졌다」가 아니라
 * **마침 줄의 계수**로만 읽는다.
 */
class CollectRequirementsUseCase(
    private val candidates: RequirementCandidatePort,
    private val source: RequirementSourcePort,
    private val store: RequirementStorePort,
) {
    fun collect(callBudget: Int): RequirementCollectionReport {
        require(callBudget >= 0) { "호출 예산은 음수일 수 없다: $callBudget" }
        var tally = Tally(budget = callBudget)
        var page = 0
        while (true) {
            val candidatePage = candidates.candidatePage(page)
            tally = tally.walked(candidatePage.size)
            page += 1
            if (candidatePage.isEmpty()) break
            for (candidate in candidatePage) {
                // **예산이 떨어진 자리에서 멈춘다** — 남은 후보를 세지 않는다. 세려면 쪽을 더 걸어야
                // 하고, 그 걷기는 호출을 내지 않지만 질의를 낸다. 「더 남았다」는 budgetExhausted
                // 하나로 족하다(운영자의 다음 행동은 「다음 run 을 돌린다」 하나다).
                if (tally.budgetLeft == 0) return tally.exhausted()
                tally = visit(candidate, tally)
            }
        }
        return tally.report()
    }

    private fun visit(
        candidate: RequirementCandidate,
        tally: Tally,
    ): Tally {
        if (store.stored(candidate.noticeId) != RequirementCollection.DataAbsent) return tally.alreadyStored()
        return when (val decision = decideQualificationFetch(candidate.noticeId, candidate.restriction)) {
            is QualificationFetchDecision.Skip -> tally.skipped()
            is QualificationFetchDecision.Fetch -> fetch(decision, tally)
        }
    }

    private fun fetch(
        decision: QualificationFetchDecision.Fetch,
        tally: Tally,
    ): Tally =
        when (val outcome = source.collect(decision)) {
            RequirementFetchOutcome.SourceUnavailable -> {
                tally.unavailable()
            }

            is RequirementFetchOutcome.Answered -> {
                store.save(decision.noticeId, outcome.collection)
                tally.answered(outcome.collection)
            }
        }
}

/**
 * 계수의 **값 표현** — `var` 열한 개를 쓰지 않는 이유는 순회 몸통이 한 칸을 올리고 다른 칸을 잊는 자리를
 * 없애기 위해서다. 각 갈래가 자기 전이를 하나씩 갖고, 그 전이 밖에서 칸이 바뀌지 않는다.
 */
private data class Tally(
    val budget: Int,
    val candidates: Int = 0,
    val pages: Int = 0,
    val alreadyStored: Int = 0,
    val skipped: Int = 0,
    val fetched: Int = 0,
    val unavailable: Int = 0,
    val answered: Int = 0,
    val parsedRows: Int = 0,
    val unparsableRows: Int = 0,
    val unrepresentable: Int = 0,
) {
    val budgetLeft: Int get() = budget - fetched

    fun walked(pageSize: Int): Tally = copy(candidates = candidates + pageSize, pages = pages + 1)

    fun alreadyStored(): Tally = copy(alreadyStored = alreadyStored + 1)

    fun skipped(): Tally = copy(skipped = skipped + 1)

    fun unavailable(): Tally = copy(fetched = fetched + 1, unavailable = unavailable + 1)

    fun answered(collection: RequirementCollection): Tally =
        when (collection) {
            // `Answered` 가 생성자에서 이 갈래를 거부한다 — 여기 오면 타입이 거짓말을 한 것이다.
            RequirementCollection.DataAbsent -> {
                error("답한 응답이 DataAbsent 다")
            }

            RequirementCollection.CollectionFailed -> {
                copy(fetched = fetched + 1, unrepresentable = unrepresentable + 1)
            }

            is RequirementCollection.Collected -> {
                copy(
                    fetched = fetched + 1,
                    answered = answered + 1,
                    parsedRows = parsedRows + collection.rows.count { it is RequirementRow.Parsed },
                    unparsableRows = unparsableRows + collection.rows.count { it is RequirementRow.Unparsable },
                )
            }
        }

    fun report(): RequirementCollectionReport = reportWith(pages, budgetExhausted = false)

    fun exhausted(): RequirementCollectionReport = reportWith(pages, budgetExhausted = true)

    private fun reportWith(
        pagesWalked: Int,
        budgetExhausted: Boolean,
    ): RequirementCollectionReport =
        RequirementCollectionReport(
            candidates = candidates,
            pagesWalked = pagesWalked,
            alreadyStored = alreadyStored,
            skippedNoRestriction = skipped,
            fetched = fetched,
            sourceUnavailable = unavailable,
            noticesAnswered = answered,
            parsedRows = parsedRows,
            unparsableRows = unparsableRows,
            unrepresentable = unrepresentable,
            budgetExhausted = budgetExhausted,
        )
}
