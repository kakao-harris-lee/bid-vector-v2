package bidvector.adapters.persistence

import bidvector.adapters.snapshot.RawRow
import bidvector.adapters.snapshot.jsonbKeyOf
import bidvector.adapters.snapshot.parseFields
import bidvector.procurement.AwardMethodAxis
import bidvector.procurement.AwardMethodSource
import bidvector.procurement.FieldConcept
import bidvector.procurement.KonepsCollectionPolicyData
import bidvector.procurement.NOTICE_NUMBER_RAW_KEY
import bidvector.procurement.NOTICE_ROUND_RAW_KEY
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.SourceEndpoint
import bidvector.sharedkernel.NoticeRound
import java.sql.ResultSet
import java.time.Instant
import javax.sql.DataSource

/**
 * 공고 목록 원문의 낙찰방법명(M16/16A1 D-16A1-1) — 상세를 부르기 전에 제도 축을 가리는 입력이다.
 *
 * **어느 행을 읽는가가 계약의 일부다**(계약 갱신 ①). 스냅숏 조립은 `(공고, 축)` 마다 **한 걷기**의
 * 행만 쓰고, 원장 결말 줄이 없는 목록 축에서는 그 걷기가 **가장 늦은 `observed_at`** 이다. 이 어댑터가
 * 같은 규칙을 쓰는 이유는 규칙 표가 본 값과 술어가 본 값이 갈리면 「거른 집합」과 「제외된 집합」이
 * 어긋나기 때문이다(우회 ⓒ). 6G 자료에서 이 선택은 실측으로 갈린다 — 적재 순서로 고르면 표본의 4 분의
 * 1 이 방법명을 잃는다(공고 목록 갈래가 방법명 계약이 서기 전·후로 두 번 걸었다).
 *
 * **대조는 SQL 이 아니라 Kotlin 에서 한다**(형제 [JdbcCollectedAxisStore] 와 같은 이유 · COL-05).
 * 원문의 공고번호·차수는 온 그대로이고 물어보는 쪽은 canonical 이라, SQL 에서 그대로 맞대면 소문자가
 * 든 번호·자릿수가 다른 차수에서 조용히 빗나간다. 정규화 규칙을 SQL 에 한 벌 더 쓰지 않는다.
 *
 * 그래서 **두 번 읽는다**. 첫 질의는 식별자 셋만 가져와(가벼운 칸) 어느 관측이 그 공고의 늦은 걷기인지
 * Kotlin 규칙으로 가리고, 둘째 질의는 **가려진 관측 키만** 다시 읽어 원문 객체를 받는다. 한 번에
 * 읽으면 공고 목록 축 전체의 `payload_fields` 를 펴야 하고 그 수는 표본 크기로 묶이지 않는다.
 *
 * 방법명 자체도 **개념으로** 읽는다(raw 키 리터럴이 이 파일에 없다) — 키를 아는 것은 필드 계약이고,
 * 공백뿐인 값을 부재로 접는 규칙도 그 판독기 하나에 있다([RawRow]).
 */
class JdbcAwardMethodSource(
    private val dataSource: DataSource,
    private val policy: KonepsCollectionPolicyData,
) : AwardMethodSource {
    override fun awardMethodsOf(noticeIds: Collection<NoticeId>): Map<NoticeId, AwardMethodAxis> {
        if (noticeIds.isEmpty()) return emptyMap()
        val wanted = noticeIds.associateBy { it.number.value to it.round.value }
        return dataSource.connection.use { connection ->
            // **커서로 흘린다**(형제 어댑터 둘과 같은 이유) — Postgres 드라이버는 autoCommit 이 켜진
            // 채로는 `fetchSize` 를 무시하고 결과 집합을 통째로 받는다. 공고 목록 축의 행 수는 표본
            // 크기로 묶이지 않으므로(수집을 켠 날부터의 전 공고) 그 통째 수신이 자란다. 읽기만 하므로
            // 커밋하지 않는다(커넥션이 닫히며 롤백된다).
            connection.autoCommit = false
            val latest =
                connection.prepareStatement(NOTICE_LIST_IDENTITY_SQL).use { statement ->
                    statement.fetchSize = NOTICE_LIST_FETCH_SIZE
                    statement.setString(1, SourceEndpoint.NOTICE_LIST.name)
                    statement.executeQuery().use { rows -> latestWalkRows(rows, wanted) }
                }
            if (latest.isEmpty()) {
                emptyMap()
            } else {
                connection.prepareStatement(NOTICE_LIST_PAYLOAD_SQL).use { statement ->
                    statement.setArray(1, connection.createArrayOf("text", latest.keys.toTypedArray()))
                    statement.executeQuery().use { rows -> axesOf(rows, latest) }
                }
            }
        }
    }

    /**
     * 공고마다 **가장 늦은 걷기**의 관측 키 하나 — 가름은 [LatestWalk.winsOver] 가 한다.
     */
    private fun latestWalkRows(
        rows: ResultSet,
        wanted: Map<Pair<String, String>, NoticeId>,
    ): Map<String, LatestWalk> {
        val byNotice = mutableMapOf<NoticeId, LatestWalk>()
        while (rows.next()) {
            val noticeId = matchedNoticeId(rows, wanted) ?: continue
            val observedAt = rows.getTimestamp("observed_at").toInstant()
            val candidate =
                LatestWalk(
                    rows.getString("observation_key"),
                    noticeId,
                    observedAt,
                    rows.getTimestamp("inserted_at").toInstant(),
                )
            val held = byNotice[noticeId]
            if (held == null || candidate.winsOver(held)) byNotice[noticeId] = candidate
        }
        return byNotice.values.associateBy { it.observationKey }
    }

    /**
     * 번호·차수를 **도메인 규칙으로** 접은 뒤 맞댄다. 형태를 어긴 행은 어떤 공고에도 속하지 않는다 —
     * 기본값으로 접으면 다른 차수의 관측이 그 공고의 방법명을 답한다.
     */
    private fun matchedNoticeId(
        rows: ResultSet,
        wanted: Map<Pair<String, String>, NoticeId>,
    ): NoticeId? {
        val number = rows.getString("notice_number")?.let { NoticeNumber.ofOrNull(it)?.value } ?: return null
        val round = rows.getString("notice_round")?.let { runCatching { NoticeRound.of(it).value }.getOrNull() }
        return round?.let { wanted[number to it] }
    }

    /**
     * 가려진 관측의 원문에서 방법명을 읽는다. 칸이 없거나 공백뿐이면 [AwardMethodAxis.NoMethodName] —
     * 그것은 「행이 없다」와 **다른 사실**이고 처방도 다르다(원천 품질 / 공고 목록을 먼저 받아라).
     */
    private fun axesOf(
        rows: ResultSet,
        latest: Map<String, LatestWalk>,
    ): Map<NoticeId, AwardMethodAxis> {
        val out = mutableMapOf<NoticeId, AwardMethodAxis>()
        while (rows.next()) {
            val walk = latest[rows.getString("observation_key")] ?: continue
            val fields = parseFields(rows.getString("payload_fields"))
            val name = RawRow(fields, policy).textOf(FieldConcept.AWARD_METHOD_NAME)
            out[walk.noticeId] = name?.let(AwardMethodAxis::Named) ?: AwardMethodAxis.NoMethodName
        }
        return out
    }
}

/** 가려진 걷기 하나 — 관측 키 · 그 공고 · 걷기 시각 · 적재 시각. */
private class LatestWalk(
    val observationKey: String,
    val noticeId: NoticeId,
    val observedAt: Instant,
    val insertedAt: Instant,
)

/**
 * **스냅숏 조립과 같은 규칙**(code-review r1 M1 (b) · verifier r1 F-4 가 가른 자리) — 늦은 걷기가
 * 이기고, 같은 `observed_at` 이면 **먼저 적재된 행**이 이긴다.
 *
 * 조립 쪽이 그 규칙인 근거: 그 질의는 `ORDER BY inserted_at` 이고, 같은 걷기의 행을 모은 뒤 첫 행을
 * 쓴다 — 즉 적재가 이른 행이다. 앞 판은 여기서 관측 키로 갈라 **두 선택기가 다른 규칙**이었다(6G
 * 자료의 동시각 묶음이 0 이라 발화하지 않았을 뿐이다).
 *
 * 셋째 축(관측 키)은 **조립에 없는 꼬리**다. `observed_at` 과 `inserted_at` 이 **둘 다** 같은 날
 * 조립은 질의 순서에 달려 결정적이지 않고, 이 어댑터는 그 자리에서도 같은 답을 낸다 — 그 경우에
 * 둘이 갈릴 수 있다는 사실은 `OPEN-16A1-WALK-SELECTOR` 가 든다(한 트랜잭션에 같은 공고가 두 행으로
 * 적재되는 길이 오늘 수집 경로에 없다).
 */
private fun LatestWalk.winsOver(held: LatestWalk): Boolean =
    when {
        observedAt != held.observedAt -> observedAt > held.observedAt
        insertedAt != held.insertedAt -> insertedAt < held.insertedAt
        else -> observationKey < held.observationKey
    }

/**
 * 식별자 질의 — **가벼운 칸만**. 원문 객체를 여기서 펴지 않는 이유는 공고 목록 축의 행 수가 표본
 * 크기로 묶이지 않기 때문이다. 키 이름의 출처는 필드 계약이다(이 문이 스스로 짓지 않는다).
 */
private val NOTICE_LIST_IDENTITY_SQL =
    """
    SELECT observation_key,
           payload_fields ->> '${jsonbKeyOf(NOTICE_NUMBER_RAW_KEY)}' AS notice_number,
           payload_fields ->> '${jsonbKeyOf(NOTICE_ROUND_RAW_KEY)}' AS notice_round,
           observed_at,
           inserted_at
      FROM raw_observation
     WHERE source_endpoint = ?
       AND payload_fields ->> '${jsonbKeyOf(NOTICE_NUMBER_RAW_KEY)}' IS NOT NULL
    """

/** 식별자 질의의 쪽 크기 — 형제 어댑터 둘과 같은 값이다(커서 한 왕복에 받는 행 수). */
private const val NOTICE_LIST_FETCH_SIZE = 500

/** 원문 질의 — 가려진 관측 키만. 행 수가 표본 크기로 묶인다. */
private const val NOTICE_LIST_PAYLOAD_SQL =
    """
    SELECT observation_key,
           payload_fields::text AS payload_fields
      FROM raw_observation
     WHERE observation_key = ANY (?)
    """
