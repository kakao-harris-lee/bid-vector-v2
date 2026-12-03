# M16 / 16E — 서빙 기동과 묶음 정리

```yaml
milestone: M16
slice: 16e-serving-startup
base_sha: fbce377417bb2d690c2cd6c4548ebf445c561507   # main, PR #231 머지 커밋
head_sha: 79f9f2a5571853497eb6d146ceaefb80a51e133e   # 마지막 산출물 커밋(#233 병합 · evidence 는 그 뒤)
merged_main: 9099ab64dc1d61c6701bd98493b7756f501cca8d, 9f154069d5338d1af4c175a90323a6d725cbb491, ea6c0bfdfa0ebe0c8e12b4777a94b6cc6969f8ac   # PR #230 · #228(17B) · #233(16A2) — 셋 다 수정 라운드에서 들였다(rollback 원천은 **마지막 것**)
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
  # ── 수정 r1 이 들인 하나(D-10) ────────────────────────────────────────────
  - tools/prod-deploy.sh              # 반입이 기다리는 집합을 가른다(cr M-2 · sr F-1)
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
  ml-serving 을 넣고 app 은 shadow 를 켠 채 그 주소를 본다. **켜져 있어도 shadow 다** — 알림 요청과 화면
  판정은 ML 없는 경로의 것 그대로이고, 그것을 재는 16C 의 test 를 건드리지 않는다.
  **끄는 길은 env 키가 아니라 PR 이다(수정 r1 에서 바꿨다 — 팀장 결정).** 켜기를 운영 env 키로 두었던 판을
  걷은 사유 셋: ⓐ 배선 조건이 `havingValue = "true"` 하나라 **오타 한 자가 조용한 꺼짐**이다(주소를 리터럴로
  둔 D-8 의 논거가 켜기에도 선다) ⓑ 키가 늘면 운영자의 운영 env 편집이 **반입의 선행 걸음**이 된다 ⓒ 그 키는
  **그것을 모르는 이전 release 로의 되돌림을 preflight 에서 막는다**(재현: 18키 템플릿의 트리에서
  `prod-env-keys-check --env-file` 이 `rc=1 · env 파일 에만: …`). **긴급 스위치가 필요 없는 사유는 하나다** —
  판정·알림·화면에 들어가지 않으므로(16C D-16C-1) 급히 꺼야 하는 **판정** 거동이 없다. 서빙이 죽어 있어도
  평가 run 은 `--no-deps` 로 선다.
  **둘째 근거로 적었던 「기록을 당장 멈추는 것은 서비스를 내리는 쪽이다」는 거짓이라 걷었다**(r2 R-1 ·
  코드로 확인): `runShadow` 는 `probe` 가 **값으로 돌아온 결말 전부**에 `writeRecord` 를 부르고(결말별
  분기가 없다 · `PredictionUnavailable` 도 그 축이다), `PricePathStage.evaluate` 는 **표본 조회를 먼저**
  한다. 그래서 `stop ml-serving` 이 멈추는 것은 **예측 호출뿐**이고 후보마다 표본 조회 한 번과 행 쓰기
  한 건은 그대로 남는다(둘 다 평가 run 과 **같은 DataSource**). 그 몫까지 멈추는 길은 PR + 새 release
  이고, 그 시나리오(평가 run 의 비용·DB 부하)와 처방을 runbook §17 이 적는다. 그 run 하나만 끄는
  코드 처방 후보는 `OPEN-16E-SHADOW-KILL-SWITCH` 로 등재했다(이 slice 범위 밖 — 새 기능이다).
  그 리터럴이 `true` 인지는 해석된 compose 에서 가드가 단언한다.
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
- **D-8 운영 env 키는 **0 개**다 — 켜기도 주소도 리터럴이다(수정 r1 에서 하나에서 0 으로 줄였다).**
  주소를 키로 뽑으면 운영 env 한 줄이 app 을 **이 compose 가 정의하지 않은 주소**로 보낼 수 있고 그
  사고는 조용하다(16C `MlShadowWiring` KDoc — 「지어낸 주소는 후보마다 타임아웃을 치르고 설정 실수인지
  서빙 장애인지 구별되지 않는다」). **켜기도 같은 축**이다 — `havingValue = "true"` 라 오타 한 자가
  조용한 꺼짐이고, 그 키는 이전 release 로의 되돌림까지 막는다(D-1 ⓒ). 그래서 운영 env 파일은 이
  slice 로 **한 줄도 늘지 않는다**(키 **18** 유지 = base 와 같다). 그 두 리터럴이
  `compose.prod.yaml` 머리말의 「값은 여기 하나도 없다」에 대한 **유일한 예외**이고, 머리말이 그 사실과
  사유를 적는다(숨기지 않는다). 값 축은 가드가 든다 — 해석된 compose 에서 「켜기 리터럴이 `true` 인가」를
  단언하고(변이: `false` → S-27b FAIL) 키 집합 등식도 **같은 자리에서** 잰다(D-10).
  **주소의 운반 증인도 그 자리다**(수정 r1c · verifier M-2): 그 리터럴이 서빙에 닿는지 재는 자리가
  없어 포트를 바꾼 변이에서 CI 축이 전부 초록이었다. 이제 S-27b 가 해석된 설정에서 ① host 가 이
  compose 의 서비스다 ② 포트가 그 서비스의 `ML_ENGINE_BIND` 포트다 ③ 두 서비스가 같은 망이다 를
  단언한다 — 기대값을 손으로 적지 않고 **해석 결과에서 짓기** 때문에 주소 쪽이든 bind 쪽이든 어느
  포트를 바꿔도 깨진다(변이 둘로 양방향 실측).
- **D-9 `depends_on` 을 두지 않는다 — 새로 짓지도 않는다.** D-2 가 요구하는 「서빙이 죽어도 평가는
  선다」는 **구조상 이미 참**이다: 평가 커밋 일회 run 은 `run --rm --no-deps` 라 의존을 띄우지도
  기다리지도 않는다(`tools/prod-evaluation-commit.sh` 실측). 거동 쪽 증인도 16C 가 가졌다
  — 다만 **증인의 이름을 수정 r1 에서 고쳤다**(verifier L-3). `ShadowCommitRunCarriageTest` 는 그 축을
  지지 않는다: 그 test 의 seed 공고에 기초금액이 없어 **예측 호출이 일어나지 않는다**(주소
  `127.0.0.1:1` 이 한 번도 dial 되지 않는다 — 그 test 의 KDoc 이 「서빙도 네트워크도 필요 없고」로
  적는다). 그 test 가 지는 것은 「손잡이를 준 run 과 안 준 run 의 후보 결과가 값으로 같다」다.
  **서빙 부재** 거동의 실제 덮개는 조합이다 — gateway 의 transport 실패 → `Unavailable` 매핑(`BreakerTest`
  ·`DeadlineCancellationRetryTest` 계열)과 `ShadowRecordingMlAnalysisTest` 의 `PredictionUnavailable`·
  던짐 결말에서 **반환이 같다**는 단언·계수. 그래서 계약의 「그 거동을 이미 잠갔으면 그 증인을 가리키고 새로 짓지
  않는다」를 따른다. **반대 방향의 사고**를 피하는 것이 `depends_on` 부재의 적극적 사유다 — 의존을
  걸면 기록 축의 장애가 app 기동을 묶어 운영 화면의 장애가 된다.
- **D-10 그 사고가 `depends_on` 이 아니라 반입 수용 자리로 들어와 있었다 — 집합을 가른다(수정 r1 ·
  cr M-2 · sr F-1).** `tools/prod-deploy.sh` 의 `up -d --wait` 가 서비스 목록 없이 불려 **기본 기동
  전부**를 기다렸고 그 결과를 `_deploy_failed`(exit 1)로 읽었다. 기록 축 하나가 300초 안에 수렴하지
  못하면 `current`·`pending` 이 옮겨지지 않아 **주기 러너 전부가 선다**(「끝나지 않은 반입이 있다」 —
  전제 실패 3): 사용자 화면은 새 release 로 정상인데 수집·평가·relay·훑기가 멈춘다. D-9 가 막으려던
  바로 그 사고다.
  그래서 ⓐ **막는 집합**은 사용자 경로 넷(`app postgres proxy web` — 이 PR 전의 집합 그대로)이고
  기다리며 막는다 ⓑ **보고 집합**은 기록 축(`ml-serving`)이고 `up -d` 로 띄우되 기다리지 않으며 실패도
  경고다 ⓒ `tools/prod-health.sh` 도 같은 갈림을 지난다 — 기록 축은 「보고:」 줄이고 **종료 코드를
  붉히지 않는다**(앞 판은 그것을 등식에 넣어 붉혔다). 판단은 `tools/prod-env.sh` 의 술어
  `_prod_health_verdict` **하나**가 들어 반입·헬스가 두 글자로 갈리지 않고, 두 집합의 정본도 그 파일의
  배열 둘이다. 「알 수 없는 서비스가 떠 있다」는 **막는 축**으로 둔다(기록 축의 장애가 아니라 구성
  사고다). 두 집합의 **합집합 == 해석된 기동 서비스 집합**을 S-27b 가 단언해, 둘 어디에도 없는 서비스가
  조용히 생기지 않는다.
- **D-6 PR #230 과 겹친다.** `tools/prod-env.sh` 를 #230 이 정리 중이다 — `../bid-vector-v2-pr230` 을 읽기
  전용으로 보고 그 뒤의 꼴에 맞추고, #230 머지 뒤 main 을 병합해 마지막 전건을 돈다.

## 착수 실측 (구현 전에 재고 `_workspace/m16-16e/01_survey.md` 에 적는다)

1. 16C 가 남긴 shadow 설정 키(`bidvector.ml.shadow.*`)와 compose·template 의 현재 꼴 — 무엇이 이미 있고
   무엇이 비었는가.
2. compose 에서 ml-serving 의 현재 `profiles`·healthcheck·네트워크, app 과의 관계.
3. `libgomp1` 추가 뒤 이미지 크기와 스캔 결과(로컬 빌드로).
4. 정책 데이터 파일의 현재 표지와 그 값을 재는 test 의 유무.

## 알려진 제한

1. ~~**고정 env 키 목록의 증인이 CI 밖이다.**~~ **수정 r1 에서 닫았다.** 그 등식과 값 꼴 술어 둘을
   **S-27b**(`tools/prod-proxy-sites-check.sh` — 해석된 운영 compose 를 이미 손에 들고 있다)로 들였다.
   변이 둘로 양쪽을 쟀다: 고정 목록에서 키를 빼면 FAIL · 켜기 리터럴을 `false` 로 바꾸면 FAIL.
   `prod-guards-check.sh` 의 fixture 가 같은 배열에서 만들어져 그 검사만으로는 초록인 것은 그대로다
   (실측 — 그 사실이 이 자리를 S-27b 로 옮긴 사유다).
2. **`tools/prod-health.sh` 의 판정은 도는 운영 스택이 있어야 **끝까지** 재어진다.** 서비스 집합·건강
   축은 `_prod_health_verdict` 로 뽑아 fixture 전수로 쟀지만(막는 넷 각각 · 기록 축 두 갈래 · 집합 밖
   서비스), 그 뒤의 curl 축(셸 200·401·404·HSTS)은 도는 스택의 일이다. 반입 수용 축(「기록 축만 붉을 때
   `current`·`pending` 이 옮겨지는가」)의 **apply 경로**도 그렇다 — 가드는 그 경로를 **계획 줄의 argv**
   로 재고(변이: 목록을 걷으면 FAIL 둘) 실제 `up` 호출은 첫 반입이 증인이다.
3. **`ML_ENGINE_CODE_VERSION` 이 운영에서도 `6c-local` 이다**(`compose.yaml` 의 리터럴). 오늘 그 값이
   닿는 자리는 응답의 `ModelRelease.code_version` 하나이고 ⓐ release 대조는 `release_id`·
   `artifact_checksum` 만 본다 ⓑ `ml_shadow_prediction` 의 열 전수에 그 칸이 **없다**. 거동·기록 영향이
   0 이므로 값을 고치지 않았다 — 고치면 운영 ml-serving 의 기동 전제를 바꾸는 변경이고 범위 밖이다.
   runbook §17 끝 문단과 `tools/prod-env.sh` 의 그 키 주석이 이것을 든다.
4. **shadow 를 켜면 상시 app 컨텍스트에도 `MlShadowWiring` 이 올라온다**(같은 서비스 env 를 받는다).
   그 조립이 내는 손잡이를 쓰는 자리는 평가 커밋 조립뿐이라 상시 app 쪽에는 **쓰이지 않는 gRPC 채널
   하나**가 선다. gRPC 채널은 지연 연결이라 호출이 없으면 연결도 없다.
5. **ml-serving 의 메모리는 아직 재지 않았다** — 기본 기동이 된 첫 반입 뒤 `docker stats` 로 재서
   runbook §10 의 그 칸을 채운다(지금은 「아직 재지 않았다」로 적혀 있다).
6. **`libgomp1` 이 들어오며 이미지가 커졌다** — 상한의 87% 대이고 여유가 50MB 대로 줄었다(그 상한의
   얇음은 M6 부터 등재된 제한이다). **수치는 여기 적지 않는다** — 게이트 출력이 정본이다(수정 r1 에서
   정책 파일의 낡은 손적기 수치도 함께 걷었다). 덧붙여: **CI 러너와 이 장비가 같은 이미지의 크기를
   다르게 낸다**(verifier 참고 — 이미지 저장소의 차이이고 이 slice 이전부터다). 그래서 400MB 상한이
   두 자리에서 다른 양을 잰다 — 이 slice 가 바꾸지 않은 축이다.
7. **`except lgb.basic.LightGBMError` 가 `OSError` 를 받지 못하는 것은 고치지 않았다**(계약 D-3 의 지시).
   import 가 서면 그 가지에 닿지 않는다 — 과잉 방어를 더하지 않는다.
8. **S-27d 의 `sudo install -d` 한 줄은 돌리지 않았다**(이 레인에 sudo 가 없다). 그 자리가 이미 그
   step 이 만들려는 소유자·group·mode 임을 실측하고 둘째 줄만 돌렸다 — 자세한 사유는 `commands.md`.

### 수정 r1 이 **넘긴** 것(팀장 결정 5 — 등재만)

9. **서비스별 env 키 등식이 `.environment` 만 본다**(sr F-5). compose 가 값을 넣는 **다른 상위 키**로
   같은 값을 넣으면 그 등식 밖이다. 오늘 세 compose 파일에 그 꼴은 **0 건**이고(리뷰 실측) 이 slice 가
   그 질문을 처음 살아 있게 만들었을 뿐이다. 처방은 「상위 키 집합 자체를 등식으로」이고 그것은 이
   slice 밖의 넓은 변경이다.
10. **새 servicer 의 관측 필드가 평범한 `var` 다**(cr L-5). 같은 파일의 형제는 원자 타입이다. 서버·채널
    양쪽이 `directExecutor()` 라 같은 스레드로 돌아 깨질 확률은 낮다 — `@Volatile` 한 줄이 처방이다.
11. ~~새 test 의 KDoc 이 잡는 변이를 조금 넓게 주장한다~~(cr L-6 · vr L-2) — **수정 r1c 에서 닫았다.**
    「같은 수를 리터럴로 박는 변이」가 통과하던 것을 **출하값과 다른 상한의 정책으로 같은 단언을 하나
    더** 두어 잡는다(변이 ⑦: 그 둘째 단언만 붉다).
12. **`ML_ENGINE_CODE_VERSION`**(위 3) — 같은 성질로 넘긴다. 운영 단계 전환 때 함께 정한다.

### 수정 r2 가 **넘긴** 것(팀장 결정 — 등재만)

13. **shadow 를 그 run 하나만 끄는 길이 없다**(r2 R-1 (b)) — `OPEN-16E-SHADOW-KILL-SWITCH` 로
    capability-map 에 등재했다. 처방 후보는 평가 래퍼가 Spring 인자로 덮는 한 줄이고, 그것은 **새
    기능**이라 이 slice 범위 밖이다. 지금의 처방은 PR + 새 release 이고 runbook §17 이 그 사실과
    남는 몫(표본 조회·행 쓰기)을 적는다.
14. **`_prod_health_verdict` 가 `ps` JSON 판독 실패를 단언 실패(1)로 접는다**(r2 R-4). 그 자리의
    규약은 「판정 불가(2)」다(그 위의 `compose ps` 실패는 실제로 `_die … 2`). 술어가 2 를 낼 수
    없으므로 처방은 호출자 쪽에서 가르는 것이다 — **붉는 방향**이라 넘긴다.
15. **`prod-health.sh` 의 판정 자리에 CI 증인이 없다**(vr r2 L-r2-1). 그 파일이 source 뒤 두 배열을
    덮어쓰면 운영 health 가 app 장애를 보고로 강등하는데 S-27b·S-27d 둘 다 초록이다(verifier 실측).
    가드는 `prod-env.sh` 의 배열·술어만 재고 그 스크립트의 apply 경로는 재지 않는다 — 제한 2 와 같은
    축이다. 처방 후보는 그 스크립트를 가짜 `ps` 로 컨테이너 절까지 돌리는 음성 한 줄.
16. **운반 등식이 bind 의 host 부분과 `network_mode` 를 보지 않는다**(vr r2 L-r2-2).
    `ML_ENGINE_BIND=127.0.0.1:50051` 이나 `network_mode: none` 은 S-27b 초록인데 운영에서는 조용한
    전량 미가용이다(verifier 실측). 처방은 두 줄(bind host ∈ {`0.0.0.0`,`::`} · `network_mode` 부재).
17. **임베딩 정책 `source` 문자열이 wire 에 실리는데 그것을 잠그는 test 가 없다**(vr r2 L-r2-3 ·
    기존 부채). 이 slice 가 한 번 바꿨고 CI 가 초록이었다 — r1 에서 base 와 **바이트로 같게**
    되돌렸지만 그 축의 잠금은 여전히 없다.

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

**운영 runbook 의 절 번호를 하나 옮겼다** — 이 slice 의 shadow 절은 `## 16.` 으로 만들었으나 #233
(M16/16A2)이 먼저 머지되며 같은 번호를 썼다. **번호는 main 쪽이 지키고 내 절이 `## 17.` 로 갔다**
(같은 라운드의 병합에서). 내 절을 가리키는 참조 여덟 자리를 함께 옮겼고, 16A2 의 `§16.x` 참조는
건드리지 않았다. 다음 레인이 그 문서에 절을 더하면 **`## 18.`** 이다.

**main `9099ab64d`(PR #230)을 들였고 그것이 새 test 의 자리를 바꿨다**(팀장 지시) — 그 PR 이 뽑은
`InProcessGrpcServer`·`BidPredictionServicers.kt` 를 쓰도록 고쳤다. 수치와 사유는 `commands.md`
「main 병합」 절(중복 래칫 `adapters 165/160` → `160/160`).

**수정 r1 이 가드를 26 개 늘렸다**(`prod-guards-check.sh` 통과 1338 → 1364). 새 절은 「막는 집합과
보고하는 집합」이다 — `_prod_health_verdict` 전수(기록 축 두 갈래는 막지 않고 보고 · 사용자 경로 **넷을
각각** · 집합 밖 서비스는 막는다) · 두 배열의 성분 단언 · 반입 **계획 줄의 argv** 등식. 그 argv 자리에
닿도록 **이 검사 전용** compose fixture 를 만들었다(공유 `cfg.json` 은 넓히지 않았다 — 다른 절의 판정이
그 확장에 기대지 않게). 공유 fixture 에는 값 꼴 술어가 있는 키 하나(`BIDVECTOR_ML_SHADOW_ENABLED`)를
그 꼴로 채우는 case 를 더했다 — 안 더하면 **모든 fixture 가 그 술어에서 붉어** 다른 축의 판정이 그
아래 가려진다(실제로 그랬다).

**수정 r1 이 게이트 **셋**을 S-27b 로 들였다** — ⓐ 설정 통로 등식(키 집합 + 값 꼴 술어 둘) ⓑ 「막는
집합 ∪ 보고 집합 == 기동 서비스 집합」 ⓒ **shadow 주소의 운반 등식**(host 가 서비스다 · 포트가 그
서비스의 bind 포트다 · 같은 망이다 — r1c, verifier M-2). ⓐ 가 알려진 제한 1 을 닫는다.

**runbook 경로 줄 래칫을 갱신했다** — `config/quality/runbook-prod-path-lines.txt`. 처음 라운드에 여섯
줄을 들였다가 수정 r1 에서 그 블록들을 걷어 **한 줄**만 남았다. 그 과정에서 이 래칫의 **수집 사각
하나**를 실측했다: 인용(`>`) 접두가 붙은 코드 블록 줄은 모이지 않는다 — 래칫이 보지 못하는 자리에
운영 경로를 적지 않는다는 것이 그 실측의 귀결이다(그래서 그때 블록을 인용 밖으로 옮겼고, 수정 r1 은
그 블록 자체를 걷었다).
