import { expect, test } from '@playwright/test';

import { signIn, signOutThroughConfirm } from './shared';

/**
 * 셸의 **세션 자리**(M13/13B, cr H-1). 데스크톱 폭에서 로그아웃이 실패하면 그 사실이 보이는가.
 *
 * **왜 여정인가.** 이 축은 jsdom 으로 설 수 없다 — 앞 판의 실패 알림은 `md:hidden` 하단 탐색
 * **안**에 있었고, DOM 존재만 재는 vitest 는 초록이었지만 데스크톱에서는 `display:none` 이라
 * 운영자가 아무것도 보지 못했다. 「보인다」를 재려면 CSS 가 있는 브라우저가 필요하다.
 *
 * **이 파일은 기본 폭(Desktop Chrome)으로 돈다** — 390px 레인(`touch-target.spec.ts`)과 **다른
 * 축**이다. 그 둘이 한 파일에 있으면 한쪽 뷰포트가 다른 쪽 단언을 조용히 덮는다.
 */

/** 실패를 **가로채기로** 만든다 — 서버 세션을 실제로 폐기하지 않으므로 다른 여정에 닿지 않는다. */
async function failSignOut(page: Parameters<typeof signIn>[0]): Promise<void> {
  await page.route('**/api/session', async (route, request) => {
    if (request.method() !== 'DELETE') {
      await route.fallback();
      return;
    }
    await route.fulfill({
      status: 500,
      contentType: 'application/json',
      body: JSON.stringify({ code: 'INTERNAL_ERROR', message: '합성 실패' }),
    });
  });
}

test.describe.configure({ mode: 'serial' });

test('데스크톱 폭에서 로그아웃이 실패하면 그 사실이 보인다', async ({ page }) => {
  await signIn(page);
  // 이 레인이 **좁은 폭이 아닌 것**을 못박는다 — 설정이 바뀌어 모바일로 돌면 이 단언이 재려던
  // 자리(머리글의 로그아웃)가 사라지고 test 는 다른 것을 재게 된다.
  expect(page.viewportSize()?.width ?? 0).toBeGreaterThanOrEqual(768);
  await failSignOut(page);

  const before = new URL(page.url()).pathname;
  const refused = page.waitForResponse(
    (one) => one.url().endsWith('/api/session') && one.request().method() === 'DELETE',
  );
  // **확인 단계를 지난다**(M18/18B D-4′) — 첫 누름은 요청을 내지 않는다.
  await signOutThroughConfirm(page);
  expect((await refused).status()).toBe(500);

  // **보인다**가 이 test 의 전부다(DOM 에 있다가 아니라).
  await expect(page.getByTestId('sign-out-failure')).toBeVisible();
  // 실패했으므로 **떠나지 않는다** — 폐기되지 않았는데 로그아웃된 것처럼 보이면 운영자가
  // 세션을 남긴 채 떠난다.
  expect(new URL(page.url()).pathname).toBe(before);
});

/**
 * **접힌 「더 보기」가 실제로 안 보이는가**(cr N-4). jsdom 의 `.hidden` 속성 단언만으로는
 * `[hidden]{display:none}` 이 **UA 규칙**이라 작성자 CSS 한 칸(`flex`·`grid`)에 뒤집힌다 —
 * 그때 속성 test 는 초록이고 390px 게이트도 하한이라 늘어난 타깃을 붉히지 못한다. 상자로 잰다.
 */
test('좁은 폭에서 접힌 「더 보기」 패널은 보이지 않는다', async ({ page }) => {
  await signIn(page);
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto('/');
  await expect(page.getByTestId('screen-home')).toBeVisible();

  await expect(page.getByTestId('nav-more')).toBeHidden();
  await page.getByTestId('nav-more-toggle').click();
  await expect(page.getByTestId('nav-more')).toBeVisible();
});

test('성공하면 로그인 자리로 가고 탐색이 사라진다', async ({ page }) => {
  await signIn(page);

  const accepted = page.waitForResponse(
    (one) => one.url().endsWith('/api/session') && one.request().method() === 'DELETE',
  );
  await signOutThroughConfirm(page);
  expect((await accepted).status()).toBe(204);

  await expect(page.getByTestId('screen-login')).toBeVisible();
  // 로그인 자리에는 탐색을 그리지 않는다(착수 판정) — 그 결정이 실제로 선다.
  await expect(page.getByTestId('nav-more-toggle')).toHaveCount(0);
  await expect(page.getByTestId('sign-out')).toHaveCount(0);
});

/**
 * **첫 누름이 요청을 내지 않는다**(M18/18B D-4′ — 이 결정의 음성 대조).
 *
 * 왜 여정인가: 「세션이 실제로 끊기지 않았다」는 **요청의 부재**이고, 그것을 재려면 네트워크를
 * 보는 자리여야 한다. 그리고 확인 묶음이 **보이는가**는 CSS 가 있는 브라우저에서만 선다 —
 * 좁은 폭의 그 자리는 탐색 패널 안이라 jsdom 에서는 늘 「있다」가 된다.
 */
test('첫 누름은 확인만 열고 세션을 끊지 않는다', async ({ page }) => {
  await signIn(page);
  expect(page.viewportSize()?.width ?? 0).toBeGreaterThanOrEqual(768);

  let deletes = 0;
  page.on('request', (one) => {
    if (one.method() === 'DELETE' && one.url().endsWith('/api/session')) {
      deletes += 1;
    }
  });

  const before = new URL(page.url()).pathname;
  await page.getByTestId('sign-out').click();

  // 설명 한 줄과 버튼 둘이 **그 자리에서** 보인다(모달이 아니다).
  await expect(page.getByTestId('sign-out-confirm-box')).toBeVisible();
  await expect(page.getByTestId('sign-out-confirm')).toBeVisible();
  await expect(page.getByTestId('sign-out-cancel')).toBeVisible();

  // 취소하면 세션은 그대로고 그 자리가 되돌아온다.
  await page.getByTestId('sign-out-cancel').click();
  await expect(page.getByTestId('sign-out-confirm-box')).toHaveCount(0);
  await expect(page.getByTestId('sign-out')).toBeVisible();

  expect(deletes, '확인 전에 세션을 끊었다').toBe(0);
  expect(new URL(page.url()).pathname).toBe(before);
});

/**
 * **좁은 폭의 Escape 가 패널과 확인을 한 번에 닫지 않는다**(D-4′).
 *
 * 그 자리의 확인 묶음은 탐색 패널 **안**에 선다. 가드가 없으면 Escape 한 번이 둘을 함께 닫고,
 * 확인을 그만두려 누른 키가 패널째 치운다 — 운영자는 어디로 갔는지 모른다.
 */
test('좁은 폭에서 Escape 는 확인만 닫고 패널은 남는다', async ({ page }) => {
  await signIn(page);
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto('/');
  await expect(page.getByTestId('screen-home')).toBeVisible();

  await page.getByTestId('nav-more-toggle').click();
  await expect(page.getByTestId('nav-more')).toBeVisible();

  await page.getByTestId('sign-out-more').click();
  await expect(page.getByTestId('sign-out-more-confirm')).toBeVisible();

  await page.keyboard.press('Escape');
  // 확인은 닫히고 **패널은 그대로** — 한 번의 Escape 가 한 겹만 걷는다.
  await expect(page.getByTestId('sign-out-more-confirm')).toHaveCount(0);
  await expect(page.getByTestId('nav-more')).toBeVisible();

  await page.keyboard.press('Escape');
  await expect(page.getByTestId('nav-more')).toBeHidden();
});
