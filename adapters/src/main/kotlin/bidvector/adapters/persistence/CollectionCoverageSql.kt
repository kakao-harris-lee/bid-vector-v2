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
     *
     * **바는 날짜당 계수가 아니라 「연속 성공의 섬」이다**(수정 r2 · vr F8 · kimi HIGH ⅰ). 운영
     * 처방의 timer 는 하루 두 번 돌고 창이 `--days-back 1` 이라 **조회일 하나에 run 이 두 번 이상
     * 닿는다**. 날짜당 계수로 재면 한 업종이 매 호출에서 잘려도 다른 업종의 성공 둘로 바가 채워졌다
     * — 바를 넣고도 「한 업종만 들어온 날」이 최신으로 나갔다. 그래서 **잘린 행이 끊는 연속 성공
     * 구간**(섬) 안에서 바를 센다. 「마지막 잘림 뒤」로 세지 않는 이유는 반대 방향의 거짓이다 —
     * 오전에 다 받고 오후 한 번이 잘린 날을 낡음으로 돌린다.
     *
     * 끊기의 정렬은 `(finished_at, id)` 다 — 같은 시각 두 행이 서는 날(동시 슬롯)에도 섬의 경계가
     * 결정적이어야 한다.
     *
     * **섬의 경계는 잘린 행뿐이다 — 수집 호출의 경계가 아니다.** 이 질의는 호출을 가를 칸을 쓰지
     * 않으므로(그런 칸이 표에 없다) 구간은 **호출을 건넌다**: 07:10 과 13:10 의 성공 둘은 그 사이에
     * 잘린 행이 없으면 같은 섬이다.
     *
     * **그래서 이 술어가 세는 것은 여전히 슬롯의 계수이고 업종 집합이 아니다**(`collection_run` 에
     * 업종 칸이 없다 — `OPEN-17C-COVERAGE-SLOT-COUNT-NOT-SET`). 남는 사각은 **행을 남기지 않은
     * 슬롯**이다: 같은 업종이 **여러 호출에서** 성공하고 다른 업종이 그 사이에 잘린 행조차 남기지
     * 않으면 섬이 바를 채운다. 그 사각을 닫으려면 수집 기록에 슬롯 축이 필요하고(마이그레이션) 이
     * slice 의 범위 밖이다.
     */
    const val SELECT_COVERAGE =
        """
        WITH branch_run AS (
            SELECT id, reference_date, finished_at, truncated
            FROM collection_run
            WHERE source_endpoint = ?
        ),
        marked AS (
            SELECT
                reference_date,
                finished_at,
                truncated,
                count(*) FILTER (WHERE truncated) OVER (
                    PARTITION BY reference_date
                    ORDER BY finished_at, id
                    ROWS UNBOUNDED PRECEDING
                ) AS island_no
            FROM branch_run
        ),
        island AS (
            SELECT reference_date, island_no, count(*) AS succeeded_slots, max(finished_at) AS last_run_at
            FROM marked
            WHERE NOT truncated
            GROUP BY reference_date, island_no
        )
        SELECT max(reference_date) AS covered_through, max(last_run_at) AS last_run_at
        FROM island
        WHERE succeeded_slots >= ?
        """
}
