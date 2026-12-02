package bidvector.adapters.evaluation

import bidvector.adapters.persistence.JdbcNoticeRepository
import bidvector.adapters.persistence.PersistenceTestSupport
import bidvector.procurement.BusinessDivision
import bidvector.procurement.CategoryCode
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.PersistOutcome
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceEndpoint
import bidvector.sharedkernel.NoticeRound
import bidvector.workflow.evaluation.PrefilterSource
import bidvector.workflow.evaluation.WatchSubjectOutcome
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import java.sql.SQLException
import java.time.Instant

/**
 * **사전 거르기가 서는 전제를 칸마다 잠근다**(M17/17B E-13 · 수정 라운드 1 로 다시 썼다).
 *
 * 거르기의 함의(「도메인 통과 ⟹ 질의 통과」)는 **칸의 도메인측 정규화가 셋뿐**이라는 데 기댄다 —
 * 항등 · **양끝 깎기**(끝 글자만 없앤다) · **ASCII 접기**(자리와 길이를 지킨다). 그 셋이면 도메인이
 * 비교하는 값은 언제나 `asciiFold(칸)` 의 **부분문자열**이고, 질의가 부분문자열만 물어도 도메인이
 * 통과시킨 행을 잃지 않는다.
 *
 * ## 앞 두 판이 왜 전제를 못 잠갔나 (vr H-2 → vr H-2′)
 *
 * **첫 판**은 **생성자**(`NoticeTitle.of` 등)를 고정 탐침에 직접 걸었다 — 실제 경로를 지나지 않아
 * 매퍼에 끼운 정규화를 보지 못했고, 공허 방지 계수가 건너뛴 쌍까지 담았다.
 *
 * **둘째 판**은 경로를 고쳤지만 탐침이 여전히 **손으로 고른 열둘**이었다. 그래서 verifier 가
 * 「탐침에 없는 글자를 **가운데에서** 지우는」 정규화를 변이로 보였고(`ServiceDivision.of` 가 전각
 * 공백을 지운 뒤 깎는다), slice test 다섯 class 가 **전부 초록**인데 실 DB 에서 행이 빠졌다. 같은
 * 부류의 실제 후보가 「제목의 괄호 지우기」다 — `(` 도 탐침에 없었다.
 *
 * ## 이 판이 재는 것 — 탐침을 **고르지 않고 생성한다**
 *
 * 처방은 열거를 늘리는 것이 아니다(다음 라운드에 또 빠진 글자가 생긴다). 탐침을 **코드 포인트
 * 공간에서** 짓는다: 칸마다, [PROBE_MARKER] 글자 **사이와 양끝**에 BMP 글자를 하나씩 끼운 원문
 * (`a<c₀>a<c₁>a … a<cₙ>a`)을 [PROBE_CHUNK] 글자 덩이로 나눠 심는다. 표지를 끼우는 이유는 둘이다 —
 * 모든 글자가 **가운데 자리**에 서고(양끝 깎기가 가려 주지 않는다), 표지가 **인접 글자의 기준
 * 글자**가 되어 결합 문자 합성(NFC)도 길이를 바꾸는 꼴로 드러난다.
 *
 * 그러면 **한 글자의 지움·바꿈·접기가 전부 한 행에 덮인다.** 근거: 접힌 두 문자열이 부분문자열
 * 관계이려면 시작 자리가 0 또는 1 이어야 하고(길이 차가 0 또는 1), 자리 1 은 원문이 표지만으로
 * 이뤄졌다는 뜻이라 성립하지 않는다(글자가 서로 다르다). 그래서 자리 0 만 남고, 그 경우 **끝에서
 * 잘린 것**(= 양끝 깎기, 전제 안)을 빼면 반드시 어긋난다.
 *
 * 심는 길은 **직접 SQL** 이다(쓰기 경로가 이미 정규화하므로 그 길로 심으면 전제를 재지 못한다).
 * 꺼내는 길은 **복원·매핑 경로 그대로** — [JdbcNoticeById] → [NoticeWatchSubjectPort] 다. 한 행에
 * **한 칸만** 채우므로 조립 텍스트의 조각이 하나뿐이고, 그래서 꺼낸 값이 곧 **그 칸의 도메인 값**이다.
 *
 * 제외한 코드 포인트는 **칸이 담지 못하는 것뿐**이고([EXCLUDED_CODE_POINTS]) 그 수와 사유를 전용
 * test 가 든다. 공허 방지는 **실제로 단언한 쌍의 수**를 명시 counter 로 세고 **리터럴**과 등식으로
 * 본다(cr r2 L-2 — 양변을 같은 목록에서 뽑으면 목록이 줄 때 함께 준다). 의도된 건너뜀(칸 둘)은
 * 각자의 전용 test 가 든다.
 *
 * 접기 표(질의의 사상)는 이 test 가 아니라 형제 `JdbcCandidatePrefilterEqualityTest` 의 26 글자
 * 표본이 잡는다 — 둘을 한 자리에서 재면 어느 쪽이 깨졌는지 문면이 가리지 못한다.
 */
class PrefilterSourceNormalizationTest : PersistenceTestSupport() {
    private val now = Instant.parse("2026-12-02T00:00:00Z")
    private var freshness: Long = 1

    /** 심을 코드 포인트 — BMP 전수에서 칸이 담지 못하는 것만 뺀다([EXCLUDED_CODE_POINTS]). */
    private val probedCodePoints: List<Int> = (0x0000..0xFFFF).filterNot { it in EXCLUDED_CODE_POINTS }

    /** 한 칸이 받는 행들 — 덩이마다 한 행이고, 한 행이 그 덩이의 글자 전부를 **가운데**에 담는다. */
    private val probeChunks: List<String> = probedCodePoints.chunked(PROBE_CHUNK, ::probeOf)

    /**
     * 전제를 직접 재는 칸 — 자기 전용 test 로 드는 둘을 뺀다.
     *
     * - [PrefilterSource.BUSINESS_CATEGORY_CODE] 는 복원이 **글자 전수 소문자화**를 더 걸어 전제가
     *   깨지는 **유일한 칸**이다. 그 깨짐과 어댑터의 순수 ASCII 가드는 아래 전용 test 가 든다.
     * - [PrefilterSource.BUSINESS_DIVISION] 은 **DB CHECK 가 어휘 넷으로 닫아** 전제가 깨질 입력을
     *   애초에 저장할 수 없다. 자기충족 탐침(저장 꼴을 도메인 값과 같은 원천에서 뽑기)으로 항등을
     *   재는 대신 **그 CHECK 자체**를 아래 전용 test 가 든다(cr L-6).
     */
    private val premiseSources = PrefilterSource.entries - EXEMPT_SOURCES

    // ── 전제 — 실제 복원·매핑 경로로 꺼낸 도메인 값 ────────────────────────────

    @Test
    fun `칸의 도메인 값은 접힌 칸의 부분문자열이다 — BMP 전 글자를 가운데에 끼워 잰다`() {
        var asserted = 0
        premiseSources.forEachIndexed { sourceIndex, source ->
            probeChunks.forEachIndexed { chunkIndex, probe ->
                val id = seedRawColumn(sourceIndex, chunkIndex, source, probe)
                val domainValues = domainValuesOf(source, id)
                // 한 칸만 채웠으므로 그 칸이 내는 값이 **하나**다 — 0 이면 경로가 값을 잃은 것이고
                // 그것 자체가 전제 밖이다(조용히 건너뛰지 않는다).
                domainValues shouldHaveSize 1
                withClue(source, probe, domainValues.single()) {
                    asciiFold(probe).contains(asciiFold(domainValues.single())) shouldBe true
                }
                asserted++
            }
        }
        // **하한도 아니고 같은 목록에서 뽑은 등식도 아니다**(cr r2 L-2) — 리터럴이라 칸이 줄거나
        // 덩이가 줄면 어긋난다(6 칸 × 16 덩이).
        asserted shouldBe 96
        premiseSources shouldHaveSize 6
        probeChunks shouldHaveSize 16
    }

    /**
     * **제외한 것은 「칸이 담지 못하는 것」뿐이다**(vr H-2′) — 탐침이 생성물이므로 「무엇을 뺐는가」가
     * 단언 대상이다. 수를 리터럴로 적어 제외 목록이 조용히 넓어질 수 없게 한다.
     *
     * - `U+0000` — PostgreSQL `text` 는 영 바이트를 담지 못한다.
     * - `U+D800..U+DFFF` — 짝 없는 서로게이트는 UTF-8 로 **왕복하지 못한다**.
     *
     * 그 사유는 산문이 아니라 아래 형제 test 가 값으로 잰다.
     */
    @Test
    fun `탐침은 BMP 전수에서 둘만 뺀다`() {
        EXCLUDED_CODE_POINTS shouldHaveSize 2_049
        probedCodePoints shouldHaveSize 63_487
        probedCodePoints.first() shouldBe 0x0001
        probedCodePoints.last() shouldBe 0xFFFF
        // 표지 글자도 탐침 안이다 — 표지라는 이유로 빼지 않는다.
        (PROBE_MARKER.code in probedCodePoints) shouldBe true
    }

    /**
     * 제외의 사유 — 그 둘은 **저장 왕복이 글자를 보존하지 못한다**. 거절이냐 조용한 치환이냐를
     * 가리지 않고(둘 다 「담지 못한다」다) 보존 실패만 잰다. 양성 대조가 같은 경로·같은 꼴로
     * 평범한 글자는 왕복한다는 것을 보여, 위 둘이 다른 사유로 깨진 것이 아님을 가른다.
     */
    @Test
    fun `제외한 둘은 저장 왕복이 글자를 보존하지 못한다`() {
        val id = insertBlank("20269002")

        roundTripOfTitle(id, "a\u0000a") shouldNotBe "a\u0000a"
        roundTripOfTitle(id, "a\uD800a") shouldNotBe "a\uD800a"
        // 양성 대조 — 표지 둘 사이에 평범한 글자를 끼운 같은 꼴은 그대로 돌아온다.
        roundTripOfTitle(id, "aba") shouldBe "aba"
    }

    /**
     * **업무구분 코드 칸은 전제 밖이다 — 그래서 어댑터가 가드를 둔다.** 복원이 `CategoryCode.of` →
     * `normalizeCategoryKey`(깎기 + **글자 전수 소문자화**)를 걸어 비-ASCII 대소문자 글자에서
     * 부분문자열이 깨진다. 그 깨짐을 값으로 보이고, 가드가 쓰는 등식(바이트 길이 ≠ 글자 길이)이 그
     * 꼴을 가려내는 것까지 본다. 그 행이 실제로 좁힌 결과에 **남는지**는
     * `JdbcCandidatePrefilterEqualityTest` 가 실 SQL 로 잰다.
     */
    @Test
    fun `업무구분 코드 칸은 순수 ASCII 일 때만 전제가 선다`() {
        val ascii = "  041A  "
        asciiFold(ascii).contains(asciiFold(CategoryCode.of(ascii).value)) shouldBe true
        (ascii.toByteArray(Charsets.UTF_8).size != ascii.length) shouldBe false

        // 켈빈 기호(U+212A) — Java 의 글자 소문자화가 `k` 로 내리고 ASCII 접기는 그대로 둔다.
        val kelvin = "041K"
        CategoryCode.of(kelvin).value shouldBe "041k"
        asciiFold(kelvin).contains(asciiFold(CategoryCode.of(kelvin).value)) shouldBe false
        (kelvin.toByteArray(Charsets.UTF_8).size != kelvin.length) shouldBe true

        // 그리스 대문자도 같은 꼴이다 — 가드가 무는 집합이 켈빈 한 글자가 아니다.
        val greek = "041Σ"
        asciiFold(greek).contains(asciiFold(CategoryCode.of(greek).value)) shouldBe false
        (greek.toByteArray(Charsets.UTF_8).size != greek.length) shouldBe true
    }

    /**
     * **대분류 칸은 DB CHECK 가 어휘 넷으로 닫는다** — 전제가 깨질 입력을 저장할 수 없다(cr L-6).
     * 자기충족 탐침으로 항등을 재는 것은 아무것도 보지 못하므로 그 **CHECK 자체**를 잰다. 복원
     * (`BusinessDivision.fromLabel`)이 정확 일치라 저장 꼴 = 도메인 값이고, 어휘가 넓어지는 날 이
     * 단언이 붉어 그 전제가 바뀌었음을 알린다.
     *
     * **「예외가 있었다」로는 재지 못한다**(cr r2 L-3) — 그 UPDATE 가 다른 사유(트리거·권한·문면
     * 오타)로 깨지기 시작하면 이 test 는 CHECK 를 재지 않으면서 초록이다. 그래서 CHECK 위반의
     * SQLState 를 단언하고, 어휘 안 값이 **같은 경로로 들어간다**는 양성 대조를 함께 둔다.
     */
    @Test
    fun `대분류 칸은 어휘 넷 밖을 DB 가 거절한다`() {
        val id = insertBlank("20269001")

        val rejected = runCatching { updateRawColumn(id, "business_division", "물품x") }.exceptionOrNull()
        sqlStateOf(rejected) shouldBe CHECK_VIOLATION
        // 양성 대조 — 어휘 안 값은 같은 경로로 들어간다(위 거절이 경로 자체의 고장이 아니다).
        updateRawColumn(id, "business_division", "물품")

        BusinessDivision.entries.map { it.label } shouldHaveSize 4
    }

    // ── 실제 경로 — 행을 심고 복원·매핑으로 도메인 값을 꺼낸다 ─────────────────

    /**
     * 한 칸만 채운 행 — **직접 SQL** 이다. 쓰기 경로(`NoticeCollected`)는 이미 정규화하므로
     * (`NoticeTitle.of` 의 깎기 · `CategoryCode.of` 의 소문자화) 그 길로 심으면 전제를 재지 못한다.
     * 「옛 행 꼴」을 재현하는 유일한 길이고 형제 test 가 같은 이유로 같은 꼴을 쓴다.
     *
     * 업무구분 라벨은 **코드가 있어야 쓰인다**(`businessCategoryOf` 가 코드 `null` 이면 업무구분
     * 전체를 접는다) — 그 칸만 코드를 함께 채운다. 코드는 관심 업종 집합으로, 라벨은 조립 텍스트로
     * 가므로 꺼내는 값에 섞이지 않는다.
     */
    private fun seedRawColumn(
        sourceIndex: Int,
        probeIndex: Int,
        source: PrefilterSource,
        probe: String,
    ): NoticeId {
        val id = insertBlank("2026%02d%03d".format(sourceIndex, probeIndex))
        if (source == PrefilterSource.BUSINESS_CATEGORY_LABEL) {
            updateRawColumn(id, "business_category_code", "0411")
        }
        updateRawColumn(id, columnOf(source), probe)
        return id
    }

    /** 칸 이름 — 어댑터의 표와 **같은 집합**을 지나는 소진 `when` 이다(원천이 늘면 여기서 멈춘다). */
    private fun columnOf(source: PrefilterSource): String =
        when (source) {
            PrefilterSource.NOTICE_TITLE -> "notice_title"
            PrefilterSource.BUSINESS_CATEGORY_LABEL -> "business_category_label"
            PrefilterSource.BUSINESS_CATEGORY_CODE -> "business_category_code"
            PrefilterSource.BUSINESS_DIVISION -> "business_division"
            PrefilterSource.SERVICE_DIVISION -> "service_division"
            PrefilterSource.MAIN_CONSTRUCTION_TYPE -> "main_construction_type"
            PrefilterSource.DEMAND_AGENCY_NAME -> "demand_agency_name"
            PrefilterSource.NOTICE_AGENCY_NAME -> "notice_agency_name"
        }

    /**
     * 그 칸이 도메인에 내는 값 — **복원·매핑 경로를 지난 결과**에서 꺼낸다. 한 행에 한 칸만 채웠으므로
     * 조립 텍스트의 조각이 하나이고 관심 업종 집합의 원소도 하나다.
     *
     * 주공종 칸은 **둘로 간다**(관심 업종 집합 + 「공종」 조각) — 두 값이 같은 칸에서 나오므로 집합으로
     * 모으면 하나다. 그 성질이 깨지는 날(두 자리가 다르게 정규화되는 날) 위 `shouldHaveSize 1` 이 붉는다.
     */
    private fun domainValuesOf(
        source: PrefilterSource,
        id: NoticeId,
    ): List<String> {
        val notice = requireNotNull(JdbcNoticeById(dataSource()).find(id)) { "심은 행을 복원하지 못했다: $id" }
        val subject = (NoticeWatchSubjectPort().subjectFor(notice) as WatchSubjectOutcome.Found).subject
        val fromText = listOf(subject.keywordText.value, subject.fullText.value).filter { it.isNotEmpty() }
        val fromCategories = subject.categories.map { it.value }
        return when (source) {
            PrefilterSource.NOTICE_TITLE,
            PrefilterSource.BUSINESS_CATEGORY_LABEL,
            PrefilterSource.DEMAND_AGENCY_NAME,
            PrefilterSource.NOTICE_AGENCY_NAME,
            -> {
                fromText.distinct()
            }

            PrefilterSource.SERVICE_DIVISION -> {
                fromCategories
            }

            PrefilterSource.MAIN_CONSTRUCTION_TYPE -> {
                (fromCategories + fromText).distinct()
            }

            PrefilterSource.BUSINESS_CATEGORY_CODE, PrefilterSource.BUSINESS_DIVISION -> {
                error("전제 밖 칸은 전용 test 가 든다: $source")
            }
        }
    }

    /** 칸이 전부 비어 있는 행 — 그 뒤 한 칸만 직접 SQL 로 채운다. */
    private fun insertBlank(number: String): NoticeId {
        val id = NoticeId(NoticeNumber.of(number), NoticeRound.of("000"))
        val observation =
            RawNoticeObservation.of(
                mapOf(RawKey("bidNtceNo") to id.number.value, RawKey("bidNtceOrd") to id.round.value),
                SourceEndpoint.NOTICE_LIST,
                now,
            )
        val key = appendRawObservation(observation)
        val command =
            NoticeCollected(
                id = id,
                businessCategory = null,
                baseAmount = null,
                estimatedAmount = null,
                allocatedBudget = null,
                floorRate = null,
                deadlineAt = now.plusSeconds(3_600),
                openingScheduledAt = null,
                raw = observation,
            )
        JdbcNoticeRepository(dataSource()).persist(command, key) shouldBe PersistOutcome.Inserted
        return id
    }

    /** 신선도 가드(V2)가 축 변경에 새 관측 키를 요구하므로 매번 새 관측을 남긴다. */
    private fun updateRawColumn(
        id: NoticeId,
        column: String,
        value: String,
    ) {
        val freshKey =
            appendRawObservation(
                RawNoticeObservation.of(
                    mapOf(RawKey("bidNtceNo") to id.number.value, RawKey("bidNtceOrd") to id.round.value),
                    SourceEndpoint.NOTICE_LIST,
                    now.plusSeconds(freshness++),
                ),
            )
        dataSource().connection.use { connection ->
            connection
                .prepareStatement(
                    "UPDATE notice SET $column = ?, observation_key = ? " +
                        "WHERE notice_number = ? AND notice_round = ?",
                ).use { statement ->
                    statement.setString(1, value)
                    statement.setString(2, freshKey.value)
                    statement.setString(3, id.number.value)
                    statement.setString(4, id.round.value)
                    statement.executeUpdate() shouldBe 1
                }
        }
    }

    /**
     * 그 칸에 심은 값을 **도메인을 지나지 않고 그대로 읽는다** — 왕복이 글자를 보존했는지 보려면
     * 복원·정규화를 거치면 안 된다. 쓰기가 거절되면 `null` 이다(그것도 「담지 못한다」다).
     */
    private fun roundTripOfTitle(
        id: NoticeId,
        value: String,
    ): String? {
        if (runCatching { updateRawColumn(id, "notice_title", value) }.isFailure) return null
        return dataSource().connection.use { connection ->
            connection
                .prepareStatement("SELECT notice_title FROM notice WHERE notice_number = ? AND notice_round = ?")
                .use { statement ->
                    statement.setString(1, id.number.value)
                    statement.setString(2, id.round.value)
                    statement.executeQuery().use { rows -> if (rows.next()) rows.getString(1) else null }
                }
        }
    }

    private companion object {
        /** 전제를 직접 재지 **않는** 칸 둘 — 각자 전용 test 가 든다(위 KDoc). */
        val EXEMPT_SOURCES = setOf(PrefilterSource.BUSINESS_CATEGORY_CODE, PrefilterSource.BUSINESS_DIVISION)
    }
}

/** 표지 글자 — 생성한 글자 **사이와 양끝**에 끼운다(class KDoc 의 근거 문단). */
private const val PROBE_MARKER: Char = 'a'

/** 한 행이 담는 글자 수 — BMP 를 이 크기로 나눠 칸마다 행 열여섯을 심는다. */
private const val PROBE_CHUNK: Int = 0x1000

/** CHECK 제약 위반의 SQLState(SQL 표준) — 「어떤 예외든」이 아니라 이것을 단언한다(cr r2 L-3). */
private const val CHECK_VIOLATION: String = "23514"

/** 칸이 담지 못해 제외하는 코드 포인트 — 수와 사유는 전용 test 둘이 든다. */
private val EXCLUDED_CODE_POINTS: Set<Int> = setOf(0x0000) + (0xD800..0xDFFF)

/** 한 덩이의 원문 — `a<c₀>a<c₁>a … a<cₙ>a`. 표지가 양끝에 서므로 깎기가 글자를 가리지 못한다. */
private fun probeOf(codePoints: List<Int>): String {
    val text = StringBuilder()
    codePoints.forEach { codePoint -> text.append(PROBE_MARKER).appendCodePoint(codePoint) }
    return text.append(PROBE_MARKER).toString()
}

/**
 * 질의가 칸에 거는 접기와 **같은 사상**(ASCII 대문자 26 자만 내림). 이것이 도메인 접기와 같은
 * 함수라는 사실은 `CandidatePrefilterTest.도메인 접기는 ASCII 전용이다` 가 공개 API 로 잠그고,
 * 질의의 접기 표에서 한 글자가 빠지는 꼴은 `JdbcCandidatePrefilterEqualityTest` 의 26 글자 표본이
 * 잡는다(vr L-1). 여기서는 그 사상을 기준으로 「부분문자열인가」만 묻는다.
 */
private fun asciiFold(value: String): String =
    value.map { if (it in 'A'..'Z') it + ('a' - 'A') else it }.joinToString(separator = "")

/** 예외 사슬에서 SQLState 를 꺼낸다 — 담긴 예외 자체이거나 그 원인에 있다. */
private fun sqlStateOf(failure: Throwable?): String? =
    generateSequence(failure) { it.cause }.filterIsInstance<SQLException>().firstOrNull()?.sqlState

/**
 * 실패 문면 — 탐침이 8 천 글자라 **전문을 적지 않는다**. 접힌 두 문자열이 처음 갈리는 자리의
 * 창(앞뒤 세 글자)만 코드포인트로 적는다. 가운데 글자 하나를 지우거나 바꾸는 정규화는 바로 그
 * 자리에서 갈리므로 이 창이 범인을 가리킨다.
 */
private fun <T> withClue(
    source: PrefilterSource,
    stored: String,
    domainValue: String,
    block: () -> T,
): T =
    try {
        block()
    } catch (failure: AssertionError) {
        throw AssertionError(
            "칸 $source 의 정규화가 (항등 · 양끝 깎기 · ASCII 접기) 밖이다 — " +
                divergenceClue(asciiFold(stored), asciiFold(domainValue)),
            failure,
        )
    }

private fun divergenceClue(
    folded: String,
    foldedDomain: String,
): String {
    val diverged = folded.zip(foldedDomain).indexOfFirst { (left, right) -> left != right }
    val at = if (diverged < 0) minOf(folded.length, foldedDomain.length) else diverged
    return "접힌 길이 ${folded.length} → ${foldedDomain.length} · $at 자리에서 갈린다: " +
        "저장 ${folded.windowAt(at)} → 도메인 ${foldedDomain.windowAt(at)}"
}

/** 갈린 자리 앞뒤 세 글자 — 공백·비가시 글자가 문면에서 사라지지 않게 코드포인트로 적는다. */
private fun String.windowAt(center: Int): String =
    substring(maxOf(0, center - 3), minOf(length, center + 4))
        .map { "U+%04X".format(it.code) }
        .joinToString(separator = " ")
