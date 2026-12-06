package bidvector.adapters.retention

/**
 * 얼린 평가 한 행 — 보존 분류가 **분류만 되고 재지 않는 표**를 남기지 않도록 심는다
 * (`RetentionRegistrySchemaEqualityTest` 의 fixture 전수 등식).
 *
 * 요청 키는 꼴 CHECK 를 지나야 하므로 `gen_random_uuid()` 로 받는다(Postgres 13+ 내장, 소문자
 * 정규형이다) — 손으로 적은 문자열은 그 CHECK 를 지나지 못하고, 이 행이 재는 축(`created_at`)은
 * 그 값에 매이지 않는다.
 *
 * **NOT NULL 열만 적는다.** 나머지는 이 표에서 「없다」가 뜻을 갖는 칸이고, 보존이
 * 재는 축은 `created_at` 하나다. 적는 모양은 **짝 CHECK 를 지나는 가장 작은 적법한 행**이다 —
 * 이르지 못한 평가(단계·사유가 **있어야** 하고 판정 사유는 **없어야** 한다) · 하한율 부재(값이
 * 없어야 한다) · ML 미도달(미가용 사유가 없어야 한다). 한 칸만 비틀면 표가 거부한다. 공고 판
 * 번호는 **1**(그 열의 CHECK 하한이고, 이 행은 가장 작은 적법한 값을 든다).
 *
 * 자기 파일에 사는 이유는 길이다 — 이 한 행이 공유 fixture 파일을 500 줄 한도 위로 밀어 올렸고,
 * 그 파일은 여러 레인이 함께 만진다. 표 하나의 모양과 그 모양의 **사유**가 한자리에 있는 편이
 * 읽기에도 낫다.
 */
internal val EVALUATION_SNAPSHOT_SEED =
    TableSeed("evaluation_snapshot") { tag, at ->
        listOf(
            "INSERT INTO evaluation_snapshot (account_id, notice_number, notice_round, correlation_id, request_key, " +
                "evaluated_at, notice_status, notice_revision_number, strategy_revision, " +
                "current_active_bids, max_active_bids, " +
                "would_notify, outcome, verdict_reasons, drop_stage, drop_reason, failed_watch_rules, " +
                "license_verdict, license_requirement_source_fields, license_groups_satisfied, " +
                "license_groups_missing, license_missing_licenses, license_unparsable_row_count, " +
                "license_validity, license_policy_source, floor_rate_grounds, floor_policy_source, " +
                "ladder_policy_source, ml_state, created_at) " +
                "SELECT id, 'RET-$tag', '001', 'corr-ret-snap-$tag', gen_random_uuid()::text, " +
                "'$at', 'Open', 1, 0, 0, 0, false, " +
                "'NOT_REACHED', '{}'::text[], 'WATCH_GATE', 'WATCH_GATE_REJECTED', '{}'::text[], " +
                "'ELIGIBLE', '{}'::text[], '{}'::text[], '{}'::text[], '{}'::text[], 0, " +
                "'NotVerified', 'retention-fixture', 'ABSENT', 'retention-fixture-floor', " +
                "'retention-fixture-ladder', 'NOT_REACHED', '$at' " +
                "FROM account WHERE login_name = 'ret-$tag'",
        )
    }
