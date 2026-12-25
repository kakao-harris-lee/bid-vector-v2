# 19E-0 — 되돌리기

실측 HEAD: `98fdb4da9e5ba0c7ab95f7303568a1392f0821ec`

이 slice 는 **읽기 전용 조사 질의와 그 test** 만 더한다 — 출하 코드 · 배선 · 마이그레이션 · 운영 설정을 한 줄도
바꾸지 않았으므로 되돌릴 flag · route · writer 가 없다. 되돌림은 **in_scope 경로를 착수 base 로 되돌리는 것**
하나이고, 예상 복구 시간은 명령 하나(1 분 안)다.

## 전제

- **머지 전**이다. 이 브랜치는 main 을 병합한 적이 없고(`git rev-list --merges <base>..<실측 HEAD>` 빈 출력),
  복원 원천은 착수 base 그대로다 — 움직이는 ref 를 쓰지 않는다.
- **머지 뒤**의 되돌림은 이 절차가 아니라 **그 PR 의 머지 커밋 revert** 다. 머지 순간 같은 복원은 아무것도
  지우지 않으면서 exit 0 을 낸다.
- 복원 목록의 공유 파일(`milestone-19.md` · `config/quality/gate-tests.properties` ·
  `adapters/build.gradle.kts` · `CensusReadonlyQuery.kt`)은 base..실측 HEAD 범위에서 **이 slice 의 커밋만**
  만졌다(`git log --oneline <base>..<실측 HEAD> -- <파일>` 로 라운드마다 확인한다). 다른 slice 의 줄이 없으므로
  hunk 격리 없이 파일 단위로 복원한다.

## 복원 원천과 단언

원천: `78358ddc5b3e05300bbe8886c577ac59b3504e10` (착수 base, 고정)

- 그 SHA 가 실측 HEAD 의 조상이다 — `git merge-base --is-ancestor` exit 0.
- 그 SHA 가 이 slice 의 **첫 산출물 커밋을 포함하지 않는다** — `git rev-list <원천>` 에 그 해시 0 건.

## 복원 목록 (기계 산출)

```
git diff --name-status 78358ddc5b3e05300bbe8886c577ac59b3504e10..<실측 HEAD> -- . ':!reports/evidence/m19/19e'
```

- `A`(삭제 대상 5): `tools/census/requirement-pass-set-census.sql` ·
  `adapters/src/test/kotlin/bidvector/adapters/evaluation/RequirementPassSetCensusSupport.kt` ·
  같은 디렉터리의 `RequirementPassSetCensusTest.kt` · `RequirementPassSetStrategyParityTest.kt` ·
  `RequirementPassSetTranscriptionTest.kt`
- `M`(원천으로 복원 4): `adapters/build.gradle.kts` · 같은 디렉터리의 `CensusReadonlyQuery.kt` ·
  `config/quality/gate-tests.properties` · `milestone-19.md`

**라운드마다 파일이 늘면 이 산출을 다시 돌린다** — 목록이 낡는 것이 이 결함의 실제 원인이다. 이 slice 의
evidence 디렉터리는 되돌리지 않으므로 목록 밖이다(하네스 경로 `CLAUDE.md` · `.claude/**` 도 되돌리지 않는다).

## 명령

`--source` 에 없는 경로는 삭제되므로 신규 파일에 별도 `git rm` 이 필요 없다(`git checkout <base> -- <경로>` 는
쓰지 않는다 — 원천에 없는 경로마다 pathspec 오류로 아무것도 적용되지 않는다).

```
git restore --source=78358ddc5b3e05300bbe8886c577ac59b3504e10 --staged --worktree -- \
  adapters/build.gradle.kts \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/CensusReadonlyQuery.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/RequirementPassSetCensusSupport.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/RequirementPassSetCensusTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/RequirementPassSetStrategyParityTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/RequirementPassSetTranscriptionTest.kt \
  config/quality/gate-tests.properties \
  milestone-19.md \
  tools/census/requirement-pass-set-census.sql
```

경로는 **개별 인자**로 넘긴다 — 변수 하나에 담으면 pathspec 이 하나가 되어 아무것도 매치하지 않는다.

## 임시 clone 실측 (실측 HEAD 에서)

| # | 잰 것 | 결과 |
|---|---|---|
| ① | 복원 명령의 종료 코드 | 0 |
| ② | 복원 뒤 `git status --porcelain` 의 표지 수 | `D` 5 · `M` 4 (목록의 A 5 · M 4 와 같다) |
| ③ | `git diff <원천> -- <복원 목록 경로들>` | 빈 출력(0 줄) — 내 표지 0 · 남의 줄은 애초에 없다 |
| ④ | 되돌린 트리의 `:adapters:compileTestKotlin` | 0 |
| ⑤ | 되돌린 트리의 test | 0 (⑥ 와 같은 실행) |
| ⑥ | 되돌린 트리의 게이트 | 0 |

⑤⑥ 은 CI 의 Kotlin job 과 같은 명령(`./gradlew --no-daemon check`) 한 번으로 쟀다 — 그 묶음이 test 와 게이트를
모두 돌린다. 갈음이 아니라 **실제 실행**이다(되돌린 트리에서 모듈 test task 들이 접미 없이 돌았다 — `FROM-CACHE`
도 `UP-TO-DATE` 도 아니다).

**되돌리지 않는 evidence 와 게이트.** 복원은 이 디렉터리를 지우지 않으므로 되돌린 트리에도 evidence 가 남고,
누출 스캔 게이트는 그 경로를 본다. 위 ⑥ 은 **마지막 산출물 커밋 시점의 evidence** 로 쟀다. 그 뒤 evidence 커밋이
더하는 파일에 대해서는 같은 게이트를 HEAD 에서 강제 실행으로 쟀다(`commands.md` 의 게이트 표) — 되돌린 트리는
같은 baseline 과 같은 evidence 에 **산출물만 없는** 트리라 스캔 집합이 그보다 좁다.

## §4 술어 (verifier 가 판정 SHA 에서 잰다)

```
git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 복원 목록의 경로들>
```

빈 출력이면 이 실측이 유효하다. 한 줄이라도 나오면, 나온 경로가 **전부 복원 원천에 없는 신설 파일일 때에만**
유효하다 — 복원이 그 파일을 내용과 무관하게 지우므로 그 사이의 편집이 되돌린 트리를 바꾸지 못한다. 그 경우
③ 의 D 수는 판정 SHA 에서 다시 센다. 열거와 경로별 원천 부재 확인은 verifier 가 한다.

함께 본다: `git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력인가 — 그 사이에 main 병합이 오면 되돌림이
적용될 트리가 병합 커밋의 것이라 이 실측은 낡는다(§4 술어는 그 위반을 잡지 못한다).
