# M17 / 17e-csrf-ready — commands

**실측 HEAD**: `9c4df1d8a55bb5ecd2062dacd0557827790f1dfb`(마지막 산출물 커밋) — 아래 acceptance
전건을 그 트리에서 쟀다.

그 뒤 **main 을 병합했다**(`db8ce27ec63812386703b535a94a4a3347885a0d` — 브랜치 보호가 최신 main
반영을 요구한다). 전건을 다시 돌리지 않고 **트리 동일성으로 갈음한다**: 그 병합이 바꾼 것은 문서
다섯뿐이고, `git diff --stat <실측 HEAD>..<병합 커밋> -- web app gradle build.gradle.kts
settings.gradle.kts build-logic config tools` 가 **빈 출력**이다 — `web` job 과 그 입력이 바이트
하나 달라지지 않았으므로 위 표의 열셋은 그 트리에서 돈 것과 같다. 입력이 실제로 바뀐 축은
evidence 를 읽는 마지막 줄 하나뿐이라 그것만 병합 커밋에서 다시 돌렸다(exit **0**).
rollback 은 복원 원천이 그 병합된 main 으로 바뀌므로 rollback.md 가 **병합 커밋에서 다시 쟀다**.

## 구판 RED (고치기 전 제품에서 **항상** 붉다)

제품 파일이 아직 고치기 전 판이던 트리에서 test·spec 만 먼저 올려 쟀다.

| 축 | 결과 |
| --- | --- |
| D-2·D-3·D-4 vitest (세 파일) | `Tests 9 failed \| 58 passed (67)` — 서명은 `expected [ 'revoke-all', …(4) ] to strictly equal []`: 세션 조회가 끝나기 전인데 그 절의 조작 다섯이 열려 있다 |
| D-5 여정 `withdrawal` | exit **1** — `expect(locator).toBeDisabled() failed` · `Locator: getByTestId('withdrawal-start')` · `Received: enabled`. 세션 조회 응답을 붙잡아 둔 동안 탈퇴 시작이 눌린다 |
| D-6 vitest (두 파일) | `Tests 4 failed \| 43 passed (47)` 가운데 둘 — 훅은 `expected 'unavailable\|null' to be 'unavailable\|false'`(401 을 읽기 실패로 읽는다), 설정 화면은 로그인 얼굴을 찾지 못해 시간 초과한다 |
| D-7 vitest (같은 실행의 나머지 둘) | `늦게 닿은 응답이 새 로그인의 값을 지웠다: expected false to be true` — 관찰자가 떠난 판·남은 판 모두 |
| D-6 의 **수단** vitest | `expected 'unavailable\|false' to be 'pending\|null'` — 401 을 성공 `null` 로 바꾸면 그 답이 캐시에 data 로 남아, 로그인한 뒤 마운트한 화면이 묵은 「세션 없음」을 먼저 말한다 |

RED 는 **붙잡고 놓는 순서**로만 만들었다 — spec 에 타이머·고정 지연·재시도를 더하지 않았고
`retries` 도 그대로다(0).

## acceptance (scope.md 의 `acceptance_commands` 전부, 그 순서로)

cwd 는 `web/`, Gradle 셋만 저장소 루트이고 빌드 래퍼를 거쳤다
(`~/.local/bin/bv-build.sh ./gradlew --no-daemon …`). 판정은 **종료 코드**다.

| 명령 | exit | 핵심 결과 한 줄 |
| --- | --- | --- |
| `npm run lint` | 0 | — |
| `npm run typecheck` | 0 | 앱·e2e 두 프로젝트 모두 |
| `npm run gate:src-tree` | 0 | 컴파일 경계 전제 성립 |
| `npm run api:types:check` | 0 | 생성 타입이 OpenAPI 문서와 바이트까지 같다 |
| `npm run test` | 0 | `Test Files 81 passed (81)` · `Tests 2255 passed (2255)` |
| `npm run gate:tests` | 0 | 등록부 기준 수집에 있고 skipped/todo 0 · failed 0 |
| `npm run build` | 0 | — |
| `npm run gate:boundary-canary` | 0 | 번들 그래프 경계가 활성 |
| `npm run test:e2e` | 0 | `39 passed` · 건너뜀 0 · spec 4/4(등록부와 같다) |
| `./gradlew --no-daemon :app:bootJar` | 0 | `BUILD SUCCESSFUL` |
| `npm run test:e2e:journey` | 0 | `35 passed` · flaky 0 · 건너뜀 0 · spec 12/12(등록부와 같다) |
| `./gradlew --no-daemon cpdCheckObserved --rerun` | 0 | `cpdCheckObserved` task 줄 **10** — 아래 래칫의 입력을 이 실행이 다시 썼다 |
| `python3 tools/duplication-ratchet.py` | 0 | 그 스크립트가 내는 **web 축 줄이 `0 / 허용 0`** — 이 slice 의 입력이 닿는 축이다(그 줄의 문면은 옮기지 않는다: 누출 스캔 어휘와 겹쳐 그 게이트가 붉어진다) |
| `./gradlew --no-daemon leakPatternGate` | 0 | 선언 입력이 그대로면 `UP-TO-DATE` 로 지나므로 **`--rerun` 을 붙여 한 번 더** 돌려 task 가 실제로 실행된 것을 보고 판정했다 |

## 결정이 선 자리

- **D-2** — 세션 조회 함수가 응답을 **캐시에 넣기 전에** 기억한다. 그래서 「쓸 수 있다」를
  `session.data` 에서 그대로 유도해도 등식이 선다. test 는 `ready` 인 **모든 렌더**를 적어 두고
  그 전수에서 쥔 값이 있음을 세고, `pending` 렌더가 실제로 있었음을 **음성 대조**로 함께 센다
  (모집단이 비면 그 전수는 공허하다). 등식의 범위는 scope.md 「계약 갱신」이 든다.
- **D-3** — 잠그는 자리는 절 전체를 덮는 `fieldset` 하나다. 단언도 조작을 이름으로 세지 않고
  **그 절 안의 조작 전수**가 `:disabled` 인지 본다. 모집단은 네이티브 폼 컨트롤에
  `[role="button"]` 까지이고 `<a>` 는 뺀다 — 이 절의 링크는 실패 얼굴의 로그인 길 하나이고 그것은
  잠긴 동안에도 열려 있어야 하는 탈출구다(쓰기가 아니라 이동이다).
- **D-4** — 조회가 **읽기 실패**로 끝나면 `pending` 이 아니라 전용 얼굴이 서고, 절은 잠긴 채다.
- **D-5** — 여정이 세션 조회를 붙잡아 경합을 매번 만들고, 놓은 뒤 그 route 를 걷는다(뒤쪽
  걸음이 같은 화면을 다시 읽는다).
- **D-6** — 브라우저가 받는 「세션 없음」의 답은 401 이다(그 경로는 서버의 무인증 허용 목록 밖이라
  인증 필터가 끊고, 컨트롤러의 404 는 운영자 자격 헤더로 인증을 지난 경우뿐이다). 그 401 을
  **오류로 둔 채 훅이 유도한다** — data 가 없고 오류가 401 이면 「세션 없음」, 그 밖의 오류면
  「읽지 못했다」다. 성공 `null` 로 **바꾸지 않는** 이유는 그러면 그 답이 캐시에 data 로 남아,
  캐시를 비우지 않는 로그인 자리를 지난 사람의 다음 화면이 묵은 답을 먼저 말하기 때문이다(위
  RED 표의 마지막 줄이 그 실측이다). data 없는 오류는 다시 걸리는 순간 `pending` 으로 돌아간다.
  그래서 401 에서는 조회 함수가 기억에 닿기 전에 던져 **메모리를 건드리지 않는다**(앞 판 effect 도
  data 없는 오류에서 같았다). 화면 쪽 단언은 **전략 읽기를 성공시킨 채로** 재서, 둘째 가드가 대신
  서 주는 길을 막았다.
- **D-7** — 조회가 속한 **캐시 항목의 동일성**으로 **버려진** 조회를 가린다. 뒤처리가 캐시를 비운
  뒤에 닿은 응답은 기억하지 않으므로 그 사이의 새 로그인이 쥔 값을 지우지 못한다. 「있는가」가
  아니라 동일성인 이유는, 비운 뒤 **새 화면이 마운트해** 같은 키에 새 항목을 세우는 판을
  「있다」가 그냥 지나가기 때문이다. **그 판을 test 가 세운다**: 새 마운트로 새 항목과 새 조회를
  세워 `ready` 까지 간 뒤 옛 응답을 놓고, 조회가 두 번 나갔음을 비공허로 함께 센다. 술어를
  「캐시에 있는가」로 약화하는 변이에서 **그 갈래만 붉다**(「새 화면이 새 조회를 세운 뒤에 닿은
  옛 응답도 기억하지 않는다」 · 변이 numstat 1/1 · 나머지 여덟은 초록). 응답을 기다리는 자리는
  고정 지연이 아니라 **그 promise 를 따라가는** 꼴이다. 취소 신호를 쓰지 않은 이유는 아래
  「잰 것」에 있고, 같은 항목 위의 취소는 scope.md 「후속 등재」가 든다.
- **D-8** — 훅 test 를 게이트 등록부에 올렸다. 기억을 effect 로 되돌리는 변이를 붉히는 자리가 그
  파일 하나뿐이다(화면 쪽 단언은 `waitFor` 뒤라 그 변이에 초록이다).

## 잰 것 — D-7 의 수단이 화면 이동에 무엇을 바꾸는가

조회 중에 화면을 떠나고 다른 화면이 같은 질의를 거는 상황을 두 꼴로 재서 골랐다(버릴 test).

| 수단 | 그 상황의 요청 수 | 새 화면의 렌더 얼굴 |
| --- | --- | --- |
| 캐시 항목 동일성(채택) | **1** — 진행 중이던 조회를 새 화면이 그대로 받는다 | 빈 렌더 하나 뒤 값 |
| `signal.aborted` 확인 | **2** — 관찰자가 0 이 되는 순간 조회가 취소돼 새 화면이 다시 건다 | 같다 |

`signal` 을 읽으면 React Query 가 그 조회를 **취소 가능**으로 바꾼다. 화면을 옮길 때마다 세션
조회가 한 번 더 나가고 취소된 조회의 결과는 캐시에 들지 않는다. 닫는 것이 같다면 그 대가를
치를 이유가 없어 동일성 쪽을 골랐다.

## 개인정보

화면·test·spec 어디에도 자격 값을 적지 않았다. 여정이 쓰는 비밀 문구는 앞 라운드부터 있던
spec 상수이고 하네스의 버릴 DB 안에서만 선다. 비밀값 스캔은 참조형으로 돌렸다 —
`grep -rniE -f config/quality/leak-patterns.txt` 의 Gradle 쪽 축(`leakPatternGate`)이 위 표의
마지막 줄이다.

## 알려진 제한

- **jsdom 에서는 꺼진 `fieldset` 이 클릭을 막지 않는다**(실측). 그래서 vitest 는 「실제로
  잠겼는가」(`:disabled`)를 재고, 여정은 실제 브라우저에서 **그 꺼짐 상태**를 잰다. 「눌러도
  핸들러가 돌지 않는다」를 직접 재는 자리는 어느 레인에도 없고, 그 축은 HTML 규정이 받친다.
- **로그아웃 뒤처리는 기억한 값을 먼저 버리고 캐시를 나중에 비운다.** 그 찰나에는 이 신호가
  아직 `ready` 일 수 있다 — 이 slice 가 닫은 것은 **새로고침 직후의 틈**이고 그 자리가 아니다
  (scope.md 「계약 갱신」이 그 범위를 든다). 그 찰나에 나간 쓰기는 서버가 401 로 거부한다.
- **`fieldset` 은 네이티브 폼 컨트롤만 덮는다.** 링크 꼴·`contenteditable` 조작이 이 절에 들어오면
  잠기지 않는다. test 모집단이 `[role="button"]` 까지라 **단언은 붉어지지만**, 잠그는 수단 자체를
  바꿔야 닫히는 자리다(지금 트리에 그런 조작은 0 이다).

비활성화는 rollback.md 의 경로 한정 복원 하나다 — 서버·마이그레이션·설정 어디에도 되돌릴 것이 없다.
