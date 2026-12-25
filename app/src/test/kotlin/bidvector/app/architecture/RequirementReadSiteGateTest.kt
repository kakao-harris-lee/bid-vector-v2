package bidvector.app.architecture

import com.tngtech.archunit.core.domain.JavaAccess
import com.tngtech.archunit.core.domain.JavaClass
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
 * 술어는 선언 이름이 아니다. 자리의 이름을 읽는 게이트는 이름 하나를 바꾸면 열리고, 익명 구현은 `$1`
 * 같은 **합성 이름**을 가져 이름 열거로는 셀 수조차 없다. 그래서 관측은 **컴파일된 class** 에 걸고,
 * 호출자는 **가장 바깥 class** 로 접는다(익명 구현의 호출은 그것을 담은 class 의 몫이다).
 *
 * 계약이 드는 축은 **넷**이고 이 게이트의 축 이름은 **다섯**이다 — 면허 포트 둘을 각각의 축으로
 * 갈랐다(한 포트의 메서드가 죽으면 그 축의 대조만 붉어 어느 길이 닫혔는지 보인다). 세는 길은 이렇다.
 *  1. 저장된 요건 행을 읽는 저장소의 멤버를 부르는 자리(`STORED_ROWS`)
 *  2. 저장소 class 를 이름으로 부르지 않고 **포트**로 읽는 자리(`STORE_PORT`)
 *  3. 면허 관문 포트 · 단건 판정 포트를 부르는 자리(`LICENSE_VERDICT` · `LICENSE_JUDGEMENT`)
 *  4. 요건 표의 이름을 **상수 풀에 든** class(`TABLE_NAME`)
 *
 * 넷째 축이 앞의 셋과 다른 층에 서는 까닭은 측정이다 — 계약의 첫 문면은 「`RequirementSql` 을 참조하는
 * 자리」였는데 그 상수들은 `const val` 이라 **쓰는 자리에 인라인**되어 바이트코드에 참조가 남지 않는다
 * (`javap -c` 로 0 을 쟀다 · 검증 H-1). 인라인된 **문면**은 쓰는 class 의 상수 풀에 남으므로 그것을
 * 센다: 그 상수를 빌려 읽는 자리와 **자기 SQL 로 읽는 자리**가 함께 잡힌다. 표 이름을 실행 때 이어
 * 붙이는 자리는 여전히 밖이고(알려진 제한), 우연히 그 글자를 든 class 가 잡히는 **오탐 방향**은
 * 등재로 닫는다.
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

    /** 모집단 전수를 **한 번만** 읽는다 — 상수 풀 축이 class 파일의 바이트를 연다. */
    private val productionSites: Set<Pair<String, String>> by lazy { requirementReadSitesIn(production) }

    @Test
    fun `요건을 읽는 production 자리의 집합이 닫힌 목록과 같다`() {
        productionSites shouldBe registered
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
     *
     * 이 열거는 enum 에서 파생되므로 **축 자체가 사라지는** 변화는 여기서 잡히지 않는다(지워진 축은
     * 아예 돌지 않는다) — 그 자리는 아래의 값 등식이 진다.
     */
    @Test
    fun `축마다 production 자리를 낸다`() {
        REQUIREMENT_READ_AXIS_IDS.forEach { axis ->
            withClue("$axis 축이 아무 자리도 내지 않는다 — 술어가 죽었다") {
                productionSites.filter { it.first == axis }.shouldNotBeEmpty()
            }
        }
    }

    /**
     * **양성 대조** — test 자리에 심은 자리를 같은 관측 함수에 겨누면 **축마다** 그 이름을 낸다. 심은
     * 자리는 닫힌 목록 밖이므로, 같은 꼴이 production 에 생기면 위 등식이 붉는다.
     *
     * 심은 자리가 production 훑기에 **들어오지 않는다**는 것도 함께 잰다 — 들어온다면 위 등식은
     * 이 fixture 때문에 붉고 있을 것이고, 그것은 게이트가 아니라 하네스의 고장이다.
     */
    @Test
    fun `심은 자리를 축마다 낸다 — 그리고 그 자리는 닫힌 목록 밖이다`() {
        val planted = ClassFileImporter().importPackages("$PLANTED_PACKAGE..")

        val observed = requirementReadSitesIn(planted)

        REQUIREMENT_READ_AXIS_IDS.forEach { axis ->
            observed shouldContain (axis to PLANTED_SITE)
        }
        withClue("심은 자리가 닫힌 목록에 있다 — 대조가 공허하다") {
            registered.filter { it.second == PLANTED_SITE }.shouldBeEmpty()
        }
        withClue("심은 자리가 production 훑기에 들어왔다 — 하네스의 고장이다") {
            productionSites.filter { it.second == PLANTED_SITE }.shouldBeEmpty()
        }
    }

    /**
     * **축의 집합이 값으로 잠긴다**(리뷰 r2 L-3) — 축별 계수의 열거가 enum 에서 파생되므로, enum 에서
     * 축을 지우고 등재 목록의 그 행까지 함께 지우면 **모든 test 가 초록**이 된다. 축 이름의 집합을 여기
     * 값으로 적어 그 걸음이 이 값을 함께 고치는 **의도된** 변화가 되게 한다(같은 test 트리의 기대 계수
     * 상수와 같은 꼴).
     */
    @Test
    fun `게이트가 세는 축의 집합이 값과 같다`() {
        REQUIREMENT_READ_AXIS_IDS.toSet() shouldBe EXPECTED_REQUIREMENT_READ_AXES
        withClue("축 이름에 중복이 있다 — 집합 등식만으로는 가려진다") {
            REQUIREMENT_READ_AXIS_IDS.size shouldBe EXPECTED_REQUIREMENT_READ_AXES.size
        }
    }

    /** 관측 — (축, 가장 바깥 class) 쌍의 집합. 축의 층이 둘이라 두 관측의 **합집합**이다. */
    private fun requirementReadSitesIn(classes: JavaClasses): Set<Pair<String, String>> =
        callSitesIn(classes) + tableNameSitesIn(classes)

    /** 부르는 자리 — 바이트코드의 접근 관계. */
    private fun callSitesIn(classes: JavaClasses): Set<Pair<String, String>> =
        classes
            .flatMap { origin ->
                origin.accessesFromSelf.mapNotNull { access ->
                    axisOf(access)?.let { axis -> axis.name to origin.outermostClassName() }
                }
            }.toSet()

    /** 표 이름을 든 자리 — 컴파일된 class 의 **바이트**(상수 풀의 문면은 거기 남는다). */
    private fun tableNameSitesIn(classes: JavaClasses): Set<Pair<String, String>> =
        classes
            .filter(::holdsRequirementTableName)
            .map { REQUIREMENT_TABLE_AXIS to it.outermostClassName() }
            .toSet()

    private fun holdsRequirementTableName(javaClass: JavaClass): Boolean {
        // 원천을 못 열면 **게이트를 세운다**(검증 r2 L-1) — 「표 이름 없음」으로 접으면 새 class 하나가
        // 조용히 빠진다. 전부 비는 꼴은 모집단 단언이 잡지만 **하나**는 아무 test 도 잡지 않는다.
        val source =
            javaClass.source.orElse(null)
                ?: error("원천을 열 수 없는 production class 가 모집단에 있다: ${javaClass.name}")
        val uri = source.uri
        val bytes = uri.toURL().openStream().use { it.readBytes() }
        // 상수 풀의 UTF8 항목은 ASCII 를 바이트로 그대로 담는다 — 표 이름도 ASCII 다.
        // **대소문자를 가리지 않는다** — SQL 은 따옴표 없는 식별자의 대소문자를 접으므로 `NOTICE_REQUIREMENT`
        // 도 같은 표를 읽는다. ISO-8859-1 로 읽은 바이트라 접힘이 ASCII 밖으로 넓어질 수 있지만 그 방향은
        // 오탐이고, 오탐은 닫힌 목록의 등재가 닫는다(누락은 닫지 못한다).
        return String(bytes, Charsets.ISO_8859_1).contains(REQUIREMENT_TABLE_NAME, ignoreCase = true)
    }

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

        private val EXPECTED_REQUIREMENT_READ_AXES =
            setOf("STORED_ROWS", "STORE_PORT", "LICENSE_VERDICT", "LICENSE_JUDGEMENT", "TABLE_NAME")
    }
}

/**
 * 요건을 **부르는** 길 — 각 축은 (보유자 타입, 멤버 이름) 한 쌍이다.
 *
 * 보유자를 패키지 뿌리 없이 적는다 — 뿌리는 정책 파일의 `package.root` 가 갖는다(두 자리에 적지 않는다).
 */
internal enum class RequirementReadAxis(
    val owner: String,
    val member: String,
) {
    /** 저장된 요건 행을 직접 읽는 길. */
    STORED_ROWS("adapters.qualification.JdbcRequirementStore", "find"),

    /** 저장소 class 를 이름으로 부르지 않고 **포트**로 읽는 길(요건 수집의 건너뜀 판정이 그 길이다). */
    STORE_PORT("workflow.collection.RequirementStorePort", "stored"),

    /** 평가의 면허 관문 — 요건을 읽어 판정으로 접는다. */
    LICENSE_VERDICT("workflow.evaluation.LicenseGatePort", "verdictFor"),

    /** 단건 판정의 면허 판단 — 같은 요건을 다른 꼴로 읽는다. */
    LICENSE_JUDGEMENT("workflow.evaluation.LicenseJudgementPort", "judgementFor"),
}

/** 다섯째 축의 이름 — 부르는 자리가 아니라 **표 이름을 든** class 다. */
internal const val REQUIREMENT_TABLE_AXIS = "TABLE_NAME"

/**
 * 요건 표의 이름 — 행 표(`..._row`)의 이름도 이 글자를 품으므로 **부분 일치**가 두 표를 함께 센다.
 */
internal const val REQUIREMENT_TABLE_NAME = "notice_requirement"

/** 게이트가 세는 축의 이름 전수 — 축별 계수와 양성 대조가 이 목록을 돈다. */
internal val REQUIREMENT_READ_AXIS_IDS: List<String> =
    RequirementReadAxis.entries.map { it.name } + REQUIREMENT_TABLE_AXIS
