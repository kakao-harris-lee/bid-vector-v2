package bidvector.adapters.qualification

import bidvector.adapters.persistence.getTextList
import bidvector.adapters.persistence.setTextArray
import bidvector.procurement.NoticeId
import bidvector.qualification.RequirementCollection
import bidvector.qualification.RequirementSourceField
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types
import javax.sql.DataSource

/**
 * `notice_requirement`/`notice_requirement_row` 읽기·쓰기 진입점(D-6F5-4). [find]는
 * [StoredRequirementLicenseGate]가 판정 입력으로 쓴다 — 저장된 것이 없으면 값을 지어내지
 * 않고 `RequirementCollection.DataAbsent`를 그대로 낸다(D-6F5-2, [toRequirementCollection]).
 *
 * **[save]는 매번 헤더를 upsert하고 행을 통째로 교체한다**(delete-then-insert, UPDATE
 * 없음) — 부분 갱신을 두지 않는다(6F-1 `opening_rank_one` 교훈과 같은 방향: 축 전체를 한
 * 번에 갈아 끼운다). **쓰기는 요건 수집 run 이 소비한다**(M17/17I 가 그 경로를 세웠고 M19/19A 가
 * 자리 번호 키와 주력분야 열로 넓혔다) — 6F-5-a 가 적었던 「자리만 만든다 · 6F-5-b 가 소비한다」는
 * 그 slice 가 열리지 않아 거짓이 됐다(`OPEN-6F5-EXTRACTION-FILL`).
 */
class JdbcRequirementStore(
    private val dataSource: DataSource,
) {
    fun find(noticeId: NoticeId): RequirementCollection =
        dataSource.connection.use { connection ->
            val status = connection.selectStatus(noticeId)
            val records = if (status != null) connection.selectRows(noticeId) else emptyList()
            toRequirementCollection(status, records)
        }

    /**
     * [mainFields]는 요건 행과 **나란히 가는 덧붙임**이다(M19/19A D-5) — 행마다 그 원문 항목의
     * 주력분야이고 열 하나에 받은 글자 그대로 적힌다. **읽기([find])는 그 값을 돌려주지 않는다**:
     * 판정이 부르는 경로에 그 값이 실리지 않는다는 것이 이 짐의 경계다. 길이가 요건 행 수와 다르면
     * **적지 않고 거절한다**(아래 `require`).
     *
     * `DataAbsent`는 헤더 행을 지운다(V13 `ON DELETE CASCADE`가 자식 행을 함께 지운다) — 그
     * 밖은 헤더를 upsert하고 행을 통째로 교체한다. [JdbcStrategyRepository][bidvector.adapters
     * .strategy.JdbcStrategyRepository]`.save`와 같은 관례로 `catch`를 두지 않는다 —
     * `connection.use { }`가 커밋되지 않은 트랜잭션을 닫으며 롤백한다(business control
     * flow에 exception을 쓰지 않는다, v2-지침서.md §5).
     */
    fun save(
        noticeId: NoticeId,
        collection: RequirementCollection,
        mainFields: List<String?>,
    ) {
        val stored = collection.toStoredForm()
        val records = stored?.second.orEmpty()
        // **길이가 어긋난 덧붙임은 적지 않는다**(M19/19A D-5). 어긋난 채로 적으면 한 원문 항목의
        // 주력분야가 다른 항목의 행에 붙고, 그 거짓은 요건 표에 영구히 남는다(공고마다 한 번 받는다).
        require(mainFields.size == records.size) {
            "주력분야 덧붙임의 길이가 요건 행 수와 다르다: ${mainFields.size} != ${records.size}"
        }
        dataSource.connection.use { connection ->
            connection.autoCommit = false
            if (stored == null) {
                connection.deleteHeader(noticeId)
            } else {
                connection.upsertHeader(noticeId, stored.first)
                connection.deleteRows(noticeId)
                connection.insertRows(noticeId, records, mainFields)
            }
            connection.commit()
        }
    }

    private fun Connection.selectStatus(noticeId: NoticeId): RequirementCollectionStatus? =
        prepareStatement(RequirementSql.SELECT_REQUIREMENT_STATUS).use { statement ->
            statement.bindNoticeId(1, noticeId)
            statement.executeQuery().use { rs ->
                if (rs.next()) RequirementCollectionStatus.valueOf(rs.getString("status")) else null
            }
        }

    private fun Connection.selectRows(noticeId: NoticeId): List<RequirementRowRecord> =
        prepareStatement(RequirementSql.SELECT_REQUIREMENT_ROWS).use { statement ->
            statement.bindNoticeId(1, noticeId)
            statement.executeQuery().use { rs ->
                generateSequence { if (rs.next()) rs.toRequirementRowRecord() else null }.toList()
            }
        }

    private fun Connection.upsertHeader(
        noticeId: NoticeId,
        status: RequirementCollectionStatus,
    ) {
        prepareStatement(RequirementSql.UPSERT_REQUIREMENT_HEADER).use { statement ->
            val statusIndex = statement.bindNoticeId(1, noticeId)
            statement.setString(statusIndex, status.name)
            statement.executeUpdate()
        }
    }

    private fun Connection.deleteHeader(noticeId: NoticeId) {
        prepareStatement(RequirementSql.DELETE_REQUIREMENT_HEADER).use { statement ->
            statement.bindNoticeId(1, noticeId)
            statement.executeUpdate()
        }
    }

    private fun Connection.deleteRows(noticeId: NoticeId) {
        prepareStatement(RequirementSql.DELETE_REQUIREMENT_ROWS).use { statement ->
            statement.bindNoticeId(1, noticeId)
            statement.executeUpdate()
        }
    }

    private fun Connection.insertRows(
        noticeId: NoticeId,
        records: List<RequirementRowRecord>,
        mainFields: List<String?>,
    ) {
        if (records.isEmpty()) return
        prepareStatement(RequirementSql.INSERT_REQUIREMENT_ROW).use { statement ->
            // **자리 번호는 여기서 매긴다**(M19/19A D-4) — 목록에서의 자리(1 부터)이고 도메인 타입에
            // 없다. 행의 이름이 순번이 아니라 자리라서 같은 순번의 행 둘이 함께 담기고, 읽기의
            // `ORDER BY` 가 이 값을 보므로 **저장한 차례가 그대로 돌아온다**. 덧붙임도 같은 자리로
            // 집는다 — 길이 등식은 [save] 가 먼저 세웠다.
            records.forEachIndexed { position, record ->
                var index = statement.bindNoticeId(1, noticeId)
                statement.setInt(index++, position + 1)
                statement.setString(index++, record.serialNo)
                statement.setString(index++, record.kind.name)
                statement.setNullableString(index++, record.groupNo)
                statement.setNullableString(index++, record.sourceField?.name)
                statement.setNullableTextArray(index++, record.licenseNames)
                statement.setNullableString(index, mainFields[position])
                statement.addBatch()
            }
            statement.executeBatch()
        }
    }
}

/** [bindStrategyRow][bidvector.adapters.strategy.bindStrategyRow]와 같은 관례 — 다음 바인딩 index를 반환해 매직 넘버 없이 이어 쓴다. */
private fun PreparedStatement.bindNoticeId(
    startIndex: Int,
    noticeId: NoticeId,
): Int {
    setString(startIndex, noticeId.number.value)
    setString(startIndex + 1, noticeId.round.value)
    return startIndex + 2
}

private fun PreparedStatement.setNullableString(
    index: Int,
    value: String?,
) {
    if (value != null) setString(index, value) else setNull(index, Types.VARCHAR)
}

/**
 * `license_names`는 PARSED에서만 실린다 — `NULL`(이 행이 UNPARSABLE)과 「빈 배열」을 구분
 * 해야 한다(빈 배열은 `RequirementRow.Parsed.licenseNames`의 init 불변식이 애초에 만들지
 * 않는다 — V13 CHECK가 저장 시점에도 같은 방어를 심층으로 둔다). **D-6F5-11** — 값이 있을
 * 때는 [setTextArray][bidvector.adapters.persistence.setTextArray]에 그대로 위임한다(형제
 * 위임, `internal`이라 파일 편집·scope 확장 없이 부를 수 있었다 — CPD 중복을 피하려고
 * 별도 알고리즘을 지을 필요가 없었다). `NULL`만 이 함수의 몫이다.
 */
private fun PreparedStatement.setNullableTextArray(
    index: Int,
    values: List<String>?,
) {
    if (values == null) {
        setNull(index, Types.ARRAY)
        return
    }
    setTextArray(index, values)
}

private fun ResultSet.toRequirementRowRecord(): RequirementRowRecord =
    RequirementRowRecord(
        serialNo = getString("serial_no"),
        kind = RequirementRowKind.valueOf(getString("kind")),
        groupNo = getString("group_no"),
        sourceField = getString("source_field")?.let(RequirementSourceField::valueOf),
        licenseNames = getNullableTextArray("license_names"),
    )

/**
 * **D-6F5-11** — [getTextList][bidvector.adapters
 * .persistence.getTextList]의 nullable 판. `NULL`(이 열 자체가 없음, 이 행이 UNPARSABLE)과
 * 「빈 배열」을 구분해야 하는 계약만 여기서 더하고, 배열 원소 검증(NULL 원소 거부)은
 * `getTextList`에 **형제 위임**한다 — `internal`(모듈 범위)이라 이 패키지가 파일 편집·scope
 * 확장 없이 이미 부를 수 있었다. 회피가 필요하지 않았다(중복 재서술 금지, CLAUDE.md).
 */
private fun ResultSet.getNullableTextArray(column: String): List<String>? {
    getArray(column) ?: return null
    return getTextList(column)
}
