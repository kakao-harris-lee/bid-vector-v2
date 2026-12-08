package bidvector.procurement

/**
 * `Notice` canonical fact의 저장 port(ADR 0005 D-10.1) — raw append → canonical fold → audit이
 * [persist] 하나의 항목 트랜잭션 안에 있다(⑤, 구현이 그 경계를 강제한다 — 이 인터페이스
 * 자체는 경계를 표현하지 않는다). `observationKey`는 [RawObservationStore.append]가 낸 값을
 * 그대로 전달받는다 — canonical fold의 입력이 raw 행을 가리켜야 한다(②).
 *
 * **읽기 port([NoticeReader])를 잇는다**(M16/16C 계약 갱신 ⑤) — 사유는 [OpeningResultRepository] 와 같다.
 */
interface NoticeRepository : NoticeReader {
    fun persist(
        command: NoticeCollected,
        observationKey: ObservationKey,
    ): NoticePersistResult

    override fun find(id: NoticeId): Notice?
}

/**
 * 공고 저장 한 번의 결과(M18/18C D-19) — canonical **쓰기 처분**과 **상태 관측 처분**을 함께 나른다.
 *
 * 왜 공유 처분 타입([PersistOutcome])에 값을 더하지 않는가: 그 타입은 저장소 **넷**(공고 · 개찰 결과 ·
 * 예비가격 · 자격 원문)이 함께 쓰고 상태 축은 공고에만 있다. 거기에 더하면 개찰·자격 쪽 소진 분기까지
 * 번지고, 그 분기에 「이 저장소에는 뜻이 없는 값」이 선다.
 *
 * 왜 기본 인자 통로가 아닌가: 수집 run 이 이 처분을 **세야** 한다(D-9 · D-10′). 기본값으로 흘려보내는
 * 통로를 두면 세는 것을 잊은 호출부가 조용히 지나간다 — 컴파일러가 소비를 강제하는 쪽을 고른다.
 */
data class NoticePersistResult(
    val write: PersistOutcome,
    val status: StatusObservationOutcome,
)

/** 한 관측의 **상태 축 처분**(M18/18C D-9 · D-10′). [UNRECOGNIZED] · [REJECTED] 가 마침 줄이 세는 둘이다. */
enum class StatusObservationOutcome {
    /** 원문이 공고 종류를 싣지 않았다 — 묻지 않았다. */
    NOT_OBSERVED,

    /** 종류를 읽었고 전이를 일으키는 값이 아니다(등록 · 변경 · 재공고). */
    NO_EVENT,

    /** 전이가 일어나 상태가 움직였다. */
    MOVED,

    /** 사건이 데려가는 상태에 **이미** 있었다 — 무변경이고 거부가 아니다(D-10′). */
    ALREADY,

    /** 어휘 밖 값이다 — 전이 0. 상류가 새 라벨을 내면 이 계수가 드러낸다(D-9). */
    UNRECOGNIZED,

    /** 전이표가 거부했다 — 쓰지 않고 센다(D-10′). 오늘의 전이표에서는 종단 상태(낙찰·실패)에서만 난다. */
    REJECTED,
    ;

    /**
     * 그 원문이 공고 종류를 **싣고 있었는가**(M18/18C D-20). 「어휘 밖」도 싣고 있었다 — 값이 있었고
     * 읽지 못한 것이다.
     *
     * 이 축을 세는 이유는 [UNRECOGNIZED] 가 덮지 못하는 회귀가 있기 때문이다. 상류가 **키 자체를**
     * 응답에서 빼면 모든 관측이 [NOT_OBSERVED] 로 가고 상태 축 계수 셋이 전부 0 으로 평온해진다 —
     * 100% 에서 0% 로 가는 변화를 아무 줄도 말하지 않는다. C0 은 그 키가 열린 후보 **전건**에 실려
     * 있음을 보였으므로, 이 수가 0 으로 떨어지는 것이 그 회귀의 증인이다.
     *
     * 소진 `when` 으로 적는다 — 처분이 하나 늘면 컴파일러가 그 자리에서 분류를 강제한다(부정 술어
     * 하나로 쓰면 새 처분이 조용히 「실려 있었다」로 들어온다).
     */
    val carriedNoticeKind: Boolean
        get() =
            when (this) {
                NOT_OBSERVED -> false
                NO_EVENT, MOVED, ALREADY, UNRECOGNIZED, REJECTED -> true
            }
}
