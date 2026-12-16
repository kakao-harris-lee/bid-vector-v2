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
 * **두 상태를 자기 fixture 로 돈다**(공유 locator 금지 · 자기 공고번호를 못박는다):
 *
 *  · `SYN-18D-FACTS-FULL` — 다섯 칸이 다 실린 건. 카드의 현장 지역(좁은 폭의 넘침까지) · 요약의
 *    값 · 링크의 주소가 서버가 준 값과 같다.
 *  · `SYN-18D-FACTS-NO-URL` — 원문 주소만 없는 건. 링크 요소 0 과 사유 줄.
 *
 * **셋째 상태(아직 받지 못함)는 여정이 만들 수 없다**(계약 D-20). 그 상태는 18D 이전에 걷은 행의
 * 것이고 이 DB 는 매번 새것이라 **걷는 건마다 「받음」이 된다** — 처음 돌렸을 때 그 전제 단언이 그
 * 사실을 잡았다. 그 갈래는 표시층의 세 갈래 test 와 화면 test 가 든다(선행 상태 넷을 이미 돈다).
 * 하네스에 상태를 심는 축은 두지 않는다(새 표면이다).
 *
 * **더한 항목이 남의 여정을 움직이지 않는다**(D-17 의 요구 · 착수 전에 쟀다): 어느 여정도 공고
 * 카드의 **수**나 **차례**에 기대지 않고 각자 자기 공고번호를 못박으며, 하네스의 수집 확인은
 * 공고 건수가 아니라 **응답한 오퍼레이션 종수**를 센다.
 */
const FULL = 'SYN-18D-FACTS-FULL';
const NO_URL = 'SYN-18D-FACTS-NO-URL';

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

  /*
    **좁은 폭에서 그 줄이 넘치지 않는다**(계약 D-27 · verifier F5 · cr C-4). 앞 판은 「레일 spec 이
    잰다」고 적고 **재지 않았다** — 그 spec 은 이 표본을 열지 않는다. 표본의 지역 값을 길게 싣고
    (새 항목을 더하지 않았다) 여기서 직접 잰다.

    재는 것은 **뷰포트 가로 밖으로 나간 픽셀**이다(레일 spec 과 같은 꼴). 글자 수나 줄 수가 아니라
    「보이는가」가 이 단언의 뜻이다.
  */
  await page.setViewportSize({ width: 390, height: 844 });
  const clipped = await page.getByTestId('notice-site-region').evaluate((line) => {
    const box = line.getBoundingClientRect();
    return {
      clippedRight: Math.round(box.right - document.documentElement.clientWidth),
      chars: (line.textContent ?? '').trim().length,
      lines: Math.round(box.height / Number.parseFloat(getComputedStyle(line).lineHeight)),
    };
  });
  // **비공허** — 짧은 값이었다면 이 단언이 아무것도 재지 않는다(한 줄에 드는 값은 넘칠 수 없다).
  expect(clipped.chars, '표본의 지역 값이 짧아 이 단언이 공허하다').toBeGreaterThan(30);
  expect(clipped.lines, '좁은 폭에서 그 줄이 감기지 않았다 — 넘침을 잴 수 없다').toBeGreaterThan(1);
  expect(clipped.clippedRight, '좁은 폭에서 현장 지역 줄이 가로로 넘친다').toBeLessThanOrEqual(0);

  await openWorksheet(page, FULL);
  const summary = page.getByTestId('worksheet-notice-summary');

  await expect(summary.getByTestId('notice-summary-award-method')).toHaveText(row.awardMethodName!);
  await expect(summary.getByTestId('notice-summary-briefing-place')).toHaveText(row.briefingPlace!);
  /*
    **일시는 그 칸만 변환을 거친다**(계약 D-28) — 다른 칸은 응답 글자가 그대로 서지만 이 칸은
    표시층이 절대 꼴로 바꾼다. 그래서 응답 값에서 같은 변환을 **다른 길로** 세워 견준다
    (산출물을 되읽지 않는다): 응답의 순간을 그 시간대의 날짜·시각 칸으로 읽는다.
  */
  const briefing = new Date(row.briefingAt!);
  const shifted = new Date(briefing.getTime() + 9 * 60 * 60 * 1000);
  const two = (value: number) => String(value).padStart(2, '0');
  const expectedBriefing =
    `${shifted.getUTCFullYear()}-${two(shifted.getUTCMonth() + 1)}-${two(shifted.getUTCDate())} ` +
    `${two(shifted.getUTCHours())}:${two(shifted.getUTCMinutes())}`;
  await expect(summary.getByTestId('notice-summary-briefing-at')).toHaveText(expectedBriefing);
  // 주소는 **글자까지** 같다 — 화면이 고치거나 덧붙이지 않는다.
  await expect(summary.getByTestId('notice-summary-link')).toHaveAttribute('href', row.noticeDetailUrl!);
  await expect(summary.getByTestId('notice-summary-link-absent')).toHaveCount(0);

  /*
    **받은 글자 그대로의 증인**(계약 D-21): 이 건의 주소는 조립이 낼 글자와 **다르다**(이중체가
    그렇게 싣고 하네스 test 가 그 차이를 잠근다). 그래서 이 단언은 화면을 늘 조립하게 바꾸면
    붉는다 — 같은 글자였다면 둘을 가르지 못했다.

    이동 카드는 **건이 있어야** 그려지므로 이 표본이 재지 않는다 — 두 자리가 한 값을 쓰는 것은
    단위가 잠그고, 실 스택의 이동 카드 링크는 주 여정이 잰다.
  */
  const assembled = `${new URL(row.noticeDetailUrl!).origin}/link/PNPE027_01/single/?bidPbancNo=${FULL}&bidPbancOrd=000`;
  expect(row.noticeDetailUrl, '응답의 주소가 조립 글자와 같아 둘을 가를 수 없다').not.toBe(assembled);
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
});
