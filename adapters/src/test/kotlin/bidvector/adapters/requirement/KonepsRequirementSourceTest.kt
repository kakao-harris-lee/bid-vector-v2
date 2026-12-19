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
import bidvector.workflow.collection.RequirementMainFields
import io.kotest.matchers.collections.shouldHaveSize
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

    @Test
    fun `주력분야는 요건과 나란한 덧붙임으로 낸다 — 판정 컬렉션에는 싣지 않는다`() {
        val outcome =
            collect(
                items =
                    listOf(
                        requirementRow(
                            serialNo = "000001",
                            groupNo = "001",
                            licenseName = "토목공사업",
                            permittedIndustries = "토목시설물축조업",
                            mainFields = "[1^조경식재공사]",
                        ),
                    ),
                sourceTotal = 1,
            )

        outcome.shouldBeInstanceOf<RequirementFetchOutcome.Answered>().mainFields.values shouldBe
            listOf("[1^조경식재공사]", "[1^조경식재공사]")
        outcome.answeredCollection().shouldBeInstanceOf<RequirementCollection.Collected>().rows shouldHaveSize 2
    }

    @Test
    fun `수집 실패의 주력분야 덧붙임은 비어 있다`() {
        val outcome = collect(items = emptyList(), sourceTotal = 1, dropped = 1)

        outcome.shouldBeInstanceOf<RequirementFetchOutcome.Answered>().mainFields.values shouldBe emptyList()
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

    /**
     * **총수 부재는 완결이 아니다**(수정 라운드 3 · Codex r2 high). 성공 봉투가 `totalCount` 를
     * 싣지 않으면 「받은 것이 전부인가」를 **아무도 말하지 않은** 상태다 — 그것을 0 건 완결로 적으면
     * 그 공고는 다음 run 의 후보에서 빠지고 그 거짓이 영구히 남는다. 앞 판은 `sourceTotal == null` 을
     * 통과 사유로 **명시**해 명시적 `totalCount=0` 과 **같은 값**을 냈다.
     *
     * 문서화된 데이터 없음(`03`)은 이 꼴이 아니다 — 그 분기는 어댑터가 총수 `0` 을 적는다
     * (`recordNoData`), 그래서 아래 「실제 0 건」과 같은 자리로 온다. 그 사실은 어댑터 test 가 든다.
     */
    @Test
    fun `원천 총수를 말하지 않은 성공 응답은 적지 않는다 — 다음 run 이 다시 집는다`() {
        val outcome = collect(items = emptyList(), sourceTotal = null)

        outcome.shouldBeInstanceOf<RequirementFetchOutcome.SourceUnavailable>().cause shouldBe null
    }

    /**
     * **쿼터가 바닥난 날의 꼴**(r1 Codex high · vr r1 F-3 이 세운 주장 — 수정 라운드 3 에서 fixture 를
     * 실제 꼴로 바꿨다). 쿼터 소진은 절단이고, 절단은 사유와 깃발을 남기며 성공 쪽이 없으므로 총수도
     * 없다. 그 run 에서 항목 0 을 「요건 없음」으로 적으면 전 공고가 「면허 제한 없음」이 되고 그
     * 거짓은 영구다.
     *
     * 앞 판의 fixture 는 `quotaExceeded=1` 에 **총수 0 과 절단 없음**을 함께 줘 실제로는 오지 않는
     * 꼴을 재고 있었고, 그 자리가 아래 「재시도 전 429」를 버리는 술어를 떠받쳤다.
     */
    @Test
    fun `쿼터 초과는 적지 않는다`() {
        val outcome =
            collect(
                items = emptyList(),
                sourceTotal = null,
                quotaExceeded = 1,
                truncationCause = TruncationCause.QuotaExhausted,
            )

        outcome.shouldBeInstanceOf<RequirementFetchOutcome.SourceUnavailable>().cause shouldBe
            TruncationCause.QuotaExhausted
    }

    /**
     * **재시도가 뚫은 429 는 완전한 응답을 버리지 않는다**(수정 라운드 3 · Codex r2 medium).
     * `quotaExceeded` 는 **최종 실패만** 세는 칸이 아니다 — 재시도 전에 받은 HTTP 429 도 센다
     * (전송 test 의 `429 → 429 → 200` 이 `truncated=false, quotaExceeded=2` 로 끝난다). 그 계수를
     * 완결 술어에 넣으면 **이미 받은 완전한 응답을 버리고** 다음 run 이 같은 호출을 다시 태운다.
     * 저장 여부는 **최종 응답의 완결성과 최종 절단 사유**가 정한다.
     */
    @Test
    fun `재시도 전 429 가 있어도 최종 응답이 완전하면 적는다`() {
        val outcome = collect(items = listOf(parsedObservation()), sourceTotal = 1, quotaExceeded = 2)

        outcome.answeredCollection().shouldBeInstanceOf<RequirementCollection.Collected>().rows shouldHaveSize 1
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
            RequirementFetchOutcome.Answered(
                RequirementCollection.Collected(emptyList()),
                RequirementMainFields.EMPTY,
            )
        val failed: RequirementFetchOutcome =
            RequirementFetchOutcome.Answered(RequirementCollection.CollectionFailed, RequirementMainFields.EMPTY)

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
