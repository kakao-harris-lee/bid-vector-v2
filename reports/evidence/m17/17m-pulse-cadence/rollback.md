# M17 / 17m-pulse-cadence — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 착수 base
`e5f569993caef3ee0c6f561049393515c9530d7f`(main 의 PR #249 머지 커밋)이고 움직이는 `origin/main` 이
아니다. 이 브랜치는 착수 뒤 main 을 **병합하지 않았으므로** 원천을 옮기지 않았고, 「셋째 단언」(두
원천의 blob 등식)은 잴 대상이 없다.

- **ⓐ 그 SHA 에 이 slice 가 없다** — 첫 산출물 커밋 `4969df801`(계약)로
  `git merge-base --is-ancestor 4969df801 e5f569993c` 가 **exit 1**(조상 아님).
- **목록은 기계 산출이다**(`git diff --name-status <원천>..<실측 HEAD>`). **계약 갱신 ①(D-9)이
  파일 하나를 더해 이 절차를 다시 돌렸다** — 목록·명령·실측을 전부 다시 냈다.
- **hunk 격리가 필요한 자리는 없다** — 목록의 모든 경로가 그 구간에서 **이 slice 의 커밋만** 만졌다
  (`git log --format=%h <원천>..<실측 HEAD> -- <각 경로>`). `milestone-17.md` 는 **여러 slice 가
  만지는 공유 파일**이지만 이 구간에서 만진 커밋은 D-9 의 것 하나다. 그리고 복원 원천이 **고정된
  병합 main 커밋**이라(움직이는 `origin/main` 이 아니다) 공유 파일 규율이 요구하는 자리를 그대로
  쓴다. **다른 브랜치(#248)가 그 문서의 다른 절을 만진다** — 그쪽이 머지된 뒤에 되돌릴 일이
  생기면 이 문서가 아니라 PR revert 다.

**머지 뒤에 되돌리는 길은 PR revert** 이고 이 문서가 아니다. **되돌릴 DB 변경도, 운영 host 변경도
없다**.

## 되돌림이 운영에 하는 일

되돌린 트리가 main 에 서면 예약이 다시 6 시간마다가 된다 — 즉 **이 slice 가 고친 상태로 돌아간다**
(예약 셋 중 둘이 오지 않고 공백이 보장의 두 배를 넘는 상태다. 사유는 runbook §9.7 「왜 매시간인가」).
감시 자체는 꺼지지 않고, 새 외부 호출·새 자격·공개 표면의 변화는 양쪽 어디에도 없다. **예약은
기본 브랜치의 파일에서만 서므로** 되돌림이 효력을 갖는 자리도 머지 뒤의 main 하나다.

## 복원 — 다섯 수정 · evidence 신설분

`git restore --source` 는 **원천에 없는 추적 파일을 지운다** — evidence 디렉터리에 별도 `git rm` 이
필요 없다.

```bash
git restore --source=e5f569993caef3ee0c6f561049393515c9530d7f --staged --worktree -- \
  .github/workflows/pulse.yml \
  docs/runbook/m7-7f-production.md \
  milestone-17.md \
  reports/evidence/m17/17m-pulse-cadence \
  tools/pulse-workflow-check.sh \
  tools/pulse-workflow-contract.py
```

## 되돌림 자체의 실측 (버릴 clone)

**명령을 이 문서에서 뽑아 돌렸다** — 위 블록을 손으로 베끼지 않았다.

| 잰 것 | 결과 |
| --- | --- |
| ① 명령 exit | `git restore` **0** |
| ② 스테이징의 D/M 수 | 복원 목록의 수정 다섯이 `M`, 원천에 없는 evidence 가 `D` — 수는 아래 출력이 센다 |
| ③ 원천과의 diff | `git diff <원천>` **빈 출력** · 미추적 **0**(`--untracked-files=all`) |
| ④⑤⑥ | **트리 동일성으로 갈음**: `git write-tree` == `git rev-parse <원천>^{tree}` |

**갈음 근거는 트리 동일성 하나다.** 되돌린 트리가 원천 `e5f569993c` 의 트리와 **같은 해시**이므로
그 커밋의 CI 가 이미 잰 입력과 같다. 「HEAD 가 초록이다」를 근거로 쓰지 않았다 — 되돌린 트리는
HEAD 가 아니다. 트리 동일성이 서는 까닭은 **되돌림 목록이 base..실측 HEAD 의 변경 전부**라는 데
있다(기계 산출 여덟을 복원 인자 여섯이 덮는다 — evidence 셋이 디렉터리 하나로 들어간다).

**실측 HEAD**: `636b736b14c70360892482dbcaf906c94c379342`(이 slice 의 **마지막 산출물 커밋** —
D-9 의 `milestone-17.md` 커밋이다).
**이 뒤에 오는 커밋은 evidence 뿐이고 그 파일은 전부 원천에 없는 신설이다** — 전칭식:
`reports/evidence/m17/17m-pulse-cadence/` **전체가 원천에 없다**. 그래서 `git diff --name-only
<실측 HEAD>..<판정 SHA>` 가 그 디렉터리의 경로를 내더라도 되돌린 트리는 달라지지 않는다(열거와
원천 부재 확인은 verifier 가 판정 SHA 에서 한다). 그 예외를 쓰면 ② 의 **D 수는 판정 SHA 에서 다시
센다**. **실측 뒤 병합이 없다**도 함께 본다: `git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈
출력이다.
