# M19 / 19e1 — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 이 브랜치에 병합된 main 의
**고정 커밋 `b3d7f96e797dcc38ba229966b6f9f3f38c4ec6fa`** 다(움직이는 `origin/main` 이 아니다).

**원천을 옮겼다.** 착수 base 는 `40a7a7c036fadb3f2b4e023ce619c2bf8944bad2` 였고, 수정 라운드 1 에서 그 뒤의
main 을 병합했다. 그래서 **셋째 단언**을 쟀다 — 복원 대상의 blob 이 두 원천에서 같은가. 복원 대상 22 가운데
**하나**가 다르다: `config/quality/gate-tests.properties`(병합이 가져온 다른 작업의 등재 줄 하나). 그래서
목록을 **새 원천 기준으로 다시 셌고**, 복원도 새 원천에서만 한다 — 착수 base 에서 복원하면 그 등재 줄이
사라져 **남의 표지를 지운다**.

**실측 HEAD: `e0966c39af29190c4f481f0fa26a57233c5f9bc9`** — main 병합 **뒤에** 온 이 slice 의 **마지막 산출물
커밋**이다(병합이 산출물 커밋 뒤에 왔을 때는 실측 자리가 그 병합 커밋이었고, 그 뒤 게이트 술어를 고친 이
커밋이 자리를 여기로 옮겼다). 그 뒤의 커밋은
`reports/evidence/m19/19e1/` 아래뿐이고, 그 디렉터리의 파일은 **원천에 없는 신설**이다 — 열거와 원천 부재
확인은 verifier 가 한다.

- **ⓐ 원천에 이 slice 가 없다** — 첫 커밋(`fb44fb16c`)으로 `git merge-base --is-ancestor <첫 커밋> <원천>` 이
  exit **1**.
- **ⓑ 원천이 실측 HEAD 의 조상이다** — 같은 명령이 exit **0**.
- **ⓒ 복원 대상의 blob 이 두 원천에서 같은가** — `git diff --name-only <착수 base> <원천> -- <복원 대상 22>`
  가 **경로 하나**를 낸다(위의 등재 파일). 그래서 아래 목록은 **새 원천 기준**이다.
- **목록은 기계 산출이다** — `git diff --name-status <원천>..<실측 HEAD>`. 고친 파일 **22** · 신설 **9** ·
  삭제·이름 변경 **0**. 라운드마다 재산출하고, 원천을 옮긴 이 라운드에는 **양끝**(착수 base 기준 · 새 원천
  기준)에서 함께 산출해 새 목록이 앞 목록의 부분집합임을 보였다(차집합은 전부 병합이 가져온 다른 작업의
  파일이다).
- **마이그레이션이 없다** — 스키마를 넘지 않는다. 이 slice 가 더하는 것은 읽기 질의의 `WHERE` 절 하나와 그 절을
  짓기 위한 읽기 둘(계정 전수 · 계정마다의 전략)이다. 운영에 반입된 뒤에도 앞 release 의 이미지로 되돌리는 길이
  그대로 서고, **머지 뒤에 되돌리는 길은 PR revert** 다.
- **되돌리면 무엇이 돌아오는가** — 후보가 19B 의 집합(「마감 창 안의, 입찰할 수 있는 유효 차수」)으로 넓어진다.
  낭비는 fail-safe 쪽이다(쿼터를 더 쓰는 쪽이고 판정을 틀리는 쪽이 아니다). 꼴 줄이 사라지고, 계정 전수·전략을
  읽지 않으므로 그 읽기가 실패해 run 이 서는 갈래도 함께 사라진다. 그동안 적힌 요건 행은 그대로 읽힌다 — 저장의
  꼴을 바꾸지 않는다.

## 복원 — 고친 파일 22

```bash
git restore --source=b3d7f96e797dcc38ba229966b6f9f3f38c4ec6fa --staged --worktree -- \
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

## 삭제 — 신설 9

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

항목은 일곱이고 그 가운데 둘이 디렉터리다 — 심은 fixture 의 디렉터리가 파일 **하나**를, evidence 디렉터리가 파일 **셋**을 담는다. 그래서 파일 단위로는 5 + 1 + 3 = **9** 이고 위 목록의 수와 같다.

## 실측 — 버릴 clone 에서

| 걸음 | 결과 |
| --- | --- |
| ① 복원 · 삭제 명령 | 둘 다 exit **0** |
| ② 건드린 수 | `git status --porcelain` 이 **M 22 · D 9**(합 31) — 위 두 목록의 수와 같다 |
| ③ 원천과의 차이 | `git diff --cached --name-only <원천>` **빈 출력**(경로 0) · 추적 밖 잔여 **0** |
| ④ ~ ⑥ compile · test · 게이트 | **트리 동일성으로 갈음한다** — 되돌린 뒤의 `git write-tree` 가 원천의 트리 해시와 **같다**. 그 트리는 main 의 그 커밋이고 그 커밋의 CI 가 판정이다 |
| 내 표지 0 · 남의 표지 보존 | 두 정책 파일과 게이트 디렉터리에서 이 slice 의 표지가 **0**, 같은 트리에서 병합이 가져온 다른 작업의 파일 넷과 그 등재 줄 하나가 **그대로** 있다 |

verifier 가 볼 것: `git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 복원·삭제 경로>` 에 나오는 경로가 **전부
`reports/evidence/m19/19e1/` 아래의 — 원천에 없는 — 파일**인가 · `git rev-list --merges <실측 HEAD>..<판정 SHA>`
가 빈 출력인가(main 병합은 실측 HEAD 보다 **앞**이므로 이 범위 밖이다).
