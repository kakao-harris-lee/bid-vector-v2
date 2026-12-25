package bidvector.app.architecture

import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.ArchRule
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * D-6A2b-8 — `OPEN-6A3-APP-HTTP-DEPENDENCY-ALLOWLIST` 폐쇄 판정. 양성(production 이
 * 규칙을 지킨다)과 음성(심은 위반을 그 사유로 잡는다)을 한 자리에서 잰다 — 규칙 값은
 * 같고 평가 루트만 바뀐다.
 *
 * D-6A2b-10 의 재측정(자격증명 참조 집합)도 여기 둔다 — 같은 「집합 등식」 축이고, 새
 * 쓰기 표면이 그 집합을 넓혔는지가 이 slice 의 물음이다.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AppHttpDependencyGateTest {
    private val policy = ArchitecturePolicy.load()
    private val rules = AppHttpDependencyRules(policy)
    private val collectionRules = CollectionArchitectureRules(policy.depth(DepthAxis.REFLECTION))
    private val production: JavaClasses =
        ClassFileImporter()
            .withImportOption(ImportOption.DoNotIncludeTests())
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TEST_FIXTURES)
            .importPackages(policy.packageRoot)
    private val fixtureRoot = "${policy.packageRoot}.archfixture.violating"
    private val violating: JavaClasses =
        ClassFileImporter().importPackages(fixtureRoot, "${policy.packageRoot}.adapters.archfixture")

    private val appRoot = "${policy.packageRoot}.app"

    private fun capabilityPorts(): Set<String> = rules.capabilityPorts(production)

    private fun useCaseAssemblyTypes(): Set<String> = rules.useCaseAssemblyTypes(production, capabilityPorts())

    @Test
    fun `use case 생성자에서 도출한 포트 집합이 계약과 같다 — 집합 등식`() {
        rules.derivedUseCasePorts(production) shouldBe policy.appHttpUseCasePorts.toSet()
    }

    /**
     * 분류는 손이 아니라 구조 술어가 한다 — 주변 포트는 「무인자 메서드로 `java.time` 값만
     * 내는 것」이고 오늘은 `Clock` 하나다. 새 포트가 이 술어를 만족하지 못하면 자동으로
     * 능력 쪽(닫히는 방향)에 떨어진다.
     */
    @Test
    fun `주변 포트는 시각 포트 하나이고 나머지는 전부 능력 포트다`() {
        rules.ambientPorts(production) shouldBe setOf("bidvector.workflow.strategy.Clock")
        capabilityPorts() shouldBe policy.appHttpUseCasePorts.toSet() - "bidvector.workflow.strategy.Clock"
    }

    /**
     * 규칙 다섯을 **한 번에** 평가한다 — `forEach { check }` 로 돌면 첫 규칙이
     * RED 일 때 뒤 규칙의 위반이 가려져, 한 변이가 몇 개의 잠금을 지났는지 알 수 없다.
     */
    @Test
    fun `production 의 app 층들이 각자의 허용 목록 밖을 참조하지 않는다`() {
        val violations = productionDetails()

        withClue(violations.joinToString("\n")) { violations shouldBe emptyList() }
    }

    /**
     * D-6A2b-32 — 세 층이 **서로 겹치지 않고**, 합이 면제 전체이며, `app.http` 가 어느 층에도
     * 없다. 한 클래스가 두 층에 들면 어느 규칙이 서는지가 목록의 순서에 달리게 된다.
     */
    @Test
    fun `면제는 세 층으로 갈리고 서로 겹치지 않는다`() {
        val tier1 = policy.appAssemblyTier1Classes
        val tier2 = policy.appAssemblyTier2Classes
        val tier3 = policy.appAssemblyTier3Classes

        (tier1 + tier2 + tier3).size shouldBe (tier1 + tier2 + tier3).toSet().size
        policy.appAssemblyExemptClasses.toSet() shouldBe (tier1 + tier2 + tier3).toSet()
        (tier1 + tier2 + tier3).filter { it.startsWith(policy.appHttpPackage + ".") } shouldBe emptyList()
        // ② 층은 컨트롤러가 받는 것이다 — HTTP 층의 허용 클래스 목록에 실제로 들어 있어야 한다.
        tier2.filter { it !in policy.appHttpAllowedClasses } shouldBe emptyList()
    }

    /**
     * D-6A2b-26 — 대상은 **`bidvector.app` 전체**이고 면제는 계약 파일의 **정확한 이름**뿐이다
     * (대상을 「핸들러 종류」로 열거하면 그 목록 밖의 진입점이 SQL 을 실행할 수 있다). 게이트가
     * 보고 있는 집합을 직접 단언한다: app 의 모든 최상위
     * 클래스에서 면제 목록을 뺀 것과 **같다**. 대상이 조용히 줄면 이 단언이 먼저 붉어진다.
     */
    @Test
    fun `게이트가 보는 대상 집합은 app 전체에서 면제 목록을 뺀 것과 같다`() {
        val exempt = policy.appAssemblyExemptClasses.toSet()
        val allTopLevel = rules.appTopLevelClasses(production, appRoot)

        // 「대상 == 전체 − 면제」는 구현이 그대로 하는 일이라 항진식이다(M-r3-2) — 빼고, 실제로
        // 일하는 둘만 남긴다. ① 면제가 **실재하는** 클래스만 가리키는가(낡은 이름이 남아 조용히
        // 넓어지지 않게) ② 면제의 크기가 고정인가(새 이름이 눈에 띄지 않게 늘지 않게).
        exempt - allTopLevel shouldBe emptySet()
        exempt.size shouldBe EXPECTED_EXEMPT_COUNT
        // `app.http` 는 어느 면제 갈래에도 없다 — 면제는 「어댑터를 쥐어도 되는 자리」다.
        exempt.filter { it.startsWith(policy.appHttpPackage + ".") } shouldBe emptyList()
    }

    /** 면제가 없는 루트에서는 모든 클래스가 제한 층이다 — 위반 fixture 로 실측한다. */
    @Test
    fun `면제가 없는 루트에서는 핸들러도 조립도 전부 제한 층이다`() {
        rules.targets(violating, fixtureRoot + ".app", emptyLayers()).any {
            it.contains("RogueAdminBumpController")
        } shouldBe true
        policy.appHttpPackage shouldBe "$appRoot.http"
    }

    /** M-r3-3 — ② 층 규칙의 **영구 음성 대조**. 층 배정만 바꾸고 규칙 값은 production 과 같다. */
    @Test
    fun `요청 스코프 층이 JDBC 를 쥐면 잡는다`() {
        tierFixtureRules() mustReport ("RogueTier2JdbcHolder" to "JdbcClient")
    }

    /** M-r3-3 — ③ 층 규칙의 영구 음성 대조. */
    @Test
    fun `제한 층이 수집 레인을 참조하면 잡는다`() {
        tierFixtureRules() mustReport ("RogueCollectionReferencer" to "RogueCollectionLane")
    }

    @Test
    fun `HTTP 층이 저장 포트를 쥐면 잡는다`() {
        fixtureRules() mustReport ("RogueHttpPortHolder" to "StrategyRepository")
    }

    @Test
    fun `HTTP 층이 어댑터 구현을 참조하면 잡는다`() {
        fixtureRules() mustReport ("RogueHttpAdapterUser" to "SystemClock")
    }

    @Test
    fun `HTTP 층의 원시 SQL 을 잡는다`() {
        fixtureRules() mustReport ("RogueHttpSqlUser" to "java.sql")
    }

    /** MU1 재현 — HTTP 층이 자동 구성 JDBC 클라이언트를 쥐는 형태. */
    @Test
    fun `HTTP 층의 JDBC 클라이언트 지름길을 잡는다 — MU1`() {
        fixtureRules() mustReport ("RogueHttpJdbcShortcut" to "JdbcClient")
    }

    /** MU2b 재현 — HTTP 층 **밖** 패키지의 진짜 컨트롤러. */
    @Test
    fun `다른 패키지의 컨트롤러가 JDBC 로 전략을 바꾸면 잡는다 — MU2b`() {
        fixtureRules() mustReport ("RogueAdminBumpController" to "JdbcClient")
    }

    /**
     * MU2 재현(계약 ④ 의 형태) — 경계 빈을 쥔 헬퍼 자체는 경계 밖이지만,
     * **컨트롤러가 그것을 참조하는 순간** 허용 목록 밖이라 걸린다.
     */
    @Test
    fun `컨트롤러가 경계 빈을 쥔 헬퍼를 참조하면 잡는다 — MU2`() {
        fixtureRules() mustReport ("RogueAdminBoundaryController" to "RogueAdminSqlHelper")
    }

    /**
     * 예외 통로의 **양성 대조** — 오류 매핑표가 참조하는 어댑터 예외 타입은 **타입 축**에서
     * 보고되지 않는다. 이 단언이 없으면 「어댑터는 전부 금지」로 좁혀도 음성 test 가 초록이라,
     * 매핑표가 설 자리가 사라진 것을 아무도 모른다.
     *
     * 멤버 축은 별개다 — 같은 타입이라도 **자기 멤버**를 부르면 보고된다(D-6A2b-37, 음성
     * fixture 가 그 자리를 잡는다). 그래서 타입 축의 두 규칙만 본다.
     */
    @Test
    fun `어댑터 예외 타입 참조는 타입 축에서 보고되지 않는다 — 정확 목록 통로`() {
        val typeAxis = listOf(AppRuleId.RESTRICTED_ALLOWLIST, AppRuleId.TIER2_ALLOWLIST)
        val fixtures = fixtureRules()
        val production = rules.rules(appRoot, capabilityPorts(), useCaseAssemblyTypes())
        val details =
            typeAxis.flatMap { fixtures.getValue(it).detailsOn(violating) } +
                typeAxis.flatMap { production.getValue(it).detailsOn(this.production) }

        details.filter { it.contains("InvalidStoredStrategyException") } shouldBe emptyList()
        details.filter { it.contains("CandidateCapExceededException") } shouldBe emptyList()
    }

    /**
     * D-6A2b-10 — 이 slice 가 새 표면을 열었지만 원문 자격증명을 참조하는 클래스 집합은
     * 그대로다(완전 폐쇄는 6E 로 넘긴다 — 원문은 어딘가에 `String` 으로 존재해야 한다).
     */
    @Test
    fun `운영자 자격증명 타입을 참조하는 production 클래스 집합은 그대로다 — 집합 등식`() {
        collectionRules.observedReferencers(
            production,
            listOf("${policy.packageRoot}.app"),
            policy.operatorCredentialTypes.toSet(),
            policy.depth(DepthAxis.OPERATOR_CREDENTIAL),
        ) shouldBe policy.operatorCredentialReferencers.toSet()
    }

    /**
     * M7/7D — **제시된 비밀 문구 타입을 참조하는 production 클래스 집합**이 등재된 집합과 같다.
     *
     * 자격증명 축과 **키를 나눈** 이유: 합치면 한쪽 사유로 등재된 이름이 다른 쪽 타입도 함께
     * 열어 준다. 뿌리가 셋인 이유: 그 값은 use case(workflow)·해시 어댑터(adapters)·HTTP 와
     * 명령(app) 셋을 지나고, 한 뿌리만 보면 나머지 둘에 새 보유자가 생겨도 조용하다.
     *
     * 이 집합은 `hashInput()` 호출자의 **상한**이다(참조 ⊇ 호출) — 원문을 꺼낼 수 있는 자리가
     * 늘면 목록을 늘리지 않고는 초록이 되지 않는다.
     */
    @Test
    fun `비밀 문구 타입을 참조하는 production 클래스 집합은 등재된 집합과 같다 — 집합 등식`() {
        collectionRules.observedReferencers(
            production,
            listOf(
                "${policy.packageRoot}.app",
                "${policy.packageRoot}.workflow",
                "${policy.packageRoot}.adapters",
            ),
            policy.passphraseTypes.toSet(),
            policy.depth(DepthAxis.PASSPHRASE),
        ) shouldBe policy.passphraseReferencers.toSet()
    }

    /**
     * D-6A2b-50 — ② 층 workflow 허용 목록의 두 성질.
     *
     * ① **능력 포트를 담지 않는다.** 계약 문면이 요구한 「구조 분류로 도출」이 이 단언이다 —
     * 다음 편집이 `EventSink` 를 목록에 넣는 순간 RED 다. 술어 쪽에도 같은 갈래가 서 있어
     * (`tier2Allows` 첫 갈래) 목록이 유일한 방벽이 아니다.
     * ② **오늘 실제 참조와 등식이다.** 죽은 항목이 남으면 「받아도 된다」가 사실이 아닌 채 남는다.
     */
    @Test
    fun `② 층 workflow 목록은 능력 포트를 담지 않고 오늘의 참조와 같다 — 집합 등식`() {
        val allowed = policy.appTier2AllowedWorkflowTypes.toSet()

        (allowed intersect capabilityPorts()) shouldBe emptySet()
        rules.observedTier2WorkflowTypes(production, appRoot) shouldBe allowed
    }

    /**
     * D-6A2b-49 — 주입 목록은 **오늘 실제 주입 타입과 등식**이다(죽은 항목 금지). 목록이 관측보다
     * 넓으면 「받아도 된다」가 사실이 아닌 채로 남고, 좁으면 게이트가 붉다.
     */
    @Test
    fun `주입 허용 목록이 오늘의 주입 표면과 같다 — 집합 등식`() {
        val exempted = policy.appInjectionCarrierExemptions.map { it.substringAfterLast('|') }.toSet()

        observedInjectionTypes() shouldBe policy.appInjectionAllowedTypes.toSet() + exempted
    }

    /**
     * D-6A2b-49 — **범용 능력 운반 타입은 목록에 오를 수 없다.** 무엇이든 담는 그릇이라 「이 타입을
     * 받아도 된다」가 아무것도 제한하지 않는다(범용 운반 타입으로 SQL 을 실행할 수 있다).
     * 예외는 계약 파일의 (클래스, 타입) 쌍뿐이고, 그 쌍도 **오늘 실재하는 주입점**이어야 한다.
     */
    @Test
    fun `목록과 예외가 범용 운반 타입을 담지 않는다 — 목록 검증`() {
        val carrierNames = observedCarrierInjections().map { it.substringAfterLast('|') }.toSet()

        (carrierNames intersect policy.appInjectionAllowedTypes.toSet()) shouldBe emptySet()
        policy.appInjectionCarrierExemptions.toSet() shouldBe observedCarrierInjections()
    }

    /** 오늘 대상 층이 실제로 받는 타입 전수(자기 자신 제외 — 규칙과 같은 모양). */
    private fun observedInjectionTypes(): Set<String> =
        rules
            .injectionTargets(production, appRoot)
            .flatMap { item ->
                rules
                    .injectionTypes(item)
                    .filterNot { it.outermostClassName() == item.outermostClassName() }
                    // 주입 **타입**은 접지 않는다(cr r1 G-4) — 보유자 쪽만 접는다.
                    .map { it.name }
            }.toSet()

    /** 그 가운데 운반 타입인 것 — (클래스, 타입) 쌍으로 낸다. */
    private fun observedCarrierInjections(): Set<String> =
        rules
            .injectionTargets(production, appRoot)
            .flatMap { item ->
                rules
                    .injectionTypes(item)
                    .filter { rules.isCapabilityCarrier(it) }
                    .map { "${item.outermostClassName()}|${it.name}" }
            }.toSet()

    /**
     * D-6A2b-45 — 규칙마다 **영구 음성 fixture** 가 하나씩 있고, **그 규칙이** 그것을 보고한다.
     *
     * 규칙 넷을 항상 공집합이 되게 바꿔도 RED 는 한 건뿐이다. production 이
     * 오늘 그 규칙들을 어기지 않으니 **항진식이 되어도 조용하다**. 합쳐서 보면 다른 규칙의 위반이
     * 그 자리를 메우므로, 판정은 **규칙별로** 한다 — 어느 규칙 하나를 공집합으로 바꾸면 그 규칙의
     * 줄이 RED 다. 층 배정은 규칙마다 다르므로 규칙 값은 그대로 두고 배정만 얹는다.
     */
    @Test
    fun `규칙마다 자기 음성 fixture 를 보고한다 — 규칙별 비공허성`() {
        val expected =
            mapOf(
                AppRuleId.RESTRICTED_ALLOWLIST to listOf("RogueAdminSqlHelper", "RogueUnlistedExceptionUser"),
                AppRuleId.INJECTION_SURFACE to listOf("RogueInjectedClosure"),
                AppRuleId.TIER2_ALLOWLIST to listOf("RogueTier2JdbcHolder"),
                AppRuleId.COLLECTION_REFERENCE to listOf("RogueCollectionReferencer"),
                AppRuleId.ADAPTER_MEMBER_CALL to listOf("RogueAdapterMemberCaller", "RogueExceptionOwnMember"),
                AppRuleId.TIER2_CAPABILITY to listOf("RogueTier2CapabilityHolder"),
                AppRuleId.USE_CASE_CONSTRUCTION to listOf("RogueUseCaseAssembler"),
                AppRuleId.TIER1_HTTP_API to listOf("RogueTier1HttpExtension"),
            )
        val byRule = tierFixtureRules()

        // 규칙이 늘면 fixture 도 함께 늘어야 한다 — 새 규칙이 음성 대조 없이 서지 못한다.
        byRule.keys shouldBe AppRuleId.entries.toSet()
        expected.keys shouldBe AppRuleId.entries.toSet()

        val missing =
            expected.flatMap { (id, markers) ->
                val details = byRule.getValue(id).detailsOn(violating)
                markers.filter { marker -> details.none { it.contains(marker) } }.map { "$id: $it" }
            }
        missing shouldBe emptyList()
    }

    private fun fixtureRules(): Map<AppRuleId, ArchRule> =
        rules.rules(fixtureRoot + ".app", capabilityPorts(), useCaseAssemblyTypes(), emptyLayers())

    /**
     * fixture 루트의 층 배정 — 같은 규칙 값에 배정만 얹는다. 규칙마다 영구 음성 fixture 를
     * 하나씩 두려면 그 fixture 가 서는 층도 함께 정해야 한다(D-6A2b-45).
     */
    private fun tierFixtureRules(): Map<AppRuleId, ArchRule> =
        rules.rules(
            fixtureRoot + ".app",
            capabilityPorts(),
            useCaseAssemblyTypes(),
            LayerAssignment(
                bootstrap = setOf("$fixtureRoot.app.rules.RogueTier1HttpExtension"),
                requestScoped =
                    setOf(
                        "$fixtureRoot.app.tiers.RogueTier2JdbcHolder",
                        "$fixtureRoot.app.rules.RogueTier2CapabilityHolder",
                    ),
                collection = setOf("$fixtureRoot.app.tiers.RogueCollectionLane"),
            ),
        )

    private fun emptyLayers(): LayerAssignment = LayerAssignment(emptySet(), emptySet(), emptySet())

    private fun fixtureDetails(): List<String> = fixtureRules().values.flatMap { it.detailsOn(violating) }

    private fun productionDetails(): List<String> =
        rules
            .rules(appRoot, capabilityPorts(), useCaseAssemblyTypes())
            .values
            .flatMap { it.detailsOn(production) }

    private fun ArchRule.detailsOn(classes: JavaClasses): List<String> =
        allowEmptyShould(true)
            .evaluate(classes)
            .failureReport.details

    /** 이름만 보지 않는다 — **어느 대상 때문에** 잡혔는지까지 확인한다(기존 음성 test 관례). */
    private infix fun Map<AppRuleId, ArchRule>.mustReport(expected: Pair<String, String>) {
        val details = values.flatMap { it.detailsOn(violating) }
        details.filter { it.contains(expected.first) && it.contains(expected.second) }.shouldNotBeEmpty()
    }
}

/**
 * 면제 목록의 크기 — 새 이름이 눈에 띄지 않게 늘지 않도록 못박는다(M-r3-2). 늘려야 하면 이
 * 숫자를 함께 고치게 되고, 그 커밋이 사유를 남긴다.
 *
 * **44 -> 46**(M6/6F-10 수정 라운드 2, cr R-2): relay 기동 거부 판정을 배선의 `require` 에서
 * **순수 함수**로 뽑아 정책표 변이로 직접 칠 수 있게 했다 — 그 자리에 공개 표면 둘이
 * 생겼다(`RelayBootDecision` 열거와 그 파일 facade).
 *
 * **46 -> 51**(M6/6B-3 P-3): 보존 러너 레인이 생겼다 — 배선 하나(`RetentionWiring`, ① 층)와
 * 러너 레인 넷(`RetentionRunner`·그 파일 facade·종료 코드 열거·로그 줄 facade, ③ 층).
 * 다섯 모두 **HTTP 로 닿지 않는 자리**다: 러너는 cron 이 프로세스로 돌리고, 컨트롤러·② 층이
 * 그 타입을 참조하면 의존 방향 규칙이 붉어진다.
 *
 * **51 -> 53**(M7/7C ①): 공고 검색 경로가 생겼다 — 배선 하나(`NoticeSearchWiring`, ① 층)와
 * 조회기 하나(`NoticeSearchQuery`, ② 층). 조회기는 컨트롤러가 받는 자리라 HTTP 층의 허용
 * 클래스 목록에도 함께 올랐고(그 등식은 「면제는 세 층으로 갈리고…」 test 가 잰다), 읽기
 * 포트는 여전히 제한 층이 직접 받을 수 없다(`app.http.denied-types`).
 *
 * **53 -> 62**(M7/7D): 브라우저 인증이 아홉을 더했다 — ① 층 넷(`BrowserAccessWiring` ·
 * `AccountCommandWiring` 과 그 설정 타입 둘: `AccountCommandProperties`·`AccessCookieProperties`),
 * ② 층 하나(`BrowserAccessExecutor` — 컨트롤러·필터가 받는 실행기이고 HTTP 층 허용 목록에도
 * 있다), ③ 층 넷(계정 명령 레인: 러너·로그 출구·종료 자리·모드 열거). 명령 레인은 HTTP 로
 * 닿지 않는다 — 컨트롤러·② 층이 그 타입을 참조하면 의존 방향 규칙이 붉어지고, 쓰기는 소유자
 * 연결로만 선다.
 *
 * **main 통합(7C ① + 7D)**: 두 레인이 같은 상수를 각자 51 에서 올렸다(7C ① 은 둘, 7D 는 아홉).
 * 합집합은 **62** 였다 — 어느 쪽 면제도 지우지 않는다. 이 수는 관측과 등식이라, 틀리면 그 test 가
 * 먼저 붉어진다(수를 합으로 「계산」한 것이 아니라 합집합을 **선언**하고 등식이 검산한다).
 *
 * **M7/7C⑤-a — 둘 더해**(병합 뒤 70, 아래 합집합 문단). 개찰 결과 **조회** 경로가 더하는 면제는 둘이다: 배선(① 층 —
 * 어댑터를 생성자에 꽂는 자리)과 조회기(② 층 — 제한 층이 포트 대신 받는 자리). 조회는 쓰기가
 * 없어 ③ 층(러너 레인)에는 더하지 않는다.
 *
 * **M7/7C⑤-0 — 셋 더해 65.** 승격 레인에서 면제가 필요한 자리는 셋이다: 배선(① 층 — canonical
 * 저장소·원문 읽기 어댑터·실행 상태 디렉터리를 조립한다) · 러너와 그 **줄 함수 파일**(③ 층 —
 * 러너는 실행 상태를, 줄 함수는 use case 의 보고 타입을 참조한다). 설정 타입은 **넣지 않았다** —
 * 어댑터도 workflow 타입도 쥐지 않으므로 제한 층에 남는 쪽이 옳다. 면제를 필요 이상 넓히면 이
 * 게이트가 그만큼 약해지므로, 셋 가운데 둘은 처음에 빼 두었다가 **게이트가 가리킨 뒤** 넣었다.
 *
 * **M7/7B — 하나 더해**(입찰 건 조립 `app.wiring.BidCaseWiring`, 다른 `@Configuration` 배선과 같은 tier1 — 합집합이고 어느 쪽 근거도
 * 지우지 않는다). 이 상수를 올리는 것이 곧 「새 면제를 눈에 띄게 한다」는 이 단언의 목적이다 — 조립이 하나 늘면 **반드시** 이 줄을
 * 고쳐야 초록이 된다.
 *
 * **M7/7C①b — 둘 더해**(7C⑤-0 의 65 위에 얹는다): 제안 목록이 둘을 더했다 — ① 층 하나
 * (`SuggestionWiring`, 기존 빈을 받아 use case 를 조립한다 — 새 어댑터 0), ② 층 하나(`SuggestionQuery` — 컨트롤러가
 * 받는 조회기이고 HTTP 층 허용 목록에도 있다). `NoticeSearchWiring`·`NoticeSearchQuery` 짝과 같은 형태다.
 *
 * ## 수를 병합에서 옮기지 않는다 — 항목 이름으로 다시 센다
 *
 * 같은 라운드에서 여러 레인이 이 상수를 동시에 올린다. 숫자를 따라가면 **두 방향 모두로 틀린다**:
 * 양쪽이 **같은 수**를 들고 오면 git 이 충돌 없이 접어 면제 몇이 조용히 사라지고(7C② 병합에서
 * 실제로 일어났다), 양쪽이 **다른 수**면 어느 쪽을 고르든 한쪽의 증가분이 사라진다. 그래서 병합
 * 해소는 늘 **병합된 세 tier 목록의 항목 이름 합집합을 기계로 세는 것**이고, 아래 등식이 그 수를
 * 관측과 다시 대조해 검산한다(틀리면 이 test 가 먼저 붉어진다).
 *
 * 같은 이유로 이 수는 **직접 세어 본 적 없는 값으로 고치지 않는다**. 과거 두 번 틀렸고 둘 다
 * 「숫자를 맞추려 한」 결과였다 — 한 번은 계수만 올리고 면제 **목록**에 항목을 넣지 않았고, 한 번은
 * 조회기 층을 세지 않았다. 옳은 절차는 base 와 목록을 diff 해 **이 slice 가 더한 항목 이름을
 * 세는 것**이다. 수를 손으로 올리는 일 자체가 이 래칫의 목적이다 — 면제가 눈에 띄지 않게 늘지 않게 한다.
 *
 * ## 면제의 근거 — 레인별로 무엇을 왜 넣었나
 *
 * 판단 기준은 셋뿐이다. ① **요청 경로가 아닌 일회 러너**(cron 이 프로세스를 띄워 한 번 돌고 끝낸다)
 * ② **어댑터를 쥐어 꽂는 `@Configuration` 조립** ③ 그 조립·기동 판정이 받는 **설정·값 타입**.
 *
 * - `NoticeSearchWiring`·`NoticeSearchQuery` 짝이 원형이다 — 배선 하나 + 컨트롤러가 받는 조회기 하나.
 *   7C①b(`SuggestionWiring`·`SuggestionQuery`) · 7C③(`NotificationInboxWiring`·`NotificationInboxQuery`) ·
 *   7C⑤-a(개찰 조회 둘)가 같은 형태다.
 * - 7C② 는 조립 층 ② 에 요청 스코프 팩토리·run 둘(dry-run 짝의 등재를 미러링).
 * - 7C④-2b 는 `ProfileWiring` 하나(V22 저장소·V12 저장 어댑터를 세우는 tier1).
 * - 7C⑤-b 는 `MyBidResultWiring` 하나(기준 ② — `PersistenceWiring` 의 `DataSource` 와 전역 `Clock`
 *   으로 결과 조회 어댑터 셋을 세우는 tier1). 조회기를 ② 층에 올리지 않은 것이 위 원형과 다른 점이다 —
 *   컨트롤러가 use case 를 직접 받는다. **이 줄은 앞 판 KDoc 의 이력 문단에만 있어 재작성에서 함께
 *   사라졌다**(cr r10 L-1): 그 레인이 상수를 75 → 76 으로 올린 사실만 적혀 있었고 근거 줄이 없었다.
 * - 7C③-b 는 알림 훑기 일회 러너 갈래 넷 + 조립 `NotificationSweepWiring` 하나(기준 ①·②).
 * - M9/ops-migrations 는 `ReleaseWiring` 하나(기준 ②). **설정 타입 `ReleaseProperties` 는 넣지
 *   않았다** — 어댑터도 workflow 타입도 쥐지 않아 제한 층에서 그대로 초록이고, 면제를 필요 이상
 *   넓히면 이 게이트가 그만큼 약해진다(7C⑤-0 의 같은 판단).
 * - M9/STR12 는 여섯 — tier1 에 알림 채널 설정 셋(`NotificationChannelProperties` ·
 *   `TelegramChannelProperties` · 그 파일 facade), tier3 에 기동 판정의 값 타입 셋
 *   (`ChannelConfigPresence` · `ChannelConfigField` · `HttpClientLogProperty`). 기준 ③.
 * - M9/award-ingest 는 일곱 — tier3 에 다섯(`AwardCollectionProperties` ·
 *   `AwardCollectionPropertiesKt` · `AwardCollectionRunner` · `AwardCollectionRunnerKt` ·
 *   `KonepsAwardEndpointProperties`)과 tier1 조립에 둘(`AwardCollectionWiring` ·
 *   `AwardCollectionSources`). 기준 ①·②.
 *
 * - M16/16B 는 셋 — tier1 조립에 `SampleGaugeWiring`, tier3 에 `SampleGaugeRunner`(어댑터를 쥔다)와
 *   `SampleGateThresholdFile`(`java.nio.file`·snakeyaml 을 쓴다). **같은 slice 의 나머지는
 *   면제가 아니다** — `SampleGaugeProperties`·`SampleGaugeExitCode`·`SampleGaugeLinesKt` 는 제한 층
 *   허용 접두 안에서만 참조하고, 읽기 결과 둘(`SampleGateThresholdFile.Problem`·`.Outcome`)은
 *   **중첩 타입이라 최상위 소유자로 판정된다**(그 소유자가 위 면제의 셋째다 — 같은 slice 의
 *   `SampleGateThresholdFile` KDoc 이 그 규칙을 적는다). 면제가 아닌 셋이 보는 허용 접두는
 *   `bidvector.workflow.evaluation`·`kotlin`·`org.springframework.boot.context.properties` 다.
 *   면제를 필요 이상 넓히지 않는 것이 위 규율이다.
 *
 * - M17/17C 는 하나 — tier1 조립에 `DataFreshnessWiring`(어댑터 `JdbcCollectionCoverage` 를 쥔다).
 *   기준 ①. **같은 slice 의 나머지는 면제가 아니다** — 컨트롤러·응답 DTO 는 `app.http` 라 애초에
 *   면제 밖이고(위 ③ 의 「`app.http` 는 어느 갈래에도 없다」), 커널·port·정책은 `bidvector.app`
 *   밖이라 이 게이트의 모집단이 아니다.
 *
 * ## 지금의 수
 *
 * 병합(ops-migrations ← main `70406318`, 2026-11-08)에서 양쪽이 **88 과 94** 로 갈려 충돌했다.
 * 그때 세운 규율은 **숫자를 옮기지 않고 세 목록을 기계로 다시 센다**는 것이다 — 아래 수는 그렇게
 * 센 값이고, 세 층의 계수는 `app.assembly.tier{1-bootstrap,2-request-scoped,3-collection}-classes`
 * 가 가진다. 그 계수를 이 주석에 옮겨 적지 않는다(옮기면 두 자리가 갈리고, 갈린 쪽을 아무도
 * 안 센다 — M17/17D 에 101 과 「41 + 11 + 43 = 95」가 나란히 있었다).
 *
 * 17C(main) 와 17D 의 병합에서 양쪽이 **102 와 103** 으로 갈렸다. 어느 쪽도 옮기지 않고 병합된
 * 세 목록을 다시 세어 아래 수를 적었다(목록 안 중복 0 · 목록 사이 교차 중복 0 · 합 == 합집합).
 *
 * 그 뒤 17K 와의 병합은 **충돌조차 없이** 어긋났다(17D r4 실측): 공통 base 102 에 두 갈래가 **각각
 * 둘**을 더해 양쪽이 `104` 라는 **같은 수**였으니 이 줄에는 충돌이 날 자리가 없었고, 실제 집합만
 * 106 이 됐다. 이 게이트가 그 어긋남을 잡는다 — 수는 눈으로 더하지 않고 기계로 다시 센다.
 *
 * 17I ← 17D(main `86ec39ebf`, 2026-12-06)에서 또 갈렸다(**111 과 106**). 역시 고르지 않고 병합된
 * 목록을 기계로 다시 셌다 — **분해가 서는지까지** 봤다: 공통 base **104** + 17I 증분 **일곱** +
 * 17D 증분 **둘**(`BidWorksheetQuery` · `SingleNoticeQuery`)이고 교차 중복 0 · 지운 것 0 이다.
 * 그래서 아래 수는 그 합집합이다.
 *
 * 17I 의 일곱은 tier1 에 배선 둘(`RequirementCollectionWiring` · `LicenseShadowWiring`), tier3 에
 * 다섯(`RequirementCollectionProperties` · `RequirementCollectionPropertiesKt` ·
 * `RequirementCollectionCandidates` · `RequirementCollectionRunner` · `RequirementCollectionRunnerKt`
 * — 뒤의 둘은 **파일 class** 다: 같은 파일의 최상위 함수가 모이는 자리라 class 하나로 센다).
 * M17/17C 의 하나까지 **여덟 다 조립·러너 층이고 HTTP 진입점은 0** 이다 — 위 단언 셋째가 그것을 잰다.
 *
 * M19/19E 는 **둘** — tier3 에 `CandidateNarrowingOpener` 와 `CandidateNarrowingShape`(요건 수집의
 * **여는 이음매**: 러너가 좁히기를 열고 그 꼴의 수 넷을 받는 자리). 둘 다 조립·러너 층이고 HTTP
 * 진입점이 아니다. 아래 수는 이 slice 에서도 **세 목록을 다시 센** 값이다(앞 문단들의 수를 더해
 * 적지 않는다 — 그 수들은 그때의 사건 기록이고 지금의 집합이 아니다).
 */
private const val EXPECTED_EXEMPT_COUNT = 121
