package bidvector.adapters.requirement

import bidvector.procurement.CollectionAccounting
import bidvector.procurement.CollectionDropReason
import bidvector.procurement.DocumentSourcePort
import bidvector.procurement.IndustryRestrictionAxis
import bidvector.procurement.PageCursor
import bidvector.procurement.QualificationFetchDecision
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceBatch
import bidvector.procurement.TruncationCause
import bidvector.procurement.decideQualificationFetch
import bidvector.qualification.RequirementCollection
import bidvector.qualification.RequirementSourceField
import bidvector.workflow.collection.RequirementFetchOutcome
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test

/**
 * **원천이 「답했다」고 말할 수 있는 조건**(M17/17I — Codex r1 high · verifier r1 F-3).
 *
 * 이 class 의 판단 하나가 요건 표에 **영구히** 남는다: `Answered` 로 적힌 공고는 다음 run 의 후보가
 * 아니다(이어 돌기 술어가 「저장된 것이 있는가」 하나다). 그래서 **잃은 행이 있는 응답을 완결로
 * 적으면** 그 공고의 요구 집합이 조용히 느슨해지고 — 그룹 안이 AND 라 — 가짜 `Eligible` 쪽으로
 * 기운다. 앞 판은 쿼터·backoff·절단 셋만 보고 **항목 회계**(`dropped`·`duplicate`·원천 총수)를
 * 보지 않았고, 이 class 를 부르는 test 가 **하나도 없었다**.
 *
 * 세 갈래를 **각각** 잰다(실제 0 건 · 전부 탈락 · 일부 탈락). 네 번째 축은 응답이 **요청한 공고의
 * 것인가**다 — 다른 차수의 행을 그 공고의 요건으로 적으면 정정 전 요건이 정정 후 공고에 붙는다.
 */
class KonepsRequirementSourceTest {
    @Test
    fun `실제 0 건은 요건 없음으로 적는다`() {
        val outcome = collect(items = emptyList(), sourceTotal = 0)

        outcome.answeredCollection() shouldBe RequirementCollection.Collected(emptyList())
    }

    @Test
    fun `항목이 전부 탈락한 배치는 요건 없음이 아니다`() {
        val outcome = collect(items = emptyList(), sourceTotal = 1, dropped = 1)

        outcome.answeredCollection() shouldBe RequirementCollection.CollectionFailed
    }

    @Test
    fun `일부 행만 탈락한 배치도 완결이 아니다 — 남은 행만 적지 않는다`() {
        val outcome = collect(items = listOf(parsedObservation()), sourceTotal = 2, dropped = 1)

        outcome.answeredCollection() shouldBe RequirementCollection.CollectionFailed
    }

    @Test
    fun `중복으로 접힌 행이 있으면 완결이 아니다`() {
        val outcome = collect(items = listOf(parsedObservation()), sourceTotal = 2, duplicate = 1)

        outcome.answeredCollection() shouldBe RequirementCollection.CollectionFailed
    }

    @Test
    fun `원천이 말한 총수와 받은 수가 다르면 적지 않는다 — 다음 run 이 다시 집는다`() {
        val outcome = collect(items = listOf(parsedObservation()), sourceTotal = 3)

        outcome.shouldBeInstanceOf<RequirementFetchOutcome.SourceUnavailable>()
    }

    @Test
    fun `탈락도 중복도 없는 한 행은 그대로 적는다 — 완결 술어가 넓지 않다`() {
        val outcome = collect(items = listOf(parsedObservation()), sourceTotal = 1)

        outcome.answeredCollection() shouldBe
            RequirementCollection.Collected(
                listOf(
                    parsedRequirementRow(
                        serialNo = "000001",
                        groupNo = "001",
                        sourceField = RequirementSourceField.LcnsLmtNm,
                        licenseNames = listOf("토목공사업"),
                    ),
                ),
            )
    }

    /**
     * **쪽이 남은 배치는 답이 아니다**(cr r2 N-4). 이 입력은 회계가 깨끗하다 — 거절 0 · 절단 없음 ·
     * 총수 = 받은 수. 결말을 가르는 것이 `next` 접속사 하나뿐이라, 그것이 죽은 코드가 아니라 **재는
     * 축**임을 이 test 가 든다. 오늘의 생산자는 절단 없이 cursor 를 내지 않으므로(그 함의는 어댑터
     * KDoc 에 적혀 있다) 이 꼴은 **생산자가 바뀌는 날**의 것이다 — 그날 이 술어가 넓어지면 쪽 크기
     * 999 를 넘긴 공고의 요건이 **일부만 영구히** 적힌다.
     */
    @Test
    fun `쪽이 남은 배치는 완결이 아니다 — 절단 깃발이 없어도`() {
        val outcome = collect(items = listOf(parsedObservation()), sourceTotal = 1, next = PageCursor("2"))

        outcome.shouldBeInstanceOf<RequirementFetchOutcome.SourceUnavailable>().cause shouldBe null
    }

    @Test
    fun `쿼터 초과는 적지 않는다`() {
        val outcome = collect(items = emptyList(), sourceTotal = 0, quotaExceeded = 1)

        outcome.shouldBeInstanceOf<RequirementFetchOutcome.SourceUnavailable>()
    }

    @Test
    fun `절단된 배치는 적지 않고 사유를 나른다`() {
        val outcome = collect(items = emptyList(), sourceTotal = 9, truncationCause = TruncationCause.QuotaExhausted)

        outcome.shouldBeInstanceOf<RequirementFetchOutcome.SourceUnavailable>().cause shouldBe
            TruncationCause.QuotaExhausted
    }

    @Test
    fun `응답이 다른 차수의 행을 주면 그 공고의 요건으로 적지 않는다`() {
        val outcome =
            collect(
                items = listOf(parsedObservation(noticeRound = "000")),
                sourceTotal = 1,
                requested = requirementNoticeId(round = "001"),
            )

        outcome.shouldBeInstanceOf<RequirementFetchOutcome.ResponseMismatched>()
    }

    @Test
    fun `응답이 다른 공고의 행을 주면 적지 않는다`() {
        val outcome =
            collect(
                items = listOf(parsedObservation(noticeNumber = "20261201999")),
                sourceTotal = 1,
            )

        outcome.shouldBeInstanceOf<RequirementFetchOutcome.ResponseMismatched>()
    }

    @Test
    fun `등식은 Kotlin equals 로 잰다 — 중첩 sealed 타입 차이를 보는 비교다`() {
        val collected: RequirementFetchOutcome =
            RequirementFetchOutcome.Answered(RequirementCollection.Collected(emptyList()))
        val failed: RequirementFetchOutcome =
            RequirementFetchOutcome.Answered(RequirementCollection.CollectionFailed)

        // 이 둘이 같다고 나는 비교(matcher 의 data class 경로)로는 이 class 의 단언이 **전부 공허하다**.
        (collected == failed) shouldBe false
    }

    @Test
    fun `요청한 공고·차수의 행은 대조를 지난다 — 대조가 넓지 않다`() {
        val outcome =
            collect(
                items = listOf(parsedObservation(noticeRound = "001")),
                sourceTotal = 1,
                requested = requirementNoticeId(round = "001"),
            )

        outcome.shouldBeInstanceOf<RequirementFetchOutcome.Answered>()
    }
}

/**
 * **답한 응답의 수집 값만 꺼내 비교한다** — `Answered(…) shouldBe Answered(…)` 로 적지 않는 이유가
 * 실측이다(kotest 6.2.4): 두 `Answered` 의 `collection` 이 **다른 sealed subtype** 이면 그 비교가
 * **통과한다**(`Collected(rows=[])` 대 `CollectionFailed` 가 같다고 났다 · 같은 run 의 통제군
 * `"A" shouldBe "B"` 는 붉었다). 꺼내서 **top-level 로** 비교하면 그 차이가 보인다(같은 run 에서
 * 변환 test 의 같은 쌍이 붉었다). 그래서 이 class 의 등식은 전부 이 꼴을 지난다.
 */
private fun RequirementFetchOutcome.answeredCollection(): RequirementCollection =
    shouldBeInstanceOf<RequirementFetchOutcome.Answered>().collection

private fun parsedObservation(
    serialNo: String = "000001",
    noticeNumber: String = REQUIREMENT_NOTICE_NUMBER,
    noticeRound: String = REQUIREMENT_NOTICE_ROUND,
): RawNoticeObservation =
    requirementRow(
        serialNo = serialNo,
        groupNo = "001",
        licenseName = "토목공사업",
        noticeNumber = noticeNumber,
        noticeRound = noticeRound,
    )

@Suppress("LongParameterList")
private fun collect(
    items: List<RawNoticeObservation>,
    sourceTotal: Int?,
    dropped: Int = 0,
    duplicate: Int = 0,
    quotaExceeded: Int = 0,
    truncationCause: TruncationCause? = null,
    next: PageCursor? = null,
    requested: bidvector.procurement.NoticeId = requirementNoticeId(),
): RequirementFetchOutcome {
    val accounting =
        CollectionAccounting(
            received = items.size + dropped + duplicate,
            normalized = items.size,
            duplicate = duplicate,
            dropped = dropped,
            dropReasons =
                if (dropped == 0) {
                    emptyMap()
                } else {
                    mapOf(CollectionDropReason.CollectionMissingNoticeNumber to dropped)
                },
            sourceTotal = sourceTotal,
            pagesFetched = 1,
            truncated = truncationCause != null,
            unknownFields = 0,
            truncationCause = truncationCause,
            quotaExceeded = quotaExceeded,
        )
    val documents =
        object : DocumentSourcePort {
            override fun fetchQualificationText(
                evidence: QualificationFetchDecision.Fetch,
            ): SourceBatch<RawNoticeObservation> =
                SourceBatch(items, accounting, next = next, observedAt = REQUIREMENT_OBSERVED_AT)
        }
    val evidence = decideQualificationFetch(requested, IndustryRestrictionAxis.Restricted)
    check(evidence is QualificationFetchDecision.Fetch) { "조회 가치 술어가 Fetch 를 내지 않았다" }
    return KonepsRequirementSource(documents, REQUIREMENT_CONTRACTS).collect(evidence)
}
