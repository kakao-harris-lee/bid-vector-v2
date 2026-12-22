// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApiError } from '../api/apiError';
import { removedCasesQueryKey } from '../api/queryKeys';
import { absenceTextOf } from '../display/absence';
import * as queries from '../api/queries';
import { addedNoticeTextOf } from '../display/bidBoxDisplay';
import { stateDisplayOf } from '../display/caseDisplay';
import { GROUNDS_CHECK_NAME, GROUNDS_CHECK_VERB_STEM, RETIRED_COPY } from '../display/featureNames';
import { BASE_AMOUNT_TERM_HINT } from '../display/moneyDisplay';
import { DEADLINE_AT_LABEL } from '../display/timeDisplay';
import { onboardingItemPath } from '../display/onboardingDisplay';
import {
  ACTIVE_BIDS_COUNT_NOTE,
  LICENSE_REASON_SOLVED_BY_INPUT,
  LICENSE_UNCERTAIN_REASON_DISPLAY,
} from '../display/worksheetDisplay';

import { controlClass } from '../components/Button';
import {
  LAYOUT_SLOT_ATTRIBUTE,
  TWO_COLUMN_BODY_SLOT,
  TWO_COLUMN_RAIL_SLOT,
} from '../components/twoColumnShape';

import { SECTION_SUMMARY_CLASS } from './WorksheetGrounds';
import {
  KONEPS_ORIGIN,
  NOTICE_SUMMARY_ELSEWHERE_TEXT,
  NOTICE_SUMMARY_NOT_RECEIVED_TEXT,
  NOTICE_SUMMARY_URL_UNAVAILABLE_TEXT,
  konepsNoticeDetailUrl,
} from '../display/noticeDisplay';
import { BID_CASE_STATE_DISPLAY } from '../display/caseDisplay';
import {
  ACTION_INPUT,
  EXIT_FROM_STATES,
  exitReversibilityOf,
  exitStateLossOf,
  exitsOf,
} from '../display/bidBoxDisplay';
import { nextActionOf } from '../display/caseDisplay';
import { WorksheetScreen } from './WorksheetScreen';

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

const CASE: queries.BidCase = {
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
};

/** 출하 조립이 실제로 내는 모양(Phase 1 실측) — 세 가격 축이 전부 「아직」이다. */
const PRICE: queries.BidPriceRequestResponse = {
  noticeNumber: NOTICE.noticeNumber,
  noticeRound: NOTICE.noticeRound,
  correlationId: 'corr-1',
  strategyRevision: 1,
  currentActiveBids: 0,
  maxActiveBids: 5,
  outcome: 'NOT_REACHED',
  verdict: null,
  verdictReasonCodes: [],
  dropStage: 'WATCH_GATE',
  dropReasonCode: 'WATCH_GATE_NOT_CONFIGURED',
  noticeStatus: 'Open',
  failedWatchRuleIds: [],
  wouldNotify: false,
  inboxRecordState: 'RECORDED_NEW',
  inboxRecordNotRecordedReason: null,
  // M17/17D — 이 평가를 얼린 결과. 복원 응답에서는 늘 `RECORDED` 다.
  snapshotRecordState: 'RECORDED',
  snapshotNotRecordedReason: null,
  licenseVerdict: 'UNCERTAIN',
  licenseUncertainReason: 'REQUIREMENT_DATA_ABSENT',
  licenseRequirementSourceFields: [],
  licenseGroupsSatisfied: [],
  licenseGroupsMissing: [],
  licenseMissingLicenses: [],
  licenseMissingDetailState: 'NOT_APPLICABLE',
  licenseUnparsableRowCount: 0,
  licenseValidity: 'NOT_VERIFIED',
  /**
   * **이 값은 적대적 입력이다**(팀장 판정 2026-11-18). 실제 서버가 내는 꼴 그대로이고, 그 안에
   * 개발 식별자가 들어 있다 — QUAL-05 의 **재현용 출처**이지 사용자 문면이 아니다.
   *
   * 그래서 이 fixture 는 「어휘가 금지 집합 밖이어야 한다」는 13A 문면 게이트의 전제를 **일부러
   * 어기는 입력**이다: 화면이 그것을 **그리지 않는다**는 것이 여기서 재는 것이고, 금지 어휘가
   * fixture 에 있다는 사실 자체는 이 test 의 재료다(그 게이트의 모집단이 아니라 이 짝 test 의
   * 입력 자리다).
   */
  licensePolicySource: 'OPEN-QUAL-07 — 별칭·포괄 코드 내용 미확정(2026-09-06), 형태만',
  licensePolicyEffectiveFrom: '2026-09-06',
  unjudgedAxes: ['QUAL_08_REGION', 'QUAL_10_PERFORMANCE', 'QUAL_11_CONSTRUCTION_CAPACITY'],
  baseAmountWon: 1_200_000_000,
  // **서버는 이 칸을 싣는다** — 평가 응답의 통화 칸이고, 비어 있으면 화면이 단위를 모른다(codex
  // r4 M2). 앞 판의 이 fixture 가 칸을 빠뜨린 채 여유를 재서, 「통화를 안 넘긴다」가 보이지 않았다.
  baseAmountCurrency: 'KRW',
  baseAmountBasis: 'BASE_AMOUNT',
  baseAmountResolution: 'DIRECT',
  publishedFloorRateFraction: null,
  floorRateGroundsState: 'ABSENT',
  floorShortfallState: 'NOT_COMPUTED',
  floorShortfallNotComputedReason: 'SHORTFALL_POLICY_NOT_PUBLISHED',
  mlAnalysisState: 'NOT_REACHED',
  mlUnavailableReason: null,
  confidenceState: 'NOT_AVAILABLE',
  confidenceNotAvailableReason: 'EVALUATION_NOT_REACHED_ML_STAGE',
  bidPriceMenuState: 'NOT_COMPUTED',
  bidPriceMenuNotComputedReason: 'MENU_PATH_NOT_WIRED',
  disclosures: [
    'YEGA_DRAWN_PRIVATELY',
    'NOT_AUTO_SUBMITTED',
    'STATUTORY_FLOOR_RATE_NOT_INTERPRETED',
    'PRICE_FITNESS_IS_NOT_PROBABILITY',
  ],
};

/**
 * 라우트의 공고 쌍을 **인자로 받는다**(M17/17H 수정 라운드 1 · vr F-1). 모든 고정물의 차수가
 * `000` 이면 차수를 상수로 접은 구현이 전건 초록이 된다 — 그 축을 재려면 라우트가 다른 차수로
 * 설 수 있어야 한다. 기본값은 `NOTICE` 라 기존 호출부는 그대로다.
 */
function renderScreen(at: Pick<queries.NoticeSummary, 'noticeNumber' | 'noticeRound'> = NOTICE) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const router = createMemoryRouter([{ path: '/notices/:noticeNumber/:noticeRound', element: <WorksheetScreen /> }], {
    initialEntries: [`/notices/${at.noticeNumber}/${at.noticeRound}`],
  });
  return {
    ...render(
      <QueryClientProvider client={client}>
        <RouterProvider router={router} />
      </QueryClientProvider>,
    ),
    /** 같은 방문에서 **제안값을 다시 받기** 위한 자리(아래 음성 대조). */
    client,
  };
}

const mocked = vi.mocked(queries);

/** 담아 둔 초안 한 행 — 금액만 다른 자리가 셋이라 꼴은 한 자리에서 든다. */
function savedDraftAt(amountWon: number): queries.BidDraftView {
  return {
    amountWon,
    amountCurrency: 'KRW',
    amountVatTreatment: 'INCLUSIVE',
    amountOrigin: 'OPERATOR_ENTERED',
    chosenOptionRef: null,
    presentedAt: '2026-12-01T00:00:00Z',
    snapshotNoticeRevision: 1,
    snapshotTakenAt: '2026-12-01T00:00:00Z',
  };
}

/** 자격·하한 근거 확인 경로 — 서버가 센 건수가 도착한 뒤 primary 를 누른다. */
async function askPrice(declared = '2'): Promise<void> {
  await waitFor(() => expect(screen.getByTestId('active-bids').textContent).toBe(`${declared}건`));
  fireEvent.click(await screen.findByTestId('worksheet-primary'));
}

// `globals: false` 이므로 자동 cleanup 이 없다 — 남은 DOM 이 같은 testId 를 둘로 만든다.
afterEach(() => {
  cleanup();
});

beforeEach(() => {
  vi.resetAllMocks();
  mocked.readSession.mockResolvedValue({ csrf: 'csrf-value', expiresAt: '2099-01-01T00:00:00Z' });
  // M17/17D ③ — 워크시트는 **키로 공고 하나**를 읽는다(검색을 100건 불러 찾아내지 않는다).
  mocked.readNotice.mockResolvedValue(NOTICE);
  mocked.listBidCases.mockResolvedValue([CASE]);
  /*
    **뺀 건은 기본이 「없다」**(M18/18E 화면 걸음 D-11). 그 둘째 읽기는 기본 읽기에 그 공고의 건이
    **없을 때만** 도는데, 이 파일에는 그 갈래를 만드는 test 가 여럿이다(담기 안내 · 걷어 낸 문구).
    기본을 「없다」로 두면 그 자리들의 뜻이 그대로다 — 뺀 건을 재는 test 가 자기 자리에서 값을 세운다.
  */
  mocked.listRemovedBidCases.mockResolvedValue([]);
  /**
   * M17/17D — 되살림 셋의 **기본값은 「없다」**다. 기본을 「있다」로 두면 이 파일의 2천 개
   * 단언이 전부 복원된 화면을 보게 되고, 「요청 전에는 근거가 없다」를 재는 자리들이 조용히
   * 뜻을 잃는다. 되살림을 재는 test 가 자기 자리에서 값을 세운다.
   */
  mocked.readLatestBidPrice.mockResolvedValue(null);
  mocked.readBidDraft.mockResolvedValue(null);
  mocked.readBidRecord.mockResolvedValue(null);
  mocked.suggestActiveBids.mockResolvedValue(2);
  mocked.readTimeline.mockResolvedValue([
    { caseVersion: 0, fromState: null, toState: 'WATCHING', command: 'ADD_TO_BID_BOX', actorKind: 'USER', retroactive: false, occurredAt: '2026-10-29T05:00:00Z' },
  ]);
  mocked.requestBidPrice.mockResolvedValue(PRICE);
});

describe('화면 C — 머리와 다음 행동 하나', () => {
  it('공고명·기관·마감을 API 가 준 그대로 보인다', async () => {
    renderScreen();

    expect((await screen.findByTestId('worksheet-title')).textContent).toBe(NOTICE.title);
    expect((await screen.findByTestId('worksheet-agency')).textContent).toContain(NOTICE.demandAgencyName as string);
  });

  /**
   * M9 D-1 — 마감은 **KST 표기 + D-day** 한 칸이고, 다음 확인 시점도 같은 표기를 쓴다. 앞 판은
   * 둘 다 응답의 ISO 원문이었다(`OPEN-7E3B-TIME-DISPLAY`).
   */
  it('마감과 다음 확인 시점을 KST 표기로 보인다 — ISO 원문이 아니다', async () => {
    renderScreen();

    const deadline = (await screen.findByTestId('worksheet-deadline')).textContent ?? '';
    const deadlineAt = (await screen.findByTestId('worksheet-deadline-at')).textContent ?? '';
    expect(deadlineAt).toContain('2099-01-03 09:00');
    expect(deadlineAt, 'ISO 원문이 화면에 남았다').not.toContain(NOTICE.deadlineAt as string);
    expect(deadline).toMatch(/D[-+]\d+/);
    /*
      **절대 시각 칸이 제 라벨을 든다**(M18/18R-2 · 계약 D-8 · 사후 리뷰 M-31). 이 칸은 「투찰
      마감까지」로 이름 붙은 묶음 안에 살아서, 라벨이 없으면 보조기기가 남은 시간과 이어 읽는다.
      글자는 표시층의 한 자리에서 온다 — 사본을 적지 않는다.
    */
    expect(deadlineAt, '절대 시각 칸에 보조기기 라벨이 없다').toContain(DEADLINE_AT_LABEL);

    const checkpoint = (await screen.findByTestId('worksheet-checkpoint')).textContent ?? '';
    expect(checkpoint).toContain('2099-01-03 09:00');
    expect(checkpoint, 'ISO 원문이 화면에 남았다').not.toContain(CASE.nextCheckpointAt as string);
  });

  /** §6.5 — primary 버튼은 **그 상태의 다음 전이 하나**다. */
  it('담긴 건의 primary 버튼은 근거 확인 하나다', async () => {
    renderScreen();

    const primary = await screen.findByTestId('worksheet-primary');
    // 이름은 **사전에서** 온다(M17/17A D-3) — 화면이 글자를 따로 적으면 여기서 멈춘다.
    expect(primary.textContent).toBe(GROUNDS_CHECK_NAME);
  });

  it('다음 확인 시점이 비어 있지 않다 — 「없음」도 답이다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, nextCheckpointKind: 'NONE', nextCheckpointAt: null }]);
    renderScreen();

    expect((await screen.findByTestId('worksheet-checkpoint')).textContent).toContain('없음');
  });
});

/**
 * CR H-1 · v M-5 — 계약은 `currentActiveBids` 를 「**호출자가 선언한다** — 서버가 0 으로 지어내지
 * 않는다」로 둔다. 실측: 계약 전체에 그 수를 **서버가 세어 주는 표면이 없다**(`listBidCases` 에
 * `X-Total-Count` 도 집계도 없다). 클라이언트가 상태를 「진행 중」으로 분류해 세면 그것은 계약에
 * 없는 정의를 화면이 만드는 것이라 D-7E-4 위반이다 — 그래서 **운영자가 선언**하고 화면은 그 값을
 * 그대로 싣고 되돌려 받은 값을 보인다.
 */
/** v L-3 — 화면 C 의 세 얼굴. 분기 제거 변이가 지나갔던 자리다. */
describe('화면 C — 빈·로딩·오류 세 얼굴', () => {
  /** CR r2 L-6 — 떠 있는 화면에서 세션이 끝나면 읽기가 401 이다. 그 재시도는 영원히 실패한다. */
  it('읽기가 401 이면 로그인 얼굴이 뜬다', async () => {
    mocked.readNotice.mockRejectedValue(new ApiError(401, 'UNAUTHENTICATED'));
    renderScreen();

    expect(await screen.findByTestId('signed-out')).not.toBeNull();
  });

  /** CR M-2 — 세션이 없으면 재시도가 아니라 로그인으로 보낸다(서버의 답을 소비한다). */
  it('세션이 없으면 로그인 얼굴이 뜬다', async () => {
    mocked.readSession.mockResolvedValue(null);
    renderScreen();

    const face = await screen.findByTestId('signed-out');
    expect(face.textContent).toContain('로그인이 필요합니다');
  });

  it('로딩 중에는 스켈레톤이 뜬다', () => {
    mocked.readNotice.mockReturnValue(new Promise(() => undefined));
    renderScreen();

    expect(screen.getByTestId('worksheet-loading')).not.toBeNull();
  });

  it('읽기 오류에는 재시도가 있다', async () => {
    mocked.readNotice.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    const face = await screen.findByTestId('worksheet-error');
    expect(within(face).getByRole('button', { name: '다시 시도' })).not.toBeNull();
  });

  /**
   * **「불러오지 못했다」와 「평가한 적 없다」는 다른 사실이다**(cr r1 M-2). 복원 조회는 404 만
   * `null` 로 접고 그 밖은 올린다 — 데이터에는 갈라져 있는데 앞 판의 화면이 그 구별을 버려,
   * 복원 5xx 가 「아직 확인하지 않았다」와 **똑같이** 보였다.
   */
  it('복원 조회가 실패하면 「불러오지 못했다」를 말하고 다시 불러올 수 있다', async () => {
    mocked.readLatestBidPrice.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    const note = await screen.findByTestId('restore-failed');
    expect(note.textContent).toContain('불러오지 못했습니다');
    expect(screen.getByTestId('restore-retry')).not.toBeNull();
    // 그리고 「확인하면 온다」를 **말하지 않는다** — 이미 있는 평가를 못 읽은 것일 수 있다.
    expect(screen.getByTestId('qualification-absent-why').textContent).not.toContain(
      '하면 자격 판정이 함께 옵니다',
    );
  });

  /**
   * **저장되지 않은 평가는 그 사실을 말한다**(codex r1 H7). 적재 실패에도 POST 는 설계대로 200 을
   * 내고(R-3) 응답 두 칸이 사유를 싣는데, 앞 판의 화면은 그 두 칸을 **읽지 않았다** — 운영자는
   * 정상 판정을 보고 초안까지 담은 뒤 로그아웃하고, 다음 방문에서 그 평가가 사라진다.
   */
  it('이번 평가가 저장되지 않았으면 복원되지 않는다고 말한다', async () => {
    mocked.requestBidPrice.mockResolvedValue({
      ...PRICE,
      snapshotRecordState: 'NOT_RECORDED',
      snapshotNotRecordedReason: 'SNAPSHOT_WRITE_FAILED',
    });
    renderScreen();
    await askPrice();

    const note = await screen.findByTestId('snapshot-not-recorded');
    expect(note.textContent).toContain('저장되지 않았습니다');
  });

  it('저장된 평가에는 그 표지가 없다 — 통제군', async () => {
    renderScreen();
    await askPrice();

    expect(await screen.findByTestId('verdict-outcome')).not.toBeNull();
    expect(screen.queryByTestId('snapshot-not-recorded')).toBeNull();
  });

  /**
   * **복원 읽기 상태는 공고·건의 유무에 묶이지 않는다**(codex r3 신설 ①). 앞 판은 본문 가드가
   * `bidCase === undefined && price === null` 이면 투찰가 카드를 통째로 걷었고, 그 카드가 복원
   * 실패 문장과 **다시 읽기를 담은 유일한 자리**였다 — 입찰함에 담지 않고 평가만 한 공고에서
   * 그 GET 이 5xx 면 운영자는 아무 말도 듣지 못하고 되돌릴 길도 없었다. 「없다」와 「못 읽었다」가
   * 여기서 같은 침묵이 된다.
   */
  it('입찰함에 없는 공고에서도 복원 실패가 서고 다시 읽기로 판정이 돌아온다', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    mocked.readLatestBidPrice.mockRejectedValueOnce(new ApiError(500, 'INTERNAL_ERROR'));
    mocked.readLatestBidPrice.mockResolvedValue(PRICE);
    renderScreen();

    fireEvent.click(await screen.findByTestId('restore-retry'));

    // 다시 읽기로 **그때의 판정과 자격**이 돌아온다 — 되살림이지 재평가가 아니다.
    expect(await screen.findByTestId('verdict-outcome')).not.toBeNull();
    expect(screen.queryByTestId('qualification-absent')).toBeNull();
    expect(mocked.requestBidPrice, '복원이 평가를 다시 돌렸다').not.toHaveBeenCalled();
  });

  /**
   * **파기된 공고에서도 같다**(codex r3 신설 ① 둘째 자리). 공고 행이 없고 건도 없는데 스냅샷
   * 읽기가 실패하면, 앞 판은 「그 공고를 찾지 못했습니다」를 냈다 — 못 읽은 것을 **없다고 단정**
   * 하는 문장이고, 그 얼굴에는 다시 읽을 자리가 없다.
   */
  it('파기된 공고에서 복원을 못 읽었으면 「찾지 못했다」로 단정하지 않는다', async () => {
    mocked.readNotice.mockResolvedValue(null);
    mocked.listBidCases.mockResolvedValue([]);
    mocked.readLatestBidPrice.mockRejectedValueOnce(new ApiError(500, 'INTERNAL_ERROR'));
    mocked.readLatestBidPrice.mockResolvedValue(PRICE);
    renderScreen();

    const retry = await screen.findByTestId('restore-retry');
    expect(screen.queryByTestId('worksheet-missing'), '못 읽은 것을 없다고 단정했다').toBeNull();

    fireEvent.click(retry);

    expect(await screen.findByTestId('verdict-outcome')).not.toBeNull();
    expect(mocked.requestBidPrice, '복원이 평가를 다시 돌렸다').not.toHaveBeenCalled();
  });

  /**
   * **답하기 전에는 두 얼굴 다 단정이다**(codex r4 M3). 공고가 404 고 건도 없는데 되살림 조회가
   * **아직 도는 중**이면, 「지워졌습니다」와 「찾지 못했습니다」 둘 다 조회가 끝나기 전의 단정이다
   * (존재한 적 없는 번호도, 담아 둔 평가가 있는 번호도 그 사이에는 같은 얼굴을 받는다).
   */
  it('되살림이 도는 동안에는 공고 부재의 두 얼굴이 서지 않는다', async () => {
    mocked.readNotice.mockResolvedValue(null);
    mocked.listBidCases.mockResolvedValue([]);
    let settlePrice: (value: queries.BidPriceRequestResponse | null) => void = () => undefined;
    mocked.readLatestBidPrice.mockReturnValue(
      new Promise<queries.BidPriceRequestResponse | null>((resolve) => {
        settlePrice = resolve;
      }),
    );
    renderScreen();

    // **이 표지는 이 갈래만 낸다** — 앞 골격과 같은 표지로 재면 「공고·건 조회가 아직 도는 중」을
    // 집어 단언이 공허해진다(가드를 걷는 변이가 초록이었다).
    expect(await screen.findByTestId('worksheet-restore-loading')).not.toBeNull();
    expect(screen.queryByTestId('worksheet-notice-gone'), '답하기 전에 지워졌다고 말했다').toBeNull();
    expect(screen.queryByTestId('worksheet-missing'), '답하기 전에 없다고 말했다').toBeNull();

    // **양성 대조** — 답이 오면 그 얼굴이 선다(위 둘이 「영원히 로딩」이 아니다).
    settlePrice(null);
    await waitFor(() => {
      expect(screen.queryByTestId('worksheet-missing')).not.toBeNull();
    });
  });

  /**
   * **공고 404 가 파기의 원인을 말해 주지 않는다**(codex r4 M3). 수집되지 않은 번호와 보존 기간이
   * 지나 지워진 번호가 같은 404 를 낸다 — 운영자에게 원인을 단정해 주면 그 가운데 한쪽은 거짓이다.
   */
  it('공고가 없을 때 파기를 원인으로 단정하지 않는다', async () => {
    mocked.readNotice.mockResolvedValue(null);
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    renderScreen();

    const gone = (await screen.findByTestId('worksheet-notice-gone')).textContent ?? '';
    expect(gone, '원인을 단정한다').not.toMatch(/보존 기간이 지나 수집본에서 지워졌습니다/u);
    expect(gone).toContain('수집본에 이 번호·차수가 없습니다');
    expect(gone, '두 갈래를 다 말한다').toContain('수집된 적이 없습니다');
  });

  /** 음성 대조 — **404 에서는** 그 얼굴이 옳다(위 가름이 「영원히 찾지 못한 척」이 되지 않는다). */
  it('파기된 공고에 담아 둔 것이 정말 없으면 그 얼굴이 선다', async () => {
    mocked.readNotice.mockResolvedValue(null);
    mocked.listBidCases.mockResolvedValue([]);
    renderScreen();

    expect(await screen.findByTestId('worksheet-missing')).not.toBeNull();
  });

  /** 401 은 재시도가 영원히 실패한다 — 복원 축도 로그인 얼굴로 보낸다(cr r1 M-2). */
  it('복원 조회가 401 이면 로그인 얼굴이 뜬다', async () => {
    mocked.readLatestBidPrice.mockRejectedValue(new ApiError(401, 'UNAUTHENTICATED'));
    renderScreen();

    expect(await screen.findByTestId('signed-out')).not.toBeNull();
  });

  /**
   * **담아 둔 것도 없을 때**의 얼굴이다(codex r1 H5 뒤 전제를 명시했다). 앞 판은 건 목록의
   * 기본 mock(건 하나 있음)에 기대 「공고가 없다」와 「아무것도 없다」를 같은 자리에서 쟀다 —
   * 그 둘은 서버에 남은 것이 다르고 운영자가 할 일도 다르다.
   */
  it('그 공고도 담아 둔 건도 없으면 이유 있는 빈 얼굴이다', async () => {
    mocked.readNotice.mockResolvedValue(null);
    mocked.listBidCases.mockResolvedValue([]);
    renderScreen();

    expect((await screen.findByTestId('worksheet-missing')).textContent).toContain('찾지 못했습니다');
    expect(screen.queryByTestId('worksheet-notice-gone')).toBeNull();
  });

  /**
   * **공고가 파기돼도 담아 둔 것은 남아 있다**(codex r1 H5). 실측 둘이 그 자리를 보증한다:
   * ① `bid_case` 는 공고 키를 **사본**으로 들고 `notice` 로 가는 외래키가 없다(V21) — 공고 행이
   * 파기돼도 건은 목록에 남고 그 카드가 이 화면으로 온다. ② 보존 기간은 표마다 다른 값이 아니라
   * **하나**이고(`RETENTION_POLICY` 365일) `bid_case` 는 파기 제외(운영자 장부)다 — 1년 넘은 건은
   * **모두** 이 자리를 지난다.
   *
   * 앞 판은 그때 「그 공고를 찾지 못했습니다」만 내고 멈췄다 — 서버에 남아 있는 평가와 초안을
   * 화면이 **없는 것처럼** 말한다. 얼린 평가는 공고 사실을 자기 안에 들고 있어(응답 셋) 공고 행이
   * 없어도 그대로 선다.
   */
  it('공고가 파기된 뒤에도 담아 둔 평가와 값이 보인다', async () => {
    mocked.readNotice.mockResolvedValue(null);
    mocked.readLatestBidPrice.mockResolvedValue(PRICE);
    mocked.readBidDraft.mockResolvedValue({
      amountWon: 980_000_000,
      amountCurrency: 'KRW',
      amountVatTreatment: 'INCLUSIVE',
      amountOrigin: 'OPERATOR_ENTERED',
      chosenOptionRef: null,
      presentedAt: '2026-12-01T00:00:00Z',
      snapshotNoticeRevision: 1,
      snapshotTakenAt: '2026-12-01T00:00:00Z',
    });
    renderScreen();

    const face = await screen.findByTestId('worksheet-notice-gone');
    expect(face.textContent).toContain('공고 정보가 없습니다');
    expect(screen.queryByTestId('worksheet-missing'), '남아 있는 것을 없다고 말했다').toBeNull();
    expect(await screen.findByTestId('verdict-outcome')).not.toBeNull();
    expect((await screen.findByTestId('saved-bid-view')).textContent).toContain('980,000,000');
  });

  /**
   * **틀린 수를 자신 있게 그리지 않는다**(codex r2 R2 ⓐ · cr r2 L-2). 계약은 금액에 벽을 세우지
   * 않고(r3 R2 로 1 천조 상한을 걷었다) 표의 CHECK 상한은 2^63−1 이다 — 적힌 행이 안전 정수를
   * 넘으면 브라우저의 수는 그 값에 닿지 못한다(`…993` 이 `…992` 로 읽힌다). 앞 판은 한글 병기만
   * 끄고 숫자는 그려, 운영자가 **틀린 금액**을 자기 투찰 값으로 읽었다.
   */
  it('담아 둔 금액이 안전 정수를 넘으면 수를 그리지 않는다', async () => {
    mocked.readNotice.mockResolvedValue(null);
    // 적힌 수는 `…993` 이지만 JSON 의 수는 그 값에 닿지 못한다 — `MAX_SAFE_INTEGER + 2` 가 그
    // 왕복이 내놓는 값이고(`…992`), 「적힌 수」와 다르다는 그 사실이 이 자리의 전제다.
    mocked.readBidDraft.mockResolvedValue(savedDraftAt(Number.MAX_SAFE_INTEGER + 2));
    renderScreen();

    const saved = await screen.findByTestId('saved-bid-view');
    expect((await screen.findByTestId('saved-amount-unshowable')).textContent).toContain('표시할 수 없는 금액');
    // 틀린 수가 **어디에도** 서지 않는다(`…993` 은 `…992` 로 읽혀 그 글자로 그려졌다).
    expect(saved.textContent, '화면이 틀린 금액을 그렸다').not.toContain('9,007,199,254,740,992');
  });

  /**
   * **스냅샷이 읽히면 자격 근거도 함께 선다**(codex r2 R1). 앞 판은 이 갈래에서 판정만 내고
   * 자격 절을 **아예 내지 않았다** — 저장된 자격 근거가 있는데 화면이 그에 대해 아무 말도 하지
   * 않는 것은 이 화면 자신의 「빈 자리는 사유를 든다」 규율과도 어긋난다.
   */
  it('공고가 파기된 뒤에도 저장된 자격 근거가 보인다', async () => {
    mocked.readNotice.mockResolvedValue(null);
    mocked.readLatestBidPrice.mockResolvedValue(PRICE);
    renderScreen();

    await screen.findByTestId('worksheet-notice-gone');
    expect(await screen.findByTestId('qualification'), '저장된 자격 근거를 숨겼다').not.toBeNull();
    expect(await screen.findByTestId('license-verdict')).not.toBeNull();
  });

  /**
   * **건이 없어도 스냅샷은 그때의 기록이다**(codex r2 R1). 공고도 건도 없는데 얼린 평가가 있는
   * 조합 — 평가만 하고 건을 담지 않았고 그 뒤 공고가 파기된 자리다. 앞 판은 「찾지 못했습니다」
   * 빈 얼굴로 끝냈다(건 가드가 `bidCase !== undefined` 였다).
   */
  it('공고도 건도 없지만 얼린 평가가 있으면 그 판정과 자격이 보인다', async () => {
    mocked.readNotice.mockResolvedValue(null);
    mocked.listBidCases.mockResolvedValue([]);
    mocked.readLatestBidPrice.mockResolvedValue(PRICE);
    renderScreen();

    expect(await screen.findByTestId('worksheet-notice-gone')).not.toBeNull();
    expect(screen.queryByTestId('worksheet-missing'), '남아 있는 것을 없다고 말했다').toBeNull();
    expect(await screen.findByTestId('verdict-outcome')).not.toBeNull();
    expect(await screen.findByTestId('qualification')).not.toBeNull();
    // 건이 없으므로 상태 배지는 **서지 않는다**(상태를 지어내지 않는다).
    expect(screen.queryByTestId('worksheet-case-state')).toBeNull();
  });

  /**
   * **공고는 있고 건만 없는** 조합(codex r2 R1). 투찰함에 담기 전에 평가만 해 둔 공고를 다시 열면,
   * 앞 판은 본문 가드(`bidCase === undefined ? null`)가 자격·투찰가 카드를 통째로 걷어 저장된
   * 판정을 **다시 평가해야만** 볼 수 있었다.
   */
  it('건이 없고 얼린 평가만 있으면 판정과 자격이 보인다', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    mocked.readLatestBidPrice.mockResolvedValue(PRICE);
    renderScreen();

    expect(await screen.findByTestId('verdict-outcome')).not.toBeNull();
    expect(await screen.findByTestId('qualification')).not.toBeNull();
    expect(await screen.findByTestId('grounds-restored')).not.toBeNull();
    // 쓰는 걸음은 서지 않는다 — 건이 없으면 담을 자리가 없다. 표지는 **실재하는** 입력칸이다
    // (없는 testId 로 적으면 쓰기 표면이 서 있어도 통과하는 공허한 단언이 된다).
    expect(screen.queryByTestId('record-amount'), '건 없이 쓰기 입력이 섰다').toBeNull();
  });

  /** v L-1 — 「3안이 아직 …」은 **API 상태에서만** 나온다(요청 전에는 그 문장이 없다). */
  it('근거를 확인하기 전에는 「3안이 아직」 문장이 없다', async () => {
    renderScreen();

    await screen.findByTestId('worksheet-primary');
    expect(screen.queryByTestId('amount-self-entry-note')).toBeNull();
  });

  it('요청 뒤 상태가 「아직 산출 안 함」이면 그 문장이 나온다', async () => {
    renderScreen();
    await askPrice();

    expect(await screen.findByTestId('amount-self-entry-note')).not.toBeNull();
  });
});

/** v L-4 — 판정과 멈춘 단계·사유가 화면에 있다(`OUTCOME_DISPLAY` 가 가리키던 칸이다). */
describe('화면 C — 재접속 뒤 되살림 (M17/17D)', () => {
  const DRAFT: queries.BidDraftView = {
    amountWon: 980_000_000,
    amountCurrency: 'KRW',
    amountVatTreatment: 'INCLUSIVE',
    amountOrigin: 'OPERATOR_ENTERED',
    chosenOptionRef: null,
    presentedAt: '2026-12-01T00:00:00Z',
    snapshotNoticeRevision: 1,
    snapshotTakenAt: '2026-12-01T00:00:00Z',
  };

  const RECORD: queries.BidRecordView = {
    amountWon: 975_000_000,
    amountCurrency: 'KRW',
    amountVatTreatment: 'EXCLUSIVE',
    amountOrigin: 'OPERATOR_ENTERED',
    chosenOptionRef: null,
    submittedAt: '2026-12-01T01:00:00Z',
    confirmedAt: '2026-12-01T01:05:00Z',
    retroactive: false,
    drawNumbers: [3, 11],
    evidenceRef: null,
    evidenceRetainUntil: null,
    memo: '현장 확인 완료',
  };

  /**
   * 핵심 거동 — **다시 묻지 않고** 그때의 근거가 선다. 「근거 확인」을 누르지 않았는데 판정이
   * 보이는 것이 그 사실이고, 요청이 **한 번도 나가지 않았다**는 것이 그 증인이다.
   */
  it('얼린 평가가 있으면 다시 묻지 않고 그때의 근거가 선다', async () => {
    mocked.readLatestBidPrice.mockResolvedValue(PRICE);
    renderScreen();

    expect((await screen.findByTestId('verdict-outcome')).textContent).toContain('판정 전에 멈춤');
    expect(mocked.requestBidPrice, '복원이 평가를 다시 돌렸다').not.toHaveBeenCalled();
    expect(
      (await screen.findByTestId('grounds-restored')).textContent,
      '지난 판정이 지금 판정과 같은 얼굴로 섰다 — 운영자가 가를 수 없다',
    ).toContain('지금 값이 아닙니다');
  });

  /**
   * **「평가한 판」과 「지금 판」을 가른다**(codex r1 H4). 공고는 같은 번호·차수에서 정정되고
   * (`notice.revision`), 얼린 평가는 그때의 공고 사실을 자기 안에 들고 있다. 그 둘이 어긋나면
   * 운영자가 **지금 공고에 대한 판정으로 읽는다** — 표지가 「지난 평가」라고만 말하면 그 어긋남은
   * 보이지 않는다.
   *
   * 비교는 화면이 **이미 쥔 두 값**으로 한다(새 wire 칸을 만들지 않는다): 얼린 응답의 공고
   * 상태·기초금액 ↔ 지금 공고의 같은 두 칸.
   */
  it('되살린 평가 뒤 공고가 바뀌었으면 그 사실을 말한다', async () => {
    mocked.readLatestBidPrice.mockResolvedValue({ ...PRICE, baseAmountWon: 1_100_000_000 });
    renderScreen();

    const note = await screen.findByTestId('grounds-notice-changed');
    expect(note.textContent).toContain('바뀌었습니다');
  });

  it('공고가 그대로면 그 표지가 없다 — 통제군', async () => {
    mocked.readLatestBidPrice.mockResolvedValue(PRICE);
    renderScreen();

    await screen.findByTestId('grounds-restored');
    expect(screen.queryByTestId('grounds-notice-changed')).toBeNull();
  });

  /**
   * **되살림이 재평가 경로를 덮지 않는다**(codex r1 H6). 다음 행동 표는 `(상태, 값 보유)` 로
   * 읽고 이 slice 가 **되살린 값도 「보유」로** 접었다 — 그래서 되살아난 `WATCHING` 건에서
   * 「근거 확인」이 사라진다. 지난 평가는 지난 시각의 건수·공고로 계산된 것이므로, 되살림이
   * 재평가를 **막는** 것은 이 slice 가 만든 거동 변화다.
   *
   * primary 는 그대로 「초안 담기」다(표의 판단을 뒤집지 않는다). 더하는 것은 **명시적 재요청**
   * 하나다.
   */
  it('되살아난 건에서도 지금 건수로 다시 확인할 수 있다', async () => {
    mocked.readLatestBidPrice.mockResolvedValue(PRICE);
    mocked.suggestActiveBids.mockResolvedValue(5);
    mocked.requestBidPrice.mockResolvedValue({ ...PRICE, bidPriceMenuState: 'NOT_COMPUTED' });
    renderScreen();

    await screen.findByTestId('grounds-restored');
    expect(screen.getByTestId('worksheet-primary').textContent).toBe('투찰 예정 초안');

    await waitFor(() => expect(screen.getByTestId('active-bids').textContent).toBe('5건'));
    fireEvent.click(await screen.findByTestId('grounds-reask'));

    await waitFor(() => {
      expect(mocked.requestBidPrice).toHaveBeenCalledWith(
        expect.objectContaining({ currentActiveBids: 5 }),
      );
    });
  });

  /** **음성 대조** — 재요청은 **되살린 자리에만** 선다(지금 답 위에 다시 묻는 자리를 만들지 않는다). */
  it('이번 요청의 답이 선 자리에는 재확인 컨트롤이 없다 — 통제군', async () => {
    renderScreen();
    await askPrice();

    expect(await screen.findByTestId('verdict-outcome')).not.toBeNull();
    expect(screen.queryByTestId('grounds-reask')).toBeNull();
  });

  /**
   * **음성 대조** — 이번 요청의 답이 선 자리에는 그 표지가 **없다**. 표지를 늘 그리면 지금 값을
   * 지난 값으로 읽게 해 같은 결함의 반대 방향이 되고, 「있다」만 재는 단언은 그것을 통과시킨다.
   */
  it('이번 요청의 답이 서면 복원 표지가 없다 — 통제군', async () => {
    renderScreen();

    await askPrice();

    expect(await screen.findByTestId('verdict-outcome')).not.toBeNull();
    expect(screen.queryByTestId('grounds-restored'), '지금 값에 지난 평가 표지가 섰다').toBeNull();
  });

  it('얼린 평가가 없으면 근거 자리가 비어 있다 — 통제군', async () => {
    renderScreen();

    await screen.findByTestId('active-bids');
    expect(screen.queryByTestId('verdict-outcome'), '없는 판정이 그려졌다').toBeNull();
  });

  /** 금액·과세는 **기록**에서(마지막으로 적은 진술), 메모·추첨번호도 기록에서 온다(D-17D-15). */
  it('적어 둔 기록이 제출 폼을 다시 채운다', async () => {
    mocked.readBidDraft.mockResolvedValue(DRAFT);
    mocked.readBidRecord.mockResolvedValue(RECORD);
    renderScreen();

    await waitFor(() => {
      expect((screen.getByTestId('record-amount') as HTMLInputElement).value).toBe('975000000');
    });
    expect((screen.getByTestId('record-vat') as HTMLSelectElement).value).toBe('EXCLUSIVE');
    expect((screen.getByTestId('record-draw-numbers') as HTMLInputElement).value).toBe('3, 11');
    expect((screen.getByTestId('record-memo') as HTMLTextAreaElement).value).toBe('현장 확인 완료');
  });

  /** 기록이 없으면 **초안**이 금액·과세를 채운다 — 메모는 초안에 없으므로 빈 채로 남는다. */
  it('기록이 없으면 담아 둔 초안이 금액과 과세를 채운다', async () => {
    mocked.readBidDraft.mockResolvedValue(DRAFT);
    renderScreen();

    await waitFor(() => {
      expect((screen.getByTestId('record-amount') as HTMLInputElement).value).toBe('980000000');
    });
    expect((screen.getByTestId('record-vat') as HTMLSelectElement).value).toBe('INCLUSIVE');
    expect((screen.getByTestId('record-memo') as HTMLTextAreaElement).value).toBe('');
  });

  /**
   * **막 담은 초안을 「없습니다」라고 말하지 않는다**(cr r1 M-1 · codex r1 H9). 이 slice 가 그
   * 안내의 근거를 「투찰가 응답의 부재」에서 **초안 조회의 답**으로 옮겼고, 그 조회는 쓰기 뒤에
   * 무효화되지 않았다 — 쓰기 **전**의 `null` 이 캐시에 남아 다음 틱부터 거짓을 낸다.
   *
   * 고정값 mock 으로는 이 자리를 지날 수 없다. **쓰기 전후로 답이 달라지는** mock 이어야
   * 무효화가 재진다(앞 판의 두 자리는 `mockResolvedValue` 하나였다).
   */
  it('초안을 담은 직후에는 「담아 둔 초안이 없습니다」가 서지 않는다', async () => {
    mocked.readBidDraft.mockResolvedValueOnce(null).mockResolvedValue(DRAFT);
    mocked.draftBid.mockResolvedValue({ ...CASE, state: 'BID_PLANNED', caseVersion: 1 });
    mocked.listBidCases.mockResolvedValueOnce([{ ...CASE, state: 'PRICE_RECEIVED' }]);
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED', caseVersion: 1 }]);
    renderScreen();

    fireEvent.change(await screen.findByTestId('record-amount'), { target: { value: '1100000000' } });
    fireEvent.change(await screen.findByTestId('record-vat'), { target: { value: 'INCLUSIVE' } });
    fireEvent.click(await screen.findByTestId('worksheet-primary'));
    fireEvent.click(await screen.findByTestId('bid-confirm-accept'));

    // 상태가 옮겨간 뒤를 잰다 — 그 전이가 이 안내의 술어(`RECORD_BID`)를 참으로 만든다.
    await waitFor(() => {
      expect(screen.getByTestId('worksheet-primary').textContent).toBe('제출함');
    });
    expect(
      screen.queryByTestId('draft-amount-not-readable'),
      '방금 담은 초안을 없다고 말했다 — 쓰기 뒤 초안 조회가 무효화되지 않는다',
    ).toBeNull();
  });

  /**
   * **끝난 건에서도 담긴 값이 보인다**(codex r1 H1). 입력 넷은 다음 전이가 없는 상태에서
   * **일부러** 걷었고(cr N-4 — 누를 자리가 없는데 보낼 칸이 서면 거짓 약속이다) 그 걷음이 읽는
   * 길까지 함께 걷었다. 그래서 기록을 남긴 뒤에는 **자기가 적은 금액을 화면에서 볼 수 없다.**
   *
   * 그 상태에 **실제로 있는 건**에서 잰다 — 입력이 걷히는 조건이 상태 표에서 오므로, 그 표가
   * `null` 을 내는 상태가 아니면 이 자리를 지나지 않는다.
   */
  it('기록을 남긴 건에서는 담긴 금액·과세·추첨번호·메모가 읽는 얼굴로 보인다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_RECORDED' }]);
    mocked.readBidRecord.mockResolvedValue(RECORD);
    mocked.readBidDraft.mockResolvedValue(DRAFT);
    renderScreen();

    const view = await screen.findByTestId('saved-bid-view');
    // **적재가 끝난 뒤에 읽는다**(cr r3 M-1) — 「읽는 중」만 있는 창이 먼저 지나간다.
    await waitFor(() => {
      expect(view.textContent).toContain('975,000,000');
    });
    expect(view.textContent).toContain('부가세 별도');
    expect(view.textContent).toContain('3, 11');
    expect(view.textContent).toContain('현장 확인 완료');
    // 읽는 얼굴이다 — 보낼 칸은 서지 않는다(cr N-4 의 걷음은 그대로다).
    expect(screen.queryByTestId('record-amount')).toBeNull();
  });

  /** 담긴 것이 초안뿐이면 **초안이라고** 말한다 — 제출 기록을 지어내지 않는다. */
  it('기록 없이 초안만 담긴 끝난 건에서는 초안 값임을 밝힌다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'DEADLINE_PASSED_UNRECORDED' }]);
    mocked.readBidDraft.mockResolvedValue(DRAFT);
    renderScreen();

    const view = await screen.findByTestId('saved-bid-view');
    await waitFor(() => {
      expect(view.textContent).toContain('980,000,000');
    });
    expect(view.textContent).toContain('초안');
  });

  it('담긴 것이 없는 끝난 건에는 그 얼굴이 아예 없다 — 통제군', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_RECORDED' }]);
    renderScreen();

    // 그 상태에는 primary 가 없다(표가 `null` 이다) — 카드가 선 것으로 렌더를 기다린다.
    await screen.findByTestId('worksheet-price-card');
    // 두 조회가 **404 로 가라앉은 뒤**에 없다 — 가라앉기 전에 「읽는 중」을 말하는 것은 옳다.
    await waitFor(() => {
      expect(screen.queryByTestId('saved-bid-view')).toBeNull();
    });
  });

  /**
   * **손댄 칸만 이긴다**(codex r1 H8). 앞 판의 편집본은 **폼 전체**였다 — 조회가 끝나기 전에 메모
   * 한 칸을 적으면 빈 금액·과세까지 편집본에 얼어붙고, 뒤늦게 도착한 초안이 그 빈 칸을 채우지
   * 못했다. 느린 조회를 **실제로** 만들어 그 순서를 잰다(해소된 promise 로는 이 자리를 지날 수
   * 없다).
   */
  it('조회가 끝나기 전에 적은 메모는 뒤늦게 온 초안 금액을 지우지 않는다', async () => {
    let settleDraft: (value: queries.BidDraftView) => void = () => undefined;
    mocked.readBidDraft.mockReturnValue(
      new Promise<queries.BidDraftView>((resolve) => {
        settleDraft = resolve;
      }),
    );
    renderScreen();

    fireEvent.change(await screen.findByTestId('record-memo'), { target: { value: '팩스 제출' } });
    settleDraft(DRAFT);

    await waitFor(() => {
      expect((screen.getByTestId('record-amount') as HTMLInputElement).value).toBe('980000000');
    });
    expect((screen.getByTestId('record-vat') as HTMLSelectElement).value).toBe('INCLUSIVE');
    // 손댄 칸은 **그대로다** — 늦게 온 답이 적은 값을 덮지 않는다(반대 방향).
    expect((screen.getByTestId('record-memo') as HTMLTextAreaElement).value).toBe('팩스 제출');
  });

  /**
   * **「없다」와 「못 읽었다」를 폼 곁에서도 가른다**(codex r1 H8). 조회가 500 이면 `data` 는
   * `undefined` 라 「담아 둔 초안이 없습니다」는 서지 않지만(그건 옳다) 빈 폼만 남아 운영자는
   * 복원 실패를 **빈 초안과 구별할 수 없다**.
   */
  it('초안·기록 조회가 실패하면 폼 곁에서 그 사실을 말하고 다시 읽을 수 있다', async () => {
    mocked.readBidDraft.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    const note = await screen.findByTestId('saved-form-unreadable');
    expect(note.textContent).toContain('불러오지 못했습니다');
    expect(screen.getByTestId('saved-form-retry')).not.toBeNull();
    expect(screen.queryByTestId('draft-amount-not-readable')).toBeNull();
  });

  /**
   * **읽기 전용 얼굴에서도 「없다」와 「못 읽었다」가 다르다**(codex r2 R5). 종단 건에서는 다음
   * 전이가 없어 폼도 폼 곁의 실패 얼굴도 서지 않는다 — 앞 판은 그 자리에서 기록 조회 500 을
   * `null` 로 접어 **「제출 기록은 없습니다」라고 단정**했고, 되돌릴 길도 없었다.
   */
  it('종단 건에서 기록 조회가 실패하면 부재를 단정하지 않고 다시 읽을 수 있다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_RECORDED' }]);
    mocked.readBidDraft.mockResolvedValue(savedDraftAt(980_000_000));
    mocked.readBidRecord.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    const note = await screen.findByTestId('saved-record-note');
    // **적재가 끝난 뒤에 읽는다** — 이 얼굴은 이제 조회 **상태**도 그리므로(cr r3 M-1) 「읽는 중」
    // 문장만 있는 창이 먼저 지나간다. 그 창에서 단언하면 재려던 축이 미측정이다.
    await waitFor(() => {
      expect(note.textContent).toContain('불러오지 못했습니다');
    });
    expect(note.textContent, '못 읽은 것을 없다고 단정했다').not.toContain('제출 기록은 없습니다');

    const before = mocked.readBidRecord.mock.calls.length;
    fireEvent.click(await screen.findByTestId('saved-record-retry'));
    await waitFor(() => {
      expect(mocked.readBidRecord.mock.calls.length).toBeGreaterThan(before);
    });
  });

  /** 음성 대조 — **404 에서는** 부재를 말한다(위 가름이 「영원히 모른다」가 되지 않는다). */
  it('종단 건에서 기록이 없으면 그 부재를 말한다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_RECORDED' }]);
    mocked.readBidDraft.mockResolvedValue(savedDraftAt(980_000_000));
    renderScreen();

    const absent = await screen.findByTestId('saved-record-note');
    await waitFor(() => {
      expect(absent.textContent).toContain('제출 기록은 없습니다');
    });
  });

  /**
   * **조회 상태는 값과 다른 축이다**(cr r3 M-1 · codex r3 R5). 앞 판은 **그릴 값이 없으면**
   * 얼굴을 통째로 반환하지 않았다(`shown === null` 조기 반환) — 그래서 두 조회가 실패한 자리는
   * 실패 문장도, 재시도도 없이 **조용했다**. 그 침묵이 R5·R6 가 없애려던 바로 그 접음이다.
   * 도메인이 초안 없는 소급 기록을 허용하므로(초안 404 + 기록 500) 좁은 창도 아니다.
   */
  it('초안이 없고 기록을 못 읽은 종단 건에서도 실패 문장과 재시도가 선다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_RECORDED' }]);
    mocked.readBidDraft.mockResolvedValue(null);
    mocked.readBidRecord.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    const note = await screen.findByTestId('saved-record-note');
    // **적재가 끝난 뒤에 읽는다** — 이 얼굴은 이제 조회 **상태**도 그리므로(cr r3 M-1) 「읽는 중」
    // 문장만 있는 창이 먼저 지나간다. 그 창에서 단언하면 재려던 축이 미측정이다.
    await waitFor(() => {
      expect(note.textContent).toContain('불러오지 못했습니다');
    });
    expect(note.textContent, '못 읽은 것을 없다고 단정했다').not.toContain('제출 기록은 없습니다');

    const before = mocked.readBidRecord.mock.calls.length;
    fireEvent.click(await screen.findByTestId('saved-record-retry'));
    await waitFor(() => {
      expect(mocked.readBidRecord.mock.calls.length).toBeGreaterThan(before);
    });
  });

  /** 두 축이 **각자** 실패한다 — 재시도도 축마다 있어야 한다(한 버튼이 둘을 대신하지 않는다). */
  it('초안과 기록을 둘 다 못 읽으면 축마다 다시 읽을 자리가 있다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_RECORDED' }]);
    mocked.readBidDraft.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    mocked.readBidRecord.mockRejectedValue(new ApiError(503, 'UNAVAILABLE'));
    renderScreen();

    const view = await screen.findByTestId('saved-bid-view');
    await waitFor(() => {
      expect(view.textContent, '초안 축의 실패를 말하지 않았다').toContain('초안을 불러오지 못했습니다');
    });
    expect(view.textContent).toContain('제출 기록을 불러오지 못했습니다');

    const draftCalls = mocked.readBidDraft.mock.calls.length;
    fireEvent.click(screen.getByTestId('saved-draft-retry'));
    await waitFor(() => {
      expect(mocked.readBidDraft.mock.calls.length).toBeGreaterThan(draftCalls);
    });
    const recordCalls = mocked.readBidRecord.mock.calls.length;
    fireEvent.click(screen.getByTestId('saved-record-retry'));
    await waitFor(() => {
      expect(mocked.readBidRecord.mock.calls.length).toBeGreaterThan(recordCalls);
    });
  });

  /**
   * 기록을 못 읽었는데 초안이 있으면 금액 행에 **초안의 수**가 선다 — 그 상태의 문장이 출처를
   * 밝히지 않으면 운영자가 그 수를 **제출 기록으로** 읽는다(cr r3 M-1 셋째 조각).
   */
  it('기록을 못 읽은 자리에 초안 값을 그리면 그 출처를 밝힌다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_RECORDED' }]);
    mocked.readBidDraft.mockResolvedValue(DRAFT);
    mocked.readBidRecord.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    const note = await screen.findByTestId('saved-record-note');
    await waitFor(() => {
      expect(note.textContent).toContain('불러오지 못했습니다');
    });
    expect(note.textContent, '초안 값을 그리면서 출처를 밝히지 않았다').toContain('초안');
    expect((await screen.findByTestId('saved-amount')).textContent).toContain('980,000,000');
  });

  /**
   * **쓰기 전의 404 를 쓰기 뒤의 부재로 쓰지 않는다**(codex r2 R6). 초안 POST 가 성공하면 건
   * 목록·타임라인·초안을 다시 읽는데, 그 재조회가 끝나기 전에는 캐시에 쓰기 **전**의 `null` 이
   * 남아 있다 — 앞 판은 그 값을 부재의 근거로 써서 「초안을 만들었습니다」와 「담아 둔 초안이
   * 없습니다」가 **함께** 떴다. 느린 재조회를 실제로 만들어 그 창을 잰다.
   */
  it('초안을 만든 직후 재조회가 끝나기 전에도 부재 안내가 함께 서지 않는다', async () => {
    mocked.readLatestBidPrice.mockResolvedValue(PRICE);
    mocked.draftBid.mockResolvedValue({ ...CASE, state: 'BID_PLANNED', caseVersion: 1 });
    mocked.listBidCases.mockResolvedValueOnce([CASE]);
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED', caseVersion: 1 }]);
    // 첫 조회는 404(초안 없음), 재조회는 **끝나지 않는다** — 그 창이 이 지적의 자리다.
    mocked.readBidDraft.mockResolvedValueOnce(null);
    mocked.readBidDraft.mockReturnValue(new Promise<queries.BidDraftView>(() => undefined));
    renderScreen();

    fireEvent.change(await screen.findByTestId('record-amount'), { target: { value: '1000000000' } });
    fireEvent.change(await screen.findByTestId('record-vat'), { target: { value: 'INCLUSIVE' } });
    fireEvent.click(await screen.findByTestId('worksheet-primary'));
    fireEvent.click(await screen.findByTestId('bid-confirm-accept'));

    expect((await screen.findByTestId('toast')).textContent).toContain('초안');
    await waitFor(() => {
      expect(screen.getByTestId('worksheet-primary').textContent).toBe('제출함');
    });
    expect(screen.queryByTestId('draft-amount-not-readable'), '성공 안내와 부재 안내가 함께 섰다').toBeNull();
  });

  /**
   * **타임라인이 멈춰 있어도 그 창이 열리지 않는다**(codex r3 R6). 위 test 는 **초안 재조회
   * 자신**을 멈춰 세워 그 창을 쟀는데, 무효화를 차례로 `await` 하면 **앞 축 하나**가 멈추는 것으로
   * 같은 창이 열린다 — `invalidateQueries` 는 진행 중 재조회를 기다리므로, 끝나지 않는 타임라인
   * 읽기가 초안·기록의 무효화를 **영원히** 붙잡는다. 그러면 쓰기 전의 `null` 이 캐시에 남는다.
   */
  it('타임라인 읽기가 끝나지 않아도 초안의 부재 안내가 성공 안내와 함께 서지 않는다', async () => {
    mocked.readLatestBidPrice.mockResolvedValue(PRICE);
    mocked.draftBid.mockResolvedValue({ ...CASE, state: 'BID_PLANNED', caseVersion: 1 });
    mocked.listBidCases.mockResolvedValueOnce([CASE]);
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED', caseVersion: 1 }]);
    mocked.readBidDraft.mockResolvedValueOnce(null);
    mocked.readBidDraft.mockResolvedValue(savedDraftAt(1_000_000_000));
    // **첫 읽기는 답하고, 그 뒤 읽기가 끝나지 않는다** — 쓰기 뒤 무효화가 기다리는 자리다.
    mocked.readTimeline.mockResolvedValueOnce([]);
    mocked.readTimeline.mockReturnValue(new Promise<queries.BidTimelineEntry[]>(() => undefined));
    renderScreen();

    fireEvent.change(await screen.findByTestId('record-amount'), { target: { value: '1000000000' } });
    fireEvent.change(await screen.findByTestId('record-vat'), { target: { value: 'INCLUSIVE' } });
    fireEvent.click(await screen.findByTestId('worksheet-primary'));
    fireEvent.click(await screen.findByTestId('bid-confirm-accept'));

    expect((await screen.findByTestId('toast')).textContent).toContain('초안');
    // 멈춘 타임라인 뒤에서도 초안 축이 **다시 읽혔다**(그 자리가 쓰기 전 답에 묶이지 않았다).
    await waitFor(() => {
      expect(mocked.readBidDraft.mock.calls.length).toBeGreaterThan(1);
    });
    expect(screen.queryByTestId('draft-amount-not-readable'), '성공 안내와 부재 안내가 함께 섰다').toBeNull();
  });

  /** 같은 창을 **기록 축**에서도 잰다 — 한 축만 재면 다른 축의 차례 의존이 남는다. */
  it('타임라인 읽기가 끝나지 않아도 기록 축이 쓰기 전 답에 묶이지 않는다', async () => {
    mocked.listBidCases.mockResolvedValueOnce([{ ...CASE, state: 'BID_PLANNED' }]);
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_RECORDED', caseVersion: 1 }]);
    mocked.recordBid.mockResolvedValue({ ...CASE, state: 'BID_RECORDED', caseVersion: 1 });
    mocked.readBidRecord.mockResolvedValueOnce(null);
    mocked.readTimeline.mockResolvedValueOnce([]);
    mocked.readTimeline.mockReturnValue(new Promise<queries.BidTimelineEntry[]>(() => undefined));
    renderScreen();

    fireEvent.change(await screen.findByTestId('record-amount'), { target: { value: '1100000000' } });
    fireEvent.change(await screen.findByTestId('record-vat'), { target: { value: 'INCLUSIVE' } });
    const before = mocked.readBidRecord.mock.calls.length;
    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    await waitFor(() => {
      expect(mocked.readBidRecord.mock.calls.length, '멈춘 타임라인이 기록 축의 다시 읽기를 붙잡았다').toBeGreaterThan(before);
    });
  });

  it('초안도 기록도 없으면 폼이 비어 있다 — 통제군', async () => {
    renderScreen();

    await screen.findByTestId('record-amount');
    expect((screen.getByTestId('record-amount') as HTMLInputElement).value).toBe('');
    expect((screen.getByTestId('record-memo') as HTMLTextAreaElement).value).toBe('');
  });
});

describe('화면 C — 판정과 멈춘 자리', () => {
  it('판정·멈춘 단계·사유를 응답이 준 코드 그대로 보인다', async () => {
    renderScreen();
    await askPrice();

    expect((await screen.findByTestId('verdict-outcome')).textContent).toContain('판정 전에 멈춤');
    expect((await screen.findByTestId('drop-stage')).textContent).toBe(PRICE.dropStage as string);
    expect((await screen.findByTestId('drop-reason')).textContent).toBe(PRICE.dropReasonCode as string);
  });
});

describe('화면 C — 진행 중 투찰 건수는 서버가 센 값이다', () => {
  it('조회가 실패하면 재시도를 보이고 평가 요청을 보내지 않는다', async () => {
    mocked.suggestActiveBids.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    expect((await screen.findByTestId('active-bids')).textContent).toBe('확인 중');
    expect(screen.getByTestId('active-bids-retry')).not.toBeNull();
    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    const blocked = await screen.findByTestId('active-bids-blocked');
    expect(blocked.textContent).toContain('불러오지 못했습니다');
    // **차단은 드러난다** — 입력칸의 `aria-invalid` 가 하던 일을 지금은 이 역할이 든다(D-7).
    expect(blocked.getAttribute('role'), '차단 문면이 보조기기에 알려지지 않는다').toBe('alert');
    expect(mocked.requestBidPrice).not.toHaveBeenCalled();
  });

  it('조회 중에는 값이 확인되기 전임을 말하고 요청을 보내지 않는다', async () => {
    mocked.suggestActiveBids.mockReturnValue(new Promise(() => undefined));
    renderScreen();

    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    expect((await screen.findByTestId('active-bids-blocked')).textContent).toContain('확인하는 중');
    expect(mocked.requestBidPrice).not.toHaveBeenCalled();
  });

  it('서버가 센 수를 읽기 전용으로 보이고 수동 입력칸은 없다', async () => {
    mocked.suggestActiveBids.mockResolvedValue(4);
    renderScreen();

    const output = await screen.findByTestId('active-bids');
    await waitFor(() => expect(output.textContent).toBe('4건'));
    expect(output.tagName).toBe('OUTPUT');
    expect(screen.queryByRole('textbox', { name: /진행 중인 투찰 건수/u })).toBeNull();
    /*
      **새 배선을 재는 자리**(M18/18R-2 · 계약 D-7 · 사후 리뷰 H-5 의 틈). 입력칸이 걷히면서
      `aria-describedby`·`aria-invalid` 배선과 그것을 재던 단언이 함께 사라졌고, 그 자리에 선 새
      배선(`aria-live`)을 재는 자리는 **없었다** — 지워도 전건이 초록이었다. 이 칸은 조회가 끝나면
      글자가 바뀌는 자리이므로, 보조기기가 그 변화를 받는 것이 이 배선의 일이다.
    */
    expect(output.getAttribute('aria-live'), '값이 바뀌는 칸인데 알림 배선이 없다').toBe('polite');
  });

  it.each([3, 0])('서버가 센 %s건이 그대로 요청에 실린다', async (count) => {
    mocked.suggestActiveBids.mockResolvedValue(count);
    renderScreen();

    await waitFor(() => expect(screen.getByTestId('active-bids').textContent).toBe(`${count}건`));
    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    await waitFor(() => {
      expect(mocked.requestBidPrice).toHaveBeenCalledWith({
        requestKey: expect.stringMatching(/^[0-9a-f-]{36}$/) as unknown as string,
        noticeNumber: NOTICE.noticeNumber,
        noticeRound: NOTICE.noticeRound,
        currentActiveBids: count,
      });
    });
  });

  it('응답이 되돌려 준 건수와 여력 상한을 근거에 보인다', async () => {
    mocked.suggestActiveBids.mockResolvedValue(3);
    mocked.requestBidPrice.mockResolvedValue({ ...PRICE, currentActiveBids: 3, maxActiveBids: 5 });
    renderScreen();

    await waitFor(() => expect(screen.getByTestId('active-bids').textContent).toBe('3건'));
    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    const capacity = await screen.findByTestId('capacity');
    expect(capacity.textContent).toContain('3');
    expect(capacity.textContent).toContain('5');
  });
});

describe('화면 C — 자격·하한 근거 확인의 세 가격 축(G2 13)', () => {
  it('3안 자리는 「아직 산출 안 함」이고 그 자리에 숫자가 없다', async () => {
    renderScreen();
    await askPrice();

    const slot = await screen.findByTestId('bid-price-menu');
    expect(slot.textContent).toContain('아직 산출 안 함');
    // 숫자 부재는 **값 자리**에서만 잰다 — 제목의 「3안」은 도메인 용어이고 값이 아니다.
    expect((await screen.findByTestId('bid-price-menu-value')).textContent).not.toMatch(/\d/);
  });

  it('하한 미달 빈도와 신뢰도도 상태와 사유로만 보인다', async () => {
    renderScreen();
    await askPrice();

    expect((await screen.findByTestId('floor-shortfall')).textContent).toContain('재지 못함');
    expect((await screen.findByTestId('confidence')).textContent).toContain('신뢰도 없음');
  });

  it('게시 하한율의 「없다」가 0% 로 보이지 않는다', async () => {
    renderScreen();
    await askPrice();

    const grounds = await screen.findByTestId('floor-rate-grounds');
    expect(grounds.textContent).toContain('게시 하한율 없음');
    expect(grounds.textContent).not.toContain('0%');
  });

  it('게시 하한율이 근거로 설 때는 그 값을 원문 그대로 보인다', async () => {
    mocked.requestBidPrice.mockResolvedValue({
      ...PRICE,
      floorRateGroundsState: 'USABLE',
      publishedFloorRateFraction: '0.8745',
      publishedFloorRateOrigin: 'NOTICE_VALUE',
    });
    renderScreen();
    await askPrice();

    const grounds = await screen.findByTestId('floor-rate-grounds');
    expect(grounds.textContent).toContain('0.8745');
  });

  /**
   * DEC-10(7C②-b) — 개연 범위 밖 게시값은 **사유가 보이고 숫자는 보이지 않는다**. 계약이 그
   * 칸을 `null` 로 내므로 화면에 숫자가 설 자리가 없고, 출처는 원문 사실로 남는다.
   */
  it('개연 범위 밖 게시 하한율은 사유가 보이고 숫자는 보이지 않는다', async () => {
    mocked.requestBidPrice.mockResolvedValue({
      ...PRICE,
      floorRateGroundsState: 'IMPLAUSIBLE',
      publishedFloorRateFraction: null,
      publishedFloorRateOrigin: 'NOTICE_VALUE',
    });
    renderScreen();
    await askPrice();

    const grounds = await screen.findByTestId('floor-rate-grounds');
    expect(grounds.textContent).toContain('개연 범위 밖');
    expect(grounds.textContent).toContain('공고 게시값');
    expect(grounds.textContent).not.toMatch(/\d/);
  });
});

describe('화면 C — 자격 카드(G2 13)', () => {
  beforeEach(async () => {
    renderScreen();
    await askPrice();
  });

  it('판정 불가가 미달로 읽히지 않는다', async () => {
    const card = await screen.findByTestId('qualification');
    expect(within(card).getByTestId('license-verdict').textContent).toContain('판정 보류');
  });

  it('COL-04 — 「요건 없음」과 「수집 실패」가 다른 문면이다', async () => {
    const card = await screen.findByTestId('qualification');
    expect(within(card).getByTestId('license-reason').textContent).toContain(
      LICENSE_UNCERTAIN_REASON_DISPLAY.REQUIREMENT_DATA_ABSENT.label,
    );
  });

  it('QUAL-02 — 유효기간 미검증이 보인다', async () => {
    const card = await screen.findByTestId('qualification');
    expect(within(card).getByTestId('license-validity').textContent).toContain('유효기간 미검증');
  });

  it('QUAL-08 · QUAL-11 — 아직 판정하지 않은 축 셋이 전부 보인다', async () => {
    const axes = await screen.findByTestId('unjudged-axes');
    expect(axes.textContent).toContain('지역');
    expect(axes.textContent).toContain('실적');
    expect(axes.textContent).toContain('시평액');
  });

  it('고지 넷이 전부 문장으로 보인다 — 법정 하한율 미해석 포함', async () => {
    const disclosures = await screen.findByTestId('disclosures');
    expect(within(disclosures).getAllByRole('listitem')).toHaveLength(4);
    expect(disclosures.textContent).toContain('법정 하한율은 해석하지 않습니다');
    expect(disclosures.textContent).toContain('대신 제출하지 않습니다');
  });
});

describe('화면 C — 나라장터 이동과 투찰 기록(여정 ③)', () => {
  /**
   * **꼴의 등식**(D-1·D-3 — 꼴의 사유는 `konepsNoticeDetailUrl` 의 주석이 한 자리에서 든다).
   * 기대값은 **손으로 적은 리터럴**이다: 산출물의 함수로 만들면 꼴을 바꾸는 변이가 양쪽을 함께
   * 옮겨 초록이 된다.
   *
   * **차수가 `000` 이 아닌 쌍이 함께 있어야 한다**(vr F-1 · cr high). 모든 표본이 `000` 이면
   * 둘째 인자를 버린 구현(`…&bidPbancOrd=000` 고정)이 전건 초록이고, 그때 정정 공고의 넘김은
   * **조용히 초차 공고로** 간다 — 17H 가 없애려는 바로 그 부류다.
   */
  it('딥링크 꼴은 조달청 응답의 bidNtceDtlUrl 과 같다 — 차수 둘', () => {
    expect(konepsNoticeDetailUrl('R26BK01662455', '000')).toBe(
      'https://www.g2b.go.kr/link/PNPE027_01/single/?bidPbancNo=R26BK01662455&bidPbancOrd=000',
    );
    expect(konepsNoticeDetailUrl('R26BK01662455', '002')).toBe(
      'https://www.g2b.go.kr/link/PNPE027_01/single/?bidPbancNo=R26BK01662455&bidPbancOrd=002',
    );
  });

  /**
   * **인코딩 축**(vr F-2). 공고번호의 문자 집합은 도메인 타입이 제한하지 않는다(blank·trim 만
   * 본다). 템플릿 문자열로 직접 붙인 구현은 `&`·`=` 가 섞인 값에서 **칸을 쪼개** 차수 칸을 둘로
   * 만들거나 덮어쓴다. 기대값은 직렬화기를 공유하지 않는 **리터럴**이라 그 변이가 걸린다.
   */
  it('특수문자 공고번호는 칸을 쪼개지 않는다 — 퍼센트 인코딩 등식', () => {
    expect(konepsNoticeDetailUrl('A&b=c #1/2', '003')).toBe(
      'https://www.g2b.go.kr/link/PNPE027_01/single/?bidPbancNo=A%26b%3Dc+%231%2F2&bidPbancOrd=003',
    );
  });

  it('딥링크는 공고번호·차수에서 조립되고 자동 제출이 아님을 말한다', async () => {
    renderScreen();

    const link = await screen.findByTestId('koneps-deeplink');
    // 기대값을 **다른 길로** 세운다(`URL` ↔ 산출물의 템플릿 + `URLSearchParams`) — 경로·두 칸·
    // 차례를 함께 잠그면서 산출물을 되읽지 않는다.
    const expected = new URL('https://www.g2b.go.kr/link/PNPE027_01/single/');
    expected.searchParams.set('bidPbancNo', NOTICE.noticeNumber);
    expected.searchParams.set('bidPbancOrd', NOTICE.noticeRound);
    expect(link.getAttribute('href')).toBe(expected.toString());
    expect(link.getAttribute('rel')).toContain('noreferrer');
  });

  /**
   * **화면이 그 공고의 차수를 넘기는가**(vr F-1 의 M2b — 호출부가 `'000'` 을 고정하는 변이).
   * 위 함수 등식은 함수만 본다. 이 자리는 **라우트의 쌍이 href 에 닿는지**를 보고, 차수를
   * 리터럴 `002` 로 적어 호출부가 접는 길을 막는다.
   *
   * **공고를 먹이는 자리가 17D 에서 바뀌었다**(main 병합) — 화면은 검색 100 행이 아니라 단건
   * 조회(`readNotice`)로 그 쌍을 읽는다. 그래서 이 test 의 공급원도 그쪽이다. 재는 것은 그대로다:
   * **라우트의 차수가 href 에 닿는가**.
   */
  it('차수가 000 이 아닌 공고는 그 차수로 링크를 만든다', async () => {
    const corrected = { ...NOTICE, noticeRound: '002' };
    mocked.readNotice.mockResolvedValue(corrected);
    mocked.listBidCases.mockResolvedValue([{ ...CASE, noticeRound: corrected.noticeRound }]);
    renderScreen(corrected);

    const link = await screen.findByTestId('koneps-deeplink');
    expect(link.getAttribute('href')).toBe(
      `https://www.g2b.go.kr/link/PNPE027_01/single/?bidPbancNo=${corrected.noticeNumber}&bidPbancOrd=002`,
    );
  });

  /** CR L-6 — 이름이 재는 것과 같아야 한다: 성공 뒤 서버가 주는 상태로 primary 가 바뀐다. */
  it('초안을 만들면 투찰 예정이 되고 primary 가 「제출함」으로 바뀐다', async () => {
    mocked.draftBid.mockResolvedValue({ ...CASE, state: 'BID_PLANNED', caseVersion: 1 });
    mocked.listBidCases.mockResolvedValueOnce([{ ...CASE, state: 'PRICE_RECEIVED' }]);
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED', caseVersion: 1 }]);
    renderScreen();

    fireEvent.change(await screen.findByTestId('record-amount'), { target: { value: '1100000000' } });
    fireEvent.change(await screen.findByTestId('record-vat'), { target: { value: 'INCLUSIVE' } });
    fireEvent.click(await screen.findByTestId('worksheet-primary'));
    // M13/13C — 초안 앞에 **확인**이 선다(§6.2 C 3). 누름이 한 번 늘었을 뿐 보내는 진술은 같다.
    fireEvent.click(await screen.findByTestId('bid-confirm-accept'));

    await waitFor(() => {
      expect(mocked.draftBid).toHaveBeenCalled();
    });
    await waitFor(() => {
      expect(screen.getByTestId('worksheet-primary').textContent).toBe('제출함');
    });
  });

  it('「제출함」은 금액·제출 시각·추첨번호를 담아 기록한다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    mocked.recordBid.mockResolvedValue({ ...CASE, state: 'BID_RECORDED', caseVersion: 2 });
    renderScreen();

    fireEvent.change(await screen.findByTestId('record-amount'), { target: { value: '1100000000' } });
    // 과세 구분은 **기본값이 없다** — 운영자가 고르기 전에는 기록 버튼이 잠겨 있다.
    fireEvent.change(await screen.findByTestId('record-vat'), { target: { value: 'INCLUSIVE' } });
    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    await waitFor(() => {
      expect(mocked.recordBid).toHaveBeenCalledWith(
        CASE.caseId,
        expect.objectContaining({ amountWon: 1_100_000_000, vatTreatment: 'INCLUSIVE' }),
      );
    });
  });

  /**
   * **옛 벽 위의 금액은 그대로 다룬다**(codex r3 R2 — r1·r2 의 처분을 뒤집는다). 1 천조 상한을
   * 걷었으므로 `1_000_000_000_000_001` 은 **적법하게 적힌 금액이고 고칠 수 있는 금액**이다:
   * 폼에 그 수가 **정확히** 들어오고, 고치지 않은 전송은 원래 값과 **같은 수**로 나간다.
   *
   * 벽이 남아 있던 판에서는 이 자리가 「보낼 수 없습니다」를 띄우고 전송이 서버 400 이 됐다 —
   * 즉 **한 번 적힌 금액을 아무도 고칠 수 없었다**.
   */
  it('옛 상한 위의 담아 둔 금액은 폼에 정확히 들어오고 그대로 보낼 수 있다', async () => {
    const justOverOldWall = 1_000_000_000_000_001;
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    mocked.readBidDraft.mockResolvedValue(savedDraftAt(justOverOldWall));
    renderScreen();

    await waitFor(() => {
      expect((screen.getByTestId('record-amount') as HTMLInputElement).value).toBe('1000000000000001');
    });
    expect(screen.queryByTestId('saved-amount-inexact'), '멀쩡한 금액을 막았다').toBeNull();

    fireEvent.change(await screen.findByTestId('record-vat'), { target: { value: 'INCLUSIVE' } });
    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    await waitFor(() => {
      expect(mocked.recordBid).toHaveBeenCalledWith(
        CASE.caseId,
        expect.objectContaining({ amountWon: justOverOldWall }),
      );
    });
  });

  /**
   * **이 화면이 닿지 못하는 금액은 그리지도 고치지도 않는다**(codex r3 R2 · vr r3-F3). 안전 정수
   * 밖의 값은 JSON 으로 오는 순간 **이미 다른 수**다(`…993` 이 `…992` 로 읽힌다). 그 수를 입력에
   * 채우면 운영자가 **보지도 적지도 않은 금액**을 그 칸에서 그대로 보내게 된다 — 그 전송은 장부의
   * 금액을 조용히 바꾼다. 그래서 ① 입력이 비고 ② 두 자리(읽는 카드 · 폼)가 그 사실을 말하고
   * ③ 금액을 바꾸는 걸음이 서지 않는다.
   *
   * 벽은 **계약이 아니라 이 클라이언트**의 것이다 — 서버는 그 금액을 정상으로 받았고 응답에 그대로
   * 싣는다(정확한 표시·수정은 `OPEN-17D-EXACT-AMOUNT-DISPLAY`).
   */
  it('안전 정수 밖의 담아 둔 금액은 입력을 채우지 않고 금액 전송을 막는다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    // **리터럴로 적을 수 없는 수**다 — 그 글자를 적는 것 자체가 정밀도를 잃는다(lint 가 그
    // 사실을 든다). 적힌 수는 `…993` 이고 JSON 왕복이 내놓는 값이 `MAX_SAFE_INTEGER + 2`(`…992`)다.
    mocked.readBidDraft.mockResolvedValue(savedDraftAt(Number.MAX_SAFE_INTEGER + 2));
    renderScreen();

    expect((await screen.findByTestId('saved-amount-inexact')).textContent).toContain('정확히 표시할 수 없습니다');
    const input = screen.getByTestId('record-amount') as HTMLInputElement;
    expect(input.value, '깎인 수가 입력에 들어왔다').toBe('');
    // 읽는 카드 쪽 축은 자기 자리가 잰다(「담아 둔 금액이 안전 정수를 넘으면 수를 그리지
    // 않는다」) — 폼이 선 상태에서는 그 카드가 마운트되지 않는다(입력과 읽는 얼굴은 배타다).

    // 금액을 적어 보내려 해도 그 걸음이 서지 않는다(어떤 수도 적힌 값과 다르다).
    fireEvent.change(input, { target: { value: '1000000000' } });
    fireEvent.change(await screen.findByTestId('record-vat'), { target: { value: 'INCLUSIVE' } });
    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    await waitFor(() => {
      expect(screen.getByTestId('record-blocked').textContent).toContain('고칠 수 없습니다');
    });
    expect(mocked.recordBid, '닿지 못하는 금액 위에 다른 수를 적었다').not.toHaveBeenCalled();
  });

  /**
   * **적은 글자가 이 화면의 한계를 넘는 자리** — 안전 정수 검사만으로는 벽이 서지 않는다
   * (`parseInt` 가 이미 깎인 수를 내고 그 수는 안전 정수다). 그래서 판독이 **글자와 수의 등식**도
   * 센다. 거꾸로 그 등식만으로도 서지 않는다 — 아래 「수는 같은데 본문 글자가 달라지는 금액」이
   * 그 자리다(codex r4 H1). **두 축이 함께** 있어야 닫힌다. 사유는 「적지 않았다」와 다른 말이어야
   * 한다(CR r3 L-4 와 같은 규율).
   */
  it('안전 정수 밖을 적으면 사유를 말하고 보내지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    renderScreen();

    fireEvent.change(await screen.findByTestId('record-amount'), { target: { value: '9007199254740993' } });
    fireEvent.change(await screen.findByTestId('record-vat'), { target: { value: 'INCLUSIVE' } });
    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    await waitFor(() => {
      expect(screen.getByTestId('record-blocked').textContent).toContain('다른 수가 적힙니다');
    });
    expect(mocked.recordBid).not.toHaveBeenCalled();
  });

  /**
   * **글자와 수의 등식만으로는 벽이 서지 않는다**(codex r4 H1). 안전 정수 밖에도 `parseInt` 가
   * 적힌 글자와 **정확히 같은** 값을 내는 자리가 있다(그 크기에서 double 의 간격이 128 이고 적힌
   * 수가 그 배수일 때). 그 값은 BigInt 등식을 지나지만 **본문에 적히는 글자**는 다르다 — 받는
   * 쪽은 글자를 읽으므로 운영자가 적은 금액과 다른 금액이 기록된다. 그래서 두 축을 **함께** 센다:
   * 글자와 수의 등식 **그리고** 그 수가 이 화면이 직렬화할 수 있는 수인가.
   */
  it('수는 같은데 본문 글자가 달라지는 금액은 보내지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    renderScreen();

    // 적힌 글자와 `parseInt` 의 값이 **같다**(BigInt 등식이 통과한다) — 그런데 직렬화하면 `…100`.
    const exactAsDoubleButNotAsText = '1000000000000000128';
    fireEvent.change(await screen.findByTestId('record-amount'), {
      target: { value: exactAsDoubleButNotAsText },
    });
    fireEvent.change(await screen.findByTestId('record-vat'), { target: { value: 'INCLUSIVE' } });
    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    await waitFor(() => {
      expect(screen.getByTestId('record-blocked').textContent).toContain('다른 수가 적힙니다');
    });
    expect(mocked.recordBid, '본문에 다른 금액이 실릴 값을 보냈다').not.toHaveBeenCalled();
  });

  /**
   * **긴 글자가 렌더를 깨지 않는다**(codex r4 H1 둘째 축). `parseInt` 가 `Infinity` 를 내면
   * `BigInt(Infinity)` 가 던지고, 이 판독은 **렌더 중에도** 불린다 — 즉 화면 전체가 사라진다.
   */
  it('자릿수가 너무 긴 금액은 사유를 말하고 화면을 깨지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    renderScreen();

    // **310 자리다**(verifier r4-F1 의 재현 꼴). `parseInt` 가 `Infinity` 를 내고 그 판독이 렌더
    // 중에 돌아, 앞 판에서는 워크시트 전체가 라우터 기본 ErrorBoundary 로 바뀌고 적던 값이 사라졌다.
    fireEvent.change(await screen.findByTestId('record-amount'), { target: { value: '9'.repeat(310) } });
    fireEvent.change(await screen.findByTestId('record-vat'), { target: { value: 'INCLUSIVE' } });
    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    await waitFor(() => {
      expect(screen.getByTestId('record-blocked').textContent).toContain('다른 수가 적힙니다');
    });
    // **화면이 서 있다** — 판독이 던졌으면 이 둘이 사라진다(그 얼굴이 증인이다).
    expect(screen.getByTestId('screen-worksheet')).toBeTruthy();
    expect(screen.getByTestId('record-amount')).toBeTruthy();
    expect(mocked.recordBid).not.toHaveBeenCalled();
  });

  /**
   * **보내는 글자를 적은 글자와 대조한다**(codex r4 H1). 값 비교(`toHaveBeenCalledWith`)는 JS 안의
   * 왕복이라 이 결함을 숨긴다 — 같은 double 이 같은 double 로 돌아오기 때문이다. 받는 쪽이 읽는
   * 것은 **직렬화된 글자**이므로 대조도 글자로 한다.
   */
  it('보낸 본문의 금액 글자가 적은 글자와 같다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    mocked.recordBid.mockResolvedValue({ ...CASE, state: 'BID_RECORDED', caseVersion: 2 });
    renderScreen();

    const typed = '1000000000000001';
    fireEvent.change(await screen.findByTestId('record-amount'), { target: { value: typed } });
    fireEvent.change(await screen.findByTestId('record-vat'), { target: { value: 'INCLUSIVE' } });
    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    await waitFor(() => {
      expect(mocked.recordBid).toHaveBeenCalled();
    });
    const wire = JSON.stringify(mocked.recordBid.mock.calls[0]?.[1]);
    const amountInWire = /"amountWon":(-?\d+)/.exec(wire)?.[1];
    expect(amountInWire, '본문에 금액 칸이 없다 — 이 대조가 공허해진다').toBeDefined();
    expect(amountInWire).toBe(typed);
  });

  it('과세 구분을 고르기 전에는 기록하지 않는다 — 기본값을 지어내지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    renderScreen();

    fireEvent.change(await screen.findByTestId('record-amount'), { target: { value: '1100000000' } });
    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    await waitFor(() => {
      expect(screen.getByTestId('record-blocked').textContent).toContain('과세 구분');
    });
    expect(mocked.recordBid).not.toHaveBeenCalled();
  });

  /**
   * CR H-2 — 「제출함」은 이 제품의 핵심 기록이다. 실패했는데 아무 얼굴도 없으면 운영자는 투찰
   * 기록이 남았는지 알 길이 없다. 실패는 그 사실을 보이고 **서버 상태를 다시 읽는다**.
   */
  it('제출함이 실패하면 그 사실이 뜨고 서버 상태를 다시 읽는다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    mocked.recordBid.mockRejectedValue(new ApiError(409, 'CONFLICT'));
    renderScreen();

    fireEvent.change(await screen.findByTestId('record-amount'), { target: { value: '1100000000' } });
    fireEvent.change(await screen.findByTestId('record-vat'), { target: { value: 'INCLUSIVE' } });
    const callsBefore = mocked.listBidCases.mock.calls.length;
    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    const failure = await screen.findByTestId('write-failure');
    expect(failure.textContent).toContain('기록하지 못했습니다');
    expect(screen.queryByTestId('toast')).toBeNull();
    // 다시 읽기 — 화면이 보이는 상태가 서버의 사실이어야 한다.
    await waitFor(() => {
      expect(mocked.listBidCases.mock.calls.length).toBeGreaterThan(callsBefore);
    });
  });

  it('초안 실패도 같은 얼굴을 쓴다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'PRICE_RECEIVED' }]);
    mocked.draftBid.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    fireEvent.change(await screen.findByTestId('record-amount'), { target: { value: '1100000000' } });
    fireEvent.change(await screen.findByTestId('record-vat'), { target: { value: 'INCLUSIVE' } });
    fireEvent.click(await screen.findByTestId('worksheet-primary'));
    fireEvent.click(await screen.findByTestId('bid-confirm-accept'));

    expect((await screen.findByTestId('write-failure')).textContent).toContain('만들지 못했습니다');
  });

  it('쓰기가 401 이면 로그인으로 가는 길을 보인다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    mocked.recordBid.mockRejectedValue(new ApiError(401, 'UNAUTHENTICATED'));
    renderScreen();

    fireEvent.change(await screen.findByTestId('record-amount'), { target: { value: '1100000000' } });
    fireEvent.change(await screen.findByTestId('record-vat'), { target: { value: 'INCLUSIVE' } });
    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    const failure = await screen.findByTestId('write-failure');
    expect(within(failure).getByRole('link', { name: /로그인/u }).getAttribute('href')).toBe('/login');
  });

  /** CR r2 M-3 — 라벨이 「다시 시도」라면 **실제로 다시 보내야** 한다(앞 판은 얼굴만 닫혔다). */
  it('실패 뒤 「다시 시도」를 누르면 같은 기록을 다시 보낸다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    mocked.recordBid.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    fireEvent.change(await screen.findByTestId('record-amount'), { target: { value: '1100000000' } });
    fireEvent.change(await screen.findByTestId('record-vat'), { target: { value: 'INCLUSIVE' } });
    fireEvent.click(await screen.findByTestId('worksheet-primary'));
    const failure = await screen.findByTestId('write-failure');
    expect(mocked.recordBid).toHaveBeenCalledTimes(1);

    fireEvent.click(within(failure).getByRole('button', { name: '다시 시도' }));

    await waitFor(() => {
      expect(mocked.recordBid).toHaveBeenCalledTimes(2);
    });
    expect(mocked.recordBid.mock.calls[1]).toStrictEqual(mocked.recordBid.mock.calls[0]);
  });

  /**
   * v r3 M-3 — **재전송은 멱등이 아니다.** 하네스로 서버를 직접 쟀다: `BID_RECORDED` 인 건에
   * 같은 본문을 다시 보내면 200 이 돌아오고 기록 행이 하나 더 생긴다(`record_seq` 0·1·2 —
   * 금액이 달라도 받는다). 실패 뒤 다시 읽은 건의 `caseVersion` 이 앞서 있으면 그 쓰기는
   * 닿은 것이므로 **보내지 않는다**.
   */
  it('실패했지만 서버에 닿은 기록은 다시 보내지 않는다 — 중복 행을 만들지 않는다', async () => {
    mocked.listBidCases.mockResolvedValueOnce([{ ...CASE, state: 'BID_PLANNED', caseVersion: 3 }]);
    // 실패 뒤 다시 읽기(onError)가 **앞선 version** 을 돌려준다 = 그 쓰기가 닿았다는 사실.
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_RECORDED', caseVersion: 4 }]);
    mocked.recordBid.mockRejectedValue(new ApiError(504, 'GATEWAY_TIMEOUT'));
    renderScreen();

    fireEvent.change(await screen.findByTestId('record-amount'), { target: { value: '1100000000' } });
    fireEvent.change(await screen.findByTestId('record-vat'), { target: { value: 'INCLUSIVE' } });
    fireEvent.click(await screen.findByTestId('worksheet-primary'));
    const failure = await screen.findByTestId('write-failure');
    expect(mocked.recordBid).toHaveBeenCalledTimes(1);

    fireEvent.click(within(failure).getByRole('button', { name: '다시 시도' }));

    expect((await screen.findByTestId('toast')).textContent).toContain('그 사이 상태가 바뀌었습니다');
    expect(mocked.recordBid).toHaveBeenCalledTimes(1);
  });

  /** 뒤집은 쪽 — 건이 움직이지 않았으면 그 진술을 **그대로 다시** 보낸다(위 test 와 한 쌍이다). */
  it('건이 움직이지 않았으면 같은 진술을 다시 보낸다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED', caseVersion: 3 }]);
    mocked.recordBid.mockRejectedValue(new ApiError(504, 'GATEWAY_TIMEOUT'));
    renderScreen();

    fireEvent.change(await screen.findByTestId('record-amount'), { target: { value: '1100000000' } });
    fireEvent.change(await screen.findByTestId('record-vat'), { target: { value: 'INCLUSIVE' } });
    fireEvent.click(await screen.findByTestId('worksheet-primary'));
    const failure = await screen.findByTestId('write-failure');

    fireEvent.click(within(failure).getByRole('button', { name: '다시 시도' }));

    await waitFor(() => {
      expect(mocked.recordBid).toHaveBeenCalledTimes(2);
    });
    expect(mocked.recordBid.mock.calls[1]).toStrictEqual(mocked.recordBid.mock.calls[0]);
  });

  /**
   * **같은 진술을 다시 누르는 것은 같은 요청이다**(codex r3 R3). 실패 얼굴에는 「다시 시도」가
   * 있지만 운영자는 「근거 확인」을 다시 누를 수도 있다 — 그 누름이 새 이름으로 가면 앞 요청이
   * 닿아 있던 경우 평가 행과 알림함 항목이 **두 번** 적힌다(이 slice 가 없애려는 그 행이다).
   *
   * 키의 꼴도 함께 잰다 — 서버의 CHECK 와 계약의 `pattern` 이 소문자 정규형 UUID 하나만 받으므로,
   * 생성기를 바꿔치우면 **통합 자리에서만** 400 이 된다.
   */
  it('같은 선언으로 다시 누르면 같은 요청 키로 가고 그 꼴이 계약을 지난다', async () => {
    mocked.requestBidPrice.mockRejectedValue(new ApiError(503, 'UNAVAILABLE'));
    renderScreen();

    await askPrice();
    await screen.findByTestId('write-failure');
    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    await waitFor(() => {
      expect(mocked.requestBidPrice).toHaveBeenCalledTimes(2);
    });
    const keys = mocked.requestBidPrice.mock.calls.map((one) => one[0].requestKey);
    expect(keys[1], '같은 진술이 두 이름으로 갔다 — 닿았던 요청이면 두 번 적힌다').toBe(keys[0]);
    for (const key of keys) {
      expect(key).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/);
    }
  });

  /**
   * **다른 진술은 다른 요청이다 — 음성 대조**(M18/18R-2 · 계약 D-7 · 사후 리뷰 L-19).
   *
   * 바로 위 단언은 「같은 선언 → 같은 키」다. 그 **반대쪽**이 없으면 「방문마다 키 하나」로 접는
   * 변이가 전건에서 초록이다 — 리디자인이 입력칸을 걷으면서 이 음성 대조가 사라졌고, 거동은
   * 남아 있었다(`requestKeyFor` 는 지금도 선언값이 다르면 새 이름을 짓는다).
   *
   * 같은 방문에서 선언이 바뀌는 길은 **제안값의 재조회**다. 그 수가 바뀌면 그것은 다른 진술이고,
   * 같은 키로 보내면 서버가 인자 불일치로 거부한다(또는 거부하지 않는 판에서는 운영자가 **그 수로
   * 평가되지 않은 판정**을 자기 수의 답으로 읽는다).
   */
  it('같은 방문에서 선언이 바뀌면 새 요청 키로 간다 — 음성 대조', async () => {
    mocked.requestBidPrice.mockRejectedValue(new ApiError(503, 'UNAVAILABLE'));
    mocked.suggestActiveBids.mockResolvedValue(2);
    const { client } = renderScreen();

    await askPrice('2');
    await waitFor(() => {
      expect(mocked.requestBidPrice).toHaveBeenCalledTimes(1);
    });

    // 제안값이 바뀐다 — 같은 방문, 다른 진술.
    mocked.suggestActiveBids.mockResolvedValue(5);
    await client.invalidateQueries({ queryKey: ['active-bids-suggestion'] });
    await askPrice('5');

    await waitFor(() => {
      expect(mocked.requestBidPrice).toHaveBeenCalledTimes(2);
    });
    const sent = mocked.requestBidPrice.mock.calls.map((one) => one[0]);
    // **비공허** — 두 진술이 실제로 달랐는가(같은 수로 두 번 보냈으면 아래 단언이 공허하다).
    expect([sent[0]?.currentActiveBids, sent[1]?.currentActiveBids]).toStrictEqual([2, 5]);
    expect(sent[1]?.requestKey, '다른 진술이 같은 이름으로 갔다').not.toBe(sent[0]?.requestKey);
  });

  /**
   * **다음 방문의 평가는 새 요청이다** — 이름을 들고 있는 자리가 모듈 수준이면(한 번 지어 계속
   * 쓰면) 다시 찾아와 다시 묻는 평가가 **영원히 첫 결과를 되받는다**(서버가 멱등이므로 조용히
   * 성공한다 — 화면에는 지난 판정이 선다).
   */
  it('다음 방문의 같은 선언은 새 요청 키로 간다', async () => {
    mocked.requestBidPrice.mockResolvedValue(PRICE);
    renderScreen();
    await askPrice('2');
    await waitFor(() => {
      expect(mocked.requestBidPrice).toHaveBeenCalledTimes(1);
    });

    cleanup();
    renderScreen();
    await askPrice('2');

    await waitFor(() => {
      expect(mocked.requestBidPrice).toHaveBeenCalledTimes(2);
    });
    const keys = mocked.requestBidPrice.mock.calls.map((one) => one[0].requestKey);
    expect(keys[1], '방문이 바뀌어도 같은 이름으로 물었다').not.toBe(keys[0]);
  });

  /**
   * **다시 시도는 같은 요청이다**(codex r3 R3) — 보낸 그 진술을 **그 이름으로** 다시 보낸다.
   * 다른 쓰기의 재시도와 같은 처방이고(`writeRetry`), 서버가 같은 키를 멱등으로 받으므로 닿았는지
   * 묻지 않는다.
   *
   * **앞 판을 뒤집는다**(CR r3 M-3 은 「지금 화면에 보이는 선언값을 보낸다」였다): 화면에서 고친
   * 선언은 **다른 진술이고 다른 요청**이다. 같은 키로 고친 값을 보내면 서버가 400 으로 거부하고
   * (인자 불일치), 거부하지 않는 판이라면 운영자는 **고친 수로 평가되지 않은 판정**을 자기가 고친
   * 수의 답으로 읽는다. 고친 값의 자리는 「근거 확인」이다 — 새 키로 간다(위 test).
   */
  it('투찰가 재시도는 보낸 그 진술을 같은 요청 키로 다시 보낸다', async () => {
    mocked.requestBidPrice.mockRejectedValue(new ApiError(503, 'UNAVAILABLE'));
    renderScreen();

    await askPrice('2');
    const failure = await screen.findByTestId('write-failure');
    expect(mocked.requestBidPrice.mock.calls[0]?.[0]).toMatchObject({ currentActiveBids: 2 });

    fireEvent.click(within(failure).getByRole('button', { name: '다시 시도' }));

    await waitFor(() => {
      expect(mocked.requestBidPrice).toHaveBeenCalledTimes(2);
    });
    expect(mocked.requestBidPrice.mock.calls[1]).toStrictEqual(mocked.requestBidPrice.mock.calls[0]);
  });

  /**
   * **복원을 못 읽어도 다시 시도가 멈추지 않는다** — 앞 판의 증인 기구(상관 ID 비교 · 「한 번 더
   * 누르면 확인 없이 보냅니다」 동의)는 **서버에 요청 키가 없어서** 있던 것이다. 지금은 같은 키가
   * 중복을 막으므로 운영자에게 물을 것이 없다: 이 자리는 그 기구가 **돌아오지 않았음**을 잰다
   * (돌아오면 복원이 실패하는 동안 재시도가 한 번 막힌다).
   */
  it('복원을 못 읽는 동안에도 다시 시도가 바로 보낸다', async () => {
    mocked.requestBidPrice.mockRejectedValue(new ApiError(503, 'UNAVAILABLE'));
    mocked.readLatestBidPrice.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    await askPrice();
    const failure = await screen.findByTestId('write-failure');
    fireEvent.click(within(failure).getByRole('button', { name: '다시 시도' }));

    await waitFor(() => {
      expect(mocked.requestBidPrice, '확인을 기다리며 멈췄다 — 운영자가 한 번 더 눌러야 했다').toHaveBeenCalledTimes(2);
    });
    expect(screen.queryByTestId('toast'), '물을 것이 없는데 물었다').toBeNull();
  });

  /** CR r3 M-2 — 얼굴이 「다시 읽었습니다」라고 말하면 그 말이 사실이어야 한다. */
  it('근거 확인 실패도 서버 상태를 다시 읽는다', async () => {
    mocked.requestBidPrice.mockRejectedValue(new ApiError(503, 'UNAVAILABLE'));
    renderScreen();

    const before = mocked.listBidCases.mock.calls.length;
    await askPrice();

    const failure = await screen.findByTestId('write-failure');
    expect(failure.textContent).toContain('다시 읽었습니다');
    await waitFor(() => {
      expect(mocked.listBidCases.mock.calls.length).toBeGreaterThan(before);
    });
  });

  /** v r2 M-3 — 넷 가운데 하나만 「다시 읽기」가 잠겨 있었다. 초안·다시 보기도 잰다. */
  it('초안 실패도 서버 상태를 다시 읽는다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'PRICE_RECEIVED' }]);
    mocked.draftBid.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    fireEvent.change(await screen.findByTestId('record-amount'), { target: { value: '1100000000' } });
    fireEvent.change(await screen.findByTestId('record-vat'), { target: { value: 'INCLUSIVE' } });
    const before = mocked.listBidCases.mock.calls.length;
    fireEvent.click(await screen.findByTestId('worksheet-primary'));
    fireEvent.click(await screen.findByTestId('bid-confirm-accept'));

    await screen.findByTestId('write-failure');
    await waitFor(() => {
      expect(mocked.listBidCases.mock.calls.length).toBeGreaterThan(before);
    });
  });

  it('다시 보기 실패도 얼굴을 내고 서버 상태를 다시 읽는다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'DEFERRED' }]);
    mocked.resumeCase.mockRejectedValue(new ApiError(409, 'CONFLICT'));
    renderScreen();

    const before = mocked.listBidCases.mock.calls.length;
    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    expect((await screen.findByTestId('write-failure')).textContent).toContain('되돌리지 못했습니다');
    await waitFor(() => {
      expect(mocked.listBidCases.mock.calls.length).toBeGreaterThan(before);
    });
  });

  /**
   * CR r3 L-5 — 앞 라운드의 a11y 수정 둘에 **잠금이 없었다**(지우면 전 층이 초록이었다).
   * 선언 입력의 보조 문면이 **프로그램적으로** 묶이는지와, 차단이 `aria-invalid` 로 드러나는지.
   */
  /** CR r3 L-4 — 범위를 넘긴 선언은 **사유가 다르다**(「0 이상의 정수로」는 그에게 틀린 말이다). */
  /**
   * CR r3 L-5 — 표 밖 코드로 목록이 그려지는지(r2 M-6 의 잠금). 직접 색인이 돌아오면 `undefined`
   * 가 렌더되어 **빈 항목**이 서는데, 그것은 「고지가 없다」로 읽힌다.
   */
  it('고지 표에 없는 코드도 미지 문면으로 선다 — 빈 항목이 되지 않는다', async () => {
    // 계약 **밖** 코드를 서버가 보내는 상황이다. 타입은 그것을 막지만 wire 는 막지 못하므로
    // (그래서 `displayOrUnknown` 이 있다) 여기서만 캐스팅으로 그 상황을 만든다.
    const outsideContract = 'SOMETHING_NOT_IN_TABLE' as unknown as (typeof PRICE)['disclosures'][number];
    mocked.requestBidPrice.mockResolvedValue({ ...PRICE, disclosures: [outsideContract] });
    renderScreen();

    await askPrice();

    const list = await screen.findByTestId('disclosures');
    const items = within(list).getAllByRole('listitem');
    expect(items).toHaveLength(1);
    expect(items[0]?.textContent?.trim().length ?? 0).toBeGreaterThan(0);
    expect(items[0]?.textContent).not.toContain('undefined');
  });

  /**
   * CR r4 L-1 — r3 L-5 의 넷 가운데 **`KeyValueRow` 자리**가 아직 잠기지 않았다(실측: `aria-describedby`·
   * `hintNode` 를 걷어도 200 전부 초록). 화면 C 의 기초금액이 화면 B 와 **같은 문면**을 같은
   * `KeyValueRow` 로 낸다 — r2 M-4 가 고친 원래 자리이고 r3 L-10 이 내용 모형을 고친 자리다.
   */
  it('기초금액의 아래층 문면이 보조기기에 닿는다 — KeyValueRow 자리도 잠근다', async () => {
    renderScreen();

    const value = await screen.findByTestId('worksheet-amount');
    const slot = value.closest('dd');
    const describedBy = slot?.getAttribute('aria-describedby');

    expect(describedBy, 'aria-describedby 가 없으면 title 하나로 돌아간 것이다').not.toBeNull();
    expect(document.getElementById(describedBy ?? '')?.textContent).toBe(BASE_AMOUNT_TERM_HINT);
    // 설명은 **그 `<dd>` 안**에 있고(한 용어에 값 하나), 값 단언은 그것을 읽지 않는다.
    expect(slot?.contains(document.getElementById(describedBy ?? ''))).toBe(true);
    expect(value.textContent).not.toContain('추정가격과 다르다');
  });

  /**
   * CR r4 L-2 — 401 `.some()` 수정에 잠금이 없었다(실측: `??` 연쇄로 되돌려도 200 초록).
   * r3 L-2 가 적은 상황을 그대로 쓴다 — **공고 읽기 500 + 건 목록 401**.
   */
  it('앞의 오류가 비 401 이어도 뒤의 401 을 보고 로그인 얼굴을 낸다', async () => {
    mocked.readNotice.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    mocked.listBidCases.mockRejectedValue(new ApiError(401, 'UNAUTHENTICATED'));
    renderScreen();

    const face = await screen.findByTestId('signed-out');
    expect(within(face).getByRole('link', { name: /로그인/u }).getAttribute('href')).toBe('/login');
  });

  /**
   * CR r4 L-3 — 되돌림 재시도만 `writeRetry` 밖에 남아 있었다. 서버가 되돌림을 409 로 막는 것은
   * 이 라운드가 직접 쟀으므로, 닿은 되돌림을 다시 보내면 **성공한 작업에 실패 얼굴**이 선다.
   */
  it('닿은 되돌림은 다시 보내지 않는다 — 네 쓰기가 같은 길로 간다', async () => {
    mocked.listBidCases.mockResolvedValueOnce([{ ...CASE, state: 'DEFERRED', caseVersion: 2 }]);
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'WATCHING', caseVersion: 3 }]);
    mocked.resumeCase.mockRejectedValue(new ApiError(504, 'GATEWAY_TIMEOUT'));
    renderScreen();

    fireEvent.click(await screen.findByTestId('worksheet-primary'));
    const failure = await screen.findByTestId('write-failure');
    expect(mocked.resumeCase).toHaveBeenCalledTimes(1);

    fireEvent.click(within(failure).getByRole('button', { name: '다시 시도' }));

    expect((await screen.findByTestId('toast')).textContent).toContain('그 사이 상태가 바뀌었습니다');
    expect(mocked.resumeCase).toHaveBeenCalledTimes(1);
  });

  /** CR r2 L-5 — 근거 확인(POST)도 쓰기와 같은 얼굴·같은 401 갈래를 쓴다. */
  it('근거 확인이 401 이면 로그인으로 가는 길을 보인다', async () => {
    mocked.requestBidPrice.mockRejectedValue(new ApiError(401, 'UNAUTHENTICATED'));
    renderScreen();

    await askPrice();

    const failure = await screen.findByTestId('write-failure');
    expect(within(failure).getByRole('link', { name: /로그인/u }).getAttribute('href')).toBe('/login');
  });

  it('타임라인은 전이·주체를 API 가 준 순서로 보인다', async () => {
    renderScreen();

    const timeline = await screen.findByTestId('timeline');
    expect(within(timeline).getAllByRole('listitem')).toHaveLength(1);
    expect(timeline.textContent).toContain('관심');
    expect(timeline.textContent).toContain('나');
  });

  /**
   * 명령 칸은 **표의 문면**이다(`OPEN-M9-TIMELINE-COMMAND-WORDING`). 앞 판은 서버가 준 토큰
   * 원문이 그대로 섰고, 그것이 타임라인의 마지막 원문 축이었다.
   */
  it('타임라인의 명령은 문면으로 서고 토큰 원문이 아니다', async () => {
    renderScreen();

    const timeline = await screen.findByTestId('timeline');
    expect(timeline.textContent).toContain('입찰함에 담음');
    expect(timeline.textContent, '명령 토큰 원문이 그대로 섰다').not.toContain('ADD_TO_BID_BOX');
  });

  /**
   * **상태 문면도 표시 모듈의 공용 조회를 지난다**(M11/11B D-11B-3). 앞 판은 이 화면만 자기
   * 폴백을 적어, 표 밖 값에 서버가 준 코드를 문면 자리에 **그대로** 세웠다 — 그러면 화면이
   * 계약에 없는 상태를 아는 것처럼 보인다.
   *
   * 표 밖 값은 계약이 어휘를 닫은 뒤로 **타입으로 만들 수 없다**(그것이 닫은 요점이다). 그래서
   * `string` 에서 좁혀 세운다 — 그 값이 닿는 경로는 배포 비틀림 하나다. 기댓값을 공용 조회에서
   * 끌어오므로 이 단언은 **「두 자리가 같은 문면을 낸다」**를 재고, 화면이 자기 폴백으로 되돌아
   * 가면 그 자리에서 멈춘다.
   */
  it('표 밖 상태는 공용 조회의 문면으로 선다 — 코드 원문이 아니다', async () => {
    const outOfVocabulary: string = 'ON_HOLD';
    mocked.readTimeline.mockResolvedValue([
      {
        caseVersion: 0,
        fromState: null,
        toState: outOfVocabulary as queries.BidTimelineEntry['toState'],
        command: 'ADD_TO_BID_BOX',
        actorKind: 'USER',
        retroactive: false,
        occurredAt: '2026-10-29T05:00:00Z',
      },
    ]);
    renderScreen();

    const timeline = await screen.findByTestId('timeline');
    expect(timeline.textContent, '타임라인이 공용 조회 자리를 지나지 않았다').toContain(
      stateDisplayOf(outOfVocabulary).label,
    );
  });

  /**
   * **화살표 줄의 두 조회도 같은 자리를 지난다**(v M-1 · cr MEDIUM-1). 위 단언은 머리의 도착
   * 상태 하나만 보았고, 출발 → 도착 줄은 **생성 전이가 아닐 때만** 그려지므로 그 두 조회가
   * 잠기지 않은 채였다 — 승인된 표시 변경(D-11B-3)의 잠금이 세 자리 가운데 한 자리에만 서 있었다.
   *
   * 두 줄로 **양쪽을 따로** 가른다: 표 안 출발 + 표 밖 도착 · 표 밖 출발 + 표 안 도착. 한 줄로
   * 양쪽을 표 밖으로 두면 한 조회만 되돌려도 다른 조회의 문면이 남아 단언이 통과할 수 있다.
   *
   * 기댓값은 **화살표로 이은 통째**다 — 조각으로 재면 머리 줄의 같은 문면이 그 포함을 만족시킨다.
   * 표본은 도메인이 명시적으로 거부한 어휘 둘이다(「보류」는 어휘에 없다 — 「나중에」와 「건너뜀」
   * 으로 갈렸다 · 「후보(제안됨/검색됨)」도 이 집합에 없다 — 담는 순간 건이 태어난다). 상류가 그
   * 이름을 채택해 음성 대조가 조용히 공허해지는 자리를 피한다.
   */
  it('화살표 줄의 출발 · 도착도 공용 조회의 문면으로 선다', async () => {
    const outOfVocabularyTo: string = 'ON_HOLD';
    const outOfVocabularyFrom: string = 'PROPOSED';
    const row = (caseVersion: number, fromState: string, toState: string): queries.BidTimelineEntry => ({
      caseVersion,
      fromState: fromState as queries.BidTimelineEntry['fromState'],
      toState: toState as queries.BidTimelineEntry['toState'],
      command: 'RECORD_BID',
      actorKind: 'USER',
      retroactive: false,
      occurredAt: '2026-10-29T05:00:00Z',
    });
    mocked.readTimeline.mockResolvedValue([
      row(1, 'WATCHING', outOfVocabularyTo),
      row(2, outOfVocabularyFrom, 'WATCHING'),
    ]);
    renderScreen();

    const rows = within(await screen.findByTestId('timeline')).getAllByRole('listitem');
    expect(rows[0]?.textContent, '도착 쪽 조회가 공용 자리를 지나지 않았다').toContain(
      `${stateDisplayOf('WATCHING').label} → ${stateDisplayOf(outOfVocabularyTo).label}`,
    );
    expect(rows[1]?.textContent, '출발 쪽 조회가 공용 자리를 지나지 않았다').toContain(
      `${stateDisplayOf(outOfVocabularyFrom).label} → ${stateDisplayOf('WATCHING').label}`,
    );
  });
});

/**
 * M13/13C — **나라장터 넘김**(계약 받는 항목 2 · §6.2 C 4). 이 화면이 대신 제출하지 않으므로
 * 운영자는 금액을 손으로 옮긴다 — 그 옮기는 길에서 나는 실수(「0 을 하나 더/덜」·하한 미달)를
 * 화면이 줄인다: 복사 · 한글 병기 · 하한 대비 여유 · 보내기 전 확인.
 */

/** 하한 여유가 **서는** 응답 — 근거가 `USABLE` 이고 기초금액의 과세 축이 선언돼 있다. */
const PRICED_WITH_FLOOR: queries.BidPriceRequestResponse = {
  ...PRICE,
  floorRateGroundsState: 'USABLE',
  publishedFloorRateFraction: '0.8',
  publishedFloorRateOrigin: 'NOTICE_VALUE',
  baseAmountWon: 1_000_000_000,
  baseAmountVatTreatment: 'INCLUSIVE',
};

/** 클립보드는 **브라우저가 줄 수도, 거부할 수도** 있다. 두 길을 따로 세운다. */
function stubClipboard(writeText: ((text: string) => Promise<void>) | null): void {
  Object.defineProperty(navigator, 'clipboard', {
    configurable: true,
    value: writeText === null ? undefined : { writeText },
  });
}

afterEach(() => {
  Reflect.deleteProperty(navigator, 'clipboard');
});

/** 금액·과세를 적는 자리 — 복사와 확인이 같은 입력을 쓴다. */
function fillAmount(amount: string, vat = 'INCLUSIVE'): void {
  fireEvent.change(screen.getByTestId('record-amount'), { target: { value: amount } });
  fireEvent.change(screen.getByTestId('record-vat'), { target: { value: vat } });
}

describe('화면 C — 금액 복사', () => {
  it('복사를 누르면 원 단위 정수만 클립보드로 가고 그 사실이 보인다', async () => {
    const writeText = vi.fn<(text: string) => Promise<void>>().mockResolvedValue(undefined);
    stubClipboard(writeText);
    renderScreen();
    await screen.findByTestId('koneps-copy');
    fillAmount('1050000000');

    fireEvent.click(screen.getByTestId('koneps-copy'));

    await waitFor(() => expect(writeText).toHaveBeenCalledWith('1050000000'));
    expect((await screen.findByTestId('koneps-copy-status')).textContent).toContain('복사했습니다');
  });

  /**
   * **거부는 조용히 지나가지 않는다.** 클립보드 권한은 브라우저·맥락에 따라 거부되고, 그때
   * 운영자가 할 수 있는 일은 **직접 고르는 것**이다 — 그래서 선택 가능한 원문을 그 자리에 낸다.
   */
  it('클립보드가 거부하면 사유와 선택 가능한 원문이 뜬다', async () => {
    stubClipboard(() => Promise.reject(new Error('denied')));
    renderScreen();
    await screen.findByTestId('koneps-copy');
    fillAmount('1050000000');

    fireEvent.click(screen.getByTestId('koneps-copy'));

    const status = await screen.findByTestId('koneps-copy-status');
    expect(status.textContent).toContain('복사하지 못했습니다');
    const fallback = await screen.findByTestId('koneps-copy-fallback');
    expect((fallback as HTMLInputElement).value).toBe('1050000000');
    expect(fallback.getAttribute('readonly')).not.toBeNull();
  });

  /** 클립보드 **자체가 없는** 맥락(비보안 출처 등)도 같은 길이다 — 아무 일도 안 일어나지 않는다. */
  it('클립보드가 없는 맥락에서도 같은 길로 간다', async () => {
    stubClipboard(null);
    renderScreen();
    await screen.findByTestId('koneps-copy');
    fillAmount('1050000000');

    fireEvent.click(screen.getByTestId('koneps-copy'));

    expect((await screen.findByTestId('koneps-copy-status')).textContent).toContain('복사하지 못했습니다');
    expect((await screen.findByTestId('koneps-copy-fallback')) as HTMLInputElement).not.toBeNull();
  });

  /** **없는 값을 복사하지 않는다** — 금액을 적기 전에는 누를 자리가 막혀 있다. */
  it('금액을 적기 전에는 복사가 막혀 있다', async () => {
    const writeText = vi.fn<(text: string) => Promise<void>>().mockResolvedValue(undefined);
    stubClipboard(writeText);
    renderScreen();

    const copy = await screen.findByTestId('koneps-copy');
    expect((copy as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(copy);
    expect(writeText).not.toHaveBeenCalled();
  });
});

describe('화면 C — 한글 금액 병기', () => {
  it('넘김 카드가 숫자와 한글 병기를 함께 보인다', async () => {
    renderScreen();
    await screen.findByTestId('handoff-amount');
    fillAmount('1050000000');

    expect((await screen.findByTestId('handoff-amount')).textContent).toContain('1,050,000,000');
    expect((await screen.findByTestId('handoff-amount-korean')).textContent).toContain('10억 5000만원');
  });
});

describe('화면 C — 하한 대비 여유', () => {
  /**
   * **화면이 통화를 넘기는가**(codex r4 M2). 칸이 필수라 **빠뜨리면 컴파일이 멈추지만**, 자리에
   * 리터럴 `'KRW'` 를 박으면 컴파일은 지난다 — 그 자리를 이 한 바퀴가 잡는다(응답의 값이 여유
   * 판정에 **닿는가**).
   */
  it('기초금액의 통화가 원이 아니면 여유를 재지 않고 그 사유가 보인다', async () => {
    mocked.requestBidPrice.mockResolvedValue({ ...PRICED_WITH_FLOOR, baseAmountCurrency: 'USD' });
    renderScreen();
    await askPrice();
    fillAmount('820000000');

    const margin = await screen.findByTestId('floor-margin');
    expect(margin.textContent).toContain('통화가 원이 아니라 재지 않습니다');
    expect(margin.textContent, '단위가 다른 두 수를 견주었다').not.toContain('임계 사정률');
  });

  it('근거가 서고 과세 축이 같으면 여유가 선다', async () => {
    mocked.requestBidPrice.mockResolvedValue(PRICED_WITH_FLOOR);
    renderScreen();
    await askPrice();
    fillAmount('820000000');

    const margin = await screen.findByTestId('floor-margin');
    // **율 축이다** — 하한 금액이 아니라 임계 사정률과 두 율을 보인다(verifier H-1).
    expect(margin.textContent).toContain('하한에 닿는 사정률 1.0250');
    expect(margin.textContent).toContain('투찰율 0.8200');
    expect(margin.textContent).toContain('게시 하한율 0.8');
    expect(margin.textContent, '실격을 단정한다').not.toMatch(/걸러진|실격/u);
  });

  it('임계가 1 아래면 그 사실이 보인다 — 추첨이 기초금액과 같아도 하한 아래다', async () => {
    mocked.requestBidPrice.mockResolvedValue(PRICED_WITH_FLOOR);
    renderScreen();
    await askPrice();
    fillAmount('780000000');

    const margin = await screen.findByTestId('floor-margin');
    expect(margin.textContent).toContain('예정가격이 기초금액과 같아도 하한 아래');
    expect(margin.textContent).toContain('하한에 닿는 사정률 0.9750');
  });

  /** 과세 축이 다르면 **재지 않는다** — 0% 나 대시로 접지 않는다(계약). */
  it('과세 축이 다르면 사유가 보이고 숫자가 없다', async () => {
    mocked.requestBidPrice.mockResolvedValue(PRICED_WITH_FLOOR);
    renderScreen();
    await askPrice();
    fillAmount('820000000', 'EXCLUSIVE');

    const margin = await screen.findByTestId('floor-margin');
    expect(margin.textContent).toContain('과세 구분이 서로 달라');
    expect(margin.textContent).not.toContain('%');
  });

  it('근거가 서지 않는 상태에서는 사유만 있고 0% 가 없다', async () => {
    renderScreen();
    await askPrice();
    fillAmount('820000000');

    const margin = await screen.findByTestId('floor-margin');
    expect(margin.textContent).toContain('근거로 쓸 수 없어');
    expect(margin.textContent).not.toContain('0%');
  });

  /**
   * 투찰가를 **요청할 수 있는 상태**에서는 하한율 자체가 없다 — 그 자리를 만들지 않는다.
   * 없는 축을 「재지 못함」으로 그리면 화면이 묻지 않은 것에 답한다(13C 의 판단).
   *
   * **다시 요청할 수 없는 상태는 다른 사실이다** — 아래 v H-1 묶음이 그 자리를 잰다.
   */
  it('요청할 수 있는 상태에서는 여유 자리가 없다', async () => {
    renderScreen();
    await screen.findByTestId('handoff-amount');

    expect(screen.queryByTestId('floor-margin')).toBeNull();
  });
});

/**
 * **다시 연 화면의 빈 자리는 사유를 든다**(v H-1 high · cr D14 low — 같은 계열).
 *
 * 투찰가 응답은 **그것을 받은 화면에서만** 산다(계약에 다시 읽는 operation 이 없고, 상태를 민
 * 뒤에는 요청 경로도 없다). 초안을 만든 날과 나라장터에 내는 날이 다른 것이 보통 흐름이라,
 * 그 날 화면을 다시 열면 자격 카드와 「하한 대비 여유」가 **빈칸으로 접혔다** — 운영자는
 * 「여유 표시가 없다」를 「문제없다」로 읽는다. 해를 입는 자리가 투찰 금액이다.
 *
 * 사유는 **다음 전이의 표에서 유도한다**(`nextActionOf`) — 상태 집합을 화면이 한 벌 더 적지
 * 않고, 상태가 늘어도 이 자리가 따라온다. 두 축이 갈린다: **요청할 수 있는가**(그러면 다음
 * 걸음을 말한다) ↔ **다시 요청할 수 없는가**(그러면 그 사실을 말한다).
 */
describe('화면 C — 투찰가 응답 없이 다시 연 화면 (v H-1 · cr D14)', () => {
  const STATES = Object.keys(BID_CASE_STATE_DISPLAY) as readonly queries.BidCase['state'][];

  /** 자리마다 다른 **축 이름** — 주장을 맞대려면 이 꼬리를 떼야 한다. */
  const AXIS_TAILS = [
    '자격 판정을 잴 수 없습니다.',
    '투찰가 3안과 그 근거를 볼 수 없습니다.',
    '하한 대비 여유를 잴 수 없습니다.',
  ] as const;

  /** 축 이름을 뗀 나머지와, **실제로 뗐는가**. 못 뗀 것을 조용히 통과시키지 않는다. */
  const claimOf = (text: string): { readonly claim: string; readonly ends: boolean } => {
    const tail = AXIS_TAILS.find((one) => text.endsWith(one));
    return { claim: tail === undefined ? text : text.slice(0, -tail.length), ends: tail !== undefined };
  };

  /** 받은 응답이 손에 없는 자리 전수 — 그 가운데 **빈칸으로 접히는 자리가 없다**. */
  it.each(STATES)('%s — 응답이 없으면 자격 자리가 사유를 든다(빈칸으로 접지 않는다)', async (state) => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state }]);
    renderScreen();
    await screen.findByTestId('worksheet-case-state');

    // 응답이 손에 없으므로 자격 카드 자신은 서지 않는다 — 그 자리가 **사유**를 든다.
    expect(screen.queryByTestId('qualification'), '응답 없이 자격 카드가 섰다').toBeNull();
    const absent = await screen.findByTestId('qualification-absent');
    expect((absent.textContent ?? '').trim().length, '사유가 비었다').toBeGreaterThan(0);
  });

  /**
   * **세 자리가 서로를 부정하지 않는다**(cr r1 HIGH).
   *
   * 앞 판은 자격 축만 다음 행동별 표를 쓰고 나머지 둘이 한 문장을 공유했다 — 그래서 「나중에」
   * 건의 한 화면에서 윗줄이 「되돌린 뒤 요청하면 온다」고 하고 아랫줄 둘이 「다시 요청할 수
   * 없다」고 말했다. **그 틈이 test 를 지나간 까닭**은 전수 단언이 「비지 않음」만 보고, 세 얼굴
   * 비교가 세 상태에서만 돌았기 때문이다. 그래서 **상태 전수 × 자리 셋**을 본다.
   *
   * 어느 자리가 서는가는 **다음 전이의 표에서 유도한다** — 기대값을 손으로 적으면 그 표가 바뀔
   * 때 둘이 갈린다.
   */
  it.each(STATES)('%s — 사유 자리 셋이 한 표에서 나온다', async (state) => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state }]);
    renderScreen();
    await screen.findByTestId('worksheet-case-state');

    const next = nextActionOf(state);
    /**
     * 투찰가를 **이 화면에서 곧 물을 수 있는가** — 요청 버튼이 여기 있거나(`REQUEST_PRICE`),
     * 「다시 보기」 한 번이면 그 길이 열린다(`RESUME`). 그 둘에서는 자격 자리만 다음 걸음을
     * 말하고 나머지 둘은 **자리 자체를 만들지 않는다**(13C 의 판단).
     */
    const hasPathToAsk = next !== null && (next.kind === 'REQUEST_PRICE' || next.kind === 'RESUME');
    /** 넘김 카드는 다음 전이가 있을 때만 선다 — 하한 여유 자리는 그 카드 **안**이다. */
    const handoffStands = next !== null;

    const qualification = (await screen.findByTestId('qualification-absent-why')).textContent ?? '';
    const priceCard = screen.queryByTestId('price-card-absent');
    const margin = screen.queryByTestId('floor-margin');

    expect(priceCard !== null, '투찰가 카드의 사유').toBe(!hasPathToAsk);
    expect(margin !== null, '하한 여유 자리').toBe(handoffStands && !hasPathToAsk);

    /**
     * **잰 적이 있다고 전제하지 않는다**(r2 v L1). 「**다시** 잴/볼/요청」은 전에 한 번 쟀다는
     * 말인데, 관심에서 바로 건너뛴 건이나 마감이 지난 건은 응답을 받은 적이 없고 화면은 **그
     * 사실을 알 수 없다**. 「다시 **보기**」(버튼 이름)는 그 꼴이 아니므로 낱말을 함께 본다.
     */
    for (const text of [qualification, priceCard?.textContent ?? '', margin?.textContent ?? '']) {
      expect(text, '잰 적이 있다고 전제한다').not.toMatch(/다시 (?:잴|볼|요청)/u);
    }

    /**
     * 서는 자리끼리 **같은 주장**을 한다. 주장은 「축 이름을 뗀 나머지」다 — 한 화면의 두 문장이
     * 서로를 부정하지 않는 것이 이 단언의 일이다(앞 판은 윗줄이 「되돌린 뒤 요청하면 온다」,
     * 아랫줄이 「다시 요청할 수 없다」였다).
     */
    for (const other of [priceCard, margin]) {
      if (other === null) {
        continue;
      }
      const mine = claimOf(other.textContent ?? '');
      const theirs = claimOf(qualification);
      // **비공허** — 축 이름을 실제로 뗐는가. 못 떼면 아래 비교가 글자 전체를 맞대게 된다.
      expect(mine.ends, `${other.textContent ?? ''}: 축 이름을 떼지 못했다`).toBe(true);
      expect(theirs.ends, `${qualification}: 축 이름을 떼지 못했다`).toBe(true);
      expect(mine.claim, '자격 자리와 다른 주장을 한다').toBe(theirs.claim);
    }
  });

  /**
   * **문면을 축어로 못박는 세 상태**(팀장 지시). 구조 단언은 「어느 자리가 서는가」를 들고 이
   * 단언이 **무슨 말을 하는가**를 든다 — 둘이 함께 있어야 사유가 조용히 뒤집히지 않는다.
   */
  it.each([
    ['DEFERRED' as const, '다시 보기로 되돌린 뒤 자격·하한 근거를 확인하면 자격 판정이 함께 옵니다.', null, null],
    [
      'PRICE_RECEIVED' as const,
      '자격·하한 근거는 확인한 화면에서만 보입니다 — 이 화면에서는 자격·하한 근거를 확인할 수 없어 자격 판정을 잴 수 없습니다.',
      '자격·하한 근거는 확인한 화면에서만 보입니다 — 이 화면에서는 자격·하한 근거를 확인할 수 없어 투찰가 3안과 그 근거를 볼 수 없습니다.',
      '자격·하한 근거는 확인한 화면에서만 보입니다 — 이 화면에서는 자격·하한 근거를 확인할 수 없어 하한 대비 여유를 잴 수 없습니다.',
    ],
    [
      'BID_PLANNED' as const,
      '자격·하한 근거는 확인한 화면에서만 보입니다 — 이 화면에서는 자격·하한 근거를 확인할 수 없어 자격 판정을 잴 수 없습니다.',
      '자격·하한 근거는 확인한 화면에서만 보입니다 — 이 화면에서는 자격·하한 근거를 확인할 수 없어 투찰가 3안과 그 근거를 볼 수 없습니다.',
      '자격·하한 근거는 확인한 화면에서만 보입니다 — 이 화면에서는 자격·하한 근거를 확인할 수 없어 하한 대비 여유를 잴 수 없습니다.',
    ],
  ])('%s 의 세 문면이 이것이다', async (state, qualification, priceCard, margin) => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state }]);
    renderScreen();
    await screen.findByTestId('worksheet-case-state');

    expect((await screen.findByTestId('qualification-absent-why')).textContent).toBe(qualification);
    expect(screen.queryByTestId('price-card-absent')?.textContent ?? null).toBe(priceCard);
    expect(screen.queryByTestId('floor-margin')?.textContent ?? null).toBe(margin);
  });

  /**
   * 기대값을 **리터럴로** 박는다(cr r1 L-8). 산출 함수에서 뽑으면 그 표가 회귀할 때 기대값이 함께
   * 움직여 이 자리가 조용히 공허해진다 — 표 자체는 `caseDisplay.test.ts` 가 따로 잠그고 있지만
   * (`WATCHING` 두 축 · `BID_PLANNED` 문면 · 끝난 상태 `null`), 그 잠금에 기대는 것과 이 자리가
   * 스스로 서는 것은 다른 일이다.
   */
  const DRAFT_NOTE_STATES: readonly queries.BidCase['state'][] = ['BID_PLANNED'];

  /**
   * **「다시 적으십시오」는 초안이 있는 자리에서만**(v F5). 담아 두고 바로 「나중에」로 내려놓은
   * 건에는 초안도 응답도 없었는데 앞 판이 「**다시** 적으십시오」라고 말했다. 다음 걸음이
   * 「제출함」이라는 것이 곧 초안이 있다는 뜻이다(상태 표의 `why`).
   */
  it.each(STATES)('%s — 초안 금액 안내가 서는지는 다음 걸음이 「제출함」인지와 같다', async (state) => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state }]);
    renderScreen();
    await screen.findByTestId('worksheet-case-state');
    // **되읽기를 기다린다**(M17/17D ②) — 조회가 답하기 전에 「없다」를 말하면 그것은 지어낸
    // 사실이다. 그래서 안내가 서는 시점이 조회 뒤로 옮겨졌다.
    await waitFor(() => {
      expect(mocked.readBidDraft).toHaveBeenCalled();
    });

    await waitFor(() => {
      expect(
        screen.queryByTestId('draft-amount-not-readable') !== null,
        '초안 금액 안내',
      ).toBe(DRAFT_NOTE_STATES.includes(state));
    });
  });

  /** 되읽은 초안이 **있으면** 그 안내가 서지 않는다 — 음성 대조(M17/17D ②). */
  it('담아 둔 초안이 있으면 초안 금액 안내가 서지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    mocked.readBidDraft.mockResolvedValue({
      amountWon: 1_000_000,
      amountCurrency: 'KRW',
      amountVatTreatment: 'INCLUSIVE',
      amountOrigin: 'OPERATOR_ENTERED',
      chosenOptionRef: null,
      presentedAt: '2026-12-01T00:00:00Z',
      snapshotNoticeRevision: 1,
      snapshotTakenAt: '2026-12-01T00:00:00Z',
    });
    renderScreen();

    await waitFor(() => {
      expect((screen.getByTestId('record-amount') as HTMLInputElement).value).toBe('1000000');
    });
    expect(screen.queryByTestId('draft-amount-not-readable'), '있는 초안을 없다고 말했다').toBeNull();
  });

  /**
   * **「없다」와 「못 읽었다」는 안내가 서는 상태에서 갈라야 한다**(vr r1 F-5). 앞 판의 실패 test 는
   * 기본 상태(다음 걸음이 「제출함」이 아니다)에서 돌아 `toBeNull()` 이 **공허**했고, 그래서 전제를
   * `undefined` 까지 넓히는 변이(`draft.data === null` → `== null`)가 초록이었다. 그 변이는 조회
   * 실패·대기 중에 「담아 둔 초안이 없습니다」를 띄운다 — 못 읽은 것을 없다고 말하는 거짓이다.
   */
  it('초안 조회가 실패하면 「없다」가 아니라 「못 읽었다」가 선다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    mocked.readBidDraft.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    expect((await screen.findByTestId('saved-form-unreadable')).textContent).toContain('불러오지 못했습니다');
    expect(screen.queryByTestId('draft-amount-not-readable'), '못 읽은 것을 없다고 말했다').toBeNull();
  });

  /** 같은 축의 나머지 반쪽 — **답하기 전**에도 「없다」를 말하지 않는다(vr r1 F-5 · 양성 대조 포함). */
  it('초안 조회가 답하기 전에는 「없다」를 말하지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    let settleDraft: (value: queries.BidDraftView | null) => void = () => undefined;
    mocked.readBidDraft.mockReturnValue(
      new Promise<queries.BidDraftView | null>((resolve) => {
        settleDraft = resolve;
      }),
    );
    renderScreen();

    await screen.findByTestId('record-amount');
    expect(screen.queryByTestId('draft-amount-not-readable'), '답하기 전에 없다고 말했다').toBeNull();

    settleDraft(null);
    await waitFor(() => {
      expect(screen.queryByTestId('draft-amount-not-readable'), '답이 온 뒤에는 안내가 선다').not.toBeNull();
    });
  });

  /**
   * **되살림이 도는 동안 부재의 사유를 세우지 않는다**(codex r4 M3). 앞 판은 공고만 있고 스냅샷
   * GET 이 늦으면 「불러오는 중」과 「이 상태에서는 확인하지 않으므로 볼 수 없습니다」를 **함께**
   * 보였다 — 뒤 문장은 조회가 404 로 끝났을 때의 사실이다. 초안 축이 이미 지는 규율과 같다.
   */
  it('되살림이 도는 동안에는 부재의 사유를 세우지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'WON' }]);
    let settlePrice: (value: queries.BidPriceRequestResponse | null) => void = () => undefined;
    mocked.readLatestBidPrice.mockReturnValue(
      new Promise<queries.BidPriceRequestResponse | null>((resolve) => {
        settlePrice = resolve;
      }),
    );
    renderScreen();

    const reading = (await screen.findByTestId('qualification-absent')).textContent ?? '';
    expect(reading, '답하기 전에 부재의 사유를 세웠다').not.toContain('확인한 화면에서만');
    expect(reading).toContain('불러오는 중');

    // **양성 대조** — 답이 404 로 오면 그 사유가 선다.
    settlePrice(null);
    await waitFor(() => {
      expect(screen.getByTestId('qualification-absent').textContent ?? '').toContain('확인한 화면에서만');
    });
  });

  /** 전제가 **받았다고 단정하지 않는다**(v F5) — 응답을 받은 적 없는 건에도 서는 글자다. */
  it('사유의 전제가 응답 수신을 단정하지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    renderScreen();

    const text = (await screen.findByTestId('qualification-absent-why')).textContent ?? '';
    expect(text, '받았다고 단정한다').not.toContain('받은 자격·하한 근거');
    expect(text).toContain('자격·하한 근거는 확인한 화면에서만');
  });

  /**
   * **사유가 상태에 따라 갈린다.** 한 문장으로 접으면 「요청하면 온다」와 「다시 못 받는다」가
   * 같은 얼굴이 되고, 그 둘은 운영자가 할 일이 다르다.
   */
  it('요청 전 · 다시 못 받음 · 다음 걸음 없음이 서로 다른 사유다', async () => {
    const textOf = async (state: queries.BidCase['state']): Promise<string> => {
      cleanup();
      mocked.listBidCases.mockResolvedValue([{ ...CASE, state }]);
      renderScreen();
      await screen.findByTestId('worksheet-case-state');
      return (await screen.findByTestId('qualification-absent')).textContent ?? '';
    };

    const canAsk = await textOf('WATCHING');
    const cannotAsk = await textOf('BID_PLANNED');
    const settled = await textOf('WON');

    expect(new Set([canAsk, cannotAsk, settled]).size, '사유가 한 얼굴로 접혔다').toBe(3);
    // 물을 수 있는 자리는 **다음 걸음**을 말한다 — 「다시 못 받는다」가 아니다. 글자는
    // **사전에서** 온다(M17/17A D-3).
    expect(canAsk).toContain(`${GROUNDS_CHECK_VERB_STEM}하면`);
    // 다시 못 받는 자리는 **그 사실**을 말한다. 전제는 세 자리가 같은 글자를 쓴다.
    expect(cannotAsk).toContain('확인한 화면에서만');
    expect(settled).toContain('확인한 화면에서만');
  });

  /**
   * **H-1 의 핵심 자리** — 「하한 미달 즉시 실격」 가드가 다시 연 화면에서 빈칸으로 접혔다.
   * 투찰 예정 건(다시 요청할 수 없다)에서 그 자리가 사유를 든다.
   */
  it('투찰 예정 건을 다시 열면 하한 여유 자리가 사유를 든다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    renderScreen();

    const margin = await screen.findByTestId('floor-margin');
    expect(margin.textContent).toContain('확인한 화면에서만');
    expect(margin.textContent).toContain('하한 대비 여유');
    // 숫자를 지어내지 않는다 — 재지 못한 자리에 0% 를 그리지 않는다.
    expect(margin.textContent).not.toContain('%');
  });

  /**
   * 기록할 금액을 직접 적어야 하는 사실도 그 자리에서 말한다 — **읽어 봤는데 초안이 없다**.
   *
   * **글자가 사용자의 말이다**(M17/17A D-2 · 리뷰 §7.8): 내부 어휘(「표면」·「계약」)가 걷힌
   * 것은 그대로이고, M17/17D 가 되읽기를 들이면서 사실 자체가 「없다」로 좁아졌다.
   */
  it('투찰 예정 건의 투찰가 카드가 담아 둔 초안이 없다고 말한다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    renderScreen();

    const card = await screen.findByTestId('worksheet-price-card');
    // M17/17D ② — 사실이 「불러올 수 없다」에서 「읽어 봤고 없다」로 바뀌었다.
    await waitFor(() => {
      expect(card.textContent).toContain('담아 둔 초안이 없습니다');
    });
    expect(card.textContent).toContain('직접 입력해 주세요');
    // 걷어 낸 내부 어휘가 돌아오지 않는다 — 더하기만 한 변경이면 위 두 줄은 초록이다.
    for (const retired of ['표면', '계약']) {
      expect(card.textContent ?? '', `내부 어휘 「${retired}」가 남았다`).not.toContain(retired);
    }
  });

  /**
   * **음성 대조** — 응답이 손에 있으면 이 사유들이 하나도 서지 않는다. 더하기만 한 변경이면
   * 위 단언들은 응답이 있는 자리에서도 통과한다.
   */
  it('응답이 손에 있으면 사유 자리가 전부 걷힌다', async () => {
    mocked.requestBidPrice.mockResolvedValue(PRICED_WITH_FLOOR);
    renderScreen();
    await askPrice();
    fillAmount('820000000');

    expect(await screen.findByTestId('qualification')).not.toBeNull();
    expect(screen.queryByTestId('qualification-absent'), '응답이 있는데 사유가 섰다').toBeNull();
    const margin = await screen.findByTestId('floor-margin');
    expect(margin.textContent).toContain('하한에 닿는 사정률');
    expect(margin.textContent).not.toContain('받은 화면에서만');
    expect(screen.getByTestId('worksheet-price-card').textContent).not.toContain('기록할 금액은 다시 적어 주세요');
  });
});

/**
 * **종단 건의 투찰가 카드에 쓸 수 없는 입력이 남지 않는다**(cr D6 · §12.3 (aa) ⓖ).
 *
 * 머리가 「할 걸음이 없다」고 말하는 바로 아래에서 카드가 「초안과 기록이 같은 입력을 씁니다」와
 * 입력 넷을 내밀면 — 누를 자리가 하나도 없는데 — 운영자가 금액을 적고 보낼 자리를 찾는다.
 * 조건은 **다음 전이의 표**에서 유도하고, 근거 절(읽는 표면)은 함께 걷지 않는다.
 */
describe('화면 C — 종단 건의 투찰가 입력 (cr D6)', () => {
  const STATES = Object.keys(BID_CASE_STATE_DISPLAY) as readonly queries.BidCase['state'][];

  it.each(STATES)('%s — 입력 묶음이 서는지는 다음 전이가 있는지와 같다', async (state) => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state }]);
    renderScreen();
    await screen.findByTestId('worksheet-case-state');

    const hasNext = nextActionOf(state) !== null;
    expect(screen.queryByTestId('record-amount') !== null, '투찰 금액 입력').toBe(hasNext);
    expect(screen.queryByTestId('record-vat') !== null, '과세 구분').toBe(hasNext);
    expect(screen.queryByTestId('record-draw-numbers') !== null, '추첨번호').toBe(hasNext);
    expect(screen.queryByTestId('record-memo') !== null, '메모').toBe(hasNext);
    // 입력에 쓸 곳이 있다고 말하는 그 문장도 같은 표를 따른다(cr N-4 — 거짓 약속은 문장이다).
    expect(screen.queryByText(/초안과 기록이 같은 입력을 씁니다/u) !== null, '그 문장').toBe(hasNext);
  });

  /** **근거 절은 읽는 표면이다** — 입력을 걷는 가드가 그것까지 걷지 않는다. */
  it('응답이 손에 있으면 근거 절은 서고 입력과 함께 걷히지 않는다', async () => {
    renderScreen();
    await askPrice();

    expect(await screen.findByTestId('grounds-section')).not.toBeNull();
    expect(screen.getByTestId('bid-price-menu')).not.toBeNull();
    expect(screen.getByTestId('verdict')).not.toBeNull();
  });

  /** 종단에서도 **카드 자신은 선다** — 통째로 걷으면 투찰가에 대해 아무 말도 하지 않는다. */
  it('종단에서 투찰가 카드는 서고 그 자리에 사유가 있다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'WON' }]);
    renderScreen();

    const card = await screen.findByTestId('worksheet-price-card');
    expect(card.textContent).toContain('확인한 화면에서만');
    expect(screen.queryByTestId('record-amount')).toBeNull();
  });
});

/** 전체 리뷰의 low 둘 — 머리의 개발 어휘와 넘김 금액의 **틀린 사유**(v L-3). */
describe('화면 C — 문면 low 둘 (v L-3)', () => {
  /**
   * 「전이」는 **상태 기계의 낱말**이고 운영자의 낱말이 아니다. 그리고 그 자리의 상태 집합에는
   * 개찰 대기처럼 **끝나지 않은** 건도 들어 있어, 「끝났다」로 적으면 그것도 거짓이다.
   */
  it('다음 걸음이 없는 자리에 개발 어휘가 없다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'AWAITING_OPENING' }]);
    renderScreen();
    await screen.findByTestId('worksheet-case-state');

    const head = document.querySelector('header')!;
    expect(head.textContent, '개발 어휘가 남았다').not.toContain('전이');
    // 비공허 — 그 자리가 **무언가는** 말한다(문장을 지워서 통과하지 않게).
    expect(head.textContent).toContain('이 화면에서');
  });

  /**
   * 넘김 카드의 투찰 금액은 **입력칸을 비추는 읽기 자리**다. 운영자가 아직 적지 않은 칸에
   * 「응답은 왔고 그 칸이 비었다」를 쓰면 화면이 서버에게 없는 빚을 지운다.
   */
  it('아직 적지 않은 투찰 금액의 사유가 서버 축이 아니다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    renderScreen();

    const amount = await screen.findByTestId('handoff-amount');
    expect(amount.textContent).toBe(absenceTextOf('notEntered'));
    expect(amount.textContent).not.toBe(absenceTextOf('notSent'));
  });
});

/**
 * **확인 단계는 「투찰 예정 초안」에만 선다**(§6.2 C 3 「안을 고르면 확인 → 초안이 만들어진다」).
 * 「제출함」은 §6.2 C 5 가 「한 번으로 ④ 완료」로 못박은 자리라 확인을 더하지 않는다.
 */
describe('화면 C — 보내기 전 확인', () => {
  it('초안을 누르면 확인이 뜨고 아직 보내지 않는다', async () => {
    renderScreen();
    await askPrice();
    fillAmount('1050000000');

    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    expect(await screen.findByTestId('bid-confirm')).not.toBeNull();
    expect(mocked.draftBid).not.toHaveBeenCalled();
  });

  it('확인은 보낼 금액을 숫자와 한글로 함께 보인다', async () => {
    renderScreen();
    await askPrice();
    fillAmount('1050000000');
    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    const confirm = await screen.findByTestId('bid-confirm');
    expect(confirm.textContent).toContain('이 금액으로 투찰하시겠습니까');
    expect(confirm.textContent).toContain('1,050,000,000');
    expect(confirm.textContent).toContain('10억 5000만원');
  });

  it('확인을 누르면 그 금액으로 초안이 간다', async () => {
    mocked.draftBid.mockResolvedValue({ ...CASE, state: 'BID_PLANNED', caseVersion: 1 });
    renderScreen();
    await askPrice();
    fillAmount('1050000000');
    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    fireEvent.click(await screen.findByTestId('bid-confirm-accept'));

    await waitFor(() =>
      expect(mocked.draftBid).toHaveBeenCalledWith(
        CASE.caseId,
        expect.objectContaining({ amountWon: 1_050_000_000, vatTreatment: 'INCLUSIVE' }),
      ),
    );
  });

  it('취소하면 보내지 않고 적은 금액이 남는다', async () => {
    renderScreen();
    await askPrice();
    fillAmount('1050000000');
    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    fireEvent.click(await screen.findByTestId('bid-confirm-cancel'));

    expect(screen.queryByTestId('bid-confirm')).toBeNull();
    expect(mocked.draftBid).not.toHaveBeenCalled();
    expect((screen.getByTestId('record-amount') as HTMLInputElement).value).toBe('1050000000');
  });

  /**
   * **확인한 금액과 보내는 금액이 갈리지 않는다.** 확인을 열어 둔 채 입력을 고치면 그 확인은
   * 다른 수를 가리킨다 — 그때 확인은 **닫힌다**(다시 누르면 새 금액으로 다시 묻는다).
   */
  it('확인을 열어 둔 채 금액을 고치면 확인이 닫힌다', async () => {
    renderScreen();
    await askPrice();
    fillAmount('1050000000');
    fireEvent.click(await screen.findByTestId('worksheet-primary'));
    await screen.findByTestId('bid-confirm');

    fireEvent.change(screen.getByTestId('record-amount'), { target: { value: '1050000001' } });

    expect(screen.queryByTestId('bid-confirm')).toBeNull();
    expect(mocked.draftBid).not.toHaveBeenCalled();
  });

  it('금액·과세가 없으면 확인이 뜨지 않고 무엇이 없는지 말한다', async () => {
    renderScreen();
    await askPrice();

    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    expect(screen.queryByTestId('bid-confirm')).toBeNull();
    expect((await screen.findByTestId('record-blocked')).textContent).toContain('투찰 금액');
  });

  it('「제출함」에는 확인 단계가 없다 — 한 번 누르면 기록된다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED', caseVersion: 1 }]);
    mocked.recordBid.mockResolvedValue({ ...CASE, state: 'BID_RECORDED', caseVersion: 2 });
    renderScreen();
    await screen.findByTestId('record-amount');
    fillAmount('1050000000');

    fireEvent.click(await screen.findByTestId('worksheet-primary'));

    await waitFor(() => expect(mocked.recordBid).toHaveBeenCalledTimes(1));
    expect(screen.queryByTestId('bid-confirm')).toBeNull();
  });
});

/**
 * **점진적 공개**(계약 받는 항목 11). 판정·근거·자격·고지 네 절이 요약 한 줄로 서고 펼치면
 * 전부 보인다. 요약은 **그 절의 핵심 상태**를 들어, 펼치지 않고도 판정을 읽을 수 있다.
 */
describe('화면 C — 네 절의 접기', () => {
  const sections = [
    ['판정', 'verdict', '판정 전에 멈춤'],
    ['3안 자리', 'bid-price-menu', '아직 산출 안 함'],
    ['자격', 'qualification', '판정 보류'],
    ['고지', 'disclosures-section', '고지'],
  ] as const;

  it.each(sections)('%s 절이 접힌 상태로 서고 요약이 핵심 상태를 든다', async (_label, testId, summaryText) => {
    renderScreen();
    await askPrice();

    const section = await screen.findByTestId(testId);
    expect(section.tagName.toLowerCase()).toBe('details');
    expect((section as HTMLDetailsElement).open).toBe(false);
    const summary = within(section).getByTestId(`${testId}-summary`);
    expect(summary.textContent).toContain(summaryText);
  });

  it('근거 절도 같은 꼴이다', async () => {
    renderScreen();
    await askPrice();

    const section = await screen.findByTestId('grounds-section');
    expect((section as HTMLDetailsElement).open).toBe(false);
    expect(within(section).getByTestId('grounds-section-summary').textContent).toContain('게시 하한율');
  });

  /**
   * **얼린 기초금액도 그릴 수 없으면 수를 내지 않는다**(codex r2 R2 ⓐ). 복원 응답이 드는 수이고
   * 응답의 `maximum` 은 과거 행을 보증하지 않는다 — 담아 둔 금액과 같은 축이다.
   */
  it('기초금액이 안전 정수를 넘으면 수 대신 사유가 선다', async () => {
    mocked.requestBidPrice.mockResolvedValue({ ...PRICE, baseAmountWon: Number.MAX_SAFE_INTEGER + 2 });
    renderScreen();
    await askPrice();
    const section = await screen.findByTestId('grounds-section');

    (section as HTMLDetailsElement).open = true;

    const shown = within(section).getByTestId('base-amount').textContent ?? '';
    expect(shown).toContain('표시할 수 없는 금액');
    expect(shown, '화면이 틀린 금액을 그렸다').not.toContain('9,007,199,254,740,992');
  });

  /**
   * **통화 칸을 읽는다**(codex r3 신설 ②). 앞 판은 이 자리에 `null` 을 **못박아** 넘기고 그
   * 근거를 「통화 칸이 없는 자리」라고 적었는데, 계약의 평가 응답에는 `baseAmountCurrency` 가
   * **있다** — 다른 통화의 수에 화면이 「원」을 붙이는 거짓 진술이고, 금액의 단위를 추측하지
   * 않는다는 도메인 규율과 정면으로 어긋난다. 세 갈래(아는 단위 · 모르는 코드 · 칸 부재)를 잰다.
   */
  async function openGroundsWith(price: queries.BidPriceRequestResponse): Promise<string> {
    mocked.requestBidPrice.mockResolvedValue(price);
    renderScreen();
    await askPrice();
    const section = await screen.findByTestId('grounds-section');
    (section as HTMLDetailsElement).open = true;
    return within(section).getByTestId('base-amount').textContent ?? '';
  }

  it('기초금액의 통화가 아는 단위면 그 단위로 그린다', async () => {
    const shown = await openGroundsWith({ ...PRICE, baseAmountCurrency: 'KRW' });
    expect(shown).toContain('1,200,000,000');
    expect(shown).toContain('원');
  });

  it('기초금액의 통화가 모르는 코드면 수를 그리지 않고 그 코드를 든다', async () => {
    const shown = await openGroundsWith({ ...PRICE, baseAmountCurrency: 'USD' });
    expect(shown, '다른 통화의 수에 「원」을 붙였다').not.toContain('1,200,000,000');
    expect(shown).toContain('USD');
  });

  /**
   * 칸이 **없으면 모르는 것**이다(codex r4 M2 — 앞 판의 주장을 뒤집는다). 「단위를 붙여 읽는」
   * 자리의 원 갈음은 그대로지만, 장부의 금액을 그리는 자리는 재지 않은 단위를 단정하지 않는다.
   */
  it('기초금액의 통화 칸이 없으면 수를 그리지 않고 사유를 낸다', async () => {
    const shown = await openGroundsWith({ ...PRICE, baseAmountCurrency: null });
    expect(shown, '단위를 모르는 수에 「원」을 붙였다').not.toContain('1,200,000,000');
    expect(shown).toContain('통화가 적히지 않아');
  });

  it('펼치면 접혀 있던 값이 그 자리에 있다', async () => {
    renderScreen();
    await askPrice();
    const section = await screen.findByTestId('grounds-section');

    (section as HTMLDetailsElement).open = true;

    expect(within(section).getByTestId('base-amount').textContent).toContain('1,200,000,000');
  });

  /**
   * **요약 줄은 손가락이 누르는 자리다.** 다섯 절이 같은 한 자리에서 최소 높이를 받고, 그 토큰이
   * **공유 컨트롤 표와 같은 것**인지 두 글자를 맞대서 잰다 — 44px 를 두 곳에 적어 두면 한 곳만
   * 바뀐다. 상자로 재는 축은 390px 여정인데 그 fixture 가 이 절을 펼치지 않는다(알려진 제한).
   */
  it('다섯 요약이 한 자리에서 최소 높이를 받고 그 토큰이 공유 컨트롤과 같다', async () => {
    renderScreen();
    await askPrice();

    const minHeightTokenOf = (classes: string): string | undefined =>
      classes.split(/\s+/u).find((one) => one.startsWith('min-h-'));
    expect(minHeightTokenOf(SECTION_SUMMARY_CLASS)).toBe(minHeightTokenOf(controlClass('secondary', 'md')));
    for (const [, testId] of sections) {
      const summary = within(await screen.findByTestId(testId)).getByTestId(`${testId}-summary`);
      expect(summary.className, `${testId} 의 요약이 공용 자리를 지나지 않았다`).toBe(SECTION_SUMMARY_CLASS);
    }
    const grounds = within(await screen.findByTestId('grounds-section')).getByTestId('grounds-section-summary');
    expect(grounds.className).toBe(SECTION_SUMMARY_CLASS);
  });
});

/**
 * **담기와 다음 걸음**(계약 받는 항목 3·7 의 워크시트 자리). 서버는 같은 (공고, 종류)에 건을
 * 하나만 두므로(이미 담긴 건이면 그 건을 돌려준다) 이 길은 중복을 만들지 않는다.
 */
describe('화면 C — 담기와 빈 화면의 다음 걸음', () => {
  it('입찰함에 없는 공고는 그 자리에서 담을 수 있다', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    mocked.addBidCase.mockResolvedValue(CASE);
    renderScreen();

    fireEvent.click(await screen.findByTestId('worksheet-add-case'));

    await waitFor(() =>
      expect(mocked.addBidCase).toHaveBeenCalledWith({
        noticeNumber: NOTICE.noticeNumber,
        noticeRound: NOTICE.noticeRound,
        bidKind: 'REAL',
      }),
    );
  });

  /**
   * **첫 담기의 답도 응답의 상태가 정한다**(M18 후속 묶음 · 계약 D-7′ ⓒ).
   *
   * 앞 판은 다시 담는 가지만 응답을 읽고 **첫 담기 가지는 고정 문장**이었다. 담기의 문이 새로
   * 담은 건도 마감 판정을 지나게 하므로 그 문장은 참이 아닐 수 있다. 글자는 표시층에서 온다.
   */
  it('처음 담은 건이 「관심」이 아니면 그 상태의 이름이 알림에 선다', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    mocked.addBidCase.mockResolvedValue({ ...CASE, state: 'DEADLINE_PASSED_UNRECORDED' });
    renderScreen();

    fireEvent.click(await screen.findByTestId('worksheet-add-case'));

    const toast = await screen.findByTestId('toast');
    expect(
      within(toast).getByText(addedNoticeTextOf('added', 'DEADLINE_PASSED_UNRECORDED')),
    ).toBeTruthy();
  });

  it('처음 담은 건이 「관심」이면 앞 판과 같은 한 줄이다', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    mocked.addBidCase.mockResolvedValue({ ...CASE, state: 'WATCHING' });
    renderScreen();

    fireEvent.click(await screen.findByTestId('worksheet-add-case'));

    const toast = await screen.findByTestId('toast');
    expect(within(toast).getByText(addedNoticeTextOf('added', 'WATCHING'))).toBeTruthy();
  });

  it('담기가 실패하면 그 사실이 뜨고 다시 시도가 있다', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    mocked.addBidCase.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    fireEvent.click(await screen.findByTestId('worksheet-add-case'));

    const failure = await screen.findByTestId('write-failure');
    expect(failure.textContent).toContain('입찰함에 담지');
    fireEvent.click(within(failure).getByRole('button', { name: '다시 시도' }));
    await waitFor(() => expect(mocked.addBidCase).toHaveBeenCalledTimes(2));
  });

  /** 빈 얼굴이 **다음 걸음**을 든다(계약 받는 항목 7 — 오늘 그 자리를 넘기는 호출부가 0 이다). */
  /** 담아 둔 건도 없을 때의 얼굴이다 — 건이 남아 있으면 그 자리는 「공고 정보 없음」이다(H5). */
  it('공고를 찾지 못한 빈 얼굴에 다음 걸음이 있다', async () => {
    mocked.readNotice.mockResolvedValue(null);
    mocked.listBidCases.mockResolvedValue([]);
    renderScreen();

    const face = await screen.findByTestId('worksheet-missing');
    const next = within(face).getByTestId('worksheet-missing-next');
    expect(next.getAttribute('href')).toBe('/');
  });
});

/**
 * M13/13C 수정 라운드 1 — code-review M-3 · M-5 · L-7.
 */
describe('화면 C — 접힌 절의 펼침 표지 (cr M-3)', () => {
  /**
   * **모집단을 수집으로 센다**(cr r2 L-3). 앞 판은 요약 다섯을 **손으로 적은 목록**이었고, 그
   * 뒤에 생긴 요약은 그 집합에 들지 않아 표지 없이 서도 초록이었다(실제로 D-18 이 걷은 사본 둘이
   * 그 꼴이었다). 이제 그린 DOM 에서 요약을 **전부 거둬** 센다 — 새 요약은 자동으로 모집단이다.
   */
  it('요약 전수가 펼침 표지를 든다 — 커서만으로는 손가락에 보이지 않는다', async () => {
    const { container } = renderScreen();
    await askPrice();
    // 기다리는 자리는 **앵커 하나**다(모집단이 아니다) — 절이 서기 전에 거두면 집합이 빈다.
    await screen.findByTestId('verdict-summary');

    const summaries = [...container.querySelectorAll('details > summary')];

    // 모집단이 비면 아래가 공허하다(앞 판의 손 목록이 들던 수가 하한이다).
    expect(summaries.length, '요약을 하나도 거두지 못했다').toBeGreaterThanOrEqual(5);
    expect(
      summaries
        .filter((one) => one.querySelector('[data-testid="disclosure-marker"]') === null)
        .map((one) => one.getAttribute('data-testid') ?? one.textContent),
      '표지 없는 요약이 있다',
    ).toStrictEqual([]);
  });
});

describe('화면 C — 다룰 수 없는 금액 (cr M-5)', () => {
  const UNSAFE = '99999999999999999';

  it('안전 정수 밖 금액은 복사도 병기도 하지 않는다', async () => {
    const writeText = vi.fn<(text: string) => Promise<void>>().mockResolvedValue(undefined);
    stubClipboard(writeText);
    renderScreen();
    await screen.findByTestId('koneps-copy');
    fillAmount(UNSAFE);

    expect((screen.getByTestId('koneps-copy') as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByTestId('koneps-copy'));
    expect(writeText).not.toHaveBeenCalled();
    expect(screen.queryByTestId('handoff-amount-korean')).toBeNull();
    expect((await screen.findByTestId('handoff-amount')).textContent).toContain('다룰 수 없는');
  });
});

/**
 * M13/13C — **자격 판정 규칙 판본 칸**(팀장 판정 2026-11-18). 서버가 주는 출처 문자열은 QUAL-05 의
 * **재현용 값**이지 사용자 문면이 아니다(오늘 그 값에 개발 식별자가 들어 있다). 화면은 그 원문을
 * 그리지 않고 **시행일로 판본**을 보인다 — 원문은 API 와 서버에 그대로 남아 재현성을 잃지 않는다.
 */
describe('화면 C — 규칙 판본은 시행일로 보인다', () => {
  it('투찰가 응답이 있는 상태에서 그 칸이 서고, 원문·개발 식별자를 그리지 않는다', async () => {
    renderScreen();
    await askPrice();

    // 이 단언이 **그 상태**(투찰가 응답이 있는 워크시트)를 실제로 그린다는 것을 먼저 든다.
    expect(await screen.findByTestId('qualification')).not.toBeNull();
    const cell = await screen.findByTestId('license-policy');

    expect(cell.textContent).toContain('2026-09-06');
    expect(cell.textContent, '서버의 재현용 출처 원문이 그대로 그려졌다').not.toContain(PRICE.licensePolicySource);
    expect(cell.textContent, '개발 식별자가 화면에 섰다').not.toMatch(/OPEN-[A-Z0-9-]+/u);
  });

  /**
   * **서버의 실제 꼴은 이쪽이다**(verifier R1-M4) — 오늘 정책 표의 항목이 최초 판 하나뿐이라
   * 시행일이 `null` 로 온다. 그래서 **부재 단언을 이 갈래에도** 건다: 원문과 개발 식별자가 0 인
   * 것을 운영 상태에서 재지 않으면, 「`null` 일 때만 원문을 덧붙이는」 변이가 조용히 초록이다.
   */
  it('시행일이 null 이면 최초 판이라는 사실을 말하고, 그 상태에서도 원문을 그리지 않는다', async () => {
    mocked.requestBidPrice.mockResolvedValue({ ...PRICE, licensePolicyEffectiveFrom: null });
    renderScreen();
    await askPrice();

    const cell = await screen.findByTestId('license-policy');
    expect(cell.textContent).toContain('최초 판');
    expect(cell.textContent, '서버의 재현용 출처 원문이 그대로 그려졌다').not.toContain(PRICE.licensePolicySource);
    expect(cell.textContent, '개발 식별자가 화면에 섰다').not.toMatch(/OPEN-[A-Z0-9-]+/u);
  });

  /**
   * **부재를 사실로 읽지 않는다**(cr N-2). 계약이 그 칸을 optional + nullable 로 두므로 「서버가
   * 보내지 않았다」와 「최초 판이다」는 **다른 사실**이다 — 앞은 판본을 모르는 것이고, 그것을
   * 「최초 판」으로 단정하면 재현 축에서 틀린 판본을 믿게 된다.
   */
  it('서버가 그 칸을 아예 보내지 않으면 최초 판이라고 단정하지 않는다', async () => {
    // 그 칸을 **아예 담지 않은** 응답이다(계약이 optional 로 둔 자리 — 배포 비틀림의 꼴).
    const withoutField: queries.BidPriceRequestResponse = { ...PRICE };
    delete withoutField.licensePolicyEffectiveFrom;
    mocked.requestBidPrice.mockResolvedValue(withoutField);
    renderScreen();
    await askPrice();

    const cell = await screen.findByTestId('license-policy');
    expect(cell.textContent, '부재를 최초 판이라는 사실로 읽었다').not.toContain('최초 판');
    expect(cell.textContent).toContain('받지 못했');
  });
});

/**
 * **내려놓기 둘이 워크시트에 선다**(M13/13C 머지 차례 · 계약 받는 항목 3 의 잔여).
 *
 * 13D 가 화면 D 에 세운 것을 **그 표와 그 쿼리로** 여기 잇는다 — 열린 집합은 `exitsOf` 가 정하고
 * (상태 전수 루프로 잠근다), 폼은 13D 의 `ActionForm` 하나이며, 「나중에」의 역전이는 이 화면이
 * 이미 가진 `resumeCase` 다. 새 사본을 만들지 않는 것이 이 자리의 요점이다.
 */
describe('화면 C — 건을 내려놓는다', () => {
  /**
   * 표지의 **자기 사본** — 화면의 표를 들여오면 그 표가 틀려도 대조가 초록이다(이 레인의 관례).
   *
   * 사본인 만큼 **낡을 수 있다**: 종류가 늘었는데 여기 빠지면 아래 루프의 모집단이 조용히 좁아지고
   * 「그려진 집합이 표와 같다」가 새 종류를 **빼고도** 맞는다. 그래서 바로 아래에서 키 집합을
   * 화면의 표와 맞댄다(M18/18E 화면 걸음).
   */
  const EXIT_TEST_ID = {
    DEFER: 'worksheet-exit-DEFER',
    REMOVE_FROM_BID_BOX: 'worksheet-exit-REMOVE_FROM_BID_BOX',
    SKIP: 'worksheet-exit-SKIP',
  } as const;

  /**
   * **입력이 없는 내려놓기는 폼을 열지 않고 바로 보낸다**(M18/18E 화면 걸음 D-14).
   *
   * 앞 판은 이 줄의 버튼이 **전부** 폼을 열었다(둘 다 입력을 받았으므로 같은 값이었다). 입력 없는
   * 종류가 생기자 **눌러도 아무 일이 없었다** — 여정이 그 자리를 잡았고(요청이 한 번도 나가지
   * 않았다) 그 자리를 단위에서도 잰다.
   */
  it('빼기는 폼을 열지 않고 바로 보낸다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'WATCHING' }]);
    mocked.removeCaseFromBidBox.mockResolvedValue({ ...CASE, state: 'REMOVED_FROM_BID_BOX' });
    renderScreen();

    fireEvent.click(await screen.findByTestId('worksheet-exit-REMOVE_FROM_BID_BOX'));

    await waitFor(() => expect(mocked.removeCaseFromBidBox).toHaveBeenCalledWith(CASE.caseId));
    // 입력을 묻는 폼이 서지 않았다.
    expect(screen.queryByTestId('action-send'), '입력 폼이 열렸다').toBeNull();
  });

  /** 입력을 받는 둘은 **그대로 폼을 연다** — 위 분기가 그 둘을 삼키지 않는다. */
  it('나중에와 건너뜀은 그대로 폼을 연다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'WATCHING' }]);
    renderScreen();

    fireEvent.click(await screen.findByTestId('worksheet-exit-DEFER'));
    expect(screen.queryByTestId('action-send'), '「나중에」가 폼을 열지 않았다').not.toBeNull();
    expect(mocked.deferCase, '폼을 열기 전에 보냈다').not.toHaveBeenCalled();
  });

  it('표지 사본의 키가 화면의 내려놓기 종류와 같다 — 사본이 낡으면 아래가 좁아진다', () => {
    expect([...Object.keys(EXIT_TEST_ID)].sort()).toStrictEqual([...Object.keys(EXIT_FROM_STATES)].sort());
  });

  /** 상태 전수 — 표가 정한 집합과 **화면이 그린 집합**이 같은지 본다(화면이 상태를 보고 고르지 않는다). */
  it.each(Object.keys(BID_CASE_STATE_DISPLAY) as readonly queries.BidCase['state'][])(
    '%s 에서 그려지는 내려놓기가 표와 같다',
    async (state) => {
      mocked.listBidCases.mockResolvedValue([{ ...CASE, state }]);
      renderScreen();
      await screen.findByTestId('worksheet-case-state');

      const expected = exitsOf(state).map((one) => one.kind);
      // **종류를 손으로 적지 않는다**(M18/18E 화면 걸음) — 표지 표의 키에서 돈다.
      const drawn = (Object.keys(EXIT_TEST_ID) as readonly (keyof typeof EXIT_TEST_ID)[]).filter(
        (kind) => screen.queryByTestId(EXIT_TEST_ID[kind]) !== null,
      );

      expect(drawn).toStrictEqual(expected);
    },
  );

  /**
   * **그 읽기가 돌고 있는 동안에는 단정하지 않는다 — 다시 읽을 때도**(계약 D-38 · vr R2-M1 ·
   * cr M-1′). 앞 판의 술어(`isPending && fetchStatus !== 'idle'`)는 사실상 **첫 적재**였다:
   * 캐시에 앞서 받은 빈 결과가 있으면 `status` 가 `'success'` 로 남아 재조회 중에는 거짓이다.
   *
   * 그 갈래가 **한 방문 안에서** 실제로 선다 — 입찰함에 없는 공고를 열고(둘째 읽기가 `[]` 를
   * 남긴다) 담았다가(질의가 꺼진다) 빼면, 질의가 다시 켜지며 **낡은 `[]` 위에서** 재조회가 돈다.
   * 그 창에 「아직 입찰함에 없습니다」와 「입찰함에 담기」가 다시 서고, 그때 누르면 되살림인데
   * 답은 새로 담은 것처럼 말한다.
   */
  it('담았다 뺀 뒤 다시 읽는 동안에도 「아직 없다」고 하지 않는다', async () => {
    mocked.listBidCases.mockResolvedValueOnce([]);
    mocked.listRemovedBidCases.mockResolvedValueOnce([]);
    mocked.addBidCase.mockResolvedValue(CASE);
    mocked.removeCaseFromBidBox.mockResolvedValue({ ...CASE, state: 'REMOVED_FROM_BID_BOX' });
    renderScreen();

    // ⓐ 없는 건의 얼굴 — 여기서 둘째 읽기가 `[]` 를 캐시에 남긴다.
    fireEvent.click(await screen.findByTestId('worksheet-add-case'));

    // ⓑ 담긴 뒤에는 그 질의가 꺼진다(기본 읽기에 건이 있다).
    mocked.listBidCases.mockResolvedValue([CASE]);
    await screen.findByTestId('worksheet-exit-REMOVE_FROM_BID_BOX');

    // ⓒ 빼면 질의가 다시 켜지는데, 이번 읽기는 **끝나지 않는다**.
    mocked.listBidCases.mockResolvedValue([]);
    mocked.listRemovedBidCases.mockReturnValue(new Promise(() => undefined));
    fireEvent.click(screen.getByTestId('worksheet-exit-REMOVE_FROM_BID_BOX'));

    await screen.findByTestId('worksheet-removed-loading');
    expect(document.body.textContent, '다시 읽는 동안 「없다」고 단정했다').not.toContain('아직 입찰함에 없습니다');
    expect(screen.queryByTestId('worksheet-add-case'), '다시 읽는 동안 담기 버튼이 섰다').toBeNull();
  });

  /**
   * **적재 얼굴은 단정할 데이터가 없을 때만 선다**(D-38 의 경계). 뺀 건이 **읽혀 있으면** 그
   * 가지가 먼저 받으므로, 배경 재조회가 돌아도 그 얼굴이 적재 얼굴로 덮이지 않는다 — 분기의
   * 차례가 그 성질이다(「뺀 건인가」가 「돌고 있는가」보다 앞이다).
   */
  it('뺀 건이 읽혔으면 적재 얼굴이 서지 않는다 — 재조회가 도는 동안에도', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    const removed = [{ ...CASE, state: 'REMOVED_FROM_BID_BOX' as const }];
    mocked.listRemovedBidCases.mockResolvedValue(removed);
    const { client } = renderScreen();

    await screen.findByTestId('worksheet-removed-note');
    expect(screen.queryByTestId('worksheet-removed-loading'), '뺀 건의 얼굴이 적재 얼굴로 덮였다').toBeNull();
    expect(screen.queryByTestId('worksheet-restore-case')).not.toBeNull();

    /*
      **이름이 말하는 것을 본문이 잰다**(M18 후속 묶음 · 계약 D-8). 앞 판은 「배경 재조회가 돌아도
      덮이지 않는다」를 잠근다고 적었지만 **재조회를 한 번도 일으키지 않았다** — 적재 얼굴을 뺀 건
      가지보다 앞에 두는 바꿔치우기가 그대로 초록이었다.

      여기서 **끝나지 않는 재조회**를 건다. 그 사이 `isFetching` 이 참이고 장은 그대로이므로,
      분기의 차례가 뒤집히면(「돌고 있는가」가 「뺀 건인가」보다 앞) 적재 얼굴이 선다.
    */
    mocked.listRemovedBidCases.mockReturnValue(new Promise(() => undefined));
    await act(async () => {
      void client.invalidateQueries({ queryKey: removedCasesQueryKey('REAL') });
    });

    await waitFor(() => {
      expect(
        client.isFetching({ queryKey: removedCasesQueryKey('REAL') }),
        '재조회가 돌지 않아 이 단언이 공허하다',
      ).toBeGreaterThan(0);
    });
    expect(screen.queryByTestId('worksheet-removed-loading'), '재조회 중에 적재 얼굴이 섰다').toBeNull();
    expect(screen.queryByTestId('worksheet-restore-case'), '재조회 중에 뺀 건의 자리가 사라졌다').not.toBeNull();
  });

  /**
   * **이 화면에서도 그 줄이 그 조작의 설명이다**(계약 D-39 · cr M-3). 여기는 줄이 **종류마다**
   * 서므로 각 버튼이 **제 종류의 줄**을 가리킨다 — 차례로 짝을 맞추지 않는다(표시층이 종류를
   * 함께 낸다).
   */
  it('내려놓기 버튼마다 제 종류의 줄이 설명으로 걸린다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'DEFERRED' }]);
    renderScreen();
    await screen.findByTestId('worksheet-case-state');

    const lines = exitReversibilityOf('DEFERRED');
    expect(lines.length, '모집단이 비었다').toBeGreaterThan(0);

    for (const line of lines) {
      const button = screen.getByTestId(`worksheet-exit-${line.kind}`);
      const described = button.getAttribute('aria-describedby');

      expect(described, `${line.kind}: 설명이 걸리지 않았다`).not.toBeNull();
      expect(document.getElementById(described ?? '')?.textContent, `${line.kind}`).toBe(line.text);
    }
  });

  /**
   * **상태가 잃는 것을 바꾸는 짝은 이 화면에서도 그 문장으로 선다**(계약 D-33 의 짝 축).
   *
   * 위의 전수는 「표시층이 내는 줄 집합과 같다」까지다 — 표의 그 행이 사라지면 **기본 문면으로
   * 조용히 내려앉고** 그 등식은 그대로 참이다(이 slice 가 그 꼴을 카드에서 한 번 겪었다).
   * 그래서 **행이 있는 짝**을 모집단으로 잡고 그 글자가 실제로 섰는지 따로 잰다 — 비공허 축을
   * 같은 test 가 함께 든다(모집단이 비면 붉다).
   */
  it('잃는 것을 바꾸는 짝에서 그 문장이 선다 — 모집단이 비지 않았다', async () => {
    const pairs = EXIT_FROM_STATES.REMOVE_FROM_BID_BOX.map((state) => ({
      state,
      loss: exitStateLossOf('REMOVE_FROM_BID_BOX', state),
    })).filter((one) => one.loss !== null);

    expect(pairs.length, '잃는 것을 바꾸는 짝이 하나도 없다').toBeGreaterThan(0);

    for (const { state, loss } of pairs) {
      cleanup();
      mocked.listBidCases.mockResolvedValue([{ ...CASE, state }]);
      renderScreen();
      await screen.findByTestId('worksheet-case-state');

      const line = await screen.findByTestId('worksheet-exit-reversibility');
      expect([...line.querySelectorAll('p')].map((one) => one.textContent), `${state}`).toContain(loss);
    }
  });

  /**
   * **되돌림이 누르기 전에 보인다**(M18/18B D-3′).
   *
   * 앞 판에서 그 사실이 선 자리는 **보내기 전 확인**뿐이었다 — 폼을 열고 사유를 적고 보내기를
   * 한 번 누른 뒤다. 「되돌릴 수 없는 쪽을 누르기 전에 읽을 수 있는 자리」가 계약의 요구다.
   *
   * 세 축: 상태 전수에서 **문면이 표시층의 것과 같다**(손으로 적지 않는다) · 그 줄이 시각
   * 은폐가 아니다 · **아무것도 누르지 않은 채** 서 있다.
   */
  it.each(Object.keys(BID_CASE_STATE_DISPLAY) as readonly queries.BidCase['state'][])(
    '%s 에서 되돌림 문면이 표시층의 것과 같고 누르기 전에 보인다',
    async (state) => {
      mocked.listBidCases.mockResolvedValue([{ ...CASE, state }]);
      renderScreen();
      await screen.findByTestId('worksheet-case-state');

      const expected = exitReversibilityOf(state);
      const line = screen.queryByTestId('worksheet-exit-reversibility');

      if (expected.length === 0) {
        // 내려놓기가 없으면 **자리도 없다** — 빈 줄은 「할 말이 없다」를 말하지 않는다.
        expect(line, `${state}: 할 말이 없는데 줄이 섰다`).toBeNull();
        return;
      }
      expect(line, `${state}: 되돌림 문면이 없다`).not.toBeNull();
      /*
        **한 문장이 한 줄이다**(M18/18E 화면 걸음 D-13 — 의도한 변화). 앞 판은 토막을 가운뎃점으로
        이은 한 글자였고 이 단언도 그 합을 맞댔다. 종류가 셋이 되면서 좁은 폭에서 세 문장이 한
        덩어리로 읽히므로 줄마다 그린다 — 그래서 **줄 집합**을 맞댄다(합이 아니라).
      */
      expect([...(line?.querySelectorAll('p') ?? [])].map((one) => one.textContent)).toStrictEqual(
        expected.map((one) => one.text),
      );
      expect(line?.className, `${state}: 되돌림 문면을 시각 은폐로 내렸다`).not.toMatch(/\bsr-only\b/u);
    },
  );

  /** 그 줄이 **열린 버튼만** 말한다 — 없는 버튼을 말하면 운영자가 찾을 수 없는 길을 읽는다. */
  it('「건너뜀」만 열린 상태의 줄은 「나중에」를 말하지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    renderScreen();
    await screen.findByTestId('worksheet-case-state');

    expect(screen.queryByTestId(EXIT_TEST_ID.DEFER)).toBeNull();
    expect((await screen.findByTestId('worksheet-exit-reversibility')).textContent).not.toContain('나중에');
  });

  it('나중에는 리마인드 시각을 받아 보내고, 되돌릴 길을 함께 낸다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'WATCHING' }]);
    mocked.deferCase.mockResolvedValue({ ...CASE, state: 'DEFERRED', caseVersion: 1 });
    renderScreen();

    fireEvent.click(await screen.findByTestId(EXIT_TEST_ID.DEFER));
    fireEvent.change(await screen.findByLabelText(ACTION_INPUT.DEFER.label ?? ''), {
      target: { value: '2026-12-01T09:00' },
    });
    fireEvent.click(screen.getByTestId('action-send'));

    await waitFor(() => expect(mocked.deferCase).toHaveBeenCalledTimes(1));
    expect(mocked.deferCase.mock.calls[0]?.[0]).toBe(CASE.caseId);
    // 시각은 **wire 의 ISO** 로 간다 — 입력 글자가 그대로 실리지 않는다.
    expect(mocked.deferCase.mock.calls[0]?.[1]?.remindAt).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}/u);
    expect((await screen.findByTestId('toast')).textContent).toContain('실행 취소');
  });

  it('건너뜀은 한 번 더 묻고, 사유를 적힌 그대로 보낸다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    mocked.skipCase.mockResolvedValue({ ...CASE, state: 'SKIPPED', caseVersion: 1 });
    renderScreen();

    fireEvent.click(await screen.findByTestId(EXIT_TEST_ID.SKIP));
    fireEvent.change(await screen.findByLabelText(ACTION_INPUT.SKIP.label ?? ''), {
      target: { value: '  예산 초과  ' },
    });
    fireEvent.click(screen.getByTestId('action-send'));

    // 되돌릴 수 없는 전이는 **확인 한 단**을 지난다 — 첫 누름은 요청을 보내지 않는다.
    expect(mocked.skipCase).not.toHaveBeenCalled();
    fireEvent.click(screen.getByTestId('action-send'));

    await waitFor(() => expect(mocked.skipCase).toHaveBeenCalledTimes(1));
    expect(mocked.skipCase.mock.calls[0]?.[1]?.reason).toBe('  예산 초과  ');
  });

  it('연타는 요청을 하나만 낸다 — 동기 가드가 막는다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'WATCHING' }]);
    mocked.deferCase.mockResolvedValue({ ...CASE, state: 'DEFERRED', caseVersion: 1 });
    renderScreen();

    fireEvent.click(await screen.findByTestId(EXIT_TEST_ID.DEFER));
    fireEvent.change(await screen.findByLabelText(ACTION_INPUT.DEFER.label ?? ''), {
      target: { value: '2026-12-01T09:00' },
    });
    const send = screen.getByTestId('action-send');
    // 같은 틱의 두 누름 — `disabled` 가 올라오는 재렌더보다 빠르다(13D 실측).
    send.click();
    send.click();

    await waitFor(() => expect(mocked.deferCase).toHaveBeenCalledTimes(1));
  });

  it('쓰기가 실패하면 그 얼굴을 내고 건을 다시 읽는다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'WATCHING' }]);
    mocked.deferCase.mockRejectedValue(new Error('409'));
    renderScreen();

    fireEvent.click(await screen.findByTestId(EXIT_TEST_ID.DEFER));
    fireEvent.change(await screen.findByLabelText(ACTION_INPUT.DEFER.label ?? ''), {
      target: { value: '2026-12-01T09:00' },
    });
    fireEvent.click(screen.getByTestId('action-send'));

    expect(await screen.findByTestId('write-failure')).toBeTruthy();
  });
});

/**
 * **머지 차례 수정 라운드 — 13D 의 defect ④ 가 반복된 자리**(cr M-1 · L-1).
 *
 * 가드는 「한 입구」일 때만 가드다. 다시 시도가 가드 밖에 있으면 같은 틱의 두 누름이 요청 둘을
 * 내고, 둘째의 409 가 **첫째의 성공 위에 실패 얼굴**을 세운다 — 이 저장소가 이미 두 번 고친 꼴이다.
 */
describe('화면 C — 내려놓기의 입구는 하나다', () => {
  async function failedDefer(): Promise<void> {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'WATCHING' }]);
    mocked.deferCase.mockRejectedValue(new Error('409'));
    renderScreen();

    fireEvent.click(await screen.findByTestId('worksheet-exit-DEFER'));
    fireEvent.change(await screen.findByLabelText(ACTION_INPUT.DEFER.label ?? ''), {
      target: { value: '2026-12-01T09:00' },
    });
    fireEvent.click(screen.getByTestId('action-send'));
    await screen.findByTestId('write-failure');
  }

  it('다시 시도 연타는 요청을 하나만 더 낸다', async () => {
    await failedDefer();
    expect(mocked.deferCase).toHaveBeenCalledTimes(1);

    const retry = within(screen.getByTestId('write-failure')).getByRole('button', { name: '다시 시도' });
    // 같은 틱의 두 누름 — `disabled` 가 올라오는 재렌더보다 손가락이 빠르다(13D 실측).
    retry.click();
    retry.click();

    await waitFor(() => expect(mocked.deferCase.mock.calls.length).toBeGreaterThan(1));
    expect(mocked.deferCase).toHaveBeenCalledTimes(2);
  });

  /**
   * **실패가 성공한 내려놓기의 되돌릴 길을 걷지 않는다**(cr L-1 · 13D 가 같은 자리에 둔 예외).
   * 되돌릴 수 있는데 되돌릴 길이 화면에서 사라지는 것이 가장 비싼 손해다.
   */
  it('뒤이은 내려놓기가 실패해도 실행 취소 토스트는 남는다', async () => {
    mocked.listBidCases.mockResolvedValueOnce([{ ...CASE, state: 'WATCHING' }]);
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'DEFERRED', caseVersion: 1 }]);
    mocked.deferCase.mockResolvedValue({ ...CASE, state: 'DEFERRED', caseVersion: 1 });
    mocked.skipCase.mockRejectedValue(new Error('409'));
    renderScreen();

    fireEvent.click(await screen.findByTestId('worksheet-exit-DEFER'));
    fireEvent.change(await screen.findByLabelText(ACTION_INPUT.DEFER.label ?? ''), {
      target: { value: '2026-12-01T09:00' },
    });
    fireEvent.click(screen.getByTestId('action-send'));
    expect((await screen.findByTestId('toast')).textContent).toContain('실행 취소');

    // 같은 건에서 건너뜀을 시도해 실패시킨다 — 그 실패가 위 토스트를 걷으면 안 된다.
    fireEvent.click(await screen.findByTestId('worksheet-exit-SKIP'));
    fireEvent.change(await screen.findByLabelText(ACTION_INPUT.SKIP.label ?? ''), {
      target: { value: '예산 초과' },
    });
    fireEvent.click(screen.getByTestId('action-send'));
    fireEvent.click(screen.getByTestId('action-send'));
    await screen.findByTestId('write-failure');

    expect(screen.queryByTestId('toast')?.textContent, '실패가 되돌릴 길을 걷었다').toContain('실행 취소');
  });
});

/**
 * **와이어프레임 배치**(M14/14C · 팀장 판정 ①). 계약 문장은 레일에 넷을 넣으라고 적었지만
 * 원천(`design/Main.raw.html`)은 카운트다운을 **머리 행 오른쪽**에, 참가 자격을 **본문 첫
 * 카드**에 둔다. 판정은 원천을 따른다.
 *
 * **자리를 표지로 재지 않고 두 단의 칸으로 잰다** — 칸 표지는 출하 모듈(`twoColumnShape`)의
 * 것이고 배치 게이트가 읽는 바로 그 글자다(사본이 생기지 않는다). 상자 좌표 축은 14B 가
 * 레일 모집단을 넓힐 때 서고, 그때까지는 **문서 순서**가 이 화면의 잠금이다.
 */
describe('화면 C — 와이어프레임 배치(M14/14C)', () => {
  const slotOf = (slot: string): HTMLElement | null =>
    document.querySelector(`[${LAYOUT_SLOT_ATTRIBUTE}="${slot}"]`);

  const body = (): HTMLElement => {
    const found = slotOf(TWO_COLUMN_BODY_SLOT);
    if (found === null) {
      throw new Error('본문 칸을 찾지 못했다 — 두 단 배치가 서지 않았다');
    }
    return found;
  };

  const rail = (): HTMLElement => {
    const found = slotOf(TWO_COLUMN_RAIL_SLOT);
    if (found === null) {
      throw new Error('레일 칸을 찾지 못했다 — 두 단 배치가 서지 않았다');
    }
    return found;
  };

  /** 문서 순서 — `second` 가 `first` 뒤에 오는가. */
  const precedes = (first: Element, second: Element): boolean =>
    (first.compareDocumentPosition(second) & Node.DOCUMENT_POSITION_FOLLOWING) !== 0;

  it('마감 카운트다운은 두 단 밖 — 머리 행에 선다', async () => {
    renderScreen();

    const deadline = await screen.findByTestId('worksheet-deadline');
    // 비공허: 두 단이 실제로 서 있다(안 서 있으면 「밖이다」가 늘 참이다).
    expect(rail()).not.toBeNull();
    expect(deadline.closest(`[${LAYOUT_SLOT_ATTRIBUTE}]`), '카운트다운이 두 단 안으로 들어갔다').toBeNull();
  });

  it('본문의 첫 카드가 참가 자격이다', async () => {
    renderScreen();
    await askPrice();

    const qualification = await screen.findByTestId('qualification');
    expect(body().contains(qualification), '자격 카드가 본문에 없다').toBe(true);
    // 자격이 **근거 묶음의 앞**이다 — 와이어프레임의 첫 카드가 그것이다.
    expect(precedes(qualification, screen.getByTestId('verdict')), '자격이 판정 뒤로 밀렸다').toBe(true);
  });

  it('본문 차례가 여정 차례다 — 자격 → 투찰가 → 나라장터 넘김 → 기록', async () => {
    renderScreen();
    await askPrice();

    const order = [
      await screen.findByTestId('qualification'),
      screen.getByTestId('record-amount'),
      screen.getByTestId('koneps-deeplink'),
      screen.getByTestId('worksheet-record-card'),
    ];
    for (const one of order) {
      expect(body().contains(one), '본문 밖으로 나간 자리가 있다').toBe(true);
    }
    for (let at = 0; at + 1 < order.length; at += 1) {
      expect(precedes(order[at]!, order[at + 1]!), `${at} 번째와 그다음의 차례가 뒤집혔다`).toBe(true);
    }
  });

  it('레일이 다음 확인 시점 · 타임라인 · 내려놓기를 이 차례로 든다', async () => {
    renderScreen();

    const checkpoint = await screen.findByTestId('worksheet-checkpoint');
    const timeline = await screen.findByTestId('timeline');
    const exit = await screen.findByTestId('worksheet-exit-DEFER');
    for (const one of [checkpoint, timeline, exit]) {
      expect(rail().contains(one), '레일 밖에 선 자리가 있다').toBe(true);
    }
    expect(precedes(checkpoint, timeline)).toBe(true);
    expect(precedes(timeline, exit)).toBe(true);
  });

  it('레일은 문서 순서에서 본문 뒤다 — 좁은 화면에서 읽는 차례가 그것이다', async () => {
    renderScreen();
    await screen.findByTestId('worksheet-checkpoint');

    expect(precedes(body(), rail())).toBe(true);
  });

  /**
   * **옛 「필드명 / 빈 칸」 격자를 걷는다**(계약 C 행). 남는 용어 줄은 **기초금액 하나**다 —
   * 그 줄의 아래층 문면이 보조기기와 손가락에 닿는 경로(13C r4 L-1 · 14A M13 잔여 ⓖ)가
   * 거기 걸려 있다.
   */
  it('머리의 용어 줄은 기초금액 하나다 — 격자가 걷혔다', async () => {
    renderScreen();
    const amount = await screen.findByTestId('worksheet-amount');

    const head = amount.closest('header');
    expect(head, '기초금액이 머리 블록 밖으로 나갔다').not.toBeNull();
    expect(head!.querySelectorAll('dt')).toHaveLength(1);
  });

  it('건이 입찰함에 없으면 두 단을 쓰지 않는다 — 빈 레일을 만들지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    renderScreen();

    await screen.findByTestId('worksheet-add-case');
    expect(slotOf(TWO_COLUMN_RAIL_SLOT), '레일에 담을 것이 없는데 두 단이 섰다').toBeNull();
  });
});

/** 14A cr L-5 — 출처가 없는 기초금액이 `1,234,000 ()` 로 섰다. */
describe('화면 C — 출처 없는 기초금액 (14A cr L-5)', () => {
  it('출처가 없으면 빈 괄호를 그리지 않는다', async () => {
    mocked.readNotice.mockResolvedValue({ ...NOTICE, baseAmountBasis: null, baseAmountVatTreatment: null, baseAmountProvenance: null });
    renderScreen();

    const amount = await screen.findByTestId('worksheet-amount');
    expect(amount.textContent, '빈 괄호가 남았다').not.toContain('(');
    expect(amount.textContent).toContain('1,200,000,000');
  });
});

/**
 * **§12.3 (x) ⓒ — 「되돌릴 길 기억」이 다른 토스트 자리에서 지워지지 않는다**(v N-1).
 *
 * 그 기억은 「지금 떠 있는 토스트가 실행 취소를 들었는가」를 뜻한다. 실행 취소가 **없는**
 * 토스트로 바뀌었는데 기억이 참으로 남으면, 뒤이은 실패가 그 토스트를 걷지 않고 실패 얼굴
 * 옆에 **무엇이 성공인지 흐리는 성공 문면**을 남긴다.
 */
describe('화면 C — 되돌릴 길 기억은 지금 토스트의 함수다 (§12.3 (x) ⓒ)', () => {
  it('실행 취소 없는 토스트로 바뀌면 그 기억이 비워진다', async () => {
    mocked.listBidCases.mockResolvedValueOnce([{ ...CASE, state: 'WATCHING' }]);
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'DEFERRED', caseVersion: 1 }]);
    mocked.deferCase.mockResolvedValue({ ...CASE, state: 'DEFERRED', caseVersion: 1 });
    mocked.resumeCase.mockResolvedValue({ ...CASE, state: 'WATCHING', caseVersion: 2 });
    mocked.skipCase.mockRejectedValue(new Error('409'));
    renderScreen();

    // ① 나중에 — 실행 취소가 붙은 토스트(기억이 참이 된다).
    fireEvent.click(await screen.findByTestId('worksheet-exit-DEFER'));
    fireEvent.change(await screen.findByLabelText(ACTION_INPUT.DEFER.label ?? ''), {
      target: { value: '2026-12-01T09:00' },
    });
    fireEvent.click(screen.getByTestId('action-send'));
    expect((await screen.findByTestId('toast')).textContent).toContain('실행 취소');

    // ② 다시 보기로 되돌림 — **실행 취소가 없는** 토스트가 그 자리를 덮는다.
    fireEvent.click(await screen.findByTestId('worksheet-primary'));
    await waitFor(() => expect(mocked.resumeCase).toHaveBeenCalledTimes(1));
    await waitFor(() =>
      expect(screen.getByTestId('toast').textContent).toContain('다시 보기로 돌렸습니다'),
    );
    expect(screen.getByTestId('toast').textContent, '덮은 토스트에 실행 취소가 있다').not.toContain('실행 취소');

    // ③ 뒤이은 내려놓기 실패 — 걷을 토스트이므로 걷혀야 한다.
    fireEvent.click(await screen.findByTestId('worksheet-exit-SKIP'));
    fireEvent.change(await screen.findByLabelText(ACTION_INPUT.SKIP.label ?? ''), {
      target: { value: '예산 초과' },
    });
    fireEvent.click(screen.getByTestId('action-send'));
    fireEvent.click(screen.getByTestId('action-send'));
    await screen.findByTestId('write-failure');

    expect(screen.queryByTestId('toast'), '묵은 기억이 성공 문면을 실패 얼굴 옆에 남겼다').toBeNull();
  });
});

/**
 * **빈 글자 기관명은 부재다**(cr M-1). 계약 타입이 `string | null` 이라 wire 는 `''` 를 막지
 * 않는다. 앞 판에서 이 값을 받던 `KeyValueRow` 는 그 꼴을 부재로 접었고, 머리를 직접 그리면서
 * 그 가드가 사라졌다 — 여정의 머리 단언도 `?? ABSENT` 꼴이라 `''` 를 그대로 기대해 통과한다.
 */
describe('화면 C — 빈 글자 기관명 (cr M-1)', () => {
  it.each([
    ['빈 글자', ''],
    ['공백뿐', '   '],
  ])('%s 이면 부재 문면이 선다 — 조용한 빈칸이 아니다', async (_label, blank) => {
    mocked.readNotice.mockResolvedValue({ ...NOTICE, demandAgencyName: blank, noticeAgencyName: blank });
    renderScreen();

    const agency = await screen.findByTestId('worksheet-agency');
    expect(agency.textContent?.trim(), '빈칸이 그대로 섰다').not.toBe('');
    expect(agency.textContent).toContain(absenceTextOf('notSent'));
    // 요약 자리도 빈 문단이 아니다 — `PageHeader` 의 빈 자리 술어는 요소를 가리지 못한다.
    expect(screen.getByTestId('worksheet-summary').textContent?.trim()).not.toBe('');
  });

  it('둘째 기관명이 성하면 그것이 선다 — 첫 칸이 비었다고 부재로 접지 않는다', async () => {
    mocked.readNotice.mockResolvedValue({ ...NOTICE, demandAgencyName: '  ', noticeAgencyName: '합성 공고기관' });
    renderScreen();

    expect((await screen.findByTestId('worksheet-agency')).textContent).toBe('합성 공고기관');
  });
});

/**
 * **얼굴은 그 행동이 사는 칸에 선다**(cr M-2). 내려놓기는 레일에서 보내므로 그 실패와
 * 「다시 시도」도 레일에 서야 한다 — 본문에 두면 1280px 에서 반대쪽 칸, 390px 에서는 몇 화면
 * 위다. 그 버튼이 내려놓기 가드를 지나는 **유일한 입구**라 거리가 값을 낳는다.
 */
describe('화면 C — 실패 얼굴은 보낸 칸에서 말한다 (cr M-2)', () => {
  const slotOf = (slot: string): HTMLElement | null =>
    document.querySelector(`[${LAYOUT_SLOT_ATTRIBUTE}="${slot}"]`);

  it('레일에서 보낸 내려놓기의 실패는 레일에 선다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'WATCHING' }]);
    mocked.deferCase.mockRejectedValue(new Error('409'));
    renderScreen();

    fireEvent.click(await screen.findByTestId('worksheet-exit-DEFER'));
    fireEvent.change(await screen.findByLabelText(ACTION_INPUT.DEFER.label ?? ''), {
      target: { value: '2026-12-01T09:00' },
    });
    fireEvent.click(screen.getByTestId('action-send'));

    const face = await screen.findByTestId('write-failure');
    expect(slotOf(TWO_COLUMN_RAIL_SLOT)?.contains(face), '내려놓기 실패가 레일 밖에 섰다').toBe(true);
    expect(slotOf(TWO_COLUMN_BODY_SLOT)?.contains(face)).toBe(false);
    // 다시 시도도 같은 칸이다 — 그 버튼이 가드를 지나는 유일한 입구다.
    expect(face.contains(within(face).getByRole('button', { name: '다시 시도' }))).toBe(true);
  });

  it('본문에서 보낸 쓰기의 실패는 본문에 선다 — 음성 대조', async () => {
    mocked.draftBid.mockRejectedValue(new Error('500'));
    renderScreen();
    await askPrice();
    fillAmount('1050000000');
    fireEvent.click(await screen.findByTestId('worksheet-primary'));
    fireEvent.click(await screen.findByTestId('bid-confirm-accept'));

    const face = await screen.findByTestId('write-failure');
    expect(slotOf(TWO_COLUMN_BODY_SLOT)?.contains(face), '본문 쓰기의 실패가 본문 밖에 섰다').toBe(true);
    expect(slotOf(TWO_COLUMN_RAIL_SLOT)?.contains(face)).toBe(false);
  });
});

/**
 * **다음 행동 하나의 자리 표를 행마다 잰다**(cr M-3 · v M-1).
 *
 * `satisfies` 는 **키 전수**만 닫는다 — 행의 **값**을 바꾸는 변이는 그 자리에서 조용하다.
 * 앞 판에서 `RECORD_BID` 를 머리로 옮긴 변이가 vitest 전건 · tsc · 여정 e2e 를 모두 지나갔고,
 * 그 변이는 기록 카드를 **행동 없는 빈 카드**로 남긴다(측정). 그래서 네 행을 각각 잠근다.
 *
 * 「어느 카드 안인가」와 「다른 카드 안이 아닌가」를 함께 센다 — 소속만 재면 자리 표가 아니라
 * 「어딘가에 있다」를 재게 된다.
 */
describe('화면 C — 다음 행동의 자리 표 (cr M-3 · v M-1)', () => {
  const inHead = (node: HTMLElement): boolean =>
    node.closest('header') !== null && node.closest(`[${LAYOUT_SLOT_ATTRIBUTE}]`) === null;

  async function primaryIn(where: 'head' | 'price' | 'record'): Promise<void> {
    const primary = await screen.findByTestId('worksheet-primary');
    const price = screen.queryByTestId('worksheet-price-card');
    const record = screen.queryByTestId('worksheet-record-card');
    expect(inHead(primary), '머리에 섰는가').toBe(where === 'head');
    expect(price !== null && price.contains(primary), '투찰가 카드에 섰는가').toBe(where === 'price');
    expect(record !== null && record.contains(primary), '기록 카드에 섰는가').toBe(where === 'record');
  }

  it('REQUEST_PRICE 는 투찰가 카드에 선다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'WATCHING' }]);
    renderScreen();

    expect((await screen.findByTestId('worksheet-primary')).textContent).toBe(GROUNDS_CHECK_NAME);
    await primaryIn('price');
  });

  it('DRAFT_BID 는 투찰가 카드에 선다 — 「이 금액으로 진행」의 자리다', async () => {
    renderScreen();
    await askPrice();

    await waitFor(() => expect(screen.getByTestId('worksheet-primary').textContent).toBe('투찰 예정 초안'));
    await primaryIn('price');
  });

  it('RECORD_BID 는 기록 카드에 선다 — 그 카드를 빈 카드로 두지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    renderScreen();

    expect((await screen.findByTestId('worksheet-primary')).textContent).toBe('제출함');
    await primaryIn('record');
  });

  it('RESUME 은 머리에 선다 — 본문·레일 어느 칸에도 들지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'DEFERRED' }]);
    renderScreen();

    await screen.findByTestId('worksheet-primary');
    await primaryIn('head');
  });
});

/** cr LOW 셋 — 종단의 질문 문면 · 카운트다운 라벨의 묶임 · 레일이 서는 전제. */
describe('화면 C — 수정 라운드의 LOW 셋', () => {
  /**
   * **종단 상태에 「투찰했습니까?」는 거짓 질문이다**(cr L-1). 뒤 캡처의 낙찰 건에 그 카드가
   * 행동 없이 서 있었다. 조건은 다음 전이의 표에서 유도하므로 종단 집합을 화면이 한 벌 더
   * 적지 않는다 — 상태 전수로 그 등식을 센다.
   */
  it.each(Object.keys(BID_CASE_STATE_DISPLAY) as readonly queries.BidCase['state'][])(
    '%s 에서 앞으로 갈 걸음 둘이 서는지는 다음 전이가 있는지와 같다',
    async (state) => {
      mocked.listBidCases.mockResolvedValue([{ ...CASE, state }]);
      renderScreen();
      await screen.findByTestId('worksheet-case-state');

      const hasNext = nextActionOf(state) !== null;
      expect(screen.queryByTestId('worksheet-record-card') !== null, '기록 카드').toBe(hasNext);
      // cr N-2 — 넘김 카드도 같은 표를 따른다. 하나만 걷으면 남은 하나가 같은 거짓말을 한다.
      expect(screen.queryByTestId('koneps-deeplink') !== null, '나라장터 넘김 카드').toBe(hasNext);
    },
  );

  it('종단 상태에서는 그 질문 문면이 화면에 없다 — 비공허 대조', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'WON' }]);
    renderScreen();
    await screen.findByTestId('worksheet-case-state');

    expect(screen.queryByText(/투찰했습니까/u)).toBeNull();
    expect(screen.queryByText(/나라장터에서 투찰하기/u), '종단에 넘김 카드가 섰다').toBeNull();
    // 같은 fixture 의 다른 상태에서는 선다(이 단언이 늘 참이 아니다).
    cleanup();
    mocked.listBidCases.mockResolvedValue([{ ...CASE, state: 'BID_PLANNED' }]);
    renderScreen();
    expect(await screen.findByText(/투찰했습니까/u)).not.toBeNull();
    expect(screen.getByText(/나라장터에서 투찰하기/u)).not.toBeNull();
  });

  /**
   * cr L-2 · N-1 — 라벨과 값이 **프로그램적으로** 묶인다. 속성이 **있는지**가 아니라 계산된
   * **접근 가능한 이름**을 잰다: 역할 없는 일반 요소에 `aria-labelledby` 를 걸면 속성은 있어도
   * 이름이 서지 않는다(앞 판의 단언이 그 꼴을 통과시켰다).
   */
  it('카운트다운 묶음이 자기 이름으로 선다', async () => {
    renderScreen();

    const group = await screen.findByRole('group', { name: '투찰 마감까지' });
    expect(group.contains(await screen.findByTestId('worksheet-deadline')), '값이 그 묶음 밖이다').toBe(true);
    // 머리의 용어 줄은 여전히 하나다 — 격자 하나 규율을 지킨 채 묶었다.
    expect(group.closest('header')!.querySelectorAll('dt')).toHaveLength(1);
  });

  /**
   * cr L-3 — 레일이 서는 전제는 **건이 있는가**다. 다음 확인 시점의 표기가 「없음」이어도
   * 레일은 선다(그 값으로 레일 전체를 가리면 뒤 라운드가 조용히 레일을 지운다).
   */
  it('다음 확인 시점이 없는 건에서도 레일이 선다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, nextCheckpointKind: 'NONE', nextCheckpointAt: null }]);
    renderScreen();

    await screen.findByTestId('worksheet-checkpoint');
    expect(document.querySelector(`[${LAYOUT_SLOT_ATTRIBUTE}="${TWO_COLUMN_RAIL_SLOT}"]`)).not.toBeNull();
    expect(await screen.findByTestId('timeline')).not.toBeNull();
  });
});

/**
 * **「첫 카드」는 「본문 안 어딘가」가 아니다**(v L-2). 앞 판의 단언은 「본문 안 + 판정 절
 * 앞」까지였고, 자격을 **투찰가 카드 안** 맨 위로 넣은 변이가 초록이었다 — 이름의 주장보다
 * 단언이 좁았다. 본문 칸의 **첫 요소 자식**인지로 좁힌다.
 */
describe('화면 C — 참가 자격은 본문의 첫 카드다 (v L-2)', () => {
  it('본문 칸의 첫 요소 자식이 자격 카드다', async () => {
    renderScreen();
    await askPrice();

    // 응답이 닿아 카드가 선 **뒤에** 자리를 읽는다(요청 직후에는 투찰가 카드뿐이다).
    const qualification = await screen.findByTestId('qualification');
    const body = document.querySelector(`[${LAYOUT_SLOT_ATTRIBUTE}="${TWO_COLUMN_BODY_SLOT}"]`);
    expect(body, '본문 칸을 찾지 못했다').not.toBeNull();
    const first = body!.firstElementChild;
    expect(first, '본문이 비었다').not.toBeNull();
    expect(first, '첫 자식이 자격 카드가 아니다').toBe(qualification);
    // 비공허: 투찰가 카드는 그 **뒤**에 있고, 자격을 품고 있지 않다.
    const price = screen.getByTestId('worksheet-price-card');
    expect(price.contains(first), '자격이 투찰가 카드 안으로 들어갔다').toBe(false);
  });

  /** 쓰기 실패 얼굴이 본문 맨 위에 설 때도 자격은 **그다음 카드**다(얼굴은 카드가 아니다). */
  it('본문에 실패 얼굴이 서면 자격은 그 바로 다음이다', async () => {
    mocked.draftBid.mockRejectedValue(new Error('500'));
    renderScreen();
    await askPrice();
    fillAmount('1050000000');
    fireEvent.click(await screen.findByTestId('worksheet-primary'));
    fireEvent.click(await screen.findByTestId('bid-confirm-accept'));
    await screen.findByTestId('write-failure');

    const body = document.querySelector(`[${LAYOUT_SLOT_ATTRIBUTE}="${TWO_COLUMN_BODY_SLOT}"]`);
    const cards = [...body!.children].filter((one) => one.getAttribute('data-testid') !== 'write-failure');
    expect(cards[0]).toBe(screen.getByTestId('qualification'));
  });

  /**
   * **「면허 입력하기」가 그 항목으로 간다**(M18/18B D-8′ⓐ).
   *
   * 앞 판은 `/start` 로 보내 **화면 전체**를 열었고, 미완이 여럿이면 마법사가 단계 차례에서
   * 앞선 것을 골라 면허 절이 닫힌 채 섰다. 주소를 **표시층에서 뽑아** 맞댄다 — 손으로 적으면
   * 두 자리가 갈린다. 그 주소가 실제로 그 단계를 연다는 사실은 시작하기 화면의 test 가 든다.
   *
   * 그 링크는 **입력으로 풀리는 사유 하나**에만 선다(18A D-2) — 음성 대조를 함께 둔다.
   */
  it('입력으로 풀리는 사유에서 「면허 입력하기」가 그 항목을 가리킨다', async () => {
    mocked.requestBidPrice.mockResolvedValue({ ...PRICE, licenseUncertainReason: LICENSE_REASON_SOLVED_BY_INPUT });
    renderScreen();
    await askPrice();

    const link = await screen.findByTestId('license-input-link');
    expect(link.getAttribute('href')).toBe(onboardingItemPath('LICENSES'));
  });

  /**
   * **사유 전수로 가른다**(M18 후속 묶음 · 계약 D-14).
   *
   * 앞 판은 **그 값 하나 + 아닌 값 하나**만 쟀다 — 입력으로 풀리는 사유가 **둘이 되는 날** 그
   * 링크가 서지 않아도 전건이 초록이다. 사유의 목록을 손으로 적지 않고 **표의 키**에서 뽑아,
   * 풀리는 사유가 늘면 이 단언이 먼저 붉게 한다.
   */
  it.each(
    (Object.keys(LICENSE_UNCERTAIN_REASON_DISPLAY) as readonly (keyof typeof LICENSE_UNCERTAIN_REASON_DISPLAY)[]).map(
      (reason) => ({ reason }),
    ),
  )('$reason — 링크는 입력으로 풀리는 사유에만 선다', async ({ reason }) => {
    mocked.requestBidPrice.mockResolvedValue({ ...PRICE, licenseUncertainReason: reason });
    renderScreen();
    await askPrice();
    await screen.findByTestId('qualification');

    const link = screen.queryByTestId('license-input-link');
    if (reason === LICENSE_REASON_SOLVED_BY_INPUT) {
      expect(link, `${reason}: 입력으로 풀리는데 링크가 없다`).not.toBeNull();
      expect(link?.getAttribute('href')).toBe(onboardingItemPath('LICENSES'));
    } else {
      expect(link, `${reason}: 입력으로 풀리지 않는데 링크가 섰다`).toBeNull();
    }
  });

  /**
   * **사유 다섯의 문면이 서로 다르다**(계약 D-14) — 같은 글자가 둘이면 운영자는 **무엇이
   * 막혔는지** 가릴 수 없고, 한 사유의 문면을 고치다 다른 사유의 뜻을 바꿔도 조용하다.
   */
  it('사유마다 문면이 서로 다르다', () => {
    const reasons = Object.values(LICENSE_UNCERTAIN_REASON_DISPLAY);
    const whys = reasons.map((one) => one.why);

    expect(reasons.length, '사유가 비면 아래 등식이 공허하다').toBeGreaterThan(1);
    expect(new Set(whys).size, '같은 문면을 쓰는 사유가 있다').toBe(whys.length);
  });
});

/**
 * **옛 기능 이름이 그려진 화면에 없다**(M17/17A D-1 · D-3).
 *
 * 표 쪽 등식은 `screenCopy.test.tsx` 가 들고, 여기서는 **이 화면이 실제로 그린 글자**를 본다 —
 * 상태마다 다른 문장 묶음이 서므로(요청 전 · 다시 못 물음 · 다음 걸음 없음) 한 상태만 재면
 * 나머지 묶음에 옛 이름이 남은 채로 초록이다.
 *
 * 부재만 재면 **아무것도 안 그린 화면**에서도 참이므로, 같은 렌더에서 새 이름이나 그 움직씨
 * 줄기가 실제로 그려졌음을 **비공허 조건**으로 함께 든다.
 */
/**
 * **걷어 낸 문구가 이 화면 어디에도 없다**(17A D-1 · r1 vr M-1 · cr ③).
 *
 * 목록은 **사전에서 읽는다** — 앞 판은 같은 글자를 여기 다시 적었고, 그것이 사전을 만든 바로
 * 그 이유(「글자를 각자 적으면 한두 자리가 뒤에 남는다」)의 재현이었다.
 *
 * **상태 전수가 아니라 화면 상태 전수다**: 사전을 읽는 자리 가운데 둘은 어느 상태 목록에도
 * 없었다 — 건이 **입찰함 밖**일 때의 안내와 **근거 확인이 실패**했을 때의 얼굴이다. 그 둘은
 * 상태가 아니라 화면의 다른 갈래라, 변이가 그 문장을 옛 이름으로 바꿔치워도 전건이 초록이었다
 * (r1 변이 ⓑ-1·ⓑ-2 실측). 아래 두 `it` 이 그 갈래를 세운다.
 */
describe('화면 C — 걷어 낸 문구가 화면에 없다 (17A D-1 · r1 M-1)', () => {
  /**
   * 이 화면의 글자에 걷어 낸 문구가 없는가. **비공허 짝을 인자로 받는다** — 갈래마다 「무엇이
   * 그려졌으면 이 렌더가 빈 것이 아닌가」가 다르다(근거를 받은 뒤의 화면에는 기능 이름이 서지
   * 않는다 — 그때는 버튼이 초안 쪽으로 넘어간다). 공통 글자 하나로 접으면 그 갈래에서 단언이
   * 거짓이 되거나, 더 나쁘게는 **아무것도 안 그린 화면**을 초록으로 통과시킨다.
   */
  async function assertRetiredAbsent(anchors: readonly string[]): Promise<string> {
    const drawn = (await screen.findByTestId('screen-worksheet')).textContent ?? '';
    expect(
      anchors.some((one) => drawn.includes(one)),
      `이 갈래의 표지(${anchors.join(' · ')})가 한 자리도 그려지지 않았다 — 부재 단언이 공허하다`,
    ).toBe(true);
    expect(RETIRED_COPY.filter((one) => drawn.includes(one))).toEqual([]);
    return drawn;
  }

  const NEW_NAMES = [GROUNDS_CHECK_NAME, GROUNDS_CHECK_VERB_STEM];

  it.each(['WATCHING' as const, 'DEFERRED' as const, 'BID_PLANNED' as const, 'WON' as const])(
    '%s 의 화면 전체에 걷어 낸 문구가 없다',
    async (state) => {
      mocked.listBidCases.mockResolvedValue([{ ...CASE, state }]);
      renderScreen();
      await screen.findByTestId('worksheet-case-state');

      await assertRetiredAbsent(NEW_NAMES);
    },
  );

  /**
   * 응답을 **받은 뒤**의 화면도 본다 — 근거 절과 3안 자리가 그때만 선다. 이 갈래에는 기능
   * 이름이 서지 않으므로(버튼이 초안으로 넘어간다) 표지는 **남겨 둔 어휘** 쪽이고, 그것이 곧
   * 음성 대조다(금지 목록이 넓어지면 그 글자가 사라진다).
   */
  it('근거를 확인한 뒤의 화면에도 걷어 낸 문구가 없다', async () => {
    renderScreen();
    await askPrice();
    await screen.findByTestId('grounds-section');

    await assertRetiredAbsent(['투찰가 3안']);
  });

  /**
   * **건이 입찰함 밖일 때의 안내**(r1 변이 ⓑ-1 이 지나간 자리). 어느 상태 목록에도 없는 갈래다 —
   * 건이 **없을 때** 서는 문장이라 상태로는 닿지 못한다.
   */
  it('입찰함 밖 공고의 안내에도 걷어 낸 문구가 없다', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    renderScreen();

    // 비공허: 그 갈래가 실제로 섰다(담기 버튼은 건이 없을 때만 있다).
    expect(await screen.findByTestId('worksheet-add-case')).not.toBeNull();
    await assertRetiredAbsent(NEW_NAMES);
  });

  /**
   * **근거 확인이 실패했을 때의 얼굴**(r1 변이 ⓑ-2 가 지나간 자리). 그 문장은 `what` 으로
   * 조립돼 실패한 뒤에만 그려진다.
   */
  it('근거 확인 실패 얼굴에도 걷어 낸 문구가 없다', async () => {
    mocked.requestBidPrice.mockRejectedValue(new Error('500'));
    renderScreen();
    await askPrice();

    // 비공허: 실패 얼굴이 실제로 섰다.
    const face = await screen.findByTestId('write-failure');
    expect(face.textContent ?? '', '실패 얼굴이 무엇을 못했는지 말하지 않는다').toContain('못했습니다');
    await assertRetiredAbsent(NEW_NAMES);
  });

  /**
   * §7.8 의 라벨(r1 변이 ⓔ 가 지나간 자리). 걷어 낸 것은 **괄호 안의 계약 낱말**이고, 그 부재를
   * 재는 자리가 없어 옛 라벨로 되돌리는 변이가 전건에서 초록이었다.
   */
  it('진행 중 건수 안내에 「(선언)」이 없고 읽기 전용 값이다', async () => {
    renderScreen();

    const output = await screen.findByTestId('active-bids');
    const text = output.parentElement?.parentElement?.textContent ?? '';
    expect(text).toContain('진행 중인 투찰 건수');
    expect(text).toContain(ACTIVE_BIDS_COUNT_NOTE);
    // **주어가 내부의 말이 아니다**(지침 §4) — 세는 것을 그대로 말한다(D-6).
    expect(text).not.toContain('서버가');
    expect(text).not.toContain('(선언)');
    expect(output.tagName).toBe('OUTPUT');
  });
});

/**
 * **뺀 건의 워크시트**(M18/18E 화면 걸음 D-11).
 *
 * 서버의 기본 읽기는 뺀 건을 내지 않는다 — 그래서 앞 판의 이 화면은 그 건에 「이 공고는 **아직**
 * 입찰함에 없습니다」라고 말했다(담은 적이 있으니 거짓이다). 기본 읽기에 그 공고의 건이 **없을
 * 때만** 뺀 상태로 한 번 더 읽는다.
 */
describe('화면 C — 뺀 건의 워크시트 (18E 화면 걸음 D-11)', () => {
  const REMOVED: queries.BidCase = { ...CASE, state: 'REMOVED_FROM_BID_BOX' };

  it('담은 건의 워크시트에서는 그 둘째 읽기가 돌지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([CASE]);
    renderScreen();

    await screen.findByTestId('worksheet-case-state');
    expect(mocked.listRemovedBidCases, '담은 건에서 둘째 읽기가 돌았다 — 비용이 0 이 아니다').not.toHaveBeenCalled();
  });

  it('뺀 건이면 그 상태와 사유를 말하고 「아직 없다」고 하지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    mocked.listRemovedBidCases.mockResolvedValue([REMOVED]);
    renderScreen();

    expect((await screen.findByTestId('worksheet-case-state')).textContent).toContain(
      stateDisplayOf('REMOVED_FROM_BID_BOX').label,
    );
    const note = await screen.findByTestId('worksheet-removed-note');
    expect(note.textContent).toBe(stateDisplayOf('REMOVED_FROM_BID_BOX').why);
    // 앞 판의 거짓말이 돌아오지 않는다.
    expect(screen.queryByTestId('worksheet-add-case'), '뺀 건에 「아직 없다」 자리가 섰다').toBeNull();
    expect(document.body.textContent).not.toContain('아직 입찰함에 없습니다');
  });

  /**
   * **한 사실은 한 번만 말한다**(계약 D-24). 상태 배지는 자기 사유를 **접근성 트리의 설명**으로
   * 늘 나르고(접히면 시각 은폐 · 펼치면 보이는 글자), 이 얼굴은 그 **같은 문장**을 「다시 담기」
   * 곁에 눈으로 보이게 세운다 — 그래서 보조기기는 두 번 듣고 배지를 펼치면 두 번 보인다.
   *
   * 증인은 **그 문장을 가진 노드의 수**다(「배지가 설명을 걷었다」가 아니다 — 계약이 허락한 다른
   * 길, 배지의 설명이 보이는 그 줄을 가리키는 쪽도 같은 수를 낸다). 잎 노드만 센다: 조상은 그
   * 문장을 **품을** 뿐이고, 그 차이를 세면 묶음을 하나 더 감싸는 것만으로 수가 는다.
   *
   * 이 얼굴의 다른 자리는 그 문장을 나르지 않는다 — 타임라인의 배지는 **행위자·명령**의 표를
   * 쓰고(상태 표가 아니다) 요약 카드는 공고의 사실만 든다. 그래서 문서 전체를 세도 된다.
   */
  it('사유를 한 번만 말한다 — 그 문장을 가진 노드가 하나다', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    mocked.listRemovedBidCases.mockResolvedValue([REMOVED]);
    renderScreen();

    const note = await screen.findByTestId('worksheet-removed-note');
    const sentence = stateDisplayOf('REMOVED_FROM_BID_BOX').why;
    const carriers = [...document.querySelectorAll('*')].filter(
      (one) => one.children.length === 0 && one.textContent === sentence,
    );

    // **비공허**: 그 문장이 서 있고(0 이 아니다) 그 자리가 **조작 없이 보이는** 줄이다.
    expect(carriers, '그 문장을 가진 노드가 하나가 아니다').toStrictEqual([note]);
    expect(note.className, '보이는 줄이 시각 은폐로 서 있다').not.toContain('sr-only');
  });

  /**
   * **걷는 것은 이 얼굴뿐이다**(D-24 「다른 화면의 배지는 건드리지 않는다」). 담은 건의 머리에서는
   * 배지가 그대로 2층 라벨이고 — 그 얼굴에는 사유를 보이게 세우는 줄이 없으므로 — 설명을 걷으면
   * 그 사실을 말하는 자리가 **아예 사라진다**.
   */
  it('담은 건의 배지는 자기 설명을 그대로 든다', async () => {
    mocked.listBidCases.mockResolvedValue([CASE]);
    renderScreen();

    const badge = await screen.findByTestId('worksheet-case-state');
    const describedBy = badge.getAttribute('aria-describedby');
    expect(describedBy, '담은 건의 배지에서 설명이 사라졌다').not.toBeNull();
    expect(document.getElementById(describedBy ?? '')?.textContent).toBe(stateDisplayOf(CASE.state).why);
  });

  /**
   * **상태와 그 한 조작이 먼저고 공고의 사실은 그 다음이다**(계약 D-25). 18D 화면 걸음의 계약은
   * 「공고 요약」을 「머리 바로 아래」에 두는데, 이 얼굴과 「아직 입찰함에 없습니다」 얼굴에서는 그
   * 자리가 **머리와 그 상태 얼굴 아래**다(이전부터 그랬다 — 이 걸음이 만든 차례가 아니다).
   *
   * **카드가 선 것을 먼저 단언한다**: 서지 않으면 「그보다 앞이다」가 공허해진다(카드를 아예 걷는
   * 바꿔치우기가 초록이 된다).
   */
  it('요약 카드는 사유와 「다시 담기」 뒤에 온다', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    mocked.listRemovedBidCases.mockResolvedValue([REMOVED]);
    renderScreen();

    const restore = await screen.findByTestId('worksheet-restore-case');
    const card = screen.getByTestId('worksheet-notice-summary');
    const note = screen.getByTestId('worksheet-removed-note');
    const after = (first: Element, second: Element): boolean =>
      (first.compareDocumentPosition(second) & Node.DOCUMENT_POSITION_FOLLOWING) !== 0;

    expect(after(note, restore), '사유 줄이 「다시 담기」 뒤로 밀렸다').toBe(true);
    expect(after(restore, card), '요약 카드가 「다시 담기」 앞으로 올라왔다').toBe(true);
  });

  /** 조작은 **「다시 담기」 하나**다 — 투찰로 가는 길을 세우지 않는다. */
  it('뺀 건의 조작은 다시 담기 하나이고 담기의 그 문을 부른다', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    mocked.listRemovedBidCases.mockResolvedValue([REMOVED]);
    mocked.addBidCase.mockResolvedValue({ ...CASE, state: 'WATCHING' });
    renderScreen();

    const restore = await screen.findByTestId('worksheet-restore-case');
    // 내려놓기도 투찰로 가는 조작도 서지 않는다(그 상태의 표가 둘 다 없음이다).
    expect(screen.queryByTestId('worksheet-exit-REMOVE_FROM_BID_BOX')).toBeNull();
    expect(screen.queryByTestId('worksheet-exit-SKIP')).toBeNull();

    fireEvent.click(restore);

    await waitFor(() =>
      expect(mocked.addBidCase).toHaveBeenCalledWith({
        noticeNumber: NOTICE.noticeNumber,
        noticeRound: NOTICE.noticeRound,
        bidKind: 'REAL',
      }),
    );
  });

  /** **응답의 상태가 답을 정한다**(D-12 ⓑ) — 빼 둔 사이에 마감이 지난 갈래. */
  it('다시 담은 답이 응답의 상태를 말한다', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    mocked.listRemovedBidCases.mockResolvedValue([REMOVED]);
    mocked.addBidCase.mockResolvedValue({ ...CASE, state: 'DEADLINE_PASSED_UNRECORDED' });
    renderScreen();

    fireEvent.click(await screen.findByTestId('worksheet-restore-case'));

    await waitFor(() =>
      expect((screen.getByTestId('toast').textContent ?? '')).toContain(
        addedNoticeTextOf('restored', 'DEADLINE_PASSED_UNRECORDED'),
      ),
    );
  });

  /**
   * **둘째 읽기가 실패하면 「아직 없다」고 단정하지 않는다**(D-11 의 마지막 문장). 그 자리에는
   * 읽지 못했다는 얼굴을 세운다 — 뺀 건인지 아닌지를 **모르는** 상태이기 때문이다.
   */
  it('둘째 읽기가 실패하면 없다고 단정하지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    mocked.listRemovedBidCases.mockRejectedValue(new ApiError(500, 'INTERNAL_ERROR'));
    renderScreen();

    await screen.findByTestId('worksheet-removed-error');
    expect(document.body.textContent).not.toContain('아직 입찰함에 없습니다');
    expect(screen.queryByTestId('worksheet-add-case')).toBeNull();
  });

  /**
   * **끝나기 전에는 단정하지 않는다**(계약 D-35 · vr M-2 · cr M-1). 앞 판은 **실패만** 갈랐다 —
   * 그래서 둘째 읽기가 도는 한 왕복 동안 뺀 건에 「아직 입찰함에 없습니다」와 「입찰함에 담기」가
   * 섰다(워크시트에서 빼는 순간마다 생기는 창이다). 그 창에서 담으면 되살림인데 알림은 새로 담은
   * 것처럼 말한다 — D-12 ⓑ 의 상태별 답이 건너뛰어진다.
   *
   * 끝나지 않는 응답으로 그 창을 **멈춰 세워** 잰다.
   */
  it('둘째 읽기가 도는 동안에는 「아직 없다」고 하지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    mocked.listRemovedBidCases.mockReturnValue(new Promise(() => undefined));
    renderScreen();

    // **그 창의 얼굴을 기다린다** — 첫 적재 화면을 집으면 이 단언이 공허해진다(그 순간에는 어느
    // 화면에도 그 문장이 없다). 이 표지는 **그 가지에만** 선다.
    await screen.findByTestId('worksheet-removed-loading');
    expect(document.body.textContent, '끝나기 전에 「없다」고 단정했다').not.toContain('아직 입찰함에 없습니다');
    expect(screen.queryByTestId('worksheet-add-case'), '끝나기 전에 담기 버튼이 섰다').toBeNull();
    // 머리는 이미 섰다 — 「읽는 중」이 화면 전체의 적재가 아니라 **그 자리의** 얼굴이다.
    expect(screen.queryByTestId('worksheet-title'), '머리가 아직 서지 않았다 — 첫 적재를 집었다').not.toBeNull();
  });

  /**
   * **그 읽기의 401 도 같은 답이다**(계약 D-35 · cr L-3). 바로 그 분기의 주석이 「그 재시도는
   * 영원히 실패한다」를 사유로 적는데, 새 읽기만 401 이면 이 화면은 **다시 시도 버튼이 달린 일시
   * 장애 얼굴**을 냈다.
   */
  it('둘째 읽기만 401 이어도 세션 없음 얼굴이다', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    mocked.listRemovedBidCases.mockRejectedValue(new ApiError(401, '세션이 없습니다'));
    renderScreen();

    await screen.findByTestId('signed-out');
    expect(screen.queryByTestId('worksheet-removed-error'), '일시 장애 얼굴이 섰다').toBeNull();
  });

  /** 뺀 건도 아니면 그때야 「아직 없다」가 참이다 — 그 자리는 그대로 선다. */
  it('뺀 건도 아니면 「아직 없다」와 담기가 선다', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    mocked.listRemovedBidCases.mockResolvedValue([]);
    renderScreen();

    await screen.findByTestId('worksheet-add-case');
    expect(document.body.textContent).toContain('아직 입찰함에 없습니다');
  });
});

/**
 * **공고 요약 — 선행 상태 넷을 표가 돈다**(계약 D-12 ⓑ · D-13).
 *
 * 넷은 「아직 받지 못함 / 받음·값 있음 / 받음·전부 빔 / 받음·주소만 없음」이다. 한 상태에서만
 * 참인 문장을 세우지 않는 것이 이 표의 몫이다 — 조작 곁의 문구가 상태에 따라 거짓이 되던 자리를
 * 되풀이하지 않는다.
 */
describe('워크시트 — 공고 요약', () => {
  // **조립이 낼 글자와 다르다**(계약 D-22) — 같으면 이동 카드에 조립 링크를 먹여도 초록이다.
  const REGION_URL = `${KONEPS_ORIGIN}/link/PNPE028_02/single/?bidPbancNo=SUMMARY&bidPbancOrd=000&src=detail`;
  const observed: queries.NoticeSummary = {
    ...NOTICE,
    noticeFactsState: 'OBSERVED',
    awardMethodName: '적격심사제-추정가격 2억원 미만인 용역',
    briefingAt: '2026-12-18T01:30:00Z',
    briefingPlace: '평창군청 별관 2층 소회의실',
    noticeDetailUrl: REGION_URL,
  };

  it('받은 공고는 값이 있는 줄과 받은 주소의 링크를 보인다', async () => {
    mocked.readNotice.mockResolvedValue(observed);
    renderScreen();

    const card = await screen.findByTestId('worksheet-notice-summary');

    expect(within(card).getByTestId('notice-summary-award-method').textContent).toBe(observed.awardMethodName);
    expect(within(card).getByTestId('notice-summary-briefing-place').textContent).toBe(observed.briefingPlace);
    // 절대 꼴이고 **기대값은 리터럴**이다(계약 D-28) — 산출물을 되읽으면 그 함수가 바뀌어도 늘
    // 참이다. 표본의 순간은 그 시간대에서 아래 글자다.
    expect(within(card).getByTestId('notice-summary-briefing-at').textContent).toBe('2026-12-18 10:30');
    // 받은 주소를 **글자 그대로** 쓴다.
    expect(within(card).getByTestId('notice-summary-link').getAttribute('href')).toBe(REGION_URL);
    expect(within(card).getByTestId('notice-summary-elsewhere').textContent).toBe(NOTICE_SUMMARY_ELSEWHERE_TEXT);
  });

  it('아직 받지 못한 공고는 그 한 줄과 조립 링크만 보인다', async () => {
    mocked.readNotice.mockResolvedValue(NOTICE);
    renderScreen();

    const card = await screen.findByTestId('worksheet-notice-summary');

    expect(within(card).getByTestId('notice-summary-not-received').textContent).toBe(
      NOTICE_SUMMARY_NOT_RECEIVED_TEXT,
    );
    // 문장이 원문을 가리키므로 **갈 길이 그 자리에 있다**(조립 링크 그대로).
    expect(within(card).getByTestId('notice-summary-link').getAttribute('href')).toBe(
      konepsNoticeDetailUrl(NOTICE.noticeNumber, NOTICE.noticeRound),
    );
    // 사실 줄은 하나도 서지 않는다.
    expect(within(card).queryByTestId('notice-summary-award-method')).toBeNull();
    expect(within(card).queryByTestId('notice-summary-briefing-at')).toBeNull();
    expect(within(card).queryByTestId('notice-summary-briefing-place')).toBeNull();
  });

  /**
   * **「값이 있는 줄만 그린다」를 구조로 닫는다**(계약 D-29). 낱말 하나의 음성 단언(「없음」이 서지
   * 않는다)은 **이름만 있고 값이 빈 줄**과 동의어를 놓친다 — 빈 `dd` 를 그려도 그 글자는 안 선다.
   * 그래서 **이름 줄의 수 == 값이 있는 칸의 수**를 잰다.
   *
   * 기대 수는 **표의 리터럴**이다(산출물을 되읽지 않는다 — 표시 함수로 기대를 뽑으면 그 함수가
   * 바뀌어도 늘 참이다). 읽히지 않는 일시는 **값이 있는 칸**이다: 그 자리는 「읽지 못했다」는
   * 사실을 그대로 보이는 줄을 세운다(부재와 다른 축이다).
   *
   * 모집단에 **0 이 아닌 행**을 둔다 — 전부 0 이면 등식이 공허하다.
   */
  it.each([
    ['전부 빔', { awardMethodName: null, briefingAt: null, briefingPlace: null }, 0],
    ['낙찰 방식만', { awardMethodName: '적격심사', briefingAt: null, briefingPlace: null }, 1],
    ['일시만', { awardMethodName: null, briefingAt: '2026-12-18T01:30:00Z', briefingPlace: null }, 1],
    ['장소만', { awardMethodName: null, briefingAt: null, briefingPlace: '평창군청' }, 1],
    ['읽히지 않는 일시', { awardMethodName: null, briefingAt: '언젠가', briefingPlace: null }, 1],
    ['장소와 일시', { awardMethodName: null, briefingAt: '2026-12-18T01:30:00Z', briefingPlace: '평창군청' }, 2],
    ['전부 있음', { awardMethodName: '적격심사', briefingAt: '2026-12-18T01:30:00Z', briefingPlace: '평창군청' }, 3],
  ])('받음 · %s — 이름 줄의 수가 값이 있는 칸의 수와 같다', async (_label, fields, rows) => {
    mocked.readNotice.mockResolvedValue({ ...observed, ...fields });
    renderScreen();

    const card = await screen.findByTestId('worksheet-notice-summary');

    expect(card.querySelectorAll('dt'), '이름 줄의 수').toHaveLength(rows);
    expect(card.querySelectorAll('dd'), '값 칸의 수').toHaveLength(rows);
  });

  it('받았으나 전부 비면 사실 줄이 없고 안내만 선다 — 「없음」이라 말하지 않는다', async () => {
    mocked.readNotice.mockResolvedValue({
      ...NOTICE,
      noticeFactsState: 'OBSERVED',
      awardMethodName: null,
      briefingAt: null,
      briefingPlace: null,
      noticeDetailUrl: null,
    });
    renderScreen();

    const card = await screen.findByTestId('worksheet-notice-summary');

    expect(within(card).queryByTestId('notice-summary-award-method')).toBeNull();
    expect(within(card).queryByTestId('notice-summary-briefing-at')).toBeNull();
    expect(within(card).queryByTestId('notice-summary-briefing-place')).toBeNull();
    expect(within(card).getByTestId('notice-summary-elsewhere').textContent).toBe(NOTICE_SUMMARY_ELSEWHERE_TEXT);
    expect(within(card).getByTestId('notice-summary-link-absent').textContent).toBe(
      NOTICE_SUMMARY_URL_UNAVAILABLE_TEXT,
    );
    // **「조립으로 메우지 않는다」는 링크를 센다**(계약 D-28): 표지의 부재는 **표지 없는 링크**를
    // 놓친다 — 그 가지에 `<a>` 를 하나 더해도 앞 판의 단언은 조용했다. 그 절 안의 링크 수를 센다.
    expect(card.querySelectorAll('a'), '요약 카드의 「쓸 수 없음」 가지에 링크가 섰다').toHaveLength(0);
    // **그 거짓이 생길 수 있는 상태가 바로 여기다**(계약 D-23) — 값이 다 있는 상태에서만 재던
    // 단언을 이 자리에도 건다.
    expect(card.textContent).not.toContain('없음');
  });

  /**
   * **일부만 빈 상태에도 건다**(계약 D-23 · verifier F2). 「전부 빔」과 「전부 있음」 사이가
   * 비어 있었다 — 일시가 비면 「현장설명 없음」을 그리는 변이가 그 틈으로 지나갔다.
   */
  it('받았으나 일부만 비어도 「없음」이라 말하지 않는다 — 있는 줄은 선다', async () => {
    mocked.readNotice.mockResolvedValue({ ...observed, briefingAt: null, briefingPlace: null });
    renderScreen();

    const card = await screen.findByTestId('worksheet-notice-summary');

    expect(card.textContent).not.toContain('없음');
    expect(within(card).queryByTestId('notice-summary-briefing-at')).toBeNull();
    expect(within(card).queryByTestId('notice-summary-briefing-place')).toBeNull();
    // **양성 축** — 빈 줄만 사라졌지 절이 통째로 빈 것이 아니다.
    expect(within(card).getByTestId('notice-summary-award-method').textContent).toBe(observed.awardMethodName);
  });

  it('받았으나 주소만 없으면 다른 줄은 서고 사유 한 줄이 선다', async () => {
    mocked.readNotice.mockResolvedValue({ ...observed, noticeDetailUrl: null });
    renderScreen();

    const card = await screen.findByTestId('worksheet-notice-summary');

    expect(within(card).getByTestId('notice-summary-award-method').textContent).toBe(observed.awardMethodName);
    expect(within(card).queryByTestId('notice-summary-link')).toBeNull();
    expect(within(card).getByTestId('notice-summary-link-absent').textContent).toBe(
      NOTICE_SUMMARY_URL_UNAVAILABLE_TEXT,
    );
  });

  it('받은 주소의 출처가 그 하나가 아니면 사유 한 줄로 떨어진다 — 조립으로 메우지 않는다', async () => {
    mocked.readNotice.mockResolvedValue({ ...observed, noticeDetailUrl: 'https://example.test/link/' });
    renderScreen();

    const card = await screen.findByTestId('worksheet-notice-summary');

    expect(within(card).queryByTestId('notice-summary-link')).toBeNull();
    expect(within(card).getByTestId('notice-summary-link-absent').textContent).toBe(
      NOTICE_SUMMARY_URL_UNAVAILABLE_TEXT,
    );
  });

  /**
   * **이동 카드의 세 갈래를 화면이 잰다**(계약 D-22 · verifier F1 · cr C-1).
   *
   * 앞 판은 「두 자리가 한 값을 쓰는 것은 단위가 잠근다」는 전제 위에서 여정의 이동 카드 단언을
   * 걷었는데 **그 전제가 거짓이었다** — 이동 카드에 조립 링크를 먹여도 전건이 초록이었고, 「쓸 수
   * 없음」 표지를 단언하는 자리가 **하나도 없었다**. 건이 있는 워크시트에서 두 갈래를 잰다.
   */
  it('받음 · 주소 없음 — 이동 카드의 링크가 0 이고 사유가 서며 금액 복사 줄은 그대로다', async () => {
    mocked.readNotice.mockResolvedValue({ ...observed, noticeDetailUrl: null });
    renderScreen();

    await screen.findByTestId('worksheet-notice-summary');

    // 같은 축을 **이 카드에서도 센다**(계약 D-28) — 두 자리가 같은 값을 쓰지만 가지는 둘이다.
    expect(screen.getByTestId('koneps-handoff').querySelectorAll('a'), '이동 카드의 「쓸 수 없음」 가지에 링크가 섰다').toHaveLength(0);
    expect(screen.getByTestId('koneps-deeplink-absent').textContent).toBe(NOTICE_SUMMARY_URL_UNAVAILABLE_TEXT);
    // **금액 복사 줄은 링크의 유무와 무관하게 그대로 선다**(계약 D-4) — 이 카드의 상한은 「이동 +
    // 복사」이고 복사 쪽은 주소를 모르는 공고에서도 선다.
    expect(screen.getByTestId('handoff-amount')).not.toBeNull();
  });

  it('받음 · 주소 있음 — 이동 카드의 주소 == 받은 글자 == 요약 카드의 주소', async () => {
    mocked.readNotice.mockResolvedValue(observed);
    renderScreen();

    const summary = await screen.findByTestId('worksheet-notice-summary');
    const handoff = screen.getByTestId('koneps-deeplink');

    // **받은 글자 그대로** — 그리고 그 글자는 조립이 낼 것과 **다르다**(아래 단언이 그 가름이다).
    expect(handoff.getAttribute('href')).toBe(observed.noticeDetailUrl);
    expect(within(summary).getByTestId('notice-summary-link').getAttribute('href')).toBe(observed.noticeDetailUrl);
    expect(screen.queryByTestId('koneps-deeplink-absent')).toBeNull();
    // 이 단언이 없으면 이동 카드에 **조립 링크를 먹여도** 위 둘이 초록이다(그 변이가 이 자리를 뚫었다).
    expect(observed.noticeDetailUrl).not.toBe(
      konepsNoticeDetailUrl(observed.noticeNumber, observed.noticeRound),
    );
  });

  /**
   * **기능을 누를 때의 재로그인 안내**(17H 계약 D-4 · D-5). 운영자 기기 확인에서 상세는 떴지만
   * 그 안의 기능을 누르자 포털이 로그인을 다시 요구했다 — 상세 도달이 섰으므로 링크 결함이
   * 아니고, 화면의 대응은 안내 한 줄이다.
   *
   * 문면을 **리터럴로** 단언한다 — 산출물의 상수를 가져와 비교하면 그 상수를 비워도 초록이다.
   * 링크의 갈래와 **무관하게** 서야 하므로 **세 갈래 모두**에서 센다(주소가 없는 공고에서도 운영자는
   * 포털에서 같은 요구를 만난다 · 조립 갈래는 재수집되지 않은 옛 행이 실제로 타는 길이다). 받은 주소와
   * 조립한 주소는 표지가 같으므로 행이 가리키는 갈래를 **링크의 글자로** 가른다 — 세 행이 같은 갈래로
   * 접히는 공허한 등식을 그 단언이 막는다.
   */
  it.each([
    ['받은 주소', { ...observed, noticeDetailUrl: REGION_URL }, REGION_URL],
    ['조립한 주소', NOTICE, konepsNoticeDetailUrl(NOTICE.noticeNumber, NOTICE.noticeRound)],
    ['쓸 수 없음', { ...observed, noticeDetailUrl: null }, null],
  ])('%s — 이동 카드가 「로그인을 한 번 더」 안내를 든다', async (_label, notice, href) => {
    mocked.readNotice.mockResolvedValue(notice);
    renderScreen();

    await screen.findByTestId('worksheet-notice-summary');
    const handoff = screen.getByTestId('koneps-handoff');
    const link = within(handoff).queryByTestId('koneps-deeplink');

    expect(link === null ? null : link.getAttribute('href'), '행 이름이 가리키는 갈래가 아니다').toBe(href);
    expect(
      within(handoff).queryByTestId('koneps-deeplink-absent') !== null,
      '사유 줄은 링크가 없는 갈래에서만 선다',
    ).toBe(href === null);
    expect(within(handoff).getByTestId('koneps-reauth-note').textContent).toBe(
      '나라장터에서 담기·제출 같은 기능을 누르면 로그인을 한 번 더 요구할 수 있습니다.',
    );
  });

  /**
   * **「없음」이 그 절의 보이는 글자에 서지 않는다**(계약 D-13 끝). 사정권은 **이 절 안**이다 —
   * 저장소에는 부재를 말하는 정당한 자리가 여럿 있고(부재 어휘의 표 · 게시 하한율 없음 배지)
   * 전역에 걸면 그 방어들이 붉는다.
   *
   * **양성 축을 같은 test 가 함께 잰다** — 음성만 두면 「절을 아예 안 그렸다」가 초록으로 읽힌다.
   */
  it('요약 절의 보이는 글자에 「없음」이 서지 않는다 — 값이 있는 줄은 실제로 선다', async () => {
    mocked.readNotice.mockResolvedValue(observed);
    renderScreen();

    const card = await screen.findByTestId('worksheet-notice-summary');

    expect(card.textContent).not.toContain('없음');
    expect(card.textContent).toContain(observed.awardMethodName as string);
    expect(card.textContent).toContain(observed.briefingPlace as string);
  });
});

/**
 * M19/19C — 워크시트의 새 차수 줄. 값은 **건 응답**이 나르므로(공고 요약은 그 칸을 모른다)
 * 담은 건이 없는 워크시트는 이 줄을 세우지 않는다 — 계약의 「알려진 제한」이 그 자리다.
 *
 * 취소 배지는 이 화면이 공고에서 바로 읽어 **이미** 서 있다(이 slice 가 새로 세우지 않는다) —
 * 그 사실을 함께 못박아, 담은 건의 카드와 워크시트가 같은 글자를 말하는지를 잰다.
 */
describe('화면 C — 그 공고의 새 차수 (M19/19C)', () => {
  it('담은 건이 더 높은 차수를 나르면 그 차수의 워크시트로 가는 길이 선다', async () => {
    mocked.listBidCases.mockResolvedValue([{ ...CASE, higherNoticeRound: '001' }]);
    renderScreen();

    expect((await screen.findByTestId('worksheet-higher-round-text')).textContent).toBe('이 공고의 새 차수가 있습니다.');
    const link = screen.getByTestId('worksheet-higher-round-link');

    expect(link.textContent).toBe('차수 001 보기');
    expect(link.getAttribute('href')).toBe(`/notices/${NOTICE.noticeNumber}/001`);
  });

  it('건이 그 칸을 나르지 않으면 줄이 서지 않는다', async () => {
    renderScreen();
    await screen.findByTestId('worksheet-notice-status');

    expect(screen.queryByTestId('worksheet-higher-round-text')).toBeNull();
  });

  /** 담은 건이 없는 워크시트 — 그 값이 건 응답에만 있으므로 말할 수 없다(알려진 제한). */
  it('담은 건이 없으면 새 차수를 말하지 않는다', async () => {
    mocked.listBidCases.mockResolvedValue([]);
    renderScreen();
    await screen.findByTestId('worksheet-notice-status');

    expect(screen.queryByTestId('worksheet-higher-round-text')).toBeNull();
  });

  /** 취소 배지는 **공고 상태 표**에서 오고, 담은 건의 카드가 쓰는 글자와 같다. */
  it('공고가 취소면 상태 배지가 그 문면을 든다', async () => {
    mocked.readNotice.mockResolvedValue({ ...NOTICE, status: 'Cancelled' });
    renderScreen();

    expect((await screen.findByTestId('worksheet-notice-status')).textContent).toContain('취소된 공고');
  });
});
