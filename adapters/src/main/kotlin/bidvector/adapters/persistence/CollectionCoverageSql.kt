package bidvector.adapters.persistence

/**
 * 덮임 읽기의 SQL(M17/17C) — **자기 파일이다.**
 *
 * `Sql` 에 두면 그 파일이 500 줄 한도를 넘는다(수정 r1 실측: 502 줄). 한도를 올리지 않고 가른
 * 이유는 이 저장소의 기존 관례와 같다 — outbox·inbox 는 `bidvector.adapters.event.EventSql`,
 * 자격 요건은 `bidvector.adapters.qualification.RequirementSql`, 공고 검색은 [NoticeSearchSql] 이
 * 각자의 파일에 산다. 읽는 자리도 하나다([JdbcCollectionCoverage]).
 */
internal object CollectionCoverageSql {
    /**
     * **M17/17C — `collection_run` 의 첫 읽기.** 그 표는 이 slice 전까지 쓰기 전용이었다.
     *
     * 두 집계가 **한 문 한 스냅숏**에서 온다(`CollectionCoverage` KDoc). 따로 돌리면 사이에 끼어든
     * 수집 때문에 「조회일은 그제까지인데 마침 시각은 방금」 같은, 어느 run 에도 없던 짝이 나온다.
     *
     * 성공 술어가 **둘**이다(D-4): 행의 존재(슬롯이 끝까지 돌았다)와 `NOT truncated`(그 조회일을
     * 다 받았다). 한도 소진·백오프 건너뜀은 **성공을 깨지 않는다** — 건너뛴 항목은 다음 run 에 다시
     * 오고, 그 계수는 운영자의 축이다(M17/17K).
     *
     * 성공 행이 하나도 없으면 두 칸이 `NULL` 인 **한 줄**이 나온다(집계라 빈 결과가 아니다) — 그
     * 짝이 「아직 수집되지 않았다」다. 두 열은 표에서 `NOT NULL` 이므로 **둘 다 값이거나 둘 다
     * `NULL`** 이고, 어긋난 짝은 이 문이 바뀌었다는 뜻이다(어댑터가 그것을 거부한다).
     */
    const val SELECT_COVERAGE =
        """
        SELECT max(day.reference_date) AS covered_through, max(day.last_run_at) AS last_run_at
        FROM (
            SELECT reference_date, max(finished_at) AS last_run_at, count(*) AS succeeded_slots
            FROM collection_run
            WHERE source_endpoint = ? AND NOT truncated
            GROUP BY reference_date
        ) day
        WHERE day.succeeded_slots >= ?
        """
}
