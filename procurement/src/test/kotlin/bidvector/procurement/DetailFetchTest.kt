package bidvector.procurement

import bidvector.sharedkernel.NoticeRound
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/** 형태가 닫혀 있다(vr r4 L-6) — 술어가 아무 문자열이나 `Fetch` 로 감싸지 않는다. */
private const val TEST_KEY_HASH = "69319a9b03a9d88f35d363e669aff8ee6d36d64973c678594b5ab57b077bb7a6"

private val NOTICE_ID = NoticeId(NoticeNumber.of("20260101001"), NoticeRound.of("000"))
private val GATES =
    DetailFetchGates(
        ageGateHours = 24,
        recheckGateHours = 48,
        axisRetryLimit = 3,
        awardMethodPrefilter = KONEPS_AWARD_METHOD_PREFILTER,
    )
private val OPENED_AT = Instant.parse("2026-09-01T00:00:00Z")

/** 이 test 들의 축은 창 둘이다 — 제도 거르기는 「묻지 않았다」로 두어 기존 전이가 그대로 재진다. */
private val NOT_CONSULTED = InstitutionalAxis(AwardMethodAxis.NotConsulted, BusinessDivision.CONSTRUCTION)

/** 걸리는 축 — 공사 공고의 방법명이 소액수의견적이다. */
private val SMALL_SUM_AXIS =
    InstitutionalAxis(AwardMethodAxis.Named("소액수의견적"), BusinessDivision.CONSTRUCTION)

/** ⑪ COL-03 — 「무엇을 언제 조회할 가치가 있는가」라는 순수 술어. */
class DetailFetchTest {
    @Test
    fun `이미 저장된 공고는 AlreadyHeld 로 조회하지 않는다 — 상세 HTTP 호출 0회`() {
        val decision =
            decideDetailFetch(
                NOTICE_ID,
                TEST_KEY_HASH,
                alreadyHeld = true,
                openingObservedAt = null,
                lastCheckedAt = null,
                now = OPENED_AT,
                gates = GATES,
                institutionalAxis = NOT_CONSULTED,
            )

        decision shouldEqualDecision DetailFetchDecision.Skip(DetailFetchSkipReason.AlreadyHeld)
    }

    /**
     * M16/16A1 계약 갱신 ① — **「이미 받음」이 제도 사유보다 먼저다.** 이미 받은 축은 백오프가 아니라
     * 이어 돌기의 정상 결론이고 회계가 세지 않는다. 거르기를 앞에 두면 그 축들이 거르기 계수로 들어와
     * 계수가 **수집 이력에 따라** 달라진다.
     */
    @Test
    fun `이미 받은 축은 제도 사유보다 먼저 AlreadyHeld 다`() {
        val decision =
            decideDetailFetch(NOTICE_ID, TEST_KEY_HASH, true, OPENED_AT, null, OPENED_AT, GATES, SMALL_SUM_AXIS)

        decision shouldEqualDecision DetailFetchDecision.Skip(DetailFetchSkipReason.AlreadyHeld)
    }

    /**
     * **위 단언의 음성 대조**(cr r2 N-2 전수 · 실측 2026-12-05). 같은 입력에서 「이미 받음」만 끄면
     * 결말은 제도 사유다 — 그 값이 `Skip(AlreadyHeld)` 와 **다르다**는 것이 위 두 단언을 주장으로
     * 만든다. matcher 로 비교하던 앞 판에서는 이 입력도 `Skip(AlreadyHeld)` 와 「같다」로 통과했다
     * (`shouldBe` 초록 · `==` 거짓). 그래서 이 축의 비교는 [shouldEqualDecision] 을 지난다.
     */
    @Test
    fun `이미 받지 않은 제도 거르기 축은 AlreadyHeld 가 아니다`() {
        val decision =
            decideDetailFetch(NOTICE_ID, TEST_KEY_HASH, false, OPENED_AT, null, OPENED_AT, GATES, SMALL_SUM_AXIS)

        (decision == DetailFetchDecision.Skip(DetailFetchSkipReason.AlreadyHeld)) shouldBe false
        val skip = decision.shouldBeInstanceOf<DetailFetchDecision.Skip>()
        skip.reason.shouldBeInstanceOf<DetailFetchSkipReason.InstitutionallyExcluded>()
    }

    /**
     * M16/16A1 계약 갱신 ① — **제도 사유가 두 창보다 먼저다.** 창은 「아직 부를 때가 아니다」라는 일시적
     * 사실이고 제도 사유는 영구적이다. 창이 먼저 발화하면 영구 사실이 일시 사유로 계수되어, 운영자가
     * 「기다리면 받는다」로 읽는다.
     */
    @Test
    fun `제도 사유는 age-gate 미만이어도 InstitutionallyExcluded 다`() {
        val now = OPENED_AT.plus(Duration.ofHours(1))

        val decision =
            decideDetailFetch(NOTICE_ID, TEST_KEY_HASH, false, OPENED_AT, null, now, GATES, SMALL_SUM_AXIS)

        decision shouldBe
            DetailFetchDecision.Skip(
                DetailFetchSkipReason.InstitutionallyExcluded(InstitutionalExclusion.SMALL_SUM_QUOTE),
            )
    }

    @Test
    fun `제도 사유는 recheck-gate 미만이어도 InstitutionallyExcluded 다`() {
        val lastChecked = OPENED_AT.plus(Duration.ofHours(30))
        val now = lastChecked.plus(Duration.ofHours(10))

        val decision =
            decideDetailFetch(NOTICE_ID, TEST_KEY_HASH, false, OPENED_AT, lastChecked, now, GATES, SMALL_SUM_AXIS)

        decision shouldBe
            DetailFetchDecision.Skip(
                DetailFetchSkipReason.InstitutionallyExcluded(InstitutionalExclusion.SMALL_SUM_QUOTE),
            )
    }

    @Test
    fun `age-gate 미만 경과는 AgeGateNotPassed 로 건너뛴다`() {
        val now = OPENED_AT.plus(Duration.ofHours(23))

        val decision = decideDetailFetch(NOTICE_ID, TEST_KEY_HASH, false, OPENED_AT, null, now, GATES, NOT_CONSULTED)

        decision.shouldBeInstanceOf<DetailFetchDecision.Skip>()
        decision.reason.shouldBeInstanceOf<DetailFetchSkipReason.AgeGateNotPassed>()
    }

    @Test
    fun `age-gate 를 넘긴 뒤 정확히 Fetch 다`() {
        val now = OPENED_AT.plus(Duration.ofHours(24))

        val decision = decideDetailFetch(NOTICE_ID, TEST_KEY_HASH, false, OPENED_AT, null, now, GATES, NOT_CONSULTED)

        decision shouldBe DetailFetchDecision.Fetch(NOTICE_ID, TEST_KEY_HASH)
    }

    @Test
    fun `recheck-gate 미만이면 다음 창까지 RecheckGateNotPassed 다`() {
        val lastChecked = OPENED_AT.plus(Duration.ofHours(30))
        val now = lastChecked.plus(Duration.ofHours(10))

        val decision =
            decideDetailFetch(NOTICE_ID, TEST_KEY_HASH, false, OPENED_AT, lastChecked, now, GATES, NOT_CONSULTED)

        decision.shouldBeInstanceOf<DetailFetchDecision.Skip>()
        decision.reason.shouldBeInstanceOf<DetailFetchSkipReason.RecheckGateNotPassed>()
    }

    @Test
    fun `recheck-gate 를 넘기면 다시 Fetch 다`() {
        val lastChecked = OPENED_AT.plus(Duration.ofHours(30))
        val now = lastChecked.plus(Duration.ofHours(48))

        val decision =
            decideDetailFetch(NOTICE_ID, TEST_KEY_HASH, false, OPENED_AT, lastChecked, now, GATES, NOT_CONSULTED)

        decision shouldBe DetailFetchDecision.Fetch(NOTICE_ID, TEST_KEY_HASH)
    }

    @Test
    fun `Fetch 는 internal 생성자다 — 이 술어 밖에서 조립할 수 없다(우회 8, 컴파일 시점 확인은 procurement 모듈 밖 test 몫)`() {
        val decision = decideDetailFetch(NOTICE_ID, TEST_KEY_HASH, false, null, null, OPENED_AT, GATES, NOT_CONSULTED)

        decision shouldBe DetailFetchDecision.Fetch(NOTICE_ID, TEST_KEY_HASH)
    }

    @Test
    fun `DetailFetchGates 는 음수 시간을 거부한다`() {
        io.kotest.assertions.throwables.shouldThrow<IllegalArgumentException> {
            DetailFetchGates(-1, 0, axisRetryLimit = 3, awardMethodPrefilter = KONEPS_AWARD_METHOD_PREFILTER)
        }
    }

    /**
     * cr r4 ④ — 재호출 상한의 하한을 **정책이 서는 시점**에 본다. 0 은 첫 일시 실패로 그 축을 영구히
     * 버리는 값이라 정책으로 둘 수 없고, 여기서 막으면 잘못된 상한으로 **호출이 한 번도 나가지 않는다**
     * (읽는 자리에 두면 그 앞의 배선·표본 선택이 이미 돌아 있다).
     */
    @Test
    fun `DetailFetchGates 는 재호출 상한 0 을 거부한다 — 정책이 서는 시점에`() {
        io.kotest.assertions.throwables.shouldThrow<IllegalArgumentException> {
            DetailFetchGates(24, 48, axisRetryLimit = 0, awardMethodPrefilter = KONEPS_AWARD_METHOD_PREFILTER)
        }
    }
}

/**
 * D-3B2-5 (a) — COL-04 「업종제한 플래그 N → 서브콜 0회」의 순수 술어.
 *
 * **M17/17I D-3** — 입력이 `Boolean` 에서 [IndustryRestrictionAxis] **선언**으로 바뀌었다.
 * 그 칸(`indstrytyLmtYn`)은 **등재 전에 수집한 공고에는 없고**(등재는 P-17 · 2026-12-04), 불리언에는
 * 「모름」을 담을 자리가 없다 — 담지 못하면 호출부가 `false`·`true` 중 하나를 고르게 되고 그것이
 * 곧 모름을 제외(또는 전수 조회)로 **조용히 접는** 자리다. 거르는 갈래는 **하나뿐**이다.
 */
class DecideQualificationFetchTest {
    @Test
    fun `업종제한 없음이 선언되면 NoRestriction 으로 조회하지 않는다`() {
        val decision = decideQualificationFetch(NOTICE_ID, IndustryRestrictionAxis.NotRestricted)

        decision shouldBe QualificationFetchDecision.Skip(QualificationFetchSkipReason.NoRestriction)
    }

    @Test
    fun `업종제한 있음이 선언되면 Fetch 다`() {
        val decision = decideQualificationFetch(NOTICE_ID, IndustryRestrictionAxis.Restricted)

        decision shouldBe QualificationFetchDecision.Fetch(NOTICE_ID)
    }

    /**
     * 오늘의 값이다 — 그 칸을 **수집한 적이 없다**. fail-open 방향이 **쿼터를 쓰는 쪽**이고 판정을
     * 틀리는 쪽이 아니다. 「모름」을 [IndustryRestrictionAxis.NotRestricted] 로 접으면 전 공고의
     * 요건 수집이 조용히 0 이 되고, 그것은 17F 가 실측한 **지금 상태와 구별되지 않는다**.
     */
    @Test
    fun `수집한 적이 없으면 거르지 않는다 — 모름은 제외가 아니다`() {
        val decision = decideQualificationFetch(NOTICE_ID, IndustryRestrictionAxis.NotCollected)

        decision shouldBe QualificationFetchDecision.Fetch(NOTICE_ID)
    }

    /**
     * 칸이 비어 있는 것은 **「제한 없음」이 아니다.** 이 갈래가 타입에 있어야 그 칸을 등재하는
     * 뒷날의 slice(`OPEN-17I-RESTRICTION-FLAG-READ`)가 빈 값을
     * [IndustryRestrictionAxis.NotRestricted] 로 넘길 수 없다 — 넘기면 **빈 칸이 공고를 거른다**.
     */
    @Test
    fun `칸이 비어 있어도 거르지 않는다`() {
        val decision = decideQualificationFetch(NOTICE_ID, IndustryRestrictionAxis.NoFlag)

        decision shouldBe QualificationFetchDecision.Fetch(NOTICE_ID)
    }

    @Test
    fun `Fetch 는 internal 생성자다 — 이 술어 밖에서 조립할 수 없다(컴파일 시점 확인은 procurement 모듈 밖 test 몫)`() {
        val decision = decideQualificationFetch(NOTICE_ID, IndustryRestrictionAxis.Restricted)

        val fetch = decision.shouldBeInstanceOf<QualificationFetchDecision.Fetch>()
        fetch.noticeId shouldBe NOTICE_ID
    }
}

/**
 * **등식을 `==` 로 잰다**(cr r2 N-2 전수 · 실측 2026-12-05). matcher 로 비교하면 「속성 없는
 * `data object` 를 감싼 data class」의 하위형 차이를 보지 못한다 — 같은 입력에서 `shouldBe` 는
 * 통과하고 `==` 는 거짓이었다(실제 `Skip(InstitutionallyExcluded(…))` · 기대 `Skip(AlreadyHeld)`).
 * `DetailFetchSkipReason` 이 바로 그 꼴이다(`AlreadyHeld` 는 속성이 없고 형제 셋은 data class).
 * 같은 사유의 짝이 adapters test 에도 있고(`shouldEqualValue`) 모듈 경계 때문에 자리가 나뉜다.
 *
 * **같은 파일의 `Skip(NoRestriction)` 단언들은 왜 `shouldBe` 로 족한가**(cr r3 R3-4). 그 꼴도
 * 「속성 없는 `data object` 를 감싼 data class」인데 공허하지 않은 **유일한 사유**는
 * [QualificationFetchSkipReason] 의 멤버가 `NoRestriction` **하나**뿐이어서 섞일 형제가 없다는
 * 것이다 — 공허는 **다른 하위형이 같다고 통과하는** 일이고 하위형이 하나면 그 일이 없다.
 * 그 sealed 에 둘째 사유가 생기는 날 그 단언들이 **조용히** 공허해진다. 그때는 이 함수의 꼴로
 * 옮긴다(`==` + 음성 대조). 지금 그쪽을 옮기지 않는 이유는 `shouldBe` 의 진단 메시지를 잃기
 * 때문이고, 그 교환은 섞일 형제가 생길 때 값이 생긴다.
 */
private infix fun DetailFetchDecision.shouldEqualDecision(expected: DetailFetchDecision) {
    withClue("actual=$this\nexpected=$expected") { (this == expected) shouldBe true }
}
