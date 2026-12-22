# commands — worktree 뿌리 · web 명령은 `web/` 에서 · 전부 전경 · 판정은 종료 코드

계약: `scope.md` · 되돌림: `rollback.md` · 운영자 보고의 기록: `docs/runbook/m17-17h-handoff-link-check.md` §5.
**이 slice 가 재지 않은 것**(D-1): 그 runbook 의 §1 응답 축과 §2 기기 축 — 둘 다 운영자의 2026-12-22 보고다.

| 명령 | exit | 핵심 결과 한 줄 |
|---|---|---|
| RED 선행 — `npx vitest run src/screens/WorksheetScreen.test.tsx -t '로그인을 한 번 더'`(산출물 전) | 1 | 두 행 다 붉다 — 그 표지를 찾지 못한다 |
| 같은 명령(산출물 뒤) | 0 | 두 행 통과 — 주소 있음 · 주소 없음 |
| `npm ci` → `lint` → `typecheck` → `gate:src-tree` → `api:types:check` → `test` → `gate:tests` → `build` → `gate:boundary-canary` | 0 ×9 | 경고 0 · 생성 타입 바이트 등식 · vitest 전건 통과 · skipped/todo 0 |
| `npx playwright install chromium` → `test:e2e` → `:app:bootJar` → `test:e2e:journey` | 0 ×4 | 스모크 · 여정 전건 통과 · flaky 0 · spec 수가 등록부와 같다 |
| `./gradlew --no-daemon check` — 마지막 산출물 커밋에서 | 0 | `BUILD SUCCESSFUL` — 문서 셋과 계약을 든 트리다 |
| `python3 tools/duplication-ratchet.py`(`check` 뒤) | 0 | web 축 반복 0 · 허용 0. `check` 앞에서는 종료 2 다 — 새 worktree 에 관찰 CPD 리포트가 없다(선행 조건) |
| 변이 ⓐ 그 안내 줄 제거(numstat 0/1) · ⓑ 「요구할 수 있습니다」 → 「요구합니다」(1/1) | 1 · 1 | 둘 다 새 두 행만 붉다 · 되돌린 통제군은 종료 0 |

- Gradle 둘은 `~/.local/bin/bv-build.sh` 로 감쌌다. 변이는 커밋 뒤에 넣고 한 경로 `git restore` 로 되돌렸다. 수는 박지 않는다.
- **알려진 제한**: 안내 목록의 줄 수와 차례를 잠그는 층은 없다 · 조립한 주소의 갈래는 행에 없다(그 줄이 갈래 판정 밖이라는
  것은 「받은 주소」와 「쓸 수 없음」 두 갈래로 선다) · evidence 커밋 뒤의 HEAD 는 CI 가 잰다(결과 정본은 verifier 와 PR
  조치 코멘트다).
