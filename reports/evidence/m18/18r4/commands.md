# 18R-4 — 명령과 결과

`base_sha` 와 범위는 `scope.md` 가 든다. 각 줄은 **돌린 명령 · 종료 코드 · 핵심 결과 한 줄**이고,
출력 전문은 싣지 않는다. 로컬에서 돈 job 은 `web` 하나다 — job `check` 의 두 step(중복 래칫 ·
누출 게이트)만 따로 재고, 그 job 의 나머지와 `container` · `mutation` · `ml-engine` 은 PR 의 CI 가
잰다(로컬에서 재지 않았다).

§1 ~ §6 의 npm · npx 명령은 `web/` 에서, Gradle 세 줄과 중복 래칫은 저장소 뿌리에서 돌았다(§7 의
반입은 그 절이 자리를 적는다). 빌드는 전부 래퍼로 돌렸고, 그 앞의 확인 셋(도는 빌드 · `free -m` · RSS 상위)은
따로따로 먼저 돌려 결과를 보고 시작했다. 여정과
캡처 앞에는 `pgrep -af 'node .*journey-up'` 으로 이 호스트의 하네스가 비었음을 확인했다.

## 1. 고치기 전 — 붉음을 본다

| 무엇 | 명령 | exit | 핵심 결과 |
| --- | --- | --- | --- |
| ⓐ 입찰함 카드 상태 전수 — 행동 줄의 채운 어조 수 | `npx vitest run src/screens/BidBoxCard.test.tsx` | 1 | `AssertionError: 행동 줄의 채운 어조 수` — `- "OPENED_PROVISIONAL_FIRST: 1"` / `+ "…: 2"`(1 failed · 25 passed) |
| ⓑ 세 화면의 차례 — 머리 · (신선도) · 배너 | `npx vitest run` (입찰함 · 결과 · 알림 · 홈 네 파일) | 1 | 3 failed · 364 passed — 셋 모두 `Unable to find an element by: [data-testid="onboarding-banner"]`. 홈은 통과했다(배너가 이미 섰다) |
| ⓒ 배너 집합의 여정 등식 | `npx playwright test --config=playwright.journey.config.ts e2e/journey/onboarding-banner.spec.ts` | 0 | **붉지 않았다** — 아래 ⓒ′ |
| ⓓ 폭의 집합 등식 | `npx playwright test --config=playwright.journey.config.ts e2e/journey/touch-target.spec.ts e2e/journey/layout-rails.spec.ts` | 1 | 2 failed — `레일 전수가 실제로 돈 폭` · `전수가 실제로 돈 폭`, 둘 다 받은 배열에 `"360x800"` 이 없다 |

**ⓒ′ — 여정 등식의 붉음은 고치기 전에 보지 못했다.** 이 spec 을 쓴 시점에 배너 구현이 이미
커밋되어 있어(차례 단언 ⓑ 를 닫은 커밋) 첫 실행이 초록이었다. 같은 사실의 붉음은 두 자리에서
실측했다 — **단위 층**의 ⓑ(세 화면에 배너가 없으면 붉다)와 **여정 층**의 변이 ①(주 탭 화면
하나에서 배너를 빼면 붉다). 차례가 어긋난 것은 사실이고, 그래서 여기에 적는다.

## 2. 양성 대조(변이) — 커밋한 뒤, 한 번에 하나

변이는 **바꿔치우기**다(더하기만 하는 변이는 초록이 되고 아무것도 말하지 않는다). 넣은 직후
`git diff --numstat` 으로 줄이 바뀐 것을 보고 돌렸으며, 끝나면 `git restore --worktree --` 로
되돌리고 `git status --porcelain` 으로 산출물에 남은 것이 없음을 확인했다.

| # | 변이 | numstat | 명령 | exit | 붉은 자리 |
| --- | --- | --- | --- | --- | --- |
| ① | 결과 화면에서 배너를 뺀다 | 0/1 | 여정 `onboarding-banner.spec.ts` | 1 | `1280x720 results: 화면 안의 배너` — 기대 1 · 받음 0 |
| ② | 설정 화면(주 탭 아님)에 배너를 넣는다 | 2/0 | 여정 `onboarding-banner.spec.ts` | 1 | `1280x720 settings: 배너가 설 자리가 아니다` — 기대 0 · 받음 1 |
| ③ | 폭 목록에서 360 을 뺀다 | 0/1 | 여정 `touch-target` · `layout-rails` | 1 | 두 spec 의 「실제로 돈 폭」 등식이 함께 붉다 |
| ④ | 「잠정 1위」의 둘째 행동을 `primary` 로 되돌린다 | 1/1 | `npx vitest run src/screens/BidBoxCard.test.tsx` | 1 | 채운 어조 수 `1` → `2` |
| ⑤ | 행동 줄의 표지를 지운다 | 1/1 | `npx vitest run src/screens/BidBoxCard.test.tsx` | 1 | 2 failed — 행동 줄의 유무가 전수 「없음」이 되고, 비공허 탐침이 그 표지를 찾지 못한다 |
| ⑥ | 배너를 **좁은 폭에서 숨긴다**(`hidden md:flex`) | 1/1 | 여정 `onboarding-banner.spec.ts` | 1 | `360x800 home: 배너가 DOM 에는 있으나 보이지 않는다` — `Received: hidden` |
| ⑦ | 알림 · 결과에서만 숨긴다(상자로 감싼다) | 3/1 ×2 | 여정 `onboarding-banner.spec.ts` | 1 | `1280x720 results: … 보이지 않는다` |
| ⑧ | 360 을 **세기만 하고 재지 않는다** | 1/0 | 여정 `touch-target.spec.ts` | 1 | `어떤 폭에서 화면을 하나도 재지 않았다` |
| ⑨ | 한 폭에서 경계 컨트롤을 세지 않는다 | 1/1 | 여정 `touch-target.spec.ts` | 1 | `어떤 폭에서 … 거의 보지 못했다` — `+ "360x800: 0"` |

⑥ ~ ⑨ 는 수정 라운드가 **술어를 바꾼 자리**의 양성 대조다(그 자리가 앞 판에서 비어 있었다는 것이
판정 둘의 지적이었다 — 실측: ⑥ 은 앞 판의 여정 전건에서 58 passed 였다). ① ~ ③ 은 그 술어를
고친 spec 에 걸리므로 **이 head 에서 다시 쟀다**(위 표가 다시 잰 판이다). ④ · ⑤ 는 단위 층이라
그대로다.

**② 는 첫 판이 초록이었다.** 넣은 자리가 설정 화면의 **로그아웃 얼굴 가지**(여정에서 서지 않는
분기)여서, 줄은 바뀌었으나 그린 것이 없어 **거동이 0** 이었다. 실제 뿌리에 다시 넣어 붉은 것을
보았고 위 표가 그 판이다. 변이가 거동을 바꾸는지는 numstat 이 말해 주지 않는다.

## 3. acceptance — CI `web` job 의 명령 그대로, 전건

| 명령 | exit | 핵심 결과 |
| --- | --- | --- |
| `npm ci` | 0 | |
| `npm run lint` | 0 | `eslint . --max-warnings 0` — 캐시를 쓰지 않는다 |
| `npm run typecheck` | 0 | 앱 · e2e 두 프로그램 |
| `npm run gate:src-tree` | 0 | 컴파일 경계 전제 성립 |
| `npm run api:types:check` | 0 | 생성 타입이 openapi 와 같다 |
| `npm run test` | 0 | 파일 **88** · test **2,953** |
| `npm run gate:tests` | 0 | 등록부와 실제 test 파일 집합이 같다 |
| `npm run build` | 0 | |
| `npm run gate:boundary-canary` | 0 | |
| `npm run test:e2e` | 0 | **41 passed** |
| `~/.local/bin/bv-build.sh ./gradlew --no-daemon :app:bootJar` | 0 | BUILD SUCCESSFUL |
| `npm run test:e2e:journey` | 0 | **58 passed**(전건 — 고른 spec 이 아니다) · 배너 spec 7.4초(폭 하나를 더 도는 값 ≈ +2.7초) |
| `~/.local/bin/bv-build.sh ./gradlew --no-daemon cpdCheckObserved --rerun` | 0 | BUILD SUCCESSFUL |
| `python3 tools/duplication-ratchet.py` | 0 | 세 축이 한도 안이다(web 축 한도 0 그대로) |

## 4. 캡처 (D-6)

| 명령 | exit | 핵심 결과 |
| --- | --- | --- |
| `npm run capture:usecase` | 0 | **16 장 · 합 2,077,258 바이트** · 하네스가 띄운 볼륨을 거뒀다(남은 것 0) |

배너가 선 세 화면의 모바일 높이가 **+114 · +115 · +115px** 늘었다(착수 실측의 배너 높이 119px 과
화면 간격). 데스크톱은 결과 +96 · 알림 +17 이고, 뷰포트 높이로 잘리는 두 장은 그대로다. 홈이
함께 자란 까닭과 둘째 행동이 이 열여섯 장에 찍히지 않는 까닭은 그 커밋의 메시지가 든다.

## 5. clean-tree 판정과 양성 대조

마지막 산출물 커밋에서 쟀다. 절삭은 **비파괴**다(`head -n <원래 줄 수>`) — `git checkout --` 을
쓰지 않는다(미커밋 산출물을 함께 지운다).

| 걸음 | 명령 | 결과 |
| --- | --- | --- |
| ① 판정 | `git status --porcelain -- <in_scope 개별 인자>` | **빈 출력** |
| ② 양성 대조 | in_scope 파일 하나 끝에 한 줄을 심는다 | ` M web/e2e/journey/screens.ts` — 잡힌다 |
| ③ 되돌림 | `head -n 205` 로 절삭 | 다시 **빈 출력**(전수도 빈다) |

## 6. evidence 커밋 뒤

| 명령 | exit | 핵심 결과 |
| --- | --- | --- |
| `~/.local/bin/bv-build.sh ./gradlew --no-daemon leakPatternGate` | 0 | 이 디렉터리의 문서가 그 게이트를 지난다 |

스캔 어휘는 이 문서에 축어로 적지 않는다 — 정본은 `config/quality/leak-patterns.txt` 이고
확인은 위 명령이 한다.

## 7. 운영 반입 — 2026-12-31 10:11 ~ 10:19 KST

운영자의 답은 「지금 반입」이다(2026-12-31 — `milestone-18.md` 의 그 절 「운영자의 답 · 반입」). 대상은 main
`5a1bc86c7a7f47635d2a322260a0246b6084bd06`(#328 의 머지 커밋)이고 release 는 `rel-5a1bc86c7a7f` 다. 앞
release(`rel-c06c2b0d6c78`)와의 사이에 출하물을 바꾼 것은 #328 의 web 소스뿐이다 — 마이그레이션 · 운영
스크립트 · compose 의 diff 는 0 줄이다. 명령은 운영 자리의 체크아웃에서 돌았다.

- 반입 전: 그 main 의 CI 와 취약점 스캔 run 이 초록 · 호스트 점검(도는 빌드 · 메모리 · RSS 상위 · Windows 볼륨
  여유) · 가드 셋(원격 main 이 대상 · 도는 unit 0 · 다음 타이머까지 30 분 이상) · release 와 deploy 의 미리보기
  실행 둘 다 exit 0
- cmd: `tools/prod-release.sh --tag rel-5a1bc86c7a7f … --apply` (빌드 래퍼로)
  - exit: 0
  - 핵심 결과: 위생 게이트 넷 · 취약점 게이트 넷이 모두 OK · manifest 의 `vuln=pass` · `git_sha` 가 대상과 같다
- cmd: `tools/prod-deploy.sh … --release rel-5a1bc86c7a7f --apply`
  - exit: 0
  - 핵심 결과: `prod-deploy: OK` · 반입 직전 백업을 떴다 · 그 명령 안의 상태 확인이 **보고 한 줄**을 냈다 — 기록 축
    컨테이너(ml-serving)가 그때 아직 시작 중이었다(그 동안 shadow 기록이 쉰다 — runbook §17)
- cmd: `tools/prod-health.sh …` (반입 뒤 한 번 더)
  - exit: 0
  - 핵심 결과: `prod-health: OK` — 루프백 proxy 를 본다 · 보고 0 줄 · 컨테이너 넷이 새 태그로 healthy
- (위 두 줄의 핵심 결과는 2027-01-02 에 고쳐 적었다 — 앞 문면은 「컨테이너 넷이 healthy」를 deploy 줄에 적어 그 명령의
  보고를 가렸다. 그날의 로그를 다시 읽고 옮겼다 · 18R-5 의 기록 PR 에서 같은 꼴을 지적받았다)
- 반입 뒤: 운영 자리 체크아웃의 HEAD 가 manifest 의 `git_sha` 와 같다 · 실패한 unit 0 · 앞 release 는 `previous` 로
  남았다(되돌림은 그 release 로 다시 반입하는 것이다)
- 새 화면이 실렸는가: web 컨테이너의 진입 문서가 가리키는 번들에 이 slice 의 표지 둘(행동 줄 · 알림 머리)이
  하나씩 있고, 앞 release 의 이미지에서 같은 셈은 둘 다 0 이다

**이 절은 반입까지다.** 기기에서의 모습은 여기서 재지 않았다 — 그 증인은 운영자의 뒤 확인이고 그 기록은
`device-check.md` 에 선다(아직 없다).
