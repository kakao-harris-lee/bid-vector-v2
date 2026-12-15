// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApiError } from '../api/apiError';
import { hasCsrf, rememberCsrf } from '../api/client';
import * as queries from '../api/queries';
import { absenceTextOf } from '../display/absence';
import {
  ADVANCED_STRATEGY_FIELDS,
  ADVANCED_STRATEGY_HEADING,
  ADVANCED_STRATEGY_LEAD,
  ADVANCED_STRATEGY_STATE_DISPLAY,
  EDIT_SESSION_STATE_DISPLAY,
  STRATEGY_FIELD_DISPLAY,
  STRATEGY_FIELD_ORDER,
} from '../display/editSessionDisplay';
import { BUSINESS_REGISTRATION_NUMBER_TEST_ID } from '../display/profileDisplay';

import { AMOUNT_PROVENANCE_DISPLAY } from '../display/moneyDisplay';
import { SettingsScreen } from './SettingsScreen';

vi.mock('../api/queries');

type Strategy = queries.StrategyReadResponse;
type Session = queries.EditSessionResponse;

function strategy(overrides: Partial<Strategy> = {}): Strategy {
  return {
    revision: 7,
    focusCategories: [],
    focusRegionTerms: [],
    excludeRegionTerms: [],
    requiredKeywordTerms: [],
    excludeKeywordTerms: [],
    ...overrides,
  };
}

function session(overrides: Partial<Session> = {}): Session {
  return {
    sessionId: 'sess-1',
    state: 'WAITING_FOR_VALUE',
    sessionVersion: 1,
    expiresAt: '2099-01-01T00:00:00Z',
    ...overrides,
  };
}

function renderScreen() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const router = createMemoryRouter([{ path: '/settings', element: <SettingsScreen /> }], {
    initialEntries: ['/settings'],
  });
  return render(
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
}

const mocked = vi.mocked(queries);

beforeEach(() => {
  vi.resetAllMocks();
  mocked.readSession.mockResolvedValue({ csrf: 'csrf-value', expiresAt: '2099-01-01T00:00:00Z' });
  mocked.readStrategy.mockResolvedValue(strategy());
  // 설정 화면은 프로필 절도 품는다 — 그 읽기의 기본값을 둔다(이 파일이 재는 것은 전략 축이다).
  mocked.readProfile.mockResolvedValue({
    qualificationDeclared: false,
    businessTypes: [],
    licensesDeclared: false,
    licenseNames: [],
    regionTerms: [],
    naraRegistration: 'UNANSWERED',
    naraRegisteredFields: [],
    unjudgedAxes: [],
  });
  mocked.listConstructionCapacities.mockResolvedValue([]);
});

afterEach(() => {
  cleanup();
});

/**
 * 「고치기」 → 값 입력 칸이 뜰 때까지. **행에 자기 testId 가 있다** — DOM 조상을 더듬어 행을
 * 찾으면(`closest`·`ancestor::div[1]`) 마크업이 한 겹 달라질 때 조용히 빗나간다(여정에서
 * 실측으로 걸린 자리다).
 */
async function beginEdit(field: string): Promise<void> {
  const row = await screen.findByTestId(`strategy-row-${field}`);
  fireEvent.click(within(row).getByRole('button', { name: '고치기' }));
  await screen.findByTestId('edit-session');
}

describe('설정 — 전략의 지금 값은 API 가 준 값이다', () => {
  it('값이 없으면 빈 자리다 — 0 으로 지어내지 않는다', async () => {
    renderScreen();

    const row = await screen.findByTestId('strategy-value-MAX_ACTIVE_BIDS');
    // **전략 값은 운영자가 정하는 칸이다**(H-4) — 서버가 빚진 것이 없으므로 사유가 운영자 축이다.
    expect(row.textContent).toBe(absenceTextOf('notEntered'));
    expect(row.textContent).not.toBe(absenceTextOf('notSent'));
  });

  /**
   * **머리 문장에 개발 어휘가 없다**(M14/14F · v L-6). 「편집 세션」은 계약의 낱말이고 「개정 2」는
   * 무엇의 2 인지 말하지 않았다. 운영자가 알아야 하는 것은 걸음 세 개와 지금 적용된 판이고,
   * 그 둘은 개발 낱말 없이 말할 수 있다.
   */
  it('전략 절의 머리 문장에 개발 어휘가 없다', async () => {
    renderScreen();

    const head = (await screen.findByTestId('settings-strategy')).textContent ?? '';
    for (const term of ['편집 세션', '개정']) {
      expect(head, `${term} 이 남았다`).not.toContain(term);
    }
    // 비공허 — 그 문장이 여전히 **걸음 셋과 판 번호**를 말한다(지워서 통과하지 않게).
    expect(head).toContain('고치기 → 값 → 확인');
    expect(head).toContain('지금 적용된 판');
  });

  it('어휘·금액·수를 API 가 준 그대로 보인다', async () => {
    mocked.readStrategy.mockResolvedValue(
      strategy({
        requiredKeywordTerms: ['합성', '공사'],
        minBudgetWon: 1_200_000_000,
        minBudgetCurrency: 'KRW',
        minBudgetVatTreatment: 'INCLUSIVE',
        minBudgetProvenance: 'OPERATOR_DECLARED',
        maxActiveBids: 5,
      }),
    );
    renderScreen();

    expect((await screen.findByTestId('strategy-value-REQUIRED_KEYWORD')).textContent).toBe('합성, 공사');
    expect((await screen.findByTestId('strategy-value-MIN_BUDGET')).textContent).toBe('1,200,000,000원');
    expect((await screen.findByTestId('strategy-value-MAX_ACTIVE_BIDS')).textContent).toBe('5');
  });

  /** R-BASIS-06 — 금액은 **단위·과세·출처와 함께** 보인다. */
  it('금액에 통화·과세·출처가 함께 붙는다', async () => {
    mocked.readStrategy.mockResolvedValue(
      strategy({
        minBudgetWon: 500,
        minBudgetCurrency: 'KRW',
        minBudgetVatTreatment: 'EXCLUSIVE',
        minBudgetProvenance: 'OPERATOR_DECLARED',
      }),
    );
    renderScreen();

    const qualifier = await screen.findByTestId('strategy-qualifier-MIN_BUDGET');
    // M9 D-3 — 토큰 원문이 아니라 표의 문면이다. **단위는 금액 글자가 든다**(r1 cr M-1 —
    // 부속 칸이 통화를 또 내면 「1,200,000,000원 / 원 · …」 이 된다).
    expect(qualifier.textContent).toBe(`부가세 별도 · ${AMOUNT_PROVENANCE_DISPLAY.OPERATOR_DECLARED.label}`);
    for (const token of ['KRW', 'EXCLUSIVE', 'OPERATOR_DECLARED']) {
      expect(qualifier.textContent ?? '', `${token} 이 화면에 남았다`).not.toContain(token);
    }
  });

  it('칸 열셋이 전부 뜬다', async () => {
    renderScreen();

    await screen.findByTestId('strategy-value-FOCUS_CATEGORY');
    for (const field of Object.keys(STRATEGY_FIELD_DISPLAY)) {
      expect(screen.getByTestId(`strategy-value-${field}`), field).toBeTruthy();
    }
  });
});

describe('설정 — 전략은 편집 세션으로만 바뀐다', () => {
  /**
   * **힌트가 낭독에 남는다**(M14/14F r1 · v F2 · cr D4 의 열째 자리).
   *
   * 앞 판은 보이는 글자가 힌트이고 `aria-label` 이 칸 이름이어서, 이름 계산에서 `aria-label` 이
   * 이기며 **힌트가 낭독에서 사라졌다** — 그 힌트에 「비우면 그 조건을 지웁니다」가 들어 있다
   * (파괴적 결과 경고다). 이름은 칸 이름이 주고 힌트는 `aria-describedby` 가 주는 꼴로 바꿨는데,
   * **그 배선을 지키는 단언이 없었다**(verifier 변이 V10 이 초록이었다).
   *
   * 속성의 **존재**가 아니라 그 속성이 가리키는 **글자**를 본다 — 없는 id 를 가리키는 배선은
   * 속성만 있고 설명이 서지 않는다(§12.3 (aa) 의 같은 계열 함정).
   */
  it('값 입력의 설명에 파괴적 결과 경고가 남는다', async () => {
    mocked.beginEditSession.mockResolvedValue(session({ field: 'REQUIRED_KEYWORD' }));
    renderScreen();
    await beginEdit('REQUIRED_KEYWORD');

    const input = screen.getByLabelText(STRATEGY_FIELD_DISPLAY.REQUIRED_KEYWORD.label);
    const describedBy = input.getAttribute('aria-describedby');
    expect(describedBy, '설명으로 가는 배선이 없다').not.toBeNull();
    const hint = input.ownerDocument.getElementById(describedBy!);
    expect(hint, '배선이 없는 id 를 가리킨다').not.toBeNull();
    expect(hint!.textContent, '비움이 조건을 지운다는 경고가 빠졌다').toContain('비우면');
    // 이름은 **칸 이름**이다 — 힌트가 이름을 덮으면 그 경고가 다시 낭독에서 빠진다.
    expect(input.getAttribute('aria-label'), '이름 덮어쓰기가 돌아왔다').toBeNull();
  });

  it('고치기가 세션을 시작하고 그 칸을 싣는다', async () => {
    mocked.beginEditSession.mockResolvedValue(session({ field: 'MAX_ACTIVE_BIDS' }));
    renderScreen();
    await beginEdit('MAX_ACTIVE_BIDS');

    expect(mocked.beginEditSession).toHaveBeenCalledWith({ field: 'MAX_ACTIVE_BIDS' });
  });

  it('값은 그 칸이 쓰는 요청 칸 하나로만 간다', async () => {
    mocked.beginEditSession.mockResolvedValue(session({ field: 'MAX_ACTIVE_BIDS' }));
    mocked.provideEditSessionValue.mockResolvedValue(
      session({ state: 'WAITING_FOR_CONFIRMATION', field: 'MAX_ACTIVE_BIDS' }),
    );
    renderScreen();
    await beginEdit('MAX_ACTIVE_BIDS');

    fireEvent.change(screen.getByLabelText(STRATEGY_FIELD_DISPLAY.MAX_ACTIVE_BIDS.label), {
      target: { value: '5' },
    });
    fireEvent.click(screen.getByRole('button', { name: '값 보내기' }));

    await waitFor(() => expect(mocked.provideEditSessionValue).toHaveBeenCalled());
    const [sessionId, body] = mocked.provideEditSessionValue.mock.calls[0]!;
    expect(sessionId).toBe('sess-1');
    expect(Object.keys(body).sort()).toStrictEqual(['commandId', 'count', 'field'].sort());
    expect(body.count).toBe(5);
  });

  it('어휘 칸은 terms 로 가고 빈 입력은 그 조건을 지운다', async () => {
    mocked.beginEditSession.mockResolvedValue(session({ field: 'REQUIRED_KEYWORD' }));
    mocked.provideEditSessionValue.mockResolvedValue(
      session({ state: 'WAITING_FOR_CONFIRMATION', field: 'REQUIRED_KEYWORD' }),
    );
    renderScreen();
    await beginEdit('REQUIRED_KEYWORD');

    fireEvent.click(screen.getByRole('button', { name: '값 보내기' }));

    await waitFor(() => expect(mocked.provideEditSessionValue).toHaveBeenCalled());
    const [, body] = mocked.provideEditSessionValue.mock.calls[0]!;
    expect(body.terms).toStrictEqual([]);
  });

  /**
   * **CR H-2 · v H-1 의 화면 쪽 회귀 test.** 자리 구분 쉼표를 적으면 앞 판은 `50,000,000` 을
   * **50** 으로 보냈고 확인 화면은 원문을 보였다. 이제 보내지 않는다.
   */
  it('자리 구분 쉼표가 있으면 보내지 않고 받는 모양을 말한다', async () => {
    mocked.beginEditSession.mockResolvedValue(session({ field: 'MAX_BUDGET' }));
    renderScreen();
    await beginEdit('MAX_BUDGET');

    fireEvent.change(screen.getByLabelText(STRATEGY_FIELD_DISPLAY.MAX_BUDGET.label), {
      target: { value: '50,000,000' },
    });
    fireEvent.click(screen.getByRole('button', { name: '값 보내기' }));

    expect(await screen.findByTestId('edit-value-missing')).toBeTruthy();
    expect(mocked.provideEditSessionValue).not.toHaveBeenCalled();
  });

  /** 「보낸 값」은 **본문의 값**이다 — 원문을 되풀이하지 않는다(그것이 확인 단계의 뜻이다). */
  it('확인 화면의 보낸 값이 본문의 값과 같은 꼴이다', async () => {
    mocked.beginEditSession.mockResolvedValue(session({ field: 'MAX_BUDGET' }));
    mocked.provideEditSessionValue.mockResolvedValue(session({ state: 'WAITING_FOR_CONFIRMATION' }));
    renderScreen();
    await beginEdit('MAX_BUDGET');

    fireEvent.change(screen.getByLabelText(STRATEGY_FIELD_DISPLAY.MAX_BUDGET.label), {
      target: { value: '1200000000' },
    });
    fireEvent.click(screen.getByRole('button', { name: '값 보내기' }));

    await waitFor(() => expect(mocked.provideEditSessionValue).toHaveBeenCalled());
    const [, body] = mocked.provideEditSessionValue.mock.calls[0]!;
    expect(body.amountWon).toBe(1_200_000_000);
    // 본문의 값을 **지금 값과 같은 포맷터**로 보인다 — 둘이 다르면 눈에 보인다.
    expect((await screen.findByTestId('edit-sent-value')).textContent).toBe('1,200,000,000원');
  });

  /** 수로 읽히지 않으면 **보내지 않는다** — 0 으로 지어내지 않는다. */
  it('숫자 칸에 수가 아닌 값이면 보내지 않고 무엇이 빠졌는지 말한다', async () => {
    mocked.beginEditSession.mockResolvedValue(session({ field: 'CANDIDATE_LIMIT' }));
    renderScreen();
    await beginEdit('CANDIDATE_LIMIT');

    fireEvent.change(screen.getByLabelText(STRATEGY_FIELD_DISPLAY.CANDIDATE_LIMIT.label), {
      target: { value: '많이' },
    });
    fireEvent.click(screen.getByRole('button', { name: '값 보내기' }));

    expect(await screen.findByTestId('edit-value-missing')).toBeTruthy();
    expect(mocked.provideEditSessionValue).not.toHaveBeenCalled();
  });

  /**
   * 확인 화면이 보이는 값은 **둘뿐**이다: 서버가 준 지금 값과 운영자가 방금 적은 값. 세션
   * 응답에 초안이 없으므로(계약) 그 밖의 값을 지어낼 자리가 없다.
   */
  it('확인 화면은 지금 값과 보낸 값 둘만 보인다', async () => {
    mocked.readStrategy.mockResolvedValue(strategy({ maxActiveBids: 3 }));
    mocked.beginEditSession.mockResolvedValue(session({ field: 'MAX_ACTIVE_BIDS' }));
    mocked.provideEditSessionValue.mockResolvedValue(
      session({ state: 'WAITING_FOR_CONFIRMATION', field: 'MAX_ACTIVE_BIDS' }),
    );
    renderScreen();
    await beginEdit('MAX_ACTIVE_BIDS');

    fireEvent.change(screen.getByLabelText(STRATEGY_FIELD_DISPLAY.MAX_ACTIVE_BIDS.label), {
      target: { value: '9' },
    });
    fireEvent.click(screen.getByRole('button', { name: '값 보내기' }));

    expect((await screen.findByTestId('edit-current-value')).textContent).toBe('3');
    expect((await screen.findByTestId('edit-sent-value')).textContent).toBe('9');
  });

  /**
   * 조건을 **지우려고 비워 보낸 것**과 아직 보내지 않은 것은 다른 사실이다 — 둘 다 빈 칸으로
   * 그리면 확인 화면이 무엇을 적용하려는지 말하지 못한다(여정이 그 자리를 잡았다).
   */
  it('비워 보낸 값은 「비움」이라고 말한다 — 빈 칸이 아니다', async () => {
    mocked.readStrategy.mockResolvedValue(strategy({ requiredKeywordTerms: ['합성'] }));
    mocked.beginEditSession.mockResolvedValue(session({ field: 'REQUIRED_KEYWORD' }));
    mocked.provideEditSessionValue.mockResolvedValue(session({ state: 'WAITING_FOR_CONFIRMATION' }));
    renderScreen();
    await beginEdit('REQUIRED_KEYWORD');

    fireEvent.click(screen.getByRole('button', { name: '값 보내기' }));

    const sent = await screen.findByTestId('edit-sent-value');
    expect(sent.textContent).toContain('비움');
    expect(sent.textContent).not.toBe('');
    expect(sent.textContent).not.toBe(absenceTextOf('notSent'));
  });

  /**
   * **확인 단계에서 보낸 값이 없으면 서버 축이다**(D-29 · cr r1 MEDIUM 4).
   *
   * 그 자리는 **값이 이미 보내진 뒤**에만 선다 — 이 fixture 는 이어받은 세션이 벌써 「확인 대기」인
   * 경우이고, 그때 화면은 그 값을 쥐고 있지 않다(세션 응답이 초안을 싣지 않는다). 거기에 「아직
   * 입력 전」을 쓰면 **이미 한 일을 다시 하라고 가리킨다**.
   *
   * 같은 묶음의 「지금 값」은 운영자가 정하는 칸이라 **운영자 축 그대로**다 — 한 `<dl>` 안에서
   * 두 사유가 갈리는 것이 이 단언의 요점이다.
   */
  it('이어받은 확인 단계에서 보낸 값은 서버 축의 부재다 — 지금 값과 사유가 갈린다', async () => {
    mocked.readStrategy.mockResolvedValue(strategy({ maxActiveBids: null }));
    mocked.beginEditSession.mockResolvedValue(
      session({ field: 'MAX_ACTIVE_BIDS', state: 'WAITING_FOR_CONFIRMATION' }),
    );
    renderScreen();
    await beginEdit('MAX_ACTIVE_BIDS');

    expect((await screen.findByTestId('edit-sent-value')).textContent).toBe(absenceTextOf('notSent'));
    expect((await screen.findByTestId('edit-current-value')).textContent).toBe(absenceTextOf('notEntered'));
    // 두 글자가 같아지면 이 단언이 공허하다 — 부재 사전의 test 가 그 축을 든다.
    expect(absenceTextOf('notSent')).not.toBe(absenceTextOf('notEntered'));
  });

  /**
   * **설정 화면에서도 금액대를 비울 수 있다**(M9 D-2 · cr L-5). 위 어휘 비움의 짝이고, 금액 칸은
   * 비우는 표기가 다르다(`terms: []` ↔ `amountWon: null`) — 그래서 **보낸 본문까지** 센다.
   *
   * 「값을 안 적었다」(`edit-value-missing`)가 **서지 않는 것**도 함께 본다: 그 얼굴이 서면 운영자는
   * 비울 수 없고, 금액 칸의 빈 입력이 **뜻을 가진다**는 것이 이 slice 의 변화다.
   */
  it('금액대는 빈 칸으로 비운다 — 본문이 amountWon null 이고 거부 얼굴이 서지 않는다', async () => {
    mocked.readStrategy.mockResolvedValue(strategy({ maxBudgetWon: 900_000_000 }));
    mocked.beginEditSession.mockResolvedValue(session({ field: 'MAX_BUDGET' }));
    mocked.provideEditSessionValue.mockResolvedValue(session({ state: 'WAITING_FOR_CONFIRMATION' }));
    renderScreen();
    await beginEdit('MAX_BUDGET');

    fireEvent.change(screen.getByLabelText(STRATEGY_FIELD_DISPLAY.MAX_BUDGET.label), { target: { value: '' } });
    fireEvent.click(screen.getByRole('button', { name: '값 보내기' }));

    const sent = await screen.findByTestId('edit-sent-value');
    expect(sent.textContent).toContain('비움');
    expect(screen.queryByTestId('edit-value-missing')).toBeNull();
    const [, body] = mocked.provideEditSessionValue.mock.calls[0]!;
    expect(body).toStrictEqual({ commandId: expect.any(String), field: 'MAX_BUDGET', amountWon: null });
  });

  it('적용은 운영자가 본 개정을 싣는다', async () => {
    mocked.readStrategy.mockResolvedValue(strategy({ revision: 11 }));
    mocked.beginEditSession.mockResolvedValue(session({ field: 'MAX_ACTIVE_BIDS' }));
    mocked.provideEditSessionValue.mockResolvedValue(session({ state: 'WAITING_FOR_CONFIRMATION' }));
    mocked.confirmEditSession.mockResolvedValue(session({ state: 'APPLIED', strategyRevision: 12 }));
    renderScreen();
    await beginEdit('MAX_ACTIVE_BIDS');

    fireEvent.change(screen.getByLabelText(STRATEGY_FIELD_DISPLAY.MAX_ACTIVE_BIDS.label), {
      target: { value: '5' },
    });
    fireEvent.click(screen.getByRole('button', { name: '값 보내기' }));
    fireEvent.click(await screen.findByRole('button', { name: '적용' }));

    await waitFor(() => expect(mocked.confirmEditSession).toHaveBeenCalled());
    const [, body] = mocked.confirmEditSession.mock.calls[0]!;
    expect(body.seenRevision).toBe(11);
  });

  it('적용되면 세션 자리가 닫히고 전략을 다시 읽는다', async () => {
    mocked.beginEditSession.mockResolvedValue(session({ field: 'MAX_ACTIVE_BIDS' }));
    mocked.provideEditSessionValue.mockResolvedValue(session({ state: 'WAITING_FOR_CONFIRMATION' }));
    mocked.confirmEditSession.mockResolvedValue(session({ state: 'APPLIED' }));
    renderScreen();
    await beginEdit('MAX_ACTIVE_BIDS');

    fireEvent.change(screen.getByLabelText(STRATEGY_FIELD_DISPLAY.MAX_ACTIVE_BIDS.label), {
      target: { value: '5' },
    });
    fireEvent.click(screen.getByRole('button', { name: '값 보내기' }));
    fireEvent.click(await screen.findByRole('button', { name: '적용' }));

    await waitFor(() => expect(screen.queryByTestId('edit-session')).toBeNull());
    expect(mocked.readStrategy.mock.calls.length).toBeGreaterThan(1);
  });

  it('값 고치기는 같은 세션에서 값 단계로 돌아간다', async () => {
    mocked.beginEditSession.mockResolvedValue(session({ field: 'MAX_ACTIVE_BIDS' }));
    mocked.provideEditSessionValue.mockResolvedValue(session({ state: 'WAITING_FOR_CONFIRMATION' }));
    mocked.requestEditSessionEdit.mockResolvedValue(session({ state: 'WAITING_FOR_VALUE' }));
    renderScreen();
    await beginEdit('MAX_ACTIVE_BIDS');

    fireEvent.change(screen.getByLabelText(STRATEGY_FIELD_DISPLAY.MAX_ACTIVE_BIDS.label), {
      target: { value: '5' },
    });
    fireEvent.click(screen.getByRole('button', { name: '값 보내기' }));
    fireEvent.click(await screen.findByRole('button', { name: '값 고치기' }));

    await waitFor(() => expect(mocked.requestEditSessionEdit).toHaveBeenCalled());
    expect(await screen.findByRole('button', { name: '값 보내기' })).toBeTruthy();
  });

  it('그만두기는 세션을 취소하고 자리를 닫는다', async () => {
    mocked.beginEditSession.mockResolvedValue(session({ field: 'MAX_ACTIVE_BIDS' }));
    mocked.cancelEditSession.mockResolvedValue(session({ state: 'CANCELLED' }));
    renderScreen();
    await beginEdit('MAX_ACTIVE_BIDS');

    fireEvent.click(screen.getByRole('button', { name: '그만두기' }));

    await waitFor(() => expect(mocked.cancelEditSession).toHaveBeenCalled());
    await waitFor(() => expect(screen.queryByTestId('edit-session')).toBeNull());
  });
});

describe('설정 — 세션 상태와 충돌은 서버가 말한다', () => {
  it('세션 상태 문면이 서버가 준 state 에서 온다', async () => {
    mocked.beginEditSession.mockResolvedValue(session({ state: 'WAITING_FOR_VALUE' }));
    renderScreen();
    await beginEdit('MAX_ACTIVE_BIDS');

    expect((await screen.findByTestId('edit-session-state')).textContent).toContain(
      EDIT_SESSION_STATE_DISPLAY.WAITING_FOR_VALUE.label,
    );
  });

  /**
   * **만료를 화면이 판정하지 않는다**(D-7E-4): `expiresAt` 이 이미 지난 세션이라도 서버가
   * `WAITING_FOR_VALUE` 라고 하면 그 말을 보인다. 만료는 서버가 접는다.
   */
  it('expiresAt 이 지나도 서버가 준 state 를 보인다 — 화면이 접지 않는다', async () => {
    mocked.beginEditSession.mockResolvedValue(
      session({ state: 'WAITING_FOR_VALUE', expiresAt: '2000-01-01T00:00:00Z' }),
    );
    renderScreen();
    await beginEdit('MAX_ACTIVE_BIDS');

    const badge = await screen.findByTestId('edit-session-state');
    expect(badge.textContent).toContain(EDIT_SESSION_STATE_DISPLAY.WAITING_FOR_VALUE.label);
    expect(badge.textContent).not.toContain(EDIT_SESSION_STATE_DISPLAY.EXPIRED.label);
  });

  /** 409 를 받으면 **세션을 다시 읽어** 서버가 말하는 상태를 보인다(추측하지 않는다). */
  it('409 면 세션을 다시 읽고 사유와 상태를 보인다', async () => {
    mocked.beginEditSession.mockResolvedValue(session({ field: 'MAX_ACTIVE_BIDS' }));
    mocked.provideEditSessionValue.mockResolvedValue(session({ state: 'WAITING_FOR_CONFIRMATION' }));
    mocked.confirmEditSession.mockRejectedValue(new ApiError(409, 'STALE_REVISION'));
    mocked.readEditSession.mockResolvedValue(session({ state: 'WAITING_FOR_CONFIRMATION' }));
    renderScreen();
    await beginEdit('MAX_ACTIVE_BIDS');

    fireEvent.change(screen.getByLabelText(STRATEGY_FIELD_DISPLAY.MAX_ACTIVE_BIDS.label), {
      target: { value: '5' },
    });
    fireEvent.click(screen.getByRole('button', { name: '값 보내기' }));
    fireEvent.click(await screen.findByRole('button', { name: '적용' }));

    await waitFor(() => expect(mocked.readEditSession).toHaveBeenCalledWith('sess-1'));
    expect((await screen.findByTestId('edit-conflict-reason')).textContent).toContain('그동안 전략이 바뀌었습니다');
  });

  it('쓰기 실패의 재시도는 같은 commandId 를 다시 쓴다 — 멱등 키다', async () => {
    mocked.beginEditSession.mockResolvedValue(session({ field: 'MAX_ACTIVE_BIDS' }));
    mocked.provideEditSessionValue.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();
    await beginEdit('MAX_ACTIVE_BIDS');

    fireEvent.change(screen.getByLabelText(STRATEGY_FIELD_DISPLAY.MAX_ACTIVE_BIDS.label), {
      target: { value: '5' },
    });
    fireEvent.click(screen.getByRole('button', { name: '값 보내기' }));

    const failure = await screen.findByTestId('write-failure');
    fireEvent.click(within(failure).getByRole('button', { name: '다시 시도' }));

    await waitFor(() => expect(mocked.provideEditSessionValue.mock.calls.length).toBe(2));
    const [, first] = mocked.provideEditSessionValue.mock.calls[0]!;
    const [, second] = mocked.provideEditSessionValue.mock.calls[1]!;
    expect(second.commandId).toBe(first.commandId);
  });

  it('읽기가 401 이면 로그인 길을 낸다', async () => {
    mocked.readStrategy.mockRejectedValue(new ApiError(401, 'UNAUTHENTICATED'));
    renderScreen();

    expect(await screen.findByTestId('signed-out')).toBeTruthy();
  });
});

describe('설정 — 범위 밖 자리', () => {
  /**
   * M15/15C — **주장이 뒤집혔다**(test 를 지우지 않고 주장을 바꾼다): 번호는 이제 사업 정보
   * 카드가 받고, 「준비 중」에 남은 것은 **진위 확인**이다. 번호를 저장한다는 것과 그 번호가
   * 진짜인지 확인한다는 것은 다른 사실이고, 그 구분을 문면이 말하는지도 함께 잰다.
   */
  it('사업자번호 진위 확인만 「준비 중」이고 그 자리에는 입력칸이 없다', async () => {
    renderScreen();

    const notReady = await screen.findByTestId('settings-not-ready');
    expect(notReady.textContent).toContain('진위 확인');
    expect(within(notReady).queryAllByRole('textbox')).toStrictEqual([]);
    expect(within(notReady).queryAllByRole('button')).toStrictEqual([]);
  });

  /** 입력칸은 **사업 정보 카드에 하나**다 — 예외 testId 가 하나라는 주장의 화면 쪽 절반이다. */
  it('사업자번호 입력칸은 사업 정보 카드에 하나뿐이다', async () => {
    renderScreen();

    expect(await screen.findAllByTestId(BUSINESS_REGISTRATION_NUMBER_TEST_ID)).toHaveLength(1);
  });

  /** 저장된 값은 **읽는 꼴**로 보이고, 그 글자를 그대로 보내도 같은 값이다(서식은 되돌릴 수 있다). */
  it('저장된 사업자번호는 자리 구분을 입혀 보이고 그대로 보낸다', async () => {
    mocked.readProfile.mockResolvedValue({
      qualificationDeclared: false,
      businessTypes: [],
      licensesDeclared: false,
      licenseNames: [],
      regionTerms: [],
      naraRegistration: 'UNANSWERED',
      naraRegisteredFields: [],
      unjudgedAxes: [],
      businessRegistrationNumber: '1234567890',
    });
    mocked.replaceBusinessDetails.mockResolvedValue(await mocked.readProfile());
    renderScreen();

    const input = await screen.findByTestId<HTMLInputElement>(BUSINESS_REGISTRATION_NUMBER_TEST_ID);
    expect(input.value).toBe('123-45-67890');

    fireEvent.click(screen.getByRole('button', { name: '사업 정보 저장' }));
    await waitFor(() => {
      expect(mocked.replaceBusinessDetails).toHaveBeenCalledWith(
        expect.objectContaining({ businessRegistrationNumber: '123-45-67890' }),
      );
    });
  });

  /**
   * **저장된 번호는 입력칸 하나에만 선다**(r1 cr H-1 · v F1 의 단위 쪽 절반).
   *
   * 여정의 넓힌 술어는 입력칸을 모집단에서 빼므로, **입력칸 밖에 그려지는 값**은 그 예외 덕에
   * 조용하다. 그 자리를 재는 것이 이 단언이다: 카드의 **보이는 글**(`textContent` — 입력칸의
   * `value` 를 담지 않는다)에 두 꼴 어느 쪽도 없어야 한다.
   *
   * 변이 대조(verifier W3): 읽기 전용 줄에 저장된 번호를 그리면 이 단언이 붉어진다. 앞 판에는
   * 그 변이를 잡는 test 가 vitest·e2e 어디에도 없었다.
   */
  it('저장된 사업자번호는 입력칸 밖 어디에도 그려지지 않는다', async () => {
    mocked.readProfile.mockResolvedValue({
      qualificationDeclared: false,
      businessTypes: [],
      licensesDeclared: false,
      licenseNames: [],
      regionTerms: [],
      naraRegistration: 'UNANSWERED',
      naraRegisteredFields: [],
      unjudgedAxes: [],
      businessRegistrationNumber: '1234567890',
    });
    renderScreen();

    const input = await screen.findByTestId<HTMLInputElement>(BUSINESS_REGISTRATION_NUMBER_TEST_ID);
    expect(input.value).toBe('123-45-67890');

    // 값이 실제로 화면에 **있는** 상태에서 재는 것이 요점이다(빈 모집단이면 이 단언이 공허하다).
    const shown = screen.getByTestId('settings-profile').textContent ?? '';
    expect(shown).not.toContain('1234567890');
    expect(shown).not.toContain('123-45-67890');
  });

  /** 도움말은 라벨 **밖**이고 `aria-describedby` 로 이어진다 — 라벨 안에 두면 이름에 붙는다. */
  it('사업자번호 칸의 이름은 라벨뿐이고 도움말은 설명으로 이어진다', async () => {
    renderScreen();

    const input = await screen.findByTestId<HTMLInputElement>(BUSINESS_REGISTRATION_NUMBER_TEST_ID);
    expect(input.getAttribute('aria-describedby')).toBe('profile-business-registration-number-help');
    expect(screen.getByLabelText('사업자번호 (선택)')).toBe(input);
    expect(screen.getByTestId('profile-business-registration-number-help').textContent).toContain('숫자 열 자리');
  });

  /**
   * **키패드와 알림 방식이 잠긴다**(r1 v F2 · cr L-10). 둘 다 「고쳤다」로 끝나고 test 가 없었다 —
   * `inputMode` 를 `numeric` 으로 되돌리는 변이도, `aria-live` 를 지우는 변이도 초록이었다.
   *
   * `tel` 인 이유: `numeric` 키패드에는 `-` 가 없는데 화면은 저장된 값을 하이픈 꼴로 채우므로
   * 모바일 운영자가 **방금 본 값을 다시 칠 수 없다**. `polite` 인 이유: 이 문단은 판정이 아니라
   * 안내라 오류처럼 끼어들면 안 된다.
   */
  it('사업자번호 칸은 tel 키패드를 쓰고 안내 문단은 바뀔 때 알려진다', async () => {
    renderScreen();

    const input = await screen.findByTestId<HTMLInputElement>(BUSINESS_REGISTRATION_NUMBER_TEST_ID);
    expect(input.getAttribute('inputmode')).toBe('tel');
    expect(
      screen.getByTestId('profile-business-registration-number-help').getAttribute('aria-live'),
    ).toBe('polite');
  });

  /** 안내는 **판정이 아니다** — 꼴이 어긋나도 보내는 값은 그대로이고 고칠 자리만 말한다. */
  it('꼴이 어긋나면 고칠 자리를 말하고 그 값을 그대로 보낸다', async () => {
    mocked.replaceBusinessDetails.mockResolvedValue(await mocked.readProfile());
    renderScreen();

    const input = await screen.findByTestId<HTMLInputElement>(BUSINESS_REGISTRATION_NUMBER_TEST_ID);
    fireEvent.change(input, { target: { value: '123-456-7890' } });

    expect(screen.getByTestId('profile-business-registration-number-help').textContent).toContain('3자리');

    fireEvent.click(screen.getByRole('button', { name: '사업 정보 저장' }));
    await waitFor(() => {
      expect(mocked.replaceBusinessDetails).toHaveBeenCalledWith(
        expect.objectContaining({ businessRegistrationNumber: '123-456-7890' }),
      );
    });
  });

  /** 비워 두고 저장하면 **「비워 둠」이 간다** — 빈 문자열이 아니다(그 값은 서버가 400 이다). */
  it('비운 채 저장하면 비워 둠이 간다', async () => {
    mocked.replaceBusinessDetails.mockResolvedValue(await mocked.readProfile());
    renderScreen();

    await screen.findByTestId(BUSINESS_REGISTRATION_NUMBER_TEST_ID);
    fireEvent.click(screen.getByRole('button', { name: '사업 정보 저장' }));

    await waitFor(() => {
      expect(mocked.replaceBusinessDetails).toHaveBeenCalledWith(
        expect.objectContaining({ businessRegistrationNumber: null }),
      );
    });
  });

  it('페이퍼 투찰과 알림 채널도 빈 자리뿐이다', async () => {
    renderScreen();

    const notReady = await screen.findByTestId('settings-not-ready');
    expect(notReady.textContent).toContain('페이퍼');
    expect(notReady.textContent).toContain('알림 채널');
  });

  /**
   * M13/13A — **내부 용어를 걷은 자리**다. 금지 꼴 게이트는 개발 코드를 잡지만 「계약」·「API」
   * 같은 내부 용어는 열거할 수 없어(그 판단은 사람의 것이다) 고친 자리만 축어로 잠근다.
   */
  it('사유 문면에 내부 용어가 돌아오지 않는다', async () => {
    renderScreen();

    const notReady = await screen.findByTestId('settings-not-ready');
    const text = notReady.textContent ?? '';
    expect(text.trim()).not.toBe('');
    for (const term of ['계약에']) {
      expect(text).not.toContain(term);
    }
  });
});

/**
 * 「한 번에 하나」의 술어 — **진행 중**인 세션만 다른 칸을 닫는다(M7/7E-2b r2·r3).
 *
 * 이 축은 마법사와 설정이 **같은 한 줄**을 쓰는데 r2 까지 세는 자리가 마법사 쪽뿐이었다
 * (v·CR r3 L-3): 그 줄을 「열린 세션」으로 되돌리는 변이가 전건을 초록으로 지났다. 여기가 그
 * 변이를 붉히는 자리다.
 */
describe('설정 — 다른 칸의 「고치기」가 닫히는 조건', () => {
  function fixButton(field: string): HTMLButtonElement {
    return within(screen.getByTestId(`strategy-row-${field}`)).getByRole('button', {
      name: '고치기',
    }) as HTMLButtonElement;
  }

  /** 값 단계까지 밀어 **확인을 기다리는** 세션 하나를 만든다. */
  async function toConfirmation(): Promise<void> {
    mocked.beginEditSession.mockResolvedValue(session({ field: 'MAX_ACTIVE_BIDS' }));
    mocked.provideEditSessionValue.mockResolvedValue(session({ state: 'WAITING_FOR_CONFIRMATION' }));
    renderScreen();
    await beginEdit('MAX_ACTIVE_BIDS');
    fireEvent.change(screen.getByLabelText(STRATEGY_FIELD_DISPLAY.MAX_ACTIVE_BIDS.label), {
      target: { value: '5' },
    });
    fireEvent.click(screen.getByRole('button', { name: '값 보내기' }));
    await screen.findByRole('button', { name: '적용' });
  }

  it('진행 중이면 다른 칸의 고치기가 닫힌다', async () => {
    await toConfirmation();

    expect(fixButton('CANDIDATE_LIMIT').disabled).toBe(true);
    expect(screen.queryByTestId('edit-session-dismiss')).toBeNull();
  });

  it('서버가 끝낸 세션이면 다시 열리고 패널에 닫기가 선다', async () => {
    await toConfirmation();
    mocked.confirmEditSession.mockRejectedValue(new ApiError(409, 'SESSION_EXPIRED'));
    mocked.readEditSession.mockResolvedValue(session({ state: 'EXPIRED' }));

    fireEvent.click(screen.getByRole('button', { name: '적용' }));

    await waitFor(() => expect(fixButton('CANDIDATE_LIMIT').disabled).toBe(false));
    expect(await screen.findByTestId('edit-session-dismiss')).toBeTruthy();
  });

  /** 다시 열린 뒤 새 세션을 시작하면 **패널은 하나**이고 잠금이 다시 선다. */
  it('끝난 세션 뒤에 새 세션을 시작하면 패널이 하나이고 다시 잠긴다', async () => {
    await toConfirmation();
    mocked.confirmEditSession.mockRejectedValue(new ApiError(409, 'SESSION_EXPIRED'));
    mocked.readEditSession.mockResolvedValue(session({ state: 'EXPIRED' }));
    fireEvent.click(screen.getByRole('button', { name: '적용' }));
    await waitFor(() => expect(fixButton('CANDIDATE_LIMIT').disabled).toBe(false));

    mocked.beginEditSession.mockResolvedValue(session({ sessionId: 'sess-2', field: 'CANDIDATE_LIMIT' }));
    fireEvent.click(fixButton('CANDIDATE_LIMIT'));

    await waitFor(() => expect(mocked.beginEditSession).toHaveBeenLastCalledWith({ field: 'CANDIDATE_LIMIT' }));
    await waitFor(() => expect(screen.queryByTestId('edit-session-dismiss')).toBeNull());
    expect(screen.getAllByTestId('edit-session')).toHaveLength(1);
    expect(fixButton('MAX_ACTIVE_BIDS').disabled).toBe(true);
  });
});

/**
 * **계정 보안 절은 CSRF 값을 쥔 뒤에만 열린다**(M17/17e-csrf-ready).
 *
 * 값은 메모리에만 있어 새로고침하면 사라지고 `GET /api/session` 이 그것을 다시 준다. 그 응답이
 * 닿기 전에도 절이 열려 있던 앞 판에서는 쓰기가 헤더 없이 나가 서버가 401 로 답했다(PR #244 의
 * `web` job 에서 탈퇴 여정이 그것을 실측했다). 여기서 재는 것은 **배선**이다 — 화면이 그 신호를
 * 절에 실제로 건네는가, 그리고 열린 **그 순간** 값이 있는가.
 *
 * `../api/client` 는 대역으로 바꾸지 않는다 — 기억한 값이 그 모듈의 전역이고, 바꾸면 등식의
 * 한쪽이 다른 그릇에서 측정된다.
 */
describe('설정 — 계정 보안 절은 값을 쥔 뒤에만 열린다', () => {
  beforeEach(() => {
    rememberCsrf(null);
  });

  afterEach(() => {
    rememberCsrf(null);
  });

  /**
   * 조작 전수 — `<a>` 는 일부러 뺀다(실패 얼굴의 로그인 길은 잠긴 동안에도 열려 있어야 하는
   * 탈출구다). 사유 전문은 `AccountSecuritySection.test.tsx` 의 같은 선택자 옆에 있다.
   */
  const CONTROL_SELECTOR = 'button, input, select, textarea, [role="button"]';

  const unlocked = (): string[] =>
    [...screen.getByTestId('settings-account-security').querySelectorAll(CONTROL_SELECTOR)]
      .filter((one) => !one.matches(':disabled'))
      /*
        표지는 **요소의 이름과 글자**다(M18/18R-3 · 계약 D-28). 앞 판은 `data-testid` 가 없는
        컨트롤을 HTML 로 직렬화해 보였는데, 그 이름이 `src` 에 서는 것 자체를 금지하는 게이트가
        섰다 — 꽂는 자리가 아니라도 예외로 등재하지 않고 표지를 바꾼다(예외 0 이 그 게이트의 꼴).
        실패 문면이 가리키는 힘은 그대로다: 어느 컨트롤인지 태그와 글자로 읽힌다.
      */
      .map((one) => one.getAttribute('data-testid') ?? `${one.tagName.toLowerCase()}:${(one.textContent ?? '').trim().slice(0, 24)}`);

  it('세션 조회가 끝나기 전에는 잠겨 있고, 열리는 순간 값을 쥐고 있다', async () => {
    let release!: (value: queries.SessionResponse) => void;
    mocked.readSession.mockReturnValue(
      new Promise<queries.SessionResponse>((done) => {
        release = done;
      }),
    );
    renderScreen();

    const section = await screen.findByTestId('settings-account-security');
    expect(section.querySelectorAll(CONTROL_SELECTOR).length).toBeGreaterThan(0);
    expect(unlocked()).toStrictEqual([]);
    expect(hasCsrf()).toBe(false);

    release({ csrf: 'csrf-value', expiresAt: '2099-01-01T00:00:00Z' });

    await waitFor(() => expect(screen.getByTestId('withdrawal-start').matches(':disabled')).toBe(false));
    // 이 자리가 재는 것은 **배선**이다 — 절이 열린 뒤에 값이 있다. 「열린 그 렌더의 순간」이라는
    // 더 센 등식은 `waitFor` 뒤라 여기서 서지 않고(그 사이의 렌더를 보지 못한다), 그것을 잠그는
    // 자리는 훅 test 의 렌더 전수 단언이다.
    expect(hasCsrf()).toBe(true);
  });

  /** 실패로 끝나도 **조용하지 않다** — 사유가 서고 절은 잠긴 채다(D-4). */
  it('세션 조회가 실패로 끝나면 사유가 서고 절은 잠긴 채다', async () => {
    mocked.readSession.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    expect(await screen.findByTestId('account-security-unavailable')).toBeTruthy();
    expect(unlocked()).toStrictEqual([]);
    expect(hasCsrf()).toBe(false);
  });

  /**
   * **D-6 — 로그인이 필요한 사람에게 새로고침을 권하지 않는다**(cr r1 MEDIUM).
   *
   * 브라우저에서 세션이 없다는 답은 401 이다(그 경로는 서버의 무인증 허용 목록 밖이라 인증
   * 필터가 끊는다). 그것이 「읽기 실패」로 읽히면 이 화면의 로그인 가드가 서지 못해 계정 보안
   * 절이 `role="alert"` 로 「새로고침하십시오」를 낸다.
   *
   * **전략 읽기는 성공시킨다** — 그쪽도 401 이면 둘째 가드가 대신 서 주고, 그러면 이 단언은
   * 401 의 뜻이 아니라 그 가드를 재게 된다.
   */
  it('세션 조회가 401 이면 로그인 얼굴로 가고 「읽지 못했다」가 뜨지 않는다', async () => {
    mocked.readSession.mockRejectedValue(new ApiError(401, 'UNAUTHENTICATED'));
    renderScreen();

    expect(await screen.findByTestId('signed-out')).toBeTruthy();
    expect(screen.queryByTestId('account-security-unavailable')).toBeNull();
    expect(screen.queryByTestId('settings-account-security')).toBeNull();
  });
});

/**
 * **기준 점수 둘이 접히고, 접어서 문제를 숨기지 않는다**(M18/18B D-5′).
 *
 * 꼴은 워크시트의 점진적 공개와 같은 관례라 그 규율도 함께 온다: 요약이 그 절의 핵심 상태를
 * 들고, 접기가 사실을 숨기면 점진적 공개가 아니라 은폐다.
 */
describe('설정 — 고급 묶음 (18B D-5′)', () => {
  it('두 칸이 접힌 묶음 안에 있고 다른 칸은 그 밖이다', async () => {
    renderScreen();

    const advanced = await screen.findByTestId('strategy-advanced');
    // **기본이 접힘**이다 — 열어 두면 「고급」이 이름값을 하지 않는다.
    expect((advanced as HTMLDetailsElement).open).toBe(false);

    for (const field of ADVANCED_STRATEGY_FIELDS) {
      expect(advanced.contains(screen.getByTestId(`strategy-row-${field}`)), field).toBe(true);
    }
    const plain = STRATEGY_FIELD_ORDER.filter(
      (field) => !(ADVANCED_STRATEGY_FIELDS as readonly string[]).includes(field),
    );
    expect(plain.length, '평평한 칸이 없으면 아래 루프가 공허하다').toBeGreaterThan(0);
    for (const field of plain) {
      expect(advanced.contains(screen.getByTestId(`strategy-row-${field}`)), field).toBe(false);
    }
  });

  /**
   * **접힌 채로도 그 사실이 「보인다」**(M18/18B D-16 · D-20).
   *
   * 두 라운드를 거친 자리다. ① 처음엔 2층 라벨의 **숨은 층**이었고(접힌 채로는 `sr-only`)
   * 단언은 `summary.textContent` 를 봤다 — 그것은 시각 은폐와 보이는 글자를 **가르지 못한다**.
   * ② 다음엔 요약 **안**의 보이는 글자였는데, `<summary>` 가 그 내용에서 이름을 계산하므로
   * 펼침 버튼 하나의 이름이 설명 문장 전체를 품었다. 이제 그 문장은 접힘 **바로 위**에 선다.
   *
   * 「보인다」는 숨김 class 의 **부재**로 재고(여기), 상자는 좁은 폭 여정이 잰다.
   */
  it('비워 둔 계정은 접힘 밖에서 그 문장을 보이는 글자로 읽는다', async () => {
    renderScreen();

    const summary = await screen.findByTestId('strategy-advanced-summary');
    const details = screen.getByTestId('strategy-advanced');
    const badge = screen.getByTestId('strategy-advanced-state');
    const why = screen.getByTestId('strategy-advanced-why');

    expect(summary.contains(badge), '상태 알약이 요약 밖으로 내려갔다').toBe(true);
    expect(badge.textContent).toContain(ADVANCED_STRATEGY_STATE_DISPLAY.ABSENT.label);
    // 그 문장은 접힘 **밖**이고(요약 안으로 되돌리는 변이가 이 자리에서 붉는다) 시각 은폐가 아니다.
    expect(details.contains(why), '그 문장을 접힘 안으로 되돌렸다').toBe(false);
    expect(why.textContent).toBe(ADVANCED_STRATEGY_STATE_DISPLAY.ABSENT.why);
    expect(why.className, '그 문장을 시각 은폐로 내렸다').not.toMatch(/\bsr-only\b/u);
    // 요약과 그 문장이 **설명 관계**로 이어져 있다.
    expect(why.id.length, 'id 가 비면 아래 등식이 공허하다').toBeGreaterThan(0);
    expect(summary.getAttribute('aria-describedby')).toBe(why.id);
  });

  /**
   * **펼침 버튼의 이름은 묶음의 이름과 상태만 든다**(D-20).
   *
   * 앞 판의 이름은 쉰 자였고 설명 문장 전체를 품었다. 더 나쁘게, 이름 계산은 보이는 간격
   * (`gap-2`)을 **넣지 않아** 상태와 그 문장이 붙어 **「전두」** 가 한 낱말로 읽혔다.
   *
   * **재는 자리**: 이 요약은 이 환경에서 질의 가능한 역할을 갖지 않는다(실측 — `group` 으로
   * 잡히는 것은 `<details>` 쪽이고 그 이름은 빈 글자다). 그래서 역할 질의의 이름 짝맞춤으로는
   * 닿지 못하고, 이름 계산 구현은 **선언된 의존이 아니다**(이행 의존이라 타입이 서지 않는다).
   *
   * 대신 그 알고리즘이 **읽는 글자**를 같은 자리에서 잰다. 이 요약에는 `aria-label` 이 없으므로
   * 이름은 자손의 글자를 이어 붙인 것이고, **붙이는 자리에 공백을 넣지 않는다** — 그 점이
   * `textContent` 와 같다. 즉 이 단언은 그 결함(붙어 읽힘)에 대해 같은 판정을 낸다. 실제
   * 브라우저·구현의 글자는 구현 보고가 한 번 재서 적는다.
   */
  it('펼침 버튼이 읽는 글자가 묶음의 이름과 상태를 떨어진 낱말로 든다', async () => {
    renderScreen();

    const summary = await screen.findByTestId('strategy-advanced-summary');
    const read = summary.textContent ?? '';
    const label = ADVANCED_STRATEGY_STATE_DISPLAY.ABSENT.label;
    const why = ADVANCED_STRATEGY_STATE_DISPLAY.ABSENT.why;

    expect(read).toContain(`${ADVANCED_STRATEGY_HEADING} ${label}`);
    // 붙어 읽히는 꼴(간격에만 기댄 앞 판)이 돌아오지 않는다.
    expect(read, '묶음의 이름과 상태가 붙어 한 낱말로 읽힌다').not.toContain(
      `${ADVANCED_STRATEGY_HEADING}${label}`,
    );
    // 설명 문장은 그 글자에 **없다** — 그것은 설명 관계로 따라온다.
    expect(why.length, '설명 문장이 비면 아래 부재가 공허하다').toBeGreaterThan(0);
    expect(read, '펼침 버튼이 읽는 글자가 설명 문장을 품었다').not.toContain(why);
  });

  /**
   * **요약 전수가 펼침 표지를 든다**(cr r2 L-3) — 모집단은 손 목록이 아니라 **수집**이다.
   * 이 화면의 요약은 D-18 이 사본을 걷기 전까지 그 표지를 재는 단언의 모집단 밖이었다.
   */
  it('이 화면의 요약 전수가 펼침 표지를 든다', async () => {
    const { container } = renderScreen();

    await screen.findByTestId('strategy-advanced-summary');
    const summaries = [...container.querySelectorAll('details > summary')];

    expect(summaries.length, '요약을 하나도 거두지 못했다').toBeGreaterThanOrEqual(1);
    expect(
      summaries
        .filter((one) => one.querySelector('[data-testid="disclosure-marker"]') === null)
        .map((one) => one.getAttribute('data-testid') ?? one.textContent),
      '표지 없는 요약이 있다',
    ).toStrictEqual([]);
  });

  /**
   * **요약 안에 포커스 가능한 자손이 0 이다**(D-16). `<summary>` 는 보조기기에 펼침 버튼으로
   * 노출되므로 그 안의 버튼은 **버튼 안의 버튼**이고, 키보드 차례에서 두 조작이 한 줄에 겹친다.
   * 알약을 2층 라벨로 되돌리는 변이가 이 자리에서 붉는다.
   */
  it('접힌 요약 안에 누를 것이 없다', async () => {
    renderScreen();

    const summary = await screen.findByTestId('strategy-advanced-summary');
    const focusable = summary.querySelectorAll('button, a[href], input, select, textarea, [tabindex]');

    expect([...focusable].map((one) => one.tagName)).toStrictEqual([]);
  });

  /** 말할 것이 없는 상태에는 그 자리가 **서지 않는다** — 빈 줄을 만들지 않는다. */
  it('두 값이 다 있으면 그 문장의 자리가 없다', async () => {
    mocked.readStrategy.mockResolvedValue(strategy({ bidNowThreshold: 0.8, reviewThreshold: 0.5 }));
    renderScreen();

    await screen.findByTestId('strategy-advanced-summary');
    expect(screen.queryByTestId('strategy-advanced-why')).toBeNull();
  });

  it('두 값이 다 있으면 요약이 입력함을 말한다', async () => {
    mocked.readStrategy.mockResolvedValue(strategy({ bidNowThreshold: 0.8, reviewThreshold: 0.5 }));
    renderScreen();

    expect((await screen.findByTestId('strategy-advanced-state')).textContent).toContain(
      ADVANCED_STRATEGY_STATE_DISPLAY.ENTERED.label,
    );
  });

  it('펼친 머리 두 줄이 보이고 사전의 문면과 같다', async () => {
    renderScreen();

    const advanced = await screen.findByTestId('strategy-advanced');
    for (const line of ADVANCED_STRATEGY_LEAD) {
      expect(advanced.textContent, line).toContain(line);
    }
  });

  /** 접힌 칸도 **고치는 길**이 있다 — 접기가 기능을 가리면 그것은 공개가 아니라 차단이다. */
  it('접힌 칸의 「고치기」가 세션을 연다', async () => {
    mocked.beginEditSession.mockResolvedValue(session());
    renderScreen();

    const row = await screen.findByTestId('strategy-row-BID_NOW_THRESHOLD');
    fireEvent.click(within(row).getByRole('button', { name: '고치기' }));

    await waitFor(() => expect(mocked.beginEditSession).toHaveBeenCalledWith({ field: 'BID_NOW_THRESHOLD' }));
  });
});
