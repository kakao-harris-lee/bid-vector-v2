package bidvector.workflow.collection

import bidvector.procurement.CollectionAccounting
import bidvector.procurement.CollectionDropReason
import bidvector.procurement.CollectionReferenceDate
import bidvector.procurement.CollectionRunMeta
import bidvector.procurement.CollectionRunStore
import bidvector.procurement.KONEPS_COLLECTION_POLICY
import bidvector.procurement.KonepsCollectionPolicyData
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticePersistResult
import bidvector.procurement.NoticeRepository
import bidvector.procurement.NoticeSourcePort
import bidvector.procurement.ObservationKey
import bidvector.procurement.PageCursor
import bidvector.procurement.PersistOutcome
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.RawObservationStore
import bidvector.procurement.RowDiscriminator
import bidvector.procurement.SourceBatch
import bidvector.procurement.SourceEndpoint
import bidvector.procurement.StatusObservationOutcome
import bidvector.procurement.TruncationCause
import bidvector.sharedkernel.Resolution
import bidvector.workflow.strategy.Clock
import java.time.Instant
import java.time.LocalDate

/** 수집 use case test 가 함께 쓰는 fake port·조립 헬퍼 — 전부 값·호출 기록이고 mock framework 는 없다. */
internal val COLLECTION_NOW: Instant = Instant.parse("2026-09-24T03:00:00Z")

internal val COLLECTION_POLICY: KonepsCollectionPolicyData =
    (KONEPS_COLLECTION_POLICY.resolve(LocalDate.of(2026, 9, 24)) as Resolution.Resolved).value

internal fun sourceName(raw: String): CollectionSourceName =
    requireNotNull(CollectionSourceName.of(raw)) { "test 표본이 유효한 업종 이름이 아니다: $raw" }

/** 공고 목록 항목 하나 — 계약이 등재한 키(`bidNtceNo`·`bidNtceOrd`·`bidNtceNm`)로 원문을 만든다. */
internal fun observation(
    number: String,
    title: String? = "공고 $number",
    extra: Map<String, String> = emptyMap(),
): RawNoticeObservation {
    val fields =
        mapOf("bidNtceNo" to number, "bidNtceOrd" to "000") +
            (title?.let { mapOf("bidNtceNm" to it) } ?: emptyMap()) +
            extra
    return RawNoticeObservation.of(fields.mapKeys { RawKey(it.key) }, SourceEndpoint.NOTICE_LIST, COLLECTION_NOW)
}

/** 소스 쪽 회계 — 항등식(`received = normalized + duplicate + dropped`)을 호출부가 맞춰 넘긴다. */
internal fun sourceAccounting(
    normalized: Int,
    duplicate: Int = 0,
    dropped: Int = 0,
    dropReasons: Map<CollectionDropReason, Int> = emptyMap(),
    pagesFetched: Int = 1,
    truncationCause: TruncationCause? = null,
    quotaExceeded: Int = 0,
    unknownFields: Int = 0,
): CollectionAccounting =
    CollectionAccounting(
        received = normalized + duplicate + dropped,
        normalized = normalized,
        duplicate = duplicate,
        dropped = dropped,
        dropReasons = dropReasons,
        sourceTotal = normalized + duplicate + dropped,
        pagesFetched = pagesFetched,
        truncated = truncationCause != null,
        unknownFields = unknownFields,
        truncationCause = truncationCause,
        quotaExceeded = quotaExceeded,
    )

/**
 * **총수를 받은 수와 따로 말하는** 회계 — 공유 helper([sourceAccounting])는 둘을 같게 두므로 이 모양을
 * 지을 수 없다. 두 수집 갈래 test 가 같은 모양을 쓴다: 낙찰 갈래는 사유 **없이** 짧게 끝난 걷기를,
 * 공고 목록 갈래는 쪽 상한 재개 배치의 총수를 이 helper 로 짓는다.
 *
 * `sourceTotal` 이 **nullable** 인 것은 「총수를 말하지 않는 배치」가 **0 을 말하는 배치와 다른 꼴**이기
 * 때문이다 — 계약이 그 칸을 `Int?` 로 두고, 재개 보호는 두 꼴을 모두 지켜야 한다.
 */
internal fun claimedTotalAccounting(
    received: Int,
    sourceTotal: Int?,
    truncationCause: TruncationCause? = null,
): CollectionAccounting =
    CollectionAccounting(
        received = received,
        normalized = received,
        duplicate = 0,
        dropped = 0,
        dropReasons = emptyMap(),
        sourceTotal = sourceTotal,
        pagesFetched = 1,
        truncated = truncationCause != null,
        unknownFields = 0,
        truncationCause = truncationCause,
    )

internal fun batchOf(
    items: List<RawNoticeObservation>,
    accounting: CollectionAccounting = sourceAccounting(normalized = items.size),
    next: PageCursor? = null,
    /** 대역도 걷기의 이름을 단다(D-6G2d-4 ⓓ) — 빈 배치도 걷기는 돌았다. */
    observedAt: Instant = BATCH_WALK,
): SourceBatch<RawNoticeObservation> = SourceBatch(items, accounting, next, observedAt)

private val BATCH_WALK: Instant = Instant.parse("2026-06-17T02:00:00Z")

/** 호출 기록을 남기는 소스 — `script` 가 (조회일, 커서)마다 배치를 낸다. */
internal class ScriptedSource(
    private val script: (LocalDate, PageCursor?) -> SourceBatch<RawNoticeObservation>,
) : NoticeSourcePort {
    val calls = mutableListOf<Pair<LocalDate, PageCursor?>>()

    override fun fetchNotices(
        referenceDate: CollectionReferenceDate,
        cursor: PageCursor?,
    ): SourceBatch<RawNoticeObservation> {
        calls += referenceDate.date to cursor
        return script(referenceDate.date, cursor)
    }
}

internal class RecordingRawStore(
    /**
     * 이 축의 적재만 실패시킨다(D-6G-58 ⓑ) — 실 저장소의 실패(제약 위반·연결 끊김)와 적재 도중
     * 프로세스가 죽는 경우가 호출부에서는 같은 모양이다. 축의 결말을 **적재 뒤에** 적는지 재는 자리.
     */
    var failOn: SourceEndpoint? = null,
) : RawObservationStore {
    val appended = mutableListOf<RawNoticeObservation>()

    override fun append(
        observation: RawNoticeObservation,
        rowDiscriminator: RowDiscriminator?,
    ): ObservationKey {
        check(observation.sourceEndpoint != failOn) { "적재 실패를 흉내낸다: $failOn" }
        appended += observation
        return ObservationKey("raw-${appended.size}")
    }
}

/** `outcomeFor` 가 항목마다 저장 결과를 낸다(기본 `Inserted`) — `throwOn` 이 참이면 인프라 실패를 흉내낸다. */
internal class RecordingNoticeRepository(
    private val outcomeFor: (NoticeCollected) -> PersistOutcome = { PersistOutcome.Inserted },
    private val throwOn: (NoticeCollected) -> Boolean = { false },
    /**
     * 상태 축 처분(M18/18C D-19) — 기본은 「묻지 않았다」다. 수집 run 의 계수를 재는 test 가 이 자리에
     * 처분을 주어 마침 줄의 수를 만든다(저장소를 흉내 내는 쪽이 그 사실을 들고 있어야 한다).
     */
    private val statusFor: (NoticeCollected) -> StatusObservationOutcome = { StatusObservationOutcome.NOT_OBSERVED },
) : NoticeRepository {
    val persisted = mutableListOf<Pair<NoticeCollected, ObservationKey>>()

    override fun persist(
        command: NoticeCollected,
        observationKey: ObservationKey,
    ): NoticePersistResult {
        check(!throwOn(command)) { "저장소 장애 표본" }
        persisted += command to observationKey
        return NoticePersistResult(outcomeFor(command), statusFor(command))
    }

    override fun find(id: NoticeId) = error("수집 use case 는 조회하지 않는다")
}

internal class RecordingRunStore : CollectionRunStore {
    val recorded = mutableListOf<Pair<CollectionAccounting, CollectionRunMeta>>()

    override fun record(
        accounting: CollectionAccounting,
        meta: CollectionRunMeta,
    ) {
        recorded += accounting to meta
    }
}

internal class CollectionFixture(
    val raw: RecordingRawStore = RecordingRawStore(),
    val notices: RecordingNoticeRepository = RecordingNoticeRepository(),
    val runs: RecordingRunStore = RecordingRunStore(),
) {
    val useCase =
        CollectNoticesUseCase(
            rawObservations = raw,
            notices = notices,
            runs = runs,
            policyFor = { COLLECTION_POLICY },
            clock = Clock { COLLECTION_NOW },
        )
}

/**
 * 표본 키마다 관측 하나를 내는 원천으로 **한 조회일**을 돌려 슬롯 하나를 받는다(M18/18C) — 계수 test
 * 둘이 같은 토막을 들고 있었고 중복 래칫이 그 짝을 세웠다. 세는 축만 다르므로 토막은 한 자리다.
 */
internal fun CollectionFixture.singleSlotFor(
    source: CollectionSourceName,
    numbers: Collection<String>,
): CollectionSlotReport {
    val scripted = ScriptedSource { _, _ -> batchOf(numbers.map { observation(it) }) }
    return useCase
        .collect(rangeOf("2026-09-01", "2026-09-01"), listOf(CollectionSource(source, scripted)))
        .slots
        .single()
}

internal fun rangeOf(
    from: String,
    to: String,
): CollectionRange {
    val outcome =
        CollectionRange.of(
            LocalDate.parse(from),
            LocalDate.parse(to),
            LocalDate.parse(to),
            COLLECTION_RANGE_POLICY_DATA,
        )
    return (outcome as CollectionRangeOutcome.Valid).range
}

internal val COLLECTION_RANGE_POLICY_DATA: CollectionRangePolicyData =
    (COLLECTION_RANGE_POLICY.resolve(LocalDate.of(2026, 9, 24)) as Resolution.Resolved).value

/** 개찰 갈래의 범위 정책 값(D-6G2e-1) — 공고 목록 갈래와 **다른 인스턴스**다. */
internal val OPENING_COLLECTION_RANGE_POLICY_DATA: CollectionRangePolicyData =
    (OPENING_COLLECTION_RANGE_POLICY.resolve(LocalDate.of(2026, 9, 24)) as Resolution.Resolved).value
