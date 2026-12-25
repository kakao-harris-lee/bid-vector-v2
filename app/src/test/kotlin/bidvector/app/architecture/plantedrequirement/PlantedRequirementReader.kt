package bidvector.app.architecture.plantedrequirement

import bidvector.adapters.qualification.JdbcRequirementStore
import bidvector.procurement.Notice
import bidvector.procurement.NoticeId
import bidvector.qualification.LicenseJudgement
import bidvector.qualification.LicenseVerdict
import bidvector.qualification.RequirementCollection
import bidvector.sharedkernel.AccountId
import bidvector.workflow.collection.RequirementStorePort
import bidvector.workflow.evaluation.LicenseGatePort
import bidvector.workflow.evaluation.LicenseJudgementPort

/**
 * **심은 자리** — 요건을 읽는 production 자리의 등식(M19/19E E-7 ⓗ)에 대한 **양성 대조**다.
 *
 * 이 class 는 production 이 아니다(test 자리라 production 훑기에서 빠진다). 게이트의 관측 함수를
 * 이 패키지에 겨누면 **축마다 이 이름을 낸다** — 그러므로 production 에 같은 꼴의 자리가 새로
 * 생기면 등식이 붉는다. 심은 자리가 관측되지 않으면 게이트가 아무것도 보지 못하는 것이고, 그 경우
 * 「등식 초록」은 방어가 아니라 **미측정**이다.
 *
 * 다섯 호출을 한 class 에 모은 이유는 축마다 따로 대조를 세우기 위해서다 — 축 하나를 지운 변이에서
 * 그 축의 대조만 붉어야 어느 축이 죽었는지 보인다.
 */
class PlantedRequirementReader(
    private val store: JdbcRequirementStore,
    private val storePort: RequirementStorePort,
    private val gate: LicenseGatePort,
    private val judgement: LicenseJudgementPort,
) {
    fun storedRequirement(notice: NoticeId): RequirementCollection = store.find(notice)

    /** 저장소 class 를 이름으로 부르지 않고 포트로 읽는 꼴. */
    fun portRequirement(notice: NoticeId): RequirementCollection = storePort.stored(notice)

    fun verdict(
        account: AccountId,
        notice: Notice,
    ): LicenseVerdict = gate.verdictFor(account, notice)

    fun judgement(
        account: AccountId,
        notice: Notice,
    ): LicenseJudgement = judgement.judgementFor(account, notice)

    /**
     * **자기 SQL 로 요건 표를 읽는 꼴** — 상수 풀 축의 대조다. 질의를 내지는 않는다: 그 축의 술어가
     * 보는 것은 실행이 아니라 **컴파일된 class 에 남은 문면**이다.
     *
     * 표 이름을 **대문자**로 적는다 — SQL 이 접는 쪽의 증인이다. 소문자 쪽의 증인은 production 자리의
     * 등식이 든다(저장소와 그 SQL 객체가 소문자로 적는다).
     */
    val tableRead: String = "SELECT collected_at FROM NOTICE_REQUIREMENT WHERE notice_number = ?"
}
