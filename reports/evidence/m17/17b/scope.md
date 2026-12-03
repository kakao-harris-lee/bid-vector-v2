# M17 / 17B — 후보 질의를 좁힌다 (`OPEN-M15-CANDIDATE-QUERY-SCOPE`)

```yaml
milestone: M17
slice: 17b-candidate-query-scope
base_sha: 5d9ad8ca1   # main, PR #224(17F) 머지 커밋
head_sha: e89d37b3e63c436721fd5a6515f01f80217a8364   # 마지막 산출물 커밋(= rollback 실측 자리)
# 복원 원천은 9099ab64d(병합된 main). 병합 둘(f1d0bbeb3·5d57e3c33)이 이 커밋 앞에 와서 실측 자리가 옮겨가지 않았다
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
  # ↓ 계약 갱신 ① E-12 (팀장 승인 2026-12-02) — port 시그니처가 강제한 자리. **YAML 로 옮겨 적는 것은
  #   장부 정리다**: 산문에만 있으면 「in_scope 밖인가」를 기계로 셀 수 없고, 앞 판이 그래서 셋을
  #   놓쳤다(제 변경 목록에서 제외 패턴을 적어 자기충족이 됐다 — vr M-1 = cr M-1).
  - app/src/main/kotlin/bidvector/app/evaluation/EvaluationCommitLines.kt
  - app/src/main/kotlin/bidvector/app/evaluation/EvaluationCommitRunner.kt
  - app/src/main/kotlin/bidvector/app/http/EvaluationDryRunController.kt
  - app/src/main/kotlin/bidvector/app/http/BidPriceRequestController.kt
  - app/src/main/kotlin/bidvector/app/wiring/BidPriceRequestFactory.kt
  # ↓ 계약 갱신 ② E-15 (레인 요청 · 팀장 확정 2026-12-02) — 같은 성격의 호출부 적응 셋
  - adapters/src/test/kotlin/bidvector/adapters/ml/UnavailableMlAnalysisTest.kt
  - app/src/test/kotlin/bidvector/archfixture/violating/app/http/RogueConcreteAdapterCaller.kt
  - app/src/test/kotlin/bidvector/archfixture/violating/app/wiring/RogueWiringPortCaller.kt
  # ↓ 계약 갱신 ③ E-16 (일괄 정리 · 팀장 지시 2026-12-03) — 중복 래칫의 짝을 없애려면 **양쪽**이
  #   공용 심기 helper 를 써야 한다. 편집은 「사본 블록을 그 호출로 바꾸는 것」까지이고 단언·fixture
  #   값은 손대지 않았다(편집 전후 15 class · 130 test 계수 동일 · 실패 0 실측).
  - adapters/src/test/kotlin/bidvector/adapters/persistence/PersistenceTestSupport.kt
  - adapters/src/test/kotlin/bidvector/adapters/persistence/NoticeFindRoundTripTest.kt
  - adapters/src/test/kotlin/bidvector/adapters/qualification/JdbcRequirementStoreTest.kt
  - adapters/src/test/kotlin/bidvector/adapters/qualification/StoredRequirementLicenseGateTest.kt
  - adapters/src/test/kotlin/bidvector/adapters/notificationinbox/NotificationInboxTestSupport.kt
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

`milestone-17.md` 17B. 평가 후보 질의(17B 전의 `Sql.SELECT_OPEN_CANDIDATES` — 이 slice 가 함수
`Sql.selectOpenCandidates` 로 바꿨다)의 조건은 「입찰 가능 상태 · 마감이 지금보다 뒤」 둘뿐이었다. 후보가 상한을 넘으면 `JdbcCandidateSource` 가 run 을 실패시키고(조용한 절삭이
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

**없음.** 이 slice 는 `CLAUDE.md` 와 `.claude/**` 를 한 번도 만지지 않았다 — rollback 의 기계 산출
목록(49 경로)에 그 경로가 한 줄도 없다. `config/quality/*` 두 파일(`gate-tests.properties` ·
`architecture-policy.properties`)은 만졌지만 그것은 **장부 등재**다: 새 test 클래스 셋
(`CandidatePrefilterTest` · `JdbcCandidatePrefilterEqualityTest` · `PrefilterSourceNormalizationTest`)과
tier2 가 실제로 참조하게 된 타입 하나(`CandidateEvaluations`)를 더한 것뿐이고, 게이트의 **술어는
바꾸지 않았다**.

## 계약 갱신

### ① 설계 확정 (2026-12-02, 걸음 1 실측 뒤 — 팀장)

걸음 1 의 실측: 후보 5,346(공고 행의 11.4%) · 지배 축은 마감 하나(상태 조건은 전 행 `Open` 이라 무력) ·
운영 계정에서 관심 업종 축이 90.7% 를 떨어뜨린다 · 마감 지평은 줄이는 것이 4.6% 뿐이고 정상 후보를
자른다. 채택은 **ⓒ — 넉넉한 사전 거르기(질의) + 정밀 판정(도메인) 그대로**. 쪽 나누기(ⓑ)는 하지 않는다 —
D-3 아래에서 종결 조건을 만족하지 못하고 오늘 병목도 아니다.

- **E-1 기제.** 도메인이 낸 값(접힌 낱말)을 SQL 이 칸의 **부분문자열**로만 비교한다. 「도메인에서 통과」
  ⟹ 「SQL 에서 통과」가 수용 기준이고(D-1), 반대 방향의 느슨함(넉넉함)은 허용한다.
- **E-2 내릴 수 있음은 값마다 증명된다 — 못 하면 그 축을 떨어뜨린다.** 유도 함수(`workflow`, 유일한 생산
  경로)가 낱말마다 본다: ⓐ 조립 구분자를 담지 않았는가 ⓑ **SQL 의 접기와 도메인의 접기가 같다고 보일 수
  있는 글자만으로 됐는가**(두 런타임의 대소문자 접기는 일부 글자에서 길이·결과가 갈린다 — 안전한 글자 집합을
  정하고 그 밖의 글자가 든 낱말은 접기 등가를 주장하지 않는다). 한 낱말이라도 걸리면 그 축은 좁히지 않는다
  (넓은 쪽으로 물러난다). 비교는 `LIKE` 가 아니라 와일드카드 해석이 없는 부분문자열 함수로 하고 값은 바인드
  인자로만 간다.
- **E-3 축.** 포함 방향의 축(관심 업종 · 키워드 · 지역) 가운데 E-2 를 통과하는 것은 **셋 다 내린다.** 오늘
  운영 계정에서 감소가 측정된 것은 관심 업종 하나지만, 좁히지 못하는 계정의 run 은 전건 스캔으로 상한을
  넘는다 — 종결 조건은 계정 하나의 오늘 설정이 아니라 **설정 꼴 전반**에서 서야 한다. 축들의 결합(AND/OR)은
  도메인 규칙의 구조에서 유도하고, 사전 거르기가 도메인 술어보다 **약함**을 축 조합 생성 표본으로 보인다.
  제외 축·예산 축·면허 축은 내리지 않는다(방향이 뒤집히거나 다른 표를 읽는다) — sealed 소진 `when` 으로
  그 결정을 강제한다.
- **E-4 좁힐 것이 없는 계정.** ⓐ 감시 규칙이 하나도 없어 **도메인이 어떤 공고도 통과시키지 않음이 증명되는**
  전략이면 사전 거르기는 「아무 행도 없음」이 될 수 있다 — 단 그 증명을 도메인 함수로 세우고 등식 test 에
  넣는다(증명이 안 서면 하지 않는다). ⓑ 그 밖에 내릴 축이 없는 전략(제외 축뿐 등)은 전건 스캔으로 남고,
  상한을 넘으면 그 계정의 run 이 실패한다 — 알려진 제한으로 적고 그 꼴의 수를 잰다.
- **E-5 좁히기 전 수가 port 밖으로 나온다.** 반환을 `CandidateScan(scanned, candidates)` 로 넓힌다.
  `scanned` 와 `candidates` 는 **한 스냅숏**에서 읽는다(한 문, 또는 읽기 전용 반복 읽기 트랜잭션) —
  `scanned ≥ candidates.size` 를 불변식으로 단언한다. 평가 마침 줄은 두 수를 다 싣는다.
- **E-6 제안 목록의 상태.** `ListSuggestionsUseCase.stateOf` 는 `scanned == 0` 을 「열린 공고 없음」으로
  본다. `X-Result-State` 의 값·뜻은 바꾸지 않는다(`web/`·OpenAPI 무변경). 규칙 없는 계정 →
  `WATCH_NOT_CONFIGURED`, 아무것도 안 맞는 전략 → `NO_MATCH` 를 좁힌 원천으로 단언한다.
- **E-7 단건 경로.** `SingleNoticeCandidateSource` 는 사전 거르기를 적용하지 않는다(운영자가 지목한
  공고다). 사전 거르기는 성능 좁히기이고 인가 경계가 아니다.
- **E-8 새 표면.** `CandidatePrefilter` 는 `internal` 생성자 + 생산 경로 하나. 어댑터는 그 값을 로그·예외
  문면에 싣지 않는다(계정의 감시 낱말이다).
- **E-9 값.** 후보 상한의 테스트 단계 기본값은 **3,000**(좁힌 집합에 걸린다). 코드에 기본값이 없으면 넣지
  않고, runbook §14 의 문면과 운영 타이머 권장값으로 적는다. 운영 타이머의 값을 실제로 되돌리는 것은 반입
  뒤 걸음이다.
- **E-10 fixture.** 운영 자료로는 회귀를 못 잡는 표본 둘을 심는다 — 저장 꼴이 정규형과 다른 칸
  (앞뒤 공백·대소문자) · 조립 경계를 넘는 낱말. 각각 「순진한 술어로 바꾸면 붉다」를 변이로 보인다.
- **E-12 in_scope 확장 (2026-12-02, 레인 요청 · 팀장 승인).** E-5 의 「마침 줄이 두 수를 싣는다」가
  `EvaluateCandidatesUseCase.evaluate()` 의 반환을 넓히고, 그 반환을 받는 자리가 in_scope 밖에 있다. 더한다:
  `app/src/main/kotlin/bidvector/app/evaluation/EvaluationCommitLines.kt` · `EvaluationCommitRunner.kt`
  (마침 줄에 `scanned=` 한 칸과 그 누적) · `app/src/main/kotlin/bidvector/app/http/EvaluationDryRunController.kt` ·
  `BidPriceRequestController.kt` · `app/src/main/kotlin/bidvector/app/wiring/BidPriceRequestFactory.kt`
  (호출부 적응뿐 — **HTTP 응답의 꼴·값은 바꾸지 않는다**). 마침 줄의 꼴이 바뀌므로 그 줄을 읽는 자리
  (runbook 의 측정 명령 · `tools/` 의 래퍼·가드)를 전수해 함께 맞춘다 — 기존 칸의 이름·순서는 두고 칸을
  더하기만 한다.
- **E-13 E-2 의 정밀화 (레인 실측).** 접기는 `lower()` 가 아니라 도메인의 접기와 같은 사상(ASCII 대문자
  26 자만 내림)으로 하고, 도메인이 유니코드 전수 소문자화를 거는 칸(`business_category_code`)은 칸이
  순수 ASCII 가 아니면 **무조건 남긴다**. 하중을 지는 것은 이 칸측 가드이고 낱말측 안전 집합은 둘째 겹이다.
  - **정정(팀장 확정 2026-12-02 · vr M-b = cr r3 L-3).** 전제 test 가 재는 명제는 「정규화가 셋뿐이다」가
    **아니다** — 그것은 함의에 필요한 것보다 센 주장이고 길이 절삭이 반례다(절삭한 접두사도 부분문자열이라
    함의는 그대로 선다). 재는 명제는 **「도메인 값은 접힌 원문 칸의 부분문자열이다」** 하나이고, 그것이
    함의에 필요한 전부다.
  - **그 증인의 범위**는 **한 글자 단위의 지움·바꿈**이다 — BMP 전수(칸마다 덩이 열여섯)와 보충 평면
    표본(평면마다 덩이 하나). 그래서 **두 글자 이상의 열에 반응하는 정규화**(`--`→`-` · 접두 `(주)` 제거 ·
    `&amp;` 류 개체 해독 · 길이 조건부 지움)는 이 test 가 **구조상 보지 못한다** — 탐침이 글자를 표지 둘
    사이에 홀로 세우므로 그 꼴의 입력이 생기지 않는다. verifier 가 그 부류 다섯을 변이로 실측했고 slice
    test 는 전부 초록이었다. **알려진 제한**으로 등재하고, 구조로 닫는 길은
    `capability-map.md` `OPEN-17B-PREFILTER-MULTICHAR-NORMALIZATION` 이다.
- **E-11 신설 OPEN.** 기초금액 과세 구분이 전건 `UNKNOWN` 이라 예산 축이 아무것도 판정하지 못한다(예산
  한계를 설정하면 후보가 전건 탈락한다) — 수집 쪽 결함이라 이 slice 는 고치지 않고 `capability-map.md` 에
  OPEN 으로 등재한다.

### ③ 일괄 정리 (팀장 지시 2026-12-03)

- **E-16 중복 래칫의 짝은 양쪽을 고쳐야 사라진다 — 공용 심기 helper 를 둔다.** #230 이 들여온
  `tools/duplication-ratchet.py`(Kotlin `check` **밖**의 별 step)가 이 브랜치에서 붉었다.
  `adapters` 축이 main `9099ab64d` 실측 **160** 인데 이 브랜치가 **173** 이었다.
  - **원인**은 복사·붙여넣기가 아니라 **하네스가 하나 늘었다**는 것이다. 더해진 블록은 전부 adapters
    DB test 의 행 심기 조립(`NoticeId` → `RawNoticeObservation` → `appendRawObservation` →
    `NoticeCollected` → `persist`)이고, 그 조립이 이미 test 일곱 자리에 축어로 복제돼 있었다. CPD 는
    **짝(군)**을 세므로 사본을 가진 파일이 하나 늘 때마다 수가 늘어난다.
  - **한도를 올리지 않는다**(팀장 2026-12-03 — 들인 다음 날 다른 slice 가 올리면 래칫이 아니다).
    처방은 **내 쪽 사본을 없애는 것**이고, 그러려면 짝의 **양쪽**이 공용 helper 를 써야 한다
    (내 쪽만 고치면 블록이 공용 자리로 옮겨가며 짝도 따라온다 — 실측).
  - **둔 자리**는 공통 base `PersistenceTestSupport` 다(이미 `appendRawObservation`·`seedAccount` 를
    들고 있는, 그 일곱 자리 전부의 상위 class). 셋을 둔다 — `seedNotice`(행 한 줄) ·
    `updateNoticeColumn`(한 칸을 직접 SQL 로 · 신선도 관측 포함) · top-level `noticeObservation`
    (관측 값만 — **영속하지 않는** 메모리 조립 test 도 부를 수 있어야 해서 class 멤버가 아니다).
  - **남의 test 편집은 「사본 블록을 그 호출로 바꾸는 것」까지**다. 단언·fixture 값은 한 글자도
    바꾸지 않았고, **편집 전후 계수가 같다**는 것을 실측했다 — 15 class · 130 test · 실패 0, 전부 동일.
  - **결과**: `adapters` **173 → 152**(한도 160 아래이고 **main 의 160 보다도 낮다** — 내 +13 을
    없애면서 main 에 있던 사본 여덟도 함께 사라졌다). `workflow` 는 38 → **37** 로 내렸다
    (`EvaluateCandidatesUseCaseTest` 의 사본 둘을 `evaluateOne` 으로 뽑았다). 래칫이 「`adapters` 기준을
    152 로 낮출 수 있다」고 알리는데, **내리지 않았다** — 진행 중인 다른 레인들이 이 변경을 받기 전까지
    붉어지므로 그 결정은 팀장 자리다.

### ② 수정 라운드 1·2 (레인 초안 → **팀장 확정 2026-12-02**)

- **E-14 분석 예산은 좁히기를 끈다** — 그 판정은 **예산을 소비하는 자리**가 진다 (vr H-1 = cr H-1,
  수정 라운드 2 에 vr M-a = cr r2 M-1 로 정밀화). 평가 경로는 `strategy.candidateLimit` 을 분석
  예산으로 받고(`EvaluationCommitRuns` · `EvaluationDryRunFactory`), `EvaluateCandidatesUseCase` 는
  그 예산을 **screening 보다 먼저** 목록의 **순번**으로 센다. 목록을 좁히면 같은 공고의 순번이
  앞당겨져 **옛 판에서 `NotReached(AnalysisBudget)` 이던 공고가 판정·알림까지 간다** —
  out_of_scope 「판정 사다리·전략 규칙의 거동 변경 0」과 어긋난다. 처분은 **E-2 와 같은 원리**다:
  좁혀도 거동이 같다는 것을 증명할 수 없으면 좁히지 않는다(다만 떨어지는 것은 축 하나가 아니라
  **그 run 전체**다 — 예산은 축이 아니라 목록에 걸린다). 순번을 질의에서 날라 보존하는 길(창
  함수)은 모집단 정렬을 되살리고 표면을 늘려 **받지 않는다**.
  - **자리**: 라운드 1 은 유도(`candidatePrefilterFor`)가 `strategy.candidateLimit` 을 보게 두었다.
    그런데 순번을 실제로 세는 값은 use case 의 생성자 인자 `analysisBudget` 이고, 둘이 같은 읽기에서
    온다는 것은 **호출부 관례**였다 — verifier 가 `candidateLimit` 없는 전략에 예산만 주는 배선으로
    좁히기가 켜지고 그 공고가 판정까지 가는 것을 실 PostgreSQL 에서 실측했다. 라운드 2 는 판정을
    `evaluate()` 로 옮긴다: 자기 `analysisBudget` 이 설정돼 있으면 원천에 `unnarrowedPrefilter()` 를
    넘기고, 유도는 그 칸을 더 보지 않는다. 그러면 두 값이 어긋날 자리 자체가 없다.
  - **딸린 거동 변화 하나**: 제안 목록 경로는 `candidateLimit` 이 설정된 계정에서도 이제 **좁힌다**.
    그쪽 상한은 게이트를 다 돈 **뒤** 결과를 자르는 표시 상한이라 순번 위험이 없고(STR-06), 라운드 1 의
    E-14 는 그 경로에서 **필요보다 넓었다**(cr r2 L-5). 통과 집합과 `totalCount` 는 함의로, `state` 는
    좁히기 **앞**의 `scanned` 로 불변이고, 표시 상한의 앞쪽 N 은 질의의 꼬리 정렬 둘(`notice_number` ·
    `notice_round` = `notice` 의 PK, 전순서)이 지킨다. 그 등식을
    `SuggestionBudgetPrefilterEquivalenceTest` 가 실 PostgreSQL 에서 「좁힘 vs 전건」 두 실행으로 잠근다.
    그래서 `ListSuggestionsUseCase`·`SuggestionWiring` 의 STR-06 문면(「`candidateLimit` 은 원천·게이트에
    전달되지 않는다」)은 **다시 참이다**(cr r2 L-4).
  - **바뀌는 축이 하나 더 있다 — 상한 초과**(cr r3 L-6 = vr L-f). 원천의 상한(`LIMIT cap+1`)은 **좁힌
    집합**에 걸리므로, 모집단은 상한을 넘지만 좁힌 집합은 넘지 않는 계정의 **제안 목록**이 옛 판에서
    `CandidateCapExceededException`(화면 5xx)이었다가 이제 성공할 수 있다. 방향은 개선이고 이 slice 가
    이미 선언한 「상한은 좁힌 집합에 걸린다」와 같은 사실이지만, 「세 축 불변」이 그 축을 빼고 있었다.
    **평가 run 은 예산 가지 때문에 그대로 모집단에 걸린다**(아래 제한 ①).
  - **규칙 없음 × 예산 있음** 칸: 유도는 이제 `AdmitsNothing` 을 낸다(예산을 모른다). 평가 run 에서
    옛 판의 드롭 사유 분포(`AnalysisBudget` 과 `WatchGateNotConfigured` 의 섞임)를 지키는 것은
    use case 의 예산 가지다.
  - **알려진 제한**: 예산을 둔 계정의 **평가 run** 은 좁혀지지 않으므로 모집단이 상한을 넘으면
    실패한다(오늘 그 꼴의 계정 0). 같은 계정의 **제안 목록은 좁는다**.
  - **열린 물음**은 「예산의 뜻을 좁힌 후보의 앞 N 으로 바꿀 것인가」이고 그것은 판정 거동 변경이라
    별 결정이다 — `capability-map.md` `OPEN-17B-BUDGET-ON-NARROWED` 로 등재했다.
- **E-15 in_scope 에 호출부 적응 셋을 더한다 (vr M-1 = cr M-1).** `CandidateSourcePort` 시그니처
  변경이 강제한 적응이고 내용은 무해하다:
  `adapters/src/test/kotlin/bidvector/adapters/ml/UnavailableMlAnalysisTest.kt` ·
  `app/src/test/kotlin/bidvector/archfixture/violating/app/http/RogueConcreteAdapterCaller.kt` ·
  `app/src/test/kotlin/bidvector/archfixture/violating/app/wiring/RogueWiringPortCaller.kt`.
  (in_scope 가 든 것은 `adapters/src/test/.../evaluation/`·`.../e2e/` 와 `app/src/test/kotlin/bidvector/app/`
  까지라 이 셋이 밖이었다.) 구현 보고 §9 와 `rollback.md` 의 「in_scope 밖 0 건 / 전부 안」 문장은
  **거짓이었고** 수정 라운드 1 에서 명령 출력으로 다시 냈다.
