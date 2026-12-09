import { expect, test, type Page } from '@playwright/test';

import { TEXT_RATIO } from '../../scripts/contrast.mjs';

import { JOURNEY_SCREENS, statesOf } from './screens';
import { measureContrastInPage } from './contrastMeasure';
import { signIn } from './shared';

/**
 * **대비 게이트의 둘째 층**(M18/18R-2 · 계약 D-3′ⓑ) — 화면 전수에 **보이는 글자**의 전경·배경을
 * 브라우저의 계산값으로 재고, 하한에 못 미치는 자리를 전부 낸다.
 *
 * 첫째 층(`scripts/stylesheet-colors.test.mjs`)은 스타일시트를 읽으므로 **유틸리티 클래스가 나르는
 * 전경**과 **불투명도가 만든 색**을 볼 수 없다. 사후 리뷰의 둘이 그 구멍으로 CI 를 지나갔다:
 * H-6(불투명도 60% 가 취소 카드의 글자를 2.5:1 로 떨어뜨렸다) · M-13(유틸리티가 나른 강조색이 다른
 * 어조의 면 위에서 4.30:1 이었다). 두 층이 겹쳐 닫는다.
 *
 * **하한은 하나다** — 본문 글자의 기준(WCAG AA)이고 큰 글자 예외를 쓰지 않는다. 그 선언은 첫째
 * 층과 **같은 상수**에서 온다(사본을 두지 않는다).
 *
 * **두 판에서 돈다**: 사후 리뷰가 찾은 넷 가운데 하나는 밝은 판에서만, 하나는 어두운 판에서만
 * 무너졌다 — 한 판만 재면 그 가운데 하나를 지나보낸다.
 *
 * 재지 않는 것(설계 검토의 경계): 여정의 fixture 가 그리지 않는 상태의 글자 · hover·focus 같은
 * 순간 상태 · 그림 속 글자 · 이 게이트와 화면 표를 고치는 저자. 카드·도장의 테두리는 첫째 층의
 * D-3a 대로 측정 밖이다.
 */
const NARROW = { width: 390, height: 844 } as const;

test.use({ viewport: { ...NARROW } });

/**
 * 모집단이 **한 쌍으로 접히지 않았는가**. 한 화면에 서로 다른 (전경, 배경) 쌍이 이만큼은 선다 —
 * 전경을 전부 한 색으로 돌리는 변이는 이 하한에서 먼저 멈춘다.
 */
const MIN_DISTINCT_PAIRS = 2;

async function sweep(page: Page, where: string, floor: number, exempt: number) {
  const measured = await page.evaluate(measureContrastInPage);
  const failing = measured.texts.filter((one) => one.ratio < TEXT_RATIO);

  // ① **비공허가 비교 앞에 선다** — 「보이는 글자」 필터가 집합을 비우면 아래 전수 단언은 조용히
  //    초록이 된다(공집합의 모든 원소가 어떤 기준이든 넘는다).
  expect(
    measured.texts.length,
    `${where}: 보이는 글자 ${measured.texts.length} 이 하한 ${floor} 에 못 미친다`,
  ).toBeGreaterThanOrEqual(floor);
  expect(
    measured.distinctPairs,
    `${where}: 서로 다른 색 쌍이 ${measured.distinctPairs} 뿐이다 — 모집단이 한 쌍으로 접혔다`,
  ).toBeGreaterThanOrEqual(MIN_DISTINCT_PAIRS);

  // ② 전수 — 이름으로 고르지 않는다.
  expect(
    failing.map((one) => `${one.where} "${one.text}" ${one.foreground}/${one.background} ${one.ratio} (${one.fontSize})`),
    `${where}: 보이는 글자가 ${TEXT_RATIO}:1 에 못 미친다`,
  ).toStrictEqual([]);

  // ③ **모집단 밖으로 센 수는 하한이 아니라 등식이다**(D-13 ⓑ). 비활성 컨트롤의 글자를 빼는 것은
  //    기준 자신의 예외지만 **그 예외가 새 우회다** — 글자를 비활성으로 표시하면 모집단에서
  //    사라진다. 등식이라 늘어나면 붉고, 새 예외는 화면 표의 그 선언을 고치는 일로 드러난다.
  expect(
    measured.inactive,
    `${where}: 모집단 밖으로 센 비활성 글자가 ${measured.inactive} 인데 화면 표의 선언은 ${exempt} 이다`,
  ).toBe(exempt);

  return measured;
}

test('보이는 글자 전수가 두 판에서 기준을 넘는다', async ({ page }) => {
  await signIn(page);

  let swept = 0;
  for (const screen of JOURNEY_SCREENS) {
    for (const state of statesOf(screen)) {
      for (const mode of ['light', 'dark'] as const) {
        await page.emulateMedia({ colorScheme: mode });
        await page.goto(screen.path);
        await expect(page.getByTestId(screen.ready)).toBeVisible();
        await state.enter(page);
        await page.waitForLoadState('networkidle');
        const label = `${screen.slotId}${state.id === '' ? '' : `(${state.id})`}/${mode}`;
        const measured = await sweep(page, label, state.contrastMinCount, state.inactiveTextCount);
        swept += measured.texts.length;
      }
    }
  }

  // 화면을 하나도 돌지 못했으면 위의 모든 단언이 공허하다.
  expect(swept, '어느 화면에서도 글자를 세지 못했다').toBeGreaterThan(100);
});

/**
 * **음성 대조** — 떨어뜨린 쌍 하나를 심어 그 층이 **실제로 붉는가**를 같은 spec 이 잰다.
 *
 * 이 축이 없으면 「위반 0」은 「막았다」와 「아무것도 보지 않았다」를 가르지 못한다. 심는 자리는
 * 출하 클래스가 아니라 **그 페이지에 얹은 규칙**이라 트리를 건드리지 않는다.
 */
test('떨어뜨린 쌍을 심으면 그 층이 붉는다 — 음성 대조', async ({ page }) => {
  await signIn(page);
  await page.emulateMedia({ colorScheme: 'light' });
  await page.goto('/');
  await expect(page.getByTestId('screen-home')).toBeVisible();
  await page.waitForLoadState('networkidle');

  // 심기 **전**에 초록임을 확인한다 — 심은 뒤의 빨강이 이 심기 때문임을 그 둘이 함께 든다.
  const before = await sweep(page, 'home/light(심기 전)', 1, 0);

  await page.addStyleTag({
    content: '[data-testid="home-header"] * { color: #bfbfbf !important; background-color: #ffffff !important; }',
  });
  await page.waitForTimeout(100);

  const after = await page.evaluate(measureContrastInPage);
  const failing = after.texts.filter((one) => one.ratio < TEXT_RATIO);

  expect(failing.length, '떨어뜨린 쌍을 심었는데 이 층이 보지 못했다').toBeGreaterThan(0);
  expect(before.texts.length, '심기 전에 센 글자가 없다').toBeGreaterThan(0);
  expect(
    failing.every((one) => one.where.includes('#home-header')),
    `심은 자리 밖이 붉었다: ${failing.map((one) => one.where).join(' · ')}`,
  ).toBe(true);
});

/**
 * **불투명도로 흐린 글자도 받는다**(사후 리뷰 H-6 의 축) — 첫째 층이 볼 수 없는 자리다.
 *
 * 18R-1 이 그 꼴을 걷었으므로 출하 트리에는 없다. 이 대조가 드는 것은 「그 꼴이 돌아오면 이 층이
 * 붉는다」이고, 구조 단언(불투명도 클래스 부재)과 겹쳐 닫는다.
 */
test('불투명도로 흐린 글자를 심으면 붉는다 — 음성 대조', async ({ page }) => {
  await signIn(page);
  await page.emulateMedia({ colorScheme: 'light' });
  await page.goto('/');
  await expect(page.getByTestId('screen-home')).toBeVisible();
  await page.waitForLoadState('networkidle');

  await page.addStyleTag({ content: '[data-testid="home-header"] { opacity: 0.35; }' });
  await page.waitForTimeout(100);

  const measured = await page.evaluate(measureContrastInPage);
  const failing = measured.texts.filter((one) => one.ratio < TEXT_RATIO);

  expect(failing.length, '불투명도 사슬을 심었는데 이 층이 보지 못했다').toBeGreaterThan(0);
  expect(
    failing.every((one) => one.where.includes('#home-header')),
    `심은 자리 밖이 붉었다: ${failing.map((one) => one.where).join(' · ')}`,
  ).toBe(true);
});

/**
 * **비활성 컨트롤의 예외가 상태로 선다 — 양성·음성 한 쌍**(M18/18R-2).
 *
 * 기준 자신이 그 예외를 든다(WCAG 1.4.3 — 「비활성 사용자 인터페이스 구성요소의 일부인 글자」).
 * 실측으로 찾은 자리가 있다: 비밀번호 바꾸기 버튼이 **비활성일 때** 공유 버튼의 표지(반투명)로
 * 3.31:1 이었다. 그것을 위반으로 세면 게이트가 기준이 요구하지 않는 것을 요구하고, 만족시키는
 * 길은 **비활성의 표지를 바꾸는 것**뿐이다(이 slice 는 보이는 것을 바꾸지 않는다).
 *
 * 예외가 **조용하지 않게** 세 쪽을 함께 잰다 — 같은 색·같은 글자를:
 *
 *  · **비활성** 컨트롤에 심으면 빠지고(빠진 수가 늘고),
 *  · **살아 있는** 컨트롤에 심으면 걸리고,
 *  · **그 속성만** 단 컨트롤(`aria-disabled`)에 심으면 **걸린다**(D-13 ⓐ).
 *
 * 셋째가 요점이다: 그 속성은 보조기기에게 비활성을 말하지만 브라우저의 상태를 바꾸지 않는다.
 * 그것으로 모집단을 열 수 있다면 **속성 하나로** 이 게이트를 끌 수 있다 — 예외는 브라우저가 아는
 * 상태에만 선다.
 */
test('비활성 컨트롤은 모집단 밖이고 살아 있는·속성만 단 컨트롤은 걸린다', async ({ page }) => {
  await signIn(page);
  await page.emulateMedia({ colorScheme: 'light' });
  await page.goto('/');
  await expect(page.getByTestId('screen-home')).toBeVisible();
  await page.waitForLoadState('networkidle');

  const plant = async (how: 'live' | 'disabled' | 'aria') =>
    page.evaluate((mode) => {
      document.querySelector('[data-plant]')?.remove();
      const host = document.querySelector('[data-testid="screen-home"]');
      const button = document.createElement('button');
      button.setAttribute('data-plant', '');
      button.setAttribute('data-testid', 'plant-probe');
      button.type = 'button';
      button.textContent = '심은 글자';
      button.style.color = '#bfbfbf';
      button.style.backgroundColor = '#ffffff';
      button.style.display = 'inline-block';
      button.style.padding = '8px';
      if (mode === 'disabled') {
        button.disabled = true;
      }
      if (mode === 'aria') {
        button.setAttribute('aria-disabled', 'true');
      }
      host?.append(button);
    }, how);

  const probeOf = (measured: ReturnType<typeof measureContrastInPage>) =>
    measured.texts.filter((one) => one.where.includes('#plant-probe'));

  await plant('disabled');
  const whenDisabled = await page.evaluate(measureContrastInPage);

  await plant('live');
  const whenEnabled = await page.evaluate(measureContrastInPage);

  await plant('aria');
  const whenAria = await page.evaluate(measureContrastInPage);

  // **음성** — 브라우저가 아는 비활성이면 모집단 밖이고, 빠진 수가 그 사실을 센다.
  expect(probeOf(whenDisabled)).toStrictEqual([]);
  expect(whenDisabled.inactive, '비활성 글자를 세지 않았다').toBe(whenEnabled.inactive + 1);

  // **양성 ①** — 같은 색·같은 글자가 살아 있는 컨트롤에서는 걸린다.
  const caught = probeOf(whenEnabled);
  expect(caught, '살아 있는 컨트롤의 떨어뜨린 쌍을 보지 못했다').toHaveLength(1);
  expect(caught[0]!.ratio).toBeLessThan(TEXT_RATIO);

  // **양성 ②** — `aria-disabled` **만** 단 컨트롤은 모집단에 **남고** 하한 미달로 걸린다.
  //    빠진 수도 늘지 않는다(그 속성으로는 예외가 서지 않는다).
  const ariaCaught = probeOf(whenAria);
  expect(ariaCaught, '그 속성만 단 컨트롤이 모집단에서 빠졌다 — 속성 하나로 게이트가 열린다').toHaveLength(1);
  expect(ariaCaught[0]!.ratio).toBeLessThan(TEXT_RATIO);
  expect(whenAria.inactive, '그 속성만으로 빠진 수가 늘었다').toBe(whenEnabled.inactive);
});

/**
 * **글자 크기가 사용자의 설정을 따른다**(계약 D-4′ · 사후 리뷰 M-21).
 *
 * 뿌리 크기를 올리고 **비율**을 단언한다 — 수를 손으로 적지 않는다. 착수 실측(이 slice 전): 여섯
 * 화면의 보이는 글자 299 가운데 **99 가 뿌리를 따르지 않았다**(그 크기별 계수가 px 리터럴 목록과
 * 정확히 일치했다).
 *
 * *알려진 제한*: 이것은 브라우저의 「기본 글자 크기」 환경설정 자체가 아니라 그 설정이 작용하는
 * **같은 기계**(뿌리의 `rem` 기준)를 흔든다 — Playwright 에 그 환경설정을 바꾸는 API 가 없다.
 *
 * 같은 훑기를 쓰는 자리라 이 spec 에 둔다(하네스가 하나다 — 계약의 「하네스 레인 변경」).
 */
const ROOT_SCALE = 1.25;

test('뿌리 글자 크기를 키우면 글자가 함께 커진다', async ({ page }) => {
  await signIn(page);
  await page.emulateMedia({ colorScheme: 'light' });

  let counted = 0;
  const fixed: string[] = [];
  for (const screen of JOURNEY_SCREENS) {
    await page.goto(screen.path);
    await expect(page.getByTestId(screen.ready)).toBeVisible();
    await page.waitForLoadState('networkidle');

    const sizes = await page.evaluate(
      async ([scale]) => {
        const read = () =>
          new Map(
            [...document.querySelectorAll('body *')]
              .filter((node) => {
                const own = [...node.childNodes]
                  .filter((one) => one.nodeType === Node.TEXT_NODE)
                  .map((one) => (one.textContent ?? '').trim())
                  .join('');
                if (own === '') {
                  return false;
                }
                const box = node.getBoundingClientRect();
                return box.width > 1 && box.height > 1;
              })
              .map((node, at) => [`${at}:${node.tagName.toLowerCase()}`, getComputedStyle(node).fontSize]),
          );
        const root = document.documentElement;
        const before = read();
        const base = Number.parseFloat(getComputedStyle(root).fontSize);
        root.style.fontSize = `${base * (scale as number)}px`;
        await new Promise((settle) => requestAnimationFrame(() => requestAnimationFrame(settle)));
        const after = read();
        root.style.fontSize = '';
        return [...before.entries()].map(([key, value]) => ({ key, before: value, after: after.get(key) ?? '' }));
      },
      [ROOT_SCALE] as const,
    );

    for (const row of sizes) {
      if (row.after === '') {
        continue;
      }
      counted += 1;
      const ratio = Number.parseFloat(row.after) / Number.parseFloat(row.before);
      if (Math.abs(ratio - ROOT_SCALE) > 0.02) {
        fixed.push(`${screen.slotId} ${row.key} ${row.before} → ${row.after}`);
      }
    }
  }

  // **비공허가 비교 앞에 선다** — 글자를 하나도 못 읽었으면 아래 전수 단언이 공집합 위에서 참이다.
  expect(counted, '뿌리를 흔들어 잰 글자가 없다').toBeGreaterThan(100);
  expect(fixed, '뿌리 글자 크기를 따르지 않는 글자가 있다 — 절대 단위로 박힌 자리다').toStrictEqual([]);
});
