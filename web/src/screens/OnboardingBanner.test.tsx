// @vitest-environment jsdom
import { QueryClient, QueryClientProvider, useQuery } from '@tanstack/react-query';
import { cleanup, render, screen, within } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApiError } from '../api/apiError';
import * as queries from '../api/queries';
import { ONBOARDING_ITEM_ORDER } from '../display/onboardingDisplay';

import { ONBOARDING_QUERY_KEY, OnboardingBanner } from './OnboardingBanner';

vi.mock('../api/queries');

type Checklist = queries.OnboardingChecklist;

function checklist(overrides: Partial<Checklist> = {}): Checklist {
  return { completed: [], pending: [], awaiting: [], ...overrides };
}

const mocked = vi.mocked(queries);

beforeEach(() => {
  vi.resetAllMocks();
});

afterEach(() => {
  cleanup();
});

/**
 * 주 탭 화면의 진입 배너(D-7E2b-4) — **서버 `pending` 이 비어 있지 않을 때만** 뜬다.
 *
 * 앞 판은 이 술어의 **음성 쪽을 세는 자리가 없었다**(v r1 M-2 · CR r1 MEDIUM): 여정은 미완이
 * 있는 상태에서만 배너를 보았고, 홈 화면 test 는 자동 mock 이 `undefined` 를 내 배너가 아예
 * 렌더되지 않았다. 「조건을 지우고 항상 띄운다」가 전건을 초록으로 지났다.
 */
describe('진입 배너 — 없는 사실을 지어내지 않는다', () => {
  /**
   * **질의가 끝났다는 양성 신호**. 배너의 「뜨지 않는다」는 음성 단언인데, 응답이 닿기 **전**에도
   * 참이다 — `waitFor` 로 감싸면 첫 렌더에서 바로 통과하고 test 가 끝난다. 실제로 그 꼴이었다:
   * 「선행 대기까지 센다」 변이(B3)가 **초록으로 지나갔다**. 같은 질의를 쓰는 이 표지를 먼저
   * 기다린 뒤에 음성 단언을 **한 번만** 센다.
   */
  function BannerSettled() {
    const checklist = useQuery({ queryKey: ONBOARDING_QUERY_KEY, queryFn: queries.readOnboardingChecklist });
    return checklist.isPending ? null : <span data-testid="banner-settled" />;
  }

  function renderBanner() {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const router = createMemoryRouter(
      [
        {
          path: '/',
          element: (
            <>
              <OnboardingBanner />
              <BannerSettled />
            </>
          ),
        },
        { path: '/start', element: <p>시작하기 자리</p> },
      ],
      { initialEntries: ['/'] },
    );
    return render(
      <QueryClientProvider client={client}>
        <RouterProvider router={router} />
      </QueryClientProvider>,
    );
  }

  it('미완이 있으면 뜨고 그 수가 서버의 미완 수다', async () => {
    mocked.readOnboardingChecklist.mockResolvedValue(
      checklist({ completed: ['TRADE_NAME'], pending: ['BUSINESS_TYPES', 'LICENSES', 'BUDGET_RANGE'] }),
    );
    renderBanner();

    const banner = await screen.findByTestId('onboarding-banner');
    expect(banner.textContent).toContain('3');
    expect(within(banner).getByRole('link').getAttribute('href')).toBe('/start');
  });

  it('미완이 0 이면 뜨지 않는다 — 전부 채운 운영자에게 「0개 있습니다」가 서지 않는다', async () => {
    mocked.readOnboardingChecklist.mockResolvedValue(checklist({ completed: [...ONBOARDING_ITEM_ORDER] }));
    renderBanner();

    await screen.findByTestId('banner-settled');
    expect(screen.queryByTestId('onboarding-banner')).toBeNull();
  });

  /** 선행 대기는 **막지도 채우지도 않는다** — 미완이 아니므로 배너를 띄울 사유가 아니다. */
  it('선행 대기만 남으면 뜨지 않는다', async () => {
    mocked.readOnboardingChecklist.mockResolvedValue(
      checklist({
        completed: ['TRADE_NAME'],
        awaiting: [{ item: 'CONSTRUCTION_CAPACITY', prerequisite: 'NARA_READINESS' }],
      }),
    );
    renderBanner();

    await screen.findByTestId('banner-settled');
    expect(screen.queryByTestId('onboarding-banner')).toBeNull();
  });

  /** 읽지 못했으면 **아무것도 그리지 않는다** — 실패를 「미완 0」으로도 「미완 있음」으로도 접지 않는다. */
  it('읽기가 실패하면 뜨지 않는다', async () => {
    mocked.readOnboardingChecklist.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderBanner();

    await screen.findByTestId('banner-settled');
    expect(screen.queryByTestId('onboarding-banner')).toBeNull();
  });
});
