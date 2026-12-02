package bidvector.adapters.evaluation

import bidvector.adapters.persistence.JdbcNoticeRepository
import bidvector.adapters.persistence.PersistenceTestSupport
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
import io.kotest.matchers.shouldBe
import java.sql.SQLException
import java.time.Instant

/**
 * **생성 탐침을 심고 꺼내는 공통 하네스**(M17/17B — 일괄 정리에서 나눴다).
 *
 * 쓰는 자리가 둘이다 — [PrefilterSourceNormalizationTest](BMP 전수)와
 * [PrefilterSupplementaryPlaneTest](보충 평면 표본). 하네스를 복제하지 않고 이 abstract 로 모은
 * 이유는 형제 `CandidatePrefilterDbSupport` 와 같다: **표본 심는 법이 두 벌이면 두 test 가 서로
 * 다른 행을 보게 된다.** `@Test` 가 0 이라 게이트 등재 대상이 아니다.
 *
 * 심는 길은 **직접 SQL** 이다 — 쓰기 경로(`NoticeCollected`)가 이미 정규화하므로(`NoticeTitle.of`
 * 의 깎기 · `CategoryCode.of` 의 소문자화) 그 길로 심으면 전제를 재지 못한다. 꺼내는 길은
 * **복원·매핑 경로 그대로**다(`JdbcNoticeById` → `NoticeWatchSubjectPort`).
 */
abstract class PrefilterProbeSupport : PersistenceTestSupport() {
    protected val now: Instant = Instant.parse("2026-12-02T00:00:00Z")
    private var freshness: Long = 1

    /**
     * 전제를 직접 재는 칸 — 자기 전용 test 로 드는 둘을 뺀다.
     *
     * - [PrefilterSource.BUSINESS_CATEGORY_CODE] 는 복원이 **글자 전수 소문자화**를 더 걸어 전제가
     *   깨지는 **유일한 칸**이다. 그 깨짐과 어댑터의 순수 ASCII 가드는
     *   [PrefilterSourceNormalizationTest] 의 전용 test 가 든다.
     * - [PrefilterSource.BUSINESS_DIVISION] 은 **DB CHECK 가 어휘 넷으로 닫아** 전제가 깨질 입력을
     *   애초에 저장할 수 없다. 자기충족 탐침으로 항등을 재는 대신 **그 CHECK 자체**를 전용 test 가
     *   든다(cr L-6).
     */
    protected val premiseSources: List<PrefilterSource> = PrefilterSource.entries - EXEMPT_SOURCES

    /**
     * 한 칸만 채운 행.
     *
     * 업무구분 라벨은 **코드가 있어야 쓰인다**(`businessCategoryOf` 가 코드 `null` 이면 업무구분
     * 전체를 접는다) — 그 칸만 코드를 함께 채운다. 코드는 관심 업종 집합으로, 라벨은 조립 텍스트로
     * 가므로 꺼내는 값에 섞이지 않는다.
     */
    protected fun seedRawColumn(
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
     * 모으면 하나다. 그 성질이 깨지는 날(두 자리가 다르게 정규화되는 날) 호출부의 관문 단언이 붉는다.
     */
    protected fun domainValuesOf(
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
    protected fun insertBlank(number: String): NoticeId {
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
    protected fun updateRawColumn(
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
    protected fun roundTripOfTitle(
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

    protected companion object {
        /** 전제를 직접 재지 **않는** 칸 둘 — 각자 전용 test 가 든다(위 KDoc). */
        val EXEMPT_SOURCES = setOf(PrefilterSource.BUSINESS_CATEGORY_CODE, PrefilterSource.BUSINESS_DIVISION)
    }
}

/** 표지 글자 — 생성한 글자 **사이와 양끝**에 끼운다([PrefilterSourceNormalizationTest] KDoc 의 근거). */
internal const val PROBE_MARKER: Char = 'a'

/** CHECK 제약 위반의 SQLState(SQL 표준) — 「어떤 예외든」이 아니라 이것을 단언한다(cr r2 L-3). */
internal const val CHECK_VIOLATION: String = "23514"

/** 한 덩이의 원문 — `a<c₀>a<c₁>a … a<cₙ>a`. 표지가 양끝에 서므로 깎기가 글자를 가리지 못한다. */
internal fun probeOf(codePoints: List<Int>): String {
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
internal fun asciiFold(value: String): String =
    value.map { if (it in 'A'..'Z') it + ('a' - 'A') else it }.joinToString(separator = "")

/** 예외 사슬에서 SQLState 를 꺼낸다 — 담긴 예외 자체이거나 그 원인에 있다. */
internal fun sqlStateOf(failure: Throwable?): String? =
    generateSequence(failure) { it.cause }.filterIsInstance<SQLException>().firstOrNull()?.sqlState

/**
 * 부분문자열 단언의 실패 문면 — 탐침이 수천 글자라 **전문을 적지 않는다**. 접힌 두 문자열이 처음
 * 갈리는 자리의 창(앞뒤 세 글자)만 코드포인트로 적는다. 가운데 글자 하나를 지우거나 바꾸는
 * 정규화는 바로 그 자리에서 갈리므로 이 창이 범인을 가리킨다.
 */
internal fun <T> withClue(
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

/**
 * **관문** 단언의 실패 문면 — 어느 칸·어느 덩이의 행인지 댄다(cr r3 L-2). 그 밖에서는 문면이
 * 「size 1 but has size 0」뿐이고, 심은 행 번호는 문면에 나오지 않는다.
 */
internal fun <T> withSeedClue(
    source: PrefilterSource,
    chunkLabel: String,
    block: () -> T,
): T =
    try {
        block()
    } catch (failure: AssertionError) {
        throw AssertionError("칸 $source · 덩이 $chunkLabel 의 행에서 도메인 값이 하나가 아니다", failure)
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
