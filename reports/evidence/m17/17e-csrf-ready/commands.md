# M17 / 17e-csrf-ready — commands

**판정 대상 SHA**: `8f5008bd1f3afe9e263a1ab1927ceb3fcd1a9f87` — 아래 acceptance 전건을 그 트리에서
쟀다(evidence 커밋은 그 뒤다).

## 구판 RED (고치기 전 제품에서 **항상** 붉다)

제품 파일이 아직 base 판이던 트리에서 test·spec 만 먼저 올려 쟀다.

| 레인 | 결과 |
| --- | --- |
| vitest (세 파일) | `Tests 9 failed \| 58 passed (67)` — 서명은 `expected [ 'revoke-all', …(4) ] to strictly equal []`: 세션 조회가 끝나기 전인데 그 절의 조작 다섯이 열려 있다 |
| 여정 `withdrawal` | exit **1** — `expect(locator).toBeDisabled() failed` · `Locator: getByTestId('withdrawal-start')` · `Received: enabled`. 세션 조회 응답을 붙잡아 둔 동안 탈퇴 시작이 눌린다 |

RED 는 **붙잡고 놓는 순서**로만 만들었다 — spec 에 타이머·고정 지연·재시도를 더하지 않았고
`retries` 도 그대로다(0).

## acceptance (scope.md 의 `acceptance_commands` 전부, 그 순서로)

cwd 는 `web/`, 둘(`:app:bootJar`·`leakPatternGate`)만 저장소 루트이고 빌드 래퍼를 거쳤다
(`~/.local/bin/bv-build.sh ./gradlew --no-daemon …`). 판정은 **종료 코드**다.

| 명령 | exit | 핵심 결과 한 줄 |
| --- | --- | --- |
| `npm run lint` | 0 | — |
| `npm run typecheck` | 0 | 앱·e2e 두 프로젝트 모두 |
| `npm run gate:src-tree` | 0 | 컴파일 경계 전제 성립 |
| `npm run api:types:check` | 0 | 생성 타입이 OpenAPI 문서와 바이트까지 같다 |
| `npm run test` | 0 | `Test Files 81 passed (81)` · `Tests 2249 passed (2249)` |
| `npm run gate:tests` | 0 | 등록부 기준 수집에 있고 skipped/todo 0 · failed 0 |
| `npm run build` | 0 | — |
| `npm run gate:boundary-canary` | 0 | 번들 그래프 경계가 활성 |
| `npm run test:e2e` | 0 | `39 passed` · 건너뜀 0 · spec 4/4(등록부와 같다) |
| `./gradlew --no-daemon :app:bootJar` | 0 | `BUILD SUCCESSFUL` |
| `npm run test:e2e:journey` | 0 | `35 passed` · flaky 0 · 건너뜀 0 · spec 12/12(등록부와 같다) |
| `./gradlew --no-daemon leakPatternGate` | 0 | `BUILD SUCCESSFUL` |

## 결정이 선 자리

- **D-2** — 세션 조회 함수가 응답을 **캐시에 넣기 전에** 기억한다. 그래서 「쓸 수 있다」를
  `session.data` 에서 그대로 유도해도 등식이 선다. test 는 `ready` 인 **모든 렌더**를 적어 두고
  그 전수에서 쥔 값이 있음을 세고, `pending` 렌더가 실제로 있었음을 **음성 대조**로 함께 센다
  (모집단이 비면 그 전수는 공허하다).
- **D-3** — 잠그는 자리는 절 전체를 덮는 `fieldset` 하나다. 단언도 조작을 이름으로 세지 않고
  **그 절 안의 `button`·`input` 전수**가 `:disabled` 인지 본다 — 조작이 더해져도 같은 단언이
  덮는다. 확인 단계로 들어간 뒤의 조작까지 모집단에 넣어 한 번 더 센다.
- **D-4** — 조회가 실패로 끝나면 `pending` 이 아니라 전용 얼굴이 서고, 절은 잠긴 채다.
- **D-5** — 여정이 세션 조회를 붙잡아 경합을 매번 만들고, 놓은 뒤 그 route 를 걷는다(뒤쪽
  걸음이 같은 화면을 다시 읽는다).

## 개인정보

화면·test·spec 어디에도 자격 값을 적지 않았다. 여정이 쓰는 비밀 문구는 앞 라운드부터 있던
spec 상수이고 하네스의 버릴 DB 안에서만 선다. 비밀값 스캔은 참조형으로 돌렸다 —
`grep -rniE -f config/quality/leak-patterns.txt` 의 Gradle 쪽 축(`leakPatternGate`)이 위 표의
마지막 줄이다.

## 알려진 제한

- **jsdom 에서는 꺼진 `fieldset` 이 클릭을 막지 않는다**(실측). 그래서 vitest 는 「실제로
  잠겼는가」(`:disabled`)를 재고, **눌러도 나가지 않는다**는 거동은 실제 브라우저에서 여정이
  잰다. 두 레인이 같은 축의 다른 절반이다.
- **로그아웃 뒤처리는 기억한 값을 먼저 버리고 캐시를 나중에 비운다.** 그 찰나에는 이 신호가
  아직 `ready` 일 수 있다 — 이 slice 가 닫은 것은 **새로고침 직후의 틈**이고 그 자리가 아니다.
  그 찰나에 나간 쓰기는 서버가 401 로 거부한다(fail-closed 라 안전한 방향이다).
- **새 test 파일은 게이트 등록부에 넣지 않았다.** `scripts/check-gate-tests.mjs` 는 등록부에 적힌
  파일만 판정하므로 등재 없이도 `gate:tests` 가 요구하는 것을 모두 만족하고, 그 등록부는
  in_scope 밖이다. 등재가 필요하다는 판단이 서면 별도 걸음이다.

비활성화는 rollback.md 의 경로 한정 복원 하나다 — 서버·마이그레이션·설정 어디에도 되돌릴 것이 없다.
