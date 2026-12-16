package bidvector.bidding

/**
 * 「진행 중 투찰」인가 — **투찰 여력을 차지하는 상태**의 분류(M17/17D ④, 리뷰 §7.5 「진행 중 투찰
 * 건수(선언)는 서버가 제안한 값을 보여 준다」 — **화면은 그 수를 읽기 전용으로 쓴다**, M18/18C D-5).
 *
 * **소진 `when` 이다.** 상태를 더하면 답을 주지 않고는 컴파일되지 않는다 — 기본값 `false` 를 둔
 * 집합(`setOf(…)`)으로 적으면 새 상태가 조용히 「진행 중이 아니다」로 분류되고, 그 분류가 틀렸을
 * 때 아무것도 붉어지지 않는다.
 *
 * **`EffectiveDatedPolicy` 가 아니다.** 이 분류의 뒤에는 시행일을 가진 운영자 결정이 없다 — 상태
 * 기계의 뜻에서 따라오는 도메인 규칙이다(`biddableStatuses()` 와 같은 성질). 날짜 축을 가진 결정이
 * 생기는 날 그 slice 가 이 함수를 정책 해소로 바꾼다.
 *
 * **제안값이고 판정이 아니다.** 화면이 읽기 전용으로 쓰는 값이므로(§7.5 · M18/18C D-5) 이 수가 요청의 여력 판정을
 * 대신하지 않는다 — 판정은 여전히 요청이 실어 온 선언으로 돈다.
 */
val BidStateTag.occupiesBidCapacity: Boolean
    get() =
        when (this) {
            // 투찰에 들어갔고 결과가 확정되지 않았다 — 이 다섯이 여력을 차지한다.
            BidStateTag.BID_PLANNED,
            BidStateTag.BID_RECORDED,
            BidStateTag.AWAITING_OPENING,
            BidStateTag.OPENED_PROVISIONAL_FIRST,
            BidStateTag.UNDER_QUALIFICATION_REVIEW,
            -> true

            // 아직 투찰 결정이 없다 — 가격을 받은 것은 내겠다는 뜻이 아니다.
            BidStateTag.WATCHING,
            BidStateTag.DEFERRED,
            BidStateTag.PRICE_RECEIVED,
            -> false

            // 순위 밖은 **사실상 확정**이다 — 적격심사로 올라갈 길이 없고 운영자가 더 할 일도 없다.
            BidStateTag.OPENED_OUT_OF_RANK,
            -> false

            // 입찰함 밖 — 담기를 취소한 건이라 애초에 투찰 결정이 없었다(M18/18E).
            BidStateTag.REMOVED_FROM_BID_BOX,
            -> false

            // 종료 — 결과가 났거나 건을 접었다.
            BidStateTag.WON,
            BidStateTag.LOST,
            BidStateTag.FAILED_OR_REBID,
            BidStateTag.SKIPPED,
            BidStateTag.DEADLINE_PASSED_UNRECORDED,
            -> false
        }
