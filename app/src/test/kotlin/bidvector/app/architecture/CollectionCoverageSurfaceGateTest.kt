package bidvector.app.architecture

import bidvector.procurement.CollectionCoveragePort
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * M17/17C D-6 — `collection_run` 을 읽는 **출하 자리가 하나**다.
 *
 * 왜 게이트인가: 이 표의 첫 읽기 경로이고, 뒤따르는 운영 경보(17K)와 공개 투영(17M)이 같은
 * 사실을 보여야 한다. 그 둘이 자기 질의를 새로 지으면 「성공」의 뜻이 자리마다 갈리고(잘림을
 * 세는가, 한도 소진을 세는가) 세 화면이 다른 날짜를 말한다. 문서로 적어 둔 약속은 다음 레인이
 * 읽지 않을 수 있으므로 **구현 집합의 등식**으로 적는다 — 둘째 구현을 만들면 이 test 가 멈춘다.
 *
 * 재는 것은 「문자열이 있는가」가 아니라 **타입 계층**이다(바이트코드에서 읽는다) — 이름을
 * 바꾸거나 주석을 고쳐 우회할 수 없고, 우회하려면 port 를 구현하지 않아야 한다. 그러면 조립이
 * 그 클래스를 빈으로 꽂을 수 없다(`DataFreshnessWiring` 의 반환형이 port 다).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CollectionCoverageSurfaceGateTest {
    private val policy = ArchitecturePolicy.load()

    private val production: JavaClasses =
        ClassFileImporter()
            .withImportOption(ImportOption.DoNotIncludeTests())
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TEST_FIXTURES)
            .importPackages(policy.packageRoot)

    /** test 까지 담은 같은 루트 — 아래 양성 대조가 추출기를 **같은 축에서** 잰다. */
    private val withTests: JavaClasses = ClassFileImporter().importPackages(policy.packageRoot)

    private fun implementationsIn(classes: JavaClasses): Set<String> =
        classes
            .filter { candidate -> candidate.implementsCoveragePort() }
            .map { candidate -> candidate.name }
            .toSet()

    private fun JavaClass.implementsCoveragePort(): Boolean =
        !isInterface &&
            allRawInterfaces.any { one -> one.name == CollectionCoveragePort::class.java.name }

    @Test
    fun `수집 덮임 port 의 출하 구현은 Jdbc 하나다`() {
        implementationsIn(production) shouldBe setOf("bidvector.adapters.persistence.JdbcCollectionCoverage")
    }

    /**
     * 양성 대조 — 추출기가 **구현을 실제로 집는가**. test 루트에는 표면 test 의 이중체
     * (`MovableCollectionCoverage`)가 있으므로, 같은 추출기를 그 루트에 돌리면 출하 집합보다
     * 커야 한다. 커지지 않는다면 위의 등식은 「아무것도 못 보는 추출기」가 낸 초록이다.
     *
     * 수를 손으로 적지 않는다 — 두 집합의 **포함과 차집합 비공허**로만 센다(이중체가 늘어도
     * 이 단언은 그대로 살아 있다).
     */
    @Test
    fun `추출기는 test 이중체까지 집는다 — 빈 추출이 내는 초록이 아니다`() {
        val all = implementationsIn(withTests)
        val shipped = implementationsIn(production)

        (shipped - all) shouldBe emptySet()
        (all - shipped).shouldNotBeEmpty()
    }
}
