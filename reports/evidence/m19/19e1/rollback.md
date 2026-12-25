# M19 / 19e1 — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 이 slice 의 **착수 base** 이자
이 브랜치가 갈라져 나온 main 의 고정 커밋 `40a7a7c036fadb3f2b4e023ce619c2bf8944bad2` 다(움직이는
`origin/main` 이 아니다). **원천을 옮기지 않았다** — 착수 뒤 이 브랜치에 main 을 병합하지 않았고
(`git rev-list --merges <원천>..<실측 HEAD>` 가 빈 출력), 그래서 「복원 대상 blob 이 두 원천에서 같은가」를
재는 셋째 단언은 이 slice 에 서지 않는다.

**실측 HEAD: `bdbccf0cc190ff2b5c38559bca36c284a16b5e9e`** — 이 slice 의 마지막 산출물 커밋이다. 그 뒤의 커밋은
`reports/evidence/m19/19e1/` 아래뿐이고, 그 디렉터리의 파일은 `scope.md` 하나(착수 커밋)를 빼면 **원천에 없는
신설**이다 — 열거와 원천 부재 확인은 verifier 가 한다.

- **ⓐ 원천에 이 slice 가 없다** — 첫 커밋(`fb44fb16c`)으로 `git merge-base --is-ancestor <첫 커밋> <원천>` 이
  exit **1**.
- **ⓑ 원천이 실측 HEAD 의 조상이다** — 같은 명령이 exit **0**.
- **목록은 기계 산출이다** — `git diff --name-status <원천>..<실측 HEAD>`. 고친 파일 **22** · 신설 **7** ·
  삭제·이름 변경 **0**. 라운드마다 재산출한다.
- **마이그레이션이 없다** — 스키마를 넘지 않는다. 이 slice 가 더하는 것은 읽기 질의의 `WHERE` 절 하나와 그 절을
  짓기 위한 읽기 둘(계정 전수 · 계정마다의 전략)이다. 운영에 반입된 뒤에도 앞 release 의 이미지로 되돌리는 길이
  그대로 서고, **머지 뒤에 되돌리는 길은 PR revert** 다.
- **되돌리면 무엇이 돌아오는가** — 후보가 19B 의 집합(「마감 창 안의, 입찰할 수 있는 유효 차수」)으로 넓어진다.
  낭비는 fail-safe 쪽이다(쿼터를 더 쓰는 쪽이고 판정을 틀리는 쪽이 아니다). 꼴 줄이 사라지고, 계정 전수·전략을
  읽지 않으므로 그 읽기가 실패해 run 이 서는 갈래도 함께 사라진다. 그동안 적힌 요건 행은 그대로 읽힌다 — 저장의
  꼴을 바꾸지 않는다.

## 복원 — 고친 파일 22

```bash
git restore --source=40a7a7c036fadb3f2b4e023ce619c2bf8944bad2 --staged --worktree -- \
  adapters/src/main/kotlin/bidvector/adapters/evaluation/CandidatePrefilterSql.kt \
  adapters/src/main/kotlin/bidvector/adapters/evaluation/JdbcOpenCandidateWindow.kt \
  adapters/src/main/kotlin/bidvector/adapters/persistence/CandidateSql.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/CandidatePrefilterSqlFragmentTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/CandidatePrefilterTestStrategies.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/JdbcOpenCandidateWindowTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/RequirementCandidateCensusParityTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/RequirementPassSetCensusSupport.kt \
  app/src/main/kotlin/bidvector/app/collection/RequirementCollectionCandidates.kt \
  app/src/main/kotlin/bidvector/app/collection/RequirementCollectionRunner.kt \
  app/src/main/kotlin/bidvector/app/wiring/RequirementCollectionWiring.kt \
  app/src/test/kotlin/bidvector/app/architecture/AppHttpDependencyGateTest.kt \
  app/src/test/kotlin/bidvector/app/architecture/ArchitecturePolicy.kt \
  app/src/test/kotlin/bidvector/app/collection/RequirementCandidateNarrowingE2ETest.kt \
  app/src/test/kotlin/bidvector/app/collection/RequirementCollectionE2ETest.kt \
  app/src/test/kotlin/bidvector/app/collection/RequirementCollectionRunTest.kt \
  app/src/test/kotlin/bidvector/app/collection/RequirementE2EFixtures.kt \
  config/quality/architecture-policy.properties \
  config/quality/gate-tests.properties \
  docs/discovery/capability-map.md \
  docs/runbook/m7-7f-production.md \
  milestone-19.md
```

## 삭제 — 신설 7

```bash
git rm -r -q -- \
  adapters/src/main/kotlin/bidvector/adapters/evaluation/NarrowedOpenCandidateWindow.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/NarrowedOpenCandidateWindowTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/StrategyRowSupport.kt \
  app/src/main/kotlin/bidvector/app/collection/CandidateNarrowing.kt \
  app/src/test/kotlin/bidvector/app/architecture/RequirementReadSiteGateTest.kt \
  app/src/test/kotlin/bidvector/app/architecture/plantedrequirement \
  reports/evidence/m19/19e1
```

## 실측 — 버릴 clone 에서

| 걸음 | 결과 |
| --- | --- |
| ① 복원 · 삭제 명령 | 둘 다 exit **0** |
| ② 건드린 수 | `git status --porcelain` 이 **M 22 · D 7**(합 29) — 위 두 목록의 수와 같다 |
| ③ 원천과의 차이 | `git diff --cached --name-only <원천>` **빈 출력**(경로 0) · 추적 밖 잔여 **0** |
| ④ ~ ⑥ compile · test · 게이트 | **트리 동일성으로 갈음한다** — 되돌린 뒤의 `git write-tree` 가 원천의 트리 해시와 **같다**(`069423be52e1dbff3296052b7a2c14b7d6726c7c`). 그 트리는 main 의 그 커밋이고 그 커밋의 CI 가 판정이다 |

verifier 가 볼 것: `git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 복원·삭제 경로>` 에 나오는 경로가 **전부
`reports/evidence/m19/19e1/` 아래의 — 원천에 없는 — 파일**인가 · `git rev-list --merges <실측 HEAD>..<판정 SHA>`
가 빈 출력인가.
