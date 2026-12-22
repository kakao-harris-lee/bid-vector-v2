# commands — worktree 뿌리 · web 명령은 `web/` 에서 · 전부 전경 · 판정은 종료 코드

계약: `scope.md` · 되돌림: `rollback.md` · 운영자 보고의 기록: `docs/runbook/m17-17h-handoff-link-check.md` §5

**이 slice 가 재지 않은 것**(D-1): 그 runbook 의 §1 응답 축과 §2 기기 축 — 둘 다 운영자의 2026-12-22 보고다.
포털 요청 0 · 운영 DB 접근 0 · 조달청 OpenAPI 호출 0.

| 명령 | exit | 핵심 결과 한 줄 |
|---|---|---|
| RED 선행 — `npx vitest run src/screens/WorksheetScreen.test.tsx -t '로그인을 한 번 더'`(산출물 전) | 1 | 두 행 다 붉다 — 그 표지를 찾지 못한다 |
| 같은 명령(산출물 뒤) | 0 | 두 행 통과 — 주소 있음 · 주소 없음 |
| `npm ci` → `lint` → `typecheck` → `gate:src-tree` → `api:types:check` | 0 ×5 | 경고 0 · 경계 전제 성립 · 생성 타입 바이트 등식 |
| `npm run test` → `gate:tests` → `build` → `gate:boundary-canary` | 0 ×4 | vitest 전건 통과 · skipped/todo 0 |
| `npx playwright install chromium` → `npm run test:e2e` | 0 · 0 | 전건 통과 · flaky 0 |
| `:app:bootJar` → `npm run test:e2e:journey` | 0 · 0 | 여정 전건 통과 · flaky 0 · spec 수가 등록부와 같다 |
| `./gradlew --no-daemon check` — 마지막 산출물 커밋에서 | 0 | `BUILD SUCCESSFUL` — 문서 셋과 계약을 든 트리다 |
| `python3 tools/duplication-ratchet.py`(`check` 뒤) | 0 | web 축 반복 0 · 허용 0 |

- Gradle 둘은 `~/.local/bin/bv-build.sh` 로 감쌌고 그 앞에 호스트 점검을 별도 호출로 했다. 수는 여기 박지 않는다 — 같은
  명령이 다시 낸다.
- **중복 래칫을 `check` 앞에서 돌리면 종료 2 다** — 새 worktree 에는 관찰 CPD 리포트가 아직 없다(선행 조건이고 지적이
  아니다). 순서는 `check` 뒤다.
- **변이 — 바꿔치우기**(커밋 뒤 · `git diff --numstat` 으로 적용 확인 · 한 경로 `git restore` 로 되돌림):

  | 변이 | numstat | 결과 |
  |---|---|---|
  | 그 안내 줄 제거 | 0/1 | **종료 1** — 그 두 행만 붉다 |
  | 「요구할 수 있습니다」 → 「요구합니다」 | 1/1 | **종료 1** — 그 두 행만 붉다 |
  | 통제군(되돌린 뒤) | 빈 출력 | 종료 0 |

- **알려진 제한**: 안내 목록의 줄 수와 차례를 잠그는 층은 없다(첫 변이에서 새 두 행만 붉었다) · 조립한 주소의 갈래는
  행에 없다 — 그 줄이 갈래 판정 밖이라는 것은 「받은 주소」와 「쓸 수 없음」 두 갈래로 선다 · evidence 커밋 뒤의 HEAD 는
  CI 가 잰다(마지막 HEAD 의 결과 정본은 verifier 와 PR 조치 코멘트다).
