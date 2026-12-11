# 리디자인 커밋 사후 리뷰 (2026-12-08)

> **입력 문서.** main 에 리뷰 레인 없이 들어온 `7e6b623d5`(web 모바일 우선 리디자인)에 대해 `milestone-18.md` 가
> 정한 사후 점검으로 code-reviewer 레인(저자와 다른 패스)이 낸 판정 전문이다. 판정 낱말은 「지금 main 에 그대로
> 두어도 되는가」의 뜻이다. 이 문서는 받은 그대로 싣고 고치지 않는다 — 각 지적을 어디서 닫는지는
> `reports/evidence/m18/18a/scope.md`(문구·사실 축)와 `reports/evidence/m18/18r1/scope.md`(회귀 복구)가 적는다.

- 범위: `7f52a3217150e4fdbfad6f62a83a2efd938d9a79..7e6b623d573b90e2089141b4f7a88da4d5b13bdb` · `web/` 47 파일 · +834/−825
- 저자와 다른 패스. 이미 머지된 커밋이라 판정 낱말은 「지금 main 에 그대로 두어도 되는가」의 뜻이다.
- 실측(버릴 clone, 판정 SHA 체크아웃, `cp -al` node_modules — `npm ci` 안 돌림):
  - `npm run typecheck` (tsc × 2) — 통과, 출력 없음
  - `npx vitest run` — **81 파일 / 2257 test 전부 통과**
  - `npm run build` — 성공(`dist/assets/index-Cz4NyS43.css` 24.52 kB)
  - `timeDisplay` 경계 probe 6건(아래 M-1·M-2·M-3·L-3·L-17 의 근거) — 출력 인용
  - 빌드된 CSS 의 레이어·선택자 바이트 위치(H-1·M-10·M-20 의 근거)
- 판정: **request_changes** (지금 main 에 그대로 두면 안 된다 — HIGH 9건)

## 판정 요약

| 등급 | 수 |
|---|---|
| CRITICAL | 0 |
| HIGH | 9 |
| MEDIUM | 32 |
| LOW | 18 |

커밋 제목은 「리디자인」이지만 **스타일만 바꾼 커밋이 아니다**. 거동이 바뀐 자리가 아래 「① 거동 변화 전수」의
11 항이고, 그 가운데 둘(H-5 읽기 전용 건수 · H-1 외부 CDN)은 **서버 계약 문면과 기록된 팀장 판정을 뒤집는다**.
CI 가 초록인 것은 사실이지만, 초록인 까닭 가운데 셋은 **같은 커밋이 게이트를 함께 느슨하게 했기 때문**이다
(M-11 터치 하한 44→36 · M-12 타일 폭 하한 → 60 · H-1 외부 요청 allow-list).

---

## ① 거동 변화 전수 (스타일 아닌 변경)

계약 대조는 `openapi/bidvector-operator-api.yaml` 의 해당 필드·경로 description 으로 했다.

1. **진행 중 투찰 건수가 입력칸 → 읽기 전용 `<output>`** (`WorksheetRecord.tsx#ActiveBidsDeclaration`,
   `WorksheetScreen.tsx#sendPriceRequest`). 계약과 어긋남 → **H-5**.
2. **마감 지난(당일) 공고가 「긴급」으로 그려진다**; 같은 커밋의 다른 함수는 같은 순간을 「마감됨」이라 한다 → **M-1**.
3. **취소된 공고에서 담기 버튼이 사라진다**(`TodayNoticesScreen.tsx#actionFor` 의 첫 `if`) → **M-23**.
4. **취소된 공고에서 자격 슬롯이 빈다**(`NoticeCard.tsx#NoticeCardBody` 의 `cancelled ? null : verdict`) → **M-22**.
5. **담긴 건의 자리가 글자 → 링크 버튼**(`담긴 건` → `입찰함에서 보기`, `LinkButton to="/bids"`). 카드 안 링크가
   둘이 되어 `settings.spec.ts` 의 `getByRole('link')` 가 깨졌고 그 단언이 약해졌다 → **M-19**.
6. **당일 마감 건의 담기 버튼이 `tone="danger"` + 「입찰함에 담기」로 갈린다**(`dueToday`). 마감이 이미 지난
   당일 건도 같은 붉은 CTA 를 받는다 → **M-1**.
7. **머리 요약의 「곧 마감」(7일) → 「오늘 마감」(당일만)**. `DEADLINE_SOON_DAYS = 7` 삭제 → **M-32**.
8. **워크시트의 「지금」이 60초마다 갱신된다**(`setInterval`). 앞 판은 마운트 1회였다. `now` 의 유일한 소비자가
   카운트다운이라 두 칸이 갈리지는 않는다 → 거동 변화로만 적는다.
9. **시작하기가 주 탭에서 빠져 설정 disclosure 안으로 들어갔다**(`routes.tsx` `nav: 'primary'` → `'more'`).
   탭 라벨은 「설정」인데 품은 것은 시작하기·설정 둘 → **M-29**.
10. **성적표 타일 둘 → 넷**, 그 가운데 하나는 **클라이언트가 목록을 세어 만든 수**다 → **M-5**.
11. **낙찰 타일이 두 축 병기 → 기록 축 하나**, 그리고 **다른 축**(`reconciledOutcome`)으로 큰 「낙 찰」 도장이
    따로 선다 → **M-6**.

---

## ② HIGH

### [HIGH] H-1 — 출하 번들이 제3자 CDN 에 런타임 요청을 보내고, 그것을 재던 게이트가 같은 커밋에서 열렸다
- 자리: `web/src/index.css` 첫 줄 · `web/e2e/journey/shared.ts#watchRequests`
- 인용(추가):
  `@import url('https://cdn.jsdelivr.net/gh/orioncactus/pretendard@v1.3.9/dist/web/variable/pretendardvariable-dynamic-subset.min.css');`
  ```ts
  const pretendardCdn =
    url.origin === 'https://cdn.jsdelivr.net' &&
    url.pathname.startsWith('/gh/orioncactus/pretendard@v1.3.9/');
  if (!pretendardCdn) { outside.push(request.url()); }
  ```
- 인용(삭제된 근거, `index.css`): 「서체는 **대조 대상이 아니다**(팀장 착수 판정). 새 의존성 0 ·
  **런타임 외부 요청 0** — 와이어프레임이 쓴 서체를 스택 **앞**에 두고, 설치돼 있지 않으면 기존 스택으로
  떨어진다. **자체 호스팅은 새 자산이라 별도 결정이다.**」
- 실측: 빌드된 `dist/assets/index-Cz4NyS43.css` 에서 `jsdelivr` 가 **바이트 0 번지 근처(offset 20)** 에 남는다 —
  번들러가 걷지 않고 그대로 출하한다. 저장소 전체에 CSP 선언이 **없다**
  (`grep -rE 'Content-Security-Policy|style-src|font-src'` → 0건).
- 왜 문제인가: (a) 기록된 팀장 판정(런타임 외부 요청 0 · 자체 호스팅은 별도 결정)을 **새 판정 없이** 뒤집는다.
  (b) 운영자가 사업자번호·투찰 금액을 다루는 화면이 매 적재마다 제3자에 IP·Referer 를 남긴다. (c) CSS
  `@import` 는 **SRI 를 실을 수 없다** — 핀을 걸 길이 없고 CSP 도 없어, CDN 이 내주는 CSS 가 바뀌면
  `input[value^="…"]{background:url(…)}` 꼴로 입력값을 탐색할 수 있는 표면이 그대로 열린다.
  (d) 여정의 `outside` 단언은 「외부 요청 0」을 재던 자리인데, 이제 그 집합에 구멍이 하나 있다 — **다음 번
  외부 요청은 그 구멍을 넓히는 한 줄로 들어온다**.
- 고치는 길: 서체를 `web/public/` 로 **자체 호스팅**하고 `@font-face` 로 걸어 `watchRequests` 의
  allow-list 를 되돌린다(앞 판의 「자체 호스팅은 별도 결정」을 그 결정으로 닫는 것이다). 자체 호스팅을
  미루려면 `@import` 를 걷고 앞 판처럼 **스택 앞에 이름만** 두어 설치된 장비에서만 쓰이게 한다.
  CDN 을 끝까지 쓰려면 ① 운영자 승인 ② CSP(`style-src`·`font-src` 핀) ③ allow-list 가 **버전 꼴까지** 고정
  (`@v1.3.9/` 는 이미 그 꼴이다) 셋을 함께 올린다.

### [HIGH] H-2 — 「정보를 입력하면 판정해 드려요」는 사유 다섯 가운데 넷에서 거짓이다
- 자리: `web/src/display/worksheetDisplay.ts#LICENSE_VERDICT_DISPLAY.UNCERTAIN.why` ·
  `web/src/display/noticeDisplay.ts#SUGGESTION_LICENSE_VERDICT_DISPLAY.UNCERTAIN.why`
- 인용(앞 → 뒤): `why: '미달이 아니라 판정하지 못했다'` → `why: '정보를 입력하면 판정해 드려요'`
- 계약 대조(`licenseUncertainReason` enum): `REQUIREMENT_DATA_ABSENT` · `REQUIREMENT_UNPARSABLE` ·
  `OPERATOR_LICENSES_NOT_DECLARED` · `COLLECTION_FAILED` ·
  `PERMITTED_INDUSTRY_COMBINATION_RULE_UNDECIDED`. description: 「판정 불가 사유(요건 데이터 부재·파싱
  불가·프로필 미선언·수집 실패·허용업종 결합 규칙 미결)」.
- 왜 문제인가: 운영자가 **고칠 수 있는 사유는 `OPERATOR_LICENSES_NOT_DECLARED` 하나**다. 공고 쪽 요건
  데이터가 없거나 파싱되지 않거나 수집이 실패했거나 규칙이 미결이면, 정보를 다 채워도 판정은 나오지 않는다.
  그때 이 문구는 **운영자를 다시 설정 화면으로 보내고 아무 일도 일어나지 않는다**. 응답은 사유를 이미
  싣고 있는데(`licenseUncertainReason`) 화면이 그것을 읽지 않고 한 문장으로 접었다.
- 고치는 길: `licenseUncertainReason` 로 분기한다 — `OPERATOR_LICENSES_NOT_DECLARED` 에만
  「면허를 입력하면 판정해 드립니다」를 쓰고, 나머지 넷은 사유를 그대로 말한다(「공고가 요건을 싣지
  않았습니다」 등). 사유별 문면 표를 `worksheetDisplay.ts` 에 두면 `satisfies Record<…>` 가 enum 확장에서
  컴파일로 멈춘다.

### [HIGH] H-3 — 「판정 보류」가 서로 다른 두 사실의 이름이 됐다
- 자리: `web/src/screens/NoticeCard.tsx#SEARCH_QUALIFICATION_COPY` ·
  `worksheetDisplay.ts#LICENSE_VERDICT_DISPLAY.UNCERTAIN.label`
- 인용(앞 → 뒤):
  - `'제안 목록에서만 판정합니다'` → `'? 판정 보류 — 제안 목록에서 확인'`
  - `'면허 판정 불가'` → `'? 판정 보류'`
- 인용(삭제된 근거, 같은 파일): 「제안은 서버가 준 면허 판정을, 검색 결과는 「여기서는 판정하지 않는다」는
  사실을 든다. 그 자리를 **비워 두지 않는 것**이 요점이다 … **같은 자리가 두 사실을 가른다**.」
- 왜 문제인가: 「서버가 판정했고 결론을 내지 못했다」와 「이 화면은 판정하지 않는다」는 다른 사실이고, 가름이
  이 슬롯의 존재 이유였다. 같은 낱말을 쓰면 검색 결과 카드가 「면허 판정을 시도했고 보류됐다」로 읽힌다 —
  시도조차 하지 않았다. 「보류」는 「곧 날 것」을 함의하므로 둘 다 틀린 방향으로 기운다.
- 고치는 길: 검색 결과 쪽은 판정 어휘를 쓰지 않는다 — 「이 목록은 자격을 판정하지 않습니다 · 제안 목록에서
  확인」. `UNCERTAIN` 쪽은 「판정 불가」를 지키거나, 보류를 쓰려면 사유를 함께 들어 H-2 와 같이 닫는다.

### [HIGH] H-4 — 부재 어휘 `notSent` 를 「아직 입력 전」으로 바꿔 모듈의 존재 이유인 가름을 접었다
- 자리: `web/src/display/absence.ts#ABSENCE_TEXT`
- 인용(앞 → 뒤): `notSent: '주어지지 않음'` → `notSent: '아직 입력 전'` ·
  `notEntered: '아직 적지 않음'` → `notEntered: '아직 작성 전'`
- 인용(같은 파일의 **살아 있는** KDoc): `notSent` 는 「서버가 그 칸을 싣지 않았다」, `notEntered` 는
  「… 이쪽은 **자기가 적는 일**이다. 쓰는 자리는 **입력칸을 비추는 읽기 자리**뿐이다」.
- 왜 문제인가: 「아직 입력 전」은 **글자 그대로 `notEntered` 의 뜻**이다. 그래서 서버가 보내지 않은 칸과
  운영자가 적지 않은 칸이 **같은 말을 한다**. 이 모듈은 그 둘을 가르려고 있다. 실제 귀결 둘:
  (a) 공고의 마감 시각을 서버가 싣지 않으면 카드가 「마감 / **아직 입력 전**」이라 적는다 — 운영자는 공고
  마감을 입력하는 사람이 아니다(측정: `deadlineStampOf(null, …)` → `{day:'마감', time:'아직 입력 전'}`).
  (b) `shared.ts#ABSENT` 도 같은 글자로 따라갔으므로 여정이 그 혼동을 재지 못한다.
- 고치는 길: `notSent` 를 서버 쪽 사실로 되돌린다(「서버가 주지 않음」·「받지 못함」). 운영자 입력 어휘는
  `notEntered` 한 자리로 둔다. 두 글자가 다시 같아지면 붉도록 `absence.test.ts` 에
  `expect(ABSENCE_TEXT.notSent).not.toBe(ABSENCE_TEXT.notEntered)` 보다 강한 축 — 「입력/작성 낱말이
  `notSent` 에 없다」 — 를 하나 더 세운다.

### [HIGH] H-5 — 「호출자가 선언한다」는 계약 칸을 화면이 고칠 수 없게 만들었다
- 자리: `web/src/screens/WorksheetRecord.tsx#ActiveBidsDeclaration` ·
  `web/src/screens/WorksheetScreen.tsx#sendPriceRequest`
- 인용(뒤): `<output data-testid="active-bids" … aria-live="polite">{suggested === null ? '확인 중' : `${suggested}건`}</output>`
  · `const declared = suggestion.data;` → `askPrice.mutate({ requestKey: requestKeyFor(declared), currentActiveBids: declared, … })`
- 계약 대조 ①(`GET /api/bid-price-requests/active-bids-suggestion`): 「**제안이고 판정이 아니다.**
  `requestBidPrice` 의 여력 판정은 여전히 요청이 실어 온 선언값으로 돈다 — **사용자가 이 수를 확인·수정할
  수 있어야 하기 때문이다.**」
- 계약 대조 ②(`BidPriceRequestBody.currentActiveBids`): 「진행 중 투찰 건수. **호출자가 선언한다**
  (`evaluateDryRun` 과 같은 규약, D-6A3-3) — 서버가 0 으로 지어내지 않는다. 사다리의 여력 축이 이 값을 쓴다.」
- 왜 문제인가: 계약은 이 엔드포인트가 **왜 제안인지**를 문면으로 적어 두었고, 그 사유가 「사용자가 수정할 수
  있어야 한다」였다. 수정 자리를 없애면 그 엔드포인트는 제안이 아니라 판정이 되고, 계약이 명시적으로
  거부한 모양이 된다. 실질 귀결: 서버가 세는 정의(실투찰 중 투찰에 들어갔고 결과가 확정되지 않은 건)와
  운영자가 아는 실제 진행 건수가 어긋나는 경우 — 다른 경로로 투찰한 건, 아직 기록하지 않은 건 — **사다리의
  여력 축이 틀린 수로 돌고 운영자에게는 고칠 길이 없다**. 같은 커밋이 지운 KDoc 이 그 이유를 적고 있었다:
  「클라이언트가 상태를 「진행 중」으로 분류해 세는 것은 계약에 없는 정의를 화면이 만드는 것이라 D-7E-4
  위반이다. 그래서 운영자가 적고, 적지 않으면 요청하지 않는다.」
- 함께 사라진 것: `parseCount` · `DeclaredCount` · 범위 초과 사유 분기, 그리고 그 셋을 잠그던 test 여섯
  (② 참조). `aria-invalid` 배선과 `aria-describedby` 배선도 사라졌다.
- 고치는 길: 서버 제안을 **기본값으로 채운 입력칸**으로 되돌린다(= M17/17D ④ 의 모양). 읽기 전용을 끝까지
  밀려면 계약 두 자리의 description 을 **같은 PR 에서** 고치고(제안 → 판정, 「호출자가 선언한다」 →
  「서버가 센다」) 운영자 승인을 받아야 한다 — 계약 파일 변경은 프로젝트 규율상 독립 심판 대상이다.

### [HIGH] H-6 — `muted` 의 `opacity-60` 이 취소 카드 글자를 2.5:1 로 떨어뜨리고, 대비 게이트는 그것을 볼 수 없다
- 자리: `web/src/components/Card.tsx` (`muted` prop) · `web/src/screens/NoticeCard.tsx`
  (`muted={notice.status === 'Cancelled'}`)
- 인용: ``className={`${cardClass(padding)}${muted ? ' opacity-60' : ''}`}``
- 계산(sRGB 합성 → WCAG 상대휘도, 카드 바탕 `#ffffff`):
  | 글자 | 토큰 | 60% 합성색 | 흰 바탕 대비 |
  |---|---|---|---|
  | 발주기관 · provenance · 「? 지역」 | `ink-soft #6b655c` | `#a6a29d` | **2.54:1** |
  | 「취소된 공고」 배지 | `absent-ink #5b5852` on `absent-skin` | `#9c9a97` on `#f6f3f4` | **≈2.6:1** |
  | 공고 제목 | `ink #1c1a17` | `#777673` | 4.58:1 (가까스로 통과) |
- 왜 게이트가 못 보는가: `web/scripts/contrast.mjs` 는 머리 주석대로 「색 토큰의 **대비**를 `index.css`
  **그 파일에서** 재는 술어」이고, 모집단은 `--color-*` 선언에서 유도한 쌍(`*-skin`/`*-ink` · page·card ×
  ink·ink-soft · accent/accent-ink · control-line × page·card)뿐이다. **불투명도는 토큰이 아니므로 쌍
  모집단 밖**이다 — 그래서 CI 가 초록이다.
- 왜 문제인가: 취소 카드에서 운영자가 **반드시** 읽어야 하는 한 가지가 「취소된 공고」 배지이고, 그것이
  2.6:1 이다. AA 본문 기준 4.5:1 에 한참 못 미치고, 게이트가 스스로 선언한 「큰 글자 예외는 쓰지 않는다」
  를 적용하면 제목 말고 전부 실패다.
- 고치는 길: `opacity` 를 쓰지 않고 **토큰으로** 가라앉힌다 — 취소 카드의 바탕을 `neutral-skin` 으로 두고
  글자는 `ink`/`ink-soft` 를 그대로 쓰거나, 흐릴 축을 **테두리·바탕 한 겹**으로 제한한다. 그리고
  `contrast.mjs` 가 못 보는 축을 메우려면 「출하 CSS·클래스에 `opacity-*` 가 텍스트를 품은 노드에 걸리지
  않는다」를 구조 게이트로 세운다(텍스트 축이라 여정의 계산값으로 재는 쪽이 더 낫다).

### [HIGH] H-7 — 공고 카드에서 「기초금액」 라벨이 **모든 폭에서** 눈에 보이지 않게 됐다
- 자리: `web/src/screens/NoticeCard.tsx#Amount`
- 인용(뒤): `<span data-testid="notice-amount-compact-label" className="sr-only">기초금액</span>`
- 인용(삭제된 근거, 같은 파일): 「**금액의 축을 좁은 화면에서도 말한다**(v M-2 · 와이어프레임의 「기초
  4.2억」). 압축 글자만 두면 그 수가 무슨 금액인지 탭하기 전에는 알 수 없는데, **기초금액과 추정가격을
  혼동하면 투찰 금액이 틀린다**(`AMOUNT_HINT` 가 적은 그 자리다).」
- 왜 문제인가: 지금 카드에 보이는 것은 `12억원  1,200,000,000원` 두 수뿐이다. 축 이름은 `sr-only` 하나와,
  정확 금액을 **눌렀을 때만** 펼쳐지는 `useTermHint` 아래층(「투찰 기준 금액. 추정가격과 다르다.」)에 있다.
  `v M-2` 가 고친 결함이 그대로 돌아왔고, 그 결함의 비용은 그 KDoc 이 적은 대로 **투찰 금액이 틀리는
  것**이다. 짝 test 도 함께 약해졌다: 앞 판은 보이는 글자 `'기초'` 를 쟀고 지금은 `sr-only` 글자
  `'기초금액'` 을 잰다 — 라벨이 눈에서 사라진 사실을 재는 자리가 없다.
- 고치는 길: 축 이름을 **보이는 한 줄**로 되돌린다(와이어프레임의 「기초 4.2억」 꼴이면 `기초 12억원` 한
  글자 묶음으로 충분하다). 그리고 `TodayNoticesScreen.test.tsx` 의 그 단언을 「보이는가」로 다시 세운다 —
  `sr-only` 클래스가 붙으면 붉도록.

### [HIGH] H-8 — 조건 칩의 펼침 칸이 가로 스크롤 상자 **안으로** 들어갔다
- 자리: `web/src/screens/TodayNoticesScreen.tsx` — `<div className="bv-chips flex items-start gap-2 overflow-x-auto pb-1">`
  안에 `chip-all` 과 `FILTER_CHIPS.map(… <FilterChip/>)` 가 함께 선다. `FilterChip` 은 자기 펼침 칸
  (`<span id={panelId} … className="mt-1 flex flex-col gap-2 rounded-md border border-line p-2">`,
  안에 `<label>` + 입력칸들)을 **자기 자식으로** 그린다.
- 왜 문제인가: 앞 판 컨테이너는 `flex flex-wrap items-start gap-2` 로 넘침 선언이 없었고, 펼친 칸이
  아래로 자유롭게 자랐다. 지금은 (a) 펼친 칸이 가로로 **잘리고**, (b) CSS 명세상 한 축이 `visible` 이고
  다른 축이 `auto` 면 **`visible` 쪽이 `auto` 로 계산되므로** `overflow-y` 도 `auto` 가 되어 펼친 칸이
  칩 줄 높이(≈60–70px)의 띠 안에 **세로로도 갇힌다**. 조건 입력칸은 이 화면의 검색 경로이고, 그것이
  스크롤 상자 안에 갇히는 것은 스타일이 아니라 기능 회귀다.
- 확신도: 구조 사실(펼침 칸이 스크롤 상자의 자손)은 코드로 확정. **잘리는 모양 자체는 브라우저로 재지
  않았다** — 그래서 아래 「확인할 것」에 재는 법을 적는다.
- 고치는 길: 칩 **버튼 줄**만 스크롤 상자로 만들고 펼침 칸은 그 **형제**로 올린다(입찰함 탭이 이미 그
  모양이다 — `role="tablist"` 만 `bv-chips overflow-x-auto` 이고 `tabpanel` 은 바깥이다). 짝 단언:
  여정에서 칩을 펼친 뒤 그 패널의 `getBoundingClientRect()` 가 컨테이너 안에 **갇히지 않는지**를 잰다.

### [HIGH] H-9 — 미판정 축 묶음의 **보이는 표제**가 `sr-only` 로 내려갔다 — `v L-2` 가 고친 결함의 복귀
- 자리: `web/src/screens/NoticeCard.tsx#UnjudgedAxes`
- 인용(앞 → 뒤):
  `<span … className="text-xs text-ink-soft">아직 판정하지 않는 자격 축</span>` →
  `<span … className="sr-only">아직 확인 전인 자격 축</span>`
  그리고 알약(`StateBadge`)이 **맨 `<span className="text-unjudged-ink">`** 으로 바뀌어 `why` 도
  `sr-only` 로 들어갔다.
- 인용(삭제된 근거, 같은 파일): 「앞 판은 알약 셋이 맨으로 서 있었다. 둘째 층을 열기 전에는 그것이
  「통과한 축」인지 「판정하지 않은 축」인지 알 수 없는데, **그 혼동이 이 축의 존재 이유다**(「면허만 보면
  끝」으로 읽히지 않게 하려고 서버가 내는 목록이다). 워크시트와 설정은 이미 같은 표제를 단다.」
- 계약 대조(`unjudgedAxes` description): 「**아직 판정하지 않는 자격 축** … 「판정했고 통과」와 「판정하지
  않음」을 구분하게 한다 — **자격 카드가 「면허만 보면 끝」으로 읽히지 않게 한다.** 판정이 생기는 slice 가
  그 값을 뺀다.」
- 왜 문제인가: 보는 사람에게 남은 것은 `? 지역  ? 실적  ? 시평액` 뿐이고, 그것이 「확인했고 통과」인지
  「아예 판정하지 않는다」인지 말하는 글자가 **화면에 없다**. 계약이 이 필드를 내는 목적이 바로 그
  오독을 막는 것이다. `StateBadge` 를 우회한 탓에 `why` 의 펼침 버튼(아래층으로 가는 승인된 길)도
  사라졌다 — 손가락은 아무 데도 갈 수 없다.
- 고치는 길: 표제를 보이는 줄로 되돌리고 축은 `StateBadge` 로 되돌린다(어조·`aria-pressed` 배선·터치
  하한을 이미 든다). 「표제가 보이는가」를 재는 단언을 `TodayNoticesScreen.test.tsx` 에 세운다 —
  지금 단언은 `sr-only` 글자만 보므로 이 회귀를 지나보냈다.

---

## ③ MEDIUM

### 시각 표시의 정확성 (요청 ③)
`timeDisplay` probe 실측 출력(버릴 clone, 판정 SHA):
```
stamp(마감 9시간 전 지남, 같은 달력일) = {"kind":"readable","day":"오늘","time":"09:00 마감","tone":"urgent",…}
remaining(같은 입력)                   = 마감됨          daysUntil = 0
daysUntil=1 인 늦은 다음날              remaining = 38시간 13분      (D-1 05:00 KST → 28시간 14분)
remaining(absent)=null   remaining(unreadable)=null
stamp(absent)    = {"kind":"absent","day":"마감","time":"아직 입력 전","tone":"calm"}
stamp(unreadable)= {"kind":"unreadable","day":"마감","time":"알 수 없음","tone":"calm"}
자정 경계(00:05 KST 마감 · 00:10 KST 지금) stamp = {"day":"오늘","time":"00:05 마감","tone":"urgent"} / remaining = 마감됨
마감 정각 = 0분 · 30초 지남 = 마감됨
```

**[MEDIUM] M-1 — 이미 마감된 당일 공고가 붉은 「긴급」 도장과 붉은 CTA 를 받는다; 같은 커밋의 다른 함수는
「마감됨」이라 한다**
- 자리: `timeDisplay.ts#deadlineStampOf` (`tone = days === 0 ? 'urgent' : …`) ·
  `TodayNoticesScreen.tsx#actionFor` (`const dueToday = daysUntil(notice.deadlineAt, now) === 0`)
- 실측: 09:00 KST 마감 공고를 18:00 KST 에 보면 `{day:'오늘', time:'09:00 마감', tone:'urgent'}` 이고,
  같은 순간 `remainingTimeDisplayOf` 는 `마감됨` 이다.
- 귀결: 카드가 `.bv-ddstamp`(accent 2px 테두리 · accent 글자)로 **지금 급한 건**처럼 서고, 다음 행동은
  `tone="danger"` 의 **붉은 「입찰함에 담기」**다. 이미 투찰할 수 없는 건이다. 공고 `status` 가 아직
  `Closed` 로 갱신되지 않았으면 화면에 「마감」이라 말하는 글자가 하나도 없다.
- 고치는 길: 어조·CTA 를 **달력일이 아니라 순간**으로 가른다 — `deadlineStampOf` 와 `actionFor` 둘 다
  `deadline <= now` 를 먼저 보고 각각 `'calm'`/`null` 로 내린다. 두 함수가 같은 술어를 쓰도록 `timeDisplay`
  에 `isPastDeadline(at, now)` 하나를 두고 양쪽이 그것을 부른다. 회귀 test 는 「당일 지난 마감」 한 줄.

**[MEDIUM] M-2 — 마감이 없거나 읽히지 않는 공고의 도장이 큰 글자로 「마감」이라 적는다**
- 자리: `deadlineStampOf` 의 이른 반환 — `return { kind: instant.kind, day: '마감', time: instant.text, … }`
- 실측: `{day:'마감', time:'아직 입력 전'}` / `{day:'마감', time:'알 수 없음'}`. `aria-label` 은
  「마감 아직 입력 전」이 된다.
- 왜 문제인가: 도장의 큰 글자 자리(`<strong>`, 15px/800)는 D-day 를 말하는 자리다. 거기 「마감」이 서면
  **그 공고가 마감되었다**로 읽힌다. 앞 판은 같은 경우에 「마감 없음」이라 적었다.
- 고치는 길: 큰 글자에 사유를 두고 작은 글자를 비우거나(「마감 없음」 / 「알 수 없음」), 도장 모양을 쓰지
  않고 부재 어휘 한 줄로 떨어뜨린다. `AbsentValue`/`UNREADABLE_INSTANT` 가 이미 그 글자를 든다.

**[MEDIUM] M-3 — `remainingTimeDisplayOf` 가 「보내지 않음」과 「읽지 못함」을 같은 `null` 로 접는다**
- 자리: `timeDisplay.ts#remainingTimeDisplayOf` (두 이른 반환 모두 `null`) ·
  `WorksheetScreen.tsx` — `{remaining ?? <AbsentValue reason="notSent" />}`
- 인용(같은 모듈의 살아 있는 KDoc): 「원문을 그대로 내지 않는다: **보낸 값을 읽지 못한 것과 보내지 않은
  것이 같은 얼굴이면 운영자가 그 둘을 가릴 수 없다.**」 — `InstantKind` 세 갈래가 그 때문에 있다.
- 실측: `remainingTimeDisplayOf(null, …) === remainingTimeDisplayOf('2026-12-08T00:00:00', …) === null`.
  그래서 **서버가 보낸 값을 읽지 못한** 경우에도 워크시트 카운트다운이 「아직 입력 전」이라 적는다
  (H-4 의 어휘 변경과 겹쳐 두 번 틀린다). 형제 칸 `worksheet-deadline-at` 은 같은 입력에서 「알 수
  없음」을 내므로 **한 카드의 두 칸이 서로 다른 사실을 말한다**.
- 고치는 길: `deadlineStampOf` 처럼 `InstantKind` 를 함께 돌려주고(`{ kind, text }`), 부르는 자리가
  `unreadable` 에 `UNREADABLE_INSTANT` 를 쓴다.

**[MEDIUM] M-4 — `remainingTimeDisplayOf` 가 상태 라벨 「마감됨」을 만든다 — 같은 모듈이 금지한 것**
- 인용(같은 파일 `daysUntil` 의 살아 있는 KDoc): 「「마감됨」 **같은 상태 라벨은 만들지 않는다** — 그것은
  `status` 가 말한다(D-7E-4).」
- 왜 문제인가: 결정 ID 가 붙은 규율이고, 그 규율이 금지한 **바로 그 낱말**을 같은 모듈의 새 함수가 낸다.
  표시층이 상태를 지어내기 시작하면 서버의 `status` 와 갈릴 자리가 생긴다(M-1 이 그 갈림의 첫 사례다 —
  한쪽은 「긴급 오늘」, 한쪽은 「마감됨」).
- 고치는 길: 카운트다운은 수만 내고(지났으면 `null` 또는 `{kind:'past'}`), 「마감됨」이라 말할지는 `status`
  를 든 화면이 정한다. 규율을 바꾸려면 KDoc 과 D-7E-4 를 같은 커밋에서 고친다.

### 성적표·요약 (요청 ③ 둘째 갈래)

**[MEDIUM] M-5 — 요약 네 칸이 서로 다른 모집단을 섞어 세고, 그래서 넷이 더해지지 않는다**
- 자리: `web/src/screens/ResultsScreen.tsx#SummaryTiles`
- 인용: `{ id: 'tile-submitted', label: '투찰', value: aggregate.sampleSize }` ·
  `{ id: 'tile-won', value: aggregate.recordedWonCount }` · `{ id: 'tile-lost', value: aggregate.recordedLostCount }` ·
  `{ id: 'tile-pending', label: '개찰 대기', value: cases.filter((one) => one.state === 'AWAITING_OPENING').length }`
- 모집단 대조:
  - 앞의 셋: `GET /api/my-bid-results` 집계. `sampleSize` = 「**투찰 기록이 있는** 실투찰 건의 수」.
  - 넷째: 화면이 `GET /api/bid-cases?kind=REAL` 목록을 `isResultStage` 로 거른 `shown` 을 **세어 만든 수**.
  - `resultDisplay.ts#RESULT_STAGE` 에서 `BID_RECORDED: false` — 즉 **기록만 된 건은 `shown` 에 없지만
    `sampleSize` 에는 든다**. `recordedFailedOrRebidCount`(유찰·재입찰)는 타일이 아예 없다.
- 왜 문제인가: 한 줄에 선 네 수는 **더해 보라는 초대**다. 실제로는 `투찰 ≠ 낙찰 + 패찰 + 개찰 대기` 가
  정상이고, 어긋나는 사유가 화면에 없다. 그리고 넷째 칸은 같은 커밋이 지운 KDoc 이 금지한 일이다:
  「화면이 세거나 고르거나 빼는 자리가 없다 … 목록을 세어 낙찰률을 짓지 않는다」 · 「클라이언트가 상태를
  「진행 중」으로 분류해 세는 것은 계약에 없는 정의를 화면이 만드는 것이라 **D-7E-4 위반**이다」. 같은
  커밋이 워크시트에서는 「서버가 센다」를 이유로 입력을 없애고(H-5), 성적표에서는 클라이언트 셈을 더했다 —
  **두 변경이 같은 규율에 반대 방향이다**.
- 고치는 길: 넷째 칸을 집계가 내는 축(`recordedUndecidedCount`)으로 바꾸고 라벨을 그 정의대로 적는다
  (「미확정·판정 불가」). 개찰 대기만 세고 싶으면 **계약에 그 칸을 더하는 것이 순서**다. 어느 쪽이든
  네 수가 더해지지 않는다는 사실을 한 줄로 적거나, 모집단이 같은 칸만 한 줄에 둔다.

**[MEDIUM] M-6 — 낙찰 수가 한 축으로 접혔고, 큰 「낙 찰」 도장은 **다른 축**을 본다**
- 자리: `ResultsScreen.tsx#SummaryTiles` (`value: aggregate.recordedWonCount`) ·
  `ResultsScreen.tsx#WinningStamp` (`results.find((one) => one.reconciledOutcome === 'WON')`)
- 인용(삭제된 근거): 「**낙찰 타일은 두 축 병기다**(계약 · 등록부 게이트). 한 축만 그리면 운영자가 그 수를
  유일한 사실로 읽는다 — **두 축은 서로 다른 수를 낼 수 있다**.」
- 왜 문제인가: 타일은 **기록 축**, 도장은 **대사 축**이다. 둘이 다를 때 같은 화면에서 「낙찰 0」 옆에 큰
  「낙 찰」 도장이 서거나, 「낙찰 2」인데 도장이 없는 꼴이 선다. 또 `WinningStamp` 는 `find` 로 **첫 건
  하나**만 집으므로 낙찰이 둘 이상이면 어느 것인지 임의다.
- 고치는 길: 도장과 타일이 **같은 축**을 보게 하고(둘 다 기록 축이거나 둘 다 대사 축), 축 이름을 그 자리에
  적는다. 복수 낙찰은 세어서 말하거나(「낙찰 2건」) 도장을 쓰지 않는다. 회귀 test: 두 축이 어긋나는
  fixture 에서 타일과 도장이 같은 사실을 말하는지.

**[MEDIUM] M-7 — 결과 화면의 빈 얼굴이 거짓을 말한다**
- 자리: `ResultsScreen.tsx#EMPTY_DISPLAY`
- 인용(앞 → 뒤): `why: '「제출함」으로 기록하고 **개찰 대기로 넘기면** 여기에 섭니다'` →
  `why: '입찰함에서 투찰을 기록하면 이곳에서 결과를 확인할 수 있습니다'`
- 실측 대조: `resultDisplay.ts#RESULT_STAGE` 의 `BID_RECORDED: false` · `AWAITING_OPENING: true`.
  즉 **기록만으로는 이 화면에 서지 않는다** — 개찰 대기로 넘기는 걸음이 더 있어야 한다. 앞 판 문구는 그
  걸음을 적고 있었고, 새 문구는 그것을 지웠다.
- 왜 문제인가: 운영자가 기록을 하고 돌아왔는데 화면이 여전히 비어 있다. 빈 얼굴이 **다음 걸음을 주는**
  자리인데(§7) 그 걸음이 틀렸다.
- 고치는 길: 걸음을 되돌린다 — 「입찰함에서 투찰을 기록하고 **개찰 대기로 넘기면** 여기에서 결과를 확인할
  수 있습니다」. `RESULT_STAGE` 표에서 유도한 단언으로 잠근다(문구가 표와 갈리면 붉도록).

**[MEDIUM] M-8 — 시작하기 띠의 「자격 판정에 필요한 정보」가 항목 여덟 가운데 넷에서 거짓이다**
- 자리: `web/src/screens/OnboardingScreen.tsx#OnboardingBanner`
- 인용: `<p …>자격 판정에 필요한 정보 {pending}개가 남았어요</p>` · `<Link …>{pending}개 입력</Link>`
- 대조(`onboardingDisplay.ts#ONBOARDING_ITEM_DISPLAY`): `BUDGET_RANGE`(「감시 금액대」) ·
  `WATCH_CONDITIONS`(「감시 관심 업종」)는 자격이 아니라 **감시 조건**이고,
  `HEADQUARTERS_REGION`·`CONSTRUCTION_CAPACITY` 의 `why` 는 스스로 「**판정은 아직 없습니다**」라 적는다.
- 왜 문제인가: 남은 항목이 감시 금액대·감시 관심 업종뿐일 때 띠가 「자격 판정에 필요한 정보 2개」라고
  말한다. 앞 판 문구(「시작하기에서 아직 채우지 않은 항목이 N개 있습니다」)는 참이었다.
- 고치는 길: 항목 중립 문구로 되돌리거나, 자격 축 항목만 세어 말한다(세려면 `ONBOARDING_ITEM_STEP` 에
  축 분류를 더하고 `satisfies Record<…>` 로 완전성을 든다).

**[MEDIUM] M-9 — 정렬 표시가 **고를 수 있는 컨트롤처럼** 그려졌다 — 같은 파일의 살아 있는 KDoc 이 금지한 것**
- 자리: `TodayNoticesScreen.tsx` — `<p data-testid="suggestion-order" className="self-start rounded-md border
  border-line bg-card px-3 py-1.5 text-xs text-ink-soft">{SUGGESTIONS_ORDER_TEXT} ▾</p>`
- 인용(바로 위의 **살아 있는** KDoc): 「… 그 operation 에 정렬 인자가 없어 화면이 고를 수 있는 것이
  없고, **고르는 꼴을 그리면 가짜 affordance 가 된다.**」 그 아래 test 이름도 「**고르는 자리를 그리지
  않는다**」다.
- 왜 문제인가: 테두리 + 카드 바탕 + `▾` 는 드롭다운의 교과서적 표지다. 눌리지 않는 `<p>` 다. 역할을 재는
  test 는 통과하고(여전히 `button`·`combobox` 가 아니다) **눈으로 보는 사람만 속는다** — 요청 ⑤ 가
  이름 붙인 바로 그 실패 모양이다. 문면에서 「서버가 준 차례입니다」가 빠진 것이 더 나쁘게 만든다: 이제
  글자도 「내가 고른 정렬」처럼 읽힌다.
- 고치는 길: `▾` 와 상자 꼴을 걷고 평범한 한 줄로 되돌린다(「정렬: 마감 임박순 — 서버가 준 차례입니다」).
  역할 단언 옆에 **모양 단언**을 하나 더 세운다 — 이 노드에 `border`·`rounded`·`▾` 가 없다.

### 레이아웃·터치 (요청 ⑤)

**[MEDIUM] M-10 — 고정 CTA 가 하단 탭바에 덮이고, 그것을 막으려던 `safe-area` 패딩은 `p-2` 에 져서 죽었다**
- 자리: `web/src/screens/WorksheetRecord.tsx#KonepsHandoff` —
  `className="bv-sticky-cta sticky bottom-0 z-10 mt-3 flex flex-wrap items-center gap-2 rounded-xl bg-page/95 p-2"`
  · `web/src/redesign.css` — `.bv-sticky-cta { padding-bottom: calc(14px + env(safe-area-inset-bottom)) }`
  · `AppShell.tsx` 하단 탭바 — `bv-tabbar fixed inset-x-0 bottom-0 **z-20** …` + `.bv-tab { min-height: 48px }`
  + `.bv-tabbar { padding-bottom: calc(10px + env(safe-area-inset-bottom)) }`
- 실측(빌드된 `dist/assets/index-Cz4NyS43.css` 의 바이트 위치):
  `@layer components` 선언 **127** · `@layer utilities` **7577** · `.p-2{padding:calc(var(--spacing)*2)}`
  **12663** · `.bv-sticky-cta{padding-bottom:…}` **24371**.
  레이어 차례는 **이름이 처음 나온 자리**가 정하므로 `components`(127) < `utilities`(7577) 이고,
  **`.p-2` 가 `.bv-sticky-cta` 의 `padding-bottom` 을 덮는다**. 즉 `env(safe-area-inset-bottom)` 은 출하에서
  적용되지 않는다(실제 아래 여백은 8px).
- 귀결: 탭바는 아래 ≈58px + safe-area 를 덮고(`z-20`), 고정 CTA(`z-10`)의 버튼은 `min-h-12`(48px) + 8px
  패딩이라 뷰포트 밑에서 ≈[−56, −8]px 에 선다 → **버튼의 대부분이 탭바 뒤에 숨는다**. 나라장터 금액 복사는
  이 화면의 넘김 행동이다. `main` 의 `pb-28` 은 **문서 흐름**의 여백이라 `position:sticky` 로 뷰포트 밑에
  붙은 상자를 밀어 주지 못한다.
  터치 타깃 게이트는 상자 좌표만 재고 **가려짐은 재지 않으므로** 이 결함을 보지 못한다.
- 고치는 길: `p-2` 를 쓰지 않고 패딩을 한 자리(`bv-sticky-cta`)에 모으거나, 유틸리티로 이기게 쓴다
  (`pb-[calc(14px+env(safe-area-inset-bottom))]`). 그리고 고정 CTA 의 아래 여백을 **탭바 높이만큼** 둔다
  (탭바 높이를 CSS 변수 한 자리로 꺼내 양쪽이 같은 값을 쓰게 한다). 좁은 화면에서만 고정이라면
  `md:static` 과 짝으로. 짝 단언: 390px 여정에서 `koneps-copy` 의 상자가 탭바 상자와 **겹치지 않는지**.

**[MEDIUM] M-11 — 터치 하한을 44→36 으로 내렸다 — 계약의 「올리기만」을 거스르고, 실패 문면은 여전히 44 라 말한다**
- 자리: `web/e2e/journey/touch-target.spec.ts`
- 인용(추가): `const CHIP_TOUCH_PX = 36;` ·
  `const floor = one.testId.startsWith('chip-') ? CHIP_TOUCH_PX : MIN_TOUCH_PX;`
- 인용(바로 위의 **살아 있는** KDoc): 「… 하한은 「최소 **변**」이므로 두 변 모두다. **이 축을 더하는 것은
  하한을 올리는 변경이다(계약 「올리기만」).**」
- 짝 변경: `chip-*` 와 `chip-clear-*` 가 `min-h-11`(44) → `min-h-9`/`min-w-9`(36).
- 왜 문제인가: §6.5 「모바일 우선」이 선언한 하한이 44 다. 36 은 WCAG 2.2 AA(2.5.8, 24px)는 넘지만
  프로젝트가 스스로 적은 하한에는 못 미친다. 특히 `chip-clear-*` 는 `×` 한 글자의 36×36 지우기 버튼이다.
  그리고 술어가 **접두사 매칭**이라 앞으로 `chip-` 로 시작하는 모든 새 testId 가 조용히 낮은 하한을 받는다.
- 덧: 걸렸을 때의 문면이 `터치 타깃의 변이 ${MIN_TOUCH_PX}px 에 못 미친다` 그대로다 — 36 으로 재고
  **44 라고 보고한다**. 진단이 틀린 수를 말한다.
- 고치는 길: 칩을 44 로 되돌린다(테두리 꼴은 유지하고 상자만 키운다 — 13B 가 제목·배지에 한 처분과 같다).
  하한을 정말 내릴 거면 운영자 판정으로 계약의 「올리기만」을 고치고, 예외 집합은 접두사가 아니라
  **열거된 testId**로 못박고, 실패 문면이 적용된 하한을 말하게 한다.

**[MEDIUM] M-12 — 타일 폭 하한을 「화면의 3분의 1」에서 60px 로 내리고, 그것을 정당화하던 주석은 남겼다**
- 자리: `web/e2e/journey/layout-rails.spec.ts`
- 인용(앞 → 뒤): `narrow.filter((one) => one.width < NARROW.width / 3)` → `narrow.filter((one) => one.width < 60)`
- 인용(바로 위의 **살아 있는** 주석): 「**줄 수만으로는 모자라다** … 그래서 칸의 **폭 하한**이 이 단언의
  축이다 — **390px 에서 2열이면 한 칸이 적어도 화면의 3분의 1 은 된다.**」
- 왜 문제인가: 하한이 130px → 60px 로 반 이하가 됐는데 주석은 130px 의 근거를 그대로 말한다. 지금 네 칸은
  390px 에서 ≈81px 라 통과하지만, 「개찰 대기」 네 글자가 11px 로 81px 안에 겨우 든다 — 60px 하한은
  **라벨이 쪼개지는 꼴을 통과시킨다**. 이 test 가 처음부터 막으려던 것이 그 꼴이다(앞 사고: 칸 ≈70px,
  사유 한 줄이 다섯 줄로).
- 덧: 같은 파일의 두 test 머리 주석이 둘 다 낡았다 — 「**압축 금액은 좁은 화면의 것이다**」(지금은 두 폭
  모두에 선다) · 「**17A 가 타일을 둘로 줄였다**(D-4)」(지금은 넷이다).
- 고치는 길: 하한을 **라벨이 한 줄에 드는 폭**에서 유도한다(네 칸이면 `NARROW.width / 4` 에서 간격을 뺀
  값). 낡은 주석 셋을 코드와 맞춘다.

**[MEDIUM] M-13 — 카운트다운 카드의 12px 굵은 글자가 4.30:1 이고, 대비 게이트 모집단 밖이다**
- 자리: `web/src/redesign.css` — `.bv-count { background: var(--color-bad-skin) }` ·
  `.bv-count .n { color: var(--color-accent); font-size: 24px }` ·
  `WorksheetScreen.tsx` — `<span … className="text-xs font-bold text-accent">투찰 마감까지</span>`
- 계산(라이트): `accent #c93e2e` (L=0.1609) on `bad-skin #fbebe8` (L=0.8576) → **4.30:1**.
  `.n` 은 24px/800 이라 WCAG 「큰 글자」 3:1 로는 통과하지만, **`contrast.mjs` 가 스스로 선언한 기준**은
  「본문 글자의 기준(WCAG AA). **큰 글자 예외는 쓰지 않는다**」이다. 라벨 「투찰 마감까지」는 12px 라
  어느 기준으로도 4.5 에 못 미친다.
- 왜 게이트가 못 보는가: `accent`/`bad-skin` 은 `pairsOf()` 가 유도하는 쌍이 아니다(`*-skin` 은 같은 어조의
  `*-ink` 와만 짝지어진다). `redesign.css` 는 게이트가 읽는 파일도 아니다.
- 고치는 길: 그 카드의 글자를 `bad-ink` 로(같은 어조의 짝 — 게이트가 재는 쌍이다) 바꾸거나, 바탕을
  `card` 로 두고 `accent` 를 쓴다(`accent`/`card` = 4.98:1). 그리고 `redesign.css` 가 만드는 새 쌍을
  게이트 모집단에 넣는다(아래 M-25).

**[MEDIUM] M-14 — 다크 모드에서 시작하기 진행률 막대가 2.16:1 로 사실상 보이지 않는다**
- 자리: `web/src/redesign.css` — `.bv-obanner { background: var(--color-ink) }` ·
  `.bv-track > span { background: var(--color-accent) }` · `OnboardingScreen.tsx` 의 `role="progressbar"`
- 계산(다크 토큰): 띠 바탕 `--color-ink: #f5f1e9` (L=0.8821) · 채움 `--color-accent: #f08a7b` (L=0.3812)
  → **2.16:1**. WCAG 1.4.11(비텍스트 UI 요소) 기준 3:1 미달. 라이트에서는 `#c93e2e` on `#1c1a17` =
  3.49:1 로 통과하므로 **다크에서만 무너진다**.
- 왜 문제인가: 띠는 다크에서 **뒤집힌다**(바탕이 `ink`=밝은 크림, 글자가 `card`=어두움). 그 밝은 바탕 위에
  밝은 살구색 채움을 올렸다. `aria-valuenow` 는 맞으므로 보조기술은 괜찮고, **보는 사람만 못 본다**.
  게이트 모집단 밖(`accent`/`ink` 쌍은 유도되지 않는다)이라 CI 가 초록이다.
- 고치는 길: 띠 안의 강조를 `--color-card`(그 면의 글자색)나 어조 토큰으로 바꾼다. 또는 띠를 뒤집지 않고
  카드 면에 둔다. 그리고 다크·라이트 **양쪽**에서 재는 쌍으로 등재한다.

**[MEDIUM] M-15 — 「지금 서 있는 자리」 토큰이 중립 토큰과 같은 값이 되어 사이드바의 현재 자리와 hover 가 구별되지 않는다**
- 자리: `web/src/index.css` — `--color-selected-skin: #f0ece4` · `--color-neutral-skin: #f0ece4`
  (`--color-absent-skin` 도 같은 값) · `--color-selected-ink: #1c1a17` (= `--color-ink`)
  · `AppShell.tsx#sidebarLinkClass` — 활성 `bg-selected-skin … text-selected-ink`,
  비활성 `text-ink-soft **hover:bg-neutral-skin**`
- 인용(삭제된 근거): 「전역 탐색에서 **지금 서 있는 자리**. 어조 다섯과 다른 축이다(`DisplayTone` 이
  아니다) — 상태를 말하는 것이 아니라 **선택을 말한다**.」 그리고 `sidebarLinkClass` 의 **살아 있는**
  주석: 「선택 어조는 상태 어조 다섯과 **다른 축**이다」.
- 왜 문제인가: 비활성 항목에 마우스를 올리면 바탕이 `#f0ece4` 가 되어 **활성 항목과 같은 면**이 된다.
  남는 차이는 `font-medium` 과 `ink` vs `ink-soft` 뿐이다. `aria-current` 는 서므로 보조기술은 괜찮고,
  보는 사람이 현재 자리를 잃는다.
- 고치는 길: `selected-skin` 을 중립과 다른 값으로 되돌리거나, 활성 표지를 면이 아닌 축(왼쪽 막대 ·
  글자색)으로 둔다. 「`selected-*` 가 `neutral-*`·`absent-*` 와 같은 값이 아니다」를 `contrast.test.mjs`
  옆의 토큰 단언으로 세운다.

### 셸·탐색·단언

**[MEDIUM] M-16 — 머리글이 `APP_NAME` 을 더 이상 쓰지 않는데, 그것을 단언하는 KDoc 은 남았다**
- 자리: `web/src/AppShell.tsx` —
  `<h1 className="text-base font-extrabold tracking-tight">bid<span className="text-accent">-</span>vector</h1>`
- 인용(바로 위의 **살아 있는** KDoc): 「셸의 이름 — **문서 제목도 이 한 자리를 쓴다**(머리글과 탭 이름이
  갈리지 않는다).」 `APP_NAME` 은 이제 문서 제목만 쓴다.
- 왜 문제인가: 한 자리 불변식이 깨졌다. `shell.spec.ts` 는 이어 붙인 글자(`'bid-vector'`)를 재서 통과하므로
  **갈림이 생기는 순간을 잡는 자리가 없다**. 이름을 바꾸는 다음 사람은 두 자리를 찾아야 한다.
- 고치는 길: `h1` 이 `APP_NAME` 을 쪼개 쓰게 한다(상수에서 `-` 위치를 찾아 가르거나, 토큰 둘을 상수로 둔다).
  또는 KDoc 을 사실에 맞게 고치고 「두 자리가 같다」를 test 로 든다.

**[MEDIUM] M-17 — 사이드바 차례 단언이 구현의 **같은 식**을 다시 계산한다**
- 자리: `web/src/AppShell.test.tsx`
- 인용(앞 → 뒤):
  `const expected = screenSlots.filter((one) => one.nav !== 'none');` →
  `const expected = [...screenSlots.filter((one) => one.nav === 'primary'), ...screenSlots.filter((one) => one.nav === 'more')];`
  구현: `const SIDEBAR_SLOTS = [...PRIMARY_SLOTS, ...MORE_SLOTS];`
- 인용(삭제된 근거): 「차례는 **자리 표의 배열 순서**를 그대로 쓴다 — 자리 표의 순서는 다른 등식이 이미 들고
  있어, **셸이 자기 차례를 따로 들면 그 둘이 갈릴 자리가 생긴다.**」
- 왜 문제인가: 커밋이 (a) 셸에 자기 차례를 들게 하고 (b) test 를 그 차례의 사본으로 고쳤다. 이제 단언은
  구현과 **같은 식**이라 차례가 틀려도 영원히 초록이다(둘이 함께 틀린다). 앞 판은 독립된 축(자리 표의
  배열 순서)을 들고 있었다.
- 고치는 길: 기대 차례를 **글자로 열거**한다(`routes.test.ts#EXPECTED_PATHS` 가 이미 그 꼴이다). 그러면
  차례를 고치는 변경이 그 열거를 고치게 강제된다.

**[MEDIUM] M-18 — 발주기관 값이 라벨을 잃었다**
- 자리: `NoticeCard.tsx#NoticeCardBody` — `<dl>`/`<dt class="sr-only">발주기관</dt>`/`<dd>` 묶음이
  `<p data-testid="notice-agency" className="mt-1 break-words text-[12.5px] text-ink-soft">` 로 바뀌었다.
- 인용(삭제된 근거): 「발주기관은 **값만** 보인다(와이어프레임의 사실 줄) — **라벨은 보조기기에만 남긴다.**」
- 왜 문제인가: 보조기기 쪽 라벨까지 사라져, 스크린리더가 제목 다음에 기관명을 **아무 설명 없이** 읽는다.
  앞 판은 눈에서만 걷고 `sr-only` 로 남겼다.
- 고치는 길: `sr-only` 라벨을 되돌린다(`<p>` 안의 `<span className="sr-only">발주기관 </span>` 한 줄로 충분).

**[MEDIUM] M-19 — 제안 카드 제목 링크의 **접근 가능한 이름** 단언이 사라졌고, 그렇게 한다는 주석은 남았다**
- 자리: `web/e2e/journey/settings.spec.ts`
- 인용(앞 → 뒤): `await expect(card.getByRole('link')).toHaveText(row.title ?? row.noticeNumber);` →
  `await expect(card.getByTestId('notice-title')).toHaveText(row.title ?? row.noticeNumber);`
- 인용(바로 위의 **살아 있는** 주석): 「제안 카드의 제목은 **워크시트로 가는 링크**다 … **접근 가능한
  이름을 응답의 값과 대조한다.**」
- 왜 바뀌어야 했나: `actionFor` 가 담긴 건에 `LinkButton to="/bids"`(「입찰함에서 보기」)를 내므로 카드 안
  링크가 둘이 되어 `getByRole('link')` 가 strict 에서 풀리지 않는다. 바꾼 것 자체는 맞지만, **역할 대신
  testId 로 내려오면서 「링크인가」와 「이름이 서는가」 둘을 잃었다** — 제목이 링크를 잃는 회귀를 잡는
  자리가 없다.
- 고치는 길: 링크를 **제목 testId 로 되찾아** 역할을 함께 잰다 —
  `card.getByTestId('notice-title').locator('xpath=ancestor::a')` 보다,
  `card.getByRole('link', { name: row.title ?? row.noticeNumber })` 로 **이름으로 좁히는** 쪽이 낫다
  (공유 하네스의 조상 탐색 금지 규율과도 맞는다). 주석을 코드와 맞춘다.

**[MEDIUM] M-20 — 「전체」 칩의 바탕이 **토큰 선언 순서**에 의존해 결정된다**
- 자리: `TodayNoticesScreen.tsx#chip-all` —
  ``className={`inline-flex min-h-9 shrink-0 items-center rounded-full border border-control-line **bg-card** px-4 text-[13px] ${searching ? 'text-ink-soft' : '**bg-ink** font-semibold text-card'}`}``
- 왜 문제인가: 한 요소에 `bg-card` 와 `bg-ink` 가 **함께** 붙는다. Tailwind 유틸리티의 승부는 class 속성의
  차례가 아니라 **생성된 CSS 의 차례**가 가르고, 그 차례는 `@theme` 의 토큰 선언 순서를 따른다.
- 실측(빌드된 CSS): `.bg-card{` **12126** · `.bg-ink{` **12224** → `bg-ink` 가 이긴다. **오늘은 맞다.**
  하지만 `index.css` 의 `--color-card`/`--color-ink` 선언 순서를 바꾸면 **활성 칩이 조용히 흰색이 된다**.
  앞 판은 기본 클래스에 `bg-*` 가 없어 이 의존이 없었다 — 이 커밋이 만든 자리다.
- 고치는 길: 분기마다 **배타적으로** 한 번만 bg 를 준다(입찰함 탭이 이미 그 꼴이다 —
  `selected ? '… bg-ink …' : '… bg-card …'`).

**[MEDIUM] M-21 — 본문 글자가 px 로 14px 에 고정되고 `text-[Npx]` 리터럴 ~30개가 들어와, 사용자 글자 크기 설정을 무력화한다**
- 자리: `web/src/index.css` — `body { font-size: 14px; line-height: 1.55 }` + `html { -webkit-text-size-adjust: 100% }`
  · `redesign.css` — `font-size: 16.5px|15px|12px|11px|10px|24px|34px|20px`
  · `PageHeader.tsx` `text-[21px]`·`text-[13px]` · `AppShell.tsx` `text-[10px]` ·
  `StatusPill.tsx` `text-[11px]` · `NoticeCard.tsx` `text-[21px]`·`text-[12.5px]`·`text-[11.5px]`·`text-[11px]` ·
  `OnboardingScreen.tsx` `text-[13.5px]`·`text-[11.5px]` · `BidBoxScreen.tsx`·`TodayNoticesScreen.tsx` `text-[13px]`
- 왜 문제인가: 앞 판은 `body` 에 크기를 두지 않아 브라우저 기본(=사용자 설정, 보통 16px)을 따르고 Tailwind
  의 `rem` 눈금이 그 값을 곱했다. 지금은 뿌리가 **절대 px** 이고 모든 리터럴도 px 이라, 사용자가
  브라우저에서 기본 글자 크기를 키워도 화면이 **변하지 않는다**(확대/축소는 여전히 되지만 그것은 다른
  축이다). 게다가 기본이 16 → 14 로 내려갔고 보조 글자가 10–12px 다. WCAG 1.4.4 의 방향과 반대다.
- 덧: 토큰 규율과도 어긋난다 — 삭제된 KDoc 이 「디자인 토큰은 **이 한 자리**다 … 색을 컴포넌트에 리터럴로
  적지 않는다」였고, 크기도 같은 이유로 눈금을 쓰는 축이다.
- 고치는 길: `body` 의 px 를 걷거나 `rem` 로 둔다. 리터럴들을 `@theme` 의 `--text-*` 눈금으로 꺼내
  컴포넌트가 이름만 쓰게 한다(색과 같은 처분). 한 자리로 모이면 다음 리디자인이 표 하나를 고친다.

### 취소 공고의 처분

**[MEDIUM] M-22 — 취소 카드의 자격 슬롯이 빈다 — 빈 슬롯은 「판정했고 통과」로 읽힌다**
- 자리: `NoticeCard.tsx#NoticeCardBody` — `{cancelled ? null : verdict}`
- 인용(삭제된 근거, 같은 파일): 「… 그 자리를 **비워 두지 않는 것**이 요점이다: **빈 자리는 「판정했는데
  통과」로 읽힌다.**」
- 왜 문제인가: 제안 카드에서 `verdict` 는 서버가 준 면허 판정(`suggestion-license`)이다. 취소 공고라고
  그 사실이 사라지지는 않는데 화면에서 지웠다. 삭제된 규율이 적은 오독이 그대로 성립한다. 재는 자리도 없다
  (취소 카드의 fixture 단언이 없다).
- 고치는 길: 취소 공고에서도 판정 슬롯을 유지하고, 가라앉힐 축은 바탕·테두리 한 겹으로 둔다(H-6 의 처분과
  같은 방향). 취소 카드 fixture 로 「판정 슬롯이 선다」를 잠근다.

**[MEDIUM] M-23 — 취소 공고에서 담기 행동이 사라졌다 — 계약 근거 없이 할 수 있는 일이 줄었다**
- 자리: `TodayNoticesScreen.tsx#actionFor` — `if (notice.status === 'Cancelled') { return null; }`
  · `NoticeCardBody` — `{cancelled ? null : <div data-testid="notice-aside">…{action}</div>}`
- 왜 문제인가: `POST /api/bid-cases` 가 취소 공고를 거부한다는 선언이 계약에 없다. 운영자가 취소 공고를
  **기록 목적으로** 담아 두는 것은 입찰함의 생애주기(`SKIPPED`·`DEADLINE_PASSED_UNRECORDED` 가 있는 표)와
  어긋나지 않는다. 서버가 허용하는 일을 화면이 조용히 막은 것이고, 막힌 사유를 말하는 글자도 없다
  (버튼이 **그냥 없다**).
- 덧: `notice-aside` 노드 자체가 사라지므로, 그 testId 를 쓰는 여정이 취소 공고를 만나면 locator 가 아무것도
  집지 못한다(오늘 fixture 에 취소 공고가 없어 드러나지 않는다).
- 고치는 길: 서버가 거부하는 것이 사실이면 **계약에 그 400 을 선언**하고 화면은 사유를 말한다(버튼을 막고
  왜인지 적는다). 거부하지 않으면 버튼을 되돌린다.

**[MEDIUM] M-24 — 취소 상태에 `absent` 어조를 줬다 — 있는 사실을 「없음」의 색으로 그린다**
- 자리: `noticeDisplay.ts#NOTICE_STATUS_DISPLAY` —
  `Cancelled: { label: '취소', tone: 'neutral' }` → `Cancelled: { label: '취소된 공고', tone: 'absent' }`
- 인용(삭제된 근거, `index.css`): 「`absent`·`unjudged` 가 `bad` 와 다른 색을 갖는 것이 요점이다:
  「없음」과 「아직 판정하지 않음」이 「미달」로 읽히면 **정직 명세가 무너진다**.」
- 왜 문제인가: 어조 다섯은 **사실의 종류**를 가르는 축이다. 「취소」는 서버가 준 **확정된 상태**이고 부재가
  아니다. 부재 어조를 상태에 쓰면 어조가 뜻을 잃고, 다음 사람이 「`absent` = 흐린 것」으로 읽는다.
  `noticeStatusDisplayOf` 는 어휘 게이트의 제외 표에 `OTHER_AXIS` 로 올라 있어 이 오용을 재는 자리가 없다.
- 고치는 길: `neutral` 로 되돌린다(가라앉히는 일은 카드 쪽 배치가 한다). 어조를 늘려야 하면 다섯 집합을
  바꾸는 결정이고, `StatusPill` 의 `PILL_TONES` 등식과 대비 게이트 쌍이 함께 움직여야 한다.

### 토큰·게이트·주석

**[MEDIUM] M-25 — `redesign.css` 가 색을 `index.css` 밖으로 꺼내 게이트의 손이 닿지 않는 자리에 두고, 그것을 단언하는 KDoc 둘은 남았다**
- 자리: `web/src/redesign.css`(신설, 189줄) · `web/src/main.tsx` 의 `import './redesign.css'`
- 인용(새 파일의 색): `box-shadow: 0 1px 0 **rgb(28 26 23 / 0.03)**` ·
  `color-mix(in srgb, var(--color-card) 75%, transparent)` ·
  `color-mix(in srgb, var(--color-card) 20%, transparent)` ·
  `color-mix(in srgb, var(--color-accent) 40%, var(--color-line))` ·
  `color-mix(in srgb, var(--color-card) 96%, transparent)`
- 인용(삭제된 KDoc, `index.css`): 「디자인 토큰은 **이 한 자리**다(D-7E-5) … **색을 컴포넌트에 리터럴로
  적지 않는다** … 대비는 짝 게이트가 **이 파일을 파싱해서** 잰다.」
- 인용(**살아 있는** KDoc, `AppShell.tsx`): 「색은 전부 토큰(`index.css`)이라 시스템 테마가 바뀌면 함께
  바뀐다 — **컴포넌트에 색 리터럴이 없다.**」 → 지금 거짓이다.
- 왜 문제인가: `contrast.mjs` 는 `index.css` 만 읽고 `--color-*` 선언에서 쌍을 유도한다. 새 파일이 만든
  **조합**(accent/bad-skin · accent/ink · card/ink · control-line/card 안의 합성색)은 전부 모집단 밖이고,
  그래서 M-13·M-14 가 CI 를 지나갔다. 하드코딩된 `rgb(28 26 23 / 0.03)` 은 다크에서 그림자가 사라지는
  자리이기도 하다.
- 고치는 길: `redesign.css` 의 색을 토큰으로 돌리고(필요하면 `@theme` 에 토큰을 더한다), 새 쌍을
  `pairsOf()` 의 유도 규칙에 넣는다(또는 쌍을 선언하는 자리를 두고 **그 선언이 출하 CSS 를 전수한다**는
  구조 의무를 건다 — 지금은 파일 이름 하나가 모집단을 정한다). `AppShell.tsx` 의 KDoc 을 사실에 맞춘다.

**[MEDIUM] M-26 — 아이콘 표가 자리 표와 묶이지 않은 **두 번째 자리**가 됐다**
- 자리: `AppShell.tsx#ScreenIcon` — `const paths: Readonly<Record<string, string>> = { home: …, 'bid-box': …,
  results: …, inbox: …, settings: …, onboarding: … };` · `return <path d={paths[slotId] ?? paths.settings} />`
- 왜 문제인가: (a) `routes.tsx` 에 자리를 더하면 이 표도 고쳐야 하는데 **묶는 등식이 없다** — 키 타입이
  `string` 이라 컴파일이 멈추지 않고, 모르는 자리는 **조용히 톱니바퀴(설정 아이콘)** 를 받는다.
  이 저장소는 같은 모양의 함정을 이미 겪었다(새 배선 클래스가 두 자리를 요구하는 자리). (b) `paths` 가
  렌더마다 새로 지어진다.
- 고치는 길: 키를 `ScreenSlot['id']` 유니온으로 좁히고 `satisfies Record<SlotId, string>` 으로 든다
  (`nav: 'none'` 자리를 뺄 거면 그 부분집합 타입으로). 표를 모듈 수준 상수로 올린다. 폴백을 없애
  빠진 자리가 컴파일에서 멈추게 한다.

**[MEDIUM] M-27 — `index.css` 의 근거 주석을 통째로 지워, 기록된 AA 보정과 팀장 판정이 사라졌다**
- 자리: `web/src/index.css` (−107/+58 — 주석 전부 삭제)
- 사라진 기록 둘:
  - 「**선이 둘이다**(팀장 판정 2026-11-20 — 계약의 게이트 축 변경) … `line` — 카드 테두리와 가름선 …
    **대비 측정 밖**이다. `control-line` — 컨트롤의 경계 … 3:1 로 잰다.」 — `contrast.mjs` 가 왜 카드
    테두리를 재지 않는지의 **유일한 근거**였다.
  - 「캔버스의 배지 색을 그대로 쓰되 **글자색 둘은 한 단 내렸다**(「좋음」 4.32 · 「미판정」 4.42 로 AA 에
    못 미쳤다 — M13 CR L-1 이 `absent` 에 한 것과 같은 처분이다). **눈으로 가릴 수 있는 차이가 아니다.**」
- 왜 문제인가: 값은 새로 바뀌었고(`good-ink #2c7349 → #356b43` 등) 게이트가 통과하므로 지금은 괜찮다.
  문제는 **왜 그 값인지**가 사라진 것이다. 다음 사람이 캔버스 값으로 되돌리면 4.3:1 로 다시 내려가고,
  게이트는 붉겠지만 **왜 못 내리는지**를 아는 글자가 없어 하한을 내리는 쪽으로 「고칠」 수 있다
  (이 커밋이 M-11·M-12 에서 실제로 한 일이다).
- 고치는 길: 두 기록을 되살린다(값이 아니라 **사유**만). 프로젝트 규율상 사유의 정본은 파일·스킬이고,
  세션에만 있는 근거는 남에게는 없는 근거다.

**[MEDIUM] M-28 — 가로 스크롤 상자에서 스크롤바를 숨겼다**
- 자리: `redesign.css` — `.bv-chips { scrollbar-width: none }` · `.bv-chips::-webkit-scrollbar { display: none }`
  적용: `TodayNoticesScreen` 칩 줄 · `BidBoxScreen` 의 `role="tablist"`
- 왜 문제인가: 더 볼 것이 있다는 표지가 **아무것도 없다**. 키보드는 괜찮다(탭은 roving tabindex 의 좌우
  화살표, 칩은 Tab 으로 포커스가 들어가며 브라우저가 스크롤해 준다). 마우스·트랙패드 사용자는 잘린
  상태를 보고 끝이라 판단한다. 입찰함 탭은 **상태 전수**가 거기 있어서 잘림이 곧 기능 상실이다.
- 고치는 길: 스크롤바를 숨기지 않거나, 숨기려면 끝 표지(가장자리 페이드·화살표 버튼)를 둔다.
  390px 여정에서 「탭 줄의 `scrollWidth > clientWidth` 일 때 표지가 있다」를 잰다.

**[MEDIUM] M-29 — 「설정」 탭이 시작하기까지 품는다**
- 자리: `AppShell.tsx` — `<ScreenIcon slotId="settings" /><span>설정</span>` 버튼이 `MORE_SLOTS`
  (= 시작하기 · 설정) 를 펼친다. `routes.tsx` 가 `onboarding` 을 `nav: 'more'` 로 옮겼다.
- 인용(**살아 있는** 주석): 「설정 탭은 disclosure 다. **시작하기·설정에 있을 때** 버튼도 현재로 표시한다.」
  — 주석이 스스로 둘을 품는다고 적는다.
- 왜 문제인가: 라벨이 품은 것 가운데 하나의 이름이다. 시작하기(미완 계정의 첫 걸음)가 「설정」 뒤로
  숨었고, 그 자리를 찾는 길이 라벨에 없다. 삭제된 KDoc 이 그 반대 판단을 적고 있었다: 「와이어프레임이
  「시작하기」를 뺀 것은 그 일이 끝난 뒤의 모습이고, **체크리스트가 남은 계정에게는 그 자리가 첫
  걸음이다.**」
- 고치는 길: 라벨을 품은 집합의 이름으로 되돌린다(「더 보기」) 또는 시작하기를 주 탭으로 되돌린다.
  미완 계정에만 주 탭에 세우는 쪽이면 그 분기를 자리 표가 들게 한다.

**[MEDIUM] M-30 — `danger` 어조를 주 행동의 색으로 돌려 썼다 — 어조 뜻이 뒤집혔다**
- 자리: `components/Button.tsx#TONE_CLASS` —
  `primary: 'bg-accent text-accent-ink …'` → `'**bg-ink** text-card …'` ·
  `danger: 'border border-bad-ink/40 bg-bad-skin text-bad-ink …'` → `'border border-bad-ink/40 **bg-accent text-accent-ink** …'`
  쓰는 자리: `WorksheetScreen.tsx` `worksheet-primary` `tone="primary"` → `"danger"` ·
  `WorksheetRecord.tsx` `koneps-copy` 에 `tone="danger"` 추가 ·
  `OnboardingScreen.tsx` 띠 링크 `controlClass('secondary','md')` → `controlClass('**danger**','md')` ·
  `TodayNoticesScreen.tsx#actionFor` 당일 담기 `tone={dueToday ? 'danger' : 'primary'}`
- 왜 문제인가: `danger` 가 이제 **근거 확인 · 나라장터 금액 복사 · 시작하기로 가기 · 담기** 넷의 어조다.
  모두 행복 경로다. 어조 이름이 뜻을 잃으면 (a) 다음 사람이 파괴적 행동에 무엇을 쓸지 알 수 없고,
  (b) 어조로 무언가를 재는 자리가 틀린 집합을 본다 — `touch-target.spec.ts#allowedBorderClasses()` 가
  `controlClass(tone,'md')` 에서 테두리 클래스를 읽어 **「`danger` 의 경고 테두리」를 허용**하는데, 이제
  그 허용이 화면의 주 CTA 전부에 걸린다. (c) `border-bad-ink/40` 가 `bg-accent` 위에 남아 보이지 않는
  죽은 선이 됐다.
- 고치는 길: 어조를 **이름 그대로** 쓴다 — 주 CTA 가 accent 면 `primary` 의 표를 고치고,
  `danger` 는 파괴적 행동으로 되돌린다. 강조 단계가 더 필요하면 어조를 **더한다**(`BUTTON_TONES` 에
  한 값 추가 → `satisfies Record<…>` 가 표·게이트를 함께 끌고 온다).

**[MEDIUM] M-31 — 워크시트 마감이 두 노드로 갈렸는데 「같은 노드」라 적은 주석 둘이 남았다**
- 자리: `WorksheetScreen.tsx` — `worksheet-deadline`(카운트다운) + `worksheet-deadline-at`(절대 시각)
- 인용(**살아 있는** 주석 둘): 「마감은 **절대 시각과 남은 날이 한 칸**이다 — 둘 다 `timeDisplay` 를
  지난다(M9 D-1·D-2).」 · 「마감 한 칸 — 절대 시각과 남은 날이 **같은 노드**다(M9 D-1·D-2).」
- 덧: `role="group" aria-labelledby` 의 이름은 「투찰 마감까지」 하나인데 그 묶음 안에 절대 시각 노드가
  함께 든다 — 보조기기가 「투찰 마감까지: 3시간 10분 2099-01-03 09:00」으로 읽는다(절대 시각에 제 라벨이
  없다).
- 고치는 길: 주석을 사실에 맞추고, 절대 시각 노드에 자기 `sr-only` 라벨(「마감 시각」)을 준다.

**[MEDIUM] M-32 — 머리 요약이 「감시 조건 통과」를 말하지 않게 됐는데, 그렇게 말한다는 KDoc 은 남았다; 「곧 마감」은 7일에서 당일로 좁아졌다**
- 자리: `TodayNoticesScreen.tsx#watchSummaryTextOf` ·
  삭제: `const DEADLINE_SOON_DAYS = 7;`
- 인용(앞 → 뒤): `` `감시 조건 통과 ${listed.total}건` `` → `` `지금 볼 공고 ${listed.total}건` `` ·
  `days >= 0 && days <= DEADLINE_SOON_DAYS` → `daysUntil(row.deadlineAt, now) === 0`
- 인용(바로 아래의 **살아 있는** KDoc): 「이름이 「감시 조건 통과」인 것이 **계약의 조건**이다(「데이터」 절):
  제안의 면허 판정은 `ELIGIBLE | UNCERTAIN` 둘이고 **판정 불가는 미달이 아니므로**, 이 집합을 「자격 통과」로
  부르면 거짓이다.」
- 왜 문제인가: (a) KDoc 이 코드가 더 이상 쓰지 않는 글자를 「계약의 조건」이라 단언한다. (b) 새 이름
  「지금 볼 공고」는 「자격 통과」는 아니지만 **이 목록이 왜 이 목록인지**도 말하지 않는다 — 감시 조건이라는
  사실이 머리에서 사라졌다(아래 소제목에는 남아 있다). (c) 「이번 주 마감」 경고가 사라져 운영자가 머리
  요약으로 주간 마감을 가늠할 수 없다 — 할 수 있는 일이 줄었다.
- 고치는 길: KDoc 을 코드와 맞추고, 머리에 집합의 근거를 한 낱말로 남긴다(「감시 조건 통과 N건 · 오늘
  마감 M건」). 7일 축을 정말 버릴 거면 그 판단을 근거와 함께 적는다.

---

## ④ 지워진 test — 무엇을 지키던 것인가 (요청 ②)

갈래를 「거동도 함께 사라졌나 / 거동은 남았는데 단언만 사라졌나」로 적는다.

### `WorksheetScreen.test.tsx` (+41/−134)
| 사라진 단언 | 지키던 것 | 갈래 |
|---|---|---|
| 「칸을 비우면 근거를 확인하지 않고 무엇이 없는지 말한다」 | 빈 선언으로 요청이 나가지 않음 | **거동과 함께** (칸이 없어졌다). 새 test 둘(조회 실패·조회 중)이 **그 자리의 새 가드**를 잠근다 — 대체는 됐다 |
| 「제안 읽기가 실패하면 칸이 **빈 채로** 남는다 — 지어낸 0 을 채우지 않는다」 | 지어낸 0 금지 | **거동과 함께**. 새 판은 「확인 중」을 보이고 요청을 막으므로 0 을 지어내지는 않는다 ✓ |
| 「이미 적은 값은 제안값이 덮지 않는다」 | 늦게 온 읽기가 운영자 입력을 되돌리지 않음 | **거동과 함께** (입력이 없다) |
| 「0 을 선언하는 것은 가능하다 — 다만 그것은 운영자의 선언이다」 | 0 이 유효한 선언 | 거동은 남음(`it.each([3, 0])` 가 0 을 싣는다) ✓ **대체됨** |
| 「**범위를 넘긴 선언은 그 사유로 막는다**」(`2,147,483,647` · 「0 이상의 정수」가 아닌 사유) | int32 초과를 400 전에 가름 + 사유 분기 | **거동과 함께** (`parseCount`·`DeclaredCount` 삭제). 서버 제안값은 범위 안이라 오늘 닿지 않는다 — 다만 H-5 를 되돌리면 **이 축을 함께 되살려야 한다** |
| 「건수 입력의 안내 문면이 입력에 묶이고, 차단은 `aria-invalid` 로 드러난다」 | `aria-describedby`·`aria-invalid` 배선 | **거동과 함께**. 새 판은 `<output aria-live="polite">` 이고 차단은 `role="alert"` 로 뜬다 — 배선 축은 바뀌었고 **그 새 배선을 재는 자리는 없다**(`aria-live` 가 지워져도 초록) |
| 「**선언을 고쳐 다시 누르면 새 요청 키로 간다 — 음성 대조**」 | 같은 방문에서 **다른 인자 → 다른 `requestKey`** | **거동은 남았다 — 단언만 사라졌다.** `requestKeyFor(declared)` 는 그대로 `sent.declared === declared` 를 보고 새 키를 짓는다. 지금은 서버 제안값이 바뀌면(재조회·무효화) 그 분기를 탄다. **음성 대조가 사라져, 「방문마다 키 하나」로 접는 변이가 전건에서 초록이다** → 아래 L-19 |
| 재시도 test 에서 `fireEvent.change(active-bids, '4')` 두 줄 | 재시도가 **보낸 그 진술**을 다시 보냄(고친 값을 싣지 않음) | 거동은 남음(`onPriceRetry` 가 `askPrice.variables` 를 그대로 보낸다) ✓ 다만 **고친 값이 섞이지 않음**을 재는 음성 대조는 사라졌다 |
| 「응답이 되돌려 준 선언값과 여력 상한」에서 `expect(capacity.textContent).toContain('선언')` | 화면이 「선언」이라 말함 | 문면이 바뀌었으니 당연 ✓ |
| 마감 칸 `expect(deadline).toMatch(/\(D[-+]\d+\)/)` | 절대 시각 + D-day 가 **한 노드** | **거동과 함께** (두 노드로 갈림 → M-31) |

### `TodayNoticesScreen.test.tsx` (+34/−40)
| 사라진 단언 | 지키던 것 | 갈래 |
|---|---|---|
| 「D-day 의 뜻이 **누를 수 있는 자리**에서 온다 — title 하나가 아니다」(`badge.tagName === 'BUTTON'` · `aria-describedby` → 실재하는 힌트 노드 · 「옛 어림 문면(「내림」)이 남았다」 음성 대조) | D-day 의 뜻에 **손가락과 보조기기가 닿는 길**(cr D13 · 14A 가 §12.3 (w) ⓖ 를 닫은 자리) | **거동과 함께.** 지금 도장은 `<time>` 이고 아래층이 **없다** — 「D-2」·「오늘」이 무슨 셈인지 말하는 글자가 화면에서 사라졌다. `title` 로 돌아가지는 않았다(그 음성 대조만 살아 있다) → 아래 L-20 |
| 「압축 금액 묶음이 넓은 화면에서 숨는다」(`md:hidden` 묶음 · `dl` 의 `md:flex`) | 두 금액 꼴이 같은 폭에 겹치지 않음 | **거동과 함께** (의도된 설계 변경 — 둘이 함께 선다). 대체 단언(`compact.textContent === '12억원'` · `exact.textContent === '1,200,000,000원'` · 숨는 묶음 **부재**)이 세워졌다 ✓ 좋은 처분 |
| `notice-amount-compact-label` 이 **보이는** 글자 `'기초'` 였던 단언 | 금액의 축을 좁은 화면에서도 **말한다**(v M-2) | **거동과 함께**(라벨이 `sr-only` 로 내려갔다) → **H-7**. 단언이 `sr-only` 글자를 재도록 바뀌어 회귀를 못 본다 |
| `aside` 안에서 `notice-deadline` 을 찾던 단언 → 카드 전체에서 찾기 | D-day 와 다음 행동이 **한 묶음** | **거동과 함께** (배치 변경). `aside` 는 이제 행동만 든다 ✓ |
| 미판정 표제 `'아직 판정하지 않는'` → `'아직 확인 전'` | 표제가 **보인다** | 단언은 남았으나 **보이는지를 재지 않는다** → **H-9** |

### `ResultsScreen.test.tsx` (+22/−13)
| 사라진 단언 | 지키던 것 | 갈래 |
|---|---|---|
| 「요약에 선 타일이 **둘**이고 둘 다 값을 든다」 | 숫자 없는 칸이 요약에 없음 | 넷으로 바뀌며 대체 ✓ (`queryAllByTestId(/-unavailable$/)` 음성 대조는 살아 있다) |
| 「**낙찰 타일이 두 축을 나란히 낸다 — 한 축으로 접지 않는다**」(`tile-won-axis-0`·`axis-1` · `queryByTestId('tile-won-value')` 가 `null`) | 두 축 병기 — 한 축을 유일한 사실로 읽지 않게 | **거동과 함께** → **M-6**. 대체 단언은 상세 집계에 두 축이 **남아 있다**는 것뿐이고, 요약이 어느 축인지 말하는지는 재지 않는다 |
| — (추가) `queryByTestId('results-tiles')` 가 적재 중 `null` | 받지 못한 수를 0 으로 그리지 않음 | **추가된 조임** ✓ 좋다 |

### `AppShell.test.tsx` / `routes.test.ts` / `screenCopy` / `screenVocabulary`
- `AppShell.test.tsx` 사이드바 차례 단언이 **구현의 같은 식**이 됐다 → **M-17**.
- `routes.test.ts` 의 `EXPECTED_PATHS`·구현 목록은 여전히 **글자 열거**다 ✓ (좋은 꼴).
- `screenCopy.test.tsx` — `const expected = offset === 0 ? '오늘' : timeDisplay.dayCountText(offset);`
  `screenVocabulary.test.tsx` — `expect(text).toContain('오늘'); expect(text).toContain('00:30 마감');`
  둘 다 **손으로 적은 글자**다 → 아래 L-5.

---

## ⑤ LOW

- **[LOW] L-1** `deadlineStampOf` 가 `instant.text.slice(11)`·`slice(5)` 로 시각을 뽑는다. `kstText` 의 꼴
  (`YYYY-MM-DD HH:mm`)에 **자리로** 묶여 있어, 그 서식이 바뀌면 조용히 쓰레기 글자가 선다(같은 모듈이라
  오늘은 안전하다). 고치는 길: `kstText` 가 조각(`{date, time}`)을 함께 내거나, `instantPartsOf` 를 둔다.
- **[LOW] L-2** `deadlineStampOf` 의 죽은 방어 둘 — `instant.kind === 'readable'` 이면 `parseInstant` 가 성공한
  것이므로 `daysUntil` 은 `null` 을 낼 수 없다. 그래서 `dayCountText(days) ?? instant.text` 의 폴백과
  `days !== null &&` 는 닿지 않는다. 프로젝트 규율(「과잉 방어 코드 금지」). 고치는 길: `days` 를
  `number` 로 좁히고 폴백을 걷는다.
- **[LOW] L-3** `days === 1` 이 시간 분기로 떨어져 「28시간 14분」·「38시간 13분」이 선다(실측). 수가 틀리지는
  않지만 사람이 세는 단위가 아니다. 고치는 길: 24시간을 넘으면 「D-1 · 14:00 마감」처럼 날과 시각으로.
- **[LOW] L-4** `Amount` 의 압축 금액 아래층이 **옆에 이미 보이는 정확 금액**이다
  (`useTermHint(compact === null ? undefined : amount.amount, …)`). 눌러도 같은 글자가 나온다 — 죽은
  affordance. 고치는 길: 아래층을 `provenance` 로 두거나(그 글자는 따로 `<p>` 로 나갔다) 압축 쪽 힌트를 걷는다.
- **[LOW] L-5** `screenCopy.test.tsx` 의 `'오늘'` 과 `screenVocabulary.test.tsx` 의 `'00:30 마감'` 이 손으로
  적힌 글자다. 표시 함수가 그 글자의 출처인데 단언은 사본을 쓴다(「실측값을 손으로 적지 마라」와 같은 부류).
  고치는 길: `deadlineStampOf(at, now).day`·`.time` 에서 뽑는다.
- **[LOW] L-6** `components/SummaryTile.tsx`(`SummaryTile`·`tileValue`·`tileTwoAxis`)가 **출하 화면에서
  아무도 쓰지 않는다** — 남은 호출부는 `SummaryTile.test.tsx` 와 `screens/absenceRender.test.tsx` 뿐이다
  (`tileUnavailable` 도 같다). 프로젝트 규율 「데드 코드 즉시 삭제」. 고치는 길: 지우거나, 왜 남기는지
  (다음 slice 가 쓴다) 한 줄로 적는다. `absenceRender.test.tsx` 가 이 원시 요소로 부재 어휘를 재고 있어
  **지우면 그 게이트의 모집단이 줄어든다** — 함께 옮길 자리를 정해야 한다.
- **[LOW] L-7** 투찰 타일이 라벨 `'투찰 (기록됨)'` → `'투찰'` 이 되고 `SAMPLE_NOTE` 가 빠졌다. 계약은
  `sampleSize` 를 「**투찰 기록이 있는** 실투찰 건의 수」라 한다 — 「투찰」만 적으면 실제 투찰 수로 읽힌다.
  절 제목 「내가 기록한 결과」가 일부를 메우지만 칸 라벨 자체는 과장이다. 고치는 길: 「투찰 기록」으로.
- **[LOW] L-8** `web/index.html` 의 `<meta name="theme-color" content="#FAF7F2" />` 가 `--color-page` 의
  라이트 값을 **하드코딩한 사본**이고 다크 짝이 없다. 고치는 길: `media="(prefers-color-scheme: …)"` 두
  줄로 두고, 값이 토큰과 갈리면 붉는 단언을 하나 둔다(지금은 아무도 재지 않는다).
- **[LOW] L-9** 경어체가 표마다 다르다 — `'정보를 입력하면 판정해 드려요'`(해요체) ·
  `'금액은 직접 입력해 주십시오'`(합쇼체) · `'아직 확인 전'`(명사형) · `'아직 답하지 않았습니다'`(합쇼체)
  옆에 같은 표의 `'등록하지 않았다고 답했다'`(해라체)가 남았다. 후속 문구 slice 의 입력으로 적는다.
- **[LOW] L-10** `ScreenIcon` 의 `paths` 객체가 렌더마다 새로 지어진다(모듈 상수로 올릴 자리). M-26 과 함께.
- **[LOW] L-11** `.bv-res-stamp span { max-width:112px; white-space:nowrap; text-overflow:ellipsis }` —
  긴 공고명이 ≈10글자에서 잘리고 전체를 볼 길이 없다(`title`·`aria-label` 없음). 큰 글자 `낙 찰` 의
  낱말 안 공백은 스크린리더가 두 음절로 읽는다. 고치는 길: 도장에 `aria-label` 을 주고 글자 간격은
  `letter-spacing` 으로(공백 대신), 잘린 제목은 전체를 다른 자리에 둔다.
- **[LOW] L-12** `danger` 의 `border border-bad-ink/40` 가 `bg-accent`(= `#c93e2e`, `bad-ink` 는 `#b72f22`)
  위에 남아 보이지 않는 죽은 선이다. 고치는 길: 어조 표에서 걷는다(M-30 과 함께 — 단
  `touch-target.spec.ts#allowedBorderClasses()` 가 그 표에서 테두리를 **하나 이상** 읽지 못하면 던지므로,
  허용 집합이 공허해지지 않는지 함께 본다).
- **[LOW] L-13** `@media (prefers-reduced-motion: reduce)` 가 `transform: rotate(…)` 를 끈다. 정적 회전은
  모션이 아니므로 이 질의의 대상이 아니다(무해하지만 뜻이 없다). 회전의 실제 위험은 `overflow` 조상에서의
  잘림과 이웃 겹침이다. 고치는 길: 회전을 유지할 거면 잘림을 재고, 접근성 배려로 둘 거면 그 사유를 적는다.
- **[LOW] L-14** `redesign.css` 의 `.font-numeric` 이 Tailwind 가 `--font-numeric` 에서 **생성하는 유틸리티와
  같은 이름**이다(속성이 달라 오늘은 둘 다 적용된다). 생성 이름을 손으로 가리는 꼴은 깨지기 쉽다.
  고치는 길: 별도 클래스(`bv-tnum`) 또는 `@theme` 에 `--font-variant-numeric-*` 축으로.
- **[LOW] L-15** `WinningStamp` 가 `results.isSuccess` 만 보고 서므로 `cases` 가 아직/실패면
  `cases={cases.data ?? []}` 로 제목을 못 찾아 **공고번호 원문**을 큰 도장에 그린다. 고치는 길:
  `SummaryTiles` 처럼 `results.isSuccess && cases.isSuccess` 로 묶는다.
- **[LOW] L-16** 표시 표의 라벨에 글리프가 들어갔다(`'✓ 면허 적합'` · `'✕ 조건 미달'` · `'? 판정 보류'` ·
  `'? 지역'`). 그 글자가 **접근 가능한 이름**이 되어 스크린리더가 「체크 표시 면허 적합」·「물음표 지역」
  처럼 읽는다. 고치는 길: 글리프를 `aria-hidden` 노드로 분리하고 라벨 글자는 낱말만.
- **[LOW] L-17** 마감 정각에 `remainingTimeDisplayOf` 가 `'0분'` 을 60초간 보인다(30초 지나면 `'마감됨'`).
  실측. 받아들일 수 있지만 「0분」과 「마감됨」 사이가 한 틱 비어 있다.
- **[LOW] L-18** 탐색 라벨이 짧아졌는데(`내 입찰함`→`입찰함` 등) 같은 자리의 다른 글자는 길게 남았다 —
  `ResultsScreen` 의 `PageHeader title="결과 확인"` · `results-empty-action` 의 「내 입찰함 열기」.
  후속 문구 slice 의 입력.
- **[LOW] L-19** `requestKeyFor` 의 음성 대조(「인자가 다르면 키가 다르다」)가 사라졌다 — 거동은 남아 있다
  (④ 표 참조). 고치는 길: 제안값을 두 번 다르게 내는 fixture 로 음성 대조를 다시 세운다.
- **[LOW] L-20** 공고 카드의 D-day 에 **아래층(뜻)이 사라졌다**. `DEADLINE_HINT`(「마감일까지의 KST 달력일
  차」)가 함수와 함께 지워져, 「D-2」·「오늘」이 달력일 차인지 남은 시간인지 말하는 글자가 화면에 없다
  (워크시트는 절대 시각을 함께 보이므로 그쪽은 덜 급하다). 고치는 길: 도장에 `useTermHint` 아래층을
  되돌리거나, 작은 글자가 이미 절대 시각을 드는 것으로 갈음한다는 판단을 적는다.

---

## ⑥ 게이트·등재 변화 (요청 ⑥)

| 변경 | 방향 | 비고 |
|---|---|---|
| `screen-vocabulary-registry.mjs` 에 `display/timeDisplay.ts#remainingTimeDisplayOf` 추가 | **조이는 쪽** ✓ | 씨앗이 되어 그것을 그리는 카드에 「원문 0」 마운트 의무가 붙는다. `deadlineStampOf` 는 등재가 **필요 없다** — `instantDisplayOf`(씨앗)를 부르므로 폐포가 설명한다. 분류가 일관되다 ✓ |
| `touch-target.spec.ts` `CHIP_TOUCH_PX = 36` | **느슨해짐** | **M-11** — 계약의 「올리기만」 위반, 접두사 술어, 실패 문면이 44 라 말한다 |
| `layout-rails.spec.ts` 타일 폭 하한 `NARROW.width/3` → `60` | **느슨해짐** | **M-12** — 정당화 주석이 남았다 |
| `layout-rails.spec.ts` 금액 폭 단언 뒤집기 | 중립(설계 변경) | 비공허 선행이 유지됐고 양쪽 폭을 다 잰다 ✓ 머리 주석이 낡았다(M-12 덧) |
| `shared.ts#watchRequests` 의 jsDelivr allow-list | **느슨해짐** | **H-1** — 「외부 요청 0」에 구멍 |
| `AppShell.test.tsx` 사이드바 차례 단언 | **느슨해짐(자기참조)** | **M-17** |
| `settings.spec.ts` `getByRole('link')` → `getByTestId('notice-title')` | **느슨해짐** | **M-19** — 역할·이름 축 상실 |
| `ResultsScreen.test.tsx` `results-tiles` 부재 단언 추가 | **조이는 쪽** ✓ | 좋다 |
| `screenCopy`/`screenVocabulary` 의 손으로 적은 글자 | **약간 느슨** | **L-5** |
| `routes.test.ts` 차례 변경 | 중립 ✓ | 글자 열거라 독립 축을 유지 |

---

## ⑦ 좋았던 것

- **타입·test·빌드가 실제로 성하다** — 판정 SHA 에서 `typecheck` 통과, **2257/2257** 단위 test 통과,
  `npm run build` 성공. 47 파일을 만지며 이 규모의 test 를 초록으로 유지한 것은 그 자체로 작업이다.
- **`ResultsScreen.test.tsx` 에 조이는 단언을 더했다** — 「적재 중에 `results-tiles` 가 없다」. 「받지
  못한 수를 0 으로 그리지 않는다」를 **양성 표지 뒤의 음성 단언**으로 세운 꼴이 이 저장소의 규율과 맞다.
- **`suggestion.error` 를 401 분기에 더했다**(`WorksheetScreen.tsx`) — 새 질의를 세우면서 세션 소실
  판정에 그 오류를 함께 넣었다. 빠뜨리기 쉬운 자리다.
- **터치 타깃을 **올린** 자리 셋** — `BidBoxCard.tsx`·`ProfileDetailsCard.tsx` 의 레이블에 `min-w-11` 추가
  (spec 이 이름 붙인 「44×40 꼴」을 실제로 닫는다), `WorksheetGrounds.tsx#SECTION_SUMMARY_CLASS`
  `min-h-11` → `min-h-12`.
- **어휘 게이트 등재가 정확하다** — `remainingTimeDisplayOf` 는 씨앗에 닿지 않으므로 표에 올려야 하고,
  올리는 두 갈래 가운데 **더 엄한 쪽**(제외가 아니라 씨앗)을 골랐다. `deadlineStampOf` 는 폐포가 설명하므로
  올리지 않았다. 둘 다 맞다.
- **`<time dateTime>` 을 기계 가독일 때만 싣는다** — `dateTime={display.machine ?? undefined}`. 읽지 못한
  값을 기계 칸에 흘리지 않는 규율을 새 컴포넌트가 지켰다.
- **`deadlineStampOf` 가 `InstantKind` 세 갈래를 보존한다** — 부재·불가독을 `kind` 로 들고 나온다
  (형제 함수 `remainingTimeDisplayOf` 가 그러지 못한 것이 M-3 이다).
- **진행률에 제대로 된 ARIA** — `role="progressbar"` + `aria-valuemin/max/now`, 장식 트랙은 `aria-hidden`.
- **`prefers-reduced-motion` 블록을 `@layer` 밖에 뒀다** — 레이어 밖 규칙이 레이어 안을 이기므로 실제로
  발화한다(안에 뒀으면 유틸리티에 졌다). M-10 이 바로 그 차이를 모르고 당한 자리라 대비가 선명하다.
- **짧아진 라벨이 깨뜨린 e2e locator 를 landmark 로 좁혔다**(`case-exits.spec.ts`·`journey.spec.ts`·
  `results.spec.ts`·`ux-home-inbox.spec.ts`). 「입찰함」이 카드 행동 「입찰함에서 보기」의 부분 문자열이
  되는 함정을 알고 고쳤다.
- **압축/정확 금액 단언을 클래스 글자에서 내용·구조로 옮겼다**(`compact.closest('.md\\:hidden')` 이
  `null` 임을 재는 음성 대조까지). 스타일 변종으로 열리던 축을 더 단단한 축으로 바꿨다.

---

## ⑧ 확인할 것 (낮은 확신 · 판정을 가르지 않는다)

1. **H-8 의 시각적 귀결** — 펼친 칩 패널이 실제로 잘리는지. 재는 법: 390px 여정에서 칩 하나를 펼친 뒤
   `chip-panel-<id>` 의 `getBoundingClientRect()` 와 그 스크롤 조상의 `clientWidth/Height`·
   `scrollWidth/Height` 를 함께 읽어, 패널이 조상 상자 안에 갇히는지 본다. `getComputedStyle(container).overflowY`
   가 `auto` 로 계산되는지도 같은 자리에서 확인(명세상 그래야 한다).
2. **M-10 의 겹침** — 390px 에서 워크시트의 `KonepsHandoff` 를 보이게 한 뒤 `koneps-copy` 와
   `bv-tabbar` 의 상자를 둘 다 읽어 겹침 픽셀을 센다. 겹치면 터치 타깃 게이트에 **가려짐 축**을 더하는
   것이 근본 처방이다(지금 게이트는 좌표만 본다).
3. **M-23 의 전제** — `POST /api/bid-cases` 가 취소 공고를 실제로 거부하는가. 서버 use case 를 읽어
   확인하고, 거부하면 계약에 그 400 을 선언하고 화면이 사유를 말하게 한다.
4. **다크 모드 전수** — `redesign.css` 가 만든 조합을 다크 토큰으로 전수 계산했는지. M-14 하나를 재서
   찾았으니 같은 방식으로 `bv-count`·`bv-obanner`·`bv-ddstamp` 의 다크 쌍을 모두 센다
   (M-25 의 「게이트 모집단에 넣기」가 그 일을 기계로 돌리는 처방이다).
5. **여정 레인 실측** — 이 리뷰는 vitest·typecheck·build 까지만 돌렸다. Playwright 여정은 돌리지 않았다
   (브라우저 설치가 무겁다). H-8·M-10·M-28 은 그 레인에서만 실측된다.

---

## 판정

**request_changes** — 지금 main 에 그대로 두어서는 안 된다.

막는 사유(HIGH, 확신 HIGH):
- **H-1** 출하 번들이 제3자 CDN 에 런타임 요청을 보내고(실측), 그것을 막던 게이트가 같은 커밋에서 열렸다.
  기록된 팀장 판정을 새 판정 없이 뒤집었고, CSP·SRI 가 둘 다 없다.
- **H-5** 「호출자가 선언한다」·「사용자가 확인·수정할 수 있어야 한다」고 계약이 **문면으로 적은** 칸을
  화면이 고칠 수 없게 만들었다. 계약을 바꾸려면 계약 파일 변경 절차가 따로 있다.
- **H-2·H-3·H-4·H-7·H-9** 정직 명세의 회귀 다섯. 넷은 앞선 CR·verifier 지적(`v M-2`·`v L-2`·`cr D13`)이
  고친 자리로 되돌아갔고, **되돌아간 커밋이 그 근거 주석을 함께 지웠다** — 그래서 다음 사람은 왜 그렇게
  두었는지 알 길이 없다.
- **H-6** 취소 카드의 핵심 글자가 2.5:1 이고, 대비 게이트의 모집단 밖이다.
- **H-8** 검색 조건 입력칸이 가로 스크롤 상자 안에 갇혔다(구조는 확정, 시각 귀결은 ⑧-1 로 확인).

CI 가 초록인 것은 사실이지만 **초록의 일부는 같은 커밋이 게이트를 함께 내렸기 때문**이다(M-11·M-12·H-1).
그 셋은 되돌리거나, 내리는 판단을 근거와 함께 기록해야 한다.

후속 slice 로 넘길 것: MEDIUM 32 · LOW 20 가운데 문구 축(H-2·H-3·H-4·M-7·M-8·M-9·M-24·M-32·L-7·L-9·L-18)은
M18/18A 의 문구·사실 정리와 같은 자리다. 낡은 주석 축(M-12·M-16·M-31·M-32·M-25 의 `AppShell` KDoc ·
`layout-rails` 머리 주석 둘)은 **코드가 이미 바뀐 자리의 거짓 진술**이므로 문구 slice 보다 먼저 닫는 쪽이
싸다 — 지금 그 주석들이 다음 독자에게 틀린 계약을 가르친다.
