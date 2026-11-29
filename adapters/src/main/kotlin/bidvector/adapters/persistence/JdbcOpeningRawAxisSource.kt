package bidvector.adapters.persistence

import bidvector.adapters.snapshot.jsonbKeyOf
import bidvector.adapters.snapshot.parseFields
import bidvector.procurement.NOTICE_NUMBER_RAW_KEY
import bidvector.procurement.NOTICE_ROUND_RAW_KEY
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.OPENING_PROMOTION_AXES
import bidvector.procurement.ObservationKey
import bidvector.procurement.OpeningAxisGroup
import bidvector.procurement.OpeningAxisObservation
import bidvector.procurement.OpeningRawAxisRead
import bidvector.procurement.OpeningRawAxisSource
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.RawValue
import bidvector.procurement.SourceEndpoint
import bidvector.sharedkernel.NoticeRound
import java.sql.Connection
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import javax.sql.DataSource

/**
 * [OpeningRawAxisSource] JDBC 구현(M7/7C⑤-0) — **읽기만** 한다. DML 이 없고, 원문 표는 DB 트리거로
 * 추가 전용이라 이 어댑터가 고쳐 쓸 길이 애초에 없다.
 *
 * **세 걸음이 한 스냅숏을 본다**(`TRANSACTION_REPEATABLE_READ`) — 조건의 글자가 같아도 **시각이 다르면**
 * 아래 불변식이 깨진다(cr r1 A-M2). 그 사유는 `readOpeningAxes` 안에 있다.
 *
 * 질의 조건 넷.
 * - **확정 표본**: 호출자가 준 공고 키 해시 집합(M16/16A 계약 갱신 ①). 한정이 **질의에** 있으므로 이
 *   어댑터가 메모리에 쥐는 것은 표 크기가 아니라 **표본 크기**의 함수다. 해시를 SQL 에서 짓지 않는
 *   사유와 그 걸음의 모양은 [identifySample] 에 있다.
 * - **축**: [OPENING_PROMOTION_AXES] — 사상이 선언한 축 집합 그대로다(두 번째 목록을 두지 않는다).
 * - **마스킹 표지**: 표지가 찍힌 행은 **제외**한다(D-7C5P-3). 그 행을 승격하면 업체 식별 칸만 빈
 *   반쪽 canonical 이 생기고, 마스킹 전에 승격된 행과 구별되지 않는다.
 * - **적재 시각 하한**: 보존 창이다(D-7C5P-3). 승격 지연이 그 창 이내로 묶여, 업체 상호의 canonical
 *   잔존 상한이 「최초 수집 + 보존 창 + 승격 지연」 이하가 된다.
 *
 * 제외한 행은 **수를 공시한다** — 조용히 지나가면 「왜 승격이 비었나」를 물을 자리가 없다. 계수는
 * 원문을 가져오지 않는 집계 질의에서 나온다(제외 대상의 payload 를 메모리에 올리지 않는다).
 *
 * SQL 에 남는 원문 키는 **공고 식별자 둘**뿐이고 그 이름은 이 파일이 짓지 않는다
 * ([NOTICE_NUMBER_RAW_KEY]·[NOTICE_ROUND_RAW_KEY]) — 나머지 값은 계약을 아는 사상 함수가 읽는다.
 */
class JdbcOpeningRawAxisSource(
    private val dataSource: DataSource,
) : OpeningRawAxisSource {
    override fun readOpeningAxes(
        collectedSince: Instant,
        inSample: (NoticeId) -> Boolean,
    ): OpeningRawAxisRead =
        dataSource.connection.use { connection ->
            // 커서로 흘린다 — Postgres 드라이버는 autoCommit 이 켜진 채로는 fetchSize 를 무시한다.
            // 읽기만 하므로 커밋하지 않는다(커넥션이 닫히며 롤백된다).
            connection.autoCommit = false
            // **세 걸음이 한 스냅숏을 본다**(cr r1 A-M2). `autoCommit = false` 만으로는 모자라다 —
            // 기본 격리는 READ COMMITTED 이고 그것은 **문장마다 새 스냅숏**이다(실측: 한 트랜잭션 안의
            // 두 `count` 사이에 다른 세션이 마스킹 표지를 커밋하면 1 → 0 으로 보이고, REPEATABLE READ
            // 에서는 1 → 1 이다). 이 slice 가 걸음을 둘에서 셋으로 늘렸고(제외 계수 → 식별 → 적격)
            // 그래서 어긋날 창도 늘었다: 식별과 적격 **사이에** 어떤 행에 `pii_masked_at` 이 찍히면
            // 그 쌍은 모였는데 적격 걸음이 그 행을 빼므로 그 공고의 묶음이 축을 잃거나 서지 않고,
            // `maskedRows` 는 **첫** 걸음의 수라 그 행을 세지 않아 **공시되는 세 수가 서로 모순이다.**
            // 이 커넥션은 읽기만 하고 커밋하지 않으므로 쓰기 충돌·재시도 부담이 없다.
            connection.transactionIsolation = Connection.TRANSACTION_REPEATABLE_READ
            val excluded = connection.countExcluded(collectedSince)
            val identified = connection.identifySample(collectedSince, inSample)
            val eligible = connection.readEligible(collectedSince, identified.rawIds)
            OpeningRawAxisRead(
                // 한정 **뒤에도** 키 없는 행을 센다 — 그 수의 출처는 식별 걸음이다(아래 [identifySample]).
                groups = eligible.groups,
                unkeyedRows = identified.unkeyedRows + eligible.unkeyedRows,
                maskedRows = excluded.masked,
                expiredRows = excluded.expired,
            )
        }

    private fun Connection.countExcluded(collectedSince: Instant): ExcludedCounts =
        prepareStatement(COUNT_EXCLUDED_SQL).use { statement ->
            statement.setTimestamp(1, Timestamp.from(collectedSince))
            statement.setArray(2, openingAxisArray())
            statement.executeQuery().use { rows ->
                if (!rows.next()) {
                    ExcludedCounts(masked = 0, expired = 0)
                } else {
                    ExcludedCounts(masked = rows.getInt("masked"), expired = rows.getInt("expired"))
                }
            }
        }

    /**
     * **식별 걸음** — 같은 조건 아래의 원문을 식별자 칸으로 묶어 「그 공고가 표본인가」를 **여기서**
     * 가른다. 돌려주는 것은 표본에 든 공고의 **원문 글자 그대로의** 식별자 쌍이고, 그것이 다음 걸음의
     * 질의 인자다.
     *
     * **한정을 SQL 안의 해시로 걸지 않는 이유**(측정으로 닫혔다 — `OpeningRawAxisSampleRestrictionTest`):
     * 표본 키는 **정규화된** 식별자의 해시다([NoticeNumber.ofOrNull] 가 trim · 공백 run → `-` ·
     * ASCII 대문자화를 한다). `payload_fields` 의 원문 글자를 SQL 에서 해시하면 공백·소문자가 든
     * 공고번호에서 다른 값이 나와 **그 공고가 조용히 승격에서 빠진다**. 그래서 판정은 **정규화를 거친
     * [NoticeId]** 로 하고, 그 물음은 호출자가 준 술어가 답한다 — 정규화 규칙도 해시 규칙도 사본이
     * 생기지 않고, 이 축이 `workflow` 의 타입을 이름으로 부르지 않아 층 경계도 선다.
     *
     * 이 걸음이 메모리에 쥐는 것은 **공고 하나당 한 쌍**이다(행당이 아니다). 6G 규모에서 그 비는
     * 약 124 배다(공고당 적격 행 약 124 — 16A 착수 실측).
     *
     * `count(*)` 를 함께 받는 이유: 식별자가 서지 않는 행의 수(`unkeyedRows`)가 이 걸음에서 걸러지므로,
     * 세지 않으면 그 계수가 조용히 0 이 된다.
     *
     * 술어가 모두 거짓이면 쌍이 하나도 남지 않고, 다음 걸음은 **질의조차 내지 않는다**(fail-closed).
     */
    private fun Connection.identifySample(
        collectedSince: Instant,
        inSample: (NoticeId) -> Boolean,
    ): IdentifiedSample =
        prepareStatement(SAMPLE_IDENTITY_SQL).use { statement ->
            statement.fetchSize = OBSERVATION_FETCH_SIZE
            statement.setArray(ELIGIBLE_PARAM_AXES, openingAxisArray())
            statement.setTimestamp(ELIGIBLE_PARAM_SINCE, Timestamp.from(collectedSince))
            statement.executeQuery().use { rows -> sampleIdentitiesOf(rows, inSample) }
        }

    private fun Connection.readEligible(
        collectedSince: Instant,
        rawIds: RawNoticeIds,
    ): EligibleRows {
        if (rawIds.isEmpty) return EligibleRows(emptyList(), unkeyedRows = 0)
        return prepareStatement(ELIGIBLE_SQL).use { statement ->
            statement.fetchSize = OBSERVATION_FETCH_SIZE
            statement.setArray(ELIGIBLE_PARAM_AXES, openingAxisArray())
            statement.setTimestamp(ELIGIBLE_PARAM_SINCE, Timestamp.from(collectedSince))
            statement.setArray(ELIGIBLE_PARAM_NUMBERS, createArrayOf("text", rawIds.numbers.toTypedArray()))
            statement.setArray(ELIGIBLE_PARAM_ROUNDS, createArrayOf("text", rawIds.rounds.toTypedArray()))
            statement.executeQuery().use(::groupRows)
        }
    }

    private fun Connection.openingAxisArray() =
        createArrayOf("text", OPENING_PROMOTION_AXES.map { it.name }.toTypedArray())
}

/**
 * 표본에 든 공고의 **원문 식별자 쌍** — 두 배열로 쥔다(다음 질의가 `unnest(?, ?)` 로 받는다).
 * 두 열의 길이가 같다는 것은 짓는 자리 하나가 보증한다([sampleIdentitiesOf]).
 */
private class RawNoticeIds(
    val numbers: List<String>,
    val rounds: List<String>,
) {
    val isEmpty: Boolean get() = numbers.isEmpty()
}

private class IdentifiedSample(
    val rawIds: RawNoticeIds,
    val unkeyedRows: Int,
)

/**
 * 식별 걸음의 판독 — 원문 쌍마다 **정규화를 거쳐** 키를 짓고 표본과 대조한다. 키가 서지 않는
 * 쌍(번호가 공백뿐 · 차수가 형태 밖)의 행 수는 `unkeyedRows` 로 센다.
 */
private fun sampleIdentitiesOf(
    rows: ResultSet,
    inSample: (NoticeId) -> Boolean,
): IdentifiedSample {
    val numbers = mutableListOf<String>()
    val rounds = mutableListOf<String>()
    // `count(*)` 는 bigint 다 — `getInt` 로 받으면 좁힘이 **조용하다**(cr r1 A-L2). 합을 `Long` 으로
    // 들고 돌려줄 때 한 번만 좁힌다. 그 상한은 port 의 칸이 `Int` 라서 있는 것이고, 거기 닿으려면 키가
    // 서지 않는 행이 21 억 개여야 한다 — 닿지 않지만 **조용히** 틀리지는 않게 한다.
    var unkeyed = 0L
    while (rows.next()) {
        val rawNumber = rows.getString("notice_number")
        val rawRound = rows.getString("notice_round")
        val id = noticeIdOfRaw(rawNumber, rawRound)
        // 세 갈래를 한 자리에 둔다(`continue` 둘로 흩지 않는다): 키가 서지 않는 쌍은 **행 수로** 세고,
        // 표본 밖은 아무것도 하지 않고, 표본 안은 **원문 글자**를 다음 걸음의 인자로 모은다(정규화한
        // 값으로 되묻으면 그 칸과 맞지 않는다).
        when {
            id == null -> {
                unkeyed += rows.getLong("row_count")
            }

            inSample(id) -> {
                numbers += requireNotNull(rawNumber)
                rounds += requireNotNull(rawRound)
            }

            else -> {
                // 표본 밖 — 아무것도 하지 않는다. 쌍을 모으지 않으므로 그 공고의 행은 다음 걸음의
                // 질의에 들지 않는다. **갈래를 비워 두지 않고 이름을 주는 자리**다(`Unit` 을 적으면
                // 쓰이지 않는 식이라 `-Werror` 가 거부한다 — 실측).
            }
        }
    }
    return IdentifiedSample(RawNoticeIds(numbers, rounds), unkeyed.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
}

/** 원문 두 칸에서 식별자를 세운다 — 정규화 규칙은 [NoticeNumber]·[NoticeRound] 가 소유한다. */
private fun noticeIdOfRaw(
    rawNumber: String?,
    rawRound: String?,
): NoticeId? {
    val number = rawNumber?.let(NoticeNumber::ofOrNull) ?: return null
    val round = rawRound?.let { raw -> runCatching { NoticeRound.of(raw) }.getOrNull() }
    return round?.let { NoticeId(number, it) }
}

/**
 * 키가 서지 않는 행은 **그 행만 버리고 수를 공시한다**(D-6G2d-8 ⓐ 와 같은 규율) — 원문은 추가
 * 전용이라 지울 수도 없고, 한 행의 형태 때문에 승격 전체가 멈추면 안 된다. **무방비로 정규화하지
 * 않는다**: 공고번호가 빈 문자열인 행에 `NoticeNumber.of` 를 쓰면 그 한 행이 던진다.
 */
private fun groupRows(rows: ResultSet): EligibleRows {
    val byNotice = linkedMapOf<NoticeId, MutableList<OpeningAxisObservation>>()
    var unkeyed = 0
    while (rows.next()) {
        val id = noticeIdOf(rows)
        val endpoint = endpointOf(rows)
        if (id == null || endpoint == null) {
            unkeyed++
            continue
        }
        byNotice.getOrPut(id) { mutableListOf() } += observationOf(rows, endpoint)
    }
    return EligibleRows(byNotice.map { (id, observations) -> OpeningAxisGroup(id, observations) }, unkeyed)
}

private fun noticeIdOf(rows: ResultSet): NoticeId? =
    noticeIdOfRaw(rows.getString("notice_number"), rows.getString("notice_round"))

private fun endpointOf(rows: ResultSet): SourceEndpoint? =
    runCatching { SourceEndpoint.valueOf(rows.getString("source_endpoint")) }.getOrNull()

/**
 * 투영을 원문 관측으로 되살린다 — **값 열람은 하지 않는다.** 명시 `null` 과 키 부재를 구분해 싣고
 * (사상이 그 구분을 쓴다), `sourceText` 는 싣지 않는다(이 경로는 원문 정본을 읽지 않는다).
 * `sourceDivision` 은 **명시적으로 `null`** 이다 — 개찰 축 오퍼레이션은 업무 대분류를 정하지 않는다.
 */
private fun observationOf(
    rows: ResultSet,
    endpoint: SourceEndpoint,
): OpeningAxisObservation =
    OpeningAxisObservation(
        RawNoticeObservation.ofRawValues(
            fields = rawValuesOf(rows.getString("payload_fields")),
            sourceEndpoint = endpoint,
            observedAt = rows.getTimestamp("observed_at").toInstant(),
            sourceText = null,
            sourceDivision = null,
        ),
        ObservationKey(rows.getString("observation_key")),
    )

/** 명시 `null` 과 키 부재를 구분해 싣는다 — 사상이 그 구분을 쓴다. */
private fun rawValuesOf(payloadFields: String?): Map<RawKey, RawValue> =
    parseFields(payloadFields).entries.associate { (name, value) ->
        RawKey(name) to (value?.let(RawValue::Present) ?: RawValue.ExplicitNull)
    }

private class EligibleRows(
    val groups: List<OpeningAxisGroup>,
    val unkeyedRows: Int,
)

private class ExcludedCounts(
    val masked: Int,
    val expired: Int,
)

private const val OBSERVATION_FETCH_SIZE = 500

/**
 * 제외한 행의 계수 — **원문을 가져오지 않는다**(집계뿐이다). 마스킹 표지가 있는 행과, 표지는 없으나
 * 보존 창보다 오래된 행을 따로 센다: 처방이 다르다(앞은 영구 제외, 뒤는 창을 지난 적재다).
 *
 * **두 수의 축이 다르다**(code-review r1 low 1). `expired` 는 **이 실행의 창** 기준이고 `masked` 는
 * **표 전체의 누적**이다 — 마스킹은 창 밖에서 일어나므로 창 조건을 걸면 그 수가 거의 언제나 0 이 되어
 * 「무엇이 영구 제외인가」를 말하지 못한다. 그래서 `masked` 는 단조 증가하고, 「이번 실행에서 빠진
 * 행」이 아니라 「승격 대상에서 영구히 빠진 행의 총수」로 읽는다.
 */
private const val COUNT_EXCLUDED_SQL =
    """
    SELECT count(*) FILTER (WHERE pii_masked_at IS NOT NULL) AS masked,
           count(*) FILTER (WHERE pii_masked_at IS NULL AND inserted_at < ?) AS expired
      FROM raw_observation
     WHERE source_endpoint = ANY(?)
    """

/**
 * 두 질의의 **자리 인자** — SQL 의 `?` 순서와 한 자리에서 맞춘다. 수를 그 자리에 박으면 배열 둘이
 * 맞바뀌어 꽂히는 편집(공고번호 배열이 차수 자리로)이 컴파일을 지나고, 그 run 은 **조용히 0 행**을
 * 읽는다(쌍 비교가 아무것도 맞추지 못한다). 이름이 그 맞바꿈을 읽는 사람에게 보이게 한다.
 */
private const val ELIGIBLE_PARAM_AXES = 1
private const val ELIGIBLE_PARAM_SINCE = 2
private const val ELIGIBLE_PARAM_NUMBERS = 3
private const val ELIGIBLE_PARAM_ROUNDS = 4

/**
 * 적격 조건 — 식별 걸음과 적격 걸음이 **같은 글자**를 쓴다. 조건이 갈리면 식별 걸음이 센 행과 적격
 * 걸음이 읽는 행이 어긋나 `unkeyedRows` 가 거짓이 된다. (제외 계수는 축이 달라 조건도 다르다 —
 * `masked` 는 표 전체의 누적이고 창 조건은 `FILTER` 안이다.)
 */
private const val ELIGIBLE_PREDICATE =
    """
     WHERE source_endpoint = ANY(?)
       AND pii_masked_at IS NULL
       AND inserted_at >= ?
    """

private val RAW_NUMBER_EXPR = "payload_fields ->> '${jsonbKeyOf(NOTICE_NUMBER_RAW_KEY)}'"
private val RAW_ROUND_EXPR = "payload_fields ->> '${jsonbKeyOf(NOTICE_ROUND_RAW_KEY)}'"

/**
 * 식별 걸음의 질의 — 원문 식별자 쌍마다 **행 수**를 함께 낸다. 행을 가져오지 않으므로(식별자 두 칸과
 * 계수뿐) 이 걸음의 전송량·메모리는 **공고 수**에 비례한다.
 */
private val SAMPLE_IDENTITY_SQL =
    """
    SELECT $RAW_NUMBER_EXPR AS notice_number,
           $RAW_ROUND_EXPR AS notice_round,
           count(*) AS row_count
      FROM raw_observation
    $ELIGIBLE_PREDICATE
     GROUP BY 1, 2
    """

/**
 * 적격 행 — **표본으로 한정된** 식별자 쌍의 행만 읽는다(M16/16A 계약 갱신 ①).
 *
 * 쌍으로 묶어 비교하는 이유: 번호와 차수를 따로 걸면 「표본 A 의 번호 × 표본 B 의 차수」인 공고가
 * 함께 들어온다(같은 공고번호의 다른 차수는 다른 공고다 — `data-dictionary` §2.2.1).
 *
 * 식별자 칸이 없는 행(`NULL`)은 쌍 비교가 참이 되지 않아 여기서 빠진다 — 그 행의 수는 식별 걸음이
 * 이미 셌다. `ORDER BY` 는 그대로다: 묶음 안의 행 순서가 슬롯 선택의 입력이다(같은 순번이 둘이면
 * 첫 행을 쓴다).
 */
private val ELIGIBLE_SQL =
    """
    SELECT observation_key,
           source_endpoint,
           $RAW_NUMBER_EXPR AS notice_number,
           $RAW_ROUND_EXPR AS notice_round,
           payload_fields::text AS payload_fields,
           observed_at
      FROM raw_observation
    $ELIGIBLE_PREDICATE
       AND ($RAW_NUMBER_EXPR, $RAW_ROUND_EXPR)
           IN (SELECT * FROM unnest(?::text[], ?::text[]))
     ORDER BY observation_key
    """
