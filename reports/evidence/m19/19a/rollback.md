# M19 / 19a — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 이 브랜치가 마지막으로
따라잡은 **main 의 고정 커밋** `c7474217eeeedd980d57799b54c2671d77ef7de2` 다(#282 머지 — 움직이는 `origin/main` 이 아니다).

**실측 HEAD: `f99964c86fc88300d3fd8c64f8264e2d8e28557f`** — 마지막 산출물 커밋이다(main 병합 뒤에 왔다). 그 뒤의 커밋은 `reports/evidence/m19/19a/` 아래뿐이고 그
디렉터리는 **원천에 없는 신설**이다(원천의 `ls-tree -- reports/evidence/m19/19a/` 가 빈 출력).

- **ⓐ 원천에 이 slice 가 없다** — 첫 커밋으로 `git merge-base --is-ancestor <첫 커밋> <원천>` 이 exit **1**.
- **ⓑ 원천이 실측 HEAD 의 조상이다** — 같은 명령이 exit **0**.
- **셋째 단언(원천을 옮겼다 — 앞 원천 `2c901299c` → 위 원천)** — 고친 파일 36 의 blob 이 두 원천에서 같은가:
  **하나가 다르다**(`docs/discovery/capability-map.md` — main 이 같은 문서의 다른 행을 고쳤다). 규율대로 **새 원천 기준으로
  다시 셌고** 아래 수와 트리 동일성이 그 실측이다.
- **목록은 기계 산출이다** — `git diff --name-status <원천>..<실측 HEAD>`. 고친 파일 **36** · 신설 **9**
  (그 가운데 넷이 이 evidence) · 삭제·이름 변경 **0**.
- **머지 뒤에 되돌리는 길은 PR revert** 다. 운영에 반입된 뒤의 되돌림은 아래 「스키마를 넘는 되돌림」이 든다.

## 복원 — 고친 파일 36

```bash
git restore --source=c7474217eeeedd980d57799b54c2671d77ef7de2 --staged --worktree -- \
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
| ② 건드린 수 | 고친 파일 **36** 복원 · 신설 **9** 삭제 |
| ③ 원천과의 차이 | `git diff --cached --name-only <원천>` **빈 출력** · 추적 밖 잔여 **0** |
| ④ ~ ⑥ compile · test · 게이트 | **트리 동일성으로 갈음한다** — 되돌린 뒤의 `git write-tree` 가 원천의 트리 해시와 **같다**(`b4c822ee9674d729e5f87db0dbca226fdee9fa01`). 그 트리는 main 의 그 커밋이고 그 커밋의 CI 가 판정이다 |

verifier 가 볼 것: `git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 복원·삭제 경로>` 에 나오는 경로가 **전부
`reports/evidence/m19/19a/` 아래의 신설 파일**인가 · `git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력인가.

## 스키마를 넘는 되돌림 — V36 이 적용된 DB

위 복원은 **코드와 마이그레이션 파일**을 되돌린다. V36 이 이미 적용된 DB 는 그대로 남는다 — 그 세계의 사실은 넷이다.

0. **그 상태로 가는 승인된 길은 가드가 막는다.** 운영에 반입된 뒤 앞 release 의 이미지로 되돌리려 하면 되돌림 스크립트와
   반입 스크립트가 둘 다 「떠 있는 release 가 가려는 release 에 없는 마이그레이션을 실었다」로 **exit 3** 에 선다(runbook 의
   「DB 를 넘는 경우 — 멈춘다」). 선택은 둘이고 운영자 결정이다 — 고친 release 로 앞으로 가거나 반입 직전 백업을 복원한다.
   **요건 행을 지우는 걸음은 그 선택이 정해진 뒤에 한다**(runbook 의 요건 수집 절 「끄는 법」이 그 순서를 든다). 아래 1 · 2 는
   그 가드 너머 — 앞 판의 코드가 V36 위에 선 세계 — 의 사실이다.
1. **앞 판의 읽기는 선다** — 요건 행을 읽는 문장은 새 두 열을 고르지 않고 순번 차례로 읽는다. 같은 순번의 행이 둘
   이상인 공고는 그 차례가 정해지지 않는다(평가가 기록 전용이라 화면 판정에는 닿지 않는다).
2. **앞 판은 행이 있는 수집을 적지 못한다** — 앞 판의 INSERT 에 자리 번호 열이 없고 그 열은 NOT NULL 이다. 조용히 틀리게
   적히지 않고 **거절된다**. 행이 없는 답(수집 실패 · 행 0 의 수집)은 헤더만 적으므로 선다. 그러므로 어느 길이든 **요건 수집
   타이머를 먼저 끈다.** 1 · 2 는 문장을 읽어 낸 판단이고 그 실측의 정본은 PR 의 검증 판정 코멘트다. 앞 판의 app 이 V36 이
   적용된 DB 위에서 **뜨는가**는 마이그레이션 도구가 자기보다 앞선 version 을 무시하는 기본 거동에 기댄다 — 이 저장소는 그
   값을 따로 정하지 않고, 실행으로 확인하지 않았다.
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
