package bidvector.workflow.evaluation

import bidvector.strategy.OperatorStrategy
import bidvector.strategy.WatchRuleId

/**
 * 후보 스캔의 **사전 거르기**(M17/17B, scope 계약 갱신 ① E-1~E-4) — 질의가 넉넉하게 거르고
 * 정밀 판정은 도메인에 그대로 남는다.
 *
 * ## 왜 이것이 도메인 규칙의 복제가 아닌가
 *
 * 수용 기준은 등식이 아니라 **함의**다: 「도메인에서 통과」 ⟹ 「사전 거르기에서 통과」. 반대
 * 방향의 느슨함(넉넉히 잡음)은 무해하다 — 거른 뒤에 도메인 술어가 그대로 돌기 때문이다. 그래서
 * 조립·정규화 규칙을 질의에 옮겨 적을 필요가 **없다**. 함의는 두 성질에서 나온다.
 *
 * **① 조각 갈음.** 감시 텍스트는 조각을 구분자 하나로 이어 만든다. 구분자를 담지 **않은** 낱말이
 * 이어진 텍스트에서 맞으면 그 맞음은 반드시 **조각 하나 안에** 있다(경계를 넘으려면 그 낱말이
 * 구분자를 담아야 한다). 그러므로 그런 낱말에 한해 「이어진 텍스트에 있는가」와 「어느 조각에
 * 있는가」가 같은 물음이고, 질의는 **조각(칸)마다** 물어 보면 된다 — 어느 조각이 쓰이는지,
 * 어떻게 이어지는지를 알 필요가 없다.
 *
 * **② 깎기·접기는 부분문자열을 지킨다.** 도메인이 칸에 하는 일은 셋뿐이다 — 항등 · 양끝 깎기
 * (끝 글자만 없앤다) · 글자 단위 접기(자리와 길이를 지킨다). 그러므로 도메인이 비교하는 값은
 * 언제나 **접힌 칸의 부분문자열**이고, 「도메인에서 같다」조차 「질의에서 부분문자열이다」를
 * 함의한다. 그래서 깎기의 공백 어휘를 질의가 알 필요가 없다.
 *
 * ② 가 쓰는 전제는 하나다 — **질의의 접기가 도메인 접기보다 덜 접지 않는다.** 질의는 낱말과 칸에
 * **같은 식**을 걸어 대칭으로 비교하고(어댑터), 도메인 접기가 ASCII 전용이라는 사실은
 * `CandidatePrefilterTest` 가 공개 API 로 잠근다. 예외가 한 칸 있다 —
 * [PrefilterSource.BUSINESS_CATEGORY_CODE] 는 복원이 글자 전수 소문자화를 **더** 걸기 때문에
 * 질의가 그보다 덜 접을 수 있다. 그 칸의 처분은 어댑터가 진다(비-ASCII 가 있으면 무조건 남긴다).
 *
 * ## 무엇을 막는가
 *
 * 생성자가 전부 `internal` 이라 `workflow` 밖에서는 거르기를 지을 수 없고, **공고를 숨길 수 있는
 * 갈래 둘([Narrowed] · [AdmitsNothing])의 생산 경로는 [candidatePrefilterFor] 하나**다. 그래서 밖에서
 * ⓐ 전략에 없는 낱말로 거르기를 지어 **볼 공고를 숨기는** 길 ⓑ [AdmitsNothing] 을 지어 전건을
 * 숨기는 길이 없다. [FullScan] 만 생산 자리가 둘이다 — 유도와 [unnarrowedPrefilter] 다. 그 갈래는
 * **이 slice 이전의 거동**이라 아무것도 숨기지 못하는 안전한 실패이고, 내릴 수 있음이 증명되지
 * 않으면 늘 그쪽으로 물러난다.
 *
 * **인가 경계가 아니다.** 이것은 성능 좁히기다 — 단건 경로는 적용하지 않는다(E-7).
 */
sealed interface CandidatePrefilter {
    /** 좁히지 않는다 — 열린 후보 전건이 나간다(이 slice 이전의 거동). */
    class FullScan internal constructor() : CandidatePrefilter

    /**
     * 도메인이 **어떤 공고도** 통과시키지 않음이 증명된 전략(E-4ⓐ) — 감시 규칙이 하나도 없으면
     * `WatchRules.evaluate` 가 `NoGate` 를 내고 `screenCandidate` 가 전건을 떨어뜨린다. 그 증명은
     * 등식 test 가 도메인 함수로 세운다.
     *
     * **그래도 좁히기 전 수는 나온다** — 「아무 행도 없음」은 `WHERE` 가 아니라 거르기 식의 값이고,
     * 그래야 제안 목록이 「열린 공고가 없다」와 「감시 조건이 없다」를 가른다(E-6).
     */
    class AdmitsNothing internal constructor() : CandidatePrefilter

    /** 절 전부를 AND 로, 절 안의 (낱말 × 칸)을 OR 로 묶는다. 절이 하나도 없는 상태는 [FullScan] 이다. */
    class Narrowed internal constructor(
        val clauses: List<PrefilterClause>,
    ) : CandidatePrefilter {
        init {
            require(clauses.isNotEmpty()) { "절이 없는 Narrowed 는 FullScan 이다" }
        }
    }
}

/**
 * 절 하나 — 이 낱말 가운데 **하나라도** 이 칸 가운데 **하나**에 부분문자열로 있으면 통과다.
 *
 * **낱말을 빼면 좁아진다.** OR 에서 항을 없애는 일이므로, 낱말 하나가 내릴 수 없는 꼴이면 그
 * 낱말만 빼지 않고 **절 전체**를 만들지 않는다([candidatePrefilterFor]).
 *
 * **칸을 더하면 넓어진다.** 그래서 칸 목록은 도메인이 실제로 보는 원천의 **상위집합**이면 된다 —
 * 「공종」 조각처럼 복원이 둘 중 하나를 고르는 자리에서는 둘 다 담는다.
 */
class PrefilterClause internal constructor(
    val terms: List<String>,
    val sources: Set<PrefilterSource>,
) {
    init {
        require(terms.isNotEmpty()) { "낱말 없는 절은 아무것도 통과시키지 않는다" }
        require(sources.isNotEmpty()) { "칸 없는 절은 아무것도 통과시키지 않는다" }
    }
}

/**
 * 사전 거르기가 뒤질 수 있는 공고 칸 — **감시 입력의 원천**과 1:1 이다. 어느 저장 열인지는
 * 어댑터가 안다(이 모듈은 저장 꼴을 모른다).
 *
 * 항목이 느는 날 [clauseFor] 의 소진 `when` 이 멈춘다 — 그 `when` 이 축마다 「어느 칸을 뒤지는가」를
 * 정한다. **칸 이름으로의 번역은 이 모듈에 없다**: 저장 열 이름을 아는 것은 어댑터의 일이고
 * (`CandidatePrefilterSql.columnOf`) 그 쪽에도 같은 집합을 지나는 소진 `when` 이 있다. 새 감시 입력이
 * 생겼는데 칸 목록이 따라가지 않으면 질의가 도메인보다 **좁아져** 공고를 숨기므로, 그 누락은
 * 컴파일러가 아니라 `JdbcCandidatePrefilterEqualityTest` 의 **칸마다 둔 표본**이 잡는다.
 */
enum class PrefilterSource {
    NOTICE_TITLE,
    BUSINESS_CATEGORY_LABEL,
    BUSINESS_CATEGORY_CODE,
    BUSINESS_DIVISION,
    SERVICE_DIVISION,
    MAIN_CONSTRUCTION_TYPE,
    DEMAND_AGENCY_NAME,
    NOTICE_AGENCY_NAME,
}

/**
 * 전략에서 사전 거르기를 유도한다 — [CandidatePrefilter.Narrowed] · [CandidatePrefilter.AdmitsNothing]
 * 의 **유일한 생산 경로**(E-8).
 *
 * 축마다 묻는 것이 둘이다 — 그 축이 **방향상** 내릴 수 있는가, 그리고 그 축의 낱말이 **전부** 내릴
 * 수 있는 꼴인가([isPushable]). 둘 중 하나라도 아니면 그 축은 절을 만들지 않고 도메인이 혼자 본다.
 * 두 물음의 답은 [clauseFor] 의 소진 `when` 하나가 함께 낸다.
 *
 * **분석 예산은 여기서 묻지 않는다**(E-14 정밀화, 수정 라운드 2 · vr M-a = cr r2 M-1). 좁히기를 꺼야
 * 하는 이유는 전략의 칸이 아니라 **목록의 순번을 세는 값**이고, 그 값은 [EvaluateCandidatesUseCase]
 * 의 생성자 인자 `analysisBudget` 이다. 전략의 `candidateLimit` 을 여기서 보면 둘이 같은 읽기에서
 * 온다는 **호출부 관례**에 기대게 된다 — 예산을 다른 자리에서 주는 배선이 하나 생기는 순간 좁히기가
 * 조용히 켜지고 순번이 앞당겨진다(verifier 가 `candidateLimit` 없는 전략 + 예산 1 배선으로 실측했다).
 * 그래서 그 판정은 예산을 **소비하는 자리**가 진다([unnarrowedPrefilter]).
 */
fun candidatePrefilterFor(strategy: OperatorStrategy): CandidatePrefilter =
    if (strategy.watchRules.isEmpty()) {
        CandidatePrefilter.AdmitsNothing()
    } else {
        narrowedOrFullScan(PUSHABLE_RULES.mapNotNull { rule -> clauseFor(rule, strategy) })
    }

/**
 * 좁히지 않기로 **결정한** 자리의 생산 경로(E-14 정밀화) — 유도가 아니라 판정이다.
 *
 * 쓰는 자리는 하나다: [EvaluateCandidatesUseCase] 가 자기 `analysisBudget` 이 설정돼 있으면 원천에
 * 이것을 넘긴다. 그 use case 는 예산을 screening **앞**에서 목록의 **순번**으로 세므로, 목록이
 * 좁아지면 같은 공고의 순번이 앞당겨져 **옛 판에서 예산으로 떨어졌던 공고가 판정·알림까지 간다** —
 * 계약 out_of_scope 「판정 사다리·전략 규칙의 거동 변경 0」과 어긋난다.
 *
 * 처분은 E-2 와 **같은 원리**다: 좁혀도 거동이 같다는 것을 증명할 수 없으면 좁히지 않는다. 다만
 * 떨어지는 것이 축 하나가 아니라 **그 run 전체**다(예산은 축이 아니라 목록에 걸린다). 순번을 질의에서
 * 날라 보존하는 길(창 함수)은 모집단 정렬을 되살리고 표면을 늘려 받지 않았다.
 *
 * **제안 목록 경로는 이것을 쓰지 않는다** — 그쪽 `candidateLimit` 은 게이트를 다 돈 **뒤** 결과를
 * 자르는 표시 상한이라 순번 위험이 없다(STR-06).
 */
internal fun unnarrowedPrefilter(): CandidatePrefilter = CandidatePrefilter.FullScan()

/** 절이 하나도 없으면 전건 스캔이다 — 그 상태를 [CandidatePrefilter.Narrowed] 로 지을 수 없다. */
private fun narrowedOrFullScan(clauses: List<PrefilterClause>): CandidatePrefilter =
    if (clauses.isEmpty()) CandidatePrefilter.FullScan() else CandidatePrefilter.Narrowed(clauses)

/** `assembleWatchCategories` 의 인자 넷과 같은 집합 — 하나를 빼면 질의가 좁아진다. */
private val CATEGORY_SOURCES =
    setOf(
        PrefilterSource.BUSINESS_DIVISION,
        PrefilterSource.SERVICE_DIVISION,
        PrefilterSource.BUSINESS_CATEGORY_CODE,
        PrefilterSource.MAIN_CONSTRUCTION_TYPE,
    )

/**
 * `assembleKeywordScopeText` 의 조각 = 공고명 + 「공종」. 「공종」의 원천이 둘이고 복원이 하나를
 * 고르므로 **둘 다** 담는다(넓은 쪽이라 무해하다).
 */
private val KEYWORD_SOURCES =
    setOf(
        PrefilterSource.NOTICE_TITLE,
        PrefilterSource.BUSINESS_CATEGORY_LABEL,
        PrefilterSource.MAIN_CONSTRUCTION_TYPE,
    )

/** `assembleFullScopeText` 의 조각 = 키워드 조각 + 기관명 둘. */
private val REGION_SOURCES =
    KEYWORD_SOURCES + setOf(PrefilterSource.DEMAND_AGENCY_NAME, PrefilterSource.NOTICE_AGENCY_NAME)

/**
 * 내려 볼 축 — 이 목록에 없는 축은 도메인이 혼자 본다. **빠뜨림이 안전한 쪽으로 틀린다**: 축이
 * 늘어 도메인이 더 떨구면 거르기는 그만큼 넉넉해질 뿐이라 함의가 유지된다. 위험한 빠뜨림은 축이
 * 아니라 **칸**이고(아래 `when` 의 `*_SOURCES`), 그쪽은 `JdbcCandidatePrefilterEqualityTest` 가
 * 칸마다 따로 맞는 표본으로 잰다.
 */
private val PUSHABLE_RULES =
    listOf(WatchRuleId.FocusCategory, WatchRuleId.RequiredKeyword, WatchRuleId.FocusRegion)

/**
 * 축 하나의 절 — **소진 `when` 하나**가 「내릴 축인가」와 「어느 칸을 뒤지는가」를 함께 정한다
 * (둘을 나누면 두 표가 어긋날 수 있다). 축이 늘면 이 `when` 이 멈춰 결정을 강제한다(E-3).
 *
 * 낱말은 **도메인이 비교하는 값 그대로** 나간다. 관심 업종 축만 깎는다(`categoryMatches` 가 비교
 * 전에 `trim` 한다) — 그 깎기는 도메인의 일이므로 여기서 한다. 접기는 하지 않는다: 질의가 낱말과
 * 칸에 같은 식을 걸어 대칭으로 접는다(접기를 Kotlin 에 한 벌 더 쓰지 않는다).
 *
 * 내리지 않는 넷의 사유 — 제외 축 둘은 **방향이 뒤집힌다**(질의가 제외를 걸면 도메인보다 **더**
 * 떨구므로 함의가 깨진다). 예산 한계 둘은 `compareKnownVat` 의 전제(출처 선언 · 과세 구분 일치)를
 * 지므로 칸 비교로 갈음되지 않는다 — 비교가 성립하지 않는 공고는 통과가 아니라 **판정 불가**(역시
 * 탈락)이고, 그것을 질의로 흉내 내면 넉넉한 쪽이 아니라 **다른 집합**이 된다.
 */
private fun clauseFor(
    rule: WatchRuleId,
    strategy: OperatorStrategy,
): PrefilterClause? {
    val rules = strategy.watchRules
    val terms: List<String>
    val sources: Set<PrefilterSource>
    when (rule) {
        is WatchRuleId.FocusCategory -> {
            terms = rules.focusCategories.map { it.value.trim() }
            sources = CATEGORY_SOURCES
        }

        is WatchRuleId.RequiredKeyword -> {
            terms = rules.requiredKeywordTerms
            sources = KEYWORD_SOURCES
        }

        is WatchRuleId.FocusRegion -> {
            terms = rules.focusRegionTerms
            sources = REGION_SOURCES
        }

        is WatchRuleId.ExcludeRegion,
        is WatchRuleId.ExcludeKeyword,
        is WatchRuleId.MinBudget,
        is WatchRuleId.MaxBudget,
        -> {
            return null
        }
    }
    // 낱말이 없거나 하나라도 내릴 수 없는 꼴이면 **절을 만들지 않는다**(그 축은 도메인이 혼자 본다).
    return if (terms.isEmpty() || terms.any { !isPushable(it) }) null else PrefilterClause(terms, sources)
}

/**
 * 낱말 하나가 내릴 수 있는 꼴인가(E-2) — 네 가지를 본다.
 *
 * ⓐ **비어 있지 않다.** 빈 낱말은 아무 문자열에나 맞아 축을 공허하게 만든다(도메인도 그렇지만,
 *    「거르지 않는 거르기」를 질의에 실을 이유가 없다).
 * ⓑ **조립 구분자를 담지 않는다.** 담으면 조각 갈음(위 ①)이 서지 않는다.
 * ⓒ **U+0000 을 담지 않는다.** PostgreSQL `text` 가 그 글자를 담지 못해 바인드 자체가 서지 않는다.
 * ⓓ **접기가 갈릴 수 있는 글자를 담지 않는다** — 소문자화가 자기 자신과 다른데 ASCII 대문자도
 *    아닌 글자다. 이 겹은 **둘째 겹**이다: 함의를 실제로 지는 것은 「질의가 낱말과 칸에 같은 식을
 *    건다」와 업무구분 코드 칸의 어댑터측 가드이고, 이 검사는 그 논증이 틀렸을 때를 위한 여유다.
 */
private fun isPushable(term: String): Boolean =
    term.isNotEmpty() &&
        !term.contains(ASSEMBLY_SEPARATOR) &&
        term.none { it == '\u0000' || foldMayDiffer(it) }

private fun foldMayDiffer(c: Char): Boolean = c.lowercaseChar() != c && c !in 'A'..'Z'

/**
 * 감시 텍스트의 조립 구분자.
 *
 * **여기서 조립 커널을 부르지 않는다.** 한때 `assembleKeywordScopeText` 에 조각 둘을 넣고 가운데
 * 남는 것을 읽어 유도했는데, 그러면 이 파일이 **조립 커널의 호출자 집합에 들어간다** — 그 집합은
 * 「감시 텍스트를 지을 수 있는 자리」를 하나로 묶으려고 architecture-policy 가 좁게 붙든 목록이고
 * (`D-6A3-9` · `OPEN-6F4W-ASSEMBLE-CALLER`), 구분자 한 글자를 알려고 그것을 넓히는 것은 교환이
 * 맞지 않는다. 이 slice 는 텍스트를 **짓지 않는다**(낱말을 검사만 한다).
 *
 * 그래서 값은 상수로 두고 **잠금은 test 가 진다** — `CandidatePrefilterTest` 가 조립 커널에서
 * 구분자를 유도해 이 상수와 맞댄다. `strategy` 가 구분자를 바꾸면 그 단언이 붉어진다.
 */
private const val ASSEMBLY_SEPARATOR: Char = ' '
