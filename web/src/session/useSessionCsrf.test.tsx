// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, cleanup, render, screen, waitFor } from '@testing-library/react';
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
  readonly signedIn: boolean | null;
  /** 그 렌더 **그 순간**의 `hasCsrf()` — 나중에 한 번 재면 틈을 보지 못한다. */
  readonly held: boolean;
}

let seen: Seen[] = [];

function Probe() {
  const { csrf, signedIn } = useSessionCsrf();
  seen.push({ csrf, signedIn, held: hasCsrf() });
  return <p data-testid="probe">{`${csrf}|${String(signedIn)}`}</p>;
}

/** 캐시를 **두 마운트에 걸쳐** 쓰는 test 가 있으므로 그릇을 받을 수 있게 둔다. */
function renderProbe(client = new QueryClient({ defaultOptions: { queries: { retry: false } } })): QueryClient {
  render(
    <QueryClientProvider client={client}>
      <Probe />
    </QueryClientProvider>,
  );
  return client;
}

const face = (): string => screen.getByTestId('probe').textContent ?? '';

interface Deferred<T> {
  readonly promise: Promise<T>;
  readonly settle: (value: T) => void;
}

function deferred<T>(): Deferred<T> {
  let settle!: (value: T) => void;
  const promise = new Promise<T>((done) => {
    settle = done;
  });
  return { promise, settle };
}

/**
 * 응답을 놓고 **그 응답을 따라간다** — 고정 지연을 두지 않는다(cr r1 LOW).
 *
 * 조회 함수가 그 promise 에 **먼저** 매달렸으므로 여기서 같은 promise 를 기다리면 우리 차례는
 * 그 속행 뒤에 온다. 속행은 기억할지 건너뛸지를 동기로 끝내므로, 이 기다림이 풀린 시점에는
 * 그 판정이 이미 났다.
 */
async function releaseAndFollow<T>(one: Deferred<T>, value: T): Promise<void> {
  await act(async () => {
    one.settle(value);
    await one.promise;
  });
}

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

  /**
   * **D-6 — 브라우저에서 401 은 「세션 없음」이다**(cr r1 MEDIUM). `GET /api/session` 은 서버의
   * 무인증 허용 목록 밖이라 쿠키가 없거나 폐기된 요청을 **인증 필터가 401 로 끊는다**. 404 는
   * 운영자 자격 헤더로 인증을 지난 경우뿐이고 화면은 그 헤더를 보내지 않는다 — 그러니 화면이
   * 실제로 받는 「세션 없음」의 답은 401 이다.
   *
   * 그 답을 「읽기 실패」로 읽으면 `signedIn` 이 영영 `null` 이라 설정 화면의 로그인 가드가
   * 서지 못하고, 로그인이 필요한 사람에게 「새로고침하십시오」가 뜬다.
   */
  it('조회가 401 이면 세션 없음으로 읽는다 — 읽기 실패가 아니다', async () => {
    mocked.readSession.mockRejectedValue(new ApiError(401, 'UNAUTHENTICATED'));
    renderProbe();

    await waitFor(() => expect(face()).toBe('unavailable|false'));
    expect(hasCsrf()).toBe(false);
  });

  /**
   * **「세션 없음」은 캐시에 남아서는 안 된다**(D-6 의 수단 쪽 조건).
   *
   * 로그인 자리는 받은 값을 기억만 하고 **캐시를 비우지 않는다**. 그래서 로그아웃 상태로
   * 보호 화면을 한 번 열어 둔 사람이 로그인하면, 다음 화면이 마운트하는 순간 그 묵은 답을 먼저
   * 본다 — 「세션 없음」이 **data 로** 캐시에 들어 있으면 방금 로그인한 사람에게 로그인 얼굴이
   * 선다(배경 재조회가 닿기 전까지). 오류로 남아 있으면 그 자리에서 `pending` 으로 돌아간다.
   *
   * 붙잡고 놓는 순서로만 잰다 — 타이머를 쓰지 않는다.
   */
  it('로그인한 뒤 새 화면이 묵은 「세션 없음」을 다시 말하지 않는다', async () => {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });

    // ⓐ 로그아웃 상태로 보호 화면을 연다 — 조회가 401 이고, 그 답이 캐시에 남는다.
    mocked.readSession.mockRejectedValue(new ApiError(401, 'UNAUTHENTICATED'));
    renderProbe(client);
    await waitFor(() => expect(face()).toBe('unavailable|false'));
    // **음성 대조** — 이 단계에서는 실제로 「세션 없음」이었다(ⓒ 가 공허하지 않다).
    expect(seen.some((one) => one.signedIn === false)).toBe(true);
    cleanup();

    // ⓑ 로그인했다 — 로그인 자리가 하는 그대로 값만 기억하고 캐시는 그대로 둔다.
    rememberCsrf('csrf-value');
    let release!: (value: queries.SessionResponse) => void;
    mocked.readSession.mockReturnValue(
      new Promise<queries.SessionResponse>((done) => {
        release = done;
      }),
    );
    seen = [];
    renderProbe(client);

    // ⓒ 응답을 놓기 **전** — 묵은 답이 한 번도 서지 않는다.
    expect(face()).toBe('pending|null');
    expect(seen.filter((one) => one.signedIn === false)).toStrictEqual([]);

    // ⓓ 놓으면 열린다.
    release({ csrf: 'csrf-value', expiresAt: '2099-01-01T00:00:00Z' });
    await waitFor(() => expect(face()).toBe('ready|true'));
  });

  /**
   * **D-7 — 늦게 닿은 응답은 기억하지 않는다**(vr r1 L-1).
   *
   * 뒤처리(`endSessionLocally`)는 쥔 값을 버리고 캐시를 비운다. 그런데 기억이 조회 함수 안에
   * 있으므로 **비운 캐시가 그 기억을 막지 못한다** — 그 사이 새 로그인이 쥔 값을 살아남은 옛
   * 조회의 응답이 지우거나 옛 값으로 덮는다. 캐시에서 버려진 조회의 응답은 기억하지 않아야 한다.
   *
   * 관찰자가 떠난 판과 남은 판을 **둘 다** 잰다: 뒤처리는 이동과 함께 오지만 이동이 막힐 수도
   * 있고(그 함수의 `finally` 가 그 자리다), 두 판에서 캐시 항목의 운명이 다르다.
   */
  it.each([
    ['관찰자가 떠난 뒤', true],
    ['관찰자가 남은 채', false],
  ])('%s 늦게 닿은 조회가 새 로그인의 값을 건드리지 않는다', async (_label, unmount) => {
    const stale = deferred<queries.SessionResponse | null>();
    mocked.readSession.mockReturnValue(stale.promise);
    const client = renderProbe();

    // 뒤처리의 걸음 그대로 — 값을 버리고, (이동으로) 화면이 떠나고, 캐시를 비운다.
    rememberCsrf(null);
    if (unmount) {
      cleanup();
    }
    client.clear();
    // 그 뒤의 새 로그인이 쥔 값.
    rememberCsrf('replacement-value');

    await releaseAndFollow(stale, null);

    expect(hasCsrf(), '늦게 닿은 응답이 새 로그인의 값을 지웠다').toBe(true);
  });

  /**
   * **동일성이 실제로 가르는 판**(vr r2 M-1). 위 두 갈래는 캐시를 비운 뒤 그 키에 아무것도
   * 서지 않은 채로 옛 응답을 받으므로, 술어를 「캐시에 **있는가**」로 약화해도 막힌다 — 그 둘만
   * 있으면 약화 변이가 초록이다.
   *
   * 그 사이에 **새 화면이 마운트해** 같은 키에 새 항목을 세우고 그 조회가 끝나기까지 한 다음
   * 옛 응답이 닿는 판이 동일성을 요구한다. 조회가 **두 번** 나갔다는 것을 함께 세어, 그 새 항목이
   * 실제로 섰음을 비공허로 받는다(서지 않으면 이 갈래가 위 둘과 같은 판이 된다).
   *
   * 이 갈래는 「덮지 않았다」 꼴 단언의 **양성 대조**이기도 하다: 같은 꼴에서 속행이 실제로
   * 기억에 닿는 판이고(약화하면 그 기억이 값을 지운다), 그래서 위 둘의 초록이 「속행이 아예 돌지
   * 않아서」가 아니다.
   */
  it('새 화면이 새 조회를 세운 뒤에 닿은 옛 응답도 기억하지 않는다', async () => {
    const stale = deferred<queries.SessionResponse | null>();
    const fresh = deferred<queries.SessionResponse | null>();
    mocked.readSession.mockReturnValueOnce(stale.promise).mockReturnValueOnce(fresh.promise);
    const client = renderProbe();

    rememberCsrf(null);
    cleanup();
    client.clear();
    rememberCsrf('replacement-value');

    // 새 화면 — 같은 그릇에 **새 항목**이 서고 조회가 한 번 더 나간다.
    renderProbe(client);
    await waitFor(() => expect(mocked.readSession).toHaveBeenCalledTimes(2));
    fresh.settle({ csrf: 'replacement-value', expiresAt: '2099-01-01T00:00:00Z' });
    await waitFor(() => expect(face()).toBe('ready|true'));

    // 이제야 옛 응답이 닿는다 — 그 키에 항목이 **있으므로** 「있는가」로는 걸러지지 않는다.
    await releaseAndFollow(stale, null);

    expect(hasCsrf(), '옛 응답이 새 값을 지웠다').toBe(true);
    expect(face()).toBe('ready|true');
  });
});
