// 화면 어휘 게이트의 **장부** — 씨앗과 분류다. 판정 코드는 `screen-card-coverage.mjs` 에 있고
// 이 파일은 데이터만 든다(사람이 읽고 고치는 자리와 기계가 세는 자리를 가른다).
//
// **왜 열거가 남는가**: 「무엇이 금액·시각·명령 어휘인가」는 사람의 판단이다. 그래서 열거를
// 없애는 대신 **열거가 뒤처지는 축마다** 구조 의무를 건다 — 판정 코드의 다섯 버킷이 그것이고,
// 그 가운데 `contradicted` 가 이 표의 **모든** 행에 붙는다: 폐포가 그 키에 닿으면 「어휘가
// 아니다」는 구조적으로 거짓이고 게이트가 붉어진다.

/**
 * 표시 어휘를 화면에 내는 함수들 — **원 선언의 자리**로 적는다(`<src 기준 상대경로>#<이름>`).
 * 이 가운데 하나라도(직접이든 표시층을 지나서든) 부르면 그 카드는 금액·시각·명령 문면을
 * 그린다는 뜻이고, 따라서 「원문 0」 단언의 대상이다.
 *
 * 호출 지점의 이름이 아니라 **선언**을 적는 것이 M9 판과의 차이다: 선언은 그 함수의 유일한
 * 신원이라 별칭·재수출·네임스페이스 접근으로 바뀌지 않는다.
 *
 * **M12/12B 가 더한 둘.** `sentValueView` — 씨앗을 지나지 않고 자기 금액 문면을 만든다(등식
 * 모집단이 어휘 모듈 셋이던 동안 보이지 않았다). `commandDisplayOf` — DOM 게이트가 금지하는
 * 셋에 **명령 토큰**이 있는데 씨앗은 전부 금액·시각이었다(그래서 명령만 그리는 카드가 의무를
 * 내지 않았다). 둘 다 마운트 의무를 늘리지 않는다(실측).
 */
export const VOCABULARY_DECLARATIONS = [
  'display/caseDisplay.ts#commandDisplayOf',
  'display/editSessionDisplay.ts#sentValueView',
  'display/moneyDisplay.ts#amountBasisDisplayOf',
  'display/moneyDisplay.ts#amountProvenanceDisplayOf',
  'display/moneyDisplay.ts#amountQualifierTextOf',
  'display/moneyDisplay.ts#currencyDisplayOf',
  // M13/13C — 금액을 한글 자리로 끊어 읽은 글자(나라장터 넘김의 병기). 통화 단위를 **통화 표의
  // 라벨**에서 가져오므로 그 표가 원문을 내면 이 글자에 실린다 — 그래서 어휘이고, 이것을 부르는
  // 카드는 「원문 0」 단언의 대상이 된다.
  'display/moneyDisplay.ts#koreanAmountTextOf',
  // M14/14B — 압축 읽기(모바일 카드의 「약 4.2억원」). 병기와 **같은 이유로** 어휘다: 단위 글자가
  // 통화 표의 라벨에서 오므로 그 표가 원문을 내면 이 글자에 실린다.
  'display/moneyDisplay.ts#compactAmountTextOf',
  'display/moneyDisplay.ts#vatTreatmentDisplayOf',
  'display/noticeDisplay.ts#amountDisplayOf',
  // M14/14D — 입찰함 카드의 「내 투찰」. 금액 글자를 **내는** 자리라 어휘다(글자는 금액 표시의
  // 한 자리에서 받고 이 함수가 짓지 않는다). 씨앗으로 두면 이것을 그리는 카드가 DOM 게이트의
  // 의무로 끌려온다 — 오늘 그리는 자리는 화면이고, 화면은 자기 test 가 같은 주장을 든다.
  'display/myBidResultDisplay.ts#submittedAmountTextById',
  'display/timeDisplay.ts#instantDisplayOf',
  'display/timeDisplay.ts#remainingTimeDisplayOf',
  // M18/18R-1 — 마감 도장. **자기 글자를 내게 됐다**: 앞 판은 씨앗(`instantDisplayOf`)의 문면을
  // 그대로 실어 폐포가 그것을 설명했는데, 이제 마감이 없거나 읽히지 않거나 지난 갈래의 문면을
  // 이 함수가 사전에서 골라 낸다. 글자를 내는 자리는 씨앗이고, 그것을 그리는 카드가 「원문 0」
  // 의무의 대상이 된다.
  'display/timeDisplay.ts#deadlineStampOf',
];

/** 표시층 내부의 조립자 — 화면이 **직접** 부르지 않는다는 사실에 구조 의무가 붙는다. */
export const INTERNAL_ASSEMBLER = 'INTERNAL_ASSEMBLER';
/** 이 게이트가 금지하는 셋(금액 토큰·명령 토큰·시각 원문)이 아닌 축. */
export const OTHER_AXIS = 'OTHER_AXIS';

/**
 * 표시층이 내보내는 **부를 수 있는 것** 가운데 어휘가 아닌 것과 그 사유.
 *
 * 모집단은 `src/display/**` **디렉터리** 전수다(M12/12B — 앞 판은 씨앗 목록에서 유도한 모듈
 * 셋이었고, 그래서 새 모듈을 만들면 등식 밖이었다). 폐포가 닿는 것은 **구조가 설명하므로**
 * 이 표에 적지 않는다 — 여기 있는 것은 「닿지 않는데 부를 수 있는 것」뿐이다.
 */
export const VOCABULARY_MODULE_EXCLUSIONS = [
  {
    // M18/18D 화면 걸음 수정 라운드 1 — 「받았는가」 술어. 내는 것은 **참·거짓**이고 글자가
    // 아니다. 두 자리가 반대쪽 값으로 가르던 것을 한 자리로 모은 함수다(계약 D-26).
    key: 'display/noticeDisplay.ts#noticeFactsReceived',
    kind: OTHER_AXIS,
    why: '관측 갈래의 술어 — 참·거짓을 내고 이 게이트가 금지하는 어휘(금액 토큰·명령 토큰·시각 원문)를 그리지 않는다',
  },
  {
    // M18/18D 화면 걸음 — 공고 원문으로 가는 길. 내는 것은 **주소와 갈래**이고 화면 글자가
    // 아니다. 링크의 **글자**(「공고 원문 열기」)는 같은 모듈의 상수가 따로 들고, 쓸 수 없는
    // 갈래의 사유 줄도 상수다 — 이 함수는 그 글자를 하나도 짓지 않는다.
    key: 'display/noticeDisplay.ts#noticeLinkOf',
    kind: OTHER_AXIS,
    why: '원문 링크 축 — 받은 주소 · 조립한 주소 · 쓸 수 없음 의 갈래와 주소를 내고, 이 게이트가 금지하는 어휘(금액 토큰·명령 토큰·시각 원문)를 그리지 않는다',
  },
  {
    key: 'display/noticeDisplay.ts#konepsNoticeDetailUrl',
    kind: INTERNAL_ASSEMBLER,
    why: '공고번호와 차수로 짓는 넘김 주소. 위 갈래 함수의 속이고 화면이 직접 부르지 않는다 — 리터럴 등식 test 만 직접 부른다(화면을 거치면 꼴 변이가 기대값과 산출물을 함께 옮긴다)',
  },
  {
    // M19/19C — 담은 건이 보이는 공고의 두 사실. 내는 것은 **참·거짓과 차수 글자**이고, 취소
    // 배지의 문면은 공고 상태 표에서 그대로 가져온다(이 함수가 짓지 않는다).
    key: 'display/caseDisplay.ts#noticeSignalsOf',
    kind: OTHER_AXIS,
    why: '공고 신호 축 — 취소 배지의 문면(공고 상태 표에서 온 것)과 더 높은 차수를 내고, 이 게이트가 금지하는 어휘(금액 토큰·명령 토큰·시각 원문)를 그리지 않는다',
  },
  {
    // M19/19C — 그 차수로 가는 링크의 글자. 차수는 **공고번호의 둘째 열**이지 금액도 시각도 아니다.
    key: 'display/caseDisplay.ts#higherNoticeRoundLinkTextOf',
    kind: OTHER_AXIS,
    why: '차수 링크의 글자 축 — 공고 차수 하나를 문장에 끼우고, 이 게이트가 금지하는 어휘(금액 토큰·명령 토큰·시각 원문)를 그리지 않는다',
  },
  {
    key: 'display/moneyDisplay.ts#currencyUnitOf',
    kind: INTERNAL_ASSEMBLER,
    why: '통화 코드 → 단위 글자. 표시층이 금액 글자를 조립할 때 쓰는 속이고 화면이 직접 부르지 않는다(그 사실만 구조로 잰다)',
  },
  {
    key: 'display/moneyDisplay.ts#amountTextOf',
    kind: INTERNAL_ASSEMBLER,
    why: '숫자와 단위를 한 글자로. 위와 같은 속이고 화면이 직접 부르지 않는다. 표시층 다른 모듈을 지나 화면에 닿는 경로는 이제 폐포가 본다',
  },
  {
    // M13/13C — 하한 대비 여유. 내는 것은 **비율 글자와 자리 상태**이고 금액 토큰·명령 토큰·
    // 시각 원문이 아니다. 금액을 **받지만** 그 금액을 글자로 내지 않는다(그 일은 병기가 한다).
    key: 'display/floorMargin.ts#floorMarginOf',
    kind: OTHER_AXIS,
    why: '하한 여유 축 — 비율 글자와 자리 상태를 내고 이 게이트가 금지하는 어휘(금액 토큰·명령 토큰·시각 원문)를 그리지 않는다',
  },
  {
    key: 'display/noticeDisplay.ts#noticeStatusDisplayOf',
    kind: OTHER_AXIS,
    why: '공고 상태 축 — 이 게이트가 금지하는 어휘(금액 토큰·명령 토큰·시각 원문)가 아니다',
  },
  // M18/18B D-6′ — 미판정 축의 집합 연산 둘. **글자를 만들지 않는다**(축 코드를 고르고 문면은
  // 미판정 축 표가 든다). 그 표의 문면은 문체 게이트의 두 층이 본다.
  {
    key: 'display/noticeDisplay.ts#commonUnjudgedAxesOf',
    kind: OTHER_AXIS,
    why: '카드들이 공통으로 든 미판정 축 — 축 코드의 교집합이고 글자를 만들지 않는다',
  },
  {
    key: 'display/noticeDisplay.ts#unjudgedAxesBeyond',
    kind: OTHER_AXIS,
    why: '공통 밖의 미판정 축 — 축 코드의 차집합이고 글자를 만들지 않는다',
  },
  // M14/14A — 부재 어휘. 내는 것은 **사유의 평범한 한국어**이고 이 게이트가 금지하는 셋(금액
  // 토큰·명령 토큰·시각 원문)이 아니다. 시각·금액 모듈이 이것을 부르므로 폐포가 닿는다.
  {
    key: 'display/absence.ts#absenceTextOf',
    kind: OTHER_AXIS,
    why: '부재 사유의 문면 — 금액 토큰·명령 토큰·시각 원문이 아니다. 값을 받지 않고 사유만 받는다',
  },
  {
    // M17/17D codex r4 M2 — 통화 칸이 **확인된 원인가**를 내는 술어. 「없으면 원으로 본다」를 쓰지
    // 않는 자리(장부 금액·하한 여유)가 이것으로 묻는다.
    key: 'display/moneyDisplay.ts#isConfirmedKrw',
    kind: OTHER_AXIS,
    why: '통화 확인 술어 — 참·거짓을 내고 글자를 만들지 않는다. 금액 토큰·명령 토큰·시각 원문이 아니다',
  },
  { key: 'display/timeDisplay.ts#daysUntil', kind: OTHER_AXIS, why: '달력일 차를 수로 낸다. 글자를 만들지 않는다' },
  {
    // M18/18R-1 — 「그 마감이 지났는가」. 도장의 어조와 다음 행동이 **같은 답**을 쓰게 하는 술어다.
    key: 'display/timeDisplay.ts#isPastDeadline',
    kind: OTHER_AXIS,
    why: '지났는가의 술어 — 참·거짓을 내고 글자를 만들지 않는다',
  },
  { key: 'display/timeDisplay.ts#dayCountText', kind: OTHER_AXIS, why: 'D-day 문면. 시각 원문을 그리는 자리가 아니다' },
  {
    key: 'display/timeDisplay.ts#localInputToIso',
    kind: OTHER_AXIS,
    why: '쓰기 입력 → ISO 변환. 화면 글자가 아니라 요청 본문으로 간다',
  },
  {
    key: 'display/timeDisplay.ts#readClock',
    kind: OTHER_AXIS,
    why: '지금을 얻는 승인된 한 입구. 값을 그리지 않는다(D-1)',
  },

  // ── 입찰함 축 ──────────────────────────────────────────────────────────────
  { key: 'display/bidBoxDisplay.ts#tabOf', kind: OTHER_AXIS, why: '상태 → 탭 id. id 는 선택 상태의 글자이고 표시 어휘가 아니다' },
  { key: 'display/bidBoxDisplay.ts#isBidBoxTabId', kind: OTHER_AXIS, why: '탭 id 의 타입 가드. 글자를 만들지 않는다' },
  {
    key: 'display/bidBoxDisplay.ts#bidBoxActionOf',
    kind: OTHER_AXIS,
    why: '상태 → 그 상태에서 가능한 동작 행. 문면은 상태·명령 표에서 오고 이 함수가 금액·시각 글자를 만들지 않는다',
  },
  {
    key: 'display/bidBoxDisplay.ts#exitsOf',
    kind: OTHER_AXIS,
    why: '상태 → 열린 내려놓기 행동. 라벨은 표의 상수이고 이 함수가 금액·시각 글자를 만들지 않는다',
  },
  // M18/18B D-3′ — 되돌림 문면. 산문이고 **금액 토큰·명령 토큰·시각 원문이 아니다**(형제
  // `branchFreshnessTextOf` 와 같은 분류). 문면 자체는 문체 게이트의 두 층이 본다.
  {
    key: 'display/bidBoxDisplay.ts#exitReversibilityOf',
    kind: OTHER_AXIS,
    why: '상태 → 열린 내려놓기의 되돌림 문면. 표의 상수를 고르고 금액·시각·명령 글자를 만들지 않는다',
  },
  // M18/18E 화면 걸음 D-33 — **상태가 잃는 것을 바꾸는 짝**의 곁줄. 위 형제와 같은 표를 고르고
  // 그 짝이 아니면 `null` 이다(카드가 그 물음을 상태 이름으로 가르지 않게 하는 한 자리).
  {
    key: 'display/bidBoxDisplay.ts#exitStateLossOf',
    kind: OTHER_AXIS,
    why: '(종류, 상태) → 잃는 것을 말하는 줄 또는 없음. 표의 상수를 고르고 금액·시각·명령 글자를 만들지 않는다',
  },
  // M18/18E 화면 걸음 D-12 ⓑ · M18 후속 묶음 D-7′ — 담은 뒤의 답. 머리말 둘(처음 담기 · 다시 담기)
  // 가운데 하나를 고르고, 「관심」이 아니면 상태의 **이름**을 사전에서 꺼내 꼬리에 끼운다.
  // 금액·시각 원문을 만들지 않는다.
  {
    key: 'display/bidBoxDisplay.ts#addedNoticeTextOf',
    kind: OTHER_AXIS,
    why: '담은 뒤 응답의 상태 → 알림 문면. 머리말을 표에서 고르고 상태 이름을 사전에서 고른다. 금액·시각·명령 글자를 만들지 않는다',
  },
  {
    key: 'display/bidBoxDisplay.ts#blankToServer',
    kind: OTHER_AXIS,
    why: '자유 텍스트가 서버 기준 공백뿐인가 — 보낼지 말지의 판정이고 보이는 글자를 만들지 않는다',
  },

  // ── 사건 축 ────────────────────────────────────────────────────────────────
  {
    key: 'display/caseDisplay.ts#stateDisplayOf',
    kind: OTHER_AXIS,
    why: '사건 상태 축의 표 조회 — 상태는 이 게이트가 금지하는 셋이 아니다',
  },
  {
    key: 'display/caseDisplay.ts#nextActionOf',
    kind: OTHER_AXIS,
    why: '상태 → 다음 동작 안내. 금액·시각 글자가 없다',
  },

  // ── 편집 세션 축 ───────────────────────────────────────────────────────────
  {
    key: 'display/editSessionDisplay.ts#termsOf',
    kind: OTHER_AXIS,
    why: '운영자가 적은 한 줄을 어휘 목록으로 쪼갠다. 입력 쪽이고 화면 문면을 만들지 않는다',
  },
  {
    key: 'display/editSessionDisplay.ts#valueBodyOf',
    kind: OTHER_AXIS,
    why: '입력 → 요청 본문. 화면 글자가 아니라 서버로 간다',
  },
  // M18/18B D-5′ — 접힌 묶음의 상태 키. **글자를 내지 않는다**(키를 내고 문면은 그 표가 든다).
  {
    key: 'display/editSessionDisplay.ts#advancedStrategyStateOf',
    kind: OTHER_AXIS,
    why: '기준 점수 둘이 다 있는가 — 상태 표의 키를 내고 금액·시각·명령 글자를 만들지 않는다',
  },

  // ── 내 투찰 결과 축 ────────────────────────────────────────────────────────
  {
    key: 'display/myBidResultDisplay.ts#awardGapReading',
    kind: OTHER_AXIS,
    why: '차이 금액을 **값**으로 읽어 올린다(글자가 아니다). 그 값을 문면으로 바꾸는 것은 등재된 어휘이고, 그것을 그리는 카드는 그 어휘로 이미 의무다',
  },
  {
    key: 'display/myBidResultDisplay.ts#caseResultsById',
    kind: OTHER_AXIS,
    why: '결과를 사건 id 로 묶는다. 묶기는 구조이고 글자를 만들지 않는다',
  },
  {
    key: 'display/myBidResultDisplay.ts#rateAxesOf',
    kind: OTHER_AXIS,
    why: '집계의 비율 축 둘을 고른다. 비율 표기는 이 게이트가 금지하는 셋이 아니다',
  },
  {
    // M18/18R-1 — 요약 한 줄의 네 칸. 집계의 계수 넷에 이름을 붙인다(화면이 세지 않는다).
    key: 'display/myBidResultDisplay.ts#recordedTallyCellsOf',
    kind: OTHER_AXIS,
    why: '집계의 계수 넷을 칸으로 고른다. 계수와 칸 이름은 이 게이트가 금지하는 셋이 아니다',
  },
  {
    // M18/18R-2 — 낙찰 도장의 **보조기기 이름**(사후 리뷰 L-11). 보이는 글자는 낱말 안에 공백을
    // 두어 두 음절로 읽혔다 — 도장을 그림 한 자리로 두고 그 이름을 이 함수가 짓는다.
    key: 'display/myBidResultDisplay.ts#winningStampNameOf',
    kind: OTHER_AXIS,
    why: '집계의 계수 하나에 이름을 붙인다. 계수와 상태 이름은 이 게이트가 금지하는 셋(금액·시각·명령 원문)이 아니다',
  },

  // ── 알림 축 ────────────────────────────────────────────────────────────────
  {
    key: 'display/notificationDisplay.ts#groupNotifications',
    kind: OTHER_AXIS,
    why: '알림을 묶는다. 묶기는 구조이고 글자를 만들지 않는다',
  },
  {
    key: 'display/notificationDisplay.ts#notificationItemTestId',
    kind: OTHER_AXIS,
    why: 'test id 를 만든다. 보이는 글자가 아니다',
  },

  // ── 시작하기 축 ────────────────────────────────────────────────────────────
  {
    key: 'display/onboardingDisplay.ts#itemRowsOf',
    kind: OTHER_AXIS,
    why: '체크리스트 행 묶음. 문면은 항목 표에서 오고 금액·시각 글자가 없다',
  },
  {
    key: 'display/onboardingDisplay.ts#progressOf',
    kind: OTHER_AXIS,
    why: '완료/전체를 수로 낸다. 글자를 만들지 않는다',
  },
  {
    key: 'display/onboardingDisplay.ts#nextStepWithPending',
    kind: OTHER_AXIS,
    why: '다음 단계 id. 글자를 만들지 않는다',
  },
  // M18/18B D-8′ⓐ — 항목 하나를 가리키는 주소와 그 되읽기. **주소이고 표시 어휘가 아니다**
  // (항목 어휘는 계약 enum 이고 화면에 보이는 글자는 항목 표의 이름이 든다).
  {
    key: 'display/onboardingDisplay.ts#onboardingItemPath',
    kind: OTHER_AXIS,
    why: '항목 하나를 가리키는 주소. 화면 글자가 아니라 라우터로 간다',
  },
  {
    key: 'display/onboardingDisplay.ts#stepForItemParam',
    kind: OTHER_AXIS,
    why: '주소의 질의 → 단계 id. 어휘 밖이면 없음이고 글자를 만들지 않는다',
  },

  // ── 개찰 결과 축 ───────────────────────────────────────────────────────────
  {
    key: 'display/openingResultDisplay.ts#confirmedAwardReading',
    kind: OTHER_AXIS,
    why: '확정 낙찰 금액을 **값**으로 읽어 올린다(위 차이 금액과 같은 관례 — 문면은 등재된 어휘가 만든다)',
  },
  {
    key: 'display/openingResultDisplay.ts#provisionalRankOneReading',
    kind: OTHER_AXIS,
    why: '가(假)1순위 금액·비율을 **값**으로 읽어 올린다. 같은 관례다',
  },

  // ── 프로필 축 ──────────────────────────────────────────────────────────────
  {
    key: 'display/profileDisplay.ts#qualificationStateOf',
    kind: OTHER_AXIS,
    why: '자격 선언 상태 축. 금액·시각·명령 어휘가 아니다',
  },
  {
    key: 'display/profileDisplay.ts#isHeadquartersRegion',
    kind: OTHER_AXIS,
    why: '본사 지역 코드의 타입 가드. 글자를 만들지 않는다',
  },
  {
    key: 'display/profileDisplay.ts#businessDetailsBodyOf',
    kind: OTHER_AXIS,
    why: '입력 → 요청 본문. 서버로 간다',
  },
  { key: 'display/profileDisplay.ts#capacityBodyOf', kind: OTHER_AXIS, why: '입력 → 요청 본문. 서버로 간다' },
  {
    // M15/15C — 사업자번호의 자리 구분(`3-2-5`). 금액 토큰·명령 토큰·시각 원문 어느 쪽도 아니고,
    // 통화 표처럼 어휘를 빌려 오지도 않는다 — 입력받은 숫자에 하이픈만 넣는다.
    key: 'display/profileDisplay.ts#businessRegistrationNumberText',
    kind: OTHER_AXIS,
    why: '사업자번호 축의 자리 구분. 금액·시각·명령 어휘가 아니다',
  },
  {
    key: 'display/profileDisplay.ts#businessRegistrationNumberStateOf',
    kind: OTHER_AXIS,
    why: '값의 유무 → 두 상태. 번호 자체를 글자로 내지 않는다',
  },
  {
    // M15/15C r1 — 적은 값이 받는 꼴인가에 대한 **안내**(판정이 아니다). 고정 문구 하나를 내고
    // 입력값을 되울리지 않는다 — 금액·시각·명령 어휘 어느 쪽도 아니다.
    key: 'display/profileDisplay.ts#businessRegistrationNumberHint',
    kind: OTHER_AXIS,
    why: '사업자번호 입력 안내. 고정 문구이고 입력값을 싣지 않는다',
  },

  {
    // M18/18A — 면허 판정 알약의 **조립자**. 내는 것은 판정 라벨과 **보류 사유의 설명**이고,
    // 이 게이트가 금지하는 셋(금액 토큰·명령 토큰·시각 원문)이 아니다. 값을 받지 않고 판정 값과
    // 사유 값만 받는다(`absenceTextOf` 와 같은 축).
    key: 'display/worksheetDisplay.ts#licenseVerdictDisplayOf',
    kind: OTHER_AXIS,
    why: '면허 판정과 보류 사유의 문면 — 금액 토큰·명령 토큰·시각 원문이 아니다. 금액을 받지 않고 판정·사유 값만 받는다',
  },
  {
    // M14/14D 수정 라운드 1 — 보이는 글자가 있는가(집 안 원시 요소와 같은 `.trim()` 술어).
    key: 'display/caseDisplay.ts#shownText',
    kind: OTHER_AXIS,
    why: '받은 글자를 그대로 내거나 없다고 답하는 술어. 자기 문면을 만들지 않는다',
  },

  // ── 결과 단계 축 ───────────────────────────────────────────────────────────
  { key: 'display/resultDisplay.ts#isResultStage', kind: OTHER_AXIS, why: '결과 단계인가를 참·거짓으로 낸다' },
  {
    // M14/14D — 「아직 없는 자리」의 배지 문면. 분류(`LATER`·`PERMANENT`) → 낱말 하나이고
    // 금액 토큰·명령 토큰·시각 원문이 아니다.
    key: 'display/resultDisplay.ts#pendingBadgeOf',
    kind: OTHER_AXIS,
    why: '빈 자리 분류 → 배지 낱말. 이 게이트가 금지하는 어휘를 그리지 않는다',
  },
  // M18/18B D-7′ — 접힌 요약의 한 줄. **수를 세어 문면에 넣지만 금액도 시각도 아니다**(그 수는
  // 표의 길이다). 이 게이트가 금지하는 셋과 다른 축이다.
  {
    key: 'display/resultDisplay.ts#dataScopeSummaryTextOf',
    kind: OTHER_AXIS,
    why: '아직 지원하지 않는 지표의 수 한 줄 — 금액 토큰·명령 토큰·시각 원문이 아니다',
  },

  // ── 입찰함의 고르기·레일 축(M14/14D) ──────────────────────────────────────
  {
    // M14/14D 수정 라운드 1 — 사이드바 배지가 세는 축. 셸·레일·짝 test 가 같은 자리를 읽는다.
    key: 'display/bidBoxDisplay.ts#openCaseCountOf',
    kind: OTHER_AXIS,
    why: '지금 들여다볼 건의 **수**를 낸다. 글자를 만들지 않는다',
  },
  {
    key: 'display/bidBoxDisplay.ts#isBidBoxSelection',
    kind: OTHER_AXIS,
    why: '바깥 문자열이 고르기인가를 참·거짓으로 낸다. 글자를 만들지 않는다',
  },
  {
    key: 'display/bidBoxDisplay.ts#selectionShows',
    kind: OTHER_AXIS,
    why: '고른 것이 그 상태를 보이는가를 참·거짓으로 낸다. 글자를 만들지 않는다',
  },
  {
    key: 'display/bidBoxDisplay.ts#stateMeaningsOf',
    kind: OTHER_AXIS,
    why: '보이는 상태의 라벨과 뜻을 **상태 표에서** 골라 낸다. 금액 토큰·명령 토큰·시각 원문이 아니다',
  },

  // ── 수집 신선도 축(M17/17C) ────────────────────────────────────────────────
  // 세 함수가 내는 것은 **갈래 이름·낡음 판정·덮인 달력일**이고, 이 게이트가 금지하는 셋(금액
  // 토큰·명령 토큰·시각 원문)이 아니다. 달력일은 이 게이트의 금지 꼴이 아니다 — 렌더 층의
  // 음성 대조가 `'2026-11-18'` 을 **걸리지 않아야 하는 값**으로 지명한다.
  //
  // 같은 모듈의 `listingAsOfTextOf` 는 여기 없다: 그것은 시각을 그리고 씨앗
  // (`instantDisplayOf`)을 지나므로 **폐포가 설명한다**. 그 둘이 한 모듈에 있는 것이 요점이다 —
  // 시각 칸은 씨앗을 지나고 날짜 칸은 지나지 않는다는 사실이 분류로 드러난다.
  {
    key: 'display/freshnessDisplay.ts#branchFreshnessTextOf',
    kind: OTHER_AXIS,
    why: '수집 갈래 한 줄 — 이름·판정 라벨과 **덮인 달력일**을 낸다. 금액 토큰·명령 토큰·시각 원문이 아니다',
  },
  {
    key: 'display/freshnessDisplay.ts#suggestionsEmptyDisplayOf',
    kind: OTHER_AXIS,
    why: '빈 제안의 상태 축 — 상태 표의 문면과 덮인 달력일을 낸다(`noticeStatusDisplayOf` 와 같은 축)',
  },
  {
    key: 'display/freshnessDisplay.ts#noticeBranchOf',
    kind: OTHER_AXIS,
    why: '응답에서 공고 갈래 한 줄을 고른다. 글자를 만들지 않는다',
  },
  // M18/18B D-2′ — 형제 하나. **씨앗으로 올리지 않는다**(계약 갱신 ① 의 「넘기지 않는 것」):
  // 올리면 신선도 줄을 그리는 카드 전수가 「원문 0」 의무의 대상이 되고 모집단이 화면 셋으로
  // 는다. 그 줄이 덮인 **달력일**을 원값으로 싣는 사실은 알려진 제한에 적는다.
  {
    key: 'display/freshnessDisplay.ts#openingBranchOf',
    kind: OTHER_AXIS,
    why: '응답에서 개찰 결과 수집 갈래 한 줄을 고른다. 글자를 만들지 않는다',
  },

  // ── 표 조회의 틀 ───────────────────────────────────────────────────────────
  {
    key: 'display/stateDisplay.ts#displayOf',
    kind: OTHER_AXIS,
    why: '어느 표든 받는 조회의 **틀**이다. 자기 글자를 만들지 않고 물린 표의 문면을 그대로 낸다',
  },
  {
    key: 'display/stateDisplay.ts#displayOrUnknown',
    kind: OTHER_AXIS,
    why: '위 틀 + 표 밖 값의 보이는 폴백. **그 폴백은 서버가 준 코드를 그대로 보인다**(배포 비틀림을 조용한 빈칸으로 만들지 않으려는 설계) — 금액 표를 물리면 그 자리에 토큰 원문이 설 수 있고, 오늘 DOM fixture 는 그 분기를 그리지 않는다. 그 축은 신설 OPEN 으로 등재했다',
  },
  {
    key: 'display/stateDisplay.ts#unknownStateDisplay',
    kind: OTHER_AXIS,
    why: '위 폴백의 문면을 만드는 자리. 같은 등재를 가리킨다',
  },
  {
    // M18/18R-2 — 알약에 보이는 글자(사후 리뷰 L-16). 표지와 라벨을 **한 자리에서** 이어 붙이고,
    // 낭독에 쓰는 이름은 라벨 하나다(표지가 접근 가능한 이름에 섞이지 않게).
    key: 'display/stateDisplay.ts#pillTextOf',
    kind: OTHER_AXIS,
    why: '표의 표지와 라벨을 이어 붙인다. 글자는 그 표에서 오고 이 함수가 짓지 않는다',
  },
];
