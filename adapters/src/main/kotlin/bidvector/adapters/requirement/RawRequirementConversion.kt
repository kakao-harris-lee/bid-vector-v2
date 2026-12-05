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
import bidvector.qualification.hasComparableLicenseKey
import bidvector.qualification.stripLicenseCodeSuffix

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
    val rows = observations.map { rowOf(it, contracts) }
    val parsed = rows.filterNotNull()
    // 둘째·셋째 갈래가 **담을 수 없음**이다. 셋째의 사유: V13 `notice_requirement_row` 의 행 키는
    // (공고번호, 차수, `serial_no`) 이고 **그룹은 키가 아니다**(D-4b · Codex r1 high). 같은 순번이
    // 두 그룹에 오면 둘째 insert 가 PK 를 치고 그 공고의 저장이 **run 전체를 깨뜨린다**(재실행도
    // 같은 후보에서 막힌다). 마이그레이션 0 이 계약이므로(D-7) 그 짝을 담을 자리를 만들 수 없다 —
    // D-4a 와 같은 결말이다(그 공고는 `unrepresentable` 로 세고 다음 run 이 다시 받지 않는다).
    return when {
        observations.isEmpty() -> RequirementCollection.DataAbsent
        parsed.size != rows.size -> RequirementCollection.CollectionFailed
        parsed.distinctBy(::serialNoOf).size != parsed.size -> RequirementCollection.CollectionFailed
        else -> RequirementCollection.Collected(parsed)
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
    // 한 번만 훑는다(cr r1 low) — 앞 판은 `any { it == null }` 뒤에 `filterNotNull()` 로 두 번
    // 돌았고, `when` 이 이미 가른 nullability 를 한 번 더 췄다.
    val names = cells.map(::nameOf)
    val read = names.filterNotNull()
    if (read.isEmpty() || read.size != names.size) return RequirementRow.Unparsable(LmtSno(serialNo))
    return RequirementRow.Parsed(
        groupNo = observation.cell(contracts, FieldConcept.LICENSE_LIMIT_GROUP_NUMBER)?.let(::LmtGrpNo),
        serialNo = LmtSno(serialNo),
        sourceField = sourceField,
        licenseNames = read.map(::LicenseName),
    )
}

/**
 * 계약을 지나 한 칸을 읽는다 — **계약이 둘이면 소리 내어 깨진다**(cr r1 L-8). 앞 판은
 * `firstOrNull()` 이라 한 개념에 키가 둘 등재되면 **조용히 하나만** 읽었다. 그 꼴은 지금
 * `CollectionPolicyTest` 가 막지만, 막는 자리와 읽는 자리가 달라 등재가 늘면 읽는 쪽은 아무 말도
 * 하지 않는다. `single()` 은 그 순간 기동·변환을 깨뜨린다(값을 지어내는 것보다 싸다).
 *
 * `internal` 인 이유: 같은 패키지의 원천 어댑터가 **응답의 공고 식별자**를 같은 길로 읽는다
 * (D-8b — 요청한 공고의 응답인지 대조한다). 계약 밖에서 원문을 읽는 길을 열지 않는다.
 */
internal fun RawNoticeObservation.cell(
    contracts: KonepsFieldContractRegistry,
    concept: FieldConcept,
): String? =
    contracts
        .contractsFor(concept)
        .single()
        .let(::valueOf)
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
 * **규칙은 한 번만 적용된다 — 적용하는 자리는 비교 키다**(수정 라운드 3 · Codex r2 medium).
 * 커널의 `licenseComparisonKey` 가 같은 함수로 접미를 떼므로, 이 자리에서 **뗀 값을 저장하면**
 * 규칙이 두 번 걸린다: 원문 `SYN/2/1253` 의 키는 `syn2` 인데 저장한 `SYN/2` 의 키는 `syn` 이 됐고,
 * `SYN` 만 보유한 계정이 그 요구를 충족한 것으로 접혔다(가짜 `Eligible` 쪽 — 가장 비싼 방향).
 * 그래서 이 함수는 **원문을 그대로 낸다** — 뗀 값은 **방향을 읽는 데만** 쓴다(앞 성분이 숫자뿐인가).
 * 저장과 키의 관계는 「원문을 적고 규칙은 키가 한 번 적용한다」다.
 */
private fun nameOf(cell: String): String? {
    val withoutCode = stripLicenseCodeSuffix(cell)
    // 앞 성분이 숫자뿐이면 코드다 — 이름이 뒤에 있는 꼴(문서 방향)이거나 코드만 온 칸이다.
    // **성분의 공백을 떼고 본다**(cr r1 medium): `1253 /이름` 의 앞 성분은 `"1253 "` 이라 숫자
    // 술어가 거짓이 되고, 그러면 그 칸이 **코드까지 면허 이름으로** 저장된다(대응률이 부풀고
    // 비교 키가 다른 면허를 가리킨다). 빈 성분도 이름이 아니다(`"".all { … }` 는 참이다).
    val leading = withoutCode.substringBefore(COMPONENT_SEPARATOR).trim()
    // **비교할 글자가 남는가**(수정 라운드 4 · Codex r3 high)를 커널 술어에 묻는다 — 구분자뿐인
    // 칸(`---`)은 키가 비고, 빈 키는 보유 쪽 빈 키와 **같다고** 판정돼 가짜 `Eligible` 이 된다.
    // 규칙의 사본을 여기 두지 않는 이유는 `stripLicenseCodeSuffix` 와 같다(두 자리가 갈리면 조용히
    // 다른 면허를 가리킨다).
    val unreadable =
        withoutCode.isEmpty() ||
            leading.isEmpty() ||
            leading.all { it.isDigit() } ||
            !hasComparableLicenseKey(cell)
    return if (unreadable) null else cell.trim()
}

/** 행의 순번 — 두 꼴 모두 갖는다(충돌 검출이 `Parsed` 만 보지 않는다). */
private fun serialNoOf(row: RequirementRow): LmtSno =
    when (row) {
        is RequirementRow.Parsed -> row.serialNo
        is RequirementRow.Unparsable -> row.serialNo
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
