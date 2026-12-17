# rollback — chore/one-command-end-witness-20261217

실측 HEAD: a2621ee2d6684ce873a22b7e040f544f87ce9bc1

복원 원천: **`7962beffb7d2fd1fb6c29a38f910f7b52c7e2590`**(main, PR #270 머지 커밋). 착수 base
`8772da1ebd27811c9af8a97567edebb648373644` 에서 한 번 옮겼다 — 이 브랜치가 그 고정 SHA 를 병합했기
때문이다(움직이는 `origin/main` 이 아니다. `scope.md` 의 `rollback:` 줄은 착수 기록이고 지금 실행할 원천은
이 문서가 든다). **전제: 이 slice 는 아직 main 에 없다** — 머지 뒤의 되돌림은 그 PR 머지 커밋의 revert 다
(머지 순간부터 아래 복원은 아무것도 지우지 않으면서 exit 0 을 낸다).

## 목록과 절차

목록은 기계 산출이고 라운드마다 다시 돌린다 — 그 모든 경로를 아래 인자가 덮는다는 것은 **등식**으로 쟀다
(기계 산출에서 인자가 덮는 집합[evidence 디렉터리는 접두로]을 뺀 `comm -23` 이 **빈 출력**).

```
git diff --name-status 7962beffb7d2fd1fb6c29a38f910f7b52c7e2590..<실측 HEAD>   # M 은 복원 · A 는 삭제

git restore --source=7962beffb7d2fd1fb6c29a38f910f7b52c7e2590 --staged --worktree -- \
  docs/harness/change-history.md tools/one-command-check.sh tools/one-command-parity.py

git rm -r -- reports/evidence/chore/one-command-end-witness-20261217/
```

`.github/workflows/ci.yml` 과 하네스 경로는 목록에도 인자에도 없다 — 이 slice 에 그 커밋이 없다.

## 실측 (버릴 clone · `git -C` 로만 · cwd 를 옮기지 않는다)

| 잰 것 | 결과 |
|---|---|
| 원천을 옮기며 잰 단언 셋 — ① 새 원천이 HEAD 의 조상 ② 첫 산출물 커밋 미포함 ③ 복원 대상(`M` 셋)의 blob 이 앞 원천 ↔ 새 원천에서 같은가 | 참 · 안 담는다 · **셋 다 같다**(순변화 0) |
| 복원이 공허하지 않다는 대조(되돌리기 **전**) — 이력 문서의 내 행 · 스크립트 머리말 · 게이트의 끝 증인과 **D-7 술어** | 넷 다 있었다 |
| ① 두 명령의 종료 코드 · ② porcelain 첫 칸 수 · ③ 원천 대비 `git diff` | 0 · 0 · `D` 3 `M` 3 · **빈 출력** |
| ④⑤⑥ 갈음 — `git write-tree` == 원천의 tree · 그 위에 얹은 ⑤ `bash -n` · ⑥ 복원한 **원천 판 게이트** | **같다** · 0 · **exit 0**(통과 문면에 끝 증인 절이 없다) |
| 「내 표지 0」 — 이력 문서의 내 행 · 머리말의 바깥·안 실행 표지 · 게이트의 끝 증인과 **D-7 술어** 표지 · evidence 파일 수 | 전부 **0** |
| 「남의 표지 보존」 — 이력 문서의 표 행 수와 앞 행 표지 · 스크립트의 끝 단계 줄 · 게이트의 조건 거동 하네스 · main 이 들여온 문서 | 전부 **원천 blob 의 수 그대로**(기대값을 손으로 적지 않았다) |

공유 append-only 문서(`docs/harness/change-history.md`)가 담는 이 브랜치의 행은 **하나**(팀장 커밋)이고
복원하면 그 행만 사라진다 — 위 두 줄의 계수가 그것이다. 갈음은 **트리 동일성**으로만 쟀고, main 과 이 slice
가 바꾼 경로의 겹침은 **0**(`comm -12` 빈 출력)이다.

## §4 유효성 (실측 뒤 되돌림 대상이 움직였는가)

```
git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 인자들>
git rev-list --merges <실측 HEAD>..<판정 SHA>
```

실측 뒤에 오는 커밋이 건드리는 경로는 **전부 원천에 없는 신설 파일**이다(원천에 그 디렉터리가 없다).
열거와 원천 부재 확인은 verifier 가 한다. 둘째 명령은 빈 출력이다 — 병합은 실측 HEAD **앞**에 있다.
