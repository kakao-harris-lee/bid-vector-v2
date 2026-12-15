package bidvector.adapters.evaluation

import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.adapters.persistence.TEST_NOTICE_URL_HOSTS
import bidvector.procurement.BusinessDivision
import bidvector.procurement.MainConstructionType
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeStatus
import bidvector.procurement.ServiceDivision
import bidvector.procurement.isBiddable
import bidvector.workflow.strategy.Clock
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * [JdbcCandidateSource] — 상태 집합·마감 경계·순서·상한 초과 실패·복원 왕복(scope.md
 * in_scope 목록). 상태 집합의 **정의**는 `CandidateStatusSetTest`가 별도로 잰다 — 여기서는
 * DB에 실제로 여섯 상태를 다 심어 질의가 그 정의대로 걸러내는지만 본다.
 */
class JdbcCandidateSourceTest : PersistenceTestSupport() {
    private val now = Instant.parse("2026-09-18T00:00:00Z")
    private val clock = Clock { now }

    private fun source(cap: Int = 10) = JdbcCandidateSource(dataSource(), clock, cap, TEST_NOTICE_URL_HOSTS)

    private fun insertNotice(
        number: String,
        deadline: Instant?,
        status: NoticeStatus = NoticeStatus.Open,
        round: String = "000",
        classification: Triple<BusinessDivision?, ServiceDivision?, MainConstructionType?> = Triple(null, null, null),
    ): NoticeId {
        // 심는 법은 공용 하네스 하나다(`PersistenceTestSupport.seedNotice`).
        val id =
            seedNotice(
                number,
                observedAt = now,
                round = round,
                deadlineAt = deadline,
                businessDivision = classification.first,
                serviceDivision = classification.second,
                mainConstructionType = classification.third,
            )
        if (status != NoticeStatus.Open) setStatus(id, status)
        return id
    }

    /**
     * insert는 항상 `status="Open"`이다(production 경로) — 다른 종단 상태는 test 전용 직접
     * SQL로 만든다. `guard_notice_status` 트리거(V2)가 status 축 변경에 **새
     * observation_key**를 요구해(신선도 가드) 같은 값을 재사용하면 거부된다 — raw 관측을
     * 하나 더 남기고 그 key로 갱신한다. `ObservationKeyDerivation`은 등재 필드
     * (`bidNtceNo`·`bidNtceOrd`)·`sourceEndpoint`·`observedAt`의 해시라 insert 때 쓴
     * 관측과 필드가 같으면 같은 키가 나온다 — `observedAt`을 하나 미뤄 실제로 새 키를
     * 만든다.
     */
    private fun setStatus(
        id: NoticeId,
        status: NoticeStatus,
    ) = updateNoticeColumn(id, "status", status.name, now.plusSeconds(1))

    /**
     * D-6F2-9 ① 거동 등식 — `NoticeStatus.entries` **전 값**을 DB에
     * 심고, 스캔 결과 집합이 `isBiddable`이 참인 집합과 같은지를 잰다. 기대 집합은 손으로
     * 적지 않고 `isBiddable`을 걸러 산출한다 — `NoticeStatus`에 값이 늘면 표본·기대 둘 다
     * 같이 는다. 이 DB 왕복 test는 「스캔이 실제로 낸 값」을 재므로 SQL이 `biddableStatuses()`
     * 를 안 쓰고 우연히 같은 값을 하드코딩해도 통과할 수 있다 — 그 철자 축은
     * `EvaluationAdapterDependencyTest`의 참조 단언(D-6F2-9 ②)이 잰다.
     */
    @Test
    fun `상태 집합 거동 등식 — 스캔 결과가 isBiddable 이 참인 집합과 같다`() {
        val future = now.plusSeconds(3600)
        val idByStatus =
            NoticeStatus.entries.associateWith { status ->
                insertNotice("STATUS-${status.name.uppercase()}", future, status)
            }
        val expectedIds =
            NoticeStatus.entries
                .filter { status -> isBiddable(status, now, future) }
                .map { status -> idByStatus.getValue(status) }
                .toSet()

        val candidateIds =
            source()
                .openCandidates(fullScanPrefilter())
                .candidates
                .map { it.id }
                .toSet()

        candidateIds shouldBe expectedIds
    }

    @Test
    fun `마감이 now 와 같으면 후보가 아니다 — 반개구간`() {
        insertNotice("DEADLINE-EQUAL", now)

        source().openCandidates(fullScanPrefilter()).candidates shouldBe emptyList()
    }

    @Test
    fun `마감이 지난 공고는 후보가 아니다`() {
        insertNotice("DEADLINE-PAST", now.minusSeconds(1))

        source().openCandidates(fullScanPrefilter()).candidates shouldBe emptyList()
    }

    @Test
    fun `마감이 없는 공고는 후보가 아니다`() {
        insertNotice("DEADLINE-NULL", null)

        source().openCandidates(fullScanPrefilter()).candidates shouldBe emptyList()
    }

    @Test
    fun `마감이 미래인 공고는 후보다`() {
        val id = insertNotice("DEADLINE-FUTURE", now.plusSeconds(1))

        source().openCandidates(fullScanPrefilter()).candidates.map { it.id } shouldBe listOf(id)
    }

    @Test
    fun `순서는 마감 오름차순, 그 다음 공고번호, 그 다음 차수다`() {
        val far = insertNotice("ORDER-FAR", now.plusSeconds(3000))
        val near = insertNotice("ORDER-NEAR", now.plusSeconds(1000))
        val sameDeadlineA = insertNotice("ORDER-SAME-A", now.plusSeconds(2000))
        val sameDeadlineB = insertNotice("ORDER-SAME-B", now.plusSeconds(2000))

        val orderedIds = source().openCandidates(fullScanPrefilter()).candidates.map { it.id }

        orderedIds shouldBe listOf(near, sameDeadlineA, sameDeadlineB, far)
    }

    /**
     * **M18/18C D-2 — 유효 차수.** 앞 판의 이 자리는 「같은 마감·같은 공고번호에서는 `notice_round`
     * 오름차순이다」였고 두 차수가 **둘 다** 후보라고 단언했다. D-2 가 그 사실을 바꾼다 — 같은
     * 공고번호는 **수집된 가장 높은 차수 하나만** 후보다. 표본은 그대로 두고 주장을 바꾼다.
     *
     * 질의의 `notice_round ASC` 꼬리 정렬은 **그대로 남는다**. D-2 아래에서 후보는 공고번호마다
     * 한 행이라 그 축이 후보 목록에서는 닿지 않지만, 정렬과 술어는 다른 관심사이고 술어가 느슨해지는
     * 날 결정성이 그 축에 남아 있어야 한다.
     */
    @Test
    fun `같은 공고번호에서는 수집된 가장 높은 차수만 후보다`() {
        val deadline = now.plusSeconds(2000)
        val top = insertNotice("ORDER-TIE-001", deadline, round = "001")
        insertNotice("ORDER-TIE-001", deadline, round = "000")

        source().openCandidates(fullScanPrefilter()).candidates.map { it.id } shouldBe listOf(top)
    }

    /**
     * **우회 ①** — 가장 높은 차수가 취소(또는 종료)여도 **낮은 차수가 되살아나지 않는다**(D-2 문면).
     * 술어의 모집단이 후보 집합이 아니라 공고 표 **전체**라는 사실이 이 단언으로 선다 — 모집단을
     * 후보 집합으로 좁히면 취소된 002 가 보이지 않아 001 이 후보가 되고 이 test 가 붉는다.
     */
    @Test
    fun `최고 차수가 취소면 그 번호의 열린 앞 차수도 후보가 아니다`() {
        val deadline = now.plusSeconds(2000)
        insertNotice("CANCEL-TOP-001", deadline, round = "001")
        insertNotice("CANCEL-TOP-001", deadline, status = NoticeStatus.Cancelled, round = "002")
        val other = insertNotice("CANCEL-TOP-OTHER", deadline)

        // 통제군(`other`)이 함께 있어 「전건이 빈다」가 초록이 되지 않는다.
        source().openCandidates(fullScanPrefilter()).candidates.map { it.id } shouldBe listOf(other)
    }

    /**
     * **우회 ②** — 마침 줄의 계수(`scanned`)와 목록이 **같은 모집단**을 본다. 모집단 술어가 질의의
     * 두 자리(계수 쪽 · 목록 쪽)에 같은 상수로 들어가므로 한쪽만 좁아질 수 없다. 한쪽만 고치면 이
     * 단언의 두 수가 갈린다(앞 판의 값은 둘 다 3 이었다).
     */
    @Test
    fun `마침 줄의 계수도 유효 차수만 센다`() {
        val deadline = now.plusSeconds(2000)
        insertNotice("SCAN-COUNT-001", deadline, round = "000")
        insertNotice("SCAN-COUNT-001", deadline, round = "001")
        insertNotice("SCAN-COUNT-002", deadline, round = "000")

        val scan = source().openCandidates(fullScanPrefilter())

        scan.scanned shouldBe 2
        scan.candidates shouldHaveSize 2
    }

    /** 잘못된 배선(`cap <= 0`)은 DB 오류가 아니라 생성자에서 즉시 거부된다. */
    @Test
    fun `cap 이 0 이하이면 생성자가 거부한다`() {
        shouldThrow<IllegalArgumentException> {
            JdbcCandidateSource(
                dataSource(),
                clock,
                cap = 0,
                TEST_NOTICE_URL_HOSTS,
            )
        }
        shouldThrow<IllegalArgumentException> {
            JdbcCandidateSource(
                dataSource(),
                clock,
                cap = -1,
                TEST_NOTICE_URL_HOSTS,
            )
        }
    }

    @Test
    fun `상한을 넘으면 조용히 자르지 않고 크게 실패한다`() {
        val future = now.plusSeconds(3600)
        insertNotice("CAP-1", future)
        insertNotice("CAP-2", future)
        insertNotice("CAP-3", future)

        val exception =
            shouldThrow<CandidateCapExceededException> {
                source(cap = 2).openCandidates(fullScanPrefilter())
            }

        exception.cap shouldBe 2
    }

    @Test
    fun `cap 을 넘지 않으면 성공한다`() {
        val future = now.plusSeconds(3600)
        insertNotice("CAP-OK-1", future)
        insertNotice("CAP-OK-2", future)

        source(cap = 2).openCandidates(fullScanPrefilter()).candidates shouldHaveSize 2
    }

    @Test
    fun `복원된 Notice 는 저장한 마감·상태를 그대로 낸다 — 왕복`() {
        val deadline = Instant.parse("2026-10-01T09:00:00Z")
        val id = insertNotice("ROUNDTRIP-001", deadline)

        val restored = source().openCandidates(fullScanPrefilter()).candidates.single { it.id == id }

        restored.status shouldBe NoticeStatus.Open
        restored.deadlineAt shouldBe deadline
    }

    /** D-6F9-3 — 후보 다건 스캔도 업무구분 새 칸 셋을 저장한 그대로 복원한다(감시 집합의 입력이 이 경로로 온다). */
    @Test
    fun `후보로 복원된 Notice 는 업무구분 새 칸 셋을 저장한 그대로 낸다`() {
        val id =
            insertNotice(
                "CLASSIFY-001",
                Instant.parse("2026-10-01T09:00:00Z"),
                classification =
                    Triple(
                        BusinessDivision.SERVICE,
                        ServiceDivision.of("기술용역"),
                        MainConstructionType.of("전기공사업"),
                    ),
            )

        val restored = source().openCandidates(fullScanPrefilter()).candidates.single { it.id == id }

        restored.businessDivision shouldBe BusinessDivision.SERVICE
        restored.serviceDivision shouldBe ServiceDivision.of("기술용역")
        restored.mainConstructionType shouldBe MainConstructionType.of("전기공사업")
    }
}
