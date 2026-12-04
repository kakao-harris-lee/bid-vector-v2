package bidvector.adapters.bidding

import bidvector.adapters.persistence.ConnectionSource
import bidvector.adapters.persistence.DataSourceConnectionSource
import bidvector.adapters.persistence.FloorRateOriginCodec
import bidvector.adapters.persistence.ProvenanceCodec
import bidvector.bidding.BidCaseId
import bidvector.bidding.BidDraft
import bidvector.bidding.BidMemo
import bidvector.bidding.BidRecordEntry
import bidvector.bidding.BidSubmission
import bidvector.bidding.EvidenceRef
import bidvector.bidding.NoticeSnapshot
import bidvector.bidding.SubmittedBidAmount
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.BaseAmount
import bidvector.sharedkernel.Currency
import bidvector.sharedkernel.FloorRate
import bidvector.sharedkernel.Rate
import bidvector.sharedkernel.VatTreatment
import bidvector.workflow.bidding.BidWorksheetReadPort
import java.sql.ResultSet
import javax.sql.DataSource

/**
 * 담아 둔 초안·기록을 되읽는다(M17/17D ②) — 지금까지 둘은 **쓰기 전용**이었다. 재접속 뒤 제출
 * 폼이 빈 칸으로 서던 것이 그 때문이다(`DRAFT_AMOUNT_NOT_READABLE`).
 *
 * **계정 술어가 첫 WHERE 다**(15A). `bid_draft`·`bid_record` 는 `(case_id, account_id)` 복합 FK 로
 * 건에 묶여 있으므로 두 술어가 함께 서면 남의 건의 초안을 읽을 수 없다 — 건 id 를 맞혀도 그렇다.
 *
 * **마지막 초안**을 낸다 — `bid_draft` 는 추가 전용이라 한 건에 행이 여럿이고(`draft_seq`), 폼이
 * 다시 채울 것은 마지막 제시다. 「이 초안대로 냈다」는 뜻은 아니다(`BiddingSql.LATEST_DRAFT_ID`
 * 의 머리말과 같은 사실).
 */
class JdbcBidWorksheetRead(
    private val connections: ConnectionSource,
) : BidWorksheetReadPort {
    constructor(dataSource: DataSource) : this(DataSourceConnectionSource(dataSource))

    override fun latestDraft(
        account: AccountId,
        caseId: BidCaseId,
    ): BidDraft? = queryOne(BiddingSql.SELECT_LATEST_DRAFT, account, caseId) { it.toDraft() }

    override fun record(
        account: AccountId,
        caseId: BidCaseId,
    ): BidRecordEntry? = queryOne(BiddingSql.SELECT_RECORD, account, caseId) { it.toRecord() }

    private fun <T> queryOne(
        sql: String,
        account: AccountId,
        caseId: BidCaseId,
        read: (ResultSet) -> T,
    ): T? =
        connections.withConnection { connection ->
            connection.prepareStatement(sql).use { statement ->
                // 자리 번호를 리터럴로 적지 않는다 — 술어 순서를 고치는 편집이 번호 하나를 빼먹으면
                // 소유 술어가 조용히 다른 칸에 묶인다(스냅샷 저장소와 같은 사유). **자리 교환 자체는
                // 이 꼴이 막지 못한다** — 그것은 `BidWorksheetReadTest` 의 계정 id ≠ 건 id 가 잡는다.
                var slot = 0
                statement.setLong(++slot, account.value)
                statement.setLong(++slot, caseId.value)
                statement.executeQuery().use { rs -> if (rs.next()) read(rs) else null }
            }
        }
}

private fun ResultSet.toDraft(): BidDraft =
    BidDraft(
        amount = submittedAmount(),
        presentedAt = getTimestamp("presented_at").toInstant(),
        snapshot =
            NoticeSnapshot(
                noticeRevisionNumber = getLong("snapshot_notice_revision"),
                takenAt = getTimestamp("snapshot_taken_at").toInstant(),
                deadlineAt = instantOrNull("snapshot_deadline_at"),
                floorRate = snapshotFloorRate(),
                baseAmount = snapshotBaseAmount(),
            ),
    )

private fun ResultSet.toRecord(): BidRecordEntry =
    BidRecordEntry(
        submission =
            BidSubmission(
                amount = submittedAmount(),
                submittedAt = getTimestamp("submitted_at").toInstant(),
                drawNumbers = drawNumbers(),
                evidence = getString("evidence_ref")?.let(::EvidenceRef),
                memo = getString("memo")?.let(::BidMemo),
            ),
        confirmedAt = getTimestamp("confirmed_at").toInstant(),
        retroactive = getBoolean("retroactive"),
        evidenceRetainUntil = getDate("evidence_retain_until")?.toLocalDate(),
    )

/** 금액 네 성분 — 열이 `NOT NULL` 이라 짝이 깨진 행이 없다. 출처는 [BidCaseRow] 의 코덱이 푼다. */
private fun ResultSet.submittedAmount(): SubmittedBidAmount =
    SubmittedBidAmount(
        won = getBigDecimal("amount_won").longValueExact(),
        currency = Currency.valueOf(getString("amount_currency")),
        vatTreatment = VatTreatment.valueOf(getString("amount_vat")),
        origin = BidCaseRow.toOrigin(getString("amount_provenance"), getString("chosen_option_ref")),
    )

/** `INT[]` — NULL 은 추첨이 없었다는 뜻이고 도메인은 그것을 빈 목록으로 든다. */
private fun ResultSet.drawNumbers(): List<Int> {
    val array = getArray("draw_numbers") ?: return emptyList()
    @Suppress("UNCHECKED_CAST")
    return (array.array as Array<out Number?>).mapNotNull { it?.toInt() }
}

/** 초안이 얼린 하한율 — `notice` 를 쓴 **같은 코덱**이 푼다(V21 의 어휘 규율). */
private fun ResultSet.snapshotFloorRate(): FloorRate? {
    val fraction = getBigDecimal("snapshot_floor_rate_fraction")
    val kind = getString("snapshot_floor_rate_origin_kind")
    val detail = getString("snapshot_floor_rate_origin_detail")
    return if (fraction == null || kind == null || detail == null) {
        null
    } else {
        FloorRate(Rate.ofFraction(fraction), FloorRateOriginCodec.decode(kind, detail))
    }
}

/** 초안이 얼린 기초금액 — 네 성분이 모두 있을 때만 값을 낸다(V21 의 짝 CHECK). */
private fun ResultSet.snapshotBaseAmount(): BaseAmount? {
    val won = getBigDecimal("snapshot_base_amount_won") ?: return null
    return BaseAmount(
        won = won.longValueExact(),
        currency = Currency.valueOf(getString("snapshot_base_amount_currency")),
        vatTreatment = VatTreatment.valueOf(getString("snapshot_base_amount_vat")),
        provenance =
            ProvenanceCodec.decode(
                getString("snapshot_base_amount_provenance"),
                getString("snapshot_base_amount_provenance_detail"),
            ),
    )
}
