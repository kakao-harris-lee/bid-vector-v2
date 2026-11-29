# M16 / 16C — 실행과 결과

base: `79873c55293121c85e1503d3f00e2942cba43457` (main, PR #213 머지 커밋)
head: `c97f0475b250bf4ba34019fdea1bcaddd43909b8` (main `10339dfd5`(PR #214) 을 들인 **병합 커밋** = 마지막 산출물 커밋 · #215 병합과 r2 수정 전부를 담고 있다 · evidence 커밋은 그 뒤에 온다)

**acceptance 의 정본은 PR head 의 CI 다**(r1 cr A-H2 의 처방 2). evidence 커밋은 구조상 마지막 산출물
커밋 **뒤에** 오므로 아래 로컬 실측은 그 evidence 커밋을 보지 못한다 — 로컬 전건이 덮는 것은
**산출물**(코드·마이그레이션·게이트·장부)이고, 그 뒤 evidence 편집이 바꾸는 것은 이 파일들뿐이다.

## acceptance

| 명령 | 결과 |
|---|---|
| `./gradlew check --continue` | **BUILD SUCCESSFUL in 38m 18s** (실패 task 0) |
| (CI) container job 전건 | PR head 의 CI 가 정본 — 로컬에서는 돌리지 않는다 |

**r1 수정 라운드 뒤 다시 돌렸다**(r1 cr A-H2 의 처방 1). 그 지적이 맞았다 — 앞 판의 전건은 마지막
산출물 커밋(게이트 술어 변경·새 test·새 런타임 의존)을 **한 번도 안 본 판**에서 돌았다. 지금 표의
결과는 이 round 의 **마지막 산출물 커밋**에서 돈 것이고, 그 앞에 표적 게이트를 먼저 돌렸다.

**r2 수정 라운드 뒤 또 한 번 돌렸다**(승인 전 일괄 — medium 넷·low 넷). 그 전에 표적 게이트를 먼저
돌렸고, 전건은 겹치지 않게 전경으로 한 번 돌았다.

**main 을 두 번 들였다**(팀장 지시 · 둘 다 움직이는 `origin/main` 이 아니라 고정 SHA):
`625d7f037`(PR #215 · 16A1)을 r1 전건 앞에, `10339dfd5`(PR #214 · 16A)를 r2 종결 뒤에. 지금 표의
결과는 **두 번째 병합 커밋**에서 돈 것이다. 병합 뒤 확인은 종료 코드가 아니라
**양쪽 본문이 다 남았는가**로 쟀다: 겹친 공유 파일 넷에서 **양쪽 추가 줄 유실 0**(내 7+62+19+16 ·
상대 6+9+6+25 를 각각 축어로 재검색) · properties 중복 키 0 · 목록 항목 중복 0 · 등재 정렬 위반 0 ·
부모 둘 · 전 모듈 compile 초록. 「충돌 0 자동 병합이 같은 본문을 접는다」가 이 저장소의 교훈이라
계수로 봤다.

두 번째 병합(16A)에서 더 본 것 둘: **16A 가 들인 7C⑤ 게이트 파일 둘이 병합 뒤에도 main 과 바이트로
같은가**(`git diff --quiet` 로 확인 — 내 r1 복원이 그 파일을 base 꼴로 되돌렸으므로 16A 의 새 판이
온전히 이겼는지가 축이다) · **내 생성 자리 등식 둘이 16A 가 들인 클래스와 함께 서는가**(그 등식은
production 전수를 훑으므로 새 클래스가 저장소를 지으면 붉다 — 표적 게이트와 전건 둘 다 초록).

`--continue` 로 돈 이유: 한 번에 **전수 목록**을 받기 위해서다(첫 빨강에서 멈추면 「그 밖은 통과」가
미측정이 된다). 마지막 run 의 실패 task 는 0 이라 그 선택이 결과를 바꾸지 않는다.

모듈 단위로 먼저 돌린 것: `:workflow:check` · adapters 의 lint·게이트 묶음 · 표적 test. **모듈이
전부 초록이어도 전건이 더 잡았다** — 파일 이름↔단일 선언, 한 파일 함수 수, 장부 열 정렬, 잠금 선언
등재, 파일 500 줄 둘, app 층 의존, `@Primary` 중복, 생성 자리 등식. 그것이 이 slice 에서 「부분
게이트는 안 돌린 것과 같다」가 관측된 자리다.

**r1 수정 라운드에서 같은 일이 한 번 더 났다**: 표적 게이트(architecture·wiring·ml·migration test)가
전부 초록인 판에서 전건이 셋을 잡았다 — import 사전순, `}` 앞 빈 줄, 미사용 import, 그리고
`.kts` 람다 50 줄(BOM 사유 주석이 `dependencies {}` 블록을 53 줄로 밀었다). 고치고 전건을 다시 돌려
초록을 받았다.

**버린 측정 하나**: 전건 1차가 돌는 중에 2차를 띄워 두 빌드가 같은 worktree 에서 겹쳤다. 1차의
`:app:test` 가 `FlywayException: Unable to calculate checksum of V28…`(이 slice 가 만지지 않은 파일)로
대량 실패했다 — `build/resources` 를 서로 덮은 결과다. `bv-build.sh` 는 **호스트 자리**만 직렬화하고
같은 프로젝트의 동시 빌드는 막지 않는다. 그 run 의 결과는 버렸고 위 표의 수는 **겹침 없이 단독으로
돈 run** 의 것이다.

## 완료 기준

| 기준 | 증인 | 결과 |
|---|---|---|
| 1 꺼짐 = 조립이 지금과 같다 | `MlShadowWiringTest`(빈 0 · 켰는데 주소 없으면 기동 실패) · `EvaluationCommitShadowLineTest`(줄 0) · 기존 평가 test 전건 | 초록 |
| 2 켜짐 = 결말 다섯이 각각 한 행 · 후보 결과는 꺼짐과 값으로 같다 | `ShadowRecordingMlAnalysisTest`(값 등식 · 던지는 판 · 기록 실패 판 · 취소 전파 · 계수) · `JdbcMlShadowRecordStoreTest`(DB 왕복 · 어휘 등식 · 추가 전용 두 겹) · `MlShadowWiringTest`(켜짐 조립) | 초록 |
| 3 실 서빙 + 복원 DB 사본에서 「예측됨」 한 행 이상 | 아래 「완료 기준 3 실측」 | **섰다 — `PREDICTED` 한 행** |
| 4 마이그레이션 V31 · 기존 표 무접촉 · 되돌림 실측 | `CleanMigration*` 다섯(표·열·CHECK·색인·권한·트리거) · `MigrationLockTimeoutTest` · `RetentionRegistrySchemaEqualityTest` · `rollback.md` | 초록 |

## 완료 기준 3 실측 — 실 서빙 · 복원 사본 · 출하 jar

환경: 예행 사본 볼륨을 **읽기 전용으로 복사**해 내 postgres 를 띄웠고(원본 컨테이너·볼륨에 쓰기
0 — 다른 레인이 읽는 중) 서빙은 **실 컨테이너**(`bidvector/ml-serving:local`, readiness READY),
앱은 **출하 jar**(`java -jar`, 운영 조립 그대로 · `mode=once`). 운영 compose 는 만지지 않았다.

사본의 상태: Flyway 판 30 → 앱이 **V31 을 적용**했다(사본에만). 공고 25,498 · 승격 개찰 24,000 ·
**계정 0 · 전략 0** 이라 운영자 설정(계정 하나 + 감시 업종 하나 + 임계 둘)을 사본에 심었다 — 그
축은 조달 사실이 아니라 설정이고, 표본은 **실제 승격 행**이다. 마감이 지나지 않은 공고가 사본에
**정확히 하나**(업종 `80909028`, 기초금액 있음)이고 그 업종의 승격 개찰이 108 건이다.

| 축 | 켬 | 끔 |
|---|---|---|
| 시작·마침 줄 | `candidates=1 reached=1 bidNow=0 … exit=0` | **바이트 동일**(diff 0) |
| shadow 줄 | `attempted=1 predicted=1 unmeasurable=0 unavailable=0 samplesUnavailable=0 baseAmountAbsent=0 probeFailed=0 recordFailed=0 elapsedMillis=682` | **없다** |
| 기록 행 | 1 (`PREDICTED`) | 늘지 않는다(1 그대로) |

기록된 행: `PREDICTED` · 표본 11 · 제외 합 97 · `rate_base` 0.87820000 · `fitness` 0.99074297 ·
불확실성 표본 10 · release `distribution/inference-v1`(`DERIVED` — 아티팩트 없는 분포 엔진이라
dataset 공백이 허용되는 그 가지다) · 소요 682ms.

**그래서 D-16C-1 이 출하 조립에서도 측정됐다** — 같은 DB·같은 공고에서 켬/끔의 판정 줄이 바이트로
같고 `bidNow=0` 이 그대로다(ML 판정은 사다리에 닿지 않았다). 끔 쪽은 행을 더하지 않는다.

**뒤처리**: 내가 만든 컨테이너 둘·네트워크·볼륨 사본·이미지 태그를 지웠다(잔존 0 실측). 옆 레인의
`m16-16a0-pg-subset`·`m16-16a0-pg-full` 은 그대로 돈다.

## 이미지 게이트 실측 (계약 갱신 ③ 이 요구한 자리)

전송 구현을 더한 뒤 **두 게이트를 직접 돌렸다** — 둘 다 통과이고 허용 목록에 아무것도 넣지 않았다.

| 축 | 값 |
|---|---|
| bootJar | 54,522,901 → 65,488,209 bytes (+10,965,308) · `BOOT-INF/lib` 103 → 105 |
| bootJar 적재 확인 | `jar tf` → `BOOT-INF/lib/grpc-netty-shaded-1.84.0.jar` · `perfmark-api-0.27.0.jar` **실림**(묶음 전수 105) |
| 이미지 위생 | size 358,205,529 / cap 450,000,000 → 통과 |
| 취약점 | trivy 0.75.0 · 차단 후보(HIGH·CRITICAL, only-fixed) **0** · 미등재 **0** → 통과 |

## 게이트 변이 실측

게이트 술어를 바꾼 커밋 둘의 **잡는 힘**을 변이로 쟀다. 변이는 **바꿔치우기**다(더하기만 한 변이는
초록이 되고 그 초록은 아무것도 말하지 않는다). 변이 전 트리는 커밋돼 있었고(`git status` 빈 출력)
적용은 `git diff --numstat` 으로, 되돌림은 `git restore` 로 확인했다.

| 변이 | 무엇을 바꿔치웠나 | 결과 |
|---|---|---|
| 1 | 포트 구현 허용 목록에 **실 분석 타입**을 넣는다 | 붉음 — 「구현 축이 잡는다」 단언이 빈 목록으로 떨어진다 |
| 2 | 쌍 술어를 **대상만** 보도록(참조자 무시) 바꿔치운다 | 붉음 — 「쌍 허용은 그 참조자에게만 열린다」가 떨어진다 |
| 3 | 생성 자리 등식에 **셋째 배선**을 넣는다 | 붉음 — 등식이 관측 집합과 어긋난다(집합을 실제로 잠근다) |
| 4 | 표본 조회 어댑터가 **쓰기 멤버를 참조**하게 한다 | 붉음 — 쓰기 부재 단언이 그 호출을 **합성 클래스에서도** 집는다 |

변이 4 가 그 판의 요점이었다: 메서드 참조(`::persist`)는 합성 클래스의 호출이 되는데 그 자리도
술어가 봤다. 되돌린 뒤 초록을 다시 쟀다.

**그 넷은 r1 에서 걷힌 술어를 쟀다.** 변이 1·4 가 겨눈 쓰기 부재 호출 술어는 지금 없다(r1 이 구성으로
바꿨다). 그 표를 이력으로 남기는 이유는 **심은 변이가 전부 붉어도 술어가 닫혔다는 뜻이 아니었다**는
사실이 이 slice 의 교훈이기 때문이다 — verifier 와 code-reviewer 가 그 표 밖에서 두 갈래를 뚫었다.

**r2 가 지금 술어를 쟀다**(각각 바꿔치운 변이 · 되돌린 뒤 초록 재측정):

| 변이 | 무엇을 바꿨나 | 결과 |
|---|---|---|
| 5 | shadow 배선이 읽기 구현 대신 **저장소**를 짓는다(vr R2-F1 의 VR-N) | 붉음 — 공고 축 생성 자리 등식이 `[CollectionWiring, MlShadowWiring]` 으로 어긋난다 |
| 6 | 읽기 구현이 **다른 이름으로** 쓰기 능력을 내준다(vr R2-F3 의 R-expose) | 붉음 — 멤버 집합 등식과 생성 자리 등식이 **둘 다** 잡는다 |
| 7 | 표본 조회를 기초금액 확인 **앞**으로 옮긴다(vr R2-F2 가 재현한 그 변이) | 붉음(`expected:<0> but was:<1>`) — **앞 판에서는 초록이었다**: 그 test 의 공고에 업종이 없어 조회가 먼저 빠졌다 |
| 8 | 같은 손잡이로 두 번 돌린다(멱등이 버린 쓰기 · vr R2-F4) | 계수에 남는다 — 결말 둘 · 행 하나 · `recordDuplicate` 1 |

변이 7 이 이 라운드의 교훈이다: **변이가 붉다는 것은 그 test 가 민감하다는 뜻이고, 무엇에 민감한지는
말하지 않는다.** r1 의 「호출 0」은 변이와 무관하게 0 이었다 — 통제군을 같은 파일에 뒀는데도 둘이
**두 축에서** 달라(업종·기초금액) 비교가 성립하지 않았다. 지금은 업종이 같고 기초금액만 다르다.

## 설계 검토 우회 ⓐ~ⓕ — 무엇이 막는가

| 우회 | 막는 것 | 층 |
|---|---|---|
| ⓐ shadow 결과가 반환값에 섞임 | `PricePathOutcome` → `MlAnalysisOutcome` 변환 함수가 `OpportunityAnalysis.predictionFacts`(private) 밖에 없다 · 기록 포트는 `Unit` 을 낸다 · 래퍼가 **안쪽을 먼저 불러** 반환값을 확정한 뒤 shadow 를 부른다 | 타입 + 값 등식 test |
| ⓑ 밖에서 다른 안쪽을 꽂음 | 래퍼가 안쪽을 **인자로 받지 않는다**(타입 안에서 자리지킴 고정) · 래퍼가 `internal` 이라 app 이 이름을 적을 수 없다 · 손잡이 생성자도 `internal`(public 이면 임의 분석기를 싸서 커밋 run 에 먹인다) | 컴파일 + ArchUnit |
| ⓒ 취소를 삼킴 | `CancellationException` 을 먼저 다시 던진다(기록 쓰기 자리도 같다) — 그 밖의 예외만 계수로 접는다 | 코드 + test |
| ⓓ 켜짐의 허용 집합이 꺼짐에도 열림 | 쌍 축(참조자마다) + 포트 구현 가능성 축. **구현 집합은 지금 그대로다** — 래퍼가 `internal` 이라 app 이 이름 붙일 수 있는 `MlAnalysisPort` 구현이 하나도 늘지 않았다 | ArchUnit(술어 변경 → 표적 재검증) |
| ⓔ 예측 요청 조립의 사본 | `PricePathStage` 한 자리 · `predictionRequestFor` 는 `internal` · 두 경로가 같은 `evaluate` 를 지난다 | 컴파일 + 값 등식 test(trace 축만 다른 같은 요청) |
| ⓕ 표본 조회가 run 을 늘림 | `elapsed_millis` 열 + run 끝 줄의 합 · 후보 집합이 **같다**(래퍼가 `analyze` 호출 지점에 있어 분석 예산·후보 상한·screening 을 이미 지난 후보만 받는다) | 값 + 계수 |

## 값 획득 축 — 새 public 표면 전수

| 표면 | 모듈 | 가시성 | 밖에서 무엇을 얻는가 |
|---|---|---|---|
| `PricePathStage` 주 생성자 | workflow | `internal` | 정책 둘을 밖에서 꽂는 길이 없다(공개 보조 생성자는 포트 둘 + 시계) |
| `PricePathStage.evaluate` | workflow | `internal` | `ResolvedPolicies` 가 `internal` 이라 다른 모듈은 해소된 정책을 지어 넘길 수 없다 |
| `PricePathStage.probe` | workflow | public suspend | 가격 경로를 읽기만 한다 — 사다리·알림 타입을 만들 능력이 없다 |
| `PricePathOutcome`(5) · `SampleTally` | workflow | public | 값 운반체. 판정 타입으로 가는 변환 함수가 없다 |
| `MlShadowRecord` · `MlShadowRunId` | workflow | public | 기록 행의 값 |
| `MlShadowRecordPort` | workflow | public, **반환 `Unit`** | 기록 결과가 판정으로 흐를 자리가 없다 |
| `MlShadowHandle` | adapters.ml | public, **생성자 `internal`** | 분석기를 **포트 타입으로만** 내준다 · 계수 스냅숏 · `close()` |
| `openMlShadow` | adapters.ml | public | 주소·DataSource·포트 둘·시계로 한 벌을 연다. 공백 주소를 거부한다 |
| `MlShadowCounts` | adapters.ml | public data | 읽기 전용 값 |
| `JdbcMlShadowRecordStore` | adapters.ml | public | INSERT 하나. 예외를 접지 않는다(접는 자리는 래퍼) |
| `ShadowRecordingMlAnalysis` | adapters.ml | **`internal`** | app 이 이름을 적을 수 없다 — 「꺼짐의 집합」이 문면 그대로 남는다 |
| `MlShadowProperties` · `MlShadowWiring` | app | public(Spring) | `enabled` 기본 `false` · 켰는데 주소 없으면 기동 실패 |
| `NoticeReader` · `OpeningResultReader` | procurement | public `fun interface` | **`find` 하나뿐**이다 — 쓰기 멤버가 없으므로 받은 쪽이 그 저장소에 쓸 능력이 없다. 저장소 포트가 이 둘을 이어 기존 호출부는 무변경 |
| `JdbcNoticeReader` · `JdbcOpeningResultReader` | adapters.persistence | public | 읽기 포트의 구현. 복원은 저장소와 **같은 `internal` 함수**를 부른다(사본 없음) · 저장소 포트를 **잇지 않는다** · **공개 멤버 집합이 읽기 포트와 같다**(r2 — 다른 이름으로 쓰기를 내주는 길도 막힌다) |
| 기초금액 세 칸 | V31 | DB 열 | 그 run 이 본 기초금액을 16F 가 읽는다. `PREDICTED` 아닌 행에서는 NULL 이어야 하고(짝 CHECK) 금액에는 하한이 있다(r2) · `created_at` 은 여전히 쓰기 권한 밖 |
| `JdbcMlShadowRecordStore.droppedDuplicates()` | adapters.ml | public | 버린 쓰기의 누적 수를 **읽기만** 한다. 그 수가 기록 port 의 반환이 아니므로 판정으로 흐를 자리가 여전히 **타입에 없다**(우회 ⓐ 유지) |
| `MlShadowCounts.recordDuplicate` | adapters.ml | public 값 | run 끝 줄이 싣는 수. 값이라 밖에서 계수를 고칠 수 없다(기존 여덟 칸과 같은 성질) |

「경계로 처리」 행: 없다 — 위 `internal` 넷은 전부 **컴파일이 거부하는 것**으로 실측했다(모듈 밖
호출이 컴파일되지 않는다; `adapters` 가 `PricePathStage.evaluate` 를 부르지 못해 `probe` 를 지난다).

**읽기 포트가 밖에 허락하는 것**(r1 뒤 갱신): `find(NoticeId)` 하나다 — 공고/개찰 한 행을 **읽는
것**. 허락하지 않는 것: 쓰기(그 멤버가 없다) · 일괄 조회(축이 단건이다) · 트랜잭션 경계(연결을 쥐는
자리가 구현 안이다). 읽기 전용 **구현**이 더 허락하는 것은 없다 — 생성자가 `DataSource` 하나이고
그 값으로 할 수 있는 것은 그 `find` 뿐이다(저장소 포트를 잇지 않으므로 캐스팅으로 쓰기에 닿는 길도
없다 — 그 사실을 `CanonicalReadOnlyTypeTest` ③ 이 잰다).

## 알려진 제한

① **출하 jar 에 gRPC 전송 구현이 없었다 — 계약 갱신 ③ 으로 닫혔다.** 전송 구현 좌표가 adapters 의
test 의존에만 있어 app 런타임에 소켓 전송이 없었다(지금까지 production 이 채널을 연 적이 0 이라
닿지 않은 구멍). `app/build.gradle.kts` 에 `runtimeOnly`·`testRuntimeOnly` 로 더했고 — **컴파일
classpath 에는 들이지 않는다**(조립 근이 채널 타입을 쥐지 않는 설계) — 두 이미지 게이트를 실측해
통과를 확인했다(위 표).

② **완료 기준 3 의 후보는 하나였다.** 사본의 마감 전 공고가 하나뿐이라 결말 분포를 넓게 재지
못했다 — 「예측됨」이 선다는 것과 그 값의 꼴은 측정됐고, **사유 분포**(측정 불가·표본 공급 불가가
운영 자료에서 어떤 비율인가)는 16A 가 켜져 공고가 쌓인 뒤에 재는 축이다. 그래서 아래 ③ 의 예상
(공사 공고 → 표본 0 → 측정 불가)은 이 slice 가 **확인하지 못했다**.

③ 공사 공고는 업종 코드가 비어 표본 조회 축이 서지 않는다(`OPEN-6F9-ML-CATEGORY-CODE-SPACE`) —
그 공고는 **표본 0 건으로 예측을 시도**하고(D-4B7-3: 조회를 하지 않고 0 건으로 접는다) 서빙이
`InsufficientSamples` 로 답할 것이다. 즉 「표본 공급 불가」가 아니라 **「측정 불가」로 집계된다**.
계약 「알려진 제한」의 문면을 이 사실로 읽는다. 그 수 자체가 산출이다.

④ 분류 근거(`ProvenanceJudgement` 봉투)는 여전히 호출부에서 버려진다 — V31 이 적는 것은 예측의
답이고 표본마다의 판정 근거가 아니다(`capability-map.md` 의 해당 줄을 그렇게 정정했다).

⑤ 운영에서 켜려면 서빙이 떠 있어야 한다 — 16E.

⑥ `fitness` 는 계약이 범위를 규정하지 않아 부호·크기 제약을 두지 않았다(`PriceFitness` KDoc). 열은
`NUMERIC(20,8)` 이므로 그 정밀도를 넘는 값은 **INSERT 가 거부**한다 — 그 실패는 판정을 막지 않고
(래퍼가 접는다) `recordFailed` 계수에 남는다. 즉 그 값이 오면 그 행만 사라지고 run 은 성공한다.

⑦ **7C⑤ 등식은 base 꼴로 돌아갔다**(계약 갱신 ⑤). r1 이 그 완화의 보상 측정(쓰기 호출 0)을 두
갈래로 뚫었고 — 배선이 자기가 지은 저장소로 직접 호출 · 다른 모듈 도우미 경유 — 처방은 술어를
넓히기가 아니라 **쓰기 능력을 타입에서 걷는 것**이었다. 지금 그 자리를 지키는 것은 생성 자리 등식
(base 꼴)과 `CanonicalReadOnlyTypeTest`(타입 멤버 교집합 0 · 멤버 수 래칫 · 구현이 저장소 포트가
아니다) 둘이다.

⑧ **`Error` 는 run 을 끝낸다**(r1 vr F5 · cr A-M2). D-16C-5 「shadow 는 run 을 죽이지 않는다」는
`Exception` 에만 선다 — `NoClassDefFoundError`·`LinkageError`·`OutOfMemoryError` 류는 접히지 않고
판정 경로로 올라간다. 저장소 규율이 business control flow 에서 `Throwable` 을 접는 꼴을 금지하므로
**지금은 접지 않는다**. 16E 가 운영에서 켜기 전에 그 처분을 다시 본다.

⑨ 요청 정책 축(`objective`·`releaseSelector`)과 기초금액 **출처 라벨**은 행에 없다(r1 cr B-L3).
`created_at` + 효력일 정책 표로 재구성 가능하지만 그 재구성은 **코드 이력 읽기**를 요구한다. 16F 가
채점 단위를 release 로 가르면 충분하다는 판단이다.

⑩ 완료 기준 3 의 후보가 **하나**라 결말 분포는 미측정이다(r1 cr OQ-2 가 evidence ② 의 자진 등재를
확인했다). 「예측됨이 선다」와 값의 꼴만 쟀고, 공사 공고 → 표본 0 → `UNMEASURABLE` 예상은 이 slice 가
**확인하지 못했다**. 16E 가 운영에서 켤 때 **첫 run 의 결말 분포**를 보고 축으로 잡는다.

⑪ 표본 자격·출처 분류가 **출하에서 처음 돈다**(r1 cr OQ-3). 분류 자체는 읽기 전용 순수 계산이고 쓰기
축은 읽기 포트가 타입으로 막는다. 남는 축은 **부하**다 — 후보 × 계정 수만큼 표본 조회가 더 나간다
(중복 허용은 계약 갱신 ① 의 결정). `elapsed_millis` 와 끝 줄 합이 그것을 보이게 한다. 16E 가 운영
자료 규모의 소요를 보고 후보 상한·계정 수와 함께 판단한다.

⑫ **경계 밖 하나**(r2 verifier 가 등재): shadow 조립이 쥔 `DataSource` 로 canonical 표에 **SQL 을
직접 쓰는** 길은 타입 게이트의 경계 밖이고 DB 권한도 막지 않는다(앱 역할에 그 표의 INSERT 가 있다 —
수집이 쓴다). 읽기 포트·읽기 구현·생성 자리 등식이 닫는 것은 **port 와 구현을 지나는** 경로다.
닫으려면 조립이 `DataSource` 대신 질의 단위 포트만 받아야 하고(표본 조회·기록 저장소 둘이 지금 그
값을 받는다) 그것은 이 slice 의 범위가 아니다. **지금 그 길을 막는 것은 코드 리뷰와 이 문장이지
구조가 아니다.**

## OPEN (이 slice 가 등재하고 닫지 않는다)

- **`OPEN-16C-ML-PORT-INTERMEDIARY`**(r1 vr F3) — 의존 게이트가 없는 adapters 축(retention·access·
  bidding·notificationinbox·result·snapshot)의 중개자가 실 gateway 를 참조하고 판정 포트 타입으로
  돌려주면 app 쪽 두 축이 **초록이다**(verifier 재현). **base 에도 있던 구멍**이고 이 slice 가 넓히지
  않았다 — 계약 갱신 ② 의 「축별 게이트가 이미 막는다」는 그래서 **틀렸고** 갱신 ⑤ 가 정정했다.
  닫는 것은 그 여섯 축에 의존 게이트를 세우는 일이다.
- **`OPEN-16C-SHADED-NETTY-TRACE`**(r1 cr B-M3) — 출하에 들어온 전송은 **shaded** netty 다. 내부
  netty 버전이 카탈로그·BOM 에 **이름으로 나타나지 않고**(`grpc-java` 핀으로만 함께 움직인다) 좌표
  매칭 스캐너에 그 내부가 보이지 않을 수 있다. 실측은 정직하게 돌았고 허용 목록에 아무것도 넣지
  않았다 — 다만 「차단 후보 0」이 부분적으로 그 가림을 반영할 가능성을 배제할 수 없다.
- **`OPEN-16C-PAIR-AXIS-GRANULARITY`**(r1 vr F6) — 쌍 축의 단위가 **클래스**라 Kotlin 파일 facade 에
  나중에 생기는 공개 top-level 함수 전부가 함께 열린다(verifier 재현에서 초록). 닫는 것은 그 파일의
  공개 함수 집합을 등식으로 잠그거나 대상을 메서드 단위로 두는 일이다.
- **`OPEN-16C-CONSTRUCTION-SITE-GRANULARITY`**(r3 vr R3-F1) — 생성 자리 등식의 해상도가 **클래스
  단위**다. 그래서 등재된 그 클래스 **안에서** 생성 자리가 늘어나는 변화(같은 배선이 저장소를 한 번
  더 짓거나, 다른 메서드에서 짓는 경우)는 집합이 그대로여서 조용하다. 지금 그 클래스들은 저장소를
  한 자리에서만 짓지만 그 사실은 등식이 아니라 **읽기로** 확인된다. 닫는 것은 대상을 메서드 단위로
  두거나 호출 수까지 등식에 넣는 일이고, 그러면 7C⑤ 의 꼴(이 저장소의 관례)에서 벗어난다 —
  해상도를 올릴지는 그 관례를 쓰는 다른 축과 함께 결정할 일이다.
- `OPEN-16C-OPENING-READ-PORT` 는 **닫혔다** — 계약 갱신 ⑤ 가 이 slice 로 당겼고 읽기 포트가 섰다.

## 비활성화

`bidvector.ml.shadow.enabled` 를 주지 않거나 `false` 로 둔다. 그러면 `MlShadowWiring` 전체가 올라오지
않아 채널·gateway·표본 어댑터·기록 저장소·래퍼가 **서지 않고**, 평가 커밋 run 은 `@Primary` 자리지킴을
받고 run 끝 줄도 늘지 않는다. 운영 env 에 그 키가 **아직 없다**(16E 가 넣는다) — 즉 반입된 release 는
기본 꺼짐이다. 표를 버리는 절차는 `rollback.md`.
