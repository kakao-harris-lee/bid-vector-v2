package bidvector.adapters.retention

import bidvector.procurement.FieldConcept
import bidvector.workflow.retention.RetentionTarget
import bidvector.workflow.retention.RetentionTreatment

/**
 * 시간 기준 파기에서 빠지는 사유(운영자 결정 A-4) — **열거이고, 열거라야 한다**: 「왜 안
 * 지우는가」가 표마다 적혀 있지 않으면 분류 누락과 의도된 제외가 구별되지 않는다.
 */
internal enum class ExemptReason {
    /** 싱글턴 설정 행(id=1) — 「기한 지난 행 삭제」가 현재 설정을 지운다. */
    SINGLETON_SETTING,

    /** 멱등 키 원장 — 지우면 중복 발송 방어가 열린다(relay 가 이 표로 접는다). */
    IDEMPOTENCY_LEDGER,

    /** 개정 이력 — 지우면 전략 왕복 감사가 사라진다. */
    REVISION_HISTORY,

    /** 수집 회계 원장 — PII 가 없고 수집 이력이 회계의 정본이다. */
    COLLECTION_LEDGER,

    /** 참조 데이터 — 시각 열 자체가 없다. */
    REFERENCE_DATA,

    /** Flyway 이력 — 건드리면 `validate()` 가 깨진다. */
    SCHEMA_HISTORY,

    /**
     * 추가 전용 감사 원장이고 **담당자 PII 가 들어올 경로가 없다.** `notice_audit.previous_row`
     * 는 `to_jsonb(OLD)`(V2 `notice_audit_insert`)라 `notice` 의 열 집합뿐이고, 담당자 키는 필드
     * 계약 레지스트리에 애초에 등재되지 않는다(D-3H-7, `FieldContractTest` 가 어떤 rawName 에도
     * `Ofcl` 가 없음을 단언). 파기도 마스킹도 하지 않는다 — 여기에 마스킹을 붙이면 얻는 것 없이
     * append-only 트리거의 구멍이 하나 더 생긴다(`RawObservationMaskingGuardTest` 가 그 성질을
     * 이 표에서도 재서 「구멍이 하나뿐」임을 잠근다).
     */
    AUDIT_WITHOUT_PII,

    /**
     * 계정 그 자체(M7/7D) — 「기한 지난 행 삭제」가 **로그인을 불가능하게 만든다**. 계정의 수명은
     * 시간이 아니라 운영자의 결정이 정하고, 그 결정 경로(탈퇴·파기)는 다수 사업자 마일스톤이
     * 연다(R-2 의 `후속`). 세션은 이 표와 달리 파기 대상이다 — 지워도 다시 로그인하면 된다.
     */
    ACCOUNT_IDENTITY,

    /**
     * 운영자의 입찰 이력(M7/7B) — 「기한 지난 행 삭제」가 **정산·증빙의 근거를 지운다.**
     * 이 넷의 수명은 시간이 아니라 R-5(제출확인서 참조 보관 **3년**)와 운영자의 결정이
     * 정하고, 그 날짜는 `bid_record.evidence_retain_until` 이 행마다 들고 있다.
     *
     * **파기 실행은 이 slice 밖이다**(계약 산출물 3 — PDF 저장소·파기 경로 제외). 그래서
     * 지금은 EXEMPT 이고, 3년 기한을 집행하는 경로는 저장소 slice 가 연다(알려진 제한).
     * 그때 이 분류를 `Purge` 로 바꾸는 것은 **그 slice 의 결정**이지 이 열거의 기본값이 아니다.
     */
    OPERATOR_BID_HISTORY,

    /**
     * 계정의 **현재 설정값**(M7/7C④ — 사업 정보 · 시평액). 「기한 지난 행 삭제」가 운영자가 신고한
     * 현재 값을 지운다 — 상호가 사라지면 SET-01 대사가 「판정 안 함」으로 떨어진다.
     *
     * 보존 기간 값을 **두지 않는다**: 이 행의 수명은 시간이 아니라 **소유 계정의 수명**과 같다
     * (계정이 있는 동안 현재 값이 있어야 한다). 그래서 기준 시각 열로 자르는 규칙이 성립하지 않고,
     * 파기 경로는 계정과 함께 열린다 — 탈퇴 파기는 R-2 의 `후속`(다수 사업자 마일스톤)이 연다
     * ([ACCOUNT_IDENTITY] 와 같은 축). [SINGLETON_SETTING] 과 다른 이유는 이 표가 싱글턴이 아니라
     * 계정당 한 행(또는 여러 행)이기 때문이다.
     */
    ACCOUNT_SETTING,
}

/** 파기 술어의 추가 조건 — 「시각만」과 「시각 + 종단 상태」 둘뿐이다. */
internal sealed interface PurgeCondition {
    data object TimeOnly : PurgeCondition

    /**
     * 상태 열이 [values] 안일 때만 지운다(운영자 결정 A-4 「미발송·임대 중 행 제외」).
     * `outbox` 의 `PENDING`·`CLAIMED`·`FAILED` 가 이 집합 밖이라 살아남는다.
     */
    data class TerminalStates(
        val column: String,
        val values: Set<String>,
    ) : PurgeCondition
}

/**
 * 표 하나의 보존 규칙(M6/6B-3 P-2). **불법 상태를 타입으로 막는다** — 「PURGE 인데 기준 시각
 * 열이 없다」·「EXEMPT 인데 마스킹 열이 있다」가 표현되지 않는다(열거 + nullable 필드로 두면
 * 둘 다 표현된다).
 */
internal sealed interface RetentionRule {
    val table: String
    val treatment: RetentionTreatment

    data class Purge(
        override val table: String,
        val insertedAtColumn: String,
        val condition: PurgeCondition,
    ) : RetentionRule {
        override val treatment: RetentionTreatment get() = RetentionTreatment.PURGE
    }

    data class MaskPii(
        override val table: String,
        val insertedAtColumn: String,
        val maskedAtColumn: String,
        val keyColumn: String,
        /** 원문 열 — 남김 집합으로 **반전 마스킹**한다(allow-list 밖은 전부 사라진다). */
        val rawColumn: String,
        /**
         * 투영 열 — **자신도 마스킹 대상**이다(운영자 결정 2026-10-14, D-6B3-3 ①). 그렇지 않으면
         * 업체 식별은 이 열에 영구히 남는다(표지가 찍히면 둘째 마스킹이 거부되므로).
         *
         * 남김 집합의 출처는 이 열이 **아니다**(D-6B3-5 ② — 앞 판은 그 행 자신의 키 집합을 썼고
         * 그래서 적재자가 마스킹 결과를 정할 수 있었다). 출처는 계약 레지스트리다.
         */
        val projectionColumn: String,
        /**
         * 지우는 PII 를 **개념 축**으로 선언한다(rawName 열거가 아니다) — 상류가 그 개념에 키를
         * 더하면 계약을 지나 자동으로 따라온다([removedRawNames]).
         */
        val maskedConcepts: Set<FieldConcept>,
    ) : RetentionRule {
        override val treatment: RetentionTreatment get() = RetentionTreatment.MASK_PII

        /** V18 관문 **⑤**(행 전체 불변 비교)가 **빼는 집합**과 같아야 하는 집합 — ④ 는 표지 열의 한 번만 전이다. */
        val maskedColumns: Set<String> get() = setOf(rawColumn, projectionColumn)
    }

    data class CascadeWithParent(
        override val table: String,
        val parentTable: String,
        /**
         * 이 표에도 **기한 가드가 걸린다**(운영자 결정 2026-10-14, D-6B3-3 ② — vr F-3). 부모를
         * 지우면 `ON DELETE CASCADE` 가 자식을 함께 지우므로, 기한 안쪽 자식이 있으면 부모를
         * 남긴다. 그 판정에 쓰는 자식의 적재 시각 열이다(비-CASCADE 자식과 같은 성질).
         */
        val insertedAtColumn: String,
    ) : RetentionRule {
        override val treatment: RetentionTreatment get() = RetentionTreatment.CASCADE_WITH_PARENT
    }

    data class Exempt(
        override val table: String,
        val reason: ExemptReason,
    ) : RetentionRule {
        override val treatment: RetentionTreatment get() = RetentionTreatment.EXEMPT
    }
}

/**
 * **보존 분류 레지스트리** — 운영자 결정 A-2·A-3·A-4 를 표 단위로 편 것이다.
 *
 * 이 목록은 **스키마 정본과 집합 등식**이어야 한다(설계 검토 우회 7): 등식이 깨지면
 * `PurgeExpiredData` 가 아무것도 지우지 않고 `UnclassifiedTables` 로 거부하고,
 * `RetentionRegistrySchemaEqualityTest` 가 빌드에서 먼저 붉어진다. 그래서 V19 가 표를 더하면
 * **분류를 적지 않고는 초록이 되지 않는다**.
 *
 * 기준 시각은 **적재 시각 축 하나**다(A-2) — 표마다 DB 가 적재 때 찍는 열
 * (`inserted_at`·`created_at`·`recorded_at`)이고, `api_request_audit` 만 애플리케이션이 싣는
 * `occurred_at`(그 표의 유일한 시각 열이자 적재 시각 — `RequestAuditFilter` 가 요청 종료
 * 시점에 한 행을 쓴다)이다.
 */
internal val RETENTION_TABLE_RULES: List<RetentionRule> =
    listOf(
        // --- 마스킹(A-3) — 지우지 않고 PII 만 지운다. 6G 백테스트 표본을 남긴다.
        RetentionRule.MaskPii(
            table = "raw_observation",
            insertedAtColumn = "inserted_at",
            maskedAtColumn = "pii_masked_at",
            keyColumn = "observation_key",
            rawColumn = "payload",
            projectionColumn = "payload_fields",
            // 운영자 결정 2026-10-14 — 업체 식별은 보존 기한 지움 결정의 대상이다. 담당자 키와 달리 이
            // 개념들은 계약에 **등재되어** 투영에 실리므로, 개념 축으로 빼지 않으면 남김 집합에
            // 들어온다. **집합을 여기서 열거하지 않는다**(D-6B3-5 ①): 선언은
            // [COMPANY_IDENTITY_CONCEPTS] 한 자리이고 그것이 `FieldConcept` 전수와 분할 등식이다 —
            // 앞 판은 이 자리에 둘을 적어 두었고 셋째 운반자가 조용히 빠졌다(vr R2-F1).
            maskedConcepts = COMPANY_IDENTITY_CONCEPTS,
        ),
        // --- 파기(결정 문면 「공고」) ---
        RetentionRule.Purge("notice", "created_at", PurgeCondition.TimeOnly),
        RetentionRule.Purge("opening_result", "created_at", PurgeCondition.TimeOnly),
        RetentionRule.Purge("opening_reserve_price", "created_at", PurgeCondition.TimeOnly),
        RetentionRule.Purge("qualification_text", "created_at", PurgeCondition.TimeOnly),
        RetentionRule.Purge("notice_requirement", "created_at", PurgeCondition.TimeOnly),
        RetentionRule.Purge("rejected_write", "recorded_at", PurgeCondition.TimeOnly),
        // --- 파기(결정 문면 「audit」) ---
        RetentionRule.Purge("api_request_audit", "occurred_at", PurgeCondition.TimeOnly),
        // --- 파기(결정 문면 「평가 이력」의 유일한 영속 흔적, A-4) ---
        RetentionRule.Purge(
            table = "outbox",
            insertedAtColumn = "inserted_at",
            condition =
                PurgeCondition.TerminalStates(
                    column = "state",
                    // V6 의 CHECK 어휘 다섯 가운데 **배달 하나**다(D-6B3-3 ③). `FAILED`·`ISOLATED`
                    // 도 종단이지만 둘 다 **한 번도 보내지지 않은** 상태라 A-4 의 「미발송 제외」에
                    // 들어간다 — 그 행은 잃은 알림의 유일한 흔적이다(알려진 제한: 영구 잔류).
                    values = setOf("DELIVERED"),
                ),
        ),
        // --- 파기(버려진 편집 세션, A-4 — `OPEN-6A2B-ABANDONED-SESSIONS` 를 닫는다) ---
        RetentionRule.Purge("edit_session", "created_at", PurgeCondition.TimeOnly),
        // --- 파기(M7/7D 브라우저 세션) — 폐기·만료된 행이 영구히 쌓일 이유가 없다. 지워도
        //     잃는 것은 「그 세션이 있었다」는 사실뿐이고 요청 이력은 `api_request_audit` 가 든다.
        //     기준 시각은 DB 가 적재 때 찍는 `created_at` 이다(A-2 의 적재 시각 축).
        RetentionRule.Purge("browser_session", "created_at", PurgeCondition.TimeOnly),
        // --- 파기(M7/7C③ 알림함) — [ExemptReason] 여덟 사유 어느 것도 맞지 않는다: 싱글턴
        //     설정도, 멱등 원장도(그쪽은 `inbox` 다 — 이름이 닮았을 뿐 다른 표다), 개정 이력도,
        //     수집 회계도, 참조 데이터도, 계정 신원도 아니다. 기한 지난 알림을 지워 잃는 것은
        //     「그 알림이 있었다」뿐이고, 그 사실의 원천(공고·개찰·입찰 건)은 각자의 표가 든다.
        //
        //     **읽음/안읽음은 파기 조건이 아니다**(운영자 결정 D-7C3-1 ⑥). 안읽음 항목을 영구
        //     보존하면 「기한이 지나면 사라진다」가 이 표에서 거짓이 되고, 그 예외를 두면
        //     `TerminalStates` 같은 상태 축이 하나 더 생긴다 — 안읽음이 쌓이는 문제는 보존
        //     분류가 아니라 화면이 푼다(알려진 제한에 등재).
        RetentionRule.Purge("notification_inbox", "created_at", PurgeCondition.TimeOnly),
        // --- 파기(M16/16C shadow 기록 — V31) — [ExemptReason] 열 가지 어느 것도 맞지 않는다:
        //     싱글턴 설정도, 멱등 원장도, 개정 이력도, 수집 회계도, 참조 데이터도, 계정 신원·설정도,
        //     입찰 이력도 아니다. 이 행은 **관측**이고 그 쓸모에는 기한이 있다 — 앞방향 검증(16F)은
        //     그 공고가 개찰된 뒤 수 주 안에 서고, 보존 1년은 그보다 훨씬 길다. PII 는 없으므로
        //     마스킹 축이 아니다(담을 칸이 V31 에 없다).
        //
        //     **추가 전용 표인데 파기 대상이다** — 모순이 아니다. V31 의 트리거는 UPDATE 만
        //     거부한다(DELETE 까지 거부하면 「기한이 지나면 사라진다」가 이 표에서 거짓이 된다).
        RetentionRule.Purge("ml_shadow_prediction", "created_at", PurgeCondition.TimeOnly),
        // --- 파기(M17/17D 얼린 평가 — V32) — 같은 사유다: 이 행은 **관측**이고 쓸모에 기한이 있다.
        //     복원이 재접속을 잇는 자리라 수명은 「그 공고를 아직 쓰는 동안」이고 보존 1년이 그
        //     상계다. [ExemptReason] 중 `OPERATOR_BID_HISTORY` 가 **아닌** 것이 중요하다 — 투찰
        //     이력(`bid_case` 들)은 운영자의 장부라 보존 제외지만, 평가 스냅샷은 그 장부가 아니라
        //     장부를 적기 전의 화면 입력이다(건을 담지 않은 평가가 대부분이다).
        //
        //     **추가 전용 표인데 파기 대상이다** — V31 과 같은 이유로 모순이 아니다. V32 의 트리거는
        //     UPDATE 만 거부하고, 파기는 소유자 연결이 돈다(계약 D-17D-7 ②, 실측 R-1).
        RetentionRule.Purge("evaluation_snapshot", "created_at", PurgeCondition.TimeOnly),
        // --- 부모와 함께 사라진다(FK ON DELETE CASCADE) — 단 기한 안쪽 행은 부모를 남긴다 ---
        RetentionRule.CascadeWithParent(
            table = "notice_requirement_row",
            parentTable = "notice_requirement",
            insertedAtColumn = "created_at",
        ),
        // --- 시간 기준 파기 대상 아님(A-4) ---
        RetentionRule.Exempt("notice_audit", ExemptReason.AUDIT_WITHOUT_PII),
        RetentionRule.Exempt("inbox", ExemptReason.IDEMPOTENCY_LEDGER),
        RetentionRule.Exempt("collection_run", ExemptReason.COLLECTION_LEDGER),
        RetentionRule.Exempt("operator_strategy", ExemptReason.ACCOUNT_SETTING),
        RetentionRule.Exempt("operator_profile", ExemptReason.ACCOUNT_SETTING),
        RetentionRule.Exempt("operator_strategy_revision", ExemptReason.REVISION_HISTORY),
        RetentionRule.Exempt("provenance_authority", ExemptReason.REFERENCE_DATA),
        RetentionRule.Exempt("account", ExemptReason.ACCOUNT_IDENTITY),
        // --- M7/7B 입찰 건 넷 — 운영자의 입찰 이력이라 시간 기준 파기 대상이 아니다.
        RetentionRule.Exempt("bid_case", ExemptReason.OPERATOR_BID_HISTORY),
        RetentionRule.Exempt("bid_case_transition", ExemptReason.OPERATOR_BID_HISTORY),
        RetentionRule.Exempt("bid_draft", ExemptReason.OPERATOR_BID_HISTORY),
        RetentionRule.Exempt("bid_record", ExemptReason.OPERATOR_BID_HISTORY),
        // --- M7/7C④ 계정 사업 정보 둘 — 현재 설정값이고 수명은 계정이 정한다.
        RetentionRule.Exempt("account_business_profile", ExemptReason.ACCOUNT_SETTING),
        RetentionRule.Exempt("account_construction_capacity", ExemptReason.ACCOUNT_SETTING),
        RetentionRule.Exempt("flyway_schema_history", ExemptReason.SCHEMA_HISTORY),
    )

internal fun RetentionRule.asTarget(): RetentionTarget = RetentionTarget(table, treatment)
