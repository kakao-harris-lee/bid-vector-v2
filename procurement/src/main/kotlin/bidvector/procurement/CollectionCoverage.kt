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
 * 선택을 타입으로 닫는 자리다([bidvector.workflow.freshness] 의 신선도 커널).
 *
 * **두 값은 같은 행에서 오지 않는다.** 둘 다 같은 **성공 집합**의 집계이고(조회일의 최댓값 ·
 * 마침 시각의 최댓값) 한 질의 한 스냅숏에서 읽는다. 같은 행을 가리킨다고 읽으면 안 된다.
 *
 * 그 성공 집합은 **[RequiredSlots] 를 넘은 조회일들**이다(수정 r1 · kimi HIGH ⅰ) — 반쪽만 성공한
 * 날은 두 집계 **어느 쪽에도** 들지 않는다. 그래서 [lastRunAt] 은 「마지막으로 run 이 끝난 시각」이
 * 아니라 「덮인 날들 가운데 마지막 마침 시각」이다. 앞의 사실은 날짜 축이 아니라 unit 실행 축이고
 * M17/17K 의 몫이다.
 */
data class CollectionCoverage(
    val coveredThrough: LocalDate,
    val lastRunAt: Instant,
)

/**
 * 하루가 「덮였다」고 셀 때 요구하는 **성공 슬롯 수**(M17/17C 수정 r1 · kimi HIGH ⅰ).
 *
 * 수집의 최소 단위는 **조회일 × 업종**이고 회계 한 줄이 그 단위로 남는다. 그런데 `collection_run`
 * 에는 업종을 가를 칸이 **없다** — 그래서 앞 판의 `max(reference_date)` 는 **한 업종만 성공한 날도
 * 덮였다고** 셌다(공사는 받고 용역은 잘린 날에 화면이 「최신」). 이 값이 그 바를 올린다: 조회일
 * 하나가 덮였다고 세려면 잘리지 않은 행이 **이만큼** 있어야 한다.
 *
 * 값의 원천은 지원 업종 수다(운영 처방의 `--categories` 와 등식이 가드·처방 test 로 잠긴다).
 * **남는 사각**: 같은 업종이 두 번 돈 날도 계수가 차므로 이 바는 「업종 전수」가 아니라 「성공
 * 슬롯 수」다 — 업종 칸이 서면 그때 집합으로 올린다(`OPEN-17C-COVERAGE-SLOT-COUNT-NOT-SET`).
 */
@JvmInline
value class RequiredSlots(
    val perReferenceDate: Int,
) {
    init {
        require(perReferenceDate >= 1) { "조회일마다 요구하는 성공 슬롯 수는 1 이상이다: $perReferenceDate" }
    }
}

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
    fun coverageOf(
        branch: CollectionBranch,
        required: RequiredSlots,
    ): CollectionCoverage?
}
