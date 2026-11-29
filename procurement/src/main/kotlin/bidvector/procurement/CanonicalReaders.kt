package bidvector.procurement

/**
 * canonical fact 의 **읽기 port 둘**(M16/16C 계약 갱신 ⑤) — 쓰기 멤버가 **없다**.
 *
 * ## 왜 가르는가
 *
 * 쓰기 멤버를 가진 port 를 넘기면, 받은 쪽이 쓰지 않는다는 것을 **호출 꼴을 세어** 지켜야 한다.
 * 그 셈은 닫히지 않았다(16C r1 — verifier·code-reviewer 가 독립으로 세 갈래를 뚫었다: 구체 타입
 * 수신자 · 합성 클래스 · 다른 모듈의 도우미 경유). 쓰기가 **타입에 없으면** 그 셈이 필요 없다 —
 * 부를 멤버가 없는 것은 호출 분석이 아니라 컴파일이 진다.
 *
 * ## 기존 호출부는 바뀌지 않는다
 *
 * [NoticeRepository]·[OpeningResultRepository] 가 이 둘을 **잇는다**. 그래서 저장소를 받는 자리는
 * 전부 그대로이고, 읽기만 필요한 자리(경쟁 표본 조회)가 좁은 쪽을 받는다.
 *
 * ## 멤버가 하나인 것이 성질이다
 *
 * 읽기 port 에 멤버가 늘면 그 멤버가 읽기인지 쓰기인지 **결정해야 한다** — 그 결정을 강제하는
 * 단언이 `app` 쪽 게이트 test 에 있다(멤버 전수 등식 + 쓰기 멤버 교집합 0). 여기 KDoc 이 그 축의
 * 사유를 들고, 그 test 가 수를 든다.
 */
fun interface NoticeReader {
    fun find(id: NoticeId): Notice?
}

/** 개찰 결과의 읽기 port — [NoticeReader] 와 같은 사유·같은 꼴이다. */
fun interface OpeningResultReader {
    fun find(id: NoticeId): OpeningResult?
}
