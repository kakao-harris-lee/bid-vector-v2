package bidvector.workflow.collection

import bidvector.procurement.CollectionAccounting
import bidvector.procurement.CollectionDropReason
import bidvector.procurement.NoticeFactTally
import bidvector.procurement.NoticePersistResult
import bidvector.procurement.PersistOutcome
import bidvector.procurement.StatusObservationOutcome

/**
 * 공고 목록 갈래 슬롯 하나의 누적 계수 — 소스 회계는 [SourceAccountingTally] 가 지고, 이 타입은
 * **canonical 저장 결과**를 얹어 `normalized`·`duplicate`·`dropped` 를 다시 정의한다. 등식은
 * [CollectionAccounting] 생성자가 다시 검사한다.
 */
internal class SlotTally {
    private val source = SourceAccountingTally()
    private var canonicalDropped = 0
    private var inserted = 0
    private var updated = 0
    private var unchanged = 0
    private var rejected = 0
    private var noticeKindCarried = 0
    private var statusMoved = 0
    private var unknownNoticeKind = 0
    private var statusRejected = 0
    private var factTally = NoticeFactTally(0, 0)

    /** 배치 하나의 소스 회계를 더한다 — 절단 원인은 **마지막** 배치의 것이 슬롯의 최종 상태다. */
    fun absorb(source: CollectionAccounting) {
        this.source.absorb(source)
    }

    fun canonicalizationDropped(reason: CollectionDropReason) {
        canonicalDropped++
        source.addDrop(reason, 1)
    }

    /**
     * 공고 사실의 두 계수를 더한다(M18/18D D-16) — **정규화가 낸 수**다. 저장 처분과 따로 받는 이유:
     * ⓐ 는 「상류가 보낸 값이 경계를 못 지났다」이고 ⓑ 는 「상류가 그 키를 실었다」라, 둘 다 저장이
     * 서는지와 무관한 **상류 품질의 사실**이다(저장이 거부돼도 상류는 그 값을 보냈다).
     */
    fun noticeFacts(tally: NoticeFactTally) {
        factTally += tally
    }

    fun wrote(result: NoticePersistResult) {
        when (result.write) {
            PersistOutcome.Inserted -> inserted++
            is PersistOutcome.Updated -> updated++
            PersistOutcome.Unchanged -> unchanged++
            is PersistOutcome.Rejected -> rejected++
        }
        countStatus(result)
    }

    /**
     * 상태 축 처분을 센다(M18/18C D-9 · D-10′). **「움직였다」는 쓰기가 섰을 때만 센다** — 저장이
     * 거부되면 트랜잭션이 되감기므로 상태도 쓰이지 않았다(그 행은 [rejected] 가 이미 센다).
     * 「사건 없음」·「이미 그 상태였다」는 세지 않는다 — 정상 경로의 다수이고, 세면 마침 줄이 모집단을
     * 되읊는다. **「묻지 않았다」는 세는 대신 뒤집어 센다**(D-20): 종류를 싣고 있던 행 수를 올려,
     * 상류가 그 키를 통째로 빼는 회귀가 0 으로 드러나게 한다. 어느 처분이 「싣고 있었다」인가는
     * [StatusObservationOutcome.carriedNoticeKind] 가 소진 `when` 으로 정한다.
     */
    private fun countStatus(result: NoticePersistResult) {
        if (result.status.carriedNoticeKind) noticeKindCarried++
        when (result.status) {
            StatusObservationOutcome.NOT_OBSERVED,
            StatusObservationOutcome.NO_EVENT,
            StatusObservationOutcome.ALREADY,
            -> Unit

            StatusObservationOutcome.MOVED -> if (result.write !is PersistOutcome.Rejected) statusMoved++

            StatusObservationOutcome.UNRECOGNIZED -> unknownNoticeKind++

            StatusObservationOutcome.REJECTED -> statusRejected++
        }
    }

    fun writes(): WriteTally =
        WriteTally(
            inserted,
            updated,
            unchanged,
            rejected,
            noticeKindCarried,
            statusMoved,
            unknownNoticeKind,
            statusRejected,
            factTally.rejectedValues,
            factTally.carriedDetailUrls,
        )

    fun toAccounting(): CollectionAccounting =
        source.toAccounting(
            normalized = inserted + updated,
            duplicate = source.duplicate + unchanged + rejected,
            dropped = source.dropped + canonicalDropped,
        )
}
