# M17 / 17D — 평가 스냅샷·초안의 영속과 공고 단건 조회 (DB 마이그레이션 · 계약 · web)

```yaml
milestone: M17
slice: 17d-snapshot-draft-persistence
base_sha: a0b4e5005   # main, PR #234(16B) 머지 커밋
head_sha:              # 리뷰 요청 시점에 기입
in_scope:
  # ── 마이그레이션 (되돌리기 어려운 경로) ────────────────────────────────────
  - adapters/src/main/resources/db/migration/V32__evaluation_snapshot.sql
  # ── 도메인·workflow ───────────────────────────────────────────────────────
  - bidding/src/main/kotlin/bidvector/bidding/BidDraft.kt            # 초안에 메모 축
  - bidding/src/test/kotlin/bidvector/bidding/
  - workflow/src/main/kotlin/bidvector/workflow/evaluation/          # EvaluationSnapshot · 포트 · 자격 투영
  - workflow/src/main/kotlin/bidvector/workflow/bidding/             # 초안 메모 · 진행 중 건수 use case
  - workflow/src/test/kotlin/bidvector/workflow/
  # ── adapters ──────────────────────────────────────────────────────────────
  - adapters/src/main/kotlin/bidvector/adapters/evaluation/           # 스냅샷 저장소
  - adapters/src/main/kotlin/bidvector/adapters/bidding/              # 초안·기록 읽기 · 건수 집계
  - adapters/src/main/kotlin/bidvector/adapters/persistence/Sql.kt
  - adapters/src/main/kotlin/bidvector/adapters/retention/RetentionTableRegistry.kt
  - adapters/src/test/kotlin/bidvector/adapters/evaluation/
  - adapters/src/test/kotlin/bidvector/adapters/bidding/
  - adapters/src/test/kotlin/bidvector/adapters/persistence/          # CleanMigration* 여섯 · 스키마 래칫
  - adapters/src/test/kotlin/bidvector/adapters/retention/            # 보존 분류 집합 등식
  - adapters/src/test/kotlin/bidvector/adapters/e2e/                  # 조립이 바뀌면
  # ── app (HTTP 표면 · 배선) ────────────────────────────────────────────────
  - app/src/main/kotlin/bidvector/app/http/                           # 컨트롤러 넷 · 묶음 조립 인자 좁히기
  - app/src/main/kotlin/bidvector/app/wiring/
  - app/src/test/kotlin/bidvector/app/
  # ── 계약 · 생성 타입 · web ────────────────────────────────────────────────
  - openapi/bidvector-operator-api.yaml
  - web/src/api/
  - web/src/screens/
  - web/e2e/
  # ── 장부·등재 ─────────────────────────────────────────────────────────────
  - config/quality/gate-tests.properties
  - config/quality/architecture-policy.properties
  - docs/discovery/capability-map.md           # 신설 OPEN 행
  - docs/discovery/data-dictionary.md          # 새 표·새 열의 절
  - milestone-17.md                            # 17D 결과 한 문단
  - reports/evidence/m17/17d/
out_of_scope:
  - V33 이후의 마이그레이션 — **17E(탈퇴·파기)가 V33 을 쓴다**. 번호를 선점으로 적는다.
  - 계정 파기 경로 자체(17E) — 17D 는 「17E 가 지울 수 있다」 둘만 진다(트리거가 DELETE 를 막지 않는다 · `account_id` 술어로 행이 특정된다). `RetentionTableRegistry` 의 타입에 계정 축을 더하지 않는다.
  - `ReceivePriceMenu` 전이의 배선 — 건 상태는 여전히 움직이지 않는다. 복원은 스냅샷 존재로 서고, 전이 배선은 판정 거동 변경이다.
  - 평가 dry-run·평가 커밋 run 의 스냅샷 적재 — 세션(계정 주체) 단건 경로에서만 적는다(D-17D-2).
  - 투찰가 3안·신뢰도·하한 미달의 **값** — 오늘 상태와 사유뿐이고 이 slice 는 그 상태를 얼리기만 한다.
  - 공고 본문·기관명·사업자번호의 스냅샷 적재 — 7C② 의 「근거 원문」 규약(출처 필드 + 요건 면허명 + 정책 version)을 넓히지 않는다.
  - 운영 DB 쓰기 0 · 운영 postgres `docker exec` 0 · sudo·systemd 0 · 실제 외부 API·LLM·알림 호출 0.
  - `contracts/**`(proto) 무접촉 · 신선도 표면(17C) · 넘김 링크(17H) · 면허 요건 채우기(17I).
acceptance_commands:
  # ci.yml `check` job 의 Kotlin·래칫 전건.
  - ./gradlew --no-daemon check
  - ./gradlew --no-daemon qualityBaseline
  - python3 tools/duplication-ratchet.py
  - ./tools/one-command-check.sh
  # ci.yml `web` job 의 step 전건(W-1~W-13). **openapi 를 고치므로 생성 타입 바이트 등식(W-5)과
  # 여정 e2e(W-13)가 acceptance 안이다** — 완료 조건 4(「로그아웃 뒤 다시 들어와 이어 쓴다」)의
  # 증인이 여정이다(memory 「인증 경계 slice 의 acceptance」).
  - (web/) npm ci · lint · typecheck · gate:src-tree · api:types:check · test · gate:tests ·
    build · gate:boundary-canary · playwright install chromium · test:e2e ·
    ./gradlew --no-daemon :app:bootJar · test:e2e:journey
  # ci.yml `container` job. 컨테이너 스모크(S-23b)가 **자격 헤더로 출하 API 를 친다** — 이 slice 가
  # 계정 전용 뿌리에 GET 셋을 더하므로 그 경계 판정이 바뀔 수 있다. 이미지 빌드·compose 기동이
  # 필요해 로컬 실행 비용이 크므로 판정은 PR 의 CI 가 낸다.
  - (CI) container job — 컨테이너 스모크(S-23b) · 로컬 패키징 스모크(S-26) · 백업 리허설(S-23c)
rollback: reports/evidence/m17/17d/rollback.md
```

## 무엇을 닫는가

`milestone-17.md` 17D(리뷰 §6.2 D · §7.5) · **완료 조건 4** — 「로그아웃 뒤 다시 들어와 평가와
초안을 이어 쓴다, 리뷰 §8.3 과제 4 가 도움 없이 된다」.

착수 실측(걸음 1, 전문은 `_workspace/m17-17d/01_design-proposal.md`):

1. **평가 응답을 서버가 어디에도 적지 않는다.** `WorksheetScreen` 의 `price` 로컬 상태 하나가
   전부이고, `POST /api/bid-price-requests` 의 부수효과는 알림함 한 항목(「요청이 있었다」)뿐이다.
   건의 상태도 움직이지 않는다 — `ReceivePriceMenu` 를 부르는 출하 경로가 없다. 화면이 그 응답
   에서 **실제로 읽는 칸은 36**이고 응답 전체 칸은 **50**이다.
2. **초안의 저장은 이미 있고 읽기 표면이 없다.** `bid_draft`(V21)가 금액 3칸 + 제시 시각 + 공고
   스냅샷 7칸을 append-only 로 들지만 `openapi` 의 `…/draft` 는 `post` 하나다. **메모 칸은
   `bid_draft` 에 없다**(`bid_record` 에만 있다) — milestone 17D ② 의 「메모를 조회해」가
   저장을 전제하므로 이 slice 가 더한다.
3. **워크시트가 검색을 100행 긁어 와 클라이언트가 고른다.** 공고 단건 조회 경로가 없다.
4. **Flyway 최신은 V31.** 병행 레인 전수에서 마이그레이션 변경 0(실측: 로컬 브랜치 11개에 대해
   `git diff --name-only a0b4e5005...<브랜치> -- adapters/.../db/migration/` 빈 출력).
   `migrationOrderGate` 가 결번을 위반으로 보므로 **V32 가 유일한 자리**다.

## 결정

- **D-17D-1 얼리는 것은 「그때의 축」이고 꼴은 구조화된 칸이다.** JSONB 한 칸은 기각한다 —
  금액·비율의 basis·과세·provenance 가 칸으로 서지 않고, 저장이 wire DTO 에 묶여 계약이 바뀌면
  지난 행의 뜻이 조용히 바뀌며, 칸 단위 privacy·보존 검토가 불가능하다. 요약만 두는 안도
  기각한다 — 화면에 둘째 렌더링 경로가 생겨 라이브와 복원이 갈린다.
  - **공고는 사본이고 FK 가 없다**(V21·V31 과 같은 사유 — 공고는 보존 기한에 파기되고 스냅샷은
    그 뒤에도 남아야 한다). 공고 **판 번호**와 **상태**는 값으로 얼린다.
  - **오늘 상수인 축도 적는다**(하한 미달·3안의 상태·사유, 고지 목록). V31 의 교훈 — 나중에 칸을
    더하면 지난 행은 영영 빈다. 적어 두면 지난 행이 「그때는 배선되지 않았다」를 **참으로** 말한다.
  - **순함수로 유도되는 축은 적지 않는다**(신뢰도 상태·사유는 ML 결말의 함수다). 같은 사실을
    두 자리에 두지 않는다.
  - **자격 축은 응답과 같은 투영을 얼린다.** 도메인 `LicenseJudgement.missingByGroup` 의
    그룹↔면허 짝은 HTTP 응답이 이미 배열 셋으로 납작하게 내므로 그 짝은 **잃는다** — 화면도
    §12.4 연결도 쓰지 않는다. 알려진 제한으로 적는다.
- **D-17D-2 적는 자리는 세션 단건 경로 하나다.** `POST /api/bid-price-requests` 의 계정 주체
  경로에서 평가가 끝난 뒤 한 행 — `recordInbox` 와 같은 자리·같은 규약이다(평가가 터진 요청은
  적지 않고, 자격 헤더 경로는 계정 주체가 없어 적지 않는다). dry-run·커밋 run 은 적지 않는다:
  17B 실측 후보 **5,346** × 계정 수의 행이 run 마다 쌓이고, 그 흔적은 알림함과
  `ml_shadow_prediction` 이 이미 든다.
- **D-17D-3 복원은 라이브와 같은 매퍼를 지난다.** 묶음 조립 함수의 인자를 `Notice`·`Strategy`
  통째에서 **그 함수가 실제로 쓰는 축**으로 좁힌다(`app.http` 안의 순수 리팩터). 그러면
  「스냅샷으로 `Notice` 를 지어내는」 길이 닫히고, 복원 응답의 키 집합이 라이브 응답의
  부분집합이 되어 web 이 근거·자격 카드를 **그대로** 쓴다.
  - **구조로 닫는 게이트**: 「응답 칸 집합 ∖ 명시 제외 == 스냅샷 칸 집합」. 제외는 `ExemptReason`
    관례대로 **사유를 든 열거**다(키 2칸 · 유도 2칸). 응답에 칸이 늘면 스냅샷을 결정하지 않고는
    초록이 되지 않는다.
- **D-17D-4 신설 읽기 표면은 넷이고 접지 않는다.** `GET …/draft` · `GET …/record` ·
  `GET …/evaluation-snapshot` · `GET /api/bid-cases/active-bids-suggestion`. 하나의 「워크시트
  복원」 엔드포인트로 접으면 화면이 바뀔 때마다 계약이 바뀌고, 네 축의 소유·부재·보존 규약이
  서로 다르다. 부재는 `draftPresent`·`recordPresent` boolean + 나머지 null 로 낸다(`noticeKnown`
  관용구 — 「없음」을 빈 값으로 접지 않는다). 「진행 중 건수」를 `BidCase` 스키마에 넣지 않는
  이유는 그 스키마를 **목록도 쓰기** 때문이다(계정당 한 값이 N 행에 실린다).
- **D-17D-5 공고 단건은 `GET /api/notices/{noticeNumber}/{noticeRound}` 이고 응답 스키마는
  `NoticeSummary` 그대로다.** 평탄 술어는 **속성 정의**에 걸리고 응답의 `$ref` 는 막지 않는다 —
  새 스키마를 만들지 않으므로 `SuggestedNotice` 가 겪은 「같은 정의 두 벌 + 등식 test」가 생기지
  않는다. 키 검증은 이미 있는 한 자리(`parseBidPriceNoticeId`)를 쓰고 404 는 `NOTICE_NOT_FOUND`
  (그 어휘도 이미 있다). `security` 는 문서 기본 — `/api/notices` 와 같고
  `AccountScopedRoutes.ROOTS` 를 건드리지 않는다.
  - **열린 측정 하나**: 경로 세그먼트의 인코딩된 `/`(`%2F`)·`;` 처분을 **걸음 2 에서 잰다**.
    디코딩해 통과시키면 질의 꼴(`GET /api/notices/one?noticeNumber=&noticeRound=`)로 물러난다 —
    추측하지 않는다.
- **D-17D-6 `bid_draft` 에 `memo` 를 더한다.** 상한은 도메인 `BidMemo.MAX_LENGTH` 와 같은 값
  (V21 관례 — 같은 불변식을 표가 한 번 더 진다). **GRANT 를 더하지 않는다**: V21 의
  `GRANT SELECT, INSERT ON bid_draft` 가 표 단위라 새 열이 그 부여에 함께 든다(V28 이 적은 그
  성질). append-only 라 메모 수정은 `draft_seq + 1` 의 새 행이고 그것이 올바른 의미다.
  `DraftBidRequest` 에는 **선택** 칸으로 더한다(기록 요청과 같은 꼴 — 공백만은 보내지 않는다).
- **D-17D-7 append-only 는 세 겹이고 DELETE 는 한 겹이다.**
  ① `bidvector_app` 에 UPDATE·DELETE·TRUNCATE 미부여 + **열 단위 `GRANT INSERT`**(`created_at`
  제외 — 적재 시각을 먼 미래로 지정해 보존 cutoff 를 영영 피하는 길을 권한 층에서 막는다,
  V23·V31 사유) ② `reject_mutation()` 트리거 — **`BEFORE UPDATE` 만**. DELETE 까지 거부하면 보존
  파기와 **17E 탈퇴 파기**가 이 표에서 영영 서지 않는다(V31 과 같은 판단) ③ `REVOKE TRUNCATE …
  FROM PUBLIC`(방어 심층 문서화 — 소유자는 TRUNCATE 로 우회할 수 있고 강제력은
  `CleanMigrationPrivilegeTest` 의 `truncate=false` 가 잰다).
  **DELETE 의 방어가 한 겹임을 여기 적는다** — 트리거가 거들지 않으므로 권한 부재가 전부다.
  - **시각 축 둘을 가른다**: `evaluated_at`(평가의 시계, 앱이 싣고 화면이 「그때」로 쓴다) ·
    `created_at`(적재 시각, DB 가 찍고 **보존 cutoff 축**이다 — 보존 정책 A-2).
  - `UNIQUE (correlation_id)` — 같은 평가가 두 번 적혀 계수가 부풀 길을 표가 막는다.
- **D-17D-8 보존 분류는 `Purge("evaluation_snapshot", "created_at", TimeOnly)` 다.**
  `ExemptReason` 열 가지 어느 것도 맞지 않는다 — 싱글턴 설정도, 멱등 원장도, 개정 이력도, 수집
  회계도, 참조 데이터도, 계정 신원·설정도 아니다. **입찰 이력도 아니다**: 이 행은 투찰로
  이어지지 않은 공고에도 쌓이는 **관측**이고, 투찰로 간 건의 공고 축은 `bid_draft` 의 스냅샷이
  이미 `Exempt(OPERATOR_BID_HISTORY)` 로 든다.
  - **알려진 제한**: 보존 기한이 지나면 리뷰 §12.4 의 「추천 시점 스냅샷」 다리가 그 공고에서
    사라진다(`bid_draft` 는 공고 축만 남기고 판정·자격 축은 남기지 않는다). 처분을 바꾸려면
    `PurgeCondition` 에 「건에 연결되지 않은 행만」 축이 하나 늘어야 하고 그것은 별 결정이다 →
    `OPEN-17D-SNAPSHOT-RETENTION-VS-LINKAGE`.
  - `account_id` FK 에 **`ON DELETE CASCADE` 를 걸지 않는다**(V20·V23·V31 선례) — 계정 행의
    처분은 **17E 의 결정**이고, 여기서 박으면 17E 가 다른 답을 낼 때 ALTER 가 하나 더 생긴다.
- **D-17D-9 PR 은 하나다.** `npm run api:types:check` 가 생성 타입의 **바이트 등식**이라 openapi
  만 바꾸는 PR 이 서지 않고, 완료 조건 4 는 여정 e2e 가 증인이라 서버·web 을 쪼개면 어느
  절반도 증명되지 않는다. 마이그레이션은 **가산적**이다(표 신설 + 열 추가, 기존 표의 ALTER 로
  뜻이 바뀌는 열 0) — 반입 전 되돌림은 V 파일 삭제, 반입 뒤는 `DROP TABLE` + `DROP COLUMN` 이다.
- **D-17D-10 정책 값은 데이터로 둔다.** 「진행 중 건수」가 세는 상태 집합은 매직 넘버·매직 열거가
  아니라 versioned 정책 값이고, 그 값이 만드는 수의 변화를 test 가 잠근다. 응답은 센 상태
  집합(`countedStates`)을 같이 낸다 — 리뷰 §7.5 가 「사용자가 확인·수정하게 한다」로 두었으므로
  수만 주면 확인할 근거가 없다. 서버가 선언을 **대신하지 않는다**(제안값이고, 선언은 그대로
  사용자의 것이다 — CR H-1 규약 불변).
- **D-17D-11 신설 OPEN 둘.** `OPEN-17D-SNAPSHOT-RETENTION-VS-LINKAGE`(위) ·
  `OPEN-17D-RECORD-TO-SNAPSHOT-LINK`(`bid_record` 가 얼린 평가 스냅샷을 가리키지 않는다 —
  §12.4 의 「추천 ↔ 실제 투찰」 FK 축이 하나 더 늘고 보존 처분이 엉킨다).

## 위협 모델 경계

이 slice 가 막는 것은 **「그때 그 평가였다」를 나중에 지어내거나 지우는 것**과 **남의 평가·초안·
기록을 읽는 것**이다.

막지 않는 것은 셋이다. ⓐ 운영자가 자기 계정에서 거짓 금액·메모를 **적는** 것 — 그것은 자기
진술이고 append-only 와 타임라인이 그 진술의 시각을 남긴다. ⓑ **소유자 연결**로 DB 에 직접
들어온 쪽 — 소유자는 TRUNCATE·트리거 해제가 가능하다(V31 이 같은 경계를 적었다). ⓒ 공고 자체의
열람 — 공고는 공공 사실이고 검색이 이미 전건 조회를 허용한다. 단건 조회가 새로 흘리는 것이
없음은 **칸 집합이 검색과 같은 스키마**라는 사실이 진다.

우회 열 가지와 그 차단면·측정 방법, 그리고 **값 획득 축 표**(새 public 표면 전수 — HTTP 다섯 ·
요청 칸 하나 · workflow 포트·값 타입 둘 · 표 하나 · `object` 커널 주입 자리 **없음**)는
`_workspace/m17-17d/01_design-proposal.md` §4 에 있고, 구현 보고가 각 행에 실측을 붙인다.

## 두 걸음으로 간다 — 첫 걸음은 코드를 쓰지 않는다

**걸음 1 · 착수 실측과 설계 제안**(이 커밋). 보고하고 턴을 끝낸다 — 팀장이 설계 검토를 거쳐
걸음 2 를 지시한다.

**걸음 2 · 구현**(확정된 설계로, RED 우선). 순서: 측정(D-17D-5 의 열린 측정 · `failedWatchRuleIds`
원소의 출처와 길이 상한 · `countedStates` 기본 집합이 오늘 내는 수) → RED → 구현 → 등재
(`RETENTION_TABLE_RULES` · `CleanMigration*` 여섯 · `gate-tests.properties`(새 test class 는
**만드는 커밋에서 같이**) · `architecture-policy.properties`(새 배선 class 가 생기면 tier +
`EXPECTED_EXEMPT_COUNT` 두 자리) · `capability-map.md` OPEN 둘) → 검증.

## 하네스 레인 변경

**없음**(걸음 1 시점). 이 slice 는 `CLAUDE.md` 와 `.claude/**` 를 만지지 않았다 —
`git log --oneline a0b4e5005..HEAD -- CLAUDE.md .claude/` 가 빈 출력이다. 리뷰 요청 시점마다 다시
돌려 등재하고, 목록이 비면 「없음」으로 적는다.

`config/quality/*` 두 파일(`gate-tests.properties` · `architecture-policy.properties`)은 걸음 2
에서 만지지만 그것은 **장부 등재**다 — 새 test class 와 새 배선 class 를 더하는 것뿐이고 게이트의
**술어는 바꾸지 않는다**. 술어를 바꾸게 되면 그 사실을 이 절에 등재하고 표적 재검증을 요청한다
(게이트 술어를 바꾸는 커밋은 severity 무관 재검증 대상이다).

## 리뷰 경로

`milestone-17.md` 「리뷰 경로」 — **되돌리기 어려운 경로(마이그레이션)**라 `verifier` 와 함께
**Codex 대체 sonnet 독립 통합 리뷰**를 붙이고 PR 코멘트에 「Codex 대체」로 적는다.
`openapi/**` 를 바꾸므로 계약 게이트 절차를 따른다. 게이트·계약형이라 **구현 전 설계 검토**를
거친다(이 문서의 「위협 모델 경계」 절과 `_workspace/m17-17d/01_design-proposal.md` §4 가 그
입력이다).
