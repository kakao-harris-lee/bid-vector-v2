package bidvector.workflow.evaluation

import bidvector.procurement.Notice
import bidvector.procurement.NoticeId
import bidvector.qualification.LicenseJudgement
import bidvector.sharedkernel.AccountId

/**
 * 공고 **하나**를 식별자로 읽는 포트(M7/7C ②) — 읽기 하나뿐이다. 쓰기·상태 전이 메서드가
 * 시그니처에 없으므로 이 포트를 쥔 코드가 공고를 바꿀 길이 없다.
 *
 * `bidvector.procurement.NoticeRepository` 를 그대로 받지 않는 이유가 이것이다 — 그 포트는
 * `persist` 를 함께 들고 있어서, 운영자 요청 평가 경로가 그것을 쥐면 「평가가 공고를 고칠 수
 * 있다」가 타입으로 가능해진다. 좁히는 어댑터 하나가 그 능력을 떼어낸다.
 *
 * [CandidateSourcePort] 를 넓히지 않는다 — 그 포트는 **감시 후보 스캔**(전략이 조건을 정하고
 * 상한 초과가 실패다)이고 이 포트는 **운영자가 지목한 공고 하나**다. 둘을 한 포트로 합치면
 * 「조건 없이 전부」와 「정확히 이것」이 같은 메서드의 두 모드가 된다.
 */
fun interface NoticeByIdPort {
    fun find(id: NoticeId): NoticeEdition?
}

/**
 * 공고 한 행과 **그 판 번호**(M17/17D, 계약 D-17D-1 「공고 **판 번호**와 **상태**는 값으로
 * 얼린다」 · vr r1 F-7).
 *
 * **왜 봉투인가.** [Notice] 에는 판 번호 칸이 없다 — 그 타입은 「지금의 공고」이고 판 번호는 그
 * 행의 **개정 횟수**다(V1 `notice.revision` — 초안이 얼리는 공고 스냅샷도 같은 수를 든다).
 * 그 이웃 모듈의 타입 이름을 여기 적지 않는다 — 이 패키지의 조합 경계 게이트는 **소스 줄**을
 * 보므로 주석의 정규화 이름도 참조로 읽힌다(실측: 이름을 적은 판에서 그 게이트가 붉었다).
 * 스냅샷은 「그때 그 판」을 적어야 하므로 그 수가 필요하고, **두 번째 조회로 집으면 그 사이 공고가
 * 개정돼 평가가 본 판과 다른 수를 얼릴 수 있다**. 그래서 같은 읽기가 둘을 함께 낸다(어댑터는 이미
 * 같은 행에서 그 칸을 읽고 복원에서 버리고 있었다).
 *
 * [Notice] 에 칸을 더하지 않는 이유: 그러면 도메인 커널의 모든 공고 값이 「몇 번째 판인가」를
 * 나르고, 판정 규칙이 그 수를 볼 수 있게 된다 — 판정은 판 번호를 쓰지 않는다.
 */
data class NoticeEdition(
    val notice: Notice,
    val revisionNumber: Long,
) {
    init {
        require(revisionNumber >= 1L) { "공고 판 번호는 1 이상이다: $revisionNumber" }
    }
}

/**
 * 자격 판정 **봉투**를 내는 포트(M7/7C ②) — [LicenseGatePort] 는 `verdict` 만 내고 동반
 * 산출(요건 면허명·출처 필드·파싱 실패 행 수·정책 version·유효기간 표시)을 버린다. 화면 C 의
 * 자격 카드는 그 동반 산출이 **근거**라서(QUAL-05 「어떤 원문 → 어떤 규칙 → 어떤 결론」) 버린
 * 값을 쓸 포트가 필요하다.
 *
 * **[LicenseGatePort] 의 시그니처를 넓히지 않는다.** 그 포트를 고치면 `EvaluateCandidatesUseCase`
 * 의 호출 자리가 함께 바뀌어야 하고, 그것은 커널 문면 변경이다. 대신 이 포트가 봉투를 내고
 * 호출부가 그 `verdict` 를 [LicenseGatePort] 자리에 **pin** 해 넘긴다 — 요청당 판정은 한 번이고
 * 응답의 근거와 커널이 쓴 판정이 같은 값에서 나온다(두 자리에 같은 사실을 두지 않는다).
 */
fun interface LicenseJudgementPort {
    /** **M15/15A** — 자격 사실(V12)이 계정 소유라 판정도 계정을 받는다([LicenseGatePort] 와 같은 사유). */
    fun judgementFor(
        account: AccountId,
        notice: Notice,
    ): LicenseJudgement
}
