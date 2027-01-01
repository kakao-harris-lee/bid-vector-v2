import { expect, test, type Page } from '@playwright/test';

import type { BidCase } from '../src/api/queries';
import { openCaseCountOf } from '../src/display/bidBoxDisplay';

/**
 * **하단 탭의 수 배지가 아이콘의 오른쪽 위에 선다**(M18/18R-5 D-1 · D-3).
 *
 * 앞 판의 배지는 세로 묶음의 셋째 항목이라 **라벨 아래 줄**을 차지했고, 왼쪽 자동 여백이
 * 교차축 끝으로 밀어 **칸의 오른쪽 아래 구석**에 앉았다 — 운영자가 본 「글자 아래 · 화면 맨
 * 아래 가장자리」가 그 두 줄이다(착수 실측: 배지 아래 끝이 칸의 아래 끝이고 거기서 화면
 * 바닥까지가 탭바의 아래 여백 10 뿐이다).
 *
 * **클래스 글자를 세지 않는다**(D-3). 이 결함은 **같은 클래스 하나**(`ml-auto`)가 묶음의
 * 방향에 따라 다른 자리를 낸 것이다 — 선언을 읽는 단언은 두 자리를 가르지 못한다. 그래서
 * 브라우저가 푼 **상자 좌표**로만 잰다.
 *
 * **왜 스모크인가.** 이 단언은 배지 둘이 **정해진 수로** 선 상태를 폭마다 다시 만들어야 한다.
 * 실 백엔드를 쓰는 여정에서는 그 수가 씨앗과 서버의 셈에 달려 있어 두 자리 수를 만들려면 건
 * 열 개 이상을 심어야 한다. 이 레인은 출하 번들을 `vite preview` 로 띄우므로 배지가 읽는 두
 * 읽기만 가로채면 수가 **입력**이 된다.
 *
 * 가짜 응답의 **모양은 생성 타입에서 온다** — 본문을 `BidCase` 로 박아 두면 계약이 움직일 때
 * 손으로 쓴 미러가 조용히 남지 않고 타입 검사가 멈춘다.
 */

/** 좁은 폭 셋 — 가장 좁은 자리 · 대표 휴대폰 · 탭이 가장 넓어지는 자리(744 가 391~767 을 대표한다). */
const WIDTHS = [360, 390, 744] as const;
const HEIGHT = 844;

/**
 * 자릿수를 **둘** 돈다. 배지는 수가 길어지면 폭만 자라므로(실측: 한 자리 20 · 두 자리 25~28),
 * 한 자리만 재면 「칸 안인가 · 라벨과 겹치지 않는가」가 가장 짧은 배지에서만 선다.
 */
const RUNS = [
  { id: '한 자리', unread: 7, cases: 3 },
  { id: '두 자리', unread: 12, cases: 24 },
] as const;

/** 배지가 서는 주 탭 둘의 표지 — 모으는 것은 DOM 이고(앞머리), 이 둘은 **기대값**이다. */
const BADGE_PREFIX = 'nav-tab-';
const UNREAD_BADGE = 'nav-tab-unread';
const BID_BOX_BADGE = 'nav-tab-bid-box';

/** 비종단 상태 하나로 건을 찍어 낸다 — 배지가 세는 것이 **지금 들여다볼 건**이라 종단은 빠진다. */
function openCase(at: number): BidCase {
  return {
    caseId: at,
    noticeNumber: `SYN-18R5-${at}`,
    noticeRound: '00',
    bidKind: 'REAL',
    state: 'PRICE_RECEIVED',
    caseVersion: 1,
    nextCheckpointKind: 'NONE',
    nextCheckpointAt: null,
    overdue: false,
    reconciliationCandidate: false,
    noticeKnown: false,
    noticeTitle: null,
    demandAgencyName: null,
    noticeAgencyName: null,
    noticeStatus: null,
    higherNoticeRound: null,
  };
}

/**
 * 배지가 읽는 두 자리만 채운다 — 나머지 `/api/**` 는 이 레인의 기본 그대로(백엔드 없음)다.
 *
 * 돌려주는 값은 **살아 있는 수**다: 통제군(수를 0 으로 내린 판)을 만들 때 이 값을 고치고 다시
 * 들어가면 된다. 새로 `route` 를 걸면 앞 핸들러가 남아 어느 쪽이 답했는지 말할 수 없다.
 */
async function serveCounts(page: Page, run: (typeof RUNS)[number]): Promise<Served> {
  const live: Served = { unread: run.unread, cases: Array.from({ length: run.cases }, (_, at) => openCase(at + 1)) };
  // **정규식으로 고른다** — glob 의 `?` 는 한 글자 자리표라 `/api/notifications/read` 같은 형제
  // 경로까지 받는다(이 레인에서 그 요청이 돌지 않더라도 선택자가 말하는 것과 달라진다).
  await page.route(/\/api\/notifications(\?|$)/u, async (route) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      // 배지가 읽는 것은 **헤더**다(본문 행이 아니다) — 그래서 행을 보내지 않아도 수가 선다.
      headers: { 'X-Total-Count': String(live.unread), 'X-Unread-Count': String(live.unread) },
      body: '[]',
    });
  });
  await page.route(/\/api\/bid-cases(\?|$)/u, async (route) => {
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(live.cases) });
  });
  return live;
}

interface Served {
  unread: number;
  cases: readonly BidCase[];
}

interface Box {
  readonly left: number;
  readonly right: number;
  readonly top: number;
  readonly bottom: number;
  readonly height: number;
}

interface Tab {
  readonly cell: Box;
  readonly icon: Box | null;
  readonly label: Box | null;
  readonly badge: Box | null;
  readonly labelText: string | null;
  readonly badgeTestId: string | null;
  readonly badgeText: string | null;
  /** 접근 가능한 이름의 **차례** — DOM 의 글자를 그대로 이은 값이다(라벨 다음에 수). */
  readonly linkText: string | null;
}

interface Sample {
  readonly innerWidth: number;
  readonly tabs: readonly Tab[];
}

async function measure(page: Page, prefix: string): Promise<Sample> {
  return page.evaluate((badgePrefix) => {
    const round = (one: number): number => Math.round(one * 100) / 100;
    const boxOf = (node: Element | null): Box | null => {
      if (node === null) {
        return null;
      }
      const one = node.getBoundingClientRect();
      return {
        left: round(one.left),
        right: round(one.right),
        top: round(one.top),
        bottom: round(one.bottom),
        height: round(one.height),
      };
    };
    const bar = document.querySelector('nav.bv-tabbar');
    if (bar === null) {
      return { innerWidth: window.innerWidth, tabs: [] };
    }
    // 탭 줄의 칸만 — 펼침 패널(`#nav-more`)의 줄은 다른 자리다.
    const cells = [...bar.querySelectorAll('li')].filter((one) => one.closest('#nav-more') === null);
    return {
      innerWidth: window.innerWidth,
      tabs: cells.map((cell) => {
        const link = cell.querySelector('a, button');
        const badge = cell.querySelector(`[data-testid^="${badgePrefix}"]`);
        const label = cell.querySelector('span:not([data-testid])');
        return {
          cell: boxOf(cell)!,
          icon: boxOf(cell.querySelector('svg')),
          label: boxOf(label),
          labelText: label === null ? null : label.textContent,
          badge: boxOf(badge),
          badgeTestId: badge === null ? null : badge.getAttribute('data-testid'),
          badgeText: badge === null ? null : badge.textContent,
          linkText: link === null ? null : link.textContent,
        };
      }),
    };
  }, prefix);
}

const overlaps = (one: Box, other: Box): boolean =>
  one.left < other.right && other.left < one.right && one.top < other.bottom && other.top < one.bottom;

const json = (box: Box): string => `[${box.left},${box.top}→${box.right},${box.bottom}]`;

/** 배지가 아이콘의 **오른쪽 위**에 걸쳤는가 — 위반이면 무엇이 어긋났는지 말한다(D-3 ① ~ ④). */
function violationsOf(where: string, tab: Tab): readonly string[] {
  const { badge, icon, label, cell } = tab;
  if (badge === null) {
    return [];
  }
  if (icon === null || label === null) {
    return [`${where}: 배지가 선 탭에 아이콘이나 라벨이 없다 — 나머지 단언이 공허하다`];
  }
  const iconMidX = (icon.left + icon.right) / 2;
  const iconMidY = (icon.top + icon.bottom) / 2;
  const badgeMidX = (badge.left + badge.right) / 2;
  const badgeMidY = (badge.top + badge.bottom) / 2;
  const quadrant: Box = {
    left: iconMidX,
    right: icon.right,
    top: icon.top,
    bottom: iconMidY,
    height: iconMidY - icon.top,
  };
  const out: string[] = [];
  if (!overlaps(badge, quadrant)) {
    out.push(`${where}: 배지가 아이콘의 오른쪽 위 사분면과 겹치지 않는다 (배지 ${json(badge)} · 사분면 ${json(quadrant)})`);
  }
  if (badgeMidX <= iconMidX) {
    out.push(`${where}: 배지 가운데가 아이콘 가운데보다 오른쪽이 아니다 (${badgeMidX} ≤ ${iconMidX})`);
  }
  if (badgeMidY >= iconMidY) {
    out.push(`${where}: 배지 가운데가 아이콘 가운데보다 위가 아니다 (${badgeMidY} ≥ ${iconMidY})`);
  }
  if (overlaps(badge, label)) {
    out.push(`${where}: 배지가 라벨 상자와 겹친다 (배지 ${json(badge)} · 라벨 ${json(label)})`);
  }
  if (badge.left < cell.left || badge.right > cell.right || badge.top < cell.top || badge.bottom > cell.bottom) {
    out.push(`${where}: 배지가 탭 칸의 상자 밖이다 (배지 ${json(badge)} · 칸 ${json(cell)})`);
  }
  return out;
}

for (const run of RUNS) {
  test(`하단 탭의 배지가 아이콘 오른쪽 위에 선다 — ${run.id} 수`, async ({ page }) => {
    const live = await serveCounts(page, run);
    const served = live.cases;
    const expected = [
      { testId: BID_BOX_BADGE, text: String(openCaseCountOf(served)) },
      { testId: UNREAD_BADGE, text: String(run.unread) },
    ];
    // **비공허가 비교 앞에 선다** — 기대 자체가 0 이면 아래 전부가 공허하게 초록이다.
    expect(expected.filter((one) => one.text === '0'), '배지가 서지 않는 fixture 다').toStrictEqual([]);

    for (const width of WIDTHS) {
      const at = `폭 ${width}`;
      await page.setViewportSize({ width, height: HEIGHT });
      await page.goto('/');
      await expect(page.getByTestId(UNREAD_BADGE), `${at}: 알림 배지가 보이지 않는다`).toBeVisible();
      await expect(page.getByTestId(BID_BOX_BADGE), `${at}: 입찰함 배지가 보이지 않는다`).toBeVisible();

      const sample = await measure(page, BADGE_PREFIX);
      expect(sample.innerWidth, `${at}: 요청한 폭으로 서지 않았다`).toBe(width);

      const badged = sample.tabs.filter((one) => one.badge !== null);
      // **수의 등식**(D-3 비공허) — 선 배지의 표지와 글자가 fixture 가 말한 그대로여야 한다.
      expect(
        badged.map((one) => ({ testId: one.badgeTestId, text: one.badgeText })),
        `${at}: 선 배지가 fixture 와 다르다`,
      ).toStrictEqual(expected);

      expect(badged.flatMap((one) => violationsOf(at, one)), `${at}: 배지의 자리`).toStrictEqual([]);

      /*
        **배지가 줄을 차지하지 않는다**(D-1) — 통제군은 **수를 0 으로 내린 판**이다.

        같은 줄의 배지 없는 칸과 견주는 길은 **공허하다**: 칸들이 한 줄에서 서로 늘어나(`items-stretch`)
        배지가 줄을 하나 차지하던 판에서도 다섯 칸의 높이가 같았다(착수 실측: 전부 59.5). 배지가
        칸을 키우는지는 **배지가 아예 없는 판**과 견주어야 보인다(그 판의 실측은 48).
      */
      live.unread = 0;
      live.cases = [];
      await page.goto('/');
      await expect(page.getByTestId(UNREAD_BADGE), `${at}: 통제군에서 알림 배지가 섰다`).toHaveCount(0);
      const control = await measure(page, BADGE_PREFIX);
      live.unread = run.unread;
      live.cases = served;

      expect(
        control.tabs.filter((one) => one.badge !== null),
        `${at}: 통제군에 배지가 섰다 — 높이 등식이 공허하다`,
      ).toStrictEqual([]);
      expect(control.tabs, `${at}: 통제군의 탭 수가 다르다`).toHaveLength(sample.tabs.length);
      expect(
        sample.tabs.map((one) => one.cell.height),
        `${at}: 배지가 탭 칸을 키웠다`,
      ).toStrictEqual(control.tabs.map((one) => one.cell.height));

      // **접근 가능한 이름의 차례**(D-2) — 라벨 다음에 수다. 기대값은 그 칸이 **실제로 든**
      // 라벨과 수를 이은 것이라, 라벨이 비면 차례를 말할 것이 없다 — 그 자리를 먼저 막는다.
      expect(
        badged.filter((one) => (one.labelText ?? '') === ''),
        `${at}: 배지가 선 탭의 라벨이 비었다`,
      ).toStrictEqual([]);
      expect(
        badged.map((one) => one.linkText),
        `${at}: 탭 링크의 글자 차례가 라벨 → 수가 아니다`,
      ).toStrictEqual(badged.map((one) => `${one.labelText ?? ''}${one.badgeText ?? ''}`));
    }
  });
}
