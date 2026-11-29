package bidvector.app.architecture

import com.tngtech.archunit.ArchConfiguration
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * 경계 게이트의 **양성** 쪽 — production 바이트코드가 규칙을 지킨다.
 *
 * `ArchRule.check` 는 `that()` 이 아무 클래스도 고르지 못하면 실패한다. 그래서 모듈이 비면
 * 규칙이 공허하게 통과하지 않고 **실패한다** — 모듈 경계 앵커가 그 실패를 막는 유일한 것이며
 * 도메인 코드가 들어오면 앵커 없이도 규칙이 선다.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ArchitectureGateTest {
    private val policy = ArchitecturePolicy.load()
    private val rules = ArchitectureRules(policy)
    private val production: JavaClasses =
        ClassFileImporter()
            .withImportOption(ImportOption.DoNotIncludeTests())
            // ④(d)(D-2, 방어 심층) — `testFixtures` 산출물이 있다면(constructive
            // 가드 ④(a)를 우회했을 때) 이 production 스캔에 섞여 들지 않게 한다.
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TEST_FIXTURES)
            .importPackages(policy.packageRoot)

    /**
     * **멤버 규칙은 ArchUnit 의 classpath 해석에 기대고 있다.** 그 설정을 끄고 재 보면 이
     * corpus 의 접근이 전부 미해결이 되고, 그때는 owner 의 상위 타입도 함께 알 수 없어
     * 상위 타입 훑기 fallback 이 **아무것도 잡지 못한다** — `printStackTrace` 보고가 0 이 된다.
     *
     * 기본값이 켜짐이라 지금은 참이지만, `archunit.properties` 한 줄로 꺼질 수 있고 그러면
     * 게이트가 **조용히** 눈을 감는다. 그 부재를 시끄럽게 만드는 것이 이 단언이다.
     */
    @Test
    fun `멤버 판정이 기대는 classpath 해석이 켜져 있다`() {
        ArchConfiguration.get().resolveMissingDependenciesFromClassPath() shouldBe true
    }

    /**
     * PR #58 A — **빈 `should` 에서 실패하는** 설정이 실제로 켜져 있다. 이 저장소의 여러 게이트가
     * 「뿌리가 비면 규칙이 공허하게 통과하지 않는다」에 기대는데, 그것을 지탱하는 것은 이 설정 하나다.
     *
     * `archunit.properties` 의 키 이름이 틀리면 **아무 설정도 켜지지 않는다**(앞 판이 그랬다 —
     * `failOnEmptyShould` 로 적어 죽은 핀이었다). 그래서 설정 값을 읽어서 본다.
     */
    @Test
    fun `빈 should 에서 실패하는 설정이 켜져 있다 — 핀의 키 이름까지`() {
        ArchConfiguration.get().getPropertyOrDefault(FAIL_ON_EMPTY_SHOULD, "") shouldBe "true"
    }

    /**
     * PR #58 A — 설정 값만 보면 「그 값이 거동을 만드는가」는 재지 못한다. 아무 클래스도 고르지 못하는
     * 규칙을 실제로 돌려 **실패하는 것**을 잰다. 핀이 죽거나 ArchUnit 이 거동을 바꾸면 여기가 붉다.
     */
    @Test
    fun `아무 클래스도 고르지 못하는 규칙은 실제로 실패한다`() {
        val vacuous =
            classes()
                .that()
                .resideInAPackage("${policy.packageRoot}.없는패키지..")
                .should()
                .bePublic()

        shouldThrow<AssertionError> { vacuous.check(production) }
    }

    @Test
    fun `루트 아래 1급 패키지는 승인된 모듈 집합과 정확히 같다`() {
        val prefix = "${policy.packageRoot}."
        val observed =
            production
                .map { it.packageName }
                .filter { it.startsWith(prefix) }
                .map { it.removePrefix(prefix).substringBefore('.') }
                .toSortedSet()

        observed shouldBe policy.allModules.toSortedSet()
    }

    @Test
    fun `도메인 모듈이 허용 목록 밖을 보지 않는다`() {
        rules.domainMayOnlyDependOnAllowedPackages(policy.packageRoot).checkAll()
    }

    @Test
    fun `업무 모듈이 서로를 직접 참조하지 않는다`() {
        rules.businessDomainModulesMustNotReferenceEachOther(policy.packageRoot).checkAll()
    }

    @Test
    fun `의존 방향이 한 방향이다`() {
        rules.dependencyDirectionIsOneWay(policy.packageRoot).checkAll()
    }

    @Test
    fun `패키지에 순환이 없다`() {
        rules.packagesMustBeFreeOfCycles(policy.packageRoot).checkAll()
    }

    @Test
    fun `기술 계층 이름을 패키지로 쓰지 않는다`() {
        rules.packageNamesMustNotBeTechnicalLayers(policy.packageRoot).checkAll()
    }

    /**
     * D-6A3-9 — assemble* 호출자 집합이 허용 목록과 같다(부재 쪽). [production]이 9 모듈
     * 전체를 이미 담고 있어(이 파일 클래스 문서 「조합 지점」) 별도 cross-module 스캔이
     * 필요 없다.
     */
    @Test
    fun `assemble 커널 호출자는 architecture-policy 허용 목록 밖에 없다`() {
        rules.assembleCallersMustBeAllowedSet(policy.allowedAssembleCallers).checkAll()
    }

    /** D-6A3-17(a) — app 이 다루는 NotificationRequestPort 구현체 집합이 구조로 닫힌다. */
    @Test
    fun `app 이 다루는 NotificationRequestPort 구현은 허용 목록의 부분집합이고 outbox 쓰기 타입을 참조하지 않는다`() {
        rules
            .notificationPortMustBeStructurallyClosed(
                appRoot = "${policy.packageRoot}.app",
                portTypeName = policy.notificationPortType,
                allowedImpls = policy.notificationPortAllowedImpls.toSet(),
                forbiddenOutboxTypes = policy.outboxForbiddenTypes.toSet(),
            ).checkAll()
    }

    /** D-6A3-17(b) — app production 전체가 참조하는 adapters.ml 타입 집합이 구조로 닫힌다. */
    @Test
    fun `app production 이 참조하는 adapters ml 타입은 허용 목록의 부분집합이다`() {
        rules
            .appMustOnlyReferenceMlTypes(
                appRoot = "${policy.packageRoot}.app",
                mlPackage = policy.mlPackage,
                allowedTypes = policy.mlAllowedTypes.toSet(),
                allowedPairs = policy.mlAllowedPairs.toSet(),
            ).checkAll()
    }

    /**
     * M16/16C ⓙ — app production 이 참조하는 `MlAnalysisPort` **구현** 집합이 구조로 닫힌다.
     * 위 (b)와 **다른 축**이다: 저쪽은 패키지를, 이쪽은 구현 가능성을 본다.
     */
    @Test
    fun `app production 이 참조하는 MlAnalysisPort 구현은 허용 목록의 부분집합이다`() {
        rules
            .appMlPortMustBeStructurallyClosed(
                appRoot = "${policy.packageRoot}.app",
                portTypeName = policy.mlPortType,
                allowedImpls = policy.mlPortAllowedImpls.toSet(),
            ).checkAll()
    }

    /** D-6A3-25 — app production 전체가 평가·전략 포트를 허용된 (호출자, 포트.메서드) 쌍으로만 호출한다. */
    @Test
    fun `app production 은 허용된 호출자 포트 메서드 쌍으로만 평가 전략 포트를 부른다`() {
        rules
            .appPortCallsMustBeAllowedPairs(
                appRoot = "${policy.packageRoot}.app",
                ports = policy.portCallPorts.toSet(),
                allowedPairs = policy.portCallAllowedPairs.toSet(),
            ).checkAll()
    }

    private fun List<ArchRule>.checkAll() = forEach { rule -> rule.check(production) }

    private companion object {
        /** ArchUnit 1.5.0 `AllowEmptyShould` 의 설정 키 — 이름이 틀리면 핀이 조용히 죽는다. */
        const val FAIL_ON_EMPTY_SHOULD = "archRule.failOnEmptyShould"
    }
}
