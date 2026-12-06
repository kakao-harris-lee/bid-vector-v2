# M17 / 17E — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 이 브랜치가 병합한
**고정 main 커밋** `691b926ef8f043ea1e0334e9422869e64d4faf0e` 다(움직이는 `origin/main` 이 아니다 —
17D·17I·17K·17M 이 전부 든 마지막 main 이고, 이 브랜치 뒤에 머지될 slice 가 없다).

전제는 기계로 쟀다.

- **첫 산출물 커밋이 그 SHA 의 조상이 아니다** — V33 을 담은 첫 커밋 `079119882` 로
  `git merge-base --is-ancestor` 가 exit 1(조상 아님). 그러므로 이 복원이 머지 순간 아무것도
  지우지 않는다.
- **신설 25 개가 그 SHA 에 하나도 없다** — `git cat-file -e` 전수(존재를 **먼저** 묻는다:
  `rev-parse` 는 없는 경로에도 값을 내는 꼴이 있어 수를 틀리게 한다).

**복원 원천을 착수 base(`01bc01c30`)에서 이 SHA 로 바꿨으므로 셋째 단언을 쟀다**: 복원 대상 48 개
가운데 **19 개는 두 원천에서 blob 이 다르고**, 1 개(`tools/prod-requirement-disposal.sh`)는 착수
base 에 **아예 없다**(17I 가 만들었다). 그래서 아래 목록·수·실측은 **전부 새 원천 기준**으로 산출했다.

**머지 뒤에 되돌리는 길은 PR revert** 이고 이 문서가 아니다.

## 복원 — 고친 파일 48

```bash
git restore --source=691b926ef8f043ea1e0334e9422869e64d4faf0e --staged --worktree -- \
  adapters/src/main/kotlin/bidvector/adapters/access/AccessSql.kt \
  adapters/src/main/kotlin/bidvector/adapters/access/BrowserAccessTransaction.kt \
  adapters/src/main/kotlin/bidvector/adapters/access/JdbcAccountStore.kt \
  adapters/src/main/kotlin/bidvector/adapters/access/JdbcSignInCompletion.kt \
  adapters/src/main/kotlin/bidvector/adapters/notificationinbox/JdbcNotificationAudience.kt \
  adapters/src/test/kotlin/bidvector/adapters/access/AccessPrivilegeTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/access/AccountColumnPrivilegeTest.kt \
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
  app/src/test/kotlin/bidvector/app/http/OpenApiRequestBodyContractTest.kt \
  app/src/test/kotlin/bidvector/app/http/ProductionHttpSurfaceTest.kt \
  app/src/test/kotlin/bidvector/app/wiring/RetentionWiringTest.kt \
  config/quality/architecture-policy.properties \
  config/quality/gate-tests.properties \
  docs/discovery/capability-map.md \
  docs/runbook/m6-6b3-retention.md \
  docs/runbook/m7-7f-production.md \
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
  web/src/screens/SettingsScreen.tsx \
  workflow/src/main/kotlin/bidvector/workflow/access/AccessPorts.kt \
  workflow/src/main/kotlin/bidvector/workflow/access/BrowserAccessWorkflow.kt \
  workflow/src/test/kotlin/bidvector/workflow/access/AccessTestDoubles.kt \
  workflow/src/test/kotlin/bidvector/workflow/access/BrowserAccessWorkflowTest.kt
```

## 삭제 — 신설 25

`git restore` 는 원천에 없는 파일을 지우지 않는다. 아래 목록은 `git diff --name-status` 산출이라
**아직 추적되지 않은 파일을 보지 못한다** — 이 문서 자신(`rollback.md`)이 생성 시점에 그랬다. 그래서
전칭식으로 받는다: **`reports/evidence/m17/17e/` 아래 전부가 신설**이고(그 디렉터리는 원천에 없다)
되돌릴 때 그 디렉터리를 통째로 지운다. 열거와 「원천에 없음」 확인은 되돌리는 시점에 재산출한다.

```bash
git rm -f --quiet -- \
  adapters/src/main/kotlin/bidvector/adapters/access/AccessStatements.kt \
  adapters/src/main/kotlin/bidvector/adapters/access/JdbcAccountSelfWrite.kt \
  adapters/src/main/kotlin/bidvector/adapters/retention/AccountErasureRegistry.kt \
  adapters/src/main/kotlin/bidvector/adapters/retention/JdbcAccountErasureStore.kt \
  adapters/src/main/resources/db/migration/V33__account_closure.sql \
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
  reports/evidence/m17/17e/scope.md \
  tools/prod-account-purge.sh \
  web/e2e/journey/withdrawal.spec.ts \
  web/src/screens/AccountSecuritySection.test.tsx \
  web/src/screens/AccountSecuritySection.tsx \
  web/src/session/endSession.ts \
  workflow/src/main/kotlin/bidvector/workflow/access/AccountSelfService.kt \
  workflow/src/main/kotlin/bidvector/workflow/retention/PurgeClosedAccounts.kt \
  workflow/src/test/kotlin/bidvector/workflow/access/AccountSelfServiceTest.kt
```

## V33 되돌림 — SQL (실측 **아직 안 했다**)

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

**아직 실측하지 않았다** — 전건이 끝난 뒤 로컬 실 PostgreSQL 에서 ①~⑥(명령 exit · D/M 수 · diff 빈
것 · compile · test · 게이트)을 버릴 clone 에서 돌리고, 그 결과와 `실측 HEAD` 를 여기 적는다.
