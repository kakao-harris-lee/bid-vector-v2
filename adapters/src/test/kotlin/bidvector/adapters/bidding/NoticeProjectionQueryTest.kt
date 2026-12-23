package bidvector.adapters.bidding

import bidvector.bidding.NoticeKey
import bidvector.procurement.NoticeStatus
import bidvector.sharedkernel.NoticeRound
import bidvector.workflow.bidding.NoticeProjection
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.sql.Timestamp
import java.time.Instant

/**
 * M14/14E — 공고 읽기 투영의 **실 DB 축**. 이중체는 포트의 약속을 흉내 낼 뿐이고, 그 약속이
 * 실제로 성립하는지는 질의 문장이 정한다(「키가 없으면 행이 없다」는 결국 SQL 의 성질이다).
 *
 * 재는 것 셋:
 *  ⓐ **행 없음 ↔ 칸 빔** — 저장되지 않은 키는 결과에 **없고**, 저장됐는데 제목 열이 NULL 인
 *    키는 결과에 **있다**. 값 셋만 뽑는 문장이면 둘이 같아진다(그래서 키 열을 함께 뽑는다).
 *  ⓑ **묶음 조회** — 키 여럿을 한 번에 넘기면 있는 것만 돌아온다. 건 수가 질의 수를 늘리지
 *    않는다는 성질의 저장 층 쪽 절반이다.
 *  ⓒ **빈 집합** — 질의를 아예 보내지 않는다(빈 배열을 `unnest` 에 넘기지 않는다).
 *
 * M19/19C 가 둘을 더했다:
 *  ⓓ **저장된 상태를 글자 그대로** 낸다 — 어댑터가 어휘를 해석하거나 접지 않는다.
 *  ⓔ **가장 높은 차수는 같은 번호 안에서만** 구해진다 — 다른 공고의 차수가 섞이면 카드가 없는
 *    차수로 가는 길을 낸다. 이중체로는 잴 수 없는 성질이다(부분질의의 상관 조건이 정한다).
 */
class NoticeProjectionQueryTest : BidCaseDbFixture() {
    private val query = JdbcNoticeProjectionQuery(dataSource())

    private val titled = NoticeKey("R14E-PROJ-1", NoticeRound.of("000"))
    private val untitled = NoticeKey("R14E-PROJ-2", NoticeRound.of("000"))
    private val absent = NoticeKey("R14E-PROJ-3", NoticeRound.of("000"))

    private val deadline: Instant = Instant.parse("2026-10-22T04:00:00Z")

    @Test
    fun `행 없음과 제목 칸 빔이 다른 결과로 선다`() {
        seedNotice(titled, deadline)
        setNoticeDisplay(titled, "세종 청사 공조설비 교체", "행정중심복합도시건설청", "조달청")
        seedNotice(untitled, deadline)
        // 제목은 NULL 그대로 두고 기관 하나만 채운다 — 「행은 있다」가 제목에 기대지 않음을 보인다.
        setNoticeDisplay(untitled, null, "행정안전부", null)

        val found = query.projections(setOf(titled, untitled, absent))

        // ⓐ 저장되지 않은 키는 **키 자체가 없다**.
        found.keys shouldContainExactlyInAnyOrder listOf(titled, untitled)
        found[titled] shouldBe
            NoticeProjection("세종 청사 공조설비 교체", "행정중심복합도시건설청", "조달청", SEEDED_STATUS, "000")
        // 행은 **있고** 제목 칸만 비었다 — 위 줄과 달리 키가 결과에 있다.
        found[untitled] shouldBe NoticeProjection(null, "행정안전부", null, SEEDED_STATUS, "000")
        found.containsKey(absent) shouldBe false
    }

    @Test
    fun `빈 키 집합은 질의 없이 빈 결과다`() {
        query.projections(emptySet()) shouldBe emptyMap()
    }

    /**
     * ⓓ — 상태 어휘 여섯이 **그 글자 그대로** 나온다. 어댑터가 「취소인가」로 접으면 화면이
     * 나머지 다섯을 가를 수 없고, 어휘를 enum 으로 좁히면 번들이 모르는 값이 닿는 날 던진다.
     * 위 test 가 씨앗의 어휘 밖 글자(`OPEN`)까지 그대로 나르는 것을 이미 들고 있다.
     */
    @Test
    fun `저장된 상태를 글자 그대로 낸다 — 어휘 여섯 전수`() {
        // 키를 짓는 자리와 심는 자리를 가른다 — 키 함수의 부수효과로 심으면 「무엇이 DB 에
        // 들어갔는가」를 키 함수 안에서 찾아야 한다(cr r1 NIT).
        val seeded =
            NOTICE_STATUS_VOCABULARY.associateBy { status -> NoticeKey("R19C-STATUS-$status", NoticeRound.of("000")) }
        // 모집단이 비면 아래 전수 루프가 아무것도 재지 않는다.
        seeded.keys.shouldNotBeEmpty()
        seeded.forEach { (key, status) -> seedNoticeWithStatus(key, status) }

        val found = query.projections(seeded.keys)

        found.keys shouldContainExactlyInAnyOrder seeded.keys
        seeded.forEach { (key, status) -> found.getValue(key).status shouldBe status }
    }

    /**
     * ⓔ — 가장 높은 차수는 **같은 번호**의 행들에서만 온다. 다른 번호에 더 높은 차수를 함께
     * 세워 두고 잰다: 상관 조건이 빠지면 이쪽 건이 저쪽 차수를 말한다.
     *
     * 제로패딩 세 자리라 사전식 `max` 가 곧 수치 최대다 — 차수 **셋**을 세워 「마지막으로 넣은
     * 것」이 아니라 「가장 높은 것」임을 가른다(`001` 을 `002` 뒤에 넣는다).
     */
    @Test
    fun `가장 높은 차수는 같은 번호 안에서만 구해진다`() {
        val first = NoticeKey("R19C-ROUNDS-1", NoticeRound.of("000"))
        val second = NoticeKey("R19C-ROUNDS-2", NoticeRound.of("004"))
        seedNotice(first, deadline)
        seedNotice(second, deadline)
        seedSiblingRound(first, NoticeRound.of("002"))
        seedSiblingRound(first, NoticeRound.of("001"))
        seedSiblingRound(second, NoticeRound.of("009"))

        val found = query.projections(setOf(first, second))

        found.getValue(first).latestRound shouldBe "002"
        // 저쪽 번호의 `009` 가 이쪽으로 새지 않고, 제 번호의 가장 높은 차수는 제 차수보다 높다.
        found.getValue(second).latestRound shouldBe "009"
    }

    /**
     * 표시 열 셋만 세운다 — `seedNotice` 는 금액·마감 축의 자리라 이 열들을 받지 않는다.
     * V2 의 정정 트리거가 판 번호를 올리는 것은 이 축과 무관하다.
     */
    private fun setNoticeDisplay(
        key: NoticeKey,
        title: String?,
        demandAgency: String?,
        noticeAgency: String?,
    ) {
        dataSource().connection.use { connection ->
            connection
                .prepareStatement(
                    "UPDATE notice SET notice_title = ?, demand_agency_name = ?, notice_agency_name = ? " +
                        "WHERE notice_number = ? AND notice_round = ?",
                ).use { statement ->
                    statement.setString(1, title)
                    statement.setString(2, demandAgency)
                    statement.setString(3, noticeAgency)
                    statement.setString(4, key.noticeNumber)
                    statement.setString(5, key.noticeRound.value)
                    statement.executeUpdate()
                }
        }
    }

    /**
     * 상태를 **처음부터** 그 값으로 세운다. 씨앗을 넣고 `UPDATE` 로 고치는 길은 막혀 있다 —
     * 저장 층의 신선도 가드가 「status 축 변경은 새 관측을 동반해야 한다」를 든다(실측).
     */
    private fun seedNoticeWithStatus(
        key: NoticeKey,
        status: String,
    ) {
        val observationKey = "obs-${key.noticeNumber}"
        dataSource().connection.use { connection ->
            connection
                .prepareStatement(
                    "INSERT INTO raw_observation (observation_key, source_endpoint, payload, " +
                        "payload_fields, observed_at, release_sha, inserted_at) " +
                        "VALUES (?, 'NOTICE_LIST', '{}', '{}'::jsonb, now(), 'test', now())",
                ).use { statement ->
                    statement.setString(1, observationKey)
                    statement.executeUpdate()
                }
            connection
                .prepareStatement(
                    "INSERT INTO notice (notice_number, notice_round, status, observation_key, deadline_at) " +
                        "VALUES (?, ?, ?, ?, ?)",
                ).use { statement ->
                    statement.setString(1, key.noticeNumber)
                    statement.setString(2, key.noticeRound.value)
                    statement.setString(3, status)
                    statement.setString(4, observationKey)
                    statement.setTimestamp(5, Timestamp.from(deadline))
                    statement.executeUpdate()
                }
        }
    }

    /**
     * 같은 번호의 **다른 차수** 행 — `seedNotice` 는 번호마다 관측을 새로 넣어 같은 번호로 두 번
     * 부를 수 없다(관측 키가 번호에서 온다). 그 관측을 **그대로 재사용**해 형제 행만 세운다.
     */
    private fun seedSiblingRound(
        sibling: NoticeKey,
        round: NoticeRound,
    ) {
        dataSource().connection.use { connection ->
            connection
                .prepareStatement(
                    "INSERT INTO notice (notice_number, notice_round, status, observation_key, deadline_at) " +
                        "SELECT notice_number, ?, status, observation_key, deadline_at FROM notice " +
                        "WHERE notice_number = ? AND notice_round = ?",
                ).use { statement ->
                    statement.setString(1, round.value)
                    statement.setString(2, sibling.noticeNumber)
                    statement.setString(3, sibling.noticeRound.value)
                    statement.executeUpdate()
                }
        }
    }

    private companion object {
        /**
         * 씨앗이 넣는 상태 글자 — `NoticeStatus` 어휘(`Open` …) **밖**의 값이다. 그대로 나오는
         * 것이 이 질의의 약속이다(해석하지 않는다).
         */
        const val SEEDED_STATUS = "OPEN"

        /** 상태 어휘 **전수** — 정본 enum 에서 온다(손 목록은 값이 늘 때 조용히 뒤처진다). */
        val NOTICE_STATUS_VOCABULARY = NoticeStatus.entries.map { it.name }
    }
}
