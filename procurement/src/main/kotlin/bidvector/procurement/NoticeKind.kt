package bidvector.procurement

/**
 * 공고 종류(M18/18C D-9 — `ntceKindNm` 「공고종류명」) — **문서 열거 어휘 넷**이다. 순서는 승인 표
 * (`reports/evidence/m3/3a/policy-values.md` §1.5)의 표기 순서이고, 그 표가 이 어휘의 정본이다
 * ([BusinessDivision] 과 같은 꼴 · 같은 사유).
 *
 * 18C 의 C0 실측(2026-12-08)에서 이 키는 열린 후보 **전건**에 실려 있었고 값은 이 넷뿐이었다.
 * 그래도 어휘 밖 값을 받을 자리를 [NoticeKindObservation.Unrecognized] 로 둔다 — 상류가 새 라벨을
 * 내는 날 그 값이 **조용히 「취소가 아니다」로 접히지 않게** 하는 것이 그 자리의 전부다.
 */
enum class NoticeKind(
    val label: String,
) {
    REGISTERED("등록공고"),
    CHANGED("변경공고"),
    CANCELLED("취소공고"),
    RENOTICED("재공고"),
    ;

    companion object {
        /** 어휘 밖 라벨은 `null` — 지어내지도 던지지도 않는다([BusinessDivision.fromLabel] 과 같은 관례). */
        fun fromLabel(label: String): NoticeKind? = entries.firstOrNull { it.label == label }
    }
}

/**
 * 한 관측이 공고 종류에 대해 **말한 것** — 세 상태를 타입으로 가른다(「값이 없다」와 「모르는 값이다」를
 * 하나로 접으면 상류의 어휘 변화가 부재와 같아진다).
 */
sealed interface NoticeKindObservation {
    /**
     * 원문이 그 키를 싣지 않았다(또는 공백뿐이다) — **묻지 않았다**. 공백을 여기로 접는 것은
     * `resolvedNoticeId`·`ServiceDivision.of` 와 같은 관례다(빈 문자열은 값이 아니다).
     */
    data object NotPresent : NoticeKindObservation

    /**
     * 값이 있으나 어휘 밖이다 — 전이를 일으키지 않고 **수집 run 이 센다**(D-9). **원문 라벨을 담지
     * 않는다**: 도메인이 모르는 문자열을 들고 다니면 그것을 읽는 자리가 생긴다.
     */
    data object Unrecognized : NoticeKindObservation

    data class Recognized(
        val kind: NoticeKind,
    ) : NoticeKindObservation
}

/**
 * 원문 값 하나 → 관측. `null` 과 공백은 [NoticeKindObservation.NotPresent] 다.
 */
fun noticeKindObservationOf(raw: String?): NoticeKindObservation {
    val trimmed = raw?.trim()?.takeIf(String::isNotEmpty) ?: return NoticeKindObservation.NotPresent
    return NoticeKind.fromLabel(trimmed)?.let(NoticeKindObservation::Recognized)
        ?: NoticeKindObservation.Unrecognized
}

/**
 * 관측된 종류가 일으키는 사건 — **취소 하나**다. 그 밖은 `null`(전이를 일으키지 않는다).
 *
 * `when` 이 소진이라 어휘에 값이 늘면 **여기서 컴파일이 멈춘다** — 새 종류가 「사건 없음」으로 조용히
 * 접히지 않는다. 제목 문자열은 보지 않는다(D-3): 18C C0 에서 제목 접두로 알아볼 수 있던 취소는
 * 종류 키가 알린 취소의 백분의 일에도 못 미쳤다.
 */
fun NoticeKindObservation.observedEvent(): NoticeEvent? =
    when (this) {
        NoticeKindObservation.NotPresent, NoticeKindObservation.Unrecognized -> null
        is NoticeKindObservation.Recognized -> kind.observedEvent()
    }

private fun NoticeKind.observedEvent(): NoticeEvent? =
    when (this) {
        NoticeKind.CANCELLED -> NoticeEvent.CancellationObserved
        NoticeKind.REGISTERED, NoticeKind.CHANGED, NoticeKind.RENOTICED -> null
    }
