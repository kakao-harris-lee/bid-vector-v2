# M16 / 16E — 서빙 기동과 묶음 정리

```yaml
milestone: M16
slice: 16e-serving-startup
base_sha: fbce377417bb2d690c2cd6c4548ebf445c561507   # main, PR #231 머지 커밋
head_sha: 6ae15301530e98ea8ede29398446afce82e49716   # 마지막 산출물 커밋(병합 적응 · evidence 는 그 뒤)
merged_main: 9099ab64dc1d61c6701bd98493b7756f501cca8d   # PR #230 머지 커밋 — 수정 라운드에서 들였다(rollback 원천)
in_scope:
  - docker/compose.prod.yaml          # ml-serving 을 테스트 단계 기본 기동으로 · app 의 shadow 설정
  - docker/prod.env.template          # 새 키(있다면)
  - docker/ml-serving.Dockerfile      # libgomp1
  - tools/prod-env-keys-check.sh      # 키 집합 등식
  - tools/prod-env.sh                 # 키 열거를 거기서 든다면
  - tools/prod-health.sh              # ml-serving 준비 상태를 본다면
  - tools/prod-guards-check.sh
  - tools/image-*                     # 실 import 게이트(신설 또는 기존 이미지 게이트에 얹기)
  - .github/workflows/ci.yml          # container job 에 게이트 step 을 더할 때만
  - tools/one-command-check.sh
  - adapters/src/main/kotlin/bidvector/adapters/ml/   # ML 호출 정책 데이터의 표지(값 처분 — D-4)
  - adapters/src/test/kotlin/bidvector/adapters/ml/
  - docs/runbook/m7-7f-production.md
  - docs/discovery/capability-map.md  # OPEN 둘의 처분
  - config/quality/
  - milestone-16.md
  - reports/evidence/m16/16e/
  # ── 착수 실측이 들인 셋(D-7) ──────────────────────────────────────────────
  - tools/prod-proxy-sites-check.sh   # 「ml-serving 은 기본 미기동」 단언이 여기 있다 — 뒤집어야 한다
  - tools/prod-release.sh             # `--profile ml build` 가 죽은 플래그가 된다
out_of_scope:
  - shadow 한 벌의 코드(16C 가 머지했다) · `contracts/**` · 사다리 · 알림·화면 판정 — 무변경.
  - ML 판정을 알림·화면에 싣는 것 · GBM 학습 경로의 운영화 · 임베딩 모델 실물.
  - 마이그레이션 0 · 운영 DB · 운영 env 파일의 실제 값(읽지도 출력하지도 않는다) · /etc · systemd · release 반입.
acceptance_commands:
  - ./gradlew check
  - ./tools/prod-guards-check.sh
  - CI `container` job 의 명령 그대로(이미지 빌드 · 스캔 · 스모크 · 새 게이트)
  - CI `ml-engine` job 의 명령 그대로(ml-engine 을 만지면)
  - tools/one-command-check.sh
rollback: reports/evidence/m16/16e/rollback.md
```

## 무엇을 닫는가

`milestone-16.md` 「16E」와 완료 조건 2(「shadow 가 켜진 평가 run 에서 `Analyzed` 가 한 건 이상 기록된다」)의
**배포 쪽 절반**이다. 16C 가 shadow 한 벌을 꺼진 채 넣었다. 지금 운영 compose 에서는 ml-serving 이 뜨지 않고
app 의 shadow 설정이 꺼져 있다.

## 결정

- **D-1 테스트 단계 기본값은 「켜짐」이다(운영자 위임 — 테스트 단계의 값).** 운영 compose 의 기본 기동에
  ml-serving 을 넣고 app 은 shadow 를 켠 채 그 주소를 본다. 끄는 길은 env 키 하나로 남긴다(runbook 에 적는다).
  **켜져 있어도 shadow 다** — 알림 요청과 화면 판정은 ML 없는 경로의 것 그대로이고, 그것을 재는 16C 의 test 를
  건드리지 않는다.
- **D-2 ml-serving 이 죽어 있어도 평가는 선다.** app 이 ml-serving 의 준비를 **기다리다 못 뜨는** 꼴을 만들지
  않는다(`depends_on` 의 조건을 그에 맞춰 고른다 — shadow 는 기록 축이라 서빙 부재가 평가 run 을 실패시키면
  안 된다). 서빙을 내린 채 평가 경로가 도는지를 container 스모크나 기존 test 로 잰다. 16C 가 그 거동을
  이미 잠갔으면 그 증인을 가리키고 새로 짓지 않는다.
- **D-3 `libgomp1` + 실 import 게이트.** `lightgbm` import 가 이미지에서 `OSError` 다(학습 경로의 지연 import —
  서빙·readiness 는 정상). runtime stage 에 `libgomp1` 을 깔고, **빌드된 이미지 안에서 `import lightgbm` 이
  서는지**를 container job 이 잰다(패키지 설치 여부가 아니라 import — 게이트는 문자열이 아니라 실행에 건다).
  자기 변이 하나: 그 패키지를 뺀 이미지에서 게이트가 exit 1 + 사유. 이미지 크기 상한(400MB)과 CVE 스캔이
  그대로 초록이어야 한다. `except lgb.basic.LightGBMError` 가 `OSError` 를 못 받는 것은 **고치지 않고 등재**한다
  (import 가 서면 그 가지는 닿지 않는다 — 과잉 방어 금지).
- **D-4 ML 호출 정책 placeholder 값은 「테스트 단계 값」으로 선언한다 — 값은 바꾸지 않는다.**
  `OPEN-4D2-POLICY-VALUES` · `OPEN-M2-DEADLINE-VALUES` 의 처분: 실측 근거는 shadow 기록이 쌓여야 나온다.
  지금 값을 그대로 두고 ⓐ 정책 데이터의 표지가 「placeholder」가 아니라 「테스트 단계 값 · 근거는 shadow 실측
  뒤」임을 말하게 하고 ⓑ 그 값이 wire(요청 deadline)에 실림을 재는 test 가 있는지 확인해 없으면 하나 둔다
  ⓒ capability-map 의 두 OPEN 을 「운영 단계 전환 때 shadow 지연 분포로 정한다」로 갱신한다(닫지 않는다 —
  milestone 의 「테스트 단계의 값」 절에 한 줄). 값 자체를 고쳐야 서는 것이 나오면 멈추고 보고한다.
- **D-5 키 집합 등식.** 새 env 키는 `prod.env.template` ↔ `tools/prod-env-keys-check.sh` 등식에 함께 실린다.
  비밀값이 아닌 것(켜기 여부·주소)은 compose 의 기본값으로 두고 **키를 늘리지 않는 쪽**을 먼저 본다 — 키가
  늘면 운영자의 prod.env 편집이 반입의 선행 걸음이 된다. 늘려야 하면 그 걸음을 runbook 에 적는다.
- **D-7 in_scope 가 셋 움직였다(착수 실측 ⑤(b)·④).** profile 을 걷는 결정(D-1)은 계약이 열거하지 않은
  두 파일을 **반드시** 함께 민다 — ⓐ `tools/prod-proxy-sites-check.sh` 는 「기본 기동 서비스 집합 ==
  `app,postgres,proxy,web`」와 「ml-serving 이 ml profile 뒤에 있다」를 단언한다(둘 다 뒤집었다. 그 파일의
  해석도 하나로 줄였다 — `--profile ml` 둘째 해석이 이제 같은 값이다) ⓑ `tools/prod-release.sh` 의
  `--profile ml build` 두 자리는 아무것도 켜지 않게 되고, 하나는 운영자에게 **계획으로 찍히는 줄**이라
  실재하지 않는 프로필을 말한다. 그리고 ⓒ 계약이 적은 `adapters/src/main/resources/` 에는 ML 호출 정책
  데이터가 **없다** — 그것은 Kotlin 코드다(`adapters/src/main/kotlin/bidvector/adapters/ml/`). 경로를
  고쳤다.
- **D-8 운영 env 키는 하나다 — 켜기 여부만.** D-1(「끄는 길은 env 키 하나」)과 D-5(「키를 늘리지 않는
  쪽을 먼저」)를 함께 만족시키는 꼴은 **하나뿐**이다: `BIDVECTOR_APP_ML_SHADOW_ENABLED` 만 키로 두고
  주소는 운영 compose 의 리터럴(`ml-serving:50051`)로 둔다. 주소를 키로 뽑으면 운영 env 한 줄이 app 을
  **이 compose 가 정의하지 않은 주소**로 보낼 수 있고 그 사고는 조용하다(16C `MlShadowWiring` KDoc —
  「지어낸 주소는 후보마다 타임아웃을 치르고 설정 실수인지 서빙 장애인지 구별되지 않는다」). 그 리터럴이
  `compose.prod.yaml` 머리말의 「값은 여기 하나도 없다」에 대한 **유일한 예외**이고, 머리말이 그 사실과
  사유를 적는다(숨기지 않는다).
- **D-9 `depends_on` 을 두지 않는다 — 새로 짓지도 않는다.** D-2 가 요구하는 「서빙이 죽어도 평가는
  선다」는 **구조상 이미 참**이다: 평가 커밋 일회 run 은 `run --rm --no-deps` 라 의존을 띄우지도
  기다리지도 않는다(`tools/prod-evaluation-commit.sh` 실측). 거동 쪽 증인도 16C 가 가졌다
  (`ShadowCommitRunCarriageTest` — 손잡이를 준 run 과 안 준 run 의 후보 결과가 값으로 같다 · 기록
  실패가 계수에만 남는다). 그래서 계약의 「그 거동을 이미 잠갔으면 그 증인을 가리키고 새로 짓지
  않는다」를 따른다. **반대 방향의 사고**를 피하는 것이 `depends_on` 부재의 적극적 사유다 — 의존을
  걸면 기록 축의 장애가 app 기동을 묶어 운영 화면의 장애가 된다. 반면 `tools/prod-health.sh` 의
  기동 서비스 집합 등식에는 ml-serving 을 **넣는다**(기본 기동 서비스가 떠 있지 않은 것은 운영자가
  알아야 한다 — 그 붉음은 보고이고 평가의 정지가 아니다, runbook §16).
- **D-6 PR #230 과 겹친다.** `tools/prod-env.sh` 를 #230 이 정리 중이다 — `../bid-vector-v2-pr230` 을 읽기
  전용으로 보고 그 뒤의 꼴에 맞추고, #230 머지 뒤 main 을 병합해 마지막 전건을 돈다.

## 착수 실측 (구현 전에 재고 `_workspace/m16-16e/01_survey.md` 에 적는다)

1. 16C 가 남긴 shadow 설정 키(`bidvector.ml.shadow.*`)와 compose·template 의 현재 꼴 — 무엇이 이미 있고
   무엇이 비었는가.
2. compose 에서 ml-serving 의 현재 `profiles`·healthcheck·네트워크, app 과의 관계.
3. `libgomp1` 추가 뒤 이미지 크기와 스캔 결과(로컬 빌드로).
4. 정책 데이터 파일의 현재 표지와 그 값을 재는 test 의 유무.

## 알려진 제한

1. **고정 env 키 목록의 증인이 CI 밖이다.** `BIDVECTOR_PROD_SERVICE_ENV_KEYS` 는 래퍼 여섯의 전제인데
   `prod-guards-check.sh` 의 fixture 가 **같은 배열에서** 만들어져, 배열과 compose 가 어긋나도 그 검사는
   초록이다(변이로 실측: 통과 1338 · 어긋남 0). 이 slice 는 그 등식을 해석된 운영 compose 에 직접 재서
   `commands.md` 에 넣었고, 운영 쪽 증인은 **첫 반입의 preflight** 다. 저장소에 자기 검사 하네스를 더하지
   않았다.
2. **`tools/prod-health.sh` 의 기동 서비스 집합 등식은 도는 운영 스택이 있어야 재어진다.** 이 레인은
   운영 컨테이너에 손대지 않으므로 그 축의 증인도 첫 반입의 사후 확인이다.
3. **`ML_ENGINE_CODE_VERSION` 이 운영에서도 `6c-local` 이다**(`compose.yaml` 의 리터럴). 오늘 그 값이
   닿는 자리는 응답의 `ModelRelease.code_version` 하나이고 ⓐ release 대조는 `release_id`·
   `artifact_checksum` 만 본다 ⓑ `ml_shadow_prediction` 의 열 전수에 그 칸이 **없다**. 거동·기록 영향이
   0 이므로 값을 고치지 않았다 — 고치면 운영 ml-serving 의 기동 전제를 바꾸는 변경이고 범위 밖이다.
   runbook §16 끝 문단과 `tools/prod-env.sh` 의 그 키 주석이 이것을 든다.
4. **shadow 를 켜면 상시 app 컨텍스트에도 `MlShadowWiring` 이 올라온다**(같은 서비스 env 를 받는다).
   그 조립이 내는 손잡이를 쓰는 자리는 평가 커밋 조립뿐이라 상시 app 쪽에는 **쓰이지 않는 gRPC 채널
   하나**가 선다. gRPC 채널은 지연 연결이라 호출이 없으면 연결도 없다.
5. **ml-serving 의 메모리는 아직 재지 않았다** — 기본 기동이 된 첫 반입 뒤 `docker stats` 로 재서
   runbook §10 의 그 칸을 채운다(지금은 「아직 재지 않았다」로 적혀 있다).
6. **`libgomp1` 이 들어오며 이미지가 1,511,625 B 커졌다**(346,911,370 → 348,422,995). 상한 400,000,000 의
   87% 다 — 여유가 51.6 MB 로 줄었다(그 상한의 얇음은 M6 부터 등재된 제한이다).
7. **`except lgb.basic.LightGBMError` 가 `OSError` 를 받지 못하는 것은 고치지 않았다**(계약 D-3 의 지시).
   import 가 서면 그 가지에 닿지 않는다 — 과잉 방어를 더하지 않는다.
8. **S-27d 의 `sudo install -d` 한 줄은 돌리지 않았다**(이 레인에 sudo 가 없다). 그 자리가 이미 그
   step 이 만들려는 소유자·group·mode 임을 실측하고 둘째 줄만 돌렸다 — 자세한 사유는 `commands.md`.

## rollback

`reports/evidence/m16/16e/rollback.md`.

## 하네스 레인 변경

**게이트 하나를 신설했다** — `tools/image-hygiene-check.sh` 의 `python-serving` 갈래에
`required.imports`(정책 키, `config/quality/image-hygiene-policy.properties`, `policy.version` 3→4).
빌드된 이미지 안에서 **실제 `import`** 를 돌리는 축이고 금지 import 축의 거울이다. 변이 둘로 재뒀다
(패키지를 뺀 이미지 → exit 1 + 사유 · 목록을 비움 → exit 2 정책 오류).

**게이트 하나의 술어를 뒤집고 자리를 옮겼다** — `tools/prod-proxy-sites-check.sh`. 「ml-serving 이 ml
profile 뒤에 있다」 → 「운영 compose 에 선언된 profile 이 0 이다」. 첫 판은 `.services[…].profiles` 를
봤고 **공허했다**(profile 을 되살리면 그 서비스가 해석 결과에서 사라진다 — 변이로 실측). 지금은
`config --profiles` 를 본다. 같은 파일에서 `--profile ml` 둘째 해석(`cfg_all`)을 걷었다.

**새 test 클래스 하나를 등재했다** — `bidvector.adapters.ml.MlCallPolicyDeadlineWireTest` 를
`config/quality/gate-tests.properties` 에 **만드는 커밋에서** 함께 넣었다(`MlGateRegistrationTest` 가
그 등재를 소스 스캔과 대조한다).

**main `9099ab64d`(PR #230)을 들였고 그것이 새 test 의 자리를 바꿨다**(팀장 지시) — 그 PR 이 뽑은
`InProcessGrpcServer`·`BidPredictionServicers.kt` 를 쓰도록 고쳤다. 수치와 사유는 `commands.md`
「main 병합」 절(중복 래칫 `adapters 165/160` → `160/160`).

**runbook 경로 줄 래칫을 갱신했다** — `config/quality/runbook-prod-path-lines.txt` 에 여섯 줄. 그 과정에서
이 래칫의 **수집 사각 하나**를 실측했다: 인용(`>`) 접두가 붙은 코드 블록 줄은 모이지 않는다. 그래서
§3 의 새 블록을 인용 밖으로 옮기고 그 사실을 runbook 본문에 적었다(래칫이 보지 못하는 자리에 운영
경로를 적지 않는다).
