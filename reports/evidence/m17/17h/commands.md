# M17 / 17H — 실행 명령과 종료 코드

계약: `scope.md` · 되돌림: `rollback.md` · 운영자 절차: `docs/runbook/m17-17h-handoff-link-check.md`

## 표본과 그 출처 (D-7)

**fixture corpus 에는 실 공고번호가 없다** — `fixtures/manifest.yaml` 머리 ①이 「여기 든 입력은
전부 synthetic 이다 … 모든 식별자를 `SYN-` 접두로 둔다」로 선언한다. **운영 DB 접근 0 · 조달청
OpenAPI 호출 0.** 참고 저장소는 `bid-vector` symlink(read-only).

| 공고번호 | 출처 |
|---|---|
| `R26BK01627948` · `R26BK01628093` | 이 저장소 `docs/discovery/ml-value-and-data-locality.md` §3.3 「실투찰 3건」 |
| `R26BK01662455` · `R26BK01663926` · `R26BK01664082` | 참고 저장소 `reports/g2-evidence/pipeline-e2e-final-20260804/handoff-b5b116b.json` — 그 저장소 리뷰 문서가 「notice numbers」를 공유 가능 allowlist 로 적은 자리 |
| `R26BK01496081` · `R26BK01616947` · `R26BK01649509` | 참고 저장소 `reports/latest-award-holdout-agency.json` |
| `R26BK09999999` | **음성 대조** — 어느 출처에도 없는, 꼴만 맞는 번호 |

## 2026-12-04T05:18Z — 꼴의 원천
- cmd: 참고 저장소의 실 수집 응답에서 `bidNtceDtlUrl`·`bidNtceUrl` 값 열거(원문 payload 파일이라
  **값의 꼴만** 옮기고 payload 를 복제하지 않는다)
- exit: 0
- 핵심 결과: 공고 셋 전부 `…/link/PNPE027_01/single/?bidPbancNo=<공고번호>&bidPbancOrd=000` 이고
  `bidNtceUrl` 도 같은 값 — 차수는 제로패딩 세 자리(계약의 `noticeRound` 와 같은 꼴).

## 2026-12-04T05:25Z~05:29Z — 링크 실측 (명령은 runbook §1)

판정 축은 **최종 경로 하나**다. 포털은 일반 클라이언트에 「접근 가능 브라우저 안내」(995 B)를 내므로
본문으로는 상세 도달도 공고 존재도 판정되지 않는다(D-4).

- cmd: 옛 꼴 `…/index.jsp?bidNtceNo=<표본>` × 9 — exit 0 (9/9)
- 핵심 결과: **9/9 가 리다이렉트 2(SSO) 뒤 최종 경로 `/`** — 포털이 홈으로 다시 쓴다. query 만
  살아 남고 공고 자리로 가지 않는다.
- cmd: 새 꼴 `…/link/PNPE027_01/single/?bidPbancNo=<표본>&bidPbancOrd=000` × 9 — exit 0 (9/9)
- 핵심 결과: **9/9 가 리다이렉트 2 뒤 경로 보존**, 두 칸 모두 보존.
- cmd: 음성 대조 ① 없는 경로 둘(`/this/path/does/not/exist/` · `/index.html`) — exit 0 (2/2)
- 핵심 결과: 둘 다 **리다이렉트 0 · 1021 B · 「요청하신 페이지를 찾을수 없습니다」** — 위 두 꼴의
  「리다이렉트 2 + 995 B」가 공허한 신호가 아니다(포털이 아는 경로만 SSO 를 지난다).
- cmd: 음성 대조 ② 없는 화면 식별자 `…/link/PNPE999_99/single/?…` — exit 0
- 핵심 결과: 리다이렉트 2 · 경로 보존 — **식별자는 이 층에서 검증되지 않는다.**

**재지 못한 것**(「확인됨」으로 적지 않는다 — D-4): 상세가 그려지는가(응답 본문에 공고 내용 0) ·
그 공고가 있는가(음성 대조 표본이 실 공고와 **같은 답**) · 데스크톱·모바일 웹·공식 앱 전환(운영자
기기 · runbook §2). 완료 조건 10 의 「실 공고에서 확인됐다」는 그 걸음이 돌기 전까지 **비어 있다.**

## 2026-12-04T05:31Z~05:41Z — RED → GREEN · 배치 확인 · 변이
- cmd: `npx vitest run src/screens/WorksheetScreen.test.tsx -t '딥링크'` — 구현 전 **1** · 뒤 0
- 핵심 결과: 2 failed(함수 등식 · href 등식 둘 다, `index.jsp?bidNtceNo=…` 수신) → 2 passed.
- cmd: `KonepsHandoff` 의 `section` 한 벌 안에 든 자리 열거 — exit 0
- 핵심 결과: 딥링크 · `handoff-amount` · `handoff-amount-korean` · `koneps-copy` · `floor-margin` 이
  **같은 `section` 하나** 안 — 모을 것이 없어 배치 변경 0(D-5).
- cmd: **변이** — `konepsNoticeDetailUrl` 의 반환을 옛 꼴로 **바꿔치운** 뒤 `:app:bootJar` →
  `test:e2e:journey`. 앞 단언은 「공고번호가 href 어딘가 있다」는 정규식이라 경로가 틀린 주소를
  초록으로 지나갔다 — 등식으로 옮긴 층이 실제로 붉는지 잰다.
- exit: bootJar 0 · journey **1**
- 핵심 결과: **1 failed · 32 passed**, 깨진 곳이 `koneps-deeplink` href 등식 하나. 되돌림
  (`git restore --source=HEAD --worktree -- <그 파일>`) 뒤 porcelain 빈 출력 · 표적 2 passed.

## acceptance — CI `web` job 의 명령 그대로

모두 **전경**으로, `web/` 에서(W-12 만 저장소 뿌리). 중간에 산출물 커밋이 없다.

- `npm ci` (W-1 — 이 worktree 에 `node_modules` 가 없었다) — exit 0
- `lint`(W-2) · `typecheck`(W-3) · `gate:src-tree`(W-4) · `api:types:check`(W-5) — exit 0 · 0 · 0 · 0
  핵심 결과: eslint 경고 0 · tsc 두 프로그램 무오류 · 경계 전제 성립 · 생성 타입 바이트 등식.
- `npm run test` (W-6) — exit 0 — 78 files · **2124 tests passed**.
- `gate:tests`(W-7) · `build`(W-8) · `gate:boundary-canary`(W-9) — exit 0 · 0 · 0
  핵심 결과: 등록부 test 전건 통과(skipped/todo 0) · 빌드 성공 · 두 그래프에서 경계 활성.
- `npx playwright install chromium`(W-10) · `npm run test:e2e`(W-11) — exit 0 · 0 — 스모크
  **39 passed** · flaky 0 · 건너뜀 0 · spec 4/4 등록부와 같다.
- `~/.local/bin/bv-build.sh ./gradlew --no-daemon :app:bootJar`(W-12 · 빌드 자리 래퍼) — exit 0
  핵심 결과: BUILD SUCCESSFUL · 호스트 사전 점검 통과(다른 Gradle 빌드 0 · available 19.1 GB ·
  swap free 8.2 GB) · 실행 뒤 `GradleDaemon` 잔존 0.
- `npm run test:e2e:journey`(W-13) — exit 0 — 여정 **33 passed** · flaky 0 · 건너뜀 0 · spec 10/10.

## 2026-12-04T05:47Z — 변이 뒤 재실측 (W-12·W-13)

변이가 건드린 층을 되돌린 트리에서 다시 돌린다(앞 라운드 결과를 옮기지 않는다).

- cmd: `bv-build.sh ./gradlew --no-daemon :app:bootJar` → `npm run test:e2e:journey`
- exit: 0 · 0
- 핵심 결과: 여정 33 passed · flaky 0 · 건너뜀 0 · spec 10/10 · `GradleDaemon` 잔존 0.

## 크기 게이트 — 넘었다(선언)

evidence 228줄 대 산출물 182줄(runbook 112 + web diff 70). **부푼 자리는 측정 기록 자신**이다 —
표본 출처 표 · 음성 대조 둘 · 「재지 못한 것」의 경계. 17H 는 완료 조건 10 에서 17F·17G 와 나란한
측정 slice 이고(「측정 slice 라 산출물이 수와 재현 명령이다」 — milestone-17.md 「리뷰 경로」),
그 절의 산출물이 곧 이 기록이다. 더 줄이면 **주장과 그 경계가 함께 사라진다.**
