package bidvector.procurement

import java.time.Instant
import java.time.LocalDate

/**
 * 신선도를 재는 **수집 갈래**(M17/17C D-2) — 사용자 화면의 사실인 둘이다. 주기 unit 전수를 보는
 * 것은 운영자의 축이고 M17/17K 가 든다.
 *
 * 갈래가 [SourceEndpoint] 를 **들고 있고 그것과 같지 않다**: `collection_run` 의 그 칸을 쓰는
 * 자리가 다섯이고(목록 수집 둘 · 축별 상세 · 낙찰 목록 · 건너뜀 집계) 그 가운데 사용자가 보는
 * 사실은 두 갈래뿐이다. 엔드포인트 열거를 그대로 쓰면 「받지 않는 갈래」가 화면에 선다.
 */
enum class CollectionBranch(
    val endpoint: SourceEndpoint,
) {
    /** 공고 목록 — 오늘의 공고가 보는 모집단이 이 갈래에서 온다. */
    NOTICE_LIST(SourceEndpoint.NOTICE_LIST),

    /** 개찰 결과 목록 — 결과 화면의 사실이 이 갈래에서 온다. */
    OPENING_RESULT_LIST(SourceEndpoint.OPENING_RESULT_LIST),
}

/**
 * 갈래 하나의 **성공 수집 흔적**(M17/17C D-2·D-4).
 *
 * **[coveredThrough] 가 판정 축이고 [lastRunAt] 은 아니다.** 공고 목록은 두 갈래가 돈다 — 일일
 * 수집과 개찰 캠페인의 선행 목록(과거 주를 되걷는다) — 그리고 `collection_run` 에 그 둘을 가를
 * 칸이 없다(`OPEN-17F-NOTICE-RUN-PROVENANCE`). 그래서 「마지막으로 돈 시각」은 일일 수집이 멈춘
 * 날에도 오늘이 되고, **조회일**은 캠페인이 과거를 걷는 한 오늘로 밀 수 없다. 이 slice 는 그
 * 칸을 만들지 않고 **판정 축을 조회일로 고른다** — 커널이 시각을 인자로 받지 않는 것이 그
 * 선택을 타입으로 닫는 자리다([bidvector.workflow.collection] 의 신선도 커널).
 *
 * **두 값은 같은 행에서 오지 않는다.** 둘 다 같은 **성공 집합**의 집계이고(조회일의 최댓값 ·
 * 마침 시각의 최댓값) 한 질의 한 스냅숏에서 읽는다. 같은 행을 가리킨다고 읽으면 안 된다.
 */
data class CollectionCoverage(
    val coveredThrough: LocalDate,
    val lastRunAt: Instant,
)

/**
 * 성공 수집 흔적을 읽는 port(M17/17C D-1) — `collection_run` 은 이 slice 전까지 **쓰기 전용**이었다
 * ([CollectionRunStore] 하나가 쓰고 읽는 자리가 없었다).
 *
 * **성공의 정의는 구현이 아니라 계약이다**(D-4): 행의 존재 + 잘리지 않음. 행은 슬롯이 끝까지
 * 돌았을 때만 쓰이므로 존재가 곧 「그 슬롯이 끝났다」이고, 잘린 슬롯은 그 조회일을 다 받지 않았다.
 * 받은 건수가 0 인 것은 **성공이다** — 「그 날 공고가 없었다」와 「그 날을 받지 않았다」는 다른
 * 사실이고 행의 존재가 앞의 것을 말한다.
 *
 * 성공 행이 하나도 없으면 `null` 이다 — 그 값이 「아직 수집되지 않았다」가 되고, 「수집은 됐는데
 * 낡았다」와 **다른 화면 문면**으로 간다.
 */
interface CollectionCoveragePort {
    fun coverageOf(branch: CollectionBranch): CollectionCoverage?
}
