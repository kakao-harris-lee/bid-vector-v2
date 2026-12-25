package bidvector.app.architecture

import com.tngtech.archunit.core.domain.JavaAccess
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * **요건을 읽는 production 자리의 집합이 닫혀 있다**(M19/19E E-7 ⓗ).
 *
 * 19E 가 후보를 좁히면서 「요건을 읽는 자리」는 판정 경로의 **전제**가 됐다 — 수집이 요건을 적는
 * 모집단과 판정이 요건을 읽는 모집단이 어긋나면, 수집은 끝까지 걷고도 판정이 읽을 요건이 비어 있다.
 * 그 어긋남은 로그에 아무 표지도 남기지 않으므로 **자리의 집합**을 게이트가 쥔다.
 *
 * 술어는 **호출 관계**다(선언 이름이 아니다). 자리의 이름을 읽는 게이트는 이름 하나를 바꾸면
 * 열리고, 익명 구현은 `$1` 같은 **합성 이름**을 가져 이름 열거로는 셀 수조차 없다. 그래서 관측은
 * 바이트코드의 접근이고, 보유자는 **가장 바깥 class** 로 접는다(익명 구현의 호출은 그것을 담은
 * class 의 몫이다).
 *
 * 축이 셋인 이유는 요건이 읽히는 길이 셋이기 때문이다 — ① 저장된 행을 직접 읽는 길
 * ② 면허 판정 port ③ 단건 판정 port. 어느 하나를 닫아도 나머지 둘이 열려 있으면 집합이 거짓이다.
 *
 * **등식은 (축, 클래스) 쌍이다** — 자리를 클래스 이름만으로 세면 이미 등재된 자리가 **새 축을 더
 * 쥐는** 변화가 조용하다(`TransportSurfaceRules` 의 같은 판단).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RequirementReadSiteGateTest {
    private val policy = ArchitecturePolicy.load()

    private val production: JavaClasses =
        ClassFileImporter()
            .withImportOption(ImportOption.DoNotIncludeTests())
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TEST_FIXTURES)
            .importPackages(policy.packageRoot)

    private val registered: Set<Pair<String, String>> = policy.requirementReadSites.toSet()

    @Test
    fun `요건을 읽는 production 자리의 집합이 닫힌 목록과 같다`() {
        requirementReadSitesIn(production) shouldBe registered
    }

    /**
     * **훑기가 세 모듈을 다 담는다** — `workflow`·`adapters`·`app` 가 모집단에 있어야 등식이
     * 「안 본 것」을 초록으로 세지 않는다. 자리의 등재 집합이 세 모듈을 다 쓰므로 그 접두로 센다.
     */
    @Test
    fun `훑기의 모집단이 세 모듈의 production 클래스를 담는다`() {
        val roots = listOf("workflow", "adapters", "app").map { "${policy.packageRoot}.$it" }

        roots.forEach { root ->
            withClue("$root 아래 production 클래스가 모집단에 없다 — 등식이 공허하다") {
                production.filter { it.packageName.startsWith("$root.") }.shouldNotBeEmpty()
            }
        }
    }

    /**
     * **축마다 자리가 있다** — 축 하나가 비면 그 축의 술어가 죽은 것이고, 그래도 등식은 초록이다
     * (등재 목록에서 그 축의 행을 함께 지우면 되므로). 그래서 축별 계수를 따로 센다.
     */
    @Test
    fun `세 축이 각자 production 자리를 낸다`() {
        val observed = requirementReadSitesIn(production)

        RequirementReadAxis.entries.forEach { axis ->
            withClue("$axis 축이 아무 자리도 내지 않는다 — 술어가 죽었다") {
                observed.filter { it.first == axis.name }.shouldNotBeEmpty()
            }
        }
    }

    /**
     * **양성 대조** — test 자리에 심은 넷째 자리를 같은 관측 함수에 겨누면 **세 축이 각자** 그
     * 이름을 낸다. 심은 자리는 닫힌 목록 밖이므로, 같은 꼴이 production 에 생기면 위 등식이 붉는다.
     *
     * 심은 자리가 production 훑기에 **들어오지 않는다**는 것도 함께 잰다 — 들어온다면 위 등식은
     * 이 fixture 때문에 붉고 있을 것이고, 그것은 게이트가 아니라 하네스의 고장이다.
     */
    @Test
    fun `심은 자리를 세 축이 모두 낸다 — 그리고 그 자리는 닫힌 목록 밖이다`() {
        val planted = ClassFileImporter().importPackages("$PLANTED_PACKAGE..")

        val observed = requirementReadSitesIn(planted)

        RequirementReadAxis.entries.forEach { axis ->
            observed shouldContain (axis.name to PLANTED_SITE)
        }
        withClue("심은 자리가 닫힌 목록에 있다 — 대조가 공허하다") {
            registered.filter { it.second == PLANTED_SITE }.shouldBeEmpty()
        }
        withClue("심은 자리가 production 훑기에 들어왔다 — 하네스의 고장이다") {
            requirementReadSitesIn(production).filter { it.second == PLANTED_SITE }.shouldBeEmpty()
        }
    }

    /** 관측 — (축, 가장 바깥 class) 쌍의 집합. */
    private fun requirementReadSitesIn(classes: JavaClasses): Set<Pair<String, String>> =
        classes
            .flatMap { origin ->
                origin.accessesFromSelf.mapNotNull { access ->
                    axisOf(access)?.let { axis -> axis.name to origin.outermostClassName() }
                }
            }.toSet()

    /**
     * 접근 하나가 **어느 축인가** — 보유자는 정확한 이름이 아니라 **배정 가능성**으로 본다(구현을
     * 한 겹 감싸 부르는 자리도 같은 축이다).
     */
    private fun axisOf(access: JavaAccess<*>): RequirementReadAxis? {
        val target = access.target
        val owner = target.owner
        return RequirementReadAxis.entries.firstOrNull { axis ->
            target.name == axis.member && owner.isAssignableTo(qualified(axis.owner))
        }
    }

    private fun qualified(suffix: String): String = "${policy.packageRoot}.$suffix"

    private companion object {
        private const val PLANTED_PACKAGE = "bidvector.app.architecture.plantedrequirement"

        private const val PLANTED_SITE = "$PLANTED_PACKAGE.PlantedRequirementReader"
    }
}

/**
 * 요건이 읽히는 **길 셋** — 각 축은 (보유자 타입, 멤버 이름) 한 쌍이다.
 *
 * 보유자를 패키지 뿌리 없이 적는다 — 뿌리는 정책 파일의 `package.root` 가 갖는다(두 자리에 적지 않는다).
 */
internal enum class RequirementReadAxis(
    val owner: String,
    val member: String,
) {
    /** 저장된 요건 행을 직접 읽는 길. */
    STORED_ROWS("adapters.qualification.JdbcRequirementStore", "find"),

    /** 평가의 면허 관문 — 요건을 읽어 판정으로 접는다. */
    LICENSE_VERDICT("workflow.evaluation.LicenseGatePort", "verdictFor"),

    /** 단건 판정의 면허 판단 — 같은 요건을 다른 꼴로 읽는다. */
    LICENSE_JUDGEMENT("workflow.evaluation.LicenseJudgementPort", "judgementFor"),
}
