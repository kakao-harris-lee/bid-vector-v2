package bidvector.adapters.snapshot

import com.fasterxml.jackson.core.JsonFactory
import com.fasterxml.jackson.core.JsonGenerator
import com.fasterxml.jackson.core.json.JsonWriteFeature
import java.io.StringWriter
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

/** Jackson으로 직렬화하는 스냅숏 값. 객체 필드는 선언 순서를 유지한다. */
internal sealed interface SnapshotJson {
    data class Text(
        val value: String,
    ) : SnapshotJson

    data class Number(
        val literal: String,
    ) : SnapshotJson

    data class Bool(
        val value: Boolean,
    ) : SnapshotJson

    data object Null : SnapshotJson

    data class Arr(
        val items: List<SnapshotJson>,
    ) : SnapshotJson

    /** 키-값 **목록**이다(맵이 아니다) — 선언 순서가 출력 순서다. */
    data class Obj(
        val fields: List<Pair<String, SnapshotJson>>,
    ) : SnapshotJson
}

// 짧은 표기가 없는 제어문자의 hex 는 **소문자**다 — 표기를 섞어 쓰지 않으면 같은 입력이 같은
// 바이트를 낸다(재현성). Jackson 기본은 대문자이고, 이 바이트는 스냅숏 행·원장·찢긴 조각
// 파일로 그대로 쓰이며 `RunStateDirectory` 의 누적 해시 재료이기도 하다.
//
// **이 규칙의 범위는 이 파일의 산출물뿐이다**(PR #230 cr r2 M-2). 형제 파일 `KonepsJson` 의 render 는
// Jackson 기본인 **대문자** hex 를 낸다 — 그쪽 바이트도 영속 payload 와 `ObservationKey` 재료라, 표기를
// 맞추는 것이 **이미 저장된 행의 바이트를 바꾸는 일**이어서 그 라운드가 받지 않았다. 그래서 두 축은
// 각자 자기 표기를 test 로 못박아 두고, 재현성은 **축 안에서** 선다. 축 사이로 값을 옮기는 변경은
// hex 표기가 달라진다는 것을 먼저 알고 해야 한다 — 통일은 영속 바이트를 바꾸므로 별 결정이다.
private val SNAPSHOT_JSON_FACTORY =
    JsonFactory
        .builder()
        .configure(JsonWriteFeature.WRITE_HEX_UPPER_CASE, false)
        .build()

internal fun SnapshotJson.render(): String {
    val output = StringWriter()
    SNAPSHOT_JSON_FACTORY.createGenerator(output).use { generator -> generator.writeSnapshot(this) }
    return output.toString()
}

private fun JsonGenerator.writeSnapshot(value: SnapshotJson) {
    when (value) {
        is SnapshotJson.Text -> {
            writeString(value.value)
        }

        is SnapshotJson.Number -> {
            writeNumber(value.literal)
        }

        is SnapshotJson.Bool -> {
            writeBoolean(value.value)
        }

        SnapshotJson.Null -> {
            writeNull()
        }

        is SnapshotJson.Arr -> {
            writeStartArray()
            value.items.forEach(::writeSnapshot)
            writeEndArray()
        }

        is SnapshotJson.Obj -> {
            writeStartObject()
            value.fields.forEach { (key, item) ->
                writeFieldName(key)
                writeSnapshot(item)
            }
            writeEndObject()
        }
    }
}

/**
 * 스칼라 칸을 JSON 값으로 — `null` 은 전부 [SnapshotJson.Null] 이다(칸을 빼지 않는다). 소비 쪽 판독이
 * fail-closed 라 **키가 빠지면 거부**된다: 「값이 없다」와 「칸이 없다」는 다른 것이고, 스냅숏이 말하는
 * 것은 앞쪽이다.
 */
internal fun jsonText(value: String?): SnapshotJson = value?.let { SnapshotJson.Text(it) } ?: SnapshotJson.Null

internal fun jsonBool(value: Boolean?): SnapshotJson = value?.let { SnapshotJson.Bool(it) } ?: SnapshotJson.Null

internal fun jsonCount(value: Int?): SnapshotJson =
    value?.let { SnapshotJson.Number(it.toString()) } ?: SnapshotJson.Null

internal fun jsonDate(value: LocalDate): SnapshotJson = SnapshotJson.Text(value.toString())

/** 날짜 결측은 **행 단위 제외**의 입력이다(v3) — 대체값을 지어내지 않는다. */
internal fun jsonDateOrNull(value: LocalDate?): SnapshotJson =
    value?.let { SnapshotJson.Text(it.toString()) } ?: SnapshotJson.Null

internal fun jsonInstant(value: Instant?): SnapshotJson =
    value?.let { SnapshotJson.Text(it.toString()) } ?: SnapshotJson.Null

/**
 * 금액은 **정수 리터럴**이다. **여기 오는 값은 이미 정수다**(D-6G2d-15) — 소수부의 처분은 조립이
 * 정하고 그 자리가 계수한다.
 *
 * 소수부가 여기까지 왔다면 **조립을 거치지 않은 생산자**가 생겼다는 뜻이고, 그것을 조용한 `null` 로
 * 접지 않는다(cr r4 ⑥). 조용히 접으면 그 경로의 결측이 계수되지 않은 채 스냅숏에 실리고, 판독은
 * 「값이 없는 칸」과 「셈에서 빠진 칸」을 구별할 수 없다 — 이 slice 가 고치고 있는 결함 계열 그대로다.
 * 반올림도 하지 않는다: 지어낸 값이 채점에 들어가는 것이 결측보다 나쁘다.
 */
internal fun jsonAmount(value: BigDecimal?): SnapshotJson {
    if (value == null) return SnapshotJson.Null
    check(value.isWonInteger()) { AMOUNT_NOT_TALLIED }
    return SnapshotJson.Number(value.setScale(0).toPlainString())
}

/**
 * 계수되지 않은 소수 금액 — 조립([AssemblyTally])을 지나지 않은 생산자만 낼 수 있다. 사람이 읽을
 * 문장이고, 값은 싣지 않는다(금액은 공시 대상이 아니다).
 */
internal const val AMOUNT_NOT_TALLIED = "금액의 소수부는 조립에서 계수하고 비운다 — 렌더에 소수가 오면 그 경로가 조립을 거치지 않았다"

/** 비율은 지수 표기 없이 — `1E-2` 는 JSON 으로 유효하지만 같은 값이 두 표기를 갖게 된다(재현성). */
internal fun jsonRate(value: BigDecimal?): SnapshotJson =
    value?.let { SnapshotJson.Number(it.toPlainString()) } ?: SnapshotJson.Null

internal fun <T> List<T>?.jsonArrayOrNull(map: (List<T>) -> List<SnapshotJson>): SnapshotJson =
    this?.let { SnapshotJson.Arr(map(it)) } ?: SnapshotJson.Null
