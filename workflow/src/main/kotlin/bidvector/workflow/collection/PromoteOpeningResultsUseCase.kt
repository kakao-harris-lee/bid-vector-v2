package bidvector.workflow.collection

import bidvector.procurement.AttemptLedger
import bidvector.procurement.CollectionReferenceDate
import bidvector.procurement.KonepsCollectionPolicyData
import bidvector.procurement.OpeningPromotionOutcome
import bidvector.procurement.OpeningRawAxisRead
import bidvector.procurement.OpeningRawAxisSource
import bidvector.procurement.OpeningResultRepository
import bidvector.procurement.PersistOutcome
import bidvector.procurement.promoteOpeningResult
import bidvector.procurement.promotionIsNew
import bidvector.workflow.retention.RetentionPolicyData
import bidvector.workflow.strategy.Clock

/**
 * 승격 한 실행의 계수 — **닫힌 항등식**이다: 읽은 공고 묶음 하나하나가 승격됐거나, 되지 못한 사유로
 * 계수된다. 어느 쪽도 아닌 묶음은 없다. 행 단위 제외(키 없음·마스킹·보존 창)는 묶음이 되기 전에
 * 걸러진 것이라 **항등식 밖**이다.
 */
data class OpeningPromotionReport(
    val groupsRead: Int,
    val promoted: Int,
    /** 저장된 관측이 이미 이 승격만큼 새롭다 — 쓰지 않았다(멱등). */
    val skippedUnchanged: Int,
    /**
     * 확정 표본 밖의 공고 — 승격하지 않는다(D-7C5P-6).
     *
     * **M16/16A 계약 갱신 ① 로 뜻이 바뀌었다.** 읽기 port 가 확정 표본으로 한정되므로 출하 경로에서
     * 이 값은 **언제나 0** 이다. 칸을 지우지 않는 이유는 그 0 이 공허하지 않기 때문이다 — 0 이 아니면
     * **port 가 한정 밖을 읽었다**는 뜻이고, 그것이 그 인자를 공개 표면으로 내준 대가의 측정이다.
     * 운영자가 읽는 법: 이 값이 0 이 아닌 run 은 어댑터의 한정이 깨진 run 이다.
     */
    val outsideSample: Int,
    /** 쓸 걷기가 있는 축이 하나도 없다. */
    val noUsableAxis: Int,
    /** 저장 가드가 거부했다 — 조용히 삼키지 않는다. */
    val rejected: Int,
    val unkeyedRows: Int,
    val maskedRows: Int,
    val expiredRows: Int,
) {
    init {
        val accounted = promoted + skippedUnchanged + outsideSample + noUsableAxis + rejected
        require(groupsRead == accounted) {
            "읽은 묶음 수와 사유별 계수의 합이 같아야 한다: groupsRead=$groupsRead accounted=$accounted"
        }
    }
}

/** 한 실행의 결말 — 표본이 없는 것은 오류가 아니라 값이다(수집이 먼저다). */
sealed interface OpeningPromotionRun {
    data class Completed(
        val report: OpeningPromotionReport,
    ) : OpeningPromotionRun

    /** 확정 표본 목록이 없다 — 승격 범위를 알 수 없으므로 아무것도 쓰지 않는다. */
    data object SampleNotConfirmed : OpeningPromotionRun
}

/**
 * 이미 적재된 개찰 축 원문을 canonical `opening_result` 로 승격한다(M7/7C⑤-0).
 *
 * **수집 경로를 건드리지 않는다.** 외부 호출 0 · 원문 쓰기 0 · 시도 원장 쓰기 0 — 원장은 **읽기만**
 * 하고, 그 읽기는 어느 걷기의 행을 쓸지 정하기 위해서다(D-6G-68).
 *
 * 범위는 **확정 표본**이다(D-7C5P-6 · D-6G-39) — 실행 상태 디렉터리의 확정 표본 목록(`sample-list.tsv`
 * 가 담고 [SampleListLedger.confirmed] 가 내는 집합)에 든 공고만 승격한다. 「DB 의 개찰 원문 전부」로
 * 넓히지 않는다: 그러면 표본 밖 공고가 canonical 에 들어오고 그 집합을 말하는 문서가 없다.
 *
 * 멱등하다 — 같은 입력을 두 번 넣으면 둘째 실행은 아무것도 쓰지 않는다([promotionIsNew]).
 */
class PromoteOpeningResultsUseCase(
    private val rawAxes: OpeningRawAxisSource,
    private val results: OpeningResultRepository,
    private val attempts: AttemptLedger,
    private val sampleList: SampleListLedger,
    private val policyFor: (CollectionReferenceDate) -> KonepsCollectionPolicyData,
    /** 승격 대상 원문의 적재 시각 하한을 정한다(D-7C5P-3) — 보존 정책이 그 창의 정본이다. */
    private val retention: RetentionPolicyData,
    /** 계약 개정 해석의 기준일 — 배선이 정한다(수집 갈래가 같은 자리에서 같은 결정을 한다). */
    private val referenceDate: CollectionReferenceDate,
    private val clock: Clock,
) {
    fun promote(): OpeningPromotionRun {
        val sample = sampleList.confirmed() ?: return OpeningPromotionRun.SampleNotConfirmed
        // **한정이 질의로 내려간다**(M16/16A 계약 갱신 ①). 앞 판은 보존 창 안의 적격 행을 전부 받아
        // 아래 루프에서 걸렀고, 그래서 메모리가 표본 크기가 아니라 **표 크기**의 함수였다 — 주기 운영이
        // 그 표를 하루 약 12 만 행씩 늘린다(16A 착수 실측). 아래 대조는 그대로 **남긴다**(겹 둘).
        //
        // **해시를 짓는 자리가 여기 하나다** — port 는 집합이 아니라 술어를 받는다. 구현(JDBC 어댑터)이
        // 키 해시 타입을 이름으로 부르면 그 축의 허용 뿌리를 넘고(바이트코드 층 게이트), 그러면 정규화·
        // 해시 규칙의 사본이 어댑터나 SQL 에 생긴다. 아래 `hash` 와 **같은 식**이라는 것이 그 규율이다.
        val read =
            rawAxes.readOpeningAxes(retention.cutoffFrom(clock.now()).instant) { id ->
                NoticeKeyHash.of(id.number.value, id.round.value) in sample.keys
            }
        // 걷기 권위는 원장이다(D-6G-68) — raw 행의 존재도, 그 행의 시각도 아니다. 결말이 없는 축은
        // 상세 축이면 쓰지 않는다: 결말의 부재는 「원장 이전 원문」·「다른 실행 상태 디렉터리의 원문」·
        // 「적재와 결말 사이에서 죽은 걷기」를 가리지 못하고, 셋 다 반쪽 원문일 수 있다(D-7C5P-11).
        val conclusions = attempts.read().axisConclusions()
        val policy = policyFor(referenceDate)
        val tally = PromotionTally()
        for (group in read.groups) {
            val hash = NoticeKeyHash.of(group.noticeId.number.value, group.noticeId.round.value)
            // **둘째 겹이고, 이제 그 계수의 뜻이 바뀌었다**(M16/16A 계약 갱신 ①). 질의가 표본으로
            // 한정되므로 출하 경로에서 이 분기는 **서지 않는다** — `outsideSample` 은 「표본 밖을
            // 걸렀다」가 아니라 **「port 가 한정 밖을 읽었다」는 경보 계수**다(0 이 아니면 어댑터의
            // 한정이 깨졌다). 분기를 지우지 않는 이유: port 의 새 인자가 공개 표면이고, 그 인자를
            // 잘못 받은 구현이 표본 밖을 canonical 로 굳히는 길을 **구조로** 막는 자리가 여기다.
            if (hash !in sample.keys) {
                tally.outsideSample++
                continue
            }
            when (val outcome = promoteOpeningResult(group, conclusions[hash.value].orEmpty(), policy)) {
                OpeningPromotionOutcome.NoUsableAxis -> tally.noUsableAxis++
                is OpeningPromotionOutcome.Promotable -> store(outcome, tally)
            }
        }
        return OpeningPromotionRun.Completed(tally.reportOf(read))
    }

    private fun store(
        outcome: OpeningPromotionOutcome.Promotable,
        tally: PromotionTally,
    ) {
        if (!promotionIsNew(results.find(outcome.noticeId), outcome.result)) {
            tally.skippedUnchanged++
            return
        }
        when (results.persist(outcome.result, outcome.observationKey)) {
            PersistOutcome.Inserted, is PersistOutcome.Updated -> tally.promoted++

            // 저장이 더 늦은 관측을 이미 들고 있었다 — 읽기와 쓰기 사이에 다른 실행이 지났다.
            PersistOutcome.Unchanged -> tally.skippedUnchanged++

            is PersistOutcome.Rejected -> tally.rejected++
        }
    }
}

private class PromotionTally {
    var promoted: Int = 0
    var skippedUnchanged: Int = 0
    var outsideSample: Int = 0
    var noUsableAxis: Int = 0
    var rejected: Int = 0

    fun reportOf(read: OpeningRawAxisRead): OpeningPromotionReport =
        OpeningPromotionReport(
            groupsRead = read.groups.size,
            promoted = promoted,
            skippedUnchanged = skippedUnchanged,
            outsideSample = outsideSample,
            noUsableAxis = noUsableAxis,
            rejected = rejected,
            unkeyedRows = read.unkeyedRows,
            maskedRows = read.maskedRows,
            expiredRows = read.expiredRows,
        )
}
