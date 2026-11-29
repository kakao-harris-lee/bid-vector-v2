package bidvector.app.architecture

import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.lang.ArchRule
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

/**
 * 경계 게이트의 **음성** 쪽 — `milestone-1.md` 「완료 조건」이 요구하는 *"일부러 넣은 test fixture가 실제로
 * 실패"* 다. `ADR 0006` §4 — *"게이트가 있다는 주장이 아니라 게이트가 잡는다는 증거가 기준"*.
 *
 * 규칙을 fixture 전용으로 새로 쓰지 않는다. production 을 지키는 **같은 규칙 값**에 fixture
 * 루트를 넣어 평가하므로, 이 단언이 참이면 production 게이트가 그 위반을 잡는다는 뜻이다.
 * 위반 목록에서 심어 둔 타입 이름을 확인하므로, fixture 가 더 이상 위반을 표현하지 않게 되면
 * 「다른 위반이 대신 잡혀서」 통과하는 일이 없다.
 *
 * `ArchRule.evaluate` 는 빌드를 깨뜨리지 않고 구조화된 결과를 준다 — fixture 는 컴파일되지만
 * production classpath 에는 오르지 않는다.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ArchitectureGateCatchesViolationsTest {
    private val policy = ArchitecturePolicy.load()
    private val rules = ArchitectureRules(policy)
    private val fixtureRoot = "${policy.packageRoot}.archfixture.violating"
    private val violating: JavaClasses = ClassFileImporter().importPackages(fixtureRoot)

    /**
     * **가족마다 하나씩 심는다.** 한 가족(Spring)만 확인하면 나머지 금지 목록이 실제로 구속하는지
     * 알 수 없고, 목록에 좌표 하나를 빠뜨린 것도 드러나지 않는다 — `java.net.http` 만 적으면
     * `java.net.HttpURLConnection` 이 통과하는 식이다.
     */
    @ParameterizedTest(name = "{0} ← {1}")
    @CsvSource(
        "FrameworkLeak,org.springframework",
        "PersistenceLeak,jakarta.persistence",
        "SerializationLeak,tools.jackson",
        "HttpLeak,java.net",
        "BrokerLeak,jakarta.jms",
        "SqlLeak,java.sql",
        "FileIoLeak,java.io",
        "GrpcLeak,io.grpc",
        "ProtobufLeak,com.google.protobuf",
        "ChannelLeak,java.nio.channels",
        "ConsoleIoLeak,kotlin.io",
        "AllowListFileIoLeak,java.util.Formatter",
        "ResourceBundleLeak,java.util.ResourceBundle",
        "AmbientEnvLeak,java.util.Locale",
        "ReflectionLeak,kotlin.reflect",
    )
    fun `금지 가족마다 심은 위반을 그 사유로 잡는다`(
        fixture: String,
        forbiddenTarget: String,
    ) {
        rules.domainMayOnlyDependOnAllowedPackages(fixtureRoot).mustReport(fixture, forbiddenTarget)
    }

    /**
     * T-D 는 클래스가 아니라 **멤버**로 잡으므로 사유 문자열이 다르다 — 따로 단언한다.
     * 목록은 손 열거가 아니라 `memberEffectGate` 가 도출한 후보의 분류이며, 아래 넷은 그
     * 도출이 스스로 낸 좌표다(시스템 프로퍼티 · 예외의 I/O · 비결정성 · 실행 스택).
     */
    @ParameterizedTest(name = "{0} ← {1}")
    @CsvSource(
        "SystemPropertyLeak,getBoolean",
        "ExceptionIoLeak,printStackTrace",
        "NondeterminismLeak,random",
        "NondeterminismLeak,shuffle",
        "StackTraceLeak,getStackTrace",
    )
    fun `허용된 클래스 안의 금지 멤버를 잡는다`(
        fixture: String,
        forbiddenMember: String,
    ) {
        rules.domainMayOnlyDependOnAllowedPackages(fixtureRoot).mustReport(fixture, forbiddenMember)
    }

    /**
     * **구체 예외 타입을 거쳐도 잡힌다.** 바이트코드의 owner 가 `IllegalStateException` 이므로
     * owner 로 재면 이 접근이 통과한다 — 그래서 선언 클래스로 잰다.
     */
    @Test
    fun `상속으로 물려받은 금지 멤버도 선언 클래스로 잡는다`() {
        rules
            .domainMayOnlyDependOnAllowedPackages(fixtureRoot)
            .mustReport("ExceptionIoLeak.reportConcrete", "printStackTrace")
    }

    /**
     * **양성 쪽.** 실제 도메인이 쓸 형태(`data class`·nullable·컬렉션·`sealed`·`when`·비교)가
     * 같은 규칙을 통과해야 한다. 이것이 없으면 게이트는 도메인이 비어 있는 동안만 초록이다.
     */
    @Test
    fun `실제 도메인 형태는 통과한다`() {
        val allowed = ClassFileImporter().importPackages("${policy.packageRoot}.archfixture.allowed")
        val violations =
            rules
                .domainMayOnlyDependOnAllowedPackages("${policy.packageRoot}.archfixture.allowed")
                .flatMap { rule -> rule.evaluate(allowed).failureReport.details }
        violations.shouldBeEmpty()
    }

    /**
     * **실측이 알려진 제한 11 의 전제를 정정한다.** 그 항목은 상수 풀의 Class 엔트리가 ArchUnit
     * 의존으로 기록되지 않는다고 적었다(`javap` 기준). 이 fixture 로 재보면 ArchUnit 은 class
     * literal 을 `references class object` 라는 **별도 의존 종류**로 추적한다 — 바이트코드
     * 상수 풀의 모양과 ArchUnit 의 의미 모델은 다른 층이다. `checklist.md` 가 이 실측으로
     * 정정된다.
     */
    @Test
    fun `class literal 은 바이트코드 층도 별도 의존 종류로 잡는다`() {
        rules
            .domainMayOnlyDependOnAllowedPackages(fixtureRoot)
            .mustReport("ClassLiteralLeak", "HttpURLConnection")
    }

    /**
     * **사각의 양성 고정.** 알려진 제한 7 — 컴파일 시 인라인되는 상수는 바이트코드에 타입
     * 참조를 남기지 않아 이 규칙이 못 본다(위 테스트가 보이듯 class literal 은 이 사각이
     * 아니라 뺐다). 그 주장을 evidence 산문이 아니라 이 단언이 고정한다: 두 fixture 이름이
     * 위반 상세 어디에도 없어야 한다. 이 사각을 덮는 것은 `domainSourceReferenceGate`(소스 층)다.
     */
    @Test
    fun `인라인 상수는 바이트코드 층이 보고하지 않는다`() {
        val details =
            rules
                .domainMayOnlyDependOnAllowedPackages(fixtureRoot)
                .flatMap { rule ->
                    rule
                        .allowEmptyShould(true)
                        .evaluate(violating)
                        .failureReport.details
                }
        listOf(
            "InlinedConstantLeak",
            "FullyQualifiedReferenceLeak",
            "ShadowedRootLeak",
            "TrailingShadowLeak",
            "SelfInitShadowLeak",
        ).forEach { fixture ->
            details.filter { it.contains(fixture) }.shouldBeEmpty()
        }
    }

    /**
     * **사각의 양성 고정 — raw `Double` public API.** 사각의 이유는 fixture 형태마다 다르다
     * (`javap` 로 확인) — `rate(): Double` 처럼 수식 없는 반환은 JVM primitive `D` 라 클래스
     * 참조가 아예 안 남는다. `ratio: Double?`·`weights(List<Double>)` 는 boxing·제네릭 소거로
     * `java.lang.Double`/`Number` 참조가 **남지만**, 그 좌표는 `class.allowed.api` 가 이미 여는
     * T-C 클래스라 이 규칙이 위반으로 세지 않는다 — 「참조가 없어서」와 「참조는 있어도 허용
     * 목록 안이라서」 둘 다 같은 결론(미보고)에 이른다. 이 사각을 덮는 것은
     * `domainApiTypeGate`(타입 표면 층 — 소스의 이름 자체를 본다)다. 소스 참조 층(13차)이 같은
     * fixture 를 못 보는 것은 `build-logic` 자신의 테스트가 든다(app 에서 그 내부 API 를 부를
     * 수 없다).
     */
    @Test
    fun `raw Double public API 는 바이트코드 층이 보고하지 않는다`() {
        val details =
            rules
                .domainMayOnlyDependOnAllowedPackages(fixtureRoot)
                .flatMap { rule ->
                    rule
                        .allowEmptyShould(true)
                        .evaluate(violating)
                        .failureReport.details
                }
        listOf("RawDoubleApi", "AliasedDoubleApi", "TypeAliasDoubleApi").forEach { fixture ->
            details.filter { it.contains(fixture) }.shouldBeEmpty()
        }
    }

    @Test
    fun `업무 모듈 사이의 직접 참조를 잡는다`() {
        rules.businessDomainModulesMustNotReferenceEachOther(fixtureRoot) mustReport "CycleLeft"
    }

    @Test
    fun `역방향 의존을 잡는다`() {
        rules.dependencyDirectionIsOneWay(fixtureRoot) mustReport "UpwardDependency"
    }

    @Test
    fun `패키지 순환을 잡는다`() {
        rules.packagesMustBeFreeOfCycles(fixtureRoot) mustReport "CycleRight"
    }

    @Test
    fun `기술 계층 이름의 패키지를 잡는다`() {
        rules.packageNamesMustNotBeTechnicalLayers(fixtureRoot) mustReport "TechnicalLayerName"
    }

    /**
     * D-6A3-9 — [RogueAssembleKernelCaller]는 허용 목록(`NoticeWatchSubjectPortKt`) 밖에서
     * `assembleKeywordScopeText`를 직접 부른다. 이 규칙은 root 치환이 아니라 절대 FQN
     * 허용 목록이라 `production` 대신 이미 [fixtureRoot] 아래인 이 fixture 를 그대로 쓴다.
     */
    @Test
    fun `assemble 커널을 허용 목록 밖에서 부르면 잡는다`() {
        rules.assembleCallersMustBeAllowedSet(policy.allowedAssembleCallers) mustReport "RogueAssembleKernelCaller"
    }

    /**
     * D-6A3-17(a)① — [RogueNotificationPortImplementor]는 `bidvector.archfixture.violating.app`
     * 안에서 `NotificationRequestPort`를 스스로 구현한다(app 이 새 구현을
     * 숨겨 심는 우회). fixture 루트를 `appRoot`에 그대로 넣어 production 을 지키는 같은
     * 규칙 값이 실제로 잡는지 확인한다.
     */
    @Test
    fun `app 이 NotificationRequestPort 를 스스로 구현하면 잡는다`() {
        rules
            .notificationPortMustBeStructurallyClosed(
                appRoot = "$fixtureRoot.app",
                portTypeName = policy.notificationPortType,
                allowedImpls = policy.notificationPortAllowedImpls.toSet(),
                forbiddenOutboxTypes = policy.outboxForbiddenTypes.toSet(),
            ).mustReport("RogueNotificationPortImplementor", "NotificationRequestPort")
    }

    /**
     * D-6A3-17(a)② — [RogueOutboxNotificationReferencer]는 허용 목록 밖의 `NotificationRequestPort`
     * 구현체(`OutboxNotificationRequestPort`, 실 production 클래스)를 참조한다.
     */
    @Test
    fun `app 이 허용 목록 밖의 NotificationRequestPort 구현체를 참조하면 잡는다`() {
        rules
            .notificationPortMustBeStructurallyClosed(
                appRoot = "$fixtureRoot.app",
                portTypeName = policy.notificationPortType,
                allowedImpls = policy.notificationPortAllowedImpls.toSet(),
                forbiddenOutboxTypes = policy.outboxForbiddenTypes.toSet(),
            ).mustReport("RogueOutboxNotificationReferencer", "OutboxNotificationRequestPort")
    }

    /**
     * D-6A3-17(a)③ — [RogueOutboxPortReferencer]는 포트를 거치지 않고 outbox 쓰기 타입
     * (`OutboxPort`)을 직접 참조한다.
     */
    @Test
    fun `app 이 outbox 쓰기 타입을 직접 참조하면 잡는다`() {
        rules
            .notificationPortMustBeStructurallyClosed(
                appRoot = "$fixtureRoot.app",
                portTypeName = policy.notificationPortType,
                allowedImpls = policy.notificationPortAllowedImpls.toSet(),
                forbiddenOutboxTypes = policy.outboxForbiddenTypes.toSet(),
            ).mustReport("RogueOutboxPortReferencer", "OutboxPort")
    }

    /**
     * D-6A3-17(b) — [RogueMlGatewayReferencer]는 허용 목록 밖의 `adapters.ml` 타입
     * (`GrpcBidPredictionGateway`)을 참조한다(루트 패키지에 실 gateway 를
     * 끌어오는 우회).
     */
    @Test
    fun `app 이 허용 목록 밖의 adapters ml 타입을 참조하면 잡는다`() {
        rules
            .appMustOnlyReferenceMlTypes(
                appRoot = "$fixtureRoot.app",
                mlPackage = policy.mlPackage,
                allowedTypes = policy.mlAllowedTypes.toSet(),
            ).mustReport("RogueMlGatewayReferencer", "GrpcBidPredictionGateway")
    }

    /**
     * M16/16C ⓘ — 쌍 축은 **참조자마다** 열린다. 다른 클래스에 허용된 쌍이 있어도 이
     * fixture 는 여전히 잡힐다 — 그것이 「한 집합으로 넓히지 않는다」(D-16C-3)는 문면의
     * 실제 내용이다. 쌍이 전지 허용으로 샘는 구현(쌍의 오른짝만 보고 참조자를 무시)이면
     * 이 단언이 초록이 된다.
     */
    @Test
    fun `쌍 허용은 그 참조자에게만 열린다`() {
        val pairForSomeoneElse =
            setOf("${policy.packageRoot}.app.wiring.SomeOtherWiring" to "${policy.mlPackage}.GrpcBidPredictionGateway")

        rules
            .appMustOnlyReferenceMlTypes(
                appRoot = "$fixtureRoot.app",
                mlPackage = policy.mlPackage,
                allowedTypes = policy.mlAllowedTypes.toSet(),
                allowedPairs = pairForSomeoneElse,
            ).mustReport("RogueMlGatewayReferencer", "GrpcBidPredictionGateway")
    }

    /**
     * M16/16C 계약 갱신 ① ⓙ — **두 열 비교**다. [bidvector.archfixture.violating.app.
     * RogueWorkflowAnalysisWirer]는 실 ML 분석(`OpportunityAnalysis`)을 쥐면서 `adapters.ml` 의
     * 이름은 하나도 적지 않는다.
     *
     * 왼쪽 열(패키지 축)이 **0 건**임을 먼저 재고, 오른쪽 열(구현 가능성 축)이 비어 있지 않음을 잰다.
     * 왼쪽을 재지 않으면 「새 규칙이 잡는다」가 「앞 규칙도 이미 잡았다」와 구별되지 않아, 새 규칙이
     * 실제로 **더** 닫는지를 이 단언이 말하지 못한다.
     */
    @Test
    fun `adapters ml 이름을 적지 않는 MlAnalysisPort 구현 배선은 패키지 축이 못 잡고 구현 축이 잡는다`() {
        val byPackageAxis =
            rules
                .appMustOnlyReferenceMlTypes(
                    appRoot = "$fixtureRoot.app",
                    mlPackage = policy.mlPackage,
                    allowedTypes = policy.mlAllowedTypes.toSet(),
                ).details()
                .filter { it.contains("RogueWorkflowAnalysisWirer") }

        byPackageAxis.shouldBeEmpty()

        rules
            .appMlPortMustBeStructurallyClosed(
                appRoot = "$fixtureRoot.app",
                portTypeName = policy.mlPortType,
                allowedImpls = policy.mlPortAllowedImpls.toSet(),
            ).mustReport("RogueWorkflowAnalysisWirer", "OpportunityAnalysis")
    }

    /**
     * D-6A3-25(N6) — [bidvector.archfixture.violating.app.http.
     * RogueConcreteAdapterCaller]는 구체 구현 타입을 직접 호출해 포트 메서드에 닿는다.
     * 호출 지점의 owner 가 인터페이스가 아니라 구체 클래스라 이름 등식으로는 못 잡는 형태다.
     */
    @Test
    fun `구체 어댑터를 경유한 포트 호출도 잡는다`() {
        rules
            .appPortCallsMustBeAllowedPairs(
                appRoot = "$fixtureRoot.app",
                ports = policy.portCallPorts.toSet(),
                allowedPairs = policy.portCallAllowedPairs.toSet(),
            ).mustReport("RogueConcreteAdapterCaller", "CandidateSourcePort")
    }

    /**
     * D-6A3-25(N5) — [bidvector.archfixture.violating.app.wiring.
     * RogueWiringPortCaller]는 `app.wiring` 에 놓인 헬퍼가 포트 인터페이스를 직접 호출한다.
     * 규칙은 `app.http` 패키지만이 아니라 app production 전체를 본다.
     */
    @Test
    fun `app wiring 헬퍼의 직접 호출도 잡는다`() {
        rules
            .appPortCallsMustBeAllowedPairs(
                appRoot = "$fixtureRoot.app",
                ports = policy.portCallPorts.toSet(),
                allowedPairs = policy.portCallAllowedPairs.toSet(),
            ).mustReport("RogueWiringPortCaller", "CandidateSourcePort")
    }

    /**
     * **이름만 보지 않는다.** 위반 상세에 fixture 이름이 있기만 하면 통과하게 두면, 그 클래스가
     * **다른 이유로** 잡혀도 단언이 초록이 된다 — 실제로 컴파일러 삽입 `@NotNull` 이 그 masking 을
     * 만들어, 금지를 정책에서 걷어도 음성 단언이 죽지 않았다. 그래서 **어느 대상 때문에** 잡혔는지를
     * 함께 확인한다.
     */
    private fun List<ArchRule>.mustReport(
        mentioned: String,
        forbiddenTarget: String,
    ) {
        details()
            .filter { it.contains(mentioned) && it.contains(forbiddenTarget) }
            .shouldNotBeEmpty()
    }

    /** 규칙 묶음이 fixture 루트에서 낸 위반 상세 전수 — 「잡혔다」와 「0 건이다」를 같은 자리에서 잰다. */
    private fun List<ArchRule>.details(): List<String> =
        flatMap { rule ->
            rule
                .allowEmptyShould(true)
                .evaluate(violating)
                .failureReport.details
        }

    private infix fun List<ArchRule>.mustReport(mentioned: String) = mustReport(mentioned, "")
}
