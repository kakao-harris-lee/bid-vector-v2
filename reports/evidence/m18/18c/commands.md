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
| `./tools/one-command-check.sh` | **0** | 마침 줄 「완료 — Kotlin 전건 + Python 전건 + web 전건 통과」. 단계 전수가 돌았다: Kotlin `check`·`qualityBaseline` · 다언어 중복 래칫 · Python S-1 ~ S-12 · web W-1 ~ W-13 |
| job `web` 의 명령 전부 | **0** | 그 스크립트의 W-1 ~ W-13 이 곧 그 job 의 명령이다. 생성 타입은 **바이트 등식**(W-5) · vitest 81 파일 통과(W-6) · 게이트 test 수집 확인(W-7) · 셸 스모크 39 · **여정 35 · flaky 0 · spec 12/12**(W-13) |
| job `container` | — | **닿지 않는다**(`checklist.md` 의 D-17 근거) |

**이 전건은 증분 실행이다.** 판정 트리의 `check` 는 424 중 **36 을 실행하고 388 을 up-to-date 로
재사용**했다. 재사용된 test task 의 마지막 실행은 **Kotlin 입력이 바이트로 같은** 트리에서 났다 —
그 뒤의 유일한 변경이 `web/src/api/queries.ts` 되돌림이고, 그 앞 커밋의 Kotlin 변경은 ktlint 꼴
(공백·체인)이라 ABI 가 움직이지 않았다(그래서 Gradle 이 컴파일을 건너뛰었다). **전수 실행의 정본은
판정 SHA 에서 도는 CI** 이고 이 문서는 그 자리에 로컬 수를 적지 않는다.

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
| `§G` 실행 계획 | PK 의 `Index Only Scan` 을 쓰는 `Nested Loop Anti Join` | D-2 술어의 운영 계획 |

## 그 밖의 실측 명령

| 명령 | exit | 한 줄 |
| --- | --- | --- |
| `python3 tools/duplication-ratchet.py` | 0 | 한도 상향 **0** — 이 slice 가 늘린 짝 둘을 양쪽에서 걷어 원래 수로 돌렸다 |
| `./gradlew --continue <정적 게이트 묶음>` | 0(고친 뒤) | 크기·스타일·허용 목록·중복을 전건 앞에서 한 번에 봤다 |
| 조사 질의 — 버릴 컨테이너 + 조사 역할 | 0 | 심은 행 71 에서 기대 = 실제. 음성 대조: 취소 최고 차수 한 행을 지우면 `drop_by_collected_top` 2→1 · `numbers_emptied` 1→0. 그 역할은 공고 표에 쓰지 못한다(권한 거절) |
| C0 경량화 앞·뒤 대조 | 0 | 같은 입력에서 `diff` 가 **실행 시각 한 줄**만 냈다(78줄 · 표지 집합 동일) |
