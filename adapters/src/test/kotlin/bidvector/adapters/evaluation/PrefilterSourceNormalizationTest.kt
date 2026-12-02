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
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * **사전 거르기가 서는 전제를 칸마다 잠근다**(M17/17B E-13 · 수정 라운드 1 로 다시 썼다).
 *
 * 거르기의 함의(「도메인 통과 ⟹ 질의 통과」)는 **칸의 도메인측 정규화가 셋뿐**이라는 데 기댄다 —
 * 항등 · **양끝 깎기**(끝 글자만 없앤다) · **ASCII 접기**(자리와 길이를 지킨다). 그 셋이면 도메인이
 * 비교하는 값은 언제나 `asciiFold(칸)` 의 **부분문자열**이고, 질의가 부분문자열만 물어도 도메인이
 * 통과시킨 행을 잃지 않는다.
 *
 * ## 앞 판이 왜 전제를 못 잠갔나 (vr H-2 · cr M-2 · cr L-6 · vr L-1)
 *
 * 앞 판은 **생성자**(`NoticeTitle.of` 등)를 고정 탐침에 직접 걸었다. 그래서 ⓐ 실제 경로
 * (행 → `reconstructNotice` → [NoticeWatchSubjectPort])를 지나지 않아 **매퍼에 끼운 정규화를 보지
 * 못했고** ⓑ 탐침에 비-ASCII 대문자·전각이 없어 유니코드 소문자화·NFKC 를 보지 못했고 ⓒ 공허 방지
 * 계수가 `onEach`(받은 컬렉션을 그대로 돌려준다)를 세어 **건너뛴 쌍까지 포함**했으며 문턱도
 * 하한이었다. verifier 가 그 셋을 변이로 보였다 — 제목에 유니코드 소문자화·NFKC 를 끼우거나 매퍼가
 * 글자를 지워도 **전부 초록**이었고 실 DB 에서는 행이 빠졌다.
 *
 * ## 이 판이 재는 것
 *
 * 칸마다 **원문을 직접 SQL 로 심고**(쓰기 경로가 이미 정규화하므로 그 길로 심으면 전제를 재지
 * 못한다) 그 행을 **복원·매핑 경로 그대로** 지나게 해 도메인이 실제로 비교하는 값을 꺼낸다 —
 * [JdbcNoticeById] → [NoticeWatchSubjectPort] 다. 한 행에 **한 칸만** 채우므로 조립 텍스트의 조각이
 * 하나뿐이고, 그래서 꺼낸 값이 곧 **그 칸의 도메인 값**이다.
 *
 * 공허 방지는 **실제로 단언한 쌍의 수**를 명시 counter 로 세고 기대 수와 **등식**으로 본다(하한이
 * 아니다). 의도된 건너뜀(칸 둘)은 각자의 전용 test 가 든다.
 *
 * ## 이 판이 붉어지는 것 (수정 라운드 1 실측)
 *
 * verifier 가 앞 판에서 **초록**이던 변이 셋과 접기 표 변이 둘이 이제 전부 붉다.
 *
 * | 변이 | 어디 | 이 test |
 * |---|---|---|
 * | 제목에 유니코드 소문자화 | `NoticeTitle.of` | 붉음 — `NOTICE_TITLE` · `U+03A3 U+0391…` → `U+03C3 U+03B1…` |
 * | 제목에 NFKC | `NoticeTitle.of` | 붉음 — `U+FF2C U+FF25 U+FF24…` → `U+004C U+0045 U+0044…` |
 * | 매퍼가 제목에서 `-` 제거 | `noticeToWatchSubject` | 붉음 — `U+0061 U+002D U+0062…` → `U+0061 U+0062…` |
 * | 접기 표 `'A'..'Y'` · `'a'..'y'` | `CandidatePrefilterSql` | **형제 test** 가 붉음(26 글자 표본 — `'Z'` 를 이름으로 댄다) |
 *
 * 접기 표는 이 test 가 아니라 형제가 잡는 것이 맞다 — 그 표는 **질의**의 사상이고 이 test 는
 * 도메인측 정규화를 잰다. 둘을 한 자리에서 재면 어느 쪽이 깨졌는지 문면이 가리지 못한다.
 */
class PrefilterSourceNormalizationTest : PersistenceTestSupport() {
    private val now = Instant.parse("2026-12-02T00:00:00Z")
    private var freshness: Long = 1

    /**
     * 질의가 칸에 거는 접기와 **같은 사상**(ASCII 대문자 26 자만 내림). 이것이 도메인 접기와 같은
     * 함수라는 사실은 `CandidatePrefilterTest.도메인 접기는 ASCII 전용이다` 가 공개 API 로 잠그고,
     * 질의의 접기 표에서 한 글자가 빠지는 꼴은 `JdbcCandidatePrefilterEqualityTest` 의 26 글자
     * 표본이 잡는다(vr L-1). 여기서는 그 사상을 기준으로 「부분문자열인가」만 묻는다.
     */
    private fun asciiFold(value: String): String =
        value.map { if (it in 'A'..'Z') it + ('a' - 'A') else it }.joinToString(separator = "")

    /**
     * 탐침 — 깎기(앞뒤 공백·탭·전각 공백) · ASCII 대소문자 · **비-ASCII 대문자**(그리스 대문자) ·
     * **전각 영숫자**(NFKC 가 바꾸는 꼴) · **결합 문자**(NFC/NFD 가 바꾸는 꼴) · 구두점(매퍼가 지울 수
     * 있는 꼴)을 섞는다. 전부 비-공백 글자를 담는다 — V14·V17 의 CHECK 가 공백뿐인 값을 거절한다.
     */
    private val probes =
        listOf(
            "설계용역",
            "  설계용역  ",
            "\t설계용역\n",
            "　설계용역　",
            "Design Works",
            "DESIGN WORKS",
            "ZEBRA공사",
            "ΣΑ공사",
            "ＬＥＤ공사",
            "é공사",
            "a-b공사",
            "  041A  ",
        )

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
    fun `칸의 도메인 값은 접힌 칸의 부분문자열이다 — 복원·매핑 경로로 꺼낸다`() {
        var asserted = 0
        premiseSources.forEachIndexed { sourceIndex, source ->
            probes.forEachIndexed { probeIndex, probe ->
                val id = seedRawColumn(sourceIndex, probeIndex, source, probe)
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
        // **하한이 아니라 등식**이다 — 건너뛴 쌍이 하나라도 생기면 이 수가 어긋난다.
        asserted shouldBe premiseSources.size * probes.size
        premiseSources.size shouldBe PrefilterSource.entries.size - EXEMPT_SOURCES.size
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
     */
    @Test
    fun `대분류 칸은 어휘 넷 밖을 DB 가 거절한다`() {
        val id = insertBlank("20269001")
        val rejected = runCatching { updateRawColumn(id, "business_division", "물품x") }.exceptionOrNull()
        (rejected != null) shouldBe true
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

    private companion object {
        /** 전제를 직접 재지 **않는** 칸 둘 — 각자 전용 test 가 든다(위 KDoc). */
        val EXEMPT_SOURCES = setOf(PrefilterSource.BUSINESS_CATEGORY_CODE, PrefilterSource.BUSINESS_DIVISION)
    }
}

/** 실패 문면에 어느 칸·어느 탐침이 깨졌는지 남긴다(그 셋 없이는 「false 가 true 가 아니다」만 남는다). */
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
                "저장 꼴 ${stored.toCodePoints()} → 도메인 값 ${domainValue.toCodePoints()}",
            failure,
        )
    }

/** 공백·비가시 글자가 문면에서 사라지지 않게 코드포인트로 적는다. */
private fun String.toCodePoints(): String = map { "U+%04X".format(it.code) }.joinToString(separator = " ")
