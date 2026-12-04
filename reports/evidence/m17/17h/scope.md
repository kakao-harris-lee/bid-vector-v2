# M17 / 17H — 나라장터 넘김 링크의 실검증 (web)

```yaml
milestone: M17
slice: 17h-handoff-link-check
base_sha: a0b4e50054ea76418342364fd841e016f007d726   # main, PR #234 머지 커밋
head_sha: <리뷰 요청 시점에 기입>
in_scope:
  - web/src/screens/WorksheetRecord.tsx       # 넘김 카드 — 링크를 조립하는 한 자리
  - web/src/screens/WorksheetScreen.tsx       # 그 카드의 호출부(차수를 넘긴다)
  - web/src/screens/WorksheetScreen.test.tsx  # 꼴을 등식으로 잠그는 test
  - web/src/screens/screenCopy.test.tsx       # 넘김 카드를 직접 마운트하는 어휘 게이트 둘 —
  - web/src/screens/screenVocabulary.test.tsx #   새 필수 prop 을 받는다(갱신 ①)
  - web/e2e/journey/journey.spec.ts           # 여정의 느슨한 정규식 단언을 등식으로
  - docs/runbook/m17-17h-handoff-link-check.md
  - reports/evidence/m17/17h/
out_of_scope:
  - openapi/** 와 서버(app · workflow · adapters · procurement) — 수집이 이미 받는
    `bidNtceDtlUrl` 을 계약·저장·응답으로 **내려 보내는** 길은 열지 않는다(D-2). 알려진 제한.
  - 새 안전 UX — 리뷰 §12.6 전부(공고가 바뀌면 넘김 차단 · 재평가 · 제출확인서 연결).
    범위 밖임을 milestone-17.md 17H 가 명시한다.
  - 공식 앱 스킴으로의 링크 교체 — 앱 전환은 기기 확인의 **관찰 항목**이고 웹 딥링크 하나만 고친다.
  - 기기 실측 자체(데스크톱·모바일 웹·앱 전환) — 운영자 몫이다(D-6).
  - 금액 복사·병기·하한 여유의 **배치 변경** — 확인만 한다(D-5).
  - web/config/gate-tests.txt — 새 test 파일이 없다. 등재본이 이미 세 파일을 든다.
acceptance_commands:   # CI `web` job 의 명령 그대로
  - (web) npm ci && npm run lint && npm run typecheck && npm run gate:src-tree && npm run api:types:check
  - (web) npm run test && npm run gate:tests && npm run build && npm run gate:boundary-canary
  - (web) npx playwright install chromium && npm run test:e2e
  - ./gradlew --no-daemon :app:bootJar && (web) npm run test:e2e:journey
rollback: reports/evidence/m17/17h/rollback.md
```

## 무엇을 닫는가

`milestone-17.md` 17H · 완료 조건 10 의 셋째 절(「넘김 링크가 실 공고에서 확인됐다」). 리뷰 §7.5 의
「나라장터 링크를 실제 공고 상세로 검증한다 — 현재는 `KONEPS_NOTICE_URL` 의 `index.jsp` 에 공고번호
query 를 붙인다」와 §12.4 의 3 첫 줄.

## 결정

- **D-1 꼴의 출처는 조달청 API 가 공고마다 내는 `bidNtceDtlUrl` 이다.** 지어내거나 포털 화면을
  눈으로 베끼지 않는다. 이 저장소가 이미 아는 응답 칸이다(`milestone-6.md` 의 「본문은
  `bidNtceDtlUrl`·`ntceSpecDocUrl1` **뒤에** 있다」). 관측값 셋이 전부 같은 꼴이고 `bidNtceUrl` 도
  같은 값이다.
- **D-2 조립은 web 이 한다 — 계약을 넓히지 않는다.** 원천 값은 수집 payload 안에 있으나 계약·저장·
  응답 어느 층도 나르지 않는다. 그 통로를 여는 것은 서버 slice 다(openapi/** 가 바뀐다 → 계약 게이트).
  대가: **포털이 꼴을 바꾸면 이 자리가 낡고 붉어지는 게이트가 없다** — 알려진 제한이자 이 slice 가
  남기는 OPEN 이다.
- **D-3 차수를 싣는다.** 지금 링크에 없다. 계약이 `noticeRound` 를 「제로패딩 세 자리」로 두고
  포털의 `bidPbancOrd` 가 같은 꼴이라 변환 없이 간다. 필수 prop 으로 둔다(기본값을 두면 「차수를
  고르지 않고 접는」 자리가 생긴다). **앞 판의 test 이름은 이미 「공고번호·차수에서 조립되고」라
  적혀 있었고 단언은 공고번호 하나만 봤다** — 이 slice 가 그 이름을 참으로 만든다.
- **D-4 재지 못한 것을 「확인됨」으로 적지 않는다.** 포털은 SPA 이고 일반 클라이언트에 「접근 가능
  브라우저 안내」를 낸다 — 응답 본문으로는 상세 도달도 공고 존재도 판정되지 않는다. 주장하는 축은
  **리다이렉트 사슬과 최종 경로** 하나이고 음성 대조 둘(없는 공고번호 · 없는 경로)을 함께 둔다.
- **D-5 그 밖의 거동 0.** 금액 복사·병기·하한 여유가 이미 넘김 카드 하나에 모여 있다 — 모을 것이
  없어 배치를 건드리지 않는다. 요청·응답·상태 전이·라우팅 무변경.
- **D-6 기기 확인은 운영자의 절차이고 그 절차는 runbook 에 둔다.** evidence 가 아닌 이유: 포털이
  또 바뀌면 **다시 돌 절차**다(조달청 API 02 개편으로 옛 URL 중단 예정 ≈2027-02-01).
- **D-7 표본의 출처를 적는다 — fixture corpus 에 실 공고번호가 없다.** `fixtures/manifest.yaml`
  머리 ①이 전부 `SYN-` 접두 합성값으로 선언한다. 출처 둘과 건별 목록은 `commands.md` 가 든다.
  운영 DB 접근 0 · 조달청 OpenAPI 호출 0.

## 계약 갱신 ① (착수 당일 · 구현 중 실측)

**in_scope 추가 둘** — `web/src/screens/screenCopy.test.tsx` · `screenVocabulary.test.tsx`.
두 어휘 게이트가 넘김 카드를 **직접 마운트**하고 D-3 이 차수를 필수 prop 으로 만들어 typecheck 가
세 자리에서 붉었다. 산출물의 거동 변화는 없고 두 게이트의 마운트 인자만 는다. 등재 변경 0.

## 하네스 레인 변경

없음(착수 시점).
