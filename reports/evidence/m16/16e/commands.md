# M16 / 16E — 실행과 결과

base: `fbce377417bb2d690c2cd6c4548ebf445c561507`(main, PR #231 머지 커밋)
병합해 들인 main: `9099ab64dc1d61c6701bd98493b7756f501cca8d`(PR #230 머지 커밋, 팀장 지시)
head: `6ae15301530e98ea8ede29398446afce82e49716` — **마지막 산출물 커밋**(병합 적응). evidence 커밋은
구조상 그 뒤에 온다. **acceptance 의 정본은 PR head 의 CI 다.**

## acceptance — 병합된 트리에서

| 명령 | 결과 |
|---|---|
| `./gradlew --no-daemon check --continue` | **BUILD SUCCESSFUL in 45m 22s** · ` FAILED$` 계수 0 |
| CI `container` job step 전건 | **25 step 전부 rc=0** |
| `./tools/prod-guards-check.sh` | 통과 1338 · 어긋남 0 |
| `./tools/one-command-check.sh` | **rc=0** · **28 단계** 전부(#230 이 중복 래칫을 그 안에 넣어 27→28) · 여정 33(flaky 0 · spec 10/10) |

같은 넷을 **병합 전 트리에서도** 돌렸고 수는 같았다(이미지 크기 하나만 달라졌다 — 아래). `--continue`
로 돈 이유: 첫 빨강에서 멈추면 「그 밖은 통과」가 미측정이 된다. 실패 task 0 이라 선택이 결과를
바꾸지 않는다. 병합 전 45분 run 은 게이트 술어를 고치기 전 트리를 봤고, **지금 표의 넷은 마지막
산출물 커밋의 트리**를 본다.

## main 병합 — 계수로 확인했다

`git merge --no-ff <고정 SHA>`(움직이는 `origin/main` 아님) · **충돌 0** · 부모 둘. 충돌 0 자동 병합이
같은 본문을 접는 것이 이 저장소의 교훈이라 수로 봤다. 겹친 파일 셋: `config/quality/gate-tests.properties`
· `tools/image-hygiene-check.sh` · `tools/prod-env.sh`.

| 축 | 결과 |
|---|---|
| main 쪽 추가 줄(1+4+61) 유실 | **0**(축어 재검색) |
| 내 쪽 추가 줄(4+17+19) 유실 | **0** |
| gate-tests 중복 등재 줄 · properties 중복 키 | 0 · 0(등재 587 줄 · 내 항목 1) |
| 해석된 compose 서비스 env 키 등식 | 목록 26 == 해석 결과(`_prod_config_surface_ok` 재측정 OK) |

**#230 이 이 레인의 test 하나를 고치게 했다.** 그 PR 이 `InProcessGrpcServer`(서버·채널 보일러플레이트)와
`BidPredictionServicers.kt`(이 패키지 servicer 의 자리)를 뽑았고, 이 레인의 새 wire test 는 그 둘을
모르던 판이라 서버 기동 보일러플레이트를 **자기 안에 두 번** 갖고 있었다. 그대로면 #230 이 함께 들인
중복 래칫이 붉다(실측 `adapters 165 / 허용 160`). servicer 를 그 파일로 옮기고 helper 를 쓰게 고친 뒤
**전 모듈 초록**(`adapters 160/160` · `app 132/132`). 단언·축 무변경, 표적 셋 13 test 초록.

그 래칫은 Gradle 이 낸 CPD 리포트를 읽는다 — **리포트가 낡으면 답도 낡는다**(새 clone 에서는 리포트
0 이라 exit 2 「판정 불가」로 선다, 실측). 위 두 수는 병합된 트리에서 `check` 가 방금 낸 리포트로 읽었다.

**버린 측정 하나**(로컬 전용): `one-command-check.sh` 첫 시도가 `:adapters:cpdReportPresenceGate` 에서
「리포트가 잴 소스보다 낡았다」로 멈췄다 — 변이 라운드가 `GrpcBidPredictionGateway.kt` 의 mtime 만 올려
`cpdCheck` 가 UP-TO-DATE 로 건너뛴 결과다(알려진 로컬 전용 꼴 `OPEN-CPD-GATE-RENAME-BYPASS`).
`:adapters:cpdCheck --rerun` 뒤 전건을 처음부터 다시 돌렸다. CI 는 매 회차 새 checkout 이라 이 꼴이 없다.

**`ml-engine` 은 이 slice 가 만지지 않았다**(내 diff 에 그 경로 0 건). 그 job 의 명령은
`one-command-check.sh` 의 Python 절이 그대로 돈다 — 병합으로 들어온 #230 의 ml-engine 변경 열셋도
그 run 이 함께 봤다.

## CI `container` job — 명령을 ci.yml 에서 **뽑아** 돌렸다

손으로 옮기지 않았다: step 의 `run` 본문을 YAML 파서로 꺼내 그 문자열을 그대로 실행했다(S-22c·S-23b 는
100줄이 넘는 인라인 셸이라 사본을 만들면 「그대로」가 아니다). 러너 환경을 흉내 낸 자리는 **셋뿐**이다 —
job 의 `env:` 블록 · `$GITHUB_ENV`/`$GITHUB_PATH` · `$RUNNER_TEMP`. `BIDVECTOR_RELEASE_TAG` 는 CI 의
`github.sha` 자리라 로컬에서는 HEAD 를 줬다.

| step | 결과 |
|---|---|
| S-20z · S-20z2 워크플로 자기 검사 | rc=0(step 참조 18·매달린 0 · uses 핀 24) |
| S-21 · S-21a · S-21b · S-21c 이미지 넷 + bootJar | rc=0 |
| S-22a 위생 ml-serving | rc=0 · `금지-import-검사=5건 필수-import-검사=1건` |
| S-22b · b2 · b3 위생 app·web·proxy · S-22b4 pip↔lock · S-22c 거부 스모크 | rc=0 |
| S-22d · e · e2 · e3 취약점 넷 | rc=0 — ml-serving 차단후보 0 · allowlist 등재 0 · 미등재 0 |
| S-23 로컬 기동 수렴 · S-23b 컨테이너 스모크 | rc=0 — app·ml-serving·postgres 셋 다 `(healthy)` · 「수집 시작 줄 0」까지 |
| S-23c 리허설 · S-24 실서버 · S-25 정리 · S-26 패키징 스모크 | rc=0 |
| S-27 키 집합 등식 | rc=0 — **키 19개**(템플릿 == compose 세 파일) |
| S-27b 운영 compose 구조 | rc=0 — environment 항목 **26** · 값 없는 통과 키 0 |
| S-27c host nginx · S-27d 가드(1338/0) · S-27e 경보(87건) | rc=0 |

**S-27d 의 첫 줄은 돌리지 않았다** — 그 step 은 `sudo install -d … /run/lock/bidvector-v2` 로 시작하고
이 레인에 `sudo` 가 없다. 그 자리가 **이미 그 step 이 만들려는 모양**임을 `stat` 으로 실측하고(소유자·
group 이 이 사용자 · mode 가 그 `-m` 과 같다) 둘째 줄만 돌렸다. 검사 자신은 자리를 만들지 않고 없으면
exit 2 로 서므로 이 갈음이 판정을 무르게 하지 않는다. **S-22f(SBOM 보관)는 `uses` step 이라 명령이 없다.**

## 이미지 — 크기와 스캔

| 축 | 기준선(이 slice 전) | 지금 | 판정 |
|---|---|---|---|
| ml-serving 크기(`inspect .Size`) | 346,911,370 B | 348,419,469 B | 상한 400,000,000 — 통과(87%) |
| 이미지 안 `import lightgbm` | **exit 1** `OSError: libgomp.so.1: cannot open shared object file` | exit 0 | 위생 게이트의 새 축 |
| 취약점(HIGH·CRITICAL, only-fixed) | — | 차단후보 0 | allowlist 등재 0 유지 |

크기 수가 병합 전후로 3,526 B 달라졌다(348,422,995 → 348,419,469) — 이 slice 와 무관하다(#230 이
`ml-engine` 의 Python 파일 열셋을 고쳐 **출하 wheel 의 바이트**가 달라졌다). 양쪽 다 상한의 87%.

기준선 이미지는 base 커밋의 Dockerfile 그대로 빌드한 것이다. 이 slice 가 그 파일에 더한 것은
**17줄 추가 · 0줄 삭제**라서 그 이미지는 **「libgomp1 RUN 만 없앤 변이」와 같다** — 아래 첫 행이 그것이다.

## 변이 — 다섯을 재고 되돌렸다

변이 전 `git status --porcelain -- <그 경로>` 빈 출력 확인 · 되돌린 뒤 같은 명령 다시 빈 출력 확인.

| 변이 | 재는 게이트 | 결과 |
|---|---|---|
| `libgomp1` RUN 없는 이미지 | `image-hygiene-check.sh` | **exit 1** + 사유(`필수 import 'lightgbm' … OSError: libgomp.so.1 …`) |
| `required.imports=`(값 비움) | 같은 게이트 | **exit 2**(정책 오류) — 「목록이 비어 조용히 통과」가 닫혀 있다 |
| `profiles: ["ml"]` 되살림 | `prod-proxy-sites-check.sh` | **exit 1** · FAIL 둘(기동 서비스 집합 · 선언된 profile) |
| 고정 목록에서 shadow 키 뺌 | `_prod_config_surface_ok` | **1** + 「더해짐[app.BIDVECTOR_ML_SHADOW_ENABLED]」 |
| gateway 의 `minOf(예산, 상한)` → `예산` | `:adapters:test` 표적 셋 | **13 test 중 1 실패** — 새 wire test 만 붉다(`PT49.998S should be <= PT5S`) |

마지막 행이 **test 를 더한 사유**다: 같은 변이 아래 `MlCallPolicyDataTest`(값 단언)와
`DeadlineCancellationRetryTest`(거동 단언)는 **둘 다 초록**이었다 — 두 test 사이에 「출하 값이 wire 에
닿는가」가 비어 있었다.

**게이트 술어를 바꾼 커밋 — 표적 재검증.** 「profile 0」 단언의 첫 판은 **공허했다**(셋째 변이에서
드러났다: profile 을 되살리면 그 서비스가 해석 결과에서 사라져 `.services[…].profiles // []` 가 늘
길이 0 이다). `config --profiles` 는 활성화와 무관하게 선언된 profile 을 내므로 그 축으로 옮기고 양쪽을
다시 쟀다 — 변이에서 `ml` 한 줄(FAIL 둘) · 되돌린 뒤 빈 출력(OK). 그 커밋 뒤 S-27b 를 다시 돌렸다.

## 측정하지 못한 축 둘

1. `BIDVECTOR_PROD_SERVICE_ENV_KEYS` 는 래퍼 여섯(반입·평가 커밋·수집·승격·훑기)의 전제인데 **CI 에 그
   축이 없다** — `prod-guards-check.sh` 의 fixture 가 **같은 배열에서** 만들어진다(실측: 위 넷째 변이를
   넣은 채 그 검사가 **통과 1338 · 어긋남 0**). 그래서 그 등식을 **해석된 운영 compose 에 직접** 재서
   위 표에 넣었다(저장소에 자기 검사 하네스를 더하지 않는다 — 레인 밖 임시 스크립트로 쟀다).
   운영 증인은 첫 반입의 preflight 다.
2. `tools/prod-health.sh` 의 기동 서비스 집합 등식은 **도는 운영 스택**이 있어야 재어진다. 이 레인은
   운영 컨테이너에 손대지 않으므로 그 증인도 첫 반입의 사후 확인이다.

## 완료 기준과 증인

| 기준(계약) | 증인 | 결과 |
|---|---|---|
| D-1 기본값 「켜짐」 | S-27b(서비스 집합·선언 profile 0) · S-27(키 19) · S-27b(env 항목 26) | 초록 |
| D-1 끄는 길은 env 키 하나 | 그 키가 템플릿 ↔ compose ↔ 고정 목록 세 자리에 있다(S-27 · 넷째 변이) | 초록 |
| D-2 서빙이 죽어도 평가는 선다 | 구조(`run --rm --no-deps`) · 거동(16C `ShadowCommitRunCarriageTest` — 새로 짓지 않았다) | 초록 |
| D-3 `libgomp1` + 실 import 게이트 | S-22a · 변이 둘 · 크기 87% · 차단후보 0 | 초록 |
| D-4 값 **무변경**, 표지만 | `MlCallPolicyDataTest` 의 값 7칸 단언이 **편집 없이** 초록 | 초록 |
| D-4 ⓑ 값이 wire 에 닿는다 | `MlCallPolicyDeadlineWireTest`(양성 + 같은 클래스의 음성 대조) · 다섯째 변이 | 초록 |
| D-4 ⓒ OPEN 둘의 처분 | capability-map 두 행(닫지 않았다 · 하나는 미등재였고 함께 들였다) | 갱신 |
| D-5 키 집합 등식 | S-27 | 초록 |

## 장비 전제

Playwright 의 브라우저 시스템 패키지(apt)와 docker 는 이 장비에 이미 있다(`one-command-check.sh` 머리
주석의 전제 — 이 slice 가 바꾸지 않았다). `shfmt` 는 S-27e 의 전제이고 이 레인에 없어 CI 와 같은
방법(핀한 릴리스 + 체크섬)으로 깔아 돌렸다.
