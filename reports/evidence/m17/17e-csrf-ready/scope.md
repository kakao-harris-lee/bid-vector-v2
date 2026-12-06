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
  - web/config/gate-tests.txt             # 훅 test 등재 한 줄(D-8)
  - reports/evidence/m17/17e-csrf-ready/
out_of_scope:
  - app/ · workflow/ · adapters/ (서버는 그대로다 — 값 없는 쓰기를 401 로 거부하는 것이 맞는 거동이다)
  - web/src/api/client.ts 의 쓰기 미들웨어(7E-1 결정: 미들웨어 안에서 네트워크를 타지 않는다)
  - web/playwright.journey.config.ts (`retries: 0` 을 올리지 않는다)
  - 다른 화면의 쓰기 자리(같은 꼴이 있으면 고치지 않고 보고한다)
acceptance_commands:   # job `web` 그대로(cwd: web/). job `check` 는 CI 가 정본이다 — 이 slice 의 입력이
                       # 닿는 그 job 의 축 둘(중복 래칫 · evidence 누출)만 끝에서 미리 잰다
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
  - ./gradlew --no-daemon cpdCheckObserved --rerun   # 아래 래칫의 입력
  - python3 tools/duplication-ratchet.py    # `web/src` 를 읽는 `check` 의 축
  - ./gradlew --no-daemon leakPatternGate   # evidence 를 읽는 `check` 의 축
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
- **D-6 — 「읽지 못했다」는 읽기 실패에만 선다.** 쥔 data 없이 세션이 없다는 답(401)을 받으면 그
  얼굴이 아니라 로그인 얼굴로 간다 — 로그인이 필요한 사람에게 새로고침을 권하지 않는다.
- **D-7 — 버려진 조회의 늦은 응답은 기억하지 않는다.** 캐시에서 버려진 조회의 응답이 그 뒤의
  로그인이 쥔 값을 덮지 못한다. test 는 새 화면이 새 항목을 세운 뒤 옛 응답이 닿는 판까지 잰다 —
  술어를 「캐시에 있는가」로 약화하면 붉어야 한다.
- **D-8 — D-2 를 혼자 잠그는 test 는 등록부에 든다.** 기억을 effect 로 되돌리는 변이를 잡는 것이
  훅 test 하나뿐이다 — 그 파일이 수집에서 조용히 빠지면 등식이 함께 사라진다.
- **D-5 — 여정이 그 경합을 매번 만든다.** 탈퇴 여정이 세션 조회 응답을 늦춰, 고치기 전 트리에서는
  **항상** 붉고 고친 트리에서는 초록임을 잰다(구판 RED 선행).

## 계약 갱신 (구현 뒤)

- **D-2 의 수단이 바뀌었다.** 「기억한 effect 뒤에만 참」은 lint(`react-hooks/set-state-in-effect`)가
  거부한다. 대신 조회 함수가 응답을 **캐시에 넣기 전에** 기억한다 — 틈을 한 렌더 뒤에 메우지 않고
  없앤다. 등식의 문면은 그대로다.
- **D-2 의 범위는 「조회가 캐시에 닿는 길」이다.** 세션을 끝내는 뒤처리(`endSessionLocally`)는 기억한
  값을 먼저 버리고 캐시를 나중에 비우므로, 로그인 자리로 옮겨 가는 사이의 렌더에서는 신호가 아직
  `ready` 일 수 있다. 이 slice 가 만든 틈이 아니고(앞 판도 같았다) 닫지 않았다 — 그때 나간 쓰기는
  서버가 거부한다.

## 후속 등재

- **같은 항목 위에서 취소된 조회는 막지 않는다.** 그 질의를 재조회·무효화·취소하는 자리가 지금
  없어 닿지 않는다. 그런 호출을 더하는 slice 가 이 자리를 함께 닫아야 한다(취소 신호를 읽으면 화면을
  옮길 때마다 조회가 한 번 더 나가 이번에는 택하지 않았다).
- **묵은 data 를 쥔 채 재조회가 401 로 지면 신호는 `ready` 로 남는다**(앞 판과 같다). 그 화면의 자기
  읽기가 401 로 로그인 얼굴을 세우고, 그 사이의 쓰기는 서버가 거부한다.

- **셸의 로그아웃도 같은 꼴이다.** 머리글·「더 보기」의 로그아웃은 어떤 읽기에도 매이지 않고 그려지고
  `DELETE /api/session` 은 CSRF 면제 밖이다 — 새로고침 직후 누르면 헤더 없이 나가 401 이고 화면은
  실패 얼굴을 낸다(다시 누르면 된다). 이 slice 의 in_scope 밖이라 고치지 않았다.
- 그 밖의 쓰기 자리(담기 · 전이 · 투찰 사슬 · 전략·프로필 · 알림 읽음)는 자기 화면의 읽기가 닿은
  뒤에만 조작이 선다. 순서가 구조로 보장된 것은 아니다(세션 읽기와 나란히 출발한다).

## 하네스 레인 변경

없음.
