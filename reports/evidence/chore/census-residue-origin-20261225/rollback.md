실측 HEAD: 110182579cacff9cfa6a983ef62e262358ae79e3

# chore/census-residue-origin-20261225 — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 목록은 기계 산출이고 라운드마다
다시 산출한다(파일이 늘면 이 절차를 처음부터 다시 돌린다 — 이번에 지원 파일 하나가 늘었다).

## 자리와 전제

- **실측 HEAD**: 위 첫 줄 — 이 slice 의 **마지막 산출물 커밋**이다. evidence 커밋은 그 뒤에 오므로
  실측 HEAD 와 판정 SHA 는 영원히 다르다. 대조하는 것은 둘이 같은가가 아니라 **그 사이에 되돌림
  대상이 움직였는가**이고, 움직이는 경로는 **전부 이 slice 의 evidence 디렉터리 아래**다. 복원
  원천에 그 디렉터리는 없으므로(아래 단언) 움직인 경로는 **원천에 없는 신설 파일**이다 —
  2026-11-11 의 유일한 예외. 전칭식만 여기 적고, 열거와 원천 부재 확인은 verifier 가 한다. 실측
  HEAD 뒤의 병합도 **0** 이다(`git rev-list --merges <실측 HEAD>..<판정 SHA>` 빈 출력).
- **복원 원천**: `fc5a246c96850e693d447e2566eaf2186a8dbd66` — 이 브랜치에 **마지막으로 병합한 main
  커밋**이다(움직이는 `origin/main` 이 아니라 고정된 SHA). 착수 base
  `40a7a7c036fadb3f2b4e023ce619c2bf8944bad2` 에서 **여기로 한 번 옮겼다**.
- **전제: 이 slice 는 아직 main 에 없다.** 머지 **뒤**의 되돌림은 이 복원이 아니라 그 PR 의 머지
  커밋 revert 다 — 같은 복원은 머지 순간 아무것도 지우지 않으면서 exit 0 을 낸다.
- 하네스 레인(`CLAUDE.md`·`.claude/**`) 변경은 **되돌리지 않는다** — 이 range 에 **없다**.

### 단언 셋 (원천을 옮겼으므로 셋째까지 잰다)

```
$ git merge-base --is-ancestor fc5a246c96850e693d447e2566eaf2186a8dbd66 HEAD   → exit 0
$ git merge-base --is-ancestor <이 slice 의 첫 산출물 커밋> fc5a246c9…          → exit 1 (포함하지 않는다)
$ git ls-tree -r --name-only fc5a246c9… -- <이 slice 의 evidence 디렉터리> <질의 파일> | grep -c ''   → 0
$ git diff --name-only 40a7a7c03… fc5a246c9… -- adapters/build.gradle.kts config/quality/gate-tests.properties | grep -c ''   → 0
```

① 원천이 HEAD 의 조상이다. ② 원천에 이 slice 의 첫 산출물 커밋이 없고 산출물 파일도 없다 — main
에서 만든 트리라 남의 줄을 떨어뜨릴 수 없다. ③ **복원 대상 `M` 경로 둘의 blob 이 착수 base 와 새
원천에서 같다**(병합한 main 커밋은 `milestone-16.md` 하나만 바꿨다). 셋째가 0 이므로 앞 라운드와
같은 트리를 복원한다 — 그래도 ①~⑥ 은 **새 원천 기준으로 다시 쟀다**(아래 표).

공유 파일 둘을 이 range 에서 만진 커밋은 이 slice 의 산출물 커밋뿐이다
(`git log --oneline <원천>..<실측 HEAD> -- adapters/build.gradle.kts config/quality/gate-tests.properties`).
그래서 경로 단위 복원이 남의 줄을 떨어뜨리지 않고, 커밋 해시 hunk 격리가 필요 없다.

## 되돌리는 명령

```
git restore --source=fc5a246c96850e693d447e2566eaf2186a8dbd66 --staged --worktree -- \
  tools/census/recollection-residue-origin-census.sql \
  adapters/src/test/kotlin/bidvector/adapters/evaluation/ \
  adapters/build.gradle.kts \
  config/quality/gate-tests.properties \
  reports/evidence/chore/census-residue-origin-20261225/
```

경로는 **개별 인자**다(하나로 묶지 않는다). 원천에 없는 신설 파일은 `--worktree` 가 스스로 지우므로
`git rm` 이 따로 필요 없다. 복원 뒤 그 경로 아래 추적되지 않은 잔여가 남으면
`git status --porcelain -- <같은 경로들>` 의 `??` 줄을 먼저 보고 `git clean -fd -- <같은 경로들>` 을
쓴다 — 이번 실측에서 그 줄은 복원 **전·후 모두 0** 이었다.

운영에는 아무것도 배선되지 않는다 — 이 slice 는 `*/src/main/**` 을 한 줄도 만지지 않았고 질의는
**사람이 손으로 돌리는 읽기 전용 파일**이다. 그래서 「끄는 길」은 그 파일을 돌리지 않는 것이고,
되돌리지 않고 부분만 끄는 축이 따로 없다.

## 실측 — 버릴 clone 에서 (①~⑥)

실측은 위 **실측 HEAD** 에서 돌았다. 모든 git 명령에 `git -C <clone>` 를 썼다(cd 로 들어가면 clone
실패 뒤 판정 worktree 에서 복원이 도는 사고가 있다). clone 은 `mktemp -d` 로 만들고 끝에 제거했다.

| 축 | 결과 |
| --- | --- |
| ② 되돌릴 목록(기계 산출) | **8 줄** — 신설 `A` **6** · 수정 `M` **2** |
| ②b 목록 ↔ in_scope | 전수 diff 에서 in_scope 를 뺀 나머지 **0 줄**(`comm -23`) |
| ① 복원 명령 | exit **0** |
| ①b 복원 전·후 추적되지 않은 잔여 | `??` **0 줄** · **0 줄** |
| ② 되돌린 집합 | `D` **6** · `M` **2** — 앞의 `A` 6 · `M` 2 와 짝이 맞는다 |
| ③ 복원 뒤 원천과의 diff | **0 줄**(트리 동일) |
| ④ 컴파일(`:adapters:compileTestKotlin`) | exit **0** — task 결과는 `FROM-CACHE`(복원 트리의 test 소스가 원천과 바이트까지 같아 캐시가 맞는다) |
| ⑤ test(`:adapters:test` — adapters 전건) | exit **0** — 파일 **264** · test **1,790**(실측 HEAD 의 265 · 1,796 에서 이 slice 가 더한 여섯이 그대로 빠진 수) |
| ⑥ 게이트 | `:adapters:gateRegistrationGate` **0**(등재 리포트 `population=265` — 실측 HEAD 의 266 에서 하나 준 수) · `leakPatternGate` **0** |
| 내 표지 | **0** — 이 slice 의 세 이름(test 클래스 둘 · 시스템 프로퍼티 · 질의 파일 이름)을 담은 파일이 트리 전체에서 0 |
| 남의 표지 | **남는다** — `gate.tests.adapters` 등재 행 **263**(실측 HEAD 의 264 에서 내 한 줄만 빠진 수) · `adapters/build.gradle.kts` 의 census 시스템 프로퍼티 **9**(실측 HEAD 의 11 에서 내 둘만 빠진 수) · `reports/evidence/chore` 아래 형제 디렉터리 **29** |

갈음은 쓰지 않았다 — ①~⑥ 을 전부 실제로 돌렸다.
