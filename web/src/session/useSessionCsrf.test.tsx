// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApiError } from '../api/apiError';
import { hasCsrf, rememberCsrf } from '../api/client';
import * as queries from '../api/queries';

import { type SessionCsrfState, useSessionCsrf } from './useSessionCsrf';

vi.mock('../api/queries');

/**
 * **`../api/client` 를 대역으로 바꾸지 않는다**(M17/17e-csrf-ready D-2). 이 파일이 재는 등식의
 * 한쪽이 그 모듈의 **실제 전역 값**이다 — 대역으로 바꾸면 「기억했다」가 다른 그릇에서 측정돼
 * 등식이 언제나 참이 된다.
 */
const mocked = vi.mocked(queries);

interface Seen {
  readonly csrf: SessionCsrfState;
  /** 그 렌더 **그 순간**의 `hasCsrf()` — 나중에 한 번 재면 틈을 보지 못한다. */
  readonly held: boolean;
}

let seen: Seen[] = [];

function Probe() {
  const { csrf, signedIn } = useSessionCsrf();
  seen.push({ csrf, held: hasCsrf() });
  return <p data-testid="probe">{`${csrf}|${String(signedIn)}`}</p>;
}

function renderProbe() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  render(
    <QueryClientProvider client={client}>
      <Probe />
    </QueryClientProvider>,
  );
}

const face = (): string => screen.getByTestId('probe').textContent ?? '';

describe('세션 CSRF 신호 — 「쓸 수 있다」는 기억한 뒤에만 참이다 (M17/17e-csrf-ready)', () => {
  beforeEach(() => {
    vi.resetAllMocks();
    seen = [];
    rememberCsrf(null);
  });

  afterEach(() => {
    cleanup();
    // 모듈 전역이라 **이 자리가 치운다** — 남기면 다음 test 가 앞 test 가 기억한 값을 본다.
    rememberCsrf(null);
  });

  it('응답이 닿기 전에는 pending 이고 쥔 값이 없다', async () => {
    // 끝나지 않는 조회 — 틈을 **시간이 아니라 상태로** 연다.
    mocked.readSession.mockReturnValue(new Promise(() => {}));
    renderProbe();

    expect((await screen.findByTestId('probe')).textContent).toBe('pending|null');
    expect(hasCsrf()).toBe(false);
  });

  /**
   * **D-2 의 등식**: 신호가 `ready` 인 **모든 렌더**에서 `hasCsrf()` 가 참이다. 한 번만 재면
   * 「끝난 뒤에는 참이다」를 재게 되고, 결함이 사는 자리(응답 도착과 effect 사이의 한 렌더)를
   * 그대로 지난다 — 그래서 렌더마다 적어 두고 전수로 센다.
   */
  it('ready 인 렌더에서 쥔 값이 없을 수 없다', async () => {
    mocked.readSession.mockResolvedValue({ csrf: 'csrf-value', expiresAt: '2099-01-01T00:00:00Z' });
    renderProbe();

    await waitFor(() => expect(face()).toBe('ready|true'));
    const ready = seen.filter((one) => one.csrf === 'ready');
    expect(ready.length, 'ready 렌더가 없으면 이 등식은 공허하다').toBeGreaterThan(0);
    expect(ready.filter((one) => !one.held)).toStrictEqual([]);
    // **음성 대조** — 그 틈이 실제로 있었다. `pending` 렌더가 0 이면 위 전수는 「틈이 없는 판」을
    // 재고 지나가므로, 결함을 되돌리는 변이를 붉히지 못한다.
    expect(seen.some((one) => one.csrf === 'pending')).toBe(true);
  });

  /**
   * **D-4** — 조회가 실패로 끝나면 신호가 `pending` 에 머물지 않는다. 머물면 그 절이 조용히
   * 영영 잠기고, 화면은 「잠깐 기다리는 중」과 「영영 안 열림」을 같은 얼굴로 낸다.
   */
  it('조회가 실패로 끝나면 unavailable 이고 ready 였던 적이 없다', async () => {
    mocked.readSession.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderProbe();

    await waitFor(() => expect(face()).toBe('unavailable|null'));
    expect(hasCsrf()).toBe(false);
    expect(seen.filter((one) => one.csrf === 'ready')).toStrictEqual([]);
  });

  /** 세션이 없으면 **값을 기억하지 않는다**(fail-closed) — 그래서 `ready` 도 아니다. */
  it('세션이 없으면 unavailable 이고 쥔 값이 없다', async () => {
    mocked.readSession.mockResolvedValue(null);
    renderProbe();

    await waitFor(() => expect(face()).toBe('unavailable|false'));
    expect(hasCsrf()).toBe(false);
    expect(seen.filter((one) => one.csrf === 'ready')).toStrictEqual([]);
  });
});
