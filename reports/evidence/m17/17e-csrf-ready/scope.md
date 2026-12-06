# M17 / 17E 후속 — 계정 보안 조작은 CSRF 값을 쥔 뒤에만 나간다

```yaml
milestone: M17
slice: 17e-csrf-ready
base_sha: 08e8b14d9ac20ccb3ea6acd126405c6ee8161dbe   # main, PR #243(17E) 머지 커밋
in_scope:
  - web/src/session/                      # useSessionCsrf 와 그 test
  - web/src/screens/SettingsScreen.tsx
  - web/src/screens/SettingsScreen.test.tsx
  - web/src/screens/AccountSecuritySection.tsx
  - web/src/screens/AccountSecuritySection.test.tsx
  - web/e2e/journey/withdrawal.spec.ts
  - reports/evidence/m17/17e-csrf-ready/
out_of_scope:
  - app/ · workflow/ · adapters/ (서버는 그대로다 — 값 없는 쓰기를 401 로 거부하는 것이 맞는 거동이다)
  - web/src/api/client.ts 의 쓰기 미들웨어(7E-1 결정: 미들웨어 안에서 네트워크를 타지 않는다)
  - web/playwright.journey.config.ts (`retries: 0` 을 올리지 않는다)
  - 다른 화면의 쓰기 자리(같은 꼴이 있으면 고치지 않고 보고한다)
acceptance_commands:   # job `web` 그대로(cwd: web/) — 입력이 바뀌는 job 은 이것 하나다
  - npm run lint
  - npm run typecheck
  - npm run gate:src-tree
  - npm run api:types:check
  - npm run test
  - npm run gate:tests
  - npm run build
  - npm run gate:boundary-canary
  - npm run test:e2e
  - ./gradlew --no-daemon :app:bootJar      # 여정의 입력(저장소 루트, 빌드 래퍼로)
  - npm run test:e2e:journey
  - ./gradlew --no-daemon leakPatternGate   # evidence 를 읽는 `check` 의 축(전건은 CI)
rollback: reports/evidence/m17/17e-csrf-ready/rollback.md
review_lane: verifier ∥ code-reviewer(sonnet)
```

## 무엇을 닫는가

CSRF 값은 메모리에만 있어 새로고침하면 사라지고, `useSessionCsrf` 가 `GET /api/session` 으로 다시
받아 **effect 에서** 기억한다. 계정 보안 절의 세 조작은 읽어 올 자료가 없어 **그 응답보다 먼저 눌릴 수
있다.** 그러면 쓰기가 헤더 없이 나가고 인증 필터가 401 로 답한다.

실측: 문서만 바꾼 PR #244 의 `web` job 에서 탈퇴 여정이 `POST /api/account/withdrawal` 에 204 대신
401 을 받았다(같은 트리의 main push run 은 통과). 재확인 실패는 403 이므로 401 은 필터의 답이다.

## 결정

- **D-1 — 꼴로 닫는다.** 재시도·대기·응답 기다리기를 spec 에 더하지 않는다. 제품이 값을 쥐기 전에는
  그 절의 조작이 눌리지 않고, spec 은 Playwright 의 조작 가능성 대기로 지나간다.
- **D-2 — 「쓸 수 있다」는 기억한 뒤에만 참이다.** 그 신호가 참인 렌더에서 `hasCsrf()` 가 거짓일 수
  없어야 한다(응답 도착과 effect 사이의 틈을 시간이 아니라 순서로 닫는다). test 가 그 등식을 잰다.
- **D-3 — 잠그는 자리는 하나다.** 버튼마다 조건을 달지 않는다 — 그 절에 조작이 더해져도 같은
  자리가 덮는다.
- **D-4 — 조용히 영영 잠기지 않는다.** 세션 조회가 실패로 끝난 경우의 얼굴을 정하고 test 로 잠근다.
- **D-5 — 여정이 그 경합을 매번 만든다.** 탈퇴 여정이 세션 조회 응답을 늦춰, 고치기 전 트리에서는
  **항상** 붉고 고친 트리에서는 초록임을 잰다(구판 RED 선행).

## 하네스 레인 변경

없음.
