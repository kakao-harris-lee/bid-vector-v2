# M17 / 17B — 후보 질의를 좁힌다 (`OPEN-M15-CANDIDATE-QUERY-SCOPE`)

```yaml
milestone: M17
slice: 17b-candidate-query-scope
base_sha: 5d9ad8ca1   # main, PR #224(17F) 머지 커밋
head_sha: <리뷰 요청 시점에 기입>
in_scope:
  - adapters/src/main/kotlin/bidvector/adapters/evaluation/   # JdbcCandidateSource · 좁힌 질의의 조립
  - adapters/src/main/kotlin/bidvector/adapters/persistence/Sql.kt
  - adapters/src/test/kotlin/bidvector/adapters/evaluation/
  - adapters/src/test/kotlin/bidvector/adapters/e2e/           # 조립이 바뀌면
  - workflow/src/main/kotlin/bidvector/workflow/evaluation/    # CandidateSourcePort 시그니처가 바뀌면
  - workflow/src/main/kotlin/bidvector/workflow/suggestion/    # 같은 port 의 둘째 소비자
  - workflow/src/test/kotlin/bidvector/workflow/
  - app/src/main/kotlin/bidvector/app/wiring/EvaluationWiring.kt
  - app/src/test/kotlin/bidvector/app/                         # 배선·architecture 등재가 바뀌면
  - config/quality/                                            # gate-tests · architecture-policy 등재
  - tools/census/                                              # 착수 실측 질의(읽기 전용 통로로만 나간다)
  - docs/runbook/m7-7f-production.md                           # §14 후보 상한 · 종료 코드 문면
  - tools/prod-guards-check.sh                                 # runbook 문면을 무는 단언이 바뀌면
  - docs/discovery/capability-map.md                           # OPEN 행의 상태
  - milestone-17.md                                            # 17B 결과 한 문단
  - reports/evidence/m17/17b/
out_of_scope:
  - DB 마이그레이션 0 — 색인이 필요하다는 결론이 나오면 고치지 말고 실측과 함께 보고한다(17D·17E 와 버전이 겹친다).
  - 판정 사다리·전략 규칙의 거동 변경 0 — 이 slice 는 **같은 판정을 더 적은 행으로** 낸다.
  - 계정 회전의 처방(`OPEN-M15-EVAL-COST-PER-ACCOUNT`) — 측정만 한다.
  - 운영 DB 쓰기 0 · 운영 postgres `docker exec` 0 · sudo·systemd 0 · 운영 타이머의 상한 값 변경 0(그것은 반입 뒤 팀장·운영자 걸음).
  - 공고 갈래 칸(`OPEN-17F-NOTICE-RUN-PROVENANCE`)의 신설.
acceptance_commands:
  - ./gradlew check
  - ./tools/prod-guards-check.sh        # runbook·tools 를 만졌을 때
  - bash -n tools/census/*.sh
rollback: reports/evidence/m17/17b/rollback.md
```

## 무엇을 닫는가

`milestone-17.md` 17B. 평가 후보 질의(`Sql.SELECT_OPEN_CANDIDATES`)의 조건은 「입찰 가능 상태 · 마감이
지금보다 뒤」 둘뿐이다. 후보가 상한을 넘으면 `JdbcCandidateSource` 가 run 을 실패시키고(조용한 절삭이
아닌 것은 의도다), 2026-12-01 에 실제로 넘었다. 운영 상한을 20000 으로 올린 것은 임시 처방이다. 종결
기준은 milestone 완료 조건 2 — **상한을 테스트 단계 기본값으로 되돌려도 평가 run 이 선다.**

## 두 걸음으로 간다 — 첫 걸음은 코드를 쓰지 않는다

**걸음 1 · 착수 실측과 설계 제안**(산출: `_workspace/m17-17b/01_kickoff.md`, 그리고 측정 질의 커밋).
보고하고 **턴을 끝낸다** — 팀장이 설계를 확정한 뒤에 걸음 2 로 간다.

1. **지금 후보가 몇이고 왜 그만큼인가.** 운영 DB 를 `tools/census/run-readonly.sh` 통로로만 읽는다(질의는
   먼저 커밋돼야 나간다). 재는 것: 질의가 지금 내는 행 수 · 마감일 분포(며칠 뒤까지가 몇 %) · 업무 구분별 ·
   금액대별 · 상태별. 17F 가 드러낸 **개찰 캠페인의 선행 공고 유입**이 이 수에 얼마를 보탰는지(마감이
   지났으면 질의가 이미 거르므로 보탬이 0 일 수 있다 — 추정 말고 잰다). 수집이 지금 속도로 이어질 때
   한 달 뒤의 후보 수를 근거와 함께 추정하고 추정이라 적는다.
2. **전략이 무엇으로 후보를 떨어뜨리는가.** `EvaluateCandidatesUseCase` 가 후보 하나에 하는 일을 순서대로
   적고, 각 탈락 축(감시 분류 · 예산 축 · 면허 판정 · 그 밖)이 **공고 행의 칸만으로 정해지는가, 원문·다른
   표·정책 데이터가 필요한가**를 가른다. 칸만으로 정해지는 축만 질의로 내릴 수 있다. 각 축이 운영 계정의
   현 전략에서 후보를 얼마나 줄이는지 잰다(계정 값은 수로만 — 식별 정보를 문서에 적지 않는다).
3. **둘째 소비자.** `ListSuggestionsUseCase` 가 같은 port 를 읽는다. 좁힌 질의가 그 화면의 수·순서·「조건에
   맞는 공고 없음」 문면을 바꾸는가.
4. **흔적.** 지금은 전략상 탈락한 후보도 `CandidateEvaluation` 으로 결과에 남는다(「평가하지 않았다도
   흔적 없이 사라지지 않는다」). 질의에서 걸러진 공고는 그 흔적이 없다. 그 결과를 읽는 자리(영속 · run
   요약 · 화면 · 알림)를 전수하고, 흔적이 사라져 바뀌는 것을 적는다.
5. **설계 제안.** ⓐ 전략 조건을 질의로 내린다 ⓑ 질의는 두고 쪽으로 나눠 걷는다 ⓒ 둘의 조합. 각 안에
   위 1~4 의 수를 대입해 「상한 기본값에서 run 이 서는가 · 한 달 뒤에도 서는가 · 무엇이 바뀌는가」를
   표로 낸다. 추천안 하나와 사유. 설계 검토 항목((0) 경계 문장 · (1) 열거인가 구성인가 · (2) 우회 ≥5 ·
   (2b) 새 public 표면이 밖에 허락하는 것 · (3) 과잉·미달)을 같은 문서에 붙인다.

**걸음 2 · 구현**(확정된 설계로, TDD).

## 결정

- **D-1 등식이 수용 기준이다.** 좁힌 결과 ⊆ 좁히기 전 결과이고, **빠진 행이 전부 전략상 탈락**임을
  test 로 보인다 — 같은 DB 상태에서 옛 질의의 결과에 전략 규칙(도메인 함수 그 자체)을 적용한 집합과 새
  질의의 결과가 같다. 표본은 손으로 고른 몇 건이 아니라 **경계를 낀 생성 표본**(조건값의 바로 안·바로 밖 ·
  NULL · 공백·대소문자·전각 같은 정규화 변종)이다. 등식 test 는 조건 한 칸을 바꿔치운 변이에서 붉어야 한다.
- **D-2 도메인 규칙을 SQL 로 두 번 쓰지 않는다.** 어댑터는 `workflow`·`strategy` 의 규칙을 이름으로 부를 수
  없다(층 게이트). 규칙을 SQL 문자열로 옮겨 적으면 정규화가 어긋나 행이 조용히 빠진다(16A 계약 갱신 ①).
  질의로 내리는 것은 **도메인이 낸 값**(이미 정규화된 집합·경계)이고, SQL 은 그 값과 칸을 비교만 한다.
  칸의 저장 꼴이 도메인 정규형과 다르면 그 축은 질의로 내리지 않고 그 사실을 적는다. 거친 사전 거르기
  (질의) 뒤에 정밀 판정(도메인)이 그대로 남는 구조면 「질의가 넓게 잡는 것」은 무해하고 「좁게 잡는 것」만
  결함이다 — 방향을 그렇게 둔다.
- **D-3 상한 초과의 뜻은 그대로다.** 좁힌 뒤에도 상한을 넘으면 run 은 실패한다(조용한 절삭 금지 —
  D-6F2-4). ⓑ 를 고르면 「쪽마다 상한」이 아니라 run 전체가 본 후보 수를 기록하고, 쪽 사이에 공고가
  들어오거나 마감이 지나 **건너뛰거나 두 번 보는 행이 없음**을 키셋 순회와 test 로 보인다.
- **D-4 port 를 넓히면 그것이 새 표면이다.** `CandidateSourcePort` 에 조건 인자를 더하면 그 인자를 누가
  만들 수 있는지, 조건을 비워 전체 스캔을 다시 여는 길이 있는지, 조건을 좁혀 **볼 공고를 숨기는** 길이
  있는지를 보고 항목으로 낸다.
- **D-5 계정 축.** run 은 계정 하나의 평가다. 조건이 계정의 전략에서 오면 질의도 계정마다 다르다 —
  계정 수 × 질의의 비용을 재고(`OPEN-M15-EVAL-COST-PER-ACCOUNT` 에 수를 보탠다) 처방은 하지 않는다.
- **D-6 값.** 상한의 테스트 단계 기본값과 쪽 크기 같은 값은 레인이 실측으로 제안하고 팀장이 정한다.
  값이 만드는 거동 변화(경계 바로 위·아래)는 test 로 잠근다.
- **D-7 runbook.** §14 의 후보 상한 문면을 좁힌 뒤의 사실로 고친다. 이 김에 같은 절의 「상한 초과 종료
  코드 `1`」을 실측값으로 바로잡는다(17G 가 2 를 봤다 — 다시 재서 적는다).

## 하네스 레인 변경

없음(착수 시점). 리뷰 요청 때 갱신한다.

## 계약 갱신

(걸음 1 뒤 설계 확정을 여기에 적는다.)
