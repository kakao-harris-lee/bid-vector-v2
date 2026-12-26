package bidvector.adapters.evaluation

import bidvector.procurement.RawKey
import com.fasterxml.jackson.databind.ObjectMapper

/**
 * chore/census-residue-registered-20261226 — **재수집 잔여의 출처** 조사 질의에 더한 날짜 축 둘(ⓗ 등록
 * 일시 · ⓘ 입찰공고일시)과 D-8 의 어휘 · 씨앗 값 · 도우미. [RecollectionResidueOriginCensusSupport] 에서
 * **갈라 나온** 자리다 — 한 파일이 저장소의 크기 한도를 넘었고(수정 라운드 1), 한도를 올리거나 예외로
 * 등재하지 않았다.
 *
 * 선언을 **최상위**로 두는 까닭은 가르는 방향이 한쪽이 아니기 때문이다 — 심는 파일의 있던 씨앗이
 * [datesOf] 와 날 값을 쓰고, 재는 쪽이 꼴과 열쇠를 쓴다. 상속으로 가르면 어느 쪽에 두어도 한 방향이
 * 막힌다(상위의 companion 을 하위가 읽는 길뿐이다). 같은 패키지의 최상위 선언은 양쪽에서 **이름
 * 그대로** 보이고, 이 패키지에 이미 그 꼴이 있다(`CensusStatusLiterals.kt` · 출하의
 * `biddableStatuses`).
 *
 * 날짜 축이 잠그는 것 — 창의 네 자리 · 경계의 날 다섯 · 「값 없음」의 갈래 넷 · 꼴이 다른 값. 값은
 * **승자 원문의 원문 글자**에만 싣는다(등재분 투영에서 읽는 변이가 거기서 갈린다). 한 행이 두 축에 서로
 * 다른 자리의 값을 실으므로 두 키를 맞바꾼 질의가 두 표에서 함께 붉는다.
 *
 * 아래 첫 둘은 그 **원문 키**다 — ⓗ 등록일시는 걷기가 묻는 축이고 **계약 미등재 키**라 등재분 투영에
 * 없다(원문 글자에만 있다). ⓘ 입찰공고일시는 등재된 키지만 두 축을 섞지 않으려고 **같은 한 자리**에서
 * 읽는다. 둘은 **이 파일 안에서만** 쓰인다(값을 고르는 자리가 [datesOf] 와 아래 장면 표뿐이다).
 */
private const val REGISTERED_RAW_KEY = "rgstDt"

private const val POSTED_RAW_KEY = "bidNtceDt"

internal const val REGISTERED_AXIS = "h_registered_at"

internal const val POSTED_AXIS = "i_posted_at"

internal const val VALUE_ABSENT = "값 없음"

internal const val VALUE_MALFORMED = "꼴이 다름"

internal const val BEFORE_WINDOW = "창 앞"

internal const val INSIDE_WINDOW = "창 안"

internal const val WINDOW_END_DAY = "창의 끝날"

internal const val AFTER_WINDOW = "창 뒤"

/** 「값 없음」· 「꼴이 다름」 줄의 열쇠 — 어휘는 위 한 자리에서 온다. */
internal const val ABSENT_KEY = ".$VALUE_ABSENT"

internal const val MALFORMED_KEY = ".$VALUE_MALFORMED"

/** D-8 의 줄 — 모집단마다 하나이고 축에 매이지 않는다(승자 원문 하나의 성질이다). */
internal const val PROJECTION_KEY = "j_raw_is_projection"

internal const val WINDOW_OPENS_KEY = "R.walk_window_opens"

internal const val WINDOW_LAST_DAY_KEY = "R.walk_window_last_day"

/** 19 자 값에서 **날**인 앞부분의 길이 — 질의의 `left(…, 10)` 과 같은 절삭이다. */
private const val DAY_LENGTH = 10

/**
 * 날짜 축 둘의 씨앗 값 — 전부 **원천의 지역 시각**(서울)으로 적은 19 자이고, 질의는 앞 열 자만 읽으며
 * 시각대를 바꾸지 않는다. 창의 두 끝은 이 가운데 [D_WINDOW_FIRST] · [D_WINDOW_END_DAY] 의 날이고,
 * 아래 라벨 둘이 그 날을 질의의 출력과 맞댄다.
 */
internal const val D_BEFORE_WINDOW = "2026-11-17 23:59:59"

/** 창의 **첫날** — 부등호를 하루 옮기는 변이가 이 씨앗에서 `창 앞` 으로 넘어간다. */
internal const val D_WINDOW_FIRST = "2026-11-18 00:00:00"

/** 창 **안의 마지막 날** — 끝날을 따로 두는 가름이 이 씨앗과 아래 것 사이에 선다. */
internal const val D_WINDOW_LAST_INSIDE = "2026-12-17 23:59:00"

/** **창의 끝날** — 그날의 재수집이 아침에 돌아, 질의가 그 날을 따로 센다. */
internal const val D_WINDOW_END_DAY = "2026-12-18 05:40:00"

/** 창 **뒤** — 끝날의 다음 날. */
internal const val D_AFTER_WINDOW = "2026-12-19 18:00:00"

/** 같은 날의 자정 — 두 축이 **같은 날을 서로 다른 행에서** 받는 자리다. */
internal const val D_AFTER_WINDOW_MIDNIGHT = "2026-12-19 00:00:00"

/** 공백뿐 — 빈 글자 비교로 바꾸는 변이가 이 씨앗을 「꼴이 다름」으로 옮긴다. */
internal const val D_BLANK = "   "

/** 19 자인데 **구분자가 다르다** — 꼴 거르기를 걷으면 이 씨앗이 창의 끝날로 센다. */
internal const val D_BAD_SEPARATOR = "2026-12-18/09:00:00"

/** 꼴은 19 자인데 **달력에 없는 날** — 날 판정을 걷으면 질의가 형변환에서 선다. */
internal const val D_NOT_A_CALENDAR_DAY = "2026-02-30 10:00:00"

/** JSON 이지만 **객체가 아닌** 원문 글자 — 질의의 객체 관문이 이 씨앗에서 갈린다. */
internal const val NOT_AN_OBJECT = "[]"

/**
 * **판독되지 않는** 원문 글자 — 닫히지 않은 객체라 `jsonb` 가 거부한다. ⓙ 의 판독 관문(`CASE WHEN
 * pg_input_is_valid …`)을 걷는 변이가 이 씨앗에서 형변환에 선다.
 */
internal const val UNREADABLE_RAW = """{"bidNtceNo":"""

/**
 * 계약 **밖**의 일시 키 하나 — 「진짜 원문인데 ⓗ 의 키만 없는 행」이 이 키로 선다(투영이라면 있을 수
 * 없는 키다). 계약 밖이라는 것은 출하의 `CanonicalizeBlankValuesTest` 가 계약 밖 일시 키로 든 일곱에
 * 이 이름이 들어 있다는 뜻이고, 이 질의는 그 키를 읽지 않는다.
 */
private const val OTHER_UNREGISTERED_KEY = "chgDt"

/** 19 자 **뒤에 글자가 더 붙은** 값 — 꼴의 끝 앵커를 떼면 창의 끝날로 센다. */
private const val D_TRAILING_TEXT = "2026-12-18 05:40:00Z"

/** 해가 **ASCII 밖 숫자**인 값 — 꼴을 지나더라도 앞 열 자가 달력의 날이 아니다(둘 다 「꼴이 다름」). */
private const val D_FULLWIDTH_DIGITS = "２０２６-12-17 09:00:00"

/** **탭뿐** — `btrim` 이 스페이스만 걷으므로 「값 없음」이 아니라 「꼴이 다름」으로 떨어진다. */
private const val D_TABS = "\t\t"

/** 질의가 든 창의 두 끝(KST 날짜) — 그 리터럴을 옮기는 변이가 이 등식에서 붉는다. */
internal val WINDOW_OPENS_LABEL: String = D_WINDOW_FIRST.take(DAY_LENGTH)

internal val WINDOW_LAST_DAY_LABEL: String = D_WINDOW_END_DAY.take(DAY_LENGTH)

internal const val DAY_SHAPE = """\d{4}-\d{2}-\d{2}"""

/** 날짜 축 둘의 이름도 **한 자리에만** 둔다(모집단 이름과 같은 규율). */
internal const val DATE_AXIS_SHAPE = "($REGISTERED_AXIS|$POSTED_AXIS)"

internal const val WINDOW_PLACE_SHAPE = "($BEFORE_WINDOW|$INSIDE_WINDOW|$WINDOW_END_DAY|$AFTER_WINDOW)"

/** 날짜 축 둘의 이름 — 줄을 **축마다** 세는 자리가 함께 쓴다. */
internal val DATE_AXES = listOf(REGISTERED_AXIS, POSTED_AXIS)

/**
 * ㉠ 전용 장면의 행 다섯 — 접미사마다 두 축의 값 한 쌍이다. ⓗ 가 창의 **네 자리를 모두** 받고 창 안을
 * **두 번** 받으며(같은 날의 두 행 — 수 칸이 1 이 아닌 자리), ⓘ 는 같은 네 자리를 **다른 행에서** 받고
 * 꼴이 다른 값 하나를 든다.
 */
internal val CANCEL_SCENE_ROWS: Map<String, List<Pair<String, String?>>> =
    mapOf(
        "D-C1" to datesOf(D_BEFORE_WINDOW, D_WINDOW_LAST_INSIDE),
        "D-C2" to datesOf(D_WINDOW_FIRST, D_WINDOW_END_DAY),
        "D-C3" to datesOf(D_WINDOW_END_DAY, D_AFTER_WINDOW),
        "D-C4" to datesOf(D_AFTER_WINDOW, D_BEFORE_WINDOW),
        "D-C5" to datesOf(D_WINDOW_FIRST, D_TRAILING_TEXT),
    )

/**
 * ㉡ 전용 장면의 행 일곱 — ⓗ 가 창의 네 자리와 **꼴이 다른 값 둘**(끝 앵커가 아니라 ASCII 밖 숫자 ·
 * 탭뿐)을 받고, ⓘ 가 창 뒤를 **서로 다른 리터럴의 같은 날**로 두 번, 창 안을 **같은 리터럴**로 두 번
 * 받는다. 앞엣것은 날 절삭을, 뒤엣것은 `dated` 에 `DISTINCT` 를 넣는 변이를 가른다.
 *
 * 마지막 `D-S8` 은 **진짜 원문인데 ⓗ 의 키만 없는 행**이다 — 계약 밖 키 하나를 실어 투영과 같지 않게
 * 두었다. ⓗ 의 「값 없음」은 그만큼 늘고 ⓙ 는 **그대로**여야 한다: ⓙ 를 「그 키가 없는 행」으로 바꿔
 * 치우는 변이가 그 둘을 접으면 여기서 붉는다.
 */
internal val STALE_SCENE_ROWS: Map<String, List<Pair<String, String?>>> =
    mapOf(
        "D-S1" to datesOf(D_BEFORE_WINDOW, D_AFTER_WINDOW),
        "D-S2" to datesOf(D_WINDOW_LAST_INSIDE, D_BEFORE_WINDOW),
        "D-S3" to datesOf(D_WINDOW_END_DAY, D_WINDOW_LAST_INSIDE),
        "D-S4" to datesOf(D_AFTER_WINDOW, D_WINDOW_END_DAY),
        "D-S5" to datesOf(D_FULLWIDTH_DIGITS, D_AFTER_WINDOW_MIDNIGHT),
        "D-S6" to datesOf(D_TABS, D_WINDOW_LAST_INSIDE),
        "D-S8" to listOf(POSTED_RAW_KEY to D_AFTER_WINDOW, OTHER_UNREGISTERED_KEY to D_WINDOW_FIRST),
    )

/** 승자 원문이 **등재분 투영 그대로**인 행 하나 — 걷기를 더하지 않아 공고 행을 심은 관측이 승자다. */
internal const val PROJECTION_SCENE_ROW = "D-S7"

/** 승자 원문이 **판독되지 않는** 행 하나 — ⓗ · ⓘ 는 「값 없음」이고 ⓙ 는 그 행을 세지 않는다. */
internal const val UNREADABLE_SCENE_ROW = "D-S9"

/**
 * ㉠ 장면에서 **위 차수도 열어 두는** 행 하나 — 그 차수는 걷기가 없어 승자가 등재분 투영이고(ⓙ 가 참인
 * 행), 관측 표지를 세워 두므로 어느 모집단에도 들지 않는다. ⓙ 의 **차수 조건**(`q.ord = g.ord`)을 걷는
 * 변이가 그 참을 이 모집단의 수로 끌어와 붉는다.
 */
internal const val OPEN_SIBLING_ROUND_SCENE_ROW = "D-C1"

private val PAYLOAD_JSON = ObjectMapper()

/** 축 둘의 값 한 쌍 — **원문 키의 글자는 위 한 자리**에 있고 씨앗은 값만 고른다. */
internal fun datesOf(
    registeredAt: String?,
    postedAt: String?,
): List<Pair<String, String?>> = listOf(REGISTERED_RAW_KEY to registeredAt, POSTED_RAW_KEY to postedAt)

/**
 * 승자 원문의 **원문 글자** — 적재가 이 글자를 재직렬화 없이 `raw_observation.payload` 에 그대로 싣는다
 * (출하 `JdbcRawObservationStore.append`). 등재분 투영은 계약이 있는 키만 담으므로
 * (`ObservationPayloadCodec.encode`) **미등재 키는 이 길로만** 실린다. 값이 `null` 이면 JSON null 이다.
 * 직렬화는 이미 든 라이브러리가 하고 이스케이프를 손으로 짜지 않는다.
 */
internal fun payloadText(
    fields: Map<RawKey, String>,
    dates: List<Pair<String, String?>>,
): String {
    val named: Map<String, String?> = fields.mapKeys { (key, _) -> key.name }
    return PAYLOAD_JSON.writeValueAsString(named + dates)
}

/**
 * 전용 장면이 한 (모집단 · 축)에서 받는 **줄 전수** — 창의 네 자리와 네 날이 **다 선다**는 것이 그
 * 장면의 요점이라 꼴은 넷이 같고 갈리는 것은 수뿐이다(그래서 한 자리에 둔다 — 같은 표를 네 번 적으면
 * 중복 래칫이 그 사본을 센다). 수는 **부르는 쪽이 씨앗 리터럴에서** 적고 여기서 짓지 않는다. 빠진
 * 열쇠를 지어내지도 않는다 — 네 자리와 네 날은 장면이 실제로 심은 것뿐이다.
 */
internal fun dateAxisSceneRows(
    absent: Long,
    malformed: Long,
    insideDay: String,
    insideCount: Long = 1L,
    afterCount: Long = 1L,
): Map<String, Long> =
    mapOf(
        ABSENT_KEY to absent,
        MALFORMED_KEY to malformed,
        windowKey(BEFORE_WINDOW) to 1L,
        windowKey(INSIDE_WINDOW) to insideCount,
        windowKey(WINDOW_END_DAY) to 1L,
        windowKey(AFTER_WINDOW) to afterCount,
        dayKey(D_BEFORE_WINDOW) to 1L,
        dayKey(insideDay) to insideCount,
        dayKey(D_WINDOW_END_DAY) to 1L,
        dayKey(D_AFTER_WINDOW) to afterCount,
    )

/** 창과의 자리 한 줄의 열쇠. */
internal fun windowKey(where: String): String = "_window.$where"

/** 날 한 줄의 열쇠 — 19 자 씨앗에서 **앞 열 자**를 떼어 만든다(질의와 같은 절삭). */
internal fun dayKey(value: String): String = "_day.${value.take(DAY_LENGTH)}"

/**
 * 한 축의 줄 전수를 「어휘 → 수」로 — 접두사를 지운 나머지가 그 축의 어휘다. 날짜 축 둘은 그 나머지가
 * 어휘 하나가 아니라 **그 줄이 무엇인가**다([ABSENT_KEY] · [MALFORMED_KEY] · [windowKey] · [dayKey]) —
 * 같은 등식이 네 가지를 한 번에 맞댄다.
 */
internal fun axisOf(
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
