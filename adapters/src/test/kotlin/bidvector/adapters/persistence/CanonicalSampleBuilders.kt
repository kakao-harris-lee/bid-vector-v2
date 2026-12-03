package bidvector.adapters.persistence

import bidvector.procurement.BusinessCategory
import bidvector.procurement.BusinessDivision
import bidvector.procurement.CategoryCode
import bidvector.procurement.CategoryLabel
import bidvector.procurement.DrawNumberObservation
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeId
import bidvector.procurement.OpeningRankOneBid
import bidvector.procurement.OpeningRankOneOutcome
import bidvector.procurement.OpeningReservePriceRow
import bidvector.procurement.OpeningResult
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.ReservePriceCandidateAmount
import bidvector.procurement.ResolvedBaseAmount
import bidvector.procurement.SourceEndpoint
import bidvector.sharedkernel.Currency
import bidvector.sharedkernel.Provenance
import bidvector.sharedkernel.Rate
import bidvector.sharedkernel.VatTreatment
import java.math.BigDecimal
import java.time.Instant

/**
 * **표본 자격을 만족하는 canonical 값의 공통 빌더**(M16/16B) — 「예비가격 15 · 1위 확정 · 추첨 번호
 * 넷 · 기초금액 있음」을 만드는 블록이 test 셋에 축어로 같았다(중복 래칫의 Kotlin test CPD 축이 그
 * 인스턴스 둘을 셌다). 값의 **뜻**은 `SampleEligibility` 의 자격 조건이고, 그 조건이 바뀌면 고칠 자리는
 * 이 파일 하나다.
 *
 * `persistence` 패키지에 두는 것은 세 소비자(`adapters.ml`·`adapters.evaluation`·이 패키지)가 **모두**
 * 여기를 이미 import 하기 때문이다(`PersistenceTestSupport`). 층 게이트는 production 만 보므로 test
 * 사이의 공유는 그 경계와 무관하다.
 */
internal const val ELIGIBLE_RESERVE_PRICE_ROWS = 15

/** 공고 키만 실은 최소 관측 — 저장이 요구하는 raw 한 줄의 자리다. */
internal fun noticeKeyObservation(
    id: NoticeId,
    observedAt: Instant,
): RawNoticeObservation =
    RawNoticeObservation.of(
        mapOf(RawKey("bidNtceNo") to id.number.value, RawKey("bidNtceOrd") to id.round.value),
        SourceEndpoint.NOTICE_LIST,
        observedAt,
    )

/**
 * 공종·기초금액만 실은 최소 공고 — 자격의 나머지 축은 개찰이 진다. `categoryCode` 가 `null` 이면
 * 업종 코드가 **비어 있는** 공고이고(공사 축의 실제 꼴), `baseAmountWon` 이 `null` 이면 기초금액
 * 결측으로 자격에서 떨어진다.
 */
internal fun minimalNoticeCollected(
    id: NoticeId,
    observation: RawNoticeObservation,
    categoryCode: String? = "A01",
    baseAmountWon: Long? = 1_000_000_000L,
    division: BusinessDivision? = null,
): NoticeCollected =
    NoticeCollected(
        id = id,
        businessCategory = categoryCode?.let { BusinessCategory(CategoryCode.of(it), CategoryLabel("공사")) },
        businessDivision = division,
        baseAmount =
            baseAmountWon?.let {
                ResolvedBaseAmount.Direct.of(it, Currency.KRW, VatTreatment.INCLUSIVE, Provenance.Published(id.round))
            },
        estimatedAmount = null,
        allocatedBudget = null,
        floorRate = null,
        deadlineAt = null,
        openingScheduledAt = null,
        raw = observation,
    )

/** 1-기반 순번이 빈틈없이 선 예비가격 행 — `count` 가 [ELIGIBLE_RESERVE_PRICE_ROWS] 와 다르면 자격에서 떨어진다. */
internal fun reservePriceRows(
    observedAt: Instant,
    count: Int = ELIGIBLE_RESERVE_PRICE_ROWS,
): List<OpeningReservePriceRow> =
    (1..count).map { n ->
        OpeningReservePriceRow(
            sequenceNumber = n.toString().padStart(3, '0'),
            baseReservePrice = ReservePriceCandidateAmount(900_000_000L + n, Currency.KRW),
            isDrawn = false,
            observedAt = observedAt,
        )
    }

/** 자격을 모두 만족하는 개찰 결과 — `actualOpeningAt` 과 예비가격 행 수만 가변이다. */
internal fun eligibleOpeningResult(
    id: NoticeId,
    observedAt: Instant,
    actualOpeningAt: Instant?,
    reserveRows: List<OpeningReservePriceRow> = reservePriceRows(observedAt),
): OpeningResult =
    OpeningResult(
        noticeId = id,
        winningRate = Rate.ofFraction(BigDecimal("0.9200")),
        derivedBaseAmount = null,
        observedAt = observedAt,
        actualOpeningAt = actualOpeningAt,
        reservePrices = reserveRows,
        openingRankOne =
            OpeningRankOneOutcome.Determined(
                OpeningRankOneBid("표본업체", null, Rate.ofFraction(BigDecimal("0.9200"))),
                observedAt,
            ),
        drawNumbers = DrawNumberObservation.Verified(setOf(1, 5, 9, 14), observedAt),
    )
