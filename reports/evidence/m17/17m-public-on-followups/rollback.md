# M17 / 17m-public-on-followups — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 이 브랜치가 `origin/main` 을 병합했으므로
복원 원천은 착수 base 가 아니라 **이 브랜치가 병합한 main 의 고정 SHA**
`7f52a3217150e4fdbfad6f62a83a2efd938d9a79`(PR #246 머지)다 — 움직이는 `origin/main` 이 아니다.
SHA 는 전부 `git rev-parse --verify` 의 출력이다.

- **ⓐ 그 SHA 에 이 slice 가 없다** — 첫 산출물 커밋 `085357028`(계약)로
  `git merge-base --is-ancestor 085357028 <원천>` 가 **exit 1**(조상 아님). 그러므로 이 복원이 머지
  순간 아무것도 지우지 않는다.
- **ⓑ 셋째 단언을 쟀고, 갈렸다 — 그래서 ①~⑥ 을 새 원천 기준으로 다시 냈다.** 복원 목록의 M·D 경로
  열하나를 착수 base `1bf7eb7d2533…` 와 새 원천에서 맞댄 결과 **다섯이 다르다**: `capability-map.md` ·
  runbook · `milestone-17.md`(main 이 바꿨다) · `apply-readonly-role.sh` · `readonly-role-check.sh`
  (착수 base 에 **없다** — #246 이 만들었다). 나머지 여섯은 같다. 그래서 앞 걸음의 착수 base 기준
  실측을 옮기지 않고 **목록·수·트리 해시를 전부 새 원천에서 다시 냈다**.
- **목록은 기계 산출이다**(`git diff --name-status <원천>..<실측 HEAD>`). 라운드가 파일을 더하면 이
  절차를 다시 돌린다.
- **공유 파일의 hunk 격리는 필요 없다.** 병합이 이미 이력 안에 있어 새 원천이 main 의 상태(#246 포함)를
  **통째로** 들고 있다 — 그 트리로 되돌리면 남의 줄은 그대로 남고 내 줄만 사라진다(아래 트리 등식이
  그것을 한 번에 센다).

**머지 뒤에 되돌리는 길은 PR revert** 다. **되돌릴 DB 변경도, 거동 변경도 없다** — 이 slice 가 바꾼
것은 게이트 술어 · 하네스 단언 · 문면이고 `app/` 는 주석 한 자리뿐이다(바이트코드 동일을 `commands.md`
가 잰다). 되돌리면 운영 compose 의 켜기 **값**은 그대로이고(만지지 않았다) 게이트 술어가 #247 판으로,
하네스 단언이 #246 판으로 돌아간다.

## 복원 — 열하나 수정 · 셋 신설

`git restore --source` 는 **원천에 없는 추적 파일을 지운다** — evidence 디렉터리에 별도 `git rm` 이
필요 없다(실측 `D` 셋).

```bash
git restore --source=7f52a3217150e4fdbfad6f62a83a2efd938d9a79 --staged --worktree -- \
  app/src/main/kotlin/bidvector/app/BidVectorApplication.kt \
  docker/compose.local-tls.yaml \
  docker/compose.prod.yaml \
  docs/discovery/capability-map.md \
  docs/runbook/m7-7f-production.md \
  milestone-17.md \
  reports/evidence/m17/17m-public-on-followups \
  tools/census/apply-readonly-role.sh \
  tools/census/readonly-role-check.sh \
  tools/prod-env.sh \
  tools/prod-guards-check.sh \
  tools/prod-proxy-sites-check.sh
```

## 되돌림 자체의 실측 (버릴 clone · `mktemp -d` · `git -C` 로 대상 고정)

**명령을 이 문서에서 뽑아 돌렸다.** ① `git restore` **exit 0** · ② 스테이징 **D 3 · M 11**(M 은 복원
목록의 수정 열하나, D 는 원천에 없는 evidence 셋) · ③ `git diff <원천>` **빈 출력** · 미추적 **0**
(`--untracked-files=all`) · ④⑤⑥ **트리 동일성으로 갈음**: `git write-tree` == `git rev-parse
<원천>^{tree}`(두 값이 같다).

**갈음 근거는 트리 동일성 하나다** — 되돌린 트리가 원천(main 의 PR #246 머지 커밋) 트리와 **같은
해시**이므로 그 커밋의 CI 가 이미 잰 입력과 같다. 「HEAD 가 초록이다」는 근거가 아니다. 그것이 서는
까닭은 **복원 목록이 원천..실측 HEAD 의 변경 전부**라는 데 있다.

**실측 HEAD**: `4fe5204a9f0d304822c69a00069c51b7e2454277`(**마지막 산출물 커밋**). 병합 커밋은 그보다
**앞**이므로 실측 자리가 병합으로 옮겨 가지 않는다.
**이 뒤에 오는 커밋은 evidence 뿐이고 그 파일은 전부 원천에 없는 신설이다** — 전칭식:
`reports/evidence/m17/17m-public-on-followups/` **전체가 원천에 없다**. 그래서
`git diff --name-only <실측 HEAD>..<판정 SHA>` 가 그 디렉터리의 경로를 내더라도 되돌린 트리는 달라지지
않는다(열거와 원천 부재 확인은 verifier 가 판정 SHA 에서 한다). 그 예외를 쓰면 ② 의 **D 수는 판정
SHA 에서 다시 센다**. **실측 뒤 병합이 없다**도 함께 본다:
`git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력이다.
