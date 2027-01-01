// @vitest-environment jsdom
import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import { act } from 'react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { apiClient, hasCsrf, rememberCsrf } from './api/client';
import { NOTIFICATIONS_QUERY_KEY } from './api/queryKeys';
import { absenceTextOf } from './display/absence';
import { tabOf } from './display/bidBoxDisplay';
import { appRoutes } from './AppRoot';
import { SIGN_OUT_CONFIRM_EXPLAIN } from './AppShell';
import { queryClient } from './queryClient';
import { screenSlots } from './routes';

/**
 * 셸의 짝 test(M13/13B). 폭에 따라 **어느 탐색이 보이는가**는 jsdom 이 미디어 질의를 풀지
 * 않으므로 여기서 설 수 없다 — 그 축은 터치 타깃 게이트(좁은 폭 전수)와 여정이 잰다. 이 파일이
 * 잠그는 것은 **구조**다: 두 탐색이 같은 자리 집합을 그리는가 · 배지가 헤더 값에서 오는가 ·
 * 로그아웃이 성공할 때만 떠나는가 · 포커스와 문서 제목이 무엇을 보고 움직이는가.
 */
(globalThis as unknown as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

interface Sent {
  readonly method: string;
  readonly url: string;
}

const NO_CONTENT = 204;

let sent: Sent[] = [];
let eject: (() => void) | undefined;

/** 안읽음 전수를 **헤더로** 낸다 — 배지가 읽는 값이 거기 있다(본문 행이 아니다). */
function stub({
  unread = 0,
  signOutStatus = 204,
  unreadAfterRefetch,
  realCases = 0,
  tradeName = null,
  bidCasesBody,
}: {
  unread?: number;
  signOutStatus?: number;
  /** 두 번째 읽기부터 돌려줄 값 — 「다시 돌았다」를 **보이는 값**으로 재려는 자리다. */
  unreadAfterRefetch?: number;
  /** 사이드바 입찰함 배지가 세는 것 — 응답 **배열의 길이**다(M14/14A). */
  realCases?: number;
  /** 사이드바 발치의 사업자명. `null` 은 계약의 「미설정」이다. */
  tradeName?: string | null;
  /** 목록 자리의 답을 통째로 갈아 끼운다 — 꼴이 계약과 다른 경우를 세우는 자리다. */
  bidCasesBody?: unknown;
} = {}): void {
  let notificationReads = 0;
  // 서버를 **상태 있게** 흉내 낸다. 로그아웃이 성공하면 그 뒤의 세션 조회는 404 다(계약) —
  // 늘 200 으로 답하면 화면의 CSRF 재획득이 되살아나 「로그아웃 뒤 값이 비었다」가 거짓이 된다
  // (실측: 그 stub 에서 이 단언이 뒤집혔다).
  let signedOut = false;
  const middleware = {
    onRequest({ request }: { request: Request }): Response {
      sent.push({ method: request.method, url: request.url });
      const path = new URL(request.url).pathname;
      if (path === '/api/session' && request.method === 'DELETE') {
        signedOut = signOutStatus === NO_CONTENT;
        return new Response(null, { status: signOutStatus });
      }
      if (path === '/api/session') {
        return signedOut
          ? new Response(JSON.stringify({ code: 'NOT_FOUND' }), {
              status: 404,
              headers: { 'content-type': 'application/json' },
            })
          : new Response(JSON.stringify({ csrf: 'csrf-for-test' }), {
              status: 200,
              headers: { 'content-type': 'application/json' },
            });
      }
      if (path === '/api/notifications') {
        notificationReads += 1;
        const count = notificationReads > 1 && unreadAfterRefetch !== undefined ? unreadAfterRefetch : unread;
        return new Response(JSON.stringify([]), {
          status: 200,
          headers: {
            'content-type': 'application/json',
            'X-Total-Count': '0',
            'X-Unread-Count': String(count),
          },
        });
      }
      // 입찰함 배지(M14/14A) — 건의 **배열**이다. 화면 D 와 같은 질의라 꼴이 같아야 한다.
      if (path === '/api/bid-cases') {
        // **표본이 종단과 비종단을 함께 든다**(cr M-2). 한쪽만 담으면 「종단을 뺀다」가 공허하고,
        // 모두 같은 꼴이면 「거르지 않는다」가 공허하다 — 두 축이 같은 표본을 쓴다.
        return new Response(JSON.stringify(bidCasesBody ?? bidCaseSample(realCases)), {
          status: 200,
          headers: { 'content-type': 'application/json' },
        });
      }
      // 사이드바 발치의 사업자명 — 프로필 한 벌이다(빈 배열이 아니다).
      if (path === '/api/profile') {
        return new Response(JSON.stringify({ tradeName }), {
          status: 200,
          headers: { 'content-type': 'application/json' },
        });
      }
      // 체크리스트는 **목록 셋을 든 객체**다 — 빈 배열로 답하면 그것을 읽는 배너가 터진다
      // (실측: `pending.length` 가 `undefined`). 모양이 다른 응답을 같은 꼴로 답하지 않는다.
      if (path === '/api/onboarding-checklist') {
        return new Response(JSON.stringify({ completed: [], pending: [], awaiting: [] }), {
          status: 200,
          headers: { 'content-type': 'application/json' },
        });
      }
      // 그 밖의 화면 질의는 **빈 목록**으로 답한다 — 이 파일이 재는 것은 셸이고, 화면이 빈
      // 얼굴을 그리든 오류를 그리든 셸의 구조는 같아야 한다.
      return new Response(JSON.stringify([]), {
        status: 200,
        headers: { 'content-type': 'application/json', 'X-Total-Count': '0', 'X-Result-State': 'MATCHED' },
      });
    },
  };
  apiClient.use(middleware);
  eject = () => apiClient.eject(middleware);
}

async function renderAt(path: string) {
  const router = createMemoryRouter(appRoutes, { initialEntries: [path] });
  await act(async () => {
    render(<RouterProvider router={router} />);
  });
  return router;
}

beforeEach(() => {
  sent = [];
  queryClient.clear();
  rememberCsrf('csrf-for-test');
});

afterEach(() => {
  eject?.();
  eject = undefined;
  cleanup();
});

const navPaths = (): string[] =>
  screen
    .getAllByRole('link')
    .map((one) => one.getAttribute('href') ?? '')
    .filter((one) => one !== '#main');

describe('탐색의 두 모양 (M13/13B · M14/14A 사이드바)', () => {
  it('사이드바와 하단 탭을 함께 그린다 — 가리는 것은 CSS 다', async () => {
    stub();
    await renderAt('/');

    // 자리 표의 `primary` 는 **두 곳 모두**에 선다(사이드바 · 하단 탭).
    const primaries = screenSlots.filter((one) => one.nav === 'primary');
    for (const slot of primaries) {
      expect(navPaths().filter((one) => one === slot.path).length, `${slot.id} 가 두 탐색에 없다`).toBe(2);
    }
  });

  it('하단 탭은 주 화면 넷과 「더 보기」 다섯 칸이다', async () => {
    stub();
    await renderAt('/');

    const tabs = screen.getByTestId('nav-more-toggle').closest('ul');

    expect(tabs?.children.length).toBe(screenSlots.filter((one) => one.nav === 'primary').length + 1);
  });

  it('「더 보기」 안의 자리는 접혀 있을 때 DOM 에 없다', async () => {
    stub();
    await renderAt('/');

    // 패널은 **늘 그려지고** 접힘은 `hidden` 이다(cr L-2) — 그래야 `aria-controls` 의 IDREF 가
    // 접힌 동안에도 선다. 숨는 동안 접근성 트리·포커스 순서에서는 함께 빠진다.
    expect(screen.getByTestId('nav-more').hidden).toBe(true);
  });

  it('경로 인자가 있는 자리는 탐색에 두지 않는다', async () => {
    stub();
    await renderAt('/');

    expect(navPaths().some((one) => one.includes(':'))).toBe(false);
  });
});

describe('「더 보기」 disclosure', () => {
  it('펼치면 그 안의 자리가 서고 aria-expanded 가 따라간다', async () => {
    stub();
    await renderAt('/');
    const toggle = screen.getByTestId('nav-more-toggle');

    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    await act(async () => {
      toggle.click();
    });

    expect(toggle.getAttribute('aria-expanded')).toBe('true');
    expect(screen.getByTestId('nav-more').hidden).toBe(false);
  });

  it('Escape 로 닫고 포커스가 연 버튼으로 돌아온다', async () => {
    stub();
    await renderAt('/');
    const toggle = screen.getByTestId('nav-more-toggle');
    await act(async () => {
      toggle.click();
    });

    await act(async () => {
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    });

    expect(screen.getByTestId('nav-more').hidden).toBe(true);
    expect(document.activeElement).toBe(toggle);
  });

  /**
   * **탭 순서가 설계와 같다**(cr M-2). 토글 다음 포커스 가능 요소가 드러난 패널의 첫 링크여야
   * 한다 — 앞 판은 패널이 DOM 에서 토글보다 **앞**이라, 편 사람이 Tab 을 누르면 탐색 밖으로
   * 나갔다. `aria-expanded`·존재·Escape 복귀만 재던 세 test 는 이 축에 공허했다.
   */
  it('펼치면 토글 다음 포커스 자리가 패널의 첫 링크다', async () => {
    stub();
    await renderAt('/');
    const toggle = screen.getByTestId('nav-more-toggle');
    await act(async () => {
      toggle.click();
    });

    const focusable = [...document.querySelectorAll<HTMLElement>('a[href], button:not([disabled])')].filter(
      (one) => one.closest('[hidden]') === null,
    );
    const next = focusable[focusable.indexOf(toggle) + 1];

    expect(next, '토글 뒤에 포커스 받을 자리가 없다').toBeDefined();
    expect(screen.getByTestId('nav-more').contains(next ?? null)).toBe(true);
    expect(next?.tagName).toBe('A');
  });

  /**
   * **떠났다가 돌아와도 닫힌 채다**(cr M-1). 앞 판은 펼침을 「열린 자리와의 동일성」으로 접어
   * 읽어서, 「닫혔다」가 상태에 남지 않았다 — 그 자리로 돌아오면 저절로 다시 펼쳐졌다.
   */
  it('펼친 자리를 떠났다가 돌아와도 접혀 있다', async () => {
    stub();
    const router = await renderAt('/');
    const toggle = screen.getByTestId('nav-more-toggle');
    await act(async () => {
      toggle.click();
    });
    expect(toggle.getAttribute('aria-expanded')).toBe('true');

    await act(async () => {
      await router.navigate('/inbox');
    });
    await act(async () => {
      await router.navigate('/');
    });

    expect(screen.getByTestId('nav-more-toggle').getAttribute('aria-expanded')).toBe('false');
    expect(screen.getByTestId('nav-more').hidden).toBe(true);
  });

  /** 그 안의 자리가 현재일 때 **버튼도 현재**다 — 그러지 않으면 어느 탭도 켜지지 않는다. */
  it('품은 자리에 서 있으면 버튼이 현재로 표시된다', async () => {
    stub();
    await renderAt('/settings');

    expect(screen.getByTestId('nav-more-toggle').getAttribute('aria-current')).toBe('true');
  });

  it('품지 않은 자리에서는 현재 표시가 없다', async () => {
    stub();
    await renderAt('/');

    expect(screen.getByTestId('nav-more-toggle').hasAttribute('aria-current')).toBe(false);
  });
});

describe('탐색의 안 읽음 배지', () => {
  it('배지 수가 헤더의 안읽음 전수다', async () => {
    stub({ unread: 7 });
    await renderAt('/');

    await waitFor(() => expect(screen.getByTestId('nav-unread').textContent).toBe('7'));
    expect(screen.getByTestId('nav-tab-unread').textContent).toBe('7');
  });

  it('0 이면 배지를 그리지 않는다 — 0 은 「다 읽었다」이지 표시할 값이 아니다', async () => {
    stub({ unread: 0 });
    await renderAt('/');

    await waitFor(() => expect(sent.some((one) => one.url.includes('/api/notifications'))).toBe(true));
    expect(screen.queryByTestId('nav-unread')).toBeNull();
    expect(screen.queryByTestId('nav-tab-unread')).toBeNull();
  });

  /**
   * **하단 탭에서 배지는 라벨과 한 줄 묶음에 들어가지 않는다**(M14/14F · v L-1 · cr D9).
   * 390px / 다섯 칸이면 칸당 ≈78px 인데 앞 판은 라벨과 배지를 한 줄 묶음에 넣어 「내 입찰 / 함」
   * 으로 꺾였다. 배지가 그려지지 않는 화면에서는 꺾이지 않는 것이 그 **음성 대조**였다.
   *
   * 배지가 어디에 서는지는 2027-01-01(M18/18R-5)에 **아이콘의 오른쪽 위**로 옮겼다 — 흐름에서
   * 빼서 링크 상자를 기준으로 앉히므로 그 직계 자식이라는 성질이 더 필요해졌다(안쪽 묶음에
   * 들어가면 기준 상자와 이름의 차례가 함께 바뀐다).
   *
   * jsdom 은 상자를 풀지 않으므로 이 층이 잠그는 것은 **구조**다: 배지가 탭 링크의 직계 자식이고
   * 라벨과 한 줄 묶음에 갇혀 있지 않다. 자리 자체는 `e2e/tab-badge.spec.ts` 가 상자로 잰다.
   */
  it('하단 탭의 배지가 라벨과 한 줄 묶음에 갇히지 않는다', async () => {
    stub({ realCases: 6 });
    await renderAt('/');

    const badge = await screen.findByTestId('nav-tab-bid-box');
    const link = badge.closest('a');
    expect(link, '배지가 탭 링크 안이 아니다').not.toBeNull();
    // 배지의 부모가 **링크 자신**이다 — 라벨을 함께 품은 안쪽 묶음이면 그 묶음이 부모가 된다.
    expect(badge.parentElement, '배지가 안쪽 한 줄 묶음에 갇혔다').toBe(link);
    // 비공허 — 그 링크가 라벨 글자도 들고 있다(배지만 있는 자리를 재고 있지 않다).
    expect((link!.textContent ?? '').replace(badge.textContent ?? '', '').trim().length).toBeGreaterThan(0);
  });

  /** 배지는 **한 행만** 받아 온다 — 화면이 그 본문을 쓰지 않으므로 목록을 통째로 끌 이유가 없다. */
  it('배지 질의는 한 행만 요청한다', async () => {
    stub({ unread: 1 });
    await renderAt('/');

    await waitFor(() => {
      const call = sent.find((one) => one.url.includes('/api/notifications'));
      expect(call).toBeDefined();
      expect(new URL(call!.url).searchParams.get('size')).toBe('1');
    });
  });

  /**
   * **접두의 뜻을 동작으로 잰다**(cr H-2 ③). 키의 모양은 `api/queryKeys.test.ts` 가 보고, 여기서는
   * 알림함 키를 무효화했을 때 배지가 **실제로 다시 돌아 값이 바뀌는지**를 본다 — 13E 의 읽음
   * 쓰기가 거는 것이 바로 그 무효화다.
   */
  it('알림함 키를 무효화하면 배지가 다시 돌아 값이 바뀐다', async () => {
    stub({ unread: 7, unreadAfterRefetch: 2 });
    await renderAt('/');
    await waitFor(() => expect(screen.getByTestId('nav-unread').textContent).toBe('7'));

    await act(async () => {
      await queryClient.invalidateQueries({ queryKey: NOTIFICATIONS_QUERY_KEY });
    });

    await waitFor(() => expect(screen.getByTestId('nav-unread').textContent).toBe('2'));
  });

  it('로그인 자리에서는 배지 질의를 걸지 않는다', async () => {
    stub({ unread: 5 });
    await renderAt('/login');

    expect(sent.some((one) => one.url.includes('/api/notifications'))).toBe(false);
    expect(screen.queryByTestId('nav-more-toggle')).toBeNull();
  });
});

/**
 * **머리글은 문서에 하나다**(v L-1). 오늘의 코드는 그렇지만 그 사실을 **아무도 잠그지
 * 않았다** — 폭마다 다른 `h1` 을 그리는 꼴(`md:hidden` 로 하나를 가리는)이 jsdom 과 스모크
 * 둘 다에서 초록이었다(스모크의 머리글 단언은 넓은 폭에서만 돈다).
 *
 * **숨은 것도 센다**: jsdom 은 CSS 를 풀지 않으므로 여기서 세는 수가 곧 **DOM 의 수**이고,
 * 그것이 이 축에서 재고 싶은 것이다(폭에 따라 다른 머리글을 그리지 않는다).
 */
describe('머리글의 단일성 (v L-1)', () => {
  it('어느 자리에서도 h1 이 하나다', async () => {
    for (const path of ['/', '/start', '/bids', '/results', '/inbox', '/settings', '/login', '/no-such-place']) {
      cleanup();
      queryClient.clear();
      stub();
      await renderAt(path);

      expect(document.querySelectorAll('h1'), path).toHaveLength(1);
      eject?.();
      eject = undefined;
    }
  });
});

describe('사이드바 (M14/14A)', () => {
  /**
   * 와이어프레임의 사이드바는 항목이 다섯이고 「시작하기」가 없다 — 그것이 **시작하기가 끝난
   * 뒤**의 모습이기 때문이다. 이 앱은 체크리스트가 남은 계정에게 그 자리가 첫 걸음이라 **여섯**을
   * 그린다(계약의 이탈 하나). 수를 박지 않고 **자리 표에서 유도한다**.
   */
  /**
   * **기대 차례를 글자로 열거한다**(M18/18R-2 · 계약 D-6 · 사후 리뷰 M-17).
   *
   * 리디자인이 셸에 자기 차례를 들게 하고(`[...PRIMARY_SLOTS, ...MORE_SLOTS]`) **test 를 그 차례의
   * 사본으로** 고쳤다. 그러면 단언이 구현과 **같은 식**이라 차례가 틀려도 영원히 초록이다 — 둘이
   * 함께 틀린다. 앞 판은 독립된 축(자리 표의 배열 순서)을 들고 있었고, 그 축이 사라진 자리에
   * **글자 열거**를 둔다(`routes.test.ts#EXPECTED_PATHS` 가 이미 그 꼴이다).
   *
   * 차례를 고치는 변경은 이 열거를 함께 고치게 되고, 그것이 요점이다.
   */
  const EXPECTED_SIDEBAR = [
    { path: '/', label: '오늘' },
    { path: '/bids', label: '입찰함' },
    { path: '/results', label: '결과' },
    { path: '/inbox', label: '알림' },
    { path: '/start', label: '시작하기' },
    { path: '/settings', label: '설정' },
  ] as const;

  it('전역 탐색의 자리와 차례가 열거한 그대로다', async () => {
    stub();
    await renderAt('/');

    const sidebar = screen.getAllByRole('navigation', { name: '화면' })[0];

    expect(within(sidebar!).getAllByRole('link').map((one) => one.getAttribute('href'))).toStrictEqual(
      EXPECTED_SIDEBAR.map((one) => one.path),
    );
  });

  it('라벨도 열거한 그대로다 — 글자가 바뀌면 이 줄을 고치게 된다', async () => {
    stub();
    await renderAt('/');

    const sidebar = screen.getAllByRole('navigation', { name: '화면' })[0];
    const labels = within(sidebar!)
      .getAllByRole('link')
      .map((one) => (one.textContent ?? '').replace(/[0-9]+$/u, ''));

    expect(labels).toStrictEqual(EXPECTED_SIDEBAR.map((one) => one.label));
  });

  /**
   * **열거가 자리 표의 부분집합인가** — 열거는 독립 축이지만, 자리 표에 **없는** 경로를 적으면 그
   * 축이 앱과 무관한 글자가 된다. 그 한쪽만 묶는다(차례는 열거가 든다).
   */
  it('열거한 경로가 전부 자리 표에 있다', () => {
    const inTable = new Set(screenSlots.filter((one) => one.nav !== 'none').map((one) => one.path));

    expect(EXPECTED_SIDEBAR.map((one) => one.path).filter((one) => !inTable.has(one))).toStrictEqual([]);
    expect(inTable.size).toBe(EXPECTED_SIDEBAR.length);
  });
});

/**
 * 배지 표본 — **종단과 비종단을 번갈아** 담는다. 기대값은 수를 박지 않고 **표시 계약의 표**에서
 * 유도한다(`tabOf`), 그래서 계약에 상태가 늘어도 단언이 따라간다.
 */
const SAMPLE_STATES = ['WATCHING', 'WON', 'BID_RECORDED', 'LOST', 'AWAITING_OPENING', 'SKIPPED'] as const;

/** 표본이 비면 모든 단언이 공허해진다 — 인덱스가 빗나가면 **던진다**. */
const stateAt = (index: number): (typeof SAMPLE_STATES)[number] => {
  const found = SAMPLE_STATES[index % SAMPLE_STATES.length];
  if (found === undefined) {
    throw new Error('배지 표본이 비었다');
  }
  return found;
};

const bidCaseSample = (count: number) =>
  Array.from({ length: count }, (_unused, index) => ({ caseId: `case-${index}`, state: stateAt(index) }));

const openCountOf = (count: number): number =>
  bidCaseSample(count).filter((one) => tabOf(one.state) !== 'closed').length;

describe('입찰함 배지 (M14/14A)', () => {
  /**
   * **종단 건을 뺀 수다**(cr M-2). 와이어프레임의 「내 입찰함 9」는 「전체 9」이고 「종료 12」는
   * 따로 선 탭이다 — 배지는 **지금 들여다볼 건**을 센다.
   *
   * 기대값을 박지 않고 **표시 계약의 표**에서 유도한다. 표본이 종단을 담으므로 거르지 않는
   * 변이는 수가 커져 붉고, 더 걸러도 작아져 붉는다.
   */
  it('종단 건을 뺀 수가 배지 수다', async () => {
    const realCases = 6;
    stub({ realCases });
    await renderAt('/');

    const open = openCountOf(realCases);
    expect(open, '표본에 비종단이 없다').toBeGreaterThan(0);
    expect(open, '표본에 종단이 없다 — 「뺀다」가 공허하다').toBeLessThan(realCases);
    await waitFor(() => expect(screen.getByTestId('nav-bid-box').textContent).toBe(String(open)));
  });

  /** 어조가 알림함과 **다르다**(cr M-2) — 요구가 아닌 수를 경보로 그리지 않는다. */
  it('알림함 배지와 다른 어조다', async () => {
    stub({ realCases: 6, unread: 3 });
    await renderAt('/');

    await waitFor(() => expect(screen.getByTestId('nav-bid-box')).not.toBeNull());
    const bidBox = screen.getByTestId('nav-bid-box').className;
    const inbox = screen.getByTestId('nav-unread').className;

    expect(bidBox).not.toBe(inbox);
    expect(bidBox, '입찰함 배지가 경보 어조다').not.toContain('bad');
    expect(inbox, '알림함 배지가 경보 어조를 잃었다').toContain('bad');
  });

  /** 페이퍼를 섞지 않는다 — 그 operation 은 `kind` 를 필수로 받고 계약이 둘을 섞지 않는다. */
  it('실투찰만 묻는다', async () => {
    stub({ realCases: 1 });
    await renderAt('/');

    await waitFor(() => expect(screen.getByTestId('nav-bid-box')).not.toBeNull());
    const asked = sent.filter((one) => one.url.includes('/api/bid-cases'));
    expect(asked.length).toBeGreaterThan(0);
    for (const one of asked) {
      expect(new URL(one.url).searchParams.get('kind')).toBe('REAL');
    }
  });

  it('0 이면 그리지 않는다 — 0 은 「비었다」이지 표시할 값이 아니다', async () => {
    stub({ realCases: 0 });
    await renderAt('/');

    await waitFor(() => expect(screen.getByTestId('nav-trade-name')).not.toBeNull());
    expect(screen.queryByTestId('nav-bid-box')).toBeNull();
  });

  it('좁은 화면의 탭에도 같은 수가 선다 — 폭에 따라 아는 것이 달라지지 않는다', async () => {
    const realCases = 6;
    stub({ realCases });
    await renderAt('/');

    await waitFor(() =>
      expect(screen.getByTestId('nav-tab-bid-box').textContent).toBe(String(openCountOf(realCases))),
    );
  });

  /**
   * **배지 하나가 셸을 무너뜨리지 않는다.** 목록 자리에 배열이 아닌 답이 오면(계약 위반이거나
   * 200 에 실린 오류 본문) 앞 판은 셸 전체가 오류 경계로 갔다 — 모든 화면이 함께 사라진다.
   * 「모르면 그리지 않는다」가 이 경우에도 선다.
   */
  it('배열이 아닌 답에서도 셸이 서고 배지만 빠진다', async () => {
    stub({ realCases: 0, bidCasesBody: { message: '배열이 아니다' } });
    await renderAt('/');

    await waitFor(() => expect(screen.getByTestId('nav-trade-name')).not.toBeNull());
    expect(screen.getByTestId('app-shell')).not.toBeNull();
    expect(screen.queryByTestId('nav-bid-box')).toBeNull();
  });

  it('로그인 자리에서는 묻지 않는다', async () => {
    stub({ realCases: 2 });
    await renderAt('/login');

    expect(sent.some((one) => one.url.includes('/api/bid-cases'))).toBe(false);
    expect(sent.some((one) => one.url.includes('/api/profile'))).toBe(false);
  });
});

describe('사이드바의 사업자명 (M14/14A)', () => {
  it('서버가 준 상호를 그대로 그린다', async () => {
    stub({ tradeName: '제주바다건설(주)' });
    await renderAt('/');

    await waitFor(() => expect(screen.getByTestId('nav-trade-name').textContent).toBe('제주바다건설(주)'));
  });

  /** 미설정은 **값**이다 — 빈 자리로 두면 운영자가 그 칸이 있는 줄도 모른다. */
  /**
    * **상호는 운영자가 적는 칸이다**(M18/18A · 사후 리뷰 H-4). 응답은 왔고 그 칸이 빈 것이지만,
    * 그 칸을 채우는 일은 **서버의 몫이 아니다** — 그래서 사유가 `notEntered` 다. 앞 판은
    * `notSent` 였고, 리디자인이 그 문면을 「아직 입력 전」으로 바꾸면서 **글자는 맞고 사유는
    * 틀린** 상태가 됐다(같은 글자가 공고 마감의 빈 자리에도 섰다).
    */
  it('상호가 비었으면 운영자 축의 사유를 그린다', async () => {
    stub({ tradeName: null });
    await renderAt('/');

    await waitFor(() => expect(screen.getByTestId('nav-trade-name').textContent).toBe(absenceTextOf('notEntered')));
    // 서버 축의 글자가 아니다 — 두 사유가 다시 같은 말을 하면 이 줄이 붉는다.
    expect(screen.getByTestId('nav-trade-name').textContent).not.toBe(absenceTextOf('notSent'));
  });

  /**
   * **받기 전에는 아무 말도 하지 않는다.** 받지 못한 것을 「비었다」로 말하면 운영자가 상호를
   * 지운 줄 안다 — 배지가 0 을 그리지 않는 것과 같은 규율이다.
   */
  it('응답 전에는 자리를 그리지 않는다', async () => {
    stub({ tradeName: '제주바다건설(주)' });
    queryClient.clear();
    const router = createMemoryRouter(appRoutes, { initialEntries: ['/'] });
    render(<RouterProvider router={router} />);

    expect(screen.queryByTestId('nav-trade-name')).toBeNull();
  });
});

describe('로그아웃', () => {
  /** 보낸 DELETE 의 수 — 「첫 누름이 요청을 내지 않는다」를 **세어서** 잰다. */
  const signOutCalls = (): number =>
    sent.filter((one) => one.method === 'DELETE' && one.url.endsWith('/api/session')).length;

  /**
   * **첫 누름은 요청을 내지 않는다**(M18/18B D-4′ — 이 결정의 음성 대조).
   *
   * 세션을 끊는 것은 되돌릴 수 없고, 좁은 폭에서는 이 버튼이 탐색 패널 안에 있어 지나는
   * 손가락에 닿는다. 확인 단계를 지워 한 번에 끊는 변이가 이 자리에서 붉는다.
   */
  it('첫 누름은 확인 단계를 열고 요청을 내지 않는다', async () => {
    stub({ signOutStatus: 204 });
    const router = await renderAt('/');

    await act(async () => {
      screen.getByTestId('sign-out').click();
    });

    expect(signOutCalls(), '확인 전에 세션을 끊었다').toBe(0);
    expect(router.state.location.pathname).toBe('/');
    expect(hasCsrf()).toBe(true);
    // 그 자리에서 열린다 — 모달을 띄우지 않는다(상자가 그 자리의 묶음이다).
    expect(screen.getByTestId('sign-out-confirm-box').getAttribute('role')).toBe('group');
    // 설명 한 줄이 **보인다** — 무엇이 일어나는지 말하지 않는 확인은 확인이 아니다.
    const explain = screen.getByTestId('sign-out-confirm-box').querySelector('p');
    expect(explain?.textContent).toBe(SIGN_OUT_CONFIRM_EXPLAIN);
    expect(explain?.className).not.toMatch(/\bsr-only\b/u);
  });

  /**
   * **초점의 여는 방향**(cr r1 L-1) — 확인이 열리면 초점이 **확인 버튼**으로 간다.
   *
   * 앞 판은 돌아오는 방향만 재고 있었고, 그 한 줄을 걷어도 42 test 가 전부 통과했다(리뷰어의
   * 실측). 첫 누름의 버튼은 확인 묶음으로 바뀌어 사라지므로, 보내지 않으면 초점이 문서 몸통에
   * 떨어져 키보드 운영자가 자리를 잃는다.
   */
  it('확인이 열리면 초점이 확인 버튼으로 간다', async () => {
    stub({ signOutStatus: 204 });
    await renderAt('/');

    await act(async () => {
      screen.getByTestId('sign-out').click();
    });

    await waitFor(() => expect(document.activeElement).toBe(screen.getByTestId('sign-out-confirm')));
  });

  /** 확인 버튼의 글자는 **그 행동의 이름**이다 — 「확인」만으로는 무엇을 확인하는지 모른다. */
  it('확인 버튼의 글자가 행동의 이름이다', async () => {
    stub({ signOutStatus: 204 });
    await renderAt('/');

    await act(async () => {
      screen.getByTestId('sign-out').click();
    });

    expect(screen.getByTestId('sign-out-confirm').textContent).toContain('로그아웃');
  });

  /** 물러서는 버튼의 낱말은 **형제 다섯과 같다**(D-13) — 한 일을 두 낱말로 부르지 않는다. */
  it('물러서는 버튼의 낱말이 형제들과 같다', async () => {
    stub({ signOutStatus: 204 });
    await renderAt('/');

    await act(async () => {
      screen.getByTestId('sign-out').click();
    });

    expect(screen.getByTestId('sign-out-cancel').textContent).toContain('그만두기');
    expect(screen.getByTestId('sign-out-cancel').textContent).not.toContain('취소');
  });

  it('물러서면 요청을 내지 않고 그 자리가 되돌아온다', async () => {
    stub({ signOutStatus: 204 });
    const router = await renderAt('/');

    await act(async () => {
      screen.getByTestId('sign-out').click();
    });
    await act(async () => {
      screen.getByTestId('sign-out-cancel').click();
    });

    expect(signOutCalls(), '물러서는 버튼이 세션을 끊었다').toBe(0);
    expect(router.state.location.pathname).toBe('/');
    expect(screen.queryByTestId('sign-out-confirm-box')).toBeNull();
    // 포커스가 **연 버튼으로** 돌아온다 — 돌려보내지 않으면 키보드 운영자가 자리를 잃는다.
    expect(document.activeElement).toBe(screen.getByTestId('sign-out'));
  });

  it('Escape 로 닫히고 요청을 내지 않는다', async () => {
    stub({ signOutStatus: 204 });
    await renderAt('/');

    await act(async () => {
      screen.getByTestId('sign-out').click();
    });
    await act(async () => {
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    });

    expect(signOutCalls()).toBe(0);
    expect(screen.queryByTestId('sign-out-confirm-box')).toBeNull();
  });

  /** 계약의 「다른 곳을 누르면 닫힌다」 — 이 저장소의 새 꼴이라 음성 대조를 함께 둔다. */
  it('바깥을 누르면 닫히고, 상자 안의 누름은 닫지 않는다', async () => {
    stub({ signOutStatus: 204 });
    await renderAt('/');

    await act(async () => {
      screen.getByTestId('sign-out').click();
    });
    // 상자 **안**의 누름은 그 묶음의 일이다 — 확인·취소가 자기 일을 하기 전에 닫지 않는다.
    await act(async () => {
      screen.getByTestId('sign-out-confirm-box').dispatchEvent(new Event('pointerdown', { bubbles: true }));
    });
    expect(screen.queryByTestId('sign-out-confirm-box')).not.toBeNull();

    await act(async () => {
      document.body.dispatchEvent(new Event('pointerdown', { bubbles: true }));
    });
    expect(screen.queryByTestId('sign-out-confirm-box')).toBeNull();
    expect(signOutCalls()).toBe(0);
  });

  it('확인하면 DELETE 를 보내고 로그인 자리로 간다', async () => {
    stub({ signOutStatus: 204 });
    const router = await renderAt('/');

    await act(async () => {
      screen.getByTestId('sign-out').click();
    });
    await act(async () => {
      screen.getByTestId('sign-out-confirm').click();
    });

    await waitFor(() =>
      expect(sent.some((one) => one.method === 'DELETE' && one.url.endsWith('/api/session'))).toBe(true),
    );
    await waitFor(() => expect(router.state.location.pathname).toBe('/login'));
    // 기억한 CSRF 값을 버린다 — 다음 사람이 앞 세션의 값을 들고 쓰지 않는다.
    expect(hasCsrf()).toBe(false);
  });

  /**
   * **실패하면 떠나지 않는다.** 폐기되지 않았는데 로그아웃된 것처럼 보이면 운영자가 세션을
   * 남긴 채 떠난다 — 이 제품에서 가장 비싼 침묵의 한 꼴이다.
   */
  it('실패하면 사유를 보이고 자리도 CSRF 도 그대로다', async () => {
    stub({ signOutStatus: 500 });
    const router = await renderAt('/');

    await act(async () => {
      screen.getByTestId('sign-out').click();
    });
    // 확인 단계를 지난다(D-4′) — 요청은 **확인 뒤에** 나간다.
    await act(async () => {
      screen.getByTestId('sign-out-confirm').click();
    });

    await waitFor(() => expect(screen.getByTestId('sign-out-failure')).not.toBeNull());
    expect(screen.getByTestId('sign-out-failure').getAttribute('role')).toBe('alert');
    expect(router.state.location.pathname).toBe('/');
    expect(hasCsrf()).toBe(true);
  });
});

describe('문서 제목과 포커스', () => {
  it('제목이 자리 표의 라벨에서 온다 — 사본을 만들지 않는다', async () => {
    stub();
    const slot = screenSlots.find((one) => one.id === 'results')!;
    await renderAt(slot.path);

    expect(document.title.startsWith(slot.label)).toBe(true);
  });

  it('라벨이 없는 자리는 앱 이름만 쓴다', async () => {
    stub();
    await renderAt('/login');

    expect(document.title).toBe('bid-vector');
  });

  it('자리를 옮기면 본문 머리로 포커스가 간다', async () => {
    stub();
    const router = await renderAt('/');

    await act(async () => {
      await router.navigate('/results');
    });

    expect(document.activeElement).toBe(document.getElementById('main'));
  });

  /**
   * **질의 문자열만 바뀌면 포커스를 옮기지 않는다.** 입찰함의 `?tab=` 이동과 홈의 검색이 같은
   * 화면 안의 상태 변화이고, 거기서 포커스를 빼앗으면 탭을 누른 손이 본문으로 끌려간다.
   */
  it('같은 자리 안에서 질의만 바뀌면 포커스를 옮기지 않는다', async () => {
    stub();
    const router = await renderAt('/bids');
    const toggle = screen.getByTestId('nav-more-toggle');
    await act(async () => {
      toggle.focus();
    });

    await act(async () => {
      await router.navigate('/bids?tab=closed');
    });

    expect(document.activeElement).toBe(toggle);
  });
});
