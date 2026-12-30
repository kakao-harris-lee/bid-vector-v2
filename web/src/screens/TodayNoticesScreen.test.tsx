// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApiError } from '../api/apiError';
import { addedNoticeTextOf } from '../display/bidBoxDisplay';
import { BID_CASE_STATE_DISPLAY } from '../display/caseDisplay';
import { suggestionsQueryKey } from '../api/queryKeys';
import * as queries from '../api/queries';
import { absenceTextOf } from '../display/absence';
import { BASE_AMOUNT_TERM_HINT } from '../display/moneyDisplay';
import {
  NOTICE_AGENCY_LABEL,
  NOTICE_SITE_REGION_LABEL,
  SEARCH_LICENSE_NOT_JUDGED_TEXT,
  SUGGESTION_ORDER_CHOICES,
  SUGGESTION_ORDER_CONTROL_LABEL,
  SUGGESTION_ORDER_DEFAULT,
  SUGGESTION_ORDER_LABEL,
  SUGGESTIONS_SET_NAME,
} from '../display/noticeDisplay';
import {
  LICENSE_UNCERTAIN_REASON_DISPLAY,
  UNJUDGED_AXES_HEADING,
} from '../display/worksheetDisplay';
import { localInputToIso } from '../display/timeDisplay';

import { PILL_TONE_CLASS } from '../components/StatusPill';
import {
  DEADLINE_ABSENT_TEXT,
  DEADLINE_PAST_TEXT,
  DEADLINE_UNREADABLE_TEXT,
} from '../display/timeDisplay';

import { FIELD_INPUT, TodayNoticesScreen } from './TodayNoticesScreen';

vi.mock('../api/queries');

const NOTICE: queries.NoticeSummary = {
  noticeNumber: 'SYN-7E1-CNSTWK-1',
  noticeRound: '000',
  status: 'Open',
  title: '합성 공고 Cnstwk 1',
  demandAgencyName: '합성 수요기관',
  noticeAgencyName: '합성 공고기관',
  baseAmountWon: 1_200_000_000,
  baseAmountCurrency: 'KRW',
  baseAmountBasis: 'BASE_AMOUNT',
  baseAmountVatTreatment: 'UNKNOWN',
  baseAmountProvenance: 'PUBLISHED',
  deadlineAt: '2099-01-03T00:00:00Z',
  noticeFactsState: 'NOT_OBSERVED',
};

const SUGGESTION: queries.SuggestedNotice = {
  ...NOTICE,
  licenseVerdict: 'ELIGIBLE',
  licenseUncertainReason: null,
  unjudgedAxes: [],
};

function renderScreen() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const router = createMemoryRouter(
    [
      { path: '/', element: <TodayNoticesScreen /> },
      { path: '/settings', element: <p>설정 자리</p> },
    ],
    { initialEntries: ['/'] },
  );
  return { client, ...render(
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  ) };
}

/**
 * **검색을 지나야 결과 목록이 선다**(M13/13E, 받는 항목 8). 기본 화면은 제안이므로, 결과
 * 카드를 재는 test 는 모두 이 걸음을 지난다 — 앞 판은 마운트만으로 전체 목록이 떠서 운영자가
 * 매일 보는 제안이 아래로 밀렸다.
 */
async function searchFor(query: string): Promise<void> {
  fireEvent.change(screen.getByLabelText(/공고명·공고번호/u), { target: { value: query } });
  fireEvent.click(screen.getByRole('button', { name: '검색' }));
  await waitFor(() => expect(mocked.searchNotices).toHaveBeenCalled());
}

/**
 * 칩 하나를 펼치고 그 안의 칸에 값을 넣는다 — 조건은 **칩 안**에 산다(§6.5 「필터는 칩」).
 *
 * **이미 펼쳐져 있으면 누르지 않는다**: 칩은 토글이라 같은 칩의 둘째 칸을 채우려고 다시 누르면
 * 접힌다(한 칩에 칸이 둘인 축이 금액대·마감일이다).
 */
function fillChip(chip: string, label: RegExp, value: string): void {
  const button = screen.getByTestId(`chip-${chip}`);
  if (button.getAttribute('aria-expanded') !== 'true') {
    fireEvent.click(button);
  }
  fireEvent.change(within(screen.getByTestId(`chip-panel-${chip}`)).getByLabelText(label), {
    target: { value },
  });
}

const mocked = vi.mocked(queries);

/**
 * 제안 목록의 **계산 시각**(M17/17C) — 계약이 required 로 선언한 헤더라 모든 mock 이 싣는다.
 * 값을 한 자리에 두는 이유는 신선도 한 줄의 단언이 이 값에서 유도되기 때문이다(손으로 두 번
 * 적으면 한쪽만 고치는 날이 온다).
 */
const COMPUTED_AT = '2026-12-04T01:00:00Z';

/** 수집이 어제까지 덮인 기본 상태 — 갈래 전수를 싣는다(화면은 자기 갈래만 읽는다). */
const FRESHNESS: queries.DataFreshness = {
  branches: [
    {
      branch: 'NOTICE_LIST',
      coveredThrough: '2026-12-03',
      lastRunAt: '2026-12-04T00:30:00Z',
      verdict: 'FRESH',
    },
    {
      // **운영에서 도달 가능한 꼴**(수정 r1 · vr F1): 성숙 지연 캠페인 갈래의 조회일은
      // `--maturity-lag 28` 아래 늘 오늘-28 이하이고, 그 상태가 판정 대상이 아니다.
      branch: 'OPENING_RESULT_LIST',
      coveredThrough: '2026-11-06',
      lastRunAt: '2026-12-04T00:40:00Z',
      verdict: 'NOT_JUDGED',
      notJudgedReason: 'MATURITY_CAMPAIGN',
    },
  ],
  notificationEvaluationUnavailableReason: 'RUN_LEDGER_ABSENT',
  supportedBusinessDivisions: ['SERVICE', 'CONSTRUCTION'],
  judgedQualificationAxes: ['QUAL_02_LICENSE'],
  unjudgedQualificationAxes: ['QUAL_08_REGION', 'QUAL_10_PERFORMANCE', 'QUAL_11_CONSTRUCTION_CAPACITY'],
  awardMethodScope: 'PUBLISHED_FLOOR_REQUIRED',
};

beforeEach(() => {
  vi.resetAllMocks();
  mocked.readSession.mockResolvedValue({ csrf: 'csrf-value', expiresAt: '2099-01-01T00:00:00Z' });
  mocked.searchNotices.mockResolvedValue({ rows: [NOTICE], total: 1, resultState: 'MATCHED' });
  mocked.readDataFreshness.mockResolvedValue(FRESHNESS);
  mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [], total: 0, resultState: 'WATCH_NOT_CONFIGURED' });
  mocked.listBidCases.mockResolvedValue([]);
});

// `globals: false` 이므로 testing-library 의 자동 cleanup 이 등록되지 않는다 — 직접 건다.
// 없으면 앞 test 의 DOM 이 남아 같은 testId 가 둘이 된다(실측).
afterEach(() => {
  cleanup();
});

/**
 * **받는 항목 8 의 축**(M13/13E). 기본 목록은 제안이고, 검색하면 그 결과가 **그 자리를
 * 대신한다**. 두 목록이 함께 서면 운영자가 매일 보는 쪽이 아래로 밀린다.
 */
describe('화면 B — 기본은 제안, 검색이 그 자리를 대신한다', () => {
  it('검색하기 전에는 공고 검색을 **부르지 않는다**', async () => {
    renderScreen();

    await screen.findByTestId('suggestions-empty');
    expect(mocked.searchNotices, '검색 전에 전체 목록을 긁어 왔다').not.toHaveBeenCalled();
    expect(screen.queryByTestId('notice-total')).toBeNull();
    expect(screen.queryByTestId(`notice-card-${NOTICE.noticeNumber}`)).toBeNull();
  });

  it('검색하면 결과가 서고 제안 자리가 사라진다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });
    renderScreen();

    await screen.findByTestId(`suggestion-card-${SUGGESTION.noticeNumber}`);
    await searchFor('SYN-7E1');

    expect(await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`)).not.toBeNull();
    await waitFor(() =>
      expect(
        screen.queryByTestId(`suggestion-card-${SUGGESTION.noticeNumber}`),
        '결과가 제안을 대신하지 않고 둘이 함께 섰다',
      ).toBeNull(),
    );
  });

  it('조건을 지우면 다시 제안으로 돌아온다 — 돌아갈 길이 있다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });
    renderScreen();

    await searchFor('SYN-7E1');
    await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);

    fireEvent.click(screen.getByTestId('search-clear'));

    expect(await screen.findByTestId(`suggestion-card-${SUGGESTION.noticeNumber}`)).not.toBeNull();
    expect(screen.queryByTestId(`notice-card-${NOTICE.noticeNumber}`)).toBeNull();
  });

  it('조건이 없으면 「조건 지우기」가 없다 — 지울 것이 없는 버튼을 두지 않는다', async () => {
    renderScreen();

    await screen.findByTestId('suggestions-empty');
    expect(screen.queryByTestId('search-clear')).toBeNull();
  });

  /**
   * **제안은 서버가 준 차례 그대로**다(§6.2 B 「마감 임박 × 자격 통과」). 화면이 다시 정렬하면
   * 서버의 게이트 순서와 갈리고, 그 차이를 운영자가 볼 방법이 없다.
   */
  it('제안 카드의 차례가 응답의 차례와 같다', async () => {
    const second: queries.SuggestedNotice = { ...SUGGESTION, noticeNumber: 'SYN-LATER', deadlineAt: null };
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION, second], total: 2, resultState: 'MATCHED' });
    renderScreen();

    await screen.findByTestId(`suggestion-card-${SUGGESTION.noticeNumber}`);
    const cards = screen.getAllByTestId(/^suggestion-card-/u).map((one) => one.getAttribute('data-testid'));

    expect(cards).toStrictEqual([`suggestion-card-${SUGGESTION.noticeNumber}`, `suggestion-card-${second.noticeNumber}`]);
  });

  /**
   * **표시 상한 초과를 말한다**(팀장 착수 판정 ⓐ). `GET /api/suggestions` 에 쪽 인자가 없어
   * 상한 초과분에 가는 길이 **없으므로**, 그 사실을 숨기면 운영자는 통과한 건을 다 본 줄 안다.
   */
  it('통과 전수가 받은 수보다 많으면 그 사실과 다음 걸음을 보인다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 9, resultState: 'MATCHED' });
    renderScreen();

    const line = await screen.findByTestId('suggestion-total');
    expect(line.textContent ?? '').toContain('9');
    expect(line.textContent ?? '').toContain('1');
    expect(
      within(line.parentElement as HTMLElement).getByRole('link', { name: /설정/u }).getAttribute('href'),
      '상한을 넓히러 갈 자리가 없다',
    ).toBe('/settings');
  });

  it('통과 전수와 받은 수가 같으면 그 줄이 없다 — 늘 참인 문면을 두지 않는다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });
    renderScreen();

    await screen.findByTestId(`suggestion-card-${SUGGESTION.noticeNumber}`);
    expect(screen.queryByTestId('suggestion-total')).toBeNull();
  });
});

/**
 * **조건은 칩이다**(§6.5 「검색 우선·필터는 칩」). 칩은 **서버의 기존 파라미터**만 싣는다 —
 * 프리셋 구간을 지어내지 않으므로 정책 상수가 화면에 생기지 않는다.
 */
describe('화면 B — 조건 칩', () => {
  /**
   * 접힌 칸은 **DOM 에 남고 숨는다** — 지우면 `aria-controls` 가 없는 자리를 가리켜 보조기기가
   * 「무엇을 펼치는 버튼인지」를 잃는다. 숨기는 수단은 `hidden` 속성이다(전역 CSS 가 그 속성에
   * `display:none` 을 `!important` 로 걸어 두어 칸의 배치 클래스가 그것을 덮지 못한다).
   */
  it('칩 셋이 서고, 접힌 칸은 숨되 가리킬 수 있다', async () => {
    renderScreen();

    await screen.findByTestId('suggestions-empty');
    for (const chip of ['agency', 'amount', 'deadline']) {
      const button = screen.getByTestId(`chip-${chip}`);
      expect(button.getAttribute('aria-expanded'), `${chip} 칩이 처음부터 펼쳐져 있다`).toBe('false');
      const panel = document.getElementById(button.getAttribute('aria-controls') ?? '');
      expect(panel, `${chip} 칩의 aria-controls 가 없는 자리를 가리킨다`).not.toBeNull();
      expect(panel?.hidden, `${chip} 칩의 칸이 접히지 않았다`).toBe(true);
    }
  });

  /**
   * **표의 칸 전수가 그려진 입력에 실린다**(M14/14F r1 · cr r1 LOW).
   *
   * 14F 가 새 술어의 fail-closed 규율 때문에 `{...FIELD_INPUT[kind]}` 펼침을 걷고 속성을 **손으로**
   * 적었다. 거동은 같지만 틈이 생겼다: 그 표가 셋째 속성을 받도록 자라는 날 호출부가 그것을 **안
   * 적어도 아무도 붉지 않는다**(앞 판의 펼침은 저절로 실렸다). `satisfies` 는 표만 보고 호출부를
   * 보지 않으므로, 표가 자랄 때 호출부를 붉히는 자리는 여기다.
   */
  it('칩 입력이 표의 칸을 하나도 빠뜨리지 않는다', async () => {
    renderScreen();
    await screen.findByTestId('suggestions-empty');

    fireEvent.click(screen.getByTestId('chip-amount'));
    const panel = screen.getByTestId('chip-panel-amount');
    const inputs = [...panel.querySelectorAll('input')];
    expect(inputs.length, '칸을 하나도 찾지 못했다').toBeGreaterThan(0);

    /** 표의 칸 이름 → DOM 속성 이름. 표가 자라면 **이 표도 자라야** 한다(그 사실이 단언이다). */
    const ATTRIBUTE_OF: Record<string, string> = { type: 'type', inputMode: 'inputmode' };
    for (const input of inputs) {
      for (const [key, attribute] of Object.entries(ATTRIBUTE_OF)) {
        const expected = FIELD_INPUT.numeric[key as keyof typeof FIELD_INPUT.numeric];
        if (expected === undefined) {
          continue;
        }
        expect(input.getAttribute(attribute), `${key} 가 그려진 입력에 실리지 않았다`).toBe(expected);
      }
    }
    // 표의 칸 전수가 **위 사상에 들어 있는가** — 새 칸이 생기면 여기서 멈춘다.
    expect(
      Object.keys(FIELD_INPUT.numeric).filter((one) => !(one in ATTRIBUTE_OF)),
      '표에 새 칸이 생겼다 — 그려진 입력에 실리는지 재는 자리를 함께 넓혀라',
    ).toStrictEqual([]);
  });

  it('칩을 누르면 그 칸이 드러나고 다시 누르면 숨는다', async () => {
    renderScreen();
    await screen.findByTestId('suggestions-empty');

    fireEvent.click(screen.getByTestId('chip-agency'));
    expect(screen.getByTestId('chip-panel-agency').hidden).toBe(false);

    fireEvent.click(screen.getByTestId('chip-agency'));
    expect(screen.getByTestId('chip-panel-agency').hidden, '칩이 한 방향 문이다').toBe(true);
  });

  it('기관 칩의 값이 서버 인자로 나간다', async () => {
    renderScreen();
    await screen.findByTestId('suggestions-empty');

    fillChip('agency', /기관명/u, '합성 수요기관');
    fireEvent.click(screen.getByRole('button', { name: '검색' }));

    await waitFor(() =>
      expect(mocked.searchNotices).toHaveBeenCalledWith(
        expect.objectContaining({ agency: '합성 수요기관', page: 0 }),
      ),
    );
  });

  it('금액대 칩의 두 칸이 하한·상한으로 나간다', async () => {
    renderScreen();
    await screen.findByTestId('suggestions-empty');

    fillChip('amount', /하한/u, '100000000');
    fillChip('amount', /상한/u, '900000000');
    fireEvent.click(screen.getByRole('button', { name: '검색' }));

    await waitFor(() =>
      expect(mocked.searchNotices).toHaveBeenCalledWith(
        expect.objectContaining({ amountMin: 100_000_000, amountMax: 900_000_000 }),
      ),
    );
  });

  /**
   * **마감일은 기존 파라미터 둘로 선다**(`deadlineFrom`·`deadlineTo`, `date-time`). 운영자가
   * 적은 지역 시각을 순간으로 바꾸는 자리는 `timeDisplay` **하나**다 — 이 test 가 그 함수를
   * 직접 불러 대조하므로, 화면이 자기 변환을 지으면 값이 갈려 붉는다.
   */
  it('마감일 칩의 값이 그 한 자리의 변환을 지나 나간다', async () => {
    renderScreen();
    await screen.findByTestId('suggestions-empty');

    fillChip('deadline', /부터/u, '2099-01-02T09:00');
    fireEvent.click(screen.getByRole('button', { name: '검색' }));

    await waitFor(() =>
      expect(mocked.searchNotices).toHaveBeenCalledWith(
        expect.objectContaining({ deadlineFrom: localInputToIso('2099-01-02T09:00') }),
      ),
    );
  });

  /** **빈 칸은 조건이 아니다** — 빈 문자열·0 을 조건으로 보내면 서버가 다른 질문을 받는다. */
  it('비워 둔 칩은 인자를 보내지 않는다', async () => {
    renderScreen();
    await screen.findByTestId('suggestions-empty');
    await searchFor('SYN-7E1');

    const sent = mocked.searchNotices.mock.calls[0]![0];
    expect(Object.keys(sent).sort()).toStrictEqual(['page', 'q', 'size']);
  });

  /**
   * **값이 선 칩은 그 값과 지우기를 보인다**(§6.5 칩). 지우면 그 인자만 빠지고 나머지 조건은
   * 남는다 — 한 칩이 전체 검색을 되돌리면 운영자가 조건을 다시 쌓아야 한다.
   */
  it('값이 선 칩은 그 값을 보이고, 지우면 그 인자만 빠진다', async () => {
    renderScreen();
    await screen.findByTestId('suggestions-empty');

    fillChip('agency', /기관명/u, '합성 수요기관');
    fireEvent.change(screen.getByLabelText(/공고명·공고번호/u), { target: { value: 'SYN-7E1' } });
    fireEvent.click(screen.getByRole('button', { name: '검색' }));
    await waitFor(() => expect(mocked.searchNotices).toHaveBeenCalled());

    expect(screen.getByTestId('chip-agency').textContent ?? '').toContain('합성 수요기관');
    fireEvent.click(screen.getByTestId('chip-clear-agency'));

    await waitFor(() => {
      const last = mocked.searchNotices.mock.calls.at(-1)![0];
      expect(last).not.toHaveProperty('agency');
      expect(last, '한 칩을 지우니 검색어까지 사라졌다').toHaveProperty('q', 'SYN-7E1');
    });
  });

  /**
   * **숫자 칸의 해석기가 하나다**(수정 라운드 1, 리뷰 H-1). 앞 판은 `conditionsOf` 가
   * `parseInt` 로 앞부분만 읽어 `100,000,000` 을 **100** 으로 보냈고, 칩 얼굴은 원문을 그대로
   * 보였다 — 운영자는 「1억 이상」을 보고 있다고 믿는데 wire 는 「100원 이상」이었다. 서버 계약이
   * 같은 자리에서 「정수 칸은 숫자와 선택적 부호만 받는다 · 형식 오류는 조용히 절삭·변환하지
   * 않고 400」이라고 못박은 자리다.
   */
  it('쉼표가 섞인 금액은 조용히 절삭되지 않고 요청이 나가지 않는다', async () => {
    renderScreen();
    await screen.findByTestId('suggestions-empty');

    fillChip('amount', /하한/u, '100,000,000');
    fireEvent.click(screen.getByRole('button', { name: '검색' }));

    expect(await screen.findByTestId('filter-problems')).toBeTruthy();
    expect(mocked.searchNotices, '잘린 값으로 요청이 나갔다').not.toHaveBeenCalled();
  });

  /**
   * **장면 ⓑ 의 음성**(리뷰 H-1): 「검색 중인가」와 「칩이 값을 보이는가」가 **같은 답**이어야
   * 한다. 앞 판은 숫자 축에서만 두 술어가 갈려, 칩은 값과 지우기를 보이는데 화면은 제안인
   * 틈이 생겼다.
   */
  it('숫자가 아닌 금액은 칩도 값을 보이지 않는다 — 조건과 얼굴이 같은 답이다', async () => {
    renderScreen();
    await screen.findByTestId('suggestions-empty');

    fillChip('amount', /하한/u, '₩1억');
    fireEvent.click(screen.getByRole('button', { name: '검색' }));

    expect(await screen.findByTestId('filter-problems')).toBeTruthy();
    // 조건이 서지 않았으므로 화면은 제안 그대로다.
    expect(screen.getByTestId('suggestions-empty')).toBeTruthy();
    // 그렇다면 칩도 값을 보이지 않아야 한다(둘이 같은 답이다).
    expect(screen.getByTestId('chip-amount').textContent ?? '', '조건이 아닌 값이 칩 얼굴에 섰다').not.toContain('1억');
    expect(screen.queryByTestId('chip-clear-amount'), '조건이 없는데 지우기가 섰다').toBeNull();
    expect(screen.queryByTestId('search-clear')).toBeNull();
  });

  /**
   * **서버가 400 으로 못박은 조합은 화면이 먼저 안다**(리뷰 M-1). 그 400 은 어느 입력이 틀렸는지
   * 싣지 않으므로, 보내고 나면 운영자가 받는 것은 **영원히 실패하는 「다시 시도」** 하나다.
   */
  it('범위가 뒤집힌 금액은 보내지 않고 사유를 보인다', async () => {
    renderScreen();
    await screen.findByTestId('suggestions-empty');

    fillChip('amount', /하한/u, '900000000');
    fillChip('amount', /상한/u, '100000000');
    fireEvent.click(screen.getByRole('button', { name: '검색' }));

    expect((await screen.findByTestId('filter-problems')).textContent ?? '').toContain('하한');
    expect(mocked.searchNotices).not.toHaveBeenCalled();
  });

  it('음수 금액은 보내지 않고 사유를 보인다', async () => {
    renderScreen();
    await screen.findByTestId('suggestions-empty');

    fillChip('amount', /하한/u, '-1');
    fireEvent.click(screen.getByRole('button', { name: '검색' }));

    expect(await screen.findByTestId('filter-problems')).toBeTruthy();
    expect(mocked.searchNotices).not.toHaveBeenCalled();
  });

  it('마감일 범위가 뒤집히면 보내지 않고 사유를 보인다', async () => {
    renderScreen();
    await screen.findByTestId('suggestions-empty');

    fillChip('deadline', /부터/u, '2099-02-02T09:00');
    fillChip('deadline', /까지/u, '2099-01-01T09:00');
    fireEvent.click(screen.getByRole('button', { name: '검색' }));

    expect((await screen.findByTestId('filter-problems')).textContent ?? '').toContain('마감일');
    expect(mocked.searchNotices).not.toHaveBeenCalled();
  });

  /** **음성 대조** — 규칙이 참을 막지 않는다. 제대로 적은 범위는 그대로 나간다. */
  it('제대로 적은 금액 범위는 그대로 나가고 사유 자리가 없다', async () => {
    renderScreen();
    await screen.findByTestId('suggestions-empty');

    fillChip('amount', /하한/u, '100000000');
    fillChip('amount', /상한/u, '900000000');
    fireEvent.click(screen.getByRole('button', { name: '검색' }));

    await waitFor(() =>
      expect(mocked.searchNotices).toHaveBeenCalledWith(
        expect.objectContaining({ amountMin: 100_000_000, amountMax: 900_000_000 }),
      ),
    );
    expect(screen.queryByTestId('filter-problems'), '올바른 입력에 사유가 섰다').toBeNull();
  });

  it('값이 없는 칩에는 지우기가 없다', async () => {
    renderScreen();

    await screen.findByTestId('suggestions-empty');
    expect(screen.queryByTestId('chip-clear-agency')).toBeNull();
  });
});

describe('화면 B — 카드가 보이는 값은 API 응답의 값이다', () => {
  it('공고명·기관·기초금액·상태를 API 가 준 그대로 보인다', async () => {
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);

    expect(within(card).getByTestId('notice-title').textContent).toBe(NOTICE.title);
    expect(within(card).getByTestId('notice-agency').textContent).toBe(`${NOTICE_AGENCY_LABEL} ${NOTICE.demandAgencyName}`);
    expect(within(card).getByTestId('notice-amount').textContent).toContain('1,200,000,000원');
    expect(within(card).getByTestId('notice-status').textContent).toBe('입찰 중');
  });

  /**
   * **현장 지역은 값이 있을 때만 선다**(M18/18D 화면 걸음 · 계약 D-12 ⓐ · D-1).
   *
   * 받은 글자 그대로이고 이름은 보조기기에만 남는다. 없을 때 **줄 자체가 없다**는 것이 요점이다 —
   * 부재 값으로 그리면 「이번 답에 빠졌다」로 읽히는데, 그 빈 칸은 원문에 없었거나 있었으나 버려진
   * 것이라 줄 단위로 가를 수 없다. 갈래 칸이 아니라 **값의 유무**로 가른다.
   */
  /**
   * **두 카드가 같은 줄을 그린다**(M18 후속 묶음 · 계약 D-13).
   *
   * 앞 판은 **검색 카드만** 쟀다 — 제안 카드의 같은 줄은 단언이 0 이었고, 거기서만 줄을 걷어도
   * 전건이 초록이었다. 같은 몸을 두 번 적는 대신 **카드 종류를 표로 돌린다**(종류가 느는 날
   * 행 하나가 는다).
   */
  it.each([
    {
      kind: '검색 카드',
      stub: (region: string) => {
        mocked.searchNotices.mockResolvedValue({
          rows: [{ ...NOTICE, noticeFactsState: 'OBSERVED' as const, constructionSiteRegion: region }],
          total: 1,
          resultState: 'MATCHED' as const,
        });
      },
      enter: async () => {
        await searchFor('SYN-7E1');
      },
      cardTestId: `notice-card-${NOTICE.noticeNumber}`,
    },
    {
      kind: '제안 카드',
      stub: (region: string) => {
        mocked.listSuggestions.mockResolvedValue({
          computedAt: COMPUTED_AT,
          rows: [{ ...SUGGESTION, noticeFactsState: 'OBSERVED' as const, constructionSiteRegion: region }],
          total: 1,
          resultState: 'MATCHED' as const,
        });
      },
      enter: async () => undefined,
      cardTestId: `suggestion-card-${SUGGESTION.noticeNumber}`,
    },
  ])('$kind — 현장 지역이 있으면 받은 글자 그대로 금액 위에 선다', async ({ stub, enter, cardTestId }) => {
    const region = '강원특별자치도 평창군';
    stub(region);
    renderScreen();
    await enter();

    const card = await screen.findByTestId(cardTestId);
    const line = within(card).getByTestId('notice-site-region');

    // **보이는 글자는 값뿐이고 이름은 보조기기에만 남는다**(계약 D-27 · 카드의 사실 줄 관례).
    // `textContent` 는 `sr-only` 까지 읽으므로 둘을 갈라 단언한다 — 이름을 보이게 하는 변이가
    // 여기서 붉는다.
    expect(line.textContent).toBe(`${NOTICE_SITE_REGION_LABEL} ${region}`);
    expect(line.querySelector('.sr-only')?.textContent?.trim()).toBe(NOTICE_SITE_REGION_LABEL);
    expect(line.lastChild?.textContent).toBe(region);
    // **금액 위**다(1차 필터가 금액보다 먼저 걸러진다) — 차례를 DOM 으로 잠근다.
    const facts = within(card).getByTestId('notice-facts');
    expect(facts.firstElementChild).toBe(line);
  });

  /** 서버가 공백뿐인 값을 `null` 로 만들므로 「빈 글자」 행은 두지 않는다(계약 D-28). */
  it.each([{ 꼴: '실리지 않음(null)', region: null }])(
      '현장 지역이 없으면 그 줄을 그리지 않는다 — $꼴',
      async ({ region }) => {
      mocked.searchNotices.mockResolvedValue(
      {
        rows: [{ ...NOTICE, noticeFactsState: 'OBSERVED', constructionSiteRegion: region }],
        total: 1,
        resultState: 'MATCHED',
      },
      );
      renderScreen();
      await searchFor('SYN-7E1');

      const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);

      expect(within(card).queryByTestId('notice-site-region')).toBeNull();
      // **음성 대조** — 「카드가 통째로 비었다」가 아니다.
      expect(within(card).getByTestId('notice-amount').textContent).toContain('1,200,000,000원');
    },
  );

  /** 금액은 **provenance 와 한 값**이다(DEC-01) — 숫자만 떼어 보여 주지 않는다. */
  it('기초금액에는 basis·과세·provenance 가 함께 붙는다', async () => {
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);

    const provenance = within(card).getByTestId('notice-amount-provenance').textContent ?? '';
    // M9 D-3 — 세 축이 표의 문면으로 선다(앞 판은 `BASE_AMOUNT · … · PUBLISHED` 였다).
    expect(provenance).toContain('기초금액');
    expect(provenance).toContain('공고 게시값');
    for (const token of ['BASE_AMOUNT', 'PUBLISHED']) {
      expect(provenance, `${token} 이 화면에 남았다`).not.toContain(token);
    }
  });

  /**
   * **D-day 의 뜻을 말하는 문면**(PR #132 cr M-3). 숫자의 뜻이 「24시간 나눗셈의 내림」에서
   * 「KST 달력일의 차」로 바뀌었는데, 운영자가 그 뜻을 읽는 **유일한 산출물 문면**이 아직
   * 「내림」이라고 말하고 있었다. 모듈 주석·test·evidence 는 갱신됐고 화면 문면만 남았던 자리다.
   */
  /**
   * **그 뜻에 닿는 길이 `title` 하나가 아니다**(cr D13). 14A 가 §12.3 (w) ⓖ 를 닫으면서
   * `title` 하나짜리 용어 힌트를 걷고 2층 라벨로 옮겼는데(「손가락이 볼 수 없다」), **같은
   * 파일의** 기초금액만 그 길을 쓰고 D-day 는 `title` 로 남았다.
   */
  it('마감 도장에 D-day 와 실제 KST 마감 시각이 함께 선다', async () => {
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);
    const badge = within(card).getByTestId('notice-deadline');

    expect(badge.tagName).toBe('TIME');
    expect(badge.getAttribute('dateTime')).toBe(NOTICE.deadlineAt);
    expect(badge.textContent).toContain('01-03 09:00');
    expect(badge.getAttribute('title')).toBeNull();
  });

  /**
   * **빈 글자 기관명이 조용한 빈칸이 되지 않는다**(cr D1). `??` 는 `null`/`undefined` 만 보므로
   * `''`·공백뿐인 값이 비켜 가고, 그때 (a) 칸이 빈 채로 그려져 운영자는 가운뎃점만 보고
   * (b) 값이 들어 있을 수 있는 **공고기관 칸이 영영 조회되지 않는다**.
   *
   * 닿을 수 있는 입력이다 — 기관명 칸에는 공백류 CHECK 가 없다(제목 칸만 그것을 진다).
   */
  it('수요기관이 공백뿐이면 공고기관으로 넘어간다', async () => {
    mocked.searchNotices.mockResolvedValue({
      rows: [{ ...NOTICE, demandAgencyName: '   ', noticeAgencyName: '합성 공고기관' }],
      total: 1,
      resultState: 'MATCHED',
    });
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);
    expect(within(card).getByTestId('notice-agency').textContent).toBe(`${NOTICE_AGENCY_LABEL} 합성 공고기관`);
  });

  it('두 기관 칸이 다 공백뿐이면 조용한 빈칸이 아니라 부재 어휘다', async () => {
    mocked.searchNotices.mockResolvedValue({
      rows: [{ ...NOTICE, demandAgencyName: '', noticeAgencyName: '   ' }],
      total: 1,
      resultState: 'MATCHED',
    });
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);
    expect(within(card).getByTestId('notice-agency').textContent).toBe(`${NOTICE_AGENCY_LABEL} ${absenceTextOf('notSent')}`);
  });

  it('금액이 없는 공고는 0 이 아니라 부재 어휘다', async () => {
    mocked.searchNotices.mockResolvedValue({
      rows: [{ ...NOTICE, baseAmountWon: null, baseAmountProvenance: null, baseAmountBasis: null }],
      total: 1,
      resultState: 'MATCHED',
    });
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);

    expect(within(card).getByTestId('notice-amount').textContent).toBe(absenceTextOf('notSent'));
  });

  /** 전체 건수는 **헤더**가 정본이다 — 이 페이지의 길이로 세지 않는다. */
  it('전체 건수는 X-Total-Count 를 보인다', async () => {
    mocked.searchNotices.mockResolvedValue({ rows: [NOTICE], total: 42, resultState: 'MATCHED' });
    renderScreen();
    await searchFor('SYN-7E1');

    expect((await screen.findByTestId('notice-total')).textContent).toContain('42');
  });

  /**
   * CR M-1 — 앞 판은 전체 42건을 보이면서 카드 20장만 내고 나머지로 가는 길이 없었다.
   * 「더 보기」가 다음 쪽을 **이어 붙인다**.
   */
  it('받은 수가 전체보다 적으면 「더 보기」가 있고, 누르면 다음 쪽을 이어 붙인다', async () => {
    const second: queries.NoticeSummary = { ...NOTICE, noticeNumber: 'SYN-7E1-SECOND' };
    mocked.searchNotices.mockResolvedValueOnce({ rows: [NOTICE], total: 2, resultState: 'MATCHED' });
    mocked.searchNotices.mockResolvedValueOnce({ rows: [second], total: 2, resultState: 'MATCHED' });
    renderScreen();
    await searchFor('SYN-7E1');

    const more = await screen.findByTestId('notices-more');
    fireEvent.click(more);

    expect(await screen.findByTestId(`notice-card-${second.noticeNumber}`)).not.toBeNull();
    expect(screen.getByTestId(`notice-card-${NOTICE.noticeNumber}`)).not.toBeNull();
    await waitFor(() => {
      expect(screen.queryByTestId('notices-more')).toBeNull();
    });
  });

  it('받은 수가 전체와 같으면 「더 보기」가 없다', async () => {
    mocked.searchNotices.mockResolvedValue({ rows: [NOTICE], total: 1, resultState: 'MATCHED' });
    renderScreen();
    await searchFor('SYN-7E1');

    await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);
    expect(screen.queryByTestId('notices-more')).toBeNull();
  });

  /** v L-3 — 제안 목록의 오류 얼굴도 test 가 있다(분기 제거 변이가 지나갔던 자리). */
  it('제안 목록 오류에도 재시도가 있다', async () => {
    mocked.listSuggestions.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    const face = await screen.findByTestId('suggestions-error');
    expect(within(face).getByRole('button', { name: '다시 시도' })).not.toBeNull();
  });
});

describe('화면 B — 빈·로딩·오류 세 얼굴', () => {
  /** CR r2 L-6 — 떠 있는 화면에서 세션이 끝나면 읽기가 401 이다. 그 재시도는 영원히 실패한다. */
  it('읽기가 401 이면 로그인 얼굴이 뜬다', async () => {
    mocked.searchNotices.mockRejectedValue(new ApiError(401, 'UNAUTHENTICATED'));
    renderScreen();
    await searchFor('SYN-7E1');

    expect(await screen.findByTestId('signed-out')).not.toBeNull();
  });

  /** CR M-2 — 세션이 없으면 재시도가 아니라 로그인으로 보낸다(서버의 답을 소비한다). */
  it('세션이 없으면 로그인 얼굴이 뜬다', async () => {
    mocked.readSession.mockResolvedValue(null);
    renderScreen();

    const face = await screen.findByTestId('signed-out');
    expect(face.textContent).toContain('로그인이 필요합니다');
  });

  it('검색 적재 중에는 스켈레톤이 뜬다', async () => {
    mocked.searchNotices.mockReturnValue(new Promise(() => undefined));
    renderScreen();
    await searchFor('SYN-7E1');

    expect(screen.getByTestId('notices-loading')).not.toBeNull();
  });

  /** 제안도 **세 얼굴**을 쓴다 — 기본 화면이 그것이므로 적재 중을 빈 화면으로 접지 않는다. */
  it('제안 적재 중에는 스켈레톤이고 빈 얼굴이 아니다', () => {
    mocked.listSuggestions.mockReturnValue(new Promise(() => undefined));
    renderScreen();

    expect(screen.getByTestId('suggestions-loading')).not.toBeNull();
    expect(screen.queryByTestId('suggestions-empty')).toBeNull();
  });

  it('빈 결과 — 아직 수집 전이면 그 사실을 말한다', async () => {
    mocked.searchNotices.mockResolvedValue({ rows: [], total: 0, resultState: 'NOTHING_COLLECTED' });
    renderScreen();
    await searchFor('SYN-7E1');

    expect((await screen.findByTestId('notices-empty')).textContent).toContain('아직 수집된 공고가 없습니다');
  });

  it('빈 결과 — 조건이 좁은 것은 다른 문면이다', async () => {
    mocked.searchNotices.mockResolvedValue({ rows: [], total: 0, resultState: 'NO_MATCH' });
    renderScreen();
    await searchFor('SYN-7E1');

    expect((await screen.findByTestId('notices-empty')).textContent).toContain('조건에 맞는 공고가 없습니다');
  });

  /**
   * **빈 화면이 다음 걸음을 준다**(받는 항목 7). 다만 **모든 상태에 걸음이 있는 것은 아니다** —
   * 「아직 수집 전」은 운영자가 할 수 있는 일이 없고, 거기에 버튼을 두면 가짜 걸음이 된다.
   */
  it('조건이 좁은 빈 결과에는 조건을 지우는 걸음이 있다', async () => {
    mocked.searchNotices.mockResolvedValue({ rows: [], total: 0, resultState: 'NO_MATCH' });
    renderScreen();
    await searchFor('SYN-7E1');

    const face = await screen.findByTestId('notices-empty');
    fireEvent.click(within(face).getByRole('button', { name: /조건/u }));

    expect(await screen.findByTestId('suggestions-empty')).not.toBeNull();
  });

  it('수집 전 빈 결과에는 걸음을 지어내지 않는다', async () => {
    mocked.searchNotices.mockResolvedValue({ rows: [], total: 0, resultState: 'NOTHING_COLLECTED' });
    renderScreen();
    await searchFor('SYN-7E1');

    const face = await screen.findByTestId('notices-empty');
    expect(within(face).queryAllByRole('button'), '할 일이 없는 자리에 가짜 걸음을 두었다').toStrictEqual([]);
    expect(within(face).queryAllByRole('link')).toStrictEqual([]);
  });

  it('오류에는 재시도가 있고 서버 메시지를 그대로 내보이지 않는다', async () => {
    mocked.searchNotices.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();
    await searchFor('SYN-7E1');

    const face = await screen.findByTestId('notices-error');
    expect(within(face).getByRole('button', { name: '다시 시도' })).not.toBeNull();
    expect(face.textContent).not.toContain('INTERNAL_ERROR');
  });
});

/** D-7E-9 — 제안 목록의 빈 얼굴은 **API 상태**에서 나오고 화면이 전략을 읽어 추론하지 않는다. */
describe('화면 B — 제안 목록', () => {
  it('감시 조건이 없으면 그 사실을 그대로 보이고 설정으로 가는 걸음을 준다', async () => {
    renderScreen();

    const empty = await screen.findByTestId('suggestions-empty');
    expect(empty.textContent).toContain('감시 조건이 설정되지 않았습니다');
    expect(within(empty).getByRole('link', { name: /설정/u }).getAttribute('href')).toBe('/settings');
  });

  it('열린 공고가 없으면 걸음을 지어내지 않는다 — 운영자가 할 일이 없다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [], total: 0, resultState: 'NO_OPEN_NOTICES' });
    renderScreen();

    const empty = await screen.findByTestId('suggestions-empty');
    expect(empty.textContent).toContain('입찰 가능한 열린 공고가 없습니다');
    expect(within(empty).queryAllByRole('link'), '할 일이 없는 자리에 가짜 걸음을 두었다').toStrictEqual([]);
    expect(within(empty).queryAllByRole('button')).toStrictEqual([]);
  });

  it('통과가 없으면 조건을 넓히러 가는 걸음을 준다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [], total: 0, resultState: 'NO_MATCH' });
    renderScreen();

    const empty = await screen.findByTestId('suggestions-empty');
    expect(within(empty).getByRole('link', { name: /설정/u }).getAttribute('href')).toBe('/settings');
  });

  it('제안 카드에는 면허 판정과 아직 판정하지 않은 축이 함께 붙는다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT,
      rows: [
        {
          ...NOTICE,
          licenseVerdict: 'UNCERTAIN',
          licenseUncertainReason: 'REQUIREMENT_DATA_ABSENT',
          unjudgedAxes: ['QUAL_08_REGION', 'QUAL_11_CONSTRUCTION_CAPACITY'],
        },
      ],
      total: 1,
      resultState: 'MATCHED',
    });
    renderScreen();

    const card = await screen.findByTestId(`suggestion-card-${NOTICE.noticeNumber}`);
    expect(within(card).getByTestId('suggestion-license').textContent).toContain('판정 보류');
    /*
      **미판정 축은 목록 머리로 옮겼다**(M18/18B D-6′ — 의도한 변화). 카드가 한 장이면 그 축
      전수가 **공통**이라 머리가 들고 카드의 줄은 서지 않는다. 면허 판정은 카드마다 다른 값이라
      그대로 카드에 남는다 — 두 축이 같은 자리에 있지 않다는 사실이 이 단언의 모양이다.
    */
    const head = await screen.findByTestId('suggestions-unjudged');
    expect(head.textContent).toContain('지역');
    expect(head.textContent).toContain('시평액');
    expect(within(card).queryByTestId('suggestion-unjudged')).toBeNull();
  });

  /**
   * **표제 없는 알약 줄은 뜻이 없다**(v L-2). 워크시트와 설정은 같은 축 목록에 「아직 판정하지
   * 않는 (자격) 축」 표제를 다는데, 카드의 그 줄만 알약 셋이 맨으로 서 있었다 — 둘째 층을 열기
   * 전에는 「통과한 축」인지 「판정하지 않은 축」인지 알 수 없다(그 혼동이 이 축의 존재 이유다).
   */
  it('미판정 축 알약 줄이 자기 표제를 든다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT,
      // **축이 있어야 그 줄이 선다**(D-6′) — 기본 고정물의 목록이 비어 있고, 빈 묶음은 그리지
      // 않는다(빈 표제는 「조건이 있다」고 말하면서 아무것도 보이지 않는 자리다).
      rows: [
        {
          ...SUGGESTION,
          licenseVerdict: 'UNCERTAIN',
          licenseUncertainReason: 'REQUIREMENT_DATA_ABSENT',
          unjudgedAxes: ['QUAL_08_REGION'],
        },
      ],
      total: 1,
      resultState: 'MATCHED',
    });
    renderScreen();

    // **머리로 옮겼다**(D-6′) — 표제와 역할 배선은 같은 렌더러가 들므로 그 축이 함께 옮겨 왔다.
    const heading = await screen.findByTestId('suggestions-unjudged-label');
    expect(heading.textContent).toContain(UNJUDGED_AXES_HEADING);
    /**
     * **계산된 접근 가능한 이름으로 잰다**(§12.3 (aa) 의 네 번째 함정): 역할 없는 요소에
     * `aria-labelledby` 를 걸면 속성은 있어도 이름이 서지 않는다. 역할을 가진 묶음에 걸어야
     * 보조기기가 「이 알약들은 미판정 축이다」를 말한다.
     */
    const group = screen.getByRole('group', { name: heading.textContent! });
    expect(group).toBe(screen.getByTestId('suggestions-unjudged'));
  });

  /**
   * **공통은 머리 · 차이는 카드**(M18/18B D-6′).
   *
   * 오늘의 서버는 그 목록을 카드마다 **같게** 싣지만(공고의 값을 읽지 않는 모듈 상수다) 화면이
   * 「같은가」를 묻지 않는다 — 교집합과 차집합이 그 두 자리를 정한다. 그래서 갈리는 날에도
   * 계약의 두 문장이 참이다. 이 fixture 가 그 날을 만든다.
   */
  it('카드마다 목록이 갈리면 공통은 머리에 · 차이는 그 카드에만 선다', async () => {
    mocked.listSuggestions.mockResolvedValue({
      computedAt: COMPUTED_AT,
      rows: [
        { ...SUGGESTION, unjudgedAxes: ['QUAL_08_REGION', 'QUAL_10_PERFORMANCE'] },
        {
          ...SUGGESTION,
          noticeNumber: 'SYN-18B-OTHER',
          unjudgedAxes: ['QUAL_08_REGION', 'QUAL_11_CONSTRUCTION_CAPACITY'],
        },
      ],
      total: 2,
      resultState: 'MATCHED',
    });
    renderScreen();

    // 공통은 지역 하나다.
    const head = await screen.findByTestId('suggestions-unjudged');
    expect(head.textContent).toContain('지역');
    expect(head.textContent).not.toContain('실적');
    expect(head.textContent).not.toContain('시평액');

    // 차이는 **그 카드에만** 선다.
    const first = screen.getByTestId(`suggestion-card-${SUGGESTION.noticeNumber}`);
    const second = screen.getByTestId('suggestion-card-SYN-18B-OTHER');
    // `textContent` 는 알약의 **아래층 설명까지** 담으므로 포함으로 잰다. 「그 카드에만」은
    // 서로의 축이 **없다**는 쌍으로 센다(한쪽만 보면 둘 다 그려도 초록이다).
    const firstLine = within(first).getByTestId('suggestion-unjudged').textContent ?? '';
    const secondLine = within(second).getByTestId('suggestion-unjudged').textContent ?? '';
    expect(firstLine).toContain('실적');
    expect(firstLine).not.toContain('시평액');
    expect(secondLine).toContain('시평액');
    expect(secondLine).not.toContain('실적');
  });

  /** 카드가 하나도 없으면 **머리도 없다** — 있지도 않은 공고의 조건을 말하지 않는다. */
  it('제안이 비면 머리의 그 줄도 서지 않는다', async () => {
    mocked.listSuggestions.mockResolvedValue({
      computedAt: COMPUTED_AT,
      rows: [],
      total: 0,
      resultState: 'NO_MATCH',
    });
    renderScreen();

    await screen.findByTestId('suggestions-empty');
    expect(screen.queryByTestId('suggestions-unjudged')).toBeNull();
  });

  /**
   * **2층 라벨이 카드에서도 터치로 열린다**(받는 항목 11). 배지의 축은
   * `components/StateBadge.test.tsx` 가 전수로 잠그고, 이 자리는 **카드가 그 자리를 실제로
   * 쓰는지**를 본다 — 카드가 자기 배지를 손으로 지으면 그 축이 조용히 빠진다.
   */
  it('제안 카드의 판정 배지를 누르면 그 사유가 펼쳐진다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT,
      rows: [{ ...SUGGESTION, licenseVerdict: 'UNCERTAIN', licenseUncertainReason: 'REQUIREMENT_DATA_ABSENT' }],
      total: 1,
      resultState: 'MATCHED',
    });
    renderScreen();

    const card = await screen.findByTestId(`suggestion-card-${SUGGESTION.noticeNumber}`);
    const badge = within(card).getByTestId('suggestion-license');
    const why = document.getElementById(badge.getAttribute('aria-describedby') ?? '');
    expect(why?.getAttribute('data-expanded')).toBe('false');

    fireEvent.click(badge);

    expect(why?.getAttribute('data-expanded')).toBe('true');
    /**
     * **설명이 사유의 설명이다**(M18/18A D-11). 앞 판은 사유와 무관한 약속 한 줄이 모든 카드에
     * 같이 섰다 — 이 fixture 의 사유(`REQUIREMENT_DATA_ABSENT`)는 **공고 쪽**이라 사용자가
     * 무엇을 넣어도 풀리지 않는다. 기대값은 사전에서 오고 폴백을 두지 않는다(D-7).
     */
    expect(why?.textContent).toBe(LICENSE_UNCERTAIN_REASON_DISPLAY.REQUIREMENT_DATA_ABSENT.why);
    expect(why?.textContent).not.toContain('입력하면 판정');
    // 보조기기 쪽은 접힘·펼침과 무관하게 **설명 하나**다(F-1 처방).
    expect(why?.getAttribute('aria-hidden')).toBe('true');
  });
});

describe('화면 B — 담기(여정 ②의 마지막 걸음)', () => {
  /** CR L-8 — 스크린리더의 버튼 목록에서 어느 공고의 담기인지 구별돼야 한다. */
  it('담기 버튼의 접근 이름에 그 공고가 들어간다', async () => {
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);
    const button = within(card).getByRole('button', { name: /담기/u });

    expect(button.getAttribute('aria-label')).toContain(NOTICE.title as string);
  });

  it('담기를 누르면 그 공고의 번호·차수로 건을 연다', async () => {
    mocked.addBidCase.mockResolvedValue({
      caseId: 7,
      noticeNumber: NOTICE.noticeNumber,
      noticeRound: NOTICE.noticeRound,
      bidKind: 'REAL',
      state: 'WATCHING',
      caseVersion: 0,
      nextCheckpointKind: 'DEADLINE',
      nextCheckpointAt: NOTICE.deadlineAt,
      overdue: false,
      reconciliationCandidate: false,
      // M14/14E — 공고 읽기 투영. 이 고정물은 그 축을 모델링하지 않으므로
      // 「공고 행이 없다」를 둔다(새 문면을 들이지 않는다). 카드가 그 칸을
      // 쓰기 시작하면 그 slice 가 값을 세운다.
      noticeKnown: false,
      noticeTitle: null,
      demandAgencyName: null,
      noticeAgencyName: null,
      noticeStatus: 'Open',
      higherNoticeRound: null,
    });
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);
    fireEvent.click(within(card).getByRole('button', { name: /담기/u }));

    await waitFor(() => {
      expect(mocked.addBidCase).toHaveBeenCalledWith({
        noticeNumber: NOTICE.noticeNumber,
        noticeRound: NOTICE.noticeRound,
        bidKind: 'REAL',
      });
    });
  });

  /**
   * CR H-2 — 쓰기 실패가 아무 얼굴도 없이 지나가면 운영자는 **다시 누른다**. 실패는 그 사실과
   * 다시 시도를 보이고, 성공 토스트는 **뜨지 않아야** 한다.
   */
  it('담기가 실패하면 그 사실이 뜨고 성공 토스트는 뜨지 않는다', async () => {
    mocked.addBidCase.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);
    fireEvent.click(within(card).getByRole('button', { name: /담기/u }));

    const failure = await screen.findByTestId('write-failure');
    expect(failure.textContent).toContain('담지 못했습니다');
    expect(within(failure).getByRole('button', { name: '다시 시도' })).not.toBeNull();
    expect(screen.queryByTestId('toast')).toBeNull();
    // 서버 메시지·코드를 그대로 내보이지 않는다(D-7E-6).
    expect(failure.textContent).not.toContain('INTERNAL_ERROR');
  });

  /**
   * CR r4 L-2 — 401 `.some()` 수정에 잠금이 없었다(실측: `??` 연쇄로 되돌려도 초록). 이 화면은
   * 읽기가 셋이라 **앞의 오류가 비 401 이어도 뒤의 401** 을 봐야 한다.
   */
  it('앞의 오류가 비 401 이어도 뒤의 401 을 보고 로그인 얼굴을 낸다', async () => {
    mocked.searchNotices.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    mocked.listBidCases.mockRejectedValue(new ApiError(401, 'UNAUTHENTICATED'));
    renderScreen();
    await searchFor('SYN-7E1');

    const face = await screen.findByTestId('signed-out');
    expect(within(face).getByRole('link', { name: /로그인/u }).getAttribute('href')).toBe('/login');
  });

  /**
   * CR r3 L-11 — 담기도 **다시 읽는다**. 앞 판은 얼굴 문면만 재서, `onError` 를 지워도 이 test 가
   * 초록이었다(v r2 실측). 얼굴이 「서버에 남은 상태를 다시 읽었습니다」라고 말하므로 그 말이
   * 사실인지를 호출 계수로 센다.
   */
  it('담기가 실패하면 서버 상태를 다시 읽는다 — 얼굴의 말이 사실이다', async () => {
    mocked.addBidCase.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);
    const before = mocked.listBidCases.mock.calls.length;
    fireEvent.click(within(card).getByRole('button', { name: /담기/u }));

    const failure = await screen.findByTestId('write-failure');
    expect(failure.textContent).toContain('다시 읽었습니다');
    await waitFor(() => {
      expect(mocked.listBidCases.mock.calls.length).toBeGreaterThan(before);
    });
  });

  /**
   * CR r3 L-5 — 이 라운드·앞 라운드의 a11y 수정에 **잠금이 없었다**. 아래층 문면이 보조기기에
   * 닿는지(세 자리 가운데 화면 B 의 그것), 그리고 그 배선이 값 단언을 더럽히지 않는지를 센다.
   */
  it('기초금액의 아래층 문면이 보조기기에 닿는다 — 툴팁 하나가 아니다', async () => {
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);
    const value = within(card).getByTestId('notice-amount');
    const describedBy = value.getAttribute('aria-describedby');

    expect(describedBy, 'aria-describedby 가 없으면 툴팁 하나로 돌아간 것이다').not.toBeNull();
    expect(document.getElementById(describedBy ?? '')?.textContent).toBe(BASE_AMOUNT_TERM_HINT);
    // 값 단언이 설명까지 읽지 않는다 — 그 둘이 한 요소에 있으면 금액 대조가 망가진다.
    expect(value.textContent).not.toContain('추정가격과');
  });

  /** CR M-2 — 401 은 일시 장애와 다른 답이다: 재시도로 풀리지 않으므로 로그인으로 보낸다. */
  it('담기가 401 이면 로그인으로 가는 길을 보인다', async () => {
    mocked.addBidCase.mockRejectedValue(new ApiError(401, 'UNAUTHENTICATED'));
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);
    fireEvent.click(within(card).getByRole('button', { name: /담기/u }));

    const failure = await screen.findByTestId('write-failure');
    expect(failure.textContent).toContain('로그인');
    expect(within(failure).getByRole('link', { name: /로그인/u }).getAttribute('href')).toBe('/login');
  });

  /**
   * §6.5 「되돌리기 가능한 즉시 반응」 — **되돌림 전이를 API 가 줄 때만** 실행 취소를 보인다.
   * 담기의 역전이는 계약에 없으므로 토스트에 실행 취소가 **없다**(가짜 버튼을 두지 않는다).
   */
  it('담긴 뒤 토스트가 뜨고, 되돌림 전이가 없으므로 실행 취소 버튼이 없다', async () => {
    mocked.addBidCase.mockResolvedValue({
      caseId: 7,
      noticeNumber: NOTICE.noticeNumber,
      noticeRound: NOTICE.noticeRound,
      bidKind: 'REAL',
      state: 'WATCHING',
      caseVersion: 0,
      nextCheckpointKind: 'DEADLINE',
      nextCheckpointAt: NOTICE.deadlineAt,
      overdue: false,
      reconciliationCandidate: false,
      // M14/14E — 공고 읽기 투영. 이 고정물은 그 축을 모델링하지 않으므로
      // 「공고 행이 없다」를 둔다(새 문면을 들이지 않는다). 카드가 그 칸을
      // 쓰기 시작하면 그 slice 가 값을 세운다.
      noticeKnown: false,
      noticeTitle: null,
      demandAgencyName: null,
      noticeAgencyName: null,
      noticeStatus: 'Open',
      higherNoticeRound: null,
    });
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);
    fireEvent.click(within(card).getByRole('button', { name: /담기/u }));

    const toast = await screen.findByTestId('toast');
    // **「관심」이면 앞 판과 같은 한 줄이다**(D-7′) — 꼬리가 붙지 않는다. `getByText` 는 기본이
    // 정확 일치라 꼬리가 붙는 날 이 자리가 먼저 붉는다(알림의 닫기 버튼은 제 글자를 따로 든다).
    expect(within(toast).getByText(addedNoticeTextOf('added', 'WATCHING'))).toBeTruthy();
    expect(within(toast).queryByRole('button', { name: '실행 취소' })).toBeNull();
  });

  /**
   * **담기의 답은 응답의 상태가 정한다**(M18 후속 묶음 · 계약 D-7′).
   *
   * 담기의 문은 **새로 담은 건도 마감 판정을 지나게** 한다 — 이미 마감이 지난 공고를 담으면
   * 응답이 곧 「마감 지남」이다. 앞 판은 고정 문장이라 그 사실을 말하지 않았다. 글자는 표시층의
   * 그 함수에서 오고 이 자리가 지어내지 않는다.
   */
  it('담긴 건이 「관심」이 아니면 그 상태의 이름이 알림에 선다', async () => {
    mocked.addBidCase.mockResolvedValue({
      caseId: 7,
      noticeNumber: NOTICE.noticeNumber,
      noticeRound: NOTICE.noticeRound,
      bidKind: 'REAL',
      state: 'DEADLINE_PASSED_UNRECORDED',
      caseVersion: 0,
      nextCheckpointKind: 'DEADLINE',
      nextCheckpointAt: NOTICE.deadlineAt,
      overdue: false,
      reconciliationCandidate: false,
      // M14/14E — 공고 읽기 투영. 이 고정물은 그 축을 모델링하지 않으므로
      // 「공고 행이 없다」를 둔다(새 문면을 들이지 않는다). 카드가 그 칸을
      // 쓰기 시작하면 그 slice 가 값을 세운다.
      noticeKnown: false,
      noticeTitle: null,
      demandAgencyName: null,
      noticeAgencyName: null,
      noticeStatus: 'Open',
      higherNoticeRound: null,
    });
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);
    fireEvent.click(within(card).getByRole('button', { name: /담기/u }));

    const toast = await screen.findByTestId('toast');
    expect(within(toast).getByText(addedNoticeTextOf('added', 'DEADLINE_PASSED_UNRECORDED'))).toBeTruthy();
    expect(toast.textContent, '상태의 이름이 서지 않았다').toContain(
      BID_CASE_STATE_DISPLAY.DEADLINE_PASSED_UNRECORDED.label,
    );
  });

  /** 제안 카드에서도 담긴다(§6.2 B 「같은 카드·같은 버튼」) — 검색 결과만의 능력이 아니다. */
  it('제안 카드에서도 담긴다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });
    mocked.addBidCase.mockResolvedValue({
      caseId: 7,
      noticeNumber: SUGGESTION.noticeNumber,
      noticeRound: SUGGESTION.noticeRound,
      bidKind: 'REAL',
      state: 'WATCHING',
      caseVersion: 0,
      nextCheckpointKind: 'DEADLINE',
      nextCheckpointAt: SUGGESTION.deadlineAt,
      overdue: false,
      reconciliationCandidate: false,
      // M14/14E — 공고 읽기 투영. 이 고정물은 그 축을 모델링하지 않으므로
      // 「공고 행이 없다」를 둔다(새 문면을 들이지 않는다). 카드가 그 칸을
      // 쓰기 시작하면 그 slice 가 값을 세운다.
      noticeKnown: false,
      noticeTitle: null,
      demandAgencyName: null,
      noticeAgencyName: null,
      noticeStatus: 'Open',
      higherNoticeRound: null,
    });
    renderScreen();

    const card = await screen.findByTestId(`suggestion-card-${SUGGESTION.noticeNumber}`);
    fireEvent.click(within(card).getByRole('button', { name: /담기/u }));

    await waitFor(() =>
      expect(mocked.addBidCase).toHaveBeenCalledWith({
        noticeNumber: SUGGESTION.noticeNumber,
        noticeRound: SUGGESTION.noticeRound,
        bidKind: 'REAL',
      }),
    );
  });
});

/** 마감이 **가까운** 공고 하나 — 「곧 마감」 축을 재는 자리다(먼 마감은 위 `NOTICE` 가 든다). */
function soonNotice(days: number): queries.SuggestedNotice {
  return {
    ...SUGGESTION,
    noticeNumber: `SYN-SOON-${days}`,
    deadlineAt: new Date(Date.now() + days * 86_400_000).toISOString(),
  };
}

/**
 * **당일 축이 보는 「지금」**(수정 라운드 1 — cr r1 L-3).
 *
 * 앞 판은 화면이 **호스트 시계**를 읽게 두고 fixture 만 그 날의 양 끝에 두었다. 그러면 23:59 KST
 * 이후에 돌릴 때 「남은 당일 마감」이 지난 마감이 되어 세 test 가 **틀린 이유로** 붉는다(하루
 * 1분 창). 시계를 고정하면 「양 끝」이 언제 돌려도 같은 답을 낸다.
 *
 * 고른 값은 KST 의 한낮이다 — 그 날의 00:00 은 분명히 지났고 23:59 는 분명히 오지 않았다.
 */
const FIXED_NOW = new Date('2026-12-09T03:00:00Z'); // 12:00 KST

/** 시계를 고정하는 자리 — 타이머는 실제로 흐르게 둔다(조회가 멈추면 화면이 서지 않는다). */
function freezeClock(): void {
  beforeEach(() => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    vi.setSystemTime(FIXED_NOW);
  });
  afterEach(() => {
    vi.useRealTimers();
  });
}

/** 고정된 「지금」의 KST 달력일 안의 한 시각 — 당일 축의 두 fixture 가 **같은 날**에 선다. */
function kstTodayAt(hour: number, minute: number): string {
  const shifted = new Date(Date.now() + 9 * 3_600_000);
  const kst = Date.UTC(shifted.getUTCFullYear(), shifted.getUTCMonth(), shifted.getUTCDate(), hour, minute);
  return new Date(kst - 9 * 3_600_000).toISOString();
}

/**
 * **당일 축은 두 갈래다**(사후 리뷰 M-1). 달력일로만 세면 아침에 끝난 공고가 저녁까지 「오늘
 * 마감」에 들어 운영자가 아직 할 수 있는 일로 읽는다.
 *
 * 두 fixture 를 **같은 달력일의 양 끝**에 둔다 — 하나는 그 날이 끝날 때까지 남은 마감, 하나는 그
 * 날이 시작할 때 이미 끝난 마감이다. 둘의 달력일 차는 **똑같이 0** 이므로, 머리 요약이 그 둘을
 * 가른다면 그것은 달력일이 아니라 **순간**으로 가른 것이다.
 */
function todayOpenNotice(): queries.SuggestedNotice {
  return { ...SUGGESTION, noticeNumber: 'SYN-TODAY-OPEN', deadlineAt: kstTodayAt(23, 59) };
}

function todayPastNotice(): queries.SuggestedNotice {
  return { ...SUGGESTION, noticeNumber: 'SYN-TODAY-PAST', deadlineAt: kstTodayAt(0, 0) };
}

/**
 * **머리 요약**(M14/14B · 와이어프레임 B 의 머리 한 줄).
 *
 * 이름이 「감시 조건 통과」다 — 제안 집합은 **자격 통과 집합이 아니다**(면허 판정이
 * `ELIGIBLE | UNCERTAIN` 둘이고 판정 불가는 미달이 아니다). 분모는 서버의 `total` 이고,
 * 분자는 **상한 초과가 없을 때만** 붙는다: 보이는 m 장에서 센 수를 전체 분모에 걸면 거짓이 된다.
 */
describe('화면 B — 머리 요약 (M14/14B)', () => {
  freezeClock();

  it('기본 상태의 요약이 집합의 이름과 서버의 전체 건수를 말한다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 7, resultState: 'MATCHED' });
    renderScreen();

    const summary = await screen.findByTestId('home-header-summary');

    expect(summary.textContent).toContain(SUGGESTIONS_SET_NAME);
    expect(summary.textContent).toContain('7');
    // 제안을 「자격 통과」로 부르면 정직성 퇴행이다(계약 「데이터」 절).
    expect(summary.textContent, '제안 집합을 자격 통과로 불렀다').not.toContain('자격 통과');
  });

  it('상한 초과가 없으면 오늘 마감인 수를 함께 말한다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT,
      rows: [
        todayOpenNotice(),
        { ...todayOpenNotice(), noticeNumber: 'SYN-TODAY-OPEN-2' },
        { ...SUGGESTION, noticeNumber: 'SYN-FAR' },
      ],
      total: 3,
      resultState: 'MATCHED',
    });
    renderScreen();

    const summary = await screen.findByTestId('home-header-summary');

    expect(summary.textContent).toContain('3');
    expect(summary.textContent).toContain('2');
    expect(summary.textContent).toContain('오늘 마감');
  });

  /**
   * **같은 날 지난 마감의 다음 행동**(사후 리뷰 M-1). 앞 판은 달력일만 보아 아침에 끝난 공고에도
   * 급한 문면(「입찰함에 담기」)과 붉은 어조를 달았다 — 그 시점에 투찰할 수 없는 건이다.
   *
   * 두 fixture 의 달력일 차가 똑같이 0 이라, 문면이 갈리면 그것은 **순간**으로 가른 것이다.
   */
  it('같은 날 지난 마감의 다음 행동은 급한 문면을 쓰지 않는다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT,
      rows: [todayOpenNotice(), todayPastNotice()],
      total: 2,
      resultState: 'MATCHED',
    });
    renderScreen();

    const open = await screen.findByTestId('suggestion-card-SYN-TODAY-OPEN');
    const past = await screen.findByTestId('suggestion-card-SYN-TODAY-PAST');

    expect(within(open).getByRole('button', { name: /담기/u }).textContent, '남은 당일 마감').toBe('입찰함에 담기');
    expect(within(past).getByRole('button', { name: /담기/u }).textContent, '지난 당일 마감').toBe('담기');
  });

  /**
   * **같은 달력일의 지난 마감은 세지 않는다**(사후 리뷰 M-1). 두 fixture 의 달력일 차가 똑같이
   * 0 이라 이 단언은 「달력일로 세는가 · 순간으로 세는가」를 가른다 — 달력일로 세면 둘을 세어
   * 「2건」이 된다.
   */
  it('같은 날이지만 이미 지난 마감은 오늘 마감에서 빠진다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT,
      rows: [todayOpenNotice(), todayPastNotice()],
      total: 2,
      resultState: 'MATCHED',
    });
    renderScreen();

    const summary = await screen.findByTestId('home-header-summary');

    expect(summary.textContent).toContain('오늘 마감 1건');
    expect(summary.textContent, '지난 당일 건까지 세었다').not.toContain('오늘 마감 2건');
  });

  /**
   * **경계를 양쪽에서 밟는다**(v M-1 · cr M-2). 앞 판은 +2·+3 과 2099 만 보아, 그 사이의 어떤
   * 값도 같은 답을 냈다 — 상수를 27 년으로 올리거나 `>= 0` 을 지워도 조용했다(실측).
   *
   * 한 칸에 공고 **하나**만 둔다. 그래야 분자가 0 이냐 1 이냐로 갈리고, 그 수가 곧 「이 날이
   * 곧인가」의 답이다.
   */
  /**
   * **M18/18R-3 — 축이 둘이 됐다**(계약 D-8). 「마감 임박」은 마감 도장의 어조가 「곧」인 공고이고,
   * 그 어조의 문턱은 달력일로 하루에서 사흘 뒤다. 한 표에서 **두 축을 함께** 재는 까닭: 축마다
   * 표를 두면 「한 행이 양쪽에 드는가」를 보는 자리가 없어진다.
   *
   * 경계를 **양쪽에서** 밟는다 — 0(당일) · 1(문턱의 아래끝) · 3(위끝) · 4(그 밖) · 당일인데 지난 ·
   * 어제. 문턱을 2 로 내리거나 4 로 올리는 변이는 이 표의 두 행에서 멈춘다.
   */
  it.each([
    ['당일의 남은 마감', todayOpenNotice, { today: true, soon: false }],
    ['당일의 지난 마감', todayPastNotice, { today: false, soon: false }],
    ['다음 날(문턱의 아래끝)', () => soonNotice(1), { today: false, soon: true }],
    ['사흘 뒤(문턱의 위끝)', () => soonNotice(3), { today: false, soon: true }],
    ['나흘 뒤(문턱 밖)', () => soonNotice(4), { today: false, soon: false }],
    ['어제 마감(거울상)', () => soonNotice(-1), { today: false, soon: false }],
  ])('%s', async (_label, rowOf, counted) => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT,
      rows: [rowOf()],
      total: 1,
      resultState: 'MATCHED',
    });
    renderScreen();

    const summary = await screen.findByTestId('home-header-summary');

    expect(summary.textContent).toContain(`${SUGGESTIONS_SET_NAME} 1건`);
    expect(
      summary.textContent?.includes('오늘 마감'),
      `${_label}: 오늘 마감 ${counted.today ? '이어야' : '이 아니어야'} 한다`,
    ).toBe(counted.today);
    expect(
      summary.textContent?.includes('마감 임박'),
      `${_label}: 마감 임박 ${counted.soon ? '이어야' : '이 아니어야'} 한다`,
    ).toBe(counted.soon);
  });

  /**
   * **두 수가 겹치지 않는다 — 그래서 더해 읽을 수 있다**(계약 D-8 ⓐ).
   *
   * fixture 다섯 가운데 마감이 있는 셋만 어느 한쪽에 든다: 당일 남은 하나 · 하루 뒤 · 사흘 뒤.
   * 그래서 참값은 「오늘 1 · 임박 2」이고 **합이 3**이다. 겹치면 그 합이 3 을 넘는다 — 당일을
   * 임박에도 세는 변이는 「임박 3」을 내고 합이 4 가 되어 이 단언에서 멈춘다.
   *
   * 수를 **글자에서 다시 뽑아** 더한다(손으로 적은 합을 믿지 않는다).
   */
  it('오늘 마감과 마감 임박이 겹치지 않는다 — 합이 그 집합의 크기다', async () => {
    const rows = [todayOpenNotice(), todayPastNotice(), soonNotice(1), soonNotice(3), soonNotice(4)];
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows, total: rows.length, resultState: 'MATCHED' });
    renderScreen();

    const summary = await screen.findByTestId('home-header-summary');
    const text = summary.textContent ?? '';
    const numberAfter = (label: string): number => {
      const found = new RegExp(`${label} (\\d+)건`, 'u').exec(text);
      if (found === null) {
        throw new Error(`머리 요약에 「${label}」 절이 없다: ${text}`);
      }
      return Number(found[1]);
    };

    expect(numberAfter('오늘 마감')).toBe(1);
    expect(numberAfter('마감 임박')).toBe(2);
    expect(
      numberAfter('오늘 마감') + numberAfter('마감 임박'),
      `두 수가 겹친다 — 합이 그 집합의 크기(3)를 넘는다: ${text}`,
    ).toBe(3);
    // 차례는 급한 것부터다 — 뒤섞이면 읽는 눈이 급한 쪽을 나중에 본다.
    expect(text.indexOf('오늘 마감')).toBeLessThan(text.indexOf('마감 임박'));
    expect(text.indexOf('마감 임박')).toBeLessThan(text.indexOf(SUGGESTIONS_SET_NAME));
  });

  /**
   * **머리의 수와 카드의 생김새가 같은 집합을 가리킨다**(계약 D-8 ⓑ).
   *
   * 「임박」의 문턱을 머리가 **다시 세지 않는다**는 것이 요점이다 — 그 판정을 마감 도장을 내는
   * 함수에게 묻고, 카드의 도장도 같은 함수에서 자기 어조 클래스를 받는다. 그래서 두 수가 같다.
   * 머리가 제 문턱을 따로 지으면 이 등식이 먼저 붉는다.
   *
   * 수를 손으로 적지 않는다 — 한쪽은 글자에서, 한쪽은 그려진 도장에서 센다.
   */
  it('머리의 마감 임박 수가 그려진 카드 가운데 곧 어조 도장의 수와 같다', async () => {
    const rows = [todayOpenNotice(), soonNotice(1), soonNotice(2), soonNotice(3), soonNotice(5)];
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows, total: rows.length, resultState: 'MATCHED' });
    renderScreen();

    const summary = await screen.findByTestId('home-header-summary');
    const found = /마감 임박 (\d+)건/u.exec(summary.textContent ?? '');
    if (found === null) {
      throw new Error(`머리 요약에 「마감 임박」 절이 없다: ${summary.textContent}`);
    }
    const stamps = document.querySelectorAll('[data-testid^="suggestion-card-"] .bv-ddstamp.is-soon');

    // **비공허가 비교 앞에 선다** — 도장을 하나도 못 찾으면 아래 등식이 0 == 0 으로 참이 된다.
    expect(stamps.length, '곧 어조 도장을 하나도 찾지 못했다').toBeGreaterThan(0);
    expect(Number(found[1]), '머리의 수와 그려진 도장의 수가 다르다').toBe(stamps.length);
  });

  /**
   * **상한 가드의 경계**(v M-1 의 V11). 앞 판은 9 대 1 만 보아 「`rows + 5` 보다 클 때만」으로
   * 느슨해지는 변이가 초록이었다. 한 건만 더 통과해도 분자를 말하지 않는다.
   */
  it('통과가 받은 행보다 한 건만 많아도 분자를 말하지 않는다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT,
      rows: [soonNotice(2)],
      total: 2,
      resultState: 'MATCHED',
    });
    renderScreen();

    const summary = await screen.findByTestId('home-header-summary');

    expect(summary.textContent).toContain(`${SUGGESTIONS_SET_NAME} 2건`);
    expect(summary.textContent, '보이지 않는 건까지 센 척했다').not.toContain('오늘 마감');
  });

  /**
   * **상한을 넘으면 분자를 붙이지 않는다.** 분자는 받은 m 장에서만 셀 수 있는데 분모는 통과한
   * 전체다 — 둘을 한 문장에 걸면 화면이 세지 않은 것을 센 척한다.
   *
   * **M18/18R-3 — 분자가 둘이므로 둘 다 본다**(계약 D-8 ⓒ). 앞 판은 없어진 글자(「곧 마감」)의
   * 부재를 보고 있어서 **아무것도 막지 못했다** — 그 낱말은 리디자인 뒤 어느 상태에서도 서지
   * 않으므로 상한 가드를 지워도 조용했다. fixture 를 **두 절이 모두 설 입력**으로 두어야 그
   * 부재가 가드의 증인이 된다: 당일 남은 하나 + 하루 뒤 하나이므로 가드가 없으면 둘 다 선다.
   */
  it('상한을 넘으면 두 분자를 모두 말하지 않는다 — 세지 않은 것을 센 척하지 않는다', async () => {
    mocked.listSuggestions.mockResolvedValue({
      computedAt: COMPUTED_AT,
      rows: [todayOpenNotice(), soonNotice(1)],
      total: 9,
      resultState: 'MATCHED',
    });
    renderScreen();

    const summary = await screen.findByTestId('home-header-summary');

    expect(summary.textContent).toContain(`${SUGGESTIONS_SET_NAME} 9건`);
    expect(summary.textContent, '보이지 않는 건까지 센 척했다(당일)').not.toContain('오늘 마감');
    expect(summary.textContent, '보이지 않는 건까지 센 척했다(임박)').not.toContain('마감 임박');
  });

  /** 머리 요약은 기존 상한 초과 공시를 **대신하지 않는다**(계약 14B 행 · M13 잔여 ⓐ). */
  it('상한 초과 공시가 머리 요약과 함께 선다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 9, resultState: 'MATCHED' });
    renderScreen();

    await screen.findByTestId('home-header-summary');
    const disclosure = await screen.findByTestId('suggestion-total');

    expect(disclosure.textContent).toContain('9');
    expect(screen.getByRole('link', { name: /상한 넓히기/u }).getAttribute('href')).toBe('/settings');
  });

  /** 검색 중에는 요약이 **제안 수를 말하지 않는다** — 그 자리의 답은 결과 건수다. */
  it('검색 중에는 제안 요약이 서지 않는다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 7, resultState: 'MATCHED' });
    renderScreen();

    await screen.findByTestId('home-header-summary');
    await searchFor('SYN-7E1');

    await waitFor(() => expect(screen.queryByTestId('home-header-summary')).toBeNull());
  });
});

/**
 * **「전체」 칩**(M14/14B · 팀장 판정 ②). 뜻은 이미 있는 `clearAll` 이고 새 질의 인자가 없다.
 * 구간 프리셋(「이번 주」·「1억~30억」)은 더하지 않는다 — 그 값이 화면에 사는 정책 상수가 되고
 * KST 날 경계 셈을 화면이 다시 짓는다(13E 가 적은 사유).
 */
/**
 * **정렬 조작**(M18/18C 화면 걸음 — 앞 판은 M14/14B 의 「정렬 표시」였다).
 *
 * **M18/18C 화면 걸음이 이 자리를 진짜 조작으로 바꿨다** — 그 operation 이 정렬 인자를 받게 됐다.
 * 아래 묶음이 그 조작을 잰다: 선택지는 표의 전수이고, 고른 값이 요청에 실리며, 고를 수 없는
 * 자리(검색 결과 · 빈 목록 · 첫 읽기 전)에는 서지 않는다.
 */
describe('화면 B — 정렬 조작 (M18/18C 화면 걸음)', () => {
  /**
   * **차례를 고르는 진짜 조작이다**(M18/18C 화면 걸음 · 계약 D-4 · D-10).
   *
   * 앞 판의 이 자리는 진술 한 줄이었고 그 test 는 **「가짜 조작이 아니다」**를 두 축(역할 · 모양)으로
   * 단언했다 — 고를 수 있는 것이 없었기 때문이다. 이제 서버가 차례를 받으므로 그 단언은 **걷고**,
   * 같은 규칙의 다른 증인으로 갈아 세운다: **고를 수 없는 자리에는 여전히 고르는 꼴이 없다**
   * (아래 「검색 결과에는 조작이 서지 않는다」).
   */
  it('제안 목록이 서면 차례를 고르는 조작이 선다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });
    renderScreen();

    const order = await screen.findByTestId('suggestion-order');

    expect(order.tagName).toBe('SELECT');
    // 이름표가 **묶여** 보조기기에 닿는다 — `aria-label` 을 따로 달지 않는다.
    expect(order.closest('label')?.textContent).toContain(SUGGESTION_ORDER_CONTROL_LABEL);
    // 선택지는 **표의 전수**다(손 목록이 아니다).
    expect([...order.querySelectorAll('option')].map((one) => one.getAttribute('value'))).toStrictEqual([
      ...SUGGESTION_ORDER_CHOICES,
    ]);
    expect([...order.querySelectorAll('option')].map((one) => one.textContent)).toStrictEqual(
      SUGGESTION_ORDER_CHOICES.map((choice) => SUGGESTION_ORDER_LABEL[choice]),
    );
    // 기본은 마감 임박이고, **곁에 같은 사실을 말하는 문장을 두지 않는다**.
    expect((order as HTMLSelectElement).value).toBe(SUGGESTION_ORDER_DEFAULT);
    expect(screen.queryByText('마감이 가까운 공고부터 보입니다')).toBeNull();
  });

  /**
   * **기본일 때의 요청은 앞 판과 같다**(계약 D-3) — 인자를 싣지 않는다. 서버의 기본이 정본이고,
   * 화면이 같은 값을 다시 적으면 기본을 고르는 자리가 둘이 된다.
   */
  it('고르지 않은 화면은 인자를 싣지 않는다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });
    renderScreen();

    await screen.findByTestId('suggestion-order');

    expect(mocked.listSuggestions).toHaveBeenCalledWith(undefined);
  });

  it('금액 순을 고르면 그 값을 인자로 싣는다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });
    renderScreen();
    const order = await screen.findByTestId('suggestion-order');

    fireEvent.change(order, { target: { value: 'BASE_AMOUNT_DESC' } });

    await waitFor(() => {
      expect(mocked.listSuggestions).toHaveBeenCalledWith('BASE_AMOUNT_DESC');
    });
  });

  /**
   * **바꾸는 동안 앞 차례의 목록이 새 차례인 것처럼 보이지 않는다**(계약 D-8).
   *
   * 차례가 **질의 키의 한 칸**이라 **처음 가는** 차례에는 그 칸에 장이 없고, 그래서 읽는 중 얼굴이
   * 그 사이를 든다(그 사실의 자리는 `suggestionsQueryKey` 의 문단이다 — 되돌아가는 길은 다르다).
   * 새 꼴을 짓지 않고 그 성질을 여기서 잠근다: 응답을 쥐고 있는 동안 **목록이 사라지고** 읽는 중
   * 얼굴이 서는 것을 본다.
   */
  it('차례를 바꾸면 읽는 중 얼굴이 서고 앞 목록이 남지 않는다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });
    renderScreen();
    const order = await screen.findByTestId('suggestion-order');
    await screen.findByTestId(`suggestion-card-${SUGGESTION.noticeNumber}`);
    let release!: (value: Awaited<ReturnType<typeof queries.listSuggestions>>) => void;
    mocked.listSuggestions.mockReturnValue(
      new Promise((done) => {
        release = done;
      }),
    );

    fireEvent.change(order, { target: { value: 'BASE_AMOUNT_ASC' } });

    await screen.findByTestId('suggestions-loading');
    expect(screen.queryByTestId(`suggestion-card-${SUGGESTION.noticeNumber}`)).toBeNull();
    release({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });
    await screen.findByTestId(`suggestion-card-${SUGGESTION.noticeNumber}`);
  });

  /**
   * **화면은 받은 차례를 그대로 그린다**(계약 D-1). 목록은 표시 상한에서 잘리므로 받은 장들을 다시
   * 줄 세우면 「상한 안의 것을 줄 세운 것」이 된다 — 서버의 정렬은 상한 **앞**에서 돈다.
   *
   * 응답을 **금액 차례가 아닌 꼴**로 주고 그 차례가 그대로 그려지는지 본다. 화면이 다시 줄 세우면
   * 이 단언이 붉는다.
   */
  it('받은 차례를 다시 줄 세우지 않는다', async () => {
    const low = { ...SUGGESTION, noticeNumber: 'SORT-LOW', baseAmountWon: 1_000 };
    const high = { ...SUGGESTION, noticeNumber: 'SORT-HIGH', baseAmountWon: 9_000_000_000 };
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [low, high], total: 2, resultState: 'MATCHED' });
    renderScreen();

    await screen.findByTestId('suggestion-card-SORT-LOW');
    const drawn = [...document.querySelectorAll('[data-testid^="suggestion-card-"]')].map((one) =>
      one.getAttribute('data-testid'),
    );

    expect(drawn).toStrictEqual(['suggestion-card-SORT-LOW', 'suggestion-card-SORT-HIGH']);
  });

  /**
   * **한 번 선 조작은 차례를 바꾸는 동안에도 남는다**(계약 D-13 ⓐ · verifier V-2).
   *
   * 앞 판은 조작이 목록의 가지 안에 있어 바꾸는 순간 **사라졌다** — 키보드로 고르던 사람의
   * 포커스가 떨어졌다. 같은 노드로 남는지는 **포커스**로 잰다(노드가 다시 만들어지면 포커스가
   * 문서로 떨어진다).
   */
  it('차례를 바꿔도 조작이 같은 노드로 남고 포커스를 잃지 않는다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });
    renderScreen();
    const order = await screen.findByTestId('suggestion-order');
    order.focus();
    let release!: (value: Awaited<ReturnType<typeof queries.listSuggestions>>) => void;
    mocked.listSuggestions.mockReturnValue(new Promise((done) => { release = done; }));

    fireEvent.change(order, { target: { value: 'BASE_AMOUNT_DESC' } });

    await screen.findByTestId('suggestions-loading');
    expect(screen.getByTestId('suggestion-order'), '조작이 다시 만들어졌다').toBe(order);
    expect(document.activeElement, '포커스가 조작에서 떨어졌다').toBe(order);
    release({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });
    await screen.findByTestId(`suggestion-card-${SUGGESTION.noticeNumber}`);
  });

  /**
   * **읽기가 실패해도 조작이 서고 다른 차례로 갈 수 있다**(계약 D-13 ⓑ).
   *
   * 조작이 목록 곁에 있으면 실패했을 때 **조작 없는 실패 얼굴**만 남아 돌아갈 길이 없다.
   */
  it('새 차례의 읽기가 실패해도 조작이 서고 다른 값을 고르면 그 차례를 부른다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });
    renderScreen();
    const order = await screen.findByTestId('suggestion-order');
    mocked.listSuggestions.mockRejectedValue(new Error('읽기 실패'));

    fireEvent.change(order, { target: { value: 'BASE_AMOUNT_DESC' } });

    await screen.findByTestId('suggestions-error');
    expect(screen.getByTestId('suggestion-order')).not.toBeNull();
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });

    fireEvent.change(screen.getByTestId('suggestion-order'), { target: { value: 'BASE_AMOUNT_ASC' } });

    await waitFor(() => {
      expect(mocked.listSuggestions).toHaveBeenCalledWith('BASE_AMOUNT_ASC');
    });
  });

  /**
   * **기본으로 돌아와도 조작이 남는다**(계약 D-13 ⓐ · D-17 의 그 사실).
   *
   * 기본 칸은 첫 읽기가 이미 채웠으므로, 돌아올 때 **그 칸의 장이 먼저 그려진다** — 그리고 그것은
   * **그 차례의 것**이라 D-8 을 깨지 않는다. 이 단언이 없으면 「돌아오는 길」만 조용히 빌 수 있다.
   */
  it('기본으로 돌아와도 조작이 서고 그 칸의 장이 먼저 그려진다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });
    renderScreen();
    const order = await screen.findByTestId('suggestion-order');
    fireEvent.change(order, { target: { value: 'BASE_AMOUNT_DESC' } });
    await waitFor(() => {
      expect(mocked.listSuggestions).toHaveBeenCalledWith('BASE_AMOUNT_DESC');
    });

    fireEvent.change(screen.getByTestId('suggestion-order'), { target: { value: SUGGESTION_ORDER_DEFAULT } });

    expect(screen.getByTestId('suggestion-order'), '돌아오는 길에 조작이 사라졌다').toBe(order);
    expect(screen.queryByTestId(`suggestion-card-${SUGGESTION.noticeNumber}`), '그 칸의 장이 먼저 그려지지 않았다').not.toBeNull();
  });

  /**
   * **표에 없는 글자는 아무 일도 일으키지 않는다**(계약 D-14 · verifier V-6).
   *
   * 조작의 값은 글자다 — 개발자 도구로 `option` 의 값을 고치면 어휘 밖 글자가 그대로 질의 키와
   * 요청에 닿는다(서버 400 → 실패 얼굴). 이 단언이 없으면 좁히기를 **타입 단언으로 되돌려도**
   * 전건이 초록이다(실측: 120 통과).
   *
   * 「아무 일도」는 둘이다 — 고른 값이 그대로이고(이름표가 안 바뀐다), **새 요청이 나가지 않는다**.
   * 조용히 기본으로 되돌리는 폴백도 이 단언을 깬다(그 폴백이 곧 어휘를 지어내는 길이다).
   */
  it('어휘 밖 값을 고르면 차례가 그대로이고 새 요청이 없다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });
    renderScreen();
    const order = await screen.findByTestId('suggestion-order');
    fireEvent.change(order, { target: { value: 'BASE_AMOUNT_DESC' } });
    await waitFor(() => {
      expect(mocked.listSuggestions).toHaveBeenCalledWith('BASE_AMOUNT_DESC');
    });
    const callsBefore = mocked.listSuggestions.mock.calls.length;

    fireEvent.change(screen.getByTestId('suggestion-order'), { target: { value: 'TOTALLY_NOT_AN_ORDER' } });

    await waitFor(() => {
      expect(mocked.listSuggestions.mock.calls.length, '어휘 밖 값이 새 요청을 냈다').toBe(callsBefore);
    });
    expect((screen.getByTestId('suggestion-order') as HTMLSelectElement).value, '어휘 밖 값이 조작에 앉았다').toBe('BASE_AMOUNT_DESC');
  });

  /**
   * **고른 사실이 캐시보다 오래간다**(계약 D-13 ⓐ).
   *
   * 「기본이 아닌 차례인가」로 조작을 세우면 **되돌아가는 길에 구멍**이 난다: 이 질의 라이브러리는
   * 쓰지 않는 칸을 5 분 뒤 버리므로, 다른 차례로 그만큼을 넘긴 뒤 기본으로 돌아오면 그 칸이 비어
   * 조작이 다시 사라진다. 여기서는 그 버려짐을 **직접 일으켜** 그 자리를 잰다(시계를 돌리지 않는다).
   */
  it('떠나 있던 칸이 버려진 뒤 기본으로 돌아와도 조작이 선다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });
    const { client } = renderScreen();
    const order = await screen.findByTestId('suggestion-order');
    fireEvent.change(order, { target: { value: 'BASE_AMOUNT_DESC' } });
    await waitFor(() => {
      expect(mocked.listSuggestions).toHaveBeenCalledWith('BASE_AMOUNT_DESC');
    });

    client.removeQueries({ queryKey: suggestionsQueryKey(SUGGESTION_ORDER_DEFAULT) });
    let release!: (value: Awaited<ReturnType<typeof queries.listSuggestions>>) => void;
    mocked.listSuggestions.mockReturnValue(new Promise((done) => { release = done; }));

    fireEvent.change(screen.getByTestId('suggestion-order'), { target: { value: SUGGESTION_ORDER_DEFAULT } });

    await screen.findByTestId('suggestions-loading');
    expect(screen.queryByTestId('suggestion-order'), '버려진 칸으로 돌아오자 조작이 사라졌다').not.toBeNull();
    release({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });
    await screen.findByTestId(`suggestion-card-${SUGGESTION.noticeNumber}`);
  });

  /**
   * **고른 뒤의 빈 결과에는 조작이 남는다 — 뜻한 거동이다**(M18 후속 묶음 · 계약 D-4).
   *
   * 「제안이 정말 없는 빈 얼굴에는 서지 않는다」는 **고르지 않은** 방문의 규칙이다. 한 번 고른
   * 사람에게서 조작을 걷으면 그 차례가 빈 순간 **다른 차례로 돌아갈 길이 사라진다** — 화면을
   * 떠났다 와야 한다. 그래서 빈 얼굴은 조작 **아래**에 선다.
   */
  it('고른 차례의 결과가 비어도 조작이 서고 빈 얼굴이 그 아래에 선다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });
    renderScreen();
    const order = await screen.findByTestId('suggestion-order');
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [], total: 0, resultState: 'MATCHED' });

    fireEvent.change(order, { target: { value: 'BASE_AMOUNT_DESC' } });

    const empty = await screen.findByTestId('suggestions-empty');
    const control = screen.getByTestId('suggestion-order');
    expect(control, '고른 뒤 빈 결과에서 조작이 사라졌다').not.toBeNull();
    // **차례가 뒤가 아니라 앞이다** — 빈 얼굴 위에 서야 다른 차례로 갈 수 있다.
    expect(
      control.compareDocumentPosition(empty) & Node.DOCUMENT_POSITION_FOLLOWING,
      '빈 얼굴이 조작보다 앞에 섰다',
    ).toBeTruthy();
  });

  /** **첫 읽기가 끝나기 전에는 서지 않는다**(계약 D-13 ⓒ — 빈 목록으로 끝나면 깜빡인다). */
  it('첫 읽기가 끝나기 전에는 조작이 서지 않는다', async () => {
    let release!: (value: Awaited<ReturnType<typeof queries.listSuggestions>>) => void;
    mocked.listSuggestions.mockReturnValue(new Promise((done) => { release = done; }));
    renderScreen();

    await screen.findByTestId('suggestions-loading');

    expect(screen.queryByTestId('suggestion-order')).toBeNull();
    release({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });
    await screen.findByTestId('suggestion-order');
  });

  /** 목록이 없으면 고를 것도 없다 — 빈 자리에 고르는 조작을 세우지 않는다(계약 D-5 · 음성 대조). */
  it('제안이 비면 정렬 조작도 없다', async () => {
    renderScreen();

    await screen.findByTestId('suggestions-empty');

    expect(screen.queryByTestId('suggestion-order')).toBeNull();
  });

  /**
   * **고를 수 없는 자리에 고르는 꼴이 없다**(계약 D-5 · D-10 — 18A 의 그 규칙을 잇는 증인).
   *
   * 검색 결과의 operation 은 차례를 받지 않는다. 그래서 검색으로 넘어간 화면에는 그 조작이 서지
   * 않는다 — 걷은 「가짜 조작이 아니다」 단언이 지키던 규칙을 이 자리가 대신 든다.
   */
  it('검색 결과에는 정렬 조작이 서지 않는다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });
    renderScreen();
    await screen.findByTestId('suggestion-order');

    await searchFor('SYN-7E1');

    await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);
    expect(screen.queryByTestId('suggestion-order')).toBeNull();
  });
});

describe('화면 B — 「전체」 칩 (M14/14B)', () => {
  it('조건이 없으면 눌린 얼굴이다', async () => {
    renderScreen();

    await screen.findByTestId('suggestions-empty');

    expect(screen.getByTestId('chip-all').getAttribute('aria-pressed')).toBe('true');
  });

  it('조건이 서면 눌린 얼굴이 풀리고, 누르면 조건이 전부 지워진다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });
    renderScreen();

    await searchFor('SYN-7E1');
    await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);
    expect(screen.getByTestId('chip-all').getAttribute('aria-pressed')).toBe('false');

    fireEvent.click(screen.getByTestId('chip-all'));

    expect(await screen.findByTestId(`suggestion-card-${SUGGESTION.noticeNumber}`)).not.toBeNull();
    expect(screen.getByTestId('chip-all').getAttribute('aria-pressed')).toBe('true');
  });
});

/**
 * **카드 재배치**(M14/14B · 와이어프레임 B 의 카드). 상자 좌표는 배치 게이트가 재고, 이 자리는
 * 그것이 재지 못하는 **묶음**을 본다 — D-day 와 담기가 한 자리에 서는 것이 그 배치의 사실이다.
 */
describe('화면 B — 카드의 배치와 자격 슬롯 (M14/14B)', () => {
  it('마감 도장과 다음 행동이 카드에 선다', async () => {
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);
    const aside = within(card).getByTestId('notice-aside');

    expect(within(card).getByTestId('notice-deadline')).not.toBeNull();
    expect(within(aside).getByRole('button', { name: /담기/u })).not.toBeNull();
  });

  /**
   * **검색 결과 카드의 자격 판정은 범위 밖이다**(계약 「범위 밖」 · M13 승계). 빈 자리로 두면
   * 운영자가 「판정했는데 통과다」로 읽는다 — 그 자리가 **왜 비었는지**를 말한다.
   */
  it('검색 결과 카드의 자격 자리는 판정이 아니라 상태 문면이다', async () => {
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);

    expect(within(card).getByTestId('notice-qualification').textContent).toBe(SEARCH_LICENSE_NOT_JUDGED_TEXT);
    // **보류가 아니다**(U-3): `NoticeSummary` 에 판정 칸이 없어 이 목록은 판정을 싣지 않는다.
    expect(within(card).getByTestId('notice-qualification').textContent).not.toContain('보류');
  });

  /** 제안 카드의 그 자리는 **서버가 준 판정**이다 — 같은 자리가 두 사실을 가른다. */
  it('제안 카드의 자격 자리는 서버의 면허 판정이다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [SUGGESTION], total: 1, resultState: 'MATCHED' });
    renderScreen();

    const card = await screen.findByTestId(`suggestion-card-${SUGGESTION.noticeNumber}`);

    expect(within(card).getByTestId('suggestion-license').textContent).toContain('면허 적합');
    expect(within(card).queryByTestId('notice-qualification'), '제안 카드에 상태 문면이 섰다').toBeNull();
  });

  /**
   * **압축 금액은 모바일 배치의 글자**이고, 정확 금액에 닿는 길이 카드 안에 남는다(팀장 판정 ⑤).
   * 정확 금액 노드(`notice-amount`)는 **건드리지 않는다** — 여정 게이트가 그 축어를 든다.
   */
  it('압축 금액이 서고 누르면 정확 금액이 아래층에 펼쳐진다', async () => {
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);
    const compact = within(card).getByTestId('notice-amount-compact');

    expect(compact.textContent).toBe('12억원');
    const exact = document.getElementById(compact.getAttribute('aria-describedby') ?? '');
    expect(exact?.textContent, '압축 글자에서 정확 금액으로 가는 길이 없다').toContain('1,200,000,000원');

    expect(exact?.getAttribute('data-expanded')).toBe('false');
    fireEvent.click(compact);
    expect(exact?.getAttribute('data-expanded')).toBe('true');
  });

  /**
   * 금액이 없으면 압축할 것도 없다 — 「약 0원」을 지어내지 않는다. 그러나 **자리째 사라지지도
   * 않는다**(v M-2): 정확 금액의 부재 어휘는 `md` 이상에서만 서는 `dl` 안에 있어, 좁은 화면에서
   * 압축 자리를 비우면 「금액이 없다」와 「배치가 숨겼다」가 같은 얼굴이 된다.
   */
  it('금액이 없는 공고는 압축 자리에서 사유를 말한다 — 수를 지어내지도 자리를 비우지도 않는다', async () => {
    mocked.searchNotices.mockResolvedValue({
      rows: [{ ...NOTICE, baseAmountWon: null, baseAmountProvenance: null, baseAmountBasis: null }],
      total: 1,
      resultState: 'MATCHED',
    });
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);

    expect(within(card).queryByTestId('notice-amount-compact'), '없는 금액에 압축 글자를 지어냈다').toBeNull();
    expect(within(card).getByTestId('notice-amount-compact-absent').textContent).toBe(absenceTextOf('notSent'));
    expect(within(card).getByTestId('notice-amount').textContent).toBe(absenceTextOf('notSent'));
  });

  /**
   * **읽을 수 없는 값에서 두 폭이 같은 말을 한다**(cr N-3). 압축 셈은 「값이 없다」와 「값을
   * 읽을 수 없다」 둘 다에 `null` 을 내는데, 뒤엣것에 「주어지지 않음」을 붙이면 **거짓**이다 —
   * 서버는 보냈고 이쪽이 못 읽었다. 넓은 쪽 `dl` 은 그때 숫자를 그대로 그린다.
   */
  it('읽을 수 없는 금액은 부재가 아니라 숫자 그대로다 — 두 폭이 같은 술어다', async () => {
    const unreadable = Number.MAX_SAFE_INTEGER + 2;
    mocked.searchNotices.mockResolvedValue({
      rows: [{ ...NOTICE, baseAmountWon: unreadable }],
      total: 1,
      resultState: 'MATCHED',
    });
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);

    expect(within(card).queryByTestId('notice-amount-compact-absent'), '보낸 값을 안 보냈다고 말했다').toBeNull();
    expect(within(card).getByTestId('notice-amount-compact-raw').textContent).toBe(
      within(card).getByTestId('notice-amount').textContent,
    );
  });

  /**
   * **압축 금액은 좁은 화면의 것이다**(팀장 판정 ⑤ · v M-3). jsdom 은 CSS 를 풀지 않으므로
   * 「보이는가」로는 설 수 없다 — 그 자리를 **클래스 선언**으로 잰다. 넓은 화면에서 압축과
   * 정확 금액이 함께 서면 어느 쪽이 금액인지 흐려진다.
   */
  it('억 단위 요약과 정확 금액이 모든 화면 폭에서 함께 선다', async () => {
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);
    const compact = within(card).getByTestId('notice-amount-compact');
    const exact = within(card).getByTestId('notice-amount');

    expect(compact.textContent).toBe('12억원');
    expect(exact.textContent).toBe('1,200,000,000원');
    expect(compact.closest('.md\\:hidden')).toBeNull();
    expect(exact.closest('.hidden')).toBeNull();
  });

  /**
   * 좁은 화면의 금액에도 **축 이름**이 붙는다(와이어프레임의 「기초 4.2억」 · v M-2).
   *
   * **자기 노드로 잰다**: 묶음의 글자로 재면 아래층(정확 금액 + 부속 축)이 「기초금액」을 담고
   * 있어 라벨을 지워도 초록이다(실측 — 그 변이가 지나갔다).
   */
  it('압축 금액에 기초 축 이름이 붙는다', async () => {
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);

    expect(within(card).getByTestId('notice-amount-compact-label').textContent).toBe('기초금액');
  });
});

/**
 * **「지금 보는 목록이 언제 것인가」**(M17/17C · 리뷰 §7.4) — 수집 신선도가 목록 위에 서고,
 * 제안이 빌 때 그 뜻을 가른다.
 *
 * 머리 줄의 기대는 **축어로** 적는다(수정 r1 · cr L-4 · kimi LOW). 앞 판은 화면이 쓰는 그
 * 표시 함수로 기대를 만들어, 배선이 엉키거나 두 쪽이 함께 망가지는 회귀를 보지 못했다. 가르는
 * **축**은 값으로 옮긴다(판정을 바꿔 문면이 달라지는지 본다).
 */
describe('화면 B — 수집 신선도 (M17/17C)', () => {
  it('목록 위에 갈래별 덮인 날짜와 제안 평가 시각이 선다', async () => {
    renderScreen();

    const line = await screen.findByTestId('data-freshness');

    expect(line.textContent).toBe(
      '공고 수집 최신 · 2026-12-03까지 · 개찰 결과 수집 2026-11-06까지 모았습니다 · 이 목록은 2026-12-04 10:00 기준',
    );
  });

  /**
   * **성숙 지연 캠페인 갈래를 나쁜 어조로 그리지 않는다**(수정 r1 · vr F1 · cr H-1).
   *
   * fixture 의 개찰 갈래는 운영에서 도달 가능한 꼴(오늘-28 이하)이다. 앞 판의 화면은 그 줄에
   * 「지연」을 적었다 — 머리 줄에 **지연이라는 낱말 자체가 없는지**를 잰다(어조 축).
   */
  it('판정하지 않는 갈래는 지연이라고 말하지 않는다', async () => {
    renderScreen();

    const line = await screen.findByTestId('data-freshness');

    expect(line.textContent).toContain('개찰 결과 수집 2026-11-06까지 모았습니다');
    expect(line.textContent).not.toContain('개찰 결과 수집 지연');
  });

  /** 읽기가 실패하면 **아무 줄도 없다** — 「최신」도 「지연」도 지어내지 않는다. */
  it('신선도 읽기가 실패하면 줄을 그리지 않는다', async () => {
    mocked.readDataFreshness.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    await screen.findByTestId('suggestions-empty');

    expect(screen.queryByTestId('data-freshness')).toBeNull();
  });

  /**
   * **신선도를 못 읽은 화면은 「없다」고 말하지 않는다**(수정 r1 · kimi HIGH ⅱ).
   *
   * 앞 판은 이 경로에서 「입찰 가능한 열린 공고가 없습니다」로 돌아갔다 — 수집이 멈춰 목록이
   * 빈 계정이 바로 이 조합(읽기 실패 + 빈 제안)을 본다.
   */
  it('신선도를 못 읽었으면 빈 제안이 없음을 단정하지 않는다', async () => {
    mocked.readDataFreshness.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    mocked.listSuggestions.mockResolvedValue({
      computedAt: COMPUTED_AT,
      rows: [],
      total: 0,
      resultState: 'NO_OPEN_NOTICES',
    });
    renderScreen();

    const empty = await screen.findByTestId('suggestions-empty');

    expect(empty.textContent).not.toContain('없습니다');
    expect(empty.textContent).toContain('단정하지 않습니다');
  });

  /** 머리 줄은 **늦게 도착하고 다시 바뀐다** — 보조기기가 그 변화를 듣는다(cr L-8). */
  it('머리 줄은 상태 역할로 서서 변화를 알린다', async () => {
    renderScreen();

    const line = await screen.findByTestId('data-freshness');

    expect(line.getAttribute('role')).toBe('status');
  });

  /**
   * **같은 `NO_OPEN_NOTICES` 가 두 뜻으로 갈린다.** 수집이 한 번도 돌지 않았으면 「조건이 좁은
   * 것이 아니다」라고 말하고, 그 자리에 가짜 걸음을 두지 않는다.
   */
  it('수집 전이면 열린 공고 없음을 수집 전으로 읽는다', async () => {
    mocked.listSuggestions.mockResolvedValue({
      computedAt: COMPUTED_AT,
      rows: [],
      total: 0,
      resultState: 'NO_OPEN_NOTICES',
    });
    mocked.readDataFreshness.mockResolvedValue({
      ...FRESHNESS,
      branches: FRESHNESS.branches.map((branch) =>
        branch.branch === 'NOTICE_LIST'
          ? { branch: 'NOTICE_LIST' as const, coveredThrough: null, lastRunAt: null, verdict: 'NEVER_COLLECTED' as const }
          : branch,
      ),
    });
    renderScreen();

    const empty = await screen.findByTestId('suggestions-empty');

    expect(empty.textContent).toContain('아직 공고가 수집되지 않았습니다');
    expect(empty.textContent).not.toContain('입찰 가능한 열린 공고가 없습니다');
    expect(within(empty).queryAllByRole('link'), '수집을 기다리는 자리에 가짜 걸음을 두었다').toStrictEqual([]);
  });

  /** 지연이면 **덮인 날짜를 사유에 싣는다** — 운영자가 「언제까지의 목록인가」를 그 자리에서 읽는다. */
  it('지연이면 열린 공고 없음에 마지막 덮인 날짜를 싣는다', async () => {
    mocked.listSuggestions.mockResolvedValue({
      computedAt: COMPUTED_AT,
      rows: [],
      total: 0,
      resultState: 'NO_OPEN_NOTICES',
    });
    mocked.readDataFreshness.mockResolvedValue({
      ...FRESHNESS,
      branches: FRESHNESS.branches.map((branch) =>
        branch.branch === 'NOTICE_LIST'
          ? { ...branch, coveredThrough: '2026-11-30', verdict: 'STALE' as const }
          : branch,
      ),
    });
    renderScreen();

    const empty = await screen.findByTestId('suggestions-empty');

    expect(empty.textContent).toContain('아직 받지 못한 공고가 있을 수 있습니다');
    expect(empty.textContent).toContain('2026-11-30');
  });

  /** 신선하면 **앞 판의 문면 그대로**다 — 이 slice 가 그 자리를 바꾸지 않았다는 음성 대조다. */
  it('신선하면 열린 공고 없음의 문면이 그대로다', async () => {
    mocked.listSuggestions.mockResolvedValue({
      computedAt: COMPUTED_AT,
      rows: [],
      total: 0,
      resultState: 'NO_OPEN_NOTICES',
    });
    renderScreen();

    const empty = await screen.findByTestId('suggestions-empty');

    expect(empty.textContent).toContain('입찰 가능한 열린 공고가 없습니다');
  });
});

/**
 * **마감 칸의 세 갈래**(M18/18R-1 · 사후 리뷰 M-2 · M-3).
 *
 * 도장의 큰 글자는 D-day 를 말하는 자리다. 앞 판은 마감을 받지 못한 공고에도 그 자리에 「마감」을
 * 세워 **그 공고가 마감되었다**고 읽히게 했고, 작은 글자에는 운영자 입력 어휘(「아직 입력 전」)가
 * 섰다 — 공고 마감은 운영자가 적는 값이 아니다.
 *
 * 문면을 이 test 에 적지 않는다: 표시층의 사전에서 받아 맞댄다(사본을 두면 한쪽만 고쳐진다).
 */
describe('화면 B — 마감 칸의 갈래', () => {
  freezeClock();

  it.each([
    ['마감이 없으면', null, DEADLINE_ABSENT_TEXT],
    ['마감을 읽지 못하면', '어제쯤', DEADLINE_UNREADABLE_TEXT],
  ])('%s 도장 꼴을 쓰지 않고 한 줄로 말한다', async (_label, deadlineAt, expected) => {
    mocked.searchNotices.mockResolvedValue({ rows: [{ ...NOTICE, deadlineAt }], total: 1, resultState: 'MATCHED' });
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);
    const slot = within(card).getByTestId('notice-deadline');

    expect(slot.textContent).toBe(expected);
    // **도장 꼴이 아니다** — 큰 글자 자리가 없으면 「마감되었다」로 읽힐 자리도 없다.
    expect(slot.tagName.toLowerCase(), '읽지 못한 값이 기계 칸에 실렸다').toBe('span');
    expect(slot.querySelector('strong'), '도장의 큰 글자 자리가 남았다').toBeNull();
  });

  it('지난 마감은 달력 사실과 지남을 함께 말한다 — 급한 어조를 쓰지 않는다', async () => {
    mocked.searchNotices.mockResolvedValue({
      rows: [{ ...NOTICE, deadlineAt: kstTodayAt(0, 0) }],
      total: 1,
      resultState: 'MATCHED',
    });
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);
    const slot = within(card).getByTestId('notice-deadline');

    expect(slot.textContent).toContain(DEADLINE_PAST_TEXT);
    expect(slot.textContent, '지난 당일에 오늘을 썼다').not.toContain('오늘');
    // 어조는 클래스가 나른다 — 급한 어조는 수식 없는 기본 꼴이고, 차분한 쪽이 표지를 든다.
    expect(slot.className, '지난 마감을 급한 어조로 그렸다').toContain('is-calm');
  });
});

/**
 * **되돌아간 자리를 다시 세운다**(M18/18R-1 — 사후 리뷰 H-6 · H-7 · H-9 · M-18 · M-22 · M-24).
 *
 * 네 단언이 **구조**를 본다: 글자만 재면 같은 글자를 다시 `sr-only` 로 내려도 초록이고(앞 판이
 * 그렇게 지나갔다) 불투명도도 글자를 바꾸지 않는다. jsdom 은 CSS 를 풀지 않으므로 「보이는가」의
 * **상자**는 390px 여정이 재고, 이 층은 그 상자를 없애는 **꼴**을 막는다.
 */
describe('화면 B — 되돌아간 자리', () => {
  const cancelled: queries.SuggestedNotice = { ...SUGGESTION, noticeNumber: 'SYN-CANCELLED', status: 'Cancelled' };

  it('취소 카드를 불투명도로 흐리지 않는다 — 글자가 바탕과 합성되지 않게', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [cancelled], total: 1, resultState: 'MATCHED' });
    renderScreen();

    const card = await screen.findByTestId(`suggestion-card-${cancelled.noticeNumber}`);

    expect(card.className, '카드 전체를 흐렸다').not.toMatch(/\bopacity-/u);

    const surface = card.className.split(' ').filter((one) => one.startsWith('bg-'));
    // **음성 대조** — 가라앉히기 자체가 사라진 것은 아니다(면이 그 일을 한다).
    expect(surface, '가라앉힌 카드에 면이 없다').toHaveLength(1);
    expect(surface[0], '가라앉힌 카드가 보통 카드와 같은 면이다').not.toBe('bg-card');
    /*
      **알약의 면과 같은 클래스가 아니다**(수정 라운드 1 — cr r1 M-1). 첫 판은 중립 어조의 면을
      빌렸고, 그 위의 중립·부재 알약이 바탕과 한 면이 되어 알약의 모양이 사라졌다. 금지 집합을
      알약의 어조 표에서 **유도한다** — 손으로 적으면 어조가 늘 때 조용히 뒤처진다. 값이 같아지는
      쪽(다른 클래스에 같은 hex)은 대비 test 가 두 판에서 따로 센다.
    */
    const pillSurfaces = Object.values(PILL_TONE_CLASS).flatMap((one) =>
      one.split(' ').filter((token) => token.startsWith('bg-')),
    );
    expect(pillSurfaces.length, '알약 어조 표가 비면 아래가 공허하다').toBeGreaterThan(1);
    expect(pillSurfaces, '가라앉힌 카드가 알약과 같은 면 클래스를 쓴다').not.toContain(surface[0]);
  });

  it('취소 공고에서도 판정 슬롯이 선다 — 빈 자리는 통과로 읽힌다', async () => {
    mocked.listSuggestions.mockResolvedValue({ computedAt: COMPUTED_AT, rows: [cancelled], total: 1, resultState: 'MATCHED' });
    renderScreen();

    const card = await screen.findByTestId(`suggestion-card-${cancelled.noticeNumber}`);

    expect(within(card).getByTestId('suggestion-license')).toBeTruthy();
  });

  it('금액의 축 이름이 시각 은폐가 아니다', async () => {
    mocked.searchNotices.mockResolvedValue({ rows: [NOTICE], total: 1, resultState: 'MATCHED' });
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);
    const label = within(card).getByTestId('notice-amount-compact-label');

    expect(label.className, '금액의 축 이름을 시각 은폐로 내렸다').not.toMatch(/\bsr-only\b/u);
  });

  it('미판정 축의 표제가 시각 은폐가 아니고 축이 설명을 펼친다', async () => {
    mocked.listSuggestions.mockResolvedValue({
      computedAt: COMPUTED_AT,
      rows: [{ ...SUGGESTION, unjudgedAxes: ['QUAL_08_REGION'] }],
      total: 1,
      resultState: 'MATCHED',
    });
    renderScreen();

    // 한 장짜리 고정물이라 그 축이 **공통**이고, 사후 리뷰가 잡은 두 축(보이는 표제 · 알약으로
    // 가는 길)은 옮긴 자리에서도 그대로 서야 한다 — 같은 렌더러를 쓰므로 함께 옮겨 왔다.
    const heading = await screen.findByTestId('suggestions-unjudged-label');

    expect(heading.className, '표제를 시각 은폐로 내렸다').not.toMatch(/\bsr-only\b/u);
    // 알약이어야 설명으로 가는 길이 있다 — 맨 글자는 손가락이 갈 곳이 없다.
    const axis = within(screen.getByTestId('suggestions-unjudged')).getByRole('button');
    expect(axis.getAttribute('aria-pressed'), '축이 알약이 아니다').toBe('false');
    fireEvent.click(axis);
    expect(axis.getAttribute('aria-pressed')).toBe('true');
  });

  /**
   * **취소 공고에는 담기 자리가 없다 — 그 사실을 이 층이 든다**(M19 후속 — W-5).
   *
   * 지금까지 이 갈래를 지키는 것은 여정 한 줄뿐이었다(검색 카드의 담기 0). 담기를 막는 자리는
   * **둘**이고(화면의 `actionFor` 분기 · 카드 본문의 `notice-aside` 분기) 이 slice 는 그 둘을
   * **한 자리로 줄이지 않는다** — 줄이는 것은 할 수 있는 일을 바꾸는 결정이라 운영자 몫이다.
   *
   * **음성 대조가 같은 고정물 안에 있다**: 같은 목록의 열린 공고에는 그 자리와 버튼이 **선다**.
   * 없으면 「카드를 못 찾아 0」과 「막혀서 0」이 구별되지 않는다. 검색 결과와 제안 **양쪽**으로
   * 그리는 까닭은 두 카드가 서로 다른 컴포넌트이면서 같은 본문을 지나기 때문이다.
   */
  it('취소 공고의 카드에는 담기 자리가 없고 같은 목록의 열린 공고에는 있다', async () => {
    const cancelledRow: queries.NoticeSummary = { ...NOTICE, noticeNumber: cancelled.noticeNumber, status: 'Cancelled' };
    mocked.listSuggestions.mockResolvedValue({
      computedAt: COMPUTED_AT,
      rows: [cancelled, SUGGESTION],
      total: 2,
      resultState: 'MATCHED',
    });
    mocked.searchNotices.mockResolvedValue({ rows: [cancelledRow, NOTICE], total: 2, resultState: 'MATCHED' });
    renderScreen();

    /** 담기로 가는 **자리와 조작** 둘을 센다 — 자리만 세면 빈 자리를 남기는 변이가 지나간다. */
    const addSlotsIn = (testId: string): Readonly<Record<string, number>> => {
      const card = screen.getByTestId(testId);
      return {
        aside: within(card).queryAllByTestId('notice-aside').length,
        button: within(card).queryAllByRole('button', { name: /입찰함에 담기$/u }).length,
      };
    };

    await screen.findByTestId(`suggestion-card-${cancelled.noticeNumber}`);
    expect(addSlotsIn(`suggestion-card-${cancelled.noticeNumber}`), '취소 공고의 제안 카드에 담기가 섰다').toStrictEqual(
      { aside: 0, button: 0 },
    );
    expect(addSlotsIn(`suggestion-card-${SUGGESTION.noticeNumber}`), '열린 공고의 제안 카드에도 담기가 없다').toStrictEqual(
      { aside: 1, button: 1 },
    );

    await searchFor(cancelled.noticeNumber);
    await screen.findByTestId(`notice-card-${cancelled.noticeNumber}`);
    expect(addSlotsIn(`notice-card-${cancelled.noticeNumber}`), '취소 공고의 검색 카드에 담기가 섰다').toStrictEqual({
      aside: 0,
      button: 0,
    });
    expect(addSlotsIn(`notice-card-${NOTICE.noticeNumber}`), '열린 공고의 검색 카드에도 담기가 없다').toStrictEqual({
      aside: 1,
      button: 1,
    });
  });

  it('발주기관 값에 보조기기 라벨이 붙는다', async () => {
    mocked.searchNotices.mockResolvedValue({ rows: [NOTICE], total: 1, resultState: 'MATCHED' });
    renderScreen();
    await searchFor('SYN-7E1');

    const card = await screen.findByTestId(`notice-card-${NOTICE.noticeNumber}`);
    const agency = within(card).getByTestId('notice-agency');

    const label = agency.querySelector('.sr-only');
    expect(label?.textContent?.trim(), '기관명이 설명 없이 읽힌다').toBe(NOTICE_AGENCY_LABEL);
  });
});

/**
 * **머리와 소제목이 한 상수를 읽는다**(M18/18B D-8′ⓒ · 사후 리뷰 M-32).
 *
 * 머리의 글자가 집합의 **근거**를 말한다(앞 판은 「지금 볼 공고」라 왜 이 목록인지 말하지
 * 않았다). 그리고 「통과」를 쓰지 않는다 — 그 낱말은 면허 판정 쪽 어휘라 머리에서 쓰면 자격
 * 판정으로 읽힐 여지가 남는다(제안의 보류는 **미달이 아니다**).
 */
describe('화면 B — 집합의 이름이 한 자리에서 온다 (18B D-8′ⓒ)', () => {
  it('머리 요약과 패널 소제목이 같은 이름을 쓴다', async () => {
    mocked.listSuggestions.mockResolvedValue({
      computedAt: COMPUTED_AT,
      rows: [SUGGESTION],
      total: 1,
      resultState: 'MATCHED',
    });
    renderScreen();

    const summary = await screen.findByTestId('home-header-summary');
    // 소제목은 제안 패널의 머리다 — 그 패널 안의 차례 줄과 **같은 묶음**에 있다.
    const panel = (await screen.findByTestId('suggestion-order')).closest('div');

    expect(summary.textContent).toContain(SUGGESTIONS_SET_NAME);
    expect(panel?.parentElement?.textContent ?? '').toContain(SUGGESTIONS_SET_NAME);
  });

  /** 집합의 **근거**를 말한다 — 감시 조건이 그 근거다. */
  it('이름이 집합의 근거를 말한다', () => {
    expect(SUGGESTIONS_SET_NAME).toContain('감시 조건');
  });

  /**
   * **「통과」를 쓰지 않는다** — 면허 판정의 어휘와 섞이면 화면이 하지 않은 판정을 했다고 말한다.
   * 그 낱말로 되돌리는 변이가 이 자리에서 붉는다.
   */
  it('판정의 낱말을 쓰지 않는다', () => {
    expect(SUGGESTIONS_SET_NAME).not.toContain('통과');
    expect(SUGGESTIONS_SET_NAME).not.toContain('자격');
  });
});

/**
 * **배너의 자리는 그대로다**(M18/18R-4 · 계약 E-2 — 이 화면은 바뀌지 않는다). 다른 세 화면이
 * 같은 차례로 배너를 들이는 라운드라, 이 화면의 그 차례도 단언으로 못박는다 — 그래야 「넷이
 * 같은 자리」가 한 자리에서만 참인 말이 되지 않는다.
 */
describe('시작하기 배너의 자리 (M18/18R-4 · D-4)', () => {
  it('머리 → 신선도 줄 → 배너 → 첫 내용', async () => {
    mocked.readOnboardingChecklist.mockResolvedValue({
      completed: [],
      pending: ['BUDGET_RANGE'],
      awaiting: [],
    });
    renderScreen();

    const banner = await screen.findByTestId('onboarding-banner');
    const root = screen.getByTestId('screen-home');
    const order = [...root.children].map((one) => one.getAttribute('data-testid') ?? '(무표지)');

    expect(order.slice(0, 3)).toStrictEqual(['home-header', 'data-freshness', 'onboarding-banner']);
    expect(order.length).toBeGreaterThan(3);
    expect(banner.parentElement).toBe(root);
  });
});
