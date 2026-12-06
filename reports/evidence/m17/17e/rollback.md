# M17 / 17E — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 이 브랜치가 병합한
**고정 main 커밋** `691b926ef8f043ea1e0334e9422869e64d4faf0e` 다(움직이는 `origin/main` 이 아니다 —
17D·17I·17K·17M 이 전부 든 마지막 main 이고, 이 브랜치 뒤에 머지될 slice 가 없다).

전제는 기계로 쟀다.

- **첫 산출물 커밋이 그 SHA 의 조상이 아니다** — V33 을 담은 첫 커밋 `079119882` 로
  `git merge-base --is-ancestor` 가 exit 1(조상 아님). 그러므로 이 복원이 머지 순간 아무것도
  지우지 않는다.
- **신설 전수가 그 SHA 에 하나도 없다** — `git cat-file -e` 로 29 개를 모두 물었고 **있는 것이
  0** 이다(존재를 **먼저** 묻는다: `rev-parse` 는 없는 경로에도 값을 내는 꼴이 있어 수를 틀리게
  한다).

**복원 원천을 착수 base(`01bc01c30`)에서 이 SHA 로 바꿨으므로 셋째 단언을 쟀다**: 복원 대상 56 개
가운데 **22 개는 두 원천에서 blob 이 다르고**, 1 개(`tools/prod-requirement-disposal.sh`)는 착수
base 에 **아예 없다**(17I 가 만들었다). 그래서 아래 목록·수·실측은 **전부 새 원천 기준**으로 산출했다.

**목록은 수정 라운드 1 에서 재산출했다** — `git diff --name-status <원천>..HEAD` 의 기계 출력이고
손으로 고치지 않았다(라운드가 파일을 더하면 이 목록이 함께 움직인다).

**머지 뒤에 되돌리는 길은 PR revert** 이고 이 문서가 아니다.

## 복원 — 고친 파일 56

```bash
git restore --source=691b926ef8f043ea1e0334e9422869e64d4faf0e --staged --worktree -- \
  adapters/src/main/kotlin/bidvector/adapters/access/AccessSql.kt \
  adapters/src/main/kotlin/bidvector/adapters/access/BrowserAccessTransaction.kt \
  adapters/src/main/kotlin/bidvector/adapters/access/JdbcAccountStore.kt \
  adapters/src/main/kotlin/bidvector/adapters/access/JdbcSignInCompletion.kt \
  adapters/src/main/kotlin/bidvector/adapters/access/SignInConnections.kt \
  adapters/src/main/kotlin/bidvector/adapters/notificationinbox/JdbcNotificationAudience.kt \
  adapters/src/test/kotlin/bidvector/adapters/access/AccessConcurrencyTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/access/AccessPrivilegeTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/access/AccessStorePersistenceTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/access/AccountColumnPrivilegeTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/notificationinbox/NotificationInboxPersistenceTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/CleanMigrationColumnTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/CleanMigrationTriggerTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/MigrationLockTimeoutTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/profile/BusinessProfileIsolationGateTest.kt \
  app/src/main/kotlin/bidvector/app/http/AccountScopedRoutes.kt \
  app/src/main/kotlin/bidvector/app/http/AccountSignUpController.kt \
  app/src/main/kotlin/bidvector/app/http/ErrorBody.kt \
  app/src/main/kotlin/bidvector/app/wiring/AccountCommandWiring.kt \
  app/src/main/kotlin/bidvector/app/wiring/BrowserAccessExecutor.kt \
  app/src/main/kotlin/bidvector/app/wiring/PersistenceWiring.kt \
  app/src/main/kotlin/bidvector/app/wiring/RetentionWiring.kt \
  app/src/test/kotlin/bidvector/app/architecture/AppHttpDependencyGateTest.kt \
  app/src/test/kotlin/bidvector/app/http/AccessTestSupport.kt \
  app/src/test/kotlin/bidvector/app/http/AccountCarrierStructureTest.kt \
  app/src/test/kotlin/bidvector/app/http/BrowserSessionAuthenticationTest.kt \
  app/src/test/kotlin/bidvector/app/http/HttpTestApplication.kt \
  app/src/test/kotlin/bidvector/app/http/OpenApiRequestBodyContractTest.kt \
  app/src/test/kotlin/bidvector/app/http/ProductionHttpSurfaceTest.kt \
  app/src/test/kotlin/bidvector/app/http/SessionTestClient.kt \
  app/src/test/kotlin/bidvector/app/wiring/RetentionWiringTest.kt \
  config/quality/architecture-policy.properties \
  config/quality/gate-tests.properties \
  docs/discovery/capability-map.md \
  docs/runbook/m6-6b3-retention.md \
  docs/runbook/m7-7f-production.md \
  milestone-17.md \
  openapi/bidvector-operator-api.yaml \
  tools/prod-deploy.sh \
  tools/prod-env.sh \
  tools/prod-guards-check.sh \
  tools/prod-requirement-disposal.sh \
  web/config/journey-specs.txt \
  web/e2e/journey/shared.ts \
  web/e2e/journey/signup.spec.ts \
  web/src/AppShell.tsx \
  web/src/LoginScreen.tsx \
  web/src/api/approvedOperations.ts \
  web/src/api/generated/operator-api.ts \
  web/src/api/queries.ts \
  web/src/paths.ts \
  web/src/screens/SettingsScreen.tsx \
  workflow/src/main/kotlin/bidvector/workflow/access/AccessPorts.kt \
  workflow/src/main/kotlin/bidvector/workflow/access/BrowserAccessWorkflow.kt \
  workflow/src/test/kotlin/bidvector/workflow/access/AccessTestDoubles.kt \
  workflow/src/test/kotlin/bidvector/workflow/access/BrowserAccessWorkflowTest.kt
```

## 삭제 — 신설 29

`git restore` 는 원천에 없는 파일을 지우지 않는다. 아래 목록은 `git diff --name-status` 산출이라
**아직 추적되지 않은 파일을 보지 못한다** — 이 문서 자신(`rollback.md`)이 생성 시점에 그랬다. 그래서
전칭식으로 받는다: **`reports/evidence/m17/17e/` 아래 전부가 신설**이고(그 디렉터리는 원천에 없다)
되돌릴 때 그 디렉터리를 통째로 지운다. 열거와 「원천에 없음」 확인은 되돌리는 시점에 재산출한다.

```bash
git rm -f --quiet -- \
  adapters/src/main/kotlin/bidvector/adapters/access/AccessStatements.kt \
  adapters/src/main/kotlin/bidvector/adapters/access/JdbcAccountSelfWrite.kt \
  adapters/src/main/kotlin/bidvector/adapters/persistence/LockWait.kt \
  adapters/src/main/kotlin/bidvector/adapters/retention/AccountErasureRegistry.kt \
  adapters/src/main/kotlin/bidvector/adapters/retention/JdbcAccountErasureStore.kt \
  adapters/src/main/resources/db/migration/V33__account_closure.sql \
  adapters/src/test/kotlin/bidvector/adapters/access/AccessConcurrencyHarness.kt \
  adapters/src/test/kotlin/bidvector/adapters/access/AccountClosurePrivilegeTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/AccountAndProfileColumnSpecs.kt \
  adapters/src/test/kotlin/bidvector/adapters/retention/AccountErasureRegistryTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/retention/AccountPurgePersistenceTest.kt \
  app/src/main/kotlin/bidvector/app/http/AccountSecurityController.kt \
  app/src/main/kotlin/bidvector/app/retention/AccountPurgeRunner.kt \
  app/src/main/kotlin/bidvector/app/wiring/AccountPurgeWiring.kt \
  app/src/main/kotlin/bidvector/app/wiring/OwnerDataSource.kt \
  app/src/test/kotlin/bidvector/app/http/AccountSelfServiceEndpointTest.kt \
  app/src/test/kotlin/bidvector/app/wiring/AccountPurgeWiringTest.kt \
  reports/evidence/m17/17e/commands.md \
  reports/evidence/m17/17e/rollback.md \
  reports/evidence/m17/17e/scope.md \
  tools/prod-account-purge.sh \
  web/e2e/journey/withdrawal.spec.ts \
  web/src/screens/AccountSecuritySection.test.tsx \
  web/src/screens/AccountSecuritySection.tsx \
  web/src/session/endSession.ts \
  workflow/src/main/kotlin/bidvector/workflow/access/AccountSelfService.kt \
  workflow/src/main/kotlin/bidvector/workflow/retention/PurgeClosedAccounts.kt \
  workflow/src/test/kotlin/bidvector/workflow/access/AccountSelfServiceTest.kt \
  workflow/src/test/kotlin/bidvector/workflow/retention/PurgeClosedAccountsTest.kt
```

## V33 되돌림 — SQL (실측했다)

`git restore` 는 **이미 적용된 마이그레이션을 되돌리지 않는다**. V33 이 돌아간 DB 는 아래로 되돌린다.
순서가 정해져 있다 — 트리거를 먼저 내리고 함수를 지운다(함수를 먼저 지우면 트리거가 막는다).

```sql
BEGIN;
SET LOCAL lock_timeout = '5s';

-- ④ 입찰 이력 셋의 트리거를 V21 의 함수로 되돌린다.
DROP TRIGGER bid_case_transition_append_only ON bid_case_transition;
CREATE TRIGGER bid_case_transition_append_only
    BEFORE UPDATE OR DELETE ON bid_case_transition
    FOR EACH ROW EXECUTE FUNCTION reject_mutation();
DROP TRIGGER bid_draft_append_only ON bid_draft;
CREATE TRIGGER bid_draft_append_only
    BEFORE UPDATE OR DELETE ON bid_draft
    FOR EACH ROW EXECUTE FUNCTION reject_mutation();
DROP TRIGGER bid_record_append_only ON bid_record;
CREATE TRIGGER bid_record_append_only
    BEFORE UPDATE OR DELETE ON bid_record
    FOR EACH ROW EXECUTE FUNCTION reject_mutation();
DROP FUNCTION reject_mutation_except_owner_delete();

-- ③ 열 단위 GRANT 둘.
REVOKE UPDATE (passphrase_hash, closed_at) ON account FROM bidvector_app;

-- ②① 닫기 가드와 열.
DROP TRIGGER account_closure_guard ON account;
DROP FUNCTION account_closure_guard();
ALTER TABLE account DROP COLUMN closed_at;

DELETE FROM flyway_schema_history WHERE version = '33';
COMMIT;
```

**이 되돌림이 잃는 것**(복원이 아니라 사실이다): `closed_at` 열을 지우면 **닫힌 계정이 살아 있는
계정으로 돌아간다** — 그 사람들이 탈퇴를 요청했다는 사실이 DB 에서 사라지고, 다음 로그인이 다시
선다. 파기 레인이 이미 지운 행은 **어느 쪽으로도 돌아오지 않는다**(백업 복원뿐이다). 그래서 이
되돌림은 「파기 레인이 한 번도 돌지 않았다」가 참일 때만 뜻이 있다.

### 그 SQL 의 실측 (버릴 PostgreSQL 컨테이너 둘)

**문서에서 뽑아 돌렸다** — 위 블록을 손으로 베끼지 않고 이 파일에서 그대로 추출했다(베끼면 문서와
실측이 갈린다). 시나리오마다 컨테이너가 따로인 것은 `CREATE ROLE` 이 클러스터 전역이라 같은
클러스터에서 두 번 적용하면 둘째가 「이미 있다」로 죽기 때문이다.

| 잰 것 | 결과 |
| --- | --- |
| ① V32 까지만 적용한 **기준** 상태 | 스키마 덤프 + 열 권한 + 트리거→함수 사상 |
| ② V33 까지 적용 | 기준 대비 바뀐 줄 **76** |
| ③ 되돌림 SQL | `exit 0` · 마지막 출력 `COMMIT` |
| ④ Flyway 장부 | 버전 33 의 행 **1 → 0** |
| ⑤ **되돌린 상태 == 기준 상태** | `diff` **빈 출력** |
| ⑥ 음성 대조 | 되돌리지 않은 상태는 기준과 **다르다** — ⑤ 가 공허하지 않다 |

권한과 트리거를 따로 센 이유는 `pg_dump --no-acl` 이 그 둘을 덤프 **밖**에 두기 때문이다 — 이
되돌림이 되돌리는 것이 바로 그 둘(열 단위 GRANT · 입찰 이력 트리거의 함수)이라, 그 축을 빼고
비교하면 ⑤ 가 그 자리에서 공허해진다.

**V33 은 수정 라운드 2·3 에 바뀌지 않았다** — `git diff 2070323b1..<실측 HEAD> -- <그 파일>` 이
빈 출력이다. 그래서 위 실측은 **그대로 유효하다**(다시 돌리지 않았다는 사실을 그대로 적는다).

## 되돌림 자체의 실측 (버릴 clone)

**명령을 문서에서 뽑아 돌렸다** — 위 두 블록을 손으로 베끼지 않고 이 파일에서 그대로 추출했다.

| 잰 것 | 결과 |
| --- | --- |
| ① 명령 exit | `git restore` **0** · `git rm` **0** |
| ② 스테이징의 D/M 수 | **D 29 · M 56** — 두 목록과 같다 |
| ③ 원천과의 diff | 추적 파일 diff **0 줄** · 남은 미추적 **0** |
| ④⑤⑥ compile · test · 게이트 | **트리 동일성으로 갈음**(아래) |

**갈음의 근거는 「HEAD 가 초록이었다」가 아니라 트리가 같다는 것이다.** 복원한 작업 트리의 해시와
원천 커밋의 트리 해시가 **같다**(`git write-tree` == `git rev-parse <원천>^{tree}`) — 바이트 하나
다르지 않으므로 그 트리에서 compile·test·게이트를 다시 돌리는 것은 원천 커밋에서 돌리는 것과 같은
일이다.

**실측 HEAD**: `5186a9eac0b582957677691d1a9bde6cdec95df8`(이 slice 의 **마지막 산출물 커밋**).

**목록은 그 HEAD 에서 기계 산출이고 문서와 양방향 등식이다** — 복원 56 · 삭제 29 가 각각
`git diff --name-status <원천>..<실측 HEAD>` 의 `M`·`A` 전수와 **차집합 양쪽이 공집합**이다.
`M`·`A` 밖의 상태는 0 이고, `git rev-list --merges` 도 빈 출력이다.

**이 뒤에 오는 커밋은 evidence 뿐이고, 그 파일은 전부 위 「삭제」 목록의 디렉터리 아래에 있다** —
원천에 없는 신설이므로 되돌림 대상이 움직이지 않는다(전칭식: `reports/evidence/m17/17e/` 전체가
신설이다. 열거와 원천 부재 확인은 verifier 가 한다).
