package bidvector.app.wiring

import bidvector.adapters.persistence.ReleaseIdentifier
import bidvector.app.collection.OpeningPromotionRunner
import bidvector.workflow.collection.PromoteOpeningResultsUseCase
import bidvector.workflow.strategy.Clock
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.postgresql.ds.PGSimpleDataSource
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.test.util.TestPropertyValues
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import java.nio.file.Files
import java.time.Instant
import java.util.function.Supplier
import javax.sql.DataSource

/** M9/OPS-10 — 배선 test 가 꽂는 릴리스 식별자(값은 중요하지 않고 **있다는 사실**이 중요하다). */
private val WIRING_TEST_RELEASE = ReleaseIdentifier("wiring-test-release")

private const val CANONICAL_OPENING_REPOSITORY = "bidvector.adapters.persistence.JdbcOpeningResultRepository"
private const val OPENING_RAW_AXIS_SOURCE = "bidvector.adapters.persistence.JdbcOpeningRawAxisSource"
private const val PROMOTION_WIRING = "bidvector.app.wiring.OpeningPromotionWiring"

/**
 * M16/16C — canonical 개찰 저장소를 **읽기 위해** 짓는 둘째 자리. shadow 의 표본 조회
 * (`JdbcCompetitionSampleSource`)가 공고·개찰 저장소를 **포트로** 받고(그 패키지는
 * `adapters.persistence` 를 참조할 수 없다 — 그 KDoc 의 경계), 그 구현을 내는 공유 빈이 이
 * 저장소에 없어서 조립 근이 직접 짓는다.
 */
private const val ML_SHADOW_WIRING = "bidvector.app.wiring.MlShadowWiring"

/** 쓰기 메서드 — 이 축이 지키려는 것은 「규율 밖 쓰기 0」이고 그 쓰기의 이름이 이것이다. */
private const val CANONICAL_WRITE_METHOD = "persist"

/**
 * shadow 경로 — **어댑터 패키지 전부와 조립 클래스 하나**다(계약 갱신 ④ 의 문면). 조립을 넣는
 * 이유: 저장소를 **짓는 자리**가 거기이므로 쓰기를 부를 수 있는 가장 짧은 우회(짓고 바로 부르는
 * 한 줄)도 거기다. `app.wiring` **패키지 전체**로 넓히지 않는다 — 그러면 shadow 와 무관한 배선이
 * 언젠가 정당하게 그 쓰기를 부를 때 이 단언이 **다른 이유로** 붉어진다.
 */
private const val ML_ADAPTER_PACKAGE = "bidvector.adapters.ml"

/** 포트 둘 — 구현이 아니라 **포트** 가 호출 지점의 owner 다(어댑터는 포트로 받는다). */
private val REPOSITORY_PORTS =
    setOf(
        "bidvector.procurement.NoticeRepository",
        "bidvector.procurement.OpeningResultRepository",
    )

/**
 * M7/7C⑤-0 — 승격 배선의 켜짐 조건과 **생성 자리 등식**.
 *
 * ① canonical 개찰 저장소를 **production 에서 만드는 자리가 이 배선 하나**다. 이 slice 전까지 그
 * 집합은 **비어 있었다**(V4·V5 의 슬롯에 쓰기 경로가 없었다 — 7C⑤ checklist §0.1 실측). 등식으로
 * 두는 이유: 둘째 자리가 생기면 「개찰 결과를 쓰는 곳」이 둘이 되고, 걷기 선택 규율을 지나지 않는
 * 쓰기가 조용히 생길 수 있다.
 * ② 읽기 어댑터도 같은 자리에서만 선다.
 * ③ 러너는 `bidvector.opening-promote.mode=once` 일 때만 빈이다 — 속성이 없으면 이 설정이 기여하는
 * 빈이 **하나도 없다**(끄는 법이 그 한 줄이다, rollback).
 */
class OpeningPromotionWiringTest {
    private fun productionClasses() =
        ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("bidvector")

    private fun constructorCallersOf(target: String): List<String> =
        productionClasses()
            .flatMap { clazz -> clazz.constructorCallsFromSelf }
            .filter { call -> call.targetOwner.name == target }
            .map { call -> call.originOwner.name }
            .distinct()
            .sorted()

    /**
     * **M16/16C — 등식이 둘로 넓어졌고, 그 대신 쓰기 부재를 측정한다.**
     *
     * 이 축이 지키려던 것은 「개찰 결과를 **쓰는** 곳이 둘이 되지 않는다」다(위 ① 의 사유). shadow
     * 는 그 저장소를 **읽기 위해** 짓는다 — 표본 조회 어댑터가 복원 경로를 복제하지 않고 그 포트의
     * `find` 를 재사용하기 때문이고(그 KDoc), 그 포트에 `persist` 가 함께 있어서 생성 자리가 둘이
     * 됐다. 자리 수만 늘리면 그 사유가 비는 자리가 되므로 **아래 test 가 그 구멍을 메운다**:
     * shadow 쪽 패키지의 어느 클래스도 그 쓰기를 부르지 않는다.
     *
     * 그래서 이 slice 뒤의 보장은 앞보다 **좁지 않다** — 「생성 자리 하나」에서 「생성 자리 둘 ·
     * 그중 하나는 쓰기 호출 0」으로 옮겼고, 뒤쪽이 재는 것이 원래의 사유에 더 가깝다.
     */
    @Test
    fun `canonical 개찰 저장소를 만드는 production 자리는 승격 배선과 shadow 배선 둘이다`() {
        constructorCallersOf(CANONICAL_OPENING_REPOSITORY) shouldContainExactly
            listOf(ML_SHADOW_WIRING, PROMOTION_WIRING)
    }

    /**
     * M16/16C — **쓰기 부재의 측정**. 위 등식이 연 것은 「읽기 위해 짓는 자리」뿐이고, 그 자리에서
     * 넘어간 객체로 쓰기를 부르는 코드는 **없다**. 술어는 이름 열거가 아니라 **호출 지점**이다 —
     * `adapters.ml` 의 어느 클래스도 공고·개찰 저장소의 `persist` 를 부르지 않는다.
     *
     * 비공허성: 같은 술어로 `find` 를 세면 **0 이 아니다**(표본 복원이 그것을 부른다). 그 쌍이
     * 「술어가 아무것도 보지 못해 조용한 것」과 「정말 쓰기가 없는 것」을 가른다.
     */
    @Test
    fun `shadow 패키지는 개찰·공고 저장소의 쓰기를 부르지 않는다 — 읽기는 부른다`() {
        val writes = callsFromMlPackage(CANONICAL_WRITE_METHOD)
        val reads = callsFromMlPackage("find")

        writes.shouldBeEmpty()
        reads.shouldNotBeEmpty()
    }

    private fun callsFromMlPackage(methodName: String): List<String> =
        productionClasses()
            .filter { clazz -> clazz.packageName == ML_ADAPTER_PACKAGE || clazz.name == ML_SHADOW_WIRING }
            .flatMap { clazz -> clazz.methodCallsFromSelf }
            .filter { call -> call.target.name == methodName }
            .filter { call -> call.targetOwner.name in REPOSITORY_PORTS }
            .map { call -> "${call.originOwner.name}#${call.target.name}" }
            .distinct()
            .sorted()

    @Test
    fun `개찰 원문 읽기 어댑터를 만드는 production 자리도 승격 배선 하나다`() {
        constructorCallersOf(OPENING_RAW_AXIS_SOURCE) shouldContainExactly listOf(PROMOTION_WIRING)
    }

    @Test
    fun `mode 속성이 없으면 승격 배선은 빈을 하나도 기여하지 않는다`() {
        val context = AnnotationConfigApplicationContext()
        context.registerBean(Clock::class.java, Supplier { Clock { Instant.EPOCH } })
        context.register(OpeningPromotionWiring::class.java)
        context.refresh()

        context.use {
            it.getBeansOfType(ApplicationRunner::class.java).keys.shouldBeEmpty()
            it
                .getBeanNamesForType(Any::class.java)
                .filter { name -> name.startsWith("openingPromotion") || name.startsWith("promoteOpening") }
                .shouldBeEmpty()
        }
    }

    @Test
    fun `mode 속성이 켜지면 러너와 use case 가 선다`() {
        val runStateDir = Files.createTempDirectory("7c5p-promote-run-state")
        val context = AnnotationConfigApplicationContext()
        TestPropertyValues
            .of(
                "bidvector.opening-promote.mode=once",
                "bidvector.opening-promote.run-state-dir=$runStateDir",
                "bidvector.opening-promote.reference-date=2026-10-23",
            ).applyTo(context)
        context.registerBean(Clock::class.java, Supplier { Clock { Instant.EPOCH } })
        // 연결하지 않는다 — 배선은 조립만 하고 질의는 러너가 돌린다(형제 배선 test 의 같은 관례).
        context.registerBean(DataSource::class.java, Supplier { unconnectedDataSource() })
        // M9/OPS-10 — 행을 쓰는 조립은 릴리스 식별자를 요구한다(출하는 `ReleaseWiring` 이 낸다).
        context.registerBean(ReleaseIdentifier::class.java, Supplier { WIRING_TEST_RELEASE })
        context.register(OpeningPromotionWiring::class.java)
        context.refresh()

        context.use {
            it.getBeansOfType(ApplicationRunner::class.java).values.map { bean -> bean::class.java.name } shouldBe
                listOf(OpeningPromotionRunner::class.java.name)
            it.getBean(PromoteOpeningResultsUseCase::class.java)
        }
    }

    private fun unconnectedDataSource(): DataSource =
        PGSimpleDataSource().apply {
            setURL("jdbc:postgresql://127.0.0.1:1/none")
            user = "none"
            password = "none"
        }
}
