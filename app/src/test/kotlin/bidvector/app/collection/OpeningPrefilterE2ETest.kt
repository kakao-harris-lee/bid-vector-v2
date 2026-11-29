package bidvector.app.collection

import bidvector.workflow.evaluation.OPENING_DATE_ZONE
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import java.nio.file.Path
import java.time.LocalDate

/**
 * M16/16A1 E2E — **상세 전 제도 거르기**. 출하 조립을 mock KONEPS 로 기동해 「걸린 공고의 상세 축을
 * 부르지 않는다」를 끝에서 끝으로 잰다(실 KONEPS 호출 없음).
 *
 * 두 갈래를 **차례로** 기동한다(D-6G2c-6) — 공고 목록 갈래가 먼저 돌아 낙찰방법명을 원문에 남기고,
 * 개찰 갈래가 그 값을 읽는다. 한 프로세스에 둘을 켜면 실행 상태 빈이 둘이라 컨텍스트가 뜨지 않는다.
 * 이 순서가 곧 운영의 전제다(D-16A1-7 — 대상 주의 공고 목록이 먼저 있어야 한다).
 *
 * 잠그는 것: ① 꺼지면 지금과 같은 거동(걸릴 공고도 상세를 받는다 · 계수 0) ② 켜지면 걸린 공고의 상세
 * 호출 0 · 사유별 계수가 끝 줄에 실린다 ③ 공고 목록 행이 없거나 방법명이 비면 **거르지 않는다**
 * ④ 표본은 그대로이고 주가 완결(`exit=0`)에 닿는다 ⑤ 다시 돌려도 호출 0(건너뜀이 확정이다)
 * ⑥ 키를 끄면 걸렸던 공고가 **다시 불린다**(되돌림이 산다).
 */
class OpeningPrefilterE2ETest {
    companion object {
        private val e2e = OpeningCollectionE2EHarness()

        @AfterAll
        @JvmStatic
        fun stop() {
            e2e.stop()
        }
    }

    @Test
    fun `꺼지면 걸릴 공고도 상세를 받고 계수가 0 이다`() {
        val nonce = NONCE_PREFIX + "OFF"
        val runState = e2e.freshRunStateDir()
        collectNotices(runState, nonce)

        val (exitCodes, mock) = collectOpenings(runState, nonce, prefilter = false)

        exitCodes shouldContainExactly listOf(0)
        // 걸릴 수 있는 공고 전부가 상세를 받았다 — 꺼진 거동은 거르기 **이전과 같다**.
        mock.reservePriceNotices.size shouldBe CENSUS_NOTICES
        val line = finishedLine()
        line shouldContain "prefilter=NOT_CONSULTED"
        line shouldContain "prefilteredNotices=0"
        line shouldContain "prefilteredAxes=0"
        line shouldContain "prefilterReasons=$ALL_REASONS_ZERO"
        // 표본은 전수 그대로다 — 거르기는 표본을 바꾸지 않는다(D-16A1-2).
        line shouldContain "sampled=$CENSUS_NOTICES"
    }

    @Test
    fun `켜지면 걸린 공고의 상세 호출이 0 이고 사유별 계수가 끝 줄에 실린다`() {
        val nonce = NONCE_PREFIX + "ON"
        val runState = e2e.freshRunStateDir()
        collectNotices(runState, nonce)

        val (exitCodes, mock) = collectOpenings(runState, nonce, prefilter = true)

        exitCodes shouldContainExactly listOf(0)
        mock.reservePriceNotices.size shouldBe KEPT_NOTICES
        mock.openingCompleteNotices.size shouldBe KEPT_NOTICES
        mock.baseAmountNotices.size shouldBe KEPT_NOTICES
        FILTERED_SUFFIXES.forEach { suffix ->
            mock.reservePriceNotices.none { it.endsWith(suffix) } shouldBe true
            mock.openingCompleteNotices.none { it.endsWith(suffix) } shouldBe true
            mock.baseAmountNotices.none { it.endsWith(suffix) } shouldBe true
            mock.formulaANotices.none { it.endsWith(suffix) } shouldBe true
        }
        val line = finishedLine()
        line shouldContain "prefilter=CONSULTED"
        line shouldContain "prefilteredNotices=$FILTERED_NOTICES"
        // 공고 하나가 축 셋·넷을 건너뛴다 — 두 수는 같을 수 없다(한 칸으로 접으면 폭포가 닫히지 않는다).
        line shouldContain "prefilteredAxes=$FILTERED_AXES"
        line shouldContain "prefilterReasons=$EXPECTED_REASONS"
        // 표본은 그대로이고 주가 완결에 닿는다.
        line shouldContain "sampled=$CENSUS_NOTICES"
        line shouldContain "exit=0"
    }

    /**
     * 우회 ⓐ — 같은 방법명(소액수의)인데 한쪽은 걸리고 한쪽은 걸리지 않는다. 용역 마지막 순번은 공고
     * 목록 행이 **아예 없어**(mock 이 그렇게 낸다) 「모름」이고, 모름을 제외로 접으면 공고 목록을 아직
     * 받지 못한 주가 통째로 사라진다. 방법명이 **빈 값**인 순번도 같은 쪽이다.
     */
    @Test
    fun `공고 목록 행이 없거나 방법명이 비면 거르지 않고 상세를 부른다`() {
        val nonce = NONCE_PREFIX + "UNKNOWN"
        val runState = e2e.freshRunStateDir()
        collectNotices(runState, nonce)

        val (_, mock) = collectOpenings(runState, nonce, prefilter = true)

        // 행이 없는 용역 마지막 순번 — 방법명 덮어쓰기가 소액수의인데도 상세가 나갔다.
        mock.reservePriceNotices.count { it.endsWith(NO_NOTICE_ROW_SUFFIX) } shouldBe 1
        // 방법명이 빈 값인 순번 — 업무 둘 모두에서 상세가 나갔다.
        mock.reservePriceNotices.count { it.endsWith(BLANK_METHOD_SUFFIX_CONSTRUCTION) } shouldBe 1
        mock.reservePriceNotices.count { it.endsWith(BLANK_METHOD_SUFFIX_SERVICE) } shouldBe 1
    }

    /** 우회 ⓔ — 건너뜀은 확정이다. 다시 돌려도 그 공고에 예산을 쓰지 않는다(원장 줄 없이 재계산으로). */
    @Test
    fun `다시 돌려도 걸린 공고의 상세 호출이 0 이다`() {
        val nonce = NONCE_PREFIX + "TWICE"
        val runState = e2e.freshRunStateDir()
        collectNotices(runState, nonce)
        collectOpenings(runState, nonce, prefilter = true)

        val (exitCodes, second) = collectOpenings(runState, nonce, prefilter = true)

        exitCodes shouldContainExactly listOf(0)
        FILTERED_SUFFIXES.forEach { suffix ->
            second.reservePriceNotices.none { it.endsWith(suffix) } shouldBe true
        }
        // 이미 받은 축은 이어 돌기가 건너뛴다 — 거르기 계수와 섞이지 않는다(판정 순서).
        second.reservePriceNotices.size shouldBe 0
        finishedLine() shouldContain "prefilteredNotices=$FILTERED_NOTICES"
    }

    /**
     * D-16A1-4 — **키를 끄면 걸렸던 공고가 다시 불린다.** 원장에 결말 줄을 남기지 않기 때문이고, 그것이
     * 이 slice 의 rollback 레버다. 남겼더라면 끈 다음 실행도 그 공고를 영영 부르지 않는다.
     */
    @Test
    fun `켠 뒤 끄면 걸렸던 공고가 다시 불린다`() {
        val nonce = NONCE_PREFIX + "REVERT"
        val runState = e2e.freshRunStateDir()
        collectNotices(runState, nonce)
        collectOpenings(runState, nonce, prefilter = true)

        val (exitCodes, reopened) = collectOpenings(runState, nonce, prefilter = false)

        exitCodes shouldContainExactly listOf(0)
        FILTERED_SUFFIXES.forEach { suffix ->
            reopened.reservePriceNotices.count { it.endsWith(suffix) } shouldBe 1
        }
        reopened.reservePriceNotices.size shouldBe FILTERED_NOTICES
        finishedLine() shouldContain "prefilter=NOT_CONSULTED"
    }

    /** 공고 목록 갈래 — 낙찰방법명을 원문에 남긴다. 개찰 갈래는 **이 값을** 읽는다. */
    private fun collectNotices(
        runState: Path,
        nonce: String,
    ) {
        e2e.bootAndRun(
            extra =
                mapOf(
                    // 두 배선을 함께 켜지 않는다(D-6G2c-6) — 실행 상태 빈이 둘이면 컨텍스트가 뜨지 않는다.
                    "bidvector.opening-collection.mode" to "off",
                    "bidvector.collection.mode" to "once",
                    "bidvector.collection.from" to TODAY.toString(),
                    "bidvector.collection.to" to TODAY.toString(),
                    "bidvector.collection.categories" to "construction,service",
                    "bidvector.collection.calls-per-day" to CALL_CAP,
                    "bidvector.collection.calls-total" to CALL_CAP,
                    "bidvector.collection.run-state-dir" to runState.toString(),
                ),
            nonce = nonce,
            reuseRunState = true,
            awardMethodNames = AWARD_METHOD_NAMES,
        )
    }

    private fun collectOpenings(
        runState: Path,
        nonce: String,
        prefilter: Boolean,
    ) = e2e.bootAndRun(
        extra =
            e2e.censusSample() +
                mapOf(
                    "bidvector.opening-collection.run-state-dir" to runState.toString(),
                    "bidvector.opening-collection.calls-per-day" to CALL_CAP,
                    "bidvector.opening-collection.calls-total" to CALL_CAP,
                    "bidvector.opening-collection.detail-prefilter" to prefilter.toString(),
                ),
        nonce = nonce,
        reuseRunState = true,
        awardMethodNames = AWARD_METHOD_NAMES,
    )

    private fun finishedLine(): String = e2e.capturedLog().lines().last { it.contains("opening-collection finished") }
}

private val TODAY: LocalDate = LocalDate.now(OPENING_DATE_ZONE)

/**
 * mock 의 표식 — **test 마다 다르다.** 한 test 안의 두 갈래(공고 목록·개찰)는 같은 번호를 봐야 하고,
 * test 사이에는 **달라야** 한다: 이 클래스의 test 들이 한 Postgres 컨테이너를 공유하므로 앞 test 가
 * 적재한 원문이 뒤 test 의 이어 돌기를 「이미 받았다」로 만들어 재려는 거동이 사라진다(실측 — 첫 판에서
 * 표식을 고정했더니 꺼진 실행의 상세 호출이 12 가 아니라 7 이었다).
 */
private const val NONCE_PREFIX = "PREFILTER"

/** 이 판은 상한을 재지 않는다 — 세 번 기동해도 남는 값. */
private const val CALL_CAP = "10000"

/** 전수 표본 — 업무 둘 × 슬롯당 여섯. 어느 순번이 뽑히는가가 seed 에 달리지 않게 전수로 둔다. */
private const val CENSUS_NOTICES = NOTICES_PER_SLOT * DIVISIONS

/**
 * 순번별 낙찰방법명(M16/16A1) — 업무 둘에 **같은 표**가 적용된다. 그래서 마지막 순번이 두 사실을
 * 가른다: 공사에는 공고 목록 행이 있어 걸리고, 용역에는 그 행이 없어 걸리지 않는다(우회 ⓐ).
 */
private val AWARD_METHOD_NAMES =
    mapOf(
        1 to "소액수의견적-소액수의견적(2인 이상 견적)",
        2 to "중소기업자간 경쟁물품 계약이행능력심사",
        3 to "협상에 의한 계약",
        // 빈 값 — 「행은 있고 방법명이 없다」. 거르지 않는다.
        4 to "",
        // 5 는 덮지 않는다 — 기본값(적격심사 계열)이라 거르지 않는다.
        6 to "소액수의견적",
    )

/** 걸리는 공고의 번호 접미 — 공사 넷(1·2·3·6) · 용역 셋(1·2·3). */
private val FILTERED_SUFFIXES =
    listOf("-CNSTWK-0001", "-CNSTWK-0002", "-CNSTWK-0003", "-CNSTWK-0006", "-SERVC-0001", "-SERVC-0002", "-SERVC-0003")

private const val NO_NOTICE_ROW_SUFFIX = "-SERVC-0006"
private const val BLANK_METHOD_SUFFIX_CONSTRUCTION = "-CNSTWK-0004"
private const val BLANK_METHOD_SUFFIX_SERVICE = "-SERVC-0004"

private val FILTERED_NOTICES = FILTERED_SUFFIXES.size
private val KEPT_NOTICES = CENSUS_NOTICES - FILTERED_NOTICES

private const val CONSTRUCTION_AXES = 4
private const val SERVICE_AXES = 3
private const val FILTERED_CONSTRUCTION_NOTICES = 4
private const val FILTERED_SERVICE_NOTICES = 3

/**
 * 건너뛴 **호출** 수 — 공사는 축 넷, 용역은 셋이다(A값은 공사만). 공고 수(7)와 다른 수인 것이 두
 * 계수를 가른 이유다. **위 상수들 뒤에 선다** — 최상위 프로퍼티는 선언 순서로 초기화된다.
 */
private const val FILTERED_AXES =
    FILTERED_CONSTRUCTION_NOTICES * CONSTRUCTION_AXES + FILTERED_SERVICE_NOTICES * SERVICE_AXES

private const val ALL_REASONS_ZERO =
    "SMALL_SUM_QUOTE:0,SME_COMPETITION_SCREENING:0,SHIP_MANUFACTURING:0,NOT_QUALIFICATION_SCREENING:0"

/** 소액수의 셋(공사 1·6 · 용역 1) · 중소기업자간 둘 · 선박 0 · 적격심사 아님 둘. */
private const val EXPECTED_REASONS =
    "SMALL_SUM_QUOTE:3,SME_COMPETITION_SCREENING:2,SHIP_MANUFACTURING:0,NOT_QUALIFICATION_SCREENING:2"
