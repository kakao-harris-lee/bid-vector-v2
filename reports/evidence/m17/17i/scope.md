# M17 / 17I — 면허 요건을 채우는 경로 (구조화 응답만 · LLM 없음)

```yaml
milestone: M17
slice: 17i-license-requirement-fill
base_sha: a0b4e50054ea76418342364fd841e016f007d726   # main, PR #234(16B) 머지 커밋 — 착수 자리
merged_main: 86ec39ebf6680bbbc25b7e768ca416f1b675a095  # main, PR #240(17D) 머지 커밋 — 되돌림의 원천
                                                     # (앞 원천 `642c21414`(#236) → `08b294bf7`(#237)
                                                     # → `6eab77750`(#241) 에서 옮겼다 — 병합마다
                                                     # 그 병합 커밋으로 옮긴다)
head_sha: 88eaa3d0ba6746efa76ad88b7d18fffeb67c0ad7      # #240 병합 커밋 = 마지막 산출물 커밋
                                                     # = 실측 HEAD — 병합이 마지막 산출물 커밋 뒤에
                                                     # 오면 실측 자리가 그 병합 커밋이다
                                                     # 정본 전건·래칫·가드·되돌림 실측 모두 여기서
                                                     # 돌았다. 판정 SHA 는 그 뒤 evidence 커밋이다 —
                                                     # 둘은 구조적으로 다르고, 봐야 하는 것은 그 사이에
                                                     # **되돌림 대상이 움직였는가**다(rollback.md §4).
                                                     # commands.md·rollback.md 와 **같은 한 수**를 든다
                                                     # (vr r4 9b — 라운드 3 에는 셋이 갈려 있었다).
in_scope:
  - qualification/src/main/kotlin/bidvector/qualification/LicensePolicy.kt   # D-5 — 코드 접미 규칙
  - qualification/src/test/kotlin/bidvector/qualification/
  - procurement/src/main/kotlin/bidvector/procurement/DetailFetch.kt         # D-3 — 조회 가치 술어가 선언을 받는다
  - procurement/src/main/kotlin/bidvector/procurement/FieldConcept.kt        # D-3a ⓐ — 개념 토큰 셋
  - procurement/src/main/kotlin/bidvector/procurement/KonepsOpeningAxisFieldContracts.kt  # D-3a ⓐ — license-limit 두 행
  - procurement/src/main/kotlin/bidvector/procurement/CollectionPolicy.kt    # D-3a ⓐ — 공고 목록 축 한 행
  - procurement/src/test/kotlin/bidvector/procurement/
  - workflow/src/main/kotlin/bidvector/workflow/                             # D-12 — 수집·진단 use case
  - workflow/src/test/kotlin/bidvector/workflow/
  - adapters/src/main/kotlin/bidvector/adapters/requirement/                 # D-4 · D-6 — 원문 → 요건 행 · shadow(신설 패키지)
  - adapters/src/test/kotlin/bidvector/adapters/requirement/
  - adapters/src/test/kotlin/bidvector/adapters/architecture/ScopedAllowedRoots.kt  # 구현 라운드 — 층 게이트의 허용 뿌리(아래 「구현 라운드가 더한 것」)
  - adapters/src/main/kotlin/bidvector/adapters/retention/FieldConceptPiiAxis.kt    # acceptance 라운드 — 새 개념 셋의 PII 축 분류(같은 절)
  - adapters/src/main/kotlin/bidvector/adapters/koneps/                      # D-2 — 포트 생성 자리
  - adapters/src/test/kotlin/bidvector/adapters/koneps/
  - app/src/main/kotlin/bidvector/app/                                       # D-2 · D-6 · D-12 — 배선 · 진단·수집 진입점
  - app/src/test/kotlin/bidvector/app/
  - config/quality/                                                         # 새 test 클래스·배선 등재본
  - tools/prod-requirement-collection.sh                                    # 신설 — 운영 래퍼
  - tools/prod-requirement-disposal.sh                                      # 신설(수정 라운드 4) — §19.7 ⓑ 적재 뒤 처분
  - tools/prod-env.sh                                                       # 공유 술어를 더 뽑을 때만(거동 무변경 — 빈 diff 또는 가드 계수로 증명)
  - tools/prod-guards-check.sh                                              # 새 거동의 단언
  - docs/runbook/m7-7f-production.md                                        # **§19** 요건 갈래 절 — unit·timer·활성화·끄는 법·종료 코드(§14~§18 이 이미 있어 다음 번호다)
  - docs/discovery/capability-map.md                                        # OPEN-6F5-EXTRACTION-FILL 의 상태 · 새 OPEN
  - docs/discovery/regression-ledger.md                                      # R-QUAL-03 의 collapse 방향 한 줄
  - milestone-17.md                                                         # 17I 결과 한 문단
  - reports/evidence/m3/3a/policy-values.md                                 # D-3a ⓐ — P-17 등재 장부(운영자 승인 2026-12-04 · P-14·P-15·P-16 선례)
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
  # 로컬 전용 보정: 변이를 돌린 모듈의 CPD 쌍에 `--rerun` 을 붙인다(변이가 mtime 만 올리면 리포트가
  # 낡고 presence 게이트가 그 낡음으로 붉는다). CI 는 깨끗한 트리라 이 인자가 필요 없다.
  - ./gradlew --no-daemon --max-workers=1 --continue mutationCheck   # CI `mutation` job 의 명령 + `--continue`
  # `--continue` 는 로컬 전용이다: CI 는 그것이 없어 **첫 빨강에서 멈추고** 남은 모듈을 아예 돌리지
  # 않는다(실측 — 실패 run 의 산출물에 네 모듈만 있었다). 고칠 자리를 한 번에 보려면 전수가 필요하다.
  - ./tools/prod-guards-check.sh
  - bash -n tools/prod-requirement-collection.sh   # 파일마다 한 호출(17J 계약 줄 — `bash -n f1 f2` 는 첫 파일만 본다)
  - bash -n tools/prod-requirement-disposal.sh
  - bash -n tools/prod-env.sh
  - bash -n tools/prod-guards-check.sh
rollback: reports/evidence/m17/17i/rollback.md
```

> **워크플로의 job 은 다섯이고 이 slice 는 그 전부를 지목한다**(수정 라운드 5 — 앞 판의 사각). 돌리는 것은
> `check` 와 `mutation` 둘이다. `ml-engine` 은 `ml-engine/**` 를 한 파일도 만지지 않고 워크플로가 두 job 의
> 소스가 겹치지 않는다고 스스로 선언한다. `web` 은 `web/**` 밖이다. `container` 는 이미지를 짓고 스모크를
> 돌리는 job 이고 이 slice 는 `docker/**` 와 app 산출물의 **배선 한 자리**를 만지므로 CI 가 그것을 본다 —
> 로컬에서 이미지를 짓지 않는 것은 그 job 이 러너의 도구·캐시에 묶여 있어서다(호스트 규율). 줄이는 단위는
> 게이트가 아니라 **job** 이다.
>
> `mutation` 이 앞 네 라운드의 acceptance 에 **없었다**: in_scope 가 `procurement`·`qualification` 의 main 을
> 담는데도 지목하지 않았고, 그래서 그 job 은 로컬에서 한 번도 돌지 않았다. 네 라운드가 초록이던 것은 측정이
> 아니라 **여유**였다(라운드 4 판정 SHA 에서 처음 붉었다 — `qualification` 점수 축 하나).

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
- **D-3 (폐기 — D-3b 가 대체한다) 「필드 계약에 아무 행도 등재하지 않는다」.** 등재 자리는
  `contracts/**` 도 승인 태그 정책도 **아니다**(실측: `contracts/` 에 `FieldConcept`·`lcnsLmtNm`·
  `indstrytyLmtYn` 참조 **0**). 그런데 그 Kotlin 행은 **운영자 승인 `P-n` 항목으로** 들어온다 —
  `lmtGrpNo`·`lmtSno` 는 **P-9** 다(`policy-values.md` §1.7·§6b). 같은 문서가 `prcbdrBizno` 를
  일부러 미등재로 두며 *"계약 미등재가 차단의 실물이다"* 라고 적는다. 세 행을 더하는 것은 **새 `P-n`
  승인 항목**이고 이 레인이 스스로 가질 수 없다. **등재 없이 서는 길이 있어 그 길로 간다**:
  - ~~`lcnsLmtNm`·`permsnIndstrytyList` — 변환이 in-memory `RawNoticeObservation` 에서 읽는다.~~
    **이 길은 없다 — D-3a 가 정정한다**(아래).
  - `indstrytyLmtYn` — **수집된 적이 없다.** 그래서 **`Boolean` 을 넘기지 않는다**:
    `decideQualificationFetch` 가 **선언**을 받게 고친다(`AwardMethodAxis` 넷 선례 — 「모름」을
    불리언에 접으면 그것이 곧 모름을 제외로 접는 자리다). 오늘 값은 **「묻지 않았다」**이고 그
    갈래는 **조회한다** — fail-open 방향이 **쿼터를 쓰는 쪽**이고 판정을 틀리는 쪽이 아니다.
    쿼터는 넉넉하다(≈151/일 vs 1,000).
  - **대가 둘을 알려진 제한으로 등재한다**: `unknownFieldCount` 가 두 필드를 「미등재」로 세는 거짓
    회계가 남는다 · 저장 투영에서 요건을 **뒤늦게 백필할 수 없다**(원문 `payload` 에서는 가능).
    받는 쪽은 신설 **`OPEN-17I-FIELD-CONTRACT-REGISTRATION`**(`P-n` 승인 요청)이다.
    **수정 라운드 1 정정**(vr r1 L-2): 그 id 는 capability map 에 서지 않았다 — 등재는 **P-17 승인**
    으로 닫혔고(2026-12-04) 남은 축은 `OPEN-17I-RESTRICTION-FLAG-READ`(플래그 읽기·백필)와
    `OPEN-17I-CANDIDATE-NARROWING`(후보 좁히기)이다. 출하 KDoc 둘과 test KDoc 하나에 남아 있던
    그 id·문면도 같은 라운드에 고쳤다.
- **D-3a (정정 — 실측상 장애 · 팀장 결정 대상) 「등재 없이 서는 길」은 없다. 구조 게이트가 막는다.**
  D-3 을 쓸 때 근거로 삼은 것은 `mapRawItem` 이 공백 아닌 전 필드를 관측에 싣는다는 사실이었다.
  그것은 참이지만 **값을 꺼낼 수 없다**:
  - `RawNoticeObservation.fields` 는 **비공개**이고 공개 열람은 `valueOf(contract)`·
    `presenceOf(contract)` 둘뿐이다 — **둘 다 `KonepsFieldContract` 를 인자로 요구한다.**
    공개된 `keys` 는 **키 집합**이고 값이 아니다.
  - 그 타입의 KDoc 이 그것을 설계로 선언한다 — *"등재되지 않은 키는 canonical 값으로 소비될 수
    없다 — 소비 함수가 이 타입을 인자로 요구하는 구조 자체가 그 닫힘이다."*
  - **계약을 지어낼 수 없다**: 생성자와 `of()` 팩토리가 **둘 다 `internal`**(procurement 모듈)이고
    KDoc 이 그 이유를 적는다(*"`of()` 가 public 이면 다른 모듈이 그 자리에서 계약을 지어내 미등재
    키를 읽는 경로가 열린다"*). 실측: `adapters`·`app` 에 조립 지점 **0**. 공개
    `contractFor(rawKey)` 는 미등재 키에 **`null`** 을 낸다.
  - 남은 길은 `sourceText`(원문 JSON) 파싱인데 그 KDoc 이 **명시로 금지**한다 — *"도메인 소비
    함수는 이 값을 읽지 않는다 … 계약 없는 값의 도메인 유입 금지(위협 모델 우회 (1)(10))."*
  - **이 게이트는 옳고, 우회하지 않는다.** 이것이 바로 이 저장소가 *"계약 미등재가 차단의
    실물이다"* 로 적은 그 방어이고, 헬퍼 추출 같은 평범한 리팩터링으로 여는 것은 D-6F5-14 가
    세 번 겪은 실패 방향이다.
  - **그래서 요건을 채우려면 `lcnsLmtNm`·`permsnIndstrytyList` 의 필드 계약 등재가 필연이고, 그
    등재는 운영자 승인 `P-n` 항목이다**(`lmtGrpNo`·`lmtSno` 는 P-9 로 들어왔다). 레인이 스스로
    가질 수 없다 — **팀장 결정 대상**(아래 「블로커 판정」).
- **D-3b (팀장 판정 2026-12-04 — 갈래 ⓐ) 세 행을 등재한다.** `lcnsLmtNm`·`permsnIndstrytyList`
  (§1.9.5, `presentIn = LICENSE_LIMIT_DETAIL`) + **`indstrytyLmtYn`**(§1.5, `presentIn =
  NOTICE_LIST` — 문서가 *"서브콜 0회 판단의 입력이 목록 응답에 이미 있다"* 고 적는 자리). 등재 표의
  칸은 전부 **조달청 참고자료 문면 인용**이고(P-7 꼴 — 값이 아니라 격의 등재) **masking 축이
  아니다**(P-10 (a) 는 개찰 축의 사업자번호·대표자명이고, 이 셋은 면허·업종 이름과 `Y`/`N` 이다).
  운영자 승인 항목은 **P-17** 이고 **승인됐다**(2026-12-04 · 아래 절에 원문 축어). 구현은 승인을
  기다리지 않고 섰으며, 승인 범위는 **세 칸의 계약 등재까지**다.
  - **셋을 한 P 항목에 둔다** — P-14(기관 키 넷) · P-16(업무구분 키 넷, 용역·공사 서로 다른 축) ·
    P-9(§1.7 열셋 + §1.9.5 둘) 모두 **「한 축의 등재 결정 하나 = P 항목 하나」** 이고 `presentIn` 이
    갈리는 것이 항목을 가르지 않는다. 셋은 같은 결정을 이룬다 — 둘이 요건 내용을 나르고 하나가
    **그 서브콜을 할지 말지**를 정한다.
- **D-4 원문 → 요건 행 변환은 신설 `adapters.requirement` 에 선다.** LLM 경로의
  `toRequirementCollection` 과 **같은 그릇**(`RequirementCollection`)에 수렴한다 — 두 번째 그릇을
  만들지 않는다. **`adapters.extraction` 이 아니라 `requirement` 인 이유**: 그 패키지는 3C LLM
  경로의 것이고(입력이 `ExtractionAttempt`), 공유할 로직이 없다(LLM 은 이미 쪼개진 이름을 준다).
  shadow decorator 와 **같은 관심사**(구조화 응답의 요건 수집)가 한 패키지에 선다.
  이름을 **지어내지 않는다**: 비어 있거나 코드만인 칸은
  `RequirementRow.Unparsable(serialNo)` 이고(순번조차 없으면 그 행은 `CollectionFailed` 쪽이다 —
  **가짜 `LmtSno` 를 만들지 않는다**), 커널이 그것을 `Uncertain(RequirementUnparsable)` 로 옮긴다.
  **「수집됨 · 해석 불가」가 `Eligible` 로도 `Ineligible` 로도 가지 않는다**(D-6F5-4 의 세 갈래 보존).
  - **슬래시 방향을 조용히 접지 않는다**(팀장 항목 1). 규칙은 하나다 — **끝의 `/<숫자>` 만** 코드
    접미로 떼고, 그 밖의 슬래시는 **이름의 일부**다. 그래서 세 갈래가 갈린다: ⓐ `명/숫자` → 이름 =
    앞부분(legacy 실측 방향) ⓑ **`숫자/명`**(조달청 문서 방향) → 뒤를 이름으로 **집지 않고**
    `Unparsable` 로 떨어진다 ⓒ 숫자 아닌 슬래시(`…(수로측량업/해도제작업/…)`) → 전체가 이름이다.
    **방향이 기대와 다르면 계수에 잡힌다** — 첫 실 run 의 `unparsable` 수가 그 판별이다(D-12).
  - **D-4a (실측 제약) 한 원문 행이 두 필드를 함께 싣는 꼴은 `CollectionFailed` 다.** V13
    `notice_requirement_row` 의 PRIMARY KEY 가 `(공고번호, 차수, serial_no)` 라 **순번 하나에 행
    하나**다. 그런데 legacy fixture 가 한 `<item>` 에 `lcnsLmtNm` 과 `permsnIndstrytyList` 를 **함께**
    싣는 꼴을 보인다(`{"lcnsLmtNm": "종합공사업", "permsnIndstrytyList": "엔지니어링 협회 회원"}`).
    길이 셋이고 둘은 **쓰지 않는다**: ⓐ 허용업종 쪽을 **버린다** → 커널의 `evaluateGroup` 에서
    혼합 그룹이 제한 전용 그룹이 되어 **`Uncertain(허용업종 결합 규칙 미결)` 이 `Ineligible` 로
    바뀐다**(U-5 위반 — 미결을 확정으로 쓴다). ⓑ 순번을 **지어낸다**(`${lmtSno}-P`) → 가짜 `LmtSno`
    금지. ⓒ **채택** — 그 공고의 수집을 `CollectionFailed` 로 내고 래퍼가 `unrepresentable` 로
    **따로 센다**. `CollectionFailed` → `Uncertain(CollectionFailed)` 라 **오늘과 같은 갈래**이고
    어느 방향으로도 확정을 만들지 않는다. 행 단위 `Unparsable` 로 떨어뜨리지 **않는 이유**: 그룹 안이
    AND 라 행을 빼면 남은 요구가 **느슨해져** 가짜 `Eligible` 이 설 수 있다(`{A,B}` 요구가 `{B}` 가
    된다). 빈도는 첫 실 run 이 재고(legacy 는 *"수집·운반업 행에만"* 붙는다고 적는다), 받는 쪽은
    신설 **`OPEN-17I-BOTH-FIELD-ROW`** 다.
- **D-5 코드 접미 규칙을 실측 꼴로 고친다 — 이 slice 안에서.** `rawNormalizedKey` 의
  `substringBefore('/')` 를 **끝의 숫자 코드 접미만** 떼는 규칙으로 바꾸고 그 밖의 슬래시는 이름의
  일부로 보존한다(legacy `_CODE_SUFFIX_RE` 와 같은 규칙). **밖으로 빼지 않는 이유**: 17I 가 그
  함수의 첫 소비자이고, 미루면 collapse 를 안은 채 요건 표를 채운다 = **비싼 방향의 오판을 출하한다.**
  커널 거동 변화라 **RED 선행**이고, 측정의 3 꼴을 **키 집합 등식**(`shouldBe`)으로 고정한다 —
  존재 단언이 아니다(D-6F5-21 이 네 번째로 겪은 자리).
- **D-6 (갱신 — 팀장 항목 6) 꺼짐은 shadow 다 — 요건 표를 읽는 자리 하나에서 끊는다.**
  `LicenseEnforcement`(sealed, `RecordOnly`/`Enforcing`, **기본값 없음** — 배선이 잊으면 컴파일이
  깨진다). `RecordOnly` 에서는 판정에 들어가는 입력이 **`RequirementCollection.DataAbsent`** 이고,
  그래서 screening·표시가 보는 값이 **오늘과 바이트 동일**하다(요건 부재와 **같은 갈래** — 꼴이
  비슷한 것이 아니라 같은 값이다). 채워진 요건으로 낸 실제 판정은 **기록으로만** 나간다(D-12).
  - **끊는 자리는 store 읽기 하나다.** 요건 표를 읽는 어댑터는 **둘**이다 —
    `StoredRequirementLicenseGate`(verdict)와 **`StoredRequirementLicenseJudgement`**(봉투, 7C ②).
    봉투의 `requiredLicenses`·`requirementSourceFields`·`unparsableRowCount`·`validity` 는
    `qualificationFieldsOf` 를 거쳐 **사용자 가시 응답에 그대로 나간다**. verdict 만 가리면 그 칸들이
    「요건이 찼다」를 누설하고 등식 test 가 봉투에서 깨진다.
  - **D-6a (실측 정정) 끊는 자리는 store 가 아니라 포트 둘이다.** 앞 문면은 「store 를 감싸는
    decorator」였는데 **그 자리가 없다**: 두 어댑터가 생성자로 받는 것은 인터페이스가 아니라 **구체
    클래스 `JdbcRequirementStore`** 이고(실측), Kotlin 클래스는 기본이 `final` 이라 바깥 패키지에서
    그 자리에 다른 구현을 넣을 수 없다. store 자리를 열려면 `adapters.qualification` 을 고쳐야 하고
    그것은 out_of_scope 다. **그래서 `LicenseGatePort`·`LicenseJudgementPort` 를 감싼다** — 둘 다
    `fun interface` 이고 **배선 bean 하나가 전 소비자**(`EvaluateCandidatesUseCase` ·
    `ListSuggestionsUseCase` · `EvaluationCommitWiring`(알림) · `EvaluationDryRunFactory` ·
    평가 봉투)에 그 포트를 나른다. 스위치는 여전히 **하나**이고, 끊는 자리가 **소비자 앞**으로
    옮겨져 오히려 전수가 보장된다.
  - **`RecordOnly` 의 값은 조립하지 않고 커널에서 받는다.** decorator 가
    `LicenseEligibility.judge(RequirementCollection.DataAbsent, <그 계정의 보유 선언>, policy)` 를
    부른다 — 오늘 빈 표가 지나는 **그 함수 · 그 분기**다. `LicenseVerdict.Uncertain(...)` 를 손으로
    짓지 않는다(짓는 순간 「오늘과 같다」가 문면 주장이 되고, 커널이 바뀌면 조용히 갈린다).
    실제 판정은 delegate 가 내고 **기록으로만** 나간다.
  - **decorator 는 `adapters.qualification` 밖에 둔다** — 그 패키지를 **한 줄도 만지지 않는다**는
    out_of_scope 를 지킨다. **마커를 굽히지 않는다**(D-6F5-10·14·15·17 — `is
    LicenseVerdict.Eligible` 한 줄도 RED, 실측). 넓히면 세 라운드에 걸쳐 닫은 「호출을 남긴 채
    결과만 갈아치우기」가 다시 열린다.
  - **출하 배선의 값은 `RecordOnly`** 이고 `Enforcing` 은 test 에서만 쓴다(켠 뒤의 거동도 지금 잠긴다).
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
  **568** 은 **이틀**에 나눠 받는다(첫 run 이 하루 몫을 다 쓰지 않게). 시각은 **08:10**(팀장 제안 —
  17J 백업이 06:40 시작·상한 20 분이라 07:10 앞에 자리가 없다. 아침 사슬 relay 07:40 뒤, 낮 수집
  13:10 과 겹치지 않는 상한). 다른 갈래와 **잠금으로 직렬**. 실측 소요가 그 상한을 넘으면 근거와
  함께 다른 값을 제안한다.
- **D-12 (신설 — 팀장 항목 6 의 「기록 자리」) 기록은 새 마이그레이션 없이 선다.**
  - **수집 쪽 기록 = 요건 표 자신**(`notice_requirement{,_row}`). `RecordOnly` 는 **쓰기를 막지
    않는다** — 막으면 기록할 것이 없다. 가리는 것은 **읽기**(판정 입력)뿐이다.
  - **판정 쪽 기록 = 요구할 때 계산한다.** 면허 판정은 (저장된 요건 · 프로필 · 정책)의 **순수
    함수**라 **다시 계산할 수 있다** — 그래서 snapshot 표가 필요 없다. V31 `ml_shadow_prediction` 이
    표를 가진 이유는 그 반대다(예측은 *"그때 그 답"* 이라 재현 불가). **읽기 전용 Kotlin 진단**이
    저장소와 프로필을 읽고 **커널을 한 번 불러** verdict 분포를 낸다. 운영 DB 쓰기 0.
  - **규칙을 SQL 로 내려 적지 않는다.** 같은 판정을 질의로 재현하면 정규화와 어긋나 행이 조용히
    빠진다 — 커널을 부르는 쪽만 둔다(진단이 커널의 **둘째 소비자**가 아니라 같은 함수를 부른다).
  - **첫 run 이 곧 대응률 측정이다**(팀장 항목 1): 래퍼 마침 줄이
    `collected / unparsable / skipped(indstrytyLmtYn 미수집)` 계수를 낸다.
- **D-11 (갱신 — 팀장이 앞 추천을 물리쳤다) 두 경로 모두 기록만이다.** 앞 라운드의 「제안 목록은
  `Enforcing`」을 **철회한다**: 그러면 요건 표가 차는 순간 **사용자 화면에서 공고가 걸러지고**,
  계약은 경로를 가르지 않은 채 *"거르기를 켜는 것은 사람 대조 뒤의 별도 결정"* 이라고 적는다.
  `Enforcing` 은 **두 경로에 함께 걸리는 하나의 스위치**다.
  - **세 단언을 깨지 않는다** — `Suggestion` 의 `init { require(license !is Ineligible) }` ·
    `SuggestionController.verdictLabel()` 의 `Ineligible -> error(...)` · OpenAPI 의
    `licenseVerdict` 두 값 선언. D-6 의 shadow 가 `RecordOnly` 에서 `Ineligible` 을 **애초에 만들지
    않으므로**(입력이 `DataAbsent` 다) 세 단언은 **참인 채로 남는다**. 그래서 `screenCandidate` 에
    모드 인자를 **두지 않는다** — 끊는 자리는 store 읽기 하나다(우회 표면이 하나 줄어든다).
  - **수용 기준(등식 test)**: 「요건 표가 **빈** DB 와 **찬** DB 에서 `RecordOnly` 의 사용자 가시
    출력이 같다」 — 제안 목록 · 평가 응답(봉투 칸 전부) · **알림 요청**. `Enforcing` 으로 바꿔치운
    변이에서 그 test 가 **붉어야** 한다(바꿔치우기 변이 · `git diff --numstat` 로 적용 확인).
  - **알림이 등식에 들어가는 이유**: 그것이 「자격 없는 공고를 운영자에게 통지하지 않는다」를 재는
    자리다. 앞 라운드에 **딸린 방어**로 따로 세웠던 것이 이 꼴에서는 **등식의 한 칸**이 된다 —
    방어를 하나 줄이고 단언을 하나 늘렸다.
  - **ML 예산 대가가 사라진다**: `RecordOnly` 에서 후보는 오늘과 **같은 경로**를 지나므로 더 쓰는
    분석이 0 이다(앞 추천의 제한 하나가 없어졌다).
- **D-10 재사용이 기본이다 — 새 라이브러리 0.** HTTP·재시도·rate limit(`fetchSingleKonepsNotice` +
  Resilience4j) · 복수 행 보존(`rowIdentifierRawKeys`, 3B-2 F-1) · 「제한 없음」 ↔ 「수집 실패」
  (3B envelope 기계) · 세 갈래 저장·왕복(V13) · 일 상한·누적(개찰 갈래) · 래퍼 술어(`prod-env.sh`) ·
  요건 그릇(1C) 전부 **이미 있는 것을 부른다**.

## 알려진 제한 (산출물에 수로 적는다)

1. **대응률은 실 응답 표본 0 위에서 잰 수다**(팀장 항목 1 — 첫 줄에 둔다). 표본은 legacy 저장소의
   `lcnsLmtNm` **축어 42 꼴** + 집계(591 건 · 702 그룹)이고, 운영 DB·저장소의 **실 응답은 0 행**이다.
   **실 응답에 대한 측정은 머지·반입 뒤 첫 실 run 의 몫**이고, 래퍼의 마침 줄이
   `collected / unparsable / skipped` 계수를 내어 **그 run 이 곧 측정**이 된다(D-12). runbook 에
   「첫 실 run 뒤 이 수를 읽고 `unparsable` 비율이 높으면 멈춘다」 걸음을 둔다. **슬래시 방향도 같은
   run 에서 판별된다** — 문서 방향(`숫자/명`)은 조용히 접히지 않고 `unparsable` 로 계수된다(D-4).
2. `indstrytyLmtYn` 의 `Y`/`N` 분포 **미측정**이다(D-3b 로 등재는 하지만 아직 수집한 적이 없다 —
   첫 실 run 이 첫 표본이다). 예산은 건너뛰기를 **0 으로 잡은 상계**이고, 실제로는 그만큼 줄어든다.
3. 주 환산 9,953.5 는 census 자신이 **외삽**이라고 적는 수다 — 연간 물량을 세우지 않는다.
4. 별칭표 공백(`OPEN-QUAL-07`) · 허용업종 결합 규칙 미결(`OPEN-QUAL-11`) 둘 다 열린 채다.
5. 「값이 있다 ≠ 값이 맞다」(17F §6) — 조달청이 보내는 값의 정확성은 이 slice 가 재지 않는다.
6. 첫 실 run 과 설치·활성화는 **머지·반입 뒤 runbook 단계**이고 `sudo` 는 운영자다.
7. 거르기를 켠 뒤의 두 방향 오판을 **사람이 대조**하는 일은 이 slice 밖이다 — `RecordOnly` 가
   그 대조의 입력을 만든다.
8. **`RecordOnly` 에서 사용자는 면허 판정의 어떤 변화도 보지 못한다** — 그것이 이 단계의 정의다
   (D-6·D-11). 요건이 차도 화면·응답·알림은 오늘과 **바이트 동일**하고, 채워진 사실은 요건 표와
   진단에만 있다. **거르기를 켜는 결정은 이 slice 밖이다.**
9. **판정 쪽 기록은 snapshot 이 아니라 요구 시 계산이다**(D-12). 그래서 「그때 그 프로필로 어떤
   판정이었나」는 프로필이 바뀐 뒤에 되짚을 수 없다 — 대조는 켜기 전 한 번의 걸음이고, snapshot 이
   필요해지면 그때 표를 만든다(지금 만들면 쓰지 않는 표다).
10. **P-17 은 승인됐다**(2026-12-04 · D-3b) — 승인 범위는 **세 칸의 필드 계약 등재까지**이고
    **거르기를 켜는 것과 첫 실 run 은 그 범위 밖**이다(둘 다 별도 결정으로 남는다).
11. **한 원문 행이 두 필드를 함께 싣는 꼴은 수집되지 않는다**(D-4a) — 그 공고는 `CollectionFailed`
    이고 빈도는 **미측정**이다(첫 실 run 이 `unrepresentable` 로 센다). 받는 쪽은
    `OPEN-17I-BOTH-FIELD-ROW`.
12. **후보와 판정 경로의 겹침이 미측정이다**(수정 라운드 1 · Codex r1 medium). 요건이 채워지는
    공고는 마감이 가까운 쪽부터이고, 판정이 읽는 집합은 전략 사전 필터를 지난 쪽이다. 두 집합의
    겹침 비율은 **첫 실 run 의 `candidates` 대 `fetched`** 가 처음 재는 수다 — 그 수가 작으면
    적재는 돌지만 판정은 여전히 `Uncertain` 으로 답한다. 받는 쪽 `OPEN-17I-CANDIDATE-NARROWING`.
13. **응답 불일치의 실패 문턱이 처방 값이고 그 판단은 run 단위다**(수정 라운드 2 · vr r2 R2-1 →
    **수정 라운드 3 재보정** · vr r3 R3-1 · cr r3 R3-2). 불일치 공고는 **그 후보만** 건너뛰고(저장 0 ·
    `mismatched` 계수) 순회는 **끝까지** 걷는다. run 이 끝날 때 `mismatched` 가 셋에 닿으면 종료 코드가
    `1`(FAILED)이라 경보가 운다. 라운드 2 의 「연속 셋」은 멈춤을 순회 **중간**에 들여 정상 후보까지
    함께 세웠고(앞 판은 그보다 더해서 불일치 하나에서 run 을 세웠다), 그러면 정정 중인 공고 하나가
    마감 창(≤30일) 동안 뒤 후보를 막는다(verifier 탐침: 3 run · 호출 A×3 · B 0). **`3` 은 실측에서
    나온 수가 아니다** — 「정정 중 공고가 셋 넘게 서는 일은 드물다」는 판단이고 첫 실 표본에서 흔하면
    올린다. 건너뛴 후보는 적히지 않았으므로 다음 run 의 후보로 남아 **매 run 호출 하나를 태운다**
    (그 수가 `mismatched` 다 — 줄지 않으면 그 공고를 runbook §19.2 로 본다).
14. **(해소 — 전건이 잡았다) shadow 는 아무것도 더 읽지 않는다.** 앞 판은 커널을 `DataAbsent` 로
    다시 부르려고 **계정 프로필을 후보당 한 번 더** 읽었고, 그래서 제안 GET 의 **읽기 문장 수
    등식**(`6 + 2n + h`)이 붉었다 — `operator_profile` 이 5 에서 **8**(= +n)로 늘었다(실측). 기대값을
    올리지 않고 **읽기를 없앴다**: `DataAbsent` 분기의 봉투는 `policy.version` 만의 함수라(커널 실측)
    보유 선언이 필요 없다. 그 사실에 기대는 대가는 **두 단언**이고 커널이 그 분기에서 보유 선언을
    보기 시작하면 **함께** 붉는다 — ① 커널 쪽: 요건 부재·수집 실패의 봉투가 보유 선언 셋에 대해
    같다(`LicenseEligibilityTest` 에 더한 case · 칸 전부 등식) ② 어댑터 쪽: 등식 arm 이 **선언이 있는
    계정**의 커널 값과 비교한다(`LicenseShadowTest`). **그래서 `RecordOnly` 는 사용자 가시 출력만이
    아니라 질의 수도 바꾸지 않는다** — 등식도, 그 test 이름도 그대로다.

15. **출하 배선이 기록 전용이라는 사실은 이제 거동으로 선다 — 남은 공백은 「알림 배달」 한 층이다**
    (수정 라운드 1 · vr r1 F-2). 찬 요건 표를 **출하 조립 + 실 PostgreSQL + 실 요청**으로 지나는
    여정 둘을 세웠다(포트마다 하나 — 제안 목록 `LicenseGatePort` · 단건 평가 `LicenseJudgementPort`).
    등식의 비공허 증인은 같은 DB·같은 정책의 **감싸지 않은** 어댑터이고 두 상태에서 각각
    `Ineligible`·`Eligible` 을 낸다. 남는 미측정은 **알림 배달 경로**다 — 알림함 기록 상태는 단건
    평가 응답의 칸으로 보지만(같은 요청) 배달은 이 slice 범위 밖(R-4 공백)이라 그 층에는 arm 이
    없다. 요건 표가 차도 그 경로가 보는 판정이 같다는 근거는 **같은 빈 하나**(`licenseJudgementPort`)
    이고 그 빈은 위 여정이 든다.
16. **기록 줄 상한 200 은 처방 값이고 그 누계는 process 생애의 것이다**(수정 라운드 1 · cr r1 medium ·
    수정 라운드 2 · vr r2 L-r2-2 · cr r2 N-7). 갈림의 **꼴**을 읽기에 충분한 표본이라는 판단이고
    실측에서 나온 수가 아니다 — 첫 실 표본에서 갈림이 그보다 다양하면 올린다. 상시 app 은 재기동
    전까지 같은 bean 을 쓰므로 **기동 뒤 갈림 200 건이 지나면 표본 줄이 끊긴다**. 그 뒤로는 누계 줄이
    **상한의 배수에서만** 나가므로(첫 누계 줄은 400 번째 갈림이고 그 사이 199 건은 줄이 없다) 「갈림이
    멈췄다」와는 혼동되지 않지만 **그 구간은 침묵이다**. 끊겨도 잃는 것이 없는 이유는 이 줄이 보존이
    아니라 표시이기 때문이다(판정은 순수 함수라 언제든 다시 계산된다). run 단위·시간 단위 상한은 세는
    자리에 시계를 들이는 일이라 이 slice 밖이다.
17. **러너 종료 코드 `3` 은 JVM 의 `ExitOnOutOfMemoryError` 와 겹친다**(cr r1 열린 물음 C — **물려받은
    구멍**이고 이 slice 가 만든 것이 아니다). 래퍼는 러너 3 을 `ALREADY_RUNNING` 으로 읽어 5 로 내는데,
    `-XX:+ExitOnOutOfMemoryError` 로 죽는 JVM 도 3 을 낸다. 이 래퍼는 JVM 옵션을 **스스로 주지 않고**
    금지 옵션(HttpClient 내부 로그) 부재를 전제로 재지만, `prod.env` 의 **내용**은 네 래퍼 어느 쪽도
    보지 않는다. 고치는 자리는 공유 enum·래퍼 번역·가드 셋이라 이 slice 밖이다 — 여기 적어 다시
    발견되지 않게 둔다.
18. **한 개념에 필드 계약이 둘 등재되면 요건 수집 run 이 예외로 끝난다**(수정 라운드 2 · vr r2 L-r2-3).
    변환의 `cell()` 이 `contractsFor(concept).single()` 이라 그 순간 **소리 내어 깨진다** — fail-closed
    방향이고(값을 지어내는 것보다 싸다 · cr r1 L-8 에서 그렇게 고쳤다) 오늘은 test 가 초록이다. 같은
    자리를 **조용히** 지나는 읽기가 procurement 조립에 있다(`valueIn` 의 `firstOrNull`) — 둘의 어긋남은
    `OPEN-17I-CONCEPT-CONTRACT-MULTIPLICITY` 가 받는다(본류를 좁히면 전 정책 판을 다시 재야 한다).
19. **멈춤 표의 이름이 개찰 갈래의 것이다**(수정 라운드 2 · cr r2 N-6). 요건 수집의 멈춤 판단은
    `TruncationCause?.openingDirective()` 를 그대로 쓰고(사본을 만들지 않는 사유는 그 함수의 KDoc),
    이름을 바꾸는 일은 in_scope 밖 소비자 둘을 함께 고치는 일이다. **거동은 없고** 대가는 문서·리뷰의
    오독이다 — 장부 자리는 `OPEN-17I-HALT-TABLE-NAMING` 이다.

20. **후보 전부가 불일치인 계통 장애는 예산을 다 태우고 FAILED 로 끝난다**(수정 라운드 3 — run 단위
    술어의 대가). 멈춤이 순회 중간에 들지 않으므로, 조달청이 **모든 응답에 다른 공고를 돌려주는** 판에서
    run 은 후보를 끝까지 걷고 그만큼 호출을 쓴다(상한 안에서다 — 쿼터·거절·절단은 여전히 run 을
    **즉시** 세운다). 종료 코드 `1` 과 `mismatched` 계수가 그 run 을 가리키므로 **발견은 한 run 늦지
    않는다**. 바꾸려면 「연속」이 아닌 **비율 술어**(후보 대비 불일치)를 들여야 하고 그 수는 첫 실
    표본 없이 정할 수 없다 — 그래서 이 라운드는 들이지 않았다.
21. **`_prod_config_surface_ok` 를 직접 부르는 래퍼의 `cfg` 할당은 아직 추적에 보이고, 그 JSON 은 자격
    값을 담는다**(수정 라운드 3 · Codex r2 [2] 의 남은 표면 · 문면은 수정 라운드 4 에서 **사실로
    고쳤다** — vr r4 R4-1). 가림은 `_prod_release_context` 가 쓰는 `_prod_resolved_project` 구간에
    세웠다. 그 함수를 지나지 않고 해석을 직접 변수에 담는 스크립트에서 `bash -x` 를 켜면 해석된 compose 가
    추적에 실리고, **그 JSON 에는 운영 env 파일이 준 값이 치환된 채 들어 있다** — verifier 가 자리값
    env 로 실측했다(DB 비밀값 자리값 **2 회** · 운영자 자격 자리값 **1 회**). 라운드 3 의 이 줄은 그
    JSON 이 자격 값을 「담지 않는다」고 **거꾸로** 적었다(같은 PR 의 `prod-env.sh` 주석과 가드 주석은
    처음부터 사실 쪽이었다). 막는 것은 하나뿐이다 — **운영 절차에 `bash -x` 가 없다**(가드가 그 사실을
    단언한다). 이 표면은 **17I 가 만든 것이 아니다**(그 앞부터 있었다). 같은 가림을 남은 자리들에 세우는
    일은 값마다 쓰는 자리가 달라 한 함수로 통합되지 않고 호출부 전수를 손대는 일이라 이 slice 밖이다 —
    `OPEN-17I-CONFIG-JSON-CREDENTIALS-IN-XTRACE` 로 등재했다(세는 자리는 등재 행의 명령이다).
22. **V13 에 적히는 면허명이 응답 칸 그대로다**(수정 라운드 3 · Codex r2 [10]). 숫자 접미(`/2/1253`)를
    깎는 자리는 **비교 커널 하나**이고 어댑터는 원문을 적는다. 그래서 저장 값이 앞 판과 **다르고**
    (앞 판은 어댑터가 한 번 깎았다) 이미 적힌 행이 있다면 두 꼴이 섞인다 — 적재가 돈 적이 없으므로
    오늘은 섞이지 않는다(§14.5 ④ 가 그 전제를 재는 자리다). 두 자리에서 깎으면 `토목공사업/2/1253` 이
    `토목공사업/2` 로 남아 보유 비교가 **거짓 자격**을 낸다(음성 대조로 실측).
    **그 꼴은 wire 를 지나 화면에 닿는다**(vr r4 R4-2). 저장 값 → 사용자 응답의 `licenseRequiredLicenses`
    (OpenAPI: 「공고가 요구한 면허명」) → 근거 화면의 **「공고가 요구한 면허」** 행(`license-required`,
    쉼표로 이어 붙인다). 그래서 거르기를 켜는 날 사용자는 **코드 접미를 단 원문**(`토목공사업/2/1253`)을
    본다 — 오늘은 `RecordOnly` 라 그 칸이 `DataAbsent` 로 비어 **영향이 0** 이고(verifier 실측), 표시용
    정규화는 **켜는 결정과 함께** 정한다. 비교 커널의 접미 제거를 표시에 재사용하면 안 된다 — 그것이
    위 「두 자리에서 깎기」다.

23. **수집 래퍼가 「유지보수 표식」에 선다 — 이 release 의 새 거동이다**(수정 라운드 4 · Codex r3 [5]
    의 처분). `<run-state>/requirement-collection.halt` 가 **있으면** 요건 수집 래퍼는 전제 실패(`3`)로
    서고 조달청 호출·DB 접촉이 0 이다. 만드는 것은 처분 스크립트(`tools/prod-requirement-disposal.sh`)와
    운영자뿐이고 **걷는 것은 운영자의 `rm` 한 줄**이다 — 적재 뒤 되돌림(runbook §19.7 ⓑ)의 **마지막
    걸음**이다. 걷지 않으면 타이머 run 과 손 실행이 **매번** `3` 으로 끝난다(문면이 표식의 절대 경로와
    §19.7 ⓑ 를 가리킨다 · 잃는 것은 그 사이의 수집뿐 · 원장·DB·호출은 그대로다). 증상과 걷는 법은
    runbook §19.7 ⓑ 에 있다. **형제 갈래 넷은 이 표식을 보지 않는다**(요건 갈래 전용이다).
24. **기동일↔적재 기간 대조는 요건 갈래에만 선다**(수정 라운드 4 · Codex r3 [1] ⓐ). 요건 배선은 마운트된
    run-state 잎의 기간(`accounting-period`, 달 꼴)이 기동일을 담지 않으면 **기동을 거부**한다 — 그래서
    「지난 달 잎에 이번 달 몫이 새로 선다」가 불가능하다. 형제 갈래 셋(공고 수집은 달 잎 · 개찰·낙찰은
    주 잎)에는 그 대조가 **없다**: 잎을 손으로 지난 기간으로 주면 그 기간의 원장이 새로 seed 되고
    아무도 울지 않는다. 그 셋을 함께 고치는 일은 래퍼 셋과 배선 셋을 손대는 일이라 이 라운드 밖이다.
    **대신 자정 경계는 넷 다 닫혔다** — 원장의 날 고정(⓵)과 전송 직전의 날 재확인(⓶)이 수집 갈래 넷이
    모두 지나는 **공유 자리**(원장 · HTTP 관문 하나)에 있다. 남는 위험은 「기간이 어긋난 잎」 하나다.

## 팀장 확정 (2026-12-04 — 설계 검토 결과)

| # | 물음 | 확정 |
|---|---|---|
| 1 | 측정에서 멈추는가 | **간다.** 사실을 알려진 제한 **첫 줄**에 · 래퍼 마침 줄 계수 · runbook 의 「첫 run 뒤 읽고 멈춘다」 걸음 · 슬래시 방향도 같은 run 에서 판별 |
| 2 | D-5 정규화 수정을 17I 안에서 | **한다**(RED 선행 · 키 집합 등식) |
| 3 | `LicenseVerdict$` 마커 | **굽히지 않는다** |
| 4 | 타이머 시각 | **08:10**(17J 백업 06:40+20분 · relay 07:40 뒤 · 낮 수집 13:10 앞). 다른 값이 나으면 근거와 함께 제안 |
| 5 | 상비 568 백필 | **이틀** |
| 6 | 「거르지 않는다」의 범위 | **레인 추천을 물리쳤다 — 두 경로 모두 기록만**(shadow). D-6·D-11 이 그 꼴이고 수용 기준은 빈 DB ↔ 찬 DB 등식 + `Enforcing` 변이 RED |
| 7 | 필드 계약 등재가 계약 게이트 대상인가 | **아니다**(`contracts/**` 참조 0, 두 번 실측) — **갈래 ⓐ 확정**(2026-12-04): 세 행을 등재하고 `P-17` 을 올렸다 — **운영자 승인 2026-12-04**(D-3b) |

### 레인이 물음 6·7 에 답하며 실측한 것 (계약 갱신)

- **요건 표를 읽는 어댑터는 둘이다** — `StoredRequirementLicenseGate`(verdict)와
  `StoredRequirementLicenseJudgement`(봉투, 7C ②). 봉투 칸 넷이 `qualificationFieldsOf` 를 거쳐
  **사용자 가시 응답에 나간다**. verdict 만 가리면 등식이 봉투에서 깨지므로 **store 읽기 하나**를
  감싼다(D-6).
- **기록 자리는 새 마이그레이션 없이 선다**(D-12) — 면허 판정은 재계산 가능한 순수 함수라 V31
  `ml_shadow_prediction` 과 달리 snapshot 표가 필요 없다. V32·V33 을 쓰지 않는다.
- **`indstrytyLmtYn` 은 수집된 적이 없다** — 조회 가치 술어가 `Boolean` 을 받고 있어 「모름」을
  표현할 자리가 없다. 선언으로 고친다(D-3).
- **in_scope 가 바뀌었다**(두 번). 걸음 1: `procurement/.../DetailFetch.kt` ·
  `adapters/.../requirement/`(신설 패키지) · `workflow/` · `app/` 를 넣었다. **갈래 ⓐ 확정 뒤**:
  `FieldConcept.kt` · `KonepsOpeningAxisFieldContracts.kt` · **`CollectionPolicy.kt`**(공고 목록 축
  행이 사는 자리 — 팀장이 든 둘 밖이고, `indstrytyLmtYn` 의 `presentIn` 이 `NOTICE_LIST` 라
  개찰 축 파일에 둘 수 없다) · **`reports/evidence/m3/3a/policy-values.md`**(P-17 등재 장부 —
  P-14·P-15·P-16 이 모두 뒤 slice 에서 이 §6b·§1.x 를 고친 선례) 를 넣었다. `adapters/.../extraction/`
  는 **뺐다**(D-4 가 `requirement` 로 갔고 한 줄도 만지지 않는다).

### 구현 라운드가 더한 것 (계약 갱신 · 세 번째 · 네 번째)

**새 파일을 in_scope 와 대조했다**(`git diff --name-status <base>..HEAD` 기계 산출). 넷은 디렉터리
접두가 이미 덮었고(`adapters/.../requirement/` 셋 · `workflow/.../collection/` · `app/.../collection/`·
`app/.../wiring/`·`app/.../evaluation/`), **접두 밖은 하나였다** —

- **`adapters/src/test/kotlin/bidvector/adapters/architecture/ScopedAllowedRoots.kt`** 를 넣는다.
  신설 패키지 `adapters.requirement` 가 층 게이트의 **허용 뿌리 목록**에 들어와야 하고, 그 목록이
  사는 자리가 `requirement/` 접두 밖이다. 고친 것은 그 목록 한 줄이다(게이트의 술어는 그대로).

**`tools/prod-env.sh` 는 계약이 건 조건대로 썼다** — 공유 술어 둘(`_prod_stack_locks`·
`_prod_oneoff_name_free`)은 **쓰기만** 하고, 새로 뽑은 것은 수집 래퍼 다섯 플래그의 파싱
(`_prod_collection_args`)이다. 뽑은 사유가 중복 래칫이다: 새 래퍼의 `case` 가지가 형제 래퍼와
**8 줄 축어**로 겹쳐 셸 짝이 5 → 6 이 됐고(실측), 한도를 올리는 대신 라이브러리로 올렸다. 다른
래퍼의 호출부는 **옮기지 않는다**(그 파일 머리말의 M16/16B 규율 — 옮기는 것은 그 래퍼의 가드
단언을 다시 재는 slice 의 몫이다). 거동 무변경의 증거는 **가드 전건**이다(기존 단언 전부 통과 ·
통과 · 어긋남 0 — 계수는 `commands.md` 의 수정 라운드 절이 정본이다).

**네 번째 — `adapters/src/main/kotlin/bidvector/adapters/retention/FieldConceptPiiAxis.kt`.** 전건
acceptance 가 그 자리를 **붉혀서** 알았다(`FieldConceptPiiAxisTest` — *"분류 둘은 FieldConcept 전수의
분할이다 — 새 개념은 분류 없이 빌드를 지나지 못한다"*). 등재한 개념 셋이 **업체 식별을 나르는가**를
사람이 보게 만드는 게이트이고, 셋은 **요구되는 자격의 이름**이라 비PII 쪽이다(면허·업종 분류의 명칭과
`Y`/`N` 술어). 앞 둘은 상류 자유 문자열이라 그 파일의 **알려진 제한 ①** 목록(자유텍스트 개념)에
함께 들어가 넷에서 **여섯**이 됐다 — 받는 쪽은 그 파일이 이미 건 `OPEN-6B3-FREE-TEXT-PII-AXIS`
(운영 첫 실행 전 재확인)이고, 이 slice 의 runbook §19.2 가 그 자리의 첫 걸음이다.
이것이 **등재가 혼자 설 수 없다**는 증거다: 계약 세 행은 PII 축 분할·마스킹 allow-list 반전과
한 묶음으로만 통과한다.

**runbook 절 번호가 §14 가 아니라 §19 다** — 계약을 쓸 때 §14(공고 수집)가 비어 있다고 보았으나
§14~§18 이 이미 서 있다. 래퍼·러너 KDoc·가드 문면의 참조도 §19.x 로 적는다.

### 수정 라운드 1 이 더한 것 (계약 갱신 · 다섯 번째 · 2026-12-05)

**새 파일을 in_scope 와 대조했다** — 라운드가 만든 test 넷(`app/.../collection/` 하나 ·
`adapters/.../requirement/` 둘 · `app/.../http/RequirementShadowFixtures.kt`)은 **디렉터리 접두가 이미
덮는다**(`app/src/test/kotlin/bidvector/app/` · `adapters/src/test/kotlin/bidvector/adapters/requirement/`).
새 in_scope 항목은 **0** 이다. 넷째는 @Test 를 담지 않으므로 `gate-tests.properties` 등재 대상도
아니다(등재 모집단은 test 애너테이션을 가진 class 다 — `GateRegistrationGateTask`).

리뷰 셋(Codex r1 `request_changes` · code-review r1 `approve` · verifier r1 `not-ready`)의 처분이
결정을 **여덟 자리** 보정했다. 전제는 각각 실측했고(그 수·그 줄), 문면만 고친 것과 거동을 고친 것을
가른다.

| 결정 | 보정 | 전제 실측 |
|---|---|---|
| **D-2a**(신설) | 마감 창의 기준 시각을 **run 당 한 번** 잡아 후보 포트가 받는다 | 앞 판은 쪽마다 `clock.now()` 를 불렀다 — 창 하한이 걷는 사이 전진해 뒷쪽이 앞으로 밀리고 **그 run 에서 아예 보이지 않는 후보**가 생기는데 run 은 종료 0 을 냈다(cr M-3) |
| **D-4b**(신설) | 원천이 「답했다」의 조건에 **항목 회계**가 들어간다 — 탈락·중복은 `Answered(CollectionFailed)`(영구 · `unrepresentable` 로 센다), 원천 총수와 받은 수의 어긋남은 `SourceUnavailable`(재시도 가능) | 앞 판의 완결 술어는 쿼터·backoff·절단 셋뿐이고 `dropped`·`duplicate`·`sourceTotal` 을 보지 않았다. 탈락한 행이 있는 응답을 `Collected` 로 적으면 그 공고의 요구 집합이 **느슨해진 채 영구히** 남는다(그룹 안이 AND 라 가짜 `Eligible` 쪽) — 게다가 그 class 를 부르는 test 가 **0 개**였다(vr F-3 · Codex r1 high) |
| **D-8a**(신설) | 멈춤 판정은 형제 갈래의 **그 표를 그대로** 쓴다 — `TruncationCause?.openingDirective()`(같은 모듈·같은 패키지의 `internal`). 쿼터·차단·승인 상한은 멈추고 전송 실패는 그 공고만 접는다 | 앞 판은 전부 `SourceUnavailable` 로 접고 **계속 걸었다** — 쿼터가 바닥난 날 남은 후보마다 거절될 호출을 한 번씩 더 냈다(Codex r1 high). 사본 셋째를 만들지 않는다: 그 함수의 다른 두 소비 자리는 in_scope 밖이라 **이름도 바꾸지 않았다**(개찰 쪽 이름이 남는 것이 그 대가다) |
| **D-8b**(신설) | 응답이 **요청한 공고·차수**의 것인지 대조한다 — 어긋나면 적지 않고 멈춘다(`ResponseMismatched`) | 앞 판은 응답 행의 공고 식별자를 **보지 않고** 요청한 키로 적었다 — 정정 전 요건이 정정 후 공고에 붙고 그 공고는 이어 돌기에서 빠진다(Codex r1 high). 멈추는 근거는 차단과 같다(오퍼레이션이 요청 키를 무시하면 다음 후보도 같은 답) |
| **D-5a**(D-5 보정) | 코드 접미 제거는 **커널 하나**다 — 커널이 `Char.isDigit()` 로 맞추고 public 으로 올라가며 어댑터 사본은 지운다 | 두 구현의 술어가 달랐다(`in '0'..'9'` ↔ `isDigit()`) — 전각 숫자 접미에서 저장한 이름과 비교 키가 갈린다. legacy 의 `\d` 가 Unicode 라 **어댑터 쪽이 충실한 규칙**이었고, 그래서 커널을 어댑터에 맞춘다(cr M-1) |
| **D-12a**(D-12 보정) | shadow 로그에 **상한**이 있다 — 갈림 줄은 상한까지 내고, 그 뒤에는 상한마다 **누계 한 줄**만 낸다 | 요건 표가 차면 갈림은 예외가 아니라 **상태**다(기준선이 늘 `DataAbsent` 갈래) — 상한이 없으면 (계정 × 공고) 쌍마다 INFO 한 줄이 사용자 요청 경로에서 나가고, D-12 가 표를 두지 않기로 했으므로 **양이 그 유일한 기록을 지운다**(cr M-4) |
| **D-13**(신설) | 되돌림에 **선행 걸음**이 있다 — 적재가 돈 뒤 **17I 앞 이미지**로 가려면 요건 행을 먼저 처분한다(runbook §19.7 ⓑ · rollback 층 0a) | 「적힌 요건은 지우지 않아도 된다」의 근거가 **이 slice 가 들여온 `RecordOnly` 배선**이다 — 마이그레이션 차이 0 이라 이미지 되돌림은 막히지 않고, 앞 배선은 요건 저장소를 그대로 읽는다(Codex r1 high) |
| **D-2 예산 근거 보정** | 후보는 마감 창 **전부**다 — 「568 을 이틀에」가 아니라 **마감 우선의 부분 적재**이고, 모집단과 겹침은 **미측정**이다 | 질의 조건은 마감 구간 하나뿐이다(낱말·기관·금액 축 비어 있음 — test 가 단언). 수정 라운드 3(Codex r2 medium)에서 다시 고쳤다: 17B census 의 수들(열린 ≈5,346 · 전략 통과 568 · 일 신규 ≈1,422)은 **조건이 다른 질의**의 참고치이므로 「약 18 일」 같은 나눗셈을 그 수로 적지 않는다. 이 갈래의 조건으로 세는 읽기 전용 질의를 runbook §19 머리말에 두었고 겹침 실측은 `OPEN-17I-CANDIDATE-NARROWING` 이 받는다 |

**거부 하나**(근거 있는 거부). `chmod 600 "$RUN_LOG"`(cr r1 low — mktemp 가 이미 600) 는 **남긴다**:
형제 수집 래퍼 셋이 같은 꼴이고, 그 한 줄이 「권한을 좁히지 못했다」를 명시적 전제 실패(3)로 올린다.
한 래퍼만 걷으면 넷의 꼴이 갈리고, 다음 사람이 「왜 여기만 없나」를 묻게 된다.

**F-2 의 거동 몫 — 「구조가 초록인데 거동이 붉는」 자리를 실측했다.** vr r1 F-2 는 둘을 함께
가리켰다: ⓐ 심사 포트의 감싸기를 걷어도 전건이 초록 ⓑ `Enforcing` 을 패키지 밖으로 옮겨도 게이트가
초록. 앞 판은 그 자리를 **구조 단언**(빈마다 `RecordOnly` 를 읽는 메서드 집합)으로 닫고 거동은 알려진
제한으로 내렸다 — high 를 한계로 내리는 것은 축소다. 그래서 거동으로 다시 닫았고, 변이 셋을 **같은
라운드에서 두 열로** 쟀다(아래 수는 `commands.md` 의 변이 절이 정본이다).

| 변이 | 구조 단언 | 거동 여정 |
|---|---|---|
| 게이트 빈의 감싸기를 걷는다 | 붉음(집합이 줄어든다) | **붉음** — 미보유 면허 arm 에서 공고가 목록에서 **사라진다**(`but was:<[]>`) |
| 판정 빈의 감싸기를 걷는다 | 붉음(같은 사유) | **붉음** — 자격 축 칸 **일곱**이 달라진다 |
| 값을 배선 패키지 **밖** `object` 에서 받아 오되 리터럴은 빈 둘에 남긴다 | **초록**(2/2 통과) | **붉음**(여정 둘 다) |

셋째가 요점이다 — 리터럴을 남긴 채 값만 밖에서 가져오면 **구조 단언은 아무것도 보지 못한다**(그것이
vr 이 가리킨 사각이고 이 라운드에 실측했다). 거동 여정은 값의 **출처를 보지 않고 결과를 보므로** 그
우회가 닫힌다. 구조 단언은 지우지 않는다: 그것은 「배선을 통째로 지웠다」와 「한쪽만 감쌌다」를 전건의
빠른 자리에서 잡고, 여정은 컨테이너를 띄우는 자리에 있다.

**열린 물음 둘을 실측으로 닫았다.** ⓐ(폭발 반경) 사전 확인(§19.2)의 통과 기준에 「한 항목이 두 요건
칸을 함께 싣지 않는다」를 **문면으로 못 박았다** — 그 꼴이 응답의 보통 꼴이면 이 갈래는 아무것도
채우지 못한 채 끝나므로 1 호출 표본이 그 앞에 선 유일한 층이다. ⓑ(`indstrytyLmtYn` 등재가 공고 목록
회계를 바꾸는가) **보관된 목록 응답 27 개 가운데 그 키를 담은 것이 0** 이고 양성 대조(`bidNtceNo`)는
8 이다 — 그래서 `unknownFieldCount` 를 단언하는 test·fixture 를 바꿀 자리가 없다(그 축이 움직이는 것은
등재 뒤 **첫 실 목록 run** 부터이고, 그것이 등재의 의도다).

**레인이 라운드 중에 실측한 것 — matcher 의 등식이 공허했다.** kotest 6.2.4 에서 data class 두 값을
matcher 로 비교하면 **중첩된 sealed 필드의 타입 차이를 보지 못한다**(`Answered(Collected(rows=[]))` 와
`Answered(CollectionFailed)` 가 「같다」로 통과 · 같은 run 의 통제군 `"A" shouldBe "B"` 는 붉었고 같은
쌍의 top-level 비교도 붉었다). 이 slice 의 핵심 주장이 「두 팔의 값이 같다」라서 그 비교가 공허하면
주장 자체가 없다 — 그래서 등식·비등식을 `==` 로 지나게 하고 matcher 에는 `Boolean` 만 준다(공용
helper 둘). **이 사실은 이 slice 밖에도 닿는다**(같은 꼴의 단언이 다른 갈래에도 있다) — 보고에 적는다.

**전건이 라운드의 코드를 네 번 붉혔고 네 번 다 구조로 고쳤다**(한도 상향 0 · `@Suppress` 0 ·
허용 집합 확장 0). ① `ReturnCount` 넷 → 결말을 `when` 표로 ② `LoopWithTooManyJumpStatements` 둘 →
쪽 순회의 조건을 술어 하나로 올리고 후보 순회를 떼어냈다(`pages` 의 뜻은 그대로) ③ 바깥 참조
게이트 → `java.util.concurrent.atomic` 을 app 의 허용에 **넣지 않고** 자물쇠 하나로 센다(형제 선례)
④ 중복 래칫 둘(adapters 152→154 · workflow 37→38) → 짝의 **양쪽**을 옮겼다(공용 기대값 팩토리 ·
멈춤 표). 그 밖에 **가드의 기대 표 하나가 문서와 갈려** 붉었다 — runbook 의 시작 상한 60m 에 맞춰
가드를 고쳤다(문서가 정본이고 기대 표가 낡았다).

거동이 아니라 **구조**를 고친 셋도 같은 라운드에 든다 — ⓐ 래퍼 argv ↔ 러너 **필수 키 집합 등식**
(리플렉션 산출) + 그 인자열을 실제 `Binder` 에 먹이는 단언(Codex r1 blocker · vr F-1: 앞 판의 argv
항목열 가드는 **빠진 키를 정답으로 고정**했고 배선 test 는 그 값을 손으로 주입해 둘 다 초록이었다)
ⓑ 실행 상태 등록부 ↔ 래퍼 갈래 이름 **집합 등식**(H6) ⓒ 배선 둘을 **각각** 단언(H8 — 앞 판은 「어느
하나라도 `RecordOnly` 를 부른다」로 한쪽을 지워도 초록이었다).

### 수정 라운드 2 가 더한 것 (계약 갱신 · 여섯 번째 · 2026-12-05)

**새 파일을 in_scope 와 대조했다 — 라운드 2 가 만든 파일은 0 이다**(`git diff --name-status` 가 전부
`M` 이고 base 대비 계수도 그대로다: `A` 26 · `M` 28). 새 in_scope 항목 없고 복원 목록(46 인자)도
그대로다. 새 test **class** 도 0 이므로 `gate-tests.properties` 등재 대상도 없다 — 더한 것은 기존
class 안의 `@Test` 넷과 `private` helper 둘이다.

리뷰 둘(code-review r2 `approve` medium 3 · low 5 · verifier r2 `ready-for-review` medium 2 · low 3)을
한 묶음으로 닫았고, **결정 하나를 보정했다**.

| 결정 | 보정 | 전제 실측 |
|---|---|---|
| **D-8b 보정**(불일치의 처분) | 응답↔요청 불일치는 **그 후보만** 건너뛴다(저장 0 · `mismatched` 계수) — 갈래를 세우는 것은 쿼터·거절·절단 같은 **출처 수준** 신호뿐이다. **연속 셋**부터 멈추고 그때 종료 코드가 `1`(FAILED)이라 경보가 운다 | 앞 판은 하나에서 run 을 세웠다 — verifier 탐침이 「A 불일치 · B 정상」으로 3 run 을 돌려 **B 가 영원히 0** 임을 실측했다(호출은 A 에 3 번). 마감 창(≤30일) 동안 정정 중인 공고 하나가 뒤 후보 전부를 막는다. 문턱 `3` 은 **처방**이고 알려진 제한 13 에 그렇게 적었다 |

**전제가 틀린 지적 하나를 실측으로 갈랐다**(cr r2 N-2). 지적은 변환 test 의 `shouldBe` 열넷이 kotest
공허에 걸린다고 봤지만 **그 파일은 공허하지 않다** — 양방향 변이가 둘 다 붉었다. 같은 꼴을 slice 전체로
전수해 **다른 파일에서 공허를 찾았고**(`Skip(AlreadyHeld)` 둘 — `shouldBe` 초록 · `==` 거짓) 거기를
`==` 로 고쳤다. 지적을 축소하지도, 문면 그대로 적용하지도 않았다: **공허의 조건**(기대 쪽 안쪽 값이
속성 없는 `data object`)을 재서 자리를 가렸다.

**acceptance 명령 보정.** CPD 쌍 `--rerun` 의 범위를 **변이를 돌린 모든 모듈**로 넓혔다(app·adapters 에
workflow·procurement·qualification 을 더했다). 변이가 소스의 mtime 만 올리면 `cpdCheckObserved` 가
UP-TO-DATE 로 남아 리포트가 낡고, presence 게이트가 그 낡음으로 붉는다 — **로컬 전용 상태**이고 CI 는
깨끗한 트리에서 돌아 이 자리가 없다. 라운드 2 의 첫 전건이 `:qualification:` 에서 그 빨강을 냈다.

### main(#237 · 17C) 병합 (계약 갱신 · 일곱 번째 · 2026-12-05)

머지 전 head 최신화로 **고정 SHA** `08b294bf7` 를 한 번 병합했다(`--no-ff`). 겹친 파일은 일곱이고
그 가운데 둘이 충돌했다 — **둘 다 「어느 쪽을 고르나」가 아니라 합집합**으로 풀었다.

| 자리 | 갈린 것 | 해소 |
|---|---|---|
| `AppHttpDependencyGateTest` 의 면제 계수 | 108(17I) 대 102(17C) | **어느 쪽 수도 옮기지 않고** 병합된 계약 파일의 세 목록을 기계로 다시 셌다(계수는 commands.md). 그 수가 「101 + 17C 하나 + 17I 일곱」으로 분해되는지도 같이 봤다 — 분해되지 않으면 항목이 접혔다는 뜻이다 |
| `capability-map.md` 의 OPEN 표 | 같은 자리에 양쪽이 각각 여섯 행 | **둘 다 남겼다.** 고유 id 집합을 네 판(base·ours·theirs·병합)에서 세어 사라진 id 0 과 언급 횟수 어긋남 0 을 확인했고, 내가 **고친 기존 행**(`OPEN-6F5-EXTRACTION-FILL`)이 한 번만 서는지 따로 봤다(그 행은 양쪽 블록을 그대로 이으면 두 번 설 수 있던 자리다) |

**자동 병합 다섯도 합집합 함정으로 검사했다 — 충돌 0 은 보존의 증거가 아니다**(키 합집합 · 항목
유실 · 줄 수 가산식 · 제목 유실 · 본문 접힘 · 고아 주석 · 남은 표지). **계수의 정본은 commands.md 의
「main(#237 · 17C) 병합 — 합집합 검사」 절**이고 여기 옮기지 않는다.

**복원 원천을 옮겼다** — `642c21414`(#236) → `08b294bf7`(#237). 셋째 단언을 다시 재서 복원 대상의
blob 이 두 원천에서 **일곱 군데 다르다**(= 17C 와 겹친 그 일곱)는 것을 확인했고, 나머지 21 은 같고
신설 26 은 어느 원천에도 없다. 복원 목록은 **넓어지지 않았다**(A 26 · M 28 · 54 파일 · 인자 46 ·
양방향 집합 등식 빈 출력) — 병합이 내 변경 집합을 늘리지 않았다는 뜻이다. 되돌림 실측 자리는 이
라운드의 마지막 산출물 커밋이다.

### 수정 라운드 3 이 더한 것 (계약 갱신 · 여덟 번째 · 2026-12-05)

**새 파일을 in_scope 와 대조했다 — 라운드 3 이 만든 파일은 셋이다**(`A` 26 → **29** · `M` 28 → **39**).
셋 다 `app/src/test/kotlin/bidvector/app/` 아래이고 **in_scope 안**이다: 출하 `mode=once` 를 지나는
E2E, 그 축의 요건 mock, 그리고 중복 짝을 양쪽에서 걷으려고 만든 공유 loopback 서버. 새 test **class**
하나(`RequirementCollectionE2ETest`)를 **만드는 커밋에서** `gate-tests.properties` 에 등재했다 —
등재하지 않으면 표적 실행이 그 게이트를 지나가 버린다.

**in_scope 를 한 자리 넓혔다 — `procurement/src/main/kotlin/bidvector/procurement/CollectionCallBudget.kt`**
(와 그 test). Codex [6](월 경계에서 일일 장부가 0 으로 재시작)의 결함이 **공유 자리**에 있고, 팀장이
「공유 자리에서 닫으라」고 지시했다. 수집 갈래 넷이 같은 원장을 쓰므로 고치면 함께 닫힌다 — 방향은
fail-closed(`Exhausted(DAILY)`)이고 새 어휘·새 종료 코드를 만들지 않았다.

**`tools/prod-env.sh` 의 조건이 바뀌었다 — 「거동 무변경」이 아니다.** 앞 라운드까지 이 공유 파일에
더한 것은 요건 갈래의 인자·잠금 자리였고 형제 래퍼의 거동을 바꾸지 않았다. 라운드 3 은 **두 가지를
바꾼다**: ① `_prod_config_surface_ok` 가 해석된 compose 의 app JVM 옵션 **값**까지 검사한다(Codex [1]
— 허용 형태가 아니면 이 함수를 지나는 래퍼 **전부**가 수집 전에 선다) ② `_prod_release_context` 가
compose 를 해석하는 구간을 `_prod_resolved_project` 로 뽑아 **그 구간의 xtrace 를 가린다**(Codex [2]).
형제 래퍼가 함께 얻는 변화이므로 가드가 **형제 자리에서도** 선다는 것을 단언으로 세웠다(공고수집
래퍼가 같은 cfg 로 `3` 을 낸다). 계수는 commands.md 가 든다.

**결정 넷을 보정했다.**

| 결정 | 보정 | 근거 |
|---|---|---|
| **D-8b 재보정**(불일치의 처분) | 술어가 **run 단위**다 — 불일치는 그 후보만 건너뛰고 순회는 **끝까지** 걷는다. run 이 끝날 때 `mismatched ≥ 3` 이면 종료 `1`(FAILED). 「연속」 개념과 그 초기화 규칙을 걷었다 | 라운드 2 의 「연속 셋」은 **정상 후보를 함께 세웠다**(멈춤이 순회 중간에 들었다). vr r3 R3-1·cr r3 R3-2 가 같은 자리를 지목했고, RED 가 「인접 불일치 뒤의 정상 후보가 수집된다」를 먼저 고정했다 |
| **D-12 보정**(모집단) | 후보 모집단의 수를 **다른 질의의 참고치**로 내리고 「약 N 일」 나눗셈을 걷었다. 겹침은 **미측정** | Codex [12] — 17B census 의 두 계수에는 이 갈래의 조건(마감 창·미적재)이 없다. 세는 자리는 runbook §19 머리말의 **읽기 전용 질의**다 |
| **거절의 처분**(이 갈래 전용) | 자격 차단 거절은 **이 갈래 안에서** 사전 분류해 멈춘다(`requirementBranchRejection`) — 공유 분류표(P-4 ②③)는 건드리지 않는다. 사유마다 **다른 멈춤 토큰** | Codex [4] 는 공유 표를 고치라고 했지만 그 표는 운영자 승인 정책값이고 소비자가 범위 밖에 셋 있다(실측). 팀장이 좁은 갈래를 줬고, 부채는 `OPEN-17I-NOT-RETRYABLE-SHARED-TABLE` |
| **저장 값**(원문 칸 그대로) | 숫자 접미를 깎는 자리를 **커널 하나**로 모았다 — 어댑터는 응답 칸을 그대로 적는다. V13 에 들어가는 면허명 문자열이 앞 판과 **다르다**(아래 제한 22) | Codex [10] — 두 자리에서 깎으면 `토목공사업/2/1253` 이 `토목공사업/2` 로 남아 보유 비교가 **거짓 자격**을 낸다(음성 대조로 실측) |

**신설 OPEN 둘.** `OPEN-17I-POLICY-CLOCK-MIRROR`(여정 증인이 정책 해소 시계를 손으로 비추는 자리) ·
`OPEN-17I-NOT-RETRYABLE-SHARED-TABLE`(공유 분류표를 좁히는 일 — 닫는 레시피를 함께 적었다).

**중복 래칫은 올리지 않았다.** 새 E2E·mock 이 늘린 다섯을 짝의 **양쪽**을 옮겨 걷었고 app 한도를
132 → **130** 으로 **낮췄다**. 옮긴 자리는 공유 하네스(loopback 서버·질의 파라미터·격리 DB·일회
기동)이므로 형제 갈래의 E2E 넷이 같은 자리를 함께 쓴다 — 계수와 재실측은 commands.md 다.

### 수정 라운드 4 가 더한 것 (계약 갱신 · 아홉 번째 · 2026-12-05)

**새 파일을 in_scope 와 대조했다 — 라운드 4 가 만든 파일은 둘이다**(`A` 29 → **60** · `M` 39 → **76**
— 그 사이 main 병합 둘이 들어왔다). 하나는 `app/.../wiring/` 아래라 접두가 덮고, **접두 밖은 하나다** —
`tools/prod-requirement-disposal.sh`. **in_scope 에 넣었고 acceptance 에 `bash -n` 한 줄을 더했다.**
새 test class(`RequirementAccountingPeriodTest`)는 **만드는 커밋에서** `gate-tests.properties` 에 등재했다.

**새 public 표면 — 전수**(값 획득 축). 라운드 4 가 저장소 밖에서 부를 수 있는 것을 셋 더했다.

| 새 표면 | 무엇을 받고 무엇을 돌려주나 | 잘못 부르면 | 무엇이 잠그나 |
|---|---|---|---|
| `tools/prod-requirement-disposal.sh`(신설 스크립트) | 인자: `--confirm-delete-requirements` **필수** + 공유 수집 인자. 종료 `0` 두 표 0 행 · `3` 전제 실패(**아무것도 지우지 않았다**) · `4` 미뤘다(잠금 경합) · `5` 지웠으나 0 이 아니거나 수를 못 읽었다(표식 유지) | 확인 인자 없이 = `3`(질의 0 회) · release 식별 실패 = `3`(질의 0 회) · 수의 꼴이 아니면 = `3`/`5` | 가드의 여덟 갈래(fake docker·psql — 질의 0 회를 포함) · `bash -n`(acceptance) · runbook §19.7 ⓑ 의 종료 코드 표(산문 래칫) |
| `--bidvector.requirement-collection.accounting-period`(수집 래퍼의 새 인자) | 마운트된 run-state 잎의 기간(달 꼴 `YYYY-MM`). **필수**다 — 없으면 기동이 선다 | 꼴이 아니면 속성 `require` 가 기동을 세운다 · 기동일이 그 달 밖이면 배선이 기동을 거부한다(제한 24) | `RequirementAccountingPeriodTest`(거부 · 같은 달 통과 통제군 · 몫 두 배 음성 대조) · `RequirementRunnerArgumentContractTest`(래퍼 argv ↔ 필수 키 **집합 등식**) · 가드의 argv 항목열 |
| `_prod_resolved_project` 의 반환(공유 조각에 칸 둘 추가) | 앞 라운드의 `_PROD_RESOLVED_PROJECT` 에 **`_PROD_RESOLVED_PGUSER`·`_PROD_RESOLVED_PGDB`** 를 더한다 — 같은 가림 구간(`local -` + `set +x`) 안에서 해석하고 JSON 은 함수 밖으로 나가지 않는다 | 비면 처분 스크립트가 `3` 으로 선다(질의 0 회) | 가드의 처분 갈래(식별 실패 fixture) · `_prod_release_context` 의 기존 단언 |

**게이트 술어를 셋 바꿨다 — 그래서 표적 재검증을 붙였다.** ① 가드의 문면 술어가 `grep` 종료 코드를
**세 갈래**(0 있다 · 1 없다 · 그 밖 **판정 불가**)로 갈라진다(앞 판은 `!` 하나라 읽기 실패가 「없다」로
초록이 됐다 — 자기 전제 넷을 같은 파일에서 단언한다). ② `_prod_jvm_options_ok` 가 **값의 꼴**까지
본다(이 조각을 source 하는 운영 스크립트 전부가 함께 얻는 거동 — 두 열 표로 실측). ③ 백틱 스캐너의
**모집단 열거**에 신설 스크립트를 넣었다(열거는 새 파일을 안 본다 — 파일 수 등식이 그 사실을 든다).

**acceptance 라운드가 만진 파일을 in_scope 와 또 대조했다**(전건이 중복 래칫·크기 게이트를 붉혀
짝의 양쪽을 옮긴 뒤다 — 수정 라운드가 만드는 새 파일은 반복되는 사각이다). 만든 파일은 **하나**
(`app/src/test/kotlin/bidvector/app/wiring/CollectionLedgerTestMoments.kt` — 원장의 시각·성공 줄
helper 두 벌의 공유 자리)이고 `app/src/test/kotlin/bidvector/app/` 접두가 덮는다. test **class** 가
아니므로 `gate-tests.properties` 등재 대상이 아니다(같은 패키지의 지원 파일 셋과 같은 꼴 —
`:app:gateRegistrationGate` 초록이 그 사실을 든다). 고친 기존 파일 넷은 전부 in_scope 안이고, 그 중
**둘은 형제 갈래의 것**이다 — 짝의 다른 쪽이기 때문이다(개찰 결과 어댑터 test · 수집 원장 표면
test). 공유 fixture 한 자리(`adapters/.../koneps/KonepsEnvelopeFixtures.kt`)에 helper 하나를 더했다.
**중복 한도는 내렸다**(app 130 유지 · adapters 152 → **151**) — 올린 자리는 없다.

**신설 OPEN 하나.** `OPEN-17I-CONFIG-JSON-CREDENTIALS-IN-XTRACE` — verifier 가 자리값 env 로 실측한
사실(해석된 compose JSON 은 자격 값을 **담는다**)을 받아 제한 21 의 문면을 고치고 남은 자리를 등재했다.
**싸게 닫히지 않는다**: 호출부마다 JSON 에서 꺼내는 값이 달라 한 가림 함수로 합쳐지지 않고(값을 돌려주는
자리가 곧 가림의 경계다), 전수는 운영 스크립트 전부의 호출부를 고치는 일이다 — 그 slice 에서 형제 가드
fixture 와 함께 닫는다.

### main(#241 · 17K) 병합 (계약 갱신 · 열 번째 · 2026-12-05)

머지 전 head 최신화로 **고정 SHA** `6eab77750` 를 병합했다(`--no-ff` · 부모 둘 · stash 를 쓰지
않았다 — 충돌 해소 중 stash 는 `MERGE_HEAD` 를 지운다). 겹친 파일은 아홉이고 넷이 충돌했다. 셋은
합집합이고 **한 자리만 17K 쪽을 받았다**.

| 자리 | 갈린 것 | 해소 |
|---|---|---|
| 가드의 `ExecStopPost` 술어 | 내 **한 줄 정규식**(접미 열거에 요건 unit 추가) 대 17K 의 **두 지도 분할**(형제는 성공·3·4 건너뜀 · 감시는 성공·**2**·3) | **17K 쪽을 받고** 요건 unit 을 형제 꼴의 접미 열거에 더했다. 내 꼴을 유지하면 감시의 `2` 가 형제 조건에 섞여 「**살아 있는** 남의 일회 컨테이너를 지우는 길」이 다시 열린다 — 요건 래퍼의 코드 지도가 형제와 같다는 것이 근거다(3=전제 실패 · 4=미룸) |
| 면제 계수 | 109(17I) 대 104(17K) | **어느 쪽 수도 옮기지 않고** 병합된 계약 파일의 세 목록을 기계로 다시 셌다(= 111). 「base 102 + 내 7 + 17K 2」로 분해되는지, 교차 중복이 0 인지 함께 봤다 — 분해되지 않으면 항목이 접혔다는 뜻이다. 그 수를 드는 test 를 표적 실행해 확인했다 |
| 가드의 쌍 집합 셋(OnFailure · OnCalendar · TimeoutStartSec)과 일회 이름 집합 | 양쪽이 각각 자기 unit 을 더했다 | **둘 다 남겼다**(일회 이름 집합은 열하나로) |
| 산문 래칫 `runbook-prod-path-lines.txt` | 양쪽이 각각 줄을 더했다 | **둘 다 남겼다** — 그 등식은 양쪽을 `LC_ALL=C sort` 로 핀하므로 **줄 순서가 저자 몫이 아니다** |

**자동 병합도 합집합 함정으로 검사했다 — 충돌 0 은 보존의 증거가 아니다.** 공유 파일 여섯 전부
`base + 내 증분 + 17K 증분`과 병합 줄 수가 **차이 0** 이다. 계수의 정본은 병합 커밋 메시지와
commands.md 이고 여기 옮기지 않는다.

**병합 직후 가드가 둘을 잡았다 — 같은 꼴이다: 「열거는 합집합으로 병합되는데 그 수는 한쪽이
이긴다」.** ① 백틱 스캐너 모집단이 13 인데 수 등식이 11 로 남았다 ② 내 요건 타이머가 runbook
블록에만 있고 17K 의 감시 등재본에 없어 집합 등식이 깨졌다.

**②가 계약을 한 자리 넓힌다 — `config/quality/run-watch-units.txt`**(17K 가 만든 등재본). 내 타이머
한 줄을 올렸고 in_scope 와 복원 목록에 들어온다. **거동 결과를 runbook §19.5 에 적었다**: 감시는
「등재됐는데 깔리지 않은」 갈래를 `UNKNOWN` 으로 세므로 **반입 뒤 운영자가 타이머를 켤 때까지 감시가
이 갈래를 하나 울린다**(백업 타이머가 그 사각의 선례다 · 활성화하면 다음 감시 run 에서 `OK`). 침묵
보다 울림이 맞는 쪽이라 등재를 유지하고 문면으로 알린다 — **반입 안내에 이 줄이 필요하다.**

**복원 원천을 옮겼고 셋째 단언을 규율의 기준으로 다시 쟀다**(vr r4 L-r4-1) — 착수 base 대 새 원천
**열**(`M` 아홉 + `A` 하나 = 17K 가 만든 등재본) · 앞 원천 대 새 원천 **아홉**. 두 열 다 기계 산출이고
수는 rollback.md 가 든다. 복원 목록은 **여덟 넓어졌다**(A 29 → 32 · M 39 → 44 · 76 파일 · 인자 68 ·
양방향 집합 등식 빈 출력 · 전개 76 = 기계 76).

### 수정 라운드 5 가 더한 것 (계약 갱신 · 열한 번째 · 2026-12-05)

**이 라운드가 마지막이다**(운영자 결정 2026-12-05 · 팀장 전달) — Codex r5 를 돌리지 않고 종결은
verifier ∥ code-reviewer 다. 재작업 **5/5** 이므로 다음 라운드는 「한 라운드 더」가 아니라 진단과
보고다.

**만든 파일 0.** 라운드 5 는 기존 파일만 고쳤다 — 새 test class 가 없으므로 `gate-tests.properties`
등재 대상도 없다(수정 라운드가 만드는 새 파일은 반복되는 사각이라 이 대조를 라운드마다 한다).
**복원 목록은 하나 넓어졌다** — 개찰 수집 E2E 하네스다(중복 **짝의 다른 쪽**을 함께 옮겼다).
수는 `rollback.md` 가 든다.

**acceptance 에 CI `mutation` job 을 등재했다.** 네 라운드 동안 그 job 이 이 slice 의 acceptance 에
**없었고**, 그래서 라운드 4 가 커널에 더한 술어의 변이를 아무도 죽이지 않는 것을 로컬에서 보지
못했다(CI 가 붉혔다). 사유와 수는 `commands.md` 가 든다 — 줄일 수 있는 단위는 job 이고, 안 돌린
게이트는 아무것도 막지 못한다.

**새 public 표면 — 전수**(값 획득 축). 라운드 5 가 더한 것은 넷이고 **출하 표면은 0** 이다
(wire 에 새 칸을 싣지 않았다).

| 새 표면 | 무엇을 받고 무엇을 돌려주나 | 잘못 부르면 | 무엇이 잠그나 |
|---|---|---|---|
| `_PROD_RESOLVED_APP_JDBC`·`_PROD_RELEASE_APP_JDBC`(공유 조각의 칸 둘) | 해석된 compose 의 app `BIDVECTOR_PERSISTENCE_JDBCURL` 하나를 같은 **가림 구간**(`local -` + `set +x`) 안에서 읽어 돌려준다 — 자격 키는 내지 않는다(그 값은 다른 키에 있다) | 비거나 지울 DB 와 다르면 처분이 `3` 으로 선다(질의 0 회). 호출부가 자기 `config` 로 다시 읽으면 그 함수가 막은 환경 우회가 그 자리에서 다시 열린다 | 가드의 **다른 DB fixture**(`cfg-otherdb.json` — 거절 문면 + psql 0 회)와 그 블록을 걷는 **변이**(같은 세계에서 psql 이 **호출된다**) |
| `PG_CID`(처분이 질의하는 대상) | `compose ps -q postgres` 가 낸 **컨테이너 ID** | 비면 `3`(질의 0 회). 작명 관례(`<proj>-postgres-1`)는 더 쓰지 않는다 — 어긋난 이름은 「없는 컨테이너」가 아니라 **다른 컨테이너**에 닿는다 | 가드 성공 갈래의 **양성**(`docker exec -i pgfake`)과 **음성**(이름 꼴이 나오지 않는다) 한 쌍 · ID 부재 갈래(`3`) |
| test `internal` 둘(`capturingStdio` · `capturedEverythingOf`) | 표준 출력·오류를 그 실행 동안 잡고(기동도 블록 안이다) 부재 단언의 대상을 **메시지 + 예외 cause 체인 + 표준 출력**으로 만든다 | — test 소스라 배포물에 들어가지 않는다 | `jarContentGate`·`BootJarRuntimeClasspathTest` 의 경계 · 중복 래칫(**사본 셋을 하나로** — app 129) · 같은 파일의 대조 test(좁은 축은 못 보고 넓은 축은 본다) |
| 가드 shim env 둘(`SHIM_HALT_MARK_ON_VERSION` · `SHIM_RQ_AFTER_ONE_LINE`) | 가드 안에서 **사전 검사의 창**과 **부분 응답**을 결정적으로 만든다 | 비어 있으면 앞 판 그대로다(기본값 비활성) | 가드 자신의 fixture 둘 — 그 둘이 없으면 두 자리가 미측정으로 남는다(하나는 실제로 그랬다 — vr r5 L-r5-2) |

**게이트 술어를 둘 바꿨다 — 그래서 표적 재검증을 붙였다.** ① 수집 래퍼의 **유지보수 표식 검사 자리**가
잠금 **뒤**로 옮겼다(그 자리가 술어의 일부다 — 앞이면 검사와 잠금 사이가 창이다) ② 요건 행 처분이
전제 **둘**을 더 본다(app 이 붙는 DB == 지울 DB · 해석된 postgres 컨테이너의 존재). 둘 다 가드
fixture 로 **음성 대조까지** 쟀고 변이는 `commands.md` 의 그 표에 두 열로 있다.

**거동이 바뀐 자리 넷.** 래퍼의 표식 검사 순서 · 처분의 전제 둘과 질의 대상 · 예산 빈이 기동 시각을
**한 번** 읽는다 · 전송 관문이 선기록 뒤 허가 날짜를 **다시 본다**(뒤의 둘은 자정 축이고 수집 갈래
넷이 함께 얻는다). 문서 거동으로는 §19.2 의 go 조건 두 축과 §19 모집단 측정의 **실패 분기**가 늘었다.

**중복 한도는 내렸다**(app 130 → **129**) — 올린 자리는 없다. 라운드 5 가 같은 꼴을 셋째로 만들어
짝 둘이 생겼고(131 → 132), **짝의 양쪽**을 공유 자리로 옮겨 하나가 줄었다.

**신설 OPEN 하나.** `OPEN-17I-GATE-SEND-INSTANT-RESIDUAL-GAP` — 전송 관문의 **마지막 날짜 확인과
소켓 쓰기 사이**가 구조적으로 0 이 아니다(라운드 5 가 그 틈을 선기록 뒤로 좁혔다). **방향은 보수적이
아니다**(vr r6 R6-1 의 정정 — 앞 판은 반대로 적었다): 기동의 seed 는 **선기록(`PENDING`) 줄만** 세고
그 줄은 틈 **앞**에 쓰이므로, 틈에서 자정이 지나면 그 호출이 **앞 날**의 몫으로 세어지고 새 날의
seed 는 그것을 보지 않는다 — **새 날의 실제 전송이 상한을 최대 1 넘을 수 있다**(자정 하나당 1 ·
창은 μs~ms · 수집은 잠금으로 직렬). 닫는 꼴 둘(창으로 허가 · 자정 전 가드 창에서 허가 0)은 **운영자
결정**이고, 그 결정의 전제가 이 문장이다.

**등재만 하고 이 slice 에서 닫지 않는 둘.** cr r5 R5-3(tier3 정렬 — 이 slice 의 범위 밖이고 종결
PR 의 자리다) · vr r5 L-r5-3 의 「등재됐는데 깔리지 않은 타이머가 **언제나** `UNKNOWN` 으로 울린다」
(감시 정책의 선택이라 **운영자 판단**이고 팀장 몫이다 — 이 slice 는 그 사실을 runbook §19.5 에 적는
데까지 했다).

### main(#240 · 17D) 병합 (계약 갱신 · 열두 번째 · 2026-12-06)

머지 전 head 최신화 — **고정 SHA** `86ec39ebf` 를 병합했다. 계약이 움직인 자리는 **복원 원천**
하나다(`6eab77750` → `86ec39ebf` — 병합마다 그 병합 커밋으로 옮긴다). in_scope 는 넓어지지 않았고
새 파일도 0 이다.

**이 병합이 더한 사실 둘.** ① 면제 계수는 **양쪽이 갈려도 어느 쪽도 답이 아니다** — 병합된 세
목록을 기계로 다시 세고 **분해(공통 base + 양쪽 증분 · 교차 중복 0 · 지운 것 0)가 서는지**까지
본다(수와 열은 `commands.md`). ② **충돌 0 이 보존의 증거가 아니다** — 17D 가 넓힌 포트의 반환
타입이 내 test 두 자리에서 조용히 어긋났고 그것을 **컴파일**이 잡았다. 그래서 병합 점검의 마지막
걸음은 언제나 컴파일이다.

## 블로커 판정 — 갈래 ⓐ (팀장 2026-12-04)

요건을 채우려면 `lcnsLmtNm`·`permsnIndstrytyList` 의 **필드 계약 등재가 필연**이고 그것은 운영자
승인 `P-n` 항목이다. 레인이 길 셋을 올리고 ⓐ 를 추천했고, **팀장이 ⓐ 로 확정했다**(「게이트를
우회하지 않은 판단이 옳다」). 등재는 D-3b, 승인 항목은 P-17(**운영자 승인 2026-12-04**, 아래).

| 갈래 | 내용 | 비용 / 위험 |
|---|---|---|
| **ⓐ 추천 — `P-n` 승인 요청을 PR 에 싣고 등재까지 구현한다** | 두 행을 `KONEPS_COLLECTION_POLICY` 에 더하고(새 `FieldConcept` 둘) PR 본문에 **P-17 승인 요청**을 둔다 — 표의 모든 칸이 **조달청 참고자료 문면 인용**이라 P-7 과 같은 「값이 아니라 격」의 등재다. 두 필드는 사업자·개인 식별자가 **아니다**(P-10 (a) 는 개찰 축 — 포트 KDoc 이 이미 선언). **승인 2026-12-04 로 그 조건은 해소됐다** | in_scope 에 `FieldConcept.kt`·`KonepsOpeningAxisFieldContracts.kt` 를 **되돌려 넣는다**. 승인이 안 나면 머지가 막힌다(코드는 되돌림 한 번) |
| ⓑ 등재를 별도 slice 로 떼고 17I 는 **배선까지만** | 변환·저장·래퍼·runbook 을 다 짓고 **값을 못 읽는 상태**로 둔다 | 완료 조건 6(「운영의 요건 표가 차고」)을 **만족하지 못한다**. 돌지 않는 경로를 출하하는 것이고 17F 가 드러낸 상태와 구별되지 않는다 |
| ⓒ 게이트를 우회한다(`sourceText` 파싱 또는 계약 조립 경로 신설) | — | **하지 않는다.** 위협 모델 우회 (1)(10)을 여는 일이고 D-6F5-14 가 세 번 겪은 실패 방향이다 |

**ⓐ 를 추천하는 이유**: 등재 자체가 새 주장을 담지 않는다(문면 인용) · 두 필드는 masking 축이
아니다 · 승인 요청을 PR 에 싣는 것이 이 저장소의 선례(P-8 「승인 대기」)다 · 그리고 **등재가
필연이라는 사실은 갈래 선택과 무관**하므로 미루면 같은 결정을 더 늦게 하게 된다.

**등재가 여는 것 셋 — 셋 다 이 slice 에서는 서지 않는다**(수정 라운드 1 정정 · vr r1 L-3). 앞 판은
이 셋을 「등재가 **닫는** 것」으로 적었는데, 세 축 모두 **등재 뒤에 수집한 공고**부터 움직인다:
ⓐ 조회 가치 술어가 `NotCollected` 를 벗어나 실제 쿼터를 아끼는 일은 플래그를 **읽기** 시작해야
서고 그 자리는 `OPEN-17I-RESTRICTION-FLAG-READ` 다(이 slice 의 후보는 전부 `NotCollected` 다 —
runbook·milestone 의 문면과 이제 같다) ⓑ `unknownFieldCount` 의 거짓 회계는 **첫 실 목록 run** 부터
사라진다(보관 표본 27 개에 그 키가 0 인 것이 그 증인이다) ⓒ 저장 투영의 **뒤늦은 백필**도 등재 뒤
수집분에만 선다(이미 저장된 공고에는 영원히 그 칸이 없다).

### P-17 — 운영자 승인 2026-12-04

| # | 대상 | 근거 절 | 상태 |
|---|---|---|---|
| **P-17** | **면허제한 축 키 셋**(`lcnsLmtNm`·`permsnIndstrytyList` §1.9.5 · `indstrytyLmtYn` §1.5)을 P-1 격의 필드 계약 초기값으로 등재 | `policy-values.md` §1.5 · §1.9.5 | **운영자 승인 2026-12-04** |

**승인 원문 축어**: 「P-17 필드 계약 등재 승인해」 (운영자, 2026-12-04). 팀장이 올린 범위는 **면허제한 응답의 세
칸의 필드 계약 등재**이고 「공개 조달 정보 · 개인정보·masking 대상 아님」으로 설명했다.

**승인 범위를 넓혀 읽지 않는다** — 승인된 것은 **등재**뿐이다. 거르기를 켜는 것
(`LicenseEnforcement.Enforcing`)과 **첫 실 run**(조달청 실호출)은 이 승인에 들어 있지 않고 각각
별도 결정으로 남는다(출하 배선은 `RecordOnly` 이고 runbook §19.2·§19.5 가 운영자의 걸음이다).

**승인 전 착수 근거(사실 그대로, 이력)**: 운영자 지시 2026-12-01(면허 쓰기 경로를 M17 slice 로) 과
`milestone-17.md` 17I 절이 면허제한명·허용 업종 목록을 요건 행으로 옮긴다고 이름으로 들었고, 구현은
그 문면으로 섰다 — 등재 자체의 명시 승인은 **위 2026-12-04 문장이 처음**이다.

**표의 칸은 전부 문면 인용이다**(P-7 꼴 — 값이 아니라 격의 등재): `lcnsLmtNm` *"면허제한코드/면허제한명"*
(항목크기 200) · `permsnIndstrytyList` *"[허용업종명1/허용업종코드1],[허용업종명2/…]"*(`0..n`,
항목크기 4000) · `indstrytyLmtYn` *"해당 공고 입찰 시 업종(면허)제한을 두는지의 여부"*(항목크기 1,
옵션, 샘플 `Y`). **masking 축이 아니다** — P-10 (a) 가 덮는 것은 개찰 축의 사업자등록번호·대표자명
이고, 이 셋은 면허·업종의 **이름**과 `Y`/`N` 플래그다(개인·사업자 식별자가 들어올 자리가 없다).
승인이 나지 않으면 되돌림은 계약 세 행 + 개념 셋이다(`rollback.md`).

### 이 턴에 든 것 (HEAD 는 녹색 · 블로커와 무관하게 선다)

| 커밋 | 내용 | 블로커 의존 |
|---|---|---|
| `28746032f` | RED — 비교 키가 서로 다른 면허를 접는다(4 중 3 붉음) | 없음 |
| `484ba654d` | D-5 — 끝의 숫자 코드 접미만 뗀다 | 없음 |
| `82c74fc0a` | D-3 — 조회 가치 술어가 선언을 받는다(`IndustryRestrictionAxis` 넷) | 없음 |

셋 다 **등재 결정과 독립**이다. D-5 는 요건 표가 차기 전에 고쳐 둬야 하는 정규화 결함이고
(소비자가 생기는 순간 비싼 방향으로 발화한다), D-3 의 `NotCollected` 는 **오늘의 사실을 타입으로
적은 것**이라 등재가 와도 그 갈래는 남는다(등재 전 공고가 있다).

## 하네스 레인 변경

**없음** (착수 시점). `git log --oneline <base>..HEAD -- CLAUDE.md .claude/` 가 0 건이고,
리뷰 요청 시점에 재확인한다. 그래서 rollback 이 되돌리지 않는 하네스 경로가 없고, `base..HEAD` 의
커밋 집합이 곧 in_scope 경로의 변경이다.
