package bidvector.workflow.evaluation

import bidvector.procurement.NoticeId
import bidvector.sharedkernel.AccountId

/**
 * 얼린 평가의 저장 포트(M17/17D ①) — **첫 인자가 주체다**(15A 관례, `BidCaseStorePort` 와 같은
 * 처방). 그 자리가 서명에 있으므로 「계정 없이 부르는 조회」가 존재할 수 없고, 구현이 필터를
 * 빠뜨리면 소유 경계 test 가 실 DB 위에서 잡는다.
 *
 * **append-only 는 이 인터페이스에 고치는 operation 이 없다는 것으로 1차 선언되고, DB 가 그것을
 * 진다**(계약 D-17D-4) — 역할에 UPDATE 권한이 없고 트리거가 UPDATE 를 거부한다. 인터페이스만으로는
 * 다른 구현이 UPDATE 를 섞을 수 있으므로 그 층을 겹친다.
 */
interface EvaluationSnapshotStorePort {
    /**
     * 얼린다 — **멱등 무해**다(계약 D-17D-9, R-2). 같은 `(account, correlationId)` 가 다시 오면
     * 행을 늘리지도 고치지도 않고 [EvaluationSnapshotWrite.AlreadyStored] 를 낸다. 재시도가 500 이
     * 되지 않아야 하고, 그렇다고 두 번째 값이 첫 값을 덮어쓰지도 않아야 한다(append-only).
     *
     * 실패는 **값으로 낸다**(계약 D-17D-10, R-3) — 예외로 던지면 호출부가 평가 응답 전체를 잃는다.
     * 평가는 이미 끝났고 그 결과는 유효하다: 잃은 것은 「다음에 복원할 수 있다」뿐이다.
     */
    fun store(
        account: AccountId,
        snapshot: EvaluationSnapshot,
    ): EvaluationSnapshotWrite

    /**
     * 그 계정이 그 공고에 대해 마지막으로 얼린 평가 — 없으면 `null`. 남의 계정 행은 보이지 않는다
     * (존재 여부를 흘리지 않는다).
     *
     * **공고 키 축이다**(계약 D-17D-11, R-4) — 건 없이 평가만 한 공고를 재접속 뒤 워크시트에서 열
     * 때가 과제 4 의 한 갈래이고, 건 축 조회(`…/bid-cases/{caseId}/…`)로는 그 갈래가 서지 않는다.
     */
    fun latest(
        account: AccountId,
        notice: NoticeId,
    ): EvaluationSnapshot?
}

/**
 * 적재의 처분 — 세 갈래가 **서로 다른 사실**이다. [Failed] 를 [AlreadyStored] 와 합치면 「저장됐다」가
 * 거짓이 되고, [AlreadyStored] 를 [Stored] 와 합치면 재시도가 행을 늘렸는지 알 수 없다.
 *
 * `JdbcNotificationInbox` 의 규약을 그대로 잇는다(R-3 실측) — 좁은 예외 타입만 잡아 [Failed] 로
 * 옮기고, 그 밖의 예외는 그대로 나간다(버그를 「저장 실패」로 위장하지 않는다).
 */
sealed interface EvaluationSnapshotWrite {
    data object Stored : EvaluationSnapshotWrite

    /** 같은 `(계정, correlation id)` 가 이미 있다 — 재시도이고, 행은 늘지 않았다. */
    data object AlreadyStored : EvaluationSnapshotWrite

    data object Failed : EvaluationSnapshotWrite
}
