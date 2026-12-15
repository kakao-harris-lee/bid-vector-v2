import { expect, test, type Page } from '@playwright/test';

import { search, signIn, type NoticeRow } from './shared';

/**
 * **공고 사실이 실 스택을 지나 화면에 선다**(M18/18D 화면 걸음 · 계약 D-7 · D-17).
 *
 * **왜 여정인가.** 단위 test 는 이중체가 **그 칸에 무엇을 넣을지 자기가 정한다** — 그래서 수집이
 * 상류의 그 칸을 실제로 읽는지, 저장과 응답이 그 값을 **글자까지** 나르는지는 재지 못한다. 이
 * 여정은 fake 나라장터의 원문 칸에서 출발해 화면의 글자까지 한 줄로 잇고, 기대값을 **그 응답
 * 자신**에서 가져온다(화면과 같은 조립 경로를 타지 않는다).
 *
 * **세 상태를 자기 fixture 로 돈다**(공유 locator 금지 · 자기 공고번호를 못박는다):
 *
 *  · `SYN-18D-FACTS-FULL` — 다섯 칸이 다 실린 건. 카드의 현장 지역 · 요약의 값 · 링크의 주소가
 *    서버가 준 값과 같다.
 *  · `SYN-18D-FACTS-NO-URL` — 원문 주소만 없는 건. 링크 요소 0 과 사유 줄.
 *  · `SYN-7E1-FLOOR-USABLE` — 아직 받지 못한 건(다섯 칸이 비어 있다). 조립 링크 그대로와
 *    「아직 받지 못했습니다」 줄.
 *
 * **더한 항목이 남의 여정을 움직이지 않는다**(D-17 의 요구 · 착수 전에 쟀다): 어느 여정도 공고
 * 카드의 **수**나 **차례**에 기대지 않고 각자 자기 공고번호를 못박으며, 하네스의 수집 확인은
 * 공고 건수가 아니라 **응답한 오퍼레이션 종수**를 센다.
 */
const FULL = 'SYN-18D-FACTS-FULL';
const NO_URL = 'SYN-18D-FACTS-NO-URL';
const NOT_RECEIVED = 'SYN-7E1-FLOOR-USABLE';

async function rowOf(page: Page, number: string): Promise<NoticeRow> {
  const rows = await search(page, number);
  const row = rows.find((one) => one.noticeNumber === number);
  if (row === undefined) {
    throw new Error(`합성 공고 ${number} 가 검색에 없다 — fixture 와 수집을 보라`);
  }
  return row;
}

async function openWorksheet(page: Page, number: string): Promise<void> {
  const card = page.getByTestId(`notice-card-${number}`);
  await expect(card).toBeVisible();
  await card.getByTestId('notice-title').click();
  await expect(page.getByTestId('screen-worksheet')).toBeVisible();
}

test('다섯 칸이 다 실린 공고 — 카드와 요약과 링크가 서버가 준 값과 같다', async ({ page }) => {
  await signIn(page);

  const row = await rowOf(page, FULL);

  // 전제가 공허하지 않은지 먼저 — 응답이 그 값을 실제로 실었다.
  expect(row.noticeFactsState, '수집이 이 공고의 사실을 받지 못했다').toBe('OBSERVED');
  expect(row.constructionSiteRegion, '현장 지역이 응답에 없다').not.toBeNull();
  expect(row.noticeDetailUrl, '원문 주소가 응답에 없다').not.toBeNull();

  const card = page.getByTestId(`notice-card-${FULL}`);
  await expect(card.getByTestId('notice-site-region')).toHaveText(
    new RegExp(row.constructionSiteRegion!.replace(/[.*+?^${}()|[\]\\]/gu, '\\$&')),
  );

  await openWorksheet(page, FULL);
  const summary = page.getByTestId('worksheet-notice-summary');

  await expect(summary.getByTestId('notice-summary-award-method')).toHaveText(row.awardMethodName!);
  await expect(summary.getByTestId('notice-summary-briefing-place')).toHaveText(row.briefingPlace!);
  // 주소는 **글자까지** 같다 — 화면이 고치거나 덧붙이지 않는다.
  await expect(summary.getByTestId('notice-summary-link')).toHaveAttribute('href', row.noticeDetailUrl!);
  await expect(summary.getByTestId('notice-summary-link-absent')).toHaveCount(0);
  // 이동 카드도 **같은 한 자리**를 쓴다(두 자리가 각자 판정하지 않는다).
  await expect(page.getByTestId('koneps-deeplink')).toHaveAttribute('href', row.noticeDetailUrl!);
});

test('원문 주소만 없는 공고 — 링크 요소가 0 이고 사유 줄이 선다', async ({ page }) => {
  await signIn(page);

  const row = await rowOf(page, NO_URL);

  expect(row.noticeFactsState, '수집이 이 공고의 사실을 받지 못했다').toBe('OBSERVED');
  expect(row.noticeDetailUrl, '주소가 비어 있어야 하는 건인데 실렸다').toBeNull();
  // **양성 축** — 다른 칸은 실렸다(「아무것도 안 왔다」와 구별한다).
  expect(row.awardMethodName, '다른 사실 칸까지 비었다 — 이 건의 뜻이 달라졌다').not.toBeNull();

  await openWorksheet(page, NO_URL);
  const summary = page.getByTestId('worksheet-notice-summary');

  await expect(summary.getByTestId('notice-summary-link')).toHaveCount(0);
  await expect(summary.getByTestId('notice-summary-link-absent')).toBeVisible();
  // 다른 줄은 선다 — 주소 하나가 없다고 요약이 통째로 사라지지 않는다.
  await expect(summary.getByTestId('notice-summary-award-method')).toHaveText(row.awardMethodName!);
  // 이동 카드도 조립으로 메우지 않는다.
  await expect(page.getByTestId('koneps-deeplink')).toHaveCount(0);
  await expect(page.getByTestId('koneps-deeplink-absent')).toBeVisible();
});

test('아직 받지 못한 공고 — 조립 링크 그대로와 그 한 줄', async ({ page }) => {
  await signIn(page);

  const row = await rowOf(page, NOT_RECEIVED);

  expect(row.noticeFactsState, '이 건은 사실을 받지 않은 상태여야 한다').toBe('NOT_OBSERVED');
  expect(row.constructionSiteRegion, '받지 않았는데 값이 실렸다').toBeNull();

  // 받지 못한 공고는 카드에 그 줄이 **없다**.
  await expect(page.getByTestId(`notice-card-${NOT_RECEIVED}`).getByTestId('notice-site-region')).toHaveCount(0);

  await openWorksheet(page, NOT_RECEIVED);
  const summary = page.getByTestId('worksheet-notice-summary');

  await expect(summary.getByTestId('notice-summary-not-received')).toBeVisible();
  await expect(summary.getByTestId('notice-summary-award-method')).toHaveCount(0);
  // **갈 길이 그 자리에 있다** — 조립 링크가 지금처럼 선다(걷으면 되는 넘김이 사라진다).
  const href = await summary.getByTestId('notice-summary-link').getAttribute('href');
  expect(href).toContain(`bidPbancNo=${NOT_RECEIVED}`);
});
