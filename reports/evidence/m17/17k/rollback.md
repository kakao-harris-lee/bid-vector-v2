# M17 / 17K — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 이 브랜치가 병합한
**고정 main 커밋** `08b294bf70fbd0c3c6aeb168ec6279c0a69614d8` 다(움직이는 `origin/main` 이 아니다).
전제는 기계로 쟀다 — 첫 산출물 커밋이 그 SHA 의 조상이 아니고(`git merge-base --is-ancestor` exit 1),
신설 8 개가 그 SHA 에 **하나도 없다**(`git cat-file -e` 전수). **머지 뒤에 되돌리는 길은 PR revert**
이고 이 문서가 아니다.

복원 원천을 착수 base 에서 이 SHA 로 **바꿨으므로 셋째 단언을 쟀다**: 복원 대상 12 개 가운데
**7 개는 두 원천에서 blob 이 다르다**(`AppHttpDependencyGateTest.kt` · `architecture-policy.properties` ·
`gate-tests.properties` · `capability-map.md` · `m7-7f-production.md` · `milestone-17.md` ·
`prod-guards-check.sh`). 그래서 아래의 목록·수·실측은 **전부 새 원천 기준**으로 다시 산출했다.

```bash
git restore --source=08b294bf70fbd0c3c6aeb168ec6279c0a69614d8 --staged --worktree -- \
  app/src/test/kotlin/bidvector/app/architecture/AppHttpDependencyGateTest.kt \
  config/quality/architecture-policy.properties \
  config/quality/gate-tests.properties \
  config/quality/runbook-collection-step4-block.txt \
  config/quality/runbook-prod-path-lines.txt \
  config/quality/runbook-relay-env-lines.txt \
  docs/discovery/capability-map.md \
  docs/runbook/m7-7f-production.md \
  milestone-17.md \
  tools/prod-alert-check.sh \
  tools/prod-alert-telegram.sh \
  tools/prod-guards-check.sh
```

신설 파일은 `git restore` 가 지우지 않는다(원천에 없다) — 그 여덟은 따로 지운다. evidence 두 파일
(`commands.md`·`rollback.md`)은 이 문서가 쓰인 **뒤에** 커밋되므로 되돌리는 시점에 목록을 재산출한다
(`reports/evidence/m17/17k/` 를 통째로 지우는 것과 같다 — 그 디렉터리는 원천에 없다).

```bash
git rm -f --quiet -- \
  app/src/main/kotlin/bidvector/app/collection/FreshnessReportRunner.kt \
  app/src/main/kotlin/bidvector/app/wiring/FreshnessReportWiring.kt \
  app/src/test/kotlin/bidvector/app/collection/FreshnessReportRunnerTest.kt \
  config/quality/run-watch-units.txt \
  reports/evidence/m17/17k/commands.md \
  reports/evidence/m17/17k/rollback.md \
  reports/evidence/m17/17k/scope.md \
  tools/prod-run-watch.sh
```

## 복원 목록 — 기계 산출

```
A	app/src/main/kotlin/bidvector/app/collection/FreshnessReportRunner.kt
A	app/src/main/kotlin/bidvector/app/wiring/FreshnessReportWiring.kt
M	app/src/test/kotlin/bidvector/app/architecture/AppHttpDependencyGateTest.kt
A	app/src/test/kotlin/bidvector/app/collection/FreshnessReportRunnerTest.kt
M	config/quality/architecture-policy.properties
M	config/quality/gate-tests.properties
A	config/quality/run-watch-units.txt
M	config/quality/runbook-collection-step4-block.txt
M	config/quality/runbook-prod-path-lines.txt
M	config/quality/runbook-relay-env-lines.txt
M	docs/discovery/capability-map.md
M	docs/runbook/m7-7f-production.md
M	milestone-17.md
A	reports/evidence/m17/17k/commands.md
A	reports/evidence/m17/17k/rollback.md
A	reports/evidence/m17/17k/scope.md
M	tools/prod-alert-check.sh
M	tools/prod-alert-telegram.sh
M	tools/prod-guards-check.sh
A	tools/prod-run-watch.sh
```

수정 12 · 신설 8.

목록은 `git diff --name-status 08b294bf7..HEAD` 의 산출이고 **라운드마다 재산출**한다. 손으로 적은
경로가 없음을 **양방향 차집합**으로 쟀다 — 문서 20 · 기계 20 ·
「기계 − 문서」와 「문서 − 기계」가 둘 다 빈 집합이다(한쪽만 보면 문서가 더 적게 적은 쪽을 놓친다).

## 실측

`실측 HEAD: ed9645e26` (마지막 산출물 커밋 `29da2ebab` 의 자손인 evidence `commands.md` 커밋 —
되돌림 대상이 가장 적게 움직이는 자리다. **뒤에 오는 커밋의 수는 세지 않는다** — 라운드가 더 오면
그 수가 틀리고, 유효성은 아래의 전칭식이 든다)

판정 SHA 와의 사이에서 **되돌림 대상이 움직였는가**를 본다:
`git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 경로들>` 이 빈 출력이면 유효하다. 그 사이에 오는
커밋이 만지는 경로는 전부 `reports/evidence/m17/17k/` 아래의 **원천에 없는 신설 파일**이다(위 「원천
부재」 전수 확인이 그 전칭식을 든다 — 열거는 verifier 가 한다).
`git rev-list --merges <실측 HEAD>..<판정 SHA>` 도 빈 출력이어야 한다(그 사이에 main 병합이 오면 실측
자리는 그 병합 커밋이다).

버릴 clone 에서 ①~⑥ 을 쟀다.

- clone HEAD: ed9645e26 · 원천 08b294bf7
- 복원 대상: M 12 개 · A(신설 — restore 가 지우지 않는다) 8 개
- ① `git restore` exit 0 · `git rm -f`(신설) exit 0
- ② 되돌림이 움직인 것: `8 D · 12 M` (기대 12 M + 8 D = 20)
- ③ in_scope diff exit 0(0 = 빈 것) · **트리 전체** diff exit 0(0 = 원천과 트리가 같다) · 미추적 잔존 0
- ④ 구문 검사 전수(`tools/*.sh` 38 개) 실패 0
- ⑤ `prod-alert-check` exit 0 — `prod-alert-check: 87 건 전부 통과`
- ⑥ `prod-guards-check` exit 0 — `prod-guards-check: 통과 1637 · 어긋남 0`
- **Kotlin 축의 ④⑤⑥ 은 ③ 의 트리 동일성으로 갈음한다** — 복원 뒤 트리가 `08b294bf7` 의 트리와
  **바이트로 같으므로**(③ 둘째 줄) 그 자리의 컴파일·test·게이트는 그 main 커밋의 CI 가 이미 낸
  답이다. 갈음의 근거는 「HEAD 가 초록이다」가 아니라 트리 동일성 하나다
- 내 표지 — **항목 집합**으로. 이 slice 가 더한 항목 다섯이 걸리는 파일 수가 HEAD 에서
  `1 · 1 · 3 · 9 · 6` 이고 복원 뒤 **전부 0** 이다. 같은 다섯이 **원천에서도 전부 0** 이므로 이 0 은
  공허하지 않다(상류가 그 이름을 쓰고 있으면 음성 대조가 조용히 비는 자리다)
- 남의 표지 — 복원 뒤에만 있는 파일 0 개(`comm -13` 로 원천의 파일 집합과 비교 · 0 이어야 한다)

## 비활성화 — 되돌리지 않고 끄는 길

`sudo systemctl disable --now bidvector-run-watch.timer` 하나다(runbook §9.6 「끄는 법」). 그 뒤에는
감시가 돌지 않고 다른 갈래의 거동은 **바뀌지 않는다** — 감시는 읽기 전용이고 운영 잠금을 run 의
시작에 쥐지 않는다. 자료 축만 끄려면 `--skip-data` 가 아니라 **러너 이미지가 없는 상태**가 같은 답을
준다(그 축만 `UNKNOWN` 이고 축 A 는 그대로 판정된다). 인증서 감시의 경보만 끄려면 `20-alert.conf` 를
지운다(§9.5 「끄는 법」과 같은 꼴). 상태 파일(`/var/lib/bidvector-v2/run-watch.state`)은 남겨도 아무
일도 하지 않는다.

**이 slice 는 `/etc` 를 만들지 않았으므로 되돌릴 운영 자리가 없다** — unit·timer·drop-in 은 runbook 의
문면이고 설치는 운영자 걸음이다. 설치 전이면 되돌림의 운영 쪽 몫은 0 이다.
