-- M18/18D D-2 · D-10 — 공고 사실 다섯을 **열로 세우고**, 「없다」와 「아직 모른다」를 가르는 표지 열 하나를
-- 둔다. 선례는 `V7__notice_agency.sql`(기관 넷) · `V14__notice_title.sql`(공고명) ·
-- `V17__notice_business_division.sql`(업무구분 셋)이고 **그 꼴을 그대로 쓴다**: `ALTER TABLE ... ADD COLUMN`,
-- 추가만, 전부 nullable(표지 열은 예외 — 아래), DEFAULT 없음(값 지어내기 없음).
--
-- **번호는 V34 다.** `migrationOrderGate` 의 등식은 「읽어낸 version 다중집합 == (1..max ∖ 은퇴)」이고
-- 은퇴는 `{10,11}` 이다(`config/quality/migration-policy.properties`). 18E 가 V35 를 쓴다 — 두 slice 는
-- 직렬이고, 순서가 뒤집히면 결번이 생겨 그 게이트가 붉는다(처방은 은퇴 등재가 아니라 뒤 레인의 번호 당김).
--
-- ── 기존 행은 NULL 로 남는다 — 그것이 D-10 이 표지 열을 두는 이유다 ───────────────
--
-- 채움은 **재수집**이다(D-9: 마이그레이션도 래퍼도 저장된 원문으로 채우지 않는다 — 정규화를 SQL 에 한 벌
-- 더 쓰게 되고 그 안에 주소 검증이 있다 · 공고 표의 조건 없는 트리거 둘이 모든 갱신에 판을 올리고 지울 수
-- 없는 감사 행을 남긴다). 그래서 이 파일은 **쓰기를 하지 않는다** — `UPDATE` 가 한 줄도 없다.
--
-- 재수집 전의 옛 행은 다섯 칸이 비어 있고, 그 비어 있음이 「원문에 없었다」로 읽히면 안 된다(필수 현장설명을
-- 「없음」으로 읽는 것이 가장 비싼 거짓이다). `notice_facts_observed` 가 그 둘을 가른다 — 참인 행에서만
-- NULL 이 「아직 걷지 않았다」가 아니다. 다만 **한 뜻도 아니다**(M18/18D D-43): 원문에 없었거나, 값이
-- 있었으나 검증을 지나지 못해 버려진 것이다(네 축을 지나지 못한 주소 · 상한을 넘는 낙찰 방식 · 읽지 못한
-- 일시). 줄 단위로 그 둘을 가르는 표지는 이 표에 없고 수집 마침 줄의 합계 계수만 남는다.
--
-- 표지 열만 `NOT NULL DEFAULT FALSE` 인 이유: 「아직 관측되지 않았다」가 **값**이어야 하고(세 값이 아니다),
-- 옛 행 전부가 그 값이다. PostgreSQL 11 부터 상수 DEFAULT 를 가진 열 추가는 표를 다시 쓰지 않는다
-- (카탈로그만 바뀐다).
--
-- **그 「다시 쓰지 않는다」는 재작성 축만의 참이다**(M18/18D D-27). 이 ALTER 는 그 위에 CHECK 넷을
-- 더하고, CHECK 추가는 기존 행이 제약을 지키는지 **표를 훑어 검증한다** — 재작성은 아니지만 순차 스캔이고
-- 그동안 ACCESS EXCLUSIVE 를 **쥔 채로** 있다. 아래 `lock_timeout` 은 **잠금을 얻기까지의 대기**에만
-- 걸리고 얻은 뒤 쥐는 시간에는 걸리지 않는다. 그래서 반입 창의 크기는 행 수에 비례한다 — 그 수와 근거는
-- runbook 의 반입 절이 든다. 검증을 `NOT VALID` + 별 문장으로 떼는 일은 이 크기에서는 하지 않는다
-- (제약 수 게이트와 관례가 그 자리에 닿는다). 표가 자릿수로 커지면 다시 본다.
--
-- ── CHECK — 선례의 **문자 클래스 그대로** ────────────────────────────────────────
--
-- 텍스트 넷은 V14·V17 과 **같은 공백류 문자 클래스**다. `<> ''` 가 아닌 이유는 그 두 파일과 V4 의 주석이
-- 적는다: DB CHECK 과 Kotlin 쪽 공백 판정(`String.trim()`)이 **같은 입력 집합**에 같은 답을 내야 하고,
-- `<> ''` 는 그 부분집합만 막아(U+00A0·U+3000 등을 통과시켜) 「저장은 non-null 인데 복원은 부재」인 비대칭을
-- 만든다. `briefing_at` 은 시각 축이라 CHECK 가 없다.
--
-- `award_method_name` 의 길이 상한 **700** 은 승인 표(`policy-values.md` §1.6)가 적은 **항목크기**다 —
-- 정책 선택이 아니라 상류 문서가 정한 값이고, 그래서 값 객체(`AwardMethodName.MAX_LENGTH`)와 이 CHECK 두
-- 자리에 산다(`NoticeRound` 의 세 자리 형식이 값 객체와 V1 의 CHECK 에 함께 사는 것과 같은 꼴). 두 자리가
-- 어긋나지 않음을 실 DB test 가 잰다. 나머지 셋은 승인 표에 크기가 없어 상한을 두지 않는다(D-12 — 한 창의
-- 실측으로 조이면 다음 창의 정상 값을 버린다. 알려진 제한으로 등재).
--
-- `notice_detail_url` 의 CHECK 는 **스킴 하나만** 본다. 허용 호스트는 **일부러 여기 없다**(D-13: 값 객체·
-- 어댑터·SQL 에 리터럴 0) — 호스트 축의 정본은 수집 정책 데이터의 칸이고, 네 축(스킴·호스트 정확 일치·
-- 사용자 정보 없음·포트 없음)은 값 객체가 진다. 이 CHECK 는 그 아래의 둘째 겹이고, 호스트를 여기 적으면
-- 정책이 좁아진 날 두 자리를 함께 고쳐야 한다. 그래서 **허용 목록 밖 호스트를 직접 SQL 로 심을 수 있고**,
-- 그 행이 응답에 실리지 않는 것은 되살리기가 같은 네 축을 다시 지나기 때문이다(실 DB test 가 잰다).
--
-- ── 새 트리거는 두지 않는다 ─────────────────────────────────────────────────────
--
-- `notice_title`·`business_division`·`service_division`·`main_construction_type` 넷 모두 가드 트리거가
-- 없다 — 상류 서술 축의 선례다. 여섯도 같은 축이라 같은 판단이고, 유입이 없을 때 기존 값을 지키는 것은
-- Kotlin 쪽 **존재 가드**(`NoticeRowMerge`)가 한다. 조건 없는 트리거 둘(판 올림 · 감사 삽입)은 모든
-- UPDATE 에 그대로 발화한다(이 파일이 UPDATE 를 하지 않는 이유 가운데 하나).
--
-- 되돌림 두 갈래(rollback.md) — 미적용 DB: 이 파일 삭제. 적용된 DB: 새 V 파일의
-- `ALTER TABLE notice DROP COLUMN ...`(파일 삭제로 되돌리지 않는다, 6F-4·6A-3 규율).
-- **첫 문장은 잠금 대기의 상한이다**(V18·V19·V33 의 관례이고 관례 lint 가 전수를 잰다). 이 파일은
-- **기존 표**(`notice`)에 열을 더한다 — `ALTER TABLE` 의 `ACCESS EXCLUSIVE` 는 그 표에 열린 트랜잭션
-- 뒤에 줄을 서고 **그 뒤의 평범한 읽기까지 같은 큐에 선다**. 기본 `lock_timeout` 은 0 이고 Flyway 는
-- 걸지 않으므로 그 대기는 무한하다 — 기동 부수효과이니 곧 기동 정지다. 상한을 두면 같은 상황이
-- **실패**가 되고, 되돌리기 어려운 경로에서 「정지」보다 싼 모양이 된다. `SET LOCAL` 이라 이
-- 트랜잭션에만 걸린다.
SET LOCAL lock_timeout = '5s';

ALTER TABLE notice
    ADD COLUMN construction_site_region TEXT
        CHECK (construction_site_region IS NULL
            OR construction_site_region ~ '[^\u0009-\u000D\u001C-\u001F\u0020\u00A0\u1680\u2000-\u200A\u2028\u2029\u202F\u205F\u3000]'),
    ADD COLUMN award_method_name TEXT
        CHECK (award_method_name IS NULL
            OR (award_method_name ~ '[^\u0009-\u000D\u001C-\u001F\u0020\u00A0\u1680\u2000-\u200A\u2028\u2029\u202F\u205F\u3000]'
                AND char_length(award_method_name) <= 700)),
    ADD COLUMN briefing_at TIMESTAMPTZ,
    ADD COLUMN briefing_place TEXT
        CHECK (briefing_place IS NULL
            OR briefing_place ~ '[^\u0009-\u000D\u001C-\u001F\u0020\u00A0\u1680\u2000-\u200A\u2028\u2029\u202F\u205F\u3000]'),
    ADD COLUMN notice_detail_url TEXT
        CHECK (notice_detail_url IS NULL
            OR (notice_detail_url ~ '[^\u0009-\u000D\u001C-\u001F\u0020\u00A0\u1680\u2000-\u200A\u2028\u2029\u202F\u205F\u3000]'
                AND notice_detail_url ~ '^[Hh][Tt][Tt][Pp][Ss]://')),
    ADD COLUMN notice_facts_observed BOOLEAN NOT NULL DEFAULT FALSE;
