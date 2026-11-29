# M16/16A1 — 실측 (2026-11-29)

> 조달청 호출 **0** · 운영 DB 접근 **0**(읽기도) · 운영 컨테이너·`/srv` 무접촉 · 마이그레이션 **0** ·
> `ml-engine/src/**` 무변경 · 승격 경로 파일 무접촉 · push/PR **0**. 예행 사본 질의는 **SELECT 만**이고
> TEMP 표를 만들지 않았다. 6G 실행 상태 원본은 열지 않았다.
>
> **이 문서의 수는 명령의 출력이다.** 집합 등식 절의 표는 측정 스크립트 출력을 그대로 옮긴 것이고,
> test 수와 게이트 판정은 acceptance 출력이 든다. 비밀값 어휘는 축어로 적지 않는다 — 참조형
> `grep -rniE -f config/quality/leak-patterns.txt`(Kotlin `check` 안의 게이트가 돈다).

## 1. acceptance

명령은 CI 워크플로 job 의 것 그대로다. 부분 게이트는 안 돌린 것과 같으므로 줄이지 않았다.

**ml-engine job** (`working-directory: ml-engine`, 단계 S-1~S-7):

| 단계 | 결과 |
|---|---|
| S-1 `uv sync --frozen --all-extras` | 설치 성공 |
| S-2 `ruff check .` · `ruff format --check .` | `All checks passed!` · `242 files already formatted` |
| S-3 `mypy --strict src/ml_engine` | `Success: no issues found in 103 source files` |
| S-4 `lint-imports` | `Contracts: 8 kept, 0 broken.` |
| S-5 `python -m pytest tests -q` | **`1761 passed`**(수정 라운드 1 뒤 — corpus test 넷이 들어오고 손 미러 탐침 test 하나가 나갔다. 라운드 전은 `1758 passed`) |
| S-6 `python tools/design_ratchet.py --check` | `설계 래칫 위반 없음` |
| S-7 `python tools/reuse_provenance_check.py` + 양성 대조 | `재활용 출처 두 자리 일치 — 위반 0` · 어긋난 evidence 에서 **거부**(대조 성립) |

**Kotlin `check` job** (`./gradlew check --continue`): 아래 「Kotlin check」 절.

전건을 두 번 돌려 진단을 닫았다. **거동이 바뀐 것은 커서와 동시각 가름 둘뿐이고** 나머지는 게이트
장부 · 크기 · 형식 · 로컬 산출물이다.

| 라운드 | 진단 | 처분 | 표적 재검증 |
|---|---|---|---|
| 1 | 값 획득 축 미등재(대분류 게이트 5 실패) · 파일 504 줄 · ktlint 형식 · 그 미등재로 붉던 게이트 실행 단언 | 관측된 쌍만 등재(바이트코드 전수) · 내 주석 줄여 495 줄 · `ktlintFormat` | 대분류 게이트 **26 · 0 실패** · 어댑터 **8 · 0 실패** |
| 2 | detekt 셋(반환 4개 · `const` 둘) · 하네스 함수 51 줄 · `cpdReportPresenceGate` | fail-open 셋을 `null` 로 모아 반환 하나 · `const val` 둘 · 내 KDoc 한 줄 걷어 50 줄 · 낡은 CPD 리포트 삭제 | detekt 셋 · sizeGate 넷 · `cpdCheck` · presence 게이트 **전부 통과** · procurement **340 · 0 실패** |

커서 없는 식별자 질의는 전건이 아니라 **같은 패키지 형제 어댑터와의 대조**로 찾았다(그 둘은
`autoCommit=false` + `fetchSize` 를 쓴다). 게이트가 잡아 주지 않는 축이라 적어 둔다.

`cpdReportPresenceGate` 는 **로컬 전용**이었다 — 어휘 변이와 되돌림이 정책 파일의 mtime 만 올려 캐시된
CPD 리포트가 소스보다 낡았다(알려진 함정). 소스 변경 0 이고 리포트를 지워 재생성시켰다.

### Kotlin check — 마지막 전건

`9abdc1e5b`(수정 라운드 1 의 마지막 산출물 커밋)에서 `./gradlew check --continue` →
**`BUILD SUCCESSFUL in 43m 43s`** · 실패 블록 **0** · 424 actionable tasks.

**「통과」를 「돌았다」와 가른다.** 이 slice 의 test 클래스가 실제로 돌았는지 계수로 본다:

| 클래스 | tests | failures | skipped | time(s) |
|---|---|---|---|---|
| `AwardMethodPrefilterTest`(procurement) | 20 | 0 | 0 | 0.088 |
| `DetailFetchTest`(procurement · 판정 순서 셋 포함) | 11 | 0 | 0 | 0.032 |
| `OpeningInstitutionalPrefilterTest`(workflow) | 6 | 0 | 0 | 0.141 |
| `OpeningDetailFetchGateTest`(workflow · 창 둘) | 10 | 0 | 0 | 0.093 |
| `JdbcAwardMethodSourceTest`(adapters) | 8 | 0 | 0 | 0.455 |
| `WalkSelectionParityTest`(adapters · 두 선택기) | 3 | 0 | 0 | **13.108** |
| `AwardMethodPrefilterParityTest`(app · 표 + corpus) | 9 | 0 | 0 | 0.043 |
| `OpeningPrefilterE2ETest`(app) | 5 | 0 | 0 | **156.085** |

대조로 함께 본 둘: 값 획득 축 게이트 `CollectionArchitectureGateTest` **26 · 0**, 손대지 않은 개찰
E2E `OpeningCollectionE2ETest` **5 · 0**(93.5 s — 꺼진 기본 거동이 그대로다).

모듈별 test 총계: adapters 1,448 · app 1,169 · workflow 793 · build-logic 461 · procurement 340 ·
decision 272 · shared-kernel 94 · strategy 84 · settlement 51 · qualification 31 · bidding 30 —
**합계 4,773 · 실패 0 · 건너뜀 4**. 건너뜀 넷은 전부 `RealServerIntegrationTest`(adapters 계약 — 실
서버 교차 언어 통합)의 조건 실행이고 이 slice 밖의 기존 항목이다. 이 slice 가 더한 test 에 건너뜀은
**0** 이다(위 표의 skipped 열).

앞 라운드(`9d8f16918`)의 전건도 초록이었다(`BUILD SUCCESSFUL in 44m 49s` · test 4,766). 이 라운드가
더한 일곱은 corpus 거동 등식 넷(app) · 두 선택기 셋(adapters)이다.

## 2. 완료 기준 1·2 — 꺼짐과 켜짐 (E2E, 가짜 원천)

`OpeningPrefilterE2ETest` 가 출하 조립을 mock KONEPS 로 띄우고 **두 갈래를 차례로** 기동한다 — 공고
목록 갈래가 방법명을 원문에 남기고(그 순서가 운영의 전제다, D-16A1-7), 개찰 갈래가 그 값을 읽는다.
한 프로세스에 둘을 켜면 실행 상태 빈이 둘이라 컨텍스트가 뜨지 않는다(D-6G2c-6).

표본은 전수 12(업무 둘 × 슬롯당 여섯)이고 순번별 방법명은 1 소액수의 · 2 중소기업자간 · 3 협상 ·
4 **빈 값** · 5 기본(적격심사) · 6 소액수의다. 마지막 순번이 두 사실을 가른다 — 공사에는 공고 목록
행이 있어 걸리고, 용역에는 그 행이 **없어** 걸리지 않는다.

| 재는 것 | 꺼짐 | 켜짐 |
|---|---|---|
| 끝 줄의 `prefilter=` | `DISABLED` | `ENABLED` |
| 상세를 받은 공고 | **12**(전수) | **5** |
| 걸린 공고의 상세 호출(네 축 각각) | — | **0** |
| `prefilteredNotices=` | 0 | **7** |
| `prefilteredAxes=` | 0 | **25**(공사 4×4 + 용역 3×3) |
| `prefilterReasons=` | 네 사유 전부 0 | 소액수의 3 · 중소기업자간 2 · 선박 0 · 적격심사 아님 2 |
| `sampled=` | 12 | **12**(표본 불변) |
| `exit=` | 0 | **0**(주가 완결에 닿는다) |

- **공고 행 없음·방법명 빔은 상세를 부른다**: 용역 마지막 순번(행 없음)과 양 업무의 4 번(빈 값)이
  각각 상세를 받았다. 같은 방법명인데 한쪽만 걸린다는 것이 「없음 ≠ 빈 값 ≠ 값」의 실측이다.
- **다시 돌려도 호출 0**: 둘째 실행에서 걸린 공고의 상세 호출이 0 이고 `prefilteredNotices` 가 같다.
  이미 받은 축은 이어 돌기가 건너뛰므로 둘째 실행의 상세 호출은 **전부** 0 이다.
- **끄면 되돌아온다**: 켠 뒤 끈 셋째 실행에서 걸렸던 일곱 공고가 **다시 불린다**. 원장에 결말 줄을
  남기지 않기 때문이고, 그것이 이 slice 의 rollback 레버다.

공고 번호 표식을 test 마다 갈랐다 — 한 컨테이너를 공유하므로 고정하면 앞 test 의 원문이 뒤 test 의
이어 돌기를 「이미 받았다」로 만든다(첫 판 실측: 꺼진 실행의 상세 호출이 12 가 아니라 7 이었다).

## 3. 완료 기준 3 — 집합 등식 (예행 사본 · 호출 0 · 쓰기 0)

입력 셋: 6G 표본 확정 목록 24,000 · 예행 사본의 공고 목록 원문 `NOTICE_LIST` · 16A0 예행이 낸
스냅숏 산출(18,314 행, checksum 검증은 출하 `load_snapshot` 이 한다). 규칙 표 쪽 집합은 **출하
`structural_reason`** 에 출하 정책(`strategy-backtest-v2.yaml`)을 그대로 돌려 얻었다.

거르는 표는 **손으로 적지 않았다** — `config/quality/award-method-prefilter.properties` 를 읽어
돌렸다(그 파일이 Kotlin 출하 표·규칙 표 양쪽에 등식 게이트로 묶여 있다).

측정 출력(발췌, 두 행 선택):

```
table_from_file=SMALL_SUM_QUOTE/소액수의/every/False;SME_COMPETITION_SCREENING/중소기업자간/every/False;SHIP_MANUFACTURING/선박/GOODS/False;NOT_QUALIFICATION_SCREENING/적격심사|계약이행능력심사/every/True
--- selection=latest_walk ---
  filtered_notices=19588
  reason_SMALL_SUM_QUOTE=10251
  reason_SME_COMPETITION_SCREENING=17
  reason_SHIP_MANUFACTURING=0
  reason_NOT_QUALIFICATION_SCREENING=9320
  abstain_no_notice_row=0
  abstain_blank_method=0
  needs_detail=4412
  detail_reduction_multiplier=5.440
  filtered_on_snapshot=14603
  rule_table_four_reason_set=14603
  filtered_minus_rule=0
  rule_minus_filtered=0
  set_equality_holds=True
  filtered_cap_approved=0
  filtered_outside_snapshot=4985
--- selection=earliest_inserted ---
  filtered_notices=14852
  ...
  needs_detail=9148
  detail_reduction_multiplier=2.624
  rule_minus_filtered=3669
  set_equality_holds=False
  filtered_cap_approved=0
sample_size=24000
snapshot_rows=18314
sample_outside_snapshot=5686
approved_rows=2563
```

**`approved_rows=2563` 은 「구조 통과」 수다**(verifier r1 F-8) — 규칙 표의 구조 규칙을 전부 지난 행이고,
**최종 승인**은 적격 투찰자 판정까지 지난 **2,555** 다(차 8 = ⑮ 적격 최저가 동가). 실측:
`structural_pass=2563` · `admit_rows` 의 `admitted=2555`. 거른 집합과의 교집합은 **어느 쪽으로도 0** 이다.

- **등식 성립**: 스냅숏 행에서 「거른 집합」과 「규칙 표가 네 사유로 떨어뜨린 집합」이 **양방향 차집합
  0**. 승인 집합과의 교집합 **0**.
- 사유별 수(10,251 · 17 · 9,320)는 6G 승인 폭포(8A)의 같은 세 행과 **수까지 같다**. 선박은 0 이다 —
  규칙 표가 물품만 보고 이 표본은 공사+용역이다.
- **스냅숏에 없는 표본 5,686**(상세 없음 5,685 + 축 미완 1) 가운데 4,985 를 거르고 701 은 상세가
  필요하다. 그 5,686 에는 비교할 규칙 표 행이 없으므로 **따로 세고** 등식의 양변에서 뺐다.
- 「모름」은 0 건이었다 — 표본 24,000 전부가 늦은 걷기에서 방법명을 갖는다.

**음성 대조 — 행 선택을 이른 적재 행으로 바꿔치우면 등식이 깨진다.** `rule_minus_filtered=3669` ·
`set_equality_holds=False` · 배수 5.440 → 2.624. 6G 공고 목록 갈래가 방법명 필드 계약이 서기
**전**(2026-09-24·25)과 **후**(10-02)에 각각 걸었고, 늦은 걷기를 고르지 않으면 5,875 공고가 방법명을
잃는다. 이 대조는 **등식이 행 선택에 민감하다**는 것을 보이며, 그 선택이 위험하다는 말은 아니다 —
`filtered_minus_rule=0` · `filtered_cap_approved=0` 이라 이른 선택도 규칙 표보다 좁다(덜 거른다).

**배수(실측)**: 상세가 필요한 공고 24,000 → 4,412 = **5.440×**. 같은 상세 한도 1,000 공고분으로 받는
승인은 106.8 → 580.9 다(예행 스냅숏의 **구조 통과** 2,563 기준 — 8A 의 2,574 와의 차 11 은 예행 사본에
상세가 없는 5,685 쪽에서 온다. 최종 승인 2,555 로 재면 106.5 → 579.1 이고 배수는 같다).

## 4. 완료 기준 4 — 어휘 등식 게이트와 변이

게이트는 둘이고 가운데 중립 파일 **둘**을 본다 — **표**(값 축)와 **corpus**(거동 축)다. corpus 는 수정
라운드 1 이 더했다(§4-3).

| 자리 | 재는 것 |
|---|---|
| `AwardMethodPrefilterParityTest`(app, Kotlin `check`) | 표 ↔ **출하 정책의 표**(순서 · 표지 · 부정 사유 · 적용 업무 · 사유마다 두 줄이 다 있는가) · corpus ↔ **출하 경로** `decideDetailFetch` 의 답 · 외자 열 · 다섯 답 전수 · 형식 |
| `test_award_method_prefilter_parity.py`(ml-engine job) | 표 ↔ **규칙 표의 상수**(표지는 상수 import · 순서는 공개 순서 상수) · corpus ↔ **출하 `structural_reason` 의 산출**(다시 돌려 committed 바이트와 맞댄다) · 물품 한정 · 「방법명 부재」의 좁음 · 행 값 부재 |

변이는 **바꿔치움**이고 변이 전 상태는 커밋돼 있다(`git diff --numstat` 으로 적용 확인 = `1 1`).

| 변이 | 판정 |
|---|---|
| 중립 파일의 소액수의 표지를 더 좁은 문면으로 바꿔치움 | Python 쪽 **2 failed**(표지 등식 · 거동 탐침) |
| 중립 파일의 사유 순서에서 부정 규칙을 맨 앞으로 | Python 쪽 **2 failed**(순서 등식 · 거동 탐침) |
| 출하 Kotlin 표의 소액수의 표지를 더 좁은 문면으로 바꿔치움 | Kotlin 쪽 **1 failure**(`expected:<["소액수의견적"]> but was:<["소액수의"]>`) |

**이 절은 표(값 축)의 변이다.** 술어 **본문**의 변이와 행 선택의 변이는 §4-3 이 든다 — 앞 판에서 그
둘이 초록으로 지나갔고(verifier r1 F-1·F-2) 수정 라운드 1 이 거동 등식으로 닫았다.

되돌린 뒤 `git status --porcelain` 에 산출물 변경 0 을 확인했다.

**셋째 변이에서 술어 거동 test 는 초록이었다**(`AwardMethodPrefilterTest` 20 tests · 0 failures) — 좁힌
표지가 그 test 의 탐침에는 여전히 들어맞기 때문이다. 어휘 표류를 잡는 것은 거동 test 가 아니라
**등식 게이트**이고, 이 한 쌍이 그것을 보인다. 둘 중 하나만 두면 표류가 지나간다.

## 4-2. 수정 라운드 1 (리뷰 r1 · 승인 전 일괄)

verifier r1 `ready-for-review` · code-reviewer r1 `approve` 뒤, medium 과 장부를 한 번에 닫았다.
**각 지적의 전제를 먼저 재현으로 갈랐다** — 읽기로 갈리는 것과 측정이 필요한 것을 나눴다.

| 지적 | 전제 재현 | 처분 |
|---|---|---|
| vr F-1 · F-2 · cr LOW① — 등식이 **표만** 잰다 | 코드 판독으로 갈렸다: Python 쪽 거동 단언은 고정 탐침 열이고 그 열에 「종합심사」가 없다 · Kotlin 쪽은 표 데이터만 맞대고 매칭 의미는 탐침이 진다(두 탐침 모두 하이픈 앞에 표지가 있어 `substringBefore("-")` 변이를 지난다) | **거동 등식**으로 바꿨다(§4-3) |
| cr M1 (a) 결말 줄 절단 | `axisConclusion` 호출 전수 — 쓰는 자리는 상세 축 넷뿐이고 `NOTICE_LIST` 에 결말 줄이 **없다**. 차이는 **잠재**다 | `OPEN-16A1-WALK-SELECTOR` 등재 |
| cr M1 (b) · vr F-4 동시각 가름 | 코드 판독 — 조립은 적재가 이른 행, 어댑터는 관측 키가 작은 행 | 어댑터를 **조립의 규칙으로** 맞추고 `WalkSelectionParityTest` 로 잠갔다 |
| cr M2 인덱스 없음 | **EXPLAIN 실측**(예행 사본 · 읽기 전용 트랜잭션): 인덱스 둘(PK · 부분)뿐 · **Parallel Seq Scan** · 필터로 버린 행 **1,034,328** · 맞은 행 48,998 · 버퍼 shared read **262,975** · **2.7 s** | `OPEN-16A1-NOTICE-LIST-SCAN` 등재(측정 포함) |
| cr M4 토큰의 뜻 | 코드 판독 — 표본틀 멈춤 조기 반환은 `resolve` 를 부르지 않고 값을 싣는다 | 어휘를 스위치의 뜻으로(`ENABLED`/`DISABLED`) |
| cr LOW⑤ 문면 ↔ 세는 것 | 코드 판독 — 앞 실행이 받아 둔 축이 있는 공고도 남은 축의 첫 제도 건너뜀에서 든다 | 문면을 「이번 실행이 아낀 공고 수」로 |
| vr F-6 포트 KDoc | 코드·test 판독 — 어댑터는 찾은 공고만 담고 그 거동을 test 가 잠근다 | KDoc 을 구현에 맞췄다 |
| vr F-5 과장 문면 | **측정** — 출하 생성 자리는 각각 하나(`Named` 어댑터 1 · `InstitutionalAxis` `axisOf` 1 · `decideDetailFetch` 호출 `OpeningAnchorKt` 1) | §6 문면을 그 측정으로 |
| vr F-8 두 수 | **측정** — 구조 통과 2,563 ↔ 최종 승인 2,555(차 8 = ⑮) | 라벨 정정(§3) |
| cr M3 · vr F-7 장부 | diff 판독 — 문서 셋 미변경·미선언 | capability-map 여섯 · runbook 한 묶음 · `milestone-16.md` 절과 열린 물음 |

### 4-3. 거동 등식 — corpus 와 변이

중립 corpus `config/quality/award-method-corpus.tsv`(197 이름 — 6G 실측 어휘 **164 전수** + 합성 경계
33)를 두고 **양쪽이 자기 출하 술어를 돌려** 맞댄다. 사유 열은 출하 `structural_reason` 의 산출이고
재생성 명령은 Python test 의 모듈 docstring 에 있다. Kotlin 짝은 **출하 경로** `decideDetailFetch` 를
부른다(술어가 `internal` 이라 경계를 부르는 것이고, 그래서 재는 것이 곧 출하 거동이다).

공허 방지: 다섯 답을 다 밟는지 양쪽이 단언한다 — 실측 분포 NONE 379 · 적격심사 아님 145 · 소액수의 51 ·
중소기업자간 12 · 선박 4(물품 열에서만). 형식(구분자 · 열 수 · 중복 · 공백뿐)과 **행 값 부재**(공고번호 ·
사업자번호 · 상호 꼴 **0 건**)도 단언한다.

**변이**(바꿔치움 · 변이 전 커밋 · `git diff --numstat` 으로 적용 확인 · 되돌린 뒤 porcelain 0):

| 변이 | 앞 판 | 이 판 |
|---|---|---|
| Python 술어 본문에 어휘 인라인(상수·순서 불변) | **7 passed** (vr F-1) | **1 failed** — corpus 사유 열 등식 |
| Kotlin `fires` 를 `marker in name.substringBefore("-")` 로(표·상수 불변) | **exit 0** (vr F-2) | **1 failed** — `SME_COMPETITION_SCREENING` → `NONE` |
| 어댑터 동시각 가름을 앞 판(관측 키 최소)으로 | — | **1 failed** — 어댑터 `소액수의견적…` ↔ 조립 `적격심사제…` |

셋째 변이는 **두 번 걸렸다**. 첫 fixture 는 음성 대조가 **초록**이었다 — 관측 키 순서가 적재 순서와 같아
두 규칙이 같은 답을 냈다(공허한 단언). 적재 순서를 키 순서와 어긋나게 잡고 **그 어긋남 자체를 test 가
단언**하게 한 뒤에 대조가 붉어졌다.

## 5. 설계 검토의 우회와 그것을 막는 자리

| 우회 | 막는 것 |
|---|---|
| ⓐ 공고 행 없음을 「방법명 부재」로 접기 | 선언 넷(`AwardMethodAxis`)이 타입으로 가른다 · `Named` 생성자가 공백뿐인 값을 거부한다 · 셋 다 거르지 않는다. 실측: 같은 방법명인데 행 없는 공고만 상세를 받는다(§2) |
| ⓑ 「심사」 계열 어휘가 소액수의 공고에도 나타난다 | 순서 있는 표 + 「소액수의와 심사 어휘가 함께 있으면 소액수의가 먼저다」 test · 순서는 등식 게이트가 양쪽에서 본다(순서 변이에서 붉다) |
| ⓒ 다른 차수·다른 걷기 행에서 방법명을 읽기 | 키는 (공고번호, 차수) 그대로이고 행 선택은 **늦은 걷기** 하나다 — 스냅숏 조립과 같은 규칙. 어댑터 test 가 걷기 둘인 공고에서 그 선택을 잰다 · 차수가 다른 행은 그 공고의 답이 아니다 |
| ⓓ 캠페인 도중 켜고 끄기 | 키를 표본 범위 대조에 **넣지 않는다**(표본틀·표본을 바꾸지 않으므로 모집단 동일성 축이 아니다 — 넣으면 켜는 순간 확정 표본이 거부되고 푸는 길이 다시 뽑기뿐이다). 양방향 전이를 E2E 가 잰다 |
| ⓔ 건너뛴 공고가 「미시도」로 남아 주가 끝에 닿지 않음 | 술어가 순수 함수라 다음 실행이 **호출 없이** 같은 답을 낸다 · 호출이 없으니 예산도 쓰지 않는다(상한 판정은 관문이 호출마다 한다) · `exit=0`(완결)과 둘째 실행의 호출 0 을 E2E 가 잰다 |
| ⓕ 건너뛴 공고를 승격·스냅숏이 만났을 때 | 상세 행이 0 이라 조립의 기존 「상세 없는 표본」 칸으로 간다(`incomplete_axis` 가 아니다 — 그쪽은 상세 행은 있고 축 결말이 못 선 공고다). 스냅숏 항등식은 그 칸이 나머지 셋의 차집합이라 **구성상** 닫힌다. 새 칸·마이그레이션 0 |

## 6. 새 public 표면이 밖에 허락하는 것

| 표면 | 밖에 허락하는 것 | 닫는 것 |
|---|---|---|
| `institutionalExclusionOf`(순수 함수) | 방법명 선언 + 업무 하나를 네 제도 사유로 분류 | **`internal`** — 소비자는 같은 파일의 조회 가치 술어 하나다. 모듈 밖에 「상세 호출과 무관하게 공고를 거르는」 둘째 길이 없다 |
| `AwardMethodAxis`(선언 넷) | 「묻지 않음 / 행 없음 / 방법명 없음 / 값」을 나르기 | 셋이 fail-open 으로 수렴 · `Named` 가 공백을 거부 · 개찰 축 값이 들어올 자리가 없다(`InstitutionalAxis` 에 그 칸이 없다) |

**생성자는 public 이고 test 는 그 선언을 직접 짓는다**(verifier r1 F-5 — 앞 판의 「호출부가 선언을
상수로 지어 넘길 자리가 없다」는 과장이었다: 적합성 실행기 · 위반 표본 · 게이트 test 가 이미 짓는다).
실제로 닫는 것은 둘이다 — ⓐ **출하 코드의 생성 자리가 각각 하나**(위 실측) ⓑ 술어 파일을 참조하는
production 클래스가 경계 파일 하나라는 architecture 게이트. 출하 경로가 실제로 값을 나르는지는 E2E 가 잰다.
| `AwardMethodSource`(domain port) | 주어진 공고의 **낙찰방법명만** 읽기 | 반환이 선언 타입이라 임의 원문 칸을 꺼낼 수 없다 · 구현에 raw 키 리터럴 0(개념·필드 계약으로 읽는다) · 공고 식별자 둘만 SQL 에 남고 그 이름도 계약이 짓는다 |
| `AwardMethodPrefilterPolicy`·`AwardMethodRule`·`AwardMethodRuleScope` | 어휘·순서·적용 업무를 값으로 세우기 | 생성자가 빈 표·빈 표지·공백 표지·겹친 표지·겹친 사유·빈 업무 집합을 거부 · 운영 값은 한 자리(`KONEPS_AWARD_METHOD_PREFILTER`)이고 등식 게이트가 그것을 본다 |
| `AwardMethodLookup`(sealed 둘) + `ResolvedAwardMethods` | 거르기를 켜고 끄는 선택 · 실행마다 한 번 묻기 | 꺼진 쪽은 포트를 **쥐지 않는다** · `ResolvedAwardMethods` 의 생성자가 `internal` · **출하 코드의 생성 자리가 각각 하나**(실측 — `AwardMethodAxis.Named` 는 어댑터 하나 · `InstitutionalAxis` 는 `axisOf` 하나 · `decideDetailFetch` 호출은 `OpeningAnchorKt` 하나) |
| `InstitutionalPrefilterState`(열거 둘) | 끝 줄·보고에 「물었는가」를 싣기 | 닫힌 어휘 둘 — 「꺼져서 0」과 「물었는데 0」을 가른다 |
| `DetailFetchSkipReason.InstitutionallyExcluded` | 건너뜀 회계가 사유를 나르기 | 소진 `when` 이라 사유가 늘면 컴파일이 회계 자리를 가리킨다 · 공고 식별자·방법명 문면은 줄에 싣지 않는다 |
| 설정 키 `bidvector.opening-collection.detail-prefilter` | 거르기 켜기 | 기본 `false` · 켜짐·꺼짐이 끝 줄에 실린다 · 끄면 걸렸던 공고가 다시 불린다 |

## 6-2. 값 획득 축 (설계 검토 2b) — 등재와 실측

이 slice 가 만든 「값을 얻는 자리」는 셋이고, 셋 다 **게이트 장부에 등재**돼야 컴파일이 아니라 게이트가
그것을 본다. 대분류 게이트는 **양방향 등식**이라(허용 ⊋ 관측도 붉다) 관측된 쌍만 더했고, 쌍은 산출
바이트코드 전수에서 기계로 냈다(3,106 production 클래스 훑기 · 손으로 적지 않았다).

| 축 | 새로 얻는 자리 | 등재한 곳 | 그 등재가 막는 것 |
|---|---|---|---|
| 낙찰방법명 | `JdbcAwardMethodSource` → 공고 목록 원문의 그 칸 | 등재 없음 — **필드 계약 경유**라 raw 키가 코드에 없다 | 키를 아는 것은 계약이다. 임의 칸을 꺼내려면 계약 행을 더해야 하고 그것은 다른 게이트가 본다 |
| 업무 대분류(제도 축 입력) | `ResolvedAwardMethods` → `OpeningCollectionSource#getDivision` | `collection.division-value.acquisition-pairs` | 「선언을 짓는 자리」가 하나로 고정된다 — 다른 자리가 업무를 얻어 선언을 지으면 그 쌍이 관측에 늘어 등식이 깨진다 |
| 업무 대분류(술어 안) | `DetailFetchKt` → `InstitutionalAxis#getDivision` | 같은 키 | 술어가 업무를 **제도 축 묶음에서만** 얻는다. 개찰 축이나 다른 출처에서 얻는 길은 쌍이 늘어 붉다 |
| 업무 대분류(정책 표) | `CollectionPolicyKt` → `BusinessDivision#GOODS` | 같은 키 + `type-access-pairs` | 선박 규칙의 물품 제한이 **정책 값**이고 코드 분기가 아니다. 다른 업무 상수를 표에 넣으면 쌍이 늘어 붉다 |
| 제도 축 값 객체 | `InstitutionalAxis` → `BusinessDivision#hashCode` | `type-access-pairs` | 값 객체의 동등성이 업무를 만지는 유일한 자리다 |
| procurement 타입 참조 | `workflow.collection` → 제도 거르기 타입 넷 | `workflow.collection.allowed-procurement-types` | 수집 갈래가 쓰는 domain 타입이 열거로 고정된다 — 원문을 직접 읽는 타입을 끌어오면 붉다 |

**`object` 커널 주입 자리는 없다.** 거르기의 협력자는 전부 **생성자 주입**이고(`AwardMethodLookup` ·
`AwardMethodSource`), 전역 싱글턴·service locator 를 두지 않았다. 꺼짐도 전역 플래그가 아니라
sealed 타입의 한 갈래다 — 그래서 「꺼진 실행이 포트를 쥐지 않는다」가 배선으로 참이다.

**경계로 처리한 행도 실측했다**: 위 표의 첫 행(낙찰방법명)은 「등재 없음」이지만 그 근거가 측정이다.
`JdbcAwardMethodSource` 의 문자열 리터럴을 전수로 뽑으면 **일곱**이고 전부 SQL 열 별칭(snake_case
넷 · `payload_fields`) · JDBC 배열 타입 · 빈 문자열이다 — 조달청 raw 키 꼴(camelCase 식별자) 리터럴은
**0 건**이다. SQL 에 남는 공고 식별자 둘도 이름을 이 파일이 짓지 않고 필드 계약 상수에서 받으며,
방법명은 개념(`FieldConcept.AWARD_METHOD_NAME`)으로만 읽는다.

수정 라운드가 새 자리를 만들면 이 표를 갱신한다 — 바이트코드 전수 산출을 다시 돌려 차집합이 빈
출력인지 보는 것이 그 갱신이다.

## 7. 알려진 제한

- **거른 공고는 스냅숏에 행이 없다.** 규칙 표 폭포에서 그 사유 칸이 비고 16B 가 건너뜀 계수로 메운다
  (계약 「알려진 제한」). 조립의 「상세 없는 표본」 수가 그만큼 커진다.
- **SQL 은 공고 목록 축 전체의 식별자를 인덱스 없이 훑는다.** 형제 `JdbcCollectedAxisStore` 와 SQL
  **모양**은 같지만 **행 수**는 같지 않다 — 그쪽 KDoc 은 「행 수가 표본 크기로 묶인다」는 전제를 들고
  목록 축에는 그 전제가 없다(수집을 켠 날부터의 전 공고다). 실측(예행 사본 · 읽기 전용 트랜잭션의
  `EXPLAIN (ANALYZE, BUFFERS)`): 인덱스 둘(PK · 부분)뿐 · **Parallel Seq Scan** · 필터로 버린 행
  **1,034,328** · 맞은 행 48,998 · 버퍼 shared read **262,975** · **2.7 s**. 완화는 커서
  (`autoCommit=false` + `fetchSize=500`) · 가벼운 칸만 · 원문을 펴는 둘째 질의가 관측 키로 묶이는 것.
  마이그레이션이 범위 밖이라 `OPEN-16A1-NOTICE-LIST-SCAN` 으로 등재했다.
- **운영에서 켜는 전제는 대상 주의 공고 목록이 먼저 있는 것이다**(D-16A1-7). 없으면 그 공고는
  「행 없음」이라 거르지 않는다 — 안전하지만 아끼는 것도 0 이다. 래퍼 변경은 16A 머지 뒤 후속 커밋이다.
- **6G 가 19,588 을 세운 것은 방법명 계약이 선 뒤 재걷기가 있었기 때문이다.** 재걷기가 없었다면 같은
  표본의 6,260 공고가 규칙 표에서 「낙찰방법 부재」로 빠졌다. 조립의 행 선택을 고치자는 말이 아니다
  (M8 판정 입력 고정) — 운영에서 공고 목록을 먼저 받는 단계가 이 전제를 세운다.
- **축 순서(개찰완료 마지막)·차수·진행구분으로 거르기는 이 slice 에 없다**(D-16A1-6,
  `OPEN-16A1-AXIS-ORDER`).
- **수집 시점의 걷기와 스냅숏 시점의 걷기가 다를 수 있고 그 표류는 양쪽으로 기운다** — 거른 공고가
  스냅숏 시점에 승인 후보가 되면 그 손실이 계수에 드러나지 않는다. 6G 자료에서 **비공백 방법명을 담은
  걷기가 둘 이상인 공고는 0** 이라 표류도 0 이지만 **표류할 기회도 0** 이다(확인도 반박도 아니다).
  `OPEN-16A1-WALK-DRIFT`.
- **두 선택기 등식에 남은 두 칸** — 목록 축에 원장 결말 줄이 생기는 날 · 두 시각이 **둘 다** 같은 행
  둘(그 자리에서 조립은 애초에 결정적이지 않다). `OPEN-16A1-WALK-SELECTOR`.
- **사유별 건너뜀 수의 영속 자리가 없다** — 축 단위 수는 회계 열 하나에 창 둘·속도 보호와 함께 실리고,
  사유별 공고 수는 보고와 끝 줄에만 있다. 16B 가 폭포를 메울 때 읽을 출처를 그 계약이 정한다.
  `OPEN-16A1-SKIP-REASON-PERSISTENCE`.
- **「전 업무」가 양쪽에서 같은 집합이 아니다** — Kotlin 은 외자까지 넷, 규칙 표는 셋이다. 16A1 은
  Kotlin 쪽에서 「외자가 물품 한정 규칙만 빼고 공사와 같은 답」을 corpus 전수로 단언해 절반을 덮었고,
  규칙 표 쪽 대응은 없다(물품·외자 수집이 배선되지 않았다). `OPEN-16A1-FOREIGN-DIVISION`.
- **E2E 하네스의 `bootAndRun` 이 함수 한도 50 줄에 붙어 있다.** 그 함수가 mock 손잡이 여섯을 두 함수에
  꿰기 때문이고, 손잡이를 한 값으로 묶는 것은 이 slice 밖의 별 관심사다(하네스 API 를 쓰는 test 가
  넷이다). 다음에 이 하네스에 손잡이를 더하는 slice 가 그 묶음을 해야 한다.

## 8. 계약 범위에 대한 보고

- `config/quality/award-method-prefilter.properties` 신설 — 계약 갱신 ① 이 in_scope 로 명시했다.
- `app/src/test/kotlin/bidvector/archfixture/violating/app/RogueDetailFetchCaller.kt` **한 줄 수정** —
  in_scope 문면(`app/src/test/kotlin/bidvector/app/`) 밖이다. 조회 가치 술어의 서명이 늘어 이
  **위반 표본**이 컴파일되지 않으면 architecture 게이트의 음성 대조가 서지 않는다. 그 표본이 어기는
  것은 **부르는 자리**이지 인자가 아니므로 제도 축은 「묻지 않았다」로 두었다(게이트가 재는 축 불변).
- `gate-tests.properties` 의 추가 다섯 줄은 **사전순 삽입**이다 — `GateRegistration` 이 「등재 행이
  사전순이 아니다」를 거부하므로 블록 끝에 몰아 둘 수 없다. 모듈 키마다 연속된 자리에 들어간다.
- `ml-engine/src/**` 는 한 글자도 바꾸지 않았다(`git diff --name-only` 에 그 경로가 없다). 변이 대조로
  그 파일을 **잠시** 바꿔치운 뒤 되돌렸고, 되돌린 뒤 `git status --porcelain` 이 빈 출력임을 확인했다.
- **공유 파일 셋을 이 브랜치에서 고쳤다** — `docs/discovery/capability-map.md`(OPEN 여섯) ·
  `docs/runbook/m6-6g-real-collection.md`(새 키) · `milestone-16.md`(16A1 절 · 열린 물음). 근거는
  **이 PR 이 #214 보다 먼저 머지된다**는 팀장 지시(2026-11-29)이고, 내 문단만 더했다. 앞 라운드에
  미루었던 사유(16A 레인이 같은 파일을 편집 중)는 그 지시로 해소됐다.
- `reports/evidence/m16/16a1/scope.md` 의 `head_sha` 는 여전히 자리표시다(verifier r1 F-7) — 그 파일은
  계약이고 갱신은 팀장이 한다. 이 라운드에서 손대지 않았다.
