import { expect, test, type Page } from '@playwright/test';

import {
  notificationItemTestId,
  type NotificationTestIdParts,
} from '../../src/display/notificationDisplay';

import {
  ABSENT,
  AMOUNT_CURRENCY_LABEL,
  assertOnlyAllowedOperations,
  CASE_STATE_LABEL,
  CASE_TAB_LABEL,
  CHECKPOINT_LABEL,
  driveToRecorded,
  expectedKstText,
  isBidCaseListRead,
  journeyContext,
  localDateTimeInput,
  readsAfterWrite,
  signIn,
  watchRequests,
  type BidCaseRow,
} from './shared';

/**
 * 여정 ⑤ 의 e2e(D-7E3a-9) — 「제출함」 기록된 건을 **결과가 확정될 때까지** 밀고, 화면 E 가
 * 보이는 값이 **같은 실행의 API 응답**과 같은지 본다.
 *
 * **자기 공고를 쓴다**(`SYN-7E3-RESULT`): 결과 단계 전이는 되돌릴 수 없어(착수 실측 — `WON`
 * 에서 `await-opening`·`skip` 둘 다 409) 남의 여정의 건을 밀면 그 출발 단언이 영구히 깨진다.
 * 순서 독립은 되돌림이 아니라 **격리**로 선다.
 *
 * **알림함에는 항목이 선다**(M7/7C③-b · D-7C3B-10): 트리거 배선이 들어와 근거 확인과 결과
 * 전이가 알림함에 기록된다. 우회 fixture 로 항목을 심지 않는 규율은 그대로이고, 항목은 **여정이
 * 실제로 한 일**에서 온다 — 그래서 여기서 재는 것은 「화면이 보이는 것이 같은 실행의 서버 응답과
 * 같은가」다(개수도 종류도 응답에서 온다).
 *
 * **알림함 test 는 이 파일의 여정 ⑤ 에 기댄다 — 순서 독립이 아니다**(v L-1 정정). 그 선행이
 * 이 공고(`SYN-7E3-RESULT`)에 종류 셋을 세우고, 알림함 test 가 그 셋을 센다. 같은 파일 안의
 * 두 test 는 Playwright 가 선언 순서로 돌리므로 **이 파일 안에서는** 결정적이다. 앞 판의 머리글은
 * 「순서 독립」을 말했는데 그것은 사실이 아니었다 — 다른 spec 과의 독립은 여전히 유지된다
 * (이 공고는 이 파일 전용이고, 다른 종류·다른 공고의 항목이 섞여 있어도 단언이 흔들리지 않는다).
 */

const NOTICE = 'SYN-7E3-RESULT';

/**
 * 결과 조회 응답에서 **이 여정이 대조하는 칸만** 적는다(M7/7E-3b). 칸 전수는 vitest 가
 * `satisfies` 로 잠그고, 여기서 재는 것은 「DOM 이 **같은 실행의 응답**과 같은가」다.
 */
interface MyBidResultsBody {
  readonly cases: readonly {
    readonly caseId: number;
    readonly submittedAmountWon: number;
    readonly submittedAmountCurrency: string;
    readonly submittedAmountVatTreatment: string;
    readonly submittedAmountOrigin: string;
    readonly reconciledOutcome: string;
    readonly reconciliationBlocker: string | null;
    readonly outcomeAgreement: string;
    readonly gapState: string;
  }[];
  readonly aggregate: {
    readonly sampleSize: number;
    readonly recordedRateState: string;
    readonly recordedAwardRate: string | null;
    readonly recordedWonCount: number;
    readonly recordedDenominator: number;
    readonly reconciledRateState: string;
    readonly reconciledAwardRate: string | null;
    readonly reconciliationBlockers: readonly string[];
  };
}

/**
 * 계약 토큰 → 화면 문면. **화면의 표를 import 하지 않는다**(`CASE_TAB_LABEL` 과 같은 사유) —
 * 같은 출처에서 양쪽을 끌어오면 표가 틀려도 대조가 초록이다.
 */
const RECONCILED_OUTCOME_LABEL: Readonly<Record<string, string>> = {
  WON: '낙찰(자동 대조)',
  LOST: '패찰(자동 대조)',
  FAILED_BID: '유찰',
  REBID: '재입찰',
  UNDECIDABLE: '아직 판정 못 함',
};
const BLOCKER_LABEL: Readonly<Record<string, string>> = {
  NOTICE_ABSENT: '공고를 모름',
  NOT_OPENED_YET: '아직 개찰 전',
  NOT_COLLECTED: '개찰 자료 없음',
  OBSERVED_NOT_PROMOTED: '원문만 적재됨',
  PROGRESS_UNRECOGNIZED: '진행구분 미등재',
  PROGRESS_ABSENT: '진행구분 없음',
  OPERATOR_NAME_NOT_DECLARED: '내 상호 입력 전',
  OPERATOR_NAME_NORMALIZES_TO_EMPTY: '내 상호에 이름 없음',
  WINNER_NAME_NOT_PUBLISHED: '낙찰자 상호 미공개',
  WINNER_NAME_NORMALIZES_TO_EMPTY: '낙찰자 상호에 이름 없음',
};
const AGREEMENT_LABEL: Readonly<Record<string, string>> = {
  AGREE: '내 기록과 같음',
  DISAGREE: '내 기록과 다름',
  NOT_COMPARABLE: '견줄 수 없음',
};
const GAP_STATE_LABEL: Readonly<Record<string, string>> = {
  COMPUTED: '차이 있음',
  AWARD_ABSENT: '확정 낙찰가가 없어 뺄 수 없음',
};
const ORIGIN_LABEL: Readonly<Record<string, string>> = {
  OPERATOR_ENTERED: '직접 입력',
  PRICE_MENU: '추천 메뉴에서 고름',
};
const VAT_LABEL: Readonly<Record<string, string>> = {
  INCLUSIVE: '부가세 포함',
  EXCLUSIVE: '부가세 별도',
  UNKNOWN: '과세 구분 모름',
};
const RATE_STATE_LABEL: Readonly<Record<string, string>> = {
  MEASURED: '잰 값',
  ABSENT_NO_RECORDED_BIDS: '셀 것이 없음',
  ABSENT_NO_DECIDED_CASES: '분모에 드는 건이 없음',
};

/**
 * 개찰 결과 상태 아홉의 문면(M9/opening-harness). **`BLOCKER_LABEL` 과 합치지 않는다**: 그것은
 * 대사 판정 불가 사유의 어휘(열)이고 이것은 개찰 결과 상태의 어휘(아홉)다 — 오늘 문면이 겹치는
 * 여섯이 있을 뿐이고, 한 표로 접으면 두 계약이 갈리는 날 그 사실이 가려진다.
 */
const OPENING_STATE_LABEL: Readonly<Record<string, string>> = {
  NOTICE_ABSENT: '공고를 모름',
  NOT_OPENED_YET: '아직 개찰 전',
  NOT_COLLECTED: '개찰 자료 없음',
  OBSERVED_NOT_PROMOTED: '원문만 적재됨',
  OPENED: '개찰 완료',
  FAILED_BID: '유찰',
  REBID: '재입찰',
  PROGRESS_UNRECOGNIZED: '진행구분 미등재',
  PROGRESS_ABSENT: '진행구분 없음',
};
const PROVISIONAL_STATE_LABEL: Readonly<Record<string, string>> = {
  NOT_OBSERVED: '투찰 행 미관측',
  RANK_MISSING: '순위 1 없음',
  RANK_DUPLICATED: '순위 1이 여럿',
  DETERMINED: '잠정 1위 확인',
};

/** 개찰 결과 조회에서 **이 여정이 대조하는 칸만** — 칸 전수는 vitest 가 `satisfies` 로 잠근다. */
interface OpeningResultBody {
  readonly state: string;
  readonly provisionalRankOneState: string;
  readonly provisionalRankOneBidAmountWon: number | null;
  readonly provisionalRankOneBidAmountCurrency: string | null;
  readonly provisionalRankOneBidAmountVatTreatment: string | null;
}

/** 자릿점·통화를 걷고 **숫자만** 남긴다 — spec 이 화면의 서식 함수를 복제하지 않으려는 것이다. */
function digitsOf(text: string): string {
  return text.replace(/[^\d-]/gu, '');
}

/**
 * 결과 단계의 전이 하나 — **화면 D 에서** 보낸다(E 는 읽기 화면이라 전이를 내지 않는다).
 *
 * **전역 탐색으로 들어가므로 탭을 먼저 고른다**: 그 입구는 어느 건을 보러 가는지 모르고, D 는
 * 고른 탭의 건만 그린다(그것이 탭의 뜻이다). 화면 E 의 「다음 행동」 링크는 **그 건의 탭을
 * 싣고**(r1 M-2) 그 착지는 위 여정이 탭을 고르지 않고 단언한다 — 둘은 다른 입구다.
 */
async function transitionInBidBox(
  page: Page,
  caseId: number,
  fromState: string,
  button: RegExp,
  fill: (card: ReturnType<Page['getByTestId']>) => Promise<void>,
  urlPart: string,
): Promise<BidCaseRow> {
  // 이 전이가 낳는 건 목록 다시 읽기를 **떠나기 전에 거둔다** — 거두지 않으면 부르는 쪽의
  // 「내가 연 화면의 응답」 포착이 **이 함수가 낳은 늦은 응답**을 집는다(아래 「거둔다」 자리).
  const caseListReads = readsAfterWrite(page, isBidCaseListRead);
  // **성공 경로에만 두지 않는다**(cr LOW) — 앞의 단언이 던져도 `request` 청취자를 걷는다.
  try {
    return await transition();
  } finally {
    caseListReads.stop();
  }

  async function transition(): Promise<BidCaseRow> {
    // **탐색 landmark 안에서 고른다**(M14/14A). 사이드바의 입찰함 자리가 **개수 배지**를 달면서
    // 그 링크의 접근 이름이 「내 입찰함 <수>」가 됐다 — 축어 이름으로 고르던 앞 판은 배지가 서는
    // 순간 아무것도 집지 못한다(실측: 이 자리에서 timeout). 알림함 자리가 이미 쓰던 꼴을 따른다.
    await page.getByRole('navigation', { name: '화면' }).getByRole('link', { name: '입찰함' }).click();
    await expect(page.getByTestId('screen-bid-box')).toBeVisible();

    const tab = CASE_TAB_LABEL[fromState];
    expect(tab, `상태 ${fromState} 의 탭 문면이 표에 없다`).toBeDefined();
    await page.getByRole('tab', { name: new RegExp(tab!, 'u') }).click();

    // 카드는 **자기 건으로 좁힌다** — 한 하네스를 공유하므로 같은 탭에 남의 건이 앉아 있다.
    const card = page.getByTestId(`bid-case-${caseId}`);
    await expect(card).toBeVisible();
    await card.scrollIntoViewIfNeeded();
    await card.getByRole('button', { name: button }).click();
    await fill(card);

    // **내가 부른 응답을 집는다**(7E-2b r3 교훈): 경로만 보면 앞 화면 전환의 늦은 응답이 걸린다.
    const sent = caseListReads.afterWrite(
      (one) => one.method() === 'POST' && one.url().includes(`/api/bid-cases/${caseId}/${urlPart}`),
      `${urlPart} 전이`,
    );
    await card.getByRole('button', { name: '보내기' }).click();
    const response = await sent.write;
    // **거둔다** — 화면 D 가 이 전이 뒤에 건 목록을 다시 읽는다(`invalidateQueries`). 그 응답을
    // 여기서 기다려야 뒤의 「확정 뒤 화면 E」 포착이 **화면 E 의** 응답을 집는다.
    await sent.read;
    return (await response.json()) as BidCaseRow;
  }
}

test('여정 ⑤ — 제출함 → 개찰 대기 → 개찰 → 심사 → 확정, 그리고 화면 E 가 그것을 보인다', async ({
  page,
}) => {
  const watched = watchRequests(page);
  await signIn(page);

  const recorded = await driveToRecorded(page, NOTICE);
  /**
   * **조건부 skip 을 두지 않는다**(v H-1 · CR H-1). `driveToRecorded` 가 `null` 을 내는 경우는
   * 그 공고의 건이 `WATCHING` 이 아닐 때 하나뿐이고, 하네스는 **실행마다 볼륨 없는 새 Postgres**
   * 를 띄우며(`docker run --rm`) 설정이 `reuseExistingServer: false` · `retries: 0` 이다 —
   * 정상 실행에서 그 조건은 설 수 없다. 그래서 `null` 은 「지역 재실행」이 아니라 **회귀나 오염**
   * 이고, skip 으로 받으면 여정 ⑤ 의 단언이 **전부 사라진 채 CI 가 초록**이다(verifier 재현:
   * 오염 spec 을 앞에 두면 `1 skipped · 2 passed · exit 0`).
   */
  expect(
    recorded,
    '여정 ⑤ 의 건이 WATCHING 에서 출발하지 않았다 — 하네스는 실행마다 버릴 DB 이므로 회귀나 오염이다',
  ).not.toBeNull();
  expect(recorded!.state).toBe('BID_RECORDED');
  const caseId = recorded!.caseId;

  // ── 결과 단계를 끝까지 민다(전이는 전부 화면 D) ────────────────────────────
  const awaiting = await transitionInBidBox(
    page,
    caseId,
    recorded!.state,
    /개찰 대기로/u,
    async (card) => card.getByLabel('개찰 일시').fill(localDateTimeInput(3)),
    'await-opening',
  );
  expect(awaiting.state).toBe('AWAITING_OPENING');
  expect(awaiting.nextCheckpointKind, '그 시각이 다음 확인 시점이 된다(계약)').toBe('OPENING');

  const opened = await transitionInBidBox(
    page,
    caseId,
    awaiting.state,
    /개찰 결과 기록/u,
    async (card) => card.getByRole('radio', { name: CASE_STATE_LABEL.OPENED_PROVISIONAL_FIRST! }).check(),
    'opening',
  );
  expect(opened.state).toBe('OPENED_PROVISIONAL_FIRST');

  // ── 화면 E 가 **잠정 1위 단계**를 보인다 ───────────────────────────────────
  //
  // 목록 응답을 **내가 연 화면의 것으로** 집는다(7E-2b r3 교훈). 그 근거는
  // `transitionInBidBox` 가 자기 전이의 다시 읽기를 **거두고 돌아온다**는 것이다 — 그래서 이
  // 포착이 걸 수 있는 진행 중인 건 목록 읽기가 없다.
  const listed = page.waitForResponse(
    (one) => one.url().includes('/api/bid-cases?') && one.request().method() === 'GET' && one.status() === 200,
  );
  const openingRead = page.waitForResponse(
    (one) =>
      one.url().includes('/api/opening-results') &&
      new URL(one.url()).searchParams.get('noticeNumber') === NOTICE &&
      one.status() === 200,
  );
  await page.getByRole('link', { name: '결과', exact: true }).click();
  await expect(page.getByTestId('screen-results')).toBeVisible();

  const rows = (await (await listed).json()) as BidCaseRow[];
  const mine = rows.find((row) => row.caseId === caseId)!;
  expect(mine.state, '화면이 읽은 목록에 내 건이 그 상태로 있다').toBe('OPENED_PROVISIONAL_FIRST');
  /**
   * **출처를 둘로 둔다**(r1 OQ-2). 이 목록 대기는 경로·상태만 보므로 직전 화면 D 의 무효화
   * 재조회를 집을 수 있다(같은 query key). 술어를 「이 클릭 뒤에 뜬 요청」으로 조이면 react-query
   * 의 중복 제거 때문에 **E 가 새 요청을 내지 않는 실행에서 영영 기다린다** — 조이는 쪽이 흔들린다.
   * 대신 전이 응답(`opened`)과 **같은 값인지**를 함께 단언한다: 어느 응답을 집었든 그 둘이
   * 어긋나면 붉다.
   */
  expect(mine.state, '목록과 전이 응답이 어긋난다').toBe(opened.state);
  expect(mine.nextCheckpointKind).toBe(opened.nextCheckpointKind);
  expect(mine.caseVersion).toBe(opened.caseVersion);

  const card = page.getByTestId(`result-case-${caseId}`);
  await expect(card).toBeVisible();
  await expect(card.getByTestId(`result-state-${caseId}`)).toHaveText(
    CASE_STATE_LABEL[mine.state] ?? mine.state,
  );
  // 「없음」은 **답**이다 — 잠정 1위 단계의 다음 확인 시점이 그것이다(착수 실측).
  await expect(card.getByTestId(`result-checkpoint-kind-${caseId}`)).toHaveText(
    CHECKPOINT_LABEL[mine.nextCheckpointKind] ?? mine.nextCheckpointKind,
  );
  if (mine.nextCheckpointAt === null) {
    await expect(card.getByTestId(`result-checkpoint-at-${caseId}`)).toHaveText(ABSENT);
  } else {
    // M9 D-1 — 같은 자리의 두 축(보이는 KST 표기 · 기계 가독 원문).
    const at = card.getByTestId(`result-checkpoint-at-${caseId}`);
    await expect(at).toHaveText(expectedKstText(mine.nextCheckpointAt));
    await expect(at).toHaveAttribute('datetime', mine.nextCheckpointAt);
  }

  // 개찰 결과 칸 — **같은 실행의 응답과 대조**한다. M9/opening-harness 부터 하네스가 개찰 축을
  // 수집·승격하므로 이 건의 답은 **확정 갈래**(`OPENED`)다 — 앞 판은 그 사슬이 없어
  // `NOT_OPENED_YET` 에서 멈췄다(D-7E3a-7 의 후속). 기대값을 여기 적지 않고 **하네스의
  // 설계표**에서 읽는다: 적으면 설계와 기대가 사본 둘이 되고 한쪽만 고쳐진다.
  const openingBody = (await (await openingRead).json()) as OpeningResultBody;
  const designed = journeyContext().openingAxis.find((one) => one.noticeNumber === NOTICE);
  expect(designed, `하네스 설계표에 ${NOTICE} 가 없다 — 여정 ⑤ 의 건이 설계 밖이다`).toBeDefined();
  expect(openingBody.state, `설계: ${designed?.why}`).toBe(designed?.expectedOpeningState);
  await expect(card.getByTestId(`opening-state-${caseId}`)).toContainText(
    OPENING_STATE_LABEL[openingBody.state]!,
  );

  // 건 상태(**운영자 기록**)와 개찰 결과 축(**수집**)은 다른 칸이다 — 개찰 축이 선 뒤에도 그 둘이
  // 한 값으로 접히지 않는다.
  //
  // 확정 낙찰금액은 여전히 **부재**다: 그 축(낙찰 목록)은 출하 수집 배선에 오퍼레이션이 없어
  // 하네스가 세울 수 없다(알려진 제한). 그 사실을 단언으로 못박는다 — 「개찰 축을 세우면 확정
  // 낙찰가도 온다」는 오해가 여기서 멈춘다.
  await expect(card.getByTestId(`confirmed-award-${caseId}`)).toHaveText(ABSENT);

  /**
   * 잠정 1위 축도 **설계가 못박는다**(cr MEDIUM-1). 앞 판은 이 축을 화면이 그린 **같은 응답에서
   * 읽어** 대조해서, 개찰완료 상세 축이 아예 수집되지 않는 회귀(→ `NOT_OBSERVED` · 금액 null)가
   * 초록으로 지났다 — 그 단언이 잡는 것은 화면↔API 불일치뿐이었다.
   *
   * 「상세 축은 연령 게이트 뒤에만 불려 공고마다 갈린다」가 그 선택의 근거였는데 **출하 코드에서
   * 성립하지 않는다**: 표본틀이 앵커를 `NotCarriedByFrame` 하나로만 지어 기준 시각이 늘 null 이고
   * 게이트가 구조적으로 무력이다(cr 실측). 그래서 이 축은 결정적이고 설계가 선언할 수 있다.
   */
  expect(openingBody.provisionalRankOneState, `설계: ${designed?.why}`).toBe(
    designed?.expectedProvisionalState,
  );
  await expect(card.getByTestId(`provisional-state-${caseId}`)).toContainText(
    PROVISIONAL_STATE_LABEL[openingBody.provisionalRankOneState]!,
  );

  /**
   * 금액 축은 **세 갈래**다(cr MEDIUM-2) — 금액이 있는데 통화·과세 중 하나가 null 이면 화면은
   * `INCOMPLETE` 로 숫자를 **그리지 않는다**. 그때 자릿수 비교만 두면 `expected "…" received ""`
   * 로 붉어져 **원인이 다른 칸의 부재임을 숨긴다**.
   *
   * 그래서 「세 칸이 **함께 움직인다**」를 먼저 이름 붙여 단언한다. 그것이 계약의 성질이기도 하다 —
   * 셋이 한 금액 값에서 직렬화되므로(출하 조립 실측) 「금액만 있고 통화가 없다」는 구조적으로 서지
   * 않는다. 그 불변이 깨지는 회귀를 이 단언이 **그 이름으로** 잡는다.
   */
  const money = [
    ['금액', openingBody.provisionalRankOneBidAmountWon],
    ['통화', openingBody.provisionalRankOneBidAmountCurrency],
    ['과세', openingBody.provisionalRankOneBidAmountVatTreatment],
  ] as const;
  const filled = money.filter(([, value]) => value !== null && value !== undefined);
  expect(
    [0, money.length],
    `잠정 1위 금액 세 칸이 함께 움직이지 않았다(채워진 칸: ${filled
      .map(([name]) => name)
      .join('·')}) — 그때 화면은 INCOMPLETE 로 숫자를 그리지 않는다`,
  ).toContain(filled.length);

  const provisional = card.getByTestId(`provisional-award-${caseId}`);
  if (filled.length === 0) {
    await expect(provisional).toHaveText(ABSENT);
  } else {
    expect(digitsOf(await provisional.innerText())).toBe(
      String(openingBody.provisionalRankOneBidAmountWon),
    );
    // 통화·과세는 **표의 문면**으로 선다(원문 토큰이 아니다 — 같은 파일의 제출 금액과 같은 규율).
    await expect(provisional).toContainText(
      AMOUNT_CURRENCY_LABEL[openingBody.provisionalRankOneBidAmountCurrency!]!,
    );
    await expect(provisional).toContainText(
      VAT_LABEL[openingBody.provisionalRankOneBidAmountVatTreatment!]!,
    );
  }

  // E 는 읽기 화면이다 — 전이 버튼이 **없다**(D-7E3a-8).
  await expect(card.getByRole('button', { name: /기록|대기로|심사/u })).toHaveCount(0);

  /**
   * **「다음 행동」 링크가 그 건이 보이는 자리로 보낸다**(r1 M-2 · D-7E3a-8). 탭을 **고르지
   * 않고** 착지해서 바로 보이는지를 잰다 — 앞 판은 맨 `/bids` 라 첫 탭(관심)이 열렸고 결과
   * 단계 건은 DOM 에 없었다. 이 단언이 그 자리를 지킨다.
   */
  await card.getByRole('link', { name: /입찰함/u }).click();
  await expect(page.getByTestId('screen-bid-box')).toBeVisible();
  await expect(
    page.getByTestId(`bid-case-${caseId}`),
    'E 의 링크가 그 건이 보이지 않는 탭으로 보냈다',
  ).toBeVisible();
  await expect(page.getByRole('tab', { selected: true })).toContainText(CASE_TAB_LABEL[opened.state]!);

  // ── 심사 → 확정 ───────────────────────────────────────────────────────────
  const review = await transitionInBidBox(
    page,
    caseId,
    opened.state,
    /적격심사 중으로/u,
    async (one) => one.getByLabel('서류 기한').fill(localDateTimeInput(5)),
    'qualification-review',
  );
  expect(review.state).toBe('UNDER_QUALIFICATION_REVIEW');
  expect(review.nextCheckpointKind, '서류 기한이 다음 확인 시점이 된다').toBe('DOCUMENT_DUE');

  const decided = await transitionInBidBox(
    page,
    caseId,
    review.state,
    /결과 기록/u,
    async (one) => one.getByRole('radio', { name: CASE_STATE_LABEL.WON! }).check(),
    'outcome',
  );
  expect(decided.state).toBe('WON');

  // 확정 뒤 화면 E — 상태와 「없음」이 그 응답의 값이다. 확정 전이가 낳은 건 목록 다시 읽기는
  // `transitionInBidBox` 가 거뒀으므로 이 포착은 **이 클릭이 낳은** 응답을 집는다.
  const relisted = page.waitForResponse(
    (one) => one.url().includes('/api/bid-cases?') && one.request().method() === 'GET' && one.status() === 200,
  );
  /**
   * 대사·집계의 출처(M7/7E-3b). 이 화면은 질의가 **신선도 0** 이라 들를 때마다 다시 부른다 —
   * 이 클릭이 낳는 응답을 집는다. 앞 방문의 응답은 이미 끝났으므로 여기 걸리지 않는다.
   */
  const resultsRead = page.waitForResponse(
    (one) =>
      one.url().includes('/api/bid-results') && one.request().method() === 'GET' && one.status() === 200,
  );
  await page.getByRole('link', { name: '결과', exact: true }).click();
  const finalRows = (await (await relisted).json()) as BidCaseRow[];
  const settled = finalRows.find((row) => row.caseId === caseId)!;
  expect(settled.state).toBe('WON');

  const finalCard = page.getByTestId(`result-case-${caseId}`);
  await expect(finalCard.getByTestId(`result-state-${caseId}`)).toHaveText(
    CASE_STATE_LABEL[settled.state] ?? settled.state,
  );
  await expect(finalCard.getByTestId(`result-checkpoint-kind-${caseId}`)).toHaveText(
    CHECKPOINT_LABEL.NONE!,
  );

  // ── 대사 절 — DOM 이 **같은 실행의 결과 조회 응답**과 같다(D-7E3b-4) ───────
  const results = (await (await resultsRead).json()) as MyBidResultsBody;
  const mineResult = results.cases.find((one) => one.caseId === caseId);
  expect(mineResult, '결과 조회에 여정 ⑤ 의 건이 없다 — 투찰 기록이 있는 건은 여기 선다').toBeDefined();

  // 금액은 **숫자만** 맞대되 **정확히 같아야** 한다(v r1 L-8) — `toContain` 이면 앞뒤에 숫자가
  // 더 붙어도 지나간다(자릿점을 걷은 뒤라 부분 일치가 쉽게 성립한다).
  expect(digitsOf(await finalCard.getByTestId(`submitted-amount-${caseId}`).innerText())).toBe(
    String(mineResult!.submittedAmountWon),
  );
  // 통화도 **표의 문면**이다(r1 H-1) — 앞 판은 이 자리가 응답의 원문 코드를 단언해서, 화면이
  // 그 코드를 그리는 것을 **잠그고** 있었다. 문면이 있는 것과 원문이 없는 것을 둘 다 잰다.
  const currencyLabel = AMOUNT_CURRENCY_LABEL[mineResult!.submittedAmountCurrency];
  expect(currencyLabel, `통화 ${mineResult!.submittedAmountCurrency} 의 문면이 라벨 표에 없다`).toBeDefined();
  await expect(finalCard.getByTestId(`submitted-amount-${caseId}`)).toContainText(currencyLabel!);
  await expect(finalCard.getByTestId(`submitted-amount-${caseId}`)).not.toContainText(
    mineResult!.submittedAmountCurrency,
  );
  // 과세는 **표의 문면**으로 선다(r1 CR M-1) — 원문 토큰이 아니다.
  await expect(finalCard.getByTestId(`submitted-amount-${caseId}`)).toContainText(
    VAT_LABEL[mineResult!.submittedAmountVatTreatment]!,
  );

  // 「고른 안」은 빈칸이 아니라 **출처 상태**다(오늘의 답은 「직접 입력」 — 메뉴가 출하 경로에 없다).
  await expect(finalCard.getByTestId(`chosen-option-${caseId}`)).toContainText(
    ORIGIN_LABEL[mineResult!.submittedAmountOrigin]!,
  );
  await expect(finalCard.getByTestId(`award-gap-${caseId}`)).toContainText(
    GAP_STATE_LABEL[mineResult!.gapState]!,
  );

  /**
   * **판정 불가는 패찰이 아니다.** 운영자는 방금 「낙찰」을 적었는데 대사 축은 아직 판정을 내지
   * 못한다 — 하네스가 개찰 축을 수집하지 않기 때문이다(착수 실측). 두 축이 **다른 칸**으로
   * 서 있는 것이 이 단언의 요점이다.
   */
  await expect(finalCard.getByTestId(`reconciled-outcome-${caseId}`)).toHaveText(
    RECONCILED_OUTCOME_LABEL[mineResult!.reconciledOutcome]!,
  );
  expect(mineResult!.reconciliationBlocker, '판정 불가인데 사유가 비었다').not.toBeNull();
  await expect(finalCard.getByTestId(`reconciliation-blocker-${caseId}`)).toHaveText(
    BLOCKER_LABEL[mineResult!.reconciliationBlocker!]!,
  );
  await expect(finalCard.getByTestId(`outcome-agreement-${caseId}`)).toHaveText(
    AGREEMENT_LABEL[mineResult!.outcomeAgreement]!,
  );

  // ── 집계 두 축 ──────────────────────────────────────────────────────────
  //
  // **계수를 못박지 않는다**: 집계는 계정 전역이고 여정 ③④ 도 같은 하네스에 투찰을 기록한다
  // (실행 차례가 바뀌면 수가 달라진다). 내 것인 주장은 ⓐ DOM == 이 응답 ⓑ 분모 ≥ 1 이다.
  const aggregate = page.getByTestId('results-aggregate');
  await expect(aggregate).toBeVisible();
  await expect(aggregate.getByTestId('sample-size')).toHaveText(String(results.aggregate.sampleSize));

  expect(results.aggregate.recordedRateState, '낙찰을 적었으니 운영자 기록 축은 잰 값이다').toBe('MEASURED');
  expect(results.aggregate.recordedWonCount).toBeGreaterThanOrEqual(1);
  expect(results.aggregate.recordedDenominator).toBeGreaterThanOrEqual(1);
  await expect(aggregate.getByTestId('rate-value-recorded')).toHaveText(results.aggregate.recordedAwardRate!);
  await expect(aggregate.getByTestId('rate-won-recorded')).toHaveText(
    String(results.aggregate.recordedWonCount),
  );
  await expect(aggregate.getByTestId('rate-denominator-recorded')).toHaveText(
    String(results.aggregate.recordedDenominator),
  );

  /**
   * 대사 축은 **부재 + 사유**다. 비율 자리를 「없다」로 재는 이유: 문면 대조는 `0` 을 그리는
   * 변이를 지나보낸다(「0」도 문면이다). 사유는 서버가 준 전수를 그대로 편다 — 특정 사유를
   * 전제하지 않는다(하네스는 `NOT_OPENED_YET`, 운영 환경은 다를 수 있다).
   */
  expect(results.aggregate.reconciledAwardRate, '하네스에서 대사 축이 잰 값이 됐다').toBeNull();
  await expect(aggregate.getByTestId('rate-value-reconciled')).toHaveCount(0);
  await expect(aggregate.getByTestId('rate-state-reconciled')).toHaveText(
    RATE_STATE_LABEL[results.aggregate.reconciledRateState]!,
  );
  expect(results.aggregate.reconciliationBlockers.length, '분모 0 인데 사유가 없다').toBeGreaterThanOrEqual(1);
  for (const blocker of results.aggregate.reconciliationBlockers) {
    await expect(aggregate.getByTestId(`blocker-${blocker}`)).toContainText(BLOCKER_LABEL[blocker]!);
  }

  // 집계 어디에도 퍼센트가 없다 — 화면이 비율을 환산하지 않는다(D-7E3b-8).
  await expect(aggregate).not.toContainText('%');

  // 남은 빈 자리가 **입력칸·버튼 없이** 서 있다(D-7E3a-3). 「준비 중」이던 다섯은 위 절이 받았다.
  const pending = page.getByTestId('results-pending');
  await expect(pending).toBeVisible();
  await expect(pending.getByRole('button')).toHaveCount(0);
  await expect(pending.getByRole('textbox')).toHaveCount(0);
  await expect(page.getByTestId('pending-win-rate'), '낙찰률이 아직 빈 자리로 있다').toHaveCount(0);

  expect(watched.outside).toStrictEqual([]);
  expect(watched.unexpectedSameOrigin, '문서·번들 자산 밖의 같은 출처 요청').toStrictEqual([]);
  assertOnlyAllowedOperations(watched.apiPaths);
});

/**
 * 응답 항목을 **손 타입으로** 읽는다 — 이 test 는 wire probe 이고 그 독립성이 요점이다(생성
 * 타입을 쓰면 「문서가 그렇다고 하니 그렇다」가 된다).
 *
 * 신원 칸들은 행 조회가 부르는 함수의 인자 타입(`NotificationTestIdParts`)에서 받는다 — 두 벌이
 * 갈리지 않게 하려는 것이고, **생성 타입을 끌어오지 않으므로** 손 타입의 독립성은 그대로다.
 *
 * **이 칸들은 기록이고 래칫이 아니다**(cr M-1 — 앞 판 문면이 그 반대를 주장했다). TS 타입은
 * 지워지고 `web/e2e/**` 는 `tsconfig` 의 `include`(`src`) 밖이라 타입 검사를 받지 않는다. 칸을
 * 지워도 오류를 낼 층이 없고 `undefined` 가 들어가지도 않는다 — 행 조회가 부르는 함수는 **응답
 * 객체에서 wire 칸 이름을 직접 읽는다**.
 *
 * **남는 위험은 다음 축이 파생값일 때다** — wire 에 같은 이름으로 없는 값이 id 에 들어가면 e2e 가
 * 조용히 아무 행도 못 찾는다(H-1 재발). 그 자리는 `notificationItemTestId` 의 KDoc 이 든다.
 */
type InboxItem = NotificationTestIdParts & { readonly read: boolean };

test('알림함 — 앞선 여정이 실제로 만든 항목을 서버 값 그대로 보인다', async ({ page }) => {
  const watched = watchRequests(page);
  /**
   * 알림 읽기의 장부 — **로그인 앞에** 건다. 셸의 안 읽음 배지는 앱이 뜨는 순간 자기 읽기를
   * 보내므로(어느 화면에서나 서는 값이다), 로그인 뒤에 장부를 걸면 그 한 건을 놓친다(실측).
   */
  const notificationReads: string[] = [];
  page.on('request', (one) => {
    if (one.url().includes('/api/notifications') && one.method() === 'GET') {
      notificationReads.push(one.url());
    }
  });
  await signIn(page);

  /**
   * **내가 연 화면의 응답을 집는다** — 그 응답의 헤더가 알림함 배지의 출처다.
   *
   * M13/13B 로 **셸의 탐색 배지**가 같은 operation 을 쓴다(`X-Unread-Count` 는 그 헤더에만
   * 있다). 그 읽기는 본문을 쓰지 않으므로 `size=1` 로 한 행만 받아 오고, 그래서 느슨한 술어는
   * **그 한 행짜리 응답**을 집었다(실측: 종류 집합이 하나로 줄었다).
   *
   * **가르는 축이 뒤집혔다**(M13/13E — 13B 알려진 제한 10 이 넘긴 자리). 앞 판의 축은 「화면은
   * 쪽 인자를 주지 않는다」였는데, 알림함이 「더 보기」를 얻으면서 화면의 읽기가 **쪽을
   * 명시한다**. 이제 그 **존재**로 가르고, 배지가 쪽을 보내지 않는 것은 아래 음성 단언이 든다 —
   * 둘이 함께 서야 이 술어가 공허하지 않다(한쪽만으로는 두 읽기가 한 꼴로 접혀도 조용하다).
   */
  const listed = page.waitForResponse(
    (one) =>
      one.url().includes('/api/notifications') &&
      one.request().method() === 'GET' &&
      one.status() === 200 &&
      new URL(one.url()).searchParams.get('page') !== null,
  );
  await page.getByRole('navigation', { name: '화면' }).getByRole('link', { name: '알림' }).click();
  await expect(page.getByTestId('screen-inbox')).toBeVisible();

  const response = await listed;
  const items = (await response.json()) as readonly InboxItem[];
  const unreadHeader = response.headers()['x-unread-count'];

  /**
   * **트리거가 실제로 발화한다**(M7/7C③-b). 앞선 여정들이 한 일이 그대로 항목이 된다 —
   * 자격·하한 근거 확인(여정 ③)과 개찰·결과 기록(여정 ⑤)이다. 우회 fixture 로 심은 것이 하나도 없다.
   *
   * **종류의 포함으로 단언한다**(전체 집합이 아니라) — 여정이 늘면 종류가 늘고, 그때 이
   * 단언이 「여정을 더했다」는 이유로 붉어지는 것은 이 자리가 재려는 것이 아니다. 개수의
   * 정합은 아래 DOM ↔ 응답 등식이 진다.
   */
  const kinds = new Set(items.map((one) => one.kind));
  expect(items.length, '트리거가 하나도 발화하지 않았다 — 배선이 끊겼다').toBeGreaterThan(0);
  expect(kinds, '여정 ③ 의 자격·하한 근거 확인이 알림함에 남지 않았다').toContain('BID_PRICE_REQUEST_RECORDED');
  expect(kinds, '여정 ⑤ 의 개찰 기록이 알림함에 남지 않았다').toContain('OPENING_COMPLETED');
  expect(kinds, '여정 ⑤ 의 결과 확정이 알림함에 남지 않았다').toContain('AWARD_DECIDED');

  /**
   * 항목은 **그 건의 공고**를 싣는다 — 눌러서 워크시트로 갈 수 있는 값이다. 이 여정의 공고
   * 하나에 **종류 셋**이 선다: 자격·하한 근거 확인(`driveToRecorded` 가 지나는 길) · 개찰 기록 ·
   * 결과 확정. 중복 억제 키가 **종류를 포함**하므로 셋이 한 항목으로 접히지 않고, 같은 종류를
   * 다시 적었다면 늘지도 않는다 — 그 둘이 이 등식의 뜻이다.
   */
  const mine = items.filter((one) => one.noticeNumber === NOTICE);
  expect(mine.map((one) => one.kind).sort()).toStrictEqual([
    'AWARD_DECIDED',
    'BID_PRICE_REQUEST_RECORDED',
    'OPENING_COMPLETED',
  ]);

  // **빈 얼굴이 아니다** — 양성 표지(행 하나)를 먼저 기다린 뒤 개수를 센다(7E-2b r1 교훈).
  // **알림함 화면 안에서** 찾는다(CR L-6) — 화면 전체 locator 는 셸·다른 화면의 같은 접두를
  // 집을 수 있다(공유 하네스의 알려진 함정).
  const rows = page.getByTestId('screen-inbox').getByTestId(/^notification-/u);
  await expect(rows.first()).toBeVisible();
  await expect(page.getByTestId('inbox-empty')).toHaveCount(0);

  // **개수는 응답에서 온다** — 화면이 센 수가 아니라 서버가 보낸 항목 수와 같아야 한다.
  await expect(rows).toHaveCount(items.length);
  // **testId 를 이 파일이 짓지 않는다**(v H-1). 화면과 **같은 함수**를 부른다 —
  // `getByTestId(string)` 은 정확 일치라, 사본을 두면 화면이 축을 더하는 날 이 조회가 조용히
  // 아무 행도 못 찾는다(이 slice 가 실제로 그렇게 만들었다).
  for (const item of mine) {
    await expect(page.getByTestId(notificationItemTestId(item))).toBeVisible();
  }

  /**
   * 배지는 **헤더에서만** 온다(본문 행을 세지 않는다). 헤더는 **그 계정의 안읽음 전수**이고
   * 본문은 **한 페이지**라, 둘을 같다고 재면 항목이 한 페이지를 넘는 날 이 단언이 거짓으로
   * 붉어진다(v L-2) — 그것은 배지의 결함이 아니라 이 test 의 결함이다. 그래서 등식은 **배지 ↔
   * 헤더** 하나로 두고, 본문과의 관계는 「전수는 페이지 안 안읽음보다 적을 수 없다」로 잰다.
   */
  const unreadOnPage = items.filter((one) => !one.read).length;
  expect(Number(unreadHeader), '안읽음 전수가 이 페이지의 안읽음보다 적다').toBeGreaterThanOrEqual(
    unreadOnPage,
  );
  await expect(page.getByTestId('inbox-unread-badge')).toHaveText(`안읽음 ${unreadHeader}`);

  /**
   * **두 읽기가 실제로 갈려 있다**(M13/13E). 위 포착은 「쪽을 명시한 응답」을 집는데, 그 술어가
   * 뜻을 가지려면 ⓐ 화면의 읽기가 쪽을 보내고 ⓑ 배지의 읽기는 보내지 않아야 한다. 한쪽이라도
   * 0 이면 술어가 공허하거나 두 읽기가 한 꼴로 접힌 것이다.
   */
  const paged = notificationReads.filter((one) => new URL(one).searchParams.get('page') !== null);
  const unpaged = notificationReads.filter((one) => new URL(one).searchParams.get('page') === null);
  expect(paged.length, '화면의 읽기가 쪽을 명시하지 않는다 — 포착 술어가 공허하다').toBeGreaterThan(0);
  expect(unpaged.length, '배지의 읽기가 쪽을 보낸다 — 두 읽기를 가르는 축이 사라졌다').toBeGreaterThan(0);

  // 채널 복제는 빈 자리다(R-4) — 입력칸·버튼을 만들지 않는다.
  const channel = page.getByTestId('pending-notification-channel');
  await expect(channel).toContainText('준비 중');
  await expect(channel.getByRole('button')).toHaveCount(0);
  await expect(channel.getByRole('checkbox')).toHaveCount(0);

  expect(watched.outside).toStrictEqual([]);
  expect(watched.unexpectedSameOrigin).toStrictEqual([]);
  assertOnlyAllowedOperations(watched.apiPaths);
});

/**
 * 개찰 결과 **아홉 갈래의 응답 집합 등식**(M9/opening-harness · `OPEN-7E3A-OPENING-AXIS-HARNESS`).
 *
 * 재는 것은 **화면이 아니라 하네스**다 — 화면의 아홉 갈래 표시는 vitest 가 전수로 잠그고
 * (D-7E3a-7), 여기서는 「하네스가 그 아홉을 **실제로 낳는가**」를 본다. 앞 판의 하네스는 개찰 축을
 * 수집하지 않아 셋만 낼 수 있었고, 그 사실이 산문으로만 적혀 있었다.
 *
 * **등식이 둘로 갈려 있다.** 「설계 집합 == 계약 열거」는 `e2e/harness/opening-axis.test.mjs` 가
 * 로컬에서 잠그고, 이 자리가 「**살아 있는 응답** == 그 설계」를 잠근다. 둘이 함께 서야 「아홉을
 * 낳았다」가 참이다 — 한쪽만으로는 설계를 거짓으로 적는 변이(로컬 초록)나 설계에서 갈래를 지우는
 * 변이(CI 초록)가 지나간다.
 *
 * **화면 경로를 쓰지 않는 이유**: 설계 공고들에는 건(`bid_case`)이 없어 화면 E 에 카드가 서지
 * 않고, 건을 만들면 그 공고들이 다른 여정의 입찰함 단언에 섞인다. 격리를 깨지 않으려고 조회만
 * 보낸다(로그인한 같은 브라우저 맥락의 세션 쿠키를 쓴다).
 */
test('개찰 결과 — 하네스가 설계한 갈래 전수를 **살아 있는 응답으로** 낸다', async ({ page }) => {
  await signIn(page);
  const design = journeyContext().openingAxis;

  const observed: string[] = [];
  for (const one of design) {
    // 차수는 계약이 제로패딩 3자리로 두고 fixture 가 전부 `000` 이다(형식을 어기면 400).
    const response = await page.request.get('/api/opening-results', {
      params: { noticeNumber: one.noticeNumber, noticeRound: '000' },
    });
    expect(response.status(), `${one.noticeNumber} 개찰 결과 조회`).toBe(200);
    const body = (await response.json()) as OpeningResultBody;
    // 공고마다 **설계가 선언한 갈래**와 같은가. 어긋나면 그 공고가 왜 그 갈래인지를 함께 낸다.
    expect(body.state, `${one.noticeNumber} — 설계: ${one.why}`).toBe(one.expectedOpeningState);
    // 잠정 축도 같은 방식으로 — 승격된 공고는 `DETERMINED`, canonical 이 없는 공고는 미관측이다.
    expect(
      body.provisionalRankOneState,
      `${one.noticeNumber} 의 잠정 1위 축 — 설계: ${one.why}`,
    ).toBe(one.expectedProvisionalState);
    observed.push(body.state);
  }

  /**
   * **집합 등식** — 문면 표가 아는 갈래 전수가 실제로 섰다. 비교 대상을 설계표가 아니라 이 파일의
   * 문면 표로 두는 이유: 설계표와 맞대면 **설계에서 갈래를 지우는 변이가 양쪽을 함께 줄여** 등식이
   * 참으로 남는다. 문면 표는 손으로 적은 다른 출처이고, 계약이 열을 더하면 그 표가 먼저 늘어야
   * 위의 문면 단언이 서므로 이 등식이 하네스에게 그 갈래를 요구한다.
   */
  expect(new Set(observed)).toStrictEqual(new Set(Object.keys(OPENING_STATE_LABEL)));
});
