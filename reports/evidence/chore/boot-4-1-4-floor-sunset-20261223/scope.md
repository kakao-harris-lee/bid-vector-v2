# chore boot-4-1-4-floor-sunset — Boot 4.1.4 로 올리고 JVM 보안 하한 셋을 걷는다

```yaml
milestone: chore
slice: boot-4-1-4-floor-sunset-20261223
base_sha: 985574552af9a9776af1f241f25061ff4d5dc9e4
head_sha: 정본은 PR 의 head(리뷰 요청 때 판정 SHA 로 고정)
in_scope:
  - gradle/libs.versions.toml
  - app/build.gradle.kts
  - app/src/test/kotlin/bidvector/app/packaging/BootJarSecurityFloorTest.kt
  - adapters/src/test/kotlin/bidvector/adapters/contract/GrpcKotlinStackSmokeTest.kt
  - config/quality/architecture-policy.properties
  - config/quality/gate-tests.properties
  - docs/runbook/m6-6e-operations.md
  - milestone-6.md
  - reports/evidence/chore/boot-4-1-4-floor-sunset-20261223/
out_of_scope:
  - guava 하한(grpc 전이 — Boot 와 무관)과 그 test
  - Boot 4.2.x · grpc 판 맞추기(카탈로그 grpc-java 와 계약 도구 핀 — 아래 알려진 제한)
  - config/quality/vuln-policy.properties 의 등재(새 차단 후보가 나오면 멈추고 보고한다)
  - 「Boot 4.1.1」을 실측 출처로 적은 주석 · ADR(아래 알려진 제한)
  - reports/evidence/m6/6e2c/(지난 slice 의 기록)
  - docker/ · web/ · ml-engine/ · contracts/
acceptance_commands:
  - .github/workflows/ci.yml 의 check job 이 돌리는 run 단계 전부를 그 순서로(첫 명령 ./gradlew --no-daemon check) — 로컬은 ~/.local/bin/bv-build.sh 로 감싼다
  - 전후 이미지 스캔(같은 장비 · 같은 DB · 전용 태그 하나) — :app:bootJar → docker build -f docker/app.Dockerfile → ./tools/vuln-scan-check.sh … app config/quality/vuln-policy.properties (레시피는 reports/evidence/chore/cve-tomcat-embed-20261222/commands.md) · 수정 라운드에서 BOOT-INF/lib 의 jar 이름 집합이 앞 스캔 때와 같으면 다시 스캔하지 않고 그 동일성을 적는다
  - container · mutation · web · ml-engine job 과 vuln-scan 워크플로는 CI 가 정본이다
rollback: 머지 전 — in_scope 산출물 경로를 base 에서 git restore --source=<base> --staged --worktree -- 로 · 머지 뒤 — 그 PR 의 머지 커밋 revert · 운영 되돌림은 앞 release 로의 반입(runbook m7-7f §3)
```

## 왜

운영자 승인 2026-12-22(「Boot 판올림은 추천 대로 진행」 — 표적 4.1.4 · 하한 셋 걷기 · 반입 뒤 별도 slice).
`OPEN-6E2C-BOOT-FLOOR-SUNSET` 의 조건은 서 있다. Maven Central 의 `spring-boot-dependencies` POM(2026-12-23) — 4.1.1 →
4.1.4 에서 `tomcat.version` 11.0.24 → 11.0.30 · `jackson-2-bom.version` 2.21.5 → 2.21.9 · `jackson-bom.version` 3.1.5 → 3.1.9
로 하한 셋(11.0.30 · 2.21.7 · 3.1.7)을 전부 덮는다. `kotlin` · `junit-jupiter` · `testcontainers` · `snakeyaml` 의 판은 두
BOM 에서 같고, 값이 다른 `*.version` 속성은 67 개다(`grpc-java.version` 1.83.1 → 1.84.1 이 그 가운데 하나다 — 알려진 제한).

## 결정

- **D-1 값**: 카탈로그 `spring-boot` 를 `4.1.4` 로. `architecture-policy.properties` 의 `jar.external-nested-jars` 는 같은
  판의 이름으로 — 그 줄은 Boot 를 올리면 붉도록 지어져 있다(`NestedArchivePolicyTest` 가 카탈로그의 판과 그 이름의 일치를
  단언하고 jar 내용 게이트가 배포물에서 그 이름을 찾는다). **고치기 전의 붉음을 먼저 본다.**
- **D-2 걷는 것**: 카탈로그의 `tomcat` · `jackson2` · `jackson3` 판과 좌표 다섯(`jackson2-bom` · `jackson3-bom` ·
  `tomcat-embed-core` · `-el` · `-websocket`) · `app/build.gradle.kts` 의 `platform()` 둘 · `constraints` 의 tomcat 세 줄 ·
  `systemProperty` 셋. `guava` 는 판 · 좌표 · constraint · systemProperty · test 의 단언을 그대로 둔다(걷히는 tomcat 블록에
  기대던 주석 문장 — 「위 tomcat 블록과 같다」 꼴 — 만 자립하게 고친다). `compatibilitySmoke` 의
  등재(tomcat 셋 · jackson 둘)는 남긴다 — 하한이 없어도 해석된 판이 리포트에 남아야 한다(주석만 고친다).
- **D-3 test 는 지우지 않고 주장을 바꾼다**: `BootJarSecurityFloorTest` 의 tomcat · jackson test 가 잰 것은 둘이다 —
  「선언한 하한이 배포물에 닿았는가」와 「가족이 한 판으로 정렬됐는가」. 앞의 것은 선언과 함께 사라진다. 뒤의 것은 BOM 이
  관리하는 지금도 참이고, **다음에 누가 한 좌표에만 하한을 얹는 날** 붉어야 하는 자리다. 그래서 기대값의 출처를
  카탈로그에서 **배포물 자신**으로 옮긴다.
  - tomcat: 세 좌표 각각의 판 집합이 원소 하나이고 셋이 같다.
  - jackson: `jackson-core` · `jackson-databind` 는 major 마다 판이 하나이고 `databind` 의 판 집합 ⊆ `core` 의 판 집합이다
    (둘 다 없으면 RED — 기준 없는 「어긋남 0」은 공허하다). 그 밖의 가족 원소는 **같은 major 의 실린 `jackson-core` 판과
    같아야 한다**(계약 갱신 ①). 대상 밖은 둘뿐이고 출력에 나열한다 — 그 major 의 `core` 가 실리지 않은 원소 · 판이 세
    토막 미만(`major.minor` 꼴)인 원소(BOM 이 `jackson-annotations` 를 독자 체계로 핀한다 — 가르는 것은 토막 수다).
  - 판독 실패 부재 · 빈 배포물 대조 · jar 이름 분해는 그대로 둔다. guava test 의 단언은 고치지 않는다.
  - 클래스 이름과 `gate-tests.properties` 의 등재는 그대로다(guava 하한이 남는다). 그 파일의 주석 블록만 새 축으로 고친다.
- **D-4 문서**: runbook m6-6e 의 21 번 항목과 `milestone-6.md` 에 `OPEN-6E2C-BOOT-FLOOR-SUNSET` 의 닫힘을 적는다. 두
  파일에서 하한 셋을 현재형 · 미래형으로 말하는 문장을 먼저 전수하고 거짓이 되는 것만 고친다. 카탈로그와
  `app/build.gradle.kts` 의 「Boot 4.1.1 BOM 이 … 을 관리한다」 현재형은 「왜」 절의 값으로 확인된 것만 판 이름을 고친다.

## 설계 검토 — 게이트 술어가 바뀐다

- **경계**: 고친 test 가 막는 것은 **빌드 선언의 부분 편집이 만든 어긋난 가족**이다. 취약한 판이 실리는 것은 막지
  않는다 — 그 축은 지금도 취약점 게이트의 몫이다(하한을 내리면 기대값도 함께 내려가 초록이었다). 빌드 스크립트나 이
  test 자체를 고치는 저자는 경계 밖이다.
- **열거인가 구성인가**: tomcat 세 좌표와 `jackson-core` · `-databind` 는 이름 열거다(지금과 같다). 그 밖의 jackson
  가족은 접두로 모은다.
- **우회와 답**: ① 세 좌표를 같은 높은 판으로 함께 올린다 → 초록이고 정당한 하한이다(효과 test 는 그 slice 가 다시
  세운다) ② 한 좌표만 올리거나 내린다 → RED ③ 좌표 하나를 exclude → RED(원소 0) ④ `jackson-databind` 만 다른 patch →
  RED(⊄) ⑤ 가족 원소 하나만 다른 patch → RED ⑥ 가족 원소 하나만, 또는 `core` · `databind` 만 다른 minor 로 → RED(같은
  major 대조 — 계약 갱신 ①) ⑦ 가족 **전체**를 함께 낮춘다 → 초록 · 취약점 게이트의 몫.
- **값 획득 축**: 새 public 표면 없음(test 클래스의 private 함수뿐이다).
- **과잉 · 미달**: 「BOM 이 관리하는 판」을 카탈로그에 다시 적어 대조하지 않는다 — 값이 두 자리에 살게 된다.

## verifier 표적

변이는 버릴 clone 에서 넣고, 넣은 뒤 `git diff --numstat` 과 `BOOT-INF/lib` 의 jar 이름으로 **적용됐는지 먼저** 본다. 행의
정본은 `commands.md` 의 변이 표다 — 판 한 줄(카탈로그 · 정책) · tomcat 한 좌표(다른 판 · exclude) · jackson(`databind`
한쪽 · 가족 원소의 다른 patch 와 **다른 minor** · `core` + `databind` 만 다른 minor) · guava constraint.

값이 닿는 자리는 배포물이다 — `spring-boot-*-4.1.4.jar` 가 실리고 4.1.1 사본이 없으며 tomcat 세 jar 와 jackson 가족의
판이 걷은 하한 이상이다. 거동은 `BOOT-INF/lib` 이름의 전후 차이를 명령으로 내고(수만 적는다) 전건이 새 판 위에서 돈다.

## 알려진 제한

- Boot 4.1.1 과 그 BOM 의 판을 **실측 출처**로 적은 자리는 고치지 않는다 — `ManagementSurface.kt` ·
  `ManagementHealthSurfaceTest` · `BootArchivePolicy.kt` · `architecture-policy.properties` 의 로더 주석 · `ci.yml` 의 집계 경로
  주석 · ADR 0001 · 0005(micrometer 판) · 0007 · `EditSessionRow` 와 그 test(Jackson 판) · build-logic test 의 `EXEMPT` 표본
  이름. 그 거동은 각자의 test 가 새 판 위에서 다시 잰다. `build-logic/build.gradle.kts` 의 주석은 면제 판 대조를 아직 옛
  test 이름으로 가리킨다(범위 밖 · 기존).
- **grpc 는 선언보다 높은 판이 실린다.** Boot 4.1.4 의 BOM 이 `grpc-java.version` 을 1.84.1 로 들어 카탈로그의 1.84.0 을
  이긴다(`platform()` 은 제약이다 · 4.1.1 의 BOM 은 1.83.1 이라 보이지 않았다). `:app` · `:adapters` 는 1.84.1 이고
  `ml-contract` 와 코드 생성 플러그인 · 계약 도구 핀은 1.84.0 이다. 이 slice 는 그 사실을 문면에 적기만 한다 — 판을 맞추는
  일과 실린 판을 카탈로그와 견주는 게이트는 계약 도구를 움직이므로 별도 slice 후보다. 해석된 grpc 판을 보는 게이트는 없다.
- jackson test 가 안 재는 것 — 가족 **전체**가 함께 움직임(하향 · `-1` 꼬리) · 선언하지 않은 major 의 사본이 `core` ·
  `databind` 짝으로 더해짐 · 한 major 에서 `databind` 만 빠짐 · 대상 밖 원소. tomcat 도 셋이 함께 움직이면 초록이다. 앞 판의
  하한 등식은 이 가운데 앞의 둘을 잡았고, 지금은 취약점 게이트가 진다(verifier 실측: 가족째 하향 이미지의 스캔 exit 1).
- 그 취약점 게이트(`vuln-scan` 의 `scan`)는 main 의 **필수 check 가 아니다**(필수는 `check` · `container` · `ml-engine` ·
  `web`). 붉어도 머지를 기계로 막지 않고, release 단계의 이미지 스캔이 막는다.
- 넷째 tomcat-embed 좌표가 생기면 tomcat test 는 그것을 보지 못한다(이름 열거). 「major 마다 판 하나」 가지가 막는 것은
  Gradle 해석으로는 만들어지지 않는 꼴(한 모듈에 판 둘)이다 — 손으로 넣은 사본의 자리이고, `files()` 사본으로 그 가지의
  붉음을 실측했다(`commands.md` 변이 표).
- 새 판의 미등재 차단 후보가 스캔에 나오면 등재하지 않고 멈춘다(운영자 결정).

## 계약 갱신 ① (2026-12-24 · 리뷰 뒤)

판정 SHA `7b5b30a3e` 의 verifier(`ready-for-review`) · code-reviewer(`request_changes`) 지적을 같은 PR 에서 닫는다.

- **in_scope 추가**: `GrpcKotlinStackSmokeTest.kt` — KDoc 과 test 이름이 「grpc-java 1.84.0 위에서」라고 말하는데 실제로는
  1.84.1 위에서 돈다. 판 숫자를 이름에서 걷고 사실대로 적는다(단언은 고치지 않는다).
- **D-3 보정 — 가족 원소의 대조를 `major.minor.` 라인에서 같은 major 로 넓힌다.** 앞 꼴은 `core` · `databind` 만, 또는 가족
  원소 하나만 다른 minor 로 옮기면 「라인 밖」이 되어 초록이었다(앞의 것은 base 의 하한 등식이 잡던 꼴이다). 수정판이 다음
  minor 에만 있는 날 두 좌표에만 하한을 얹는 편집이 바로 그 꼴이다.
- **D-5 grpc 문면**: 카탈로그의 「이 버전으로 강제 정렬」 · guava 블록의 「(현재)」 · `gate-tests.properties` 의 「1.84.0
  정렬 아래서」 · `app/build.gradle.kts` 의 BOM 을 거는 사유를 지금의 사실로 고친다. 판은 움직이지 않는다.
- 요약 문장(runbook 21 번 · `gate-tests.properties` · 클래스 KDoc)의 「부분 편집은 붉다」는 위 「안 재는 것」만큼 좁힌다.

## 하네스 레인 변경

없음 — 리뷰 요청 때마다 `git log --oneline 985574552..HEAD -- CLAUDE.md .claude/` 로 다시 본다.
