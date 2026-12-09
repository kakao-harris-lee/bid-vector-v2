package bidvector.adapters.persistence

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * **존재 가드의 전수**(M18/18D · 팀장 지시 2026-12-10) — 열 묶음의 **모든 칸**이 가드에 들었는지를 잰다.
 * DB·시계가 없는 순수 test 다.
 *
 * ## 왜 칸마다 단언을 적지 않는가
 *
 * 칸마다 적으면 그 목록이 **또 하나의 손 열거**가 되고, 새 열이 생겼을 때 가드와 그 목록을 **둘 다**
 * 빠뜨릴 수 있다(`OPEN-3H-MERGE-GUARD-TESTS` 가 가리킨 꼴). 그래서 **묶음 전체를 한 값으로 비교**한다 —
 * data class 의 `equals` 가 칸 전수를 보므로, 가드에서 **열 하나를 빼면 그 비교가 깨진다**. 새 열이
 * 생기면 생성자가 바뀌어 이 test 가 컴파일에서 먼저 멈추고, 그 자리에서 사람이 값을 넣게 된다.
 *
 * ## 두 방향을 따로 잰다
 *
 * 한 방향만 재면 **반쪽 가드**가 지나간다: 「유입을 쓴다」만 재면 기존을 지우는 판이 초록이고,
 * 「기존을 지킨다」만 재면 유입을 버리는 판이 초록이다.
 */
class NoticeRowMergeGuardTest {
    private val briefingAt = Instant.parse("2026-12-15T05:00:00Z")

    private val filledFacts =
        NoticeFactColumns(
            constructionSiteRegion = "서울특별시 강남구",
            awardMethodName = "적격심사제",
            briefingAt = briefingAt,
            briefingPlace = "강남구청 3층",
            noticeDetailUrl = "https://example.test/a",
            observed = true,
        )

    private val emptyFacts =
        NoticeFactColumns(
            constructionSiteRegion = null,
            awardMethodName = null,
            briefingAt = null,
            briefingPlace = null,
            noticeDetailUrl = null,
            observed = false,
        )

    private val filledAgencies =
        AgencyColumns(
            demandCode = "1234567",
            demandName = "수요기관",
            noticeCode = "7654321",
            noticeName = "공고기관",
        )

    private val emptyAgencies =
        AgencyColumns(demandCode = null, demandName = null, noticeCode = null, noticeName = null)

    /**
     * 유입이 비어 있으면 **칸 전수**가 기존 값으로 남는다. 가드에서 열 하나를 빼면 그 칸이 `null` 로
     * 내려와 이 비교가 깨진다(표지는 논리합이라 `false` 유입에도 참으로 남는다).
     */
    @Test
    fun `유입이 비면 공고 사실 칸 전수가 기존 값으로 남는다`() {
        filledFacts.keepingAbsentIn(emptyFacts) shouldBe filledFacts
    }

    /** 반대 방향 — 기존이 비어 있으면 **칸 전수**가 유입 값으로 선다(유입을 버리는 판이 초록이 되지 않게). */
    @Test
    fun `기존이 비면 공고 사실 칸 전수가 유입 값으로 선다`() {
        emptyFacts.keepingAbsentIn(filledFacts) shouldBe filledFacts
    }

    /**
     * **표지만 존재 가드가 아니라 논리합이다**(D-10) — 「공고 목록 관측으로 쓰인 적이 있다」는 한 번 서면
     * 내려가지 않는다. 위 둘은 표지가 한쪽에서만 참인 판을 보므로, **둘 다 참**과 **둘 다 거짓**을 여기서
     * 따로 잰다(논리합을 논리곱이나 「유입이 이긴다」로 바꾸는 변이가 붉어야 한다).
     */
    @Test
    fun `표지는 논리합이다 — 한쪽만 참이어도 참이고 둘 다 거짓일 때만 거짓이다`() {
        filledFacts.keepingAbsentIn(filledFacts).observed shouldBe true
        emptyFacts.keepingAbsentIn(emptyFacts).observed shouldBe false
        filledFacts.keepingAbsentIn(emptyFacts).observed shouldBe true
        emptyFacts.keepingAbsentIn(filledFacts).observed shouldBe true
    }

    /** 기관 넷도 **같은 규칙**이다(같은 자리에서 같은 꼴로 묶었으니 같은 자리에서 잰다). */
    @Test
    fun `기관 넷도 두 방향 전수가 선다`() {
        filledAgencies.keepingAbsentIn(emptyAgencies) shouldBe filledAgencies
        emptyAgencies.keepingAbsentIn(filledAgencies) shouldBe filledAgencies
    }
}
