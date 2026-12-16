// @vitest-environment jsdom
import { QueryClient, QueryClientProvider, useQuery } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApiError } from '../api/apiError';
import { suggestionsQueryKey } from '../api/queryKeys';
import * as queries from '../api/queries';
import {
  ITEM_STATE_DISPLAY,
  onboardingItemPath,
  ONBOARDING_ITEM_DISPLAY,
  ONBOARDING_ITEM_ORDER,
  ONBOARDING_ITEM_STEP,
  ONBOARDING_STEPS,
} from '../display/onboardingDisplay';
import { SUGGESTION_ORDER_DEFAULT } from '../display/noticeDisplay';
import { BUSINESS_REGISTRATION_NUMBER_TEST_ID } from '../display/profileDisplay';

import { ONBOARDING_QUERY_KEY, OnboardingBanner, OnboardingScreen } from './OnboardingScreen';

vi.mock('../api/queries');

type Checklist = queries.OnboardingChecklist;
type Profile = queries.Profile;

function checklist(overrides: Partial<Checklist> = {}): Checklist {
  return { completed: [], pending: [], awaiting: [], ...overrides };
}

/** **전부 채워진** 프로필 — 체크리스트와 어긋나게 투입해 「화면이 값을 보고 판정하는가」를 잰다. */
function filledProfile(): Profile {
  return {
    qualificationDeclared: true,
    businessTypes: ['토목공사업'],
    licensesDeclared: true,
    licenseNames: ['토목건축공사업'],
    regionTerms: ['서울'],
    tradeName: '여정 건설',
    headquartersRegion: 'SEOUL',
    naraRegistration: 'REGISTERED',
    naraRegisteredFields: ['CONSTRUCTION'],
    businessCertificateExpiresOn: '2099-01-01',
    unjudgedAxes: [],
  };
}

function emptyProfile(): Profile {
  return {
    qualificationDeclared: false,
    businessTypes: [],
    licensesDeclared: false,
    licenseNames: [],
    regionTerms: [],
    naraRegistration: 'UNANSWERED',
    naraRegisteredFields: [],
    unjudgedAxes: [],
  };
}

function emptyStrategy(): queries.StrategyReadResponse {
  return {
    revision: 7,
    focusCategories: [],
    focusRegionTerms: [],
    excludeRegionTerms: [],
    requiredKeywordTerms: [],
    excludeKeywordTerms: [],
  };
}

/** 막 연 편집 세션 — 서버가 준 모양 그대로이고 state 만 바꿔 쓴다. */
function openSession(field: NonNullable<queries.EditSessionResponse['field']>): queries.EditSessionResponse {
  return {
    sessionId: 'sess-1',
    state: 'WAITING_FOR_VALUE',
    sessionVersion: 1,
    expiresAt: '2099-01-01T00:00:00Z',
    field,
  };
}

/** 단계가 잠겼는가 — `disabled` 가 아니라 `aria-disabled` 다(포커스를 남긴다, CR r3 L-6). */
function stepLocked(step: string): boolean {
  return screen.getByTestId(`onboarding-step-${step}`).getAttribute('aria-disabled') === 'true';
}

function renderScreen(entry = '/start') {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const router = createMemoryRouter(
    [
      { path: '/start', element: <OnboardingScreen /> },
      { path: '/', element: <p>오늘의 공고 자리</p> },
    ],
    { initialEntries: [entry] },
  );
  /*
    **질의 캐시를 함께 돌려준다** — 「미리보기가 **어느 칸**을 읽는가」는 화면의 문면으로는 보이지
    않는다(계약 D-16 · verifier V-4 의 변이 M9). 그 칸을 바꿔도 부르는 인자는 그대로라, 캐시의
    키를 직접 보지 않으면 그 변이가 초록이다.
  */
  return { client, ...render(
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  ) };
}

const mocked = vi.mocked(queries);

/** 제안 목록의 계산 시각(M17/17C) — 계약이 required 로 선언한 헤더라 모든 mock 이 싣는다. */
const COMPUTED_AT = '2026-12-04T01:00:00Z';

beforeEach(() => {
  vi.resetAllMocks();
  mocked.readSession.mockResolvedValue({ csrf: 'csrf-value', expiresAt: '2099-01-01T00:00:00Z' });
  mocked.readProfile.mockResolvedValue(emptyProfile());
  mocked.listConstructionCapacities.mockResolvedValue([]);
  mocked.readStrategy.mockResolvedValue(emptyStrategy());
  mocked.readOnboardingChecklist.mockResolvedValue(checklist({ pending: [...ONBOARDING_ITEM_ORDER] }));
  // 레일의 미리보기(M14/14B) — 기본은 **감시 조건이 없는** 계정이다(절을 아직 안 채웠으므로).
  mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [], total: 0, resultState: 'WATCH_NOT_CONFIGURED' });
});

afterEach(() => {
  cleanup();
});

describe('시작하기 — 항목의 상태는 서버 판정에서만 온다', () => {
  /**
   * **우회 1 의 자리**(D-7E2b-1): 프로필이 전부 채워져 있어도 체크리스트가 미완이라고 하면
   * 미완이다. 화면이 프로필·전략 값을 보고 완료를 추론하면 이 단언이 깨진다.
   */
  it('프로필이 채워져 있어도 체크리스트가 미완이면 미완이다', async () => {
    mocked.readProfile.mockResolvedValue(filledProfile());
    mocked.readOnboardingChecklist.mockResolvedValue(checklist({ pending: [...ONBOARDING_ITEM_ORDER] }));
    renderScreen();

    for (const item of ONBOARDING_ITEM_ORDER) {
      expect((await screen.findByTestId(`onboarding-state-${item}`)).textContent, item).toContain(
        ITEM_STATE_DISPLAY.PENDING.label,
      );
    }
  });

  /**
   * 같은 축의 반대쪽 — 프로필·전략이 **둘 다 비어** 있어도 서버가 완료라고 하면 완료다.
   *
   * **배지 여덟을 전부 센다**(v r1 M-1): 앞 판은 `TRADE_NAME` 하나만 단언해서, 「비어 있는 값을
   * 보고 그 항목만 미완으로 그린다」는 변이 둘이 지나갔다 — 프로필 축(나라장터 미응답 →
   * `NARA_READINESS` 미완)과 전략 축(관심 업종 빈 배열 → `WATCH_CONDITIONS` 미완) 각각. 어느
   * 항목이 추론으로 넘어갈지는 미리 알 수 없으므로 전수로 센다.
   */
  it('프로필·전략이 비어 있어도 체크리스트가 완료라면 여덟 배지가 전부 완료다', async () => {
    mocked.readProfile.mockResolvedValue(emptyProfile());
    mocked.readOnboardingChecklist.mockResolvedValue(checklist({ completed: [...ONBOARDING_ITEM_ORDER] }));
    renderScreen();

    for (const item of ONBOARDING_ITEM_ORDER) {
      expect((await screen.findByTestId(`onboarding-state-${item}`)).textContent, item).toContain(
        ITEM_STATE_DISPLAY.COMPLETED.label,
      );
    }
  });

  /**
   * **전략 축의 반대 방향**(v r1 M-1). 위 둘은 프로필을 어긋나게 투입했고, 전략 mock 은 늘 비어
   * 있었다 — 그래서 「전략 값을 보고 그 항목을 완료로 그린다」는 자리가 비어 있었다. 전략을 채운
   * 채 체크리스트가 미완이라고 하면 **미완**이다.
   */
  it('전략이 채워져 있어도 체크리스트가 미완이면 미완이다', async () => {
    mocked.readStrategy.mockResolvedValue({
      revision: 7,
      focusCategories: ['토목'],
      focusRegionTerms: [],
      excludeRegionTerms: [],
      requiredKeywordTerms: [],
      excludeKeywordTerms: [],
      minBudgetWon: 100_000_000,
      maxBudgetWon: 900_000_000,
    });
    mocked.readProfile.mockResolvedValue(filledProfile());
    mocked.readOnboardingChecklist.mockResolvedValue(checklist({ pending: [...ONBOARDING_ITEM_ORDER] }));
    renderScreen();

    for (const item of ONBOARDING_ITEM_ORDER) {
      expect((await screen.findByTestId(`onboarding-state-${item}`)).textContent, item).toContain(
        ITEM_STATE_DISPLAY.PENDING.label,
      );
    }
  });

  it('선행 대기는 그 사실과 선행 항목의 이름을 함께 낸다', async () => {
    mocked.readOnboardingChecklist.mockResolvedValue(
      checklist({
        pending: ['TRADE_NAME'],
        awaiting: [{ item: 'CONSTRUCTION_CAPACITY', prerequisite: 'NARA_READINESS' }],
      }),
    );
    renderScreen();

    expect((await screen.findByTestId('onboarding-state-CONSTRUCTION_CAPACITY')).textContent).toContain(
      ITEM_STATE_DISPLAY.AWAITING.label,
    );
    expect((await screen.findByTestId('onboarding-prerequisite-CONSTRUCTION_CAPACITY')).textContent).toContain(
      ONBOARDING_ITEM_DISPLAY.NARA_READINESS.label,
    );
  });

  /** 「해당 없음」은 **세 목록의 여집합**이다 — 미완으로 접으면 끝나지 않는 항목이 생긴다. */
  it('세 목록 어디에도 없는 항목은 해당 없음이다', async () => {
    mocked.readOnboardingChecklist.mockResolvedValue(checklist({ pending: ['TRADE_NAME'] }));
    renderScreen();

    expect((await screen.findByTestId('onboarding-state-CONSTRUCTION_CAPACITY')).textContent).toContain(
      ITEM_STATE_DISPLAY.NOT_APPLICABLE.label,
    );
  });

  /**
   * **항목마다 「채우면 무엇이 달라지는가」가 보인다**(M18/18B D-1′).
   *
   * 두 축을 함께 잰다. 글자만 재면 같은 글자를 다시 `sr-only` 로 내려도 초록이고(사후 리뷰 H-9 가
   * 잡은 부류다), 구조만 재면 사전과 갈린 글자가 지나간다. 기대 글자는 **사전에서 뽑는다** —
   * 손으로 적으면 실측값을 손으로 옮기는 그 부류가 된다.
   */
  it('항목 전수의 설명이 보이고 사전의 문면과 같다', async () => {
    mocked.readOnboardingChecklist.mockResolvedValue(checklist({ pending: [...ONBOARDING_ITEM_ORDER] }));
    renderScreen();

    for (const item of ONBOARDING_ITEM_ORDER) {
      const why = await screen.findByTestId(`onboarding-why-${item}`);
      expect(why.textContent, item).toBe(ONBOARDING_ITEM_DISPLAY[item].why);
      expect(why.className, `${item}: 설명을 시각 은폐로 내렸다`).not.toMatch(/\bsr-only\b/u);
    }
  });

  it('진행률의 분모에 선행 대기가 들지 않는다', async () => {
    mocked.readOnboardingChecklist.mockResolvedValue(
      checklist({
        completed: ['TRADE_NAME'],
        pending: ['BUSINESS_TYPES'],
        awaiting: [{ item: 'CONSTRUCTION_CAPACITY', prerequisite: 'NARA_READINESS' }],
      }),
    );
    renderScreen();

    const progress = await screen.findByTestId('onboarding-progress');
    expect(progress.textContent).toContain('1 / 2');
    expect(progress.textContent).not.toContain('/ 3');
  });
});

describe('시작하기 — 쓰기 뒤에는 다시 읽는다', () => {
  /** **우회 2**(D-7E2b-1): 쓰기 200 을 낙관적 완료로 쓰지 않는다. */
  it('쓰기가 성공해도 체크리스트가 미완이라고 하면 미완이다', async () => {
    mocked.replaceBusinessDetails.mockResolvedValue(emptyProfile());
    renderScreen();

    await screen.findByLabelText('상호');
    fireEvent.click(screen.getByRole('button', { name: '사업 정보 저장' }));

    await waitFor(() => expect(mocked.replaceBusinessDetails).toHaveBeenCalled());
    await waitFor(() => expect(mocked.readOnboardingChecklist.mock.calls.length).toBeGreaterThan(1));
    expect((await screen.findByTestId('onboarding-state-TRADE_NAME')).textContent).toContain(
      ITEM_STATE_DISPLAY.PENDING.label,
    );
  });

  it('다시 읽은 체크리스트가 완료라고 하면 그때 완료가 된다', async () => {
    mocked.replaceBusinessDetails.mockResolvedValue(filledProfile());
    mocked.readOnboardingChecklist
      .mockResolvedValueOnce(checklist({ pending: [...ONBOARDING_ITEM_ORDER] }))
      .mockResolvedValue(
        checklist({
          completed: ['TRADE_NAME', 'NARA_READINESS', 'HEADQUARTERS_REGION'],
          pending: ['BUSINESS_TYPES', 'LICENSES', 'CONSTRUCTION_CAPACITY', 'BUDGET_RANGE', 'WATCH_CONDITIONS'],
        }),
      );
    renderScreen();

    await screen.findByLabelText('상호');
    fireEvent.click(screen.getByRole('button', { name: '사업 정보 저장' }));

    await waitFor(() =>
      expect(screen.getByTestId('onboarding-state-TRADE_NAME').textContent).toContain(
        ITEM_STATE_DISPLAY.COMPLETED.label,
      ),
    );
  });
});

describe('시작하기 — 단계는 쓰기 단위다', () => {
  /** D-7E2b-7 — 같은 절을 세 번 덮어쓰지 않도록 항목 셋이 **한 폼** 뒤에 선다. */
  it('사업 정보 단계 하나가 상호·소재지·나라장터 준비를 함께 든다', async () => {
    renderScreen();

    expect(await screen.findByLabelText('상호')).toBeTruthy();
    expect(screen.getByLabelText('본사 소재지')).toBeTruthy();
    expect(screen.getByLabelText('나라장터 준비')).toBeTruthy();
    expect(screen.getAllByRole('button', { name: '사업 정보 저장' }).length).toBe(1);
  });

  it('첫 단계는 미완 항목이 있는 첫 단계다', async () => {
    mocked.readOnboardingChecklist.mockResolvedValue(
      checklist({
        completed: ['TRADE_NAME', 'NARA_READINESS', 'HEADQUARTERS_REGION', 'BUSINESS_TYPES', 'LICENSES'],
        pending: ['BUDGET_RANGE'],
      }),
    );
    renderScreen();

    // 금액대 단계가 서 있다 — 전략은 **편집 세션**으로만 바뀐다(계약에 직접 쓰는 길이 없다).
    // 커널의 `BUDGET_RANGE` 는 **최소·최대 가운데 하나 이상**이라 그 단계가 **둘 다** 세워야
    // 운영자가 어느 쪽으로든 채울 수 있다(CR r1 OQ — 앞 판은 최소만 단언했다).
    expect(await screen.findByTestId('strategy-row-MIN_BUDGET')).toBeTruthy();
    expect(screen.getByTestId('strategy-row-MAX_BUDGET')).toBeTruthy();
    expect(screen.queryByLabelText('상호')).toBeNull();
  });

  it('단계를 골라 옮길 수 있고 그 단계의 폼만 선다', async () => {
    renderScreen();

    fireEvent.click(await screen.findByTestId('onboarding-step-WATCH'));

    expect(await screen.findByTestId('strategy-row-FOCUS_CATEGORY')).toBeTruthy();
    expect(screen.queryByLabelText('상호')).toBeNull();
  });

  /** 설정 화면과 **같은 컴포넌트**다 — 같은 필드를 두 폼이 따로 저장하지 않는다(D-7E2b-8). */
  it('전략 단계의 쓰기는 편집 세션을 지난다', async () => {
    mocked.beginEditSession.mockResolvedValue({
      sessionId: 'sess-1',
      state: 'WAITING_FOR_VALUE',
      sessionVersion: 1,
      expiresAt: '2099-01-01T00:00:00Z',
      field: 'FOCUS_CATEGORY',
    });
    renderScreen();

    fireEvent.click(await screen.findByTestId('onboarding-step-WATCH'));
    const row = await screen.findByTestId('strategy-row-FOCUS_CATEGORY');
    fireEvent.click(within(row).getByRole('button', { name: '고치기' }));

    await waitFor(() => expect(mocked.beginEditSession).toHaveBeenCalledWith({ field: 'FOCUS_CATEGORY' }));
    expect(await screen.findByTestId('edit-session')).toBeTruthy();
  });
});

describe('시작하기 — 다음 행동 하나', () => {
  /** D-7E2b-4 — 미완 0 이면 화면 B 로 가는 행동 하나다. */
  it('미완이 0 이면 오늘의 공고로 가는 행동 하나가 뜬다', async () => {
    mocked.readOnboardingChecklist.mockResolvedValue(checklist({ completed: [...ONBOARDING_ITEM_ORDER] }));
    renderScreen();

    const done = await screen.findByTestId('onboarding-complete');
    expect(within(done).getByRole('link').getAttribute('href')).toBe('/');
  });

  it('선행 대기만 남아도 미완이 0 이면 그 행동이 뜬다 — 선행 대기는 막지 않는다', async () => {
    mocked.readOnboardingChecklist.mockResolvedValue(
      checklist({
        completed: ['TRADE_NAME'],
        awaiting: [{ item: 'CONSTRUCTION_CAPACITY', prerequisite: 'NARA_READINESS' }],
      }),
    );
    renderScreen();

    expect(await screen.findByTestId('onboarding-complete')).toBeTruthy();
  });

  it('미완이 있으면 그 행동이 없다', async () => {
    renderScreen();

    await screen.findByTestId('onboarding-progress');
    expect(screen.queryByTestId('onboarding-complete')).toBeNull();
  });
});

describe('시작하기 — 세 얼굴과 범위 밖 자리', () => {
  /** **우회 8** — 읽기 실패를 빈 체크리스트로 접으면 「전부 완료」로 보인다. */
  it('읽기가 실패하면 오류 얼굴이고 완료 행동이 없다', async () => {
    mocked.readOnboardingChecklist.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    expect(await screen.findByTestId('onboarding-error')).toBeTruthy();
    expect(screen.queryByTestId('onboarding-complete')).toBeNull();
    expect(screen.queryByTestId('onboarding-progress')).toBeNull();
  });

  it('읽기가 401 이면 로그인 길을 낸다', async () => {
    mocked.readOnboardingChecklist.mockRejectedValue(new ApiError(401, 'UNAUTHENTICATED'));
    renderScreen();

    expect(await screen.findByTestId('signed-out')).toBeTruthy();
  });

  /**
   * D-7E2b-3 — 빈 자리 + 「준비 중」뿐이다. 입력칸·버튼을 만들지 않는다.
   *
   * **M14/14B 로 자리가 셋으로 갈렸다**(팀장 판정 ①): 준비 중인 셋이 와이어프레임의 번호 절
   * 1 · 4 · 5 가 되어 쓰기 절 사이에 끼었으므로, 그 셋을 함께 담는 한 상자가 더는 없다. 주장은
   * 그대로이고 **재는 자리가 절마다**로 좁아졌다 — 한 상자로 재던 앞 판보다 센 단언이다(그때는
   * 셋 가운데 하나에 버튼이 생겨도 다른 둘이 그 상자를 비워 주면 지나갔다).
   */
  const NOT_READY_SECTIONS = [{ id: 'channels', label: '알림 받는 곳' }] as const;

  /**
   * 적을 칸이 없는 절 전수 — 준비 중 하나와, **준비 중이 아닌** 둘(미리보기 · 사업자번호)이다.
   *
   * **M15/15C 로 사업자번호가 그 둘 쪽으로 옮겼다**: 적을 자리가 생겼고(사업 정보 폼), 이 절은
   * 「적었는가」만 말한다. 적을 칸이 **이 절에** 없다는 사실은 그대로라 여기 남는다.
   */
  const STEPLESS_SECTIONS = [
    ...NOT_READY_SECTIONS,
    { id: 'nts', label: '사업자번호' },
    { id: 'preview', label: '지금 맞는 공고 미리보기' },
  ] as const;

  it.each(STEPLESS_SECTIONS)('$label 절은 빈 자리뿐이다 — 입력칸도 버튼도 없다', async ({ id, label }) => {
    renderScreen();

    const section = await screen.findByTestId(`onboarding-section-${id}`);
    expect(section.textContent).toContain(label);
    expect(within(section).queryAllByRole('textbox')).toStrictEqual([]);
    expect(within(section).queryAllByRole('button')).toStrictEqual([]);
    // **링크도 걸음이다**(v L1 실측: 버튼만 보던 앞 판은 심은 링크를 지나보냈다). 적을 칸이 없는
    // 절에서 어디론가 보내는 자리는 그 자체로 가짜 걸음이다.
    expect(within(section).queryAllByRole('link')).toStrictEqual([]);
  });

  it.each(NOT_READY_SECTIONS)('$label 절은 「준비 중」이라고 말한다', async ({ id }) => {
    renderScreen();

    const section = await screen.findByTestId(`onboarding-section-${id}`);

    expect(within(section).getByTestId(`onboarding-section-state-${id}`).textContent).toBe('준비 중');
  });

  /**
   * L-4 — **예외 testId 의 유일성을 둘째 화면에서도 잰다.** 같은 사업 정보 카드가 시작하기 2 절
   * 에도 서는데 앞 판의 유일성 단언은 설정 화면에만 있었다 — 여기 하나가 더 생기면 누출 게이트의
   * 예외가 거기서 넓어지고 설정 쪽 test 는 초록으로 남는다. (여정 쪽은 술어 자신이 면제 노드
   * 수를 세므로 그 축도 함께 닫힌다.)
   */
  it('사업자번호 입력칸은 시작하기에서도 하나뿐이다', async () => {
    renderScreen();
    fireEvent.click(await screen.findByTestId('onboarding-step-BUSINESS_DETAILS'));

    await screen.findByTestId(BUSINESS_REGISTRATION_NUMBER_TEST_ID);
    expect(screen.queryAllByTestId(BUSINESS_REGISTRATION_NUMBER_TEST_ID)).toHaveLength(1);
  });

  /**
   * M15/15C — 사업자번호 절은 **「준비 중」이 아니라 상태**를 말한다. 「비워 둠」이 미완으로
   * 읽히지 않게 그 알약이 선택임을 함께 적고, **적은 값은 이 절에 서지 않는다**(누출 게이트의
   * 예외는 설정 입력칸 하나다 — 이 절이 둘째 예외가 되지 않는 것을 여기서 잰다).
   */
  it.each([
    { stored: null, pill: '비워 둠(선택)' },
    { stored: '1234567890', pill: '입력함' },
  ])('사업자번호 절은 $pill 이라고 말하고 번호를 보이지 않는다', async ({ stored, pill }) => {
    mocked.readProfile.mockResolvedValue({ ...emptyProfile(), businessRegistrationNumber: stored ?? undefined });
    renderScreen();

    // 알약은 **프로필을 읽은 뒤** 선다 — 절만 기다리면 값이 오기 전의 트리를 본다.
    expect((await screen.findByTestId('onboarding-section-state-nts')).textContent).toBe(pill);

    const section = screen.getByTestId('onboarding-section-nts');
    expect(section.textContent).not.toContain('준비 중');
    expect(section.textContent).not.toContain('1234567890');
    expect(section.textContent).not.toContain('123-45-67890');
  });

  /**
   * **미리보기는 준비 중이 아니다.** 적을 칸이 없을 뿐이고 미리보기 자체는 곁에서 돌고 있다 —
   * 거기에 「준비 중」을 달면 화면이 **있는 기능을 없다고** 말한다. 쓰기 칸의 부재와 기능의
   * 부재가 한 술어로 접히지 않는 것을 여기서 잰다.
   */
  it('미리보기 절에는 준비 중 알약이 없다 — 곁에서 돌고 있는 기능이다', async () => {
    renderScreen();

    const section = await screen.findByTestId('onboarding-section-preview');

    expect(within(section).queryByTestId('onboarding-section-state-preview')).toBeNull();
    expect(section.textContent, '없는 기능이라고 말했다').not.toContain('준비 중');
    expect(await screen.findByTestId('onboarding-preview')).toBeTruthy();
  });

  /**
   * M13/13A — **내부 용어를 걷은 자리**다. 금지 꼴 게이트는 개발 코드를 잡지만 「계약」·「API」
   * 같은 내부 용어는 열거할 수 없어(그 판단은 사람의 것이다) 고친 자리만 축어로 잠근다.
   */
  it.each(STEPLESS_SECTIONS)('$label 절의 사유 문면에 내부 용어가 돌아오지 않는다', async ({ id }) => {
    renderScreen();

    const section = await screen.findByTestId(`onboarding-section-${id}`);
    const text = section.textContent ?? '';
    expect(text.trim()).not.toBe('');
    for (const term of ['계약에', 'API']) {
      expect(text).not.toContain(term);
    }
    /**
     * **자리를 가리키는 말을 쓰지 않는다**(M14/14F · cr D10). 「곁의 미리보기」는 390px 에서
     * 거짓이다 — `TwoColumn` 이 레일을 본문 **뒤**로 내리므로 그 폭에서 미리보기는 곁이 아니다.
     * 입찰함은 같은 계열을 이미 알고 비껴갔다(그 화면의 주석이 그 사실을 적는다).
     */
    expect(text, '폭에 따라 거짓이 되는 자리 말이 남았다').not.toMatch(/곁의|왼쪽|오른쪽|위 카드/u);
  });

  /**
   * 체크리스트는 읽혔는데 **프로필만 401** 이면 앞 판은 단계 본문이 말 없이 비었다(CR r1 LOW).
   * 화면 머리의 401 분기는 체크리스트 오류만 보기 때문이다 — 그 자리에 로그인 길을 낸다.
   */
  it('프로필만 401 이면 단계 본문이 말 없이 비지 않고 로그인 길을 낸다', async () => {
    mocked.readProfile.mockRejectedValue(new ApiError(401, 'UNAUTHENTICATED'));
    renderScreen();

    await screen.findByTestId('signed-out');
    const body = screen.getByTestId('onboarding-step-body');
    expect(within(body).getByTestId('signed-out')).toBeTruthy();
    // 체크리스트는 읽혔으므로 목록·진행률은 그대로 선다(전부를 로그인 얼굴로 덮지 않는다).
    expect(screen.getByTestId('onboarding-progress')).toBeTruthy();
  });
});

/**
 * 홈의 진입 배너(D-7E2b-4) — **서버 `pending` 이 비어 있지 않을 때만** 뜬다.
 *
 * 앞 판은 이 술어의 **음성 쪽을 세는 자리가 없었다**(v r1 M-2 · CR r1 MEDIUM): 여정은 미완이
 * 있는 상태에서만 배너를 보았고, 홈 화면 test 는 자동 mock 이 `undefined` 를 내 배너가 아예
 * 렌더되지 않았다. 「조건을 지우고 항상 띄운다」가 전건을 초록으로 지났다.
 */
describe('홈 진입 배너 — 없는 사실을 지어내지 않는다', () => {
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

describe('시작하기 — 마법사의 걸음', () => {
  /**
   * 저장 뒤의 걸음은 **현재 단계 뒤의 첫 미완**이다(CR r1·r2 LOW). r1 은 `picked` 를 놓지 않아
   * 그 자리에 머물렀고, 그 다음 판은 **늘 첫 미완**으로 가서 뒷단계에서 저장하면 앞쪽으로
   * 끌려갔다. 여기서는 **앞에도 뒤에도 미완이 있는** 입력으로 그 둘을 가른다.
   */
  it('뒷단계에서 저장하면 앞으로 끌려가지 않고 그 뒤의 첫 미완으로 간다', async () => {
    mocked.replaceQualificationFacts.mockResolvedValue(emptyProfile());
    mocked.readOnboardingChecklist
      .mockResolvedValueOnce(checklist({ pending: [...ONBOARDING_ITEM_ORDER] }))
      .mockResolvedValue(
        checklist({
          completed: ['BUSINESS_TYPES', 'LICENSES'],
          // 앞(사업 정보)에도 뒤(금액대)에도 미완이 있다 — 「첫 미완」이면 앞으로 간다.
          pending: ['TRADE_NAME', 'NARA_READINESS', 'HEADQUARTERS_REGION', 'BUDGET_RANGE'],
        }),
      );
    renderScreen();

    fireEvent.click(await screen.findByTestId('onboarding-step-QUALIFICATION_FACTS'));
    await screen.findByLabelText('업종(쉼표)', { exact: true });
    fireEvent.click(screen.getByRole('button', { name: '자격 사실 저장' }));

    expect(await screen.findByTestId('strategy-row-MIN_BUDGET')).toBeTruthy();
    expect(screen.queryByLabelText('상호')).toBeNull();
  });

  it('뒤에 미완이 없으면 앞의 첫 미완으로 돌아온다', async () => {
    mocked.replaceQualificationFacts.mockResolvedValue(emptyProfile());
    mocked.readOnboardingChecklist
      .mockResolvedValueOnce(checklist({ pending: [...ONBOARDING_ITEM_ORDER] }))
      .mockResolvedValue(
        checklist({
          completed: ['BUSINESS_TYPES', 'LICENSES', 'CONSTRUCTION_CAPACITY', 'BUDGET_RANGE', 'WATCH_CONDITIONS'],
          pending: ['TRADE_NAME', 'NARA_READINESS', 'HEADQUARTERS_REGION'],
        }),
      );
    renderScreen();

    fireEvent.click(await screen.findByTestId('onboarding-step-QUALIFICATION_FACTS'));
    await screen.findByLabelText('업종(쉼표)', { exact: true });
    fireEvent.click(screen.getByRole('button', { name: '자격 사실 저장' }));

    expect(await screen.findByLabelText('상호')).toBeTruthy();
  });

  /**
   * **열린 편집 세션을 조용히 버리지 않는다**(v r1 L-1). 설정 화면에는 없던 길이다 — 거기서는
   * 화면을 떠나야 생기던 일이 마법사에서는 버튼 한 번으로 생긴다.
   */
  it('편집 세션이 열려 있는 동안에는 단계를 옮길 수 없다', async () => {
    mocked.beginEditSession.mockResolvedValue({
      sessionId: 'sess-1',
      state: 'WAITING_FOR_VALUE',
      sessionVersion: 1,
      expiresAt: '2099-01-01T00:00:00Z',
      field: 'FOCUS_CATEGORY',
    });
    mocked.cancelEditSession.mockResolvedValue({
      sessionId: 'sess-1',
      state: 'CANCELLED',
      sessionVersion: 2,
      expiresAt: '2099-01-01T00:00:00Z',
    });
    renderScreen();

    fireEvent.click(await screen.findByTestId('onboarding-step-WATCH'));
    const row = await screen.findByTestId('strategy-row-FOCUS_CATEGORY');
    fireEvent.click(within(row).getByRole('button', { name: '고치기' }));
    await screen.findByTestId('edit-session');

    await waitFor(() => expect(stepLocked('BUSINESS_DETAILS')).toBe(true));
    // 잠긴 동안 **눌러도 옮겨지지 않는다** — `aria-disabled` 는 포커스만 남기고 누름은 무시한다.
    fireEvent.click(screen.getByTestId('onboarding-step-BUSINESS_DETAILS'));
    expect(screen.queryByLabelText('상호')).toBeNull();

    // 그만두면 다시 옮길 수 있다 — 막혀서 갇히는 자리가 없다.
    fireEvent.click(screen.getByRole('button', { name: '그만두기' }));
    await waitFor(() => expect(stepLocked('BUSINESS_DETAILS')).toBe(false));
  });

  /** §6.5 — 저장 뒤 바뀌는 진행률이 보조기술에 알려진다(CR r1 LOW). */
  it('진행률이 live region 이고 단계 버튼이 본문을 가리킨다', async () => {
    renderScreen();

    expect((await screen.findByTestId('onboarding-progress')).getAttribute('aria-live')).toBe('polite');
    expect(screen.getByTestId('onboarding-step-WATCH').getAttribute('aria-controls')).toBe('onboarding-step-body');
  });

  /**
   * 잠긴 탐색의 **사유가 보조기술에 닿는다**(CR r2 LOW): `disabled` 버튼은 탭 순서에서 빠지고
   * `title` 은 읽히지 않는다.
   */
  it('단계가 잠기면 그 사유가 문단으로 서고 버튼이 그것을 가리킨다', async () => {
    mocked.beginEditSession.mockResolvedValue(openSession('FOCUS_CATEGORY'));
    renderScreen();

    await screen.findByTestId('onboarding-step-WATCH');
    // live region 은 **비어 있는 채 먼저 서 있다** — 내용째 삽입되는 노드는 낭독이 갈린다(CR r3 L-6).
    expect(screen.getByTestId('onboarding-step-lock').textContent).toBe('');

    fireEvent.click(screen.getByTestId('onboarding-step-WATCH'));
    const row = await screen.findByTestId('strategy-row-FOCUS_CATEGORY');
    fireEvent.click(within(row).getByRole('button', { name: '고치기' }));
    await screen.findByTestId('edit-session');

    const reason = await screen.findByTestId('onboarding-step-lock');
    expect(reason.textContent).toContain('편집을 마치거나 그만두면');
    expect(screen.getByTestId('onboarding-step-BUSINESS_DETAILS').getAttribute('aria-describedby')).toBe(reason.id);
  });

  /**
   * **잠금을 색만으로 말하지 않는다**(M18/18R-3 · 계약 D-7 ⓑ).
   *
   * 앞 판의 유일한 보이는 표지는 **불투명도 절반**이었다 — 그것은 색의 축이고, 그 꼴은 글자를
   * 본문 대비 하한 아래로 끌어내렸다(18B 의 등식: 두 판 네 색 쌍 전부 미달). 불투명도를 걷고
   * 면·글자색을 열린 단계와 같게 두었으므로 **보이는 표지는 그림 하나**다.
   *
   * 두 방향을 함께 잰다 — 잠긴 동안 **전수에 있고** 잠기지 않았을 때 **하나도 없다**. 한쪽만
   * 재면 「늘 그려 두는」 변경도 초록이고, 그러면 그림이 잠금을 말하지 않는다.
   *
   * 수를 손으로 적지 않는다: **그 화면에서 센 단계 버튼 수**와 등식으로 둔다.
   */
  it('잠긴 동안 단계 버튼 전수에 자물쇠 표지가 서고 잠기지 않았으면 하나도 없다', async () => {
    mocked.beginEditSession.mockResolvedValue(openSession('FOCUS_CATEGORY'));
    // 끝에서 **잠금을 푼다** — 풀린 뒤에도 표지가 남는 꼴을 보려면 그 취소가 서버에서 끝나야 한다.
    mocked.cancelEditSession.mockResolvedValue({
      sessionId: 'sess-1',
      state: 'CANCELLED',
      sessionVersion: 2,
      expiresAt: '2099-01-01T00:00:00Z',
    });
    renderScreen();

    await screen.findByTestId('onboarding-step-WATCH');
    const stepButtons = () => [...document.querySelectorAll('button[data-testid^="onboarding-step-"]')];
    const marks = () => [...document.querySelectorAll('[data-testid^="onboarding-step-lock-mark-"]')];

    // **비공허가 비교 앞에 선다** — 버튼이 없으면 아래 등식 둘이 공집합 위에서 참이다.
    expect(stepButtons().length, '단계 버튼이 없다').toBeGreaterThan(0);
    expect(marks().length, '잠기지 않았는데 표지가 있다').toBe(0);

    fireEvent.click(screen.getByTestId('onboarding-step-WATCH'));
    const row = await screen.findByTestId('strategy-row-FOCUS_CATEGORY');
    fireEvent.click(within(row).getByRole('button', { name: '고치기' }));
    await screen.findByTestId('edit-session');

    await waitFor(() => expect(stepLocked('BUSINESS_DETAILS')).toBe(true));
    // 표지가 **버튼마다 하나** — 버튼 **안**에 있는지까지 본다(묶음 밖에 한 번 그리는 꼴을 막는다).
    expect(marks().length, '잠긴 단계 버튼 수와 표지 수가 다르다').toBe(stepButtons().length);
    for (const button of stepButtons()) {
      expect(
        button.querySelectorAll('[data-testid^="onboarding-step-lock-mark-"]').length,
        `${button.getAttribute('data-testid')} 안의 표지 수`,
      ).toBe(1);
    }
    /*
      **보조기기에는 숨긴다** — 상태는 `aria-disabled` 가, 까닭은 사유 문단이 말한다. 트리에 두면
      같은 사실이 세 번 읽히고 버튼의 접근 가능 이름이 단계 이름에서 달라진다.
    */
    for (const mark of marks()) {
      expect(mark.getAttribute('aria-hidden'), '표지가 접근성 트리에 남았다').toBe('true');
    }

    fireEvent.click(screen.getByRole('button', { name: '그만두기' }));
    await waitFor(() => expect(stepLocked('BUSINESS_DETAILS')).toBe(false));
    expect(marks().length, '잠금이 풀렸는데 표지가 남았다').toBe(0);
  });

  /**
   * 단계가 **사라질 때** 잠금이 풀리는지(v r2 L-1)와 전략 401 의 로그인 길(v r2 L-2)을 한 입력에서
   * 센다: 값 전송이 500 이면 그 실패가 전략을 다시 읽게 하고, 그 읽기가 401 이면 단계 본문이
   * 교체되면서 전략 단계가 언마운트된다.
   */
  it('전략 질의가 401 이면 로그인 길을 내고 사라진 단계가 잠금을 풀어 준다', async () => {
    mocked.beginEditSession.mockResolvedValue(openSession('FOCUS_CATEGORY'));
    mocked.provideEditSessionValue.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    mocked.readStrategy
      .mockResolvedValueOnce(emptyStrategy())
      .mockRejectedValue(new ApiError(401, 'UNAUTHENTICATED'));
    renderScreen();

    fireEvent.click(await screen.findByTestId('onboarding-step-WATCH'));
    const row = await screen.findByTestId('strategy-row-FOCUS_CATEGORY');
    fireEvent.click(within(row).getByRole('button', { name: '고치기' }));
    await screen.findByTestId('edit-session');
    await waitFor(() => expect(stepLocked('BUDGET')).toBe(true));

    fireEvent.click(screen.getByRole('button', { name: '값 보내기' }));

    const body = await screen.findByTestId('onboarding-step-body');
    await waitFor(() => expect(within(body).queryByTestId('signed-out')).not.toBeNull());
    await waitFor(() => expect(stepLocked('BUDGET')).toBe(false));
  });
});

/**
 * **서버가 끝낸 세션이 마법사를 가두지 않는다**(CR·v r2 MEDIUM — r2 의 단계 잠금이 들여온 회귀).
 *
 * 세션이 서버에서 끝나면 그 뒤 **모든 명령이 409** 라 `onSuccess` 가 오지 않고, 409 재조회는
 * `open` 을 살린 채 state 만 종말로 바꾼다. 「열린 세션」으로 잠그면 패널에 버튼이 0 이고 단계
 * 버튼도 `disabled` 라 화면 안에 나갈 길이 없다.
 */
describe('시작하기 — 끝난 세션에서 빠져나갈 길', () => {
  async function openAndExpire(readBack: queries.EditSessionResponse | Error) {
    mocked.beginEditSession.mockResolvedValue(openSession('MIN_BUDGET'));
    mocked.confirmEditSession.mockRejectedValue(new ApiError(409, 'SESSION_EXPIRED'));
    mocked.provideEditSessionValue.mockResolvedValue({
      ...openSession('MIN_BUDGET'),
      state: 'WAITING_FOR_CONFIRMATION',
    });
    if (readBack instanceof Error) {
      mocked.readEditSession.mockRejectedValue(readBack);
    } else {
      mocked.readEditSession.mockResolvedValue(readBack);
    }
    mocked.readOnboardingChecklist.mockResolvedValue(checklist({ pending: ['BUDGET_RANGE'] }));
    renderScreen();

    const row = await screen.findByTestId('strategy-row-MIN_BUDGET');
    fireEvent.click(within(row).getByRole('button', { name: '고치기' }));
    fireEvent.change(await screen.findByLabelText('예산 하한'), { target: { value: '100000000' } });
    fireEvent.click(screen.getByRole('button', { name: '값 보내기' }));
    fireEvent.click(await screen.findByRole('button', { name: '적용' }));
    await waitFor(() => expect(mocked.confirmEditSession).toHaveBeenCalled());
  }

  it('409 뒤 다시 읽은 세션이 만료면 단계 잠금이 풀리고 패널에 닫기가 선다', async () => {
    await openAndExpire({ ...openSession('MIN_BUDGET'), state: 'EXPIRED' });

    await waitFor(() => expect(stepLocked('WATCH')).toBe(false));
    fireEvent.click(await screen.findByTestId('edit-session-dismiss'));
    await waitFor(() => expect(screen.queryByTestId('edit-session')).toBeNull());
  });

  it('취소된 세션도 같다', async () => {
    await openAndExpire({ ...openSession('MIN_BUDGET'), state: 'CANCELLED' });

    await waitFor(() => expect(stepLocked('WATCH')).toBe(false));
    expect(await screen.findByTestId('edit-session-dismiss')).toBeTruthy();
  });

  /**
   * **재조회가 실패하면 상태를 모른다** — 그때 패널을 진행 중으로 남기면 거기 있는 버튼들이 같은
   * 실패를 반복하고 잠금도 풀리지 않는다(v·CR r3 L-1). 자리를 치우고 사유는 실패 얼굴에 남긴다.
   */
  it('409 재조회가 404 면 자리를 치우고 잠금을 푼다', async () => {
    await openAndExpire(new ApiError(404, 'SESSION_NOT_FOUND'));

    await waitFor(() => expect(screen.queryByTestId('edit-session')).toBeNull());
    await waitFor(() => expect(stepLocked('WATCH')).toBe(false));
    // 무슨 일이 있었는지는 남는다.
    expect(screen.getByTestId('write-failure')).toBeTruthy();
  });

  /** 명령 자신이 404 인 길도 같다 — 그 id 의 세션이 서버에 없으면 보낼 것이 더 없다. */
  it('그만두기가 404 면 그것으로 끝난 세션이다', async () => {
    mocked.beginEditSession.mockResolvedValue(openSession('MIN_BUDGET'));
    mocked.cancelEditSession.mockRejectedValue(new ApiError(404, 'SESSION_NOT_FOUND'));
    mocked.readOnboardingChecklist.mockResolvedValue(checklist({ pending: ['BUDGET_RANGE'] }));
    renderScreen();

    const row = await screen.findByTestId('strategy-row-MIN_BUDGET');
    fireEvent.click(within(row).getByRole('button', { name: '고치기' }));
    await screen.findByTestId('edit-session');
    await waitFor(() => expect(stepLocked('WATCH')).toBe(true));

    fireEvent.click(screen.getByRole('button', { name: '그만두기' }));

    await waitFor(() => expect(screen.queryByTestId('edit-session')).toBeNull());
    await waitFor(() => expect(stepLocked('WATCH')).toBe(false));
  });

  /** 「닫기」는 **쓰기 상태도** 비운다(CR r3 L-2) — 안 그러면 「다시」가 죽은 세션으로 재전송한다. */
  it('닫으면 실패 얼굴과 409 사유도 함께 걷힌다', async () => {
    await openAndExpire({ ...openSession('MIN_BUDGET'), state: 'EXPIRED' });

    expect(await screen.findByTestId('write-failure')).toBeTruthy();
    fireEvent.click(await screen.findByTestId('edit-session-dismiss'));

    await waitFor(() => expect(screen.queryByTestId('write-failure')).toBeNull());
    expect(screen.queryByTestId('edit-conflict')).toBeNull();
  });

  /** 치운 뒤 **다시 쓸 수 있는 상태**로 남는가(CR r3 L-4) — 그것이 이 수정의 핵심이다. */
  it('닫은 뒤 고치기를 누르면 새 세션이 선다', async () => {
    await openAndExpire({ ...openSession('MIN_BUDGET'), state: 'EXPIRED' });
    fireEvent.click(await screen.findByTestId('edit-session-dismiss'));
    await waitFor(() => expect(screen.queryByTestId('edit-session')).toBeNull());

    mocked.beginEditSession.mockResolvedValue({ ...openSession('MAX_BUDGET'), sessionId: 'sess-2' });
    const row = await screen.findByTestId('strategy-row-MAX_BUDGET');
    fireEvent.click(within(row).getByRole('button', { name: '고치기' }));

    await waitFor(() => expect(mocked.beginEditSession).toHaveBeenLastCalledWith({ field: 'MAX_BUDGET' }));
    expect(await screen.findByTestId('edit-session')).toBeTruthy();
    await waitFor(() => expect(stepLocked('WATCH')).toBe(true));
  });

  /**
   * 적용은 됐는데 **성공 경로를 지나지 않은 길**(confirm 응답 유실 → 재확인 409 → 재조회 APPLIED).
   * 닫을 때 체크리스트를 다시 읽지 않으면 목록이 낡은 채 남는다(CR r3 L-9).
   */
  it('APPLIED 세션을 닫으면 체크리스트를 다시 읽는다', async () => {
    await openAndExpire({ ...openSession('MIN_BUDGET'), state: 'APPLIED' });
    const before = mocked.readOnboardingChecklist.mock.calls.length;

    fireEvent.click(await screen.findByTestId('edit-session-dismiss'));

    await waitFor(() => expect(mocked.readOnboardingChecklist.mock.calls.length).toBeGreaterThan(before));
  });
});

/**
 * **와이어프레임 A 의 번호 절 다섯**(M14/14B · 팀장 판정 ①).
 *
 * 신원은 와이어프레임이 정하고 **쓰기 단위는 바뀌지 않는다** — 절 3 이 네 단계를 「한 곳에서」
 * 담는 것이 그 판정이다. 절의 차례와 번호는 선언 하나에서 나온다(둘을 따로 적으면 갈린다).
 */
describe('시작하기 — 번호 절 다섯 (M14/14B)', () => {
  const SECTION_ORDER = ['nts', 'nara', 'qualification', 'channels', 'preview'] as const;

  it('절이 와이어프레임의 차례로 다섯 선다', async () => {
    renderScreen();

    await screen.findByTestId('onboarding-section-nts');
    const sections = [...document.querySelectorAll('[data-testid^="onboarding-section-"]')]
      .map((node) => node.getAttribute('data-testid') ?? '')
      .filter((one) => !one.includes('-state-'));

    expect(sections).toStrictEqual(SECTION_ORDER.map((id) => `onboarding-section-${id}`));
  });

  it('절마다 번호가 그 차례와 같다', async () => {
    renderScreen();

    await screen.findByTestId('onboarding-section-nts');

    for (const [at, id] of SECTION_ORDER.entries()) {
      expect(screen.getByTestId(`onboarding-section-${id}`).textContent, id).toContain(`${at + 1}.`);
    }
  });

  /**
   * **절이 쓰기 단계 전수를 덮는가**(cr M-3). 오늘 결함은 없고, 없는 것은 그 사실을 잠그는
   * 단언이었다 — `ONBOARDING_ITEM_STEP` 은 **항목**의 전수를 컴파일에서 드는데 **단계 → 절**
   * 쪽에는 같은 장치가 없다.
   *
   * 빠지면 그 단계 버튼이 어느 절에도 안 그려지고, 더 나쁘게는 `nextStepWithPending` 이 그
   * 미배정 단계를 `current` 로 고를 수 있어 **단계 본문이 어디에도 서지 않는다**(머리는 미완을
   * 세는데 채울 폼이 화면에 없다).
   *
   * 집합을 **원천에서** 돈다(절별 목록을 축어로 적지 않는다) — 그래야 빼는 쪽만이 아니라
   * **더하고 배정 안 한 쪽**도 걸린다.
   */
  it('쓰기 단계 전수가 어느 절엔가 그려진다 — 집합 등식', () => {
    renderScreen();

    return waitFor(() => {
      const missing = ONBOARDING_STEPS.map((step) => step.id).filter(
        (id) => screen.queryByTestId(`onboarding-step-${id}`) === null,
      );

      expect(missing, '어느 절에도 그려지지 않은 쓰기 단계가 있다').toStrictEqual([]);
    });
  });

  /** 쓰기 단계는 **절 안**에 산다 — 그 배정이 와이어프레임의 「한 곳에서」다. */
  it.each([
    ['나라장터 준비', 'nara', ['BUSINESS_DETAILS']],
    ['자격과 관심 조건', 'qualification', ['QUALIFICATION_FACTS', 'CONSTRUCTION_CAPACITY', 'BUDGET', 'WATCH']],
  ])('%s 절이 그 단계를 담는다', async (_label, id, steps) => {
    renderScreen();

    const section = await screen.findByTestId(`onboarding-section-${id}`);

    for (const step of steps) {
      expect(within(section).getByTestId(`onboarding-step-${step}`), step).toBeTruthy();
    }
  });

  /**
   * 절의 알약은 **그 절이 담은 항목들의 가장 약한 상태**다 — 새 어휘를 세우지 않고 서버의 세
   * 목록에서 온 상태를 접기만 한다. 하나라도 미완이면 그 절은 미완이다.
   */
  it('항목 하나가 미완이면 그 절의 알약이 미완이다', async () => {
    mocked.readOnboardingChecklist.mockResolvedValue(
      checklist({
        completed: ['TRADE_NAME', 'HEADQUARTERS_REGION'],
        pending: ['NARA_READINESS'],
      }),
    );
    renderScreen();

    const pill = await screen.findByTestId('onboarding-section-state-nara');

    expect(pill.textContent).toContain(ITEM_STATE_DISPLAY.PENDING.label);
  });

  it('그 절의 항목이 모두 완료면 알약이 완료다', async () => {
    mocked.readOnboardingChecklist.mockResolvedValue(
      checklist({ completed: ['TRADE_NAME', 'NARA_READINESS', 'HEADQUARTERS_REGION'] }),
    );
    renderScreen();

    const pill = await screen.findByTestId('onboarding-section-state-nara');

    expect(pill.textContent).toContain(ITEM_STATE_DISPLAY.COMPLETED.label);
  });
});

/**
 * **레일의 지금 맞는 공고 미리보기**(와이어프레임 A 의 오른쪽 · 계약 14B 행).
 *
 * 기존 제안 질의를 그대로 쓴다 — 새 operation 도 새 인자도 없다. 비는 이유는 **서버가 주는
 * 만큼만** 말한다(화면이 「조건이 좁다」를 추론하지 않는다).
 */
describe('시작하기 — 레일 미리보기 (M14/14B)', () => {
  function suggestion(noticeNumber: string, won: number | null): queries.SuggestedNotice {
    return {
      noticeNumber,
      noticeRound: '000',
      status: 'Open',
      title: `합성 공고 ${noticeNumber}`,
      demandAgencyName: '합성 수요기관',
      noticeAgencyName: null,
      baseAmountWon: won,
      baseAmountCurrency: 'KRW',
      baseAmountBasis: 'BASE_AMOUNT',
      baseAmountVatTreatment: 'UNKNOWN',
      baseAmountProvenance: 'PUBLISHED',
      deadlineAt: '2099-01-03T00:00:00Z',
      noticeFactsState: 'NOT_OBSERVED',
      licenseVerdict: 'ELIGIBLE',
      licenseUncertainReason: null,
      unjudgedAxes: [],
    };
  }

  it('레일이 본문 뒤의 두 단 묶음 안에 선다', async () => {
    renderScreen();

    const layout = await screen.findByTestId('onboarding-layout');
    const rail = layout.querySelector('[data-layout-slot="rail"]');

    expect(rail, '레일 칸을 찾지 못했다').not.toBeNull();
    expect(within(rail as HTMLElement).getByTestId('onboarding-preview')).toBeTruthy();
  });

  /**
   * **미리보기는 차례를 고르지 않는다 — 기본 차례의 칸을 읽는다**(M18/18C 화면 걸음 · 계약 D-16).
   *
   * 이 화면은 조작이 없다. 그런데 같은 질의를 쓰므로 **인자를 실으면** 오늘 화면이 기본으로 둔 칸과
   * 다른 칸을 읽게 되고, 두 화면이 같은 목록을 서로 다른 캐시에서 보게 된다.
   */
  it('미리보기는 기본 차례의 칸을 인자 없이 읽는다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [], total: 0, resultState: 'MATCHED' });
    const { client } = renderScreen();

    await waitFor(() => {
      expect(mocked.listSuggestions).toHaveBeenCalled();
    });

    for (const call of mocked.listSuggestions.mock.calls) {
      expect(call, '미리보기가 차례를 실어 불렀다').toStrictEqual([]);
    }
    const suggestionKeys = client
      .getQueryCache()
      .getAll()
      .map((query) => query.queryKey)
      .filter((key) => Array.isArray(key) && key[0] === 'suggestions');

    expect(suggestionKeys, '미리보기가 제안의 칸을 읽지 않았다').toStrictEqual([
      suggestionsQueryKey(SUGGESTION_ORDER_DEFAULT),
    ]);
  });

  it('제안을 받으면 그 줄이 압축 금액과 D-day 로 선다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT,
      rows: [suggestion('SYN-PREVIEW-1', 420_000_000)],
      total: 1,
      resultState: 'MATCHED',
    });
    renderScreen();

    const row = await screen.findByTestId('onboarding-preview-SYN-PREVIEW-1');

    expect(row.getAttribute('href')).toBe('/notices/SYN-PREVIEW-1/000');
    const line = row.parentElement?.textContent ?? '';
    expect(line).toContain('4.2억원');
    expect(line).toMatch(/D[-+]\d+/u);
  });

  /** 상한 밖은 **그 사실을 말한다** — 몇 장만 보이고 끝나면 운영자가 그것을 전수로 읽는다. */
  it('보이는 것보다 많으면 전체 수와 오늘의 공고로 가는 길을 준다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT,
      rows: [1, 2, 3, 4].map((at) => suggestion(`SYN-PREVIEW-${at}`, 420_000_000)),
      total: 9,
      resultState: 'MATCHED',
    });
    renderScreen();

    const more = await screen.findByTestId('onboarding-preview-more');

    expect(more.textContent).toContain('9');
    expect(within(more).getByRole('link', { name: /오늘의 공고/u }).getAttribute('href')).toBe('/');
    expect(screen.queryByTestId('onboarding-preview-SYN-PREVIEW-4')).toBeNull();
  });

  /**
   * **세션이 끝난 자리에서 레일이 「일시 장애」를 말하지 않는다**(cr HIGH 회귀 test).
   *
   * 레일이 본문의 얼굴과 무관하게 서게 된 뒤 생긴 자리다: 본문은 「로그인하십시오」인데 곁에서
   * 「다시 시도」를 내밀면 그 재시도는 401 이라 영원히 실패하고, 화면이 한 사실(세션 없음)을
   * 두 사실(세션 없음 + 일시 장애)로 말한다.
   */
  it('세션이 끝나면 레일도 로그인 길을 내고 재시도를 내밀지 않는다', async () => {
    mocked.readOnboardingChecklist.mockRejectedValue(new ApiError(401, 'UNAUTHENTICATED'));
    mocked.listSuggestions.mockRejectedValue(new ApiError(401, 'UNAUTHENTICATED'));
    renderScreen();

    // 질의가 **가라앉기를 기다린다** — 적재 중에는 어느 얼굴도 없어 단언이 공허하다. 노드는
    // 가라앉은 **뒤에** 집는다(앞서 집어 둔 참조는 다시 그려지면 떨어져 나간 자리를 가리킨다).
    await screen.findByTestId('onboarding-preview-signed-out');
    const preview = screen.getByTestId('onboarding-preview');

    expect(within(preview).queryByTestId('onboarding-preview-error'), '레일이 일시 장애 얼굴을 냈다').toBeNull();
    expect(within(preview).queryAllByRole('button', { name: /다시 시도/u })).toStrictEqual([]);
  });

  /** 401 이 **아닌** 실패는 여전히 일시 장애다 — 두 사실을 한 얼굴로 접지 않는다(음성 대조). */
  it('401 이 아닌 실패에는 레일이 재시도를 낸다', async () => {
    mocked.listSuggestions.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    // 적재 중에는 어느 얼굴도 없다 — 가라앉기를 기다린 **뒤** 음성 단언을 건다. 노드는 다시
    // 집는다(앞서 집어 둔 참조는 다시 그려지면 떨어져 나간 자리를 가리킬 수 있다).
    const error = await screen.findByTestId('onboarding-preview-error');

    expect(within(screen.getByTestId('onboarding-preview')).queryByTestId('signed-out')).toBeNull();
    expect(error).toBeTruthy();
  });

  /**
   * **표시 상한이 곁다리보다 작아도 공시가 선다**(cr M-1 회귀 test). 앞 판의 술어는 받은 행
   * 수를 화면 상수와 견주어 분모가 비교에 없었다 — 전략의 표시 상한이 3 이하이면 받은 행이
   * 3 장뿐이라 공시가 서지 않았고, 통과 50 건이 조용히 사라졌다.
   */
  it('받은 행이 곁다리 크기와 같아도 통과가 더 많으면 그 사실을 말한다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT,
      rows: [1, 2, 3].map((at) => suggestion(`SYN-PREVIEW-${at}`, 420_000_000)),
      total: 50,
      resultState: 'MATCHED',
    });
    renderScreen();

    const more = await screen.findByTestId('onboarding-preview-more');

    expect(more.textContent).toContain('50');
    expect(more.textContent).toContain('3');
    expect(within(more).getByRole('link', { name: /오늘의 공고/u }).getAttribute('href')).toBe('/');
  });

  /** 받은 것이 통과 전부면 공시가 **없다** — 더 볼 것이 없는 자리에 길을 지어내지 않는다. */
  it('받은 행이 통과 전부면 공시가 없다 — 음성 대조', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT,
      rows: [1, 2].map((at) => suggestion(`SYN-PREVIEW-${at}`, 420_000_000)),
      total: 2,
      resultState: 'MATCHED',
    });
    renderScreen();

    await screen.findByTestId('onboarding-preview-SYN-PREVIEW-1');

    expect(screen.queryByTestId('onboarding-preview-more')).toBeNull();
  });

  it('비면 서버가 준 사유를 그대로 말한다 — 화면이 짐작하지 않는다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [], total: 0, resultState: 'NO_OPEN_NOTICES' });
    renderScreen();

    const empty = await screen.findByTestId('onboarding-preview-empty');

    expect(empty.textContent).toContain('입찰 가능한 열린 공고가 없습니다');
  });

  it('금액이 없는 줄에는 압축 글자를 지어내지 않는다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT,
      rows: [suggestion('SYN-PREVIEW-NOAMOUNT', null)],
      total: 1,
      resultState: 'MATCHED',
    });
    renderScreen();

    const row = await screen.findByTestId('onboarding-preview-SYN-PREVIEW-NOAMOUNT');
    const line = row.parentElement?.textContent ?? '';

    // **수 자체가 없음**을 본다(cr L-9). 「약」의 부재만 보면 정확히 떨어지는 글자를 지어내는
    // 변이(`0원`·`1억원`)가 지나간다 — 그 꼴에는 원래 「약」이 없다.
    expect(line, '없는 금액을 압축 글자로 지어냈다').not.toMatch(/[\d,]+(?:조|억|만)?원/u);
    expect(line).toMatch(/D[-+]\d+/u);
  });
});

/**
 * **주소가 가리킨 항목의 단계를 연다**(M18/18B D-8′ⓐ).
 *
 * 앞 판에서 워크시트의 「면허 입력하기」는 화면 전체로 갔고, 미완이 여럿이면 마법사가 단계 차례
 * 에서 앞선 것을 골라 면허 절이 **닫힌 채** 섰다 — 운영자가 그 자리를 다시 찾아야 했다.
 */
describe('시작하기 — 주소가 항목을 가리킨다 (18B D-8′ⓐ)', () => {
  /** 미완 전수를 준다 — 주소가 없으면 **앞선 단계**가 열리는 상황을 만드는 것이 요점이다. */
  function allPending() {
    mocked.readOnboardingChecklist.mockResolvedValue(checklist({ pending: [...ONBOARDING_ITEM_ORDER] }));
  }

  it('그 항목을 담은 단계가 열리고 초점이 그 버튼으로 간다', async () => {
    allPending();
    renderScreen(onboardingItemPath('LICENSES'));

    const step = ONBOARDING_ITEM_STEP.LICENSES;
    const button = await screen.findByTestId(`onboarding-step-${step}`);
    expect(button.getAttribute('aria-current')).toBe('step');
    await waitFor(() => expect(document.activeElement).toBe(button));
  });

  /**
   * **음성 대조** — 주소가 없으면 그 단계가 아니다. 이것이 없으면 위 단언은 「첫 미완이 우연히
   * 그 단계였다」로도 초록이 된다(미완 전수에서 단계 차례의 첫째는 사업 정보다).
   */
  it('주소가 없으면 단계 차례의 첫 미완이 열린다', async () => {
    allPending();
    renderScreen();

    const first = await screen.findByTestId(`onboarding-step-${ONBOARDING_STEPS[0].id}`);
    expect(first.getAttribute('aria-current')).toBe('step');
    expect(
      screen.getByTestId(`onboarding-step-${ONBOARDING_ITEM_STEP.LICENSES}`).getAttribute('aria-current'),
    ).toBeNull();
  });

  /** 어휘 밖의 값은 **무시한다** — 폴백으로 다른 단계를 열지 않는다. */
  it('모르는 항목이면 평소의 첫 미완 거동 그대로다', async () => {
    allPending();
    renderScreen('/start?item=NO_SUCH_ITEM');

    const first = await screen.findByTestId(`onboarding-step-${ONBOARDING_STEPS[0].id}`);
    expect(first.getAttribute('aria-current')).toBe('step');
  });

  /** 주소는 **누른 자리를 되돌리지 않는다** — 손가락이 간 자리가 이긴다. */
  it('다른 단계를 누르면 주소가 그 자리를 되돌리지 않는다', async () => {
    allPending();
    renderScreen(onboardingItemPath('LICENSES'));

    const other = await screen.findByTestId(`onboarding-step-${ONBOARDING_STEPS[0].id}`);
    fireEvent.click(other);

    await waitFor(() => expect(other.getAttribute('aria-current')).toBe('step'));
    expect(
      screen.getByTestId(`onboarding-step-${ONBOARDING_ITEM_STEP.LICENSES}`).getAttribute('aria-current'),
    ).toBeNull();
  });
});
