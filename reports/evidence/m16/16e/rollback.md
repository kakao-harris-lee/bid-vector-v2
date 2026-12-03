# M16 / 16E — 되돌림

복원 원천: `ea6c0bfdfa0ebe0c8e12b4777a94b6cc6969f8ac` (main, **PR #233(M16/16A2) 머지 커밋** — 이 레인이 들인 **셋째** main 이고, 앞 원천 `9f154069d`(#228 · 17B)와 그 앞 `9099ab64d`(#230)를 담고 있다)
실측 HEAD: `79f9f2a5571853497eb6d146ceaefb80a51e133e` ← **마지막 산출물 커밋**(#233 병합 ·
evidence 커밋은 그 뒤에 온다)

**원천이 착수 base 가 아니고, 라운드마다 움직였다.** 팀장 지시로 수정 라운드 안에서 main 을 **두 번**
들였고 동결 뒤 PR 이 충돌해 **세 번째**를 들였다 — `9099ab64d`(#230) · `9f154069d`(#228 · 17B) · `ea6c0bfdf`(#233 · 16A2). 세 커밋 모두 **이 slice 와 같은 파일 셋을
만진 남의 산출물**을 담는다(#230: `gate-tests.properties`·`image-hygiene-check.sh`·`prod-env.sh` +
새 파일 `BidPredictionServicers.kt` · 17B: `gate-tests.properties`·`capability-map.md`·
`m7-7f-production.md` + 중복 래칫 한도와 `adapters/src/test` 공용 하네스). 착수 base 에서 복원하면 내
것과 함께 **남의 것까지 지운다** — 그래서 원천은 **마지막으로 병합한 그 커밋**이고, main 을 또 들이면
원천을 그 커밋으로 옮기고 **셋째 단언을 다시 센다**(공유 파일 규율).

**원천을 `origin/main` 으로 쓰지 않는다** — 그 이름은 움직인다. 고정 SHA 하나이고, 그 SHA 에 이
slice 의 산출물이 **없다**(⓪ — 이 레인의 커밋 전부가 그 SHA 의 조상이 아님을 이름으로 하나씩
실측했다). 머지 뒤에 되돌릴 일이 생기면 이 절차가 아니라 **PR revert** 다.

## 코드

```
git restore --source=ea6c0bfdfa0ebe0c8e12b4777a94b6cc6969f8ac --staged --worktree -- \
  adapters/src/main/kotlin/bidvector/adapters/ml/ \
  adapters/src/test/kotlin/bidvector/adapters/ml/ \
  config/quality/ \
  docker/compose.prod.yaml \
  docker/ml-serving.Dockerfile \
  docker/prod.env.template \
  docs/discovery/capability-map.md \
  docs/runbook/m7-7f-production.md \
  milestone-16.md \
  tools/image-hygiene-check.sh \
  tools/prod-env.sh \
  tools/prod-health.sh \
  tools/prod-proxy-sites-check.sh \
  tools/prod-release.sh \
  tools/prod-deploy.sh \
  tools/prod-guards-check.sh \
  reports/evidence/m16/16e/
```

경로는 **개별 인자**다(묶은 glob 금지). range revert 가 아닌 이유: 이 slice 의 커밋 집합은 range 가
아니라 in_scope 경로의 변경이고, 같은 range 에 다른 레인의 커밋이 섞일 수 있다.

`tools/` 의 넷은 **파일 단위**다 — 그 디렉터리에는 다른 레인이 함께 쓰는 스크립트가 많다. 반대로
`config/quality/` 와 두 `adapters/.../ml/` 는 디렉터리로 둔다(복원 목록 등식 ①b 가 그 선택을 잰다).

**되돌림 목록은 기계가 낸다** — 라운드마다 다시 산출한다:

```
git diff --name-status ea6c0bfdfa0ebe0c8e12b4777a94b6cc6969f8ac..<HEAD> -- <위 경로들>
```

## 실측 (버릴 clone, 실측 HEAD)

| 축 | 결과 |
|---|---|
| ⓪ 원천 전제 | 이 레인의 **산출물 커밋 전부** 미포함 OK — **레인 전용 경로**(`reports/evidence/m16/16e/` · `MlCallPolicyPreOperational.kt` · `MlCallPolicyDeadlineWireTest.kt`)의 커밋 **열둘**을 이름으로 하나씩 재 `git merge-base --is-ancestor <커밋> ea6c0bfdf` 가 전부 거짓이고, 원천에 `reports/evidence/m16/16e/` 가 **없다**(`ls-tree` 0 건). **공유 경로로 술어를 세우면 안 된다** — 그러면 착수 base 뒤 다른 레인이 그 파일에 넣은 커밋(`a76a574e8`)이 잡혀 「원천에 들어 있다」로 읽힌다(그 커밋은 내 것이 아니다 · 병합 커밋 셋도 그 자리의 대상이 아니다 — 원천을 **담는** 쪽이다) |
| ① 되돌림 대상 계수(새 원천 기준) | 전체 **27** · A 5 · M 21 · D 1 · R 0 |
| ①b 목록 등식 | `comm -23 <전체 변경> <이 목록 한정>` **빈 출력** — 복원 목록 밖 변경 0 |
| **셋째 단언** — 복원 대상 blob 이 착수 base 와 새 원천에서 같은가 | 같음 **13** · **다름 8** · 새 원천에만 1 · base 에만 0 · 양쪽에 없음(내 신설) 5. 다른 여덟은 **세** main 이 만진 공유 파일이다 — #230 쪽 셋 · 17B 쪽 둘에 **#233 쪽 셋**이 더해졌다(그 열거는 `git diff --name-only <착수 base> <원천> -- <복원 목록>` 이 낸다 — 손으로 적지 않는다) — **그래서 ①④⑤⑥ 의 기준이 새 원천이다** |
| ② `git restore` 종료 코드 | 0 |
| ③ 신설 파일 잔존 | 복원 뒤 미추적 **0 건** — `restore` 가 `--staged --worktree` 로 그 경로를 원천과 같게 만들어 추가 파일까지 지운다(`git clean` 이 지울 것이 남지 않는다) |
| ④ 트리 동일성 | 원천과 다른 경로 **0** · **전 저장소 기준으로도 0** |
| ⑤ 내 표지 0 | 열을 셌다 — `BIDVECTOR_ML_SHADOW_ADDRESS` 3→0 · `required.imports` 7→0 · `preOperationalMlCallPolicy` 4→0 · `MlCallPolicyDeadlineWireTest` 8→0 · `DeadlineRecordingBidPredictionServicer` 3→0 · `ml-serving.ML_ENGINE_BIND` 2→0 · `config --profiles` 4→0 · **r1 의 셋** `BIDVECTOR_PROD_BLOCKING_SERVICES` 3→0 · `_prod_health_verdict` 3→0 · `KIND_SUMMARY` 1→0 |
| ⑥ 남의 표지 보존 — **#230·17B 의 것이 돌아왔는가** | #230: `policy-file.sh` 1 파일 · `duplication-ratchet` 2 · `InProcessGrpcServer` 2 · `DelayedBidPredictionServicer` 2 · **17B**: `CandidatePrefilter` 28 · `seedNotice` 27 · `candidate-scope-census` 2 · 그리고 base 꼴이 돌아왔다(`placeholderMlCallPolicy` 3 · `profiles: ["ml"]` 2) · `ml_shadow_prediction` 4 · V 마이그레이션 **29** |
| ⑥b 계수형 — 「내 것만 사라진다」 | gate-tests 등재 줄 594→**593**(내 test 클래스 한 줄만 — 17B 가 들인 일곱은 남는다) · `prod.env.template` 키는 **양쪽 18**(수정 r1 에서 그 키를 걷었으므로 이 축은 이제 **변화 0** 이다 — 그 사실이 D-8 의 증인이다) |

**⑥ 이 이 라운드의 새 축이다** — 복원이 **같은 경로를 만진 남의 산출물을 지우지 않는가**. 「내 표지
0」만 세면 그 질문에 답하지 못한다(원천을 착수 base 로 두면 ⑤ 는 그대로 0 이고 ⑥ 의 넷이 0 이 된다 —
그것이 공유 파일 규율이 막는 사고다).

**버린 측정 하나**: ⓪ 술어를 「`rev-list --reverse <base>..<HEAD> --no-merges` 의 첫 커밋」으로
**파생**한 판이 있었다. 병합 뒤 그 범위에는 **main 자신의 커밋**이 들어오므로 그 파생이 남의 커밋을
집어 「원천에 들어 있다」로 읽혔다(측정 스크립트의 결함이고 위반이 아니다). 위 표의 ⓪ 은 이 레인의
커밋을 **이름으로** 넣어 다시 쟀다.

**①b 가 목록의 구멍 하나를 잡았다(수정 r1).** `tools/prod-guards-check.sh` 는 **계약 in_scope 에
처음부터 있었는데 이 복원 목록에는 없었다** — 라운드 0 에서는 그 파일을 만지지 않아 ①b 가 조용했고,
r1 이 그 파일에 가드를 더하자 「목록 밖 변경 1」로 떴다. 목록에 들였다. 같은 라운드에 들인 둘째 경로는
`tools/prod-deploy.sh`(D-10)다.

**④⑤⑥ 가 compile·test·게이트 재실행을 갈음한다** — 갈음의 근거는 「HEAD 가 초록이었다」가 아니라
**트리 동일성**이다(`evidence-pack` rollback 절). 위 ④ 는 이 slice 의 in_scope 경로뿐 아니라 **전
저장소**에서 0 이므로, 복원된 트리는 원천(= main `ea6c0bfdf`)과 **바이트로 같은 트리**다. 그 트리에서
도는 compile·test·게이트는 그 커밋에서 돈 것과 같은 것이다. 하나라도 0 이 아니면 이 갈음은 성립하지
않고 ④⑤⑥ 을 실제로 돌려야 한다.

**실측 HEAD 와 판정 SHA 사이에 되돌림 대상이 움직였는가**는 verifier 가 이 식으로 본다 —
`git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 경로들>`. 그 출력에 남는 것은 **원천에 없는
신설 파일**(`reports/evidence/m16/16e/` 의 세 파일 — 원천에 그 디렉터리가 없다)뿐이다. 그 전칭식만
여기 적고, 열거와 원천 부재 확인은 verifier 가 한다. 그 밖의 경로가 한 줄이라도 나오면 이 실측은
미검증이다. 병합 축도 함께 본다 — `git rev-list --merges <실측 HEAD>..<판정 SHA>` 빈 출력
(main 병합은 실측 HEAD **앞**에 있다).

## 마이그레이션

**없다.** 이 slice 는 `adapters/src/main/resources/db/migration/` 을 만지지 않는다(위 ① 목록에 그
경로가 없고 ⑥ 의 파일 수 29 가 base 와 같다). 되돌림에 DB 쪽 걸음이 없다.

## 운영 쪽 되돌림 — 반입 뒤

코드 복원은 **이미 반입된 운영 스택을 되돌리지 않는다.** 되돌림은 `tools/prod-rollback.sh` 이고
그것은 결국 **옛 release 의 트리에서 도는 반입**이다(`exec prod-deploy.sh`). 그래서 순서가 있다 —
**선행 걸음을 명령보다 먼저 한다**(runbook §7 이 같은 순서로 적는다):

1. **ml-serving 을 `stop` 하고 `rm -f` 한다.** 옛 release 의 compose 는 그 서비스를 `profiles: ["ml"]`
   뒤에 두므로 `up -d` 가 **떠 있는 그 컨테이너를 내리지 않는다**(실측: profile 없는 정의로 올린 뒤
   profile 붙은 정의로 `up -d` → `ps` 에 그대로 `running`). 그러면 옛 `prod-health.sh` 가 기동 서비스
   집합을 `app,postgres,proxy,web` 과 **등식**으로 보므로 그 잔존 하나에 붉고, 되돌림이
   `_deploy_failed` 로 끝나 `current` 가 옮겨지지 않는다.
   **지금 판의 health 가 기록 축에 관대해진 것은 여기에 도움이 되지 않는다 — 되돌림은 옛 판의
   health 가 판정한다.** 처방의 실측: `stop`+`rm -f` 뒤 `ps` 에서 사라지고, 옛 정의의 `up -d` 는 다시
   띄우지 않는다. 프로젝트 이름은 래퍼(`BIDVECTOR_PROD_COMPOSE`)가 준다.
2. 그 뒤 `tools/prod-rollback.sh` dry-run → `--apply`.

**운영 env 파일은 건드리지 않는다** — 이 slice 는 그 파일에 키를 더하지 않는다(수정 r1 에서 걷었다).
키를 두었던 판에서는 「그 줄 삭제」가 **또 하나의 선행 걸음**이었고, 그것이 r1 이 키를 없앤 사유 중
하나다(D-1 ⓒ · 재현: 18키 템플릿의 트리에서 `prod-env-keys-check --env-file` 이 rc=1).

## 비활성화 (되돌리지 않고 끄는 법)

운영 env 의 `BIDVECTOR_APP_ML_SHADOW_ENABLED` 를 `false` 로 둔다 — `MlShadowWiring` 전체가 올라오지
않아 채널·gateway·표본 어댑터·기록 저장소·래퍼가 서지 않는다(16C D-16C-3). 걸음은 runbook §17 에
있고, 그 절은 `sed -i` 를 쓰지 말라고 적는다(새 파일로 갈아 끼우며 소유자가 바뀌면 래퍼가 그 파일을
읽지 못한다). ml-serving 만 내리는 것도 **되돌림이 아니다** — 평가 run 은 `--no-deps` 라 그대로 서고
`prod-health.sh` 만 붉다.

## 공유 파일

`config/quality/*` · `milestone-16.md` · `docs/discovery/capability-map.md` · `docs/runbook/*` ·
`tools/*` 는 다른 레인도 편집한다. 위 복원 원천이 착수 base 가 아니라 **병합된 main 커밋**인 사유가
그것이다 — #230 이 그 셋을 만졌고, base 에서 복원하면 남의 것까지 지운다(셋째 단언이 그 셋을 수로
가리킨다). 이 원천은 **그 병합 시점의 main** 이므로, 그 뒤 또 다른 레인이 같은 파일에 넣은 변경은
이 복원이 보지 못한다 — 다음 라운드에 main 을 또 들이면 **원천을 그 커밋으로 옮기고 셋째 단언을
다시 센다**. 이 slice 가 머지된 뒤의 되돌림은 이 절차가 아니라 **PR revert** 다.
