package bidvector.workflow.collection

import bidvector.procurement.BudgetLimit
import bidvector.procurement.IndustryRestrictionAxis
import bidvector.procurement.NoticeId
import bidvector.procurement.QualificationFetchDecision
import bidvector.procurement.TruncationCause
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

    /**
     * 전송·쿼터·게이트웨이 결말 — 적지 않는다. 다음 run 이 같은 후보를 다시 집는다.
     *
     * [cause] 는 원천 회계의 절단 사유다(없으면 `null` — 사유 없는 짧은 읽기). **사유를 나르는 것이
     * 이 칸의 일이다**: 쿼터 소진·자격 차단은 다음 후보도 같은 답을 받으므로(원천의 거절이지 이 공고의
     * 사실이 아니다) 순회를 멈춰야 하고, 전송 실패는 그 공고만 접고 다음으로 간다. 그 갈림을 형제
     * 갈래(공고·개찰·낙찰)와 **같은 표**가 낸다.
     */
    data class SourceUnavailable(
        val cause: TruncationCause?,
    ) : RequirementFetchOutcome

    /**
     * 원천이 **다른 공고·차수**의 행을 실어 왔다 — 적지 않고 **그 후보만 건너뛴다**. 요청한 키로
     * 적으면 정정 전 요건이 정정 후 공고에 붙고, 그 공고는 이어 돌기에서 빠져 다시 조회되지 않는다.
     *
     * **순회는 멈추지 않는다**(수정 라운드 2 · vr r2 R2-1). 앞 판은 이 갈래에서 멈췄고, 그러면 독이
     * 든 후보 하나가 마감 창(≤30일) 동안 **매 run 을 같은 자리에서 세워** 뒤 후보를 0 으로 만든다.
     * 그 후보는 적히지 않았으므로 다음 run 의 후보로 남고 **매 run 호출 하나를 태운다** — 그 값은
     * [RequirementCollectionReport.mismatched] 로 보인다. 잇따르는 불일치만이 출처 수준 사실이고
     * 그 문턱이 [RESPONSE_MISMATCH_HALT_STREAK] 다.
     */
    data object ResponseMismatched : RequirementFetchOutcome
}

/**
 * **연속 불일치 문턱** — 응답이 요청한 공고의 것이 아닌 일이 이 수만큼 **잇따르면** run 을 멈춘다
 * (M17/17I 수정 라운드 2 · vr r2 R2-1).
 *
 * 불일치 하나는 **그 공고의 사실**일 수 있다(정정 중인 공고). 그 하나로 run 을 멈추면 마감 창
 * (≤30일) 동안 매 run 이 같은 공고에서 다시 멈춰 뒤 후보가 0 이 된다 — 독이 든 후보 하나가 갈래
 * 전체를 세운다. 반대로 잇따르는 불일치는 **오퍼레이션이 요청 키를 무시한다**는 출처 수준 사실이고,
 * 그때는 걸을수록 승인 호출만 태운다.
 *
 * **이 수는 처방이다**(실측에서 나온 수가 아니다 — 알려진 제한에 그렇게 적는다). 첫 실 표본에서
 * 정정 중 공고가 연달아 서는 일이 흔하면 올린다. 답한 응답 하나가 이 연속 계수를 지운다.
 */
internal const val RESPONSE_MISMATCH_HALT_STREAK = 3

/**
 * run 이 **멈춘 사실** — 형제 갈래의 `AwardCollectionHalt`·`OpeningCollectionHalt` 와 같은 축이다.
 * 셋을 가르는 이유는 운영자의 다음 행동이 다르기 때문이다(예산은 상한 조정 · 원천 거절은 기다림·자격
 * 수정 · 응답 불일치는 오퍼레이션 계약 확인).
 */
sealed interface RequirementCollectionHalt {
    /** 승인 상한이 막았다. */
    data class Budget(
        val limit: BudgetLimit,
    ) : RequirementCollectionHalt

    /** 원천이 거절했다(쿼터 소진 · 자격 차단). */
    data class SourceRejected(
        val cause: TruncationCause,
    ) : RequirementCollectionHalt

    /**
     * 응답이 요청한 공고·차수의 것이 아닌 일이 [RESPONSE_MISMATCH_HALT_STREAK] 번 **잇따랐다** —
     * 공고 하나의 사실이 아니라 오퍼레이션 계약이 깨진 것이다. 이 멈춤은 종료 코드가 **실패**이고
     * (`FAILED`) 그래서 경보가 울린다 — 미완(2)은 `SuccessExitStatus` 안이라 울지 않는다.
     */
    data object ResponseMismatch : RequirementCollectionHalt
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
    /** 응답이 **요청한 공고의 것이 아니었던** 공고 수 — 적히지 않았고 다음 run 의 후보로 남는다. */
    val mismatched: Int,
    val budgetExhausted: Boolean,
    /** run 이 멈췄다면 그 사유 — 마침 줄과 종료 코드가 이 칸을 읽는다. */
    val halted: RequirementCollectionHalt?,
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
        var pageIndex = 0
        var more = true
        while (more) {
            val page = candidates.candidatePage(pageIndex)
            tally = walkPage(page, tally.walked(page.size))
            pageIndex += 1
            // 빈 쪽이 끝이고, **멈춤·소진도 그 자리에서 끝이다** — 쪽을 더 걷는 것은 호출을 내지
            // 않지만 질의를 낸다. `pages` 는 그래서 「쪽 질의 수」이고 빈 쪽도 그 수에 든다.
            more = page.isNotEmpty() && !tally.stopped
        }
        return tally.report()
    }

    private fun walkPage(
        page: List<RequirementCandidate>,
        start: Tally,
    ): Tally {
        var tally = start
        for (candidate in page) {
            // **예산이 떨어진 자리에서 멈춘다** — 남은 후보를 세지 않는다. 「더 남았다」는
            // `budgetExhausted` 하나로 족하다(운영자의 다음 행동은 「다음 run 을 돌린다」 하나다).
            if (tally.budgetLeft == 0) return tally.exhausted()
            tally = visit(candidate, tally)
            // **원천이 거절했으면 그 자리에서 멈춘다** — 다음 후보도 같은 답을 받는다(아래
            // `haltOf`). 계속 걸으면 승인 상한만 태우고 run 은 `halted == null` 로 끝나 그 소진이
            // 보이지도 않는다(형제 개찰 갈래가 그 사고를 겪었다).
            if (tally.halt != null) break
        }
        return tally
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
            is RequirementFetchOutcome.SourceUnavailable -> {
                haltOf(outcome.cause)?.let { tally.unavailable().halted(it) } ?: tally.unavailable()
            }

            RequirementFetchOutcome.ResponseMismatched -> {
                tally.mismatched()
            }

            is RequirementFetchOutcome.Answered -> {
                store.save(decision.noticeId, outcome.collection)
                tally.answered(outcome.collection)
            }
        }
}

/**
 * 절단 사유 → **이 run 의 멈춤**. 표는 **형제 개찰 갈래의 그 표**다(`TruncationCause?.openingDirective()`
 * — 같은 모듈·같은 패키지의 `internal`). 사본을 만들지 않는 이유가 그 표의 KDoc 에 적혀 있다: 사유가
 * 늘면 컴파일이 **한 자리**를 가리켜야 하고, 두 자리면 둘이 갈린다. 이름이 개찰 쪽인 것은 그 함수의
 * 다른 두 소비 자리가 이 slice 의 in_scope 밖이라 고치지 않은 대가다 — 그 부채의 장부 자리는
 * `OPEN-17I-HALT-TABLE-NAMING` 이고(cr r2 N-6), 거동은 없다.
 *
 * `null` = 멈추지 않는다(이 공고의 사실이거나 전송 실패 — 다음 후보로 간다).
 */
private fun haltOf(cause: TruncationCause?): RequirementCollectionHalt? =
    when (val directive = cause.openingDirective()) {
        is OpeningWalkDirective.HaltBudget -> RequirementCollectionHalt.Budget(directive.limit)
        is OpeningWalkDirective.HaltSource -> RequirementCollectionHalt.SourceRejected(directive.cause)
        OpeningWalkDirective.Continue -> null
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
    val mismatched: Int = 0,
    /**
     * **잇따른** 불일치 수 — 답한 응답 하나가 이 칸을 0 으로 되돌린다(그 응답이 요청한 키로 왔다는
     * 것이 「오퍼레이션은 키를 지킨다」의 증거다). 누계가 아니라 연속이라서 긴 run 에 흩어진 불일치가
     * 합쳐져 멀쩡한 갈래를 멈추지 않는다.
     */
    val mismatchStreak: Int = 0,
    val halt: RequirementCollectionHalt? = null,
    val budgetExhausted: Boolean = false,
) {
    val budgetLeft: Int get() = budget - fetched

    /**
     * 더 걸을 이유가 없는 상태 — 예산 소진이거나 원천이 거절했다. **쪽 순회와 후보 순회 둘이 같은
     * 술어를 본다**(바깥 `while` 이 이 값을 다시 읽는 자리가 안쪽 `break` 하나당 하나다).
     */
    val stopped: Boolean get() = budgetExhausted || halt != null

    fun walked(pageSize: Int): Tally = copy(candidates = candidates + pageSize, pages = pages + 1)

    fun alreadyStored(): Tally = copy(alreadyStored = alreadyStored + 1)

    fun skipped(): Tally = copy(skipped = skipped + 1)

    fun unavailable(): Tally = copy(fetched = fetched + 1, unavailable = unavailable + 1)

    /**
     * 불일치 하나 — 후보는 건너뛰고 **연속 계수**만 올린다. 그 계수가 문턱에 닿는 순간 멈춤이 선다
     * (불일치 하나로 멈추지 않는 사유는 [RequirementFetchOutcome.ResponseMismatched] 의 KDoc).
     */
    fun mismatched(): Tally {
        val streak = mismatchStreak + 1
        val counted = copy(fetched = fetched + 1, mismatched = mismatched + 1, mismatchStreak = streak)
        return if (streak < RESPONSE_MISMATCH_HALT_STREAK) {
            counted
        } else {
            counted.halted(RequirementCollectionHalt.ResponseMismatch)
        }
    }

    fun halted(halt: RequirementCollectionHalt): Tally = copy(halt = halt)

    fun answered(collection: RequirementCollection): Tally =
        when (collection) {
            // `Answered` 가 생성자에서 이 갈래를 거부한다 — 여기 오면 타입이 거짓말을 한 것이다.
            RequirementCollection.DataAbsent -> {
                error("답한 응답이 DataAbsent 다")
            }

            RequirementCollection.CollectionFailed -> {
                copy(fetched = fetched + 1, unrepresentable = unrepresentable + 1, mismatchStreak = 0)
            }

            is RequirementCollection.Collected -> {
                copy(
                    fetched = fetched + 1,
                    answered = answered + 1,
                    mismatchStreak = 0,
                    parsedRows = parsedRows + collection.rows.count { it is RequirementRow.Parsed },
                    unparsableRows = unparsableRows + collection.rows.count { it is RequirementRow.Unparsable },
                )
            }
        }

    fun exhausted(): Tally = copy(budgetExhausted = true)

    fun report(): RequirementCollectionReport =
        RequirementCollectionReport(
            candidates = candidates,
            pagesWalked = pages,
            alreadyStored = alreadyStored,
            skippedNoRestriction = skipped,
            fetched = fetched,
            sourceUnavailable = unavailable,
            noticesAnswered = answered,
            parsedRows = parsedRows,
            unparsableRows = unparsableRows,
            unrepresentable = unrepresentable,
            mismatched = mismatched,
            budgetExhausted = budgetExhausted,
            halted = halt,
        )
}
