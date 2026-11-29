# M16/16A — rollback

```
base:      79873c55293121c85e1503d3f00e2942cba43457
공유 원천:  625d7f037e4e51f430cfb405f4dbd2949c6bbfe1   # #215(16A1) 병합 커밋 — **공유 파일 셋**이 여기서 복원된다
실측 HEAD:  d88710af08d1be35e253985b7f44b002cdf02be4   # 이 slice 의 마지막 산출물 커밋(= main 병합 커밋)
```

**range revert 가 아니라 in_scope 경로 한정 복원이다.** 이 slice 의 커밋 집합은 range 가 아니라
in_scope 경로의 변경이고, 공유 트리에는 남의 커밋이 섞인다.

## 1. 복원

```bash
# ① in_scope — base 에서
git restore --source=79873c55293121c85e1503d3f00e2942cba43457 --staged --worktree -- \
  tools/prod-opening-collection.sh tools/prod-opening-promote.sh \
  tools/prod-env.sh tools/prod-collection.sh tools/prod-guards-check.sh \
  docs/runbook/m7-7f-production.md \
  config/quality/runbook-prod-path-lines.txt config/quality/runbook-koneps-env-lines.txt \
  reports/evidence/m16/16a \
  procurement/src/main/kotlin/bidvector/procurement/OpeningPromotion.kt \
  adapters/src/main/kotlin/bidvector/adapters/persistence/JdbcOpeningRawAxisSource.kt \
  workflow/src/main/kotlin/bidvector/workflow/collection/PromoteOpeningResultsUseCase.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/OpeningRawAxisSampleRestrictionTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/OpeningPromotionRepositoryTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/persistence/OpeningPromotionAssemblyTest.kt \
  adapters/src/test/kotlin/bidvector/adapters/opening/OpeningViewDbFixture.kt \
  app/src/test/kotlin/bidvector/app/collection/OpeningPromotionRunnerLockTest.kt \
  workflow/src/test/kotlin/bidvector/workflow/collection/PromoteOpeningResultsUseCaseTest.kt \
  workflow/src/test/kotlin/bidvector/workflow/collection/PromoteOpeningTestSupport.kt \
  web/e2e/harness/opening-axis.mjs \
  web/e2e/harness/opening-axis.test.mjs

# (위 마지막 둘은 **계약 갱신 ② 가 더한 in_scope** 다 — 여정 하네스의 승격 계수 기대가 사는 자리.
#  base 에 **있는** 파일이므로 복원은 그 판으로 되돌린다. 신설 파일 예외의 대상이 아니다.)

# ② 공유 파일 **셋** — base 가 아니라 #215 병합 커밋에서
git restore --source=625d7f037e4e51f430cfb405f4dbd2949c6bbfe1 --staged --worktree -- \
  milestone-16.md config/quality/gate-tests.properties docs/discovery/capability-map.md
```

**왜 공유 파일의 원천이 다른가.** 이 셋은 16A1(#215)이 base **뒤에** 같이 만진 자리다 — base 에서
복원하면 **16A1 의 내용이 함께 사라진다**(16A1 절 · test 등재 여섯 줄 · OPEN 행 여섯). 그 커밋에서
복원하면 16A 의 줄만 사라지고 남의 줄은 남는다. 그 커밋은 **고정 SHA** 다 — 움직이는 `origin/main` 을
쓰지 않는다. 병합 전 판에서는 이 자리가 `milestone-16.md` 한 파일이었고 원천도 달랐다. **병합이 공유
파일의 집합과 원천을 둘 다 바꾼다**는 것이 이 절의 내용이다.

**전제 셋**(실측은 §3 의 clone 에서 같은 명령으로 돈다).

1. **그 SHA 에 이 slice 의 산출물이 없다** — 두 래퍼와 이 evidence 를 `git cat-file -e` 로 묻는다(셋 다 없다).
2. **복원 대상 blob 이 base 와 새 원천에서 다르다** — 그래서 원천 선택이 결과를 바꾼다. 셋 전부 다르고,
   그러므로 「내 표지 0 · 남의 표지 보존」 계수는 **새 원천 기준**으로 센다.
3. **16A0 종결 문단은 그 원천에 없다.** `82408c2cc`(팀장의 그 문단 커밋)는 `625d7f037` 의 조상이 **아니고**
   그 SHA 의 `milestone-16.md` 에 그 문단이 **0** 줄이다 — 그 문단은 내 브랜치에만 있다. 그래서 이 복원은
   그 한 문단을 **되살리지 못한다**. **머지 뒤 그 문단까지 되돌리는 길은 PR revert 다**(파일 복원이 아니다).

## 2. 복원 목록은 기계 산출이다

```bash
git diff --name-status 79873c55293121c85e1503d3f00e2942cba43457..d88710af08d1be35e253985b7f44b002cdf02be4
```

그 출력의 경로가 위 두 pathspec 에 덮이는지 본다(선언에만 있는 경로는 무해하다). 라운드마다 다시
산출한다.

**병합 뒤에는 그 출력이 이 slice 의 커밋 집합이 아니다.** `base..HEAD` 에는 #215 가 끌어온 남의 경로가
섞인다 — 되돌릴 것은 그 가운데 **이 slice 가 만진 경로**뿐이다. 그래서 「덮이지 않은 경로」는 0 이 아니고,
대신 **그 경로 전부가 #215 의 것인가**를 센다: `git diff --quiet <base>..<공유 원천> -- <그 경로>` 가
비지 않으면(= 그 경로가 #215 에서 바뀌었으면) 남의 것이다. 하나라도 그 둘 밖이면 미검증이다.

## 3. 실측 (버릴 clone · 2026-11-29)

실측 clone 은 `git clone --local` 로 뜨고 위 `실측 HEAD` 를 체크아웃한 뒤 위 두 명령을 돌렸다. 공유
트리는 건드리지 않았다.

**실측 자리는 그 slice 의 마지막 산출물 커밋이고, 되돌림 대상이 움직이면 앞 실측은 무효다** — 산출물
커밋이 더 생기면 여기서 다시 잰다(§4 의 술어가 그 어긋남을 잡는다).

| 걸음 | 결과 |
|---|---|
| ⓐ 원천의 전제 | 새 원천에 두 래퍼와 이 evidence 가 **없다**(셋 다) · 복원 대상 blob 이 base 와 새 원천에서 **셋 다 다르다**(그래서 계수는 새 원천 기준이다) |
| ① 명령 종료 | 두 `restore` 모두 `0` |
| ② D/M 계수 | `D` 6 · `M` 20 (26 = 선언 목록이 덮는 경로 수와 같다) |
| ② 선언 밖 | `base..실측 HEAD` 의 경로는 **64** 이고 그 가운데 **38** 이 선언 밖이다 — 그 38 **전부**가 #215 에서 바뀐 경로다(병합이 끌어온 남의 것이고 이 slice 의 커밋 집합이 아니다) |
| ③ 트리 동일성 | `git diff --quiet <base> -- <in_scope>` **빈 diff** · `git diff --quiet <공유 원천> -- <공유 파일 셋>` **빈 diff** |
| ③ 내 표지 0 | 복원된 공유 파일 셋에서 16A 결과 문단 **0** · 내 test 등재 줄 **0** · 내 OPEN 행 **0** |
| ③ 남의 표지 보존 | 같은 셋에서 16A1 절 **1** · 16A1 test 등재 줄 **1** · 16A1 OPEN 행 **1** |
| ③ 신설 파일 | 두 래퍼와 이 evidence 가 **없다** |
| ④ compile | `--no-build-cache --rerun-tasks` 로 `38 actionable tasks: 38 executed` · `compile(Test)?Kotlin` **열다섯**이 실행되어 성공(FROM-CACHE 0 — 캐시 적중은 실행이 아니다) |
| ⑤ test | 복원된 트리에서 승격 왕복·조립·use case·바이트코드 층 게이트·러너 잠금 초록(세 호출 전부 `0`) |
| ⑥ 게이트 | `./tools/prod-guards-check.sh` → 통과 **527** · 어긋남 0(base 의 수) |

**갈음은 「HEAD 초록」이 아니라 트리 동일성이다** — ③ 의 빈 diff 둘이 그 자리이고, ④⑤⑥ 은 그 트리가
실제로 서는지를 따로 잰다.

## 4. 실측 HEAD 와 판정 SHA 사이

`실측 HEAD == 판정 SHA` 는 **기대하지 않는다** — evidence 커밋은 언제나 뒤에 온다. 보는 것은 **그 사이에
되돌림 대상이 움직였는가**다.

```bash
git diff --name-only d88710af08d1be35e253985b7f44b002cdf02be4..<판정 SHA> -- <위 두 pathspec>
git rev-list --merges d88710af08d1be35e253985b7f44b002cdf02be4..<판정 SHA>
```

빈 출력이면 유효하다. **한 줄이라도 나오면, 나온 경로가 전부 `reports/evidence/m16/16a/` 아래의
신설 파일 — 그 경로의 복원 원천(이 셋은 ①, 즉 base)에 존재하지 않는 파일 — 일 때만 유효하다**(그 복원은
그 경로에서 아무것도 지우지 않고 「없음」을 유지한다). 그 열거와 원천 부재 확인은 verifier 가 한다.
공유 파일 셋이 나오면 그 예외가 아니다(원천에 **있는** 파일이다). 그 밖의 경로가 나오거나
`rev-list --merges` 가 비지 않으면 **미검증**이고 재실측이 필요하다 — 실측 자리가 병합 커밋이므로 그
뒤로는 병합이 없어야 한다.

main 병합이 마지막 산출물 커밋 뒤에 오면 실측 자리는 **그 병합 커밋**이다.

## 5. 끄는 법 — 되돌리지 않고 멈추는 길

코드를 되돌리지 않고 거동만 끄는 길이 둘이다(runbook §15.8 이 정본이다).

1. **타이머 둘을 끈다** — `sudo systemctl disable --now bidvector-opening-collection.timer
   bidvector-opening-promote.timer`. 이미 들어온 원문과 승격된 행은 그대로다.
2. **러너의 배선 조건** — 두 러너는 `bidvector.opening-collection.mode=once` ·
   `bidvector.opening-promote.mode=once` 일 때만 배선 전체가 올라온다. 그 인자가 없으면 러너도, 어댑터도,
   canonical 저장소도 서지 않는다.

**slice 안에서 켠 것이 없다** — unit·timer 는 문면이고 `/etc`·systemd 를 만지지 않았다. 그래서 이 slice
자신의 되돌림은 **파일 복원 하나**이고 운영 상태를 되돌릴 것이 없다.

**승격이 쓴 canonical 행은 파일 복원으로 되돌아가지 않는다** — 이 slice 는 운영 DB 에 쓰지 않았으므로
오늘은 되돌릴 행이 0 이다. 머지·반입 뒤 첫 실 run 이 쓴 뒤의 처방은 백업이다(runbook §8) — 승격 러너에는
되돌림 경로가 없다.
