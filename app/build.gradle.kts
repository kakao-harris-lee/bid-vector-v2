import bidvector.buildlogic.CompatibilitySmokeTask
import org.gradle.api.tasks.PathSensitivity
import org.springframework.boot.gradle.tasks.bundling.BootJar

plugins {
    id("bidvector.kotlin-conventions")
    alias(libs.plugins.spring.boot)
}

// D-6A1-4 — 이 slice가 처음으로 진입점(main())·controller를 만든다. bootJar를
// 켠다(disabled로 남겨 둔 자리). **D-6A1-28** — 평범한 jar는 끄지 않는다: Boot Gradle
// 플러그인은 둘 다 켜져 있으면 plain jar에 `-plain` classifier를 자동으로 붙여(`app-plain.jar`) `bootJar`
// (`app.jar`)와 공존시킨다. 그 공존이 `jar`를 켜 두는 사유다 — **plain jar도 판정 대상**이라
// 끄면 판정 집합이 그만큼 줄어든다.
//
// **앞 판의 사유 셋은 이제 틀리다**(M9/gates-build가 `OPEN-JAR-CONTENT-GATE-BOOTJAR-BLINDSPOT`을
// 닫았다). `jarContentGate`는 이름으로 건 `jar` 하나가 아니라 모듈의 **Jar 타입 task 전수**를 받고
// (`bootJar` 포함, `BOOT-INF/classes/` 접두는 정책 값이 벗긴다), 아카이브나 판정 엔트리가 0이면
// **비-공허 단언이 그 초록을 거부한다**. 그래서 「`jar`를 끄면 게이트가 조용히 초록이 된다」와
// 「배포물은 `bootJar`인데 게이트는 `jar`만 본다」는 둘 다 더는 사실이 아니다 — 닫힌 사각을 열린
// 것으로 읽히게 하는 주석은 그 자체가 다음 사람을 틀리게 한다.
tasks.named<BootJar>("bootJar") { enabled = true }
tasks.named<Jar>("jar") { enabled = true }

dependencies {
    implementation(project(":adapters"))
    implementation(project(":workflow"))
    // `StrategyReadController`·`PersistenceWiring`이 `OperatorStrategy`·
    // `STRATEGY_POLICY`(strategy)·`Provenance`·`Resolution`·`Money.export()`(shared-kernel)를
    // 직접 참조한다. `adapters`·`workflow`가 이 둘을 `implementation`(비전이)으로만 물어
    // app의 main compile classpath에 원래 없었다(test 전용 배선과 같은 이유,
    // 다만 이번은 main — 이 slice가 처음으로 controller/조립에서 도메인 타입을 직접
    // 다룬다는 사실 자체가 이 선언을 요구한다).
    implementation(project(":strategy"))
    implementation(project(":bidding"))
    implementation(project(":shared-kernel"))
    // D-6A3-8 — EvaluationWiring이 LICENSE_QUALIFICATION_POLICY(qualification)를
    // PersistenceWiring의 전략 정책 해소와 같은 형태로 직접 참조 — 위 :strategy와 같은 이유.
    implementation(project(":qualification"))
    // D-6A3-6 — EvaluationDryRunController가 Verdict(decision)·NoticeId
    // (procurement)를 응답 조립에 직접 참조 — 같은 이유(compile classpath 원래 없었음).
    implementation(project(":decision"))
    implementation(project(":procurement"))
    // M7/7C⑤-b — wiring 이 AWARD_MATCHING_POLICY 를 위 `qualification` 과 같은 형태로 해소한다.
    implementation(project(":settlement"))
    implementation(platform(libs.spring.boot.bom))
    implementation(libs.spring.boot.starter)
    // HTTP 골격의 유일한 신규 production 좌표(D-6A1-16, scope.md in_scope).
    implementation(libs.spring.boot.starter.web)
    implementation(libs.db.scheduler)
    implementation(libs.resilience4j.retry)
    implementation(libs.micrometer.core)
    implementation(libs.flyway.core)
    // `PersistenceWiring`이 production DataSource·migration을 처음 배선한다
    // (adapters의 관례와 같은 좌표, `implementation`은 전이되지 않아 app이 다시 선언해야
    // 한다). M6/6E-2a P-1·P-2 — 런타임 `DataSource`는 HikariCP 풀이고 migration만 비풀링
    // `PGSimpleDataSource`를 지역에서 쓴다(두 좌표가 각자 그 자리를 진다).
    implementation(libs.flyway.database.postgresql)
    implementation(libs.postgresql.driver)
    implementation(libs.hikaricp)
    // D-6A3-8 — evaluate()가 suspend(ADR 0010 D-2)라 동기 MVC 경계에
    // runBlocking 하나만 다리 놓는다. workflow main은 testImplementation으로만 물어(컴파일
    // classpath 실측 부재) app이 직접 선언 — 런타임엔 이미 전이 존재(Boot 생태계 다른 의존).
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(platform(libs.spring.boot.bom))
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.archunit.junit6)
    // D-6A1-21 — 디스패치 실측(실 임베디드 서버, webEnvironment=RANDOM_PORT)에
    // 필요한 test 전용 신규 좌표(scope.md 문면 밖 최소 추가 — MockMvc 대신 이 둘만으로
    // `@SpringBootTest`+`TestRestTemplate`를 쓴다, evidence에 사유 등재).
    testImplementation(libs.spring.boot.test)
    testImplementation(libs.spring.boot.resttestclient)
    testImplementation(libs.spring.boot.restclient)
}

// 실측: 배포물(`bootJar`)이 kotlin-reflect 없이 나가면 `@ConfigurationProperties` 의 Kotlin 생성자 바인딩이
// `NoClassDefFoundError: kotlin/reflect/jvm/ReflectJvmMapping` 으로 죽어 **앱이 부팅하지 못한다**. 그동안 아무 test 도 이를
// 못 잡은 이유는 test 런타임 classpath 에는 kotlin-reflect 가 이미 있어서다(production 과 test 의 classpath 가 다르다) —
// `BootJarRuntimeClasspathTest` 가 배포물 자체를 열어 잠근다. 함수 50줄 한도 때문에 위 `dependencies {}` 밖 별도 블록이다.
dependencies {
    implementation(libs.kotlin.reflect)
    // D-6A2a-4 — health 를 별도 관리 포트에 내는 production 좌표 둘(카탈로그 주석에 사유).
    implementation(libs.spring.boot.starter.actuator)
    implementation(libs.spring.boot.jdbc)
}

// M6/6E-2c D-6E2C-3 — **보안 하한**(`OPEN-6E2B-DEPENDENCY-BUMP`). Boot 4.1.1 BOM 이 관리하는
// tomcat 11.0.24 · jackson 2.21.5 / 3.1.5 에 수정판 있는 HIGH/CRITICAL 이 걸려 있고 **Boot 4.1.x 는
// 4.1.1 이 최신**이라 BOM 판 올림으로는 닫히지 않는다. 지렛대는 둘뿐이다 — 이 모듈은
// `io.spring.dependency-management` 를 적용하지 않으므로 `extra["tomcat.version"]` 같은 Boot 3 관례가
// **무효**다(실측). jackson 은 가족 전체를 BOM 으로 정렬하고, tomcat 은 세 좌표에 하한만 건다.
// 값은 전부 카탈로그에 있고 아래 `BootJarSecurityFloorTest` 가 **배포물에서** 그 효과를 잰다.
dependencies {
    implementation(platform(libs.jackson2.bom))
    implementation(platform(libs.jackson3.bom))
    constraints {
        implementation(libs.tomcat.embed.core)
        implementation(libs.tomcat.embed.el)
        implementation(libs.tomcat.embed.websocket)
        // chore(2026-10-28) — guava 는 BOM 이 아니라 grpc 가 전이로 끌어온다. 최신 grpc 도 같은
        // 판을 선언하므로 상향 지렛대가 이 하한뿐이다(카탈로그 `guava` 블록에 실측).
        implementation(libs.guava)
    }
}

// sizeGate 의 함수 50줄 축은 `.kts` 람다도 잰다(size-policy.properties, `adapters
// /build.gradle.kts` 주석과 같은 이유). 위 `dependencies {}` 가 추가로 그 상한에
// 닿아, 관련 없는 나머지 배선(corpus 소비 test 전용 project 의존)을 별도 블록으로 나눈다
// — Gradle 은 같은 스크립트 안 `dependencies {}` 를 여러 번 받아 누적 적용한다(내용 변경
// 없음, 크기 축 회피만).
dependencies {
    // 위반 fixture 전용 — 금지 가족을 실제로 컴파일해야 게이트가 그것을 잡는지 잴 수 있다.
    testImplementation(libs.jakarta.persistence)
    testImplementation(libs.jakarta.jms)
    testImplementation(libs.jackson.databind)
    testImplementation(libs.grpc.api)
    testImplementation(libs.protobuf.java)

    // ④(decision 22, D5(d)) — corpus 소비 테스트(conformance runner). shared-kernel
    // 공개 API 만으로 값을 대조한다(testFixtures 는 하네스 게이트 셋을 깨 쓰지 않는다 —
    // `scope.md` 「Phase 3 중 계약 정정」). 위 `implementation(project(":shared-
    // kernel"))`이 이미 test classpath에 전이돼 별도 testImplementation 선언이 중복이라
    // 지운다(`adapters/build.gradle.kts`의 같은 관례 — "testImplementation은 implementation을
    // 상속하므로 중복 금지").
    // license-* corpus 실행자가 qualification 공개 API(`LicenseEligibility.judge` 등)를
    // 직접 부른다. 위 `implementation(project(":qualification"))`이 이미
    // test classpath에 전이돼 별도 testImplementation 선언이 중복이라 지운다(`:strategy`와
    // 같은 관례).
    // base-amount-provenance·floor-shortfall·floor-threshold corpus 실행자가
    // decision 공개 API(`ProvenanceRules.judge`·`measureFloorShortfall` 등)를 직접 부른다.
    // 위 `implementation(project(":decision"))`이 이미 test classpath에
    // 전이돼 별도 testImplementation 선언이 중복이라 지운다(`:qualification`과 같은 관례).
    // strategy-watch·strategy-validation corpus 실행자가 strategy 공개 API
    // (`WatchRules.evaluate`·`validate` 등)를 직접 부른다. 위
    // `implementation(project(":strategy"))`이 이미 전이돼 별도 선언이 중복이라 지운다.
    // koneps-collection corpus 실행자가 procurement 공개 API(`canonicalize`·
    // `resolveAmount`·`decideDetailFetch`·`transition`·`mayOverwrite`·`parseSourceZonedInstant`
    // 등)를 직접 부른다. 위 `implementation(project(":procurement"))`이
    // 이미 전이돼 별도 선언이 중복이라 지운다(27 case 전건 authoritative 승격은
    // 별도 승인 사항이다).
    // manifest.yaml(YAML) 을 읽기 위한 snakeyaml — 카탈로그 좌표는 이미 Boot BOM 관리 하에
    // transitively 해석되던 것을 명시로 올린 것뿐이다(`gradle/libs.versions.toml` 주석 참고).
    testImplementation(libs.snakeyaml)
}

// M16/16B — 계기판 러너가 **출하 경로에서** 관문 문턱 정책 yaml 을 읽는다
// (`SampleGateThresholdFile`). 좌표는 위 test 선언과 같은 것이고 Boot BOM 관리 하에 이미
// 전이로 해석되던 것을 main 쪽에도 명시로 올린다(새 jar 가 아니다). **별도 블록인 이유는 크기
// 축이다** — 위 `dependencies {}` 람다가 이미 50줄 한도에 닿아 있다(이 파일·`adapters
// /build.gradle.kts` 의 기존 관례와 같은 분할).
dependencies {
    implementation(libs.snakeyaml)
}

/**
 * 계약 파일은 **선언된 입력이자 test 가 읽는 좌표**다 — 둘이 갈리면 그 파일만 바뀐 변경에서
 * task 가 UP-TO-DATE 로 건너뛰어 거짓 초록이 난다.
 * 한 자리에서 둘을 함께 선언해 **build script 안에서는** 갈릴 수 없게 한다. 프로퍼티 **이름
 * 문자열**은 읽는 test 쪽에 사본이 남는다 — 갈리면 값이 비어 test 가 즉시 실패하는
 * 방향이라 위험은 없다.
 *
 * 이 helper 는 path sensitivity 를 늘 RELATIVE 로 붙인다. `memberEffects`·`openApiSpec` 은 그
 * 전까지 기본값이었고, 절대 경로가 이미 system property 로 입력에 실려 있어 순효과는 0 이다.
 */
fun Project.settingsFile(path: String): java.io.File = layout.settingsDirectory.file(path).asFile

fun Test.contractInput(
    name: String,
    systemProperty: String,
    file: java.io.File,
) {
    inputs.file(file).withPropertyName(name).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty(systemProperty, file.absolutePath)
}

// 아키텍처 게이트는 조합 지점에서 돈다 — app 의 test runtime classpath 에 아홉 모듈이 모두 있다.
tasks.test {
    // `BootJarRuntimeClasspathTest`·`BootJarSecurityFloorTest` 가 배포물(`app.jar`)을 연다.
    //
    // **`dependsOn` 만으로는 모자란다**(M6/6E-2c 변이 실측): 그것은 순서만 정하고, 배포물의 **내용**은
    // 이 task 의 입력이 아니었다. 그래서 jar 안을 바꿔도 `:app:test` 가 UP-TO-DATE 로 건너뛰고
    // **아무것도 돌지 않은 채 exit 0** 이 난다 — 배포물을 여는 test 둘이 바로 그 입력에 걸려 있는데도.
    // 실측에서 `BOOT-INF/lib` 에 classifier jar 를 끼우고 돌렸더니 31 task 전부 up-to-date 였다.
    // `contractInput` 이 입력 선언과 system property 를 한 자리에서 붙인다(이 파일의 기존 관례).
    dependsOn(tasks.named("bootJar"))
    contractInput(
        "bootJar",
        "bidvector.bootjar",
        layout.buildDirectory
            .file("libs/app.jar")
            .get()
            .asFile,
    )

    contractInput(
        "architecturePolicy",
        "bidvector.architecture.policy",
        settingsFile("config/quality/architecture-policy.properties"),
    )
    // T-D 의 정본은 도출된 후보의 **분류**다 — 같은 목록을 여기 두 벌로 두지 않는다.
    contractInput("memberEffects", "bidvector.member.effects", settingsFile("config/quality/member-effects.properties"))

    // corpus 소비 테스트(`SharedKernelCorpusConformanceTest`)가 manifest 와
    // 그 아래 input/expected fixture 전체를 읽는다. `ArchitecturePolicy.kt` 와 같은
    // `System.getProperty` 주입 관례(조사 §6)를 그대로 쓴다.
    val fixturesRoot = layout.settingsDirectory.dir("fixtures")
    inputs.dir(fixturesRoot).withPropertyName("fixturesRoot")
    systemProperty("bidvector.fixtures.root", fixturesRoot.asFile.absolutePath)
    val fixturesManifest = fixturesRoot.file("manifest.yaml")
    systemProperty("bidvector.fixtures.manifest", fixturesManifest.asFile.absolutePath)

    // rate-unit-003·004·money-basis-001·004(compile-fixture 위임)가 이 디렉터리 안 fixture
    // 가족(negative/positive/mutant-N)의 존재만 확인한다 — 컴파일 실패 자체의 단언은
    // `CompileFailureHarnessTest`(`gate.tests.shared-kernel`)의 몫이다.
    val sharedKernelCompileFixtures = layout.settingsDirectory.dir("shared-kernel/src/test/resources/compile-fixtures")
    inputs.dir(sharedKernelCompileFixtures).withPropertyName("sharedKernelCompileFixtures")
    systemProperty("bidvector.sharedkernel.compile-fixtures", sharedKernelCompileFixtures.asFile.absolutePath)

    // `OpenApiContractTest`가 D-6A1-8 단일 출처 YAML을 읽는다. 같은
    // `System.getProperty` 주입 관례(위 두 항목과 같은 이유 — 상대 경로를 test가 직접
    // 추측하지 않는다).
    contractInput("openApiSpec", "bidvector.openapi.spec", settingsFile("openapi/bidvector-operator-api.yaml"))
}

// M17/17M · Codex r1 ② — 밖의 감시자가 읽는 **필수 갈래 등재본**. 입력으로 선언해야 그 파일이
// 바뀐 날 등식 test 가 다시 돈다(선언하지 않으면 UP-TO-DATE 로 건너뛰고 거짓 초록이 된다).
// **블록을 따로 여는 것은 이 파일의 기존 관례**다(아래 두 블록의 주석과 같은 사유 — 앞 블록의
// 50 줄 축을 건드리지 않는다). 처음에 앞 블록 안에 넣었더니 그 람다가 55 줄이 되어 `sizeGate` 가
// 붉었다.
tasks.test {
    // 이름이 **Spring 설정 prefix 밖**이다(code review r2 LOW-4). `bidvector.public-freshness.*` 는
    // `PublicFreshnessProperties` 의 prefix 라, 그 아래에 하네스 키를 넣으면 `:app:test` 의 **모든**
    // Spring 조립이 그 prefix 밖 키 하나를 보게 된다. 오늘 안전한 이유는 바인딩이 관대하기 때문뿐이고
    // 그것은 설정이 아니라 기본값이다 — 다른 `contractInput` 셋처럼 어느 prefix 와도 겹치지 않게 둔다.
    contractInput(
        "publicFreshnessBranches",
        "bidvector.quality.public-freshness-branches",
        settingsFile("config/quality/public-freshness-branches.txt"),
    )
}

// D-6E2C-3 — 하한의 **효과**를 test 가 잰다. 기대값은 카탈로그 한 자리에서 오고(매직 넘버 금지)
// 실제 값은 배포물 `BOOT-INF/lib` 에서 온다 — 선언이 효과를 냈는지가 그 둘의 일치다. `tasks.test`
// 를 따로 여는 것은 위 블록의 50줄 축을 건드리지 않기 위해서다(이 파일의 기존 관례).
tasks.test {
    systemProperty("bidvector.security.floor.tomcat", libs.versions.tomcat.get())
    systemProperty("bidvector.security.floor.jackson2", libs.versions.jackson2.get())
    systemProperty("bidvector.security.floor.jackson3", libs.versions.jackson3.get())
    systemProperty("bidvector.security.floor.guava", libs.versions.guava.get())
}

// DEC-10(D-DEC10-11) — 개연 밴드의 **값 일치** test 가 Python 백테스트 정책 yaml 을 읽는다. Kotlin 출하 정책과
// `floor.rate_band_*` 가 같아야 한다(사전 등록 실험이라 Python 쪽은 바꾸지 않는다). 경로를 test 가 추측하지
// 않는다 — 위 `contractInput` 넷과 같은 주입 관례다. **블록을 따로 여는 것도 그 관례**다(바로 위 주석 —
// 앞 블록의 50줄 축을 건드리지 않는다).
//
// **v2 를 읽는다**(D-6GRC-3 · D-DEC10-26) — 6G-rc 가 출하 백테스트 정책을 v2 로 세웠고 이 브랜치가
// 나중 머지이므로 경로를 옮기는 쪽이 여기다. Kotlin 이 읽는 것은 `floor.rate_band_*` 둘뿐이고 v2 의
// 두 값이 v1 과 같은 수라 등식은 그대로 선다(값 일치 test 가 그 사실을 잰다 — 추측이 아니다).
tasks.test {
    contractInput(
        "mlBacktestPolicy",
        "bidvector.ml.backtest-policy",
        settingsFile("ml-engine/policy/strategy-backtest-v2.yaml"),
    )
}

// M17/17C(수정 r1 · vr F2·F3) — 신선도 정책의 **처방 대조**가 운영 runbook 원문을 읽는다. 문턱의
// 유도는 수집 unit 의 주기이고 개찰 갈래의 「판정하지 않음」은 성숙 지연 처방이라, 그 둘이 사는
// 자리가 이 문서다. 경로를 test 가 추측하지 않는다 — 위 `contractInput` 들과 같은 주입 관례이고,
// 선언 입력이라 문서를 고치면 그 task 가 다시 돈다(UP-TO-DATE 거짓 초록을 막는다).
tasks.test {
    contractInput("productionRunbook", "bidvector.runbook.production", settingsFile("docs/runbook/m7-7f-production.md"))
}

// 해석만 재면 「호환」을 주장할 수 없다 — 그 버전의 API 로 컴파일되고 JVM 에서 로드되는지는
// 테스트가 잰다. 두 층을 한 명령으로 묶는다.
val compatibilitySmokeTest =
    tasks.register<Test>("compatibilitySmokeTest") {
        group = "verification"
        description = "채택 라이브러리의 대표 API 를 컴파일하고 JVM 에서 로드한다"
        val testSourceSet = sourceSets.getByName("test")
        testClassesDirs = testSourceSet.output.classesDirs
        classpath = testSourceSet.runtimeClasspath
        filter { includeTestsMatching("*BootCompatibilitySmokeTest") }
    }

val compatibilitySmoke =
    tasks.register<CompatibilitySmokeTask>("compatibilitySmoke") {
        group = "verification"
        description = "채택 라이브러리가 Boot 4.x BOM 아래에서 해석·컴파일·로드되는지 잰다"
        dependsOn(compatibilitySmokeTest)
        graphs.add(configurations.named("testRuntimeClasspath").flatMap { it.incoming.resolutionResult.rootComponent })
        expectedModules =
            setOf(
                "org.springframework.boot:spring-boot-starter",
                // D-6A1-16 — 등재하지 않으면 이 의존의 해석·컴파일·로드를 아무도 재지 않는다.
                "org.springframework.boot:spring-boot-starter-web",
                // D-6A2a-4 — 같은 이유. 관리 포트 health 축의 두 좌표.
                "org.springframework.boot:spring-boot-starter-actuator",
                "org.springframework.boot:spring-boot-jdbc",
                // M6/6E-2a P-4 — 등재하지 않으면 풀 좌표의 해석·컴파일·로드를 아무도 재지 않는다.
                "com.zaxxer:HikariCP",
                "com.github.kagkarlsson:db-scheduler",
                "io.github.resilience4j:resilience4j-retry",
                "io.micrometer:micrometer-core",
                "org.flywaydb:flyway-core",
                // M7/7D — 등재하지 않으면 이 의존의 해석·컴파일·로드를 아무도 재지 않는다.
                "at.favre.lib:bcrypt",
                "org.testcontainers:testcontainers-postgresql",
                "com.tngtech.archunit:archunit-junit6",
                // M6/6E-2c D-6E2C-3 — 보안 하한의 좌표. 등재하지 않으면 그 해석을 아무도 재지
                // 않고, 리포트에도 해석된 판이 남지 않는다. **tomcat 은 셋 다 등재한다**(D-6E2C-8) —
                // 하한을 세 좌표에 걸어 놓고 `core` 하나만 등재하면 나머지 둘의 해석은 이 축에서
                // 빠진다(배포물 test 가 재긴 하지만, 그 둘은 다른 층이다).
                "org.apache.tomcat.embed:tomcat-embed-core",
                "org.apache.tomcat.embed:tomcat-embed-el",
                "org.apache.tomcat.embed:tomcat-embed-websocket",
                "com.fasterxml.jackson.core:jackson-databind",
                "tools.jackson.core:jackson-databind",
                // chore(2026-10-28) — 같은 이유로 guava 하한도 등재한다. 이 좌표는 **선언한 자리가
                // 없어**(grpc 전이) 등재하지 않으면 해석이 이 축에서 통째로 빠진다.
                "com.google.guava:guava",
                // 카탈로그가 BOM 을 이기는지 — Boot 4.1.1 BOM 은 kotlin 2.3.21 / jupiter 6.0.3 을 관리한다.
                "org.jetbrains.kotlin:kotlin-stdlib",
                "org.junit.jupiter:junit-jupiter",
            )
        report = layout.buildDirectory.file("reports/compatibility-smoke/resolved-modules.txt")
    }

tasks.named("check") {
    dependsOn(compatibilitySmoke)
}

// M16/16C(계약 갱신 ③) — **gRPC 소켓 전송 구현**. `adapters` 가 grpc 좌표를 `implementation` 으로 물어
// app 런타임에 **API·stub 은 흐르지만 전송 구현은 흐르지 않았다**(그 좌표는 adapters 의 test 의존에만
// 있었다). production 에 채널을 여는 자리가 **0** 이어서 닿지 않은 구멍이고 shadow 가 그 자리를 처음
// 만든다 — 없으면 `ManagedChannelBuilder.forTarget` 이 빈 생성 시점에 provider 부재로 죽는다.
//
// `runtimeOnly` 인 이유: app 의 **컴파일** classpath 에 `io.grpc` 를 들이지 않는다(조립 근이 채널 타입을
// 쥐지 않는 것이 16C 의 설계 — 손잡이가 `adapters.ml` 안에 있다). 그래서 의존 게이트·전송 표면 등재를
// 움직이지 않고 **배포물에만** 더해진다. **BOM 을 함께 거는 이유**(r1 cr A-L5): 이 좌표는 카탈로그에
// 버전 없이 등재돼 있어 앞 판은 **출하 이미지에 들어가는 전송 구현의 버전이 다른 모듈의 선언**에 달려
// 있었다. `platform` 은 제약만 더하고 클래스를 들이지 않으므로 위 설계와 어긋나지 않는다.
//
// 블록을 가른 이유는 위 두 블록과 같다 — sizeGate 의 함수 50 줄 축이 `.kts` 람다도 잰다.
dependencies {
    runtimeOnly(platform(libs.grpc.bom))
    runtimeOnly(libs.grpc.netty.shaded)
    // 조립이 채널을 실제로 여는 자리를 test 가 재려면 같은 구현이 test 런타임에도 있어야 한다.
    testRuntimeOnly(platform(libs.grpc.bom))
    testRuntimeOnly(libs.grpc.netty.shaded)
}
