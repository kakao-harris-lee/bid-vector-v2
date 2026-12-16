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

/** 제안·검색 화면으로 간다 — **셸의 자리 표가 만든 링크**로(주소를 손으로 적지 않는다). */
async function openNotices(page: Page): Promise<void> {
  const toNotices = page.getByRole('navigation', { name: '화면' }).getByRole('link', { name: '오늘', exact: true });
  await expect(toNotices, '탐색 링크가 하나로 풀리지 않는다 — 라벨 문면이 바뀌었는지 보라').toHaveCount(1);
  await toNotices.click();
  await expect(page.getByTestId('screen-home')).toBeVisible();
}

/** 제안·검색 화면에서 그 공고를 담고 **그 응답**을 받는다 — 되살림도 이 문을 지난다. */
async function addFromNotices(page: Page): Promise<BidCaseRow> {
  // **그 화면에 서 있는지 먼저 본다** — 이 여정은 중간에 입찰함·워크시트를 지나므로, 부르는
  // 자리가 어디였든 검색 칸이 있는 화면으로 온다(앞 판은 시작 값을 재러 입찰함에 간 뒤 그대로
  // 검색을 걸어 120 초를 기다렸다 — 실측).
  await openNotices(page);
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

  /*
    ⓪ **전역 상태의 시작 값**(D-19 의 「여정이 남의 건수를 움직이지 않는다」).

    입찰함의 기본 읽기는 **뺀 건을 내지 않으므로** 그 행 수가 곧 「입찰함 안의 건」이고, 여력을
    세는 축도 그 안의 건이다(뺀 건은 여력을 차지하지 않는다 — 커널의 그 집합). 그래서 이 수가
    시작 값으로 돌아오면 남의 여정이 기대는 수도 돌아온다 — 끝에서 그것을 단언한다.
  */
  const started = (await openBidBox(page)).length;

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
  /*
    **탭이 실제로 드는 속성을 읽는다**(계약 D-37 · vr M-4 · cr H-1). 앞 판은 `data-testid` 를
    읽었는데 그 버튼은 `id` 만 든다 — 전·후가 둘 다 `null` 이라 **뺀 뒤 탭을 따라가는 변이를
    심어도 초록**이었다(같은 결함을 이 걸음의 단위 레인이 이미 고쳤고 여정에 옮기지 않았다).
    시작 값을 **이름으로 먼저** 단언해 `null === null` 이 설 자리를 없앤다.
  */
  const tabBefore = await page.getByRole('tab', { selected: true }).getAttribute('id');
  expect(tabBefore, '보고 있던 묶음을 읽지 못했다').toBe('bid-box-tab-all');
  const removed = await remove(page, card, opened.caseId);
  expect(removed.caseId, '빼기가 다른 건을 건드렸다').toBe(opened.caseId);
  await expect(page.getByTestId(`bid-case-${opened.caseId}`), '뺀 건이 목록에 남아 있다').toHaveCount(0);
  // **자기 알림을 표지로 집는다** — 역할 하나로 화면 전체를 훑으면 남의 live region(신선도 줄
  // 같은 자리)을 함께 집어 strict 가 죽는다(실측: 둘로 풀렸다).
  await expect(page.getByTestId('toast')).toBeVisible();
  expect(
    await page.getByRole('tab', { selected: true }).getAttribute('id'),
    '뺀 뒤 보던 묶음이 바뀌었다',
  ).toBe(tabBefore);

  /*
    ④ **뺀 건의 워크시트** — 「아직 없다」가 아니라 그 상태와 다시 담는 길을 말한다(D-11).

    **여기서는 주소로 간다**(이 레인의 다른 자리는 셸의 링크를 쓴다): 뺀 건은 입찰함 목록에서
    사라지므로 **그 화면으로 가는 링크가 없다**. 운영자가 그 자리에 닿는 길이 주소와 지난 알림
    둘뿐이고, 그 둘이 닿는 화면이 같다 — D-11 이 재라고 한 자리가 바로 그것이다.
  */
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
  /*
    **이번에는 그 화면의 목록에서 담는다**(계약 D-19 의 걸음 · D-37 · vr M-5). 되살림에 자기
    표면이 없다는 것은 「워크시트의 그 버튼이 담기를 부른다」만이 아니라 **뺀 공고가 담는 목록에서
    다시 「담기」로 보인다**는 뜻이다 — 그 자리를 앞 판은 재지 않았다(다시 담기를 전부 워크시트에서
    했다). 워크시트 쪽 길은 ⑤ 가 이미 지났다.

    닿는 길은 **검색 결과**다(그 헬퍼가 `/api/notices?q=` 를 치고 공고 카드를 집는다) — 합성
    공고가 제안 묶음에 뜬다는 보장이 없으므로 그쪽이 아니라 이쪽으로 간다(cr L-1′).

    그 헬퍼가 「카드가 담기를 보인다」를 단언한다 — 이미 입찰함에 있으면 거기서 붉는다.
  */
  const final = await addFromNotices(page);

  expect(final.caseId).toBe(opened.caseId);
  // **미뤄 둔 날짜가 돌아오지 않는다** — 되살림의 도착은 「관심」이고, 그것이 곁줄이 말한 손실이다.
  expect(final.state, '되살림이 「나중에」로 돌아갔다 — 곁줄의 문면이 거짓이 된다').not.toBe(deferredRow.state);
  expect(final.state).toBe(restored.state);

  /*
    ⑧ **타임라인이 그 걸음들을 든다** — 빼기는 삭제가 아니므로 줄이 남는다.

    그 화면을 다시 열어 **같은 실행의 응답**을 받고 그린 줄 수와 맞댄다(이 레인의 규율 — 기대 수를
    spec 에 적지 않는다). 담음 · 뺌 · 다시 담음 · 나중에 · 뺌 · 다시 담음이 쌓였으므로 그 수는
    걸음을 따라 자란다.
  */
  await page.goto(`/notices/${encodeURIComponent(OWN_NOTICE)}/000`);
  /*
    **화면이 낸 응답을 가로채지 않는다**(CI 가 잡은 경합의 부류). `waitForResponse` 를 걸어 둔 채
    문서를 갈아 치우면(새로고침·주소 이동) 먼저 도착한 **옛 문서의 응답**이 잡힐 수 있고, 그 본문은
    문서가 바뀐 뒤라 읽히지 않는다(`No resource with given identifier found`). 같은 세션으로
    **직접 읽는다** — 쿠키를 같이 쓰고 탐색과 무관하며 서버의 지금 값이다.
  */
  // 응답은 **줄의 배열 그대로**다(봉투가 없다 — 그 끝점의 계약이 그렇다).
  const entries = (await (
    await page.request.get(`/api/bid-cases/${opened.caseId}/timeline`)
  ).json()) as readonly { readonly toState: string }[];
  const timeline = page.getByTestId('timeline');

  await expect(timeline.getByRole('listitem')).toHaveCount(entries.length);
  expect(entries.length, '타임라인이 걸음들을 담지 않았다').toBeGreaterThanOrEqual(3);
  // **뺀 걸음이 기록에 남아 있다**(삭제가 아니다) — 그 상태로 센다.
  expect(
    entries.filter((one) => one.toState === removed.state).length,
    '뺀 걸음이 타임라인에 없다',
  ).toBeGreaterThan(0);
  await expect(timeline).toContainText(stateLabel(removed.state));

  /*
    ⑨ **전역 상태를 되돌린다** — 내 건을 **빼 둔 채로** 끝낸다.

    앞 판은 「관심」으로 끝냈고, 그 건이 입찰함에 남아 **여력의 진행 중 수**를 하나 올렸다 — 뒤
    여정 하나가 그 수를 박아 두고 있어 15 초를 기다리다 죽었다(실측). 뺀 건은 입찰함 밖이라 그
    수를 차지하지 않으므로, 빼 두는 것이 이 여정이 전역에 남기는 것을 **0 으로** 만든다.

    기록은 지워지지 않는다(삭제가 아니다) — 타임라인은 위에서 이미 보았다.
  */
  const clearing = page.waitForResponse(
    (one) => one.url().includes('/removal') && one.request().method() === 'POST',
  );
  // 이 걸음의 자리는 **워크시트**다(위 ⑧ 이 그 화면에서 끝난다) — 그 화면의 표지를 쓴다.
  await page.getByTestId('worksheet-exit-REMOVE_FROM_BID_BOX').click();
  const cleared = ((await (await clearing).json()) as BidCaseRow).state;
  expect(cleared, '마지막 빼기의 상태가 앞의 것과 다르다').toBe(removed.state);

  /*
    **화면이 먼저 따라오기를 기다린 뒤 수를 읽는다.** 입찰함으로 가며 집은 첫 목록 응답은 그 전에
    떠난 조회일 수 있다 — 빼기의 무효화가 워크시트에서도 재조회를 내므로 둘이 겹친다(실측: 그
    응답이 뺀 건을 아직 담고 있었다). 카드의 사라짐은 자동 대기가 받고, 수는 **다시 불러온**
    목록에서 읽는다.
  */
  await openBidBox(page);
  await expect(page.getByTestId(`bid-case-${opened.caseId}`), '뺀 건의 카드가 남아 있다').toHaveCount(0);

  /*
    수는 **같은 세션으로 직접 읽는다** — 화면이 낸 응답을 가로채면 그 응답이 **언제 떠난 조회인가**에
    답이 걸린다(CI 에서 그 경합이 실제로 났다: 걸어 둔 기다림이 빼기의 무효화가 낸 옛 문서의
    조회를 잡았고, 새로고침이 그 본문을 지웠다). 화면이 따라왔다는 사실은 **위의 사라짐**이 이미
    받았고, 수는 서버의 지금 값으로 센다.
  */
  const after = (await (
    await page.request.get('/api/bid-cases', { params: { kind: 'REAL' } })
  ).json()) as BidCaseRow[];

  expect(after.map((one) => one.caseId), '뺀 건이 입찰함에 남아 있다').not.toContain(opened.caseId);
  // **시작 값으로 돌아왔다** — 남의 여정이 기대는 수가 그대로다.
  expect(after.length, '입찰함 안의 건 수가 시작 값으로 돌아오지 않았다').toBe(started);
});
