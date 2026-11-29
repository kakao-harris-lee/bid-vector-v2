package bidvector.adapters.persistence

/**
 * M16/16C shadow 기록 표(V31)의 열 기대 — `CleanMigrationColumnTest` 의 **표별 그룹 하나**다.
 *
 * 그 파일이 표마다 `val …Columns` 를 두고 마지막에 합치는 구조라 이 표도 같은 꼴로 둔다. 자리를
 * 파일 밖으로 옮긴 이유는 그 파일이 500 줄 한도를 넘었기 때문이고(sizeGate 실측 529), 그 처방은
 * **데이터를 그룹으로 떼는 것**이다 — 단언을 반으로 가르는 기계적 분할이 아니라(그러면 축2·3·4 의
 * **집합 등식**이 깨진다) 합에 들어가는 항 하나를 자기 자리로 옮긴 것이다.
 */
internal val mlShadowPredictionColumns: List<ColumnSpec> =
    listOf(
        // M16/16C shadow 기록(V31, 추가만). 키 넷 + trace 하나 + 결말은 NOT NULL 이고,
        // **값 칸 전부가 nullable** 이다 — 예측이 오지 않은 결말에서 그 칸이 비는 것이
        // 이 표의 성질이다(V31 의 짝 ② 가 「비-예측이면 전부 NULL」을 강제한다).
        // `created_at` 만 DEFAULT 를 갖는다(보존 cutoff 축 — DB 가 찍고 앱은 INSERT 에
        // 지정할 수 없다). `elapsed_millis` 는 결말과 무관하게 항상 있다.
        ColumnSpec("ml_shadow_prediction", "run_id", "text", false),
        ColumnSpec("ml_shadow_prediction", "account_id", "bigint", false),
        ColumnSpec("ml_shadow_prediction", "notice_number", "text", false),
        ColumnSpec("ml_shadow_prediction", "notice_round", "text", false),
        ColumnSpec("ml_shadow_prediction", "correlation_id", "text", false),
        ColumnSpec("ml_shadow_prediction", "outcome", "text", false),
        ColumnSpec("ml_shadow_prediction", "reason", "text", true),
        ColumnSpec("ml_shadow_prediction", "sample_count", "integer", true),
        ColumnSpec("ml_shadow_prediction", "excluded_total", "integer", true),
        ColumnSpec("ml_shadow_prediction", "rate_conservative", "numeric", true),
        ColumnSpec("ml_shadow_prediction", "rate_base", "numeric", true),
        ColumnSpec("ml_shadow_prediction", "rate_aggressive", "numeric", true),
        ColumnSpec("ml_shadow_prediction", "fitness", "numeric", true),
        ColumnSpec("ml_shadow_prediction", "uncertainty_sample_size", "integer", true),
        ColumnSpec("ml_shadow_prediction", "uncertainty_dispersion", "numeric", true),
        ColumnSpec("ml_shadow_prediction", "uncertainty_estimate_margin", "numeric", true),
        ColumnSpec("ml_shadow_prediction", "uncertainty_interval_source", "text", true),
        // r1 cr B-M1 — 그 율이 걸린 금액. V1 `notice` 의 세 칸 관례와 같은 이름·자료형이다.
        ColumnSpec("ml_shadow_prediction", "base_amount_won", "numeric", true),
        ColumnSpec("ml_shadow_prediction", "base_amount_currency", "text", true),
        ColumnSpec("ml_shadow_prediction", "base_amount_vat", "text", true),
        ColumnSpec("ml_shadow_prediction", "release_id", "text", true),
        ColumnSpec("ml_shadow_prediction", "release_artifact_checksum", "text", true),
        ColumnSpec("ml_shadow_prediction", "release_feature_schema_version", "text", true),
        ColumnSpec("ml_shadow_prediction", "release_code_version", "text", true),
        ColumnSpec("ml_shadow_prediction", "release_dataset_id", "text", true),
        ColumnSpec("ml_shadow_prediction", "release_kind", "text", true),
        ColumnSpec("ml_shadow_prediction", "elapsed_millis", "bigint", false),
        ColumnSpec("ml_shadow_prediction", "created_at", "timestamp with time zone", false, true),
    )
