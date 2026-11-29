# M16 / 16C — 가격 경로 shadow 배선 (16D 의 처분 포함)

```yaml
milestone: M16
slice: 16c-price-path-shadow
base_sha: 79873c55293121c85e1503d3f00e2942cba43457   # main, PR #213 머지 커밋
head_sha: <리뷰 요청 시점에 기입>
in_scope:
  - workflow/src/main/kotlin/bidvector/workflow/evaluation/   # 가격 경로 단계의 추출 · shadow 조합
  - workflow/src/test/kotlin/bidvector/workflow/evaluation/
  - workflow/src/main/kotlin/bidvector/workflow/prediction/   # 기록 포트가 예측 값 타입 옆에 서야 하면
  - adapters/src/main/kotlin/bidvector/adapters/              # shadow 기록 저장소 · `WorkloadPort` 가 필요해지면 그 구현
  - adapters/src/main/resources/db/migration/                 # shadow 기록 표(신설 하나 — 아래 D-16C-4)
  - adapters/src/test/kotlin/bidvector/adapters/
  - app/src/main/kotlin/bidvector/app/wiring/                 # 평가 **커밋** 배선 · ML 설정 · 채널
  - app/src/main/kotlin/bidvector/app/                         # 설정 타입(`bidvector.ml.*`)이 설 자리
  - app/src/main/resources/                                    # 설정 키의 env 보간(있으면)
  - app/src/test/kotlin/bidvector/app/
  - config/quality/                                            # architecture-policy(`app.ml.allowed-types`) · gate-tests · 그 밖 게이트 등재
  - docs/discovery/capability-map.md                           # `OPEN-ML-ANALYSIS-WIRING` 행 갱신
  - docs/adr/                                                  # D-6A3-2 를 대체하는 결정의 기록이 ADR 꼴이어야 하면
  - milestone-16.md                                            # 16C·16D 문단
  - reports/evidence/m16/16c/
out_of_scope:
  - `contracts/**` — 바꾸지 않는다. 바꿔야 서면 멈추고 보고한다(계약 파일 절차는 다른 리뷰 경로다).
  - 사다리·알림·화면의 판정 — **한 바이트도 달라지지 않는다**(D-16C-1). HTTP 경로(dry-run · 투찰가 요청)의 배선도 그대로다.
  - 임베딩·유사도·우선순위 합성 — shadow 는 그것을 부르지 않는다(D-16C-2). `OpportunityAnalysis` 의 공개 거동 무변경.
  - 운영 compose · `prod.env.template` · 키 집합 등식 · `libgomp1` — 16E 의 것이다. 이 slice 의 기본값은 **꺼짐**이다.
  - 개찰 수집·승격(`workflow/**/collection/**` · `tools/**`) — 16A·16A1 레인이 편집 중이다. 만지지 않는다.
  - 조달청 실호출 · 운영 DB · /etc · 운영 컨테이너.
acceptance_commands:
  - ./gradlew check                       # CI `check` job
  - (CI) container job 전건 — 마이그레이션·이미지가 걸린다. 판정은 PR head 의 CI.
rollback: reports/evidence/m16/16c/rollback.md   # 마이그레이션은 표 신설 하나 — 되돌림 절차(표 버림)를 rollback.md 가 적는다
```

## 무엇을 닫는가

감시 조건을 지난 후보는 전부 `Review(MlUnavailable)` 다 — ML 배선이 자리지킴(`UnavailableMlAnalysis`)이기
때문이다(`milestone-16.md` 입력 1). 판정을 운영에 싣는 것은 채점(16F)이 값을 보인 뒤의 일이다. 이 slice 는
그 전에 **가격 경로가 운영 자료 위에서 실제로 무엇을 내는지를 기록만** 한다: 표본이 공급되는가 · 서빙이
답하는가 · 무엇을 예측했는가. 그 기록은 뒤에 그 공고가 개찰되면(16A 가 받는다) 예측과 실제를 맞대는 **앞방향
검증**의 재료다 — 백테스트와 독립인 둘째 증거다.

## 16D 의 처분 (설계 검토 — 세션 모델)

`milestone-16.md` 16D 의 추천 ⓑ(임베딩 없이 예측만)를 확정하되 **꼴을 바꾼다**. 원안은 「임베딩이 없을 때
유사도 단계를 건너 예측만」 — `OpportunityAnalysis` 의 순서 고정 사슬과 사다리 입력의 뜻을 고쳐야 한다(계약
변경). 그럴 필요가 없다: shadow 는 **판정에 들어가지 않으므로** 그 사슬을 지날 이유가 없다. 가격 경로 단계
(표본 조회 → 예측 호출)만 **따로 불러** 기록한다. 그러면 `contracts/**` 도 사다리도 `OpportunityAnalysis` 의
공개 거동도 그대로다. 임베딩 모델 실물(ⓐ)은 범위 밖 그대로다.

## 결정

- **D-16C-1 판정은 바이트로 같다.** 평가 커밋 배선의 `MlAnalysisPort` 는 **감싸는 꼴**이다: 안쪽은 지금의
  `UnavailableMlAnalysis`, 바깥이 shadow 를 한 번 부르고 **안쪽의 결과를 그대로** 낸다. shadow 의 어떤 결말
  (성공·미가용·예외·시간 초과)도 반환값·알림 요청·후보 결과에 닿지 않는다. 증인: shadow 켬/끔 두 run 의 후보
  결과 목록이 같다(값 등식 test) + shadow 가 던져도 같다.
- **D-16C-2 shadow 가 부르는 것 = 가격 경로뿐.** 기초금액이 있는 후보에 대해 경쟁 표본 조회 → 예측 호출.
  `OpportunityAnalysis` 안의 그 단계를 **한 자리로 뽑아** 둘이 함께 쓴다(사본을 만들지 않는다 — 요청 조립이
  갈리면 shadow 가 재는 것이 출하 경로가 아니게 된다). 뽑기는 거동 무변경이고 기존 test 전건이 증인이다.
  용량·작업량·우선순위 합성은 부르지 않는다 → `WorkloadPort` production 구현은 **필요 없다**(입력 5 의 그
  항목은 이 꼴에서 사라진다. 필요해지면 보고).
- **D-16C-3 기본 꺼짐 · 꺼져 있으면 지금과 같은 조립.** `bidvector.ml.shadow.*`(켜기 · 서빙 주소 · 그 밖
  채널에 필요한 것). 꺼져 있으면 감싸는 빈도 채널도 서지 않는다(의존 게이트의 허용 집합은 「꺼짐 = 지금의
  집합」을 그대로 잠그고 켜짐의 집합을 **따로** 등재한다 — 한 집합으로 넓히지 않는다). 켰는데 주소가 없으면
  기동 실패다. 평가 **커밋** run 에만 건다 — HTTP 경로에는 걸지 않는다.
- **D-16C-4 기록은 표 하나, append-only.** 후보 하나에 한 행: 어느 run · 어느 공고(키) · 언제 · 결말의 종류
  (예측됨 / 측정 불가 / 미가용과 그 사유 / 표본 공급 불가와 그 사유 / 기초금액 없음) · 예측됨이면 뒤에
  실제와 맞댈 **최소한의 값**(후보 투찰률들 · 적합도 · 불확실성 · 모델 release · 표본 수) · 소요. 칸의 전수는
  레인이 예측 값 타입을 읽고 제안한다(아래). **화면·API 로 내지 않는다**(D-ML-4 — 「낙찰 확률」을 쓰지
  않는다는 결정은 그대로다. 이 표를 읽는 것은 16B·16F 의 읽기 전용 질의뿐). 보존 기간은 기존 보존 정책의
  어느 축에 드는지 레인이 조사해 제안한다(PII 는 없다 — 공고 키와 수치뿐).
- **D-16C-5 shadow 는 run 을 늦추거나 죽이지 않는다.** 호출마다 기존 예측 예산(정책의 deadline)이 걸리고,
  서빙이 죽어 있으면 **회로가 열린 뒤 그 run 의 나머지는 부르지 않고** 미가용으로 적는다(기존 breaker 가
  있으면 그것, 없으면 run 단위 상한 — 레인이 조사). 기록 쓰기 실패도 판정을 막지 않는다 — 다만 **조용히
  사라지지 않게** run 의 끝 줄에 shadow 계수(시도 · 결말별 · 기록 실패)를 싣는다.
- **D-16C-6 D-6A3-2 를 대체한다.** 「`MlAnalysisPort` 는 `UnavailableMlAnalysis` 고정」은 「판정에 닿는
  안쪽은 `UnavailableMlAnalysis` 고정, 바깥은 shadow 일 수 있다」로 바뀐다. 의존 게이트가 잠그는 문장도
  그렇게 고친다(게이트 술어 변경 — 표적 재검증 대상).

## 위협 모델 경계

방어하는 것: shadow 가 **판정·알림에 새는 것**(값이 사다리에 닿음 · 예외가 run 을 죽임 · 지연이 아침 사슬을
밀어냄) · 꺼진 줄 알았는데 켜진 조립 · shadow 기록이 화면으로 나가는 것. 방어하지 않는 것: 서빙의 예측이
옳은가(그것을 재는 것이 이 마일스톤이다) · 같은 트리의 배선을 임의로 고치는 저자.

## 설계 검토 — 우회와 처분

- ⓐ 감싸는 타입이 shadow 결과를 반환값에 섞음 → 반환 자리의 타입이 안쪽 결과 **그대로**임을 test 가 값
  등식으로 잠그고, 감싸는 타입에 shadow 결과를 반환 쪽으로 옮길 함수가 없다(구조 — 기록 포트는 `Unit` 을 낸다).
- ⓑ 감싸는 타입의 생성자가 public 이라 밖에서 다른 안쪽(진짜 분석)을 꽂음 → **값 획득 축**: 안쪽을 인자로
  받지 않고 타입 안에서 고정하거나 주 생성자를 `internal` 로(4B-2 선례). 레인이 표로 보고한다.
- ⓒ shadow 가 suspend 취소를 삼킴 → 취소는 다시 던진다(판정 경로의 취소 전파 계약 유지). 그 밖의 예외만 접는다.
- ⓓ 켜짐의 허용 집합이 꺼짐에도 열림 → 게이트를 두 집합으로(D-16C-3).
- ⓔ 예측 요청 조립의 사본 → D-16C-2(한 자리).
- ⓕ shadow 가 표본 조회로 DB 부하를 더해 run 이 길어짐 → 소요를 기록하고(D-16C-4) run 끝 줄에 합을 싣는다.
  분석 예산(후보 수 상한)은 shadow 에도 같은 후보 집합으로 걸린다(예산 밖 후보는 부르지 않는다).

## 완료 기준

1. 꺼짐: 조립이 지금과 같다(빈 타입 집합 등식 · 기존 평가 test 전건 초록).
2. 켜짐: 가짜 서빙 앞에서 결말 다섯 갈래가 각각 한 행으로 기록되고, 후보 결과 목록은 꺼짐과 **값으로 같다**.
   shadow 가 던지는 판 · 기록이 실패하는 판 · 서빙이 죽은 판에서도 같다. RED 선행.
3. 실 서빙(로컬 컨테이너 — 이미지는 이미 빌드된다)과 예행 사본 DB(`m16-16a0-pg-subset` 의 **복제본** 또는
   test 컨테이너 — 그 사본 자체에는 쓰지 않는다) 앞에서 평가 커밋을 한 번 돌려 **「예측됨」 행이 하나 이상**
   선다. 서지 않으면 그 사유의 분포를 보고한다(업종 코드 공백으로 표본이 서지 않는 것이 예상되는 큰 축이다 —
   그 수 자체가 산출이다).
4. 마이그레이션: 운영 판(30) 위에 하나를 더한다 · 기존 표 무접촉 · 되돌림 절차 실측.

## 구현 레인이 정하고 근거를 적을 것 (구현 전에 재고 보고)

1. 가격 경로 단계를 뽑는 자리와 꼴 — `OpportunityAnalysis` 의 그 단계가 무엇에 의존하는가(정책 다섯 중 어느
   것 · 용량 점수가 예측 파생에 들어가는가 — 들어가면 shadow 는 그 파생을 건너뛰고 **예측 응답까지만** 적는다).
2. 기록 표의 칸 전수와 타입 · 색인 · 보존 축 · 마이그레이션 번호(다른 레인이 같은 번호를 쓰지 않는지 —
   16A·16A1 은 마이그레이션 금지로 돌고 있다).
3. 채널·gateway 의 기존 조립(test 에만 있는가) · breaker·deadline 의 정책값이 placeholder 인가
   (`OPEN-4D2-POLICY-VALUES` — shadow 가 쓸 수 있는 값인가).
4. 의존 게이트(`app.ml.allowed-types`)를 두 집합으로 만드는 법.
5. 값 획득 축 표(새 public 표면 전수 — 감싸는 타입 · 기록 포트 · 설정 타입 · 뽑힌 단계).
6. 완료 기준 3 을 돌릴 환경(서빙 컨테이너 기동법 · DB 복제법 · 메모리).

## 리뷰 경로

마이그레이션이 든다 → verifier ∥ code-reviewer 에 더해 **Codex 대체 sonnet 통합 리뷰**(운영자 2026-11-25).

## 알려진 제한

- 공사 공고는 업종 코드가 비어 표본이 서지 않을 것이다(`OPEN-6F9-ML-CATEGORY-CODE-SPACE`) — shadow 의
  「예측됨」은 당분간 용역에 치우친다.
- 운영에서 켜려면 서빙이 떠 있어야 한다 — 16E.

## 하네스 레인 변경

(없음.)

## 계약 갱신 ① (2026-11-29, 착수 조사 `_workspace/m16-16c/01_survey.md` 뒤)

- **D-16C-3 의 「두 집합」은 그 꼴로 서지 않는다** — 의존 게이트는 바이트코드 참조를 보는 정적 규칙이라
  런타임 설정으로 가를 수 없다. 대신 같은 정책 파일의 기존 처방 둘을 쓴다: ⓘ **쌍 축**(shadow 배선 클래스
  하나에서 신설 타입으로 가는 참조만 열고 그 밖 app 전체는 지금의 집합 그대로) ⓙ **포트 구현 가능성 규칙**
  (app 이 `MlAnalysisPort` 로 받을 수 있는 구현의 집합을 잠근다). ⓙ 는 조사가 찾은 **기존 구멍**(다른
  adapters 패키지의 중개자가 실 gateway 를 만들어 돌려주면 게이트가 초록인 채 실 ML 이 배선된다)도 닫는다.
  게이트 술어 변경이다 — 음성 대조를 위반 포착 test 에 걸고 verifier 가 표적으로 재검증한다.
- **기록 행은 계정을 담고 중복을 허용한다.** 가격 경로는 계정과 무관해 계정 수만큼 같은 요청이 나간다.
  중복 제거 술어를 새로 만들지 않는다(읽는 쪽이 공고로 접는다). 호출 수 ≈ 분석에 닿은 후보 × 계정 수 —
  run 끝 줄의 계수로 본다.
- **run 끝 줄**: 기존 마침 줄은 그대로 두고 shadow 전용 한 줄을 뒤에 낸다(꺼짐이면 그 줄이 없다).
- **완료 기준 3 의 환경**: 출하 jar 를 일회 러너로 돌리고 DB 는 복원한 사본, 서빙은 기존 실 서버 하네스의
  컨테이너. `docker/compose.yaml` 은 만지지 않는다.
- **마이그레이션 V31 · 표 `ml_shadow_prediction`** — 칸은 조사의 제안 그대로(진단·제외 사유별 계수는 담지
  않는다). 주 키는 run · 계정 · 공고 키. append-only 트리거는 새 파일에서 건다. 보존 등록(1 년)과 스키마
  등식 test 들의 등재를 **같은 커밋**에서 한다.
- `milestone-16.md` 의 16C·16D 문단을 이 계약의 꼴로 고친다(작업량 포트 구현·run 마다 짓는 팩토리는 사라졌다).

## 계약 갱신 ② (2026-11-29)

- in_scope 추가: `app/src/test/kotlin/bidvector/archfixture/violating/app/` — 게이트 음성 대조 fixture 신설 하나
  (위반 포착 test 가 그 패키지 루트만 읽는다). 기존 fixture 무접촉.
- 갱신 ① 의 「기존 구멍」 서술을 고친다: 다른 adapters 패키지의 중개자 경로는 축별 의존 게이트가 이미 막는다.
  새 규칙이 닫는 것은 **app 이 workflow 의 실 분석 타입을 빈으로 꽂고 협력자를 포트로 주입받는 길**이다 —
  app 이 `adapters.ml` 의 이름을 하나도 적지 않아 기존 규칙이 보지 못한다. 음성 대조는 두 열(앞 규칙 0 건 ·
  새 규칙 비어 있지 않음)로 잰다.

## 계약 갱신 ③ (2026-11-29)

- **출하 jar 에 gRPC 전송 구현이 없다**(전송 구현 좌표가 adapters 의 test 의존에만 있다 — 지금까지 production
  이 채널을 연 적이 없어 닿지 않은 구멍). in_scope 추가: `app/build.gradle.kts`(런타임 의존 한 줄 + test 의존)
  · 버전 카탈로그가 요구하면 그 파일. app 이미지의 크기·취약점 게이트가 움직이는지 **실측하고**, 위생 상한을
  넘거나 취약점이 새로 서면 허용 목록에 넣지 말고 **멈추고 보고**한다.
- shadow 조립이 `adapters.ml` 안으로 들어가 감싸는 타입이 `internal` 이 됐다 — app 이 이름 붙일 수 있는
  `MlAnalysisPort` 구현은 늘지 않는다(포트 구현 가능성 규칙의 집합은 지금 그대로). 쌍 축에는 손잡이·조립
  함수·계수 타입 셋만 든다. 판정 경로 셋은 `@Primary` 자리지킴을 받는다.

## 계약 갱신 ④ (2026-11-29)

- **7C⑤ 의 「canonical 개찰 저장소를 만드는 production 자리는 하나」 등식을 둘로 넓힌다.** shadow 의 표본
  조회가 그 저장소를 **읽기 위해** 지어야 하고, 다른 패키지에서 짓는 길은 축별 의존 게이트가 전부 막는다
  (레인 실측 다섯 갈래). 그 게이트가 지키려던 성질은 「걷기 선택 규율 밖의 **쓰기** 0」이다 → 넓히는 대신
  그 성질을 직접 잰다: ⓐ 생성 자리 집합 == {승격 배선, shadow 배선}(등식 — 셋째가 생기면 붉다) ⓑ shadow
  경로의 패키지들(shadow 조립·표본 조회 어댑터)의 어느 클래스도 그 저장소의 쓰기 멤버를 **호출하지 않는다**
  (바이트코드 호출 단언 + 음성 대조). in_scope 추가: 그 게이트 test 파일
  (`app/src/test/kotlin/bidvector/app/wiring/OpeningPromotionWiringTest.kt`). 게이트 술어 변경이므로 커밋을
  가르고 verifier 가 표적으로 본다.
- 읽기 전용 포트를 따로 가르는 것(쓰기 멤버가 없는 타입으로 넘기기)은 `OPEN-16C-OPENING-READ-PORT` 로 등재한다.
- `@Primary` 는 걷었다 — shadow 가 포트 빈을 더하지 않으므로 필요 없다(갱신 ③ 의 그 문장을 대체한다).

