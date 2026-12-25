package bidvector.adapters.evaluation

import bidvector.adapters.persistence.TEST_NOTICE_URL_HOSTS
import bidvector.adapters.persistence.testPolicy
import bidvector.adapters.strategy.JdbcStrategyRepository
import bidvector.procurement.Agency
import bidvector.procurement.AgencyName
import bidvector.procurement.BusinessCategory
import bidvector.procurement.CategoryCode
import bidvector.procurement.CategoryLabel
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeStatus
import bidvector.procurement.NoticeTitle
import bidvector.sharedkernel.AccountId
import bidvector.strategy.OperatorStrategy
import bidvector.workflow.evaluation.candidatePrefilterFor
import bidvector.workflow.notificationinbox.NotificationAudience
import bidvector.workflow.notificationinbox.NotificationAudiencePort
import bidvector.workflow.strategy.Clock
import bidvector.workflow.strategy.StrategyReader
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/**
 * **요건 수집의 후보가 「판정이 읽는 공고 ∩ 창」과 같다**(M19/19E E-1 · E-7 ⓐ ~ ⓓ · ⓖ).
 *
 * 판정의 기준을 **출하 평가 후보 포트**로 두는 것이 이 class 의 중심이다(19B 의 선례와 같은 자리):
 * 기대값을 손으로 적으면 그 목록이 술어의 둘째 문면이 되고, 두 문면이 갈리는 날을 아무도 보지 못한다.
 * 그래서 기대는 ⓐ 심은 전략 행을 **출하 읽기 경로**로 되살려 ⓑ 유일한 유도 경로로 거르기를 얻고
 * ⓒ 출하 원천([JdbcCandidateSource] — **상한 없이**)이 계정마다 낸 후보의 **합집합** 가운데 마감이
 * 창의 상한 이하인 것이고, 관측은 좁힌 창이 낸 전 쪽의 합이다. **등식이다** — 좁히기가 지나쳐도
 * 모자라도 붉는다.
 *
 * 씨앗이 덮는 갈래: **여력 상한이 없는 계정**(평가 러너라면 건너뛴다 — 그 계정의 공고가 빠지는 변이가
 * 여기서 붉는다) · **절 수가 다른 계정 둘**(이으며 바인드 차례가 밀리면 붉는다) · **아무것도
 * 통과시키지 않는 계정** · **창 밖의 통과 공고**(통과 집합에 들어도 후보가 아니다).
 */
class NarrowedOpenCandidateWindowTest : StrategyRowSupport() {
    private val now = Instant.parse("2026-12-22T00:00:00Z")

    private val clock = Clock { now }

    private val upperBound: Instant = now.plus(WINDOW)

    private val strategies: StrategyReader by lazy { JdbcStrategyRepository(dataSource(), testPolicy()) }

    @Test
    fun `후보 집합이 계정 합집합의 통과 집합 가운데 창 안의 것과 같다`() {
        seedNotices()
        val accounts = seedMixedAccounts()

        val expected = accounts.flatMap(::shippingPassInWindow).toSet()
        val observed = allPages(audienceOf(accounts))

        // 빈 집합끼리의 등식은 아무것도 말하지 않는다.
        expected.shouldNotBeEmpty()
        observed.toSet() shouldBe expected
        // 두 계정에 함께 통과하는 공고가 **두 번** 오지 않는다(OR 이 합이 아니라 합집합이다).
        withClue("쪽을 이어 붙인 목록에 같은 공고가 두 번 있다") { observed.toSet().size shouldBe observed.size }
    }

    /**
     * **좁히기가 공허하지 않다** — 좁힌 집합이 19B 의 후보보다 **작다**. 위 등식만 두면 양쪽이 함께
     * 전건을 내는 변이(조각을 참으로 접는 꼴)에서 초록이다.
     */
    @Test
    fun `좁힌 후보가 19B 의 후보보다 작다`() {
        seedNotices()
        val accounts = seedMixedAccounts()

        val narrowed = allPages(audienceOf(accounts))
        val unnarrowed = unnarrowedWindowIds()

        narrowed.shouldNotBeEmpty()
        unnarrowed.size shouldBeGreaterThan narrowed.size
        withClue("좁힌 집합은 19B 후보의 부분집합이다") { (narrowed - unnarrowed).shouldBeEmpty() }
    }

    /** ⓒ 전건 갈래의 계정이 하나 들면 후보가 **19B 의 후보와 같다** — 좁히기가 통째로 물러난다. */
    @Test
    fun `전건 갈래의 계정이 하나 들면 후보가 19B 의 후보와 같다`() {
        seedNotices()
        val narrowing = seedStrategy("nw-narrow", requiredKeywordTerms = listOf(LAMP))
        val fullScan = seedStrategy("nw-full", excludeKeywordTerms = listOf(ABSENT_TERM))

        val observed = allPages(audienceOf(listOf(narrowing, fullScan)))

        // 자기 안의 비공허 단언 — 양변이 함께 빈 목록이 되는 변이에서 이 test 혼자서도 붉는다
        // (형제 test 를 지우거나 단독 실행해도 공허가 아니다 · 리뷰 r1 L-6).
        observed.shouldNotBeEmpty()
        observed shouldBe unnarrowedWindowIds()
    }

    /** ⓓ 드는 계정이 없으면 후보가 0 이다 — 첫 쪽이 빈 목록이고 예외가 아니다. */
    @Test
    fun `청중이 비었거나 전부 아무것도 통과시키지 않으면 후보가 0 이다`() {
        seedNotices()
        val admitsNothing = seedStrategy("nw-none")

        allPages(audienceOf(emptyList())).shouldBeEmpty()
        allPages(audienceOf(listOf(admitsNothing))).shouldBeEmpty()
        // 공허 대조 — 같은 표본에서 전건 갈래는 후보를 낸다(표본이 비어서 0 인 것이 아니다).
        unnarrowedWindowIds().shouldNotBeEmpty()
    }

    /**
     * ⓖ 전략은 **계정마다 run 당 한 번** 읽힌다 — 쪽을 여럿 걸어도. 쪽마다 다시 읽으면 걷는 사이에
     * 조건이 바뀌어 쪽이 밀린다(E-5).
     */
    @Test
    fun `전략은 계정마다 한 번 읽힌다 — 쪽을 여럿 걸어도`() {
        seedNotices()
        val accounts =
            listOf(seedStrategy("nw-c1", requiredKeywordTerms = listOf(LAMP, WATER)), seedStrategy("nw-c2"))
        val counting = CountingStrategyReader(strategies)

        val window = NarrowedOpenCandidateWindow(dataSource(), counting, audienceOf(accounts)).open()
        val pageSizes = mutableListOf<Int>()
        var page = 0
        while (true) {
            val read = window.noticeIds(now, upperBound, page, PAGE)
            pageSizes += read.size
            if (read.isEmpty()) break
            page += 1
            check(page <= PAGE_WALK_LIMIT) { "쪽이 끝나지 않는다 — 표본보다 많이 걸었다" }
        }

        // 빈 쪽이 아닌 쪽이 **여럿**이어야 「쪽마다 다시 읽는다」가 초록으로 남지 않는다.
        pageSizes.count { it > 0 } shouldBeGreaterThan 1
        counting.loads shouldBe accounts
    }

    /**
     * ⓔ 의 절반 — 청중을 읽지 못하면 **질의를 내기 전에** 선다. 그 증인이 **닿지 않는
     * `DataSource`** 다: 질의가 나갔다면 연결 실패가 먼저 터진다. 나머지 절반(러너의 실패 줄 ·
     * 호출 0)은 `app` 의 러너 test 가 잰다.
     */
    @Test
    fun `청중을 읽지 못하면 질의를 내기 전에 거절한다`() {
        val unavailable = NotificationAudiencePort { NotificationAudience.Unavailable("FixtureFailure") }

        shouldThrow<CandidateAudienceUnavailableException> {
            NarrowedOpenCandidateWindow(unreachableDataSource(), strategies, unavailable).open()
        }
    }

    /**
     * ⓔ 의 나머지 절반 — **계정 하나의 전략 읽기가 실패하면** 그 계정을 빼고 돌지 않는다(E-8 · 위협
     * 모델 ②). 삼키고 빼면 그 계정의 공고가 조용히 빠지고, run 은 「끝까지 걸었고 후보가 그만큼」인
     * 줄로 끝난다 — 로그에 표지가 없다.
     */
    @Test
    fun `계정 하나의 전략 읽기가 실패하면 좁히기를 열지 않는다`() {
        seedNotices()
        val accounts =
            listOf(
                seedStrategy("nw-f1", requiredKeywordTerms = listOf(LAMP)),
                seedStrategy("nw-f2", requiredKeywordTerms = listOf(WATER)),
            )

        // 공허 대조 — 같은 씨앗·같은 계정에서 **성한** 읽기는 후보를 낸다(삼키는 변이가 빼는 것이 바로 그 공고다).
        allPages(audienceOf(accounts)).shouldNotBeEmpty()
        shouldThrow<FixtureStrategyReadFailure> {
            NarrowedOpenCandidateWindow(
                dataSource(),
                FailingStrategyReader(strategies, failing = accounts.last()),
                audienceOf(accounts),
            ).open()
        }
    }

    /** 꼴의 수 넷 — 갈래마다 다른 수를 주어 두 칸을 서로 바꾼 변이도 붉게 한다. */
    @Test
    fun `꼴은 읽은 계정 수와 갈래 셋의 수를 낸다`() {
        val accounts =
            listOf(
                seedStrategy("nw-s1", requiredKeywordTerms = listOf(LAMP)),
                seedStrategy("nw-s2", requiredKeywordTerms = listOf(WATER)),
                seedStrategy("nw-s3", requiredKeywordTerms = listOf(LAMP, WATER)),
                seedStrategy("nw-s4", excludeKeywordTerms = listOf(ABSENT_TERM)),
                seedStrategy("nw-s5"),
                seedStrategy("nw-s6"),
            )

        val opened = NarrowedOpenCandidateWindow(dataSource(), strategies, audienceOf(accounts)).open()

        opened.accountsRead shouldBe 6
        opened.narrowedAccounts shouldBe 3
        opened.fullScanAccounts shouldBe 1
        opened.admitsNothingAccounts shouldBe 2
    }

    // ── 기대의 산출 ────────────────────────────────────────────────────────────

    /**
     * 출하 평가 후보 포트가 그 계정의 거르기로 낸 후보 가운데 **창 안**의 것 — 평가 쪽에는 창의
     * 상한이 없으므로 그 상한만 여기서 건다(19B 의 선례와 같은 꼴).
     */
    private fun shippingPassInWindow(account: AccountId): List<NoticeId> =
        JdbcCandidateSource(dataSource(), clock, CAP, TEST_NOTICE_URL_HOSTS)
            .openCandidates(candidatePrefilterFor(strategies.load(account)))
            .candidates
            .filter { notice -> notice.deadlineAt?.isAfter(upperBound) == false }
            .map { it.id }

    /** 좁히지 않은 창 — 19B 의 후보다. */
    private fun unnarrowedWindowIds(): List<NoticeId> =
        walk { page ->
            JdbcOpenCandidateWindow(dataSource()).noticeIds(now, upperBound, page, PAGE, unnarrowedWindowFragment())
        }

    private fun allPages(audience: NotificationAudiencePort): List<NoticeId> {
        val window = NarrowedOpenCandidateWindow(dataSource(), strategies, audience).open()
        return walk { page -> window.noticeIds(now, upperBound, page, PAGE) }
    }

    /** 빈 쪽이 끝 — 걷기의 끝 술어를 기대 쪽에서도 같은 꼴로 쓴다. */
    private fun walk(readPage: (Int) -> List<NoticeId>): List<NoticeId> {
        val collected = mutableListOf<NoticeId>()
        var page = 0
        while (true) {
            val read = readPage(page)
            if (read.isEmpty()) return collected
            collected += read
            page += 1
            check(page <= PAGE_WALK_LIMIT) { "쪽이 끝나지 않는다 — 표본보다 많이 걸었다" }
        }
    }

    private fun audienceOf(accounts: List<AccountId>): NotificationAudiencePort =
        NotificationAudiencePort { NotificationAudience.Accounts(accounts) }

    // ── 표본 ───────────────────────────────────────────────────────────────────

    /**
     * 공고 — 계정마다 **그 계정만** 맞는 것 하나씩, 두 계정에 함께 맞는 것 하나, 아무에게도 맞지 않는
     * 것 둘(제목 없음 · 다른 낱말), 그리고 **창 밖에서 통과하는** 것 하나.
     */
    private fun seedNotices() {
        seedNotice("NW-LAMP", observedAt = now, deadlineAt = inWindow(1), title = NoticeTitle.of("$LAMP 공사"))
        seedNotice("NW-WATER", observedAt = now, deadlineAt = inWindow(2), title = NoticeTitle.of("$WATER 공사"))
        seedNotice("NW-BOTH", observedAt = now, deadlineAt = inWindow(3), title = NoticeTitle.of("$LAMP $WATER 공사"))
        seedNotice("NW-OTHER", observedAt = now, deadlineAt = inWindow(4), title = NoticeTitle.of("조경 공사"))
        seedNotice("NW-BLANK", observedAt = now, deadlineAt = inWindow(5))
        // 절이 둘인 계정만 맞는 꼴 — 업종 코드와 공고명을 **함께** 가져야 통과한다.
        seedNotice(
            "NW-TWOCLAUSE",
            observedAt = now,
            deadlineAt = inWindow(6),
            title = NoticeTitle.of("$ROAD 확장"),
            businessCategory = BusinessCategory(CategoryCode.of(CATEGORY), CategoryLabel("토목공사")),
        )
        // 절이 둘인 계정의 절 **하나만** 맞는 꼴 — 두 절을 AND 로 묶지 않으면 이 행이 들어온다.
        seedNotice("NW-ONECLAUSE", observedAt = now, deadlineAt = inWindow(7), title = NoticeTitle.of("$ROAD 포장"))
        // **창 밖**에서 통과하는 공고 — 통과 집합에 들어도 후보가 아니다(19B 의 상한).
        seedNotice(
            "NW-BEYOND",
            observedAt = now,
            deadlineAt = upperBound.plus(Duration.ofDays(1)),
            title = NoticeTitle.of("$LAMP 교체"),
            demandAgency = Agency(null, AgencyName.of("창밖청")),
        )
        // 같은 꼴을 **마지막 계정의 낱말**로 하나 더 — 이음의 바깥 괄호가 벗겨지면
        // (`… AND a OR b OR c`) 둘째 조각부터 창·상태·차수가 풀리므로, 첫 조각의 낱말만으로는
        // 그 변이가 초록으로 남는다(검증 r1 M-1).
        seedNotice(
            "NW-BEYOND-LAST",
            observedAt = now,
            deadlineAt = upperBound.plus(Duration.ofDays(2)),
            title = NoticeTitle.of("$WATER 교체"),
            demandAgency = Agency(null, AgencyName.of("창밖청")),
        )
        // 상태 축의 같은 자리 — 창 **안**이고 마지막 계정의 낱말을 가졌으되 **취소**다.
        val cancelled =
            seedNotice(
                "NW-CANCELLED-LAST",
                observedAt = now,
                deadlineAt = inWindow(8),
                title = NoticeTitle.of("$WATER 보수"),
            )
        updateNoticeColumn(cancelled, "status", NoticeStatus.Cancelled.name, now.plusSeconds(1))
    }

    /**
     * 계정 — **여력 상한이 없는 계정**(평가 러너라면 건너뛴다) · 절 수가 다른 계정 둘 · 아무것도
     * 통과시키지 않는 계정. 상한이 있는 계정도 하나 두어 그 칸이 후보를 가르지 **않는다**는 것을
     * 같은 씨앗에서 재게 한다.
     */
    private fun seedMixedAccounts(): List<AccountId> =
        listOf(
            // 절 하나 · 여력 상한 없음 — 이 계정의 공고가 빠지면 위 등식이 붉는다(우회 3).
            seedStrategy("nw-m1", requiredKeywordTerms = listOf(LAMP)),
            // 절 둘 — 업종 축과 낱말 축을 함께 든다(바인드 차례가 밀리면 붉는다).
            seedStrategy("nw-m2", focusCategories = listOf(CATEGORY), requiredKeywordTerms = listOf(ROAD)),
            // 여력 상한이 있는 계정 — 평가가 도는 꼴이다.
            seedStrategy("nw-m3", requiredKeywordTerms = listOf(WATER), maxActiveBids = 3),
            // 감시 규칙이 없다 — 아무것도 통과시키지 않는다.
            seedStrategy("nw-m4"),
        )

    private fun inWindow(days: Long): Instant = now.plus(Duration.ofDays(days))

    /** 전략 읽기를 **세는** 읽기 포트 — 센 것은 계정의 차례이고 전략의 내용이 아니다. */
    private class CountingStrategyReader(
        private val delegate: StrategyReader,
    ) : StrategyReader {
        val loads = mutableListOf<AccountId>()

        override fun load(account: AccountId): OperatorStrategy {
            loads += account
            return delegate.load(account)
        }
    }

    /** 한 계정에서 **던지는** 읽기 포트 — 던지는 까닭은 하네스의 것이고 저장소 문면이 아니다. */
    private class FailingStrategyReader(
        private val delegate: StrategyReader,
        private val failing: AccountId,
    ) : StrategyReader {
        override fun load(account: AccountId): OperatorStrategy =
            if (account == failing) throw FixtureStrategyReadFailure() else delegate.load(account)
    }

    private companion object {
        /** 운영 기본값과 같은 창(runbook §19.4) — 창 밖 표본이 그 상한 뒤에 선다. */
        private val WINDOW: Duration = Duration.ofDays(30)

        /** 쪽 크기 — 표본보다 작게 두어 **쪽을 여럿 걷는다**(ⓖ 가 그 사실에 기댄다). */
        private const val PAGE = 2

        private const val PAGE_WALK_LIMIT = 50

        private const val CAP = 1_000

        private const val LAMP = "가로등"

        private const val WATER = "상수도"

        private const val ROAD = "도로"

        private const val CATEGORY = "0411"

        /** 어느 공고에도 없는 낱말 — 제외 축의 전략이 통과 집합을 바꾸지 않게 둔다(전건 갈래). */
        private const val ABSENT_TERM = "어떤-공고에도-없는-낱말"
    }
}

/** 하네스가 던지는 전략 읽기 실패 — 출하 예외를 흉내내지 않는다(러너가 읽는 것은 **클래스 이름**이다). */
private class FixtureStrategyReadFailure : RuntimeException("fixture: 전략을 읽지 못했다")
