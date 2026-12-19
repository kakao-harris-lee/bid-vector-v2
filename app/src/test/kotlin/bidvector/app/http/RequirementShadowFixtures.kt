package bidvector.app.http

import bidvector.adapters.profile.JdbcOperatorProfileWriter
import bidvector.adapters.qualification.JdbcRequirementStore
import bidvector.adapters.qualification.StoredRequirementLicenseGate
import bidvector.adapters.qualification.StoredRequirementLicenseJudgement
import bidvector.procurement.Notice
import bidvector.procurement.NoticeId
import bidvector.qualification.LICENSE_QUALIFICATION_POLICY
import bidvector.qualification.LicenseJudgement
import bidvector.qualification.LicenseName
import bidvector.qualification.LicenseQualificationPolicyData
import bidvector.qualification.LicenseVerdict
import bidvector.qualification.LmtGrpNo
import bidvector.qualification.LmtSno
import bidvector.qualification.OperatorLicenses
import bidvector.qualification.RequirementCollection
import bidvector.qualification.RequirementRow
import bidvector.qualification.RequirementSourceField
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.Resolution
import bidvector.workflow.evaluation.OperatorProfilePort
import bidvector.workflow.evaluation.ProfileFacts
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import java.time.LocalDate
import javax.sql.DataSource

/**
 * **M17/17I — 면허 shadow 가 기록 전용이라는 사실을 거동으로 재는 두 여정이 함께 쓰는 자리**
 * (vr r1 F-2 의 처방). 요건이 요구하는 면허 — 운영자의 보유 선언에 **없는** 이름이다(미달을 만드는
 * 쪽).
 *
 * 두 여정은 **출하 배선의 서로 다른 포트**를 지난다 — 제안 목록은 `LicenseGatePort`, 공고 단건
 * 평가는 `LicenseJudgementPort`. 둘 다 요건 표를 채운 뒤 **사용자 가시 출력이 빈 표일 때와 같은지**
 * 보고, 그 등식이 공허하지 않다는 증인으로 **감싸지 않은** 어댑터를 같은 DB·같은 정책으로 짓는다.
 *
 * 여기 담긴 것은 두 여정이 공유하는 조립뿐이다(씨앗·요건 쓰기·감싸지 않은 판정). 사본을 두면
 * 한쪽만 고쳐져 갈린다 — 그래서 함수로 둔다.
 */
internal const val REQUIRED_LICENSE = "건축공사업"

/** 운영자가 보유 선언에 담은 면허 — 요건이 이 이름을 요구하면 충족이다. */
internal const val HELD_LICENSE = "토목공사업"

/**
 * 보유 면허 선언 — 세 상태 가운데 `Declared` 다(미설정·`NotDeclared` 는 커널이 `Uncertain` 으로
 * 답해 요건과 무관하게 같은 라벨이 되고, 그러면 아래 등식이 공허해진다).
 *
 * 쓰기는 **출하 어댑터**로 한다 — 손 SQL 로 프로필 행의 꼴을 지어내면 그 꼴이 출하와 갈린다.
 */
internal fun declareHeldLicenses(
    dataSource: DataSource,
    accountId: Long,
    vararg names: String,
) {
    JdbcOperatorProfileWriter(dataSource).save(
        AccountId(accountId),
        ProfileFacts(
            businessTypes = emptySet(),
            licenses = OperatorLicenses.Declared(names.map { LicenseName(it) }),
            regionTerms = emptyList(),
        ),
    )
}

/**
 * 요건 행 하나 — **출하 저장소로** 적는다(수집 경로가 쓰는 그 객체다).
 *
 * 출처 필드는 `LcnsLmtNm`(면허제한명) 하나다. `PermsnIndstrytyList` 를 쓰면 커널이 「업종 제한은
 * 판정하지 않는다」로 `Uncertain` 을 내므로 충족 쪽 팔이 서지 않는다.
 */
internal fun storeRequirement(
    dataSource: DataSource,
    id: NoticeId,
    licenseName: String,
) {
    val row =
        RequirementRow.Parsed(
            groupNo = LmtGrpNo("001"),
            serialNo = LmtSno("000001"),
            sourceField = RequirementSourceField.LcnsLmtNm,
            licenseNames = listOf(LicenseName(licenseName)),
        )
    // 덧붙임은 행 하나에 「없음」 하나다 — 주력분야는 판정이 읽지 않으므로 이 하네스의 축이 아니다.
    JdbcRequirementStore(dataSource).save(id, RequirementCollection.Collected(listOf(row)), listOf(null))
}

/**
 * **판정 자체** — 요건 표를 두 상태로 채우고(미보유 면허 요구 · 보유 면허 요구) 그 상태마다
 * 감싸지 않은 어댑터의 판정 **꼴이 다른데도** [observe] 가 내는 것이 [baseline] 과 같은지 본다.
 *
 * 두 상태를 함께 세우는 이유는 한쪽만 세우면 「찬 표가 영향이 없다」와 「찬 표가 읽히지 않는다」가
 * 구별되지 않기 때문이다. 여정마다 다른 것은 **무엇을 보는가**([observe])와 **어느 포트의 판정을
 * 증인으로 쓰는가**([unwrappedVerdict]) 둘뿐이라 판정은 여기 한 자리에 둔다.
 */
internal fun <T> assertFilledTableKeepsOutput(
    baseline: T,
    fill: (String) -> Unit,
    unwrappedVerdict: () -> LicenseVerdict,
    observe: () -> T,
) {
    val arms =
        listOf(
            REQUIRED_LICENSE to LicenseVerdict.Ineligible::class,
            HELD_LICENSE to LicenseVerdict.Eligible::class,
        )
    arms.forEach { (required, unwrapped) ->
        fill(required)

        withClue("요건 면허 $required") {
            unwrapped.isInstance(unwrappedVerdict()) shouldBe true
            observe() shouldBe baseline
        }
    }
}

/** 감싸지 않은 **게이트**(제안 목록이 지나는 포트)의 판정 — 출하 배선이 쥔 그 세 입력으로 짓는다. */
internal fun unwrappedGateVerdict(
    dataSource: DataSource,
    profiles: OperatorProfilePort,
    accountId: Long,
    notice: Notice,
): LicenseVerdict =
    StoredRequirementLicenseGate(
        JdbcRequirementStore(dataSource),
        profiles,
        resolvedLicensePolicy(),
    ).verdictFor(AccountId(accountId), notice)

/** 감싸지 않은 **판정**(공고 단건 평가가 지나는 포트)의 결과 — 같은 세 입력으로 짓는다. */
internal fun unwrappedJudgement(
    dataSource: DataSource,
    profiles: OperatorProfilePort,
    accountId: Long,
    notice: Notice,
): LicenseJudgement =
    StoredRequirementLicenseJudgement(
        JdbcRequirementStore(dataSource),
        profiles,
        resolvedLicensePolicy(),
    ).judgementFor(AccountId(accountId), notice)

/**
 * 증인이 쓰는 해소된 정책 — **출하 해소 자리와 같은 날짜원(벽시계 `LocalDate.now()`)을 쓴다**
 * (cr r3 R3-3). 출하 자리는 `EvaluationWiring.resolvedLicensePolicy`(private `val`)이고 그 값은
 * 빈이 아니라 이 fixture 가 빌려올 수 없다 — 그래서 **복사가 강제된** 결합이고, 보이게 적는다.
 *
 * **깨지는 꼴**: 출하가 정책 해소를 `Clock` 으로 옮기면 이 증인만 벽시계에 남아 두 여정이
 * 「포트가 쓰는 것과 다른 정책 판」을 비교하고, 그 어긋남을 **어느 게이트도 보지 못한다**(증인은
 * test 코드다). 그 날에는 이 함수도 같은 날짜원으로 옮긴다 — `OPEN-17I-POLICY-CLOCK-MIRROR`.
 */
private fun resolvedLicensePolicy(): Resolution.Resolved<LicenseQualificationPolicyData> =
    when (val resolution = LICENSE_QUALIFICATION_POLICY.resolve(LocalDate.now())) {
        is Resolution.Resolved<LicenseQualificationPolicyData> -> resolution
        is Resolution.NotApplicable -> error("면허 정책이 해소되지 않았다: 오늘 유효한 판이 없다")
    }
