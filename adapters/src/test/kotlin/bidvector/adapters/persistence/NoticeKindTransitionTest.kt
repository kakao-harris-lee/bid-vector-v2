package bidvector.adapters.persistence

import bidvector.procurement.CanonicalizationOutcome
import bidvector.procurement.KONEPS_COLLECTION_POLICY
import bidvector.procurement.KonepsCollectionPolicyData
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeKind
import bidvector.procurement.NoticeNumber
import bidvector.procurement.NoticePersistResult
import bidvector.procurement.NoticeStatus
import bidvector.procurement.PersistOutcome
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceEndpoint
import bidvector.procurement.StatusObservationOutcome
import bidvector.procurement.canonicalize
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.Resolution
import bidvector.sharedkernel.export
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import org.postgresql.util.PSQLException
import java.time.Instant
import java.time.LocalDate

/**
 * **수집이 취소를 관측한다**(M18/18C D-3 · D-9 · D-10′ · D-11′) — 원문의 공고 종류 키 하나가
 * 전이표를 지나 공고 상태가 되는 **전 경로**를 실 DB 위에서 잰다: 원문 → `canonicalize` →
 * `JdbcNoticeRepository.persist` → `notice.status`.
 *
 * 하네스를 손으로 짓지 않는다 — 원문은 운영 필드 계약이 아는 키로만 만들고(계약 미등재 키는 투영에
 * 실리지 않는다) 명령은 **운영 정규화**가 만든다. 그래서 「계약에 등재됐는가」와 「정규화가 읽는가」가
 * 이 test 를 지나는 전제이고, 등재를 빼면 전건이 붉는다.
 */
class NoticeKindTransitionTest : PersistenceTestSupport() {
    private val policy: KonepsCollectionPolicyData
        get() = (KONEPS_COLLECTION_POLICY.resolve(LocalDate.of(2026, 9, 7)) as Resolution.Resolved).value

    private val firstObservedAt = Instant.parse("2026-12-01T00:00:00Z")

    private fun observationOf(
        id: NoticeId,
        observedAt: Instant,
        kindLabel: String?,
        baseAmountWon: String? = null,
    ): RawNoticeObservation {
        val fields =
            buildMap {
                put(RawKey("bidNtceNo"), id.number.value)
                put(RawKey("bidNtceOrd"), id.round.value)
                kindLabel?.let { put(RawKey("ntceKindNm"), it) }
                baseAmountWon?.let { put(RawKey("bssamt"), it) }
            }
        return RawNoticeObservation.of(fields, SourceEndpoint.NOTICE_LIST, observedAt)
    }

    /** 한 번의 걷기 — 운영 경로 그대로(raw append → canonicalize → persist). */
    private fun walk(
        id: NoticeId,
        observedAt: Instant,
        kindLabel: String?,
        baseAmountWon: String? = null,
    ): NoticePersistResult {
        val observation = observationOf(id, observedAt, kindLabel, baseAmountWon)
        val key = appendRawObservation(observation)
        val outcome = canonicalize(observation, policy)
        val normalized = outcome as CanonicalizationOutcome.Normalized
        return JdbcNoticeRepository(dataSource(), TEST_NOTICE_URL_HOSTS).persist(normalized.command, key)
    }

    private fun statusOf(id: NoticeId): NoticeStatus =
        requireNotNull(JdbcNoticeRepository(dataSource(), TEST_NOTICE_URL_HOSTS).find(id)) { "공고 행이 없다: $id" }.status

    private fun idOf(number: String) = NoticeId(NoticeNumber.of(number), NoticeRound.of("001"))

    private fun rejectedWriteCount(id: NoticeId): Int =
        dataSource().connection.use { connection ->
            connection
                .prepareStatement(
                    "SELECT count(*) FROM rejected_write WHERE notice_number = ? AND notice_round = ?",
                ).use { statement ->
                    statement.setString(1, id.number.value)
                    statement.setString(2, id.round.value)
                    statement.executeQuery().use { rows ->
                        rows.next()
                        rows.getInt(1)
                    }
                }
        }

    @Test
    fun `삽입 경로 — 첫 관측이 취소면 그 자리에서 취소로 선다`() {
        val id = idOf("KIND-INSERT-CANCEL")

        val result = walk(id, firstObservedAt, NoticeKind.CANCELLED.label)

        result.write shouldBe PersistOutcome.Inserted
        result.status shouldBe StatusObservationOutcome.MOVED
        statusOf(id) shouldBe NoticeStatus.Cancelled
    }

    @Test
    fun `삽입 경로 — 등록공고는 열림이다`() {
        val id = idOf("KIND-INSERT-OPEN")

        val result = walk(id, firstObservedAt, NoticeKind.REGISTERED.label)

        result.status shouldBe StatusObservationOutcome.NO_EVENT
        statusOf(id) shouldBe NoticeStatus.Open
    }

    /** **우회** — 갱신 경로에서 취소가 관측됐는데 상태가 안 바뀐다. */
    @Test
    fun `갱신 경로 — 열림으로 든 차수를 뒤 시각의 취소 원문으로 다시 걷으면 취소가 된다`() {
        val id = idOf("KIND-UPDATE-CANCEL")
        walk(id, firstObservedAt, NoticeKind.REGISTERED.label)
        statusOf(id) shouldBe NoticeStatus.Open

        val result =
            walk(
                id,
                firstObservedAt.plusSeconds(3_600),
                NoticeKind.CANCELLED.label,
            )

        result.status shouldBe StatusObservationOutcome.MOVED
        statusOf(id) shouldBe NoticeStatus.Cancelled
    }

    /** **우회** — 늦게 처리된 옛 원문이 취소를 되돌린다. 취소에서 나가는 전이가 전이표에 없다. */
    @Test
    fun `취소 뒤 등록 종류 재관측은 상태를 되돌리지 않는다`() {
        val id = idOf("KIND-NO-REVERT")
        walk(id, firstObservedAt, NoticeKind.CANCELLED.label)
        statusOf(id) shouldBe NoticeStatus.Cancelled

        val result =
            walk(
                id,
                firstObservedAt.plusSeconds(3_600),
                NoticeKind.REGISTERED.label,
            )

        result.status shouldBe StatusObservationOutcome.NO_EVENT
        statusOf(id) shouldBe NoticeStatus.Cancelled
    }

    /** 이미 취소인 공고의 취소 재관측은 **무변경이고 거부가 아니다**(D-10′). */
    @Test
    fun `이미 취소인 공고의 취소 재관측은 무변경이다`() {
        val id = idOf("KIND-ALREADY")
        walk(id, firstObservedAt, NoticeKind.CANCELLED.label)

        val result =
            walk(
                id,
                firstObservedAt.plusSeconds(3_600),
                NoticeKind.CANCELLED.label,
            )

        result.status shouldBe StatusObservationOutcome.ALREADY
        result.write shouldBe PersistOutcome.Unchanged
        statusOf(id) shouldBe NoticeStatus.Cancelled
    }

    /**
     * **D-11′** — **같은 관측**을 그대로 다시 넣으면 상태가 움직이지 않고 **가드 위반 기록도 남지
     * 않는다**. 관측 키의 재료에 관측 시각이 들어 있어 같은 시각의 같은 원문은 같은 키를 내므로,
     * 이 경로는 가드에 닿기 전에 `Unchanged` 로 끝난다 — 이미 저장된 취소 차수를 저장된 원문으로
     * 고칠 수 없다는 사실의 거동 쪽 표면이다.
     */
    @Test
    fun `같은 관측을 그대로 다시 넣으면 무변경이고 가드 위반 기록도 남지 않는다`() {
        val id = idOf("KIND-SAME-OBSERVATION")
        walk(id, firstObservedAt, NoticeKind.REGISTERED.label)

        val result = walk(id, firstObservedAt, NoticeKind.REGISTERED.label)

        result.write shouldBe PersistOutcome.Unchanged
        statusOf(id) shouldBe NoticeStatus.Open
        rejectedWriteCount(id) shouldBe 0
    }

    /**
     * **우회(계약 갱신 ②)** — 같은 관측으로 상태를 바꾸려는 쓰기는 **있는 가드**가 거부한다. 그
     * 거부가 D-11′ 의 근거다(저장된 원문으로는 고칠 수 없다 — 닫는 길은 새 관측이다). 직접 SQL 로
     * 재는 이유는 운영 경로에 그 쓰기가 **없기** 때문이다.
     */
    @Test
    fun `같은 관측 키로 상태만 바꾸는 쓰기는 가드가 거부한다`() {
        val id = idOf("KIND-GUARD-REFUSES")
        walk(id, firstObservedAt, NoticeKind.REGISTERED.label)

        val failure =
            shouldThrow<PSQLException> {
                dataSource().connection.use { connection ->
                    connection
                        .prepareStatement(
                            "UPDATE notice SET status = ? WHERE notice_number = ? AND notice_round = ?",
                        ).use { statement ->
                            statement.setString(1, NoticeStatus.Cancelled.name)
                            statement.setString(2, id.number.value)
                            statement.setString(3, id.round.value)
                            statement.executeUpdate()
                        }
                }
            }

        failure.message shouldNotBe null
        statusOf(id) shouldBe NoticeStatus.Open
    }

    /**
     * 행을 **종단 상태**로 올려 둔다 — **D-24** 의 표본이다. 운영 경로에는 그 상태를 쓰는 자리가 없어
     * 직접 SQL 로 심는다. 상태 축은 보호 축이라 같은 관측 키로는 바꿀 수 없으므로(그 거부를 형제
     * test 가 잰다) **새 관측 키를 함께** 싣는다 — 운영 갱신 경로가 하는 것과 같은 모양이다.
     */
    private fun raiseToTerminal(
        id: NoticeId,
        terminal: NoticeStatus,
        observedAt: Instant,
    ) {
        val key = appendRawObservation(observationOf(id, observedAt, kindLabel = null))
        dataSource().connection.use { connection ->
            connection
                .prepareStatement(
                    "UPDATE notice SET status = ?, observation_key = ? " +
                        "WHERE notice_number = ? AND notice_round = ?",
                ).use { statement ->
                    statement.setString(1, terminal.name)
                    statement.setString(2, key.value)
                    statement.setString(3, id.number.value)
                    statement.setString(4, id.round.value)
                    statement.executeUpdate() shouldBe 1
                }
        }
        statusOf(id) shouldBe terminal
    }

    /**
     * **M18/18C D-24** — 전이표가 **거부한** 관측과 「이미 그 상태였다」를 가른다.
     *
     * 그 분기는 어댑터 안의 비공개 함수라 실 DB test 만 닿는데, 앞 판에는 **종단 상태 행에 취소를
     * 거는 표본이 없었다** — 그래서 「이미 그 상태」 판정을 늘 참으로 바꿔도 이 클래스가 전부
     * 초록이었다(verifier M04). 그러면 모든 거부가 무변경으로 접혀 거부 계수가 영원히 0 이 된다.
     *
     * 오늘 운영에는 낙찰·실패 상태를 쓰는 경로가 없어 실효는 0 이다 — D-10′ 이 계약으로 적은
     * 「그 밖의 거부는 쓰지 않고 센다」를 잠그는 것이 이 test 의 몫이다. 종단 둘을 **각각** 잰다:
     * 하나만 잰 판은 전이표가 그 하나를 잃어도 조용하다.
     */
    @Test
    fun `전이표가 거부하는 상태에서는 거부로 세고 무변경으로 접지 않는다`() {
        listOf(NoticeStatus.Awarded, NoticeStatus.Failed).forEach { terminal ->
            val id = idOf("KIND-REJECT-${terminal.name.uppercase()}")
            walk(id, firstObservedAt, NoticeKind.REGISTERED.label)
            raiseToTerminal(id, terminal, firstObservedAt.plusSeconds(60))

            val result = walk(id, firstObservedAt.plusSeconds(120), NoticeKind.CANCELLED.label)

            result.status shouldBe StatusObservationOutcome.REJECTED
            result.status shouldNotBe StatusObservationOutcome.ALREADY
            result.write shouldBe PersistOutcome.Unchanged
            statusOf(id) shouldBe terminal
            rejectedWriteCount(id) shouldBe 0
        }
    }

    /** **우회** — 상류가 취소를 새 라벨로 낸다. 전이 0 이고 처분이 「어휘 밖」이다(D-9). */
    @Test
    fun `어휘 밖 종류는 전이를 일으키지 않고 처분이 어휘 밖이다`() {
        val id = idOf("KIND-UNRECOGNIZED")

        val result = walk(id, firstObservedAt, "상류가 새로 낸 종류")

        result.status shouldBe StatusObservationOutcome.UNRECOGNIZED
        statusOf(id) shouldBe NoticeStatus.Open
    }

    /** 키가 아예 없으면 「묻지 않았다」다 — 상태는 삽입 기본값이다. */
    @Test
    fun `공고 종류 키가 없으면 묻지 않았다`() {
        val id = idOf("KIND-ABSENT")

        val result = walk(id, firstObservedAt, kindLabel = null)

        result.status shouldBe StatusObservationOutcome.NOT_OBSERVED
        statusOf(id) shouldBe NoticeStatus.Open
    }

    /** **D-10′ 셋째** — 사건 없는 재수집은 상태를 움직일 수 없다(값이 같으면 가드도 요구하지 않는다). */
    @Test
    fun `사건 없는 재수집 뒤 상태가 움직이지 않는다`() {
        val id = idOf("KIND-NO-EVENT-REWALK")
        walk(id, firstObservedAt, NoticeKind.REGISTERED.label, baseAmountWon = "1000")

        val result =
            walk(
                id,
                firstObservedAt.plusSeconds(3_600),
                NoticeKind.CHANGED.label,
                baseAmountWon = "2000",
            )

        result.write shouldBe PersistOutcome.Updated(2L)
        result.status shouldBe StatusObservationOutcome.NO_EVENT
        statusOf(id) shouldBe NoticeStatus.Open
    }

    /**
     * **D-10′ 첫째** — 취소와 금액 변경을 **함께 실은** 관측이 **둘 다** 쓰인다. 두 문장으로 쓰면
     * 한 관측의 키가 하나라 둘째가 가드에 걸려 선다(계약 갱신 ②) — 한 문장이라 둘이 함께 선다.
     */
    @Test
    fun `취소와 금액 변경을 함께 실은 관측은 둘 다 쓰인다`() {
        val id = idOf("KIND-CANCEL-WITH-AMOUNT")
        walk(id, firstObservedAt, NoticeKind.REGISTERED.label, baseAmountWon = "1000")

        val result =
            walk(
                id,
                firstObservedAt.plusSeconds(3_600),
                NoticeKind.CANCELLED.label,
                baseAmountWon = "2000",
            )

        result.write shouldBe PersistOutcome.Updated(2L)
        result.status shouldBe StatusObservationOutcome.MOVED
        statusOf(id) shouldBe NoticeStatus.Cancelled
        val restored = requireNotNull(JdbcNoticeRepository(dataSource(), TEST_NOTICE_URL_HOSTS).find(id))
        requireNotNull(restored.baseAmount).amount.export().won shouldBe 2_000L
        rejectedWriteCount(id) shouldBe 0
    }
}
