# M16 / 16B — rollback

```yaml
base_sha: fbce377417bb2d690c2cd6c4548ebf445c561507
실측 HEAD: 64b1bf17b6ab7900e9659c20b30a6ea77f25a522   # 이 slice 의 마지막 산출물 커밋
```

## 되돌리는 명령 — in_scope 경로 한정

range revert 가 아니다. 경로는 **개별 인자**로 준다(계약 `in_scope` 그대로).

```bash
git restore --source=fbce377417bb2d690c2cd6c4548ebf445c561507 --staged --worktree -- \
  app/src/main/kotlin/bidvector/app/ app/src/test/kotlin/bidvector/app/ app/build.gradle.kts \
  workflow/src/main/kotlin/bidvector/workflow/ workflow/src/test/kotlin/bidvector/workflow/ \
  adapters/src/main/kotlin/bidvector/adapters/ adapters/src/test/kotlin/bidvector/adapters/ \
  tools/prod-sample-gauge.sh tools/prod-guards-check.sh tools/one-command-check.sh \
  docs/runbook/m7-7f-production.md config/quality/ \
  docs/discovery/capability-map.md milestone-16.md reports/evidence/m16/16b/
```

**머지 뒤에는 PR revert 로 되돌린다** — 위 명령은 머지 전 경로다(base 가 이 브랜치의 착수 main 커밋이고,
그 커밋에는 이 slice 가 없다).

## 복원 목록 — 기계 산출

목록은 손으로 적지 않는다. 산출 명령과 그 결과의 **계수**만 남긴다(라운드마다 재산출한다).

```bash
git diff --name-status <base>..<실측 HEAD> -- <위 경로들>      # 27 항목
git diff --name-only  <base>..<실측 HEAD> | LC_ALL=C sort > all.txt
git diff --name-only  <base>..<실측 HEAD> -- <위 경로들> | LC_ALL=C sort > in.txt
comm -23 all.txt in.txt                                       # 빈 출력 = in_scope 밖 변경 0
```

실측: 전체 **27** · in_scope **27** · `comm -23` **빈 출력**. 이 등식은 공허하지 않다 — 이 slice 는
`app/build.gradle.kts` 를 만졌고 그 경로는 착수 계약의 목록에 **없었다**(계약 갱신 ② 가 더했다).
목록을 갱신하지 않았다면 `comm -23` 이 그 한 줄을 냈다.

## 실측 ①~⑥ — 버릴 clone

clone 은 저장소 밖(세션 scratchpad)에서 `--no-hardlinks` 로 떴고 `실측 HEAD` 를 checkout 했다.

| | 재는 것 | 실측 |
|---|---|---|
| ① | 복원 명령의 종료 코드 | `0` |
| ② | 되돌린 항목의 종류별 계수 | `D 17 · M 10`(합 27 = 복원 목록의 항목 수) |
| ③ | in_scope 가 base 와 같은가 | `git diff --quiet <base> -- <경로들>` **빈 출력** |
| ④⑤⑥ | 컴파일 · test · 게이트 | **트리 동일성으로 갈음**(아래) |

**④⑤⑥ 을 트리 동일성으로 갈음한다.** 복원 뒤 `git diff --quiet <base>` 가 **전체 트리에서** 빈
출력이고 미추적 잔존도 0 이다 — 되돌린 트리가 base 와 **바이트로 같다**. base 는 머지된 main 커밋
(`fbce37741`, PR #231)이고 그 커밋의 CI 가 초록이었다. 「HEAD 초록」으로 갈음하지 않는다(그것은
다른 트리의 사실이다) — 갈음의 근거는 **같은 트리**다.

## 끄는 법 — 되돌리지 않고

되돌림이 과한 경우의 경로다(배선이 조건 하나에 묶여 있다).

- **러너**: `bidvector.sample-gauge.mode=once` 가 없으면 배선 전체가 올라오지 않는다 — 러너도, 읽기
  어댑터도, 키 스캔도 서지 않는다. 그 줄은 래퍼가 일회 run 에만 주므로 상시 app 서비스에는 애초에 없다.
- **timer**: `sudo systemctl disable --now bidvector-sample-gauge.timer`(runbook §16.6).

둘 다 **쓰기 0 인 갈래**라 끄는 것으로 잃는 데이터가 없다.

## 실측 뒤 움직인 것 — verifier 가 대조할 전칭식

`실측 HEAD` 뒤의 커밋은 **evidence 뿐**이다. 그래서

```bash
git diff --name-only <실측 HEAD>..<판정 SHA> -- <복원 목록의 경로들>
git rev-list --merges <실측 HEAD>..<판정 SHA>
```

의 첫 명령이 내는 경로는 **전부 `reports/evidence/m16/16b/` 아래의 파일이고, 그 전부가 복원 원천
(`base`)에 없는 신설 파일**이다(그 디렉터리는 base 에 존재하지 않는다). 둘째 명령은 **빈 출력**이다
(이 구간에 머지가 없다). 열거와 원천 부재 확인은 verifier 가 한다.
