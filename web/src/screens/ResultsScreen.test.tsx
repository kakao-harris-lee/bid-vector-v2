// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApiError } from '../api/apiError';
import { CARD_GRID_CLASS } from '../components/twoColumnShape';
import * as queries from '../api/queries';
import { absenceTextOf } from '../display/absence';
import { tabOf } from '../display/bidBoxDisplay';
import { BID_CASE_STATE_DISPLAY, NEXT_CHECKPOINT_DISPLAY } from '../display/caseDisplay';
import { VAT_TREATMENT_DISPLAY } from '../display/moneyDisplay';
import {
  GAP_STATE_DISPLAY,
  OUTCOME_AGREEMENT_DISPLAY,
  RECONCILED_OUTCOME_DISPLAY,
  RECONCILIATION_BLOCKER_DISPLAY,
  SUBMITTED_AMOUNT_ORIGIN_DISPLAY,
  TALLY_SUM_NOTE,
  recordedTallyCellsOf,
} from '../display/myBidResultDisplay';
import {
  OPENING_RESULT_STATE_DISPLAY,
  PROVISIONAL_RANK_ONE_DISPLAY,
  type OpeningResultState,
} from '../display/openingResultDisplay';
import {
  branchFreshnessTextOf,
  OPENING_FRESHNESS_UNKNOWN_TEXT,
  openingBranchOf,
} from '../display/freshnessDisplay';
import {
  DATA_SCOPE_HEADING,
  dataScopeSummaryTextOf,
  RESULT_PENDING_SLOTS,
  RESULT_STAGE,
  isResultStage,
} from '../display/resultDisplay';

import { screenSlots } from '../routes';
import { ResultsScreen } from './ResultsScreen';

vi.mock('../api/queries');

type BidCase = queries.BidCase;
type OpeningResultView = queries.OpeningResultView;
type MyBidCase = queries.MyBidCase;
type MyBidResults = queries.MyBidResults;

function bidCase(overrides: Partial<BidCase> = {}): BidCase {
  return {
    caseId: 51,
    noticeNumber: 'SYN-7E3-RESULT',
    noticeRound: '000',
    bidKind: 'REAL',
    state: 'AWAITING_OPENING',
    caseVersion: 3,
    nextCheckpointKind: 'OPENING',
    nextCheckpointAt: '2099-01-03T00:00:00Z',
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
    ...overrides,
  };
}

function opening(overrides: Partial<OpeningResultView> = {}): OpeningResultView {
  return {
    noticeNumber: 'SYN-7E3-RESULT',
    noticeRound: '000',
    state: 'NOT_OPENED_YET',
    participantCount: null,
    actualOpeningAt: null,
    observedAt: null,
    confirmedAwardAmountWon: null,
    confirmedAwardAmountCurrency: null,
    confirmedAwardAmountBasis: null,
    confirmedAwardAmountVatTreatment: null,
    confirmedAwardAmountProvenance: null,
    provisionalRankOneState: 'NOT_OBSERVED',
    provisionalRankOneDuplicateCount: null,
    provisionalRankOneBidAmountWon: null,
    provisionalRankOneBidAmountCurrency: null,
    provisionalRankOneBidAmountVatTreatment: null,
    provisionalRankOneBidRateFraction: null,
    provisionalRankOneObservedAt: null,
    ...overrides,
  };
}

/** 하네스 실측값(착수 보고 ③)을 기본값으로 — 오늘의 답은 「대사 판정 불가 · 차이 부재」다. */
function myBidCase(overrides: Partial<MyBidCase> = {}): MyBidCase {
  return {
    caseId: 51,
    noticeNumber: 'SYN-7E3-RESULT',
    noticeRound: '000',
    recordedState: 'AWAITING_OPENING',
    submittedAmountWon: 1_350_000_000,
    submittedAmountCurrency: 'KRW',
    submittedAmountVatTreatment: 'INCLUSIVE',
    submittedAmountOrigin: 'OPERATOR_ENTERED',
    chosenOptionRef: null,
    submittedAt: '2026-10-31T03:20:31.073Z',
    confirmedAt: '2026-10-31T03:20:31.082Z',
    openingState: 'NOT_OPENED_YET',
    confirmedAwardAmountWon: null,
    confirmedAwardAmountCurrency: null,
    confirmedAwardAmountBasis: null,
    confirmedAwardAmountVatTreatment: null,
    confirmedAwardAmountProvenance: null,
    reconciledOutcome: 'UNDECIDABLE',
    reconciliationBlocker: 'NOT_OPENED_YET',
    outcomeAgreement: 'NOT_COMPARABLE',
    gapState: 'AWARD_ABSENT',
    gapWon: null,
    gapCurrency: null,
    ...overrides,
  };
}

function myBidResults(
  cases: readonly MyBidCase[] = [myBidCase()],
  overrides: Partial<MyBidResults['aggregate']> = {},
): MyBidResults {
  return {
    cases: [...cases],
    aggregate: {
      sampleSize: cases.length,
      recordedRateState: 'ABSENT_NO_DECIDED_CASES',
      recordedAwardRate: null,
      recordedWonCount: 0,
      recordedLostCount: 0,
      recordedDenominator: 0,
      recordedFailedOrRebidCount: 0,
      recordedUndecidedCount: cases.length,
      reconciledRateState: 'ABSENT_NO_DECIDED_CASES',
      reconciledAwardRate: null,
      reconciledWonCount: 0,
      reconciledLostCount: 0,
      reconciledDenominator: 0,
      reconciledFailedOrRebidCount: 0,
      reconciledUndecidedCount: cases.length,
      reconciliationBlockers: ['NOT_OPENED_YET'],
      ...overrides,
    },
  };
}

function renderScreen() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const router = createMemoryRouter(
    [
      { path: '/results', element: <ResultsScreen /> },
      { path: '/bids', element: <p>입찰함 자리</p> },
      { path: '/notices/:noticeNumber/:noticeRound', element: <p>워크시트 자리</p> },
    ],
    { initialEntries: ['/results'] },
  );
  return render(
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
}

const mocked = vi.mocked(queries);

/**
 * 수집 신선도 — **두 갈래가 든 응답**(M18/18B D-2′). 공고 갈래를 함께 싣는 이유는 화면이 자기
 * 갈래만 고르는지를 재려는 것이다(한 갈래만 주면 그 단언이 공허하다).
 */
function freshness(overrides: Partial<queries.BranchFreshness> = {}): queries.DataFreshness {
  return {
    branches: [
      { branch: 'NOTICE_LIST', coveredThrough: '2026-12-08', lastRunAt: null, verdict: 'FRESH' },
      {
        branch: 'OPENING_RESULT_LIST',
        coveredThrough: '2026-12-01',
        lastRunAt: null,
        verdict: 'STALE',
        ...overrides,
      },
    ],
    notificationEvaluationUnavailableReason: 'RUN_LEDGER_ABSENT',
    supportedBusinessDivisions: ['SERVICE'],
    judgedQualificationAxes: ['QUAL_02_LICENSE'],
    unjudgedQualificationAxes: ['QUAL_08_REGION'],
    awardMethodScope: 'PUBLISHED_FLOOR_REQUIRED',
  };
}

beforeEach(() => {
  vi.resetAllMocks();
  mocked.readSession.mockResolvedValue({ csrf: 'csrf-value', expiresAt: '2099-01-01T00:00:00Z' });
  mocked.listBidCases.mockResolvedValue([bidCase()]);
  mocked.readOpeningResult.mockResolvedValue(opening());
  mocked.readMyBidResults.mockResolvedValue(myBidResults());
  mocked.readDataFreshness.mockResolvedValue(freshness());
});

afterEach(() => {
  cleanup();
});

describe('화면 E — 결과 단계 건만, 서버 상태 그대로', () => {
  it('실투찰 종류로 묻는다', async () => {
    renderScreen();

    await waitFor(() => expect(mocked.listBidCases).toHaveBeenCalledWith('REAL'));
  });

  it('결과 단계가 아닌 건은 보이지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([bidCase(), bidCase({ caseId: 52, state: 'WATCHING' })]);
    renderScreen();

    expect(await screen.findByTestId('result-case-51')).toBeTruthy();
    expect(screen.queryByTestId('result-case-52')).toBeNull();
  });

  it('상태 배지가 응답 상태의 문면이다', async () => {
    mocked.listBidCases.mockResolvedValue([bidCase({ state: 'UNDER_QUALIFICATION_REVIEW' })]);
    renderScreen();

    const badge = await screen.findByTestId('result-state-51');
    expect(badge.textContent ?? '').toContain(BID_CASE_STATE_DISPLAY.UNDER_QUALIFICATION_REVIEW.label);
  });

  /** D-7E3a-7 — 「없음」은 빈 칸이 아니라 **답**이다. */
  it('다음 확인 시점이 NONE 이면 「없음」을 답으로 그리고 시각 자리는 부재 어휘다', async () => {
    mocked.listBidCases.mockResolvedValue([
      bidCase({ state: 'WON', nextCheckpointKind: 'NONE', nextCheckpointAt: null }),
    ]);
    renderScreen();

    const kind = await screen.findByTestId('result-checkpoint-kind-51');
    expect(kind.textContent ?? '').toContain(NEXT_CHECKPOINT_DISPLAY.NONE.label);
    // 시각 칸의 없음도 **같은 말**이다(D-1 갱신) — 축어로 적어 글자가 바뀌면 여기가 먼저 틀린다.
    expect(screen.getByTestId('result-checkpoint-at-51').textContent ?? '').toBe(absenceTextOf('notSent'));
  });

  it('시점이 있으면 서버가 준 값 그대로 그린다 — 남은 날을 세지 않는다', async () => {
    renderScreen();

    const at = await screen.findByTestId('result-checkpoint-at-51');
    // M9 D-1 — 보이는 글자는 KST 표기이고, 기계 가독 칸은 원문을 그대로 든다.
    expect(at.textContent ?? '').toBe('2099-01-03 09:00');
    expect(at.getAttribute('dateTime')).toBe('2099-01-03T00:00:00Z');
  });

  /**
   * **머리글이 화면의 이름이다**(L-18 · 지침 §4 「그대로 두는 말」 · cr r2 LOW F).
   *
   * 정본은 **라우트 표의 `label`** 이다. 화면이 그 표를 import 하면 화면 → 표 → 화면 고리가
   * 생기므로 화면은 글자로 적고, **등식은 test 가 든다**(test 파일은 그 고리에 들지 않는다 —
   * `routes.test.ts` 가 이미 그 표를 읽는다).
   *
   * 폴백을 두지 않는다: 그 슬롯이 없으면 **던진다**. 이름만 좁히는 판은 「결과 요약」으로 바꿔도
   * 초록이었다(r2 의 실측) — 등식이 그 자리를 닫는다.
   */
  it('머리글이 라우트 표의 라벨과 같다', async () => {
    const slot = screenSlots.find((one) => one.id === 'results');
    if (slot === undefined) {
      throw new Error('라우트 표에 결과 화면 슬롯이 없다 — 등식의 한쪽이 비었다');
    }
    renderScreen();

    // 머리글의 **제목 자리**를 잡는다 — 요약 줄은 그 상자 안의 형제다.
    expect((await screen.findByTestId('results-header-title')).textContent).toBe(slot.label);
  });

  it('건이 없으면 빈 얼굴이고 「결과가 없다」로 접지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    renderScreen();

    expect(await screen.findByTestId('results-empty')).toBeTruthy();
  });

  /**
   * **빈 얼굴의 걸음이 사실이어야 한다**(M18/18A · 사후 리뷰 M-7).
   *
   * 리디자인은 「개찰 대기로 넘기면」을 지우고 「투찰을 기록하면」만 남겼다 — 그러면 운영자가
   * 기록을 하고 돌아와도 화면이 비어 있다. 기대값을 **`RESULT_STAGE` 표에서 유도**하므로
   * 문구가 표와 갈리면 붉는다: 기록만으로 서는 상태가 아니고(`BID_RECORDED: false`), 서는
   * 첫 상태의 이름(`AWAITING_OPENING` → 「개찰 대기」)이 문면에 들어야 한다.
   */
  it('빈 얼굴의 걸음이 결과 단계 표와 맞는다', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    renderScreen();

    const why = (await screen.findByTestId('results-empty')).textContent ?? '';

    // 표에서 유도한다 — 수를 손으로 적지 않는다.
    expect(isResultStage('BID_RECORDED'), '기록만으로 이 화면에 선다면 이 단언이 공허하다').toBe(false);
    expect(isResultStage('AWAITING_OPENING')).toBe(true);
    const firstShownState = (Object.keys(RESULT_STAGE) as (keyof typeof RESULT_STAGE)[]).find(
      (state) => RESULT_STAGE[state],
    );
    expect(firstShownState).toBe('AWAITING_OPENING');
    expect(why).toContain(BID_CASE_STATE_DISPLAY[firstShownState!].label);
    // 기록 **하나로** 선다고 말하지 않는다(그 꼴이 리디자인이 만든 어긋남이다).
    expect(why).not.toMatch(/투찰을 기록하면 (이곳|여기)/u);
  });

  /** 빈 얼굴이 **다음 걸음**을 준다(M13/13D, 항목 7) — 사유는 이미 있었고 길이 없었다. */
  it('빈 얼굴이 그 걸음을 걷는 자리로 가는 길을 준다', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    renderScreen();

    const empty = await screen.findByTestId('results-empty');
    expect(within(empty).getByTestId('results-empty-action').getAttribute('href')).toBe('/bids');
  });

  it('세션이 없다는 답에는 로그인 얼굴이다 — 재시도 얼굴이 아니다', async () => {
    mocked.readSession.mockResolvedValue(null);
    mocked.listBidCases.mockRejectedValue(new ApiError(401, 'UNAUTHENTICATED'));
    renderScreen();

    expect(await screen.findByTestId('signed-out')).toBeTruthy();
  });
});

describe('개찰 결과 — 아홉 갈래를 접지 않는다 (D-7E3a-7)', () => {
  const STATES = Object.keys(OPENING_RESULT_STATE_DISPLAY) as readonly OpeningResultState[];

  it.each(STATES)('%s 가 자기 문면으로 그려진다', async (state) => {
    mocked.readOpeningResult.mockResolvedValue(opening({ state }));
    renderScreen();

    const badge = await screen.findByTestId('opening-state-51');
    expect(badge.textContent ?? '').toContain(OPENING_RESULT_STATE_DISPLAY[state].label);
  });

  it('번호와 차수 **둘 다**로 묻는다 — 차수를 기본값으로 접지 않는다', async () => {
    renderScreen();

    await waitFor(() => expect(mocked.readOpeningResult).toHaveBeenCalledWith('SYN-7E3-RESULT', '000'));
  });

  it('잠정 축의 상태도 서버 값의 문면이다', async () => {
    mocked.readOpeningResult.mockResolvedValue(opening({ provisionalRankOneState: 'RANK_DUPLICATED' }));
    renderScreen();

    const badge = await screen.findByTestId('provisional-state-51');
    expect(badge.textContent ?? '').toContain(PROVISIONAL_RANK_ONE_DISPLAY.RANK_DUPLICATED.label);
  });
});

describe('잠정은 확정 자리에 서지 않는다 (SET-02)', () => {
  const PROVISIONAL_ONLY = {
    state: 'OPENED',
    provisionalRankOneState: 'DETERMINED',
    provisionalRankOneBidAmountWon: 1_310_000_000,
    provisionalRankOneBidAmountCurrency: 'KRW',
    provisionalRankOneBidAmountVatTreatment: 'INCLUSIVE',
    provisionalRankOneBidRateFraction: '0.87745',
  } as const;

  /**
   * **이 slice 가 막는 핵심 오표시.** 잠정 1위 금액이 관측됐고 확정 낙찰가는 아직 없는 답에서,
   * 확정 칸에 그 숫자가 나타나면 운영자는 낙찰가를 안다고 믿는다.
   */
  it('잠정만 관측된 답에서 확정 낙찰가 칸에 그 숫자가 없다', async () => {
    mocked.readOpeningResult.mockResolvedValue(opening(PROVISIONAL_ONLY));
    renderScreen();

    const confirmed = (await screen.findByTestId('confirmed-award-51')).textContent ?? '';
    expect(confirmed).not.toContain('1,310,000,000');
    expect(confirmed).not.toContain('1310000000');
    expect(confirmed).toContain(absenceTextOf('notSent'));
  });

  it('그 잠정 금액은 잠정 칸에 통화·과세와 함께 선다', async () => {
    mocked.readOpeningResult.mockResolvedValue(opening(PROVISIONAL_ONLY));
    renderScreen();

    const provisional = (await screen.findByTestId('provisional-award-51')).textContent ?? '';
    expect(provisional).toContain('1,310,000,000');
    // 통화도 **표의 문면**이다(M9 D-3) — 앞 판은 `KRW` 가 그대로 섰다.
    expect(provisional).toContain('원');
    expect(provisional, '원문 토큰이 그대로 섰다').not.toContain('KRW');
    // 과세는 **표의 문면**이다(r1 CR M-1) — 운영자가 화면 C 에서 고른 말과 같은 말이어야 한다.
    expect(provisional).toContain(VAT_TREATMENT_DISPLAY.INCLUSIVE.label);
    expect(provisional, '원문 토큰이 그대로 섰다').not.toContain('INCLUSIVE');
  });

  it('투찰율은 서버 표기 그대로다', async () => {
    mocked.readOpeningResult.mockResolvedValue(opening(PROVISIONAL_ONLY));
    renderScreen();

    const rate = await screen.findByTestId('provisional-rate-51');
    expect(rate.textContent ?? '').toContain('0.87745');
  });

  it('확정이 다 오면 다섯 칸과 함께 선다', async () => {
    mocked.readOpeningResult.mockResolvedValue(
      opening({
        state: 'OPENED',
        confirmedAwardAmountWon: 1_350_000_000,
        confirmedAwardAmountCurrency: 'KRW',
        confirmedAwardAmountBasis: 'BASE_AMOUNT',
        confirmedAwardAmountVatTreatment: 'INCLUSIVE',
        confirmedAwardAmountProvenance: 'PUBLISHED',
      }),
    );
    renderScreen();

    const confirmed = (await screen.findByTestId('confirmed-award-51')).textContent ?? '';
    expect(confirmed).toContain('1,350,000,000');
    // 다섯 칸 전부 **표의 문면**이다(M9 D-3) — 앞 판은 통화·basis·provenance 가 원문이었다.
    expect(confirmed).toContain('원');
    expect(confirmed).toContain('기초금액');
    expect(confirmed).toContain('공고 게시값');
    for (const token of ['KRW', 'BASE_AMOUNT', 'PUBLISHED']) {
      expect(confirmed, `${token} 이 화면에 남았다`).not.toContain(token);
    }
    /**
     * **다섯 칸을 말하면 다섯을 재야 한다**(r2 CR M-1). 앞 판은 셋만 보아서, 이 자리의 과세를
     * 원문 토큰으로 되돌리는 변이가 **667 passed** 로 지나갔다(재현함). 통화·과세가 빠져 있었다.
     */
    expect(confirmed).toContain(VAT_TREATMENT_DISPLAY.INCLUSIVE.label);
    expect(confirmed, '원문 토큰이 그대로 섰다').not.toContain('INCLUSIVE');
  });

  /** 반쯤 온 금액은 **숫자를 그리지 않는다** — 통화·basis 없는 금액은 해석되지 않는다. */
  it('확정 칸이 반쯤 오면 숫자 대신 그 사실과 빠진 칸을 말한다', async () => {
    mocked.readOpeningResult.mockResolvedValue(
      opening({
        state: 'OPENED',
        confirmedAwardAmountWon: 1_350_000_000,
        confirmedAwardAmountCurrency: 'KRW',
        confirmedAwardAmountBasis: null,
        confirmedAwardAmountVatTreatment: 'INCLUSIVE',
        confirmedAwardAmountProvenance: 'PUBLISHED',
      }),
    );
    renderScreen();

    const confirmed = (await screen.findByTestId('confirmed-award-51')).textContent ?? '';
    expect(confirmed).not.toContain('1,350,000,000');
    expect(confirmed).toContain('confirmedAwardAmountBasis');
  });
});

describe('E 는 읽기 화면이다 (D-7E3a-8)', () => {
  /**
   * 전이는 D 하나가 든다 — 전이표의 사본이 둘이 되면 갈리고, 여정 ④⑤ 가 같은 건을 민다.
   * 이 단언은 **그 결정이 코드에 남아 있는지**를 본다.
   */
  it('결과 기록 전이를 부르는 자리가 화면에 없다', async () => {
    mocked.listBidCases.mockResolvedValue([bidCase({ state: 'OPENED_PROVISIONAL_FIRST' })]);
    renderScreen();
    await screen.findByTestId('result-case-51');

    for (const label of [/개찰 대기로/u, /개찰 결과 기록/u, /적격심사 중으로/u, /결과 기록/u, /보내기/u]) {
      expect(screen.queryByRole('button', { name: label }), `${String(label)} 버튼이 E 에 있다`).toBeNull();
    }
    expect(mocked.awaitOpening).not.toHaveBeenCalled();
    expect(mocked.recordOpening).not.toHaveBeenCalled();
    expect(mocked.enterQualificationReview).not.toHaveBeenCalled();
    expect(mocked.recordOutcome).not.toHaveBeenCalled();
  });

  it('다음 행동은 입찰함과 워크시트로 가는 링크 둘이다', async () => {
    renderScreen();
    const card = within(await screen.findByTestId('result-case-51'));

    // **그 건이 보이는 탭으로** 보낸다(r1 M-2) — 맨 `/bids` 는 첫 탭을 열고 결과 단계 건은
    // 거기 없다. 탭 id 는 D 의 표에서 오고 spec 이 지어내지 않는다.
    expect(card.getByRole('link', { name: /입찰함/u }).getAttribute('href')).toBe(
      `/bids?tab=${tabOf('AWAITING_OPENING')}`,
    );
    expect(card.getByRole('link', { name: /워크시트/u }).getAttribute('href')).toBe(
      '/notices/SYN-7E3-RESULT/000',
    );
  });
});

describe('링크가 그 건의 탭을 싣는다 (r1 M-2)', () => {
  it.each([
    ['OPENED_PROVISIONAL_FIRST', 'under-review'],
    ['WON', 'closed'],
    ['AWAITING_OPENING', 'awaiting-opening'],
  ] as const)('%s 는 %s 탭으로 보낸다', async (state, tab) => {
    mocked.listBidCases.mockResolvedValue([bidCase({ state })]);
    renderScreen();

    const card = within(await screen.findByTestId('result-case-51'));
    expect(card.getByRole('link', { name: /입찰함/u }).getAttribute('href')).toBe(`/bids?tab=${tab}`);
  });

  /** 세 상태가 **서로 다른 탭**으로 간다 — 한 값으로 굳어 있으면 위 표가 공허하다. */
  it('상태가 다르면 탭도 다르다', () => {
    expect(new Set([tabOf('AWAITING_OPENING'), tabOf('WON'), tabOf('OPENED_PROVISIONAL_FIRST')]).size).toBe(3);
  });
});

describe('다루지 않는 자리 (D-7E3a-3 → M7/7E-3b)', () => {
  it('남은 자리가 사유와 함께 뜨고 입력칸·버튼이 없다', async () => {
    renderScreen();
    const slots = within(await screen.findByTestId('results-pending'));

    for (const slot of RESULT_PENDING_SLOTS) {
      expect(slots.getByTestId(`pending-${slot.id}`).textContent ?? '', `${slot.id} 자리가 없다`).toContain(
        slot.label,
      );
    }
    expect(slots.queryAllByRole('button')).toStrictEqual([]);
    expect(slots.queryAllByRole('textbox')).toStrictEqual([]);
  });

  /**
   * **앞 판의 단언을 바꿔치운 자리**다. 7E-3a 는 「`pending-win-rate` 에 숫자가 없다」로 「목록을
   * 세어 집계를 지어내지 않는다」를 잠갔다. 그 자리는 이제 집계 절이 받았으므로 단언을 지우지
   * 않고 **같은 주장의 새 모양**으로 옮긴다: 서버가 분모 0 을 말하면 화면에도 비율 숫자가 없다.
   */
  it('서버가 분모 0 을 말하면 화면에 비율 숫자가 없다 — 목록을 세어 짓지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([
      bidCase({ caseId: 51, state: 'WON' }),
      bidCase({ caseId: 52, state: 'LOST' }),
    ]);
    mocked.readMyBidResults.mockResolvedValue(
      myBidResults([myBidCase({ caseId: 51 }), myBidCase({ caseId: 52 })]),
    );
    renderScreen();

    const aggregate = await screen.findByTestId('results-aggregate');
    expect(within(aggregate).queryByTestId('rate-value-recorded'), '분모 0 인데 비율 값을 그렸다').toBeNull();
    expect(aggregate.textContent ?? '').not.toMatch(/\d+(\.\d+)?\s*%/u);
  });

  /** 7E-3b 가 채운 다섯은 **빈 자리 목록에서 사라졌다** — 값 옆에 「준비 중」이 함께 서지 않는다. */
  it('7E-3b 가 채운 자리의 빈 칸이 남아 있지 않다', async () => {
    renderScreen();
    await screen.findByTestId('results-pending');

    for (const id of ['my-bid-amount', 'award-difference', 'chosen-plan', 'reconciliation', 'win-rate']) {
      expect(screen.queryByTestId(`pending-${id}`), `${id} 가 아직 빈 자리로 있다`).toBeNull();
    }
  });
});

describe('대사 절 — 내 투찰가 · 고른 안 · 차이 · 판정 (D-7E3b-1·7)', () => {
  it('목록과 같은 화면에서 결과 조회를 한 번 부른다', async () => {
    renderScreen();

    await waitFor(() => expect(mocked.readMyBidResults).toHaveBeenCalledTimes(1));
  });

  /**
   * 투찰 금액 칸은 **넷이고 전부 non-null** 이다(D-7E3b-7 ⒝ — `basis` 가 없다). 세 갈래 읽기가
   * 적용될 자리가 아니라 숫자와 부속 칸이 함께 선다.
   */
  it('내 투찰가가 통화·과세와 함께 선다', async () => {
    renderScreen();

    const amount = (await screen.findByTestId('submitted-amount-51')).textContent ?? '';
    expect(amount).toContain('1,350,000,000');
    // 통화도 **표의 문면**이다(D-3) — 이 칸이 r1 리뷰 H-1 의 두 자리 중 하나였다.
    expect(amount).toContain('원');
    expect(amount, '원문 토큰이 그대로 섰다').not.toContain('KRW');
    /**
     * **같은 값에 두 말을 두지 않는다**(r1 CR M-1 · v L-2). 운영자는 화면 C 에서 「부가세 포함」을
     * 고르는데 앞 판은 여기서 `INCLUSIVE` 를 돌려줬다 — 자기가 고른 값을 못 알아본다.
     */
    expect(amount).toContain(VAT_TREATMENT_DISPLAY.INCLUSIVE.label);
    expect(amount, '원문 토큰이 그대로 섰다').not.toContain('INCLUSIVE');
  });

  /** 「고른 안」은 **빈칸이 아니라 상태**다 — 오늘의 답은 「메뉴에서 고른 것이 아님」이다. */
  it('고른 안이 빈칸이 아니라 출처 상태로 선다', async () => {
    renderScreen();

    const chosen = (await screen.findByTestId('chosen-option-51')).textContent ?? '';
    expect(chosen).toContain(SUBMITTED_AMOUNT_ORIGIN_DISPLAY.OPERATOR_ENTERED.label);
    expect(chosen.trim().length).toBeGreaterThan(0);
  });

  it('차이가 서지 않으면 그 상태가 답이고 숫자가 없다', async () => {
    renderScreen();

    const gap = (await screen.findByTestId('award-gap-51')).textContent ?? '';
    expect(gap).toContain(GAP_STATE_DISPLAY.AWARD_ABSENT.label);
    expect(gap).not.toMatch(/\d/u);
  });

  it('차이가 서면 음수 부호까지 그대로 그린다', async () => {
    mocked.readMyBidResults.mockResolvedValue(
      myBidResults([myBidCase({ gapState: 'COMPUTED', gapWon: -40_000_000, gapCurrency: 'KRW' })]),
    );
    renderScreen();

    const gap = (await screen.findByTestId('award-gap-51')).textContent ?? '';
    expect(gap).toContain('-40,000,000');
    // 같은 사유로 이 칸도 표의 문면이다(r1 리뷰 H-1 의 둘째 자리).
    expect(gap).toContain('원');
    expect(gap, '원문 토큰이 그대로 섰다').not.toContain('KRW');
  });

  /** **판정 불가는 패찰이 아니다** — 사유가 함께 서야 운영자가 기다릴지 말지를 안다. */
  it('판정 불가가 자기 문면과 사유로 선다 — 패찰 문면이 아니다', async () => {
    renderScreen();

    const verdict = (await screen.findByTestId('reconciled-outcome-51')).textContent ?? '';
    expect(verdict).toContain(RECONCILED_OUTCOME_DISPLAY.UNDECIDABLE.label);
    expect(verdict).not.toContain(RECONCILED_OUTCOME_DISPLAY.LOST.label);
    expect(screen.getByTestId('reconciliation-blocker-51').textContent ?? '').toContain(
      RECONCILIATION_BLOCKER_DISPLAY.NOT_OPENED_YET.label,
    );
  });

  /** 사유는 **판정 불가일 때만** 값이 있다(계약) — 결말이 선 건에 사유 자리를 만들지 않는다. */
  it('판정이 선 건에는 사유 자리가 없다', async () => {
    mocked.readMyBidResults.mockResolvedValue(
      myBidResults([myBidCase({ reconciledOutcome: 'LOST', reconciliationBlocker: null })]),
    );
    renderScreen();

    expect((await screen.findByTestId('reconciled-outcome-51')).textContent ?? '').toContain(
      RECONCILED_OUTCOME_DISPLAY.LOST.label,
    );
    expect(screen.queryByTestId('reconciliation-blocker-51')).toBeNull();
  });

  it('운영자 기록과의 일치가 자기 칸으로 선다', async () => {
    mocked.readMyBidResults.mockResolvedValue(
      myBidResults([myBidCase({ recordedState: 'WON', reconciledOutcome: 'LOST', outcomeAgreement: 'DISAGREE' })]),
    );
    renderScreen();

    expect((await screen.findByTestId('outcome-agreement-51')).textContent ?? '').toContain(
      OUTCOME_AGREEMENT_DISPLAY.DISAGREE.label,
    );
  });

  /**
   * **두 축을 한 값으로 접지 않는다**(D-7C5B-3). 운영자 기록은 카드 머리의 상태 배지가, 서버
   * 대사는 이 절의 판정 배지가 든다 — 어긋나도 어느 쪽도 상대를 덮지 않는다.
   */
  it('운영자 기록과 서버 대사가 어긋나도 둘 다 보인다', async () => {
    mocked.listBidCases.mockResolvedValue([bidCase({ state: 'WON' })]);
    mocked.readMyBidResults.mockResolvedValue(
      myBidResults([myBidCase({ recordedState: 'WON', reconciledOutcome: 'LOST', outcomeAgreement: 'DISAGREE' })]),
    );
    renderScreen();

    const card = within(await screen.findByTestId('result-case-51'));
    expect(card.getByTestId('result-state-51').textContent ?? '').toContain(BID_CASE_STATE_DISPLAY.WON.label);
    expect(card.getByTestId('reconciled-outcome-51').textContent ?? '').toContain(
      RECONCILED_OUTCOME_DISPLAY.LOST.label,
    );
  });

  /**
   * **운영자 기록 축도 두 출처다**(CR r1 L-1 · v r1 L-6) — 카드 머리는 목록 응답, 대사 절은
   * 결과 조회. 개찰 축과 같은 대접을 받으므로 어긋나면 **둘 다** 보인다(한쪽이 상대를 덮지
   * 않는다). 앞 판은 이 칸을 전수 표에서 「카드 머리가 이미 그린다」로 빼 두 출처를 접었다.
   */
  it('내 기록 축이 두 응답에서 어긋나면 두 자리가 각자의 값을 보인다', async () => {
    mocked.listBidCases.mockResolvedValue([bidCase({ state: 'WON' })]);
    mocked.readMyBidResults.mockResolvedValue(
      myBidResults([myBidCase({ recordedState: 'UNDER_QUALIFICATION_REVIEW' })]),
    );
    renderScreen();

    const card = within(await screen.findByTestId('result-case-51'));
    expect(card.getByTestId('result-state-51').textContent ?? '').toContain(BID_CASE_STATE_DISPLAY.WON.label);
    expect(card.getByTestId('judged-recorded-state-51').textContent ?? '').toContain(
      BID_CASE_STATE_DISPLAY.UNDER_QUALIFICATION_REVIEW.label,
    );
  });

  /**
   * 대사 절의 확정 낙찰가도 **같은 표**를 읽는다(r2 CR M-1) — 전수 표는 **자리**만 보므로 그
   * 칸을 원문 토큰으로 되돌리는 변이가 초록이었다.
   */
  it('판정이 본 확정 낙찰가의 과세도 표 문면이다', async () => {
    mocked.readMyBidResults.mockResolvedValue(
      myBidResults([
        myBidCase({
          confirmedAwardAmountWon: 1_310_000_000,
          confirmedAwardAmountCurrency: 'KRW',
          confirmedAwardAmountBasis: 'BASE_AMOUNT',
          confirmedAwardAmountVatTreatment: 'INCLUSIVE',
          confirmedAwardAmountProvenance: 'PUBLISHED',
        }),
      ]),
    );
    renderScreen();

    const judged = (await screen.findByTestId('judged-confirmed-award-51')).textContent ?? '';
    expect(judged).toContain('1,310,000,000');
    expect(judged).toContain(VAT_TREATMENT_DISPLAY.INCLUSIVE.label);
    expect(judged, '원문 토큰이 그대로 섰다').not.toContain('INCLUSIVE');
  });

  /**
   * **개찰 축은 두 출처가 따로 선다**(D-7E3b-9). `readOpeningResult` 가 카드의 개찰 절을, 대사
   * 응답의 `openingState` 가 「판정이 본 입력」을 든다 — 어긋나면 둘 다 보인다(접지 않는다).
   */
  it('개찰 축이 어긋나면 두 자리가 각자의 값을 보인다', async () => {
    mocked.readOpeningResult.mockResolvedValue(opening({ state: 'OPENED' }));
    mocked.readMyBidResults.mockResolvedValue(myBidResults([myBidCase({ openingState: 'NOT_COLLECTED' })]));
    renderScreen();

    expect((await screen.findByTestId('opening-state-51')).textContent ?? '').toContain(
      OPENING_RESULT_STATE_DISPLAY.OPENED.label,
    );
    expect(screen.getByTestId('judged-opening-state-51').textContent ?? '').toContain(
      OPENING_RESULT_STATE_DISPLAY.NOT_COLLECTED.label,
    );
  });

  /**
   * 카드 ⊆ `cases[]` 는 **전이표의 성질**이지 타입이 아니다(D-7E3b-7 ⒞). 짝이 없으면 칸을
   * 비우지 않고 사유 한 줄을 적는다 — 빈 칸은 「값이 없다」로 읽혀 거짓말이 된다.
   */
  it('결과 조회에 그 건이 없으면 사유 한 줄이고 칸을 비우지 않는다', async () => {
    mocked.readMyBidResults.mockResolvedValue(myBidResults([myBidCase({ caseId: 99 })]));
    renderScreen();

    expect(await screen.findByTestId('result-missing-51')).toBeTruthy();
    expect(screen.queryByTestId('submitted-amount-51'), '짝이 없는데 투찰가 칸을 그렸다').toBeNull();
  });

  /**
   * 한 건에 행이 둘이면 **고르지 않는다**(CR r1 L-4). 하나를 골라 그리면 운영자는 어느 쪽인지
   * 모른 채 값을 믿는다 — 계약이 깨졌을 때 숫자가 아니라 진단을 내는 이 slice 의 규율이다.
   */
  it('결과 조회가 한 건에 행을 둘 내면 고르지 않고 사유를 적는다', async () => {
    mocked.readMyBidResults.mockResolvedValue(
      myBidResults([
        myBidCase({ submittedAmountWon: 1_350_000_000 }),
        myBidCase({ submittedAmountWon: 999 }),
      ]),
    );
    renderScreen();

    expect((await screen.findByTestId('result-ambiguous-51')).textContent ?? '').toContain('2');
    expect(screen.queryByTestId('submitted-amount-51'), '모호한데 한 행을 골라 그렸다').toBeNull();
  });

  /**
   * **적재 중을 「없다」로 접지 않는다.** 「아직 안 왔다」와 「조회에 그 건이 없다」를 한
   * `undefined` 로 접으면 카드가 적재 중에도 「이 건이 없습니다」를 적고, 그것은 거짓이다 —
   * 운영자는 자기 기록이 사라진 줄 안다.
   */
  it('결과 조회가 적재 중이면 로딩이고 「이 건이 없다」가 아니다', async () => {
    mocked.readMyBidResults.mockReturnValue(new Promise<MyBidResults>(() => {}));
    renderScreen();

    // 양성 표지(로딩)를 먼저 기다린 뒤 음성 단언을 한다.
    expect(await screen.findByTestId('my-bid-loading-51')).toBeTruthy();
    expect(screen.queryByTestId('result-missing-51'), '적재 중을 「건이 없다」로 접었다').toBeNull();
    expect(screen.queryByTestId('reconciled-outcome-51'), '적재 중에 판정을 지어냈다').toBeNull();
  });

  it('결과 조회만 실패하면 카드는 남고 대사 절만 오류 얼굴이다', async () => {
    mocked.readMyBidResults.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    expect(await screen.findByTestId('my-bid-results-error')).toBeTruthy();
    expect(screen.getByTestId('result-case-51'), '카드가 통째로 사라졌다').toBeTruthy();
    expect(screen.queryByTestId('reconciled-outcome-51'), '조회 실패에 판정을 지어냈다').toBeNull();
    /**
     * **못 읽은 것을 「없다」로 접지 않는다**(v r1 M-3). 이 단언이 없어 `FAILED` → `MISSING`
     * 변이가 초록이었다(재현함) — 그러면 조회 500 에서 카드마다 「투찰 기록이 없는 건입니다」가
     * 서고 그것은 거짓이다. 적재 중 축(변이 E)에서 막은 것과 같은 꼴이 오류 축에 남아 있었다.
     */
    expect(screen.queryByTestId('result-missing-51'), '못 읽은 것을 「건이 없다」로 접었다').toBeNull();
  });
});

/**
 * **칸의 자리만이 아니라 값을 잰다**(v r1 L-3). 칸 전수 표는 「그 자리가 화면에 있는가」까지만
 * 보므로, 두 시각 칸이 **서로의 값**을 그리는 변이(N6)가 초록이었다 — 두 값은 다른 사실이다
 * (운영자의 진술 vs 서버가 그 사실을 확인한 시각).
 */
describe('시각 두 칸이 서로의 값을 그리지 않는다 (v r1 L-3)', () => {
  const SUBMITTED = '2026-10-31T03:20:31.073Z';
  const CONFIRMED = '2026-10-31T03:20:31.082Z';

  it('낸 시각과 확인 시각이 각자의 값이다', async () => {
    mocked.readMyBidResults.mockResolvedValue(
      myBidResults([myBidCase({ submittedAt: SUBMITTED, confirmedAt: CONFIRMED })]),
    );
    renderScreen();

    // **두 칸이 각자의 값**이라는 주장은 그대로다 — 비교 대상만 KST 표기로 바뀐다(M9 D-1).
    // 둘은 11초 차이라 분까지 자르면 같은 글자가 된다. 그래서 **기계 가독 칸**으로 가린다.
    expect((await screen.findByTestId('submitted-at-51')).getAttribute('dateTime')).toBe(SUBMITTED);
    expect(screen.getByTestId('confirmed-at-51').getAttribute('dateTime')).toBe(CONFIRMED);
    expect((await screen.findByTestId('submitted-at-51')).textContent ?? '').toBe('2026-10-31 12:20');
  });
});

/**
 * **칸의 전수**(7E-3a r1 CR M-3 의 선례). 계약이 주는 칸을 화면이 버리지 않는다 — 계약에 칸이
 * 늘면 `satisfies` 가 컴파일에서, 키 집합 등식이 값 쪽에서 먼저 틀린다.
 */
describe('결과 응답의 칸 전수 (D-7E3b-3)', () => {
  /** 칸 → 그것을 싣는 testId 접두. `KEY` 는 **대응 키**(값 칸이 아니다 — CR r1 L-1). */
  const FIELD_PLACEMENT = {
    caseId: 'KEY',
    noticeNumber: 'KEY',
    noticeRound: 'KEY',
    // **대응 키가 아니라 값 칸이다**(CR r1 L-1) — 카드 머리의 배지는 *목록 응답*의 상태이고
    // 이것은 결과 조회가 본 같은 축이다. 둘을 한 표지로 묶으면 두 출처가 접힌다.
    recordedState: 'judged-recorded-state',
    submittedAmountWon: 'submitted-amount',
    submittedAmountCurrency: 'submitted-amount',
    submittedAmountVatTreatment: 'submitted-amount',
    submittedAmountOrigin: 'chosen-option',
    chosenOptionRef: 'chosen-option',
    submittedAt: 'submitted-at',
    confirmedAt: 'confirmed-at',
    openingState: 'judged-opening-state',
    confirmedAwardAmountWon: 'judged-confirmed-award',
    confirmedAwardAmountCurrency: 'judged-confirmed-award',
    confirmedAwardAmountBasis: 'judged-confirmed-award',
    confirmedAwardAmountVatTreatment: 'judged-confirmed-award',
    confirmedAwardAmountProvenance: 'judged-confirmed-award',
    reconciledOutcome: 'reconciled-outcome',
    reconciliationBlocker: 'reconciliation-blocker',
    outcomeAgreement: 'outcome-agreement',
    gapState: 'award-gap',
    gapWon: 'award-gap',
    gapCurrency: 'award-gap',
  } as const satisfies Record<keyof MyBidCase, string>;

  it('표의 키 집합이 계약 칸 전수와 같다', () => {
    expect(Object.keys(FIELD_PLACEMENT).sort()).toStrictEqual(Object.keys(myBidCase()).sort());
  });

  it('키가 아닌 칸은 전부 화면에 자리가 있다', async () => {
    renderScreen();
    await screen.findByTestId('reconciled-outcome-51');

    const places = new Set(Object.values(FIELD_PLACEMENT).filter((one) => one !== 'KEY'));
    for (const place of places) {
      expect(screen.queryByTestId(`${place}-51`), `${place} 자리가 화면에 없다`).not.toBeNull();
    }
  });
});

/**
 * 세 얼굴 중 **빈 얼굴만** 잠겨 있던 자리(r1 CR M-2 · v M-2·M-3). 적재 중을 빈 얼굴로 접거나
 * 개찰 조회 실패를 「아직 개찰 전」으로 접는 변이가 모두 초록이었다.
 */
describe('로딩·오류 얼굴 (r1 CR M-2 · v M-2·M-3)', () => {
  it('적재 중에는 로딩 얼굴이고 빈 얼굴이 **아니다**', async () => {
    mocked.listBidCases.mockReturnValue(new Promise<readonly BidCase[]>(() => {}));
    renderScreen();

    // 양성 표지(로딩)를 먼저 기다린 뒤 음성 단언을 한 번 한다.
    expect(await screen.findByTestId('results-loading')).toBeTruthy();
    expect(screen.queryByTestId('results-empty'), '적재 중을 「건이 없다」로 접었다').toBeNull();
    expect(screen.queryByTestId('results-tiles'), '아직 모른 개찰 대기 수를 0 으로 그렸다').toBeNull();
  });

  it('목록이 실패하면 오류 얼굴이고 「다시 시도」가 다시 읽는다', async () => {
    mocked.listBidCases.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    expect(await screen.findByTestId('results-error')).toBeTruthy();
    expect(screen.queryByTestId('results-empty'), '오류를 「건이 없다」로 접었다').toBeNull();

    const before = mocked.listBidCases.mock.calls.length;
    fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));
    await waitFor(() => expect(mocked.listBidCases.mock.calls.length).toBeGreaterThan(before));
  });

  /** 이 slice 고유의 모양 — **카드는 남고 개찰 절만** 오류다(건 상태는 다른 응답이 준다). */
  it('개찰 조회만 실패하면 카드는 남고 개찰 절만 오류 얼굴이다', async () => {
    mocked.readOpeningResult.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    /**
     * **대사 절도 개찰 축을 낸다**(M7/7E-3b · D-7E3b-9) — 그 값은 다른 operation 의 답이라
     * 지어낸 것이 아니다. 아래 전문 스캔이 뜻을 가지려면 두 출처의 값이 **달라야** 하므로 이
     * 건의 대사 축을 다른 갈래로 둔다. 같은 값으로 두면 스캔이 정당한 값에 걸려, 「실패를 아직
     * 개찰 전으로 접었다」를 더 이상 재지 못한다.
     */
    mocked.readMyBidResults.mockResolvedValue(
      myBidResults([myBidCase({ openingState: 'NOT_COLLECTED', reconciliationBlocker: 'NOT_COLLECTED' })], {
        reconciliationBlockers: ['NOT_COLLECTED'],
      }),
    );
    renderScreen();

    expect(await screen.findByTestId('opening-error-51')).toBeTruthy();
    expect(screen.getByTestId('result-case-51'), '카드가 통째로 사라졌다').toBeTruthy();
    expect(screen.getByTestId('result-state-51').textContent ?? '').toContain(
      BID_CASE_STATE_DISPLAY.AWAITING_OPENING.label,
    );
    // **실패를 「아직 개찰 전」으로 접지 않는다** — 아홉 갈래를 접지 않는 술어가 오류 경로에도 선다.
    expect(screen.queryByTestId('opening-state-51'), '조회 실패에 개찰 상태를 지어냈다').toBeNull();
    const body = document.body.textContent ?? '';
    expect(body, '조회 실패를 「아직 개찰 전」으로 접었다').not.toContain(
      OPENING_RESULT_STATE_DISPLAY.NOT_OPENED_YET.label,
    );
  });

  it('개찰 조회가 적재 중이면 로딩이고 개찰 상태를 지어내지 않는다', async () => {
    mocked.readOpeningResult.mockReturnValue(new Promise<queries.OpeningResultView>(() => {}));
    renderScreen();

    expect(await screen.findByTestId('opening-loading-51')).toBeTruthy();
    expect(screen.queryByTestId('opening-state-51')).toBeNull();
  });

  /**
   * 세션이 없다는 답은 **재시도로 풀리지 않는다**(r1 CR L-5)이고, 그 얼굴은 **화면에 하나**다
   * (r3 CR L-1 — 앞 판은 카드마다 `SignedOutFace` 를 그려 같은 `role="alert"` 이 N 개 섰다).
   */
  it('개찰 조회가 401 이면 재시도 얼굴이 아니라 화면에 로그인 길 하나다', async () => {
    mocked.listBidCases.mockResolvedValue([bidCase(), bidCase({ caseId: 52, state: 'WON' })]);
    mocked.readOpeningResult.mockRejectedValue(new ApiError(401, 'UNAUTHENTICATED'));
    renderScreen();

    // 양성 표지를 먼저 — 카드 둘이 서고 각자 그 사실을 조용히 적는다.
    expect(await screen.findByTestId('opening-signed-out-51')).toBeTruthy();
    expect(screen.getByTestId('opening-signed-out-52')).toBeTruthy();
    expect(screen.queryByTestId('opening-error-51'), '401 에 「다시 시도」를 달았다').toBeNull();

    // **얼굴은 하나**다 — 카드 수만큼 서지 않는다.
    const faces = screen.getAllByTestId('signed-out');
    expect(faces, '401 얼굴이 카드 수만큼 섰다').toHaveLength(1);
    expect(
      within(faces[0]!).getByRole('link', { name: /로그인/u }).getAttribute('href'),
      '401 얼굴에 로그인으로 가는 길이 없다',
    ).toBe('/login');
    expect(screen.getAllByRole('alert'), 'alert 가 여럿이면 같은 문장을 N 번 읽는다').toHaveLength(1);
  });
});

/**
 * **칸의 전수**(r1 CR M-3). 어휘(아홉 갈래·넷)는 전수로 잠갔는데 칸은 잠그지 않아 계약이 주는
 * 둘(`provisionalRankOneDuplicateCount` · 결과 축 `observedAt`)을 화면이 버리고 있었다.
 * 이 표가 그 자리를 든다 — 계약에 칸이 늘면 아래 키 집합 등식이 먼저 틀린다.
 */
describe('개찰 결과의 칸 전수 (r1 CR M-3)', () => {
  /** 칸 → 그것을 싣는 testId 접두. `QUERY` 는 조회 키라 카드 머리가 이미 그린다. */
  const FIELD_PLACEMENT = {
    noticeNumber: 'QUERY',
    noticeRound: 'QUERY',
    state: 'opening-state',
    participantCount: 'participants',
    actualOpeningAt: 'opening-at',
    observedAt: 'observed-at',
    confirmedAwardAmountWon: 'confirmed-award',
    confirmedAwardAmountCurrency: 'confirmed-award',
    confirmedAwardAmountBasis: 'confirmed-award',
    confirmedAwardAmountVatTreatment: 'confirmed-award',
    confirmedAwardAmountProvenance: 'confirmed-award',
    provisionalRankOneState: 'provisional-state',
    provisionalRankOneDuplicateCount: 'provisional-duplicate',
    provisionalRankOneBidAmountWon: 'provisional-award',
    provisionalRankOneBidAmountCurrency: 'provisional-award',
    provisionalRankOneBidAmountVatTreatment: 'provisional-award',
    provisionalRankOneBidRateFraction: 'provisional-rate',
    provisionalRankOneObservedAt: 'provisional-observed',
  } as const satisfies Record<keyof OpeningResultView, string>;

  it('표의 키 집합이 계약 칸 전수와 같다', () => {
    expect(Object.keys(FIELD_PLACEMENT).sort()).toStrictEqual(Object.keys(opening()).sort());
  });

  it('QUERY 가 아닌 칸은 전부 화면에 자리가 있다', async () => {
    renderScreen();
    await screen.findByTestId('opening-state-51');

    const places = new Set(Object.values(FIELD_PLACEMENT).filter((one) => one !== 'QUERY'));
    for (const place of places) {
      expect(screen.queryByTestId(`${place}-51`), `${place} 자리가 화면에 없다`).not.toBeNull();
    }
  });

  it('순위 1이 여럿이면 **몇인지**를 보인다 — 「여럿」으로 접지 않는다', async () => {
    mocked.readOpeningResult.mockResolvedValue(
      opening({ state: 'OPENED', provisionalRankOneState: 'RANK_DUPLICATED', provisionalRankOneDuplicateCount: 3 }),
    );
    renderScreen();

    const count = await screen.findByTestId('provisional-duplicate-51');
    expect(count.textContent ?? '').toContain('3');
  });

  it('결과 축 관측 시각을 그린다 — 확정 축의 낡음을 잴 재료다', async () => {
    mocked.readOpeningResult.mockResolvedValue(
      opening({ state: 'OPENED', observedAt: '2026-11-02T03:04:05Z' }),
    );
    renderScreen();

    const at = await screen.findByTestId('observed-at-51');
    expect(at.textContent ?? '').toBe('2026-11-02 12:04');
    expect(at.getAttribute('dateTime')).toBe('2026-11-02T03:04:05Z');
  });

  it('두 칸이 없으면 부재 어휘다 — 0 이나 빈 칸으로 지어내지 않는다', async () => {
    renderScreen();

    expect((await screen.findByTestId('provisional-duplicate-51')).textContent ?? '').toContain(absenceTextOf('notSent'));
    // 시각 칸과 금액 칸이 **같은 말**을 쓴다(D-1 갱신 2026-11-05) — 바로 위 줄과 같은 글자다.
    expect(screen.getByTestId('observed-at-51').textContent ?? '').toBe(absenceTextOf('notSent'));
  });
});

/* ── M14/14D — 와이어프레임 E 의 요약 타일과 잠정 1위 경고 ───────────────────── */

describe('화면 E — 모바일 성적표 네 칸', () => {
  /**
   * **표본은 절 머리에 선다**(M18/18R-1 · 사후 리뷰 M-5) — 한 줄에 선 네 수는 더해 보라는
   * 초대이고, 표본은 그 합이지 그 가운데 하나가 아니다.
   */
  it('표본 수가 절 머리에 서고 타일 한 칸을 차지하지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([bidCase({ state: 'AWAITING_OPENING' })]);
    mocked.readMyBidResults.mockResolvedValue(myBidResults([myBidCase()], { sampleSize: 12 }));
    renderScreen();

    expect((await screen.findByTestId('results-sample-size')).textContent).toBe('12');
    const tiles = await screen.findByTestId('results-tiles');
    expect(within(tiles).queryByTestId('tile-submitted'), '표본이 타일 한 칸을 차지한다').toBeNull();
    // 「최근 90일」 같은 창을 **지어내지 않는다** — 서버가 그 창을 선언하지 않는다.
    expect(tiles.textContent).not.toContain('90일');
  });

  /**
   * **네 칸의 합이 표본이다**(서버의 불변식). 앞 판의 넷째 칸은 화면이 목록을 세어 만든 수라
   * 모집단이 달랐고, 그래서 네 수가 더해지지 않았다 — 그 사실을 말하는 글자도 없었다.
   *
   * 집계가 **합이 맞는 값**을 주는 fixture 로 잰다: 화면이 다시 세지 않는다면 네 칸의 합이 곧
   * 표본이다. 어긋나는 값을 그리는 변경은 이 단언에서 멈춘다.
   */
  it('네 칸의 합이 표본 수이고 그 등식을 한 줄로 말한다', async () => {
    mocked.listBidCases.mockResolvedValue([bidCase({ state: 'AWAITING_OPENING' })]);
    mocked.readMyBidResults.mockResolvedValue(
      myBidResults([myBidCase()], {
        sampleSize: 9,
        recordedWonCount: 2,
        recordedLostCount: 3,
        recordedFailedOrRebidCount: 1,
        recordedUndecidedCount: 3,
      }),
    );
    renderScreen();

    const tiles = await screen.findByTestId('results-tiles');
    const values = within(tiles)
      .queryAllByTestId(/^tile-.*-value$/u)
      .map((one) => Number(one.textContent));

    expect(values, '요약 칸 값이 넷이 아니다').toHaveLength(4);
    expect(values.reduce((sum, one) => sum + one, 0)).toBe(
      Number((await screen.findByTestId('results-sample-size')).textContent),
    );
    const note = await screen.findByTestId('results-tally-note');
    expect(note.textContent).toBe(TALLY_SUM_NOTE);
    /*
      **그 한 줄이 넷째 칸의 이름을 부른다**(수정 라운드 1 — cr r1 L-2·L-6). 그 칸이 무엇을
      품는지는 툴팁이 아니라 이 글자가 말하므로, 칸 이름만 고치고 글자를 두면 설명이 가리키는
      자리가 사라진다. 이름을 **표에서 받아** 맞댄다(손으로 적으면 둘이 갈린다).
    */
    const cells = recordedTallyCellsOf(myBidResults().aggregate);
    expect(note.textContent, '설명이 넷째 칸의 이름을 부르지 않는다').toContain(cells[3].label);
  });

  /** **화면이 세지 않는다** — 건 목록을 바꿔도 요약의 네 수는 집계 그대로다(사후 리뷰 M-5). */
  it('건 목록이 달라도 요약의 네 수는 집계 그대로다', async () => {
    const aggregate = {
      sampleSize: 4,
      recordedWonCount: 1,
      recordedLostCount: 1,
      recordedFailedOrRebidCount: 1,
      recordedUndecidedCount: 1,
    };
    mocked.readMyBidResults.mockResolvedValue(myBidResults([myBidCase()], aggregate));
    mocked.listBidCases.mockResolvedValue([
      bidCase({ caseId: 61, state: 'AWAITING_OPENING' }),
      bidCase({ caseId: 62, noticeNumber: 'SYN-7E3-RESULT-62', state: 'AWAITING_OPENING' }),
      bidCase({ caseId: 63, noticeNumber: 'SYN-7E3-RESULT-63', state: 'UNDER_QUALIFICATION_REVIEW' }),
    ]);
    renderScreen();

    const tiles = await screen.findByTestId('results-tiles');
    const values = within(tiles)
      .queryAllByTestId(/^tile-.*-value$/u)
      .map((one) => one.textContent);

    expect(values).toStrictEqual(['1', '1', '1', '1']);
  });

  /**
   * **②④ 가 요약에서 내려갔다**(M17/17A D-4 · 리뷰 §7.7). 앞 판은 타일 넷 가운데 둘이 숫자
   * 대신 사유를 들었다 — 기본 요약의 절반이 「없다」를 말하면 운영자가 먼저 읽는 것이 결과가
   * 아니라 부재가 된다.
   *
   * **지운 것이 아니라 옮긴 것**이므로 둘을 함께 잰다: 타일 자리에 없고(아래), 데이터 범위
   * 패널에 있다(그 단언은 「데이터 범위 패널」 describe 가 든다). 한쪽만 재면 **지워 버린**
   * 변경도 초록이다.
   */
  it.each(['tile-eligible', 'tile-floor-position'])('%s 는 기본 요약에 서지 않는다', async (testId) => {
    mocked.listBidCases.mockResolvedValue([bidCase({ state: 'AWAITING_OPENING' })]);
    mocked.readMyBidResults.mockResolvedValue(myBidResults());
    renderScreen();

    const tiles = await screen.findByTestId('results-tiles');
    // 비공허: 요약 자체는 섰다(아무것도 안 그린 화면에서 부재는 거저 참이다).
    expect(within(tiles).getByTestId('tile-won')).not.toBeNull();
    expect(screen.queryByTestId(testId), '기본 요약에 미제공 타일이 남았다').toBeNull();
  });

  it('요약에 기록 축 네 칸이 선다 — 이름은 표시층의 표에서 온다', async () => {
    mocked.listBidCases.mockResolvedValue([bidCase({ state: 'AWAITING_OPENING' })]);
    mocked.readMyBidResults.mockResolvedValue(myBidResults());
    renderScreen();

    const tiles = await screen.findByTestId('results-tiles');
    const expected = recordedTallyCellsOf(myBidResults().aggregate);

    expect(tiles.children.length, '요약 칸 수가 넷이 아니다').toBe(4);
    expect(expected.length, '표가 비면 아래가 공허하다').toBe(4);
    for (const cell of expected) {
      expect(within(tiles).getByTestId(cell.id).textContent, `${cell.id} 의 이름`).toContain(cell.label);
    }
    expect(within(tiles).queryAllByTestId(/-unavailable$/u), '요약에 사유 타일이 남았다').toStrictEqual([]);
  });

  /**
   * **「개찰 대기」 칸은 사라졌다**(M18/18R-1 · 사후 리뷰 M-5) — 그 수를 내는 칸이 계약에 없고,
   * 화면이 목록을 세어 만드는 것이 이 결함이었다. 지우기만 하면 「요약이 비었다」도 초록이므로
   * **부재와 대체를 함께** 잰다.
   */
  it('화면이 센 개찰 대기 칸이 사라지고 그 자리에 집계의 미확정 수가 선다', async () => {
    mocked.listBidCases.mockResolvedValue([
      bidCase({ caseId: 51, state: 'AWAITING_OPENING' }),
      bidCase({ caseId: 52, noticeNumber: 'SYN-7E3-RESULT-52', state: 'OPENED_PROVISIONAL_FIRST' }),
      bidCase({ caseId: 53, noticeNumber: 'SYN-7E3-RESULT-53', state: 'UNDER_QUALIFICATION_REVIEW' }),
    ]);
    mocked.readMyBidResults.mockResolvedValue(myBidResults(undefined, { recordedUndecidedCount: 7 }));
    renderScreen();

    expect((await screen.findByTestId('tile-undecided-value')).textContent).toBe('7');
    expect(screen.queryByTestId('tile-pending-value'), '화면이 센 칸이 남았다').toBeNull();
  });

  /** 요약의 낙찰 수를 바꿔도 기록·대사 두 축의 상세 집계는 그대로 남는다. */
  it('요약은 기록 기준 낙찰 수를 내고 두 축 상세 집계는 그대로 둔다', async () => {
    mocked.listBidCases.mockResolvedValue([bidCase({ state: 'AWAITING_OPENING' })]);
    mocked.readMyBidResults.mockResolvedValue(
      myBidResults([myBidCase()], { recordedWonCount: 2, reconciledWonCount: 1 }),
    );
    renderScreen();

    const tile = await screen.findByTestId('tile-won');
    expect(within(tile).getByTestId('tile-won-value').textContent).toBe('2');
    expect(await screen.findByTestId('rate-axis-recorded')).not.toBeNull();
    expect(screen.getByTestId('rate-axis-reconciled')).not.toBeNull();
  });

  it('집계를 받기 전에는 타일이 서지 않는다 — 받지 못한 수를 0 으로 그리지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([bidCase({ state: 'AWAITING_OPENING' })]);
    mocked.readMyBidResults.mockRejectedValue(new ApiError(500, '서버 오류'));
    renderScreen();

    await screen.findByTestId('my-bid-results-error');
    expect(screen.queryByTestId('results-tiles')).toBeNull();
  });
});

describe('화면 E — 잠정 1위 경고 카드', () => {
  it('잠정 1위 건이 있으면 낙찰과 다르다는 말이 상태 표에서 온다', async () => {
    mocked.listBidCases.mockResolvedValue([
      bidCase({ caseId: 51, state: 'OPENED_PROVISIONAL_FIRST', noticeKnown: true, noticeTitle: '합성 공고명' }),
    ]);
    mocked.readMyBidResults.mockResolvedValue(myBidResults());
    renderScreen();

    const card = await screen.findByTestId('provisional-first-warning');
    const display: { readonly why?: string } = BID_CASE_STATE_DISPLAY.OPENED_PROVISIONAL_FIRST;

    expect(display.why, '상태 표에 뜻이 없으면 이 단언이 공허하다').toBeDefined();
    expect(card.textContent).toContain(display.why);
    expect(within(card).getByTestId('provisional-first-51').textContent).toContain('합성 공고명');
  });

  it('잠정 1위 건이 없으면 카드가 서지 않는다 — 경고할 것이 없다', async () => {
    mocked.listBidCases.mockResolvedValue([bidCase({ state: 'AWAITING_OPENING' })]);
    mocked.readMyBidResults.mockResolvedValue(myBidResults());
    renderScreen();

    await screen.findByTestId('results-tiles');
    expect(screen.queryByTestId('provisional-first-warning')).toBeNull();
  });
});

/**
 * **데이터 범위 패널**(M17/17A D-4 · 리뷰 §7.7 · §7.8).
 *
 * 요약에서 내려온 둘이 여기 있고, 제목이 같은 사실을 되풀이하지 않는다 — 앞 판은 제목
 * (「아직 없는」) · 배지(「지금은 없음」) · 사유(「지금은 제공하지 않습니다」) 셋이 한 말을
 * 세 번 했다.
 */
describe('화면 E — 데이터 범위 패널 (17A D-4)', () => {
  /**
   * **요약 전수가 펼침 표지를 든다**(cr r2 L-3) — 모집단은 손 목록이 아니라 **수집**이다.
   * 이 화면의 요약은 D-18 이 사본을 걷기 전까지 그 표지를 재는 단언의 모집단 밖이었다.
   */
  it('이 화면의 요약 전수가 펼침 표지를 든다', async () => {
    const { container } = renderScreen();

    await screen.findByTestId('results-pending-summary');
    const summaries = [...container.querySelectorAll('details > summary')];

    expect(summaries.length, '요약을 하나도 거두지 못했다').toBeGreaterThanOrEqual(1);
    expect(
      summaries
        .filter((one) => one.querySelector('[data-testid="disclosure-marker"]') === null)
        .map((one) => one.getAttribute('data-testid') ?? one.textContent),
      '표지 없는 요약이 있다',
    ).toStrictEqual([]);
  });

  it('요약에서 내려온 둘이 이 패널에 있다', async () => {
    mocked.listBidCases.mockResolvedValue([bidCase({ state: 'AWAITING_OPENING' })]);
    mocked.readMyBidResults.mockResolvedValue(myBidResults());
    renderScreen();

    const panel = within(await screen.findByTestId('results-pending'));
    for (const id of ['eligible-count', 'floor-position-median']) {
      const slot = RESULT_PENDING_SLOTS.find((one) => one.id === id);
      expect(slot, `${id} 가 표에 없다 — 이 단언이 공허하다`).toBeDefined();
      const drawn = panel.getByTestId(`pending-${id}`).textContent ?? '';
      expect(drawn, `${id} 의 이름이 없다`).toContain(slot!.label);
      expect(drawn, `${id} 의 사유가 없다`).toContain(slot!.why);
    }
  });

  /**
   * **제목은 요약 줄에 있다**(M18/18B D-7′ — 의도한 변화). 패널이 `details` 가 되면서 제목이
   * `heading` 역할의 요소가 아니라 `summary` 안의 글자다 — 그 자리를 **글자로** 잰다(워크시트의
   * 점진적 공개 관례와 같다: 그 요약도 제목을 `span` 으로 든다).
   */
  it('제목이 데이터 범위이고 앞 제목이 남아 있지 않다', async () => {
    mocked.listBidCases.mockResolvedValue([bidCase({ state: 'AWAITING_OPENING' })]);
    mocked.readMyBidResults.mockResolvedValue(myBidResults());
    renderScreen();

    const panel = await screen.findByTestId('results-pending');
    expect(screen.getByTestId('results-pending-summary').textContent).toContain(DATA_SCOPE_HEADING);
    expect(panel.textContent ?? '', '앞 제목이 남았다').not.toContain('아직 없는 자리');
    // 걷어 낸 내부 어휘 — 「서버가 …을 내지 않습니다」가 사유로 돌아오지 않는다.
    expect(panel.textContent ?? '').not.toContain('서버가');
  });

  /**
   * **접었지만 숨기지 않았다**(D-7′). 요약이 **수**를 말하므로 접힌 채로도 「아직 없는 것이
   * 있다」는 사실이 선다. 그 수는 표의 길이에서 나온다 — 손으로 적으면 자리를 더하는 날 갈린다.
   */
  it('기본이 접힘이고 요약이 그 수를 말한다', async () => {
    mocked.listBidCases.mockResolvedValue([bidCase({ state: 'AWAITING_OPENING' })]);
    mocked.readMyBidResults.mockResolvedValue(myBidResults());
    renderScreen();

    const panel = (await screen.findByTestId('results-pending')) as HTMLDetailsElement;
    expect(panel.open, '기본이 펼침이면 줄인 것이 아니다').toBe(false);

    const count = screen.getByTestId('results-pending-count');
    expect(RESULT_PENDING_SLOTS.length, '표가 비면 아래 단언이 공허하다').toBeGreaterThan(0);
    expect(count.textContent).toBe(dataScopeSummaryTextOf());
    // **그 수가 표의 길이와 같은 수다**(cr r2 L-4). 위 등식은 호출부와 이 자리가 같은 무인자
    // 호출을 쓰므로 동어반복에 가깝다 — 그려진 글자에서 수를 **다시 뽑아** 표의 길이와 맞댄다.
    // 뽑는 자리가 **하나임을 함께 단언한다**(cr r3 L-3) — 그 문면에 수가 둘이 되는 날 첫 매치가
    // 조용히 앞의 것을 집는다.
    const numbers = count.textContent?.match(/\d+/gu) ?? [];
    expect(numbers, '그 문면의 수가 하나가 아니다 — 첫 매치가 뜻을 잃는다').toHaveLength(1);
    expect(numbers[0]).toBe(String(RESULT_PENDING_SLOTS.length));
    // 수가 **보인다** — 시각 은폐로 내리면 접힌 요약이 아무것도 말하지 않는다.
    expect(count.className, '수를 시각 은폐로 내렸다').not.toMatch(/\bsr-only\b/u);
    // 요약 **안**에 있다 — 본문으로 내리면 접힌 동안 보이지 않는다.
    expect(screen.getByTestId('results-pending-summary').contains(count)).toBe(true);
  });
});

describe('화면 E — 데이터 범위 자리의 배지가 사유와 같은 말을 한다 (13A OPEN ⓖ)', () => {
  it('배지가 영구를 주장하지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([bidCase({ state: 'AWAITING_OPENING' })]);
    mocked.readMyBidResults.mockResolvedValue(myBidResults());
    renderScreen();

    const pending = await screen.findByTestId('results-pending');

    expect(RESULT_PENDING_SLOTS.length, '자리가 0 이면 이 단언이 공허하다').toBeGreaterThan(0);
    for (const slot of RESULT_PENDING_SLOTS) {
      const drawn = within(pending).getByTestId(`pending-${slot.id}`).textContent ?? '';
      expect(drawn, `${slot.id}: 사유가 그려지지 않았다`).toContain(slot.why);
      expect(drawn, `${slot.id}: 배지가 「다루지 않음」이라 사유의 「지금은」과 어긋난다`).not.toContain(
        '다루지 않음',
      );
    }
  });
});

describe('화면 E — 결과 카드의 머리도 공고명이다 (14E 투영)', () => {
  it('제목이 머리에 서고 기관이 식별 줄에 선다', async () => {
    mocked.listBidCases.mockResolvedValue([
      bidCase({
        caseId: 51,
        state: 'AWAITING_OPENING',
        noticeKnown: true,
        noticeTitle: '합성 결과 공고명',
        demandAgencyName: '합성 수요기관',
      }),
    ]);
    mocked.readMyBidResults.mockResolvedValue(myBidResults());
    renderScreen();

    expect((await screen.findByTestId('result-notice-title-51')).textContent).toContain('합성 결과 공고명');
    expect(screen.getByTestId('result-demand-agency-51').textContent).toContain('합성 수요기관');
  });

  /**
   * **이 목록이 공용 격자 선언을 든다**(M18 후속 묶음 · 계약 D-12′ ⓒ).
   *
   * 그 선언의 `grid-cols-1` 이 **한 열의 트랙 하한을 0** 으로 만든다 — 없으면 좁은 폭에서 끊을
   * 수 없는 긴 토막 하나가 문서를 가로로 넓힌다. 앞 판은 오늘 화면의 두 목록만 그 선언을 들어
   * **같은 꼴의 카드 목록이 한쪽에서만 안전**했다.
   *
   * 글자를 다시 적지 않고 **상수와 견준다** — 선언이 바뀌면 세 자리가 함께 움직인다. 뜻(넘치지
   * 않는다)의 증인은 오늘 화면의 긴 토막 여정이 따로 든다.
   */
  it('결과 카드 목록이 공용 격자 선언을 든다', async () => {
    mocked.listBidCases.mockResolvedValue([bidCase({ caseId: 51, state: 'AWAITING_OPENING' })]);
    mocked.readMyBidResults.mockResolvedValue(myBidResults());
    renderScreen();

    const list = await screen.findByTestId('results-card-list');

    expect(list.getAttribute('class')).toBe(CARD_GRID_CLASS);
  });

  it('공고 행이 없을 때와 제목만 빈 때가 다른 문면이다', async () => {
    mocked.listBidCases.mockResolvedValue([
      bidCase({ caseId: 51, state: 'AWAITING_OPENING', noticeKnown: false, noticeTitle: null }),
      bidCase({ caseId: 52, state: 'AWAITING_OPENING', noticeKnown: true, noticeTitle: null }),
    ]);
    mocked.readMyBidResults.mockResolvedValue(myBidResults());
    renderScreen();

    const rowAbsent = (await screen.findByTestId('result-notice-title-51')).textContent ?? '';
    const titleAbsent = screen.getByTestId('result-notice-title-52').textContent ?? '';

    expect(rowAbsent.length).toBeGreaterThan(0);
    expect(titleAbsent.length).toBeGreaterThan(0);
    expect(rowAbsent, '두 사실이 한 문면으로 접혔다').not.toBe(titleAbsent);
  });
});

describe('화면 E — 수정 라운드 1 의 자리', () => {
  it('공백뿐인 수요기관은 자리를 만들지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([
      bidCase({ caseId: 51, state: 'AWAITING_OPENING', demandAgencyName: '  ' }),
    ]);
    mocked.readMyBidResults.mockResolvedValue(myBidResults());
    renderScreen();

    await screen.findByTestId('result-case-51');
    expect(screen.queryByTestId('result-demand-agency-51'), '공백뿐인 값이 자리를 만들었다').toBeNull();
  });
});

/**
 * **「개찰 결과가 어디까지 반영됐는가」 한 줄**(M18/18B D-2′ · 운영자의 UX·운영성 리뷰).
 *
 * 서버가 이미 주는 사실인데 오늘의 공고에만 서 있었다. 이 화면이 비어 있거나 건이 그대로일 때
 * 그 까닭이 수집인지 내 기록인지를 운영자가 알 길이 없었다.
 *
 * 세 축을 잰다: **자기 갈래**를 고른다(공고 갈래가 섞여 있어야 공허하지 않다) · 문면이 표시
 * 함수의 것과 **같다**(손으로 적지 않는다) · 못 읽었으면 **말한다**(침묵이 「반영이 끝났다」로
 * 읽히는 자리다).
 */
describe('화면 E — 개찰 수집 신선도 한 줄 (18B D-2′)', () => {
  it('개찰 갈래의 줄이 서고 문면이 표시 함수의 것과 같다', async () => {
    renderScreen();

    const line = await screen.findByTestId('results-freshness');
    const branch = openingBranchOf(freshness());

    expect(branch).toBeDefined();
    await waitFor(() => expect(line.textContent).toBe(branchFreshnessTextOf(branch!)));
    // **자기 갈래만** 본다 — 공고 수집까지 말하면 이 화면이 답하지 않는 물음에 답한다.
    expect(line.textContent).not.toContain('공고 수집');
  });

  /** 늦게 도착해 다시 바뀌는 값이라 **조용히 바뀌지 않는다**. */
  it('그 줄이 상태 영역이다', async () => {
    renderScreen();

    expect((await screen.findByTestId('results-freshness')).getAttribute('role')).toBe('status');
  });

  /**
   * **「읽는 중」은 「확인하지 못했다」가 아니다**(실측에서 걸렸다 — 첫 렌더가 실패 문면을
   * 내밀었다). 노드는 live region 이라 **늘 서 있고**, 가라앉기 전에는 **아무 말도 하지
   * 않는다**. 이 음성 대조가 그 둘을 한 값으로 접는 변이를 잡는다.
   */
  it('가라앉기 전에는 그 자리가 아무 말도 하지 않는다', async () => {
    mocked.readDataFreshness.mockReturnValue(new Promise(() => undefined));
    renderScreen();

    const line = await screen.findByTestId('results-freshness');
    expect(line.textContent).toBe('');
    expect(line.getAttribute('role')).toBe('status');
  });

  it('개찰 갈래가 없으면 확인하지 못했다고 말한다 — 비우지 않는다', async () => {
    mocked.readDataFreshness.mockResolvedValue({ ...freshness(), branches: [] });
    renderScreen();

    const line = await screen.findByTestId('results-freshness');
    await waitFor(() => expect(line.textContent).toBe(OPENING_FRESHNESS_UNKNOWN_TEXT));
  });

  it('신선도를 읽지 못해도 그 자리가 비지 않는다', async () => {
    mocked.readDataFreshness.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    const line = await screen.findByTestId('results-freshness');
    await waitFor(() => expect(line.textContent).toBe(OPENING_FRESHNESS_UNKNOWN_TEXT));
  });
});

/**
 * M19/19C — 결과 카드도 **같은 줄**을 그린다(입찰함 카드와 한 컴포넌트). 결과 단계의 건은
 * 옛 차수의 마감이 지난 자리라 「새 차수」가 가장 자주 서는 곳이다.
 */
describe('화면 E — 그 공고의 취소와 더 높은 차수 (M19/19C)', () => {
  it('취소 배지가 서고 새 차수의 워크시트로 가는 길이 선다', async () => {
    mocked.listBidCases.mockResolvedValue([
      bidCase({ noticeKnown: true, noticeStatus: 'Cancelled', higherNoticeRound: '001' }),
    ]);
    renderScreen();

    expect((await screen.findByTestId('result-notice-cancelled-51')).textContent).toContain('취소된 공고');
    const link = screen.getByTestId('result-higher-round-51-link');

    expect(link.textContent).toBe('차수 001 보기');
    expect(link.getAttribute('href')).toBe('/notices/SYN-7E3-RESULT/001');
  });

  it('두 칸이 비면 두 표시가 모두 없다', async () => {
    mocked.listBidCases.mockResolvedValue([bidCase({ noticeStatus: null, higherNoticeRound: null })]);
    renderScreen();
    await screen.findByTestId('result-case-51');

    expect(screen.queryByTestId('result-notice-cancelled-51')).toBeNull();
    expect(screen.queryByTestId('result-higher-round-51-text')).toBeNull();
  });
});

/**
 * **배너가 머리 아래, 첫 내용 앞에 선다**(M18/18R-4 · 계약 D-4 · E-2) — 까닭은 입찰함 화면의
 * 같은 단언이 든다. 결과 화면은 **읽기 전용 선언**을 쥔 자리라, 배너가 쓰기를 수입하지 않는
 * 모듈에서 오는지는 쓰기 도달 게이트가 따로 잰다.
 */
describe('시작하기 배너의 자리 (M18/18R-4 · D-4)', () => {
  it('머리 → 신선도 줄 → 배너 → 첫 내용', async () => {
    mocked.readOnboardingChecklist.mockResolvedValue({
      completed: ['TRADE_NAME'],
      pending: ['BUDGET_RANGE'],
      awaiting: [],
    });
    renderScreen();

    const banner = await screen.findByTestId('onboarding-banner');
    const root = screen.getByTestId('screen-results');
    const order = [...root.children].map((one) => one.getAttribute('data-testid') ?? '(무표지)');

    expect(order.slice(0, 3)).toStrictEqual(['results-header', 'results-freshness', 'onboarding-banner']);
    expect(order.length).toBeGreaterThan(3);
    expect(banner.parentElement).toBe(root);
  });
});
