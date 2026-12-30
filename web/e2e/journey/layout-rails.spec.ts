import { expect, test, type Page } from '@playwright/test';

import { RAIL_SCREEN_FLOOR, railScreenSlots } from '../../scripts/rail-screens.mjs';
import {
  computedDisplaysOf,
  measureCells,
  measureRails,
  railViolations,
  rowCountOf,
  shippedAddresses,
} from '../railMeasure';

import { NARROW_VIEWPORTS } from './screens';
import { search, signIn } from './shared';

/**
 * **출하 레일의 자리 — 화면마다의 보증**(M14/14B 수정 라운드 1 · v HIGH-1).
 *
 * 스모크 레인(`e2e/layout.spec.ts`)이 같은 술어를 **데이터 없이** 건다. 거기서는 preview 서버가
 * 모든 `/api/*` 에 `200 text/html` 를 돌려주어(SPA 폴백) 화면이 401 이 아니라 **파싱 실패**를
 * 받고, **데이터가 있어야 서는 레일**이 영영 그려지지 않는다. 그래서 그 레인은 자리 판정과
 * 「적어도 하나는 봤다」까지만 지고, **화면마다의 의무는 여기**가 진다.
 *
 * **왜 합계 하한으로는 안 되는가**(v HIGH-1 실측): 레일이 둘 이상 선 뒤에는 어느 하나가 측정에서
 * 빠져도 나머지가 합계를 떠받친다. 이 축이 세워진 계기가 「시작하기의 레일이 통째로 사라졌다」인데
 * 합계로는 그 회귀를 다시 못 잡는다 — 실제로 14D 를 머지한 트리에서 `/start` 를 망가뜨린 변이가
 * **초록**이었다.
 *
 * **의무 집합은 소스에서 구성한다**(`railScreenSlots`): 자리 표의 element → 그 태그가 가리키는
 * 화면 모듈 → 그 모듈이 `TwoColumn` 을 **JSX 로 그리는가**(신원은 심볼이라 별칭·네임스페이스도
 * 같은 답이다). 뒤 레인이 레일을 붙이면 **아무 줄도 안 적고** 이 의무에 들어온다. 그 집합이
 * **줄어드는** 쪽은 짝 test 의 **등식 래칫**이 막는다(손으로 짠 두 단은 구성에서 조용히 빠지기
 * 때문이다 — §12.3 (z) ⓓ).
 *
 * **늘어날 때는 한 줄을 적는다**: 등식이라 유도 집합이 늘면 그 순간 붉는다 — 머지하는 쪽이
 * `RAIL_SCREEN_FLOOR` 에 자기 자리 이름을 더한다(14C 의 워크시트가 그렇게 들어왔다).
 *
 * **쓰기는 자기 공고 하나뿐이다.** 경로 인자를 쥔 자리(워크시트)는 **건이 있어야** 레일이 서므로
 * 이 spec 이 자기 공고에 건을 하나 연다. 다른 여정이 쓰지 않는 공고를 고르고(공유 하네스 규율),
 * 담기만 한다 — 상태를 밀지 않는다. 계약에 건을 지우는 operation 이 없어 되돌림은 없다
 * (`touch-target.spec.ts` 의 씨앗과 같은 판단: 건은 전역 프로필과 달리 **공고별** 상태다).
 */
const WIDE = { width: 1280, height: 900 } as const;
/**
 * 이 파일의 **그 밖의 test** 가 쓰는 좁은 폭 하나 — 폭 목록을 도는 것은 전수뿐이다(계약 D-2 · E-6).
 *
 * 목록의 0 번째를 빌리지 않고 **글자로 박는다**: 차례가 바뀌는 날 이 파일의 여섯 자리가 조용히
 * 다른 폭에서 돌고, 그때 붉는 단언이 없다.
 */
const NARROW = { width: 390, height: 844 } as const;

/**
 * 이 spec **자기 공고** — 다른 여정 spec 이 쓰지 않는 하네스 공고다(이름 어휘가 아니라 **항목
 * 집합**으로 골랐다: 다른 spec 들이 쓰는 이름의 여집합).
 */
const OWN_NOTICE = 'SYN-M9-OPEN-UNPROMOTED';

/**
 * **고정 넘김 버튼을 재는 자리의 자기 공고**(M18/18R-1 — 하네스 레인 변경).
 *
 * 위 공고는 마감이 **이미 지난** 설계라 담는 순간 건이 종단 상태가 되고, 종단에서는 앞으로 갈
 * 걸음(나라장터 넘김)을 그리지 않는다 — 그래서 그 버튼이 화면에 서지 않는다. 다른 여정의 공고를
 * 빌리면 그쪽 씨앗이 409 를 받아 깨지므로(그 spec 들은 `ok()` 를 단언한다) 공고 하나를 더한다.
 * 마감이 뒤에 있고 **아무도 쓰지 않는** 공고다.
 */
const STICKY_NOTICE = 'SYN-18R-STICKY';

/** 레일을 **그려야 하는** 자리 전수 — 소스에서 구성된다(이 파일에 이름을 적지 않는다). */
const RAIL_SLOT_IDS: readonly string[] = railScreenSlots(
  new URL('../../', import.meta.url).pathname,
).map((one: { readonly id: string }) => one.id);

/** 자기 공고의 차수를 찾아 건을 연다 — 출하 API 로만(여정의 씨앗과 같은 규율). */
async function seedOwnCase(page: Page, noticeNumber: string = OWN_NOTICE): Promise<string> {
  const session = await page.request.get('/api/session');
  expect(session.status(), '세션 조회').toBe(200);
  const { csrf } = (await session.json()) as { readonly csrf: string };

  const listed = await page.request.get('/api/notices', { params: { q: noticeNumber } });
  expect(listed.status(), `${noticeNumber} 검색`).toBe(200);
  const rows = (await listed.json()) as readonly { readonly noticeNumber: string; readonly noticeRound: string }[];
  const target = rows.find((one) => one.noticeNumber === noticeNumber);
  // 없으면 **사유를 말하고** 멈춘다 — 하네스 수집이 달라진 것과 레일이 안 그려진 것은 다른 일이다.
  expect(target, `하네스 수집에 ${noticeNumber} 가 없다 — 이 spec 의 fixture 가 사라졌다`).toBeDefined();
  const noticeRound = target!.noticeRound;

  const added = await page.request.post('/api/bid-cases', {
    headers: { 'X-Operator-Csrf': csrf },
    data: { noticeNumber, noticeRound, bidKind: 'REAL' },
  });
  // 이미 담겨 있으면 409 다 — 그것도 「건이 있다」는 뜻이라 받아들인다(`--repeat-each` 둘째 회차).
  expect([200, 201, 409], `담기: ${added.status()}`).toContain(added.status());
  return noticeRound;
}

test.describe.configure({ mode: 'serial' });

test('의무 집합을 소스에서 **실제로** 읽었다 — 빈 집합은 아래 단언을 공허하게 만든다', () => {
  expect(RAIL_SLOT_IDS.length).toBeGreaterThan(0);
  // 이름을 **사본으로 적지 않는다**(cr N-4): 래칫 목록이 한 자리이고 여기는 그것을 읽는다.
  expect([...RAIL_SLOT_IDS].sort()).toStrictEqual([...RAIL_SCREEN_FLOOR].sort());
});

test('레일을 그리는 자리마다 레일이 폭 전수에서 하나 이상 제자리다', async ({ page }) => {
  await signIn(page);
  const noticeRound = await seedOwnCase(page);
  const addresses = shippedAddresses({ noticeNumber: OWN_NOTICE, noticeRound });

  // 자리 표와 의무 집합이 **같은 이름을 쓰는가** — 짝이 안 맞으면 아래 루프가 영영 0 을 센다.
  const known = new Set(addresses.map((one) => one.id));
  expect(
    RAIL_SLOT_IDS.filter((id) => !known.has(id)),
    '의무 집합에 자리 표가 모르는 이름이 있다',
  ).toStrictEqual([]);

  /**
   * **폭 목록을 돈다**(M18/18R-4 · 계약 E-6) — 넓은 폭 하나와 좁은 폭 목록 전부다. `viewport` 는
   * 폭의 **이름이 아니라 갈래**다(레일이 오른쪽인가 아래인가를 그 값이 고른다) — 좁은 폭이
   * 여럿이어도 갈래는 하나다.
   */
  const readViewports = new Set<string>();
  for (const [viewport, size] of [
    ['wide', WIDE] as const,
    ...NARROW_VIEWPORTS.map((one) => ['narrow', one] as const),
  ]) {
    await page.setViewportSize({ ...size });
    const seen = page.viewportSize();
    readViewports.add(`${seen?.width}x${seen?.height}`);
    /** 자리마다의 계수 — 합계가 아니라 **이름별**이다(합계는 한 자리의 소실을 가린다). */
    const bySlot = new Map<string, number>();
    for (const { id, address } of addresses) {
      await page.goto(address);
      await expect(page.getByTestId('app-shell')).toBeVisible();
      // 레일의 내용이 질의 뒤에 오므로, **그려질 기회를 준 뒤** 잰다.
      await page.waitForLoadState('networkidle');

      const groups = await measureRails(page);
      bySlot.set(id, (bySlot.get(id) ?? 0) + groups.length);
      expect(railViolations(groups, viewport), `${address} (${viewport}): 레일의 자리`).toStrictEqual([]);
    }

    /**
     * **화면마다의 비공허.** 레일을 그려야 하는 자리가 레일을 하나도 안 내면 붉는다 — 다른
     * 자리의 레일이 그 수를 떠받치지 못한다.
     */
    expect(
      RAIL_SLOT_IDS.filter((id) => (bySlot.get(id) ?? 0) < 1),
      `${viewport} ${size.width}px: 레일을 그려야 하는 자리가 레일을 내지 않았다`,
    ).toStrictEqual([]);
  }

  /**
   * **돈 폭의 집합**. 기대를 글자로 적는다 — 목록 상수를 다시 맞대면 거기서 폭을 빼는 변이가
   * 기대와 관측을 함께 줄여 참이 된다. 위 단언이 **폭마다** 자리 계수를 세므로 「돌기는 했으나
   * 재지 않았다」는 이미 막혀 있다.
   */
  expect([...readViewports].sort(), '레일 전수가 실제로 돈 폭').toStrictEqual(['1280x900', '360x800', '390x844']);
});

/**
 * **두 금액 꼴이 두 폭에서 함께 선다**(M18/18R-1 — 리디자인의 설계 변경).
 *
 * 이 주석은 앞 판의 판정(「압축 금액은 좁은 화면의 것이다」)을 그대로 말하고 있었고, test 는 이미
 * 두 폭에서 **둘 다 선다**를 재고 있었다 — 코드와 어긋난 진술이라 사실로 고쳤다(사후 리뷰 M-12 덧).
 *
 * jsdom 은 CSS 를 풀지 않아 그 자리를 **클래스 이름**으로 쟀는데, 그 단언은 스타일 변종을
 * 지나보냈다(실측): `md:hidden` 을 그대로 둔 채 `md:inline-flex!` 를 더하면 출하 CSS 가
 * `display:inline-flex!important` 를 내고 넓은 화면에서 압축이 선다. 반대쪽도 같다 — 정확 금액
 * `dl` 에서 `hidden` 을 떼면 좁은 화면에서 둘이 겹쳐 선다.
 *
 * 그래서 **브라우저가 계산한 값**을 두 폭에서 본다. 여기(여정 레인)에 두는 까닭은 금액이 실린
 * 카드가 필요하기 때문이다 — 검색 결과가 그 카드를 낸다.
 */
test('억 단위 요약과 정확 금액이 두 폭에서 함께 그려진다', async ({ page }) => {
  await signIn(page);
  await page.setViewportSize({ ...WIDE });
  await page.goto('/');
  await search(page, '합성');
  await page.waitForLoadState('networkidle');

  const wideCompact = await computedDisplaysOf(page, 'notice-amount-compact-box');
  const wideFacts = await computedDisplaysOf(page, 'notice-facts');

  // **비공허가 비교 앞에 선다** — 카드를 하나도 못 찾았으면 아래 단언은 공집합 위에서 참이다.
  expect(wideCompact.length, '압축 금액 묶음을 하나도 찾지 못했다').toBeGreaterThan(0);
  expect(wideFacts.length, '정확 금액 묶음을 하나도 찾지 못했다').toBeGreaterThan(0);
  expect(wideCompact.filter((one) => one === 'none'), '넓은 화면에서 금액 요약이 숨었다').toStrictEqual([]);
  expect(wideFacts.filter((one) => one === 'none'), '넓은 화면에서 정확 금액이 숨었다').toStrictEqual([]);

  await page.setViewportSize({ ...NARROW });
  await page.waitForLoadState('networkidle');

  const narrowCompact = await computedDisplaysOf(page, 'notice-amount-compact-box');
  const narrowFacts = await computedDisplaysOf(page, 'notice-facts');

  expect(narrowCompact.length, '좁은 화면에서 압축 금액 묶음을 찾지 못했다').toBeGreaterThan(0);
  expect(narrowFacts.length, '좁은 화면에서 정확 금액 묶음을 찾지 못했다').toBeGreaterThan(0);
  expect(narrowCompact.filter((one) => one === 'none'), '좁은 화면에서 압축 금액이 숨었다').toStrictEqual([]);
  expect(narrowFacts.filter((one) => one === 'none'), '좁은 화면에서 정확 금액이 숨었다').toStrictEqual([]);
});

/**
 * **금액의 축 이름이 상자를 갖는다**(M18/18R-1 — 사후 리뷰 H-7).
 *
 * 리디자인은 그 라벨을 **시각 은폐**로 내렸고(실측: 상자 1×1px) 짝 단언은 **글자**만 재서
 * 그것을 지나보냈다. 기초금액과 추정가격을 혼동하면 투찰 금액이 틀린다 — 그 혼동의 비용이
 * 이 한 줄의 이유다.
 *
 * jsdom 은 CSS 를 풀지 않으므로 그 층은 **꼴**(클래스)을 막고 **상자**는 여기서 잰다: 1×1 은
 * 시각 은폐의 서명이고, 다른 수단으로 숨겨도 상자가 사라지면 같은 단언에 걸린다. 같은 축의
 * 짝(미판정 축의 표제)은 제안 카드에만 서므로 그 카드가 **보장되는** 여정이 잰다.
 */
test('금액의 축 이름이 상자를 갖는다', async ({ page }) => {
  await signIn(page);
  await page.setViewportSize({ ...NARROW });
  await page.goto('/');
  await search(page, '합성');
  await page.waitForLoadState('networkidle');

  const boxes = await page.evaluate(() => {
    const nodes = [...document.querySelectorAll('[data-testid="notice-amount-compact-label"]')];
    return nodes.map((node) => {
      const box = node.getBoundingClientRect();
      return { width: Math.round(box.width), height: Math.round(box.height) };
    });
  });

  // **비공허가 비교 앞에 선다** — 카드를 하나도 못 찾았으면 아래는 공허하다.
  expect(boxes.length, '금액의 축 이름을 하나도 찾지 못했다').toBeGreaterThan(0);
  expect(
    boxes.filter((one) => one.width <= 1 || one.height <= 1),
    '눈에 보여야 하는 글자가 시각 은폐로 서 있다',
  ).toStrictEqual([]);
});

/**
 * **조건 입력칸이 가로 스크롤 상자에 갇히지 않는다**(M18/18R-1).
 *
 * 리디자인은 칩의 펼침 칸을 칩 줄(가로 스크롤 상자) **안**에 두었다. 실측에서 펼친 칸의 오른쪽이
 * 보이는 상자 밖으로 26~98px 나갔고(마감일 칩은 입력칸의 42%), 그 상자는 스크롤바를 숨겨 두어
 * **잘렸다는 표지도 없었다**. 조건 입력칸은 이 화면의 검색 경로다.
 *
 * 축이 둘이다: ⓐ 펼친 칸이 그 스크롤 상자의 **자손이 아니다**(구조 — 왜 안 잘리는지를 말한다)
 * ⓑ 펼친 칸의 상자가 **뷰포트 가로 안**에 든다(사람이 보는 사실). 구조만 재면 다른 조상이 또
 * 자르는 날을 못 보고, 기하만 재면 왜 그런지를 잃는다.
 */
test('조건 칩의 펼침 칸이 칩 줄 밖에 서고 잘리지 않는다', async ({ page }) => {
  await signIn(page);
  await page.setViewportSize({ ...NARROW });
  await page.goto('/');
  await expect(page.getByTestId('chip-deadline')).toBeVisible();

  const measured: { readonly axis: string; readonly inside: boolean; readonly clippedRight: number }[] = [];
  for (const axis of ['agency', 'amount', 'deadline']) {
    await page.getByTestId(`chip-${axis}`).click();
    await expect(page.getByTestId(`chip-panel-${axis}`)).toBeVisible();
    measured.push(
      await page.getByTestId(`chip-panel-${axis}`).evaluate((panel) => {
        const strip = document.querySelector('.bv-chips')!;
        const box = panel.getBoundingClientRect();
        return {
          axis: (panel as HTMLElement).dataset.testid ?? '',
          inside: strip.contains(panel),
          // 뷰포트 가로 밖으로 나간 픽셀 — 0 이하면 다 보인다.
          clippedRight: Math.round(box.right - document.documentElement.clientWidth),
        };
      }),
    );
    // 다음 칩을 재기 전에 접는다 — 한 번에 하나만 펼쳐지는 것이 이 칩의 계약이다.
    await page.getByTestId(`chip-${axis}`).click();
  }

  // **비공허가 비교 앞에 선다** — 칩을 하나도 펼치지 못했으면 아래는 공허하다.
  expect(measured, '펼친 칩을 하나도 재지 못했다').toHaveLength(3);
  expect(
    measured.filter((one) => one.inside),
    '펼침 칸이 가로 스크롤 상자 안에 있다',
  ).toStrictEqual([]);
  expect(
    measured.filter((one) => one.clippedRight > 0),
    '펼침 칸이 화면 밖으로 나갔다',
  ).toStrictEqual([]);
});

/**
 * **고정 넘김 버튼이 하단 탭바에 가려지지 않는다**(M18/18R-1).
 *
 * 리디자인은 그 버튼을 뷰포트 밑(`bottom-0`)에 붙였고 탭바가 그 위를 덮었다 — 실측에서 겹침이
 * **버튼 높이 전부**였고 가운데를 눌러도 탭바가 받았다. 그 꼴은 **터치 타깃 게이트에 걸리지
 * 않는다**: 그 게이트는 상자의 좌표만 재고 **가려짐은 재지 않는다**.
 *
 * 재는 자리는 **붙어 있는 동안**이다. 흐름 속의 상자는 스크롤에 실려 고정 띠 **아래를 지나가고**
 * (그 띠 아래로 지나가는 것은 이 화면의 모든 글자가 그렇다), 이 결함은 그 통과가 아니라 버튼이
 * 띠 **안에 주차하는** 것이었다 — 앞 판은 275px 구간을 그 안에서 머물렀다(실측). 그래서 축이
 * 넷이다. ⓐ 스타일시트가 예약한 높이가 탭바의 실제 상자를 **덮는가**(값이 모자라면 그만큼 다시
 * 가려진다) ⓑ 붙는 자리가 **있는가**(없으면 아래 둘이 공허하다) ⓒ 붙은 자리마다 두 상자가
 * 겹치지 않는가 ⓓ 붙은 자리마다 버튼 가운데의 **맨 위 요소**가 그 버튼인가(상자가 겹치지 않아도
 * 다른 층이 덮을 수 있다).
 */
test('고정 넘김 버튼이 어느 스크롤 자리에서도 탭바에 가려지지 않는다', async ({ page }) => {
  await signIn(page);
  const noticeRound = await seedOwnCase(page, STICKY_NOTICE);
  const worksheet = shippedAddresses({ noticeNumber: STICKY_NOTICE, noticeRound }).find(
    (one) => one.id === 'worksheet',
  );
  expect(worksheet, '자리 표에 워크시트 주소가 없다').toBeDefined();

  await page.setViewportSize({ ...NARROW });
  await page.goto(worksheet!.address);
  await expect(page.getByTestId('koneps-copy')).toBeVisible();
  await page.waitForLoadState('networkidle');

  const measured = await page.evaluate(async () => {
    const copy = document.querySelector('[data-testid="koneps-copy"]')!;
    const cta = copy.closest('.bv-sticky-cta')!;
    const tabbar = document.querySelector('.bv-tabbar')!;
    const frame = () => new Promise((settle) => requestAnimationFrame(() => requestAnimationFrame(settle)));
    const reserved = getComputedStyle(document.documentElement).getPropertyValue('--bv-tabbar-h').trim();
    const reservedPx = Number.parseFloat(reserved);
    const parked: { readonly y: number; readonly overlap: number; readonly hit: string }[] = [];
    const limit = document.documentElement.scrollHeight - window.innerHeight;
    for (let y = 0; y <= limit; y += 25) {
      window.scrollTo(0, y);
      await frame();
      // **붙어 있는가** — 스타일시트가 예약한 만큼 뷰포트 밑에서 떠 있으면 그 자리다.
      const anchored = Math.abs(cta.getBoundingClientRect().bottom - (window.innerHeight - reservedPx)) <= 1;
      if (!anchored) {
        continue;
      }
      const button = copy.getBoundingClientRect();
      const bar = tabbar.getBoundingClientRect();
      const top = document.elementFromPoint(button.left + button.width / 2, button.top + button.height / 2);
      parked.push({
        y,
        overlap: Math.round(Math.min(button.bottom, bar.bottom) - Math.max(button.top, bar.top)),
        hit: top === null ? '(없음)' : copy.contains(top) ? 'button' : top.tagName.toLowerCase(),
      });
    }
    window.scrollTo(0, 0);
    await frame();
    return {
      samples: Math.floor(limit / 25) + 1,
      reserved,
      reservedPx,
      tabbarHeight: Math.round(tabbar.getBoundingClientRect().height * 100) / 100,
      parked,
    };
  });

  // **비공허가 비교 앞에 선다** — 훑은 자리나 예약 값이 없으면 아래는 공허하다.
  expect(measured.samples, '스크롤을 훑은 자리가 없다').toBeGreaterThan(1);
  expect(measured.reserved, '스타일시트의 예약 높이를 읽지 못했다').not.toBe('');
  expect(Number.isFinite(measured.reservedPx), `예약 높이가 길이가 아니다: ${measured.reserved}`).toBe(true);
  expect(measured.parked.length, '고정 버튼이 붙는 자리가 하나도 없다 — 아래 둘이 공허해진다').toBeGreaterThan(0);

  expect(measured.tabbarHeight, '탭바가 예약한 높이보다 높다 — 그만큼 버튼이 가려진다').toBeLessThanOrEqual(
    measured.reservedPx,
  );
  expect(
    measured.parked.filter((one) => one.overlap > 0),
    '붙어 있는 동안 고정 버튼이 탭바와 겹친다',
  ).toStrictEqual([]);
  expect(
    measured.parked.filter((one) => one.hit !== 'button'),
    '붙어 있는 동안 고정 버튼 가운데를 다른 층이 덮는다',
  ).toStrictEqual([]);
});

/**
 * **스타일시트에 적힌 것이 실제로 선다**(M18/18R-1).
 *
 * 리디자인은 제3자 CDN 을 가리키는 at-rule 한 줄과 함께 들어왔고, 그 한 줄이 CSS 레이어의 차례를
 * 뒤집어 그 층의 **여백·테두리 선언 전부가 뿌리 되돌림에 졌다** — 선언은 있고 화면에는 0 이었다.
 * 출하 CSS 의 차례는 번들 게이트가 세고, **계산값이 선언값과 같은가**는 브라우저만 안다.
 *
 * 기대값을 여기 적지 않는다: 스타일시트가 그 값을 사용자 정의 속성으로 들고 있고, 그 속성은
 * 되돌림의 대상이 아니라 차례가 뒤집혀도 살아 있다 — 그래서 **둘이 갈리는 순간**이 이 단언에
 * 보인다(계산 테두리 0 · 선언 2px).
 */
test('마감 도장의 테두리가 선언값으로 선다', async ({ page }) => {
  await signIn(page);
  await page.setViewportSize({ ...NARROW });
  await page.goto('/');
  await search(page, '합성');
  await page.waitForLoadState('networkidle');

  const measured = await page
    .getByTestId('notice-deadline')
    .first()
    .evaluate((node) => {
      const style = getComputedStyle(node);
      return {
        declared: style.getPropertyValue('--bv-ddstamp-border').trim(),
        computed: style.borderTopWidth,
        paddingTop: style.paddingTop,
      };
    });

  // **비공허가 비교 앞에 선다** — 속성을 못 읽었으면 아래 등식은 빈 글자끼리 참이 된다.
  expect(measured.declared, '도장의 테두리 선언을 읽지 못했다').not.toBe('');
  expect(measured.computed, '도장의 테두리가 선언값과 다르다').toBe(measured.declared);
  expect(measured.paddingTop, '도장의 안쪽 여백이 서지 않았다').not.toBe('0px');
});

/**
 * **요약 타일이 어느 폭에서도 눌리지 않는다**(M14/14F · cr D2 · v M-2 · M17/17A D-4).
 *
 * 14F 의 앞 판은 타일 넷이 390px 에서 **한 줄에 눌려** 칸 하나가 ≈70px 였고, 사유 한 줄이 다섯
 * 줄로 쪼개졌다. `flex-wrap` 은 있었지만 타일이 0 까지 줄어들 수 있어 **wrap 이 발화하지
 * 않았다**.
 *
 * 그 꼴은 **기존 배치 단언 어디에도 걸리지 않는다** — 줄어드는 flex 자식은 가로로 넘치지도
 * 두 단이 되지도 않는다. 그래서 **상자 좌표**로 줄 수와 칸 폭을 센다(클래스 글자로 재면 스타일
 * 변종 하나가 지나간다 — 바로 위 test 가 그 함정을 실측한 자리다).
 *
 * **지금 타일은 넷이다**(M18/18R-1 D-17 — 기록 축 네 칸). 17A 가 둘로 줄인 뒤 18R-1 이 네 칸으로
 * 다시 세웠고, 이 주석은 그때까지 「둘로 줄였다」고 말하고 있었다. 두 폭 모두 한 줄이고, **눌림을
 * 막는 축은 그대로 칸의 폭**이다 — 그 축이 이 test 가 처음부터 재려던 것이고, 줄 수는 그 축이
 * 서는 방식일 뿐이다.
 *
 * 타일은 **집계 응답이 서면** 그려지므로(건이 0 건이어도 선다) 이 test 는 씨앗을 심지 않는다.
 */
test('결과 요약 타일이 좁은 화면에서도 눌리지 않는다', async ({ page }) => {
  await signIn(page);

  await page.setViewportSize({ ...WIDE });
  await page.goto('/results');
  await expect(page.getByTestId('results-tiles')).toBeVisible();
  await page.waitForLoadState('networkidle');

  const wide = await measureCells(page, 'results-tiles');
  // **비공허가 비교 앞에 선다** — 칸을 하나도 못 찾으면 아래 줄 세기는 공집합 위에서 참이다.
  expect(wide.length, '넓은 화면에서 성적표 네 칸이 아니다').toBe(4);
  expect(rowCountOf(wide), '넓은 화면에서는 한 줄이다').toBe(1);

  await page.setViewportSize({ ...NARROW });
  await page.waitForLoadState('networkidle');

  const narrow = await measureCells(page, 'results-tiles');
  expect(narrow.length, '좁은 화면에서 성적표 네 칸이 아니다').toBe(4);
  expect(rowCountOf(narrow), '좁은 화면에서 성적표 네 칸이 한 줄에 서지 않았다').toBe(1);
  /**
   * **줄 수만으로는 모자라다**: 칸이 0 까지 줄어든 꼴도 줄 수는 맞는다. 그래서 칸의 폭이 이 단언의
   * 축이고, 그 하한을 **칸 수에서 유도한다**(M18/18R-2 · 계약 D-2 · 사후 리뷰 M-12).
   *
   * 앞 판은 하한이 상수 `60` 이었고 그 위의 주석은 **130px 의 근거**(「화면의 3분의 1」)를 그대로
   * 말했다 — 리디자인이 그 수를 반 이하로 내리면서 주석을 남겼고, 60 은 **라벨이 쪼개지는 꼴을
   * 통과시킨다**(이 test 가 처음부터 막으려던 그 꼴이다. 앞 사고: 칸 ≈70px · 사유 한 줄이 다섯 줄로).
   *
   * 그래서 축이 **넷**이다 — 앞 셋은 하한이고 전부 유도되며, 넷째(M18/18R-3)는 등식이다:
   *   ⓐ 칸이 **제 몫**을 갖는다 — 묶음의 안쪽 폭에서 간격을 뺀 뒤 칸 수로 나눈 값. 줄어드는 자식
   *     (`flex-shrink`)으로 돌아가면 이 축이 붉는다(14F 가 당한 꼴이다).
   *   ⓑ 칸의 몫이 **뷰포트에서 유도한 하한**을 넘는다 — ⓐ 는 묶음의 폭에서 유도하므로 네 칸이
   *     **균등함을 유지한 채** 묶음째로 좁아지면 몫도 함께 줄어 통과한다(cr r1 M-3 · 계약 D-17).
   *     그 꼴을 막는 것은 묶음과 무관한 자리에서 온 수여야 한다 — 계약 D-2 의 문면 그대로
   *     **좁은 뷰포트 폭**을 칸 수로 나눈 뒤 간격을 뺀다. 앞 판의 상수 60 은 약하지만 **절대**
   *     하한이었다 — 이 축은 그 자리를 유도로 **대신하되 수로는 더 낮다**(실측: 뷰포트 몫 97.5px ·
   *     그 절반 48.75px < 60). 즉 「되세운다」가 아니라 **묶음과 무관한 절대 하한을 하나 둔다**가
   *     맞는 말이고, 60 ~ 48.75 사이의 좁힘은 아래 ⓒ 가 든다(cr r2 L-c).
   *
   *     **실측으로 둘의 몫이 갈린다**: 묶음을 적당히 좁히면(칸이 글자보다 좁아지는 지점) ⓒ 가
   *     먼저 말하고, 더 좁혀 **뷰포트 몫의 절반 아래**로 내려가면 ⓑ 가 말한다. 그러니 ⓑ 가 막는
   *     것은 「칸이 통째로 짜부라지는」 꼴이고 일상의 좁힘은 ⓒ 가 든다 — 둘 다 둔다.
   *   ⓒ 라벨이 **한 줄에 선다** — 글자의 영역을 범위로 집어 사각형 수를 센다(블록 요소는 상자가
   *     하나뿐이라 상자 높이로는 쪼개짐을 못 본다). 이것이 리뷰가 이름 붙인 축이다.
   *   ⓓ **이름 하나가 두 줄이 되어도 네 수가 같은 높이에 선다** — 이름의 길이가 칸마다 다르므로
   *     (「낙찰」 두 자 ↔ 「결과(개찰) 대기」 여덟 자) 이름이 길어지는 날 그 칸만 자란다. 수가 이름
   *     **위**에 있고 격자가 내용을 위에서부터 쌓는 덕에 그 자람이 수를 밀지 않는데, 그 덕을 단언이
   *     없으면 가운데 정렬로 돌리는 편집이 조용히 깬다(그때 「더해 보라」가 읽히지 않는다).
   *     **그 상태를 ⓒ 를 지난 뒤 이 test 안에서 세운다** — 그려진 그대로는 네 칸의 높이가 같아
   *     정렬이 무엇이든 그 수가 같고, 그러면 이 축이 ⓒ 에 지배된다(cr r1 M-1).
   */
  const squeezed = await page.evaluate(() => {
    const group = document.querySelector('[data-testid="results-tiles"]');
    if (group === null) {
      throw new Error('성적표 묶음을 찾지 못했다 — 아래 단언이 공허해진다');
    }
    const style = getComputedStyle(group);
    const inner =
      group.clientWidth - Number.parseFloat(style.paddingLeft) - Number.parseFloat(style.paddingRight);
    const cells = [...group.children];
    const gap = Number.parseFloat(style.columnGap);
    const share = (inner - (Number.isFinite(gap) ? gap : 0) * (cells.length - 1)) / cells.length;
    let lines = 0;
    const rows = cells.map((node) => {
      const texts = [...node.querySelectorAll('*')].filter(
        (one) => one.children.length === 0 && (one.textContent ?? '').trim() !== '',
      );
      const wrapped: string[] = [];
      for (const one of texts) {
        const range = document.createRange();
        range.selectNodeContents(one);
        const count = range.getClientRects().length;
        lines += count;
        if (count > 1) {
          wrapped.push(`${(one.textContent ?? '').trim()} (${count} 줄)`);
        }
      }
      /*
        **수의 위쪽 자리**(ⓓ · M18/18R-3 · 계약 D-6). 칸 이름이 길어져 라벨이 두 줄이 되면 그 칸만
        세로로 자라는데, 수는 라벨 **위**에 있으므로 그 자람이 수를 밀지 않아야 한다. 그 사실은
        격자가 칸을 늘여(`stretch`) 내용을 위에서부터 쌓는 데서 나오고, 가운데 정렬로 돌리는
        편집이 이 축을 깬다 — 그때 네 수가 서로 다른 높이에 서서 「더해 보라」가 읽히지 않는다.

        라벨의 상자 높이로는 못 본다(블록 요소는 두 줄도 상자가 하나다 — ⓒ 가 범위 사각형을 세는
        것과 같은 사유). 그래서 **수 자신의 위쪽**을 잰다.
      */
      const number = node.querySelector('.n');
      return {
        width: Math.round(node.getBoundingClientRect().width * 10) / 10,
        numberTop: number === null ? null : Math.round(number.getBoundingClientRect().top * 10) / 10,
        wrapped,
      };
    });
    // **뷰포트에서 유도한 하한**(ⓑ) — 묶음의 폭을 쓰지 않는다. 바깥 여백은 모르는 값이라 보수적으로
    // 0 으로 두고, 그래서 이 하한은 「칸 넷이 좁은 화면을 균등히 나눌 때의 몫」의 **상한**이 아니라
    // 그 몫 자체다. 묶음이 좁아져도 이 수는 움직이지 않는다.
    const viewportShare =
      (document.documentElement.clientWidth - (Number.isFinite(gap) ? gap : 0) * (cells.length - 1)) /
      cells.length;
    return {
      share: Math.round(share * 10) / 10,
      viewportShare: Math.round(viewportShare * 10) / 10,
      lines,
      rows,
    };
  });

  // **비공허가 비교 앞에 선다** — 몫이나 글자를 못 읽었으면 아래 둘이 공집합 위에서 참이다.
  expect(squeezed.share, '칸의 몫을 읽지 못했다').toBeGreaterThan(0);
  expect(squeezed.lines, '칸 안에서 글자를 하나도 찾지 못했다').toBeGreaterThan(squeezed.rows.length);
  expect(
    squeezed.rows.filter((one) => one.width < squeezed.share - 1),
    `좁은 화면에서 타일이 제 몫(${squeezed.share}px)보다 좁다: ${JSON.stringify(squeezed.rows)}`,
  ).toStrictEqual([]);

  /**
   * ⓑ **묶음이 통째로 좁아지는 꼴**을 막는다 — ⓐ 는 묶음의 폭에서 유도하므로 균등 수축에는
   * 조용하다. 여백을 모르므로 뷰포트에서 유도한 몫의 **절반**을 하한으로 둔다(바깥 여백이 화면
   * 폭의 절반을 먹는 판을 상정하지 않는다). 올리기만 하는 수다.
   */
  const VIEWPORT_SHARE_FLOOR = 0.5;
  expect(
    squeezed.rows.filter((one) => one.width < squeezed.viewportShare * VIEWPORT_SHARE_FLOOR),
    `좁은 화면에서 타일이 뷰포트 몫(${squeezed.viewportShare}px)의 ${VIEWPORT_SHARE_FLOOR} 에 못 미친다: ${JSON.stringify(squeezed.rows)}`,
  ).toStrictEqual([]);
  expect(
    squeezed.rows.flatMap((one) => one.wrapped),
    '좁은 화면에서 타일의 글자가 쪼개졌다',
  ).toStrictEqual([]);

  /**
   * ⓓ **이름 하나가 두 줄이 되어도 네 수는 같은 높이에 선다**(M18/18R-3 · 계약 D-17).
   *
   * 한 줄에 선 네 수는 더해 보라는 초대이고, 그 초대가 읽히려면 눈이 한 줄을 훑을 수 있어야 한다.
   * 칸 이름의 길이는 칸마다 다르므로(「낙찰」 두 자 ↔ 「결과(개찰) 대기」 여덟 자) 이름이 길어지는
   * 날 **그 칸만 세로로 자란다** — 수가 이름 **위**에 있고 격자가 내용을 위에서부터 쌓는 덕에 그
   * 자람이 수를 밀지 않는다. 이 단언이 그 덕을 못박는다.
   *
   * **그 상태를 이 자리에서 세운다**(cr r1 M-1). 앞 판은 그려진 그대로의 위쪽 자리를 견주었는데,
   * 네 칸의 내용 높이가 같은 동안에는 격자의 정렬이 무엇이든 그 수가 같다 — 즉 그 단언이 **처음으로
   * 붉을 수 있는 상태가 없었다**(리뷰어가 정렬 셋을 바꿔 재서 distinct tops 가 늘 1 임을 보였다).
   * 칸 높이가 갈리는 유일한 길은 이름 감김이고 그 날은 바로 위 ⓒ 가 먼저 붉으므로, ⓓ 는 ⓒ 에
   * **지배돼 있었다**.
   *
   * 그래서 ⓒ 를 지난 **뒤에** 넷째 칸의 이름을 길게 **바꿔** 감기게 하고(글자를 더하지 않는다 —
   * 그 노드의 글자를 갈아 끼운다), **실제로 감겼음을 먼저 단언**한 다음 네 수의 위쪽을 견준다.
   * 탐침이 끝난 뒤의 화면은 버리는 것이라 되돌리지 않는다: Playwright 의 `page` 는 **test 마다 새
   * 것**이고 이 test 는 이 파일의 **마지막**이다(둘 다 실측으로 확인했다).
   *
   * 수를 손으로 적지 않는다 — **네 칸의 자리가 서로 같은가**만 본다.
   */
  const control = squeezed.rows.map((one) => one.numberTop);

  expect(control.filter((one) => one === null), '칸에서 수를 찾지 못했다 — 아래가 공허하다').toStrictEqual([]);
  // 통제군 — 감기기 **전**에는 정렬이 무엇이든 같다(그래서 이 수만으로는 아무것도 재지 못한다).
  expect(new Set(control).size, `감기기 전부터 네 수가 어긋났다: ${JSON.stringify(squeezed.rows)}`).toBe(1);

  const widened = await page.evaluate(() => {
    const group = document.querySelector('[data-testid="results-tiles"]');
    if (group === null) {
      throw new Error('성적표 묶음을 찾지 못했다 — 아래 단언이 공허해진다');
    }
    const label = group.querySelector('[data-testid="tile-undecided"] .l');
    if (label === null) {
      throw new Error('넷째 칸의 이름을 찾지 못했다 — 탐침이 설 자리가 없다');
    }
    const shapeOf = () => {
      const range = document.createRange();
      range.selectNodeContents(label);
      return {
        lines: range.getClientRects().length,
        height: Math.round(label.getBoundingClientRect().height * 10) / 10,
      };
    };
    const before = shapeOf();
    // 이름을 **갈아 끼운다**(더하지 않는다) — 감기는 날을 이 자리에서 만든다.
    label.textContent = '감김을 세우는 탐침 이름 — 한 줄에 들지 않을 만큼 길다';
    const after = shapeOf();
    return {
      before,
      after,
      tops: [...group.children].map((node) => {
        const number = node.querySelector('.n');
        return number === null ? null : Math.round(number.getBoundingClientRect().top * 10) / 10;
      }),
    };
  });

  /*
    **비공허가 비교 앞에 선다** — 탐침이 감기게 하지 못했으면 아래 등식은 통제군과 같은 상태를
    다시 재는 것이고, 그것이 바로 이 지적이 가리킨 공허다. 그래서 두 축으로 받는다: 줄이 늘었고
    그 이름의 **상자가 자랐다**(줄만 세면 글꼴 눈금이 바뀌는 날 둘 다 1 로 접힐 수 있다).

    **칸의 높이로는 재지 않는다**(실측에서 걸렸다): 격자는 한 줄의 칸을 **늘여** 높이를 맞추므로
    내용이 길어진 칸도 형제와 같은 높이다. 즉 「칸 높이가 갈린다」는 거짓이고, 자라는 것은 그
    **내용**이다 — 그 내용이 늘어난 칸 안에서 수를 아래로 미는 것이 가운데 정렬이고, 바로 그
    편집이 아래 등식에서 붉는다.
  */
  expect(
    widened.after.lines,
    `탐침이 이름을 감기게 하지 못했다 — 아래 등식이 통제군과 같은 상태를 다시 잰다: ${JSON.stringify(widened)}`,
  ).toBeGreaterThan(widened.before.lines);
  expect(
    widened.after.height,
    `이름이 감겼는데 그 상자가 자라지 않았다 — 탐침이 세우려던 상태가 아니다: ${JSON.stringify(widened)}`,
  ).toBeGreaterThan(widened.before.height);
  expect(widened.tops.filter((one) => one === null), '칸에서 수를 찾지 못했다 — 아래가 공허하다').toStrictEqual([]);
  expect(
    new Set(widened.tops).size,
    `이름 하나가 두 줄이 된 뒤 네 수가 같은 높이에 서지 않았다: ${JSON.stringify(widened)}`,
  ).toBe(1);
});
