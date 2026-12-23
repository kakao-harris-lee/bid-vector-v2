실측 HEAD: 55b0382bb4d72de83796648c9fdcf0b8bbfbecf7

# rollback — chore journey-volume-leak

되돌리면 여정 하네스는 base 의 거동으로 돌아간다 — run 마다 익명 볼륨 하나가 남고, 그 사실을
말하는 자리가 없다. **새 wiring 을 끄는 것이 아니라 기존 거두기 경로의 인자와 그 거둠을 재는
판정을 함께 거두는 것**이므로 부분 되돌림(판정만 남기기)은 쓰지 않는다 — 판정만 남으면 거둠이
없는 트리에서 여정 레인이 늘 붉다.

## 머지 전 — in_scope 경로 한정 복원

```
git restore --source=985574552af9a9776af1f241f25061ff4d5dc9e4 --staged --worktree -- \
  web/config/gate-tests.txt \
  web/e2e/harness/container-marker.mjs \
  web/e2e/harness/container-marker.test.mjs \
  web/e2e/harness/container-volume.mjs \
  web/e2e/harness/container-volume.test.mjs \
  web/e2e/harness/journey-up.mjs \
  web/scripts/check-journey-results.mjs \
  web/scripts/journey-run-begin.mjs
```

머지 뒤라면 그 PR 의 머지 커밋을 revert 한다.

## 복원 목록의 출처

`git diff --name-status <base>..<실측 HEAD>` 의 기계 산출에서 이 slice 의 evidence 디렉터리를 뺀
것이다. 산출과 위 목록의 양방향 차(`comm -23`·`comm -13`)가 **둘 다 빈 출력**이어야 한다 —
그 등식은 「내가 커밋하지 않아도 들어오는 경로가 있는가」를 함께 받는다.

## 공유 파일

`web/config/gate-tests.txt` 는 공유 등록부다. `git log --oneline <base>..<실측 HEAD> -- <그 파일>`
이 **이 slice 의 커밋 하나**만 내므로 범위 복원이 남의 줄을 걷지 않는다(겹치는 slice 가 있으면
그 파일은 커밋 해시로 hunk 를 격리해야 한다). 하네스 경로(`CLAUDE.md`·`.claude/**`)는 되돌리지
않는다 — 이 slice 는 그 경로를 만지지 않는다(scope.md 「하네스 레인 변경」).

## 실측 — 버릴 `git clone --shared` (공유 저장소에는 쓰지 않는다)

| 확인 | 결과 |
|---|---|
| ① 복원 명령 | exit 0 |
| ② 복원이 바꾼 것 | `D 2 · M 6` — 새 모듈 둘이 사라지고 고친 여섯이 base 로 |
| ③ `git diff <base> -- <경로들>` | **0 바이트**(빈 출력) |
| ③b 복원 목록 등식 | `comm -23`·`comm -13` 둘 다 빈 출력 |
| ④ 되돌린 트리의 하네스 unit test — `npx vitest run e2e/harness` | `6 files / 119 passed`, exit 0 |
| 트리 동일성 | 고친 여섯은 blob 해시가 base 와 같고, 새 둘은 **base 에도 되돌린 트리에도 없다**(②의 `D` 와 ③의 빈 출력이 같은 사실을 두 축으로 낸다) |

`node_modules` 는 이 worktree 의 것을 `cp -al` 로 걸어 썼다(clone 에 `npm ci` 를 다시 돌리지 않는다).
clone 은 측정 뒤 지웠다.

## 실측 자리의 유효성

실측 HEAD 는 이 slice 의 **마지막 산출물 커밋**이고, 그 뒤 커밋은 이 evidence 디렉터리뿐이다.
판정 SHA 와의 유효성은 verifier 가 다음 둘로 본다:
`git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 여덟 경로>` 가 빈 출력인가와
`git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력인가.
