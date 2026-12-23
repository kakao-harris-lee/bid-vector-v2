package bidvector.adapters.qualification

import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.procurement.NoticeId
import bidvector.qualification.LicenseName
import bidvector.qualification.LmtGrpNo
import bidvector.qualification.LmtSno
import bidvector.qualification.RequirementCollection
import bidvector.qualification.RequirementRow
import bidvector.qualification.RequirementSourceField
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.sql.SQLException
import java.time.Instant

/**
 * [JdbcRequirementStore] — `RequirementCollection`의 세 갈래(D-6F5-4)를 표가 잃지 않게
 * 왕복하는지를 각각 잠근다. 「수집 실패」가 「없음」으로 접히거나 그 반대가 되면(6F-5 우회
 * 1) 이 test들 중 하나 이상이 FAIL한다 — 세 갈래를 서로 다른 assertion으로 분리해 둔다
 * (게이트가 자기 입력을 재계산해 항진명제가 되는 함정, 6F-2·6F-6 HIGH를 피하려고
 * `RequirementCollection` 값을 이 test가 직접 조립하고 store가 낸 값과 비교한다 — store
 * 내부 매핑을 다시 쓰지 않는다).
 */
class JdbcRequirementStoreTest : PersistenceTestSupport() {
    private val now = Instant.parse("2026-09-19T00:00:00Z")

    private fun store() = JdbcRequirementStore(dataSource())

    /** 공고 한 행 — 심는 법은 공용 하네스 하나다(`PersistenceTestSupport.seedNotice`). */
    private fun insertNotice(number: String): NoticeId = seedNotice(number, observedAt = now)

    @Test
    fun `저장한 적 없는 공고는 DataAbsent 를 낸다`() {
        val id = insertNotice("REQ-ABSENT")

        store().find(id) shouldBe RequirementCollection.DataAbsent
    }

    @Test
    fun `CollectionFailed 를 저장하면 CollectionFailed 로 복원된다`() {
        val id = insertNotice("REQ-FAILED")

        store().save(id, RequirementCollection.CollectionFailed)

        store().find(id) shouldBe RequirementCollection.CollectionFailed
    }

    @Test
    fun `Collected 빈 목록을 저장하면 빈 목록으로 복원된다 — DataAbsent 로 접히지 않는다`() {
        val id = insertNotice("REQ-COLLECTED-EMPTY")

        store().save(id, RequirementCollection.Collected(emptyList()))

        store().find(id) shouldBe RequirementCollection.Collected(emptyList())
    }

    @Test
    fun `Parsed 행 하나를 저장하면 groupNo·sourceField·licenseNames 를 그대로 복원한다`() {
        val id = insertNotice("REQ-PARSED")
        val row =
            RequirementRow.Parsed(
                groupNo = LmtGrpNo("001"),
                serialNo = LmtSno("01"),
                sourceField = RequirementSourceField.LcnsLmtNm,
                licenseNames = listOf(LicenseName("전기공사업"), LicenseName("정보통신공사업")),
            )

        store().save(id, RequirementCollection.Collected(listOf(row)))

        store().find(id) shouldBe RequirementCollection.Collected(listOf(row))
    }

    @Test
    fun `groupNo 결측 Parsed 행은 null 그대로 복원된다 — Ungrouped 왕복`() {
        val id = insertNotice("REQ-UNGROUPED")
        val row =
            RequirementRow.Parsed(
                groupNo = null,
                serialNo = LmtSno("01"),
                sourceField = RequirementSourceField.PermsnIndstrytyList,
                licenseNames = listOf(LicenseName("건설업")),
            )

        store().save(id, RequirementCollection.Collected(listOf(row)))

        store().find(id) shouldBe RequirementCollection.Collected(listOf(row))
    }

    @Test
    fun `Unparsable 행은 serialNo 만으로 복원된다`() {
        val id = insertNotice("REQ-UNPARSABLE")
        val row = RequirementRow.Unparsable(serialNo = LmtSno("07"))

        store().save(id, RequirementCollection.Collected(listOf(row)))

        store().find(id) shouldBe RequirementCollection.Collected(listOf(row))
    }

    @Test
    fun `Parsed 와 Unparsable 이 섞인 여러 행을 순서대로 복원한다`() {
        val id = insertNotice("REQ-MIXED")
        val rows =
            listOf(
                RequirementRow.Parsed(
                    groupNo = LmtGrpNo("001"),
                    serialNo = LmtSno("01"),
                    sourceField = RequirementSourceField.LcnsLmtNm,
                    licenseNames = listOf(LicenseName("전기공사업")),
                ),
                RequirementRow.Unparsable(serialNo = LmtSno("02")),
                RequirementRow.Parsed(
                    groupNo = LmtGrpNo("002"),
                    serialNo = LmtSno("03"),
                    sourceField = RequirementSourceField.PermsnIndstrytyList,
                    licenseNames = listOf(LicenseName("정보통신공사업"), LicenseName("소방시설공사업")),
                ),
            )

        store().save(id, RequirementCollection.Collected(rows))

        store().find(id) shouldBe RequirementCollection.Collected(rows)
    }

    /** 제로패딩 보존(R-QUAL-05) — `LmtGrpNo`·`LmtSno`는 문자열로만 나른다. */
    @Test
    fun `groupNo·serialNo 의 제로패딩이 보존된다`() {
        val id = insertNotice("REQ-ZEROPAD")
        val row =
            RequirementRow.Parsed(
                groupNo = LmtGrpNo("007"),
                serialNo = LmtSno("003"),
                sourceField = RequirementSourceField.LcnsLmtNm,
                licenseNames = listOf(LicenseName("전기공사업")),
            )

        store().save(id, RequirementCollection.Collected(listOf(row)))

        val restored = store().find(id) as RequirementCollection.Collected
        val restoredRow = restored.rows.single() as RequirementRow.Parsed
        restoredRow.groupNo shouldBe LmtGrpNo("007")
        restoredRow.serialNo shouldBe LmtSno("003")
    }

    @Test
    fun `재저장은 이전 행을 남기지 않고 통째로 교체한다 — COLLECTED 에서 FAILED 로`() {
        val id = insertNotice("REQ-OVERWRITE-TO-FAILED")
        val row =
            RequirementRow.Parsed(
                groupNo = null,
                serialNo = LmtSno("01"),
                sourceField = RequirementSourceField.LcnsLmtNm,
                licenseNames = listOf(LicenseName("전기공사업")),
            )
        store().save(id, RequirementCollection.Collected(listOf(row)))

        store().save(id, RequirementCollection.CollectionFailed)

        store().find(id) shouldBe RequirementCollection.CollectionFailed
    }

    @Test
    fun `재저장은 이전 행을 남기지 않고 통째로 교체한다 — FAILED 에서 COLLECTED 로`() {
        val id = insertNotice("REQ-OVERWRITE-TO-COLLECTED")
        store().save(id, RequirementCollection.CollectionFailed)
        val row =
            RequirementRow.Parsed(
                groupNo = null,
                serialNo = LmtSno("09"),
                sourceField = RequirementSourceField.LcnsLmtNm,
                licenseNames = listOf(LicenseName("전기공사업")),
            )

        store().save(id, RequirementCollection.Collected(listOf(row)))

        store().find(id) shouldBe RequirementCollection.Collected(listOf(row))
    }

    @Test
    fun `DataAbsent 로 저장하면 헤더가 지워져 다시 DataAbsent 로 복원된다`() {
        val id = insertNotice("REQ-RESET")
        store().save(id, RequirementCollection.CollectionFailed)

        store().save(id, RequirementCollection.DataAbsent)

        store().find(id) shouldBe RequirementCollection.DataAbsent
    }

    @Test
    fun `한 공고의 저장은 다른 공고의 요건에 실리지 않는다`() {
        val idA = insertNotice("REQ-ISOLATE-A")
        val idB = insertNotice("REQ-ISOLATE-B")
        val row =
            RequirementRow.Parsed(
                groupNo = null,
                serialNo = LmtSno("01"),
                sourceField = RequirementSourceField.LcnsLmtNm,
                licenseNames = listOf(LicenseName("전기공사업")),
            )

        store().save(idA, RequirementCollection.Collected(listOf(row)))

        store().find(idB) shouldBe RequirementCollection.DataAbsent
    }

    /**
     * **같은 순번의 행 셋이 함께 담기고 저장한 차례로 돌아온다**(M19/19A D-4). 앞 판의 행 키는
     * 순번이라 둘째 insert 가 기본 키를 쳤다. 차례가 **순번 차례가 아닌 입력**을 쓰는 것이 요점이다 —
     * 읽기가 `ORDER BY serial_no` 로 돌아가면 `01` 이 앞으로 와 이 단언이 붉는다.
     */
    @Test
    fun `같은 순번의 행 셋이 저장한 차례 그대로 읽힌다`() {
        val id = insertNotice("REQ-SAME-SERIAL-ORDER")
        val rows =
            listOf(
                storedRow("09", RequirementSourceField.LcnsLmtNm),
                storedRow("09", RequirementSourceField.PermsnIndstrytyList),
                RequirementRow.Unparsable(LmtSno("09")),
                storedRow("01", RequirementSourceField.PermsnIndstrytyList),
            )

        store().save(id, RequirementCollection.Collected(rows))

        store().find(id) shouldBe RequirementCollection.Collected(rows)
    }

    @Test
    fun `같은 공고를 다시 저장하면 자리 번호가 1 부터 다시 서고 옛 행이 남지 않는다`() {
        val id = insertNotice("REQ-ORDINAL-RESTART")
        store().save(
            id,
            RequirementCollection.Collected(
                listOf(
                    storedRow("03", RequirementSourceField.LcnsLmtNm),
                    storedRow("02", RequirementSourceField.LcnsLmtNm),
                    RequirementRow.Unparsable(LmtSno("01")),
                ),
            ),
        )
        ordinalsAndSerials(id) shouldBe listOf(1 to "03", 2 to "02", 3 to "01")

        store().save(
            id,
            RequirementCollection.Collected(listOf(storedRow("09", RequirementSourceField.PermsnIndstrytyList))),
        )

        ordinalsAndSerials(id) shouldBe listOf(1 to "09")
    }

    @Test
    fun `주력분야는 받은 글자와 부재를 자리 번호 차례로 열에 적는다`() {
        val id = insertNotice("REQ-MAIN-FIELDS")
        val rows =
            listOf(
                storedRow("01", RequirementSourceField.LcnsLmtNm),
                RequirementRow.Unparsable(LmtSno("02")),
            )

        store().save(id, RequirementCollection.Collected(rows), listOf("[1^조경식재공사]", null))

        storedRowColumns(id).map { (_, _, mainFields) -> mainFields } shouldBe listOf("[1^조경식재공사]", null)
        // **읽기 경로는 그 값을 돌려주지 않는다**(D-5) — 복원된 요건은 덧붙임 없이도 같은 값이다.
        store().find(id) shouldBe RequirementCollection.Collected(rows)
    }

    @Test
    fun `요건 행과 주력분야 덧붙임의 길이가 어긋나면 저장을 거절한다`() {
        val id = insertNotice("REQ-MAIN-FIELDS-LENGTH")
        val collection =
            RequirementCollection.Collected(
                listOf(
                    storedRow("01", RequirementSourceField.LcnsLmtNm),
                    storedRow("02", RequirementSourceField.LcnsLmtNm),
                ),
            )

        shouldThrow<IllegalArgumentException> { store().save(id, collection, listOf("[1^조경식재공사]")) }

        store().find(id) shouldBe RequirementCollection.DataAbsent
    }

    /**
     * 공백뿐인 글자는 **DB 가 막는다** — Kotlin 쪽 변환이 그 꼴을 이미 부재로 바꾸므로(`cell()` 이
     * trim 뒤 빈 글자를 `null` 로 낸다) 이 심층 방어는 직접 INSERT 로만 잴 수 있다.
     */
    @Test
    fun `공백뿐인 주력분야의 직접 INSERT 는 CHECK 가 거절한다`() {
        val id = insertNotice("REQ-MAIN-FIELDS-BLANK")
        store().save(id, RequirementCollection.Collected(emptyList()))

        shouldThrow<SQLException> { insertRowWithMainFields(id, "\u00A0 \t ") }

        // 통제군 — 같은 INSERT 가 비공백 글자에서는 선다(위 거절이 다른 칸 때문이 아니다).
        insertRowWithMainFields(id, "[1^조경식재공사]")
    }

    private fun insertRowWithMainFields(
        id: NoticeId,
        mainFields: String,
    ) = dataSource().connection.use { connection ->
        val sql =
            "INSERT INTO notice_requirement_row (" +
                "notice_number, notice_round, row_ordinal, serial_no, kind, main_fields" +
                ") VALUES (?, ?, 1, '01', 'UNPARSABLE', ?)"
        connection.prepareStatement(sql).use { statement ->
            statement.setString(1, id.number.value)
            statement.setString(2, id.round.value)
            statement.setString(3, mainFields)
            statement.executeUpdate()
        }
    }

    private fun storedRow(
        serialNo: String,
        sourceField: RequirementSourceField,
    ): RequirementRow.Parsed =
        RequirementRow.Parsed(
            groupNo = LmtGrpNo("001"),
            serialNo = LmtSno(serialNo),
            sourceField = sourceField,
            licenseNames = listOf(LicenseName("전기공사업")),
        )

    private fun ordinalsAndSerials(id: NoticeId): List<Pair<Int, String>> =
        storedRowColumns(id).map { (ordinal, serialNo, _) -> ordinal to serialNo }

    /**
     * 저장된 행을 **표에서 직접** 읽는다 — 자리 번호와 주력분야는 도메인 타입에 없으므로 복원 경로가
     * 그 둘을 돌려주지 않는다(판정이 보지 못한다는 것이 D-5 의 요점이다).
     */
    private fun storedRowColumns(id: NoticeId): List<Triple<Int, String, String?>> =
        dataSource().connection.use { connection ->
            val sql =
                "SELECT row_ordinal, serial_no, main_fields FROM notice_requirement_row " +
                    "WHERE notice_number = ? AND notice_round = ? " +
                    "ORDER BY row_ordinal"
            connection.prepareStatement(sql).use { statement ->
                statement.setString(1, id.number.value)
                statement.setString(2, id.round.value)
                statement.executeQuery().use { rows ->
                    generateSequence {
                        if (rows.next()) Triple(rows.getInt(1), rows.getString(2), rows.getString(3)) else null
                    }.toList()
                }
            }
        }
}
