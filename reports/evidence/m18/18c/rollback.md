# M18 / 18c — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 착수 base 인 고정 main
커밋 `7e6b623d573b90e2089141b4f7a88da4d5b13bdb` 다 — 움직이는 `origin/main` 이 아니다.

- **ⓐ 그 SHA 에 이 slice 가 없다** — 첫 산출물 커밋으로 `git merge-base --is-ancestor <첫 커밋> <원천>`
  이 exit **1**(조상 아님). 그러므로 이 복원이 머지 순간 아무것도 지우지 않는다.
- **ⓑ 셋째 단언 — 원천 선택이 결과를 바꾸지 않는다.** 복원 목록 **63** 파일이 착수 base 와 **그 사이에
  움직인 main**(계약 PR 머지분)에서 **같은 blob** 이다(다른 파일 **0** · 원천에 없는 파일 **0**). 그래서
  「머지 전이면 병합된 main 에서 복원」 규율과 이 문서의 원천이 같은 트리를 낸다. **머지 뒤에는 그 병합
  커밋을 원천으로 다시 센다** — 그때 이 단언을 재측정한다.
- **삭제 목록 열하나는 원천에 없다**(각각 `git cat-file -e <원천>:<경로>` 실패) · evidence 디렉터리도
  원천의 `ls-tree` 에 **빈 출력**이다.
- **목록은 기계 산출이다** — `git diff --name-only --diff-filter=M|A <원천>..<실측 HEAD>` 의 출력이고
  손으로 고치지 않았다. 이름 변경·삭제(`D`·`R`·`C`)는 **0** 이라 목록 꼴이 둘로 끝난다.
- **수정 라운드 1 에서 목록이 자랐고 라운드 2 에서는 그대로다** — 복원 57 → **63**(r1 이 고친 여섯:
  공고 행 편성과 merge, 질의 값 전처리와 그것을 쓰는 세 컨트롤러), 삭제 8 → **11**(r1 이 커밋한
  evidence 세 파일). 라운드 2 가 고친 파일 여섯은 **전부 이미 그 목록 안**이었다 — 앞 라운드의 목록을
  같은 명령으로 다시 산출해 `comm` 양방향 공집합을 확인했다(M 63 = 63 · A 11 = 11). 빠진 항목 **0**.

**머지 뒤에 되돌리는 길은 PR revert** 이고 이 문서가 아니다.

**되돌릴 운영 변경은 없다.** 마이그레이션을 만들지 않았고(계약), 운영 env 키를 늘리지 않았으며, 운영
DB 에 닿지 않았다. 운영자가 **재수집 걸음을 이미 돈 뒤**에 되돌리는 세계라면 복원만으로 그 걷기가
사라지지는 않는다 — 남는 것은 `notice` 의 상태 칸이 몇 행에서 취소가 된 것이고, 복원된 코드에서 그
상태는 **후보 술어가 이미 제외하는 값**이라(입찰 가능 상태 집합 밖) 목록에 더 드러나는 것이 없다.

## 복원 — 고친 파일 63

```bash
git restore --source=7e6b623d573b90e2089141b4f7a88da4d5b13bdb --staged --worktree -- \
  adapters/src/main/kotlin/bidvector/adapters/evaluation/JdbcCandidateSource.kt \
  adapters/src/main/kotlin/bidvector/adapters/persistence/JdbcNoticeRepository.kt \
  adapters/src/main/kotlin/bidvector/adapters/persistence/NoticeRow.kt \
  adapters/src/main/kotlin/bidvector/adapters/persistence/NoticeRowMerge.kt \
  adapters/src/main/kotlin/bidvector/adapters/persistence/Sql.kt \
  adapters/src/main/kotlin/bidvector/adapters/retention/FieldConceptPiiAxis.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/JdbcCandidateSourceTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/JdbcNoticeByIdRevisionTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/ml/JdbcCompetitionSampleSourceTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/notice/JdbcNoticeSearchTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/opening/OpeningViewDbFixture.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/BaseAmountMergeGuardTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/ItemAtomicityTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/NoticeBusinessClassificationPersistenceTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/NoticeFindRoundTripTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/NoticeVersioningTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/PersistenceTestSupport.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/PrecedenceLabelColumnTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/PrecedenceMutationTest.kt \
  app/src/main/kotlin/bidvector/app/collection/CollectionLines.kt \
  app/src/main/kotlin/bidvector/app/http/BidPriceRequestController.kt \
  app/src/main/kotlin/bidvector/app/http/BidWorksheetResponses.kt \
  app/src/main/kotlin/bidvector/app/http/DeclaredValue.kt \
  app/src/main/kotlin/bidvector/app/http/ErrorBody.kt \
  app/src/main/kotlin/bidvector/app/http/NoticeSearchController.kt \
  app/src/main/kotlin/bidvector/app/http/OpeningResultController.kt \
  app/src/main/kotlin/bidvector/app/http/SuggestionController.kt \
  app/src/main/kotlin/bidvector/app/wiring/SuggestionQuery.kt \
  app/src/test/kotlin/bidvector/app/collection/CollectionRunnerTest.kt \
  app/src/test/kotlin/bidvector/app/evaluation/CommitRunE2EFixture.kt \
  app/src/test/kotlin/bidvector/app/http/BidPriceRequestE2ETest.kt \
  app/src/test/kotlin/bidvector/app/http/EvaluationDryRunBidNowE2ETest.kt \
  app/src/test/kotlin/bidvector/app/http/EvaluationDryRunE2ETest.kt \
  app/src/test/kotlin/bidvector/app/http/NoticeSearchProductionE2ETest.kt \
  app/src/test/kotlin/bidvector/app/http/OpenApiNoticeSearchContractTest.kt \
  app/src/test/kotlin/bidvector/app/http/OpenApiOpeningResultContractTest.kt \
  app/src/test/kotlin/bidvector/app/http/OpenApiSpecSupport.kt \
  app/src/test/kotlin/bidvector/app/http/OpenApiSuggestionContractTest.kt \
  app/src/test/kotlin/bidvector/app/http/OpeningResultProductionE2ETest.kt \
  app/src/test/kotlin/bidvector/app/http/SuggestionEndpointTest.kt \
  app/src/test/kotlin/bidvector/app/http/SuggestionProductionE2ETest.kt \
  bidding/src/main/kotlin/bidvector/bidding/ActiveBidCapacity.kt \
  config/quality/architecture-policy.properties \
  config/quality/gate-tests.properties \
  docs/discovery/capability-map.md \
  docs/runbook/m7-7f-production.md \
  openapi/bidvector-operator-api.yaml \
  procurement/src/main/kotlin/bidvector/procurement/Canonicalize.kt \
  procurement/src/main/kotlin/bidvector/procurement/CollectionPolicy.kt \
  procurement/src/main/kotlin/bidvector/procurement/FieldConcept.kt \
  procurement/src/main/kotlin/bidvector/procurement/NoticeRepository.kt \
  procurement/src/main/kotlin/bidvector/procurement/NoticeStatus.kt \
  procurement/src/test/kotlin/bidvector/procurement/CollectionPolicyTest.kt \
  reports/evidence/m3/3a/policy-values.md \
  web/src/api/generated/operator-api.ts \
  workflow/src/main/kotlin/bidvector/workflow/collection/CollectionReport.kt \
  workflow/src/main/kotlin/bidvector/workflow/collection/SlotTally.kt \
  workflow/src/main/kotlin/bidvector/workflow/evaluation/UnjudgedQualificationAxis.kt \
  workflow/src/main/kotlin/bidvector/workflow/suggestion/ListSuggestionsUseCase.kt \
  workflow/src/test/kotlin/bidvector/workflow/collection/CollectNoticesUseCaseTest.kt \
  workflow/src/test/kotlin/bidvector/workflow/collection/CollectionTestSupport.kt \
  workflow/src/test/kotlin/bidvector/workflow/evaluation/EvaluationTestFixtures.kt \
  workflow/src/test/kotlin/bidvector/workflow/suggestion/ListSuggestionsUseCaseTest.kt
```

## 삭제 — 신설 열하나와 evidence 디렉터리

`git restore` 는 원천에 없는 파일을 지우지 않는다. 아래 목록은 `git diff --name-status` 산출이라
**아직 추적되지 않은 파일을 보지 못한다** — 이 문서 자신이 생성 시점에 그랬다. 그래서 전칭식으로
받는다: **`reports/evidence/m18/18c/` 아래 전부가 신설**이고(그 디렉터리는 원천에 없다) 되돌릴 때 그
디렉터리를 통째로 지운다. 열거와 「원천에 없음」 확인은 되돌리는 시점에 재산출한다.

```bash
git rm -rf --quiet -- \
  adapters/src/main/kotlin/bidvector/adapters/persistence/CandidateSql.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/NoticeKindTransitionTest.kt \
  procurement/src/main/kotlin/bidvector/procurement/NoticeKind.kt \
  procurement/src/test/kotlin/bidvector/procurement/NoticeKindTest.kt \
  tools/census/effective-round-cancel-census.sql \
  workflow/src/main/kotlin/bidvector/workflow/suggestion/SuggestionOrder.kt \
  workflow/src/test/kotlin/bidvector/workflow/collection/CollectNoticesTallyTest.kt \
  reports/evidence/m18
```

## 되돌림 자체의 실측 (버릴 clone)

**명령을 문서에서 뽑아 돌렸다** — 위 두 블록을 손으로 베끼지 않고 기계 산출 목록을 그대로 넘겼다.

| 잰 것 | 결과 |
| --- | --- |
| ① 명령 exit | `git restore` **0** · `git rm` **0** |
| ② 되돌림이 바꾼 것(index vs 실측 HEAD) | **M 63 · D 11** — 복원 목록과 삭제 목록 그대로다 |
| ③ 원천과의 diff | 추적 파일 diff **0 줄** · 스테이징 diff **0 줄** · 남은 미추적 **0** |
| ④·⑤ 컴파일·test | **트리 동일성으로 갈음한다**(아래 ⑥) — 복원된 트리가 원천 커밋의 트리와 **같은 객체**라 그 자리에서 돌리는 컴파일·test 는 이 복원이 아니라 원천을 재는 것이다. 다시 돌리지 않았다 |
| ⑥ 트리 동일성 | `git write-tree` == `git rev-parse <원천>^{tree}` — 둘 다 `8c374f2508f960ed53910f94c58f7d79245f2d80` |
| ⑥ 게이트 | 같은 사유로 갈음한다. 원천은 main 의 커밋이고 그 트리의 게이트는 main 의 것이다 |

**표지 계수 — 「내 표지 0 · 남의 표지 보존」** (종료 코드가 아니라 이 계수로 완료를 본다)

| 축 | 결과 |
| --- | --- |
| 내 표지 — slice 표지가 나오는 추적 파일 수 | **0** |
| 내 표지 — 공고 종류 타입 이름이 나오는 파일 수 | **0** |
| 내 표지 — 표시 순서 타입 이름이 나오는 파일 수 | **0** |
| 내 표지 — 반복 거부 전처리 이름이 나오는 파일 수(수정 라운드가 더한 것) | **0** |
| 내 표지 — C0 조사 질의 파일 | **없다** |
| 내 표지 — 종류 관측 계수 술어 이름이 나오는 파일 수 | **0** |
| 내 표지 — 거부 표면 봉인 interface 이름이 나오는 파일 수 | **0** |
| 남의 표지 — 17I 가 등재한 업종제한 계약 행 | **1 줄**(그대로) |
| 남의 표지 — 17F-role 의 조사 통로 스크립트 | **있다**(그대로) |
| 남의 표지 — main 의 web 리디자인 화면이 제안 목록을 부르는 줄 | **2 줄**(그대로) |

**실측 HEAD**: `0314505b2f5e108f68ea514656746c532e9231a7` — **마지막 evidence 전 커밋**이다(cr r2 LOW-f 가 이름을 정정했다: 앞 판은
이 자리를 「마지막 산출물 커밋」이라 적었는데 그 커밋은 evidence 두 파일만 바꾼 것이었다. **유효성에는
영향이 없다** — 늦게 재는 쪽이 보수적이고, 복원 대상이 그 뒤로 움직이지 않는 자리이면 그것으로 족하다.
틀린 것은 이름뿐이었다). 이 40자는 `git rev-parse --verify` 의 출력을 옮긴 것이고, **그 객체가
실재한다** — `git cat-file -t` 가 `commit` 를 냈다(손으로 옮긴 SHA 가 없는 객체였던 사고를 막는다).
복원 원천도 같은 확인을 지난다.

**이 뒤에 오는 커밋은 evidence 뿐이고, 그 파일은 전부 위 「삭제」 목록의 디렉터리 아래에 있다** —
원천에 없는 신설이므로 되돌림 대상이 움직이지 않는다(전칭식: `reports/evidence/m18/18c/` 전체가
신설이다. 열거와 원천 부재 확인은 verifier 가 한다).
