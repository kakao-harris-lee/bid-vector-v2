# M17 / 17m-pulse-cadence — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은
`556070bcf5aa5578ede1086b2b5c092caf38a625` — main 을 따라잡으려 **두 번째로** 병합한 main 커밋
(18A #250 포함, 2026-12-11)이고 **고정**이다(움직이는 `origin/main` 이 아니다). 착수 base 는
`e5f569993caef3ee0c6f561049393515c9530d7f` 였고, 병합 둘(`c9a59cd8d` → `556070bcf`)을 따라 원천을
옮겼다.

- **ⓐ 그 SHA 에 이 slice 가 없다** — 첫 산출물 커밋 `4969df801`(계약)로
  `git merge-base --is-ancestor 4969df801 556070bcf` 가 **exit 1**(조상 아님).
- **셋째 단언 — 원천을 옮겨도 셈이 그대로다.** 복원 대상 여덟의 blob 을 옛 원천과 새 원천에서
  맞대면 **전부 같다**(다섯은 같은 blob, 셋은 **양쪽 모두 부재**인 evidence 신설분). 그래서 수를 새
  원천 기준으로 다시 셀 자리가 없다. 병합 둘이 가져온 것(#257 의 `docker/` 둘 · 18A 의 web 과 제
  evidence)은 이 목록과 **겹치지 않는다** — 18A 의 71 경로 ∩ 이 slice 의 8 경로 = 공집합이다.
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
git restore --source=556070bcf5aa5578ede1086b2b5c092caf38a625 --staged --worktree -- \
  .github/workflows/pulse.yml \
  docs/runbook/m7-7f-production.md \
  milestone-17.md \
  reports/evidence/m17/17m-pulse-cadence \
  tools/pulse-workflow-check.sh \
  tools/pulse-workflow-contract.py
```

## 되돌림 자체의 실측 (버릴 clone)

**명령을 이 문서에서 뽑아** 돌렸다(손으로 베끼지 않았다 · 임시 clone 에서 `git -C` 로). 복원 인자가
기계 산출 목록을 덮는지도 `comm -23` 으로 **빈 출력**을 확인했다.

- ① `git restore` **exit 0**
- ② 스테이징의 `M`/`D` 수 — 복원 목록의 수정이 `M`, 원천에 없는 evidence 가 `D`(수는 명령 출력이 센다)
- ③ `git diff <원천>` **빈 출력** · 미추적 **0**(`--untracked-files=all`)
- ④⑤⑥ **트리 동일성으로 갈음** — `git write-tree` == `git rev-parse <원천>^{tree}`
- **「내 표지 0 · 남의 표지 보존」** — 되돌린 트리에 이 slice 의 표지가 **0** 이고, 같은 트리에
  **남의 표지**(#257 의 `docker/` 둘과 18A 의 web 파일들)가 **그대로 남는다**. 병합 뒤의
  되돌림이므로 둘 다 센다. **표지는 복원 원천에 없는 어휘로만 고른다** — 어휘를 고른 뒤
  `git grep -l <어휘> <원천>` 이 0 인지 먼저 본다(첫 셈에서 `field_number` 를 표지로 썼다가
  상류에 이미 있는 이름이라 「내 표지 2」가 나왔다. 그 둘은 이 slice 와 무관한 파일이었다).

**갈음 근거는 트리 동일성 하나다** — 되돌린 트리가 원천의 트리와 같은 해시이므로 그 커밋의 CI 가 이미
잰 입력과 같다. 「HEAD 가 초록이다」를 근거로 쓰지 않았다(되돌린 트리는 HEAD 가 아니다). 그것이 서는
까닭은 **되돌림 목록이 <원천>..실측 HEAD 의 변경 전부**라는 데 있다.

**실측 HEAD**: `7af48f26bfb836c9fb6a8ab9ed71f04fd06e80b0`(이 slice 의 **마지막 산출물 커밋**).
main 병합 둘(`55e85a816` · `b7d629b8c`)은 그보다 앞이다 — 조치 라운드가 게이트 술어를 고쳐 병합
뒤로 산출물이 왔고, 실측 자리는 **그 가운데 가장 뒤의 것**이다.
**이 뒤에 오는 커밋은 evidence 뿐이고 그 파일은 전부 원천에 없는 신설이다** — 전칭식:
`reports/evidence/m17/17m-pulse-cadence/` **전체가 원천에 없다**(열거와 원천 부재 확인은 verifier 가
판정 SHA 에서 한다). 그 예외를 쓰면 ② 의 **D 수는 판정 SHA 에서 다시 센다**. **실측 뒤 병합이 없다**도
함께 본다(`git rev-list --merges <실측 HEAD>..<판정 SHA>` 빈 출력).
