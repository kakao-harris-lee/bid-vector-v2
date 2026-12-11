package bidvector.procurement

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * 공고 종류의 어휘와 그것이 일으키는 사건(M18/18C D-9) — **값과 순수 함수만** 잰다(DB·시계 없음).
 */
class NoticeKindTest {
    @Test
    fun `어휘는 문서 표기 순서의 넷이다`() {
        NoticeKind.entries.map { it.label } shouldContainExactly
            listOf("등록공고", "변경공고", "취소공고", "재공고")
    }

    @Test
    fun `라벨 왕복 — 어휘 안 값은 그 값으로 돌아온다`() {
        NoticeKind.entries.forEach { kind -> NoticeKind.fromLabel(kind.label) shouldBe kind }
    }

    @Test
    fun `어휘 밖 라벨은 null 이다 — 지어내지도 던지지도 않는다`() {
        NoticeKind.fromLabel("상류가 새로 낸 종류").shouldBeNull()
    }

    @Test
    fun `공백과 null 은 묻지 않았다로 접힌다`() {
        noticeKindObservationOf(null) shouldBe NoticeKindObservation.NotPresent
        noticeKindObservationOf("") shouldBe NoticeKindObservation.NotPresent
        noticeKindObservationOf("   ") shouldBe NoticeKindObservation.NotPresent
    }

    @Test
    fun `양끝 공백은 걷고 어휘로 읽는다`() {
        noticeKindObservationOf(" ${NoticeKind.CANCELLED.label} ") shouldBe
            NoticeKindObservation.Recognized(NoticeKind.CANCELLED)
    }

    @Test
    fun `어휘 밖 값은 어휘 밖 관측이고 원문 라벨을 담지 않는다`() {
        noticeKindObservationOf("상류가 새로 낸 종류") shouldBe NoticeKindObservation.Unrecognized
    }

    /**
     * **사건을 일으키는 종류는 취소 하나다.** 기대 집합을 손으로 적지 않고 어휘 전수를 걸러 만든다 —
     * 어휘에 값이 늘면 표본과 기대가 함께 는다.
     */
    @Test
    fun `사건을 일으키는 종류는 취소 하나다`() {
        val raising =
            NoticeKind.entries.filter { kind ->
                NoticeKindObservation.Recognized(kind).observedEvent() != null
            }

        raising shouldContainExactly listOf(NoticeKind.CANCELLED)
        NoticeKindObservation.Recognized(NoticeKind.CANCELLED).observedEvent() shouldBe
            NoticeEvent.CancellationObserved
    }

    @Test
    fun `묻지 않았다와 어휘 밖은 사건을 일으키지 않는다`() {
        NoticeKindObservation.NotPresent.observedEvent().shouldBeNull()
        NoticeKindObservation.Unrecognized.observedEvent().shouldBeNull()
    }

    /**
     * 사건이 데려가는 상태는 전이표에서 나온다(D-10′) — 어댑터가 「이미 그 상태다」를 판정할 때 쓰는
     * 입력이다. 기대값을 리터럴로 적지 않고 **전이 결과**에서 뽑는다: 표에서 그 사건의 행을 지우면
     * 양쪽이 함께 비어 공허해지므로, 비어 있지 않음을 함께 단언한다.
     */
    @Test
    fun `사건이 데려가는 상태는 전이표가 정한다`() {
        val reached = statusesReachedBy(NoticeEvent.CancellationObserved)

        reached shouldBe
            NoticeStatus.entries
                .map { from -> transition(from, NoticeEvent.CancellationObserved) }
                .filterIsInstance<TransitionResult.Moved>()
                .map { moved -> moved.to }
                .toSet()
        reached shouldBe setOf(NoticeStatus.Cancelled)
    }
}
