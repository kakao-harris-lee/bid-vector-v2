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
| `./gradlew --no-daemon check --continue` (산출물 커밋 하나 앞) | **0** | `BUILD SUCCESSFUL in 19m 28s` · `424 actionable tasks: 60 executed, 364 up-to-date` — 알려진 빨강이 없는데 `--continue` 를 붙인 것은 **남은 빨강을 한 번에 보려던 것**이고, 이 run 에서 test·게이트가 전부 **실행**됐다 |
| `./gradlew --no-daemon check` (마지막 산출물 커밋) | **0** | `BUILD SUCCESSFUL in 16s` · `34 executed, 390 up-to-date` — 앞 run 과의 트리 차이는 `milestone-19.md` **하나**이고 그 파일을 선언 입력으로 든 task 가 없어 390 이 그대로 최신이다(실행된 34 는 집계 `check` · CPD 리포트 존재 게이트 · `koverVerify` · `contractGate`). **이 수가 「게이트를 돌렸다」의 근거는 앞 줄의 run 이다** |
| `python3 tools/duplication-ratchet.py` | **0** | 모든 축이 허용치와 **같다**(한도를 올리지 않았다 — 셸 축 5/5 · web 축 0/0 포함) |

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
- 항목은 **일곱 쌍**이다 — 수는 게이트가 센다(여기 옮겨 적지 않는다 · 목록의 정본은 그 키다).
- 술어: 바이트코드의 **접근 관계**다. 보유자는 `isAssignableTo` 로 보고(구현을 감싸 부르는 자리도 같은 축),
  호출자는 **가장 바깥 class** 로 접는다(익명 구현의 합성 이름에 기대지 않는다). 모집단은 `workflow`·`adapters`·`app`
  의 production class 전수이고, 세 모듈이 모집단에 있다는 것을 따로 단언한다.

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

## 안 잰 것

- **변이** — 이 문서는 변이의 수를 적지 않는다. 실측의 정본은 PR 의 검증 판정 코멘트다.
- **운영 규모의 실행 계획** — 좁힌 창 질의(계정마다의 조각을 OR 로 이은 꼴)의 운영 계획과 소요 시간. 씨앗 DB 의
  등식 test 는 거동을 재고 비용을 재지 않는다.
- **겹침** — 요건이 채워지는 공고와 판정이 실제로 읽는 공고의 겹침. 반입 뒤의 관측창이 그 자리이고
  `OPEN-17I-CANDIDATE-NARROWING` 의 행이 든다.
