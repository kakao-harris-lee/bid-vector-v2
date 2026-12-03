# M16 / 16E — 서빙 기동과 묶음 정리

```yaml
milestone: M16
slice: 16e-serving-startup
base_sha: fbce377417bb2d690c2cd6c4548ebf445c561507   # main, PR #231 머지 커밋
head_sha: <리뷰 요청 시점에 기입>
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
  - adapters/src/main/resources/      # ML 호출 정책 데이터의 표지·version(값 처분 — D-4)
  - adapters/src/test/kotlin/bidvector/adapters/ml/
  - docs/runbook/m7-7f-production.md
  - docs/discovery/capability-map.md  # OPEN 둘의 처분
  - config/quality/
  - milestone-16.md
  - reports/evidence/m16/16e/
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
- **D-6 PR #230 과 겹친다.** `tools/prod-env.sh` 를 #230 이 정리 중이다 — `../bid-vector-v2-pr230` 을 읽기
  전용으로 보고 그 뒤의 꼴에 맞추고, #230 머지 뒤 main 을 병합해 마지막 전건을 돈다.

## 착수 실측 (구현 전에 재고 `_workspace/m16-16e/01_survey.md` 에 적는다)

1. 16C 가 남긴 shadow 설정 키(`bidvector.ml.shadow.*`)와 compose·template 의 현재 꼴 — 무엇이 이미 있고
   무엇이 비었는가.
2. compose 에서 ml-serving 의 현재 `profiles`·healthcheck·네트워크, app 과의 관계.
3. `libgomp1` 추가 뒤 이미지 크기와 스캔 결과(로컬 빌드로).
4. 정책 데이터 파일의 현재 표지와 그 값을 재는 test 의 유무.

## 알려진 제한 · rollback

구현 뒤 `rollback.md` 와 함께 채운다.

## 하네스 레인 변경

없음(착수 시점).
