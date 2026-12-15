# M18 / 18d — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 이 PR 이 마지막으로
따라잡은 **main 의 고정 커밋** `7db10c2dc1df5e6cee6ecfb62d2336cc0288ecd5` 다(착수 base 가 아니다 —
착수 base 는 앞 slice 의 동결된 머리였고 그 뒤 세 번의 병합으로 원천이 여기로 왔다). 움직이는
`origin/main` 이 아니다.

**원천은 main 의 커밋 하나이고, 이 라운드에서 한 번 옮겼다.** main 이 두 번 더 움직였고(web 줄의 두
판) 이 PR 이 그것을 따라잡았다. 그래서 **셋째 단언**을 잰다 — 복원 대상 blob 이 앞 원천과 새 원천에서
같은가. **다른 것이 다섯**이고 전부 양쪽이 만진 web test 다(main 이 그 다섯을 바꿨다). 규율대로 **새
원천 기준으로 다시 셌고** 아래 수와 트리 동일성이 그 실측이다. 전제는 아래 둘이 잰다.

- **ⓐ 그 SHA 에 이 slice 가 없다** — 첫 산출물 커밋으로 `git merge-base --is-ancestor <첫 커밋> <원천>`
  이 exit **1**(조상 아님). 그러므로 이 복원이 머지 순간 아무것도 지우지 않는다.
- **ⓑ 그 SHA 가 실측 HEAD 의 조상이다** — 같은 명령이 exit **0**(이 라운드가 그것을 병합했다).
- **목록과 변경 집합이 같다** — `comm` 양방향이 **빈 출력**이다(목록에만 있는 것 0 · 변경에만 있는 것 0).
- **공유 문서 하나를 되돌린다** — 여러 slice 가 쓰는 계획 문서에서 이 slice 가 고친 것은 한 자리다.
  되돌린 뒤 그 파일이 **원천과 바이트까지 같은지**를 계수로 본다(아래 표).
- **목록은 기계 산출이다** — `git diff --name-status <원천>..<실측 HEAD>` 의 출력이고 손으로 고치지
  않았다. 이름 변경·삭제(`D`·`R`·`C`)는 **0** 이라 목록 꼴이 둘로 끝난다: 고친 파일 **91** ·
  신설 **17**.
- **신설은 원천에 없다** — `reports/evidence/m18/18d/` 는 원천의 `ls-tree` 가 **빈 출력**이다(전칭식의
  전제). 그 디렉터리 아래가 **전부 신설**이므로 되돌릴 때 통째로 지운다. 열거와 「원천에 없음」 확인은
  되돌리는 시점에 재산출한다.

**머지 뒤에 되돌리는 길은 PR revert** 이고 이 문서가 아니다.

**되돌릴 운영 변경은 운영자의 재수집뿐이다.** 이 slice 는 운영 DB 에 닿지 않았고 마이그레이션은 열만
더하며 `UPDATE` 와 새 트리거가 없다. 운영자가 재수집을 **이미 돈 뒤**에 되돌리는 세계라면 복원만으로
그 걷기가 사라지지 않는다 — 남는 것은 `notice` 의 **열 여섯**(복원된 코드가 읽지 않는다)과 그 열에
담긴 값이다. 마이그레이션 자체를 되돌리려면 열을 떨어뜨려야 하고 그것은 **데이터 파기**이므로 이
문서의 범위가 아니다(운영 되돌림은 운영자 걸음이고 `docs/runbook` 의 절이 든다). 복원된 코드는 그 열을
읽지도 쓰지도 않으므로 **남겨 두어도 거동이 없다**.

## 복원 — 고친 파일 91

```bash
git restore --source=7db10c2dc1df5e6cee6ecfb62d2336cc0288ecd5 --staged --worktree -- \
  adapters/src/main/kotlin/bidvector/adapters/evaluation/JdbcCandidateSource.kt \
  adapters/src/main/kotlin/bidvector/adapters/evaluation/JdbcNoticeById.kt \
  adapters/src/main/kotlin/bidvector/adapters/notice/JdbcNoticeSearch.kt \
  adapters/src/main/kotlin/bidvector/adapters/persistence/JdbcCanonicalReaders.kt \
  adapters/src/main/kotlin/bidvector/adapters/persistence/JdbcNoticeRepository.kt \
  adapters/src/main/kotlin/bidvector/adapters/persistence/NoticeReconstruction.kt \
  adapters/src/main/kotlin/bidvector/adapters/persistence/NoticeRow.kt \
  adapters/src/main/kotlin/bidvector/adapters/persistence/NoticeRowMerge.kt \
  adapters/src/main/kotlin/bidvector/adapters/persistence/Sql.kt \
  adapters/src/main/kotlin/bidvector/adapters/retention/FieldConceptPiiAxis.kt \
  adapters/src/main/kotlin/bidvector/adapters/retention/NoticeAuditSnapshotAxis.kt \
  adapters/src/test/kotlin/bidvector/adapters/e2e/PipelineAssembly.kt \
  adapters/src/test/kotlin/bidvector/adapters/e2e/PipelineE2ESupport.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/CandidatePrefilterDbSupport.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/EvaluationCommitInboxProductionTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/JdbcCandidatePrefilterEqualityTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/JdbcCandidateSourceTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/JdbcNoticeByIdRevisionTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/PrefilterProbeSupport.kt \
  adapters/src/test/kotlin/bidvector/adapters/ml/JdbcCompetitionSampleSourceTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/notice/JdbcNoticeSearchTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/opening/OpeningViewDbFixture.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/BaseAmountMergeGuardTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/CleanMigrationCheckTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/CleanMigrationColumnTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/ItemAtomicityTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/MigrationLockTimeoutTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/NoticeBusinessClassificationPersistenceTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/NoticeFindRoundTripTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/NoticeKindTransitionTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/NoticeReconstructionTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/NoticeVersioningTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/PersistenceTestSupport.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/PrecedenceLabelColumnTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/PrecedenceMutationTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/PrecedenceParityTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/RawAppendOnlyTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/qualification/StoredRequirementLicenseGateTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/snapshot/SnapshotSourceTestBase.kt \
  app/src/main/kotlin/bidvector/app/collection/CollectionLines.kt \
  app/src/main/kotlin/bidvector/app/http/NoticeSearchController.kt \
  app/src/main/kotlin/bidvector/app/http/SuggestionController.kt \
  app/src/main/kotlin/bidvector/app/wiring/CollectionWiring.kt \
  app/src/main/kotlin/bidvector/app/wiring/EvaluationWiring.kt \
  app/src/main/kotlin/bidvector/app/wiring/MlShadowWiring.kt \
  app/src/main/kotlin/bidvector/app/wiring/NoticeSearchWiring.kt \
  app/src/main/kotlin/bidvector/app/wiring/PersistenceWiring.kt \
  app/src/main/kotlin/bidvector/app/wiring/SampleGaugeWiring.kt \
  app/src/test/kotlin/bidvector/app/collection/AwardCollectionE2EHarness.kt \
  app/src/test/kotlin/bidvector/app/collection/CollectionRunnerE2ETest.kt \
  app/src/test/kotlin/bidvector/app/collection/CollectionRunnerTest.kt \
  app/src/test/kotlin/bidvector/app/collection/RequirementCollectionE2ETest.kt \
  app/src/test/kotlin/bidvector/app/evaluation/CommitRunE2EFixture.kt \
  app/src/test/kotlin/bidvector/app/http/BidPriceRequestE2ETest.kt \
  app/src/test/kotlin/bidvector/app/http/ConstantTimeComparisonStructureTest.kt \
  app/src/test/kotlin/bidvector/app/http/EvaluationDryRunBidNowE2ETest.kt \
  app/src/test/kotlin/bidvector/app/http/EvaluationDryRunE2ETest.kt \
  app/src/test/kotlin/bidvector/app/http/NoticeSearchProductionE2ETest.kt \
  app/src/test/kotlin/bidvector/app/http/OpenApiNoticeSearchContractTest.kt \
  app/src/test/kotlin/bidvector/app/http/OpenApiSuggestionContractTest.kt \
  app/src/test/kotlin/bidvector/app/http/OpeningResultProductionE2ETest.kt \
  app/src/test/kotlin/bidvector/app/http/SuggestionEndpointTest.kt \
  app/src/test/kotlin/bidvector/app/http/SuggestionProductionE2ETest.kt \
  app/src/test/kotlin/bidvector/app/wiring/CollectionWiringTest.kt \
  app/src/test/kotlin/bidvector/app/wiring/KonepsRollbackArgumentsTest.kt \
  app/src/test/kotlin/bidvector/app/wiring/MlShadowWiringTest.kt \
  config/quality/architecture-policy.properties \
  config/quality/duplication-ratchet.toml \
  config/quality/gate-tests.properties \
  docs/discovery/capability-map.md \
  docs/discovery/data-dictionary.md \
  docs/runbook/m7-7f-production.md \
  milestone-18.md \
  openapi/bidvector-operator-api.yaml \
  procurement/src/main/kotlin/bidvector/procurement/Canonicalize.kt \
  procurement/src/main/kotlin/bidvector/procurement/CollectionPolicy.kt \
  procurement/src/main/kotlin/bidvector/procurement/FieldConcept.kt \
  procurement/src/main/kotlin/bidvector/procurement/NoticeFacts.kt \
  procurement/src/test/kotlin/bidvector/procurement/CanonicalizeBlankValuesTest.kt \
  procurement/src/test/kotlin/bidvector/procurement/CollectionPolicyTest.kt \
  reports/evidence/m3/3a/policy-values.md \
  web/src/api/generated/operator-api.ts \
  web/src/screens/OnboardingScreen.test.tsx \
  web/src/screens/TodayNoticesScreen.test.tsx \
  web/src/screens/WorksheetScreen.test.tsx \
  web/src/screens/screenCopy.test.tsx \
  web/src/screens/screenVocabulary.test.tsx \
  workflow/src/main/kotlin/bidvector/workflow/collection/CollectNoticesUseCase.kt \
  workflow/src/main/kotlin/bidvector/workflow/collection/CollectionReport.kt \
  workflow/src/main/kotlin/bidvector/workflow/collection/SlotTally.kt \
  workflow/src/test/kotlin/bidvector/workflow/collection/CollectNoticesTallyTest.kt
```

## 삭제 — 신설 17

`git restore` 는 원천에 없는 파일을 지우지 않는다. 아래 목록은 `--name-status` 산출이라 **아직 추적되지
않은 파일을 보지 못한다** — 그래서 evidence 는 전칭식으로 받는다(그 디렉터리 전체가 신설이다).

```bash
git rm -rf --quiet -- \
  adapters/src/main/resources/db/migration/V34__notice_facts.sql \
  adapters/src/test/kotlin/bidvector/adapters/persistence/NoticeFactsPersistenceTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/NoticeRowMergeGuardTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/NoticeUrlHostsTestSupport.kt \
  app/src/test/kotlin/bidvector/app/NoticeUrlHostsTestSupport.kt \
  app/src/test/kotlin/bidvector/app/http/NoticeFactsCardValueTest.kt \
  procurement/src/main/kotlin/bidvector/procurement/NoticeDetailUrl.kt \
  procurement/src/main/kotlin/bidvector/procurement/NoticeFactValues.kt \
  procurement/src/main/kotlin/bidvector/procurement/ResolvedNoticeFacts.kt \
  procurement/src/test/kotlin/bidvector/procurement/CollectionPolicySupport.kt \
  procurement/src/test/kotlin/bidvector/procurement/NoticeDetailUrlTest.kt \
  procurement/src/test/kotlin/bidvector/procurement/NoticeFactValuesTest.kt \
  tools/census/notice-facts-census.sql \
  reports/evidence/m18/18d
```

(위 목록의 evidence 파일 4 개는 그 디렉터리 아래에 있어 마지막 인자 하나로 함께 지워진다.)

## 되돌림 자체의 실측 (버릴 clone)

**명령을 문서에서 뽑아 돌렸다** — 위 두 블록을 손으로 베끼지 않고 기계 산출 목록을 그대로 넘겼다.

| 잰 것 | 결과 |
| --- | --- |
| ① 명령 exit | `git restore` **0** · `git rm` **0** |
| ② 되돌림이 바꾼 것(index vs 실측 HEAD) | **M 91 · D 17** — 복원 목록과 삭제 목록 그대로다 |
| ③ 원천과의 diff | 추적 파일 diff **0 줄** · 스테이징 diff **0 줄** · 남은 미추적 **0** |
| ④·⑤ 컴파일·test | **트리 동일성으로 갈음한다**(아래 ⑥) — 복원된 트리가 원천 커밋의 트리와 **같은 객체**라 그 자리에서 돌리는 컴파일·test 는 이 복원이 아니라 원천을 재는 것이다. 다시 돌리지 않았다 |
| ⑥ 트리 동일성 | `git write-tree` == `git rev-parse <원천>^{tree}` — 둘 다 같은 40자다 |
| ⑥ 게이트(`migrationOrderGate` 포함) | 같은 사유로 갈음한다. 갈음의 근거는 「HEAD 가 초록이다」가 아니라 **트리가 같은 객체다** 이다 |

**표지 계수 — 「내 표지 0 · 남의 표지 보존」** (종료 코드가 아니라 이 계수로 완료를 본다)

어휘 grep 은 **원천에 이미 있는 낱말**을 내 표지로 잘못 셀 수 있다. 그래서 축마다 **복원 뒤 수와 원천의
수를 함께** 재고 같은지를 본다.

| 축 | 복원 뒤 | 원천 | 판정 |
| --- | --- | --- | --- |
| 허용 호스트 타입 이름 | **0** | 0 | 이 slice 가 만든 이름 — 사라졌다 |
| 관측 표지 열 이름 | **0** | 0 | 〃 |
| 응답의 갈래 칸 이름 | **0** | 0 | 〃 |
| 거부 계수 이름 | **0** | 0 | 〃 |
| 조립 링크 계수 이름 | **0** | 0 | 〃 |
| 마이그레이션 파일 | **없다** | 없다 | 〃 |
| 조사 질의 파일 | **없다** | 없다 | 〃 |
| evidence 디렉터리 | **없다** | 없다 | 〃 |
| 주소 값 객체 이름 | 3 | **3** | **원천의 어휘다** — 화면 쪽의 같은 이름 셋이고 내 것이 아니다 |
| 공고 사실 운반 타입 이름 | 27 | **27** | **원천의 어휘다** — 그 이름의 파일이 원래 있고(`Notice` 가 그 안에 산다) 내가 더한 것이 아니다 |
| 남의 표지 — 18C 의 공고 종류 타입 | 19 | 19 | 보존 |
| 남의 표지 — 18C 의 표시 순서 타입 | 9 | 9 | 보존 |
| 남의 표지 — 중복 한도 파일의 그 축 값 | 원천 값 | 원천 값 | 보존(이 slice 가 내린 값이 사라졌다) |
| 남의 표지 — 구조 test 의 캐시 선언 | 4 | **4** | 보존 |
| 남의 표지 — CVE 처방의 새 판 줄 | 7 | **7** | 보존 |
| 남의 표지 — 형제 evidence **여섯** | 각 **4 파일** | 각 4 파일 | 보존 |
| 남의 표지 — 공유 계획 문서 | 원천과 **바이트 등식** | 〃 | 이 slice 가 고친 한 자리가 되돌아갔고 나머지 문면은 그대로다 |

**실측 HEAD**: `9961ef9a6a64877778223954c8dc460cf4318656` — 이 slice 의 **마지막 산출물 커밋**이다(마지막 라운드의 마지막 커밋). 이 40자는 `git rev-parse --verify`
의 출력을 옮긴 것이고 `git cat-file -t` 가 `commit` 를 냈다(없는 객체를 손으로 적는 사고를 막는다).
복원 원천도 같은 확인을 지난다.

**이 뒤에 오는 커밋은 evidence 뿐이고, 그 파일은 전부 위 「삭제」 목록의 디렉터리 아래에 있다** —
원천에 없는 신설이므로 되돌림 대상이 움직이지 않는다(전칭식: `reports/evidence/m18/18d/` 전체가
신설이다. 열거와 원천 부재 확인은 verifier 가 한다).
