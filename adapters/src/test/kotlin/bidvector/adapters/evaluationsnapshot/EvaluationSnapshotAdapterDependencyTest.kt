package bidvector.adapters.evaluationsnapshot

import bidvector.adapters.architecture.isOutsideRoots
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * 이 패키지가 참조해도 되는 `bidvector.*` 좌표의 루트(형제 축들과 같은 형태·같은 이유).
 *
 * 목록은 **실측에서 왔다** — 컴파일된 이 패키지의 상수 풀에서 뽑은 `bidvector.*` 좌표의 뿌리
 * 집합이고, 손으로 넓히지 않았다. 적재가 지나는 층이 그만큼이다: 얼릴 값의 타입(`workflow` 셋 —
 * 스냅샷 축·상관 ID·알림함 처분), 그 축이 안고 있는 도메인 값(`procurement` 공고 키 ·
 * `qualification` 면허·정책 version · `sharedkernel` 금액·시각), 그리고 SQL 실행의 공용
 * 자리(`adapters.persistence`).
 *
 * **`bidvector.decision` 은 없다.** 하한율 신뢰 갈래(`PublishedFloorTrust`)는 그 모듈의 타입이지만
 * 스냅샷은 그것을 **열거로 얼려** 받으므로(`SnapshotFloorGrounds`) 이 패키지가 그 타입을 보지
 * 않는다 — 투영이 `workflow` 에서 끝난다. 처음 판의 정책 한 줄은 그 뿌리를 담고 있었고, 두 층을
 * 맞추는 자리에서 실측과 어긋나 걷었다(넓은 쪽이 조용히 남는 꼴이 `ScopedAllowedRootsParityTest`
 * 의 등식이 막으려는 바로 그것이다).
 */
internal val ALLOWED_ROOTS: Set<String> =
    java.util.Set.copyOf(
        setOf(
            "bidvector.adapters.evaluationsnapshot",
            "bidvector.adapters.persistence",
            "bidvector.procurement",
            "bidvector.qualification",
            "bidvector.sharedkernel",
            "bidvector.workflow.evaluation",
            "bidvector.workflow.event",
            "bidvector.workflow.notificationinbox",
        ),
    )

private fun isDisallowed(coordinate: String): Boolean = isOutsideRoots(coordinate, ALLOWED_ROOTS)

/**
 * **이 축의 판정은 이 class 에 없다** — `ScopedBytecodeLayerGateTest` 가 표를 순회하며 한다.
 * 여기 남은 것은 이 축에만 있는 주장이다.
 *
 * 술어가 **상수 풀**인 이유는 형제 축들과 같다: import 없이 전체 한정 좌표로 직접 참조하는 우회를
 * 소스 텍스트 정규식은 보지 못한다.
 */
class EvaluationSnapshotAdapterDependencyTest {
    @Test
    fun `허용 루트(자기 패키지)는 이 술어에 걸리지 않는다`() {
        isDisallowed("bidvector.adapters.evaluationsnapshot") shouldBe false
    }

    /**
     * 얼린 축을 **되살리는** 쪽이 보는 층 하나 — 이 패키지는 `workflow.evaluation` 을 읽지만
     * `app.http`(응답 꼴)과 `strategy`(정책 판정)는 보지 않는다. 그 둘이 들어오면 적재가 표시
     * 어휘나 정책 해석을 안게 되고, 그것이 **셋째 어휘**가 생기는 길이다.
     */
    @Test
    fun `응답 꼴과 정책 판정 층은 이 패키지의 허용 루트가 아니다`() {
        isDisallowed("bidvector.app.http") shouldBe true
        isDisallowed("bidvector.strategy") shouldBe true
    }
}
