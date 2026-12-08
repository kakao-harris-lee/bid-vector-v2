package bidvector.workflow.collection

import bidvector.procurement.PersistOutcome
import bidvector.procurement.RejectionReason
import bidvector.procurement.StatusObservationOutcome
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * **공고 목록 수집의 저장 계수**(M18/18C) — 한 조회일의 슬롯 하나가 무엇을 세는가. `CollectNoticesUseCase`
 * 의 걷기·절단·회계 축은 형제 클래스(`CollectNoticesUseCaseTest`)가 재고, 이 클래스는 **계수**만 잰다.
 *
 * 나눈 이유는 크기다 — 18C 가 상태 축 계수를 더하며 그 파일이 **파일 500 줄 한도를 넘겼다**(실측 555).
 * 주제가 같은 둘을 함께 옮겨, 한도를 올리거나 baseline 에 넣지 않고 꼴로 닫았다.
 */
class CollectNoticesTallyTest {
    private val construction = sourceName("construction")

    @Test
    fun `저장 결과가 Inserted·Updated 면 정규화, Unchanged 는 중복, Rejected 는 중복이면서 거부 건수로도 센다`() {
        val outcomes =
            mapOf(
                "N-INSERT" to PersistOutcome.Inserted,
                "N-UPDATE" to PersistOutcome.Updated(2),
                "N-SAME" to PersistOutcome.Unchanged,
                "N-REJECT" to PersistOutcome.Rejected(RejectionReason.NON_AUTHORITATIVE_OVERWRITE),
            )
        val fixture =
            CollectionFixture(
                notices = RecordingNoticeRepository(outcomeFor = { outcomes.getValue(it.id.number.value) }),
            )
        val slot = fixture.singleSlotFor(construction, outcomes.keys)

        slot.accounting.normalized shouldBe 2
        slot.accounting.duplicate shouldBe 2
        slot.accounting.dropped shouldBe 0
        slot.writes shouldBe
            WriteTally(
                inserted = 1,
                updated = 1,
                unchanged = 1,
                rejected = 1,
                statusMoved = 0,
                unknownNoticeKind = 0,
                statusRejected = 0,
            )
    }

    /**
     * **M18/18C D-9 · D-10′** — 상태 축 처분 셋이 슬롯 계수로 올라온다. 「묻지 않았다」·「사건
     * 없음」·「이미 그 상태였다」는 세지 않고(정상 경로의 다수), 「움직였다」·「어휘 밖」·「거부」만 센다.
     * **「움직였다」는 쓰기가 섰을 때만 센다**: 저장이 거부되면 트랜잭션이 되감기므로 상태도 쓰이지
     * 않았다 — 그 표본(`N-MOVED-REJECTED`)이 그 경계를 잰다.
     */
    @Test
    fun `상태 축 처분 셋이 슬롯 계수로 올라온다 — 움직임은 쓰기가 섰을 때만 센다`() {
        val statuses =
            mapOf(
                "N-ABSENT" to StatusObservationOutcome.NOT_OBSERVED,
                "N-NO-EVENT" to StatusObservationOutcome.NO_EVENT,
                "N-ALREADY" to StatusObservationOutcome.ALREADY,
                "N-MOVED" to StatusObservationOutcome.MOVED,
                "N-MOVED-REJECTED" to StatusObservationOutcome.MOVED,
                "N-UNKNOWN-KIND" to StatusObservationOutcome.UNRECOGNIZED,
                "N-TRANSITION-REJECTED" to StatusObservationOutcome.REJECTED,
            )
        val fixture =
            CollectionFixture(
                notices =
                    RecordingNoticeRepository(
                        outcomeFor = { command ->
                            if (command.id.number.value == "N-MOVED-REJECTED") {
                                PersistOutcome.Rejected(RejectionReason.NON_AUTHORITATIVE_OVERWRITE)
                            } else {
                                PersistOutcome.Inserted
                            }
                        },
                        statusFor = { statuses.getValue(it.id.number.value) },
                    ),
            )
        val slot = fixture.singleSlotFor(construction, statuses.keys)

        slot.writes.statusMoved shouldBe 1
        slot.writes.unknownNoticeKind shouldBe 1
        slot.writes.statusRejected shouldBe 1
    }
}
