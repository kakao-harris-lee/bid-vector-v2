package bidvector.adapters.requirement

import bidvector.adapters.architecture.BytecodeConstantPool
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import java.io.File

/**
 * 이 패키지가 참조해도 되는 `bidvector.*` 좌표의 뿌리(M17/17I — `QualificationAdapterDependencyTest`
 * 와 같은 꼴·같은 이유). 판정은 이 파일이 하지 않는다 —
 * [bidvector.adapters.architecture.ScopedBytecodeLayerGateTest] 가 표를 순회하며 한다.
 *
 * 뿌리 넷 + 자기 패키지다. **`bidvector.adapters.persistence` 가 없는 것이 이 축의 주장이다** —
 * 이 패키지는 DB 를 읽지 않는다. 요건을 읽는 것은 `adapters.qualification` 의 저장소이고 이쪽은
 * 그 **포트를 감싸기만** 한다(D-6a). SQL 이 들어오면 층 게이트가 붉어진다.
 */
internal val ALLOWED_ROOTS: Set<String> =
    java.util.Set.copyOf(
        setOf(
            "bidvector.workflow.evaluation",
            "bidvector.workflow.collection",
            "bidvector.qualification",
            "bidvector.procurement",
            "bidvector.sharedkernel",
            "bidvector.adapters.requirement",
        ),
    )

/**
 * **shadow 도 verdict 를 조립하지 않는다**(D-6a). `RecordOnly` 가 내는 「요건 부재」 판정은
 * `LicenseEligibility.judge(DataAbsent, …)` 가 낸 값이고, 이 패키지가 손으로 지은 값이 아니다.
 *
 * 그 차이가 왜 측정 대상인가: 손으로 지으면 「오늘과 같다」가 **문면 주장**이 된다. 커널이 부재
 * 분기의 사유나 봉투 칸을 바꾸는 날, 조립한 값은 조용히 갈리고 등식 test 는 **두 arm 이 같은
 * 조립값을 쓰므로 여전히 초록**이다(등식이 공허해지는 자리다). 커널에서 받으면 그 길이 없다.
 *
 * 술어는 `adapters.qualification` 축이 쓰는 것과 **같은 마커**다 — `LicenseVerdict$` 는 subtype 의
 * 내부 이름 접두라 생성(`Uncertain(...)`)도 읽기(`is LicenseVerdict.Eligible`)도 함께 걸린다.
 * 이 패키지는 verdict 를 **나르기만** 한다(`!=` 비교는 `Intrinsics.areEqual` 이라 좌표를 남기지 않는다).
 */
private const val LICENSE_VERDICT_SUBTYPE_MARKER = "LicenseVerdict\$"

/** 커널 판정 함수의 이름 — 부재 단언이 「면허 로직이 아예 없다」로도 만족되는 공허를 막는다. */
private const val LICENSE_KERNEL_MARKER = "LicenseEligibility"

class RequirementAdapterDependencyTest {
    @Test
    fun `이 패키지의 컴파일된 클래스는 LicenseVerdict 를 나르기만 한다 — subtype 좌표 0`() {
        packageClassFiles().forEach { classFile ->
            withClue("LicenseVerdict subtype 좌표 위반: ${classFile.name}") {
                BytecodeConstantPool.bodyOf(classFile) shouldNotContain LICENSE_VERDICT_SUBTYPE_MARKER
            }
        }
    }

    @Test
    fun `이 패키지는 커널 판정 함수를 실제로 참조한다 — 부재 단언의 비공허`() {
        val bodies = packageClassFiles().map(BytecodeConstantPool::bodyOf)

        bodies.filter { it.contains(LICENSE_KERNEL_MARKER) }.shouldNotBeEmpty()
    }

    @Test
    fun `subtype 좌표 어휘가 있으면 부재 단언이 실패한다 — 양성 대조`() {
        val planted = "  #31 = Class  #44  // bidvector/qualification/LicenseVerdict\$Uncertain"

        shouldThrow<AssertionError> { planted shouldNotContain LICENSE_VERDICT_SUBTYPE_MARKER }
        shouldThrow<AssertionError> { planted shouldContain LICENSE_KERNEL_MARKER }
    }
}

private fun packageClassFiles(): List<File> {
    val root = File("build/classes/kotlin/main/bidvector/adapters/requirement")
    check(root.isDirectory) { "빌드 산출물을 찾지 못했다: ${root.absolutePath} — :adapters:compileKotlin 선행 필요" }
    val classFiles = BytecodeConstantPool.classFilesUnder(root)
    check(classFiles.isNotEmpty()) { "class 파일이 없다: ${root.absolutePath} — 빈 디렉터리를 「위반 없음」으로 읽지 않는다" }
    return classFiles
}
