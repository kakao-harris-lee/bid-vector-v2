package bidvector.app.wiring

import bidvector.adapters.persistence.JdbcNoticeReader
import bidvector.adapters.persistence.JdbcOpeningResultReader
import bidvector.procurement.NoticeReader
import bidvector.procurement.NoticeRepository
import bidvector.procurement.OpeningResultReader
import bidvector.procurement.OpeningResultRepository
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * **읽기 타입에 쓰기 멤버가 없다**(M16/16C 계약 갱신 ⑤) — shadow 가 canonical 저장소에 쓰지
 * 않는다는 것을 **호출 꼴이 아니라 타입**으로 잰다.
 *
 * ## 왜 호출 꼴을 세지 않는가
 *
 * 앞 판(갱신 ④)은 「shadow 경로의 어느 클래스도 `persist` 를 부르지 않는다」를 호출 지점으로
 * 쟀고 그 셈은 닫히지 않았다 — verifier 와 code-reviewer 가 독립으로 세 갈래를 뚫었다: 구체 타입
 * 수신자(배선이 자기가 지은 저장소로 직접 호출) · 합성 클래스(`::persist` 참조) · 다른 모듈의
 * 도우미 경유. 호출 분석을 넓히는 것은 같은 부류(열거)의 처방이라 **구성을 바꿨다**: 넘기는 타입에
 * 쓰기 멤버가 **없다**. 그러면 부를 멤버가 없고, 그것은 호출 분석이 아니라 **컴파일**이 진다.
 *
 * ## 세 단언이 함께 그 성질을 잡는다
 *
 * ① **쓰기 멤버 ∩ 읽기 타입 멤버 = ∅** — 쓰기 멤버 집합은 이름 열거가 아니라 **저장소 port 의
 *   멤버에서 읽기 port 의 멤버를 뺀 것**이다(그래서 저장소에 넷째 쓰기가 생겨도 자동으로 든다).
 * ② **읽기 port 멤버 수 래칫** — ① 만으로는 「읽기 port 에 쓰기를 더하는」 편집이 조용하다(그 멤버가
 *   빼는 쪽에 들어가 교집합이 비게 된다). 수를 고정하면 그 편집이 **결정을 강제**한다(면제 계수
 *   래칫과 같은 관용구).
 * ③ **읽기 전용 구현은 저장소 port 가 아니다** — `isAssignableTo` 로 잰다. 구현이 저장소 port 를
 *   잇는 날 ①·② 가 그대로여도 쓰기 능력이 돌아오고, 그 자리를 이 줄이 잡는다.
 *
 * 비공허성: 쓰기 멤버 집합이 **비어 있지 않음**을 같은 자리에서 잰다 — 비면 ① 이 공허하다.
 */
class CanonicalReadOnlyTypeTest {
    @Test
    fun `쓰기 멤버와 읽기 타입의 멤버는 교집합이 없다`() {
        val openingWrites = writeMembersOf(OpeningResultRepository::class.java, OpeningResultReader::class.java)
        val noticeWrites = writeMembersOf(NoticeRepository::class.java, NoticeReader::class.java)

        // 비공허성 — 쓰기 멤버가 0 이면 아래 교집합은 아무것도 말하지 않는다.
        openingWrites.shouldNotBeEmpty()
        noticeWrites.shouldNotBeEmpty()

        openingWrites.intersect(membersOf(OpeningResultReader::class.java)).shouldBeEmpty()
        openingWrites.intersect(membersOf(JdbcOpeningResultReader::class.java)).shouldBeEmpty()
        noticeWrites.intersect(membersOf(NoticeReader::class.java)).shouldBeEmpty()
        noticeWrites.intersect(membersOf(JdbcNoticeReader::class.java)).shouldBeEmpty()
    }

    /**
     * 읽기 port 의 멤버 수를 고정한다 — 늘면 **그 멤버가 읽기인가**를 결정해야 한다. 그 결정 없이
     * 지나가는 길을 막는 것이 이 줄의 전부다(값 자체가 축이 아니다).
     */
    @Test
    fun `읽기 port 의 멤버 수가 고정이다`() {
        membersOf(OpeningResultReader::class.java).size shouldBe READ_PORT_MEMBER_COUNT
        membersOf(NoticeReader::class.java).size shouldBe READ_PORT_MEMBER_COUNT
    }

    /**
     * **구현에도 래칫**(r2 vr R2-F3). ① 은 저장소의 쓰기 **시그니처와 같은 이름·인자**만 찾으므로
     * `JdbcNoticeReader.writer(): NoticeRepository` 처럼 **다른 이름으로 쓰기 능력을 내주는** 멤버는
     * 초록이었다. 구현의 공개 멤버 집합을 읽기 port 의 집합과 **같다**고 못 박으면 그 길이 막힌다 —
     * 멤버가 하나 늘면 「그것이 읽기인가」를 결정해야 한다.
     *
     * 집합 등식이라 ②(수 래칫)보다 강하다: 이름이 바뀌어도 붉다.
     */
    @Test
    fun `읽기 전용 구현의 공개 멤버 집합은 읽기 port 와 같다`() {
        membersOf(JdbcNoticeReader::class.java) shouldBe membersOf(NoticeReader::class.java)
        membersOf(JdbcOpeningResultReader::class.java) shouldBe membersOf(OpeningResultReader::class.java)
        // 비공허성 — 그 집합이 비어 있지 않다(비면 위 두 등식이 공허하다).
        membersOf(JdbcNoticeReader::class.java).shouldNotBeEmpty()
    }

    /**
     * **공고 축의 배선 층 받침**(r2 vr R2-F1 · cr A2-L2). 개찰 쪽은 7C⑤ 등식이 받치는데 공고 쪽은
     * `JdbcNoticeRepository` **생성 자리**를 재는 것이 없었다. 그래서 shadow 배선이 읽기 구현 대신
     * 저장소를 지어 넘기고 `adapters.ml` 이 `as?` 로 되돌려 쓰는 길(VR-N)이 **모든 게이트에서
     * 초록**이었다 — 타입으로 좁힌 ①~③ 은 「무엇을 넘겼는가」를 보지 못한다.
     *
     * 꼴은 7C⑤ 와 같다: production 생성 자리 **집합 등식**. 수집 배선 하나다. shadow 배선이 거기
     * 들면 붉고, 그 사실이 「shadow 는 쓰기 가능한 저장소를 **받지 않는다**」의 배선 층 증인이다.
     */
    @Test
    fun `canonical 공고 저장소를 만드는 production 자리는 수집 배선 하나다`() {
        constructorCallersOf(CANONICAL_NOTICE_REPOSITORY) shouldContainExactly listOf(COLLECTION_WIRING)
    }

    @Test
    fun `읽기 전용 구현은 저장소 port 를 잇지 않는다`() {
        OpeningResultRepository::class.java.isAssignableFrom(JdbcOpeningResultReader::class.java) shouldBe false
        NoticeRepository::class.java.isAssignableFrom(JdbcNoticeReader::class.java) shouldBe false
        // 반대 방향은 **참이어야 한다** — 저장소 port 가 읽기 port 를 이어서 기존 호출부가 그대로다.
        OpeningResultReader::class.java.isAssignableFrom(JdbcOpeningResultReader::class.java) shouldBe true
        NoticeReader::class.java.isAssignableFrom(JdbcNoticeReader::class.java) shouldBe true
        OpeningResultReader::class.java.isAssignableFrom(OpeningResultRepository::class.java) shouldBe true
        NoticeReader::class.java.isAssignableFrom(NoticeRepository::class.java) shouldBe true
    }

    /** 선언된 멤버의 **이름 + 서술자** — 오버로드를 가르고 이름만 같은 것을 같다고 보지 않는다. */
    private fun membersOf(type: Class<*>): Set<String> =
        type.declaredMethods
            .filterNot { it.isSynthetic || it.isBridge }
            .map { method -> "${method.name}(${method.parameterTypes.joinToString(";") { it.name }})" }
            .toSet()

    /** 쓰기 멤버 = 저장소 port 의 멤버 ∖ 읽기 port 의 멤버. **이름을 적지 않는다.** */
    private fun writeMembersOf(
        repository: Class<*>,
        reader: Class<*>,
    ): Set<String> = membersOf(repository) - membersOf(reader)

    private fun constructorCallersOf(target: String): List<String> =
        ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("bidvector")
            .flatMap { clazz -> clazz.constructorCallsFromSelf }
            .filter { call -> call.targetOwner.name == target }
            .map { call -> call.originOwner.name }
            .distinct()
            .sorted()

    private companion object {
        /** 읽기 port 는 `find` 하나다 — 수만 고정하고 이름은 위 ① 이 집합으로 다룬다. */
        const val READ_PORT_MEMBER_COUNT = 1

        const val CANONICAL_NOTICE_REPOSITORY = "bidvector.adapters.persistence.JdbcNoticeRepository"
        const val COLLECTION_WIRING = "bidvector.app.wiring.CollectionWiring"
    }
}
