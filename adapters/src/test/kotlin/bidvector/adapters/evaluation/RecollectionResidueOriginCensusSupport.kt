package bidvector.adapters.evaluation

import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.procurement.Agency
import bidvector.procurement.AgencyCode
import bidvector.procurement.AgencyName
import bidvector.procurement.BusinessDivision
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeKind
import bidvector.procurement.NoticeStatus
import bidvector.procurement.NoticeTitle
import bidvector.procurement.ObservationKey
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceEndpoint
import com.fasterxml.jackson.databind.ObjectMapper
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.io.path.readText

/**
 * chore/census-residue-origin-20261225 — **재수집 잔여의 출처** 조사 질의 test 의 하네스.
 *
 * 나눈 축은 **무엇을 심는가**다. 여기는 모집단 둘과 그 밖의 행을 심고 쓰기 경로가 열거하지 않는 칸을
 * 손으로 고치는 자리이고, [RecollectionResidueOriginCensusTest] 는 **무엇을 재는가**(일곱 축의 등식 ·
 * 출력 세 칸 · 빈 모집단)만 든다. 하네스를 두 벌로 두지 않는다 — 씨앗이 갈리면 두 test 가 서로 다른
 * 표본을 보고 그 어긋남은 조용하다.
 *
 * **빈 표에서 초록인 test 를 두지 않는다** — 질의가 아무것도 세지 않아도 빈 표에서는 0 == 0 이다.
 * 그래서 두 모집단 **모두에** 씨앗을 두고 단언은 줄 전체의 등식이다(하한이 아니다). 잠그는 축:
 *
 *  * **달의 출처** — 처음 선 달(`created_at`) · 가장 이른 걷기 · 가장 늦은 걷기가 서로 **다른 달**을
 *    가리키는 행을 둔다. 한 축의 출처를 다른 칸으로 바꾸는 변이가 그 등식에서 붉는다.
 *  * **서울 시각의 달 경계** — KST 12-01 00:20 · 00:30(UTC 로는 11-30)인 시각을 처음 선 때와 걷기
 *    양쪽에 둔다. 띠를 걷으면 그 행이 전달로 간다.
 *  * **반입 경계** — 경계의 앞 · 뒤 · **경계와 같은 시각**. 부등호를 뒤집는 변이가 가운데에서 붉는다.
 *  * **원문 수의 꼴 셋**(1 · 정확히 3 · 4)과 **원문이 하나도 붙지 않는 행**(마스킹으로 만든다).
 *  * **모집단 술어** — 모집단 밖의 행 넷(취소가 아닌 종류 · 관측된 행 · 마감 지남 · 입찰 못 할 상태)과
 *    낮은 차수(㉠ 의 네 행이 그 자리다).
 *  * **형제에서 옮긴 거르기 넷** — 다른 갈래의 원문 · 같은 공고의 열린 차수 둘 · 앞뒤 공백이 붙은 취소
 *    라벨 · 관측 시각이 같은 원문 둘의 동률 규칙. 넷 다 그 술어를 걷는 변이에서만 갈린다.
 *  * **이름 칸의 표지** — 심은 행의 공고명과 기관명 둘에 표지를 싣는다. 그 칸이 비면 「출력에 식별
 *    정보가 없다」는 대조가 **공허해진다**(값이 NULL 이라 이어 붙여도 아무것도 늘지 않는다).
 *  * **날짜 축 둘**(ⓗ 등록일시 · ⓘ 입찰공고일시, chore/census-residue-registered-20261226) — 창의 네
 *    자리 · 경계의 날 다섯 · 「값 없음」의 갈래 넷 · 꼴이 다른 값 둘을 **두 축에 갈라** 싣는다. 한 행이
 *    두 축에 서로 다른 자리의 값을 실으므로 두 키를 맞바꾼 질의가 두 표에서 함께 붉는다. 값은 **승자
 *    원문의 원문 글자**에만 싣는다 — 등재분 투영에서 읽는 변이가 거기서 갈린다.
 *
 * **시각은 고정 리터럴이다.** 질의가 든 반입 경계가 리터럴이므로 걷기와 처음 선 때도 그 둘레의 고정
 * 시각으로 둔다 — 마감만 기준 시각에서 센 상대값이다(질의는 DB 의 `now()` 를, 이 하네스는 자기
 * [Instant.now] 를 쓰므로 그 둘의 밀리초 차이가 어느 행도 가르지 못하게 넉넉히 떨어뜨린다).
 */
abstract class RecollectionResidueOriginCensusSupport : PersistenceTestSupport() {
    private val now: Instant = Instant.now()

    /** 마감 — 기준 시각에서 넉넉히 뒤다(두 시계의 밀리초 차이가 어느 행도 가르지 못한다). */
    private val openDeadline: Instant get() = now.plus(Duration.ofDays(40))

    /** 마감이 이미 지난 행 — 후보 술어의 반개구간이 떨군다. */
    private val expiredDeadline: Instant get() = now.minus(Duration.ofDays(2))

    /** 두 모집단과 그 밖의 행 — 재는 test 들이 모두 같은 표본을 본다. */
    protected fun seedSamples() {
        seedCancelPopulation()
        seedStalePopulation()
        seedOutsidePopulation()
    }

    /**
     * ㉠ 의 네 행 — 전부 「공고 행은 열림인데 가장 늦은 원문이 취소공고」다. 운영에 남은 행이 그
     * 모양인 것은 그 원문이 **공고 종류가 계약에 등재되기 전에** 걸렸기 때문이고, 여기서는 취소 원문을
     * 공고 행에 반영하지 않고 **원문만** 더해 같은 모양을 만든다(반영하면 상태가 취소로 가 모집단에서
     * 빠진다).
     *
     * 형제에서 옮긴 거르기 넷이 여기서 갈린다 — `nov` 는 앞뒤 공백이 붙은 취소 라벨과 **열린 차수
     * 둘**을, `edge` 는 관측 시각이 같은 원문 둘(동률 규칙이 먼저 적재된 취소 원문을 고른다)을,
     * `once` 는 **다른 갈래**의 원문 하나(공고 목록이 아니므로 거르기가 보지 못한다)를 든다.
     *
     * 동률의 「먼저 적재」는 `inserted_at` 이 서버 기본값 `now()`(= **트랜잭션** 시각)여서 두 `append`
     * 가 서로 다른 트랜잭션일 때만 승자를 가른다 — 씨앗을 한 트랜잭션으로 묶으면 두 값이 같아지고
     * 승자는 다음 열쇠인 관측 키(내용 해시)로 갈려 조용히 흔들린다. 그 전제를 아래 단언이 잠근다.
     *
     * 날짜 축 둘은 **승자 원문에만** 실린다. ⓗ 는 창의 네 자리를 네 행에 하나씩 받고, ⓘ 는 같은 네
     * 행에서 「JSON null · 공백뿐 · 꼴이 다름」과 창 뒤 하나를 받는다 — 두 축의 표가 서로 다르다.
     */
    private fun seedCancelPopulation() {
        val nov = seedLowerRoundCandidate(seedNumber("C-NOV"), CONSTRUCTION, W_NOV_20, higherRoundOpen = true)
        walk(nov, W_DEC_13, PADDED_CANCEL_LABEL, dates = datesOf(D_BEFORE_WINDOW, null))
        craftFirstSeenAt(nov, C_NOV_19)

        val edge = seedLowerRoundCandidate(seedNumber("C-EDGE"), SERVICE, W_DEC_01)
        walk(edge, IMPORT_AT, CANCEL_LABEL, dates = datesOf(D_WINDOW_FIRST, D_AFTER_WINDOW_MIDNIGHT))
        walk(edge, IMPORT_AT, OTHER_KIND_LABEL)
        check(columnOf(SHARED_INSERTED_AT).single() == "0") {
            "같은 트랜잭션에 적재된 원문이 있다 — 동률 승자가 적재 차례가 아니라 관측 키로 갈린다"
        }
        craftFirstSeenAt(edge, W_DEC_01)

        val after = seedLowerRoundCandidate(seedNumber("C-AFTER"), CONSTRUCTION, W_DEC_02)
        updateNoticeColumn(after, STATUS_COLUMN, NoticeStatus.Renoticed.name, W_DEC_09)
        walk(after, W_DEC_14)
        walk(after, W_AFTER_IMPORT, CANCEL_LABEL, dates = datesOf(D_WINDOW_END_DAY, D_BLANK))
        craftFirstSeenAt(after, C_DEC_17)

        val once = seedLowerRoundCandidate(seedNumber("C-ONCE"), CONSTRUCTION, W_NOV_28)
        maskWalk(walk(once, W_NOV_28))
        walk(once, W_DEC_01_EARLY, CANCEL_LABEL, dates = datesOf(D_AFTER_WINDOW, D_BAD_SEPARATOR))
        walk(once, W_DEC_13, endpoint = SourceEndpoint.NOTICE_DETAIL)
        craftFirstSeenAt(once, C_DEC_17)
    }

    /**
     * ㉡ 의 네 행 — 유효 차수의 열린 후보이고 관측 표지가 거짓이다(심은 행의 기본 모양이다). 차수를
     * 하나만 두어 넷 다 유효 차수다.
     *
     * 날짜 축 둘의 「값 없음」 갈래 셋이 여기서 갈린다 — `nov` 는 **키가 없는** 승자 원문(쓰기 경로가
     * 등재분만 싣는 기본 모양), `after` 는 **객체가 아닌** 승자 원문, `noRaw` 는 **승자 원문 자체가
     * 없는** 행이다. `after` 의 **승자가 아닌** 원문에는 멀쩡한 날을 싣는다 — 질의가 승자 아닌 원문을
     * 읽으면 그 행이 「값 없음」에서 날 줄로 옮겨 간다.
     */
    private fun seedStalePopulation() {
        val nov = seedTopCandidate(seedNumber("S-NOV"), CONSTRUCTION, W_NOV_20)
        craftFirstSeenAt(nov, C_NOV_19)

        val edge = seedTopCandidate(seedNumber("S-EDGE"), SERVICE, W_DEC_01)
        walk(edge, IMPORT_AT, dates = datesOf(D_WINDOW_LAST_INSIDE, D_NOT_A_CALENDAR_DAY))
        craftFirstSeenAt(edge, W_DEC_01)

        val after = seedTopCandidate(seedNumber("S-AFTER"), CONSTRUCTION, W_DEC_02)
        updateNoticeColumn(after, STATUS_COLUMN, NoticeStatus.Renoticed.name, W_DEC_09)
        walk(after, W_DEC_14, dates = datesOf(D_WINDOW_FIRST, D_WINDOW_FIRST))
        walk(after, W_AFTER_IMPORT, rawText = NOT_AN_OBJECT)
        craftFirstSeenAt(after, C_DEC_17)

        val noRaw = seedTopCandidate(seedNumber("S-NORAW"), null, W_DEC_14)
        maskWalk(walk(noRaw, W_DEC_14))
        craftFirstSeenAt(noRaw, C_DEC_17)
    }

    /**
     * 모집단 **밖**의 넷 — 술어마다 하나씩 떨어진다. 취소 종류가 아닌 행은 ㉠ 의 종류 비교가, 나머지
     * 셋은 ㉡ 의 관측 표지 · 마감 반개구간 · 상태 집합이 떨군다. 이 넷만 심은 실행이 **빈 모집단**이다.
     */
    protected fun seedOutsidePopulation() {
        val other = seedLowerRoundCandidate(seedNumber("X-OTHER"), CONSTRUCTION, W_DEC_02)
        walk(other, W_DEC_14, OTHER_KIND_LABEL)

        markFactsObserved(seedTopCandidate(seedNumber("X-OBSERVED"), CONSTRUCTION, W_DEC_14))
        seedMarked(seedNumber("X-PAST"), null, W_DEC_14, TOP_ROUND, expiredDeadline)

        val cancelled = seedTopCandidate(seedNumber("X-CANCELLED"), CONSTRUCTION, W_DEC_14)
        updateNoticeColumn(cancelled, STATUS_COLUMN, NoticeStatus.Cancelled.name, W_AFTER_IMPORT)
    }

    /** 유효 차수의 열린 후보 하나 — 차수를 하나만 두므로 그 행이 곧 수집된 최고 차수다. */
    private fun seedTopCandidate(
        number: String,
        division: BusinessDivision?,
        firstWalk: Instant,
    ): NoticeId = seedMarked(number, division, firstWalk, TOP_ROUND, openDeadline)

    /**
     * 열린 후보 하나와 그 위의 `001` 차수. 위 차수가 서면 아래 행은 유효 차수가 아니라서 ㉡ 에서 빠지고
     * ㉠ 에는 그대로 든다 — 두 모집단의 차수 축을 가르는 씨앗이다.
     *
     * [higherRoundOpen] 이면 위 차수도 **열린 후보**로 두고 관측 표지를 세운다. 같은 공고의 열린 차수가
     * 둘인 세계이고, `walks` 의 차수 조건을 걷는 변이가 거기서 원문을 두 번 세어 붉는다(표지가 참이라
     * ㉡ 에는 들지 않으므로 기대 표는 움직이지 않는다).
     */
    private fun seedLowerRoundCandidate(
        number: String,
        division: BusinessDivision,
        firstWalk: Instant,
        higherRoundOpen: Boolean = false,
    ): NoticeId {
        val id = seedTopCandidate(number, division, firstWalk)
        val deadline = if (higherRoundOpen) openDeadline else expiredDeadline
        val higher = seedMarked(number, null, firstWalk, HIGHER_ROUND, deadline)
        if (higherRoundOpen) markFactsObserved(higher)
        return id
    }

    /**
     * 공고 행 하나 — **이름 칸 둘에 표지를 싣는다**(그 칸이 비면 D-3 의 대조가 공허해진다). 기관 코드는
     * 정규화가 소문자로 내리므로 표지를 담지 않고 고정 숫자다 — 그 값도 출력에 없어야 한다.
     */
    private fun seedMarked(
        number: String,
        division: BusinessDivision?,
        firstWalk: Instant,
        round: String,
        deadlineAt: Instant,
    ): NoticeId =
        seedNotice(
            number,
            observedAt = firstWalk,
            round = round,
            deadlineAt = deadlineAt,
            businessDivision = division,
            title = NoticeTitle.of("$number$TITLE_SUFFIX"),
            demandAgency = Agency(AgencyCode.of(AGENCY_CODE), AgencyName.of("$number$DEMAND_SUFFIX")),
            noticeAgency = Agency(AgencyCode.of(AGENCY_CODE), AgencyName.of("$number$NOTICE_SUFFIX")),
        )

    /**
     * 걷기 하나 — **공고 행을 건드리지 않고 원문만** 더한다. [kindLabel] 을 주면 공고 종류를 실은
     * 원문이고, 그 종류가 공고 행에 반영되지 않은 세계(계약 등재 전의 걷기)가 그 모양이다. [endpoint]
     * 를 공고 목록 밖으로 주면 이 질의의 거르기가 보지 못하는 원문이다.
     *
     * 같은 재료는 같은 관측 키를 내고 적재는 멱등이므로(`ON CONFLICT DO NOTHING`), 이미 심은 걷기의
     * 키를 집는 데에도 그대로 쓴다.
     *
     * [dates] · [rawText] 는 **원문 글자**(`raw_observation.payload`)를 싣는 두 길이고 함께 주지
     * 않는다 — 앞엣것은 날짜 키를 담은 JSON 객체를, 뒤엣것은 그 글자를 통째로 준다(객체가 아닌
     * 원문). 둘 다 주지 않으면 원문 글자가 없어 적재가 등재분 투영을 대신 싣고(출하
     * `JdbcRawObservationStore.append`), 그 투영에는 날짜 키가 없다 — 그것이 「키 없음」이다.
     */
    private fun walk(
        id: NoticeId,
        at: Instant,
        kindLabel: String? = null,
        endpoint: SourceEndpoint = SourceEndpoint.NOTICE_LIST,
        dates: List<Pair<String, String?>> = emptyList(),
        rawText: String? = null,
    ): ObservationKey {
        val identity = mapOf(RawKey(NO_KEY) to id.number.value, RawKey(ORD_KEY) to id.round.value)
        val kind = kindLabel?.let { mapOf(RawKey(KIND_KEY) to it) }.orEmpty()
        val fields = identity + kind
        val sourceText = rawText ?: dates.takeIf { it.isNotEmpty() }?.let { payloadText(fields, it) }
        return appendRawObservation(RawNoticeObservation.of(fields, endpoint, at, sourceText))
    }

    /** 공고 행이 **처음 선 때** — 쓰기 경로가 그 칸을 열거하지 않으므로(서버 기본값) 이것이 유일한 길이다. */
    private fun craftFirstSeenAt(
        id: NoticeId,
        at: Instant,
    ) = craft(CRAFT_FIRST_SEEN_AT, at.atOffset(ZoneOffset.UTC), id.round.value, id.number.value)

    /** 걷기 하나를 마스킹한다 — 그 뒤로 이 질의의 거르기가 그 원문을 보지 못한다(표지는 한 번만 간다). */
    private fun maskWalk(key: ObservationKey) = craft(MASK_WALK, key.value)

    /** 관측 표지를 참으로 올린다 — 공고 사실을 싣지 않고 표지만 세우는 경로가 출하에 없다. */
    private fun markFactsObserved(id: NoticeId) = craft(MARK_FACTS_OBSERVED, id.number.value, id.round.value)

    /**
     * 하네스가 손으로 고치는 칸 하나 — 고친 행이 하나가 아니면 던진다. 세 자리가 **한 함수**를 쓰는
     * 것은 같은 절차의 사본을 두지 않기 위해서다.
     */
    private fun craft(
        sql: String,
        vararg binds: Any,
    ) {
        dataSource().connection.use { connection ->
            connection.prepareStatement(sql).use { statement ->
                binds.forEachIndexed { index, value -> statement.setObject(index + 1, value) }
                check(statement.executeUpdate() == 1) { "손으로 고친 행이 하나가 아니다: $sql" }
            }
        }
    }

    /**
     * 표에서 한 칸을 **열로** 읽는다 — 심은 식별 값을 이 파일에 다시 적지 않으려는 자리다(표가 정본
     * 이고, 씨앗이 늘면 열도 함께 는다). 빈 칸은 `null` 그대로 돌려준다(부르는 쪽이 그것을 센다).
     */
    protected fun columnOf(sql: String): List<String?> =
        dataSource().connection.use { connection ->
            connection.prepareStatement(sql).use { statement ->
                statement.executeQuery().use { rows ->
                    buildList { while (rows.next()) add(rows.getString(1)) }
                }
            }
        }

    protected companion object {
        const val CENSUS_SQL_PROPERTY = "bidvector.census.recollectionResidueOriginSql"

        /** 형제 질의 — 같은 모집단을 처음 적은 자리이고, D-1 의 등식이 그 파일을 읽는다. */
        const val SIBLING_SQL_PROPERTY = "bidvector.census.recollectionResidueSql"

        /** 심은 행의 이름 칸이 공유하는 표지 — 열거를 두지 않으려고 글자 하나로 묶는다. */
        const val SEED_MARKER = "ORG"

        const val CANCEL_POP = "cancel_open"

        const val STALE_POP = "unobserved"

        const val ASOF_KEY = "R.asof"

        const val BOUNDARY_KEY = "R.import_boundary"

        const val HEADER_PREFIX = "R."

        private const val TOP_ROUND = "000"

        private const val HIGHER_ROUND = "001"

        private const val STATUS_COLUMN = "status"

        private const val NO_KEY = "bidNtceNo"

        private const val ORD_KEY = "bidNtceOrd"

        private const val KIND_KEY = "ntceKindNm"

        private const val TITLE_SUFFIX = "-공고명"

        private const val DEMAND_SUFFIX = "-수요기관"

        private const val NOTICE_SUFFIX = "-공고기관"

        /** 기관 코드 — 표지를 담지 못하는 칸이라(정규화가 소문자로 내린다) 숫자를 고정으로 둔다. */
        private const val AGENCY_CODE = "9900001"

        private val CANCEL_LABEL = NoticeKind.CANCELLED.label

        /** 앞뒤 공백이 붙은 취소 라벨 — 질의의 `btrim` 을 걷는 변이가 이 씨앗에서 갈린다. */
        private val PADDED_CANCEL_LABEL = " $CANCEL_LABEL "

        /** 취소가 아닌 종류 — 모집단 밖의 행과 동률 규칙의 짝에 쓴다. */
        private val OTHER_KIND_LABEL = NoticeKind.REGISTERED.label

        private val CONSTRUCTION = BusinessDivision.CONSTRUCTION

        private val SERVICE = BusinessDivision.SERVICE

        val CONSTRUCTION_LABEL: String = CONSTRUCTION.label

        val SERVICE_LABEL: String = SERVICE.label

        const val NO_DIVISION = "(없음)"

        val OPEN: String = NoticeStatus.Open.name

        val RENOTICED: String = NoticeStatus.Renoticed.name

        const val NOV = "2026-11"

        const val DEC = "2026-12"

        const val ONCE = "1회"

        const val FEW = "2~3회"

        const val MANY = "4회 이상"

        const val BEFORE_IMPORT = "반입 앞 또는 같음"

        const val AFTER_IMPORT = "반입 뒤"

        const val LATEST_WALK = "그 걷기에서"

        const val OTHER_WALK = "다른 걷기에서"

        /** ⓗ 등록일시 — 걷기가 묻는 축이고 **계약 미등재 키**라 등재분 투영에 없다(원문 글자에만 있다). */
        private const val REGISTERED_RAW_KEY = "rgstDt"

        /** ⓘ 입찰공고일시 — 등재된 키지만 두 축을 섞지 않으려고 ⓗ 와 **같은 한 자리**에서 읽는다. */
        private const val POSTED_RAW_KEY = "bidNtceDt"

        const val REGISTERED_AXIS = "h_registered_at"

        const val POSTED_AXIS = "i_posted_at"

        const val VALUE_ABSENT = "값 없음"

        const val VALUE_MALFORMED = "꼴이 다름"

        const val BEFORE_WINDOW = "창 앞"

        const val INSIDE_WINDOW = "창 안"

        const val WINDOW_END_DAY = "창의 끝날"

        const val AFTER_WINDOW = "창 뒤"

        /** 「값 없음」· 「꼴이 다름」 줄의 열쇠 — 어휘는 위 한 자리에서 온다. */
        const val ABSENT_KEY = ".$VALUE_ABSENT"

        const val MALFORMED_KEY = ".$VALUE_MALFORMED"

        const val WINDOW_OPENS_KEY = "R.walk_window_opens"

        const val WINDOW_LAST_DAY_KEY = "R.walk_window_last_day"

        /** 19 자 값에서 **날**인 앞부분의 길이 — 질의의 `left(…, 10)` 과 같은 절삭이다. */
        private const val DAY_LENGTH = 10

        /** 질의가 든 반입 경계의 라벨(KST) — 그 리터럴을 바꾸는 변이가 이 등식에서 붉는다. */
        const val IMPORT_BOUNDARY_LABEL = "2026-12-18 03:52"

        /** 질의가 든 경계와 **같은 시각** — ⓔ 의 부등호를 뒤집는 변이가 이 씨앗에서 갈린다. */
        private val IMPORT_AT: Instant = Instant.parse("2026-12-17T18:52:00Z")

        /** 그 반입 뒤의 걷기(KST 12-18 05:50) — 그날 재수집의 창 안이다. */
        private val W_AFTER_IMPORT: Instant = Instant.parse("2026-12-17T20:50:00Z")

        private val W_NOV_20: Instant = Instant.parse("2026-11-19T15:30:00Z")

        private val W_NOV_28: Instant = Instant.parse("2026-11-27T15:30:00Z")

        /** KST 12-01 00:20 — **UTC 로는 11-30** 이다(달 라벨의 띠를 가르는 씨앗, 걷기 쪽). */
        private val W_DEC_01_EARLY: Instant = Instant.parse("2026-11-30T15:20:00Z")

        /** KST 12-01 00:30 — 같은 띠 축을 처음 선 때와 걷기 양쪽에서 쓴다. */
        private val W_DEC_01: Instant = Instant.parse("2026-11-30T15:30:00Z")

        private val W_DEC_02: Instant = Instant.parse("2026-12-01T15:30:00Z")

        private val W_DEC_09: Instant = Instant.parse("2026-12-08T15:30:00Z")

        private val W_DEC_13: Instant = Instant.parse("2026-12-12T15:35:00Z")

        private val W_DEC_14: Instant = Instant.parse("2026-12-13T15:30:00Z")

        private val C_NOV_19: Instant = Instant.parse("2026-11-19T01:00:00Z")

        private val C_DEC_17: Instant = Instant.parse("2026-12-17T01:00:00Z")

        /**
         * 날짜 축 둘의 씨앗 값 — 전부 **원천의 지역 시각**(서울)으로 적은 19 자이고, 질의는 앞 열 자만
         * 읽으며 시각대를 바꾸지 않는다. 창의 두 끝은 이 가운데 [D_WINDOW_FIRST] · [D_WINDOW_END_DAY]
         * 의 날이고, 아래 라벨 둘이 그 날을 질의의 출력과 맞댄다.
         */
        const val D_BEFORE_WINDOW = "2026-11-17 23:59:59"

        /** 창의 **첫날** — 부등호를 하루 옮기는 변이가 이 씨앗에서 `창 앞` 으로 넘어간다. */
        const val D_WINDOW_FIRST = "2026-11-18 00:00:00"

        /** 창 **안의 마지막 날** — 끝날을 따로 두는 가름이 이 씨앗과 아래 것 사이에 선다. */
        const val D_WINDOW_LAST_INSIDE = "2026-12-17 23:59:00"

        /** **창의 끝날** — 그날의 재수집이 아침에 돌아, 질의가 그 날을 따로 센다. */
        const val D_WINDOW_END_DAY = "2026-12-18 05:40:00"

        /** 창 **뒤** — 끝날의 다음 날. */
        const val D_AFTER_WINDOW = "2026-12-19 18:00:00"

        /** 같은 날의 자정 — 두 축이 **같은 날을 서로 다른 행에서** 받는 자리다. */
        const val D_AFTER_WINDOW_MIDNIGHT = "2026-12-19 00:00:00"

        /** 공백뿐 — 빈 글자 비교로 바꾸는 변이가 이 씨앗을 「꼴이 다름」으로 옮긴다. */
        private const val D_BLANK = "   "

        /** 19 자인데 **구분자가 다르다** — 꼴 거르기를 걷으면 이 씨앗이 창의 끝날로 센다. */
        private const val D_BAD_SEPARATOR = "2026-12-18/09:00:00"

        /** 꼴은 19 자인데 **달력에 없는 날** — 날 판정을 걷으면 질의가 형변환에서 선다. */
        private const val D_NOT_A_CALENDAR_DAY = "2026-02-30 10:00:00"

        /** JSON 이지만 **객체가 아닌** 원문 글자 — 질의의 객체 관문이 이 씨앗에서 갈린다. */
        private const val NOT_AN_OBJECT = "[]"

        /** 질의가 든 창의 두 끝(KST 날짜) — 그 리터럴을 옮기는 변이가 이 등식에서 붉는다. */
        val WINDOW_OPENS_LABEL: String = D_WINDOW_FIRST.take(DAY_LENGTH)

        val WINDOW_LAST_DAY_LABEL: String = D_WINDOW_END_DAY.take(DAY_LENGTH)

        private const val CRAFT_FIRST_SEEN_AT =
            "UPDATE notice SET created_at = ? WHERE notice_round = ? AND notice_number = ?"

        private const val MASK_WALK =
            "UPDATE raw_observation SET pii_masked_at = now() WHERE observation_key = ?"

        /** `inserted_at` 을 둘 이상이 나눠 가진 값의 수 — 적재가 `append` 마다 한 트랜잭션이면 0 이다. */
        private const val SHARED_INSERTED_AT =
            "SELECT count(*)::text FROM (SELECT inserted_at FROM raw_observation" +
                " GROUP BY inserted_at HAVING count(*) > 1) shared"

        private const val MARK_FACTS_OBSERVED =
            "UPDATE notice SET notice_facts_observed = TRUE WHERE notice_number = ? AND notice_round = ?"

        /** 심은 이름 둘을 한 줄로 — 하나라도 비면 그 줄이 `null` 이라 「표지가 들었다」가 그 자리에서 선다. */
        const val SEEDED_NAMES = "SELECT notice_title || demand_agency_name || notice_agency_name FROM notice"

        /** 출력에 실려서는 안 되는 식별 값 **전수** — 표에서 읽으므로 씨앗이 늘면 이 열도 함께 는다. */
        const val SEEDED_IDENTIFIERS =
            "SELECT notice_number FROM notice UNION ALL SELECT notice_title FROM notice" +
                " UNION ALL SELECT demand_agency_name FROM notice UNION ALL SELECT notice_agency_name FROM notice" +
                " UNION ALL SELECT demand_agency_code FROM notice UNION ALL SELECT notice_agency_code FROM notice" +
                " UNION ALL SELECT observation_key FROM raw_observation"

        /** 모집단 이름은 **한 자리에만** 둔다 — 질의의 `pop_names` 와 같은 규율이다. */
        private const val POP_SHAPE = "($CANCEL_POP|$STALE_POP)"

        private const val MONTH_SHAPE = """\d{4}-\d{2}"""

        private const val DAY_SHAPE = """\d{4}-\d{2}-\d{2}"""

        /** 날짜 축 둘의 이름도 **한 자리에만** 둔다(모집단 이름과 같은 규율). */
        private const val DATE_AXIS_SHAPE = "($REGISTERED_AXIS|$POSTED_AXIS)"

        private const val WINDOW_PLACE_SHAPE = "($BEFORE_WINDOW|$INSIDE_WINDOW|$WINDOW_END_DAY|$AFTER_WINDOW)"

        /** 닫힌 어휘 둘은 **도메인에서** 뽑는다 — 라벨·상태가 느는 날 이 꼴도 함께 움직인다. */
        private val DIVISION_SHAPE =
            (BusinessDivision.entries.map { it.label } + Regex.escape(NO_DIVISION)).joinToString("|")

        private val STATUS_SHAPE = biddableStatuses().joinToString("|") { it.name }

        val KEY_SHAPES =
            listOf(
                Regex("""^\Q$ASOF_KEY\E$"""),
                Regex("""^\Q$BOUNDARY_KEY\E$"""),
                Regex("""^$POP_SHAPE\.a_rows$"""),
                Regex("""^$POP_SHAPE\.b_created_month\.$MONTH_SHAPE$"""),
                Regex("""^$POP_SHAPE\.c_first_walk_month\.$MONTH_SHAPE$"""),
                Regex("""^$POP_SHAPE\.c_last_walk_month\.$MONTH_SHAPE$"""),
                Regex("""^$POP_SHAPE\.c_without_raw$"""),
                Regex("""^$POP_SHAPE\.d_walk_shape\.($ONCE|$FEW|$MANY)$"""),
                Regex("""^$POP_SHAPE\.e_last_walk_vs_import\.($BEFORE_IMPORT|$AFTER_IMPORT)$"""),
                Regex("""^$POP_SHAPE\.f_row_from_latest_walk\.($LATEST_WALK|$OTHER_WALK)$"""),
                Regex("""^$POP_SHAPE\.g_division\.($DIVISION_SHAPE)$"""),
                Regex("""^$POP_SHAPE\.g_status\.($STATUS_SHAPE)$"""),
                Regex("""^\Q$WINDOW_OPENS_KEY\E$"""),
                Regex("""^\Q$WINDOW_LAST_DAY_KEY\E$"""),
                Regex("""^$POP_SHAPE\.$DATE_AXIS_SHAPE\.($VALUE_ABSENT|$VALUE_MALFORMED)$"""),
                Regex("""^$POP_SHAPE\.${DATE_AXIS_SHAPE}_window\.$WINDOW_PLACE_SHAPE$"""),
                Regex("""^$POP_SHAPE\.${DATE_AXIS_SHAPE}_day\.$DAY_SHAPE$"""),
            )

        /** 날짜 축 둘의 이름 — 줄을 **축마다** 세는 자리가 함께 쓴다. */
        val DATE_AXES = listOf(REGISTERED_AXIS, POSTED_AXIS)

        /**
         * 모집단이 빌 때 나는 줄 **전수** — 머리말이 「0 이어도 언제나 난다」고 적은 것뿐이고 ⓑ ~ ⓖ 와
         * 날짜 축의 창 · 날 줄은 한 줄도 없다(값이 없는 어휘에 0 을 지어내지 않는다).
         */
        val EMPTY_POPULATION_KEYS =
            setOf(ASOF_KEY, BOUNDARY_KEY, WINDOW_OPENS_KEY, WINDOW_LAST_DAY_KEY) +
                listOf(CANCEL_POP, STALE_POP).flatMap { pop ->
                    listOf("$pop.a_rows", "$pop.c_without_raw") +
                        DATE_AXES.flatMap { listOf("$pop.$it$ABSENT_KEY", "$pop.$it$MALFORMED_KEY") }
                }

        val ASOF_SHAPE = Regex("""^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$""")

        val COUNT_SHAPE = Regex("""^\d+$""")

        val SINGLE_QUOTED = Regex("'([^']*)'")

        /** 심은 공고번호 — 접두사 하나를 공유한다(표지와 같은 글자다). */
        private fun seedNumber(suffix: String): String = "$SEED_MARKER-$suffix"

        private val PAYLOAD_JSON = ObjectMapper()

        /** 축 둘의 값 한 쌍 — **원문 키의 글자는 위 한 자리**에 있고 씨앗은 값만 고른다. */
        private fun datesOf(
            registeredAt: String?,
            postedAt: String?,
        ): List<Pair<String, String?>> = listOf(REGISTERED_RAW_KEY to registeredAt, POSTED_RAW_KEY to postedAt)

        /**
         * 승자 원문의 **원문 글자** — 적재가 이 글자를 재직렬화 없이 `raw_observation.payload` 에 그대로
         * 싣는다(출하 `JdbcRawObservationStore.append`). 등재분 투영은 계약이 있는 키만 담으므로
         * (`ObservationPayloadCodec.encode`) **미등재 키는 이 길로만** 실린다. 값이 `null` 이면 JSON
         * null 이다. 직렬화는 이미 든 라이브러리가 하고 이스케이프를 손으로 짜지 않는다.
         */
        private fun payloadText(
            fields: Map<RawKey, String>,
            dates: List<Pair<String, String?>>,
        ): String {
            val named: Map<String, String?> = fields.mapKeys { (key, _) -> key.name }
            return PAYLOAD_JSON.writeValueAsString(named + dates)
        }

        /** 창과의 자리 한 줄의 열쇠. */
        fun windowKey(where: String): String = "_window.$where"

        /** 날 한 줄의 열쇠 — 19 자 씨앗에서 **앞 열 자**를 떼어 만든다(질의와 같은 절삭). */
        fun dayKey(value: String): String = "_day.${value.take(DAY_LENGTH)}"

        /**
         * 한 축의 줄 전수를 「어휘 → 수」로 — 접두사를 지운 나머지가 그 축의 어휘다. 날짜 축 둘은 그
         * 나머지가 어휘 하나가 아니라 **그 줄이 무엇인가**다([ABSENT_KEY] · [MALFORMED_KEY] ·
         * [windowKey] · [dayKey]) — 같은 등식이 네 가지를 한 번에 맞댄다.
         */
        fun axisOf(
            census: Map<String, String>,
            pop: String,
            axis: String,
        ): Map<String, Long> {
            val prefix = "$pop.$axis"
            return census
                .filterKeys { it.startsWith(prefix) }
                .mapKeys { it.key.removePrefix(prefix) }
                .mapValues { it.value.toLong() }
        }

        /** 질의가 상태 글자를 적은 **그 한 줄**에서 집합을 뽑는다(줄이 하나가 아니면 던진다). */
        fun censusStatuses(): Set<String> {
            val lines = censusSqlPath(CENSUS_SQL_PROPERTY).readText().lines()
            return censusStatusLiterals(lines.single { it.contains(CENSUS_STATUS_IN_MARKER) })
        }
    }
}
