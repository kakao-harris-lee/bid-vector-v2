package bidvector.workflow.suggestion

import bidvector.procurement.Notice
import bidvector.procurement.NoticeId
import bidvector.qualification.LicenseVerdict
import bidvector.qualification.OperatorLicenses
import bidvector.qualification.RequirementGroupId
import bidvector.qualification.UncertainReason
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.Currency
import bidvector.strategy.OperatorStrategy
import bidvector.strategy.StrategyDraft
import bidvector.workflow.evaluation.DEFAULT_FOCUS_CATEGORY
import bidvector.workflow.evaluation.EMPTY_SUBJECT
import bidvector.workflow.evaluation.FakeCandidateSource
import bidvector.workflow.evaluation.FakeLicenseGatePort
import bidvector.workflow.evaluation.FakeWatchSubjectPort
import bidvector.workflow.evaluation.FixedClock
import bidvector.workflow.evaluation.MATCHING_SUBJECT
import bidvector.workflow.evaluation.NOW
import bidvector.workflow.evaluation.OperatorProfilePort
import bidvector.workflow.evaluation.ProfileFacts
import bidvector.workflow.evaluation.TEST_ACCOUNT
import bidvector.workflow.evaluation.WatchSubjectOutcome
import bidvector.workflow.evaluation.candidatePrefilterFor
import bidvector.workflow.evaluation.shapeOf
import bidvector.workflow.evaluation.testNotice
import bidvector.workflow.evaluation.testStrategy
import bidvector.workflow.strategy.StrategyReader
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/**
 * 제안 목록 use case(M7/7C①b) — 게이트 통과만 담는다 · 표시 상한은 계산 뒤에 자른다(STR-06) ·
 * 계산 중 입력이 바뀐 결과는 채택하지 않는다(STR-07) · 빈 결과의 뜻.
 */
class ListSuggestionsUseCaseTest {
    private val first = testNotice(number = "20260101001")
    private val second = testNotice(number = "20260101002")
    private val third = testNotice(number = "20260101003")
    private val fourth = testNotice(number = "20260101004")

    /** 읽을 때마다 다음 값을 낸다(끝에 닿으면 마지막 값을 계속 낸다) — 계산 중 변경의 대역. */
    private class SequenceStrategyReader(
        private val values: List<OperatorStrategy>,
    ) : StrategyReader {
        var loadCount = 0

        override fun load(account: AccountId): OperatorStrategy = values[minOf(loadCount++, values.lastIndex)]
    }

    private class SequenceProfilePort(
        private val values: List<ProfileFacts?>,
    ) : OperatorProfilePort {
        var readCount = 0

        override fun current(account: AccountId): ProfileFacts? = values[minOf(readCount++, values.lastIndex)]
    }

    /** [flip] 전에는 [initial], 뒤에는 [next] 를 낸다 — 판정 **도중** 프로필 저장의 대역. */
    private class FlippingProfilePort(
        private val initial: ProfileFacts?,
        private val next: ProfileFacts?,
    ) : OperatorProfilePort {
        private var flipped = false

        fun flip() {
            flipped = true
        }

        override fun current(account: AccountId): ProfileFacts? = if (flipped) next else initial
    }

    private fun strategy(
        candidateLimit: Int? = null,
        revision: Int = 1,
        watched: Boolean = true,
    ): OperatorStrategy =
        testStrategy(
            StrategyDraft(
                focusCategories = if (watched) listOf(DEFAULT_FOCUS_CATEGORY) else emptyList(),
                bidNowThreshold = BigDecimal("0.7"),
                reviewThreshold = BigDecimal("0.45"),
                candidateLimit = candidateLimit,
            ),
            revision = revision,
        )

    private fun useCase(
        strategies: StrategyReader,
        notices: List<Notice>,
        watchSubjects: FakeWatchSubjectPort = FakeWatchSubjectPort(),
        licenseGate: FakeLicenseGatePort = FakeLicenseGatePort(),
        profiles: OperatorProfilePort = SequenceProfilePort(listOf(null)),
        /**
         * 좁히기 **전** 수(M17/17B E-6) — 기본값은 목록 길이(좁히지 않은 원천과 같은 꼴)이고,
         * 사전 거르기가 걸린 꼴을 재는 test 가 목록보다 큰 값을 준다.
         */
        scanned: Int = notices.size,
    ): ListSuggestionsUseCase =
        ListSuggestionsUseCase(
            strategies = strategies,
            profiles = profiles,
            candidateSource = FakeCandidateSource(notices, scanned),
            watchSubjects = watchSubjects,
            licenseGate = licenseGate,
            clock = FixedClock(),
        )

    private fun rejectingWatch(vararg rejected: Notice): FakeWatchSubjectPort {
        val ids = rejected.map { it.id }.toSet()
        return FakeWatchSubjectPort { notice ->
            WatchSubjectOutcome.Found(if (notice.id in ids) EMPTY_SUBJECT else MATCHING_SUBJECT)
        }
    }

    private fun SuggestionList.ids(): List<NoticeId> = suggestions.map { it.notice.id }

    // ── M18/18C D-12 · D-13 — 표시 순서 ────────────────────────────────────────
    //
    // 표본은 **금액 유무와 동률**을 섞는다: 금액 둘(큰·작은) · 금액 같은 둘 · 금액 없음 하나.
    // 비교자가 전순서가 아니면 같은 입력에서 결과가 입력 순서에 달린다.
    private val priceyNotice = testNotice(number = "20260201001", baseAmountWon = 900L)
    private val cheapNotice = testNotice(number = "20260201002", baseAmountWon = 100L)
    private val tiedFirst = testNotice(number = "20260201003", baseAmountWon = 500L)
    private val tiedSecond = testNotice(number = "20260201004", baseAmountWon = 500L)
    private val amountlessNotice = testNotice(number = "20260201005")

    private val mixedAmounts = listOf(priceyNotice, cheapNotice, tiedFirst, tiedSecond, amountlessNotice)

    private fun listedWith(
        order: SuggestionOrder,
        notices: List<Notice> = mixedAmounts,
        candidateLimit: Int? = null,
    ): SuggestionList =
        useCase(SequenceStrategyReader(listOf(strategy(candidateLimit = candidateLimit))), notices)
            .list(TEST_ACCOUNT, order)

    @Test
    fun `기본 순서는 원천 순서 그대로다 — 다시 정렬하지 않는다`() {
        val sourceOrder = mixedAmounts.map { it.id }

        listedWith(SuggestionOrder.DEFAULT).ids() shouldBe sourceOrder
        SuggestionOrder.DEFAULT shouldBe SuggestionOrder.DEADLINE_SOON
    }

    @Test
    fun `금액 큰 순 — 금액 없는 건은 뒤에서 원천 순서를 지킨다`() {
        listedWith(SuggestionOrder.BASE_AMOUNT_DESC).ids() shouldBe
            listOf(priceyNotice.id, tiedFirst.id, tiedSecond.id, cheapNotice.id, amountlessNotice.id)
    }

    /**
     * **통화 축의 전제** — 비교자는 통화가 원이 아닌 건을 뒤로 보내는데, 오늘 그 건을 **타입으로 만들
     * 수 없다**(통화 어휘가 하나다). 그래서 그 분기는 test 로 재지 못하고, 대신 **재지 못하는 사유**를
     * 단언한다: 통화에 값이 늘면 이 단언이 붉어 그 분기를 읽는 자리로 데려간다. 분기 자체는 둔다 —
     * 새 통화의 금액을 원과 한 줄에 세우지 않는 것이 안전한 실패 방향이다.
     */
    @Test
    fun `통화 어휘가 하나라서 다른 통화 건을 만들 수 없다 — 그 분기의 전제`() {
        Currency.entries shouldBe listOf(Currency.KRW)
    }

    @Test
    fun `금액 작은 순 — 금액 없는 건은 그대로 뒤다`() {
        listedWith(SuggestionOrder.BASE_AMOUNT_ASC).ids() shouldBe
            listOf(cheapNotice.id, tiedFirst.id, tiedSecond.id, priceyNotice.id, amountlessNotice.id)
    }

    /** **정렬은 거르지 않는다**(D-12) — 순서를 바꿔도 건수와 총수가 그대로다. */
    @Test
    fun `순서를 바꿔도 건수와 총수가 변하지 않는다`() {
        val counts =
            SuggestionOrder.entries.map { order ->
                val listed = listedWith(order)
                listed.suggestions.size to listed.totalCount
            }

        counts.distinct() shouldBe listOf(mixedAmounts.size to mixedAmounts.size)
    }

    /**
     * **우회** — 표시 상한 뒤에 정렬한다. 상한이 전체보다 작을 때 금액 큰 순의 첫 건이 **전체의
     * 최댓값**이어야 한다. `take` 뒤에서 정렬하면 원천 앞쪽 상한 안의 최댓값이 나와 이 단언이 붉는다.
     */
    @Test
    fun `표시 상한이 전체보다 작아도 금액 큰 순의 첫 건은 전체의 최댓값이다`() {
        // 원천 순서의 앞쪽 둘(`priceyNotice`·`cheapNotice`)을 피해 최댓값을 **뒤쪽**에 둔다.
        val notices = listOf(cheapNotice, tiedFirst, amountlessNotice, priceyNotice)

        val listed = listedWith(SuggestionOrder.BASE_AMOUNT_DESC, notices = notices, candidateLimit = 2)

        listed.suggestions.size shouldBe 2
        listed.totalCount shouldBe notices.size
        listed.ids() shouldBe listOf(priceyNotice.id, tiedFirst.id)
    }

    /** 전순서 — **입력 순서를 뒤집어도 같은 결과**다(동률·금액 없음을 섞은 표본에서). */
    @Test
    fun `같은 표본의 순서를 뒤집어도 결과가 같다 — 전순서`() {
        val forward = listedWith(SuggestionOrder.BASE_AMOUNT_DESC, notices = mixedAmounts).ids()
        val reversed = listedWith(SuggestionOrder.BASE_AMOUNT_DESC, notices = mixedAmounts.reversed()).ids()

        reversed shouldBe forward
    }

    @Test
    fun `어휘 밖 값은 null 이고 어휘 안 값은 왕복한다`() {
        SuggestionOrder.of("BASE_AMOUNT_DESC") shouldBe SuggestionOrder.BASE_AMOUNT_DESC
        SuggestionOrder.of("baseAmountDesc") shouldBe null
        SuggestionOrder.of("") shouldBe null
    }

    @Test
    fun `게이트를 통과한 공고만 원천 순서 그대로 담고 면허 판정 실제 값을 싣는다`() {
        val uncertain = LicenseVerdict.Uncertain(UncertainReason.OperatorLicensesNotDeclared)
        val licenseGate =
            FakeLicenseGatePort { notice ->
                when (notice.id) {
                    second.id -> LicenseVerdict.Ineligible(mapOf(RequirementGroupId.Ungrouped to emptySet()))
                    fourth.id -> uncertain
                    else -> LicenseVerdict.Eligible(emptySet())
                }
            }
        val result =
            useCase(
                SequenceStrategyReader(listOf(strategy(revision = 7))),
                listOf(first, second, third, fourth),
                watchSubjects = rejectingWatch(third),
                licenseGate = licenseGate,
            ).list(TEST_ACCOUNT)

        result.ids() shouldBe listOf(first.id, fourth.id)
        result.suggestions.map { it.license } shouldBe listOf(LicenseVerdict.Eligible(emptySet()), uncertain)
        result.totalCount shouldBe 2
        result.state shouldBe SuggestionState.MATCHED
        result.strategyRevision.value shouldBe 7
        result.computedAt shouldBe NOW
    }

    @Test
    fun `STR-06 — 표시 상한은 게이트를 다 돈 뒤에 자르고 계산량은 상한과 무관하다`() {
        val narrow = rejectingWatch(first)
        val wide = rejectingWatch(first)
        val narrowLicense = FakeLicenseGatePort()
        val wideLicense = FakeLicenseGatePort()
        val notices = listOf(first, second, third, fourth)

        val narrowResult =
            useCase(
                SequenceStrategyReader(listOf(strategy(candidateLimit = 1))),
                notices,
                narrow,
                narrowLicense,
            ).list(TEST_ACCOUNT)
        val wideResult =
            useCase(
                SequenceStrategyReader(listOf(strategy(candidateLimit = 5))),
                notices,
                wide,
                wideLicense,
            ).list(TEST_ACCOUNT)

        narrowResult.ids() shouldBe listOf(second.id)
        wideResult.ids() shouldBe listOf(second.id, third.id, fourth.id)
        narrowResult.totalCount shouldBe 3
        wideResult.totalCount shouldBe 3
        // 계산 예산(게이트 호출)이 표시 상한을 따라 움직이지 않는다 — 두 값이 따로 관측된다.
        narrow.calledFor shouldBe wide.calledFor
        narrowLicense.calledFor shouldBe wideLicense.calledFor
        narrow.calledFor shouldBe notices.map { it.id }
        // 면허 쪽도 값으로 고정한다 — 두 쪽이 함께 0 건이 되는 변이를 등식만으로는 못 잡는다(cr r2 low).
        narrowLicense.calledFor shouldBe listOf(second.id, third.id, fourth.id)
    }

    @Test
    fun `STR-06 — 원시 순번 앞쪽의 비통과 공고가 상한을 먹지 않는다(F-1 굶김을 물려받지 않는다)`() {
        val result =
            useCase(
                SequenceStrategyReader(listOf(strategy(candidateLimit = 1))),
                listOf(first, second, third, fourth),
                watchSubjects = rejectingWatch(first, second, third),
            ).list(TEST_ACCOUNT)

        result.ids() shouldBe listOf(fourth.id)
    }

    @Test
    fun `표시 상한이 미설정이면 자르지 않는다`() {
        val result =
            useCase(
                SequenceStrategyReader(listOf(strategy())),
                listOf(first, second, third),
            ).list(TEST_ACCOUNT)

        result.ids() shouldBe listOf(first.id, second.id, third.id)
    }

    @Test
    fun `빈 결과의 뜻 — 열린 공고 없음 · 감시 미설정 · 통과 없음이 서로 다른 값이다`() {
        useCase(SequenceStrategyReader(listOf(strategy())), emptyList()).list(TEST_ACCOUNT).state shouldBe
            SuggestionState.NO_OPEN_NOTICES
        useCase(
            SequenceStrategyReader(listOf(strategy(watched = false))),
            listOf(first),
        ).list(TEST_ACCOUNT).state shouldBe
            SuggestionState.WATCH_NOT_CONFIGURED
        useCase(
            SequenceStrategyReader(listOf(strategy())),
            listOf(first),
            rejectingWatch(first),
        ).list(TEST_ACCOUNT).state shouldBe
            SuggestionState.NO_MATCH
    }

    /**
     * **M17/17B E-6 — 빈 목록의 뜻은 좁히기 전 수가 정한다.**
     *
     * 사전 거르기가 들어온 뒤 「목록이 비었다」는 더 이상 「열린 공고가 없다」가 아니다. 거르기가
     * 전건을 걸러낸 계정에서도 목록은 비므로, 목록 길이로 판정하면 화면이 **「입찰 가능한 열린
     * 공고가 없습니다」라고 없는 사실을 말하고** 「조건을 넓히기」 걸음이 사라진다.
     *
     * 여기서 원천은 **목록 0 · 좁히기 전 7** 을 낸다 — 좁히기가 실제로 일한 꼴이다. 판정이
     * `scanned` 를 보지 않고 목록을 보면 아래 둘이 `NO_OPEN_NOTICES` 로 접히고 이 단언이 붉는다.
     */
    @Test
    fun `E-6 좁히기가 전건을 걸러도 열린 공고 없음으로 접히지 않는다`() {
        useCase(
            SequenceStrategyReader(listOf(strategy())),
            notices = emptyList(),
            scanned = 7,
        ).list(TEST_ACCOUNT).state shouldBe SuggestionState.NO_MATCH
    }

    /**
     * **감시 규칙이 없는 계정** — 모든 신규 가입자가 지나는 자리다. 거르기는 「아무 행도 없음」이
     * 되지만 좁히기 전 수는 살아 있어야 온보딩의 「설정에서 감시 조건 세우기」 걸음이 남는다.
     */
    @Test
    fun `E-6 감시 미설정 계정은 좁히기가 전건을 걸러도 감시 미설정으로 남는다`() {
        useCase(
            SequenceStrategyReader(listOf(strategy(watched = false))),
            notices = emptyList(),
            scanned = 7,
        ).list(TEST_ACCOUNT).state shouldBe SuggestionState.WATCH_NOT_CONFIGURED
    }

    /** 반대쪽 — 수집이 아직 아무것도 넣지 않은 계정은 여전히 「열린 공고 없음」이다. */
    @Test
    fun `E-6 좁히기 전 수가 0 이면 열린 공고 없음이다`() {
        useCase(
            SequenceStrategyReader(listOf(strategy())),
            notices = emptyList(),
            scanned = 0,
        ).list(TEST_ACCOUNT).state shouldBe SuggestionState.NO_OPEN_NOTICES
    }

    @Test
    fun `STR-07 — 계산 중 전략이 바뀌면 그 결과를 버리고 새 전략으로 다시 계산한다`() {
        val before = strategy(revision = 1, watched = false)
        val after = strategy(revision = 2)
        // 시도 1: 고정(before) → 비교(after) — 다르다. 시도 2: 고정(after) → 비교(after).
        val reader = SequenceStrategyReader(listOf(before, after))

        val result = useCase(reader, listOf(first)).list(TEST_ACCOUNT)

        result.strategyRevision.value shouldBe 2
        result.ids() shouldBe listOf(first.id)
        result.state shouldBe SuggestionState.MATCHED
        reader.loadCount shouldBe 4
    }

    @Test
    fun `STR-07 — 개정이 같아도 값이 바뀌면 채택하지 않는다(쓰기 쪽 규율에 기대지 않는다)`() {
        val before = strategy(revision = 3, watched = false)
        val sameRevisionDifferentValue = strategy(revision = 3)

        val result =
            useCase(
                SequenceStrategyReader(listOf(before, sameRevisionDifferentValue)),
                listOf(first),
            ).list(TEST_ACCOUNT)

        result.ids() shouldBe listOf(first.id)
    }

    @Test
    fun `STR-07 — 계산 중 프로필이 바뀌면 옛 프로필로 판정한 결과를 채택하지 않고 새 프로필로 다시 판정한다`() {
        val declared = ProfileFacts(emptySet(), OperatorLicenses.Declared(emptyList()), emptyList())
        val profiles = FlippingProfilePort(initial = null, next = declared)
        // 게이트는 프로필을 보고 판정한다 — 미선언이면 미달, 선언이면 충족. 첫 판정 직후 프로필이 바뀐다.
        val licenseGate =
            FakeLicenseGatePort { _ ->
                val verdict =
                    if (profiles.current(TEST_ACCOUNT) == null) {
                        LicenseVerdict.Ineligible(mapOf(RequirementGroupId.Ungrouped to emptySet()))
                    } else {
                        LicenseVerdict.Eligible(emptySet())
                    }
                profiles.flip()
                verdict
            }

        val result =
            useCase(
                SequenceStrategyReader(listOf(strategy())),
                listOf(first),
                licenseGate = licenseGate,
                profiles = profiles,
            ).list(TEST_ACCOUNT)

        // 첫 시도를 채택했다면 빈 목록(옛 프로필 → 미달)이다. 새 프로필의 판정만 나와야 한다.
        result.ids() shouldBe listOf(first.id)
        result.suggestions.single().license shouldBe LicenseVerdict.Eligible(emptySet())
        licenseGate.calledFor shouldBe listOf(first.id, first.id)
    }

    @Test
    fun `STR-07 — 다시 계산하는 동안에도 바뀌면 409 로 끝낸다(낡은 결과를 내지 않는다)`() {
        // 시도 1: 1 → 2(다름). 시도 2: 3 → 4(다름).
        val reader = SequenceStrategyReader((1..4).map { strategy(revision = it) })

        shouldThrow<StrategyChangedDuringComputationException> { useCase(reader, listOf(first)).list(TEST_ACCOUNT) }
    }

    @Test
    fun `면허 미달은 제안으로 만들 수 없다`() {
        shouldThrow<IllegalArgumentException> {
            Suggestion(first, LicenseVerdict.Ineligible(mapOf(RequirementGroupId.Ungrouped to emptySet())))
        }
    }

    /**
     * **cr M-3 — 거르기가 이 use case 에서도 실제로 넘어간다.** 평가 경로와 같은 사유다: 앞 판은
     * 넘긴 값을 적어 두기만 하고 읽지 않아, `attempt()` 의 인자를 전건 스캔으로 바꿔치워도 전건이
     * 초록이었다. 이 목록은 운영자가 화면에서 보는 자리라 좁히기가 사라지면 상한 압력도 함께 돌아온다.
     */
    @Test
    fun `cr M-3 — 전략에서 유도한 거르기를 원천에 넘긴다`() {
        val strategy = strategy()
        val source = FakeCandidateSource(listOf(first))

        useCaseWith(SequenceStrategyReader(listOf(strategy)), source).list(TEST_ACCOUNT)

        source.lastPrefilter.shapeOf() shouldBe candidatePrefilterFor(strategy).shapeOf()
        // 공허 방지 — 그 전략은 **좁히는** 전략이다.
        source.lastPrefilter.shapeOf().startsWith("Narrowed") shouldBe true
    }

    /** 음성 대조 — 감시 규칙이 없는 전략에서는 「아무 행도 없음」이 넘어간다(E-4ⓐ). */
    @Test
    fun `cr M-3 음성 대조 — 규칙 없는 전략은 아무 행도 없음이 넘어간다`() {
        val strategy = strategy(watched = false)
        val source = FakeCandidateSource(listOf(first))

        useCaseWith(SequenceStrategyReader(listOf(strategy)), source).list(TEST_ACCOUNT)

        source.lastPrefilter.shapeOf() shouldBe "AdmitsNothing"
    }

    /** 원천 대역을 직접 주는 조립 — 위 둘이 그 대역의 [FakeCandidateSource.lastPrefilter] 를 읽는다. */
    private fun useCaseWith(
        strategies: StrategyReader,
        source: FakeCandidateSource,
    ): ListSuggestionsUseCase =
        ListSuggestionsUseCase(
            strategies = strategies,
            profiles = SequenceProfilePort(listOf(null)),
            candidateSource = source,
            watchSubjects = FakeWatchSubjectPort(),
            licenseGate = FakeLicenseGatePort(),
            clock = FixedClock(),
        )
}
