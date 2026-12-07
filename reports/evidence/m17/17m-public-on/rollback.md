# M17 / 17m-public-on — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 착수 base
`b2e635b0e40f0f73d4ba5d11633a81e0bc397089`(PR #245 머지 커밋)이고 움직이는 `origin/main` 이 아니다.
이 브랜치는 착수 뒤 main 을 **병합하지 않았으므로** 원천을 옮기지 않았고, 「셋째 단언」(두 원천의
blob 등식)은 잴 대상이 없다.

- **ⓐ 그 SHA 에 이 slice 가 없다** — 첫 산출물 커밋 `bc5bfd559`(계약)로
  `git merge-base --is-ancestor bc5bfd559 b2e635b0e` 가 **exit 1**(조상 아님).
- **목록은 기계 산출이다**(`git diff --name-status <원천>..<실측 HEAD>`). **라운드가 파일을 더하면 이
  절차를 다시 돌린다** — 수정 라운드 1 이 셋을 더했고 목록·명령·실측을 전부 다시 냈다.
- **공유 파일 축은 없다** — 목록의 모든 경로가 그 구간에서 **이 slice 의 커밋만** 만졌다(`git log
  --format=%h <원천>..<실측 HEAD> -- <각 경로>`). hunk 격리가 필요한 자리가 없다.

**머지 뒤에 되돌리는 길은 PR revert** 이고 이 문서가 아니다. **되돌릴 DB 변경은 없다**.

## 되돌림이 운영에 하는 일

되돌린 트리로 만든 release 를 반입하면 `GET /api/public/data-freshness` 가 다시 **401** 이 된다.
사유는 **앱의 기본값이 아니다**: 운영 조립은 `BIDVECTOR_PROD_COMPOSE_FILES` 의 순서로 compose 셋을
싣고 **가운데 `docker/compose.local-tls.yaml` 이 같은 키를 `"true"` 로 둔다**. 닫는 것은 복원된
`docker/compose.prod.yaml` 의 **명시적 `"false"` 리터럴**이 그 참을 다시 덮기 때문이다. 그래서
**그 줄을 지우는 것은 되돌림이 아니다** — 지우면 앞 파일의 참이 남아 경로가 열린 채이고 preflight
단언은 초록이다. 이 파일의 복원 명령은 base 의 **값**을 되살리므로 그 함정에 걸리지 않고, host nginx
의 상한 조각은 그대로 남는다. **이미 반입한 뒤라면** 되돌림은 곧 새 release 의 반입이고, 그 사이의
임시 처방은 runbook §9.7 「급히 닫는 법」이 적는다.

## 복원 — 여덟 수정 · 셋 신설

`git restore --source` 는 **원천에 없는 추적 파일을 지운다** — evidence 디렉터리에 별도 `git rm` 이 필요 없다(실측 `D` 셋).

```bash
git restore --source=b2e635b0e40f0f73d4ba5d11633a81e0bc397089 --staged --worktree -- \
  docker/compose.local-tls.yaml \
  docker/compose.prod.yaml \
  docs/runbook/m7-7f-production.md \
  milestone-17.md \
  openapi/bidvector-operator-api.yaml \
  reports/evidence/m17/17m-public-on \
  tools/prod-env.sh \
  tools/prod-guards-check.sh \
  web/src/api/generated/operator-api.ts
```

## 되돌림 자체의 실측 (버릴 clone)

**명령을 이 문서에서 뽑아 돌렸다** — 위 블록을 손으로 베끼지 않았다.

| 잰 것 | 결과 |
| --- | --- |
| ① 명령 exit | `git restore` **0** |
| ② 스테이징의 D/M 수 | **D 3 · M 8** — M 은 복원 목록의 수정 여덟, D 는 원천에 없는 evidence 파일 셋 |
| ③ 원천과의 diff | `git diff <원천>` **빈 출력** · 미추적 **0**(`--untracked-files=all`) |
| ④⑤⑥ | **트리 동일성으로 갈음**: `git write-tree` == `git rev-parse <원천>^{tree}` |

**갈음 근거는 트리 동일성 하나다.** 되돌린 트리가 원천 `b2e635b0e`(main 의 PR #245 머지 커밋)의 트리와
**같은 해시**이므로 그 커밋의 CI 가 이미 잰 입력과 같다. 「HEAD 가 초록이다」를 근거로 쓰지 않았다 —
되돌린 트리는 HEAD 가 아니다. 생성 TypeScript 도 그 트리에서 **그 커밋의 공개 API 계약과 짝**이라 바이트
등식 게이트가 따로 깨지지 않는다. 트리 동일성이 서는 까닭은 **되돌림 목록이 base..실측 HEAD 의 변경
전부**라는 데 있다(기계 산출 열하나를 복원 인자 아홉이 덮는다 — evidence 셋이 디렉터리 하나로 들어간다).

**실측 HEAD**: `e6e7a246d6a1ae5a49cd1623e9bac93392e20d77`(수정 라운드 1 의 **마지막 산출물 커밋**).
**이 뒤에 오는 커밋은 evidence 뿐이고 그 파일은 전부 원천에 없는 신설이다** — 전칭식:
`reports/evidence/m17/17m-public-on/` **전체가 원천에 없다**. 그래서
`git diff --name-only <실측 HEAD>..<판정 SHA>` 가 그 디렉터리의 경로를 내더라도 되돌린 트리는 달라지지
않는다(열거와 원천 부재 확인은 verifier 가 판정 SHA 에서 한다). 그 예외를 쓰면 ② 의 **D 수는 판정 SHA
에서 다시 센다**. **실측 뒤 병합이 없다**도 함께 본다:
`git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력이다.
