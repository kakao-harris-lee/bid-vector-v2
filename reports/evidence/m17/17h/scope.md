# M17 / 17H — 나라장터 넘김 링크의 실검증 (web)

```yaml
milestone: M17
slice: 17h-handoff-link-check
base_sha: a0b4e50054ea76418342364fd841e016f007d726   # main, PR #234 머지 커밋
head_sha: e61576673cf1feb541a48699e2b35751a4b74f84   # 마지막 산출물 커밋 = 실측 HEAD. 판정 SHA 는
                                                     # 그 뒤 evidence 커밋이다(둘은 구조적으로 다르다).
in_scope:
  - web/src/screens/WorksheetRecord.tsx       # 넘김 카드 — 링크를 조립하는 한 자리
  - web/src/screens/WorksheetScreen.tsx       # 그 카드의 호출부(차수를 넘긴다)
  - web/src/screens/WorksheetScreen.test.tsx  # 꼴을 등식으로 잠그는 test
  - web/src/screens/screenCopy.test.tsx       # 넘김 카드를 직접 마운트하는 어휘 게이트 둘(갱신 ①)
  - web/src/screens/screenVocabulary.test.tsx
  - web/e2e/journey/journey.spec.ts           # 여정의 느슨한 정규식 단언을 등식으로
  - docs/runbook/m17-17h-handoff-link-check.md
  - docs/discovery/capability-map.md          # OPEN 장부(갱신 ②)
  - reports/evidence/m17/17h/
out_of_scope:
  - openapi/** 와 서버(app · workflow · adapters · procurement) — 수집이 이미 받는
    `bidNtceDtlUrl` 을 계약·저장·응답으로 **내려 보내는** 길은 열지 않는다(D-2). 알려진 제한.
  - 새 안전 UX — 리뷰 §12.6 전부(넘김 차단 · 재평가 · 제출확인서). milestone-17.md 17H 가 명시한다.
  - 공식 앱 스킴으로의 링크 교체 · 기기 실측 자체(데스크톱·모바일 웹·앱 전환 — 운영자 몫이다,
    D-6) · 금액 복사·병기·하한 여유의 **배치 변경**(확인만 한다, D-5) · 여정 시드의 차수
    (`opening-axis.mjs`·`results.spec.ts` 가 `000` 에 묶여 파급이 축보다 크다 — vr 처방).
  - web/config/gate-tests.txt — 새 test 파일이 없다. 등재본이 이미 세 파일을 든다.
acceptance_commands:   # CI `web` job 의 명령 그대로
  - (web) npm ci && npm run lint && npm run typecheck && npm run gate:src-tree && npm run api:types:check
  - (web) npm run test && npm run gate:tests && npm run build && npm run gate:boundary-canary
  - (web) npx playwright install chromium && npm run test:e2e
  - ./gradlew --no-daemon :app:bootJar && (web) npm run test:e2e:journey
rollback: reports/evidence/m17/17h/rollback.md
```

## 무엇을 닫는가

`milestone-17.md` 17H. 리뷰 §7.5 의 「나라장터 링크를 실제 공고 상세로 검증한다 — 현재는
`KONEPS_NOTICE_URL` 의 `index.jsp` 에 공고번호 query 를 붙인다」와 §12.4 의 3 첫 줄.
닫는 것은 **링크 꼴의 교체**(응답으로 잴 수 있는 축까지 실측됨)와 **운영자 절차의 설치**(runbook)
둘이다. **완료 조건 10 의 셋째 절(「실 공고에서 확인됐다」)은 닫지 않는다**(cr M-1) — 운영자가
runbook §2 를 돌고 §2.4 의 줄을 남길 때 닫히고, 그때까지 비어 있다(`OPEN-17H-DEVICE-CHECK`).

## 결정

- **D-1 꼴의 출처는 조달청 API 가 공고마다 내는 `bidNtceDtlUrl` 이다** — 지어내거나 포털 화면을
  눈으로 베끼지 않는다. 이 저장소가 이미 아는 응답 칸이고(`milestone-6.md` 의 「본문은
  `bidNtceDtlUrl`·`ntceSpecDocUrl1` **뒤에** 있다」) 관측값 셋이 전부 같은 꼴이다.
- **D-2 조립은 web 이 한다 — 계약을 넓히지 않는다.** 원천 값은 수집 payload 안에 있으나 계약·저장·
  응답 어느 층도 나르지 않는다. 그 통로를 여는 것은 서버 slice 다(openapi/** 가 바뀐다 → 계약 게이트).
  대가: **포털이 꼴을 바꾸면 이 자리가 낡고 붉어지는 게이트가 없다** — `OPEN-17H-HANDOFF-URL-SOURCE`
  (갱신 ②로 장부에 등재했다).
- **D-3 차수를 싣는다.** 지금 링크에 없다. 계약이 `noticeRound` 를 「제로패딩 세 자리」로 두고
  포털의 `bidPbancOrd` 가 같은 꼴이라 변환 없이 간다(관측은 전부 초차 — 비-`000` 은 포털 쪽이
  미측정이다, runbook §4). 필수 prop 으로 둔다. **그 값이 wire 에 닿는지는 비-`000` 등식 둘이
  잠근다** — 표본이 전부 `000` 이면 둘째 인자를 버린 구현이 전건 초록이다(vr F-1).
- **D-4 재지 못한 것을 「확인됨」으로 적지 않는다.** 포털은 SPA 이고 일반 클라이언트에 「접근 가능
  브라우저 안내」를 낸다 — 응답 본문으로는 상세 도달도 공고 존재도 판정되지 않는다. 주장하는 축은
  **리다이렉트 사슬과 최종 경로** 하나이고 음성 대조 둘(없는 공고번호 · 없는 경로)을 함께 둔다.
- **D-5 그 밖의 거동 0.** 금액 복사·병기·하한 여유가 이미 넘김 카드 하나에 모여 있어 모을 것이
  없다. 요청·응답·상태 전이·라우팅 무변경.
- **D-6 기기 확인은 운영자의 절차이고 그 절차는 runbook 에 둔다**(evidence 가 아닌 이유: 포털이
  또 바뀌면 **다시 돌 절차**다 — 조달청 API 02 개편으로 옛 URL 중단 예정 ≈2027-02-01).
- **D-7 표본의 출처를 적는다 — fixture corpus 에 실 공고번호가 없다**(`fixtures/manifest.yaml`
  머리 ①이 전부 `SYN-` 접두 합성값으로 선언한다). 출처와 건별 목록은 runbook §3 이 든다. 운영 DB
  접근 0 · 조달청 OpenAPI 호출 0. **milestone 문면과 다르다**(vr L-2): 17H 는 「운영 DB 의 실 공고
  표본으로」라 적는데 이 slice 는 **저장소 출처**를 썼다 — 운영 DB 쪽은 runbook §3 이 기기 확인 때
  운영 화면에서 고르게 해 메운다(차수 ≥ `001` 한 건이 그 자리의 요구다).

## 계약 갱신

**① 착수 당일 · 구현 중 실측 — in_scope 추가 둘**: `screenCopy.test.tsx` · `screenVocabulary.test.tsx`.
두 어휘 게이트가 넘김 카드를 **직접 마운트**하고 D-3 이 차수를 필수 prop 으로 만들어 typecheck 가
세 자리에서 붉었다. 거동 변화 0 · 등재 변경 0.

**② 수정 라운드 1(vr L-3 · cr M-3) — in_scope 추가**: `docs/discovery/capability-map.md`. D-2 가
「이 slice 가 남기는 OPEN」이라 적고 **ID 와 등재 자리가 없었다** — 장부는 그 문서 §14.3 의 표이고
(선례 `OPEN-17B-BASE-AMOUNT-VAT-UNKNOWN`) 계약이 그 파일을 들지 않으면 Phase 6 의 OPEN
에스컬레이션이 서지 않는다. 두 행: `OPEN-17H-HANDOFF-URL-SOURCE`(D-2 의 대가) ·
`OPEN-17H-DEVICE-CHECK`(완료 조건 10 셋째 절의 남은 걸음). 산출물 코드 변경 0.

## 하네스 레인 변경

없음.
