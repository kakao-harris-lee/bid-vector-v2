package bidvector.workflow.collection

import bidvector.procurement.BudgetLimit
import bidvector.procurement.CollectionAccounting
import bidvector.procurement.CollectionDropReason
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeTitle
import bidvector.procurement.PageCursor
import bidvector.procurement.ParseFailureKind
import bidvector.procurement.PersistOutcome
import bidvector.procurement.StatusObservationOutcome
import bidvector.procurement.RejectionReason
import bidvector.procurement.SourceEndpoint
import bidvector.procurement.TruncationCause
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalDate

/**
 * D-6F8-1 — 수집 use case 의 계약: 조회일 × 업종마다 「원문 저장 → canonicalize → 영속」을 항목별로 부르고
 * 조회일 × 업종마다 회계를 남긴다. 부분 실패는 다음 조회일로 넘어가고 쿼터 소진만 실행을 멈춘다.
 */
class CollectNoticesUseCaseTest {
    private val construction = sourceName("construction")
    private val service = sourceName("service")
    private val day1 = LocalDate.of(2026, 9, 1)
    private val day2 = LocalDate.of(2026, 9, 2)

    @Test
    fun `조회일 × 업종마다 정확히 한 번 회계를 남기고 항목마다 원문 저장과 영속을 한 번씩 부른다`() {
        val fixture = CollectionFixture()
        val a = ScriptedSource { date, _ -> batchOf(listOf(observation("A-$date-1"), observation("A-$date-2"))) }
        val b = ScriptedSource { date, _ -> batchOf(listOf(observation("B-$date-1"))) }

        val report =
            fixture.useCase.collect(
                rangeOf("2026-09-01", "2026-09-02"),
                listOf(CollectionSource(construction, a), CollectionSource(service, b)),
            )

        report.slots.map { it.slot } shouldContainExactly
            listOf(
                CollectionSlot(day1, construction),
                CollectionSlot(day1, service),
                CollectionSlot(day2, construction),
                CollectionSlot(day2, service),
            )
        fixture.runs.recorded.map { it.second.referenceDate.date } shouldContainExactly listOf(day1, day1, day2, day2)
        fixture.runs.recorded
            .map { it.second.source }
            .toSet() shouldBe setOf(SourceEndpoint.NOTICE_LIST)
        fixture.raw.appended.size shouldBe 6
        fixture.notices.persisted.size shouldBe 6
        report.halted shouldBe null
    }

    @Test
    fun `영속되는 명령은 canonicalize 의 결과 그대로다 — 공고명 슬롯까지 계약 경유로 채워진다`() {
        val fixture = CollectionFixture()
        val source = ScriptedSource { _, _ -> batchOf(listOf(observation("N-1", title = "  청사 신축 공사 "))) }

        fixture.useCase.collect(rangeOf("2026-09-01", "2026-09-01"), listOf(CollectionSource(construction, source)))

        val (command, key) = fixture.notices.persisted.single()
        command.title shouldBe NoticeTitle.of("청사 신축 공사")
        command.raw shouldBe fixture.raw.appended.single()
        key.value shouldBe "raw-1"
    }

    @Test
    fun `회계 등식 — 수신 = 정규화 + 중복 + 탈락, 사유별 합 = 탈락 — 소스 탈락과 정규화 탈락을 함께 센다`() {
        val fixture = CollectionFixture()
        val badDate = observation("BAD-DATE", extra = mapOf("bidClseDt" to "not-a-date"))
        val sourceDrop: Map<CollectionDropReason, Int> = mapOf(CollectionDropReason.CollectionMissingNoticeNumber to 1)
        val source =
            ScriptedSource { _, _ ->
                batchOf(
                    items = listOf(observation("OK-1"), observation("OK-2"), badDate),
                    accounting =
                        sourceAccounting(normalized = 3, duplicate = 2, dropped = 1, dropReasons = sourceDrop),
                )
            }

        val report =
            fixture.useCase.collect(rangeOf("2026-09-01", "2026-09-01"), listOf(CollectionSource(construction, source)))

        val accounting = report.slots.single().accounting
        accounting.received shouldBe 6
        accounting.normalized shouldBe 2
        accounting.duplicate shouldBe 2
        accounting.dropped shouldBe 2
        accounting.dropReasons shouldBe
            mapOf(
                CollectionDropReason.CollectionMissingNoticeNumber to 1,
                CollectionDropReason.CollectionParseFailure(ParseFailureKind.DATE_TIME) to 1,
            )
        accounting.received shouldBe accounting.normalized + accounting.duplicate + accounting.dropped
        accounting.dropReasons.values.sum() shouldBe accounting.dropped
        fixture.runs.recorded
            .single()
            .first shouldBe accounting
    }

    @Test
    fun `정규화에서 탈락한 항목도 원문은 먼저 저장된다 — 영속은 하지 않는다`() {
        val fixture = CollectionFixture()
        val badDate = observation("BAD-DATE", extra = mapOf("bidClseDt" to "not-a-date"))
        val source = ScriptedSource { _, _ -> batchOf(listOf(badDate)) }

        fixture.useCase.collect(rangeOf("2026-09-01", "2026-09-01"), listOf(CollectionSource(construction, source)))

        fixture.raw.appended shouldContainExactly listOf(badDate)
        fixture.notices.persisted shouldBe emptyList()
    }

    @Test
    fun `차수 형식이 어긋난 항목은 IDENTIFIER 탈락으로 세고 원문은 저장하며 다음 항목을 계속 처리한다 — 실행이 죽지 않는다`() {
        val fixture = CollectionFixture()
        val malformed =
            listOf("1", "01", "00A", " 000").mapIndexed { index, round ->
                observation("BAD-ROUND-$index", extra = mapOf("bidNtceOrd" to round))
            }
        val ok1 = observation("OK-1")
        val ok2 = observation("OK-2")
        val items = listOf(ok1) + malformed + listOf(ok2)
        val source = ScriptedSource { _, _ -> batchOf(items) }

        val report =
            fixture.useCase.collect(rangeOf("2026-09-01", "2026-09-01"), listOf(CollectionSource(construction, source)))

        val accounting = report.slots.single().accounting
        accounting.received shouldBe 6
        accounting.normalized shouldBe 2
        accounting.dropped shouldBe 4
        accounting.dropReasons shouldBe
            mapOf(CollectionDropReason.CollectionParseFailure(ParseFailureKind.IDENTIFIER) to 4)
        accounting.received shouldBe accounting.normalized + accounting.duplicate + accounting.dropped
        fixture.raw.appended shouldContainExactly items
        fixture.notices.persisted.map { it.first.id.number.value } shouldContainExactly listOf("OK-1", "OK-2")
        fixture.runs.recorded
            .single()
            .first shouldBe accounting
    }

    @Test
    fun `빈 문자열인 옵션 일시·금액 항목은 탈락이 아니라 정규화된다 — 마감 null 로 영속되고 원문도 저장된다`() {
        val fixture = CollectionFixture()
        val blankOptionals =
            observation(
                "BLANK-OPTIONAL",
                extra = mapOf("bidClseDt" to "", "opengDt" to " ", "bssamt" to "", "presmptPrce" to ""),
            )
        val badDate = observation("BAD-DATE", extra = mapOf("bidClseDt" to "not-a-date"))
        val source = ScriptedSource { _, _ -> batchOf(listOf(blankOptionals, badDate)) }

        val report =
            fixture.useCase.collect(rangeOf("2026-09-01", "2026-09-01"), listOf(CollectionSource(construction, source)))

        val accounting = report.slots.single().accounting
        accounting.normalized shouldBe 1
        accounting.dropped shouldBe 1
        accounting.dropReasons shouldBe
            mapOf(CollectionDropReason.CollectionParseFailure(ParseFailureKind.DATE_TIME) to 1)
        accounting.received shouldBe accounting.normalized + accounting.duplicate + accounting.dropped
        fixture.raw.appended shouldContainExactly listOf(blankOptionals, badDate)
        val (command, _) = fixture.notices.persisted.single()
        command.id.number.value shouldBe "BLANK-OPTIONAL"
        command.deadlineAt shouldBe null
        command.openingScheduledAt shouldBe null
        command.baseAmount shouldBe null
        command.estimatedAmount shouldBe null
    }

    /**
     * 표본 키마다 관측 하나를 내는 원천으로 한 조회일을 돌려 **슬롯 하나**를 받는다 — 두 계수 test 가
     * 같은 토막을 들고 있었고(중복 래칫이 그 짝을 세웠다) 세는 축만 다르다.
     */
    private fun CollectionFixture.singleSlotFor(numbers: Collection<String>): CollectionSlotReport {
        val source = ScriptedSource { _, _ -> batchOf(numbers.map { observation(it) }) }
        return useCase
            .collect(rangeOf("2026-09-01", "2026-09-01"), listOf(CollectionSource(construction, source)))
            .slots
            .single()
    }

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
        val slot = fixture.singleSlotFor(outcomes.keys)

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
        val slot = fixture.singleSlotFor(statuses.keys)

        slot.writes.statusMoved shouldBe 1
        slot.writes.unknownNoticeKind shouldBe 1
        slot.writes.statusRejected shouldBe 1
    }

    @Test
    fun `한 조회일이 전송 실패로 잘려도 truncated 와 원인을 싣고 다음 조회일로 넘어간다`() {
        val fixture = CollectionFixture()
        val source =
            ScriptedSource { date, _ ->
                if (date == day1) {
                    batchOf(
                        emptyList(),
                        sourceAccounting(normalized = 0, truncationCause = TruncationCause.Timeout),
                    )
                } else {
                    batchOf(listOf(observation("OK-$date")))
                }
            }

        val report =
            fixture.useCase.collect(rangeOf("2026-09-01", "2026-09-02"), listOf(CollectionSource(construction, source)))

        report.slots.map { it.accounting.truncationCause } shouldContainExactly listOf(TruncationCause.Timeout, null)
        source.calls.map { it.first } shouldContainExactly listOf(day1, day2)
        report.halted shouldBe null
        fixture.runs.recorded.size shouldBe 2
    }

    @Test
    fun `쿼터 소진은 실행을 멈춘다 — 그 뒤 소스 호출은 0 이고 멈춘 자리와 남은 슬롯이 결과에 실린다`() {
        val fixture = CollectionFixture()
        val quotaBatch =
            batchOf(
                emptyList(),
                sourceAccounting(normalized = 0, truncationCause = TruncationCause.QuotaExhausted, quotaExceeded = 4),
            )
        val a = ScriptedSource { date, _ -> if (date == day1) quotaBatch else batchOf(listOf(observation("A-$date"))) }
        val b = ScriptedSource { date, _ -> batchOf(listOf(observation("B-$date"))) }

        val report =
            fixture.useCase.collect(
                rangeOf("2026-09-01", "2026-09-02"),
                listOf(CollectionSource(construction, a), CollectionSource(service, b)),
            )

        a.calls.size shouldBe 1
        b.calls.size shouldBe 0
        report.slots.map { it.slot } shouldContainExactly listOf(CollectionSlot(day1, construction))
        report.slots
            .single()
            .accounting.quotaExceeded shouldBe 4
        fixture.runs.recorded.size shouldBe 1
        report.halted shouldBe
            CollectionHalt(
                cause = TruncationCause.QuotaExhausted,
                at = CollectionSlot(day1, construction),
                notAttempted =
                    listOf(
                        CollectionSlot(day1, service),
                        CollectionSlot(day2, construction),
                        CollectionSlot(day2, service),
                    ),
            )
    }

    @Test
    fun `쿼터가 아닌 모든 절단 원인은 실행을 멈추지 않는다 — 원인마다 다음 슬롯을 부른다`() {
        // 원인 목록은 sealed 계층에서 도출한다(손으로 적지 않는다) — 새 원인이 생기면 이 test 가 그 원인도 잰다.
        val allCauses =
            requireNotNull(TruncationCause::class.java.permittedSubclasses) { "TruncationCause 는 sealed 여야 한다" }
                .map { subclass ->
                    // 값을 싣는 사유(`BudgetExhausted`)는 `INSTANCE` 가 없다 — 한 인스턴스를 짓는다.
                    runCatching { subclass.getField("INSTANCE").get(null) as TruncationCause }
                        .getOrElse { TruncationCause.BudgetExhausted(BudgetLimit.TOTAL) }
                }
        // 쿼터·상한·차단은 실행을 멈추고 MaxPages 는 같은 슬롯을 이어 간다 — 넷을 뺀 나머지를 잰다.
        // 차단이 멈추는 쪽인 근거는 아래 전용 test 가 든다(OPS-09 — 자격의 사실이라 다음 슬롯도 같은 답이다).
        val nonHalting =
            allCauses.filterNot {
                it == TruncationCause.QuotaExhausted || it == TruncationCause.MaxPages ||
                    it == TruncationCause.AccessBlocked || it is TruncationCause.BudgetExhausted
            }
        val nonQuota = nonHalting
        nonQuota.size shouldBe allCauses.size - 4
        nonQuota.forEach { cause ->
            val source =
                ScriptedSource { _, _ ->
                    batchOf(emptyList(), sourceAccounting(normalized = 0, truncationCause = cause))
                }

            val report =
                CollectionFixture().useCase.collect(
                    rangeOf("2026-09-01", "2026-09-02"),
                    listOf(CollectionSource(construction, source)),
                )

            source.calls.size shouldBe 2
            report.halted shouldBe null
        }
    }

    /**
     * OPS-09 — **차단은 실행을 멈춘다.** 401·403 은 그 슬롯의 사실이 아니라 자격의 사실이라
     * 다음 슬롯도 같은 답을 받는다. 넘어가면 남은 슬롯마다 거절될 호출을 한 번씩 더 내고
     * 승인 상한만 태운다(쿼터가 멈추는 것과 같은 근거, D-6G-47).
     */
    @Test
    fun `차단은 실행을 멈춘다 — 남은 슬롯에 호출을 내지 않는다`() {
        val fixture = CollectionFixture()
        val blocked =
            batchOf(emptyList(), sourceAccounting(normalized = 0, truncationCause = TruncationCause.AccessBlocked))
        val a = ScriptedSource { _, _ -> blocked }
        val b = ScriptedSource { date, _ -> batchOf(listOf(observation("B-$date"))) }

        val report =
            fixture.useCase.collect(
                rangeOf("2026-09-01", "2026-09-02"),
                listOf(CollectionSource(construction, a), CollectionSource(service, b)),
            )

        a.calls.size shouldBe 1
        b.calls.size shouldBe 0
        report.halted?.cause shouldBe TruncationCause.AccessBlocked
        report.halted?.at shouldBe CollectionSlot(day1, construction)
    }

    @Test
    fun `페이지 상한으로 잘렸으면 같은 조회일을 커서로 이어 읽고 회계를 합산한다`() {
        val fixture = CollectionFixture()
        val source =
            ScriptedSource { _, cursor ->
                if (cursor == null) {
                    batchOf(
                        listOf(observation("P1-1"), observation("P1-2")),
                        sourceAccounting(normalized = 2, pagesFetched = 50, truncationCause = TruncationCause.MaxPages),
                        next = PageCursor("51"),
                    )
                } else {
                    batchOf(listOf(observation("P2-1")), sourceAccounting(normalized = 1, pagesFetched = 3))
                }
            }

        val report =
            fixture.useCase.collect(rangeOf("2026-09-01", "2026-09-01"), listOf(CollectionSource(construction, source)))

        source.calls.map { it.second } shouldContainExactly listOf(null, PageCursor("51"))
        val accounting = report.slots.single().accounting
        accounting.received shouldBe 3
        accounting.normalized shouldBe 3
        accounting.pagesFetched shouldBe 53
        accounting.truncated shouldBe false
        fixture.runs.recorded.size shouldBe 1
    }

    /**
     * **원천이 한 번 말한 총수는 뒤 배치가 지우지 못한다**([widerTotalOf] · OPEN-M9-NOTICE-LIST-RESUME-TOTAL).
     * 어댑터는 배치마다 새 누산기라 재개 첫 쪽이 총수를 말하지 않으면 **0** 을 낸다 — 그 0 이 앞 총수를
     * 덮으면 회계 행이 「받은 수 ≥ 총수」가 되어 덜 받은 슬롯이 다 받은 것으로 적히고 운영 판독
     * (`received < source_total`)이 무너진다. 최댓값이지 **「첫 값 고정」이 아니라서** 뒤 배치가 더 큰
     * 총수를 말하면 그 값이 남는다. 「없음」의 꼴은 **둘**이고 둘 다 잰다 — 누산기가 내는 **0** 과 총수
     * 칸을 아예 비운 **null**. 뒤엣것은 누산기의 `?:` 가 지키던 자리인데 이 use case 가 그 결과를
     * 덮어쓰므로 이제 [widerTotalOf] 의 `batch == null` 갈래에만 남았다(v r1 V-1).
     */
    @Test
    fun `쪽 상한 재개는 배치마다 말한 총수의 최댓값을 남긴다 — 「없음」이 앞 총수를 지우지 않고 더 큰 총수는 이긴다`() {
        val oneDay = rangeOf("2026-09-01", "2026-09-01")
        val resumePage = listOf(observation("W3")) // 재개 배치도 항목을 나른다 — 총수만 달리 말한다.

        fun resumedWith(secondTotal: Int?): Pair<CollectionAccounting, CollectionAccounting> {
            val source =
                ScriptedSource { _, cursor ->
                    if (cursor == null) {
                        batchOf(
                            listOf(observation("W1"), observation("W2")),
                            claimedTotalAccounting(
                                received = 2,
                                sourceTotal = 7,
                                truncationCause = TruncationCause.MaxPages,
                            ),
                            next = PageCursor("51"),
                        )
                    } else {
                        batchOf(resumePage, claimedTotalAccounting(received = 1, sourceTotal = secondTotal))
                    }
                }
            val fixture = CollectionFixture()
            val report = fixture.useCase.collect(oneDay, listOf(CollectionSource(construction, source)))
            val (recorded, _) = fixture.runs.recorded.single()
            return recorded to report.slots.single().accounting
        }

        val (erased, erasedReported) = resumedWith(secondTotal = 0)

        erased.sourceTotal shouldBe 7
        // 그 행이 「덜 받았다」로 읽혀야 한다 — 총수가 0 으로 덮이면 이 비교가 뒤집힌다.
        erased.received shouldBe 3
        // 수집 줄이 나르는 값도 같은 행이어야 한다 — 보고가 누산기 값을 그대로 쓰면 둘이 갈린다(v r1 V-2).
        erasedReported.sourceTotal shouldBe 7
        // 총수 칸을 아예 비운 재개 배치(null) — 0 과 다른 꼴이고 같은 보호를 받아야 한다(v r1 V-1).
        resumedWith(secondTotal = null).first.sourceTotal shouldBe 7
        resumedWith(secondTotal = 9).first.sourceTotal shouldBe 9
    }

    @Test
    fun `이어 읽기가 진전이 없으면(같은 커서·커서 없음) 멈추고 절단으로 기록한다 — 무한 호출 방지`() {
        val sameCursor =
            ScriptedSource { _, _ ->
                batchOf(
                    listOf(observation("LOOP")),
                    sourceAccounting(normalized = 1, truncationCause = TruncationCause.MaxPages),
                    next = PageCursor("2"),
                )
            }
        val noCursor =
            ScriptedSource { _, _ ->
                batchOf(emptyList(), sourceAccounting(normalized = 0, truncationCause = TruncationCause.MaxPages))
            }

        val stalled =
            CollectionFixture().useCase.collect(
                rangeOf("2026-09-01", "2026-09-01"),
                listOf(CollectionSource(construction, sameCursor)),
            )
        val cursorless =
            CollectionFixture().useCase.collect(
                rangeOf("2026-09-01", "2026-09-01"),
                listOf(CollectionSource(construction, noCursor)),
            )

        sameCursor.calls.size shouldBe 2
        stalled.slots
            .single()
            .accounting.truncationCause shouldBe TruncationCause.MaxPages
        noCursor.calls.size shouldBe 1
        cursorless.slots
            .single()
            .accounting.truncated shouldBe true
    }

    @Test
    fun `저장소 장애는 삼키지 않고 전파한다 — 앞서 끝난 슬롯의 회계는 이미 남아 있다`() {
        val fixture =
            CollectionFixture(
                notices =
                    RecordingNoticeRepository(throwOn = {
                        it.id.number.value
                            .startsWith("BOOM")
                    }),
            )
        val source =
            ScriptedSource { date, _ ->
                batchOf(listOf(observation(if (date == day1) "OK-1" else "BOOM-1")))
            }

        shouldThrow<IllegalStateException> {
            fixture.useCase.collect(rangeOf("2026-09-01", "2026-09-02"), listOf(CollectionSource(construction, source)))
        }

        fixture.runs.recorded.map { it.second.referenceDate.date } shouldContainExactly listOf(day1)
    }

    @Test
    fun `슬롯이 끝날 때마다 진행 콜백이 순서대로 불린다`() {
        val fixture = CollectionFixture()
        val source = ScriptedSource { date, _ -> batchOf(listOf(observation("P-$date"))) }
        val seen = mutableListOf<CollectionSlot>()

        val report =
            fixture.useCase.collect(
                rangeOf("2026-09-01", "2026-09-02"),
                listOf(CollectionSource(construction, source)),
            ) { seen += it.slot }

        seen shouldContainExactly report.slots.map { it.slot }
    }

    @Test
    fun `같은 업종 이름을 둘 이상 받으면 거부한다 — 슬롯이 모호해진다`() {
        val source = ScriptedSource { _, _ -> batchOf(emptyList()) }

        shouldThrow<IllegalArgumentException> {
            CollectionFixture().useCase.collect(
                rangeOf("2026-09-01", "2026-09-01"),
                listOf(CollectionSource(construction, source), CollectionSource(construction, source)),
            )
        }
    }

    @Test
    fun `NoticeCollected 를 직접 조립하지 않는다 — 영속 명령의 원문은 저장된 관측 그 객체다`() {
        val fixture = CollectionFixture()
        val observed = observation("SAME-OBJECT")
        val source = ScriptedSource { _, _ -> batchOf(listOf(observed)) }

        fixture.useCase.collect(rangeOf("2026-09-01", "2026-09-01"), listOf(CollectionSource(construction, source)))

        val command: NoticeCollected =
            fixture.notices.persisted
                .single()
                .first
        (command.raw === observed) shouldBe true
    }
}
