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
import org.junit.jupiter.api.Test
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import kotlin.io.path.readText

/**
 * chore/census-eval-overlap (계약 D-1 · D-5) — **평가 모집단 ∩ 저장된 요건** 조사 질의를 이주가 끝난
 * 실 DB 에서 **읽기 역할로** 돌려, 구간·겹침의 수가 심은 표본과 같은지 잰다.
 *
 * **빈 표에서 초록인 test 를 두지 않는다**(계약 D-5) — 질의가 아무것도 세지 않아도 빈 표에서는
 * 0 == 0 이다. 그래서 표본을 심고 **구간 경계의 양쪽**에 행을 둔다: 24 시간 · 3 일 · 7 일의 세
 * 경계마다 앞뒤로 하나씩이고, 마감이 지난 행 · 마감이 비어 있는 행 · 공고 행이 아예 없는 헤더가
 * 나머지 세 칸을 채운다.
 *
 * **시각은 `now()` 기준 상대값이다.** 질의는 DB 의 `now()` 를 쓰고(읽기 통로가 인자를 받지 않는다)
 * 이 하네스는 자기 `Instant.now()` 를 쓴다 — 그 둘은 밀리초 다르므로 표본을 경계에서 **반나절
 * 이상** 떨어뜨려 그 차이가 어느 행도 가르지 못하게 한다. 자정·초 경계도 같은 여유로 비킨다.
 *
 * **질의 문자열을 이 test 가 다시 적지 않는다** — 커밋된 질의 파일에서 본문을 뽑아 그대로 돌린다
 * (`CensusReadonlyQuery.kt`). 경로는 Gradle 이 선언 입력과 함께 넘긴다.
 */
class EvaluationRequirementOverlapCensusTest : PersistenceTestSupport() {
    private val now: Instant = Instant.now()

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
     */
    @Test
    fun `모집단의 수와 요건 겹침이 심은 표본과 같다`() {
        seedSamples()
        val census = runCensusAsReadonlyRole(censusSqlPath(CENSUS_SQL_PROPERTY))

        census.censusCount("A.notice_rows") shouldBe 9L
        census.censusCount("B.scanned") shouldBe 5L
        census.censusCount("B.header_rows") shouldBe 6L
        census.censusCount("C.scanned_with_header") shouldBe 3L
        census.censusCount("C.scanned_with_rows") shouldBe 1L
        census.censusCount("C.scanned_without_header") shouldBe 2L
        census.censusCount("C.scanned_header_status.COLLECTED") shouldBe 2L
        census.censusCount("C.scanned_header_status.FAILED") shouldBe 1L
    }

    /**
     * ㉢ 과 ㉣ — 두 모집단이 **같은 구간 식**을 지난다. 칸 전수를 등식으로 맞대므로 경계 하나를
     * 옮기는 변이가 여기서 붉는다(없는 칸이 조용히 0 으로 읽히지 않게 **집합째** 비교한다).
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
                "${BUCKET_PREFIX}hdr.0_이미마감" to 1L,
                "${BUCKET_PREFIX}hdr.1_24시간안" to 1L,
                "${BUCKET_PREFIX}hdr.2_1~3일" to 1L,
                "${BUCKET_PREFIX}hdr.3_3~7일" to 1L,
                "${BUCKET_PREFIX}hdr.5_마감미정" to 1L,
                "${BUCKET_PREFIX}hdr.6_공고행없음" to 1L,
                "${BUCKET_PREFIX}scan.1_24시간안" to 1L,
                "${BUCKET_PREFIX}scan.2_1~3일" to 1L,
                "${BUCKET_PREFIX}scan.3_3~7일" to 2L,
                "${BUCKET_PREFIX}scan.4_그뒤" to 1L,
            )
    }

    /**
     * ㉢ 의 둘째 축 — 수집한 날. **날짜 값을 못박지 않는다**: 그 라벨은 DB 가 찍은 `created_at` 을
     * KST 로 본 것이라 자정을 걸치면 둘로 갈린다. 대신 ⓐ 라벨의 **꼴**과 ⓑ 그 합이 헤더 전수와
     * 같음을 잰다 — 날 축이 라벨에서 빠지면 ⓐ 가, 모집단이 바뀌면 ⓑ 가 붉는다.
     */
    @Test
    fun `요건 헤더의 수집일 칸이 헤더 전수를 덮는다`() {
        seedSamples()
        val census = runCensusAsReadonlyRole(censusSqlPath(CENSUS_SQL_PROPERTY))

        val days = census.filterKeys { it.startsWith(DAY_PREFIX) }
        days.keys.shouldNotBeEmpty()
        days.keys.filterNot { DAY_LABEL.matches(it) }.shouldBeEmpty()
        days.values.sumOf { it.toLong() } shouldBe census.censusCount("B.header_rows")
    }

    /**
     * 표본 — 아홉 행과 헤더 여섯.
     *
     * 평가 모집단에 드는 것은 다섯이다(`NEAR` · `MID` · `WEEK` · `FAR` · `STALE/001`). 나머지 넷은
     * 술어의 세 성질에서 각각 떨어진다: 상태(`CANCELLED`) · 낡은 차수(`STALE/000`) · 마감 지남
     * (`PAST`) · 마감 부재(`NO-DEADLINE` — `deadline_at > now()` 가 NULL 에서 참이 아니다).
     *
     * 헤더는 모집단 안 셋(수집 1 행 · 수집 0 행 · 실패)과 밖 셋(마감 지남 · 마감 부재 · **공고 행
     * 없음**)이다. 마지막 것은 V13 이 공고 FK 를 두지 않아 성립하는 세계다.
     */
    private fun seedSamples() {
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

        val store = JdbcRequirementStore(dataSource())
        store.save(noticeIdOf("OVL-NEAR"), RequirementCollection.Collected(listOf(parsedRow())), listOf(null))
        store.save(noticeIdOf("OVL-MID"), RequirementCollection.Collected(emptyList()), emptyList())
        store.save(noticeIdOf("OVL-WEEK"), RequirementCollection.CollectionFailed, emptyList())
        store.save(noticeIdOf("OVL-PAST"), RequirementCollection.Collected(listOf(parsedRow())), listOf(null))
        store.save(noticeIdOf("OVL-NO-DEADLINE"), RequirementCollection.Collected(emptyList()), emptyList())
        store.save(noticeIdOf("OVL-GHOST"), RequirementCollection.Collected(emptyList()), emptyList())
    }

    private companion object {
        private const val CENSUS_SQL_PROPERTY = "bidvector.census.evaluationRequirementOverlapSql"

        private const val BUCKET_PREFIX = "D.bucket."

        private const val DAY_PREFIX = "E.header_day."

        /** 수집일 라벨의 꼴 — 날 축이 라벨에서 빠지면 이 정규식이 먼저 붉는다. */
        private val DAY_LABEL = Regex("""^E\.header_day\.\d{4}-\d{2}-\d{2}$""")

        private fun noticeIdOf(number: String) = NoticeId(NoticeNumber.of(number), NoticeRound.of("000"))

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
