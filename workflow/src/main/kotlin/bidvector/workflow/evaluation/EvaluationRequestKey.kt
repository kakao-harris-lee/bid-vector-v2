package bidvector.workflow.evaluation

/**
 * 평가 요청 **하나**의 식별자 — **요청자가 만든다**(codex r3 R3).
 *
 * **왜 이 값이 필요한가.** 평가 POST 는 알림함 한 항목과 얼린 평가 한 행을 남기는 쓰기인데,
 * 응답만 유실된 요청을 운영자가 다시 누르면 같은 평가가 **두 번** 적혔다. 건의 version 은 이
 * 요청의 증인이 못 된다(평가는 건의 상태를 움직이지 않는다) 서버가 만드는 `CorrelationId` 도
 * 못 된다(요청마다 새로 생기므로 「같은 요청인가」를 말하지 못한다). 그래서 **논리적 요청의
 * 이름을 요청자가 들고 온다** — 그 값이 같으면 같은 요청이고, 서버는 첫 결과를 그대로 낸다.
 *
 * **꼴을 정규화하지 않고 거부한다.** 받아들이는 것은 소문자 정규형 UUID 하나뿐이다
 * (`crypto.randomUUID()` 가 내는 꼴이다). 대문자를 소문자로 **접으면** 같은 요청이 두 이름을
 * 갖게 되고(그 둘은 유일 제약에서 다른 행이다) 멱등이 꼴에 따라 깨진다 — 접는 대신 400 이다.
 * 그리고 그 접음에 쓸 `String.lowercase()` 는 바이트코드가 `java.util.Locale` 을 참조해 도메인
 * 허용 목록 밖이다(`NoticeNumber.asciiUppercase` 의 같은 실측).
 *
 * **이 값은 wire 에 닿지 않는다** — 응답에 자리가 없다. 요청의 이름이고 평가가 본 사실이 아니다
 * (그래서 [EvaluationSnapshot] 의 칸도 아니고, 포트 서명이 나른다).
 */
data class EvaluationRequestKey(
    val value: String,
) {
    init {
        require(CANONICAL_UUID.matches(value)) { "EvaluationRequestKey 는 소문자 정규형 UUID 여야 한다" }
    }

    companion object {
        /**
         * 소문자 정규형 UUID — V32 `evaluation_snapshot.request_key` 의 CHECK 와 **같은 꼴**이다.
         * 두 층이 같은 어휘를 재선언하는 자리이고, 한쪽만 고치면 적재가 거부된다(두 층이 서로를
         * 잡는다 — V31·V32 의 어휘 처방과 같다).
         */
        private val CANONICAL_UUID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

        /** 요청 문자열에서 — 꼴이 아니면 `null` 이고 표면이 그것을 400 으로 옮긴다. */
        fun ofOrNull(raw: String): EvaluationRequestKey? =
            if (CANONICAL_UUID.matches(raw)) EvaluationRequestKey(raw) else null
    }
}
