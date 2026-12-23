# commands — worktree 루트 · 이미지는 전용 태그 `bidvector/app:boot414-20261223` 하나로만(전후를 image_id 로 가른다)

| 명령 | exit | 핵심 결과 한 줄 |
|---|---|---|
| 고치기 전 — `:app:bootJar` → `docker build -f docker/app.Dockerfile` → `./tools/vuln-scan-check.sh … app config/quality/vuln-policy.properties` | 0 · 0 · 0 | `findings_total=232` · 차단 후보 0 · 미등재 0 · `BOOT-INF/lib` 104 jar |
| **RED** — 카탈로그 `spring-boot` 만 `4.1.4` 로 두고 표적 셋 | **1** | 붉은 자리 셋: `jarContentGate` · `NestedArchivePolicyTest` 의 면제 이름↔카탈로그 일치 단언 · 하한 test 의 jackson 축(실린 `2.21.9`/`3.1.9` 가 하한 집합 `[2.21.7, 3.1.7]` 밖). **tomcat·guava 축은 초록** — 그 BOM 이 하한과 같은 `11.0.30` 을 들고 guava 는 BOM 밖이다 |
| 구현 뒤 표적 재실행 — `:build-logic:test`(위 test) · `:app:jarContentGate` · `:app:test`(하한 test) · `:app:compatibilitySmoke` | 0 | 네 task 전부 **실제로 실행**(상태 줄에 `FROM-CACHE`·`UP-TO-DATE` 없음) |
| 고친 뒤 — 같은 세 명령 | 0 · 0 · 0 | `findings_total=232`(**변화 없음**) · 차단 후보 0 · **미등재 0** · `image_id` 가 앞 이미지와 다르다 |
| `./tools/image-hygiene-check.sh … config/quality/image-hygiene-policy-app.properties` | 0 | 의존 layer 항목 103(하한 50) · `size_bytes=396121721` < `cap_bytes=450000000` · base-label 접두 일치 |
| acceptance ① `~/.local/bin/bv-build.sh ./gradlew --no-daemon check` | 0 | `BUILD SUCCESSFUL in 20m 31s` · 433 actionable(375 실행) · test-results XML 합계 **5,517**(실패 0 · 오류 0 · skip 4) · `FAILED`/`FAILURE` 줄 **0** |
| acceptance ② `./gradlew --no-daemon qualityBaseline` | 0 | 35 actionable task · 측정 산출만(게이트 아님) |
| acceptance ③ `python3 tools/duplication-ratchet.py` | 0 | 축 여섯 전부 허용 이하(shell 5/5 · web 0/0 · Kotlin test workflow 37/37) |

- **acceptance 범위**: `check` job 의 `run` 단계 가운데 러너 도구 설치를 뺀 셋을 그 순서로 돌렸다. 넷째 `run`
  (`./tools/one-command-check.sh`, S-20)은 **돌리지 않았다** — 두 사실이 함께 선다. ⓐ 그 step 은
  `if: steps.ci-only-s20-condition.outputs.full == 'true'` 이고 조건이 보는 경로 셋
  (`tools/one-command-check.sh` · `.github/workflows/ci.yml` · `tools/one-command-parity.py`)이 이 slice 의
  in_scope 에 없어 **이 PR 의 `check` job 에서는 건너뛴다**(main push 갈래에서는 돈다). ⓑ 그 스크립트의 끝은
  여정 e2e 이고 이 호스트의 여정 하네스는 **하나**인데 같은 시각 다른 레인이 쥐고 있었다(컨테이너·pid 로 확인).
  → **머지 뒤 main 의 `check` run 이 이 step 의 증인이다.** `container`·`mutation`·`web`·`ml-engine` job 과
  `vuln-scan` 워크플로는 계약대로 CI 가 정본이다.

## 배포물 증인 — 값이 wire 에 닿았는가

`BOOT-INF/lib` 의 jar 이름을 전후로 내어 비교했다(수만 적는다). **104 → 104**, 바뀐 이름 **50**(사라진 50 ·
새로 50). `spring-boot-*-4.1.4.jar` **17** 개가 실리고 `-4.1.1` 사본 **0**.

- **하한을 걷은 자리**: tomcat 세 jar 는 `11.0.30` **그대로**다 — 걷은 하한과 그 BOM 의 판이 같아 배포물이
  움직이지 않는 것이 이 slice 의 전제다. jackson 은 `core`·`databind`·`dataformat-yaml` 이
  `2.21.7`→`2.21.9` · `3.1.7`→`3.1.9` 로 올라갔다(하한이 BOM 을 **누르고 있었다**는 증인).
  `jackson-annotations` 는 `2.21` 그대로 — BOM 이 독자 판으로 핀하는 라인 밖 좌표다.
- **남긴 자리**: `guava-33.7.2-jre.jar` 그대로(그 하한은 남는다 — 전이 좌표라 BOM 이 이기지 못한다).
- **BOM 이 함께 올린 것**(이 slice 가 선언하지 않은 판): spring-framework `7.0.9`→`7.0.12` · micrometer
  `1.17.1`→`1.17.4` · postgresql `42.7.13`→`42.7.15` · protobuf-java `4.35.1`→`4.36.2` · slf4j
  `2.0.18`→`2.0.20` · log4j `2.25.5`→`2.25.6` · **grpc `1.84.0`→`1.84.1`**. 마지막 것은 카탈로그가
  `grpc-java = "1.84.0"` 을 들고 있는데도 올라간 자리다 — `platform()` 은 강제가 아니라 제약이라 Boot BOM 의
  높은 판이 이긴다. 가족 여덟 좌표가 **모두 같은 판**이라 카탈로그 주석이 말하는 정렬은 그대로 선다.

## 변이 — 전부 버릴 clone 에서(`git clone --shared`, worktree 소스 무변경)

변이마다 `git diff --numstat` 으로 적용을, 그 clone 의 `BOOT-INF/lib` 이름으로 **해석까지** 닿았는지 확인했다.
표적 test task 가 실제로 돌았음을 상태 줄로 보고(`--rerun` 동반), 되돌린 뒤 `git status --porcelain` 이 빈
출력임도 매 행에서 확인했다.

| 변이 | 적용 증인(배포물) | exit | 붉은 자리 |
|---|---|---|---|
| 카탈로그 `spring-boot` 만 `4.1.1` | `jarmode-tools-4.1.1.jar` · tomcat 셋 `11.0.24` · jackson `2.21.5`/`3.1.5` | 1 | `jarContentGate` **그리고** `NestedArchivePolicyTest` 의 일치 단언 |
| 정책 줄만 `4.1.1` 의 이름으로 | 배포물 그대로(`4.1.4`) — 어긋난 쪽이 정책이다 | 1 | 같은 자리 둘 |
| tomcat 한 좌표만 다른 판(`-el` → `11.0.26`) | `tomcat-embed-el-11.0.26.jar`, 나머지 둘 `11.0.30` | 1 | tomcat 정렬 test(「세 좌표의 판이 갈렸다」) |
| `jackson-databind` 2 계열만 다른 patch(`2.21.7`) | `jackson-databind-2.21.7.jar` + `core` 는 `2.21.9` | 1 | jackson 정렬 test(⊄) |
| 실린 가족 원소 하나만 다른 patch(`dataformat-yaml` → `2.21.7`) | `jackson-dataformat-yaml-2.21.7.jar` | 1 | jackson 정렬 test(라인 위 불일치) |
| `guava` constraint 한 줄 걷기 | `guava-33.6.0-jre.jar`(하한 없이 grpc 가 끄는 판) | 1 | guava 하한 test |

- **음성 대조(변이 없음)**: 같은 네 task 가 같은 clone 에서 exit **0**, 배포물 증인은 head 와 같다. 변이의
  붉음이 「더하기만 한 변이」가 아님을 이 한 줄이 받는다 — 여섯 행 모두 값을 **바꿔치웠다**.
- **첫 행이 경계 문장을 실측한다**: 카탈로그를 내리면 tomcat·jackson 이 **가족째** 내려가 두 정렬 test 는
  초록이다(설계 검토 우회 ⑦). 그 판 변화를 보이게 하는 것은 중첩 jar 이름 등식이고, 취약한 판 자체를 막는
  것은 취약점 게이트다 — 두 축이 짝으로만 닫힌다.
