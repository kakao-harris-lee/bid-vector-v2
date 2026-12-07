# M17 / 17m-public-on — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 착수 base
`b2e635b0e40f0f73d4ba5d11633a81e0bc397089`(PR #245 머지 커밋)이고 움직이는 `origin/main` 이 아니다.
이 브랜치는 착수 뒤 main 을 **병합하지 않았으므로** 원천은 착수 base 그대로다 — 원천을 옮기지 않았으니
「셋째 단언」(두 원천의 blob 등식)은 잴 대상이 없다.

- **ⓐ 그 SHA 에 이 slice 가 없다** — 첫 산출물 커밋 `bc5bfd559`(계약)로
  `git merge-base --is-ancestor bc5bfd559 b2e635b0e` 가 **exit 1**(조상 아님). 그러므로 이 복원이
  머지 순간 아무것도 지우지 않는다.
- **목록은 기계 산출이다** — `git diff --name-status <원천>..<실측 HEAD>` 의 출력이고 손으로 고치지
  않았다. **라운드가 파일을 더하면 이 절차를 다시 돌린다**.
- **공유 파일 축은 없다** — 이 목록의 다섯은 전부 base..HEAD 구간에서 **이 slice 의 커밋만** 만졌다
  (`git log --oneline <원천>..HEAD -- <각 경로>` 가 그 사실을 낸다). hunk 격리가 필요한 자리가 없다.

**머지 뒤에 되돌리는 길은 PR revert** 이고 이 문서가 아니다. **되돌릴 DB 변경은 없다** — 이 slice 는
마이그레이션도 서버 코드도 건드리지 않는다.

## 되돌림이 운영에 하는 일

되돌린 트리로 만든 release 를 반입하면 `GET /api/public/data-freshness` 가 다시 **401** 이 된다 —
앱의 기본값이 꺼짐이고 운영 compose 가 더는 그것을 덮지 않는다. host nginx 의 상한 조각은 이 slice 가
만든 것이 아니므로 **그대로 남는다**(열리지 않은 경로에 걸린 상한일 뿐 해롭지 않다).

**이미 반입한 뒤라면** 되돌림은 곧 새 release 의 반입이고, 그 사이에 host 에서 쓸 수 있는 임시 처방은
runbook §9.7 「급히 닫는 법」이 적는다(`sudo` 가 드는 nginx 조각 편집 하나 — 운영자 걸음이다).

## 복원 — 다섯 수정 · 하나 신설

`git restore --source` 는 **원천에 없는 추적 파일을 지운다**. 그래서 evidence 디렉터리에 별도
`git rm` 이 필요 없다(실측에서 `D` 한 건으로 확인했다 — 그 디렉터리는 원천에 없다).

```bash
git restore --source=b2e635b0e40f0f73d4ba5d11633a81e0bc397089 --staged --worktree -- \
  docker/compose.prod.yaml \
  docs/runbook/m7-7f-production.md \
  milestone-17.md \
  reports/evidence/m17/17m-public-on \
  tools/prod-env.sh \
  tools/prod-guards-check.sh
```

## 되돌림 자체의 실측 (버릴 clone)

**명령을 이 문서에서 뽑아 돌렸다** — 위 블록을 손으로 베끼지 않았다.

| 잰 것 | 결과 |
| --- | --- |
| ① 명령 exit | `git restore` **0** |
| ② 스테이징의 D/M 수 | **D 1 · M 5** — M 은 복원 목록의 수정 다섯 그대로이고, D 는 원천에 없는 evidence 파일(그 시점의 `scope.md`) 하나다 |
| ③ 원천과의 diff | `git diff <원천>` **빈 출력** · 미추적 **0**(`--untracked-files=all`) |
| ④⑤⑥ | **트리 동일성으로 갈음한다**(아래) |
| 트리 동일성 | `git write-tree` == `git rev-parse <원천>^{tree}` — 두 값이 같다 |

**④⑤⑥ 을 실행하지 않고 갈음한 근거는 트리 동일성 하나다.** 되돌린 트리가 원천
`b2e635b0e`(main 의 PR #245 머지 커밋)의 트리와 **같은 해시**이므로, 그 트리의 compile·test·게이트는
그 커밋의 CI 가 이미 잰 것과 같은 입력에서 잰 것이다. 「HEAD 가 초록이다」를 근거로 쓰지 않았다 —
되돌린 트리는 HEAD 가 아니다.

이 slice 에서 트리 동일성이 서는 까닭은 **되돌림 목록이 base..HEAD 의 변경 전부**라는 데 있다(위
기계 산출 목록이 여섯 줄이고 복원 명령의 인자가 그 여섯을 덮는다). evidence 디렉터리를 목록에서 빼지
않았으므로 「되돌리지 않기로 한 것이 게이트를 붉히는」 자리도 없다.

**실측 HEAD**: `c9e1274e9363fb650381ed1cea0df307895ae8bc`(이 slice 의 **마지막 산출물 커밋**).

**이 뒤에 오는 커밋은 evidence 뿐이고, 그 파일은 전부 원천에 없는 신설이다** — 전칭식:
`reports/evidence/m17/17m-public-on/` **전체가 원천에 없다**. 그래서 `git diff --name-only <실측 HEAD>..<판정 SHA>`
가 그 디렉터리의 경로를 내더라도 되돌린 트리는 달라지지 않는다(열거와 원천 부재 확인은 verifier 가
판정 SHA 에서 한다). 다만 그 예외를 쓰면 ② 의 **D 수는 판정 SHA 에서 다시 센다** — evidence 파일이
늘어난 만큼 커진다.

**실측 뒤 병합이 없다**는 것도 함께 본다: `git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력이다.
