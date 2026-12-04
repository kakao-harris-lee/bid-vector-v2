package bidvector.adapters.requirement

import bidvector.procurement.FieldConcept
import bidvector.procurement.KonepsFieldContractRegistry
import bidvector.procurement.RawNoticeObservation
import bidvector.qualification.LicenseName
import bidvector.qualification.LmtGrpNo
import bidvector.qualification.LmtSno
import bidvector.qualification.RequirementCollection
import bidvector.qualification.RequirementRow
import bidvector.qualification.RequirementSourceField

/**
 * **구조화 응답 → 요건 수집**(M17/17I D-4). license-limit 서브콜의 행 관측을 1C 의
 * `RequirementCollection` 으로 옮긴다 — LLM 경로(`adapters.extraction.toRequirementCollection`)와
 * **같은 그릇**에 수렴하고 두 번째 그릇을 만들지 않는다. 공유할 로직은 없다: LLM 은 이미 쪼개진
 * 이름 목록을 주고 이쪽은 한 셀에서 이름을 읽어야 한다.
 *
 * `procurement` 와 `qualification` 은 서로를 참조하지 않으므로(ADR 0006 D-4) 이 변환은 둘을
 * 모두 보는 어댑터 층에만 설 수 있다.
 *
 * **값은 계약을 거쳐서만 읽는다** — [KonepsFieldContractRegistry.contractsFor] 로 개념의 계약을
 * 얻고 [RawNoticeObservation.valueOf] 에 넘긴다. raw 키 문자열이 이 파일에 없다(계약 행이
 * 유일한 자리다). 계약이 없으면 값이 `null` 이고, 그것이 「등재되지 않은 키는 소비될 수 없다」는
 * 게이트의 실물이다.
 */
fun toRequirementCollection(
    observations: List<RawNoticeObservation>,
    contracts: KonepsFieldContractRegistry,
): RequirementCollection {
    if (observations.isEmpty()) return RequirementCollection.DataAbsent
    val rows = observations.map { rowOf(it, contracts) }
    return if (rows.any { it == null }) {
        RequirementCollection.CollectionFailed
    } else {
        RequirementCollection.Collected(rows.filterNotNull())
    }
}

/**
 * 한 행의 변환 — `null` 은 **그 공고의 수집을 실패로 돌린다**(아래 두 자리).
 *
 * `serialNo` 가 없으면 그 행을 가리킬 이름이 없다. [RequirementRow.Unparsable] 도 순번을
 * 요구하므로 **가짜 `LmtSno` 를 지어내지 않고** 수집 실패로 낸다.
 */
private fun rowOf(
    observation: RawNoticeObservation,
    contracts: KonepsFieldContractRegistry,
): RequirementRow? {
    val serialNo = observation.cell(contracts, FieldConcept.LICENSE_LIMIT_SEQUENCE_NUMBER) ?: return null
    val restricted = observation.cell(contracts, FieldConcept.LICENSE_LIMIT_NAME)
    val permitted = observation.cell(contracts, FieldConcept.PERMITTED_INDUSTRY_LIST)
    return when {
        // D-4a — V13 요건 행의 PK 가 순번 하나에 행 하나라 두 축을 함께 담을 자리가 없다.
        // 허용업종을 버리면 커널에서 혼합 그룹이 제한 전용 그룹이 되어 **미결이 Ineligible 로
        // 바뀐다**(U-5 위반). 순번을 지어내는 것도 금지라 그 공고는 수집 실패다.
        restricted != null && permitted != null -> {
            null
        }

        restricted != null -> {
            parsedRow(observation, contracts, serialNo, RequirementSourceField.LcnsLmtNm, listOf(restricted))
        }

        permitted != null -> {
            parsedRow(
                observation,
                contracts,
                serialNo,
                RequirementSourceField.PermsnIndstrytyList,
                recordsOf(permitted),
            )
        }

        else -> {
            RequirementRow.Unparsable(LmtSno(serialNo))
        }
    }
}

/**
 * 이름을 하나도 못 읽으면 [RequirementRow.Unparsable] 이다 — **행 단위 실패이고 수집 실패가
 * 아니다**. 그 행은 그룹에서 빠지고 계수에 남는다(커널이 전 행 실패를
 * `Uncertain(RequirementUnparsable)` 로 옮긴다).
 *
 * **일부만 읽힌 목록을 받지 않는다**: 한 행의 이름들은 그룹 안에서 AND 라 레코드 하나를 조용히
 * 버리면 요구 집합이 **느슨해져** 가짜 `Eligible` 이 선다.
 */
private fun parsedRow(
    observation: RawNoticeObservation,
    contracts: KonepsFieldContractRegistry,
    serialNo: String,
    sourceField: RequirementSourceField,
    cells: List<String>,
): RequirementRow {
    val names = cells.map(::nameOf)
    if (names.isEmpty() || names.any { it == null }) return RequirementRow.Unparsable(LmtSno(serialNo))
    return RequirementRow.Parsed(
        groupNo = observation.cell(contracts, FieldConcept.LICENSE_LIMIT_GROUP_NUMBER)?.let(::LmtGrpNo),
        serialNo = LmtSno(serialNo),
        sourceField = sourceField,
        licenseNames = names.filterNotNull().map(::LicenseName),
    )
}

private fun RawNoticeObservation.cell(
    contracts: KonepsFieldContractRegistry,
    concept: FieldConcept,
): String? =
    contracts
        .contractsFor(concept)
        .firstOrNull()
        ?.let(::valueOf)
        ?.trim()
        ?.ifEmpty { null }

/**
 * 허용업종목록의 레코드 쪼개기 — 문면 *"[허용업종명1/허용업종코드1],[허용업종명2/…]"*.
 * 대괄호는 레코드 울타리라 벗기고, 빈 레코드는 **읽을 수 없는 것**으로 남긴다(빈 문자열은
 * [nameOf] 가 `null` 로 낸다 — 조용히 버리면 그 행의 요구 집합이 느슨해진다).
 */
private fun recordsOf(cell: String): List<String> =
    cell
        .split(RECORD_SEPARATOR)
        .map {
            it
                .trim()
                .removePrefix("[")
                .removeSuffix("]")
                .trim()
        }

/**
 * 한 셀에서 면허·업종 **이름**을 읽는다 — `null` 은 「읽을 수 없다」이고 이름을 지어내지 않는다.
 *
 * **두 슬래시 방향 가운데 어느 쪽도 조용히 접지 않는다.** 조달청 참고자료는
 * *"면허제한코드/면허제한명"*(코드 먼저)이라 적고 legacy 실측은 `면허명/코드`(이름 먼저)다.
 * 규칙은 하나다 — **끝의 `/<숫자>` 만** 코드 접미로 떼고 그 밖의 슬래시는 이름의 일부다.
 * 그래서 문서 방향(앞이 숫자)은 **뒤를 이름으로 집지 않고** `null` 로 떨어져 `Unparsable` 로
 * **계수된다**. 첫 실 run 의 그 수가 방향 판별이다(기대와 다르면 수가 말한다).
 *
 * 커널의 비교 키도 같은 규칙으로 접미만 뗀다(`licenseComparisonKey`, D-5) — 두 자리가 어긋나면
 * 저장한 이름과 비교 키가 다른 면허를 가리킨다.
 */
private fun nameOf(cell: String): String? {
    val withoutCode = stripTrailingCode(cell.trim())
    if (withoutCode.isEmpty()) return null
    // 앞 성분이 숫자뿐이면 코드다 — 이름이 뒤에 있는 꼴(문서 방향)이거나 코드만 온 칸이다.
    return if (withoutCode.substringBefore(COMPONENT_SEPARATOR).all { it.isDigit() }) null else withoutCode
}

/** 끝의 `/<숫자>`(양쪽 공백 허용)만 뗀다 — legacy `_CODE_SUFFIX_RE` 와 같은 규칙. */
private fun stripTrailingCode(value: String): String {
    val digitsEnd = value.trimEnd().length
    var cut = digitsEnd
    while (cut > 0 && value[cut - 1].isDigit()) cut--
    if (cut == digitsEnd) return value.trimEnd()
    val beforeDigits = value.substring(0, cut).trimEnd()
    return if (beforeDigits.endsWith(COMPONENT_SEPARATOR)) {
        beforeDigits.dropLast(1).trimEnd()
    } else {
        value.trimEnd()
    }
}

/**
 * 성분 구분자 — 문면 둘이 같은 글자를 쓴다(*"면허제한코드/면허제한명"* ·
 * *"[허용업종명1/허용업종코드1]"*). 허용업종목록 쪽은 **계약에도 있고**(`listComponentSeparator`)
 * 그 둘이 같은 값인지는 test 가 잰다 — 계약만 읽을 수 없는 이유는 `lcnsLmtNm` 이 `OPAQUE_TEXT`
 * 라 그 슬롯을 갖지 않기 때문이다(`init` 이 짝을 강제한다).
 */
private const val COMPONENT_SEPARATOR = '/'

/** 레코드 구분자 — 문면 *"[…],[…]"*. 성분 구분자와 다른 축이라 계약의 그 슬롯이 아니다. */
private const val RECORD_SEPARATOR = ','
