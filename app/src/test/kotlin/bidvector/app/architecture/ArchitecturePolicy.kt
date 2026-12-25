package bidvector.app.architecture

import java.io.File
import java.util.Properties

/**
 * 경계 규칙의 목록은 `config/quality/architecture-policy.properties` 하나가 갖는다.
 * 같은 목록이 빌드 게이트(1차 강제)와 이 테스트(2차 그물)에 두 벌 있으면 한쪽이 낡는다.
 */
class ArchitecturePolicy private constructor(
    private val values: Map<String, String>,
    private val memberEffects: Map<String, String>,
    private val declaredKeys: List<String>,
) {
    /**
     * PR #58 I — 원문 파서가 센 키 집합과 `Properties` 가 읽은 키 집합. **둘이 같아야 한다** — 갈리면 중복
     * 검사가 보는 세계와 게이트가 읽는 세계가 달라져 한쪽에만 있는 키는 어느 단언도 지키지 않는다.
     */
    val declaredKeySet: Set<String> get() = declaredKeys.toSet()

    val loadedKeySet: Set<String> get() = values.keys

    /**
     * cr L-9 — 같은 키가 파일에 두 번 적히면 `Properties` 가 조용히 **마지막만** 남긴다. 그러면 등재 목록
     * 하나가 사라져도 키 집합 등식은 그대로라 보이지 않는다. 원문 줄에서 센다.
     */
    val duplicateKeys: Set<String>
        get() =
            declaredKeys
                .groupingBy { it }
                .eachCount()
                .filterValues { it > 1 }
                .keys

    val packageRoot: String get() = value("package.root")

    // 아래 넷은 **패키지 세그먼트**다. 정책 파일은 Gradle project 이름으로 적고
    // (`shared-kernel`) 변환 규칙은 하이픈 제거 하나다 — 그 파일의 `package.root` 주석이 정본.
    val domainModules: List<String> get() = packageSegments("layer.domain")
    val applicationModules: List<String> get() = packageSegments("layer.application")
    val adapterModules: List<String> get() = packageSegments("layer.adapters")
    val appModules: List<String> get() = packageSegments("layer.app")
    val shareableDomainModules: List<String> get() = packageSegments("layer.domain.shareable")
    val allowedSubtrees: List<String> get() = list("package.allowed.subtree")
    val allowedExactPackages: List<String> get() = list("package.allowed.exact")
    val byClassPackages: List<String> get() = list("package.allowed.byclass")
    val allowedApiClasses: List<String> get() = list("class.allowed.api")
    val allowedRuntimeClasses: List<String> get() = list("class.allowed.runtime")
    val allowedClasses: List<String> get() = allowedApiClasses + allowedRuntimeClasses
    val forbiddenPackageSegments: List<String> get() = list("package.segment.forbidden")

    /** D-6A3-9 — `assemble*`(bidvector.strategy.TextKt) 호출 허용 목록. */
    val allowedAssembleCallers: List<String> get() = list("app.allowed.assemble-callers")

    /** D-6A3-17(a) — `NotificationRequestPort` 포트 타입 FQCN. */
    val notificationPortType: String get() = value("app.notification.port-type")

    /** D-6A3-17(a)② — app 이 참조해도 되는 `NotificationRequestPort` 구현 타입 허용 목록. */
    val notificationPortAllowedImpls: List<String> get() = list("app.notification.allowed-impls")

    /** D-6A3-17(a)③ — app 이 참조하면 안 되는 outbox 쓰기 타입 전수(구현 레인이 전수). */
    val outboxForbiddenTypes: List<String> get() = list("app.forbidden.outbox-types")

    /** D-6F10-15 — dry-run 조립 클래스 집합(규칙의 **선택자**). */
    val evaluationDryRunTypes: List<String> get() = list("app.evaluation.dry-run-types")

    /** D-6F10-15 — 커밋 조립 클래스 집합(규칙의 **금지 대상**). */
    val evaluationCommitTypes: List<String> get() = list("app.evaluation.commit-types")

    /** D-6A3-17(b) — `adapters.ml` 패키지. */
    val mlPackage: String get() = value("app.ml.package")

    /** D-6A3-17(b) — app production 전체가 참조해도 되는 `adapters.ml` 타입 허용 목록. */
    val mlAllowedTypes: List<String> get() = list("app.ml.allowed-types")

    /** M16/16C ⓘ — (참조자, `adapters.ml` 타입) 쌍의 허용 목록 — `"Referrer->Type"` 태. */
    val mlAllowedPairs: List<Pair<String, String>> get() = pairs("app.ml.allowed-pairs")

    /** M16/16C ⓙ — ML 분석 포트 타입 FQCN(패키지가 아니라 **구현 가능성**으로 판정하는 축). */
    val mlPortType: String get() = value("app.ml.port-type")

    /** M16/16C ⓙ — app 이 참조해도 되는 `MlAnalysisPort` 구현 타입 허용 목록(패키지 무관). */
    val mlPortAllowedImpls: List<String> get() = list("app.ml.port-allowed-impls")

    /** D-6A3-25 — 평가·전략 포트 아홉(evaluation 여덟 + StrategyRepository) 호출 판정 대상 집합. */
    val portCallPorts: List<String> get() = list("app.port-call.ports")

    /** D-6A3-25 — (호출자, 포트.메서드) 쌍의 허용 목록 — `"Caller->Port.method"` 형태. */
    val portCallAllowedPairs: List<Pair<String, String>>
        get() = pairs("app.port-call.allowed-pairs")

    /**
     * D-6A2b-8 — `app.http` 의존 게이트. 포트 집합은 이 파일이 아니라 use case
     * 생성자에서 **도출**한다 — [appHttpUseCasePorts] 는 그 도출 결과와 대조할 **관측 등식**
     * 이다(포트가 늘거나 줄면 RED 가 되어 분류를 다시 보게 한다).
     */
    val appHttpPackage: String get() = value("app.http.package")
    val appHttpUseCaseType: String get() = value("app.http.use-case-type")
    val appHttpUseCasePorts: List<String> get() = list("app.http.use-case-ports")
    val appHttpAdaptersRoot: String get() = value("app.http.adapters-root")

    /** D-6A2b-19 ② — 허용 목록(패키지 접두 · 정확한 클래스)과 그 안에서 다시 파는 금지 접두. */
    val appHttpAllowedPackages: List<String> get() = list("app.http.allowed-packages")
    val appHttpAllowedClasses: List<String> get() = list("app.http.allowed-classes")
    val appHttpDeniedPackages: List<String> get() = list("app.http.denied-packages")

    /**
     * D-6A2b-26·32 — 면제의 **세 층**. 한 덩어리로 두면 ② 층에 SQL 메서드 하나를 더하는 것만으로
     * 컨트롤러 → HTTP 지름길이 열린다. 목록은 전부 **정확한 클래스 이름**이다(접두·패턴 금지).
     */
    val appAssemblyTier1Classes: List<String> get() = list("app.assembly.tier1-bootstrap-classes")
    val appAssemblyTier2Classes: List<String> get() = list("app.assembly.tier2-request-scoped-classes")
    val appAssemblyTier3Classes: List<String> get() = list("app.assembly.tier3-collection-classes")

    /**
     * M19/19E E-7 ⓗ — **요건을 읽는 production 자리**의 닫힌 집합. 항목은 `축->클래스` 쌍이고 축은
     * `RequirementReadAxis` 의 이름이다(쌍이라 등재된 자리가 **새 축을 더 쥐는** 것도 붉어진다).
     */
    val requirementReadSites: List<Pair<String, String>> get() = pairs("app.requirement-read.sites")

    /** 면제 전체 — 대상 집합 등식의 다른 한쪽(세 층의 합). */
    val appAssemblyExemptClasses: List<String>
        get() = appAssemblyTier1Classes + appAssemblyTier2Classes + appAssemblyTier3Classes

    /** D-6A2b-32 ② — 요청 스코프 층의 별도 허용 목록과 그 안에서 다시 파는 접두. */
    val appTier2AllowedPackages: List<String> get() = list("app.assembly.tier2.allowed-packages")
    val appTier2AllowedClasses: List<String>
        get() = list("app.assembly.tier2.allowed-classes") + list("app.assembly.tier2.allowed-app-classes")
    val appTier2DeniedPackages: List<String> get() = list("app.assembly.tier2.denied-packages")

    /** D-6A2b-41 ② — ② 층이 참조해도 되는 `workflow` 타입(정확한 이름). 패키지 통째가 아니다. */
    val appTier2AllowedWorkflowTypes: List<String> get() = list("app.assembly.tier2.allowed-workflow-types")

    /** D-6A2b-41 — 능력 포트 도출의 뿌리가 있는 모듈 루트와, use case 조립이 허용된 (호출자, 타입) 쌍. */
    val appWorkflowRoot: String get() = value("app.workflow-root")
    val appUseCaseConstructionPairs: List<String> get() = list("app.workflow.use-case-construction-pairs")

    /** D-6A2b-49 — 주입 표면(제한·② 층)이 받을 수 있는 정확 타입, 주입점 애너테이션, 도메인 port 뿌리. */
    val appInjectionAllowedTypes: List<String> get() = list("app.injection.allowed-types")
    val appInjectionAnnotations: List<String> get() = list("app.injection.annotations")
    val appDomainPortRoots: List<String> get() = list("app.injection.domain-port-roots")
    val appInjectionCarrierExemptions: List<String> get() = list("app.injection.carrier-exemptions")

    /** 제한 층이 허용 접두 안이라도 직접 받지 못하는 타입. */
    val appHttpDeniedTypes: List<String> get() = list("app.http.denied-types")

    /** D-6A2b-34 — ① 층이 의존할 수 없는 HTTP 확장 API 접두와, 오늘 실제로 쓰는 예외 클래스. */
    val appBootstrapForbiddenPackages: List<String> get() = list("app.assembly.tier1.forbidden-http-packages")
    val appBootstrapHttpApiTypes: List<String> get() = list("app.assembly.tier1.http-api-types")

    /** D-6A2b-36·43·44 — 어댑터 멤버 호출의 허용 쌍(`호출자|선언 타입|메서드|서술자`). */
    val appAdapterMemberCallPairs: List<String> get() = list("app.adapter.member-call-pairs")

    /** D-6A2b-37 — 제한·요청 스코프 층이 참조할 수 있는 어댑터 예외 타입(정확한 이름). */
    val appAdapterExceptionTypes: List<String> get() = list("app.adapter.exception-types")

    /** D-6A2b-27 — 출하 조립에서 거둔 HTTP 표면의 기대 집합(API 포트·관리 포트 각각). */
    val apiSurfaceHandlers: List<String> get() = list("app.surface.api.handlers")
    val apiSurfaceFilters: List<String> get() = list("app.surface.api.filters")
    val apiSurfaceServlets: List<String> get() = list("app.surface.api.servlets")

    /** M-r3-4 — API 포트의 method mapping 빈 집합(`빈 이름:타입`) — 진입점 축의 목록이다. */
    val apiSurfaceMethodMappingBeans: List<String> get() = list("app.surface.api.method-mapping-beans")
    val managementSurfaceMethodMappingBeans: List<String>
        get() = list("app.surface.management.method-mapping-beans")
    val managementSurfaceHandlers: List<String> get() = list("app.surface.management.handlers")
    val managementSurfaceFilters: List<String> get() = list("app.surface.management.filters")
    val managementSurfaceServlets: List<String> get() = list("app.surface.management.servlets")

    /** D-6A2b-10 — 운영자 자격증명 타입과 그것을 참조해도 되는 클래스 집합(집합 등식). */
    val operatorCredentialTypes: List<String> get() = list("app.secret.operator-credential-types")
    val operatorCredentialReferencers: List<String> get() = list("app.secret.operator-credential-referencers")

    /** M7/7D — 제시된 비밀 문구 타입과 그것을 참조해도 되는 production 클래스. */
    val passphraseTypes: List<String> get() = list("app.secret.passphrase-types")

    val passphraseReferencers: List<String> get() = list("app.secret.passphrase-referencers")

    /** (b) — 수집 use case 패키지와 그것이 참조해도 되는 procurement 최상위 타입. */
    val collectionPackage: String get() = value("workflow.collection.package")
    val collectionAllowedProcurementTypes: List<String> get() = list("workflow.collection.allowed-procurement-types")

    /** (b) — 멤버 접근이 금지되는 통과 전용 타입, 결과 타입 필드로 금지되는 타입. */
    val collectionPassThroughTypes: List<String> get() = list("workflow.collection.pass-through-types")
    val collectionForbiddenFieldTypes: List<String> get() = list("workflow.collection.forbidden-field-types")

    /** (c) — 공고명 키 리터럴을 상수 풀에 가져도 되는 클래스. */
    val titleKeyAllowedClasses: List<String> get() = list("collection.title-key.allowed-classes")

    /**
     * D-6F9-1 — 대분류 값 획득 축 셋: 대상 타입 · 타입 멤버 접근 쌍 ·
     * 값 획득 쌍(`Caller->Owner#member`) · 클래스 객체 참조자. 멤버 이름 목록은 없다(정책 파일 주석 `(c'')`).
     */
    val divisionValueType: String get() = value("collection.division-value.type")

    val divisionTypeAccessPairs: List<Pair<String, String>>
        get() = pairs("collection.division-value.type-access-pairs")

    val divisionAcquisitionPairs: List<Pair<String, String>>
        get() = pairs("collection.division-value.acquisition-pairs")

    val divisionClassObjectReferencers: List<String>
        get() = list("collection.division-value.class-object-referencers")

    /**
     * DEC-10(D-DEC10-6) — 게시 하한율 신뢰 게이트의 두 등식. **열거가 아니라 등식**이다:
     * 관측 집합이 허용 집합과 **같아야** 하므로 낡은 허용 항목도 실패한다.
     * ⓐ 게이트 통과 값 타입의 **모든 멤버 접근** 쌍(생성자·`copy`·읽기 — 멤버 이름 목록이 없다).
     * ⓑ 원값의 **획득** 쌍(`Caller->Owner#member`) — production 전 층. 쌍마다 가격/분석·표시를
     * 정책 파일 주석이 분류한다.
     */
    val floorTrustGatedType: String get() = value("floor-trust.gated-type")

    val floorTrustGatedTypeAccessPairs: List<Pair<String, String>>
        get() = pairs("floor-trust.gated-type-access-pairs")

    val floorTrustRawType: String get() = value("floor-trust.raw-type")

    val floorTrustRawAcquisitionPairs: List<Pair<String, String>>
        get() = pairs("floor-trust.raw-acquisition-pairs")

    /**
     * r1 v H-1 (a) — 원값의 **멤버 접근** 쌍. 획득 축(반환·필드 타입)만으로는 파생 접근자
     * (`BigDecimal` 을 내는 getter)와 운반 클래스가 보이지 않는다.
     */
    val floorTrustRawTypeAccessPairs: List<Pair<String, String>>
        get() = pairs("floor-trust.raw-type-access-pairs")

    /** r1 v H-1 (b) — 통과 값의 생성 계열을 만지는 **코드 단위**(파일이 아니라 함수·서명). */
    val floorTrustCreationCodeUnits: List<String> get() = list("floor-trust.creation-code-units")

    /**
     * r2 CR M-1 — **밴드의 출처**. 게이트가 정책을 인자로 받으므로 위조한 정책 값을 진짜 게이트에
     * 넘기면 다른 축이 바뀌지 않는다. 그 값을 만드는 자리를 따로 센다(production 한 자리).
     */
    val floorTrustPolicyValueTypes: List<String> get() = list("floor-trust.policy-value-types")

    val floorTrustPolicyValueCreationCodeUnits: List<String>
        get() = list("floor-trust.policy-value-creation-code-units")

    /**
     * D-DEC10-22 — 가격 경로 ③ 의 **입력 타입**을 만드는 코드 단위. 생성자가 `internal` 이라
     * 모듈 밖은 컴파일로 막히고, 모듈 **안**의 잔여는 이 등식이 센다(production 한 자리).
     */
    val floorTrustPriceEntryTypes: List<String> get() = list("floor-trust.price-entry-types")

    val floorTrustPriceEntryCreationCodeUnits: List<String>
        get() = list("floor-trust.price-entry-creation-code-units")

    /** D-6F9-2 — 업무구분 세부 분류 키 리터럴 게이트: 대상 개념 집합과 그 키를 상수 풀에 가져도 되는 클래스. */
    val classificationKeyConcepts: List<String> get() = list("collection.classification-key.concepts")
    val classificationKeyAllowedClasses: List<String> get() = list("collection.classification-key.allowed-classes")

    /** (d)·(e)·(f) — 타입 → 그 타입을 참조해도 되는 app 클래스 집합. */
    val runnerTypes: List<String> get() = list("app.runner.types")
    val runnerAllowedReferencers: List<String> get() = list("app.runner.allowed-referencers")
    val serviceKeyType: String get() = value("app.secret.service-key-type")
    val serviceKeyReaders: List<String> get() = list("app.secret.service-key-readers")

    /**
     * M6/6G-2b D-6G2b-1·2·3·4 — 관문 밖으로 바이트를 내는 길의 **전송 표면**: 판정 뿌리 · 금지 패키지
     * 뿌리 · 뿌리로 금지할 수 없는 낱개 타입 · 등재 쌍의 닫힌 용도 어휘.
     */
    val transportRoots: List<String> get() = list("collection.transport.roots")
    val transportSurfacePackages: List<String> get() = list("collection.transport.surface-packages")
    val transportSurfaceTypes: List<String> get() = list("collection.transport.surface-types")
    val transportPurposes: List<String> get() = list("collection.transport.purposes")

    /**
     * 정책 파일에 **실제로 있는** 용도 키 집합 — [transportPurposes] 와 같아야 한다(새 용도 키를 조용히
     * 더하는 길을 막는다). 등재 쌍은 용도별 목록의 합이고, [transportHolderPairList] 는 중복 쌍을 잴 수
     * 있게 집합으로 접기 전의 목록이다.
     */
    val transportHolderPurposeKeys: Set<String>
        get() =
            values.keys
                .filter { it.startsWith(TRANSPORT_HOLDERS_PREFIX) }
                .map { it.removePrefix(TRANSPORT_HOLDERS_PREFIX) }
                .toSet()

    val transportHolderPairList: List<Pair<String, String>>
        get() = transportPurposes.flatMap { pairs("$TRANSPORT_HOLDERS_PREFIX$it") }

    val transportHolderPairs: Set<Pair<String, String>> get() = transportHolderPairList.toSet()

    /** 등재된 보유자 클래스 전수 — 3층(멤버 표면)의 대상이다. */
    val transportHolders: Set<String> get() = transportHolderPairs.map { it.first }.toSet()

    /** D-6G2g-9 3층 — 보유자 안의 (클래스, 멤버) 쌍. */
    val transportMemberSurface: Set<Pair<String, String>> get() = pairs("collection.transport.member-surface").toSet()

    /**
     * D-6G2b-22(vr H-1) — 바깥 참조 기본 거부의 **판정 대상 모듈**. 별도 키로 적지 않고 `layer.*` 에서
     * 도출한다(domain 계열을 뺀 셋 — application · adapters · app). 그래서 모듈을 빠뜨리는 편집은 여기만
     * 아니라 **모집단 단언**(`allModules`)과 다른 층 게이트도 함께 붉게 만든다 — 한 자리에서 읽는다.
     */
    val externalJudgedModules: List<String> get() = applicationModules + adapterModules + appModules

    fun externalAllowedPackages(module: String): List<String> = list("$EXTERNAL_PACKAGES_PREFIX$module")

    /** 정책 파일에 실제로 있는 모듈 키 집합 — [externalJudgedModules] 와 같아야 한다(조용히 더하는 길을 막는다). */
    val externalModuleKeys: Set<String>
        get() =
            values.keys
                .filter { it.startsWith(EXTERNAL_PACKAGES_PREFIX) }
                .map { it.removePrefix(EXTERNAL_PACKAGES_PREFIX) }
                .toSet()

    /** vr r4 L-12·L-13 — 공고 키 해시·hex 형태를 짓는 함수와 그것을 불러도 되는 클래스 집합. */
    val keyHashRoots: List<String> get() = list("collection.key-hash.roots")
    val keyHashType: String get() = value("collection.key-hash.type")
    val keyHashHolders: List<String> get() = list("collection.key-hash.holders")

    val loggingTypes: List<String> get() = list("app.logging.types")
    val loggingAllowedUsers: List<String> get() = list("app.logging.allowed-users")

    /** D-6F8-6 (g) — 원문 값 획득 봉쇄의 모듈 root·접근 타입과 참조자·멤버 접근자 허용 집합. */
    val rawAccessRoots: List<String> get() = list("collection.raw-access.roots")
    val rawAccessTypes: List<String> get() = list("collection.raw-access.types")
    val rawAccessAllowedReferencers: List<String> get() = list("collection.raw-access.allowed-referencers")
    val rawAccessAllowedMemberAccessors: List<String> get() = list("collection.raw-access.allowed-member-accessors")

    /**
     * D-6F8-13 (i) · A-2(D-6G2b-6) — 리플렉션 봉쇄: 판정 뿌리(원문 값 획득 뿌리와 **따로** 둔다) · 금지
     * 패키지 · (클래스, 리플렉션 타입) 쌍 · `Class` 와 (클래스, 멤버) 쌍.
     */
    val reflectionRoots: List<String> get() = list("collection.reflection.roots")

    /**
     * D-6G2g-9 (운영자 결정 B-1 (가)) — 반사 판정 대상은 **production 전 층**이다(domain 포함).
     * 바깥 참조 판정([externalJudgedModules])과 갈린 축이고, 그 갈림이 B-1 의 내용이다: 바깥 참조는
     * 모듈마다 허용 패키지 집합을 들어야 해서 domain 을 넣으려면 키 여섯이 더 필요하지만, 반사는
     * 쌍 등식이라 관측이 0 이면 등재도 0 이다(domain 여섯의 반사 참조는 실측 0).
     */
    val reflectionJudgedModules: List<String>
        get() = domainModules + externalJudgedModules
    val reflectionPackages: List<String> get() = list("collection.reflection.packages")
    val reflectionTypePairs: List<Pair<String, String>> get() = pairs("collection.reflection.type-pairs")
    val reflectionClassType: String get() = value("collection.reflection.class-type")
    val reflectionClassMemberPairs: List<Pair<String, String>> get() = pairs("collection.reflection.class-member-pairs")

    /**
     * D-6G2g-11 — 축마다의 참조 수집 깊이. 값 어휘는 닫힌 둘이고, 정책 파일에 없는 축이나 어휘 밖
     * 값은 **오류**다(조용한 기본값이 없다 — 기본값을 두면 축을 지운 편집이 통과한다).
     */
    fun depth(axis: DepthAxis): ReferenceCollection {
        val raw = value("$DEPTH_PREFIX${axis.key}")
        return ReferenceCollection.entries.firstOrNull { it.name == raw }
            ?: error("수집 깊이 어휘 밖 값이다: ${axis.key}=$raw")
    }

    /** 정책 파일이 선언한 깊이 축 전수 — [DepthAxis] 와 양방향으로 같아야 한다. */
    val declaredDepthAxes: Set<String>
        get() =
            values.keys
                .filter { it.startsWith(DEPTH_PREFIX) }
                .map { it.removePrefix(DEPTH_PREFIX) }
                .toSet()

    /**
     * D-6F8-6 (h) — 수집 use case 타입**들**과 그것을 참조해도 되는 production 클래스 집합. 갈래가 늘면
     * 타입도 는다(M9 낙찰 목록) — 키를 집합으로 두지 않으면 새 use case 가 이 게이트 밖에 선다.
     */
    val collectionUseCaseTypes: List<String> get() = list("collection.usecase.types")
    val collectionUseCaseReferencers: List<String> get() = list("collection.usecase.allowed-referencers")

    /**
     * M6/G1-C03 (D-G1C03-5) — 조회 가치 술어 파일 클래스와 그것을 참조해도 되는 production 클래스(기준 시각 경계 하나),
     * 개찰 표본 후보 타입과 그것을 지어도 되는 클래스(표본틀 하나).
     */
    val detailFetchPredicateType: String get() = value("collection.detail-fetch-predicate.type")
    val detailFetchPredicateReferencers: List<String>
        get() = list("collection.detail-fetch-predicate.allowed-referencers")
    val openingCandidateType: String get() = value("collection.opening-candidate.type")
    val openingCandidateConstructors: List<String>
        get() = list("collection.opening-candidate.allowed-constructors")

    /**
     * T-D. **손 열거가 아니라 도출된 후보의 분류**다 — `memberEffectGate` 가 허용 클래스에서
     * 효과 표면에 닿는 멤버를 내고, `member-effects.properties` 가 그 후보를 하나씩
     * `forbidden`/`reviewed` 로 가른다. 여기서는 `forbidden` 만 읽는다.
     */
    val forbiddenMembers: List<String>
        get() = memberEffects.filterValues { it == "forbidden" }.keys.sorted()

    val allModules: List<String>
        get() = domainModules + applicationModules + adapterModules + appModules

    val businessDomainModules: List<String>
        get() = domainModules - shareableDomainModules.toSet()

    private fun value(key: String): String = values[key] ?: error("아키텍처 정책에 '$key' 가 없다")

    private fun packageSegments(key: String): List<String> = list(key).map { it.replace("-", "") }

    private fun list(key: String): List<String> = value(key).split(',').map(String::trim).filter(String::isNotEmpty)

    /** `"왼쪽->오른쪽"` 항목 목록 — 화살표가 없거나 둘 이상이면 정책 파일의 오타다(조용히 넘기지 않는다). */
    private fun pairs(key: String): List<Pair<String, String>> =
        list(key).map { entry ->
            val parts = entry.split("->").map(String::trim)
            check(parts.size == 2) { "$key 항목이 '왼쪽->오른쪽' 형태가 아니다: $entry" }
            parts[0] to parts[1]
        }

    companion object {
        private const val TRANSPORT_HOLDERS_PREFIX = "collection.transport.holders."
        private const val EXTERNAL_PACKAGES_PREFIX = "collection.external.allowed-packages."
        private const val LOCATION_PROPERTY = "bidvector.architecture.policy"
        private const val MEMBER_EFFECTS_PROPERTY = "bidvector.member.effects"

        fun load(): ArchitecturePolicy =
            ArchitecturePolicy(
                read(LOCATION_PROPERTY),
                read(MEMBER_EFFECTS_PROPERTY),
                declaredKeys(LOCATION_PROPERTY),
            )

        private const val DEPTH_PREFIX = "collection.depth."

        /**
         * 정책 파일이 **선언한 키 전수**(중복 포함). 줄 끝 `\` 로 이어지는 값 줄은 키 줄이 아니다 —
         * `Properties` 가 접은 뒤의 Map 으로는 중복을 셀 수 없어 원문을 읽는다.
         *
         * **주석은 이어지지 않는다**(cr r2 L-5). `Properties` 는 `#`·`!` 줄의 끝 `\` 를 연속으로 보지
         * 않는데 앞 판은 그것을 연속으로 읽어 **다음 키 줄을 건너뛰었다**(오늘 그런 주석은 0 건이라 잠복
         * 이었다). 구분자는 공백도 센다 — `Properties` 는 `key value` 도 받는다.
         */
        private fun declaredKeys(locationProperty: String): List<String> {
            val location = System.getProperty(locationProperty) ?: error("시스템 속성 '$locationProperty' 가 없다")
            val keys = mutableListOf<String>()
            var continued = false
            File(location).readLines(Charsets.UTF_8).forEach { line ->
                val wasContinued = continued
                val trimmed = line.trim()
                val isComment = trimmed.startsWith("#") || trimmed.startsWith("!")
                continued = !isComment && line.endsWith("\\")
                if (wasContinued || trimmed.isEmpty() || isComment) return@forEach
                val separator = trimmed.indexOfFirst { it == '=' || it == ':' || it == ' ' || it == '\t' }
                if (separator > 0) keys += trimmed.substring(0, separator).trim()
            }
            return keys
        }

        // UTF-8 Reader 로 읽는다 — `Properties.load(InputStream)` 은 ISO-8859-1 이라
        // 분류 사유(값에 든 한글)가 깨진다.
        private fun read(locationProperty: String): Map<String, String> {
            val location =
                System.getProperty(locationProperty)
                    ?: error("시스템 속성 '$locationProperty' 가 없다 — 빌드가 정책 파일 경로를 넘긴다")
            val properties =
                File(location).reader(Charsets.UTF_8).use { reader -> Properties().apply { load(reader) } }
            return properties.entries.associate { (key, value) -> key.toString() to value.toString() }
        }
    }
}
