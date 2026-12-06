package bidvector.adapters.retention

/**
 * 탈퇴 파기에서 **남기는** 사유(M17/17E D-17E-5) — 열거이고, 열거라야 한다: 「왜 안 지우는가」가
 * 표마다 적혀 있지 않으면 **분류 누락과 의도된 보존이 구별되지 않는다**([ExemptReason] 과 같은
 * 근거이고 같은 모양이다).
 */
internal enum class RetainReason {
    /** 공용 수집·공고 자료 — 계정의 것이 아니다. 마일스톤 문면 「공용 수집 자료는 남는다」. */
    PUBLIC_COLLECTION,

    /** 멱등 원장 — 지우면 중복 발송 방어가 열린다(`inbox` 가 전달을 그 표로 접는다). */
    IDEMPOTENCY_LEDGER,

    /**
     * 보안 감사 원장 — **탈퇴로 감사 흔적을 지우지 못한다.** 계정 축으로 지우면 「계정을 닫아
     * 자기 요청 이력을 없앤다」가 가능해진다.
     *
     * 다른 요청의 `subject` 에는 `account:<id>` 가 남지만 그 번호는 파기 뒤 **어떤 행과도 이어지지
     * 않고**(FK 가 없고 `account.id` 는 IDENTITY 라 재사용되지 않는다) 시간 축(보존 1년)이 그 행을
     * 지운다. **탈퇴 요청 자신의 행만은 계정 번호를 담지 않는다**(D-17E-5) — 그 한 행은 「이 번호가
     * 탈퇴했다」를 보존 기간 내내 말하게 되므로, 컨트롤러가 고정 라벨로 덮는다.
     */
    SECURITY_AUDIT,

    /**
     * **소유자 축이 없다** — 계정 FK 도 계정 열도 없고, 전역·시스템 행이 섞여 있다. 멱등 키의
     * 문자열(`notification-requested-<id>-…`)을 접두로 파싱해 지우는 설계를 쓰지 않는다: 그
     * 규약이 바뀌는 날 조용히 남의 행을 지우거나 아무 행도 지우지 않는다.
     *
     * 지금 그 선택이 안전한 근거는 실측이다 — 미발송 행이 타는 통로는 **전역 Telegram 채널**이고
     * (`channelHolderOf` 가 최소 계정 하나만 그 채널을 쥔다) 실린 내용은 공고 수준이다. 탈퇴한
     * 사용자에게 가는 것은 없다(그 사람의 `notification_inbox` 행은 파기된다). **계정별 외부
     * 채널이 생기면 그 근거가 사라진다** — 그때 이 표에 명시 소유자 축이 필요하다
     * (`OPEN-17E-OUTBOX-OWNER-AXIS`).
     */
    NO_OWNER_AXIS,

    /** 참조 데이터 — 계정과 무관하다. */
    REFERENCE_DATA,

    /** Flyway 이력 — 건드리면 `validate()` 가 깨진다. */
    SCHEMA_HISTORY,
}

/**
 * 표 하나의 **탈퇴 처분**(M17/17E D-17E-4).
 *
 * **보존 분류([RetentionRule])와 다른 축이다.** 그쪽은 시간이 정하고 이쪽은 계정의 수명이
 * 정한다 — 한 열거에 섞으면 「1년 지나면 지운다」와 「탈퇴하면 지운다」가 서로를 가린다.
 * 실제로 그 둘은 표마다 **독립이다**: `api_request_audit` 는 시간 축으로 지우고 탈퇴 축으로는
 * 남기며, `bid_record` 는 시간 축에서 빠지고 탈퇴 축으로 지운다.
 *
 * **`EraseWithParent` 변종을 두지 않는다**(쓰이지 않는 표면을 출하하지 않는다). 오늘 계정 소유
 * 표 전부가 자기 `account_id` 를 들고 있다(실측 — `account` 만 `id` 다). FK CASCADE 로만 딸려
 * 가는 계정 소유 자식이 생기면 그 변종을 **의도해서** 더하는 것이고, 그때까지 집합 등식이 그
 * 표를 분류 없이 지나가게 하지 않는다.
 */
internal sealed interface AccountErasureRule {
    val table: String

    /**
     * 그 계정의 행을 지운다. [accountColumn] 은 **선언이고 게이트가 그것을 카탈로그와 맞댄다** —
     * 틀린 열 이름은 「아무 행도 지우지 않는 파기」가 되고, 그것이 부분 파기의 가장 조용한 꼴이다.
     */
    data class EraseByAccount(
        override val table: String,
        val accountColumn: String,
    ) : AccountErasureRule

    data class Retain(
        override val table: String,
        val reason: RetainReason,
    ) : AccountErasureRule
}

/** 계정 표 자신의 이름과 그 열 — FK 포함 관계 술어의 부모 쪽이다. */
internal const val ACCOUNT_TABLE = "account"
internal const val ACCOUNT_KEY_COLUMN = "id"

/** 계정 소유 표의 관례 열 이름 — `account` 자신만 예외다(자기 키가 소유자다). */
internal const val ACCOUNT_OWNER_COLUMN = "account_id"

/**
 * **탈퇴 파기 분류 레지스트리**(M17/17E) — 마일스톤 문면 「계정 소유 행은 지우고 공용 수집
 * 자료는 남는다」를 표 단위로 편 것이다.
 *
 * 이 목록은 **스키마 정본과 분할 등식**이고 그 위에 술어 둘이 더 선다
 * (`AccountErasureRegistryTest`):
 *
 *  1. **분할 등식** — 이 목록의 표 집합 == `information_schema.tables`(public). 새 표는 처분을
 *     적지 않고는 초록이 되지 않는다.
 *  2. **카탈로그 포함 관계** — `account` 를 참조하는 FK 를 가진 표 집합 ⊆ [EraseByAccount] 의
 *     표 집합이고, **그 FK 의 자식 열이 선언한 [EraseByAccount.accountColumn] 과 같다.**
 *     열 이름을 grep 하지 않는다 — 판정 입력이 `pg_constraint` 다. 우회하려면 FK 를 떼야 하고,
 *     떼면 술어 1 이 그 표의 처분을 요구한다.
 *  3. **파기 실측**(V33 뒤) — 분류된 표를 fixture 가 전수 심고, 계정 하나를 파기한 뒤
 *     [EraseByAccount] 전수에서 그 계정의 행이 0 · [Retain] 전수에서 행 수가 불변인지 센다.
 *
 * 술어 1 혼자면 새 계정 소유 표를 `Retain` 으로 적어 지날 수 있고, 2 혼자면 FK 없이 계정을
 * 담는 표가 분류 밖에 머문다 — **둘이 함께여야 닫힌다.**
 */
internal val ACCOUNT_ERASURE_RULES: List<AccountErasureRule> =
    listOf(
        // --- 계정 신원·접근 ---
        // 계정 자신은 **자기 키가 소유자**다. 보존 분류에서는 `ACCOUNT_IDENTITY` 로 빠져 있고
        // (시간이 계정을 지우면 로그인이 불가능해진다) 그 KDoc 이 「파기 경로는 계정과 함께
        // 열린다」로 이 레지스트리를 가리킨다.
        AccountErasureRule.EraseByAccount(ACCOUNT_TABLE, ACCOUNT_KEY_COLUMN),
        AccountErasureRule.EraseByAccount("browser_session", ACCOUNT_OWNER_COLUMN),
        // --- 계정의 설정·사업 정보 ---
        AccountErasureRule.EraseByAccount("operator_strategy", ACCOUNT_OWNER_COLUMN),
        AccountErasureRule.EraseByAccount("operator_strategy_revision", ACCOUNT_OWNER_COLUMN),
        AccountErasureRule.EraseByAccount("operator_profile", ACCOUNT_OWNER_COLUMN),
        AccountErasureRule.EraseByAccount("edit_session", ACCOUNT_OWNER_COLUMN),
        AccountErasureRule.EraseByAccount("account_business_profile", ACCOUNT_OWNER_COLUMN),
        AccountErasureRule.EraseByAccount("account_construction_capacity", ACCOUNT_OWNER_COLUMN),
        // --- 입찰 이력 넷(V21) — **파기한다**(D-17E-6).
        //     보존 분류의 `OPERATOR_BID_HISTORY` 는 「계정이 있는 동안」의 규칙이고 그 KDoc 이
        //     「파기 경로는 계정과 함께 열린다」로 이 자리를 가리킨다. R-5(제출확인서 참조 3년)의
        //     대상인 PDF 저장소는 아직 없고, 결제·계약이 마일스톤 범위 밖이라 법정 보존 대상이
        //     서지 않는다 — 그 판단의 법무 확인은 `OPEN-17E-BID-HISTORY-LEGAL-HOLD` 다.
        //
        //     **이 넷은 트리거가 DELETE 를 막는다**(V21 `reject_mutation`). V33 이 그 거부를
        //     「표 소유자만 지운다」로 좁히고, 앱 역할은 권한 부재(1차)와 트리거(2차)에 여전히
        //     둘 다 걸린다 — GRANT 는 넓히지 않는다(D-17E-2).
        AccountErasureRule.EraseByAccount("bid_case", ACCOUNT_OWNER_COLUMN),
        AccountErasureRule.EraseByAccount("bid_case_transition", ACCOUNT_OWNER_COLUMN),
        AccountErasureRule.EraseByAccount("bid_draft", ACCOUNT_OWNER_COLUMN),
        AccountErasureRule.EraseByAccount("bid_record", ACCOUNT_OWNER_COLUMN),
        // --- 계정별 알림함·관측 ---
        AccountErasureRule.EraseByAccount("notification_inbox", ACCOUNT_OWNER_COLUMN),
        AccountErasureRule.EraseByAccount("ml_shadow_prediction", ACCOUNT_OWNER_COLUMN),
        // M17/17D 가 더한 표 — **이 분류를 게이트가 요구했다**: 17D 를 병합한 순간 술어 ①②가
        // 붉었다(카탈로그에 `account_id` 가 있는데 분류가 없다). 얼린 평가는 공고 같은 공공
        // 사실이 아니라 **그 계정이 만든 것**이라 탈퇴와 함께 사라진다.
        AccountErasureRule.EraseByAccount("evaluation_snapshot", ACCOUNT_OWNER_COLUMN),
        // --- 공용 수집·공고 자료 — 남는다 ---
        AccountErasureRule.Retain("raw_observation", RetainReason.PUBLIC_COLLECTION),
        AccountErasureRule.Retain("notice", RetainReason.PUBLIC_COLLECTION),
        AccountErasureRule.Retain("notice_audit", RetainReason.PUBLIC_COLLECTION),
        AccountErasureRule.Retain("notice_requirement", RetainReason.PUBLIC_COLLECTION),
        AccountErasureRule.Retain("notice_requirement_row", RetainReason.PUBLIC_COLLECTION),
        AccountErasureRule.Retain("opening_result", RetainReason.PUBLIC_COLLECTION),
        AccountErasureRule.Retain("opening_reserve_price", RetainReason.PUBLIC_COLLECTION),
        AccountErasureRule.Retain("qualification_text", RetainReason.PUBLIC_COLLECTION),
        AccountErasureRule.Retain("rejected_write", RetainReason.PUBLIC_COLLECTION),
        AccountErasureRule.Retain("collection_run", RetainReason.PUBLIC_COLLECTION),
        // --- 계정 식별자가 FK 없이 남는 자리 셋(실측) ---
        AccountErasureRule.Retain("api_request_audit", RetainReason.SECURITY_AUDIT),
        AccountErasureRule.Retain("outbox", RetainReason.NO_OWNER_AXIS),
        AccountErasureRule.Retain("inbox", RetainReason.IDEMPOTENCY_LEDGER),
        // --- 참조·스키마 ---
        AccountErasureRule.Retain("provenance_authority", RetainReason.REFERENCE_DATA),
        AccountErasureRule.Retain("flyway_schema_history", RetainReason.SCHEMA_HISTORY),
    )

/** 파기 대상 표와 그 소유자 열 — 파기 실행과 게이트가 같은 자리에서 읽는다. */
internal val ERASED_TABLES: Map<String, String> =
    ACCOUNT_ERASURE_RULES
        .filterIsInstance<AccountErasureRule.EraseByAccount>()
        .associate { it.table to it.accountColumn }

/**
 * **지우지 않는** 표 전수 — 술어 ③ 의 둘째 계수가 읽는 자리다(「[ERASED_TABLES] 에서 0」만
 * 세면 「전부 지우는」 구현과 구별되지 않는다). 같은 분류에서 유도하므로 분류가 바뀌면
 * 두 집합이 함께 움직인다.
 */
internal val RETAINED_TABLES: List<String> =
    ACCOUNT_ERASURE_RULES.filterIsInstance<AccountErasureRule.Retain>().map { it.table }
