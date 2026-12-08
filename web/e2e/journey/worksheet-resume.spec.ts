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
 * `POST /api/bid-price-requests` 가 **첫 방문 뒤로 0 회**이고, 그런데도 판정 자리가 서 있다.
 * 그 둘을 함께 재지 않으면 「다시 평가해서 같은 화면을 그렸다」와 구별할 수 없다.
 *
 * **방문 넷이다** — 되살림을 평가·초안·기록 **세 축에서 따로** 재기로 한 뒤의 꼴이다:
 * 평가 → 되살림(판정·건수·재요청 자리) → 그 위에서
 * 초안 → 되살림(초안) → 그 위에서 **제출 기록** → 되살림(읽는 얼굴의 네 칸). 평가·초안·기록을
 * **다른 방문에서** 담으므로 되살림이 셋 다 따로 재어진다.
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
  await expect(page.getByTestId('active-bids')).toHaveText(/^\d+건$/u);
  const priced = page.waitForResponse(
    (one) => one.url().includes('/api/bid-price-requests') && one.request().method() === 'POST',
  );
  await page.getByTestId('worksheet-primary').click();
  expect((await priced).status()).toBe(200);
  await expect(page.getByTestId('verdict-outcome')).toBeVisible();
  await expect(page.getByTestId('grounds-restored')).toHaveCount(0);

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

  /**
   * **되살림이 재평가 경로를 덮지 않는다**(codex r1 H6). 평가를 받은 건은 아직 `WATCHING`
   * 이고(출하 코드에 `PRICE_RECEIVED` 로 가는 전이가 없다 — 실측), 다음 행동 표는 그 상태를
   * **값 없이는** 요청 상태로 둔다. 되살린 값을 「보유」로 접으면 그 요청 걸음이 사라진다 —
   * 지난 시각의 건수로 계산된 판정 위에서 **다시 물을 길이 없어진다.**
   *
   * 그 자리가 **서 있다는 것만으로는 아무것도 보내지 않는다** — 아래 계수 0 이 그 증인이다.
   */
  await expect(page.getByTestId('grounds-reask')).toBeVisible();
  await expect(page.getByTestId('active-bids')).toBeVisible();

  // ── 두 번째 방문에서 초안을 담는다(되살린 근거 위에서 이어 쓴다) ──────────────
  await page.getByTestId('record-amount').fill('1050000000');
  await page.getByTestId('record-vat').selectOption('INCLUSIVE');
  const drafted = page.waitForResponse(
    (one) => one.url().endsWith('/draft') && one.request().method() === 'POST',
  );
  await expect(page.getByTestId('worksheet-primary')).toHaveText('투찰 예정 초안');
  await page.getByTestId('worksheet-primary').click();
  await page.getByTestId('bid-confirm-accept').click();
  expect((await drafted).status()).toBe(200);

  // ── 두 번째 로그아웃·재방문: **초안까지** 이어 쓴다 ──────────────────────────
  const signedOutAgain = page.waitForResponse(
    (one) => one.url().endsWith('/api/session') && one.request().method() === 'DELETE',
  );
  await page.getByTestId('sign-out').click();
  expect((await signedOutAgain).status()).toBe(204);
  await expect(page.getByTestId('screen-login')).toBeVisible();
  await page.context().clearCookies();
  await page.evaluate(() => {
    window.localStorage.clear();
    window.sessionStorage.clear();
  });
  await page.reload();
  await signIn(page);
  await page.goto(worksheetUrl);
  await expect(page.getByTestId('screen-worksheet')).toBeVisible();

  // 담아 둔 초안이 **폼을 다시 채웠다**.
  await expect(page.getByTestId('record-amount')).toHaveValue('1050000000');
  await expect(page.getByTestId('record-vat')).toHaveValue('INCLUSIVE');
  // 「담아 둔 초안이 없습니다」가 **서지 않는다** — 있는 초안을 없다고 말하지 않는다.
  await expect(page.getByTestId('draft-amount-not-readable')).toHaveCount(0);
  // 그리고 그 상태(`BID_PLANNED`)에는 재요청 자리가 **없다** — 음성 대조. 표가 요청 상태로 두지
  // 않은 건에 그 자리를 그리면 「다시 확인」이 아무 데나 서게 된다.
  await expect(page.getByTestId('grounds-reask')).toHaveCount(0);

  // ── 셋째 방문: **제출로 기록한 뒤** 또 한 번 버리고, 읽는 얼굴을 잰다 ────────────
  /**
   * 앞 판의 이 여정은 **초안 금액·과세**에서 끝났다. 기록 쪽 네 칸
   * (금액·과세·추첨번호·메모)이 서버에 남아 다시 그려지는지는 여정 밖이었고, 그 네 칸을 그리는
   * 자리는 종단 상태에서 **입력이 걷힌 뒤** 서는 읽기 전용 얼굴이다 — 즉 이 arm 이 지나지 않으면
   * 그 얼굴의 복원은 jsdom 이중체로만 재어진다(서버에 남았는지는 미측정이다).
   */
  await page.getByTestId('record-draw-numbers').fill('3, 11');
  await page.getByTestId('record-memo').fill('현장 확인 완료');
  const recorded = page.waitForResponse(
    (one) => one.url().endsWith('/record') && one.request().method() === 'POST',
  );
  await expect(page.getByTestId('worksheet-primary')).toHaveText('제출함');
  await page.getByTestId('worksheet-primary').click();
  expect((await recorded).status(), '제출함 쓰기 응답').toBe(200);
  await expect(page.getByTestId('write-failure')).toHaveCount(0);

  const signedOutThird = page.waitForResponse(
    (one) => one.url().endsWith('/api/session') && one.request().method() === 'DELETE',
  );
  await page.getByTestId('sign-out').click();
  expect((await signedOutThird).status()).toBe(204);
  await expect(page.getByTestId('screen-login')).toBeVisible();
  await page.context().clearCookies();
  await page.evaluate(() => {
    window.localStorage.clear();
    window.sessionStorage.clear();
  });
  await page.reload();
  await signIn(page);
  await page.goto(worksheetUrl);
  await expect(page.getByTestId('screen-worksheet')).toBeVisible();

  // 적은 네 칸이 **읽는 얼굴로** 돌아왔다 — 입력은 걷혔고(다음 전이가 없다) 값은 남았다.
  await expect(page.getByTestId('saved-amount')).toContainText('1,050,000,000');
  await expect(page.getByTestId('saved-vat')).toContainText('부가세 포함');
  await expect(page.getByTestId('saved-draw-numbers')).toContainText('3, 11');
  await expect(page.getByTestId('saved-memo')).toContainText('현장 확인 완료');
  // 그리고 그 값을 **제출 기록이라고** 말한다 — 있는 기록을 초안으로도, 부재로도 접지 않는다.
  await expect(page.getByTestId('saved-record-note')).toContainText('제출로 기록한 값입니다');
  await expect(page.getByTestId('record-amount')).toHaveCount(0);

  expect(reEvaluations, '되살림이 아니라 재평가였다').toStrictEqual([]);
  expect(watched.outside).toStrictEqual([]);
  expect(watched.unexpectedSameOrigin, '문서·번들 자산 밖의 같은 출처 요청').toStrictEqual([]);
  assertOnlyAllowedOperations(watched.apiPaths);
});
