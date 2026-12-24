package bidvector.adapters.evaluation

import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.adapters.qualification.JdbcRequirementStore
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.NoticeStatus
import bidvector.qualification.LicenseName
import bidvector.qualification.LmtSno
import bidvector.qualification.RequirementCollection
import bidvector.qualification.RequirementRow
import bidvector.qualification.RequirementSourceField
import bidvector.sharedkernel.NoticeRound
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.io.path.readText

/**
 * chore/census-eval-overlap (계약 D-1 · D-5) — **평가 모집단 ∩ 저장된 요건** 조사 질의를 이주가 끝난
 * 실 DB 에서 **읽기 역할로** 돌려, 구간·겹침의 수가 심은 표본과 같은지 잰다.
 *
 * **빈 표에서 초록인 test 를 두지 않는다**(계약 D-5) — 질의가 아무것도 세지 않아도 빈 표에서는
 * 0 == 0 이다. 그래서 표본을 심고 **경계의 양쪽**에 행을 둔다. 잠그는 축 넷:
 *
 *  * **술어 세 성질** — 상태 · 마감 반개구간 · 수집된 최고 차수. 각각에서 떨어지는 행이 하나씩 있다.
 *  * **차수 축**(r1 vr H-1) — 최고 차수가 취소인 공고 · 낮은 차수에만 헤더가 있는 공고 · 요건 행이
 *    낮은 차수에만 있는 공고. 조인의 차수 키를 느슨하게 하는 변이가 이 셋에서 붉는다.
 *  * **구간 경계 넷**(r1 vr H-2) — 기준 시각 · 24 시간 · 3 일 · 7 일에서 **한 시간**씩 앞뒤.
 *  * **날 라벨의 뜻**(r1 vr M-1) — 적재 시각만 뒤로 민 헤더 하나가 `created_at`·`updated_at` 과
 *    KST·UTC 를 가른다.
 *
 * **시각은 `now()` 기준 상대값이다.** 질의는 DB 의 `now()` 를 쓰고(읽기 통로가 인자를 받지 않는다)
 * 이 하네스는 자기 `Instant.now()` 를 쓴다 — 그 둘은 밀리초 다르므로 경계에서 **한 시간**이면
 * 넉넉하고(shadow 창 씨앗과 같은 처분), 어느 행도 그 차이로 갈리지 않는다. 자정은 시계를 **한 번만**
 * 읽어 비킨다([censusKstEarlyMorning]).
 *
 * **질의 문자열을 이 test 가 다시 적지 않는다** — 커밋된 질의 파일에서 본문을 뽑아 그대로 돌린다
 * (`CensusReadonlyQuery.kt`). 경로는 Gradle 이 선언 입력과 함께 넘긴다.
 */
class EvaluationRequirementOverlapCensusTest : PersistenceTestSupport() {
    private val now: Instant = Instant.now()

    /** 적재 시각만 뒤로 민 헤더의 시각 — KST 00:30 이라 KST 날짜와 UTC 날짜가 하루 다르다. */
    private val craftedHeaderAt: Instant = censusKstEarlyMorning(now, daysBack = 3)

    /**
     * 질의가 적은 상태 글자가 출하의 입찰 가능 집합과 같다 — 표본이 가르는 것(오늘의 값)과 **도메인에
     * 상태가 느는 날**은 서로를 갈음하지 않는다(`CandidateCensusParityTest` 와 같은 축).
     */
    @Test
    fun `조사 질의의 상태 집합이 출하의 입찰 가능 집합과 같다`() {
        val fromCensus = censusCandidateStatuses()

        fromCensus.shouldNotBeEmpty()
        fromCensus shouldBe biddableStatuses().map { it.name }.toSet()
    }

    /**
     * ㉠ 과 ㉡ — 모집단의 크기와 겹침. 겹침의 세 칸(헤더 있음 · 행 하나 이상 · 헤더 없음)이 모두
     * 공허하지 않아야 「겹침이 0 이다」와 「질의가 세지 않는다」가 갈린다.
     *
     * **차수 축이 여기서 붉는다**(r1 vr H-1): 최고 차수 모집단에서 취소를 빼면 `B.scanned` 가 늘고,
     * 헤더 조인의 차수 키를 느슨하게 하면 `C.scanned_with_header` 가, 행 수 조인의 차수 키를 느슨하게
     * 하면 `C.scanned_with_rows` 가 는다.
     */
    @Test
    fun `모집단의 수와 요건 겹침이 심은 표본과 같다`() {
        seedSamples()
        val census = runCensusAsReadonlyRole(censusSqlPath(CENSUS_SQL_PROPERTY))

        census.censusCount("A.notice_rows") shouldBe 22L
        census.censusCount("B.scanned") shouldBe 13L
        census.censusCount("B.header_rows") shouldBe 16L
        census.censusCount("C.scanned_with_header") shouldBe 10L
        census.censusCount("C.scanned_with_rows") shouldBe 1L
        census.censusCount("C.scanned_without_header") shouldBe 3L
        census.censusCount("C.scanned_header_status.COLLECTED") shouldBe 9L
        census.censusCount("C.scanned_header_status.FAILED") shouldBe 1L
    }

    /**
     * ㉢ 과 ㉣ — 두 모집단이 **같은 구간 식**을 지난다. 칸 전수를 등식으로 맞대고 **경계마다 한 시간
     * 앞뒤로** 씨앗이 있으므로, 경계 하나를 옮기는 변이가 여기서 붉는다(r1 vr H-2 — 앞 판은 씨앗이
     * 경계에서 멀어 그 문장이 사실과 달랐다).
     *
     * 씨앗이 드는 칸(두 모집단 공통, 시각은 기준 시각에서 센 것):
     *
     * | 마감 | 칸 | 경계 |
     * | --- | --- | --- |
     * | −1 시간 · −2 일 | `0_이미마감` | 기준 시각의 앞쪽 |
     * | +12 시간 · +23 시간 | `1_24시간안` | 24 시간의 앞쪽 |
     * | +25 시간 · +48 시간 · +71 시간 | `2_1~3일` | 24 시간의 뒤쪽 · 3 일의 앞쪽 |
     * | +73 시간 · +120 시간 · +167 시간 | `3_3~7일` | 3 일의 뒤쪽 · 7 일의 앞쪽 |
     * | +169 시간 · +30 일 | `4_그뒤` | 7 일의 뒤쪽 |
     *
     * 두 모집단의 칸 집합이 **다르다**는 것도 이 등식이 든다: 평가 모집단에는 마감이 지난 행도,
     * 마감이 빈 행도, 공고 행이 없는 행도 없다(술어가 셋 다 떨군다).
     */
    @Test
    fun `마감 구간의 칸 전수가 두 모집단에서 심은 표본과 같다`() {
        seedSamples()
        val census = runCensusAsReadonlyRole(censusSqlPath(CENSUS_SQL_PROPERTY))

        val buckets = census.filterKeys { it.startsWith(BUCKET_PREFIX) }.mapValues { it.value.toLong() }
        buckets shouldBe
            mapOf(
                "${BUCKET_PREFIX}hdr.0_이미마감" to 2L,
                "${BUCKET_PREFIX}hdr.1_24시간안" to 2L,
                "${BUCKET_PREFIX}hdr.2_1~3일" to 6L,
                "${BUCKET_PREFIX}hdr.3_3~7일" to 3L,
                "${BUCKET_PREFIX}hdr.4_그뒤" to 1L,
                "${BUCKET_PREFIX}hdr.5_마감미정" to 1L,
                "${BUCKET_PREFIX}hdr.6_공고행없음" to 1L,
                "${BUCKET_PREFIX}scan.1_24시간안" to 2L,
                "${BUCKET_PREFIX}scan.2_1~3일" to 5L,
                "${BUCKET_PREFIX}scan.3_3~7일" to 4L,
                "${BUCKET_PREFIX}scan.4_그뒤" to 2L,
            )
    }

    /**
     * ㉢ 의 둘째 축 — 수집한 날. **오늘의 날짜 값은 못박지 않는다**(자정을 걸치면 둘로 갈린다): 라벨의
     * 꼴과 합으로 잠그고, 그 위에 **적재 시각만 뒤로 민 헤더 하나**로 두 뜻을 가른다(r1 vr M-1).
     *
     *  * 그 헤더의 `updated_at` 은 `now()` 그대로다 — 라벨이 `updated_at` 을 읽으면 민 날 라벨이
     *    사라지고 오늘로 간다.
     *  * 그 시각은 KST 00:30 이라 **UTC 로는 전날** 15:30 이다 — 라벨이 UTC 로 서면 민 날 라벨이
     *    사라지고 전날 라벨이 생긴다. 그 전날에는 다른 씨앗이 없으므로 둘째 단언이 공허하지 않다.
     */
    @Test
    fun `요건 헤더의 수집일 칸이 헤더 전수를 덮고 적재 시각의 뜻을 가른다`() {
        seedSamples()
        val census = runCensusAsReadonlyRole(censusSqlPath(CENSUS_SQL_PROPERTY))

        val days = census.filterKeys { it.startsWith(DAY_PREFIX) }
        days.keys.shouldNotBeEmpty()
        days.keys.filterNot { DAY_LABEL.matches(it) }.shouldBeEmpty()
        days.values.sumOf { it.toLong() } shouldBe census.censusCount("B.header_rows")

        val kstDay = censusDayLabel(craftedHeaderAt, CENSUS_LABEL_ZONE)
        val utcDay = censusDayLabel(craftedHeaderAt, ZoneOffset.UTC)
        kstDay shouldNotBe utcDay
        census.censusCount("$DAY_PREFIX$kstDay") shouldBe 1L
        days.keys.filter { it == "$DAY_PREFIX$utcDay" }.shouldBeEmpty()
    }

    /**
     * 표본 — 공고 스물둘과 헤더 열여섯. 축마다 한 벌이고(아래 셋), 마지막 걸음이 헤더 하나의 적재
     * 시각만 뒤로 민다.
     */
    private fun seedSamples() {
        val store = JdbcRequirementStore(dataSource())
        seedPredicateAxis(store)
        seedRoundAxis(store)
        seedDeadlineBoundaries(store)
        craftHeaderCollectionDay()
    }

    /**
     * 술어의 세 성질 — 모집단에 드는 다섯(`NEAR` · `MID` · `WEEK` · `FAR` · `STALE/001`)과 각 성질에서
     * 떨어지는 넷: 상태(`CANCELLED`) · 낡은 차수(`STALE/000`) · 마감 지남(`PAST`) · 마감 부재
     * (`NO-DEADLINE` — `deadline_at > now()` 가 NULL 에서 참이 아니다).
     *
     * 헤더는 모집단 안 셋(수집 1 행 · 수집 0 행 · 실패)과 밖 셋(마감 지남 · 마감 부재 · **공고 행
     * 없음**)이다. 마지막 것은 V13 이 공고 FK 를 두지 않아 성립하는 세계다.
     */
    private fun seedPredicateAxis(store: JdbcRequirementStore) {
        seedNotice("OVL-NEAR", observedAt = now, deadlineAt = now.plus(Duration.ofHours(12)))
        val renoticed = seedNotice("OVL-MID", observedAt = now, deadlineAt = now.plus(Duration.ofDays(2)))
        seedNotice("OVL-WEEK", observedAt = now, deadlineAt = now.plus(Duration.ofDays(5)))
        seedNotice("OVL-FAR", observedAt = now, deadlineAt = now.plus(Duration.ofDays(30)))
        val cancelled = seedNotice("OVL-CANCELLED", observedAt = now, deadlineAt = now.plus(Duration.ofDays(2)))
        seedNotice("OVL-STALE", observedAt = now, deadlineAt = now.plus(Duration.ofDays(5)))
        seedNotice("OVL-STALE", observedAt = now, round = "001", deadlineAt = now.plus(Duration.ofDays(5)))
        seedNotice("OVL-PAST", observedAt = now, deadlineAt = now.minus(Duration.ofDays(2)))
        seedNotice("OVL-NO-DEADLINE", observedAt = now)
        // 상태는 쓰기 경로가 정규화하므로 칸을 직접 고쳐 「옛 행 꼴」을 만든다(하네스의 유일한 길).
        updateNoticeColumn(renoticed, "status", NoticeStatus.Renoticed.name, now.plusSeconds(1))
        updateNoticeColumn(cancelled, "status", NoticeStatus.Cancelled.name, now.plusSeconds(1))

        store.save(noticeIdOf("OVL-NEAR"), RequirementCollection.Collected(listOf(parsedRow())), listOf(null))
        store.save(noticeIdOf("OVL-MID"), RequirementCollection.Collected(emptyList()), emptyList())
        store.save(noticeIdOf("OVL-WEEK"), RequirementCollection.CollectionFailed, emptyList())
        store.save(noticeIdOf("OVL-PAST"), RequirementCollection.Collected(listOf(parsedRow())), listOf(null))
        store.save(noticeIdOf("OVL-NO-DEADLINE"), RequirementCollection.Collected(emptyList()), emptyList())
        store.save(noticeIdOf("OVL-GHOST"), RequirementCollection.Collected(emptyList()), emptyList())
    }

    /**
     * 차수 축 셋(r1 vr H-1) — 셋 다 **모집단에 드는 차수가 `001`** 이고, 낮은 차수 `000` 에 느슨한
     * 조인이 집어 갈 것을 하나씩 둔다. 마감은 셋 다 2 일 뒤라 구간 칸은 `2_1~3일` 이다.
     *
     *  * `TOPCANCEL` — 최고 차수가 취소다. 유효 차수 모집단에서 취소를 빼면 `000` 이 되살아나 모집단에
     *    든다(출하 술어가 모집단에 상태 조건을 걸지 않는 이유).
     *  * `ROUNDHDR` — 헤더가 `000` 에만 있다. 모집단의 `001` 에는 헤더가 없어야 한다.
     *  * `ROUNDROW` — 헤더는 두 차수 모두, 요건 행은 `000` 에만 있다. 모집단의 `001` 은 「헤더는 있고
     *    행은 0」이어야 한다.
     */
    private fun seedRoundAxis(store: JdbcRequirementStore) {
        val deadline = now.plus(Duration.ofDays(2))
        seedNotice("OVL-TOPCANCEL", observedAt = now, deadlineAt = deadline)
        val topCancelled = seedNotice("OVL-TOPCANCEL", observedAt = now, round = "001", deadlineAt = deadline)
        updateNoticeColumn(topCancelled, "status", NoticeStatus.Cancelled.name, now.plusSeconds(1))

        seedNotice("OVL-ROUNDHDR", observedAt = now, deadlineAt = deadline)
        seedNotice("OVL-ROUNDHDR", observedAt = now, round = "001", deadlineAt = deadline)
        store.save(noticeIdOf("OVL-ROUNDHDR"), RequirementCollection.Collected(emptyList()), emptyList())

        seedNotice("OVL-ROUNDROW", observedAt = now, deadlineAt = deadline)
        seedNotice("OVL-ROUNDROW", observedAt = now, round = "001", deadlineAt = deadline)
        store.save(noticeIdOf("OVL-ROUNDROW"), RequirementCollection.Collected(listOf(parsedRow())), listOf(null))
        store.save(noticeIdOf("OVL-ROUNDROW", "001"), RequirementCollection.Collected(emptyList()), emptyList())
    }

    /**
     * 구간 경계 넷의 양쪽(r1 vr H-2) — 공고와 헤더를 **함께** 심어 두 모집단이 같은 칸을 든다. 마감이
     * 지난 하나(`EXPIRED`)는 술어가 떨구므로 `hdr` 에만 든다.
     */
    private fun seedDeadlineBoundaries(store: JdbcRequirementStore) {
        BOUNDARY_OFFSET_HOURS.forEach { (suffix, hours) ->
            val number = "OVL-B$suffix"
            seedNotice(number, observedAt = now, deadlineAt = now.plus(Duration.ofHours(hours)))
            store.save(noticeIdOf(number), RequirementCollection.Collected(emptyList()), emptyList())
        }
    }

    /**
     * `OVL-GHOST` 헤더의 **적재 시각만** 뒤로 민다 — `updated_at` 은 `now()` 그대로다. 이 표에는 그
     * 칸의 UPDATE 를 막는 트리거가 없다(V13 — 헤더는 upsert 대상이고 앱 역할도 UPDATE 를 받는다).
     * 고르는 행이 `GHOST` 인 이유는 그 행의 구간 칸이 마감과 무관(`6_공고행없음`)해서 이 걸음이 구간
     * 기대값을 건드리지 않기 때문이다.
     */
    private fun craftHeaderCollectionDay() {
        dataSource().connection.use { connection ->
            connection.prepareStatement(CRAFT_HEADER_CREATED_AT).use { statement ->
                statement.setObject(1, craftedHeaderAt.atOffset(ZoneOffset.UTC))
                check(statement.executeUpdate() == 1) { "적재 시각을 고친 헤더가 하나가 아니다" }
            }
        }
    }

    private companion object {
        private const val CENSUS_SQL_PROPERTY = "bidvector.census.evaluationRequirementOverlapSql"

        private const val BUCKET_PREFIX = "D.bucket."

        private const val DAY_PREFIX = "E.header_day."

        /** 수집일 라벨의 꼴 — 날 축이 라벨에서 빠지면 이 정규식이 먼저 붉는다. */
        private val DAY_LABEL = Regex("""^E\.header_day\.\d{4}-\d{2}-\d{2}$""")

        /**
         * 경계 넷에서 **한 시간**씩 앞뒤. 기준 시각의 뒤쪽(+1 시간)은 `OVL-NEAR`(+12 시간)가 아니라
         * 이 표의 `24-IN`·`24-OUT` 과 같은 칸이므로 따로 두지 않는다 — 기준 시각 경계가 가르는 것은
         * 「이미 마감인가」이고 그 앞쪽만 새 씨앗이 필요하다.
         */
        private val BOUNDARY_OFFSET_HOURS =
            listOf(
                "EXPIRED" to -1L,
                "24-IN" to 23L,
                "24-OUT" to 25L,
                "3D-IN" to 71L,
                "3D-OUT" to 73L,
                "7D-IN" to 167L,
                "7D-OUT" to 169L,
            )

        private const val CRAFT_HEADER_CREATED_AT =
            "UPDATE notice_requirement SET created_at = ? " +
                "WHERE notice_number = 'OVL-GHOST' AND notice_round = '000'"

        private fun noticeIdOf(
            number: String,
            round: String = "000",
        ) = NoticeId(NoticeNumber.of(number), NoticeRound.of(round))

        private fun parsedRow(): RequirementRow.Parsed =
            RequirementRow.Parsed(
                groupNo = null,
                serialNo = LmtSno("1"),
                sourceField = RequirementSourceField.LcnsLmtNm,
                licenseNames = listOf(LicenseName("토목공사업")),
            )

        /**
         * 질의가 상태 글자를 적은 **그 한 줄**에서 집합을 뽑는다. 표지가 한 번 맞지 않으면 던지고,
         * 뽑은 것이 비어도 던진다(`censusStatusLiterals`) — 빈 집합끼리의 등식은 아무것도 말하지 않는다.
         */
        private fun censusCandidateStatuses(): Set<String> {
            val path: Path = censusSqlPath(CENSUS_SQL_PROPERTY)
            val statusLine = path.readText().lines().singleOrNull { it.contains(CENSUS_STATUS_IN_MARKER) }
            check(statusLine != null) { "질의에서 `$CENSUS_STATUS_IN_MARKER` 줄을 한 번 찾지 못했다: $path" }
            return censusStatusLiterals(statusLine)
        }
    }
}
