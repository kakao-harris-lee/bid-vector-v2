package bidvector.adapters.persistence

/**
 * M17/17D 얼린 평가 표(V32)의 열 기대 — `CleanMigrationColumnTest` 의 **표별 그룹 하나**다
 * (`mlShadowPredictionColumns` 와 같은 꼴: 그 파일의 500 줄 한도 때문에 합에 들어가는 항을 자기
 * 자리로 옮긴다).
 *
 * 이 목록이 든 주장은 **집합 등식**이다 — 열을 더하면서 여기 적지 않으면 그 축이 붉어진다. 그래서
 * 「응답에 칸을 더하고 얼리지 않는다」가 여기서도 한 겹 걸린다.
 *
 * `created_at` 만 DEFAULT 를 갖는다 — DB 가 찍고 앱은 INSERT 에 지정할 수 없다(V32 의 열 단위
 * `GRANT INSERT` 가 이 칸을 빼서 「추가 시각을 속일 수 없다」를 권한으로도 닫는다). `id` 는
 * identity 라 `column_default` 가 비어 있다(`hasDefault = false` — V1 의 identity PK 들과 같다).
 */
internal val evaluationSnapshotColumns: List<ColumnSpec> =
    listOf(
        ColumnSpec("evaluation_snapshot", "id", "bigint", false),
        ColumnSpec("evaluation_snapshot", "account_id", "bigint", false),
        ColumnSpec("evaluation_snapshot", "notice_number", "text", false),
        ColumnSpec("evaluation_snapshot", "notice_round", "text", false),
        ColumnSpec("evaluation_snapshot", "correlation_id", "text", false),
        // 요청 키 — **요청자가 만드는 이름**이다(codex r3 R3). `correlation_id` 와 나란히 서지만
        // 축이 다르다: 상관 ID 는 서버가 요청마다 새로 짓고, 이 칸은 같은 논리 요청에서 같다.
        // `request_key` 만 **nullable** 이다 — 「요청자가 키를 보내지 않았다」(H4). 유일 제약이
        // 기본 `NULLS DISTINCT` 라 그 행들은 서로 충돌하지 않는다.
        ColumnSpec("evaluation_snapshot", "request_key", "text", true),
        ColumnSpec("evaluation_snapshot", "evaluated_at", "timestamp with time zone", false),
        ColumnSpec("evaluation_snapshot", "notice_status", "text", false),
        ColumnSpec("evaluation_snapshot", "notice_revision_number", "bigint", false),
        ColumnSpec("evaluation_snapshot", "strategy_revision", "integer", false),
        ColumnSpec("evaluation_snapshot", "current_active_bids", "integer", false),
        ColumnSpec("evaluation_snapshot", "max_active_bids", "integer", false),
        ColumnSpec("evaluation_snapshot", "would_notify", "boolean", false),
        ColumnSpec("evaluation_snapshot", "inbox_outcome", "text", true),
        // 평가 축. `verdict_reasons`·`failed_watch_rules` 는 NOT NULL 빈 배열이 「없음」이다 —
        // NULL 과 빈 배열을 두 뜻으로 쓰지 않는다(짝 CHECK 가 빈 배열 쪽을 잰다).
        ColumnSpec("evaluation_snapshot", "outcome", "text", false),
        ColumnSpec("evaluation_snapshot", "verdict", "text", true),
        ColumnSpec("evaluation_snapshot", "verdict_reasons", "ARRAY", false),
        ColumnSpec("evaluation_snapshot", "drop_stage", "text", true),
        ColumnSpec("evaluation_snapshot", "drop_reason", "text", true),
        ColumnSpec("evaluation_snapshot", "failed_watch_rules", "ARRAY", false),
        ColumnSpec("evaluation_snapshot", "watch_undeterminable", "text", true),
        ColumnSpec("evaluation_snapshot", "score_threshold", "numeric", true),
        ColumnSpec("evaluation_snapshot", "score_actual", "numeric", true),
        // 자격 축. `license_required_licenses` 만 nullable 이다 — 「요건을 읽지 못했다」와
        // 「요건이 빈 집합이다」가 다른 사실이고 응답이 그 둘을 가른다.
        ColumnSpec("evaluation_snapshot", "license_verdict", "text", false),
        ColumnSpec("evaluation_snapshot", "license_uncertain_reason", "text", true),
        ColumnSpec("evaluation_snapshot", "license_required_licenses", "ARRAY", true),
        ColumnSpec("evaluation_snapshot", "license_requirement_source_fields", "ARRAY", false),
        ColumnSpec("evaluation_snapshot", "license_groups_satisfied", "ARRAY", false),
        ColumnSpec("evaluation_snapshot", "license_groups_missing", "ARRAY", false),
        ColumnSpec("evaluation_snapshot", "license_missing_licenses", "ARRAY", false),
        ColumnSpec("evaluation_snapshot", "license_unparsable_row_count", "integer", false),
        ColumnSpec("evaluation_snapshot", "license_validity", "text", false),
        ColumnSpec("evaluation_snapshot", "license_policy_source", "text", false),
        ColumnSpec("evaluation_snapshot", "license_policy_effective_from", "date", true),
        // 금액 축 여섯 — 전부 nullable 이고 짝 CHECK 가 「있으면 다 있다」를 잰다.
        // V21 `bid_draft` 의 금액 칸 관례와 같은 이름·자료형이다.
        ColumnSpec("evaluation_snapshot", "base_amount_won", "numeric", true),
        ColumnSpec("evaluation_snapshot", "base_amount_currency", "text", true),
        ColumnSpec("evaluation_snapshot", "base_amount_vat", "text", true),
        ColumnSpec("evaluation_snapshot", "base_amount_provenance", "text", true),
        ColumnSpec("evaluation_snapshot", "base_amount_provenance_detail", "text", true),
        ColumnSpec("evaluation_snapshot", "base_amount_resolution", "text", true),
        // 하한 축. `floor_rate_grounds` 만 NOT NULL 이다 — 근거가 없다는 것도 근거 상태다.
        ColumnSpec("evaluation_snapshot", "floor_rate_fraction", "numeric", true),
        ColumnSpec("evaluation_snapshot", "floor_rate_origin_kind", "text", true),
        ColumnSpec("evaluation_snapshot", "floor_rate_origin_detail", "text", true),
        ColumnSpec("evaluation_snapshot", "floor_rate_grounds", "text", false),
        // 정책 version 짝 둘 — 면허 짝과 같은 자료형·nullable 이다(시행일 NULL = 최초 판).
        ColumnSpec("evaluation_snapshot", "floor_policy_source", "text", false),
        ColumnSpec("evaluation_snapshot", "floor_policy_effective_from", "date", true),
        ColumnSpec("evaluation_snapshot", "ladder_policy_source", "text", false),
        ColumnSpec("evaluation_snapshot", "ladder_policy_effective_from", "date", true),
        ColumnSpec("evaluation_snapshot", "ml_state", "text", false),
        ColumnSpec("evaluation_snapshot", "ml_unavailable_reason", "text", true),
        ColumnSpec("evaluation_snapshot", "created_at", "timestamp with time zone", false, hasDefault = true),
    )
