# M19 / 19c — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 이 브랜치가 마지막으로
따라잡은 **main 의 고정 커밋** `2c901299c2c5db4fa06bbdff9345e1a5bbbd7393` 다(#281 머지 — 움직이는 `origin/main` 이 아니다).

**실측 HEAD: `e0056a28f605ca20e0960bf8ba9fc688bd76135d`** — 마지막 산출물 커밋이다(리뷰 뒤 수정 라운드의 끝). 그 뒤의 커밋은
`reports/evidence/m19/19c/` 아래뿐이고 그 디렉터리는 **원천에 없는 신설**이다(원천의 `ls-tree` 가 빈 출력).

- **ⓐ 원천에 이 slice 가 없다** — 첫 커밋으로 `git merge-base --is-ancestor <첫 커밋> <원천>` 이 exit **1**.
- **ⓑ 원천이 실측 HEAD 의 조상이다** — 같은 명령이 exit **0**.
- **셋째 단언(원천을 옮겼다 — 착수 base `8e06120e6` → 위 원천)** — 고친 파일 32 의 blob 이 두 커밋에서
  같은가: `git diff --name-only <착수 base> <원천> -- <고친 파일들>` 이 **빈 출력**이다(그 사이 main 이
  움직인 것은 밀스톤 문서 둘이고 이 목록 밖이다).
- **목록은 기계 산출이다** — `git diff --name-status <원천>..<실측 HEAD>`. 고친 파일 **32** · 신설 **6**
  (그 가운데 넷이 이 evidence) · 삭제·이름 변경 **0**. 수정 라운드가 고친 파일 넷을 더했고 목록을 다시 냈다.
- 운영에 되돌릴 것이 없다 — 마이그레이션 0 · 운영 DB 접촉 0. **머지 뒤에 되돌리는 길은 PR revert** 다.

## 복원 — 고친 파일 32

```bash
git restore --source=2c901299c2c5db4fa06bbdff9345e1a5bbbd7393 --staged --worktree -- \
  adapters/src/main/kotlin/bidvector/adapters/bidding/BiddingSql.kt \
  adapters/src/main/kotlin/bidvector/adapters/bidding/JdbcNoticeProjectionQuery.kt \
  adapters/src/test/kotlin/bidvector/adapters/bidding/NoticeProjectionQueryTest.kt \
  app/src/main/kotlin/bidvector/app/http/BidCaseResponses.kt \
  app/src/test/kotlin/bidvector/app/http/BidCaseEndpointTest.kt \
  app/src/test/kotlin/bidvector/app/http/InMemoryBidCaseStore.kt \
  app/src/test/kotlin/bidvector/app/http/OpenApiBidCaseContractTest.kt \
  docs/discovery/capability-map.md \
  openapi/bidvector-operator-api.yaml \
  web/config/journey-specs.txt \
  web/e2e/harness/fixtures/notice-list.json \
  web/e2e/harness/opening-axis.mjs \
  web/e2e/harness/opening-axis.test.mjs \
  web/scripts/screen-vocabulary-registry.mjs \
  web/src/api/generated/operator-api.ts \
  web/src/display/caseDisplay.test.ts \
  web/src/display/caseDisplay.ts \
  web/src/display/noticeDisplay.ts \
  web/src/screens/BidBoxCard.test.tsx \
  web/src/screens/BidBoxCard.tsx \
  web/src/screens/BidBoxScreen.test.tsx \
  web/src/screens/NoticeCard.tsx \
  web/src/screens/ResultCard.tsx \
  web/src/screens/ResultsScreen.test.tsx \
  web/src/screens/TodayNoticesScreen.test.tsx \
  web/src/screens/TodayNoticesScreen.tsx \
  web/src/screens/WorksheetScreen.test.tsx \
  web/src/screens/WorksheetScreen.tsx \
  web/src/screens/screenCopy.test.tsx \
  web/src/screens/screenVocabulary.test.tsx \
  workflow/src/main/kotlin/bidvector/workflow/bidding/BiddingPorts.kt \
  workflow/src/test/kotlin/bidvector/workflow/bidding/BidCaseWorkflowTest.kt
```

## 삭제 — 신설

```bash
git rm -r -q -- \
  web/e2e/journey/notice-rounds.spec.ts \
  web/src/screens/NoticeRoundSignal.tsx \
  reports/evidence/m19/19c
```

## 실측 — 버릴 clone 에서 (수정 라운드 뒤에 다시 쟀다)

| 걸음 | 결과 |
| --- | --- |
| ① 복원 · 삭제 명령 | 둘 다 exit **0** |
| ② 건드린 수 | 고친 파일 **32** 복원 · 신설 **6** 삭제 |
| ③ 원천과의 차이 | `git diff --cached --name-only <원천>` **빈 출력** · 추적 밖 잔여 **0** |
| ④ ~ ⑥ compile · test · 게이트 | **트리 동일성으로 갈음한다** — 되돌린 뒤의 `git write-tree` 가 원천의 트리 해시와 **같다**(`ef7b79071424a70548646f990c58a446d51d7757`). 그 트리는 main 의 그 커밋이고 그 커밋의 CI 가 판정이다 |

verifier 가 볼 것: `git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 복원·삭제 경로>` 에 나오는 경로가 **전부
`reports/evidence/m19/19c/` 아래의 신설 파일**인가 · `git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력인가.
