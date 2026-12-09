# M17 / 17m-pulse-cadence — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 착수 base
`e5f569993caef3ee0c6f561049393515c9530d7f`(main 의 PR #249 머지 커밋 — **고정**이고 움직이는
`origin/main` 이 아니다). 이 브랜치는 착수 뒤 main 을 병합하지 않았으므로 원천을 옮기지 않았고,
「셋째 단언」(두 원천의 blob 등식)은 잴 대상이 없다.

- **ⓐ 그 SHA 에 이 slice 가 없다** — 첫 산출물 커밋 `4969df801`(계약)로
  `git merge-base --is-ancestor 4969df801 e5f569993c` 가 **exit 1**(조상 아님).
- **목록은 기계 산출이다**(`git diff --name-status <원천>..<실측 HEAD>`). 파일이 늘면 목록·명령·실측을
  다시 낸다.
- **hunk 격리가 필요한 자리는 없다** — 목록의 모든 경로를 그 구간에서 **이 slice 의 커밋만** 만졌다
  (`git log --format=%h <원천>..<실측 HEAD> -- <각 경로>`). 공유 파일 둘(`milestone-17.md` ·
  `docs/runbook/m7-7f-production.md`)도 그렇고, 복원 원천이 고정된 병합 main 커밋이라 공유 파일
  규율이 요구하는 자리를 그대로 쓴다.
- **#248 과 겹치는 자리는 둘이다**: `milestone-17.md` 의 다른 절과 **runbook §9.7 의 「무엇이 어디서
  도는가」 표**(그쪽은 `app` 행 · 이쪽은 `GitHub` 행과 그 뒤 「왜 매시간인가」 문단). 버릴 사본에서
  두 head 를 병합하면 충돌 0 으로 두 편집이 다 선다. **충돌 0 은 본문 보존의 증거가 아니므로**, 뒤에
  머지되는 쪽이 main 을 병합한 뒤 그 표의 **두 행과 그 문단**이 온전한지를 이름으로 확인한다.

**머지 뒤에 되돌리는 길은 PR revert** 이고 이 문서가 아니다. 되돌릴 DB 변경도 운영 host 변경도 없다.

## 되돌림이 운영에 하는 일

되돌린 트리가 main 에 서면 예약이 다시 6 시간마다가 된다 — **이 slice 가 고친 상태로 돌아간다**(사유는
runbook §9.7 「왜 매시간인가」). 감시 자체는 꺼지지 않고, 새 외부 호출·새 자격·공개 표면의 변화는 양쪽
어디에도 없다. **예약은 기본 브랜치의 파일에서만 서므로** 되돌림이 듣는 자리도 머지 뒤의 main 뿐이다.

## 복원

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

**명령을 이 문서에서 뽑아** 돌렸다(손으로 베끼지 않았다). ① `git restore` **exit 0** · ② 스테이징은
복원 목록의 수정이 `M`, 원천에 없는 evidence 가 `D` — 수는 명령 출력이 센다 · ③ `git diff <원천>`
**빈 출력** · 미추적 **0**(`--untracked-files=all`) · ④⑤⑥ **트리 동일성으로 갈음**
(`git write-tree` == `git rev-parse <원천>^{tree}`).

**갈음 근거는 트리 동일성 하나다** — 되돌린 트리가 원천의 트리와 같은 해시이므로 그 커밋의 CI 가 이미
잰 입력과 같다. 「HEAD 가 초록이다」를 근거로 쓰지 않았다(되돌린 트리는 HEAD 가 아니다). 그것이 서는
까닭은 **되돌림 목록이 base..실측 HEAD 의 변경 전부**라는 데 있다.

**실측 HEAD**: `cdb6d7af03ca1fef88d9712793197fcc645b737d`(이 slice 의 **마지막 산출물 커밋**).
**이 뒤에 오는 커밋은 evidence 뿐이고 그 파일은 전부 원천에 없는 신설이다** — 전칭식:
`reports/evidence/m17/17m-pulse-cadence/` **전체가 원천에 없다**(열거와 원천 부재 확인은 verifier 가
판정 SHA 에서 한다). 그 예외를 쓰면 ② 의 **D 수는 판정 SHA 에서 다시 센다**. **실측 뒤 병합이 없다**도
함께 본다(`git rev-list --merges <실측 HEAD>..<판정 SHA>` 빈 출력).
