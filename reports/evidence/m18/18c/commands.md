# M18 / 18c — commands

**판정 SHA · 실측 HEAD**: 마지막 산출물 커밋(40자는 `rollback.md` 가 든다). 아래 종료 코드는 그
트리에서 쟀고, 그 뒤에 오는 커밋은 이 evidence 뿐이다.

운영 DB 접촉 **0** · 조달청 호출 **0** · 마이그레이션 **0** · push **0** · main 병합 **0**.
C0 조사 질의를 운영에 돌린 것은 **팀장**이고 레인은 버릴 컨테이너(이 저장소의 마이그레이션으로 세운
`postgres:16.4`, 레인 표지 `bv18c-`)에서만 쟀다 — 끝에 지웠다.

## acceptance (scope.md 의 `acceptance_commands` 전부)

Gradle 을 거치는 것은 빌드 래퍼를 지났다(`~/.local/bin/bv-build.sh …`). 판정은 **종료 코드**다.

| 명령 | exit | 핵심 결과 한 줄 |
| --- | --- | --- |
| `./tools/one-command-check.sh` | **0** | 마침 줄 「완료 — Kotlin 전건 + Python 전건 + web 전건 통과」 · `BUILD SUCCESSFUL in 46m 4s`. 단계 전수가 돌았다: Kotlin `check`·`qualityBaseline` · 다언어 중복 래칫 · Python S-1 ~ S-12 · web W-1 ~ W-13 |
| job `web` 의 명령 전부 | **0** | 그 스크립트의 W-1 ~ W-13 이 곧 그 job 의 명령이다(단계 13 개). 생성 타입은 **바이트 등식**(W-5 · 252717 bytes) · vitest 81 파일 통과(W-6) · 게이트 test 수집 확인(W-7) · 셸 스모크 39 · **여정 35 · flaky 0 · spec 12/12**(W-13) |
| job `container` 의 저장소 파일만 읽는 명령 **일곱** | **0** 전부 | **닿는다 — 측정했다**(D-17′). 아래 표가 명령별로 가른다 |
| job `container` 의 나머지(이미지 빌드 · 취약점 훑기 · compose 스택 · 실서버 교차) | — | **CI 에 넘겼다** — 사유는 아래 표 |

**전수 실행의 증거는 두 자리에 있다.**

- **판정 트리의 전건**: `check` 가 424 중 **85 실행 · 339 up-to-date** 이고 `:app:test` 가 그 안에서
  실행됐다. **모듈마다 전건 실행이 있다** — 리포트의 클래스 수와 마지막 실행 시각으로 셌다: `app` 167 ·
  `adapters` 248 · `workflow` 97 · `procurement` 40 · `decision` 31 · `shared-kernel` 9 · `strategy` 6 ·
  `bidding`·`settlement` 5 · `qualification` 3. `adapters` 의 그 실행 뒤에 온 커밋은 **evidence 문서
  하나**이고 Kotlin 입력이 아니다(`git log --since` 로 확인). `gateExecutionGate` 와 CPD presence
  게이트도 이 전건 안에서 돌았다.
- **수정 라운드 1 판정 SHA(`bf868c4ae`)의 CI 가 다섯 전부 SUCCESS 다** — `check` · `container` ·
  `web` · `ml-engine` · `mutation`. 러너는 캐시가 없어 **전수 실행**이고, 그 `container` 초록이
  D-17′ 가 닫은 가드의 종말 판정이다. 그 앞 SHA(`bb70d3325`)에서는 그 job 이 **FAILURE** 였고, 그
  실패가 「`container` 는 닿지 않는다」를 사실로 반증했다.

## 이 slice 가 전건에서 배운 두 가지 (사실)

- **`./tools/one-command-check.sh` 는 첫 빨강에서 멈춘다**(그 첫 단계에 `--continue` 가 없다). 한
  실행이 **47분 18초**를 쓰고 `:workflow:ktlintMainSourceSetCheck` 하나만 알렸고 그 뒤 task 와 job
  `web` 명령 전부가 미측정이었다. 그래서 긴 전건 앞에 값싼 정적 게이트를 `--continue` 로 먼저 돌렸다.
- **그 사전 점검 묶음에 `gateExecutionGate` 를 넣으면 전 모듈 test 전건이 끌려온다** — 그 task 가
  `test` 의 JUnit XML 출력 자리를 입력으로 받기 때문이다. 그래서 그 묶음도 **47분 43초**가 걸렸다.
  `gateRegistrationGate` 는 컴파일된 test 클래스만 보므로 싸다.

## 구판 RED (고치기 전 트리에서 붉다)

| 축 | 결과 |
| --- | --- |
| D-2 유효 차수 — test 셋을 먼저 쓰고 술어 없는 트리에서 돌렸다 | **3 실패**(14 중). `최고 차수가 취소면…` 은 `expected:<[…OTHER]> but was:<[…001/001, …OTHER]>` · `마침 줄의 계수도…` 은 `expected:<2> but was:<3>` |
| D-3 · D-9 · D-10′ · D-19 | 도메인 타입이 없으면 test 가 **컴파일되지 않는다**(타입 언어의 자리). 그래서 이 묶음의 RED 는 **변이**로 쟀다(아래 ②) — 구현 뒤 그 거동만 바꿔치운 트리에서 8 실패 |
| D-13 자르기 앞 정렬 | 같은 사유 — 변이 ③ 이 그 RED 다 |

## 변이 — 전부 **바꿔치우기**

변이 전 `git status --porcelain` 빈 출력(커밋된 트리)이었고, 변이마다 `git checkout --` 로 되돌린 뒤
빈 출력을 다시 확인했다.

| 변이 | 바꾼 것 | numstat | 결과 |
| --- | --- | --- | --- |
| ① 유효 차수 술어를 **늘 참인 술어로** | 후보 질의의 상관 `NOT EXISTS` → `AND true` | `1/5` | `JdbcCandidateSourceTest` **3 실패**(14 중) |
| ② 관측된 종류를 **늘 「묻지 않았다」로** | 저장소의 두 판정 자리 | `2/2` | `NoticeKindTransitionTest` **8 실패**(11 중). 남은 셋은 종류를 읽지 않아도 참인 것들이다(키 부재 · 같은 관측 무변경 · 가드 거부) |
| ③ 정렬을 **`take` 뒤로** | 제안 목록 use case 한 줄 | `1/1` | `ListSuggestionsUseCaseTest` **1 실패** — `expected:<20260201001> but was:<20260201003>`(상한 안의 최댓값이 나왔다) |

**주석만 고친 Kotlin 셋(D-5)의 거동 0** — `javap -c` 세 클래스 전부 동일 · 통제군 `javap -l` 은
**둘이 다르다**(재컴파일 실측). 셋째(`ActiveBidCapacityKt`)는 편집이 줄 수를 바꾸지 않아 `-l` 도 같아
그 클래스는 「바뀐 줄이 전부 주석」으로 읽는다 — 세 파일 모두 **비주석 변경 0 건**(`git diff -U0` 의
변경 줄을 주석 꼴로 걸러 세었다).

## 가드 충돌의 실측 (계약 갱신 ② 의 근거)

버릴 컨테이너에서 탐침 셋. 상태 축과 금액·하한율 축에 같은 신선도 가드가 서 있고 **한 관측의 키는
하나**라, 두 문장이 각각 키 변경을 요구하면 둘째가 선다.

| 탐침 | 결과 |
| --- | --- |
| ① 같은 키로 상태만 바꾼다 | 가드가 거부(「상태 축 변경은 새 관측을 동반해야 한다」) |
| ② 새 키로 상태를 바꾼다 | 통과(판 번호 증가) |
| ③ ② 뒤 **같은 키**로 하한율을 바꾼다 | 가드가 거부 — **핵심 충돌** |

그래서 갱신 경로의 상태는 **한 문장**에서 쓴다(D-10′). 그 거부 자체는 `NoticeKindTransitionTest` 의
한 test 가 실 DB 에서 다시 잰다(운영 경로에 그 쓰기가 없으므로 직접 SQL 로).

## 값 획득 축 — 「경계로 처리하는 행」

계약이 재라고 한 수: **main 코드에서 수집 명령의 새 슬롯에 값을 싣는 자리 = 1**(정규화 하나).
읽는 자리는 **2**(저장소의 삽입·갱신 경로). 둘 다 `grep` 전수로 셌다.

## C0 — 운영 실측에서 뽑은 줄

팀장이 읽기 통로로 돌린 출력 파일에서 **명령으로** 뽑는다(손으로 옮기지 않는다). 재현 명령:

```bash
O=_workspace/m18-18c/02_c0-output.txt
grep -E '^(A\.|B\.|E\.|F\.)' "$O"                      # 모집단 · 유효 차수 · 취소 보조 계수 · 한계
grep -E '^D\.value\.ntceKindNm\.' "$O"                 # 공고 종류의 값 분포(D-3 의 입력)
KEYS='ntceKindNm|reNtceYn|cnstrtsiteRgnNm|bidPrtcptLmtYn|rgnLmtBidLocplcJdgmBssNm|bidNtceUrl|bidNtceDtlUrl|ntceSpecDocUrl1|ntceDscrptYn|dcmtgOprtnDt|dcmtgOprtnPlce|sptDscrptDocUrl1|bidGrntymnyPaymntYn|cntrctCnclsMthdNm|bidMethdNm'
grep -E "^C\.key\.P1\.($KEYS)\|" "$O"                  # D-1 ② 일곱 부류의 키(18D 가 이어 쓴다)
```

이 slice 의 결정이 선 수(그 출력 그대로):

| 줄 | 값 | 무엇 |
| --- | --- | --- |
| `A.candidates` | 9276 | 열린 후보 행(출하 후보 질의가 내는 수) |
| `B.drop_by_collected_top` | 785 | D-2 가 줄이는 후보 행 |
| `B.candidates_after` | 8491 | D-2 뒤 남는 후보 행 |
| `B.numbers_emptied` | 4 | 목록에서 사라지는 공고번호 — 사유는 전부 「최고 차수의 마감 지남」 |
| `B.multi_round_numbers` | 710 | 후보 안에서 차수가 둘 이상인 공고번호 |
| `D.value.ntceKindNm` 취소공고 | 453(최고 차수 453) | **D-2 가 하나도 덮지 못한다** — D-3 이 서야 하는 근거 |
| `E.title_cancel_prefix` | 3 | 제목 접두로 알아볼 수 있던 취소 — 453 의 백분의 일에도 못 미친다(제목 판정 금지의 근거) |
| `C.key.P1.ntceKindNm` | 9276/9276 · 서로 다른 값 4 | 후보 **전건**에 실려 있다 |
| `§G` 실행 계획 | PK 의 `Index Only Scan` 을 쓰는 `Nested Loop Anti Join` | D-2 술어의 운영 계획 — **목록 질의 꼴의 것**이다(cr r1 LOW-5 가 그 단수 표현을 좁혔다). 계수 꼴의 운영 계획은 **미측정**이고, 그 `EXPLAIN` 을 §G 에 더해 다음 census 가 낸다 |

## 그 밖의 실측 명령

| 명령 | exit | 한 줄 |
| --- | --- | --- |
| `python3 tools/duplication-ratchet.py` | 0 | 한도 상향 **0** — 이 slice 가 늘린 짝 둘을 양쪽에서 걷어 원래 수로 돌렸다. 수정 라운드 뒤에도 그대로다(`workflow` 37/37 · `procurement` 10/10 · 셸 5/5 · web 0/0) |
| `./gradlew --continue <정적 게이트 묶음>` | 0(고친 뒤) | 크기·스타일·허용 목록·중복을 전건 앞에서 한 번에 봤다. Python pytest 1762 통과는 전건 안의 S-5 다 |
| 조사 질의 — 버릴 컨테이너 + 조사 역할 | 0 | 심은 행 71 에서 기대 = 실제. 음성 대조: 취소 최고 차수 한 행을 지우면 `drop_by_collected_top` 2→1 · `numbers_emptied` 1→0. 그 역할은 공고 표에 쓰지 못한다(권한 거절) |
| C0 경량화 앞·뒤 대조 | 0 | 같은 입력에서 `diff` 가 **실행 시각 한 줄**만 냈다(78줄 · 표지 집합 동일) |

## job `container` — 어느 명령을 돌렸고 어느 것을 넘겼는가 (D-17′)

판정은 열거가 아니라 **종료 코드**다. 이 slice 가 그 job 에 넣는 입력은 **runbook §14.7b** 하나이고,
그것을 읽는 명령은 가드·예약 감시·밖의 감시 술어 **셋**이다 — 저장소 전수로 그 runbook 을 **언급하는**
스크립트가 다섯이고, 파일을 **실제로 읽는** 것은 그 셋이다(나머지 둘은 주석에서 이름만 댄다).

| 명령 | exit | 한 줄 |
| --- | --- | --- |
| `./tools/prod-guards-check.sh` (S-27d) | **0** | 통과 **1981**(병합 **전** 라운드의 측정) · 어긋남 **0**. 고치기 전에는 exit 1 · 어긋남 2 였다 — 그 재현이 HIGH-1 의 근거다. **전경 실행**이다(`nohup`·배경은 HUP 가드 축을 뒤집어 다른 BAD 묶음을 낸다) |
| `./tools/pulse-workflow-check.sh` (S-20z3) | **0** | 정본 구조 등식 · 임계 등식 · 변이 음성 대조. **runbook 을 읽는 둘째 명령** |
| `./tools/pulse-check-guard.sh` (S-20z4) | **0** | 경우 44(기대 44) 전부 등식. **runbook 을 읽는 셋째 명령** |
| `./tools/workflow-step-refs-check.sh .github/workflows` (S-20z) | **0** | 매달린 `steps.<id>` 0 |
| `./tools/workflow-action-pins-check.sh .github/workflows` (S-20z2) | **0** | `uses` 전부 commit SHA |
| `./tools/prod-env-keys-check.sh` (S-27) | **0** | 템플릿 == compose 세 파일 |
| `./tools/prod-alert-check.sh` (S-27e) | **0** | 전건 통과 |

**넘긴 것과 그 사유.** 이미지 빌드 넷 · 이미지 위생 넷 · pip↔lock · 취약점 훑기 넷 · SBOM · compose
스택 기동·스모크·리허설·정리 · 실 Kotlin↔컨테이너 교차 · 로컬 패키징 스모크 · proxy·host nginx 등식
· 조사 통로 역할 점검. 사유는 둘이다. ① **무겁다**(이미지 넷 빌드 + 취약점 훑기). ② **레인의 제약에
걸린다** — 그 명령들은 내 표지가 아닌 컨테이너·볼륨을 만들고 `down -v` 로 지운다. 이 호스트에는 운영
스택이 떠 있고 레인은 자기 표지의 컨테이너만 만진다. 그 축을 보는 자리는 **판정 SHA 의 CI** 다.

**그 넘김이 가리는 것.** 앱 이미지의 Kotlin 은 바뀌지만 그 job 의 스모크가 보는 축(준비 상태 · 인증
경계 · health 격리 · 수집 꺼짐)에 이 slice 의 새 표면은 **선택 질의 매개변수 하나**이고, 무인증
요청은 질의를 읽기 전에 401 이다(그 단언은 `check` 안에 있다). 앱 배포물 빌드는 `web` job 의 W-12
와 **같은 명령**이라 전건이 이미 돌린다.

## 수정 라운드 1 (cr r1 `request_changes`) — 2026-12-09

판정 전문은 PR 코멘트가 정본이고, 처분 표는 `_workspace/m18-18c/04_fix-r1-report.md` 가 든다. 여기는
**명령과 수**만 적는다.

| 명령 | exit | 한 줄 |
| --- | --- | --- |
| `./tools/prod-guards-check.sh` (고치기 **전**) | **1** | 통과 1979 · 어긋남 **2** — CI 의 `container` 실패를 전경 실행으로 재현했다 |
| `./tools/prod-guards-check.sh` (고친 **뒤**) | **0** | 통과 **1981**(병합 **전** 라운드의 측정) · 어긋남 **0** · allowlist 변경 **0** |
| `container` 의 저장소 파일만 읽는 나머지 여섯 | **0** 전부 | 위 「job `container`」 절의 표 |
| §G 의 두 `EXPLAIN`(버릴 컨테이너 · 질의 파일에서 뽑아) | **0** | 감싸개를 뺀 **조인 하위 계획 노드 열이 동일**. 전략은 통계 의존 — 심은 3000 행은 두 꼴 모두 `Hash Anti Join` |

**HIGH-1 의 원인은 등재 누락이 아니라 중복이었다.** 그 줄은 두 allowlist 에 **이미** 있었고(각 1),
runbook 코드 블록에 **두 번** 서 있었다(§14.7 · 이 slice 의 §14.7b). 그 가드의 집합 등식은 `comm`
으로 서서 다중집합에 민감하므로 복사본 하나가 「새로 생긴 줄」로 났다. 같은 줄을 한 번 더 등재하면
초록이 되지만 그것은 다중집합 기벽을 등재본에 새기는 일이라, **복사를 걷고 참조로** 고쳤다(그 절의
산문이 이미 「§14.7 과 같은 명령이고 창만 다르다」고 적고 있었다). 고친 뒤 코드 블록 횟수 **1**.

| 명령 | exit | 한 줄 |
| --- | --- | --- |
| 수정 라운드의 전건 `./tools/one-command-check.sh` | **0** | `BUILD SUCCESSFUL in 46m 43s` · 433 중 156 실행. Kotlin 이 바뀌었으므로 test 가 실제로 돌았다(위 「전수 실행의 증거」) |
| 표적 재검증 `:workflow:ktlintCheck :app:ktlintCheck :app:test --tests '…FloorTrustGateTest'` | **0** | `BUILD SUCCESSFUL in 35s`. **표적이 비지 않았다** — 리포트 XML 로 `tests=11 failures=0 errors=0` 확인 |
| 정적 게이트 묶음 `--continue` | 1 → 고친 뒤 표적 0 | `Build completed with 3 failures`. `:app:test` 의 실패는 **둘**이고(1358 중 2) `at` 줄 전수로 전부 `FloorTrustGateTest` 의 ⓑ·ⓑ′ 였다 — 다른 클래스 0 |

**사전 점검 묶음은 `gateRegistrationGate` 도 빼야 값싸다**(`--dry-run` 실측). 그 task 가 모듈 열의
`:<모듈>:test` 를 계획으로 끌어온다 — 그 하나를 빼면 계획의 test task 가 **10 → 0** 이다. 그래서
`gateExecutionGate` 없이 돌린 이 라운드의 「값싼」 묶음도 48분 40초가 걸렸다. 빠지는 대가는 새 test
클래스 등재 누락을 사전에 못 잡는 것이고, 이 라운드의 새 test 클래스는 **0** 이다.

**이 라운드의 새 public 표면 0.** 더한 선언은 처분 enum 의 파생 술어 하나, 슬롯 계수의 칸 하나,
`app` 모듈 `internal` 전처리 하나다. HTTP 표면·응답 칸·쓰기 표면 **0**.

## 수정 라운드 2 (cr r2 `approve` 뒤의 장부·문면 정리) — 2026-12-09

| 명령 | exit | 한 줄 |
| --- | --- | --- |
| `./tools/prod-guards-check.sh`(§14.7b 를 두 블록으로 가른 뒤, 전경) | **0** | 통과 **1981** · 어긋남 **0** — 줄 집합을 건드리지 않았다(세 경로 가족을 담은 코드 블록 줄 수 불변) |
| 바뀐 test 셋 표적(`SuggestionEndpointTest` · `FloorTrustGateTest` · `NoticeKindTransitionTest`) | **0** | `BUILD SUCCESSFUL in 45s` · 세 클래스 모두 **11/11** · 실패·오류 0(리포트 XML 로 표적이 비지 않음을 확인) |
| 값싼 정적 묶음 `--continue`(`--dry-run` 으로 계획에 test 0 을 먼저 확인) | **0** | `BUILD SUCCESSFUL in 22s` · 계획 237 task · **test task 0**. `gateExecutionGate`·`gateRegistrationGate` 를 둘 다 뺀 묶음이 처음으로 분 단위 아래로 내려왔다 |

**전건이 한 번 붉었고 원인은 코드가 아니었다 — 낡은 CPD 리포트다(로컬 전용).** `:app:cpdReportPresenceGate`
가 「리포트가 잴 소스보다 낡았다」로 섰다(6분 19초 · 그 뒤 task 미측정). 변이 ④ 를 되돌린 `git checkout --`
가 소스의 mtime 을 올렸고, `cpdCheck` 는 **내용 해시**로 UP-TO-DATE 라 리포트를 다시 내지 않았다 —
mtime 을 비교하는 presence 게이트만 그 차이를 본다. `:app:cpdCheck --rerun` · `:app:cpdCheckObserved --rerun`
(각 task 에 따로 — `--rerun` 은 앞 task 에만 붙는다) 뒤 그 게이트 둘이 **exit 0** 이고, 다시 난 리포트의
**크기가 앞과 같다**(중복 내용이 바뀌지 않았다는 증인). 중복 래칫도 전 축이 한도와 같다 — **상향 0**.
CI 는 깨끗한 러너에서 돌아 이 함정에 걸리지 않는다.

**변이 ④ — LOW-c 가 닫은 경계를 직접 쟀다.** 하위 타입 하나를 400 목록에서 **404 목록으로 옮겼다**
(바꿔치우기 · numstat `1/1`). 앞 판의 등식은 이 변이에서 **초록이었다**(처리기 전부의 합집합을 봤다).
좁힌 뒤에는 **그 등식이 붉는다** — `SuggestionEndpointTest` 11 중 **4 실패**(등식 하나 + 거동 셋).
변이 전 `git status --porcelain` 빈 출력을 확인했고(evidence 변경은 `stash` 로 치웠다) 변이를
`git checkout --` 로 되돌린 뒤 다시 빈 출력을 확인했다.

## 가드 통과 수는 라운드마다 다르다 (vr L-4)

`prod-guards-check.sh` 의 **통과 수**는 그 스크립트가 든 사례 수이고, main 을 따라잡을 때마다 남의
PR 이 사례를 들여 **올라간다**. 그래서 이 문서의 수는 **어느 라운드에서 쟀는지와 함께** 읽는다 —
어긋남 0 만이 라운드를 건너 같은 뜻이다.

| 라운드 | 통과 | 어긋남 |
| --- | --- | --- |
| 수정 라운드 1·2(병합 전) | 1981 | **0** |
| main 병합 ①(`a249f3c35` — #248 이 그 스크립트를 넓혔다) | 1989 | **0** |
| main 병합 ②(`38e76272c`) · 이 head | **1989** | **0** |

## 마지막 라운드 (vr ready-for-review 의 medium 둘 · 장부 넷) — 2026-12-11

| 명령 | exit | 한 줄 |
| --- | --- | --- |
| 새 test 둘 통제군(`--rerun` · task 마다) | **0** | `BUILD SUCCESSFUL in 36s` · 두 클래스 **12/12** · 리포트 타임스탬프가 이 실행의 것(캐시 적중 아님) |
| **변이 M14** — 컨트롤러가 검증만 하고 늘 기본 순서를 넘긴다(`1/1`) | **1** | `SuggestionEndpointTest` 12 중 **1 실패**, 그 하나가 **새 끝점 test** 다 — 제 사유로 붉다 |
| **변이 M04** — 「이미 그 상태」 판정을 늘 참으로(`1/1`) | **1** | `NoticeKindTransitionTest` 12 중 **1 실패**, 그 하나가 **새 실 DB test** 다 — 제 사유로 붉다 |
| `./tools/prod-guards-check.sh`(전경) | **0** | 통과 **1989** · 어긋남 **0** |

변이는 둘 다 **바꿔치우기**이고(넣은 직후 `git diff --numstat` 으로 `1/1` 확인) 커밋된 트리 위에서
넣었다 — 변이 전후로 `git status --porcelain` 빈 출력을 확인했고 `git checkout --` 로 되돌렸다.
**각 변이가 새 test 를 정확히 하나씩만 붉힌다** — 다른 test 가 함께 붉으면 그 test 가 재는 축이
무엇인지 흐려지는데, 그런 일이 없었다.

**`container` 의 이미지·compose 축은 이 라운드에서도 돌리지 않았다.** 공유 `:local` 태그와 고정
포트를 쓰는 `local-tls-*` 는 다른 레인이 쓰고 있어 건드리지 않았다 — 그 축의 정본은 PR CI 다.

## main 따라잡기 ③ 과 D-25 — 2026-12-11

**따라잡은 것**: 고정 main `52e1999af`(외부 CVE 처방 · 구조 test 의 javap 한 번 읽기). 그 둘이 들인
**13 경로**와 이 slice 의 **75 경로**의 교집합이 `comm -12` **빈 출력**이다 — 레인이 직접 쟀다.
충돌 0 · 부모 둘 · 양방향 조상 참. **접힘 없음**을 두 축으로 봤다: numstat 합이 정확히 맞고
(파일 75+13=**88** · 추가 2996+608=**3604** · 삭제 263+10=**273**), 남의 표지가 병합본에 그대로다
(압축 모듈 판이 새 판 · 구조 test 의 전수 읽기 상수 1 — 앞 원천에는 0 이었다).

**D-25 는 설명만 고쳤다.** 판정 SHA 이후 `*/src/*` 변경 파일은 셋인데 둘은 **병합이 들고 온 것**이고,
남는 하나(끝점 test)의 변경 줄은 **주석·빈 줄 10 · 비주석 0** 이다. 기계로 센 수다.

**앞 전건이 한 번 선 것은 코드 탓이 아니다.** 변이 실측 뒤 전건이 `:app:cpdReportPresenceGate` 에서
멈췄다 — 변이의 되돌림이 소스의 시각만 올려 `cpdCheck` 가 UP-TO-DATE 로 건너뛰고 리포트가 낡은
것으로 읽혔다(로컬 전용 · 깨끗한 러너에는 없다). 이 head 의 전건은 그 리포트를 **먼저 다시 만들고**
돌린다. **이 head 의 acceptance 정본은 PR 의 CI** 다.
