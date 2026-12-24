# M6/6E 운영 runbook — 기동·설정 · 관리 표면 · incident · model rollback · dry-run/probe (초안 2026-10-07)

이 문서는 **오늘 이 저장소로 운영자가 할 수 있는 것과 할 수 없는 것**을 적는다. 없는 경로를 약속하지
않는다 — 절차의 모든 명령은 저장소에 실재하는 진입점이고, 할 수 없는 것은 「할 수 없다」로 적는다.

**선행 문서 둘을 대신하지 않는다** — 백업·복원·마이그레이션 되돌림은 `docs/runbook/m6-6b2-backup-restore.md`,
실 KONEPS 표본 수집은 `docs/runbook/m6-6g-real-collection.md` 가 정본이다. 이 문서는 그 둘이 다루지 않는
축(기동 설정 전수 · 관리 표면 · incident 처방 · model rollback · dry-run)만 쓴다.

**이 문서가 약속하지 않는 것**(결정 대기): metric/SLO 임계값 · 구조화 로그·trace·대시보드 ·
이미지 서명·레지스트리 push · 판정·투찰 기록 표 · 실 알림 발송 · RBAC·TLS·네트워크 배치.

이 목록에서 **둘이 빠졌고, 각자 다른 slice 가 들였다** — **커넥션 풀**은 6E-2a 가(§2.6 이 그 상수·전제·
세션 질의를 든다. 남은 것은 「값이 설정 키가 아니다」로 §6 제한 5), **이미지 SBOM·CVE 스캔**은 6E-2b 가
(§8). 병합 트리에서 둘 다 참이라 둘 다 뺀다.

**「TLS·네트워크 배치」는 절반만 빠진다**(M7/7F-local, §9) — 들어온 것은 **로컬 패키징**이다: web 정적
이미지 · 리버스 프록시 한 자리 · 프록시가 실행 시 발급하는 로컬 TLS. **운영 TLS 는 그대로 약속 밖**이다
(실 도메인·공개 DNS·인증서 수명·갱신은 7F 본편의 운영자 승인 사항). RBAC 도 그대로 약속 밖이다.

---

## 1. 기동과 설정

### 1.1 설정이 사는 자리 — 설정 파일이 없다

이 앱에는 `application.yml`·`application.properties` 가 **없다**(저장소 전체 0개). Spring 설정은
**조립 근이 프로그램적으로 못박는다** — `app/src/main/kotlin/bidvector/app/BidVectorApplication.kt` 의
`PRODUCTION_DISPATCH_PROPERTIES`·`PRODUCTION_MANAGEMENT_PROPERTIES` 와
`app/src/main/kotlin/bidvector/app/ManagementSurface.kt` 의 `MANAGEMENT_SURFACE_LOCK` 이다.
배포가 주는 값은 **환경변수 또는 명령행 인자**뿐이고, 그 가운데 관리 표면에 닿는 것은 §2 의 두 키만
허용된다. logback·log4j2 설정 파일도 없다 — 로그 출력은 Boot 기본 패턴이다.

### 1.2 `@ConfigurationProperties` prefix 전수 — 17

**한 행이 한 prefix 다**(행 수 = 위 수). prefix 하나에 바인딩 클래스가 둘이면 조건이 갈릴 수 있고,
그 차이는 조건 열이 든다 — 행을 쪼개면 행 수로 세는 길이 막힌다.

| prefix | 바인딩 클래스 | 모드와 무관하게 필수인가 |
|---|---|---|
| `operator.credential` | `OperatorCredentialProperties` | **항상 필수** — 조립 근이 모드와 무관하게 바인딩한다 |
| `bidvector.persistence` | `PersistenceProperties` | **항상 필수** |
| `bidvector.release` | `ReleaseProperties` | **항상 필수**(M9/OPS-10 — `sha`, 기본값 없음). 조립에 조건이 없다: 어느 모드로 뜨든 행을 쓰는 경로가 있으므로 전부 이 값을 요구한다 |
| `bidvector.evaluation` | `EvaluationProperties` | **항상 필수**(`candidate-cap`; 수집 모드에서도 부팅 요건). 같은 prefix 의 run 당 계정 상한 둘은 **기본값이 있다**(§1.4) — 상한은 「주지 않으면 무제한」이 되면 안 되는 값이라 기본값 자리를 비우지 않았다 |
| `bidvector.access` | `AccessCookieProperties` | 기본값이 있어 **주지 않아도 뜬다**(§2 참조) |
| `bidvector.notification` | `NotificationChannelProperties`(· `TelegramChannelProperties`) | **relay 를 켤 때만** 바인딩된다(`RelayWiring` 이 그 자리를 든 유일한 곳이다). 전부 기본값 — 채널 설정이 없으면 그 채널이 비활성이다(M9/STR12) |
| `bidvector.evaluation.commit` | `EvaluationCommitProperties` | 평가 커밋 러너를 켤 때만 |
| `bidvector.collection` | `CollectionProperties` | 공고 목록 갈래를 켤 때만 |
| `bidvector.koneps` | `KonepsEndpointProperties` · `KonepsCredentialProperties` | **타입마다 다르다** — credential(서비스 키)은 수집 갈래 **셋**(공고 목록·개찰·낙찰) 전부가 쥐고, endpoint 는 **공고 목록·개찰 둘**뿐이다. 낙찰 갈래는 자기 `koneps.award` 를 쓰므로 §1.4 의 이 prefix 의 endpoint leaf 는 낙찰 갈래에 해당하지 않는다 |
| `bidvector.koneps.opening` | `KonepsOpeningEndpointProperties` | 개찰 갈래를 켤 때 |
| `bidvector.koneps.award` | `KonepsAwardEndpointProperties` | 낙찰 갈래를 켤 때 |
| `bidvector.opening-collection` | `OpeningCollectionProperties` | 개찰 갈래를 켤 때만 |
| `bidvector.opening-promote` | `OpeningPromotionProperties` | 승격 러너를 켤 때만 |
| `bidvector.award-collection` | `AwardCollectionProperties` | 낙찰 갈래를 켤 때만 |
| `bidvector.snapshot-extract` | `SnapshotExtractionProperties` | 스냅숏 추출을 켤 때만 |
| `bidvector.relay` | `RelayProperties` | relay 를 켤 때만 |
| `bidvector.account` | `AccountCommandProperties` | 계정 명령을 켤 때만 |

**이 수와 표는 `@ConfigurationProperties(prefix = …)` 선언에서 기계로 뽑는다** — 2026-11-11 에 일곱이
밀려 있었다(릴리스·접속 쿠키·알림 채널·낙찰 둘·승격·계정). 그 등식을 지키는 술어가 아직 없고, 세우는
일이 `OPEN-M9-REQUIRED-KEY-ENTRYPOINT-CENSUS`(capability map)다. `bidvector.notification-sweep` 은
이 표에 없다 — 스위치 하나뿐이고 바인딩할 타입이 없다(§1.3).

### 1.3 러너 스위치 — `mode=once` 아홉 + 어휘가 다른 하나

러너는 **전부 기본 꺼짐**이고 `@ConditionalOnProperty(name = ["mode"], havingValue = "once")` 하나로만
켜진다. 한 프로세스에 둘 이상을 켜면 **기동하지 않는다**(`OneShotRunnerGuard` — 임의의
`ApplicationRunner` 둘이면 거부).

| 키 | 켜지는 것 |
|---|---|
| `bidvector.collection.mode=once` | 공고 목록 수집 |
| `bidvector.opening-collection.mode=once` | 개찰 수집(축 다섯) |
| `bidvector.opening-promote.mode=once` | 개찰 결과 canonical 승격(M7/7C⑤-0 — 절차는 `m9-award-collection.md` §4) |
| `bidvector.award-collection.mode=once` | 낙찰 목록 수집(M9/award-ingest — 절차는 `m9-award-collection.md`) |
| `bidvector.snapshot-extract.mode=once` | 스냅숏 추출 |
| `bidvector.evaluation.mode=once` | 평가 커밋(outbox 기록) |
| `bidvector.relay.mode=once` | 알림 relay |
| `bidvector.notification-sweep.mode=once` | 알림함 훑기(M7/7C③-b — 절차는 `m7-7c3b-notification-sweep.md`) |
| `bidvector.retention.mode=once` | 보존 파기·PII 마스킹(M6/6B-3 — 절차는 `m6-6b3-retention.md`) |
| `bidvector.account.mode=<어휘>` | 운영자 계정 명령(M7/7D — 절차는 `m7-7f-production.md`). **이 하나만 `once` 가 아니다** — 어휘가 명령 종류를 고르므로 `havingValue` 없이 「값이 있으면 켜짐」이다 |

**이 표를 지키는 술어는 없다.** 러너가 늘 때 함께 오지 않으면 조용히 낡는다 — 그 등식을 게이트로
세우는 일이 `OPEN-M9-REQUIRED-KEY-ENTRYPOINT-CENSUS`(capability map)다. 2026-11-11 에 네 줄이
밀려 있었고(승격·낙찰·알림 훑기·계정) 이 라운드에서 코드와 대조해 채웠다.

러너를 하나도 켜지 않으면 **HTTP 표면만 뜬다**(운영자 API). 러너를 켤 때는 6G runbook §2 의 관례대로
`SPRING_MAIN_WEB_APPLICATION_TYPE=none` 으로 HTTP 표면을 끈다.

### 1.4 설정 키 전수 (prefix 별 leaf)

자격 값(`operator.credential.value` · `bidvector.persistence.credential` ·
`bidvector.koneps.service-key`)은 **환경변수로만** 주고 명령행 인자·로그·transcript 에 남기지 않는다
(6G runbook §1-5 의 키 취급 절차와 같은 형태). 세 자격 타입의 `toString` 은 원문을 내지 않는다.

| prefix | leaf 키 |
|---|---|
| `operator.credential` | `value` |
| `bidvector.persistence` | `jdbc-url` · `username` · `credential` |
| `bidvector.access` | `cookie-secure` (기본 `true`) |
| `bidvector.notification` | `site-base-url` · `telegram.{bot-credential,chat-id,route-key,base-url,connect-timeout,response-timeout}` — `telegram.bot-credential` 은 **위 문단의 자격 값과 같은 취급**이다 |
| `bidvector.evaluation` | `candidate-cap` · `mode` · `max-accounts-per-run` (기본 `50`) · `max-consecutive-account-failures` (기본 `3`) — 뒤 둘은 **run 당 계정 상한**(M15/15B, `OPEN-M15-EVAL-COST-PER-ACCOUNT`)이고 읽는 법은 §3.4 다. 상한 밖은 **KST 달력일마다 한 칸씩 회전**하므로 run 사이의 최대 간격 `g` 가 `상한-1` 일 이하이면 `K-상한+g` 달력일에 전원이 한 번씩 돈다 — 처방된 매 달력일 timer 는 `g=1` 이라 `K-상한+1` 이고, **평일만 거는 timer 는 `g=3` 이라 그만큼 는다**(§3.4 의 인용 블록 — 보폭이 1 인 사유와 그 교환). 둘 다 **1 미만이면 기동 실패**(0 은 「아무도 평가하지 않는다」라 상한이 아니다) |
| `bidvector.evaluation.commit` | `current-active-bids` |
| `bidvector.collection` | `mode` · `from` · `to` · `categories` · `calls-per-day` · `calls-total` · `run-state-dir` |
| `bidvector.koneps` | `base-url` · `service-key` · `operations.<업종>.path` · `operations.<업종>.division` |
| `bidvector.koneps.opening` | `scsbid-base-url` · `opening-complete-path` · `bid-price-formula-a-path` · `rows-per-page` · `operations.<업종>.{opening-result-list-path,reserve-price-detail-path,base-amount-path,division}` |
| `bidvector.opening-collection` | `mode` · `from` · `to` · `categories` · `sampling-seed` · `sample-size` · `calls-per-day` · `calls-total` · `run-state-dir` |
| `bidvector.award-collection` | `mode` · `from` · `to` · `categories` · `calls-per-day` · `calls-total` · `run-state-dir` — 낙찰 목록 일회 수집(M9/award-ingest, 절차는 `m9-award-collection.md`). **`from`/`to` 는 개찰일**이고 한 실행의 창은 60일 이하다 |
| `bidvector.koneps.award` | `scsbid-base-url` · `operations.<업종>` · `rows-per-page` |
| `bidvector.release` | `sha` — **모드와 무관하게 필수**(M9/OPS-10). 이 프로세스가 쓰는 실행 행에 찍히는 릴리스 식별자이고 기본값이 없다(없으면 기동 실패). 앞 판의 갈래별 키 **셋**을 대체한다 — `bidvector.collection.release-sha` · `bidvector.opening-collection.release-sha` · `bidvector.award-collection.release-sha`. 셋 다 기본값 `unversioned` 를 가졌고(「모름」을 지어낸 값으로 적는 형태) 서버 프로세스는 자기 키가 아예 없었다 — 한 호스트에서 서로 다른 값이 적힐 수 있는 형태 자체를 없앴다 |
| `bidvector.opening-promote` | `mode` · `run-state-dir` · `reference-date` |
| `bidvector.snapshot-extract` | `mode` · `from` · `to` · `output-dir` · `snapshot-id` · `run-state-dir` |
| `bidvector.relay` | `mode` · `environment` · `owner` · `channel` · `claim-limit` |
| `bidvector.notification-sweep` | `mode` — 스위치 하나뿐이다(설정 타입이 없다) |
| `bidvector.retention` | `mode` |
| `bidvector.account` | `mode` · `login` · `initial-value` — 마지막 하나가 비밀 문구이고 **그 값은 위 문단의 자격 값과 같은 취급**이다(환경변수로만, 명령행·로그·transcript 금지). 키 **이름**은 스캔 어휘를 피해 고른 것이라 적어도 되고(그 사유는 그 타입 KDoc 이 든다), 적지 않으면 이 표가 그 prefix 의 정본이 아니게 된다. 절차는 `m7-7f-production.md` |

### 1.5 설정이 **기동을 거부하는** 조합 — 값을 지어내지 않는다

운영자가 보게 될 거부는 거의 전부 이 목록이다. 거부는 **실행 도중이 아니라 기동 시점**에 일어난다.

| 거부 | 어디서 |
|---|---|
| **릴리스 식별자(`bidvector.release.sha`)가 없거나 비었다** | `ReleaseWiring` — **조건 없는 조립**이라 러너를 하나도 켜지 않아도 거부된다. §1.2 의 「항상 필수」가 이 자리다(`candidate-cap` 과 같은 모양) |
| 러너 **둘 이상**을 함께 켰다 | `OneShotRunnerGuard` — 모드 이름이 아니라 **`ApplicationRunner` 빈 수 ≤ 1** 을 본다. 그래서 수집·개찰·낙찰·승격·추출·평가커밋·relay·훑기·보존·계정 **어느 조합이든** 이 하나가 막는다(먼저 끝난 러너가 JVM 을 끝내 나머지가 돌지 않기 때문이다) |
| 수집 모드 둘(`collection`·`opening-collection`)을 함께 켰다 | **관문이 둘이다** — 위 러너 수 관문과, 두 배선이 **각자 등록하는 공유 타입 셋**(실행 상태·호출 상한 원장·조회 범위)이 둘씩 되어 생기는 **주입의 모호함**이다(`CollectionWiringTest` 가 그 사유를 타입으로 잡는다). **`CollectionWiring` 자신에는 이 검사가 없다** — 앞 판이 그렇게 적었던 자리다 |
| 러너는 켜졌는데 KONEPS 서비스 키가 없거나 비었다 | `CollectionWiring`·`OpeningCollectionWiring`·`AwardCollectionWiring` |
| KONEPS base URL 이 평문 `http` 로 **외부** 호스트를 가리킨다(loopback mock 은 허용) | 같은 자리 — 서비스 키가 쿼리로 나간다 |
| 조회 범위가 상한 초과·미래·역전 — 공고 목록 **31일**, 개찰 **120일**, **낙찰 60일**(개찰일 축) | 같은 자리(`SPAN_TOO_LONG`) — 상한은 갈래마다 **자기 정책**이 정한다 |
| 업종이 표에 없다 · 빈 목록 · 중복 · 대분류 누락·어휘 밖 · 빈 경로 | 같은 자리 |
| 낙찰 갈래의 **기본값 없는 값 여섯**(개찰일 창 둘 · 업종 · 호출 상한 둘 · 실행 상태)이 없다 | `AwardCollectionProperties` 생성자 바인딩 — 코드가 안전한 기본값을 지어내지 않는다 |
| `bidvector.koneps.award.rows-per-page` 가 `1..게이트웨이 상한` 밖이다 · `operations` 가 비었거나 경로가 비었다 | `KonepsAwardEndpointProperties` 의 `init` |
| `bidvector.account.login` 또는 `initial-value` 가 **공백**이다 | `AccountCommandProperties` 의 `init` |
| 호출 상한·표본 정책(seed·층당 목표)이 없다 | `OpeningCollectionWiring` — 기본값을 지어내지 않는다 |
| 총 상한이 일 상한보다 작다 | 같은 자리 |
| 실행 상태 디렉터리가 없거나 **저장소 안**이다 | 같은 자리 |
| 스냅숏 출력 경로가 없다 | `SnapshotExtractionWiring` |
| `bidvector.evaluation.candidate-cap` 이 없다 | **`EvaluationWiring`**(조건 없이 등록되는 `@ConfigurationProperties` 생성자 바인딩이 실패한다) — 러너를 하나도 켜지 않아도 거부된다. §1.2 의 「항상 필수」가 이 자리다 |
| `bidvector.evaluation.commit.current-active-bids` 가 없거나 음수다 | `EvaluationCommitWiring` — 0 을 지어내지 않는다 |
| 저장된 전략에 여력 상한(`max_active_bids`)이 없다 | `EvaluationCommitWiring`(러너 조립 시점) · HTTP dry-run 은 거부가 아니라 409 다(§5.3) |
| relay `environment` 가 없거나 어휘 밖이다 | `RelayWiring` — 기본값 없음 |
| relay `owner` 가 공백이거나 `claim-limit` 이 0 이다 | 같은 자리 |
| relay 환경의 정책 모드가 `Live` 다 | `RelayBootDecision` — §5.2 |
| 관리 포트가 없다 · API 포트와 같다 · 꺼져 있다 | `ManagementSurfaceLock` — §2 |
| `MANAGEMENT_*`·`SPRING_JMX_*` 등 §2 의 거부 대상 키를 환경이 정했다 | 같은 자리 |

기동 실패 출력에 `RUN_STATE_FORMAT_MISSING|MISMATCHED|LEGACY_LINE` 이 보이면 실행 상태 디렉터리가 **옛
형식**이다 — 고치지 말고 보고한다(6G runbook §2 와 같은 처분).

### 1.6 오늘 관측할 수 있는 것 — 이것이 전부다

production metric 계측은 **0**이고 구조화 로그·trace·대시보드도 없다(6E-2). 운영자가 쓸 수 있는 관측
창구는 넷뿐이다.

1. **프로세스 종료 코드** — §3 의 표.
2. **러너 로그의 마침 줄** — 계수와 열거값만 싣는다(공고명·기관명·키·예외 메시지 없음).
3. **관리 포트의 health 셋** — §2.2.
4. **DB 직접 질의** — outbox 상태 분포·수집 회계 행·감사 행. 임계 판정은 운영자가 눈으로 한다.

---

## 2. 관리 표면 — 잠금 · 거부 · 포트 노출

### 2.1 잠금이 고정하는 키 — 환경이 넓힐 수 없다

`MANAGEMENT_SURFACE_LOCK` 이 초기화자 단계에서 아래 키들을 못박는다. **노출되는 actuator endpoint 는
`health` 하나**다.

| 키 | 값 |
|---|---|
| `management.endpoints.web.base-path` | `/actuator` |
| `management.endpoints.web.exposure.include` | `health` |
| `management.endpoints.web.exposure.exclude` | (빈 문자열) |
| `management.endpoints.web.discovery.enabled` | `false` |
| `management.endpoint.health.show-details` | `never` |
| `management.endpoint.health.show-components` | `never` |
| `management.endpoint.health.probes.enabled` | `true` |
| `management.endpoint.health.group.liveness.include` | `livenessState` |
| `management.endpoint.health.group.readiness.include` | `readinessState,db` |
| `spring.jmx.enabled` | `false` |

위 표는 10 행이고 `MANAGEMENT_SURFACE_LOCK` 의 키 수도 **10** 이다(§7 의 등식 명령이 그 수를 센다).

### 2.2 배치가 정할 수 있는 키는 **둘**뿐

`MANAGEMENT_SURFACE_DEPLOYMENT_KEYS` = `management.server.port` · `management.server.address`.
기본 관리 포트는 `8081`(`PRODUCTION_MANAGEMENT_PROPERTIES`)이고 환경이 덮을 수 있다.
`management.server.address` 는 표면을 **좁히기만** 한다.

프로브 셋(관리 포트에서만 응답):

| 경로 | 기대 |
|---|---|
| `/actuator/health/liveness` | 200 · 본문 키 `status` 하나 · `UP` |
| `/actuator/health/readiness` | 200 · 본문 키 `status` 하나 · `UP` |
| `/actuator/health` | 200 · 본문 키 `groups,status` · 그룹 이름 `liveness,readiness` |
| `/actuator/health/db` 를 포함한 그 밖의 `/actuator/**` | **404** |
| `/error` | 200 · 본문 키 `error,status,timestamp` 셋 고정 |
| 비 GET 요청 | 405 |

**DB 가 사라지면 `readiness` 는 DOWN 이고 `liveness` 는 UP 을 유지한다** — 재기동이 답이 아니라는 신호다.

### 2.3 거부 대상 이름공간 **넷** — 키 열거가 아니다

`MANAGEMENT_SURFACE_GOVERNED_PREFIXES` = `management` · `spring.jmx` ·
`server.servlet.context-parameters` · `spring.web.error`. 이 접두사 아래의 키를 §2.2 의 두 키를 빼고
환경·명령행·`SPRING_APPLICATION_JSON`·평탄화 JSON·대괄호 색인 **어느 형태로든** 주면 기동이 거부된다.

**k8s 를 쓸 때 주의** — `management` 라는 이름의 Service 를 같은 이름공간에 두면 kubelet 이 주입하는
service link 환경변수(`MANAGEMENT_SERVICE_HOST` 계열)가 **거부 대상에 걸려 Pod 이 뜨지 않는다**. Service
이름을 바꾸거나 `enableServiceLinks: false` 로 둔다.

거부는 두 자리에서 돈다 — 초기화자(빠른 실패)와 `ContextRefreshedEvent` 뒤의 재검사(주 잠금). 늦게
실체가 채워지는 property source 도 **readiness 가 수락을 알리기 전에** 걸린다.

**거부 문면은 값을 싣지 않는다** — 키 정규형과 소스 **표지**(상수 이름이거나 `other`)만 나온다. 「무슨
값을 줬길래」는 문면에 없다. 운영자는 키 이름으로 찾는다.

### 2.4 관리 포트의 네트워크 노출은 **배치가 진다** (`OPEN-6A2A-MGMT-PORT-EXPOSURE`)

앱이 할 수 있는 것은 `management.server.address` 로 바인딩 주소를 좁히는 것까지다. 그 포트를
방화벽·NetworkPolicy·Service 로 **가두는 것은 배치 환경의 몫**이고 앱이 강제할 수단이 없다. 운영 반입
체크리스트에 그 항목을 둔다.

컨테이너 환경의 실측 형태(CI `container` job 과 같다): API 포트는 **루프백에만** publish 하고 관리
포트는 **publish 하지 않는다**. 관리 포트 검사는 컨테이너 **안에서** 묻는다.

### 2.5 audit fail-closed 의 가용성 대가 (D-6A1-17)

운영자 API 의 모든 요청은 **감사 행 insert 가 성공해야** 실제 응답을 내보낸다. 그래서
**감사 저장소 장애는 읽기 endpoint 의 가용성을 죽인다** — 고정 500 `ErrorBody`(+correlation id)만 나간다.
이것은 결함이 아니라 선택된 교환이다(증적 없는 응답을 내지 않는다).

| 증상 | 읽는 법 | 처방 |
|---|---|---|
| 모든 API 요청이 500 인데 `readiness` 는 UP | DB 는 살아 있고 감사 쓰기만 실패 | 감사 표의 쓰기 권한·공간·제약을 본다. 앱 재기동은 답이 아니다 |
| `readiness` 가 DOWN | DB 연결 자체가 끊김 | DB 를 먼저 살린다 |

### 2.6 커넥션 풀과 접속 역할 (M6/6E-2a — `OPEN-6A1-CONNECTION-POOL` 처분)

런타임 `DataSource` 는 **HikariCP 풀 하나**이고, 그 풀이 만드는 **물리 연결마다**
`SET ROLE bidvector_app` 이 돈다 — 앱이 DB 에 하는 모든 일은 그 최소 권한 역할의 GRANT 안에서만
된다(§3.6). migration 은 그 역할의 권한 밖(`flyway_schema_history` 쓰기·DDL)이라 **풀을 지나지
않는다**: 기동 시 소유자 자격으로 비풀링 연결을 하나 만들어 migrate 하고 바로 닫는다. 그래서
기동 순서는 **migrate → 풀**이다. 순서를 어기면 **빈 DB 기동에서** 역할이 아직 없어 첫 연결 초기화가
실패한다 — 이미 마이그레이션이 한 번 돈 DB 에서는 순서를 뒤집어도 아무것도 실패하지 않는다. 그 축을
잠그는 것은 빈 DB 로 출하 조립을 띄우는 test 다.

| 값 | 오늘 | 왜 이 값인가 |
|---|---|---|
| 최대 크기 | 10 | 하한은 **2** — relay 가 세션 advisory lock 으로 연결 하나를 본문 내내 쥐므로 작업 연결이 따로 나와야 한다(1 이면 자기 자신을 기다린다). 10 은 Hikari 기본값이고 단일 운영자·일회성 러너에 여유가 있다 |
| 연결 대여 제한 시간 | 10초 | 기본 30초는 한 요청이 그만큼 산다 |
| 기동 시 첫 연결 실패 | **즉시 기동 실패** — 단 이 약속은 **라이브러리 기본 거동**에 얹혀 있다 | 빈 풀로 뜨면 readiness 가 UP 인 채 모든 요청이 죽는다. 우리 상수(`1ms`)가 HikariCP 의 기본값과 **같아서**, 그 상수를 지워도 거동이 바뀌지 않고 따라서 **어떤 test 도 이 한 줄을 잠그지 못한다**(evidence 변이표에 사실로 등재). 라이브러리 기본값이 바뀌는 판올림에서 조용히 함께 바뀔 수 있다 |
| 유휴 연결 | **상시 최대 크기만큼**(실측 10) | `minimumIdle` 을 따로 두지 않아 Hikari 기본(= 최대 크기)이다. 웹 앱과 일회성 러너가 겹치면 DB 쪽 세션은 그 **배수**가 된다 — 값 결정은 운영 실측(M7) |
| 연결 초기화 SQL | `SET ROLE bidvector_app` | 물리 연결마다 1회. 풀 반납은 역할을 되돌리지 않는다 |
| `application_name` | 앱 `bidvector-app` · migration `bidvector-migration` | `pg_stat_activity` 에서 둘을 가른다 |

**설정 키가 아니다.** 위 표의 값들은 코드 상수이고 환경변수·명령행으로 바꿀 수 없다 — 바꾸려면 코드를
고쳐 재배포한다(운영 실측이 값을 요구하면 그때 설정 키로 올린다). 새 필수 환경변수는 **0** 이고
compose·CI 는 그대로다.

**다만 표에 없는 값은 JVM 시스템 속성으로 들어온다.** Hikari 설정 객체의 무인자 생성자는
`-Dhikaricp.configurationFile` 이 가리키는 파일을 읽는다(바이트코드 확인). 위 표의 값은 코드가 명시
설정하므로 그 파일이 이기지 못하지만, **표에 없는 값**(연결 검사 질의·수명·유휴 하한 등)은 그 경로로
바뀐다 — 예컨대 연결 검사 질의를 `RESET ROLE` 로 두면 대여 검사가 역할을 되돌린다. 이 경로는 JVM 옵션을
심을 수 있는 쪽, 즉 **프로세스·환경 장악**이라 §3.6 의 위협 경계 밖이다. 운영 배치에서 **그 시스템 속성을
두지 않는다**.

**전제 — 접속 사용자가 `bidvector_app` 의 멤버이거나 superuser 여야 `SET ROLE` 이 선다.** 출하 배포
모양(compose · CI `container` job)에서 접속 사용자는 DB 를 소유한 superuser 다. 그 전제가 깨지면
기동이 첫 연결 초기화에서 실패한다(조용히 소유자 권한으로 도는 일은 없다) — **그 「실패한다」가 위
표의 「기동 시 첫 연결 실패」 줄에 기대고 있다**. migrate 는 소유자 자격으로 성공하므로, 역할 전환만
실패하는 환경에서 「기동 실패」와 「떴지만 모든 요청이 대여 제한 시간 뒤 실패」를 가르는 것은 그 한
값뿐이다.

세션을 보는 법:

```
select application_name, count(*) from pg_stat_activity where datname = current_database() group by 1 order by 1;
```

기동이 끝난 뒤 `bidvector-migration` 행은 **없어야** 한다 — 있으면 migration 연결이 닫히지 않은 것이다.
`bidvector-app` 행 수가 최대 크기를 **넘지 않는데도** 요청이 전부 대여 제한 시간 뒤 실패한다면 아래
누출을 의심한다.

**풀이 연결 누출의 결과를 바꿨다** (`OPEN-6E2A-TX-BOUNDARY-LEAK-UNDER-POOL`). 트랜잭션 경계가 연결을
돌려주지 못하는 경로가 둘 있다 — 연결을 얻은 직후의 설정이 던지는 자리와, 정리 구간의 첫 줄(rollback)이
던져 뒤의 반납이 실행되지 않는 자리다. 앞 판(비풀링)에서 그것은 **소켓 하나를 흘리는 일**이었고 다음
호출은 새 연결을 받았다. 지금은 **상한 10 인 풀의 한 자리**가 영구히 대여 중으로 남는다 — 누적되면 모든
요청이 대여 제한 시간 뒤 실패하고, 같은 자리에서 스레드 로컬도 비워지지 않아 그 워커 스레드의 다음
트랜잭션은 「중첩 호출」로 영구히 실패한다. **연결 단절로 인한 실패는 풀이 그 연결을 폐기해 자리를
회수**하므로 남는 것은 그 밖의 드문 오류이고, 그래서 확률은 낮다. 다만 **일어나면 조용하고 영구적**이고
오늘 그것을 보는 수단이 없다(누출 탐지 임계값을 두지 않았다 — 임대 연결을 본문 내내 쥐는 relay 때문에
그 임계값의 근거가 따로 필요하다). 증상이 보이면 **앱을 재기동**하는 것이 오늘의 유일한 회수 수단이다.

**adapters 의 저장소 test 는 역할 밖에서 돈다** (`OPEN-6E2A-ADAPTER-TESTS-RUN-AS-OWNER`). production SQL
이 사는 모듈의 test 하네스가 컨테이너 소유자 자격으로 돌기 때문에, **GRANT 가 빠진 새 경로는 CI 가 전부
초록인 채 출하될 수 있다** — 오늘 역할 아래에서 production SQL 이 도는 자리는 app 모듈의 E2E 가 지나는
경로뿐이다. 오늘의 GRANT 전수 대조는 깨끗하고(코드 리뷰), 검증 레인이 그 하네스를 역할 풀로 **재구성해
전 suite 를 돌린 실측도 깨끗하다**(902 중 실패 10, **production 경로 0** — 실패는 스키마 메타 질의와
fixture 의 DDL 뿐). 남는 것은 구조적 사각이고, 새 표·새 DML 을 더하는 slice 가 그 사각을 그대로 받는다.

---

## 3. incident 절차 — 종료 코드로 읽는다

### 3.1 먼저 보는 것

1. **종료 코드**(§3.2~§3.4, 보존 러너는 `m6-6b3-retention.md` §3, 낙찰 목록 갈래는
   `m9-award-collection.md` §3). 0 이 아니면 그 값이 처방을 정한다.
2. **마침 줄** — 러너는 끝에 계수를 실은 한 줄을 남긴다. 그 줄의 계수가 무엇이 일어났는지 말한다.
3. **사유 토큰**(§3.5). 실패 줄에는 예외 메시지·SQL 상세·접속 문자열이 **없다** — 클래스 이름과
   SQLSTATE 5자리까지다.
4. **DB 질의** — outbox 상태 분포, 수집 회계 행.

### 3.2 알림 relay — `RelayExitCode` 다섯

| 코드 | 이름 | 뜻 | 처방 |
|---|---|---|---|
| 0 | `COMPLETE` | 집은 행 전부가 종단에 닿았다(일부 전달 뒤 개별 거부·격리는 정상 처분이라 0 이다) | 없음 |
| 1 | `FAILED` | 실행 자체가 실패했다. **임대를 도중에 잃은 run 도 이 값**이다 | 사유 토큰을 읽는다. 임대 상실이면 배타성이 깨진 것이니 **relay 프로세스가 둘 도는지** 본다(`--owner` 와 무관하다 — 임대 키는 **소비자 종류 단위**다) |
| 2 | `INCOMPLETE` | 셋 중 하나 — (a) 사유 불명으로 격리된 행이 있다(미지 payload) (b) **고아를 하나라도 태웠다** (c) 발송이 한 번도 성공하지 않았고 종단 실패가 있다 | (b) 가 가장 센 신호다 — §3.6 |
| 3 | `LEASE_BUSY` | 임대를 못 쥐었다. claim 0·격리 0 | **기다리면 풀린다.** cron 이면 다음 tick 에 재시도. 고치지 않는다 |
| 4 | `ENV_SUPPRESSED` | 정책표가 이 환경에 붙인 모드가 `Live` 가 아니라 억제됐다. claim 0, 행은 `PENDING` 보존 | **설정을 고쳐야 풀린다** — §5.1 의 사상표를 본다. 기다려도 바뀌지 않는다 |

`LEASE_BUSY`(3)와 `ENV_SUPPRESSED`(4)를 **한 값으로 접지 않는다** — 하나는 기다리면 풀리고 하나는
영영 풀리지 않는다.

**운영 래퍼가 이 둘을 다른 수로 낸다**(M15/15Q — `tools/prod-notification-relay.sh`). 이 표는 **러너
자신의** 코드이고 바뀌지 않았다. 다만 운영 스택에서 러너를 거는 래퍼는 `3` 을 자기 전제 실패에,
`4` 를 잠금 경합의 미룸에 이미 쓴다(훑기 선례, `m7-7f-production.md` §9.4) — 그대로 두면 **뜻이 정확히
반대인 둘**이 같은 수로 만나고 systemd 의 실패 경보가 거꾸로 운다. 그래서 래퍼는 러너의 `3` 을 **`5`**
로, `4` 를 **`6`** 으로 옮기고 옮겼다는 사실을 journal 줄로 남긴다. **journal 에서 종료 코드를 읽을
때는 그 run 이 러너인지 래퍼인지 먼저 본다** — 래퍼의 사상표는 `m7-7f-production.md` §13.3 이다.

**relay 에서 `5`·`6`·`7` 은 래퍼의 것이다**(M15/15R). 래퍼의 끝 `case` 는 이 표의 다섯을 **이름으로**
받고 그 밖을 `7` 로 낸다 — 모르는 코드를 그대로 흘리면 러너에 생긴 새 값이 래퍼의 `5` 자리로 들어와
`10-defer.conf` 의 깨끗한 종료에 삼켜지기 때문이다(경보 없음 · journal 에 단서 없음 · 미룸 계수 0).
**이 열거에 값을 더하면 래퍼의 `case` 와 `m7-7f-production.md` §13.3 의 표를 함께 고친다** —
`tools/prod-guards-check.sh` 의 등식 단언(이 열거의 값 집합 == 그 `case` 가 이름으로 받는 집합)이
그것을 강제한다. 새 값에 `5`·`6`·`7` 을 쓰지 않는다.

### 3.3 수집(공고 목록·개찰·스냅숏 추출·낙찰 목록) — `CollectionExitCode` 다섯

| 코드 | 이름 | 뜻 | 처방 |
|---|---|---|---|
| 0 | `COMPLETE` | 전 슬롯이 끝까지 읽혔다 | 없음 |
| 1 | `FAILED` | 실행이 실패했다 | §3.5 로 사유 토큰을 읽는다. SQLSTATE 가 붙었으면 DB 쪽을, 붙지 않았으면 전송·파싱 계열이므로 그 클래스 이름으로 좁힌다. **이 값의 처방은 이 문서가 유일한 자리다** — 6G runbook §2 는 0·2·3·4 만 적는다. 실행 상태 디렉터리는 멱등이므로 원인을 없앤 뒤 같은 디렉터리로 재실행한다(이어 돈다) |
| 2 | `INCOMPLETE` | 상한·쿼터·일시 실패로 멈췄다 — **다음 실행이 이어 돈다**(멱등, 같은 실행 상태 디렉터리) | 일 상한이면 **KST 자정** 뒤 재실행. 쿼터(`resultCode 22`·HTTP 429)도 다음 날 |
| 3 | `ALREADY_RUNNING` | 같은 디렉터리를 다른 프로세스가 쥐고 있다. 호출 0 | **기다리면 풀린다** |
| 4 | `UNLOCKABLE` | 자물쇠를 **걸 수 없다**(잠금 미지원 파일 시스템이거나 자물쇠 파일을 못 엶). 호출 0 | **기다려도 풀리지 않는다** — 실행 상태 디렉터리 경로·권한을 고친 뒤 재기동 |

**운영 스택의 수집 래퍼는 이 다섯을 그대로 돌려주지 않는다**(M15/15U). `tools/prod-collection.sh` 는
`0`·`1`·`2` 만 그대로 내고 **`3`(`ALREADY_RUNNING`)을 `5` 로, `4`(`UNLOCKABLE`)를 `6` 으로 옮기며**
러너의 다섯 밖은 `7` 로 낸다 — 래퍼 자신이 `3`(전제 실패)·`4`(미룸, 설계된 정상)를 쓰고 그 둘은 러너의
같은 수와 **뜻이 정확히 반대**라, 겹치면 systemd 의 경보가 거꾸로 울린다. 그래서 **journal 에서 보는
수가 이 표의 수가 아닐 수 있다**: 래퍼를 거친 run 의 종료 코드는 `docs/runbook/m7-7f-production.md`
§14.4 의 표로 읽고, 거기 함께 적힌 **래퍼의 옮김 줄**(「… 와 겹치지 않게 5 로 낸다」)이 원래 이름을
나른다. relay 러너도 같은 축이고 그쪽 표는 §13.3 이다. 이 표는 **러너 자신의** 전수다.

**6G runbook §2 는 이 다섯 가운데 네 개(0·2·3·4)만 적는다** — `FAILED`(1) 를 적지 않는다. 그 문서는 실
수집 캠페인 전용이고 이 표가 종료 코드의 전수다.

**낙찰 목록 갈래(`award-collection`)는 `INCOMPLETE`(2) 의 처방이 다르다** — 정본은
`docs/runbook/m9-award-collection.md` §3 이고, 위 표의 2 행을 그대로 적용하면 **틀린다**. 둘이 다르다.

- **이어 돌지 않는다.** 목록 축에는 슬롯(개찰일 × 업무) 단위 이어 돌기가 없어 멱등 재실행이 다음 조각을
  집지 않는다 — 운영자가 `from`/`to` 로 **같은 조각을 다시 지목**해야 한다. 「KST 자정 뒤 재실행」은
  맞지만 **같은 조각**으로다.
- **`halted` 줄이 없는 2 가 있다.** 멈춤(예산·쿼터) 없이도 슬롯을 끝내지 못하면(절단 · 총수 미달의 짧은
  걷기) 2 로 끝난다. 그 판의 사유는 로그가 아니라 **수집 회계 행**에 있다(m9 runbook §3.1) — 시도 원장은
  호출 단위라 개찰일도 그 사유도 싣지 않는다.
- **0 이 「다 들어왔다」가 아닐 수 있다.** 다 받고도 적재 단계에서 떨어진 항목(공고번호·차수 부재 · 같은
  식별자의 중복)은 종료 코드를 움직이지 않는다 — 마침 줄의 `duplicates`·`dropped` 계수를 함께 본다
  (m9 runbook §3.1 ③). 그 결측은 재실행으로 풀리지 않는다.

이 어긋남은 `m6-6g-real-collection.md` §2 의 「`2` … 다음 실행이 이어 돈다」 한 줄에도 있다. 그 문서는 실
수집 캠페인 전용이라 낙찰 목록 갈래의 적용 대상이 아니지만, 어휘가 같아 오독을 돕는다(그 줄은 그 문서를
다음에 만지는 slice 가 고친다).

### 3.4 평가 커밋 — `EvaluationCommitExitCode` 셋

| 코드 | 이름 | 뜻 | 처방 |
|---|---|---|---|
| 0 | `COMPLETE` | 요청이 전부 접수됐다(승격이 0 건이어도 0) | 없음 |
| 1 | `FAILED` | **계정 전수를 못 읽어 run 이 서지 못했다** — 이 값의 원천은 그 하나뿐이다(M15/15A). 줄은 `evaluation-commit failed cause=audience-unavailable:<예외 클래스>` | 그 예외 클래스로 좁힌다 — 계정 질의가 닿는 곳은 DB 하나다(권한·연결 한도·종료). **평가는 한 계정도 돌지 않았다** — 재실행이 중복을 낳을 걱정이 없으니 원인을 없앤 뒤 그대로 다시 돈다 |
| 2 | `INCOMPLETE` | 둘 중 하나 — (a) outbox 쓰기가 실패한 요청이 있다(`requestFailed>0`) (b) **평가 중에 터진 계정이 있다**(`failed>0`, M15/15A). 한 계정이 터져도 순회는 이어지고, 그 계정의 판정만 사라진다 | (b) 면 `account-failed cause=` 줄들을 §3.5 로 읽는다 — 그 줄은 **계정 id 를 싣지 않는다**(공개 로그). (a) 면 outbox 쓰기 실패 사유(SQLSTATE)를 본다. 어느 쪽이든 **「판정이 보존돼 있다」고 읽지 않는다** — 판정 기록 표가 없어 outbox 행이 판정의 유일한 영속 흔적이므로(§6.6) 쓰이지 않은 판정은 **사라진 것과 같다**. 재실행이 중복 발송을 내지 않는 근거는 「판정이 보존됐다」가 아니라 **relay 가 멱등 키로 중복을 접는다**는 것이다(`skippedDuplicates`). outbox 에 그 키의 UNIQUE 가 **없으므로** 앞 run 에서 성공했던 공고의 행은 재실행마다 **새로 생긴다** — 행 수가 늘어나는 것은 정상이고, 발송이 한 번인 것은 relay 가 보장한다 |

**「협력자가 던졌다」를 `FAILED`(1) 로 읽지 않는다.** ML gateway·전략 저장소가 던지면 그것은 **그 계정의**
실패이고 종료 코드는 `INCOMPLETE`(2) 다 — 순회는 다음 계정으로 간다. `FAILED`(1) 는 **계정 목록 자체를
못 읽은 run**, 곧 아무것도 평가하지 못한 run 에만 선다.

**마침 줄의 계정 계수 넷을 가려 읽는다**(`evaluation-commit finished accounts=… skipped=… failed=…
deferred=…`). 넷은 서로 다른 사건이고, 종료 코드에 미치는 영향도 다르다.

| 계수 | 무슨 일이 있었나 | 종료 코드 | 처방 |
|---|---|---|---|
| `accounts=` | 실제로 평가가 돈 계정 수 | — | `0` 인데 `skipped`·`deferred` 도 `0` 이면 **청중이 비었다**. 갓 설치한 체계의 정상 상태라 비-0 이 아니다 — 경보로 바꾸는 것은 cron 쪽 일이다 |
| `skipped=` | 쓸 수 있는 전략이 없어 건너뛴 계정 수 | 바꾸지 않는다 | 그 계정이 전략을 저장한 적이 없다는 뜻이다. 수가 늘기만 한다면 가입은 되는데 설정이 안 되는 것이니 **가입 경로**를 본다 |
| `failed=` | 평가 중에 예외로 터진 계정 수 | **`INCOMPLETE`(2)** | 같은 run 의 `account-failed cause=` 줄과 짝지어 읽는다. 그 계정들의 판정은 **사라졌다** |
| `deferred=` | 이 run 이 **평가하지 않고 미룬** 계정 수 | 바꾸지 않는다 | 아래 두 원천을 가린다. 네 계수는 청중과 닫힌다 — `accounts + skipped + failed + deferred` = 그 run 의 계정 전수 |

`deferred` 는 **실패가 아니다** — 그 계정의 평가는 사라진 것이 아니라 **다음 KST 달력일의 창**으로
미뤄졌다. 원천이 둘이고, 둘을 가르는 것은 계수가 아니라 **줄의 유무**다.

- **run 당 계정 상한 밖**(`bidvector.evaluation.max-accounts-per-run`, 기본 50). 시작 줄의
  `maxAccountsPerRun=` 과 맞대 본다. 창은 **보유자 고정 + 나머지 회전**이다 — 가장 작은 id(운영
  계정)는 **매일** 들고, 남은 `n-1` 칸이 나머지 계정 위를 **KST 달력일마다 한 칸씩** 미끄러진다.
  그래서 계정이 `K` 명이고 run 사이의 **최대 간격이 `g` 일**이면 **`K-n+g` 달력일**에 전원이 한
  번씩 돈다 — 처방된 매 달력일 timer 는 `g=1` 이라 `K-n+1` 이다(예: K=200 · n=50 → **151 일**).
  **평일만 거는 timer 는 `g=3`** 이라 같은 판이 **153 일**이 된다(아래 인용 블록).
  **같은 날 다시 돌려도 같은 계정이 돈다** — 회전 축이 날짜라서다. 상한 밖 계정을
  **오늘** 보려면 길은 하나, **상한을 올리는 것**이다(그 전에 비용을 본다: 계정 수 × 평가 1회).
  상한이 `1` 이면 칸이 0 이라 **보유자만** 돌고 회전이 서지 않는다.

> **한 바퀴가 길어진 것은 의도다 — 그 대신 결행에 강하다**(M15/15H,
> `OPEN-M15-EVAL-COST-PER-ACCOUNT` ⓐ). 보폭이 `n-1` 이던 앞 판은 한 바퀴가
> `ceil((K-1)/(n-1))` 달력일(K=200·n=50 이면 5 일)로 짧았지만, 시작 위치가
> `날짜 mod P`(`P = (K-1)/gcd(n-1, K-1)`)에만 달려 있어 **실행일이 주기적 부분집합이면 어떤 창은
> 영원히 오지 않았다** — `n=4`·`K=22` 에서 그 `P` 가 정확히 7 이라, 평일만 도는 timer 는 계정
> 여섯을 **영구히** 뺐고 종료 코드는 0, cron 은 성공을 적었다. 보폭이 1 이 된 지금은 run 사이의
> 간격이 `n-1` 일 이하이기만 하면(평일 timer 의 최대 간격은 금→월의 3 이다) 덮개가 끊기지 않는다 —
> **다만 공짜는 아니다**: 간격 `g` 는 경계에 그대로 실려 한 바퀴가 `K-n+g` 달력일이 된다
> (평일 timer 의 `n=4`·`K=22` 는 **21 일**, `n=50`·`K=200` 은 **153 일** — 실측으로 딱 맞는 경계다).
>
> **그래도 축은 주말·공휴일을 포함한 KST 달력일이고**(「영업일」이 아니다), **처방된 timer 는
> 여전히 매 달력일 돈다**(`docs/runbook/m7-7f-production.md` §13.3 의 `OnCalendar=*-*-*`) — 그
> 형태를 유지한다. 날짜의 순수 함수로는 어떤 보폭도 전칭이 될 수 없어서다: 실행일 집합이 그
> 함수의 주기와 같은 주기를 가지면 창 하나가 오지 않는다. 보폭 1 이 남기는 사각은 `n` 이 2·3
> 이면서 `K-1` 이 7 의 배수인 조합이고, 출하 기본값 `n=50` 은 그 밖이다.
- **멈췄다.** `evaluation-commit stopped cause=<사유> consecutive=N remaining=M` 줄이 **있으면** 그
  run 은 끝까지 돌지 않았다. 줄의 **모양은 하나**이고 `cause=` 의 값이 **둘**이다 — 처방이 서로
  다르므로 그 값을 먼저 읽는다. 어느 쪽이든 **`remaining=` 은 run 전체의 남은 수**이고 마침 줄의
  `deferred=` 와 **같은 값**이다(두 수를 더하지 않는다).

  - **`cause=consecutive-account-failures`** — 끊기지 않는 실패가 상한에 닿았다(기본 N=3,
    `bidvector.evaluation.max-consecutive-account-failures`). 그것은 그 계정들의 일이 아니라
    **체계가 내려간 것**의 신호다 — `account-failed cause=` 를 §3.5 로 먼저 읽고 고친 뒤 재실행한다.
    그 run 은 `failed>0` 이므로 종료 코드는 이미 `INCOMPLETE`(2) 다. **이 사유가 중단을 덮을 수
    있다** — 아래 `cause=interrupted` 항목의 「거꾸로는 읽지 않는다」를 함께 본다.
  - **`cause=interrupted`** — **누가 이 프로세스를 껐다**(SIGTERM · 배포 · 수동 중단).
    _(아래 플래그 판정은 M15/15F 부터다 — `rel-5a2f98ba7402` 는 예외 종류로 판정해
    감싼 인터럽트에 이 줄을 내지 않는다.)_ 판정은 예외
    종류가 아니라 **스레드의 인터럽트 플래그**이므로, 짝으로 서는 `account-failed cause=` 줄은
    `InterruptedException` 이 **아닐 수 있다**(출하 DB 경로에서는 connection pool 이 그것을
    `java.sql.SQLException` 으로 감싸 온다 — 두 줄이 다른 것을 말하는 것이 정상이다).
    **거꾸로는 읽지 않는다 — 이 줄이 없다고 중단이 아니었던 것은 아니다.** 플래그는
    `InterruptedException` 이 던져지는 순간 **지워지고**, 러너가 보는 것은 그것을 **되세운** 계층이
    남긴 상태다(connection pool 이 그렇다). 되세우지 않고 감싸는 계층이 끼면 플래그는 꺼진 채 오고
    러너는 그 실패를 여느 계정 실패로 센다 — 연속 상한에 닿으면 위 `consecutive-account-failures`
    로 멈추고, 닿지 않으면 **멈춤 줄 없이** 마침 줄의 `failed=` 에만 남는다. 그래서 그 사유 줄이든
    설명 없는 `failed=` 든, 계정 쪽을 뒤지기 전에 **같은 시각의 중단 흔적**(systemd `Stopping`·배포
    기록)을 먼저 맞대 본다.
    멈춤 줄이 섰다면 `consecutive=` 는 대개 1 이고 `failed=1` 은 **그 중단 자체**다.
    **고칠 자리가 계정이 아니다** —
    왜 중단됐는지(systemd · 배포 · 수동)를 보고, 계정 쪽에서 고칠 것을 찾지 않는다. 재실행하면
    **그 날의 창이 그대로 다시 돈다**(회전 축이 날짜라서다). `failed=1` 만 보는 경보에게는 이 줄이
    DB 장애와 같은 값이라, 둘을 가르는 정보는 **이 `cause=` 하나**다
    (`OPEN-M15-EVAL-COST-PER-ACCOUNT` ⓑ).

**`suppressed=` 는 계정 계수가 아니다**(요청 계수다, 마침 줄의 `requested`·`requestFailed` 옆).
전역 발송 채널을 쥐지 않은 계정의 `BidNow` 판정 수이고 — 오늘 그 채널은 가장 작은 id 하나가 쥔다 —
**계약대로 도는 정상 상태라 종료 코드를 바꾸지 않는다**(M15/15A). `requested` 에 접으면 마침 줄이 보내지
않은 건을 보냈다고 말하고, `requestFailed` 에 접으면 정상 run 이 매번 `INCOMPLETE` 로 끝난다. 그 판정이
**사라진 것은 아니다** — 그 계정의 앱 알림함에는 남는다. 수가 커도 고칠 자리는 run 이 아니라 **계정별
발송 채널**이고, 그 자리는 오늘 없다(§6).

### 3.5 cause code 를 읽는 법

실패 줄의 사유 토큰은 두 형태뿐이다.

| 형태 | 뜻 |
|---|---|
| `<예외 클래스 FQN>:sqlState=<5자리>` | SQL 예외. SQLSTATE 가 진짜 정보다(`23505` 유일성 위반, `53300` 연결 한도, `57P01` 관리자 종료 등) |
| `<예외 클래스 FQN>` | 그 밖의 예외 |

**평가 레인의 `audience-unavailable:` 은 예외 클래스가 아니라 자리 표지다**(M15/15A). `evaluation-commit
failed cause=audience-unavailable:<예외 클래스 **단순 이름**>` 은 「계정 전수를 읽다가 터졌다」는 뜻이고,
콜론 뒤는 위 두 형태가 아니라 **단순 이름 하나**다(SQLSTATE 가 붙지 않는다 — 그 질의가 닿는 곳이 DB
하나라 자리가 이미 사유를 좁힌다). 같은 레인의 `evaluation-commit account-failed cause=` 는 접두사 없이
위 두 형태를 그대로 쓴다 — **그 둘을 같은 줄로 읽지 않는다**(§3.4: 앞은 `FAILED`(1), 뒤는
`INCOMPLETE`(2)).

**메시지는 싣지 않는다** — 접속 문자열·호스트·공고 내용이 거기로 샌다. 「메시지가 없어서 못 고친다」면
SQLSTATE 와 클래스 이름으로 좁힌 뒤 DB 쪽 로그를 본다. 수집 레인의 사유 코드는 아직 자기 사본을
쓴다(`OPEN-6F10-CAUSE-CODE-DEDUP`) — 형태는 같다.

### 3.6 `ISOLATED` 는 **알림을 영구히 잃는 사건**이다

outbox 의 상태 어휘는 `PENDING` · `CLAIMED` · `DELIVERED` · `FAILED` · `ISOLATED` 다섯이고 종단 셋
(`DELIVERED`·`FAILED`·`ISOLATED`)에서 **나가는 전이가 하나도 없다**. 전이표 밖의 (상태, 명령) 쌍은
전부 거부된다.

- **되돌릴 간선이 없다.** 격리된 행을 `PENDING` 으로 되돌리는 명령이 전이표에 없다.
- **DELETE 권한이 없고, 앱이 실제로 그 역할로 접속한다**(M6/6E-2a). `outbox` 의 GRANT 는
  `SELECT, INSERT, UPDATE` 뿐이고 그 대상은 **`bidvector_app` 역할**이다. 그 역할은 마이그레이션이
  **`NOLOGIN`** 으로 만들므로 권한 경계는 세션이 그 역할로 전환할 때만 서는데, **이제 풀의 물리 연결마다
  `SET ROLE bidvector_app` 이 돈다**(§2.6). 앱 세션이 `DELETE FROM outbox` 를 실행하면 DB 가
  `42501`(권한 부족)로 **거부한다** — 출하 조립을 띄워 실측한 사실이다. 그래서 이 절의 「되돌릴 수
  없음」은 **전이표**(종단 셋에서 나가는 간선 0)와 **권한** 둘로 선다(`OPEN-6E1-APP-ROLE-NOT-ASSUMED`
  처분).
- **그 보호가 막지 않는 것 — 자격 값은 그대로 앱에 있다.** 막는 것은 **앱 결함**이다: 정상 DML 경로가
  GRANT 밖의 쓰기를 하면 DB 가 거부한다. 막지 않는 것은 **앱 프로세스 장악과 소유자 자격 값 유출**이다
  — `bidvector.persistence.credential` 은 여전히 DB 소유자의 값이고, 세션은 `RESET ROLE` 로 그 권한을
  되찾을 수 있다. 자격 분리(앱 전용 LOGIN 역할)와 migration 의 배포 단계 분리는 배치 결정이 선행한다
  (`OPEN-6E2A-OWNER-CREDENTIAL-IN-APP`).
- 그래서 격리는 **운영자가 손으로 수습할 수 없는 손실**이다. 할 수 있는 것은 ① 그 사건이
  일어났음을 아는 것(`INCOMPLETE` 2 + 마침 줄의 `orphansIsolated`) ② 같은 일이 다시 일어날 조건을
  없애는 것이다.

격리가 생기는 두 경로:

| 경로 | 무엇이 일어났나 | 다시 일어나지 않게 하는 법 |
|---|---|---|
| **고아 격리** | 앞 run 이 `CLAIMED` 상태로 죽었다. 새 임대를 쥔 relay 가 claim 전에 보이는 `CLAIMED` 를 태운다 | relay 프로세스를 강제 종료하지 않는다. 종료가 필요하면 run 사이에 한다 |
| **모호한 배달** | sender 가 `Unknown` 을 냈다 — 보냈는지 못 보냈는지 모른다 | at-most-once 확정(운영자 결정 2026-08-26)의 결과다. 중복을 만들지 않기로 한 대가이므로 **되돌리지 않는다** |

**놓친 알림의 회수 경로가 오늘 없다.** capability 명세는 앱 알림함(DB)이 내구성을 진다고 하지만 그 표가
V2 에 없다(`OPEN-6F3-BID-RECORD`). 그래서 격리된 알림의 내용은 outbox 행의 `payload` 를 DB 로 직접
읽는 것이 유일한 확인 수단이다.

**그 확인 창은 상태에 따라 다르다**(M6/6B-3). `ISOLATED`·`FAILED` 행은 **남는다**(파기 대상에서 뺐다 —
잃은 알림의 유일한 흔적이다). 반면 **`DELIVERED` 행은 보존 기한에 파기된다**(기간은 정책값 — 2026-11-05 부터 1년) — 보낸 알림의
내용을 뒤늦게 확인하려면 그 창 안에 해야 하고, 지난 것은 백업 복원이 유일한 경로다
(`m6-6b3-retention.md` §1.2 · `m6-6b2-backup-restore.md`).

```
select state, count(*) from outbox group by state order by state;
select entry_id, correlation_id, occurred_at, payload_type from outbox where state = 'ISOLATED' order by occurred_at desc limit 20;
```

**위 질의가 `payload` 를 고르지 않는 것은 의도다** — 그 칸에 공고 ID·판정 사유가 들어 있어 터미널·셸
이력·transcript 로 흘러나간다. 격리된 행의 **수와 상관 id** 를 먼저 세고, 내용을 꼭 봐야 하면 그때
`entry_id` 하나로 좁혀 읽는다(결과를 파일·화면에 남기지 않는 자리에서).

### 3.7 임대 Busy 는 장애가 아니다

`LEASE_BUSY`(relay 3) · `ALREADY_RUNNING`(수집 3) 은 **중복 실행 억제가 제대로 돈 것**이다. 이 값을 0
으로 접지 않는 이유는 cron 이 성공으로 읽어 「왜 아무것도 안 돌았나」가 안 보이게 되는 것을 막기
위해서다. 경보를 걸 대상이 아니고, **연속으로 계속 Busy** 이면 그때 홀더 프로세스를 찾는다.

### 3.8 멈춤 조건 — 이때는 고치지 말고 보고한다

- 기동 실패 출력에 `RUN_STATE_FORMAT_*` 이 보인다(실행 상태 디렉터리가 옛 형식).
- `ISOLATED` 행이 한 run 에 **여러 건** 생겼다 — 원인을 모른 채 다음 run 을 돌리면 더 태운다.
- relay 가 둘 돌았다(`FAILED` 1 + 임대 상실) — `--owner` 와 무관하다(임대 키는 소비자 종류 단위다, §3.2).
- 감사 쓰기 실패로 API 가 전부 500 인데 DB 는 살아 있다(§2.5).
- 로그·표준 출력에 자격 값이나 공고명 원문이 보인다 — **즉시 멈추고 보고**한다(설계상 0 이어야 한다).

---

## 4. model rollback

### 4.1 「rollback」이 무엇을 뜻할 수 있는가 — 타입과 실제가 다르다

**타입**은 두 선택자를 준다 —
`workflow/src/main/kotlin/bidvector/workflow/prediction/BidPredictionRequest.kt` 의
`sealed interface ModelReleaseSelector`:

| 값 | 뜻 |
|---|---|
| `LatestPromoted` | 서버가 「승격됐다」고 보고하는 release 를 쓴다 |
| `Exact(releaseId, artifactChecksum)` | 그 release 를 쓴다. 두 인자 모두 blank 를 거부한다 |

6D-1 이 적은 정의 — 「model rollback = 릴리스 선택자 `EXACT` 로 직전 release 지정」 — 은 **그 타입 위의
정의**이고, **실 serving 에서는 성립하지 않는다**(§4.3). 그 정의가 돌아가는 자리는 `MlFakeServer`
(test 대역)이다.

### 4.2 실 serving 의 release 는 레지스트리 상태가 아니라 **런타임 상수**다

`ml-engine/src/ml_engine/serving/runtime.py` 의 `build_derived_release` 가 preload 때 **한 번** 만들고
`GetModelMetadata` 의 `promoted` 가 그 하나를 낸다.

| 칸 | 어디서 오는가 |
|---|---|
| `release_id` | `"distribution/" + 추론 정책의 version` — 오늘 출하 값은 `inference-v1` 하나다 |
| `artifact_checksum` | `sha256:` + 추론 정책 **전 필드**의 canonical JSON 해시(`derived_release_checksum`, 필드는 `dataclasses.fields` 로 기계 열거) |
| `code_version` | 배포가 주는 환경값(`ML_ENGINE_CODE_VERSION`) |
| `release_kind` | `DERIVED` — 아티팩트 없는 release 라 `dataset_id` 는 빈 문자열이다 |

**귀결 둘**(운영자가 알아야 하는 쪽):

1. **`release_id` 는 정책의 `version:` 칸만 따른다.** 정책 **값**을 바꾸고 `version` 을 그대로 두면
   `release_id` 는 같고 **checksum 만 움직인다**. 그래서 「release 가 바뀌었는가」를 `release_id` 로만
   판정하면 놓친다 — 두 칸을 함께 본다.
2. **승격·demote 연산이 없다.** `ml-engine/src/ml_engine/registry/` 는 아티팩트 파싱과 정책 로딩뿐이고
   승격 상태를 **저장하는 자리도, 내리는 연산도 0** 이다. `evaluation` 쪽의 승격 게이트가 내는
   `Passed`/`NotEvaluable` 은 **판정 값**이지 상태 변경이 아니다(ML-07).

### 4.3 비현재 `EXACT` 는 실 serving 이 **거부한다**

`ml-engine/src/ml_engine/serving/prediction.py` 의 `_validate_selector` 는 `exact_release` 의
`release_id`·`artifact_checksum` 이 **런타임 release 와 다르면** `UNSUPPORTED_RELEASE` +
`RELEASE_MISMATCH` 로 거부한다. 즉 「앞 release 를 `EXACT` 로 지목한다」는 실 서버에서 **요청이 거부되는
경로**다 — 앞 release 를 쓰는 길이 아니다.

### 4.4 그래서 오늘 운영자가 쓸 수 있는 **유일한 지렛대는 재배포**다

release 가 추론 정책에서 파생되므로 release 를 되돌리는 것은 **그 정책 값을 되돌리는 것**이다. 그리고
그 정책 파일은 **이미지에 구워진다** — `docker/ml-serving.Dockerfile` 의 `COPY ml-engine/policy /app/policy`
이고, `ML_ENGINE_INFERENCE_POLICY` 는 그 디렉터리 안의 파일 하나를 **고르는** 환경값일 뿐이다(이미지 안의
추론 정책은 `inference-v1.yaml` 하나). compose 에 그 디렉터리를 바꿔 끼우는 마운트가 없다.

| 할 수 있다 | 할 수 없다 |
|---|---|
| 되돌릴 추론 정책 값을 git 이력에서 고른다 | 실행 중인 서버에게 「앞 release 를 쓰라」고 **말한다** |
| 그 값으로 ml-serving 이미지를 다시 만든다 — 저장소에 실재하는 명령은 CI `container` job 의 S-21 하나다(`docker build -f docker/ml-serving.Dockerfile -t bidvector/ml-serving:local .`) | 설정·요청·플래그로 `EXACT` 를 주입한다(§4.3 이 거부한다) |
| 그 이미지로 서비스를 다시 올린다 — **그 절차는 이 저장소에 없다**(§4.5) | 레지스트리에서 승격을 내린다(§4.2 ②) |
| 바뀐 release 를 `GetModelMetadata` 의 `promoted` 와 판정 payload 의 release 식별자로 **확인**한다 | 되돌림을 무중단으로 한다(preload 때 한 번 만드는 상수라 재기동이 필요하다) |

### 4.5 이 문서가 **쓰지 않는 명령** — 배포 절차가 저장소에 없다

ml-serving 을 「다시 올리는」 명령은 이 저장소에 **없다**. `tools/` 에 배포 스크립트가 없고(여섯 개 전부
백업·복원·리허설·위생·교차언어·one-command), compose 는 **로컬 환경 기동**이고 배포 대상도 미정이다
(`OPEN-6C-MULTIARCH` — 「배포 대상이 정해질 때」). 그래서 ③ 의 자리는 **배치 환경의 몫**이고, 이 문서는
그 자리에 없는 명령을 지어내지 않는다.

확인만은 저장소 안에서 할 수 있다 — 바뀐 이미지를 로컬 compose 로 띄우고 S-23b 의 health·인증 경계가
초록인지 보는 것, 그리고 판정 payload 의 release 식별자가 움직였는지 보는 것이다. 후자를 test 가 잠근
자리는 `bidvector.adapters.e2e.PipelineReproducibilityE2ETest` 의 「release 를 바꾸면 payload 등식이
깨진다」이고, 그 test 는 `MlFakeServer` 위에서 돈다 — **실 서버 위의 등식은 아직 측정되지 않았다**.

### 4.6 알려진 제한 — 이 축의 정직한 상태

1. **6D-1 C-3 의 정의(「`EXACT` 로 직전 release」)는 fake 서버 위에서만 성립한다.** 실 serving 은 그
   요청을 거부한다(§4.3). 그 정의를 운영 절차로 읽으면 안 된다.
2. **승격 상태도 demote 도 없다**(§4.2 ②) — 「승격을 되돌린다」는 수단이 존재하지 않는다.
3. **재배포 절차가 저장소에 없다**(§4.5) — ③ 단계는 배치 환경이 지며 그 환경이 미정이다.
4. **무중단 되돌림이 없다** — release 는 preload 때 만드는 상수이므로 재기동을 수반한다.
5. 신설 **`OPEN-6E1-MODEL-ROLLBACK-MECHANISM`** — 승격 상태와 demote(또는 그와 등가인 release 선택
   수단)가 생기는 slice. ML 레인 산출물이고 **운영자 결정이 선행**한다(「되돌림의 단위를 정책 값으로
   둘 것인가 아티팩트로 둘 것인가」). 그 결정 전에는 이 절의 ①~④ 가 전부다.

---

## 5. notification dry-run 과 live read probe

### 5.1 환경 → 모드 → claim → 종료 코드 사상표

출하 정책은 `NOTIFICATION_DELIVERY_POLICY`(`EffectiveDatedPolicy`, 정본은
`reports/evidence/m4/4e/policy-values.md §1·§2` — 사용자 승인 2026-09-09)이고
`environmentModes` 는 `RuntimeEnvironment` **전 값을 덮을 것**을 생성 시점에 요구한다.

| `bidvector.relay.environment` | `DeliveryMode` | relay 가 claim 하는가 | 행의 운명 | 기동 | run 종료 코드 |
|---|---|---|---|---|---|
| `Production` | `Live` | **예** | 발송 결과에 따라 `DELIVERED`·`FAILED`·`ISOLATED` | 설정 완비면 뜨고 **결손이면 거부** (§5.2) | `0` 또는 `2`(집었는데 전달 0). 그 밖에 임대 축의 `3` `LEASE_BUSY`(§3.7)와 `LeaseLost`·러너 예외의 `1` 도 이 행에서 난다 |
| `Staging` | `DryRun` | **아니오** | `PENDING` 보존 | 뜬다 | `4` `ENV_SUPPRESSED` |
| `Development` | `DryRun` | **아니오** | `PENDING` 보존 | 뜬다 | `4` `ENV_SUPPRESSED` |
| `Test` | `Blocked` | **아니오** | `PENDING` 보존 | 뜬다 | `4` `ENV_SUPPRESSED` |

억제 판정은 **환경 이름을 보지 않는다** — 정책표가 그 환경에 붙인 모드를 본다. `maskedSuffixLength` 는
`4` 이고 배달 대상 라벨은 끝 4자만 남기고 나머지를 별표로 덮는다.

**정책 판정과 환경 판정은 서로 다른 필드로 남는다** — 「정책상 차단」과 「환경상 불가」가 한 값으로
합쳐지지 않는다.

### 5.2 `Live` 기동 거부의 의미 (M9/STR12 로 좁아졌다)

**앞 판**: 실 발송 채널이 없어(`OPEN-STR-12`) 정책표가 `Live` 를 붙인 환경은 **무조건** 기동 거부였다.
자리지킴 sender 가 호출되면 던지고, 그 행은 다음 run 의 고아 격리가 태워 **매 run 이 행을 영구히
잃었기** 때문이다.

**지금**(M9/STR12): Telegram 발송 채널이 들어와 그 자리지킴이 사라졌다. 거부 사유가 **설정 축**으로
좁아졌고 **넷**이다 — 어느 것도 메시지에 값을 담지 않는다(칸 이름 · 채널 이름 · 속성 이름뿐이고
**길이도 담지 않는다**).

| 거부 | 언제 | 메시지가 말하는 것 |
|---|---|---|
| `RefusedMissingChannelConfig` | 정책표가 그 환경에 `Live` 를 붙였는데 알림 채널 설정(봇 자격 · chat id · 공고 링크 도메인)이 하나라도 비었다 | **채워야 하는 칸의 이름** |
| `RefusedChannelWithoutActiveRoute` | 설정은 다 찼는데 `bidvector.relay.channel` 이 **활성 경로가 없는 채널**이다(Email 은 `enabled=false`) | **채널 이름** |
| `RefusedHttpClientLogging` | JDK HttpClient 의 내부 로그 속성이 켜져 있다(`JAVA_TOOL_OPTIONS` 로도 켜진다) — 그대로 뜨면 요청 URL 이 stderr 로 나가고 그 URL 은 경로에 **봇 자격**을 싣는다 | 켜진 **속성 이름** |
| 설정 값 **모양** 거부 | 봇 자격이 `<봇 id>:<비밀 조각>` 모양이 아니거나, Telegram base URL 이 `java.net.URI` 로 해독되지 않는다 — 그대로 뜨면 요청 URI 조립이 던지고 그 실패가 **모호**로 기록돼 집은 행이 `ISOLATED` 로 탄다 | 어느 칸이 어떤 모양을 어겼는지(원문도 길이도 없다) |

앞의 셋은 `RelayBootDecision` 이 내는 **값**이고 순서는 **첫 위반 승**이다(설정 결손 → route 부재 →
로그 속성). 뒤의 것을 먼저 말하면 발송이 0 인 상태에서 덜 급한 곳을 가리킨다. 넷째는 설정 값 객체를
짓는 시점의 `require` 다.

**넷 다 `Live` 모드 환경에서만 발화한다.** 비-Live 는 claim 조차 하지 않으므로 보낼 자격도, 찍힐
URL 도 없다 — 그래서 배선이 **`Live` 판정을 먼저 묻고 그때만** 설정 값 객체를 짓는다. 그 순서가
없으면 자리지킴 값(`changeme` 류)을 둔 비-prod 배포가 **모양 위반으로 기동 실패**한다(앞 판에서는
claim 0 으로 떴다).

둘째 거부가 없으면 채널 오설정이 기동을 통과하고, relay 가 집은 행이 전부 억제 → `FAILED` 로 탄다
(종단 전이는 단방향이다). 그 거부가 **행을 지키는 것**이다.

> 설정이 빈 채로 뜨면 relay 가 claim 한 뒤 보낼 곳이 없어 그 행들이 어휘 밖 종단으로 타 버린다 —
> 종단 전이는 단방향이라 되돌릴 간선이 없다.

`Live` 가 **아닌** 환경은 지금처럼 설정 없이 뜬다(claim 0, `4` `ENV_SUPPRESSED`) — 그 환경의 relay 는
행을 하나도 만지지 않으므로 쓰지도 않을 자격을 받을 이유가 없다.

**활성화 절차의 정본은 `docs/runbook/m7-7f-production.md` §13** 이다(봇 만들기 → env 두 값 → 일회 러너
timer → 첫 발송 확인 → 끄는 법). 이 문서는 판정 구조만 적는다. **운영 활성화 자체는 별도 운영자
확인 항목**이고 이 slice 는 실행하지 않았다.

### 5.3 평가 dry-run — `POST /api/evaluation-dry-runs`

판정을 **outbox 에 쓰지 않고** 끝까지 돌린다(`RecordingNotificationRequestPort` 로 조립된다). 커밋
경로(`bidvector.evaluation.mode=once`)와 조립이 분리돼 있고 그 분리는 architecture gate 가 잠근다.

호출 형태 — **자격 값을 argv 에 싣지 않는다**(`-H "…$VALUE"` 금지; 같은 호스트의 다른 프로세스가
`/proc/<pid>/cmdline` 으로 읽는다). `printf` 는 셸 내장이라 별 프로세스를 만들지 않는다.

```sh
body="$(mktemp)"; printf '{"currentActiveBids": 0}' > "$body"
printf 'header = "X-Operator-Credential: %s"\nheader = "Content-Type: application/json"\nrequest = "POST"\ndata = "@%s"\n' \
  "$OPERATOR_CREDENTIAL_VALUE" "$body" \
  | curl --config - -sS -w '\n%{http_code}' "http://127.0.0.1:${API_PORT}/api/evaluation-dry-runs"
rm -f "$body"
```

본문은 비밀이 아니지만 `--config` 의 `data = "@파일"` 로 넘겨 인용 규칙을 단순하게 둔다(CI 스모크와
같은 형태). 자격 값만 `header` 줄로 파이프를 지난다.

응답 본문의 칸은 아홉이다 — `strategyRevision` · `candidateCount` · `currentActiveBids` ·
`maxActiveBids` · `bidNowNoticeIds` · `reviewNoticeIds` · `skipNoticeIds` · `notReachedNoticeIds` ·
`wouldNotifyNoticeIds`. **공고명·기관명 원문은 없다**(평탄하고 ID 와 건수만 싣는다). 후보별 사유
상세는 아직 없다(`OPEN-6A3-EVALUATION-DETAIL`).

거부 코드:

| 코드 | 언제 | 처방 |
|---|---|---|
| 400 `INVALID_REQUEST` | `currentActiveBids` 가 유효한 JSON 정수(0..2147483647)가 아니다 — 음수·누락·null·문자열·소수·범위 초과·본문이 object 아님·비JSON·빈 본문 | 본문을 고친다 |
| 401 `UNAUTHENTICATED` | 자격증명 없음 또는 틀림(사유를 구분하지 않는다) | 자격 값을 확인한다 |
| 409 `MAX_ACTIVE_BIDS_NOT_CONFIGURED` | 저장된 전략에 여력 상한이 없다 | 전략 편집으로 `MAX_ACTIVE_BIDS` 를 먼저 정한다 — **0 으로도 무한으로도 지어내지 않는다** |
| 409 `CANDIDATE_CAP_EXCEEDED` | 후보 스캔이 상한을 넘었다 | 조용히 자르지 않고 크게 실패한다. 범위를 좁히거나 상한을 올린다 |
| 415 `UNSUPPORTED_MEDIA_TYPE` | 본문이 `application/json` 이 아니다 | 헤더를 고친다 |
| 500 `INVALID_STORED_STRATEGY` \| `INTERNAL_ERROR` | 저장된 전략이 유효하지 않거나 **감사 기록이 실패**했다 | 후자는 §2.5 |

**「외부 effect 가 없다」의 정본은 CI 스모크가 아니라 조립 구조다** — `bidvector.app.architecture`
`DryRunCommitSeparationGateTest` 가 dry-run 조립과 커밋 조립의 분리를 Kotlin `check` 안에서 잠근다.
`container` job 의 S-23b 가 매 PR 에 재는 것은 그보다 좁다 — **200 · 응답 본문 키 아홉 · 그리고 후보가
0 건인 환경에서의 비쓰기**(outbox 행 수 전후 등식)다. 그 컨테이너 DB 에는 공고 seed 가 없어 후보가 0 이고,
후보가 0 이면 알림 요청 경로가 애초에 0 회 불린다 — 그래서 그 등식은 **「쓰기 경로가 막혀 있다」를 재지
않는다**. 후보 ≥ 1 과 `wouldNotifyNoticeIds` 가 비어 있지 않음을 전제로 둔 비공허 측정은 ML 배선 뒤로
넘겼다(`OPEN-6E1-G4-NONVACUOUS`).

### 5.4 일반 운영의 live read probe — 절차만, 실행은 사용자 승인

6G runbook 은 **M6/6G 백테스트 표본 수집 전용** 절차다. 운영 반입 후 「외부 읽기가 살아 있는가」를
확인하는 probe 는 아래와 같이 **가장 좁은 1건 호출**로 한다.

**이 slice 는 이 절차를 실행하지 않았다. 실행은 사용자 승인 대상이다.**

전제(6G runbook §0·§1 과 같다):
1. 호스트 점검 셋을 **별도 호출로** 먼저 돈다 — `pgrep` · `free -m`(available ≥ 6 GB **그리고** Swap
   free ≥ 2 GB) · `ps -eo pid,rss,args --sort=-rss | head`.
2. 서비스 키는 **원문형**을 서브셸에서 읽어 **그 프로세스 환경에만** 넘긴다(인코딩형은 이중 인코딩이라
   쓰지 않는다). 명령 문자열·argv·history·transcript 어디에도 값이 나타나지 않는 형태여야 한다.
3. 호출 상한을 **1일 1건으로 묶는다** — `calls-per-day=1`·`calls-total=1`.

절차:
1. 조회 범위를 **하루**로 둔다(`from` == `to`, 어제).
2. 업종을 **하나만** 준다.
3. `SPRING_MAIN_WEB_APPLICATION_TYPE=none` + `bidvector.collection.mode=once` 로 공고 목록 갈래를 띄운다.
4. 종료 코드와 마침 줄을 읽는다 — §3.3. `0` 이면 외부 읽기가 살아 있다. `2` 이면 마침 줄의 절단 사유를
   본다. 전송 실패면 사유 토큰이 클래스 이름으로 남는다.
5. 실행 상태 디렉터리는 **운영 캠페인과 다른 경로**를 쓴다 — probe 가 캠페인의 예산 원장을 소비하지
   않게 한다.
6. 기록은 **건수·비율만** 남긴다(원문·키 없음).

probe 가 **하지 않는 것**: 개찰 갈래를 켜지 않는다(축 다섯이 돌아 호출이 늘어난다) · 스냅숏을 뽑지
않는다 · 알림 relay 를 켜지 않는다.

---

## 6. 알려진 제한 — 이 문서가 약속하지 않는 것

1. **SLO·임계값이 없다.** 큐 깊이·검출 지연·drift 임계는 `OPEN-OPS-03`·`OPEN-OPS-04` 가 미결로 들고
   있다. 이 문서는 숫자를 발명하지 않는다.
2. **metric 계측이 0 이다.** Micrometer 좌표는 들어와 있으나 production 사용이 없고, 노출된 actuator
   endpoint 는 `health` 하나다. `metrics` 를 여는 변경은 §2 의 잠금 술어를 바꾸는 일이라 6E-2 에 있다.
3. **구조화 로그·trace·대시보드가 없다.** correlation id 는 이벤트·감사 층에 있고 **로그 줄에는 실리지
   않는다**(계수와 열거값만).
4. **큐 깊이를 재는 자리가 없다.** §3.6 의 질의가 유일한 수단이고 임계 판정은 사람이 한다
   (`OPEN-OPS-10`).
5. **풀 값이 설정 키가 아니다**(§2.6) — 풀은 들어왔고(6E-2a) 크기·제한 시간은 **코드 상수**다. 운영
   실측으로 값을 바꾸려면 재배포가 필요하다.
6. **판정·투찰 기록 표가 없다**(`OPEN-6F3-BID-RECORD`). outbox 행이 판정의 유일한 영속 흔적이고,
   **그 흔적은 보존 기한까지다** — M6/6B-3 부터 보존 러너가 `DELIVERED` outbox 행을
   `inserted_at + 보존 기간`에 파기한다(정책값은 2026-11-05 부터 1년 · `m6-6b3-retention.md`). 보내진 알림의 판정 흔적은 그래서 **영구가 아니다**(미발송
   `FAILED`·`ISOLATED` 는 남는다 — 그쪽은 잃은 알림의 흔적이라 파기 대상에서 뺐다).
7. **model rollback 의 수단이 재배포뿐이고 그 재배포 절차가 저장소에 없다**(§4.4·§4.5). 승격 상태·demote
   가 없고 비현재 `EXACT` 는 실 serving 이 거부한다 — 6D-1 의 정의는 fake 서버 위에서만 성립한다
   (`OPEN-6E1-MODEL-ROLLBACK-MECHANISM`).
8. **실 알림 발송 채널은 Telegram 한 방향뿐이고 운영 활성화는 아직 하지 않았다**(M9/STR12 —
   `OPEN-STR-12` 의 발송 축을 닫았다). 코드·runbook 까지 있고 실 토큰 투입과 timer 설치는 별도 운영자
   확인 항목이다(절차는 `m7-7f-production.md` §13). Email 채널과 채널 선택 UI 는 여전히 없고,
   대화형 전략 편집 채택은 `OPEN-STR-12-INTERACTIVE` 로 분리됐다. 재기동을 건너는 멱등 기억이 없어
   ADR 0005 §7.6 B-2 창(발송 뒤 종단 전이 전 크래시)은 그대로다.
9. **주기 실행(스케줄러)이 없다**(`OPEN-6F10-SCHEDULER`). 모든 러너는 `mode=once` 1회성이고 주기는
   외부 cron 이 진다.
10. **이미지 서명·레지스트리 push 가 없다**(`OPEN-6E2B-IMAGE-SIGNING-PUSH`). SBOM·CVE 스캔은 6E-2b 가 더했고(§8,
    `OPEN-6C-IMAGE-VULN-SCAN` 이 받는 OPEN 이었다) 이미지 위생(고정 태그·non-root·금지 패키지·크기·
    base digest 핀)과 같은 자리에서 CI 가 잰다. 남는 것은 **서명과 레지스트리 push** 이고, 그 둘이
    없으므로 「CI 가 잰 이미지」와 「배포된 이미지」가 같은 바이트라는 보증은 아직 없다(§8.7).
11. **멀티아키 빌드가 없다**(`OPEN-6C-MULTIARCH`) — 배포 대상이 정해질 때.
12. **RBAC·역할·TLS·네트워크 배치를 다루지 않는다**(`OPEN-6A-RBAC`). **「단일 운영자 전용」은 M15 가
    깼다** — 15A 가 전략·프로필·편집 세션을 계정마다 두고, 15B 가 초대·승인 없이 가입을 열었다
    (테스트 단계 한정 — `OPEN-M15-SIGNUP-HARDENING`). 그래도 **역할 구분은 없다**: 계정은 전부 같은
    권한을 갖는다. **계정별 발송 채널도 없다** — 실 발송(Telegram)을 쥐는 자리는 **가장 작은 id
    하나**뿐이고, 나머지 계정의 `BidNow` 판정은 그 계정의 앱 알림함에만 남는다(§3.4 의 `suppressed=`).
13. **자격증명 원문 경계가 완전히 닫히지 않았다**(`OPEN-6A1-CREDENTIAL-RAW-REINTRODUCTION`) — 환경변수
    원문은 어딘가에 `String` 으로 존재해야 한다는 구조적 뿌리가 남아 있다.
14. **소유자 자격 값이 앱 환경에 남는다**(§2.6·§3.6, `OPEN-6E2A-OWNER-CREDENTIAL-IN-APP`) — 접속
    역할 전환은 **앱 결함**을 DB 가 거부하게 만들지만, 접속 자격 자체는 DB 소유자의 것이고 세션은
    `RESET ROLE` 로 그 권한을 되찾을 수 있다. 앱 전용 LOGIN 역할·migration 의 배포 단계 분리는
    배치 환경 결정(M7)이 선행한다.
15. **CI 의 dry-run 왕복은 비공허하지 않다**(§5.3) — 후보 0 환경에서 돌므로 「쓰기 경로가 막혀 있다」를
    재지 못한다. 그 성질의 정본은 `DryRunCommitSeparationGateTest`(구조)이고, 비공허 측정은
    `OPEN-6E1-G4-NONVACUOUS` 로 ML 배선 뒤에 있다.
16. **일반 운영 live read probe 를 실행한 적이 없다**(§5.4는 절차뿐) — 실행은 사용자 승인 대상이다.
17. **연결 누출의 탐지 수단이 없다**(§2.6, `OPEN-6E2A-TX-BOUNDARY-LEAK-UNDER-POOL`) — 풀 도입으로 누출의
    결과가 「소켓 하나」에서 「풀 용량 소진」으로 바뀌었는데, 누출 탐지 임계값을 두지 않았다. 증상이
    보이면 회수 수단은 재기동뿐이다.
18. **권한 경계의 회귀 방어가 app E2E 가 지나는 경로에 한정된다**(§2.6,
    `OPEN-6E2A-ADAPTER-TESTS-RUN-AS-OWNER`) — production SQL 이 사는 모듈의 test 하네스가 소유자
    자격으로 돈다. 오늘의 전수 대조와 역할 풀 재구성 실측은 깨끗하지만, 새 표·새 DML 의 GRANT 누락은
    그 사각에서 조용히 지날 수 있다.
19. **§2.6 의 「기동 시 첫 연결 실패 → 즉시 기동 실패」를 잠그는 test 가 없다**
    (`OPEN-6E2A-INIT-FAIL-PREDICATE`) — 그 거동을 정하는 상수가 라이브러리 기본값과 **같은 값**이라,
    그 줄을 지워도 거동이 바뀌지 않고 어떤 test 도 두 상태를 구별하지 못한다. 약속은 우리 코드가 아니라
    **라이브러리 기본 거동**에 얹혀 있고, 판올림이 그 기본값을 바꾸면 조용히 함께 바뀐다. 잠그려면
    「역할 멤버가 아닌 사용자로 출하 조립을 띄우면 기동이 실패한다」는 측정이 필요하다.

20. **6E-2b 가 연 OPEN 다섯의 오늘 상태**(이미지 취약점 축) —
    **해소 둘**: `OPEN-6E2B-BASE-IMAGE-BUMP`(베이스 둘 상향, 6E-2c D-6E2C-2) ·
    `OPEN-6E2B-DEPENDENCY-BUMP`(JVM 보안 하한 셋, D-6E2C-3). 그 상향으로 차단 후보가 **67 → 0** 이 되고
    allowlist 등재도 0 이 됐다.
    **부분 해소 하나**: `OPEN-6E2B-OS-MATCH-PREDICATE` — 배포판 선언·실제의 정확 일치와 OS 패키지
    Result 실재는 게이트가 지지만(D-6E2C-1), 「DB 가 그 배포판을 덮는가」는 재지 않는다(§8.2).
    **잔여 둘**: `OPEN-6E2B-GRADLE-DEPENDENCY-VERIFICATION`(받아 온 바이트를 재는 것이 없다) ·
    `OPEN-6E2B-TOOL-SIGNATURE-VERIFICATION`(cosign 부재로 서명 자체는 미검증).
21. **6E-2c 가 연 OPEN 둘 — 하나는 닫혔다** — `OPEN-6E2C-OS-DB-COVERAGE`(위 부분 해소의 나머지 절반.
    게이트로 닫으려면 스캐너 경고 **문자열**에 술어를 걸어야 해 두지 않았고, §8.2 의 사람 신호와
    §8.3.1 의 사전 확인이 그 자리를 진다) · `OPEN-6E2C-BOOT-FLOOR-SUNSET` **닫힘**(2026-12-23, chore
    `boot-4-1-4-floor-sunset`) — Boot 를 **4.1.4** 로 올렸고 그 BOM 이 tomcat 11.0.30 · jackson
    2.21.9 / 3.1.9 를 들어, 카탈로그의 하한 셋(tomcat · jackson2 · jackson3)과 그 선언을 걷었다.
    **guava 하한은 남는다** — 그 좌표는 BOM 이 아니라 grpc 가 전이로 끌어오고, 올려도 닫히지 않는
    까닭은 카탈로그 `guava` 블록의 2026-10-28 실측이 든다. `BootJarSecurityFloorTest` 는 지우지
    않았다: tomcat · jackson 쪽 주장이 「선언한 하한에 닿았는가」에서 **「가족이 한 판으로 정렬됐는가」**
    (기대값의 출처 = 배포물 자신)로 바뀌었고, 그래서 **가족을 갈라 놓는** 부분 편집은 여전히 붉는다.
    가족**째** 움직이는 편집과, 부분 편집 가운데도 막지 못하는 몇 꼴은 취약점 게이트가 진다 — 그 열거는
    각 test 메서드의 「안 재는 것」에 있고, 그 게이트(`vuln-scan` 의 `scan`)는 머지의 **필수 check 가
    아니다**(필수는 `check` · `container` · `ml-engine` · `web`). 붉어도 머지를 기계로 막지 않고
    release 단계의 이미지 스캔이 막는다.

## 7. 이 문서의 표가 코드와 어긋나지 않는지 재는 법

§1.2·§1.3·§2.1·§2.2·§2.3·§3.2·§3.3·§3.4·§5.1 의 표는 **코드에서 기계 수집한 집합과 등식**이 서야
한다. 그 등식을 재는 명령 전부는 `reports/evidence/m6/6e1/commands.md` 「문서 등식」 절에 있고,
표를 고칠 때 그 명령을 다시 돌린다.

**§2.6 의 표와 §3.6 의 문면은 자리가 다르다** — 그 등식(풀 상수 넷 · 역할 전환 자리 · 거부 사실과 경계
문면 · OPEN 등재 · 접속 사용자 == DB 소유자)의 명령은 `reports/evidence/m6/6e2a/commands.md` 「문서 등식」
절에 있다. 6E-1 의 블록은 그 SHA 의 기록이라 이 절들을 재지 않는다 — **고치는 절에 맞는 블록을 돌린다.**

## 8. 이미지 취약점 스캔 — 판독 · allowlist 등재 · 만료 처리 (M6/6E-2b)

### 8.1 무엇이 어디서 도는가

별도 `vuln-scan` 워크플로가 이미지 넷을 만든 뒤 **취약점 게이트**를 돈다. 도는 때는 예약 ·
main 의 push · 손 실행 · 이미지 입력과 스캔 설정을 만지는 PR 이다. PR 에서는 비필수 check 로 보이고,
예약 run 의 실패 통지는 **그 cron 을 마지막으로 고친 사람**에게(그 사람의 Actions 통지 설정에 매인다),
push 의 것은 민 사람에게 간다. 예약 실행의 실제
빈도는 보장하지 않는다. CI `container` job 은 이미지 빌드와 위생 게이트를 그대로 지킨다.

**대상은 넷이다** — 취약점 `S-22d`(ml-serving) · `S-22e`(앱) · `S-22e2`(web) ·
`S-22e3`(프록시). 넷 다 같은 스크립트 `tools/vuln-scan-check.sh` 에 이미지 참조 · 이미지 kind ·
정책 파일 `config/quality/vuln-policy.properties` 를 인자로 준다. 기본값은 없다 — **어느 정책으로
판정했는지가 명령에 보인다**(위생 게이트와 같은 규율). 운영 반입 앞의 `tools/prod-release.sh` 도
같은 스캔을 돌고 실패하면 release 를 멈춘다.

**위생 쪽 정책 파일은 이미지마다 하나**다(`image-hygiene-policy{,-app,-web,-proxy}.properties`).
web·proxy 두 파일은 같은 갈래(`runtime.kind=caddy-site`)를 쓰고 **값만** 다르다 — 판정 형태가 같은
것을 두 벌로 만들지 않는다. 그 갈래의 「금지」는 **빌더 누출·베이스 교체**(실행 파일 축)와 **싣고
있는 내용**(web: 소스맵·소스·`.env` 부재 · proxy: 키·인증서 재료 부재)이다.

게이트는 이미지에서 CycloneDX SBOM 을 먼저 만들고, **그 SBOM 을 입력으로** 스캔한다. 이미지를 두 번
읽지 않으므로 보관한 SBOM 과 판정 대상이 어긋날 자리가 없다.

첫 ml-serving 스캔은 조건이 없고, 나머지 셋은 취소되지 않았고 trivy 설치와 자기 이미지 빌드가
성공했을 때 돈다. 앞 스캔이 붉어도 나머지 스캔은 각자의 조건이 맞으면 돌고, 하나라도 붉으면 run 도
붉다. 그 조건식 · **job 의 step 열(차례까지)과 step 의 id** · **step · job · 워크플로 뿌리가 지는 키의
집합**은 `tools/vuln-scan-workflow-check.sh` 가 든 것과 같아야 한다 — 실패를 삼키는 키나 환경 값 · 셸을
달거나, step 을 옮기고 끼우고 지우면 CI `container` job 의 그 게이트가 붉다(조건을 진 스캔을 제 빌드
앞으로 옮기면 그 스캔은 붉지 않고 **조용히 건너뛴다** — 차례를 드는 까닭이다. 면제의 자리는 §8.4 의
allowlist 하나다). job 에는 시간 상한이
있다(값의 정본은 워크플로다). 실행된 스캔이 하나라도 있으면 SBOM 보관 step 은 실패 뒤에도 돈다.

SBOM 넷은 `S-22f` 가 artifact `sbom-cyclonedx` 로 올린다(보존 90일). **스캔이 막아도 올라가고,
스캔이 아예 돌지 않은 회차에는 올리지 않는다** — 뒷부분이 중요하다: 빌드가 실패해 스캔까지 가지도
못한 회차에 「SBOM 없음」으로 한 번 더 붉히면, 로그를 처음 보는 사람이 원인을 한 칸 더 쫓아야 한다.

판정은 **JSON 결과 집합**에 건다. 사람이 읽는 표를 grep 하지 않는다 — 표는 폭에 따라 열이 잘리고
severity 낱말이 다른 칸에도 나와 술어가 스타일 하나로 열린다.

### 8.2 통과·실패를 읽는 법

종료 코드가 정본이다 — **0 통과 · 1 차단 · 2 정책·도구·사용법 오류 또는 판정 불가**. 2 는 「취약점이
있다」가 아니라 **「재지 못했다」**이므로 처방이 다르다. 2 로 끊는 경우는 —

| 사유 | 무엇을 본다 |
|---|---|
| 정책 값 모양·중복 키·빈 값, allowlist 행 모양 | 그 줄. 게이트 문면이 키 이름과 값을 그대로 말한다 |
| 도구 부재, 또는 도는 trivy 판이 정책 핀과 다름 | 설치 step 과 `tool.trivy.version` |
| **암묵 입력 발견** — `TRIVY_*` 환경변수가 설정돼 있다 | 누가 그것을 세웠는지. **면제 축은 allowlist 하나뿐이어야 한다**(§8.4) |
| **양성 대조 하한 미달**(SBOM 구성요소 · 나열 패키지) | 스캐너가 왜 못 읽었는지. 올리거나 등재할 일이 **아니다** |
| **취약점 DB 메타데이터** 부재·판독 불가·노후·**미래 시각** | DB 를 받았는지, 상류 공시 상태, 시계 |
| **배포판 선언 불일치**(스캔이 읽은 `.Metadata.OS` ≠ 정책의 `scan.os.*`) | 베이스를 올렸는가. 올렸으면 **같은 커밋에서** 그 두 키를 올린다(§8.3.1). 안 올렸으면 스캐너가 다른 것을 읽었다 |
| **배포판 메타데이터 부재**, 또는 그 배포판의 `Class=os-pkgs` Result 가 0 | OS 층을 아예 분석하지 않았다. 「차단 0」이 **공허하게 참**인 상태다 |
| **trivy 자신의 치명 오류** — DB·Java DB 다운로드 실패, 이미지 판독 실패 | 네트워크·레지스트리 접근 |
| **이미지를 로컬에서 찾지 못함** | 그 태그가 빌드됐는지(앞 step) |
| **allowlist 파일이 없음**(정책이 가리키는데 실재하지 않음) | 경로와 그 파일 |
| **모르는 이미지 kind**(정책의 `scan.kinds` 밖) | 명령의 둘째 인자 |
| **GNU `date` 부재** | 그 호스트에서는 만료 검사가 설 수 없다 |
| **스캐너가 쓴 JSON 을 읽지 못함**(잘림·모양 다름) | 그 파일. 스캔이 중간에 끊겼을 수 있다 |

**그 밖의 비-0 도 「판정 불가」로 읽는다.** 이 게이트는 `set -euo pipefail` 아래 돌고, 위 표에 없는
실패(예: 보고서 디렉터리를 만들지 못함)는 그 자리에서 비-0 으로 끊긴다 — **차단이 아니다.** 종료 코드가
1 이 아니면 §8.3·§8.5 가 아니라 「무엇이 재기를 막았는지」를 본다.

**exit 1 은 둘로 갈린다 — 처방이 다르다.**
- **미등재 finding** → §8.3(올리거나 등재한다).
- **allowlist 자체의 문제**(만료 경과 · 만료일이 상한 밖 · stale) → **§8.5**. 올릴 것이 아니라 그 줄을
  고치거나 지우는 일이다. 게이트 문면이 어느 쪽인지 그대로 말한다.

판정 불가(2)가 「차단(1)」과 갈리는 것이 핵심이다. exit 1 을 보면 §8.3·§8.5 로 가지만, exit 2 에서 할
일은 **스캔이 왜 비었는지 보는 것**이다.

통과·실패와 무관하게 마지막 `-- 실측 요약 --` 블록이 그 실행이 실제로 무엇을 봤는지 전부 담는다 —
정책 파일 · kind · **이미지 ID**(태그가 아니라 그 순간의 이미지 — containerd 이미지 저장소에서는
attestation 을 담은 index 다이제스트라 같은 바이트를 다시 구우면 달라진다, 2026-10-28) · trivy 판 ·
**취약점 DB 판과 갱신 시각** ·
SBOM 구성 요소 수와 하한 · **스캔이 분석한 패키지 수와 하한** · 전체 finding 수 · 차단 후보 수 ·
allowlist 등재 수와 이번에 적용된 수 · 미등재 수.

「통과」를 읽을 때 **수치 둘을 함께 본다** — SBOM 구성 요소 수(입력 쪽)와 **결과가 나열한 패키지 수**
(결과 쪽). 둘은 다른 축이다: SBOM 이 멀쩡해도 스캔이 서지 않으면 결과만 빈다. 어느 쪽이든 하한에 닿으면
게이트가 exit 2 로 끊지만, 하한 **가까이**로 떨어진 것은 게이트가 말해 주지 않으므로 사람이 본다.

**결과 쪽 수치가 재지 않는 것**: 그 수는 trivy 가 **나열한** 패키지이지 **DB 와 맞춰 본** 패키지가
아니다. SBOM 의 OS 판이 DB 와 어긋나면 trivy 는 경고만 내고 finding 이 크게 주는데(실측 454 → 6) 나열
수는 그대로다.

**게이트가 지는 것은 그 축의 절반이다**(M6/6E-2c, `OPEN-6E2B-OS-MATCH-PREDICATE` **부분 해소**).
요약의 `os=` 줄이 스캔이 읽은 배포판과 정책이 선언한 배포판을 나란히 싣고, 둘이 어긋나거나 그
배포판의 OS 패키지 Result 가 (패키지를 담은 채로) 없으면 **exit 2** 다. 그래서 **아무도 모르게
배포판이 바뀌는 일**은 막힌다 — 정책을 같은 커밋에서 올리지 않으면 게이트가 선다.

**막히지 않는 것**: 정책에 **그 바뀐 배포판을 그대로 옮겨 적으면** 게이트는 통과한다. 스캐너의 DB 가
그 배포판을 **덮지 않아도** 그렇다(`OPEN-6E2C-OS-DB-COVERAGE`). 실측 — SBOM 의 OS 판을 `99.0` 으로
바꾸고 `scan.os.name.ml-serving=99.0` 으로 맞추면 **exit 0**, findings 284 → 6. 술어는 「선언과 실제가
같은가」를 보지 「그 배포판에 DB 가 있는가」를 보지 않는다.

**그래서 사람의 신호는 그대로 남는다**: **`findings_total` 이 앞 회차보다 크게 줄었는데 나열 수는
그대로인 조합**은 게이트가 아니라 **사람이 잡아야 하는 신호**다 — 특히 베이스 이미지를 올린
직후(배포판이 바뀌는 순간)에 그렇다. 그때 함께 보는 것은 trivy 의 stderr 경고(`not on the EOL list`
류 — 그 배포판을 모른다는 뜻)다. 이 축을 게이트로 닫으려면 스캐너의 경고 **문자열**에 술어를 걸어야
하는데, 그것은 스타일 하나로 열리는 그 종류라 두지 않았다.

차단일 때는 `미등재 차단 대상` 목록이 `취약점 ID|패키지|severity|설치판|수정판` 형태로 먼저 나온다.
그 다섯째 칸이 곧 처방이다 — **수정판이 있는 것만 차단**하기 때문이다.

### 8.3 붉어졌을 때 — 처방은 두 갈래다

1. **올린다(원칙).** OS 패키지면 Dockerfile 의 베이스 다이제스트를, JVM 의존이면 버전 카탈로그·Boot
   BOM 을 올린다. 올리면 해당 finding 이 사라지고, 그 CVE 를 덮던 allowlist 등재가 **stale 로 붉어져**
   같은 PR 에서 치우게 된다. 상향과 정리는 한 번에 끝난다.
   **셋째 갈래 — 우리가 빌드하는 바이너리**(chore 2026-10-29 부터 web·proxy 의 `usr/bin/caddy`). finding 의
   Target 이 그 바이너리이고 패키지가 `stdlib` 이면 golang 빌더 다이제스트(두 Dockerfile 의 `caddy-build`
   stage `FROM`, 같은 값)와 `docker/caddy/go.mod` 의 `go` 줄을, Go 모듈이면 `docker/caddy/` 에서
   `go get <모듈>@<수정판> && go mod tidy` 로 `go.mod`·`go.sum` 을 올린다(그 빌더 이미지 안에서, `GOTOOLCHAIN=local`).
   caddy 판 자체는 상류 릴리스를 따른다 — 상류가 고친 판을 내면 `go get github.com/caddyserver/caddy/v2@<판>`
   과 두 Dockerfile 의 `org.bidvector.caddy` 라벨·`CADDY_VERSION` 을 함께 옮긴다. 두 이미지의 바이너리가
   같은지는 `tools/local-tls-build.sh` 의 sha256 등식이 잡는다.
   **넷째 갈래 — 베이스가 수정판을 담지 않을 때 런타임 stage 에서 OS 패키지 하한을 직접 올린다**
   (chore 2026-11-05 부터 app·ml-serving 의 `apt`·`libapt-pkg*`). **조건**: finding 이 OS 패키지인데
   **같은 태그의 최신 index 가 수정판을 담지 않는다** — 그때는 **1 의 첫 길**(베이스 다이제스트)이 닫는
   것이 0 이다. 이 조건은 말이 아니라 숫자로 확인한다(최신 index 의 그 패키지 판·배포판 문자열·패키지 수를
   앞 회차와 대조). **처방**: 그 이미지의 **runtime stage 에서** 지목한 패키지만 `apt-get install
   --only-upgrade`(`--no-remove` 와 `-o Acquire::Retries=3` 를 함께, 재시도 없는 네트워크 의존을 만들지
   않는다) 로 올리고, 하한을 **같은 RUN 안의 별개 술어**(`dpkg --compare-versions … ge <하한>`)로
   단언한다 — 후보가 하한 아래면 그 자리에서 빌드가 비-0 이다. **실패 양태가 둘인 것을 알고 읽는다**:
   하한 미달은 `exit 1` 에 「하한 … 미만이다」 문면이고, 아카이브 상태가 제거를 요구하면 `--no-remove`
   가 **exit 100** 으로 끊는다(오늘은 「0 to remove」라 발화하지 않는다). 후자면 같은 `install` 을
   `--dry-run` 으로 돌려 해결기가 **무엇을 지우려 했는지** 보고, 지목 집합을 좁히거나 아래 **2(등재)**
   로 간다 — `--no-remove` 를 빼서 통과시키지 않는다. **자리**: `docker/app.Dockerfile` ·
   `docker/ml-serving.Dockerfile` 의 runtime stage(builder stage 에 넣지 않는다 — 그 layer 는 출하
   이미지에 없다). 하한을 `pkg=<판>` 정확 고정으로 쓰지 않는다: pocket 이 다음 판으로 갈아치우는 날
   모든 빌드가 붉어진다. `apt-get upgrade` 로 넓히지도 않는다 — `base-files` 가 움직이면 §8.3.1 의 4
   가 함께 강제된다. 이 갈래는 **배포판 아카이브에 수정판이 이미 있을 때만** 선다(없으면 §8.3 의
   **2 — 등재한다**로 간다. 1 안의 하위 갈래 번호가 아니다).
   베이스가 나중에 수정판을 담으면 이 하한은 조용한 no-op 이 되므로 §8.3.1 의 5 가 그 처분을 맡는다.
2. **등재한다(유예).** 지금 올릴 수 없으면 사유와 만료일을 적어
   `config/quality/vuln-allowlist.properties` 에 넣는다. 등재는 **면제가 아니라 기한부 유예**다.

차단 문턱 자체를 낮추는 것(`block.severities` 축소 · `block.only-fixed` 뒤집기)은 처방이 아니다.
그 변경은 **다른 모든 이미지의 판정을 함께 바꾸고**, 덮고 있던 등재들을 한꺼번에 stale 로 만든다.

### 8.3.1 베이스 이미지를 올릴 때 — **같은 커밋에서 배포판 선언도 올린다**

정책의 `scan.os.family.<kind>`·`scan.os.name.<kind>` 는 스캔이 읽은 `.Metadata.OS` 와 **정확히** 일치해야
한다. debian 의 point release 가 바뀌기만 해도(12.9 → 12.15) 게이트는 exit 2 로 끊는다. **이것은 번거로움이
아니라 이 축의 목적**이다 — 「배포판이 바뀌었는데 아무도 모름」을 막는다.

**다만 이 강제는 `Name` 문자열이 바뀌는 배포판에서만 선다.** debian 은 point release 가 그 문자열이라 베이스를
올리면 정책 편집이 강제된다. **ubuntu LTS 는 강제되지 않는다** — `24.04` 는 같은 태그의 새 index 로 패키지가
통째로 바뀌어도 `Name` 이 그대로다(M6/6E-2c 의 앱 베이스 상향이 실제로 그 경우였고, 정책 편집 없이 통과했다).
그쪽에서 베이스 교체를 잡는 것은 **위생 게이트의 layer 체인**(아래 3)이지 이 축이 아니다.

상향 커밋은 그래서 늘 다섯을 함께 움직인다(4·5 는 해당할 때):

1. Dockerfile 의 `FROM`(stage 마다) — 다이제스트까지
2. 같은 파일의 `LABEL org.bidvector.baseimage`(보조 정보지만 어긋나면 diff 에서 거짓말을 한다).
   web·proxy 는 라벨이 **둘**이다 — `org.bidvector.caddy` 도 caddy 판을 손으로 적는다(셋째 갈래)
3. `config/quality/image-hygiene-policy*.properties` 의 `base.image.digest`
4. 배포판이 바뀌었으면 `config/quality/vuln-policy.properties` 의 `scan.os.*`
5. **그 이미지에 런타임 stage 패키지 하한(넷째 갈래)이 있으면 치울지 판단한다** — 새 베이스가 그
   수정판을 담았으면 그 `RUN` 은 조용한 no-op 이 된다(하한 단언은 그때도 참이므로 **어떤 게이트도
   끊지 않는다**). 판단은 재서 한다: 새 베이스에서 그 패키지의 판이 하한 이상이고 스캔 결과에 그 CVE
   가 없으면 `RUN` 과 주석을 함께 지운다(네트워크 의존 하나와 빌드 시점 가변 입력 하나가 같이
   사라진다). 아직 아래면 하한을 그대로 둔다. 남길 때도 지울 때도 그 판단을 상향 커밋 문면에 적는다.

**4 는 기계적으로 옮겨 적지 않는다.** 새 값을 적기 **전에** 둘을 본다 — ⓐ 그 회차의 `findings_total` 이
앞 회차와 비교해 무너지지 않았는가(크게 줄었는데 나열 수가 그대로면 DB 가 그 배포판을 못 덮는 신호다)
ⓑ trivy stderr 에 그 배포판을 모른다는 경고(`not on the EOL list` 류)가 없는가. 게이트는 「선언과 실제가
같은가」만 보므로, **바뀐 값을 그대로 옮겨 적는 행위가 곧 그 확인을 건너뛰는 길**이다
(`OPEN-6E2C-OS-DB-COVERAGE`).

4 를 빠뜨리면 취약점 게이트가 **그 자리에서** 고칠 키 이름을 대며 끊는다(실측 — M6/6E-2c 가 상향 전에 한 번
일부러 재 봤다). **1 과 3 은 위생 게이트가** layer 체인에서 끊는다.

**2(LABEL)는 어떤 게이트도 읽지 않는다 — 리뷰가 진다.** `tools/image-hygiene-check.sh` 는 그 라벨을
요약에 `base-label(보조)=…` 로 찍기만 하고 어떤 비교에도 쓰지 않는다(저장소 전체에서 그 라벨을 읽는
다른 자리도 없다). 그래서 **라벨만 옛 다이제스트로 남아도 전부 초록**이고, 그 상태의 Dockerfile 은
자기 `FROM` 에 대해 거짓말을 한다. 2 는 diff 에서 사람이 본다. **5 도 같은 성질이다** — no-op 이 된
하한은 초록이라, 치울 기회는 베이스를 올리는 그 커밋에 한 번 온다.

**위생 정책의 실측 주석도 함께 다시 잰다** — 크기 · 의존 layer 항목 수 · 금지/필수 실행 파일. 특히
`required.executables`(오늘은 `curl`)는 **새 베이스에서 사라질 수 있고**, 그러면 증상은 compose
healthcheck 의 타임아웃이라 원인이 멀다.

### 8.4 allowlist 등재

한 줄의 형식은 이렇다 —

```
allow|<이미지 kind>|<취약점 ID>|<패키지 이름>=<만료일 YYYY-MM-DD> <사유>
```

키를 **내용**에서 뽑는다(좌표를 키로 쓰지 않는다). kind 가 키의 성분인 이유는 같은 CVE 가 두 이미지에서
서로 다른 판단을 받을 수 있기 때문이다 — ml-serving 의 debian 패키지와 앱의 ubuntu 패키지는 수정판이
들어오는 경로가 다르다. 게이트는 **자기 kind 의 등재만** 적용하므로, 한쪽에 적은 등재가 다른 쪽을
조용히 덮지 않는다.

사유는 **무엇을 하면 없어지는가**를 적는다 — 「영향 없음」 같은 판단만 적힌 등재는 만료일이 와도
무엇을 해야 할지 알려주지 않는다. 사유 없는 등재는 정책 오류(exit 2)다.

만료일 상한은 정책의 `allowlist.max-days` 다. 그보다 먼 날짜는 **무기한 면제의 다른 이름**이라 게이트가
거부한다 — 상한을 넘겨야 할 사정이 생기면 날짜가 아니라 정책 값을 고치고, 그 편집이 diff 에 보인다.

### 8.4.1 면제 축은 이 파일 **하나뿐**이다 — 게이트가 그것을 확인한다

trivy 에는 allowlist 말고도 finding 을 지우는 자리가 셋 더 있다: 작업 디렉터리의 `trivy.yaml`,
작업 디렉터리의 `.trivyignore`, 그리고 `TRIVY_*` 환경변수. 그 셋으로 지워진 finding 은 **게이트가 받는
결과 집합에서 아예 사라지므로** 미등재 검사도 stale 검사도 보지 못한다 — 만료도 사유도 없는 면제다.
저장소 루트에 `.trivyignore` 한 줄이면 §8.5 의 마감 장치가 통째로 무력해진다.

그래서 게이트는 **다섯 겹으로** 닫는다 —
1. `TRIVY_*` 환경변수가 하나라도 있으면 **exit 2 로 거부**한다(지우지 않는다 — 지우면 누가 무엇을
   주려 했는지가 로그에서 사라진다). 이 게이트는 그 변수를 하나도 세우지 않으므로, 발견되는 것은
   전부 바깥에서 온 것이다.
2. trivy 를 **빈 임시 디렉터리**에서 돌린다 — 그 두 파일이 cwd 에 없다.
3. 그래도 `--config`·`--ignorefile` 로 **빈 파일을 명시**한다(두 호출 모두) — 기본 탐색이 안 일어난다.
4. `--cache-dir` 를 샌드박스 안 빈 디렉터리로 **고정**한다 — `XDG_CACHE_HOME`·`HOME` 로 심은 DB 가
   쓰이지 않고, 「실행마다 받는다」가 술어가 아니라 **구성으로** 참이 된다.
5. `--module-dir` 를 샌드박스 안 빈 디렉터리로 **고정**한다 — `$HOME/.trivy/modules` 의 WASM 모듈은
   post-scan 으로 결과를 고칠 수 있다.

**겹이 다섯인 것은 열거를 늘린 결과가 아니다.** 매번 같은 수를 뒀다 — **그 입력의 자리를 우리가 정한다**
(`--ignorefile`·`--cache-dir`·`--module-dir`). 환경변수만 열거로 막았고, 그래서 그 하나가 가장 약하다.

**운영자가 저장소 루트에 `.trivyignore` 나 `trivy.yaml` 을 두는 것은 효과가 없다.** 면제가 필요하면
§8.4 의 등재로 간다 — 거기에만 만료와 사유와 stale 이 걸린다.

### 8.5 만료와 stale — 게이트가 끊는 세 경우

| 경우 | 무엇이 일어났나 | 처방 |
|---|---|---|
| 만료 경과 | 유예 기간이 끝났다 | §8.3 의 1 로 간다. 다시 미루려면 **사유를 새로 쓰고** 날짜를 옮긴다 |
| 만료일이 상한보다 멂 | 기한부 유예가 아니다 | 상한 안으로 당긴다 |
| stale(맞는 finding 없음) | 이미 해소됐거나, 애초에 아무 것도 덮지 않았다 | **그 줄을 지운다** |

만료·상한 검사는 **모든 kind 의 등재**에 걸린다(날짜는 이미지와 무관한 성질이다) — 한 번의 실행이 모든
만료를 잡는다. stale 검사만 그 실행의 kind 에 한정된다.

stale 은 「조용히 남는 면제」를 막는 축이다. 해소된 CVE 의 등재를 남겨 두면 다음에 **같은 CVE 가 다른
경로로 돌아왔을 때 게이트가 말없이 통과**시킨다.

**등재가 0 이면 stale 검사는 아무것도 재지 않는다**(M6/6E-2c 부터가 그 상태다). 그동안 이 검사는 덤으로
「스캔이 아예 서지 않음」까지 덮고 있었다 — 결과가 비면 등재 전부가 stale 로 붉었으므로. 그 그물은 등재와
함께 사라졌고, 그 자리는 양성 대조 둘(SBOM 구성요소 수 · 나열 패키지 수)과 **OS 매칭 술어**(§8.2 의 `os=`
줄)가 진다. 등재 0 을 「검사가 없다」로 읽지 않는다.

### 8.6 도구와 취약점 DB

trivy 는 공식 릴리스 바이너리를 직접 받는다 — 버전 · 자산 이름 · SHA-256 이 전부 정책 파일에 있고
(`tool.trivy.*`), 설치 step 은 **저장소에 핀한 체크섬**과 대조해 어긋나면 비-0 으로 끊는다. 릴리스가
함께 내는 체크섬 목록과 대조하는 것이 아니다 — 자산이 바뀌면 그 목록도 함께 바뀌므로 목록 대조는
바뀐 것을 잡지 못한다. `aquasecurity/trivy-action`·`setup-trivy` 는 쓰지 않는다(2026-03-19 공급망
사고에서 먼저 무너진 자리이고, 액션 안의 도구 버전이 워크플로에 보이지 않는다).

**버전을 올릴 때**: 새 버전의 자산을 받아 공식 체크섬 목록과 대조한 값을 `tool.trivy.sha256` 에 적고,
`tool.trivy.version`·`tool.trivy.asset` 을 함께 고친다. 셋 중 하나만 고치면 설치가 그 자리에서 실패한다.

취약점 DB 는 **실행마다 받는다**. 새 CVE 공시가 있어도 저장소를 건드리지 않은 PR 의 필수 check 는
그 까닭으로 붉지 않는다. 붉는 자리는 `vuln-scan` 워크플로의 run 이고 GitHub 실패 통지가 간다.
경로 필터에 걸려 PR 에서도 실행됐다면 그 결과는 비필수 check 로 보인다 — **머지하는 쪽은 필수만이
아니라 뜬 check 전부를 읽는다**(필수가 아니므로 붉어도 GitHub 은 머지를 막지 않는다).
**운영 반입 앞의 release 게이트는 그대로 멈춘다.** 처방은 §8.3 둘 중 하나이고, 어느 DB 로
판정했는지는 요약 줄의 `vuln-db-updated-at` 이 남긴다.

### 8.7 이 절이 약속하지 않는 것

1. **이미지 서명·레지스트리 push 가 없다.** 이 게이트는 **로컬에서 방금 만든 이미지**를 잰다 —
   배포본과 같은 바이트임을 보증하는 장치(서명·다이제스트 승격)는 아직 없다.
2. **Gradle 의존성 검증·락이 없다**(`OPEN-6E2B-GRADLE-DEPENDENCY-VERIFICATION`). jar 쪽 finding 은
   「해결된 의존 그래프에 무엇이 있나」를 이미지에서 사후로 보는 것이고, **받아 온 바이트가 기대한
   것인지**는 아직 아무것도 재지 않는다.
3. **멀티아키를 보지 않는다**(`OPEN-6C-MULTIARCH`) — 빌드한 플랫폼의 이미지만 잰다.
4. **등재가 0 이다 — 유예가 없다**(M6/6E-2c). 6E-2b 가 기한부로 유예한 67건은 베이스 이미지 상향
   (`OPEN-6E2B-BASE-IMAGE-BUMP`)과 JVM 보안 하한(`OPEN-6E2B-DEPENDENCY-BUMP`)으로 **전부 해소**했고,
   CRITICAL 10건의 기한 2026-10-31 은 미루지 않고 소진했다. 두 이미지 모두 차단 후보 0 이다.
   **남은 HIGH/CRITICAL 이 없다는 뜻은 아니다** — ml-serving 에는 아직 상당수가 있고, 차단 대상이 아닌
   이유는 하나다: **수정판이 공시되지 않았다**(`block.only-fixed=true`). 상류가 수정판을 내는 날
   이 게이트가 저절로 붉어지고, 그때 할 일은 §8.3 의 1 이다.
5. **그래서 「통과」는 「취약점 없음」이 아니다.** 요약의 `findings_total` 과 `차단후보` 는 다른 수다 —
   앞은 전부, 뒤는 **차단 문턱 안에서 고칠 수 있는 것**이다. 보고할 때 둘을 섞지 않는다.
6. **OS 매칭 술어는 「배포판이 바뀌었다」를 강제할 뿐 「DB 가 그 배포판을 덮는다」를 보증하지 않는다**
   (`OPEN-6E2C-OS-DB-COVERAGE`). §8.2 의 사람 신호와 §8.3.1 의 사전 확인이 그 절반을 진다.


## 9. 로컬 패키징 — web 정적 이미지 · 리버스 프록시 · 로컬 TLS (M7/7F-local)

이 절은 **로컬에서 재현되는 것만** 적는다. 실 도메인·공개 DNS·운영 인증서·반입 절차는 7F 본편의
`docs/runbook/m7-7f-production.md` 에 있다. 프록시 설정은 7F 본편에서 **공유 본문**(`docker/proxy.site.caddy`)과
site 파일 둘(로컬 `docker/proxy.Caddyfile` · 운영 `docker/proxy.prod.Caddyfile`)로 나뉘었다 — 로컬 거동은 그대로다.

### 9.1 무엇이 어디서 도는가

로컬 프로필은 **기본 compose 파일을 고치지 않고 덧쓰기 파일 하나를 더해** 만든다 —
`-f docker/compose.yaml -f docker/compose.local-tls.yaml`. 그래서 CI `container` job 의 기존
step 들(기본 파일 하나만 쓰는 기동·스모크·리허설)은 명령도 거동도 그대로다.

| 자리 | 무엇을 든다 |
|---|---|
| `docker/web.Dockerfile` · `docker/web.Caddyfile` | web 정적 이미지. 번들을 **이미지 안에서** 만든다(`npm ci` → `vite build`) — `docker build` 한 번으로 이미지가 나온다. 베이스 둘 다 다이제스트 고정, non-root(uid 10001), `/srv` 는 root 소유 읽기 전용 |
| `docker/proxy.Dockerfile` · `docker/proxy.Caddyfile` | 리버스 프록시. 경로 규칙 셋 · 보안 헤더 · `tls internal`(실행 시 발급) · 접근 로그에서 헤더 삭제 |
| `docker/compose.local-tls.yaml` | 덧쓰기 — `web`·`proxy` 를 더하고 `app`·`ml-serving` 의 host publish 를 **비운다**(`!override []`). **망을 둘로 가른다**(아래) |
| `tools/local-tls-env.sh` · `tools/local-tls-build.sh` | 값 기본값과 이미지 빌드의 **단일 출처**. CI 의 S-21c 와 스모크가 **둘 다** 이 빌드 진입점을 지난다 |
| `tools/local-tls-smoke.sh` | 올리고 재고 **반드시 내린다**(`down -v` + 잔여 0 계수). CI `container` job 의 S-26 이 같은 스크립트를 돈다 |

**host 포트를 여는 것은 프록시 하나**이고 루프백(`127.0.0.1`)에만 연다. app·postgres·web·
ml-serving 은 compose 내부망에만 있다.

**망이 둘이다**(검토 r1 vr F-1 로 들어온 구조) — `edge`(proxy ↔ web)와 `default`(proxy ↔
app·postgres·ml-serving). **둘 다에 붙는 것은 proxy 하나**다. web 은 정적 파일만 건네므로 app 에 닿을
이유가 없고, 닿을 길도 두지 않는다: web 컨테이너에서는 `app` 이라는 이름이 **해석되지 않는다**.
앞 판은 web 도 app 과 같은 망에 있어서 `web.Caddyfile` 에 `reverse_proxy app:<관리포트>` 한 블록이면
프록시 https 로 관리 표면이 무인증 200 으로 나왔다(실측) — 그 자리를 망으로 닫았다. 스모크 (A4) 가
축 셋(망 교집합 공집합 · web 의 상류 수 0 · web→app 실제 연결 불가, 각각 양성 대조 동반)을 잰다.
`edge` 는 `internal: true` 라 web 은 바깥으로도 나가지 않는다(스모크가 그 값을 단언한다).

**망으로 닫은 것은 web 경로뿐이다.** proxy 는 app 과 같은 망에 있어야 하고(그것이 프록시의 일이다),
관리 포트는 app 과 **같은 컨테이너·같은 IP** 에 있으므로 망으로는 가를 수 없다 — (A4) ⓒ 의 양성
대조가 `proxy → app 관리 포트 200` 으로 그 사실을 증명한다. 그 경로의 방어는 앞으로도 **설정층
둘**이다: (A3) 의 상류 집합 등식(적응된 설정의 `dial` 이 web·app API 포트 둘뿐)과 (E) 의 응답층
404. 구조가 아니라 설정이라는 사실을 여기 적어 둔다(검토 r2 cr O-2).

**전제 하나** — 덧쓰기 파일이 `!override` 로 publish 를 비우므로 **그 태그를 아는 compose** 가 필요하다
(Compose v2.24 이후). 더 낮은 판에서는 그 자리에서 파싱이 실패한다 — 조용히 publish 가 남지 않는다.

### 9.2 올리는 법

한 명령이 올리고 재고 내린다 — 평소 쓰는 경로다:

```
./tools/local-tls-smoke.sh
```

**전제 하나** — `bidvector/app:local` 이미지가 있어야 한다(이 스크립트는 Gradle 을 돌리지 않는다).
없으면 스크립트가 그 자리에서 다음 둘을 알려주고 멈춘다:

```
./gradlew --no-daemon :app:bootJar
docker build -f docker/app.Dockerfile -t bidvector/app:local .
```

띄운 채로 화면을 보려면 **같은 값 조각을 읽어** 직접 올린다. 값 기본값의 정본은
`tools/local-tls-env.sh` **하나**이고(compose 는 `${VAR:?}` 로 요구만 하고, Caddyfile 은 포트 기본값을
적지 않는다), 아래처럼 그 조각을 `source` 하면 스크립트와 같은 값으로 뜬다 — 이미 내보낸 값은 덮지
않으므로 필요한 것만 먼저 export 하면 된다. 다만 Caddyfile 의 포트 참조 자신은 fail-closed 가 아니어서
**compose 를 거치지 않고 이미지를 bare 로 띄우면 Caddy 자기 기본값으로 뜬다**(그 경우는 프록시가 web 에
닿지 못하는 것으로 드러난다):

```
. tools/local-tls-env.sh
docker compose -f docker/compose.yaml -f docker/compose.local-tls.yaml up -d proxy
# 내릴 때 (볼륨까지)
docker compose -f docker/compose.yaml -f docker/compose.local-tls.yaml down -v
```

이미지만 다시 굽고 싶으면 **빌드 진입점 하나**를 쓴다(CI 의 S-21c 가 돌리는 것과 같은 명령이다 —
빌드 정의가 compose 한 자리에 있다는 뜻이 이것이다):

```
./tools/local-tls-build.sh
```

**web·proxy 의 입력(Dockerfile·Caddyfile·번들)을 고친 뒤에는 이 빌드를 먼저 돌린다.** 스모크는
「앞선 빌드가 만든 바이트 == 지금 태그 == 재빌드 결과」를 단언하므로, 입력을 고치고 스모크만
돌리면 그 등식에서 먼저 끊긴다(「재빌드로 이미지 내용이 바뀌었다(layer 사슬 또는 config) …」).
CI 에서는 S-21c 가 앞서 있어 늘 성립하는 단언이고, 깨지는 것은 **로컬에서 빌드를 건너뛸 때**다
(검토 r2 vr R2-L1).

**그 등식이 재는 값은 `docker image inspect` 의 `.Id` 가 아니라 layer 사슬 + config 의 해시**다
(chore 2026-10-28). `.Id` 의 뜻이 데몬의 이미지 저장소에 따라 갈리기 때문이다 — containerd 이미지
저장소에서는 태그가 provenance attestation 을 담은 manifest list 를 가리키고 `.Id` 는 그 index
다이제스트라 **같은 바이트를 다시 구워도 매번 달라진다**(러너 `ubuntu-latest` 가 24.04 → 26.04 로
바뀐 날 실측: run 40528127458 에서 manifest·config 는 같고 index 만 달라 등식이 깨졌다). 지문은
바이트만 담으므로 그 축에서 자유롭다 — 정본 주석은 `tools/local-tls-env.sh` 의
`bidvector_image_fingerprint` 다.

`up -d proxy` 하나로 의존(app → postgres, web)이 함께 뜬다. **ml-serving 은 뜨지 않는다** — 이
프로필의 상류가 아니다(그 이미지 빌드를 로컬 패키징의 전제로 만들지 않는다).

도메인은 환경변수고 **기본값은 `localhost`** 다(기본값의 자리는 `docker/proxy.Caddyfile` 하나).
운영 도메인 값은 저장소에 없다 — 다른 이름으로 띄우려면 `BIDVECTOR_PROXY_DOMAIN` 을 내보낸다.

### 9.3 로컬 CA 를 신뢰하는 법

프록시가 **실행 시** 로컬 CA 와 인증서를 만든다(저장소에 키도 인증서도 없다). 뿌리 인증서를 꺼낸다:

```
docker compose -f docker/compose.yaml -f docker/compose.local-tls.yaml \
  exec -T proxy cat /data/caddy/pki/authorities/local/root.crt > /tmp/bidvector-local-root.crt
```

- **curl**: `--cacert /tmp/bidvector-local-root.crt` 를 붙인다. 스모크가 쓰는 형태와 같다 —
  `-k` 를 쓰지 않는다(그러면 TLS 가 서 있는지 없는지를 구분하지 못한다).
- **브라우저**: 그 파일을 OS·브라우저의 신뢰 저장소에 「신뢰하는 루트 인증 기관」으로 넣는다.
  명령은 OS 마다 다르고 **이 문서는 그 명령을 대신 돌리지 않는다** — 사람의 신뢰 저장소를 바꾸는
  일이라 각자 확인하고 넣는다.
- **다시 띄우면 달라진다** — 프록시에 볼륨을 붙이지 않았으므로 컨테이너를 다시 만들면 CA 가 새로
  생긴다(잔여 0 의 대가다). 그래서 브라우저 신뢰 저장소에 넣은 뿌리는 재기동 뒤 낡는다. 오래
  쓰려면 `/data` 에 named volume 을 붙이는 선택이 있지만, 그러면 「내린 뒤 잔여 0」이 깨지므로
  **그 선택은 이 프로필의 기본이 아니다.**

### 9.4 경로 규칙 — 무엇이 어디로 가고 무엇이 막히나

| 요청 | 어디로 | 왜 |
|---|---|---|
| `/` · 그 밖의 모든 경로 | web 정적 → 없으면 셸(`/index.html`) | react-router 의 클라이언트 라우트가 서버에 파일이 없다 |
| `/api/**` | app 의 **API 포트** | 경로를 자르지 않고 그대로 넘긴다(openapi 의 경로가 `/api/...` 다) |
| `/actuator*` | 프록시가 404 | 명시적 차단. **구속력 있는 차단은 상류 집합**이다 — 이 프록시의 상류는 web 과 app API 포트 둘뿐이고 관리 포트는 상류가 아니다 |
| 평문 http | 거부 | https 리스너 하나만 열린다. 평문 리스너가 없어 핸드셰이크에서 끊긴다 |

응답 헤더는 프록시 한 자리에서 정한다(`defer` 로 상류 값을 덮는다): `X-Content-Type-Options` ·
`Referrer-Policy` · `X-Frame-Options` · 번들이 실제로 쓰는 출처에 맞춘 최소 CSP. `Server` 는 지운다.

**접근 로그에서 요청·응답 헤더를 지운다.** Caddy 는 기본 로그에서 표준 인증 헤더 둘을 가리지만 이
스택의 운영자 자격은 **custom 헤더**로 오므로 기본값으로는 평문으로 남는다(실측). 헤더 하나를
열거해 지우는 대신 헤더 객체 전체를 지워 뒤에 늘어나는 헤더도 자동으로 로그 밖에 둔다. 요청 URI·
상태·소요는 남으므로 진단은 그대로 된다.

설계 검토(scope.md (2))의 우회 다섯은 스모크가 각각 잰다 — ① publish 표면 구조 + host 거부(양성
대조: 내부망에서는 통한다) ② 관리 경로 404 + 관리 표지 부재(양성 대조: 내부 관리 포트는 그 표지를
낸다) ③ 정규화 변형 여덟 ④ 평문 ⑤ 두 이미지의 `Config.User` 와 **실제로 도는 프로세스 uid 전부**.
우회마다 **그것을 바꿔치우는 변이**에서 스모크가 붉어지는지 실측했다(evidence 의 우회 표).

### 9.5 알려진 제한 — 이 절이 약속하지 않는 것

1. **운영 TLS 가 아니다.** 로컬 CA 는 공개 신뢰 기점이 아니고, 실 도메인·공개 DNS·인증서 수명·
   갱신·만료 알림은 전부 7F 본편이다. 이 프로필을 외부에 노출하지 않는다(publish 는 루프백뿐이다).
2. **HSTS 를 보내지 않는다.** HSTS 는 포트가 아니라 **host 단위**로 걸려 `localhost` 에 한 번
   보내면 그 브라우저의 모든 localhost 평문 개발 서버가 함께 막히고, 되돌리려면 브라우저 설정을
   손대야 한다. 게다가 로컬 CA 는 운영 신뢰 기점이 아니라 HSTS 가 지킬 대상도 없다. 운영 도메인에서
   켜는 것이 그 자리이고, 로컬에서 이 헤더가 **없음**을 스모크가 단언한다.
3. **CSP 는 번들이 쓰는 출처에 맞춘 최소이지만, 「브라우저 실행에서 위반 0」은 아직 재지 않는다.**
   스모크는 셸과 번들 자산이 https 로 200 임을 재고, 실제 렌더에서의 CSP 위반은 브라우저가 필요하다
   — 그 축은 화면이 들어오는 7E 의 스모크 자리다.
4. **위생·취약점 게이트는 이 두 이미지를 본다**(D-7F-1 로 닫혔다 — 앞 판의 제한이 아니다).
   `config/quality/image-hygiene-policy-web.properties`·`-proxy.properties` 와
   `config/quality/vuln-policy.properties` 의 kind 둘(`web`·`proxy`)이 그 자리다. 위생은 CI
   `container` job 의 `S-22b2`·`S-22b3` 가 매 PR 에 재고, 취약점은 `vuln-scan` 워크플로의
   `S-22e2`·`S-22e3` 가 예약 · main push · 손 실행 · 경로 필터에 걸린 PR 에서 잰다(§8.1). **남는 한 칸**: `apk`(패키지 관리자)는
   금지 목록에 **없다** — 런타임 사용자가 시스템 경로에 쓸 수 없고 `no-new-privileges` 가 걸려 설치가
   성립하지 않으며, 그 도구를 지우면 보통 패키지 DB 까지 지워져 **취약점 스캐너가 OS 패키지를
   열거하지 못한다**(그 상태의 「차단 0」은 맞춰 보지 않았다는 뜻이다). 사유는 두 정책 파일의 같은
   자리에 적혀 있다.
5. **인증서는 컨테이너 수명이다**(§9.3 마지막 항목).
6. **read_only 루트·capability 축소를 적용하지 않았다** — 두 서비스 다 `no-new-privileges` 까지다.
7. **캐시 정책을 정하지 않았다.** 정적 응답에 `Cache-Control` 을 두지 않았다 — 운영 도메인·CDN
   선택과 함께 갈 판단이다.
8. **allowlist 만료의 폭발 반경은 kind 하나가 아니다**(검토 r1 vr F-5). 만료 검사는 kind 를 가리지
   않으므로, `web` 등재 한 줄이 만료되면 **그날 네 스캔(ml-serving·app·web·proxy)이 모두 exit 1** 이
   된다(실측). §8.4 의 만료일이 다가오면 그것은 web·proxy 만의 일이 아니다 — 처리는 §8.5 그대로이고,
   **날짜를 미루는 것은 결정이지 정비가 아니다**.
9. **프록시가 `X-Forwarded-For` 를 신뢰 경계로 다루지 않는다**(검토 r1 cr L-4). `trusted_proxies` 와
   `header_up X-Forwarded-For {remote_host}` 가 없어 Caddy 는 **클라이언트가 보낸 XFF 뒤에 덧붙인다**.
   오늘 영향은 0 이다 — `app/`·`adapters/` 에 forward-headers·`X-Forwarded`·`RemoteAddr` 참조가 하나도
   없다(실측). 다만 프록시는 새 신뢰 경계이므로, **앱이 클라이언트 주소를 읽기 시작하기 전** 또는
   7F 본편 반입 전 중 먼저 오는 쪽에서 닫는다.
10. **HTTP/3 를 광고하지만 UDP 를 publish 하지 않는다**(검토 r1 cr L-5). Caddy 는 기본으로 `Alt-Svc`
    로 h3 를 알리는데 이 프로필의 publish 는 tcp 하나다 — 브라우저는 h3 를 시도했다가 h1/h2 로
    폴백한다. 기능 영향은 없고 첫 연결에 왕복 하나가 더 붙을 수 있다. 운영에서 h3 를 쓸지는 실 host
    와 함께 갈 판단이라 로컬에서 프로토콜을 고정하지 않았다.
11. **web 위생의 「싣고 있는 내용」 축은 파일 *내용*을 보지 않는다**(검토 r1 cr L-6).
    `forbidden.content.patterns` 는 `find` 가 낸 **경로 목록**에 대한 매칭이다. 그래서 vite 가
    `import.meta.env.VITE_*` 를 번들 **안에** 인라인하면 `.env` 패턴으로는 잡히지 않는다. 그 축을 닫는
    것은 빌드 입력을 줄이는 쪽(`web/` 의 env 사용 규율)이지 이 게이트가 아니다. 키·인증서 재료만은
    다른 축이 **파일시스템 전체**에서 따로 본다(§8.1).
12. **위생 게이트의 셸 프로브 캐시는 이미지 키를 갖지 않는다**(검토 r1 cr L-7). 한 호출이 이미지
    하나만 판정하므로 오늘은 맞지만, **그 전제가 코드가 아니라 호출 관례에 있다**. 한 호출에서 두
    이미지를 보게 바꾸는 날 이 캐시부터 고친다.
13. **확장자가 없고 PEM 도 아닌 키는 두 축 모두 놓친다**(검토 r5 vr R5-L1). 이름 축은 **이름**을,
    내용 축은 **PEM 머리 줄**을 본다. 그래서 `.p12` 내용을 확장자 없이 둔 작은 바이너리(`/opt/blob`
    600 B)는 **크기와 무관하게** 두 축 밖이다 — 닫으려면 바이너리 구조 판독이 필요하고 이 slice 의
    범위가 아니다. 이름이 드러난 경우(`/opt/x.p12`)와 그 **심볼릭 링크**는 이름 축이 받는다.
14. **크기 상한을 넘는 확장자 없는 키는 두 축 모두 놓친다**(검토 r3 vr R3-L1). 내용 축은
    `keymaterial.content.max-bytes`(1 MiB) 아래만 읽는다 — 그보다 큰 파일을 통째로 읽으면 이미지의
    모든 바이너리를 grep 하게 된다. 그래서 **PEM 머리 줄 + 패딩으로 상한을 넘긴 확장자 없는 파일**은
    내용 축 밖이고 이름 축도 이름이 없어 못 잡는다(같은 내용을 `.key` 로 두면 이름 축이 잡는다).
    상한을 올리는 것으로는 닫히지 않는다 — 큰 파일과 실행 파일을 가를 기준이 이 게이트에 없다.
15. **워크플로 참조 검사는 `needs.<job>` 을 보지 않는다**(검토 r3 vr R3-L2). 술어는 job 안으로 닫힌
    `steps` 문맥만 본다. 이 워크플로는 오늘 `needs` 를 쓰지 않으므로 오답은 없고, `needs` 를 쓰기
    시작하는 날 같은 축을 하나 더 세운다.
16. **위생 게이트가 키 재료 때문에 파일시스템을 이미지당 두 번 훑는다**(검토 r3 cr R3-10, r4 에서
    수 정정). 이름 축 `find` 하나와 내용 축 하나다 — r3 이 내용 축의 읽기 계수와 적중 수집을 **한
    컨테이너로 합쳤으므로** 앞 판 문면의 「세 번」은 낡은 수였다(검토 r4 cr R4-4). 파일이 240 개
    수준이라 소요는 컨테이너 기동 비용이 대부분이고 **지금 고칠 이유는 없다**.
17. **내용 축이 파일마다 프로세스 둘을 띄운다**(검토 r4 cr R4-6). 읽기 가능 여부를 가르려고 파일당
    `head -c 1` 과 `grep -l` 을 돌리므로 240 파일이면 약 480 개다(busybox applet). 이 이미지 크기에서는
    초 단위라 **지금 고칠 이유는 없다**. 더 싼 모양은 `-exec … +` 배치 하나로 돌리고 stdout(적중)과
    stderr(못 읽음)를 갈라 받는 것이고, 범위가 커지면 그쪽으로 옮긴다.
18. **참조 검사의 앵커 이름 규칙이 YAML 정의보다 좁다**(검토 r5 vr R5-L3). 앵커·별칭을 exit 2 로
    막을 때 이름을 `[A-Za-z0-9_-]` 로만 본다. 그래서 점이 든 이름(`&web.cond`)은 앵커로 인식되지
    않아 통과한다 — 다만 PyYAML 은 그 이름을 거부했고 Actions 가 받는지는 확인하지 못했다(조건부
    사각). 반대 방향으로는 `run:` 본문의 셸 glob(`echo a *b c`)이 별칭으로 읽혀 **거짓 판정 불가**가
    날 수 있다(fail-closed, 오늘 `ci.yml` 에는 없다). 이름 문자를 YAML 정의대로 넓히면 앞쪽이
    닫히고 뒤쪽은 늘어난다 — 어느 쪽을 택할지는 실제 표기가 들어올 때 정한다.
19. **제외 접두 `/etc/ssl/certs/` 아래는 형식과 상관없이 이름 축 밖이다**(7F-local 검토 r6 vr R6-L1). 내용 축은
    PEM 만 보므로, 그 아래 놓인 비-PEM 키와 그것을 가리키는 키 이름 링크는 둘 다 지나간다. 위험 수준은 제한 13 의
    「확장자 없는 비-PEM 키」와 같다. 고친다면 제외를 `.pem`·`.crt`·`.cer` 에만 거는 방법이 싸다.
20. **키 이름의 매달린 링크(대상 없음)는 exit 1 이다**(7F-local 검토 r6 vr R6-L2) — fail-closed 쪽 거짓 양성이다.
