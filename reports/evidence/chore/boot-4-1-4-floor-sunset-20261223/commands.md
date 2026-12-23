# commands — worktree 루트 · 이미지는 전용 태그 `bidvector/app:boot414-20261223` 하나로만(전후를 image_id 로 가른다)

| 명령 | exit | 핵심 결과 한 줄 |
|---|---|---|
| 고치기 전 — `:app:bootJar` → `docker build -f docker/app.Dockerfile` → `./tools/vuln-scan-check.sh … app config/quality/vuln-policy.properties` | 0 · 0 · 0 | `findings_total=232` · 차단 후보 0 · 미등재 0 · `BOOT-INF/lib` 104 jar |
| **RED** — 카탈로그 `spring-boot` 만 `4.1.4` 로 두고 표적 셋 | **1** | 붉은 자리 셋: `jarContentGate` · `NestedArchivePolicyTest` 의 면제 이름↔카탈로그 일치 단언 · 하한 test 의 jackson 축(실린 `2.21.9`/`3.1.9` 가 하한 집합 `[2.21.7, 3.1.7]` 밖). **tomcat·guava 축은 초록** — 그 BOM 이 하한과 같은 `11.0.30` 을 들고 guava 는 BOM 밖이다 |
| **열린 사각 실측** — 가족 대조를 `major.minor.` 라인으로 좁힌 술어에 「다른 minor」 두 꼴 | **0 · 0** | 둘 다 **초록**(yaml 만 `2.20.2` · `core`+`databind` 만 `2.20.2`). 그래서 대조를 같은 major 의 실린 `core` 판으로 넓혔다 — 지금 그 두 꼴은 변이 표에서 RED 다 |
| 고친 뒤 — 같은 세 명령 | 0 · 0 · 0 | `findings_total=232`(**변화 없음**) · 차단 후보 0 · **미등재 0** · `image_id` 가 앞 이미지와 다르다 |
| `./tools/image-hygiene-check.sh … config/quality/image-hygiene-policy-app.properties` | 0 | 의존 layer 항목 103(하한 50) · `size_bytes=396121721` < `cap_bytes=450000000` · base-label 접두 일치 |
| acceptance ① `~/.local/bin/bv-build.sh ./gradlew --no-daemon check` | 0 | `BUILD SUCCESSFUL in 19m 5s` · 433 actionable(83 실행 · 350 up-to-date) · test-results XML 합계 **5,517**(실패 0 · 오류 0 · skip 4) · `FAILED`/`FAILURE` 줄 **0** |
| acceptance ② `./gradlew --no-daemon qualityBaseline` | 0 | 35 actionable task · 측정 산출만(게이트 아님) |
| acceptance ③ `./gradlew --no-daemon cpdCheckObserved --rerun` → `python3 tools/duplication-ratchet.py` | 0 · 0 | 관찰 리포트를 다시 낸 뒤(10 실행) 축 여섯 전부 허용 이하(shell 5/5 · web 0/0 · Kotlin test workflow 37/37) |

- **실행 증거**: `:app:test`(하한 test 3/3) · `:adapters:test`(grpc 스모크 1/1) · `:build-logic:test` ·
  `:leakPatternGate` 가 상태 접미 없이 돌았다. ktlint 의 test source set 축은 `check` 안에서 `FROM-CACHE` 였으므로
  `--no-build-cache … --rerun` 으로 **따로** 돌려 exit 0 을 받았다 — 적중은 실행이 아니다.
- **이미지 스캔은 다시 돌리지 않았다** — `BOOT-INF/lib` 의 jar 이름 104 개가 스캔을 돌린 트리와 `diff` **0 줄**로
  같다(계약의 갈음 조건). 스캔이 보는 것이 그 집합이므로 재실행이 새로 아는 것이 없다.
- **acceptance 범위**: `check` job 의 `run` 단계 가운데 러너 도구 설치를 뺀 것을 그 순서로 돌렸다. 넷째 `run`
  (`./tools/one-command-check.sh`, S-20)은 **돌리지 않았다** — 그 step 의 조건이 보는 경로 셋
  (`tools/one-command-check.sh` · `.github/workflows/ci.yml` · `tools/one-command-parity.py`)이 in_scope 에 없어
  이 PR 에서는 건너뛰고(main push 갈래에서는 돈다), 스크립트 끝의 여정 e2e 가 쓰는 호스트 하네스는 하나뿐인데
  다른 레인이 쥐고 있었다. → **머지 뒤 main 의 `check` run 이 그 증인이다.** 나머지 job 과 `vuln-scan`
  워크플로는 계약대로 CI 가 정본이다.

## 배포물 증인 — 값이 wire 에 닿았는가

`BOOT-INF/lib` 의 jar 이름을 전후로 내어 비교했다(수만 적는다). **104 → 104**, 바뀐 이름 **50**(사라진 50 ·
새로 50). `spring-boot-*-4.1.4.jar` **17** 개가 실리고 `-4.1.1` 사본 **0**.

- **하한을 걷은 자리**: tomcat 세 jar 는 `11.0.30` **그대로**다 — 걷은 하한과 그 BOM 의 판이 같아 배포물이
  움직이지 않는 것이 이 slice 의 전제다. jackson 은 `core`·`databind`·`dataformat-yaml` 이
  `2.21.7`→`2.21.9` · `3.1.7`→`3.1.9` 로 올라갔다(하한이 BOM 을 **누르고 있었다**는 증인).
  `jackson-annotations` 는 `2.21` 그대로 — 판이 두 토막이라 하한 test 의 「대상 밖」 목록에 나열된다.
- **남긴 자리**: `guava-33.7.2-jre.jar` 그대로(그 하한은 남는다 — 전이 좌표라 BOM 이 이기지 못한다).
- **BOM 이 함께 올린 것**(이 slice 가 선언하지 않은 판): spring-framework `7.0.9`→`7.0.12` · micrometer
  `1.17.1`→`1.17.4` · postgresql `42.7.13`→`42.7.15` · protobuf-java `4.35.1`→`4.36.2` · slf4j
  `2.0.18`→`2.0.20` · log4j `2.25.5`→`2.25.6` · **grpc `1.84.0`→`1.84.1`**.

### grpc — 같은 BOM 이 둘 걸리고, 정렬을 지는 쪽은 높은 쪽이다

Boot 의 BOM POM 을 직접 읽었다: `grpc-java.version` 이 **1.84.1** 이고 `io.grpc:grpc-bom` 을 그 값으로
`<scope>import</scope>` 한다. 그래서 `:app` · `:adapters` 에는 같은 grpc-bom 이 **둘** 걸린다 — 카탈로그의
것(1.84.0)과 Boot 가 import 하는 것(1.84.1). `platform()` 은 강제가 아니라 제약이라 **높은 쪽이 가족 전체를
정렬하고**, 거기서 카탈로그의 것이 하는 일은 **그 아래의 하한**이다(Boot 의 판이 1.84.0 밑으로 내려가면 다시
이쪽이 이긴다 — 4.1.1 의 1.83.1 이 그랬다). 카탈로그가 정렬을 지는 자리는 `ml-contract` 다.

모듈별 해석 판을 `dependencies` 로 직접 쟀다.

| 모듈 · configuration | `io.grpc:*` | `protobuf-java` |
|---|---|---|
| `:app` runtimeClasspath(배포물) | **1.84.1** | 4.36.2 |
| `:adapters` testRuntimeClasspath(grpc 스모크가 도는 자리) | **1.84.1** | 4.36.2 |
| `ml-contract` runtimeClasspath(included build · 코드 생성 플러그인) | 1.84.0 | 3.25.9 |

`grpc-stub:1.62.2 -> 1.84.1` 처럼 가족이 한 판으로 모이는 것은 **선언**(grpc-bom)이 지는 일이고,
`GrpcKotlinStackSmokeTest` 가 재는 것은 **해석된 판이 적재 가능한가**뿐이다 — 가족이 한 판인지는 재지 않는다
(좌표 하나만 내린 갈린 가족에서도 초록). 해석된 판을 카탈로그와 견주는 게이트는 없다(계약 알려진 제한). 이
slice 는 문면만 고치고 판은 움직이지 않는다(값 변경 0).

## 변이 — 전부 버릴 clone 에서(`git clone --shared`, worktree 소스 무변경)

변이마다 `git diff --numstat` 으로 적용을, 그 clone 의 `BOOT-INF/lib` 이름으로 **해석까지** 닿았는지 확인했다.
표적 test task 가 실제로 돌았음을 상태 줄로 보고(`--rerun` 동반), 되돌린 뒤 porcelain 이 빈 출력임도 매 행에서.

| 변이 | 적용 증인(배포물) | exit | 붉은 자리 |
|---|---|---|---|
| 카탈로그 `spring-boot` 만 `4.1.1` | `jarmode-tools-4.1.1.jar` · tomcat 셋 `11.0.24` · jackson `2.21.5`/`3.1.5` | 1 | `jarContentGate` **그리고** `NestedArchivePolicyTest` 의 일치 단언 |
| 정책 줄만 `4.1.1` 의 이름으로 | 배포물 그대로(`4.1.4`) — 어긋난 쪽이 정책이다 | 1 | 같은 자리 둘 |
| tomcat 한 좌표만 다른 판(`-el` → `11.0.26`) | `tomcat-embed-el-11.0.26.jar`, 나머지 둘 `11.0.30` | 1 | tomcat test(「세 좌표의 판이 갈렸다」) |
| tomcat 한 좌표 **exclude**(`-el`) | 그 이름의 사본 **0**, 나머지 둘 `11.0.30` | 1 | tomcat test(「실린 판이 정확히 하나가 아니다 — []」) — **이 가지만** 잡는 행이다. 없으면 셋이 **모두** 빠진 배포물이 「집합 하나」로 통과한다 |
| `jackson-databind` 2 계열만 다른 patch(`2.21.7`) | `jackson-databind-2.21.7.jar` + `core` 는 `2.21.9` | 1 | jackson test(갈린 쪽) |
| 가족 원소 하나만 다른 patch(`dataformat-yaml` → `2.21.7`) | `jackson-dataformat-yaml-2.21.7.jar` | 1 | jackson test(같은 major 대조) |
| 가족 원소 하나만 **다른 minor**(`dataformat-yaml` → `2.20.2`) | `jackson-dataformat-yaml-2.20.2.jar`, `core` 는 `2.21.9` | 1 | jackson test(「같은 major 의 jackson-core 는 2.21.9 다」) |
| jackson 2 의 `core` + `databind` **만** 다른 minor(`2.20.2`) | 둘은 `2.20.2`, yaml 은 `2.21.9` 로 **남는다** | 1 | jackson test(「같은 major 의 jackson-core 는 2.20.2 다」 — 남은 yaml 이 어긋난다) |
| `jackson-core` 사본을 **손으로** 더함(`files()` 로 `2.20.2`) | `jackson-core-2.20.2.jar` 와 `-2.21.9.jar` 가 **함께** 실린다 | 1 | jackson test(「major 2 에 판이 둘 이상」) — Gradle 해석으로는 만들 수 없는 꼴이고, 손 사본에서는 이 가지가 문다(다른 게이트가 먼저 붉지 않았다) |
| `guava` constraint 한 줄 걷기 | `guava-33.6.0-jre.jar`(하한 없이 grpc 가 끄는 판) | 1 | guava 하한 test |

- **음성 대조(변이 없음)**: 같은 표적 task 가 같은 clone 에서 exit **0**, 배포물 증인은 head 와 같다. 변이의
  붉음이 「더하기만 한 변이」가 아님을 이 줄이 받는다 — 위 행은 모두 값을 **바꿔치웠다**.
- **대상 밖 원소가 실제로 나열된다**(음성 대조 둘째): 통제군과 전건 양쪽에서 test 출력이
  `[jackson-annotations-2.21.jar]` **하나**를 적었다. 판이 두 토막인 그 원소는 대조 대상이 아니고, 통과 회차에도
  목록에 남아 「무엇을 안 쟀는가」가 보인다 — 「위반 0」이 공허하지 않다는 증인이다.
- **이 표가 지금 HEAD 에도 유효한 근거**: 술어를 정한 커밋 `9d588390f` 뒤로 그 test 에서 바뀐 줄은 KDoc 과
  `withClue` 문자열뿐이고 단언·술어 줄은 **0** 이다(`git diff` 로 실측).
- **첫 행이 경계 문장을 실측한다**: 카탈로그를 내리면 tomcat·jackson 이 **가족째** 내려가 두 정렬 test 는
  초록이다(설계 검토 우회 ⑦). 그 판 변화를 보이게 하는 것은 중첩 jar 이름 등식이고, 취약한 판 자체를 막는 것은
  취약점 게이트다 — 두 축이 짝으로만 닫힌다. 그 게이트는 머지의 **필수 check 가 아니다**(계약 알려진 제한).
