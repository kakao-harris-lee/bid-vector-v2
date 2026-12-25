# M19 / 19E-1 — commands

**실측 HEAD 는 `rollback.md` 가 든다.** 판정 SHA 는 PR 의 리뷰·조치 코멘트가 든다 — 실측 HEAD 뒤에 오는 커밋은
이 evidence 뿐이다.

운영 DB 접촉 **0** · 조달청 호출 **0** · 운영 경로 무접촉 · `tools/census/*`(읽기 전용 통로 포함) 실행 **0** ·
운영 compose 컨테이너에 대한 `docker` 명령 **0**(Testcontainers 가 띄운 것만 쓴다) · 운영 env 파일 읽기 **0** ·
journal 읽기 **0**.

## acceptance

판정은 **종료 코드**다.

| 명령 | exit | 핵심 결과 한 줄 |
| --- | --- | --- |
| `./gradlew --no-daemon check --continue` (실측 HEAD + 이 evidence) | **0** | `BUILD SUCCESSFUL in 18m 32s` · `424 actionable tasks: 49 executed, 375 up-to-date` · 실패 task **0** · 실패 test **0**. 알려진 빨강이 없는데 `--continue` 를 붙인 것은 **남은 빨강을 한 번에 보려던 것**이다. `:app:test` 와 app 의 등재·실행 게이트가 **UP-TO-DATE 가 아니라 실행**됐다 — 게이트 술어를 고친 라운드의 근거는 표적 실행(`--tests` 필터)의 초록이 아니라 **필터 없는 이 run** 이다 |
| `./gradlew --no-daemon cpdCheckObserved --rerun` (같은 커밋, 전건 앞) | **0** | 중복 래칫이 읽는 **관찰** 리포트를 병합 트리에서 다시 냈다(낡은 리포트 위에서 래칫을 재지 않는다) |
| `python3 -I tools/duplication-ratchet.py` | **0** | 모든 축이 허용치와 **같다**(한도를 올리지 않았다 — 셸 축 5/5 · web 축 0/0 포함). 병합이 같은 모듈에 test 둘을 가져왔는데도 adapters 축이 그대로다 |

종말 판정은 PR 의 CI 다(`container` job 을 포함한 job 다섯을 돌려서 판정한다 — 이 레인은 그 job 을 돌리지 않았다).

## E-9 — 수 넷이 러너에 닿는 길

**둘째 이음매를 두었다**(후보 포트를 넓히지 않았다). `app.collection.CandidateNarrowingOpener` 가 그 자리이고,
그 이음매에 꽂히는 것은 걷기 이음매와 **같은 객체**의 `open()` 이다 — 배선이
`CandidateNarrowingOpener { candidates.open() }` 로 꽂는다. 그 class 가 두 interface 를 직접 구현하지 **않는**
것은 타입 꼴 래칫 때문이다(D-3 · `typeShapeGate` 가 「구현 인터페이스 1」을 묶고 있고, 올리는 길은 ADR 개정이라
이 slice 밖이다 — 첫 판은 둘을 구현했고 전건이 그 자리에서 붉었다).

후보 포트(`workflow.collection.RequirementCandidatePort`)를 넓히지 않은 사유는 하나다: use case 가 부르지 않는
멤버가 `workflow` 의 포트에 서면, 그 포트를 구현하는 모든 자리가 쓰지 않는 멤버를 지게 된다(E-4 — 걷기의 계약은
움직이지 않는다 · `workflow/` 의 diff 가 0 줄이다).

꼴을 러너의 말로 옮기는 자리는 배선 class 의 **멤버** 함수 하나다(파일의 최상위가 아니다 — 층 게이트는 파일
class 를 배선 class 와 다른 자리로 세고, 그 자리가 어댑터 타입을 참조하면 허용 목록 밖이 된다).

## E-7 ⓗ — 게이트의 자리와 닫힌 목록

- 자리: `app/src/test/kotlin/bidvector/app/architecture/RequirementReadSiteGateTest.kt`(양성 · 공허 대조 · 심은
  자리의 대조가 한 class 에 있다) · 심은 자리는 `…/architecture/plantedrequirement/PlantedRequirementReader.kt`.
- 닫힌 목록의 자리: `config/quality/architecture-policy.properties` 의 `app.requirement-read.sites`(축->클래스 쌍).
- 항목의 수는 **여기 적지 않는다** — 세는 것은 게이트이고 목록의 정본은 그 키다.
- 술어: **두 층의 합집합이 한 관측**이다. (1) 부르는 자리 — 바이트코드의 **접근 관계**이고 보유자는
  `isAssignableTo` 로 본다(구현을 감싸 부르는 자리도 같은 축). (2) 표 이름을 든 자리 — 컴파일된 class 의
  **상수 풀 문면**이다(표 이름 상수가 `const val` 이라 쓰는 자리로 인라인돼 참조가 남지 않는다 · 대소문자를
  가리지 않는다 · 원천을 못 여는 class 는 접지 않고 **게이트를 세운다**). 보유자는 두 층 모두 **가장 바깥
  class** 로 접는다(익명 구현의 합성 이름에 기대지 않는다).
- 모집단은 정책의 **패키지 뿌리 전수**다(test 실행 classpath 의 모든 모듈이 든다 — 게이트는 문면보다 넓다).
  `workflow`·`adapters`·`app` 가 그 안에 있다는 단언은 모집단의 정의가 아니라 **공허 방지의 바닥**이다.
- 축의 **집합**은 test 안에 값으로 박혀 있다 — 축을 더하거나 지우는 일이 그 값을 함께 고치는 걸음이 된다.

## 경계 ㉰ — 요청에 실리는 것 (설계 검토 (2b) 의 「경계로 처리」 행)

후보가 조달청 요청이 되는 자리는 `buildKonepsOperationUri` 하나다. 그 자리가 **낼 수 있는 질의 인자 이름 전수**를
컴파일된 class 에서 셌다(문자열 템플릿이라 상수 풀이 아니라 `invokedynamic` 의 레시피에 있다):

```
javap -v -p adapters/build/classes/kotlin/main/bidvector/adapters/koneps/KonepsOperationDescriptorKt.class \
  | command grep -oE '[a-zA-Z]+=\\u0001' | sort -u
```

여덟 줄이 나오고(그 밖에 상수 `type=json` 하나) 그 가운데 **공고에서 오는 것은 둘**이다 — `bidNtceNo`(공고번호)와
`bidNtceOrd`(차수). 나머지는 자격 인자 · 쪽 번호 · 쪽 크기 · 오퍼레이션이 가진 조회 구분 상수 · 기간 창 둘
(이 오퍼레이션은 기간 창을 쓰지 않는다 — `requiresPeriodWindow` 가 거짓이고 `require` 가 그 등식을 잰다).
후보 타입이 싣는 둘째 칸(업종제한 축)은 이 자리에 **인자로 들어가지 않는다** — 함수의 서명이 `NoticeId` 만 받는다.

## 변이 — 바꿔치운 것과 붉어진 test

버릴 clone 에서만 돌린다(판정 worktree 가 아니다). 넣은 직후 `git diff --numstat` 으로 줄이 실제로 바뀐
것을 확인한 뒤 돌렸고, 변이 사이에 되돌렸다. 실행은 전부 `--rerun` 이고(캐시 적중은 실행이 아니다)
표적마다 **변이 없는 통제군**을 같은 명령으로 돌려 초록을 확인했다. 아래 표는 **수를 적지 않는다** —
적는 것은 바꿔치운 것의 이름과 붉어진 test 의 이름이다.

**몇 번 쟀는가는 행마다 다르다.** 앞쪽 열다섯 행은 두 번 잰다(이 slice 의 마지막 산출물 커밋에서 한 번 ·
main 병합 뒤 한 번)이고 두 판의 종료 코드와 붉어진 test 가 **같다**. 대소문자 두 행과 그 뒤의 두 행은
**한 번**이다 — 그 술어가 병합 뒤에 생겼으므로 앞 판에서는 잴 것이 없었다. 다시 재는 문턱은 「병합이 이
slice 의 **출하 코드나 test 소스**를 바꿨는가」이고 그 병합은 그러지 않았다(만진 in_scope 는 다른 작업의
신설 파일 둘과 등재 파일 한 줄뿐이며, 합쳐진 등재 꼴은 전건 `check` 가 잰다).

| 바꿔치운 것 | 붉어진 test |
| --- | --- |
| 창을 여는 자리에서 이은 조각을 **참으로 접는다**(`anyOf` 의 자리에 상수 참) | `NarrowedOpenCandidateWindowTest` — `후보 집합이 계정 합집합의 통과 집합 가운데 창 안의 것과 같다` · `좁힌 후보가 19B 의 후보보다 작다` · `청중이 비었거나 전부 아무것도 통과시키지 않으면 후보가 0 이다` |
| 이음에서 **낱말 배열을 버린다**(`termArrays` 를 빈 목록으로) | `CandidatePrefilterSqlFragmentTest` — `좁히는 갈래 둘을 이으면 자리와 배열이 절 수의 합이다` · `아무 행도 없음 갈래는 이음에서 빠진다`. `NarrowedOpenCandidateWindowTest` 넷도 함께 붉는다(자리 수 등식의 `require` 가 먼저 선다) |
| **전략 읽기 실패를 삼키고 그 계정을 뺀다**(`mapNotNull` + `runCatching`) | `NarrowedOpenCandidateWindowTest > 계정 하나의 전략 읽기가 실패하면 좁히기를 열지 않는다` |
| 창 질의의 **바깥 괄호를 벗긴다**(`AND (…)` → `AND …`) | `NarrowedOpenCandidateWindowTest` — `후보 집합이 …같다` · `좁힌 후보가 19B 의 후보보다 작다` |
| **넓게 읽고 쪽 안에서 거른다**(조각을 질의에서 빼고 받은 쪽을 거른다) | `RequirementCandidateNarrowingE2ETest` **둘 다** — `걸러질 공고가 쪽을 통째로 채워도 마지막 후보까지 호출이 간다` · `이미 적힌 후보가 첫 쪽을 채워도 예산을 쓰지 않고 다음 쪽으로 간다`(E-7 ⓑ 의 요구) |
| 꼴 줄을 **쓰지 않는다**(여는 걸음만 부른다) | `RequirementCollectionRunTest > 꼴 줄은 시작 줄 뒤 첫 쪽 앞에 선다` |
| **여는 걸음의 실패를 삼킨다**(`runCatching … getOrElse { 0,0,0,0 }`) | `RequirementCollectionRunTest > 여는 걸음이 실패하면 꼴 줄 없이 실패 줄로 끝난다` |
| **쪽마다 창을 다시 연다**(걷기 쪽의 거절을 열기로 바꿔치움) | `RequirementCollectionRunTest` — `좁히기를 열기 전에 쪽을 청하면 거절한다` · `한 run 의 쪽들은 같은 마감 창을 본다 — 걷는 사이에 시각이 전진해도` |
| 꼴 **줄**에서 두 칸을 맞바꾼다(전건 ↔ 아무것도 통과 안 함) | `RequirementCollectionRunTest > 꼴 줄은 계정 수와 갈래 셋의 수만 싣는다` |
| **배선이 꼴의 두 칸을 맞바꿔 담는다**(좁힘 ↔ 아무것도 통과 안 함) | `RequirementCollectionE2ETest > 출하 러너가 면허 요건을 V13 에 적재하고 같은 공고를 다시 부르지 않는다` |
| 요건을 읽는 **넷째 자리**를 production 에 심는다(저장소의 읽기를 부른다) | `RequirementReadSiteGateTest > 요건을 읽는 production 자리의 집합이 닫힌 목록과 같다` |
| 게이트의 **축 하나를 지운다**(면허 관문 축) | 같은 test. 「축마다 production 자리를 낸다」는 축 열거를 돌므로 지운 축에 대해 **공허해진다** — 축의 죽음을 잡는 것은 등식이다 |
| production 에 **저장소의 상수를 빌려 읽는** class 를 심는다(같은 모듈) | 같은 test(상수 풀 축) |
| production 에 **자기 SQL 로 요건 표를 읽는** class 를 심는다(다른 패키지) | 같은 test(상수 풀 축) |
| production 에 **포트로 요건을 읽는** class 를 심는다(저장소 class 를 이름으로 부르지 않는다) | 같은 test(저장소 포트 축) |
| 표 이름 축의 술어를 **대소문자 가림**으로 되돌린다 | `RequirementReadSiteGateTest > 심은 자리를 축마다 낸다 — 그리고 그 자리는 닫힌 목록 밖이다`(대문자로 적은 심은 자리를 놓친다) |
| production 에 자기 SQL 을 **대문자 표 이름**으로 적어 읽는 class 를 심는다 | `RequirementReadSiteGateTest > 요건을 읽는 production 자리의 집합이 닫힌 목록과 같다` |
| 표 이름을 든 class 를 심고 그 class 의 **원천을 못 여는 꼴**로 가린다 — 고친 판과 되돌린 판 **두 판** | 고친 판: `RequirementReadSiteGateTest` **셋**(등식 · 축마다 · 심은 자리). 되돌린 판(`?: return false`): **조용하다** — 그 구멍이 바로 이 라운드가 닫은 것이다 |
| 축 하나를 enum 에서 지우고 **그 등재 행 둘을 함께** 지운다 | `RequirementReadSiteGateTest > 게이트가 세는 축의 집합이 값과 같다` **하나만** — 다른 넷은 초록이고, 그래서 이 값 등식이 그 자리를 진다 |

**꼴을 세면 다섯으로 갈린다**(`numstat` 으로 센다) — 새 파일만 심은 것 **넷**(저장소 상수를 빌린 class ·
자기 SQL 의 class · 포트로 읽는 class · 대문자 SQL 의 class), 기존 파일에 **줄만 더한** 것 **하나**
(「넷째 자리를 production 에 심는다」), **줄만 지운** 것 **둘**(축 하나를 지우는 행 · 축과 등재 행을 함께
지우는 행), 심기와 바꿔치우기를 **함께** 쓴 것 **하나**(못 연 class 의 두 판), 그리고 양쪽을 세는
바꿔치우기 **열하나**다. 합이 표의 행 수와 같다. 게이트가 잡아야 하는 변화가 「자리가 하나 는다」인 행은
더하기일 수밖에 없고, 그 행들의 음성 대조는 같은 트리에서 변이 없이 돌린 통제군이 든다. **행을 더하면 이
문단을 함께 다시 센다**(리뷰 r2 의 당부).

## 안 잰 것

- **운영 규모의 실행 계획** — 좁힌 창 질의(계정마다의 조각을 OR 로 이은 꼴)의 운영 계획과 소요 시간. 씨앗 DB 의
  등식 test 는 거동을 재고 비용을 재지 않는다.
- **겹침** — 요건이 채워지는 공고와 판정이 실제로 읽는 공고의 겹침. 반입 뒤의 관측창이 그 자리이고
  `OPEN-17I-CANDIDATE-NARROWING` 의 행이 든다.
