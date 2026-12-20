# M19 / 19b — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 이 브랜치가 마지막으로
따라잡은 **main 의 고정 커밋** `9271fe0a055f1ac49a782e040049be2175a27b64` 다(#286 머지 — 움직이는 `origin/main` 이 아니다).

**실측 HEAD: `61e71d57bce3f3f13828081ecef07b270e12e6e7`** — 마지막 산출물 커밋 **뒤에 온 main 병합 커밋**이다(실측 자리는 그 병합 커밋이다). 그 뒤의 커밋은 `reports/evidence/m19/19b/` 아래뿐이고 그
디렉터리는 **원천에 없는 신설**이다(원천의 `ls-tree -- reports/evidence/m19/19b/` 가 빈 출력).

- **ⓐ 원천에 이 slice 가 없다** — 첫 커밋으로 `git merge-base --is-ancestor <첫 커밋> <원천>` 이 exit **1**.
- **ⓑ 원천이 실측 HEAD 의 조상이다** — 같은 명령이 exit **0**.
- **셋째 단언(원천을 옮겼다 — 착수 base `2a6c7502e` → 위 원천)** — 고친 파일 12 의 blob 이 두 커밋에서 같은가:
  **셋이 다르다**(게이트 등재 장부 · capability map · 운영 runbook — main 이 같은 파일의 다른 자리를 고쳤다). 규율대로 **새 원천
  기준으로 다시 셌고** 아래 수와 트리 동일성이 그 실측이다.
- **목록은 기계 산출이다** — `git diff --name-status <원천>..<실측 HEAD>`. 고친 파일 **12** · 신설 **12**
  (그 가운데 넷이 이 evidence 다) · 삭제·이름 변경 **0**.
- **마이그레이션이 없다** — 스키마를 넘지 않는다. 운영에 반입된 뒤에도 앞 release 의 이미지로 되돌리는 길이 그대로 선다
  (이 slice 가 더하는 것은 읽기 질의 하나다). **머지 뒤에 되돌리는 길은 PR revert** 다.
- **되돌리면 무엇이 돌아오는가** — 후보가 「마감 창 안의 공고 전부」로 넓어진다. 낭비는 fail-safe 쪽이다(쿼터를 더 쓰는
  쪽이고 판정을 틀리는 쪽이 아니다). 그동안 적힌 요건 행은 그대로 읽힌다 — 이 slice 는 저장의 꼴을 바꾸지 않는다.

## 복원 — 고친 파일 12

```bash
git restore --source=9271fe0a055f1ac49a782e040049be2175a27b64 --staged --worktree -- \
  adapters/build.gradle.kts \
  adapters/src/main/kotlin/bidvector/adapters/persistence/CandidateSql.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/CandidateCensusParityTest.kt \
  app/src/main/kotlin/bidvector/app/collection/RequirementCollectionCandidates.kt \
  app/src/main/kotlin/bidvector/app/wiring/RequirementCollectionWiring.kt \
  app/src/test/kotlin/bidvector/app/collection/RequirementCollectionE2ETest.kt \
  app/src/test/kotlin/bidvector/app/collection/RequirementCollectionRunTest.kt \
  config/quality/architecture-policy.properties \
  config/quality/duplication-ratchet.toml \
  config/quality/gate-tests.properties \
  docs/discovery/capability-map.md \
  docs/runbook/m7-7f-production.md
```

## 삭제 — 신설

```bash
git rm -r -q -- \
  adapters/src/main/kotlin/bidvector/adapters/evaluation/JdbcOpenCandidateWindow.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/CensusStatusLiterals.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/JdbcOpenCandidateWindowTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/RequirementCandidateCensusParityTest.kt \
  app/src/test/kotlin/bidvector/app/collection/E2EDatabase.kt \
  app/src/test/kotlin/bidvector/app/collection/RequirementCandidateNarrowingE2ETest.kt \
  app/src/test/kotlin/bidvector/app/collection/RequirementE2EFixtures.kt \
  tools/census/requirement-candidate-census.sql \
  reports/evidence/m19/19b
```

## 실측 — 버릴 clone 에서

| 걸음 | 결과 |
| --- | --- |
| ① 복원 · 삭제 명령 | 둘 다 exit **0** |
| ② 건드린 수 | 고친 파일 **12** 복원 · 신설 **12** 삭제 |
| ③ 원천과의 차이 | `git diff --cached --name-only <원천>` **빈 출력** · 추적 밖 잔여 **0** |
| ④ ~ ⑥ compile · test · 게이트 | **트리 동일성으로 갈음한다** — 되돌린 뒤의 `git write-tree` 가 원천의 트리 해시와 **같다**(`590a81574cfea1a604b642d07aaf6ac347de6079`). 그 트리는 main 의 그 커밋이고 그 커밋의 CI 가 판정이다 |

verifier 가 볼 것: `git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 복원·삭제 경로>` 에 나오는 경로가 **전부
`reports/evidence/m19/19b/` 아래의 — 원천에 없는 — 파일**인가 · `git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력인가.
