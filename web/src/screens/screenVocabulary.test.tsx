// @vitest-environment jsdom
import { QueryClient, QueryClientProvider, useQuery, type UseQueryResult } from '@tanstack/react-query';
import type { BidDraftView, BidPriceRequestResponse, BidRecordView } from '../api/queries';
import { KONEPS_ORIGIN, noticeLinkOf } from '../display/noticeDisplay';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { afterEach, describe, expect, it } from 'vitest';

import type {
  BidCase,
  BidTimelineEntry,
  MyBidCase,
  NoticeSummary,
  OpeningResultView,
  StrategyReadResponse,
  SuggestedNotice,
} from '../api/queries';
import {
  BID_CASE_STATE_DISPLAY,
  BID_COMMAND_DISPLAY,
  type BidCaseState,
  type BidCommandToken,
} from '../display/caseDisplay';
import {
  AMOUNT_BASIS_DISPLAY,
  AMOUNT_PROVENANCE_DISPLAY,
  MONEY_TOKENS,
  VAT_TREATMENT_DISPLAY,
  type AmountBasis,
  type AmountProvenance,
  type VatTreatment,
} from '../display/moneyDisplay';

import { sentValueView } from '../display/editSessionDisplay';
import { deadlineStampOf } from '../display/timeDisplay';

import { BidBoxCard } from './BidBoxCard';
import { NoticeCard, SuggestionCard } from './NoticeCard';
import { ResultCard } from './ResultCard';
import { StrategyEditPanel, StrategyFieldRow, type StrategyEditSession } from './strategyEdit';
import { WorksheetNoticeSummary } from './WorksheetNoticeSummary';
import { WorksheetGrounds } from './WorksheetGrounds';
import { KonepsHandoff, SavedBidView } from './WorksheetRecord';
import { WorksheetTimeline } from './WorksheetTimeline';

/**
 * **D-4 의 「DOM 에 원문 0」 게이트.** lint 층(`scripts/display-gate-selectors.test.mjs`)은
 * 보간의 **꼴**을 보고, 이 층은 **렌더한 결과**를 본다 — 중간 변수로 비켜 가도, 새 화면이
 * 자기 분기를 새로 적어도, 그려진 글자에 원문이 있으면 여기서 멈춘다.
 *
 * 금지 목록을 **표에서 유도한다**(`MONEY_TOKENS`) — 손으로 적은 목록은 어휘가 늘 때 조용히
 * 뒤처진다. 시각 쪽은 fixture 의 ISO 원문 자신이 금지 문자열이다.
 */
afterEach(cleanup);

/** 서식을 지나면 **글자가 달라지는** 값을 쓴다 — 같은 글자면 이 단언이 공허하다. */
const ISO_DEADLINE = '2026-11-04T15:30:00Z';
const ISO_CHECKPOINT = '2026-12-31T16:05:00Z';
const KST_CHECKPOINT = '2027-01-01 01:05';
const ISO_OCCURRED = '2026-07-15T15:00:00Z';
const KST_OCCURRED = '2026-07-16 00:00';
/** 화면 E 의 여섯 칸을 **전부 비-null 로** 채운다(r1 v M-1 — null 만 주면 그 칸이 미측정이다). */
const ISO_OPENED = '2026-09-30T14:59:59.999Z';
const KST_OPENED = '2026-09-30 23:59';
const ISO_OBSERVED = '2026-10-01T00:00:00Z';
const ISO_SUBMITTED = '2026-10-31T03:20:31.073Z';
const ISO_CONFIRMED = '2026-10-31T03:20:31.082Z';
const ISO_PROVISIONAL = '2026-10-02T06:07:08Z';
/** **읽히지 않는 값 하나**(r1 CR LOW) — `InstantText` 의 셋째 얼굴이 어떤 화면 test 에서도 그려지지 않았다. */
const UNREADABLE_AT = '어제쯤';
/**
 * 카드가 보는 「지금」 — 마감 **1분 전**이다(M18/18R-1).
 *
 * 앞 판은 마감 그 순간을 넘겼고, 그때는 어느 함수도 「지났는가」를 보지 않아 당일 도장이 그려졌다.
 * 지금은 그 순간이 **지난 것**으로 센다(마감이 곧 차단선이다). 이 자리가 재려는 것은 KST 서식이
 * 그려지는가이므로, 아직 오지 않은 순간을 준다 — 지난 마감의 얼굴은 표시층 test 가 전수로 든다.
 */
const CARD_NOW = new Date(Date.parse(ISO_DEADLINE) - 60_000);

const RAW_INSTANTS: readonly string[] = [
  ISO_DEADLINE,
  ISO_CHECKPOINT,
  ISO_OCCURRED,
  ISO_OPENED,
  ISO_OBSERVED,
  ISO_SUBMITTED,
  ISO_CONFIRMED,
  ISO_PROVISIONAL,
];

const BASIS_VALUES = Object.keys(AMOUNT_BASIS_DISPLAY) as readonly AmountBasis[];
const PROVENANCE_VALUES = Object.keys(AMOUNT_PROVENANCE_DISPLAY) as readonly AmountProvenance[];
const VAT_VALUES = Object.keys(VAT_TREATMENT_DISPLAY) as readonly VatTreatment[];
/**
 * 명령 어휘도 **표에서 유도한다**(M9/web-followups — `OPEN-M9-TIMELINE-COMMAND-WORDING`). 손으로
 * 적은 목록은 어휘가 늘 때 조용히 뒤처진다.
 */
const COMMAND_VALUES = Object.keys(BID_COMMAND_DISPLAY) as readonly BidCommandToken[];

/**
 * 어휘 전수를 **한 화면에** 올린다 — basis 여섯과 provenance 여섯을 짝지어 여섯 장을 그리고
 * 과세 셋을 돌려 쓴다. 조합 108 장을 그리는 것이 목적이 아니라 **모든 토큰이 한 번은 그려지는
 * 것**이 목적이다.
 */

/** 읽기 얼굴의 재시도 — 이 harness 는 누르지 않는다(문면만 잰다). */
const noopRetry = (): void => undefined;

/**
 * 담아 둔 값의 **계약 꼴** fixture — `SavedBidView` 가 계약 타입을 받으므로(cr r2 L-4) 이 자리도
 * 응답 전체를 든다. 앞 판은 그릴 칸만 든 구조 타입이라 계약에 없는 모양으로도 초록이었다.
 */
function savedDraftRow(amountWon: number, vat: 'INCLUSIVE' | 'EXCLUSIVE'): BidDraftView {
  return {
    amountWon,
    amountCurrency: 'KRW',
    amountVatTreatment: vat,
    amountOrigin: 'OPERATOR_ENTERED',
    chosenOptionRef: null,
    presentedAt: '2026-12-01T00:00:00Z',
    snapshotNoticeRevision: 1,
    snapshotTakenAt: '2026-12-01T00:00:00Z',
  };
}

function savedRecordRow(amountWon: number): BidRecordView {
  return {
    amountWon,
    amountCurrency: 'KRW',
    amountVatTreatment: 'INCLUSIVE',
    amountOrigin: 'OPERATOR_ENTERED',
    chosenOptionRef: null,
    submittedAt: '2026-12-01T01:00:00Z',
    confirmedAt: '2026-12-01T01:00:00Z',
    retroactive: false,
    drawNumbers: [2, 7],
    evidenceRef: null,
    evidenceRetainUntil: null,
    memo: '현장 설명회 참석',
  };
}

/**
 * 근거 카드 fixture — 이 카드는 **기초금액 한 줄에서 표시층 어휘를 쓴다**(codex r2 R2 ⓐ). 그래서
 * 카드 의무 집합에 들고, 이 하네스가 그려야 그 글자가 어휘 스윕에 든다. 계약의 required 전수를
 * 주고 카드가 읽는 선택 칸은 **근거가 선 쪽**으로 준다.
 */
function priceRow(): BidPriceRequestResponse {
  return {
    noticeNumber: 'SYN-M17-GROUNDS-1',
    noticeRound: '000',
    correlationId: 'SYN-M17-CORR-1',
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
    licensePolicySource: '합성 정책 출처',
    licensePolicyEffectiveFrom: '2026-09-06',
    unjudgedAxes: ['QUAL_08_REGION'],
    baseAmountWon: 1_200_000_000,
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
    disclosures: ['YEGA_DRAWN_PRIVATELY', 'NOT_AUTO_SUBMITTED'],
  };
}

function noticeRows(): readonly NoticeSummary[] {
  return BASIS_VALUES.map((basis, index) => ({
    noticeNumber: `SYN-M9-${index}`,
    noticeRound: '000',
    status: 'Open',
    title: `합성 공고 ${index}`,
    demandAgencyName: '합성 수요기관',
    noticeAgencyName: null,
    baseAmountWon: 1_200_000_000,
    baseAmountCurrency: 'KRW',
    baseAmountBasis: basis,
    baseAmountVatTreatment: VAT_VALUES[index % VAT_VALUES.length],
    baseAmountProvenance: PROVENANCE_VALUES[index],
    deadlineAt: ISO_DEADLINE,
    noticeFactsState: 'NOT_OBSERVED',
  }));
}

function suggestionRows(): readonly SuggestedNotice[] {
  return noticeRows().map((notice) => ({
    ...notice,
    licenseVerdict: 'ELIGIBLE' as const,
    unjudgedAxes: [],
  }));
}

function bidCaseRow(): BidCase {
  return {
    caseId: 11,
    noticeNumber: 'SYN-M9-CASE',
    noticeRound: '000',
    bidKind: 'REAL',
    state: 'WATCHING',
    caseVersion: 3,
    nextCheckpointKind: 'DEADLINE',
    nextCheckpointAt: ISO_CHECKPOINT,
    overdue: false,
    reconciliationCandidate: false,
    // M14/14E — 공고 읽기 투영. 이 고정물은 그 축을 모델링하지 않으므로
    // 「공고 행이 없다」를 둔다(새 문면을 들이지 않는다). 카드가 그 칸을
    // 쓰기 시작하면 그 slice 가 값을 세운다.
    noticeKnown: false,
    noticeTitle: null,
    demandAgencyName: null,
    noticeAgencyName: null,
    /*
      **두 갈래가 다 그려지게 둔다**(M19/19C 수정 라운드 1 · cr MEDIUM). `'Open'` · `null` 이면
      취소 배지도 새 차수 줄도 **노드가 서지 않아** 이 게이트가 그 글자를 하나도 보지 못한다 —
      고정물의 기본값이 곧 게이트의 모집단이다. 위 셋과 달리 이 둘은 값을 세운다.
    */
    noticeStatus: 'Cancelled',
    higherNoticeRound: '001',
  };
}

/**
 * 타임라인 fixture — **명령 어휘 전수를 한 번씩** 그린다(M9/web-followups). 앞 판은 두 줄이었고
 * 그 둘 가운데 하나는 **명령 토큰을 상태 칸에 넣은 값**이었다(`toState: 'DRAFT_BID'` — 그것은
 * 상태가 아니라 명령이다). 상태 칸이 표 밖이면 화면이 그 원문을 **보이게** 내므로(의도된 거동)
 * 금지 단언이 그 자리에서 공허해진다 — 그래서 상태는 상태 어휘에서만 고른다.
 */
function timelineRows(): readonly BidTimelineEntry[] {
  const states = Object.keys(BID_CASE_STATE_DISPLAY) as readonly BidCaseState[];
  const stateAt = (index: number): BidCaseState => states[index % states.length] ?? 'WATCHING';
  return COMMAND_VALUES.map((command, index) => ({
    caseVersion: index + 1,
    // 첫 줄은 **생성 전이**다 — 출발 상태가 없는 자리도 한 번은 그린다.
    fromState: index === 0 ? null : stateAt(index - 1),
    toState: stateAt(index),
    command,
    actorKind: index % 2 === 0 ? 'USER' : 'SYSTEM',
    retroactive: false,
    // **읽히지 않는 값 하나** — `InstantText` 의 셋째 얼굴을 그리게 하는 유일한 자리다(r1 CR LOW).
    occurredAt: index === 1 ? UNREADABLE_AT : ISO_OCCURRED,
  }));
}

/**
 * 화면 E 카드의 fixture — **모든 `*At` 과 금액 부속 칸을 비-null 로** 채운다(r1 v M-1). null 만
 * 주면 그 칸이 「없음」 분기만 그려져 원문 보간이 미측정으로 남는다(그 공백에 실제 위반이 살아
 * 있었다 — r1 H-1).
 */
function openingView(): OpeningResultView {
  return {
    noticeNumber: 'SYN-M9-CASE',
    noticeRound: '000',
    state: 'OPENED',
    participantCount: 7,
    actualOpeningAt: ISO_OPENED,
    observedAt: ISO_OBSERVED,
    confirmedAwardAmountWon: 1_350_000_000,
    confirmedAwardAmountCurrency: 'KRW',
    confirmedAwardAmountBasis: 'AWARD',
    confirmedAwardAmountVatTreatment: 'INCLUSIVE',
    confirmedAwardAmountProvenance: 'PUBLISHED',
    provisionalRankOneState: 'DETERMINED',
    provisionalRankOneDuplicateCount: null,
    provisionalRankOneBidAmountWon: 1_310_000_000,
    provisionalRankOneBidAmountCurrency: 'KRW',
    provisionalRankOneBidAmountVatTreatment: 'EXCLUSIVE',
    provisionalRankOneBidRateFraction: '0.87745',
    provisionalRankOneObservedAt: ISO_PROVISIONAL,
  };
}

function myBidCaseRow(): MyBidCase {
  return {
    caseId: 11,
    noticeNumber: 'SYN-M9-CASE',
    noticeRound: '000',
    recordedState: 'WON',
    submittedAmountWon: 1_350_000_000,
    submittedAmountCurrency: 'KRW',
    submittedAmountVatTreatment: 'INCLUSIVE',
    submittedAmountOrigin: 'OPERATOR_ENTERED',
    chosenOptionRef: null,
    submittedAt: ISO_SUBMITTED,
    confirmedAt: ISO_CONFIRMED,
    openingState: 'OPENED',
    confirmedAwardAmountWon: 1_350_000_000,
    confirmedAwardAmountCurrency: 'KRW',
    confirmedAwardAmountBasis: 'BASE_AMOUNT',
    confirmedAwardAmountVatTreatment: 'INCLUSIVE',
    confirmedAwardAmountProvenance: 'OPERATOR_DECLARED',
    reconciledOutcome: 'WON',
    reconciliationBlocker: null,
    outcomeAgreement: 'AGREE',
    // 차이 칸(`AwardGap` COMPUTED) — r1 H-1 의 둘째 자리라 **반드시 그려지게** 둔다.
    gapState: 'COMPUTED',
    gapWon: -40_000_000,
    gapCurrency: 'KRW',
  };
}

/**
 * 전략 fixture — **예산 네 칸을 비-null 로** 채운다(r1 v M-1 의 같은 교훈). 하나라도 비면 표시
 * 모듈의 금액 조립이 「없음」 분기만 그려 금액 문면이 **미측정**으로 남는다. 두 예산 칸의 과세·
 * 출처를 다르게 두어 부속 문면 둘이 다 그려지게 한다.
 */
function strategyRow(): StrategyReadResponse {
  return {
    revision: 7,
    focusCategories: ['토목'],
    focusRegionTerms: ['서울특별시'],
    excludeRegionTerms: [],
    requiredKeywordTerms: [],
    excludeKeywordTerms: [],
    // **이 파일에서 유일한 값**이어야 한다(r1 cr F-3). 앞 판은 공고 fixture 의 기초금액과 같은
    // 값이어서, 아래 「실제로 그려진다」 단언이 `NoticeCard` 가 그린 글자로 통과했다 — 즉
    // `StrategyFieldRow` 가 아무것도 그리지 않아도 초록이었다.
    minBudgetWon: 1_230_000_000,
    minBudgetCurrency: 'KRW',
    minBudgetVatTreatment: 'INCLUSIVE',
    minBudgetProvenance: 'OPERATOR_DECLARED',
    maxBudgetWon: 3_400_000_000,
    maxBudgetCurrency: 'KRW',
    maxBudgetVatTreatment: 'EXCLUSIVE',
    maxBudgetProvenance: 'PUBLISHED',
  };
}

const noop = () => undefined;

/**
 * 열린 편집 세션 — **확인 단계**를 고른다(그 단계가 지금 값과 보낸 값 **둘**을 그리는 유일한
 * 자리다). 세션은 평범한 `readonly` 인터페이스라 리터럴로 선다(캐스팅이 없다).
 *
 * `expiresAt` 에 **금지 목록의 ISO 원문**을 싣는다 — 패널이 그 값을 그리기 시작하면 이 게이트의
 * 시각 단언이 그 자리에서 멈춘다(지금은 그리지 않는 것이 맞다, D-7E-4).
 */
function editSession(strategy: StrategyReadResponse): StrategyEditSession {
  return {
    open: {
      session: {
        sessionId: 'SYN-M12-SESSION',
        state: 'WAITING_FOR_CONFIRMATION',
        field: 'MIN_BUDGET',
        sessionVersion: 2,
        expiresAt: ISO_CHECKPOINT,
        strategyRevision: strategy.revision,
      },
      field: 'MIN_BUDGET',
      sent: sentValueView('MIN_BUDGET', {
        commandId: 'SYN-M12-COMMAND',
        field: 'MIN_BUDGET',
        amountWon: 2_500_000_000,
      }),
    },
    inProgress: true,
    busy: false,
    isError: false,
    error: null,
    conflictCode: null,
    raw: '',
    missing: false,
    begin: noop,
    retry: noop,
    onRaw: noop,
    onSendValue: noop,
    onConfirm: noop,
    onEdit: noop,
    onCancel: noop,
    dismiss: noop,
  };
}

/**
 * `ResultCard` 는 `UseQueryResult` 를 받는다. **손으로 지어내지 않는다**(캐스팅은 이 저장소가
 * 거부하는 꼴이다) — 실제 `useQuery` 를 fixture 로 풀어 그 값을 그대로 넘긴다.
 */
function ResultCardHarness() {
  const opening: UseQueryResult<OpeningResultView> = useQuery({
    queryKey: ['m9-gate-opening'],
    queryFn: () => Promise.resolve(openingView()),
  });
  if (!opening.isSuccess) {
    return <p data-testid="gate-opening-pending">적재 중</p>;
  }
  return (
    <ul>
      <ResultCard bidCase={bidCaseRow()} opening={opening} result={{ kind: 'FOUND', result: myBidCaseRow() }} />
    </ul>
  );
}

/** 카드들은 `<Link>` 를 쓴다 — 라우터 안에서 그린다(실화면과 같은 해석). */
function renderCards() {
  // **하나만 만든다**(r1 cr F-12) — 행과 패널이 같은 객체를 보므로 「패널이 보는 값 == 행이
  // 보는 값」이 구조로 선다.
  const strategy = strategyRow();
  const tree = (
    <>
      <ul>
        {noticeRows().map((notice) => (
          <NoticeCard key={notice.noticeNumber} notice={notice} now={CARD_NOW} action={null} />
        ))}
        {suggestionRows().map((suggestion) => (
          <SuggestionCard commonUnjudgedAxes={[]}
            key={`s-${suggestion.noticeNumber}`}
            suggestion={suggestion}
            now={CARD_NOW}
            action={null}
          />
        ))}
        <BidBoxCard bidCase={bidCaseRow()} pending={false} onSend={() => undefined} />
      </ul>
      <ResultCardHarness />
      {/*
        **M17/17D — 적어 둔 투찰의 읽기 전용 얼굴.** 두 모양을 함께 그린다: 기록이 있는 모양(추첨
        번호·메모까지)과 **기록 없이 초안만** 있는 모양(그 둘이 부재 사유를 그리는 자리다). 한
        모양만 그리면 다른 모양의 글자가 미측정으로 남는다.
      */}
      <SavedBidView
        draft={{ kind: 'present', row: savedDraftRow(1_050_000_000, 'INCLUSIVE') }}
        record={{ kind: 'present', row: savedRecordRow(1_050_000_000) }}
      />
      {/* **네 상태가 모두 그려진다**(codex r2 R5·R6) — 한 상태만 그리면 나머지 문장이 미측정이다. */}
      <SavedBidView
        draft={{ kind: 'present', row: savedDraftRow(980_000_000, 'EXCLUSIVE') }}
        record={{ kind: 'absent' }}
      />
      <SavedBidView
        draft={{ kind: 'present', row: savedDraftRow(980_000_000, 'EXCLUSIVE') }}
        record={{ kind: 'reading' }}
      />
      <SavedBidView
        draft={{ kind: 'present', row: savedDraftRow(980_000_000, 'EXCLUSIVE') }}
        record={{ kind: 'unreadable', retry: noopRetry }}
      />
      {/*
        **초안 축도 네 값이다**(cr r3 M-1). 앞 판은 네 모양 모두 초안을 `present` 로 줘서, 「값은
        없고 말만 있는」 자리의 문면이 **미측정**이었다 — 그 자리가 바로 조기 반환이 삼킨 곳이다.
      */}
      <SavedBidView draft={{ kind: 'absent' }} record={{ kind: 'unreadable', retry: noopRetry }} />
      <SavedBidView
        draft={{ kind: 'unreadable', retry: noopRetry }}
        record={{ kind: 'unreadable', retry: noopRetry }}
      />
      <SavedBidView draft={{ kind: 'reading' }} record={{ kind: 'absent' }} />
      {/*
        **근거 카드**(M17/17D) — 기초금액 한 줄이 표시층 함수를 지나므로 카드 의무 등식이 이 자리를
        요구한다.
      */}
      <WorksheetGrounds price={priceRow()} />
      {/*
        **M18/18D 화면 걸음 — 공고 요약 카드.** 현장설명 일시가 표시층의 시각 함수를 지나고 사실
        줄이 그 어휘를 그리므로 이 카드도 「원문 0」 단언의 대상이다. **받은 상태로 준다** — 아직
        받지 못한 상태로 주면 이 카드가 그리는 글자가 한 줄뿐이라 절반이 미측정이다.
      */}
      <WorksheetNoticeSummary
        notice={{
          ...noticeRows()[0]!,
          noticeFactsState: 'OBSERVED',
          awardMethodName: '적격심사제-추정가격 2억원 미만인 용역',
          briefingAt: '2026-12-18T01:30:00Z',
          briefingPlace: '평창군청 별관 2층 소회의실',
          noticeDetailUrl: `${KONEPS_ORIGIN}/link/PNPE027_01/single/?bidPbancNo=SYN-M18-SUMMARY&bidPbancOrd=000`,
        }}
      />
      <WorksheetTimeline entries={timelineRows()} />
      {/*
        **M13/13C — 넘김 카드가 금액 글자를 그린다.** 한글 병기가 통화 표의 라벨을 싣고 하한 여유가
        상태 배지를 그리므로 이 카드도 「원문 0」 단언의 대상이다(어휘 장부가 병기를 어휘로 분류한다).
        여유는 **재어진** 자리로 준다 — 빈 자리로 주면 이 카드가 그리는 글자의 절반이 미측정이다.
      */}
      <KonepsHandoff
        link={noticeLinkOf({ noticeNumber: 'SYN-M13-HANDOFF-1', noticeRound: '000', noticeFactsState: 'NOT_OBSERVED' })}
        entered={{ kind: 'entered', value: 1_050_000_000 }}
        margin={{
          kind: 'measured',
          standing: 'ABOVE_ONE',
          bidRateText: '0.8200',
          floorRateText: '0.8',
          criticalRateText: '1.0250',
          marginPercentText: '+2.50',
        }}
        marginAbsence={null}
      />
      {/*
        **표시층 파일 사이로 금액 문면에 닿는 둘**(M12/12B — `OPEN-M11-SCREEN-COVERAGE-CROSS-FILE-VOCAB`
        ⓐ). 비공개 조립 함수와 함수 값 표를 지나 그리므로 앞 판의 모집단 판정이 이 둘을 보지
        못했다. `<ul>` 밖에 둔다 — 행이 아니라 묶음이다.
      */}
      <StrategyFieldRow field="MIN_BUDGET" strategy={strategy} disabled={false} onBegin={noop} />
      <StrategyFieldRow field="MAX_BUDGET" strategy={strategy} disabled={false} onBegin={noop} />
      <StrategyEditPanel session={editSession(strategy)} strategy={strategy} />
    </>
  );
  const router = createMemoryRouter([{ path: '/', element: tree }], { initialEntries: ['/'] });
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
}

/**
 * **게이트가 마운트하는 카드 전수**(r1 v M-1 · cr H-1 ③). 손목록이지만 **비어 가는 것을 막는
 * 장치가 있다** — `scripts/screen-card-coverage.test.mjs` 가 **`src/**` 전수**에서 표시 어휘를
 * 쓰는 내보낸 카드를 모아 이 목록과 **집합 등식**을 건다. 새 카드가 생기면 그 게이트가
 * 먼저 붉어진다.
 */
export const GATE_MOUNTED_CARDS: readonly string[] = [
  // **자리까지 적는다**(r1 v M-3) — 이름만 적으면 다른 파일의 같은 이름 카드가 집합에서 접혀
  // 둘째부터 조용해진다. 자리는 파일당 유일하므로 접힘이 없다.
  'screens/NoticeCard.tsx#NoticeCard',
  'screens/NoticeCard.tsx#SuggestionCard',
  'screens/BidBoxCard.tsx#BidBoxCard',
  'screens/WorksheetTimeline.tsx#WorksheetTimeline',
  'screens/ResultCard.tsx#ResultCard',
  // M12/12B — 어휘 도달이 표시층 **파일 사이**로 넓어져 의무가 된 둘(계약이 승인한 +2).
  'screens/strategyEdit.tsx#StrategyFieldRow',
  'screens/strategyEdit.tsx#StrategyEditPanel',
  // M13/13C — 나라장터 넘김 카드. 한글 금액 병기가 들어와 금액 어휘에 닿는다.
  'screens/WorksheetRecord.tsx#KonepsHandoff',
  // M18/18D 화면 걸음 — 공고 요약 카드. 현장설명 일시가 시각 함수를, 사실 줄이 그 어휘를 그린다.
  'screens/WorksheetNoticeSummary.tsx#WorksheetNoticeSummary',
  // M17/17D r1 — 적어 둔 투찰의 **읽기 전용 얼굴**(codex r1 H1). 금액 병기와 부재 사유를 그려
  // 금액·부재 어휘에 닿는다.
  'screens/WorksheetRecord.tsx#SavedBidView',
  // M17/17D 마무리 — 근거 카드. 얼린 기초금액 한 줄이 표시층 금액 함수를 지난다(codex r2 R2 ⓐ).
  'screens/WorksheetGrounds.tsx#WorksheetGrounds',
];

/** 화면 E 카드는 질의 결과를 받으므로 적재가 끝나기를 기다린 뒤 글자를 읽는다. */
async function renderAll() {
  const view = renderCards();
  await waitFor(() => expect(screen.queryByTestId('gate-opening-pending')).toBeNull());
  return view;
}

/**
 * 토큰이 **홀로 선 자리**만 센다. 단순 포함으로 재면 세 글자 토큰 `BID` 가 다른 식별자의 조각에
 * 걸린다 — 이 게이트의 첫 실행이 타임라인의 `ADD_TO_BID_BOX`(**명령 토큰**, 이 slice 의 축이
 * 아니라 알려진 제한에 등재)에서 그것을 보였다.
 *
 * **앞쪽 경계에서 숫자를 뺀다**(r2 v M-B 실측). 처음엔 양옆 모두 `[A-Z0-9_]` 였는데, 화면이
 * 금액과 통화를 한 요소에 붙이면 글자가 `1,350,000,000KRW` 가 되고 **앞 글자가 숫자라** 그
 * 자리를 세지 못했다(verifier 변이 둘이 그 꼴로 지나갔다). 앞은 `[A-Z_]` 만 본다 — 그래도
 * `ADD_TO_BID_BOX` 의 `BID` 는 앞뒤가 `_` 라 그대로 보호된다.
 *
 * 뒤쪽은 `[A-Z0-9_]` 로 둔다: 토큰 뒤에 숫자가 붙은 **더 긴 식별자**(`BID2` 꼴)를 조각으로
 * 세지 않기 위해서다.
 */
export function standaloneOccurrences(text: string, token: string): number {
  const matches = text.match(new RegExp(`(?<![A-Z_])${token}(?![A-Z0-9_])`, 'g'));
  return matches === null ? 0 : matches.length;
}

/**
 * **글자 경계만으로는 모자란다**(r2 표적 재검증 실측). 화면은 금액 부속을 **칸마다 제 요소**로
 * 그리므로 통화 원문이 숫자에 바로 붙어 `…000KRW` 가 된다 — 숫자도 식별자 글자라 위 술어가
 * 그것을 **세지 못했다**(고친 칸을 되돌리는 변이가 이 게이트를 지나갔다).
 *
 * 그래서 **잎 요소의 글자 전체**와 토큰을 맞댄다: 자식 요소가 없는 요소의 글자가 토큰과 **같으면**
 * 그 자리는 원문을 그린 것이다. 이어붙인 글자의 경계를 추측하지 않으므로 숫자 인접에 둔감하지
 * 않고, 명령 토큰처럼 **다른 글자와 한 요소에 섞인** 값은 잎이 아니라 그대로 지나간다.
 */
export function leafTokenHits(root: Element, tokens: readonly string[]): readonly string[] {
  const wanted = new Set(tokens);
  const hits: string[] = [];
  for (const element of root.querySelectorAll('*')) {
    if (element.childElementCount > 0) {
      continue;
    }
    const text = (element.textContent ?? '').trim();
    if (wanted.has(text)) {
      hits.push(text);
    }
  }
  return hits;
}

describe('잎 글자 등식 — 술어 자신의 대조', () => {
  function leafOf(html: string): Element {
    // **해석기로 세운다**(M18/18R-2 · 계약 D-31′) — 떼어낸 문서로 해석하므로 살아 있는 DOM 에
    // HTML 글자를 꽂지 않는다. 그 부류의 0 을 잠그는 단언이 `src` 전수(test 포함)에 선다.
    return new DOMParser().parseFromString(html, 'text/html').body;
  }

  it('제 칸에 홀로 선 토큰을 집는다 — 숫자에 붙어 있어도', () => {
    const root = leafOf('<span>1,350,000,000</span><span>KRW</span>');

    expect(leafTokenHits(root, ['KRW'])).toStrictEqual(['KRW']);
  });

  it('다른 글자와 한 요소에 섞인 값은 집지 않는다', () => {
    const root = leafOf('<p>관심 · ADD_TO_BID_BOX</p>');

    expect(leafTokenHits(root, ['BID'])).toStrictEqual([]);
  });

  it('표의 문면은 집지 않는다', () => {
    const root = leafOf('<span>원</span><span>기초금액</span>');

    expect(leafTokenHits(root, ['KRW', 'BASE_AMOUNT'])).toStrictEqual([]);
  });
});

describe('홀로 선 토큰만 센다 — 술어 자신의 대조', () => {
  it('홀로 선 토큰은 센다', () => {
    expect(standaloneOccurrences('기초금액 · BID · 공고 게시값', 'BID')).toBe(1);
    expect(standaloneOccurrences('BID', 'BID')).toBe(1);
  });

  it('다른 식별자의 조각은 세지 않는다', () => {
    expect(standaloneOccurrences('ADD_TO_BID_BOX', 'BID')).toBe(0);
    expect(standaloneOccurrences('BIDDING', 'BID')).toBe(0);
    expect(standaloneOccurrences('BID2', 'BID')).toBe(0);
  });

  /** **숫자에 붙은 토큰은 센다**(r2 v M-B) — 금액과 통화가 한 요소에 붙는 꼴이 그것이다. */
  it('앞 글자가 숫자여도 센다', () => {
    expect(standaloneOccurrences('1,350,000,000KRW', 'KRW')).toBe(1);
    expect(standaloneOccurrences('1,350,000,000KRW부가세 포함', 'KRW')).toBe(1);
  });
});

/**
 * **명령 어휘도 같은 두 술어로 잠근다**(`OPEN-M9-TIMELINE-COMMAND-WORDING`). 이 게이트의 첫
 * 실행이 타임라인의 `ADD_TO_BID_BOX` 를 드러냈고, 그때는 명령의 표가 없어 알려진 제한으로
 * 넘겼다. 이제 표가 있으므로 금지 목록이 그 어휘를 받는다.
 */
describe('화면이 그린 글자에 명령 토큰 원문이 없다 (OPEN-M9-TIMELINE-COMMAND-WORDING)', () => {
  it('명령 어휘 전수가 DOM 에 0 번 나온다', async () => {
    const { container } = await renderAll();
    const text = container.textContent ?? '';

    // 모집단이 조용히 줄지 않았는지 — 전이표의 열 키 전수 + 여는 명령 하나다(M18/18E 가 둘을 더했다).
    expect(COMMAND_VALUES.length).toBe(17);
    for (const token of COMMAND_VALUES) {
      expect(standaloneOccurrences(text, token), `${token} 이 화면에 그대로 그려졌다`).toBe(0);
    }
    expect(leafTokenHits(container, COMMAND_VALUES), '명령 토큰이 제 칸에 그대로 섰다').toStrictEqual([]);
  });

  /** **음성 대조** — 토큰이 사라진 것이 「명령 칸을 아예 안 그렸다」가 아님을 잰다. */
  it('같은 자리에 표의 문면이 그려져 있다', async () => {
    const { container } = await renderAll();
    const text = container.textContent ?? '';

    for (const command of COMMAND_VALUES) {
      expect(text, `${command} 의 문면이 없다`).toContain(BID_COMMAND_DISPLAY[command].label);
    }
  });

  /**
   * 한 명령이 여러 동작인 자리의 **아래층**이 보조기기에 닿는다 — 배지가 `why` 를 sr-only 문면
   * 으로 함께 둔다(§6.4 2층 라벨). 그 문면이 표에만 있고 화면에 없으면 표의 `why` 가 죽은 칸이다.
   */
  it('한 명령이 여러 동작인 자리의 아래층이 화면에 닿는다', async () => {
    const { container } = await renderAll();
    const text = container.textContent ?? '';

    expect(text).toContain(BID_COMMAND_DISPLAY.RECORD_BID.why);
    expect(text).toContain(BID_COMMAND_DISPLAY.DRAFT_BID.why);
  });
});

describe('화면이 그린 글자에 금액 토큰 원문이 없다 (D-4)', () => {
  it('네 표의 키 전수가 DOM 에 0 번 나온다', async () => {
    const { container } = await renderAll();
    const text = container.textContent ?? '';

    expect(MONEY_TOKENS.length).toBeGreaterThan(0);
    for (const token of MONEY_TOKENS) {
      expect(standaloneOccurrences(text, token), `${token} 이 화면에 그대로 그려졌다`).toBe(0);
    }
    // 칸마다 제 요소로 그려지는 자리는 **잎 글자 등식**으로 — 숫자에 붙은 토큰을 글자 경계가
    // 세지 못한다(r2 표적 재검증 실측).
    expect(leafTokenHits(container, MONEY_TOKENS), '원문 토큰이 제 칸에 그대로 섰다').toStrictEqual([]);
  });

  /**
   * **음성 대조 — 새로 마운트한 둘이 실제로 금액을 그린다**(M12/12B). 마운트 목록에 이름을
   * 더하는 것만으로는 아무것도 재지 않는다: 그 카드가 빈 분기만 그리면 금지 단언이 그 자리에서
   * 공허하다.
   *
   * **글자를 카드의 제 칸에서 읽는다**(r1 cr F-3 처방을 한 걸음 더). 화면 전체 글자로 재면 같은
   * 수를 다른 카드가 그려도 통과한다 — 값을 유일하게 바꿔도 **패널의 「지금 값」이 행과 같은
   * 칸을 그리므로** 행을 언마운트해도 초록이었다(실측). 칸을 지정하면 그 카드가 사라지는 순간
   * 조회가 먼저 죽는다.
   */
  it('표시층 파일 사이로 닿는 금액 문면이 각 카드의 제 칸에 그려진다', async () => {
    await renderAll();

    expect(screen.getByTestId('strategy-value-MIN_BUDGET').textContent, '최소 예산 행의 지금 값').toContain(
      '1,230,000,000',
    );
    expect(screen.getByTestId('strategy-value-MAX_BUDGET').textContent, '최대 예산 행의 지금 값').toContain(
      '3,400,000,000',
    );
    expect(screen.getByTestId('edit-current-value').textContent, '패널의 지금 값').toContain('1,230,000,000');
    expect(screen.getByTestId('edit-sent-value').textContent, '패널의 보낸 값').toContain('2,500,000,000');
  });

  /**
   * **음성 대조** — 토큰이 사라진 것이 「아무것도 안 그렸다」가 아님을 잰다. 금지 단언만 두면
   * 카드를 빈 채로 그려도 초록이다.
   */
  it('같은 자리에 표의 문면이 그려져 있다', async () => {
    const { container } = await renderAll();
    const text = container.textContent ?? '';

    for (const basis of BASIS_VALUES) {
      expect(text, `${basis} 의 문면이 없다`).toContain(AMOUNT_BASIS_DISPLAY[basis].label);
    }
    for (const provenance of PROVENANCE_VALUES) {
      expect(text, `${provenance} 의 문면이 없다`).toContain(AMOUNT_PROVENANCE_DISPLAY[provenance].label);
    }
    for (const vat of VAT_VALUES) {
      expect(text, `${vat} 의 문면이 없다`).toContain(VAT_TREATMENT_DISPLAY[vat].label);
    }
  });
});

describe('화면이 그린 글자에 시각 원문이 없다 (D-4)', () => {
  it('fixture 의 ISO 원문이 DOM 글자에 0 번 나온다', async () => {
    const { container } = await renderAll();
    const text = container.textContent ?? '';

    for (const raw of RAW_INSTANTS) {
      expect(text, `${raw} 이 화면에 그대로 그려졌다`).not.toContain(raw);
    }
  });

  it('같은 자리에 KST 표기가 그려져 있다', async () => {
    const { container } = await renderAll();
    const text = container.textContent ?? '';

    expect(text).toContain(KST_CHECKPOINT);
    expect(text).toContain(KST_OCCURRED);
    // 화면 E 의 여섯 칸도 같은 모듈을 지난다(r1 v M-1 — 앞 판은 이 카드가 마운트되지 않았다).
    expect(text).toContain(KST_OPENED);
    /*
      **기대 글자를 손으로 적지 않는다**(M18/18R-2 · 계약 D-7 · 사후 리뷰 L-5). 표시 함수가 그
      글자의 출처인데 이 단언은 사본을 들고 있었다 — 함수를 고치면 둘이 갈리고, 그때 이 자리는
      조용히 옛 글자를 요구한다(「실측값을 손으로 적지 마라」와 같은 부류다).
    */
    const stamp = deadlineStampOf(ISO_DEADLINE, CARD_NOW);
    expect(stamp.shape, '도장 꼴이 아니면 아래 두 칸이 없다').toBe('stamp');
    // **비공허가 비교 앞에**(cr r1 L-5): `toContain('')` 은 언제나 참이다. 꼴 단언이 그 값을
    //    보장하지만 그 보장을 **이 자리에서** 재서 든다 — 표현이 공허해질 수 있는 꼴이면
    //    공허하지 않음을 먼저 센다는 이 저장소의 관례다.
    const day = stamp.shape === 'stamp' ? stamp.day : '';
    const time = stamp.shape === 'stamp' ? stamp.time : '';
    expect(day, '도장의 날짜 칸이 비었다 — 아래 단언이 공허해진다').not.toBe('');
    expect(time, '도장의 시각 칸이 비었다 — 아래 단언이 공허해진다').not.toBe('');
    expect(text).toContain(day);
    expect(text).toContain(time);
  });

  /**
   * **기계 가독 칸은 원문을 든다** — 그것이 `<time>` 의 일이다. 금지는 **보이는 글자**에
   * 걸리고 속성에 걸리지 않는다는 것을 이 자리에서 잰다(다음 라운드가 속성까지 지우지 않게).
   */
  /**
   * **읽히지 않는 값의 얼굴**(r1 CR LOW) — 순수 함수의 세 갈래는 전수인데 컴포넌트의 세 얼굴은
   * 둘만 그려지고 있었다. D-1 이 「값이 보이게 — 조용한 빈칸 금지」를 요구하는 쪽이 그 분기다.
   */
  it('읽히지 않는 값은 보이는 표지로 서고 기계 칸에 실리지 않는다', async () => {
    const { container } = await renderAll();
    const text = container.textContent ?? '';

    expect(text).toContain('알 수 없음');
    expect(text, '읽지 못한 원문이 화면에 섰다').not.toContain(UNREADABLE_AT);
    const machine = [...container.querySelectorAll('time')].map((one) => one.getAttribute('datetime'));
    expect(machine, '읽지 못한 값이 기계 칸에 실렸다').not.toContain(UNREADABLE_AT);
  });

  it('기계 가독 칸에는 원문이 남는다', async () => {
    const { container } = await renderAll();
    const machine = [...container.querySelectorAll('time')].map((one) => one.getAttribute('datetime'));

    expect(machine).toContain(ISO_CHECKPOINT);
    expect(machine).toContain(ISO_OCCURRED);
  });
});
