import { expect, test, type Page } from '@playwright/test';

import { SUGGESTION_ORDER_CONTROL_LABEL, SUGGESTION_ORDER_LABEL } from '../../src/display/noticeDisplay';
import type { SuggestionOrder } from '../../src/api/queries';
import {
  cancelEditSessionQuietly,
  clearStrategyTerms,
  expectNoHorizontalOverflow,
  signIn,
  type NoticeRow,
} from './shared';
import { teardownMessage, teardownStep } from './teardown';
import { TEXT_RATIO } from '../../scripts/contrast.mjs';
import { measureContrastInPage } from './contrastMeasure';
import { measureInPage, MIN_TOUCH_PX } from './touchMeasure';

/**
 * **제안 목록의 차례를 화면에서 고른다**(M18/18C 화면 걸음 · 계약 D-9).
 *
 * **왜 여정인가.** 재는 것이 「고른 값이 **요청에 실려** 서버의 차례를 바꾸는가」다. 단위의 이중체는
 * 그 질문에 답할 수 없다 — 인자를 받는 쪽이 이중체이기 때문이다. 이 여정은 고른 값에서 출발해
 * 실 서버의 정렬을 지나 **그려진 카드의 차례**까지 한 줄로 잇고, 기대값을 **그 실행의 응답**에서
 * 읽는다(spec 에 적지 않는다).
 *
 * **감시 조건을 API 로 세우는 까닭.** 이 계정은 기본적으로 감시 조건이 없어 제안이 비고, 그러면
 * 조작 자체가 서지 않는다(계약 D-5). 그 조건을 **화면으로** 세우는 걸음은 편집 세션의 네 단계
 * (열기 · 값 · 확인 화면 · 적용)이고 그 자리는 설정 여정이 이미 든다 — 여기 옮겨 적으면 중복
 * 래칫의 web 축(한도 0)에 걸리고, 무엇보다 **이 여정의 과녁이 아니다**. 그래서 조건은 그 화면이
 * 부르는 같은 operation 으로 세우고, 재는 것은 **정렬 조작** 하나로 둔다.
 */
/** 이 조작의 표지 — 네 자리가 같은 글자를 적지 않게 한 자리에 둔다. */
const ORDER_CONTROL_TEST_ID = 'suggestion-order';

const KEYWORD_FIELD = 'REQUIRED_KEYWORD';
const WATCH_TERM = '합성';

interface Listing {
  readonly rows: readonly NoticeRow[];
  readonly sort: string | null;
}

/**
 * 감시 조건을 세운다 — 이 여정의 **앞 조건**이고 과녁이 아니다.
 *
 * **어느 단계에서 실패해도 연 세션을 닫는다**(계약 D-15 ⓐ). 남으면 뒤 spec 의 편집이 막힌다 —
 * 그 자리는 서버의 「버려진 세션」 소관이라 이 레인이 치워야 한다. 값 단계의 응답도 본다(앞 판은
 * 보지 않아, 값이 서지 않은 채 확인으로 넘어가면 조용히 지나갔다).
 *
 * **시작 값을 돌려준다** — 뒷정리가 「빈 값으로 지운다」가 아니라 **그 값으로 되돌리게** 하려는
 * 것이다(둘은 같지 않다 · 계약 D-15 ⓒ).
 */
async function watchFor(page: Page, term: string): Promise<readonly string[]> {
  const csrf = ((await (await page.request.get('/api/session')).json()) as { readonly csrf: string }).csrf;
  const headers = { 'X-Operator-Csrf': csrf };
  const strategy = (await (await page.request.get('/api/strategy')).json()) as {
    readonly revision: number;
    readonly requiredKeywordTerms?: readonly string[];
  };
  const before = strategy.requiredKeywordTerms ?? [];
  const opened = await page.request.post('/api/strategy/edit-sessions', { headers, data: { field: KEYWORD_FIELD } });
  expect(opened.ok(), '편집 세션을 열지 못했다 — 남은 세션이 있는지 보라').toBe(true);
  const { sessionId } = (await opened.json()) as { readonly sessionId: string };
  const stamp = Date.now();
  try {
    const valued = await page.request.post(`/api/strategy/edit-sessions/${sessionId}/value`, {
      headers,
      data: { commandId: `order-value-${stamp}`, field: KEYWORD_FIELD, terms: [term] },
    });
    expect(valued.ok(), `감시 조건의 값을 보내지 못했다(${valued.status()})`).toBe(true);
    const applied = await page.request.post(`/api/strategy/edit-sessions/${sessionId}/confirm`, {
      headers,
      data: { commandId: `order-confirm-${stamp}`, seenRevision: strategy.revision },
    });
    expect(applied.ok(), `감시 조건을 적용하지 못했다(${applied.status()})`).toBe(true);
  } catch (thrown) {
    // **연 세션을 닫고 원래 실패를 다시 던진다** — 치우느라 진단을 덮지 않는다(그 도우미가 삼킨다).
    await cancelEditSessionQuietly(page, sessionId, headers, `order-cancel-${stamp}`);
    throw thrown;
  }
  return before;
}

/**
 * 조작을 바꾸고 **그 바꿈이 낳은 응답**을 받는다.
 *
 * 약속을 **바꾸기 전에** 건다 — 바꾼 뒤에 걸면 그 사이의 응답을 놓친다. 문서를 갈아 치우는 걸음은
 * 이 사이에 없다(같은 화면의 질의 하나가 다시 도는 것뿐이다).
 */
async function pick(page: Page, value: SuggestionOrder): Promise<Listing> {
  const read = page.waitForResponse(
    (one) => one.url().includes('/api/suggestions') && one.request().method() === 'GET' && one.status() === 200,
  );
  // **이름표로 고른다** — 운영자가 보는 글자에서 출발해야 「그 이름표가 그 거동을 낸다」가 선다
  // (값으로 고르면 이름표가 엇바뀌어도 이 여정이 초록이다).
  await page.getByTestId(ORDER_CONTROL_TEST_ID).selectOption({ label: SUGGESTION_ORDER_LABEL[value] });
  const response = await read;
  return {
    rows: (await response.json()) as readonly NoticeRow[],
    sort: new URL(response.url()).searchParams.get('sort'),
  };
}

/** 그려진 제안 카드의 차례 — 표지로 읽는다(조상 탐색을 하지 않는다). */
async function drawnOrder(page: Page): Promise<readonly string[]> {
  return page.evaluate(() =>
    [...document.querySelectorAll('[data-testid^="suggestion-card-"]')].map((one) =>
      (one as HTMLElement).dataset.testid!.replace('suggestion-card-', ''),
    ),
  );
}

/** 원이고 금액이 있는 건들의 금액 — 정렬 키가 그 집합에서만 뜻을 가진다(서버의 그 비교자). */
const sortableAmountsOf = (rows: readonly NoticeRow[]): readonly number[] =>
  rows
    .filter((one) => one.baseAmountWon !== null && one.baseAmountCurrency === 'KRW')
    .map((one) => one.baseAmountWon!);

test.describe.configure({ mode: 'serial' });

/**
 * **세운 감시 조건을 되돌린다 — teardown 에서**(공유 하네스의 전역 상태).
 *
 * 그 조건은 **전역 전략**이고 제안 목록의 빈 얼굴을 바꾼다. 남겨 두면 뒤 여정이 **남의 잔류로**
 * 깨진다 — 실제로 그랬다: 이 spec 을 단독으로 셋 돌릴 때는 초록이었는데 전건에서 둘이 붉었다
 * (홈의 「감시 조건이 없다」 빈 얼굴이 서지 않았고, 시작 화면의 미리보기가 목록을 그리며 작은
 * 링크를 하나 더 내 터치 타깃 전수가 하한에 걸렸다). **단독 초록은 그 잔류를 보지 못한다.**
 *
 * 본문이 아니라 teardown 인 까닭: 본문 어느 단언이 깨져도 되돌림이 돌아야 한다.
 */
test.afterEach(async ({ page }) => {
  const reverted = await teardownStep('이 여정의 전역 감시 조건을 되돌리다', () =>
    clearStrategyTerms(
      page,
      KEYWORD_FIELD,
      (strategy) => (strategy.requiredKeywordTerms as readonly string[] | undefined) ?? [],
    ),
  );

  // **던진 것이 먼저 선다** — 던졌으면 아래 갈래가 전부 거짓이 되고 진단이 「남겼다」로 옮겨 간다.
  expect(reverted.failure, teardownMessage('되돌림이 던졌다', reverted)).toBeNull();
  // **세션이 없어 되돌릴 것이 없는 경우는 실패가 아니다**(계약 D-15 ⓑ) — 로그인 전에 죽은 실행이다.
  expect(
    reverted.value?.kind === 'reverted' || reverted.value?.kind === 'no-session',
    `감시 조건을 되돌리지 못했다: ${reverted.value !== null && 'why' in reverted.value ? reverted.value.why : ''}`,
  ).toBe(true);
});

test('금액 순을 고르면 요청이 그 인자를 싣고 그려진 차례가 응답의 차례와 같다', async ({ page }) => {
  await signIn(page);
  const before = await watchFor(page, WATCH_TERM);
  /*
    **시작 값이 비어 있었다는 전제를 단언한다**(계약 D-15 ⓒ). 뒷정리는 그 조건을 **지운다** —
    비어 있지 않았다면 지우는 것이 「되돌리기」가 아니라 **남의 값을 버리는 일**이 된다. 이 하네스의
    계정은 감시 조건 없이 시작하므로 그 전제가 참이고, 참이 아니게 되는 날 여기가 먼저 말한다.
  */
  expect(before, '시작 값이 비어 있지 않다 — 뒷정리의 「지운다」가 되돌리기가 아니게 된다').toStrictEqual([]);
  await page.reload();

  // 전제 — 제안이 서야 조작이 선다(계약 D-5).
  const control = page.getByTestId(ORDER_CONTROL_TEST_ID);
  await expect(control, '감시 조건을 세웠는데 제안이 서지 않았다').toBeVisible();

  /*
    **이 조작의 터치 크기와 넘침은 여기서 잰다**(계약 D-12 · verifier V-1 · cr M-2).

    그 화면의 기존 터치 게이트들은 **감시 조건이 없는 계정**으로 돌아 제안이 비고, 그러면 이
    조작이 서지 않는다 — 조작을 손톱만 하게 줄여도 그 게이트 열셋이 전부 초록이었다(검증자의
    실측). 조작이 **실제로 서는** 자리는 이 여정뿐이므로 여기가 그 자리다.

    하한과 재는 식은 **그 게이트에서 들여온다**(수를 다시 적지 않는다 — 한쪽만 느슨해지는 길).
  */
  await page.setViewportSize({ width: 390, height: 844 });
  const measured = await page.evaluate(measureInPage);
  const box = measured.targets.find((one) => one.testId === ORDER_CONTROL_TEST_ID);

  expect(box, '좁은 폭에서 정렬 조작을 재지 못했다 — 서 있지 않거나 표지가 바뀌었다').toBeDefined();
  expect(Math.min(box!.width, box!.height), `정렬 조작의 변이 ${MIN_TOUCH_PX}px 하한에 못 미친다`).toBeGreaterThanOrEqual(MIN_TOUCH_PX);
  expect(measured.offscreen, '좁은 폭에서 뷰포트 밖으로 나간 타깃이 있다').toStrictEqual([]);
  expectNoHorizontalOverflow(measured.overflow, '정렬 조작이 선 좁은 폭의 홈');

  /*
    **어두운 판에서도 이 조작의 대비를 잰다**(M18 후속 묶음 · 계약 D-6′).

    그 화면의 대비 게이트는 **감시 조건이 없는 계정**으로 돌아 제안이 비고, 그러면 이 조작이
    서지 않아 **아무것도 재지 못한다**(터치에서 겪은 것과 같은 자리다). 그 게이트의 상태 표에 새
    상태를 세우는 값은 크다 — 두 레인이 그 표를 함께 읽고, 전역 상태를 되돌릴 자리가 없다.
    그래서 조작이 **실제로 서는** 이 spec 이 그 게이트의 **재는 함수와 문턱을 들여와** 잰다
    (수와 식을 다시 적지 않는다).

    두 판 모두 돈다 — 한 판에서만 못 미치는 색이 실제로 있었다(그 게이트가 두 판을 도는 까닭).
  */
  for (const mode of ['light', 'dark'] as const) {
    await page.emulateMedia({ colorScheme: mode });
    const contrast = await page.evaluate(measureContrastInPage);
    /*
      **이름표도 범위다**(계약 D-21). 조작의 글자만 추리면 그 **이름표**가 빠진다 — 그 글자는
      `<label>` 안의 형제라 표지 사슬에 조작의 `testId` 가 없다. 둘은 같은 묶음으로 서므로 한쪽만
      재면 다른 쪽이 어두운 판에서 무너져도 조용하다. 이름표는 **표시층의 그 상수**로 집는다
      (글자를 다시 적지 않는다).
    */
    const mine = contrast.texts.filter(
      (one) => one.where.includes(`#${ORDER_CONTROL_TEST_ID}`) || one.text === SUGGESTION_ORDER_CONTROL_LABEL,
    );

    /*
      **비공허를 둘로 나눠 센다**(계약 D-25). 합쳐 세면 **이름표 하나가 그 가드를 채운다** —
      값 글자를 집는 선택자가 빗나가도 조용히 통과했다(실측: 필터의 조작 표지를 다른 이름으로
      바꾸니 그대로 지나갔다. 이름표를 범위에 넣기 전에는 같은 변이가 붉었다). 두 축을 각각
      **비교 앞에** 세운다.
    */
    expect(
      mine.some((one) => one.where.includes(`#${ORDER_CONTROL_TEST_ID}`)),
      `${mode}: 조작의 값 글자를 재지 못했다`,
    ).toBe(true);
    expect(
      mine.some((one) => one.text === SUGGESTION_ORDER_CONTROL_LABEL),
      `${mode}: 조작의 이름표를 재지 못했다`,
    ).toBe(true);
    expect(
      mine
        .filter((one) => one.ratio < TEXT_RATIO)
        .map((one) => `${one.where} "${one.text}" ${one.foreground}/${one.background} ${one.ratio}`),
      `${mode}: 정렬 조작의 글자가 ${TEXT_RATIO}:1 에 못 미친다`,
    ).toStrictEqual([]);
  }
  await page.emulateMedia({ colorScheme: 'light' });

  const high = await pick(page, 'BASE_AMOUNT_DESC');

  // ⓐ **그 요청이 인자를 싣는다**.
  expect(high.sort, '금액 순을 골랐는데 요청에 그 인자가 없다').toBe('BASE_AMOUNT_DESC');
  expect(high.rows.length, '제안이 비어 아래 단언이 공허하다').toBeGreaterThan(1);

  // ⓑ **그려진 차례 == 그 실행의 응답의 차례**(기대값을 spec 에 적지 않는다).
  await expect
    .poll(async () => (await drawnOrder(page)).join(','))
    .toBe(high.rows.map((one) => one.noticeNumber).join(','));

  // ⓒ **그 응답의 금액이 그 방향으로 단조**다. 금액이 없거나 원이 아닌 건은 서버가 **뒤로** 보내므로
  //    단조는 정렬 키를 가진 건들 위에서만 말한다.
  const descending = sortableAmountsOf(high.rows);
  expect(descending.length, '정렬 키를 가진 건이 둘 미만이라 단조를 말할 수 없다').toBeGreaterThan(1);
  expect([...descending].sort((left, right) => right - left)).toStrictEqual([...descending]);

  const low = await pick(page, 'BASE_AMOUNT_ASC');

  expect(low.sort).toBe('BASE_AMOUNT_ASC');
  const ascending = sortableAmountsOf(low.rows);
  expect([...ascending].sort((left, right) => left - right)).toStrictEqual([...ascending]);
  // **차례를 바꿨는데 건수가 변하면 그것은 정렬이 아니다**(서버의 그 사실).
  expect(low.rows.length).toBe(high.rows.length);
  // 두 차례가 **실제로 다르다** — 같으면 위 단조가 둘 다 참이어도 아무것도 재지 못한다.
  expect(low.rows.map((one) => one.noticeNumber)).not.toStrictEqual(high.rows.map((one) => one.noticeNumber));

  // **기본으로 돌아온다** — 고른 값은 이 방문의 화면 상태라 전역에 남기는 것이 없다(계약 D-9).
  const back = await pick(page, 'DEADLINE_SOON');

  expect(back.sort, '기본으로 돌아왔는데 요청이 인자를 싣는다').toBeNull();
});
