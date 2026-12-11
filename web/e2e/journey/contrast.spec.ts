import { expect, test, type Page } from '@playwright/test';

import { NUMERIC_FIGURE_TOKEN, TEXT_RATIO, contrastOf } from '../../scripts/contrast.mjs';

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
        /**
         * **키는 자리 번호가 아니라 노드를 가리킨다**(cr r1 L-3 · 계약 D-18). 앞 판은 훑기 순서의
         * 번호를 키로 썼다 — 뿌리를 흔든 뒤 재배치로 「글자를 담은 노드」 집합이 한 칸 바뀌면
         * 그 뒤 행이 **한 칸 밀려 짝이 어긋난 채로** 비교된다(끝쪽만 빈 값으로 건너뛴다).
         * 같은 레인의 형제 모듈이 쓰는 꼴(`data-testid` 사슬)로 바꾼다 — 밀림이 사라진다.
         */
        const keyOf = (node: Element): string => {
          const chain: string[] = [];
          for (let el: Element | null = node; el !== null && el !== document.documentElement; el = el.parentElement) {
            const id = el.getAttribute('data-testid');
            chain.unshift(id !== null ? `#${id}` : el.tagName.toLowerCase());
          }
          return chain.join('>');
        };
        const read = () => {
          const seen = new Map<string, number>();
          return new Map(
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
              .map((node) => {
                // 같은 사슬이 여럿이면(목록의 형제) 그 안에서만 번호를 붙인다 — 집합이 한 칸
                // 바뀌어도 **다른 사슬의 행은 밀리지 않는다**.
                const chain = keyOf(node);
                const nth = (seen.get(chain) ?? 0) + 1;
                seen.set(chain, nth);
                return [`${chain}[${nth}]`, getComputedStyle(node).fontSize] as const;
              }),
          );
        };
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

/**
 * **시작하기의 잠긴 단계를 세운다**(M18/18B D-11 · 18R-2 가 이름 붙여 넘긴 자리).
 *
 * 18R-2 의 계약(D-13)은 비활성 예외의 술어를 `:disabled` 하나로 좁히면서, 출하 코드에 **그 꼴이
 * 한 자리 있다**고 적었다: 시작하기의 단계 버튼은 `disabled` 가 아니라 `aria-disabled` 를 쓴다
 * (포커스를 남겨 잠금 사유가 낭독되게 한 앞 판의 판단 — 그 둘은 **지금도 그대로**다). 그 속성은
 * 예외로 받지 **않기로** 했으므로 그 글자는 **모집단 안**인데, 여정의 그 화면 fixture 가 그
 * 상태에 닿지 않아 **한 번도 재어지지 않았다**.
 *
 * **M18/18R-3 이 흐림을 걷었다** — 앞 판은 그 속성에 불투명도 절반을 매달아 글자와 자기 면을 함께
 * 흐렸고, 그래서 네 색 쌍 전부가 하한에 못 미쳤다. 지금 잠금을 말하는 것은 자물쇠 그림이다.
 *
 * **전수 훑기에 섞지 않고 제 test 로 둔다.** 이유 둘이다: ⓐ 잠금은 **서버에 편집 세션을 연다** —
 * 그 상태를 전수 루프에 두면 다른 여정이 409 를 받는다(세션은 계정에 하나다). 그래서 이 test 가
 * **자기 세션을 닫는다**. ⓑ 화면 표의 하한·빠진 수는 **그 화면의 기본 상태**를 말하는 수이고,
 * 한 상태를 더하면 그 둘을 모든 자리에서 다시 재야 한다.
 *
 * 재는 함수는 **같은 하나**다(`measureContrastInPage`) — 새 술어를 만들지 않는다.
 *
 * **18B 의 실측은 「전수가 하한에 못 미친다」였고, 운영자가 그 꼴을 고치기로 정했다**
 * (M18/18R-3 · 계약 D-7). 불투명도를 걷고 면·글자색을 **열린 단계와 같게** 두었으므로 그 글자는
 * 이제 열린 단계와 **같은 쌍**이고, 잠금은 자물쇠 그림이 말한다. 그래서 이 test 가 드는 것이
 * 다섯으로 늘었다:
 *
 *  · 모집단 등식은 **그대로** — `aria-disabled` 로 표시한 잠금은 기준의 비활성 예외로 받지
 *    않는다(18R-2 D-13). 잠긴 단계 버튼 전수가 모집단 안이다.
 *  · 잠긴 단계 **밖**에서도 하나도 못 미치지 않는다(앞 판 그대로).
 *  · 못 미치는 수가 **0 이다** — 18B 의 「전수 미달」 등식이 뒤집힌 자리다.
 *  · 버튼의 계산된 불투명도가 **1 이다** — 흐림을 되살리는 편집은 여기서 멈춘다(위 대비 단언만
 *    두면 흐림을 **조금** 되살리는 꼴이 하한 위에 머물며 지나간다).
 *  · 그림의 계산된 선 색이 그 버튼의 계산된 **글자색과 같다** — 글자가 하한을 지나면 그림도
 *    지난다는 것을 이 등식이 진다(그림을 따로 재는 비글자 축을 세우지 않는다).
 *
 * 그리고 **누를 수 있다는 신호를 내지 않는다**를 음성·양성 한 쌍으로 잰다: 잠긴 동안 올려도 면이
 * 그대로이고, 잠금을 푼 **같은 버튼**에 올리면 면이 바뀐다(양성이 없으면 음성이 공허하다 — 면이
 * 아예 안 바뀌는 화면에서도 참이 된다).
 */
test('잠긴 단계의 글자가 하한을 넘고 자물쇠 표지가 글자색을 물려받는다 (D-7)', async ({ page }) => {
  await signIn(page);

  for (const mode of ['light', 'dark'] as const) {
    await page.emulateMedia({ colorScheme: mode });
    await page.goto('/start');
    await expect(page.getByTestId('screen-onboarding')).toBeVisible();

    // ── 잠금을 **세운다**: 전략 단계를 열고 편집 세션을 시작한다 ──────────────────
    await page.getByTestId('onboarding-step-BUDGET').click();
    await page.getByTestId('onboarding-step-body').getByRole('button', { name: '고치기' }).first().click();
    // 잠금의 증인 — 사유 줄이 서고 단계 버튼이 그 속성을 든다.
    await expect(page.getByTestId('onboarding-step-lock')).not.toBeEmpty();
    const locked = page.getByTestId('onboarding-step-BUSINESS_DETAILS');
    await expect(locked).toHaveAttribute('aria-disabled', 'true');
    await page.waitForLoadState('networkidle');

    const measured = await page.evaluate(measureContrastInPage);
    /*
      자리 키는 `#<testid>` 사슬이라 단계 버튼의 표지가 **대문자 단계 이름**으로 끝난다 —
      형제인 `#onboarding-step-body` · `#onboarding-step-lock` 은 소문자라 걸리지 않는다.
    */
    const lockedTexts = measured.texts.filter((one) => /#onboarding-step-[A-Z_]+/u.test(one.where));
    const stepButtons = await page.locator('button[data-testid^="onboarding-step-"]').count();

    /*
      **그 속성만으로는 빠지지 않는다**(18R-2 D-13 의 판단) — 잠긴 단계 버튼 **전수**가 모집단에
      있다. 수를 손으로 적지 않고 **그 페이지에서 센 버튼 수**와 등식으로 둔다: 하한으로 두면
      다섯 가운데 넷이 빠져도 초록이고, 상수로 두면 절이 늘 때 잡음으로 붉는다.

      **빠진 수(`inactive`)를 0 으로 재지 않는다**(실측에서 걸렸다 — 2 였다): 세션이 진행 중이면
      다른 칸의 「고치기」가 **진짜 `disabled`** 가 되고 그 글자는 기준 자신의 예외로 빠진다.
      여기서 묻는 것은 「`aria-disabled` 로 흐린 글자가 빠지지 않았는가」이고, 그 답은 위 등식이다.
    */
    expect(stepButtons, `단계 버튼이 없다(${mode}) — 아래 등식이 공허하다`).toBeGreaterThan(0);
    expect(
      lockedTexts.length,
      `잠긴 단계 ${stepButtons} 개 가운데 ${lockedTexts.length} 개만 모집단에 있다(${mode})`,
    ).toBe(stepButtons);

    /*
      **잠긴 단계의 글자가 하한을 넘는다**(계약 D-7 ⓐ). 18B 는 같은 자리에서 「전수가 못 미친다」를
      등식으로 못박아 두었다 — 운영자가 그 꼴을 고치기로 정했으므로 그 등식이 **먼저 붉고** 이렇게
      뒤집힌다. 잠긴 단계 밖의 축은 앞 판 그대로다.

      수를 손으로 적지 않는다 — 두 집합 모두 그 페이지에서 센 값이다.
    */
    const failing = lockedTexts
      .filter((one) => one.ratio < TEXT_RATIO)
      .map((one) => `${one.where} "${one.text}" ${one.foreground}/${one.background} ${one.ratio}`);
    const elsewhereFailing = measured.texts
      .filter((one) => one.ratio < TEXT_RATIO && !/#onboarding-step-[A-Z_]+/u.test(one.where))
      .map((one) => `${one.where} "${one.text}" ${one.foreground}/${one.background} ${one.ratio}`);

    // 잠긴 단계 **밖**에서는 하나도 못 미치지 않는다 — 이 화면의 그 축은 앞 판 그대로다.
    expect(elsewhereFailing, `잠긴 단계 밖의 글자가 ${TEXT_RATIO}:1 에 못 미친다(${mode})`).toStrictEqual([]);
    // 잠긴 단계도 **전수가 넘는다** — 불투명도 흐림을 되살리면 여기서 멈춘다.
    expect(failing, `잠긴 단계의 글자가 ${TEXT_RATIO}:1 에 못 미친다(${mode})`).toStrictEqual([]);

    /*
      **표지와 흐림을 계산값으로 잰다**(계약 D-7 ⓒ). 색을 여기 적지 않는다 — 버튼의 글자색과
      그림의 선 색이 **서로 같은가**만 본다(`currentColor` 를 걷는 편집이 그 등식을 깬다).

      불투명도를 함께 받는 까닭: 위 대비 단언만 두면 흐림을 **조금** 되살리는 꼴이 하한 위에
      머물며 지나간다. 그 축은 수가 아니라 **1 인가**로 닫는다.
    */
    const marks = await page.evaluate(() => {
      const buttons = [...document.querySelectorAll('button[data-testid^="onboarding-step-"]')];
      return buttons.map((button) => {
        const mark = button.querySelector('[data-testid^="onboarding-step-lock-mark-"]');
        const style = getComputedStyle(button);
        return {
          where: button.getAttribute('data-testid') ?? '(이름 없음)',
          color: style.color,
          cursor: style.cursor,
          opacity: style.opacity,
          stroke: mark === null ? null : getComputedStyle(mark).stroke,
        };
      });
    });

    // **비공허가 비교 앞에 선다** — 버튼을 못 읽었으면 아래 전수 단언들이 공집합 위에서 참이다.
    expect(marks.length, `단계 버튼을 못 읽었다(${mode})`).toBe(stepButtons);
    expect(
      marks.filter((one) => one.stroke === null).map((one) => one.where),
      `잠긴 단계에 자물쇠 표지가 없다(${mode})`,
    ).toStrictEqual([]);
    expect(
      marks.filter((one) => one.stroke !== one.color).map((one) => `${one.where} 선 ${one.stroke} ≠ 글자 ${one.color}`),
      `표지의 선 색이 그 버튼의 글자색과 다르다(${mode})`,
    ).toStrictEqual([]);
    expect(
      marks.filter((one) => one.opacity !== '1').map((one) => `${one.where} ${one.opacity}`),
      `잠긴 단계가 불투명도로 흐려졌다(${mode})`,
    ).toStrictEqual([]);
    expect(
      marks.filter((one) => one.cursor === 'pointer').map((one) => one.where),
      `잠긴 단계가 손가락 포인터를 낸다 — 누를 수 있다는 신호다(${mode})`,
    ).toStrictEqual([]);

    /*
      **올렸을 때 면이 바뀌지 않는다**(음성) — 잠긴 동안에는 누를 수 있다는 신호를 내지 않는다.
      현재 단계가 아닌 버튼으로 잰다(현재 단계는 제 면을 늘 갖는다).
    */
    const hoverProbe = page.getByTestId('onboarding-step-BUSINESS_DETAILS');
    const surfaceOf = () => hoverProbe.evaluate((node) => getComputedStyle(node).backgroundColor);
    await page.mouse.move(5, 5);
    const lockedRest = await surfaceOf();
    await hoverProbe.hover();
    expect(await surfaceOf(), `잠긴 단계에 올렸을 때 면이 바뀐다(${mode})`).toBe(lockedRest);
    await page.mouse.move(5, 5);

    // ── 세션을 **닫는다**: 열어 둔 채 떠나면 다른 여정의 쓰기가 409 를 받는다 ──────
    await page.getByTestId('onboarding-step-body').getByRole('button', { name: '그만두기' }).first().click();
    await expect(page.getByTestId('onboarding-step-lock')).toBeEmpty();

    /*
      **양성 대조** — 잠금이 풀린 **같은 버튼**에 올리면 면이 바뀐다. 이것이 없으면 위 음성 단언이
      공허하다: 면이 아예 바뀌지 않는 화면에서도 참이기 때문이다.
    */
    await page.mouse.move(5, 5);
    const openRest = await surfaceOf();
    await hoverProbe.hover();
    expect(await surfaceOf(), `열린 단계에 올려도 면이 그대로다 — 위 음성 대조가 공허하다(${mode})`).not.toBe(openRest);
    await page.mouse.move(5, 5);
  }
});

/**
 * **리뷰어의 탐침을 그 자리에 남긴다**(계약 D-15 · cr r1 H-2 · cr r2 L-f).
 *
 * r1 의 리뷰어가 심은 열둘 가운데 여덟이 「눈에는 읽을 수 없거나 저대비인데 게이트는 통과로
 * 센다」였고, r2 가 하나(글자 윤곽선)를 더 찾았다. 그것들을 **닫거나 던지게** 고쳤고, 고친
 * 것이 고쳐진 채로 남는지 이 표가 잰다.
 *
 * **수를 이름에 적지 않는다** — 행이 늘면 이름이 거짓이 되고, 그것이 이 slice 가 고치는 바로 그
 * 부류다(앞 판은 「열둘」이라 적은 채 열셋을 쟀다). 행마다 기대가 셋 가운데 하나다:
 *
 *  · `caught` — 모집단에 들어와 **하한 미달로 걸린다**
 *  · `exempt` — 모집단 밖이고 **빠진 수가 센다**(기준 자신의 예외)
 *  · `throws` — 한 색으로 풀 수 없어 **던진다**(모르는 것을 통과로 세지 않는다)
 *
 * 심는 자리는 그 페이지에 **얹은 노드와 규칙**이라 트리를 건드리지 않는다.
 */
const PROBES = [
  { id: '평범한 저대비 글자(양성 대조)', expect: 'caught', plant: 'plain' },
  { id: '가상 요소의 글자', expect: 'caught', plant: 'pseudo' },
  { id: '자리표시자', expect: 'caught', plant: 'placeholder' },
  { id: '고르는 상자의 선택지', expect: 'caught', plant: 'select' },
  { id: '뿌리 바로 아래의 글자', expect: 'caught', plant: 'body-direct' },
  { id: '글자 칠 속성', expect: 'caught', plant: 'text-fill' },
  { id: '배경 자르기 + 투명 전경', expect: 'caught', plant: 'clip-text' },
  { id: '`inert` 로 감싼다', expect: 'caught', plant: 'inert' },
  { id: '조상의 그림·그라디언트 배경', expect: 'throws', plant: 'gradient' },
  { id: '조상의 거르개', expect: 'throws', plant: 'filter' },
  { id: '조상의 섞는 방식', expect: 'throws', plant: 'blend' },
  // cr r2 L-f — 칠의 형제. 윤곽선이 글자를 지우는데 앞 판은 칠만 읽어 17.36 통과를 냈다.
  { id: '글자 윤곽선', expect: 'throws', plant: 'text-stroke' },
  { id: '`fieldset disabled` 로 감싼다', expect: 'exempt', plant: 'fieldset' },
] as const;

test('리뷰어의 탐침이 행마다 걸리거나 빠진 수로 세이거나 던진다', async ({ page }) => {
  await signIn(page);
  await page.emulateMedia({ colorScheme: 'light' });
  await page.goto('/');
  await expect(page.getByTestId('screen-home')).toBeVisible();
  await page.waitForLoadState('networkidle');

  const before = await page.evaluate(measureContrastInPage);
  expect(before.texts.length, '심기 전에 센 글자가 없다').toBeGreaterThan(0);

  const plant = async (kind: string) =>
    page.evaluate((how) => {
      for (const stale of document.querySelectorAll('[data-plant], #plant-style')) {
        stale.remove();
      }
      // **뿌리 직속 탐침의 뒷정리** — 글자 노드는 속성을 달 수 없어 선택자로 집히지 않는다. 앱은
      //    뿌리 아래 한 요소에 그리므로 `<body>` 의 **직속 글자 노드**는 이 탐침이 둔 것뿐이다.
      //    치우지 않으면 그 뒤 탐침 전부가 그 저대비 글자 때문에 `caught` 로 읽힌다(실측: 그래서
      //    `fieldset` 행이 어긋났고 세 행이 엉뚱한 이유로 맞았다).
      for (const node of [...document.body.childNodes]) {
        if (node.nodeType === Node.TEXT_NODE) {
          node.remove();
        }
      }
      document.body.style.removeProperty('color');
      document.body.style.removeProperty('background-color');
      const host = document.querySelector('[data-testid="screen-home"]');
      const style = document.createElement('style');
      style.id = 'plant-style';
      document.head.append(style);
      const box = document.createElement('div');
      box.setAttribute('data-plant', '');
      box.setAttribute('data-testid', 'plant-probe');
      box.style.display = 'block';
      box.style.padding = '8px';
      box.style.backgroundColor = '#ffffff';
      const text = (value: string) => {
        const span = document.createElement('span');
        span.textContent = value;
        span.style.color = '#f2f0ec';
        box.append(span);
        return span;
      };
      switch (how) {
        case 'plain':
          text('심은 글자');
          break;
        case 'pseudo':
          style.textContent =
            '[data-testid="plant-probe"]::after{content:"심은 가상 글자";color:#f2f0ec;display:block}';
          break;
        case 'placeholder': {
          const input = document.createElement('input');
          input.setAttribute('data-testid', 'plant-field');
          input.placeholder = '심은 자리표시자';
          input.style.backgroundColor = '#ffffff';
          box.append(input);
          style.textContent = '[data-testid="plant-field"]::placeholder{color:#f2f0ec}';
          break;
        }
        case 'select': {
          const select = document.createElement('select');
          select.setAttribute('data-testid', 'plant-select');
          const option = document.createElement('option');
          option.textContent = '심은 선택지';
          select.append(option);
          select.style.color = '#f2f0ec';
          select.style.backgroundColor = '#ffffff';
          box.append(select);
          break;
        }
        case 'body-direct':
          box.remove();
          document.body.append(document.createTextNode('뿌리 바로 아래 심은 글자'));
          document.body.style.color = '#f2f0ec';
          document.body.style.backgroundColor = '#ffffff';
          return;
        case 'text-stroke': {
          const span = text('심은 글자');
          span.style.color = '#1c1a17';
          span.style.setProperty('-webkit-text-stroke', '2px #ffffff');
          break;
        }
        case 'text-fill': {
          const span = text('심은 글자');
          span.style.color = '#1c1a17';
          span.style.setProperty('-webkit-text-fill-color', '#f2f0ec');
          break;
        }
        case 'clip-text': {
          const span = text('심은 글자');
          span.style.color = 'transparent';
          span.style.setProperty('background-clip', 'text');
          break;
        }
        case 'inert':
          box.setAttribute('inert', '');
          text('심은 글자');
          break;
        case 'gradient':
          box.style.backgroundColor = 'transparent';
          box.style.backgroundImage = 'linear-gradient(#ffffff, #1c1a17)';
          text('심은 글자');
          break;
        case 'filter':
          box.style.filter = 'contrast(0.12)';
          text('심은 글자');
          break;
        case 'blend':
          box.style.mixBlendMode = 'screen';
          text('심은 글자');
          break;
        case 'fieldset': {
          const fieldset = document.createElement('fieldset');
          fieldset.disabled = true;
          const span = document.createElement('span');
          span.textContent = '심은 글자';
          span.style.color = '#f2f0ec';
          fieldset.append(span);
          box.append(fieldset);
          break;
        }
        default:
          throw new Error(`모르는 탐침: ${how}`);
      }
      host?.append(box);
    }, kind);

  const outcomes: string[] = [];
  for (const probe of PROBES) {
    await plant(probe.plant);
    let got: string;
    try {
      const measured = await page.evaluate(measureContrastInPage);
      const planted = measured.texts.filter(
        (one) => one.where.includes('#plant-probe') || one.where.includes('#plant-field') || one.where.includes('#plant-select') || one.where === 'body',
      );
      if (planted.some((one) => one.ratio < TEXT_RATIO)) {
        got = 'caught';
      } else if (measured.inactive > before.inactive) {
        got = 'exempt';
      } else {
        got = `조용히 지났다(모집단 ${planted.length} · 빠진 수 ${measured.inactive})`;
      }
    } catch {
      got = 'throws';
    }
    outcomes.push(`${probe.id}: ${got} (기대 ${probe.expect})`);
  }

  // 기대와 다른 행만 남긴다 — 실패 문면이 어느 탐침인지 말한다.
  expect(
    outcomes.filter((one, at) => !one.startsWith(`${PROBES[at]!.id}: ${PROBES[at]!.expect} `)),
  ).toStrictEqual([]);
  expect(outcomes, '탐침을 하나도 돌지 못했다').toHaveLength(PROBES.length);
});

/**
 * **숫자 꼴의 축이 실제로 켜진다**(cr r1 M-2 · 계약 D-18).
 *
 * L-14 가 손으로 적은 유틸리티 클래스를 걷고 그 축을 토큰 하나로 옮겼다 — 생성기가 그 토큰의
 * **동반 키**를 같은 이름의 유틸리티에 함께 싣는다. 그 이름을 지우거나 오타를 내면 `var()` 가
 * 풀리지 않아 등간 숫자가 **조용히 꺼지고**(글자 폭이 바뀐다) 어느 단언도 붉지 않았다.
 *
 * 저작 CSS 에는 그 유틸리티가 없으므로(생성기가 낸다) 여기서 **계산값으로** 잰다. 단위 짝은
 * 「그 토큰이 선언돼 있다」를 들고, 이 자리는 「그 선언이 wire 에 닿는다」를 든다.
 */
test('숫자 꼴 유틸리티를 입은 자리에서 등간 숫자가 켜진다', async ({ page }) => {
  await signIn(page);
  /*
    **앞선 여정에 기대지 않는 화면**을 고른다. 입찰함은 앞 여정이 건을 세워야 카드가 서고, 이
    spec 을 단독으로 돌리면 그 자리가 비어 비공허 단언이 붉는다(실측 — 전건 레인에서는 통과했다).
    워크시트는 하네스가 씨앗으로 두는 공고 하나로 서고 그 화면의 마감 자리가 이 유틸리티를 입는다.
  */
  await page.goto('/notices/SYN-M9-OPEN-NOT-OPENED/000');
  await expect(page.getByTestId('screen-worksheet')).toBeVisible();
  await page.waitForLoadState('networkidle');

  const found = await page.evaluate((token) => {
    const nodes = [...document.querySelectorAll('.font-numeric')];
    const root = getComputedStyle(document.documentElement).getPropertyValue(`--${token}`).trim();
    return {
      count: nodes.length,
      token: root,
      settings: nodes.map((node) => getComputedStyle(node).fontFeatureSettings),
    };
  }, NUMERIC_FIGURE_TOKEN);

  // **비공허가 비교 앞에** — 그 클래스를 입은 자리가 없으면 아래 단언이 공집합 위에서 참이다.
  expect(found.count, '숫자 꼴 유틸리티를 입은 자리가 이 화면에 없다').toBeGreaterThan(0);
  expect(found.token, '그 토큰이 출하 CSS 에 실리지 않았다').not.toBe('');
  expect(
    found.settings.filter((one) => !one.includes(found.token.replaceAll(/["']/gu, ''))),
    `등간 숫자가 켜지지 않은 자리가 있다(토큰 ${found.token}): ${JSON.stringify(found.settings)}`,
  ).toStrictEqual([]);
});

/**
 * **불투명도 사슬의 값을 정확히 잰다**(cr r1 뒤 팀장 지시 · 이 라운드가 만든 결함의 짝).
 *
 * 앞의 음성 대조는 「붉는가」만 본다 — 흐림이 **제곱**이 되어도 더 흐려질 뿐이라 양쪽 다 붉어서
 * 그 결함을 가렸다(실제로 가렸다). 그래서 이 대조는 **합성된 값 자체**를 본다.
 *
 * 기대값을 손으로 적을 수 있게 **둥근 수**를 고른다: 흰 면 위의 검은 글자에 불투명도 α 를 걸면
 * 합성된 전경은 `255 × (1 − α)` 이고, α = 0.5 → `#808080` · α = 0.25 → `#bfbfbf` 다.
 * 비는 이 저장소의 **다른 구현**(`contrastOf` — 짝 test 를 가진 모듈)으로 세어 견준다.
 *
 * 세 자리를 잰다: 요소 자신 · 조상 · 둘 다. 씨앗을 요소 자신의 불투명도로 두면(그 결함) 첫째와
 * 셋째의 값이 달라져 붉는다 — 둘째는 조상 하나라 그 결함에 둔감하다(그 비대칭이 이 대조의 힘이다).
 */
const OPACITY_CASES = [
  { id: '요소 자신에 0.5', own: 0.5, ancestor: 1, front: '#808080' },
  { id: '조상에 0.5', own: 1, ancestor: 0.5, front: '#808080' },
  { id: '둘 다 0.5', own: 0.5, ancestor: 0.5, front: '#bfbfbf' },
] as const;

test('불투명도 사슬이 합성한 값이 손으로 센 기대값과 같다', async ({ page }) => {
  await signIn(page);
  await page.emulateMedia({ colorScheme: 'light' });
  await page.goto('/');
  await expect(page.getByTestId('screen-home')).toBeVisible();
  await page.waitForLoadState('networkidle');

  const wrong: string[] = [];
  for (const row of OPACITY_CASES) {
    await page.evaluate(
      ([own, ancestor]) => {
        document.querySelector('[data-plant]')?.remove();
        const host = document.querySelector('[data-testid="screen-home"]');
        // 바탕을 **불투명하게** 두는 상자(여기 불투명도를 걸지 않는다 — 걸면 바탕도 반투명해져
        //    기대값이 둥근 수가 아니게 된다).
        const box = document.createElement('div');
        box.setAttribute('data-plant', '');
        box.style.display = 'block';
        box.style.padding = '8px';
        box.style.backgroundColor = '#ffffff';
        const middle = document.createElement('div');
        middle.style.opacity = String(ancestor);
        const span = document.createElement('span');
        span.setAttribute('data-testid', 'opacity-probe');
        span.textContent = '불투명도 탐침';
        span.style.color = '#000000';
        span.style.opacity = String(own);
        middle.append(span);
        box.append(middle);
        host?.append(box);
      },
      [row.own, row.ancestor] as const,
    );
    await page.waitForTimeout(50);

    const read = await page.evaluate(measureContrastInPage);
    const probe = read.texts.filter((one) => one.where.includes('#opacity-probe'));
    if (probe.length !== 1) {
      wrong.push(`${row.id}: 탐침을 ${probe.length} 개 쟀다`);
      continue;
    }
    const got = probe[0]!;
    const expected = Math.round(contrastOf(row.front, '#ffffff') * 100) / 100;
    /*
      **전경 hex 는 정확히**, 비는 반올림 폭만큼 느슨하게 본다. 측정은 반올림 **전**의 합성값
      (예: 127.5)으로 비를 세고 `contrastOf` 는 반올림한 hex(128)로 세므로 둘이 0.05 안에서
      갈린다(실측: 3.98 ↔ 3.95). 날카로운 축은 hex 쪽이고 — 제곱 결함은 hex 를 `#808080` 에서
      `#bfbfbf` 로 **바꿔 버린다** — 비는 그 결함에서 2 이상 움직이므로 이 허용이 판별력을 깎지
      않는다.
    */
    if (got.foreground !== row.front || Math.abs(got.ratio - expected) > 0.05) {
      wrong.push(
        `${row.id}: 전경 ${got.foreground}(기대 ${row.front}) · 비 ${got.ratio}(기대 ${expected})`,
      );
    }
  }

  // **비공허가 비교 앞에** — 자리를 하나도 재지 못했으면 아래 단언이 공집합 위에서 참이다.
  expect(OPACITY_CASES.length, '대조 자리가 없다').toBeGreaterThan(2);
  expect(wrong, '합성한 값이 기대와 다르다 — 사슬이 한 겹을 두 번 세거나 빠뜨렸다').toStrictEqual([]);
});

/**
 * **되돌릴 수 없는 행동의 확인 실행 버튼을 두 판에서 잰다**(M18/18R-3 · 계약 D-9).
 *
 * 전수 훑기는 **화면의 기본 상태**를 돈다 — 이 버튼들은 확인 단계 안에 있으므로 그 눈 밖이다
 * (잠긴 단계가 같은 이유로 제 test 를 가진다). 그래서 이 test 가 그 단계를 세운다.
 *
 * **요청을 내지 않는다**: 두 버튼은 확인 단계를 **여는** 누름으로 나타나고 그 누름은 상태만
 * 바꾼다(`setAsking(true)`). 탈퇴의 확인 실행은 비밀번호가 빈 동안 **진짜 `disabled`** 라 기준의
 * 비활성 예외로 모집단에서 빠지므로, 칸을 채워 **켜 둔 채** 재고 누르지 않는다.
 *
 * **같은 화면에 두 어조를 함께 세운다.** 전체 세션 종료의 확인은 이제 `emphasis` 이고 탈퇴의
 * 확인은 `danger` 다 — 두 단계는 서로 독립이라 함께 열 수 있고, 그러면 운영자의 지적(「되돌릴 수
 * 없는 행동의 버튼이 주 버튼과 같은 색이다」)이 닫혔다는 것을 **한 화면의 두 면이 다르다**로 잰다.
 * 색을 여기 적지 않는다 — 두 면이 서로 같은가만 본다.
 *
 * 건너뜀의 확인 실행은 **같은 어조 표의 같은 칸**을 입는다(`controlClass('danger', 'md')`). 그
 * 버튼을 여정에 세우지 않는 까닭은 앞선 결정이다: 그 전이가 가는 상태는 전이표의 유일한 종단이고
 * 같은 DB 를 쓰는 여정이 되돌릴 수 없어, 그 축은 vitest 가 든다(`case-exits.spec.ts` 의 알려진
 * 제한). 그래서 **그 버튼이 이 칸을 입는다**는 사실을 vitest 가 클래스 동일성으로 잠근다.
 */
const WITHDRAWAL_PROBE_VALUE = 'probe-not-submitted';

test('확인 단계의 위험 버튼이 하한을 넘고 강조 버튼과 다른 면이다 (D-9)', async ({ page }) => {
  await signIn(page);

  for (const mode of ['light', 'dark'] as const) {
    await page.emulateMedia({ colorScheme: mode });
    await page.goto('/settings');
    await expect(page.getByTestId('screen-settings')).toBeVisible();
    // 세션 확인이 끝나야 그 묶음이 열린다 — 잠긴 동안은 `fieldset` 이 전체를 비활성으로 둔다.
    await expect(page.getByTestId('withdrawal-start')).toBeEnabled();

    // ── 확인 단계 둘을 **연다**(요청 0) ────────────────────────────────────────
    await page.getByTestId('revoke-all').click();
    await page.getByTestId('withdrawal-start').click();
    await page.getByTestId('withdrawal-passphrase').fill(WITHDRAWAL_PROBE_VALUE);

    const danger = page.getByTestId('withdrawal-confirm');
    const emphasis = page.getByTestId('revoke-all-confirm');
    // **켜져 있어야 모집단 안이다** — 비활성 컨트롤의 글자는 기준 자신의 예외로 빠진다.
    await expect(danger).toBeEnabled();
    await expect(emphasis).toBeEnabled();
    await page.waitForLoadState('networkidle');

    const measured = await page.evaluate(measureContrastInPage);
    const rowsAt = (testId: string) =>
      measured.texts.filter((one) => one.where.endsWith(`#${testId}`));
    const dangerRows = rowsAt('withdrawal-confirm');
    const emphasisRows = rowsAt('revoke-all-confirm');

    // **비공허가 비교 앞에 선다** — 두 버튼을 못 읽었으면 아래 전부가 공집합 위에서 참이다.
    expect(dangerRows.length, `위험 버튼의 글자를 못 읽었다(${mode})`).toBe(1);
    expect(emphasisRows.length, `강조 버튼의 글자를 못 읽었다(${mode})`).toBe(1);

    const failing = [...dangerRows, ...emphasisRows]
      .filter((one) => one.ratio < TEXT_RATIO)
      .map((one) => `${one.where} "${one.text}" ${one.foreground}/${one.background} ${one.ratio}`);

    expect(failing, `확인 단계의 버튼 글자가 ${TEXT_RATIO}:1 에 못 미친다(${mode})`).toStrictEqual([]);
    expect(
      dangerRows[0]!.background,
      `위험 버튼과 강조 버튼의 면이 같다 — 운영자의 지적이 그대로다(${mode})`,
    ).not.toBe(emphasisRows[0]!.background);

    // ── 두 단계를 **닫는다**: 열어 둔 채 떠나면 뒤에 도는 여정이 이 상태를 본다 ──
    await page.getByTestId('withdrawal-cancel').click();
    await page.getByTestId('revoke-all-cancel').click();
    await expect(page.getByTestId('withdrawal-start')).toBeVisible();
    await expect(page.getByTestId('revoke-all')).toBeVisible();
  }
});
