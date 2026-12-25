# 19E-0 — 착수 실측 조사 질의: 실행한 명령과 결과

착수 base: `78358ddc5b3e05300bbe8886c577ac59b3504e10` · 이 slice 의 커밋 집합은 range 가 아니라 **in_scope 경로의
변경**이다(scope.md 의 목록).

운영에 닿지 않았다 — 운영 DB · 운영 컨테이너 · 운영 env 파일을 읽지 않았고 `tools/census/run-readonly.sh` 를
돌리지 않았다. 질의는 Testcontainers 의 DB 에서만 돌았다. 조달청 호출 0. 운영 읽기는 머지 뒤 팀장이 한다(K-8).

## 착수 실측 — 질의가 서는 전제

- `notice.created_at` 이 「처음 수집된 시각」인가: 공고의 삽입문(`Sql.INSERT_NOTICE`)이 그 칸을 열거하지 않고
  (서버 기본값), 갱신문(`Sql.UPDATE_NOTICE`)도 그 칸을 쓰지 않으며, `notice` 에는 `ON CONFLICT DO UPDATE` 도
  그 칸을 건드리는 트리거도 없다(V2 의 가드 셋은 금액 · 하한율 · 상태 축만 본다). 요건 헤더의 upsert
  (`RequirementSql`)도 `status` · `updated_at` 만 다시 쓴다. **전제가 선다 — 멈추지 않았다.**
- 읽기 역할이 `operator_strategy` 를 읽는가: `tools/census/readonly-role.sql` 이 공개 스키마의 표 전부에
  `SELECT` 를 주고 빼는 것은 계정 · 세션의 비밀 칸 셋뿐이다. **읽는다 — 멈추지 않았다.**
- 저장된 전략의 꼴을 SQL 로 옮길 수 있는가: 다섯 축이 `TEXT[] NOT NULL` 이고 예산 한계는 원화 칸의 NULL
  여부로 서며, 읽기 경로가 값에 더 거는 정규화는 빈 낱말 걷어내기뿐이다. **옮겼다 — 멈추지 않았다.**

## RED (질의 뼈대 — 절 표지 하나만 내는 판)

- cmd: `./gradlew --no-daemon :adapters:test --tests '…RequirementPassSetCensusTest' --tests '…RequirementPassSetStrategyParityTest'`
- exit: 1
- 핵심 결과: `10 tests completed, 10 failed` — 실패 문면이 전부 실제 출력에 묶여 있었다(「조사 질의 결과에
  B.strategy_accounts 줄이 없다 — 나온 줄: [A.asof]」 꼴). 단언이 질의를 보지 않고 서는 세계가 아니다.

## GREEN (전건 질의)

- cmd: `./gradlew --no-daemon :adapters:test --tests 'bidvector.adapters.evaluation.RequirementPassSet*'`
- exit: 0
- 핵심 결과: test 결과 XML 둘의 `failures="0"` — 단언 전부 통과(수는 그 XML 의 `tests=` 가 정본이다)

## 게이트

| cmd | exit | 핵심 결과 |
|---|---|---|
| `./gradlew --no-daemon :adapters:ktlintCheck :adapters:detekt leakPatternGate sizeGate unusedImportGate` | 0 | 첫 판은 ktlint 가 둘을 짚어 붉었고(사슬 줄바꿈 · 본문 첫 줄), 고친 뒤 초록 |
| `./gradlew --no-daemon leakPatternGate --rerun` | 0 | 강제 실행(UP-TO-DATE 아닌 실제 실행)에서도 초록 — 스캔 어휘는 `config/quality/leak-patterns.txt` 참조형 |
| `./gradlew --no-daemon cpdCheckObserved :adapters:cpdCheckObserved --rerun` + `python3 tools/duplication-ratchet.py` | 0 · 0 | `Kotlin test CPD adapters: 148 / 허용 148` — 한도를 올리지 않았다(새 test 셋이 더한 쌍 0 · 공유 도우미에 길을 더한 뒤에도 그대로) |
| `grep -rniE -f config/quality/leak-patterns.txt <in_scope 경로들>` | 1 | 매치 없음 = 통과(참조형 — 어휘를 이 문서에 축어로 적지 않는다) |
| `./gradlew --no-daemon leakPatternGate --rerun` (evidence 를 스테이징한 뒤) | 0 | 이 라운드의 evidence 두 파일을 포함한 강제 실행 |

전건 `check` 는 CI 가 증인이다. 등재 게이트(`gateRegistrationGate`)는 계획에 전 모듈 `:test` 가 들어 로컬에서
돌리지 않았다 — `--dry-run` 으로 게이트 묶음의 계획에 `:test` 가 없음을 먼저 확인한 뒤 위 묶음만 돌렸다.
**마지막 HEAD 의 게이트 결과 정본은 이 표가 아니라 verifier 와 PR 의 조치 코멘트**다 — 이 표에 그 줄을 적으려면
커밋이 하나 더 필요하고 그 커밋이 다시 같은 줄을 요구한다.

## 변이 실측 (G-8)

버릴 clone(저장소 밖)에서 질의 파일 하나만 **바꿔치우고** 표적 test 묶음을 돌렸다. 변이마다 적용 직후
`git diff --numstat` 으로 줄이 실제로 바뀐 것을 확인했고(「바뀐 줄」 칸), 통제군은 변이 없이 **실제로 실행**했다
(테스트 task 바로 뒤 `--rerun` · Gradle 상태 줄에 접미 없음 = 실행). 종료 코드 1 = 그 변이를 그물이 잡았다.

| 변이 | 바뀐 줄(+/-) | 종료 코드 |
|---|---|---|
| 통제군(변이 없음) | 0/0 | 0 |
| 축과 칸의 짝 열둘 — 하나씩 뺀다(`cat` 넷 · `kw` 셋 · `reg` 다섯) | 1/7 | 1 (열둘 전부) |
| 「비었다」의 항 일곱 — 하나씩 뺀다(다섯 축 · 예산 한계 둘) | 0/1 · 1/2 | 1 (일곱 전부) |
| 전략 축 `in_collect` 의 창 상한 제거 | 1/1 | 1 |
| 전략 축 `in_collect` 의 마감 하한 제거 | 1/1 | 1 |
| 전략 축 `in_eval` 을 참으로 | 1/1 | 1 |
| 감시 낱말을 설명 칸에 이어 붙이기 | 1/1 | 1 |
| 계정의 로그인 이름을 설명 칸에 이어 붙이기 | 1/1 | 1 |
| 서수를 계정 키로 | 1/1 | 1 |
| 분석 예산 조건 뒤집기 | 1/1 | 1 |
| 접기 탐침을 상수 1 로 | 1/1 | 1 |

마지막 줄은 **한 번 초록이었다**(그물의 범위 앵커가 머리글의 산문에 걸려 질의 거의 전부를 집었다). 앞 끝과
뒤 끝을 함께 단언하도록 고친 뒤 붉어졌고, 통제군도 그 HEAD 에서 다시 돌려 초록을 확인했다.

## 되돌리기 실측

`rollback.md` 가 정본이다 — 실측 HEAD · 복원 원천과 단언 둘 · 기계 산출 목록 · ①~⑥ 의 결과가 거기 있다.
되돌린 트리에서 CI 와 같은 묶음(`check`)이 exit 0 이었다.

## clean-tree 게이트 (in_scope 경로 개별 인자)

- cmd: `git status --porcelain -- <in_scope 경로들>`
- exit: 0 · 빈 출력
- 양성 대조 1 회: 질의 파일 끝에 줄바꿈 한 글자를 붙이자 그 파일 한 줄이 나왔고, `truncate` 로 원래 크기로
  되돌리자 다시 빈 출력이 됐다(비파괴 절삭 — `checkout --` 를 쓰지 않았다).

## 알려진 제한

- **읽기 역할이라는 것을 이 slice 의 test 가 따로 재지 않는다.** 공유 도우미가 역할을 바꿔 돌리고 그 접속에서
  주체를 확인하지만, 「다른 역할로 돌리면 붉는가」를 재는 자리는 그 도우미의 형제 test 다(이 slice 는 그
  거동과 시그니처를 바꾸지 않았다 — 세 칸을 읽는 길을 곁에 더했을 뿐이다).
- **설명 칸의 닫힘은 두 검사가 나눠 진다.** 식으로 이어 붙인 값은 질의 파일의 리터럴 집합 밖이라 붉고,
  리터럴로 적은 값은 파일 문면 검사에 걸린다. 앞 판이 적었던 「그 길은 리터럴뿐이라 파일 검사가 닫는다」는
  **틀린 문장이었다** — 두 칸만 읽던 그 판에서는 식으로 이어 붙인 값이 어느 검사에도 걸리지 않았다.
- **접기 판정이 DB 의 `lower()` 에 기댄다.** 그 함수는 collation 의 것이라 `C`·`POSIX` 에서는 비-ASCII 를 한
  글자도 내리지 않고, 그러면 근사가 **출하보다 좁아진다**(절이 늘어 통과가 준다). 숨은 전제로 두지 않고
  `A.fold_probe` 로 값을 함께 내며, test 는 그 값이 1 인 것과 그 절이 상수가 아닌 것을 함께 본다. 다만 이
  저장소의 test DB 한 종류에서만 쟀다 — 운영 DB 의 collation 은 그 줄로 읽는다.
- **전략이 바뀌는 계정과 평가가 건너뛰는 계정을 가리지 못한다** — 계약이 근사로 둔 자리 그대로다.
- **분석 예산이 든 계정의 평가 run 은 좁히지 않고 훑는다.** 질의는 그 수(`B.budget_run_accounts`)를 낼 뿐,
  그 계정의 통과 수를 예산으로 깎지 않는다 — 0 이 아닌 읽기에서 E 절을 평가 마침 줄과 나란히 읽지 않는다.
- **오후 평가 시각은 등록부에서 유도한다.** 「요건 수집 시각 뒤의 첫 평가 시각」이 질의가 든 시각과 같은지를
  test 가 맞대므로, 수집이 평가보다 앞으로 옮겨지면 그 등식이 붉는다. 그 전제(수집이 하루 한 번 아침 평가
  뒤 · 오후 평가 앞)는 **손 실행이 낀 날에는 서지 않는다** — 머리글의 근사 자리다.
- 유입과 마감은 날을 두고 봐야 서므로 운영 읽기 한 번으로 모자랄 수 있다(K-8 이 그 사실을 적는다).
- **하네스와 DB 의 시계가 자정을 사이에 두면** 날 표지가 하루 밀린다. 그때는 기대값 어긋남이 아니라 사유를
  든 실패로 끝난다(기준 시각의 날을 먼저 맞댄다).
