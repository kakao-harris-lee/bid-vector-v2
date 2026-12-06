package bidvector.adapters.evaluationsnapshot

import bidvector.qualification.LicenseValidity
import bidvector.qualification.LmtGrpNo
import bidvector.qualification.RequirementGroupId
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
            "request_key",
            "evaluated_at",
            "notice_status",
            "notice_revision_number",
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
            "floor_policy_source",
            "floor_policy_effective_from",
            "ladder_policy_source",
            "ladder_policy_effective_from",
            "ml_state",
            "ml_unavailable_reason",
        )

    /**
     * 멱등(계약 R-2 · codex r3 R3) — `ON CONFLICT … DO NOTHING`. 같은 `(계정, 요청 키)` 의 둘째
     * 쓰기는 **첫 행을 남기고 지나간다**: 영향 행 0 이 그 사실이고 호출부가 그것을 값으로 낸다.
     * 덮어쓰기(`DO UPDATE`)는 쓰지 않는다 — 그러면 추가 전용이 거짓이 된다.
     *
     * **추론 대상을 요청 키 제약으로 못박는다.** 대상 없는 `DO NOTHING` 은 이 표의 **모든** 유일
     * 제약을 같은 침묵으로 삼킨다 — correlation 충돌(서버가 만드는 UUID 라 사실상 불가능하고,
     * 일어났다면 행이 손상됐다는 뜻이다)까지 「이미 적혔다」로 읽으면 호출부가 요청 키로 읽어도
     * 아무 행을 찾지 못해 조용히 모순된 상태로 들어간다. 그 쪽은 예외로 나가 적재 실패 사유가 된다.
     */
    val INSERT: String =
        "INSERT INTO evaluation_snapshot (${COLUMNS.joinToString(", ")}) " +
            "VALUES (${COLUMNS.joinToString(", ") { "?" }}) " +
            "ON CONFLICT (account_id, request_key) DO NOTHING"

    /**
     * 「내 계정이 이 공고에 대해 마지막으로 얼린 평가」 — `account_id` 가 **첫 술어**다(15A). 정렬은
     * `evaluated_at DESC` 이고 같은 시각이 둘이면 `id DESC` 가 가른다(시계가 같은 밀리초를 두 번
     * 낼 수 있으므로 정렬이 전순서여야 한다 — 아니면 결과가 실행마다 달라진다).
     */
    val SELECT_LATEST: String =
        "SELECT ${COLUMNS.joinToString(", ")} FROM evaluation_snapshot " +
            "WHERE account_id = ? AND notice_number = ? AND notice_round = ? " +
            "ORDER BY evaluated_at DESC, id DESC LIMIT 1"

    /**
     * 「내 계정이 **그 요청 키로** 얼린 평가」(codex r3 R3) — 멱등의 읽기 쪽이다. 유일 제약이
     * `(account_id, request_key)` 라 결과는 0 또는 1 행이고, `LIMIT 1` 은 그 사실에 기대지 않는
     * 방어가 아니라 계획을 못박는 상한이다.
     *
     * `account_id` 가 **첫 술어**다(15A) — 남의 키를 들고 와도 자기 계정의 행만 보인다.
     */
    val SELECT_BY_REQUEST_KEY: String =
        "SELECT ${COLUMNS.joinToString(", ")} FROM evaluation_snapshot " +
            "WHERE account_id = ? AND request_key = ? LIMIT 1"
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
            label == UNGROUPED -> {
                RequirementGroupId.Ungrouped
            }

            label.startsWith(NUMBERED_PREFIX) -> {
                RequirementGroupId.Numbered(LmtGrpNo(label.removePrefix(NUMBERED_PREFIX)))
            }

            else -> {
                error("evaluation_snapshot 의 그룹 라벨 꼴이 아니다: $label")
            }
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
