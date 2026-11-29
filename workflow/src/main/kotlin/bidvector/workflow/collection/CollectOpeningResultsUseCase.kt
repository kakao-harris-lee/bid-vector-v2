package bidvector.workflow.collection

import bidvector.procurement.AttemptKind
import bidvector.procurement.AttemptLedger
import bidvector.procurement.AttemptOutcome
import bidvector.procurement.BudgetLimit
import bidvector.procurement.BusinessDivision
import bidvector.procurement.COLLECTION_BUDGET_ZONE
import bidvector.procurement.CollectedAxisStore
import bidvector.procurement.CollectionAttempt
import bidvector.procurement.CollectionReferenceDate
import bidvector.procurement.CollectionRunMeta
import bidvector.procurement.CollectionRunStore
import bidvector.procurement.DetailFetchDecision
import bidvector.procurement.DetailFetchGates
import bidvector.procurement.InstitutionalAxis
import bidvector.procurement.InstitutionalExclusion
import bidvector.procurement.KonepsCollectionPolicyData
import bidvector.procurement.NoticeId
import bidvector.procurement.OpeningResultSourcePort
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.RawObservationStore
import bidvector.procurement.SourceBatch
import bidvector.procurement.SourceEndpoint
import bidvector.procurement.TruncationCause
import bidvector.procurement.attemptOutcomeOf
import bidvector.workflow.collection.NoticeKeyHash
import bidvector.workflow.strategy.Clock
import java.time.Instant
import java.time.LocalDate

/**
 * 6G 수집 갈래가 부르는 업무 하나 — 이름·대분류·포트. 대분류는 **포트가 아니라 여기**가 안다:
 * 개찰 축 응답에는 업무 필드가 없고 어느 오퍼레이션으로 받았는가가 곧 대분류다(D-6F9-1).
 */
class OpeningCollectionSource(
    val name: CollectionSourceName,
    val division: BusinessDivision,
    val port: OpeningResultSourcePort,
)

/**
 * 실행이 멈춘 사실 — **우리 예산과 원천의 거절을 구별한다.** 예산은 승인 범위를 다 쓴 것(내일 이어
 * 돌 수 있다)이고, 원천의 거절은 쿼터 소진이거나 차단(401·403)이다(더 부르면 거부만 쌓인다). 하나로
 * 접으면 다음 걸음을 정할 수 없다 — 그래서 사유 칸에는 **그 사유 자신**이 실린다.
 */
data class OpeningCollectionHalt(
    val budgetLimit: BudgetLimit?,
    val truncationCause: TruncationCause?,
    /** **손도 대지 않은** 표본 수 — 반쯤 받은 공고는 여기 들지 않는다(D-6G-44 K6). */
    val notAttempted: Int,
    /**
     * 멈춘 그 공고를 **반쯤 받았는가 — 관측이지 추측이 아니다**(D-6G-59). 예산 거부도 쿼터 거절도
     * 축 사이에서 온다(상한 판정의 단위가 호출 하나다, D-6G-47) — 어느 쪽이든 그 공고는 축 일부만
     * 적재된 채 남을 수 있다. 앞 문면 「예산은 공고 단위로 통째로 허가하므로 반쪽이 생기지 않는다」
     * 는 참인 적이 없었다. 이 사실을 계수에 접으면 「손대지 않았다」가 거짓이 되고, 이어 돌기가
     * 무엇을 다시 불러야 하는지도 흐려진다.
     */
    val partialNotice: Boolean = false,
) {
    init {
        require((budgetLimit == null) != (truncationCause == null)) {
            "멈춤 사유는 예산이거나 원천의 거절(쿼터·차단)이지 둘 다이거나 둘 다 아닐 수 없다"
        }
    }
}

/** 표본틀과 표본 — 상세를 한 번도 부르지 않고도 나온다(결과를 보기 전에 확정된다는 것의 형태). */
data class OpeningCollectionPlan(
    val frameSize: Int,
    val sample: SampleOutcome,
    val halt: OpeningCollectionHalt?,
)

data class OpeningCollectionReport(
    val frameSize: Int,
    val sample: SampleOutcome,
    val detailCalls: Int,
    /** 확정 표본인데 이번 표본틀에서 보이지 않은 공고 수 — 표본을 바꾸지 않고 사실만 센다(D-6G-39). */
    val sampleUnseen: Int,
    val halted: OpeningCollectionHalt?,
    /** 조회 가치 술어가 **부르지 않기로 한** 축의 사유별 수(M6/G1-C03) — 회계의 한 칸이 잃는 사유다. */
    val skipped: DetailSkipCounts,
    /**
     * 이번 실행이 제도 축을 **물었는가**(M16/16A1) — 「꺼져서 거른 것이 0」과 「물었는데 0」을 가른다.
     * 계수만 싣고 이 칸을 빼면 끝 줄이 그 둘을 같은 모양으로 말한다.
     */
    val prefilter: InstitutionalPrefilterState,
)

/**
 * 한 표본 공고에 부를 상세 축(D-6G-20) — 예비가격 상세 · 개찰완료 · 기초금액은 **모든 업무**, A값은
 * **공사만**(D-6G-12). 기초금액 조회가 여기 드는 이유는 예가 범위율·기초금액 공개일시가 그 오퍼레이션
 * 에서만 오기 때문이다(D-6G-19).
 */
private fun detailAxesFor(division: BusinessDivision): List<DetailAxis> =
    when (division) {
        BusinessDivision.CONSTRUCTION -> {
            listOf(
                DetailAxis.RESERVE_PRICE,
                DetailAxis.OPENING_COMPLETE,
                DetailAxis.BASE_AMOUNT,
                DetailAxis.BID_PRICE_FORMULA_A,
            )
        }

        BusinessDivision.SERVICE, BusinessDivision.GOODS, BusinessDivision.FOREIGN -> {
            listOf(DetailAxis.RESERVE_PRICE, DetailAxis.OPENING_COMPLETE, DetailAxis.BASE_AMOUNT)
        }
    }

/**
 * **승격의 목록/상세 판정이 이 열거와 등식이어야 한다**(D-7C5P-11) — `internal` 로 넓힌 것은 그
 * 등식을 test 가 읽기 위해서다(거동 변경 0). 둘이 갈리면 승격이 상세 축을 목록 축으로 오인해
 * 결말 없는 원문을 물러서서 올린다.
 */
internal enum class DetailAxis(
    val endpoint: SourceEndpoint,
) {
    RESERVE_PRICE(SourceEndpoint.RESERVE_PRICE_DETAIL),
    OPENING_COMPLETE(SourceEndpoint.OPENING_COMPLETE),
    BASE_AMOUNT(SourceEndpoint.BASE_AMOUNT_DETAIL),
    BID_PRICE_FORMULA_A(SourceEndpoint.BID_PRICE_FORMULA_A),
}

private fun DetailAxis.fetch(
    port: OpeningResultSourcePort,
    evidence: DetailFetchDecision.Fetch,
): SourceBatch<RawNoticeObservation> =
    when (this) {
        DetailAxis.RESERVE_PRICE -> port.fetchReservePrices(evidence)
        DetailAxis.OPENING_COMPLETE -> port.fetchOpeningCompleteResults(evidence)
        DetailAxis.BASE_AMOUNT -> port.fetchBaseAmount(evidence)
        DetailAxis.BID_PRICE_FORMULA_A -> port.fetchBidPriceFormulaA(evidence)
    }

/**
 * 개찰결과 수집 갈래(D-6G-1·11) — 세 걸음이다.
 *
 * ① **표본틀**: 개찰결과 목록을 **공고일 축**으로 걷는다(`inqryDiv` 가 그 군에서 `2` 다). 공고일로 걷기
 * 때문에 슬롯의 조회일이 곧 그 행의 공고일이고, 층(업무 × 공고 주)이 응답 필드 없이 선다 — 개찰결과 목록
 * 응답에는 공고일 항목이 없어서, 개찰일 축으로 걸으면 층을 세울 수가 없다.
 *
 * ② **표본 선택**: [StratifiedSampler]. 결과를 보기 전에, 결과와 무관한 값으로(우회 ⑦).
 *
 * ③ **표본 공고마다 상세**: 예비가격 상세 · 개찰완료(참가자 전 행) · 공사면 A값.
 *
 * **멈추는 갈래는 둘**이다. 호출 예산([CallBudgetLedger])은 승인 범위를 다 쓴 것이고, **원천의 거절**은
 * 쿼터([TruncationCause.QuotaExhausted])이거나 차단([TruncationCause.AccessBlocked])이다 — 뒤 둘은 더
 * 불러도 거절만 쌓인다. 그 밖의 절단은 그 슬롯·그 공고만 접고 이어 간다 — 한 공고의 상세가 실패했다고
 * 표본 전체를 버리면 표본이 비뚤어진다.
 *
 * canonical 승격을 하지 않는다 — 원문만 적재한다(D-6G-1 「새 표·마이그레이션 없음」). 투찰자 행은
 * raw 관측까지만 온다(D-6G-10).
 */
class CollectOpeningResultsUseCase(
    private val rawObservations: RawObservationStore,
    private val runs: CollectionRunStore,
    sampler: StratifiedSampler,
    policyFor: (CollectionReferenceDate) -> KonepsCollectionPolicyData,
    private val gates: DetailFetchGates,
    private val collectedAxes: CollectedAxisStore,
    sampleList: SampleListLedger,
    private val attempts: AttemptLedger,
    private val clock: Clock,
    /**
     * 상세 전 제도 거르기(M16/16A1 D-16A1-1) — **기본은 [AwardMethodLookup.Disabled] 가 아니다**:
     * 기본값을 두지 않아 배선이 둘 중 하나를 고르게 한다. 꺼짐을 고른 실행은 포트를 부르지 않고 어느
     * 공고도 거르지 않으므로 거동이 지금과 같다(그 「같음」을 E2E 가 계수로 잰다).
     */
    private val awardMethods: AwardMethodLookup,
) {
    private val framer = OpeningSampleFramer(rawObservations, runs, policyFor, clock)
    private val samples = SampleResolution(sampler, sampleList)
    private val interruptedRounds = InterruptedRoundCloser(attempts) { clock.now() }

    /**
     * ①② 만 — 상세를 부르지 않는다. **표본을 확정하지도 않는다**: 시험 삼아 돌린 계획이 표본을
     * 못 박으면 그 뒤의 수집이 계획의 창에 묶인다. 이미 확정돼 있으면 그것을 보여준다.
     */
    fun plan(
        range: CollectionRange,
        sources: List<OpeningCollectionSource>,
    ): OpeningCollectionPlan {
        val framing = framer.frame(range, sources)
        return OpeningCollectionPlan(framing.candidates.size, samples.preview(framing.candidates), framing.halt)
    }

    /**
     * **다시 뽑지 않는다**(D-6G-39) — 첫 실행이 확정한 표본이 이후 모든 실행의 기준이다. 늦게 개찰된
     * 공고가 창에 들어와도 표본은 그대로이고, 확정 표본인데 이번 표본틀에서 보이지 않은 공고는 부르지
     * 않고 [OpeningCollectionReport.sampleUnseen] 로 센다.
     */
    fun collect(
        range: CollectionRange,
        sources: List<OpeningCollectionSource>,
    ): OpeningCollectionReport {
        val startedAt = clock.now()
        val framing = framer.frame(range, sources)
        if (framing.halt != null) {
            return OpeningCollectionReport(
                framing.candidates.size,
                EMPTY_SAMPLE,
                detailCalls = 0,
                sampleUnseen = 0,
                halted = framing.halt,
                skipped = NO_SKIPS,
                prefilter = awardMethods.state,
            )
        }
        val framed = samples.resolve(framing, scopeOf(range, sources))
        val skips = DetailSkipTally()
        val report = fanOut(framing, framed.sample, framed.unseen, skips)
        // 건너뜀도 회계에 **남는다**(M6/G1-C03) — 남기지 않으면 「수집이 줄었는데 오류는 0」이 되어
        // 조용한 결측과 구별되지 않는다(멈춘 실행도 그때까지의 건너뜀을 싣는다).
        skips.recordInto(runs, CollectionReferenceDate(executionDay()), startedAt, clock.now())
        return report
    }

    /** 이번 설정이 말하는 표본틀의 범위 — 확정 파일이 싣고, 이후 실행이 대조한다(D-6G-50). */
    private fun scopeOf(
        range: CollectionRange,
        sources: List<OpeningCollectionSource>,
    ): SampleScope = SampleScope(range.from, range.to, sources.map { it.division }.toSet())

    /** ③ 표본 공고마다 상세 — 멈추면 아직 손대지 않은 표본 수를 사유에 싣는다. */
    private fun fanOut(
        framing: Framing,
        sample: SampleOutcome,
        sampleUnseen: Int,
        skips: DetailSkipTally,
    ): OpeningCollectionReport {
        val byKey = framing.candidates.associateBy { it.candidate.key }
        val ids = sample.selected.map { byKey.getValue(it).id }
        val resumption = resumptionOf(ids)
        // **표본 전체를 한 번 묻는다** — 공고마다 묻으면 왕복이 표본 크기만큼 늘고, 묻는 값은 공고
        // 시점의 것이라 한 실행 안에서 변하지 않는다. 꺼진 실행은 이 줄에서 아무것도 부르지 않는다.
        val institutional = awardMethods.resolve(ids)
        var detailCalls = 0
        for ((index, key) in sample.selected.withIndex()) {
            val picked = byKey.getValue(key)
            when (val step = fetchDetails(picked, resumption, skips, institutional)) {
                is DetailStep.Done -> {
                    detailCalls += step.calls
                }

                is DetailStep.Halted -> {
                    // 멈춘 그 공고는 반쯤 받았으면 「손대지 않은」 수에서 뺀다(D-6G-44 K6).
                    val untouched = sample.selected.size - index - if (step.halt.partialNotice) 1 else 0
                    val halt = step.halt.copy(notAttempted = untouched)
                    return OpeningCollectionReport(
                        framing.candidates.size,
                        sample,
                        detailCalls + step.calls,
                        sampleUnseen,
                        halt,
                        skips.counts(),
                        awardMethods.state,
                    )
                }
            }
        }
        return OpeningCollectionReport(
            framing.candidates.size,
            sample,
            detailCalls,
            sampleUnseen,
            halted = null,
            skipped = skips.counts(),
            prefilter = awardMethods.state,
        )
    }

    /**
     * 한 공고의 상세 축 전부 — **끝나지 않은 축은 다음 실행이 받는다**(D-6G-29 ④ 개정, D-6G-59).
     * 앞 문면은 「공고는 통째로 허가·거부」였다: 반만 받은 공고를 남기지 않으려는 것이었지만, 상한이
     * 어디서 끝나든 반쪽 공고는 생기고(마지막 공고의 마지막 축), 통째 거부는 그것을 **감추기만** 했다.
     * 지금은 반쪽을 값으로 관측하고, 총 상한으로 끝내 못 받은 공고는 `incomplete_axis` 로 제외·계수한다
     * — 비랜덤 결측을 막는 취지는 같고, 조용한 결측이 0 이 된다.
     *
     * 이미 끝난 축은 **예산에서도 빼고 부르지도 않는다**(③ 이어 돌기) — 멈췄다 다시 돌 때 같은 호출을
     * 두 번 쓰지 않는다. 남은 축이 없으면 예산을 한 번도 묻지 않는다.
     *
     * **거르는 자리는 술어 하나다**(M6/G1-C03). 앞 판은 여기서 끝난 축을 걸러내고 남은 축에만 상수를
     * 넘겼다 — 판정의 자리가 둘이라 출하 게이트가 꺼져도 아무 test 가 붉지 않았다.
     */
    private fun fetchDetails(
        picked: Candidate,
        resumption: Resumption,
        skips: DetailSkipTally,
        institutional: ResolvedAwardMethods,
    ): DetailStep {
        // 상한 판정은 **관문**이 한다(D-6G-47) — 여기서 걸음 단위로 미리 세면 셈의 출처가 둘이
        // 되고, 걸음 단위 근사(받은 페이지)와 관문의 시도 수가 갈린다. 거부는 절단 사유로 온다.
        val held = resumption.done[picked.id].orEmpty()
        return runAxes(picked, resumption, skips, held.isNotEmpty(), institutional.axisOf(picked))
    }

    private fun runAxes(
        picked: Candidate,
        resumption: Resumption,
        skips: DetailSkipTally,
        settledBefore: Boolean,
        institutionalAxis: InstitutionalAxis,
    ): DetailStep {
        var calls = 0
        var settledAny = settledBefore
        // 제도 사유는 공고 단위로 **한 번** 센다(축 단위 수는 건너뜀 회계가 따로 든다). 루프 안에서
        // 알게 된 즉시 세므로 멈춘 실행도 그 수를 싣는다.
        var countedExclusion: InstitutionalExclusion? = null
        for (axis in detailAxesFor(picked.source.division)) {
            // 네 결과를 전수 분기한다 — `else` 가 없으므로 술어에 결과가 하나 늘면 컴파일이 여기를
            // 가리킨다. 강제 캐스트는 「건너뜀이 없다」는 가정이었고, 그 가정이 게이트를 껐다.
            when (val decision = decideFetch(picked, axis, resumption, institutionalAxis)) {
                is DetailFetchDecision.Skip -> {
                    skips.record(axis.endpoint, decision.reason)?.let { exclusion ->
                        if (countedExclusion == null) {
                            countedExclusion = exclusion
                            skips.recordNotice(exclusion)
                        }
                    }
                }

                is DetailFetchDecision.Fetch -> {
                    val batch = axis.fetch(picked.source.port, decision)
                    calls++
                    batch.items.forEach(rawObservations::append)
                    // **적재 뒤에** 축의 결말을 적는다(D-6G-58 ⓑ). 적재 전에 적으면 적재가 실패하거나 그
                    // 사이에 죽었을 때 다음 실행이 그 축을 「완료」로 읽고 영영 다시 부르지 않는다.
                    val outcome = attemptOutcomeOf(batch.accounting)
                    // 걷기의 이름은 **언제나** 적는다(D-6G2d-4). 항목이 0 이었다는 것은 결말 어휘가 말한다 —
                    // 걷기 부재로 말하면 「걷기를 모르는 옛 줄」과 같은 값이 되어 판독이 그 차이를 잃는다.
                    attempts.append(axisConclusion(picked, axis, outcome, clock.now(), batch.observedAt))
                    recordDetailRun(batch, axis)
                    if (outcome.isSettled) settledAny = true
                    haltOf(batch.accounting.truncationCause, settledAny)?.let {
                        return DetailStep.Halted(it, calls)
                    }
                }
            }
        }
        return DetailStep.Done(calls)
    }

    /** 상세 호출도 회계 원장에 남긴다 — 그래야 다음 실행의 예산 seed 가 이 호출들을 본다(D-6G-29 ①). */
    private fun recordDetailRun(
        batch: SourceBatch<RawNoticeObservation>,
        axis: DetailAxis,
    ) {
        val now = clock.now()
        runs.record(
            batch.accounting,
            CollectionRunMeta(CollectionReferenceDate(executionDay()), axis.endpoint, now, now),
        )
    }

    /**
     * 이어 돌기의 입력(D-6G-58) — (공고, 축)에 원장 줄이 하나라도 있으면 **원장이 이긴다.** 원문 행의
     * 존재는 **원장 이전** 실행의 흔적에만 쓴다: 잘린 걷기도 행을 남기므로 「행이 있다 = 다 받았다」가
     * 아니고, 그렇게 읽으면 그 축은 영영 다시 불리지 않아 결측이 조용해진다.
     */
    private fun resumptionOf(ids: List<NoticeId>): Resumption {
        val out = mutableMapOf<NoticeId, MutableSet<DetailAxis>>()
        DetailAxis.entries.forEach { axis ->
            collectedAxes.alreadyCollected(axis.endpoint, ids).forEach { id ->
                out.getOrPut(id) { mutableSetOf() }.add(axis)
            }
        }
        // **앞 라운드를 먼저 닫는다**(D-6G2d-42) — 그 뒤에 이어 돌기를 물어야 상한이 크래시 라운드를
        // 센다. 순서가 뒤집히면 이번 실행이 그 축을 다시 부르고 상한은 여전히 0 이다.
        interruptedRounds.close()
        // 실행마다 읽는다 — 한 프로세스가 두 번 돌면 앞 실행의 시도도 보여야 한다. 두 물음
        // (끝났는가 · 마지막으로 건드린 때)이 **같은 판독**을 쓴다.
        val history = attempts.read()
        val resumptions = history.axisResumptions(axisRetryLimit())
        ids.forEach { id ->
            val known = resumptions[keyOf(id).value].orEmpty()
            DetailAxis.entries.forEach { axis ->
                when (known[axis.endpoint]) {
                    true -> out.getOrPut(id) { mutableSetOf() }.add(axis)

                    // 원장 시대인데 끝나지 않았다 — 원문이 있어도 다시 부른다(D-6G2d-8 ⓑ).
                    false -> out[id]?.remove(axis)

                    // 그 축에 원장 줄이 하나도 없다 — 원장 이전 원문의 존재로 판정한다(D-6G-58).
                    null -> Unit
                }
            }
        }
        return Resumption(out, lastCheckedOf(ids, history.axisLastObservedAt()))
    }

    /**
     * 조회 가치 술어를 거친 결정(M6/G1-C03) — **관측값을 넘긴다.** 앞 판은 세 인자를 상수로 넘기고
     * 결과를 강제 캐스트해, 술어는 옳은데 출하 경로에서 게이트가 발화하지 않았다. 기준 시각은 후보가
     * **선언째** 나른다([detailFetchDecision]) — 여기에는 그것을 바꿔 넣을 인자가 없다.
     */
    private fun decideFetch(
        picked: Candidate,
        axis: DetailAxis,
        resumption: Resumption,
        institutionalAxis: InstitutionalAxis,
    ): DetailFetchDecision =
        picked.detailFetchDecision(
            alreadyHeld = axis in resumption.done[picked.id].orEmpty(),
            lastCheckedAt = resumption.lastChecked[picked.id]?.get(axis),
            now = clock.now(),
            gates = gates,
            institutionalAxis = institutionalAxis,
        )

    /**
     * 예산이 세는 「날」은 **실행 날짜**이지 조회 대상 공고일이 아니다. 조회일을 쓰면 공고일 슬롯을 넘길
     * 때마다 일 회계가 0 으로 되돌아가 일 상한이 아무것도 막지 못한다(test 가 잡은 자리).
     */
    private fun executionDay(): LocalDate = LocalDate.ofInstant(clock.now(), COLLECTION_BUDGET_ZONE)

    /**
     * 재호출 상한은 **정책 값**이다(D-6G2d-8 ⓒ) — 리터럴로 박으면 판을 바꿀 자리가 코드가 된다.
     * 조회 가치 술어의 값들과 같은 자리에서 온다([DetailFetchGates]) — `KonepsCollectionPolicyData`
     * 는 이 패키지에서 통과 전용이라 멤버를 읽을 수 없고, 그 금지는 옳다(구조 게이트).
     */
    private fun axisRetryLimit(): Int = gates.axisRetryLimit
}

/** 이어 돌기의 두 답(M6/G1-C03) — 끝난 축과, 그 축을 마지막으로 건드린 때. 한 판독에서 함께 나온다. */
private class Resumption(
    val done: Map<NoticeId, Set<DetailAxis>>,
    val lastChecked: Map<NoticeId, Map<DetailAxis, Instant>>,
)

/**
 * 원장의 (공고 키, 끝점) 표를 이번 표본의 (공고, 축) 표로 옮긴다 — 키를 짓는 자리는 그대로 하나다.
 * 끊긴 라운드를 닫는 줄은 원장 판독이 이미 뺐다(`INTERRUPTED_ROUND`) — 그 줄의 시각은 관측이 아니다.
 */
private fun lastCheckedOf(
    ids: List<NoticeId>,
    byKeyAndEndpoint: Map<String, Map<SourceEndpoint, Instant>>,
): Map<NoticeId, Map<DetailAxis, Instant>> =
    ids
        .associateWith { id ->
            val byEndpoint = byKeyAndEndpoint[keyOf(id).value].orEmpty()
            DetailAxis.entries
                .mapNotNull { axis -> byEndpoint[axis.endpoint]?.let { axis to it } }
                .toMap()
        }.filterValues { it.isNotEmpty() }

/** 아무것도 건너뛰지 않은 실행의 값 — 표본틀에서 멈춘 실행은 술어를 한 번도 부르지 않는다. */
private val NO_SKIPS = DetailSkipCounts(ageGate = 0, recheckGate = 0, institutionalAxes = 0)

/**
 * 멈춤의 관측(D-6G-59) — `partialNotice` 는 추측이 아니라 **본 것**이다: 이 공고의 축 중 하나라도
 * 끝났는가. 멈춘 축 자신은 끝나지 않았으므로 남은 축은 언제나 하나 이상이고, 앞 실행이 끝낸 축도
 * 「하나라도 끝났다」에 든다. 예산 거부와 쿼터 거절이 같은 물음에 같은 답을 쓴다.
 */
private fun haltOf(
    cause: TruncationCause?,
    settledAny: Boolean,
): OpeningCollectionHalt? =
    when (val directive = cause.openingDirective()) {
        is OpeningWalkDirective.HaltBudget -> {
            OpeningCollectionHalt(directive.limit, null, notAttempted = 0, partialNotice = settledAny)
        }

        // 쿼터와 차단이 같은 갈래다 — 둘 다 **원천의 거절**이고 더 부르면 거절만 쌓인다. 회계에
        // 실리는 사유는 각자 자기 값이라 「다 썼다」와 「차단당했다」가 섞이지 않는다.
        is OpeningWalkDirective.HaltSource -> {
            OpeningCollectionHalt(null, directive.cause, notAttempted = 0, partialNotice = settledAny)
        }

        OpeningWalkDirective.Continue -> {
            null
        }
    }

/** 축의 결말 한 줄 — 이어 돌기가 보는 유일한 줄이다(D-6G-58). */
private fun axisConclusion(
    picked: Candidate,
    axis: DetailAxis,
    outcome: AttemptOutcome,
    at: Instant,
    walk: Instant,
): CollectionAttempt =
    CollectionAttempt(
        noticeKey = NoticeKeyHash.of(picked.id.number.value, picked.id.round.value).value,
        axis = axis.endpoint,
        outcome = outcome,
        at = at,
        kind = AttemptKind.AXIS,
        walk = walk,
    )

private sealed interface DetailStep {
    data class Done(
        val calls: Int,
    ) : DetailStep

    data class Halted(
        val halt: OpeningCollectionHalt,
        val calls: Int,
    ) : DetailStep
}

private val EMPTY_SAMPLE = SampleOutcome(emptyList(), emptyMap())
