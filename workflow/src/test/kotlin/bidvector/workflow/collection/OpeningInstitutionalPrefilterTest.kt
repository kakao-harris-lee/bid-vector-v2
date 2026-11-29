package bidvector.workflow.collection

import bidvector.procurement.AwardMethodAxis
import bidvector.procurement.AwardMethodSource
import bidvector.procurement.BusinessDivision
import bidvector.procurement.InstitutionalExclusion
import bidvector.procurement.NoticeId
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

private const val NOTICE_DAY = "2026-06-17"
private const val SLOT_ROWS = 4
private const val CONSTRUCTION_AXES = 4
private const val SERVICE_AXES = 3

private const val SMALL_SUM = "소액수의견적-소액수의견적(2인 이상 견적)"
private const val SME = "중소기업자간 경쟁물품 계약이행능력심사"
private const val NEGOTIATED = "협상에 의한 계약"
private const val QUALIFICATION = "적격심사제-추정가격이 4억원 미만"

/**
 * M16/16A1 — 상세 부채꼴의 제도 거르기가 **호출과 계수**에서 어떻게 보이는가.
 *
 * 술어 자신(어휘·순서·물품 제한)은 `procurement` 의 `AwardMethodPrefilterTest` 가 잰다. 여기서 재는
 * 것은 ① 꺼지면 거동이 그대로다 ② 켜지면 걸린 공고의 상세 호출이 0 이다 ③ 켜진 실행은 표본을
 * **한 번** 묻는다 ④ 계수가 **둘**(공고 단위 사유별 · 축 단위)이고 회계 칸에도 실린다 ⑤ 「모름」 둘은
 * 거르지 않는다 ⑥ 표본과 표본틀은 그대로다.
 */
class OpeningInstitutionalPrefilterTest {
    @Test
    fun `꺼진 실행은 전 공고의 상세를 부르고 계수가 0 이다`() {
        val fixture = fixtureWith(AwardMethodLookup.Disabled)

        val report = fixture.run()

        report.prefilter shouldBe InstitutionalPrefilterState.NOT_CONSULTED
        report.skipped.institutionalNotices shouldBe emptyMap()
        report.skipped.institutionalAxes shouldBe 0
        fixture.construction.reservePriceCalls shouldHaveSize SLOT_ROWS
        fixture.service.reservePriceCalls shouldHaveSize SLOT_ROWS
    }

    /** 왕복은 실행마다 **하나**다 — 공고마다 물으면 그 수가 표본 크기만큼 늘어난다. */
    @Test
    fun `켜진 실행은 표본 전체를 한 번만 묻는다`() {
        val source = RecordingAwardMethodSource()
        val fixture = fixtureWith(AwardMethodLookup.Enabled(source))

        fixture.run()

        source.calls shouldBe 1
        source.asked shouldHaveSize SLOT_ROWS * 2
    }

    @Test
    fun `켜진 실행은 걸린 공고의 상세 축을 하나도 부르지 않는다`() {
        val fixture = fixtureWith(shapedLookup { names -> names })

        val report = fixture.run()

        report.prefilter shouldBe InstitutionalPrefilterState.CONSULTED
        // 업무마다 넷 가운데 셋이 걸린다(1 소액수의 · 2 중소기업자간 · 3 협상) — 4 만 적격심사다.
        fixture.construction.reservePriceCalls shouldHaveSize 1
        fixture.construction.openingCompleteCalls shouldHaveSize 1
        fixture.construction.formulaACalls shouldHaveSize 1
        fixture.service.reservePriceCalls shouldHaveSize 1
        fixture.service.openingCompleteCalls shouldHaveSize 1
        // A값은 공사만 부른다 — 거르기가 그 규칙을 바꾸지 않는다.
        fixture.service.formulaACalls shouldHaveSize 0
    }

    /** 계수는 **둘**이다 — 공고 단위 사유별 수와 축 단위 수. 공고 하나가 축 셋·넷을 건너뛴다. */
    @Test
    fun `사유별 공고 수와 축 수를 따로 세고 회계 칸에도 싣는다`() {
        val fixture = fixtureWith(shapedLookup { names -> names })

        val report = fixture.run()

        report.skipped.institutionalNotices shouldBe
            mapOf(
                InstitutionalExclusion.SMALL_SUM_QUOTE to 2,
                InstitutionalExclusion.SME_COMPETITION_SCREENING to 2,
                InstitutionalExclusion.NOT_QUALIFICATION_SCREENING to 2,
            )
        report.skipped.institutionalAxes shouldBe 3 * CONSTRUCTION_AXES + 3 * SERVICE_AXES
        // 회계 칸에도 실린다 — 「수집이 줄었는데 오류는 0」이 되지 않는다.
        fixture.backoffSkipped() shouldBe report.skipped.institutionalAxes
        // 창 둘의 계수와 섞이지 않는다.
        report.skipped.ageGate shouldBe 0
        report.skipped.recheckGate shouldBe 0
    }

    /** 우회 ⓐ — 「행이 없다」와 「방법명이 없다」는 다른 사실이고 **둘 다** 거르지 않는다. */
    @Test
    fun `행이 없거나 방법명이 없는 공고는 거르지 않는다`() {
        val fixture =
            fixtureWith(
                shapedLookup { names ->
                    names
                        // 1 번은 포트가 답하지 못한 모양 — 부르는 쪽이 「행 없음」으로 읽는다.
                        .filterKeys { !it.number.value.endsWith("0001") }
                        // 2 번은 행은 있고 방법명이 없다.
                        .mapValues { (id, axis) ->
                            if (id.number.value.endsWith("0002")) AwardMethodAxis.NoMethodName else axis
                        }
                },
            )

        val report = fixture.run()

        // 1·2·4 번은 상세가 나갔고 3 번(협상)만 걸렸다.
        fixture.construction.reservePriceCalls shouldHaveSize 3
        fixture.service.reservePriceCalls shouldHaveSize 3
        report.skipped.institutionalNotices shouldBe
            mapOf(InstitutionalExclusion.NOT_QUALIFICATION_SCREENING to 2)
    }

    /** 표본은 그대로다(D-16A1-2) — 거르기는 상세 부채꼴에서만 일어난다. */
    @Test
    fun `표본과 표본틀은 거르기와 무관하다`() {
        val off = fixtureWith(AwardMethodLookup.Disabled).run()

        val on = fixtureWith(shapedLookup { names -> names }).run()

        on.sample.selected shouldBe off.sample.selected
        on.frameSize shouldBe off.frameSize
        on.halted shouldBe null
        on.sampleUnseen shouldBe off.sampleUnseen
    }

    private fun fixtureWith(lookup: AwardMethodLookup): OpeningFixture =
        OpeningFixture(sampleSize = SLOT_ROWS * 2, awardMethods = lookup).apply {
            listRows(BusinessDivision.CONSTRUCTION, NOTICE_DAY, SLOT_ROWS)
            listRows(BusinessDivision.SERVICE, NOTICE_DAY, SLOT_ROWS)
        }

    private fun shapedLookup(
        shape: (Map<NoticeId, AwardMethodAxis>) -> Map<NoticeId, AwardMethodAxis>,
    ): AwardMethodLookup = AwardMethodLookup.Enabled(ShapedAwardMethodSource(shape))
}

/** 물어본 공고와 왕복 수를 기록만 하는 포트 — 전 공고가 적격심사라 아무것도 걸리지 않는다. */
private class RecordingAwardMethodSource : AwardMethodSource {
    val asked = mutableListOf<NoticeId>()
    var calls = 0
        private set

    override fun awardMethodsOf(noticeIds: Collection<NoticeId>): Map<NoticeId, AwardMethodAxis> {
        calls++
        asked += noticeIds
        return noticeIds.associateWith { AwardMethodAxis.Named(QUALIFICATION) }
    }
}

/**
 * 순번 끝자리 → 방법명. 1 소액수의 · 2 중소기업자간 · 3 협상(적격심사 아님) · 4 적격심사. [shape] 가
 * 그 답을 한 번 더 비틀어 「행 없음」·「방법명 없음」 판을 만든다.
 */
private class ShapedAwardMethodSource(
    private val shape: (Map<NoticeId, AwardMethodAxis>) -> Map<NoticeId, AwardMethodAxis>,
) : AwardMethodSource {
    override fun awardMethodsOf(noticeIds: Collection<NoticeId>): Map<NoticeId, AwardMethodAxis> =
        shape(noticeIds.associateWith { id -> AwardMethodAxis.Named(nameFor(id)) })

    private fun nameFor(id: NoticeId): String =
        when {
            id.number.value.endsWith("0001") -> SMALL_SUM
            id.number.value.endsWith("0002") -> SME
            id.number.value.endsWith("0003") -> NEGOTIATED
            else -> QUALIFICATION
        }
}
