// @vitest-environment jsdom
import { QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { createMemoryRouter, RouterProvider, useLocation } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApiError } from '../api/apiError';
import { rememberCsrf } from '../api/client';
import { controlClass } from '../components/Button';
import * as queries from '../api/queries';
import { queryClient } from '../queryClient';
import { SESSION_END_REASONS, sessionEndMessage } from '../session/endSession';
import type { SessionCsrfState } from '../session/useSessionCsrf';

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

function renderSection(csrf: SessionCsrfState = 'ready') {
  const client = queryClient;
  client.setQueryData(['probe'], 'before');
  const router = createMemoryRouter(
    [
      { path: '/settings', element: <AccountSecuritySection csrf={csrf} /> },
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

  /**
   * **그만두기가 재시도를 지운다**(cr r2 LOW — 탈퇴 블록에서 고친 꼴이 여기만 남아 있었다).
   * 앞 판은 `asking` 만 내려, 실패 얼굴이 카드에 남고 그 버튼이 확인 단계를 거치지 않은 채
   * 전체 세션 종료를 실행했다. 호출 수가 **첫 실패 하나뿐**임을 센다.
   */
  it('실패 뒤 그만두면 재시도 버튼이 남지 않는다', async () => {
    vi.mocked(queries.revokeAllSessions).mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderSection();

    pressRevokeAll();
    await waitFor(() => {
      expect(screen.getByTestId('write-failure')).toBeTruthy();
    });

    fireEvent.click(screen.getByTestId('revoke-all-cancel'));

    expect(screen.queryByTestId('write-failure')).toBeNull();
    expect(screen.queryByTestId('revoke-all-confirm')).toBeNull();
    expect(queries.revokeAllSessions).toHaveBeenCalledTimes(1);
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
    fireEvent.change(screen.getByTestId('passphrase-again'), { target: { value: 'replacement-value' } });
    fireEvent.click(screen.getByTestId('passphrase-change-submit'));

    await waitFor(() => {
      expect(router.state.location.pathname).toBe(LOGIN_PATH);
    });
    expect(queries.changePassphrase).toHaveBeenCalledWith('current-value-xx', 'replacement-value');
    expect(rememberCsrf).toHaveBeenCalledWith(null);
    expect(client.getQueryData(['probe'])).toBeUndefined();
  });

  /**
   * **확인 값이 다르면 보내지 않는다**(cr r1 MEDIUM). 성공하면 모든 세션이 끊기는데 이 slice 는
   * 비밀번호 찾기를 짓지 않았으므로(D-17E-7), 오타 하나가 곧 로그인 수단 상실이다.
   *
   * 음성 대조다 — 호출 **0 회**를 센다(「버튼이 disabled 다」만 보면 값이 바뀌는 다른 길에서 샌다).
   */
  it('새 비밀번호 확인이 다르면 보내지 않는다', () => {
    renderSection();

    fireEvent.change(screen.getByTestId('passphrase-current'), { target: { value: 'current-value-xx' } });
    fireEvent.change(screen.getByTestId('passphrase-new'), { target: { value: 'replacement-value' } });
    fireEvent.change(screen.getByTestId('passphrase-again'), { target: { value: 'replacement-valuX' } });
    fireEvent.click(screen.getByTestId('passphrase-change-submit'));

    expect(queries.changePassphrase).not.toHaveBeenCalled();
    expect(screen.getByTestId('passphrase-mismatch')).toBeTruthy();
  });

  /** 재확인 실패(403)는 **자리를 옮기지 않는다** — 세션은 멀쩡하고 모자란 것은 현재 값이다. */
  it('재확인 실패면 자리를 옮기지 않고 실패 얼굴을 낸다', async () => {
    vi.mocked(queries.changePassphrase).mockRejectedValue(new ApiError(403, 'REAUTHENTICATION_FAILED'));
    const { router } = renderSection();

    fireEvent.change(screen.getByTestId('passphrase-current'), { target: { value: 'wrong-value-xxxx' } });
    fireEvent.change(screen.getByTestId('passphrase-new'), { target: { value: 'replacement-value' } });
    fireEvent.change(screen.getByTestId('passphrase-again'), { target: { value: 'replacement-value' } });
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

  /**
   * **여정이 재는 버튼과 단위 test 가 묶은 칸이 같은 칸이다**(M18/18R-3 · 계약 D-18 · cr r1 M-2).
   *
   * 계약 D-14 는 「건너뜀의 확인 실행은 **같은 어조 표의 같은 칸**을 입으므로 그려진 실측을 탈퇴의
   * 확인 버튼이 갈음한다」로 두 버튼을 묶었다. 그 등식은 **건너뜀 쪽에만** 있었다 — 여정은 이
   * 버튼의 **계산된 색**만 재고, 그 색이 어조 표의 그 칸에서 왔다는 사실은 어느 단언도 들지
   * 않았다. 이 버튼의 어조를 다른 값으로 바꾸면 여정의 두 단언(하한 통과 · 강조와 면이 다르다)이
   * 그대로 초록일 수 있고, 그 순간 건너뜀 버튼이 입는 칸의 **그려진** 값이 어디서도 재어지지 않는다.
   *
   * 그래서 이 한 줄이 다리의 **나머지 한쪽**을 짚는다. 클래스 글자를 손으로 적지 않는다 — 표에서
   * 받는다(그래야 표를 고치는 편집이 이 줄을 데리고 간다).
   */
  it('탈퇴의 확인 실행이 어조 표의 위험 칸을 입는다', () => {
    renderSection();

    fireEvent.click(screen.getByTestId('withdrawal-start'));

    expect(screen.getByTestId('withdrawal-confirm').className).toBe(controlClass('danger', 'md'));
    // 두 어조가 **다른 클래스**다 — 접히면 위 단언이 강조 버튼에서도 참이 된다.
    expect(controlClass('danger', 'md')).not.toBe(controlClass('emphasis', 'md'));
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

  /**
   * **그만두기는 확인 단계를 통째로 버린다**(cr r1 MEDIUM · Codex r1 medium).
   *
   * 앞 판은 `asking` 만 내렸다. 실패 얼굴이 확인 영역 **밖**에 그려져 있었으므로 취소한 뒤에도
   * 「다시 시도」가 남았고, 입력한 비밀번호도 그대로였다 — 일시 장애가 풀린 뒤 그 버튼 하나면
   * 사용자가 **취소한 탈퇴**가 확인 화면을 다시 거치지 않고 실행된다.
   *
   * 실패 → 취소 → (재시도 없음) 순서로 재고, 그 run 의 호출 수가 **첫 실패 하나뿐**임을 센다.
   */
  it('실패 뒤 그만두면 재시도도 비밀번호도 남지 않는다', async () => {
    vi.mocked(queries.requestWithdrawal).mockRejectedValue(new ApiError(503, 'UNAVAILABLE'));
    renderSection();

    fireEvent.click(screen.getByTestId('withdrawal-start'));
    fireEvent.change(screen.getByTestId('withdrawal-passphrase'), { target: { value: 'current-value-xx' } });
    fireEvent.click(screen.getByTestId('withdrawal-confirm'));
    await waitFor(() => {
      expect(screen.getByTestId('write-failure')).toBeTruthy();
    });

    fireEvent.click(screen.getByTestId('withdrawal-cancel'));

    expect(screen.queryByTestId('write-failure')).toBeNull();
    expect(screen.queryByTestId('withdrawal-passphrase')).toBeNull();
    // 다시 확인 단계로 들어가도 **빈 칸**이다 — 앞의 값이 남지 않는다.
    fireEvent.click(screen.getByTestId('withdrawal-start'));
    expect((screen.getByTestId('withdrawal-passphrase') as HTMLInputElement).value).toBe('');
    expect(screen.getByTestId('withdrawal-confirm').hasAttribute('disabled')).toBe(true);
    expect(queries.requestWithdrawal).toHaveBeenCalledTimes(1);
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
    fireEvent.change(screen.getByTestId('passphrase-again'), { target: { value: 'replacement-value' } });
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

  /**
   * **프로토타입 키도 모르는 사유다**(vr r1 F-7). `in` 은 프로토타입 사슬을 보므로 이 넷이 참이
   * 되고, 표 조회가 **문자열이 아닌 값**(함수·객체)을 돌려준다 — 「모르는 키에 폴백 없음」의
   * 구멍이다. 자기 키 판정(`Object.hasOwn`)이 그것을 닫는다.
   */
  it('프로토타입 키도 아무것도 말하지 않는다', () => {
    for (const key of ['toString', 'constructor', 'hasOwnProperty', '__proto__']) {
      expect(sessionEndMessage(key)).toBeNull();
    }
  });

  /**
   * **문면이 정책과 같은 말을 한다**(Codex r1 medium · vr r1 F-6). 대상 조건이
   * `closed_at <= now − 1일` 이고 타이머가 하루 한 번이라 실제 삭제는 **[1일, 2일)** 에 떨어진다 —
   * 「하루 안에」는 보장할 수 없는 상한이고, 개인정보 약속 문면이 거동보다 짧으면 안 된다.
   */
  it('탈퇴 문면이 보장할 수 없는 상한을 약속하지 않는다', () => {
    expect(SESSION_END_REASONS.withdrawn).toContain('24시간');
    expect(SESSION_END_REASONS.withdrawn).not.toContain('하루 안에');
  });
});

/**
 * **CSRF 값을 쥐기 전에는 이 절의 조작이 눌리지 않는다**(M17/17e-csrf-ready D-3).
 *
 * 잠그는 자리가 **하나**라는 것이 계약이므로, 단언도 버튼 세 개를 이름으로 세지 않고 **이 절
 * 안의 조작 전수**를 센다 — 그래야 조작이 하나 더해져도 같은 단언이 그것을 덮는다.
 *
 * 술어는 `:disabled` 다. 요소 자신의 속성이 아니라 **실제로 잠겼는가**(조상 `fieldset` 포함)를
 * 묻는 것이 HTML 의 뜻이고, 실제 브라우저가 클릭을 막는 축도 그것이다. jsdom 에서 조작을 눌러
 * 재지 않는 이유는 그 축이 **거기서는 측정되지 않기** 때문이다(실측: 꺼진 `fieldset` 안의 버튼에
 * `fireEvent.click` 을 하면 React 핸들러가 그대로 돈다 — 실제 브라우저에서는 돌지 않는다).
 * 여정은 **실제 브라우저에서 그 꺼짐 상태**를 잰다(`toBeDisabled`/`toBeEnabled` 와 Playwright 의
 * 조작 가능성 대기) — 「눌러도 핸들러가 돌지 않는다」를 직접 재는 자리는 어느 레인에도 없고,
 * 그 축은 HTML 규정이 받친다.
 *
 * **모집단에서 `<a>` 는 일부러 뺀다**(cr r1 LOW). `fieldset` 은 네이티브 폼 컨트롤만 덮으므로
 * 링크는 잠기지 않는데, 이 절에서 링크가 설 자리는 실패 얼굴의 로그인 길 하나이고 그것은 **잠긴
 * 동안에도 열려 있어야 하는 탈출구**다(쓰기가 아니라 이동이다). `[role="button"]` 은 반대로
 * **든다** — 그 꼴이 들어오는 날 잠기지도 않고 단언에도 안 걸리는 사각이 남지 않게.
 */
const CONTROL_SELECTOR = 'button, input, select, textarea, [role="button"]';

describe('계정 보안 절 — 값을 쥐기 전에는 잠겨 있다 (M17/17e-csrf-ready)', () => {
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

  function controls(): Element[] {
    return [...screen.getByTestId('settings-account-security').querySelectorAll(CONTROL_SELECTOR)];
  }

  const unlocked = (): string[] =>
    controls()
      .filter((one) => !one.matches(':disabled'))
      /*
        표지는 **요소의 이름과 글자**다(M18/18R-3 · 계약 D-28). 앞 판은 `data-testid` 가 없는
        컨트롤을 HTML 로 직렬화해 보였는데, 그 이름이 `src` 에 서는 것 자체를 금지하는 게이트가
        섰다 — 꽂는 자리가 아니라도 예외로 등재하지 않고 표지를 바꾼다(예외 0 이 그 게이트의 꼴).
        실패 문면이 가리키는 힘은 그대로다: 어느 컨트롤인지 태그와 글자로 읽힌다.
      */
      .map((one) => one.getAttribute('data-testid') ?? `${one.tagName.toLowerCase()}:${(one.textContent ?? '').trim().slice(0, 24)}`);

  it.each([
    ['pending' as const, 'account-security-waiting'],
    ['unavailable' as const, 'account-security-unavailable'],
  ])('%s 이면 절의 조작이 하나도 열려 있지 않고 사유가 선다', (csrf, faceTestId) => {
    renderSection(csrf);

    // 모집단이 비면 「전부 잠겼다」가 공허하게 참이다.
    expect(controls().length).toBeGreaterThan(0);
    expect(unlocked()).toStrictEqual([]);
    expect(screen.getByTestId(faceTestId)).toBeTruthy();
  });

  /**
   * **음성 대조** — 값을 쥔 뒤에는 열린다. 이것이 없으면 위 단언은 「절을 영영 잠가도 초록」이다.
   * 비밀번호 바꾸기 버튼은 빈 칸 때문에 그대로 잠겨 있다(그 축은 이 slice 가 바꾸지 않았다).
   */
  it('ready 면 세 조작의 입구가 열리고 사유가 서지 않는다', () => {
    renderSection('ready');

    expect(unlocked().sort()).toStrictEqual(
      ['passphrase-again', 'passphrase-current', 'passphrase-new', 'revoke-all', 'withdrawal-start'].sort(),
    );
    expect(screen.queryByTestId('account-security-waiting')).toBeNull();
    expect(screen.queryByTestId('account-security-unavailable')).toBeNull();
  });

  /**
   * **확인 단계로 들어간 뒤에 잠겨도 같은 자리가 덮는다.** 버튼마다 조건을 달던 꼴이면 확인
   * 단계에서 새로 그려지는 조작(확정·그만두기·비밀번호 칸)이 그 조건을 잊는다.
   */
  it('확인 단계의 조작도 같은 자리가 덮는다', () => {
    renderSection('pending');

    // jsdom 은 꺼진 `fieldset` 안의 클릭을 막지 않으므로(위 주석의 실측) 이 두 번 누름이 확인
    // 단계의 조작들을 **실제로 그려 준다** — 모집단을 넓히는 데 그 성질을 쓴다.
    fireEvent.click(screen.getByTestId('withdrawal-start'));
    fireEvent.click(screen.getByTestId('revoke-all'));
    expect(screen.getByTestId('withdrawal-confirm')).toBeTruthy();
    expect(screen.getByTestId('revoke-all-confirm')).toBeTruthy();

    expect(unlocked()).toStrictEqual([]);
  });
});
