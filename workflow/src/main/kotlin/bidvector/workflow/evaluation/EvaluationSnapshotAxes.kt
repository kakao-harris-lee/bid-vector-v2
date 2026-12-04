package bidvector.workflow.evaluation

import bidvector.decision.BidNowReason
import bidvector.decision.PublishedFloorTrust
import bidvector.decision.ReviewReason
import bidvector.decision.SkipReason
import bidvector.decision.Verdict
import bidvector.qualification.LicenseVerdict
import bidvector.qualification.UncertainReason
import bidvector.strategy.WatchRuleId

/*
 * **얼린 평가의 축 어휘**(M17/17D, 계약 D-17D-1 개정) — 스냅샷이 적는 축의 열거와, 도메인 값에서
 * 그 열거로 가는 **소진 `when`** 들.
 *
 * 왜 `app.http` 가 아니라 여기인가: 스냅샷을 쓰고 읽는 것은 `adapters` 이고 그 모듈은 `app` 을 볼
 * 수 없다(의존 방향). 어휘를 `app` 에 두면 DB 에 들어가는 값이 **타입 없는 문자열**이 되고, 그러면
 * 「그때 그 판정이었다」를 적는 칸이 어느 어휘를 쓰는지 아무도 강제하지 않는다.
 *
 * **열거 이름이 wire 토큰과 같다.** 같게 둔 것은 우연이 아니라 `app` 의 응답 조립이 `name` 을 그대로
 * 싣게 하려는 것이다 — 세 번째 어휘(DB 토큰)가 생기지 않는다. 그 등식은
 * `EvaluationSnapshotVocabularyTest` 가 `app` 의 표시 열거와 대조해 잰다.
 *
 * **왜 도메인 sealed 를 그대로 싣지 않는가**: [CandidateEvaluation] · [Verdict] ·
 * `PublishedFloorTrust.Trusted` 의 생성자가 `internal` 이라 저장소가 **읽을 수는 있어도 되살릴 수
 * 없고**, `LicenseVerdict.Ineligible(missingByGroup)` 은 되살리려면 그룹마다 빈 면허 집합을 지어내야
 * 한다(그 행은 「그 그룹에 모자란 면허가 없다」고 거짓말한다). 그래서 **투영을 얼린다** — 투영이
 * 잃는 것은 응답이 이미 잃는 것과 같다(계약 D-17D-1 「그룹↔면허 짝」).
 */

/** 판정에 이르렀는가 — [CandidateEvaluation] 두 갈래. */
enum class SnapshotOutcome {
    REACHED,
    NOT_REACHED,
}

/** 판정 — `decision` 의 `Verdict` 세 갈래. 이르지 못한 평가에는 없다. */
enum class SnapshotVerdict {
    BID_NOW,
    REVIEW,
    SKIP,
}

/** 판정 사유 — `BidNowReason` ∪ `ReviewReason` ∪ `SkipReason` 의 합집합 어휘다. */
enum class SnapshotVerdictReason {
    PRIORITY_ABOVE_BID_NOW_THRESHOLD,
    FORCE_BID_OVERRIDE,
    PRIORITY_IN_REVIEW_BAND,
    ML_UNAVAILABLE,
    CAPACITY_HOLD,
    LOW_PRIORITY,
}

/**
 * 탈락 **단계** — 도메인은 sealed 타입이고 저장소는 열거를 적는다.
 *
 * **낱말이 wire 와 같다.** 응답은 이미 `NOTICE_LIFECYCLE` 꼴로 단계를 싣고 있었는데(`stageCode`),
 * 처음 판의 저장소는 도메인 타입 이름(`NoticeLifecycle`)을 적었다 — 같은 사실에 **세 번째 어휘**가
 * 생기고 복원 쪽에 꼴 변환이 하나 더 필요했다. 어휘를 하나로 맞춘다(D-17D-22 와 같은 처방).
 *
 * 단계가 늘면 아래 사상의 소진 `when` 이 **컴파일을 멈춘다** — 그것이 이 축의 회귀 방어이고,
 * 반사(reflection)로 하위 타입을 훑는 test 보다 이른 자리에서 막는다.
 */
enum class SnapshotDropStage {
    NOTICE_LIFECYCLE,
    WATCH_GATE,
    LICENSE_GATE,
    THRESHOLD_CONFIGURATION,
    ANALYSIS_BUDGET,
    ML_AVAILABILITY,
    SCORE_THRESHOLD,
}

/** 어디서 멈췄는가의 **사유** — [EvaluationDropReason] 열하나. 단계는 [SnapshotDropStage] 가 든다. */

enum class SnapshotDropReason {
    NOTICE_NOT_BIDDABLE,
    WATCH_GATE_NOT_CONFIGURED,
    WATCH_GATE_REJECTED,
    WATCH_GATE_UNDETERMINABLE,
    WATCH_SUBJECT_UNAVAILABLE,
    LICENSE_INELIGIBLE,
    ACTION_THRESHOLDS_NOT_CONFIGURED,
    ANALYSIS_BUDGET_EXHAUSTED,
    SIMILARITY_PROJECTION_NOT_READY,
    BELOW_MINIMUM_MATCH_SCORE,
    BELOW_MINIMUM_PROBABILITY_SCORE,
}

/** 걸린 감시 규칙 — `strategy` 의 `WatchRuleId` 일곱. **사용자 작명이 아니다**(계약 D-17D-12). */
enum class SnapshotWatchRule {
    FOCUS_CATEGORY,
    FOCUS_REGION,
    EXCLUDE_REGION,
    REQUIRED_KEYWORD,
    EXCLUDE_KEYWORD,
    MIN_BUDGET,
    MAX_BUDGET,
}

/**
 * 감시 축 판정 불가의 **축 수준** 사유 — 안쪽 `ReasonCode`(과세 불일치·provenance 미선언)는
 * 응답에 칸이 없고 스냅샷에도 없다(응답이 잃는 것과 같은 것을 잃는다).
 */
enum class SnapshotWatchUndeterminable {
    BASE_AMOUNT_ABSENT,
    BUDGET_NOT_COMPARABLE,
}

/** 면허 자격 판정 — `Uncertain ≠ Ineligible`(U-5)이 이 열거에서도 유지된다. */
enum class SnapshotLicenseVerdict {
    ELIGIBLE,
    INELIGIBLE,
    UNCERTAIN,
}

/** 면허 판정 미결 사유 — `qualification` 의 `UncertainReason` 다섯. */
enum class SnapshotUncertainReason {
    REQUIREMENT_DATA_ABSENT,
    REQUIREMENT_UNPARSABLE,
    OPERATOR_LICENSES_NOT_DECLARED,
    COLLECTION_FAILED,
    PERMITTED_INDUSTRY_COMBINATION_RULE_UNDECIDED,
}

/** 게시 하한율이 근거로 설 수 있는가 — DEC-10 게이트 판정 넷과 하나씩 맞물린다. */
enum class SnapshotFloorGrounds {
    USABLE,
    ABSENT,
    IMPLAUSIBLE,
    ORIGIN_NOT_PUBLISHED,
}

/** ML 단계에서 무엇이 일어났는가 — 「이르지 못했다」와 「미가용」은 다른 사실이다. */
enum class SnapshotMlState {
    ANALYZED,
    UNAVAILABLE,
    SIMILARITY_PROJECTION_NOT_READY,
    NOT_REACHED,
}

/** 알림함 기록의 처분 — `null`(계정 주체 없음)은 이 열거 밖이고 사유 칸이 말한다. */
enum class SnapshotInboxRecord {
    RECORDED_NEW,
    RECORDED_UPDATED,
    NOT_RECORDED,
}
