package bidvector.adapters.persistence

/**
 * 계정·세션·프로필·알림함의 컬럼 등재 — `CleanMigrationColumnTest`(sizeGate 500 줄, v2-지침서 §5)
 * 에서 갈라 나왔다. `BidCaseColumnSpecs`·`EvaluationSnapshotColumnSpecs` 가 같은 이유로 갈라진
 * 것과 **같은 전례**이고 기능 변경이 없다 — 그 test 의 합성에 이 목록이 그대로 더해진다.
 *
 * 등재가 **전수**라는 것이 이 목록의 뜻이다: 컬럼 하나를 더하거나 타입을 바꾸면 그 test 가
 * 붉어진다. M17/17E 의 `account.closed_at` 이 이 목록에 든 것도 그래서다.
 *
 * 프로필 영속(추가만, D-6F6-2·D-6F6-3). `V12__operator_profile.sql`. 업종·지역 어휘는 전략과 같은
 * 이유로 NOT NULL 배열(빈 목록이 「없음」). `licenses_declared` 가 `license_names` 와 짝을 이뤄 세
 * 상태(미설정=행 없음 · NotDeclared · Declared(빈 목록))를 구분한다.
 */
internal val operatorProfileColumns: List<ColumnSpec> =
    listOf(
        // M7/7D V20(추가만) — 평문 열이 없다: 비밀 문구는 bcrypt 문면, 세션 식별자와 CSRF 는
        // SHA-256 hex 다. **M15/15B V29 — 시각 둘과 실패 계수가 DEFAULT 를 받았다**
        // (`hasDefault=true`). 열린 가입이 적는 열은 `login_name`·`passphrase_hash` 둘뿐이라
        // (V29 의 열 단위 GRANT) 나머지 NOT NULL 열은 DB 가 채워야 그 INSERT 가 선다 —
        // **권한을 넓히지 않으려는 선택**이다. 다섯 열로 넓혔다면 앱이 `created_at` 을 먼
        // 미래로 지정해 보존 cutoff 를 비껴갈 수 있다.
        ColumnSpec("account", "id", "bigint", false),
        ColumnSpec("account", "login_name", "text", false),
        ColumnSpec("account", "passphrase_hash", "text", false),
        ColumnSpec("account", "created_at", "timestamp with time zone", false, true),
        ColumnSpec("account", "updated_at", "timestamp with time zone", false, true),
        ColumnSpec("account", "failed_attempts", "integer", false, true),
        ColumnSpec("account", "locked_until", "timestamp with time zone", true),
        // M17/17E — 닫힌 시각. NULL 이면 살아 있는 계정이고, 값이면 파기 창이 그 시각에서 센다.
        ColumnSpec("account", "closed_at", "timestamp with time zone", true),
        ColumnSpec("browser_session", "session_digest", "text", false),
        ColumnSpec("browser_session", "account_id", "bigint", false),
        ColumnSpec("browser_session", "csrf_digest", "text", false),
        ColumnSpec("browser_session", "created_at", "timestamp with time zone", false, true),
        ColumnSpec("browser_session", "last_used_at", "timestamp with time zone", false),
        ColumnSpec("browser_session", "idle_expires_at", "timestamp with time zone", false),
        ColumnSpec("browser_session", "absolute_expires_at", "timestamp with time zone", false),
        ColumnSpec("browser_session", "revoked_at", "timestamp with time zone", true),
        // M7/7C③ 알림함(추가만). 중복 억제 키 넷은 전부 NOT NULL(PK), `detail_code` 는
        // nullable(detail 을 싣지 않는 종류가 여섯), `created_at` 만 DEFAULT 를 갖는다
        // (보존 cutoff 축 — DB 가 찍는다). `read_at` 이 nullable 인 것이 「안읽음」이다.
        ColumnSpec("notification_inbox", "account_id", "bigint", false),
        ColumnSpec("notification_inbox", "kind", "text", false),
        ColumnSpec("notification_inbox", "notice_number", "text", false),
        ColumnSpec("notification_inbox", "notice_round", "text", false),
        // M9/paper-bid(V25) — 투찰 종류 축. **`hasDefault` 가 `false` 다**: V25 는 기존 행의
        // NOT NULL 을 채우려고 `DEFAULT 'REAL'` 로 열을 더한 뒤 backfill 끝에 그 기본값을
        // 떨어뜨린다. 남겨 두면 `bid_kind` 를 빠뜨린 INSERT 가 조용히 실투찰로 들어가고,
        // 값을 지어내는 것이 코드가 아니라 DDL 이 된다 — 이 칸이 그 회귀를 잡는 자리다.
        ColumnSpec("notification_inbox", "bid_kind", "text", false),
        ColumnSpec("notification_inbox", "detail_code", "text", true),
        ColumnSpec("notification_inbox", "occurred_at", "timestamp with time zone", false),
        ColumnSpec("notification_inbox", "created_at", "timestamp with time zone", false, true),
        ColumnSpec("notification_inbox", "updated_at", "timestamp with time zone", false),
        ColumnSpec("notification_inbox", "read_at", "timestamp with time zone", true),
        // M15/15A(V28) — 싱글턴 키가 사라지고 계정이 PK 다.
        ColumnSpec("operator_profile", "account_id", "bigint", false),
        ColumnSpec("operator_profile", "business_types", "ARRAY", false),
        ColumnSpec("operator_profile", "licenses_declared", "boolean", false),
        ColumnSpec("operator_profile", "license_names", "ARRAY", false),
        ColumnSpec("operator_profile", "region_terms", "ARRAY", false),
        ColumnSpec("operator_profile", "updated_at", "timestamp with time zone", false, true),
    )
