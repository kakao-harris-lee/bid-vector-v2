# M17 / 17I — commands

base `a0b4e50054ea76418342364fd841e016f007d726` · 병합한 main 둘 — `642c21414`(#236) 다음 `08b294bf7`(#237, 17C)이고 **뒤의 것이 되돌림의 원천**이다 · 실측 HEAD `4fa7c93e9`(그 둘째 병합 커밋). **조달청 실호출 0 · 운영 DB 쓰기 0 · 운영 DB 읽기 0 ·
`/etc`·systemd 무접촉 · `sudo` 0 · 운영 env 파일 미접촉.** 래퍼의 거동은 전부 **가짜 `docker` 와 버릴
트리** 앞에서 쟀다. 서비스 키는 fixture 자리값이고 저장소·셸·로그에 실값이 0 이다.

## 설계 검토 (구현 전 · Phase 2.5)

- cmd: `_workspace/m17-17i/01_measure-and-design.md` §5 — (0) 위협 모델 경계 · (1) 열거인가 구성인가 ·
  (2) 우회 12 · (2b) 값 획득 축 · (3) 과잉·미달
- 핵심 결과: 「등재 없이 서는 길」이 **없다**는 실측(D-3a)이 블로커를 만들고, 팀장이 갈래 ⓐ 로 확정했다

### 우회 12 — 무엇이 막는가 (검토 → 구현 대응표)

| # | 우회 | 지금 막는 것 | 실측 |
|---|---|---|---|
| 1 | 배선이 `Enforcing` 을 운영에 넣어 조용히 거르기를 켠다 | 기본값 없는 sealed + **배선 집합을 읽는 ArchUnit 단언**(`RecordOnly` 포함 · `Enforcing` 부재) | 변이 ⓐ RED |
| 2 | `licenseScreening` 의 `when` 을 남긴 채 선언을 무시한다 | 끊는 자리를 **포트 둘**로 옮겨 소비자 전수가 shadow 를 지난다 — 등식 넷(포트·봉투·제안 목록·평가 루프) | 변이 ⓑ 가 등식 넷을 RED |
| 3 | 변환이 이름을 지어내 `Unparsable` 을 피한다 | `Parsed` 의 `init` 이 빈 목록을 거부 · 빈·공백 칸은 `Parsed` 로 **만들 수 없다** | 변환 test 13 |
| 4 | 정규화를 되돌려 collapse 를 다시 만든다 | 비교 키를 **키 집합 등식**으로 고정(존재 단언 아님) — 접히면 집합 크기가 줄어 붉는다 | RED 선행 4 중 3 |
| 5 | 기록 코드를 `adapters.qualification` 에 넣어 마커를 넓히게 만든다 | 그 패키지를 **한 줄도 만지지 않았다**(diff 0) · 기록은 `adapters.requirement` 와 app 배선 | 부재 단언 통과 |
| 6 | 조회 가치 술어를 건너뛰고 포트를 직접 부른다 | `Fetch` 의 `internal constructor` — 술어를 지나지 않은 호출이 **컴파일되지 않는다** | 신설 소스가 술어로 지은 증거만 받는다 |
| 7 | 상한을 미설정으로 두고 무제한 호출 | 설정 `require` 다섯(기동 거부) + 래퍼가 상한 셋을 **인자로 요구**(기본값 없음 · `0` 거부) | 가드 — 결손 셋 · 꼴 여섯 · `누적 < 하루` 전부 `exit 3` |
| 8 | 미등재 공고를 「제한 없음」으로 접어 전수를 건너뛴다 | 「묻지 않았다」가 **네 번째 갈래**이고 `NotRestricted` 하나만 생략한다(소진 `when`) | 술어 test · 후보가 `NotCollected` 로 서는 것을 단언 |
| 9 | 정정 차수가 와도 옛 요건을 그대로 쓴다 | 요건 축이 공고×차수에 매이고 저장이 **통째 교체**다(V13 그대로) | 왕복 test(기존) |
| 10 | 래퍼가 운영 DB 에 쓴다 / 실호출을 낸다 | 가드가 **가짜 `docker`** 앞에서 argv 항목열 등식으로 잰다 · acceptance 에 가드 전건 | argv 등식 1 회 · 거절 갈래에서 호출 0 |
| 11 | `RecordOnly` 로 통과한 `Ineligible` 후보가 알림을 낸다 | **등식의 한 칸**이 됐다(딸린 방어가 아니다) — 평가 루프 등식이 결과와 **알림 요청**을 함께 본다 | 두 팔에서 요청 비어 있음 + 변이 RED |
| 12 | 제안 목록이 `Ineligible` 을 조용히 싣는다 | 같은 shadow 가 제안 경로에도 걸린다(팀장 항목 6) — 세 단언은 **참인 채로 남는다** | 제안 목록 등식 + 변이 RED |

### (2b) 값 획득 축 — 이 slice 가 만든 새 public 표면 **전수**

| 새 표면 | 손에 넣은 쪽이 할 수 있는 것 | 실측한 경계 |
|---|---|---|
| `IndustryRestrictionAxis`(sealed 4) | 조회 가치 술어에 축을 **선언**한다 | `NotRestricted` 하나만 생략 · 소진 `when` · `Fetch` 는 `internal constructor` |
| `FieldConcept` 토큰 셋 + 계약 세 행 | 저장되는 칸이 는다 | 셋 다 **사업자·개인 식별자가 아니다**(P-10 (a) 는 개찰 축) · 등재는 **P-17 · 운영자 승인 2026-12-04**(승인 범위는 등재까지) · **PII 축 분할에 분류되지 않으면 빌드가 지나지 않는다**(실측 — 분류 전 전건이 RED) |
| `toRequirementCollection(items, contracts)` | 원문을 요건 행으로 바꾼다 — 지어낼 수 있다 | 반환 타입이 세 갈래 밖을 낼 수 없다 · 계약을 **인자로 요구**(지어낼 수 없다 — 팩토리가 `internal`) |
| `LicenseEnforcement`(sealed 2) | **거르기를 켠다** | 기본값 없음(배선이 잊으면 컴파일) · 배선 자리가 **열거 가능**하고 ArchUnit 이 센다 |
| `LicenseShadowRecorder`(fun interface) | 갈린 판정을 어디로든 낸다 | 줄의 내용은 app 의 한 함수가 정한다 — 계정 없음 · 판정은 닫힌 어휘 토큰 · `toString()` 금지 |
| `RecordingLicenseGate` · `RecordingLicenseJudgement` | 판정을 가린다 | `RecordOnly` 값은 **커널에서 받는다**(조립하지 않는다) — 요건 부재와 같은 함수·같은 분기 |
| `KonepsRequirementSource` | **조달청 호출** | 증거 타입 요구(컴파일) + 전송 관문의 간격·상한 + 래퍼 잠금 |
| `CollectRequirementsUseCase` 와 포트 넷 | 수집을 돈다 | 호출 예산을 **인자로** 받고 쪽을 걷다 소진하면 멈춘다(`budgetExhausted`) · 저장된 공고는 후보가 아니다 |
| `RequirementCollectionProperties` 축 다섯 | 상한을 **올린다** | 포털 한도 자체는 막지 못한다(알려진 제한) — 미설정·범위 밖은 **기동 거부** |
| `RequirementCollectionRunner`·두 배선 | 러너를 켠다 | `mode=once` 없으면 **배선 전체가 올라오지 않는다**(상시 app 에는 그 줄이 없다) |
| `tools/prod-requirement-collection.sh` | 운영에서 수집을 돈다 — **서비스 키를 읽는다** | 키는 `koneps.env` 에서만 · 통로는 `--env-from-file` 하나 · 잠금 둘 · 신호 trap · 종료 코드 번역 |
| `_prod_collection_args`(공유 셸) | 수집 래퍼의 공통 플래그를 집는다 | 값 없는 플래그와 모르는 플래그를 **가른다**(전자는 `set -e` 아래 침묵 종료였다) |
| runbook §19 | 설치 절차 | `sudo`·설치·첫 실 run 은 **운영자** · slice 안 `/etc`·systemd 무접촉 |

**수정 라운드 1 이 더한 표면**(이 축은 라운드마다 갱신한다 — 위 표와 같은 열).

| 새 표면 | 손에 넣은 쪽이 할 수 있는 것 | 실측한 경계 |
|---|---|---|
| `stripLicenseCodeSuffix`(커널 · `private` → public) | 면허 이름에서 **접미를 뗀다** — 저장 이름과 비교 키가 갈리게 만들 수 있다 | 그 갈림을 막기 위해 올린 표면이다(D-5a): 사본이 둘이면 술어가 갈리고 한 자리면 갈릴 수 없다 · 전각 숫자 쌍이 양쪽에서 **같은 키**로 가는 것을 test 가 잰다 |
| `RequirementFetchOutcome.SourceUnavailable.cause` | 멈출지 계속 걸을지를 **결정하는 값**을 싣는다 | 그 판정은 형제 갈래의 표 하나가 한다(`openingDirective()`) — 소비 자리에 캐스트도 `null` 관례도 없다 · 사본 셋째 없음 |
| `RequirementFetchOutcome.ResponseMismatched` | 「요청한 공고의 응답이 아니다」를 선언한다 | 적지 않고 **멈춘다** — 그 자리를 use case test 가 계수와 멈춤 사유 둘로 단언한다 |
| `RequirementCollectionHalt`(sealed 3) | run 의 멈춤 사유를 **이름 짓는다** | 마침 줄의 토큰은 **닫힌 어휘**(소진 `when` — `toString()` 금지, 형제 절단 사유 줄과 같은 논거) · 종료 코드가 그 칸을 읽는다 |
| 마침 줄 계수 둘(`mismatched`·`halted`) | 운영자의 판독 대상이 는다 | 래퍼가 그 줄을 **다시 내고** 가드가 두 칸의 존재를 잰다 · 「0 이 아니면 켜 둔 채로 두지 않는다」가 문면 |
| `LicenseShadowRecorder.record` — **좁혔다**(계정 인자 제거) | — | 받지 않으면 다음 구현이 **쓸 수 없다**(금지된 값을 인자로 들고 있는 것이 그 금지를 약속으로 만든다) |
| 기록 상한 셋(`app` 내부 — 상한 상수 · 줄 선택 함수 · 누계 줄) | 줄의 양을 **정한다** | `internal` 이라 모듈 밖에서 부를 수 없다 · 세 점(상한 직전·직후·다음 배수)을 값으로 잰다 · 침묵이 아니라 누계 |
| 래퍼의 `page-size` 항목 | 러너의 쪽 크기를 **wire 에** 싣는다 | 운영자 플래그가 아니다(셸 상수) · 러너의 **필수 키 집합 등식**과 실제 `Binder` 바인딩 둘이 그 값이 닿는 것을 잰다 |
| 실행 상태 갈래 이름 `requirement-fill` | 등록부의 한 항목 | 등록부 ↔ 래퍼 상수 **집합 등식**(기계 산출 · 양쪽) · root 오지정을 `exit 3` 으로 거절 |

**F-2 거동 몫이 더한 표면 — 출하 표면 0.** 새로 생긴 것은 **test source 의 `internal` 함수 넷 +
면허 이름 상수 둘**(`RequirementShadowFixtures.kt`)이고 배포물에 들어가지 않는다(`jarContentGate` ·
`BootJarRuntimeClasspathTest` 가 그 경계를 잰다). 그 넷이 할 수 있는 것은 **test 안에서** 프로필·요건
표에 쓰고 감싸지 않은 어댑터를 짓는 것이다 — 출하 조립은 그 둘을 빈으로 쥐지 않는다(빈 자리는
`EvaluationWiring` 하나이고 ArchUnit 이 센다). 거동 변화도 0 이다(test 만 늘었다).
| `cell()`(변환 · `private` → `internal`) | **같은 모듈**에서 계약을 지나 칸을 읽는다 | 원천 어댑터가 공고 식별자를 그 길로 읽기 위해서다 — 계약 밖에서 원문을 읽는 길은 열리지 않았다(`single()` 이라 등재가 늘면 **소리 내어** 깨진다) |

**전건이 만든 뒷 커밋 넷은 새 public 표면을 0 개 더했다** — 쪽 순회 분할(`private`), 누계 세는 자리
(배선 class 안의 `private` 중첩), 멈춤 test 의 표(test 소스), argv 값 해석(test 소스)이고 전부 모듈
밖에서 부를 수 없다. **거동이 바뀐 자리는 둘**이고 둘 다 test 가 잠갔다: 표현 불가·불일치·멈춤의
종료 코드가 `0` → `2`(INCOMPLETE)로, 그리고 unit 의 시작 상한이 20m → 60m(가드의 기대 집합이 그
값을 핀한다 · 최악 종료 09:10 < 오후 사슬 13:10).

**수정 라운드 2 가 더한 표면**(판정 둘의 findings 열셋 — 처분은 아래 그 절).

| 새 표면 | 손에 넣은 쪽이 할 수 있는 것 | 실측한 경계 |
|---|---|---|
| `RESPONSE_MISMATCH_HALT_STREAK`(workflow `internal`) | 멈춤 문턱을 **읽는다**(바꾸려면 모듈 안이어야 한다) | 소비자는 `Tally.mismatched()` 하나 · 값이 거동을 가르는 축이라 test 셋이 그 자리를 잠근다(건너뜀 · 문턱 도달 · 답한 응답이 계수를 지움) · 모듈 밖에서는 **부를 수 없다**(`internal` · 층 게이트가 workflow→app 방향만 허용) |
| `Tally.mismatchStreak`(workflow `internal` 값 하나) | 연속 계수를 **본다** | `Tally` 는 use case 의 `private` 생성 자리에서만 지어지고 마침 줄에 **나가지 않는다**(계수 둘만 나간다 — 줄 꼴 test 가 그 집합을 고정한다) |
| `LICENSE_SHADOW_RECORD_FAILED_LINE`(app `internal` 상수) | 실패 줄의 **문면을 읽는다** | 값·계정·공고도, 예외 메시지도, **예외 타입 이름도** 없다(고정 문자열 하나 — test 가 그 등식을 잠근다). 타입을 싣던 앞 판은 **리플렉션 census 게이트**가 잡았다 |
| `LicenseShadowWiring.FirstFailure`(배선 class 안 `private` 중첩) | — | 모듈 밖에서 부를 수 없다 · process 당 한 번의 뜻을 그 자리에 담는다 |
| test helper 둘(`shouldEqualDecision` · `shouldDifferFromValue` — 각 test 파일의 `private infix`) | 같은 파일의 단언을 **구조 비교**로 바꾼다 | test 소스 · `private` 라 파일 밖에서 쓸 수 없다. 둘은 matcher 공허를 **가르기 위한** 자리이고, 그 공허를 음성 대조 test 가 다시 잰다 |

**새로 더한 「값」은 0 이다** — 이 라운드는 wire 에 새 칸을 싣지 않았고, 운영자가 읽는 줄의 어휘도
`mismatched`·`halted` 그대로다(바뀐 것은 **그 계수가 세는 사건**과 종료 코드다).

## test 먼저 — RED

- cmd: `:qualification:test --tests '*LicenseComparisonKeyTest*'`(정규화 수정 **전**)
- exit: 1 — **4 중 3 붉음**
- 핵심 결과: 비교 키가 괄호 안 전문분야까지 떼어 서로 다른 면허를 한 키로 접었다(키 집합 등식이 그것을 센다)

- cmd: `:adapters:test --tests 'bidvector.adapters.requirement.*'`(변환 **전**)
- exit: 1 — 컴파일 실패(대상 부재)
- 핵심 결과: 13 case 를 먼저 적었다 — 슬래시 **두 방향** · 코드만 · 빈 칸 · 레코드 다중 · 두 필드 혼재

- cmd: `:app:test --tests '*LicenseEnforcementWiringTest*'`(배선 **전**)
- exit: 1
- 핵심 결과: 출하 배선에 `RecordOnly` 가 **없다**는 것을 먼저 붉혔다

## 구현 뒤 — 영향 범위

- cmd: `:qualification:test --tests '*LicenseComparisonKeyTest*' --rerun` · exit 0(4/4)
- cmd: `:procurement:test --tests 'bidvector.procurement.*' --rerun` · exit 0
- cmd: `:adapters:test --tests 'bidvector.adapters.requirement.*' --rerun` · exit 0(26/26)
- cmd: `:workflow:test --tests '*CollectRequirementsUseCaseTest*' --rerun` · exit 0(11/11)
- cmd: `:app:test --tests 'bidvector.app.architecture.*' --rerun` · exit 0(185)
- cmd: `:app:test --tests 'bidvector.app.wiring.*' --rerun` · exit 0

**전송을 만드는 자리가 하나 늘어 게이트가 붉었다** — 출하 간격 census 가 「전송 공장을 부르는 production
class 전수」를 세므로 새 배선이 탐침 없이 들어오면 붉다(설계된 래칫). 이 갈래의 소스는 **하나**라
형제 셋의 꼴(관문 하나를 공유하는 소스 둘)이 조립 안에 없다 — 전송과 소스를 가르고 탐침이 전송 하나로
소스 둘을 짓는다. `KonepsTransport` 가 모듈 `internal` 이라 그 자리는 **빈이 아니라 class 의 함수**다.

## 가드 — 래퍼의 거동

- cmd: `./tools/prod-guards-check.sh`
- exit: **0** — **계수는 여기 적지 않는다**(라운드마다 움직인다 · vr r2 L-r2-1). 정본은 아래 acceptance 절의 가드 줄 하나이고, 되돌린 트리의 값은 `rollback.md` 의 ⑥ 이다
- 핵심 결과: 전제(트리 축 · 프로젝트 이름 · 잔존 · 이름 충돌 · 미룸 4 ↔ 전제 실패 3 · JVM 로그 속성 ·
  신호 trap) + 이 갈래의 넷(상한 셋에 기본값 없음 · argv 항목열 등식 · 마침 줄 판독 · 달 자리)

## 변이 — 바꿔치우기(더하지 않는다) · 라운드마다 되돌림

| 변이 | 바꾼 것 | 가드 |
|---|---|---|
| ⓒ 마침 줄 어휘 | 판독의 앵커 토큰을 러너가 내지 않는 말로 | 어긋남 **4**(계수 둘 · 비 판독 · 미완 계수) |
| ⓓ 자리 축 | 달 → 날짜 | 어긋남 **3**(argv 항목열 · 달 mode · 자리 집합) |
| ⓔ 번역 값 | 러너 `3` 의 번역을 `exit 5` → `exit 3` | 어긋남 **2**(코드 번역 · 번역 값 ∩ 러너 값 = ∅) |
| ⓕ 타이머 시각 | 08:10 → 09:10 | 어긋남 **1**(OnCalendar 쌍 집합) |
| ⓖ 잠금 둘 | 잠금 획득 줄을 대입 한 줄로 | 어긋남 **3**(미룸 둘 · 미룸이 호출 앞에서 끝남) |
| **통제군** | 래퍼 주석 한 줄(거동 0) | 어긋남 **0** — 위 다섯의 붉음이 「돌았다」의 증거다 |

- cmd: Kotlin 쪽 변이 ⓐ 배선 값 `RecordOnly` → `Enforcing` · ⓑ shadow 가 delegate 판정을 그대로 반환
- 핵심 결과: ⓐ 는 배선 ArchUnit 단언을, ⓑ 는 shadow test **10 중 4**(등식 넷 — 포트·봉투·제안 목록·평가 루프)를 붉혔다

**수정 라운드 1 — 배선 단언을 다시 쟀다**(vr r1 의 변이 둘을 같은 꼴로 되살렸다 · 바꿔치우기).

| 변이 | 바꾼 것 | 앞 판 | 지금 |
|---|---|---|---|
| M1 | `EvaluationWiring.licenseGatePort` 의 감싸기를 걷고 store 게이트를 그대로 낸다(numstat `3 8`) | **전 suite 초록**(`:app:test` 1216) | `LicenseEnforcementWiringTest` **2 중 1 붉음** — 빈마다 세는 집합 단언이 잡는다(옛 단언은 여전히 초록이다: 그것이 vr 이 가리킨 사각이다) |
| M2 | 값을 배선 패키지 **밖** `object` 에서 받아 온다(배선의 두 자리 + 신설 파일 하나) | **초록**(1/1) | **2 중 2 붉음** — 집합이 비고, 패키지 의존에서도 그 이름이 사라진다 |
| 되돌림 | 두 변이 모두 `git checkout -- <그 파일>` + 신설 파일 **이름으로** 삭제 | — | `porcelain` 에 산출물 0(evidence 셋만) · `RecordOnly` 리터럴 **둘** 복귀 확인 |

**수정 라운드 1 — 같은 변이를 거동으로 다시 쟀다**(vr r1 F-2 의 처방 · 바꿔치우기 · 되돌림 확인).
표적은 새 여정 둘(`SuggestionProductionE2ETest` 9 · `BidPriceRequestE2ETest` 5)과 구조 단언
(`LicenseEnforcementWiringTest` 2)이다.

| 변이 | 바꾼 것(numstat) | 구조 단언 | 거동 여정 |
|---|---|---|---|
| M3 | 게이트 빈의 감싸기를 걷고 store 게이트를 그대로 낸다(`1 6`) | 붉음(앞 표 M1 과 같은 자리) | **9 중 1 붉음** — 미보유 면허 arm 에서 기대한 한 행이 사라졌다(`but was:<[]>`). 나머지 여덟은 초록(통제군 몫) |
| M4 | 판정 빈의 감싸기를 걷는다(`3 8`) | 붉음(같은 사유) | **5 중 1 붉음** — 자격 축 칸 **일곱**이 달라졌다(`licenseVerdict`·`licenseUncertainReason`·`licenseRequiredLicenses`·`licenseRequirementSourceFields`·`licenseGroupsMissing`·`licenseMissingLicenses`·`licenseMissingDetailState`) |
| M5 | 값을 배선 패키지 **밖** `object` 에서 받되 리터럴은 빈 둘에 **남긴다**(`5 2` + 신설 파일 하나) | **초록 2/2** | **16 중 2 붉음** — 여정 둘의 새 arm 이 각각 붉다 |
| 되돌림 | 셋 모두 `git checkout -- <그 파일>` + 신설 파일 **이름으로** 삭제 | — | `porcelain` 빈 출력 · `RecordOnly` 리터럴 **둘** 복귀 · 변이 흔적(`MutationEnforcement`·`shadowEnforcement`) **0** |

**M5 가 요점이다.** 앞 표의 M2 는 리터럴을 **치워서** 구조 단언을 붉혔다 — 그래서 「값을 밖에서
가져온다」는 축이 닫힌 것처럼 보였다. 리터럴을 남긴 채 값만 밖에서 가져오면 그 단언은 아무것도
보지 못한다(초록 2/2). 거동 여정은 값의 **출처를 보지 않고 결과를 보므로** 그 꼴에서도 붉는다.
구조 단언은 지우지 않는다 — 전건의 빠른 자리에서 「통째로 지웠다」와 「한쪽만 감쌌다」를 잡는다.

**변이 ⓒ 가 공허한 단언 하나를 찾았다.** 계수 문자열만 찾는 단언은 **가짜 `docker` 의 stdout**(러너의
그 줄 자신)이 `tee` 로 같은 자리에 흐르므로 래퍼가 다시 내지 않아도 초록이었다 — 네 단언 중 **하나만**
붉었다. 앵커를 래퍼만 낼 수 있는 문면으로 바꾼 뒤 같은 변이가 **넷**을 붉혔다.

## acceptance 전건 (CI job 의 명령 그대로)

**전건은 두 번 돌았고 다섯을 잡았다 — 전부 게이트가 설계대로 잡은 것이다.** 둘째 전건이 잡은 하나가
본체다: **제안 GET 의 읽기 문장 수 등식**(`6 + 2n + h`)이 붉었다 — `operator_profile` 이 **5 → 8**
(= +n, 후보당 하나). 원인은 shadow 가 커널을 `DataAbsent` 로 부르려고 **보유 선언을 또 읽은** 것이고,
**기대값을 올리지 않고 읽기를 없앴다**(그 분기의 봉투는 `policy.version` 만의 함수다 — 커널 실측).
식과 test 이름은 **그대로**다. 그 사실에 기대는 대가로 단언 둘이 함께 선다 — 커널 쪽(요건 부재·수집
실패의 봉투가 보유 선언 셋에 대해 같다)과 어댑터 쪽(등식 arm 이 **선언이 있는 계정**의 커널 값과
비교한다). 같은 전건에서 app 두 모듈의 ktlint 도 붉었고 `ktlintFormat` 이 고쳤다.

**첫 전건이 넷을 붉혔고 넷 다 게이트가 설계대로 잡은 것이다** — ① 새 `FieldConcept` 셋의 **PII 축
분류 누락**(그 게이트는 분할 등식이라 분류 없이는 빌드가 서지 않는다) · ② 중복 래칫 **152 → 154**
(test 하네스의 공고 helper 가 형제 둘과 18 줄 축어로 겹쳤다 — 한도를 올리지 않고 helper 를 갈랐다) ·
③④ ktlint·detekt(긴 줄 셋 · 연쇄 호출 둘 — `ktlintFormat` 이 고친 것만 받았고 바뀐 파일이 전부 이
slice 의 것임을 porcelain 으로 확인했다). **①이 이 slice 의 성격을 한 번 더 드러낸다**: 필드 계약
등재는 혼자 설 수 없고 PII 축 분할과 한 묶음으로만 통과한다.

**정본 전건은 수정 라운드 2 의 마지막 산출물 커밋 `676addfa1` 에서 돈 것이다**(`--continue` 로
**첫 빨강 뒤가 미측정으로 남지 않게** 했다). 앞 라운드들의 수는 하나도 옮기지 않았다 — 라운드 2 가
workflow·procurement·qualification·adapters·app 다섯 모듈의 소스를 고쳤으므로 **그 전부가 실행되는
자리**에서 다시 쟀다.

**같은 커밋에서 두 번 돌았고 둘이 한 측정이다.** 첫 번째가 모든 test task 를 **실행**했고 붉은 task
하나를 냈다(아래 CPD 함정 — 이 slice 의 산출물과 무관한 로컬 상태다). 두 번째는 그 함정을 걷는
`--rerun` 쌍을 붙여 **같은 트리에서** 돌았고 전부 초록이다. 두 번째가 test 를 다시 돌리지 않은 것은
트리가 그 사이 바뀌지 않았기 때문이다(`45 executed, 388 up-to-date` — 실행된 45 는 CPD 쌍 열과 그
presence 게이트, 그리고 그것들을 담는 `check` 집계다).

- cmd(①): `./gradlew --no-daemon --continue check qualityBaseline :app:cpdCheck --rerun
  :app:cpdCheckObserved --rerun :adapters:cpdCheck --rerun :adapters:cpdCheckObserved --rerun` ·
  exit: **1** — `BUILD FAILED in 44m 22s` · `424 actionable tasks: 76 executed, 348 up-to-date` ·
  붉은 task **하나**: `:qualification:cpdReportPresenceGateObserved`(「리포트가 잴 소스보다 낡았다」).
  **무엇이 실제로 돌았나**: 여섯 모듈의 test 가 전부 실행됐고 결과 XML 합산이 **실패 0** 이다 —
  app `1229` · adapters `1575`(skipped 4 · 원천의 것) · workflow `860` · procurement `345` ·
  qualification `37` · shared-kernel `94`, 전부 `failures 0 · errors 0`(손으로 적은 수가 아니라 XML
  합산이다). 범위 밖 `OpeningBudgetE2ETest` 의 flake 는 **이 전건에 나오지 않았다**
- cmd(②): 위 명령에 `:workflow:` · `:procurement:` · `:qualification:` 의 CPD 쌍 `--rerun` 을 더한
  것(= 변이를 돌린 다섯 모듈 전부) · exit: **0** — `BUILD SUCCESSFUL in 38s` ·
  `433 actionable tasks: 45 executed, 388 up-to-date` · 붉은 task **0**
- **그 빨강이 로컬 전용 함정이다**: 라운드 2 의 변이 탐침이 `qualification` test 소스의 **mtime 만**
  올려 `cpdCheckObserved` 가 UP-TO-DATE 로 남고 리포트가 낡는다. 게이트는 그 낡음을 잡는 것이 **일**
  이고(`OPEN-CPD-GATE-RENAME-BYPASS`), 고치는 법은 그 쌍의 `--rerun` 이다. CI 는 깨끗한 트리에서
  돌아 이 상태가 없다. 라운드 1 에 같은 함정을 app 에서 봤고, 라운드 2 는 **변이를 돌린 모든 모듈**로
  `--rerun` 을 넓혔다
- cmd: `python3 tools/duplication-ratchet.py` · exit: **0** — 열셋 축 전부 한도와 **같거나 아래**
  (adapters 152/152 · app 132/132 · workflow 37/37 · procurement 10/10 · qualification 3/3 · 셸 5/5 —
  **한도를 올린 축 0**). 라운드 2 는 중복을 늘리지 않았다(새 test 셋이 기존 꼴을 재사용한다)
- cmd: `./tools/prod-guards-check.sh` · exit: **0** — `통과 1742 · 어긋남 0`.
  **전경에서 돌린다** — 같은 트리를 `nohup` 아래에서 돌리면 `어긋남 36` 이 나고 그 36 은 전부 신호
  단언이다(SIGHUP 무시 상속 · 라운드 1 에 실측했다). 되돌린 트리의 값은 `rollback.md` ⑥ 이고,
  **이 slice 가 더한 단언은 그 둘의 차이다**(어느 쪽도 손으로 세지 않는다)
- cmd: `bash -n` × 3(요건 래퍼 · 공유 환경 술어 · 가드) · exit: **0 · 0 · 0**

**전건이 라운드 2 의 지적 수정에서 둘을 더 잡았고 둘 다 게이트가 설계대로 잡은 것이다.** ① N-3 의
실패 줄이 `javaClass.simpleName` 을 실어 **리플렉션 census 게이트**가 붉었다(`(클래스, 메서드)` 쌍
전수 등식 — 관측에 새 쌍 하나가 들었다). 쌍을 **목록에 넣지 않고 호출을 걷었다**: 목록은 이 slice 의
in_scope 밖 파일이고, 얻는 것은 처방을 가르지 않는 토큰이다(어느 타입이든 다음 행동은 「이 출구를
본다」 하나다). ② 그러고 나니 상수 하나를 내는 함수가 돼 detekt 가 막았다
(`FunctionOnlyReturningConstant`) — 상수로 바꾸고 가리키는 세 자리의 이름을 따라 고쳤다. **둘 다
「값 획득 축」의 같은 교훈이다**: 새 공개 표면이 아니라 **새 호출**이 게이트의 집합을 움직인다.

**병합 뒤 전건을 한 번 더 돌렸다 — 병합이 입력을 바꾸므로 test 가 실제로 돈다**(실측 HEAD
`4fa7c93e9`).

- cmd: 위 cmd(②)와 같은 명령 · exit: **0** — `BUILD SUCCESSFUL in 46m 40s` ·
  `433 actionable tasks: 217 executed, 2 from cache, 214 up-to-date` · 붉은 task **0**.
  **test task 다섯이 실행됐다**(`:build-logic:` · `:adapters:` · `:app:` · `:procurement:` ·
  `:workflow:`) — 병합이 그 모듈의 입력을 바꿨다. 결과 XML 합산 **4632 tests · failures 0 ·
  errors 0**(열 모듈 · skipped 4 는 원천의 것) — app 1229 → **1254**, adapters 1575 → **1588**,
  workflow 860 → **874**, procurement 345 → **348** 로 17C 의 test 가 들어왔다. 앞 라운드와 같은
  명령이고 CPD 쌍 `--rerun` 도 그대로다
- cmd: `python3 tools/duplication-ratchet.py` · exit: **0** — 열셋 축 전부 한도와 같거나 아래 ·
  **한도를 올린 축 0**(병합이 한 축도 늘리지 않았다 — 17C 가 자기 짝을 걷고 들어왔다)
- cmd: `./tools/prod-guards-check.sh`(전경) · exit: **0** — `통과 1742 · 어긋남 0`.
  **병합이 이 수를 바꾸지 않았다** — 17C 가 가드에 더한 13 줄은 주석이고(두 거짓 등식을 지운 자리에
  사유를 남겼다) 단언을 늘리지 않는다. 되돌린 트리도 같은 이유로 **1637** 그대로다
- cmd: `bash -n` × 3 · exit: **0 · 0 · 0**

**수정 라운드 3 의 전건을 두 번 돌렸고, 첫 번째가 둘을 잡았다 — 둘 다 게이트가 설계대로 잡은
것이다**(판정 HEAD `be946e8f2` = 라운드 3 의 마지막 산출물 커밋). ① `:app:unusedImportGate` — 중복
짝의 **사본을 걷고 남은 import 넷**(ktlint·detekt 는 조용했다: 그 게이트가 보는 축이 따로 있다) ·
② `./tools/prod-guards-check.sh` 의 **어긋남 둘** — §19.7 ⓑ 가 §14.5 ④ 의 해석 네 줄을 복사해 ④ 펜스
등식의 **비공허 조건**(그 시작 표지가 문서에 한 번)이 섰고, 같은 복사가 경로 래칫에 새 줄을 냈다.
고친 방향은 등재본을 늘리는 것이 **아니라 복사를 걷는 것**이다(처분표의 두 항목).

- cmd: `./gradlew --no-daemon --continue check qualityBaseline`(CI job 의 명령 그대로) · exit: **0** —
  `BUILD SUCCESSFUL in 43m 45s` · `424 actionable tasks: 40 executed, 384 up-to-date` · 붉은 task
  **0**. 로그: `/tmp/claude-1000/s/612876285991/scratchpad/impl-17i/acceptance-r3d.log`.
  **무엇이 돌았나**: `:app:test` 가 다시 돌았다(runbook 이 그 모듈의 계약 입력이다 — 17C 가 들여온
  자리) · 나머지 모듈은 **같은 트리에서 몇 분 전에 돈 전건**(같은 명령 · `BUILD SUCCESSFUL in
  44m 9s`)의 결과가 up-to-date 로 섰다. 결과 XML 합산 **5105 tests · failures 0 · errors 0 ·
  skipped 4**(열한 모듈 · skipped 4 는 원천의 것) — app **1258** · adapters **1594** · workflow
  **875** · procurement **349** · build-logic 461 · decision 272 · shared-kernel 94 · strategy 84 ·
  settlement 51 · qualification 37 · bidding 30. 손으로 적은 수가 아니라 XML 합산이다
- cmd: `python3 tools/duplication-ratchet.py` · exit: **0** — 열셋 축 전부 한도와 **같다**
  (adapters 152/152 · app **130/130** · workflow 37/37 · procurement 10/10 · qualification 3/3 ·
  셸 5/5) · **한도를 올린 축 0 · 내린 축 하나**(app 132 → 130)
- cmd: `./tools/prod-guards-check.sh`(전경 · `nohup` 없이) · exit: **0** — `통과 1753 · 어긋남 0`
  (라운드 2 의 1742 에서 올랐다 — **분해는 손으로 적지 않는다**: 어느 커밋이 몇을 더했는지는 그
  커밋의 diff 가 든다). 되돌린 트리의 값은 `rollback.md` ⑥ 이고 **이 slice 가 더한 단언은 그 둘의
  차이다**
- cmd: `bash -n` × 3(요건 래퍼 · 공유 환경 술어 · 가드) · exit: **0 · 0 · 0**
- cmd: `git status --porcelain -- <복원 인자 전수>` · **빈 출력**. 양성 대조 한 번 — evidence 파일
  꼬리에 한 줄을 **더하면** 그 파일이 한 줄로 서고, **절삭으로** 걷으면(원래 바이트 길이로 자른다)
  다시 빈 출력이다. `git checkout --` 을 쓰지 않는 이유는 그것이 **미커밋 산출물까지 함께 지우기**
  때문이다(vr L-r3-1)

**병합의 합집합을 계수로 확인했다 — 두 번.** 첫 병합(#236)은 충돌 하나 · 자동 병합 넷이었고
계수는 OPEN 표 행 334 · 가드 6502 줄 · runbook 4174 줄 · policy 키 172(중복 0)였다. 둘째 병합
(#237 · 17C)의 계수와 해소는 **아래 「main(#237) 병합」 절**에 있다 — 그 절이 정본이고, 같은 수를
두 자리에 적지 않는다.

**셸 중복 래칫이 한 번 붉었고 한도를 올리지 않았다.** 새 래퍼의 플래그 `case` 가 형제 래퍼와 8 줄
축어로 겹쳐 짝이 5 → 6 이 됐다 — 공유 파일로 뽑아 5 로 되돌렸다(다른 래퍼의 호출부는 옮기지 않는다).

## 수정 라운드 1 — RED 선행과 재검증 (2026-12-05)

**RED 를 한 묶음으로 쟀다**(구현 전 · 모듈 넷 · 같은 run).

| 명령 | exit | 붉은 수 / 전체 | 무엇이 붉었나 |
|---|---|---|---|
| `:qualification:test` | 1 | **1 / 5** | 전각 숫자 접미가 커널과 어댑터에서 다른 키로 갔다(D-5a) |
| `:workflow:test` | 1 | **4 / 16** | 멈춤 넷(승인 상한 · 응답 불일치 · 쿼터 소진 · 자격 차단) — 전송 실패 arm 은 통과했다(멈추지 **않아야** 한다) |
| `:adapters:test` | 1 | **5 / 27** | 원천 셋(총수 어긋남 · 다른 공고 · 다른 차수) + 변환 둘(순번 충돌 · 코드와 슬래시 사이의 공백) |
| `:app:test`(표적 둘) | 1 | **3 / 10** | 한 run 의 쪽들이 같은 창을 보지 않았다 · 래퍼 argv 등식 둘(집합 · 실제 바인딩) |

**상한 test 의 RED 는 컴파일 층이다** — 상한 상수와 줄 선택 함수가 없으면 그 test class 가 서지 않으므로
구현과 같은 커밋에 들어왔다(그 자리의 RED 를 따로 재지 않았다 · 이 라운드의 정직한 한계).

- cmd: `ktlintCheck detekt --continue`(전 모듈 · 라운드 끝) · exit: **0**
- 핵심 결과: 세 번 돌았다 — ① `ReturnCount` 넷(결말 표 셋 + 순회 하나)·긴 줄 둘 ② `LoopWithTooManyJumpStatements`
  둘(멈춤을 `break` 둘로 적은 자리)·긴 줄 둘 ③ 연쇄 호출 한 줄. **전부 구조로 고쳤다** — 결말은
  `when` 표로, 쪽 순회는 「쪽 질의 수」를 유지하는 `while` + 후보 순회 helper 로(`@Suppress` 0)

- cmd: `python3 tools/duplication-ratchet.py`(라운드 중간) · exit: **1**
- 핵심 결과: adapters test CPD **152 → 154**. 한도를 올리지 않고 짝의 **양쪽**을 옮겼다 — 원천 test 와
  변환 test 가 같은 기대값 블록(15 줄)을 쓰고 변환 test 안에서도 한 쌍(11 줄)이 겹쳤다. 공용 fixture 에
  기대값 팩토리 하나를 두고 **열 자리**를 그것으로 바꿨다(기본값을 주지 않는다 — 주면 단언이 서로를 베낀다)

## 수정 라운드 2 — 판정 둘의 findings 열셋 (2026-12-05)

code-reviewer r2 `approve`(blocking 0 · medium 3 · low 5)와 verifier r2 `ready-for-review`
(blocker/high 0 · medium 2 · low 3)를 한 묶음으로 닫았다. **finding 마다 커밋 하나**다.

| finding | 처분 | 실측 |
|---|---|---|
| **vr R2-1** 불일치 하나가 갈래를 세운다 | 불일치는 **그 후보만** 건너뛰고(저장 0 · `mismatched`) 순회가 잇는다. 연속 `RESPONSE_MISMATCH_HALT_STREAK`(3 · 처방)에서 멈추고 종료 `1` — 2 는 `SuccessExitStatus=2 4` 안이라 울지 않는다. 답한 응답 하나가 연속 계수를 지운다 | RED 선행: workflow **15 중 3 붉음**(건너뜀·문턱·초기화) · app **10 중 1**(`expected:<FAILED> but was:<INCOMPLETE>`) → 구현 뒤 15/0 · 10/0. 가드에 단언 셋(불일치 run 이 1 · FAILED 갈래도 계수 · 두 사유 문면) |
| **vr R2-2** 배선 게이트가 `X.mode ?: RecordOnly` 를 못 본다 | **거동 여정이 닫는다**(아래 변이 표 M5′) — 구조 단언은 그대로 둔다(빠른 자리에서 「통째로 지웠다」를 잡는다) | verifier 의 꼴 그대로 재현: `LicenseEnforcementWiringTest` **2/2 초록** · 여정 둘 **각각 붉음**(제안 `but was:<[]>` · 단건 자격 축 불일치) |
| **cr N-1** §19.2 사전 확인이 영구 no-go | 키 존재는 **응답 단위 합집합** · 두 칸 금지는 **항목 단위** · 요건 축 두 칸은 **적어도 하나**(둘 다 없으면 미측정) · 표본 `numOfRows=20`(**호출 1 회 그대로 — 쿼터 산수 불변**) · `bidNtceOrd` 유무 계수 걸음 신설 · 두 칸 공존 공고의 종료 코드 `0`→`2` 정정 | 가드 전경 재실측(아래 acceptance) — runbook 문면 고정 집합 둘 초록 |
| **cr N-2** 변환 test 의 `shouldBe` 14 곳 | **공허하지 않다 → 그대로 두고 통제군을 남겼다.** 전수에서 같은 꼴 열 자리를 뽑아 셋으로 갈랐다 | 양방향 변이(기대를 `Parsed`↔`Unparsable`) **둘 다 붉음** · `Uncertain(UncertainReason.…)` 일곱도 붉음(안쪽 하위형이 전부 속성 없는 object) · `Skip(NoRestriction)` 하나는 멤버가 하나 · **`Skip(AlreadyHeld)` 둘은 공허**(같은 입력에서 `shouldBe` 초록 · `==` 거짓) → `==` 꼴 + 음성 대조 test |
| **cr N-3** `runCatching` 이 `Throwable` 을 삼킨다 | `catch (e: Exception)` 으로 좁히고, **말하는 자리를 app 출구 하나로**(로거 한 줄 · process 당 한 번 · 값·계정·공고도 예외 메시지도 **타입 이름도** 없다 — 아래 acceptance 의 리플렉션 census 게이트가 타입 읽기를 잡았다) | adapters `LicenseShadowTest` 13/0(던지는 기록 둘은 `IllegalStateException` 이라 좁힌 뒤에도 초록) · app `LicenseShadowLineTest` 5/0 · `CollectionArchitectureGateTest` 26/0 |
| **cr N-4** `answered()` 의 죽은 접속사 | **접속사를 남기고 주장을 바꿨다** — 함의(`!truncated` ⟹ `next == null`)는 **다른 파일의 불변**이라 기대지 않는다. 그 축을 재는 test 신설 | 변이(접속사 삭제) → 그 test 하나 붉음(`expected:<SourceUnavailable> but was:<Answered(…)>`) · 되돌린 뒤 13/0 |
| **cr N-5** `valueIn` 의 `firstOrNull` | **본류라 건드리지 않았다** — `OPEN-17I-CONCEPT-CONTRACT-MULTIPLICITY` 등재 + `FieldConcept` 주석이 그 id 를 가리킨다 | — (거동 변경 0) |
| **cr N-6** 멈춤 표 이름 부채 | `OPEN-17I-HALT-TABLE-NAMING` 등재 · `haltOf` KDoc 이 그 id 를 가리킨다(주인 없는 「그 slice 의 몫」을 장부 자리로) | — (거동 변경 0) |
| **cr N-7 · vr L-r2-2** 상한 누계 문면 | 「배수마다 한 번만」을 **배수에서만**으로 고치고 201~399 가 침묵인 사실을 적었다 · 누계가 **process 생애**의 것이라는 사실을 상수 KDoc 과 알려진 제한 16 에 | — (문면) |
| **cr N-8** 갈래 하한 `-lt 5` | 하한을 「양쪽 추출이 비지 않았다」로 낮추고 수는 집합 등식에만 | 양성 `갈래 … 집합이 같다(래퍼 5 · 등록부 5)` · **음성 대조**: 추출 패턴을 비우면 `BAD … 추출이 비었다(래퍼 0 · 등록부 5)` 로 어긋남 1(exit 1) |
| **vr L-r2-1** 가드 계수 낡음 | `milestone-17.md` 의 「+93(1637 → 1730)」을 걷고 **하한 문면 + 정본 가리키기**로 바꿨다(수정 라운드가 단언을 더하면 손으로 적은 수는 낡는다) | 아래 acceptance 가 현재 수를 낸다 |
| **vr L-r2-3** `cell()` 의 `single()` | 알려진 제한 18 등재(fail-closed 방향 · 오늘 test 초록) + 같은 자리를 조용히 지나는 `valueIn` 과의 어긋남을 OPEN 으로 | — |

**변이 — 라운드 2**(바꿔치우기 · 되돌림 확인).

| 변이 | 바꾼 것 | 구조·게이트 | 거동 |
|---|---|---|---|
| M5′ (**vr r2 R2-2 가 든 사각**) | verifier r2 의 꼴 그대로 — `ShadowSwitch.mode ?: LicenseEnforcement.RecordOnly`(`object` 는 배선 패키지 **밖**, 값 `Enforcing`) · 리터럴은 빈 둘에 **남는다** | `LicenseEnforcementWiringTest` **2/2 초록**(사각 재현) | 여정 둘 **각각 붉음** — 제안 본문이 `[]` 로 비고, 단건 평가의 자격 축이 기준선과 다르다 |
| N-4 변이 | `answered()` 에서 `next == null &&` 삭제 | — | `KonepsRequirementSourceTest` **13 중 1 붉음** |
| N-2 탐침 ⓐ | 변환 test 의 기대를 `Unparsable`↔`Parsed` 로 바꿔치움(양방향) | — | **둘 다 붉음**(공허하지 않다) |
| N-2 탐침 ⓑ | `Uncertain(RequirementDataAbsent)` 기대를 `CollectionFailed` 로 | — | **붉음**(`reason:` 줄까지 낸다) |
| N-2 탐침 ⓒ | `Skip(AlreadyHeld)` 단언의 **입력**을 바꿔 실제를 제도 사유로 | — | `shouldBe` **초록**(공허) · 같은 입력에서 `==` 는 **거짓** |
| N-8 음성 대조 | 가드의 래퍼 상수 추출 패턴을 비운다 | 어긋남 **1**(추출이 비었다) | — |
| 되돌림 | 넷 모두 원본 복사·`git checkout --` · 신설 `object` 는 그 파일의 꼬리와 함께 | — | `porcelain` 빈 출력 · `RecordOnly` 리터럴 **둘** 복귀 · 변이 흔적(`ShadowSwitch`) 0 |

**in_scope 대조(다섯째).** 라운드 2 가 더한 파일은 **0 이다** — `git diff --name-status` 가 라운드 1 의
마지막 산출물 커밋 대비 전부 `M` 이고, base 대비 계수도 그대로다(`A` 26 · `M` 28). in_scope 갱신
없고 복원 목록(46 인자)도 그대로다 — 집합 등식은 `rollback.md` 가 든다.

## main(#237 · 17C) 병합 — 합집합 검사 (2026-12-05)

겹친 파일 **일곱** 가운데 충돌 **둘**, 자동 병합 **다섯**. 충돌 둘은 「고르지 않고 다시 세기/합치기」로
풀었고(계약 갱신 절이 그 표를 든다), **자동 병합 다섯이 더 위험한 자리**다 — 충돌이 없다는 것은
git 이 두 변경을 겹치지 않는 것으로 봤다는 뜻일 뿐이고, 같은 본문이 접히거나 키가 두 번 서는 사고는
그 안에서 난다.

| 검사 | 기대 | 실측 |
|---|---|---|
| 면제 계수(충돌 ①) | 기계 산출 | tier1 **47** + tier2 **11** + tier3 **51** = **109** · 목록 안 중복 0 · 교차 중복 0 · 합 == 합집합 · 101 + 17C 1 + 17I 7 |
| OPEN id(충돌 ②) | 양쪽 신설이 다 남고 기존 행은 한 번 | 고유 id 319 → **330**(17I 5 · 17C 6) · 사라진 id **0** · 언급 횟수 어긋남 **0** · 표 행 1011 → **1023** |
| `architecture-policy.properties` | 키 합집합 · 중복 0 | 키 **172** · 중복 키 **0** · 양쪽 항목 전부 보존(17C 의 축 ①② 쌍 넷 포함) |
| `gate-tests.properties` | 양쪽 신설 test class 보존 | 항목 **627** 전부 고유 · 키 16 · 잃은 항목 **0** · 17C 의 일곱이 다 있다 |
| 줄 수 가산식 | base + ours + theirs | 가드 6303+272+13 = **6588** · runbook 3966+300+18 = **4284** · `milestone-17.md` 424+61+58 = **543**(셋 다 **정확히** 맞는다 — 어긋나면 접힘·중복을 뜻한다) |
| 제목·절 | 중복 0 · 유실 0 | 실제 제목(`##` 이상) 중복 **0** · 잃은 제목 **0**(runbook 105 · milestone 22) |
| 본문 접힘 | 없음 | 길이 20 자 넘는 **연속 동일 줄 0**(네 파일) · 고아 주석 줄 **0**(전 모듈 `.kt`) · 남은 충돌 표지 **0**(트리 전체) |
| 컴파일·거동 | 전건 | 위 acceptance 절의 「병합 뒤 전건」 |

## 수정 라운드 3 — 판정 셋의 findings 열여덟 (2026-12-05)

verifier r3 `not-ready`(medium 1 · low 1) · code-reviewer r3 `approve`(medium 1 · low 3) ·
**Codex r2 `request_changes`**(blocker 0 · high 7 · medium 5)를 한 묶음으로 닫았다. **finding 마다
커밋 하나**다. Codex 판정 JSON 은 evidence 에 넣지 않는다 — 원문 한 문장이 누출 패턴 어휘를 담는다.

| finding | 처분 | 실측 |
|---|---|---|
| **vr R3-1 · cr R3-2** 불일치의 「연속」 | **술어를 run 단위로** 바꿨다 — 불일치는 그 후보만 건너뛰고 순회는 끝까지 걷는다. run 이 끝날 때 `mismatched ≥ 문턱`(3 · 처방)이면 종료 `1`(FAILED)로 올려 경보가 운다. 「연속」 개념과 그 되돌림 규칙을 걷었다(문면 어긋남도 함께 사라졌다) | RED 선행 — workflow 셋(인접 불일치 뒤의 정상 후보가 **수집된다**) · app 둘(문턱 경계 · 멈춤 우선순위) 붉음 → 구현 뒤 초록. 래퍼 FAILED 문면 · 가드 단언 셋 · runbook §19.6 · 제한 13 을 같은 커밋에서 고쳤다 |
| **cr R3-1** §19.2 no-go 선 | 공통 축 키 셋(`bidNtceNo`·`bidNtceOrd`·`lmtSno`)마다 **거동 사유**를 붙였다 — `bidNtceOrd` 는 Codex 가 옳았다(매퍼가 차수 없는 행을 collection 경계에서 떨어뜨린다) | 그 거동을 mock server test 로 잠갔다(항목 0 · 떨어짐 1 · `CollectionMissingNoticeNumber`) · 계수 칸(`lmtGrpNo`·`rgstDt`)은 no-go 가 아니라는 걸음을 더했다 |
| **cr R3-3** 여정 증인의 정책 결합 | 복사 대신 **해소 결과를 쓰는 자리**를 고치고 `OPEN-17I-POLICY-CLOCK-MIRROR` 등재 | 여정 test 초록(거동 0) |
| **cr R3-4** 단일 멤버 의존 | tripwire KDoc — 멤버가 늘면 `shouldBe` 가 공허해지는 자리를 그 파일에 적었다 | — (문면) |
| **Codex [1]** 래퍼가 운영 env 통로의 JVM 옵션을 안 본다 | **실측 먼저**: 허용 형태 검사는 정의만 있고 **호출부가 0** 이었고(형제 넷 가운데 가진 래퍼 0) 표면 검사는 키 집합·shadow 리터럴만 봤다 → 머리말의 「이미 묶었다」가 거짓이었다. **공유 자리 하나**(`_prod_config_surface_ok`)에 값 검사를 세워 이 함수를 지나는 래퍼 전부가 함께 얻는다. 거절 문면은 값을 옮기지 않는다 | 가드 +6(금지 옵션 cfg 변종 · 치환 공허 검사 · 요건 래퍼 `3` · 일회 컨테이너 호출 0 · 문면에 값 0 · **형제 공고수집도 같은 자리에서 선다**) |
| **Codex [2]** 공유 `_prod_release_context` 의 xtrace 가 Compose JSON 을 싣는다 | r1 의 그 수법(`local -`+`set +x`)으로 `_prod_resolved_project` 를 뽑아 **그 구간만** 가리고 **이름 하나만** 돌려준다(JSON 은 함수 밖으로 나가지 않는다). 명령 치환으로 감싸지 않은 이유는 서브셸이 `_PROD_SURFACE_ERR` 를 삼키기 때문이다 | **음성 대조**: 가림 없는 같은 할당은 추적에 표지 **3 줄**, 가린 쪽은 `+ <함수명>` 한 줄. 가드 +3(표지 실은 cfg 로 종료 0 · `+ _prod_resolved_project` 도달 · 표지 **0 회**). 가드가 결함 하나를 잡았다 — `if ! cmd` 안의 `$?` 는 **부정의 결과**라 사유가 전부 기본 가지로 떨어졌다(`||` 로 고쳤다) |
| **Codex [3]** 총수 부재를 0 건 완결로 인정 | 완결 술어에 `sourceTotal == received` 를 더해 **재시도 가능 실패**로 돌린다(저장 0) | RED 선행 후 초록 · 쿼터 fixture 를 총수 있는 꼴로 다시 썼다 |
| **Codex [4]** 자격 차단 코드가 멈추지 않는다 | **먼저 실측**: 공유 분류표는 운영자 승인 정책값(P-4 ②③)이고 `NOT_RETRYABLE` 을 범위 밖 runbook 과 형제 갈래 셋이 쓴다 → 팀장이 준 **좁은 갈래**로 갔다(이 갈래 전용 사전 분류 `requirementBranchRejection`). 거절 사유마다 **다른 멈춤 토큰**(원장 어휘 그대로) | 개찰 test 초록(공유 표 무변경) · app test 가 토큰 구별을 잰다 · 부채는 `OPEN-17I-NOT-RETRYABLE-SHARED-TABLE` 에 닫는 레시피와 함께 |
| **Codex [5]** §19.2 「차수 없는 응답」 문면 | **코드가 정본** — 그 행은 비교에 닿지 않고 collection 경계에서 떨어진다. 문면을 그 거동으로 고쳤다 | 위 cr R3-1 과 같은 test |
| **Codex [6]** 월 경계에서 일일 장부가 갈라진다 | **재현된다**(runbook 이 그 구멍을 제한 16·§14.6 에 적어 두고 받아들이고 있었다). 공유 자리에서 고쳤다 — 호출 원장의 기준일을 `val` 로 두고 날이 바뀌면 `Exhausted(DAILY)` 로 멈춘다. 수집 래퍼 넷이 함께 닫혔고 방향은 fail-closed | RED 선행(앞 판은 `Allowed`) · 기존 단언 하나는 **주장을 바꿨다**(같은 probe 로 거부를 재고 구역 축은 그대로 갈린다) · runbook 넷 자리 정정 |
| **Codex [7]** 적재 뒤 되돌림 절차가 실재하지 않는 통로 | §14.5 ④ 의 통로로 다시 적었다(해석된 compose → `docker exec … psql`, 세 값 `if` 가드). 「도는 run 없음」은 래퍼가 쥐는 자리 셋으로 — 러너의 `run.lock` 은 **일부러 제외**(JVM POSIX 잠금을 `flock(1)` 이 보지 못한다, 그 사실을 문면에) | **버릴 환경에서 실행**(운영 DB·운영 컨테이너 무접촉): 찬 fixture 에서 `header|2`·`row|4` → `DELETE 2` → `header|0`·`row|0`(행을 따로 지우지 않았다 — CASCADE 실물) · 음성 대조에서 가드가 막아 `docker exec` **0 회** · `flock -n` 빈 자리 통과 · 쥔 자리 거부(1) |
| **Codex [8]** 재시도 전 429 를 쿼터 초과로 센다 | 쿼터 판정을 **최종 실패**에만 걸어 재시도가 뚫은 응답을 버리지 않는다 | RED 선행(`429 → 429 → 200` 이 완전한 응답을 버렸다) 후 초록 |
| **Codex [9]** 면허명 칸에 JSON 객체 | **JSON 타입이 보이는 경계**(이 오퍼레이션의 항목 매퍼 자리)에서 구조 값을 떨어뜨린다 — `CollectionContractViolation(SCALE)`(새 어휘 없음), 잃은 행이 있는 배치는 수집 실패라 `parsedRows` 가 늘지 않는다. 공통 매퍼의 「원문 그대로」 규칙은 **건드리지 않았다**(개찰 축의 객체 칸들이 그것에 기대 있다) | test 둘 — **같은 본문에서 그 칸만** 객체↔문자열로 바꿔 `dropped` 1 ↔ 행 1(본문을 짓는 자리는 하나다 — 둘로 두면 「같은 본문에서」가 문면만의 주장이 된다. fixture 의 항목 값이 문자열·`null` 뿐이라 본문은 손으로 짓는다) |
| **Codex [10]** 숫자 접미 이중 제거 | 적용 자리를 **커널 하나**로 — 어댑터는 원문 칸을 그대로 저장한다. 저장 값의 거동 변화를 알려진 제한에 적었다 | 왕복 test 신설(`SYN/2/1253` 보유 → 충족 · `SYN` 보유 → 불충족) · **음성 대조**: 앞 판 거동을 심으면 `SYN` 보유가 `Eligible(satisfiedGroups=[Numbered(001)])` — 거짓 자격이 그 자리에서 난다 |
| **Codex [11]** 출하 `mode=once` 를 지나는 시험이 없다 | 운영 인자로 **실제 러너 빈**을 켜는 E2E 신설(합성 조달청 응답 · 격리 DB · 출하 마이그레이션 구성) | 첫 run — 호출이 그 공고 하나 · V13 헤더 1(`COLLECTED`) · 면허 행 2 · 저장 면허명 집합 == 응답 · 마침 줄 계수 전수 · 서비스 키 0. 둘째 run(같은 차수) — **mock 이 받은 요청 그대로 1** · `alreadyStored=1` · `fetched=0` · 행 수 불변 |
| **Codex [12]** 손으로 적은 건수 | 17B census 의 수들을 **다른 질의의 참고치**로 내리고 「약 18 일」 나눗셈을 걷었다. 겹침은 **미측정**(두 계수에 전략 통과 여부가 없다). 이 갈래의 조건으로 세는 **읽기 전용 질의**를 §19 머리말에 뒀다 | runbook·`milestone-17.md`·scope.md 의 같은 주장을 함께 고쳤다 |
| **vr L-r3-1** 변이 되돌림에 `git checkout HEAD --` | 사실을 적는다: 라운드 2 의 변이 되돌림이 `git checkout --` 을 썼다(미커밋 산출물이 없던 자리라 손실 0). **이 라운드부터는 절삭**이다 — 라운드 3 의 음성 대조 둘은 python 으로 심고 python 으로 걷었고 `porcelain` 빈 출력으로 확인했다 | — |

**변이 — 라운드 3**(바꿔치우기 · 되돌림은 절삭).

| 변이 | 바꾼 것 | 구조·게이트 | 거동 |
|---|---|---|---|
| Codex [2] 음성 대조 | `_prod_resolved_project` 의 `local -`+`set +x` 가림을 **걷는다**(함수는 남는다) | — | 추적에 표지 **3 줄**(가린 판은 **0**) · 가드 단언 하나 어긋남 |
| Codex [1] 치환 공허 검사 | 금지 옵션 cfg 를 짓는 `jq` 치환이 **아무것도 바꾸지 않으면** fixture 가 스스로 죽는다 | 가드 안의 `_die` — 양성 대조가 아니라 **공허 방지**다 | — |
| Codex [10] 음성 대조 | 커널 앞 판 거동(어댑터가 접미를 한 번 더 깎는다)을 심는다 | — | `SYN` 보유가 `Eligible(satisfiedGroups=[Numbered(001)])` — **거짓 자격** |
| Codex [6] RED | 날 경계 재시작을 되살린다(기준일을 `var` 로) | — | `CollectionCallBudgetTest` 의 새 단언 붉음(`Allowed`) |
| 되돌림 | 셋 다 python 으로 심고 python 으로 걷었다 — `git checkout --` 을 쓰지 않는다(미커밋 산출물을 함께 지운다) | — | 각 변이 전후 `git status --porcelain` **빈 출력** |

**중복 래칫 — 짝의 양쪽을 옮겼다(한도 상향 0).** 새 E2E 와 mock 이 중복을 늘렸다
(`cpdCheckObserved --rerun-tasks` 뒤 adapters 152 → **155** · app 132 → **137** · 래칫 exit 1).
한도를 올리는 대신 짝마다 **양쪽**을 공유 자리로 옮겼다 — `MockLoopbackJsonServer`(loopback 서버
한 벌 · `respondJson`) · `mockQueryParam` · `e2ePostgres`·`e2eDataSource` · `bootCollectionOnce`,
그리고 adapters 쪽은 본문을 짓는 자리를 하나로. mock 넷과 E2E 하네스 둘이 그 자리를 함께 쓴다.
재실측: adapters **152/152** · app **130/132** → 래칫이 「130 으로 낮출 수 있다」를 냈고 그대로
낮췄다. 같은 라운드에 `:app:unusedImportGate` 가 **사본을 걷고 남은 import 넷**을 잡았다(ktlint·
detekt 는 조용했다 — 그 게이트가 보는 축이 따로 있다).

**in_scope 대조(여섯째).** 라운드 3 이 더한 파일은 **셋**이다(`A` 26 → **29**) — 전부
`app/src/test/kotlin/bidvector/app/collection/` 아래이고 in_scope 안이다. `M` 은 28 → **39** 이고 그
가운데 `procurement/.../CollectionCallBudget.kt` **하나가 in_scope 밖이었다** — 공유 자리에서
닫으라는 팀장 지시가 근거이고 `scope.md` 「수정 라운드 3」 절이 계약을 갱신한다. 복원 목록도
라운드 3 기준으로 재산출했다(`rollback.md`).

## 수정 라운드 4 — 판정 셋의 findings 열여섯 (2026-12-05)

**Codex r3 `request_changes`**(blocker 0 · high 4 · medium 4 · low 1) · code-reviewer r4 `approve`
(low 4) · verifier r4 `ready-for-review`(장부층 medium 1 · low 2)를 한 묶음으로 닫았다. **finding
마다 커밋 하나**다. Codex 판정 JSON 은 evidence 에 넣지 않는다 — 원문 한 문장이 누출 패턴 어휘를 담는다.
전제를 **먼저 재고** 들어갔다 — 아래 표의 「실측」 열에 전제가 거짓이던 둘이 있다.

| finding | 처분 | 실측 |
|---|---|---|
| **Codex [1]** 자정을 넘긴 run 이 어제 몫을 쓴다 | 두 자리다. ⓑ **공유 관문**(수집 갈래 넷이 모두 지나는 HTTP 전송 자리)에서 **전송 직전** 날을 다시 보고 어긋나면 `Denied(DAILY)` — 간격 대기가 자정을 넘기는 자리가 그것이다. ⓐ 배선이 **마운트된 run-state 잎의 기간**(새 필수 인자 `accounting-period`)이 기동일을 담지 않으면 **기동을 거부**한다 | ⓑ RED 선행(앞 판은 23:59:58 에 대기 뒤 **보냈다**) → 초록 · ⓐ RED 선행(지난 달 잎으로 기동) → 초록 + **같은 달 통과 통제군** + 몫 두 배 음성 대조. 형제 갈래 셋에는 ⓐ 대조가 없다(제한 24) |
| **Codex [2]** 처분 스크립트의 자격 값이 추적에 보인다 | `_prod_resolved_project` 가 **같은 가림 구간에서** DB 사용자·DB 이름을 함께 돌려준다(JSON 은 함수 밖으로 나가지 않는다) — 처분 스크립트는 이름 셋만 받는다 | 가드의 처분 갈래가 식별 실패 fixture 에서 **질의 0 회**를 단언한다 |
| **Codex [3]** 적재 뒤 되돌림이 산문뿐이라 재지 못한다 | 산문을 **스크립트**로 내렸다(`tools/prod-requirement-disposal.sh`) — 확인 인자 필수 · 잠금 둘 · release 식별 · 지우기 전후 수 둘 · 유지보수 표식 · 종료 코드 넷 | 가드 fixture **여덟 갈래**(두 표 0 → `0` · 확인 인자 없음 → `3` 질의 0 회 · 식별 실패 → `3` 질의 0 회 · 수를 못 읽음 → `3` · 지운 뒤 0 아님 → `5` · 잠금 경합 → `4` · 표식 유지 · 성공 문면) |
| **Codex [4]** 공란 식별자가 행을 통과한다 | 매퍼가 **빈 문자열도** 떨어뜨린다(`isBlank`) — 공고번호·차수·행 식별자 | RED 선행(공란 차수가 행이 됐다) → 초록 · 섞인 응답 test(항목 1 · 떨어짐 1 · `CollectionMissingNoticeNumber`) |
| **Codex [5]** 적재 뒤 수집이 계속 돈다 | 수집 래퍼가 **유지보수 표식**(`<run-state>/requirement-collection.halt`)에 선다 — 처분 스크립트가 질의 **전에** 그것을 쓰고, 걷는 것은 운영자의 `rm` 이다(§19.7 ⓑ 마지막 걸음) | 가드 ⑦ 두 갈래(표식 있음 → `3` 호출 0 · 표식 없음 통제군) · **새 거동**이라 scope.md 제한 23 과 runbook 에 증상까지 적었다 |
| **Codex [6]** 떨어뜨린 행의 수가 보고되지 않는다 | 이미 있었다 — **전제가 거짓**이다. 거부하지 않고 **섞인 응답**으로 그 사실을 잠갔다(계수가 마침 줄에 실린다) | 같은 응답에 정상 행 하나와 공란 행 하나 → `items.size=1` · `dropped=1` · 사유별 계수 1 |
| **Codex [7]** 문면 술어가 읽기 실패를 「없다」로 읽는다 | 술어를 **세 갈래**로 갈랐다(0 있다 · 1 없다 · 그 밖 **판정 불가**) — `grep` 종료 코드를 `case` 로 받는다. 자기 전제 넷을 같은 파일에서 단언한다 | 두 열 변이 — 문면 파일을 지우면 앞 판은 **초록**(어긋남 0), 새 판은 **판정 불가로 붉다**. 양성 대조: 표지를 심으면 `_expect_no_text` 가 어긋남 |
| **Codex [8]** 멈춤 사유가 로그에 남지 않는다 | **전제가 거짓이 아니었다** — 사유 토큰은 남지만 `println` 이라 수집 로그 축에 들지 않았다. logback logger 로 옮겼다 | 두 열 변이 — logger 를 걷으면 포착 로그에 사유 **0 줄**, 되돌리면 1 줄 |
| **Codex [9]** 면허명 꼴의 경계가 문서에만 있다 | §19.2 판독 규칙을 **세 단위**로 다시 적고 항목마다 go 조건을 붙였다(섞인 표본 통제군 포함) | 위 [4]·[6] 의 같은 test 가 그 문면을 든다 |
| **cr r4 R4-1** 완결 술어의 중복 조건 | 같은 타입의 `require` 가 이미 그 사실을 들므로 조건을 걷었다 — **남긴 조건과의 차이**(파일을 넘는 불변이라 컴파일이 보지 못한다)를 KDoc 에 적었다 | adapters 요건 전건 초록(거동 0) |
| **cr r4 R4-2** 금지 옵션 검사가 넓다 | 허용 꼴을 **정규식 하나**로 좁혔다(1~100 과 소수) — 거절 문면은 **값을 옮기지 않고 꼴만** 말한다 | 두 열 표 — 받아들이는 값 다섯 · 거절하는 값 여덟(0 · 101 · 접미 문자 · 빈 값 · 공백 · 다른 키) |
| **cr r4 R4-3** 처분 스크립트가 백틱 스캐너 모집단 밖 | 열거에 넣고 **파일 수 등식**(11)을 같은 커밋에서 올렸다 — 열거는 새 파일을 안 본다 | 변이: 신설 파일에 백틱을 심으면 스캐너가 **잡는다**(앞 판은 조용했다) |
| **cr r4 R4-4** JVM 꼴 검사의 반입 전 걸음 | runbook §3 에 **값을 찍지 않는** 한 줄을 넣었다(공유 술어를 그대로 부른다) · 서는 자리는 손으로 센 수에서 「그 조각을 source 하는 전부」로 바꿨다(vr r4 의 지적) | 가드의 산문 래칫이 그 줄을 등재본과 바이트로 비교한다 |
| **vr r4 R4-1**(장부층) 제한 21 의 근거가 거짓 | **verifier 가 옳다** — 해석된 compose JSON 은 자격 값을 **치환된 채 담는다**. 제한 21 을 사실로 고치고 `OPEN-17I-CONFIG-JSON-CREDENTIALS-IN-XTRACE` 를 등재했다. **싸게 닫히지 않아** 이 slice 에서 닫지 않았다 — 호출부마다 JSON 에서 꺼내는 값이 달라 한 가림 함수로 합쳐지지 않는다(값을 돌려주는 자리가 곧 가림의 경계다) | verifier 실측(자리값 env · DB 비밀값 2 회 · 운영자 자격 1 회) · 17I 가 만든 표면이 아니다 · 막는 것은 「운영 절차에 `bash -x` 가 없다」 하나이고 가드가 그 사실을 든다 |
| **vr r4 L-r4-1** 셋째 단언의 기준 | 규율대로 **착수 base ↔ 새 원천**으로 다시 셌다 — **여덟**이다(앞 원천 기준 일곱 + `config/quality/duplication-ratchet.toml`). 트리 동일성은 그대로라 복원 결과는 바뀌지 않는다 | 기계 산출 두 열(`git diff --name-status <원천> <새 원천> -- <복원 경로들>`): base 기준 **8** · 앞 원천 기준 **7** · 신설(둘 다에 없음) **31** · 나머지 M **32** — 셋을 더하면 복원 대상 전부(71) |
| **vr r4 L-r4-2** 면제 목록의 사전순 | 병합이 끼운 두 자리를 제자리로 — 기계로 정렬했다(그 순서를 재는 게이트는 없다) | 항목 47 · 사전순 True · 중복 0 · 면제 계수 109 불변 |

**R4-2 — 그 꼴이 wire 를 지나 화면에 닿는가**(제한 22 의 홉). 저장 원문 → 판정의 `requiredLicenses`
→ `licenseRequiredLicenses = judgement.requiredLicenses?.map { it.value }` → OpenAPI 배열 칸
→ 근거 화면의 **「공고가 요구한 면허」** 행(`license-required` · 쉼표로 이어 붙인다). 네 홉 전부
문자열을 **가공하지 않는다** — 그래서 거르기를 켜는 날 사용자가 코드 접미를 단 원문을 본다. 오늘은
`RecordOnly` 라 그 칸이 비어 영향이 0 이다(verifier 실측). 표시용 정규화는 켜는 결정과 함께 정한다.

**9b — scope.md 머리말의 실측 head 를 갱신했다.** 라운드 3 에서 머리말은 병합 커밋(`4fa7c93e9`)을
가리키고 `commands.md`·`rollback.md` 는 라운드 3 의 마지막 산출물 커밋(`be946e8f2`)을 가리켜 **두 수가
어긋났다**(verifier 가 그 사이 변경이 evidence 셋뿐임을 확인했다). 머리말을 라운드 4 의 실측 자리로
맞췄다 — 세 파일이 **같은 한 수**를 든다.

**변이 — 라운드 4**(바꿔치우기 · 되돌림은 절삭 · 변이 전 `porcelain` 빈 출력 확인).

| 변이 | 바꾼 것 | 구조·게이트 | 거동 |
|---|---|---|---|
| Codex [7] 음성 대조 | 문면 파일 둘을 **지운다**(술어가 읽을 것이 없다) | 앞 판 `! grep -q` = **어긋남 0**(거짓 초록) · 새 판 = **판정 불가로 붉다** | — |
| Codex [7] 양성 대조 | 금지 표지를 문면에 **심는다** | `_expect_no_text` 어긋남 1 | — |
| Codex [8] 음성 대조 | 멈춤 사유의 logger 호출을 **걷는다**(토큰은 남는다) | — | 포착 로그에 사유 **0 줄**(되돌리면 1 줄) |
| cr R4-3 음성 대조 | 신설 처분 스크립트에 백틱을 **심는다** | 모집단 등재 전 = 스캐너 조용 · 등재 뒤 = **잡는다** | — |
| Codex [1]ⓐ RED | 지난 달 잎으로 기동한다(기간 ↔ 기동일 어긋남) | — | 배선이 기동을 **거부**(앞 판은 조용히 그 달 원장을 seed 했다) |
| Codex [1]ⓑ RED | KST 23:59:58 에 간격 대기를 넣는다 | — | 앞 판은 자정 뒤에 **보냈다** · 새 판은 `Denied(DAILY)` |
| Codex [4] RED | 차수 칸을 **공란**으로 준다 | — | 앞 판은 행을 만들었다 · 새 판은 떨어뜨리고 수를 센다 |
| 되돌림 | 전부 python 으로 심고 python 으로 걷었다 — `git checkout --`·`git clean -fd` 를 쓰지 않는다 | — | 변이 전후 `git status --porcelain` 빈 출력 |

**전건 — 라운드 4**(`clean` 선행 · **test 가 실제로 실행되는 자리**에서 쟀다). 앞 라운드의 전건은
`:app:test` 만 실행하고 나머지를 UP-TO-DATE 로 지나쳤다(vr r4 의 지적) — 이 라운드는 `clean` 을
앞세우고 `--no-build-cache` 로 돌려 **모듈 test task 전부가 실행**된 것을 로그의 task 줄로 확인했다
(`UP-TO-DATE`·`FROM-CACHE` 가 붙은 test task 는 `:build-logic:test` 하나이고, 그것은 같은 트리에서
값싼 게이트 묶음이 **실행해** 초록을 낸 뒤라 선언 입력이 그대로다).

**세 번 돌았고 셋을 잡았다 — 전부 게이트가 설계대로 잡은 것이다.**

| # | 무엇이 붉었나 | 왜 | 처분 |
|---|---|---|---|
| ① | `:build-logic:test` 의 장부 전수 단언 **과** `:app:gateRegistrationGate` | 라운드 4 에 등재한 새 test 클래스가 `gate.tests.app` 블록 **끝**에 붙어 사전순이 깨졌다. 두 게이트가 **같은 술어**를 각각 든다 — 등재는 만드는 커밋에서 했지만 **자리는 전건에서만** 재어진다(표적 실행은 그 게이트를 지나간다) | 기계로 정렬(항목 158 · 사전순 True · 중복 0 · 신설 등재 True) |
| ② | 중복 래칫 adapters **153/152** · app **131/130** | 라운드 4 의 test 둘이 각각 짝 하나를 만들었다 | **한도 상향 0** — 짝의 **양쪽**을 공유 자리로(아래) · adapters 는 하나 줄어 래칫 제안대로 **152 → 151** 로 내렸다 |
| ③ | `:app:sizeGate`(함수 54 줄 / 한도 50) | ②의 수정이 호출 한 줄을 일곱 줄로 펴면서 두 배 셈 test 가 넘었다 | **꼴로** — 반복되는 두 토막(`fillWithDecemberEveningCalls` · 같은 꼴로 **두 번** 있던 `try/finally`)을 뽑아 **32 줄**. 두 열은 한 test 안에 그대로(나누면 「두 배였다」와 「이제 막힌다」가 서로를 보지 못한다) |

②의 처방은 라운드 3 과 같다 — **짝의 양쪽을 옮긴다**. adapters 는 「행 목록 → 봉투 → 서버 한 응답
→ 한 번 받기」 네 줄을 공유 helper 로 뽑아 요건 갈래와 **개찰 결과 갈래**가 함께 쓰고, app 은 원장의
시각·성공 줄 helper 둘을 **공유 파일**로 옮겨 원장 표면 test 와 기간 대조 test 가 함께 쓴다(축과
종류는 **인자로 받는다** — 기본값으로 숨기면 어느 축의 줄을 쟀는지가 호출부에서 사라진다). 사본을
걷고 남은 import 열은 `:app:unusedImportGate` 가 잡았다(ktlint·detekt·컴파일은 조용했다 — 같은 부류가
라운드 3 에도 있었다). ktlint 의 상위 task 는 그 뒤 **UP-TO-DATE 로 조용**해서 밑 task 를 `--rerun`
으로 강제 실행해 다시 쟀다.

- cmd: `./gradlew --no-daemon clean` → `./gradlew --no-daemon --continue --no-build-cache check`
  → `./gradlew --no-daemon qualityBaseline` → `python3 tools/duplication-ratchet.py` ·
  exit **0 · 0 · 0 · 0**(`BUILD SUCCESSFUL in 40m 34s` · `424 actionable tasks: 397 executed`).
  **무엇이 실제로 돌았나**(결과 XML 합산 — 손으로 적은 수가 아니다): tests **5115** ·
  failures **0** · errors **0** · skipped **4**(원천의 것) · 결과 XML **622**. 모듈별로
  adapters 1601 · app 1261 · workflow 875 · build-logic 461 · procurement 349 · decision 272 ·
  shared-kernel 94 · strategy 84 · settlement 51 · bidding 30 · qualification 37.
- cmd: `./tools/prod-guards-check.sh`(**전경** — `nohup` 아래 거짓 `어긋남 36`) · exit **0** ·
  `통과 1785 · 어긋남 0`(라운드 시작 1753 에서 **+32**).
- cmd: `bash -n` 네 래퍼(파일마다 한 호출) · exit **0 · 0 · 0 · 0**.
- 중복 래칫 재실측(`cpdCheckObserved --rerun` 뒤): adapters **151 / 허용 151** · app **130 / 허용
  130** · 그 밖 모듈 불변 · exit **0**.

## 수정 라운드 5 — 판정 셋의 findings 열하나 + CI 가 붉힌 게이트 하나 (2026-12-05)

**Codex r4 `request_changes`**(blocker 0 · high 5 · medium 3) · code-reviewer r5 `approve`(low 3) ·
verifier r5 `ready-for-review`(장부층 low 3)를 한 묶음으로 닫았다. **finding 마다 커밋 하나**다
(가드 fixture 가 같은 파일에 모이는 H1·H2·L-r5-2·R5-1·R5-2 는 한 커밋이다 — 중간 상태가 붉어
초록을 유지할 수 없기 때문이고, 파일마다 리뷰되는 단위는 그대로다). Codex 판정 JSON 은 evidence 에
넣지 않는다. **이 라운드가 마지막이다**(운영자 결정 2026-12-05) — Codex r5 는 없고 종결은
verifier ∥ code-reviewer 다.

**전제를 먼저 쟀다** — M6 의 두 주장(문자열 아닌 칸이 항목을 떨군다 · 그룹이 달라도 같은 순번이면
공고가 실패로 적힌다)은 변환 소스에서 확인했다. 뒤의 것은 행 이름이 **순번 하나**라서다
(`distinctBy(::serialNoOf)` — 그룹이 키에 들어가지 않는다).

| finding | 처분 | 실측 |
|---|---|---|
| **Codex H1**(= vr L-r5-1) 표식 검사가 잠금 **앞**이라 창이 있다 | 검사를 `_prod_stack_locks` **뒤**로 옮겼다 — 잠금을 쥔 채 읽으면 처분이 이 run 과 겹칠 수 없고, 겹치지 않는 처분은 검사 전에 표식을 남긴 것이다 | 가드가 그 순서를 **결정적으로** 재현한다(가짜 compose 의 버전 조회 — 잠금 앞의 마지막 docker 호출 — 가 그 순간 표식을 남긴다). 옮기기 **전**: exit **0** · `compose run --rm` **1 회**(= 처분 직후에 행을 다시 적었다). 옮긴 **뒤**: exit **3** · run **0 회** |
| **Codex H2** 지울 DB 와 컨테이너를 짐작한다 | 질의 **전에** app 의 `BIDVECTOR_PERSISTENCE_JDBCURL` 과 지울 DB 를 **URL 전체**로 대조하고(반입 가드와 같은 술어 · 자격 두 자리를 가린 문면) 어긋나면 질의 0 회로 선다. 질의·삭제는 `compose ps -q postgres` 의 **ID** 로 간다 | 가드 셋: 다른 DB → `3` · psql **0 회** · 컨테이너 부재 → `3` · psql **0 회** · 성공 갈래는 `docker exec -i pgfake` 로 가고 **이름 꼴은 나오지 않는다**(양성·음성 한 쌍). 대조 블록을 걷는 변이에서는 같은 세계가 **psql 을 호출한다** |
| **Codex H3** 달 대조와 원장이 시각을 **각각** 읽는다 | 기동 시각을 **한 번** 읽어 두 걸음에 같은 값을 준다(함수 시그니처를 바꾸지 않고 고정 시계를 주입한다 — 그 시그니처는 형제 갈래 셋이 쓴다) | 빈을 **직접 부르는** test: 읽기 수 `1` 을 값으로 단언 · 원장의 날이 12-31 이라 1-1 의 소비가 `Exhausted(DAILY)` · 통제군으로 그 날의 몫은 `Allowed`. 시계는 첫 읽기 뒤 **다음 날**을 내므로 두 번 읽는 구현에서만 둘째 값이 쓰인다 |
| **Codex H4** 선기록과 전송 사이에 자정이 든다 | PENDING 줄을 적은 **뒤** 허가 날짜를 다시 보고 어긋나면 `Denied(DAILY)` — 새 함수·새 표면 없이 기존 전송 자리 안에서 닫았다 | RED 선행(앞 판은 자정을 넘긴 run 이 **보냈다**) → `Denied(DAILY)`. 남는 틈은 `OPEN-17I-GATE-SEND-INSTANT-RESIDUAL-GAP` 으로 등재했다(마지막 확인과 소켓 쓰기 사이는 구조적으로 0 이 아니다) |
| **Codex H5** `lmtGrpNo` 의 꼴 소진이 아니다 | 요건 **네 칸**을 「문자열 또는 부재」 **한 표**로 본다(개념 목록 하나 · JSON 타입 소진 `when`) — `false`·`{}` 는 「요구 없음」이 아니라 **떨어뜨릴 항목**이다 | 네 꼴(bool 그룹 · object 그룹 · object 순번 · 숫자) + `null` **통제군** + 섞인 응답(`items 1` · `dropped 1`) |
| **Codex M6** go 조건이 운영 변환과 다르다 | §19.2 판독에 축 **둘**을 더했다: 요건 네 칸이 **문자열이 아닌 항목 수 0** · **같은 공고·차수의 `lmtSno` 중복 수 0**. 각각 음성 대조를 붙이고 go/no-go 목록에 넣었다. 빈 문자열은 `unparsableRows` 축이라 **미측정**으로 가른다 | 전제 확인(위) · 두 축 모두 **항목별·키 유무 검사만으로는 go 로 보이는** 표본이 음성 대조다 |
| **Codex M7** 모집단 측정이 조용히 생략된다 | 명시적 실패 분기(`else … >&2`) + 데몬·프로젝트 **못박기**(`COMPOSE_PROJECT_NAME` 이 compose 의 `name:` 을 이긴다) + 판독 규칙(「한 줄이 없으면 **측정 실패**다 — 0 이 아니다」) | §14.5 ④ 의 해석 다섯 줄은 **참조**로 쓴다 — 그 토막은 가드가 등재본과 **바이트로** 견주므로 사본을 두면 표지가 둘이 되어 그 등식이 선다(17I 가 r3 에 밟은 자리) |
| **Codex M8** E2E 부재 단언이 메시지만 본다 | 대상을 **메시지 + 예외 cause 체인 + 표준 출력·오류**로 바꿨다. 표준 출력을 잡는 블록은 공유 자리로 뽑았다(기동을 블록 안에 두는 사유까지 그 KDoc 이 든다) | 같은 파일의 **대조**: 표식을 cause 체인과 표준 오류에만 심고 좁은 축은 못 보고(`shouldNotContain`) 넓은 축은 본다(`shouldContain`) — 둘을 함께 단언하므로 공허하지 않다 |
| **vr L-r5-2** 지운 뒤 **한 줄** 응답이 미측정 | 가드 fixture 하나(부분 응답 세계) | `5` + 표식 남음. **변이**: 그 꼴 검사를 걷으면 같은 세계가 exit **0** 으로 끝난다(= 0 이 아닌 행을 두고 이미지를 되돌리는 길) |
| **vr L-r5-3** §19.7 의 계정 문면 | 연결 계정은 **해석된 `POSTGRES_USER`**(그 DB 의 소유자)이고, 필요한 **권한**은 두 표의 `DELETE` 뿐이라는 구별로 다시 적었다 | 앞 판은 app 의 계정 이름을 적어 운영자가 **명령 출력에서 보는 계정**과 어긋났다 |
| **cr R5-1·R5-2** | 표식을 남긴 뒤의 거절 **둘**이 그 사실을 문면에 싣고, 종료 코드 `3` 의 **두 갈래**를 머리말 표에 적었다 · 표식을 읽는 자리가 「**요건** 수집 래퍼」 하나임을 두 자리에서 분명히 했다 | 가드가 그 문면을 앵커로 잡는다 — 앵커는 **거절 문면의 것**이다(머리말 보고 줄에도 표식 경로가 있어 `표식` 하나로는 공허하다) |
| **CI `mutation` job**(판정 SHA 에서 붉었다) | 커널 모듈(`qualification`)에 그 술어의 **양방향** 단언을 두고, **acceptance 에 그 job 의 명령을 등재했다** | 원인은 라운드 4 가 `hasComparableLicenseKey` 를 커널에 더하고 그 거동을 **어댑터 test** 로만 잠근 것이다 — PIT 는 **모듈 자신의 test** 로만 변이를 죽이므로 셋이 살아 `102/133 = 76% < 77%` 였다. 로컬 재현이 CI 와 **같은 수**였고(래칫 상향 0), main(`6eab77750`)의 같은 job 은 초록이었다 |

**등재만 하고 닫지 않은 둘**: cr r5 R5-3(tier3 정렬 — slice 밖 · 종결 PR) · vr r5 L-r5-3 의
「등재됐는데 깔리지 않은 타이머가 **언제나** `UNKNOWN`」(감시 정책의 선택 — 운영자 판단 · 팀장 몫).

**새 표면 — 라운드 5**(값 획득 축 · 위 표와 같은 열은 `scope.md` 가 든다). 넷이고 **출하 표면 0**:
공유 셸 전역 둘(app 이 붙는 DB 의 URL) · 처분의 컨테이너 ID · test `internal` 둘 · 가드 shim env 둘.
**wire 에 새 칸은 0** 이고 운영자가 읽는 줄의 어휘도 그대로다.

**변이 — 라운드 5**(바꿔치우기 · 되돌림은 python 절삭 · 변이 전후 `porcelain` 빈 출력 확인).

| 변이 | 바꾼 것 | 구조·게이트 | 거동 |
|---|---|---|---|
| H1 RED(= 라운드 시작 판) | 표식 검사를 잠금 **앞**에 둔 판 | — | 사전 검사 창에서 처분이 끝나는 순서에서 래퍼가 **0** 으로 끝나고 `compose run --rm` **1 회**(새 판은 `3` · 0 회) |
| H2 음성 대조 | app JDBC 대조 블록(여덟 줄)을 **걷는다** | 거절 문면 단언 어긋남 1 | 다른 DB 세계에서 **psql 이 호출된다**(새 판은 0 회) |
| L-r5-2 음성 대조 | 지운 뒤 응답의 **꼴 검사**를 걷는다 | — | 한 줄 응답 세계가 exit **0**(새 판은 `5` + 표식) · 가드 어긋남 **2** |
| H4 RED | 선기록 뒤 자정을 넘기는 원장(기록이 시계를 민다) | — | 앞 판은 **보냈다** · 새 판은 `Denied(DAILY)` |
| H5 RED | 요건 칸에 `false`·`{}` 를 싣는다 | — | 앞 판은 **요구 없음**으로 읽었다 · 새 판은 그 항목을 떨구고 수를 센다 |
| H3 RED | 시계가 첫 읽기 뒤 **다음 날**을 낸다 | — | 두 번 읽는 판은 원장이 1-1 로 서서 상한을 다시 연다 · 새 판은 읽기 **1** 이고 1-1 소비가 멈춘다 |
| M8 대조 | 표식을 예외 cause 체인·표준 오류에만 심는다 | — | 좁은 축(메시지)은 **못 본다** · 넓은 축은 **본다** |

**중복 래칫이 짝 둘을 잡았다**(app 131 → **132** · 한도 130). M8 이 같은 꼴을 **셋째**로 만든
자리다 — **짝의 양쪽**을 공유 자리로 옮겨 app **129** 가 됐고 래칫 제안대로 한도를 내렸다(상향 0).
사본 제거가 규율의 통일과 같은 방향이었다: 사본이 셋이면 「어느 축을 보는가」가 갈래마다 저자 몫이
되고(그래서 이 갈래만 메시지를 봤다) 한 자리면 갈릴 수 없다. 사본을 걷은 뒤 ktlint 의
`function-signature` 가 한 줄씩 잡아 세 자리를 같은 커밋에서 폈다.

**전건 — 라운드 5**(`clean` 선행 · `--no-build-cache` · **test 가 실제로 실행되는 자리**에서 쟀다).
이 라운드는 acceptance 가 **둘**이다 — CI `check` job 과 **CI `mutation` job**(이번에 등재했다).

- cmd: `./gradlew --no-daemon clean` → `./gradlew --no-daemon --continue --no-build-cache check`
  → `./gradlew --no-daemon --max-workers=1 --continue mutationCheck` → `./gradlew --no-daemon
  qualityBaseline` → `./gradlew --no-daemon --continue cpdCheckObserved --rerun`
  → `python3 tools/duplication-ratchet.py` · exit **0 · 0 · 0 · 0 · 0 · 0**
  (`check` 는 `BUILD SUCCESSFUL in 46m 32s` · `424 actionable tasks: 399 executed, 25 up-to-date`).
  **무엇이 실제로 돌았나**(결과 XML 합산 — 손으로 적은 수가 아니다): tests **5131** · failures **0** ·
  errors **0** · skipped **4**(원천의 것) · 결과 XML **623**. 모듈 test task **열하나 전부 꼬리표
  없이 실행**됐다(`UP-TO-DATE`·`FROM-CACHE` 가 붙은 test task **0**). 모듈별 adapters 1608 ·
  app 1269 · workflow 875 · build-logic 461 · procurement 349 · decision 272 · shared-kernel 94 ·
  strategy 84 · settlement 51 · qualification 38 · bidding 30.
- cmd: `mutationCheck` · exit **0** — 이 slice 가 고친 모듈의 수: qualification **변이 133 · 죽임
  108 · 81%**(바닥 77% · 라운드 4 의 판정 SHA 에서는 **102/133 = 76%** 로 CI 가 붉었다). 그 모듈의
  `pitest` 는 **실행**됐고(입력이 바뀌었다) 나머지 모듈은 `FROM-CACHE` 였다 — 로컬 재측정의 사실로
  적는다(CI 는 매번 새로 돈다).
- cmd: `./tools/prod-guards-check.sh`(**전경** — `nohup` 아래 거짓 `어긋남 36`) · exit **0** ·
  `통과 1907 · 어긋남 0`.
- cmd: `bash -n` 네 래퍼(파일마다 한 호출) · exit **0 · 0 · 0 · 0**.
- 중복 래칫(`cpdCheckObserved --rerun` 뒤): adapters **151 / 허용 151** · app **129 / 허용 129** ·
  셸 짝 **5 / 허용 5** · 그 밖 불변 · exit **0**. **올린 한도는 없다.**


## 승인 전 일괄 — r6 판정의 장부 몫 (2026-12-06 · 라운드로 세지 않는다)

verifier r6 `ready-for-review` · code-reviewer r6 `approve`(판정 SHA `d4a472c68` · CI 다섯 green)
뒤의 **머지 전 한 묶음**이다. 코드 술어는 건드리지 않았다 — 문면 셋과 가드 사례 하나다.

| 지적 | 처분 | 실측 |
|---|---|---|
| **vr R6-1**(장부 medium) | 신설 OPEN 행과 `scope.md` 의 같은 문장이 **방향을 거꾸로** 적었다. 사실로 고쳤다: 기동의 seed 는 **선기록 줄만** 세고 그 줄은 틈 **앞**에 쓰이므로, 틈에서 자정이 지나면 그 호출은 앞 날의 몫으로 세어지고 새 날의 seed 는 그것을 보지 않는다 — **새 날의 실제 전송이 상한을 최대 1 넘을 수 있다** | 소스로 먼저 확인했다(`spend` 가 `PENDING` 만 세고 `at` 으로 가른다 · 관문은 선기록 → 날짜 재확인 → 전송 순서). 닫는 모양을 고르는 **운영자 결정의 전제**가 이 문장이라 문면만 고치고 거동은 그대로 둔다 |
| **vr L-r6-1**(low) | 처분 거절 문면의 **질의 매개변수 가림**이 코드에만 있고 측정이 없었다(가림을 지우는 변이에서 가드가 초록이었다). 가드 ⓗ 에 그 축의 변종 하나와 부재 단언을 더했다 | **RED 선행**: 가림을 걷는 변이에서 어긋남 **2**(가린 자리 표기 없음 · 합성 표식이 문면에 **축어로** 나온다). 되돌린 뒤 가드 `통과 1911 · 어긋남 0`(이 사례가 더한 단언 넷) |
| **cr R6-6**(low) | 공유 조각의 KDoc 이 「비밀값은 나가지 않는다」를 **무조건**으로 적었는데 바로 아래 처분은 같은 값을 **가린다** — 둘을 맞췄다: 자격 키는 내지 않지만 **URL 자체에 자격이 실릴 수 있고**, 그때의 값은 가림 구간 **밖**의 전역으로 나간다(추적 축은 `OPEN-17I-CONFIG-JSON-CREDENTIALS-IN-XTRACE` 와 같은 계열) | 문면만 — 거동 0 |
| **cr R6-5**(low) | §19.2 에 판독 지침 한 문장: 그 수가 0 이 아닐 때 **내용 칸의 비문자열**은 계약 위반이지만 **식별자 칸의 JSON 숫자**는 원천의 정직한 직렬화일 수 있어 「식별자 축의 수용 꼴」 결정으로 올린다(어느 쪽이든 go 는 아니다 — 가르는 것은 다음 행동이다) | 문면만 — go 조건의 수는 그대로 |

cr R6-1·R6-2·R6-3·R6-4 는 **종결 PR 후속으로 팀장이 등재**한다(이 묶음에서 하지 않는다).

## main(#240 · 17D) 병합 — 합집합 검사와 전건 (2026-12-06)

머지 전 head 최신화로 **고정 SHA** `86ec39ebf` 를 병합했다(`--no-ff` · 부모 둘 · stash 미사용).
겹친 파일은 여덟이고 **둘이 충돌**했으며, **충돌 없이 깨진 자리가 둘** 있었다.

| 자리 | 갈린 것 | 해소 |
|---|---|---|
| `source.scoped-packages` | 양쪽이 **각각 하나**를 더했다(`adapters.requirement` · `adapters.evaluationsnapshot`) | **둘 다 남겼다** |
| `EXPECTED_EXEMPT_COUNT` | **111 과 106** | 어느 쪽도 옮기지 않고 병합된 세 목록을 기계로 다시 셌다(목록 안 중복 0 · 교차 중복 0 · 합 == 합집합). **분해가 서는지**까지 봤다 — 공통 base + 내 증분 + 17D 증분 둘(`BidWorksheetQuery` · `SingleNoticeQuery`) · 양쪽이 지운 것 0. 주석은 17D 의 규율 문면(계수를 주석에 옮겨 적지 않는다)을 받았다 — 내 쪽 문면의 층별 수는 그 규율이 금지하는 사본이고 이미 낡아 있었다 |
| **조용히 깨진 둘** — 요청 E2E 와 제안 E2E | 17D 가 `NoticeByIdPort.find` 를 **판 번호 봉투**로 넓혔고 내 두 자리가 그 결과를 공고 자리에 그대로 넘기고 있었다 | 봉투에서 공고만 꺼낸다(판정은 판 번호를 쓰지 않는다). **자동 병합은 조용했고 컴파일이 잡았다** — 충돌 0 이 보존의 증거가 아니라는 그 부류다 |

**합집합 점검은 전부 기계다**: 충돌 표지 0 · properties 중복 키 0(네 파일) · `gate-tests` 의 열
전부 사전순·중복 0 · OpenAPI 중복 키 0(로드 OK) · Flyway 버전 중복 0(이 slice 는 마이그레이션 0) ·
공유 파일 여덟의 줄 수가 `base + 내 증분 + 17D 증분`과 **차이 0**(게이트 test 하나만 +1 이고 그것이
위 수기 해소다) · 가드의 백틱 모집단은 손댈 것이 없다(17D 가 `tools/`·`docker/` 를 만지지 않았다).

**전건 — 병합 뒤**(`clean` 선행 · `--no-build-cache` · 직렬 · `setsid` · 가드는 묶음 밖).

- cmd: `clean` → `--continue --no-build-cache check` → `qualityBaseline` → `--max-workers=1
  --continue mutationCheck` → `cpdCheckObserved --rerun` → `python3 tools/duplication-ratchet.py`
  → `bash tools/one-command-check.sh` · exit **0 · 0 · 0 · 0 · 0 · 0 · 0**
  (`check` 는 `BUILD SUCCESSFUL in 49m 32s` · `433 actionable tasks: 402 executed, 31 up-to-date`).
- **무엇이 실제로 돌았나**(결과 XML 합산): tests **5208** · failures **0** · errors **0** ·
  skipped **4**(원천의 것) · 결과 XML **635**. 모듈별 adapters 1641 · app 1310 · workflow 875 ·
  build-logic 461 · procurement 349 · decision 272 · shared-kernel 94 · strategy 84 · settlement 51 ·
  qualification 38 · bidding 33. 꼬리표가 붙은 test task 는 **`:build-logic:test` 하나**이고, 그것은
  같은 트리에서 값싼 묶음이 **실행해** 초록을 낸 뒤라 선언 입력이 그대로다.
- `one-command-check` 는 Kotlin 전건에 더해 **Python 열둘**(S-1~S-12)과 **web 열셋**(W-1~W-13 —
  마지막이 **여정 e2e**)을 돌았고 마지막 줄이 「완료」다.
- qualification mutation: **133 생성 · 108 죽임 · 81%**(바닥 77%).
- 중복 래칫: adapters **151 / 허용 151** · app **129 / 허용 129** · 셸 짝 **5 / 허용 5** · exit 0.
- 가드(**전경** · 묶음 밖): exit 0 · `통과 1911 · 어긋남 0`.

## 비밀값 스캔

- cmd: `grep -rniE -f config/quality/leak-patterns.txt` 를 이 slice 의 변경 경로에
- 핵심 결과: 새 어휘 0 — 서비스 키는 **이름으로만** 나오고(`bidvector.koneps.service-key`) 값이 들어오는
  자리는 운영 env 파일 하나다. 로그 한 줄은 계정을 싣지 않고 판정을 **닫힌 어휘 토큰**으로 적는다
- 라운드 2 재실측: evidence 세 파일에 **0 줄** · 같은 명령이 패턴 파일 자신에는 **4 줄**을 낸다
  (양성 대조 — 「0」이 도구가 조용한 것이 아니라 어휘가 없는 것임을 가른다). 라운드 2 가 더한 로그
  줄도 고정 문자열 하나다(예외 타입 이름조차 싣지 않는다)
- 라운드 5 재실측: evidence 세 파일에 **0 줄**(양성 대조는 그대로 **4 줄** — 「0」이 도구의 침묵이
  아니라 어휘의 부재임을 가른다). 라운드 5 가 더한 셸 문면은 **URL 을 가리는 쪽**이다(질의 매개변수와
  `//사용자:암호@호스트` 두 자리) — 어휘를 더하지 않는다
- 라운드 3 재실측: evidence 세 파일에 **0 줄**(양성 대조는 그대로 4 줄). 같은 명령을 runbook 에 돌리면
  **둘**이 나오고 둘 다 **이 slice 가 더하지 않은 줄**이다(보관 권한 절 · 전달 자격 절 — 어휘를 말하는
  산문이고 값이 아니다). 라운드 3 의 신설 test 둘은 **합성 자격 리터럴**을 쓰고 그 꼴은 형제 하네스의
  것과 같다. **Codex 판정 JSON 은 evidence 에 커밋하지 않는다** — 원문 한 문장이 그 어휘를 축어로
  담는다(`_workspace/` 의 레인 노트에만 있다)

## 알려진 제한

`scope.md` 「알려진 제한」 열둘이 정본이다. 첫 줄이 이 slice 의 성격을 정한다 — **이 오퍼레이션의 실
응답 표본이 저장소에 0** 이고, 대응률은 **첫 실 run 의 마침 줄**이 낸다.
