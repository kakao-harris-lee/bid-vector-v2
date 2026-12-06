import { expect, type Route, test } from '@playwright/test';

import {
  assertOnlyAllowedOperations,
  freshJourneyLogin,
  signUpThroughScreen,
  templated,
  watchRequests,
} from './shared';

/**
 * 여정 — **탈퇴**(M17/17E, 완료 조건 5 의 사용자 쪽 절반). 계정을 닫고 나면 **그 세션도, 그
 * 자격도 더 이상 서지 않는가**를 브라우저에서 잰다.
 *
 * **자기 계정을 스스로 만든다**(가입 여정과 같은 선택). 공유 fixture 계정을 닫으면 그 계정은
 * 되살아나지 않고(V33 의 트리거가 단방향이다) 뒤따르는 여정 전부가 로그인부터 깨진다 — 되돌릴
 * 수 없는 조작을 공유 상태에 걸 수 없다. 그래서 이 여정만 자기 아이디를 짓고 그 계정만 닫는다.
 *
 * **전역 상태를 바꾸지 않는다**: 닫는 것은 자기 계정 하나뿐이고, 설정·건·공고 어디에도 쓰지
 * 않는다. 그래서 되돌림이 필요 없다(되돌릴 수 있는 조작이 하나도 없다는 것이 이 여정의 성질이다).
 *
 * 재는 것 셋 — 어느 하나도 jsdom 에서는 설 수 없다(실 쿠키·실 서버·실 이동이 필요하다).
 *   ① 탈퇴하면 로그인 자리로 가고 **왜인지 말한다**(계약 D-17E-17 의 대가를 화면이 갚는다)
 *   ② **그 세션으로 보호 화면에 들어가지 못한다** — 탈퇴 **전에 붙잡아 둔** 쿠키를 다시 실어도
 *      서버가 401 로 답하고 화면이 「세션 없음」 얼굴을 낸다(제품은 자동으로 떠밀지 않는다 — 그
 *      계약도 여기서 잰다). 붙잡지 않으면 탈퇴 응답의 쿠키 삭제 때문에 「쿠키 없음」을 재게 된다
 *   ③ **같은 자격으로 다시 로그인되지 않는다** — 닫힌 계정은 없는 것으로 읽힌다
 */
const PASSPHRASE = 'journey-withdrawal-passphrase';

const freshLoginName = (): string => freshJourneyLogin('withdraw');

test.describe.configure({ mode: 'serial' });

test('탈퇴하면 그 세션도 그 자격도 더 이상 서지 않는다', async ({ page }) => {
  const watched = watchRequests(page);
  const loginName = freshLoginName();

  expect(await signUpThroughScreen(page, loginName, PASSPHRASE)).toBe(201);
  await expect(page.getByTestId('screen-onboarding')).toBeVisible();

  // ⓪ **CSRF 값을 쥐기 전에는 이 절이 잠겨 있다**(M17/17e-csrf-ready D-5). 새로고침하면 그 값이
  //    사라지고 `GET /api/session` 이 그것을 다시 준다 — 그 응답을 **붙잡아 두면** 경합이 매번
  //    선다. 고치기 전 제품에서는 이 사이에 탈퇴를 누를 수 있었고 그 POST 가 헤더 없이 나가
  //    401 이었다(PR #244 의 `web` job 실측). 타이머·고정 지연 없이 **붙잡고 놓는 순서**로만 잰다.
  let release = (): void => {};
  const held = new Promise<void>((resolve) => {
    release = resolve;
  });
  const holdSession = async (route: Route): Promise<void> => {
    if (route.request().method() !== 'GET') {
      await route.continue();
      return;
    }
    await held;
    await route.continue();
  };
  await page.route('**/api/session', holdSession);

  await page.goto('/settings');
  await expect(page.getByTestId('screen-settings')).toBeVisible();
  await expect(page.getByTestId('withdrawal-start')).toBeDisabled();

  release();
  await expect(page.getByTestId('withdrawal-start')).toBeEnabled();
  // 붙잡는 자리를 **걷는다** — 아래 ②가 `/settings` 를 다시 읽는다.
  await page.unroute('**/api/session', holdSession);

  // **탈퇴 전에 세션 쿠키를 붙잡아 둔다**(verifier r2 N-4). 탈퇴 응답이 쿠키를 지우므로(`Max-Age=0`)
  // 브라우저는 그 뒤로 옛 쿠키를 보내지 않는다 — 그대로 두면 아래 ②가 재는 것은 「쿠키 없음」의
  // 401 이지 **폐기된 쿠키의 거부**가 아니다. 붙잡아 두었다가 다시 실어야 그 뜻이 선다.
  const sessionCookies = await page.context().cookies();
  expect(sessionCookies.length).toBeGreaterThan(0);

  // 두 걸음이다 — 되돌릴 수 없는 조작이라 한 번 누름으로 끝나지 않는다.
  await page.getByTestId('withdrawal-start').click();
  await page.getByTestId('withdrawal-passphrase').fill(PASSPHRASE);

  const closed = page.waitForResponse(
    (one) => one.url().endsWith('/api/account/withdrawal') && one.request().method() === 'POST',
  );
  await page.getByTestId('withdrawal-confirm').click();
  expect((await closed).status()).toBe(204);

  // ① 로그인 자리로 가고 **왜인지 말한다**.
  await expect(page.getByTestId('screen-login')).toBeVisible();
  expect(new URL(page.url()).pathname).toBe('/login');
  await expect(page.getByTestId('session-ended-note')).toContainText('탈퇴');

  // ② **붙잡아 둔 그 쿠키를 다시 실어도** 서지 않는다. 서버가 401 로 답하고 화면이 「세션 없음」
  //    얼굴과 로그인으로 가는 길을 낸다(`SignedOutFace` — 화면 test 들이 같은 얼굴을 잰다. 제품은
  //    보호 경로에서 자동으로 떠밀지 않는다). 쿠키가 서지 않는다는 사실은 **401 응답으로 직접**
  //    재고, 그 길을 따라가 로그인 자리에 서는 것까지 잰다.
  await page.context().addCookies(sessionCookies);
  expect((await page.context().cookies()).length).toBe(sessionCookies.length);

  const refusedRead = page.waitForResponse((one) => one.url().includes('/api/') && one.status() === 401);
  await page.goto('/settings');
  await expect(page.getByTestId('signed-out')).toBeVisible();
  expect((await refusedRead).status()).toBe(401);

  await page.getByRole('link', { name: '로그인 화면으로' }).click();
  await expect(page.getByTestId('screen-login')).toBeVisible();
  expect(new URL(page.url()).pathname).toBe('/login');

  // ③ 같은 자격으로 다시 로그인되지 않는다 — 닫힌 계정은 **없는 것으로** 읽힌다. 거부의 문면은
  //    없는 아이디와 **같다**(그 계정이 닫혔다는 사실이 응답으로 새지 않는다).
  await page.fill('input[name="loginName"]', loginName);
  await page.fill('input[name="passphrase"]', PASSPHRASE);
  const refused = page.waitForResponse(
    (one) => one.url().endsWith('/api/session') && one.request().method() === 'POST',
  );
  await page.getByRole('button', { name: '로그인' }).click();
  expect((await refused).status()).toBe(401);
  await expect(page.getByTestId('screen-login')).toBeVisible();

  expect(watched.outside, '화면이 V2 API 밖을 불렀다').toStrictEqual([]);
  assertOnlyAllowedOperations(watched.apiPaths);
  expect([...watched.apiPaths].map(templated)).toContain('POST /api/account/withdrawal');
});
