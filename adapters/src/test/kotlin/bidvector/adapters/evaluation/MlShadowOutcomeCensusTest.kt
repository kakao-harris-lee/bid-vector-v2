package bidvector.adapters.evaluation

import bidvector.adapters.ml.JdbcMlShadowRecordStore
import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.decision.MlUnavailableReason
import bidvector.procurement.BusinessDivision
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.NoticeRound
import bidvector.workflow.evaluation.CompetitionSampleSupply
import bidvector.workflow.evaluation.MlShadowRecord
import bidvector.workflow.evaluation.MlShadowRunId
import bidvector.workflow.evaluation.PricePathOutcome
import bidvector.workflow.evaluation.SampleExclusionReason
import bidvector.workflow.evaluation.SampleTally
import bidvector.workflow.event.CorrelationId
import bidvector.workflow.prediction.UnmeasurableReason
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/**
 * chore/census-eval-overlap (계약 D-2 · D-5) — **ML shadow 기록의 결말** 조사 질의를 이주가 끝난 실
 * DB 에서 **읽기 역할로** 돌려, 결말·사유·업무구분별 수와 **표본 수의 꼴**이 심은 표본과 같은지 잰다.
 *
 * 기록은 **출하 쓰기 경로**(`JdbcMlShadowRecordStore`)로 심는다 — 결말과 사유의 글자가 그 매퍼에서
 * 나와야 「질의가 세는 어휘」가 출하가 적는 어휘와 같다.
 *
 * **적재 시각만 소유자 접속으로 심는다.** V31 은 `created_at` 을 DB 가 찍게 두고 앱 역할의 INSERT
 * 열 집합에서 그 칸을 뺐다(보존 cutoff 를 영영 지나지 않는 행을 막는 자리다). 그래서 「최근 이레」
 * 창의 **경계 양쪽**을 재려면 그 칸을 지정해 심는 길밖에 없고, 그 길은 소유자뿐이다 —
 * `PersistenceTestSupport.updateNoticeColumn` 이 「옛 행 꼴」을 재현하는 것과 같은 성질의 예외다.
 *
 * **시각은 `now()` 기준 상대값이다.** 창의 끝(이레)에서 한 시간씩 떨어진 두 행이 경계를 가른다.
 * **오늘의 날 라벨은 값을 못박지 않는다**(자정을 걸치면 둘로 갈린다 — 꼴과 합으로 잠근다). 대신
 * KST 00:30 에 적재한 행 하나가 날 라벨의 **띠**를 가르고(r1 vr M-1), 가장 이른 기록은 그 시각을
 * 이 하네스가 정했으므로 값까지 못박는다. 시계는 [now] 를 **한 번만** 읽어 파생한다.
 */
class MlShadowOutcomeCensusTest : PersistenceTestSupport() {
    private val now: Instant = Instant.now()

    /** 창 안쪽·바깥쪽 — 이레 경계에서 한 시간씩. 바깥쪽이 **가장 이른 기록**이기도 하다. */
    private val windowInside: Instant = now.minus(Duration.ofHours(WINDOW_HOURS - 1))

    private val windowOutside: Instant = now.minus(Duration.ofHours(WINDOW_HOURS + 1))

    /** 날 라벨의 띠를 가르는 시각 — KST 00:30 이라 UTC 로는 전날이고, 창 안쪽이다. */
    private val craftedDayAt: Instant = censusKstEarlyMorning(now, daysBack = 2)

    /**
     * ㉠ — 전수 · run 수 · 양 끝의 시각. 두 run 을 심어 「run 수」가 행 수와 다른 축임을 세운다.
     *
     * **가장 이른 기록은 값까지 못박는다**(r1 vr M-1): 그 행의 적재 시각은 이 하네스가 정했으므로
     * 자정·분 경계에 걸리지 않는다. 가장 늦은 기록은 DB 의 `now()` 라 값을 정할 수 없어 꼴과 **순서**
     * 로 잠근다 — 둘을 맞바꾸는 변이는 그 순서에서 붉는다.
     */
    @Test
    fun `전수와 run 수와 양 끝의 시각이 심은 표본과 같다`() {
        seedSamples()
        val census = runCensusAsReadonlyRole(censusSqlPath(CENSUS_SQL_PROPERTY))

        census.censusCount("A.rows") shouldBe 16L
        census.censusCount("A.runs") shouldBe 2L
        census.getValue("A.first_recorded") shouldBe censusMinuteLabel(windowOutside)
        MINUTE_STAMP.matches(census.getValue("A.last_recorded")) shouldBe true
        census.getValue("A.first_recorded") shouldBeLessThan census.getValue("A.last_recorded")
    }

    /**
     * ㉡ — 결말 × 사유. 칸 전수를 등식으로 맞대므로 **그룹 칸을 바꿔치우는 변이**가 여기서 붉는다.
     * 사유가 없는 결말(`BASE_AMOUNT_ABSENT`)이 `(없음)` 으로 묶이는 것도 이 등식이 든다.
     */
    @Test
    fun `결말 × 사유 칸 전수가 심은 표본과 같다`() {
        seedSamples()
        val census = runCensusAsReadonlyRole(censusSqlPath(CENSUS_SQL_PROPERTY))

        census.filterKeys { it.startsWith(OUTCOME_PREFIX) }.mapValues { it.value.toLong() } shouldBe
            mapOf(
                "${OUTCOME_PREFIX}BASE_AMOUNT_ABSENT.(없음)" to 7L,
                "${OUTCOME_PREFIX}UNMEASURABLE.INSUFFICIENT_SAMPLES" to 4L,
                "${OUTCOME_PREFIX}UNAVAILABLE.CIRCUIT_OPEN" to 4L,
                "${OUTCOME_PREFIX}SAMPLES_UNAVAILABLE.TRANSPORT_FAILED" to 1L,
            )
    }

    /**
     * ㉢ — 최근 이레의 날 × 결말. **창의 경계 양쪽**을 잰다: 이레에서 한 시간 안쪽으로 심은 행은
     * 들고, 한 시간 바깥으로 심은 행은 들지 않는다(그래서 합이 전수보다 하나 적다).
     *
     * **오늘의 날짜 값은 못박지 않는다**(자정을 걸치면 둘로 갈린다) — 라벨의 꼴과 결말 축의 집합과
     * 합으로 잠근다. 그 위에 **KST 00:30 에 적재한 행 하나**가 띠를 가른다(r1 vr M-1): 라벨이 UTC 로
     * 서면 그 행의 라벨이 전날로 가고, 그 전날에는 다른 씨앗이 없으므로 둘째 단언이 공허하지 않다.
     */
    @Test
    fun `최근 이레 창이 경계 양쪽을 가르고 날 × 결말로 갈린다`() {
        seedSamples()
        val census = runCensusAsReadonlyRole(censusSqlPath(CENSUS_SQL_PROPERTY))

        val recent = census.filterKeys { it.startsWith(DAY_PREFIX) }
        recent.keys.shouldNotBeEmpty()
        recent.keys.filterNot { DAY_OUTCOME_LABEL.matches(it) }.shouldBeEmpty()
        recent.keys.map { it.substringAfterLast('.') }.toSet() shouldBe
            setOf("BASE_AMOUNT_ABSENT", "UNMEASURABLE", "UNAVAILABLE", "SAMPLES_UNAVAILABLE")
        recent.values.sumOf { it.toLong() } shouldBe census.censusCount("A.rows") - 1L

        val kstDay = censusDayLabel(craftedDayAt, CENSUS_LABEL_ZONE)
        val utcDay = censusDayLabel(craftedDayAt, ZoneOffset.UTC)
        kstDay shouldNotBe utcDay
        census.censusCount("$DAY_PREFIX$kstDay.BASE_AMOUNT_ABSENT") shouldBe 1L
        recent.keys.filter { it.startsWith("$DAY_PREFIX$utcDay.") }.shouldBeEmpty()
    }

    /**
     * ㉣ — 업무구분 × 결말과, 이어 붙지 않는 행. 다섯이 함께 공허하지 않아야 한다: 업무구분이 있는
     * 공고 · 업무구분이 빈 공고 · **공고 행이 아예 없는 기록** · 차수가 **높은** 공고 행만 있는
     * 기록 · 차수가 같은 행과 **낮은** 행이 함께 있는 기록.
     *
     * 뒤의 둘이 조인의 차수 키를 **양쪽 방향으로** 잠근다 — 업무구분을 서로 다르게 둬 어느 쪽이
     * 새는지가 라벨로 드러난다.
     *
     *  * `SHD-ROUND` — 공고는 `001`, 기록은 `000`. 이어 붙지 **않아야** 한다. 키가 `>=` 로 느슨해지면
     *    §D 에 **물품** 칸이 생기고 `E.not_joined` 가 하나 준다(r1 vr H-1).
     *  * `SHD-LOWROUND` — 공고는 `000`(외자)·`001`(용역), 기록은 `001`. **용역**에만 붙어야 한다.
     *    키가 `<=` 로 느슨해지면 그 기록이 두 행에 붙어 §D 에 **외자** 칸이 생기고 `A.rows` 자체가
     *    하나 는다(r2 vr M-2).
     */
    @Test
    fun `업무구분 × 결말과 이어 붙지 않는 행이 전수를 덮는다`() {
        seedSamples()
        val census = runCensusAsReadonlyRole(censusSqlPath(CENSUS_SQL_PROPERTY))

        val joined = census.filterKeys { it.startsWith(DIVISION_PREFIX) }.mapValues { it.value.toLong() }
        joined shouldBe
            mapOf(
                "${DIVISION_PREFIX}${BusinessDivision.CONSTRUCTION.label}.BASE_AMOUNT_ABSENT" to 1L,
                "${DIVISION_PREFIX}${BusinessDivision.SERVICE.label}.UNMEASURABLE" to 1L,
                "${DIVISION_PREFIX}(없음).UNAVAILABLE" to 1L,
                "${DIVISION_PREFIX}${BusinessDivision.SERVICE.label}.BASE_AMOUNT_ABSENT" to 1L,
            )
        census.censusCount("E.not_joined") shouldBe 12L
        joined.values.sum() + census.censusCount("E.not_joined") shouldBe census.censusCount("A.rows")
    }

    /**
     * ㉤ — 결말 × 표본 수의 꼴, 그리고 1 건 이상인 행의 결말별 최소 · 중앙 · 최대. 칸 전수를 등식으로
     * 맞대므로 **꼴 판정을 바꿔치우는 변이**(`IS NULL` ↔ `= 0`)가 여기서 붉는다.
     *
     * 심은 값이 세 가지를 함께 가른다.
     *
     *  * **꼴 셋의 경계** — `BASE_AMOUNT_ABSENT` · `SAMPLES_UNAVAILABLE` 은 늘 「조회 안 함」(NULL),
     *    `UNMEASURABLE` 에 계수 0 이 하나, 나머지는 1 건 이상이다. 그 0 은 **하네스가 적은 계수**지
     *    조회 뒤의 0 이 아니다(제외 3 을 함께 싣는다) — 0 의 까닭을 가르는 것은 이 질의의 물음 밖이고
     *    (SQL 머리말) 여기서 재는 것은 꼴의 경계다.
     *  * **계수 0 이 셋 모집단에서 빠지는가** — `UNMEASURABLE` 의 표본은 `{0, 4, 5, 9}` 이고 셋은
     *    `{4, 5, 9}` 에서 나온다. 0 이 새면 최소가 0, 중앙이 4 가 되어 둘이 함께 붉는다.
     *  * **중앙값이 관측된 값인가** — `UNAVAILABLE` 의 표본은 **짝수 개** `{1, 3, 4, 10}` 이라
     *    `percentile_disc` 는 3 을, `percentile_cont` 는 어느 행도 갖지 않은 3.5 를 낸다.
     *    `UNMEASURABLE` 쪽은 홀수 개라 둘이 같은 5 를 낸다 — 가르는 것은 짝수 쪽이다.
     */
    @Test
    fun `표본 수의 꼴 셋과 결말별 최소 · 중앙 · 최대가 심은 표본과 같다`() {
        seedSamples()
        val census = runCensusAsReadonlyRole(censusSqlPath(CENSUS_SQL_PROPERTY))

        census.filterKeys { it.startsWith(SHAPE_PREFIX) }.mapValues { it.value.toLong() } shouldBe
            mapOf(
                "${SHAPE_PREFIX}BASE_AMOUNT_ABSENT.0_조회안함" to 7L,
                "${SHAPE_PREFIX}SAMPLES_UNAVAILABLE.0_조회안함" to 1L,
                "${SHAPE_PREFIX}UNMEASURABLE.1_영건" to 1L,
                "${SHAPE_PREFIX}UNMEASURABLE.2_한건이상" to 3L,
                "${SHAPE_PREFIX}UNAVAILABLE.2_한건이상" to 4L,
            )
        census.filterKeys { it.startsWith(SPREAD_PREFIX) } shouldBe
            mapOf(
                "${SPREAD_PREFIX}UNMEASURABLE.1_최소" to "4",
                "${SPREAD_PREFIX}UNMEASURABLE.2_중앙" to "5",
                "${SPREAD_PREFIX}UNMEASURABLE.3_최대" to "9",
                "${SPREAD_PREFIX}UNAVAILABLE.1_최소" to "1",
                "${SPREAD_PREFIX}UNAVAILABLE.2_중앙" to "3",
                "${SPREAD_PREFIX}UNAVAILABLE.3_최대" to "10",
            )
    }

    /**
     * 표본 — 기록 열여섯.
     *
     * 일곱은 **공고 조인 축**이다: 공고가 이어 붙는 셋(공사 · 용역 · 업무구분이 빈 공고) · 공고 행이
     * 없는 둘(그 가운데 하나는 **다른 run** 이다 — `A.runs` 가 행 수와 다른 축임을 세운다) · **차수가
     * 어긋나는 둘**(`SHD-ROUND` — 공고는 `001`, 기록은 `000` · `SHD-LOWROUND` — 공고는 `000` 과
     * `001`, 기록은 `001`). 셋은 출하 경로를 지나지 않고 적재 시각을 지정해 심고(창의 경계 둘 + 날
     * 라벨의 띠 하나), 여섯은 표본 수의 꼴과 셋을 가르려고 계수만 달리해 심는다(그 값이 재는 것은
     * ㉤ test 의 KDoc).
     *
     * **표본 수를 담는 결말이 둘뿐이다.** 출하 매퍼는 `SAMPLES_UNAVAILABLE` 과 `BASE_AMOUNT_ABSENT`
     * 에 계수를 싣지 않고(`bindTally(null)`), `PREDICTED` 는 V31 의 짝 CHECK 가 율 · 불확실성 ·
     * release · 금액을 **전부** 요구한다. 꼴의 「계수 0」과 「1 건 이상」을 출하 경로로 심을 수 있는
     * 갈래는 `UNMEASURABLE` 과 `UNAVAILABLE` 이고, 그래서 셋의 모집단이 그 둘이다.
     */
    private fun seedSamples() {
        val account = testAccount()
        val store = JdbcMlShadowRecordStore(dataSource())
        seedJoinAxis(store, account)
        seedStampAxis(account)
        seedSampleCountAxis(store, account)
    }

    /**
     * 공고 조인 축 — 업무구분 있는 둘 · 빈 하나 · 공고 행 없는 둘 · **차수가 어긋나는 둘**(기록보다
     * 높은 차수만 있는 `SHD-ROUND` · 기록과 같은 차수와 **낮은** 차수가 함께 있는 `SHD-LOWROUND`).
     * 뒤의 둘이 조인의 차수 키를 양쪽 방향으로 잠근다.
     */
    private fun seedJoinAxis(
        store: JdbcMlShadowRecordStore,
        account: AccountId,
    ) {
        seedNotice("SHD-CONSTRUCTION", observedAt = now, businessDivision = BusinessDivision.CONSTRUCTION)
        seedNotice("SHD-SERVICE", observedAt = now, businessDivision = BusinessDivision.SERVICE)
        seedNotice("SHD-NO-DIVISION", observedAt = now)
        // 공고 행은 차수 `001` 뿐이다 — 기록의 차수(`000`)와 다르므로 이어 붙지 않아야 한다.
        seedNotice("SHD-ROUND", observedAt = now, round = "001", businessDivision = BusinessDivision.GOODS)
        // 기록은 차수 `001` 이고 공고 행은 `000` 과 `001` 둘 다 — 업무구분을 달리 둬 느슨한 조인이
        // **낮은** 차수를 집어 가면 §D 에 외자 칸이 더 생긴다(r2 vr M-2 의 반대 방향).
        seedNotice("SHD-LOWROUND", observedAt = now, businessDivision = BusinessDivision.FOREIGN)
        seedNotice("SHD-LOWROUND", observedAt = now, round = "001", businessDivision = BusinessDivision.SERVICE)

        store.record(recordOf(account, RUN_A, "SHD-CONSTRUCTION", PricePathOutcome.BaseAmountAbsent))
        store.record(
            recordOf(
                account,
                RUN_A,
                "SHD-SERVICE",
                PricePathOutcome.Unmeasurable(UnmeasurableReason.InsufficientSamples, tally()),
            ),
        )
        store.record(
            recordOf(
                account,
                RUN_A,
                "SHD-NO-DIVISION",
                PricePathOutcome.PredictionUnavailable(MlUnavailableReason.CircuitOpen, tally()),
            ),
        )
        store.record(
            recordOf(
                account,
                RUN_A,
                "SHD-GHOST",
                PricePathOutcome.SamplesUnavailable(
                    CompetitionSampleSupply.Unavailable(MlUnavailableReason.TransportFailed),
                ),
            ),
        )
        store.record(recordOf(account, RUN_B, "SHD-SECOND-RUN", PricePathOutcome.BaseAmountAbsent))
        store.record(recordOf(account, RUN_A, "SHD-ROUND", PricePathOutcome.BaseAmountAbsent))
        store.record(recordOf(account, RUN_A, "SHD-LOWROUND", PricePathOutcome.BaseAmountAbsent, round = "001"))
    }

    /** 시각 축 — 창 경계의 양쪽과, 날 라벨의 띠를 가르는 KST 00:30. */
    private fun seedStampAxis(account: AccountId) {
        seedAt(account, "SHD-WINDOW-IN", windowInside)
        seedAt(account, "SHD-WINDOW-OUT", windowOutside)
        seedAt(account, "SHD-DAY-KST", craftedDayAt)
    }

    /** 표본 수 축 — 계수만 달리한 여섯. 어느 값이 무엇을 가르는지는 ㉤ test 의 KDoc 이 든다. */
    private fun seedSampleCountAxis(
        store: JdbcMlShadowRecordStore,
        account: AccountId,
    ) {
        seedSpread(store, account, "UNMEASURABLE", UNMEASURABLE_EXTRA_COUNTS) {
            PricePathOutcome.Unmeasurable(UnmeasurableReason.InsufficientSamples, it)
        }
        seedSpread(store, account, "UNAVAILABLE", UNAVAILABLE_EXTRA_COUNTS) {
            PricePathOutcome.PredictionUnavailable(MlUnavailableReason.CircuitOpen, it)
        }
    }

    /** 계수만 달리한 행들 — 공고를 심지 않으므로 §D 의 모집단 밖이고 `E.not_joined` 에 든다. */
    private fun seedSpread(
        store: JdbcMlShadowRecordStore,
        account: AccountId,
        label: String,
        counts: List<Int>,
        outcomeOf: (SampleTally) -> PricePathOutcome,
    ) = counts.forEach { count ->
        store.record(recordOf(account, RUN_A, "SHD-$label-$count", outcomeOf(tally(count))))
    }

    /**
     * 적재 시각을 지정해 한 행을 심는다 — 결말은 사유도 값 칸도 없는 갈래 하나로 고정한다(V31 의 짝
     * CHECK 가 나머지를 전부 NULL 로 요구한다). 재는 축은 **시각**이지 결말이 아니다.
     *
     * **시각은 이 하네스가 정한다**(DB 의 `now() - interval` 이 아니라) — 기댓값을 같은 `Instant` 에서
     * 뽑아야 자정·분 경계에서 두 번째 시계 읽기가 생기지 않는다.
     */
    private fun seedAt(
        account: AccountId,
        number: String,
        createdAt: Instant,
    ) {
        dataSource().connection.use { connection ->
            connection.prepareStatement(STAMPED_INSERT).use { statement ->
                statement.setString(1, RUN_A)
                statement.setLong(2, account.value)
                statement.setString(3, number)
                statement.setString(4, "corr-$number")
                statement.setObject(5, createdAt.atOffset(ZoneOffset.UTC))
                check(statement.executeUpdate() == 1) { "적재된 행이 하나가 아니다: $number" }
            }
        }
    }

    private fun recordOf(
        account: AccountId,
        runId: String,
        number: String,
        outcome: PricePathOutcome,
        round: String = "000",
    ) = MlShadowRecord(
        runId = MlShadowRunId(runId),
        account = account,
        noticeId = NoticeId(NoticeNumber.of(number), NoticeRound.of(round)),
        correlationId = CorrelationId("corr-$number"),
        outcome = outcome,
        elapsed = Duration.ofMillis(7),
    )

    private companion object {
        private const val CENSUS_SQL_PROPERTY = "bidvector.census.mlShadowOutcomeSql"

        private const val RUN_A = "census-run-a"

        private const val RUN_B = "census-run-b"

        private const val OUTCOME_PREFIX = "B.outcome_reason."

        private const val DAY_PREFIX = "C.day_outcome."

        private const val DIVISION_PREFIX = "D.division_outcome."

        private const val SHAPE_PREFIX = "F.sample_shape."

        private const val SPREAD_PREFIX = "F.sample_spread."

        /** 공고가 이어 붙는 두 행의 표본 수 — `UNMEASURABLE` 과 `UNAVAILABLE` 의 셋에 **함께** 든다. */
        private const val JOINED_SAMPLE_COUNT = 4

        private val UNMEASURABLE_EXTRA_COUNTS = listOf(0, 5, 9)

        private val UNAVAILABLE_EXTRA_COUNTS = listOf(1, 3, 10)

        private val DAY_OUTCOME_LABEL = Regex("""^C\.day_outcome\.\d{4}-\d{2}-\d{2}\.[A-Z_]+$""")

        private val MINUTE_STAMP = Regex("""^\d{4}-\d{2}-\d{2} \d{2}:\d{2}$""")

        /** 최근 창의 길이 — 질의의 `interval '7 days'` 와 같은 길이이고, 경계 씨앗이 이 값에서 선다. */
        private const val WINDOW_HOURS = 24L * 7

        private const val STAMPED_INSERT =
            "INSERT INTO ml_shadow_prediction " +
                "(run_id, account_id, notice_number, notice_round, correlation_id, " +
                "outcome, elapsed_millis, created_at) " +
                "VALUES (?, ?, ?, '000', ?, 'BASE_AMOUNT_ABSENT', 0, ?)"

        private fun tally(count: Int = JOINED_SAMPLE_COUNT) =
            SampleTally(count = count, excluded = mapOf(SampleExclusionReason.RANK_ONE_RATE_MISSING to 3))
    }
}
