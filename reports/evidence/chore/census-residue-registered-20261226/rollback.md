실측 HEAD: 8f315acd183bce0aabc5df701004f3af56bdc936

# chore/census-residue-registered-20261226 — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 목록은 기계 산출이고 라운드마다 다시
산출한다(파일이 늘면 이 절차를 처음부터 다시 돌린다).

## 자리와 전제

- **실측 HEAD**: 위 첫 줄 — 이 slice 의 **마지막 산출물 커밋**이다. evidence 커밋은 그 뒤에 오므로
  실측 HEAD 와 판정 SHA 는 영원히 다르다. 대조하는 것은 둘이 같은가가 아니라 **그 사이에 되돌림
  대상이 움직였는가**이고, 움직이는 경로는 **전부 이 slice 의 evidence 디렉터리 아래**다. 복원 원천에
  그 디렉터리는 없으므로(아래 단언 ②) 움직인 경로는 **원천에 없는 신설 파일**이다 — 2026-11-11 의
  유일한 예외. 전칭식만 여기 적고, 열거와 원천 부재 확인은 verifier 가 한다. 실측 HEAD 뒤의 병합도
  **0** 이다(`git rev-list --merges <실측 HEAD>..<판정 SHA>` 빈 출력).
- **복원 원천**: 착수 base `7daaf5b60b73e869f67695335f90c2fe9251a943` 그대로다. 이 브랜치는 main 을
  **병합하지 않았고**(범위 안 병합 0) 그 SHA 가 지금도 `origin/main` 의 끝이다 — 원천을 옮기지
  않았으므로 「복원 대상 blob 이 두 원천에서 같은가」를 재는 **셋째 단언은 해당 없다**.
- **전제: 이 slice 는 아직 main 에 없다.** 머지 **뒤**의 되돌림은 이 복원이 아니라 그 PR 의 머지
  커밋 revert 다 — 같은 복원은 머지 순간 아무것도 지우지 않으면서 exit 0 을 낸다.
- 하네스 레인(`CLAUDE.md`·`.claude/**`) 변경은 **되돌리지 않는다** — 이 range 에 **없다**(커밋 0).

### 단언 둘

```
$ git merge-base --is-ancestor 7daaf5b60… HEAD                              → exit 0
$ git merge-base --is-ancestor <이 slice 의 첫 산출물 커밋> 7daaf5b60…        → exit 1 (포함하지 않는다)
$ git ls-tree -r --name-only 7daaf5b60… -- <이 slice 의 evidence 디렉터리> | grep -c ''   → 0
```

① 원천이 HEAD 의 조상이다. ② 원천에 이 slice 의 첫 산출물 커밋이 없고 산출물 파일도 없다 — main 의
끝 그대로라 남의 줄을 떨어뜨릴 수 없다.

공유 파일(모듈 build script · 게이트 등재 목록)은 이 slice 가 **하나도 만지지 않았다** — 되돌릴 목록
넷이 전부 이 slice 의 파일이다(아래 ②b). 그래서 경로 단위 복원이 남의 줄을 떨어뜨리지 않고, 커밋
해시 hunk 격리가 필요 없다.

## 되돌리는 명령

```
git restore --source=7daaf5b60b73e869f67695335f90c2fe9251a943 --staged --worktree -- \
  tools/census/recollection-residue-origin-census.sql \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/RecollectionResidueOriginCensusTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/RecollectionResidueOriginCensusSupport.kt \
  reports/evidence/chore/census-residue-registered-20261226/
```

경로는 **개별 인자**다(하나로 묶지 않는다). 원천에 없는 신설 파일은 `--worktree` 가 스스로 지우므로
`git rm` 이 따로 필요 없다. 복원 뒤 그 경로 아래 추적되지 않은 잔여가 남으면
`git status --porcelain -- <같은 경로들>` 의 `??` 줄을 먼저 보고 `git clean -fd -- <같은 경로들>` 을
쓴다 — 이번 실측에서 그 줄은 복원 **전·후 모두 0** 이었다.

운영에는 아무것도 배선되지 않는다 — 이 slice 는 `*/src/main/**` 을 한 줄도 만지지 않았고 질의는
**사람이 손으로 돌리는 읽기 전용 파일**이다. 그래서 「끄는 길」은 그 파일을 돌리지 않는 것이고,
되돌리지 않고 **축 둘만 끄는 길은 없다**(그 축을 내는 절을 지우는 것이 곧 이 복원이다).

## 실측 — 버릴 clone 에서 (①~⑥)

실측은 위 **실측 HEAD** 에서 돌았다. 모든 git 명령에 `git -C <clone>` 를 썼다(cd 로 들어가면 clone
실패 뒤 판정 worktree 에서 복원이 도는 사고가 있다). clone 은 scratchpad 아래에 만들었다.

| 축 | 결과 |
| --- | --- |
| ② 되돌릴 목록(기계 산출) | **4 줄** — 신설 `A` **1** · 수정 `M` **3** |
| ②b 목록 ↔ in_scope | 전수 diff 에서 in_scope 를 뺀 나머지 **0 줄**(`comm -23`) |
| ① 복원 명령 | exit **0** |
| ①b 복원 전·후 추적되지 않은 잔여 | `??` **0 줄** · **0 줄** |
| ② 되돌린 집합 | `D` **1** · `M` **3** — 앞의 `A` 1 · `M` 3 과 짝이 맞는다 |
| ③ 복원 뒤 원천과의 diff | **0 줄**(트리 동일) |
| ④ 컴파일(`:adapters:compileTestKotlin`) | exit **0** — task 결과는 `FROM-CACHE`(복원 트리의 test 소스가 원천과 바이트까지 같아 캐시가 맞는다) |
| ⑤ test(`:adapters:test` — adapters 전건) | exit **0** — 파일 **266** · test **1,809**(실측 HEAD 의 1,812 에서 이 slice 가 더한 셋이 그대로 빠진 수) |
| ⑥ 게이트 | `:adapters:gateRegistrationGate` · `leakPatternGate` · `unusedImportGate` 한 묶음 exit **0**(등재 리포트 `population=267` `excluded=2` — 실측 HEAD 와 같다, 새 test 클래스를 만들지 않았다) |
| 내 표지 | **0** — 이 slice 의 네 이름(축 이름 · 새 CTE 이름 · 하네스 상수 이름 · 이 디렉터리 이름)을 담은 파일이 트리 전체에서 0(실측 HEAD 에서는 **4**) |
| 남의 표지 | **남는다** — 질의의 ⓐ ~ ⓖ 절 표지 **10 / 10**(서로 다른 이름 열) · `tools/census` 의 질의 **17**(줄지 않았다) · `reports/evidence/chore` 아래 형제 디렉터리 **30**(실측 HEAD 의 31 에서 내 하나만 빠진 수) |

갈음은 쓰지 않았다 — ①~⑥ 을 전부 실제로 돌렸다.
