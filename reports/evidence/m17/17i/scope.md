# M17 / 17I — 면허 요건을 채우는 경로 (구조화 응답만 · LLM 없음)

```yaml
milestone: M17
slice: 17i-license-requirement-fill
base_sha: a0b4e50054ea76418342364fd841e016f007d726   # main, PR #234(16B) 머지 커밋
head_sha: <리뷰 요청 시점에 기입>
in_scope:
  - qualification/src/main/kotlin/bidvector/qualification/LicensePolicy.kt   # D-5 — 코드 접미 규칙
  - qualification/src/test/kotlin/bidvector/qualification/
  - procurement/src/main/kotlin/bidvector/procurement/FieldConcept.kt        # D-3 — 새 개념 셋
  - procurement/src/main/kotlin/bidvector/procurement/KonepsOpeningAxisFieldContracts.kt
  - procurement/src/test/kotlin/bidvector/procurement/
  - workflow/src/main/kotlin/bidvector/workflow/evaluation/                  # D-6 — 집행 선언 · 기록
  - workflow/src/test/kotlin/bidvector/workflow/evaluation/
  - adapters/src/main/kotlin/bidvector/adapters/extraction/                  # D-4 — 원문 → 요건 행
  - adapters/src/test/kotlin/bidvector/adapters/extraction/
  - adapters/src/main/kotlin/bidvector/adapters/koneps/                      # D-2 — 포트 생성 자리
  - adapters/src/test/kotlin/bidvector/adapters/koneps/
  - app/src/main/kotlin/bidvector/app/wiring/                                # D-2 · D-6 — 배선
  - app/src/test/kotlin/bidvector/app/
  - config/quality/                                                         # 새 test 클래스·배선 등재본
  - tools/prod-requirement-collection.sh                                    # 신설 — 운영 래퍼
  - tools/prod-env.sh                                                       # 공유 술어를 더 뽑을 때만(거동 무변경 — 빈 diff 또는 가드 계수로 증명)
  - tools/prod-guards-check.sh                                              # 새 거동의 단언
  - docs/runbook/m7-7f-production.md                                        # §14 요건 갈래 절 — unit·timer·활성화·끄는 법·종료 코드
  - docs/discovery/capability-map.md                                        # OPEN-6F5-EXTRACTION-FILL 의 상태 · 새 OPEN
  - docs/discovery/regression-ledger.md                                      # R-QUAL-03 의 collapse 방향 한 줄
  - milestone-17.md                                                         # 17I 결과 한 문단
  - reports/evidence/m17/17i/
out_of_scope:
  - LLM 추출 — 0. `OPEN-6F4-NOTICE-BODY-SOURCE`·`OPEN-6F4-STR02-REQUIREMENTS-AXIS` 는 닫힌 채다(사용자 결정 2026-11-05).
  - 조달청 실호출 0 · 운영 DB 쓰기 0 · 운영 DB 읽기 0 · /etc·systemd 무접촉 · `sudo` 0.
    첫 실 run 과 설치·활성화는 머지·반입 뒤 runbook 단계(운영자).
  - 거르기를 **켜는 것** — 이 slice 는 `RecordOnly` 만 운영에 배선한다(D-6). 켜는 것은 실 표본 대조 뒤 별도 결정.
  - 지역·시평·실적 축의 판정 — 첫 정책 팩 뒤(`OPEN-QUAL-08`·`OPEN-QUAL-10`).
  - 별칭·포괄 코드 표의 **내용**(`OPEN-QUAL-07`) · 허용업종 결합 규칙(`OPEN-QUAL-11`) — 둘 다 열린 채 둔다.
  - 새 마이그레이션 0 · 새 테이블 0 — V13 의 요건 표를 그대로 쓴다(D-7).
  - `adapters.qualification` 패키지 — **한 줄도 만지지 않는다**(D-6 · 부재 단언을 굽히지 않는다).
acceptance_commands:
  - ./gradlew --no-daemon check                 # CI `kotlin` job 의 명령 그대로
  - ./gradlew --no-daemon qualityBaseline       # 같은 job
  - python3 tools/duplication-ratchet.py        # 같은 job (앞 check 가 남긴 observed CPD 리포트를 읽는다)
  - ./tools/prod-guards-check.sh
  - bash -n tools/prod-requirement-collection.sh   # 파일마다 한 호출(17J 계약 줄 — `bash -n f1 f2` 는 첫 파일만 본다)
  - bash -n tools/prod-env.sh
  - bash -n tools/prod-guards-check.sh
rollback: reports/evidence/m17/17i/rollback.md
```

> Python `ml-engine` job 은 돌리지 않는다 — `ml-engine/**` 를 한 파일도 만지지 않고, 워크플로가 두 job 의
> 소스가 겹치지 않는다고 스스로 선언한다. 줄이는 단위는 게이트가 아니라 **job** 이다.

## 무엇을 닫는가

`milestone-17.md` 17I · 완료 조건 6 · `OPEN-6F5-EXTRACTION-FILL`(6F-5-b 가 열리지 않은 자리) ·
D-6F5-17 이 「실제 소비자를 만드는 slice」로 넘긴 결정.

17F 가 실측한 것: 운영의 요건 상세 관측 **0 행** · 요건 헤더·행 **0 / 0** · 전 공고가
`Uncertain(RequirementDataAbsent)` · 면허 축 때문에 떨어지는 공고 **0 건**. 출하 코드에 고리 넷이
**전부 0** 이다.

## 착수 측정 (걸음 1 · 2026-12-04 · 실호출 0 · 운영 DB 질의 0)

전문은 `_workspace/m17-17i/01_measure-and-design.md`. 수만 옮긴다.

### 착수 물음 1 — 대응률

- **실 응답 표본은 저장소에 0 행이다.** 운영 DB 도 0(17F). 조달청 실호출은 사용자 승인 사항이라
  하지 않았다. 저장소의 면허 fixture 12 case 는 **전부 synthetic**이고 서로 다른 이름이 **4**,
  슬래시를 담은 이름이 **0** 이다.
- **분모가 닫힌 어휘가 아니다.** `licenseComparisonKey` 는 별칭 미등재 이름을 **원문 정규화 키로
  보존**하고 별칭표는 비어 있다(`OPEN-QUAL-07`). 「비어 있지 않은 비교 키를 얻는 비율」로 읽으면
  표본 42 꼴에서 **42/42 = 100%** 이고, 그 수는 거의 무내용하다.
- **값어치가 있는 측정 둘**(표본 = legacy 저장소의 `lcnsLmtNm` 축어 **42 꼴**, 합성 표지·공백 제외):
  - **V2 정규화 ↔ legacy 정규화 등식 — 같다 41 / 어긋난다 1 (2.4%)**. 어긋난 하나가
    `해양조사정보업(수로측량업/해도제작업/해양관측업)` 이고, V2 는 그것을
    `해양조사정보업(수로측량업)` 과 **같은 키로 접는다**(V2 키 28 / legacy 29). 접히는 방향이
    **넓은 요건을 좁은 보유로 충족시키는 쪽** = D-6F5-9~13 의 「가장 비싼 방향의 오판」이고
    `R-QUAL-03` 의 반대 방향 회귀다. **지금은 소비자가 0 이라 무해하고 이 slice 가 첫 소비자다.**
  - **슬래시 방향이 문서와 실측에서 반대다.** 조달청 문서는 *"면허제한코드/면허제한명"*(코드가
    앞), legacy 실측 docstring(2026-07-19)과 42 꼴 전부는 **이름이 앞**이며 머리말이
    *"면허명 형식은 `면허명/코드` 다"* 로 적는다. V2 커널은 **실측 쪽**에 서 있다.
- legacy 실측 집계(`license_limits` 보유 **591 건**): 그룹 내 면허 수 **1 개가 702 그룹의 88%** →
  행 하나가 이름 하나를 나른다. **한 칸에서 복수 이름을 쪼개는 산문 파서를 만들지 않는다.**
- **멈추지 않는다**(D-1).

### 착수 물음 2 — 호출 예산

| 수 | 값 | 출처 |
|---|---|---|
| 좁히기 전 모집단 → 넉넉한 술어 → 정확 일치 | 5,346 → **568** → 498 | 17B `commands.md` |
| 좁히기 비율 | **10.6%** | 유도 |
| 운영 창 공고×차수 / 주 환산 | 4,407 / 9,953.5 (census 가 **외삽**이라고 적는 수) | 17F census |
| 같은 공고번호가 차수 둘 이상(운영 창) | 248 / 4,407 = **5.6%** | 같음 |
| 포털 한도 | operation 별 **1,000 /일** | milestone-17 |

### 착수 물음 3 — 기록만 하는 단계

**지금 거르기는 꺼져 있지 않다 — 데이터가 없어서 안 걸릴 뿐이다.** `CandidateScreening` 의
`licenseScreening` 은 `Ineligible` 을 **그 자리에서 떨어뜨리고 스위치가 없다**. 요건 표가 차는
순간 거동이 바뀐다. 완료 조건 6 의 *"거르기는 꺼진 채 기록으로"* 는 **없는 스위치를 만들라는
요구**다(D-6).

### 다섯째 빠진 고리 — 17F 의 넷 밖이다

`decideQualificationFetch` 의 입력 `indstrytyLmtYn` 은 **어느 필드 계약에도 등재돼 있지 않다**
(출하 Kotlin 에서 KDoc 두 줄 말고 0 건). `payload_fields` 는 *"계약 등재 키 → 문자열"* 의 평평한
투영이라 미등재 키는 저장되지 않는다. 같은 이유로 `lcnsLmtNm`·`permsnIndstrytyList` 도 등재 밖이고,
LICENSE_LIMIT_DETAIL 의 등재 행은 **`lmtGrpNo`·`lmtSno` 둘뿐**이다. **조회 가치 술어를 부를 입력도,
변환이 읽을 투영도 지금은 없다.**

## 설계 검토 (Phase 2.5 — 구현의 입력)

게이트·계약형이라 구현 전에 돌았다. 전문은 `_workspace/m17-17i/01_measure-and-design.md` §5 —
**(0) 위협 모델 경계 문장 · (1) 열거인가 구성인가 · (2) 우회 12 · (2b) 값 획득 축 표(새 public
표면 전수 · `object` 커널 주입 자리 포함) · (3) 과잉·미달**. 구현은 그 표의 우회 각각에 어떤
게이트·test 가 걸리는지 **대응표**를 evidence 에 남긴다. **표는 수정 라운드마다 갱신한다**(새
public 표면이 늘면 in_scope 와 대조한다).

## 결정

- **D-1 간다 — 측정에서 멈추지 않는다.** 계약의 멈춤 조건은 「낮은 대응률」이고 측정이 낸 것은
  **방향 결함 둘**(collapse 1/42 · 슬래시 방향)이다. 둘 다 **LLM 으로 메울 문제가 아니라 정규화와
  계약으로 닫을 문제**이고 이 slice 안에서 test 로 잠긴다. 다만 **표본이 실 응답이 아니라는 사실과
  그 수**를 산출물에 적고, **첫 실 run 뒤 재측정**을 runbook 단계 + OPEN 으로 넘긴다.
- **D-2 포트 생성은 기존 수집 소스 표의 한 행이다.** `KonepsLicenseLimitDocumentSource` 를 새 배관
  없이 개찰 갈래가 쓰는 자리에 더한다. 호출은 `QualificationFetchDecision.Fetch` 를 요구하므로
  술어를 거치지 않은 호출이 **컴파일되지 않는다**(이미 그렇다 — 새 방어를 만들지 않는다).
- **D-3 필드 계약에 세 행을 등재한다**(새 `FieldConcept` 셋): `indstrytyLmtYn`(공고 목록) ·
  `lcnsLmtNm` · `permsnIndstrytyList`(LICENSE_LIMIT_DETAIL). **호출이 늘지 않는다** — 플래그는 목록
  응답에 이미 오고 나머지 둘은 이미 받는 응답의 칸이다. 등재가 닫는 것 둘: 조회 가치 술어의 입력이
  생기고, `unknownFieldCount` 가 두 필드를 영원히 「미등재」로 세는 **거짓 회계**가 사라진다.
  셋 다 사업자·개인 식별자가 **아니다**(P-10 (a) masking 은 개찰 축에만 — 포트 KDoc 이 이미 선언).
  **등재 전 공고는 플래그가 「없다」** — 그것을 `Skip(NoRestriction)` 으로 접지 않고 **「묻지 않았다」**
  를 네 번째 갈래로 둔다(`AwardMethodAxis` 넷 선례 — 모름을 제외로 접지 않는다).
- **D-4 원문 → 요건 행 변환은 `adapters.extraction` 의 형제 함수다.** LLM 경로의
  `toRequirementCollection` 과 **같은 그릇**(`RequirementCollection`)에 수렴한다 — 두 번째 그릇을
  만들지 않는다. 이름을 **지어내지 않는다**: 비어 있거나 코드만인 칸은
  `RequirementRow.Unparsable(serialNo)` 이고(순번조차 없으면 그 행은 `CollectionFailed` 쪽이다 —
  **가짜 `LmtSno` 를 만들지 않는다**), 커널이 그것을 `Uncertain(RequirementUnparsable)` 로 옮긴다.
  **「수집됨 · 해석 불가」가 `Eligible` 로도 `Ineligible` 로도 가지 않는다**(D-6F5-4 의 세 갈래 보존).
- **D-5 코드 접미 규칙을 실측 꼴로 고친다 — 이 slice 안에서.** `rawNormalizedKey` 의
  `substringBefore('/')` 를 **끝의 숫자 코드 접미만** 떼는 규칙으로 바꾸고 그 밖의 슬래시는 이름의
  일부로 보존한다(legacy `_CODE_SUFFIX_RE` 와 같은 규칙). **밖으로 빼지 않는 이유**: 17I 가 그
  함수의 첫 소비자이고, 미루면 collapse 를 안은 채 요건 표를 채운다 = **비싼 방향의 오판을 출하한다.**
  커널 거동 변화라 **RED 선행**이고, 측정의 3 꼴을 **키 집합 등식**(`shouldBe`)으로 고정한다 —
  존재 단언이 아니다(D-6F5-21 이 네 번째로 겪은 자리).
- **D-6 꺼짐을 선언으로 말한다 · 기록은 `adapters.qualification` 밖이다.**
  `LicenseEnforcement`(sealed, `RecordOnly`/`Enforcing`, **기본값 없음** — 배선이 잊으면 컴파일이
  깨진다)를 `licenseScreening` 이 받는다. `RecordOnly` 에서 `Ineligible` 은 **통과하되 사실이 남는다**
  (`CandidateScreening.Passed` 가 이미 verdict 를 나른다 — 새 그릇 0). 운영 배선은 `RecordOnly` 만
  쓰고 `Enforcing` 은 test 에서만 쓴다(켠 뒤의 거동도 지금 잠긴다).
  **`LicenseVerdict$` 마커를 굽히지 않는다** — D-6F5-10·14·15·17 의 부재 단언이
  `adapters.qualification` **패키지 전체**를 보므로(`is LicenseVerdict.Eligible` 한 줄도 RED, 실측)
  판정을 읽는 코드는 `workflow` 층에 둔다. 넓히면 세 라운드에 걸쳐 닫은 「호출을 남긴 채 결과만
  갈아치우기」가 다시 열린다 — **굽히는 비용(배선 한 자리)이 여는 비용보다 싸다.**
- **D-7 새 마이그레이션 0.** V13 의 요건 표와 `JdbcRequirementStore.save`(delete-then-insert, 세
  갈래 저장)를 그대로 쓴다. **정정 차수 무효화가 그 규율에 그대로 맞는다** — 요건 축은 공고×차수에
  매이고 축을 통째로 갈아 끼운다(부분 갱신 없음).
- **D-8 운영 래퍼는 16A·17J 꼴이다.** `tools/prod-requirement-collection.sh` — 잠금 둘 · 신호 trap ·
  값 없는 플래그 = 3 · `--calls-per-day` 상한(**기본값 없음** — 미설정이면 기동 실패) ·
  `RUN_STATE_DIR` 누적 · 종료 코드 번역. 술어는 `tools/prod-env.sh` 의 것을 **공유**한다(사본 금지).
  하루 몫이 모자라면 **멈추고 다음 주기가 이어 돈다**(개찰 갈래 종료 문면).
- **D-9 값 (테스트 단계 위임 — 레인이 제안하고 팀장이 확정).** 주기 **하루 한 번**. 정상 상태
  호출 ≈ **151/일**(일 신규 ≈ 1,422 × 좁히기 10.6%, `indstrytyLmtYn=N` 건너뛰기를 **0 으로
  보수적으로** 잡은 수) + 정정 재조회 ≈ **9/일** — 한도 1,000 의 **약 16%**. 상비 집합 백필
  **568** 은 **이틀**에 나눠 받는다(첫 run 이 하루 몫을 다 쓰지 않게). 시각은 **17J 가 확정한
  백업 시각 뒤 · 아침 사슬(07:10) 앞**.
- **D-11 「거르지 않는다」는 평가 경로에서만이다 — 제안 목록은 `Enforcing` 으로 둔다.**
  `Ineligible` 이 통과하면 **세 자리가 던진다**: `Suggestion` 의 `init { require(license !is
  Ineligible) }` · `SuggestionController.verdictLabel()` 의 `Ineligible -> error(...)` ·
  OpenAPI 가 `licenseVerdict` 를 **`ELIGIBLE`·`UNCERTAIN` 둘로** 선언한 계약(`OpenApiSuggestion
  ContractTest`). 그래서 갈래가 둘이다.
  - **채택 — 선언을 `screenCandidate` 의 인자로 두고 호출부가 각자 명시한다.** 평가 경로는
    `RecordOnly`(요건이 차도 후보가 남은 단계를 계속 지나고 verdict 를 싣는다 — 사람이 **두 방향
    모두**를 대조한다), 제안 목록은 `Enforcing`. **술어는 하나**(`screenCandidate`)이고 모드만
    선언되므로 「같은 규칙 두 벌」이 아니다. 위 세 자리의 단언이 **참인 채로 남고**, OpenAPI
    계약 게이트도 web 화면(17C)도 타지 않는다.
  - **물리친 갈래**: 제안 목록까지 `RecordOnly` — 대조는 더 온전하지만 OpenAPI enum 확장(계약 게이트
    절차) + 두 가드 해체 + 17C 의 미병합 화면 작업 의존을 한꺼번에 들인다. **값 하나를 바꾸려고
    계약 표면을 넓히지 않는다.**
  - **딸린 방어 하나**: `RecordOnly` 로 통과한 `Ineligible` 후보가 **알림을 내지 않는다**
    (`NotificationDisposition.Requested` 로 가면 자격 없는 공고를 운영자에게 통지한다). test 로
    잠근다 — 변이: 그 차단을 지우면 RED.
  - **딸린 대가 하나**: 그 후보들이 **ML 분석 예산을 쓴다**(`AnalysisBudgetExhausted` 가 이미
    상한을 든다). 알려진 제한으로 등재한다.
- **D-10 재사용이 기본이다 — 새 라이브러리 0.** HTTP·재시도·rate limit(`fetchSingleKonepsNotice` +
  Resilience4j) · 복수 행 보존(`rowIdentifierRawKeys`, 3B-2 F-1) · 「제한 없음」 ↔ 「수집 실패」
  (3B envelope 기계) · 세 갈래 저장·왕복(V13) · 일 상한·누적(개찰 갈래) · 래퍼 술어(`prod-env.sh`) ·
  요건 그릇(1C) 전부 **이미 있는 것을 부른다**.

## 알려진 제한 (산출물에 수로 적는다)

1. **실 응답 표본 0 행** — 대응률 측정의 표본은 legacy 42 꼴 + 집계(591 건 · 702 그룹)다.
2. `indstrytyLmtYn` 의 `Y`/`N` 분포 **미측정** — 그 필드를 등재해 모아야 안다. 예산은 건너뛰기를
   0 으로 잡은 **상계**다.
3. 주 환산 9,953.5 는 census 자신이 **외삽**이라고 적는 수다 — 연간 물량을 세우지 않는다.
4. 별칭표 공백(`OPEN-QUAL-07`) · 허용업종 결합 규칙 미결(`OPEN-QUAL-11`) 둘 다 열린 채다.
5. 「값이 있다 ≠ 값이 맞다」(17F §6) — 조달청이 보내는 값의 정확성은 이 slice 가 재지 않는다.
6. 첫 실 run 과 설치·활성화는 **머지·반입 뒤 runbook 단계**이고 `sudo` 는 운영자다.
7. 거르기를 켠 뒤의 두 방향 오판을 **사람이 대조**하는 일은 이 slice 밖이다 — `RecordOnly` 가
   그 대조의 입력을 만든다.
8. **`RecordOnly` 로 통과한 후보가 ML 분석 예산을 쓴다**(D-11). 상한은 이미 있고
   (`AnalysisBudgetExhausted`) 요건이 차기 전에는 통과하는 `Ineligible` 이 0 이라 오늘 비용은 0 이다.
9. **제안 목록·제안 API 는 `Ineligible` 을 보지 않는다**(D-11 채택 갈래) — 사람의 대조 표면은
   평가 run 기록이다. 제안 화면까지 넓히려면 OpenAPI 계약 게이트와 17C 의 화면이 함께 필요하고
   그것은 별도 결정이다.

## 팀장 확정 대상

| # | 물음 | 레인 추천 |
|---|---|---|
| 1 | 측정에서 멈추는가 | **간다**(D-1) |
| 2 | D-5 정규화 수정을 17I 안에서 하는가 | **한다**(D-5 의 사유) |
| 3 | `LicenseVerdict$` 마커를 굽히는가 | **굽히지 않는다**(D-6) |
| 4 | 타이머 시각 | 17J 확정 백업 시각 뒤 · 07:10 앞 (정확한 값은 17J 확정값 보고 제안) |
| 5 | 상비 568 백필 하루 / 이틀 | **이틀**(D-9) |
| 6 | 「거르지 않는다」가 제안 목록까지인가 | **아니다 — 평가 경로만**(D-11). 제안 목록까지 넓히면 OpenAPI enum 확장(계약 게이트) + 가드 둘 해체 + 17C 미병합 화면 의존을 함께 들인다. 넓히기로 정하면 **in_scope 를 먼저 갱신**해야 한다(`workflow/.../suggestion/` · `app/.../http/` · `openapi/**`) |

## 하네스 레인 변경

**없음** (착수 시점). `git log --oneline <base>..HEAD -- CLAUDE.md .claude/` 가 0 건이고,
리뷰 요청 시점에 재확인한다. 그래서 rollback 이 되돌리지 않는 하네스 경로가 없고, `base..HEAD` 의
커밋 집합이 곧 in_scope 경로의 변경이다.
