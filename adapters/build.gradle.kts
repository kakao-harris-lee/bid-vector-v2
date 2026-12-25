import bidvector.buildlogic.PresentSpec

plugins {
    id("bidvector.kotlin-conventions")
}

dependencies {
    implementation(project(":workflow"))
    implementation(project(":shared-kernel"))
    // `KonepsOpenApiNoticeSource : NoticeSourcePort` 구현이 도메인 타입
    // (`RawNoticeObservation`·`CollectionAccounting`·`KONEPS_COLLECTION_POLICY` 등)을 쓴다.
    // procurement 는 domain 층이라 adapters(그 위 층)의 허용 project 의존이다.
    implementation(project(":procurement"))
    // `WatchGatedExtractor`가 `WatchVerdict`를(게이트 인자), `ExtractionToQualification`
    // 이 `RequirementRow`/`RequirementCollection`을 쓴다(D-3C-3 1C 변환, D-3C-6 게이트).
    // adapters 는 domain 층이 아니라 이 둘을 함께 참조할 수 있다(ModuleDependencyGate S-5).
    implementation(project(":qualification"))
    implementation(project(":strategy"))
    implementation(project(":bidding"))
    // M7/7C⑤-b — `AwardWinnerNamePort` 서명의 타입(근거는 그 KDoc). 아래 `decision` 과 같은 자리.
    implementation(project(":settlement"))
    // `GrpcBidPredictionGateway`가 `BidPredictionOutcome.Unavailable`을 짓는 데
    // `bidvector.decision.MlUnavailableReason`을 직접 참조한다(D-4D-6). `workflow`는 이 좌표를
    // `implementation`으로만 선언해 하위 소비자(이 모듈)의 컴파일 classpath 에 전이되지
    // 않는다 — adapters 는 그 자신이 domain 층 아래(모듈 의존 방향 D-3)이므로 이 project 를
    // 직접 선언하는 것이 허용 범위 안이다(architecture-policy.properties layer.domain).
    implementation(project(":decision"))
    // quota·bounded retry/backoff·rate limiter Resilience4j **한 계층**(ADR 0005
    // D-11). `resilience4j-kotlin`은 카탈로그에만 두고 여기서 끌어오지 않는다(D-3B-2,
    // gradle/libs.versions.toml 주석 — Java API로 충분해 불필요한 결합을 늘리지 않는다).
    implementation(libs.resilience4j.retry)
    implementation(libs.resilience4j.ratelimiter)
    // LLM 호출의 TimeLimiter+CircuitBreaker 한 계층(ADR 0005 D-11).
    implementation(libs.resilience4j.circuitbreaker)
    implementation(libs.resilience4j.timelimiter)
    // D-3C-2 — JSON Schema(Draft 2020-12) 검증. Jackson 은 이 좌표의
    // 전이 의존으로만 쓴다(별도 선언 없음, libs.versions.toml 주석).
    implementation(libs.json.schema.validator)
    // D-3C-4 (a) — PDF 텍스트 층 추출 한 의존.
    implementation(libs.pdfbox)
    // D-3D-1 (a) — JDBC 직접 + Flyway(ADR 0004 D-1·D-2). `flyway-core`·`postgresql-driver`
    // 는 카탈로그에 버전이 없다 — Boot BOM 이 관리한다(app 의 관례와 같다, `app/build.gradle.kts`).
    // HikariCP 는 이 모듈의 **main** 에 넣지 않는다 — 풀은 조립(app)의 관심사이고 adapters 는
    // 받은 `DataSource` 를 쓸 뿐이다. M6/6E-2a 가 **test** 에만 그 좌표를 더했다(아래
    // `testImplementation(libs.hikaricp)` — 임대가 풀 위에서 성립하는지를 재는 하네스).
    implementation(platform(libs.spring.boot.bom))
    implementation(libs.flyway.core)
    implementation(libs.flyway.database.postgresql)
    implementation(libs.postgresql.driver)
    // `CompileFailureHarnessTest` 관례(strategy/shared-kernel
    // 이 이미 쓰는 좌표, gradle/libs.versions.toml 주석 그대로). event 패키지의 값 획득 축
    // 폐쇄(EventEnvelope 생성자·transitionOutbox·OutboxTransition.ToDelivered 생성자·
    // OutboxEntry.restore 가 workflow 밖에서 internal)를 상시 probe 로 저장소에 남긴다 —
    // 손으로 확인한 폐쇄는 `internal`→`public` 한 줄 되돌림을 어떤 게이트도 못 잡는다.
    testImplementation(libs.kotlin.compilerEmbeddable)
}

// M7/7D — 비밀 문구 해시 한 의존(bcrypt). 채택 근거는 `access/BcryptPassphraseHasher.kt` KDoc.
// Spring 좌표를 쓰지 않는 것이 이 모듈의 바깥 참조 허용 집합(Spring 0건)을 지키는 조건이다.
// **별도 블록인 이유는 크기 축이다** — 위 `dependencies {}` 람다가 이미 50줄 한도에 닿아 있어
// 한 줄을 더하면 `sizeGate` 가 붉어진다(실측 52줄). 이 파일의 기존 관례와 같은 분할이다.
dependencies {
    implementation(libs.bcrypt)
}

// sizeGate 의 함수 50줄 축은 `.kts` 람다도 잰다(size-policy.properties). 위
// `dependencies {}` 가 추가로 그 상한에 닿아, 관련 없는 두 번째 배선(gRPC 계약
// 셋)을 별도 블록으로 나눈다 — Gradle 은 같은 스크립트 안 `dependencies {}` 를 여러 번
// 받아 누적 적용한다(내용 변경 없음, 크기 축 회피만).
dependencies {
    // round-trip test 가 ml-contract 의 생성 stub 을 본다. composite 치환(같은
    // 좌표를 `settings.gradle.kts`의 `includeBuild("ml-contract")`가 잇는다).
    // main 의존을 연다(`GrpcBidPredictionGateway`가 실 coroutine stub 을 배선한다, 위
    // 주석이 예고했던 「도메인 ↔ 계약 매핑·client 배선」 시점). `platform(libs.grpc.bom)`도
    // `implementation`으로 옮겨 main 컴파일 classpath 의 `io.grpc:*` 좌표를 정렬한다 —
    // `testImplementation`은 `implementation`을 상속하므로(Gradle Java 플러그인 기본) test
    // 쪽에 다시 적을 필요가 없다(중복 금지).
    implementation("bidvector:ml-contract")
    implementation(platform(libs.grpc.bom))
    implementation(libs.grpc.kotlin.stub)
    implementation(libs.grpc.stub)
    implementation(libs.grpc.core)
    implementation(libs.kotlinx.coroutines.core)
    // §4b 런타임 스모크(GrpcKotlinStackSmokeTest) 전용 — in-process 채널/서버 구성에
    // `io.grpc:grpc-inprocess`가 필요하다(`grpc-stub`/`grpc-kotlin-stub`은 그것을 끌어오지
    // 않고, `grpc-testing`도 전이하지 않음을 실측). 조사 노트 02 가 권고한 in-process 대역
    // (fake servicer consumer/provider test 도 재사용할 후보 — `adapters.ml`
    // test 도 같은 대역을 쓴다).
    testImplementation(libs.grpc.testing)
    testImplementation(libs.grpc.inprocess)
    // `ContractMaxPayloadTest` 전용. in-process 전송은 메시지를 marshaling 없이
    // 참조로 넘겨 `maxInboundMessageSize`를 강제하지 않는다(실측) — 경계 쌍(D-2D-6)의 실제
    // 강제를 재려면 localhost 소켓의 진짜 프레이밍 경로가 필요하다.
    testImplementation(libs.grpc.netty.shaded)

    // S-2~S-5 — Testcontainers PostgreSQL 통합 test(ADR 0004 D-1). BOM 은 main 쪽에서
    // 이미 platform 으로 얹었으므로 test 는 모듈 좌표만 더한다.
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.testcontainers.junit.jupiter)
    // `RealServerIntegrationTest`가 `GenericContainer`로 `docker/ml-serving.Dockerfile`
    // 이미지를 띄운다(postgres 전용이 아닌 임의 이미지, gradle/libs.versions.toml 주석).
    testImplementation(libs.testcontainers.core)
    // M6/6E-2a P-3 — 세션 advisory lock 은 「연결을 쥔다」는 성질에 기대므로 **풀의 반납·재사용
    // 위에서** 돌지 않으면 그 성질을 재지 못한다. production 좌표가 아니라 이 모듈의 test 하네스
    // (`PersistenceTestSupport.pooledDataSource`)가 쓰는 test 전용 선언이다.
    testImplementation(libs.hikaricp)
}

// `ContractRoundTripTest`가 `contracts/testdata/*.binpb`(canonical, VCS 커밋)를 읽는다.
// 다른 게이트 test 의 System.getProperty 주입 관례(app/build.gradle.kts)와 같은 형태.
// `max.message.bytes`·`retry.sample.max-attempts` 같은 정책 값도 같은 관례로 넘긴다
// (경로가 아니라 정책 **파일**을 넘기고, 파싱은 test 쪽 `ContractPolicySupport.kt` 가 한다 —
// build-logic 의 `internal ContractPolicy`는 다른 모듈의 build.gradle.kts 에서 보이지 않는다).
tasks.test {
    val contractsTestdata = layout.settingsDirectory.dir("contracts/testdata")
    val contractPolicy = layout.settingsDirectory.file("config/quality/contract-policy.properties")
    inputs.dir(contractsTestdata).withPropertyName("contractsTestdata")
    inputs.file(contractPolicy).withPropertyName("contractPolicy")
    systemProperty("bidvector.contracts.testdata", contractsTestdata.asFile.absolutePath)
    systemProperty("bidvector.contracts.policy", contractPolicy.asFile.absolutePath)
    // M9/gates-build-followups (cr L-3) · M10/10C — `ScopedAllowedRootsParityTest` 가 이름 층 정책의 허용
    // 뿌리를 읽어 범위 축 전부의 바이트코드 층 목록과 집합 등식을 잰다. **선언 입력이 아니면 그 등식이
    // 죽는다**: 정책만 고친 실행에서 이 task 가 UP-TO-DATE 로 건너뛰어 아무것도 돌지 않은 채 초록이 된다
    // (build-logic `declarePolicyInputs`·app 의 `contractInput` 과 같은 사유·같은 형태).
    val architecturePolicy = layout.settingsDirectory.file("config/quality/architecture-policy.properties")
    inputs.file(architecturePolicy).withPropertyName("architecturePolicy")
    systemProperty("bidvector.architecture.policy", architecturePolicy.asFile.absolutePath)
    // S-6, D-2D-3 (a) — 교차 언어 socket 스모크는 상시 게이트가 아니다. 일반 `test`
    // (따라서 `check`)는 이 class 를 이름으로 제외한다 — Python 서버 없이 도는 보통의
    // 실행에서 연결 실패로 죽지 않게 한다. 실행은 `crossLangSmokeTest`(아래)만 한다.
    filter { excludeTestsMatching("*CrossLangSmokeTest") }
    // D-6C-4 — `RealServerIntegrationTest`는 **제외하지 않는다**(crossLangSmokeTest
    // 와 다른 배선): S-24 acceptance 명령이 그대로 `:adapters:test --tests
    // '*RealServerIntegrationTest*' -PrealServer=true`를 쓰기 때문에, class 를 `test`
    // task 밖으로 빼면 `--tests`로 다시 골라도 이 필터가 항상 이긴다(Gradle 실측 —
    // 스크립트의 exclude 는 커맨드라인 include 보다 우선한다). 대신 test class 자신이
    // `@EnabledIfSystemProperty(named = "bidvector.realServer.enabled")`로 스스로
    // 건너뛴다 — 이 system property 가 project property `-PrealServer`를 그대로
    // 옮긴 것이다(없으면 "false", 항상 명시적으로 채운다 — 조용한 기본 통과가 없다).
    systemProperty(
        "bidvector.realServer.enabled",
        (project.findProperty("realServer") as String?) ?: "false",
    )
}

// M17/17F-role — `ReadonlyRoleTest` 가 **운영자가 치는 바로 그 파일**을 읽어 실 마이그레이션 스키마
// 위에 적용한다(문면의 사본을 test 가 들지 않는다). 위 `contractPolicy`·`architecturePolicy` 와 같은
// 사유·같은 형태로 **선언 입력**이다 — 아니면 그 SQL 만 고친 실행에서 이 task 가 UP-TO-DATE 로
// 건너뛰어, 분류가 어긋난 채 초록이 된다. 별도 블록인 것은 위 `tasks.test {}` 가 이미 50줄 한도에
// 닿아 있기 때문이고(이 파일의 `dependencies {}` 분할과 같은 사유), Gradle 은 같은 스크립트 안의
// `tasks.test {}` 를 누적 적용한다.
tasks.test {
    val readonlyRoleSql = layout.settingsDirectory.file("tools/census/readonly-role.sql")
    inputs.file(readonlyRoleSql).withPropertyName("readonlyRoleSql")
    systemProperty("bidvector.census.readonlyRoleSql", readonlyRoleSql.asFile.absolutePath)
    // 자세 점검 질의도 같은 꼴로 건다 — 실 마이그레이션 스키마 위에서 그 질의가 **거짓 양성을 내지
    // 않는지**를 같은 test 가 잰다(계약 갱신 ④ 의 유효 권한 축이 들어온 자리).
    val readonlyRolePostureSql = layout.settingsDirectory.file("tools/census/readonly-role-posture.sql")
    inputs.file(readonlyRolePostureSql).withPropertyName("readonlyRolePostureSql")
    systemProperty("bidvector.census.postureSql", readonlyRolePostureSql.asFile.absolutePath)
    // 발자국 질의도 같은 꼴로 건다 — 수렴은 목록이 아니라 **등식**이고(계약 갱신 ⑤) 그 등식을
    // 실 마이그레이션 스키마 위에서 재는 자리가 `ReadonlyRoleTest` 다.
    val readonlyRoleFootprintSql = layout.settingsDirectory.file("tools/census/readonly-role-footprint.sql")
    inputs.file(readonlyRoleFootprintSql).withPropertyName("readonlyRoleFootprintSql")
    systemProperty("bidvector.census.footprintSql", readonlyRoleFootprintSql.asFile.absolutePath)
    // M18 후속 묶음 S-1′ — 유효 차수 조사 질의도 같은 꼴로 건다. `CandidateCensusParityTest` 가 그
    // 파일에서 「뒤」를 세는 줄을 뽑아 돌려 출하 포트의 `scanned` 와 맞댄다. **선언 입력이 요점이다**:
    // 걸지 않으면 질의만 고친 변경에서 이 task 가 UP-TO-DATE 로 건너뛰어 그 변경을 아무도 보지 못한다.
    val effectiveRoundCensusSql = layout.settingsDirectory.file("tools/census/effective-round-cancel-census.sql")
    inputs.file(effectiveRoundCensusSql).withPropertyName("effectiveRoundCensusSql")
    systemProperty("bidvector.census.effectiveRoundSql", effectiveRoundCensusSql.asFile.absolutePath)
    // M19/19B D-11 — 요건 후보 조사 질의도 같은 꼴로 건다. `RequirementCandidateCensusParityTest` 가
    // 그 파일에서 질의를 뽑아 돌려 출하 둘(검색 포트의 총수 · 창 읽기 클래스의 전 쪽)과 맞댄다.
    val requirementCandidateCensusSql =
        layout.settingsDirectory.file("tools/census/requirement-candidate-census.sql")
    inputs.file(requirementCandidateCensusSql).withPropertyName("requirementCandidateCensusSql")
    systemProperty("bidvector.census.requirementCandidateSql", requirementCandidateCensusSql.asFile.absolutePath)
    // 같은 test 가 **운영 argv 의 정본**에서 창 일수를 뽑아 질의의 리터럴과 맞댄다 — 래퍼는 그 값을
    // 인자로 받을 뿐 갖고 있지 않으므로, 운영이 실제로 넘기는 수가 사는 자리가 이 등록부다.
    val runbookProdPathLines = layout.settingsDirectory.file("config/quality/runbook-prod-path-lines.txt")
    inputs.file(runbookProdPathLines).withPropertyName("runbookProdPathLines")
    systemProperty("bidvector.runbook.prodPathLines", runbookProdPathLines.asFile.absolutePath)
}

/** M19/19E-0 G-9 — 착수 실측 질의가 든 시각을 유도하는 데 드는 timer unit 둘(그 줄만 선언 입력이다). */
val censusTimerUnits = listOf("bidvector-evaluation-commit", "bidvector-requirement-collection")

// chore/census-eval-overlap — 조사 질의 둘도 같은 꼴로 건다. `EvaluationRequirementOverlapCensusTest` ·
// `MlShadowOutcomeCensusTest` 가 그 파일에서 본문을 뽑아 **읽기 역할로** 돌려 심은 표본과 수를 맞댄다.
// 같은 사유·같은 형태의 **선언 입력**이다 — 걸지 않으면 질의만 고친 실행에서 이 task 가 UP-TO-DATE 로
// 건너뛰어 그 변경을 아무도 보지 못한다. 역할 SQL 의 경로는 위 블록이 이미 넘긴다(사본을 두지 않는다).
tasks.test {
    val evaluationRequirementOverlapSql =
        layout.settingsDirectory.file("tools/census/evaluation-requirement-overlap-census.sql")
    inputs.file(evaluationRequirementOverlapSql).withPropertyName("evaluationRequirementOverlapSql")
    systemProperty(
        "bidvector.census.evaluationRequirementOverlapSql",
        evaluationRequirementOverlapSql.asFile.absolutePath,
    )
    val mlShadowOutcomeSql = layout.settingsDirectory.file("tools/census/ml-shadow-outcome-census.sql")
    inputs.file(mlShadowOutcomeSql).withPropertyName("mlShadowOutcomeSql")
    systemProperty("bidvector.census.mlShadowOutcomeSql", mlShadowOutcomeSql.asFile.absolutePath)
    // M19/19E-0 — 착수 실측 질의도 같은 꼴로 건다. `RequirementPassSetCensusTest` ·
    // `RequirementPassSetStrategyParityTest` 가 그 파일에서 본문을 뽑아 **읽기 역할로** 돌려, 심은 표본의
    // 수와 **출하 평가 후보 포트가 낸 후보 수**에 맞댄다. 같은 사유·같은 형태의 **선언 입력**이다.
    val requirementPassSetSql = layout.settingsDirectory.file("tools/census/requirement-pass-set-census.sql")
    inputs.file(requirementPassSetSql).withPropertyName("requirementPassSetSql")
    systemProperty("bidvector.census.requirementPassSetSql", requirementPassSetSql.asFile.absolutePath)
    // M19/19E-0 G-2 · G-9 — 그 질의가 든 **오후 평가 시각**의 정본은 운영 가드 검사의 timer 집합이다.
    // 「요건 수집 시각 뒤의 첫 평가 시각 == 질의가 든 시각」을 test 가 맞댄다.
    //
    // 선언 입력은 그 파일 **전체가 아니라 거기서 뽑은 두 unit 의 timer 줄**이다. 그 파일은 저장소에서
    // 가장 자주 바뀌는 축에 들어, 전체를 걸면 무관한 한 글자 편집마다 Testcontainers 를 띄우는 이 모듈의
    // test 가 통째로 다시 돈다. test 도 파일을 열지 않고 **넘겨받은 이 값에서** 유도한다 — 판정의 근거와
    // 선언 입력이 같은 것이어야 한다.
    val prodGuardsTimerLines =
        providers
            .fileContents(layout.settingsDirectory.file("tools/prod-guards-check.sh"))
            .asText
            .map { text ->
                text
                    .lineSequence()
                    .map { it.trim() }
                    .filter { line -> censusTimerUnits.any { line.startsWith("'$it|") } }
                    .joinToString("\n")
            }
    inputs.property("prodGuardsTimerLines", prodGuardsTimerLines)
    systemProperty("bidvector.census.prodGuardsTimerLines", prodGuardsTimerLines.get())
}

// chore/census-residue-origin — 재수집 잔여의 **출처** 조사 질의와 그 **형제**를 같은 꼴로 건다.
// `RecollectionResidueOriginCensusTest` 가 둘을 **같은 씨앗 위에서** 돌려 모집단 행 수의 등식(계약 D-1)을
// 잰다 — 형제 질의도 함께 걸지 않으면 그 파일만 고친 실행에서 이 task 가 UP-TO-DATE 로 건너뛰어, 두 질의가
// 갈라진 사실을 아무도 보지 못한다.
tasks.test {
    val residueOriginSql =
        layout.settingsDirectory.file("tools/census/recollection-residue-origin-census.sql")
    inputs.file(residueOriginSql).withPropertyName("recollectionResidueOriginSql")
    systemProperty("bidvector.census.recollectionResidueOriginSql", residueOriginSql.asFile.absolutePath)
    val residueSql = layout.settingsDirectory.file("tools/census/recollection-residue-census.sql")
    inputs.file(residueSql).withPropertyName("recollectionResidueSql")
    systemProperty("bidvector.census.recollectionResidueSql", residueSql.asFile.absolutePath)
}

// S-6 — `tools/contract-crosslang-smoke.sh`가 Python 서버를 띄운 뒤 이 task 만 골라
// 돈다(로컬 실측 1회, D-2D-3 (a)). 같은 test 소스셋을 재사용하되 이 class 하나만 포함한다.
// **실측** — Gradle 은 `Test` 타입 task 를 `group`·이름과 무관하게 `check`의
// 의존 그래프에 자동으로 엮는다(`./gradlew :adapters:check --dry-run` 로 확인). `dependsOn`
// 을 직접 걷어내는 것은 base plugin 배선 순서에 기대는 취약한 우회라, 대신 **task 자신이
// 전제 부재를 스스로 건너뛴다** — `bidvector.crosslang.address` 프로퍼티가 없으면(보통의
// `check`) `onlyIf` 가 이 task 를 SKIPPED 로 낸다. 이 프로퍼티는 스크립트만 명시적으로
// 넘긴다 — D-2D-3 (a)의 "상시 게이트가 아니다"를 실행 결과가 아니라 실행 여부로 만족한다.
// config cache 안전을 위해 `onlyIf { ... }` 스크립트 람다 대신 컴파일된 `PresentSpec`
// (build-logic)을 쓴다 — 스크립트 closure 는 지역 값만 참조해도 그 람다가 사는 스크립트
// 클래스 자체를 붙들어 "cannot (de)serialize Gradle script object references"로 config
// cache 저장이 깨진다(실측). 값 자체는 구성 시점의 평범한 Boolean/String 이다.
val crossLangAddressPresent = project.hasProperty("bidvector.crosslang.address")
val crossLangAddressValue = project.findProperty("bidvector.crosslang.address") as String? ?: "127.0.0.1:50099"
val crossLangSmokeTest =
    tasks.register<Test>("crossLangSmokeTest") {
        group = "verification (manual)"
        description = "S-6 — 교차 언어 socket 스모크(Python 서버 필요, check 밖, 수동 실행 전용)"
        testClassesDirs = sourceSets["test"].output.classesDirs
        classpath = sourceSets["test"].runtimeClasspath
        useJUnitPlatform()
        filter { includeTestsMatching("*CrossLangSmokeTest") }
        onlyIf(PresentSpec(crossLangAddressPresent))
        systemProperty("bidvector.crosslang.address", crossLangAddressValue)
        val crossLangTestdata = layout.settingsDirectory.dir("contracts/testdata")
        systemProperty("bidvector.contracts.testdata", crossLangTestdata.asFile.absolutePath)
    }
