package bidvector.app.conformance

import bidvector.adapters.requirement.toRequirementConversion
import bidvector.app.wiring.collectionPolicyAt
import bidvector.procurement.CollectionReferenceDate
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceEndpoint
import bidvector.qualification.RequirementCollection
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import java.time.Instant
import java.time.LocalDate

/** 두 칸 공존 표본 — 커널 기대값이 이 둘에 걸려 있다(`license-010` 적격 · `011` 판정 보류). */
private val BOTH_FIELD_CASES = listOf("fixtures/input/license-010.json", "fixtures/input/license-011.json")

/** 관측 시각 — 이 등식은 시각을 보지 않는다(값이 필요할 뿐이다). */
private val PARITY_OBSERVED_AT: Instant = Instant.parse("2026-12-18T00:00:00Z")

/**
 * 계약 해소의 기준일 — 고정이다. 벽시계로 읽으면 정책에 미래 일자 항목이 생기는 날 이 test 가
 * 날짜에 따라 답을 바꾼다(`CorpusExecutors` 의 면허 정책 기준일과 같은 사유).
 */
private val PARITY_REFERENCE_DATE: LocalDate = LocalDate.of(2026, 12, 18)

/**
 * **변환이 내는 행 == corpus 실행기가 커널에 먹이는 행**(M19/19A D-1).
 *
 * corpus 의 기대값(`license-010` · `011`)은 **커널이 받는 꼴**에 걸려 있고, 그 꼴을 짓는 것은
 * conformance 실행기다([requirementRowsFrom] — fixture 의 배열을 읽어 행 둘로 쪼갠다). 출하 변환이
 * 실 응답에서 **다른 꼴**을 내면 corpus 는 여전히 초록인 채 출하 경로만 틀린다 — 승인된 명세
 * (`data-dictionary.md` §3.2.5)가 그 corpus 로만 지켜지기 때문이다. 이 등식이 그 사각을 닫는다.
 *
 * 두 입력은 **같은 fixture 행**에서 온다. 다른 것은 꼴뿐이다: corpus 는 `permsnIndstrytyList` 를
 * JSON 배열로 싣고, 실 응답은 레코드마다 대괄호 울타리를 치고 쉼표로 이은 **한 칸**으로 싣는다 —
 * 이 test 가 그 둘을 맞댄다.
 */
class RequirementConversionCorpusParityTest {
    private val contracts = collectionPolicyAt(CollectionReferenceDate(PARITY_REFERENCE_DATE)).fieldContracts

    @Test
    fun `두 칸 공존 fixture 의 변환 결과는 corpus 실행기의 행과 같다 — license-010 · 011`() {
        BOTH_FIELD_CASES.forEach { path ->
            val rowNodes =
                readFixtureJson(path)
                    .path("notice")
                    .path("licenseLimitRows")
                    .values()
                    .toList()
            val corpusRows = rowNodes.flatMap(::requirementRowsFrom)

            withClue(path) {
                // 비공허 증인 — 이 표본은 **한 원문 항목이 행 둘**인 그 꼴이다.
                rowNodes.size shouldBe 1
                corpusRows.size shouldBe 2
                toRequirementConversion(rowNodes.map(::licenseLimitObservation), contracts).collection shouldBe
                    RequirementCollection.Collected(corpusRows)
            }
        }
    }
}

/** corpus 행 하나 → **실 응답 꼴**의 관측 하나. 값이 없는 칸은 키 자체를 싣지 않는다(부재 = `null`). */
private fun licenseLimitObservation(rowNode: JsonNode): RawNoticeObservation {
    val cells =
        listOfNotNull(
            RawKey("lmtSno") to rowNode.path("lmtSno").asString(),
            textOf(rowNode, "lmtGrpNo")?.let { RawKey("lmtGrpNo") to it },
            textOf(rowNode, "lcnsLmtNm")?.let { RawKey("lcnsLmtNm") to it },
            permittedCellOf(rowNode)?.let { RawKey("permsnIndstrytyList") to it },
        ).toMap()
    return RawNoticeObservation.of(cells, SourceEndpoint.LICENSE_LIMIT_DETAIL, PARITY_OBSERVED_AT)
}

private fun textOf(
    rowNode: JsonNode,
    field: String,
): String? = rowNode.path(field).takeIf { !it.isMissingNode && !it.isNull }?.asString()

/**
 * corpus 의 JSON 배열을 **실 응답의 한 칸**으로 옮긴다 — 문면 *"[허용업종명1/코드1],[허용업종명2/…]"*
 * 의 레코드 울타리다. 코드 접미는 싣지 않는다: fixture 가 이름만 담고, 변환은 **원문을 그대로**
 * 적으므로 코드를 붙이면 그것이 이름의 일부로 저장돼 두 쪽이 달라진다.
 */
private fun permittedCellOf(rowNode: JsonNode): String? {
    val node = rowNode.path("permsnIndstrytyList")
    if (node.isMissingNode || node.isNull) return null
    return node.values().joinToString(",") { "[${it.asString()}]" }
}
