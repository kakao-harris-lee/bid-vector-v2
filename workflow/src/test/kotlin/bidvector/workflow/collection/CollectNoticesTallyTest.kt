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
                noticeKindCarried = 0,
                statusMoved = 0,
                unknownNoticeKind = 0,
                statusRejected = 0,
                rejectedFactValues = 0,
                noticeDetailUrlsCarried = 0,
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

    /**
     * **M18/18C D-20** — 상류가 공고 종류 키를 응답에서 **통째로 빼면** 상태 축 계수 셋이 전부 0 으로
     * 평온해진다. 그 회귀를 증언하는 것은 「종류를 싣고 있던 행 수」뿐이므로, 같은 표본을 두 번 돌려
     * **그 수만 다르고 나머지는 같음**을 잰다(계수가 모집단을 되읊지 않는다는 것도 함께 선다 —
     * 싣고 있던 수는 모집단보다 작다).
     */
    @Test
    fun `종류를 싣고 있던 행 수를 센다 — 키가 사라지면 그 수가 준다`() {
        val numbers = listOf("N-KIND-1", "N-KIND-2", "N-NO-KIND")

        fun tallyWhen(carried: (String) -> StatusObservationOutcome): WriteTally {
            val fixture =
                CollectionFixture(
                    notices =
                        RecordingNoticeRepository(
                            outcomeFor = { PersistOutcome.Inserted },
                            statusFor = { carried(it.id.number.value) },
                        ),
                )
            return fixture.singleSlotFor(construction, numbers).writes
        }

        val withKey =
            tallyWhen { number ->
                if (number == "N-NO-KIND") {
                    StatusObservationOutcome.NOT_OBSERVED
                } else {
                    StatusObservationOutcome.NO_EVENT
                }
            }
        val keyGone = tallyWhen { StatusObservationOutcome.NOT_OBSERVED }

        withKey.noticeKindCarried shouldBe 2
        withKey.noticeKindCarried shouldBe numbers.size - 1
        keyGone.noticeKindCarried shouldBe 0
        keyGone shouldBe withKey.copy(noticeKindCarried = 0)
        StatusObservationOutcome.entries.filterNot { it.carriedNoticeKind } shouldBe
            listOf(StatusObservationOutcome.NOT_OBSERVED)
    }
}
