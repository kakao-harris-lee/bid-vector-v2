# chore journey-volume-leak — 여정 하네스가 run 마다 익명 볼륨 하나를 남긴다

```yaml
milestone: chore
slice: journey-volume-leak-20261223
base_sha: 985574552af9a9776af1f241f25061ff4d5dc9e4
head_sha: 정본은 PR 의 head(리뷰 요청 때 판정 SHA 로 고정)
in_scope:
  - web/e2e/harness/journey-up.mjs
  - web/e2e/harness/(이 fix 가 만드는 작은 모듈 하나와 그 test — 만들면 같은 커밋에서 이 목록에 이름으로 더한다)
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

## 하네스 레인 변경

없음 — 리뷰 요청 때마다 `git log --oneline 985574552..HEAD -- CLAUDE.md .claude/` 로 다시 본다.
