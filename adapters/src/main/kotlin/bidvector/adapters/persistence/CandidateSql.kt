package bidvector.adapters.persistence

/**
 * 후보 스캔 질의 — `Sql` **밖**에 둔다. 사유는 그 object 의 KDoc 이 `EventSql`·`RequirementSql` 에
 * 대해 적은 것과 같다: 한 object 에 모으면 파일 크기 한도(500 줄)에 닿는다. M18/18C 가 D-2 의 유효
 * 차수 술어를 더하며 그 한도를 넘겨 여기로 뽑았다 — **문면을 그대로 옮겼고 거동은 바뀌지 않는다.**
 *
 * 열 목록은 [Sql.NOTICE_COLUMNS] 를 그대로 쓴다(같은 열거의 두 번째 사본을 두지 않는다 — 열이
 * 어긋나면 복원이 깨진다).
 */
internal object CandidateSql {
    /**
     * 후보 모집단의 술어(D-6F2-2~3 · M18/18C D-2) — **이 상수가 지는 성질은 셋**이다. 상태 집합은
     * `= ANY(?)` 로 바인딩한다(호출부가 `bidvector.adapters.evaluation.biddableStatuses()` 로 도메인
     * 술어에서 기계 산출한 값을 넘긴다 — 여기 상태 리터럴을 적지 않는다). `deadline_at > ?` 는
     * 반개구간이고 `?` 는 주입된 `Clock.now()` 다(DB `now()` 를 쓰지 않는다). 셋째가 **유효 차수**다.
     *
     * **유효 차수 = 그 공고번호로 수집된 가장 높은 차수**(M18/18C D-2). 부분질의의 모집단이
     * `notice` **전체**이고 **상태·마감 조건이 없다** — 그것이 요점이다. 조건을 걸면 가장 높은
     * 차수가 취소·종료일 때 그 행이 보이지 않아 **낮은 차수가 되살아난다**. 문자열 비교로 서는
     * 근거는 `V1__schema.sql` 의 `CHECK (notice_round ~ '^[0-9]{3}$')` 와, 패딩하지 않고 그 형식만
     * 받는 `bidvector.sharedkernel.NoticeRound` 다 — 고정 폭이면 사전순이 수치순이다. `::int`
     * 변환은 쓰지 않는다(CHECK 밖 값에서 질의가 서는 실패를 만들지 않는다).
     *
     * 바깥 참조가 `notice.notice_number` 인 것은 **보간 자리가 모두 별칭 없는 `notice`** 이기
     * 때문이다(오늘 셋 — [selectOpenCandidates] 의 계수 쪽·목록 쪽과 [selectOpenCandidateWindow]).
     * 운영에서 잰 실행 계획은 **목록 꼴의 것**이고 PK 의 `Index Only Scan` 을 쓰는 anti join 이다
     * (18C C0 §G-1). 계수 꼴(§G-2)의 운영 계획은 재지 않았다 — 다음 census 가 낸다.
     *
     * 상한·정렬은 이 상수의 성질이 **아니다** — [selectOpenCandidates] 와
     * [selectOpenCandidateWindow] 가 각자 든다(cr L-4).
     */
    const val OPEN_CANDIDATE_PREDICATE =
        """
        status = ANY(?) AND deadline_at > ?
        AND NOT EXISTS (
            SELECT 1 FROM notice higher
            WHERE higher.notice_number = notice.notice_number
              AND higher.notice_round > notice.notice_round
        )
        """

    /**
     * **마감 창 안의 후보 식별자 한 쪽**(M19/19B D-2 · D-4 · D-5) — 요건 수집이 이 질의로 후보를
     * 읽는다. 모집단 술어는 [OPEN_CANDIDATE_PREDICATE] 를 **그대로 한 번 더 보간한** 것이고,
     * 이 질의가 거기 더하는 것은 **마감 상한 하나**다. 상태 글자도 유효 차수 부분질의도 여기
     * 다시 적지 않는다 — 평가 후보와 같은 성질을 쓰는 것이 이 slice 의 중심 주장이라, 문면이 둘이
     * 되는 순간 그 주장이 지켜질 자리가 사라진다.
     *
     * 창의 두 끝이 **다르다**: 하한은 그 상수의 `deadline_at > ?` 라 **반개구간**이고(마감이 기준
     * 시각과 정확히 같은 공고는 입찰할 수 없다 — `isBiddable` 이 그렇게 말한다), 상한은
     * `deadline_at <= ?` 라 **끝을 포함한다**. 상한만 이 질의의 성질이다.
     *
     * 뽑는 것은 **식별자 둘뿐**이다 — 이 갈래는 공고의 칸을 읽지 않는다(복원 경로를 지나지
     * 않으므로 허용 호스트 같은 복원 입력도 들지 않는다).
     *
     * 정렬은 결정적이고 **마감이 가까운 쪽부터**다(D-5) — 하루 몫이 마감이 임박한 공고에 먼저
     * 쓰인다. 동률은 공고번호·차수가 깨므로 쪽 경계가 같은 마감의 행 가운데를 지나도 겹침·빈틈이
     * 없다. 쪽은 `LIMIT`·`OFFSET` 이다.
     *
     * **M19/19E E-1 — [keptExpression] 이 더해진다.** 계정마다의 사전 거르기를 OR 로 이은 조각이고,
     * 식을 짓는 자리는 평가 후보 질의가 쓰는 그 자리다(요건 수집용으로 다시 적지 않는다 — E-2 ·
     * E-10). 거르기를 **질의에서** 하는 이유는 걷기의 끝 술어다: 쪽 안에서 거르면 통째로 걸러진
     * 쪽 하나가 그 run 을 끊는다(E-4). 보간 자리는 `deadline_at <= ?` **뒤**다 — 바인드 차례가 곧
     * 질의의 `?` 차례이므로 낱말 배열은 창의 두 끝 뒤, 쪽 인자 앞에 든다.
     */
    fun selectOpenCandidateWindow(keptExpression: String): String =
        """
        SELECT notice_number, notice_round
        FROM notice
        WHERE $OPEN_CANDIDATE_PREDICATE AND deadline_at <= ? AND ($keptExpression)
        ORDER BY deadline_at ASC, notice_number ASC, notice_round ASC
        LIMIT ? OFFSET ?
        """

    /**
     * **M17/17B — 좁히기 전 수와 좁힌 뒤 목록을 한 문에서 낸다**(E-5). 사전 거르기 식
     * ([keptExpression] 이 조립한다)이 안쪽 `WHERE` 에 들어가 **좁힌 행만 전송**되고, 바깥의
     * 계수는 거르기 **앞**의 모집단을 센다.
     *
     * `LEFT JOIN LATERAL … ON true` 인 것이 요점이다 — 좁힌 결과가 **0 행일 때도** 계수 한 줄이
     * 나와야 한다. 그 줄은 `notice_number IS NULL` 로 알아보고(복원하지 않는다), 그래야 제안
     * 목록이 「열린 공고가 없다」와 「조건에 맞는 공고가 없다」를 가른다(E-6). 안쪽을 `WHERE` 에
     * 두지 않고 `kept` 를 뽑아 바깥에서 거르는 꼴로 쓰면 좁힌 행 밖까지 전송되고, 반대로 계수를
     * 별 문으로 돌리면 두 수가 **다른 스냅숏**에서 온다(E-5 가 금한다).
     *
     * 모집단 술어([OPEN_CANDIDATE_PREDICATE])는 두 자리에 **같은 문자열**로 들어간다 — 한쪽만
     * 고치면 계수와 목록의 모집단이 갈리므로 상수 하나를 두 번 보간한다.
     *
     * `LIMIT ?` 는 호출부가 `cap + 1` 을 넘겨 **절삭 여부를 판단**한다(D-6F2-4 — 조용한 절삭이
     * 아니다). 정렬은 결정적이다(D-6F2-5) — `analysisBudget` 이 이 순서 그대로 앞에서부터 쓴다.
     * 그 둘은 안쪽(좁힌 목록) 질의의 성질이고, 그래서 M17/17B 뒤 상한은 **좁힌 집합**에 걸린다.
     */
    fun selectOpenCandidates(keptExpression: String): String =
        """
        SELECT total.scanned, kept.*
        FROM (SELECT count(*) AS scanned FROM notice WHERE $OPEN_CANDIDATE_PREDICATE) AS total
        LEFT JOIN LATERAL (
            SELECT notice_number, notice_round, ${Sql.NOTICE_COLUMNS}
            FROM notice
            WHERE $OPEN_CANDIDATE_PREDICATE AND ($keptExpression)
            ORDER BY deadline_at ASC, notice_number ASC, notice_round ASC
            LIMIT ?
        ) AS kept ON true
        """
}
