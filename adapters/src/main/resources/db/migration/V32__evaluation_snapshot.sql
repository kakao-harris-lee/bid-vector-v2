-- M17/17D — 그때 그 평가를 얼린다(계약 `reports/evidence/m17/17d/scope.md` D-17D-1 · D-17D-7).
--
-- 무엇을 적는가: 투찰가 평가 한 번이 **본 것**이다 — 공고 상태·자격 판정·기초금액·게시 하한율과 그
-- 판정, 그리고 자격 정책의 version. 지금 그 값은 화면의 로컬 상태에만 있어 새로고침 한 번에 사라진다
-- (`PRICE_ONLY_IN_SESSION`). 재접속 뒤 같은 화면을 세우는 입력이 이 표다.
--
-- 번호는 M17 계약이 배정했다(17D=V32, **17E 가 V33 을 쓴다** — 계약 D-17D-14). 다른 M17 레인은
-- 마이그레이션을 더하지 않는다(실측: `git diff --name-only a0b4e5005...<각 브랜치> -- db/migration/`
-- 빈 출력, 11 브랜치). `migrationOrderGate` 의 등식(`읽어낸 version 다중집합 == 1..max ∖ 은퇴{10,11}`)이
-- 결번을 위반으로 보므로 V32 가 유일한 자리다.
--
-- **추가 전용이다**(리뷰 §12.4 「추천 시점 스냅샷 ↔ 실제 투찰 ↔ 결과」의 바닥). 「그때 그 판정」이
-- 뒤에 고쳐 쓸 수 있으면 그 연결의 재료가 아니게 된다. 세 겹으로 진다: ⓐ 앱 역할에 UPDATE·DELETE·
-- TRUNCATE 가 없고 INSERT 는 **열 단위**다(아래 GRANT) ⓑ 트리거가 UPDATE 를 거부한다(V3 의
-- `reject_mutation()` 재사용) ⓒ 보존 분류에 등재돼야 `RetentionRegistrySchemaEqualityTest` 가 초록이다.
--
-- **DELETE 는 거부하지 않는다**(V31 선례). 보존 파기(1년)와 17E 탈퇴 파기가 DELETE 이고, 그 둘은
-- **소유자 연결**로 돈다(실측 R-1: `RetentionWiring.ownerDataSource` · `AccountCommandWiring`). 앱
-- 역할에는 DELETE 를 주지 않으므로 「앱이 장악돼도 적은 평가를 지울 수 없다」는 그대로 선다. DELETE 까지
-- 트리거로 거부하면 기한이 지나도 사라지지 않는 표가 되고, 그 선택은 `notification_inbox` 가 이미 기각했다.
--
-- **PII 가 없다 — 담을 칸이 없다.** 열 전수는 ⓐ 닫힌 어휘 CHECK(판정·사유·단계·출처) ⓑ 공고 키 쌍
-- ⓒ 계정 id(FK) ⓓ correlation id ⓔ 수치·면허명·정책 출처 문자열이다. 공고명·기관명·요건 원문·
-- 사업자번호는 **어느 칸도 아니다** — 응답(`BidPriceRequestResponse`)에 그 자리가 없고, 없는 칸을
-- 스냅샷이 만들면 응답보다 넓은 정보를 평가마다 복사한다.
--
-- 잠금 대기의 상한(V18·V19 가 세운 관례) — 기본 `lock_timeout` 은 0 이고 migrate 가 기동의 부수효과라
-- 그 대기는 곧 기동 정지다. 이 파일은 표를 새로 만들고 `account` 에 FK 검증 잠금만 쥔다.
SET LOCAL lock_timeout = '5s';

CREATE TABLE evaluation_snapshot (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,

    -- 소유 계정. CASCADE 를 걸지 않는다: 계정 파기는 17E 의 결정이고, 그 처분을 이 파일이 미리
    -- 정하면 「지우는 경로」가 두 자리에 산다(V20·V23·V31 과 같은 판단).
    account_id BIGINT NOT NULL REFERENCES account (id),

    -- 공고 키 쌍 — 형식만 V1 `notice` 와 같은 CHECK 로 재선언한다(정규화 규칙은 재선언하지 않는다).
    -- FK 는 없다: 공고는 보존 기한에 파기되고 이 기록은 그 뒤에도 「그때 무엇을 보았는가」로 남는다.
    notice_number TEXT NOT NULL CHECK (notice_number <> ''),
    notice_round TEXT NOT NULL CHECK (notice_round ~ '^[0-9]{3}$'),

    -- 후보 하나의 trace 축. **서버가 만든다**(실측 R-2: `UuidCorrelationIdFactory` · 요청 DTO 에 자리
    -- 없음). 그래도 UNIQUE 를 계정으로 묶는다 — 전역 UNIQUE 면 요청자가 값을 정할 수 있게 되는 날
    -- 계정 A 가 B 의 id 를 선점해 B 의 적재를 막는 통로가 된다(계약 R-2).
    correlation_id TEXT NOT NULL CHECK (correlation_id <> ''),

    -- 이 평가 **요청**의 이름 — **요청자가 만든다**(codex r3 R3). `correlation_id` 는 요청마다 새로
    -- 생기므로 「같은 요청인가」를 말하지 못한다: 응답만 유실된 요청을 다시 누르면 같은 평가가 두 번
    -- 적혔고, 서버에는 그 둘을 한 요청으로 묶을 키가 없었다(`OPEN-17D-EVALUATION-RETRY-DUPLICATE`).
    --
    -- 꼴은 **소문자 정규형 UUID 하나**다 — Kotlin `EvaluationRequestKey` 의 정규식과 같은 어휘이고,
    -- 한쪽만 고치면 적재가 거부된다(두 층이 서로를 잡는다). 대문자를 접지 않는 이유는 그 타입의
    -- KDoc 이 든다: 접으면 같은 요청이 두 이름을 갖고 아래 유일 제약이 둘을 다른 행으로 본다.
    --
    -- **NULL 을 받는다 — 「요청자가 키를 보내지 않았다」다**(운영자 결정 2026-12-05 H4). 필수로
    -- 두면 배포 순간 열려 있던 옛 번들의 첫 평가 요청이 400 을 받는다. NULL 행에는 멱등이 서지
    -- 않는다(그 요청을 다시 보내면 또 평가되고 또 적힌다) — 아래 유일 제약은 PostgreSQL 기본
    -- `NULLS DISTINCT` 라 NULL 여럿을 서로 다른 행으로 보므로 그 적재가 충돌하지 않는다.
    -- 서버가 값을 **지어내지 않는다**: 지어내면 이 열이 「어느 요청이 이 행을 만들었나」에 대해
    -- 아무 요청에도 없던 값을 답한다(추가 전용 장부에 거짓 기록).
    request_key TEXT CHECK (
        request_key ~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
    ),

    -- 평가 시각 — **앱이 넘긴다**(clock 값). `created_at` 과 다른 축이다: 적재가 평가보다 늦을 수 있고,
    -- 보존 cutoff 가 보는 것은 적재다.
    evaluated_at TIMESTAMPTZ NOT NULL,

    -- 그때의 공고 상태 — `procurement.NoticeStatus` 여섯. 공고 행이 파기된 뒤에도 남는다.
    notice_status TEXT NOT NULL CHECK (
        notice_status IN ('Open', 'Renoticed', 'Closed', 'Awarded', 'Failed', 'Cancelled')
    ),

    -- **그때 그 공고의 판 번호**(계약 D-17D-1 「공고 **판 번호**와 **상태**는 값으로 얼린다」 ·
    -- vr r1 F-7). 키의 차수(`notice_round`)와 다른 축이다 — 차수는 재공고의 번호이고 이 수는 그
    -- 행이 몇 번 고쳐졌는가다(V1 `notice.revision` · V21 `bid_draft.snapshot_revision` 과 같은 축).
    -- 평가가 공고를 읽은 **그 읽기**가 낸 수다: 둘째 조회로 집으면 그 사이의 개정이 평가가 본 판과
    -- 다른 수를 얼린다.
    notice_revision_number BIGINT NOT NULL CHECK (notice_revision_number >= 1),

    -- 그때의 전략 판과 투찰 여력. 상한은 평가가 이미 존재를 보장한 값이다.
    strategy_revision INT NOT NULL CHECK (strategy_revision >= 0),
    current_active_bids INT NOT NULL CHECK (current_active_bids >= 0),
    max_active_bids INT NOT NULL CHECK (max_active_bids >= 0),

    -- 알림 요청 축과 알림함 기록의 처분. NULL 은 **포트를 부르지 않았다**(계정 주체 없는 요청) —
    -- 「불렀는데 실패했다」(`FAILED`)와 다른 사실이고 응답이 그 둘을 다른 사유로 낸다.
    would_notify BOOLEAN NOT NULL,
    inbox_outcome TEXT CHECK (inbox_outcome IN ('Created', 'Updated', 'Failed')),

    -- =========================================================================
    -- 평가 축 — 판정에 이르렀는가, 못했다면 어느 단계에서 왜.
    -- 어휘는 Kotlin `Snapshot*` 열거와 **같아야 한다**. 어댑터의 매핑이 소진 `when` 이므로 가지가
    -- 늘면 그쪽이 컴파일되지 않고, 이 CHECK 를 함께 늘리지 않으면 쓰기가 거부된다(두 층이 서로를
    -- 잡는다 — V31 의 처방). 그 등식을 `EvaluationSnapshotVocabularyTest` 가 열거 전수를 **실제로
    -- 저장해** 잰다.
    -- =========================================================================
    -- **어휘 표기 규칙**: 열은 **스냅샷 타입이 든 열거의 `name`** 을 그대로 적는다. 도메인이
    -- sealed 타입인 축(`drop_stage`)도 열거로 옮겨 적는다 — 처음 판은 도메인 타입 이름
    -- (`NoticeLifecycle`)을 적었고, 응답이 이미 `NOTICE_LIFECYCLE` 을 싣고 있었으므로 같은 사실에
    -- **세 번째 어휘**가 생겼다(복원 쪽에 꼴 변환이 하나 더 필요했다). 예외는 하나다: **같은
    -- 열거를 이미 적는 표가 있으면 그 표를 따른다**(`ml_unavailable_reason` ← V31).
    outcome TEXT NOT NULL CHECK (outcome IN ('REACHED', 'NOT_REACHED')),
    verdict TEXT CHECK (verdict IN ('BID_NOW', 'REVIEW', 'SKIP')),
    verdict_reasons TEXT[] NOT NULL CHECK (
        verdict_reasons <@ ARRAY[
            'PRIORITY_ABOVE_BID_NOW_THRESHOLD',
            'FORCE_BID_OVERRIDE',
            'PRIORITY_IN_REVIEW_BAND',
            'ML_UNAVAILABLE',
            'CAPACITY_HOLD',
            'LOW_PRIORITY'
        ]::text[]
    ),

    drop_stage TEXT CHECK (
        drop_stage IN (
            'NOTICE_LIFECYCLE',
            'WATCH_GATE',
            'LICENSE_GATE',
            'THRESHOLD_CONFIGURATION',
            'ANALYSIS_BUDGET',
            'ML_AVAILABILITY',
            'SCORE_THRESHOLD'
        )
    ),
    drop_reason TEXT CHECK (
        drop_reason IN (
            'NOTICE_NOT_BIDDABLE',
            'WATCH_GATE_NOT_CONFIGURED',
            'WATCH_GATE_REJECTED',
            'WATCH_GATE_UNDETERMINABLE',
            'WATCH_SUBJECT_UNAVAILABLE',
            'LICENSE_INELIGIBLE',
            'ACTION_THRESHOLDS_NOT_CONFIGURED',
            'ANALYSIS_BUDGET_EXHAUSTED',
            'SIMILARITY_PROJECTION_NOT_READY',
            'BELOW_MINIMUM_MATCH_SCORE',
            'BELOW_MINIMUM_PROBABILITY_SCORE'
        )
    ),

    -- 걸린 감시 규칙 — **닫힌 어휘다**(계약 D-17D-12). 사용자가 적은 키워드·지역명이 아니라
    -- `strategy.WatchRuleId` 일곱의 이름이고, 그래서 길이 상한이 아니라 **포함 CHECK** 를 건다
    -- (길이 상한은 어휘 밖 문자열을 통과시킨다 — 더 약한 제약이다).
    failed_watch_rules TEXT[] NOT NULL CHECK (
        failed_watch_rules <@ ARRAY[
            'FOCUS_CATEGORY',
            'FOCUS_REGION',
            'EXCLUDE_REGION',
            'REQUIRED_KEYWORD',
            'EXCLUDE_KEYWORD',
            'MIN_BUDGET',
            'MAX_BUDGET'
        ]::text[]
    ),
    watch_undeterminable TEXT CHECK (
        watch_undeterminable IN ('BASE_AMOUNT_ABSENT', 'BUDGET_NOT_COMPARABLE')
    ),

    -- 점수 미달 두 사유가 싣는 (임계, 실제). **자리수를 보존한다** — 응답이 `toPlainString()` 으로
    -- 내므로 `0.10` 과 `0.1` 이 다른 문자열이 된다. 부호 제약은 두지 않는다: 그 경계는 점수 타입이
    -- 들고 이 표는 그때 그 수를 적는 자리다.
    score_threshold NUMERIC,
    score_actual NUMERIC,

    -- =========================================================================
    -- 자격 축 — **투영을 얼린다**(계약 D-17D-1). 그룹이 둘 이상일 때의 그룹↔면허 짝은 응답이
    -- 버리고(그룹 간 OR 을 합집합으로 접지 않으려고) 스냅샷도 갖지 않는다.
    -- =========================================================================
    license_verdict TEXT NOT NULL CHECK (license_verdict IN ('ELIGIBLE', 'INELIGIBLE', 'UNCERTAIN')),
    license_uncertain_reason TEXT CHECK (
        license_uncertain_reason IN (
            'REQUIREMENT_DATA_ABSENT',
            'REQUIREMENT_UNPARSABLE',
            'OPERATOR_LICENSES_NOT_DECLARED',
            'COLLECTION_FAILED',
            'PERMITTED_INDUSTRY_COMBINATION_RULE_UNDECIDED'
        )
    ),

    -- 면허명은 **열린 어휘다** — 공고 원문에서 온 이름이다. 상한을 새로 걸지 않는다: 먹이는 열
    -- (`notice_requirement_row.license_names`, V13)에 원소 상한이 없으므로, 여기만 좁히면 평가가
    -- 받아들인 행이 적재에서만 거부되고 그 평가는 「저장되지 않았다」로 조용히 내려앉는다.
    -- NULL 과 빈 배열이 다른 뜻이다: NULL 은 요건 표가 없었다, 빈 배열은 요건이 0 개였다.
    license_required_licenses TEXT[],
    license_requirement_source_fields TEXT[] NOT NULL CHECK (
        license_requirement_source_fields <@ ARRAY['LcnsLmtNm', 'PermsnIndstrytyList']::text[]
    ),

    -- 그룹 라벨 — `RequirementGroupId` 를 코덱이 `G<번호>` · `UNGROUPED` 로 적는다(V21 이 출처
    -- 어휘에 코덱을 쓴 것과 같은 자리). `G` 접두가 둘을 가르므로 역함수가 모호해지지 않는다.
    --
    -- **어휘 CHECK 를 걸지 않는다**(계약 D-17D-18 — D-17D-12 의 마지막 문장을 정정했다). 그룹 번호는 `LmtGrpNo` 이고 그
    -- 타입은 **임의 문자열**이다(형식 `require` 가 없다 — 공고 원문에서 온 값이다). 꼴을 숫자로
    -- 좁히면 평가가 받아들인 행이 적재에서만 거부되고, 그 평가는 「저장되지 않았다」로 조용히
    -- 내려앉는다(R-3 의 사유 칸이 그 사실을 싣기는 한다). 역함수의 전역성은 `EvaluationSnapshotCodecTest` 가 잰다.
    license_groups_satisfied TEXT[] NOT NULL,
    license_groups_missing TEXT[] NOT NULL,
    license_missing_licenses TEXT[] NOT NULL,
    license_unparsable_row_count INT NOT NULL CHECK (license_unparsable_row_count >= 0),
    license_validity TEXT NOT NULL CHECK (license_validity IN ('NotVerified')),

    -- 정책 version — 출처 문면과 시행일. 시행일 NULL 은 `EffectiveFrom.Initial`(정책의 최초 판,
    -- 시행일이라는 값 자체가 없다)이고, 그 둘을 한 문자열로 합치지 않는다.
    license_policy_source TEXT NOT NULL CHECK (license_policy_source <> ''),
    license_policy_effective_from DATE,

    -- =========================================================================
    -- 기초금액 — 값과 **해석 갈래**가 짝이다. 어휘·짝 CHECK 는 V21 `bid_draft` 의 스냅샷 칸을 그대로
    -- 따른다(같은 값의 다른 표기를 만들지 않는다).
    -- =========================================================================
    base_amount_won NUMERIC(20, 0)
        CHECK (base_amount_won IS NULL OR base_amount_won BETWEEN 0 AND 9223372036854775807),
    base_amount_currency TEXT CHECK (base_amount_currency <> ''),
    base_amount_vat TEXT CHECK (base_amount_vat <> ''),
    base_amount_provenance TEXT CHECK (
        base_amount_provenance IN (
            'PUBLISHED',
            'DERIVED_FROM_OPENING',
            'FILLED_FROM_BUDGET_KEY',
            'COPIED_FROM_BASE_AMOUNT',
            'OPERATOR_DECLARED',
            'UNDECLARED'
        )
    ),
    base_amount_provenance_detail TEXT CHECK (base_amount_provenance_detail <> ''),
    base_amount_resolution TEXT CHECK (
        base_amount_resolution IN ('DIRECT', 'FALLBACK_FROM_BUDGET', 'DERIVED_FROM_OPENING')
    ),

    -- =========================================================================
    -- 게시 하한율 — 원값과 **DEC-10 게이트 판정**이 짝이다. 판정을 얼리는 이유: 밴드 정책이 개정되면
    -- 같은 값이 다른 판정을 받고, 그러면 복원이 그때의 화면과 달라진다.
    -- =========================================================================
    floor_rate_fraction NUMERIC,
    floor_rate_origin_kind TEXT CHECK (floor_rate_origin_kind IN ('NOTICE_VALUE', 'STATUTORY_TABLE')),
    floor_rate_origin_detail TEXT CHECK (floor_rate_origin_detail <> ''),
    floor_rate_grounds TEXT NOT NULL CHECK (
        floor_rate_grounds IN ('USABLE', 'ABSENT', 'IMPLAUSIBLE', 'ORIGIN_NOT_PUBLISHED')
    ),
    -- 그 판정을 낸 **정책의 version**(codex r1 H4) — 면허 짝(`license_policy_*`)과 같은 꼴이고
    -- 같은 사유다: 얼린 것은 **결과**이고, 그 결과를 낸 규칙이 어느 판이었는지는 결과로부터
    -- 복원되지 않는다. 밴드 표에 항목이 하나뿐인 오늘도 적는다 — 항목이 늘어난 **뒤에** 적기
    -- 시작하면 그 이전 행들은 영영 식별할 수 없다(면허 짝을 그렇게 둔 까닭과 같다).
    floor_policy_source TEXT NOT NULL CHECK (floor_policy_source <> ''),
    floor_policy_effective_from DATE,

    -- 판정 사다리 정책의 version(codex r1 H4) — 판정 자체(`verdict`·`verdict_reasons`)는 얼렸지만
    -- 그 사다리의 임계가 어느 판이었는지는 행에 없었다. 같은 사실을 **알림 payload 는 이미**
    -- 싣는다(`NotificationRequestedPayload.ladderPolicyVersion`, D-6F10-19 재현 등식) — 평가
    -- 이력의 유일한 영속 흔적인 이 표가 그것을 빼면 재현 등식의 입력이 반쪽이 된다.
    ladder_policy_source TEXT NOT NULL CHECK (ladder_policy_source <> ''),
    ladder_policy_effective_from DATE,

    -- ML 단계. 점수는 응답에 칸이 없어 여기에도 없다(없는 칸을 만들면 「없음」이 「0」으로 읽힌다).
    ml_state TEXT NOT NULL CHECK (
        ml_state IN ('ANALYZED', 'UNAVAILABLE', 'SIMILARITY_PROJECTION_NOT_READY', 'NOT_REACHED')
    ),
    -- **V31 `ml_shadow_prediction.reason` 와 같은 표기다.** 이 열의 어휘 규칙은 「도메인 열거의
    -- 이름 그대로」이고(위 `notice_status`·`drop_stage`·`inbox_outcome` 가 그렇다), 그 예외가
    -- 여기다 — 같은 열거를 이미 적는 표가 있으면 **그 표를 따른다**. 두 표가 같은 값을 다르게
    -- 적으면 운영자가 두 어휘를 들고 조인해야 한다.
    ml_unavailable_reason TEXT CHECK (
        ml_unavailable_reason IN (
            'SCORE_NOT_PROVIDED',
            'DEADLINE_EXCEEDED',
            'CIRCUIT_OPEN',
            'RETRY_BUDGET_EXHAUSTED',
            'TRANSPORT_FAILED',
            'MODEL_NOT_READY',
            'RELEASE_MISMATCH',
            'CONTRACT_VIOLATION',
            'UNSUPPORTED_SCHEMA',
            'UNSUPPORTED_RELEASE',
            'INVALID_REQUEST'
        )
    ),

    -- 최초 적재. **DB 가 찍는다** — 앱 역할은 이 열을 INSERT 에 지정할 수 없다(아래 GRANT 는 열
    -- 단위다). 적재 시각을 먼 미래로 지정해 보존 cutoff 를 영영 지나지 않게 만드는 길을 권한 층에서
    -- 막는다(V23·V31 과 같은 사유).
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    -- R-2 — 같은 계정의 같은 평가는 한 행이다. **계정으로 묶는다**(위 `correlation_id` 머리말).
    CONSTRAINT evaluation_snapshot_correlation_unique UNIQUE (account_id, correlation_id),

    -- R3 (codex r3) — **같은 요청은 한 행이다.** 멱등의 바닥이 여기다: 응답을 잃은 요청을 다시
    -- 보내도 두 행이 되지 않고, 동시에 온 둘 가운데 하나만 적힌다(`ON CONFLICT DO NOTHING` 이 그
    -- 사실을 영향 행 0 으로 낸다).
    --
    -- **범위는 `account_id` 다** — 이 표의 소유 축이고(`account_id` 는 NOT NULL FK, 복원 index 의
    -- 선두, 보존·탈퇴 파기의 축) 전역 UNIQUE 면 요청자가 값을 정하는 이 열에서 계정 A 가 B 의 키를
    -- **선점해 B 의 적재를 막는** 통로가 된다(위 `correlation_id` 머리말과 같은 판단, 계약 R-2).
    -- 건·공고로 묶지 않는 이유: 이 키는 요청의 이름이고 건·공고는 그 요청의 **인자**다 — 같은 키로
    -- 다른 공고를 요청하면 그것은 같은 논리 요청의 재시도가 아니라 **다른 요청**이고, 그 둘이 한 행을
    -- 다투게 하면 뒤의 요청이 조용히 앞의 결과를 받는다(인자가 다른데 같은 답을 내는 길).
    CONSTRAINT evaluation_snapshot_request_key_unique UNIQUE (account_id, request_key),

    -- 짝 ① 판정과 탈락은 **배타적이다** — 「이르렀는데 탈락 단계가 있다」가 불가능해진다.
    CONSTRAINT evaluation_snapshot_outcome_pair CHECK (
        (outcome = 'REACHED') = (verdict IS NOT NULL)
    ),
    -- 등식을 **칸마다** 세운다(codex r1 H10). `AND` 를 등식의 한쪽에 두면 둘 가운데 **하나만**
    -- 있는 행이 `REACHED` 로 지나간다: `(참) = (참 AND 거짓)` 이 거짓이 아니라, 왼쪽이 거짓인
    -- `REACHED` 행에서 오른쪽도 거짓이 되어 **모순된 행이 받아들여진다**(단계만·사유만 남은 행).
    -- 그 행은 복원 응답에서 「이르렀는데 탈락 단계가 있다」로 나온다.
    CONSTRAINT evaluation_snapshot_drop_pair CHECK (
        (outcome = 'NOT_REACHED') = (drop_stage IS NOT NULL)
        AND (outcome = 'NOT_REACHED') = (drop_reason IS NOT NULL)
    ),

    -- 짝 ② 이르른 평가에는 탈락 상세가 **전부** 없다. ① 이 단계·사유를 묶고 ② 가 나머지를 닫는다.
    CONSTRAINT evaluation_snapshot_reached_has_no_drop_detail CHECK (
        outcome = 'NOT_REACHED'
        OR (
            watch_undeterminable IS NULL
            AND score_threshold IS NULL
            AND score_actual IS NULL
            AND failed_watch_rules = '{}'::text[]
        )
    ),

    -- 짝 ③ 이르지 못한 평가에는 판정 사유가 없다 — 응답이 그 칸을 비우므로 저장도 비어야 한다.
    CONSTRAINT evaluation_snapshot_not_reached_has_no_verdict_reason CHECK (
        outcome = 'REACHED' OR verdict_reasons = '{}'::text[]
    ),

    -- 짝 ④ 사유 상세는 그 사유에만 — 「감시 거부가 아닌데 걸린 규칙이 있다」를 막는다.
    CONSTRAINT evaluation_snapshot_watch_rules_pair CHECK (
        failed_watch_rules = '{}'::text[]
        OR (drop_reason IS NOT NULL AND drop_reason = 'WATCH_GATE_REJECTED')
    ),
    CONSTRAINT evaluation_snapshot_watch_undeterminable_pair CHECK (
        watch_undeterminable IS NULL
        OR (drop_reason IS NOT NULL AND drop_reason = 'WATCH_GATE_UNDETERMINABLE')
    ),
    CONSTRAINT evaluation_snapshot_score_pair CHECK (
        (score_threshold IS NULL) = (score_actual IS NULL)
    ),
    CONSTRAINT evaluation_snapshot_score_reason_pair CHECK (
        score_threshold IS NULL
        OR (
            drop_reason IS NOT NULL
            AND drop_reason IN ('BELOW_MINIMUM_MATCH_SCORE', 'BELOW_MINIMUM_PROBABILITY_SCORE')
        )
    ),

    -- 짝 ⑤ 자격 — 미결 사유는 `UNCERTAIN` 에만, 그리고 `UNCERTAIN` 이면 반드시 있다.
    CONSTRAINT evaluation_snapshot_license_uncertain_pair CHECK (
        (license_verdict = 'UNCERTAIN') = (license_uncertain_reason IS NOT NULL)
    ),

    -- 짝 ⑥ 기초금액 네 성분 — V1 `notice` · V21 `bid_draft` 와 같은 축.
    CONSTRAINT evaluation_snapshot_base_currency_pair
        CHECK ((base_amount_won IS NULL) = (base_amount_currency IS NULL)),
    CONSTRAINT evaluation_snapshot_base_vat_pair
        CHECK ((base_amount_won IS NULL) = (base_amount_vat IS NULL)),
    CONSTRAINT evaluation_snapshot_base_provenance_pair
        CHECK ((base_amount_won IS NULL) = (base_amount_provenance IS NULL)),
    CONSTRAINT evaluation_snapshot_base_resolution_pair
        CHECK ((base_amount_won IS NULL) = (base_amount_resolution IS NULL)),
    -- CASE 로 적는다 — `IN` 이 NULL 을 내면 CHECK 는 통과로 읽는다(V21 의 실측 교훈).
    CONSTRAINT evaluation_snapshot_base_provenance_detail_pair CHECK (
        CASE
            WHEN base_amount_provenance IS NULL
                THEN base_amount_provenance_detail IS NULL
            WHEN base_amount_provenance IN ('PUBLISHED', 'FILLED_FROM_BUDGET_KEY')
                THEN base_amount_provenance_detail IS NOT NULL
            ELSE base_amount_provenance_detail IS NULL
        END
    ),

    -- 짝 ⑦ 하한율 값과 출처 — V21 과 같은 축.
    CONSTRAINT evaluation_snapshot_floor_pair
        CHECK ((floor_rate_fraction IS NULL) = (floor_rate_origin_kind IS NULL)),
    CONSTRAINT evaluation_snapshot_floor_detail_pair
        CHECK ((floor_rate_origin_kind IS NULL) = (floor_rate_origin_detail IS NULL)),
    -- 근거로 설 수 있다면 값이 있어야 한다 — 「통과했는데 값이 없다」는 상태가 없다.
    CONSTRAINT evaluation_snapshot_floor_grounds_pair CHECK (
        floor_rate_grounds <> 'USABLE' OR floor_rate_fraction IS NOT NULL
    ),
    -- 부재 판정에는 값이 없다 — 「없다고 판정했는데 값이 실려 있다」를 막는다.
    CONSTRAINT evaluation_snapshot_floor_absent_pair CHECK (
        floor_rate_grounds <> 'ABSENT' OR floor_rate_fraction IS NULL
    ),

    -- 짝 ⑧ ML 미가용 사유는 `UNAVAILABLE` 에만, 그리고 그때는 반드시 있다.
    CONSTRAINT evaluation_snapshot_ml_reason_pair CHECK (
        (ml_state = 'UNAVAILABLE') = (ml_unavailable_reason IS NOT NULL)
    ),

    -- 짝 ⑨ **열린 어휘 배열의 원소**(계약 D-17D-12 의 「V13 과 같은 꼴」 · vr r1 F-6). 낱말을 닫을
    -- 수 없는 배열에도 「원소가 NULL 이거나 비어 있지 않다」는 닫는다 — NULL 원소는 복원 GET 을
    -- 500 으로 만들고(읽기의 `requireNotNull`) 빈 문자열은 화면에 이름 없는 면허로 나간다. 닫힌
    -- 어휘 배열 셋은 `<@ ARRAY[…]` 가 같은 둘을 이미 거부한다(실측: 담김 술어는 NULL 원소와 어휘
    -- 밖 `''` 를 둘 다 false 로 낸다).
    --
    -- **길이는 재지 않는다** — V13 의 `cardinality(…) > 0` 짝은 여기 꼴이 아니다: 빈 배열은
    -- 「요건이 0 개였다」라는 참인 관측이고 NULL(요건 표가 없었다)과 뜻이 다르다.
    --
    -- **NULL 원소를 거부하는 술어를 함께 둔다 — 닫는 것은 3치 논리이고 순서가 아니다**(cr r2 L-8).
    -- NULL 원소가 있으면 `'' <> ALL (…)` 은 **NULL** 을 내고 CHECK 는 NULL 을 통과로 읽는다
    -- (기초금액 짝이 `CASE` 로 적은 것과 같은 함정). `array_position(…, NULL) IS NULL` 이 그때
    -- **확정 false** 를 내고 `FALSE AND NULL = FALSE` 이므로 접속 전체가 확정 false 다 — SQL 은
    -- `AND` 의 평가 순서를 보장하지 않으므로 이 닫힘은 **어느 쪽을 먼저 적든** 성립한다.
    --
    -- **공백만으로 된 원소는 닫히지 않는다**: 원소마다 `btrim` 을 걸려면 부질의가 필요하고 CHECK 는
    -- 부질의를 금한다. 그 자리는 소유자 연결(머리말 경계 ⓑ)만 닿고 앱 경로는 도메인 불변식이 막는다.
    CONSTRAINT evaluation_snapshot_required_licenses_elements CHECK (
        license_required_licenses IS NULL
        OR (
            array_position(license_required_licenses, NULL) IS NULL
            AND '' <> ALL (license_required_licenses)
        )
    ),
    CONSTRAINT evaluation_snapshot_missing_licenses_elements CHECK (
        array_position(license_missing_licenses, NULL) IS NULL
        AND '' <> ALL (license_missing_licenses)
    ),
    CONSTRAINT evaluation_snapshot_groups_satisfied_elements CHECK (
        array_position(license_groups_satisfied, NULL) IS NULL
        AND '' <> ALL (license_groups_satisfied)
    ),
    CONSTRAINT evaluation_snapshot_groups_missing_elements CHECK (
        array_position(license_groups_missing, NULL) IS NULL
        AND '' <> ALL (license_groups_missing)
    )
);

-- 추가 전용의 트리거 층(V3 가 만든 함수 재사용) — 위 머리말의 ⓑ. UPDATE 만 거부한다(DELETE 를
-- 거부하면 보존 파기와 17E 탈퇴 파기가 이 표에서 영영 서지 않는다).
CREATE TRIGGER evaluation_snapshot_no_update
    BEFORE UPDATE ON evaluation_snapshot
    FOR EACH ROW EXECUTE FUNCTION reject_mutation();

-- 복원 질의의 축 — 「내 계정이 이 공고에 대해 마지막으로 얼린 평가」(계약 R-4). 선두가
-- `account_id` 다(15A 관례) — 계정 축 없이 공고로만 찾는 질의가 이 index 를 타지 않는다.
--
-- **17E 탈퇴 파기도 이 index 를 탄다**(cr r1 L-2). btree 는 **선두 열만의 술어**로도 탐색한다 —
-- `WHERE account_id = ?` 는 여기서 멈추는 범위 탐색이다. 그래서 `(account_id)` 단독 index 를
-- 따로 두지 않는다: 같은 탐색을 두 번 적고 쓰기마다 둘을 갱신한다.
CREATE INDEX evaluation_snapshot_latest_idx
    ON evaluation_snapshot (account_id, notice_number, notice_round, evaluated_at DESC);

-- 보존 cutoff 지원(V19 가 파기 대상 표마다 둔 것과 같은 축) — `purgeSqlFor` 가
-- `… WHERE created_at < ? ORDER BY created_at LIMIT ?` 로 돈다.
CREATE INDEX evaluation_snapshot_retention_cutoff_idx ON evaluation_snapshot (created_at);

-- =============================================================================
-- GRANT — **INSERT 는 열 단위**다(V23·V31 의 사유 그대로): 표 단위로 주면 `created_at` 을 먼 미래로
-- 지정할 수 있고 그 행은 보존 cutoff 를 영영 지나지 않는다. `id` 도 빠진다(IDENTITY 가 찍는다).
--
-- UPDATE·DELETE·TRUNCATE 는 주지 않는다 — 추가 전용이고 파기는 소유자 연결의 일이다(실측 R-1).
-- SELECT 는 준다 — 복원 질의가 앱 역할로 읽는다.
-- =============================================================================
-- 기본값이 이미 막지만 **등재한다**(V3·V21·V31 관례). 그 줄이 적어 두는 사실 둘: PostgreSQL 은
-- 소유자·superuser 가 아니면 TRUNCATE 를 기본으로 주지 않는다 · 그래도 **소유자는 TRUNCATE 로
-- 추가 전용을 우회할 수 있다**(트리거는 행 단위 UPDATE 만 본다). 강제력은
-- `CleanMigrationPrivilegeTest` 의 `truncate=false` 가 잰다.
REVOKE TRUNCATE ON evaluation_snapshot FROM PUBLIC;

GRANT SELECT ON evaluation_snapshot TO bidvector_app;
GRANT INSERT (
    account_id,
    notice_number,
    notice_round,
    correlation_id,
    request_key,
    evaluated_at,
    notice_status,
    notice_revision_number,
    strategy_revision,
    current_active_bids,
    max_active_bids,
    would_notify,
    inbox_outcome,
    outcome,
    verdict,
    verdict_reasons,
    drop_stage,
    drop_reason,
    failed_watch_rules,
    watch_undeterminable,
    score_threshold,
    score_actual,
    license_verdict,
    license_uncertain_reason,
    license_required_licenses,
    license_requirement_source_fields,
    license_groups_satisfied,
    license_groups_missing,
    license_missing_licenses,
    license_unparsable_row_count,
    license_validity,
    license_policy_source,
    license_policy_effective_from,
    base_amount_won,
    base_amount_currency,
    base_amount_vat,
    base_amount_provenance,
    base_amount_provenance_detail,
    base_amount_resolution,
    floor_rate_fraction,
    floor_rate_origin_kind,
    floor_rate_origin_detail,
    floor_rate_grounds,
    floor_policy_source,
    floor_policy_effective_from,
    ladder_policy_source,
    ladder_policy_effective_from,
    ml_state,
    ml_unavailable_reason
) ON evaluation_snapshot TO bidvector_app;
