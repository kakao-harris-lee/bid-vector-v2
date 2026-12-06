package bidvector.app.wiring

import bidvector.adapters.requirement.LicenseEnforcement
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** 조립이 사는 패키지 — 판정 대상은 이 패키지의 **production** class 전수다. */
private const val WIRING_PACKAGE = "bidvector.app.wiring"

/**
 * **출하 배선의 면허 집행 값은 `RecordOnly` 다**(M17/17I D-6 · 알려진 제한 8).
 *
 * 17I 는 요건 표를 채우는 slice 이고 **거르기를 켜지 않는다.** 그 사실은 배선의 **한 값**에 걸려
 * 있어서, 문면으로만 두면 다음 slice 의 평범한 편집 한 줄로 조용히 켜진다 — 그때 사용자 화면에서
 * 공고가 걸러지기 시작하고, 어떤 test 도 그것을 「변경」으로 보지 않는다(다른 test 들은 enforcement 를
 * 자기 인자로 넣어 돌기 때문이다).
 *
 * **술어는 문자열이 아니라 구조다**(CLAUDE.md 「게이트 술어는 … 구조로 닫는다」) — 소스 텍스트
 * grep 이 아니라 **컴파일된 조립 class 의 의존 집합**을 본다. 전체 한정 좌표로 쓰거나 별칭 import 로
 * 바꿔도 같은 자리에서 걸린다.
 *
 * 양성·음성을 **둘 다** 둔다: `RecordOnly` 의 **존재**(배선이 shadow 를 실제로 지난다)와
 * `Enforcing` 의 **부재**. 존재 단언이 없으면 「면허 배선을 통째로 지웠다」도 초록이다.
 *
 * **그런데 「어딘가에 있다」로는 부족하다**(vr r1 F-2 · Codex r1 high). 앞 판의 술어는 패키지 전체의
 * 의존 집합이라 **끊는 자리 둘 중 하나**를 걷어도 다른 하나가 참조를 유지해 초록이었고(변이 M1 —
 * 심사·표시·알림이 보는 게이트가 가려지지 않은 채 전 suite 통과), 값을 패키지 **밖** object 에서
 * 받아 오면 `Enforcing` 부재 단언까지 통과했다(변이 M2). 그래서 이제 **빈마다** 센다 —
 * `RecordOnly` 를 읽는 **메서드 집합**이 그 둘과 **같다**(포함이 아니다: 한쪽을 지우면 집합이 줄어
 * 붉고, 세 번째 소비자가 생기면 늘어 붉는다 — 새 소비자는 이 목록을 의도적으로 고치며 들어온다).
 */
class LicenseEnforcementWiringTest {
    private val wiring =
        ClassFileImporter()
            .withImportOption(ImportOption.DoNotIncludeTests())
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TEST_FIXTURES)
            .importPackages(WIRING_PACKAGE)

    private val wiringDependencies: Set<String> =
        wiring
            .flatMap { it.directDependenciesFromSelf }
            .map { it.targetClass.name }
            .toSet()

    @Test
    fun `출하 조립은 RecordOnly 를 참조하고 Enforcing 을 참조하지 않는다`() {
        // 모집단이 비면 두 단언이 **함께 공허하다**(부재는 자동으로 참이 된다).
        wiringDependencies.shouldNotBeEmpty()

        wiringDependencies shouldContain LicenseEnforcement.RecordOnly::class.java.name
        wiringDependencies shouldNotContain LicenseEnforcement.Enforcing::class.java.name
    }

    @Test
    fun `RecordOnly 를 읽는 빈은 면허 포트 둘이다 — 한쪽을 걷으면 집합이 줄어 붉는다`() {
        val readers =
            wiring
                .flatMap { it.fieldAccessesFromSelf }
                .filter { it.targetOwner.fullName == LicenseEnforcement.RecordOnly::class.java.name }
                .map { "${it.originOwner.simpleName}.${it.origin.name}" }
                .toSet()

        readers shouldBe setOf("EvaluationWiring.licenseGatePort", "EvaluationWiring.licenseJudgementPort")
    }
}
