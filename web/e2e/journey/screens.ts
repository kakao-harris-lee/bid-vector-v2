import type { Page } from '@playwright/test';

import { search } from './shared';

/**
 * **좁은 폭의 목록** — 화면 전수를 도는 spec 둘이 함께 돈다(M18/18R-4 · 계약 E-6).
 *
 * 한 자리에 두는 까닭은 폭을 더하거나 빼는 일이 **두 레인에 같이** 걸리게 하려는 것이다. 다만
 * 각 spec 의 단언은 이 상수를 다시 맞대지 않는다 — 그러면 목록에서 폭을 빼도 참인 항등식이 된다.
 * 단언은 루프 안에서 **실제로 읽은 뷰포트**를 모아 그 자리에 글자로 적은 기대 집합과 맞댄다.
 *
 * 둘째 폭(360×800)은 새 디자인 계획서 §5 Phase 4 가 **겨눈 폭**이다(`docs/new-design/REDESIGN-PLAN.md`
 * 의 「360px 폭」). 있는 폭을 빼지 않는다 — 더하는 쪽이다.
 */
export const NARROW_VIEWPORTS = [
  { width: 390, height: 844 },
  { width: 360, height: 800 },
] as const;

/**
 * 여정 레인이 도는 **화면 전수와 화면별 하한** — 한 자리다(M18/18R-2).
 *
 * 앞 판은 이 표가 터치 타깃 spec 안에 살았다. 둘째 게이트(대비)가 같은 화면 전수를 돌아야 하는데
 * spec 을 spec 이 들여오면 Playwright 가 그 test 를 **두 번 수집한다** — 그래서 표를 공유 모듈로
 * 꺼냈다. 자리 표와의 등식을 재는 게이트(`scripts/journey-screen-table.test.mjs`)가 **이 파일**을
 * AST 로 읽는다.
 *
 * `slotId` 는 `src/routes.tsx` 의 자리 표와 **집합 등식**으로 묶인다 — 새 화면이 자리 표에 들어오면
 * 이 표가 모를 때 붉는다. 그래서 행을 더하거나 뺄 수 없고, 상태가 둘인 화면은 **한 행 안에서**
 * `searchState` 로 둘째 상태를 든다.
 *
 * **하한이 전수 단언 앞에 선다**: 「보이는 것」 필터가 집합을 비우면 전수 단언은 조용히 초록이
 * 된다(공집합의 모든 원소가 어떤 기준이든 넘는다). 그래서 하한이 **게이트마다** 있고 둘 다
 * 필수다 — 새 화면이 한쪽 하한만 적고 들어오지 못한다.
 *
 *  · `touchMinCount` — 그 화면에서 보이는 **누르는 자리**의 수(터치 타깃 게이트).
 *  · `contrastMinCount` — 그 화면에서 보이는 **글자를 담은 노드**의 수(대비 게이트).
 *
 * 그리고 하한이 아닌 수 하나가 더 있다(D-13 ⓑ):
 *
 *  · `inactiveTextCount` — 대비 게이트가 **모집단 밖으로 센** 글자 노드의 수. 비활성 컨트롤의
 *    글자는 기준 자신의 예외라 측정하지 않는데(WCAG 1.4.3), **그 예외가 새 우회다** — 글자를
 *    비활성으로 표시하면 모집단에서 사라진다. 그래서 이 수는 하한이 아니라 **등식**이다: 늘어나면
 *    붉고, 새 예외는 이 선언을 고치는 일로 드러난다. 두 판에서 같은 수여야 한다(실측).
 *
 * 두 하한은 **올리기만** 한다(계약). 실측값보다 낮게 두는 자리가 있는 것은 데이터에 매여 한 장
 * 늘고 주는 화면에서 실측값을 박으면 잡음으로 붉기 때문이고, 그 수가 하는 일은 「필터가 집합을
 * 비우지 않았다」를 보는 것이다.
 *
 * `contrastMinCount` 의 실측(M18/18R-2 — **두 판이 같은 수였다**). 계약 D-15 로 모집단을 넓힌
 * 뒤의 수다: onboarding 69 · home 기본 23 · home 검색 185 · worksheet 18 · bid-box 25 ·
 * results 67 · inbox 15 · settings 112 · login 8 · not-found 9. 넓히기 전과 달라진 곳은 둘이고
 * (onboarding +2 · settings +2 — 고르는 상자와 가상 요소가 들어왔다) 나머지는 그대로다.
 * **그 수를 박지 않는다** — 워크시트는 같은 레인 안에서도 앞 여정이 건을 세우면 19 가 됐다(실측).
 * 하한은 그 수의 절반 안팎이다.
 *
 * 경로는 **문자열 리터럴**로 적는다 — 등식 게이트가 AST 로 읽는 자리이고, 식으로 적으면 그
 * 게이트가 값을 읽지 못해 던진다.
 */
export const JOURNEY_SCREENS = [
  {
    slotId: 'onboarding',
    path: '/start',
    ready: 'screen-onboarding',
    touchMinCount: 13,
    contrastMinCount: 40,
    inactiveTextCount: 0,
  },
  /**
   * 홈은 **두 상태로** 선다(M14/14B — M13 잔여 §12.3 (w) ⓗ).
   *
   * 앞 판은 측정 **전에** 검색을 걸어 **검색 결과 상태만** 쟀다. 그런데 운영자가 매일 여는 것은
   * 기본 상태(제안 목록)이고, 그 상태의 카드·칩은 이 게이트의 눈 밖이었다 — 거기에 하한에 못
   * 미치는 컨트롤이 있어도 아무도 붉지 않았다.
   *
   * 검색 상태의 터치 하한 8 은 **앞 판 그대로**다(하한은 올리기만 한다 — 실측 49 라 여유가
   * 넉넉하고, 그 수를 하한으로 박으면 카드 속내가 바뀔 때마다 이 줄이 흔들린다).
   *
   * 기본 상태의 터치 하한 10 은 **실측 12 보다 낮게** 둔다(`borderedControls` 하한과 같은 판단).
   * 제안 목록은 계정의 감시 조건에 매여 한 장 늘고 주는 자리다.
   */
  {
    slotId: 'home',
    path: '/',
    ready: 'screen-home',
    touchMinCount: 10,
    contrastMinCount: 15,
    inactiveTextCount: 0,
    searchState: { touchMinCount: 8, contrastMinCount: 40, inactiveTextCount: 0, query: '합성' },
  },
  // M13/13C — 금액 복사 버튼이 늘어 **다시 조였다**(실측 8 · 여유 0). 하한은 올리기만 한다.
  {
    slotId: 'worksheet',
    path: '/notices/SYN-M9-OPEN-NOT-OPENED/000',
    ready: 'screen-worksheet',
    touchMinCount: 8,
    contrastMinCount: 12,
    inactiveTextCount: 0,
  },
  // M14/14D — 입찰함에 고르기 둘과 종류 전환 버튼이 늘고 두 화면을 와이어프레임 배치로 다시 짰다.
  // 계약 「겹치는 자리」가 이 하한을 **올리기만**으로 못박으므로 **실측한 계수로** 올렸다
  // (cr M-1 — 앞 판은 약속만 하고 올리지 않아, 더한 컨트롤을 되돌려도 게이트가 초록이었다).
  // M18/18R-4 — 시작하기 배너가 이 화면에 선다(계약 D-4 · E-7). 배너가 내는 것은 **누르는 자리
  // 하나와 글자 셋**이라(제목 · 사유 줄 · 링크) 두 하한을 앞 값에서 **그만큼만** 올린다. 실측
  // 계수를 여기 옮겨 적지 않는다 — 그 수는 실행에 따라 다르고(고른 spec 과 전건이 달랐다) 손으로
  // 옮긴 수는 곧 낡는다. **이 하한은 배너를 지키는 단언이 아니다**(숨긴 배너가 전건에서 이 하한을
  // 지났다 — 그 일은 배너 집합의 등식이 든다). 하는 일은 「보이는 것 필터가 집합을 비우지 않았다」다.
  {
    slotId: 'bid-box',
    path: '/bids?tab=closed',
    ready: 'screen-bid-box',
    touchMinCount: 15,
    contrastMinCount: 18,
    inactiveTextCount: 0,
  },
  // M18/18R-4 — 같은 배너 몫만큼 올렸다(위 입찰함 주석과 같은 판단).
  {
    slotId: 'results',
    path: '/results',
    ready: 'screen-results',
    touchMinCount: 22,
    contrastMinCount: 43,
    inactiveTextCount: 0,
  },
  // M18/18R-4 — 같은 배너 몫만큼 올렸다(위 입찰함 주석과 같은 판단).
  {
    slotId: 'inbox',
    path: '/inbox',
    ready: 'screen-inbox',
    touchMinCount: 13,
    contrastMinCount: 13,
    inactiveTextCount: 0,
  },
  {
    slotId: 'settings',
    path: '/settings',
    ready: 'screen-settings',
    touchMinCount: 27,
    contrastMinCount: 30,
    // 폼이 채워지기 전까지 비활성인 「비밀번호 바꾸기」 하나(D-13 — 실측, 두 판에서 같다).
    inactiveTextCount: 1,
  },
  // 로그인 자리에는 **탐색을 그리지 않는다**(착수 판정) — 그래서 터치 하한이 폼의 버튼 하나다.
  {
    slotId: 'login',
    path: '/login',
    ready: 'screen-login',
    touchMinCount: 1,
    contrastMinCount: 3,
    inactiveTextCount: 0,
  },
  {
    slotId: 'not-found',
    path: '/no-such-place',
    ready: 'screen-not-found',
    touchMinCount: 5,
    contrastMinCount: 3,
    inactiveTextCount: 0,
  },
] as const;

export type JourneyScreen = (typeof JOURNEY_SCREENS)[number];

/**
 * 화면 하나가 **서는 상태** — 들어가는 걸음과 그 상태의 하한 둘.
 *
 * 루프가 자리 이름을 열거하지 않는 것이 요점이다 — 뒤 레인이 다른 화면에 둘째 상태를 붙여도
 * 루프를 고치지 않는다.
 */
export interface ScreenState {
  /** 실패 메시지에 붙는 이름. 상태가 하나뿐인 화면은 빈 글자라 앞 판과 같은 메시지가 선다. */
  readonly id: string;
  readonly touchMinCount: number;
  readonly contrastMinCount: number;
  /** 하한이 아니라 **등식**이다(D-13 ⓑ) — 모집단 밖으로 센 글자 노드의 수. */
  readonly inactiveTextCount: number;
  readonly enter: (page: Page) => Promise<void>;
}

export function statesOf(screen: JourneyScreen): readonly ScreenState[] {
  const base: ScreenState = {
    id: 'searchState' in screen ? '기본' : '',
    touchMinCount: screen.touchMinCount,
    contrastMinCount: screen.contrastMinCount,
    inactiveTextCount: screen.inactiveTextCount,
    enter: async () => undefined,
  };
  if (!('searchState' in screen)) {
    return [base];
  }
  const { touchMinCount, contrastMinCount, inactiveTextCount, query } = screen.searchState;
  return [
    base,
    {
      id: '검색 결과',
      touchMinCount,
      contrastMinCount,
      inactiveTextCount,
      // 빈 목록은 카드 안의 타깃을 하나도 내지 않는다 — 그래서 둘째 상태는 **검색을 지난다**.
      enter: async (page) => {
        await search(page, query);
      },
    },
  ];
}
