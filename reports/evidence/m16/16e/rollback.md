# M16 / 16E — 되돌림

복원 원천: `fbce377417bb2d690c2cd6c4548ebf445c561507` (main, PR #231 머지 커밋 = **착수 base**)
실측 HEAD: `48361c311a3c5fe8732fc2275cd5019aa2558e90` ← **마지막 산출물 커밋**(게이트 술어를 바꾼
커밋 · evidence 커밋은 그 뒤에 온다)

**원천이 착수 base 다** — 이 레인은 수정 라운드 안에서 main 을 들이지 않았다(`git rev-list --merges
<base>..<실측 HEAD>` 빈 출력). 그래서 「복원 원천을 바꾸면 재는 셋째 단언」은 이 slice 에 없다.

**원천을 `origin/main` 으로 쓰지 않는다** — 그 이름은 움직인다. 고정 SHA 하나이고, 그 SHA 에 이
slice 의 산출물이 **없다**(⓪ 으로 실측 — 첫 산출물 커밋 `3bc0147ea` 가 그 SHA 의 조상이 아니다).
머지 뒤에 되돌릴 일이 생기면 이 절차가 아니라 **PR revert** 다.

## 코드

```
git restore --source=fbce377417bb2d690c2cd6c4548ebf445c561507 --staged --worktree -- \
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
  reports/evidence/m16/16e/
```

경로는 **개별 인자**다(묶은 glob 금지). range revert 가 아닌 이유: 이 slice 의 커밋 집합은 range 가
아니라 in_scope 경로의 변경이고, 같은 range 에 다른 레인의 커밋이 섞일 수 있다.

`tools/` 의 넷은 **파일 단위**다 — 그 디렉터리에는 다른 레인이 함께 쓰는 스크립트가 많다. 반대로
`config/quality/` 와 두 `adapters/.../ml/` 는 디렉터리로 둔다(복원 목록 등식 ①b 가 그 선택을 잰다).

**되돌림 목록은 기계가 낸다** — 라운드마다 다시 산출한다:

```
git diff --name-status fbce377417bb2d690c2cd6c4548ebf445c561507..<HEAD> -- <위 경로들>
```

## 실측 (버릴 clone, 실측 HEAD)

| 축 | 결과 |
|---|---|
| ⓪ 원천 전제 | 첫 산출물 커밋(`3bc0147ea`) 미포함 OK(`git merge-base --is-ancestor` 가 거짓) |
| ① 되돌림 대상 계수 | 전체 22 · A 3 · M 18 · D 1 · R 0 |
| ①b 목록 등식 | `comm -23 <전체 변경> <이 목록 한정>` **빈 출력** — 복원 목록 밖 변경 0 |
| ② `git restore` 종료 코드 | 0 |
| ③ 신설 파일 잔존 | 복원 뒤 미추적 **0 건** — `restore` 가 `--staged --worktree` 로 그 경로를 원천과 같게 만들어 추가 파일까지 지운다(`git clean` 이 지울 것이 남지 않는다) |
| ④ 트리 동일성 | 원천과 다른 경로 **0** · **전 저장소 기준으로도 0** |
| ⑤ 내 표지 0 | `BIDVECTOR_ML_SHADOW_ENABLED` 2→0 · `BIDVECTOR_ML_SHADOW_ADDRESS` 2→0 · `required.imports` 4→0 · `preOperationalMlCallPolicy` 3→0 · `MlCallPolicyDeadlineWireTest` 4→0 · `ml-serving.ML_ENGINE_BIND` 1→0 · `config --profiles` 1→0 · 파일 `MlCallPolicyPreOperational.kt` present→absent |
| ⑤b 예외 하나 | `libgomp1` 은 4→**1** 이고 그 1 은 **base 자신의 파일**이다(`milestone-16.md` 의 16E 계획 줄 — `git grep -l -F libgomp1 <base> -- <위 경로들>` 로 확인). 표지로 고른 것이 내 것만 가리키지 않았다 — 판정은 ④ 가 든다 |
| ⑥ 남의·base 표지 보존 | `placeholderMlCallPolicy` 3 파일(돌아왔다) · `profiles: ["ml"]` 2 파일 · `forbidden.packages` 2 · `award-method-prefilter` 2 · `ml_shadow_prediction` 4 · `MlShadowHandle` 4 · V 마이그레이션 파일 수 **29**(16C 의 V31 포함, 그대로) |
| ⑥b 계수형 — 「내 것만 사라진다」 | gate-tests 등재 줄 586→**585**(내 test 클래스 한 줄) · `prod.env.template` 키 19→**18**(내 키 한 줄) |

**④⑤⑥ 가 compile·test·게이트 재실행을 갈음한다** — 갈음의 근거는 「HEAD 가 초록이었다」가 아니라
**트리 동일성**이다(`evidence-pack` rollback 절). 위 ④ 는 이 slice 의 in_scope 경로뿐 아니라 **전
저장소**에서 0 이므로, 복원된 트리는 원천(= main `fbce37741`)과 **바이트로 같은 트리**다. 그 트리에서
도는 compile·test·게이트는 그 커밋에서 돈 것과 같은 것이다. 하나라도 0 이 아니면 이 갈음은 성립하지
않고 ④⑤⑥ 을 실제로 돌려야 한다.

**실측 HEAD 와 판정 SHA 사이에 되돌림 대상이 움직였는가**는 verifier 가 이 식으로 본다 —
`git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 경로들>`. 그 출력에 남는 것은 **원천에 없는
신설 파일**(`reports/evidence/m16/16e/` 의 세 파일 — base 에 그 디렉터리가 없다)뿐이다. 그 전칭식만
여기 적고, 열거와 원천 부재 확인은 verifier 가 한다. 그 밖의 경로가 한 줄이라도 나오면 이 실측은
미검증이다. 병합 축도 함께 본다 — `git rev-list --merges <실측 HEAD>..<판정 SHA>` 빈 출력.

## 마이그레이션

**없다.** 이 slice 는 `adapters/src/main/resources/db/migration/` 을 만지지 않는다(위 ① 목록에 그
경로가 없고 ⑥ 의 파일 수 29 가 base 와 같다). 되돌림에 DB 쪽 걸음이 없다.

## 운영 쪽 되돌림 — 반입 뒤

코드 복원은 **이미 반입된 운영 스택을 되돌리지 않는다.** 반입된 뒤에 되돌릴 때의 걸음 둘:

1. **되돌림은 `tools/prod-rollback.sh`** 다(runbook §7) — 이전 release 의 이미지·배선으로 돌아간다.
   그 트리에는 ml-serving 이 다시 `profiles: ["ml"]` 뒤에 있으므로 `up -d` 가 그 컨테이너를 **띄우지
   않는다**. 남아 있는 ml-serving 컨테이너는 그 run 이 치우지 않으므로 **운영자가 내린다**:
   `docker compose … stop ml-serving && docker compose … rm -f ml-serving`(프로젝트 이름은 운영
   덧쓰기의 `name:`).
2. **운영 env 파일의 키는 남는다.** 이전 release 의 compose 는 그 키를 참조하지 않으므로 남아 있어도
   거동 0 이지만, 그 release 의 `prod-env-keys-check --env-file` 은 **템플릿보다 넓다**고 거절한다
   (키 집합 등식). 되돌린 release 로 그 검사를 돌릴 일이 있으면 그 줄을 지운다.

## 비활성화 (되돌리지 않고 끄는 법)

운영 env 의 `BIDVECTOR_APP_ML_SHADOW_ENABLED` 를 `false` 로 둔다 — `MlShadowWiring` 전체가 올라오지
않아 채널·gateway·표본 어댑터·기록 저장소·래퍼가 서지 않는다(16C D-16C-3). 걸음은 runbook §16 에
있고, 그 절은 `sed -i` 를 쓰지 말라고 적는다(새 파일로 갈아 끼우며 소유자가 바뀌면 래퍼가 그 파일을
읽지 못한다). ml-serving 만 내리는 것도 **되돌림이 아니다** — 평가 run 은 `--no-deps` 라 그대로 서고
`prod-health.sh` 만 붉다.

## 공유 파일

`config/quality/*` · `milestone-16.md` · `docs/discovery/capability-map.md` · `docs/runbook/*` 는 다른
레인도 편집한다. 위 복원은 **고정 base SHA** 기준이므로 그 SHA 뒤에 다른 레인이 같은 파일에 넣은
변경도 함께 되돌린다 — 이 slice 가 머지되기 **전에** 되돌리는 경우에만 그것이 맞다(머지 뒤에는
PR revert). 머지 뒤 되돌림의 원천은 **병합된 main 커밋 SHA**(고정 — 움직이는 `origin/main` 금지)다.
