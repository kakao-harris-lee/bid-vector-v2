# M16 / 16E — 실행과 결과

base: `fbce377417bb2d690c2cd6c4548ebf445c561507`(main, PR #231 머지 커밋)
병합해 들인 main **둘**(팀장 지시, 고정 SHA): `9099ab64dc1d61c6701bd98493b7756f501cca8d`(PR #230) ·
`9f154069d5338d1af4c175a90323a6d725cbb491`(PR #228 · 17B) — **rollback 복원 원천은 뒤엣것**이다
head: `79f9f2a5571853497eb6d146ceaefb80a51e133e` — **마지막 산출물 커밋**(#233 병합). evidence 커밋은
구조상 그 뒤에 온다. **acceptance 의 정본은 PR head 의 CI 다.**

## acceptance — 병합된 트리에서

| 명령 | 결과 |
|---|---|
| `./gradlew --no-daemon check --continue` | **BUILD SUCCESSFUL in 45m 22s** · ` FAILED$` 계수 0 |
| CI `container` job step 전건 | **25 step 전부 rc=0** |
| `./tools/prod-guards-check.sh` | 통과 **1364** · 어긋남 0(r1 이 26 개를 더했다) |
| `./tools/one-command-check.sh` | **rc=0** · **28 단계** 전부(#230 이 중복 래칫을 그 안에 넣어 27→28) · 여정 33(flaky 0 · spec 10/10) |

같은 넷을 **병합 전 트리에서도** 돌렸고 수는 같았다(이미지 크기 하나만 달라졌다 — 아래). `--continue`
로 돈 이유: 첫 빨강에서 멈추면 「그 밖은 통과」가 미측정이 된다. 실패 task 0 이라 선택이 결과를
바꾸지 않는다. 병합 전 45분 run 은 게이트 술어를 고치기 전 트리를 봤고, **지금 표의 넷은 마지막
산출물 커밋의 트리**를 본다.

## main 병합 **둘** — 계수로 확인했다

`git merge --no-ff <고정 SHA>`(움직이는 `origin/main` 아님) · 둘 다 **충돌 0** · 부모 둘. 충돌 0 자동
병합이 같은 본문을 접는 것이 이 저장소의 교훈이라 수로 봤다.

**첫째: `9099ab64d`(PR #230).** 겹친 파일 셋 — `config/quality/gate-tests.properties` ·
`tools/image-hygiene-check.sh` · `tools/prod-env.sh`.

| 축 | 결과 |
|---|---|
| main 쪽 추가 줄(1+4+61) 유실 | **0**(축어 재검색) |
| 내 쪽 추가 줄(4+17+19) 유실 | **0** |
| gate-tests 중복 등재 줄 · properties 중복 키 | 0 · 0(등재 587 줄 · 내 항목 1) |
| 해석된 compose 서비스 env 키 등식 | 목록 26 == 해석 결과(`_prod_config_surface_ok` 재측정 OK) |

**둘째: `9f154069d`(PR #228 · 17B).** 겹친 파일 셋 — `config/quality/gate-tests.properties` ·
`docs/discovery/capability-map.md` · `docs/runbook/m7-7f-production.md`. 그 PR 은 중복 래칫의
`workflow` 한도(38→37)와 `adapters/src/test` 의 공용 하네스도 만졌다.

| 축 | 결과 |
|---|---|
| main 쪽 추가 줄(7+5+30) 유실 | **0** |
| 내 쪽 추가 줄(4+2+91) 유실 | **0** |
| gate-tests 중복 등재 줄 · properties 중복 키 | 0 · 0(등재 **594** 줄 · 내 항목 1) |
| 중복 래칫(리포트 **전 모듈 재생성** 뒤) | 전부 통과 — `adapters` **152 / 허용 160**(17B 의 하네스 추출이 8 을 줄였다 · 내 기여는 0) · `workflow` **37/37**(17B 의 새 한도) · 그 밖 등식 |
| 가드 · S-27 · S-27b · 이미지 위생 | 1364/0 · 키 18 · 운반 등식 포함 OK · 필수-import 1건 |

래칫이 「`adapters` 기준을 152 로 낮출 수 있다」를 찍는다 — **낮추지 않았다**. 그 한도는 공유 파일이고
지금 다른 레인 넷이 `adapters/src/test` 에 작업 중이라, 이 slice 가 조이면 그 레인들이 중간에 붉는다.
이 slice 의 기여가 0 인 것은 위 수가 보인다(160 → 152 는 17B 쪽 감소다).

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
**같은 꼴이 수정 r1c 에서 또 났다**(변이 라운드가 같은 파일의 mtime 을 올렸다) — 같은 처방으로 닫았다.
이 레인에서 변이를 재는 라운드마다 반복되는 로컬 전용 비용이다.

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
| S-27 키 집합 등식 | rc=0 — **키 18개**(템플릿 == compose 세 파일 · base 와 같다) |
| S-27b 운영 compose 구조 | rc=0 — environment 항목 **26** · 값 없는 통과 키 0 · **설정 통로 등식**과 **두 집합의 합집합 등식**(r1 에 들였다) |
| S-27c host nginx · S-27d 가드(1364/0) · S-27e 경보(87건) | rc=0 |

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

1. ~~`BIDVECTOR_PROD_SERVICE_ENV_KEYS` 의 증인이 CI 밖이다~~ — **수정 r1 에서 닫았다.** 그 등식과 값
   꼴 술어 둘을 **S-27b** 로 들였다(그 검사는 해석된 운영 compose 를 이미 손에 들고 있다). 변이 ①②
   가 양쪽을 잰다. `prod-guards-check.sh` 의 fixture 가 같은 배열에서 만들어져 그 검사만으로는
   초록인 것은 그대로다(실측: 변이 ② 를 넣은 채 그 검사가 **통과 1338 · 어긋남 0** — 이 사실이 자리를
   S-27b 로 옮긴 사유다).
2. `tools/prod-health.sh` 의 기동 서비스 집합 등식은 **도는 운영 스택**이 있어야 재어진다. 이 레인은
   운영 컨테이너에 손대지 않으므로 그 증인도 첫 반입의 사후 확인이다.

## 완료 기준과 증인

| 기준(계약) | 증인 | 결과 |
|---|---|---|
| D-1 기본값 「켜짐」 | S-27b(서비스 집합 · 선언 profile 0 · **켜기 리터럴 == true**) · S-27(키 **18**) · S-27b(env 항목 26) | 초록 |
| D-1 끄는 길은 **PR** 이다 | 운영 env 파일에 그 키가 **없다**(템플릿 18 == base) · 그 리터럴을 바꾸면 S-27b 가 붉다(r1 변이 ①) | 초록 |
| D-2 서빙이 죽어도 평가는 선다 | 구조(`run --rm --no-deps` · `depends_on` 에 그 서비스 없음 · 채널 지연 연결) · 거동(16C `ShadowRecordingMlAnalysisTest` 의 미가용·던짐 결말에서 반환 동일 + gateway transport 실패 매핑 — r1 에서 이름을 고쳤다, vr L-3) | 초록 |
| D-10 기록 축이 반입 수용을 막지 않는다 | `_prod_health_verdict` 전수 가드 · 반입 계획 줄 argv 등식 · r1 변이 ③④ | 초록 |
| D-3 `libgomp1` + 실 import 게이트 | S-22a · 변이 둘 · 크기 87% · 차단후보 0 | 초록 |
| D-4 값 **무변경**, 표지만 | `MlCallPolicyDataTest` 의 값 7칸 단언이 **편집 없이** 초록 · 두 정책의 `source` 가 base 와 바이트로 같다(r1 — 임베딩 쪽을 되돌렸다) | 초록 |
| D-4 ⓑ 값이 wire 에 닿는다 | `MlCallPolicyDeadlineWireTest`(양성 + 같은 클래스의 음성 대조) · 다섯째 변이 | 초록 |
| D-4 ⓒ OPEN 둘의 처분 | capability-map 두 행(닫지 않았다 · 하나는 미등재였고 함께 들였다) | 갱신 |
| D-5 키 집합 등식 | S-27(키 18) + **S-27b 의 설정 통로 등식**(r1 에 들였다) | 초록 |

## 수정 라운드 1 — 재현과 변이

리뷰 둘의 지적 전제를 **고치기 전에 재현**했다.

| 전제 | 재현 |
|---|---|
| 새 env 키가 이전 release 로의 되돌림을 막는다(sr F-2) | 그 키를 가진 env 파일 + **18키 템플릿의 트리**에서 `prod-env-keys-check --env-file` → `rc=1 · env 파일 에만: BIDVECTOR_APP_ML_SHADOW_ENABLED`. 되돌림은 `exec prod-deploy.sh` 이고 그 preflight 가 이 검사를 지난다 |
| 반입이 기록 축을 기다리고 실패로 읽는다(sr F-1 · cr M-2) | `prod-deploy.sh` 의 `up -d --wait`(목록 없음) → `_deploy_failed` → `current`·`pending` 이 **그 뒤 줄**에서만 옮겨진다(코드로 확인) |
| 임베딩 정책의 `source` 가 wire 로 나간다(cr M-1) | `resolveMlCallPolicy` → `versionLabel` → `mapEmbedRequest` → `setDeadlinePolicyVersion` (코드로 끝까지) |

| r1 변이 | 재는 게이트 | 결과 |
|---|---|---|
| ① 켜기 리터럴 `true` → `false` | S-27b · 반입 preflight 술어 | **FAIL/1** + 「조용히 꺼진 채 뜬다」 사유 |
| ② 고정 env 키 목록에서 shadow 키 뺌 | S-27b(r1 에 들인 설정 통로 등식) | **FAIL** + 「더해짐[…]」 |
| ③ `up --wait` 에서 막는 집합 목록 제거(앞 판의 꼴) | `prod-guards-check.sh` | **어긋남 2**(argv 등식 + 「목록 없이 불리지 않는다」) |
| ④ ml-serving 을 막는 집합으로 옮김 | 같은 검사 | **어긋남 9**(기록 축 두 갈래가 막기 시작 · 보고 줄 소실 · 배열 성분 단언) |

③④ 가 이 라운드의 하중을 잡는다 — 「기록 축만 붉을 때 반입이 계속되는가」. ①② 는 r1 이 **게이트를
CI 로 들인** 자리를 잰다(앞 판에서는 그 둘의 증인이 CI 밖이었다 — 알려진 제한 1 이 그래서 닫혔다).

### verifier r1 을 같은 라운드에 넣었다(medium 2 · low 4)

전제를 **다시 재현**했다(verifier 의 수를 옮기지 않았다).

| 전제 | 재현 |
|---|---|
| 옛 release 로 되돌리면 ml-serving 컨테이너가 남는다(vr M-1 ②) | 격리 프로젝트에서 profile 없는 정의로 `up -d` → **profile 붙은 옛 정의로 `up -d`** → `ps` 에 그대로 `running`. 처방도 쟀다: `stop`+`rm -f` 뒤 `ps` 에서 사라지고 옛 정의의 `up -d` 는 다시 띄우지 않는다 |
| 주소 리터럴의 운반에 증인이 없다(vr M-2) | 포트를 바꾼 변이에서 CI 축 전부 초록(verifier 실측) — 이 라운드가 그 증인을 세웠다 |
| 출하값과 같은 수를 리터럴로 박으면 wire test 가 통과한다(vr L-2) | 아래 변이 ⑦ |

| vr 변이 | 재는 게이트 | 결과 |
|---|---|---|
| ⑤ shadow 주소 포트 → 50052 | S-27b(새 운반 단언) | **FAIL** + 「bind 포트와 다르다: 50052 ≠ 50051」 |
| ⑥ 서빙의 `ML_ENGINE_BIND` 포트 → 50052 | 같은 단언 | **FAIL** + 「50051 ≠ 50052」(기대값을 해석 결과에서 지으므로 **어느 쪽을 바꿔도** 깨진다) |
| ⑥b 주소 host → 지어낸 이름 | 같은 단언 | **FAIL 2**(서비스 부재 + bind 를 읽지 못함) |
| ⑦ gateway 상한 → 리터럴 `Duration.ofSeconds(5)` | `:adapters:test` 표적 넷 | **20 test 중 1 실패** — r1c 가 더한 **둘째 단언만** 붉다(앞 판에서는 넷 전부 초록이었다) |

변이는 전부 `git diff --numstat` 로 적용을 확인한 뒤 쟀고 되돌린 뒤 porcelain 0 이다.

**그 둘째 단언이 처음엔 중복 래칫을 붉혔다**(실측 `adapters 161 / 허용 160`) — 첫 단언의 블록을 그대로
복제했기 때문이다. 사본을 두지 않고 private helper 하나로 뽑아 **160 으로 되돌렸다**(변이 ⑦ 의 감지력은
그대로). 그 과정에서 **측정 함정 하나를 또 밟았다**: 래칫은 `*-observed.xml` 을 읽는데
`cpdCheck --rerun` 은 그 리포트를 새로 내지 않아 고친 뒤에도 161 이 나왔고, `cpdCheckObserved --rerun`
뒤에 160 이 됐다. 「리포트가 낡으면 답도 낡는다」의 세 번째 자리다.

**vr L-1·L-4 는 r1 에서 이미 닫혔다** — 값 꼴 축은 리터럴 **등식** 단언으로(처방보다 좁다: 끄는 길이
PR 이므로 `false` 도 받지 않는다) · 고정 키 목록의 CI 증인은 S-27b 의 `_prod_config_surface_ok` 호출로.

### 통합 재리뷰 r2 — 전제를 코드로 확인하고 문면 셋을 고쳤다(medium 1 · low 3 · 코드 결함 0)

블로커는 **문장 하나**였다: 「기록을 당장 멈추는 것은 서비스를 내리는 쪽이다」. **거짓이다.**

| 확인한 사실(코드로 끝까지) | 결과 |
|---|---|
| `ShadowRecordingMlAnalysis.runShadow` | `probe` 가 **값으로 돌아온 결말 전부**에 `writeRecord` 를 부른다 — 결말별 분기가 없고 소진 `when` 이 `PredictionUnavailable` 을 센다(던진 예외만 `probeFailed` 로 빠진다) |
| `PricePathStage.evaluate` | **표본 조회를 먼저** 하고 `Supplied` 일 때만 예측으로 간다 |
| 자리 | 조회·쓰기가 평가 run 과 **같은 DataSource** 다(`MlShadowAssembly` 가 하나를 둘에 넘긴다) |

→ `stop ml-serving` 이 멈추는 것은 **예측 호출뿐**이고 후보마다 표본 조회 한 번 + 행 쓰기 한 건이
남는다. 그 문장을 셋에서 고쳤다(scope.md D-1 · compose 주석 · runbook §17) — 긴급 스위치 부재의
근거는 **첫째 하나**만 남기고, **남는 긴급 시나리오는 판정이 아니라 run 비용**이며 처방은 **PR + 새
release** 임을 §17 에 적었다(host 에서 compose 를 고쳐 올리는 길은 §3 의 트리 요구 때문에 없다).
R-2(선행 걸음의 트리)·R-3(다음 반입이 다시 띄운다)도 각 한 구절. R-1(b)·R-4 는 넘김(제한 13·14).

**그 커밋의 거동 0 을 쟀다**: compose 변경은 **주석뿐**(비주석 줄 변경 **0**)이고 해석된 운영 설정이
**바이트 동일**이다(같은 자리값 env 로 양쪽 `config --format json` → `cmp` 동일). 그래서 이 커밋은
게이트 축을 움직이지 않는다 — 그래도 가드·S-27·S-27b 를 다시 돌려 초록을 확인했다.

### 세 번째 main 병합 — `ea6c0bfdf`(#233 · M16/16A2)

r2 동결·push 뒤 PR 이 **CONFLICTING** 으로 바뀌어(main 이 또 움직였다) 같은 라운드에서 들였다. 충돌
둘은 **합집합**이다 — 어느 쪽도 남의 줄을 지우지 않았다.

| 충돌 | 해소 |
|---|---|
| `config/quality/runbook-prod-path-lines.txt` | 16A2 의 래퍼 줄 하나 + 내 `ENVF=…` 둘을 모두 남겼다 |
| `docs/runbook/m7-7f-production.md` | **양쪽이 `## 16.` 을 새로 만들었다.** 16A2 가 먼저 머지됐으므로 번호는 그쪽이 지키고 **내 절을 `## 17.` 로 옮겼다** · 내 절을 가리키는 참조 **여덟 자리**도 함께 옮겼다(runbook 안 셋 · compose 주석 · `prod-env.sh` 보고 문면 둘 · `prod-health.sh` 주석 · `milestone-16.md`) · 16A2 의 `§16.x` 는 건드리지 않았다 |

**계수로 확인했다**(「병합 합집합 함정」): 공유 파일 다섯에서 양쪽 추가 줄의 유실 — 16A2 쪽 **0**
(path-lines 10 · runbook 312 · capability-map 7 · milestone 47 · gate-tests 0) · 내 쪽은 **다섯**이고
그 다섯은 **전부 내가 §16→§17 로 고친 그 줄들**이다(목록으로 하나씩 대조했다 — 유실이 아니다).
중복 키 0 · gate-tests 등재 594(내 둘 포함).

**병합된 트리에서 마지막 전건을 다시 돌렸다**(이 라운드의 acceptance):

| 명령 | 결과 |
|---|---|
| `./tools/one-command-check.sh` | **통과** — Kotlin 전건 + Python 전건 + web 전건 · 실패 표지 0 · 여정 33 · flaky 0 |
| 그 안의 중복 래칫 | `adapters` **152 / 허용 160** · `workflow` 37/37 · 그 밖 전부 한도와 같다 — **한도는 건드리지 않았다**(152 는 17B 가 내린 수다) |
| `./tools/prod-guards-check.sh` | **1574 통과 · 어긋남 0**(16A2 의 단언 210 이 더해졌다) |
| `./tools/prod-env-keys-check.sh` (S-27) | 키 **18** 등식(템플릿 == compose 세 파일) |
| `./tools/prod-proxy-sites-check.sh` (S-27b) | OK — 하위 라우트 4 등식 + 운영 compose 단언(설정 통로 · 운반 · 합집합) |
| 이미지 축(container job) | **병합이 그 셋을 움직이지 않았다** — `ml-serving.Dockerfile`·`image-hygiene-check.sh`·`image-hygiene-policy.properties` 의 blob 이 r2 커밋과 **같다**(`rev-parse <sha>:<경로>` 비교). CI 가 병합 ref 에서 다시 잰다 |
**vr L-3**(「서빙 부재」 증인 이름)은 세 자리를 고쳤다 — `ShadowCommitRunCarriageTest` 는 seed 에
기초금액이 없어 예측 호출에 닿지 않는다(그 test 의 KDoc). 실제 덮개는 `ShadowRecordingMlAnalysisTest`
의 미가용·던짐 결말 반환 동일 + gateway transport 실패 매핑의 조합이다.

## 장비 전제

Playwright 의 브라우저 시스템 패키지(apt)와 docker 는 이 장비에 이미 있다(`one-command-check.sh` 머리
주석의 전제 — 이 slice 가 바꾸지 않았다). `shfmt` 는 S-27e 의 전제이고 이 레인에 없어 CI 와 같은
방법(핀한 릴리스 + 체크섬)으로 깔아 돌렸다.
