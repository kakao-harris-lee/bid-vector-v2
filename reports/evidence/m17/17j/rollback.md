# M17 / 17J — rollback

되돌리는 대상은 **in_scope 경로의 변경**이다(range revert 가 아니다). 이 slice 는 **거동을 켜는
flag·route·writer 를 만들지 않는다** — 산출물은 저장소의 스크립트 둘과 문서이고, **운영에 걸리는 것은
운영자가 `sudo` 로 unit 을 깔 때**다. 그래서 되돌림은 두 층이다.

## 층 1 — 운영에 이미 걸렸다면 (운영자 · 이 slice 밖)

`sudo systemctl disable --now bidvector-backup.timer` 한 줄이면 **그 뒤 아무것도 돌지 않는다**
(runbook §8.7 「끄는 법」). unit 파일과 drop-in 은 남겨도 무해하다. **이미 뜬 백업은 지우지 않는다** —
보관 정리도 함께 멈추므로 쌓인 벌은 `--prune-only` 로 한 번 정리하거나 그대로 둔다.
**예상 복구 시간: 1 분 안**(systemd 한 줄).

## 층 2 — 저장소에서 되돌린다 (이 slice 의 몫)

### 전제

- 복원 원천은 **고정 SHA** `523aa121bbb3d9e76658655e09c817ccf66626ea` 다(= 이 slice 의 base). 움직이는
  `origin/main` 을 쓰지 않는다.
- **이 브랜치에 main 병합이 없다** — `git rev-list --merges <base>..HEAD` 가 빈 출력이다(아래 실측).
  그래서 공유 파일 복원이 다른 slice 의 줄을 떨어뜨릴 수 없다.
- 그 SHA 는 HEAD 의 **조상**이고 이 slice 의 **첫 산출물 커밋을 담지 않는다**(아래 실측).
- **머지 전**을 전제한다. 머지 뒤의 되돌림은 그 PR 의 머지 커밋 revert 다 — 같은 복원은 머지 순간
  아무것도 지우지 않으면서 exit 0 을 낸다(의미가 뒤집힌다).
- **하네스 경로(`CLAUDE.md`·`.claude/**`)는 되돌리지 않는다** — 이 slice 의 range 에 그 경로의 커밋이
  **0 건**이다(`git log --oneline <base>..HEAD -- CLAUDE.md .claude/`).

### 명령 — in_scope 경로 한정

```bash
git restore --source=523aa121bbb3d9e76658655e09c817ccf66626ea --staged --worktree -- \
  tools/prod-backup.sh \
  tools/prod-restore-check.sh \
  tools/prod-guards-check.sh \
  docs/runbook/m7-7f-production.md \
  config/quality/runbook-prod-path-lines.txt \
  docs/discovery/capability-map.md \
  milestone-17.md \
  reports/evidence/m17/17j
```

경로는 **개별 인자**다(변수 하나로 묶으면 pathspec 이 하나가 된다). `--source` 에 없는 경로는
**삭제되므로** 신규 파일에 별도 `git rm` 이 필요 없다 — 이 slice 의 신규는 `tools/prod-backup.sh` ·
`tools/prod-restore-check.sh` · `reports/evidence/m17/17j/` 셋이다.

**복원 목록은 기계 산출이다** — `git diff --name-status <base>..HEAD` 가 낸 집합과 위 인자 목록이 같다
(`comm -23` 빈 출력). 라운드마다 재산출한다.

**hunk 격리는 쓰지 않는다.** 이 slice 가 만지는 공유 파일(가드·runbook·등재본·capability-map·
milestone)의 `<base>..HEAD` 커밋은 **전부 이 slice 의 것**이므로(위 「하네스 경로 0 건」과
`git log --oneline <base>..HEAD -- <그 파일들>` 가 그 증인이다) 통째 복원이 남의 줄을 걷지 않는다.

### 「되돌림 대상이 움직였는가」 — 실측 HEAD 이후

`실측 HEAD` 와 판정 SHA 는 **영원히 다르다**(evidence 커밋이 언제나 뒤에 온다). 봐야 하는 것은 그 사이에
**되돌림 대상이 움직였는가**다: `git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 경로들>` 이 빈
출력이면 유효하다. 비지 않으면 **전칭식 하나만 적는다**:

> 나온 경로는 전부 **원천(`523aa121b…`)에 없는 신설 파일**이다.

열거와 원천 부재 확인은 verifier 가 한다(이 문서가 그 목록을 적으면 커밋마다 낡는다). 그리고
`git rev-list --merges <실측 HEAD>..<판정 SHA>` 도 빈 출력인지 본다.

**복원 원천을 바꾸지 않았다** — base 와 「이 브랜치에 마지막으로 병합한 main 커밋」이 같은 SHA 이므로
셋째 단언(복원 대상 blob 이 착수 base 와 새 원천에서 같은가)을 잴 자리가 없다.

### 실측 ①~⑥ (버릴 clone)

**실측 HEAD: `37464b3814fcffaa2fba5c329446784681ec6c5f`**(머지 전 일괄 정리의 마지막 산출물 커밋)

| 걸음 | 결과 |
|---|---|
| ⓐ base 가 HEAD 의 조상 | 참 (`merge-base --is-ancestor`) |
| ⓑ base 가 첫 산출물 커밋을 담지 않음 | 참 — **첫 산출물 커밋 `e4aa7424c2fc7e825d0fbe950da8bac31f7d4052` 이 base 의 조상이 아니다**(`merge-base --is-ancestor <첫 산출물> <base>` 가 거짓이다. 앞 판은 이 관계를 거꾸로 적었다) |
| ⓒ `rev-list --merges <base>..HEAD` | **빈 출력** — 이 브랜치에 main 병합이 없다 |
| ① 복원 명령 종료 코드 | **0** |
| ② `git status --porcelain` D/M 수 | **D 5 · M 5 · 전체 10** — 인자는 여덟 경로이고 그 가운데 `reports/evidence/m17/17j` 는 **파일 셋을 담은 디렉터리**라 porcelain 이 열 줄을 낸다. D = 신설 다섯(스크립트 둘 + evidence 셋) · M = 공유 다섯(가드·runbook·등재본·capability-map·milestone). **이 수는 손으로 적지 않는다** — 위 복원 명령 뒤의 `git status --porcelain -- <여덟 인자>` 가 낸다 |
| ③ `git diff <base> -- <경로들>` 줄 수 · 트리 동일성 | diff **0 줄** · `write-tree` = `7d1b0238ecb5acdc23ec7c5dc71148d0fc249514` = **base tree 와 같다**(바이트 동일) |
| ④⑤ 되돌린 트리의 `./gradlew check`(compile + test · `--continue`) | **트리 동일성으로 갈음한다** — ③ 의 `write-tree` 가 이 라운드에도 **같은 해시**(`7d1b0238e…`)이므로 되돌린 트리는 앞 라운드에 전건을 돌린 그 트리와 **바이트로 같다**. 그때의 측정: **exit 0** — `BUILD SUCCESSFUL in 40m 3s` · 433 actionable tasks(278 executed · 155 from cache) · 로그에 `FAILED` **0 줄**(`--continue` 라 첫 빨강에서 멈추지 않는다) · `:app:test`·`:leakPatternGate` 실행(UP-TO-DATE 아님). **두 번 쟀다**(앞 판정 시점과 수정 라운드 1). 마지막 실측 HEAD 에서는 ③ 의 **트리 동일성**으로 갈음한다 — 되돌린 트리가 base 와 **바이트로 같으므로** 같은 명령이 같은 답을 낸다(그 갈음은 「HEAD 초록」이 아니라 트리 동일성에만 기댄다) |
| ⑥ 되돌린 트리의 `./tools/prod-guards-check.sh` | **exit 0** — `통과 1015 · 어긋남 0`(= base 의 계수. 이 slice 의 1338 에서 323 이 사라졌다 · 이 라운드에 다시 쟀다 · **세 번 쟀다**). **`nohup` 없이 돌린다** — `nohup` 아래에서는 같은 트리가 `987 · 28`(전부 HUP 신호 단언)이고 그것은 부하가 아니라 **SIGHUP 무시 상속**이다 |

**갈음은 「HEAD 초록」이 아니라 트리 동일성으로만** — ③ 의 `write-tree` 가 base tree 와 같으면 그
트리는 base 와 **바이트로** 같고, ④⑤⑥ 은 그 사실의 확인이다.

### 되돌린 뒤 무엇이 남는가

- `OPEN-17G-NO-BACKUP-TIMER` 가 17G 가 적은 문면으로 돌아간다(정기 백업이 걸린 적이 없다).
- runbook §8.1 이 일곱 줄의 셸 토막으로 돌아가고 §8.7 이 사라진다.
- 가드의 통과 계수가 base 의 값으로 돌아간다(`통과 1015` — 실측했다. 이 slice 의 계수는 1338 이다).
- **운영에는 아무 변화가 없다** — 이 slice 는 `/etc`·systemd 를 만지지 않았고 운영 DB·볼륨·백업
  디렉터리에 쓰기가 0 이었다. 층 1 이 끝났으면 거기서도 남는 것이 없다.
