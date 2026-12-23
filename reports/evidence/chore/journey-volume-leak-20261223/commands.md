# commands — 전부 이 worktree(`bid-vector-v2-jvol`)와 버릴 `git clone --shared` 에서. 여정 run 은 호스트에 하나뿐이라 띄우기 직전마다 `pgrep -af 'node .*journey-up'` 가 빈 출력인지 보고 돌렸다

전후 계수의 축은 `docker volume ls -qf dangling=true | wc -l` 이고, 여정 run 이 남기는 볼륨은 컨테이너가
떠 있는 동안 `docker inspect <이름> --format '{{json .Mounts}}'` 로 **이름을 특정**해 그것만 지웠다
(`docker volume prune` 은 쓰지 않았다 — 이 호스트에는 남의 볼륨이 있다).

| 명령 | exit | 핵심 결과 한 줄 |
|---|---|---|
| 착수 기준 — `npm run test:e2e:journey` (base 코드 그대로) | 0 | `통과 57 · 건너뜀 0 · spec 17/17` · **쓰이지 않는 볼륨 +1** — 그 run 의 컨테이너에 붙어 있던 이름 하나가 그대로 남았다 |
| 고친 뒤 — 같은 명령 | 0 | 같은 계수에 **+0** · 끝 줄이 센 수를 말한다: `거둔 볼륨 1 · 남은 것 0` |
| D-5 재현 — 실재하는 볼륨 이름 하나를 `volumeResidue` 에 주고 docker 를 없는 소켓으로 보낸다 | — | 정상 docker 에서는 `remaining=[그 이름]`(게이트 문면 「남았다」), 없는 소켓에서는 `remaining=null` + 「세지 못했다」 — **부재와 무응답이 같은 값이 아니다** |
| 변이 ① `-v` 를 함수에서 뺀다 — `npx vitest run e2e/harness/container-volume.test.mjs e2e/harness/container-marker.test.mjs` | 1 | 인자 등식 세 자리가 붉다(두 모듈 · 묶은 락 수거 포함) |
| 변이 ① — 같은 트리에서 `npm run test:e2e:journey` | **1** | spec 은 전부 통과하는데 **게이트가 붉다**: `거둔 뒤에도 볼륨 1개가 남았다` · dangling 계수도 +1 |
| 변이 ② 종료 걸음의 호출부만 옛 꼴로 — 같은 unit test | 0 | **초록이다**(인자 등식은 그대로다) — 이것이 등식만으로 닫히지 않는 까닭이다 |
| 변이 ② — `npm run test:e2e:journey` | **1** | 같은 게이트 문면으로 붉다 · 거둔 컨테이너 이름이 그 문면에 든다 |
| 변이 ③ 볼륨 이름 읽기를 빈 목록으로 — 같은 unit test | 1 | 실제 마운트를 읽는 세 자리가 붉다(나머지는 「빈 목록은 답이 아니다」 쪽이라 초록) |
| 변이 ③ — `npm run test:e2e:journey` | **1** | 기동에서 선다: `컨테이너에 붙은 볼륨이 하나도 없다 — 읽기가 깨졌다` → `Process from config.webServer was not able to start. Exit code: 1` |
| 변이 ④ 거둔 뒤의 목록 질의만 없는 소켓으로 — 같은 unit test | 0 | 초록이다(주입 test 는 호출 인자를 보지 그 환경을 보지 않는다) |
| 변이 ④ — `npm run test:e2e:journey` | **1** | 게이트가 **다른 문면**으로 붉다: `거둔 뒤의 볼륨을 **세지 못했다** — 볼륨 목록을 묻지 못했다(exit=1) …` |
| 변이 ⑤ 판정을 쓰는 줄을 지운다(지난 실행의 판정은 아무도 지우지 않는다) — 같은 unit test | 0 | 초록이다 — 이 줄의 부재는 단위에서 보이지 않는다 |
| 변이 ⑤ — 바로 앞 run 의 **초록 판정이 그 자리에 남아 있는 채** `npm run test:e2e:journey` | **1** | `판정이 이 실행보다 앞서 쓰였다 — 지난 실행의 것이다` · 문면에 든 컨테이너 이름이 이 run 의 것이 아니다 |
| 변이 ⑥ 판정 쓰기가 던진다 — 하네스를 직접 띄우고 `SIGTERM` | 1 | 맥락 파일·락 **둘 다 지워졌다** · 컨테이너 0 · 볼륨 지워짐 · 판정 없음(게이트는 「남기지 않았다」로 붉는다) |
| 음성 대조 — 같은 throw 에 판정 블록만 정리 걸음 **앞**으로 | 1 | 맥락 파일·락 **둘 다 남는다** — 자리를 옮긴 것이 일하는 자리다 |
| 통제군 — 변이 없이 같은 띄우기·`SIGTERM` | 0 | 맥락 파일·락 지워짐 · 판정 있음 · 로그 끝 줄 `거둔 볼륨 1 · 남은 것 0` |
| 변이 ⑦ 상한을 넘기고 **0 으로 끝나는** docker(SIGTERM 을 무시한다) — 실제로 물려 `volumeResidue` 를 부른다 | — | `spawnSync` 가 `status 0 · signal null · error ETIMEDOUT` 을 낸다. 이 커밋 전의 blob 은 `remaining: []`(= 사라졌다 = **통과**) · 지금은 `remaining: null` + `볼륨 목록을 묻다 멈췄다(spawnSync docker ETIMEDOUT, …)` |
| 변이 ⑧ 게이트가 **넘기는 리포트**를 지어낸 것으로(시작 시각 0) — 지난 판정을 둔 채 게이트를 직접 돌린다 | **0** | 거짓 초록이다. 같은 입력에 변이 없는 게이트는 **exit 1** 「앞서 쓰였다」(통제군) · 그 변이에서 `npx vitest run e2e/harness scripts` 는 `39 files / 1177` 전부 초록 — **인자를 고르는 자리는 여전히 unit 밖**이다(그 줄의 증인은 여정 체인 변이뿐) |
| 변이 ⑨ 판정 자리 상수를 고정 이름으로 | 1 | 꼴 단언 한 줄이 붉다(`1 failed / 32 passed`) — 같은 checkout 안에서는 쓰는 쪽·읽는 쪽이 같은 상수를 보므로 여정은 초록인 자리다 |
| 변이 적용·되돌림 | 0 | ①~⑥ 은 이 worktree 에서 `git apply`/`git apply -R` + `git diff --numstat`(각각 한두 파일의 한 줄) · 앞뒤로 `git status --porcelain` 빈 출력(`clean`·`stash` 쓰지 않음) · ⑧⑨ 는 버릴 clone 에서 · ⑦ 은 트리를 바꾸지 않는다(옛 blob 과 지금 것을 같은 가짜 docker 에 물렸다) |
| acceptance — `ci.yml` `web` job 의 run 단계 **전부를 그 순서로**(러너에 도구를 까는 CI 전용 step 제외 · W-12 는 `bv-build.sh` 로 감쌈) | 0 ×13 | W-1 ~ W-13 전부 0 · `vitest 87 files / 2945` · W-7 `등록부 기준 skipped/todo 0` · 스모크 `41 passed` · 여정 `57 passed · 거둔 볼륨 1 · 남은 것 0` |
| acceptance — `python3 tools/duplication-ratchet.py` | 0 | **Web `0 / 허용 0`** · 셸 `5 / 5` · Python `1 / 1` · Kotlin test CPD 열 모듈 전부 한도와 같다(이 slice 는 Kotlin 을 만지지 않는다) |
| acceptance — `~/.local/bin/bv-build.sh ./gradlew --no-daemon cpdCheckObserved --rerun leakPatternGate` | 0 | `BUILD SUCCESSFUL` — 관찰 CPD 리포트를 새로 내고(`--rerun`, 위 래칫이 그것을 읽는다) 그 뒤 누출 어휘 게이트가 돌았다 |
| 비밀값 스캔 — 참조형 `command grep -cniE -f <(command grep -vE '^\s*(#\|$)' config/quality/leak-patterns.txt) <대상>` | — | 이 slice 가 **더한 줄 전부**(`git diff <base>..<실측 HEAD> -- web` 의 `+` 줄)에서 매치 **0** · evidence 디렉터리의 파일도 **0**. 기존 파일 전체로 넓히면 매치가 나오지만 전부 base 에 있던 줄이고 게이트 baseline 의 것이다 |
| rollback 실측 — 버릴 clone | 0 | 복원 exit 0 · `D 2 · M 5` · `git diff <base> -- <경로들>` **0 바이트** · 되돌린 트리의 하네스 unit test `6 files / 119 passed` · 자세한 것은 `rollback.md` |

## 측정의 한계

- **Playwright 는 webServer 의 종료 코드를 보지 않는다**(1.64 의 `WebServerPlugin.teardown` 은
  `close` 만 기다린다). 그래서 하네스가 종료 걸음에서 무엇을 하든 그것만으로는 여정 run 의 종료
  코드가 되지 않는다 — 변이 ①·②·④·⑤ 의 붉음은 **체인의 마지막 게이트**가 낸 것이고, 그 자리가
  이 fix 가 종료 코드에 닿는 유일한 길이다. 그 사실이 `check-journey-results.mjs` 를 in_scope 로
  넣은 까닭이다(scope.md 「in_scope 갱신 사유」).
- 변이 ⑥ 과 그 음성 대조·통제군은 여정 run 이 아니라 **하네스를 직접 띄워** 쟀다. 재는 것이 정리
  걸음의 자리이고 그것은 Playwright 가 보지 않는 구간이기 때문이다.
- 게이트 스크립트에 남는 두 줄(판정 파일 읽기 · 문제가 있으면 종료 1)과 **판정 함수에 무엇을
  넘기는가**는 unit 이 보지 않는다(변이 ⑧ 의 실측). 기준 시각을 꺼내는 계산을 함수 안으로 옮겨
  unit 밖에 남은 것이 「값 계산」에서 「인자 선택」으로 줄었을 뿐이고, 그 자리의 증인은 여정 체인의
  변이다(계약의 알려진 제한).
- 여정 run 은 docker 를 요구한다(버릴 Postgres) — 브라우저 시스템 패키지와 같은 부류의 장비 전제다.
- 변이 ①·② 의 run 이 남긴 볼륨은 이름을 특정해 그것만 지웠고, 그 뒤 계수가 기준값으로 돌아온 것을
  확인했다. 변이 ③ 은 하네스가 기동에서 멈추며 스스로 거뒀다(그 변이는 거두기 인자를 만지지 않는다).
- 마지막 HEAD 의 게이트 결과 정본은 **verifier 와 PR 조치 코멘트**다 — evidence 는 자기 마지막
  커밋의 뒷상태를 담을 수 없다.
