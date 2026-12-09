# M17 / 17m-pulse-cadence — commands

착수 base `e5f569993caef3ee0c6f561049393515c9530d7f`(main · PR #249 머지 커밋) ·
마지막 산출물 커밋 `636b736b14c70360892482dbcaf906c94c379342`(rollback 실측 자리도 같다).

## acceptance — 계약의 명령 그대로

| 명령 | exit |
| --- | --- |
| `./tools/pulse-workflow-check.sh` | 0 |
| `./tools/pulse-check-guard.sh` | 0 |
| `./tools/prod-guards-check.sh` (**전경** — `nohup`·배경은 HUP 가드를 뒤집어 거짓 BAD 를 낸다) | 0 |
| `python3 tools/duplication-ratchet.py` | 0 |
| `./tools/one-command-check.sh` (job `check` · `~/.local/bin/bv-build.sh` 로) | 아래 「전건」 |

**수를 여기 적지 않는다.** 변이 대조 건수·가드 경우 수·통과 수는 각 스크립트의 **끝 줄**이 센다 —
손으로 옮긴 수는 라운드마다 낡는다.

**전건.** evidence 를 **스테이징한 뒤** 돌렸다 — `git ls-files` 로 훑는 게이트는 미추적 신설 파일을
보지 않으므로 그 전의 초록은 evidence 를 재지 않은 초록이다.

**전건 1 회는 마지막 걸음에서 섰다.** Kotlin `check` · `qualityBaseline` · 중복 래칫 · Python
S-1~S-12 · web W-1~W-12 가 전부 지났고(로그에 `BAD`·`FAIL` 줄 0), **W-13(여정 e2e)이 포트 충돌로
섰다** — `127.0.0.1:4174 is already used`. **다른 레인의 여정 실행이 그 포트를 쥐고 있었다**(여정
하네스는 호스트에 하나다). 이 slice 의 변경이 닿는 자리가 아니다 — 변경 넷 가운데 web 축을 읽는
것이 없다.

그래서 **W-13 만 같은 HEAD·같은 명령으로 따로 다시 돌렸다**(`web` 에서 `npm run test:e2e:journey` —
W-12 가 지은 배포물은 그대로였다). 재실행 전에 포트와 하네스가 빈 것을 확인했고, 그 확인은 패턴을
`[j]ourney-up` 꼴로 써서 했다 — `pgrep -f <패턴>` 은 **자기 명령줄에 걸려** 유령을 센다(이 레인에서
실제로 세 번 그랬다. 라벨에 그 어휘를 적는 것만으로도 걸린다). **그 재실행은 exit 0 이고** 통과·flaky·
건너뜀·중단과 spec 수는 그 명령의 끝 줄이 센다. **재실행이 앞의 섬을 덮지 않는다** — 위 사실이 이
문서의 기록이다. 끝난 뒤 여정 하네스·포트·컨테이너·Gradle daemon 의 잔존을 0 으로 확인했다.

**스크립트 자체의 종료 코드는 잡지 못했다** — 배경으로 분리해 띄워 `$?` 를 받을 자리가 없었다.
걸음별 판정은 **로그의 걸음 표지**로 섰다(위 문단). 다음부터는 래퍼가 종료 코드를 로그 끝 줄에
적게 띄운다.

**이 파일을 고치는 커밋은 그 실측보다 뒤에 오므로** 마지막 HEAD 의 결과 정본은 이 파일이 아니라
**verifier 와 PR 의 조치 코멘트**다.

### 계약 갱신 ①(D-9) 걸음 — `milestone-17.md` 의 문장 셋

전건은 다시 돌리지 않았다(팀장 지시 · head 의 정본은 CI 다). **이 편집이 닿는 게이트를 찾아
돌렸고 전부 초록이다.**

| 명령 | exit |
| --- | --- |
| `./tools/pulse-workflow-check.sh` | 0 |
| `./tools/pulse-check-guard.sh` | 0 |
| `./tools/prod-guards-check.sh` (전경) | 0 |
| `python3 tools/duplication-ratchet.py` | 0 |
| 누출 어휘 참조형 스캔 — `grep -rniE -f config/quality/leak-patterns.txt milestone-17.md` | 매치 0 |

**그 넷 밖에 닿는 게이트는 없다.** `milestone-17.md` 를 **입력으로 읽는** 게이트를 전수로 찾아보면
(`tools/` · `config/quality/` · `build-logic/src/` · Kotlin·web 소스) 나오는 것은 **산문 인용뿐**이다 —
`pulse-workflow-contract.py` 의 주석 한 줄과 web 쪽 승인 목록의 주석 셋이고, 어느 것도 그 파일을
열지 않는다. 그래서 「보장의 수 ↔ 문면」을 묶는 등식은 **없다**(그 자리는 머지된 17M 의 cr r2
LOW-3 가 열어 둔 채다).

## 닿는 CI job — 열거가 아니라 **돌려서** 판정했다

`.github/workflows/ci.yml` 에서 이 slice 가 만진 파일을 읽는 step 을 찾아 그 명령을 그대로 돌렸다.
계약의 acceptance 밖에서 더 돌린 것은 셋이고 **전부 초록**이다.

| 명령 | 무엇을 읽는가 | exit |
| --- | --- | --- |
| `./tools/workflow-step-refs-check.sh .github/workflows` | 워크플로의 `steps.<id>` 참조 축 | 0 |
| `./tools/workflow-action-pins-check.sh .github/workflows` | 액션 핀 집합 등식 | 0 |
| `python3 tools/workflow-action-pins-parity.py .github/workflows` | awk 게이트 ↔ PyYAML 수집 등식 | 0 |

runbook 의 **등재된 줄 집합**(`config/quality/runbook-*-lines.txt`)은 움직이지 않았다 — 이 slice 의
편집은 산문과 표 한 행이고 운영 스크립트 줄을 더하지 않는다. 그 등식을 지는 걸음이
`prod-guards-check.sh`(S-27d)이고 위에서 초록이다. `config/quality/` 는 **in_scope 였지만 비었다**.

## 변이 음성 대조

상설 대조 둘을 더했다(시 칸을 `*/6` 으로 되돌린 판 · `*/2` 로 한 판). 계약의 **우회 표 6 행**이 이
라운드의 요점이다 — 상한의 수를 도로 올리면 그 둘이 **초록이 되어** 게이트가 사유 줄 둘
(「변이본이 초록이다」)로 붉는다. 즉 조이는 쪽의 변경이 되돌려지지 않는다. 리터럴 등식으로 두지
않은 까닭은 **더 촘촘한 판은 받아야** 하기 때문이다.

**변이가 실제로 들어갔는지** 보는 장치(치환이 아무것도 바꾸지 않으면 그 대조를 실패로 돌린다)는
변이 함수에 **이미 있었다** — 세운 것이 아니라 **양성 대조로 확인했다**: 새 리터럴 위에서 **옛
리터럴을 찾는 `sed`** 를 일부러 한 줄 넣으니 「변이가 아무것도 바꾸지 않았다 — 앵커가 어긋났다」로
붉었고(exit 1), 넣은 줄을 걷었다.

일회 실측(우회 표 1·2·6 행)은 버릴 clone 에서 돌렸다: `git clone` → `sed` → `git diff --numstat`
으로 줄이 **실제로 바뀐 것을 본 뒤** → 게이트 → 복원. 축 하나만 재는 변이는
`PULSE_WORKFLOW_CHECK_NO_MUTATION=1` 로 변이본을 가리켜 돌렸다. **기대는 전부 「붉음」이고 전부
붉었다**(변이별 종료 코드 표는 구현 보고에 있다).

## clean-tree 게이트

`git status --porcelain -- <in_scope 경로 개별 인자>` 가 빈 출력이다. **양성 대조 1 회**: 셸 파일 끝에
줄 하나를 더하면 ` M` 이 서고 `truncate -s -1` 로 **비파괴 절삭**한 뒤 다시 빈 출력이 된다.
`git checkout --` 은 쓰지 않았다.

## 누출 게이트

evidence 의 스캔 어휘 매치는 **0 건**이다 — 참조형
`grep -rniE -f config/quality/leak-patterns.txt reports/evidence/m17/17m-pulse-cadence/`.
저장소 변수의 **값**은 어디서도 읽지 않았다.

## 알려진 제한

1. **고쳐졌는지는 이 PR 에서 잴 수 없다** — 예약은 기본 브랜치의 파일에서만 선다(계약 D-5).
2. **게이트는 예약이 촘촘한가만 본다.** 「실제로 떴는가」를 상시로 재는 겹은
   `OPEN-17M-WATCHER-MUTUAL-PULSE` 이고 이 slice 는 닫지 않는다(계약 D-6 ⓓ).
3. **분 칸은 여전히 고정된 수 하나**이고 통지는 하루 스물네 통까지 늘 수 있다 — 둘 다 받지 않은
   것으로 계약에 서 있다(D-5 · D-6 ⓐ).
4. **머지된 slice 의 evidence 와 `milestone-17.md` 는 고치지 않았다** — 그 둘에 낡은 주기 문장이
   남아 있고, 자리는 구현 보고가 적는다.
