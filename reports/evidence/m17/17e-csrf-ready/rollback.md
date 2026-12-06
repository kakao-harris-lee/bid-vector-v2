# M17 / 17e-csrf-ready — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 이 브랜치가 병합한
**고정 main 커밋** `97f10c6a6d245cb61b000bfbdce9a097b80ea1f3`(PR #244 머지) 다 — 움직이는
`origin/main` 이 아니다. 이 브랜치는 그 커밋을 병합한 뒤라 공유 파일의 복원이 **머지 순간 #244 의
줄을 지우지 않아야** 하고, 아래 셋이 그것을 센다.

- **ⓐ 그 SHA 에 이 slice 가 없다** — 첫 산출물 커밋 `d5bab4b4f` 로 `git merge-base --is-ancestor`
  가 exit 1(조상 아님). 그러므로 이 복원이 머지 순간 아무것도 지우지 않는다.
- **ⓑ 원천을 바꿨으므로 셋째 단언을 쟀다** — 아래 「복원」 목록 **일곱 전부가** 착수 base
  `08e8b14d9ac20ccb3ea6acd126405c6ee8161dbe` 와 새 원천에서 **같은 blob** 이고, 「삭제」 목록 둘은
  두 원천 모두에 **없다**. 그래서 목록·수·실측을 새 원천 기준으로 다시 세어도 값이 같다. 그 일곱에는
  다른 slice 도 쓰는 **공유 파일**(게이트 test 등록부)이 들어 있어 이 등식이 특히 든다.
- **목록은 기계 산출이다** — `git diff --name-status <원천>..<실측 HEAD>` 의 출력이고 손으로 고치지
  않았다(라운드가 파일을 더하면 이 목록이 함께 움직인다).

**실측 HEAD 는 병합 커밋이다**(마지막 산출물 커밋 뒤에 main 병합이 왔으므로 그 자리가 병합
커밋으로 옮겨 간다). 그 병합은 문서 다섯만 들여왔고 이 slice 의 in_scope 와 겹치지 않는다.

**머지 뒤에 되돌리는 길은 PR revert** 이고 이 문서가 아니다. **되돌릴 DB 변경은 없다**(이 slice 는
마이그레이션도 서버도 건드리지 않는다).

## 복원 — 고친 파일 일곱

```bash
git restore --source=97f10c6a6d245cb61b000bfbdce9a097b80ea1f3 --staged --worktree -- \
  web/config/gate-tests.txt \
  web/e2e/journey/withdrawal.spec.ts \
  web/src/screens/AccountSecuritySection.test.tsx \
  web/src/screens/AccountSecuritySection.tsx \
  web/src/screens/SettingsScreen.test.tsx \
  web/src/screens/SettingsScreen.tsx \
  web/src/session/useSessionCsrf.ts
```

## 삭제 — 신설 둘

`git restore` 는 원천에 없는 파일을 지우지 않는다. 아래 목록은 `git diff --name-status` 산출이라
**아직 추적되지 않은 파일을 보지 못한다** — 이 문서 자신이 생성 시점에 그랬다. 그래서 전칭식으로
받는다: **`reports/evidence/m17/17e-csrf-ready/` 아래 전부가 신설**이고(그 디렉터리는 원천에 없다)
되돌릴 때 그 디렉터리를 통째로 지운다. 열거와 「원천에 없음」 확인은 되돌리는 시점에 재산출한다.

```bash
git rm -rf --quiet -- \
  reports/evidence/m17/17e-csrf-ready \
  web/src/session/useSessionCsrf.test.tsx
```

## 되돌림 자체의 실측 (버릴 clone)

**명령을 문서에서 뽑아 돌렸다** — 위 두 블록을 손으로 베끼지 않고 이 파일에서 그대로 추출했다.
`web/node_modules` 는 작업 worktree 에서 **하드링크 사본**으로 들였다(설치본은 추적 대상이 아니라
복원·비교 어느 축에도 들지 않는다).

| 잰 것 | 결과 |
| --- | --- |
| ① 명령 exit | `git restore` **0** · `git rm` **0** |
| ② 스테이징의 D/M 수 | **D 4 · M 7** — M 은 복원 목록 그대로이고, D 는 삭제 목록 둘이 가리키는 파일 전수(evidence 셋 + 훅 test 하나)다 |
| ③ 원천과의 diff | 추적 파일 diff **0 줄** · 남은 미추적 **0** · 공유 파일(게이트 등록부)의 blob 이 원천과 같다 |
| ④ `npm run typecheck` | exit **0** |
| ⑤ `npm run test` | exit **0** · `Test Files 80 passed (80)` · `Tests 2239 passed (2239)` |
| ⑥ 트리 동일성 | `git write-tree` == `git rev-parse <원천>^{tree}` (`33ea32eff`) |

⑤ 의 수가 산출물 HEAD 보다 작은 것이 **되돌림이 실제로 일어났다는 양성 표지**다 — 이 slice 가
더한 test 파일 하나와 그 단언들이 사라진 상태에서 잰 값이다.

**실측 HEAD**: `db8ce27ec63812386703b535a94a4a3347885a0d`(**main 병합 커밋** — 마지막 산출물
커밋 `9c4df1d8a` 뒤에 그 병합이 왔으므로 실측 자리가 여기로 옮겨 간다).

**이 뒤에 오는 커밋은 evidence 뿐이고, 그 파일은 전부 위 「삭제」 목록의 디렉터리 아래에 있다** —
원천에 없는 신설이므로 되돌림 대상이 움직이지 않는다(전칭식: `reports/evidence/m17/17e-csrf-ready/`
전체가 신설이다. 열거와 원천 부재 확인은 verifier 가 한다).
