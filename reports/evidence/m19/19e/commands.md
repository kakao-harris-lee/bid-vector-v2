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

- cmd: 위와 같은 명령
- exit: 0
- 핵심 결과: `tests="6" … failures="0"` · `tests="4" … failures="0"` (test 결과 XML 둘) — 열 단언 전부 통과

## 게이트

| cmd | exit | 핵심 결과 |
|---|---|---|
| `./gradlew --no-daemon :adapters:ktlintCheck :adapters:detekt leakPatternGate sizeGate unusedImportGate` | 0 | 첫 판은 ktlint 가 둘을 짚어 붉었고(사슬 줄바꿈 · 본문 첫 줄), 고친 뒤 초록 |
| `./gradlew --no-daemon leakPatternGate --rerun` | 0 | 강제 실행(UP-TO-DATE 아닌 실제 실행)에서도 초록 — 스캔 어휘는 `config/quality/leak-patterns.txt` 참조형 |
| `./gradlew --no-daemon cpdCheckObserved :adapters:cpdCheckObserved --rerun` + `python3 tools/duplication-ratchet.py` | 0 · 0 | `Kotlin test CPD adapters: 148 / 허용 148` — 한도를 올리지 않았다(새 test 셋이 더한 쌍 0) |

전건 `check` 는 CI 가 증인이다. 등재 게이트(`gateRegistrationGate`)는 계획에 전 모듈 `:test` 가 들어 로컬에서
돌리지 않았다 — `--dry-run` 으로 게이트 묶음의 계획에 `:test` 가 없음을 먼저 확인한 뒤 위 묶음만 돌렸다.

## clean-tree 게이트 (in_scope 경로 개별 인자)

- cmd: `git status --porcelain -- <in_scope 경로들>`
- exit: 0 · 빈 출력
- 양성 대조 1 회: 질의 파일 끝에 줄바꿈 한 글자를 붙이자 그 파일 한 줄이 나왔고, `truncate` 로 원래 크기로
  되돌리자 다시 빈 출력이 됐다(비파괴 절삭 — `checkout --` 를 쓰지 않았다).

## 알려진 제한

- **읽기 역할이라는 것을 이 slice 의 test 가 따로 재지 않는다.** 공유 도우미가 역할을 바꿔 돌리지만, 그 도우미를
  고치지 않고 「다른 역할로 돌리면 붉는가」를 잴 자리가 없다(그 파일은 이 slice 의 in_scope 가 아니다).
- **셋째 칸(설명)을 단언이 읽지 못한다.** 공유 도우미는 두 칸만 읽는다. 그래서 K-7 은 키 · 값과 **질의 파일의
  문면**을 함께 본다 — 값이 설명 칸으로 가는 길은 리터럴뿐이고 그것을 파일 검사가 닫는다.
- **접기가 갈릴 수 있는 글자의 판정이 DB 의 소문자화다.** 켈빈 기호 표본 하나로 JVM 쪽과 같은 쪽에 섬을
  확인했지만, 전수가 아니다(머리말의 근사 자리).
- **전략이 바뀌는 계정과 평가가 건너뛰는 계정을 가리지 못한다** — 계약이 근사로 둔 자리 그대로다.
- **예산 한계만 있는 전략**은 감시 규칙이 있으되 내릴 축이 없어 전건이다. 그 갈래를 빠뜨리면 근사가 출하보다
  좁아지므로(0 으로 센다) 씨앗과 단언을 따로 두었다 — 등식만으로는 양쪽이 함께 0 일 때 공허해진다.
- 유입과 마감은 날을 두고 봐야 서므로 운영 읽기 한 번으로 모자랄 수 있다(K-8 이 그 사실을 적는다).
