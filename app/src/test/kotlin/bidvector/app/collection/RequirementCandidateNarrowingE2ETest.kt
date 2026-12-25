package bidvector.app.collection

import bidvector.adapters.persistence.ReleaseIdentifier
import bidvector.app.wiring.E2E_FIXED_NOW
import bidvector.procurement.BusinessCategory
import bidvector.procurement.CategoryCode
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeKind
import bidvector.procurement.NoticeKindObservation
import bidvector.procurement.NoticeNumber
import bidvector.sharedkernel.NoticeRound
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestMethodOrder
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant

private const val NARROWING_CREDENTIAL = "requirement-narrowing-test-fixture-credential"
private const val NARROWING_SERVICE_KEY = "REQUIREMENT-NARROWING-SENTINEL+KEY/value="
private const val NARROWING_RELEASE_SHA = "requirement-narrowing-release"
private val NARROWING_SEED_RELEASE = ReleaseIdentifier("requirement-narrowing")

/** 쪽 크기 — **걸러질 공고가 쪽 하나를 통째로 채우게** 하는 것이 이 수의 전부다. */
private const val NARROWING_PAGE_SIZE = 2

/** 계정이 보는 업종 — 살아 있는 후보와 **모집단 술어가 떨구는** 공고가 함께 이 안에 있다. */
private const val WATCHED_CATEGORY = "0411"

/** 그 계정의 관심 **밖** 업종 — 전략만이 떨구는 공고가 이것을 가진다. */
private const val OFF_AXIS_CATEGORY = "9911"

/**
 * 공고번호 표식 — **class 하나에 하나**다. JUnit 은 test 마다 새 instance 를 짓고 이 class 의 둘째
 * test 는 첫 test 가 적은 공고를 전제로 하므로, instance 칸으로 두면 두 test 가 다른 번호를 본다.
 */
private val NARROWING_NONCE: String = newE2ENonce()

private fun narrowingNoticeId(
    tag: String,
    round: String,
): NoticeId = NoticeId(NoticeNumber.of("RQN-$NARROWING_NONCE-$tag"), NoticeRound.of(round))

/** 먼저 심고 먼저 적히는 후보 둘 — 둘째 test 가 「이미 적힌 후보」로 그대로 받는다. */
private val LIVE_CANDIDATES: List<NoticeId> =
    listOf(narrowingNoticeId("LIVEA", "000"), narrowingNoticeId("LIVEB", "000"))

/**
 * **걸러진 쪽이 섞여도 창 끝까지 걷는다**(M19/19B D-13 · `milestone-19.md` 완료 조건 5).
 *
 * 이 class 가 재는 것은 거르기의 **자리**다. 좁히기를 질의로 내리면 쪽이 빽빽하게 오므로 걷기의
 * 끝 술어(「빈 쪽이 끝」)가 그대로 참이고, 마지막 후보까지 호출이 간다. 반대로 「넓게 읽고 쪽
 * 안에서 거른다」로 바꾸면 **통째로 걸러진 쪽 하나가 그 run 을 끊는다** — 그래서 표본은 살아 있는
 * 후보 둘 사이에 걸러질 공고를 **쪽 크기보다 많이** 이어 심는다. 그 변이에서 뒤쪽 후보가 호출
 * 목록에서 사라지는 것이 이 class 의 양성 대조다.
 *
 * **축이 둘이다**(M19/19E E-7 ⓑ 에서 넓혔다) — 걸러질 공고 가운데 절반은 **모집단 술어**가(취소된
 * 차수), 절반은 **계정의 전략**이(관심 업종 밖) 떨군다. 두 거르기가 **같은 자리**(질의)에 있어야
 * 쪽이 빽빽하다. 어느 한쪽을 쪽 안으로 옮기면 그 절반이 쪽을 비워 run 이 끊긴다.
 *
 * **차례를 선언한다** — 컨테이너 하나를 공유하므로 첫 test 가 적은 요건이 둘째 test 의 전제다
 * (「이미 저장된 후보는 예산을 쓰지 않고 다음 쪽으로 간다」).
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class RequirementCandidateNarrowingE2ETest {
    companion object {
        private val database = E2EDatabase("bidvector_requirement_narrowing_test")

        @AfterAll
        @JvmStatic
        fun stop() {
            database.stop()
        }
    }

    private val logs = ListAppender<ILoggingEvent>()

    private fun capturedLog(): String = logs.list.joinToString("\n") { it.formattedMessage }

    /**
     * 살아 있는 후보 A … 걸러질 공고 넷(쪽 크기 둘보다 많다) … 살아 있는 후보 B — 마감 순으로.
     *
     * 걸러질 넷은 **두 축을 다 쓴다**: 취소된 단독 차수 둘과, 낮은 차수가 열려 있는데 더 높은
     * 차수가 취소인 번호 하나(그 번호는 두 행이 **함께** 떨어진다 — 낮은 차수가 되살아나지 않는다).
     */
    @Test
    @Order(1)
    fun `걸러질 공고가 쪽을 통째로 채워도 마지막 후보까지 호출이 간다`() {
        seedNarrowingAccount(database.dataSource, "requirement-narrowing", listOf(WATCHED_CATEGORY))
        seedLiveAndFiltered()
        val runStateDir = Files.createTempDirectory("m19-requirement-narrowing-run-state")

        MockRequirementKonepsHttp(::singleLicenseItem).use { mock ->
            val exits = boot(mock.baseUrl, runStateDir)

            exits shouldContainExactly listOf(0)
            // **걸러질 공고에 호출 0** — 수와 대상이 함께 선다(뒤쪽 후보가 빠지면 여기서 먼저 붉는다).
            mock.requestedNotices shouldContainExactly LIVE_CANDIDATES.map(::requestKeyOf)
            val finished = capturedLog()
            finished shouldContain "requirement-collection finished"
            // 마침 줄의 `candidates` 는 이제 **좁힌 뒤**의 수다 — 걸러진 넷은 세지 않는다.
            finished shouldContain "candidates=${LIVE_CANDIDATES.size}"
            finished shouldContain "fetched=${LIVE_CANDIDATES.size}"
            finished shouldContain "collected=${LIVE_CANDIDATES.size}"
            // 쪽 둘: 후보가 꽉 찬 첫 쪽과 **끝을 알리는 빈 쪽** — 창 끝까지 걸었다는 증인이다.
            finished shouldContain "pages=2"
            finished shouldContain "exit=0"
        }
    }

    /**
     * **이미 적힌 후보가 첫 쪽을 채워도 다음 쪽으로 간다** — 건너뜀이 예산을 쓰지 않기 때문이다
     * (D-8 의 「다음 run 이 되찾는다」가 기대는 사실이 이것이다).
     *
     * 앞 test 가 A·B 를 적었으므로 그 둘이 첫 쪽을 채우고, 여기서 심는 C·D 가 둘째 쪽에 선다.
     */
    @Test
    @Order(2)
    fun `이미 적힌 후보가 첫 쪽을 채워도 예산을 쓰지 않고 다음 쪽으로 간다`() {
        val later = listOf(narrowingNoticeId("LIVEC", "000"), narrowingNoticeId("LIVED", "000"))
        later.forEachIndexed { index, id -> seed(id, daysAhead = 10L + index) }
        val runStateDir = Files.createTempDirectory("m19-requirement-narrowing-second-run-state")

        MockRequirementKonepsHttp(::singleLicenseItem).use { mock ->
            val exits = boot(mock.baseUrl, runStateDir)

            exits shouldContainExactly listOf(0)
            mock.requestedNotices shouldContainExactly later.map(::requestKeyOf)
            val finished = capturedLog()
            finished shouldContain "candidates=${LIVE_CANDIDATES.size + later.size}"
            finished shouldContain "alreadyStored=${LIVE_CANDIDATES.size}"
            finished shouldContain "fetched=${later.size}"
            finished shouldContain "pages=3"
            finished shouldContain "exit=0"
        }
    }

    private fun seedLiveAndFiltered() {
        seed(LIVE_CANDIDATES[0], daysAhead = 1L)
        // 모집단 술어가 떨구는 넷 — 관심 업종 **안**이라 전략은 이들을 떨구지 않는다.
        seed(narrowingNoticeId("CANX1", "000"), daysAhead = 2L, cancelled = true)
        seed(narrowingNoticeId("CANX2", "000"), daysAhead = 3L, cancelled = true)
        seed(narrowingNoticeId("STALE", "000"), daysAhead = 4L)
        seed(narrowingNoticeId("STALE", "001"), daysAhead = 5L, cancelled = true)
        // 전략이 떨구는 셋 — 열려 있고 마감도 창 안이라 모집단 술어는 이들을 떨구지 않는다.
        seed(narrowingNoticeId("OFFAX1", "000"), daysAhead = 6L, category = OFF_AXIS_CATEGORY)
        seed(narrowingNoticeId("OFFAX2", "000"), daysAhead = 7L, category = OFF_AXIS_CATEGORY)
        seed(narrowingNoticeId("OFFAX3", "000"), daysAhead = 8L, category = OFF_AXIS_CATEGORY)
        seed(LIVE_CANDIDATES[1], daysAhead = 9L)
    }

    private fun seed(
        id: NoticeId,
        daysAhead: Long,
        cancelled: Boolean = false,
        category: String = WATCHED_CATEGORY,
    ) = seedRequirementCandidateNotice(
        dataSource = database.dataSource,
        id = id,
        release = NARROWING_SEED_RELEASE,
        deadlineAt = Instant.now().plus(Duration.ofDays(daysAhead)),
        noticeKind =
            if (cancelled) {
                NoticeKindObservation.Recognized(NoticeKind.CANCELLED)
            } else {
                NoticeKindObservation.NotPresent
            },
        businessCategory = BusinessCategory(CategoryCode.of(category), null),
    )

    private fun boot(
        baseUrl: String,
        runStateDir: Path,
    ): List<Int> {
        logs.list.clear()
        E2E_FIXED_NOW.set(null)
        return bootCollectionOnce(
            logs,
            collectionE2EBaseProperties(database, NARROWING_CREDENTIAL, NARROWING_RELEASE_SHA) +
                requirementRunProperties(baseUrl, runStateDir, NARROWING_SERVICE_KEY, NARROWING_PAGE_SIZE),
        )
    }
}

/** mock 이 기록하는 요청 키의 꼴 — 공고번호와 차수다. */
private fun requestKeyOf(id: NoticeId): String = "${id.number.value}|${id.round.value}"

/** 공고마다 면허 한 줄 — 이 class 가 재는 것은 **무엇을 불렀는가**이고 응답의 꼴이 아니다. */
private fun singleLicenseItem(
    number: String,
    round: String,
): List<Map<String, String>> =
    listOf(licenseLimitItem(number, round, "000001", groupNo = "1", licenseName = "토목공사업/2/1253"))
