import { expect, test } from '@playwright/test';

import {
  assertOnlyAllowedOperations,
  ensureInBidBox,
  search,
  signIn,
  watchRequests,
} from './shared';

/**
 * **완료 조건 4 — 「로그아웃 뒤 다시 들어와 평가와 초안을 이어 쓴다」**(M17/17D · 리뷰 §8.3 과제 4).
 *
 * **왜 여정인가.** 이 축은 jsdom 으로 설 수 없다: 재는 것이 「서버에 남았는가」이고, 그 사실은
 * 브라우저 상태를 **버린 뒤** 같은 계정으로 다시 들어와야 보인다. 단위 test 의 이중체는 그
 * 버림을 흉내 낼 수 없다(같은 프로세스의 같은 객체를 다시 읽을 뿐이다).
 *
 * **무엇이 사실의 증인인가.** 되살림은 **요청을 다시 보내지 않는 것**으로 선다 —
 * `POST /api/bid-price-requests` 가 두 번째 방문에서 **0 회**이고, 그런데도 판정 자리가 서 있다.
 * 그 둘을 함께 재지 않으면 「다시 평가해서 같은 화면을 그렸다」와 구별할 수 없다.
 *
 * **다른 여정과 섞지 않는다.** 여정 ③ 은 한 방문 안의 걸음을 재고, 이 파일은 **방문 둘 사이**를
 * 잰다 — 한 파일에 두면 로그아웃이 그 여정의 뒤 단언을 끊는다.
 */
test.describe.configure({ mode: 'serial' });

/**
 * 이 여정의 **자기 공고**다(하네스 `fixtures/notice-list.json` 의 `why_resume_notice`). 다른
 * 여정의 건을 쓰면 그 여정이 이미 밀어 둔 상태에서 출발하게 되고, 이 여정은 `WATCHING` 에서
 * 초안까지 **스스로** 밀어야 한다 — 되살릴 것을 자기가 만들지 않으면 되살림을 잴 수 없다.
 * 하한 게시값이 있어 복원된 판정 자리가 비공허하다.
 */
const NOTICE_NUMBER = 'SYN-17D-RESUME';

test('완료 조건 4 — 로그아웃 뒤 다시 들어와 평가와 초안을 이어 쓴다', async ({ page }) => {
  const watched = watchRequests(page);
  await signIn(page);

  const rows = await search(page, NOTICE_NUMBER);
  const target = rows.find((row) => row.noticeNumber === NOTICE_NUMBER)!;
  const card = page.getByTestId(`notice-card-${target.noticeNumber}`);
  await ensureInBidBox(page, card);
  await card.getByTestId('notice-title').click();
  await expect(page.getByTestId('screen-worksheet')).toBeVisible();
  const worksheetUrl = page.url();

  // ── 첫 방문: 근거를 확인하고 초안을 담는다 ───────────────────────────────────
  await page.getByTestId('active-bids').fill('2');
  const priced = page.waitForResponse(
    (one) => one.url().includes('/api/bid-price-requests') && one.request().method() === 'POST',
  );
  await page.getByTestId('worksheet-primary').click();
  expect((await priced).status()).toBe(200);
  await expect(page.getByTestId('verdict-outcome')).toBeVisible();
  await expect(page.getByTestId('grounds-restored')).toHaveCount(0);

  await page.getByTestId('record-amount').fill('1050000000');
  await page.getByTestId('record-vat').selectOption('INCLUSIVE');
  const drafted = page.waitForResponse(
    (one) => one.url().endsWith('/draft') && one.request().method() === 'POST',
  );
  await expect(page.getByTestId('worksheet-primary')).toHaveText('투찰 예정 초안');
  await page.getByTestId('worksheet-primary').click();
  await page.getByTestId('bid-confirm-accept').click();
  expect((await drafted).status()).toBe(200);

  // ── 로그아웃: 브라우저가 쥔 것을 **버린다** ──────────────────────────────────
  // 머리글의 로그아웃은 `md` 이상에서만 그려진다(좁은 폭에서는 「더 보기」의 `sign-out-more` 다).
  // 폭을 못박아 둔다 — 설정이 모바일로 돌면 이 자리가 사라지고 test 가 다른 것을 재게 된다
  // (`shell-session.spec.ts` 와 같은 처방).
  expect(page.viewportSize()?.width ?? 0).toBeGreaterThanOrEqual(768);
  const signedOut = page.waitForResponse(
    (one) => one.url().endsWith('/api/session') && one.request().method() === 'DELETE',
  );
  await page.getByTestId('sign-out').click();
  expect((await signedOut).status()).toBe(204);
  await expect(page.getByTestId('screen-login')).toBeVisible();
  // 서버 세션뿐 아니라 **클라이언트 기억까지** 버린다 — 남아 있으면 되살림이 아니라 캐시를 잰다.
  await page.context().clearCookies();
  await page.evaluate(() => {
    window.localStorage.clear();
    window.sessionStorage.clear();
  });
  await page.reload();

  // ── 두 번째 방문: **다시 묻지 않는다** ──────────────────────────────────────
  await signIn(page);
  /**
   * 이 자리의 증인은 **계수**다. 다시 들어온 뒤 평가 요청이 한 번이라도 나가면 그것은 되살림이
   * 아니라 재평가이고, 운영자가 「같은 일을 또 했다」가 된다.
   */
  const reEvaluations: string[] = [];
  page.on('request', (one) => {
    if (one.method() === 'POST' && one.url().includes('/api/bid-price-requests')) {
      reEvaluations.push(one.url());
    }
  });

  const restored = page.waitForResponse((one) => {
    const url = new URL(one.url());
    return (
      url.pathname === '/api/bid-price-requests' &&
      one.request().method() === 'GET' &&
      url.searchParams.get('noticeNumber') === target.noticeNumber
    );
  });
  await page.goto(worksheetUrl);
  await expect(page.getByTestId('screen-worksheet')).toBeVisible();
  expect((await restored).status()).toBe(200);

  // 그때의 근거가 **서 있다** — 「근거 확인」을 누르지 않았다.
  await expect(page.getByTestId('verdict-outcome')).toBeVisible();
  // 그리고 그것이 **지금 값이 아니라고** 말한다(설계 검토 우회 8 — 지난 판정을 지금 판정으로
  // 읽는 길). 첫 방문에는 이 표지가 없었다(위에서 세운 자리에서 계수 0 으로 잰다).
  await expect(page.getByTestId('grounds-restored')).toContainText('지금 값이 아닙니다');
  const capacity = page.getByTestId('capacity');
  // 그때 선언한 수가 그대로다 — 되살림이 수를 지어내면 이 등식이 깨진다.
  await expect(capacity).toContainText('2');

  // 담아 둔 초안이 **폼을 다시 채웠다**.
  await expect(page.getByTestId('record-amount')).toHaveValue('1050000000');
  await expect(page.getByTestId('record-vat')).toHaveValue('INCLUSIVE');
  // 「담아 둔 초안이 없습니다」가 **서지 않는다** — 있는 초안을 없다고 말하지 않는다.
  await expect(page.getByTestId('draft-amount-not-readable')).toHaveCount(0);

  expect(reEvaluations, '되살림이 아니라 재평가였다').toStrictEqual([]);
  expect(watched.outside).toStrictEqual([]);
  expect(watched.unexpectedSameOrigin, '문서·번들 자산 밖의 같은 출처 요청').toStrictEqual([]);
  assertOnlyAllowedOperations(watched.apiPaths);
});
