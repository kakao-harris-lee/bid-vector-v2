package bidvector.qualification

import bidvector.sharedkernel.EffectiveDatedPolicy
import bidvector.sharedkernel.EffectiveFrom

/** 별칭 하나(canonical ↔ 별칭 집합). 내용은 `OPEN-QUAL-07` 미결 — 이 slice 는 형태만 낸다. */
data class LicenseAliasEntry(
    val canonical: LicenseName,
    val aliases: Set<LicenseName>,
)

data class LicenseAliasTable(
    val entries: List<LicenseAliasEntry>,
)

/**
 * 면허 자격 판정이 소비하는 정책 전체 — 별칭·포괄 코드(`v2-지침서.md` §4.2) + 지역 조건 자리
 * (D-5, 형태만). `regionalConditions` 는 이 slice 가 소비하지 않는다 — 지역 자격 **판정**은
 * QUAL-08(별도 slice)이 채운다.
 */
data class LicenseQualificationPolicyData(
    val aliasTable: LicenseAliasTable,
    val regionalConditions: List<String>,
)

/**
 * `OPEN-QUAL-07` — 내용은 비어 있으나 형태·version 배관은 선다. 판정 결과는 이 정책의
 * `PolicyVersion` 을 싣는다(decision 23, D-1 ②) — 별칭 테이블이 바뀌면 같은 입력의 판정이
 * 바뀔 수 있다는 사실 자체가 versioned policy 의 실질이다.
 */
val LICENSE_QUALIFICATION_POLICY: EffectiveDatedPolicy<LicenseQualificationPolicyData> =
    EffectiveDatedPolicy(
        source = "OPEN-QUAL-07 — 별칭·포괄 코드 내용 미확정(2026-09-06), 형태만",
        entries =
            listOf(
                EffectiveFrom.Initial to
                    LicenseQualificationPolicyData(
                        aliasTable = LicenseAliasTable(emptyList()),
                        regionalConditions = emptyList(),
                    ),
            ),
    )

/**
 * legacy `_KEY_NOISE_RE = re.compile(r"[\s·・‧⋅,.\-_/()\[\]（）]+")`
 * (`bid-vector/app/services/license_eligibility.py:142`) 가 정본이다. **`\s` 는 리터럴로
 * 옮기지 않는다** — Python `str` 정규식의 `\s` 는 유니코드 공백 전체(전각 공백 `U+3000`·
 * NBSP `U+00A0`·`U+2000`~`U+200A`·`U+202F`·`U+205F`·줄/문단 구분자 `U+2028`·`U+2029` 포함,
 * 실측: `re.fullmatch(r"\s", chr(cp))`)를 매치하는데, 공백 넷(`' ' '\t' '\n' '\r'`)
 * 리터럴 나열만으로는 전각 공백 등을 놓쳐 거짓 `Ineligible` 을 낼 수 있다(PROBE WS 실측). Kotlin
 * `Char.isWhitespace()` 는 `Character.isWhitespace(code) || Character.isSpaceChar(code)`
 * 의 합집합이라(stdlib 정의) 정확히 이 codepoint 집합을 덮는다(Java `Character.isWhitespace`
 * 단독은 NBSP·`U+2007`·`U+202F` 를 **일부러** 제외하므로 그것만으로는 부족하다 — 실측).
 * 둘 다 `U+FEFF`(zero-width no-break space, 공백 아님)는 `false` 로 일치한다.
 *
 * 구두점(가운뎃점·괄호류)은 `Char.isWhitespace()` 대응이 없어 리터럴 집합으로 남긴다. 이
 * 집합은 R-QUAL-03(별칭·포괄 코드 정책 데이터)의 대상이 아니다 — 별칭은 「어떤 면허를
 * 같은 것으로 볼까」라는 업무 판단이고, 이 집합은 legacy 가 정규식 상수로 고정해 둔 순수한
 * 표기 잡음 제거 규칙이다. 서로 다른 면허를 collapse 시키지 않고 같은 면허명의 다른
 * 표기(전각/반각, 가운뎃점 종류)만 하나로 모은다 — 그래서 `LicenseAliasTable`(정책
 * 데이터)로 옮기지 않고 legacy 와 같은 상수로 유지한다.
 */
private val KEY_STRIP_PUNCTUATION =
    charArrayOf(
        '·',
        '・',
        '‧',
        '⋅',
        ',',
        '.',
        '-',
        '_',
        '/',
        '(',
        ')',
        '[',
        ']',
        '（',
        '）',
    )
private const val ASCII_CASE_OFFSET = 'a' - 'A'

private fun isKeyNoise(c: Char): Boolean = c.isWhitespace() || c in KEY_STRIP_PUNCTUATION

/**
 * 구분자 제거 + ASCII `A`~`Z` 소문자화를 한 loop 로 낸다 — 면허명은 한글·라틴 알파벳
 * (`ENG001` 류 코드)만 쓰고 한글은 대소문자가 없다. Kotlin stdlib 의 `filterNot`·`map`·
 * `lowercase()`·`joinToString` 은 전부 내부적으로 `java.lang.Appendable`(JVM `lowercase()`
 * 는 그 위에 `Locale.ROOT` 까지)을 거치는데, 그 인터페이스가 domain 허용 목록 밖이라
 * `ArchitectureGateTest` 가 잡는다(실측). `CharArray` 직접 조립 + `String(CharArray, Int,
 * Int)` 생성자만 쓰면 그 표면에 닿지 않는다. `Char.isWhitespace()`(`Character.isWhitespace`/
 * `isSpaceChar` 위임)는 이 표면을 건드리지 않는다(실측 — `ArchitectureGateTest` 그대로 초록).
 */
private fun stripAndLowercase(value: String): String {
    val chars = CharArray(value.length)
    var count = 0
    for (i in value.indices) {
        val c = value[i]
        if (!isKeyNoise(c)) {
            chars[count] = if (c in 'A'..'Z') c + ASCII_CASE_OFFSET else c
            count++
        }
    }
    return String(chars, 0, count)
}

/**
 * 코드 접미 제거 → 구분자 제거 → 소문자화. legacy fallback(`normalize_license_key`)과 같은 규칙 —
 * 별칭 미등재 면허를 버리지 않고 원문 키로 보존한다(R-QUAL-03 반대 방향 회귀 방지: 정규화가
 * 서로 다른 면허를 같은 키로 collapse 시키지 않는다).
 *
 * **M17/17I D-5 — 떼는 것은 끝의 `/<숫자>` 하나뿐이다.** 앞 판은 `substringBefore('/')` 로 **첫
 * 슬래시 뒤를 전부 버렸고** 그래서 세 꼴이 조용히 어긋났다(`LicenseComparisonKeyTest` 가 구판에서
 * 붉었다): ⓐ 괄호 안에 종목을 슬래시로 묶은 이름(`해양조사정보업(수로측량업/해도제작업/해양관측업)`)
 * 이 좁은 이름과 **한 키로 접혀** 세 종목 요구가 한 종목 보유로 충족됐다 — 6F-5-a 가 「가장 비싼
 * 방향의 오판」으로 닫은 그 방향이다 ⓑ 코드가 앞에 오는 꼴(`1253/건설폐기물 중간처리업`)의 비교
 * 키가 **이름이 아니라 코드**(`1253`)였다 ⓒ 슬래시 앞이 같고 뒤가 다른 두 면허가 한 키였다.
 *
 * **방향을 집지 않는 것이 요점이다.** 조달청 참고자료는 이 칸을 *"면허제한코드/면허제한명"* 으로
 * 적고 legacy 실측은 *"면허명/코드"* 로 적는다 — 어긋나므로 한쪽을 이름으로 **가정하지 않는다.**
 * 숫자 접미만 떼면 두 방향이 **다른 키**를 내어 대조에서 걸리고, 어느 방향이 참인지는 첫 실 run 의
 * 계수가 판별한다(17I D-4·D-12).
 */
private fun rawNormalizedKey(name: LicenseName): String = stripAndLowercase(stripLicenseCodeSuffix(name.value))

/**
 * legacy `_CODE_SUFFIX_RE = re.compile(r"/\s*\d+\s*$")` 가 정본이다. 정규식을 쓰지 않는 이유는
 * 형제 [stripAndLowercase] 와 같다 — `Regex` 는 domain 허용 목록 밖 표면을 거친다(실측).
 *
 * **public 인 이유**: 원문을 요건 행으로 옮기는 어댑터가 **같은 규칙**으로 코드 접미를 떼야 한다
 * (저장하는 이름과 비교 키가 같은 접미 규칙을 보지 않으면 서로 다른 면허를 가리킨다 — cr r1 M-1 이
 * 두 사본의 술어 차이를 지목했다). 사본을 지우고 이 한 자리를 부른다.
 * 뒤에서부터 공백·숫자를 세고 **숫자가 하나 이상인 채 슬래시에 닿을 때만** 자른다.
 */
fun stripLicenseCodeSuffix(value: String): String {
    val trimmed = value.trim()
    var i = trimmed.length
    while (i > 0 && trimmed[i - 1].isWhitespace()) {
        i--
    }
    val digitsEnd = i
    // **`isDigit()` 이다**(cr r1 M-1 · D-5a). legacy 의 `\d` 는 Unicode 라 전각·아랍 숫자도
    // 코드다. ASCII 범위 비교로 좁히면 어댑터(저장하는 이름)와 커널(비교 키)이 **다른 면허를**
    // 가리킨다 — 그 어긋남이 생기는 날의 모양이 조용한 오판이라 둘을 한 함수로 합쳤다.
    while (i > 0 && trimmed[i - 1].isDigit()) {
        i--
    }
    if (i == digitsEnd) return trimmed
    while (i > 0 && trimmed[i - 1].isWhitespace()) {
        i--
    }
    return if (i > 0 && trimmed[i - 1] == '/') trimmed.substring(0, i - 1) else trimmed
}

/**
 * **이 이름으로 비교할 글자가 남는가**(M17/17I 수정 라운드 4 · Codex r3 high) — 요구 이름을
 * 요건 행으로 적기 전에 어댑터가 묻는 자리다.
 *
 * 비교 키는 구분자·공백을 전부 떼므로 `---`·`()` 같은 칸의 키는 **빈 문자열**이다. 빈 키를 요구로
 * 적으면 보유 쪽의 빈 키와 **같다고** 판정돼 요건을 하나도 읽지 못한 공고가 `Eligible` 로 선다
 * (그룹 안은 AND 라 가짜 충족 쪽 — 6F-5-a 가 「가장 비싼 방향」으로 닫은 그 방향이다).
 *
 * **어댑터에 집합이 아니라 술어를 준다**: 정규화 규칙의 사본을 어댑터로 복사하면 두 자리가
 * 갈리는 날 조용히 다른 면허를 가리킨다([stripLicenseCodeSuffix] 가 public 인 사유와 같다).
 * 별칭표를 받지 않는 이유는 **빈 키에 맞을 별칭이 없기** 때문이다 — 별칭 항목의 canonical 도 같은
 * 정규화를 지나므로 빈 키와 맞으려면 그 canonical 자신이 비어야 한다.
 */
fun hasComparableLicenseKey(value: String): Boolean = stripAndLowercase(stripLicenseCodeSuffix(value)).isNotEmpty()

/**
 * 면허명 → 비교 키. 커널이 갖는 유일한 파싱이다(D-3) — 코드 상수 별칭 금지(R-QUAL-03),
 * 정책 데이터(`aliasTable`) 하나만 소비한다. 별칭 미등재 면허는 원문 정규화 키로 남는다
 * (legacy `test_unregistered_license_is_kept_as_raw_key_not_dropped`).
 */
internal fun licenseComparisonKey(
    name: LicenseName,
    aliasTable: LicenseAliasTable,
): LicenseName {
    val rawKey = rawNormalizedKey(name)
    val entry =
        aliasTable.entries.firstOrNull { entry ->
            rawNormalizedKey(entry.canonical) == rawKey || entry.aliases.any { rawNormalizedKey(it) == rawKey }
        }
    val canonicalKey = entry?.let { rawNormalizedKey(it.canonical) }
    return LicenseName(canonicalKey ?: rawKey)
}
