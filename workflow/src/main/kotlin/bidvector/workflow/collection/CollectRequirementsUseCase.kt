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
     *
     * [mainFields] 는 요건과 **나란히 가는 둘째 짐**이다(M19/19A D-5) — 담을 수 없는 응답과 행 0 의
     * 답은 실을 행이 없으므로 **비어 있어야 한다**(`RequirementMainFields.EMPTY`).
     *
     * **기본값을 두지 않는다**(수정 라운드 1 · cr MEDIUM · 통합 L-2 · vr L-1) — 짓는 자리마다 그 짐을
     * 어떻게 할지 말하게 한다(저장 포트의 같은 사유). 기본값이 있으면 덧붙임을 잊은 원천이 **컴파일을
     * 지나** 저장 어댑터에 닿아서야 소리를 내고, 그때는 그 run 이 마침 줄 없이 죽는다.
     */
    data class Answered(
        val collection: RequirementCollection,
        val mainFields: RequirementMainFields,
    ) : RequirementFetchOutcome {
        init {
            require(collection != RequirementCollection.DataAbsent) {
                "답한 응답을 DataAbsent 로 적을 수 없다 — 행 0 은 Collected(emptyList()) 다"
            }
            // **받는 꼴을 닫는다** — 길이 등식을 저장 한 자리에만 두면 다른 저장 구현이 그 불변을
            // 잃고(대역 저장소가 실물이다), workflow 층의 test 가 **출하 저장이 거절할 상태**를
            // 단언하면서 초록이 된다. 담을 수 없는 답에는 실을 행이 없으므로 덧붙임도 비어야 한다 —
            // 한 술어가 그 둘을 함께 닫는다. 저장의 `require` 는 심층 방어로 남는다(포트는 use case
            // 밖에서도 불린다).
            require(mainFields.values.size == answeredRowCount(collection)) {
                "덧붙임은 요건 행과 같은 길이여야 한다 — 행 ${answeredRowCount(collection)} · " +
                    "덧붙임 ${mainFields.values.size}"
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
     * **순회는 멈추지 않는다 — 한 번도**(수정 라운드 2 · vr r2 R2-1, 수정 라운드 3 · vr r3 R3-1).
     * 앞 판 둘이 각각 「불일치 하나」와 「잇따른 불일치」에서 멈췄고, 둘 다 같은 굶주림을 냈다: 독이
     * 든 후보가 마감 창(≤30일) 동안 **매 run 을 같은 자리에서 세워** 뒤 후보를 0 으로 만든다(건너뜀이
     * 연속 계수를 지우지 않으므로 서로 **무관한** 불일치 셋이 인접하기만 해도 그랬다).
     *
     * 그 후보는 적히지 않았으므로 다음 run 의 후보로 남고 **매 run 호출 하나를 태운다** — 그 값은
     * [RequirementCollectionReport.mismatched] 로 보인다. 호출 낭비를 묶는 것은 멈춤이 아니라 이
     * 갈래의 **하루 예산**이다. 출처 수준 사실은 **한 run 의 누계**로 읽고
     * ([RESPONSE_MISMATCH_FAILURE_THRESHOLD]), 그 판단은 run 이 끝난 뒤 종료 코드가 진다.
     */
    data object ResponseMismatched : RequirementFetchOutcome
}

/**
 * 답이 싣는 **요건 행 수** — 담을 수 없는 답(`CollectionFailed`)에는 실을 행이 없다. 소진 `when` 이라
 * 새 갈래가 생기면 컴파일이 이 자리를 가리킨다(「0 이 맞는가」를 그때 사람이 답한다).
 *
 * `DataAbsent` 가지는 **소진을 위해서만 있다** — 답한 결말이 그 값일 수 없다는 것은 위 `init` 의 첫
 * 술어가 이미 거부한다(이 함수는 그 뒤에 불린다).
 */
private fun answeredRowCount(collection: RequirementCollection): Int =
    when (collection) {
        is RequirementCollection.Collected -> collection.rows.size
        RequirementCollection.CollectionFailed, RequirementCollection.DataAbsent -> 0
    }

/**
 * 요건 행과 **나란히 가는 덧붙임** — 행마다 그 원문 항목이 싣고 온 주력분야다(없으면 `null`).
 * M19/19A D-5 · 승인 장부 P-19.
 *
 * **판정이 읽는 값이 아니다.** 그래서 커널의 요건 타입(`RequirementCollection`·`RequirementRow`)에
 * 칸을 더하지 않고 이 짐을 따로 세웠다 — 더하면 「판정에 쓰지 않는다」가 타입에서 깨지고 판정 봉투로
 * 새는 길이 생긴다. 이 값이 닿는 자리는 **저장 하나**이고 읽기 경로([RequirementStorePort.stored])는
 * 이 값을 돌려주지 않는다.
 *
 * 요건 행과 **같은 차례 · 같은 길이**다. 그 등식은 [RequirementFetchOutcome.Answered] 가 지을 때
 * 거절하고 저장이 한 번 더 거절한다 — 어긋난 채로 적히면 한 항목의 주력분야가 다른 항목의 행에 붙고,
 * 그 거짓은 요건 표에 영구히 남는다.
 *
 * **이 타입을 로그·예외 문면에 찍지 않는다**(통합 N-3). `data class` 의 기본 문자열 표현이 상류 자유
 * 문자열을 **전부** 낸다 — 계수만 적거나 값을 꺼내 쓰는 자리를 따로 둔다.
 */
data class RequirementMainFields(
    val values: List<String?>,
) {
    companion object {
        /** 실을 행이 없는 답의 덧붙임 — 「값이 없다」가 아니라 **행이 없다**는 뜻이다. */
        val EMPTY = RequirementMainFields(emptyList())
    }
}

/**
 * **한 run 의 불일치 문턱** — 응답이 요청한 공고의 것이 아닌 일이 **한 run 에서** 이 수만큼 나면 그
 * run 은 실패로 끝난다(M17/17I 수정 라운드 3 · vr r3 R3-1).
 *
 * 불일치 하나는 **그 공고의 사실**일 수 있다(정정 중인 공고). 반대로 한 run 에 여럿이 쌓이는 것은
 * **오퍼레이션이 요청 키를 무시한다**는 출처 수준 사실이고, 그때는 사람이 와야 풀린다(§19.2).
 *
 * **「연속」이 아니라 누계인 사유**: 앞 판은 연속을 셌고 답한 응답만 그 칸을 지웠다 — 건너뜀
 * (저장됨·제한없음)과 불가는 투명했으므로 서로 무관한 불일치 셋이 호출 순서에서 인접하기만 하면
 * 멈췄고, 그 자리가 매 run 반복돼 뒤 후보가 굶었다. 누계는 그 사각이 없고 운영자 문면과도 같다
 * (「한 run 에서 N 건 이상」 — cr r3 R3-2).
 *
 * **이 수는 처방이다**(실측에서 나온 수가 아니다 — 알려진 제한에 그렇게 적는다). 첫 실 표본에서
 * 정정 중 공고가 한 run 에 셋 이상 드는 일이 흔하면 올린다.
 */
internal const val RESPONSE_MISMATCH_FAILURE_THRESHOLD = 3

/**
 * **이 run 의 불일치가 문턱 이상인가** — 종료 코드를 가르는 술어다(app 출구가 읽는다).
 *
 * 멈춤(`halted`)이 아니라 **계수**를 읽는다: 불일치는 순회를 멈추지 않으므로 끝까지 걸은 run 도 이
 * 상태일 수 있고, 그 run 은 사람이 와야 풀린다.
 */
fun RequirementCollectionReport.responseMismatchBeyondThreshold(): Boolean =
    mismatched >= RESPONSE_MISMATCH_FAILURE_THRESHOLD

/**
 * run 이 **멈춘 사실** — 형제 갈래의 `AwardCollectionHalt`·`OpeningCollectionHalt` 와 같은 축이다.
 * 둘을 가르는 이유는 운영자의 다음 행동이 다르기 때문이다(예산은 상한 조정 · 원천 거절은 기다림·자격
 * 수정). **응답 불일치는 여기 없다** — 그것은 순회를 멈추지 않고 run 의 누계로 읽는다
 * ([RESPONSE_MISMATCH_FAILURE_THRESHOLD]).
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

    /**
     * [mainFields] 에 기본값을 두지 않는다 — 부르는 자리마다 **그 짐을 어떻게 할지 말하게** 한다.
     * 기본값이 있으면 덧붙임을 잃은 호출이 조용히 통과하고, 그 손실은 공고마다 한 번뿐인 수집을
     * 다시 돌려야 메워진다.
     */
    fun save(
        noticeId: NoticeId,
        collection: RequirementCollection,
        mainFields: RequirementMainFields,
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
    /**
     * 읽지 못한 **행** 수 — 항목 수가 아니다(M19/19A). 한 원문 항목이 면허제한명과 허용업종목록을
     * 함께 싣고 **둘 다** 못 읽히면 이 수가 그 항목에 **2** 로 선다. 두 쪽이 다 읽혔을 때 행이 둘인
     * 것과 같은 셈법이다 — 쪽마다 센다. 그래서 대응률(이 수와 [parsedRows] 의 비)은 **쪽 단위**이고,
     * 항목 단위로 읽으면 두 칸 공존이 많은 창에서 분모가 부푼 것처럼 보인다.
     */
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
                // 덧붙임은 **그대로 넘긴다** — 이 use case 는 그 값을 읽지도 세지도 않는다(계수는
                // 요건 행의 것이다).
                store.save(decision.noticeId, outcome.collection, outcome.mainFields)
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
        OpeningWalkDirective.Continue -> cause.requirementBranchRejection()
    }

/**
 * **이 갈래 전용 사전 분류** — 공유 표가 「계속」이라 답한 사유 가운데 **이 갈래에서는 원천 수준**인
 * 것(수정 라운드 3 · Codex r2 high).
 *
 * `NotRetryable` 이 그 하나다. 그 사유로 접히는 `resultCode` 는 활용 미승인(`20`) · 미등록 키(`30`) ·
 * 기한만료 키(`31`) · 미등록 IP(`32`) · 오퍼레이션 부재(`12`)이고, **다섯 다 호출 자체의 사실**이다 —
 * 이 run 은 후보마다 **같은 오퍼레이션을 같은 키로** 부르므로 다음 후보도 같은 답을 받는다. 앞 판은
 * 공유 표의 「계속」을 그대로 받아 하루 상한을 전부 태웠고(후보마다 거절 하나), run 은 멈춤 없이
 * 끝나 **경보도 울지 않았다**.
 *
 * **공유 표(`openingDirective`)를 고치지 않은 사유**: 그 표가 읽는 범주표
 * (`KONEPS_OPERATIONAL_RESULT_CODE_CATEGORIES`)는 운영자 승인(P-4 ②③)으로 등재된 정책 값이고,
 * `30`~`32` 가 `NOT_RETRYABLE` 이라는 사실을 **이 slice 의 in_scope 밖 runbook**
 * (`docs/runbook/m6-6g-real-collection.md`)이 문면으로 든다. 범주를 옮기면 그 승인과 문면, 그리고
 * 형제 셋(공고·개찰·낙찰)의 거동이 함께 움직인다 — 그 축은 이 slice 가 아니다. 그래서 **이 갈래의
 * 판단만** 좁혀 세우고 그 부채를 `OPEN-17I-NOT-RETRYABLE-SHARED-TABLE` 로 등재했다.
 *
 * 소진 `when` — 새 사유가 생기면 컴파일이 이 자리도 가리킨다.
 */
private fun TruncationCause?.requirementBranchRejection(): RequirementCollectionHalt? =
    when (this) {
        TruncationCause.NotRetryable -> RequirementCollectionHalt.SourceRejected(this)

        // 이 갈래에서도 공고 하나의 사실이거나(전송·서버·구조) 걷기 축의 사실이다(쪽·자기 조절).
        // `InputError` 를 여기 두지 않는 사유: 요청의 변하는 부분이 **공고 키**라 그 거절이 그 공고의
        // 사실일 수 있다(상한이 낭비를 묶는다).
        null,
        is TruncationCause.BudgetExhausted,
        TruncationCause.QuotaExhausted,
        TruncationCause.AccessBlocked,
        TruncationCause.MaxPages,
        TruncationCause.RepeatedPage,
        TruncationCause.Timeout,
        TruncationCause.TransportFailure,
        TruncationCause.ServerError,
        TruncationCause.InputError,
        TruncationCause.Unclassified,
        TruncationCause.StructureFailure,
        TruncationCause.SelfThrottled,
        -> null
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
     * 불일치 하나 — 후보는 건너뛰고 누계만 올린다. **멈춤은 여기서 서지 않는다**(사유는
     * [RequirementFetchOutcome.ResponseMismatched] 의 KDoc): 이 run 의 누계가 문턱을 넘었는지는
     * run 이 끝난 뒤 [responseMismatchBeyondThreshold] 가 읽는다.
     */
    fun mismatched(): Tally = copy(fetched = fetched + 1, mismatched = mismatched + 1)

    fun halted(halt: RequirementCollectionHalt): Tally = copy(halt = halt)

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
