# M17 / 17m-public-on-followups — rollback

**range revert 가 아니라 in_scope 경로 한정 복원**이다. 이 브랜치가 `origin/main` 을 병합했으므로 복원 원천은 착수 base 가 아니라 **병합한
main 의 고정 SHA** `7e6b623d573b90e2089141b4f7a88da4d5b13bdb`(web 리디자인)다 — 움직이는 `origin/main` 이 아니다. SHA 는 `git rev-parse
--verify` 의 출력이고, 병합이 올 때마다 원천·목록·실측을 그 커밋 기준으로 다시 낸다(이번이 둘째 병합이다).

- **ⓐ** `git merge-base --is-ancestor 085357028 <원천>`(첫 산출물 커밋) **exit 1** — 원천에 이 slice 가 없으니 이 복원이 머지 순간 아무것도
  지우지 않는다. **ⓑ 셋째 단언을 다시 쟀다**: 복원 목록의 M·D **열하나 전부**가 앞 원천(`7f52a3217…`)과 새 원천에서 **같은 blob** 이다 —
  이번 병합은 `web/` 만 움직였고(47 파일 · 그 밖 변경 0, 실측) 그래서 앞 걸음의 수와 트리 등식이 그대로 선다. 그래도 ①②③⑥ 은 **새 원천
  기준으로 다시 냈다**(값을 옮기지 않았다). 앞 걸음에서는 이 단언이 **갈렸고**(열하나 중 다섯) 그때도 전부 다시 냈다.
- 목록은 **기계 산출**(`git diff --name-status <원천>..<실측 HEAD>`)이고 파일이 늘면 다시 돌린다. **hunk 격리는 필요 없다**(병합이 이력
  안이라 원천이 main 의 상태를 통째로 든다). 머지 뒤의 길은 **PR revert** 다. **되돌릴 DB 변경도 거동 변경도 없다**(`app/` 는 주석 한 자리).

## 복원 — 열하나 수정 · 셋 신설 (원천에 없는 추적 파일은 `restore` 가 지운다)

```bash
git restore --source=7e6b623d573b90e2089141b4f7a88da4d5b13bdb --staged --worktree -- \
  app/src/main/kotlin/bidvector/app/BidVectorApplication.kt docker/compose.local-tls.yaml \
  docker/compose.prod.yaml docs/discovery/capability-map.md docs/runbook/m7-7f-production.md \
  milestone-17.md reports/evidence/m17/17m-public-on-followups tools/census/apply-readonly-role.sh \
  tools/census/readonly-role-check.sh tools/prod-env.sh tools/prod-guards-check.sh \
  tools/prod-proxy-sites-check.sh
```

## 실측 (버릴 clone · `mktemp -d` · `git -C` 로 대상 고정 · 명령은 이 문서에서 뽑았다)

① `git restore` **exit 0** · ② 스테이징 **D 3 · M 11** · ③ `git diff <원천>` **빈 출력** · 미추적 **0**(`--untracked-files=all`) ·
④⑤⑥ **트리 동일성으로 갈음**: `git write-tree` == `git rev-parse <원천>^{tree}`. 갈음 근거는 그 등식 하나이고(「HEAD 가 초록이다」가
아니다) 복원 목록이 원천..실측 HEAD 의 변경 전부라서 선다.

**실측 HEAD**: `11e3821b086cf5c0adb16a728c14737a8f4189ce`(마지막 산출물 커밋 · 둘째 병합 커밋은 그보다 앞). 뒤에 오는 커밋은 evidence 뿐이고
**`reports/evidence/m17/17m-public-on-followups/` 전체가 원천에 없다** — 그래서 `git diff --name-only <실측 HEAD>..<판정 SHA>` 가 그 경로를
내도 되돌린 트리는 달라지지 않는다(열거와 원천 부재 확인은 verifier 가 한다). 그 예외를 쓰면 ② 의 **D 수는 판정 SHA 에서 다시 센다**.
`git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력인 것도 함께 본다.
