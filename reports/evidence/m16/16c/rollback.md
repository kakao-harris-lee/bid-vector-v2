# M16 / 16C — 되돌림

복원 원천: `10339dfd5314b17fc216e25524ce79a1c8859f0a` (main, PR #214(16A) 머지 커밋 — 이 레인이 들였다 · #215(16A1) 병합도 그 안에 있다)
실측 HEAD: `c97f0475b250bf4ba34019fdea1bcaddd43909b8`  ← **그 병합 커밋**(= 마지막 산출물 커밋 · evidence 커밋은 그 뒤에 온다)

**원천이 착수 base 가 아니다.** 수정 라운드 안에서 main 을 두 번 들였다(`625d7f037` → `10339dfd5`).
그 커밋은 같은 공유 파일 넷을 만진 **16A1·16A 의 산출물**을 담고 있다. 착수 base 에서 복원하면 내 것과
함께 **남의 것까지 지운다** — 그래서 원천은 병합된 그 커밋이다(공유 파일 규율).

**원천을 `origin/main` 으로 쓰지 않는다** — 그 이름은 움직인다. 고정 SHA 하나이고, 그 SHA 에 이
slice 의 산출물이 **없다**(⓪ 으로 실측: 첫 산출물 커밋이 그 SHA 의 조상이 아니다). 머지 뒤에
되돌릴 일이 생기면 그때는 이 절차가 아니라 **PR revert** 다.

## 코드

```
git restore --source=10339dfd5314b17fc216e25524ce79a1c8859f0a --staged --worktree -- \
  workflow/src/main/kotlin/bidvector/workflow/evaluation/ \
  workflow/src/test/kotlin/bidvector/workflow/evaluation/ \
  workflow/src/main/kotlin/bidvector/workflow/prediction/ \
  adapters/src/main/kotlin/bidvector/adapters/ \
  adapters/src/main/resources/db/migration/ \
  adapters/src/test/kotlin/bidvector/adapters/ \
  procurement/src/main/kotlin/bidvector/procurement/ \
  app/build.gradle.kts \
  app/src/main/kotlin/bidvector/app/ \
  app/src/test/kotlin/bidvector/app/ \
  app/src/test/kotlin/bidvector/archfixture/ \
  config/quality/ \
  docs/discovery/capability-map.md \
  docs/adr/ \
  milestone-16.md \
  reports/evidence/m16/16c/
```

`procurement/src/main/kotlin/bidvector/procurement/` 는 계약 갱신 ⑤ 가 들였다(읽기 포트 둘이 설 자리).
`app/build.gradle.kts` 가 목록에 있는 것은 계약 갱신 ③ 이 그 파일을 in_scope 로 들였기 때문이다
(출하 jar 의 gRPC 전송 의존 한 줄) — 되돌리면 그 줄이 사라지고 shadow 는 **켜도 채널을 열지 못한다**
(꺼짐이 기본이므로 거동은 그대로다).

경로는 **개별 인자**다(묶은 glob 금지). range revert 가 아닌 이유: 이 slice 의 커밋 집합은 range 가
아니라 in_scope 경로의 변경이고, 같은 range 에 다른 레인의 커밋이 섞일 수 있다.

**되돌림 목록은 기계가 낸다** — 라운드마다 다시 산출한다:

```
git diff --name-status 10339dfd5314b17fc216e25524ce79a1c8859f0a..<HEAD> -- <위 경로들>
```

## 실측 (버릴 clone, 실측 HEAD)

| 축 | 결과 |
|---|---|
| ⓪ 원천 전제 | 첫 산출물 커밋 미포함 OK (`git merge-base --is-ancestor` 가 거짓) |
| ① 되돌림 대상 계수 | 전체 55 · A 23 · M 32 · D 0 |
| **셋째 단언** — 복원 대상 blob 이 착수 base 와 새 원천에서 같은가 | 같음 28 · 다름 4 · 양쪽에 없음(내 신설) 23 → 센 기준은 **새 원천**이다. 다른 넷은 공유 파일(`config/quality/architecture-policy.properties` · `config/quality/gate-tests.properties` · `docs/discovery/capability-map.md` · `milestone-16.md`)이고, 그래서 ①④ 의 기준이 **새 원천**이다 |
| ② `git restore` 종료 코드 | 0 |
| ③ 신설 파일 잔존 | restore 뒤 미추적 **0 건** — **`restore` 가 추가 파일까지 지운다**(`--staged --worktree` 가 그 경로를 원천과 같게 만든다). `git clean` 이 지울 것이 남지 않는다 |
| ④ 트리 동일성 | 원천과 다른 경로 0 건 · 경로별 불일치 0 건 |
| ⑤ 내 표지 0 | ml_shadow_prediction → 0 파일 · PricePathStage → 0 파일 · MlShadowHandle → 0 파일 · openMlShadow → 0 파일 · ShadowRecordingMlAnalysis → 0 파일 · OpeningResultReader → 0 파일 · JdbcOpeningResultReader → 0 파일 |
| ⑥ 남의 표지 보존 | V30 파일 present · V 마이그레이션 파일 수 28 · notification_inbox 보존 규칙 1 회 · gate-tests 등재 줄 수 597 |
| ⑥b **남의 표지 보존(16A1 · 16A)** | AwardMethodLookup → 1 파일 · DetailSkipTally → 1 파일 · OpeningInstitutionalPrefilterTest → 1 파일 · award-method-prefilter → 4 파일 · OpeningRawAxisSampleRestrictionTest → 4 파일 · OpeningPromotionRunnerLockTest → 2 파일 · award-method-prefilter.properties present |

⑥b 가 병합 라운드의 새 축이다 — 복원이 **같은 경로를 만진 남의 산출물을 지우지 않는가**. 「내 표지
0」만 세면 그 질문에 답하지 못한다(원천을 착수 base 로 두면 ⑤ 는 그대로 0 이고 ⑥b 가 0 이 된다 —
그것이 공유 파일 규율이 막는 사고다).

⑥ 의 마이그레이션 수가 **복원이 V31 을 지웠다는 증거**다 — 같은 셈이 실측 HEAD 에서는 29 이고
복원 뒤에는 그보다 하나 적다(수 둘을 같은 명령으로 세어 비교했다 · 「내 것만 사라지고 남의 것은
남는다」의 계수형).

**실측 HEAD 와 판정 SHA 사이에 되돌림 대상이 움직였는가**는 verifier 가 이 식으로 본다 —
`git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 경로들>`. 그 출력에 남는 것은 **원천에 없는
신설 파일**(이 slice 가 처음 만든 evidence 파일들)뿐이다 — 그 전칭식만 여기 적고, 열거와 원천 부재
확인은 verifier 가 한다. 그 밖의 경로가 한 줄이라도 나오면 이 실측은 미검증이다.

**④⑤⑥ 가 compile·test·게이트 재실행을 갈음한다** — 갈음의 근거는 「HEAD 가 초록이었다」가 아니라
**트리 동일성**이다(`evidence-pack` rollback 절). in_scope 경로가 복원 원천과 바이트로 같으면 그
트리에서 도는 compile·test·게이트는 그 원천(= main)에서 돈 것과 같은 것이다. 같지 않은 경로가
하나라도 나오면 이 갈음은 성립하지 않고 ④⑤⑥ 을 실제로 돌려야 한다.

## 마이그레이션 (V31 — 표 신설 하나)

코드 복원은 **적용된 스키마를 되돌리지 않는다**. 적용된 DB 가 있으면 다음을 함께 한다.

1. **운영에는 아직 적용되지 않았다** — 반입 전이다. 그 상태에서 되돌리면 할 일이 **없다**
   (V31 은 어느 운영 DB 에도 없다). 아래는 적용된 뒤에 되돌릴 때의 절차다.
2. 표를 버린다 — `DROP TABLE ml_shadow_prediction;`(소유자 연결). **다른 표를 건드리지 않는다**:
   이 표를 참조하는 FK 가 없고(참조 방향이 `account` 쪽 하나) 이 표를 읽는 코드도 없다
   (16B·16F 의 질의는 아직 없다). 트리거·인덱스·권한은 표와 함께 사라진다.
3. Flyway 이력에서 그 판을 지운다 — `DELETE FROM flyway_schema_history WHERE version = '31';`
   지우지 않으면 복원된 코드(V31 파일이 없다)와 이력이 어긋나 `validate()` 가 기동을 막는다.
4. 보존 등록(`RETENTION_TABLE_RULES`)은 코드 복원이 함께 되돌린다 — 그 목록은 스키마와 집합
   등식이므로 표와 등록이 **같은 복원**으로 함께 사라진다(한쪽만 남으면 `PurgeExpiredData` 가
   `UnclassifiedTables` 로 거부하고 등식 test 가 붉는다).

**데이터 손실은 shadow 기록 그 자체뿐**이다 — 그 표의 행은 판정·알림·화면의 입력이 아니고(D-16C-1)
읽는 코드가 아직 없다. 잃는 것은 「그 run 이 무엇을 예측했는가」이고 그것은 다시 돌리면 다시 쌓인다.

## 비활성화 (되돌리지 않고 끄는 법)

`bidvector.ml.shadow.enabled` 를 주지 않거나 `false` 로 둔다 — `MlShadowWiring` 전체가 올라오지 않아
채널·gateway·표본 어댑터·기록 저장소·래퍼가 서지 않는다. **운영 env 에 그 키가 아직 없으므로
반입된 release 는 기본 꺼짐**이고, 끄기 위해 되돌릴 필요가 없다. 표를 남겨 두는 비용은 빈 표 하나다.

## 공유 파일

`config/quality/*` · `milestone-16.md` · `docs/discovery/capability-map.md` 는 다른 레인도 편집한다.
위 복원은 **고정 base SHA** 기준이므로 그 SHA 뒤에 다른 레인이 같은 파일에 넣은 변경도 함께
되돌린다 — 이 slice 가 머지되기 전에 되돌리는 경우에만 그것이 맞다(머지 뒤에는 PR revert).
