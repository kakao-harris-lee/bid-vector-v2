# M16 / 16E — 실행과 결과

base: `fbce377417bb2d690c2cd6c4548ebf445c561507`(main, PR #231 머지 커밋)
head: 마지막 산출물 커밋 — 「profile 0」 단언을 선언 목록으로 옮긴 커밋(아래 「게이트 술어를 바꾼 커밋」).
evidence 커밋은 구조상 그 뒤에 온다.

**acceptance 의 정본은 PR head 의 CI 다.** 아래 로컬 실측이 덮는 것은 **산출물**이고, 그 뒤 evidence
편집이 바꾸는 것은 이 디렉터리의 파일들뿐이다.

## acceptance

| 명령 | 결과 |
|---|---|
| `./gradlew --no-daemon check --continue` | **BUILD SUCCESSFUL in 45m 22s** · ` FAILED$` 계수 0 |
| CI `container` job 의 step 전건(아래 표) | 요청한 step **전부 rc=0** |
| `./tools/prod-guards-check.sh` | 통과 1338 · 어긋남 0 |
| `./tools/one-command-check.sh` | (아래 「전건 셋」) |

`--continue` 로 돈 이유: 첫 빨강에서 멈추면 「그 밖은 통과」가 미측정이 된다. 마지막 run 의 실패
task 가 0 이라 그 선택이 결과를 바꾸지 않는다.

**어느 트리에서 돌았는가**(전건이 마지막 산출물 커밋을 봤는지가 축이다): 45분 run 은 게이트 술어를
고치기 **전**의 트리에서 돌았다. 그 뒤 `one-command-check.sh` 안의 `./gradlew --no-daemon check` 가
**마지막 산출물 커밋의 트리에서** 다시 돌아 초록을 받았다 — 그래서 Kotlin 전건은 두 번 돌았고
뒤엣것이 판정 대상 트리를 본다. 게이트 술어 변경 자체는 Gradle 이 보지 않는 셸 게이트라 그 커밋의
표적 재검증은 S-27b 다(아래 「게이트 술어를 바꾼 커밋」).

**버린 측정 하나**(로컬 전용): `one-command-check.sh` 첫 시도가 `:adapters:cpdReportPresenceGate` 에서
「PMD CPD 리포트가 잴 소스보다 낡았다」로 멈췄다. 변이 라운드가 `GrpcBidPredictionGateway.kt` 의
mtime 만 올려 `cpdCheck` 가 UP-TO-DATE 로 건너뛴 결과다(이 저장소의 알려진 로컬 전용 꼴 —
`OPEN-CPD-GATE-RENAME-BYPASS`). `:adapters:cpdCheck --rerun` 으로 리포트를 다시 내고 전건을 처음부터
다시 돌렸다. 위 표의 결과는 그 두 번째 run 의 것이다. CI 는 매번 새 checkout 이라 이 꼴이 없다.

**ml-engine 은 만지지 않았다**(`git diff --name-status <base>..HEAD` 에 `ml-engine/` 0 건) — 그 job 의
명령은 `one-command-check.sh` 의 Python 절이 그대로 돈다.

### CI `container` job — 명령을 **ci.yml 에서 뽑아** 돌렸다

손으로 옮기지 않았다: `container` job 의 step `run` 본문을 YAML 파서로 꺼내 그 문자열을 그대로
실행했다(S-22c·S-23b 는 100줄이 넘는 인라인 셸이라 사본을 만들면 「CI 명령 그대로」가 아니다).
러너 환경을 흉내 낸 자리는 **셋뿐**이다 — job 의 `env:` 블록 · `$GITHUB_ENV`/`$GITHUB_PATH` ·
`$RUNNER_TEMP`. `BIDVECTOR_RELEASE_TAG` 는 CI 의 `github.sha` 자리라 로컬에서는 HEAD 를 줬다.

| step | 결과 |
|---|---|
| S-20z · S-20z2(워크플로 자기 검사) | rc=0 — step 참조 18·매달린 0 · uses 핀 24 |
| S-21 · S-21a · S-21b · S-21c(이미지 넷 + bootJar) | rc=0 |
| S-22a 위생 — ml-serving | rc=0 · `금지-import-검사=5건 필수-import-검사=1건` · 크기는 아래 |
| S-22b · S-22b2 · S-22b3 위생 — app·web·proxy | rc=0 |
| S-22b4 pip↔lock 등식 | rc=0 |
| S-22c 앱 이미지 거부 스모크 | rc=0 |
| S-22d 취약점 — ml-serving | rc=0 · 차단후보 0 · allowlist 등재 0 · 미등재 0 |
| S-22e · S-22e2 · S-22e3 취약점 — app·web·proxy | rc=0 |
| S-23 로컬 기동 수렴 | rc=0 — app·ml-serving·postgres 셋 다 `(healthy)` |
| S-23b 컨테이너 스모크 | rc=0 — 「수집 시작 줄 0」까지 |
| S-23c 백업·복원·되돌림 리허설 | rc=0 |
| S-24 실 Kotlin gateway ↔ 컨테이너의 실 Python 서버 | rc=0 |
| S-25 정리(`down -v`) · S-26 로컬 패키징 스모크 | rc=0 |
| S-27 운영 env 키 집합 등식 | rc=0 — **키 19개**(템플릿 == compose 세 파일) |
| S-27b 운영 compose 구조 | rc=0 — environment 항목 **26** · 값 없는 통과 키 0 |
| S-27c host nginx 조각 | rc=0 |
| S-27d 운영 가드 술어 | rc=0 — 통과 1338 · 어긋남 0 |
| S-27e 운영 실패 경보 | rc=0 — 87 건 전부 통과 |

**S-27d 의 첫 줄은 돌리지 않았다.** 그 step 은 `sudo install -d … /run/lock/bidvector-v2` 로 시작하고
이 레인에 `sudo` 가 없다. 그 자리가 **이미 그 step 이 만들려는 모양**임을 실측하고 둘째 줄만 돌렸다:
소유자·group 이 이 사용자이고 mode 가 그 step 의 `-m` 과 같다(`stat` 으로 확인). 검사 자신은 자리를
만들지 않고 없으면 exit 2 로 선다 — 그래서 이 갈음이 판정을 무르게 하지 않는다.

**S-22f(SBOM 보관)는 `uses` step 이라 명령이 없다** — 로컬에 대응이 없다.

## 이미지 — 크기와 스캔

| 축 | 기준선(이 slice 전) | 지금 | 상한·판정 |
|---|---|---|---|
| ml-serving 크기(`docker image inspect .Size`) | 346,911,370 B | 348,422,995 B | 400,000,000 B — 통과(87%) |
| 이미지 안 `import lightgbm` | **exit 1** `OSError: libgomp.so.1: cannot open shared object file` | exit 0 | 위생 게이트의 새 축 |
| 취약점(HIGH·CRITICAL, only-fixed) | — | 차단후보 0 | allowlist 등재 0 유지 |

기준선 이미지는 base 커밋의 Dockerfile 그대로 빌드한 것이다. 이 slice 가 그 파일에 더한 것은
**17줄 추가 · 0줄 삭제**(`git diff --stat`)라서 그 이미지는 **「libgomp1 RUN 만 없앤 변이」와 같다** —
아래 변이 표의 첫 행이 그것이다.

## 변이 — 넷을 재고 되돌렸다

변이 전 `git status --porcelain -- <그 경로>` 가 빈 출력임을 확인하고, 되돌린 뒤 같은 명령이 다시
빈 출력임을 확인했다.

| 변이 | 재는 게이트 | 결과 |
|---|---|---|
| `libgomp1` RUN 없는 이미지 | `image-hygiene-check.sh` | **exit 1** + 사유(`필수 import 'lightgbm' 가 … OSError: libgomp.so.1 …`) |
| `required.imports=`(값 비움) | 같은 게이트 | **exit 2**(정책 오류 — 값 없는 키) · 「목록이 비어 조용히 통과」가 닫혀 있다 |
| `profiles: ["ml"]` 되살림 | `prod-proxy-sites-check.sh` | **exit 1** · FAIL 둘(기동 서비스 집합 · **선언된 profile**) |
| `app.BIDVECTOR_ML_SHADOW_ENABLED` 를 고정 목록에서 뺌 | `_prod_config_surface_ok`(반입 preflight 의 술어) | **1** + 「더해짐[app.BIDVECTOR_ML_SHADOW_ENABLED]」 |
| gateway 의 `minOf(예산, 상한)` → `예산` | `:adapters:test` 표적 셋 | **13 test 중 1 실패** — 새 wire test 만 붉다(`PT49.998S should be <= PT5S`) |

마지막 행이 **이 slice 가 test 를 더한 사유**다: 같은 변이 아래 `MlCallPolicyDataTest`(값 단언)와
`DeadlineCancellationRetryTest`(거동 단언)는 **둘 다 초록**이었다. 두 test 사이에 「출하 값이 wire 에
닿는가」가 비어 있었다.

### 게이트 술어를 바꾼 커밋 — 표적 재검증

「profile 0」 단언의 **첫 판은 공허했다**(위 셋째 변이에서 드러났다): profile 을 되살리면 그 서비스가
해석 결과에서 사라지므로 `.services["ml-serving"].profiles // []` 가 늘 길이 0 으로 통과한다.
`config --profiles` 는 **활성화와 무관하게 선언된** profile 을 내므로 그 축으로 옮겼다. 양쪽을 다시
실측했다 — 변이에서 `ml` 한 줄(FAIL 둘) · 되돌린 뒤 빈 출력(OK). 그 커밋 뒤 S-27b 를 다시 돌렸다.

## 측정하지 못한 축 하나 — 고정 목록의 증인은 CI 밖이다

`BIDVECTOR_PROD_SERVICE_ENV_KEYS` 는 여섯 래퍼(반입·평가 커밋·수집·승격·훑기)의 전제인데
**CI 에 그 축이 없다.** `prod-guards-check.sh` 의 fixture 가 **같은 배열에서** 만들어지기 때문이다 —
실측: 위 넷째 변이를 넣은 채 그 검사를 돌리면 **통과 1338 · 어긋남 0**(초록)이다. 그래서 이 slice 는
그 등식을 **해석된 운영 compose 에 직접** 재서 위 표에 넣었다(저장소에 자기 검사 하네스를 더하지
않는다 — 측정은 레인 밖 임시 스크립트로 했다). 운영 쪽 증인은 첫 반입의 preflight 다.

같은 성질의 둘째 자리: `tools/prod-health.sh` 의 기동 서비스 집합 등식은 **도는 운영 스택**이 있어야
재어진다. 이 레인은 운영 컨테이너에 손대지 않으므로 그 축의 증인도 첫 반입의 사후 확인이다.

## 완료 기준과 증인

| 기준(계약) | 증인 | 결과 |
|---|---|---|
| D-1 테스트 단계 기본값은 「켜짐」 | S-27b(기동 서비스 집합·선언 profile 0) · S-27(키 19) · S-27b(env 항목 26) | 초록 |
| D-1 끄는 길은 env 키 하나 | `BIDVECTOR_APP_ML_SHADOW_ENABLED` 가 템플릿 ↔ compose ↔ 고정 목록 세 자리에 있다(S-27 · 위 넷째 변이) | 초록 |
| D-2 서빙이 죽어도 평가는 선다 | 구조: 일회 run 이 `run --rm --no-deps`(`tools/prod-evaluation-commit.sh`) · 거동: 16C `ShadowCommitRunCarriageTest`(새로 짓지 않았다) | 초록 |
| D-3 `libgomp1` + 실 import 게이트 | S-22a(필수-import 1건) · 변이 둘 · 크기 87% · 스캔 차단후보 0 | 초록 |
| D-4 정책 값은 **무변경**, 표지만 | `MlCallPolicyDataTest` 의 값 7칸 단언이 **편집 없이** 초록(값이 바뀌었으면 거기서 붉다) | 초록 |
| D-4 ⓑ 값이 wire 에 닿는다 | `MlCallPolicyDeadlineWireTest`(양성 + 같은 클래스의 음성 대조) + 위 다섯째 변이 | 초록 |
| D-4 ⓒ OPEN 둘의 처분 | capability-map 두 행(닫지 않았다 · `OPEN-4D2-POLICY-VALUES` 는 미등재였고 함께 들였다) | 갱신 |
| D-5 키 집합 등식 | S-27(템플릿 == compose, 키 19) | 초록 |

## 전건 셋 — `one-command-check.sh`

Kotlin 전건 + Python 전건 + web 전건을 한 명령으로 돌린 결과는 아래 한 줄이다(그 스크립트가 CI 의
`check`·`ml-engine`·`web` 세 job 의 명령을 순서까지 그대로 든다).

| 명령 | 결과 |
|---|---|
| `./tools/one-command-check.sh` | **rc=0** — 27 단계 전부 · 마지막 줄 「완료 — Kotlin 전건 + Python 전건 + web 전건 통과」 · 셸 스모크 39 · 여정 33(flaky 0 · 건너뜀 0) |

## 장비 전제

Playwright 의 브라우저 **시스템 패키지**(apt)와 docker 는 이 장비에 이미 있다 — `one-command-check.sh`
머리 주석이 그 전제를 적는다(이 slice 가 바꾸지 않았다). `shfmt` 는 S-27e 의 전제이고 CI 와 같은
방법(핀한 릴리스 + 체크섬)으로 깔아 돌렸다 — 이 레인에 미리 없었다.
