package bidvector.procurement

/**
 * `OpeningResult` canonical fact의 저장 port(ADR 0005 D-10.1) — [NoticeRepository]와 같은 형태(⑤).
 *
 * **읽기 port([OpeningResultReader])를 잇는다**(M16/16C 계약 갱신 ⑤) — 이 port 를 받는 자리는
 * 그대로이고, 읽기만 필요한 자리가 좁은 쪽을 받는다. 그래서 「쓰기를 부르지 않는다」를 호출 꼴로
 * 세는 일이 사라진다(그 셈은 닫히지 않았다 — `CanonicalReaders.kt` KDoc).
 */
interface OpeningResultRepository : OpeningResultReader {
    fun persist(
        result: OpeningResult,
        observationKey: ObservationKey,
    ): PersistOutcome

    override fun find(id: NoticeId): OpeningResult?
}
