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

    /**
     * 조회가 **깨지는** 자리(M17/17M) — 기본값 `null` 이라 앞선 test 들의 거동은 그대로다.
     *
     * 왜 필요한가: 공개 경로는 인증 없이 닿으므로 **오류 본문도 누구나 받는다.** 그 본문에
     * 예외 문면이 실리지 않는다는 성질은 이미 구조로 서 있지만(고정 문구 매핑), 그 성질을
     * **공개 경로에서** 재는 자리가 없으면 「재지 않았다」와 「막았다」가 같은 값이 된다.
     */
    var failure: RuntimeException? = null

    fun clear() {
        rows.clear()
        askedRequired.clear()
        failure = null
    }

    override fun coverageOf(
        branch: CollectionBranch,
        required: RequiredSlots,
    ): CollectionCoverage? {
        askedRequired += required
        failure?.let { throw it }
        return rows[branch]
    }
}
