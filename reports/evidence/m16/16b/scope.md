# M16 / 16B — 표본 충족 계기판

```yaml
milestone: M16
slice: 16b-sample-gauge
base_sha: fbce377417bb2d690c2cd6c4548ebf445c561507   # main, PR #231 머지 커밋
head_sha: ce24a9882dc2880fd58023f72cc5b58c366fb41a   # 마지막 산출물 커밋 — vr r2 의 test 둘(evidence 커밋은 뒤에 온다)
in_scope:
  - app/src/main/kotlin/bidvector/app/          # 읽기 전용 러너(기존 러너 자리·배선 꼴을 따른다)
  - app/src/test/kotlin/bidvector/app/
  - app/build.gradle.kts                        # 계약 갱신 ② — snakeyaml 을 main 에 명시(정책 yaml 을 출하 경로에서 읽는다)
  - workflow/src/main/kotlin/bidvector/workflow/ # 계수 use case 가 필요하면
  - workflow/src/test/kotlin/bidvector/workflow/
  - adapters/src/main/kotlin/bidvector/adapters/ # 읽기 질의
  - adapters/src/test/kotlin/bidvector/adapters/
  - tools/prod-sample-gauge.sh                  # 운영 래퍼(신설 — 공유 술어는 tools/prod-env.sh 것을 쓴다)
  - tools/prod-env.sh                           # 계약 갱신 ③ — 중복 래칫이 가리킨 블록 넷을 여기로 뽑는다(신설 함수만)
  - tools/prod-guards-check.sh                  # 새 래퍼의 단언
  - tools/one-command-check.sh                  # 여정에 태울 때만
  - docs/runbook/m7-7f-production.md            # 계기판 절(손 실행 · unit·timer 문면 · 읽는 법)
  - config/quality/                             # gate-tests · architecture-policy · runbook 줄 등재
  - docs/discovery/capability-map.md
  - milestone-16.md
  - reports/evidence/m16/16b/
out_of_scope:
  - 쓰기 0 — 러너는 어떤 표에도 쓰지 않는다(읽기 전용 트랜잭션). 마이그레이션 0.
  - 수집·승격 러너, 표본 자격 규칙(`SampleEligibility`)·관문 문턱의 뜻 — 바꾸지 않는다. 읽어 쓴다.
  - `contracts/**` · ml-engine · web.
  - /etc · systemd 의 실제 설치 · 운영 DB 접속 · 조달청 실호출 — slice 안에서는 0.
acceptance_commands:
  # 알려진 빨강이 없어도 `--continue` 로 돈다 — 첫 빨강에서 멈추면 그 뒤 게이트는 **안 돌린 것**이고
  # 「그 밖은 통과」가 미측정이 된다(15B 선례). 판정은 종료 코드 + ` FAILED$` 계수 + test task 실제 실행.
  - ./gradlew --no-daemon check --continue
  - ./tools/prod-guards-check.sh
  - bash -n tools/prod-sample-gauge.sh tools/prod-guards-check.sh
  - tools/one-command-check.sh
rollback: reports/evidence/m16/16b/rollback.md
```

## 무엇을 닫는가

`milestone-16.md` 「16B」 — 「지금 표본이 관문까지 얼마나 남았는가」를 매일 같은 수로 낸다. 관문을 넘는 날을
사람이 세지 않게 한다. 16F(채점)는 이 수가 통과를 알릴 때 열린다.

## 계약 갱신

**① 창의 축은 「ISO 공고주」가 아니라 「개찰 주」다**(착수 실측 2026-12-03 · 운영자 결정 같은 날
「개찰 주로 확정」). 원안의 축으로는 D-2 ⓑ 가 나오지 않고, 그 축은 관문의 분모도 아니다.

- canonical `notice` 에 **공고일 칸이 없다** — `notice` 에 날짜·시각 칸을 더한 마이그레이션이 하나도
  없고(`ADD COLUMN … DATE|TIMESTAMP` 전수는 `opening_result` 셋 · `raw_observation` 하나), 코드가 그
  사실을 직접 적는다: 「낙찰방법·분류·수요기관·**공고일은 `notice` 표에 칸이 없어** 공고 목록 원문
  관측에서 읽는다」(`adapters/.../snapshot/SnapshotRawRow.kt`). 그 원문은 운영에서 **부분 덮임**이다.
- **관문의 창은 개찰 주다** — `ml-engine/.../backtest/windows.py` 머리말이 「성숙도 축 대신 **개찰
  주**로 자른다」고 적고, `_calendar_windows(opened_days, policy)` 가 가장 이른 개찰일에서
  `window.days` 폭으로 자른다. `min_window_rows` 는 그 창의 행 수에 걸린다. 공고일은 창을 자르는 데
  쓰이지 않고 `exclusions`(시행일 경계)에만 쓰인다.
- 귀결: ⓑ 는 `opening_result.actual_opening_at` 을 `OPENING_DATE_ZONE`(Asia/Seoul)으로 접은 날짜의
  **ISO 주**(`YYYY-Www`, 16A 래퍼와 같은 어휘)로 자르고, 출력 키가 그 축을 이름으로 말한다
  (`openingWeek…`). 공고주로 가려면 canonical 칸 신설이 필요하고 그것은 out_of_scope(「마이그레이션 0」)다.

**② `app/build.gradle.kts` 가 in_scope 에 든다.** 러너가 **출하 경로에서** 정책 yaml 을 읽으므로
snakeyaml 좌표를 main 에 명시한다(새 jar 가 아니다 — Boot BOM 관리 하에 이미 전이로 해석되던 것이고,
그 전까지 app 은 **test 에만** 선언하고 있었다).

**③ `tools/prod-env.sh` 가 in_scope 에 든다**(main 병합 뒤, 2026-12-03). #230 이 들여온 중복 래칫
(`tools/duplication-ratchet.py` — 이제 `tools/one-command-check.sh` 안에서 돈다)의 셸 축이 계기판
래퍼가 만든 짝 넷에서 붉었다. 정책 파일이 「**한도를 올리지 않는다**」를 그 자리에 적었으므로 올리지
않고 그 블록 넷을 `tools/prod-env.sh` 의 **신설 함수**로 뽑았다(기존 함수는 건드리지 않는다 ·
#230 의 `_prod_release_context` 와 같은 꼴). **다른 래퍼의 호출부는 옮기지 않는다** — 그것은 그 래퍼의
가드 단언을 다시 재는 slice 의 몫이고, 지금 옮기면 이 slice 가 남의 래퍼의 거동을 바꾼다.

같은 래칫의 Kotlin test CPD 축은 「자격을 만족하는 canonical 값」 빌더가 test 셋에 축어로 같다고
가리켰고, 그 빌더를 `adapters/src/test/.../persistence/` 공유 파일로 뽑아 **세 test 를 전부** 옮겼다
(한쪽만 옮기면 짝이 그 파일로 옮겨갈 뿐이다 — in_scope 안의 변경이다).

**④ 출력 칸이 하나 늘었다**(일괄 정리 2026-12-03). `openingWeekCandidates` — **관문 후보**인 창의 수다
(D-17). `openingWeeks` 와의 차가 「이력이 없어 빠진 창」의 수이고, `openingWeekQualifying`·
`gateRemaining`·`gateEstimatedPass` 는 모두 후보 기준이다. 칸 집합 등식 test · runbook §18.4 ·
ML-07 을 같은 커밋에서 고쳤다.

## 결정

- **D-1 질의 묶음이 아니라 러너다.** 표본 자격은 Kotlin 의 규칙(`SampleEligibility`)이다. 같은 규칙을 SQL 로
  다시 쓰면 정규화가 어긋나 행이 조용히 빠진다(16A 계열의 선례). 러너가 **그 규칙 자신**을 불러 센다. 층
  게이트가 어댑터에서 그 규칙을 이름으로 못 부르게 하면 술어를 받아 넘긴다.
- **D-2 내는 수는 닫힌 열거다.** ⓐ 승격된 개찰 행 수 ⓑ 창(ISO 공고주)별 크기 ⓒ 업종 코드 채움률(공사·용역
  갈라서 — `OPEN-6F9-ML-CATEGORY-CODE-SPACE` 의 영향을 수로 낸다) ⓓ 표본 자격 통과 수·통과율과 **탈락 사유별
  수** ⓔ 「승격은 됐으나 상세가 없는」 행 수(16A 실측: 승격 수 ≠ 상세가 찬 공고 수) ⓕ 관문 문턱과 **남은 수**,
  통과 여부. 관문 문턱은 M8 채점이 쓰는 그 값을 **같은 원천에서 읽는다**(사본 상수 금지 — 원천이 어디인지는
  착수 실측으로 찾고, 읽을 길이 없으면 멈추고 보고한다).
- **D-3 출력은 기계가 읽는 한 줄 + 사람이 읽는 표.** 마지막 줄은 `key=value` 한 줄(다른 러너의 결말 줄 꼴)이고
  17K(미실행 경보)가 뒤에 읽을 수 있게 키 집합을 test 가 등식으로 잠근다. 계정·공고 식별자·원문은 출력에
  싣지 않는다(수만).
- **D-4 종료 코드.** 0 = 쟀다(관문 미달 포함) · 관문 통과는 **코드가 아니라 출력 칸**으로 알린다(unit 이
  「통과」를 실패로 읽지 않게). 그 밖은 기존 러너의 번역 표를 따른다.
- **D-5 메모리는 표 크기에 묶이지 않는다.** 개찰 표는 매일 는다. 전건을 리스트로 올리지 않고 흘려 센다 —
  행 수를 늘린 test 하나로 잠근다(크기 N 과 2N 에서 최대 보유가 같음을 재는 꼴이면 충분하다).
- **D-6 래퍼는 사본을 만들지 않는다.** `tools/prod-env.sh` 의 공유 술어(잠금 · manifest · 둘째 env 없음 여부 ·
  종료 코드 번역)를 쓴다. PR #230 이 그 파일들을 정리 중이다 — `../bid-vector-v2-pr230` 을 **읽기 전용으로**
  보고 그 뒤의 꼴에 맞춰 쓰고, #230 이 머지되면 main 을 병합한 뒤 마지막 전건을 돈다.
- **D-7 unit·timer 는 문면까지.** runbook 에 unit·timer 문면(승격 05:30 뒤 — 06:10 KST)과 손 실행 단계를 적는다.
  설치는 운영자다.

### 구현이 정한 것 (D-8 ~ D-16, 2026-12-03)

- **D-8 문턱의 런타임 읽기 경로는 반입 트리 `:ro` 마운트 하나다.** app 이미지에 그 파일이 없다
  (`docker/app.Dockerfile` 은 bootJar layer 넷만 `COPY` 하고 `app/src/main/resources` 가 아예 없다).
  래퍼가 반입 트리의 그 파일을 걸고 경로만 넘기며, 반입 트리가 release 를 만든 커밋 그대로임은
  `_prod_git_sha_match` 가 단언한다 — 그래서 읽히는 바이트가 출하된 그 정책이다.
- **D-9 파일 이름도 짓지 않는다.** 래퍼가 엔진의 출하 판 상수
  (`SHIPPED_STRATEGY_BACKTEST_POLICY_VERSION`)를 읽어 경로를 **유도한다**. 판이 올라가는 날(v2 → v3)
  래퍼가 따라 움직이고, 못 읽으면 전제 실패다 — 사본이 낡을 자리를 만들지 않는다. 가드는 그 판을
  **다른 추출**로 따로 구해 argv 와 대조하고, 정책 파일 안의 `version:` 과도 대조한다(셋이 함께 움직여야 초록).
- **D-10 남은 수의 정의.** 가장 큰 **후보** 창 `minWindowCount` 개의 **부족분 합**이고, 창이 모자라면
  없는 창은 0 에서 시작한다. 넘친 창의 잉여는 다른 창을 메우지 않는다(관문이 창 단위라 그 이전이
  성립하지 않는다). `gateEstimatedPass ⟺ 남은 수 0 ⟺ 문턱을 넘은 후보 창 ≥ 최소 창 수` — 그 동치를
  test 가 잠근다.
- **D-17 후보 창은 이력이 선 창이다**(일괄 정리 2026-12-03 · vr F1 · cr M-1). 관문의 창 선택은 행 수
  하나가 아니라 **둘**이다 — `plan_backtest_windows` 가 창마다 `개찰일 < 창 시작 − embargo` 를 요구하고
  비면 `NO_HISTORY` 로 **그 창을 뺀다**. 그 규칙이 없던 앞 판은 관문을 **체계적으로 이르게** 통과로 냈다
  (가장 이른 창 둘이 데이터와 무관하게 빠지므로 적어도 두 주 이르다 — verifier 가 `plan_backtest_windows`
  로 재현했다: 483행 주 셋 → `selected=1`). 그래서 **문턱이 네 칸**이 됐다(`window.days` ·
  `window.embargo_days` 를 같은 파일에서 더 읽는다 · 없거나 꼴이 다르면 fail-closed). 창 후보는 「그 주
  시작 − embargo 보다 이른 자격 통과 개찰 행이 **하나라도** 있는 주」이고, 그 술어는 **가장 이른 개찰일
  하나**로 선다(행을 모아 두지 않는다 — D-5). **상수 2 를 박지 않는다**: 정책이 바뀌면 빠지는 창 수가
  따라 움직이고, test 가 embargo 0 에서 그 수가 달라지는 것으로 그 사실을 잰다.
- **D-18 창 폭이 ISO 주가 아니면 읽지 않는다.** 계기판의 창 축은 ISO 주이므로 정책의 `window.days` 가
  7 과 다르면 계기판이 관문과 **다른 축**으로 센다 — 그 수는 틀린 이야기를 하므로 문턱을 읽지 않고
  `WINDOW_DAYS_NOT_A_WEEK` 로 비-0 이다(fail-closed). 이 근사의 유효 조건을 **측정으로** 묶는 자리다.
- **D-19 통과율의 척도는 내보낼 때 고정한다**(cr L-2). `Rate` 는 생성에서 `stripTrailingZeros()` 를
  걸어 1/2 을 `0.5`, 전부 통과를 `1` 로 만든다 — 줄을 짓는 자리가 척도를 고정해야 17K 가 기대하는 자리
  수가 날마다 바뀌지 않는다. `UNNECESSARY` 반올림이라 척도가 어긋난 날 조용하지 않다.
- **D-11 계수 어댑터는 `adapters.evaluation` 이다.** 그 패키지가 이름 층·바이트코드 층 모두에서
  `bidvector.workflow.evaluation` 을 허용 뿌리로 갖는다(`source.scoped-allowed-roots.*`). `adapters.ml`
  에 두면 계기판 때문에 `app.ml.allowed-pairs`(D-6A3-2 우회 6 의 그 목록)를 넓혀야 하고, 그 목록의 뜻은
  「app 이 실 ML 배선을 쥐지 못한다」다 — 계기판은 ML 배선이 아니다.
- **D-12 종료 코드는 전용 열거 둘이다**(`SampleGaugeExitCode`: `COMPLETE`·`FAILED`). 형제 열거를
  빌리면 러너가 낼 수 없는 값 셋이 래퍼의 번역 표에 남고, 그 자리가 「경보가 거꾸로 우는」 통로다.
  가드의 집합 등식이 그 둘과 래퍼 `case` 를 묶는다.
- **D-13 fail-closed 의 사유는 넷이다** — 파일을 못 읽음 · 지도가 아님 · 키 없음 · 양의 정수 아님.
  처방이 다르기 때문에 한 값으로 접지 않는다(마운트 문제인가 정책 판이 바뀐 것인가). 키가 **있는데**
  값이 `null` 인 것은 「키 없음」이 아니라 값의 꼴 문제다 — `containsKey` 로 가른다.
- **D-14 통과율은 분모가 0 이면 `Unmeasurable` 이다.** 0 으로 적으면 「표본이 하나도 없다」와 「전부
  떨어졌다」가 같은 수가 된다. 표기 척도는 만분율(사람이 읽는 칸이고 관문 판정에 들어가지 않는다).
- **D-15 커서가 서는 조건 둘을 함께 둔다.** PostgreSQL 드라이버는 `autoCommit` 이 켜져 있으면
  `fetchSize` 를 무시하고 전 행을 클라이언트 버퍼로 당긴다 — 둘 중 하나만 두면 「흘려 센다」(D-5)가
  조용히 거짓이 되고 그 거짓은 행이 몇 만 줄 쌓인 날에만 보인다. 연결은 `isReadOnly` 로 열어 쓰기를
  **서버가** 거부하게 한다(「쓰기 0」을 호출 꼴로 세지 않는다).
- **D-16 정책 해소를 workflow 로 올렸다.** `judgeEligibility` 를 부르는 어댑터가 둘이 되면서 같은
  `when` 이 두 벌이 될 자리였다 — 해소 함수 둘을 정책 옆 한 자리에 두고 형제 어댑터
  (`JdbcCompetitionSampleSource`)도 그 자리를 쓰게 했다(중복 제거).

## 착수 실측 (구현 전에 재고 `_workspace/m16-16b/01_survey.md` 에 적는다)

1. 관문 문턱과 표본 자격의 원천 — 어느 타입·정책 파일인가, 러너에서 읽을 길.
2. 기존 읽기 전용 러너·래퍼 중 가장 가까운 선례와 그 배선(architecture-policy tier · EXPECTED_EXEMPT_COUNT ·
   gate-tests 등재 자리).
3. D-2 의 각 수가 어느 표·칸에서 나오는가. 나오지 않는 수가 있으면 그 수를 빼지 말고 보고한다.

## 알려진 제한

1. **남는 근사는 둘이다 — 정박과 자기 제외.** 백테스트는 7일 블록을 **가장 이른 개찰일에 정박**시키고
   (계기판은 ISO 주 경계로 자른다) 자기 제외(시행일 경계 · 하한율 밴드 밖 · 낙찰방법)를 **먼저** 걸고
   센다. 셋째 어긋남이던 이력 요구(`NO_HISTORY`)는 D-17 이 수로 닫았다. 그래서 통과 칸의 이름이
   여전히 `gateEstimatedPass` 이고, 16F 를 여는 것은 그 칸이 참이 된 뒤의 **실제 백테스트**다.
   runbook §18.4 가 같은 문장을 운영자에게 적는다.
   **정박의 방향과 크기는 한쪽이다**(vr r2 R2). 계기판의 후보 경계는 「가장 이른 개찰일 + embargo 보다
   늦은 첫 월요일」이고 관문의 경계는 「가장 이른 개찰일 + window + embargo」다 — 그래서 계기판의 후보
   구간이 **0~6 일 일찍** 시작하고(가장 이른 날이 월요일이면 0 이고 일요일이면 6 이다) 그 어긋남은
   **낙관 쪽으로만** 간다: 계기판이 「통과」라 할 때 관문이 아직 아닐 수 있고, 반대는 이 축에서 생기지
   않는다. 크기는 많아야 **창 하나**다(실측 맞대기에서 어긋난 입력 둘이 모두 그 꼴이고, 창 하나는
   출하 문턱으로 483 행이다). 술어를 `week.start ≥ 가장 이른 날 + window + embargo` 로 바꾸면 오차가
   비관 쪽 0~6 일로 옮겨 가는데, 그 교체는 「계기판이 관문보다 늦게 알린다」를 뜻하므로 **하지 않았다**
   — 이 갈래의 목적이 「열리는 날을 미리 알리는 것」이고, 그 날 16F 를 여는 걸음이 실제 백테스트다.
1b. **계기판은 정책 파일의 네 칸만 읽고 그 파일의 유효성은 판정하지 않는다**(cr L-7). 엔진 로더는
   미지 키를 거부하지만(`PolicyRejected`) 계기판은 그 검증을 하지 않는다 — 그 파일에 키가 하나 늘면
   관문은 돌지 못하는데 계기판은 문턱을 읽어 수를 낸다. 통과 칸이 참인 날 16F 를 열 때 그 실행의
   로더 결과를 함께 본다(runbook §18.4 에 같은 줄).
2. **공고주 축은 낼 수 없다**(계약 갱신 ①). 그 축이 필요해지면 canonical 칸 신설이고 마이그레이션이다.
3. **복원은 승격 행마다 N+1 조회다** — 소요가 행 수에 선형이다. 색인·성능은 이 slice 밖이고
   (`OPEN-4B7-QUERY-INDEX` 와 같은 축) runbook §18.2 의 `TimeoutStartSec=20m` 이 안전판이다. 끊긴
   run 은 쓰기 0 이라 되돌릴 것이 없다.
4. **래퍼의 「출하 판 상수를 못 읽는다」 갈래는 상시 게이트가 아니다.** 그 거절은 반입 트리의 실제
   파일에 걸리므로 가드가 fixture 로 세울 수 없다 — **변이 실측**으로 쟀다(`commands.md` §4).
5. **unit·timer 설치는 운영자다**(D-7). runbook §18.2 는 문면이고, 이 slice 는 `/etc`·systemd 에
   아무것도 쓰지 않았다.
6. **`openingVanished` 는 운영에서 0 이 정상이다** — 스캔과 복원 사이의 경합 축이라 상시 0 이고,
   0 이 아닌 날이 신호다. 그 축을 `noticeAbsent`(상세 공백)와 가른 것이 D-13 과 같은 판단이다.
7. **`fetchSize` 는 래퍼의 상수다**(1000). 운영자 인자로 열지 않았다 — 환경 값이고, 열면 0 을 주는
   길이 생긴다(어댑터가 거부하지만 그 거절을 운영자가 볼 이유가 없다).
8. **D-5 를 재는 「N 과 2N」 test 는 축의 수만 센다**(cr L-3). 누산기에 행 리스트를 **더하는** 변이는
   그 등식을 건드리지 않는다 — 실제 방어는 `PromotedOpeningKeys.forEach` 의 서명(목록을 돌려줄 수
   없다)과 누산기의 필드 집합이고, 그 둘은 test 가 아니라 **코드**다.
9. **창의 ISO 주 라벨은 `Locale.ROOT` 로 짓는다**(cr L-6). 같은 꼴의 선례(`SampleSelection.kt`)는
   기본 로케일을 쓰고 있고 그 자리는 이 slice 밖이다.
10. **`openingCauseCodeOf` 재사용이 계기판에서 닿지 않는 갈래 하나를 안고 온다**(cr L-9) —
   실행 상태 꼴 거부는 계기판이 쓰지 않는다. 형제 러너와 모양을 맞춘 쪽이 값싸다고 보고 그대로 둔다.

## 넘김

- `OPEN-16B-GAUGE-SCAN-COST`(cr M-3·M-4) — 복원 N+1 의 실제 비용이 미측정이고 읽기 트랜잭션이 run
  전체(최대 20분) 열려 있다. 처방 후보는 **키셋 묶음**(트랜잭션 수명과 왕복을 함께 묶는다). 받는 자리는
  16F 를 여는 날의 실측이다.
- `OPEN-16B-WRAPPER-PREDICATE-MIGRATION` — `tools/prod-env.sh` 신설 술어 넷으로의 형제 래퍼 이관.
  호출부를 바꾸는 변경은 그 래퍼의 가드 단언을 다시 재는 slice 가 받는다.

## rollback

`reports/evidence/m16/16b/rollback.md`.

## 하네스 레인 변경

없음. `tools/prod-guards-check.sh` 와 `config/quality/*` 의 변경은 **이 slice 의 산출물을 재는
게이트**이고(새 래퍼의 단언 · 새 test 클래스 등재 · 면제 셋 · 래칫 넷), 레인 격리나 판정 절차를
바꾸지 않는다. 바뀐 래칫은 runbook 의 `ExecStopPost` 정규식·이름 집합·`OnCalendar` 쌍·
`TimeoutStartSec` 쌍·`SuccessExitStatus` 쌍·`OnFailure` 쌍이고, 전부 **이 slice 가 unit 하나를 더해**
집합이 자란 자리다. 그 집합들은 **형제 slice 의 unit 도 담는다**(16A2 의 낙찰 수집·재승격 · 16E) —
main 을 병합할 때 그 자리를 합집합으로 풀었고, 이 slice 의 커밋이 더하는 항목은 계기판 하나뿐이다.
