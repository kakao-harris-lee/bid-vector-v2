# M17 / 17M 후속 — 공개 신선도 표면을 운영 조립에서 켠다

```yaml
milestone: M17
slice: 17m-public-on
base_sha: b2e635b0e40f0f73d4ba5d11633a81e0bc397089   # main, PR #245 머지 커밋
head_sha: b319c55cc72f42ed364606484e3b9991cdd7d456   # 수정 라운드 1 의 마지막 산출물 커밋 = rollback.md 의 「실측 HEAD」 (뒤는 evidence 뿐)
in_scope:
  - docker/compose.prod.yaml               # 켜기 리터럴 한 줄과 그 위 주석 블록
  - tools/prod-env.sh                      # 그 리터럴의 단언 — 옮긴다(지우지 않는다)
  - tools/prod-guards-check.sh             # 그 단언의 경우(가짜 compose 값 · 양방향)
  - docs/runbook/m7-7f-production.md       # 「꺼짐」을 전제로 적힌 문장들 · 끄는 법
  - config/quality/                        # runbook 줄 등재본이 그 편집으로 움직일 때만
  - milestone-17.md                        # 종결 절의 「꺼진 채」 문장 · 운영자 걸음 6 행
  - openapi/bidvector-operator-api.yaml    # 계약 갱신 ① — 「운영 리터럴은 꺼짐 · 운영에서 401」 단락
  - web/src/api/generated/operator-api.ts  # 계약 갱신 ① — 위 파일의 생성물(재생성 · 바이트 등식 게이트)
  - docker/compose.local-tls.yaml          # 계약 갱신 ① — **주석만**(값은 그대로다)
  - tools/prod-env-keys-check.sh           # 계약 갱신 ① — 리터럴 ↔ 단언 등식을 여기서 닫기로 할 때만
  - reports/evidence/m17/17m-public-on/
out_of_scope:
  - app/ · workflow/ · adapters/ (앱의 기본값은 꺼짐 그대로다 — 여는 것은 운영 조립이다)
  - deploy/nginx/ (상한 조각은 17M 이 지었고 운영 host 에는 이미 적용됐다 — 아래 「선행 사실」)
  - .github/workflows/pulse.yml 과 그 활성 상태(다시 켜는 것은 반입 뒤 운영자 걸음이다)
  - docker/compose.local-tls.yaml 의 **값**(로컬 조립은 이미 켜져 있다)
  - 저장소 변수 · 운영 env 파일 · 운영 host
acceptance_commands:   # job `container` 는 CI 가 정본이다(이미지 빌드 포함). 이 slice 의 입력이 닿는 걸음을 미리 잰다
  - ./tools/prod-env-keys-check.sh
  - ./tools/prod-guards-check.sh           # 전경으로(HUP 가드 단언이 있다)
  - bash -n tools/prod-env.sh
  - bash -n tools/prod-guards-check.sh
  - ./tools/one-command-check.sh           # job `check`(빌드 래퍼로) — runbook 문면 게이트 · evidence 누출 게이트가 여기 있다
  - python3 tools/duplication-ratchet.py   # job `check` — 셸 축
rollback: reports/evidence/m17/17m-public-on/rollback.md
review_lane: verifier ∥ code-reviewer(sonnet)
```

## 무엇을 닫는가

17M 은 공개 신선도 투영을 **꺼진 채** 출하했다. 여는 걸음은 순서가 있고(runbook 의 host 밖 맥박 수신 절)
그 순서를 배포 단위가 강제한다: host nginx 의 요청 상한이 **먼저** 서고, 그 뒤에 운영 compose 의 리터럴을
켜는 PR 과 새 release 가 온다. 이 slice 가 그 PR 이다.

## 선행 사실 — 상한은 이미 서 있다 (2026-12-07, 운영자 걸음)

운영자가 조각을 새 판으로 바꾸고 reload 했다. 팀장이 host 안에서 그 경로를 연달아 불러 **상한이 실제로
끊는 것**을 봤고(앞의 요청들은 인증 거절, 그 뒤는 상한 응답), 같은 횟수로 부른 다른 API 경로는 상한
응답이 없었다. 이 확인이 없으면 이 PR 은 반입되지 않는다 — 명령과 결과 한 줄은 레인이 `commands.md` 에
팀장 측정으로 옮긴다(재측정하지 않는다 — 레인은 운영 host 에 닿지 않는다).

## 결정

- **D-1 — 바꾸는 값은 하나이고 단언은 옮긴다.** 운영 compose 의 켜기 리터럴을 참으로 바꾸고,
  `tools/prod-env.sh` 가 해석된 compose 에서 그 값을 보는 단언을 같은 값으로 옮긴다. 지우지 않는다 —
  지우면 그 값을 다시 아무도 보지 않는다. 그 단언의 사유 문면도 새 계약(「켜짐이 계약이다 · 끄는 길은 PR」)
  에 맞춘다.
- **D-2 — 값이 닿는 길을 잰다(값 slice 의 첫 축).** 리터럴 → 해석된 compose 의 app 환경 → 앱 설정 →
  열린 경로 집합. 앞의 두 고리는 그 단언과 가드의 경우가 든다 — **양방향으로**: 참일 때 통과하고, 거짓·
  빈 값·없는 키일 때 각각 그 사유로 선다(변이는 값을 바꿔치우는 것이고, 경우가 하나라도 초록으로 남으면
  그 단언은 장식이다). 뒤의 두 고리는 17M 의 test 가 이미 든다 — 레인은 그 test 가 **운영 조립의 값**과
  같은 속성 이름을 읽는지만 확인하고, 다르면 고치지 않고 보고한다.
- **D-3 — 거동 변화를 적는다(둘째 축).** 운영 조립에서 인증 없이 200 을 내는 경로가 **하나** 생긴다.
  그 밖의 무인증 표면은 그대로다. 그 경로는 질의 인자 0 · 도메인 쓰기 0 이고 요청마다 감사 행 하나를
  남긴다(17M 의 계약 그대로). 이 사실이 runbook 과 `milestone-17.md` 의 「꺼진 채」 문장들을 거짓으로
  만들므로 같은 PR 에서 고친다 — 문서가 조립보다 한 release 늦지 않게 한다.
- **D-4 — 끄는 길은 env 가 아니라 이 PR 의 되돌림과 새 release 다.** 운영자가 host 에서 끌 자리가 없다는
  사실과, 급히 닫아야 할 때 host 에서 할 수 있는 한 가지(상한 조각에서 그 경로를 막는 것은 `sudo` 가 드는
  nginx 편집이다)를 runbook 이 말하게 한다. 새 스위치를 짓지 않는다.
- **D-5 — 예약 감시는 이 PR 이 켜지 않는다.** 반입 뒤의 걸음(200 확인 · 저장소 변수 · 워크플로 재활성화 ·
  손 실행 · 리허설)은 운영자 것이고 runbook 의 순서 그대로다. 이 PR 이 머지돼도 반입 전까지 운영은 꺼진
  채다 — 그 사이의 문서는 「main 의 계약」을 말하고, 운영에 무엇이 떠 있는지는 반입 기록이 말한다.

## 값 획득 축

새로 내놓는 공개 표면이 **코드로는 없다**(경로·응답 꼴·열거는 17M 이 지었고 이 slice 는 건드리지
않는다). 바뀌는 것은 「운영 조립에서 그 경로가 열려 있다」 하나이고, 그것을 손에 넣은 주체(인터넷의
누구나)가 얻는 것은 갈래 이름과 판정 둘이다 — 17M 의 계약이 닫은 범위 그대로다. 상한 밖의 경로 변형이
만드는 감사 행은 17M 의 알려진 제한이고 이 slice 가 넓히지 않는다.

## 계약 갱신

① **리뷰 라운드 1 뒤(팀장).** code-reviewer 가 낸 차단 지적 둘을 받았다. 판정 전문은 PR 코멘트에 있다.

- **D-3 이 든 「꺼진 채」 문장은 세 자리였다.** 공개 API 계약 문서의 그 경로 설명이 「운영 compose 의 리터럴은
  꺼짐이고 운영에서 401」이라고 적는다 — 17M 이 상태를 말하려고 일부러 더한 자리이고, 그 생성물이 web
  번들에 실린다. 계약이 그 경로를 in_scope 에도 out_of_scope 에도 두지 않은 것은 사각이었다. 같은 PR 에서
  고치고 생성물을 다시 만든다. 로컬 조립 compose 의 주석 한 줄(「운영은 같은 자리를 꺼짐으로 둔다」)도 같다.
- **D-4 를 고친다 — 끄는 길은 그 줄을 지우는 것이 아니라 값을 거짓으로 바꾸는 것이다.** 운영 조립은 compose
  파일 셋을 순서대로 싣고 **가운데 파일(로컬 조립)이 같은 키를 참으로 둔다.** 그래서 운영의 「꺼짐」은 앱의
  기본값에서 온 적이 없다 — 운영 compose 의 명시적 거짓이 가운데 파일의 참을 덮고 있었다. 그 줄을 지우면
  참이 남고, 단언은 초록이다. compose 주석 · runbook · rollback 의 사유 문면을 이 사실로 고친다.
- **그 틈을 구조로 닫는다.** 「운영 compose 가 그 키를 **명시적으로** 들고, 그 리터럴이 단언이 요구하는 값과
  같다」를 CI 가 이미지 없이 도는 걸음에서 잰다 — 삭제(키 부재)와 한쪽만 바꾼 판이 둘 다 붉어야 한다.
  자리는 레인이 정한다(운영 env 키 등식 걸음이나 운영 가드 가운데).
- 「값이 앱까지 닿는가」(D-2 의 뒤 고리)는 **CI 가 이미 잰다** — 로컬 조립이 같은 키·같은 값으로 뜨고 그
  스모크가 그 경로의 200 을 끝에서 끝까지 본다. 두 조립의 차이는 그 키를 **어느 덧쓰기 파일이 쓰는가**
  하나다. evidence 의 알려진 제한을 그 사실로 좁힌다.

그 밖의 지적(새 host 가 조각을 까는 절의 포인터 · 급히 닫는 nginx 손 편집이 다음 렌더에 덮인다는 사실 ·
반입 뒤 401 의 진단 문장 · 가드 helper 의 조용한 실패 둘)은 계약을 바꾸지 않는다 — 같은 라운드에서 고친다.

## 하네스 레인 변경

없음.
