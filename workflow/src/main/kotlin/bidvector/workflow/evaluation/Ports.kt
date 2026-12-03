package bidvector.workflow.evaluation

import bidvector.decision.MlUnavailableReason
import bidvector.decision.PublishedFloorExclusion
import bidvector.decision.UnitScore
import bidvector.decision.Verdict
import bidvector.procurement.CategoryCode
import bidvector.procurement.Notice
import bidvector.procurement.NoticeId
import bidvector.qualification.LicenseVerdict
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.PolicyVersion
import bidvector.strategy.StrategyRevision
import bidvector.strategy.WatchSubject
import bidvector.workflow.event.CorrelationId
import bidvector.workflow.prediction.CompetitionSample
import java.time.Instant

/**
 * 후보 원천 port(scope.md ⑦, ADR 0005 D-9) — 열린 공고 목록을 낸다. 실 조회(3A repository
 * 질의)는 이 slice 밖(구현은 test fake만) — `NoticeRepository`(3A)는 단건 `find`만 내고
 * 다건 스캔 질의가 없어 이 slice가 자신의 port로 그 경계를 낸다.
 */
fun interface CandidateSourcePort {
    fun openCandidates(prefilter: CandidatePrefilter): CandidateScan
}

/**
 * 후보 스캔 한 번의 결과(M17/17B E-5) — **좁히기 전 수와 좁힌 뒤 목록을 함께** 낸다.
 *
 * [scanned] 가 필요한 자리가 셋이다: ⓐ 평가 마침 줄(모집단이 자란다는 유일한 운영 신호 —
 * 2026-12-01 의 상한 초과를 보이게 만든 수다) ⓑ 제안 목록이 「열린 공고가 없다」와 「조건에 맞는
 * 공고가 없다」를 가르는 자리(E-6) ⓒ 상한 초과의 사후 설명. 같은 사실을 두 자리에서 세지 않으려고
 * **한 값**이 셋을 먹인다.
 *
 * **두 수는 한 스냅숏에서 온다**(E-5). 다른 스냅숏에서 읽으면 사이에 끼어든 수집 때문에 `scanned`
 * 가 목록보다 작아질 수 있고, 그러면 아래 불변식이 거짓이 된다 — 그 불변식이 그 사고의 탐지기다.
 */
data class CandidateScan(
    val scanned: Int,
    val candidates: List<Notice>,
) {
    init {
        require(scanned >= candidates.size) {
            "좁히기 전 수가 좁힌 뒤 목록보다 작다(한 스냅숏이 아니다): scanned=$scanned kept=${candidates.size}"
        }
    }
}

/** [WatchSubjectPort]의 결과 — 원문 텍스트 조립 실패는 감시 판정 자체와 다른 축이다. */
sealed interface WatchSubjectOutcome {
    data class Found(
        val subject: WatchSubject,
    ) : WatchSubjectOutcome

    data object Unavailable : WatchSubjectOutcome
}

/**
 * 감시 predicate 입력 조립 port(scope.md ⑦) — `WatchRules.evaluate`(1E, 순수)가 요구하는
 * [WatchSubject]를 공고로부터 만든다. 원문 텍스트는 `Notice`(3A canonical fact)에 없어
 * (제목·본문 필드 없음) 이 slice가 직접 만들 수 없다 — port 뒤로 가른다.
 */
fun interface WatchSubjectPort {
    fun subjectFor(notice: Notice): WatchSubjectOutcome
}

/**
 * 면허 게이트 port(scope.md ⑦) — 1C `LicenseEligibility.judge`(순수 커널)가 이미 낸
 * 판정을 읽기만 한다. 이 slice는 `RequirementCollection`·정책 resolution을 다시
 * 조립하지 않는다(port 뒤로 가른다 — 값 획득 축, 「경계로 처리」).
 */
fun interface LicenseGatePort {
    /**
     * **M15/15A — 계정이 인자다.** 면허 판정의 입력 절반이 그 계정의 자격 사실(V12)이고, 그 표가
     * V28 로 계정 소유가 됐다. 계정을 받지 않으면 구현이 프로필을 읽을 계정을 스스로 고르게 되고,
     * 그 선택은 어떤 게이트도 보지 못한다.
     */
    fun verdictFor(
        account: AccountId,
        notice: Notice,
    ): LicenseVerdict
}

/**
 * ML 분석 port의 결과(scope.md ⑦) — 점수 자체의 부재는 [Analyzed]의 nullable 필드가
 * 진다(4B-1 `LadderInput` 관례, `Verdict.judge`가 그 결측을 `Review(MlUnavailable)`로
 * 옮긴다 — 이 port가 접지 않는다). [SimilarityProjectionNotReady]는 점수 산출 **이전**
 * 단계의 일시적 부재라 다른 신호다(D-11).
 *
 * **[Unavailable](scope.md ①, ADR 0010 D-6 「미가용의 이름은 하나」)** — ML 호출
 * 자체가 되지 않은 상태(transport·breaker·application 실패 등, 사유는
 * `bidvector.decision.MlUnavailableReason`). `Analyzed`는 무변경이다 — 「분석됐는데
 * priority가 없다」는 상태는 없다. 이 상태의 소비(`Review(MlUnavailable)`로 이르는 길)는
 * [EvaluateCandidatesUseCase]가 진다 — `ReviewReason.MlUnavailable`의 생성자가
 * `decision` 안에서 `internal`이라 이 port는 그 값을 직접 만들 수 없다.
 */
sealed interface MlAnalysisOutcome {
    /**
     * `evidence`(D-4D4-2) — 필수 인자, 기본값 없음. 예측 근거가 판정을 거쳐
     * 알림까지 조용히 사라지는 것을 컴파일 거부로 막는다(scope.md 우회 (1)).
     */
    data class Analyzed(
        val priorityScore: UnitScore,
        val probabilityScore: UnitScore?,
        val matchedScore: UnitScore?,
        val evidence: PredictionEvidence,
        /**
         * DEC-10 계수(D-DEC10-8) — `evidence` 와 **같은 처방**이다: 필수 인자, 기본값 없음.
         * 게시 하한율 제외가 판정을 거쳐 집계까지 조용히 사라지는 것을 컴파일 거부로 막는다.
         * 점수는 「하한 미보고」와 같은 값으로 접히므로 점수만으로는 제외가 보이지 않는다.
         */
        val floorExclusion: PublishedFloorExclusion?,
    ) : MlAnalysisOutcome

    data object SimilarityProjectionNotReady : MlAnalysisOutcome

    data class Unavailable(
        val reason: MlUnavailableReason,
    ) : MlAnalysisOutcome
}

/**
 * ML 분석 port(scope.md ⑦) — 실 ML 호출·gRPC·deadline·breaker는 4D.
 *
 * **`correlationId`를 받는다.** M4 완료 조건 「trace/
 * correlation id가 수집→판정→**ML**→알림 요청까지 유지」가 이 port 계약에도 걸린다 —
 * 4D가 남의 port를 고쳐야 하는 상황을 만들지 않기 위해 지금 닫는다. 이 slice의 실
 * 구현(fake)은 그 값을 쓰지 않아도 되지만, 시그니처에 있어야 4D의 실 어댑터가 ML
 * 호출 로그·헤더에 그 값을 실을 수 있다.
 *
 * **`suspend`다(scope.md ④, ADR 0010 D-2).** coroutine 취소가 gRPC cancel로
 * 전파되려면 이 자리부터 suspend 여야 한다 — 동기 port + 어댑터 내부 `runBlocking`은
 * 그 전파를 끊는다(설계 검토 (1) 「동기 port 로 되돌아감」 우회의 차단).
 */
fun interface MlAnalysisPort {
    /**
     * **M15/15A — 계정이 인자다.** 기회 분석의 합성 텍스트에 그 계정의 자격 사실(V12)이 들어간다
     * ([OperatorProfilePort] 와 같은 사유).
     */
    suspend fun analyze(
        account: AccountId,
        notice: Notice,
        correlationId: CorrelationId,
    ): MlAnalysisOutcome
}

/**
 * run 범위 용량 스냅샷(scope.md ⑧, 결정 10) — [EvaluateCandidatesUseCase.evaluate] 진입에서
 * **정확히 한 번**만 읽는다(legacy 실패 형태 ⑧ 「용량이 스캔·영속 두 시점에 다르게
 * 세어진다」의 뒤집기 — 두 번째 읽기 경로 자체가 시그니처에 없다).
 */
data class CapacitySnapshot(
    val currentActiveBids: Int,
    val maxActiveBids: Int,
)

/** 용량 조회 port(scope.md ⑧) — 실 계수는 이 slice 밖(3D/4C-2 저장소 질의). */
fun interface CapacityPort {
    fun snapshot(): CapacitySnapshot
}

/**
 * 알림 요청 값(scope.md — 「알림 요청을 낳는 자리까지」, 설계 검토 (3) 미달 점검) —
 * **요청**과 **배달**을 타입으로 가른다. `verdict`가 [Verdict.BidNow]로 고정돼 있어
 * 이 값 자체가 「판정이 확정적으로 승격이었다」를 나른다. 생성자는 `internal` — 밖에서
 * 지으면 「판정 없이 알림을 요청했다」를 위조.
 *
 * **`evidence`(D-4D4-3)** — 필수 인자. 근거는 같은 `reach` 호출의 `outcome`
 * 에서만 온다(scope.md 우회 (3)) — 생성자가 `internal`이라 다른 호출·다른 공고의
 * 근거를 여기 실을 수 없다.
 */
@ConsistentCopyVisibility
data class NotificationRequest internal constructor(
    val noticeId: NoticeId,
    val correlationId: CorrelationId,
    val verdict: Verdict.BidNow,
    val evidence: PredictionEvidence,
    /**
     * 이 판정이 지난 사다리 정책의 버전(D-6F10-19) — 기본값이 **없다**: 빠뜨리면 컴파일이
     * 깨진다(`evidence` 를 필수 인자로 둔 것과 같은 축). `reach` 가 `Resolution.Resolved` 에
     * 싣는 것과 **같은 인스턴스**를 받는다([EVALUATION_LADDER_POLICY_VERSION]) — 두 자리에
     * 값을 적으면 「판정에 쓰인 버전」과 「행에 적힌 버전」이 갈린다.
     */
    val ladderPolicyVersion: PolicyVersion,
    /** 이 판정이 읽은 운영자 전략의 개정 번호(D-6F10-19) — 기본값 없음, 같은 이유. */
    val strategyRevision: StrategyRevision,
)

/** [NotificationRequestPort]의 결과 — 배달 성공을 주장하지 않는다(요청 접수/실패/억제만). */
sealed interface NotificationRequestOutcome {
    data object Requested : NotificationRequestOutcome

    data object Failed : NotificationRequestOutcome

    /**
     * **전역 채널로 보내지 않았다 — 실패가 아니다**(M15/15A, 계약 「Telegram」).
     *
     * 전역 발송 채널은 하나뿐이고 그 채널의 수신자는 운영자 한 사람이다. 계정이 여럿이 된 뒤
     * 모든 계정의 후보를 그리로 보내면 **남의 후보가 운영자 전화기로 간다** — 이 slice 가 닫는
     * 누출과 같은 부류다. 그래서 전역 채널은 **가장 작은 계정**(운영 계정)의 run 만 받고, 나머지
     * 계정의 run 은 억제 채널을 받아 알림함에만 남긴다.
     *
     * **[Failed] 와 같은 값으로 접지 않는다.** 실패는 「보내려 했는데 안 됐다」(종료 코드가
     * 비-0 이어야 한다)이고 억제는 「보내지 않기로 했다」(정상이다). 둘을 한 값으로 두면 계약대로
     * 도는 run 이 매번 INCOMPLETE 로 끝나거나, 반대로 진짜 실패가 조용해진다. [Requested] 로
     * 접지 않는 이유도 같다 — 그러면 종료 줄의 `requested=` 가 **보내지 않은 건수를 포함**해
     * 거짓이 된다.
     */
    data object Suppressed : NotificationRequestOutcome
}

/**
 * 판정 하나에 대한 **알림 요청의 처분**(D-6F10-18 ⑤) — `CandidateEvaluation.Reached` 가
 * 이 값을 싣는다. 앞 판의 `reach` 는 [NotificationRequestPort.request] 의 반환을
 * **버렸다**: 그래서 outbox 쓰기가 실패해도 run 은 성공으로 끝났고, 오늘 평가에는 판정
 * 기록 표가 없어(D-6F7-2) outbox 행이 판정의 **유일한 영속 흔적**이므로 그것은 판정이
 * 흔적 없이 사라지는 길이었다.
 *
 * **nullable 이 아니다.** 「승격이 아니어서 요청하지 않았다」는 결측이 아니라 **사실**이고,
 * `null` 로 두면 소비자가 그 둘(요청 안 함 / 요청 결과 모름)을 가를 수 없다 — v2-지침서 §5
 * 「불법 상태를 타입으로 차단」. 러너는 소진 `when` 으로 [Requested] 안의 `Failed` 만 센다.
 */
sealed interface NotificationDisposition {
    /** 판정이 `BidNow` 가 아니어서 요청 자체가 없다 — 실패가 아니다. */
    data object NotApplicable : NotificationDisposition

    data class Requested(
        val outcome: NotificationRequestOutcome,
    ) : NotificationDisposition
}

/** 알림 요청 port(scope.md) — 실 발송·렌더링은 4E. */
fun interface NotificationRequestPort {
    fun request(notification: NotificationRequest): NotificationRequestOutcome
}

/**
 * 경쟁 표본 조회 축(D-4B7-3) — 같은 [CategoryCode]·과거 개찰 결과 창. `excludeNoticeId`
 * 는 대상 공고 자신을 표본에서 제외한다(설계 검토 우회 (1)). `asOf`는 미래 표본 누출을 막는
 * 기준 시각(호출부의 [bidvector.workflow.strategy.Clock]), `windowDays`·`limit`은
 * [OpportunityPolicyData]의 정책 슬롯에서 온다.
 */
data class CompetitionSampleQuery(
    val categoryCode: CategoryCode,
    val excludeNoticeId: NoticeId,
    val asOf: Instant,
    val windowDays: Int,
    val limit: Int,
)

/**
 * 표본 자격 판정이 후보를 제외한 사유(D-4B7-2) — 조용한 drop 대신 사유별로 센다.
 *
 * **`CANDIDATE_VANISHED`** — 「개찰 결과 존재」(D-4B7-2 ①)는
 * 어댑터의 SQL 조인이 스캔 시점에는 보장하지만, 복원은 그 뒤 별도 단건 `find(id)`
 * 두 번(`JdbcCompetitionSampleSource.candidatePair`)이라 스캔과 복원 사이에 행이
 * 사라지면(원칙상 이 저장소에 삭제 경로는 없지만 「조인이 이미 보장한다」는 더 이상
 * 정확한 서술이 아니다) 후보가 계수 없이 증발할 수 있었다 — 이 사유가 그 자리를
 * 채운다(합계 불변식: `samples.size + excluded.values.sum() == 후보 수`).
 *
 * **`RESERVE_PRICE_SEQUENCE_INVALID`** — 엔진이 `selected_numbers`
 * 를 wire `reserve_prices` 리스트의 1-기반 인덱스로 소비하므로, 행 수가
 * `expectedReservePriceCount`와 같아도 `sequenceNumber` 집합이 정확히 `1..N`이 아니면
 * (예: `002`~`016`) 위치와 번호가 어긋난다 — 건수만 보는 `RESERVE_PRICE_COUNT_MISMATCH`와
 * 다른 사유다.
 */
enum class SampleExclusionReason {
    RANK_ONE_RATE_MISSING,
    RESERVE_PRICE_COUNT_MISMATCH,
    RESERVE_PRICE_SEQUENCE_INVALID,
    RESERVE_PRICE_MISSING,
    DRAW_NUMBERS_OUT_OF_RANGE,
    BASE_AMOUNT_MISSING,
    OPENING_DATE_MISSING,
    CANDIDATE_VANISHED,
}

/** [CompetitionSamplePort]의 결과(D-4B7-9) — 조회 실패는 예외가 아니라 이 값이 진다. */
sealed interface CompetitionSampleSupply {
    data class Supplied(
        val samples: List<CompetitionSample>,
        val excluded: Map<SampleExclusionReason, Int>,
    ) : CompetitionSampleSupply

    data class Unavailable(
        val reason: MlUnavailableReason,
    ) : CompetitionSampleSupply
}

/**
 * 경쟁 표본 조회 port(D-4B7-4) — 구현(어댑터)은 조인·창·상한만 진다(RO, 쓰기 0,
 * 트랜잭션 없음). 자격·라벨·변환은 workflow 순수 함수(`SampleEligibility.kt`)가 진다 —
 * 판정을 SQL에 두지 않는다.
 */
fun interface CompetitionSamplePort {
    fun samplesFor(query: CompetitionSampleQuery): CompetitionSampleSupply
}

/**
 * trace 축 생성 port(scope.md ④, 4C-1 `EventIdFactory` 관례) — `workflow`는 난수를
 * 직접 잡지 않는다(4A 「workflow 외부 좌표 0」의 구조적 사실). 반환 타입은 4C-1이 이미
 * 세운 [CorrelationId](같은 `workflow` 모듈, `bidvector.workflow.event`)를 그대로
 * 재사용한다 — 이 축이 4C-2에서 실제 이벤트 봉투에 실릴 값과 같은 정체성을 가져야
 * 「trace가 수집→판정→ML→알림 요청까지 유지」(M4 완료 조건)가 성립한다.
 */
fun interface CorrelationIdFactory {
    fun newId(): CorrelationId
}
