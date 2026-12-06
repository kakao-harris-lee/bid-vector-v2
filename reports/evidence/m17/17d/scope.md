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
  - bidding/src/main/kotlin/bidvector/bidding/                       # ④ 투찰 여력 술어(D-17D-17). 메모 축은 없다(D-17D-15)
  - bidding/src/test/kotlin/bidvector/bidding/
  - workflow/src/main/kotlin/bidvector/workflow/evaluation/          # EvaluationSnapshot · 포트 · 자격 투영
  - workflow/src/main/kotlin/bidvector/workflow/bidding/             # 초안 메모 · 진행 중 건수 use case
  - workflow/src/test/kotlin/bidvector/workflow/
  # ── adapters ──────────────────────────────────────────────────────────────
  - adapters/src/main/kotlin/bidvector/adapters/evaluationsnapshot/   # 스냅샷 저장소(신설 패키지, D-17D-16)
  - adapters/src/test/kotlin/bidvector/adapters/evaluationsnapshot/
  - adapters/src/main/kotlin/bidvector/adapters/bidding/              # 초안·기록 읽기 · 건수 집계
  - adapters/src/main/kotlin/bidvector/adapters/persistence/Sql.kt
  - adapters/src/main/kotlin/bidvector/adapters/retention/RetentionTableRegistry.kt
  - adapters/src/main/kotlin/bidvector/adapters/evaluation/JdbcNoticeById.kt   # 단건 조회 구현(포트 반환 타입, ⑦ D-17D-35)
  - adapters/src/test/kotlin/bidvector/adapters/evaluation/
  - adapters/src/test/kotlin/bidvector/adapters/architecture/ScopedAllowedRoots.kt  # 허용 뿌리 두 층 등식(개정 ⑤)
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
  - web/src/display/moneyDisplay.ts            # 금액 표시 세 값(⑨ codex r2 R2 ⓐ) — 디렉터리가 아니라 이 파일
  - web/src/display/moneyDisplay.test.ts
  - web/src/display/floorMargin.ts             # 하한 여유의 통화 축(개정 ⑤ codex r4 M2) — 같은 규율, 같은 자리
  - web/src/display/floorMargin.test.ts
  - web/scripts/screen-vocabulary-registry.mjs  # 표시층 등재 장부 — 등식이라 신설 export 는 여기도(개정 ⑤)
  - web/e2e/
  - web/e2e/harness/fixtures/notice-list.json   # 완료 조건 4 여정의 자기 공고(개정 ③)
  - web/config/journey-specs.txt                # 여정 등록부 — 등식이라 신설 spec 은 여기도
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
  # ci.yml `mutation` job. **이 slice 가 `layer.domain` 의 main 둘을 고친다**(`ActiveBidCapacity.kt` ·
  # `CollectionCoverage.kt`) — 그 층이 mutation job 의 모집단이다. acceptance 에 없으면 로컬에서
  # **한 번도** 돌지 않고, 「CI 가 보니까 된다」는 그 job 이 붉어진 뒤에야 알게 된다.
  - ./gradlew --no-daemon --max-workers=1 --continue mutationCheck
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
**Codex 대체 sonnet 독립 통합 리뷰**를 붙이고 PR 코멘트에 「Codex 대체」로 적는다 — 착수 때의
계획이다. 운영자가 2026-12-04 에 Codex 를 다시 쓰게 해 **이 slice 는 Codex 를 탔다**(네 라운드 ·
사실은 `milestone-17.md` 「M17 종결」).
`openapi/**` 를 바꾸므로 계약 게이트 절차를 따른다. 게이트·계약형이라 **구현 전 설계 검토**를
거친다(이 문서의 「위협 모델 경계」 절과 `_workspace/m17-17d/01_design-proposal.md` §4 가 그
입력이다).

---

## 계약 갱신 ① — 설계 검토 뒤 (팀장 지시 2026-12-04, R-1~R-4 실측)

팀장이 Q1~Q8 을 추천안대로 확정하고 넷을 「먼저 재고 계약에 적은 뒤 구현하라」로 지시했다.
아래가 그 실측과 처분이다.

### R-1 파기의 실행 주체 — **소유자 연결이다. 그러나 DELETE 방어는 한 겹도 아니다.**

**실측.** `app/.../wiring/RetentionWiring.kt` 의 `retentionRunner` 가
`JdbcRetentionStore(ownerDataSource(properties))` 를 만든다. `ownerDataSource` 는
`PGSimpleDataSource` 에 `properties.username`·`properties.credential`(= 소유자 자격)과
`applicationName = "bidvector-retention"` 을 실은 **지역 객체**다. 즉 `purgeSqlFor` 를 실행하는
것은 **소유자 연결**이고 앱 풀이 아니다 — V31 이 「파기는 소유자 연결의 일이다」로 적은 그
구조가 실제로 그렇다. 그래서 `bidvector_app` 에 DELETE 를 **부여하지 않아도 보존 파기가 선다.**

**그러나 그 한 겹이 전부가 아니고, 전부라고 주장하지 않는다.**
`app/.../wiring/PersistenceWiring.kt` 의 `CONNECTION_INIT_SQL = "SET ROLE bidvector_app"` 이고
접속 사용자는 **소유자 자격**이다. 같은 파일의 KDoc 이 그 사실을 이미 적는다 — 「`RESET ROLE`
을 할 수 있다(`OPEN-6E2A-OWNER-CREDENTIAL-IN-APP`)」. 즉 **앱 프로세스 안에서 역할을 벗으면
UPDATE·DELETE·TRUNCATE 가 전부 열린다.** 그것은 이 slice 가 만든 구멍이 아니고 이 slice 가
좁히지도 않는다(접속 자격 분리는 별 slice다).

**그래서 계약이 주장하는 것은 정확히 셋이다.**
1. DB 층 겹 하나 — `bidvector_app` 역할에 UPDATE·DELETE·TRUNCATE 미부여 + **UPDATE 는 트리거가
   둘째 겹**(DELETE 에는 둘째 겹이 없다 — 그것이 보존·17E 파기를 서게 하는 대가다).
2. 앱 코드에 이 표의 UPDATE·DELETE 경로가 **없다** — 구현 보고가 실측으로 보인다.
3. 그 둘을 **`RESET ROLE` 이 벗을 수 있다** — 전사 제한 `OPEN-6E2A-OWNER-CREDENTIAL-IN-APP`.
   **이 이상을 주장하지 않는다.**

**17E 로 넘기는 전제.** 탈퇴 파기도 소유자 연결로 돌 수 있다 — `AccountCommandWiring` 의
`bidvector-account-command` 소유자 연결이 선례다. 17D 가 지는 것은 「트리거가 DELETE 를 막지
않는다」와 「`account_id` 술어로 행이 특정된다」 둘이다.

### R-2 `correlation_id` 는 서버가 만든다 — 그래도 계정으로 묶는다.

**실측.** `adapters/.../evaluation/UuidCorrelationIdFactory.kt` 가
`CorrelationId(UUID.randomUUID().toString())` 를 낸다. 포트는 `CorrelationIdFactory`(workflow)이고
`EvaluateCandidatesUseCase` 가 후보마다 `correlationIds.newId()` 로 받는다. 요청 본문
(`BidPriceRequestBody`)의 칸은 `noticeNumber`·`noticeRound`·`currentActiveBids` **셋뿐**이라
상관 ID 를 실을 자리가 없다. **선점 통로는 오늘 없다.**

**처분.** 그래도 **`UNIQUE (account_id, correlation_id)`** 로 묶는다 — 비용 0 이고, 요청이 상관
ID 를 싣게 되는 날 전역 UNIQUE 는 계정 A 가 B 의 ID 를 선점해 B 의 적재를 막는 통로가 된다.
좁은 쪽을 고른다.

**충돌 거동은 멱등 무해다.** INSERT 를 `ON CONFLICT (account_id, correlation_id) DO NOTHING` 으로
닫는다 — 500 이 되지 않고 행이 늘지 않는다. 같은 (계정, 상관 ID)가 두 번 오는 경로는 오늘 없고,
test 가 두 번 INSERT → 행 1 · 응답 200 을 잠근다.

### R-3 적재 실패는 응답이 사유로 말한다 — `recordInbox` 와 **같은 규약**.

**실측.** `recordInbox` 는 `NotificationInboxOutcome` 을 돌려주고
`adapters/.../notificationinbox/JdbcNotificationInbox.kt` 가 **`SQLException` 만** 잡아
`Failed` 를 낸다(그 자리 주석: 「조용히 삼키지 않는다 — 값이 그 축이고, 좁은 예외 타입만
잡는다」). 응답은 200 이고 `inboxRecordState = NOT_RECORDED` +
`inboxRecordNotRecordedReason = INBOX_WRITE_FAILED` 가 사유를 싣는다.

**처분.** 같은 꼴을 쓴다. `BidPriceRequestResponse` 에 칸 **둘**을 더한다 —
`snapshotRecordState`(`RECORDED` / `NOT_RECORDED`) ·
`snapshotNotRecordedReason`(`NO_ACCOUNT_SUBJECT` / `SNAPSHOT_WRITE_FAILED`, 기록된 갈래에는
`null`). 좁은 예외(`SQLException`)만 잡는다. **스냅샷 자신은 이 두 칸을 적지 않는다** — 적는
시점에 아직 모르는 값이다(아래 제외 집합).

### R-4 복원 키는 **공고 키 축**이다 — 건 축으로는 서지 않는다.

**실측.** 워크시트 경로는 `web/src/routes.tsx` 의
`{ id: 'worksheet', path: '/notices/:noticeNumber/:noticeRound' }` — **공고 키**다. 건은 목록에서
찾고 `bidCase === undefined` 가 **정상 갈래**다(건을 담기 전에 공고를 볼 수 있다). 그래서
`…/bid-cases/{caseId}/evaluation-snapshot` 은 「건 없이 평가만 한 공고를 재접속 뒤 여는」 갈래
(과제 4 의 한 갈래)에서 **부를 수 없다**.

**처분.** 스냅샷 읽기를 기존 경로의 **새 메서드**로 옮긴다 —
**`GET /api/bid-price-requests?noticeNumber=…&noticeRound=…`**. 그 뿌리는 이미
`AccountScopedRoutes.ROOTS` 안이므로 **새 경로 문자열 0 · 새 ROOT 0** 이고 표면 수는 늘지 않는다
(축만 바뀐다 — 값 획득 축 표의 그 행을 갱신한다). 자원 이름도 정직하다: 「내 투찰가 요청의
마지막 결과」다. GET 은 CSRF 면제다(`BrowserSessionAuthenticator.CSRF_EXEMPT_METHODS` =
{GET, HEAD, OPTIONS} 실측) → `security` 는 `browserSession` 하나(타임라인 GET 과 같은 꼴).
부재는 `snapshotPresent: false`.

초안·기록 읽기는 **그대로 `{caseId}` 축**이다 — 초안은 건의 자식이고 건이 없으면 초안도 없다.

### D-17D-1 개정 — **wire 라벨을 DB 에 한 글자도 넣지 않는다**

걸음 1 은 「응답 칸을 구조화해 얼린다」까지만 적었고 **어느 층의 어휘인가**를 답하지 않았다.
실측하니 응답의 라벨 열거 열둘이 전부 `app/.../http/BidPriceResponseStates.kt` 에 있다 —
`adapters` 는 `app` 을 볼 수 없으므로(의존 방향) 그 어휘를 DB 에 쓸 수 없고, 쓰려면 문자열로
흘려야 한다. 그래서 개정한다.

- **얼리는 것은 도메인 축이다.** 어댑터는 `workflow`·`strategy`·`qualification`·`procurement`·
  `decision` 의 열거·sealed 를 **소진 `when`** 으로 칸에 쓰고, SQL `CHECK` 가 같은 어휘를 두
  번째로 선언한다 — V31 의 「두 층이 서로를 잡는다」(가지가 늘면 `when` 이 컴파일되지 않고,
  CHECK 를 함께 늘리지 않으면 쓰기가 거부된다) + 어휘 등식 test(V2 `provenance_authority` 선례).
  실측으로 확인한 도메인 원천: `EvaluationStage` · `EvaluationDropReason` ·
  `WatchRuleId`(sealed **7**) · `WatchUndeterminableReason` · `NoticeStatus` · `LicenseVerdict` ·
  `UncertainReason` · `RequirementSourceField`(enum 2) · `RequirementGroupId` · `LicenseValidity` ·
  `PolicyVersion` · `BaseAmount` · `FloorRate` · `MlAnalysisOutcome` · `PublishedFloorTrust` ·
  `NotificationInboxOutcome`.
- **`app` 전용 축 일곱은 적지 않는다** — 하한 미달 2(`floorShortfallState`·`…Reason`) · 3안
  2(`bidPriceMenuState`·`…Reason`) · 신뢰도 2(`confidenceState`·`…Reason`) · `disclosures` 1.
  **셋 다 오늘 커널 입력이 없는 자리다**: 둘은 조립의 상수이고(하한 미달 정책 정본 표 부재 ·
  메뉴 경로 미배선) 하나는 ML 결말의 순함수이며 고지는 열거 전수다. **저장할 관측이 없는 축을
  칸으로 만들면 그 칸은 「그때 이랬다」가 아니라 「그때 코드가 이랬다」를 적는다.** 복원 응답은
  그 일곱을 **라이브와 같은 조립 함수**로 낸다(같은 상수·같은 순함수) — 복원과 라이브가 갈릴
  자리가 없다. 커널 입력이 생기는 slice 가 칸을 더하고, 그때 **지난 행이 비는 것이 옳다**(그
  행은 그 축을 재지 않았다). V31 의 경고(「나중에 더하면 지난 행은 영영 빈다」)는 **재고 있는데
  안 적는 축**에 걸리고 이 일곱은 그 부류가 **아니다**.
  - 걸음 1 의 「오늘 상수인 축도 적는다」는 이 개정이 **대체한다**.
- 그래서 **칸 수는 ≈44** 이고 **DB 에 들어오는 어휘는 전부 도메인 어휘**다.
- **coverage 게이트의 등식을 다시 적는다**: 「응답 칸 집합 ∖ **제외 집합** == 스냅샷 축 집합」.
  제외는 사유를 든 열거다(`ExemptReason` 관례): ⓐ 공고 키 2(스냅샷의 키 칸이다) ⓑ 적재 결과
  2(R-3 — 적는 시점에 모른다) ⓒ 미측정 app 전용 축 7(위). 응답에 칸이 늘면 **제외 사유를 적거나
  칸을 더하지 않고는 초록이 되지 않는다.**

### D-17D-12 배열 칸의 제약 — **닫힌 어휘에는 길이 상한보다 센 것을 건다**

팀장 지시는 「`failedWatchRuleIds`·`disclosures` 배열에 길이 상한 CHECK」였다. 실측하니 **그
전제가 둘 다 어긋난다** — 둘은 사용자 작명이 아니라 **닫힌 어휘**다.

- `failedWatchRuleIds` 의 원소는 `WatchRuleId`(`strategy/.../WatchTypes.kt`, sealed **7**:
  FocusCategory · FocusRegion · ExcludeRegion · RequiredKeyword · ExcludeKeyword · MinBudget ·
  MaxBudget)이고 wire 토큰은 `app/.../http/EditFieldTokens.kt` 의 소진 `when` 이 낸다.
- `disclosures` 는 `BidPriceDisclosure.entries`(enum **4**)다. 그리고 D-17D-1 개정으로 **스냅샷에
  칸이 없다**(미측정 제외 ⓒ).

그래서 **닫힌 어휘 배열에는 포함 CHECK**(`<@ ARRAY[…]::text[]`) + 어휘 등식 test 를 건다 —
길이 상한보다 **엄격히 센** 제약이다(상한은 어휘 밖 문자열을 통과시킨다). 대상:
`verdict_reason_codes` · `unjudged_axes` · `failed_watch_rule_ids` ·
`license_requirement_source_fields`.

**열린 어휘 배열에는 상한을 새로 걸지 않는다.** `license_required_licenses` ·
`license_missing_licenses` 의 원소는 `LicenseName(value: String)`(도메인 상한 없음)이고 원천은
`notice_requirement_row.license_names TEXT[]`(V13 — **원소 길이 상한 없음**,
`cardinality(…) > 0` 짝 CHECK 만)다. 여기에 상한을 걸면 **먹이는 칸보다 센 제약**이 되어
「평가는 성공했는데 스냅샷만 거부되는」 행이 생긴다(R-3 아래에서 조용히 `NOT_RECORDED` 가 된다).
V13 과 **같은 꼴**(원소 비어 있지 않음 + 짝 CHECK)을 쓰고, 이 표가 **새 무경계 표면을 만들지
않는다**(이미 저장된 값의 사본이다)는 사실을 적는다. `license_groups_satisfied`·`…_missing` 은
`RequirementGroupId`(그룹 번호 또는 `Ungrouped`)라 형식 CHECK 로 닫는다.

### D-17D-13 보존 기간은 **이미 정책 값이다**

실측: `workflow/.../retention/RetentionPolicy.kt` 의 `RETENTION_POLICY` 가 전 `Purge` 표에
공통으로 걸리는 effective-dated 정책이다(Initial 90일 → 2026-11-05부터 **365일**, 사용자 결정).
`RetentionPolicyData` 의 생성자·`copy` 가 모듈 `internal` 이라 밖에서 기간을 지어낼 수 없다.
그래서 이 slice 는 **새 정책 값을 두지 않는다** — `Purge(TimeOnly)` 로 등재하면 그 값이 걸린다.
표에 고유한 기간이 필요하다는 근거가 없다(그 축이 생기면 정책에 항목이 아니라 **축**이 하나
늘어야 하고 그것은 별 결정이다).

### D-17D-14 17E 는 **V33** 을 쓴다

이 slice 가 V32 를 쓴다. `migrationOrderGate` 의 등식이 결번을 위반으로 보므로 17E 의 자리는
V33 이고, 그 사이에 다른 레인이 끼면 양쪽이 같은 번호를 쓴다. 착수 실측(병행 레인 11개 전부
마이그레이션 변경 0)과 함께 이 전제를 적어 둔다 — PR 직전에 D-6A1-12 정의대로 재확인한다.

## 계약 갱신 ② — 구현 중 실측이 뒤집은 전제와 신설 파일 (2026-12-04)

### D-17D-15 ② 의 「메모」는 **초안이 아니라 기록**이다 — `bid_draft` 에 메모 칸을 더하지 않는다

설계 노트는 마일스톤의 「초안 금액·과세 구분·**메모**」를 읽고 `bid_draft` 에 메모 열을 더하기로
했다. 실측하니 전제가 어긋난다.

- `BidSubmission.memo`(`bidding/.../BidSubmission.kt`)와 `bid_record.memo`(V21)가 **이미 있다**.
- `BidDraft` 에는 메모 축이 없고 V21 의 `bid_draft` 에도 그 열이 없다.
- 메모를 적는 화면 행위는 **제출 기록**이다(초안은 「담아 둔 금액」이고 진술이 아니다).

그래서 ② 는 **초안의 금액·basis + 기록의 메모·추첨번호·증빙 참조**를 읽는 표면 둘로 선다
(`readBidCaseDraft` · `readBidCaseRecord`). `ALTER TABLE bid_draft ADD COLUMN memo` 는 V32 에서
**빠졌다** — 더하면 같은 사실이 두 표에 살고, 어느 쪽이 화면의 정본인지가 생긴다. `BidDraft.kt`
는 이 slice 가 **건드리지 않는다**(in_scope 의 그 행은 미사용으로 남는다 — 지우지 않고 사유를
여기 적는다).

### D-17D-16 어댑터 패키지를 **새로 만든다** — `adapters.evaluationsnapshot`

in_scope 는 스냅샷 저장소를 `adapters/.../evaluation/` 에 두기로 적었다. 그 패키지의 허용 뿌리
(`source.scoped-allowed-roots.bidvector.adapters.evaluation`)에 `workflow.evaluation` 은 있지만
**`adapters.persistence` 와 `qualification`·`decision` 이 없다** — 스냅샷 저장소는 `ConnectionSource`
(persistence)와 자격·판정 타입을 함께 본다. 기존 뿌리를 넓히면 **평가 어댑터 전체**가 persistence
를 보게 된다(그 패키지에는 공고 조회·후보 스캔·감시 입력이 함께 산다).

그래서 `bidvector.adapters.evaluationsnapshot` 을 신설하고 `source.scoped-packages` 에 등재한 뒤
자기 뿌리를 따로 적는다. **등재하지 않는 것이 게이트 우회**임을 그 자리에 주석으로 적었다.

in_scope 에 다음 둘을 더한다.
- `adapters/src/main/kotlin/bidvector/adapters/evaluationsnapshot/`
- `adapters/src/test/kotlin/bidvector/adapters/evaluationsnapshot/`

### D-17D-17 ④ 의 분류는 **도메인 술어**다 — 정책 값이 아니다

리뷰 §7.5 는 거동만 적는다(「서버가 제안한 값을 보여 주고 사용자가 확인·수정하게 한다」) —
**어느 상태가 진행 중인가**는 적지 않는다. 그래서 그 집합은 이 slice 의 결정이다.

차지하는 다섯: `BID_PLANNED` · `BID_RECORDED` · `AWAITING_OPENING` ·
`OPENED_PROVISIONAL_FIRST` · `UNDER_QUALIFICATION_REVIEW`(투찰에 들어갔고 결과가 확정되지 않았다).
차지하지 않는 아홉 중 둘은 사유가 따로다 — `PRICE_RECEIVED` 는 **아직 내겠다는 뜻이 아니고**,
`OPENED_OUT_OF_RANK` 는 적격심사로 올라갈 길이 없어 **사실상 확정**이다.

`EffectiveDatedPolicy` 로 두지 **않는다**: 이 분류 뒤에는 시행일을 가진 운영자 결정이 없고 상태
기계의 뜻에서 따라온다(`biddableStatuses()` 와 같은 성질). 날짜 축을 가진 결정이 생기는 날 그
slice 가 정책 해소로 바꾼다. 형태는 **소진 `when`** 이다(기본값 `false` 인 집합으로 적으면 새
상태가 조용히 「진행 중 아님」으로 들어간다) + 양쪽 집합 열거 test.

in_scope 에 `bidding/src/main/kotlin/bidvector/bidding/` 을 더한다(앞 판은 `BidDraft.kt` 한 파일만
적었다).

### D-17D-18 그룹 칸에는 형식 CHECK 를 **걸지 않는다** — D-17D-12 의 마지막 문장을 정정한다

D-17D-12 는 `license_groups_satisfied`·`…_missing` 을 「형식 CHECK 로 닫는다」고 적었다. 실측하니
`LmtGrpNo(value: String)` 에 **형식 `require` 가 없다** — 원천(`notice_requirement_row.lmt_grp_no`)
도 임의 문자열이다. 접두사 형식을 강제하면 평가가 받아들인 그룹 번호(예: 공백·한글)를 표가 거부
하고, 그 거부가 R-3 아래에서 조용히 `NOT_RECORDED` 가 된다 — D-17D-12 가 열린 어휘에 상한을
걸지 않기로 한 것과 **같은 사유**다.

그래서 두 칸은 `TEXT[] NOT NULL` 이고 CHECK 가 없다. 「묶이지 않음」과 번호 그룹의 구별은 어댑터
codec 이 **접두사로** 진다(`"G" + value` ↔ `UNGROUPED`) — `LmtGrpNo("UNGROUPED")` 가 표현 가능해서
접두사 없이는 두 값이 한 낱말이 된다. 그 충돌을 `EvaluationSnapshotCodecTest` 가 잠근다.

### 신설 public 표면 전수 (값 획득 축 표 갱신)

| 표면 | 축 | 주체 | 값을 고를 수 있나 |
|---|---|---|---|
| `GET /api/bid-price-requests?noticeNumber=&noticeRound=` | 복원 | 세션 계정 | 공고 키만. 응답은 **얼린 행** |
| `GET /api/bid-price-requests/active-bids-suggestion` | 제안 계수 | 세션 계정 | 없음(입력 0) |
| `GET /api/bid-cases/{caseId}/draft` | 초안 되읽기 | 세션 계정 | 건 id 만 |
| `GET /api/bid-cases/{caseId}/record` | 기록 되읽기 | 세션 계정 | 건 id 만 |
| `GET /api/notices/one?noticeNumber=&noticeRound=` | 공고 단건 | 인증(계정 축 없음) | 공고 키만 |
| 응답 칸 `snapshotRecordState`·`snapshotNotRecordedReason` | 적재 결과 | — | 서버가 정한다 |
| 오류 코드 `EVALUATION_SNAPSHOT_NOT_FOUND` | 404 사유 | — | 서버가 정한다 |
| `BidWorksheetReadPort`(workflow) | 포트 | 계정 첫 인자 | — |
| `EvaluationSnapshotStorePort`(workflow) | 포트 | 계정 첫 인자 | — |
| `BidStateTag.occupiesBidCapacity`(bidding) | 도메인 술어 | — | — |

`GET /api/notices/one` 만 계정 축이 없다 — 공고는 공공 사실이고 검색(`/api/notices`)이 이미 같은
성질이다. 그래서 `AccountScopedRoutes.ROOTS` 에 들지 않는다.

---

## 계약 개정 ③ (걸음 2 구현 중 실측 — 2026-12-04)

### D-17D-19 요청 본문의 **알려지지 않은 키는 400 이 아니라 무시**다 — 우회 5 의 차단면 정정

설계 제안의 우회 표는 우회 5(요청이 스냅샷 값을 실어 와 「그때 이랬다」를 지어냄)의 차단면을
「쓰기 표면이 없다 + 요청 DTO 에 자리 없음 + **알 수 없는 키 400**」으로 적었다. 실측하니 셋째가
없다: 투찰가 요청 본문은 `JsonNode` 로 받고 **읽는 키만 읽는다**(`parseBidPriceNoticeId` ·
`parseCurrentActiveBids`). 알려지지 않은 키는 거부되지 않고 **그냥 지나간다**. 초안 요청 쪽의
「알려진 키 밖은 400」(결정 ③, `BidCaseEndpointTest`)과 **다른 경로**인데 그 성질을 옮겨 적었다.

지어낼 수 없는 방어를 계약에 주장하지 않는다. 실제 차단면은 **값이 스냅샷에 닿는 길이 없다**다:
스냅샷을 짓는 함수는 서버의 run·evaluation·선언 건수·적재 시각만 받고, 본문에서 오는 것은 공고
키와 선언 건수뿐이다(둘 다 운영자가 정하는 것이 설계다). 그래서 잠금을 **거동으로** 둔다 —
스냅샷 어휘를 담은 본문과 깨끗한 본문이 **같은 응답**을 낸다(`BidWorksheetRestoreEndpointTest`
의 「요청 본문에 스냅샷 어휘를 실어도 적힌 스냅샷이 달라지지 않는다」). 본문 키 전수를 400 으로
닫는 것은 이 slice 의 범위가 아니다(투찰가 요청의 기존 거동을 바꾸는 일이고, 그 변경은 모든
클라이언트에 닿는다) — `OPEN-17D-UNKNOWN-KEY-POLICY` 로 넘긴다.

### D-17D-20 되살림은 **effect 가 아니라 순함수 합성**이다

화면이 서버 값을 `useState` + `useEffect` 로 밀어 넣는 꼴은 세 가지를 만든다 — ① 늦게 도착한
읽기가 이미 적은 값을 덮는 순서 의존 ② 그것을 막는 「한 번만」 표식(ref) ③ 렌더 연쇄
(`react-hooks/set-state-in-effect` 가 실제로 붉었다). 그래서 편집본을 `null` 로 두고 **손대지
않은 동안만** 되살림이 보이게 합성한다(`activeBidsEdit ?? 제안값`, `formEdit ?? restoredBidForm(…)`,
`askPrice.data ?? restored.data`). 귀결: 되살림 자리에 effect 가 **하나도 없다**.

### D-17D-21 「초안을 되읽지 못한다」 문면은 **「담아 둔 초안이 없다」**로 바뀐다

앞 판(M17/17A D-2)의 글자는 되읽는 표면이 **없다**는 사실을 말했고, 그 술어는 투찰가 응답의
부재(`price === null`)로 근사했다. 이 slice 가 그 표면을 들이므로 둘 다 바뀐다 — 술어는 **초안
조회의 답**(`draft.data === null`)이고 문면은 「담아 둔 초안이 없습니다 — 금액을 직접 입력해
주십시오」다. 같은 자리의 test 는 지우지 않고 **주장을 옮겼고**, 있는 초안에서 그 문면이 서지
않는 것을 음성 대조로 더했다.

### 신설 파일 ↔ in_scope 대조 (수정 라운드 사각 점검)

| 신설 파일 | in_scope 행 |
|---|---|
| `app/src/test/kotlin/bidvector/app/http/BidWorksheetRestoreEndpointTest.kt` | `app/src/test/kotlin/bidvector/app/` |
| `app/src/test/kotlin/bidvector/app/http/BidPriceRequestKeyEndpointTest.kt`(요청 키 축 분가) | 같은 행 |
| `app/src/test/kotlin/bidvector/app/http/BidPriceEvaluationHarness.kt`(두 class 의 공용 조립) | 같은 행 |
| `web/e2e/journey/worksheet-resume.spec.ts` | `web/e2e/` |
| `bidding/src/main/kotlin/bidvector/bidding/ActiveBidCapacity.kt` | `bidding/src/main/kotlin/bidvector/bidding/` |
| `bidding/src/test/kotlin/bidvector/bidding/ActiveBidCapacityTest.kt` | `bidding/src/test/kotlin/bidvector/bidding/` |
| `adapters/src/{main,test}/.../evaluationsnapshot/**` | 같은 두 행(개정 ②) |
| `app/src/main/kotlin/bidvector/app/http/{BidWorksheetRead,BidPriceRestore,SingleNotice}Controller.kt` | `app/src/main/kotlin/bidvector/app/http/` |
| `app/src/main/kotlin/bidvector/app/wiring/{BidWorksheetQuery,SingleNoticeQuery}.kt` | `app/src/main/kotlin/bidvector/app/wiring/` |
| `web/e2e/harness/fixtures/notice-list.json` 의 여섯째 공고 | **`web/e2e/` 밖이다** — 아래 한 줄을 in_scope 에 더한다 |

`web/e2e/harness/fixtures/notice-list.json` 을 in_scope 에 더한다: 완료 조건 4 의 여정이 자기
공고를 가져야 하고(다른 여정이 민 상태에서 출발할 수 없다), 그 씨앗은 하네스 fixture 에 산다.

## 개정 ④ (2026-12-04) — 전건 게이트가 고친 설계 넷과 신설 파일 셋

전건 `check` 가 **구성이 강제하는 자리 넷**을 드러냈다. 넷 다 「게이트를 피하는 등재」가 아니라
**설계를 고친 것**이고, 장부에 더한 줄은 전부 게이트가 낸 실측이다.

### D-17D-22 ML 미가용 사유의 **저장 어휘 소유자는 스냅샷 타입**이다

처음 판은 어댑터가 자기 매핑표(`MlUnavailableReasonCodec`)를 들었다. 그 표는 `adapters.ml` 의
같은 표와 **축어 쌍둥이**이고(cpd 가 13 줄·80 토큰으로 잡았다), 두 패키지는 `source.scoped-allowed-roots`
가 서로를 가려 한쪽에서 다른 쪽을 쓸 수 없다 — **공유로 해결되지 않는 중복**이다. 고친 방향은
어휘를 한 층 올리는 것이다: `SnapshotMlUnavailableReason`(열거)을 `workflow` 에 두고 소진 `when`
하나가 도메인 sealed 를 그리로 옮긴다. 귀결 셋 — ① 어댑터에 매핑표가 **없다**(쓰기는 `name`,
읽기는 `valueOf`) ② 손으로 적던 역함수가 사라졌다 ③ 응답 조립도 같은 `name` 을 싣는다. 세
어휘가 하나가 됐고, 그 등식은 `SnapshotRendersLikeLiveResponseTest` 의 「표시 어휘와 얼린 어휘가
전수에서 같다」가 잰다(sealed 하위 타입 전수에서 뽑으므로 손으로 적은 기댓값이 없다).

### D-17D-23 기초금액 칸은 **살아 있는 조립과 복원이 같은 함수**를 쓴다

두 벌이었고 cpd 가 8 줄·66 토큰으로 잡았다. 칸 이름 여섯을 두 자리에 적으면 칸이 하나 늘 때
한쪽만 고쳐지고, 그 어긋남은 「복원 화면이 그때와 다르다」로만 드러난다 — 피복 게이트가 잡기는
하지만 **애초에 갈릴 수 없게** 두는 편이 낫다. 해석 라벨만 인자로 받는다(살아 있는 쪽은
`ResolvedBaseAmount` 에서, 복원 쪽은 얼린 열거의 `name` 에서). 그 둘이 같은 낱말이라는 것도
계수 등식으로 잠갔다(`기초금액 해석 어휘가 도메인 갈래 수와 같다`) — 소진 `when` 은 새 갈래를
**어딘가로** 보내라고만 요구하므로 이미 있는 값에 접어 넣는 편집이 컴파일을 지난다.

### D-17D-24 얼린 하한율은 **원값 획득 장부에 등재된다**(16 줄)

`FloorTrustGateTest` 의 두 축(ⓑ 획득 쌍 · ⓑ′ 멤버 접근 쌍)이 신설 관측 **10 과 6** 을 냈고
낡은 허용은 **0** 이었다. 등재가 옳은 이유: 스냅샷은 게시 하한 **원값과 DEC-10 판정을 한 묶음
(`SnapshotFloorRateAxes`)으로** 들고, 그래서 「원값만 들고 판정을 잃는」 꼴이 구성상 생기지 않는다.
열 중 여섯은 `data class` 가 내는 접근자·`equals`·`hashCode` 다 — 장부가 **census** 라서 그것도
센다. 줄은 손으로 적지 않고 게이트 출력에서 옮겼다.

### D-17D-25 `kotlin.comparisons` 를 `workflow` 바깥 참조 집합에 등재한다

`TransportSurfaceGateTest` 는 모듈별 바깥 참조 패키지의 **양방향 등식**이다. 그룹 라벨 정렬의
`compareBy` 가 그 패키지를 들여왔다. 같은 축의 `sortedBy` 두 자리는 **걷어냈다** — 그쪽은 stdlib
(`Comparisons.kt`)에 귀속되는 합성 비교자 클래스를 내고, `jarContentGate`·`packageOwnershipGate`
가 「게이트를 통과한 소스가 아니다」로 막는다. 열거는 자연 순서가 ordinal 이라 `sorted()` 로 족하다.

### 신설 파일 셋 ↔ in_scope (수정 라운드 사각 재점검)

| 신설 파일 | in_scope 행 | 왜 생겼나 |
|---|---|---|
| `adapters/src/main/kotlin/bidvector/adapters/evaluationsnapshot/SequentialColumnWriter.kt` | `adapters/src/main/kotlin/bidvector/adapters/evaluationsnapshot/` (개정 ②) | 바인더가 함수 14 개로 detekt 한도(11)를 넘었다. 쪼갠 축은 **칸 기계 ↔ 어휘 매핑**이다 |
| `workflow/src/main/kotlin/bidvector/workflow/evaluation/EvaluationSnapshotLadderProjection.kt` | `workflow/src/main/kotlin/bidvector/workflow/evaluation/` | 한 파일에 투영 14 개로 같은 한도를 넘었다. 쪼갠 축은 **사다리 자신의 결과 ↔ 함께 얼리는 사실** |
| `workflow/src/main/kotlin/bidvector/workflow/evaluation/EvaluationSnapshotFactProjection.kt` | 같은 행 | 위와 같은 쪼개기의 나머지 반 |

셋 다 **기존 in_scope 행 안**이다 — 이 개정이 in_scope 를 넓히지 않는다.

### 측정 규율 하나 (이 라운드의 실수)

`:app:test` 가 도는 **중에** `config/quality/architecture-policy.properties` 를 고쳤다. 게이트 test 는
그 파일을 **실행 시점에** 읽으므로 그 라운드의 게이트 결과는 반쪽 상태를 읽은 것이고 측정으로
쓸 수 없다. 이 slice 의 게이트 실측은 **그 뒤 라운드**의 것이다(장부를 고치는 라운드와 재는
라운드를 겹치지 않는다).

## 계약 갱신 ⑤ — 첫 실제 DB 왕복과 두 층 등식이 강제한 것

`:adapters:test`(Testcontainers)가 이 slice 에서 **처음 끝까지 돌았다**. 메모리 이중체만 지나던
자리가 표를 만나면서 계약의 전제 하나가 뒤집혔고, 게이트 하나가 in_scope 를 한 줄 넓히게 했다.

### D-17D-26 이르른 평가는 점수 칸을 **들 수 없다** — 표가 옳고 fixture 가 틀렸다

**실측.** 투영이 점수를 내는 자리는 탈락 사유 **둘**뿐이다(`snapshotScorePairOf` — 일치 점수
미달 · 확률 점수 미달). 그런데 fixture 의 이르른 평가는 「nullable 칸을 전부 채운다」며 점수를
들고 있었고, V32 의 짝 둘(`…_reached_has_no_drop_detail` · `…_score_reason_pair`)이 그 행을
거부했다 — 적재가 `Failed` 가 되어 왕복 test 다섯이 함께 붉었다.

**처분.** 표를 고치지 않는다. **「전부 채운 한 행」이라는 것이 애초에 없다** — 표의 짝들이 칸을
결말로 **분할**하므로 이르른 모양과 탈락 모양은 서로 다른 칸 집합을 든다. fixture 의 그 주장을
걷고, 점수 칸을 **드는** 모양(점수 문턱 탈락)을 fixture 로 더해 그 두 열과 두 짝의 **참 쪽**을
잰다. 그 전에는 점수 칸의 왕복을 **아무 행도 재지 않았다**(거짓 쪽만 재는 게이트는 그 제약을
지우는 편집을 통과시킨다).

### D-17D-27 R-3 의 방어가 어댑터 층에 **없었다**

적재 실패를 `Failed` 로 돌려주는 규약은 app 층 메모리 이중체만 지고 있었다. 표가 거부하는
조합(ML 짝 위반 — Kotlin 타입은 두 칸을 따로 들어 그 조합을 **만들 수 있다**)을 넣어 결과 값과
행 수 불변을 함께 재는 test 를 어댑터 층에 더한다.

### D-17D-28 허용 뿌리는 **두 층에 함께** 등재한다 — in_scope 한 줄 확장

새 adapters 패키지를 이름 층(정책 `source.scoped-allowed-roots.<축>`)에만 등재했고 바이트코드 층
목록이 없었다. 두 층은 **집합 등식**이라 그것만으로 붉는다(`ScopedAllowedRootsParityTest`) —
새 축을 선언할 자리는 그 레지스트리뿐이다.

**in_scope 에 다음을 더한다** — `adapters/src/test/kotlin/bidvector/adapters/architecture/ScopedAllowedRoots.kt`.
그 파일에 더하는 것은 **별칭 import 한 줄과 표 한 줄**(식이 아니라 심볼 하나 — 그 등식이 값 식
메꾸기도 막는다)이고 게이트의 술어는 바꾸지 않는다. 축 자신의 dependency test 는 기존 in_scope 행
(`adapters/src/test/.../evaluationsnapshot/`) 안이다.

**정책 한 줄을 실측으로 좁혔다.** 처음 판은 `bidvector.decision` 을 담고 있었는데 컴파일된 이
패키지의 상수 풀에는 그 뿌리가 **없다**(하한율 신뢰 갈래를 스냅샷이 열거로 얼려 받으므로 투영이
`workflow` 에서 끝난다). 두 층 모두 **여덟 뿌리**다. 넓은 쪽이 조용히 남는 것이 그 등식이 막으려는
바로 그 꼴이라 좁혔다.

### 신설 파일 ↔ in_scope (수정 라운드 사각 재점검)

| 신설 파일 | in_scope 행 |
|---|---|
| `adapters/src/test/.../evaluationsnapshot/EvaluationSnapshotAdapterDependencyTest.kt` | 기존 행 안 |
| `adapters/src/test/.../retention/RetentionSeedEvaluationSnapshot.kt` | 기존 행 안(보존 분류) |

둘째 파일이 **따로 사는 이유는 크기 게이트다** — 보존 fixture 는 착수 base 에서 이미 **499/500**
이었고(여러 레인이 함께 만지는 공유 파일이다) 표 하나의 seed 를 그 안에 적으면 517 이 됐다.
표 하나의 모양과 그 모양의 **사유**가 한자리에 있는 편이 읽기에도 낫다. 공유 파일에 남는 것은
참조 한 줄이고, 그래서 그 파일은 **500** 이다(한도는 넘기지 않지만 여유가 0 이라는 사실을 적어
둔다 — 다음 레인의 한 줄이 그 게이트를 붉힌다).

---

## 계약 갱신 ⑥ — r1 수정 라운드 (codex r1 · code-review r1, 2026-12-04)

리뷰 둘의 finding 을 **전제부터 실측**해 처분했다. 아래는 계약을 움직인 것만 적는다(처분 전수는
`commands.md` 의 표가 든다).

### D-17D-29 금액 칸에는 **상한이 있다** — 문서와 서버가 같은 수를 든다

**실측.** 선언 금액 네 자리(제출·초안·전략 예산 둘)는 하한만 보고 상한을 보지 않았다. `Long` 의
전 범위가 통과하므로 2^53 을 넘는 수를 받을 수 있고, 출하 web 은 그 수를 JSON 수로 왕복한다 —
**적은 금액과 보이는 금액이 갈리고 그 갈림을 서버가 만든다.**

**처분.** 안전 정수 아래의 상한 하나(`MAX_AMOUNT_WON` = 1 천조)를 서버가 들고, 문서의 금액 칸
전부가 같은 `maximum` 을 든다. 등식은 **문서에서 금액 칸을 찾아서** 비교한다(자리 수를 손으로
적지 않는다) — 상한 없는 금액 칸이 새로 생기면 `distinct` 가 `null` 을 함께 들어 붉는다.
**wire 를 문자열로 바꾸지 않는다**(팀장 지시) — 그 교체는 생성 타입·화면·DB 왕복을 함께 움직이고
이 slice 의 범위 밖이다.

**이 상한은 17D 표면 밖 네 operation 의 입력을 좁힌다 — 이미 받던 값이 이제 400 이 된다**(cr r2
L-6). `requiredLong(key, minimum, maximum)` 의 호출자는 초안·제출함·사업능력·전략 예산 넷이고 17D 는
그 호출을 하나도 더하지 않는다. 상한을 **필수 인자**로 둔 것은 의도다(기본값은 잊히는 통로다) —
대가로 네 operation 이 함께 좁아진다. 1 천조를 넘는 금액은 그 자리들에서 **지금까지 통과했고 앞으로
400 이다**. 문서의 금액 칸 전수가 같은 커밋에서 같은 `maximum` 을 들었으므로 계약과 구현은 어긋나지
않는다.

**상한은 이미 적힌 행을 묶지 않는다 — 그 자리는 OPEN 이다**(codex r2 R2 · `OPEN-17D-AMOUNT-CAP-EXISTING-ROWS`).
상한은 `requiredLong` 을 지나는 새 쓰기에만 서고, 표의 CHECK 상한은 2^63−1 이다. **DB CHECK 를
더하지 않는다**(팀장 처분) — 기존 행을 검사하는 마이그레이션과 위반 행의 처분 결정이 필요하고 그것은
이 slice 밖이다. 대신 읽는 쪽이 세 값을 든다(표시 불가 · 전송 불가 · 정상).

### D-17D-30 **판정을 낸 정책의 version** 둘을 얼린다 — 열 넷, CHECK 53

**실측 넷.** ① 면허 축은 같은 사실을 이미 적는다(`license_policy_source`·`_effective_from`) — 이
표의 관례가 그것이고 세 축 가운데 둘만 빠져 있었다. ② 두 정책 표는 오늘 항목이 하나뿐이라
(`EffectiveFrom.Initial`) 값이 상수다 — 그래서 면허 짝의 선례가 말하는 바가 분명하다: 항목이
늘어난 **뒤에** 적기 시작하면 그 이전 행들은 영영 식별할 수 없다. ③ 사다리 version 은 **알림
payload 가 이미 싣는다**(D-6F10-19 재현 등식) — 이 표가 빼면 그 등식의 입력이 반쪽이다.
④ 값은 둘 다 요청이 실어 올 자리가 **없다**: 하한 쪽은 요청 묶음이 나르는 해소 결과의 version,
사다리 쪽은 커널이 쓰는 같은 `val` 이다.

**공고의 판은 열을 더하지 않는다.** in_scope 안에서 그 값을 얻는 길은 `NoticeSnapshotQueryPort` 의
**둘째 읽기**뿐이고(평가 경로의 `Notice` 에 revision 칸이 없다), 그 값은 「얼리는 순간의 판」이라
**평가가 읽은 판과 어긋날 수 있다** — 식별 칸이 어긋나면 없는 것보다 나쁘다. 대신 화면이 이미 쥔
두 값으로 가른다(얼린 응답의 공고 상태·기초금액 ↔ 지금 공고의 같은 두 칸). 한계는
`OPEN-17D-FROZEN-NOTICE-EDITION` 으로 등재한다 — 마감·제목만 바뀐 정정은 그 두 축에 걸리지 않는다.

### D-17D-31 되살림은 **재평가 경로를 덮지 않는다**

**실측.** 출하 코드에 `ReceivePriceMenu` 를 내는 자리가 **없다**(scope 의 out_of_scope 그대로) —
평가를 받은 건은 `WATCHING` 에 머문다. 다음 행동 표는 그 상태를 **값 없이는** 요청 상태로 두므로,
되살린 값을 「보유」로 접으면 그 요청 걸음이 사라진다: 지난 시각의 건수로 계산된 판정 위에서
다시 물을 길이 없어진다. 자리를 되살리고 여정이 **계수 0**(POST 가 나가지 않는다)과 함께 잠근다.

### D-17D-32 탈락 짝 CHECK 는 **칸마다** 등식이다

한 등식에 `AND` 로 묶으면 `REACHED` 행에서 왼쪽이 거짓이라 **한쪽만 있는 행이 통과한다**. 칸마다
등식을 세운다. 회귀 test 는 적법한 행을 카탈로그 순서로 복제하면서 한 칸만 바꿔치우고(둘 다 거부),
**바꿔치우지 않은 복제가 적히는지**로 기구 자체를 증인 세운다.

### D-17D-33 감시 규칙 배열의 정렬 축은 **응답의 축**이다

**실측: 걸린 규칙은 하나다.** `WatchRules.evaluate` 는 제외 규칙 둘이 동시에 매치해도
`Rejected(setOf(먼저인 규칙))` 으로 첫 축만 싣는다(D-9 의 결정 — 「부분집합이면 된다」). 그래서
「규칙 둘인 행의 순서가 갈리는가」는 오늘 **닿지 않는 자리**다. 그런데도 두 자리의 정렬 축이
달랐다 — 살아 있는 쪽은 토큰 낱말, 얼린 쪽은 **열거 순서**. D-9 가 전체 집합으로 바뀌는 날 복원
응답이 「순서만 다른 같은 집합」을 내고 객체 등식이 깨진다. 얼린 쪽을 응답의 축으로 옮기고, 두
어휘의 **낱말 집합 등식**으로 그 전제를 잠근다(같은 낱말을 같은 축으로 정렬하면 어떤 부분집합에서도
같다). 감시 거절 갈래 자체도 피복 등식에 더했다 — 앞 판 세 갈래에서는 그 칸이 양쪽 모두 빈
목록이어서 **공허하게** 지났다.

### D-17D-34 시계는 **요청당 한 번** 읽는다

`evaluated_at` 이 알림함 쓰기 **뒤**의 셋째 `clock.now()` 였다 — 「평가의 시계」라는 열 뜻과
어긋나고 고정 시계 test 가 그 차를 가린다. 요청 묶음이 시각을 나르고 정책 해소·알림함 기록·
스냅샷이 **같은 값**을 쓴다.

### 계정 단독 index 를 **지운다** — 등재 주석이 거짓이었다

`evaluation_snapshot_account_idx` 는 복원 index 의 진 prefix 이고, btree 는 **선두 열만의 술어**로도
탐색한다. 「복원 index 는 공고 키까지 묶여 있어 계정만으로 지우는 질의가 전체 스캔을 탄다」는 앞
판의 등재 사유는 Postgres 에서 거짓이다. 17E 탈퇴 파기는 복원 index 를 탄다.

### 신설 public 표면 (값 획득 축 갱신)

| 표면 | 모듈 | wire 입력으로 값을 넣을 수 있는가 |
|---|---|---|
| `MAX_AMOUNT_WON` (상수) | `app.http` | **아니다** — 서버 상수이고 요청은 이 수를 바꿀 칸이 없다 |
| `requiredLong(key, minimum, maximum)` 의 `maximum` 인자 | `app.http` | 아니다 — 호출부 넷이 전부 상수를 준다(기본값 없음이 그 강제다) |
| `SnapshotFloorRateAxes.policyVersion` | `workflow` | 아니다 — 요청 묶음이 나르는 **해소 결과**의 version |
| `EvaluationSnapshot.ladderPolicyVersion` | `workflow` | 아니다 — 커널이 쓰는 같은 `val` 참조 |
| `floor_policy_source`·`_effective_from`·`ladder_policy_source`·`_effective_from` (열) | DB | 아니다 — 열 단위 `GRANT INSERT` 안이지만 값의 출처가 위 둘이다 |
| `SavedBidView` · `BID_FIELD_LABEL` (web) | `web/src/screens` | 해당 없음(브라우저 안 표시 전용, 서버에 닿지 않는다) |

**신설 파일 0** — `git diff --name-status <판정 SHA>..HEAD --diff-filter=A` 가 빈 출력이다. 이
라운드가 만진 경로 전부가 기존 in_scope 행 안이다(수정 라운드 사각 점검).

### 하네스 레인 변경 — 한 줄 넓힘을 등재한다

`config/quality/architecture-policy.properties` 의 `app.assembly.tier2.allowed-packages` 에
`bidvector.bidding` 을 더했다. 이것은 **등재가 아니라 넓힘**이다 — tier2 전체가 그 도메인 패키지를
이름으로 받게 된다(cr r1 L-6 의 지적이 옳다). 받아들이는 근거: 그 목록은 이미 도메인 모듈 다섯을
통째로 담고 있고(`strategy`·`sharedkernel`·`procurement`·`decision`·`qualification`), tier2 의 뜻이
「use case·포트 인터페이스·**도메인 값**」이다. `bidding` 은 그 여섯째 도메인 모듈이고 ② 층이
받는 것은 그 값 타입과 술어(`occupiesBidCapacity`)다. 게이트의 **술어는 바꾸지 않았다** — 좁은
축(클래스 이름 단위)으로 받을 자리가 이 게이트에 없고, 그 자리를 만드는 것은 게이트 술어 변경이다.

## 계약 갱신 ⑦ — r1 수정 라운드의 둘째 입력 (verifier r1, 2026-12-05)

verifier 가 낸 열한 finding 도 **전제부터 실측**해 처분했다(처분 전수는 `commands.md` 의 표).
계약을 움직인 것은 둘이다.

### D-17D-35 공고 **판 번호**를 얼린다 — 포트가 공고와 함께 내는 봉투로

**실측.** D-17D-1 은 「공고 **판 번호**와 **상태**는 값으로 얼린다」를 적었고 표에는 상태만
있었다(vr r1 F-7). 앞 라운드가 그 자리를 OPEN 으로 둔 사유는 「판 번호를 얻는 길이 둘째 읽기뿐이고
그 수는 평가가 본 판과 어긋날 수 있다」였다. **그 사유가 실측에서 깨졌다**: 평가 경로의 공고 읽기는
이미 같은 행에서 `notice.revision` 을 **읽고 버린다**(`NOTICE_COLUMNS` 에 그 열이 있고 행 매퍼가
읽는다 — 버리는 자리는 `Notice` 복원이다).

**처분.** 포트가 공고와 판 번호를 함께 내고(`NoticeByIdPort.find` → `NoticeEdition`) 표가 그 수를
`notice_revision_number` 로 얼린다. 그래서 「평가가 읽은 판」과 「얼린 판」이 **같은 읽기**에서 온다.

- **`Notice` 에 칸을 더하지 않는다.** 더하면 커널의 모든 공고 값이 「몇 번째 판인가」를 나르고 판정
  규칙이 그 수를 볼 수 있게 된다 — 판정은 판 번호를 쓰지 않는다. 봉투는 **포트의 반환 타입**이다.
- **wire 는 넓히지 않는다.** 화면이 「그 사이 개정됐는가」를 이 수로 가르려면 **지금의 판 번호**도
  필요하고, 그 값을 내는 자리는 검색과 공유하는 `NoticeSummary` 다(D-17D-5 가 그 스키마를 「그대로」
  로 고른 이유 — 넓히면 목록 응답 전체가 함께 바뀐다). 복원 응답만 넓히면 라이브 응답과 칸 집합이
  갈려 D-17D-3 의 등식이 깨진다. 그래서 화면 대조 축은 상태·기초금액 둘로 **둔다**.
- **증인은 등식이 아니다.** 이 칸은 wire 에 닿지 않으므로 복원 등식이 지나가지 못한다(스냅샷에서
  읽어 스냅샷으로 되돌리니 출처가 틀려도 선다 — H4 의 정책 version 과 같은 부류다). 증인 둘:
  묶음이 든 수가 포트가 낸 수와 같다(단위) · 적힌 행의 수가 포트가 낸 수와 같다(HTTP 한 바퀴).
  이중체는 **공고마다 다른 수**를 내고 `1` 을 기본값으로 쓰지 않는다.
- **in_scope 한 줄 확장**: `adapters/src/main/kotlin/bidvector/adapters/evaluation/JdbcNoticeById.kt`.
  포트의 반환 타입이 바뀌면 그 production 구현이 함께 바뀌어야 한다 — 그 파일을 빼면 계약이
  「컴파일되지 않는 범위」가 된다(D-17D-28 과 같은 꼴의 확장이다).
- `OPEN-17D-FROZEN-NOTICE-EDITION` 은 **좁아진다** — 남는 것은 「화면이 그 축으로 대조하지 못한다」
  하나다(얼리는 쪽은 닫혔다).

### D-17D-36 D-17D-10 의 두 문장을 정정한다 — **제안값은 미리 채우고 `countedStates` 는 내지 않는다**

**실측.** D-17D-10 은 ⓐ 「응답이 센 상태 집합(`countedStates`)을 같이 낸다」와 ⓑ 「서버가 선언을
대신하지 않는다」를 적었다. 구현은 ⓐ 를 내지 않고(`suggestedActiveBids` 하나다) 제안값을 입력 칸에
**미리 채운다** — 손대지 않으면 그 수가 선언으로 나간다(vr r1 F-3).

**처분 — 구현이 옳다. 계약 문면을 고친다.**
- ⓑ 의 참뜻은 **선언의 소유자가 요청 본문의 값**이라는 것이고 그것은 그대로다: 운영자가 칸을 고치면
  그 값이 나간다(WM4·WM6 변이가 두 방향을 잠근다). 칸을 비워 두는 대안은 운영자가 **매번 자기 건수를
  세게** 만들고(리뷰 §7.5 가 없애려 한 수고가 그것이다) 세다 틀린 수가 역시 선언으로 나간다.
  제안값의 원천은 바로 그 계정의 건 목록이므로 비운 칸보다 정확하다.
- ⓐ 는 **철회한다.** 그 칸의 목적은 「수를 확인할 근거」인데 그 근거는 화면에 **이미 목록으로** 있다
  (투찰함이 진행 중 건을 행으로 보여 준다). 칸을 더하면 상태 어휘를 운영자 문구로 번역하는 표면이
  하나 더 생기고, 그것은 D-17D-1 개정이 「wire 라벨을 DB 에 넣지 않는다」로 줄인 바로 그 종류의
  중복이다.
- 대신 **거동을 test 가 잠근다**: 「실투찰만 센다」(신설 — 페이퍼 건의 초안이 수를 늘리지 않고, 같은
  걸음이 실투찰 건에서는 늘린다) · 「담기만 한 건은 세지 않는다」·「초안을 담으면 늘어난다」(기존) ·
  「미리 채운 값이 손대지 않으면 그대로 나간다」(WM6 변이가 RED).
- **알려진 제한**: 얼린 `current_active_bids` 는 **그 요청이 선언한 수**이고, 표는 그것이 제안값과
  같았는지 고친 값인지 가르지 않는다. 가르려면 제안값도 칸으로 얼려야 한다 — 그 수는 「그때 서버가
  센 수」라 관측이 맞지만 응답에 없는 축을 칸으로 만드는 결정이라 이 라운드에 넣지 않는다.

### 그 밖에 계약 문면을 고친 자리

- **D-17D-30 의 제목이 든 「CHECK 53」은 낡았다** — 이 라운드가 넷(열린 어휘 배열의 원소 짝)과
  하나(판 번호)를 더했다. **수를 문면에 다시 적지 않는다**: 어휘 CHECK 의 자리 집합은 카탈로그가
  내고(F-1) 배열 원소 제약은 카탈로그의 배열 열 전수에 걸린다(F-6) — 세는 자리는 test 다.
- **rollback §2 의 「되살림 표면 셋이 404」는 「평가 스냅샷 GET 하나가 500」으로 정정했다**(F-9).
- **`milestone-17.md` 결과 문단의 「DELETE 를 막으면 보존 파기가 선다」는 오기**였다(F-9).
- **인용한 결정 ID 열두 자리가 다른 결정을 가리켰다**(F-8) — V32 주석은 첫 적용 뒤 checksum 으로
  굳으므로 적용 전인 이 라운드에서 고쳤다. 전부 **존재하는** ID 라서 「ID 가 있는가」를 재는 게이트로는
  잡히지 않는다(그래서 그 게이트를 짓지 않았다 — 내용 대조만이 잡는다).

### 신설 public 표면 (값 획득 축 — ⑦ 분)

| 표면 | 모듈 | wire 입력으로 값을 넣을 수 있는가 |
|---|---|---|
| `NoticeEdition(notice, revisionNumber)` | `workflow` | **아니다** — 어댑터가 DB 행에서 짓고 요청에 그 칸이 없다. `init` 가 1 미만을 거부한다 |
| `NoticeByIdPort.find` 의 반환 타입 변경 | `workflow` | 아니다 — 같은 질의의 반환 폭만 넓다 |
| `BidPriceRequestRun.noticeRevisionNumber` | `app.wiring` | 아니다 — 포트가 낸 수를 그대로 든다 |
| `EvaluationSnapshot.noticeRevisionNumber` | `workflow` | 아니다 — 위의 수를 그대로 얼린다 |
| `notice_revision_number` (열) | DB | 아니다 — 열 단위 `GRANT INSERT` 안이지만 값의 출처가 위 사슬이다 |
| `InMemoryEvaluationSnapshotStore.onlyStored()` (test) | `app` test | 해당 없음(이중체의 읽기 하나, 출하 조립에 없다) |
| `MutableNoticeByIdPort.revisionNumber` (test) | `app` test | 해당 없음 |

**신설 파일 0** — `git diff --name-status <판정 SHA>..HEAD --diff-filter=A` 가 빈 출력이다(⑦ 분도
기존 in_scope 행 안이고, 넓힌 한 줄은 **기존 파일**을 범위에 넣는 것이다).

## 계약 갱신 ⑧ — 전건이 드러낸 여섯 (vr r1 수정 라운드의 측정, 2026-12-05)

수정 여섯은 **거동을 바꾸지 않는다** — 새 열·새 제약이 민 **등재와 한도**를 따라간 것이다. 계약이
움직인 자리는 아래 둘이고 나머지는 commands.md 가 든다.

### 하네스 레인 변경 — 타입 하나 등재

`config/quality/architecture-policy.properties` 의 `app.assembly.tier2.allowed-workflow-types` 에
`bidvector.workflow.evaluation.NoticeEdition` 을 더했다. ⑥ 의 `bidvector.bidding` 과 **다른
종류**다 — 그것은 패키지 넓힘이고 이것은 **타입 하나의 등재**다(목록이 타입 이름을 든다). 그 목록의
집합 등식 test 가 관측과 목록을 맞대므로 **죽은 항목이 남지 않는다**: 이 타입의 참조가 사라지는 날
그 test 가 붉는다.

### 등재 두 자리 — CHECK 53 → 58 · 열 하나

`CleanMigrationCheckTest`(표별 CHECK 수) · `EvaluationSnapshotColumnSpecs`(열 존재·타입·NOT NULL)는
표의 모양을 **두 번째로 선언**하는 자리다. 내역: 배열 원소 제약 **넷**(F-6) + 판 번호 하한 **하나**
(F-7) = 5. 이 표의 제약 **분해는 적지 않는다**(cr r1 L-3 의 처분 — 합만 등재하고 분해는 등식 자신이
잰다).

### 그 밖에 이 라운드가 고친 것 (계약 문면 밖)

보존 seed 가 새 NOT NULL 열을 든다(전건 실패 ≈66 의 유일한 원인) · 조합 경계 게이트가 **주석의
정규화 이름**을 참조로 읽는다는 실측과 그에 따른 주석 수정 · 51 줄 fixture 를 축별 helper 로(한도
상향 없이, 그 파일의 관례) · 증인 둘의 사본을 helper 로 걷어 중복 래칫을 한도에 둔다(132/132).

### in_scope 대조 — 선언 밖에서 바뀐 파일 **둘**을 등재한다

`git diff --name-only <base>..HEAD` 를 in_scope 접두사 집합과 대조해 **기계로** 셌다(수정 라운드
사각 점검의 본래 꼴 — 신설 파일만 보면 **고친** 파일이 빠진다). 변경 95 가운데 선언 밖이 **둘**이었다.

| 파일 | 왜 밖에 있었나 | 처분 |
|---|---|---|
| `adapters/.../evaluation/JdbcNoticeById.kt` | 개정 ② 가 그 **디렉터리**를 `evaluationsnapshot/` 로 바꿔 적으면서 단건 조회 구현이 선언 밖으로 떨어졌다. ⑦ 이 「한 줄 확장」을 **문면에만** 적고 목록을 고치지 않았다 | 목록에 **파일로** 등재(디렉터리 전체를 넓히지 않는다 — 그 패키지의 다른 파일은 이 slice 가 만지지 않는다) |
| `adapters/.../architecture/ScopedAllowedRoots.kt` | 개정 ⑤ 의 「허용 뿌리의 두 층」 수정이 만진 자리인데 어느 개정도 등재하지 않았다 | 같은 꼴로 **파일로** 등재 |

둘 다 **거동 변경이 아니다**(앞은 포트 반환 타입의 구현, 뒤는 두 층 등식 test 의 레지스트리).
clean-tree 게이트는 이 등재 뒤 목록 전수로 다시 돌렸다.

### 신설 OPEN 하나

`OPEN-17D-EVALUATION-RETRY-DUPLICATE`(codex r1 H3 의 처분 — 근거 있는 거부 + 장부). 사유 넷과
「열리는 날 = 스냅샷 행을 세는 축이 생기는 날」은 그 행과 commands.md 「H3 의 처분」이 든다.

## 계약 갱신 ⑨ — r2 수정 라운드 (codex r2 · code-review r2, 2026-12-05)

이 라운드가 움직인 것은 **읽는 쪽의 세 값·네 값**과 **되돌림 SQL 의 출처**다. 쓰기 경로와 표의 모양은
그대로다(V32 는 주석 한 자리만 고쳤다 — 적용 전이라 고칠 수 있는 마지막 자리다).

### in_scope 대조 — 선언 밖에서 바뀐 파일 **둘**을 등재한다

`web/src/display/moneyDisplay.ts` 와 그 짝 test. 금액을 「그릴 수 있는가」로 접는 함수가 표시층에
들어가야 하는데(화면이 `toLocaleString` 을 직접 부르던 자리를 걷는다) 선언은 `web/src/screens/` 까지만
들고 있었다. **디렉터리가 아니라 파일로** 등재한다 — 그 디렉터리의 다른 표시 함수는 이 slice 가
만지지 않는다(⑧ 의 두 등재와 같은 꼴).

### 되돌림 SQL 의 출처가 바뀐다 — 손으로 적지 않고 V32 에서 도출한다

`rollback.md` §2 의 `DROP` 목록은 V32 의 `CREATE` 문에서 뽑는다(명령을 그 자리에 적었다). 앞 판은
손으로 적었고, 같은 라운드가 계정 단독 index 를 걷자(cr r1 L-2) 목록에만 남아 **되돌림이 첫 실패에서
멈추는** SQL 이 되었다(codex r2 R4 — 음성 대조로 exit 3 과 「표가 남는다」를 실측했다).

### 신설 OPEN 하나

`OPEN-17D-AMOUNT-CAP-EXISTING-ROWS`(codex r2 R2 의 처분 — DB CHECK 거부 + 장부). 상한은 새 쓰기만
묶고 이미 적힌 행은 묶지 않는다. **오늘 그런 행이 있는지는 재지 않았다**: 운영 DB 통로(`prod.env` 를
읽는 compose config)가 이 레인의 권한 밖이고 — 시도했고 거부됐다 — 그 측정 없이도 방어는 서야 한다
(상한은 어제까지의 쓰기를 보증하지 않는다). 계수가 필요해지는 자리는 **DB CHECK 를 넣는 slice** 이고
그때 운영자 통로로 센다.

### 금액 표시의 축이 하나 늘었다 — 통화

`savedAmountDisplayOf` 는 크기와 **통화** 둘을 본다(cr r2 L-3 의 처분). 칸 이름이 「원」인 자리에 다른
통화의 수를 그리는 것은 거짓 진술이고, 그 판단은 금액의 단위를 추측하지 않는다는 도메인 규율과 같은
자리다. 계약의 통화 어휘가 늘어나는 날 이 함수가 그 자리를 든다.

## 계약 갱신 ⑩ — 마무리 라운드 (verifier r2, 2026-12-05)

이 라운드가 움직인 것은 **측정의 자리** 둘과 **문서가 든 수** 하나다. 표·계약·응답 꼴은 그대로다.

### 되돌림 문서는 제약 수를 들지 않는다

`rollback.md` §2 가 「제약 20 여 개」를 손으로 들고 있었다(vr r2-F1 의 둘째 반쪽 — 첫 반쪽인 없는
index DROP 은 codex r2 R4 처분이 이미 걷었다). 그 수는 V32 가 개정될 때마다 바뀌므로 문서에서 걷고,
필요할 때 적용한 DB 에서 세는 명령을 그 자리에 둔다. **되돌림의 전제는 계수가 아니다** — 표를 떨구면
딸린 제약 전부가 함께 간다는 성질이다.

### 판 번호 읽기를 production 구현에서 잰다 — 신설 test 하나

`JdbcNoticeByIdRevisionTest`(vr r2-F2). D-17D-35 의 봉투는 app 층 이중체로 잠겨 있었고, 그래서 JDBC
구현이 판 번호를 **상수로** 내도 전건이 초록이었다(표본이 전부 1 판). 같은 행을 두 번 개정해 쌍 셋을
단언한다. in_scope 는 `adapters/src/test/kotlin/bidvector/adapters/evaluation/` 를 **디렉터리로** 들고
있어 선언을 넓히지 않았고, 신설 클래스라 `gate-tests.properties` 에 같은 커밋에서 등재했다(그 블록은
사전순 계약이다).

### 알려진 제한 — 상관 ID tripwire 는 키 이름 하나에 걸린다

F-11 의 tripwire 는 `correlationId` 라는 **낱말**로 선다(vr r2-F3). 상관 ID 를 다른 이름이나 헤더로
싣게 되는 변경은 그 술어를 울리지 않는다. 오늘 그런 경로가 0 이므로(알려진 키 밖은 무시되고 헤더
통로가 없다) 술어를 구조로 옮기지 않고 **제한으로 등재**한다 — 등재 자리는 그 test 의 KDoc 이다.
요청 어휘가 늘어나는 변경은 계약 파일을 지나므로 그 자리에서 함께 본다.

### main 고정 SHA 병합이 더한 장부 두 자리

`08b294bf7`(17C #237 · 하네스 #239)을 합치면서 **면제 계수 상수**가 양쪽에서 갈려(102 ↔ 103) 어느
쪽도 옮기지 않고 다시 세어 **104** 로 적었고, 정책의 handler 목록·주체 목록·test 조립은 **양쪽 행을
모두** 들었다. 생성 타입은 손으로 합치지 않고 재생성했다.

그리고 **근거 카드가 카드 의무 집합에 들어왔다** — ⑨ 가 기초금액 한 줄을 표시층 함수로 옮기자
(codex r2 R2 ⓐ) 그 카드가 「표시 어휘를 쓰는 카드」가 되어 두 게이트 하네스(문면·어휘)가 그것을
그려야 했다. 그 둘의 마운트와 어휘 하네스의 **마운트 카드 목록**이 이 라운드의 장부 변경이다
(목록은 `screen-card-coverage` 가 `src/**` 전수와 집합 등식을 걸어 지킨다 — 손목록이지만 비어 가지
않는다). 같은 라운드에서 축 ⑧ 강화가 남긴 lint 셋(밀려난 KDoc · 긴 줄 둘)도 걷었다.

## 계약 갱신 ⑪ — r3 결정분 (codex r3 high R2·R3 · 운영자 결정 2026-12-05)

두 지적을 **같은 라운드**에서 닫았다(운영자 결정 A). 둘은 반대 방향으로 움직인다 — R2 는 이 slice 가
세운 벽을 **걷고** R3 는 없던 벽을 **세운다**. 기준은 하나다: **벽은 그것을 가진 층이 진다.** 수 표현의
한계는 그 수를 읽는 클라이언트의 것이고(계약이 대신 좁히지 않는다), 「같은 요청인가」는 요청자만 아는
사실이라 요청이 그 이름을 싣는다(서버가 지어내면 멱등이 서지 않는다).

### D-17D-29 를 **되돌린다** — 계약의 금액 범위는 `int64` 다 (R2)

r1(H2)·r2(R2)가 세운 1 천조 쓰기 상한을 걷었다. 그 벽은 두 가지를 **동시에** 틀렸다.

1. **소비자의 문제를 풀지 못한다.** 표의 금액 열은 `NUMERIC(20, 0)` 이고 CHECK 상한이 2^63−1 이라 그
   사이의 값이 적힌 행이 있을 수 있는데, 응답은 그 수를 **그대로** 싣는다. 쓰기 상한은 어제까지의
   쓰기를 보증하지 않는다.
2. **적법하게 적힌 금액을 고칠 수 없게 만든다.** 그 행의 금액을 다시 보내면 400 이다 — 한 번 적힌 큰
   금액은 아무도 수정할 수 없었다.

계약을 **좁히지 않으므로 소비자 전환 절차가 필요 없다**(그 벽이 남았다면 필요했다).

**같은 추론을 좁히는 쪽에도 적는다**(cr r4 L-3 — 앞 판은 넓히는 쪽에만 적어 비대칭이었다). R3 의
요청 키는 신설 **필수** 칸이라 계약을 좁혔고, 배포 순간 열려 있던 탭의 옛 번들은 첫 평가 요청에서
400 을 받는다. 그 좁힘을 **걷었다**(H4 — 운영자 결정 2026-12-05): 키는 선택 항목이고 칸이 없는
요청은 멱등 없이 받는다. 그래서 이 slice 가 계약을 좁히는 자리는 **없고**, 소비자 전환 절차도
양쪽 모두 필요 없다. 업무 상한을 든
칸은 시평액 하나이고 그 벽은 **도메인이** 진다(`ProfileInputPolicy` 의 정책값 + 값 타입의 `require`).
판독 자리에 같은 수를 또 적으면 두 벽이 갈리므로 `requiredLong` 의 상한 매개변수를 **없앴다**.

문서에서 금액 상한을 든 스키마는 **base 부터 있던 시공능력 둘**뿐이다 — 이 slice 가 더한 다섯(초안·기록
요청 · 전략 예산 · 초안·기록 **응답**)을 걷었고, 그 집합 등식을 test 가 든다(초안·기록·예산에 상한이
다시 생기면 붉는다).

### 수 표현의 한계는 클라이언트의 것이다 — 표시·수정의 세 자리 (R2)

브라우저는 JSON 수를 IEEE 754 배정도로 읽어 2^53−1 **밖의 정수에 닿지 못한다**. 그 사실을 숨기지 않는
처분이 세 자리다.

- **입력에 채우지 않는다.** 채우면 운영자가 보지도 적지도 않은 수가 그 칸에서 그대로 전송된다
  (`…993` 을 `…992` 로 적어 보내는 길 — vr r3-F3 이 지목한 자리).
- **읽는 카드와 폼이 각각 말한다** — 「이 화면에서 정확히 표시할 수 없는 금액」.
- **금액을 바꾸는 걸음을 막는다**(그 밖의 걸음은 그대로 선다).

그 판정은 **글자와 수의 등식**으로 센다 — 파싱 뒤에 재면 벽이 없다: `parseInt('…993')` 은 `…992` 를
조용히 내고 그 결과는 `Number.isSafeInteger` 를 **지난다**. 그래서 `parseWon` 이 세 값이 됐다(`parseCount`
와 같은 처방) — 「적지 않았다」와 「이 화면이 그 수에 닿지 못한다」는 다른 답이고, 21자리를 적은 운영자에게
「숫자를 적어라」고 말하지 않는다. 남는 축(정확한 표시·수정)은 `OPEN-17D-EXACT-AMOUNT-DISPLAY` 다.

### D-17D-37 평가 요청은 **요청자가 만든 이름**을 싣는다 — 서버 멱등 키 (R3)

멱등 키의 범위는 `(account_id, request_key)` 다. 꼴은 **소문자 정규형 UUID 하나**이고 접지 않는다 —
대문자를 소문자로 접으면 같은 요청이 두 이름을 갖게 되고(유일 제약에서 다른 행이다) 멱등이 꼴에 따라
깨진다. 그 접음에 쓸 `String.lowercase()` 는 바이트코드가 `java.util.Locale` 을 참조해 도메인 허용 목록
밖이기도 하다(`NoticeNumber.asciiUppercase` 의 같은 실측).

- **계정으로 묶는 사유**는 상관 ID 와 같다 — 요청자가 **고르는** 값이라 전역 UNIQUE 로 두면 계정 A 가
  B 의 값을 선점해 B 의 적재를 막는 통로가 된다.
- **`ON CONFLICT` 의 추론 대상을 박아 쓴다.** 대상 없는 `DO NOTHING` 은 상관 ID 충돌(= 훼손)까지
  「이미 적혔다」로 삼켜, 호출자가 그 키로 **아무 행도 찾지 못하는** 자리를 만든다. 두 제약이 서로를
  잡는다: 요청 키 제약을 지우면 추론 대상이 사라져 적재 전부가 깨지고, 대상을 상관 ID 로 되돌리면
  멱등 세 주장이 붉는다(변이 실측).
- **같은 키의 둘째 요청은 평가를 다시 돌리지 않는다** — 표면이 쓰기 전에 되읽고, 유일 제약에서 부딪힌
  동시 요청은 **적힌 행**으로 수렴한다(두 응답이 다른 `correlationId` 를 들면 운영자의 두 탭이 같은
  요청에 대해 다른 판정을 본다).
- **같은 키로 다른 인자가 오면 400 이다.** 재시도가 아니라 클라이언트의 키 재사용이고, 그것을 받아들이면
  운영자가 **다른 공고의 판정**을 지금 공고의 답으로 본다(조용한 오답). 오류 코드를 새로 만들지 않는다.
- **web 은 키를 진술로 가른다** — 같은 선언을 다시 누르면 같은 요청, 고친 선언은 새 요청, 「다시 시도」는
  보낸 그 진술을 그 이름으로 다시 보낸다(`writeRetry` 와 같은 집 처방: 보낸 진술의 출처는 mutation 의
  `variables` 다). r2 가 세운 **상관 ID 증인** 기구와 그 동의 문면이 사라진다.

### 신설 public 표면 (값 획득 축 — ⑪ 분)

| 표면 | 값을 얻는 길 | 막는 것 |
|---|---|---|
| 요청의 `requestKey` 칸(필수) | 아무나 아무 값이나 보낸다 | 꼴이 아니면 400(표면이 먼저 판정한다 — 값 타입의 `require` 로 새면 500 이다) · 같은 키 다른 인자 400 |
| `EvaluationSnapshotStorePort.byRequestKey(account, key)` | 키를 **아는** 것 | **키를 아는 것은 남의 결과를 읽는 권한이 아니다** — 계정이 첫 술어이고 남의 계정 키로는 `null`(실 DB test, 음성 대조로 주인에게는 보인다). 쌍이 정책에 전수 등재돼 호출자가 하나로 고정된다 |
| V32 `request_key` 열 + `UNIQUE (account_id, request_key)` | 적재 경로 하나 | 꼴 CHECK(값 타입의 정규식과 같은 어휘) · 열 단위 `GRANT INSERT`(이 칸은 들어 있고 `id`·`created_at` 은 밖이다) · `BEFORE UPDATE` 트리거 |
| `EvaluationRequestKey`(workflow 값 타입) | 조립이 서명으로 나른다 | tier2 허용 목록 등재(집합 등식) · 이 값은 **wire 에 닿지 않는다**(응답에 자리가 없다) |

### in_scope 대조 — 신설 셋, 선언 밖 0

| 신설 파일 | 선언 안인 근거 |
|---|---|
| `workflow/.../evaluation/EvaluationRequestKey.kt` | `workflow/src/main/kotlin/bidvector/workflow/evaluation/` (착수 선언) |
| `adapters/src/test/.../evaluationsnapshot/JdbcEvaluationSnapshotRequestKeyTest.kt` | 같은 디렉터리 선언(개정 ②) |
| `adapters/src/test/.../evaluationsnapshot/EvaluationSnapshotStoreTestSupport.kt` | 같은 자리 |

R2 가 고친 16 개 경로와 등재 라운드가 고친 여섯 경로 전부 선언 안이다(`app/src/{main,test}/.../http/` ·
`openapi/…` · `web/src/{api,screens,display}/…` · `web/e2e/` · `config/quality/` · `docs/discovery/` ·
`adapters/src/test/.../{persistence,retention}/`).

### 하네스 레인 변경 — 등재 여섯

전건 전에 **표적 실행이 돌리지 않는 게이트**를 먼저 돌려 잡았다(그 게이트들은 `:app:test`·`:adapters:test`
전체에서만 붉어진다 — 반복 사각이다).

| 자리 | 바뀐 것 |
|---|---|
| `architecture-policy.properties` port-call 쌍 | 되읽기 쌍 하나(전수 표면이 둘 → 셋) |
| 같은 파일 tier2 허용 타입 | `EvaluationRequestKey`(목록은 오늘 실제 참조와 등식이다) |
| `CleanMigrationCheckTest` CHECK 계수 | 58 → 59(요청 키의 꼴) |
| `EvaluationSnapshotColumnSpecs` 열 집합 | `request_key` |
| `CleanMigrationIndexTest`·`CleanMigrationTest` | 유일 제약 하나(왜 UNIQUE 가 둘인가를 주석이 든다) |
| `gate-tests.properties` | 신설 test class 하나(사전순 블록) |

크기 축도 둘 움직였다 — 저장소 test 가 **파일 한도(500)** 를 넘어 요청 키 축이 자기 클래스로 갔고
(양쪽이 쓰는 본문은 지원 파일로, 복사하지 않는다), 표면의 `request` 가 **함수 한도(50)** 를 넘어 수렴
분기가 자기 함수로 갔다. 보존 seed 는 새 NOT NULL 열 때문에 INSERT 가 깨져 `gen_random_uuid()` 로 받는다.

### 장부 — OPEN 둘을 닫고 둘을 세운다

- `OPEN-17D-EVALUATION-RETRY-DUPLICATE` **닫힘**(R3) — **직렬 재시도에서**다. 그 행이 남겼던 「가드가
  닿지 않는 경로 둘」(복원 GET 실패 · 화면 밖 재전송)도 함께 닫혔다 — 앞 판의 사유는 **이력으로**
  남긴다. **문면을 좁혔다**(r4): 「알림함도 움직이지 않는다」는 **키를 보내는 직렬 재시도**에서 참이고
  (빠른 경로는 평가도 알림함도 건드리지 않는다), **동시** 두 요청과 **키 없는** 요청에서는 참이 아니다 —
  그 둘은 아래 신설 행과 H4 의 거동이 받는다.
- `OPEN-17D-AMOUNT-CAP-EXISTING-ROWS` **닫힘 — 전제가 사라졌다**(R2). 상한이 없으므로 「상한을 넘는
  기존 행」이라는 범주가 없다.
- `OPEN-17D-EXACT-AMOUNT-DISPLAY` **신설 · r4 H2 를 같은 행에 묶었다**(운영자 결정 2026-12-05: 등재).
  r4 H2 가 든 것은 그 사실의 **다른 쪽 얼굴**이다 — 안전 정수 밖 금액을 가진 **기존 행**을 열면 기록
  입력 칸이 비고 제출 걸음이 잠긴다(화면이 그 수를 채우지 않기 때문이다). 원인도 처방도 하나라
  행을 둘로 나누지 않는다: 닫는 처방은 금액을 **문자열로 나르는 칸**이고 계약 변경 + 소비자 전환이라
  이 slice 밖이다. 그 사이의 영향은 **그 행의 금액을 이 화면에서 고칠 수 없다**는 것이고, 읽기와
  금액을 바꾸지 않는 걸음(초안 만들기·취소)은 그대로 선다.
- `OPEN-17D-CONCURRENT-SAME-KEY-DOUBLE-EVALUATION` **신설**(운영자 결정 2026-12-05: 등재 · r4 H3 +
  vr r4-F3 의 나머지 절반). **같은 키의 동시 두 요청은 둘 다 평가하고 둘 다 알림함을 건드린다** —
  멱등의 되읽기가 **쓰기 앞에만** 있어서, 두 요청이 그 읽기를 함께 지나면 둘 다 `evaluate()` 와
  `recordInbox` 를 돌고 유일 제약에서야 수렴한다. 수렴은 선다(응답 둘이 **적힌 그 행**을 낸다 —
  app test 가 잠근다). 느슨한 것은 **버려지는 평가의 부수 효과**다: 알림함은 PK 전수로 upsert 하므로
  항목이 늘지는 않지만 그 항목의 `DO UPDATE` 가 한 번 더 돈다. 오늘 실해는 작다 — 운영자가 두 탭에서
  같은 선언을 **동시에** 보내야 하고, 그때 보이는 것은 같은 판정 하나다. 닫는 처방은 되읽기와 쓰기를
  한 트랜잭션에 묶거나(또는 `ON CONFLICT` 의 반환으로 평가 전 선점을 가름) 평가를 적재 뒤로 미루는
  것이고, 둘 다 평가 경로의 구조 변경이라 이 slice 밖이다.

데이터 사전은 **고치지 않는다** — §12.3 이 「셈도 열 목록도 적지 않는다」를 자기 규율로 들고 있고
(열 전수와 제약은 V32 와 카탈로그 등식 test 가 낸다), 이 라운드가 더한 칸은 수 칸이 아니라 식별자다.

### 알려진 제한

- **요청 키의 재사용 판정은 인자 둘(공고·선언 건수)과의 비교다.** 같은 키로 같은 인자를 보내면서 그
  사이 **공고가 개정**됐다면 첫 판정이 그대로 간다 — 그것이 멱등의 뜻이고, 새 판을 묻는 길은 새 키다
  (화면은 선언이 바뀔 때 키를 새로 짓는다). 공고 개정 축은 `OPEN-17D-FROZEN-NOTICE-EDITION` 이 받는다.
- **키를 고르는 것은 클라이언트다.** 출하 화면은 `crypto.randomUUID()` 를 쓰지만, 다른 소비자가 상수
  하나를 보내면 그 계정의 평가는 한 번만 적힌다(그 계정의 자기 손해이고 남에게 닿지 않는다 — 범위가
  계정이다).

### 개정 ⑤ — in_scope 에 하한 여유 표시 둘을 더한다 (codex r4 M2)

codex r4 M2 는 **두 자리**를 든다. 장부의 금액(`moneyDisplay.ts`, 이미 in_scope)이 통화 부재를
원으로 갈음하는 것과, **하한 여유**(`floorMargin.ts`)가 통화를 **아예 보지 않고** 두 수를 견주는
것이다. 뒤 자리를 고치지 않으면 같은 지적의 절반이 남고, 그 절반이 더 멀다 — 갈음이 아니라
**미측정**이다(USD 응답에도 여유가 섰다).

in_scope 에 다음 둘을 더한다.

```
web/src/display/floorMargin.ts
web/src/display/floorMargin.test.ts
```

`web/src/display/` 디렉터리를 통째로 넣지 않는다 — 이 slice 가 고치는 것은 **금액의 단위를 읽는
자리**이고, 같은 디렉터리의 다른 표시 함수들은 이 축과 무관하다(앞 라운드가 `moneyDisplay.ts` 를
파일로 집은 이유와 같다).

**장부 한 줄이 함께 따라온다.** 그 처분이 표시층에 export 하나(`isConfirmedKrw`)를 더하고,
`web/scripts/screen-vocabulary-registry.mjs` 는 `src/display/**` **전수**와 등식이라 신설 export 를
분류하지 않으면 붉는다(실측: `unclassified` 에 한 줄). 그래서 그 파일도 in_scope 다 — 이 slice 가
고르는 것이 아니라 **등식이 요구하는 자리**다.

```
web/scripts/screen-vocabulary-registry.mjs
```
