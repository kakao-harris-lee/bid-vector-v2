import { expect, test, type Page } from '@playwright/test';

import type { BidCase } from '../src/api/queries';

/**
 * **하단 탭의 수 배지가 아이콘의 오른쪽 위 모서리에 걸친다**(M18/18R-5 D-1 · D-3 · 계약 갱신 ①).
 *
 * 앞 판의 배지는 세로 묶음의 셋째 항목이라 **라벨 아래 줄**을 차지했고, 왼쪽 자동 여백이
 * 교차축 끝으로 밀어 **칸의 오른쪽 아래 구석**에 앉았다 — 운영자가 본 「글자 아래 · 화면 맨
 * 아래 가장자리」가 그 두 줄이다.
 *
 * **「오른쪽 위에 있다」만으로는 모자란다**(계약 갱신 ①). 그 다음 판은 배지의 오른끝을 붙박고
 * 왼쪽으로 자라게 해서, 자리 단언 다섯을 모두 지키면서 두 자리 수가 아이콘을 거의 다 덮었다.
 * 그래서 **덮는 넓이**와 **자라는 방향**을 함께 잰다.
 *
 * **클래스 글자를 세지 않는다**(D-3). 이 결함은 같은 선언이 조건에 따라 다른 자리를 낸 것이라
 * 선언을 읽는 단언으로는 갈리지 않는다 — 브라우저가 푼 **상자 좌표**로만 잰다.
 *
 * **왜 스모크인가.** 이 단언은 배지 둘이 **정해진 수로** 선 상태를 폭마다 다시 만들어야 한다.
 * 실 백엔드를 쓰는 여정에서는 그 수가 씨앗과 서버의 셈에 달려 있어 세 자리 수를 만들려면 건
 * 백 개를 심어야 한다. 이 레인은 출하 번들을 `vite preview` 로 띄우므로 배지가 읽는 두 읽기만
 * 가로채면 수가 **입력**이 된다.
 *
 * 가짜 응답의 **모양은 생성 타입에서 온다** — 본문을 `BidCase` 로 박아 두면 계약이 움직일 때
 * 손으로 쓴 미러가 조용히 남지 않고 타입 검사가 멈춘다.
 */

/** 좁은 폭 셋 — 가장 좁은 자리 · 대표 휴대폰 · 탭이 가장 넓어지는 자리(744 가 391~767 을 대표한다). */
const WIDTHS = [360, 390, 744] as const;
const HEIGHT = 844;

/**
 * 자릿수 셋을 돈다. 배지는 수가 길어지면 **폭만** 자라므로, 한 자리만 재면 「칸 안인가 · 라벨과
 * 겹치지 않는가 · 아이콘을 얼마나 덮는가」가 가장 짧은 배지에서만 선다. 네 자리 이상은 단언하지
 * 않는다 — 계약의 「알려진 제한」이 그 자리를 잰 값으로 든다.
 */
const RUNS = [
  { id: '한 자리', unread: 7, cases: 3 },
  { id: '두 자리', unread: 12, cases: 24 },
  { id: '세 자리', unread: 128, cases: 128 },
] as const;

/** 배지가 서는 주 탭 둘의 표지 — 모으는 것은 DOM 이고(앞머리), 이 둘은 **기대값**이다. */
const BADGE_PREFIX = 'nav-tab-';
const UNREAD_BADGE = 'nav-tab-unread';
const BID_BOX_BADGE = 'nav-tab-bid-box';

/**
 * **사이드바의 같은 배지 둘**(v M-1). 이 slice 가 자리를 표(`BADGE_PLACE_CLASS`)로 갈라서 표의 한
 * 줄로 사이드바가 깨질 수 있게 됐는데, 그 자리를 재는 단언이 어디에도 없었다 — 사이드바 줄에 하단
 * 탭의 값을 넣어도, 오른쪽 끝으로 미는 여백을 걷어도 전건이 초록이었다.
 */
const SIDEBAR_BADGE_PREFIX = 'nav-';
const SIDEBAR_UNREAD_BADGE = 'nav-unread';
const SIDEBAR_BID_BOX_BADGE = 'nav-bid-box';
/** 사이드바가 서는 폭 하나(`md` = 768px 위) — 이 slice 가 바꾸지 않은 쪽의 대조다. */
const WIDE_WIDTH = 1280;

/** 배지가 선 탭이 **현재 탭일 때**(v L-3) — 스모크가 `/` 만 열면 그 둘은 늘 비활성이다. */
const CURRENT_TAB_PATH = '/inbox';

/** 아이콘을 덮어도 되는 몫 — 「모서리에 걸친다」가 뜻하는 것(계약 갱신 ① ⑥). */
const MAX_ICON_COVER = 1 / 4;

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

interface Served {
  unread: number;
  cases: readonly BidCase[];
}

/**
 * 배지가 읽는 두 자리만 채운다 — 나머지 `/api/**` 는 이 레인의 기본 그대로(백엔드 없음)다.
 *
 * 돌려주는 값은 **살아 있는 수**다: 자릿수를 바꾸거나 통제군(수를 0 으로 내린 판)을 만들 때 이
 * 값을 고치고 다시 들어가면 된다. 새로 `route` 를 걸면 앞 핸들러가 남아 어느 쪽이 답했는지 말할
 * 수 없다.
 */
async function serveCounts(page: Page): Promise<Served> {
  const live: Served = { unread: 0, cases: [] };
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

interface Box {
  readonly left: number;
  readonly right: number;
  readonly top: number;
  readonly bottom: number;
  readonly width: number;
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
  /** 그 칸이 **현재 자리**인가 — `aria-current` 가 선 칸이다(v L-3). */
  readonly current: boolean;
}

/** 사이드바의 한 줄. 이 slice 는 이 자리를 바꾸지 않았고, **그대로인지**를 잰다(v M-1). */
interface Row {
  readonly box: Box;
  /** 줄의 **안쪽** 오른끝 — 상자 오른끝에서 그 줄의 오른쪽 덧말을 뺀 자리다. */
  readonly innerRight: number;
  readonly badge: Box | null;
  readonly badgeTestId: string | null;
  readonly badgeText: string | null;
  readonly labelText: string | null;
}

interface Sample {
  readonly innerWidth: number;
  readonly innerHeight: number;
  readonly tabs: readonly Tab[];
  readonly sidebar: readonly Row[];
}

/**
 * 탭 줄과 사이드바를 **한 번에** 읽는다. 둘을 따로 읽으면 같은 상자 읽기가 두 벌이 되어 web 축의
 * 중복 래칫(한도 0)에 걸린다 — 좁은 폭에서는 사이드바 줄이, 넓은 폭에서는 탭 칸이 크기 0 으로
 * 돌아오므로 **읽는 쪽이 자기 자리만** 본다.
 */
async function measure(page: Page, prefix: string): Promise<Sample> {
  return page.evaluate(([badgePrefix, sidePrefix]) => {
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
        width: round(one.width),
        height: round(one.height),
      };
    };
    const side = document.querySelector('nav[aria-label]:not(.bv-tabbar)');
    const sidebar = [...(side?.querySelectorAll('a') ?? [])].map((row) => {
      const badge = row.querySelector(`[data-testid^="${sidePrefix}"]`);
      const box = boxOf(row)!;
      return {
        box,
        innerRight: round(box.right - Number.parseFloat(getComputedStyle(row).paddingRight)),
        badge: boxOf(badge),
        badgeTestId: badge === null ? null : badge.getAttribute('data-testid'),
        badgeText: badge === null ? null : badge.textContent,
        // 사이드바의 라벨은 **맨 글자**라 상자가 없다 — 줄의 글자에서 수를 뺀 것이 라벨이다.
        // **끝에서 자른다**(cr r2 LOW-2): 첫 일치 치환은 라벨에 수가 드는 날 라벨 쪽을 잘라
        // 먹고, 이름 단언이 **그 잘린 값으로** 정규식을 지어 조용히 통과한다.
        labelText: (row.textContent ?? '').slice(0, (row.textContent ?? '').length - (badge?.textContent ?? '').length),
      };
    });
    const bar = document.querySelector('nav.bv-tabbar');
    if (bar === null) {
      return { innerWidth: window.innerWidth, innerHeight: window.innerHeight, tabs: [], sidebar };
    }
    // 탭 줄의 칸만 — 펼침 패널(`#nav-more`)의 줄은 다른 자리다.
    const cells = [...bar.querySelectorAll('li')].filter((one) => one.closest('#nav-more') === null);
    return {
      innerWidth: window.innerWidth,
      innerHeight: window.innerHeight,
      sidebar,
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
          current: link !== null && link.getAttribute('aria-current') !== null,
        };
      }),
    };
  }, [prefix, SIDEBAR_BADGE_PREFIX] as const);
}

const overlapWidth = (one: Box, other: Box): number => Math.min(one.right, other.right) - Math.max(one.left, other.left);
const overlapHeight = (one: Box, other: Box): number => Math.min(one.bottom, other.bottom) - Math.max(one.top, other.top);
const overlaps = (one: Box, other: Box): boolean => overlapWidth(one, other) > 0 && overlapHeight(one, other) > 0;
const overlapArea = (one: Box, other: Box): number =>
  Math.max(0, overlapWidth(one, other)) * Math.max(0, overlapHeight(one, other));

const json = (box: Box): string => `[${box.left},${box.top}→${box.right},${box.bottom}]`;

/** 배지가 아이콘의 **오른쪽 위 모서리에 걸쳤는가** — 위반이면 무엇이 어긋났는지 말한다. */
function violationsOf(where: string, tab: Tab, others: readonly Tab[]): readonly string[] {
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
    width: icon.right - iconMidX,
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
  // **모서리에 걸친다 == 덮는 넓이가 1/4 이하다**(계약 갱신 ① ⑥). 「오른쪽 위에 있다」만으로는
  // 아이콘을 거의 다 덮는 판이 그 단언을 지나간다(첫 구현이 그랬다).
  const covered = overlapArea(badge, icon);
  const iconArea = icon.width * icon.height;
  if (iconArea <= 0) {
    out.push(`${where}: 아이콘 상자의 넓이가 0 이다 — 덮는 몫을 말할 수 없다`);
  } else if (covered > iconArea * MAX_ICON_COVER) {
    out.push(`${where}: 배지가 아이콘을 너무 덮는다 (${covered} / ${iconArea} = ${Math.round((covered / iconArea) * 100)}%)`);
  }
  if (overlaps(badge, label)) {
    out.push(`${where}: 배지가 라벨 상자와 겹친다 (배지 ${json(badge)} · 라벨 ${json(label)})`);
  }
  if (badge.left < cell.left || badge.right > cell.right || badge.top < cell.top || badge.bottom > cell.bottom) {
    out.push(`${where}: 배지가 탭 칸의 상자 밖이다 (배지 ${json(badge)} · 칸 ${json(cell)})`);
  }
  // **이웃 탭의 아이콘·라벨을 건드리지 않는다**(계약 갱신 ① — 세 자리 수의 자리). 칸 안이라는
  // 단언이 이미 막지만, 칸 경계가 움직이는 날 이 축이 따로 선다.
  for (const other of others) {
    for (const [what, box] of [
      ['아이콘', other.icon],
      ['라벨', other.label],
    ] as const) {
      if (box !== null && overlaps(badge, box)) {
        out.push(`${where}: 배지가 이웃 탭의 ${what} 상자와 겹친다 (배지 ${json(badge)} · 이웃 ${json(box)})`);
      }
    }
  }
  return out;
}

/**
 * 오른끝이 자릿수에 대해 **자라는가**(계약 갱신 ① ⑦ · cr L-2). `strict` 면 반드시 커져야 하고,
 * 아니면 줄지만 않으면 된다.
 *
 * 앞 판은 두 자리와 세 자리를 **각각 한 자리와** 견주었는데, 한 자리는 배지의 최소 폭(바닥)에
 * 걸려 두 자리와 **1px**(20 · 21) 밖에 차이가 나지 않는다 — 글꼴이 조금만 좁아지면 구조가
 * 멀쩡한데 붉는다.
 * 그래서 **반드시 커지는 자리는 한 자리 → 세 자리** 하나로 좁히고, 이웃한 판 사이에는 「줄지
 * 않는다」만 건다. 둘을 함께 걸어야 「두 자리에서 되레 줄었다」가 빠져나가지 않는다.
 */
function notGrownOf(where: string, before: Sample, after: Sample, strict: boolean): readonly string[] {
  return after.tabs.flatMap((one, at) => {
    const was = before.tabs[at]?.badge?.right ?? null;
    const now = one.badge?.right ?? null;
    if (was === null || now === null || (strict ? now > was : now >= was)) {
      return [];
    }
    return [`${where}: ${one.badgeTestId ?? ''} 의 오른끝이 ${was} → ${now} 다`];
  });
}

/**
 * **접근 가능한 이름에 수가 들어 있는가**(D-2 · v L-4). 글자를 이어 붙인 값(`textContent`)을 읽는
 * 단언은 배지에 `aria-hidden="true"` 가 붙어 **이름에서 수가 빠진** 판을 지나간다 — 그래서 이름은
 * 역할로 묻는다.
 *
 * 라벨과 수 사이를 `\s*` 로 두는 까닭은 이웃한 속 요소의 글자를 이을 때 사이를 띄울지가 엔진의
 * 몫이기 때문이다. 계약이 잠그는 것은 **차례**(라벨 다음에 수)이지 그 틈이 아니다.
 */
async function expectNamedLink(page: Page, where: string, label: string, count: string): Promise<void> {
  // 라벨과 **수를 같은 규율로** 막는다(cr r2 LOW-4) — 지금 수는 늘 숫자지만 한 함수 안에서
  // 규율이 갈리면 읽는 사람이 그 까닭을 찾게 된다.
  const quote = (one: string): string => one.replace(/[.*+?^${}()|[\]\\]/gu, '\\$&');
  await expect(
    page.getByRole('link', { name: new RegExp(`^${quote(label)}\\s*${quote(count)}$`, 'u') }),
    `${where}: 「${label} ${count}」 로 읽히는 링크가 없다 — 이름에서 수가 빠졌다`,
  ).toHaveCount(1);
}

/**
 * 판 둘이 같은 준비를 쓴다(cr r2 LOW-6) — 수를 심고 폭을 세운다. 폭 셋을 도는 판은 **한 `live` 를
 * 판마다 고쳐 쓰므로** 이 함수를 쓰지 않는다(여기서는 준비가 한 번이다).
 */
async function serveAt(page: Page, width: number, run: (typeof RUNS)[number]): Promise<void> {
  const live = await serveCounts(page);
  live.unread = run.unread;
  live.cases = Array.from({ length: run.cases }, (_, no) => openCase(no + 1));
  await page.setViewportSize({ width, height: HEIGHT });
}

test('하단 탭의 배지가 좁은 폭 셋에서 아이콘 오른쪽 위 모서리에 걸친다', async ({ page }) => {
  // 이 한 판이 이동 열두 번(폭 셋 × (판 셋 + 통제군))과 역할 질의 열여덟 번을 진다 — 예산
  // 하나로는 빠듯하다(cr r2 LOW-1). 폭을 **한 test 로 모은 까닭**(돈 폭의 집합을 test 를 가로지른
  // 공유 상태 없이 재는 것)은 그대로 두고 여유만 산다.
  test.slow();
  const live = await serveCounts(page);
  /** 실제로 **돈** 폭 — 목록 상수를 다시 맞대면 목록에서 폭을 빼는 변이가 초록이다(v L-5). */
  const readViewports: string[] = [];

  for (const width of WIDTHS) {
    await page.setViewportSize({ width, height: HEIGHT });

    const seen: { readonly run: string; readonly sample: Sample }[] = [];
    for (const run of RUNS) {
      const at = `폭 ${width} · ${run.id}`;
      live.unread = run.unread;
      live.cases = Array.from({ length: run.cases }, (_, no) => openCase(no + 1));
      // 기대값은 **fixture 의 수 그대로**다(cr L-3). 출하 셈 함수를 거쳐 만들면 그 함수가 틀어질
      // 때 기대값도 같이 틀어져 조용해진다 — `openCase()` 는 전부 비종단이라 수가 곧 길이다.
      const expected = [
        { testId: BID_BOX_BADGE, text: String(run.cases) },
        { testId: UNREAD_BADGE, text: String(run.unread) },
      ];
      // **비공허가 비교 앞에 선다** — 기대 자체가 0 이면 아래 전부가 공허하게 초록이다.
      expect(expected.filter((one) => one.text === '0'), `${at}: 배지가 서지 않는 fixture 다`).toStrictEqual([]);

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

      expect(
        badged.flatMap((one) => violationsOf(at, one, sample.tabs.filter((other) => other !== one))),
        `${at}: 배지의 자리`,
      ).toStrictEqual([]);

      // **접근 가능한 이름의 차례**(D-2) — 라벨 다음에 수다. 기대값은 그 칸이 **실제로 든**
      // 라벨과 수를 이은 것이라, 라벨이 비면 차례를 말할 것이 없다 — 그 자리를 먼저 막는다.
      expect(badged.filter((one) => (one.labelText ?? '') === ''), `${at}: 배지가 선 탭의 라벨이 비었다`).toStrictEqual([]);
      expect(
        badged.map((one) => one.linkText),
        `${at}: 탭 링크의 글자 차례가 라벨 → 수가 아니다`,
      ).toStrictEqual(badged.map((one) => `${one.labelText ?? ''}${one.badgeText ?? ''}`));
      for (const one of badged) {
        await expectNamedLink(page, at, one.labelText ?? '', one.badgeText ?? '');
      }

      seen.push({ run: run.id, sample });
    }
    expect(seen, `폭 ${width}: 돈 판의 수가 다르다`).toHaveLength(RUNS.length);

    /*
      **배지는 오른쪽으로 자란다**(계약 갱신 ① ⑦) — 자릿수가 달라도 아이콘 쪽 끝(왼끝)이 움직이지
      않는다. 왼끝을 붙박지 않으면 수가 길어질수록 배지가 아이콘 위로 밀려 들어간다.

      칸 폭은 자릿수에 달려 있지 않으므로(`flex-1` 의 기준이 0 이다) 이 등식은 **정확히** 선다 —
      허용 오차를 두지 않는다.
    */
    const first = seen[0]!;
    const last = seen[seen.length - 1]!;
    expect(last.run, '마지막 판이 가장 긴 수가 아니다 — 아래 「자란다」가 그 판을 가리킨다').toBe(RUNS[2].id);
    const notGrown = [...notGrownOf(`폭 ${width}: 한 자리 → 세 자리`, first.sample, last.sample, true)];
    for (const [no, { run, sample }] of seen.entries()) {
      expect(
        sample.tabs.map((one) => one.badge?.left ?? null),
        `폭 ${width}: ${run} 수에서 배지의 왼끝이 움직였다 — 왼쪽으로 자란다`,
      ).toStrictEqual(first.sample.tabs.map((one) => one.badge?.left ?? null));
      if (no > 0) {
        notGrown.push(...notGrownOf(`폭 ${width}: ${run} 는 앞 판보다 좁다`, seen[no - 1]!.sample, sample, false));
      }
    }
    // 왼끝의 등식만으로는 「배지 폭이 그대로다」와 구별되지 않는다 — 오른끝이 **자란다**.
    expect(notGrown, `폭 ${width}: 배지가 오른쪽으로 자라지 않는다`).toStrictEqual([]);

    /*
      **배지가 줄을 차지하지 않는다**(D-1) — 통제군은 **수를 0 으로 내린 판**이다.

      같은 줄의 배지 없는 칸과 견주는 길은 공허하다: 칸들이 한 줄에서 서로 늘어나(`items-stretch`)
      배지가 줄을 하나 차지하던 판에서도 다섯 칸의 높이가 같았다(착수 실측). 배지가 칸을 키우는지는
      **배지가 아예 없는 판**과 견주어야 보인다.
    */
    live.unread = 0;
    live.cases = [];
    await page.goto('/');
    // **양성 기다림 닻**(cr L-1). 「배지가 없다」는 **빈 화면에서도 참**이라, 탭이 아직 서지 않은
    // 순간에 재면 통제군이 비어 거짓 빨강이 난다 — 측정 판과 달리 기다릴 것이 없는 쪽이다.
    const cells = page.locator('nav.bv-tabbar > ul > li');
    await expect(cells, `폭 ${width}: 통제군에서 탭 줄이 서지 않았다`).toHaveCount(first.sample.tabs.length);
    await expect(page.getByTestId(UNREAD_BADGE), `폭 ${width}: 통제군에서 알림 배지가 섰다`).toHaveCount(0);
    const control = await measure(page, BADGE_PREFIX);

    expect(
      control.tabs.filter((one) => one.badge !== null),
      `폭 ${width}: 통제군에 배지가 섰다 — 높이 등식이 공허하다`,
    ).toStrictEqual([]);
    expect(control.tabs, `폭 ${width}: 통제군의 탭 수가 다르다`).toHaveLength(first.sample.tabs.length);
    for (const { run, sample } of seen) {
      expect(
        sample.tabs.map((one) => one.cell.height),
        `폭 ${width}: ${run} 수의 배지가 탭 칸을 키웠다`,
      ).toStrictEqual(control.tabs.map((one) => one.cell.height));
    }

    readViewports.push(`${control.innerWidth}x${control.innerHeight}`);
  }

  /*
    **돈 폭의 집합**(v L-5 · 터치 타깃 여정의 선례 꼴). 기대를 글자로 적는 까닭은 목록에서 폭을
    빼는 변이를 잡기 위해서다 — 목록 상수를 다시 맞대면 그 목록이 한 폭으로 줄어도 참이다. 재는
    것은 요청한 폭이 아니라 **브라우저가 연 폭**이다(`window` 가 돌려준 값).
  */
  expect([...readViewports].sort(), '전수가 실제로 돈 폭').toStrictEqual(['360x844', '390x844', '744x844']);
});

/**
 * **배지가 선 탭이 현재 탭일 때**(v L-3). 스모크가 `/` 만 열면 배지가 서는 두 탭은 늘 비활성이라,
 * 「현재 탭에서만 배지를 아래로 내린」 변이가 전건을 지나갔다. 지금 활성 어조는 글자 굵기와 색뿐
 * 이라 결함은 아니지만, 자리를 선택 상태로 가르는 날 이 축이 선다.
 */
test('현재 탭에 선 배지도 아이콘 오른쪽 위 모서리에 걸친다', async ({ page }) => {
  await serveAt(page, WIDTHS[1], RUNS[1]);

  await page.goto(CURRENT_TAB_PATH);
  // 이 판이 읽는 배지는 **알림 하나**다(현재 자리가 그 탭이고, 나머지 칸에서 보는 것은 아이콘과
  // 라벨의 상자다) — 그래서 입찰함 읽기를 기다리지 않는다.
  await expect(page.getByTestId(UNREAD_BADGE), '현재 탭의 알림 배지가 보이지 않는다').toBeVisible();
  const sample = await measure(page, BADGE_PREFIX);
  expect(sample.innerWidth, '요청한 폭으로 서지 않았다').toBe(WIDTHS[1]);

  const current = sample.tabs.filter((one) => one.current);
  // **비공허가 먼저다** — 현재 자리가 배지 선 탭이어야 이 판이 `/` 의 되풀이가 아니다.
  expect(
    current.map((one) => one.badgeTestId),
    '현재 자리가 배지 선 탭이 아니다 — 이 판은 앞 test 의 되풀이다',
  ).toStrictEqual([UNREAD_BADGE]);
  expect(
    current.flatMap((one) => violationsOf('현재 탭', one, sample.tabs.filter((other) => other !== one))),
    '현재 탭에 선 배지의 자리',
  ).toStrictEqual([]);
});

/**
 * **사이드바의 배지는 줄의 오른쪽 끝 그대로다**(D-2 · PR 수용 기준 · v M-1).
 *
 * 이 slice 는 자리를 선언 하나에서 **표**(`BADGE_PLACE_CLASS`)로 갈랐다. 넓은 화면은 손대지
 * 않았으나, 표의 `nav` 줄 하나로 깨질 수 있게 된 것은 이 slice 가 만든 자리다 — 그 줄에서 오른쪽
 * 끝으로 미는 여백을 걷어도, 하단 탭의 값을 넣어도 전건이 초록이었다.
 *
 * 「오른쪽 끝」은 줄 상자의 오른끝이 아니라 **안쪽** 오른끝이다(줄이 양옆에 덧말을 둔다).
 */
test('넓은 폭의 사이드바 배지는 줄의 안쪽 오른쪽 끝에 붙는다', async ({ page }) => {
  const run = RUNS[1];
  await serveAt(page, WIDE_WIDTH, run);

  await page.goto('/');
  // **배지 둘을 다 기다린다**(v r2 R2-L1). 이 판은 아래에서 배지 **둘**의 등식을 단언하는데 그
  // 둘은 서로 다른 읽기에서 온다 — 한쪽만 기다리면 다른 쪽 응답이 늦은 날 「fixture 와 다르다」로
  // 붉는다(입찰함 응답을 300ms 늦춘 판이 실제로 그랬다). 가려지는 결함이 아니라 거짓 빨강이다.
  await expect(page.getByTestId(SIDEBAR_UNREAD_BADGE), '사이드바의 알림 배지가 보이지 않는다').toBeVisible();
  await expect(page.getByTestId(SIDEBAR_BID_BOX_BADGE), '사이드바의 입찰함 배지가 보이지 않는다').toBeVisible();
  const sample = await measure(page, BADGE_PREFIX);
  expect(sample.innerWidth, '요청한 폭으로 서지 않았다').toBe(WIDE_WIDTH);

  const badged = sample.sidebar.filter((one) => one.badge !== null);
  expect(
    badged.map((one) => ({ testId: one.badgeTestId, text: one.badgeText })),
    '사이드바에 선 배지가 fixture 와 다르다',
  ).toStrictEqual([
    { testId: SIDEBAR_BID_BOX_BADGE, text: String(run.cases) },
    { testId: SIDEBAR_UNREAD_BADGE, text: String(run.unread) },
  ]);

  expect(
    badged.flatMap((row) => {
      const badge = row.badge!;
      const out: string[] = [];
      const who = row.badgeTestId ?? '';
      if (Math.abs(badge.right - row.innerRight) > 0.01) {
        out.push(`${who}: 배지의 오른끝이 줄의 안쪽 오른끝과 다르다 (${badge.right} ≠ ${row.innerRight})`);
      }
      // 오른끝은 위 등식이 잡으므로 여기서는 나머지 세 변을 본다.
      if (badge.left < row.box.left || badge.top < row.box.top || badge.bottom > row.box.bottom) {
        out.push(`${who}: 배지가 줄의 상자 밖이다 (배지 ${json(badge)} · 줄 ${json(row.box)})`);
      }
      return out;
    }),
    '사이드바 배지의 자리',
  ).toStrictEqual([]);

  for (const row of badged) {
    await expectNamedLink(page, '사이드바', (row.labelText ?? '').trim(), row.badgeText ?? '');
  }
});
