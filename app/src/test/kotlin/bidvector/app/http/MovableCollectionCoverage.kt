package bidvector.app.http

import bidvector.procurement.CollectionBranch
import bidvector.procurement.CollectionCoverage
import bidvector.procurement.CollectionCoveragePort
import bidvector.procurement.RequiredSlots

/**
 * 수집 덮임의 이중체(M17/17C) — 표면 test 가 갈래마다 「덮인 날·마지막 run」을 옮긴다.
 *
 * 기본값은 **빈 표**다: 꽂지 않는 test 는 전 갈래 `NEVER_COLLECTED` 를 본다(실 DB 없는 조립의
 * 정직한 모양이고, 그 상태가 이 slice 가 새로 가른 자리다).
 */
class MovableCollectionCoverage : CollectionCoveragePort {
    private val rows: MutableMap<CollectionBranch, CollectionCoverage> = mutableMapOf()

    /** 조립이 **요구 슬롯 수를 실어 보내는지**를 HTTP 층 test 가 볼 수 있게 적어 둔다(수정 r1). */
    val askedRequired: MutableList<RequiredSlots> = mutableListOf()

    fun put(
        branch: CollectionBranch,
        coverage: CollectionCoverage,
    ) {
        rows[branch] = coverage
    }

    fun clear() {
        rows.clear()
        askedRequired.clear()
    }

    override fun coverageOf(
        branch: CollectionBranch,
        required: RequiredSlots,
    ): CollectionCoverage? {
        askedRequired += required
        return rows[branch]
    }
}
