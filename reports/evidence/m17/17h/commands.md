# M17 / 17H — 실행 명령과 종료 코드

계약: `scope.md` · 되돌림: `rollback.md` · 운영자 절차와 **표본의 정본**:
`docs/runbook/m17-17h-handoff-link-check.md`(§1 명령 · §3 표본 표)

## 2026-12-04T05:18Z — 꼴의 원천
- cmd: 참고 저장소의 실 수집 응답에서 `bidNtceDtlUrl`·`bidNtceUrl` 값 열거 — exit 0 (원문 payload
  파일이라 **값의 꼴만** 옮기고 payload 를 복제하지 않는다)
- 핵심 결과: 공고 셋 전부 `…/link/PNPE027_01/single/?bidPbancNo=<공고번호>&bidPbancOrd=000` 이고
  `bidNtceUrl` 도 같은 값 — 차수는 제로패딩 세 자리(계약의 `noticeRound` 와 같은 꼴).

## 2026-12-04T05:25Z~05:29Z — 링크 실측 (명령은 runbook §1)

표본은 runbook §3 의 **커밋 `e61576673` 판 아홉 건**이다(그 절은 기기 확인 때 차수 ≥ `001` 한 건이
늘 예정이라 시점을 묶는다). 판정 축은 **최종 경로 하나**다 — 포털이 일반 클라이언트에 「접근 가능
브라우저 안내」(995 B)를 내므로 본문으로는 상세 도달도 공고 존재도 판정되지 않는다(D-4). 전부 exit 0.

| 대상 | 결과 |
|---|---|
| 옛 꼴 `…/index.jsp?bidNtceNo=<표본>` × 9 | **9/9 리다이렉트 2(SSO) 뒤 최종 경로 `/`** — 포털이 홈으로 다시 쓴다. query 만 살아 남고 공고 자리로 가지 않는다 |
| 새 꼴 `…/single/?bidPbancNo=<표본>&bidPbancOrd=000` × 9 | **9/9 경로 보존**, 두 칸 모두 보존 |
| 음성 대조 ① 없는 경로 둘(`/this/path/does/not/exist/` · `/index.html`) | 둘 다 **리다이렉트 0 · 1021 B · 「요청하신 페이지를 찾을수 없습니다」** — 위 두 꼴의 「리다이렉트 2 + 995 B」가 공허한 신호가 아니다 |
| 음성 대조 ② 없는 화면 식별자 `…/link/PNPE999_99/single/?…` | 리다이렉트 2 · 경로 보존 — **식별자는 이 층에서 검증되지 않는다** |

**재지 못한 것**(「확인됨」으로 적지 않는다 — D-4): 상세가 그려지는가(응답 본문에 공고 내용 0) ·
그 공고가 있는가(음성 대조 표본이 실 공고와 **같은 답**) · 데스크톱·모바일 웹·공식 앱 전환(운영자
기기 · runbook §2 · `OPEN-17H-DEVICE-CHECK`).

## 2026-12-04T05:33Z — 배치 확인 (D-5)
- cmd: `KonepsHandoff` 의 `section` 한 벌 안에 든 자리 열거 — exit 0. 딥링크 · `handoff-amount` ·
  `handoff-amount-korean` · `koneps-copy`(+status·fallback) · `floor-margin` 이 **같은 `section`
  하나** 안 — 모을 것이 없어 배치 변경 0.

## 변이 — 바꿔치우기 · 적용은 `git diff --numstat` 으로 확인 · 변이 전 porcelain 빈 출력

실행은 딥링크를 마운트하는 vitest 세 파일 전부. 변이마다 `git restore` 로 되돌리고 porcelain 확인.

| 변이 | 자리 | numstat | 결과 |
|---|---|---|---|
| 옛 꼴 `index.jsp?bidNtceNo=` | 함수 | 1/2 | **RED** — 함수 등식 · href 등식 |
| **차수를 `'000'` 으로 고정** | 함수 | 2/1 | **RED 3** — 차수 둘 등식 · 인코딩 등식 · 화면 등식 |
| **호출부가 `noticeRound={'000'}`** | `WorksheetScreen.tsx` | 1/1 | **RED 1** — 화면 등식(차수 `002`) |
| **인코딩 누락**(템플릿으로 직접 붙임) | 함수 | 1/2 | **RED 1** — 특수문자 등식 |

가운데 둘과 넷째는 **앞 판에서 초록이었다**(vr F-1 의 M2a·M2b · cr high · vr F-2) — 모든 표본의
차수가 `000` 이어서 둘째 인자를 버린 구현이 전건 통과했다. 되돌린 뒤 세 파일 전건 통과.
**여정 층의 차수 축은 서지 않는다**(시드가 `000`) — 사유는 계약 out_of_scope 가 든다.

## 2026-12-04T06:32Z — OPEN 등재가 어휘 게이트를 붉히지 않는가
- cmd: `npx vitest run scripts/screen-copy-vocabulary.test.mjs src/screens/screenCopy.test.tsx` — exit 0
- 핵심 결과: 전건 통과. 그 게이트는 금지 ID 집합을 capability-map 에서 **유도**하므로 새 OPEN 둘이
  집합에 들어왔는데, 산출물의 ID 인용이 **주석**이라 DOM 에 닿는 문자열 축 밖이다.

## acceptance — CI `web` job 의 명령 그대로

모두 **전경**으로, `web/` 에서(W-12 만 저장소 뿌리). 중간에 산출물 커밋이 없다. **W-1~W-13 전부
exit 0.** 수는 여기 박지 않는다 — 감사자가 같은 명령을 다시 돌린다.

- W-2~W-5: eslint 경고 0 · tsc 두 프로그램 무오류 · 경계 전제 성립 · 생성 타입 바이트 등식.
  W-6~W-9: vitest 전건 통과 · 등록부 test 전건 통과(skipped/todo 0) · 두 그래프에서 경계 활성.
  W-11·W-13: 스모크·여정 전건 통과 · flaky 0 · 건너뜀 0 · spec 수가 등록부와 같다.
- W-12 는 `~/.local/bin/bv-build.sh ./gradlew --no-daemon :app:bootJar` 다. 호스트 점검을 빌드마다
  **별도 호출로 먼저** 했고(다른 Gradle 빌드 · available · swap free · RSS 상위), 문턱 아래면 래퍼가
  자리를 놓고 기다리게 뒀다(우회 0). 실행 뒤 이 레인 `GradleDaemon` 잔존 0.

## 크기 게이트

수를 문서에 적지 않는다 — 앞 판에서 손으로 적은 수 둘이 어긋났다(vr L-1 · cr L-5). **기준**은
evidence 쪽 `wc -l` 합과 산출물 쪽 변경 줄 합(추가+삭제)이고, 세는 명령 둘이 그 기준이다:

```bash
wc -l reports/evidence/m17/17h/*.md | tail -1
git diff --numstat <base>..<판정 SHA> -- $(git diff --name-only <base>..<판정 SHA> | grep -v '^reports/evidence/')
```

표본 표를 runbook §3 으로 옮겨 evidence 에서 걷었다(쓰는 자리가 거기다). **판정은 출력으로** 한다.
