# M17 / 17C — 신선도 표면 (서버 읽기 API · web)

```yaml
milestone: M17
slice: 17c-freshness-surface
base_sha: a0b4e50054ea76418342364fd841e016f007d726   # main, PR #234(16B) 머지 커밋 — 착수 base
merge_sha: 642c214143057260f5fc0561af90d21ddcf09d0d  # 수정 r1 에서 병합한 main(PR #236) — 복원 원천
head_sha: 5bdbc69a7aed7d1e3977764e727ce1166117794b   # 둘째 main 병합 커밋(머지 전 head 최신화 — 뒤는 evidence 뿐)
# head_sha 는 `rollback.md` 의 `실측 HEAD` 와 **같은 값**이다(cr r3 R3-3 — 둘이 갈리면 pack 이
# 마지막 산출물 커밋을 둘로 말한다). r5 의 산출물 커밋이 서면 두 자리를 함께 올린다.
in_scope:
  - procurement/src/main/kotlin/bidvector/procurement/        # 읽기 port — CollectionRunStore 옆
  - procurement/src/test/kotlin/bidvector/procurement/
  - workflow/src/main/kotlin/bidvector/workflow/freshness/    # 문턱 정책 데이터 · 신선도 판정 커널(갱신 ①)
  - workflow/src/test/kotlin/bidvector/workflow/freshness/
  - adapters/src/main/kotlin/bidvector/adapters/persistence/Sql.kt          # 질의 상수 한 자리
  - adapters/src/main/kotlin/bidvector/adapters/persistence/                # 그 port 의 JDBC 구현
  - adapters/src/test/kotlin/bidvector/adapters/persistence/
  - app/src/main/kotlin/bidvector/app/http/                   # controller · 응답 · 계정 범위 뿌리 등재
  - app/src/main/kotlin/bidvector/app/wiring/                 # 조립(정책 · port · 커널)
  - app/src/test/kotlin/bidvector/app/http/
  - app/src/test/kotlin/bidvector/app/architecture/           # 새 배선 클래스의 tier 등재가 필요하면
  - app/src/test/kotlin/bidvector/app/policy/                 # 정책 ↔ 운영 처방 대조 게이트(갱신 ⑤)
  - app/build.gradle.kts                                      # 그 게이트의 선언 입력 주입(갱신 ⑤)
  - openapi/bidvector-operator-api.yaml                       # 새 뿌리 하나(아래 D-1 — proto 계약이 아니다)
  - web/src/api/                                              # 생성 타입 재생성 · 질의 함수
  - web/src/display/                                          # 신선도 문면의 사전 · 합치는 순수 함수
  - web/src/screens/                                          # 오늘의 공고 상단 표시
  - web/e2e/                                                  # 여정·스모크가 새 응답을 지나면
  - web/config/                                               # 새 test 파일 등재(gate-tests.txt)
  - web/scripts/screen-vocabulary-registry.mjs                # 표시층 어휘 분류 등재(갱신 ②)
  - config/quality/                                           # architecture-policy · gate-tests 등재
  - tools/prod-guards-check.sh                                # 문턱 ↔ runbook 문면 등식 단언(D-3)
  - docs/runbook/m7-7f-production.md                          # 그 등식이 무는 문면 · 읽는 법 한 줄
  - docs/discovery/capability-map.md                           # 새 OPEN 둘(D-2 · D-6)
  - milestone-17.md                                            # 17C 결과 한 문단
  - reports/evidence/m17/17c/
out_of_scope:
  - DB 마이그레이션 0. 「이미 있는 run 기록」만 읽는다 — 평가 run 원장 표를 신설하지 않는다
    (17D 의 평가 스냅샷이 그 원천이고, 17D·17E 와 버전 번호가 겹친다). 필요하다는 결론이 나오면
    고치지 말고 실측과 함께 보고한다.
  - 수집 거동 변경 0 · 운영 DB 쓰기 0 · 조달청 실호출 0 · sudo·systemd 0 · 운영 타이머 값 변경 0.
  - `contracts/**` 의 proto · `config/quality/contract-policy.properties` · 승인 태그 — 건드리지 않는다.
  - `X-Result-State` 열거의 확장 — 네 값을 그대로 둔다(D-5).
  - 17K(운영 경보 · CLI 러너 · unit·timer) · 17M(인증 없는 공개 투영) · 공개 랜딩·판매 고지의 문면.
    17C 는 그 둘이 재사용할 port·커널만 둔다(D-6).
  - `OPEN-17F-NOTICE-RUN-PROVENANCE` 의 해소 — 갈래 열도 run 식별자도 만들지 않는다. 이 표면이
    그 사각을 **비켜가는** 축을 고를 뿐이다(D-2).
  - 품질 계수(한도 소진·백오프·잘린 걷기의 수)를 사용자 응답에 싣는 것 — 운영자 축이고 17K 몫.
acceptance_commands:
  # ci.yml `check` job 의 Kotlin 전건.
  - ./gradlew --no-daemon check
  # ci.yml `web` job 의 step 전건(W-1~). openapi 를 바꾸므로 생성 타입 바이트 등식이 축이다.
  - (web/) npm ci · lint · typecheck · gate:src-tree · api:types:check · test · gate:tests ·
    build · gate:boundary-canary · playwright install chromium · test:e2e ·
    ./gradlew --no-daemon :app:bootJar · test:e2e:journey
  # ci.yml `container` job. 새 `/api` 뿌리가 하나 늘고 스모크가 그 경계를 친다(15A 교훈).
  # 이미지 빌드·compose 기동이 필요해 로컬 비용이 크므로 판정은 PR 의 CI 가 낸다.
  - (CI) container job — 컨테이너 스모크(S-23b) · 로컬 패키징 스모크(S-26)
  # runbook·tools 를 만졌을 때.
  - ./tools/prod-guards-check.sh
rollback: reports/evidence/m17/17c/rollback.md
```

## 무엇을 닫는가

`milestone-17.md` 17C · 완료 조건 3 · 리뷰 §6.2 B · §7.4. 화면은 「지금 보는 목록이 언제 것인가」를
말하지 않고, 빈 목록의 뜻에서 **「수집되지 않음」**이 빠져 있다. 17B 가 `scanned` 를 port 밖으로 내어
「조건에 맞는 공고 없음」과 「열린 공고 없음」은 이미 갈렸으므로(`X-Result-State` 네 값), 17C 가 더하는
것은 **셋째 축**이다 — 그 `NO_OPEN_NOTICES` 가 「열린 공고가 없다」인지 「아직 수집되지 않았다」인지.

## 두 걸음으로 간다 — 첫 걸음은 코드를 쓰지 않는다

**걸음 1**(이 커밋 · 산출: `_workspace/m17-17c/01_design-proposal.md` 와 이 계약). 보고하고 턴을 끝낸다.
**걸음 2**(확정된 설계로, TDD).

## 실측한 사실 (걸음 1 · 2026-12-04 · 코드 읽기 · 운영 DB 접촉 0)

- **`collection_run` 은 쓰기 전용이다.** 쓰는 자리는 `JdbcCollectionRunStore.record` 하나이고 저장소
  코드에 그 표의 `SELECT` 가 0 건이다. `RetentionTableRegistry` 가 `Exempt(COLLECTION_LEDGER)` 로 두어
  행은 보존 정리에 지워지지 않는다. `bidvector_app` 역할의 권한은 `SELECT, INSERT` 뿐이다(V2 GRANT).
- **행 하나는 run 이 아니라 슬롯(대상일 × 엔드포인트)이다.** 쓰는 자리가 다섯이고
  (`CollectNoticesUseCase` · `OpeningSampleFramer` · `CollectOpeningResultsUseCase` ·
  `CollectAwardListUseCase` · `DetailSkipTally`) 모두 슬롯이 끝난 뒤에 쓴다 — **행의 존재가
  「그 슬롯이 끝까지 돌았다」**이고, run 식별자가 없어 한 run 의 행들을 묶을 칸이 없다.
- **「내 계정의 마지막 제안 평가 시각」의 원천이 둘로 갈린다.** 제안 목록은 영속 스냅샷이 없고
  **조회가 곧 계산**이라 그 시각이 이미 `X-Computed-At` 로 나온다. 알림을 만드는 평가 커밋 run 의
  계정별 시각은 **원천이 없다** — 그 run 은 로그 줄만 내고, `EvaluationCommitRun` KDoc 이 「판정 기록
  표 부재」를 적는다. 영속 흔적은 `outbox`(가장 작은 계정 하나)와 `notification_inbox`(통과가 있을
  때만)뿐이라 「평가했다」를 말하지 못한다.
- **같은 `source_endpoint` 로 두 갈래가 쓴다**(`OPEN-17F-NOTICE-RUN-PROVENANCE` 가 정본). 일일 공고
  수집과 개찰 캠페인의 선행 공고 목록이 둘 다 `NOTICE_LIST` 다. 그래서 `max(finished_at)` 을 신선도로
  쓰면 일일 수집이 멈춘 날에도 화면이 「방금 수집」이라고 말한다.
- **지원 범위의 셋은 성질이 다르다.** 업종은 수집 unit 의 `--categories`(운영은 `construction,service`
  둘 — 물품·외자는 범위 밖)이고 그 값은 **일회 컨테이너의 인자**라 출하 app 프로세스가 읽지 못한다.
  낙찰 방식은 canonical `notice` 에 칸이 없고 원문 라벨이 **172 종**이다(17F census). 자격은 면허 하나를
  판정하고 미판정 축 셋이 `SUGGESTION_UNJUDGED_AXES` 로 이미 응답마다 실린다.

## 결정 (제안 — 팀장 확정 대상)

- **D-1 표면은 계정 범위 읽기 API 하나다.** 새 뿌리를 `AccountScopedRoutes.ROOTS` 에 등재해 세션
  경로로만 닿게 한다(계정 축이 실리므로 자격 헤더 주체로 열지 않는다). `openapi/**` 를 바꾸는 것은
  피할 수 없다 — web 의 생성 타입이 그 파일의 산출물이고 `api:types:check` 가 바이트 등식을 잰다.
  **proto 계약이 아니다**: `contracts/**`·승인 태그·`buf breaking` 을 건드리지 않으므로 Codex 계약
  게이트 절차는 서지 않고, 평탄 계약 test·어휘 등식 test·생성 타입 등식으로 닫는다.
- **D-2 판정 축은 「덮인 대상일」이고 시각이 아니다.** `max(reference_date)`(성공 조건 아래)를 판정에
  쓰고 `max(finished_at)` 은 참고 값으로만 싣는다. 캠페인 run 의 조회일은 과거라 오늘로 밀 수 없어
  이 축은 `OPEN-17F` 의 오염에 **면역**이다. 판정 커널은 시각 칸을 **인자로 받지 않는다**(타입으로
  닫는다). 이것은 `OPEN-17F` 의 해소가 아니라 비켜가기이고, 그 사실을 capability-map 에 적는다.
- **D-3 낡음 문턱은 타이머 주기가 아니라 수집 계약의 날 수에서 유도한다.** 일일 unit 은
  `--days-back 1` 로 돌아 건강한 run 이 늘 오늘과 어제를 덮는다. 그래서 문턱은 **허용 지연 일수**
  하나이고, `EffectiveDatedPolicy<…>`(`COLLECTION_RANGE_POLICY` 와 같은 꼴 · 생성자 `internal` ·
  `source` 에 유도 근거)로 둔다. **제안값은 1 일**이다(테스트 단계 값 — 레인이 제안하고 팀장이 확정).
  **새 환경 변수 0** 이라 `container` job 의 운영 env 키 집합 등식이 움직이지 않는다. 운영자가
  `--days-back` 을 고치는 날 문턱이 뒤에 남지 않게 `prod-guards-check.sh` 가 그 문면과 정책 값의
  등식을 잰다(15U ⓔ 가 타이머 시각을 무는 것과 같은 꼴).
- **D-4 「성공」은 행의 존재 + `truncated = false` 다.** 잘린 슬롯은 그 대상일을 다 받지 않았으므로
  덮인 것으로 세지 않는다. `quota_exceeded`·`backoff_skipped` 는 0 이 아니어도 그 날을 덮을 수 있어
  성공 술어에 넣지 않는다(건너뛴 항목은 다음 run 에 다시 온다). **`received = 0` 은 성공이다** —
  「그 날 공고가 없었다」와 「그 날을 받지 않았다」는 다른 사실이고 행의 존재가 앞의 것을 말한다.
- **D-5 구분의 판정 자리는 서버의 신선도 판정 + 화면의 표 하나다.** 서버가 `FRESH`·`STALE`·
  `NEVER_COLLECTED` 를 내고, 화면이 `X-Result-State` × 그 판정을 **전수 표**로 문면에 대응한다.
  `X-Result-State` 열거는 늘리지 않는다 — 늘리면 제안 경로가 신선도 질의를 품어 원천이 둘이 된다.
  표에 없는 쌍은 `throw` 다(폴백 금지 — 폴백은 틀릴 때만 맞는 단언을 만든다). **알려진 제한**:
  요청이 둘이라 두 응답이 같은 순간을 보지 않는다. 최악은 한 주기 어긋남이고 원자성을 주장하지 않는다.
- **D-6 원천을 둘로 만들지 않는 장치는 구조다.** ⓐ 질의 상수가 하나이고 그 호출자 수를 architecture
  test 가 **등식**으로 잰다 ⓑ 문턱 정책의 생성자가 `internal` 이라 모듈 밖에서 느슨한 값을 지을 수
  없다(컴파일로 닫힌다) ⓒ 판정 커널은 값 → 값 순수 함수이고 port 가 아니다 — 바꿔치울 주입 자리를
  만들지 않는다 ⓓ **17K·17M 을 위한 CLI 러너·공개 endpoint 를 17C 가 미리 짓지 않는다**(소비자 없는
  표면). 그 둘이 이 port·이 커널을 재사용한다는 것을 이 계약이 적고, 어기면 새 질의가 생기므로
  ⓐ 의 등식이 붉어진다.
- **D-7 「내 제안 평가 시각」은 목록 계산 시각(`X-Computed-At`)이다.** 알림 평가 run 의 계정별 시각은
  **지어내지 않고** 응답의 「원천 부재」 칸으로 낸다(「기록되지 않았다」와 「평가하지 않았다」가 같은
  값이 되지 않게) + 새 `OPEN` 으로 등재한다. 그 원천을 실제로 만드는 것은 17D 의 평가 스냅샷이다.
- **D-8 지원 범위는 정책 데이터에서 열거하고 낙찰 방식만 술어로 낸다.** 업종은 `{CONSTRUCTION,
  SERVICE}` 열거 + 가드가 runbook 의 `--categories` 와 **등식**을 잰다(운영이 업종을 늘리면 판정
  범위를 함께 갱신할 때까지 게이트가 붉다 — 수집이 판정을 앞지르는 조용한 거짓을 막는 방향).
  자격은 판정 축 {면허}·미판정 축은 `SUGGESTION_UNJUDGED_AXES` 를 **재사용**한다(사본 금지).
  낙찰 방식은 172 라벨을 복제하지 않고 **술어 코드 하나**로 낸다.
- **D-9 web 은 신선도 한 줄만 더한다.** 오늘의 공고 머리 요약 위에 한 줄(덮인 마지막 대상일 · 낡음
  여부 · 내 제안 평가 시각). 시각 표기는 `display/timeDisplay.ts` 의 기존 변환을 쓴다(새 포맷터 금지).
  지원 범위는 17A 가 만든 데이터 범위 패널의 사전에서 받아 쓰고 그 패널을 오늘의 공고에 복제하지
  않는다. `NEVER_COLLECTED` 의 CTA 는 「조건을 넓히기」가 **아니다** — 그 말은 거짓이 된다.

## 하네스 레인 변경

**없음.** 이 커밋 시점에 재확인했다 — `git log --oneline <base>..HEAD -- CLAUDE.md .claude/` 가
**0 건**이다. 그래서 rollback 이 되돌리지 않는 하네스 경로가 없고, `base..HEAD` 의 커밋 집합이
곧 in_scope 경로의 변경이다.

## 계약 갱신

걸음 2 가 네 자리에서 착수 문면과 달라졌다. 목록 밖 경로는 **기계로 찾았다** —
`git diff --name-only <base>..<head>` 와 in_scope 한정 목록의 `comm -23` 이 한 줄을 냈고(② 가 그것이다)
갱신 뒤에는 빈 출력이다(`rollback.md` 「복원 목록」).

**① `workflow` 경로가 `collection/` → `freshness/` 다.** 착수 계약은 문턱 정책과 판정 커널을
`bidvector.workflow.collection` 에 두었는데, 그 패키지는 수집을 **실행하는** use case 들의 자리다.
HTTP 층이 읽기 커널에 닿으려면 `app.http.allowed-packages` 에 패키지를 열어야 하고, `collection` 을
열면 `CollectNoticesUseCase` 류가 그 층의 어휘가 된다(열거로 좁히면 등재가 여덟 줄이 되고 새 타입이
생길 때마다 늘어난다). 읽기 세 파일을 **새 패키지 하나**로 갈라 그 한 줄만 열었다.

**② `web/scripts/screen-vocabulary-registry.mjs` 를 더했다.** 착수 계약은 web 쪽에 `src/**`·`e2e/`·
`config/` 를 들었는데, 새 `src/display/*` 모듈의 내보낸 함수를 **전수 분류**하라고 요구하는 게이트의
등록부가 `web/scripts/` 에 있다(`screen-card-coverage` 가 미분류 셋을 이름으로 냈다). 등록부를 고치지
않으면 그 게이트가 붉으므로 분류 셋(전부 「다른 축」 — 금액 토큰·명령 토큰·시각 원문이 아니다)과
사유를 그 파일에 적었다. 모듈의 넷째 함수는 등재하지 않았다 — 그것은 시각 씨앗을 지나 **폐포가
설명한다**(그 차이가 분류로 드러난다).

**③ 응답에서 「알림 평가 기록이 있는가」 boolean 을 뺐다**(D-7 의 「원천 부재 칸」을 한 칸으로 줄였다).
착수 설계 스케치는 사유 칸 옆에 가용 여부 boolean 을 두었는데, 두 칸은 서로를 반박할 수 있고(참 +
사유 있음) 그 모순을 막는 것은 생산자 쪽 규율뿐이다. 사유 칸 하나만 둔다 — **값이 있으면 부재이고
없으면 있다**가 타입으로 선다.

**④ D-5 의 「표에 없는 쌍은 `throw`」를 화면에서는 그대로 쓰지 않았다.** 표는 **판정 전수**에
대해 타입으로 닫혀 있고(`satisfies Record<FreshnessVerdict, …>`), 거기에 없는 값은 **배포 비틀림으로만**
온다(서버가 새 판정을 내보내고 화면이 옛 판이다). 그 자리에서 던지면 화면이 빈 페이지가 되므로 이
저장소의 기존 관례를 따랐다 — 받은 코드를 보이고 어조를 「판정 미완」으로 둔다(`display/stateDisplay.ts`
의 `displayOrUnknown`, 그 축은 이미 등재된 `OPEN` 이 든다). **test 가 그 분기를 잠근다**(모르는 판정 ·
프로토타입 이름 둘). 「폴백으로 기대값을 뽑지 않는다」는 규율은 **test 쪽**이고 거기서는 지켰다 —
단언은 표에서 뽑지 않고 문면을 축어로 적는다.

**⑤ 수정 라운드 r1 이 `app/src/test/.../policy/` 와 `app/build.gradle.kts` 를 더했다.** 리뷰가 지목한
가드 술어(글자 등식)를 **구조 대조**로 바꾸면서 정책 ↔ 운영 처방 게이트를 `:app:test` 에 세웠고, 그
게이트는 runbook 원문을 **선언 입력**으로 받는다(경로를 test 가 추측하지 않는 이 저장소의 관례).
새 파일의 자리는 기존 정책 대조 게이트가 사는 패키지(`app.policy`)이고, 선언 입력 주입은 그 모듈의
빌드 스크립트 한 자리다 — 둘 다 착수 목록 밖이어서 여기에 등재한다(새 파일 ↔ in_scope 대조).
