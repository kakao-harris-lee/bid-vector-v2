# M17 / 17m-public-on-followups — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 착수 base
`1bf7eb7d25333fa21b8a5394567e2cf4bd8fc897`(PR #247 머지 커밋)이고 움직이는 `origin/main` 이 아니다.
이 브랜치는 아직 main 을 병합하지 않았으므로 원천은 착수 base 그대로다 — **병합이 오면 원천·실측 자리·
목록을 그 병합 커밋 기준으로 다시 낸다**(셋째 단언도 그때 잰다).

- **ⓐ 그 SHA 에 이 slice 가 없다** — 첫 산출물 커밋 `085357028`(계약)로
  `git merge-base --is-ancestor 085357028 1bf7eb7d2` 가 **exit 1**(조상 아님).
- **목록은 기계 산출이다**(`git diff --name-status <원천>..<실측 HEAD>`). 라운드가 파일을 더하면 이
  절차를 다시 돌린다.
- **공유 파일 축은 없다** — 목록의 모든 경로가 그 구간에서 **이 slice 의 커밋만** 만졌다
  (`git log --format=%h <원천>..<실측 HEAD> -- <각 경로>`). hunk 격리가 필요한 자리가 없다.

**머지 뒤에 되돌리는 길은 PR revert** 다. **되돌릴 DB 변경도, 거동 변경도 없다** — 이 slice 가 바꾼
것은 게이트 술어와 문면이고, `app/` 는 주석 한 자리뿐이다(바이트코드 동일을 `commands.md` 가 잰다).
되돌리면 운영 compose 의 켜기 **값**은 그대로이고(이 slice 가 만지지 않았다) 게이트 술어가 #247 판으로
돌아간다 — 즉 `!reset null` 류를 다시 보지 못하는 상태다.

## 복원 — 일곱 수정 · 하나 신설

`git restore --source` 는 **원천에 없는 추적 파일을 지운다** — evidence 디렉터리에 별도 `git rm` 이
필요 없다(실측 `D` 하나).

```bash
git restore --source=1bf7eb7d25333fa21b8a5394567e2cf4bd8fc897 --staged --worktree -- \
  app/src/main/kotlin/bidvector/app/BidVectorApplication.kt \
  docker/compose.local-tls.yaml \
  docker/compose.prod.yaml \
  docs/runbook/m7-7f-production.md \
  reports/evidence/m17/17m-public-on-followups \
  tools/prod-env.sh \
  tools/prod-guards-check.sh \
  tools/prod-proxy-sites-check.sh
```

## 되돌림 자체의 실측 (버릴 clone)

**명령을 이 문서에서 뽑아 돌렸다.** ① `git restore` **exit 0** · ② 스테이징 **D 1 · M 7**(M 은 복원
목록의 수정 일곱, D 는 원천에 없는 evidence 파일) · ③ `git diff <원천>` **빈 출력** · 미추적 **0**
(`--untracked-files=all`) · ④⑤⑥ **트리 동일성으로 갈음**: `git write-tree` == `git rev-parse
<원천>^{tree}`(두 값이 같다).

**갈음 근거는 트리 동일성 하나다** — 되돌린 트리가 원천(main 의 PR #247 머지 커밋) 트리와 **같은
해시**이므로 그 커밋의 CI 가 이미 잰 입력과 같다. 「HEAD 가 초록이다」는 근거가 아니다(되돌린 트리는
HEAD 가 아니다). 그것이 서는 까닭은 **복원 목록이 base..실측 HEAD 의 변경 전부**라는 데 있다.

**실측 HEAD**: `039ce0a39fdfadcae16156dcd2b8a832e6bb4534`(**마지막 산출물 커밋**).
**이 뒤에 오는 커밋은 evidence 뿐이고 그 파일은 전부 원천에 없는 신설이다** — 전칭식:
`reports/evidence/m17/17m-public-on-followups/` **전체가 원천에 없다**. 그래서
`git diff --name-only <실측 HEAD>..<판정 SHA>` 가 그 디렉터리의 경로를 내더라도 되돌린 트리는 달라지지
않는다(열거와 원천 부재 확인은 verifier 가 판정 SHA 에서 한다). 그 예외를 쓰면 ② 의 **D 수는 판정
SHA 에서 다시 센다**. **실측 뒤 병합이 없다**도 함께 본다:
`git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력이다.
