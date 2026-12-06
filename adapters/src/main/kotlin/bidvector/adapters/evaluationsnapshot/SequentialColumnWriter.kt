package bidvector.adapters.evaluationsnapshot

import java.math.BigDecimal
import java.sql.Connection
import java.sql.Date
import java.sql.PreparedStatement
import java.sql.Timestamp
import java.sql.Types
import java.time.Instant
import java.time.LocalDate

/**
 * `PreparedStatement` 의 자리 번호를 **흐르는 색인**으로 채운다 — 호출부가 번호를 적지 않는다.
 *
 * 왜 따로 있는가: 번호를 손으로 적으면 열 순서를 고치는 편집이 한 칸을 빼먹고, 그러면 값이 **옆
 * 칸에** 들어간다(계정 축이 다른 칸에 묶이는 꼴). 열 ↔ 값 매핑(「무엇을 어느 어휘로 적는가」)은
 * [EvaluationSnapshotBinder] 가 지고, 이 class 는 **칸 기계**만 진다 — 그 둘이 한 class 에 있으면
 * V32 의 어휘를 고치는 사람과 JDBC 자리 번호를 고치는 사람이 같은 자리를 읽는다.
 *
 * [boundCount] 는 **등식의 입력**이다: 바인더가 「적은 칸 수 == 열 수」를 그 값으로 단언한다.
 */
internal class SequentialColumnWriter(
    private val statement: PreparedStatement,
    private val connection: Connection,
) {
    private var index = 1

    val boundCount: Int get() = index - 1

    fun text(value: String) = statement.setString(index++, value)

    fun nullableText(value: String?) =
        if (value == null) statement.setNull(index++, Types.VARCHAR) else statement.setString(index++, value)

    fun int(value: Int) = statement.setInt(index++, value)

    fun long(value: Long) = statement.setLong(index++, value)

    fun boolean(value: Boolean) = statement.setBoolean(index++, value)

    fun instant(value: Instant) = statement.setTimestamp(index++, Timestamp.from(value))

    fun nullableDate(value: LocalDate?) =
        if (value == null) statement.setNull(index++, Types.DATE) else statement.setDate(index++, Date.valueOf(value))

    fun nullableNumeric(value: BigDecimal?) =
        if (value == null) statement.setNull(index++, Types.NUMERIC) else statement.setBigDecimal(index++, value)

    fun textArray(values: List<String>) =
        statement.setArray(index++, connection.createArrayOf("text", values.toTypedArray()))

    fun nullableTextArray(values: List<String>?) =
        if (values == null) statement.setNull(index++, Types.ARRAY) else textArray(values)
}
