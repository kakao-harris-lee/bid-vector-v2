package bidvector.app.packaging

import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.io.File
import java.util.jar.JarFile

/**
 * **배포물의 판이 선언과 맞는가**(D-6E2C-3).
 *
 * 주장이 두 종류이고 둘 다 **출하되는 바이트**(`bootJar` 의 `BOOT-INF/lib`)에서 읽는다 — 선언은
 * 자기가 해석에 효과를 냈는지 말해 주지 않는다. 이 모듈이 `io.spring.dependency-management` 를
 * 적용하지 않아 Boot 3 의 BOM 속성 덮어쓰기 관례가 통째로 무효인 것이 그 예다(실측 — 형태는
 * 멀쩡한데 아무것도 바뀌지 않는다).
 *
 * ⓐ **하한의 효과** — guava 는 선언한 자리가 없어 `constraints` 하한이 유일한 지렛대다. 기대값은
 *    카탈로그가 빌드 스크립트를 통해 넘기므로 값이 두 자리에 살지 않는다.
 * ⓑ **가족의 정렬** — tomcat·jackson 의 판은 Boot BOM 이 관리한다. 기대값의 출처가 **배포물 자신**
 *    이라 이 축이 막는 것은 **빌드 선언의 부분 편집이 만든 어긋난 가족**이다. 가족**째** 움직이는
 *    편집은 막지 않고, 부분 편집 가운데도 막지 못하는 꼴이 있다 — 어느 것이 그 꼴인지는 각 test 의
 *    「안 재는 것」이 든다. 그 축은 취약점 게이트의 몫이고, 두 게이트가 **짝으로만** 닫힌다.
 */
class BootJarSecurityFloorTest {
    private val bootJar =
        File(System.getProperty("bidvector.bootjar") ?: error("시스템 속성 'bidvector.bootjar' 가 없다 — 빌드가 배포물 경로를 넘긴다"))

    private fun floor(name: String): String =
        System.getProperty("bidvector.security.floor.$name")
            ?: error("시스템 속성 'bidvector.security.floor.$name' 가 없다 — 빌드가 카탈로그 값을 넘긴다")

    /** 판의 모양. 숫자로 시작하고, 그 뒤로는 판에 쓰이는 문자만 온다(classifier·타임스탬프 스냅숏 포함). */
    private val versionShape = Regex("""^\d[A-Za-z0-9.+_-]*$""")

    private fun bundledJarNames(): List<String> =
        JarFile(bootJar).use { jar ->
            jar
                .entries()
                .asSequence()
                .map { it.name }
                .filter { it.startsWith("BOOT-INF/lib/") && it.endsWith(".jar") }
                .map { it.substringAfterLast('/') }
                .toList()
        }

    /**
     * 그 좌표로 실린 사본의 판 집합.
     *
     * **이름을 정규식으로 쪼개지 않고, 대상 접두로 고른 뒤 나머지를 판으로 읽는다.** 탐욕 정규식으로
     * 쪼개면 `jackson-core-2.21.5-1.jar` 가 좌표 `jackson-core-2.21.5`·판 `1` 로 **분해에 성공**해 버려서,
     * 대상과 좌표가 다르다는 이유로 조용히 빠진다 — 어긋난 사본인데 초록이다. 접두로 고르면 그 이름은
     * 판 `2.21.5-1` 로 읽혀 비교 집합에 들어온다.
     *
     * 나머지가 **숫자로 시작하지 않으면** 그것은 이 좌표의 판이 아니라 **다른 좌표**다
     * (`jackson-core-utils-1.0.jar` → `utils-1.0`). 그런 이름은 대상이 아니므로 버린다 — 오탐을 만들지
     * 않는다. 숫자로 시작하는데 판 모양을 벗어나는 이름만 **판독 실패**로 끊는다(조용히 버리면 아래
     * 단언들이 그 이름 위에서 거짓이 된다).
     */
    private fun versionsOf(
        artifact: String,
        names: List<String>,
    ): Set<String> {
        val prefix = "$artifact-"
        val unreadable =
            names
                .filter { it.startsWith(prefix) }
                .map { it.removePrefix(prefix).removeSuffix(".jar") }
                .filter { it.first().isDigit() && !versionShape.matches(it) }
        withClue("$artifact: 판으로 읽히지 않는 꼬리가 있다 — 읽지 못하면 하한을 잴 수 없다: $unreadable") {
            unreadable.shouldBeEmpty()
        }
        // **좌표는 `splitArtifactVersion` 으로 정확히 맞춘다.** 접두 일치만 쓰면 `jackson-core-2` 처럼
        // 접두를 삼키는 다른 좌표가 이 집합에 섞인다.
        return names
            .mapNotNull(::splitArtifactVersion)
            .filter { it.first == artifact }
            .map { it.second }
            .toSet()
    }

    /**
     * **셋이 한 판으로 정렬돼 있는가**. 기대값을 카탈로그가 아니라 배포물에서 가져오므로 가족째
     * 올라가고 내려가는 것은 통과하고(그 축은 취약점 게이트가 진다) **갈라지는 것만** 붉는다.
     *
     * 좌표마다 판이 **정확히 하나**여야 한다 — 원소 0 은 그 좌표가 통째로 빠졌다는 뜻이고, 서블릿
     * 컨테이너의 세 조각 가운데 하나가 사라지는 해석은 정렬이 아니라 배선이 깨진 신호다. 그 가지가
     * 없으면 셋이 **모두** 빠진 배포물이 「집합 하나」로 통과한다.
     *
     * 안 재는 것(알려진 제한): 셋이 **함께** 움직임 · 넷째 `tomcat-embed-*` 좌표가 생기는 것(이름 열거).
     */
    @Test
    fun `배포물의 tomcat-embed 세 좌표가 한 판으로 정렬돼 있다`() {
        val names = bundledJarNames()
        withClue("배포물의 BOOT-INF/lib 가 비어 있다 — 빈 목록 위의 '위반 0' 은 공허하다") {
            names.shouldNotBeEmpty()
        }
        val perArtifact =
            listOf("tomcat-embed-core", "tomcat-embed-el", "tomcat-embed-websocket")
                .associateWith { versionsOf(it, names) }
        perArtifact.forEach { (artifact, versions) ->
            withClue("$artifact: 실린 판이 정확히 하나가 아니다 — $versions") { versions shouldHaveSize 1 }
        }
        withClue("tomcat-embed 세 좌표의 판이 갈렸다 — $perArtifact") {
            perArtifact.values.toSet() shouldHaveSize 1
        }
    }

    /**
     * **guava 는 선언한 자리가 없는 좌표다**(chore 2026-10-28, `CVE-2026-102554`).
     *
     * grpc 가 전이로 끌어오고(`grpc-api`·`grpc-core`·`grpc-util` 이 `33.6.0-android` 를 선언 → Gradle
     * 변이체 선택이 그 모듈에서 `-jre` jar 를 고른다) **최신 grpc 도 같은 판을 선언**하므로 상향
     * 지렛대가 `constraints` 하한뿐이다.
     *
     * **기대는 카탈로그 값과의 집합 등식이다** — 여기만 기대값이 배포물 밖에서 온다. 좌표가 통째로
     * 빠지면 RED 다: guava 는 grpc 가 요구하므로 사라지는 해석은 상향이 아니라 배선이 깨진 신호다.
     * 하한보다 **높은** 판이 실리는 것도 RED 이고, 그때 할 일은 이 하한을 치우는 것이다 — 조용히
     * 통과시키면 무력해진 선언이 남는다.
     */
    @Test
    fun `배포물의 guava 가 보안 하한 판이다`() {
        val names = bundledJarNames()
        withClue("배포물의 BOOT-INF/lib 가 비어 있다 — 빈 목록 위의 '위반 0' 은 공허하다") {
            names.shouldNotBeEmpty()
        }
        withClue("guava") { versionsOf("guava", names) shouldBe setOf(floor("guava")) }
    }

    /**
     * **jackson 은 세 축으로 잰다**(D-6E2C-8 · 계약 갱신 ①). 기호는 이 메서드 안에서만 쓴다 —
     * 클래스 KDoc 의 ⓐⓑ 는 다른 갈래(하한 ↔ 정렬)다.
     *
     * ① **major 마다 판이 하나**다(`jackson-core`·`jackson-databind`). 어느 major 가 실리는지는 묶지
     *    않는다 — Jackson 3 수렴은 바람직한 변화다.
     * ② **`databind` 의 판 집합 ⊆ `core` 의 판 집합**이다. 둘은 `core` 의 API 로 묶여 있어 한쪽만
     *    움직이는 편집이 어긋남의 전형이다. 부분집합이라 `databind` 가 통째로 빠지는 것은 허용하고
     *    (`core` 만 남는 해석), `core` 가 없는데 `databind` 가 있으면 ⊄ 로 붉는다. 둘 다 없어도
     *    붉는다 — 기준 없는 「어긋남 0」은 공허하다.
     * ③ **그 밖의 가족 원소**(`jackson-dataformat-yaml` 등)는 **같은 major 의 실린 `core` 판과 같아야
     *    한다**. 대조를 `major.minor.` 라인으로 좁히면 minor 를 옮기는 편집이 「라인 밖」으로 빠져나가
     *    초록이었다. 가족을 가르는 것은 **일부만 낮은 판으로 묶는** 편집이다 — 하한을 얹어 **올리는**
     *    편집은 가족이 함께 올라가 정렬된 채 초록이다(실측).
     *
     * **대상 밖은 둘뿐이고 통과 회차에도 출력에 나열한다**(실패 문면에만 적으면 초록인 회차에서 조용히
     * 사라져 「무엇을 안 쟀는가」가 보이지 않는다).
     *  - 그 major 의 `core` 가 실리지 않은 원소 — 견줄 기준이 없다.
     *  - **판이 두 토막**인 원소. BOM 이 `jackson-annotations` 를 `2.21` 처럼 독자 체계로 핀한다(실측).
     *    가르는 것은 **토막 수**이지 문자열 접두가 아니다 — `2.21` 은 `2.21.9` 의 접두라 접두로는 둘이
     *    갈리지 않는다.
     *
     * 안 재는 것(알려진 제한): 가족 **전체**가 함께 움직임(하향·`-1` 꼬리) · 선언하지 않은 major 의
     * 사본이 `core` **단독으로, 또는 `databind` 와 짝으로** 더해짐 · 한 major 에서 `databind` 만 빠짐 ·
     * 위 대상 밖 둘. 그 축은 취약점 게이트가 진다 — 그 jar 에 CVE 가 나면 스캔이 붉어진다.
     *
     * 거꾸로 **정당한 배포물이 붉는 자리도 있다**(오늘 배포물에는 없다 — 상류의 네 토막 수정판 등).
     * 열거와 그날 할 일은 scope.md 「알려진 제한」이 든다.
     */
    @Test
    fun `배포물의 jackson 가족이 한 판으로 정렬돼 있다`() {
        val names = bundledJarNames()
        withClue("배포물의 BOOT-INF/lib 가 비어 있다 — 빈 목록 위의 '위반 0' 은 공허하다") {
            names.shouldNotBeEmpty()
        }
        val core = versionsOf("jackson-core", names)
        val databind = versionsOf("jackson-databind", names)
        withClue("jackson-core·jackson-databind 가 둘 다 없다 — 정렬의 기준이 없으면 '어긋남 0' 은 공허하다") {
            (core + databind).shouldNotBeEmpty()
        }

        mapOf("jackson-core" to core, "jackson-databind" to databind).forEach { (artifact, versions) ->
            versions.groupBy(::majorOf).forEach { (major, perMajor) ->
                withClue("$artifact: major $major 에 판이 둘 이상 실렸다 — $perMajor") { perMajor shouldHaveSize 1 }
            }
        }
        withClue(
            "jackson-databind 의 판이 jackson-core 와 갈렸다 — core $core · databind $databind. " +
                "상류가 한쪽만 수정판(네 토막)을 냈으면 이 test 를 함께 고친다",
        ) {
            (databind - core).shouldBeEmpty()
        }

        val coreByMajor = core.associateBy(::majorOf)
        val offTarget = mutableListOf<String>()
        names
            .filter { it.startsWith("jackson-") }
            .mapNotNull { name -> splitArtifactVersion(name)?.let { name to it } }
            .filterNot { (_, split) -> split.first == "jackson-core" || split.first == "jackson-databind" }
            .forEach { (name, split) ->
                val expected = coreByMajor[majorOf(split.second)]
                if (expected == null || segmentCount(split.second) < 3) {
                    offTarget += name
                } else {
                    withClue("$name: 같은 major 의 jackson-core 는 $expected 다") { split.second shouldBe expected }
                }
            }
        println("[BootJarSecurityFloorTest] 대상 밖 jackson 가족 원소(이 test 가 재지 않는다 — 취약점 게이트가 진다): $offTarget")
    }

    /** `2.21.9` → `2`. */
    private fun majorOf(version: String): String = version.substringBefore('.')

    /** `.` 으로 센 토막 수 — `2.21` 은 둘, `2.21.9` 와 `2.21.9-1` 은 셋이다. */
    private fun segmentCount(version: String): Int = version.split('.').size

    /**
     * `jackson-dataformat-yaml-2.21.7.jar` → (`jackson-dataformat-yaml`, `2.21.7`).
     * **숫자로 시작하는 첫 토큰부터가 판**이다 — 그래서 `jackson-core-2.21.5-1.jar` 는 판 `2.21.5-1`(좌표
     * `jackson-core`)로 읽히고, 탐욕 정규식처럼 좌표 `jackson-core-2.21.5`·판 `1` 로 오분해되지 않는다.
     */
    private fun splitArtifactVersion(jarName: String): Pair<String, String>? {
        val tokens = jarName.removeSuffix(".jar").split('-')
        val versionAt =
            tokens.indices.firstOrNull { it > 0 && tokens[it].firstOrNull()?.isDigit() == true }
                ?: return null
        return tokens.take(versionAt).joinToString("-") to tokens.drop(versionAt).joinToString("-")
    }
}
