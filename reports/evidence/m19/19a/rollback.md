# M19 / 19a — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 이 브랜치가 마지막으로
따라잡은 **main 의 고정 커밋** `2c901299c2c5db4fa06bbdff9345e1a5bbbd7393` 다(#281 머지 — 움직이는 `origin/main` 이 아니다).

**실측 HEAD: `d041c07679fa357097981c429ded8ff94b7e0de7`** — 마지막 산출물 커밋이다(main 병합 뒤에 온 수정 커밋). 그 뒤의 커밋은
`reports/evidence/m19/19a/` 아래뿐이고 그 디렉터리는 **원천에 없는 신설**이다(원천의 `ls-tree` 가 빈 출력).

- **ⓐ 원천에 이 slice 가 없다** — 첫 커밋으로 `git merge-base --is-ancestor <첫 커밋> <원천>` 이 exit **1**.
- **ⓑ 원천이 실측 HEAD 의 조상이다** — 같은 명령이 exit **0**.
- **셋째 단언(원천을 옮겼다 — 착수 base `8e06120e6` → 위 원천)** — 고친 파일 36 의 blob 이 두 커밋에서
  같은가: `git diff --name-only <착수 base> <원천> -- <고친 파일들>` 이 **빈 출력**이다.
- **목록은 기계 산출이다** — `git diff --name-status <원천>..<실측 HEAD>`. 고친 파일 **36** · 신설 **6**
  (그 가운데 하나가 이 evidence 의 계약 문서) · 삭제·이름 변경 **0**.
- **머지 뒤에 되돌리는 길은 PR revert** 다. 운영에 반입된 뒤의 되돌림은 아래 「스키마를 넘는 되돌림」이 든다.

## 복원 — 고친 파일 36

```bash
git restore --source=2c901299c2c5db4fa06bbdff9345e1a5bbbd7393 --staged --worktree -- \
  adapters/src/main/kotlin/bidvector/adapters/koneps/KonepsLicenseLimitDocumentSource.kt \
  adapters/src/main/kotlin/bidvector/adapters/qualification/JdbcRequirementStore.kt \
  adapters/src/main/kotlin/bidvector/adapters/qualification/RequirementSql.kt \
  adapters/src/main/kotlin/bidvector/adapters/requirement/KonepsRequirementSource.kt \
  adapters/src/main/kotlin/bidvector/adapters/requirement/RawRequirementConversion.kt \
  adapters/src/main/kotlin/bidvector/adapters/retention/FieldConceptPiiAxis.kt \
  adapters/src/test/kotlin/bidvector/adapters/e2e/PipelineE2ESupport.kt \
  adapters/src/test/kotlin/bidvector/adapters/koneps/KonepsLicenseLimitDocumentSourceTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/AccountScopedMigrationTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/CleanMigrationCheckTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/CleanMigrationColumnTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/CleanMigrationIndexTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/CleanMigrationTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/MigrationLockTimeoutTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/qualification/JdbcRequirementStoreTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/requirement/KonepsRequirementSourceTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/requirement/RawRequirementConversionTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/requirement/RequirementTestFixtures.kt \
  adapters/src/test/kotlin/bidvector/adapters/retention/RetentionFixture.kt \
  app/src/main/kotlin/bidvector/app/wiring/RequirementCollectionWiring.kt \
  app/src/test/kotlin/bidvector/app/collection/MockRequirementKonepsHttp.kt \
  app/src/test/kotlin/bidvector/app/collection/RequirementCollectionE2ETest.kt \
  app/src/test/kotlin/bidvector/app/collection/RequirementCollectionRunTest.kt \
  app/src/test/kotlin/bidvector/app/conformance/CorpusExecutors.kt \
  app/src/test/kotlin/bidvector/app/conformance/SharedKernelCorpusConformanceTest.kt \
  app/src/test/kotlin/bidvector/app/http/RequirementShadowFixtures.kt \
  config/quality/gate-tests.properties \
  docs/discovery/capability-map.md \
  docs/discovery/data-dictionary.md \
  docs/runbook/m7-7f-production.md \
  procurement/src/main/kotlin/bidvector/procurement/FieldConcept.kt \
  procurement/src/main/kotlin/bidvector/procurement/KonepsOpeningAxisFieldContracts.kt \
  procurement/src/test/kotlin/bidvector/procurement/CollectionPolicyTest.kt \
  reports/evidence/m3/3a/policy-values.md \
  workflow/src/main/kotlin/bidvector/workflow/collection/CollectRequirementsUseCase.kt \
  workflow/src/test/kotlin/bidvector/workflow/collection/CollectRequirementsUseCaseTest.kt
```

## 삭제 — 신설

```bash
git rm -r -q -- \
  adapters/src/main/resources/db/migration/V36__notice_requirement_row_ordinal.sql \
  adapters/src/test/kotlin/bidvector/adapters/persistence/RequirementRowMigrationTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/qualification/RequirementStoreTestSupport.kt \
  adapters/src/test/kotlin/bidvector/adapters/requirement/RawRequirementConversionShapeTest.kt \
  app/src/test/kotlin/bidvector/app/conformance/RequirementConversionCorpusParityTest.kt \
  reports/evidence/m19/19a
```

## 실측 — 버릴 clone 에서

| 걸음 | 결과 |
| --- | --- |
| ① 복원 · 삭제 명령 | 둘 다 exit **0** |
| ② 건드린 수 | 고친 파일 **36** 복원 · 신설 **6** 삭제 |
| ③ 원천과의 차이 | `git diff --cached --name-only <원천>` **빈 출력** · 추적 밖 잔여 **0** |
| ④ ~ ⑥ compile · test · 게이트 | **트리 동일성으로 갈음한다** — 되돌린 뒤의 `git write-tree` 가 원천의 트리 해시와 **같다**(`ef7b79071424a70548646f990c58a446d51d7757`). 그 트리는 main 의 그 커밋이고 그 커밋의 CI 가 판정이다 |

verifier 가 볼 것: `git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 복원·삭제 경로>` 에 나오는 경로가 **전부
`reports/evidence/m19/19a/` 아래의 신설 파일**인가 · `git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력인가.

## 스키마를 넘는 되돌림 — V36 이 적용된 DB

위 복원은 **코드와 마이그레이션 파일**을 되돌린다. V36 이 이미 적용된 DB 는 그대로 남는다 — 그 세계의 사실은 셋이다.

1. **앞 판의 읽기는 선다** — 요건 행을 읽는 문장은 새 두 열을 고르지 않고 순번 차례로 읽는다. 같은 순번의 행이 둘
   이상인 공고는 그 차례가 정해지지 않는다(평가가 기록 전용이라 화면 판정에는 닿지 않는다).
2. **앞 판의 쓰기는 서지 않는다** — 앞 판의 INSERT 에 자리 번호 열이 없고 그 열은 NOT NULL 이다. 조용히 틀리게
   적히지 않고 **거절된다**. 그러므로 앞 판으로 되돌릴 때는 **요건 수집 러너를 먼저 멈춘다**(타이머가 설치돼 있다면
   그 타이머부터). 이 둘은 문장을 읽어 낸 판단이고 **앞 판 코드를 V36 위에 얹어 돌려 보지는 않았다** — 검증 레인의 표적이다.
3. **스키마까지 되돌리는 것은 별 slice 다** — 파일을 지워 되돌리지 않는다. 새 마이그레이션이 기본 키를 (공고번호,
   차수, 순번)으로 되돌리고 두 열을 떨군다. 그 앞에 **넓힌 키로만 담기는 공고**의 요건을 지워야 한다(헤더를 지우면
   자식 행이 함께 지워지고 그 공고는 다시 후보가 된다) — 데이터를 지우는 운영자 걸음이고 이 문서가 실행하지 않는다.

**세는 질의** — 한 (공고번호, 차수) 안에 같은 순번이 둘 이상인 공고의 수다. 0 이면 옛 키가 전부를 담는다.

```sql
SELECT count(*) FROM (
    SELECT DISTINCT notice_number, notice_round
    FROM notice_requirement_row
    GROUP BY notice_number, notice_round, serial_no
    HAVING count(*) > 1
) AS widened;
```

이 문장은 버릴 DB 의 표본 행으로 돌려 보았다 — 공고 넷(순번이 전부 다른 것 · 같은 순번 둘 · 같은 순번 셋 · 순번
하나) 가운데 **2** 를 냈다. 운영에는 돌리지 않았다(지금 그 표의 운영 행은 0 이다 — 요건 수집이 돈 적이 없다).
주력분야 열은 되돌리면 그 값을 잃는다 — 다시 얻는 길은 그 공고의 재수집뿐이다.
