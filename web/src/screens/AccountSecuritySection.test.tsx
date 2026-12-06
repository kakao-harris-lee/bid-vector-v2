// @vitest-environment jsdom
import { QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { createMemoryRouter, RouterProvider, useLocation } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApiError } from '../api/apiError';
import { rememberCsrf } from '../api/client';
import * as queries from '../api/queries';
import { queryClient } from '../queryClient';
import { SESSION_END_REASONS, sessionEndMessage } from '../session/endSession';

import { AccountSecuritySection } from './AccountSecuritySection';

vi.mock('../api/queries');

/**
 * 셸의 로그아웃과 **같은 정리**를 쓰는지 보려면 그 정리가 만지는 두 자리를 봐야 한다 —
 * 기억한 CSRF 와 질의 캐시다. 둘 다 모듈 전역이라 이 자리에서 직접 읽는다.
 */
vi.mock('../api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../api/client')>();
  return { ...actual, rememberCsrf: vi.fn() };
});

const LOGIN_PATH = '/login';

/**
 * **출하와 같은 client 를 쓴다.** `endSessionLocally` 가 비우는 것은 모듈 전역 client 이고
 * (`AppShell` 이 `QueryClientProvider` 에 주는 그 값이다), 여기서 새 instance 를 만들어 주면
 * 「비웠다」가 **다른 그릇**에서 측정돼 언제나 거짓이 된다 — 첫 판이 실제로 그렇게 실패했다.
 */
/** 로그인 자리가 사유를 읽는 꼴 — 출하 화면과 **같은 표**를 쓴다(사본 문면을 두지 않는다). */
function EndedNote() {
  const { state } = useLocation();
  const reason = (state as { readonly ended?: unknown } | null)?.ended;
  return <p data-testid="session-ended-note">{sessionEndMessage(reason) ?? '사유 없음'}</p>;
}

function renderSection() {
  const client = queryClient;
  client.setQueryData(['probe'], 'before');
  const router = createMemoryRouter(
    [
      { path: '/settings', element: <AccountSecuritySection /> },
      // **사유를 그리는 자리**(M17/17E) — 실제 로그인 화면과 같은 어휘를 쓴다. 여기서 사유를
      // 그리지 않으면 「로그인으로 보냈다」만 재고 「왜인지 말했다」는 재지 못한다.
      {
        path: LOGIN_PATH,
        element: <EndedNote />,
      },
    ],
    { initialEntries: ['/settings'] },
  );
  render(
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return { client, router };
}

function pressRevokeAll() {
  fireEvent.click(screen.getByTestId('revoke-all'));
  fireEvent.click(screen.getByTestId('revoke-all-confirm'));
}

describe('계정 보안 절 — 전체 세션 종료(M17/17E)', () => {
  beforeEach(() => {
    vi.mocked(queries.revokeAllSessions).mockResolvedValue(undefined);
    vi.mocked(queries.changePassphrase).mockResolvedValue(undefined);
    vi.mocked(queries.requestWithdrawal).mockResolvedValue(undefined);
    vi.mocked(rememberCsrf).mockClear();
  });

  afterEach(() => {
    cleanup();
    vi.resetAllMocks();
    // 전역 client 를 쓰므로 **이 자리가 치운다** — 남기면 다음 test 가 앞 test 의 행을 본다.
    queryClient.clear();
  });

  it('한 번 누름으로는 부르지 않는다 — 현재 기기까지 끊기므로 재확인이 먼저다', () => {
    renderSection();

    fireEvent.click(screen.getByTestId('revoke-all'));

    expect(queries.revokeAllSessions).not.toHaveBeenCalled();
    expect(screen.getByTestId('revoke-all-confirm')).toBeTruthy();
  });

  it('그만두기를 누르면 부르지 않고 재확인이 닫힌다', () => {
    renderSection();

    fireEvent.click(screen.getByTestId('revoke-all'));
    fireEvent.click(screen.getByTestId('revoke-all-cancel'));

    expect(queries.revokeAllSessions).not.toHaveBeenCalled();
    expect(screen.queryByTestId('revoke-all-confirm')).toBeNull();
  });

  it('재확인하면 폐기를 부르고 로그인 자리로 옮기며 기억한 값과 캐시를 버린다', async () => {
    const { client, router } = renderSection();

    pressRevokeAll();

    await waitFor(() => {
      expect(router.state.location.pathname).toBe(LOGIN_PATH);
    });
    expect(queries.revokeAllSessions).toHaveBeenCalledTimes(1);
    expect(rememberCsrf).toHaveBeenCalledWith(null);
    // **캐시는 계정의 것이다** — 끊은 뒤 앞 사람의 서버 상태가 다음 화면에 남지 않는다.
    expect(client.getQueryData(['probe'])).toBeUndefined();
  });

  /**
   * 실패를 **삼키지 않는다**. 끊기지 않았는데 끊긴 것처럼 보이면 사용자가 살아 있는 세션을 남긴
   * 채 떠난다 — 그래서 자리를 옮기지도, 기억한 값을 버리지도 않는다.
   */
  it('실패하면 자리를 옮기지 않고 기억한 값도 버리지 않으며 실패 얼굴을 낸다', async () => {
    vi.mocked(queries.revokeAllSessions).mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    const { client, router } = renderSection();

    pressRevokeAll();

    await waitFor(() => {
      expect(screen.getByTestId('write-failure')).toBeTruthy();
    });
    expect(router.state.location.pathname).toBe('/settings');
    expect(rememberCsrf).not.toHaveBeenCalled();
    expect(client.getQueryData(['probe'])).toBe('before');
  });
});

describe('계정 보안 절 — 비밀번호 변경(M17/17E)', () => {
  beforeEach(() => {
    vi.mocked(queries.changePassphrase).mockResolvedValue(undefined);
    vi.mocked(rememberCsrf).mockClear();
  });

  afterEach(() => {
    cleanup();
    vi.resetAllMocks();
    queryClient.clear();
  });

  it('두 칸이 비어 있으면 누를 수 없다 — 서버가 현재 값을 요구한다', () => {
    renderSection();

    expect(screen.getByTestId('passphrase-change-submit').hasAttribute('disabled')).toBe(true);
  });

  it('현재 값과 새 값을 함께 보내고, 끝나면 로그인 자리로 옮긴다', async () => {
    const { client, router } = renderSection();

    fireEvent.change(screen.getByTestId('passphrase-current'), { target: { value: 'current-value-xx' } });
    fireEvent.change(screen.getByTestId('passphrase-new'), { target: { value: 'replacement-value' } });
    fireEvent.click(screen.getByTestId('passphrase-change-submit'));

    await waitFor(() => {
      expect(router.state.location.pathname).toBe(LOGIN_PATH);
    });
    expect(queries.changePassphrase).toHaveBeenCalledWith('current-value-xx', 'replacement-value');
    expect(rememberCsrf).toHaveBeenCalledWith(null);
    expect(client.getQueryData(['probe'])).toBeUndefined();
  });

  /** 재확인 실패(403)는 **자리를 옮기지 않는다** — 세션은 멀쩡하고 모자란 것은 현재 값이다. */
  it('재확인 실패면 자리를 옮기지 않고 실패 얼굴을 낸다', async () => {
    vi.mocked(queries.changePassphrase).mockRejectedValue(new ApiError(403, 'REAUTHENTICATION_FAILED'));
    const { router } = renderSection();

    fireEvent.change(screen.getByTestId('passphrase-current'), { target: { value: 'wrong-value-xxxx' } });
    fireEvent.change(screen.getByTestId('passphrase-new'), { target: { value: 'replacement-value' } });
    fireEvent.click(screen.getByTestId('passphrase-change-submit'));

    await waitFor(() => {
      expect(screen.getByTestId('write-failure')).toBeTruthy();
    });
    expect(router.state.location.pathname).toBe('/settings');
    expect(rememberCsrf).not.toHaveBeenCalled();
  });
});

describe('계정 보안 절 — 탈퇴(M17/17E)', () => {
  beforeEach(() => {
    vi.mocked(queries.requestWithdrawal).mockResolvedValue(undefined);
    vi.mocked(rememberCsrf).mockClear();
  });

  afterEach(() => {
    cleanup();
    vi.resetAllMocks();
    queryClient.clear();
  });

  it('한 번 누름으로는 부르지 않는다 — 되돌릴 수 없는 조작이다', () => {
    renderSection();

    fireEvent.click(screen.getByTestId('withdrawal-start'));

    expect(queries.requestWithdrawal).not.toHaveBeenCalled();
    expect(screen.getByTestId('withdrawal-passphrase')).toBeTruthy();
  });

  it('비밀번호를 적기 전에는 확정을 누를 수 없다', () => {
    renderSection();

    fireEvent.click(screen.getByTestId('withdrawal-start'));

    expect(screen.getByTestId('withdrawal-confirm').hasAttribute('disabled')).toBe(true);
  });

  it('확정하면 탈퇴를 부르고 로그인 자리로 옮긴다', async () => {
    const { router } = renderSection();

    fireEvent.click(screen.getByTestId('withdrawal-start'));
    fireEvent.change(screen.getByTestId('withdrawal-passphrase'), { target: { value: 'current-value-xx' } });
    fireEvent.click(screen.getByTestId('withdrawal-confirm'));

    await waitFor(() => {
      expect(router.state.location.pathname).toBe(LOGIN_PATH);
    });
    expect(queries.requestWithdrawal).toHaveBeenCalledWith('current-value-xx');
  });

  it('실패하면 자리를 옮기지 않는다', async () => {
    vi.mocked(queries.requestWithdrawal).mockRejectedValue(new ApiError(403, 'REAUTHENTICATION_FAILED'));
    const { router } = renderSection();

    fireEvent.click(screen.getByTestId('withdrawal-start'));
    fireEvent.change(screen.getByTestId('withdrawal-passphrase'), { target: { value: 'wrong-value-xxxx' } });
    fireEvent.click(screen.getByTestId('withdrawal-confirm'));

    await waitFor(() => {
      expect(screen.getByTestId('write-failure')).toBeTruthy();
    });
    expect(router.state.location.pathname).toBe('/settings');
  });
});

describe('세션이 끝난 사유를 로그인 자리가 말한다 — D-17E-17 (M17/17E)', () => {
  beforeEach(() => {
    vi.mocked(queries.revokeAllSessions).mockResolvedValue(undefined);
    vi.mocked(queries.changePassphrase).mockResolvedValue(undefined);
    vi.mocked(queries.requestWithdrawal).mockResolvedValue(undefined);
  });

  afterEach(() => {
    cleanup();
    vi.resetAllMocks();
    queryClient.clear();
  });

  /**
   * **D-17E-17 의 대가를 화면이 갚는 자리.** 비밀번호를 바꾸면 세션이 전부 끊기고 재발급이 없다 —
   * 말하지 않으면 그 자리가 결함처럼 보인다.
   */
  it('비밀번호를 바꾸면 새 비밀번호로 다시 로그인하라고 말한다', async () => {
    renderSection();

    fireEvent.change(screen.getByTestId('passphrase-current'), { target: { value: 'current-value-xx' } });
    fireEvent.change(screen.getByTestId('passphrase-new'), { target: { value: 'replacement-value' } });
    fireEvent.click(screen.getByTestId('passphrase-change-submit'));

    await waitFor(() => {
      expect(screen.getByTestId('session-ended-note').textContent).toBe(
        SESSION_END_REASONS['passphrase-changed'],
      );
    });
  });

  it('탈퇴하면 파기 창과 재가입 조건을 말한다', async () => {
    renderSection();

    fireEvent.click(screen.getByTestId('withdrawal-start'));
    fireEvent.change(screen.getByTestId('withdrawal-passphrase'), { target: { value: 'current-value-xx' } });
    fireEvent.click(screen.getByTestId('withdrawal-confirm'));

    await waitFor(() => {
      expect(screen.getByTestId('session-ended-note').textContent).toBe(SESSION_END_REASONS.withdrawn);
    });
  });

  it('전체 세션 종료도 사유를 말한다', async () => {
    renderSection();

    fireEvent.click(screen.getByTestId('revoke-all'));
    fireEvent.click(screen.getByTestId('revoke-all-confirm'));

    await waitFor(() => {
      expect(screen.getByTestId('session-ended-note').textContent).toBe(SESSION_END_REASONS['revoked-all']);
    });
  });

  /**
   * **모르는 키에 폴백이 없다** — `표[k] ?? k` 였다면 표에서 빠진 키가 화면이 틀릴 때만 맞는
   * 단언이 된다(13D 가 그 꼴로 한 번 틀렸다).
   */
  it('모르는 사유는 아무것도 말하지 않는다', () => {
    expect(sessionEndMessage('made-up-reason')).toBeNull();
    expect(sessionEndMessage(undefined)).toBeNull();
    expect(sessionEndMessage(42)).toBeNull();
  });
});
