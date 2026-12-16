import { expect, test, type Locator, type Page } from '@playwright/test';

import { CASE_STATE_LABEL, ensureInBidBox, localDateTimeInput, search, signIn, type BidCaseRow } from './shared';

/**
 * **입찰함에서 빼고 다시 담는 여정**(M18/18E 화면 걸음 D-19) — 되살림이 **실 DB 에 처음 쓰이는
 * 자리**다(18E 의 verifier 가 그 자리를 이 걸음에 넘겼다).
 *
 * 한 test 안에서 잇는 이유: 갈래마다 test 를 나누면 앞 갈래가 남긴 상태를 뒤 갈래가 전제해야
 * 하고, 한 하네스를 공유하므로(설정의 `workers: 1`) 그 전제가 실행 순서에 매인다. 잇고 **관심으로
 * 되돌려** 끝내면 전역 상태가 제자리로 온다.
 *
 * **자기 공고를 쓴다**(`SYN-18E-REMOVE`) — 다른 여정의 건을 빼면 그 여정이 자기 출발 상태를
 * 잃는다.
 *
 * 단언의 규율은 이 레인의 것 그대로다: **DOM 에서 읽은 값을 같은 실행의 API 응답과 대조한다.**
 * 기대 상태를 spec 에 적지 않는다.
 *
 * **그 사이에 마감이 지나는 갈래는 여기서 만들 수 없다**(마감 오프셋이 정적이고, 마감이 지난
 * 공고는 담는 순간 「마감 지남」이라 빼기가 열리지 않는다) — 그 갈래의 알림 문면은 vitest 가
 * 응답의 상태별로 잰다.
 */
const OWN_NOTICE = 'SYN-18E-REMOVE';

/** 그 상태의 문면 — **폴백을 두지 않는다**(표에 없으면 사유를 말하고 멈춘다). */
function stateLabel(state: string): string {
  const label = CASE_STATE_LABEL[state];
  expect(label, `${state}: 여정 라벨 표에 그 상태의 문면이 없다`).toBeDefined();
  return label!;
}

/** 입찰함으로 가서 **그 응답**을 받는다 — 주소를 손으로 적지 않는다. */
async function openBidBox(page: Page): Promise<readonly BidCaseRow[]> {
  const toBidBox = page.getByRole('navigation', { name: '화면' }).getByRole('link', { name: /입찰함/u });
  await expect(toBidBox, '탐색 링크가 하나로 풀리지 않는다 — 라벨 문면이 바뀌었는지 보라').toHaveCount(1);

  const listed = page.waitForResponse(
    (one) => one.url().includes('/api/bid-cases?') && one.request().method() === 'GET' && one.status() === 200,
  );
  await toBidBox.click();
  await expect(page.getByTestId('screen-bid-box')).toBeVisible();
  return (await (await listed).json()) as BidCaseRow[];
}

/** 제안·검색 화면에서 그 공고를 담고 **그 응답**을 받는다 — 되살림도 이 문을 지난다. */
async function addFromNotices(page: Page): Promise<BidCaseRow> {
  const rows = await search(page, OWN_NOTICE);
  expect(rows.map((one) => one.noticeNumber), `검색이 ${OWN_NOTICE} 를 내지 않았다`).toContain(OWN_NOTICE);

  const card = page.getByTestId(`notice-card-${OWN_NOTICE}`);
  const sent = page.waitForResponse(
    (one) => one.url().endsWith('/api/bid-cases') && one.request().method() === 'POST',
  );
  const added = await ensureInBidBox(page, card);
  expect(added, '카드가 담기를 보이지 않았다 — 이미 입찰함에 있다').toBe(true);
  const response = await sent;

  expect(response.status(), '담기가 200·201 이 아니다').toBeLessThan(300);
  return (await response.json()) as BidCaseRow;
}

/** 그 카드에서 빼고 **그 응답**을 받는다 — 입력이 없으므로 폼을 거치지 않는다. */
async function remove(page: Page, card: Locator, caseId: number): Promise<BidCaseRow> {
  const sent = page.waitForResponse(
    (one) => one.url().includes('/removal') && one.request().method() === 'POST',
  );
  await card.getByTestId(`exit-REMOVE_FROM_BID_BOX-${caseId}`).click();
  const response = await sent;

  expect(response.status()).toBe(200);
  return (await response.json()) as BidCaseRow;
}

test('여정 — 입찰함에서 빼고 다시 담는다 · 뺀 건의 워크시트 · 「나중에」의 손실', async ({ page }) => {
  await signIn(page);

  /* ① 담기 → 입찰함에 선다. 상태는 **응답이 말한 것**으로 대조한다. */
  const opened = await addFromNotices(page);
  const inBox = await openBidBox(page);
  expect(inBox.map((one) => one.caseId), '담은 건이 입찰함에 없다').toContain(opened.caseId);
  const card = page.getByTestId(`bid-case-${opened.caseId}`);
  await expect(card.getByTestId(`state-${opened.caseId}`)).toHaveText(stateLabel(opened.state));

  /* ② 「관심」에서 빼기가 **열린다** — 그 줄의 문면이 되돌릴 길을 말한다. */
  const reversibility = card.getByTestId(`exit-REMOVE_FROM_BID_BOX-${opened.caseId}`);
  await expect(reversibility, '관심에서 빼기가 열리지 않았다').toHaveCount(1);

  /* ③ 빼기 → 목록에서 사라지고 알림이 선다. **보던 묶음에 그대로** 선다. */
  const tabBefore = await page.getByRole('tab', { selected: true }).getAttribute('data-testid');
  const removed = await remove(page, card, opened.caseId);
  expect(removed.caseId, '빼기가 다른 건을 건드렸다').toBe(opened.caseId);
  await expect(page.getByTestId(`bid-case-${opened.caseId}`), '뺀 건이 목록에 남아 있다').toHaveCount(0);
  await expect(page.getByRole('status')).toBeVisible();
  expect(
    await page.getByRole('tab', { selected: true }).getAttribute('data-testid'),
    '뺀 뒤 보던 묶음이 바뀌었다',
  ).toBe(tabBefore);

  /* ④ **뺀 건의 워크시트** — 「아직 없다」가 아니라 그 상태와 다시 담는 길을 말한다(D-11). */
  await page.goto(`/notices/${encodeURIComponent(OWN_NOTICE)}/000`);
  await expect(page.getByTestId('screen-worksheet')).toBeVisible();
  await expect(page.getByTestId('worksheet-case-state')).toHaveText(stateLabel(removed.state));
  await expect(page.getByTestId('worksheet-restore-case')).toBeVisible();
  expect(
    (await page.getByTestId('worksheet-removed-note').textContent()) ?? '',
    '뺀 건의 워크시트가 사유를 말하지 않는다',
  ).not.toBe('');
  await expect(page.getByTestId('worksheet-add-case'), '뺀 건에 「아직 없다」 자리가 섰다').toHaveCount(0);

  /* ⑤ 그 자리에서 **다시 담기**(담기의 그 문) → 같은 건이 돌아온다. */
  const restoredSent = page.waitForResponse(
    (one) => one.url().endsWith('/api/bid-cases') && one.request().method() === 'POST',
  );
  await page.getByTestId('worksheet-restore-case').click();
  const restored = (await (await restoredSent).json()) as BidCaseRow;
  expect(restored.caseId, '다시 담기가 새 건을 만들었다').toBe(opened.caseId);
  await expect(page.getByTestId('worksheet-case-state')).toHaveText(stateLabel(restored.state));

  /* ⑥ 「나중에」로 미룬 뒤 그 상태에서 빼면 **곁줄이 손실을 말한다**(D-13). */
  const back = await openBidBox(page);
  expect(back.map((one) => one.caseId), '다시 담은 건이 입찰함에 없다').toContain(opened.caseId);
  const again = page.getByTestId(`bid-case-${opened.caseId}`);
  await again.getByTestId(`exit-DEFER-${opened.caseId}`).click();
  await again.getByLabel('리마인드 시각').fill(localDateTimeInput(2));
  const deferred = page.waitForResponse(
    (one) => one.url().includes('/defer') && one.request().method() === 'POST',
  );
  await again.getByTestId('action-send').click();
  const deferredRow = (await (await deferred).json()) as BidCaseRow;

  await page.goto(`/notices/${encodeURIComponent(OWN_NOTICE)}/000`);
  await expect(page.getByTestId('worksheet-case-state')).toHaveText(stateLabel(deferredRow.state));
  const lines = (await page.getByTestId('worksheet-exit-reversibility').textContent()) ?? '';
  expect(lines, '「나중에」에서 뺄 때 잃는 것을 말하지 않는다').toContain('미뤄 둔 날짜');

  /* ⑦ 「나중에」에서 빼고 다시 담으면 **「관심」**이다(미뤄 둔 날짜는 돌아오지 않는다). */
  const removedAgain = page.waitForResponse(
    (one) => one.url().includes('/removal') && one.request().method() === 'POST',
  );
  await page.getByTestId('worksheet-exit-REMOVE_FROM_BID_BOX').click();
  const removedTwice = (await (await removedAgain).json()) as BidCaseRow;
  expect(removedTwice.state, '두 번째 빼기의 상태가 첫 번째와 다르다').toBe(removed.state);

  await expect(page.getByTestId('worksheet-restore-case')).toBeVisible();
  const finalSent = page.waitForResponse(
    (one) => one.url().endsWith('/api/bid-cases') && one.request().method() === 'POST',
  );
  await page.getByTestId('worksheet-restore-case').click();
  const final = (await (await finalSent).json()) as BidCaseRow;

  expect(final.caseId).toBe(opened.caseId);
  // **미뤄 둔 날짜가 돌아오지 않는다** — 되살림의 도착은 「관심」이고, 그것이 곁줄이 말한 손실이다.
  expect(final.state, '되살림이 「나중에」로 돌아갔다 — 곁줄의 문면이 거짓이 된다').not.toBe(deferredRow.state);
  expect(final.state).toBe(restored.state);

  /* ⑧ 타임라인이 그 걸음들을 든다 — 담음·뺌·다시 담음이 줄로 남는다(삭제가 아니다). */
  const timeline = page.getByTestId('worksheet-timeline');
  await expect(timeline).toBeVisible();
  const rows = await timeline.getByRole('listitem').count();
  expect(rows, '타임라인이 걸음들을 담지 않았다').toBeGreaterThanOrEqual(3);

  /* ⑨ **전역 상태를 되돌린다** — 관심으로 끝난다(뒤 여정이 내가 남긴 상태를 보지 않는다). */
  const after = await openBidBox(page);
  const mine = after.find((one) => one.caseId === opened.caseId);
  expect(mine, '되돌린 건이 입찰함에 없다').toBeDefined();
  expect(mine!.state).toBe(restored.state);
});
