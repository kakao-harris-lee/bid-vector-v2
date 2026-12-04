# M17 / 17C — 실측

base `a0b4e5005` · 산출물 HEAD 는 `scope.md` 의 `head_sha`. 아래는 **무엇을 어떻게 쟀는가**이고,
출력 전문은 싣지 않는다(핵심 결과 한 줄).

## 1. 착수 실측 — 설계를 정한 자리

노트 전문은 레인의 `_workspace/m17-17c/01_design-proposal.md` 다. 그 노트가 정한 것 가운데 **판정
축**과 **문턱의 유도**가 코드 모양을 바꿨고, 근거는 명령으로 다시 난다.

```bash
# ① 그 표를 읽는 자리가 저장소에 있는가 (0 이면 이 slice 가 첫 읽기 경로다)
command grep -rn "FROM collection_run\|from collection_run" --include=*.kt --include=*.sql .
# ② 그 표에 쓰는 자리는 몇 곳인가 — 행 하나가 run 인가 슬롯인가
command grep -rln "CollectionRunStore\|recordRun" --include=*.kt workflow/src/main adapters/src/main
# ③ 역할 권한 — 읽기가 마이그레이션 없이 서는가
command grep -rn "GRANT.*collection_run" adapters/src/main/resources/db/migration/
# ④ 같은 endpoint 토큰을 쓰는 갈래가 둘인가
command grep -rn "SourceEndpoint.NOTICE_LIST" --include=*.kt workflow/src/main
```

실측: ① **0 건**(쓰기 전용 표였다) · ② 쓰는 자리 다섯, 전부 슬롯 단위 · ③ `V2__provenance_guard.sql`
이 `SELECT, INSERT` 를 이미 준다(**마이그레이션 0**) · ④ 일일 수집과 개찰 캠페인의 선행 목록 **둘**.

④ 가 판정 축을 바꿨다. 「마지막으로 돈 시각」을 쓰면 일일 수집이 멈춘 날에도 캠페인 run 이 그 값을
방금으로 밀어 **화면이 「최신」이라고 거짓을 말한다**(`OPEN-17F-NOTICE-RUN-PROVENANCE`). 그래서 판정은
`max(reference_date)` 이고, 커널 서명이 `Instant` 를 **받지 않아** 그 우회가 타입으로 닫힌다.

## 2. RED → GREEN

커널·port·어댑터·표면 순으로 test 를 먼저 썼다. RED 는 **타입이 없는 자리**에서 났다(순수 판정
test 를 먼저 썼으므로 `Unresolved reference`).

```bash
./gradlew --no-daemon :workflow:test --tests 'bidvector.workflow.freshness.*'
./gradlew --no-daemon :app:compileTestKotlin
```

구현 뒤 둘 다 초록. 표적 실행은 전건을 대신하지 않는다 — 전건에서 두 번 붉었고 둘 다 **등재**의
자리였다(아래 4).

**수정 r3 의 RED 도 먼저 났다.** 덮임의 바가 정규 처방(하루 두 번 · `--days-back 1`)에서 늘 찬다는
독립 검증의 지적을, 그 처방 꼴을 그대로 세운 fixture 로 먼저 고정했다 — 공사 성공 ×2 · 용역 잘림 ×2.
구판 질의에서 그 fixture 는 붉었고 단서가 사실을 그대로 말한다:

```
JdbcCollectionCoverageTest > 하루 두 번 돌아도 매 호출에서 한 슬롯만 성공하면 덮임이 아니다() FAILED
    org.opentest4j.AssertionFailedError: expected:<2026-12-03> but was:<2026-12-04>
```

같은 커밋이 **반대 방향의 거짓도** 잠근다(새 술어가 과하지 않다는 쪽): 「온전한 호출 뒤에 반쪽 호출」·
「반쪽 호출 뒤에 온전한 호출」 둘은 **구판에서도 초록**이고 신판에서도 초록이다 — 즉 「마지막 잘림 뒤」로
세는 더 쉬운 술어를 **고르지 않은 이유**가 test 로 남아 있다.

## 3. 값 slice 의 두 축 — 문턱이 wire 에 닿는가 · 그 값이 만드는 화면 변화

문턱(허용 지연 1 일)은 test 에 **다시 적지 않는다**. 지연 일수를 옮겨 판정이 뒤집히는 자리를 재고,
바꿔치우는 변이로 그 단언이 비공허임을 실측한다.

| 축 | 잠그는 자리 | 변이 | 실측 |
|---|---|---|---|
| wire | `DataFreshnessEndpointTest` — 지연 1 일 `FRESH` · 2 일 `STALE` | 정책 데이터의 허용 지연 1 → 2 | §5b |
| 화면 | `freshnessDisplay.test.ts` + `TodayNoticesScreen.test.tsx` | 규칙표의 `STALE` 분기를 **앞 판 문면으로 바꿔치움** | `2 failed · 94 passed`(표시층 1 · 화면 1) |
| 운영 처방 | `prod-guards-check.sh` 두 단언 | 정책 값 1 → 2 · 지원 업무 대분류 한 칸 교체 | 각각 **그 한 줄만** BAD(`통과 1638 · 어긋남 1`) |

변이는 **더하기가 아니라 바꿔치우기**다 — 세 변이 모두 기존 줄을 대체했고, 되돌린 뒤
`git status --porcelain` 이 그 경로에서 빈 출력이다(변이 전에 커밋했으므로 되돌림이 산출물을 지우지
않는다).

## 4. 전건 — acceptance

CI 워크플로의 job 명령 그대로다. 부분 게이트는 안 돌린 것과 같다.

```bash
~/.local/bin/bv-build.sh ./gradlew --no-daemon check --continue         # ci.yml `check` job
python3 tools/duplication-ratchet.py                                    # 같은 job 의 뒤 step
(web/) npm ci · lint · typecheck · gate:src-tree · api:types:check · test · gate:tests · \
       build · gate:boundary-canary · npx playwright install chromium · test:e2e
~/.local/bin/bv-build.sh ./gradlew --no-daemon :app:bootJar             # web job W-12
(web/) npm run test:e2e:journey                                         # web job W-13
./tools/prod-guards-check.sh
```

| 명령 | exit | 핵심 결과 한 줄 |
|---|---|---|
| `./gradlew --no-daemon check --continue` | §5 | §5 |
| `python3 tools/duplication-ratchet.py` | §5 | §5 |
| web `npm ci` ~ `gate:boundary-canary`(W-1~W-9) | 전부 `0` | vitest **79 파일 2152 test** 통과 · 생성 타입 바이트 등식 성립 · 번들 경계 두 그래프에서 활성 |
| web `playwright install chromium` · `test:e2e`(W-10·W-11) | `0` | 스모크 **39 통과 · flaky 0 · 건너뜀 0 · spec 4/4**(등록부와 같다) |
| `:app:bootJar` · `test:e2e:journey`(W-12·W-13) | §5 | §5 |
| `./tools/prod-guards-check.sh` | `0` | `통과 1637 · 어긋남 0`(수정 r1 이 글자 등식 둘을 걷고 그 대조를 `:app:test` 로 옮겼다 — §5b) |
| CI `container` job | — | **PR 의 CI 가 낸다**(이미지 빌드·compose 기동이 로컬 비용이 크다). 새 `/api` 뿌리 하나가 늘어 컨테이너 스모크의 경계를 지난다 |

**전건이 붉은 자리를 다섯 냈다.** 어느 것도 「꼴이 틀렸다」가 아니라 **등재·중복·형식·크기**였다.
① 새 `src/display/*` 모듈의 내보낸 함수를 전수 분류하라는 web 게이트 둘(미분류 셋을 이름으로 냈다)
→ 등록부에 분류와 사유를 적고 렌더 층이 그 모듈을 들게 했다(계약 갱신 ②). ② 커널 패키지를 가른 뒤
게이트 등록부의 FQCN 이 **옛 이름**으로 남았다 → 그 게이트는 이름으로 수집을 찾으므로 없는 class 를
찾다 붉는다(정렬 자리까지 옮겼다). ③ 새 HTTP 표면의 등재 넷(§4b). ④ **중복 래칫**이 app test 에서
한도를 넘었다 — 올라간 다섯이 전부 내가 다시 적은 읽기(어휘·경로 탐색·DTO 필드 반사·401 왕복)라
**한도를 올리지 않고** 공용 자리로 모았다. 그 과정에서 공용 파일 **안의** 사본도 하나 섰고(경로 탐색
세 자리) 그것까지 한 자리로 걷었다. 전건 하나가 42 분이라, 붉은 자리는 `--continue` 로 **전수를 먼저
세고** ktlint 와 래칫은 `ktlintCheck`·`cpdCheckObserved --rerun` 으로 싸게 닫은 뒤 전건을 다시 돌렸다.
⑤ **소스 크기 래칫**(`:adapters:sizeGate`) — 덮임 질의에 더한 두 줄로 `Sql.kt` 가 502 줄이 됐다(한도
500). 한도도 baseline 도 올리지 않고 그 질의를 자기 파일로 갈랐다 — 이 저장소가 outbox·자격 요건·
공고 검색 SQL 을 각자의 파일에 두는 것과 같은 관례다.

## 4b. 게이트 허용 목록에 더한 등재 — 자리 · 사유 · 비공허 대조

게이트의 허용 목록을 넓히는 것은 **방어를 한 칸 내리는 일**이다. 그래서 등재마다 ⑴ 어느 목록인가
⑵ 왜 꼴을 맞추는 쪽이 아니라 등재인가 ⑶ **그 한 줄을 빼면 무엇이 붉는가**를 함께 잰다. ⑶ 은 전부
이 HEAD 에서 **그 줄만 빼고** 표적 게이트를 돌려 실측했고(`--rerun`), 되돌린 뒤
`git status --porcelain -- <그 파일>` 이 빈 출력이다.

| 등재 | 자리 | 사유 | 그 줄을 빼면 |
|---|---|---|---|
| `DataFreshnessController` | `architecture-policy` 의 `app.surface.api.handlers` | 이 목록은 **면제가 아니라 census 계약**이다 — 표면 전수를 집합 등식으로 든다. 새 handler 를 적지 않으면 「문서에 없는 표면」이 서고, 적으면 `AccountBindingStructureTest` 도 같은 목록으로 그 주체 결속을 요구한다 | `HttpSurfaceCensusTest > API 포트의 handler 집합이 계약과 같다` FAILED — 관측 쪽에만 이 class 가 있다 |
| `BranchFreshnessResponse` | 같은 파일 `app.injection.allowed-types` | 응답 값 객체가 **다른 값 객체를 담는다**(갈래 줄 목록). 꼴로 피하려면 깊이 1 객체를 포기하고 평탄 계약을 깨야 한다 — 계약 쪽이 더 큰 값이라 등재로 간다 | `AppHttpDependencyGateTest` 둘 FAILED — `DataFreshnessResponse 이 주입받는다 -> BranchFreshnessResponse` 와 주입 표면 집합 등식 |
| `DataFreshnessResponse->name` · `SupportedScopeKt->CONSTRUCTION` · `->SERVICE` | 같은 파일 `collection.division-value.type-access-pairs`(축 ①) | 대분류 값을 얻는 자리를 **쌍으로** 센다. 지원 범위 정책의 초기값이 상수 둘을 읽고, 응답의 마지막 칸이 그 집합을 wire 어휘로 옮긴다 — 어느 쪽도 우회가 아니라 이 slice 가 새로 만든 정당한 획득 자리다 | `CollectionArchitectureGateTest` 둘 FAILED(축 ① 위반 + 관측 등식) |
| `SupportedScopeKt->…#CONSTRUCTION` · `#SERVICE` | 같은 파일 `collection.division-value.acquisition-pairs`(축 ②) | 축 ① 과 **다른 축**이다(멤버 접근 ↔ 값 획득). 같은 자리가 두 축에 잡히므로 둘 다 적는다 | `CollectionArchitectureGateTest` 셋 FAILED(축 ② 관측 등식 + 축 ③ 포함) |
| `DataFreshnessResponse` · `BranchFreshnessResponse` | `ConstantTimeComparisonStructureTest` 의 비교 허용 둘(어휘와 이름 집합) | data class 자동 `equals` 가 `Intrinsics.areEqual` 을 낸다. **패키지를 옮겨 이 보안 게이트를 피하지 않았다**(그 게이트의 KDoc 이 금지한다) — 대신 javap 으로 그 바이트코드가 자격증명 어휘를 **0 회** 참조함을 재고 사유를 적어 등재했다(그 수를 여기 적지 않는다 — 생성 코드가 바뀌면 조용히 거짓이 되고 어느 단언도 그것을 들지 않는다) | §5c — 그 둘을 빼면 미등재 `areEqual` 로 붉는다 |
| `http/DataFreshnessController` | `AccountCarrierStructureTest` 의 계정 읽기 주체 | 계정 범위 읽기는 **typed 주체 접근자**로만 계정을 얻는다는 규약의 등록부다 | §5c — 빼면 관측 쪽에만 이 이름이 있어 등식이 붉는다 |

## 5. 전건의 실측값 — 어느 HEAD 에서 무엇을 쟀는가

손으로 적지 않는다. 아래 줄은 그 HEAD 에서 돌린 명령의 **출력에서 그대로 옮겨졌다**(로그의 표지
줄 `### <이름>_EXIT=`). 전건(`check --continue`)은 산출물이 다 들어간 HEAD 에서 돌았고 붉은 task 가
**하나**였다.

```
### HEAD=1b02f0065d48945dcd6d86c61db2c1dbbb5a90ea
### PORCELAIN_BEFORE=0
> Task :adapters:sizeGate FAILED
BUILD FAILED in 48m 38s
### CHECK_EXIT=1
### CPD_EXIT=0
### RATCHET_EXIT=0
```

**그 하나가 전부라는 것은 로그에서 센다**(`--continue` 로 돌렸으므로 첫 빨강에서 멈춘 판과 가른다):

```bash
command grep -cE 'FAILED' <전건 로그>   # 2 — 그 task 줄과 BUILD 줄, 다른 FAILED 없음
```

고침은 **파일 가르기**였다(§4 ⑤ · 한도·baseline 을 올리지 않았다). 그 뒤 닿은 모듈의 게이트 열과
표적 test, 래칫, 배포물·여정·가드를 다시 쟀다:

```
BUILD SUCCESSFUL in 1m 9s    # :adapters: 게이트 열 + 덮임 adapter test (100 task)
Kotlin test CPD adapters: 152 / 허용 152
### RATCHET_EXIT=0
BUILD SUCCESSFUL in 19s      # :app:bootJar
39 passed (16.7s)            # 스모크 — spec 4/4
33 passed (2.3m)             # 여정 — spec 10/10
prod-guards-check: 통과 1637 · 어긋남 0
```

**전건은 다시 돌리지 않았다.** 붉은 것이 그 게이트 하나였고 고침이 파일 가르기(거동 0)여서, 판정
SHA 의 전건은 **검증 레인과 CI** 가 돈다 — 이 문단이 그 사실을 숨기지 않는다.

**수정 r2 도 전건을 돌리지 않았다.** 그 라운드가 만진 것은 web 표시층 · 계약 문면과 생성 타입 ·
test 넷(처방 · 계약 · 어댑터 이름 · 공용 읽기)이고, 실측은 **닿은 자리 전부**를 덮는다:

```
BUILD SUCCESSFUL in 1m 2s    # :app:·:adapters: ktlintCheck·detekt·sizeGate + 표적 test(app 20 · adapters 9 · 실패 0)
전부 0                        # web lint·typecheck·gate:src-tree·api:types:check·test·gate:tests·build·gate:boundary-canary
Tests  2152 passed (2152)
```

r2 의 HEAD 에서 **전건을 돈 것은 없다** — 앞 라운드의 전건은 `1b02f0065` 의 사실이고, 검증 레인 r2 가
도는 자리는 `7e0b1829c`(그 라운드의 판정 SHA)다. 즉 **이 HEAD 의 전건은 CI 와 다음 재검증의 몫**이고,
그 사실을 여기 적는 것이 이 문단의 목적이다.

**중복 래칫은 그 좁은 실측에서 붉었고, 한도를 올리지 않고 닫았다.** 사본을 줄이려 더한 읽기가
사본 하나를 만들었다(app test CPD **132 → 133**) — 공용 본문으로 옮겨 다시 **132 / 허용 132** ·
`RATCHET_EXIT=0` 이다. 「닿은 자리」에 **중복 래칫을 넣지 않았다면 이 라운드는 CI 에서 붉었을
것**이다. 래칫은 `cpdCheckObserved --rerun` 뒤에 읽는다(관찰 리포트가 낡으면 수가 거짓이 된다).

**per-test 계수는 이 evidence 에 싣지 않는다.** 전건 직후에는 리포트 XML 로 셀 수 있지만(그때 실패
0 을 그렇게 확인했다), 뒤따른 **등재 비공허 대조**(§4b·§5c)와 **변이 실측**(§5b)이 `:app:test`·
`:workflow:test` 를 표적 필터로 다시 돌려 그 두 모듈의 XML 을 **덮는다**. 그래서 지금 디스크의 XML 을
세면 전건보다 작은 수가 나오고, 그 수를 여기 적으면 **낡은 리포트를 실측으로 내는 것**이 된다. 재는
쪽은 acceptance 를 다시 돌린 그 run 의 XML 을 센다(검증 레인이 그렇게 한다).

**수정 r3 도 전건을 돌리지 않았다** — 이 라운드는 덮임 **질의**와 바의 **생성 자리**를 바꿨으므로
닿는 모듈은 procurement·adapters·app(test)·workflow 넷이고, 실측은 그 전부와 web·가드를 덮는다.
전건 Kotlin `check` 는 이 HEAD 에서 돌지 않았다 — CI 와 다음 재검증의 자리다.

```
### HEAD=9934f6c3320c82dc6d74b303091b3675985b8002
### CHEAP_EXIT=0          # 4 모듈 ktlintCheck·detekt·sizeGate (52 task)
### PROCUREMENT_FULL=0    # :procurement:test 전건 343 · 실패 0 + 등재 게이트 둘
### ADAPTERS_FULL=0       # :adapters:test 전건 1541 · 실패 0 + 등재 게이트 둘
### APP_TARGETED=0        # 계약 14 클래스 · endpoint · 처방 · 덮임 표면 게이트
### CPD_EXIT=0            # 10 모듈 cpdCheckObserved 실행(FROM-CACHE·UP-TO-DATE 없음)
### RATCHET_EXIT=0        # adapters 152/152 · app 132/132 · procurement 10/10 — 한도 올리지 않음
### WEB=0                 # lint·typecheck·gate:src-tree·api:types:check·test(79 파일 2152)·gate:tests·build·gate:boundary-canary
prod-guards-check: 통과 1637 · 어긋남 0
```

**수정 r4(문면 정정 · vr G1)의 실측.** 거동 변경 0 이고 바뀐 것은 KDoc 셋 · 계약 description ·
문서 둘 · 특성 test 하나다.

```
### HEAD=447e520c4991f716bb29515aee5beb937c8ed897
### COVERAGE_TESTS=0      # :adapters:test --tests JdbcCollectionCoverageTest --rerun → 13 · 실패 0(새 특성 test 포함)
### CHEAP_EXIT=0          # procurement·adapters ktlintCheck·detekt·sizeGate
### WEB=0                 # api:types:check·lint·typecheck·gate:src-tree·test(79 파일 2152)·gate:tests
```

그 특성 test 는 **잠그려는 거동이 아니라 알려진 한계의 기록**이다 — 검증 레인의 실 PostgreSQL
probe 꼴(두 호출의 같은 업종 성공 + 다른 업종 무행 → 덮임)을 그대로 세워 문면의 증인으로 삼았다.

**수정 r5(cr r3 지적 넷)의 실측.** 거동 변경 0 이고 바뀐 것은 SQL 식별자 하나 · 가드 호출의 이름 ·
KDoc 둘 · OPEN 행 하나 · `scope.md` 의 `head_sha` 다.

```
### HEAD=138e788976375d15d4ea8632aafe44ed10810224
### COVERAGE_TESTS=0      # :adapters:test --tests JdbcCollectionCoverageTest --rerun → 13 · 실패 0
### CHEAP_EXIT=0          # adapters·workflow·app ktlintCheck·detekt·sizeGate
### TARGETED_EXIT=0       # :app:test 계약·처방·endpoint·표면 게이트 + :workflow:test 커널
### CPD_EXIT=0 · RATCHET_EXIT=0   # adapters 152/152 · app 132/132 · procurement 10/10 · workflow 37/37
```

**거동 0 을 꼴로 쟀다.** SQL 은 `--word-diff` 가 식별자 낱말 **여섯 줄**(세 자리의 전·후)만 내고 그
밖의 토큰이 없다 — 그래서 결과 등식은 덮임 test 전건(13 · 실패 0)으로 받는다. KDoc 만 고친 두
파일은 바뀐 줄이 각각 **넷**이고 **그중 `` *`` 로 시작하지 않는 줄이 0** 이다(기계 계수). web 은 이
라운드에서 손대지 않았다(계약 문면은 r4 에서 이미 고쳐 생성 타입과 함께 커밋됐다).

**둘째 main 병합(PR #239 의 머지 커밋 `e0c87cc3a`)의 실측.** 머지가 「head branch is not up to
date」로 막혀 **고정 SHA** 를 한 번 병합했다(움직이는 `origin/main` 이 아니다). 들여온 것은 하네스
문서 셋뿐이고 충돌 0 이다.

```
### MERGE=5bdbc69a7aed7d1e3977764e727ce1166117794b   # 부모 둘 · 충돌 0
### DISJOINT=0          # comm -12 (복원 목록 ∩ 들여온 셋) 빈 출력
### SOURCE_MOVE=0       # 복원 대상의 blob 이 642c21414 와 e0c87cc3a 에서 다른 것 0 → 원천 그대로
### GATES_EXIT=0        # check -x test -x gateExecutionGate (490 task · leakPatternGate 포함)
```

**병합이 본문을 접지 않았다**(「병합 합집합 함정」): 들여온 셋의 blob 이 병합 뒤 `e0c87cc3a` 와
**바이트로 같고**, 앞 판정 SHA 에서는 그 셋이 원천과 같았다(내 커밋이 만진 적 0) — 두 측정이 함께
「합쳐진 본문이 어느 한쪽을 잃지 않았다」를 말한다. 내 파일 쪽 변경도 0 이다(병합이 바꾼 파일 =
그 셋 전부).

**`gateExecutionGate` 는 `check -x test` 꼴에서 구조적으로 붉는다** — 그 게이트가 재는 것이
「등재된 게이트 test 가 **돌았는가**」이므로 `test` 를 빼면 「돌지 않았다」가 사실이 된다(단서가
그렇게 말한다). 그래서 그 자리는 전건이 드는 축이고, 이 라운드의 싼 게이트는 그 둘을 뺀 꼴로 쟀다.
Kotlin test·web 은 다시 돌리지 않았다 — 들여온 것이 빌드 입력이 아닌 문서 셋이고 전건은 CI 가 돈다.

**둘은 일부러 돌리지 않았다.** ⓐ e2e·여정 — 이 라운드의 web 변경은 생성 타입의 **주석 한 줄**이고
(`npm run api:types` 재생성), 바뀐 질의는 **실제 Postgres** 에 대고 어댑터 test 가 실행했다. ⓑ
`:app:test` 전건 — 새 단언 넷은 **이미 등재된 클래스** 안이라 등재 축이 움직이지 않았고(새 클래스는
procurement 쪽 하나이며 그 모듈의 전건과 등재 게이트가 돌았다), 43 분 전건의 자리는 CI 다.

**동결 상태 재확인의 꼴.** 전건을 돌린 뒤 변이 실측이 같은 task 를 표적 필터로 덮으므로, 동결 HEAD
에서 `:adapters:test` 를 필터 없이 다시 부르면 **`FROM-CACHE`** 가 난다 — 그것은 실행이 아니라 **입력
일치의 선언**이고(캐시 키가 같다), 그 run 이 되살린 XML 이 1541 · 실패 0 이다. 「다시 돌았다」로 적지
않는다.

### 5b. 변이 실측 — 값·갈래·처방·화면

변이는 **바꿔치우기**다(`git diff --numstat` 이 `1  1`). 변이 전 `git status --porcelain` 이 빈 출력
임을 확인했고(미커밋 산출물을 되돌림이 지우지 않게), 되돌린 뒤에도 빈 출력이다.

| 변이 | 무엇을 바꿔치웠나 | 붉은 단언 |
|---|---|---|
| 문턱 값 | 일일 갈래 `DailyLag(1)` → `DailyLag(2)` | 커널 2(`출하 문턱은 …` · `오늘의 경계는 KST …`) · endpoint 1(`지연 이틀은 지연 판정이다 — 출하 문턱이 응답에 닿는다`) · 처방 게이트 1(개정 전수 대조) |
| 갈래 규칙 | 개찰 갈래 `NotJudged(MATURITY_CAMPAIGN)` → `DailyLag(1)`(첫 판의 거동) | 커널 3(`성숙 지연 캠페인 갈래는 …` · `판정하지 않음과 사유는 …` · 갈래 전수) · endpoint 2 · 처방 게이트 1 |
| 덮임 바 | 요구 슬롯 수를 지원 업종 전수 → **한 업종**(r3 에서 꼴이 바뀌었다 — 수가 아니라 업종 집합을 좁힌다) | endpoint 1(`덮임의 바가 갈래마다 지원 업종 수로 나간다`) |
| 질의 바(r3 재측정) | 섬 계수의 `succeeded_slots >= ?` → `>= least(?, 1)` | adapter **3** — 반쪽 수집 fixture 셋(`하루 두 번 돌아도 …` · `성공 슬롯 수가 요구 수에 못 미친 날은 …` · `잘린 슬롯은 …`) |
| 바 생성자 닫힘(r3) | `private constructor` → `constructor` | 게이트 1/5(`바의 생성자는 공개되지 않는다`) — 값 test 셋은 **초록이다**(그 길을 값으로는 볼 수 없다는 뜻이고, 그래서 게이트가 그 자리를 든다) |
| 바를 세우는 둘째 자리(r3) | 어댑터가 받은 바를 버리고 **자기 바를 세움**(`RequiredSlots.of(setOf(CONSTRUCTION))`) | 게이트 1/5(`덮임의 바를 세우는 출하 자리는 신선도 use case 하나다`) |
| 처방 위치 인자 | runbook `ExecStart` 에서 `--maturity-lag 28` 제거 | 처방 게이트 2 — 단서가 `개찰 처방에 성숙 지연이 없다` |
| 둘째 개정 항목 | 정책에 느슨한 개정(`DailyLag(9)`) **추가** | 처방 게이트 1 — 단서가 그 항목을 지목한다(`개정 On(date=2026-12-01)`) |
| 화면 폴백 | 표 조회를 맨 색인으로 되돌림 | 표시층 2(모르는 판정 · 프로토타입 이름) |
| 빈 제안 문면 | 갈래 부재를 다시 상태 표로 보냄 | 표시층 1 · 화면 1(`신선도를 못 읽었으면 …`) |
| 라벨 | `이 목록은 … 기준` → `내 제안 평가 …` | 표시층 1 · 화면 1(머리 줄 축어) |
| 날짜 없는 판정 부재(r2) | `day === null` 가지를 한 꼴로 되돌림 | 표시층 1 — `expected '개찰 결과 수집 없음까지 모았습니다' to be '개찰 결과 수집 모으는 중'` |
| 처방 인자 제거(r2 재측정) | `ExecStart` 의 `--maturity-lag 28` 제거 | 처방 게이트 2(`개찰 처방에 성숙 지연이 없다` · 규칙 표 등식) |
| 사유 칸 `nullable`(r2) | `nullable: true` → `false` | 계약 test 1 — 단언이 셋에서 하나로 줄었어도 공용 읽기가 그 자리를 든다 |

**둘째 개정 항목만 「추가」다.** 그 축의 방어가 「개정 **전수** 대조」이므로 항목이 느는 것이 그 축의
변이다 — 바꿔치울 대상이 아직 없는 자리이고, 더하기가 방어를 비켜가지 않는지를 바로 그 변이가 잰다.

**게이트를 느슨하게 하지 않았다는 쌍**(수정 r2 · cr N-4). 처방 유도에서 「판정하지 않는 갈래의 주기
꼴」 요구를 걷었으므로, 그 변경이 방어를 내린 것이 아님을 **같은 변이의 두 판**으로 잰다 — 개찰
timer 를 주 단위로 바꿔치우면(`OnCalendar=*-*-*` → `Mon *-*-*`) **구판은 셋이 붉고**(단서가
「문턱 유도를 다시 적어야 한다」인 오도성 red) **신판은 초록**이다. 규칙이 바뀌지 않는 변경이므로
초록이 맞다. 같은 신판에서 **처방 인자를 지우는 변이는 여전히 붉다**(위 표) — 즉 유도의 입력 의존이
살아 있다.

**양성 대조**(되돌린 뒤 같은 명령): `:workflow:test` 는 `--rerun` 을 **그 task 에 붙여** 다시 돌렸다
— `--rerun` 은 바로 앞 task 에만 걸리므로, 두 task 를 한 줄에 쓰면 앞 task 가 `FROM-CACHE` 로 지나가고
그것은 실행이 아니다(실측에서 그 꼴을 한 번 봤고 다시 돌렸다).

```
### CTRL_EXIT=0        # :app:test(--rerun) 초록
### CTRL2_EXIT=0       # :workflow:test(--rerun) 초록 — 로그에 FROM-CACHE 가 없다
```

### 5c. test 쪽 등재 둘 — 빼면 붉는가

같은 방식으로 잰다. 등재 한 줄만 빼고 그 게이트를 돌린 뒤 되돌리고,
`git status --porcelain -- <그 두 파일>` 이 **빈 출력**임을 확인했다.

비교 허용(`ConstantTimeComparisonStructureTest`) — 어휘와 이름 집합에서 `BranchFreshnessResponse`
두 줄을 뺐다:

```
ConstantTimeComparisonStructureTest > 패키지의 어떤 class 도 허용 목록 밖에서 Intrinsics areEqual 을 쓰지 않는다() FAILED
org.opentest4j.AssertionFailedError: expected:<[]> but was:<["BranchFreshnessResponse"]>
```

계정 읽기 주체(`AccountCarrierStructureTest`) — `http/DataFreshnessController` 한 줄을 뺐다:

```
AccountCarrierStructureTest > 계정 범위 핸들러는 typed 접근자를 쓴다() FAILED
AccountCarrierStructureTest > app main 의 어디도 AccountId 를 만들지 않는다() FAILED
```

관측 쪽에만 그 이름이 있는 **집합 등식의 비대칭**이 붉은 것이다 — 즉 두 등재는 「적어 두니 조용해
졌다」가 아니라 **없으면 게이트가 그 자리를 이름으로 지목한다**.

### 5d. clean-tree 게이트 — 산출물이 전부 커밋됐는가

```bash
git status --porcelain -- <in_scope 경로들, 개별 인자>                      # 빈 출력
: > app/src/test/.../policy/.cleantree-control.tmp                          # 내가 만든 빈 파일 하나
git status --porcelain --untracked-files=all -- <같은 경로들>                # 1 줄
rm -f  app/src/test/.../policy/.cleantree-control.tmp                       # 지운다
git status --porcelain --untracked-files=all -- <같은 경로들>                # 0 줄
```

**빈 출력이 조용한 실패가 아니라는 대조**가 가운데 둘이다 — 같은 술어가 **내가 만든 파일 하나**에
1 줄을 내고, 그 파일을 지우면 0 으로 돌아온다. 대조는 **비파괴**다(내가 만든 임시 파일만 더하고
지운다). 산출물을 고치는 대조(절삭·덧쓰기)를 쓰지 않았고 `checkout --`·`clean -fd` 도 돌리지
않았다(그 둘은 미커밋 산출물과 신설 파일을 지울 수 있다).

## 6. 알려진 제한

① **요청이 둘이라 두 응답이 같은 순간을 보지 않는다**(제안 목록 · 신선도). 최악은 한 주기 어긋남이고
원자성을 주장하지 않는다. 화면은 어느 쪽이 없어도 거짓을 말하지 않는다 — 신선도가 없으면 그 줄을
그리지 않고, 빈 제안의 문면은 `NO_OPEN_NOTICES` 에서 **「확인하지 못했다」로 간다**(나머지 세 상태는
앞 판 그대로다 — 그 셋은 신선도와 무관하다). 앞 판의 이 문단은 그 하나까지 「앞 판 그대로」라고
적었고 r2 의 거동과 어긋났다(cr N-6).

② **판정의 뜻은 「그 날짜까지 수집이 성공했다」이고 「그 날짜의 공고가 다 들어왔다」가 아니다.**
빈 응답을 받은 날도 슬롯 행이 서므로 덮인 것으로 센다(`OPEN-17C-FRESHNESS-AXIS-IS-REFERENCE-DATE`).

③ **지원 범위 다섯 칸은 wire 에 닿지만 오늘 어느 화면도 그리지 않는다.** 소비자는 17A 의 데이터 범위
패널과 17M(공개 투영)이고, 17C 는 그 패널을 오늘의 공고에 복제하지 않는다(D-9). 그 칸들이 비는 변경을
막는 것은 계약 대조 test(키 집합 등식 · 닫힌 어휘 여섯)다. **그 사실은 `milestone-17.md` 의 결과 문단에도
있다** — 계약이 요구한 칸은 두고, 읽는 자리가 없다는 것을 숨기지 않는다(「소비자 없는 표면」 규율의 처분).

④ **「내 제안 평가 시각」은 반만 섰다**(`OPEN-17C-EVALUATION-RUN-LEDGER`). 알림을 낳는 평가 run 의
계정별 원장이 없어 사유 한 칸으로 낸다.

⑤ **`JdbcCollectionCoverage` 의 집계 둘이 어긋나면 `error` 를 던진다**(둘 다 비거나 둘 다 있다).
그 자리는 같은 질의의 두 집계라 어긋날 수 없고, 어긋나면 표의 전제가 깨진 것이라 조용히 한쪽만
내지 않는다. **business control flow 가 아니다**(판정 불가가 아니라 불가능한 상태다).

⑥ **개찰 결과 갈래의 「돌았는가」를 이 표면이 말하지 않는다.** 그 갈래는 성숙 지연 캠페인이라 날짜
지연으로 재지 않으므로(`NOT_JUDGED` + 사유), 그 갈래가 **멈춘** 상태는 날짜 축에 나타나지 않는다 —
그 사실의 축은 unit 실행이고 17K 의 몫이다(`OPEN-17C-OPENING-BRANCH-NOT-JUDGED`).

⑦ **덮임의 바는 집합이 아니라 계수다 — 잘린 누락은 잡고 흔적 없는 누락은 잡지 못한다.**
`collection_run` 에 업종 칸이 없어 「**잘림으로 끊기지 않은 연속 성공 구간**에 잘리지 않은 행이 요구
수만큼 있는가」로 센다. **r1 의 바는 이 사각이 가장자리가 아니라 운영 기본 경우였다** — timer 가 하루
두 번 돌고 창이 `--days-back 1` 이라 조회일 하나에 run 이 두 번 이상 닿으므로, 그 날의 성공 행을 세는
술어는 한 업종이 매번 잘려도 찼다. r3 이 그 경우를 막는다.

**구간의 경계는 잘린 행뿐이고 수집 호출의 경계가 아니다**(수정 r3 · vr G1 — 표에 호출을 묶는 칸이
없으므로 질의가 호출을 알 수 없다). 즉 구간은 **호출을 건넌다**. 그래서 **남는 사각은 「행을 남기지
않은 업종」**이다: 같은 업종이 **여러 호출에서** 성공하고 다른 업종이 그 사이에 잘린 행조차 남기지
않으면 구간이 바를 채운다. 그 꼴이 생기는 길은 ⓐ 슬롯에서 예외로 run 이 죽거나 프로세스가 끊길
때(회계가 안 남는다 — **둘 다 unit 실패라 `OnFailure` 경보가 뜬다**) ⓑ **단일 업종 수동
run**(`--categories construction`)을 두 번 이상 돌릴 때(경보 없음)다. 잡으려면 수집 기록에 **슬롯
축**이 필요하다(마이그레이션 — 후속, `OPEN-17C-COVERAGE-SLOT-COUNT-NOT-SET`).

그 사각의 **증인으로 특성 test 하나**를 어댑터 test 에 뒀다(검증 레인의 실 PostgreSQL probe 꼴 —
두 호출의 같은 업종 성공 + 다른 업종 무행 → 덮임, 이름이 「현 거동」임을 말한다). 계약 문면도 「모든
업종이 들어왔다」를 뜻하지 않는다고 적고(`coveredThrough` description), 화면 문면은 판정 낱말 +
「<날짜>까지」뿐이라 업종 전수를 함의하지 않는다.

**앞 판의 이 문단은 술어를 「한 호출 안의 연속 성공」으로 적었고 그것은 거짓이었다** — 구현은 그때도
호출을 건넜다(거동이 아니라 문면의 결함이었고, r4 에서 걷었다).

⑧ **덮임 질의에 `source_endpoint` 색인이 없고**(`OPEN-17C-COVERAGE-QUERY-NO-ENDPOINT-INDEX`), **계약
test 의 spec 읽기 보조가 공용 자리와 사본으로 함께 있다**(`OPEN-17C-OPENAPI-READER-COPIES`). 둘 다
마이그레이션·정리 전용 후속이고 이 slice 의 범위 밖이다.

⑨ **반대 방향의 거짓 하나 — 업종이 호출마다 번갈아 잘리면 다 받은 날이 덮이지 않는다**(vr G2).
`공사 성공 · 용역 잘림 → 공사 잘림 · 용역 성공` 인 날은 두 업종을 각각 한 번씩 다 받았지만 구간이
하나씩으로 쪼개져 바에 못 미친다. 안전한 방향의 거짓이고(없는 것을 있다고 말하지 않는다), 다음 날
run 이 같은 조회일을 다시 걸으므로 허용 지연 1 일 안에서 일시적이다.

⑩ **`finished_at` 동률에서는 `id` 순서가 구간 경계를 정한다**(vr G3). 정렬이 `(finished_at, id)` 라
판정은 **결정적**이지만, 같은 시각에 성공과 잘림이 서면 어느 쪽이 먼저인지에 따라 답이 갈린다. 수집이
`flock` 으로 직렬이고 한 run 의 슬롯도 순차라 실제 동률은 사실상 없다.
