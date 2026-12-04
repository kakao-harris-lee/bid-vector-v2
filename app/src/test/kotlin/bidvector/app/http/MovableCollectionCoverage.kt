package bidvector.app.http

import bidvector.procurement.CollectionBranch
import bidvector.procurement.CollectionCoverage
import bidvector.procurement.CollectionCoveragePort

/**
 * 수집 덮임의 이중체(M17/17C) — 표면 test 가 갈래마다 「덮인 날·마지막 run」을 옮긴다.
 *
 * 기본값은 **빈 표**다: 꽂지 않는 test 는 전 갈래 `NEVER_COLLECTED` 를 본다(실 DB 없는 조립의
 * 정직한 모양이고, 그 상태가 이 slice 가 새로 가른 자리다).
 */
class MovableCollectionCoverage : CollectionCoveragePort {
    private val rows: MutableMap<CollectionBranch, CollectionCoverage> = mutableMapOf()

    fun put(
        branch: CollectionBranch,
        coverage: CollectionCoverage,
    ) {
        rows[branch] = coverage
    }

    fun clear() {
        rows.clear()
    }

    override fun coverageOf(branch: CollectionBranch): CollectionCoverage? = rows[branch]
}
