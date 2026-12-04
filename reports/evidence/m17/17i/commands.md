# M17 / 17I — commands

base `a0b4e50054ea76418342364fd841e016f007d726` · 병합한 main `642c214143057260f5fc0561af90d21ddcf09d0d`(#236) · 동결 HEAD `290e802eb738e124a68f74fbf5247be6d81e5780`. **조달청 실호출 0 · 운영 DB 쓰기 0 · 운영 DB 읽기 0 ·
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
- exit: **0** — 계수의 정본은 아래 수정 라운드 절이다(마지막 산출물 커밋에서 실측: `통과 1739` · 원천 `1637` · 더한 단언 **102**). 구현 라운드에 적었던 `1730`/`93` 은 그 뒤 라운드가 단언을 더해 낡았다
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

**정본 전건은 수정 라운드 1 의 마지막 산출물 커밋 `d4de76deb` 에서 돈 것이다**(`--continue` 로
**첫 빨강 뒤가 미측정으로 남지 않게** 했다). 라운드 앞쪽 커밋들의 수는 옮기지 않았다 — F-2 거동 몫이
`:app:test` 를 바꿨으므로 그 task 가 **전수 실행**되는 자리에서 다시 쟀다.

- cmd: `./gradlew --no-daemon --continue check qualityBaseline` · exit: **0** —
  `BUILD SUCCESSFUL in 46m 12s` · `433 actionable tasks: 48 executed, 385 up-to-date` · 붉은 task **0**.
  **무엇이 실제로 돌았나**: `:app:test` 가 **실행**됐고 `1228 tests · failures 0 · errors 0 · skipped 0`
  이다(결과 XML 152 개를 합산 — 손으로 적은 수가 아니다). 그 안에 이 라운드의 새 여정 둘이 있다.
  다른 모듈의 test 는 UP-TO-DATE 이고(이 커밋의 delta 가 app test 소스 셋뿐이다) `qualityBaseline` 도
  UP-TO-DATE 다 — 그 task 는 라운드 내내 같은 상태였고(앞 라운드도 `26 up-to-date`) 선언 입력이 app
  **test** 소스를 담지 않는다. **앞선 전건 하나가 `:app:cpdReportPresenceGate` 로 붉었고 그것이 로컬
  전용 함정이다**: 변이가 `EvaluationWiring.kt` 의 mtime 만 올려 `cpdCheck` 가 UP-TO-DATE 로 남고
  리포트가 낡는다. `--rerun` 으로 둘(`cpdCheck`·`cpdCheckObserved`)을 강제 재생성해 **중복이 실제로
  는 것을 그때 봤다**(app 132 → 133 — 아래 짝을 걷어 132 로 되돌렸다). CI 는 깨끗한 트리에서 돌아
  이 함정이 없다
- cmd: `python3 tools/duplication-ratchet.py` · exit: **0** — 열셋 축 전부 한도와 **같거나 아래**
  (workflow 37/37 · adapters 152/152 · app 132/132 · 셸 5/5 — 한도를 올린 축 0). **app 축은 이 라운드에
  한 번 133 으로 붉었다** — 새 여정 둘의 arm 이 13 줄 63 토큰으로 겹쳤고, 한도를 올리지 않고 판정
  자체를 공유 fixture 한 자리로 옮겨(짝의 **양쪽**) 132 로 되돌렸다
- cmd: `./tools/prod-guards-check.sh` · exit: **0** — `통과 1739 · 어긋남 0`(원천 1637 + 이 slice 102).
  **전경에서 돌린다** — 같은 트리를 `nohup` 아래에서 돌리면 `어긋남 36` 이 나고 그 36 은 전부 신호
  단언이다(SIGHUP 무시 상속 · 이 라운드에 실측했다). 가드가 읽는 파일은 이 커밋 뒤 바뀌지 않았다
- cmd: `bash -n` × 3(래퍼·공유 술어·가드) · exit: **0 · 0 · 0**

**병합의 합집합을 계수로 확인했다**(충돌 하나 · 자동 병합 넷): OPEN 표 행 **334** = trunk 331 + 이
레인 셋 · 사라진 id 0 · `max(ours, theirs)` 를 넘는 중복 0 · 가드 `6288 + 15 + 199 = 6502` 줄 ·
runbook `3954 + 12 + 208 = 4174` 줄 · architecture policy 키 **172** 에 중복 0 이고 양쪽 키가 다 남았다 ·
runbook 절 번호 충돌 0(§19 는 이 레인 하나다).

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

## 비밀값 스캔

- cmd: `grep -rniE -f config/quality/leak-patterns.txt` 를 이 slice 의 변경 경로에
- 핵심 결과: 새 어휘 0 — 서비스 키는 **이름으로만** 나오고(`bidvector.koneps.service-key`) 값이 들어오는
  자리는 운영 env 파일 하나다. 로그 한 줄은 계정을 싣지 않고 판정을 **닫힌 어휘 토큰**으로 적는다

## 알려진 제한

`scope.md` 「알려진 제한」 열둘이 정본이다. 첫 줄이 이 slice 의 성격을 정한다 — **이 오퍼레이션의 실
응답 표본이 저장소에 0** 이고, 대응률은 **첫 실 run 의 마침 줄**이 낸다.
