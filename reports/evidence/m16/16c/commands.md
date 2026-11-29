# M16 / 16C — 실행과 결과

base: `79873c55293121c85e1503d3f00e2942cba43457` (main, PR #213 머지 커밋)
head: `b7b9012d7f7966ffd340c1c9f3db105085f844b8` (마지막 산출물 커밋 — evidence 커밋은 그 뒤에 온다)

## acceptance

| 명령 | 결과 |
|---|---|
| `./gradlew check --continue` | **BUILD SUCCESSFUL in 38m 6s** (실패 task 0) |
| (CI) container job 전건 | PR head 의 CI 가 정본 — 로컬에서는 돌리지 않는다 |

`--continue` 로 돈 이유: 한 번에 **전수 목록**을 받기 위해서다(첫 빨강에서 멈추면 「그 밖은 통과」가
미측정이 된다). 마지막 run 의 실패 task 는 0 이라 그 선택이 결과를 바꾸지 않는다.

모듈 단위로 먼저 돌린 것: `:workflow:check` · adapters 의 lint·게이트 묶음 · 표적 test. **모듈이
전부 초록이어도 전건이 더 잡았다** — 파일 이름↔단일 선언, 한 파일 함수 수, 장부 열 정렬, 잠금 선언
등재, 파일 500 줄 둘, app 층 의존, `@Primary` 중복, 생성 자리 등식. 그것이 이 slice 에서 「부분
게이트는 안 돌린 것과 같다」가 관측된 자리다.

**버린 측정 하나**: 전건 1차가 돌는 중에 2차를 띄워 두 빌드가 같은 worktree 에서 겹쳤다. 1차의
`:app:test` 가 `FlywayException: Unable to calculate checksum of V28…`(이 slice 가 만지지 않은 파일)로
대량 실패했다 — `build/resources` 를 서로 덮은 결과다. `bv-build.sh` 는 **호스트 자리**만 직렬화하고
같은 프로젝트의 동시 빌드는 막지 않는다. 그 run 의 결과는 버렸고 위 표의 수는 **겹침 없이 단독으로
돈 run** 의 것이다.

## 완료 기준

| 기준 | 증인 | 결과 |
|---|---|---|
| 1 꺼짐 = 조립이 지금과 같다 | `MlShadowWiringTest`(빈 0 · 켰는데 주소 없으면 기동 실패) · `EvaluationCommitShadowLineTest`(줄 0) · 기존 평가 test 전건 | 초록 |
| 2 켜짐 = 결말 다섯이 각각 한 행 · 후보 결과는 꺼짐과 값으로 같다 | `ShadowRecordingMlAnalysisTest`(값 등식 · 던지는 판 · 기록 실패 판 · 취소 전파 · 계수) · `JdbcMlShadowRecordStoreTest`(DB 왕복 · 어휘 등식 · 추가 전용 두 겹) | 초록 — **단, 「Spring 조립이 채널을 여는 자리」는 아래 제한 ①** |
| 3 실 서빙 + 복원 DB 사본에서 「예측됨」 한 행 이상 | — | **막혔다 — 아래 「알려진 제한」 ①** |
| 4 마이그레이션 V31 · 기존 표 무접촉 · 되돌림 실측 | `CleanMigration*` 다섯(표·열·CHECK·색인·권한·트리거) · `MigrationLockTimeoutTest` · `RetentionRegistrySchemaEqualityTest` · `rollback.md` | 초록 |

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

「경계로 처리」 행: 없다 — 위 `internal` 넷은 전부 **컴파일이 거부하는 것**으로 실측했다(모듈 밖
호출이 컴파일되지 않는다; `adapters` 가 `PricePathStage.evaluate` 를 부르지 못해 `probe` 를 지난다).

## 알려진 제한

① **출하 jar 에 gRPC 전송 구현이 없다 — 완료 기준 3 이 이것에 막혔다.** `grpc-netty-shaded` 는
`adapters/build.gradle.kts` 의 `testImplementation` 에만 있고(저장소 전체 build 파일에서 `netty` 는
그 한 줄) app 런타임·app test classpath 에는 전송이 없다. 그래서 `ManagedChannelBuilder.forTarget`
이 **빈 생성 시점에** `ProviderNotFoundException` 으로 죽는다. 지금까지 production 에 채널을 만드는
자리가 0 이었으므로 한 번도 닿지 않은 구멍이다. 그 의존을 더하는 파일(`app/build.gradle.kts` 또는
`adapters/build.gradle.kts`)은 **이 slice 의 in_scope 밖**이고 이미지 위생 상한·취약점 허용 목록이
함께 움직일 수 있어 팀장에게 올렸다. 그래서 이 slice 가 실측한 것은 **꺼짐 축 전부**와 **켜짐의
거동**(adapters 층: 결말 다섯 · 취소 전파 · 기록 실패 · 값 등식 · DB 왕복)이고, 실측하지 못한 것은
**Spring 조립으로 채널을 실제로 여는 자리 하나**다.

② 공사 공고는 업종 코드가 비어 표본 조회 축이 서지 않는다(`OPEN-6F9-ML-CATEGORY-CODE-SPACE`) —
그 공고는 **표본 0 건으로 예측을 시도**하고(D-4B7-3: 조회를 하지 않고 0 건으로 접는다) 서빙이
`InsufficientSamples` 로 답할 것이다. 즉 「표본 공급 불가」가 아니라 **「측정 불가」로 집계된다**.
계약 「알려진 제한」의 문면을 이 사실로 읽는다. 그 수 자체가 산출이다.

③ 분류 근거(`ProvenanceJudgement` 봉투)는 여전히 호출부에서 버려진다 — V31 이 적는 것은 예측의
답이고 표본마다의 판정 근거가 아니다(`capability-map.md` 의 해당 줄을 그렇게 정정했다).

④ 운영에서 켜려면 서빙이 떠 있어야 한다 — 16E.

⑤ `fitness` 는 계약이 범위를 규정하지 않아 부호·크기 제약을 두지 않았다(`PriceFitness` KDoc). 열은
`NUMERIC(20,8)` 이므로 그 정밀도를 넘는 값은 **INSERT 가 거부**한다 — 그 실패는 판정을 막지 않고
(래퍼가 접는다) `recordFailed` 계수에 남는다. 즉 그 값이 오면 그 행만 사라지고 run 은 성공한다.

⑥ 7C⑤ 의 「canonical 개찰 저장소 생성 자리 하나」 등식을 **둘로 넓혔다**(별도 커밋). shadow 가 그
저장소를 읽기 위해 짓는 자리이고, 그 축이 지키려던 「규율 밖 쓰기 0」은 **호출 지점 측정**으로 옮겼다
(`adapters.ml` 의 `persist` 호출 0 · 같은 술어의 `find` 호출은 0 이 아니다 — 비공허성). 막힌 우회로
다섯은 그 커밋 메시지가 든다.

## 비활성화

`bidvector.ml.shadow.enabled` 를 주지 않거나 `false` 로 둔다. 그러면 `MlShadowWiring` 전체가 올라오지
않아 채널·gateway·표본 어댑터·기록 저장소·래퍼가 **서지 않고**, 평가 커밋 run 은 `@Primary` 자리지킴을
받고 run 끝 줄도 늘지 않는다. 운영 env 에 그 키가 **아직 없다**(16E 가 넣는다) — 즉 반입된 release 는
기본 꺼짐이다. 표를 버리는 절차는 `rollback.md`.
