# M17/followups — rollback

되돌림은 range revert 가 아니라 **in_scope 경로 한정 복원**이다.

```
git restore --source=<원천> --staged --worktree -- <아래 목록의 경로들을 개별 인자로>
```

## 복원 원천

착수 base **`a0b4e50054ea76418342364fd841e016f007d726`** (고정 SHA — 움직이는 `origin/main` 을 쓰지
않는다). 전제: 그 커밋에 이 slice 의 산출물이 **없다**(그것이 이 갈래의 분기점이고, 첫 산출물 커밋이
그 뒤에 온다).

**원천을 바꿔야 하는 경우가 있다.** 이 slice 가 만지는 파일 가운데 `milestone-17.md` ·
`docs/discovery/capability-map.md` · `docs/runbook/m7-7f-production.md` · `config/quality/*` 는
**다른 레인도 만지는 공유 파일**이다. 이 PR 이 머지되기 전에 다른 레인이 그 경로를 main 에 올리면, 위
원천에서 복원하는 것은 **그 레인의 변경까지 지운다**. 그때는 원천을 **그 시점의 병합된 main 커밋 SHA**
(고정 · 이 slice 를 담지 않는 커밋)로 바꾸고 **셋째 단언을 다시 재야 한다** — 복원 대상 blob 이 착수
base 와 새 원천에서 같은가. 다르면 새 원천 기준으로 아래 ①~④ 를 다시 센다. 머지 **뒤**의 되돌림은 이
복원이 아니라 **PR revert** 다.

## 복원 목록 — 기계 산출

`git diff --name-status <base>..<실측 HEAD>` 의 출력이 정본이다. 라운드마다 재산출한다. 이 라운드의
산출은 **17 경로**이고(M 15 · A 2) **in_scope 열거와 정확히 같다** — 집합 차 양방향 모두 빈 출력이다.

A 두 건은 이 slice 가 만든 evidence(`reports/evidence/m17/followups/` 아래)이고 **원천에 없다** —
`git ls-tree -r --name-only <base> -- reports/evidence/m17/followups/` 가 0 건이다. 그래서 그 둘은
`restore` 가 아니라 **걷어내기**로 되돌린다(`git rm -r --cached` + 디렉터리 삭제).

## 실측

- **실측 HEAD: `d11ccb8517416bdc445a8a5d485c9a736e380ea7`**
- 자리: **버릴 clone** 에서 돌렸다(이 worktree 의 트리를 건드리지 않는다). `checkout --` 을 쓰지 않았다.

| 단계 | 결과 |
|---|---|
| ① 복원 목록 기계 산출 | 17 경로 · in_scope 와 집합 동일 |
| ② in_scope 한정 `git restore` | exit **0** |
| ③ 원천 부재 신설 파일 걷기 | 원천 0 건 확인 후 걷어냄 |
| ④⑤⑥ | **트리 동일성으로 갈음** — 복원 뒤 `git write-tree` 가 `c9477228a511dc9df7563d1a85410666add6b3f9` 이고 `<base>^{tree}` 가 **같은 값**이다 |

④(compile) ⑤(test) ⑥(게이트)를 따로 돌리지 않은 근거는 **「HEAD 초록」이 아니라 트리 동일성**이다 —
되돌린 트리가 base 트리와 **바이트로 같은 객체**이므로 그 트리에서의 컴파일·test·게이트 결과는 base 의
결과와 같다. base 는 main 의 병합 커밋이고 그 자리에서 CI 가 초록이었다.

## 실측 HEAD 와 판정 SHA 사이

대조하는 것은 「실측 HEAD == 판정 SHA」가 **아니다**(evidence 커밋은 언제나 뒤에 오므로 둘은 다르다).
**그 사이에 되돌림 대상이 움직였는가**를 본다.

`git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 복원 목록의 경로들>` 에서 **나오는 경로는 전부
원천(`<base>`)에 없는 신설 파일**이다 — 이 slice 가 실측 뒤에 더한 것은 이 evidence 디렉터리의 파일
뿐이고, 그 디렉터리는 원천에 0 건이다(2026-11-11 예외). 열거와 원천 부재 확인은 verifier 가 한다.

`git rev-list --merges <실측 HEAD>..<판정 SHA>` 도 **빈 출력**이어야 한다 — 실측 뒤에 main 병합이
오면 실측 자리는 그 병합 커밋이 된다. 이 slice 는 실측 뒤에 병합을 들이지 않았다.
