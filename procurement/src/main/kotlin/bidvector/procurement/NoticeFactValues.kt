package bidvector.procurement

/**
 * 상류 서술 축의 **공통 경계**(M18/18D D-12) — 앞뒤 공백을 걷고 공백뿐이면 부재다. 선례는
 * [ServiceDivision]·[MainConstructionType]·[NoticeTitle] 이고 그 셋이 같은 세 줄을 각자 적고 있었다.
 * 18D 가 그 축을 셋 더하므로 규칙을 한 자리에 둔다 — 열마다 규칙을 따로 쓰면 새 축 하나가 공백 접기를
 * 빠뜨려도 초록이다(`OPEN-3H-MERGE-GUARD-TESTS` 와 같은 결).
 *
 * `trim()` 의 공백 집합이 DB CHECK 의 문자 클래스와 **같은 입력에 같은 답**을 내야 한다(V4·V14 주석) —
 * 그 등식은 실 DB test 가 잰다.
 */
private fun trimmedOrNull(raw: String): String? = raw.trim().takeIf(String::isNotEmpty)

/**
 * 공고 사실 다섯의 **관측 갈래**(M18/18D D-10) — 「없다」와 「아직 모른다」를 가르는 타입이다.
 *
 * 재수집 전의 옛 행은 다섯 칸이 비어 있고, 그 비어 있음이 「원문에 없었다」로 읽히면 안 된다(필수 현장설명을
 * 「없음」으로 읽는 것이 가장 비싼 거짓이다). [OBSERVED] 인 행에서만 `null` 이 **한 뜻**이다.
 *
 * 열거라 소비가 `when` 소진을 강제받는다 — 화면이 갈래를 보지 않고 값만 읽는 길이 컴파일에서 막힌다.
 * 「낙찰 방식이 비었으니 아직 안 걷혔다」로 **유추하지 않는다**(D-10): 유추는 상류가 그 키를 빼거나 그 값이
 * 상한으로 버려지는 날 조용히 뒤집힌다.
 */
enum class NoticeFactsObservation {
    NOT_OBSERVED,
    OBSERVED,
}

/**
 * **공고 사실 다섯 + 관측 갈래 하나를 한 묶음으로** 든다(M18/18D D-1 · D-10).
 *
 * 왜 묶음인가: 수집 명령([NoticeCollected])과 공고([Notice])가 **같은 여섯**을 들어야 하고, 각자 여섯
 * 속성을 적으면 그 선언이 **글자까지 같은 사본 둘**이 된다(중복 래칫이 24줄 쌍으로 잡았다 — 실측).
 * 묶음 하나면 선언 자리가 하나이고, 슬롯이 늘 때 두 자리가 어긋날 길도 없다.
 *
 * 전부 기본값이 있어 이 slice 밖 호출부는 수정 없이 그대로 컴파일된다(`title` 등 앞 슬롯들과 같은 이유).
 * 주소만 타입이 검증을 든다([NoticeDetailUrl] 의 네 축) — 이 묶음을 손으로 짓는 주체도 그 축 밖의
 * 주소를 실을 수 없다.
 */
data class NoticeFacts(
    val constructionSiteRegion: ConstructionSiteRegion? = null,
    val awardMethodName: AwardMethodName? = null,
    val briefingAt: java.time.Instant? = null,
    val briefingPlace: BriefingPlace? = null,
    val noticeDetailUrl: NoticeDetailUrl? = null,
    /** 「원문에 없었다」와 「아직 걷히지 않았다」를 가르는 갈래 — 참인 행에서만 `null` 이 한 뜻이다. */
    val observation: NoticeFactsObservation = NoticeFactsObservation.NOT_OBSERVED,
)

/**
 * 정규화가 공고 사실에서 낸 **두 수**(M18/18D D-16) — 0 이 정상인 수와 0 이 고장인 수를 한 수로 뭉치지
 * 않는다.
 *
 * [rejectedValues] 는 **값이 있었는데 경계를 못 지난 수**다(길이 상한 초과 · 주소의 네 축 · 읽지 못한
 * 일시). 공백·부재는 거부가 아니라 부재이므로 세지 않는다. 포털이 호스트를 바꾼 날 이 수가 뛴다.
 *
 * [carriedDetailUrls] 는 **검증을 지난 원문 주소를 실은 공고의 수**다. 상류가 그 키를 뺀 날 떨어진다 —
 * 그때 거부 계수는 평온하므로(거부가 아니라 부재다) 그 회귀를 증언하는 것은 이 수뿐이다.
 *
 * 기본 인자를 두지 않는다 — 세는 것을 잊은 호출부가 조용히 지나가는 통로를 만들지 않는다. *
 * **떨궈지는 관측이 나른 거부 값은 세지 않는다** — 정규화가 떨굼 사유를 먼저 보고 항목을 버리면 이
 * 계수는 그 관측을 지나지 않는다. 그 축은 떨굼 사유 계수가 따로 센다.
 */
data class NoticeFactTally(
    val rejectedValues: Int,
    val carriedDetailUrls: Int,
) {
    init {
        require(rejectedValues >= 0) { "버린 값 수는 음수일 수 없다: $rejectedValues" }
        require(carriedDetailUrls >= 0) { "주소를 실은 공고 수는 음수일 수 없다: $carriedDetailUrls" }
    }

    operator fun plus(other: NoticeFactTally): NoticeFactTally =
        NoticeFactTally(rejectedValues + other.rejectedValues, carriedDetailUrls + other.carriedDetailUrls)
}

/**
 * 공사 현장 지역(`cnstrtsiteRgnNm`, M18/18D D-1) — 조달청이 공사 공고에 싣는 **원문 라벨**이다.
 *
 * **분류하지도 줄이지도 않는다**(D-3). 「서울」·「경기」 같은 지역 어휘로 접으면 그것은 판정이고, 이
 * slice 는 표시다(지역 **판정**과 지역순 정렬은 계약 out_of_scope — 첫 정책 팩 뒤다).
 *
 * **길이 상한을 두지 않는다**(D-12). 승인 표에 이 키의 항목크기가 없어 근거가 한 창의 실측뿐이고, 그
 * 수로 조이면 다음 창의 정상 값을 버린다 — 알려진 제한으로 등재한다(`OPEN-18D-UNBOUNDED-UPSTREAM-TEXT`).
 */
@ConsistentCopyVisibility
data class ConstructionSiteRegion private constructor(
    val value: String,
) {
    companion object {
        fun of(raw: String): ConstructionSiteRegion? = trimmedOrNull(raw)?.let(::ConstructionSiteRegion)
    }
}

/**
 * 낙찰 방식 이름(`sucsfbidMthdNm`, M18/18D D-1) — 「적격심사제…」·「협상에의한계약」 등 조달청의 **원문
 * 라벨**이다. 계약 행과 개념([FieldConcept.AWARD_METHOD_NAME])은 M6/6G 가 이미 등재했고 18D 가 그 값을
 * 공고 열에 세운다.
 *
 * **상한이 있는 유일한 축이다**(D-12) — 승인 표(`policy-values.md` §1.6)가 이 키의 항목크기를 **700**
 * 으로 적는다. 상한을 넘는 값은 **자르지 않고 부재로 읽는다**(자르면 운영자가 보는 라벨이 조용히 다른
 * 말이 된다) — 그 수는 수집 마침 줄이 센다(D-16 ⓐ).
 *
 * 상한 리터럴이 두 자리에 산다(이 타입과 V34 의 CHECK). [NoticeRound] 의 세 자리 형식이 값 객체와 V1 의
 * CHECK 에 함께 사는 것과 같은 꼴이고, 두 자리가 어긋나지 않음을 실 DB test 가 잰다.
 */
@ConsistentCopyVisibility
data class AwardMethodName private constructor(
    val value: String,
) {
    companion object {
        /** 승인 표 §1.6 의 항목크기. 정책 선택이 아니라 **상류 문서가 정한 계약 값**이다. */
        const val MAX_LENGTH: Int = 700

        fun of(raw: String): AwardMethodName? =
            trimmedOrNull(raw)?.takeIf { it.length <= MAX_LENGTH }?.let(::AwardMethodName)
    }
}

/**
 * 현장설명 장소(`dcmtgOprtnPlce`, M18/18D D-1) — 원문 라벨. [ConstructionSiteRegion] 과 같은 경계이고
 * 같은 사유로 길이 상한이 없다(D-12).
 *
 * 현장설명 **일시**는 시각 축이라 여기 없다 — 계약이 `DATETIME_NO_ZONE` 이고 마감·개찰과 같은 규칙으로
 * 읽는다(D-20).
 */
@ConsistentCopyVisibility
data class BriefingPlace private constructor(
    val value: String,
) {
    companion object {
        fun of(raw: String): BriefingPlace? = trimmedOrNull(raw)?.let(::BriefingPlace)
    }
}
