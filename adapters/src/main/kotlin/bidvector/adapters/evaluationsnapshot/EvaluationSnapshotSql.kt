package bidvector.adapters.evaluationsnapshot

import bidvector.decision.MlUnavailableReason
import bidvector.qualification.LicenseValidity
import bidvector.qualification.LmtGrpNo
import bidvector.qualification.RequirementGroupId
import bidvector.workflow.evaluation.EvaluationStage
import bidvector.workflow.notificationinbox.NotificationInboxOutcome

/**
 * V32 `evaluation_snapshot` 의 SQL 과 어휘 코덱(M17/17D ①).
 *
 * 열 목록을 **한 자리에서** 적는다 — INSERT 의 열 순서와 SELECT 의 열 이름이 같은 상수에서
 * 나오므로, 열을 더할 때 한쪽만 고치는 일이 생기지 않는다.
 */
internal object EvaluationSnapshotSql {
    /**
     * INSERT 가 넣는 열 전수 — **`id`·`created_at` 은 없다**(IDENTITY 와 서버 기본값이 찍고, V32 의
     * 열 단위 GRANT 가 애초에 그 둘을 주지 않는다).
     */
    val COLUMNS: List<String> =
        listOf(
            "account_id",
            "notice_number",
            "notice_round",
            "correlation_id",
            "evaluated_at",
            "notice_status",
            "strategy_revision",
            "current_active_bids",
            "max_active_bids",
            "would_notify",
            "inbox_outcome",
            "outcome",
            "verdict",
            "verdict_reasons",
            "drop_stage",
            "drop_reason",
            "failed_watch_rules",
            "watch_undeterminable",
            "score_threshold",
            "score_actual",
            "license_verdict",
            "license_uncertain_reason",
            "license_required_licenses",
            "license_requirement_source_fields",
            "license_groups_satisfied",
            "license_groups_missing",
            "license_missing_licenses",
            "license_unparsable_row_count",
            "license_validity",
            "license_policy_source",
            "license_policy_effective_from",
            "base_amount_won",
            "base_amount_currency",
            "base_amount_vat",
            "base_amount_provenance",
            "base_amount_provenance_detail",
            "base_amount_resolution",
            "floor_rate_fraction",
            "floor_rate_origin_kind",
            "floor_rate_origin_detail",
            "floor_rate_grounds",
            "ml_state",
            "ml_unavailable_reason",
        )

    /**
     * 멱등 무해(계약 D-17D-9) — `ON CONFLICT … DO NOTHING`. 같은 `(계정, correlation id)` 의 둘째
     * 쓰기는 **첫 행을 남기고 지나간다**: 영향 행 0 이 그 사실이고 호출부가 그것을 값으로 낸다.
     * 덮어쓰기(`DO UPDATE`)는 쓰지 않는다 — 그러면 추가 전용이 거짓이 된다.
     */
    val INSERT: String =
        "INSERT INTO evaluation_snapshot (${COLUMNS.joinToString(", ")}) " +
            "VALUES (${COLUMNS.joinToString(", ") { "?" }}) " +
            "ON CONFLICT (account_id, correlation_id) DO NOTHING"

    /**
     * 「내 계정이 이 공고에 대해 마지막으로 얼린 평가」 — `account_id` 가 **첫 술어**다(15A). 정렬은
     * `evaluated_at DESC` 이고 같은 시각이 둘이면 `id DESC` 가 가른다(시계가 같은 밀리초를 두 번
     * 낼 수 있으므로 정렬이 전순서여야 한다 — 아니면 결과가 실행마다 달라진다).
     */
    val SELECT_LATEST: String =
        "SELECT ${COLUMNS.joinToString(", ")} FROM evaluation_snapshot " +
            "WHERE account_id = ? AND notice_number = ? AND notice_round = ? " +
            "ORDER BY evaluated_at DESC, id DESC LIMIT 1"
}

/**
 * 요건 그룹 ↔ 저장 라벨의 **역함수 쌍**(V21 의 `FloorRateOriginCodec` 과 같은 자리 — 저장소에
 * 셋째 어휘가 생기지 않게 한 자리에 둔다).
 *
 * `G` 접두가 번호 있는 그룹과 번호 없는 묶음을 가른다 — [LmtGrpNo] 가 임의 문자열이어도
 * `"G" + 무엇` 은 [UNGROUPED] 와 같아질 수 없으므로 역함수가 모호해지지 않는다.
 */
internal object RequirementGroupCodec {
    private const val NUMBERED_PREFIX = "G"
    const val UNGROUPED = "UNGROUPED"

    fun encode(group: RequirementGroupId): String =
        when (group) {
            is RequirementGroupId.Numbered -> NUMBERED_PREFIX + group.groupNo.value
            RequirementGroupId.Ungrouped -> UNGROUPED
        }

    /**
     * 역함수 — 꼴이 아닌 값은 **행이 손상됐다는 뜻**이라 예외로 낸다(업무 흐름의 분기가 아니다).
     * 그 행은 이 저장소가 쓴 것이 아니므로 「사유를 값으로」 규율의 대상이 아니다.
     */
    fun decode(label: String): RequirementGroupId =
        when {
            label == UNGROUPED -> RequirementGroupId.Ungrouped
            label.startsWith(NUMBERED_PREFIX) -> RequirementGroupId.Numbered(LmtGrpNo(label.removePrefix(NUMBERED_PREFIX)))
            else -> error("evaluation_snapshot 의 그룹 라벨 꼴이 아니다: $label")
        }
}

/**
 * 면허 유효기간 표시 — sealed 단일 variant 라 코덱이 한 줄이다. 가지가 늘면 소진 `when` 이
 * 컴파일을 멈추고, V32 의 CHECK 를 함께 늘리지 않으면 쓰기가 거부된다.
 */
internal object LicenseValidityCodec {
    fun encode(validity: LicenseValidity): String =
        when (validity) {
            LicenseValidity.NotVerified -> "NotVerified"
        }

    fun decode(label: String): LicenseValidity =
        when (label) {
            "NotVerified" -> LicenseValidity.NotVerified
            else -> error("evaluation_snapshot 의 면허 유효기간 어휘가 아니다: $label")
        }
}

/**
 * ML 미가용 사유 — **V31 `ml_shadow_prediction.reason` 과 같은 표기다**(V32 머리말의 어휘 예외).
 * 같은 열거를 두 표가 다르게 적으면 운영자가 두 어휘를 들고 조인해야 한다.
 *
 * 그 표의 매핑과 이 매핑이 **같은 자리에 살지 못한다** — `adapters.ml` 은 `architecture-policy`
 * 의 좁힌 뿌리 때문에 이 패키지를 참조할 수 없고 그 반대도 같다(중복이 아니라 경계가 강제한
 * 위치다 — `JdbcMlShadowRecordStore` KDoc 이 같은 사실을 적는다). 두 표기가 같다는 것은
 * `EvaluationSnapshotVocabularyTest` 가 V31·V32 의 CHECK 어휘를 맞대 잰다.
 */
internal object MlUnavailableReasonCodec {
    fun encode(reason: MlUnavailableReason): String =
        when (reason) {
            MlUnavailableReason.ScoreNotProvided -> "SCORE_NOT_PROVIDED"
            MlUnavailableReason.DeadlineExceeded -> "DEADLINE_EXCEEDED"
            MlUnavailableReason.CircuitOpen -> "CIRCUIT_OPEN"
            MlUnavailableReason.RetryBudgetExhausted -> "RETRY_BUDGET_EXHAUSTED"
            MlUnavailableReason.TransportFailed -> "TRANSPORT_FAILED"
            MlUnavailableReason.ModelNotReady -> "MODEL_NOT_READY"
            MlUnavailableReason.ReleaseMismatch -> "RELEASE_MISMATCH"
            MlUnavailableReason.ContractViolation -> "CONTRACT_VIOLATION"
            MlUnavailableReason.UnsupportedSchema -> "UNSUPPORTED_SCHEMA"
            MlUnavailableReason.UnsupportedRelease -> "UNSUPPORTED_RELEASE"
            MlUnavailableReason.InvalidRequest -> "INVALID_REQUEST"
        }

    /** 역함수 — [MlUnavailableReason] 은 sealed 라 `entries` 가 없고, 소진 `when` 의 역을 손으로 적는다. */
    fun decode(label: String): MlUnavailableReason =
        when (label) {
            "SCORE_NOT_PROVIDED" -> MlUnavailableReason.ScoreNotProvided
            "DEADLINE_EXCEEDED" -> MlUnavailableReason.DeadlineExceeded
            "CIRCUIT_OPEN" -> MlUnavailableReason.CircuitOpen
            "RETRY_BUDGET_EXHAUSTED" -> MlUnavailableReason.RetryBudgetExhausted
            "TRANSPORT_FAILED" -> MlUnavailableReason.TransportFailed
            "MODEL_NOT_READY" -> MlUnavailableReason.ModelNotReady
            "RELEASE_MISMATCH" -> MlUnavailableReason.ReleaseMismatch
            "CONTRACT_VIOLATION" -> MlUnavailableReason.ContractViolation
            "UNSUPPORTED_SCHEMA" -> MlUnavailableReason.UnsupportedSchema
            "UNSUPPORTED_RELEASE" -> MlUnavailableReason.UnsupportedRelease
            "INVALID_REQUEST" -> MlUnavailableReason.InvalidRequest
            else -> error("evaluation_snapshot 의 ML 미가용 사유 어휘가 아니다: $label")
        }
}

/**
 * 알림함 기록의 처분 — sealed 세 갈래를 **소진 `when`** 으로 적는다. `null`(포트를 부르지 않았다)은
 * 이 코덱을 지나지 않는다: 그 사실은 열의 NULL 이 들고, 둘을 한 값으로 접으면 「불렀는데 실패」와
 * 구별되지 않는다.
 */
internal object InboxOutcomeCodec {
    fun encode(outcome: NotificationInboxOutcome): String =
        when (outcome) {
            NotificationInboxOutcome.Created -> "Created"
            NotificationInboxOutcome.Updated -> "Updated"
            NotificationInboxOutcome.Failed -> "Failed"
        }

    fun decode(label: String): NotificationInboxOutcome =
        when (label) {
            "Created" -> NotificationInboxOutcome.Created
            "Updated" -> NotificationInboxOutcome.Updated
            "Failed" -> NotificationInboxOutcome.Failed
            else -> error("evaluation_snapshot 의 알림함 처분 어휘가 아니다: $label")
        }
}

/**
 * 탈락 **단계** — [EvaluationStage] 는 sealed 라 `name`·`valueOf` 가 없다. 어휘는 그 갈래의
 * **이름 그대로**다(V32 의 어휘 표기 규칙) — 표시 어휘(`NOTICE_LIFECYCLE`)로 옮기는 것은 `app` 의
 * 일이고, 저장소가 그 변환을 하면 셋째 어휘가 생긴다.
 */
internal object EvaluationStageCodec {
    fun encode(stage: EvaluationStage): String =
        when (stage) {
            EvaluationStage.NoticeLifecycle -> "NoticeLifecycle"
            EvaluationStage.WatchGate -> "WatchGate"
            EvaluationStage.LicenseGate -> "LicenseGate"
            EvaluationStage.ThresholdConfiguration -> "ThresholdConfiguration"
            EvaluationStage.AnalysisBudget -> "AnalysisBudget"
            EvaluationStage.MlAvailability -> "MlAvailability"
            EvaluationStage.ScoreThreshold -> "ScoreThreshold"
        }

    fun decode(label: String): EvaluationStage =
        when (label) {
            "NoticeLifecycle" -> EvaluationStage.NoticeLifecycle
            "WatchGate" -> EvaluationStage.WatchGate
            "LicenseGate" -> EvaluationStage.LicenseGate
            "ThresholdConfiguration" -> EvaluationStage.ThresholdConfiguration
            "AnalysisBudget" -> EvaluationStage.AnalysisBudget
            "MlAvailability" -> EvaluationStage.MlAvailability
            "ScoreThreshold" -> EvaluationStage.ScoreThreshold
            else -> error("evaluation_snapshot 의 탈락 단계 어휘가 아니다: $label")
        }
}
