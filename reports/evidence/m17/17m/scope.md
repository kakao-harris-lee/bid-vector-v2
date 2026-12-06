# M17 / 17M — host 밖 맥박 수신 (공개 신선도 투영 · 저장소 예약 감시)

```yaml
milestone: M17
slice: 17m-offhost-pulse
base_sha: 6eab7775024c3dda6d753a2b14d47f7d58c148d3   # main, PR #241(17K) 머지 커밋
head_sha: <리뷰 요청 시점에 기입>
# 디렉터리 통째가 아니라 **개별 경로**다(팀장 보정 1 · 신설 파일 이름이 정해진 커밋에서 좁혔다) —
# clean-tree 게이트와 rollback 복원 목록이 개별 인자를 요구한다.
in_scope:
  - app/src/main/kotlin/bidvector/app/http/PublicRoutes.kt                    # 신설 — 공개 뿌리 상수
  - app/src/main/kotlin/bidvector/app/http/PublicDataFreshnessController.kt   # 신설 — controller + 투영 DTO 둘
  - app/src/main/kotlin/bidvector/app/http/RequestAuthentication.kt           # 허용 목록을 Boolean 하나에서 유도(기본 꺼짐)
  - app/src/main/kotlin/bidvector/app/BidVectorApplication.kt                 # 설정 타입 하나 + 필터 조립에 전달
  - app/src/test/kotlin/bidvector/app/http/HttpTestApplication.kt             # test 조립도 같은 속성을 읽는다
  - app/src/test/kotlin/bidvector/app/http/HttpTestSupport.kt                 # 속성 상수 하나 · rawRequest(메서드 자유)
  - app/src/test/kotlin/bidvector/app/http/ProductionApplicationTestSupport.kt # bootIsolated — 속성이 다른 출하 조립
  - app/src/test/kotlin/bidvector/app/http/OpenApiSecurityContractTest.kt     # 허용 목록 집합 등식의 **둘째 자리**
  - app/src/test/kotlin/bidvector/app/http/OpenApiContractTest.kt             # 문서 전체 — 406 본문 부재
  - app/build.gradle.kts                                                      # 갈래 등재본을 test 입력으로
  - config/quality/public-freshness-branches.txt # 신설 — 밖 감시가 읽는 필수 갈래 등재본
  - tools/pulse-workflow-contract.py             # 신설 — 워크플로 구조 판정(파서 부재는 exit 2)
  - tools/pulse-run.sh                           # 신설 — 밖의 감시가 한 걸음에 하는 일(가드가 fixture 로 잰다)
  - tools/prod-guards-check.sh                   # runbook §9.7 종료 코드 표 등식(§9.6 블록 바로 뒤)
  - config/quality/duplication-ratchet.toml      # 셸 축 유지 · app 한도 하향(132 → 131)
  - tools/prod-env.sh           # 해석된 compose 의 env 키 등식 + 공개 켜기 리터럴 값 단언
  - docker/compose.prod.yaml    # 공개 켜기 리터럴(지금은 "false")
  - docker/compose.local-tls.yaml # 스모크 프로필만 켠다
  - app/src/test/kotlin/bidvector/app/http/PublicDataFreshnessEndpointTest.kt # 신설 — 공개 왕복 · 경로 변형 · 오류 본문
  - app/src/test/kotlin/bidvector/app/http/OpenApiPublicDataFreshnessContractTest.kt # 신설 — 문서 계약 등식
  - app/src/test/kotlin/bidvector/app/http/BrowserSessionAuthenticationTest.kt # 허용 목록 셋 · 200 집합 축 분리
  - app/src/test/kotlin/bidvector/app/http/OperatorAuthenticationTest.kt      # 전건 정정 — 무인증 전수의 둘째 자리(같은 두 축)
  - app/src/test/kotlin/bidvector/app/http/ProductionAssemblyAuthAuditTest.kt # 전건 정정 — 셋째 자리(두 축 + 실제 조립 양성 단언)
  - app/src/test/kotlin/bidvector/app/http/UnauthenticatedCensus.kt         # 신설 — 전수 두 축의 공유 꼴(중복 래칫)
  - app/src/test/kotlin/bidvector/app/http/MovableCollectionCoverage.kt       # 이중체에 실패 자리 하나(기본 null)
  - openapi/bidvector-operator-api.yaml   # 공개 operation 하나(`security: []`) + 공개 스키마 하나
  - web/src/api/generated/operator-api.ts # openapi 재생성 산출(손으로 쓰지 않는다 — `npm run api:types`)
  - config/quality/gate-tests.properties        # 새 test 클래스 둘 등재(사전순 자리)
  - config/quality/architecture-policy.properties  # 새 controller tier · 새 DTO 의 주입 허용 타입
  - deploy/nginx/zz-bidvector_kr.conf.template  # 새 zone 하나 + `location =` 하나
  - tools/prod-nginx-check.sh   # (N10) 새 상한의 버스트·429·**상류 도달 수**
  - tools/local-tls-smoke.sh    # (C2) 끝에서 끝까지 무인증 200 · 형제 401 · 17C 401 · 날짜 꼴 0
  - tools/pulse-check.sh        # 신설 — 밖 감시의 판정 술어(종료 코드가 처방을 가른다)
  - tools/pulse-check-guard.sh  # 신설 — 그 술어를 fixture 로 재는 가드(실 TLS · 변이 음성 대조)
  - tools/pulse-workflow-check.sh # 신설 — 워크플로의 끌 수 있는 자리를 구조로 잠근다
  - tools/workflow-step-refs-check.sh # 인자를 파일 → 디렉터리로(새 워크플로가 게이트 밖에서 태어나지 않게)
  - .github/workflows/pulse.yml # 신설 — 예약 감시 워크플로 하나
  - .github/workflows/ci.yml    # step-refs 호출 범위 확장 + 새 가드 step 둘
  - docs/runbook/m7-7f-production.md   # 새 §9.7 · §8.6 표 마지막 행 · §11 알려진 제한
  - docs/discovery/capability-map.md   # 신설 OPEN 등재
  - milestone-17.md             # 17M 결과 한 문단
  - reports/evidence/m17/17m/
out_of_scope:
  - 운영 host·운영 DB·조달청·외부 서비스 **실접촉 0** · `sudo`·systemd·`/etc` **0**
  - 저장소 변수의 **설정**(운영자) · 실제 정지 리허설(머지·반입 뒤 운영자)
  - 17C 의 인증 표면·커널·정책·port **수정 0** — 읽고 부르기만 한다
  - 17K 의 래퍼·상태 파일·등재본(`config/quality/run-watch-units.txt`) 수정 0 · 새 감시 갈래 0
  - 공개 응답의 **세째 칸**(`watchedAt`·날짜·시각) — 새 결정이다(D-2 · OPEN 등재)
  - 공개 **쓰기** 표면 · host 의 새 외부 호출 · host 의 새 자격 · Telegram 자격의 host 밖 사본
  - 상태 전이에서만 우는 밖 감시 — GitHub 쪽 장부가 없다(D-6 의 알려진 제한)
  - `SignUpThrottle` 의 키 축 교정(`OPEN-M15-SIGNUP-HARDENING`)
acceptance_commands:
  # CI `check` job 의 명령 그대로. ①② 와 ③ 을 **같은 worktree 에서 겹쳐 돌리지 않는다** —
  # ③ 이 `./gradlew --no-daemon check` 를 다시 돌리므로 test-results 를 공유해 인프라 실패가 된다.
  - ./gradlew --no-daemon check
  - ./gradlew --no-daemon qualityBaseline
  # 같은 job 의 S-20. 이 하나가 web job 의 전건(lint·typecheck·api:types:check·gate:tests·
  # gate:boundary-canary·test:e2e)과 **여정 e2e**(`:app:bootJar` → `test:e2e:journey`)를 품는다.
  - ./tools/one-command-check.sh
  # CI `container` job. 인증 경계 slice 라 check 만으로 줄이지 않는다 — 이 job 이 **무인증 200 을
  # 프록시를 지나 실측하는 유일한 자리**이고, 새 nginx 상한과 runbook 문면 가드도 여기 있다
  # (`prod-nginx-check.sh` · `prod-guards-check.sh` · `prod-alert-check.sh` 셋 다 이 job 소속 — 실측).
  - (CI) container job — 스모크 probe(무인증 200 · 형제 경로 401 · 17C 경로 401 유지) · prod-nginx-check · prod-guards-check
  # CI job 다섯 중 `mutation` 은 **N/A** 다(17I 에서 실측된 사각 — 팀장 보정). 그 job 의 대상
  # 집합 정본은 `config/quality/mutation-policy.properties` 의 `mutation.modules` 이고, 그 값은
  # `layer.domain` 일곱(bidding·decision·procurement·qualification·settlement·shared-kernel·
  # strategy)과 **같은 집합**이다 — `app` 은 들어 있지 않다. 이 slice 의 변경 경로에는 그 일곱이
  # **어느 source set 으로도 0 건**이고(`git diff --name-only <base>..HEAD` 를 그 접두로 걸러 빈
  # 출력 · 씨앗 하나를 심으면 걸리는 양성 대조 1회), `mutation-policy.properties` 도 건드리지
  # 않았다 — 곧 그 job 의 입력이 하나도 움직이지 않았다. 일곱 중 하나라도 main 을 만지는 라운드가
  # 생기면 `./gradlew --no-daemon --max-workers=1 --continue mutationCheck` 를 이 목록에 올린다
  # (직렬 사유는 ci.yml 의 그 job 주석 — 병렬이면 PIT JVM 트리가 worker 수만큼 뜬다). 커널에
  # 함수를 더하는 날 그 test 는 **그 모듈 자신의 test** 에 둔다(세 모듈은 탐지 못한 변이 하나에
  # 붉는다).
  #
  # 신설. 밖 감시 판정 술어를 가짜 응답 열 앞에서 잰다(실제 외부 호출 0).
  - ./tools/pulse-check-guard.sh
  - ./tools/pulse-workflow-check.sh
  - ./tools/workflow-step-refs-check.sh .github/workflows
rollback: reports/evidence/m17/17m/rollback.md
```

## 무엇을 닫는가

`milestone-17.md` 17M · 「열린 결정」 6 · `OPEN-17G-NO-MISSED-RUN-ALERT` 의 마지막 몫.

17K 의 감시자는 운영 host 에서 돈다. host 가 꺼져 있는 **동안**에는 그것도 꺼져 있다. 그 사각이
지금 저장소의 **세 자리에 문면으로** 적혀 있고(아래 실측 ③) 이 slice 가 그 셋을 함께 고친다.
꼴은 「host 가 밖으로 쏘지 않고, 밖이 안을 읽는다」 — 운영 host 에 **새 외부 호출도 새 자격도
생기지 않는다.**

## 실측한 사실 (착수 재측정 · base `6eab77750` · 문면과 코드만 · Gradle 0 회)

걸음 1 설계는 17K **머지 전** worktree 에서 쟀다. 그 사실을 머지본에서 다시 쟀고 넷이 달라졌다.

- **① 17K 상태 파일은 host 안에만 있다.** `tools/prod-run-watch.sh` 가 `--state-dir` 아래
  `run-watch.state`(`STATE_FILE_VERSION=1`)를 원자적으로 바꿔 쓴다 — 머리말 + `watchedAt <epoch>` +
  갈래마다 `branch <unit> <OK|STALE|GAP|UNKNOWN> <마지막성공epoch|-> <공백일수|->` · 권한 `0600`.
  **러너가 읽을 길이 없고** host 는 밖으로 쏘지 않는다. 그래서 「밖의 맥박을 17K 가 읽는다」는
  방향은 서지 않는다(D-2).
- **② 등재본은 열둘이고 감시 자신을 포함한다.** `config/quality/run-watch-units.txt` 의 주석이
  「**감시 자신(`bidvector-run-watch`)도 든다** … host 밖에서 보는 것은 17M 이다」라고 적는다.
  이 slice 는 그 등재본을 **고치지 않는다**(새 감시 갈래 0).
- **③ 17M 을 가리키는 문면이 셋이다** — runbook §8.6 표의 **마지막 행**(「**울지 않는다** — host
  밖에서 보는 것은 **M17/17M** 이다」)과 §9.6 「알려진 제한」의 **1·2**(「꺼져 있는 **동안** 아는
  것은 host 밖의 맥박 수신(**M17/17M**)이다」 · 「**감시 타이머 자신이 뜨지 않는 경우**는 같은
  사각이다 … 같은 host 안에서 **닫히지는 않는다**」). 셋을 함께 고치고 새 절은 **§9.7** 이다
  (§9.6 이 마지막 번호다). §9.6 의 제목은 「미실행 감시 — **마지막 실행의 나이**」다(걸음 1 문서가
  「마지막 성공의 나이」로 적었다 — 제목 인용은 이쪽이 맞다).
- **④ 17K 는 nginx 를 만지지 않았다.** `deploy/nginx/zz-bidvector_kr.conf.template` ·
  `tools/prod-nginx-check.sh` 의 마지막 변경은 7F2 라운드의 커밋이다. 상한 선례
  (`limit_req_zone $binary_remote_addr zone=bidvector_v2_session:10m rate=10r/m` +
  `location = /api/session` 의 `burst=5 nodelay` · `limit_req_status 429`)와 그 실측(N7 —
  「버스트 N 건 중 M 건 통과 · 나머지 429」)이 그대로 있다. 새 상한은 그 **형제**로 짓는다.
- **⑤ acceptance 가 닿는 job 셋을 실측했다.** `prod-nginx-check.sh`·`prod-guards-check.sh`·
  `prod-alert-check.sh` 는 전부 **`container` job** 소속이다. `one-command-check.sh` 는 Kotlin
  전건 둘 + web 전건 + **여정 e2e**(`:app:bootJar` → `test:e2e:journey`)를 한 스크립트에 품는다 —
  그래서 그 하나가 `web` job 을 갈음하고, 동시에 `./gradlew check` 를 **다시** 돌린다.
- **⑥ container 스모크에 신선도 probe 가 없다.** 17C 가 `/api` 뿌리를 늘렸지만 스모크는 그 경로를
  치지 않는다(`data-freshness` 문자열이 `.github/workflows/`·`tools/`·web test 에 **0 건**).
  무인증 200 은 Kotlin test 만으로는 **프록시를 지나는 사실**이 아니므로 이 slice 가 probe 를 더한다.
- **⑦ 저장소에 `secrets.`·`vars.` 참조가 0 건이다** — 17M 이 **첫 사용**이다. 도메인 리터럴도 없다
  (`__BIDVECTOR_DOMAIN__` 자리 표식을 가진 파일은 템플릿과 렌더 스크립트 둘뿐이고 값은 저장소 밖).
- **⑧ `workflow-step-refs-check.sh` 는 파일 하나를 인자로 받는다**(`ci.yml`). 액션 핀 게이트 둘은
  디렉터리를 글롭하지만 이것은 아니다 — **새 워크플로가 그 게이트 밖에 남는다**. 호출 범위를 넓힌다.
- **⑨ 무인증 요청도 감사 행을 쓴다.** `RequestAuditFilter` 가 **모든** 요청(허용 목록 포함)에
  `api_request_audit` INSERT 를 내고, 실패하면 **fail-closed** 로 응답을 내보내지 않는다
  (`D-6A1-17`). 그래서 ⓐ 공개 GET 는 요청당 **SELECT 2 + INSERT 1** 이고 무인증 **쓰기 증폭 축**이
  하나 생긴다(상한이 그 축의 유일한 방어다 — app 에 닿으면 이미 썼다. 자라남은
  `RetentionTableRegistry` 의 `api_request_audit` purge 가 끊는다) ⓑ DB 가 죽으면 공개 경로가 200 을
  내지 못해 **밖의 감시가 DB 장애도 잡는다**(공짜로 얻는 축).
- **⑩ 오류 본문의 내부 정보 0 은 이미 구조다.** `ErrorBody` 는 `code`·**고정 문구**·
  `correlationId` 셋뿐이고(「예외 메시지·스택트레이스를 담지 않는다」 — `D-6A1-7` 우회 (3)),
  `ErrorMapping` 이 매핑표 **밖의 모든 `Throwable`** 을 `INTERNAL_ERROR` + 고정 문구로만 옮긴다.
  이 slice 의 test 는 **새 방어가 아니라 그 성질의 공개 경로 재측정**이다.
- **⑪ 오늘 무인증 200 은 0 이다.** `BrowserSessionAuthenticationTest` 의 전수 probe 가 그 사실을
  단언 문면으로 든다 — 허용 목록의 둘조차 「통과(201)가 아니라 **본문 검증**(400)에 걸린다. 즉
  허용 목록이 여는 것은 **그 경로 둘**이고 그 경로의 인증 없는 성공이 아니다」. **17M 은 이
  저장소의 첫 「무인증 200」을 만든다** — 위협 모델의 중심이고, 그 단언의 축을 가르는 근거다(D-12).

## 결정 (팀장 확정 2026-12-05 · 걸음 1 제안 여덟 전부 추천안 채택)

- **D-1 공개 투영은 `{branch, verdict}` 둘이고 그 밖 0 이다.** 동의가 허락한 「갈래 이름과 마지막
  성공 시각」을 **네 값으로 접은 것**이라 시각보다 **덜 말한다**(좁히기이고 칸 증가가 아니다).
  날짜를 보내 밖에서 재면 KST 달력일·`maxLagDays`·성숙 지연 캠페인 예외가 워크플로에 **두 번째
  사본**으로 서고, 계약의 「원천을 둘로 만들지 않는다」가 문턱에서 깨진다.
  **부수 효과 — 계약 문면의 전제 하나가 성립하지 않는다**: 「감시 주기가 갈래의 예정 주기보다
  길면 **문턱이 그만큼 느슨해져야** 한다」는 밖이 문턱을 쥘 때의 말이다. 문턱을 host 가 쥐므로
  감시 주기는 문턱과 무관하고, 주기가 정하는 것은 **발견 지연**뿐이다. 느슨해지는 것이 없다.
- **D-2 세째 칸을 싣지 않는다** — 상호 감시는 이 slice 에서 서지 않는다.
  「밖 → 안」의 길 셋이 전부 전제를 깬다(host 의 새 외부 호출 / 공개 쓰기 표면 + 감시자를 가릴
  새 자격 / 지나가는 누구나 갱신하므로 「**감시자가** 읽었다」가 아님).
  「안 → 밖」은 공개 칸 하나로 서지만 ⓐ 칸 증가는 새 결정이고 ⓑ 「운영자의 감시가 언제 멈췄는가」는
  **공격자에게 감시 공백의 시각표**다 ⓒ **결과 있는 복합 사례는 이미 덮인다**(17K 사망 + 수집 정지
  → 공개 판정이 `STALE` → 밖이 운다). 다만 실측 ⑨ 가 **새 칸 없는 길**을 보여 준다 — 공개 경로의
  읽힘이 `api_request_audit` 에 남으므로 17K 가 그 표에서 「아무도 읽지 않았다」를 셀 수 있다
  (「감시자가 읽었다」의 **필요조건**이고 충분조건은 아니다). 17K 를 만지므로 이 slice 밖이다 —
  `OPEN-17M-WATCHER-MUTUAL-PULSE` 에 **그 길이 선다는 사실과 함께** 등재한다.
- **D-3 빈도 상한은 nginx 다.** 선례와 실측 하네스가 있고(실측 ④) JVM 밖에서 끊어 app 스레드·DB
  커넥션·**감사 쓰기**(실측 ⑨)를 쓰지 않는다. app 쪽 유일한 선례(`SignUpThrottle`)는 스스로
  「프록시 뒤에서 키가 하나라 사실상 **전역** 버킷」이라 적는다 — 가용성 감시 endpoint 에 전역
  버킷을 걸면 지나가는 요청이 **감시자를 막아 거짓 경보**를 만든다. 값은 `rate=12r/m`
  `burst=4 nodelay` `limit_req_status 429`(감시 수요는 6 시간에 1 회 — 수십 배 여유).
- **D-4 경로는 `/api/public/data-freshness` 이고 새 뿌리다.** `AccountScopedRoutes.covers()` 는
  뿌리의 정확 일치 또는 `"$뿌리/"` 접두로 판정하므로 17C 뿌리 **아래** 두면 그 선언이 참이 되어
  「계정 주체를 요구한다」와 실제 판정이 어긋난다(그 선언을 읽는 게이트 둘이 함께 거짓이 된다).
  프록시는 `handle /api/*` **접두 매칭**이라 프록시·web 변경 **0**.
- **D-5 워크플로는 checkout 을 쓰고 판정 술어는 저장소 스크립트가 진다.** YAML 인라인이면 그 술어를
  **CI 에서 잴 방법이 없다**. 대가는 액션 핀 하나(`actions/checkout` · `persist-credentials: false` ·
  기존 규율 그대로)이고 그 핀은 글롭 게이트 둘이 자동으로 본다.
- **D-6 주기는 6 시간**(`cron: '7 */6 * * *'` — 정시를 피해 지연 쏠림을 줄인다).
  **알려진 제한 셋**: 예약 실행은 늦게 뜬다 · 오래 쉬는 저장소에서는 멈춘다 · **멈춘 감시는 실패
  통지를 내지 않는다**(돌지 않은 job 은 실패하지 않는다 — runbook §8.6 의 「돌지 않은 service 는
  실패하지 않는다」와 **같은 구조**). 그래서 보장은 「**대개** 6 시간 안에 안다」이고 「반드시」가
  아니다. GitHub 쪽 상태 장부가 없어 **상태 전이가 아니라 매 주기 운다**(하루 4 통 상한 · 울 때는
  실제로 내려간 상태라 「조용해야 할 때 우는」 꼴이 아니다).
- **D-7 주소는 `vars.BIDVECTOR_PUBLIC_ORIGIN`**(스킴 포함 · `secrets` 가 아니다 — 도메인은 DNS·CT 로
  이미 공개이고 마스킹은 진단을 가린다). **부재면 exit 비-0**(건너뛰지 않는다 — 조용한 초록이
  이 slice 가 막으려는 바로 그 꼴이다). 값은 읽지도 적지도 않는다.
- **D-8 429 는 한 번이면 조용하고 이어지면 운다.** 429 = 「닿았다」이므로 도달성 축은 OK 이고
  신선도 축만 미지다. 상한 키가 `$binary_remote_addr` 이고 nginx 가 **edge** 이므로(앞에 프록시가
  없어 그 키는 진짜 클라이언트 주소다 — `X-Forwarded-For` 는 nginx 가 덮어쓰는 값이고 상한 키가
  아니다) 남이 감시자의 버킷을 태우려면 **같은 출구 주소**여야 한다. 그래도 **이어지는 429 는
  신선도 감시를 조용히 끈다** — 같은 실행 안 재시도 둘이 모두 429 면 비-0 으로 끊어 그 사각을 닫는다.
  이것이 감시자가 거는 **유일한** 재시도다(도달 불가·5xx 는 즉시 운다 — 재시도로 가리면 짧은
  정지를 못 본다).
- **D-9 빈 `branches` 는 운다.** 갈래 수는 host 가 정하지만 **0 은 계약 위반**이다 — 0 을 조용히
  지나면 「`STALE` 인 갈래 ≥ 1」 술어가 **공허하게 참**이 되어 감시가 아무것도 보지 않는다.
- **D-10 공개 DTO 는 17C DTO 를 재사용하지 않는다.** 별도 DTO + 투영 함수이고 17C DTO 를 `import`
  하지 않는다. 오늘은 같은 두 칸이라 무해해 보이지만 17C KDoc 이 「원천이 생기는 날(M17/17D) 시각
  칸이 더해지고 … **additive 다**」라고 예고한다 — 같은 DTO 를 쓰면 그날 **공개가 함께 늘고 아무
  게이트도 붉어지지 않는다.** 이 slice 의 가장 조용한 우회이고 구조적 핵심이다.
- **D-11 공개 operation 의 상태 코드 선언은 `200`·`406`·`429`·`500`** 이다(17C 는
  `200`·`401`·`406`·`500` 넷이고 그 집합을 test 가 등식으로 든다). 401 이 빠지고 429 가 든다 —
  `429` 는 nginx 가 내고 app 이 내지 않지만, 감시자의 술어가 그것을 **특별히 다루므로**(D-8)
  문서에 없으면 그 거동이 어느 계약에도 없다.
- **D-12 무인증 집합 단언을 두 축으로 가른다.** 무인증 **200** 집합 ==
  `{GET /api/public/data-freshness}` · 무인증 **비-401 비-200** 집합 == 기존 둘(400). 기존 전수
  probe 의 `!= 401` 등식 하나만 늘리면 실측 ⑪ 의 논증(「허용 목록이 여는 것은 경로이고 인증 없는
  **성공**이 아니다」)을 잃는다.

## 위협 모델 경계 (이 게이트들이 막는 것과 막지 않는 것)

**막는 것: 습관과 우발로 감시가 조용히 꺼지는 것.** `|| true` 한 줄, `if:` 한 줄, 들여쓴 권한
블록, 오지 않는 날의 cron, 이름만 남은 호출 — 전부 **고장과 달리 조용하고** 리뷰에서 지나치기
쉬운 꼴이다. 그 부류를 정본 구조 등식과 fixture 거동으로 닫았다.

**막지 않는 것: 게이트와 대상을 같은 커밋에서 함께 고치는 저자.** 판정기의 `CANONICAL` 과
`pulse.yml` 을 같이 바꾸면(예: 둘 다 `pulse-run2.sh` 로) 이 게이트는 초록이고, 그때 가드는 여전히
옛 `tools/pulse-run.sh` 를 잰다 — 워크플로가 부르는 경로와 가드가 재는 경로는 리터럴 셋(정본의
`run` · 가드의 `cp` · 래퍼의 `RUNNER` 기본값)이 **우연히 같을 뿐 묶여 있지 않다**(verifier r3 L1 ·
code review r3 의 같은 지적). **그 방어는 리뷰다.** 같은 이유로 등재본·정책 파일을 게이트와 함께
옮기는 변경도 이 층이 막지 않는다.

이 경계를 문면으로 세우는 이유: 경계 밖 우회를 하나씩 수정으로 받으면 술어가 끝없이 늘고, 늘어난
술어는 **무엇을 막는지 아무도 말할 수 없는 상태**로 수렴한다. 이 문장 뒤로 경계 밖 우회는 수정이
아니라 **이 절의 참조**로 답한다.

## 게이트 (문자열이 아니라 구조로)

| 게이트 | 무엇을 닫는가 |
|---|---|
| 공개 DTO 칸 집합 등식 | 응답 꼴을 **열거로** 고정 — DTO 반사 ↔ OpenAPI 키 집합 ↔ 실제 왕복 본문 셋이 같다 |
| 공개 DTO 독립 | 17C DTO 가 칸을 늘려도 공개가 늘지 않는다(D-10) |
| `OPEN_ROUTES` 집합 등식 셋 | 허용 목록이 **셋**이 됐음을 한 자리에서만 늘린다 |
| 무인증 200 · 비-401 비-200 **두 집합** | 넷째 공개 자리가 조용히 들어오지 못한다(D-12) |
| 경로 변형 음성 대조 | 후행 슬래시·대소문자·`;a=b` 가 200 을 내지 않는다(정확 일치 fail-closed 재측정) |
| 공개 뿌리 형제 경로 | `/api/public/**` 아래 둘째 경로가 **자동으로 열리지 않는다** |
| 공개 경로 오류 본문 | 스택·SQL·host·테이블 이름 0 — 어휘 단언의 **양성 대조**를 먼저 보인다(실측 ⑩) |
| nginx 상한 실측 | 버스트 통과 · 429 · **다른 경로 무영향** · 감시 수요를 막지 않음(N7 의 형제) |
| container 스모크 probe | 무인증 200 이 **프록시를 지나** 실측된다 · 형제 경로 401 · 17C 경로 401 유지(실측 ⑥) |
| 밖 감시 술어 가드 | 가짜 응답 **열**(정상 · `STALE` · `NEVER_COLLECTED` · 칸 추가 · 어휘 밖 · **빈 배열** · 429 한 번 · 429 이어짐 · 5xx · 연결 실패) 앞의 종료 코드 + 바꿔치우는 음성 대조 |
| 워크플로 **정본 구조 등식** | 파싱한 문서 전체가 정본과 같다 — 키 하나·step 하나·값 한 글자가 달라도 어긋남이다. 최상위 키는 **토큰 철자**로 보고(`ON`·`yes` 는 다른 키다) 값이 열린 자리는 cron(최장 공백 ≤ 보장)과 checkout 핀의 꼴 둘뿐이다. 한 걸음 스크립트는 **존재 + 실행 비트**까지 |
| step-refs 게이트 범위 | 새 워크플로가 게이트 밖에 남지 않는다(실측 ⑧) |
| 문턱 유도 등식 | TLS `--min-days` 가 runbook 의 요구와 **같은 값**(손으로 적은 수 0) |
| 등재 장부 | 새 test 클래스 → `gate-tests.properties` **사전순 자리** · 새 배선·DTO → architecture-policy tier + 면제 계수 (**만드는 커밋에서 같이**) |

## 하네스 레인 변경

**없음.** 착수 시점에 쟀다 — `git log --oneline 6eab77750..HEAD -- CLAUDE.md .claude/` 가 **0 건**이다.
그래서 rollback 이 되돌리지 않는 하네스 경로가 없고, 이 커밋 시점에는 `base..HEAD` 의 커밋 집합이
곧 in_scope 경로의 변경이다. **라운드마다 다시 센다**(이 절은 상시다 — main 을 병합하면 그 병합이
들여온 변경 때문에 「range = in_scope」가 깨지고, 그때는 병합한 **고정 main 커밋** 이후로 센다).

## 후속 등재 (이 slice 에서 닫지 않는다 — 종결 PR 몫)

판정 둘이 **등재만** 으로 남긴 자리다(팀장 확정). 각 줄은 「무엇이 열려 있는가」와 「왜 지금
닫지 않는가」다.

- **vr r2 L2 — §9.7 표 등식이 `_die` 리터럴만 센다.** `_die` 를 거치지 않는 종료(`{ echo …; exit 9; }`)는
  표 등식을 통과한다. 거동 쪽은 가드가 (코드, 표지) 쌍으로 잡으므로 이중 방어가 있다.
- **cr r2 LOW-1 — `runs-on: [ubuntu-latest]` 배열 꼴을 거부한다.** 정본 등식이 **축어 한 꼴**을
  요구하므로 뜻이 같은 다른 표기는 붉는다. 지금은 그것이 설계다(정본이 한 자리이므로) — 배열 꼴을
  받으려면 정본 쪽을 집합으로 바꿔야 하고 그 선택은 종결 PR 에서 한다.
- **cr r2 LOW-3 — `MAX_GAP_HOURS = 6` 에 문면 등식이 없다.** 보장의 수가 코드 상수와 runbook·
  milestone 산문에 각각 있고 둘을 묶는 자리가 없다(`--min-days` 축에는 있다).
- **cr r2 LOW-5 — collation.** 이 라운드의 JSON 집합 등식이 양쪽을 jq 한 쪽 규칙으로 모아 **사실상
  닫혔다**(셸 `sort` 는 등재본을 읽는 자리에만 남는다). 남은 것은 그 자리의 `LC_ALL=C` 한 줄이다.
- **cr r3-3 — 한 걸음 경로의 사본 셋이 묶여 있지 않다.** 정본의 `run` · 가드의 `cp` · 래퍼의
  `RUNNER` 기본값이 같은 리터럴을 쓸 뿐이다. 「위협 모델 경계」 절이 그 한계를 사실로 들고,
  묶는 처방(가드가 정본의 `run` 에서 경로를 유도하거나 래퍼가 `RUNNER == CANONICAL.run` 을 단언)은
  종결 PR 의 선택이다.
- **cr r3-6 — 정본 등식이 YAML 앵커·별칭을 보지 못한다.** 파싱 결과가 같으면 통과한다. GitHub 이
  앵커를 어떻게 받는지 **사실 확인이 먼저**라 지금 고치지 않는다(확인 없이 거절하면 정당한 꼴을
  막는 거짓 붉음이 된다).
- **cr r2 LOW-8 — N10 셋째 열의 대기 루프가 첫 도달에서 멈춘다.** 늦게 쓰인 여섯째 줄을 놓칠 수
  있다. `prod-nginx-check.sh` 는 docker 판이 필요해 로컬에서 돌지 않는다(알려진 제한 6).

## 리뷰 경로

**되돌리기 어려운 경로다** — 인증 경계를 바꾼다(무인증 허용 목록 둘 → 셋, 그리고 실측 ⑪ 의
**첫 무인증 200**). `milestone-17.md` 「리뷰 경로」 절이 17M 을 그렇게 분류하고 **값 획득 축을
표로 세우라**고 요구한다. 통합 리뷰 + verifier 를 붙이고, 게이트·계약형이라 **구현 전 설계
검토**를 거쳤다(`_workspace/m17-17m/01_design-proposal.md` — 위협 모델 경계 · 우회 열 · 새 public
표면 전수와 값 획득 축 · 과잉·미달). `openapi/**` 를 바꾸므로 계약 게이트 절차도 함께 본다.

**레인 셋을 같은 판정 SHA 에 건다**(팀장 보정 2 · 운영자가 M17 에서 Codex 를 다시 쓰게 했다):
`verifier` ∥ `code-reviewer`(호출 시 `model: sonnet` 명시) ∥ Codex. 저작 레인은 자기 결과를
승인하지 않는다 — 이 셋 가운데 어느 것도 구현 대화를 받지 않는다. 판정 SHA 는 마지막 산출물
커밋에서 동결하고, 그 뒤 HEAD 가 움직이면 「그 SHA 로 검증이 도는가」를 먼저 확인한다.

## 계약 갱신 (라운드마다 갱신)

목록 밖 경로는 **기계로 찾는다** — `git diff --name-only <base>..<head>` 와 in_scope 한정 목록의
`comm -23` 이 빈 출력이어야 한다. 수정 라운드가 만드는 새 파일은 이 절에서 in_scope 와 대조해 갱신한다.

**갱신 1 (전건 뒤 · 2026-12-05).** `OperatorAuthenticationTest` · `ProductionAssemblyAuthAuditTest`
**둘을 더했다.** 사유: 무인증 전수 단언이 이 저장소에 **세 자리**인데 착수 계약은 한 자리
(`BrowserSessionAuthenticationTest`)만 셌다. 전건 `check` 가 나머지 둘을 붉혀 드러냈다 — 설계 검토
(2b)「새 public 표면 전수」를 **열거로** 세고 도출하지 않은 탓이다. 더한 것은 **같은 두 축**이고
새 표면이 아니다(열리는 경로 수는 그대로 하나). commands.md「변경한 게이트 술어」가 세 술어의 전·후를
적는다 — **verifier 표적**이다.

**갱신 2 (acceptance 중 · 2026-12-05).** `UnauthenticatedCensus.kt` **신설**을 더했다. 사유:
갱신 1 이 두 자리에 같은 꼴을 **베껴** 둬서 중복 래칫이 붉었다(`app` 132 → 133 · 한도 상향은
금지다). 꼴을 한 자리로 옮기고 두 자리는 호출만 한다 — 전수 자리 수는 그대로 **셋**이고(값은
조립이 다른 데 있다) 같아진 것은 그 조립들에 대고 묻는 **주장**이다. 베껴 두면 다음 공개 경로가
생기는 날 한 자리만 고쳐도 조용히 통과한다.

**갱신 3 (Codex r1 수정 라운드 · 2026-12-05).** 자리를 **열셋** 더했다. 수정 라운드의 처분 둘이 **새 표면**을 만들었고, 그것이 in_scope 밖 파일을 끌어왔다. 반복 사각이라
라운드 끝에서 `git diff --name-status <base>..HEAD` 와 위 목록을 대조해 갱신했다.

- **① 의 처분이 설정 키 하나를 만들었다**(`bidvector.public-freshness.enabled`). 그 키는 조립
  셋(`BidVectorApplication` · `HttpTestApplication` · 출하 조립 fixture)과 운영 compose 둘, 그리고
  그 리터럴을 단언하는 `tools/prod-env.sh` 에 닿는다. **값 획득 축 표에 올렸다**(아래).
- **②·⑧ 이 등식 자리를 둘 더 찾았다**: 허용 목록 집합 등식은 `BrowserSessionAuthenticationTest`
  하나가 아니라 `OpenApiSecurityContractTest` 와 **둘**이었고(milestone-15 의 문면이 그렇게 적고
  있었는데 17M 설계가 하나로 셌다 — 갱신 1 과 **같은 부류의 오산**이다), 406 본문 약속은 공개
  operation 하나가 아니라 **문서 셋 자리**였다.
- **신설 파일 둘**: `config/quality/public-freshness-branches.txt`(셸이 읽는 갈래 등재본) ·
  `tools/pulse-workflow-permissions.py`(YAML 블록 전수 추출). 앞은 `app/build.gradle.kts` 의
  `contractInput` 으로 test 입력이 됐다 — 선언하지 않으면 등식 test 가 UP-TO-DATE 로 건너뛴다.

**갱신 7 (수정 라운드 2 · 2026-12-06).** `tools/pulse-run.sh` **신설**을 더했다. 사유: verifier r2
H2r2 의 처방이 「셸 의미를 정규식으로 쫓지 말고 step 목록 전체를 정본 등식으로」이고, 그러려면
`run:` 본문의 **논리가 YAML 밖에** 있어야 한다. 워크플로는 그 스크립트를 부르는 한 줄이 되고,
거동은 가드가 fixture 로 잰다 — **층이 둘로 갈렸다**(꼴은 구조 등식, 거동은 fixture).

함께 움직인 자리: `.github/workflows/pulse.yml`(한 줄 step) · `tools/pulse-workflow-contract.py`
(축별 술어 → 정본 등식) · `tools/pulse-workflow-check.sh`(임계 축이 한 걸음 스크립트로 옮겨 갔고
변이가 24 로) · `tools/pulse-check-guard.sh`(한 걸음 여덟 경우 · 등재본 둘 · 개행 하나) ·
`tools/pulse-check.sh`(JSON 집합 등식 · `$PWD` 분기 제거 · 빈 등재본에서 닿을 수 없던 분기) ·
`openapi/**` 와 생성 TS(기본 꺼짐 한 문단) · `app/build.gradle.kts` 와 계약 test(system property
이름을 Spring prefix 밖으로). **전부 이미 in_scope 에 있던 자리**이고 새로 더한 것은 그 스크립트
하나다.

**갱신 6 (전건 뒤 · 2026-12-06).** `config/quality/duplication-ratchet.toml` 을 더했다. 사유:
가드의 (코드, 표지) 판정 꼬리를 `_case` 와 `_config_case` **두 자리에 베껴** 둬서 셸 중복 래칫이
5 → 6 으로 붉었다(`python3 tools/duplication-ratchet.py` — Gradle `qualityBaseline` 과 **다른 축**
이고, 값싼 묶음에 그 명령이 없어 전건에서야 드러났다). 짝의 **양쪽을 공유 자리**(`_verdict`)로
옮겨 5 로 되돌렸고, 같은 파일의 `app` 한도는 래칫이 알려 준 대로 **132 → 131** 로 내렸다(17M 이
전수 꼴을 `UnauthenticatedCensus` 한 자리로 모아 하나가 줄었다 — 내리지 않으면 그 한 칸이 다음
사본의 자리로 남는다). 한도를 **올린 자리는 없다**.

**갱신 5 (판정 셋 합류 라운드 · 2026-12-05).** 자리를 **둘** 더하고 **하나**를 지웠다.

- `tools/prod-guards-check.sh` **in_scope 로 넓혔다**(code review r1 #6). §9.7 이 운영자가 처방을
  고르는 종료 코드 표를 새로 세우는데 그 표와 술어의 집합을 맞대는 게이트가 없었고, **한 절 위
  §9.6 에는 정확히 그 게이트가 있다**. 후속 등재(OPEN) 대신 지금 세운 사유: 선례가 같은 파일
  같은 꼴이라 더하는 것이 **열 줄**이고, 등식 없는 표는 조용히 낡는데 이 slice 가 그 표류를 이미
  한 번 보여 줬다(§9.7 의 다른 수가 라운드에서 늘었는데 문면은 안 따라갔다). 그 파일은 17I·17D 도
  만지므로 **끝에 붙이지 않고 §9.6 블록 바로 뒤**에 자기 블록으로 넣었다(병합 충돌 면을 좁힌다).
- `tools/pulse-workflow-contract.py` **신설** · `tools/pulse-workflow-permissions.py` **삭제**.
  verifier H2 의 처방이 「열거를 늘리지 말고 구조로 판정」이므로, 블록 추출기 하나를 두고 그 위에
  텍스트 술어를 쌓는 꼴을 **버렸다** — 파서를 통과한 문서에 대고 묻는 모듈 하나가 그 자리를 대신
  한다. 파서 둘을 남기면 둘이 갈린다.
- in_scope 밖 자리 **0** 을 라운드 끝에서 기계로 확인했다(`git diff --name-only base..HEAD` ↔
  목록의 `comm -23`).

**갱신 4 (범위 판단 · 2026-12-05).** 406 본문 선언 **셋**을 함께 고쳤다. Codex ⑧ 은 **공개 operation 의** 406 을 지적했지만, 같은 거짓 선언이 문서에 **셋**이었다(둘은
17M 밖 operation 이다). 셋을 함께 고친 사유: ⓐ 고침은 operation 마다 네 줄 삭제이고 생성 TypeScript
재생성은 한 명령이다 ⓑ 둘을 남기면 문서 전체 등식(`OpenApiContractTest`)을 세울 수 없고, 그 자리에
예외 둘을 등재하면 **거짓 약속을 영구 등재**하는 꼴이 된다 ⓒ 거동 변화 0 이다 — 실제 406 은 전부터
본문이 없었고(`ResponseEntity<Void>`) `ProductionHttpSurfaceTest` 가 그것을 전수로 잰다. 바뀐 것은
**문서가 참이 됐다**는 것뿐이다. 생성 TypeScript 의 406 본문 타입을 참조하는 web 코드는 0 이다.
