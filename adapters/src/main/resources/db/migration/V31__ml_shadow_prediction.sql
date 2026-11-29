-- M16/16C — 가격 경로 shadow 기록(계약 `reports/evidence/m16/16c/scope.md` D-16C-4, 2026-11-29).
--
-- 무엇을 적는가: 평가 **커밋** run 에서 가격 경로(경쟁 표본 조회 → 예측 호출)만 따로 불러 **그
-- 답**을 적는다. 판정·알림·화면은 이 표를 읽지 않는다 — 읽는 것은 16B·16F 의 읽기 전용 질의뿐이고,
-- 「낙찰 확률」을 화면에 쓰지 않는다는 D-ML-4 는 그대로다. 뒤에 그 공고가 개찰되면(16A 가 받는다)
-- 이 행의 예측과 실제를 맞대는 **앞방향 검증**이 선다 — 백테스트와 독립인 둘째 증거.
--
-- 번호는 M16 계약이 배정했다(16C=V31). 16A·16A1 레인은 마이그레이션을 더하지 않는다(실측:
-- `git diff --name-only origin/main...<그 브랜치> -- db/migration/` 빈 출력). `migrationOrderGate` 의
-- 등식(`읽어낸 version 다중집합 == 1..max ∖ 은퇴{10,11}`)이 결번을 위반으로 보므로 V31 이 유일한 자리다.
--
-- **추가 전용이다.** UPDATE·DELETE 권한을 주지 않고(아래 GRANT) 트리거가 그 시도 자체를 거부한다
-- (V3 가 만든 `reject_mutation()` 을 재사용한다 — 기존 표·기존 파일은 건드리지 않는다). 예측은
-- 「그때 그 답」이므로 고쳐 쓸 값이 아니고, 고쳐 쓸 수 있으면 앞방향 검증의 재료가 아니게 된다.
--
-- **PII 가 없다 — 담을 칸이 없다.** 이 표의 열 전수는 ⓐ 닫힌 어휘 CHECK(결말·사유·구간 출처·
-- release 종류) ⓑ 공고 키 쌍 ⓒ 계정 id(FK) ⓓ run·trace 식별자 ⓔ 수치뿐이다. 업체명·담당자 같은
-- 축이 들어올 열이 애초에 없다(`notification_inbox` 머리말과 같은 성질).
--
-- **계정이 칸인 이유**(계약 갱신 ①): 가격 경로는 계정과 무관하다 — 요청 조립에 `AccountId` 가 들어가는
-- 자리가 없다. 그래서 계정 K 개가 같은 공고를 평가하면 같은 요청이 K 번 나가고 행도 K 개다. 그 중복을
-- 지우는 술어를 새로 만들지 않고(읽는 쪽이 공고로 접는다) **왜 중복인지를 칸이 설명한다**.
--
-- 잠금 대기의 상한(V18·V19 가 세운 관례, V23~V27·V30 과 같은 사유) — 기본 `lock_timeout` 은 0 이고
-- migrate 가 기동의 부수효과라 그 대기는 곧 **기동 정지**다. 이 파일은 표를 새로 만들고 `account` 에
-- FK 검증 잠금만 쥐므로 창이 짧지만, 상한이 있으면 「정지」가 아니라 「실패」가 된다.
SET LOCAL lock_timeout = '5s';

CREATE TABLE ml_shadow_prediction (
    -- run 축 — shadow 래퍼 인스턴스 하나가 기동 시점에 정하는 값이다. 평가 커밋은 일회 러너라
    -- 인스턴스 수명 == run 수명이고, 16F 가 행을 묶는 축이 이것이다. `correlation_id`(후보 하나의
    -- trace 축)와 **다른 축**이다 — 그쪽은 run 안에서 후보마다 새로 만들어진다.
    run_id TEXT NOT NULL CHECK (run_id <> ''),

    -- R-2 — 소유 계정. CASCADE 를 걸지 않는다: 계정을 지우는 경로가 아직 없고, 생기면 이 표의
    -- 처분은 그 경로의 결정이다(V20·V23 과 같은 판단).
    account_id BIGINT NOT NULL REFERENCES account (id),

    -- 공고 키 쌍 — 형식만 V1 `notice` 와 같은 CHECK 로 재선언한다(정규화 규칙은 재선언하지 않는다,
    -- V1 의 관례). FK 는 없다: 공고는 보존 기한에 파기되고(90일/1년) 이 기록은 그 뒤에도 「그때 무엇을
    -- 예측했는가」로 남아야 한다 — FK 를 걸면 공고 파기가 이 표 때문에 멈추거나 이 행이 함께 사라진다.
    notice_number TEXT NOT NULL CHECK (notice_number <> ''),
    notice_round TEXT NOT NULL CHECK (notice_round ~ '^[0-9]{3}$'),

    -- 후보 하나의 trace 축(M4 완료 조건 「수집→판정→ML→알림 요청까지 유지」).
    correlation_id TEXT NOT NULL CHECK (correlation_id <> ''),

    -- 결말 다섯 — Kotlin `PricePathOutcome` 의 가지와 **같아야 한다**. 어댑터의 매핑이 소진 `when`
    -- 이므로 가지가 늘면 그쪽이 컴파일되지 않고, 이 CHECK 를 함께 늘리지 않으면 쓰기가 거부된다
    -- (두 층이 서로를 잡는다). 그 등식을 재는 것은 `JdbcMlShadowRecordStoreTest` 다 — 사유 열넷과
    -- 결말 다섯을 **전부 저장해** DB 의 CHECK 어휘와 매퍼가 낸 값 집합을 견준다(r1 cr A-M5 정정:
    -- 앞 판은 없는 test 이름을 들었다).
    outcome TEXT NOT NULL CHECK (
        outcome IN (
            'PREDICTED',
            'UNMEASURABLE',
            'UNAVAILABLE',
            'SAMPLES_UNAVAILABLE',
            'BASE_AMOUNT_ABSENT'
        )
    ),

    -- 사유 — 두 어휘가 한 열에 산다. 어느 어휘가 적용되는지는 `outcome` 이 정하고 아래 짝 CHECK 가
    -- 그것을 강제한다. `MlUnavailableReason` 열하나(미가용·표본 공급 불가) + `UnmeasurableReason` 셋.
    reason TEXT CHECK (
        reason IN (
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
            'INVALID_REQUEST',
            'INSUFFICIENT_SAMPLES',
            'UNTRAINED_SEGMENT',
            'FEATURE_ABSENT'
        )
    ),

    -- 요청에 실린 표본의 계수. **NULL 과 0 이 다른 뜻이다**: NULL 은 「조회를 하지 않았다」(기초금액
    -- 부재 · 표본 공급 실패 · 정책 해소 실패)이고 0 은 「조회했고 0 건이었다」다. 공사 공고는 업종
    -- 코드가 비어 조회 축이 서지 않으므로 0 으로 접히고(D-4B7-3), 그 수 자체가 이 slice 의 산출이다.
    sample_count INT CHECK (sample_count IS NULL OR sample_count >= 0),
    excluded_total INT CHECK (excluded_total IS NULL OR excluded_total >= 0),

    -- **그 율이 걸린 기초금액**(M16/16C r1 cr B-M1). 표는 공고가 파기된 뒤에도 남게 지었으므로
    -- (공고 FK 를 일부러 뺐다) 금액 축을 나중에 더하면 **지난 행은 영영 빈다** — 그래서 지금 둔다.
    -- 율만 적으면 16F 가 「율 대 율」 말고 금액·구간별 오차를 볼 수 없다.
    -- 이름·자료형은 V1 `notice` 의 기초금액 세 칸 관례를 그대로 따른다(같은 값의 다른 표기를 만들지
    -- 않는다). 값은 이미 손에 있다 — 예측에 쓴 그 금액이고 새 조회가 없다.
    -- **하한을 미러한다**(r2 cr B2-L1) — `uncertainty_sample_size` 와 같은 처분이다. 그 값도 타입을
    -- 지나서 오지만(`Uncertainty.init`) 하한을 뒀고, 여기만 빼면 같은 파일 안에서 같은 물음에 다른
    -- 답이 둘 남는다. 상류는 `BaseAmount.init` 의 `requireNonNegative` 다.
    base_amount_won NUMERIC(20, 0) CHECK (base_amount_won IS NULL OR base_amount_won >= 0),
    base_amount_currency TEXT CHECK (base_amount_currency IN ('KRW')),
    base_amount_vat TEXT CHECK (base_amount_vat IN ('INCLUSIVE', 'EXCLUSIVE', 'UNKNOWN')),

    -- 예측된 값 — `outcome = 'PREDICTED'` 일 때만 있고 그 짝은 아래 CHECK 둘이 강제한다.
    -- 율 셋은 `BidRateCandidates`(보수·기준·공격) 순서 의미를 그대로 둔다. 자리수는 `Rate` 의
    -- fraction 표기를 담을 만큼이고, 그 타입의 불변식(≤ 1)은 **여기서 재선언하지 않는다** —
    -- 그 경계는 값 타입이 들고 이 표는 「그때 그 답」을 적는 자리다(예측이 1 을 넘으면 그것도 사실이다).
    rate_conservative NUMERIC(12, 8),
    rate_base NUMERIC(12, 8),
    rate_aggressive NUMERIC(12, 8),

    -- 가격 적합도 — **확률이 아니다**(ML-03, D-M2-8). 부호 제약을 두지 않는다: 계약
    -- (`prediction.proto` 의 `PriceFitness`)이 산식을 규정하지 않으므로 음수도 정직한 답이다.
    fitness NUMERIC(20, 8),

    -- 불확실성 넷. `sample_size` 하한 1 은 `Uncertainty.init` 과 **같은 하한**이다(그 미만이면
    -- 애초에 `Success` 가 아니라 `Unmeasurable` 이어야 한다는 계약 불변식).
    uncertainty_sample_size INT CHECK (uncertainty_sample_size IS NULL OR uncertainty_sample_size >= 1),
    uncertainty_dispersion NUMERIC(20, 8),
    uncertainty_estimate_margin NUMERIC(20, 8),
    uncertainty_interval_source TEXT CHECK (
        uncertainty_interval_source IN (
            'CROSS_VALIDATION_RESIDUAL',
            'TIME_HOLDOUT_RESIDUAL',
            'POSTERIOR_PREDICTIVE'
        )
    ),

    -- 모델 release 다섯 + 종류 — 「어느 release 가 이 예측을 냈는가」. 16F 가 채점 단위를 release 로
    -- 가를 때 읽는 축이고, 이것이 없으면 두 release 의 답이 한 표에 섞여 구별되지 않는다.
    release_id TEXT CHECK (release_id <> ''),
    release_artifact_checksum TEXT CHECK (release_artifact_checksum <> ''),
    release_feature_schema_version TEXT CHECK (release_feature_schema_version <> ''),
    release_code_version TEXT CHECK (release_code_version <> ''),
    -- `datasetId` 는 `kind = 'DERIVED'`(아티팩트 없는 release — 분포 엔진)에서 공백이 허용된다
    -- (`ModelReleaseRef.init` 과 같은 규율). 그래서 `<> ''` 를 걸지 않는다.
    release_dataset_id TEXT,
    release_kind TEXT CHECK (release_kind IN ('ARTIFACT', 'DERIVED')),

    -- shadow 호출 하나의 소요(ⓕ) — run 끝 줄의 합과 같은 축이다. 음수는 시계가 뒤로 간 것이므로 거부한다.
    elapsed_millis BIGINT NOT NULL CHECK (elapsed_millis >= 0),

    -- 최초 적재. **DB 가 찍는다**(보존 정책 A-2 의 적재 시각 축) — 앱 역할은 이 열을 INSERT 에
    -- 지정할 수 없다(아래 GRANT 는 열 단위다). 적재 시각을 먼 미래로 지정해 보존 cutoff 를 영영
    -- 지나지 않게 만드는 길을 권한 층에서 막는다(V23 가 같은 사유로 열 단위 INSERT 를 쓴다).
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    -- 같은 run · 같은 계정 · 같은 공고는 한 행이다 — 그 중복이 표 층에서 불가능해진다(멱등).
    -- 계정이 키에 든 것은 위 「계정이 칸인 이유」와 같다.
    PRIMARY KEY (run_id, account_id, notice_number, notice_round),

    -- 짝 ① 예측된 값은 `PREDICTED` 에만, 그리고 `PREDICTED` 면 **반드시** 있다.
    -- 양변이 `IS NOT NULL` 비교라 세 값 논리가 끼지 않는다(V23 가 실측으로 겪은 그 함정 —
    -- `IN` 술어를 쓰면 NULL 인 CHECK 가 「만족」으로 읽힌다).
    CHECK (
        (outcome = 'PREDICTED') = (
            release_id IS NOT NULL
            AND release_kind IS NOT NULL
            AND rate_conservative IS NOT NULL
            AND rate_base IS NOT NULL
            AND rate_aggressive IS NOT NULL
            AND fitness IS NOT NULL
            AND uncertainty_sample_size IS NOT NULL
            AND uncertainty_dispersion IS NOT NULL
            AND uncertainty_estimate_margin IS NOT NULL
            AND uncertainty_interval_source IS NOT NULL
            AND sample_count IS NOT NULL
            AND excluded_total IS NOT NULL
            AND base_amount_won IS NOT NULL
            AND base_amount_currency IS NOT NULL
            AND base_amount_vat IS NOT NULL
        )
    ),

    -- 짝 ② `PREDICTED` 가 아니면 값 칸은 **전부** NULL 이다 — 「미가용인데 율이 있다」가 불가능해진다.
    -- 짝 ① 과 겹쳐 보이지만 아니다: ① 은 열거한 칸의 **존재**를 묶고, ② 는 나머지 칸까지 **부재**를
    -- 묶는다(release 넷처럼 ① 이 대표로만 든 칸이 여기서 닫힌다).
    CHECK (
        outcome = 'PREDICTED'
        OR (
            rate_conservative IS NULL
            AND rate_base IS NULL
            AND rate_aggressive IS NULL
            AND fitness IS NULL
            AND uncertainty_sample_size IS NULL
            AND uncertainty_dispersion IS NULL
            AND uncertainty_estimate_margin IS NULL
            AND uncertainty_interval_source IS NULL
            AND release_id IS NULL
            AND release_artifact_checksum IS NULL
            AND release_feature_schema_version IS NULL
            AND release_code_version IS NULL
            AND release_dataset_id IS NULL
            AND release_kind IS NULL
            AND base_amount_won IS NULL
            AND base_amount_currency IS NULL
            AND base_amount_vat IS NULL
        )
    ),

    -- 짝 ③ 결말 ↔ 사유 어휘. 다섯 갈래가 결말 전수를 **덮는다**. 각 갈래에 `IS NOT NULL` 이
    -- 있어야 한다(V23 의 실측 교훈) — 없으면 `reason IN (…)` 이 NULL 이 되어 그 갈래가
    -- `TRUE AND NULL` = NULL 이고, PostgreSQL 은 NULL 인 CHECK 를 만족으로 본다.
    CHECK (
        (
            outcome = 'UNMEASURABLE'
            AND reason IS NOT NULL
            AND reason IN ('INSUFFICIENT_SAMPLES', 'UNTRAINED_SEGMENT', 'FEATURE_ABSENT')
        )
        OR (
            outcome IN ('UNAVAILABLE', 'SAMPLES_UNAVAILABLE')
            AND reason IS NOT NULL
            AND reason NOT IN ('INSUFFICIENT_SAMPLES', 'UNTRAINED_SEGMENT', 'FEATURE_ABSENT')
        )
        OR (outcome IN ('PREDICTED', 'BASE_AMOUNT_ABSENT') AND reason IS NULL)
    ),

    -- 짝 ④ 계수 둘은 함께 있거나 함께 없다 — 한쪽만 있는 행은 「조회했는가」를 두 값으로 답한다.
    CHECK ((sample_count IS NULL) = (excluded_total IS NULL))
);

-- 추가 전용(V3 의 두 겹 방어 중 트리거 층) — 함수는 V3 가 이미 만들었다. UPDATE·DELETE 권한을
-- 주지 않는 것이 1차 방어이고, 이 트리거는 소유자 연결로도 고쳐 쓰는 것을 거부한다. 파기(보존 1년)는
-- **DELETE** 이므로 이 트리거와 충돌한다 — 그래서 파기는 소유자 연결의 일이고 그 경로는 트리거를
-- 일시 해제하지 않는다: `PurgeExpiredData` 는 소유자 역할로 도는 것이 아니라 **이 표를 파기 대상으로
-- 등재**하고 그 실행 역할이 소유자다(V19 선례와 같은 자리).
--
-- **그래서 이 트리거는 UPDATE 만 거부한다.** DELETE 까지 거부하면 보존 파기가 이 표에서 영영 서지
-- 않고, 그러면 「기한이 지나면 사라진다」가 이 표에서 거짓이 된다(그 선택은 `notification_inbox` 가
-- 이미 기각했다 — 안읽음 영구 보존을 두지 않은 것과 같은 판단).
CREATE TRIGGER ml_shadow_prediction_no_update
    BEFORE UPDATE ON ml_shadow_prediction
    FOR EACH ROW EXECUTE FUNCTION reject_mutation();

-- 16F 의 조인 축 — 이 행의 예측과 그 공고의 개찰 결과를 맞댄다.
CREATE INDEX ml_shadow_prediction_notice_idx
    ON ml_shadow_prediction (notice_number, notice_round);

-- 보존 cutoff 지원(V19 가 파기 대상 표마다 둔 것과 같은 축) — `purgeSqlFor` 가
-- `… WHERE created_at < ? ORDER BY created_at LIMIT ?` 로 돈다.
CREATE INDEX ml_shadow_prediction_retention_cutoff_idx ON ml_shadow_prediction (created_at);

-- =============================================================================
-- GRANT — **INSERT 는 열 단위**다(V23 의 사유 그대로): 표 단위로 주면 `created_at` 을 먼 미래로
-- 지정할 수 있고 그 행은 보존 cutoff 를 영영 지나지 않는다. 여기 적은 열은 어댑터의 INSERT 가
-- 실제로 넣는 전부이고 `created_at` 은 서버 기본값이 넣는다.
--
-- UPDATE·DELETE·TRUNCATE 는 주지 않는다 — 추가 전용이고 파기는 소유자 연결의 일이다
-- (V8·V12·V15·V20·V23 관례). 앱 프로세스가 장악돼도 **적은 예측을 고치거나 지울 수 없다**.
-- SELECT 는 준다 — 16B 의 계기판과 16F 의 채점이 앱 역할로 읽는다.
-- =============================================================================
-- V3(`raw_observation`·`notice_audit`)·V21(입찰 건 넷)의 관례 — 기본값이 이미 막지만 **등재한다**
-- (r1 cr B-L1). 그 줄이 적어 두는 사실 둘: PostgreSQL 은 소유자·superuser 가 아니면 TRUNCATE 를
-- 기본으로 주지 않는다 · 그래도 **소유자는 TRUNCATE 로 추가 전용을 우회할 수 있다**(트리거는
-- 행 단위 UPDATE 만 본다). 강제력은 `CleanMigrationPrivilegeTest` 의 `truncate=false` 가 잰다.
REVOKE TRUNCATE ON ml_shadow_prediction FROM PUBLIC;

-- `SELECT` 의 소비자는 **아직 없다**(16B 계기판 · 16F 채점이 받는다, r1 cr B-L2) — 지금 주지 않으면
-- 그 slice 가 마이그레이션을 하나 더 써야 한다.
GRANT SELECT ON ml_shadow_prediction TO bidvector_app;
GRANT INSERT (
    run_id,
    account_id,
    notice_number,
    notice_round,
    correlation_id,
    outcome,
    reason,
    sample_count,
    excluded_total,
    rate_conservative,
    rate_base,
    rate_aggressive,
    fitness,
    uncertainty_sample_size,
    uncertainty_dispersion,
    uncertainty_estimate_margin,
    uncertainty_interval_source,
    base_amount_won,
    base_amount_currency,
    base_amount_vat,
    release_id,
    release_artifact_checksum,
    release_feature_schema_version,
    release_code_version,
    release_dataset_id,
    release_kind,
    elapsed_millis
) ON ml_shadow_prediction TO bidvector_app;
