# chore journey-volume-leak — 여정 하네스가 run 마다 익명 볼륨 하나를 남긴다

```yaml
milestone: chore
slice: journey-volume-leak-20261223
base_sha: 985574552af9a9776af1f241f25061ff4d5dc9e4
head_sha: 정본은 PR 의 head(리뷰 요청 때 판정 SHA 로 고정)
in_scope:
  - web/e2e/harness/journey-up.mjs
  - web/e2e/harness/container-volume.mjs
  - web/e2e/harness/container-volume.test.mjs
  - web/e2e/harness/container-marker.mjs
  - web/e2e/harness/container-marker.test.mjs
  - web/scripts/check-journey-results.mjs
  - web/config/gate-tests.txt
  - reports/evidence/chore/journey-volume-leak-20261223/
out_of_scope:
  - 이미 남아 있는 볼륨의 정리(2026-12-23 에 운영자 승인으로 따로 했다)
  - 하네스의 다른 거동(포트 · 이름 · 기동 순서 · 여정 spec)
  - docker daemon 설정
acceptance_commands:
  - .github/workflows/ci.yml 의 web job 이 돌리는 run 단계 전부를 그 순서로(러너에 도구를 까는 단계는 뺀다)
  - python3 tools/duplication-ratchet.py (web 축 한도 0)
  - evidence 를 쓰므로 Kotlin 의 leakPatternGate — ~/.local/bin/bv-build.sh ./gradlew --no-daemon leakPatternGate
rollback: 머지 전 — in_scope 산출물 경로를 base 에서 git restore --source=<base> --staged --worktree -- 로 · 머지 뒤 — 그 PR 의 머지 커밋 revert
```

## 왜

`journey-up.mjs` 는 버릴 Postgres 를 `docker run --rm -d` 로 띄우고 `docker rm -f <이름>` 으로 거둔다(두 자리 — 종료
걸음과 `exit` 핸들러). 그 이미지는 데이터 디렉터리를 볼륨으로 선언하므로 컨테이너마다 익명 볼륨이 하나 생기고,
`rm -f` 는 `-v` 없이는 그것을 지우지 않는다. 2026-12-23 이 장비에서 쓰이지 않는 익명 볼륨 1261 개 가운데 1087 개가 이
하네스의 것이었다(약 52MB 씩 — DB 이름으로 판별). 빈 볼륨 실험: `rm -f` 뒤 1 남음 · `rm -f -v` 뒤 0.
2026-12-22 의 디스크 가득(WSL 끊김 · 운영 47 분 정지)에 이 누수가 한몫을 했다.

## 결정

- **D-1**: 컨테이너를 거두는 두 자리가 **한 함수**를 부르고 그 함수가 `rm -f -v` 를 쓴다. 인자 배열이 두 자리에
  따로 살지 않는다.
- **D-2 거동으로 잠근다**: 인자 등식 unit test 하나로 끝내지 않는다 — 호출부 한 자리가 옛 꼴로 돌아가면 그 test 는
  초록이다. 하네스가 종료 걸음에서 **자기가 띄운 컨테이너에 붙어 있던 볼륨이 사라졌는지**를 확인하고, 남아 있으면
  기존 teardown 걸음 감싸개의 문면으로 실패를 말한다(여정 run 마다 CI 와 로컬에서 돈다). `exit` 핸들러는 동기
  호출만 쓸 수 있으므로 거기서는 같은 함수를 부르는 데까지다.
- **D-3**: 볼륨 이름은 컨테이너를 띄운 직후 `docker inspect` 로 읽어 둔다(거둔 뒤에는 읽을 수 없다). 읽지 못하면
  조용히 「볼륨 없음」으로 넘기지 않는다.

## verifier 표적

| 변이 | 붉어야 하는 것 |
|---|---|
| 함수에서 `-v` 를 뺀다 | unit test 와 실제 여정 run 의 종료 확인 둘 다 |
| 종료 걸음의 호출부만 옛 `rm -f` 로 | 실제 여정 run 의 종료 확인 |
| 볼륨 이름 읽기를 빈 목록으로 | 그 자리의 실패 |

전후 계수: 고치기 전 run 한 번에 쓰이지 않는 볼륨 +1 · 고친 뒤 +0(같은 장비 · run 앞뒤의 `docker volume ls -qf dangling=true | wc -l`).
여정 하네스는 호스트에 하나만 돈다 — 띄우기 전에 `pgrep -af 'node .*journey-up'` 로 본다.

## 알려진 제한 — 착수 시점

- 하네스가 `SIGKILL` 로 죽으면 종료 걸음이 돌지 않아 컨테이너와 볼륨이 남는다. 남은 컨테이너를 거두라고 하네스나
  문서가 안내하는 명령이 있으면 그 문면도 `-v` 를 갖게 같은 커밋에서 고친다(있는지는 구현 레인이 전수한다).
- 다른 프로젝트나 손으로 띄운 컨테이너가 남긴 볼륨은 이 fix 의 범위가 아니다.
- 게이트가 판정을 믿는 범위는 셋이다 — 자리(checkout 별 경로) · 쓴 시각이 이 실행 리포트의 시작 시각보다 앞서지 않음 ·
  꼴. 같은 사용자로 임시 디렉터리에 **새** 판정을 지어 쓰는 쪽은 막지 않는다(함께 읽는 Playwright 리포트와 같은 신뢰
  수준이고, 하네스나 게이트 자체를 고치는 저자와 같은 경계 밖이다).

## in_scope 갱신 사유 (구현 라운드)

- `container-volume.mjs`·`container-volume.test.mjs` — D-1 이 말한 「한 함수」와 D-3 의 읽기·판정.
- `container-marker.mjs`·`container-marker.test.mjs` — **묵은 락 수거가 셋째 거두는 자리**다(죽은
  소유자의 컨테이너를 같은 `rm -f` 로 걷는다 — 「알려진 제한」의 SIGKILL 잔존 경로가 바로 그것이다).
  같은 누수이므로 같은 함수를 부르게 하고, 인자 등식 test 를 그 꼴로 고쳤다.
- `check-journey-results.mjs` — **Playwright 는 webServer 의 종료 코드를 보지 않는다**(1.64 실측:
  teardown 은 `close` 만 기다리고 코드를 읽지 않는다). 종료 걸음의 판정이 여정 run 의 종료 코드에
  닿는 자리는 이 게이트뿐이다(그 체인의 마지막 명령).
- `config/gate-tests.txt` — 새 게이트 test 의 등재(그 등재가 없으면 W-7 이 그 파일을 요구하지 않는다).
- `journey-run-begin.mjs` 는 **base 로 되돌려 목록에서 뺐다**(수정 라운드 1): D-6 을 시각으로 닫으면
  — 게이트가 이 실행 리포트의 시작 시각보다 앞서 쓰인 판정을 거부한다 — 지난 실행의 판정을 지우는
  걸음이 필요 없다. 지우기에만 기대면 그 한 줄이 사라질 때 지난 실행의 초록이 이 실행의 것이 된다.

## 계약 갱신 ① (2026-12-24 · 리뷰 뒤)

두 판정(verifier `ready-for-review` · code-reviewer `approve`)의 지적을 같은 PR 에서 닫는다.

- **D-2 보정**: 종료 걸음의 판정은 감싸개의 문면이 아니라 **판정 파일**로 남고 여정 레인의 마지막 게이트가 읽는다
  (사유는 위 「in_scope 갱신 사유」의 Playwright 항).
- **D-5 세지 못한 것은 사라진 것이 아니다**: 잔존 판정은 셋으로 갈린다 — 사라짐 · 남음 · 세지 못함. 「사라짐」은 docker 의
  **성공한 답**에서만 나온다. docker 가 답하지 않았거나 답을 읽을 수 없으면 「세지 못함」이고 게이트는 붉다.
- **D-6 판정은 이 실행의 것이어야 한다**: 게이트가 지난 실행의 판정을 이 실행의 것으로 읽지 않고, 다른 checkout 의 실행이
  이 실행의 판정을 지우거나 덮어써 판정을 뒤집지 못한다. 그 성질을 test 가 잠근다(시작 표지의 지우기에만 기대지 않는다).
- **D-7 판정 걸음이 정리를 막지 않는다**: 판정을 쓰다 실패해도 그 뒤의 정리(실행 상태 디렉터리 · 맥락 파일 · 락)는 돈다.
- 새 docker 호출에는 종료 예산 안의 시간 상한을 둔다.
- test: 판정 쓰기 ↔ 읽기의 왕복 · 볼륨 이름을 읽는 docker 인자 · D-5 의 세 갈래 · D-6 의 거부.

등재만 한다: `exit` 핸들러의 호출부는 어느 게이트도 보지 않는다(동기 호출만 되는 자리 — 인자는 같은 함수가 준다) ·
`tools/sample-import-6g.sh` 가 `-v` 없이 컨테이너를 거두는 것은 이 PR 의 범위 밖이다(후속 후보).

## 계약 갱신 ② (2026-12-24 · 재검증 뒤)

재검증(verifier `ready-for-review` · code-reviewer `approve`)이 남긴 low 를 한 커밋으로 닫는다.

- **D-5 보정**: 목록 질의가 시간 상한을 넘겼으면 종료 코드가 0 이어도 「세지 못함」이다(`spawnSync` 가 돌려주는 `error`).
- **D-6 보정 — 「test 가 잠근다」의 범위**: 시작 시각을 리포트에서 꺼내는 일까지 판정 함수가 한다(게이트는 리포트 객체를
  넘길 뿐이다) · 판정 자리 상수가 checkout 별 꼴임을 test 가 본다. 게이트 스크립트 본문에 남는 두 줄(판정 파일 읽기 · 문제가
  있으면 종료 1)은 unit 이 보지 않는다 — 그 줄의 증인은 여정 체인의 변이 실측이다(알려진 제한).

## 하네스 레인 변경

없음 — 리뷰 요청 때마다 `git log --oneline 985574552..HEAD -- CLAUDE.md .claude/` 로 다시 본다.
