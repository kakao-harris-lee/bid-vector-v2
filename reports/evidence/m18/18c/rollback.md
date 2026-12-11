# M18 / 18c — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. **복원 원천을 옮겼다**(계약 갱신 ⑤):
verifier 직전의 main 병합으로 이 브랜치가 고정 main 커밋 `52e1999af15235ca4deebadd45516754b0b64191`
를 품었으므로, 되돌림의 원천은 **그 SHA** 다(착수 base 가 아니고, 움직이는 `origin/main` 도 아니다).

- **ⓐ 그 SHA 에 이 slice 가 없다** — 첫 산출물 커밋으로 `git merge-base --is-ancestor <첫 커밋> <원천>`
  이 rc **1**(조상 아님). 그러므로 이 복원이 머지 순간 아무것도 지우지 않는다.
- **ⓑ 셋째 단언 — 비교 상대를 밝혀 센다.** 복원 목록 **64** 가운데 **다른 blob 은 0** 이다 —
  비교 상대는 **앞 원천**(`38e76272c`)과 **이번 원천**(`52e1999af`)이고, 그 사이의 두 PR(외부 CVE
  처방 · 구조 test 의 javap 한 번 읽기)이 이 slice 의 경로를 하나도 건드리지 않았기 때문이다(그 둘이
  들인 13 경로와 이 slice 의 75 경로가 `comm -12` **빈 출력**). 그래서 원천을 옮겨도 되돌리는 결과가
  같다. 앞선 병합 라운드 가운데 한 번은 둘이 달랐고(runbook · capability-map) 그때는 **새 원천 기준
  으로 다시** 세어 내 줄 0 · 남의 줄 보존을 확인했다.
- **삭제 목록 열하나는 새 원천에 없다**(각각 `git cat-file -e <원천>:<경로>` 실패) · evidence
  디렉터리도 새 원천의 `ls-tree` 에 빈 출력이다.
- **목록은 기계 산출이다** — `git diff --name-only --diff-filter=M|A <새 원천>..<실측 HEAD>` 의
  출력이다. 복원 **64** · 삭제 **11** 로 앞 라운드와 같고(`comm` 양방향 공집합) `D`·`R`·`C` **0**
  이다 — 이 따라잡기는 복원 대상을 늘리지 않았다(들어온 것이 전부 다른 부모 쪽이다).

**머지 뒤에 되돌리는 길은 PR revert** 이고 이 문서가 아니다.

**되돌릴 운영 변경은 없다.** 마이그레이션을 만들지 않았고, 운영 env 키를 늘리지 않았으며, 운영 DB 에
닿지 않았다. 운영자가 **재수집 걸음을 이미 돈 뒤**에 되돌리는 세계라면 복원만으로 그 걷기가 사라지지는
않는다 — 남는 것은 `notice` 의 상태 칸이 몇 행에서 취소가 된 것이고, 복원된 코드에서 그 상태는
**후보 술어가 이미 제외하는 값**이라(입찰 가능 상태 집합 밖) 목록에 더 드러나는 것이 없다.

## 복원 — 고친 파일 64

```bash
git restore --source=52e1999af15235ca4deebadd45516754b0b64191 --staged --worktree -- \
  adapters/src/main/kotlin/bidvector/adapters/evaluation/JdbcCandidateSource.kt \
  adapters/src/main/kotlin/bidvector/adapters/persistence/JdbcNoticeRepository.kt \
  adapters/src/main/kotlin/bidvector/adapters/persistence/NoticeRow.kt \
  adapters/src/main/kotlin/bidvector/adapters/persistence/NoticeRowMerge.kt \
  adapters/src/main/kotlin/bidvector/adapters/persistence/Sql.kt \
  adapters/src/main/kotlin/bidvector/adapters/retention/FieldConceptPiiAxis.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/EvaluationAdapterDependencyTest.kt \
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
**아직 추적되지 않은 파일을 보지 못한다**. 그래서 전칭식으로 받는다: **`reports/evidence/m18/18c/`
아래 전부가 신설**이고(그 디렉터리는 원천에 없다 — `git ls-tree` 빈 출력) 되돌릴 때 **그** 디렉터리만
통째로 지운다. 열거와 「원천에 없음」 확인은 되돌리는 시점에 재산출한다.

**한 칸 위를 지우면 안 된다**(이 라운드의 실측이 잡았다). 앞 판은 `reports/evidence/m18` 를 지웠는데,
그때는 새 원천에 그 디렉터리가 없었다. 병합이 들여온 지금의 원천에는 **형제 slice 와 chore 의 evidence** 가
그 아래 있다 — 한 칸 위를 지우면 남의 산출물까지 지워져 되돌린 트리가 원천과 달라진다(그 판의 실측:
`D` 19 · 트리 불일치 · 원천과 diff 1641 줄). 전칭식의 범위는 **이 slice 의 디렉터리**다.

```bash
git rm -rf --quiet -- \
  adapters/src/main/kotlin/bidvector/adapters/persistence/CandidateSql.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/NoticeKindTransitionTest.kt \
  procurement/src/main/kotlin/bidvector/procurement/NoticeKind.kt \
  procurement/src/test/kotlin/bidvector/procurement/NoticeKindTest.kt \
  tools/census/effective-round-cancel-census.sql \
  workflow/src/main/kotlin/bidvector/workflow/suggestion/SuggestionOrder.kt \
  workflow/src/test/kotlin/bidvector/workflow/collection/CollectNoticesTallyTest.kt \
  reports/evidence/m18/18c
```

## 되돌림 자체의 실측 (버릴 clone)

**명령을 문서에서 뽑아 돌렸다** — 위 두 블록을 손으로 베끼지 않고 기계 산출 목록을 그대로 넘겼다.

| 잰 것 | 결과 |
| --- | --- |
| ① 명령 exit | `git restore` **0** · `git rm` **0** |
| ② 되돌림이 바꾼 것(index vs 실측 HEAD) | **M 64 · D 11** — 복원 목록과 삭제 목록 그대로다 |
| ③ 원천과의 diff | 추적 파일 diff **0 줄** · 스테이징 diff **0 줄** · 남은 미추적 **0** |
| ④·⑤ 컴파일·test | **트리 동일성으로 갈음한다**(아래 ⑥) — 복원된 트리가 원천 커밋의 트리와 **같은 객체**라 그 자리에서 돌리는 컴파일·test 는 이 복원이 아니라 원천을 재는 것이다 |
| ⑥ 트리 동일성 | `git write-tree` == `git rev-parse <원천>^{tree}` — 둘 다 `8787b91788e4073e4cf39493ead26c756b08231a` |
| ⑥ 게이트 | 같은 사유로 갈음한다. 원천은 main 의 병합 커밋이고 그 트리의 게이트는 main 의 것이다 |

**표지 계수 — 「내 표지 0 · 남의 표지 보존」.** 표지는 **새 원천에 없는 어휘**에서 골랐고, 함께 만진
두 파일은 양쪽을 각각 센다.

| 축 | 되돌린 트리에서 |
| --- | --- |
| 내 표지 — slice 표지 / 공고종류 / 표시순서 / 반복거부 전처리 / 계수 술어 / 봉인 interface | 전부 **0** |
| 내 표지 — runbook 의 재수집 절 표지(`14.7b`) · C0 질의 파일 언급 | 둘 다 **0** |
| 내 표지 — capability-map 의 `OPEN-18C-` 행 | **0**(갈래 넷 문장도 0) |
| 내 표지 — C0 조사 질의 파일 | **없다** |
| 내 표지 — 이 라운드가 더한 test 둘(끝점 · 실 DB) | 둘 다 **0** |
| **남의 표지 — #256 pulse 의 runbook 문단**(`왜 매시간인가`) | **3**(그대로) |
| **남의 표지 — #248 이 고친 읽기 범위 OPEN 행의 새 문면** | **1**(그대로) |
| **남의 표지 — 형제 slice 의 evidence 디렉터리** | `18a` · `18r1` · `18r2` 셋 다 **남았다** |
| **남의 표지 — #253 이 들인 web 산출물 셋**(제삼자 고지 · 출처 게이트 · 번들 꼴 하네스) | 셋 다 **있다** |
| **남의 표지 — 외부 CVE 처방**(`docker/caddy/go.mod` 의 압축 모듈 판) | 새 판 그대로 · 그 chore 의 evidence 디렉터리도 **있다** |
| **남의 표지 — 구조 test 의 javap 한 번 읽기**(`APP_CLASS_OUTPUTS`) | **3 자리** 그대로 · 그 chore 의 evidence 디렉터리도 **있다** |
| 남의 표지 — 17I 업종제한 계약 행 / 17F-role 조사 통로 / main 리디자인 화면 | 1 줄 / 있다 / 2 줄 — 전부 그대로 |

**실측 HEAD**: `662ee2ab342e4e2cc95db658812ba8ae350c0527` — 이 slice 의 **마지막 산출물 커밋**이다. 이 40자는 `git rev-parse --verify` 의 출력이고, `git cat-file -t` 가 `commit`
를 내어 **그 객체가 실재함**을 확인했다(복원 원천도 같은 확인을 지난다).

**이 뒤에 오는 커밋은 evidence 뿐이고, 그 파일은 전부 위 「삭제」 목록의 디렉터리 아래에 있다** —
원천에 없는 신설이므로 되돌림 대상이 움직이지 않는다(전칭식: `reports/evidence/m18/18c/` 전체가
신설이다. 열거와 원천 부재 확인은 verifier 가 한다).
