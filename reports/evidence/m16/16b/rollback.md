# M16 / 16B — rollback

```yaml
착수 base:  fbce377417bb2d690c2cd6c4548ebf445c561507
복원 원천:  ea6c0bfdfa0ebe0c8e12b4777a94b6cc6969f8ac   # 이 브랜치에 **마지막으로** 병합한 main 커밋(PR #233), 고정
실측 HEAD:  05e1623e083a32e2812c70410d9d70e81583ce4b   # 이 slice 의 마지막 산출물 커밋(그 병합 뒤의 절 번호 정리)
```

## 복원 원천이 착수 base 가 아닌 사유

이 브랜치는 main 을 **세 번** 병합했다(PR #230 · #228 · #233, 전부 `--no-ff`). 그래서 **착수 base 에서
복원하면 main 의 일을 지운다** — `in_scope` 경로 가운데 base 와 마지막으로 병합한 main 커밋에서
**다른 blob 이 93 개**다(아래 ③b). 복원 원천은 그 **마지막 병합 main 커밋의 고정 SHA** 이고, 움직이는
`origin/main` 이 아니다.

전제: **그 SHA 에 이 slice 가 없다.** `git cat-file -e <원천>:tools/prod-sample-gauge.sh` 가 실패한다
(이 slice 의 첫 산출물이 그 커밋에 없다는 뜻이고, 그래서 위 복원이 이 slice 만 걷는다).

## 되돌리는 명령 — in_scope 경로 한정

range revert 가 아니다. 경로는 **개별 인자**로 준다(계약 `in_scope` 그대로).

```bash
git restore --source=ea6c0bfdfa0ebe0c8e12b4777a94b6cc6969f8ac --staged --worktree -- \
  app/src/main/kotlin/bidvector/app/ app/src/test/kotlin/bidvector/app/ app/build.gradle.kts \
  workflow/src/main/kotlin/bidvector/workflow/ workflow/src/test/kotlin/bidvector/workflow/ \
  adapters/src/main/kotlin/bidvector/adapters/ adapters/src/test/kotlin/bidvector/adapters/ \
  tools/prod-sample-gauge.sh tools/prod-env.sh tools/prod-guards-check.sh tools/one-command-check.sh \
  docs/runbook/m7-7f-production.md config/quality/ \
  docs/discovery/capability-map.md milestone-16.md reports/evidence/m16/16b/
```

**머지 뒤에는 PR revert 로 되돌린다** — 위 명령은 머지 전 경로다.

## 복원 목록 — 기계 산출

목록은 손으로 적지 않는다. 산출 명령과 그 결과의 **계수**만 남긴다(라운드마다 재산출한다).

```bash
git diff --name-status <원천>..<실측 HEAD> -- <위 경로들>                 # A 20 · M 13
git diff --name-only  <원천>..<실측 HEAD> | LC_ALL=C sort > all.txt
git diff --name-only  <원천>..<실측 HEAD> -- <위 경로들> | LC_ALL=C sort > in.txt
comm -23 all.txt in.txt                                                   # 빈 출력 = in_scope 밖 변경 0
```

실측: 복원 목록 **33**(A 20 · M 13) · `comm -23` **빈 출력**. 이 등식은 공허하지 않다 — 이 slice 는
`app/build.gradle.kts` 와 `tools/prod-env.sh` 를 만졌고 그 둘은 착수 계약의 목록에 **없었다**(계약 갱신
②·③ 가 더했다). 목록을 갱신하지 않았다면 `comm -23` 이 그 두 줄을 냈다.

## 실측 ①~⑥ — 버릴 clone

clone 은 저장소 밖(세션 scratchpad)에서 `--no-hardlinks` 로 떴고 `실측 HEAD` 를 checkout 했다.

| | 재는 것 | 실측 |
|---|---|---|
| ① | 복원 명령의 종료 코드 | `0` |
| ② | 되돌린 항목의 종류별 계수 | `D 20 · M 13`(합 33 = 복원 목록의 항목 수) |
| ③ | in_scope 가 원천과 같은가 | `git diff --quiet <원천> -- <경로들>` **빈 출력** |
| ③b | **셋째 단언** — 복원 대상 blob 이 착수 base 와 새 원천에서 같은가 | **93 개가 다르다** → 새 원천 기준으로 다시 셌다(①②③ 가 그 측정이다) |
| ④⑤⑥ | 컴파일 · test · 게이트 | **트리 동일성으로 갈음**(아래) |

**④⑤⑥ 을 트리 동일성으로 갈음한다.** 복원 뒤 `git diff --quiet <원천>` 이 **전체 트리에서** 빈 출력이고
미추적 잔존도 0 이다 — 되돌린 트리가 그 main 커밋과 **바이트로 같다**. 그 커밋은 머지된 main(PR #233)
이고 그 커밋의 CI 가 초록이었다. 「HEAD 초록」으로 갈음하지 않는다(그것은 다른 트리의 사실이다) —
갈음의 근거는 **같은 트리**다.

## 끄는 법 — 되돌리지 않고

되돌림이 과한 경우의 경로다(배선이 조건 하나에 묶여 있다).

- **러너**: `bidvector.sample-gauge.mode=once` 가 없으면 배선 전체가 올라오지 않는다 — 러너도, 읽기
  어댑터도, 키 스캔도 서지 않는다. 그 줄은 래퍼가 일회 run 에만 주므로 상시 app 서비스에는 애초에 없다.
- **timer**: `sudo systemctl disable --now bidvector-sample-gauge.timer`(runbook §17.6).

둘 다 **쓰기 0 인 갈래**라 끄는 것으로 잃는 데이터가 없다.

## 실측 뒤 움직인 것 — verifier 가 대조할 전칭식

`실측 HEAD` 뒤의 커밋은 **evidence 뿐**이다(전부 `reports/evidence/m16/16b/`). 그래서

```bash
git diff --name-only <실측 HEAD>..<판정 SHA> -- <복원 목록의 경로들>
git rev-list --merges <실측 HEAD>..<판정 SHA>
```

의 첫 명령이 내는 경로는 **전부 `reports/evidence/m16/16b/` 아래이고, 그 전부가 복원 원천에 없는
신설 파일**이다(그 디렉터리는 그 main 커밋에 존재하지 않는다). 둘째 명령은 **빈 출력**이다 — main
병합 셋은 모두 `실측 HEAD` **앞**에 있다(마지막 병합 뒤의 커밋은 절 번호 정리 하나와 evidence 뿐이다). 열거와 원천 부재 확인은 verifier 가 한다.
